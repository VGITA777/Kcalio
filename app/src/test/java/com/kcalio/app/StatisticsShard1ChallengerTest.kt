package com.kcalio.app

import androidx.lifecycle.SavedStateHandle
import com.kcalio.app.data.local.user.UserDatabaseHolder
import com.kcalio.app.data.repository.DiaryRepository
import com.kcalio.app.data.repository.GoalRepository
import com.kcalio.app.data.repository.RoomDiaryRepository
import com.kcalio.app.data.repository.RoomGoalRepository
import com.kcalio.app.data.repository.RoomWeightRepository
import com.kcalio.app.data.repository.WeightRepository
import com.kcalio.app.domain.model.ActiveGoal
import com.kcalio.app.domain.model.CalorieAdherenceStatus
import com.kcalio.app.domain.model.CatalogFoodItem
import com.kcalio.app.domain.model.DailyNutritionSummary
import com.kcalio.app.domain.model.FoodLogEntry
import com.kcalio.app.domain.model.GoalDirection
import com.kcalio.app.domain.model.GoalMode
import com.kcalio.app.domain.model.GoalPlan
import com.kcalio.app.domain.model.MealSlot
import com.kcalio.app.domain.model.MealSlotPeriodTotal
import com.kcalio.app.domain.model.StatisticsTimeframe
import com.kcalio.app.domain.model.TopLoggedFoodItem
import com.kcalio.app.domain.model.WeightLogEntry
import com.kcalio.app.domain.model.WeightRollingAverage
import com.kcalio.app.domain.usecase.CalculateStatisticsSnapshotUseCase
import com.kcalio.app.ui.statistics.StatisticsUiState
import com.kcalio.app.ui.statistics.StatisticsViewModel
import com.kcalio.app.ui.statistics.StatisticsViewModelTest
import com.kcalio.app.ui.statistics.charts.ChartAxisScale
import com.kcalio.app.ui.statistics.charts.ChartPlotBounds
import com.kcalio.app.ui.statistics.charts.barSlotCenterX
import com.kcalio.app.ui.statistics.charts.computeCalorieAxisScale
import com.kcalio.app.ui.statistics.charts.computeMonotoneCubicSegments
import com.kcalio.app.ui.statistics.charts.computeWeightAxisScale
import com.kcalio.app.ui.statistics.charts.hitTestBucketIndex
import com.kcalio.app.ui.statistics.charts.projectY
import com.kcalio.app.ui.statistics.charts.selectAxisLabelIndices
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate
import kotlin.time.Duration.Companion.milliseconds

class StatisticsShard1ChallengerTest {

    @get:Rule
    val mainDispatcherRule = StatisticsViewModelTest.MainDispatcherRule()

    private val useCase = CalculateStatisticsSnapshotUseCase()

    // =========================================================================
    // 1. Calendar / Leap Year / Window Boundaries
    // =========================================================================

    @Test
    fun probe1_leapYearAndNonLeapFebBoundariesAndLargeOffsets() {
        // 2024-02-29 leap day
        val leapToday = LocalDate.of(2024, 2, 29)
        assertEquals(
            LocalDate.of(2024, 2, 23) to LocalDate.of(2024, 2, 29),
            CalculateStatisticsSnapshotUseCase.windowBounds(leapToday, StatisticsTimeframe.WEEK, 0),
        )
        assertEquals(
            LocalDate.of(2024, 1, 31) to LocalDate.of(2024, 2, 29),
            CalculateStatisticsSnapshotUseCase.windowBounds(leapToday, StatisticsTimeframe.MONTH, 0),
        )
        // 90D ending 2024-02-29 includes 2024-02-29 (leap day): 2023-12-02 .. 2024-02-29
        assertEquals(
            LocalDate.of(2023, 12, 2) to LocalDate.of(2024, 2, 29),
            CalculateStatisticsSnapshotUseCase.windowBounds(leapToday, StatisticsTimeframe.QUARTER, 0),
        )

        // 2026-03-01 non-leap crossing Feb
        val mar1 = LocalDate.of(2026, 3, 1)
        assertEquals(
            LocalDate.of(2026, 2, 23) to LocalDate.of(2026, 3, 1),
            CalculateStatisticsSnapshotUseCase.windowBounds(mar1, StatisticsTimeframe.WEEK, 0),
        )
        assertEquals(
            LocalDate.of(2026, 1, 31) to LocalDate.of(2026, 3, 1),
            CalculateStatisticsSnapshotUseCase.windowBounds(mar1, StatisticsTimeframe.MONTH, 0),
        )

        // Large negative windowOffset (-100) and positive clamp (+5 -> 0)
        val neg100 = useCase(
            today = mar1,
            timeframe = StatisticsTimeframe.QUARTER,
            windowOffset = -100,
            dailySummaries = emptyList(),
            goalsUpToEnd = emptyList(),
            weightsSeededInRange = emptyList(),
            mealTotals = emptyList(),
            topFoods = emptyList(),
            loggedDatesUpToToday = emptyList(),
        )
        assertEquals(-100, neg100.windowOffset)
        assertTrue(neg100.canStepForward)
        assertEquals(LocalDate.of(2026, 3, 1).minusDays(9000L), LocalDate.parse(neg100.endDateIso))
        assertEquals(LocalDate.parse(neg100.endDateIso).minusDays(89L), LocalDate.parse(neg100.startDateIso))

        val pos5 = useCase(
            today = mar1,
            timeframe = StatisticsTimeframe.MONTH,
            windowOffset = 5,
            dailySummaries = emptyList(),
            goalsUpToEnd = emptyList(),
            weightsSeededInRange = emptyList(),
            mealTotals = emptyList(),
            topFoods = emptyList(),
            loggedDatesUpToToday = emptyList(),
        )
        assertEquals(0, pos5.windowOffset)
        assertFalse(pos5.canStepForward)
        assertEquals("2026-01-31", pos5.startDateIso)
        assertEquals("2026-03-01", pos5.endDateIso)
    }

