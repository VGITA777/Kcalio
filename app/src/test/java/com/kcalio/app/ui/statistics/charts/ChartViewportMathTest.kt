package com.kcalio.app.ui.statistics.charts

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChartViewportMathTest {

    @Test
    fun computeCalorieAxisScale_producesFourEvenlySpacedTicksAndHandlesSafetyBounds() {
        data class Case(
            val maxValue: Float,
            val maxGoal: Float?,
            val expectedPeak: Float,
        )

        val cases = listOf(
            Case(maxValue = 0f, maxGoal = null, expectedPeak = 1500f),
            Case(maxValue = -250f, maxGoal = -100f, expectedPeak = 1500f),
            Case(maxValue = Float.NaN, maxGoal = Float.POSITIVE_INFINITY, expectedPeak = 1500f),
            Case(maxValue = 1200f, maxGoal = 1400f, expectedPeak = 1500f),
            Case(maxValue = 1200f, maxGoal = 2200f, expectedPeak = 2250f),
            Case(maxValue = 2850f, maxGoal = 2000f, expectedPeak = 3000f),
            Case(maxValue = 3200f, maxGoal = 2400f, expectedPeak = 4500f),
            Case(maxValue = 4600f, maxGoal = null, expectedPeak = 6000f),
        )

        cases.forEach { case ->
            val scale = computeCalorieAxisScale(maxValue = case.maxValue, maxGoal = case.maxGoal)
            assertEquals(0f, scale.minValue, 1e-5f)
            assertEquals(case.expectedPeak, scale.maxValue, 1e-5f)
            assertEquals(4, scale.ticks.size)
            assertEquals(0f, scale.ticks[0], 1e-5f)
            assertEquals(scale.maxValue, scale.ticks[3], 1e-5f)

            val step = scale.ticks[1] - scale.ticks[0]
            assertTrue("Step must be positive, got $step", step > 0f)
            assertEquals(step, scale.ticks[2] - scale.ticks[1], 1e-5f)
            assertEquals(step, scale.ticks[3] - scale.ticks[2], 1e-5f)

            val safeMax = case.maxValue.takeIf { it.isFinite() }?.coerceAtLeast(0f) ?: 0f
            val safeGoal = case.maxGoal?.takeIf { it.isFinite() }?.coerceAtLeast(0f) ?: 0f
            assertTrue(scale.maxValue >= maxOf(safeMax, safeGoal, 1500f))
        }
    }

    @Test
    fun computeWeightAxisScale_autoScalesEnforcesMinSpanAndHandlesEdgeInputs() {
        // Flat / single-point series enforce >= 1.0f kg span with 0.5f step
        listOf(70.0f to 70.0f, 72.3f to 72.3f, 81.9f to 81.9f).forEach { (lo, hi) ->
            val scale = computeWeightAxisScale(lo, hi)
            assertTrue("Span < 1.0f for ($lo, $hi)", scale.maxValue - scale.minValue >= 1.0f - 1e-5f)
            assertTrue(scale.minValue <= lo + 1e-5f)
            assertTrue(scale.maxValue >= hi - 1e-5f)
            assertEvenlySpacedTicks(scale, expectedStepFractionCheck = true)
        }

        // Tight ranges choose clean 0.5f / 1.0f / 2.0f / 5.0f steps covering data
        listOf(
            74.2f to 75.4f,
            70.0f to 73.0f,
            65.0f to 72.0f,
            75.0f to 70.0f, // reversed bounds
        ).forEach { (a, b) ->
            val lo = minOf(a, b)
            val hi = maxOf(a, b)
            val scale = computeWeightAxisScale(a, b)
            assertTrue(scale.minValue <= lo + 1e-5f)
            assertTrue(scale.maxValue >= hi - 1e-5f)
            assertTrue(scale.maxValue - scale.minValue >= 1.0f - 1e-5f)
            assertEvenlySpacedTicks(scale, expectedStepFractionCheck = true)
        }

        // Non-finite fallbacks produce valid finite scale
        listOf(
            Float.NaN to Float.NaN,
            Float.POSITIVE_INFINITY to 74.0f,
            74.0f to Float.NEGATIVE_INFINITY,
        ).forEach { (minKg, maxKg) ->
            val scale = computeWeightAxisScale(minKg, maxKg)
            assertTrue(scale.minValue.isFinite() && scale.maxValue.isFinite())
            assertTrue(scale.maxValue - scale.minValue >= 1.0f - 1e-5f)
            assertEvenlySpacedTicks(scale, expectedStepFractionCheck = false)
        }
    }

    @Test
    fun projectYAndBarSlotCenterX_mapCoordinatesAccurately() {
        val bounds = ChartPlotBounds(left = 40f, top = 20f, right = 440f, bottom = 220f)
        val scale = ChartAxisScale(minValue = 0f, maxValue = 2000f, ticks = floatArrayOf(0f, 1000f, 2000f))

        assertEquals(220f, projectY(0f, scale, bounds), 1e-4f)
        assertEquals(20f, projectY(2000f, scale, bounds), 1e-4f)
        assertEquals(120f, projectY(1000f, scale, bounds), 1e-4f)
        assertEquals(220f, projectY(Float.NaN, scale, bounds), 1e-4f)

        val zeroSpanScale = ChartAxisScale(minValue = 70f, maxValue = 70f, ticks = floatArrayOf(70f))
        assertEquals(220f, projectY(70f, zeroSpanScale, bounds), 1e-4f)

        // 4 slots across [40, 440] -> width 400, slotWidth 100 -> centers 90, 190, 290, 390
        assertEquals(90f, barSlotCenterX(0, 4, bounds), 1e-4f)
        assertEquals(190f, barSlotCenterX(1, 4, bounds), 1e-4f)
        assertEquals(290f, barSlotCenterX(2, 4, bounds), 1e-4f)
        assertEquals(390f, barSlotCenterX(3, 4, bounds), 1e-4f)
        // Clamping & empty count fallback
        assertEquals(90f, barSlotCenterX(-2, 4, bounds), 1e-4f)
        assertEquals(390f, barSlotCenterX(10, 4, bounds), 1e-4f)
        assertEquals(240f, barSlotCenterX(0, 0, bounds), 1e-4f)
        assertEquals(barSlotCenterX(12, 13, bounds), barSlotCenterX(100, 13, bounds), 1e-4f)
    }

    @Test
    fun hitTestBucketIndex_handlesEmptyClampingAndExactSlotTransitions() {
        val bounds = ChartPlotBounds(left = 100f, top = 0f, right = 500f, bottom = 200f)

        assertEquals(-1, hitTestBucketIndex(250f, 0, bounds))
        assertEquals(-1, hitTestBucketIndex(250f, -3, bounds))
        assertEquals(-1, hitTestBucketIndex(Float.NaN, 4, bounds))
        assertEquals(-1, hitTestBucketIndex(250f, 4, ChartPlotBounds(100f, 0f, 100f, 200f)))

        // Left & right bounds clamp to 0 and count - 1
        assertEquals(0, hitTestBucketIndex(50f, 4, bounds))
        assertEquals(0, hitTestBucketIndex(100f, 4, bounds))
        assertEquals(3, hitTestBucketIndex(500f, 4, bounds))
        assertEquals(3, hitTestBucketIndex(650f, 4, bounds))

        // 4 slots across [100, 500] -> boundaries at 200, 300, 400
        assertEquals(0, hitTestBucketIndex(199.5f, 4, bounds))
        assertEquals(1, hitTestBucketIndex(200.5f, 4, bounds))
        assertEquals(1, hitTestBucketIndex(299.5f, 4, bounds))
        assertEquals(2, hitTestBucketIndex(300.5f, 4, bounds))
        // Bucket-switching across 90D (13 buckets), 7D, 30D, and extreme/degenerate inputs [X-2]
        assertEquals(12, hitTestBucketIndex(500f, 13, bounds))
        assertEquals(0, hitTestBucketIndex(100f, 13, bounds))
        assertEquals(6, hitTestBucketIndex(300f, 13, bounds))
        assertEquals(6, hitTestBucketIndex(500f, 7, bounds))
        assertEquals(29, hitTestBucketIndex(500f, 30, bounds))
        assertEquals(-1, hitTestBucketIndex(Float.POSITIVE_INFINITY, 13, bounds))
        assertEquals(-1, hitTestBucketIndex(Float.NEGATIVE_INFINITY, 13, bounds))
        assertEquals(0, hitTestBucketIndex(-1_000_000f, 13, bounds))
        assertEquals(12, hitTestBucketIndex(1_000_000f, 13, bounds))
    }

    @Test
    fun selectAxisLabelIndices_preservesAllSmallCountsAndEndpointsForLargeCounts() {
        assertArrayEquals(IntArray(0), selectAxisLabelIndices(count = 0, maxLabels = 5))
        assertArrayEquals(IntArray(0), selectAxisLabelIndices(count = 7, maxLabels = 0))
        assertArrayEquals(intArrayOf(0), selectAxisLabelIndices(count = 7, maxLabels = 1))
        assertArrayEquals(intArrayOf(0, 1, 2, 3, 4, 5, 6), selectAxisLabelIndices(count = 7, maxLabels = 7))
        assertArrayEquals(intArrayOf(0, 1, 2), selectAxisLabelIndices(count = 3, maxLabels = 6))

        listOf(14, 30, 90).forEach { count ->
            listOf(4, 5, 6).forEach { maxLabels ->
                val indices = selectAxisLabelIndices(count = count, maxLabels = maxLabels)
                assertEquals(maxLabels, indices.size)
                assertEquals(0, indices.first())
                assertEquals(count - 1, indices.last())
                for (i in 1 until indices.size) {
                    assertTrue(
                        "Indices not strictly increasing for count=$count maxLabels=$maxLabels: ${indices.toList()}",
                        indices[i] > indices[i - 1],
                    )
                }
            }
        }
    }

    @Test
    fun computeMonotoneCubicSegments_guaranteesNonOvershootAndHandlesFlatAndExtrema() {
        // Empty and single point produce 0 segments
        val emptyOut = FloatArray(12)
        assertEquals(0, computeMonotoneCubicSegments(FloatArray(0), FloatArray(0), emptyOut))
        assertEquals(0, computeMonotoneCubicSegments(floatArrayOf(10f), floatArrayOf(50f), emptyOut))

        // Steep step + flat plateau + local peak + valley
        // ys: 100 -> 100 (flat) -> 20 (steep drop) -> 20 (flat) -> 180 (steep rise/peak) -> 120 (valley/drop)
        val xs = floatArrayOf(0f, 30f, 60f, 90f, 120f, 150f, 999f)
        val ys = floatArrayOf(100f, 100f, 20f, 20f, 180f, 120f, 999f)
        val pointCount = 6 // intentionally < xs.size to verify caller-owned buffer reuse
        val outSegments = FloatArray(pointCount * 6)

        val segmentCount = computeMonotoneCubicSegments(
            xs = xs,
            ys = ys,
            outSegments = outSegments,
            pointCount = pointCount,
        )
        assertEquals(5, segmentCount)

        for (k in 0 until segmentCount) {
            val base = k * 6
            val x0 = xs[k]
            val y0 = ys[k]
            val x1 = xs[k + 1]
            val y1 = ys[k + 1]
            val dx = x1 - x0

            val cx1 = outSegments[base]
            val cy1 = outSegments[base + 1]
            val cx2 = outSegments[base + 2]
            val cy2 = outSegments[base + 3]
            val outX1 = outSegments[base + 4]
            val outY1 = outSegments[base + 5]

            assertEquals(x0 + dx / 3f, cx1, 1e-4f)
            assertEquals(x1 - dx / 3f, cx2, 1e-4f)
            assertEquals(x1, outX1, 1e-4f)
            assertEquals(y1, outY1, 1e-4f)

            // Monotonicity non-overshoot invariant: control Ys stay within [min(y0, y1), max(y0, y1)]
            val minY = minOf(y0, y1)
            val maxY = maxOf(y0, y1)
            assertTrue("Segment $k cy1=$cy1 outside [$minY, $maxY]", cy1 in (minY - 1e-4f)..(maxY + 1e-4f))
            assertTrue("Segment $k cy2=$cy2 outside [$minY, $maxY]", cy2 in (minY - 1e-4f)..(maxY + 1e-4f))

            // Flat segments must have completely horizontal control points
            if (y0 == y1) {
                assertEquals(y0, cy1, 1e-4f)
                assertEquals(y0, cy2, 1e-4f)
            }
        }

        // At local peak (k=4: y=180) and preceding flat-to-rise (k=3: y=20->180), tangents at extrema are 0
        // Segment 3 ends at local peak (120, 180) with slope 0 -> cy2 == 180
        assertEquals(180f, outSegments[3 * 6 + 3], 1e-4f)
        // Segment 4 starts at local peak (120, 180) with slope 0 -> cy1 == 180
        assertEquals(180f, outSegments[4 * 6 + 1], 1e-4f)

        // Folded from [X-2]: oscillating sawtooth, duplicate X, and huge 1e6f scale stress
        val sawXs = floatArrayOf(0f, 25f, 50f, 75f, 100f)
        val sawYs = floatArrayOf(10f, 90f, 10f, 90f, 10f)
        val sawOut = FloatArray(4 * 6)
        assertEquals(4, computeMonotoneCubicSegments(sawXs, sawYs, sawOut))
        assertSegmentsFiniteAndBounded(sawYs, sawOut, 4)

        val dupXs = floatArrayOf(0f, 40f, 40f, 80f)
        val dupYs = floatArrayOf(10f, 50f, 90f, 20f)
        val dupOut = FloatArray(3 * 6)
        assertEquals(3, computeMonotoneCubicSegments(dupXs, dupYs, dupOut))
        assertSegmentsFiniteAndBounded(dupYs, dupOut, 3)

        val hugeCal = computeCalorieAxisScale(1_000_000f, null)
        assertTrue(hugeCal.maxValue >= 1_000_000f)
        assertEquals(4, hugeCal.ticks.size)

        val hugeWt = computeWeightAxisScale(0f, 1_000_000f)
        assertTrue(hugeWt.minValue <= 0f)
        assertTrue(hugeWt.maxValue >= 1_000_000f)
        assertTrue(hugeWt.ticks.size >= 3)
        assertEvenlySpacedTicks(hugeWt, expectedStepFractionCheck = false)
    }

    private fun assertSegmentsFiniteAndBounded(
        ys: FloatArray,
        outSegments: FloatArray,
        segmentCount: Int,
    ) {
        for (k in 0 until segmentCount) {
            val base = k * 6
            for (j in 0 until 6) {
                assertTrue("Non-finite control float at seg=$k idx=$j", outSegments[base + j].isFinite())
            }
            val minY = minOf(ys[k], ys[k + 1])
            val maxY = maxOf(ys[k], ys[k + 1])
            assertTrue(outSegments[base + 1] in (minY - 1e-4f)..(maxY + 1e-4f))
            assertTrue(outSegments[base + 3] in (minY - 1e-4f)..(maxY + 1e-4f))
        }
    }

    private fun assertEvenlySpacedTicks(
        scale: ChartAxisScale,
        expectedStepFractionCheck: Boolean,
    ) {
        assertTrue("Expected at least 3 ticks, got ${scale.ticks.size}", scale.ticks.size >= 3)
        assertEquals(scale.minValue, scale.ticks.first(), 1e-4f)
        assertEquals(scale.maxValue, scale.ticks.last(), 1e-4f)
        val step = scale.ticks[1] - scale.ticks[0]
        assertTrue("Step must be positive, got $step", step > 0f)
        if (expectedStepFractionCheck) {
            assertTrue(
                "Expected clean step (0.5 or >= 1.0 integer), got $step",
                kotlin.math.abs(step - 0.5f) < 1e-4f || step >= 1.0f - 1e-4f,
            )
        }
        for (i in 1 until scale.ticks.size) {
            assertEquals(step, scale.ticks[i] - scale.ticks[i - 1], 1e-4f)
        }
    }
}
