package com.kcalio.app.data.ocr

import com.kcalio.app.domain.model.FieldParseConfidence
import com.kcalio.app.domain.model.NutritionLabelBasis
import com.kcalio.app.domain.model.ParsedNutritionField
import com.kcalio.app.domain.model.ParsedNutritionLabel
import com.kcalio.app.domain.model.PortionUnitNormalizer
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

object NutritionLabelParser {

    private const val KJ_PER_KCAL = 4.184
    private const val MAX_KCAL = 10_000.0
    private const val MAX_MACRO_G = 1_000.0
    private const val ATWATER_DIVERGENCE_RATIO = 0.35
    private const val ATWATER_DIVERGENCE_KCAL = 40.0

    private val whitespaceRegex = Regex("\\s+")
    private val multiSpaceColumnRegex = Regex("\\s{2,}")
    private val percentTokenRegex = Regex(
        "\\b\\d+(?:[.,]\\d+)? ?%(?!\\s*(?:daily|valeur|dv|rei|rni|reni|ri)\\b)",
        RegexOption.IGNORE_CASE,
    )
    private val footnoteLineRegex = Regex(
        "(?:percent\\s+daily\\s+values?|daily\\s+values?\\s+are\\s+based|calorie\\s+diet|general\\s+nutrition\\s+advice|\\b2,?000\\s+calories\\b|\\b2,?500\\s+calories\\b|calories\\s+a\\s+day|percent\\s+rei\\s*/\\s*rni|\\bpdri\\b|\\breni\\b|reference\\s+adult|19\\s*-\\s*29\\s+years?\\s+old|5%\\s+or\\s+less\\s+is\\s+a\\s+little|15%\\s+or\\s+more\\s+is\\s+a\\s+lot|5%\\s+ou\\s+moins)",
        RegexOption.IGNORE_CASE,
    )
    private val caloriesFromFatSegmentRegex = Regex(
        "(?:calories|kcal|energy)\\s+from\\s+fat(?:\\s*\\([^)]*\\))?\\s*[:\\-]?\\s*(?:[0-9OoIl|Ss]+(?:[.,][0-9OoIl|Ss]+)?\\s*(?:kcal|kJ)?)?",
        RegexOption.IGNORE_CASE,
    )
    private val dualColumnHeaderRegex = Regex(
        "(?:per\\s*100\\s*(?:g|ml)|/\\s*100\\s*(?:g|ml)).*(?:per\\s*(?:serving|portion|\\d+\\s*(?:g|ml))|/\\s*(?:serving|portion))|(?:per\\s*(?:serving|portion|\\d+\\s*(?:g|ml))|/\\s*(?:serving|portion)).*(?:per\\s*100\\s*(?:g|ml)|/\\s*100\\s*(?:g|ml))",
        RegexOption.IGNORE_CASE,
    )
    private val per100gCueRegex = Regex(
        "(?:\\bper\\s*100\\s*(?:g|ml)\\b|/\\s*100\\s*(?:g|ml)\\b|\\btypical\\s+values\\s+per\\s+100\\s*(?:g|ml)\\b|\\bpour\\s*100\\s*(?:g|ml)\\b|\\bpro\\s*100\\s*(?:g|ml)\\b)",
        RegexOption.IGNORE_CASE,
    )
    private val perServingCueRegex = Regex(
        "(?:\\bper\\s*(?:serving|portion)\\b|\\bamount\\s+per\\s+serving\\b)",
        RegexOption.IGNORE_CASE,
    )

    // Serving patterns
    private val servingLineSkipRegex = Regex(
        "\\bservings?\\s+per\\s+(?:container|pack|package|box|bag|bottle|can|pouch|jar|tub)\\b",
        RegexOption.IGNORE_CASE,
    )
    private val servingHeaderRegex = Regex(
        "(?:serving\\s*size|serving|portion\\s*size|portion|per\\s+serving)\\b[:\\-\\s]*(.*)$",
        RegexOption.IGNORE_CASE,
    )
    private val canadianPerServingRegex = Regex(
        "^(?:per|par)\\s+(?!100\\s*(?:g|ml)\\b)(?!serving\\b|portion\\b)(.+)$",
        RegexOption.IGNORE_CASE,
    )
    private val mixedFractionUnitRegex = Regex(
        "(\\d+)\\s+(\\d+)\\s*/\\s*(\\d+)\\s+([a-zA-Z\\u00C0-\\u024F][a-zA-Z\\u00C0-\\u024F.\\s]{0,24})",
    )
    private val fractionUnitRegex = Regex(
        "(\\d+)\\s*/\\s*(\\d+)\\s+([a-zA-Z\\u00C0-\\u024F][a-zA-Z\\u00C0-\\u024F.\\s]{0,24})",
    )
    private val decimalUnitRegex = Regex(
        "(\\d+(?:[.,]\\d+)?)\\s+([a-zA-Z\\u00C0-\\u024F][a-zA-Z\\u00C0-\\u024F.\\s]{0,24})",
    )
    private val parenWeightRegex = Regex(
        "\\(\\s*(\\d+(?:[.,]\\d+)?)\\s*(g|grams?|gm|gms|ml|mL|oz|ounces?)\\s*\\)",
        RegexOption.IGNORE_CASE,
    )
    private val inlineWeightRegex = Regex(
        "\\b(\\d+(?:[.,]\\d+)?)\\s*(g|grams?|gm|gms|ml|mL)\\b",
        RegexOption.IGNORE_CASE,
    )