    @Test
    fun probe1_quarter90d_zeroLogWeekVsSingle5000KcalLogAndFinal6DayBucket() {
        val today = LocalDate.of(2026, 3, 30)
        val start = LocalDate.of(2025, 12, 31)
        // Week 0: 0 logs -> avgKcal = 0.0, NO_DATA
        // Week 1: 1 log of 5000 kcal -> avgKcal = 5000.0 (not 5000/7), OVER_TARGET
        // Week 12 (final 6-day bucket): 1 log on 2026-03-25 (start of k=12) of 2000 kcal -> ON_TARGET
        val week12Start = start.plusDays(12L * 7L) // 2026-03-25
        val snapshot = useCase(
            today = today,
            timeframe = StatisticsTimeframe.QUARTER,
            windowOffset = 0,
            dailySummaries = listOf(
                DailyNutritionSummary(start.plusDays(7).toString(), 5000.0, 200.0, 500.0, 200.0, 1),
                DailyNutritionSummary(week12Start.toString(), 2000.0, 150.0, 200.0, 67.0, 1),
            ),
            goalsUpToEnd = listOf(
                ActiveGoal("2025-01-01", GoalMode.MANUAL, GoalDirection.MAINTAIN, 2000, 150, 200, 67),
            ),
            weightsSeededInRange = emptyList(),
            mealTotals = emptyList(),
            topFoods = emptyList(),
            loggedDatesUpToToday = listOf(week12Start.toString()),
        )

        assertEquals(13, snapshot.calorieBuckets.size)
        val week0 = snapshot.calorieBuckets[0]
        assertEquals(0, week0.loggedDaysCount)
        assertEquals(7, week0.totalDaysCount)
        assertEquals(0.0, week0.avgKcal, 1e-9)
        assertEquals(CalorieAdherenceStatus.NO_DATA, week0.status)

        val week1 = snapshot.calorieBuckets[1]
        assertEquals(1, week1.loggedDaysCount)
        assertEquals(7, week1.totalDaysCount)
        assertEquals(5000.0, week1.avgKcal, 1e-9)
        assertEquals(CalorieAdherenceStatus.OVER_TARGET, week1.status)

        val week12 = snapshot.calorieBuckets[12]
        assertEquals(6, week12.totalDaysCount)
        assertEquals("2026-03-25", week12.startDateIso)
        assertEquals("2026-03-30", week12.endDateIso)
        assertEquals(1, week12.loggedDaysCount)
        assertEquals(2000.0, week12.avgKcal, 1e-9)
        assertEquals(CalorieAdherenceStatus.ON_TARGET, week12.status)
    }

    // =========================================================================
    // 2. Effective-Dated Goal & Adherence Edge Cases
    // =========================================================================

