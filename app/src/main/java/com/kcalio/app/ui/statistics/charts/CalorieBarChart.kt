package com.kcalio.app.ui.statistics.charts

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kcalio.app.R
import com.kcalio.app.domain.model.CalorieAdherenceStatus
import com.kcalio.app.domain.model.CalorieBucketPoint
import com.kcalio.app.ui.components.formatLocalizedInteger
import com.kcalio.app.ui.theme.DataNumeralMediumStyle
import com.kcalio.app.ui.theme.DataNumeralSmallStyle
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

private val ChartCardShape = RoundedCornerShape(24.dp)
private val ShortWeekdayFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("EEE", Locale.getDefault())
private val AxisDateFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MMM d", Locale.getDefault())
private val ScrubDateFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("EEE, MMM d", Locale.getDefault())

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
fun CalorieBarChart(
    buckets: List<CalorieBucketPoint>,
    palette: ChartPalette,
    onOpenDiaryDate: (String) -> Unit,
    modifier: Modifier = Modifier,
    closePainter: Painter = painterResource(R.drawable.ic_close),
    titleStyle: TextStyle = MaterialTheme.typography.titleMediumEmphasized.copy(color = palette.onSurface),
    subtitleStyle: TextStyle = MaterialTheme.typography.bodySmall.copy(color = palette.onSurfaceVariant),
    axisLabelStyle: TextStyle = DataNumeralSmallStyle.copy(color = palette.onSurfaceVariant),
    legendTextStyle: TextStyle = axisLabelStyle,
    scrubTitleStyle: TextStyle = MaterialTheme.typography.labelLarge.copy(color = palette.onSurface),
    scrubSubtitleStyle: TextStyle = MaterialTheme.typography.labelSmall.copy(color = palette.onSurfaceVariant),
    scrubNumeralStyle: TextStyle = DataNumeralMediumStyle.copy(color = palette.onSurface),
    textCache: ChartAxisTextCache? = null,
) {
    val selectedIndexState = remember(buckets) { mutableStateOf<Int?>(null) }
    var selectedIndex by selectedIndexState
    val revealController = rememberChartRevealController()
    val isWeekly = remember(buckets) { buckets.any { it.totalDaysCount > 1 } }

    val axisScale = remember(buckets) {
        var maxKcal = 0f
        var maxGoal: Float? = null
        for (i in buckets.indices) {
            val bucket = buckets[i]
            val avg = bucket.avgKcal.toFloat()
            if (avg.isFinite() && avg > maxKcal) maxKcal = avg
            val g = bucket.goalKcal?.toFloat()
            if (g != null && g.isFinite() && (maxGoal == null || g > maxGoal)) {
                maxGoal = g
            }
        }
        computeCalorieAxisScale(maxValue = maxKcal, maxGoal = maxGoal)
    }

    val selectedBucket = selectedIndex?.let { buckets.getOrNull(it) }
    val previousActionLabel = stringResource(R.string.stats_action_previous_point)
    val nextActionLabel = stringResource(R.string.stats_action_next_point)
    val clearActionLabel = stringResource(R.string.stats_action_clear_selection)
    val chartDescription = stringResource(R.string.stats_calorie_chart_cd, buckets.size)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .onChartVisibilityReveal(revealController)
            .clip(ChartCardShape)
            .background(palette.surfaceContainerLow)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Header & scrub readout slot
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = stringResource(R.string.stats_calorie_chart_title),
                        style = titleStyle,
                        modifier = Modifier.semantics { heading() },
                    )
                    Text(
                        text = stringResource(
                            if (isWeekly) {
                                R.string.stats_calorie_chart_subtitle_weekly
                            } else {
                                R.string.stats_calorie_chart_subtitle_daily
                            },
                        ),
                        style = subtitleStyle,
                    )
                }

                if (selectedBucket != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        val ctaHeight = ButtonDefaults.ExtraSmallContainerHeight
                        FilledTonalButton(
                            onClick = { onOpenDiaryDate(selectedBucket.endDateIso) },
                            shapes = ButtonDefaults.shapesFor(ctaHeight),
                            contentPadding = ButtonDefaults.contentPaddingFor(ctaHeight),
                        ) {
                            Text(
                                text = stringResource(R.string.stats_open_diary),
                                style = ButtonDefaults.textStyleFor(ctaHeight),
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                        IconButton(
                            onClick = { selectedIndex = null },
                            shapes = IconButtonDefaults.shapes(),
                        ) {
                            Icon(
                                painter = closePainter,
                                contentDescription = clearActionLabel,
                                tint = palette.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }

            if (selectedBucket == null) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    LegendDotItem(
                        color = palette.calorieBarColor(CalorieAdherenceStatus.ON_TARGET),
                        label = stringResource(R.string.stats_legend_on_target),
                        textColor = palette.onSurfaceVariant,
                        textStyle = legendTextStyle,
                    )
                    LegendDotItem(
                        color = palette.calorieBarColor(CalorieAdherenceStatus.UNDER_TARGET),
                        label = stringResource(R.string.stats_legend_under),
                        textColor = palette.onSurfaceVariant,
                        textStyle = legendTextStyle,
                    )
                    LegendDotItem(
                        color = palette.calorieBarColor(CalorieAdherenceStatus.OVER_TARGET),
                        label = stringResource(R.string.stats_legend_over),
                        textColor = palette.onSurfaceVariant,
                        textStyle = legendTextStyle,
                    )
                    LegendDashItem(
                        color = palette.onSurfaceVariant,
                        label = stringResource(R.string.stats_legend_goal),
                        textColor = palette.onSurfaceVariant,
                        textStyle = legendTextStyle,
                    )
                }
            } else {
                CalorieScrubSummaryRow(
                    bucket = selectedBucket,
                    palette = palette,
                    titleStyle = scrubTitleStyle,
                    subtitleStyle = scrubSubtitleStyle,
                    numeralStyle = scrubNumeralStyle,
                    axisLabelStyle = axisLabelStyle,
                    textCache = textCache,
                )
            }
        }

        // Plot canvas
        val fallbackMeasurer = if (textCache == null) rememberTextMeasurer() else null
        val activeMeasurer = textCache?.textMeasurer ?: fallbackMeasurer!!
        val maxAxisLabels = if (buckets.size <= 7) 7 else 5
        val xLabelIndices = remember(buckets.size, maxAxisLabels) {
            selectAxisLabelIndices(count = buckets.size, maxLabels = maxAxisLabels)
        }

        // Caller-owned primitive buffers (reused across draw passes, zero allocations in onDrawBehind).
        val barLefts = remember(buckets.size) { FloatArray(buckets.size) }
        val barRights = remember(buckets.size) { FloatArray(buckets.size) }
        val barTops = remember(buckets.size) { FloatArray(buckets.size) }
        val barColors = remember(buckets, palette) {
            Array(buckets.size) { i -> palette.calorieBarColor(buckets[i].status) }
        }
        val goalPath = remember { Path() }
        val dashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f) }
        val plotXBoundsRef = remember { FloatArray(2) }
        val revealProvider = remember(revealController) { { revealController.value } }
        val selectedIndexProvider = remember(selectedIndexState) { { selectedIndexState.value } }
        val plotLeftProvider = remember(plotXBoundsRef) { { plotXBoundsRef[0] } }
        val plotRightProvider = remember(plotXBoundsRef) { { plotXBoundsRef[1] } }
        val onSelectBucket = remember(selectedIndexState) { { idx: Int -> selectedIndexState.value = idx } }
        val onClearBucket = remember(selectedIndexState) { { selectedIndexState.value = null } }

        val selectedDescription = selectedBucket?.let { bucket ->
            val dateLabel = textCache?.formatScrubDateRange(bucket.startDateIso, bucket.endDateIso)
                ?: formatScrubDateRange(bucket.startDateIso, bucket.endDateIso)
            if (bucket.loggedDaysCount > 0) {
                val statusLabel = when (bucket.status) {
                    CalorieAdherenceStatus.ON_TARGET -> stringResource(R.string.stats_legend_on_target)
                    CalorieAdherenceStatus.UNDER_TARGET -> stringResource(R.string.stats_legend_under)
                    CalorieAdherenceStatus.OVER_TARGET -> stringResource(R.string.stats_legend_over)
                    CalorieAdherenceStatus.NO_GOAL -> stringResource(R.string.stats_legend_no_goal)
                    CalorieAdherenceStatus.NO_DATA -> stringResource(R.string.stats_scrub_no_data)
                }
                stringResource(
                    R.string.stats_calorie_bucket_cd,
                    dateLabel,
                    textCache?.formatIntTick(bucket.avgKcal.roundToInt())
                        ?: formatLocalizedInteger(bucket.avgKcal.roundToInt()),
                    statusLabel,
                )
            } else {
                "$dateLabel: ${stringResource(R.string.stats_scrub_no_data)}"
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(196.dp)
                .chartAccessibilitySemantics(
                    contentDescription = chartDescription,
                    bucketCount = buckets.size,
                    selectedIndex = selectedIndex,
                    previousLabel = previousActionLabel,
                    nextLabel = nextActionLabel,
                    clearLabel = clearActionLabel,
                    onSelectIndex = onSelectBucket,
                    onClearSelection = onClearBucket,
                    selectedDescription = selectedDescription,
                )
                .chartScrubGestures(
                    bucketCount = buckets.size,
                    plotLeftPxProvider = plotLeftProvider,
                    plotRightPxProvider = plotRightProvider,
                    onSelectIndex = onSelectBucket,
                    onClearSelection = onClearBucket,
                )
                .graphicsLayer()
                .drawWithCache {
                    val yTickLayouts = Array(axisScale.ticks.size) { idx ->
                        val tickInt = axisScale.ticks[idx].roundToInt()
                        if (textCache != null) {
                            textCache.measureTick(textCache.formatIntTick(tickInt))
                        } else {
                            activeMeasurer.measure(
                                text = formatLocalizedInteger(tickInt),
                                style = axisLabelStyle,
                                maxLines = 1,
                            )
                        }
                    }
                    val shortWeekday = !isWeekly && buckets.size <= 7
                    val xLabelLayouts = Array(xLabelIndices.size) { idx ->
                        val dateIso = buckets[xLabelIndices[idx]].startDateIso
                        if (textCache != null) {
                            textCache.measureTick(textCache.formatAxisLabel(dateIso, shortWeekday))
                        } else {
                            activeMeasurer.measure(
                                text = formatAxisBucketLabel(dateIso = dateIso, shortWeekday = shortWeekday),
                                style = axisLabelStyle,
                                maxLines = 1,
                            )
                        }
                    }

                    var maxTickWidth = 0
                    for (i in yTickLayouts.indices) {
                        val w = yTickLayouts[i].size.width
                        if (w > maxTickWidth) maxTickWidth = w
                    }
                    var maxXLabelHeight = 0
                    for (i in xLabelLayouts.indices) {
                        val h = xLabelLayouts[i].size.height
                        if (h > maxXLabelHeight) maxXLabelHeight = h
                    }

                    val yGapPx = 8.dp.toPx()
                    val xGapPx = 6.dp.toPx()
                    val topPadPx = 8.dp.toPx()
                    val rightPadPx = 6.dp.toPx()
                    val bounds = ChartPlotBounds(
                        left = maxTickWidth + yGapPx,
                        top = topPadPx,
                        right = (size.width - rightPadPx).coerceAtLeast(maxTickWidth + yGapPx + 1f),
                        bottom = (size.height - maxXLabelHeight - xGapPx).coerceAtLeast(topPadPx + 1f),
                    )
                    plotXBoundsRef[0] = bounds.left
                    plotXBoundsRef[1] = bounds.right

                    val count = buckets.size
                    val slotWidth = if (count > 0) bounds.width / count.toFloat() else 0f
                    val barFillRatio = when {
                        count <= 7 -> 0.56f
                        count <= 14 -> 0.64f
                        else -> 0.72f
                    }
                    val barWidth = (slotWidth * barFillRatio).coerceIn(2.dp.toPx(), 28.dp.toPx())
                    val barHalf = barWidth * 0.5f
                    val cornerRadiusPx = minOf(barHalf, 6.dp.toPx())
                    val barCorner = CornerRadius(cornerRadiusPx, cornerRadiusPx)
                    val emptyBarHeight = 3.dp.toPx()

                    goalPath.rewind()
                    var goalSegmentOpen = false
                    for (i in 0 until count) {
                        val centerX = barSlotCenterX(i, count, bounds)
                        barLefts[i] = centerX - barHalf
                        barRights[i] = centerX + barHalf

                        val bucket = buckets[i]
                        barTops[i] = if (bucket.loggedDaysCount > 0 && bucket.avgKcal > 0.0) {
                            projectY(
                                value = bucket.avgKcal.toFloat().coerceAtMost(axisScale.maxValue),
                                scale = axisScale,
                                bounds = bounds,
                            )
                        } else {
                            (bounds.bottom - emptyBarHeight).coerceAtLeast(bounds.top)
                        }

                        val goal = bucket.goalKcal
                        if (goal != null && goal > 0) {
                            val gy = projectY(
                                value = goal.toFloat().coerceAtMost(axisScale.maxValue),
                                scale = axisScale,
                                bounds = bounds,
                            )
                            val segLeft = bounds.left + i * slotWidth
                            val segRight = segLeft + slotWidth
                            if (!goalSegmentOpen) {
                                goalPath.moveTo(segLeft, gy)
                                goalSegmentOpen = true
                            } else {
                                goalPath.lineTo(segLeft, gy)
                            }
                            goalPath.lineTo(segRight, gy)
                        } else {
                            goalSegmentOpen = false
                        }
                    }

                    val gridStrokePx = 1.dp.toPx()
                    val goalStroke = Stroke(
                        width = 1.75.dp.toPx(),
                        cap = StrokeCap.Round,
                        pathEffect = dashEffect,
                    )
                    val selectionStroke = Stroke(width = 1.75.dp.toPx())
                    val gridColor = palette.outlineVariant
                    val goalLineColor = palette.onSurfaceVariant
                    val highlightSlotColor = palette.surfaceContainerHigh
                    val selectedStrokeColor = palette.onSurface

                    onDrawBehind {
                        val reveal = revealProvider().coerceIn(0f, 1f)
                        val activeIdx = selectedIndexProvider()

                        // Horizontal gridlines & Y-axis labels
                        for (t in axisScale.ticks.indices) {
                            val tickY = projectY(axisScale.ticks[t], axisScale, bounds)
                            drawLine(
                                color = gridColor,
                                start = Offset(bounds.left, tickY),
                                end = Offset(bounds.right, tickY),
                                strokeWidth = gridStrokePx,
                            )
                            val layout = yTickLayouts[t]
                            val labelX = (bounds.left - yGapPx - layout.size.width).coerceAtLeast(0f)
                            val labelY = (tickY - layout.size.height * 0.5f).coerceIn(
                                0f,
                                (bounds.bottom - layout.size.height).coerceAtLeast(0f),
                            )
                            drawText(
                                textLayoutResult = layout,
                                topLeft = Offset(labelX, labelY),
                            )
                        }

                        // Highlight band for selected bucket
                        if (activeIdx != null && activeIdx in 0 until count) {
                            val slotLeft = bounds.left + activeIdx * slotWidth
                            drawRect(
                                color = highlightSlotColor,
                                topLeft = Offset(slotLeft, bounds.top),
                                size = Size(slotWidth, bounds.height),
                            )
                        }

                        // Bars
                        for (i in 0 until count) {
                            val fullTop = barTops[i]
                            val animatedTop = bounds.bottom - (bounds.bottom - fullTop) * reveal
                            val barHeight = (bounds.bottom - animatedTop).coerceAtLeast(0f)
                            if (barHeight > 0.5f) {
                                val topLeft = Offset(barLefts[i], animatedTop)
                                val rectSize = Size(barRights[i] - barLefts[i], barHeight)
                                drawRoundRect(
                                    color = barColors[i],
                                    topLeft = topLeft,
                                    size = rectSize,
                                    cornerRadius = barCorner,
                                )
                                if (activeIdx == i) {
                                    drawRoundRect(
                                        color = selectedStrokeColor,
                                        topLeft = topLeft,
                                        size = rectSize,
                                        cornerRadius = barCorner,
                                        style = selectionStroke,
                                    )
                                }
                            }
                        }

                        // Dashed historical goal line
                        if (!goalPath.isEmpty) {
                            drawPath(
                                path = goalPath,
                                color = goalLineColor,
                                style = goalStroke,
                            )
                        }

                        // X-axis date labels
                        val labelTopY = bounds.bottom + xGapPx
                        for (idxPos in xLabelIndices.indices) {
                            val bucketIdx = xLabelIndices[idxPos]
                            val layout = xLabelLayouts[idxPos]
                            val centerX = barSlotCenterX(bucketIdx, count, bounds)
                            val clampedX = (centerX - layout.size.width * 0.5f).coerceIn(
                                0f,
                                (size.width - layout.size.width).coerceAtLeast(0f),
                            )
                            drawText(
                                textLayoutResult = layout,
                                topLeft = Offset(clampedX, labelTopY),
                            )
                        }
                    }
                },
        )
    }
}