    // Energy patterns (tolerant of "(kcal)", "(kJ)", "/ Énergie", and minor OCR typos like Cal0ries)
    private val energyLineRegex = Regex(
        "(?:\\bcal[o0]ries\\b|\\benergy\\b|\\b[eé]nergie\\b|\\benergetic\\s+value\\b|\\bbrennwert\\b|\\bkcal\\b|\\bkj\\b)",
        RegexOption.IGNORE_CASE,
    )
    private val kcalValueRegex = Regex(
        "(?<![a-zA-Z0-9])([0-9OoIl|Ss]+(?:[.,][0-9OoIl|Ss]+)?)\\s*kcal(?![a-zA-Z0-9])",
        RegexOption.IGNORE_CASE,
    )
    private val kjValueRegex = Regex(
        "(?<![a-zA-Z0-9])([0-9OoIl|Ss]+(?:[.,][0-9OoIl|Ss]+)?)\\s*kJ(?![a-zA-Z0-9])",
        RegexOption.IGNORE_CASE,
    )
    private val caloriesBareNumberRegex = Regex(
        "(?:cal[o0]ries|energy|[eé]nergie|brennwert)(?:\\s*/\\s*[a-zA-Z\\u00C0-\\u024F]+)?(?:\\s*\\(\\s*(kcal|kJ)\\s*\\)|\\s*,\\s*(kcal|kJ))?\\s*[:\\-]?\\s*([0-9OoIl|Ss]+(?:[.,][0-9OoIl|Ss]+)?)(?!\\s*(?:%|mg|g)\\b)(?![a-zA-Z0-9])",
        RegexOption.IGNORE_CASE,
    )

    // Nutrient line patterns
    private val ignoredFatLineRegex = Regex(
        "(?:saturated|saturates|satur[eé]s|trans\\s*[-]?\\s*fat|\\btrans\\b|polyunsaturated|monounsaturated|unsat\\.|cholesterol|cholest[eé]rol|calories\\s+from\\s+fat|of\\s+which\\s+saturates|acides\\s+gras\\s+satur)",
        RegexOption.IGNORE_CASE,
    )
    private val totalFatRegex = Regex(
        "\\bt[o0]ta[l1]\\s+fat\\b",
        RegexOption.IGNORE_CASE,
    )
    private val plainFatRegex = Regex(
        "(?:\\bfat\\b|\\blipides\\b|\\bfett\\b|\\bgrasas\\b)",
        RegexOption.IGNORE_CASE,
    )

    private val ignoredCarbLineRegex = Regex(
        "(?:dietary\\s+fib(?:er|re)|\\bfib(?:er|re)s?\\b|total\\s+sugars?|added\\s+sugars?|incl\\.?\\s*added\\s+sugars?|\\bsugars?\\b|\\bsucres?\\b|sugar\\s+alcohol|polyols|of\\s+which\\s+sugars?|\\bstarch\\b)",
        RegexOption.IGNORE_CASE,
    )
    private val totalCarbRegex = Regex(
        "\\bt[o0]ta[l1]\\s+carb(?:[o0]hydrat[e]?s?)?\\.?\\b",
        RegexOption.IGNORE_CASE,
    )
    private val plainCarbRegex = Regex(
        "(?:\\bcarb[o0]hydrat[el]?s?\\b|\\bcarbs?\\b|\\bglucides\\b|\\bkohlenhydrate\\b)",
        RegexOption.IGNORE_CASE,
    )

    private val proteinRegex = Regex(
        "(?:\\bpr[o0]te[i1l]ns?\\b|\\bpr[o0]t[eé][i1l]nes?\\b|\\beiwei(?:ss|ß)(?![a-zA-Z\\u00C0-\\u024F]))",
        RegexOption.IGNORE_CASE,
    )

    // Captures declared unit attached to the label itself, e.g. "Total Fat (g)  9" or "Iron, mg  1.8"
    private val leadingHeaderUnitRegex = Regex(
        "^\\s*(?:/\\s*[a-zA-Z\\u00C0-\\u024F]+)?\\s*(?:\\(\\s*(grams?|gms?|gr|g|mg)\\s*\\)|,\\s*(grams?|gms?|gr|g|mg)\\b)",
        RegexOption.IGNORE_CASE,
    )

    private val numericTokenWithOptionalUnitRegex = Regex(
        "(?<![a-zA-Z0-9])([0-9OoIl|Ss]+(?:[.,][0-9OoIl|Ss]+)?)(\\s*(?:grams?|gms?|gr|g|mg|kJ|kcal))?(?![a-zA-Z0-9])",
        RegexOption.IGNORE_CASE,
    )

    private data class ColumnTableConfig(
        val isDualColumn: Boolean,
        val per100gColumnIndex: Int,
        val perServingColumnIndex: Int?,
        val per100gCenterX: Float? = null,
        val perServingCenterX: Float? = null,
    )

    private data class ParsedServingInfo(
        val quantity: Double?,
        val unit: String?,
        val grams: Double?,
    )

    private data class ExtractedNumber(
        val value: Double,
        val hadOcrSubstitution: Boolean,
        val trailingNineWithoutUnitCandidate: Double?,
        val hadExplicitUnit: Boolean,
        val ocrConfidence: Float? = null,
    )

    fun parseSpatial(boxes: List<OcrTextBox>): ParsedNutritionLabel {
        if (boxes.isEmpty()) {
            return emptyResult("")
        }
        val table = OcrSpatialLayoutReconstructor.reconstruct(boxes)
        if (table.rows.isEmpty()) {
            return emptyResult(table.renderedTranscript)
        }

        val lines = table.rows.map { row ->
            normalizeUnicodeFractions(row.text(excludePercentColumn = true))
        }.filter { it.isNotEmpty() }

        val spatialRows = table.rows.filter { row ->
            normalizeUnicodeFractions(row.text(excludePercentColumn = true)).isNotEmpty()
        }

        val tableConfig = if (table.isDualColumn &&
            table.per100gColumnCenterX != null &&
            table.perServingColumnCenterX != null
        ) {
            val per100Idx = if (table.per100gColumnCenterX < table.perServingColumnCenterX) 0 else 1
            ColumnTableConfig(
                isDualColumn = true,
                per100gColumnIndex = per100Idx,
                perServingColumnIndex = 1 - per100Idx,
                per100gCenterX = table.per100gColumnCenterX,
                perServingCenterX = table.perServingColumnCenterX,
            )
        } else {
            detectColumnConfig(lines)
        }

        return parseInternal(
            rawText = table.renderedTranscript,
            lines = lines,
            spatialRows = spatialRows,
            tableConfig = tableConfig,
        )
    }

