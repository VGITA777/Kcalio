package com.kcalio.app.ui.statistics.charts

import com.kcalio.app.domain.model.CalorieAdherenceStatus

data class ChartAxisScale(
    val minValue: Float,
    val maxValue: Float,
    val ticks: FloatArray,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ChartAxisScale) return false
        return minValue == other.minValue &&
            maxValue == other.maxValue &&
            ticks.contentEquals(other.ticks)
    }

    override fun hashCode(): Int {
        var result = minValue.hashCode()
        result = 31 * result + maxValue.hashCode()
        result = 31 * result + ticks.contentHashCode()
        return result
    }
}

data class ChartPlotBounds(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val width: Float
        get() = (right - left).coerceAtLeast(0f)

    val height: Float
        get() = (bottom - top).coerceAtLeast(0f)
}

data class BarSeriesPoint(
    val label: String,
    val value: Float,
    val goalValue: Float?,
    val status: CalorieAdherenceStatus,
)

data class LineSeriesPoint(
    val xIndex: Int,
    val yValue: Float?,
    val label: String,
)

data class StackedMacroBarPoint(
    val label: String,
    val proteinKcal: Float,
    val carbsKcal: Float,
    val fatKcal: Float,
)
