package com.kcalio.app.ui.components

import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale

class FormattingAndInputCacheTest {

    @Test
    fun localizedDateTimeFormatter_cachesByPatternAndLocale() {
        val us1 = localizedDateTimeFormatter("EEE, MMM d", Locale.US)
        val us2 = localizedDateTimeFormatter("EEE, MMM d", Locale.US)
        val fr = localizedDateTimeFormatter("EEE, MMM d", Locale.FRANCE)
        val otherPattern = localizedDateTimeFormatter("MMM d, yyyy", Locale.US)

        assertSame(us1, us2)
        assertNotSame(us1, fr)
        assertNotSame(us1, otherPattern)
    }

    @Test
    fun formatLocalizedDateAndYearMonth_respectExplicitAndDefaultLocaleChanges() {
        val date = LocalDate.of(2026, 12, 28) // Monday
        val yearMonth = YearMonth.of(2026, 12)

        val usDate = formatLocalizedDate(date, "EEEE, MMMM d, yyyy", Locale.US)
        val frDate = formatLocalizedDate(date, "EEEE, MMMM d, yyyy", Locale.FRANCE)
        assertEquals("Monday, December 28, 2026", usDate)
        assertNotEquals(usDate, frDate)

        val usMonth = formatLocalizedYearMonth(yearMonth, "MMMM yyyy", Locale.US)
        val deMonth = formatLocalizedYearMonth(yearMonth, "MMMM yyyy", Locale.GERMANY)
        assertEquals("December 2026", usMonth)
        assertEquals("Dezember 2026", deMonth)

        val originalLocale = Locale.getDefault()
        try {
            Locale.setDefault(Locale.US)
            assertEquals("December 2026", formatLocalizedYearMonth(yearMonth, "MMMM yyyy"))

            Locale.setDefault(Locale.GERMANY)
            assertEquals("Dezember 2026", formatLocalizedYearMonth(yearMonth, "MMMM yyyy"))
        } finally {
            Locale.setDefault(originalLocale)
        }
    }

    @Test
    fun sharedDecimalInputTransformations_enforceMaxLengthAndSingleSeparator() {
        val cases = listOf(
            SharedInputTransformations.Decimal5 to 5,
            SharedInputTransformations.Decimal6 to 6,
            SharedInputTransformations.Decimal9 to 9,
            SharedInputTransformations.Decimal10 to 10,
        )

        for ((transformation, maxLength) in cases) {
            val maxDigits = "1".repeat(maxLength)
            assertEquals(maxDigits, applyInputTransformation(transformation, "", maxDigits))
            assertEquals("", applyInputTransformation(transformation, "", "1".repeat(maxLength + 1)))

            // Allow single '.' or ',' decimal separator within max length
            assertEquals("12.3", applyInputTransformation(transformation, "", "12.3"))
            assertEquals("12,3", applyInputTransformation(transformation, "", "12,3"))

            // Reject second separator (either same or mixed)
            assertEquals("12.3", applyInputTransformation(transformation, "12.3", "12.3.4"))
            assertEquals("12.3", applyInputTransformation(transformation, "12.3", "12.3,4"))
            assertEquals("12,3", applyInputTransformation(transformation, "12,3", "12,3.4"))

            // Reject letters, minus sign, and whitespace
            assertEquals("12", applyInputTransformation(transformation, "12", "12a"))
            assertEquals("12", applyInputTransformation(transformation, "12", "-12"))
            assertEquals("12", applyInputTransformation(transformation, "12", "12 "))
        }
    }

    @Test
    fun sharedDigitsInputTransformations_enforceMaxLengthAndDigitsOnly() {
        val cases = listOf(
            SharedInputTransformations.Digits3 to 3,
            SharedInputTransformations.Digits4 to 4,
            SharedInputTransformations.Digits5 to 5,
        )

        for ((transformation, maxLength) in cases) {
            val maxDigits = "9".repeat(maxLength)
            assertEquals(maxDigits, applyInputTransformation(transformation, "", maxDigits))
            assertEquals("", applyInputTransformation(transformation, "", "9".repeat(maxLength + 1)))

            // Reject decimal separators, letters, minus sign, and spaces
            assertEquals("12", applyInputTransformation(transformation, "12", "12.3"))
            assertEquals("12", applyInputTransformation(transformation, "12", "12,3"))
            assertEquals("12", applyInputTransformation(transformation, "12", "12a"))
            assertEquals("12", applyInputTransformation(transformation, "12", "-12"))
            assertEquals("12", applyInputTransformation(transformation, "12", "1 2"))
        }
    }

    private fun applyInputTransformation(
        transformation: InputTransformation,
        initial: String,
        candidate: String,
    ): String {
        val state = TextFieldState(initialText = initial)
        state.edit {
            replace(0, length, candidate)
            with(transformation) { transformInput() }
        }
        return state.text.toString()
    }
}