    fun parse(rawText: String): ParsedNutritionLabel {
        if (rawText.isBlank()) {
            return emptyResult(rawText)
        }
        val lines = preprocessLines(rawText)
        val tableConfig = detectColumnConfig(lines)
        return parseInternal(
            rawText = rawText,
            lines = lines,
            spatialRows = null,
            tableConfig = tableConfig,
        )
    }

    private fun emptyResult(rawText: String): ParsedNutritionLabel = ParsedNutritionLabel(
        basis = NutritionLabelBasis.PER_SERVING,
        kcal = ParsedNutritionField(null, FieldParseConfidence.MISSING),
        proteinG = ParsedNutritionField(null, FieldParseConfidence.MISSING),
        carbsG = ParsedNutritionField(null, FieldParseConfidence.MISSING),
        fatG = ParsedNutritionField(null, FieldParseConfidence.MISSING),
        rawOcrText = rawText,
        detectedValuesCount = 0,
    )

    private fun parseInternal(
        rawText: String,
        lines: List<String>,
        spatialRows: List<SpatialRow>?,
        tableConfig: ColumnTableConfig,
    ): ParsedNutritionLabel {
        val basis = detectBasis(lines, tableConfig)
        val serving = extractServingInfo(lines)

        val columnIndex = if (tableConfig.isDualColumn) tableConfig.per100gColumnIndex else 0

        val kcalExtracted = extractKcal(lines, spatialRows, tableConfig, columnIndex)
        val fatExtracted = extractMacro(
            lines = lines,
            spatialRows = spatialRows,
            primaryRegex = totalFatRegex,
            secondaryRegex = plainFatRegex,
            ignoredRegex = ignoredFatLineRegex,
            tableConfig = tableConfig,
            targetColumnIndex = columnIndex,
        )
        val carbsExtracted = extractMacro(
            lines = lines,
            spatialRows = spatialRows,
            primaryRegex = totalCarbRegex,
            secondaryRegex = plainCarbRegex,
            ignoredRegex = ignoredCarbLineRegex,
            tableConfig = tableConfig,
            targetColumnIndex = columnIndex,
        )
        val proteinExtracted = extractMacro(
            lines = lines,
            spatialRows = spatialRows,
            primaryRegex = proteinRegex,
            secondaryRegex = null,
            ignoredRegex = null,
            tableConfig = tableConfig,
            targetColumnIndex = columnIndex,
        )

        var kcalField: ParsedNutritionField<Double> =
            kcalExtracted?.first ?: ParsedNutritionField(null, FieldParseConfidence.MISSING)
        var fatField: ParsedNutritionField<Double> =
            fatExtracted?.let { toMacroField(it, tableConfig.isDualColumn) }
                ?: ParsedNutritionField(null, FieldParseConfidence.MISSING)
        var carbsField: ParsedNutritionField<Double> =
            carbsExtracted?.let { toMacroField(it, tableConfig.isDualColumn) }
                ?: ParsedNutritionField(null, FieldParseConfidence.MISSING)
        var proteinField: ParsedNutritionField<Double> =
            proteinExtracted?.let { toMacroField(it, tableConfig.isDualColumn) }
                ?: ParsedNutritionField(null, FieldParseConfidence.MISSING)

        // Attempt Atwater-assisted recovery for trailing '9' misread as 'g' (e.g. "89" -> 8g, "249" -> 24g)
        // Only runs for unitless tokens where neither the token nor the row header specified a unit.
        val kcalVal = kcalField.value
        val pVal = proteinField.value
        val cVal = carbsField.value
        val fVal = fatField.value
        if (kcalVal != null && pVal != null && cVal != null && fVal != null) {
            val currentExpected = 4.0 * pVal + 4.0 * cVal + 9.0 * fVal
            if (isAtwaterMismatch(kcalVal, currentExpected)) {
                val pAlt = proteinExtracted?.trailingNineWithoutUnitCandidate ?: pVal
                val cAlt = carbsExtracted?.trailingNineWithoutUnitCandidate ?: cVal
                val fAlt = fatExtracted?.trailingNineWithoutUnitCandidate ?: fVal
                val anyCandidate = pAlt != pVal || cAlt != cVal || fAlt != fVal
                if (anyCandidate) {
                    val altExpected = 4.0 * pAlt + 4.0 * cAlt + 9.0 * fAlt
                    val currentErr = abs(kcalVal - currentExpected)
                    val altErr = abs(kcalVal - altExpected)
                    if (!isAtwaterMismatch(kcalVal, altExpected) || altErr < currentErr * 0.4) {
                        if (pAlt != pVal) {
                            proteinField = ParsedNutritionField(pAlt, FieldParseConfidence.MEDIUM)
                        }
                        if (cAlt != cVal) {
                            carbsField = ParsedNutritionField(cAlt, FieldParseConfidence.MEDIUM)
                        }
                        if (fAlt != fVal) {
                            fatField = ParsedNutritionField(fAlt, FieldParseConfidence.MEDIUM)
                        }
                    }
                }
            }
        }

        // Final Atwater consistency check
        var atwaterWarning: String? = null
        val finalKcal = kcalField.value
        val finalP = proteinField.value
        val finalC = carbsField.value
        val finalF = fatField.value
        if (finalKcal != null && finalP != null && finalC != null && finalF != null) {
            val expectedKcal = 4.0 * finalP + 4.0 * finalC + 9.0 * finalF
            if (isAtwaterMismatch(finalKcal, expectedKcal)) {
                atwaterWarning =
                    "Calories (${finalKcal.roundToInt()} kcal) differ from macros " +
                        "(~${expectedKcal.roundToInt()} kcal). Please verify scanned numbers."
                kcalField = kcalField.copy(confidence = FieldParseConfidence.LOW)
            }
        }

        val detectedCount = listOf(kcalField, proteinField, carbsField, fatField)
            .count { it.value != null }

        return ParsedNutritionLabel(
            basis = basis,
            servingQuantity = serving.quantity,
            servingUnit = serving.unit,
            servingGrams = serving.grams,
            kcal = kcalField,
            proteinG = proteinField,
            carbsG = carbsField,
            fatG = fatField,
            atwaterMismatchWarning = atwaterWarning,
            rawOcrText = rawText,
            detectedValuesCount = detectedCount,
        )
    }

