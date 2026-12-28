package com.kcalio.app.ui.components

import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldBuffer
import java.text.NumberFormat
import java.util.Locale

private class CachedIntegerFormatter {
    var locale: Locale? = null
    var format: NumberFormat? = null

    fun format(value: Int): String {
        val currentLocale = Locale.getDefault()
        val cached = format
        val resolved = if (cached != null && locale == currentLocale) {
            cached
        } else {
            NumberFormat.getIntegerInstance(currentLocale).also {
                locale = currentLocale
                format = it
            }
        }
        return resolved.format(value)
    }
}

private val threadLocalIntFormatter = object : ThreadLocal<CachedIntegerFormatter>() {
    override fun initialValue(): CachedIntegerFormatter = CachedIntegerFormatter()
}

/**
 * Formats an integer using a cached, locale-aware [NumberFormat] instance per thread, avoiding
 * repeated `NumberFormat.getIntegerInstance(...)` allocations during composition and animations.
 */
internal fun formatLocalizedInteger(value: Int): String {
    return threadLocalIntFormatter.get()?.format(value)
        ?: NumberFormat.getIntegerInstance(Locale.getDefault()).format(value)
}

/**
 * Reusable stateless decimal [InputTransformation] instances keyed by max character length so
 * `TextField` call sites do not allocate fresh transformation objects on every recomposition.
 */
internal object SharedInputTransformations {
    val Decimal5: InputTransformation = DecimalInputTransformation(maxLength = 5)
    val Decimal6: InputTransformation = DecimalInputTransformation(maxLength = 6)
    val Decimal9: InputTransformation = DecimalInputTransformation(maxLength = 9)
    val Decimal10: InputTransformation = DecimalInputTransformation(maxLength = 10)
    val Digits3: InputTransformation = SharedDigitsOnlyInputTransformation(maxLength = 3)
    val Digits4: InputTransformation = SharedDigitsOnlyInputTransformation(maxLength = 4)
    val Digits5: InputTransformation = SharedDigitsOnlyInputTransformation(maxLength = 5)
}

private class SharedDigitsOnlyInputTransformation(
    private val maxLength: Int,
) : InputTransformation {
    override fun TextFieldBuffer.transformInput() {
        val current = asCharSequence()
        if (current.length > maxLength || current.any { !it.isDigit() }) {
            revertAllChanges()
        }
    }
}
