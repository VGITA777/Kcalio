package com.kcalio.app.data.barcode

import com.kcalio.app.data.repository.ValidationGuards
import com.kcalio.app.domain.model.BarcodeLookupResult
import com.kcalio.app.domain.model.BarcodeNormalizer
import com.kcalio.app.domain.model.BarcodeProduct
import com.kcalio.app.domain.model.BarcodeProductSource
import com.kcalio.app.domain.model.FoodPortion
import com.kcalio.app.domain.model.PortionUnitNormalizer
import com.kcalio.app.domain.model.StandardPortionUnit
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import java.util.Locale
import kotlin.math.abs

sealed interface OpenFoodFactsParseResult {
    data class Complete(val product: BarcodeProduct) : OpenFoodFactsParseResult
    data class Partial(val metadata: BarcodeLookupResult.PartialMetadata) : OpenFoodFactsParseResult
    data object Empty : OpenFoodFactsParseResult
}

object OpenFoodFactsParser {

    private const val KJ_PER_KCAL = 4.184
    private const val GRAMS_PER_OUNCE = 28.3495
    private const val PREPARED_SUFFIX = "_prepared"

    private val whitespaceRegex = Regex("\\s+")
    private val parenContentRegex = Regex("\\(([^)]+)\\)")
    private val parenWeightRegex = Regex(
        "\\(\\s*(\\d+(?:[.,]\\d+)?)\\s*(g|grams?|gm|gms|gr|oz|ounces?)\\s*\\)",
        RegexOption.IGNORE_CASE,
    )
    private val standaloneWeightRegex = Regex(
        "^(\\d+(?:[.,]\\d+)?)\\s*(g|grams?|gm|gms|gr|oz|ounces?)$",
        RegexOption.IGNORE_CASE,
    )
    private val parenVolumeMlRegex = Regex(
        "\\(\\s*(\\d+(?:[.,]\\d+)?)\\s*(ml|milliliters?|millilitres?)\\s*\\)",
        RegexOption.IGNORE_CASE,
    )
    private val standaloneVolumeMlRegex = Regex(
        "^(\\d+(?:[.,]\\d+)?)\\s*(ml|milliliters?|millilitres?)$",
        RegexOption.IGNORE_CASE,
    )

