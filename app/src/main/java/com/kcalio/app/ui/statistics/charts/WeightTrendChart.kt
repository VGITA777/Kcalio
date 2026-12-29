package com.kcalio.app.ui.statistics.charts

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kcalio.app.R
import com.kcalio.app.domain.model.GoalDirection
import com.kcalio.app.domain.model.WeightChartPoint
import com.kcalio.app.domain.model.WeightTrendSummary
import com.kcalio.app.ui.theme.DataNumeralMediumStyle
import com.kcalio.app.ui.theme.DataNumeralSmallStyle
import com.kcalio.app.ui.theme.DataNumeralTitleStyle
import java.util.Locale
import kotlin.math.abs

private val WeightCardShape = RoundedCornerShape(24.dp)

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
fun WeightTrendChart(
    weightTrend: WeightTrendSummary,
    palette: ChartPalette,
    onLogWeight: () -> Unit,
    modifier: Modifier = Modifier,
    monitorWeightPainter: Painter = painterResource(R.drawable.ic_monitor_weight),
    trendingFlatPainter: Painter = painterResource(R.drawable.ic_trending_flat),
    trendingDownPainter: Painter = painterResource(R.drawable.ic_trending_down),
    trendingUpPainter: Painter = painterResource(R.drawable.ic_trending_up),
    closePainter: Painter = painterResource(R.drawable.ic_close),
    titleStyle: TextStyle = MaterialTheme.typography.titleMediumEmphasized.copy(color = palette.onSurface),
    subtitleStyle: TextStyle = MaterialTheme.typography.bodySmall.copy(color = palette.onSurfaceVariant),
    axisLabelStyle: TextStyle = DataNumeralSmallStyle.copy(color = palette.onSurfaceVariant),
    legendTextStyle: TextStyle = axisLabelStyle,
    tileLabelStyle: TextStyle = MaterialTheme.typography.labelSmall.copy(color = palette.onSurfaceVariant),
    tileValueStyle: TextStyle = DataNumeralTitleStyle.copy(color = palette.onSurface),
    scrubTitleStyle: TextStyle = MaterialTheme.typography.labelLarge.copy(color = palette.onSurface),
    textCache: ChartAxisTextCache? = null,
) {
    val hasAnyPlotData = remember(weightTrend) {
        weightTrend.weighInCount > 0 || weightTrend.points.any { it.rollingAverage7dKg != null }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(WeightCardShape)
            .background(palette.surfaceContainerLow)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = stringResource(R.string.stats_weight_chart_title),
                    style = titleStyle,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    text = stringResource(R.string.stats_weight_chart_subtitle),
                    style = subtitleStyle,
                )
            }

            if (hasAnyPlotData && weightTrend.periodDeltaKg != null) {
                WeightDeltaBadge(
                    deltaKg = weightTrend.periodDeltaKg,
                    goalDirection = weightTrend.goalDirection,
                    palette = palette,
                    trendingFlatPainter = trendingFlatPainter,
                    trendingDownPainter = trendingDownPainter,
                    trendingUpPainter = trendingUpPainter,
                )
            }
        }

        if (!hasAnyPlotData) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(palette.surfaceContainer)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(R.string.stats_weight_empty_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.onSurfaceVariant,
                )
                val buttonHeight = ButtonDefaults.MinHeight
                FilledTonalButton(
                    onClick = onLogWeight,
                    shapes = ButtonDefaults.shapesFor(buttonHeight),
                    contentPadding = ButtonDefaults.contentPaddingFor(buttonHeight),
                ) {
                    Icon(
                        painter = monitorWeightPainter,
                        contentDescription = null,
                        modifier = Modifier.size(ButtonDefaults.iconSizeFor(buttonHeight)),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.stats_log_weight),
                        style = ButtonDefaults.textStyleFor(buttonHeight),
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
            return
        }

        val points = weightTrend.points
        val selectedIndexState = remember(points) { mutableStateOf<Int?>(null) }
        var selectedIndex by selectedIndexState
        val revealController = rememberChartRevealController()
        val selectedPoint = selectedIndex?.let { points.getOrNull(it) }

        val axisScale = remember(points) {
            var minKg = Float.POSITIVE_INFINITY
            var maxKg = Float.NEGATIVE_INFINITY
            for (i in points.indices) {
                val p = points[i]
                p.actualWeightKg?.toFloat()?.let { w ->
                    if (w.isFinite()) {
                        if (w < minKg) minKg = w
                        if (w > maxKg) maxKg = w
                    }
                }
                p.rollingAverage7dKg?.toFloat()?.let { r ->
                    if (r.isFinite()) {
                        if (r < minKg) minKg = r
                        if (r > maxKg) maxKg = r
                    }
                }
            }
            computeWeightAxisScale(minKg = minKg, maxKg = maxKg)
        }

        // Summary metrics or scrubbed day readout
        if (selectedPoint == null) {
            WeightMetricsSummaryRow(
                weightTrend = weightTrend,
                palette = palette,
                tileLabelStyle = tileLabelStyle,
                tileValueStyle = tileValueStyle,
            )
        } else {
            WeightScrubRow(
                point = selectedPoint,
                palette = palette,
                closePainter = closePainter,
                scrubTitleStyle = scrubTitleStyle,
                axisLabelStyle = axisLabelStyle,
                textCache = textCache,
                clearLabel = stringResource(R.string.stats_action_clear_selection),
                onClear = { selectedIndex = null },
            )
        }

        val fallbackMeasurer = if (textCache == null) rememberTextMeasurer() else null
        val activeMeasurer = textCache?.textMeasurer ?: fallbackMeasurer!!
        val maxAxisLabels = if (points.size <= 7) 7 else 5
        val xLabelIndices = remember(points.size, maxAxisLabels) {
            selectAxisLabelIndices(count = points.size, maxLabels = maxAxisLabels)
        }

        val count = points.size
        val rollingXs = remember(count) { FloatArray(count) }
        val rollingYs = remember(count) { FloatArray(count) }
        val bezierSegments = remember(count) { FloatArray(((count - 1).coerceAtLeast(0)) * 6) }
        val actualXs = remember(count) { FloatArray(count) }
        val actualYs = remember(count) { FloatArray(count) }
        val hasActual = remember(count) { BooleanArray(count) }
        val hasRolling = remember(count) { BooleanArray(count) }
        val allRollingYs = remember(count) { FloatArray(count) }
        val rollingPath = remember { Path() }
        val plotXBoundsRef = remember { FloatArray(2) }
        val revealProvider = remember(revealController) { { revealController.value } }
        val selectedIndexProvider = remember(selectedIndexState) { { selectedIndexState.value } }
        val plotLeftProvider = remember(plotXBoundsRef) { { plotXBoundsRef[0] } }
        val plotRightProvider = remember(plotXBoundsRef) { { plotXBoundsRef[1] } }
        val onSelectPoint = remember(selectedIndexState) { { idx: Int -> selectedIndexState.value = idx } }
        val onClearPoint = remember(selectedIndexState) { { selectedIndexState.value = null } }

        val previousActionLabel = stringResource(R.string.stats_action_previous_point)
        val nextActionLabel = stringResource(R.string.stats_action_next_point)
        val clearActionLabel = stringResource(R.string.stats_action_clear_selection)
        val chartDescription = pluralStringResource(
            R.plurals.stats_weight_chart_cd,
            points.size,
            points.size,
        )

        val selectedDescription = selectedPoint?.let { point ->
            val dateLabel = textCache?.formatScrubDateRange(point.dateIso, point.dateIso)
                ?: formatScrubDateRange(point.dateIso, point.dateIso)
            val actualText = point.actualWeightKg?.let {
                stringResource(R.string.stats_weight_value_kg, formatOneDecimal(it))
            } ?: stringResource(R.string.stats_weight_no_weigh_in)
            val rollingText = point.rollingAverage7dKg?.let {
                "${stringResource(R.string.stats_weight_avg_label)} ${
                    stringResource(R.string.stats_weight_value_kg, formatOneDecimal(it))
                }"
            } ?: "${stringResource(R.string.stats_weight_avg_label)} —"
            "$dateLabel: $actualText, $rollingText"
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(188.dp)
                .onChartVisibilityReveal(revealController)
                .chartAccessibilitySemantics(
                    contentDescription = chartDescription,
                    bucketCount = points.size,
                    selectedIndex = selectedIndex,
                    previousLabel = previousActionLabel,
                    nextLabel = nextActionLabel,
                    clearLabel = clearActionLabel,
                    onSelectIndex = onSelectPoint,
                    onClearSelection = onClearPoint,
                    selectedDescription = selectedDescription,
                )
                .chartScrubGestures(
                    bucketCount = points.size,
                    plotLeftPxProvider = plotLeftProvider,
                    plotRightPxProvider = plotRightProvider,
                    onSelectIndex = onSelectPoint,
                )
                .graphicsLayer()
                .drawWithCache {
                    val yTickLayouts = Array(axisScale.ticks.size) { idx ->
                        val tickVal = axisScale.ticks[idx]
                        if (textCache != null) {
                            textCache.measureTick(textCache.formatWeightTick(tickVal))
                        } else {
                            activeMeasurer.measure(
                                text = String.format(Locale.US, "%.1f", tickVal),
                                style = axisLabelStyle,
                                maxLines = 1,
                            )
                        }
                    }
                    val shortWeekday = points.size <= 7
                    val xLabelLayouts = Array(xLabelIndices.size) { idx ->
                        val dateIso = points[xLabelIndices[idx]].dateIso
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
                    val topPadPx = 10.dp.toPx()
                    val rightPadPx = 8.dp.toPx()
                    val bounds = ChartPlotBounds(
                        left = maxTickWidth + yGapPx,
                        top = topPadPx,
                        right = (size.width - rightPadPx).coerceAtLeast(maxTickWidth + yGapPx + 1f),
                        bottom = (size.height - maxXLabelHeight - xGapPx).coerceAtLeast(topPadPx + 1f),
                    )
                    plotXBoundsRef[0] = bounds.left
                    plotXBoundsRef[1] = bounds.right

                    rollingPath.rewind()
                    var runCount = 0
                    for (i in 0 until count) {
                        val point = points[i]
                        val cx = barSlotCenterX(i, count, bounds)
                        val actual = point.actualWeightKg?.toFloat()
                        if (actual != null && actual.isFinite()) {
                            hasActual[i] = true
                            actualXs[i] = cx
                            actualYs[i] = projectY(actual, axisScale, bounds)
                        } else {
                            hasActual[i] = false
                        }

                        val rolling = point.rollingAverage7dKg?.toFloat()
                        if (rolling != null && rolling.isFinite()) {
                            val ry = projectY(rolling, axisScale, bounds)
                            hasRolling[i] = true
                            allRollingYs[i] = ry
                            rollingXs[runCount] = cx
                            rollingYs[runCount] = ry
                            runCount++
                        } else {
                            hasRolling[i] = false
                            if (runCount > 0) {
                                appendSmoothRun(
                                    path = rollingPath,
                                    xs = rollingXs,
                                    ys = rollingYs,
                                    runCount = runCount,
                                    bezierSegments = bezierSegments,
                                )
                                runCount = 0
                            }
                        }
                    }
                    if (runCount > 0) {
                        appendSmoothRun(
                            path = rollingPath,
                            xs = rollingXs,
                            ys = rollingYs,
                            runCount = runCount,
                            bezierSegments = bezierSegments,
                        )
                    }

                    val gridStrokePx = 1.dp.toPx()
                    val curveStroke = Stroke(
                        width = 2.75.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                    )
                    val dotOuterRadiusPx = 4.5.dp.toPx()
                    val dotInnerRadiusPx = 2.75.dp.toPx()
                    val selectedOuterRadiusPx = 6.5.dp.toPx()
                    val gridColor = palette.outlineVariant
                    val curveColor = palette.primary
                    val dotFillColor = palette.tertiary
                    val dotRingColor = palette.surfaceContainerLowest
                    val selectedCursorColor = palette.onSurface

                    onDrawBehind {
                        val reveal = revealProvider().coerceIn(0f, 1f)
                        val activeIdx = selectedIndexProvider()

                        // Gridlines & Y-axis labels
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

                        // Selected cursor line
                        if (activeIdx != null && activeIdx in 0 until count) {
                            val cursorX = barSlotCenterX(activeIdx, count, bounds)
                            drawLine(
                                color = selectedCursorColor,
                                start = Offset(cursorX, bounds.top),
                                end = Offset(cursorX, bounds.bottom),
                                strokeWidth = gridStrokePx,
                            )
                        }

                        // Smooth 7-day rolling curve clipped horizontally by reveal progress
                        val revealRight = bounds.left + bounds.width * reveal
                        if (!rollingPath.isEmpty && revealRight > bounds.left) {
                            clipRect(
                                left = bounds.left - dotOuterRadiusPx,
                                top = bounds.top - dotOuterRadiusPx,
                                right = revealRight + dotOuterRadiusPx,
                                bottom = bounds.bottom + dotOuterRadiusPx,
                            ) {
                                drawPath(
                                    path = rollingPath,
                                    color = curveColor,
                                    style = curveStroke,
                                )
                            }
                        }

                        // Discrete actual weigh-in markers
                        for (i in 0 until count) {
                            if (!hasActual[i]) continue
                            val cx = actualXs[i]
                            if (cx <= revealRight) {
                                val cy = actualYs[i]
                                val isSelected = activeIdx == i
                                drawCircle(
                                    color = dotRingColor,
                                    radius = if (isSelected) selectedOuterRadiusPx else dotOuterRadiusPx,
                                    center = Offset(cx, cy),
                                )
                                drawCircle(
                                    color = dotFillColor,
                                    radius = if (isSelected) dotOuterRadiusPx else dotInnerRadiusPx,
                                    center = Offset(cx, cy),
                                )
                            }
                        }

                        // Selected rolling point indicator if no actual weigh-in on that day
                        if (activeIdx != null && activeIdx in 0 until count && hasRolling[activeIdx] && !hasActual[activeIdx]) {
                            val cx = barSlotCenterX(activeIdx, count, bounds)
                            val cy = allRollingYs[activeIdx]
                            drawCircle(
                                color = dotRingColor,
                                radius = selectedOuterRadiusPx,
                                center = Offset(cx, cy),
                            )
                            drawCircle(
                                color = curveColor,
                                radius = dotOuterRadiusPx,
                                center = Offset(cx, cy),
                            )
                        }

                        // X-axis date labels
                        val labelTopY = bounds.bottom + xGapPx
                        for (idxPos in xLabelIndices.indices) {
                            val ptIdx = xLabelIndices[idxPos]
                            val layout = xLabelLayouts[idxPos]
                            val centerX = barSlotCenterX(ptIdx, count, bounds)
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

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            LegendDotItem(
                color = palette.tertiary,
                label = stringResource(R.string.stats_weight_legend_actual),
                textColor = palette.onSurfaceVariant,
                textStyle = legendTextStyle,
            )
            LegendDashItem(
                color = palette.primary,
                label = stringResource(R.string.stats_weight_legend_rolling),
                textColor = palette.onSurfaceVariant,
                textStyle = legendTextStyle,
            )
        }
    }
}

private fun appendSmoothRun(
    path: Path,
    xs: FloatArray,
    ys: FloatArray,
    runCount: Int,
    bezierSegments: FloatArray,
) {
    if (runCount <= 0) return
    path.moveTo(xs[0], ys[0])
    if (runCount == 1) {
        path.lineTo(xs[0] + 0.5f, ys[0])
        return
    }
    val segments = computeMonotoneCubicSegments(
        xs = xs,
        ys = ys,
        outSegments = bezierSegments,
        pointCount = runCount,
    )
    for (s in 0 until segments) {
        val base = s * 6
        path.cubicTo(
            bezierSegments[base],
            bezierSegments[base + 1],
            bezierSegments[base + 2],
            bezierSegments[base + 3],
            bezierSegments[base + 4],
            bezierSegments[base + 5],
        )
    }
}

@Composable
private fun WeightDeltaBadge(
    deltaKg: Double,
    goalDirection: GoalDirection?,
    palette: ChartPalette,
    trendingFlatPainter: Painter,
    trendingDownPainter: Painter,
    trendingUpPainter: Painter,
) {
    val iconPainter: Painter
    val containerColor: Color
    val contentColor: Color
    when {
        abs(deltaKg) < 0.05 -> {
            iconPainter = trendingFlatPainter
            containerColor = palette.surfaceContainerHigh
            contentColor = palette.onSurfaceVariant
        }
        deltaKg < 0.0 -> {
            val favorable = goalDirection == GoalDirection.LOSE || goalDirection == null
            iconPainter = trendingDownPainter
            containerColor = if (favorable) palette.primaryContainer else palette.tertiaryContainer
            contentColor = if (favorable) palette.onPrimaryContainer else palette.onTertiaryContainer
        }
        else -> {
            val favorable = goalDirection == GoalDirection.GAIN
            iconPainter = trendingUpPainter
            containerColor = if (favorable) palette.primaryContainer else palette.tertiaryContainer
            contentColor = if (favorable) palette.onPrimaryContainer else palette.onTertiaryContainer
        }
    }
    val sign = if (deltaKg >= 0.05) "+" else ""
    val formatted = String.format(Locale.US, "%.1f", deltaKg)

    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(containerColor)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            painter = iconPainter,
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(16.dp),
        )
        BasicText(
            text = stringResource(R.string.stats_weight_delta_kg, sign, formatted),
            style = DataNumeralSmallStyle.copy(color = contentColor),
            maxLines = 1,
        )
    }
}