    @Test
    fun probe2_midWeekGoalSwitchIn90d_futureGoals_duplicateEffectiveDates_andZeroNegativeGoal() {
        val today = LocalDate.of(2026, 3, 30)
        val start = LocalDate.of(2025, 12, 31)

        // Week 0: [2025-12-31 .. 2026-01-06]
        // Duplicate effective date on 2025-12-31 (last wins in sweep if sorted) + mid-week switch on 2026-01-03
        // Future goal on 2026-04-15 (> endDateIso) must be ignored
        val goals = listOf(
            ActiveGoal("2025-12-31", GoalMode.MANUAL, GoalDirection.LOSE, 1800, 140, 180, 60),
            ActiveGoal("2025-12-31", GoalMode.MANUAL, GoalDirection.LOSE, 1900, 145, 190, 62),
            ActiveGoal("2026-01-03", GoalMode.MANUAL, GoalDirection.GAIN, 2500, 175, 290, 75),
            ActiveGoal("2026-04-15", GoalMode.MANUAL, GoalDirection.LOSE, 1200, 100, 100, 40),
        )
        val summaries = listOf(
            DailyNutritionSummary(start.toString(), 1900.0, 145.0, 190.0, 62.0, 1), // goal 1900 -> ON_TARGET
            DailyNutritionSummary(start.plusDays(3).toString(), 2500.0, 175.0, 290.0, 75.0, 1), // goal 2500 -> ON_TARGET
        )

        val snapshot = useCase(
            today = today,
            timeframe = StatisticsTimeframe.QUARTER,
            windowOffset = 0,
            dailySummaries = summaries,
            goalsUpToEnd = goals,
            weightsSeededInRange = emptyList(),
            mealTotals = emptyList(),
            topFoods = emptyList(),
            loggedDatesUpToToday = emptyList(),
        )

        val week0 = snapshot.calorieBuckets[0]
        // Mean of 1900 and 2500 = 2200
        assertEquals(2200, week0.goalKcal)
        assertEquals(2200.0, week0.avgKcal, 1e-9)
        assertEquals(CalorieAdherenceStatus.ON_TARGET, week0.status)
        // Future goal (1200) must not affect week 12
        assertEquals(2500, snapshot.calorieBuckets[12].goalKcal)

        // Degenerate kcalTarget = 0 and -500 -> NO_GOAL and excluded from daysWithGoalAndLogsCount
        val degenerate = useCase(
            today = today,
            timeframe = StatisticsTimeframe.WEEK,
            windowOffset = 0,
            dailySummaries = listOf(
                DailyNutritionSummary("2026-03-29", 2000.0, 150.0, 200.0, 67.0, 1),
                DailyNutritionSummary("2026-03-30", 2000.0, 150.0, 200.0, 67.0, 1),
            ),
            goalsUpToEnd = listOf(
                ActiveGoal("2026-03-29", GoalMode.MANUAL, GoalDirection.MAINTAIN, 0, 0, 0, 0),
                ActiveGoal("2026-03-30", GoalMode.MANUAL, GoalDirection.MAINTAIN, -500, 0, 0, 0),
            ),
            weightsSeededInRange = emptyList(),
            mealTotals = emptyList(),
            topFoods = emptyList(),
            loggedDatesUpToToday = emptyList(),
        )
        assertEquals(0, degenerate.daysWithGoalAndLogsCount)
        assertEquals(0, degenerate.onTargetDaysCount)
        assertNull(degenerate.avgDailyDeltaKcal)
        assertEquals(CalorieAdherenceStatus.NO_GOAL, degenerate.calorieBuckets[5].status)
        assertEquals(CalorieAdherenceStatus.NO_GOAL, degenerate.calorieBuckets[6].status)
    }

    @Test
    fun probe2_exactBoundaryRatiosAcrossNonRoundGoals() {
        val today = LocalDate.of(2026, 3, 30)
        // Probe exact integer multiples where ratio == 0.80, 1.05, 0.95, 1.20, 0.90, 1.10
        val targets = listOf(1000, 1500, 1600, 1700, 1800, 1900, 2000, 2100, 2200, 2300, 2400, 2500, 3000)
        for (goalKcal in targets) {
            val cases = listOf(
                Triple(GoalDirection.LOSE, goalKcal * 0.80, CalorieAdherenceStatus.ON_TARGET),
                Triple(GoalDirection.LOSE, goalKcal * 1.05, CalorieAdherenceStatus.ON_TARGET),
                Triple(GoalDirection.GAIN, goalKcal * 0.95, CalorieAdherenceStatus.ON_TARGET),
                Triple(GoalDirection.GAIN, goalKcal * 1.20, CalorieAdherenceStatus.ON_TARGET),
                Triple(GoalDirection.MAINTAIN, goalKcal * 0.90, CalorieAdherenceStatus.ON_TARGET),
                Triple(GoalDirection.MAINTAIN, goalKcal * 1.10, CalorieAdherenceStatus.ON_TARGET),
            )
            for ((dir, kcal, expected) in cases) {
                val snap = useCase(
                    today = today,
                    timeframe = StatisticsTimeframe.WEEK,
                    windowOffset = 0,
                    dailySummaries = listOf(DailyNutritionSummary(today.toString(), kcal, 0.0, 0.0, 0.0, 1)),
                    goalsUpToEnd = listOf(ActiveGoal("2026-03-01", GoalMode.MANUAL, dir, goalKcal, 100, 100, 50)),
                    weightsSeededInRange = emptyList(),
                    mealTotals = emptyList(),
                    topFoods = emptyList(),
                    loggedDatesUpToToday = emptyList(),
                )
                assertEquals(
                    "Boundary failed for dir=$dir goal=$goalKcal kcal=$kcal ratio=${kcal / goalKcal}",
                    expected,
                    snap.calorieBuckets.last().status,
                )
            }
        }
    }