    private fun isAtwaterMismatch(kcal: Double, expectedKcal: Double): Boolean {
        val diff = abs(kcal - expectedKcal)
        val baseline = max(kcal, expectedKcal)
        return diff > ATWATER_DIVERGENCE_KCAL &&
            baseline > 0.0 &&
            (diff / baseline) > ATWATER_DIVERGENCE_RATIO
    }

    private fun normalizeUnicodeFractions(text: String): String = text
        .replace('\u00A0', ' ')
        .replace('\t', ' ')
        .replace("½", " 1/2 ")
        .replace("⅓", " 1/3 ")
        .replace("⅔", " 2/3 ")
        .replace("¼", " 1/4 ")
        .replace("¾", " 3/4 ")
        .replace("⅛", " 1/8 ")
        .trim()

    private fun preprocessLines(rawText: String): List<String> {
        return rawText
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .split('\n')
            .map { normalizeUnicodeFractions(it) }
            .filter { it.isNotEmpty() }
    }

    private fun detectColumnConfig(lines: List<String>): ColumnTableConfig {
        for (line in lines.take(10)) {
            if (dualColumnHeaderRegex.containsMatchIn(line)) {
                val per100Index = line.lowercase().indexOf("100")
                val servingIdx = listOf(
                    line.lowercase().indexOf("serving"),
                    line.lowercase().indexOf("portion"),
                ).filter { it >= 0 }.minOrNull() ?: Int.MAX_VALUE

                return if (per100Index in 0 until servingIdx) {
                    ColumnTableConfig(isDualColumn = true, per100gColumnIndex = 0, perServingColumnIndex = 1)
                } else {
                    ColumnTableConfig(isDualColumn = true, per100gColumnIndex = 1, perServingColumnIndex = 0)
                }
            }
        }
        return ColumnTableConfig(isDualColumn = false, per100gColumnIndex = 0, perServingColumnIndex = null)
    }

    private fun detectBasis(lines: List<String>, tableConfig: ColumnTableConfig): NutritionLabelBasis {
        if (tableConfig.isDualColumn) {
            return NutritionLabelBasis.PER_100G
        }
        val headerSlice = lines.take(10)
        val hasPer100 = headerSlice.any { per100gCueRegex.containsMatchIn(it) }
        if (hasPer100) {
            return NutritionLabelBasis.PER_100G
        }
        return NutritionLabelBasis.PER_SERVING
    }

    private fun extractServingInfo(lines: List<String>): ParsedServingInfo {
        for (i in lines.indices) {
            val line = lines[i]
            if (servingLineSkipRegex.containsMatchIn(line)) {
                continue
            }
            val headerMatch = servingHeaderRegex.find(line)
            val canadianMatch = if (headerMatch == null) canadianPerServingRegex.find(line) else null
            val match = headerMatch ?: canadianMatch ?: continue

            var candidate = match.groupValues[1].trim()
            if (candidate.isEmpty() && i + 1 < lines.size) {
                val nextLine = lines[i + 1].trim()
                if (!energyLineRegex.containsMatchIn(nextLine) &&
                    !servingLineSkipRegex.containsMatchIn(nextLine)
                ) {
                    candidate = nextLine
                }
            }
            if (candidate.isEmpty()) continue

            val parsed = parseServingFragment(candidate)
            if (parsed.grams != null || parsed.unit != null) {
                return parsed
            }
        }

        // Check dual-column header like "Per serving (30g)"
        for (line in lines.take(10)) {
            if (perServingCueRegex.containsMatchIn(line)) {
                val parsed = parseServingFragment(line)
                if (parsed.grams != null || parsed.unit != null) {
                    return parsed
                }
            }
        }

        return ParsedServingInfo(null, null, null)
    }

    private fun parseServingFragment(fragment: String): ParsedServingInfo {
        val cleaned = fragment.replace(whitespaceRegex, " ").trim()

        var grams: Double? = null
        parenWeightRegex.find(cleaned)?.let { match ->
            val rawNum = normalizeNumericToken(match.groupValues[1])?.first
            val unit = match.groupValues[2].lowercase()
            if (rawNum != null && rawNum > 0.0) {
                grams = if (unit.startsWith("oz")) rawNum * 28.3495 else rawNum
            }
        }

        val withoutParens = cleaned.replace(Regex("\\([^)]*\\)"), " ").replace(whitespaceRegex, " ").trim()

        var qty: Double? = null
        var unit: String? = null

        val mixedMatch = mixedFractionUnitRegex.find(withoutParens)
        val fracMatch = if (mixedMatch == null) fractionUnitRegex.find(withoutParens) else null
        val decMatch = if (mixedMatch == null && fracMatch == null) decimalUnitRegex.find(withoutParens) else null

        when {
            mixedMatch != null -> {
                val whole = mixedMatch.groupValues[1].toDoubleOrNull()
                val num = mixedMatch.groupValues[2].toDoubleOrNull()
                val den = mixedMatch.groupValues[3].toDoubleOrNull()
                val rawUnit = cleanServingUnitTail(mixedMatch.groupValues[4])
                if (whole != null && num != null && den != null && den > 0.0) {
                    qty = whole + (num / den)
                    unit = normalizeServingUnit(rawUnit)
                }
            }
            fracMatch != null -> {
                val num = fracMatch.groupValues[1].toDoubleOrNull()
                val den = fracMatch.groupValues[2].toDoubleOrNull()
                val rawUnit = cleanServingUnitTail(fracMatch.groupValues[3])
                if (num != null && den != null && den > 0.0) {
                    qty = num / den
                    unit = normalizeServingUnit(rawUnit)
                }
            }
            decMatch != null -> {
                val parsedQty = normalizeNumericToken(decMatch.groupValues[1])?.first
                val rawUnit = cleanServingUnitTail(decMatch.groupValues[2])
                if (parsedQty != null && parsedQty > 0.0) {
                    val normalizedUnit = normalizeServingUnit(rawUnit)
                    if (normalizedUnit != null) {
                        if (PortionUnitNormalizer.isGramUnit(normalizedUnit)) {
                            if (grams == null) grams = parsedQty
                        } else {
                            qty = parsedQty
                            unit = normalizedUnit
                            if (normalizedUnit == "ml" && grams == null) {
                                grams = parsedQty
                            }
                        }
                    }
                }
            }
        }

        if (grams == null) {
            inlineWeightRegex.find(cleaned)?.let { match ->
                val rawNum = normalizeNumericToken(match.groupValues[1])?.first
                if (rawNum != null && rawNum > 0.0) {
                    grams = rawNum
                }
            }
        }

        return ParsedServingInfo(
            quantity = qty?.takeIf { it.isFinite() && it > 0.0 },
            unit = unit,
            grams = grams?.takeIf { it.isFinite() && it >= 0.1 },
        )
    }

