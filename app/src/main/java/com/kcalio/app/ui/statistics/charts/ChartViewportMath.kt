package com.kcalio.app.ui.statistics.charts

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sqrt

private val WeightStepCandidates = floatArrayOf(0.5f, 1.0f, 2.0f, 5.0f, 10.0f, 20.0f, 50.0f)

fun computeCalorieAxisScale(
    maxValue: Float,
    maxGoal: Float?,
): ChartAxisScale {
    val safeMax = maxValue.takeIf { it.isFinite() }?.coerceAtLeast(0f) ?: 0f
    val safeGoal = maxGoal?.takeIf { it.isFinite() }?.coerceAtLeast(0f) ?: 0f
    val rawPeak = maxOf(safeMax, safeGoal, 1500f)
    val rawStep = rawPeak / 3f
    val stepUnit = if (rawStep <= 1000f) 250f else 500f
    val step = ceil(rawStep / stepUnit) * stepUnit
    val ticks = floatArrayOf(0f, step, step * 2f, step * 3f)
    return ChartAxisScale(
        minValue = 0f,
        maxValue = step * 3f,
        ticks = ticks,
    )
}

fun computeWeightAxisScale(
    minKg: Float,
    maxKg: Float,
): ChartAxisScale {
    val minFinite = minKg.isFinite()
    val maxFinite = maxKg.isFinite()
    val lo: Float
    val hi: Float
    when {
        !minFinite && !maxFinite -> {
            lo = 69.0f
            hi = 71.0f
        }
        minFinite && !maxFinite -> {
            lo = minKg
            hi = minKg
        }
        !minFinite && maxFinite -> {
            lo = maxKg
            hi = maxKg
        }
        else -> {
            lo = minOf(minKg, maxKg)
            hi = maxOf(minKg, maxKg)
        }
    }

    val rawSpan = (hi - lo).coerceAtLeast(0f)
    if (rawSpan < 0.01f) {
        val step = 0.5f
        val center = (lo + hi) * 0.5f
        var minTick = floor((center - 0.5f) / step) * step
        var maxTick = ceil((center + 0.5f) / step) * step
        if (maxTick - minTick < 1.0f) {
            maxTick = minTick + 1.0f
        }
        if (minTick > lo) minTick -= step
        if (maxTick < hi) maxTick += step
        val intervals = ((maxTick - minTick) / step).roundToInt().coerceAtLeast(2)
        val ticks = FloatArray(intervals + 1) { idx -> minTick + idx * step }
        return ChartAxisScale(
            minValue = ticks[0],
            maxValue = ticks[ticks.lastIndex],
            ticks = ticks,
        )
    }

    val pad = maxOf(0.15f, rawSpan * 0.08f)
    for (i in WeightStepCandidates.indices) {
        val step = WeightStepCandidates[i]
        val minTick = floor((lo - pad) / step) * step
        val maxTick = ceil((hi + pad) / step) * step
        val span = maxTick - minTick
        val intervals = (span / step).roundToInt()
        if (span >= 1.0f && intervals in 2..4) {
            val ticks = FloatArray(intervals + 1) { idx -> minTick + idx * step }
            return ChartAxisScale(
                minValue = ticks[0],
                maxValue = ticks[ticks.lastIndex],
                ticks = ticks,
            )
        }
    }

    val fallbackStep = ceil(((hi + pad) - (lo - pad)) / 3f).coerceAtLeast(1f)
    val minTick = floor((lo - pad) / fallbackStep) * fallbackStep
    val maxTick = minTick + fallbackStep * 3f
    val adjustedMax = if (maxTick < hi) maxTick + fallbackStep else maxTick
    val intervals = ((adjustedMax - minTick) / fallbackStep).roundToInt().coerceAtLeast(3)
    val ticks = FloatArray(intervals + 1) { idx -> minTick + idx * fallbackStep }
    return ChartAxisScale(
        minValue = ticks[0],
        maxValue = ticks[ticks.lastIndex],
        ticks = ticks,
    )
}

fun projectY(
    value: Float,
    scale: ChartAxisScale,
    bounds: ChartPlotBounds,
): Float {
    val span = scale.maxValue - scale.minValue
    if (span <= 0f || !value.isFinite()) return bounds.bottom
    val fraction = (value - scale.minValue) / span
    return bounds.bottom - fraction * bounds.height
}

fun barSlotCenterX(
    index: Int,
    count: Int,
    bounds: ChartPlotBounds,
): Float {
    if (count <= 0) return (bounds.left + bounds.right) * 0.5f
    val clampedIndex = index.coerceIn(0, count - 1)
    val slotWidth = bounds.width / count.toFloat()
    return bounds.left + (clampedIndex + 0.5f) * slotWidth
}

fun hitTestBucketIndex(
    touchX: Float,
    count: Int,
    bounds: ChartPlotBounds,
): Int {
    if (count <= 0 || bounds.width <= 0f || !touchX.isFinite()) return -1
    val normalized = ((touchX - bounds.left) / bounds.width).coerceIn(0f, 1f)
    val index = (normalized * count.toFloat()).toInt()
    return index.coerceIn(0, count - 1)
}

