package com.kcalio.app.ui.statistics

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.computedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.tooling.preview.Devices
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.kcalio.app.R
import com.kcalio.app.domain.model.CalorieAdherenceStatus
import com.kcalio.app.domain.model.CalorieBucketPoint
import com.kcalio.app.domain.model.GoalDirection
import com.kcalio.app.domain.model.MacroDistributionSummary
import com.kcalio.app.domain.model.MealSlot
import com.kcalio.app.domain.model.MealSlotBreakdownItem
import com.kcalio.app.domain.model.StatisticsFocusSection
import com.kcalio.app.domain.model.StatisticsSnapshot
import com.kcalio.app.domain.model.StatisticsTimeframe
import com.kcalio.app.domain.model.TopLoggedFoodItem
import com.kcalio.app.domain.model.WeightChartPoint
import com.kcalio.app.domain.model.WeightTrendSummary
import com.kcalio.app.ui.components.FormFactorPreviews
import com.kcalio.app.ui.components.rememberWindowBreakpoints
import com.kcalio.app.ui.navigation.AppNavigationShell
import com.kcalio.app.ui.navigation.FloatingNavigationPillOverlayHeight
import com.kcalio.app.ui.navigation.LocalBottomNavigationBarHeight
import com.kcalio.app.ui.navigation.LocalContentWindowBreakpoints
import com.kcalio.app.ui.navigation.LocalHasBottomNavigationBar
import com.kcalio.app.ui.navigation.Route
import com.kcalio.app.ui.statistics.charts.CalorieBarChart
import com.kcalio.app.ui.statistics.charts.ChartAxisTextCache
import com.kcalio.app.ui.statistics.charts.MacroSharePillBar
import com.kcalio.app.ui.statistics.charts.MacroStackedBarChart
import com.kcalio.app.ui.statistics.charts.MealDistributionChart
import com.kcalio.app.ui.statistics.charts.WeightTrendChart
import com.kcalio.app.ui.theme.KcalioTheme
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun StatisticsScreen(
    uiState: StatisticsUiState,
    onSelectTimeframe: (StatisticsTimeframe) -> Unit,
    onPreviousWindow: () -> Unit,
    onNextWindow: () -> Unit,
    onResetToCurrentWindow: () -> Unit,
    onOpenDiaryDate: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenLogWeight: (String) -> Unit,
    hasBottomNavigationBar: Boolean = LocalHasBottomNavigationBar.current,
    reselectEvents: Flow<Route>? = null,
    focusSection: StatisticsFocusSection? = null,
    onConsumeFocusSection: () -> Unit = {},
) {
    val breakpoints = LocalContentWindowBreakpoints.current ?: rememberWindowBreakpoints()
    val isExpandedTwoPane = breakpoints.isExpandedTwoPane
    val isLargeWindow = breakpoints.isLargeWindow
    val isWideSinglePane = breakpoints.isWideSinglePane
    val horizontalMargin = breakpoints.horizontalMargin

    val resources = LocalStatisticsScreenResources.current ?: rememberStatisticsScreenResources()
    val sharedTextMeasurer = rememberTextMeasurer(cacheSize = 32)
    val locale = LocalConfiguration.current.locales.get(0)
    val chartTextCache = remember(sharedTextMeasurer, resources.chartAxisLabelStyle, locale) {
        ChartAxisTextCache(
            textMeasurer = sharedTextMeasurer,
            axisLabelStyle = resources.chartAxisLabelStyle,
        )
    }

    val singlePaneListState = rememberLazyListState()
    val expandedLeadingScrollState = rememberScrollState()
    val expandedChartsListState = rememberLazyListState()

    val isHeaderScrolledState = remember(
        isExpandedTwoPane,
        singlePaneListState,
        expandedLeadingScrollState,
        expandedChartsListState,
    ) {
        computedStateOf {
            if (isExpandedTwoPane) {
                expandedLeadingScrollState.value > 8 ||
                    expandedChartsListState.firstVisibleItemIndex > 0 ||
                    expandedChartsListState.firstVisibleItemScrollOffset > 8
            } else {
                singlePaneListState.firstVisibleItemIndex > 0 ||
                    singlePaneListState.firstVisibleItemScrollOffset > 8
            }
        }
    }

    val snapshot = uiState.snapshot
    val currentOnConsumeFocusSection by rememberUpdatedState(onConsumeFocusSection)

    LaunchedEffect(focusSection, uiState.isLoading, snapshot != null, isExpandedTwoPane) {
        val activeSnapshot = snapshot ?: return@LaunchedEffect
        if (focusSection == null || uiState.isLoading) return@LaunchedEffect
        when (focusSection) {
            StatisticsFocusSection.WEIGHT -> {
                if (isExpandedTwoPane) {
                    expandedChartsListState.animateScrollToItem(1)
                } else {
                    val weightItemIndex = if (activeSnapshot.loggedDaysCount == 0) 5 else 4
                    singlePaneListState.animateScrollToItem(weightItemIndex)
                }
            }

            StatisticsFocusSection.OVERVIEW -> {
                if (isExpandedTwoPane) {
                    expandedLeadingScrollState.animateScrollTo(0)
                    expandedChartsListState.animateScrollToItem(0)
                } else {
                    singlePaneListState.animateScrollToItem(0)
                }
            }
        }
        currentOnConsumeFocusSection()
    }

    if (reselectEvents != null) {
        LaunchedEffect(reselectEvents, isExpandedTwoPane) {
            reselectEvents.collect { route ->
                if (route == Route.Statistics) {
                    if (isExpandedTwoPane) {
                        expandedLeadingScrollState.animateScrollTo(0)
                        expandedChartsListState.animateScrollToItem(0)
                    } else {
                        singlePaneListState.animateScrollToItem(0)
                    }
                }
            }
        }
    }

    val floatingBottomBarHeight = if (hasBottomNavigationBar) {
        val shellHeight = LocalBottomNavigationBarHeight.current
        if (shellHeight > 0.dp) shellHeight else FloatingNavigationPillOverlayHeight
    } else {
        0.dp
    }
    val navBarBottomPadding = WindowInsets.navigationBars
        .asPaddingValues()
        .calculateBottomPadding() + floatingBottomBarHeight
    val loadingDescription = stringResource(R.string.stats_loading)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(resources.surfaceColor),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            StatisticsTopBar(
                onOpenSettings = onOpenSettings,
                isScrolledProvider = { isHeaderScrolledState.value },
                horizontalMargin = horizontalMargin,
                resources = resources,
            )

            if (uiState.isLoading || snapshot == null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(bottom = navBarBottomPadding),
                    contentAlignment = Alignment.Center,
                ) {
                    ContainedLoadingIndicator(
                        modifier = Modifier.semantics {
                            contentDescription = loadingDescription
                        },
                    )
                }
            } else if (isExpandedTwoPane) {
                val leadingPaneWidth = if (isLargeWindow) 412.dp else 360.dp
                val trailingChartModifier = Modifier
                    .widthIn(max = 720.dp)
                    .fillMaxWidth()

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(horizontal = horizontalMargin),
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                ) {
                    Column(
                        modifier = Modifier
                            .width(leadingPaneWidth)
                            .fillMaxHeight()
                            .verticalScroll(expandedLeadingScrollState)
                            .padding(
                                top = 8.dp,
                                bottom = navBarBottomPadding + 24.dp,
                            ),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        TimeframeButtonGroup(
                            selectedTimeframe = uiState.timeframe,
                            onSelectTimeframe = onSelectTimeframe,
                            resources = resources,
                        )

                        DateRangeStepper(
                            startDateIso = snapshot.startDateIso,
                            endDateIso = snapshot.endDateIso,
                            canStepForward = snapshot.canStepForward,
                            windowOffset = snapshot.windowOffset,
                            onPreviousWindow = onPreviousWindow,
                            onNextWindow = onNextWindow,
                            onResetToCurrentWindow = onResetToCurrentWindow,
                            resources = resources,
                        )

                        StatisticsHeroCard(
                            snapshot = snapshot,
                            resources = resources,
                        )

                        if (snapshot.loggedDaysCount == 0) {
                            StatisticsEmptyBanner(
                                onOpenDiary = { onOpenDiaryDate(snapshot.endDateIso) },
                                resources = resources,
                            )
                        }

                        MealDistributionChart(
                            mealBreakdown = snapshot.mealBreakdown,
                            palette = resources.chartPalette,
                            breakfastShape = resources.sunnyShape,
                            lunchShape = resources.cloverShape,
                            dinnerShape = resources.archShape,
                            snacksShape = resources.cookie7Shape,
                            breakfastPainter = resources.breakfastPainter,
                            lunchPainter = resources.lunchPainter,
                            dinnerPainter = resources.dinnerPainter,
                            snacksPainter = resources.nutritionPainter,
                            titleStyle = resources.chartTitleStyle,
                            subtitleStyle = resources.chartSubtitleStyle,
                            bodyTextStyle = resources.chartBodyStyle,
                            mediumNumeralStyle = resources.chartNumeralMediumStyle,
                            smallVariantStyle = resources.chartAxisLabelStyle,
                        )

                        if (snapshot.topFoods.isNotEmpty()) {
                            MostLoggedFoodsCard(
                                topFoods = snapshot.topFoods,
                                resources = resources,
                            )
                        }
                    }

                    LazyColumn(
                        state = expandedChartsListState,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        contentPadding = PaddingValues(
                            top = 8.dp,
                            bottom = navBarBottomPadding + 24.dp,
                        ),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        item(
                            key = "calorie_bar_chart",
                            contentType = "calorie_bar_chart",
                        ) {
                            CalorieBarChart(
                                buckets = snapshot.calorieBuckets,
                                palette = resources.chartPalette,
                                onOpenDiaryDate = onOpenDiaryDate,
                                modifier = trailingChartModifier,
                                closePainter = resources.closePainter,
                                titleStyle = resources.chartTitleStyle,
                                subtitleStyle = resources.chartSubtitleStyle,
                                axisLabelStyle = resources.chartAxisLabelStyle,
                                legendTextStyle = resources.chartLegendTextStyle,
                                scrubTitleStyle = resources.chartScrubTitleStyle,
                                scrubSubtitleStyle = resources.chartScrubSubtitleStyle,
                                scrubNumeralStyle = resources.chartNumeralMediumStyle,
                                textCache = chartTextCache,
                            )
                        }

                        item(
                            key = "weight_trend_chart",
                            contentType = "weight_trend_chart",
                        ) {
                            WeightTrendChart(
                                weightTrend = snapshot.weightTrend,
                                palette = resources.chartPalette,
                                onLogWeight = { onOpenLogWeight(snapshot.endDateIso) },
                                modifier = trailingChartModifier,
                                monitorWeightPainter = resources.monitorWeightPainter,
                                trendingFlatPainter = resources.trendingFlatPainter,
                                trendingDownPainter = resources.trendingDownPainter,
                                trendingUpPainter = resources.trendingUpPainter,
                                closePainter = resources.closePainter,
                                titleStyle = resources.chartTitleStyle,
                                subtitleStyle = resources.chartSubtitleStyle,
                                axisLabelStyle = resources.chartAxisLabelStyle,
                                legendTextStyle = resources.chartLegendTextStyle,
                                tileLabelStyle = resources.weightTileLabelStyle,
                                tileValueStyle = resources.weightTileValueStyle,
                                scrubTitleStyle = resources.chartScrubTitleStyle,
                                textCache = chartTextCache,
                            )
                        }

                        item(
                            key = "macro_share_pill",
                            contentType = "macro_share_pill",
                        ) {
                            MacroSharePillBar(
                                macroDistribution = snapshot.macroDistribution,
                                palette = resources.chartPalette,
                                modifier = trailingChartModifier,
                                proteinShape = resources.cloverShape,
                                carbsShape = resources.sunnyShape,
                                fatShape = resources.cookie4Shape,
                                titleStyle = resources.chartTitleStyle,
                                subtitleStyle = resources.chartSubtitleStyle,
                                bodyTextStyle = resources.chartBodyStyle,
                                mediumNumeralStyle = resources.chartNumeralMediumStyle,
                                smallVariantStyle = resources.chartAxisLabelStyle,
                            )
                        }

                        item(
                            key = "macro_stacked_chart",
                            contentType = "macro_stacked_chart",
                        ) {
                            MacroStackedBarChart(
                                buckets = snapshot.calorieBuckets,
                                palette = resources.chartPalette,
                                modifier = trailingChartModifier,
                                closePainter = resources.closePainter,
                                titleStyle = resources.chartTitleStyle,
                                subtitleStyle = resources.chartSubtitleStyle,
                                axisLabelStyle = resources.chartAxisLabelStyle,
                                legendTextStyle = resources.chartLegendTextStyle,
                                scrubTitleStyle = resources.chartScrubTitleStyle,
                                scrubNumeralStyle = resources.chartNumeralSmallStyle,
                                textCache = chartTextCache,
                            )
                        }
                    }
                }
            } else {
                val singlePaneItemModifier = if (isWideSinglePane) {
                    Modifier
                        .widthIn(max = 560.dp)
                        .fillMaxWidth()
                } else {
                    Modifier.fillMaxWidth()
                }

                LazyColumn(
                    state = singlePaneListState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentPadding = PaddingValues(
                        start = horizontalMargin,
                        end = horizontalMargin,
                        top = 8.dp,
                        bottom = navBarBottomPadding + 24.dp,
                    ),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    item(
                        key = "timeframe_selector",
                        contentType = "timeframe_selector",
                    ) {
                        TimeframeButtonGroup(
                            selectedTimeframe = uiState.timeframe,
                            onSelectTimeframe = onSelectTimeframe,
                            resources = resources,
                            modifier = singlePaneItemModifier,
                        )
                    }

                    item(
                        key = "date_stepper",
                        contentType = "date_stepper",
                    ) {
                        DateRangeStepper(
                            startDateIso = snapshot.startDateIso,
                            endDateIso = snapshot.endDateIso,
                            canStepForward = snapshot.canStepForward,
                            windowOffset = snapshot.windowOffset,
                            onPreviousWindow = onPreviousWindow,
                            onNextWindow = onNextWindow,
                            onResetToCurrentWindow = onResetToCurrentWindow,
                            resources = resources,
                            modifier = singlePaneItemModifier,
                        )
                    }

                    item(
                        key = "hero_card",
                        contentType = "hero_card",
                    ) {
                        StatisticsHeroCard(
                            snapshot = snapshot,
                            resources = resources,
                            modifier = singlePaneItemModifier,
                        )
                    }

                    if (snapshot.loggedDaysCount == 0) {
                        item(
                            key = "empty_banner",
                            contentType = "empty_banner",
                        ) {
                            StatisticsEmptyBanner(
                                onOpenDiary = { onOpenDiaryDate(snapshot.endDateIso) },
                                resources = resources,
                                modifier = singlePaneItemModifier,
                            )
                        }
                    }

                    item(
                        key = "calorie_bar_chart",
                        contentType = "calorie_bar_chart",
                    ) {
                        CalorieBarChart(
                            buckets = snapshot.calorieBuckets,
                            palette = resources.chartPalette,
                            onOpenDiaryDate = onOpenDiaryDate,
                            modifier = singlePaneItemModifier,
                            closePainter = resources.closePainter,
                            titleStyle = resources.chartTitleStyle,
                            subtitleStyle = resources.chartSubtitleStyle,
                            axisLabelStyle = resources.chartAxisLabelStyle,
                            legendTextStyle = resources.chartLegendTextStyle,
                            scrubTitleStyle = resources.chartScrubTitleStyle,
                            scrubSubtitleStyle = resources.chartScrubSubtitleStyle,
                            scrubNumeralStyle = resources.chartNumeralMediumStyle,
                            textCache = chartTextCache,
                        )
                    }

                    item(
                        key = "weight_trend_chart",
                        contentType = "weight_trend_chart",
                    ) {
                        WeightTrendChart(
                            weightTrend = snapshot.weightTrend,
                            palette = resources.chartPalette,
                            onLogWeight = { onOpenLogWeight(snapshot.endDateIso) },
                            modifier = singlePaneItemModifier,
                            monitorWeightPainter = resources.monitorWeightPainter,
                            trendingFlatPainter = resources.trendingFlatPainter,
                            trendingDownPainter = resources.trendingDownPainter,
                            trendingUpPainter = resources.trendingUpPainter,
                            closePainter = resources.closePainter,
                            titleStyle = resources.chartTitleStyle,
                            subtitleStyle = resources.chartSubtitleStyle,
                            axisLabelStyle = resources.chartAxisLabelStyle,
                            legendTextStyle = resources.chartLegendTextStyle,
                            tileLabelStyle = resources.weightTileLabelStyle,
                            tileValueStyle = resources.weightTileValueStyle,
                            scrubTitleStyle = resources.chartScrubTitleStyle,
                            textCache = chartTextCache,
                        )
                    }

                    item(
                        key = "macro_share_pill",
                        contentType = "macro_share_pill",
                    ) {
                        MacroSharePillBar(
                            macroDistribution = snapshot.macroDistribution,
                            palette = resources.chartPalette,
                            modifier = singlePaneItemModifier,
                            proteinShape = resources.cloverShape,
                            carbsShape = resources.sunnyShape,
                            fatShape = resources.cookie4Shape,
                            titleStyle = resources.chartTitleStyle,
                            subtitleStyle = resources.chartSubtitleStyle,
                            bodyTextStyle = resources.chartBodyStyle,
                            mediumNumeralStyle = resources.chartNumeralMediumStyle,
                            smallVariantStyle = resources.chartAxisLabelStyle,
                        )
                    }

                    item(
                        key = "macro_stacked_chart",
                        contentType = "macro_stacked_chart",
                    ) {
                        MacroStackedBarChart(
                            buckets = snapshot.calorieBuckets,
                            palette = resources.chartPalette,
                            modifier = singlePaneItemModifier,
                            closePainter = resources.closePainter,
                            titleStyle = resources.chartTitleStyle,
                            subtitleStyle = resources.chartSubtitleStyle,
                            axisLabelStyle = resources.chartAxisLabelStyle,
                            legendTextStyle = resources.chartLegendTextStyle,
                            scrubTitleStyle = resources.chartScrubTitleStyle,
                            scrubNumeralStyle = resources.chartNumeralSmallStyle,
                            textCache = chartTextCache,
                        )
                    }

                    item(
                        key = "meal_distribution_chart",
                        contentType = "meal_distribution_chart",
                    ) {
                        MealDistributionChart(
                            mealBreakdown = snapshot.mealBreakdown,
                            palette = resources.chartPalette,
                            modifier = singlePaneItemModifier,
                            breakfastShape = resources.sunnyShape,
                            lunchShape = resources.cloverShape,
                            dinnerShape = resources.archShape,
                            snacksShape = resources.cookie7Shape,
                            breakfastPainter = resources.breakfastPainter,
                            lunchPainter = resources.lunchPainter,
                            dinnerPainter = resources.dinnerPainter,
                            snacksPainter = resources.nutritionPainter,
                            titleStyle = resources.chartTitleStyle,
                            subtitleStyle = resources.chartSubtitleStyle,
                            bodyTextStyle = resources.chartBodyStyle,
                            mediumNumeralStyle = resources.chartNumeralMediumStyle,
                            smallVariantStyle = resources.chartAxisLabelStyle,
                        )
                    }

                    if (snapshot.topFoods.isNotEmpty()) {
                        item(
                            key = "top_foods_card",
                            contentType = "top_foods_card",
                        ) {
                            MostLoggedFoodsCard(
                                topFoods = snapshot.topFoods,
                                resources = resources,
                                modifier = singlePaneItemModifier,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun samplePopulatedStatisticsUiState(): StatisticsUiState {
    val endDate = LocalDate.of(2026, 12, 29)
    val startDate = endDate.minusDays(6)
    val dailyKcals = doubleArrayOf(1980.0, 2110.0, 1840.0, 2290.0, 2040.0, 0.0, 2015.0)
    val statuses = arrayOf(
        CalorieAdherenceStatus.ON_TARGET,
        CalorieAdherenceStatus.ON_TARGET,
        CalorieAdherenceStatus.UNDER_TARGET,
        CalorieAdherenceStatus.OVER_TARGET,
        CalorieAdherenceStatus.ON_TARGET,
        CalorieAdherenceStatus.NO_DATA,
        CalorieAdherenceStatus.ON_TARGET,
    )
    val buckets = List(7) { idx ->
        val dayIso = startDate.plusDays(idx.toLong()).toString()
        val kcal = dailyKcals[idx]
        val logged = if (kcal > 0.0) 1 else 0
        CalorieBucketPoint(
            startDateIso = dayIso,
            endDateIso = dayIso,
            avgKcal = kcal,
            totalKcal = kcal,
            goalKcal = 2050,
            loggedDaysCount = logged,
            totalDaysCount = 1,
            avgProteinG = if (logged > 0) kcal * 0.28 / 4.0 else 0.0,
            avgCarbsG = if (logged > 0) kcal * 0.44 / 4.0 else 0.0,
            avgFatG = if (logged > 0) kcal * 0.28 / 9.0 else 0.0,
            status = statuses[idx],
        )
    }

    val actualWeights = arrayOf<Double?>(75.4, null, 75.1, null, 74.8, 74.6, 74.4)
    val rollingWeights = arrayOf<Double?>(75.6, 75.5, 75.3, 75.2, 75.1, 74.9, 74.8)
    val weightPoints = List(7) { idx ->
        WeightChartPoint(
            dateIso = startDate.plusDays(idx.toLong()).toString(),
            dayIndex = idx,
            actualWeightKg = actualWeights[idx],
            rollingAverage7dKg = rollingWeights[idx],
        )
    }

    return StatisticsUiState(
        isLoading = false,
        timeframe = StatisticsTimeframe.WEEK,
        windowOffset = 0,
        snapshot = StatisticsSnapshot(
            timeframe = StatisticsTimeframe.WEEK,
            startDateIso = startDate.toString(),
            endDateIso = endDate.toString(),
            windowOffset = 0,
            canStepForward = false,
            loggedDaysCount = 6,
            totalDaysInWindow = 7,
            avgDailyKcal = 2045.8,
            avgGoalKcal = 2050,
            avgDailyDeltaKcal = -4,
            onTargetDaysCount = 4,
            daysWithGoalAndLogsCount = 6,
            currentStreakDays = 4,
            longestStreakInWindowDays = 5,
            calorieBuckets = buckets,
            weightTrend = WeightTrendSummary(
                points = weightPoints,
                latestWeightKg = 74.4,
                latestWeightDateIso = endDate.toString(),
                periodStartWeightKg = 75.4,
                periodDeltaKg = -1.0,
                rollingAverageLatestKg = 74.8,
                minWeightKg = 74.4,
                maxWeightKg = 75.4,
                weighInCount = 5,
                observedWeeklyRateKg = -0.5,
                plannedWeeklyRateKg = -0.5,
                goalDirection = GoalDirection.LOSE,
            ),
            macroDistribution = MacroDistributionSummary(
                avgProteinG = 143.0,
                avgCarbsG = 225.0,
                avgFatG = 63.0,
                proteinTargetG = 150,
                carbsTargetG = 215,
                fatTargetG = 65,
                proteinKcalShare = 0.28f,
                carbsKcalShare = 0.44f,
                fatKcalShare = 0.28f,
                loggedDaysCount = 6,
            ),
            mealBreakdown = listOf(
                MealSlotBreakdownItem(MealSlot.BREAKFAST, 2820.0, 470.0, 0.23f, 6),
                MealSlotBreakdownItem(MealSlot.LUNCH, 4170.0, 695.0, 0.34f, 6),
                MealSlotBreakdownItem(MealSlot.DINNER, 3920.0, 653.0, 0.32f, 6),
                MealSlotBreakdownItem(MealSlot.SNACKS, 1365.0, 227.5, 0.11f, 5),
            ),
            topFoods = listOf(
                TopLoggedFoodItem("Greek yogurt & oats", 5, 1700.0, 340.0),
                TopLoggedFoodItem("Chicken grain bowl", 4, 2340.0, 585.0),
                TopLoggedFoodItem("Flat white", 4, 460.0, 115.0),
                TopLoggedFoodItem("Miso glazed salmon", 3, 1530.0, 510.0),
                TopLoggedFoodItem("Honeycrisp apple", 3, 285.0, 95.0),
            ),
        ),
    )
}

private fun sampleEmptyStatisticsUiState(): StatisticsUiState {
    val endDate = LocalDate.of(2026, 12, 29)
    val startDate = endDate.minusDays(6)
    val buckets = List(7) { idx ->
        val dayIso = startDate.plusDays(idx.toLong()).toString()
        CalorieBucketPoint(
            startDateIso = dayIso,
            endDateIso = dayIso,
            avgKcal = 0.0,
            totalKcal = 0.0,
            goalKcal = 2050,
            loggedDaysCount = 0,
            totalDaysCount = 1,
            avgProteinG = 0.0,
            avgCarbsG = 0.0,
            avgFatG = 0.0,
            status = CalorieAdherenceStatus.NO_DATA,
        )
    }
    val weightPoints = List(7) { idx ->
        WeightChartPoint(
            dateIso = startDate.plusDays(idx.toLong()).toString(),
            dayIndex = idx,
            actualWeightKg = null,
            rollingAverage7dKg = null,
        )
    }

    return StatisticsUiState(
        isLoading = false,
        timeframe = StatisticsTimeframe.WEEK,
        windowOffset = -1,
        snapshot = StatisticsSnapshot(
            timeframe = StatisticsTimeframe.WEEK,
            startDateIso = startDate.toString(),
            endDateIso = endDate.toString(),
            windowOffset = -1,
            canStepForward = true,
            loggedDaysCount = 0,
            totalDaysInWindow = 7,
            avgDailyKcal = 0.0,
            avgGoalKcal = 2050,
            avgDailyDeltaKcal = null,
            onTargetDaysCount = 0,
            daysWithGoalAndLogsCount = 0,
            currentStreakDays = 0,
            longestStreakInWindowDays = 0,
            calorieBuckets = buckets,
            weightTrend = WeightTrendSummary(
                points = weightPoints,
                latestWeightKg = null,
                latestWeightDateIso = null,
                periodStartWeightKg = null,
                periodDeltaKg = null,
                rollingAverageLatestKg = null,
                minWeightKg = null,
                maxWeightKg = null,
                weighInCount = 0,
                observedWeeklyRateKg = null,
                plannedWeeklyRateKg = null,
                goalDirection = GoalDirection.MAINTAIN,
            ),
            macroDistribution = MacroDistributionSummary(
                avgProteinG = 0.0,
                avgCarbsG = 0.0,
                avgFatG = 0.0,
                proteinTargetG = 150,
                carbsTargetG = 215,
                fatTargetG = 65,
                proteinKcalShare = 0f,
                carbsKcalShare = 0f,
                fatKcalShare = 0f,
                loggedDaysCount = 0,
            ),
            mealBreakdown = MealSlot.entries.map { slot ->
                MealSlotBreakdownItem(
                    mealSlot = slot,
                    totalKcal = 0.0,
                    avgKcalPerLoggedDay = 0.0,
                    shareFraction = 0f,
                    entryCount = 0,
                )
            },
            topFoods = emptyList(),
        ),
    )
}

@Composable
private fun StatisticsScreenPreviewHarness(
    uiState: StatisticsUiState,
    darkTheme: Boolean,
) {
    KcalioTheme(darkTheme = darkTheme, dynamicColor = false) {
        val breakpoints = rememberWindowBreakpoints()
        StatisticsScreen(
            uiState = uiState,
            onSelectTimeframe = {},
            onPreviousWindow = {},
            onNextWindow = {},
            onResetToCurrentWindow = {},
            onOpenDiaryDate = {},
            onOpenSettings = {},
            onOpenLogWeight = {},
            hasBottomNavigationBar = !breakpoints.useNavigationRail,
        )
    }
}

@FormFactorPreviews
@Composable
private fun StatisticsPopulatedPreview() {
    StatisticsScreenPreviewHarness(
        uiState = samplePopulatedStatisticsUiState(),
        darkTheme = androidx.compose.foundation.isSystemInDarkTheme(),
    )
}

@FormFactorPreviews
@Composable
private fun StatisticsEmptyPreview() {
    StatisticsScreenPreviewHarness(
        uiState = sampleEmptyStatisticsUiState(),
        darkTheme = androidx.compose.foundation.isSystemInDarkTheme(),
    )
}

@Preview(
    name = "Statistics Phone Light",
    device = Devices.PHONE,
    showBackground = true,
    uiMode = Configuration.UI_MODE_NIGHT_NO,
)
@Composable
private fun StatisticsPhoneLightPreview() {
    StatisticsScreenPreviewHarness(
        uiState = samplePopulatedStatisticsUiState(),
        darkTheme = false,
    )
}

@Preview(
    name = "Statistics Phone Dark",
    device = Devices.PHONE,
    showBackground = true,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun StatisticsPhoneDarkPreview() {
    StatisticsScreenPreviewHarness(
        uiState = samplePopulatedStatisticsUiState(),
        darkTheme = true,
    )
}

@Preview(
    name = "Statistics With Bottom Nav Light",
    widthDp = 412,
    heightDp = 915,
    showBackground = true,
)
@Composable
private fun StatisticsWithBottomNavLightPreview() {
    KcalioTheme(darkTheme = false, dynamicColor = false) {
        AppNavigationShell(
            isTopLevelRoute = true,
            currentTopLevelRoute = Route.Statistics,
            onSelectTopLevel = {},
        ) {
            StatisticsScreen(
                uiState = samplePopulatedStatisticsUiState(),
                onSelectTimeframe = {},
                onPreviousWindow = {},
                onNextWindow = {},
                onResetToCurrentWindow = {},
                onOpenDiaryDate = {},
                onOpenSettings = {},
                onOpenLogWeight = {},
                hasBottomNavigationBar = LocalHasBottomNavigationBar.current,
            )
        }
    }
}

@Preview(
    name = "Statistics With Bottom Nav Dark",
    widthDp = 412,
    heightDp = 915,
    showBackground = true,
)
@Composable
private fun StatisticsWithBottomNavDarkPreview() {
    KcalioTheme(darkTheme = true, dynamicColor = false) {
        AppNavigationShell(
            isTopLevelRoute = true,
            currentTopLevelRoute = Route.Statistics,
            onSelectTopLevel = {},
        ) {
            StatisticsScreen(
                uiState = samplePopulatedStatisticsUiState(),
                onSelectTimeframe = {},
                onPreviousWindow = {},
                onNextWindow = {},
                onResetToCurrentWindow = {},
                onOpenDiaryDate = {},
                onOpenSettings = {},
                onOpenLogWeight = {},
                hasBottomNavigationBar = LocalHasBottomNavigationBar.current,
            )
        }
    }
}
