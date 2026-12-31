package com.kcalio.app.data.repository

import com.kcalio.app.domain.model.FoodPortion
import com.kcalio.app.domain.model.PortionUnitNormalizer
import java.time.LocalDate
import java.util.Locale

internal object ValidationGuards {

    const val MAX_DOMAIN_REAL = 1_000_000_000.0
    const val MIN_SERVING_GRAMS = 0.1
    const val MIN_WEIGHT_KG = 1.0
    const val MAX_WEIGHT_KG = 700.0
    private val PURE_NUMERIC_OR_FRACTION_REGEX = Regex("^\\d+(?:\\.\\d+)?(?:\\s*/\\s*\\d+(?:\\.\\d+)?)?$")

    fun requireCanonicalDateIso(dateIso: String, fieldName: String = "dateIso"): String {
        require(dateIso.length == 10 && '\u0000' !in dateIso) {
            "$fieldName must be a canonical YYYY-MM-DD date, got '$dateIso'"
        }
        val parsed = try {
            LocalDate.parse(dateIso)
        } catch (e: Exception) {
            throw IllegalArgumentException("$fieldName must be a valid ISO-8601 date, got '$dateIso'", e)
        }
        require(parsed.toString() == dateIso) {
            "$fieldName must be canonical YYYY-MM-DD, got '$dateIso'"
        }
        return dateIso
    }

    fun requireNonBlankText(value: String, fieldName: String): String {
        require(value.isNotBlank() && '\u0000' !in value) {
            "$fieldName must not be blank or contain NUL characters"
        }
        return value
    }

    fun requireOptionalText(value: String, fieldName: String): String {
        require('\u0000' !in value) {
            "$fieldName must not contain NUL characters"
        }
        return value
    }

    fun requireNonNegativeNutrition(value: Double, fieldName: String): Double {
        require(value.isFinite() && value >= 0.0 && value <= MAX_DOMAIN_REAL) {
            "$fieldName must be finite and in 0.0..$MAX_DOMAIN_REAL, got $value"
        }
        return value
    }

    fun requirePositiveGrams(value: Double, fieldName: String = "grams"): Double {
        require(value.isFinite() && value > 0.0 && value <= MAX_DOMAIN_REAL) {
            "$fieldName must be finite and in (0.0..$MAX_DOMAIN_REAL], got $value"
        }
        return value
    }

    fun requirePositiveQuantity(value: Double, fieldName: String = "quantity"): Double {
        require(value.isFinite() && value > 0.0 && value <= MAX_DOMAIN_REAL) {
            "$fieldName must be finite and in (0.0..$MAX_DOMAIN_REAL], got $value"
        }
        return value
    }

    fun isPureNumericOrFraction(normalizedUnit: String): Boolean {
        return normalizedUnit.toDoubleOrNull() != null ||
            PURE_NUMERIC_OR_FRACTION_REGEX.matches(normalizedUnit)
    }

    fun requireNonGramUnitLabel(value: String, fieldName: String = "unitLabel"): String {
        requireNonBlankText(value, fieldName)
        val normalized = PortionUnitNormalizer.normalizeUnitLabel(value)
        require(normalized.isNotBlank() && !normalized.equals("g", ignoreCase = true)) {
            "$fieldName must be a non-gram unit label, got '$value'"
        }
        require(!isPureNumericOrFraction(normalized)) {
            "$fieldName must not be a numeric or fraction string, got '$value'"
        }
        return normalized
    }

    fun requirePortionList(portions: List<FoodPortion>): List<FoodPortion> {
        val seenUnits = HashSet<String>(portions.size)
        val seenSortOrders = HashSet<Int>(portions.size)
        return portions.map { portion ->
            val normalizedUnit = requireNonGramUnitLabel(portion.unitLabel, "portion.unitLabel")
            requireServingGrams(portion.gramsPerUnit, "portion.gramsPerUnit")
            requirePositiveQuantity(portion.defaultQuantity, "portion.defaultQuantity")
            require(portion.sortOrder >= 0) {
                "portion.sortOrder must be >= 0, got ${portion.sortOrder}"
            }
            require(seenUnits.add(normalizedUnit.lowercase(Locale.ROOT))) {
                "Duplicate portion unitLabel: '$normalizedUnit'"
            }
            require(seenSortOrders.add(portion.sortOrder)) {
                "Duplicate portion sortOrder: ${portion.sortOrder}"
            }
            portion.copy(unitLabel = normalizedUnit)
        }
    }

    fun requireServingGrams(value: Double, fieldName: String = "defaultServingGrams"): Double {
        require(value.isFinite() && value >= MIN_SERVING_GRAMS && value <= MAX_DOMAIN_REAL) {
            "$fieldName must be finite and in $MIN_SERVING_GRAMS..$MAX_DOMAIN_REAL, got $value"
        }
        return value
    }

    fun requireWeightKg(value: Double, fieldName: String = "weightKg"): Double {
        require(value.isFinite() && value in MIN_WEIGHT_KG..MAX_WEIGHT_KG) {
            "$fieldName must be finite and in $MIN_WEIGHT_KG..$MAX_WEIGHT_KG, got $value"
        }
        return value
    }

    fun requirePositiveId(id: Long, fieldName: String = "id"): Long {
        require(id > 0L) { "$fieldName must be > 0, got $id" }
        return id
    }

    fun requireNonNegativeEpochMs(epochMs: Long, fieldName: String = "timestamp"): Long {
        require(epochMs >= 0L) { "$fieldName must be >= 0, got $epochMs" }
        return epochMs
    }

    fun requireValidBarcode(barcode: String, fieldName: String = "barcode"): String {
        require('\u0000' !in barcode && barcode.length in 8..14 && barcode.all { it in '0'..'9' }) {
            "$fieldName must be an 8..14 ASCII digit string without NUL characters, got '$barcode'"
        }
        return barcode
    }
}
