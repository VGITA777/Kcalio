package com.kcalio.app.data.local

import java.text.Normalizer

object Fts5QuerySanitizer {

    private val NON_ALPHANUMERIC_REGEX = Regex("[^\\p{L}\\p{N}]+")

    fun sanitize(rawQuery: String): String? {
        if (rawQuery.isBlank()) return null
        val normalized = Normalizer.normalize(rawQuery, Normalizer.Form.NFC)
        val tokens = normalized
            .split(NON_ALPHANUMERIC_REGEX)
            .filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return null
        return tokens.joinToString(separator = " ") { token ->
            "\"${token.replace("\"", "\"\"")}\"*"
        }
    }
}
