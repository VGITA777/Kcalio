package com.kcalio.app.data.repository

import java.time.LocalDate

internal object ValidationGuards {

    const val MAX_DOMAIN_REAL = 1_000_000_000.0
    const val MIN_SERVING_GRAMS = 0.1
    const val MIN_WEIGHT_KG = 1.0
    const val MAX_WEIGHT_KG = 700.0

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
}