@Composable
private fun WeightMetricsSummaryRow(
    weightTrend: WeightTrendSummary,
    palette: ChartPalette,
    tileLabelStyle: TextStyle,
    tileValueStyle: TextStyle,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        WeightStatTile(
            label = stringResource(R.string.stats_weight_latest_label),
            value = weightTrend.latestWeightKg?.let {
                stringResource(R.string.stats_weight_value_kg, formatOneDecimal(it))
            } ?: "—",
            palette = palette,
            labelStyle = tileLabelStyle,
            valueStyle = tileValueStyle,
            modifier = Modifier.weight(1f),
        )
        WeightStatTile(
            label = stringResource(R.string.stats_weight_avg_label),
            value = weightTrend.rollingAverageLatestKg?.let {
                stringResource(R.string.stats_weight_value_kg, formatOneDecimal(it))
            } ?: "—",
            palette = palette,
            labelStyle = tileLabelStyle,
            valueStyle = tileValueStyle,
            modifier = Modifier.weight(1f),
        )
        val observed = weightTrend.observedWeeklyRateKg
        val planned = weightTrend.plannedWeeklyRateKg
        val paceValue = when {
            observed != null -> {
                val sign = if (observed >= 0.05) "+" else ""
                stringResource(R.string.stats_weight_rate_kg_wk, sign, formatOneDecimal(observed))
            }
            planned != null -> {
                val sign = if (planned >= 0.05) "+" else ""
                stringResource(R.string.stats_weight_rate_kg_wk, sign, formatOneDecimal(planned))
            }
            else -> "—"
        }
        WeightStatTile(
            label = stringResource(
                if (observed != null || planned == null) {
                    R.string.stats_weight_pace_label
                } else {
                    R.string.stats_weight_planned_label
                },
            ),
            value = paceValue,
            palette = palette,
            labelStyle = tileLabelStyle,
            valueStyle = tileValueStyle,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun WeightStatTile(
    label: String,
    value: String,
    palette: ChartPalette,
    labelStyle: TextStyle,
    valueStyle: TextStyle,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(palette.surfaceContainer)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        BasicText(
            text = label,
            style = labelStyle,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        BasicText(
            text = value,
            style = valueStyle,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun WeightScrubRow(
    point: WeightChartPoint,
    palette: ChartPalette,
    closePainter: Painter,
    scrubTitleStyle: TextStyle,
    axisLabelStyle: TextStyle,
    textCache: ChartAxisTextCache?,
    clearLabel: String,
    onClear: () -> Unit,
) {
    val dateLabel = remember(point.dateIso, textCache) {
        textCache?.formatScrubDateRange(point.dateIso, point.dateIso)
            ?: formatScrubDateRange(point.dateIso, point.dateIso)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(palette.surfaceContainerHigh)
            .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            BasicText(
                text = dateLabel,
                style = scrubTitleStyle,
                maxLines = 1,
            )
            val actualText = point.actualWeightKg?.let {
                stringResource(R.string.stats_weight_value_kg, formatOneDecimal(it))
            } ?: stringResource(R.string.stats_weight_no_weigh_in)
            val rollingText = point.rollingAverage7dKg?.let {
                "${stringResource(R.string.stats_weight_avg_label)}: ${
                    stringResource(R.string.stats_weight_value_kg, formatOneDecimal(it))
                }"
            } ?: "${stringResource(R.string.stats_weight_avg_label)}: —"
            BasicText(
                text = "$actualText · $rollingText",
                style = axisLabelStyle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        IconButton(
            onClick = onClear,
            shapes = IconButtonDefaults.shapes(),
        ) {
            Icon(
                painter = closePainter,
                contentDescription = clearLabel,
                tint = palette.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

private fun formatOneDecimal(value: Double): String =
    String.format(Locale.US, "%.1f", value)
