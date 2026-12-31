package com.kcalio.app.domain.usecase

import androidx.room3.withWriteTransaction
import com.kcalio.app.data.local.user.UserDatabase
import com.kcalio.app.data.repository.BarcodeRepository
import com.kcalio.app.data.repository.CustomFoodRepository
import com.kcalio.app.data.repository.DiaryRepository
import com.kcalio.app.data.repository.ValidationGuards
import com.kcalio.app.domain.model.AiSource
import com.kcalio.app.domain.model.BarcodeNormalizer
import com.kcalio.app.domain.model.BarcodeProduct
import com.kcalio.app.domain.model.BarcodeProductSource
import com.kcalio.app.domain.model.FoodPortion
import com.kcalio.app.domain.model.MealSlot
import com.kcalio.app.domain.model.NutritionLabelBasis
import com.kcalio.app.domain.model.PortionUnitNormalizer
import com.kcalio.app.domain.model.StandardPortionUnit
import java.time.LocalDate
import kotlin.math.abs

data class SaveBarcodeFoodResult(
    val customFoodId: Long? = null,
    val foodLogId: Long? = null,
    val effectiveBarcode: String? = null,
)

class SaveAndLogBarcodeFoodUseCase(
    private val userDatabase: UserDatabase,
    private val barcodeRepository: BarcodeRepository,
    private val diaryRepository: DiaryRepository,
    private val customFoodRepository: CustomFoodRepository,
    private val nowEpochMs: () -> Long = System::currentTimeMillis,
) {

    private val barcodeProductDao = userDatabase.barcodeProductDao()
    private val customFoodDao = userDatabase.customFoodDao()

    suspend fun confirmBarcodeLog(
        product: BarcodeProduct,
        date: LocalDate,
        mealSlot: MealSlot,
        grams: Double,
        editedNutrition: Boolean = false,
        saveToMyFoods: Boolean = false,
        portionQuantity: Double? = null,
        portionUnit: String? = null,
        notes: String = "",
    ): SaveBarcodeFoodResult {
        val normalizedBarcode = BarcodeNormalizer.normalize(product.barcode)
            ?: throw IllegalArgumentException("Invalid barcode '${product.barcode}'")
        ValidationGuards.requireValidBarcode(normalizedBarcode, "product.barcode")
        val cleanName = ValidationGuards.requireNonBlankText(product.name.trim(), "product.name")
        val cleanBrand = ValidationGuards.requireOptionalText(product.brand.trim(), "product.brand")
        ValidationGuards.requireNonNegativeNutrition(product.kcalPer100g, "product.kcalPer100g")
        ValidationGuards.requireNonNegativeNutrition(product.proteinPer100g, "product.proteinPer100g")
        ValidationGuards.requireNonNegativeNutrition(product.carbsPer100g, "product.carbsPer100g")
        ValidationGuards.requireNonNegativeNutrition(product.fatPer100g, "product.fatPer100g")
        ValidationGuards.requirePositiveGrams(grams, "grams")
        ValidationGuards.requireOptionalText(notes, "notes")
        ValidationGuards.requireCanonicalDateIso(date.toString(), "date")

        val normalizedPortions = if (product.portions.isEmpty()) {
            emptyList()
        } else {
            ValidationGuards.requirePortionList(product.portions)
                .sortedBy { it.sortOrder }
                .mapIndexed { index, portion -> portion.copy(sortOrder = index) }
        }

        val normalizedLogPortion = normalizeLogPortion(portionQuantity, portionUnit)
        val scale = grams / 100.0
        val loggedKcal = ValidationGuards.requireNonNegativeNutrition(product.kcalPer100g * scale, "kcal")
        val loggedProtein = ValidationGuards.requireNonNegativeNutrition(product.proteinPer100g * scale, "proteinG")
        val loggedCarbs = ValidationGuards.requireNonNegativeNutrition(product.carbsPer100g * scale, "carbsG")
        val loggedFat = ValidationGuards.requireNonNegativeNutrition(product.fatPer100g * scale, "fatG")

        val now = ValidationGuards.requireNonNegativeEpochMs(nowEpochMs())
        val productForSave = product.copy(
            barcode = normalizedBarcode,
            name = cleanName,
            brand = cleanBrand,
            portions = normalizedPortions,
            source = if (editedNutrition) BarcodeProductSource.USER_MANUAL else product.source,
            cachedAt = if (product.cachedAt > 0L) product.cachedAt else now,
            lastScannedAt = now,
        )

        return userDatabase.withWriteTransaction {
            val candidates = BarcodeNormalizer.lookupCandidates(normalizedBarcode)
            val existingRows = barcodeProductDao.getByBarcodes(candidates)
            val existingActiveFoodId = existingRows
                .mapNotNull { it.customFoodId }
                .firstOrNull { linkedId -> customFoodDao.getActiveById(linkedId) != null }

            var effectiveBarcode: String = existingRows.firstOrNull { it.barcode == normalizedBarcode }?.barcode
                ?: existingRows.firstOrNull()?.barcode
                ?: normalizedBarcode

            if (editedNutrition) {
                effectiveBarcode = barcodeRepository.cacheProduct(
                    product = productForSave,
                    linkCustomFoodId = null,
                )
            }

            val resolvedCustomFoodId: Long? = if (existingActiveFoodId != null) {
                if (editedNutrition) {
                    customFoodRepository.updateCustomFood(
                        id = existingActiveFoodId,
                        name = cleanName,
                        brand = cleanBrand,
                        kcalPer100g = productForSave.kcalPer100g,
                        proteinPer100g = productForSave.proteinPer100g,
                        carbsPer100g = productForSave.carbsPer100g,
                        fatPer100g = productForSave.fatPer100g,
                        portions = normalizedPortions,
                    )
                }
                barcodeProductDao.upsertCustomFoodLink(
                    barcode = effectiveBarcode,
                    customFoodId = existingActiveFoodId,
                )
                existingActiveFoodId
            } else if (saveToMyFoods) {
                val createdFoodId = customFoodRepository.createCustomFood(
                    name = cleanName,
                    brand = cleanBrand,
                    kcalPer100g = productForSave.kcalPer100g,
                    proteinPer100g = productForSave.proteinPer100g,
                    carbsPer100g = productForSave.carbsPer100g,
                    fatPer100g = productForSave.fatPer100g,
                    portions = normalizedPortions,
                    isFavorite = false,
                )
                effectiveBarcode = barcodeRepository.cacheProduct(
                    product = productForSave,
                    linkCustomFoodId = createdFoodId,
                )
                createdFoodId
            } else {
                null
            }

            val foodLogId = diaryRepository.logScannedFood(
                date = date,
                mealSlot = mealSlot,
                foodName = cleanName,
                grams = grams,
                kcal = loggedKcal,
                proteinG = loggedProtein,
                carbsG = loggedCarbs,
                fatG = loggedFat,
                aiSource = AiSource.BARCODE,
                customFoodId = resolvedCustomFoodId,
                notes = notes,
                portionQuantity = normalizedLogPortion?.first,
                portionUnit = normalizedLogPortion?.second,
            )

            SaveBarcodeFoodResult(
                customFoodId = resolvedCustomFoodId,
                foodLogId = foodLogId,
                effectiveBarcode = effectiveBarcode,
            )
        }
    }

    suspend fun confirmNutritionLabel(
        name: String,
        brand: String = "",
        basis: NutritionLabelBasis,
        kcal: Double,
        proteinG: Double,
        carbsG: Double,
        fatG: Double,
        servingQuantity: Double? = null,
        servingUnit: String? = null,
        servingGrams: Double? = null,
        barcode: String? = null,
        date: LocalDate = LocalDate.now(),
        mealSlot: MealSlot = MealSlot.SNACKS,
        logGrams: Double? = null,
        logPortionQuantity: Double? = null,
        logPortionUnit: String? = null,
        notes: String = "",
        saveOnly: Boolean = false,
        isFavorite: Boolean = false,
    ): SaveBarcodeFoodResult {
        val cleanName = ValidationGuards.requireNonBlankText(name.trim(), "name")
        val cleanBrand = ValidationGuards.requireOptionalText(brand.trim(), "brand")
        ValidationGuards.requireNonNegativeNutrition(kcal, "kcal")
        ValidationGuards.requireNonNegativeNutrition(proteinG, "proteinG")
        ValidationGuards.requireNonNegativeNutrition(carbsG, "carbsG")
        ValidationGuards.requireNonNegativeNutrition(fatG, "fatG")
        ValidationGuards.requireOptionalText(notes, "notes")
        if (!saveOnly) {
            ValidationGuards.requireCanonicalDateIso(date.toString(), "date")
        }

        val normalizedBarcode = if (barcode.isNullOrBlank()) {
            null
        } else {
            val normalized = BarcodeNormalizer.normalize(barcode)
                ?: throw IllegalArgumentException("Invalid barcode '$barcode'")
            ValidationGuards.requireValidBarcode(normalized, "barcode")
        }

        val validatedServingGrams = when (basis) {
            NutritionLabelBasis.PER_SERVING -> {
                val rawGrams = servingGrams
                    ?: throw IllegalArgumentException("servingGrams is required when basis is PER_SERVING")
                ValidationGuards.requireServingGrams(rawGrams, "servingGrams")
            }

            NutritionLabelBasis.PER_100G -> {
                servingGrams?.let { ValidationGuards.requireServingGrams(it, "servingGrams") }
            }
        }

        val kcalPer100g: Double
        val proteinPer100g: Double
        val carbsPer100g: Double
        val fatPer100g: Double
        if (basis == NutritionLabelBasis.PER_SERVING) {
            val scaleTo100g = 100.0 / validatedServingGrams!!
            kcalPer100g = ValidationGuards.requireNonNegativeNutrition(kcal * scaleTo100g, "kcalPer100g")
            proteinPer100g = ValidationGuards.requireNonNegativeNutrition(proteinG * scaleTo100g, "proteinPer100g")
            carbsPer100g = ValidationGuards.requireNonNegativeNutrition(carbsG * scaleTo100g, "carbsPer100g")
            fatPer100g = ValidationGuards.requireNonNegativeNutrition(fatG * scaleTo100g, "fatPer100g")
        } else {
            kcalPer100g = ValidationGuards.requireNonNegativeNutrition(kcal, "kcalPer100g")
            proteinPer100g = ValidationGuards.requireNonNegativeNutrition(proteinG, "proteinPer100g")
            carbsPer100g = ValidationGuards.requireNonNegativeNutrition(carbsG, "carbsPer100g")
            fatPer100g = ValidationGuards.requireNonNegativeNutrition(fatG, "fatPer100g")
        }

        val portions = buildNormalizedLabelPortions(
            basis = basis,
            servingQuantity = servingQuantity,
            servingUnit = servingUnit,
            servingGrams = validatedServingGrams,
        )

        val resolvedLogGrams: Double?
        val loggedKcal: Double?
        val loggedProtein: Double?
        val loggedCarbs: Double?
        val loggedFat: Double?
        val resolvedLogPortion: Pair<Double, String>?
        if (!saveOnly) {
            val gramsToLog = logGrams ?: validatedServingGrams ?: 100.0
            ValidationGuards.requirePositiveGrams(gramsToLog, "grams")
            val scale = gramsToLog / 100.0
            resolvedLogGrams = gramsToLog
            loggedKcal = ValidationGuards.requireNonNegativeNutrition(kcalPer100g * scale, "kcal")
            loggedProtein = ValidationGuards.requireNonNegativeNutrition(proteinPer100g * scale, "proteinG")
            loggedCarbs = ValidationGuards.requireNonNegativeNutrition(carbsPer100g * scale, "carbsG")
            loggedFat = ValidationGuards.requireNonNegativeNutrition(fatPer100g * scale, "fatG")

            resolvedLogPortion = if (logPortionQuantity != null || logPortionUnit != null) {
                normalizeLogPortion(logPortionQuantity, logPortionUnit)
            } else if (logGrams == null && portions.isNotEmpty()) {
                val defaultPortion = portions.first()
                defaultPortion.defaultQuantity to defaultPortion.unitLabel
            } else {
                null
            }
        } else {
            resolvedLogGrams = null
            loggedKcal = null
            loggedProtein = null
            loggedCarbs = null
            loggedFat = null
            resolvedLogPortion = null
        }

        val now = ValidationGuards.requireNonNegativeEpochMs(nowEpochMs())

        return userDatabase.withWriteTransaction {
            val existingActiveFoodId = if (normalizedBarcode != null) {
                barcodeProductDao.getByBarcodes(BarcodeNormalizer.lookupCandidates(normalizedBarcode))
                    .mapNotNull { it.customFoodId }
                    .firstOrNull { linkedId -> customFoodDao.getActiveById(linkedId) != null }
            } else {
                null
            }

            val customFoodId = if (existingActiveFoodId != null) {
                customFoodRepository.updateCustomFood(
                    id = existingActiveFoodId,
                    name = cleanName,
                    brand = cleanBrand,
                    kcalPer100g = kcalPer100g,
                    proteinPer100g = proteinPer100g,
                    carbsPer100g = carbsPer100g,
                    fatPer100g = fatPer100g,
                    portions = portions,
                )
                if (isFavorite) {
                    customFoodRepository.setFavorite(existingActiveFoodId, true)
                }
                existingActiveFoodId
            } else {
                customFoodRepository.createCustomFood(
                    name = cleanName,
                    brand = cleanBrand,
                    kcalPer100g = kcalPer100g,
                    proteinPer100g = proteinPer100g,
                    carbsPer100g = carbsPer100g,
                    fatPer100g = fatPer100g,
                    portions = portions,
                    isFavorite = isFavorite,
                )
            }

            val effectiveBarcode = if (normalizedBarcode != null) {
                barcodeRepository.cacheProduct(
                    product = BarcodeProduct(
                        barcode = normalizedBarcode,
                        name = cleanName,
                        brand = cleanBrand,
                        kcalPer100g = kcalPer100g,
                        proteinPer100g = proteinPer100g,
                        carbsPer100g = carbsPer100g,
                        fatPer100g = fatPer100g,
                        portions = portions,
                        source = BarcodeProductSource.LABEL_OCR,
                        cachedAt = now,
                        lastScannedAt = now,
                        linkedCustomFoodId = customFoodId,
                    ),
                    linkCustomFoodId = customFoodId,
                )
            } else {
                null
            }

            val foodLogId = if (!saveOnly) {
                diaryRepository.logScannedFood(
                    date = date,
                    mealSlot = mealSlot,
                    foodName = cleanName,
                    grams = resolvedLogGrams!!,
                    kcal = loggedKcal!!,
                    proteinG = loggedProtein!!,
                    carbsG = loggedCarbs!!,
                    fatG = loggedFat!!,
                    aiSource = AiSource.LABEL_OCR,
                    customFoodId = customFoodId,
                    notes = notes,
                    portionQuantity = resolvedLogPortion?.first,
                    portionUnit = resolvedLogPortion?.second,
                )
            } else {
                null
            }

            SaveBarcodeFoodResult(
                customFoodId = customFoodId,
                foodLogId = foodLogId,
                effectiveBarcode = effectiveBarcode,
            )
        }
    }

    private fun buildNormalizedLabelPortions(
        basis: NutritionLabelBasis,
        servingQuantity: Double?,
        servingUnit: String?,
        servingGrams: Double?,
    ): List<FoodPortion> {
        if (servingGrams == null || servingGrams < ValidationGuards.MIN_SERVING_GRAMS) {
            return emptyList()
        }
        val rawUnit = servingUnit?.trim().orEmpty()
        val normalizedUnit = if (rawUnit.isNotEmpty()) {
            PortionUnitNormalizer.normalizeUnitLabel(rawUnit)
        } else {
            ""
        }
        val hasUsableNonGramUnit = normalizedUnit.isNotBlank() &&
            !PortionUnitNormalizer.isGramUnit(normalizedUnit) &&
            !ValidationGuards.isPureNumericOrFraction(normalizedUnit) &&
            '\u0000' !in normalizedUnit

        val portion = if (hasUsableNonGramUnit) {
            val qty = if (servingQuantity != null) {
                ValidationGuards.requirePositiveQuantity(servingQuantity, "servingQuantity")
            } else {
                1.0
            }
            val gramsPerUnit = servingGrams / qty
            if (gramsPerUnit.isFinite() &&
                gramsPerUnit >= ValidationGuards.MIN_SERVING_GRAMS &&
                gramsPerUnit <= ValidationGuards.MAX_DOMAIN_REAL
            ) {
                FoodPortion(
                    unitLabel = normalizedUnit,
                    gramsPerUnit = gramsPerUnit,
                    defaultQuantity = qty,
                    sortOrder = 0,
                )
            } else {
                FoodPortion(
                    unitLabel = StandardPortionUnit.SERVING.singular,
                    gramsPerUnit = servingGrams,
                    defaultQuantity = 1.0,
                    sortOrder = 0,
                )
            }
        } else if (basis == NutritionLabelBasis.PER_SERVING || abs(servingGrams - 100.0) >= 0.01) {
            FoodPortion(
                unitLabel = StandardPortionUnit.SERVING.singular,
                gramsPerUnit = servingGrams,
                defaultQuantity = 1.0,
                sortOrder = 0,
            )
        } else {
            null
        }

        return if (portion != null) {
            ValidationGuards.requirePortionList(listOf(portion))
        } else {
            emptyList()
        }
    }

    private fun normalizeLogPortion(
        portionQuantity: Double?,
        portionUnit: String?,
    ): Pair<Double, String>? {
        require((portionQuantity == null) == (portionUnit == null)) {
            "portionQuantity and portionUnit must either both be null or both be provided"
        }
        if (portionQuantity == null || portionUnit == null) {
            return null
        }
        ValidationGuards.requirePositiveQuantity(portionQuantity, "portionQuantity")
        if (PortionUnitNormalizer.isGramUnit(portionUnit)) {
            return null
        }
        val normalizedUnit = ValidationGuards.requireNonGramUnitLabel(portionUnit, "portionUnit")
        return portionQuantity to normalizedUnit
    }
}
