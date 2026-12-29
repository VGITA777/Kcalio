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
        assertFalse(bp.useNavigationRail)
        assertFalse(bp.defaultRailExpanded)
        assertEquals(16.dp, bp.horizontalMargin)
    }

    @Test
    fun windowBreakpoints_wideSinglePaneMedium() {
        val bp = WindowBreakpoints(widthDp = 640.dp, heightDp = 800.dp)
        assertFalse(bp.isExpandedTwoPane)
        assertFalse(bp.isLargeWindow)
        assertTrue(bp.isWideSinglePane)
        assertTrue(bp.useNavigationRail)
        assertFalse(bp.defaultRailExpanded)
        assertEquals(24.dp, bp.horizontalMargin)
    }

    @Test
    fun windowBreakpoints_expandedTwoPaneRequiresHeightAndWidth() {
        val shortWide = WindowBreakpoints(widthDp = 900.dp, heightDp = 420.dp)
        assertFalse(shortWide.isExpandedTwoPane)
        assertTrue(shortWide.isWideSinglePane)
        assertFalse(shortWide.useNavigationRail)
        assertFalse(shortWide.defaultRailExpanded)

        val tablet = WindowBreakpoints(widthDp = 1024.dp, heightDp = 760.dp)
        assertTrue(tablet.isExpandedTwoPane)
        assertFalse(tablet.isLargeWindow)
        assertTrue(tablet.useNavigationRail)
        assertFalse(tablet.defaultRailExpanded)
        assertEquals(24.dp, tablet.horizontalMargin)

        val desktop = WindowBreakpoints(widthDp = 1280.dp, heightDp = 800.dp)
        assertTrue(desktop.isExpandedTwoPane)
        assertTrue(desktop.isLargeWindow)
        assertTrue(desktop.useNavigationRail)
        assertTrue(desktop.defaultRailExpanded)
    }

    @Test
    fun windowBreakpoints_exactBoundariesAndOffsetClamp() {
        // 599 / 600 width boundary
        val w599 = WindowBreakpoints(widthDp = 599.dp, heightDp = 800.dp)
        assertFalse(w599.isWideSinglePane)
        assertFalse(w599.useNavigationRail)
        assertEquals(16.dp, w599.horizontalMargin)

        val w600 = WindowBreakpoints(widthDp = 600.dp, heightDp = 800.dp)
        assertTrue(w600.isWideSinglePane)
        assertTrue(w600.useNavigationRail)
        assertEquals(24.dp, w600.horizontalMargin)

        // 839 / 840 width boundary
        val w839 = WindowBreakpoints(widthDp = 839.dp, heightDp = 800.dp)
        assertFalse(w839.isExpandedTwoPane)
        assertTrue(w839.useNavigationRail)
        assertFalse(w839.defaultRailExpanded)

        val w840 = WindowBreakpoints(widthDp = 840.dp, heightDp = 800.dp)
        assertTrue(w840.isExpandedTwoPane)
        assertTrue(w840.useNavigationRail)
        assertFalse(w840.defaultRailExpanded)

        // 1199 / 1200 width boundary
        val w1199 = WindowBreakpoints(widthDp = 1199.dp, heightDp = 800.dp)
        assertFalse(w1199.isLargeWindow)
        assertFalse(w1199.defaultRailExpanded)
        assertTrue(w1199.isExpandedTwoPane)

        val w1200 = WindowBreakpoints(widthDp = 1200.dp, heightDp = 800.dp)
        assertTrue(w1200.isLargeWindow)
        assertTrue(w1200.defaultRailExpanded)
        assertTrue(w1200.isExpandedTwoPane)

        // 479 / 480 height boundary
        val h479 = WindowBreakpoints(widthDp = 1200.dp, heightDp = 479.dp)
        assertFalse(h479.useNavigationRail)
        assertFalse(h479.defaultRailExpanded)
        assertFalse(h479.isExpandedTwoPane)
        assertTrue(h479.isWideSinglePane)
        assertTrue(h479.isLargeWindow)

        val h480 = WindowBreakpoints(widthDp = 1200.dp, heightDp = 480.dp)
        assertTrue(h480.useNavigationRail)
        assertTrue(h480.defaultRailExpanded)
        assertTrue(h480.isExpandedTwoPane)

        // withContentWidthOffset clamps to 0.dp when railWidthDp > widthDp
        val clamped = WindowBreakpoints(widthDp = 120.dp, heightDp = 800.dp).withContentWidthOffset(220.dp)
        assertEquals(0.dp, clamped.widthDp)
        assertEquals(800.dp, clamped.heightDp)
        assertFalse(clamped.isWideSinglePane)
        assertFalse(clamped.useNavigationRail)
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