    private val parserJson = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    fun parse(
        rawJson: String,
        queriedBarcode: String,
        nowEpochMs: Long = System.currentTimeMillis(),
    ): OpenFoodFactsParseResult {
        if (rawJson.isBlank()) return OpenFoodFactsParseResult.Empty

        val root = try {
            parserJson.parseToJsonElement(rawJson) as? JsonObject
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        } ?: return OpenFoodFactsParseResult.Empty

        val statusValue = (root["status"] as? JsonPrimitive)?.intOrNull
        if (statusValue == 0) return OpenFoodFactsParseResult.Empty

        val productObj = root["product"] as? JsonObject ?: return OpenFoodFactsParseResult.Empty

        val resolvedBarcode = resolveBarcode(
            queriedBarcode = queriedBarcode,
            productCode = readCleanText(productObj["code"]),
        ) ?: return OpenFoodFactsParseResult.Empty

        val name = readCleanText(productObj["product_name_en"])
            ?.takeIf { it.isNotBlank() }
            ?: readCleanText(productObj["product_name"])?.takeIf { it.isNotBlank() }
            ?: readCleanText(productObj["generic_name_en"])?.takeIf { it.isNotBlank() }
            ?: readCleanText(productObj["generic_name"])?.takeIf { it.isNotBlank() }
            ?: return OpenFoodFactsParseResult.Empty

        val brand = cleanBrands(readCleanText(productObj["brands"]).orEmpty())

        val servingQuantity = readPositiveFiniteDouble(productObj["serving_quantity"])
        val servingQuantityUnit = readCleanText(productObj["serving_quantity_unit"])
        val servingSize = readCleanText(productObj["serving_size"])

        val servingGrams = resolveServingGrams(
            servingSize = servingSize,
            servingQuantity = servingQuantity,
            servingQuantityUnit = servingQuantityUnit,
        )

        val suggestedPortion = buildSuggestedPortion(
            servingSize = servingSize,
            servingQuantity = servingQuantity,
            servingQuantityUnit = servingQuantityUnit,
            servingGrams = servingGrams,
        )

        val nutriments = productObj["nutriments"] as? JsonObject
        if (nutriments == null) {
            return OpenFoodFactsParseResult.Partial(
                BarcodeLookupResult.PartialMetadata(
                    barcode = resolvedBarcode,
                    name = name,
                    brand = brand,
                    suggestedPortion = suggestedPortion,
                ),
            )
        }

        val nutritionDataPer = readCleanText(productObj["nutrition_data_per"])
            ?.lowercase(Locale.ROOT)
        val nutritionDataPreparedPer = readCleanText(productObj["nutrition_data_prepared_per"])
            ?.lowercase(Locale.ROOT)
            ?: nutritionDataPer

        val standardNutriments = resolveNutrimentSet(
            nutriments = nutriments,
            variantSuffix = "",
            servingGrams = servingGrams,
            nutritionDataPer = nutritionDataPer,
        )
        val resolvedNutriments = if (standardNutriments.isComplete) {
            standardNutriments
        } else {
            resolveNutrimentSet(
                nutriments = nutriments,
                variantSuffix = PREPARED_SUFFIX,
                servingGrams = servingGrams,
                nutritionDataPer = nutritionDataPreparedPer,
            )
        }

        if (!resolvedNutriments.isComplete || resolvedNutriments.kcalPer100g == null) {
            return OpenFoodFactsParseResult.Partial(
                BarcodeLookupResult.PartialMetadata(
                    barcode = resolvedBarcode,
                    name = name,
                    brand = brand,
                    suggestedPortion = suggestedPortion,
                ),
            )
        }

        val safeNow = nowEpochMs.coerceAtLeast(0L)
        return OpenFoodFactsParseResult.Complete(
            BarcodeProduct(
                barcode = resolvedBarcode,
                name = name,
                brand = brand,
                kcalPer100g = resolvedNutriments.kcalPer100g,
                proteinPer100g = resolvedNutriments.proteinPer100g ?: 0.0,
                carbsPer100g = resolvedNutriments.carbsPer100g ?: 0.0,
                fatPer100g = resolvedNutriments.fatPer100g ?: 0.0,
                portions = listOfNotNull(suggestedPortion),
                source = BarcodeProductSource.OPEN_FOOD_FACTS,
                cachedAt = safeNow,
                lastScannedAt = safeNow,
            ),
        )
    }

    private fun resolveBarcode(queriedBarcode: String, productCode: String?): String? {
        val queriedNormalized = BarcodeNormalizer.normalize(queriedBarcode)
        if (queriedNormalized != null) return queriedNormalized

        val productNormalized = productCode?.let { BarcodeNormalizer.normalize(it) }
        if (productNormalized != null) return productNormalized

        val queriedDigits = sanitizeDigits(queriedBarcode)
        if (queriedDigits != null) return queriedDigits

        return productCode?.let { sanitizeDigits(it) }
    }

    private fun sanitizeDigits(raw: String): String? {
        val digits = buildString(raw.length) {
            for (ch in raw) {
                if (!ch.isWhitespace() && ch != '-') {
                    if (ch !in '0'..'9') return null
                    append(ch)
                }
            }
        }
        return digits.takeIf { it.length in 8..14 }
    }

    private fun cleanBrands(rawBrands: String): String {
        if (rawBrands.isBlank()) return ""
        val seen = HashSet<String>()
        val cleaned = ArrayList<String>()
        for (part in rawBrands.split(',')) {
            val token = part.replace('\u0000', ' ').trim().replace(whitespaceRegex, " ")
            if (token.isNotEmpty() && seen.add(token.lowercase(Locale.ROOT))) {
                cleaned.add(token)
            }
        }
        return cleaned.joinToString(", ")
    }

