package com.kcalio.app.domain.model

import kotlinx.serialization.Serializable
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale
import kotlin.math.abs

enum class StandardPortionUnit(
    val singular: String,
    val plural: String,
    val isWeightUnit: Boolean = false,
    val fixedGrams: Double? = null,
) {
    GRAM("g", "g", isWeightUnit = true, fixedGrams = 1.0),
    OUNCE("oz", "oz", isWeightUnit = true, fixedGrams = 28.3495),
    PIECE("piece", "pieces"),
    SLICE("slice", "slices"),
    SERVING("serving", "servings"),
    STICK("stick", "sticks"),
    WHOLE("whole", "whole"),
    BAR("bar", "bars"),
    PACK("pack", "packs"),
    CAN("can", "cans"),
    BOTTLE("bottle", "bottles"),
    SANDWICH("sandwich", "sandwiches"),
    BURGER("burger", "burgers"),
    PIE("pie", "pies"),
    CUP("cup", "cups"),
    BOWL("bowl", "bowls"),
    TBSP("tbsp", "tbsp"),
    TSP("tsp", "tsp"),
    SCOOP("scoop", "scoops"),
    ML("ml", "ml"),
    FL_OZ("fl oz", "fl oz"),
}

@Serializable
data class FoodPortion(
    val id: Long = 0L,
    val unitLabel: String,
    val gramsPerUnit: Double,
    val defaultQuantity: Double = 1.0,
    val sortOrder: Int = 0,
    val isUniversal: Boolean = false,
) {
    val pluralLabel: String
        get() = PortionUnitNormalizer.pluralize(unitLabel)

    val defaultTotalGrams: Double
        get() = gramsPerUnit * defaultQuantity
}

object PortionUnitNormalizer {

    private val whitespaceRegex = Regex("\\s+")
    private val leadingCountRegex = Regex("^\\d+(?:\\.\\d+)?(?:\\s*/\\s*\\d+(?:\\.\\d+)?)?\\s+([^/\\s].*)$")
    private val attachedWeightRegex = Regex("^\\d+(?:\\.\\d+)?\\s*(g|grams?|gm|gms|oz|ounces?)$", RegexOption.IGNORE_CASE)
    private val servingDecimalRegex = Regex("^(\\d+(?:\\.\\d+)?)(?:\\s+([a-zA-Z].*)|([a-zA-Z]+))$")
    private val servingFractionRegex = Regex("^(\\d+)\\s*/\\s*(\\d+)\\s+([a-zA-Z].*)$")

    private val standardBySingular: Map<String, StandardPortionUnit> =
        StandardPortionUnit.entries.associateBy { it.singular }

