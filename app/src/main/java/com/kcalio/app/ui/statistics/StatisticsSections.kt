package com.kcalio.app.ui.statistics

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kcalio.app.R
import com.kcalio.app.domain.model.StatisticsSnapshot
import com.kcalio.app.domain.model.StatisticsTimeframe
import com.kcalio.app.domain.model.TopLoggedFoodItem
import com.kcalio.app.ui.components.formatLocalizedInteger
import com.kcalio.app.ui.statistics.charts.areSystemAnimatorsEnabled
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private val HeroTopStageShape = RoundedCornerShape(
    topStart = 32.dp,
    topEnd = 32.dp,
    bottomStart = 12.dp,
    bottomEnd = 12.dp,
)

private val HeroMetricDockShape = RoundedCornerShape(
    topStart = 12.dp,
    topEnd = 12.dp,
    bottomStart = 28.dp,
    bottomEnd = 28.dp,
)

private val EmptyBannerShape = RoundedCornerShape(24.dp)

private val SameYearRangeFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MMM d", Locale.getDefault())

private val CrossYearRangeFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.getDefault())

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun TopBarScrollBackground(
    isScrolledProvider: () -> Boolean,
    surfaceColor: Color,
    scrolledColor: Color,
    modifier: Modifier = Modifier,
) {
    // Leaf scope isolates scroll-threshold recomposition from top bar content & screen layout.
    val isScrolled = isScrolledProvider()
    val containerColorState = animateColorAsState(
        targetValue = if (isScrolled) scrolledColor else surfaceColor,
        animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "stats_topbar_bg",
    )
    Box(
        modifier = modifier.drawWithCache {
            onDrawBehind {
                drawRect(color = containerColorState.value)
            }
        },
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun StatisticsTopBar(
    onOpenSettings: () -> Unit,
    isScrolledProvider: () -> Boolean,
    horizontalMargin: Dp,
    resources: StatisticsScreenResources,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier.fillMaxWidth()) {
        TopBarScrollBackground(
            isScrolledProvider = isScrolledProvider,
            surfaceColor = resources.surfaceColor,
            scrolledColor = resources.surfaceContainerColor,
            modifier = Modifier.matchParentSize(),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(
                    start = horizontalMargin,
                    end = (horizontalMargin - 4.dp).coerceAtLeast(8.dp),
                    top = 12.dp,
                    bottom = 8.dp,
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            BasicText(
                text = stringResource(R.string.stats_title),
                style = resources.topBarTitleStyle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .semantics { heading() },
            )
            IconButton(
                onClick = onOpenSettings,
                shapes = IconButtonDefaults.shapes(),
            ) {
                Icon(
                    painter = resources.settingsPainter,
                    contentDescription = stringResource(R.string.settings),
                    tint = resources.onSurfaceColor,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun TimeframeButtonGroup(
    selectedTimeframe: StatisticsTimeframe,
    onSelectTimeframe: (StatisticsTimeframe) -> Unit,
    resources: StatisticsScreenResources,
    modifier: Modifier = Modifier,
) {
    val toggleColors = ToggleButtonDefaults.colors(
        containerColor = resources.surfaceContainerHighColor,
        contentColor = resources.onSurfaceVariantColor,
        checkedContainerColor = resources.secondaryContainerColor,
        checkedContentColor = resources.onSecondaryContainerColor,
    )
    val timeframes = StatisticsTimeframe.entries
    val lastIndex = timeframes.lastIndex

    Row(
        modifier = modifier
            .fillMaxWidth()
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
    ) {
        for (index in timeframes.indices) {
            val timeframe = timeframes[index]
            val isSelected = timeframe == selectedTimeframe
            val shapes = when (index) {
                0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
            }
            val labelRes = when (timeframe) {
                StatisticsTimeframe.WEEK -> R.string.stats_timeframe_7d
                StatisticsTimeframe.TWO_WEEKS -> R.string.stats_timeframe_14d
                StatisticsTimeframe.MONTH -> R.string.stats_timeframe_30d
                StatisticsTimeframe.QUARTER -> R.string.stats_timeframe_90d
            }
            val cdRes = when (timeframe) {
                StatisticsTimeframe.WEEK -> R.string.stats_timeframe_7d_cd
                StatisticsTimeframe.TWO_WEEKS -> R.string.stats_timeframe_14d_cd
                StatisticsTimeframe.MONTH -> R.string.stats_timeframe_30d_cd
                StatisticsTimeframe.QUARTER -> R.string.stats_timeframe_90d_cd
            }
            val cdText = stringResource(cdRes)

            ToggleButton(
                checked = isSelected,
                onCheckedChange = { checked ->
                    if (checked) onSelectTimeframe(timeframe)
                },
                shapes = shapes,
                colors = toggleColors,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .semantics {
                        role = Role.RadioButton
                        contentDescription = cdText
                    },
            ) {
                Text(
                    text = stringResource(labelRes),
                    style = if (isSelected) {
                        resources.timeframeSelectedStyle
                    } else {
                        resources.timeframeUnselectedStyle
                    },
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun DateRangeStepper(
    startDateIso: String,
    endDateIso: String,
    canStepForward: Boolean,
    windowOffset: Int,
    onPreviousWindow: () -> Unit,
    onNextWindow: () -> Unit,
    onResetToCurrentWindow: () -> Unit,
    resources: StatisticsScreenResources,
    modifier: Modifier = Modifier,
) {
    val rangeLabel = remember(startDateIso, endDateIso) {
        formatStepperDateRange(startDateIso, endDateIso)
    }
    val motionScheme = MaterialTheme.motionScheme

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .clip(CircleShape)
                .background(resources.surfaceContainerLowColor)
                .padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            IconButton(
                onClick = onPreviousWindow,
                shapes = IconButtonDefaults.shapes(),
            ) {
                Icon(
                    painter = resources.chevronLeftPainter,
                    contentDescription = stringResource(R.string.stats_previous_period),
                    tint = resources.onSurfaceColor,
                )
            }

            BasicText(
                text = rangeLabel,
                style = resources.dateStepperStyle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 4.dp),
            )

            IconButton(
                onClick = onNextWindow,
                enabled = canStepForward,
                shapes = IconButtonDefaults.shapes(),
            ) {
                Icon(
                    painter = resources.chevronRightPainter,
                    contentDescription = stringResource(R.string.stats_next_period),
                    tint = if (canStepForward) {
                        resources.onSurfaceColor
                    } else {
                        resources.outlineVariantColor
                    },
                )
            }
        }

        AnimatedVisibility(
            visible = windowOffset < 0,
            enter = fadeIn(motionScheme.fastEffectsSpec()) +
                expandHorizontally(
                    animationSpec = motionScheme.fastSpatialSpec(),
                    expandFrom = Alignment.End,
                ),
            exit = fadeOut(motionScheme.fastEffectsSpec()) +
                shrinkHorizontally(
                    animationSpec = motionScheme.fastSpatialSpec(),
                    shrinkTowards = Alignment.End,
                ),
        ) {
            val currentHeight = ButtonDefaults.ExtraSmallContainerHeight
            OutlinedButton(
                onClick = onResetToCurrentWindow,
                shapes = ButtonDefaults.shapesFor(currentHeight),
                contentPadding = ButtonDefaults.contentPaddingFor(currentHeight),
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Icon(
                    painter = resources.todayPainter,
                    contentDescription = null,
                    modifier = Modifier.size(ButtonDefaults.iconSizeFor(currentHeight)),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.stats_current_period),
                    style = ButtonDefaults.textStyleFor(currentHeight),
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun StatisticsHeroCard(
    snapshot: StatisticsSnapshot,
    resources: StatisticsScreenResources,
    modifier: Modifier = Modifier,
) {
    val hasLogs = snapshot.loggedDaysCount > 0
    val avgKcalInt = snapshot.avgDailyKcal.roundToInt().coerceAtLeast(0)
    val isPerfectOnTarget = hasLogs &&
        snapshot.daysWithGoalAndLogsCount > 0 &&
        snapshot.onTargetDaysCount == snapshot.daysWithGoalAndLogsCount

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(HeroTopStageShape)
                .background(resources.primaryContainerColor)
                .padding(horizontal = 20.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            BasicText(
                text = stringResource(R.string.stats_hero_kicker),
                style = resources.heroKickerStyle,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (hasLogs) {
                            HeroAnimatedAverageKcal(
                                targetKcal = avgKcalInt,
                                resources = resources,
                                modifier = Modifier.alignByBaseline(),
                            )
                        } else {
                            BasicText(
                                text = "—",
                                style = resources.heroKcalStyle,
                                maxLines = 1,
                                modifier = Modifier.alignByBaseline(),
                            )
                        }
                        BasicText(
                            text = stringResource(R.string.stats_hero_kcal_unit),
                            style = resources.heroUnitStyle,
                            maxLines = 1,
                            modifier = Modifier.alignByBaseline(),
                        )
                    }

                    val statusText = when {
                        !hasLogs -> stringResource(R.string.stats_hero_no_logs)
                        snapshot.avgGoalKcal == null -> stringResource(R.string.stats_hero_no_goal)
                        snapshot.avgDailyDeltaKcal != null -> {
                            val goalStr = stringResource(
                                R.string.stats_hero_of_goal,
                                formatLocalizedInteger(snapshot.avgGoalKcal),
                            )
                            val delta = snapshot.avgDailyDeltaKcal
                            val sign = when {
                                delta > 0 -> "+"
                                delta < 0 -> "−"
                                else -> ""
                            }
                            val deltaStr = stringResource(
                                R.string.stats_hero_delta_vs_goal,
                                sign,
                                formatLocalizedInteger(abs(delta)),
                            )
                            "$goalStr · $deltaStr"
                        }
                        else -> stringResource(
                            R.string.stats_hero_of_goal,
                            formatLocalizedInteger(snapshot.avgGoalKcal),
                        )
                    }
                    BasicText(
                        text = statusText,
                        style = resources.heroStatusStyle,
                    )
                }

                Spacer(modifier = Modifier.width(12.dp))

                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .background(
                            color = resources.surfaceContainerLowestColor,
                            shape = if (isPerfectOnTarget) resources.cloverShape else resources.sunnyShape,
                        )
                        .semantics { hideFromAccessibility() },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = if (isPerfectOnTarget) resources.checkPainter else resources.firePainter,
                        contentDescription = null,
                        tint = resources.primaryColor,
                        modifier = Modifier.size(28.dp),
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(HeroMetricDockShape)
                .background(resources.surfaceContainerLowColor)
                .padding(horizontal = 18.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            HeroConsistencyMetric(
                label = stringResource(R.string.stats_metric_logged),
                value = stringResource(
                    R.string.stats_metric_days_fraction,
                    snapshot.loggedDaysCount,
                    snapshot.totalDaysInWindow,
                ),
                dotShape = resources.cloverShape,
                dotColor = resources.primaryColor,
                resources = resources,
                modifier = Modifier.weight(1f),
            )
            HeroConsistencyMetric(
                label = stringResource(R.string.stats_metric_on_target),
                value = if (snapshot.daysWithGoalAndLogsCount > 0) {
                    stringResource(
                        R.string.stats_metric_days_fraction,
                        snapshot.onTargetDaysCount,
                        snapshot.daysWithGoalAndLogsCount,
                    )
                } else {
                    "—"
                },
                dotShape = resources.gemShape,
                dotColor = resources.secondaryColor,
                resources = resources,
                modifier = Modifier.weight(1f),
            )
            HeroConsistencyMetric(
                label = stringResource(R.string.stats_metric_streak),
                value = stringResource(
                    R.string.stats_metric_streak_days,
                    snapshot.currentStreakDays,
                ),
                dotShape = resources.cookie4Shape,
                dotColor = resources.tertiaryColor,
                resources = resources,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun HeroAnimatedAverageKcal(
    targetKcal: Int,
    resources: StatisticsScreenResources,
    modifier: Modifier = Modifier,
) {
    val formattedText = remember(targetKcal) {
        formatLocalizedInteger(targetKcal.coerceAtLeast(0))
    }
    val animationsEnabled = remember { areSystemAnimatorsEnabled() }
    val animatable = remember { Animatable(1f) }
    val lastTargetRef = remember { intArrayOf(targetKcal) }
    val settleSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()

    LaunchedEffect(targetKcal, animationsEnabled) {
        if (lastTargetRef[0] == targetKcal) return@LaunchedEffect
        lastTargetRef[0] = targetKcal
        if (!animationsEnabled) {
            animatable.snapTo(1f)
            return@LaunchedEffect
        }
        animatable.snapTo(0.45f)
        animatable.animateTo(1f, settleSpec)
    }

    BasicText(
        text = formattedText,
        style = resources.heroKcalStyle,
        maxLines = 1,
        modifier = modifier.graphicsLayer {
            val progress = animatable.value
            alpha = progress
            translationY = (1f - progress) * 5.dp.toPx()
        },
    )
}

@Composable
private fun HeroConsistencyMetric(
    label: String,
    value: String,
    dotShape: Shape,
    dotColor: Color,
    resources: StatisticsScreenResources,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .background(dotColor, dotShape)
                    .semantics { hideFromAccessibility() },
            )
            BasicText(
                text = label,
                style = resources.metricLabelStyle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        BasicText(
            text = value,
            style = resources.metricValueStyle,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun MostLoggedFoodsCard(
    topFoods: List<TopLoggedFoodItem>,
    resources: StatisticsScreenResources,
    modifier: Modifier = Modifier,
) {
    if (topFoods.isEmpty()) return
    val displayCount = minOf(topFoods.size, 5)

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = stringResource(R.string.stats_top_foods_title),
            style = resources.sectionHeadingStyle,
            modifier = Modifier.semantics { heading() },
        )

        Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
            for (index in 0 until displayCount) {
                val item = topFoods[index]
                val rowShape = ListItemDefaults.segmentedShapes(
                    index = index,
                    count = displayCount,
                ).shape
                val avgKcalInt = item.avgKcal.roundToInt().coerceAtLeast(0)
                val totalKcalInt = item.totalKcal.roundToInt().coerceAtLeast(0)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(rowShape)
                        .background(resources.surfaceContainerLowColor)
                        .semantics(mergeDescendants = true) {}
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(resources.secondaryContainerColor)
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText(
                            text = stringResource(R.string.stats_top_foods_count, item.logCount),
                            style = resources.foodCountStyle,
                            maxLines = 1,
                        )
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        BasicText(
                            text = item.foodName,
                            style = resources.foodNameStyle,
                        )
                        BasicText(
                            text = stringResource(
                                R.string.stats_top_foods_avg_kcal,
                                formatLocalizedInteger(avgKcalInt),
                            ),
                            style = resources.foodMetaStyle,
                            maxLines = 1,
                        )
                    }

                    BasicText(
                        text = stringResource(
                            R.string.stats_scrub_kcal_value,
                            formatLocalizedInteger(totalKcalInt),
                        ),
                        style = resources.foodTotalKcalStyle,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun StatisticsEmptyBanner(
    onOpenDiary: () -> Unit,
    resources: StatisticsScreenResources,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(EmptyBannerShape)
            .background(resources.surfaceContainerLowColor)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .background(resources.tertiaryContainerColor, resources.gemShape)
                    .semantics { hideFromAccessibility() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = resources.diaryNavPainter,
                    contentDescription = null,
                    tint = resources.onTertiaryContainerColor,
                    modifier = Modifier.size(20.dp),
                )
            }

            BasicText(
                text = stringResource(R.string.stats_empty_title),
                style = resources.emptyTitleStyle,
                modifier = Modifier
                    .weight(1f)
                    .semantics { heading() },
            )
        }

        BasicText(
            text = stringResource(R.string.stats_empty_body),
            style = resources.emptyBodyStyle,
            modifier = Modifier.widthIn(max = 420.dp),
        )

        val buttonHeight = ButtonDefaults.MinHeight
        FilledTonalButton(
            onClick = onOpenDiary,
            shapes = ButtonDefaults.shapesFor(buttonHeight),
            contentPadding = ButtonDefaults.contentPaddingFor(buttonHeight),
        ) {
            Icon(
                painter = resources.diaryNavPainter,
                contentDescription = null,
                modifier = Modifier.size(ButtonDefaults.iconSizeFor(buttonHeight)),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = stringResource(R.string.stats_empty_cta),
                style = ButtonDefaults.textStyleFor(buttonHeight),
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

private fun formatStepperDateRange(
    startDateIso: String,
    endDateIso: String,
): String {
    val start = runCatching { LocalDate.parse(startDateIso) }.getOrNull() ?: return startDateIso
    val end = runCatching { LocalDate.parse(endDateIso) }.getOrNull() ?: return endDateIso
    val formatter = if (start.year == end.year) {
        SameYearRangeFormatter
    } else {
        CrossYearRangeFormatter
    }
    return "${start.format(formatter)} – ${end.format(formatter)}"
}