fun selectAxisLabelIndices(
    count: Int,
    maxLabels: Int,
): IntArray {
    if (count <= 0 || maxLabels <= 0) return IntArray(0)
    if (maxLabels == 1) return intArrayOf(0)
    if (count <= maxLabels) return IntArray(count) { it }

    val result = IntArray(maxLabels)
    result[0] = 0
    result[maxLabels - 1] = count - 1
    for (i in 1 until maxLabels - 1) {
        val ideal = ((i.toDouble() * (count - 1)) / (maxLabels - 1)).roundToInt()
        val minAllowed = result[i - 1] + 1
        val maxAllowed = count - 1 - (maxLabels - 1 - i)
        result[i] = ideal.coerceIn(minAllowed, maxAllowed)
    }
    return result
}

/**
 * Computes Fritsch-Carlson monotone cubic Hermite Bezier segments for [pointCount] points in
 * [xs] / [ys], writing `6` floats per segment (`cx1, cy1, cx2, cy2, x1, y1`) into [outSegments]
 * with zero heap allocations.
 *
 * Returns the number of segments written: `(pointCount - 1).coerceAtLeast(0)`.
 */
fun computeMonotoneCubicSegments(
    xs: FloatArray,
    ys: FloatArray,
    outSegments: FloatArray,
    pointCount: Int = xs.size,
): Int {
    val n = minOf(pointCount, xs.size, ys.size)
    if (n <= 1) return 0
    val segmentCount = n - 1
    require(outSegments.size >= segmentCount * 6) {
        "outSegments must hold at least ${segmentCount * 6} floats"
    }

    // Pass 1: Store dx_k at [6*k + 0] and secant_k at [6*k + 1] inside outSegments.
    for (k in 0 until segmentCount) {
        val dx = xs[k + 1] - xs[k]
        val secant = if (dx > 0f) (ys[k + 1] - ys[k]) / dx else 0f
        val base = k * 6
        outSegments[base] = dx
        outSegments[base + 1] = secant
    }

    // Pass 2: Store preliminary slope m_k at [6*k + 2] (and lastSlope for point n - 1).
    outSegments[2] = outSegments[1]
    var lastSlope = outSegments[(segmentCount - 1) * 6 + 1]
    for (k in 1 until segmentCount) {
        val prevSecant = outSegments[(k - 1) * 6 + 1]
        val currSecant = outSegments[k * 6 + 1]
        val slope = if (prevSecant == 0f || currSecant == 0f || (prevSecant > 0f) != (currSecant > 0f)) {
            0f
        } else {
            val prevDx = outSegments[(k - 1) * 6]
            val currDx = outSegments[k * 6]
            val w1 = 2f * currDx + prevDx
            val w2 = currDx + 2f * prevDx
            (w1 + w2) / (w1 / prevSecant + w2 / currSecant)
        }
        outSegments[k * 6 + 2] = slope
    }

    // Pass 3: Fritsch-Carlson monotonicity clamping so alpha^2 + beta^2 <= 9.
    for (k in 0 until segmentCount) {
        val base = k * 6
        val secant = outSegments[base + 1]
        if (secant == 0f) {
            outSegments[base + 2] = 0f
            if (k + 1 < segmentCount) {
                outSegments[(k + 1) * 6 + 2] = 0f
            } else {
                lastSlope = 0f
            }
        } else {
            val m0 = outSegments[base + 2]
            val m1 = if (k + 1 < segmentCount) outSegments[(k + 1) * 6 + 2] else lastSlope
            val alpha = m0 / secant
            val beta = m1 / secant
            val sqMag = alpha * alpha + beta * beta
            if (sqMag > 9f) {
                val tau = 3f / sqrt(sqMag)
                outSegments[base + 2] = tau * alpha * secant
                val clampedM1 = tau * beta * secant
                if (k + 1 < segmentCount) {
                    outSegments[(k + 1) * 6 + 2] = clampedM1
                } else {
                    lastSlope = clampedM1
                }
            }
        }
    }

    // Pass 4: Convert (dx_k, m_k, m_{k+1}) into cubic Bezier control points in place.
    // Reading (k + 1) * 6 + 2 occurs before overwriting k * 6 + 0..5, so no overlap corruption.
    for (k in 0 until segmentCount) {
        val base = k * 6
        val x0 = xs[k]
        val y0 = ys[k]
        val x1 = xs[k + 1]
        val y1 = ys[k + 1]
        val dx = outSegments[base]
        val m0 = outSegments[base + 2]
        val m1 = if (k + 1 < segmentCount) outSegments[(k + 1) * 6 + 2] else lastSlope

        val thirdDx = dx / 3f
        val minY = minOf(y0, y1)
        val maxY = maxOf(y0, y1)

        val cx1 = x0 + thirdDx
        val cy1 = (y0 + thirdDx * m0).coerceIn(minY, maxY)
        val cx2 = x1 - thirdDx
        val cy2 = (y1 - thirdDx * m1).coerceIn(minY, maxY)

        outSegments[base] = cx1
        outSegments[base + 1] = cy1
        outSegments[base + 2] = cx2
        outSegments[base + 3] = cy2
        outSegments[base + 4] = x1
        outSegments[base + 5] = y1
    }

    return segmentCount
}