    private val aliasToSingular: Map<String, String> = buildMap {
        StandardPortionUnit.entries.forEach { unit ->
            put(unit.singular, unit.singular)
            put(unit.plural, unit.singular)
        }
        // Weight aliases
        listOf("g", "gram", "grams", "gm", "gms", "gr").forEach { put(it, "g") }
        listOf("oz", "ounce", "ounces").forEach { put(it, "oz") }
        listOf(
            "fl oz",
            "fl. oz",
            "fl. oz.",
            "fl_oz",
            "fl-oz",
            "floz",
            "fluid ounce",
            "fluid ounces",
        ).forEach { put(it, "fl oz") }

        // Volume / spoon aliases
        listOf("ml", "milliliter", "milliliters", "millilitre", "millilitres").forEach { put(it, "ml") }
        listOf("tbsp", "tbs", "tb", "tablespoon", "tablespoons").forEach { put(it, "tbsp") }
        listOf("tsp", "teaspoon", "teaspoons").forEach { put(it, "tsp") }
        listOf("cup", "cups", "c").forEach { put(it, "cup") }

        // Countable standard aliases
        listOf("piece", "pieces", "pc", "pcs", "pce").forEach { put(it, "piece") }
        listOf("slice", "slices", "sl", "slc").forEach { put(it, "slice") }
        listOf("serving", "servings", "srv", "svg").forEach { put(it, "serving") }
        listOf("stick", "sticks").forEach { put(it, "stick") }
        listOf("whole", "wholes").forEach { put(it, "whole") }
        listOf("bar", "bars").forEach { put(it, "bar") }
        listOf("pack", "packs", "pkg", "pkgs").forEach { put(it, "pack") }
        listOf("can", "cans").forEach { put(it, "can") }
        listOf("bottle", "bottles", "btl", "btls").forEach { put(it, "bottle") }
        listOf("sandwich", "sandwiches").forEach { put(it, "sandwich") }
        listOf("burger", "burgers").forEach { put(it, "burger") }
        listOf("pie", "pies").forEach { put(it, "pie") }
        listOf("bowl", "bowls").forEach { put(it, "bowl") }
        listOf("scoop", "scoops").forEach { put(it, "scoop") }

        // Common custom/food singularizations
        put("plates", "plate")
        put("orders", "order")
        put("packets", "packet")
        put("pouches", "pouch")
        put("containers", "container")
        put("patties", "patty")
        put("berries", "berry")
        put("cookies", "cookie")
        put("brownies", "brownie")
        put("leaves", "leaf")
        put("loaves", "loaf")
        put("halves", "half")
        put("glasses", "glass")
        put("boxes", "box")
        put("dishes", "dish")
        put("bunches", "bunch")
        put("pinches", "pinch")
        put("dashes", "dash")
        put("skewers", "skewer")
        put("links", "link")
        put("wedges", "wedge")
        put("fillets", "fillet")
        put("cloves", "clove")
        put("stalks", "stalk")
        put("sprigs", "sprig")
        put("tubs", "tub")
        put("jars", "jar")
        put("bags", "bag")
        put("mugs", "mug")
        put("sheets", "sheet")
        put("squares", "square")
        put("strips", "strip")
        put("cubes", "cube")
        put("balls", "ball")
        put("eggs", "egg")
        put("pods", "pod")
        put("beans", "bean")
        put("nuts", "nut")
        put("muffins", "muffin")
        put("rolls", "roll")
        put("buns", "bun")
        put("tortillas", "tortilla")
        put("tacos", "taco")
        put("nuggets", "nugget")
        put("wings", "wing")
        put("strips", "strip")
        put("drops", "drop")
        put("handfuls", "handful")
        put("series", "series")
        put("species", "species")
    }

    private val invariantCustomUnits = setOf("each", "small", "medium", "large", "regular")

    fun normalizeUnitLabel(raw: String): String {
        val collapsed = raw.trim().replace(whitespaceRegex, " ")
        if (collapsed.isEmpty()) return ""

        val withoutLeadingCount = leadingCountRegex.matchEntire(collapsed)?.groupValues?.get(1) ?: collapsed
        if (withoutLeadingCount == "T") return "tbsp"
        if (withoutLeadingCount == "t") return "tsp"

        attachedWeightRegex.matchEntire(withoutLeadingCount)?.let { match ->
            val unitToken = match.groupValues[1].lowercase(Locale.ROOT)
            return aliasToSingular[unitToken] ?: unitToken
        }

        val lower = withoutLeadingCount.lowercase(Locale.ROOT)
        aliasToSingular[lower]?.let { return it }

        // Generic plural-to-singular fallback for custom food units
        if (lower.length > 3 && !lower.endsWith("ss") && !lower.endsWith("us") && !lower.endsWith("is")) {
            if (lower.endsWith("ies") &&
                lower.length > 4 &&
                lower !in setOf("series", "species")
            ) {
                return lower.dropLast(3) + "y"
            }
            if (lower.endsWith("oes") && lower.length > 4) {
                return lower.dropLast(2)
            }
            if (lower.endsWith("es")) {
                val stem = lower.dropLast(2)
                if (stem.endsWith("sh") ||
                    stem.endsWith("ch") ||
                    stem.endsWith("x") ||
                    stem.endsWith("z") ||
                    stem.endsWith("ss")
                ) {
                    return stem
                }
            }
            if (lower.endsWith("s")) {
                return lower.dropLast(1)
            }
        }
        return lower
    }