@Composable
private fun CalorieScrubSummaryRow(
    bucket: CalorieBucketPoint,
    palette: ChartPalette,
    titleStyle: TextStyle,
    subtitleStyle: TextStyle,
    numeralStyle: TextStyle,
    axisLabelStyle: TextStyle,
    textCache: ChartAxisTextCache?,
) {
    val dateLabel = remember(bucket.startDateIso, bucket.endDateIso, textCache) {
        textCache?.formatScrubDateRange(bucket.startDateIso, bucket.endDateIso)
            ?: formatScrubDateRange(bucket.startDateIso, bucket.endDateIso)
    }
    val statusColor = palette.calorieBarColor(bucket.status)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(palette.surfaceContainerHigh)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .background(statusColor, CircleShape)
                    .semantics { hideFromAccessibility() },
            )
            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                BasicText(
                    text = dateLabel,
                    style = titleStyle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (bucket.totalDaysCount > 1) {
                    BasicText(
                        text = stringResource(
                            R.string.stats_scrub_logged_days_format,
                            bucket.loggedDaysCount,
                            bucket.totalDaysCount,
                        ),
                        style = subtitleStyle,
                        maxLines = 1,
                    )
                }
            }
        }

        Column(horizontalAlignment = Alignment.End) {
            val kcalText = if (bucket.loggedDaysCount > 0) {
                val avgInt = bucket.avgKcal.roundToInt()
                val formatted = textCache?.formatIntTick(avgInt) ?: formatLocalizedInteger(avgInt)
                if (bucket.totalDaysCount > 1) {
                    stringResource(R.string.stats_scrub_kcal_avg_value, formatted)
                } else {
                    stringResource(R.string.stats_scrub_kcal_value, formatted)
                }
            } else {
                stringResource(R.string.stats_scrub_no_data)
            }
            BasicText(
                text = kcalText,
                style = numeralStyle,
                maxLines = 1,
            )
            val goal = bucket.goalKcal
            if (goal != null && goal > 0) {
                BasicText(
                    text = stringResource(
                        R.string.stats_scrub_goal_value,
                        textCache?.formatIntTick(goal) ?: formatLocalizedInteger(goal),
                    ),
                    style = axisLabelStyle,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
internal fun LegendDotItem(
    color: Color,
    label: String,
    textColor: Color,
    textStyle: TextStyle = DataNumeralSmallStyle.copy(color = textColor),
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .background(color, CircleShape)
                .semantics { hideFromAccessibility() },
        )
        BasicText(
            text = label,
            style = textStyle,
            maxLines = 1,
        )
    }
}

@Composable
internal fun LegendDashItem(
    color: Color,
    label: String,
    textColor: Color,
    textStyle: TextStyle = DataNumeralSmallStyle.copy(color = textColor),
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            modifier = Modifier
                .width(12.dp)
                .height(2.dp)
                .background(color, CircleShape)
                .semantics { hideFromAccessibility() },
        )
        BasicText(
            text = label,
            style = textStyle,
            maxLines = 1,
        )
    }
}