    private fun cleanServingUnitTail(raw: String): String {
        val tokens = raw.trim()
            .split(' ')
            .dropWhile { it.lowercase() in setOf("de", "du", "d'", "of") }
            .takeWhile { token ->
                val lower = token.lowercase().trimEnd('.', ',', ';')
                lower !in setOf("per", "par", "about", "approx", "kcal", "calories", "serving", "container") &&
                    !lower.any { it.isDigit() }
            }
        return tokens.joinToString(" ").trimEnd('.', ',', ';', ':')
    }

    private fun normalizeServingUnit(rawUnit: String): String? {
        if (rawUnit.isBlank()) return null
        val normalized = PortionUnitNormalizer.normalizeUnitLabel(rawUnit)
        return normalized.takeIf { it.isNotBlank() }
    }

    private fun stripCaloriesFromFat(line: String): String {
        return caloriesFromFatSegmentRegex.replace(line, " ").trim()
    }

    private fun extractKcal(
        lines: List<String>,
        spatialRows: List<SpatialRow>?,
        tableConfig: ColumnTableConfig,
        targetColumnIndex: Int,
    ): Pair<ParsedNutritionField<Double>, Boolean>? {
        for (i in lines.indices) {
            val rawLine = lines[i]
            if (footnoteLineRegex.containsMatchIn(rawLine)) {
                continue
            }
            val line = stripCaloriesFromFat(rawLine)
            if (line.isBlank() || !energyLineRegex.containsMatchIn(line)) {
                continue
            }

            val rowConf = spatialRows?.getOrNull(i)?.let { findRowNumericConfidence(it) }

            // When spatial dual-column X centers are known, prefer selecting the cell nearest per-100g center
            val spatialRow = spatialRows?.getOrNull(i)
            if (tableConfig.isDualColumn &&
                spatialRow != null &&
                tableConfig.per100gCenterX != null &&
                tableConfig.perServingCenterX != null
            ) {
                val chosenCell = pickDualColumnSpatialCell(
                    row = spatialRow,
                    targetX = tableConfig.per100gCenterX,
                    otherX = tableConfig.perServingCenterX,
                )
                if (chosenCell != null) {
                    parseEnergyFromSegment(
                        segment = stripCaloriesFromFat(chosenCell.text),
                        isDualColumn = true,
                        ocrConfidence = chosenCell.confidence,
                    )?.let { return it }
                }
            }

            val segments = splitColumns(line, tableConfig.isDualColumn)
                .filter { segment -> segment.any { ch -> ch in '0'..'9' } }
            val chosen = if (tableConfig.isDualColumn && segments.size >= 2) {
                segments.getOrElse(targetColumnIndex) { segments.first() }
            } else {
                line
            }

            parseEnergyFromSegment(chosen, tableConfig.isDualColumn, rowConf)?.let { return it }

            // Dual-column lines may put both kcal/kJ tokens separated only by spaces on the same line
            if (tableConfig.isDualColumn) {
                val kcalMatches = kcalValueRegex.findAll(line).toList()
                if (kcalMatches.size >= 2) {
                    val m = kcalMatches.getOrElse(targetColumnIndex) { kcalMatches.first() }
                    normalizeNumericToken(m.groupValues[1])?.let { (value, _) ->
                        if (value in 0.0..MAX_KCAL) {
                            return ParsedNutritionField(
                                value = value,
                                confidence = blendConfidence(FieldParseConfidence.MEDIUM, rowConf),
                            ) to true
                        }
                    }
                }
                val kjMatches = kjValueRegex.findAll(line).toList()
                if (kjMatches.size >= 2) {
                    val m = kjMatches.getOrElse(targetColumnIndex) { kjMatches.first() }
                    normalizeNumericToken(m.groupValues[1])?.let { (kjValue, _) ->
                        val kcal = roundToOneDecimal(kjValue / KJ_PER_KCAL)
                        if (kcal in 0.0..MAX_KCAL) {
                            return ParsedNutritionField(
                                value = kcal,
                                confidence = blendConfidence(FieldParseConfidence.MEDIUM, rowConf),
                            ) to true
                        }
                    }
                }
            }

            // Lookahead 1 line if "Calories" header sits alone above its number
            if (i + 1 < lines.size) {
                val nextLine = stripCaloriesFromFat(lines[i + 1])
                if (nextLine.isNotEmpty() &&
                    !footnoteLineRegex.containsMatchIn(nextLine) &&
                    !ignoredFatLineRegex.containsMatchIn(nextLine) &&
                    !totalFatRegex.containsMatchIn(nextLine)
                ) {
                    val nextConf = spatialRows?.getOrNull(i + 1)?.let { findRowNumericConfidence(it) }
                    parseEnergyFromSegment(nextLine, tableConfig.isDualColumn, nextConf)?.let { return it }
                    val strippedNext = percentTokenRegex.replace(nextLine, " ").trim()
                    if (strippedNext.matches(Regex("^[0-9OoIl|Ss]+(?:[.,][0-9OoIl|Ss]+)?$"))) {
                        normalizeNumericToken(strippedNext)?.let { (value, _) ->
                            if (value in 0.0..MAX_KCAL) {
                                return ParsedNutritionField(
                                    value = value,
                                    confidence = blendConfidence(FieldParseConfidence.MEDIUM, nextConf),
                                ) to false
                            }
                        }
                    }
                }
            }
        }
        return null
    }

