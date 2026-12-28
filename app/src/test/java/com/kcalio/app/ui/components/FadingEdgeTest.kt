package com.kcalio.app.ui.components

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FadingEdgeTest {

    @Test
    fun lazyListFadeFractions_atStartMidEndAndNonScrollable() {
        val edgePx = 96f

        // 1. All items fit (neither direction scrollable) -> zero fade on both sides
        val nonScrollable = computeLazyListFadeFractions(
            canScrollBackward = false,
            canScrollForward = false,
            firstVisibleItemIndex = 0,
            firstVisibleItemScrollOffset = 0,
            lastVisibleItemIndex = 4,
            lastVisibleItemEndOffset = 300,
            totalItemsCount = 5,
            viewportEndOffset = 400,
            afterContentPadding = 0,
            edgeWidthPx = edgePx,
        )
        assertEquals(0f, nonScrollable.startFraction, 1e-4f)
        assertEquals(0f, nonScrollable.endFraction, 1e-4f)

        // 2. At rest with overflow on the trailing edge -> crisp start, full end fade
        val atStart = computeLazyListFadeFractions(
            canScrollBackward = false,
            canScrollForward = true,
            firstVisibleItemIndex = 0,
            firstVisibleItemScrollOffset = 0,
            lastVisibleItemIndex = 3,
            lastVisibleItemEndOffset = 450,
            totalItemsCount = 5,
            viewportEndOffset = 384,
            afterContentPadding = 16,
            edgeWidthPx = edgePx,
        )
        assertEquals(0f, atStart.startFraction, 1e-4f)
        assertEquals(1f, atStart.endFraction, 1e-4f)

        // 3. Partially scrolled from start (48px / 96px = 0.5) -> proportional start fade + full end fade
        val partialStart = computeLazyListFadeFractions(
            canScrollBackward = true,
            canScrollForward = true,
            firstVisibleItemIndex = 0,
            firstVisibleItemScrollOffset = 48,
            lastVisibleItemIndex = 3,
            lastVisibleItemEndOffset = 420,
            totalItemsCount = 5,
            viewportEndOffset = 384,
            afterContentPadding = 16,
            edgeWidthPx = edgePx,
        )
        assertEquals(0.5f, partialStart.startFraction, 1e-4f)
        assertEquals(1f, partialStart.endFraction, 1e-4f)

        // 4. Scrolled past first item and close to end (24px remaining / 96px = 0.25)
        val nearEnd = computeLazyListFadeFractions(
            canScrollBackward = true,
            canScrollForward = true,
            firstVisibleItemIndex = 1,
            firstVisibleItemScrollOffset = 20,
            lastVisibleItemIndex = 4,
            lastVisibleItemEndOffset = 392,
            totalItemsCount = 5,
            viewportEndOffset = 384,
            afterContentPadding = 16,
            edgeWidthPx = edgePx,
        )
        assertEquals(1f, nearEnd.startFraction, 1e-4f)
        assertEquals(0.25f, nearEnd.endFraction, 1e-4f)

        // 5. Fully at end -> full start fade, zero end fade
        val atEnd = computeLazyListFadeFractions(
            canScrollBackward = true,
            canScrollForward = false,
            firstVisibleItemIndex = 1,
            firstVisibleItemScrollOffset = 60,
            lastVisibleItemIndex = 4,
            lastVisibleItemEndOffset = 368,
            totalItemsCount = 5,
            viewportEndOffset = 384,
            afterContentPadding = 16,
            edgeWidthPx = edgePx,
        )
        assertEquals(1f, atEnd.startFraction, 1e-4f)
        assertEquals(0f, atEnd.endFraction, 1e-4f)

        // 6. Reverse layout swaps start and end fractions
        val reversed = computeLazyListFadeFractions(
            canScrollBackward = false,
            canScrollForward = true,
            firstVisibleItemIndex = 0,
            firstVisibleItemScrollOffset = 0,
            lastVisibleItemIndex = 3,
            lastVisibleItemEndOffset = 450,
            totalItemsCount = 5,
            viewportEndOffset = 384,
            afterContentPadding = 16,
            edgeWidthPx = edgePx,
            reverseLayout = true,
        )
        assertEquals(1f, reversed.startFraction, 1e-4f)
        assertEquals(0f, reversed.endFraction, 1e-4f)
    }

    @Test
    fun scrollStateFadeFractions_tracksScrollDistanceProportionally() {
        val edgePx = 100f

        assertEquals(
            HorizontalFadeFractions(0f, 0f),
            computeScrollStateFadeFractions(scrollValue = 0, maxValue = 0, edgeWidthPx = edgePx),
        )
        assertEquals(
            HorizontalFadeFractions(0f, 0f),
            computeScrollStateFadeFractions(scrollValue = 0, maxValue = Int.MAX_VALUE, edgeWidthPx = edgePx),
        )
        assertEquals(
            HorizontalFadeFractions(0f, 1f),
            computeScrollStateFadeFractions(scrollValue = 0, maxValue = 300, edgeWidthPx = edgePx),
        )
        assertEquals(
            HorizontalFadeFractions(0.5f, 1f),
            computeScrollStateFadeFractions(scrollValue = 50, maxValue = 300, edgeWidthPx = edgePx),
        )
        assertEquals(
            HorizontalFadeFractions(1f, 0.25f),
            computeScrollStateFadeFractions(scrollValue = 275, maxValue = 300, edgeWidthPx = edgePx),
        )
        assertEquals(
            HorizontalFadeFractions(1f, 0f),
            computeScrollStateFadeFractions(scrollValue = 300, maxValue = 300, edgeWidthPx = edgePx),
        )
    }

    @Test
    fun colorStops_skipWhenZero_areMonotonic_andClampOnNarrowViewports() {
        // Neither side fades -> returns null (skips mask pass)
        assertNull(
            buildHorizontalFadeColorStops(
                leftFadeFraction = 0f,
                rightFadeFraction = 0f,
                edgeWidthPx = 96f,
                viewportWidthPx = 1000f,
            ),
        )

        // Trailing fade only
        val rightOnly = buildHorizontalFadeColorStops(
            leftFadeFraction = 0f,
            rightFadeFraction = 1f,
            edgeWidthPx = 100f,
            viewportWidthPx = 1000f,
        )
        assertNotNull(rightOnly)
        assertEquals(0f, rightOnly!!.first().first, 1e-4f)
        assertEquals(Color.Black, rightOnly.first().second)
        assertEquals(1f, rightOnly.last().first, 1e-4f)
        assertEquals(Color.Transparent, rightOnly.last().second)

        // Dual fade on ultra-narrow viewport clamps cleanly at 0.5 without inverting stops
        val narrowDual = buildHorizontalFadeColorStops(
            leftFadeFraction = 1f,
            rightFadeFraction = 1f,
            edgeWidthPx = 200f,
            viewportWidthPx = 120f,
        )
        assertNotNull(narrowDual)
        assertEquals(Color.Transparent, narrowDual!!.first().second)
        assertEquals(Color.Transparent, narrowDual.last().second)
        for (i in 1 until narrowDual.size) {
            assertTrue(
                "Expected monotonic stop positions at index $i: ${narrowDual[i - 1].first} <= ${narrowDual[i].first}",
                narrowDual[i - 1].first <= narrowDual[i].first,
            )
        }
    }
}
