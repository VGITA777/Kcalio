package com.kcalio.app.domain.usecase

import com.kcalio.app.domain.model.ActiveGoal
import com.kcalio.app.domain.model.CalorieAdherenceStatus
import com.kcalio.app.domain.model.DailyNutritionSummary
import com.kcalio.app.domain.model.GoalDirection
import com.kcalio.app.domain.model.GoalMode
import com.kcalio.app.domain.model.MealSlot
import com.kcalio.app.domain.model.MealSlotPeriodTotal
import com.kcalio.app.domain.model.StatisticsTimeframe
import com.kcalio.app.domain.model.TopLoggedFoodItem
import com.kcalio.app.domain.model.WeightLogEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class CalculateStatisticsSnapshotUseCaseTest {

    private val useCase = CalculateStatisticsSnapshotUseCase()
    private val today = LocalDate.of(2026, 3, 30)

    @Test
    fun windowBounds_coversAllTimeframesOffsetsAndClampsPositiveOffsets() {
        val cases = listOf(
            Triple(StatisticsTimeframe.WEEK, 0, LocalDate.of(2026, 3, 24) to LocalDate.of(2026, 3, 30)),
            Triple(StatisticsTimeframe.WEEK, -1, LocalDate.of(2026, 3, 17) to LocalDate.of(2026, 3, 23)),
            Triple(StatisticsTimeframe.WEEK, 3, LocalDate.of(2026, 3, 24) to LocalDate.of(2026, 3, 30)),
            Triple(StatisticsTimeframe.TWO_WEEKS, 0, LocalDate.of(2026, 3, 17) to LocalDate.of(2026, 3, 30)),
            Triple(StatisticsTimeframe.TWO_WEEKS, -2, LocalDate.of(2026, 2, 17) to LocalDate.of(2026, 3, 2)),
            Triple(StatisticsTimeframe.MONTH, 0, LocalDate.of(2026, 3, 1) to LocalDate.of(2026, 3, 30)),
            Triple(StatisticsTimeframe.QUARTER, 0, LocalDate.of(2025, 12, 31) to LocalDate.of(2026, 3, 30)),
        )

        cases.forEach { (timeframe, offset, expected) ->
            val bounds = CalculateStatisticsSnapshotUseCase.windowBounds(today, timeframe, offset)
            assertEquals("Failed bounds for $timeframe offset=$offset", expected, bounds)
        }

        val clampedSnapshot = useCase(
            today = today,
            timeframe = StatisticsTimeframe.WEEK,
            windowOffset = 5,
            dailySummaries = emptyList(),
            goalsUpToEnd = emptyList(),
            weightsSeededInRange = emptyList(),
            mealTotals = emptyList(),
            topFoods = emptyList(),
            loggedDatesUpToToday = emptyList(),
        )
        assertEquals(0, clampedSnapshot.windowOffset)
        assertFalse(clampedSnapshot.canStepForward)
        assertEquals("2026-03-24", clampedSnapshot.startDateIso)
        assertEquals("2026-03-30", clampedSnapshot.endDateIso)

        val pastSnapshot = useCase(
            today = today,
            timeframe = StatisticsTimeframe.WEEK,
            windowOffset = -1,
            dailySummaries = emptyList(),
            goalsUpToEnd = emptyList(),
            weightsSeededInRange = emptyList(),
            mealTotals = emptyList(),
            topFoods = emptyList(),
            loggedDatesUpToToday = emptyList(),
        )
        assertEquals(-1, pastSnapshot.windowOffset)
        assertTrue(pastSnapshot.canStepForward)
        assertEquals("2026-03-17", pastSnapshot.startDateIso)
        assertEquals("2026-03-23", pastSnapshot.endDateIso)
    }

    @Test
    fun midWindowGoalSwitch_sweepsChronologicallyAndComputesAveragesAndDeltas() {
        // Window for 7D ending 2026-03-30 is [2026-03-24, 2026-03-30]
        // 2026-03-24: no goal yet
        // 2026-03-25..2026-03-27: goal A = 2000 kcal (P150, C200, F67)
        // 2026-03-28..2026-03-30: goal B = 2400 kcal (P180, C260, F70)
        // Provide goals unsorted to verify internal sorting before O(D+G) sweep.
        val goalB = goal(
            effectiveDateIso = "2026-03-28",
            direction = GoalDirection.GAIN,
            kcal = 2400,
            protein = 180,
            carbs = 260,
            fat = 70,
        )
        val goalA = goal(
            effectiveDateIso = "2026-03-25",
            direction = GoalDirection.LOSE,
            kcal = 2000,
            protein = 150,
            carbs = 200,
            fat = 67,
        )
        val summaries = listOf(
            summary("2026-03-24", kcal = 1800.0, protein = 120.0, carbs = 180.0, fat = 60.0), // NO_GOAL
            summary("2026-03-25", kcal = 2000.0, protein = 150.0, carbs = 200.0, fat = 67.0), // ON_TARGET (delta 0)
            summary("2026-03-26", kcal = 2200.0, protein = 160.0, carbs = 220.0, fat = 75.0), // OVER_TARGET (delta +200)
            summary("2026-03-29", kcal = 2400.0, protein = 180.0, carbs = 260.0, fat = 70.0), // ON_TARGET (delta 0)
        )

        val snapshot = useCase(
            today = today,
            timeframe = StatisticsTimeframe.WEEK,
            windowOffset = 0,
            dailySummaries = summaries,
            goalsUpToEnd = listOf(goalB, goalA),
            weightsSeededInRange = emptyList(),
            mealTotals = emptyList(),
            topFoods = emptyList(),
            loggedDatesUpToToday = emptyList(),
        )

        assertEquals(4, snapshot.loggedDaysCount)
        assertEquals(7, snapshot.totalDaysInWindow)
        // Average over logged days only: (1800 + 2000 + 2200 + 2400) / 4 = 2100.0
        assertEquals(2100.0, snapshot.avgDailyKcal, 1e-9)
        // Logged days with goal: 2026-03-25 (2000), 2026-03-26 (2000), 2026-03-29 (2400)
        assertEquals(3, snapshot.daysWithGoalAndLogsCount)
        assertEquals(2, snapshot.onTargetDaysCount)
        // avgGoalKcal = round((2000 + 2000 + 2400)/3.0) = round(2133.33) = 2133
        assertEquals(2133, snapshot.avgGoalKcal)
        // avgDailyDeltaKcal = round((0 + 200 + 0)/3.0) = round(66.67) = 67
        assertEquals(67, snapshot.avgDailyDeltaKcal)
        // Macro targets across logged days with goal: P=(150+150+180)/3=160, C=(200+200+260)/3=220, F=(67+67+70)/3=68
        assertEquals(160, snapshot.macroDistribution.proteinTargetG)
        assertEquals(220, snapshot.macroDistribution.carbsTargetG)
        assertEquals(68, snapshot.macroDistribution.fatTargetG)

        val buckets = snapshot.calorieBuckets
        assertEquals(7, buckets.size)
        assertNull(buckets[0].goalKcal)
        assertEquals(CalorieAdherenceStatus.NO_GOAL, buckets[0].status)
        assertEquals(2000, buckets[1].goalKcal)
        assertEquals(CalorieAdherenceStatus.ON_TARGET, buckets[1].status)
        assertEquals(2000, buckets[2].goalKcal)
        assertEquals(CalorieAdherenceStatus.OVER_TARGET, buckets[2].status)
        assertEquals(2000, buckets[3].goalKcal)
        assertEquals(CalorieAdherenceStatus.NO_DATA, buckets[3].status)
        assertEquals(2400, buckets[4].goalKcal)
        assertEquals(CalorieAdherenceStatus.NO_DATA, buckets[4].status)
        assertEquals(2400, buckets[5].goalKcal)
        assertEquals(CalorieAdherenceStatus.ON_TARGET, buckets[5].status)
        assertEquals(2400, buckets[6].goalKcal)
        assertEquals(CalorieAdherenceStatus.NO_DATA, buckets[6].status)
    }

    @Test
    fun adherenceBands_followDirectionSpecificThresholds() {
        // Test exact boundary ratios for LOSE (0.80..1.05), GAIN (0.95..1.20), MAINTAIN (0.90..1.10)
        data class BandCase(
            val direction: GoalDirection,
            val kcal: Double,
            val expected: CalorieAdherenceStatus,
        )

        val cases = listOf(
            // LOSE on 2000 kcal -> [1600, 2100]
            BandCase(GoalDirection.LOSE, 1599.0, CalorieAdherenceStatus.UNDER_TARGET),
            BandCase(GoalDirection.LOSE, 1600.0, CalorieAdherenceStatus.ON_TARGET),
            BandCase(GoalDirection.LOSE, 2100.0, CalorieAdherenceStatus.ON_TARGET),
            BandCase(GoalDirection.LOSE, 2101.0, CalorieAdherenceStatus.OVER_TARGET),
            // GAIN on 2000 kcal -> [1900, 2400]
            BandCase(GoalDirection.GAIN, 1899.0, CalorieAdherenceStatus.UNDER_TARGET),
            BandCase(GoalDirection.GAIN, 1900.0, CalorieAdherenceStatus.ON_TARGET),
            BandCase(GoalDirection.GAIN, 2400.0, CalorieAdherenceStatus.ON_TARGET),
            BandCase(GoalDirection.GAIN, 2401.0, CalorieAdherenceStatus.OVER_TARGET),
            // MAINTAIN on 2000 kcal -> [1800, 2200]
            BandCase(GoalDirection.MAINTAIN, 1799.0, CalorieAdherenceStatus.UNDER_TARGET),
            BandCase(GoalDirection.MAINTAIN, 1800.0, CalorieAdherenceStatus.ON_TARGET),
            BandCase(GoalDirection.MAINTAIN, 2200.0, CalorieAdherenceStatus.ON_TARGET),
            BandCase(GoalDirection.MAINTAIN, 2201.0, CalorieAdherenceStatus.OVER_TARGET),
        )

        cases.forEach { case ->
            val snapshot = useCase(
                today = today,
                timeframe = StatisticsTimeframe.WEEK,
                windowOffset = 0,
                dailySummaries = listOf(summary(today.toString(), kcal = case.kcal)),
                goalsUpToEnd = listOf(goal("2026-03-01", direction = case.direction, kcal = 2000)),
                weightsSeededInRange = emptyList(),
                mealTotals = emptyList(),
                topFoods = emptyList(),
                loggedDatesUpToToday = listOf(today.toString()),
            )
            assertEquals(
                "Failed adherence for ${case.direction} kcal=${case.kcal}",
                case.expected,
                snapshot.calorieBuckets.last().status,
            )
        }
    }

    @Test
    fun bucketing_dailyFor14d30dAnd13WeeklyWithoutUnloggedDilutionFor90d() {
        val twoWeek = useCase(
            today = today,
            timeframe = StatisticsTimeframe.TWO_WEEKS,
            windowOffset = 0,
            dailySummaries = emptyList(),
            goalsUpToEnd = emptyList(),
            weightsSeededInRange = emptyList(),
            mealTotals = emptyList(),
            topFoods = emptyList(),
            loggedDatesUpToToday = emptyList(),
        )
        assertEquals(14, twoWeek.calorieBuckets.size)
        assertTrue(twoWeek.calorieBuckets.all { it.totalDaysCount == 1 })

        val month = useCase(
            today = today,
            timeframe = StatisticsTimeframe.MONTH,
            windowOffset = 0,
            dailySummaries = emptyList(),
            goalsUpToEnd = emptyList(),
            weightsSeededInRange = emptyList(),
            mealTotals = emptyList(),
            topFoods = emptyList(),
            loggedDatesUpToToday = emptyList(),
        )
        assertEquals(30, month.calorieBuckets.size)
        assertTrue(month.calorieBuckets.all { it.totalDaysCount == 1 })

        // 90D window: [2025-12-31, 2026-03-30] -> 12 buckets of 7 days + 13th bucket of 6 days = 90 days
        val start90 = LocalDate.of(2025, 12, 31)
        val summaries90 = listOf(
            // Week 0: log 2 days out of 7 (1800, 2200 -> avg 2000, not 4000/7)
            summary(start90.toString(), kcal = 1800.0, protein = 100.0, carbs = 200.0, fat = 60.0),
            summary(start90.plusDays(3).toString(), kcal = 2200.0, protein = 140.0, carbs = 240.0, fat = 70.0),
            // Week 12 (final 6-day bucket): 1 day logged (2500 -> OVER_TARGET for MAINTAIN 2000)
            summary(today.toString(), kcal = 2500.0, protein = 160.0, carbs = 260.0, fat = 80.0),
        )
        val quarter = useCase(
            today = today,
            timeframe = StatisticsTimeframe.QUARTER,
            windowOffset = 0,
            dailySummaries = summaries90,
            goalsUpToEnd = listOf(goal("2025-12-01", GoalDirection.MAINTAIN, kcal = 2000)),
            weightsSeededInRange = emptyList(),
            mealTotals = emptyList(),
            topFoods = emptyList(),
            loggedDatesUpToToday = emptyList(),
        )

        assertEquals(13, quarter.calorieBuckets.size)
        assertEquals(90, quarter.calorieBuckets.sumOf { it.totalDaysCount })
        assertEquals(7, quarter.calorieBuckets[0].totalDaysCount)
        assertEquals(6, quarter.calorieBuckets[12].totalDaysCount)

        val week0 = quarter.calorieBuckets[0]
        assertEquals(2, week0.loggedDaysCount)
        assertEquals(4000.0, week0.totalKcal, 1e-9)
        assertEquals(2000.0, week0.avgKcal, 1e-9)
        assertEquals(120.0, week0.avgProteinG, 1e-9)
        assertEquals(220.0, week0.avgCarbsG, 1e-9)
        assertEquals(65.0, week0.avgFatG, 1e-9)
        assertEquals(2000, week0.goalKcal)
        assertEquals(CalorieAdherenceStatus.ON_TARGET, week0.status)

        val emptyWeek = quarter.calorieBuckets[1]
        assertEquals(0, emptyWeek.loggedDaysCount)
        assertEquals(0.0, emptyWeek.avgKcal, 1e-9)
        assertEquals(2000, emptyWeek.goalKcal)
        assertEquals(CalorieAdherenceStatus.NO_DATA, emptyWeek.status)

        val finalBucket = quarter.calorieBuckets[12]
        assertEquals(1, finalBucket.loggedDaysCount)
        assertEquals(2500.0, finalBucket.avgKcal, 1e-9)
        assertEquals(CalorieAdherenceStatus.OVER_TARGET, finalBucket.status)

        // Daily-level adherence tallies: 2 on target (1800 and 2200 are within 90%..110% of 2000), 3 days with goal & logs
        assertEquals(3, quarter.daysWithGoalAndLogsCount)
        assertEquals(2, quarter.onTargetDaysCount)
    }

    @Test
    fun weightTrend_seeds7DayRollingAverageFromLookbackWhileSummaryMetricsStayStrictlyInWindow() {
        // 7D window: [2026-03-24, 2026-03-30]. Lookback seeds start at 2026-03-18.
        val seededWeights = listOf(
            WeightLogEntry("2026-03-18", 82.0), // inside [2026-03-24 - 6d, 2026-03-24] -> seeds day 0 only
            WeightLogEntry("2026-03-20", 81.0), // inside lookback for day 0..2
            WeightLogEntry("2026-03-24", 80.0), // day 0 (in window)
            WeightLogEntry("2026-03-27", 79.4), // day 3 (in window)
            WeightLogEntry("2026-03-30", 78.8), // day 6 (in window)
        )
        val goal = ActiveGoal(
            effectiveDateIso = "2026-03-01",
            goalMode = GoalMode.TIMEFRAME_PLAN,
            goalDirection = GoalDirection.LOSE,
            kcalTarget = 1900,
            proteinTargetG = 150,
            carbsTargetG = 180,
            fatTargetG = 60,
            targetWeightChangeKg = 5.0,
            timeframeWeeks = 10,
        )

        val snapshot = useCase(
            today = today,
            timeframe = StatisticsTimeframe.WEEK,
            windowOffset = 0,
            dailySummaries = emptyList(),
            goalsUpToEnd = listOf(goal),
            weightsSeededInRange = seededWeights,
            mealTotals = emptyList(),
            topFoods = emptyList(),
            loggedDatesUpToToday = emptyList(),
        )

        val wt = snapshot.weightTrend
        assertEquals(7, wt.points.size)
        // Day 0 (2026-03-24): window [03-18..03-24] -> (82.0 + 81.0 + 80.0) / 3 = 81.0
        assertEquals(80.0, wt.points[0].actualWeightKg!!, 1e-9)
        assertEquals(81.0, wt.points[0].rollingAverage7dKg!!, 1e-9)
        // Day 1 (2026-03-25): window [03-19..03-25] -> (81.0 + 80.0) / 2 = 80.5
        assertNull(wt.points[1].actualWeightKg)
        assertEquals(80.5, wt.points[1].rollingAverage7dKg!!, 1e-9)
        // Day 6 (2026-03-30): window [03-24..03-30] -> (80.0 + 79.4 + 78.8) / 3 = 79.4
        assertEquals(78.8, wt.points[6].actualWeightKg!!, 1e-9)
        assertEquals(79.4, wt.points[6].rollingAverage7dKg!!, 1e-9)

        // Pre-window weigh-ins (82.0, 81.0) MUST NOT affect window summary metrics
        assertEquals(3, wt.weighInCount)
        assertEquals(80.0, wt.periodStartWeightKg!!, 1e-9)
        assertEquals(78.8, wt.latestWeightKg!!, 1e-9)
        assertEquals("2026-03-30", wt.latestWeightDateIso)
        assertEquals(-1.2, wt.periodDeltaKg!!, 1e-9)
        assertEquals(78.8, wt.minWeightKg!!, 1e-9)
        assertEquals(80.0, wt.maxWeightKg!!, 1e-9)
        assertEquals(79.4, wt.rollingAverageLatestKg!!, 1e-9)
        // 2026-03-24 to 2026-03-30 = 6 days -> -1.2 / (6 / 7.0) = -1.4 kg/week
        assertEquals(-1.4, wt.observedWeeklyRateKg!!, 1e-9)
        assertEquals(0.5, wt.plannedWeeklyRateKg!!, 1e-9)
        assertEquals(GoalDirection.LOSE, wt.goalDirection)
    }

    @Test
    fun weightTrend_handlesEmptySinglePointAndShortSpanStates() {
        // Empty
        val emptySnapshot = useCase(
            today = today,
            timeframe = StatisticsTimeframe.WEEK,
            windowOffset = 0,
            dailySummaries = emptyList(),
            goalsUpToEnd = emptyList(),
            weightsSeededInRange = emptyList(),
            mealTotals = emptyList(),
            topFoods = emptyList(),
            loggedDatesUpToToday = emptyList(),
        )
        assertEquals(0, emptySnapshot.weightTrend.weighInCount)
        assertNull(emptySnapshot.weightTrend.latestWeightKg)
        assertNull(emptySnapshot.weightTrend.periodStartWeightKg)
        assertNull(emptySnapshot.weightTrend.periodDeltaKg)
        assertNull(emptySnapshot.weightTrend.rollingAverageLatestKg)
        assertNull(emptySnapshot.weightTrend.minWeightKg)
        assertNull(emptySnapshot.weightTrend.maxWeightKg)
        assertNull(emptySnapshot.weightTrend.observedWeeklyRateKg)
        assertTrue(emptySnapshot.weightTrend.points.all { it.actualWeightKg == null && it.rollingAverage7dKg == null })

        // Single in-window point
        val singleSnapshot = useCase(
            today = today,
            timeframe = StatisticsTimeframe.WEEK,
            windowOffset = 0,
            dailySummaries = emptyList(),
            goalsUpToEnd = emptyList(),
            weightsSeededInRange = listOf(WeightLogEntry("2026-03-28", 74.5)),
            mealTotals = emptyList(),
            topFoods = emptyList(),
            loggedDatesUpToToday = emptyList(),
        )
        assertEquals(1, singleSnapshot.weightTrend.weighInCount)
        assertEquals(74.5, singleSnapshot.weightTrend.latestWeightKg!!, 1e-9)
        assertEquals(74.5, singleSnapshot.weightTrend.periodStartWeightKg!!, 1e-9)
        assertEquals(74.5, singleSnapshot.weightTrend.minWeightKg!!, 1e-9)
        assertEquals(74.5, singleSnapshot.weightTrend.maxWeightKg!!, 1e-9)
        assertEquals(74.5, singleSnapshot.weightTrend.rollingAverageLatestKg!!, 1e-9)
        assertNull(singleSnapshot.weightTrend.periodDeltaKg)
        assertNull(singleSnapshot.weightTrend.observedWeeklyRateKg)

        // Two weigh-ins spanning < 3 days (2 days apart) -> periodDeltaKg present, observedWeeklyRateKg null
        val shortSpanSnapshot = useCase(
            today = today,
            timeframe = StatisticsTimeframe.WEEK,
            windowOffset = 0,
            dailySummaries = emptyList(),
            goalsUpToEnd = emptyList(),
            weightsSeededInRange = listOf(
                WeightLogEntry("2026-03-28", 75.0),
                WeightLogEntry("2026-03-30", 74.6),
            ),
            mealTotals = emptyList(),
            topFoods = emptyList(),
            loggedDatesUpToToday = emptyList(),
        )
        assertEquals(2, shortSpanSnapshot.weightTrend.weighInCount)
        assertEquals(-0.4, shortSpanSnapshot.weightTrend.periodDeltaKg!!, 1e-9)
        assertNull(shortSpanSnapshot.weightTrend.observedWeeklyRateKg)
    }

    @Test
    fun streaks_handleTodayAnchorYesterdayAnchorGapAndInWindowLongestStreak() {
        // Case 1: Logged today + 2 prior days (3 days), plus a 4-day run inside an earlier window
        val todayAnchored = useCase(
            today = today,
            timeframe = StatisticsTimeframe.WEEK,
            windowOffset = 0,
            dailySummaries = listOf(
                summary("2026-03-24"),
                summary("2026-03-25"),
                summary("2026-03-26"),
                summary("2026-03-27"),
                summary("2026-03-29"),
                summary("2026-03-30"),
            ),
            goalsUpToEnd = emptyList(),
            weightsSeededInRange = emptyList(),
            mealTotals = emptyList(),
            topFoods = emptyList(),
            loggedDatesUpToToday = listOf(
                "2026-03-30",
                "2026-03-29",
                "2026-03-28",
                "2026-03-26",
            ),
        )
        assertEquals(3, todayAnchored.currentStreakDays)
        assertEquals(4, todayAnchored.longestStreakInWindowDays)

        // Case 2: Not logged today, anchored on yesterday (2 days)
        val yesterdayAnchored = useCase(
            today = today,
            timeframe = StatisticsTimeframe.WEEK,
            windowOffset = 0,
            dailySummaries = emptyList(),
            goalsUpToEnd = emptyList(),
            weightsSeededInRange = emptyList(),
            mealTotals = emptyList(),
            topFoods = emptyList(),
            loggedDatesUpToToday = listOf(
                "2026-03-29",
                "2026-03-28",
                "2026-03-26",
            ),
        )
        assertEquals(2, yesterdayAnchored.currentStreakDays)

        // Case 3: Neither today nor yesterday logged -> 0
        val brokenStreak = useCase(
            today = today,
            timeframe = StatisticsTimeframe.WEEK,
            windowOffset = 0,
            dailySummaries = emptyList(),
            goalsUpToEnd = emptyList(),
            weightsSeededInRange = emptyList(),
            mealTotals = emptyList(),
            topFoods = emptyList(),
            loggedDatesUpToToday = listOf("2026-03-28", "2026-03-27"),
        )
        assertEquals(0, brokenStreak.currentStreakDays)
    }

    @Test
    fun macroAndMealDistributions_guardZeroDivisionAndComputeShares() {
        // Zero logs & zero totals -> no NaN/Infinity, all 4 MealSlot items in enum order
        val empty = useCase(
            today = today,
            timeframe = StatisticsTimeframe.WEEK,
            windowOffset = 0,
            dailySummaries = emptyList(),
            goalsUpToEnd = listOf(goal("2026-03-01", GoalDirection.MAINTAIN, kcal = 2000)),
            weightsSeededInRange = emptyList(),
            mealTotals = emptyList(),
            topFoods = emptyList(),
            loggedDatesUpToToday = emptyList(),
        )
        assertEquals(0.0, empty.avgDailyKcal, 1e-9)
        assertEquals(2000, empty.avgGoalKcal)
        assertNull(empty.avgDailyDeltaKcal)
        assertEquals(0.0, empty.macroDistribution.avgProteinG, 1e-9)
        assertEquals(0.0, empty.macroDistribution.avgCarbsG, 1e-9)
        assertEquals(0.0, empty.macroDistribution.avgFatG, 1e-9)
        assertEquals(0f, empty.macroDistribution.proteinKcalShare, 1e-6f)
        assertEquals(0f, empty.macroDistribution.carbsKcalShare, 1e-6f)
        assertEquals(0f, empty.macroDistribution.fatKcalShare, 1e-6f)
        assertEquals(MealSlot.entries, empty.mealBreakdown.map { it.mealSlot })
        assertTrue(empty.mealBreakdown.all { it.shareFraction == 0f && it.avgKcalPerLoggedDay == 0.0 && it.entryCount == 0 })

        // Zero-macro & zero-kcal logged day -> still guarded against 0/0
        val zeroNutritionDay = useCase(
            today = today,
            timeframe = StatisticsTimeframe.WEEK,
            windowOffset = 0,
            dailySummaries = listOf(summary("2026-03-30", kcal = 0.0, protein = 0.0, carbs = 0.0, fat = 0.0)),
            goalsUpToEnd = emptyList(),
            weightsSeededInRange = emptyList(),
            mealTotals = listOf(MealSlotPeriodTotal(MealSlot.BREAKFAST, totalKcal = 0.0, entryCount = 1)),
            topFoods = listOf(TopLoggedFoodItem("Black Coffee", logCount = 1, totalKcal = 0.0, avgKcal = 0.0)),
            loggedDatesUpToToday = listOf("2026-03-30"),
        )
        assertEquals(0f, zeroNutritionDay.macroDistribution.proteinKcalShare, 1e-6f)
        assertEquals(0f, zeroNutritionDay.macroDistribution.carbsKcalShare, 1e-6f)
        assertEquals(0f, zeroNutritionDay.macroDistribution.fatKcalShare, 1e-6f)
        assertEquals(0f, zeroNutritionDay.mealBreakdown.first().shareFraction, 1e-6f)
        assertEquals(1, zeroNutritionDay.mealBreakdown.first().entryCount)

        // Non-zero macro & meal share calculation:
        // 2 logged days: P=50g (200 kcal), C=100g (400 kcal), F=44.444... -> test exact 4/4/9 ratios
        // Day 1: P=100 (400), C=100 (400), F=200/9 (~22.2222) -> total = 1000 macro kcal (40%, 40%, 20%)
        val nonZero = useCase(
            today = today,
            timeframe = StatisticsTimeframe.WEEK,
            windowOffset = 0,
            dailySummaries = listOf(
                summary("2026-03-29", kcal = 1000.0, protein = 100.0, carbs = 100.0, fat = 200.0 / 9.0),
                summary("2026-03-30", kcal = 1000.0, protein = 100.0, carbs = 100.0, fat = 200.0 / 9.0),
            ),
            goalsUpToEnd = emptyList(),
            weightsSeededInRange = emptyList(),
            mealTotals = listOf(
                MealSlotPeriodTotal(MealSlot.BREAKFAST, totalKcal = 500.0, entryCount = 2),
                MealSlotPeriodTotal(MealSlot.DINNER, totalKcal = 1500.0, entryCount = 2),
            ),
            topFoods = emptyList(),
            loggedDatesUpToToday = listOf("2026-03-30", "2026-03-29"),
        )
        assertEquals(0.4f, nonZero.macroDistribution.proteinKcalShare, 1e-5f)
        assertEquals(0.4f, nonZero.macroDistribution.carbsKcalShare, 1e-5f)
        assertEquals(0.2f, nonZero.macroDistribution.fatKcalShare, 1e-5f)

        val breakfast = nonZero.mealBreakdown.first { it.mealSlot == MealSlot.BREAKFAST }
        val lunch = nonZero.mealBreakdown.first { it.mealSlot == MealSlot.LUNCH }
        val dinner = nonZero.mealBreakdown.first { it.mealSlot == MealSlot.DINNER }
        assertEquals(0.25f, breakfast.shareFraction, 1e-5f)
        assertEquals(250.0, breakfast.avgKcalPerLoggedDay, 1e-9)
        assertEquals(0f, lunch.shareFraction, 1e-5f)
        assertEquals(0.75f, dinner.shareFraction, 1e-5f)
        assertEquals(750.0, dinner.avgKcalPerLoggedDay, 1e-9)
    }

    @Test
    fun edgeCases_invalidRowsDuplicatesGoalSwitchTargetFallbackAndIntMinOffset() {
        // 1. entryCount <= 0 and malformed dateIso ignored; duplicate same-day summaries summed; duplicate weights last-wins
        val snapshot = useCase(
            today = today,
            timeframe = StatisticsTimeframe.WEEK,
            windowOffset = 0,
            dailySummaries = listOf(
                summary("2026-03-29", kcal = 900.0, protein = 60.0, carbs = 90.0, fat = 30.0, entryCount = 1),
                summary("2026-03-29", kcal = 1100.0, protein = 90.0, carbs = 110.0, fat = 37.0, entryCount = 2),
                summary("2026-03-30", kcal = 5000.0, entryCount = 0),
                summary("2026-03-28", kcal = 4000.0, entryCount = -2),
                summary("not-a-date", kcal = 3000.0, entryCount = 1),
                summary("2026-13-45", kcal = 3000.0, entryCount = 1),
            ),
            goalsUpToEnd = listOf(
                goal("2026-03-01", GoalDirection.MAINTAIN, kcal = 0, protein = 0, carbs = 0, fat = 0),
                goal("2026-03-29", GoalDirection.MAINTAIN, kcal = 2000, protein = 150, carbs = 200, fat = 67),
            ),
            weightsSeededInRange = listOf(
                WeightLogEntry("2026-03-27", 80.0),
                WeightLogEntry("2026-03-27", 79.0), // duplicate same-day weight: last-wins
                WeightLogEntry("2026-03-30", 78.3), // daysBetween == 3L boundary -> rate = -0.7 / (3/7) = -1.6333...
            ),
            mealTotals = emptyList(),
            topFoods = emptyList(),
            loggedDatesUpToToday = listOf("2026-03-30", "bad-date", "2026-03-29"),
        )
        assertEquals(1, snapshot.loggedDaysCount)
        assertEquals(2000.0, snapshot.avgDailyKcal, 1e-9)
        assertEquals(1, snapshot.onTargetDaysCount)
        assertEquals(2, snapshot.currentStreakDays)
        assertEquals(2, snapshot.weightTrend.weighInCount)
        assertEquals(79.0, snapshot.weightTrend.periodStartWeightKg!!, 1e-9)
        assertEquals(-0.7, snapshot.weightTrend.periodDeltaKg!!, 1e-9)
        assertEquals(-0.7 / (3.0 / 7.0), snapshot.weightTrend.observedWeeklyRateKg!!, 1e-9)

        // 2. QUARTER mid-bucket goal switch averages logged-day goals and uses last logged direction
        val start90 = LocalDate.of(2025, 12, 31)
        val quarterSwitch = useCase(
            today = today,
            timeframe = StatisticsTimeframe.QUARTER,
            windowOffset = 0,
            dailySummaries = listOf(
                summary(start90.toString(), kcal = 2000.0),
                summary(start90.plusDays(4).toString(), kcal = 2400.0),
            ),
            goalsUpToEnd = listOf(
                goal(start90.toString(), GoalDirection.LOSE, kcal = 1800, protein = 140, carbs = 180, fat = 60),
                goal(start90.plusDays(3).toString(), GoalDirection.GAIN, kcal = 2600, protein = 180, carbs = 300, fat = 75),
            ),
            weightsSeededInRange = emptyList(),
            mealTotals = emptyList(),
            topFoods = emptyList(),
            loggedDatesUpToToday = emptyList(),
        )
        val week0 = quarterSwitch.calorieBuckets[0]
        // Avg goal = (1800 + 2600) / 2 = 2200; avgKcal = 2200 -> ratio 1.0 -> ON_TARGET under GAIN
        assertEquals(2200, week0.goalKcal)
        assertEquals(CalorieAdherenceStatus.ON_TARGET, week0.status)

        // 3. macroDistribution falls back to effectiveEndGoal targets when loggedDaysCount == 0
        val emptyWithGoal = useCase(
            today = today,
            timeframe = StatisticsTimeframe.WEEK,
            windowOffset = 0,
            dailySummaries = emptyList(),
            goalsUpToEnd = listOf(goal("2026-03-01", GoalDirection.LOSE, kcal = 1800, protein = 145, carbs = 170, fat = 58)),
            weightsSeededInRange = emptyList(),
            mealTotals = emptyList(),
            topFoods = emptyList(),
            loggedDatesUpToToday = emptyList(),
        )
        assertEquals(0, emptyWithGoal.loggedDaysCount)
        assertEquals(145, emptyWithGoal.macroDistribution.proteinTargetG)
        assertEquals(170, emptyWithGoal.macroDistribution.carbsTargetG)
        assertEquals(58, emptyWithGoal.macroDistribution.fatTargetG)

        // 4. Int.MIN_VALUE offset clamps cleanly to minWindowOffset(today, timeframe)
        val expectedMinOffset = CalculateStatisticsSnapshotUseCase.minWindowOffset(today, StatisticsTimeframe.WEEK)
        val clampedMin = useCase(
            today = today,
            timeframe = StatisticsTimeframe.WEEK,
            windowOffset = Int.MIN_VALUE,
            dailySummaries = emptyList(),
            goalsUpToEnd = emptyList(),
            weightsSeededInRange = emptyList(),
            mealTotals = emptyList(),
            topFoods = emptyList(),
            loggedDatesUpToToday = emptyList(),
        )
        assertEquals(expectedMinOffset, clampedMin.windowOffset)
        assertTrue(clampedMin.canStepForward)
    }

    @Test
    fun quarterWeeklyBuckets_ignoreZeroKcalGoalOnLoggedDays() {
        val start90 = LocalDate.of(2025, 12, 31)
        val snapshot = useCase(
            today = today,
            timeframe = StatisticsTimeframe.QUARTER,
            windowOffset = 0,
            dailySummaries = listOf(
                // Week 0: only logged day has a 0 kcal goal -> NO_GOAL and null goalKcal
                summary(start90.toString(), kcal = 1900.0),
                // Week 1: day 0 has a 0 kcal goal, day 3 has a 2000 kcal goal -> must not dilute to 1000
                summary(start90.plusDays(7).toString(), kcal = 1800.0),
                summary(start90.plusDays(10).toString(), kcal = 2200.0),
            ),
            goalsUpToEnd = listOf(
                goal(start90.toString(), GoalDirection.MAINTAIN, kcal = 0, protein = 0, carbs = 0, fat = 0),
                goal(start90.plusDays(10).toString(), GoalDirection.MAINTAIN, kcal = 2000),
            ),
            weightsSeededInRange = emptyList(),
            mealTotals = emptyList(),
            topFoods = emptyList(),
            loggedDatesUpToToday = emptyList(),
        )

        val week0 = snapshot.calorieBuckets[0]
        assertEquals(1, week0.loggedDaysCount)
        assertNull(week0.goalKcal)
        assertEquals(CalorieAdherenceStatus.NO_GOAL, week0.status)

        val week1 = snapshot.calorieBuckets[1]
        assertEquals(2, week1.loggedDaysCount)
        assertEquals(2000.0, week1.avgKcal, 1e-9)
        assertEquals(2000, week1.goalKcal)
        assertEquals(CalorieAdherenceStatus.ON_TARGET, week1.status)

        assertEquals(1, snapshot.daysWithGoalAndLogsCount)
        assertEquals(1, snapshot.onTargetDaysCount)
        assertEquals(2000, snapshot.avgGoalKcal)
    }

    private fun summary(
        dateIso: String,
        kcal: Double = 2000.0,
        protein: Double = 150.0,
        carbs: Double = 200.0,
        fat: Double = 67.0,
        entryCount: Int = 1,
    ) = DailyNutritionSummary(
        dateIso = dateIso,
        totalKcal = kcal,
        totalProteinG = protein,
        totalCarbsG = carbs,
        totalFatG = fat,
        entryCount = entryCount,
    )

    private fun goal(
        effectiveDateIso: String,
        direction: GoalDirection,
        kcal: Int,
        protein: Int = 150,
        carbs: Int = 200,
        fat: Int = 67,
    ) = ActiveGoal(
        effectiveDateIso = effectiveDateIso,
        goalMode = GoalMode.MANUAL,
        goalDirection = direction,
        kcalTarget = kcal,
        proteinTargetG = protein,
        carbsTargetG = carbs,
        fatTargetG = fat,
    )
}