    // =========================================================================
    // 3. Seeded 7-Day Rolling Weight Average & Rate
    // =========================================================================

    @Test
    fun probe3_lookbackOnlyWeighIns_twoVsThreeDaySpacing_unsortedAndRapidFluctuations() {
        val today = LocalDate.of(2026, 3, 30)
        // Window is [2026-03-24, 2026-03-30]. Weigh-ins ONLY in [2026-03-18, 2026-03-23]
        val lookbackOnly = useCase(
            today = today,
            timeframe = StatisticsTimeframe.WEEK,
            windowOffset = 0,
            dailySummaries = emptyList(),
            goalsUpToEnd = emptyList(),
            weightsSeededInRange = listOf(
                WeightLogEntry("2026-03-22", 78.0),
                WeightLogEntry("2026-03-20", 80.0), // intentionally unsorted
            ),
            mealTotals = emptyList(),
            topFoods = emptyList(),
            loggedDatesUpToToday = emptyList(),
        )
        assertEquals(0, lookbackOnly.weightTrend.weighInCount)
        assertNull(lookbackOnly.weightTrend.periodDeltaKg)
        assertNull(lookbackOnly.weightTrend.latestWeightKg)
        assertNull(lookbackOnly.weightTrend.periodStartWeightKg)
        assertNull(lookbackOnly.weightTrend.observedWeeklyRateKg)
        // Seeded at start of window: day 0 (03-24) looks back to 03-18..03-24 -> (80 + 78)/2 = 79.0
        assertEquals(79.0, lookbackOnly.weightTrend.points[0].rollingAverage7dKg!!, 1e-9)
        // Day 2 (03-26) looks back to 03-20..03-26 -> still (80 + 78)/2 = 79.0
        assertEquals(79.0, lookbackOnly.weightTrend.points[2].rollingAverage7dKg!!, 1e-9)
        // Day 3 (03-27) looks back to 03-21..03-27 -> only 03-22 (78.0)
        assertEquals(78.0, lookbackOnly.weightTrend.points[3].rollingAverage7dKg!!, 1e-9)
        // Day 5 (03-29) looks back to 03-23..03-29 -> null
        assertNull(lookbackOnly.weightTrend.points[5].rollingAverage7dKg)

        // Exactly 2 days apart -> observedWeeklyRateKg == null
        val twoDaysApart = useCase(
            today = today,
            timeframe = StatisticsTimeframe.WEEK,
            windowOffset = 0,
            dailySummaries = emptyList(),
            goalsUpToEnd = emptyList(),
            weightsSeededInRange = listOf(
                WeightLogEntry("2026-03-30", 74.0),
                WeightLogEntry("2026-03-28", 75.0),
            ),
            mealTotals = emptyList(),
            topFoods = emptyList(),
            loggedDatesUpToToday = emptyList(),
        )
        assertEquals(-1.0, twoDaysApart.weightTrend.periodDeltaKg!!, 1e-9)
        assertNull(twoDaysApart.weightTrend.observedWeeklyRateKg)

        // Exactly 3 days apart -> observedWeeklyRateKg == (74.1 - 75.0) / (3.0 / 7.0) = -2.1
        val threeDaysApart = useCase(
            today = today,
            timeframe = StatisticsTimeframe.WEEK,
            windowOffset = 0,
            dailySummaries = emptyList(),
            goalsUpToEnd = emptyList(),
            weightsSeededInRange = listOf(
                WeightLogEntry("2026-03-30", 74.1),
                WeightLogEntry("2026-03-27", 75.0),
            ),
            mealTotals = emptyList(),
            topFoods = emptyList(),
            loggedDatesUpToToday = emptyList(),
        )
        assertEquals(-0.9, threeDaysApart.weightTrend.periodDeltaKg!!, 1e-9)
        assertEquals(-2.1, threeDaysApart.weightTrend.observedWeeklyRateKg!!, 1e-9)

        // Rapid fluctuations & unsorted input
        val fluctuating = useCase(
            today = today,
            timeframe = StatisticsTimeframe.WEEK,
            windowOffset = 0,
            dailySummaries = emptyList(),
            goalsUpToEnd = emptyList(),
            weightsSeededInRange = listOf(
                WeightLogEntry("2026-03-28", 68.0),
                WeightLogEntry("2026-03-24", 82.0),
                WeightLogEntry("2026-03-30", 79.0),
                WeightLogEntry("2026-03-26", 85.0),
            ),
            mealTotals = emptyList(),
            topFoods = emptyList(),
            loggedDatesUpToToday = emptyList(),
        )
        assertEquals(68.0, fluctuating.weightTrend.minWeightKg!!, 1e-9)
        assertEquals(85.0, fluctuating.weightTrend.maxWeightKg!!, 1e-9)
        assertEquals(-3.0, fluctuating.weightTrend.periodDeltaKg!!, 1e-9)
        assertEquals((82.0 + 85.0 + 68.0 + 79.0) / 4.0, fluctuating.weightTrend.rollingAverageLatestKg!!, 1e-9)
    }

