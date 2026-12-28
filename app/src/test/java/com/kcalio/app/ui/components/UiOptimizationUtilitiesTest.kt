package com.kcalio.app.ui.components

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.NumberFormat
import java.util.Locale

class UiOptimizationUtilitiesTest {

    @Test
    fun windowBreakpoints_compactPhone() {
        val bp = WindowBreakpoints(widthDp = 412.dp, heightDp = 915.dp)
        assertFalse(bp.isExpandedTwoPane)
        assertFalse(bp.isLargeWindow)
        assertFalse(bp.isWideSinglePane)
        assertEquals(16.dp, bp.horizontalMargin)
    }

    @Test
    fun windowBreakpoints_wideSinglePaneMedium() {
        val bp = WindowBreakpoints(widthDp = 640.dp, heightDp = 800.dp)
        assertFalse(bp.isExpandedTwoPane)
        assertFalse(bp.isLargeWindow)
        assertTrue(bp.isWideSinglePane)
        assertEquals(24.dp, bp.horizontalMargin)
    }

    @Test
    fun windowBreakpoints_expandedTwoPaneRequiresHeightAndWidth() {
        val shortWide = WindowBreakpoints(widthDp = 900.dp, heightDp = 420.dp)
        assertFalse(shortWide.isExpandedTwoPane)
        assertTrue(shortWide.isWideSinglePane)

        val tablet = WindowBreakpoints(widthDp = 1024.dp, heightDp = 760.dp)
        assertTrue(tablet.isExpandedTwoPane)
        assertFalse(tablet.isLargeWindow)
        assertEquals(24.dp, tablet.horizontalMargin)

        val desktop = WindowBreakpoints(widthDp = 1280.dp, heightDp = 800.dp)
        assertTrue(desktop.isExpandedTwoPane)
        assertTrue(desktop.isLargeWindow)
    }

    @Test
    fun formatLocalizedInteger_matchesSystemFormatterAndRespondsToLocaleChanges() {
        val original = Locale.getDefault()
        try {
            Locale.setDefault(Locale.US)
            assertEquals("2,150", formatLocalizedInteger(2150))
            assertEquals("0", formatLocalizedInteger(0))

            Locale.setDefault(Locale.GERMANY)
            val expectedDe = NumberFormat.getIntegerInstance(Locale.GERMANY).format(2150)
            assertEquals(expectedDe, formatLocalizedInteger(2150))
        } finally {
            Locale.setDefault(original)
        }
    }
}