    private fun resolveServingGrams(
        servingSize: String?,
        servingQuantity: Double?,
        servingQuantityUnit: String?,
    ): Double? {
        val unitLower = servingQuantityUnit?.lowercase(Locale.ROOT)?.trim()
        val weightFromQuantityField: Double? = if (servingQuantity != null) {
            when {
                unitLower.isNullOrEmpty() || isGramAlias(unitLower) -> servingQuantity
                isOunceAlias(unitLower) -> servingQuantity * GRAMS_PER_OUNCE
                else -> null
            }
        } else {
            null
        }
        if (isValidServingGrams(weightFromQuantityField)) {
            return weightFromQuantityField
        }

        if (!servingSize.isNullOrBlank()) {
            parenWeightRegex.find(servingSize)?.let { match ->
                val rawNum = match.groupValues[1].replace(',', '.').toDoubleOrNull()
                val rawUnit = match.groupValues[2].lowercase(Locale.ROOT)
                val grams = rawNum?.let { if (isOunceAlias(rawUnit)) it * GRAMS_PER_OUNCE else it }
                if (isValidServingGrams(grams)) return grams
            }
            standaloneWeightRegex.find(servingSize.trim())?.let { match ->
                val rawNum = match.groupValues[1].replace(',', '.').toDoubleOrNull()
                val rawUnit = match.groupValues[2].lowercase(Locale.ROOT)
                val grams = rawNum?.let { if (isOunceAlias(rawUnit)) it * GRAMS_PER_OUNCE else it }
                if (isValidServingGrams(grams)) return grams
            }
            parenVolumeMlRegex.find(servingSize)?.let { match ->
                val ml = match.groupValues[1].replace(',', '.').toDoubleOrNull()
                if (isValidServingGrams(ml)) return ml
            }
            standaloneVolumeMlRegex.find(servingSize.trim())?.let { match ->
                val ml = match.groupValues[1].replace(',', '.').toDoubleOrNull()
                if (isValidServingGrams(ml)) return ml
            }
        }

        if (servingQuantity != null && isMlAlias(unitLower)) {
            if (isValidServingGrams(servingQuantity)) return servingQuantity
        }
        return null
    }