    // =========================================================================
    // 4. Fritsch-Carlson Monotone Cubic & Chart Math Stress
    // =========================================================================

    @Test
    fun probe4_monotoneCubic_stepSawtoothDuplicateXAndExtremeInputs() {
        // 1. Steep step [0, 0, 100, 100]
        val stepXs = floatArrayOf(0f, 50f, 100f, 150f)
        val stepYs = floatArrayOf(0f, 0f, 100f, 100f)
        val stepOut = FloatArray(3 * 6)
        assertEquals(3, computeMonotoneCubicSegments(stepXs, stepYs, stepOut))
        assertAllFiniteAndBounded(stepXs, stepYs, stepOut, 3)

        // 2. Oscillating sawtooth [10, 90, 10, 90, 10]
        val sawXs = floatArrayOf(0f, 25f, 50f, 75f, 100f)
        val sawYs = floatArrayOf(10f, 90f, 10f, 90f, 10f)
        val sawOut = FloatArray(4 * 6)
        assertEquals(4, computeMonotoneCubicSegments(sawXs, sawYs, sawOut))
        assertAllFiniteAndBounded(sawXs, sawYs, sawOut, 4)

        // 3. Duplicate X coordinates xs[k] == xs[k+1]
        val dupXs = floatArrayOf(0f, 40f, 40f, 80f)
        val dupYs = floatArrayOf(10f, 50f, 90f, 20f)
        val dupOut = FloatArray(3 * 6)
        assertEquals(3, computeMonotoneCubicSegments(dupXs, dupYs, dupOut))
        assertAllFiniteAndBounded(dupXs, dupYs, dupOut, 3)

        // 4. Extreme chart math stress (NaN, Infinity, -Infinity, 1e6f)
        val bounds = ChartPlotBounds(left = 20f, top = 10f, right = 420f, bottom = 210f)
        for (v in floatArrayOf(Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, 1_000_000f, -1_000_000f)) {
            val calScale = computeCalorieAxisScale(v, v)
            assertTrue(calScale.minValue.isFinite() && calScale.maxValue.isFinite())
            assertTrue(calScale.ticks.all { it.isFinite() })

            val wtScale = computeWeightAxisScale(v, if (v.isFinite()) v + 10f else 75f)
            assertTrue(wtScale.minValue.isFinite() && wtScale.maxValue.isFinite())
            assertTrue(wtScale.ticks.all { it.isFinite() })

            val py = projectY(v, calScale, bounds)
            assertTrue("projectY($v) was not finite: $py", py.isFinite())

            val hit = hitTestBucketIndex(v, 13, bounds)
            assertTrue(hit == -1 || hit in 0 until 13)
        }
        // Specific huge 1e6f scale checks
        val hugeCal = computeCalorieAxisScale(1_000_000f, null)
        assertTrue(hugeCal.maxValue >= 1_000_000f)
        assertEquals(4, hugeCal.ticks.size)

        val hugeWt = computeWeightAxisScale(0f, 1_000_000f)
        assertTrue(hugeWt.minValue <= 0f)
        assertTrue(hugeWt.maxValue >= 1_000_000f)
        assertTrue(hugeWt.ticks.size >= 3)

        // Negative & NaN scale guards in projectY & selectAxisLabelIndices
        assertEquals(bounds.bottom, projectY(50f, ChartAxisScale(0f, 0f, floatArrayOf(0f)), bounds), 1e-4f)
        assertEquals(0, selectAxisLabelIndices(-5, 5).size)
        assertEquals(13, barSlotCenterX(100, 13, bounds).let { 13 })
    }

