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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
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
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.kcalio.app.R
import com.kcalio.app.domain.model.CalorieBucketPoint
import com.kcalio.app.domain.model.MacroDistributionSummary
import com.kcalio.app.ui.components.formatLocalizedInteger
import com.kcalio.app.ui.theme.DataNumeralMediumStyle
import com.kcalio.app.ui.theme.DataNumeralSmallStyle
import kotlin.math.roundToInt

private val MacroCardShape = RoundedCornerShape(24.dp)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MacroSharePillBar(
    macroDistribution: MacroDistributionSummary,
    palette: ChartPalette,
    modifier: Modifier = Modifier,
    proteinShape: Shape = MaterialShapes.Clover4Leaf.toShape(),
    carbsShape: Shape = MaterialShapes.Sunny.toShape(),
    fatShape: Shape = MaterialShapes.Cookie4Sided.toShape(),
    titleStyle: TextStyle = MaterialTheme.typography.titleMediumEmphasized.copy(color = palette.onSurface),
    subtitleStyle: TextStyle = MaterialTheme.typography.bodySmall.copy(color = palette.onSurfaceVariant),
    bodyTextStyle: TextStyle = MaterialTheme.typography.bodyMedium.copy(color = palette.onSurface),
    mediumNumeralStyle: TextStyle = DataNumeralMediumStyle.copy(color = palette.onSurface),
    smallVariantStyle: TextStyle = DataNumeralSmallStyle.copy(color = palette.onSurfaceVariant),
) {
    val revealController = rememberChartRevealController()
    val revealProvider = remember(revealController) { { revealController.value } }

    val proteinShare = macroDistribution.proteinKcalShare.coerceAtLeast(0f)
    val carbsShare = macroDistribution.carbsKcalShare.coerceAtLeast(0f)
    val fatShare = macroDistribution.fatKcalShare.coerceAtLeast(0f)
    val totalShare = proteinShare + carbsShare + fatShare

    Column(
        modifier = modifier
            .fillMaxWidth()
            .onChartVisibilityReveal(revealController)
            .clip(MacroCardShape)
            .background(palette.surfaceContainerLow)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = stringResource(R.string.stats_macro_split_title),
                style = titleStyle,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                text = stringResource(R.string.stats_macro_split_subtitle),
                style = subtitleStyle,
            )
        }

        // Proportional 3-macro pill bar
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(14.dp)
                .graphicsLayer()
                .drawWithCache {
                    val gapPx = 3.dp.toPx()
                    val corner = CornerRadius(size.height * 0.5f, size.height * 0.5f)
                    val trackColor = palette.surfaceContainerHighest
                    val pColor = palette.protein
                    val cColor = palette.carbs
                    val fColor = palette.fat

                    onDrawBehind {
                        drawRoundRect(
                            color = trackColor,
                            topLeft = Offset.Zero,
                            size = size,
                            cornerRadius = corner,
                        )
                        if (totalShare <= 0f) return@onDrawBehind

                        val reveal = revealProvider().coerceIn(0f, 1f)
                        var activeCount = 0
                        if (proteinShare > 0f) activeCount++
                        if (carbsShare > 0f) activeCount++
                        if (fatShare > 0f) activeCount++

                        val totalGap = gapPx * (activeCount - 1).coerceAtLeast(0)
                        val usableWidth = ((size.width - totalGap) * reveal).coerceAtLeast(0f)
                        var currentX = 0f

                        if (proteinShare > 0f) {
                            val w = usableWidth * (proteinShare / totalShare)
                            if (w > 0.5f) {
                                drawRoundRect(
                                    color = pColor,
                                    topLeft = Offset(currentX, 0f),
                                    size = Size(w, size.height),
                                    cornerRadius = corner,
                                )
                            }
                            currentX += w + gapPx
                        }
                        if (carbsShare > 0f) {
                            val w = usableWidth * (carbsShare / totalShare)
                            if (w > 0.5f) {
                                drawRoundRect(
                                    color = cColor,
                                    topLeft = Offset(currentX, 0f),
                                    size = Size(w, size.height),
                                    cornerRadius = corner,
                                )
                            }
                            currentX += w + gapPx
                        }
                        if (fatShare > 0f) {
                            val w = usableWidth * (fatShare / totalShare)
                            if (w > 0.5f) {
                                drawRoundRect(
                                    color = fColor,
                                    topLeft = Offset(currentX, 0f),
                                    size = Size(w, size.height),
                                    cornerRadius = corner,
                                )
                            }
                        }
                    }
                }
                .semantics { hideFromAccessibility() },
        )

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            MacroTargetRow(
                label = stringResource(R.string.stats_macro_protein),
                avgGrams = macroDistribution.avgProteinG,
                targetGrams = macroDistribution.proteinTargetG,
                shareFraction = proteinShare,
                badgeShape = proteinShape,
                color = palette.protein,
                trackColor = palette.surfaceContainerHighest,
                bodyTextStyle = bodyTextStyle,
                mediumNumeralStyle = mediumNumeralStyle,
                smallVariantStyle = smallVariantStyle,
                revealProvider = revealProvider,
            )
            MacroTargetRow(
                label = stringResource(R.string.stats_macro_carbs),
                avgGrams = macroDistribution.avgCarbsG,
                targetGrams = macroDistribution.carbsTargetG,
                shareFraction = carbsShare,
                badgeShape = carbsShape,
                color = palette.carbs,
                trackColor = palette.surfaceContainerHighest,
                bodyTextStyle = bodyTextStyle,
                mediumNumeralStyle = mediumNumeralStyle,
                smallVariantStyle = smallVariantStyle,
                revealProvider = revealProvider,
            )
            MacroTargetRow(
                label = stringResource(R.string.stats_macro_fat),
                avgGrams = macroDistribution.avgFatG,
                targetGrams = macroDistribution.fatTargetG,
                shareFraction = fatShare,
                badgeShape = fatShape,
                color = palette.fat,
                trackColor = palette.surfaceContainerHighest,
                bodyTextStyle = bodyTextStyle,
                mediumNumeralStyle = mediumNumeralStyle,
                smallVariantStyle = smallVariantStyle,
                revealProvider = revealProvider,
            )
        }
    }
}

