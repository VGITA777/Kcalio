package com.kcalio.app.domain.usecase

import android.content.Context
import android.graphics.Bitmap
import com.kcalio.app.data.ai.AiRoutingEngine
import com.kcalio.app.data.repository.ValidationGuards
import com.kcalio.app.domain.model.AiEstimateOutcome
import com.kcalio.app.domain.model.ConfidenceLevel
import com.kcalio.app.domain.model.FieldParseConfidence
import com.kcalio.app.domain.model.NutritionLabelBasis
import com.kcalio.app.domain.model.ParsedFoodItem
import com.kcalio.app.domain.model.ParsedNutritionField
import com.kcalio.app.domain.model.ParsedNutritionLabel
import com.kcalio.app.domain.model.PortionUnitNormalizer
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

sealed interface EnhanceLabelResult {
    data class Success(
        val label: ParsedNutritionLabel,
        val suggestedName: String? = null,
        val suggestedBrand: String? = null,
    ) : EnhanceLabelResult

    data class Failure(
        val message: String,
        val requiresSettingsAction: Boolean = false,
    ) : EnhanceLabelResult
}

class EnhanceNutritionLabelWithAiUseCase internal constructor(
    context: Context,
    private val aiRoutingEngine: AiRoutingEngine,
    private val ioDispatcher: CoroutineDispatcher,
    private val writeBitmapJpeg: (Bitmap, File) -> Boolean,
) {

    constructor(
        context: Context,
        aiRoutingEngine: AiRoutingEngine,
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    ) : this(
        context = context,
        aiRoutingEngine = aiRoutingEngine,
        ioDispatcher = ioDispatcher,
        writeBitmapJpeg = ::writeCompressedJpeg,
    )

    private val appContext: Context = context.applicationContext ?: context

    suspend operator fun invoke(
        croppedBitmap: Bitmap,
        rawOcrText: String = "",
    ): EnhanceLabelResult {
        val isInvalidBitmap = runCatching {
            croppedBitmap.isRecycled || croppedBitmap.width <= 0 || croppedBitmap.height <= 0
        }.getOrDefault(false)
        if (isInvalidBitmap) {
            return EnhanceLabelResult.Failure("No valid nutrition label image to enhance.")
        }

        val tempFile = createTempAiImageFile()
        return try {
            val encodedOk = withContext(ioDispatcher) {
                writeBitmapJpeg(croppedBitmap, tempFile)
            }
            if (!encodedOk || !tempFile.isFile || tempFile.length() <= 0L) {
                return EnhanceLabelResult.Failure("Could not prepare the nutrition label image for AI.")
            }

            val imageUri = "file://${tempFile.absolutePath}"
            val effectivePrompt = buildPrompt(rawOcrText)
            val outcome = aiRoutingEngine.estimateMeal(
                prompt = effectivePrompt,
                imageUri = imageUri,
            )
            mapAiOutcome(outcome)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            EnhanceLabelResult.Failure(
                message = e.message?.takeIf { it.isNotBlank() }
                    ?: "Could not enhance nutrition label with AI.",
                requiresSettingsAction = false,
            )
        } finally {
            runCatching {
                if (tempFile.exists()) {
                    tempFile.delete()
                }
            }
        }
    }

    private fun createTempAiImageFile(): File {
        val dir = File(appContext.cacheDir, AI_IMAGES_DIR_NAME).apply { mkdirs() }
        return File(dir, "ocr_label_${UUID.randomUUID()}.jpg")
    }

    private fun mapAiOutcome(outcome: AiEstimateOutcome): EnhanceLabelResult {
        return when (outcome) {
            is AiEstimateOutcome.Success -> mapSuccessItems(outcome.result.items)

            is AiEstimateOutcome.Disabled -> EnhanceLabelResult.Failure(
                message = outcome.message,
                requiresSettingsAction = true,
            )

            is AiEstimateOutcome.UnauthorizedKeyError -> EnhanceLabelResult.Failure(
                message = outcome.message,
                requiresSettingsAction = true,
            )

            is AiEstimateOutcome.Failure -> EnhanceLabelResult.Failure(
                message = outcome.message,
                requiresSettingsAction = outcome.requiresSettingsAction,
            )
        }
    }

    private fun mapSuccessItems(items: List<ParsedFoodItem>): EnhanceLabelResult {
        val validItems = items.filter { item ->
            item.estimatedGrams.isFinite() &&
                item.estimatedGrams > 0.0 &&
                item.kcal.isFinite() && item.kcal >= 0.0 &&
                item.proteinG.isFinite() && item.proteinG >= 0.0 &&
                item.carbsG.isFinite() && item.carbsG >= 0.0 &&
                item.fatG.isFinite() && item.fatG >= 0.0
        }
        if (validItems.isEmpty()) {
            return EnhanceLabelResult.Failure("AI did not extract valid nutrition values from this label.")
        }

        val primary = validItems.first()
        val totalGrams: Double
        val totalKcal: Double
        val totalProtein: Double
        val totalCarbs: Double
        val totalFat: Double
        val combinedAssumptions: String
        val combinedConfidence: ConfidenceLevel
        val servingQuantity: Double?
        val rawServingUnit: String?

        if (validItems.size == 1) {
            totalGrams = primary.estimatedGrams
            totalKcal = primary.kcal
            totalProtein = primary.proteinG
            totalCarbs = primary.carbsG
            totalFat = primary.fatG
            combinedAssumptions = primary.assumptions.trim()
            combinedConfidence = primary.confidence
            servingQuantity = primary.servingQuantity
            rawServingUnit = primary.servingUnit
        } else {
            totalGrams = validItems.sumOf { it.estimatedGrams }
            totalKcal = validItems.sumOf { it.kcal }
            totalProtein = validItems.sumOf { it.proteinG }
            totalCarbs = validItems.sumOf { it.carbsG }
            totalFat = validItems.sumOf { it.fatG }
            combinedAssumptions = validItems
                .mapNotNull { it.assumptions.trim().takeIf(String::isNotEmpty) }
                .distinct()
                .joinToString("; ")
            combinedConfidence = validItems.minByOrNull { confidenceRank(it.confidence) }?.confidence
                ?: primary.confidence
            val distinctUnits = validItems
                .mapNotNull { it.servingUnit?.trim()?.takeIf(String::isNotEmpty) }
                .distinct()
            if (distinctUnits.size == 1) {
                rawServingUnit = distinctUnits.first()
                servingQuantity = primary.servingQuantity
            } else {
                rawServingUnit = null
                servingQuantity = null
            }
        }

        val normalizedUnit = rawServingUnit
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.let { PortionUnitNormalizer.normalizeUnitLabel(it) }
            ?.takeIf {
                it.isNotBlank() &&
                    !PortionUnitNormalizer.isGramUnit(it) &&
                    !ValidationGuards.isPureNumericOrFraction(it)
            }

        val isPer100g = detectPer100gBasis(
            estimatedGrams = totalGrams,
            rawServingUnit = rawServingUnit,
            normalizedNonGramUnit = normalizedUnit,
            assumptions = combinedAssumptions,
        )

        val basis = if (isPer100g) {
            NutritionLabelBasis.PER_100G
        } else {
            NutritionLabelBasis.PER_SERVING
        }

        val resolvedServingGrams = if (
            basis == NutritionLabelBasis.PER_100G &&
            normalizedUnit == null &&
            abs(totalGrams - 100.0) < 0.01
        ) {
            null
        } else {
            totalGrams.takeIf { it.isFinite() && it >= ValidationGuards.MIN_SERVING_GRAMS }
        }

        val resolvedServingQuantity = if (normalizedUnit != null) {
            servingQuantity?.takeIf { it.isFinite() && it > 0.0 } ?: 1.0
        } else {
            null
        }

        val baseConfidence = when (combinedConfidence) {
            ConfidenceLevel.HIGH -> FieldParseConfidence.HIGH
            ConfidenceLevel.MEDIUM -> FieldParseConfidence.MEDIUM
            ConfidenceLevel.LOW -> FieldParseConfidence.LOW
        }

        val expectedKcal = 4.0 * totalProtein + 4.0 * totalCarbs + 9.0 * totalFat
        val diff = abs(totalKcal - expectedKcal)
        val baseline = max(totalKcal, expectedKcal)
        val hasAtwaterMismatch = diff > ATWATER_DIVERGENCE_KCAL &&
            baseline > 0.0 &&
            (diff / baseline) > ATWATER_DIVERGENCE_RATIO

        val atwaterWarning = if (hasAtwaterMismatch) {
            "Calories (${totalKcal.roundToInt()} kcal) differ from macros " +
                "(~${expectedKcal.roundToInt()} kcal). Please verify enhanced numbers."
        } else {
            null
        }

        val kcalConfidence = if (hasAtwaterMismatch) FieldParseConfidence.LOW else baseConfidence

        val parsedLabel = ParsedNutritionLabel(
            basis = basis,
            servingQuantity = resolvedServingQuantity,
            servingUnit = normalizedUnit,
            servingGrams = resolvedServingGrams,
            kcal = ParsedNutritionField(totalKcal, kcalConfidence),
            proteinG = ParsedNutritionField(totalProtein, baseConfidence),
            carbsG = ParsedNutritionField(totalCarbs, baseConfidence),
            fatG = ParsedNutritionField(totalFat, baseConfidence),
            atwaterMismatchWarning = atwaterWarning,
            rawOcrText = combinedAssumptions,
            detectedValuesCount = 4,
        )

        val (suggestedName, suggestedBrand) = extractNameAndBrand(
            rawName = primary.name,
            assumptions = combinedAssumptions,
        )

        return EnhanceLabelResult.Success(
            label = parsedLabel,
            suggestedName = suggestedName,
            suggestedBrand = suggestedBrand,
        )
    }

    private fun detectPer100gBasis(
        estimatedGrams: Double,
        rawServingUnit: String?,
        normalizedNonGramUnit: String?,
        assumptions: String,
    ): Boolean {
        val assumptionsLower = assumptions.lowercase(Locale.ROOT)
        if (PER_100G_CUE_REGEX.containsMatchIn(assumptionsLower)) {
            return true
        }
        val rawUnitTrimmed = rawServingUnit?.trim()?.takeIf { it.isNotEmpty() }
        val isNoNonGramUnit = normalizedNonGramUnit == null &&
            (rawUnitTrimmed == null || PortionUnitNormalizer.isGramUnit(rawUnitTrimmed))
        return abs(estimatedGrams - 100.0) < 0.01 && isNoNonGramUnit
    }

    private fun extractNameAndBrand(
        rawName: String,
        assumptions: String,
    ): Pair<String?, String?> {
        val cleanedName = rawName.trim()
            .takeIf { it.isNotEmpty() && it.lowercase(Locale.ROOT) !in GENERIC_PLACEHOLDER_NAMES }
        val brandFromAssumptions = BRAND_ASSUMPTION_REGEX.find(assumptions)
            ?.groupValues
            ?.getOrNull(1)
            ?.trim()
            ?.takeIf { it.isNotEmpty() && !it.equals("unknown", ignoreCase = true) }
        return cleanedName to brandFromAssumptions
    }

    private fun confidenceRank(confidence: ConfidenceLevel): Int = when (confidence) {
        ConfidenceLevel.LOW -> 0
        ConfidenceLevel.MEDIUM -> 1
        ConfidenceLevel.HIGH -> 2
    }

    companion object {
        private const val AI_IMAGES_DIR_NAME = "ai_images"
        private const val JPEG_QUALITY = 88
        private const val MAX_LABEL_EDGE_PX = 1600
        private const val MAX_OCR_CONTEXT_CHARS = 1200
        private const val ATWATER_DIVERGENCE_RATIO = 0.35
        private const val ATWATER_DIVERGENCE_KCAL = 40.0

        private val PER_100G_CUE_REGEX = Regex(
            "(?:\\bper\\s*100\\s*(?:g|ml)\\b|/\\s*100\\s*(?:g|ml)\\b)",
            RegexOption.IGNORE_CASE,
        )
        private val BRAND_ASSUMPTION_REGEX = Regex(
            "(?:^|[;,.\\n]\\s*)brand\\s*:\\s*([^;,.\\n]+)",
            RegexOption.IGNORE_CASE,
        )
        private val GENERIC_PLACEHOLDER_NAMES = setOf(
            "nutrition label",
            "nutrition facts",
            "nutrition information",
            "food item",
            "unknown",
            "unknown food",
            "label",
        )

        internal const val NUTRITION_LABEL_EXTRACTION_PROMPT =
            "Read the Nutrition Facts or nutrition information label in this photo and extract the values as ONE single food item. " +
                "Set 'name' to the product name (or 'Nutrition label' if not visible). " +
                "If a brand name is visible, include 'Brand: <brand>' in assumptions. " +
                "If the label shows values per 100g/100ml (or has a per-100g column), set estimatedGrams to 100.0, servingQuantity to null, servingUnit to null, and include 'per 100g' in assumptions. " +
                "Otherwise, for a per-serving label, set estimatedGrams to the serving weight in grams (convert oz to g if needed, or ml to g 1:1 for liquids), " +
                "set servingQuantity and servingUnit (singular, e.g. 'bar', 'slice', 'cup', 'serving'), " +
                "and report kcal, proteinG, carbsG, and fatG exactly for that one serving. " +
                "Convert kJ to kcal (divide by 4.184) if only kJ is printed. " +
                "Ignore 'Calories from Fat', '% Daily Value', and '% REI/RNI' numbers. " +
                "Do not confuse Saturated Fat or Trans Fat with Total Fat, or Dietary Fiber / Sugars with Total Carbohydrates. " +
                "Include basis and any unit conversions in assumptions, and set confidence honestly."

        internal fun buildPrompt(rawOcrText: String): String {
            val cleaned = rawOcrText.trim()
            if (cleaned.isEmpty()) return NUTRITION_LABEL_EXTRACTION_PROMPT
            val clipped = if (cleaned.length > MAX_OCR_CONTEXT_CHARS) {
                cleaned.take(MAX_OCR_CONTEXT_CHARS)
            } else {
                cleaned
            }
            return "$NUTRITION_LABEL_EXTRACTION_PROMPT\n\n" +
                "On-device OCR transcript (may contain minor recognition errors; always verify directly against the image):\n" +
                "```\n$clipped\n```"
        }

        private fun writeCompressedJpeg(bitmap: Bitmap, destination: File): Boolean {
            val isHardware = runCatching { bitmap.config == Bitmap.Config.HARDWARE }.getOrDefault(false)
            val software = if (isHardware) {
                bitmap.copy(Bitmap.Config.ARGB_8888, false) ?: return false
            } else {
                bitmap
            }
            var scaled: Bitmap? = null
            return try {
                val longest = max(software.width, software.height)
                val encodable = if (longest > MAX_LABEL_EDGE_PX) {
                    val ratio = MAX_LABEL_EDGE_PX.toDouble() / longest.toDouble()
                    val targetW = (software.width * ratio).roundToInt().coerceIn(1, MAX_LABEL_EDGE_PX)
                    val targetH = (software.height * ratio).roundToInt().coerceIn(1, MAX_LABEL_EDGE_PX)
                    Bitmap.createScaledBitmap(software, targetW, targetH, true).also { scaled = it }
                } else {
                    software
                }
                FileOutputStream(destination).use { out ->
                    val ok = encodable.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
                    out.flush()
                    ok
                }
            } finally {
                scaled?.let { bmp ->
                    runCatching {
                        if (!bmp.isRecycled && bmp !== software && bmp !== bitmap) {
                            bmp.recycle()
                        }
                    }
                }
                if (software !== bitmap) {
                    runCatching {
                        if (!software.isRecycled) {
                            software.recycle()
                        }
                    }
                }
            }
        }
    }
}