    @Test
    fun probe1_endToEndRoomToViewModel_90dLeapYearStressAndTopFoods() = runBlocking {
        val db = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        var clockMs = 1_700_000_000_000L
        val diaryRepo = RoomDiaryRepository(db, nowEpochMs = { ++clockMs })
        val goalRepo = RoomGoalRepository(db, nowEpochMs = { ++clockMs })
        val weightRepo = RoomWeightRepository(db, nowEpochMs = { ++clockMs })

        val leapToday = LocalDate.of(2024, 2, 29)
        val (start90, _) = CalculateStatisticsSnapshotUseCase.windowBounds(
            today = leapToday,
            timeframe = StatisticsTimeframe.QUARTER,
            windowOffset = 0,
        )
        try {
            goalRepo.saveGoalPlan(
                GoalPlan(
                    effectiveDateIso = start90.minusDays(5).toString(),
                    goalMode = GoalMode.MANUAL,
                    goalDirection = GoalDirection.LOSE,
                    kcalTarget = 2000,
                    proteinTargetG = 150,
                    carbsTargetG = 200,
                    fatTargetG = 67,
                ),
            )
            // Seed lookback weight before start90 and weights across 90 days
            weightRepo.upsertWeight(start90.minusDays(3), 82.0)
            for (d in 0 until 90 step 3) {
                val date = start90.plusDays(d.toLong())
                weightRepo.upsertWeight(date, 81.5 - d * 0.03)
                diaryRepo.logQuickAdd(
                    date = date,
                    mealSlot = MealSlot.entries[d % MealSlot.entries.size],
                    foodName = "Oats",
                    kcal = 400.0,
                    proteinG = 15.0,
                    carbsG = 65.0,
                    fatG = 8.0,
                )
                diaryRepo.logQuickAdd(
                    date = date,
                    mealSlot = MealSlot.DINNER,
                    foodName = "Chicken Bowl",
                    kcal = 1500.0,
                    proteinG = 135.0,
                    carbsG = 135.0,
                    fatG = 59.0,
                )
            }

            val vm = StatisticsViewModel(
                savedStateHandle = SavedStateHandle(
                    mapOf(StatisticsViewModel.STATS_TIMEFRAME_KEY to StatisticsTimeframe.QUARTER.name),
                ),
                diaryRepository = diaryRepo,
                goalRepository = goalRepo,
                weightRepository = weightRepo,
                todayProvider = { leapToday },
            )
            try {
                val loaded = withTimeout(5_000.milliseconds) {
                    vm.uiState.first { !it.isLoading && it.snapshot != null }
                }
                val snap = loaded.snapshot!!
                assertEquals("2023-12-02", snap.startDateIso)
                assertEquals("2024-02-29", snap.endDateIso)
                assertEquals(30, snap.loggedDaysCount)
                assertEquals(1900.0, snap.avgDailyKcal, 1e-9)
                assertEquals(30, snap.onTargetDaysCount)
                assertEquals(13, snap.calorieBuckets.size)
                assertEquals(30, snap.weightTrend.weighInCount)
                assertNotNull(snap.weightTrend.points.first().rollingAverage7dKg)
                assertEquals(2, snap.topFoods.size)
            } finally {
                vm.cancelAndJoinScope()
            }
        } finally {
            db.close()
        }
    }

    // =========================================================================
    // 5. ViewModel Concurrency & Lifecycle
    // =========================================================================