    fun pluralize(singular: String): String {
        val norm = normalizeUnitLabel(singular)
        if (norm.isEmpty()) return ""
        standardBySingular[norm]?.let { return it.plural }
        if (norm in invariantCustomUnits) return norm

        return when {
            norm == "leaf" -> "leaves"
            norm == "loaf" -> "loaves"
            norm == "half" -> "halves"
            norm.endsWith("s") ||
                norm.endsWith("x") ||
                norm.endsWith("z") ||
                norm.endsWith("ch") ||
                norm.endsWith("sh") -> "${norm}es"
            norm.length >= 2 &&
                norm.endsWith("y") &&
                norm[norm.length - 2] !in charArrayOf('a', 'e', 'i', 'o', 'u') ->
                "${norm.dropLast(1)}ies"
            else -> "${norm}s"
        }
    }

    fun parseServingLabel(label: String, totalGrams: Double): Pair<Double, String>? {
        if (!totalGrams.isFinite() || totalGrams < 0.0) return null
        val collapsed = label.trim().replace(whitespaceRegex, " ")
        if (collapsed.isEmpty()) return null

        val fractionMatch = servingFractionRegex.matchEntire(collapsed)
        if (fractionMatch != null) {
            val numerator = fractionMatch.groupValues[1].toDoubleOrNull() ?: return null
            val denominator = fractionMatch.groupValues[2].toDoubleOrNull() ?: return null
            if (denominator <= 0.0) return null
            val quantity = numerator / denominator
            val unit = normalizeUnitLabel(fractionMatch.groupValues[3])
            if (!quantity.isFinite() || quantity <= 0.0 || unit.isEmpty() || isGramUnit(unit)) {
                return null
            }
            return quantity to unit
        }

        val decimalMatch = servingDecimalRegex.matchEntire(collapsed) ?: return null
        val quantity = decimalMatch.groupValues[1].toDoubleOrNull() ?: return null
        val rawUnit = decimalMatch.groupValues[2].ifEmpty { decimalMatch.groupValues[3] }
        val unit = normalizeUnitLabel(rawUnit)
        if (!quantity.isFinite() || quantity <= 0.0 || unit.isEmpty() || isGramUnit(unit)) {
            return null
        }
        return quantity to unit
    }

    fun buildAvailablePortions(foodPortions: List<FoodPortion>): List<FoodPortion> {
        val seenUnits = HashSet<String>()
        val foodSpecific = foodPortions
            .sortedBy { it.sortOrder }
            .mapNotNull { portion ->
                val normalized = normalizeUnitLabel(portion.unitLabel)
                if (normalized.isEmpty() || isGramUnit(normalized)) {
                    null
                } else if (seenUnits.add(normalized.lowercase(Locale.ROOT))) {
                    portion.copy(unitLabel = normalized, isUniversal = false)
                } else {
                    null
                }
            }

        val nextSortStart = (foodSpecific.maxOfOrNull { it.sortOrder } ?: -1) + 1
        val universalGram = FoodPortion(
            id = 0L,
            unitLabel = StandardPortionUnit.GRAM.singular,
            gramsPerUnit = StandardPortionUnit.GRAM.fixedGrams ?: 1.0,
            defaultQuantity = 100.0,
            sortOrder = nextSortStart,
            isUniversal = true,
        )
        if (StandardPortionUnit.OUNCE.singular in seenUnits) {
            return foodSpecific + universalGram
        }

        val universalOunce = FoodPortion(
            id = 0L,
            unitLabel = StandardPortionUnit.OUNCE.singular,
            gramsPerUnit = StandardPortionUnit.OUNCE.fixedGrams ?: 28.3495,
            defaultQuantity = 1.0,
            sortOrder = nextSortStart + 1,
            isUniversal = true,
        )

        return foodSpecific + universalGram + universalOunce
    }

    fun isGramUnit(unit: String?): Boolean {
        return unit != null && normalizeUnitLabel(unit).equals(StandardPortionUnit.GRAM.singular, ignoreCase = true)
    }
}

object PortionFormatter {

    fun formatQuantity(quantity: Double): String {
        if (!quantity.isFinite()) return "0"
        val normalized = if (quantity == 0.0) 0.0 else quantity
        val decimal = BigDecimal.valueOf(normalized)
            .setScale(2, RoundingMode.HALF_UP)
        if (decimal.compareTo(BigDecimal.ZERO) == 0) {
            return "0"
        }
        return decimal.stripTrailingZeros().toPlainString()
    }