    private fun buildSuggestedPortion(
        servingSize: String?,
        servingQuantity: Double?,
        servingQuantityUnit: String?,
        servingGrams: Double?,
    ): FoodPortion? {
        if (servingGrams == null || !isValidServingGrams(servingGrams)) return null

        val candidatePortion: FoodPortion? = run {
            if (!servingSize.isNullOrBlank()) {
                val outerLabel = servingSize.substringBefore('(').trim()
                parseServingLabelToPortion(outerLabel, servingGrams)?.let { return@run it }

                for (match in parenContentRegex.findAll(servingSize)) {
                    val inner = match.groupValues[1].trim()
                    parseServingLabelToPortion(inner, servingGrams)?.let { return@run it }
                }

                val normalizedOuter = PortionUnitNormalizer.normalizeUnitLabel(outerLabel)
                if (outerLabel.isNotBlank() &&
                    normalizedOuter.isNotBlank() &&
                    !PortionUnitNormalizer.isGramUnit(normalizedOuter) &&
                    !ValidationGuards.isPureNumericOrFraction(normalizedOuter) &&
                    !standaloneWeightRegex.matches(outerLabel)
                ) {
                    return@run FoodPortion(
                        unitLabel = normalizedOuter,
                        gramsPerUnit = servingGrams,
                        defaultQuantity = 1.0,
                        sortOrder = 0,
                    )
                }
            }

            if (servingQuantity != null && !servingQuantityUnit.isNullOrBlank()) {
                val normUnit = PortionUnitNormalizer.normalizeUnitLabel(servingQuantityUnit)
                if (normUnit.isNotBlank() &&
                    !PortionUnitNormalizer.isGramUnit(normUnit) &&
                    !ValidationGuards.isPureNumericOrFraction(normUnit)
                ) {
                    val perUnit = servingGrams / servingQuantity
                    if (isValidServingGrams(perUnit)) {
                        return@run FoodPortion(
                            unitLabel = normUnit,
                            gramsPerUnit = perUnit,
                            defaultQuantity = servingQuantity,
                            sortOrder = 0,
                        )
                    }
                }
            }

            if (abs(servingGrams - 100.0) >= 0.01) {
                FoodPortion(
                    unitLabel = StandardPortionUnit.SERVING.singular,
                    gramsPerUnit = servingGrams,
                    defaultQuantity = 1.0,
                    sortOrder = 0,
                )
            } else {
                null
            }
        }

        if (candidatePortion == null) return null
        return try {
            ValidationGuards.requirePortionList(listOf(candidatePortion)).firstOrNull()
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun parseServingLabelToPortion(
        label: String,
        servingGrams: Double,
    ): FoodPortion? {
        if (label.isBlank()) return null
        val parsed = PortionUnitNormalizer.parseServingLabel(label, servingGrams) ?: return null
        val (quantity, unit) = parsed
        val perUnit = servingGrams / quantity
        if (!isValidServingGrams(perUnit)) return null
        return FoodPortion(
            unitLabel = unit,
            gramsPerUnit = perUnit,
            defaultQuantity = quantity,
            sortOrder = 0,
        )
    }

    private data class ResolvedNutriments(
        val kcalPer100g: Double?,
        val proteinPer100g: Double?,
        val carbsPer100g: Double?,
        val fatPer100g: Double?,
    ) {
        val isComplete: Boolean
            get() = kcalPer100g != null &&
                (proteinPer100g != null || carbsPer100g != null || fatPer100g != null || kcalPer100g == 0.0)
    }

    private fun resolveNutrimentSet(
        nutriments: JsonObject,
        variantSuffix: String,
        servingGrams: Double?,
        nutritionDataPer: String?,
    ): ResolvedNutriments {
        val kcalPer100g = resolveKcalPer100g(
            nutriments = nutriments,
            variantSuffix = variantSuffix,
            servingGrams = servingGrams,
            nutritionDataPer = nutritionDataPer,
        )
        val proteinPer100g = resolveMacroPer100g(
            nutriments = nutriments,
            key100g = "proteins${variantSuffix}_100g",
            keyServing = "proteins${variantSuffix}_serving",
            unsuffixedKey = "proteins$variantSuffix",
            servingGrams = servingGrams,
            nutritionDataPer = nutritionDataPer,
        )
        val carbsPer100g = resolveMacroPer100g(
            nutriments = nutriments,
            key100g = "carbohydrates${variantSuffix}_100g",
            keyServing = "carbohydrates${variantSuffix}_serving",
            unsuffixedKey = "carbohydrates$variantSuffix",
            servingGrams = servingGrams,
            nutritionDataPer = nutritionDataPer,
        )
        val fatPer100g = resolveMacroPer100g(
            nutriments = nutriments,
            key100g = "fat${variantSuffix}_100g",
            keyServing = "fat${variantSuffix}_serving",
            unsuffixedKey = "fat$variantSuffix",
            servingGrams = servingGrams,
            nutritionDataPer = nutritionDataPer,
        )
        return ResolvedNutriments(
            kcalPer100g = kcalPer100g,
            proteinPer100g = proteinPer100g,
            carbsPer100g = carbsPer100g,
            fatPer100g = fatPer100g,
        )
    }

    private fun resolveKcalPer100g(
        nutriments: JsonObject,
        variantSuffix: String,
        servingGrams: Double?,
        nutritionDataPer: String?,
    ): Double? {
        readValidNutrition(nutriments["energy-kcal${variantSuffix}_100g"])?.let { return it }

        readValidNutrition(nutriments["energy-kj${variantSuffix}_100g"])?.let { kj ->
            val kcal = kj / KJ_PER_KCAL
            if (isValidNutrition(kcal)) return kcal
        }

        readValidNutrition(nutriments["energy${variantSuffix}_100g"])?.let { kj ->
            val kcal = kj / KJ_PER_KCAL
            if (isValidNutrition(kcal)) return kcal
        }

        if (servingGrams != null && servingGrams >= ValidationGuards.MIN_SERVING_GRAMS) {
            val scale = 100.0 / servingGrams
            readValidNutrition(nutriments["energy-kcal${variantSuffix}_serving"])?.let { kcalServing ->
                val kcal = kcalServing * scale
                if (isValidNutrition(kcal)) return kcal
            }
            readValidNutrition(nutriments["energy-kj${variantSuffix}_serving"])?.let { kjServing ->
                val kcal = (kjServing / KJ_PER_KCAL) * scale
                if (isValidNutrition(kcal)) return kcal
            }
            readValidNutrition(nutriments["energy${variantSuffix}_serving"])?.let { kjServing ->
                val kcal = (kjServing / KJ_PER_KCAL) * scale
                if (isValidNutrition(kcal)) return kcal
            }
        }

        if (nutritionDataPer == "100g") {
            readValidNutrition(nutriments["energy-kcal$variantSuffix"])?.let { return it }
            readValidNutrition(nutriments["energy-kj$variantSuffix"])?.let { kj ->
                val kcal = kj / KJ_PER_KCAL
                if (isValidNutrition(kcal)) return kcal
            }
            readValidNutrition(nutriments["energy$variantSuffix"])?.let { kj ->
                val kcal = kj / KJ_PER_KCAL
                if (isValidNutrition(kcal)) return kcal
            }
        } else if (nutritionDataPer == "serving" &&
            servingGrams != null &&
            servingGrams >= ValidationGuards.MIN_SERVING_GRAMS
        ) {
            val scale = 100.0 / servingGrams
            readValidNutrition(nutriments["energy-kcal$variantSuffix"])?.let { kcalServing ->
                val kcal = kcalServing * scale
                if (isValidNutrition(kcal)) return kcal
            }
            readValidNutrition(nutriments["energy-kj$variantSuffix"])?.let { kjServing ->
                val kcal = (kjServing / KJ_PER_KCAL) * scale
                if (isValidNutrition(kcal)) return kcal
            }
            readValidNutrition(nutriments["energy$variantSuffix"])?.let { kjServing ->
                val kcal = (kjServing / KJ_PER_KCAL) * scale
                if (isValidNutrition(kcal)) return kcal
            }
        }

        return null
    }

    private fun resolveMacroPer100g(
        nutriments: JsonObject,
        key100g: String,
        keyServing: String,
        unsuffixedKey: String,
        servingGrams: Double?,
        nutritionDataPer: String?,
    ): Double? {
        readValidNutrition(nutriments[key100g])?.let { return it }

        if (servingGrams != null && servingGrams >= ValidationGuards.MIN_SERVING_GRAMS) {
            val scale = 100.0 / servingGrams
            readValidNutrition(nutriments[keyServing])?.let { servingVal ->
                val scaled = servingVal * scale
                if (isValidNutrition(scaled)) return scaled
            }
        }

        if (nutritionDataPer == "100g") {
            readValidNutrition(nutriments[unsuffixedKey])?.let { return it }
        } else if (nutritionDataPer == "serving" &&
            servingGrams != null &&
            servingGrams >= ValidationGuards.MIN_SERVING_GRAMS
        ) {
            readValidNutrition(nutriments[unsuffixedKey])?.let { servingVal ->
                val scaled = servingVal * (100.0 / servingGrams)
                if (isValidNutrition(scaled)) return scaled
            }
        }

        return null
    }

    private fun readCleanText(element: JsonElement?): String? {
        val primitive = element as? JsonPrimitive ?: return null
        if (!primitive.isString) return primitive.content.trim().takeIf { it.isNotEmpty() }
        return primitive.content
            .replace('\u0000', ' ')
            .trim()
            .replace(whitespaceRegex, " ")
            .takeIf { it.isNotEmpty() }
    }

    private fun readPositiveFiniteDouble(element: JsonElement?): Double? {
        val primitive = element as? JsonPrimitive ?: return null
        val value = primitive.doubleOrNull
            ?: primitive.content.trim().replace(',', '.').toDoubleOrNull()
            ?: return null
        return value.takeIf { it.isFinite() && it > 0.0 && it <= ValidationGuards.MAX_DOMAIN_REAL }
    }

    private fun readValidNutrition(element: JsonElement?): Double? {
        val primitive = element as? JsonPrimitive ?: return null
        val value = primitive.doubleOrNull
            ?: primitive.content.trim().replace(',', '.').toDoubleOrNull()
            ?: return null
        return value.takeIf { isValidNutrition(it) }
    }

    private fun isValidNutrition(value: Double?): Boolean =
        value != null && value.isFinite() && value >= 0.0 && value <= ValidationGuards.MAX_DOMAIN_REAL

    private fun isValidServingGrams(value: Double?): Boolean =
        value != null &&
            value.isFinite() &&
            value >= ValidationGuards.MIN_SERVING_GRAMS &&
            value <= ValidationGuards.MAX_DOMAIN_REAL

    private fun isGramAlias(unit: String): Boolean =
        unit in setOf("g", "gram", "grams", "gm", "gms", "gr")

    private fun isOunceAlias(unit: String): Boolean =
        unit in setOf("oz", "ounce", "ounces")

    private fun isMlAlias(unit: String?): Boolean =
        unit != null && unit in setOf("ml", "milliliter", "milliliters", "millilitre", "millilitres")
}