    private fun parseEnergyFromSegment(
        segment: String,
        isDualColumn: Boolean,
        ocrConfidence: Float?,
    ): Pair<ParsedNutritionField<Double>, Boolean>? {
        val cleaned = percentTokenRegex.replace(segment, " ")

        kcalValueRegex.find(cleaned)?.let { match ->
            normalizeNumericToken(match.groupValues[1])?.let { (value, substituted) ->
                if (value in 0.0..MAX_KCAL) {
                    val baseConf = if (substituted || isDualColumn) {
                        FieldParseConfidence.MEDIUM
                    } else {
                        FieldParseConfidence.HIGH
                    }
                    return ParsedNutritionField(value, blendConfidence(baseConf, ocrConfidence)) to false
                }
            }
        }

        kjValueRegex.find(cleaned)?.let { match ->
            normalizeNumericToken(match.groupValues[1])?.let { (kjValue, _) ->
                val kcal = roundToOneDecimal(kjValue / KJ_PER_KCAL)
                if (kcal in 0.0..MAX_KCAL) {
                    return ParsedNutritionField(
                        kcal,
                        blendConfidence(FieldParseConfidence.MEDIUM, ocrConfidence),
                    ) to false
                }
            }
        }

        caloriesBareNumberRegex.find(cleaned)?.let { match ->
            val headerUnit = (match.groupValues[1].ifBlank { match.groupValues[2] }).lowercase()
            normalizeNumericToken(match.groupValues[3])?.let { (rawVal, substituted) ->
                val value = if (headerUnit == "kj") roundToOneDecimal(rawVal / KJ_PER_KCAL) else rawVal
                if (value in 0.0..MAX_KCAL) {
                    val baseConf = if (substituted || isDualColumn || headerUnit == "kj") {
                        FieldParseConfidence.MEDIUM
                    } else {
                        FieldParseConfidence.HIGH
                    }
                    return ParsedNutritionField(value, blendConfidence(baseConf, ocrConfidence)) to false
                }
            }
        }

        return null
    }

    private fun extractMacro(
        lines: List<String>,
        spatialRows: List<SpatialRow>?,
        primaryRegex: Regex,
        secondaryRegex: Regex?,
        ignoredRegex: Regex?,
        tableConfig: ColumnTableConfig,
        targetColumnIndex: Int,
    ): ExtractedNumber? {
        var secondaryMatch: ExtractedNumber? = null

        for (i in lines.indices) {
            val line = lines[i]
            if (footnoteLineRegex.containsMatchIn(line)) continue
            if (ignoredRegex != null && ignoredRegex.containsMatchIn(line)) continue

            val isPrimary = primaryRegex.containsMatchIn(line)
            val isSecondary = !isPrimary && secondaryRegex != null && secondaryRegex.containsMatchIn(line)
            if (!isPrimary && !isSecondary) continue

            val activeKeywordRegex = if (isPrimary) primaryRegex else secondaryRegex!!
            val spatialRow = spatialRows?.getOrNull(i)
            val rowConf = spatialRow?.let { findRowNumericConfidence(it) }

            val extracted = extractSpatialDualColumnMacro(
                line = line,
                spatialRow = spatialRow,
                keywordRegex = activeKeywordRegex,
                tableConfig = tableConfig,
            ) ?: extractNumberFromMacroLine(
                line = line,
                tableConfig = tableConfig,
                targetColumnIndex = targetColumnIndex,
                keywordRegex = activeKeywordRegex,
                ocrConfidence = rowConf,
            ) ?: if (i + 1 < lines.size) {
                val nextRow = spatialRows?.getOrNull(i + 1)
                val nextConf = nextRow?.let { findRowNumericConfidence(it) }
                extractNumberFromMacroLine(
                    line = lines[i + 1],
                    tableConfig = tableConfig,
                    targetColumnIndex = targetColumnIndex,
                    keywordRegex = null,
                    ocrConfidence = nextConf,
                )
            } else {
                null
            }

            if (extracted != null) {
                if (isPrimary) {
                    return extracted
                } else if (secondaryMatch == null) {
                    secondaryMatch = extracted
                }
            }
        }

        return secondaryMatch
    }

    private fun extractSpatialDualColumnMacro(
        line: String,
        spatialRow: SpatialRow?,
        keywordRegex: Regex,
        tableConfig: ColumnTableConfig,
    ): ExtractedNumber? {
        if (!tableConfig.isDualColumn ||
            spatialRow == null ||
            tableConfig.per100gCenterX == null ||
            tableConfig.perServingCenterX == null
        ) {
            return null
        }

        val headerUnit = detectDeclaredHeaderUnit(line, keywordRegex)
        val chosenCell = pickDualColumnSpatialCell(
            row = spatialRow,
            targetX = tableConfig.per100gCenterX,
            otherX = tableConfig.perServingCenterX,
        ) ?: return null

        return parseFirstMacroNumber(
            text = percentTokenRegex.replace(chosenCell.text, " "),
            declaredHeaderUnit = headerUnit,
            ocrConfidence = chosenCell.confidence,
        )
    }