    fun formatQuantityWithUnit(quantity: Double, unitLabel: String): String {
        val qtyText = formatQuantity(quantity)
        val normalized = PortionUnitNormalizer.normalizeUnitLabel(unitLabel)
        if (normalized.isEmpty()) return qtyText
        if (PortionUnitNormalizer.isGramUnit(normalized)) {
            return "${qtyText}g"
        }
        val displayUnit = if (qtyText == "1") {
            normalized
        } else {
            PortionUnitNormalizer.pluralize(normalized)
        }
        return "$qtyText $displayUnit"
    }

    fun formatDiaryPortion(
        grams: Double,
        portionQuantity: Double?,
        portionUnit: String?,
    ): String? {
        val hasValidPortion = portionQuantity != null &&
            portionQuantity.isFinite() &&
            portionQuantity > 0.0 &&
            !portionUnit.isNullOrBlank() &&
            !PortionUnitNormalizer.isGramUnit(portionUnit)
        val hasValidGrams = grams.isFinite() && grams > 0.0

        return when {
            hasValidPortion && hasValidGrams ->
                "${formatQuantityWithUnit(portionQuantity, portionUnit)} · ${formatQuantity(grams)}g"
            hasValidPortion && !hasValidGrams ->
                formatQuantityWithUnit(portionQuantity, portionUnit)
            !hasValidPortion && hasValidGrams ->
                "${formatQuantity(grams)}g"
            else -> null
        }
    }

    fun formatHeroEquivalenceBadge(
        quantity: Double,
        unitLabel: String,
        totalGrams: Double,
        defaultPortion: FoodPortion?,
    ): String {
        val safeGrams = if (totalGrams.isFinite() && totalGrams > 0.0) totalGrams else 0.0
        if (!PortionUnitNormalizer.isGramUnit(unitLabel)) {
            return "${formatQuantity(safeGrams)}g"
        }
        if (defaultPortion != null &&
            !PortionUnitNormalizer.isGramUnit(defaultPortion.unitLabel) &&
            defaultPortion.gramsPerUnit.isFinite() &&
            defaultPortion.gramsPerUnit > 0.0 &&
            safeGrams > 0.0
        ) {
            val equivQty = safeGrams / defaultPortion.gramsPerUnit
            return formatQuantityWithUnit(equivQty, defaultPortion.unitLabel)
        }
        return "${formatQuantity(safeGrams)}g"
    }

    fun formatServingChipLabel(portion: FoodPortion): String {
        if (PortionUnitNormalizer.isGramUnit(portion.unitLabel)) {
            return "${formatQuantity(portion.defaultTotalGrams)}g"
        }
        val portionText = formatQuantityWithUnit(portion.defaultQuantity, portion.unitLabel)
        val gramsText = "${formatQuantity(portion.defaultTotalGrams)}g"
        return "$portionText · $gramsText"
    }
}

internal fun legacyServingToPortions(
    defaultServingLabel: String,
    defaultServingGrams: Double,
): List<FoodPortion> {
    if (!defaultServingGrams.isFinite() || defaultServingGrams < 0.1) return emptyList()
    val parsed = PortionUnitNormalizer.parseServingLabel(defaultServingLabel, defaultServingGrams)
    if (parsed != null) {
        val (qty, unit) = parsed
        val perUnit = defaultServingGrams / qty
        if (perUnit.isFinite() && perUnit >= 0.1 && perUnit <= 1_000_000_000.0) {
            return listOf(
                FoodPortion(
                    unitLabel = unit,
                    gramsPerUnit = perUnit,
                    defaultQuantity = qty,
                    sortOrder = 0,
                )
            )
        }
    }
    val trimmed = defaultServingLabel.trim()
    if ((trimmed.isEmpty() || trimmed.equals("100g", ignoreCase = true)) &&
        abs(defaultServingGrams - 100.0) < 0.01
    ) {
        return emptyList()
    }
    return if (defaultServingGrams <= 1_000_000_000.0) {
        listOf(
            FoodPortion(
                unitLabel = StandardPortionUnit.SERVING.singular,
                gramsPerUnit = defaultServingGrams,
                defaultQuantity = 1.0,
                sortOrder = 0,
            )
        )
    } else {
        emptyList()
    }
}