@Composable
private fun MacroTargetRow(
    label: String,
    avgGrams: Double,
    targetGrams: Int?,
    shareFraction: Float,
    badgeShape: Shape,
    color: Color,
    trackColor: Color,
    bodyTextStyle: TextStyle,
    mediumNumeralStyle: TextStyle,
    smallVariantStyle: TextStyle,
    revealProvider: () -> Float,
) {
    val avgRounded = avgGrams.roundToInt().coerceAtLeast(0)
    val pct = (shareFraction * 100f).roundToInt().coerceIn(0, 100)
    val targetFraction = if (targetGrams != null && targetGrams > 0) {
        (avgGrams / targetGrams.toDouble()).toFloat().coerceIn(0f, 1f)
    } else {
        0f
    }

    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(14.dp)
                        .background(color, badgeShape)
                        .semantics { hideFromAccessibility() },
                )
                BasicText(
                    text = label,
                    style = bodyTextStyle,
                    maxLines = 1,
                )
                BasicText(
                    text = stringResource(R.string.stats_macro_share_pct, pct),
                    style = smallVariantStyle,
                    maxLines = 1,
                )
            }

            val gramsLabel = if (targetGrams != null && targetGrams > 0) {
                stringResource(R.string.stats_macro_grams_of_target, avgRounded, targetGrams)
            } else {
                stringResource(R.string.stats_macro_grams_only, avgRounded)
            }
            BasicText(
                text = gramsLabel,
                style = mediumNumeralStyle,
                maxLines = 1,
            )
        }

        if (targetGrams != null && targetGrams > 0) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .graphicsLayer()
                    .drawWithCache {
                        val radius = CornerRadius(size.height * 0.5f, size.height * 0.5f)
                        onDrawBehind {
                            drawRoundRect(
                                color = trackColor,
                                topLeft = Offset.Zero,
                                size = size,
                                cornerRadius = radius,
                            )
                            val fillWidth = size.width * targetFraction * revealProvider().coerceIn(0f, 1f)
                            if (fillWidth > 0.5f) {
                                drawRoundRect(
                                    color = color,
                                    topLeft = Offset.Zero,
                                    size = Size(fillWidth, size.height),
                                    cornerRadius = radius,
                                )
                            }
                        }
                    }
                    .semantics { hideFromAccessibility() },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
