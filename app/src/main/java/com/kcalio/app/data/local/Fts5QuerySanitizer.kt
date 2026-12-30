package com.kcalio.app.data.local

import java.text.Normalizer

object Fts5QuerySanitizer {

    const val MAX_TOKENS = 16
    const val MAX_TOKEN_LENGTH = 64
    private const val MAX_RAW_QUERY_LENGTH = 4096
    private val TOKEN_REGEX = Regex("[\\p{L}\\p{N}]+")

    fun sanitize(rawQuery: String): String? {
        if (rawQuery.isBlank()) return null
        val bounded = takeCodePointSafe(rawQuery.trim(), MAX_RAW_QUERY_LENGTH)
        val normalized = Normalizer.normalize(bounded, Normalizer.Form.NFC)
        val tokens = TOKEN_REGEX.findAll(normalized)
            .map { takeCodePointSafe(it.value, MAX_TOKEN_LENGTH) }
            .filter { it.isNotEmpty() }
            .take(MAX_TOKENS)
            .toList()
        if (tokens.isEmpty()) return null
        return tokens.joinToString(separator = " ") { token ->
            "\"${token.replace("\"", "\"\"")}\"*"
        }
    }

    private fun takeCodePointSafe(value: String, maxChars: Int): String {
        if (value.length <= maxChars) return value
        if (maxChars <= 0) return ""
        val endIndex = if (Character.isHighSurrogate(value[maxChars - 1])) {
            maxChars - 1
        } else {
            maxChars
        }
        return value.substring(0, endIndex)
    }
}

internal fun Throwable.isSqliteException(): Boolean {
    var current: Throwable? = this
    var depth = 0
    while (current != null && depth < 8) {
        if (current is android.database.SQLException ||
            current.javaClass.name == "androidx.sqlite.SQLiteException"
        ) {
            return true
        }
        current = current.cause
        depth++
    }
    return false
}
