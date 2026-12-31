package com.kcalio.app.domain.model

enum class BarcodeProductSource {
    OPEN_FOOD_FACTS,
    LABEL_OCR,
    USER_MANUAL,
}

enum class ScannerMode {
    BARCODE,
    NUTRITION_LABEL,
}

enum class ScannerLaunchMode {
    LOG_FOOD,
    RETURN_NUTRITION_LABEL,
}

enum class BarcodeMissReason {
    NOT_IN_DATABASE,
    OFFLINE,
    ONLINE_LOOKUP_DISABLED,
    RATE_LIMITED,
    NETWORK_ERROR,
}

data class BarcodeProduct(
    val barcode: String,
    val name: String,
    val brand: String = "",
    val kcalPer100g: Double,
    val proteinPer100g: Double,
    val carbsPer100g: Double,
    val fatPer100g: Double,
    val portions: List<FoodPortion> = emptyList(),
    val source: BarcodeProductSource,
    val cachedAt: Long = 0L,
    val lastScannedAt: Long = 0L,
    val linkedCustomFoodId: Long? = null,
    val isLinkedCustomFoodFavorite: Boolean = false,
) {
    val defaultPortion: FoodPortion?
        get() = portions.minByOrNull { it.sortOrder }

    val defaultServingLabel: String
        get() = defaultPortion?.let {
            PortionFormatter.formatQuantityWithUnit(it.defaultQuantity, it.unitLabel)
        } ?: "100g"

    val defaultServingGrams: Double
        get() = defaultPortion?.defaultTotalGrams ?: 100.0
}

sealed interface BarcodeLookupResult {
    data class LocalCacheHit(
        val product: BarcodeProduct,
        val isLinkedCustomFood: Boolean,
    ) : BarcodeLookupResult

    data class OpenFoodFactsHit(
        val product: BarcodeProduct,
    ) : BarcodeLookupResult

    data class PartialMetadata(
        val barcode: String,
        val name: String,
        val brand: String = "",
        val suggestedPortion: FoodPortion? = null,
    ) : BarcodeLookupResult

    data class NotFound(
        val barcode: String,
        val onlineAttempted: Boolean,
        val reason: BarcodeMissReason,
    ) : BarcodeLookupResult
}

object BarcodeNormalizer {

    fun normalize(raw: String): String? {
        val digits = buildString(raw.length) {
            for (ch in raw) {
                if (!ch.isWhitespace() && ch != '-') {
                    if (ch !in '0'..'9') return null
                    append(ch)
                }
            }
        }
        if (digits.length !in 8..14) return null
        return if (isValidGtinCheckDigit(digits)) digits else null
    }

    fun expandUpcEtoUpcA(upcE: String): String? {
        if (upcE.length != 8) return null
        for (ch in upcE) {
            if (ch !in '0'..'9') return null
        }
        val n = upcE[0]
        if (n != '0' && n != '1') return null
        val d1 = upcE[1]
        val d2 = upcE[2]
        val d3 = upcE[3]
        val d4 = upcE[4]
        val d5 = upcE[5]
        val d6 = upcE[6]
        val c = upcE[7]
        return when (d6) {
            in '0'..'2' -> "$n$d1$d2${d6}0000$d3$d4$d5$c"
            '3' -> "$n$d1$d2${d3}00000$d4$d5$c"
            '4' -> "$n$d1$d2$d3${d4}00000$d5$c"
            in '5'..'9' -> "$n$d1$d2$d3$d4${d5}0000$d6$c"
            else -> null
        }
    }

    fun compressUpcAtoUpcE(upcA: String): String? {
        if (upcA.length != 12) return null
        for (ch in upcA) {
            if (ch !in '0'..'9') return null
        }
        val n = upcA[0]
        if (n != '0' && n != '1') return null
        if (!passesMod10(upcA)) return null

        val c = upcA[11]
        val compressed = when {
            upcA[3] in '0'..'2' && upcA.substring(4, 8) == "0000" ->
                "$n${upcA[1]}${upcA[2]}${upcA[8]}${upcA[9]}${upcA[10]}${upcA[3]}$c"
            upcA.substring(4, 9) == "00000" ->
                "$n${upcA[1]}${upcA[2]}${upcA[3]}${upcA[9]}${upcA[10]}3$c"
            upcA.substring(5, 10) == "00000" ->
                "$n${upcA[1]}${upcA[2]}${upcA[3]}${upcA[4]}${upcA[10]}4$c"
            upcA.substring(6, 10) == "0000" && upcA[10] in '5'..'9' ->
                "$n${upcA[1]}${upcA[2]}${upcA[3]}${upcA[4]}${upcA[5]}${upcA[10]}$c"
            else -> null
        }
        return compressed?.takeIf { expandUpcEtoUpcA(it) == upcA }
    }

    fun isValidGtinCheckDigit(digits: String): Boolean {
        if (digits.length !in 8..14) return false
        for (ch in digits) {
            if (ch !in '0'..'9') return false
        }
        if (digits.length == 8) {
            if (passesMod10(digits)) return true
            val expanded = expandUpcEtoUpcA(digits) ?: return false
            return passesMod10(expanded)
        }
        return passesMod10(digits)
    }

    fun lookupCandidates(rawOrNormalized: String): List<String> {
        val d = normalize(rawOrNormalized) ?: return emptyList()
        return when {
            d.length == 12 -> listOfNotNull(d, "0$d", compressUpcAtoUpcE(d)).distinct()
            d.length == 13 && d.startsWith('0') -> {
                val upcA = d.drop(1)
                listOfNotNull(d, upcA, compressUpcAtoUpcE(upcA)).distinct()
            }
            d.length == 8 -> {
                val expanded = expandUpcEtoUpcA(d)
                if (expanded != null && passesMod10(expanded)) {
                    listOf(d, expanded, "0$expanded").distinct()
                } else {
                    listOf(d)
                }
            }
            else -> listOf(d)
        }
    }

    fun formatForDisplay(barcode: String): String {
        val clean = normalize(barcode) ?: return barcode.trim()
        return when (clean.length) {
            8 -> "${clean.substring(0, 4)} ${clean.substring(4, 8)}"
            12 -> "${clean[0]} ${clean.substring(1, 6)} ${clean.substring(6, 11)} ${clean[11]}"
            13 -> "${clean[0]} ${clean.substring(1, 7)} ${clean.substring(7, 13)}"
            14 -> "${clean[0]} ${clean.substring(1, 3)} ${clean.substring(3, 8)} ${clean.substring(8, 13)} ${clean[13]}"
            else -> clean
        }
    }

    private fun passesMod10(digits: String): Boolean {
        var sum = 0
        val lastIdx = digits.lastIndex
        for (i in lastIdx - 1 downTo 0) {
            val posFromRight = lastIdx - i
            val digit = digits[i] - '0'
            sum += if (posFromRight % 2 == 1) digit * 3 else digit
        }
        val expectedCheck = (10 - (sum % 10)) % 10
        return expectedCheck == (digits[lastIdx] - '0')
    }
}