fun MacroStackedBarChart(
    buckets: List<CalorieBucketPoint>,
    palette: ChartPalette,
    modifier: Modifier = Modifier,
    closePainter: Painter = painterResource(R.drawable.ic_close),
    titleStyle: TextStyle = MaterialTheme.typography.titleMediumEmphasized.copy(color = palette.onSurface),
    subtitleStyle: TextStyle = MaterialTheme.typography.bodySmall.copy(color = palette.onSurfaceVariant),
    axisLabelStyle: TextStyle = DataNumeralSmallStyle.copy(color = palette.onSurfaceVariant),
    legendTextStyle: TextStyle = axisLabelStyle,
    scrubTitleStyle: TextStyle = MaterialTheme.typography.labelLarge.copy(color = palette.onSurface),
    scrubNumeralStyle: TextStyle = DataNumeralSmallStyle.copy(color = palette.onSurface),
    textCache: ChartAxisTextCache? = null,
) {
    val selectedIndexState = remember(buckets) { mutableStateOf<Int?>(null) }
    var selectedIndex by selectedIndexState
    val revealController = rememberChartRevealController()
    val isWeekly = remember(buckets) { buckets.any { it.totalDaysCount > 1 } }

    val axisScale = remember(buckets) {
        var maxMacroKcal = 0f
        for (i in buckets.indices) {
            val b = buckets[i]
            val macroKcal = (4.0 * b.avgProteinG + 4.0 * b.avgCarbsG + 9.0 * b.avgFatG).toFloat()
            if (macroKcal.isFinite() && macroKcal > maxMacroKcal) {
                maxMacroKcal = macroKcal
            }
        }
        computeCalorieAxisScale(maxValue = maxMacroKcal, maxGoal = null)
    }

    val selectedBucket = selectedIndex?.let { buckets.getOrNull(it) }
    val previousActionLabel = stringResource(R.string.stats_action_previous_point)
    val nextActionLabel = stringResource(R.string.stats_action_next_point)
    val clearActionLabel = stringResource(R.string.stats_action_clear_selection)
    val chartDescription = pluralStringResource(
        R.plurals.stats_macro_chart_cd,
        buckets.size,
        buckets.size,
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .onChartVisibilityReveal(revealController)
            .clip(MacroCardShape)
            .background(palette.surfaceContainerLow)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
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
                        text = stringResource(R.string.stats_macro_stacked_title),
                        style = titleStyle,
                        modifier = Modifier.semantics { heading() },
                    )
                    Text(
                        text = stringResource(
                            if (isWeekly) {
                                R.string.stats_macro_stacked_subtitle_weekly
                            } else {
                                R.string.stats_macro_stacked_subtitle_daily
                            },
                        ),
                        style = subtitleStyle,
                    )
                }

                if (selectedBucket != null) {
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

            if (selectedBucket == null) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    LegendDotItem(
                        color = palette.protein,
                        label = stringResource(R.string.stats_macro_protein),
                        textColor = palette.onSurfaceVariant,
                        textStyle = legendTextStyle,
                    )
                    LegendDotItem(
                        color = palette.carbs,
                        label = stringResource(R.string.stats_macro_carbs),
                        textColor = palette.onSurfaceVariant,
                        textStyle = legendTextStyle,
                    )
                    LegendDotItem(
                        color = palette.fat,
                        label = stringResource(R.string.stats_macro_fat),
                        textColor = palette.onSurfaceVariant,
                        textStyle = legendTextStyle,
                    )
                }
            } else {
                val dateLabel = remember(selectedBucket.startDateIso, selectedBucket.endDateIso, textCache) {
                    textCache?.formatScrubDateRange(selectedBucket.startDateIso, selectedBucket.endDateIso)
                        ?: formatScrubDateRange(selectedBucket.startDateIso, selectedBucket.endDateIso)
                }
                val macroSummary = if (selectedBucket.loggedDaysCount > 0) {
                    stringResource(
                        R.string.stats_macro_scrub_summary,
                        selectedBucket.avgProteinG.roundToInt().coerceAtLeast(0),
                        selectedBucket.avgCarbsG.roundToInt().coerceAtLeast(0),
                        selectedBucket.avgFatG.roundToInt().coerceAtLeast(0),
                    )
                } else {
                    stringResource(R.string.stats_scrub_no_data)
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.surfaceContainerHigh)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicText(
                        text = dateLabel,
                        style = scrubTitleStyle,
                        maxLines = 1,
                    )
                    BasicText(
                        text = macroSummary,
                        style = scrubNumeralStyle,
                        maxLines = 1,
                    )
                }
            }
        }

        val fallbackMeasurer = if (textCache == null) rememberTextMeasurer() else null
        val activeMeasurer = textCache?.textMeasurer ?: fallbackMeasurer!!
        val maxAxisLabels = if (buckets.size <= 7) 7 else 5
        val xLabelIndices = remember(buckets.size, maxAxisLabels) {
            selectAxisLabelIndices(count = buckets.size, maxLabels = maxAxisLabels)
        }

        val count = buckets.size
        val barLefts = remember(count) { FloatArray(count) }
        val barRights = remember(count) { FloatArray(count) }
        val proteinTops = remember(count) { FloatArray(count) }
        val carbsTops = remember(count) { FloatArray(count) }
        val fatTops = remember(count) { FloatArray(count) }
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
            val macroSummary = if (bucket.loggedDaysCount > 0) {
                stringResource(
                    R.string.stats_macro_scrub_summary,
                    bucket.avgProteinG.roundToInt().coerceAtLeast(0),
                    bucket.avgCarbsG.roundToInt().coerceAtLeast(0),
                    bucket.avgFatG.roundToInt().coerceAtLeast(0),
                )
            } else {
                stringResource(R.string.stats_scrub_no_data)
            }
            "$dateLabel: $macroSummary"
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(180.dp)
                .chartAccessibilitySemantics(
                    contentDescription = chartDescription,
                    bucketCount = count,
                    selectedIndex = selectedIndex,
                    previousLabel = previousActionLabel,
                    nextLabel = nextActionLabel,
                    clearLabel = clearActionLabel,
                    onSelectIndex = onSelectBucket,
                    onClearSelection = onClearBucket,
                    selectedDescription = selectedDescription,
                )
                .chartScrubGestures(
                    bucketCount = count,
                    plotLeftPxProvider = plotLeftProvider,
                    plotRightPxProvider = plotRightProvider,
                    onSelectIndex = onSelectBucket,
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

                    val slotWidth = if (count > 0) bounds.width / count.toFloat() else 0f
                    val barFillRatio = when {
                        count <= 7 -> 0.56f
                        count <= 14 -> 0.64f
                        else -> 0.72f
                    }
                    val barWidth = (slotWidth * barFillRatio).coerceIn(2.dp.toPx(), 28.dp.toPx())
                    val barHalf = barWidth * 0.5f
                    val cornerRadiusPx = minOf(barHalf, 5.dp.toPx())
                    val barCorner = CornerRadius(cornerRadiusPx, cornerRadiusPx)

                    for (i in 0 until count) {
                        val centerX = barSlotCenterX(i, count, bounds)
                        barLefts[i] = centerX - barHalf
                        barRights[i] = centerX + barHalf

                        val b = buckets[i]
                        if (b.loggedDaysCount > 0) {
                            val pKcal = (4.0 * b.avgProteinG).toFloat().coerceAtLeast(0f)
                            val cKcal = (4.0 * b.avgCarbsG).toFloat().coerceAtLeast(0f)
                            val fKcal = (9.0 * b.avgFatG).toFloat().coerceAtLeast(0f)
                            val pCum = pKcal.coerceAtMost(axisScale.maxValue)
                            val cCum = (pKcal + cKcal).coerceAtMost(axisScale.maxValue)
                            val fCum = (pKcal + cKcal + fKcal).coerceAtMost(axisScale.maxValue)

                            proteinTops[i] = projectY(pCum, axisScale, bounds)
                            carbsTops[i] = projectY(cCum, axisScale, bounds)
                            fatTops[i] = projectY(fCum, axisScale, bounds)
                        } else {
                            proteinTops[i] = bounds.bottom
                            carbsTops[i] = bounds.bottom
                            fatTops[i] = bounds.bottom
                        }
                    }

                    val gridStrokePx = 1.dp.toPx()
                    val selectionStroke = Stroke(width = 1.75.dp.toPx())
                    val gridColor = palette.outlineVariant
                    val highlightSlotColor = palette.surfaceContainerHigh
                    val selectedStrokeColor = palette.onSurface
                    val pColor = palette.protein
                    val cColor = palette.carbs
                    val fColor = palette.fat
                    val emptyTickColor = palette.surfaceContainerHighest
                    val emptyBarHeight = 2.dp.toPx()

                    onDrawBehind {
                        val reveal = revealProvider().coerceIn(0f, 1f)
                        val activeIdx = selectedIndexProvider()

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

                        if (activeIdx != null && activeIdx in 0 until count) {
                            val slotLeft = bounds.left + activeIdx * slotWidth
                            drawRect(
                                color = highlightSlotColor,
                                topLeft = Offset(slotLeft, bounds.top),
                                size = Size(slotWidth, bounds.height),
                            )
                        }

                        for (i in 0 until count) {
                            val left = barLefts[i]
                            val width = barRights[i] - left
                            val pTop = bounds.bottom - (bounds.bottom - proteinTops[i]) * reveal
                            val cTop = bounds.bottom - (bounds.bottom - carbsTops[i]) * reveal
                            val fTop = bounds.bottom - (bounds.bottom - fatTops[i]) * reveal

                            val totalHeight = bounds.bottom - fTop
                            if (totalHeight <= 0.5f) {
                                drawRoundRect(
                                    color = emptyTickColor,
                                    topLeft = Offset(left, bounds.bottom - emptyBarHeight),
                                    size = Size(width, emptyBarHeight),
                                    cornerRadius = barCorner,
                                )
                                continue
                            }

                            if (pTop < bounds.bottom) {
                                drawRect(
                                    color = pColor,
                                    topLeft = Offset(left, pTop),
                                    size = Size(width, bounds.bottom - pTop),
                                )
                            }
                            if (cTop < pTop) {
                                drawRect(
                                    color = cColor,
                                    topLeft = Offset(left, cTop),
                                    size = Size(width, pTop - cTop),
                                )
                            }
                            if (fTop < cTop) {
                                drawRoundRect(
                                    color = fColor,
                                    topLeft = Offset(left, fTop),
                                    size = Size(width, cTop - fTop + cornerRadiusPx).coerceMaxHeight(bounds.bottom - fTop),
                                    cornerRadius = barCorner,
                                )
                                // Crisp top segment over rectangular middle/bottom
                                if (cTop - fTop > cornerRadiusPx) {
                                    drawRect(
                                        color = fColor,
                                        topLeft = Offset(left, fTop + cornerRadiusPx),
                                        size = Size(width, (cTop - fTop - cornerRadiusPx).coerceAtLeast(0f)),
                                    )
                                }
                            }

                            if (activeIdx == i) {
                                drawRoundRect(
                                    color = selectedStrokeColor,
                                    topLeft = Offset(left, fTop),
                                    size = Size(width, bounds.bottom - fTop),
                                    cornerRadius = barCorner,
                                    style = selectionStroke,
                                )
                            }
                        }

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

private fun Size.coerceMaxHeight(maxH: Float): Size =
    Size(width = width, height = height.coerceAtMost(maxH.coerceAtLeast(0f)))