    private fun pickDualColumnSpatialCell(
        row: SpatialRow,
        targetX: Float,
        otherX: Float,
    ): SpatialCell? {
        val numericCells = row.cells.filter { cell ->
            !cell.isPercentColumn && cell.text.any { it in '0'..'9' }
        }
        if (numericCells.size < 2) return null
        val targetCells = numericCells.filter { cell ->
            abs(cell.centerX - targetX) <= abs(cell.centerX - otherX)
        }
        return targetCells.minByOrNull { abs(it.centerX - targetX) }
    }

    private fun detectDeclaredHeaderUnit(line: String, keywordRegex: Regex?): String? {
        if (keywordRegex == null) return null
        val match = keywordRegex.find(line) ?: return null
        val afterKeyword = line.substring(match.range.last + 1)
        val headerMatch = leadingHeaderUnitRegex.find(afterKeyword) ?: return null
        return headerMatch.groupValues[1].ifBlank { headerMatch.groupValues[2] }.trim().lowercase()
    }

    private fun extractNumberFromMacroLine(
        line: String,
        tableConfig: ColumnTableConfig,
        targetColumnIndex: Int,
        keywordRegex: Regex?,
        ocrConfidence: Float?,
    ): ExtractedNumber? {
        val withoutPercents = percentTokenRegex.replace(line, " ")
        var declaredHeaderUnit: String? = null
        val searchText = if (keywordRegex != null) {
            val match = keywordRegex.find(withoutPercents)
            if (match != null) {
                val tail = withoutPercents.substring(match.range.last + 1)
                val headerUnitMatch = leadingHeaderUnitRegex.find(tail)
                if (headerUnitMatch != null) {
                    declaredHeaderUnit = headerUnitMatch.groupValues[1]
                        .ifBlank { headerUnitMatch.groupValues[2] }
                        .trim()
                        .lowercase()
                    tail.substring(headerUnitMatch.range.last + 1)
                } else {
                    tail
                }
            } else {
                withoutPercents
            }
        } else {
            withoutPercents
        }

        if (tableConfig.isDualColumn) {
            val pipeOrWideCols = splitColumns(searchText, isDualColumn = true)
            if (pipeOrWideCols.size >= 2) {
                val chosen = pipeOrWideCols.getOrElse(targetColumnIndex) { pipeOrWideCols.first() }
                parseFirstMacroNumber(chosen, declaredHeaderUnit, ocrConfidence)?.let { return it }
            }

            val allMatches = numericTokenWithOptionalUnitRegex.findAll(searchText)
                .mapNotNull { match ->
                    toExtractedMacroNumber(
                        rawNumber = match.groupValues[1],
                        rawUnit = match.groupValues[2],
                        declaredHeaderUnit = declaredHeaderUnit,
                        ocrConfidence = ocrConfidence,
                    )
                }
                .toList()
            if (allMatches.size >= 2) {
                return allMatches.getOrElse(targetColumnIndex) { allMatches.first() }
            }
        }

        return parseFirstMacroNumber(searchText, declaredHeaderUnit, ocrConfidence)
    }

    private fun parseFirstMacroNumber(
        text: String,
        declaredHeaderUnit: String?,
        ocrConfidence: Float?,
    ): ExtractedNumber? {
        return numericTokenWithOptionalUnitRegex.findAll(text)
            .mapNotNull { match ->
                toExtractedMacroNumber(
                    rawNumber = match.groupValues[1],
                    rawUnit = match.groupValues[2],
                    declaredHeaderUnit = declaredHeaderUnit,
                    ocrConfidence = ocrConfidence,
                )
            }
            .firstOrNull()
    }

    private fun findRowNumericConfidence(row: SpatialRow): Float? {
        val numericConfs = row.cells
            .filter { !it.isPercentColumn && it.text.any { ch -> ch in '0'..'9' } }
            .map { it.confidence }
        return numericConfs.minOrNull()
    }

    private fun blendConfidence(
        parserConfidence: FieldParseConfidence,
        ocrConfidence: Float?,
    ): FieldParseConfidence {
        if (ocrConfidence == null) return parserConfidence
        val ocrLevel = when {
            ocrConfidence >= 0.80f -> FieldParseConfidence.HIGH
            ocrConfidence >= 0.58f -> FieldParseConfidence.MEDIUM
            else -> FieldParseConfidence.LOW
        }
        return if (confidenceRank(ocrLevel) < confidenceRank(parserConfidence)) {
            ocrLevel
        } else {
            parserConfidence
        }
    }

    private fun confidenceRank(conf: FieldParseConfidence): Int = when (conf) {
        FieldParseConfidence.MISSING -> 0
        FieldParseConfidence.LOW -> 1
        FieldParseConfidence.MEDIUM -> 2
        FieldParseConfidence.HIGH -> 3
    }

    private val ocrDigitSubstitutes = charArrayOf('O', 'o', 'l', 'I', '|', 'S', 's')