class ChartAxisTextCache(
    val textMeasurer: TextMeasurer,
    private val axisLabelStyle: TextStyle,
) {
    private val shortWeekdayLabels = HashMap<String, String>(16)
    private val axisDateLabels = HashMap<String, String>(64)
    private val scrubDateLabels = HashMap<String, String>(64)
    private val intTickLabels = HashMap<Int, String>(16)
    private val weightTickLabels = HashMap<Float, String>(16)
    private val layoutCache = HashMap<String, TextLayoutResult>(64)

    fun formatAxisLabel(dateIso: String, shortWeekday: Boolean): String {
        val map = if (shortWeekday) shortWeekdayLabels else axisDateLabels
        map[dateIso]?.let { return it }
        if (map.size >= MAX_CACHE_ENTRIES) map.clear()
        val formatted = formatAxisBucketLabel(dateIso = dateIso, shortWeekday = shortWeekday)
        map[dateIso] = formatted
        return formatted
    }

    fun formatScrubDateRange(startDateIso: String, endDateIso: String): String {
        val key = if (startDateIso == endDateIso) startDateIso else "$startDateIso|$endDateIso"
        scrubDateLabels[key]?.let { return it }
        if (scrubDateLabels.size >= MAX_CACHE_ENTRIES) scrubDateLabels.clear()
        val formatted = com.kcalio.app.ui.statistics.charts.formatScrubDateRange(startDateIso, endDateIso)
        scrubDateLabels[key] = formatted
        return formatted
    }

    fun formatIntTick(value: Int): String {
        intTickLabels[value]?.let { return it }
        if (intTickLabels.size >= MAX_CACHE_ENTRIES) intTickLabels.clear()
        val formatted = formatLocalizedInteger(value)
        intTickLabels[value] = formatted
        return formatted
    }

    fun formatWeightTick(value: Float): String {
        weightTickLabels[value]?.let { return it }
        if (weightTickLabels.size >= MAX_CACHE_ENTRIES) weightTickLabels.clear()
        val formatted = String.format(Locale.US, "%.1f", value)
        weightTickLabels[value] = formatted
        return formatted
    }

    fun measureTick(label: String): TextLayoutResult {
        layoutCache[label]?.let { return it }
        if (layoutCache.size >= MAX_CACHE_ENTRIES) layoutCache.clear()
        val measured = textMeasurer.measure(
            text = label,
            style = axisLabelStyle,
            maxLines = 1,
        )
        layoutCache[label] = measured
        return measured
    }

    private companion object {
        const val MAX_CACHE_ENTRIES = 256
    }
}

internal fun formatAxisBucketLabel(
    dateIso: String,
    shortWeekday: Boolean,
): String {
    val parsed = runCatching { LocalDate.parse(dateIso) }.getOrNull() ?: return dateIso
    return parsed.format(if (shortWeekday) ShortWeekdayFormatter else AxisDateFormatter)
}

internal fun formatScrubDateRange(
    startDateIso: String,
    endDateIso: String,
): String {
    val start = runCatching { LocalDate.parse(startDateIso) }.getOrNull() ?: return startDateIso
    if (startDateIso == endDateIso) {
        return start.format(ScrubDateFormatter)
    }
    val end = runCatching { LocalDate.parse(endDateIso) }.getOrNull() ?: return "$startDateIso – $endDateIso"
    return "${start.format(AxisDateFormatter)} – ${end.format(AxisDateFormatter)}"
}