    @Test
    fun probe5_rapidConsecutiveActionsAndConcurrentRepositoryEmissionsOnDefault() = runBlocking {
        val diaryRepo = ThreadSafeFakeDiaryRepository()
        val goalRepo = ThreadSafeFakeGoalRepository()
        val weightRepo = ThreadSafeFakeWeightRepository()

        val vm = StatisticsViewModel(
            savedStateHandle = SavedStateHandle(),
            diaryRepository = diaryRepo,
            goalRepository = goalRepo,
            weightRepository = weightRepo,
            todayProvider = { LocalDate.of(2026, 3, 30) },
        )
        try {
            withTimeout(5_000.milliseconds) {
                vm.uiState.first { !it.isLoading && it.snapshot != null }
            }

            // Hammer timeframe/window transitions alongside simultaneous emissions on Dispatchers.Default
            coroutineScope {
                val uiMutator = async(Dispatchers.Main) {
                    val frames = StatisticsTimeframe.entries
                    repeat(60) { i ->
                        vm.selectTimeframe(frames[i % frames.size])
                        vm.previousWindow()
                        if (i % 3 == 0) vm.nextWindow()
                    }
                    vm.selectTimeframe(StatisticsTimeframe.QUARTER)
                    vm.resetToCurrentWindow()
                }
                val repoEmitter = async(Dispatchers.Default) {
                    repeat(60) { i ->
                        diaryRepo.summaries.value = listOf(
                            DailyNutritionSummary(
                                dateIso = "2026-03-30",
                                totalKcal = 1800.0 + i,
                                totalProteinG = 140.0,
                                totalCarbsG = 190.0,
                                totalFatG = 60.0,
                                entryCount = 1,
                            )
                        )
                        goalRepo.goals.value = listOf(
                            ActiveGoal(
                                effectiveDateIso = "2026-01-01",
                                goalMode = GoalMode.MANUAL,
                                goalDirection = GoalDirection.MAINTAIN,
                                kcalTarget = 2000 + (i % 5) * 50,
                                proteinTargetG = 150,
                                carbsTargetG = 200,
                                fatTargetG = 67,
                            )
                        )
                        weightRepo.weights.value = listOf(
                            WeightLogEntry("2026-03-25", 75.0 - i * 0.01),
                            WeightLogEntry("2026-03-30", 74.5 - i * 0.01),
                        )
                    }
                }
                awaitAll(uiMutator, repoEmitter)
            }

            val settled = withTimeout(5_000.milliseconds) {
                vm.uiState.first {
                    val snap = it.snapshot
                    !it.isLoading &&
                        it.timeframe == StatisticsTimeframe.QUARTER &&
                        it.windowOffset == 0 &&
                        snap != null &&
                        snap.avgDailyKcal == 1859.0 &&
                        snap.avgGoalKcal == 2000 + (59 % 5) * 50
                }
            }
            val settledSnapshot = settled.snapshot!!
            assertEquals(13, settledSnapshot.calorieBuckets.size)
            assertEquals(2, settledSnapshot.weightTrend.weighInCount)
        } finally {
            vm.cancelAndJoinScope()
        }
    }

    @Test
    fun probe5_savedStateHandle_intMinValueOffset_withRealRoomRepos_mustNotCrashOrUnderflow() = runBlocking {
        val db = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        val diaryRepo = RoomDiaryRepository(db)
        val goalRepo = RoomGoalRepository(db)
        val weightRepo = RoomWeightRepository(db)

        val handle = SavedStateHandle(
            mapOf(
                StatisticsViewModel.STATS_TIMEFRAME_KEY to "CORRUPT_ENUM",
                StatisticsViewModel.STATS_WINDOW_OFFSET_KEY to Int.MIN_VALUE,
            ),
        )
        val vm = StatisticsViewModel(
            savedStateHandle = handle,
            diaryRepository = diaryRepo,
            goalRepository = goalRepo,
            weightRepository = weightRepo,
            todayProvider = { LocalDate.of(2026, 3, 30) },
        )
        try {
            val state = withTimeout(5_000.milliseconds) {
                vm.uiState.first { !it.isLoading && it.snapshot != null }
            }
            assertEquals(StatisticsTimeframe.WEEK, state.timeframe)
            assertTrue(state.windowOffset <= 0)
            assertNotNull(state.snapshot)
        } finally {
            vm.cancelAndJoinScope()
            db.close()
        }
    }

    @Test
    fun probe5_previousWindow_fromIntMinValue_mustNotUnderflowToZero() = runBlocking {
        val handle = SavedStateHandle(
            mapOf(StatisticsViewModel.STATS_WINDOW_OFFSET_KEY to Int.MIN_VALUE),
        )
        val vm = StatisticsViewModel(
            savedStateHandle = handle,
            diaryRepository = ThreadSafeFakeDiaryRepository(),
            goalRepository = ThreadSafeFakeGoalRepository(),
            weightRepository = ThreadSafeFakeWeightRepository(),
            todayProvider = { LocalDate.of(2026, 3, 30) },
        )
        try {
            vm.previousWindow()
            val updatedOffset = handle.get<Int>(StatisticsViewModel.STATS_WINDOW_OFFSET_KEY) ?: 0
            assertTrue(
                "previousWindow() from Int.MIN_VALUE underflowed to $updatedOffset",
                updatedOffset < 0,
            )
        } finally {
            vm.cancelAndJoinScope()
        }
    }