    private fun toExtractedMacroNumber(
        rawNumber: String,
        rawUnit: String,
        declaredHeaderUnit: String? = null,
        ocrConfidence: Float? = null,
    ): ExtractedNumber? {
        val inlineUnit = rawUnit.trim().lowercase()
        val effectiveUnit = inlineUnit.ifEmpty { declaredHeaderUnit.orEmpty() }
        val hasExplicitUnit = effectiveUnit.isNotEmpty()
        if (inlineUnit == "kj" || inlineUnit == "kcal") return null

        val trimmedNum = rawNumber.trim()
        val hasAsciiDigit = trimmedNum.any { it in '0'..'9' }
        val allowDigitlessOcr = !hasAsciiDigit &&
            hasExplicitUnit &&
            trimmedNum.length in 1..4 &&
            trimmedNum.all { it in ocrDigitSubstitutes || it == '.' || it == ',' } &&
            trimmedNum.any { it in ocrDigitSubstitutes }
        if (!hasAsciiDigit && !allowDigitlessOcr) {
            return null
        }

        val (normalizedValue, substituted) = normalizeNumericToken(
            raw = rawNumber,
            allowDigitlessOcrSubstitutes = allowDigitlessOcr,
        ) ?: return null
        val isMg = effectiveUnit == "mg"
        val valueInGrams = if (isMg) normalizedValue / 1000.0 else normalizedValue
        if (!valueInGrams.isFinite() || valueInGrams !in 0.0..MAX_MACRO_G) {
            return null
        }

        // Obvious trailing '9' misread as 'g' ONLY when neither the token nor the row header specified a unit:
        // e.g. "09" -> 0g, or "12.59" (2 decimal places ending in 9 with no unit on a macro line) -> 12.5g
        if (!hasExplicitUnit) {
            val cleanedToken = rawNumber.trim()
            if (cleanedToken.length >= 2 && cleanedToken.startsWith("0") &&
                !cleanedToken.startsWith("0.") && !cleanedToken.startsWith("0,") &&
                cleanedToken.endsWith("9")
            ) {
                val stripped = cleanedToken.dropLast(1)
                val recovered = normalizeNumericToken(stripped)?.first
                if (recovered != null && recovered in 0.0..MAX_MACRO_G) {
                    return ExtractedNumber(
                        value = recovered,
                        hadOcrSubstitution = true,
                        trailingNineWithoutUnitCandidate = null,
                        hadExplicitUnit = false,
                        ocrConfidence = ocrConfidence,
                    )
                }
            }
            if (cleanedToken.contains('.') || cleanedToken.contains(',')) {
                val dotNormalized = cleanedToken.replace(',', '.')
                val dotIdx = dotNormalized.indexOf('.')
                if (dotIdx >= 0 && dotNormalized.length - dotIdx - 1 == 2 && dotNormalized.endsWith('9')) {
                    val stripped = dotNormalized.dropLast(1)
                    val recovered = normalizeNumericToken(stripped)?.first
                    if (recovered != null && recovered in 0.0..MAX_MACRO_G) {
                        return ExtractedNumber(
                            value = recovered,
                            hadOcrSubstitution = true,
                            trailingNineWithoutUnitCandidate = null,
                            hadExplicitUnit = false,
                            ocrConfidence = ocrConfidence,
                        )
                    }
                }
            }
        }

        val trailingNineCandidate = if (!hasExplicitUnit &&
            rawNumber.trim().length >= 2 &&
            rawNumber.trim().endsWith('9') &&
            !rawNumber.contains('.') &&
            !rawNumber.contains(',')
        ) {
            normalizeNumericToken(rawNumber.trim().dropLast(1))?.first
                ?.takeIf { it in 0.0..MAX_MACRO_G }
        } else {
            null
        }

        return ExtractedNumber(
            value = valueInGrams,
            hadOcrSubstitution = substituted,
            trailingNineWithoutUnitCandidate = trailingNineCandidate,
            hadExplicitUnit = hasExplicitUnit,
            ocrConfidence = ocrConfidence,
        )
    }

    private fun toMacroField(
        extracted: ExtractedNumber,
        isDualColumn: Boolean,
    ): ParsedNutritionField<Double> {
        val baseConfidence = if (extracted.hadOcrSubstitution || isDualColumn || !extracted.hadExplicitUnit) {
            FieldParseConfidence.MEDIUM
        } else {
            FieldParseConfidence.HIGH
        }
        return ParsedNutritionField(
            value = extracted.value,
            confidence = blendConfidence(baseConfidence, extracted.ocrConfidence),
        )
    }

    private fun splitColumns(line: String, isDualColumn: Boolean): List<String> {
        if (!isDualColumn) return listOf(line)
        if (line.contains('|')) {
            val parts = line.split('|').map { it.trim() }.filter { it.isNotEmpty() }
            if (parts.size >= 2) return parts
        }
        val spaced = line.split(multiSpaceColumnRegex).map { it.trim() }.filter { it.isNotEmpty() }
        return if (spaced.size >= 2) spaced else listOf(line)
    }

    internal fun normalizeNumericToken(
        raw: String,
        allowDigitlessOcrSubstitutes: Boolean = false,
    ): Pair<Double, Boolean>? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null

        val hasAsciiDigit = trimmed.any { it in '0'..'9' }
        if (!hasAsciiDigit && !(allowDigitlessOcrSubstitutes && trimmed.length in 1..4)) {
            return null
        }

        var substituted = false
        val sb = StringBuilder(trimmed.length)
        for (ch in trimmed) {
            when (ch) {
                in '0'..'9' -> sb.append(ch)
                '.' -> sb.append('.')
                ',' -> sb.append(',')
                'O', 'o' -> {
                    sb.append('0')
                    substituted = true
                }
                'l', 'I', '|' -> {
                    sb.append('1')
                    substituted = true
                }
                'S', 's' -> {
                    sb.append('5')
                    substituted = true
                }
                else -> return null
            }
        }

        var normalized = sb.toString()
        if (normalized.none { it in '0'..'9' }) return null

        if (normalized.contains(',')) {
            val commaIndex = normalized.lastIndexOf(',')
            val decimalsAfterComma = normalized.length - commaIndex - 1
            if (decimalsAfterComma in 1..2 && !normalized.contains('.')) {
                normalized = normalized.replace(',', '.')
                substituted = true
            } else if (decimalsAfterComma == 3) {
                normalized = normalized.replace(",", "")
                substituted = true
            } else {
                normalized = normalized.replace(',', '.')
                substituted = true
            }
        }

        val parsed = normalized.toDoubleOrNull() ?: return null
        if (!parsed.isFinite() || parsed < 0.0) return null
        return parsed to substituted
    }

    private fun roundToOneDecimal(value: Double): Double =
        (value * 10.0).roundToInt() / 10.0
}