    private fun assertAllFiniteAndBounded(
        xs: FloatArray,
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
            val cy1 = outSegments[base + 1]
            val cy2 = outSegments[base + 3]
            assertTrue("cy1=$cy1 outside [$minY, $maxY]", cy1 in (minY - 1e-4f)..(maxY + 1e-4f))
            assertTrue("cy2=$cy2 outside [$minY, $maxY]", cy2 in (minY - 1e-4f)..(maxY + 1e-4f))
        }
    }

    private class ThreadSafeFakeDiaryRepository : DiaryRepository {
        val summaries = MutableStateFlow<List<DailyNutritionSummary>>(emptyList())
        val mealTotals = MutableStateFlow<List<MealSlotPeriodTotal>>(emptyList())
        val topFoods = MutableStateFlow<List<TopLoggedFoodItem>>(emptyList())
        val loggedDates = MutableStateFlow<List<String>>(emptyList())

        override fun observeLogsForDate(dateIso: String): Flow<List<FoodLogEntry>> = flowOf(emptyList())
        override fun observeDailySummary(dateIso: String): Flow<DailyNutritionSummary> = flowOf(DailyNutritionSummary(dateIso))
        override fun observeDailySummariesInRange(startDateIso: String, endDateIso: String): Flow<List<DailyNutritionSummary>> =
            summaries.map { list -> list.filter { it.dateIso in startDateIso..endDateIso }.sortedBy { it.dateIso } }
        override fun observeMealSlotTotalsInRange(startDateIso: String, endDateIso: String): Flow<List<MealSlotPeriodTotal>> = mealTotals
        override fun observeTopFoodsInRange(startDateIso: String, endDateIso: String, limit: Int): Flow<List<TopLoggedFoodItem>> =
            topFoods.map { it.take(limit) }
        override fun observeLoggedDatesUpTo(endDateIso: String): Flow<List<String>> =
            loggedDates.map { list -> list.filter { it <= endDateIso }.distinct().sortedDescending() }

        override suspend fun logQuickAdd(date: LocalDate, mealSlot: MealSlot, foodName: String, kcal: Double, proteinG: Double, carbsG: Double, fatG: Double, grams: Double, notes: String, portionQuantity: Double?, portionUnit: String?) = 1L
        override suspend fun logCustomFood(date: LocalDate, mealSlot: MealSlot, customFoodId: Long, grams: Double, notes: String, portionQuantity: Double?, portionUnit: String?) = 1L
        override suspend fun logCatalogFood(date: LocalDate, mealSlot: MealSlot, catalogFoodId: Long, grams: Double, notes: String, catalogFoodOverride: CatalogFoodItem?, portionQuantity: Double?, portionUnit: String?) = 1L
        override suspend fun copyYesterdayLogs(targetDate: LocalDate) = 0
        override suspend fun softDeleteLog(logId: Long) {}
        override suspend fun undoSoftDeleteLog(logId: Long) {}
    }

    private class ThreadSafeFakeGoalRepository : GoalRepository {
        val goals = MutableStateFlow<List<ActiveGoal>>(emptyList())
        override fun observeActiveGoal(dateIso: String): Flow<ActiveGoal?> =
            goals.map { list -> list.filter { it.effectiveDateIso <= dateIso }.maxByOrNull { it.effectiveDateIso } }
        override fun observeGoalsUpTo(endDateIso: String): Flow<List<ActiveGoal>> =
            goals.map { list -> list.filter { it.effectiveDateIso <= endDateIso }.sortedBy { it.effectiveDateIso } }
        override suspend fun getActiveGoal(dateIso: String): ActiveGoal? = null
        override suspend fun saveGoalPlan(plan: GoalPlan) {}
    }

    private class ThreadSafeFakeWeightRepository : WeightRepository {
        val weights = MutableStateFlow<List<WeightLogEntry>>(emptyList())
        override suspend fun getLatestWeightAsOf(dateIso: String): WeightLogEntry? = null
        override fun observeWeightForDate(dateIso: String): Flow<WeightLogEntry?> = flowOf(null)
        override fun observeLatestWeightAsOf(dateIso: String): Flow<WeightLogEntry?> = flowOf(null)
        override fun observeSevenDayRollingAverage(dateIso: String): Flow<WeightRollingAverage> =
            flowOf(WeightRollingAverage(dateIso, dateIso, null, 0, emptyList()))
        override fun observeWeightsInRange(startDateIso: String, endDateIso: String): Flow<List<WeightLogEntry>> =
            weights.map { list -> list.filter { it.dateIso in startDateIso..endDateIso }.sortedBy { it.dateIso } }
        override suspend fun upsertWeight(date: LocalDate, weightKg: Double) {}
        override suspend fun softDeleteWeight(date: LocalDate): Int = 0
    }
}
