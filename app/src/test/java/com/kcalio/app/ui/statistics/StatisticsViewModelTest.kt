package com.kcalio.app.ui.statistics

import androidx.lifecycle.SavedStateHandle
import com.kcalio.app.cancelAndJoinScope
import com.kcalio.app.data.repository.DiaryRepository
import com.kcalio.app.data.repository.GoalRepository
import com.kcalio.app.data.repository.WeightRepository
import com.kcalio.app.domain.model.ActiveGoal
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import java.time.LocalDate
import kotlin.time.Duration.Companion.milliseconds

class StatisticsViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val fixedToday: LocalDate = LocalDate.of(2026, 3, 30)

    @Test
    fun initialLoad_emitsLoadingThenDefaultWeekSnapshotAtOffsetZero() = runBlocking {
        val diaryRepo = FakeDiaryRepository().apply {
            summaries.value = listOf(
                DailyNutritionSummary("2026-03-29", totalKcal = 1900.0, totalProteinG = 140.0, totalCarbsG = 190.0, totalFatG = 60.0, entryCount = 2),
                DailyNutritionSummary("2026-03-30", totalKcal = 2100.0, totalProteinG = 160.0, totalCarbsG = 210.0, totalFatG = 70.0, entryCount = 3),
            )
            loggedDates.value = listOf("2026-03-30", "2026-03-29")
        }
        val goalRepo = FakeGoalRepository()
        val weightRepo = FakeWeightRepository()

        val vm = StatisticsViewModel(
            savedStateHandle = SavedStateHandle(),
            diaryRepository = diaryRepo,
            goalRepository = goalRepo,
            weightRepository = weightRepo,
            todayProvider = { fixedToday },
        )
        val emissions = java.util.Collections.synchronizedList(mutableListOf<StatisticsUiState>())
        val collectJob = launch(Dispatchers.Main.immediate) { vm.uiState.collect { emissions.add(it) } }
        try {
            val loaded = vm.awaitState { !it.isLoading && it.snapshot != null }
            val initial = emissions.first()
            assertTrue(initial.isLoading)
            assertEquals(StatisticsTimeframe.WEEK, initial.timeframe)
            assertEquals(0, initial.windowOffset)
            assertNull(initial.snapshot)

            val snapshot = loaded.snapshot!!
            assertFalse(loaded.isLoading)
            assertEquals(StatisticsTimeframe.WEEK, loaded.timeframe)
            assertEquals(0, loaded.windowOffset)
            assertEquals("2026-03-24", snapshot.startDateIso)
            assertEquals("2026-03-30", snapshot.endDateIso)
            assertFalse(snapshot.canStepForward)
            assertEquals(2, snapshot.loggedDaysCount)
            assertEquals(2000.0, snapshot.avgDailyKcal, 1e-9)
            assertEquals(2, snapshot.currentStreakDays)

            // Weight query seeds 6 days prior to window start [2026-03-18, 2026-03-30]
            assertEquals("2026-03-18" to "2026-03-30", weightRepo.requestedRanges.last())
            assertEquals("2026-03-24" to "2026-03-30", diaryRepo.summaryRequestedRanges.last())
            assertEquals("2026-03-24" to "2026-03-30", diaryRepo.mealSlotRequestedRanges.last())
            assertEquals("2026-03-24" to "2026-03-30", diaryRepo.topFoodsRequestedRanges.last())
        } finally {
            collectJob.cancel()
            vm.cancelAndJoinScope()
        }
    }

    @Test
    fun selectTimeframe_updatesStateBoundsAndBucketCounts() = runBlocking {
        val diaryRepo = FakeDiaryRepository()
        val goalRepo = FakeGoalRepository()
        val weightRepo = FakeWeightRepository()
        val savedStateHandle = SavedStateHandle()

        val vm = StatisticsViewModel(
            savedStateHandle = savedStateHandle,
            diaryRepository = diaryRepo,
            goalRepository = goalRepo,
            weightRepository = weightRepo,
            todayProvider = { fixedToday },
        )
        try {
            vm.awaitState { !it.isLoading && it.snapshot != null }

            vm.selectTimeframe(StatisticsTimeframe.TWO_WEEKS)
            val twoWeeks = vm.awaitState { it.snapshot?.timeframe == StatisticsTimeframe.TWO_WEEKS }
            assertEquals(StatisticsTimeframe.TWO_WEEKS, twoWeeks.timeframe)
            assertEquals("2026-03-17", twoWeeks.snapshot!!.startDateIso)
            assertEquals("2026-03-30", twoWeeks.snapshot!!.endDateIso)
            assertEquals(14, twoWeeks.snapshot!!.calorieBuckets.size)

            vm.selectTimeframe(StatisticsTimeframe.MONTH)
            val month = vm.awaitState { it.snapshot?.timeframe == StatisticsTimeframe.MONTH }
            assertEquals("2026-03-01", month.snapshot!!.startDateIso)
            assertEquals("2026-03-30", month.snapshot!!.endDateIso)
            assertEquals(30, month.snapshot!!.calorieBuckets.size)

            vm.selectTimeframe(StatisticsTimeframe.QUARTER)
            val quarter = vm.awaitState { it.snapshot?.timeframe == StatisticsTimeframe.QUARTER }
            assertEquals("2025-12-31", quarter.snapshot!!.startDateIso)
            assertEquals("2026-03-30", quarter.snapshot!!.endDateIso)
            assertEquals(13, quarter.snapshot!!.calorieBuckets.size)
            assertEquals(StatisticsTimeframe.QUARTER.name, savedStateHandle[StatisticsViewModel.STATS_TIMEFRAME_KEY])
        } finally {
            vm.cancelAndJoinScope()
        }
    }

    @Test
    fun windowStepping_clampsAtZeroAndResetsToCurrentWindow() = runBlocking {
        val diaryRepo = FakeDiaryRepository()
        val weightRepo = FakeWeightRepository()
        val vm = StatisticsViewModel(
            savedStateHandle = SavedStateHandle(),
            diaryRepository = diaryRepo,
            goalRepository = FakeGoalRepository(),
            weightRepository = weightRepo,
            todayProvider = { fixedToday },
        )
        val collectJob = launch(Dispatchers.Main.immediate) { vm.uiState.collect {} }
        try {
            val start = vm.awaitState { !it.isLoading && it.snapshot != null }
            assertEquals(0, start.windowOffset)
            assertFalse(start.snapshot!!.canStepForward)

            // Stepping forward at 0 remains clamped at 0
            vm.nextWindow()
            assertEquals(0, vm.uiState.value.windowOffset)

            // Step back twice: -1 -> [03-17..03-23], -2 -> [03-10..03-16]
            vm.previousWindow()
            val minusOne = vm.awaitState { it.snapshot?.windowOffset == -1 }
            assertEquals(-1, minusOne.windowOffset)
            assertTrue(minusOne.snapshot!!.canStepForward)
            assertEquals("2026-03-17", minusOne.snapshot!!.startDateIso)
            assertEquals("2026-03-23", minusOne.snapshot!!.endDateIso)
            assertEquals("2026-03-11" to "2026-03-23", weightRepo.requestedRanges.last())
            assertEquals("2026-03-17" to "2026-03-23", diaryRepo.summaryRequestedRanges.last())
            assertEquals("2026-03-17" to "2026-03-23", diaryRepo.mealSlotRequestedRanges.last())
            assertEquals("2026-03-17" to "2026-03-23", diaryRepo.topFoodsRequestedRanges.last())

            vm.previousWindow()
            val minusTwo = vm.awaitState { it.snapshot?.windowOffset == -2 }
            assertEquals(-2, minusTwo.windowOffset)
            assertTrue(minusTwo.snapshot!!.canStepForward)
            assertEquals("2026-03-10", minusTwo.snapshot!!.startDateIso)
            assertEquals("2026-03-16", minusTwo.snapshot!!.endDateIso)
            assertEquals("2026-03-04" to "2026-03-16", weightRepo.requestedRanges.last())
            assertEquals("2026-03-10" to "2026-03-16", diaryRepo.mealSlotRequestedRanges.last())
            assertEquals("2026-03-10" to "2026-03-16", diaryRepo.topFoodsRequestedRanges.last())

            // Step forward once -> -1
            vm.nextWindow()
            val backToMinusOne = vm.awaitState { it.snapshot?.windowOffset == -1 }
            assertEquals("2026-03-17", backToMinusOne.snapshot!!.startDateIso)

            // Reset jumps directly to 0
            vm.resetToCurrentWindow()
            val reset = vm.awaitState { it.snapshot?.windowOffset == 0 }
            assertFalse(reset.snapshot!!.canStepForward)
            assertEquals("2026-03-24", reset.snapshot!!.startDateIso)
            assertEquals("2026-03-30", reset.snapshot!!.endDateIso)
            assertEquals("2026-03-18" to "2026-03-30", weightRepo.requestedRanges.last())
        } finally {
            collectJob.cancel()
            vm.cancelAndJoinScope()
        }
    }

    @Test
    fun previousWindow_clampsAtMinOffset_andSelectTimeframeReclampsOffset() = runBlocking {
        val minWeekOffset = CalculateStatisticsSnapshotUseCase.minWindowOffset(fixedToday, StatisticsTimeframe.WEEK)
        val minQuarterOffset = CalculateStatisticsSnapshotUseCase.minWindowOffset(fixedToday, StatisticsTimeframe.QUARTER)
        assertTrue(minWeekOffset < minQuarterOffset)

        val savedStateHandle = SavedStateHandle(
            mapOf(
                StatisticsViewModel.STATS_TIMEFRAME_KEY to StatisticsTimeframe.WEEK.name,
                StatisticsViewModel.STATS_WINDOW_OFFSET_KEY to minWeekOffset,
            )
        )
        val vm = StatisticsViewModel(
            savedStateHandle = savedStateHandle,
            diaryRepository = FakeDiaryRepository(),
            goalRepository = FakeGoalRepository(),
            weightRepository = FakeWeightRepository(),
            todayProvider = { fixedToday },
        )
        val collectJob = launch(Dispatchers.Main.immediate) { vm.uiState.collect {} }
        try {
            val atMinWeek = vm.awaitState { !it.isLoading && it.snapshot != null }
            assertEquals(minWeekOffset, atMinWeek.windowOffset)

            // Stepping further back at minWindowOffset stays clamped
            vm.previousWindow()
            assertEquals(minWeekOffset, savedStateHandle[StatisticsViewModel.STATS_WINDOW_OFFSET_KEY])
            assertEquals(minWeekOffset, vm.uiState.value.windowOffset)

            // Switching to QUARTER re-clamps effective offset to minQuarterOffset
            vm.selectTimeframe(StatisticsTimeframe.QUARTER)
            val reclampedQuarter = vm.awaitState { it.snapshot?.timeframe == StatisticsTimeframe.QUARTER }
            assertEquals(minQuarterOffset, reclampedQuarter.windowOffset)
            assertEquals(minQuarterOffset, reclampedQuarter.snapshot!!.windowOffset)
        } finally {
            collectJob.cancel()
            vm.cancelAndJoinScope()
        }
    }

    @Test
    fun savedStateHandle_persistsAcrossViewModelRecreationAndSanitizesCorruptValues() = runBlocking {
        val diaryRepo = FakeDiaryRepository()
        val goalRepo = FakeGoalRepository()
        val weightRepo = FakeWeightRepository()
        val savedStateHandle = SavedStateHandle()

        val vm1 = StatisticsViewModel(
            savedStateHandle = savedStateHandle,
            diaryRepository = diaryRepo,
            goalRepository = goalRepo,
            weightRepository = weightRepo,
            todayProvider = { fixedToday },
        )
        try {
            vm1.awaitState { !it.isLoading && it.snapshot != null }
            vm1.selectTimeframe(StatisticsTimeframe.MONTH)
            vm1.previousWindow()

            val settled1 = vm1.awaitState {
                it.snapshot?.timeframe == StatisticsTimeframe.MONTH &&
                    it.snapshot?.windowOffset == -1
            }
            assertNotNull(settled1.snapshot)
            assertEquals(StatisticsTimeframe.MONTH.name, savedStateHandle[StatisticsViewModel.STATS_TIMEFRAME_KEY])
            assertEquals(-1, savedStateHandle[StatisticsViewModel.STATS_WINDOW_OFFSET_KEY])
        } finally {
            vm1.cancelAndJoinScope()
        }

        val vm2 = StatisticsViewModel(
            savedStateHandle = savedStateHandle,
            diaryRepository = diaryRepo,
            goalRepository = goalRepo,
            weightRepository = weightRepo,
            todayProvider = { fixedToday },
        )
        try {
            val restored = vm2.awaitState { !it.isLoading && it.snapshot != null }
            assertEquals(StatisticsTimeframe.MONTH, restored.timeframe)
            assertEquals(-1, restored.windowOffset)
            assertEquals("2026-01-30", restored.snapshot!!.startDateIso)
            assertEquals("2026-02-28", restored.snapshot!!.endDateIso)
            assertTrue(restored.snapshot!!.canStepForward)
        } finally {
            vm2.cancelAndJoinScope()
        }

        // Corrupt / positive SavedStateHandle values sanitize safely to WEEK & 0
        val corruptHandle = SavedStateHandle(
            mapOf(
                StatisticsViewModel.STATS_TIMEFRAME_KEY to "INVALID_RANGE",
                StatisticsViewModel.STATS_WINDOW_OFFSET_KEY to 7,
            ),
        )
        val vm3 = StatisticsViewModel(
            savedStateHandle = corruptHandle,
            diaryRepository = diaryRepo,
            goalRepository = goalRepo,
            weightRepository = weightRepo,
            todayProvider = { fixedToday },
        )
        try {
            val sanitized = vm3.awaitState { !it.isLoading && it.snapshot != null }
            assertEquals(StatisticsTimeframe.WEEK, sanitized.timeframe)
            assertEquals(0, sanitized.windowOffset)
            assertFalse(sanitized.snapshot!!.canStepForward)
        } finally {
            vm3.cancelAndJoinScope()
        }
    }

    @Test
    fun reactiveFlows_reaggregateSnapshotOnDiaryGoalAndWeightUpdates() = runBlocking {
        val diaryRepo = FakeDiaryRepository()
        val goalRepo = FakeGoalRepository()
        val weightRepo = FakeWeightRepository()

        val vm = StatisticsViewModel(
            savedStateHandle = SavedStateHandle(),
            diaryRepository = diaryRepo,
            goalRepository = goalRepo,
            weightRepository = weightRepo,
            todayProvider = { fixedToday },
        )
        try {
            val empty = vm.awaitState { !it.isLoading && it.snapshot != null }.snapshot!!
            assertEquals(0, empty.loggedDaysCount)
            assertNull(empty.avgGoalKcal)
            assertEquals(0, empty.weightTrend.weighInCount)

            // 1. Diary repository emits new food logs (plus out-of-window rows that must be filtered out)
            diaryRepo.summaries.value = listOf(
                DailyNutritionSummary("2026-03-01", totalKcal = 9999.0, totalProteinG = 100.0, totalCarbsG = 100.0, totalFatG = 100.0, entryCount = 5),
                DailyNutritionSummary("2026-03-30", totalKcal = 1950.0, totalProteinG = 150.0, totalCarbsG = 195.0, totalFatG = 63.0, entryCount = 3),
            )
            diaryRepo.mealTotalsByDate.value = mapOf(
                "2026-03-01" to listOf(MealSlotPeriodTotal(MealSlot.BREAKFAST, totalKcal = 5000.0, entryCount = 4)),
                "2026-03-30" to listOf(
                    MealSlotPeriodTotal(MealSlot.LUNCH, totalKcal = 950.0, entryCount = 2),
                    MealSlotPeriodTotal(MealSlot.DINNER, totalKcal = 1000.0, entryCount = 1),
                ),
            )
            diaryRepo.topFoodsByDate.value = mapOf(
                "2026-03-01" to listOf(TopLoggedFoodItem("Out Of Window Food", logCount = 9, totalKcal = 9000.0, avgKcal = 1000.0)),
                "2026-03-30" to listOf(TopLoggedFoodItem("Chicken Bowl", logCount = 2, totalKcal = 950.0, avgKcal = 475.0)),
            )
            diaryRepo.loggedDates.value = listOf("2026-03-30")

            val afterDiary = vm.awaitState {
                val snap = it.snapshot
                snap != null &&
                    snap.loggedDaysCount == 1 &&
                    snap.topFoods.size == 1 &&
                    snap.currentStreakDays == 1 &&
                    snap.mealBreakdown.any { slot -> slot.mealSlot == MealSlot.LUNCH && slot.totalKcal > 0.0 }
            }.snapshot!!
            assertEquals(1950.0, afterDiary.avgDailyKcal, 1e-9)
            assertEquals(1, afterDiary.currentStreakDays)
            assertEquals("Chicken Bowl", afterDiary.topFoods.single().foodName)
            assertEquals(950.0, afterDiary.mealBreakdown.first { it.mealSlot == MealSlot.LUNCH }.totalKcal, 1e-9)

            // 2. Goal repository emits an active goal
            goalRepo.goals.value = listOf(
                ActiveGoal(
                    effectiveDateIso = "2026-03-01",
                    goalMode = GoalMode.TIMEFRAME_PLAN,
                    goalDirection = GoalDirection.LOSE,
                    kcalTarget = 2000,
                    proteinTargetG = 150,
                    carbsTargetG = 200,
                    fatTargetG = 67,
                    targetWeightChangeKg = 4.0,
                    timeframeWeeks = 8,
                ),
            )

            val afterGoal = vm.awaitState { it.snapshot?.avgGoalKcal == 2000 }.snapshot!!
            assertEquals(-50, afterGoal.avgDailyDeltaKcal)
            assertEquals(1, afterGoal.onTargetDaysCount)

            // 3. Weight repository emits pre-window seed + in-window weigh-ins
            weightRepo.weights.value = listOf(
                WeightLogEntry("2026-03-20", 81.0), // lookback seed [03-18..03-23]
                WeightLogEntry("2026-03-24", 80.0), // window start
                WeightLogEntry("2026-03-30", 79.0), // window end
            )

            val afterWeight = vm.awaitState { (it.snapshot?.weightTrend?.weighInCount ?: 0) == 2 }.snapshot!!
            assertEquals(79.0, afterWeight.weightTrend.latestWeightKg!!, 1e-9)
            assertEquals(-1.0, afterWeight.weightTrend.periodDeltaKg!!, 1e-9)
            // Day 0 rolling avg includes 2026-03-20 (81.0) & 2026-03-24 (80.0) -> 80.5
            assertEquals(80.5, afterWeight.weightTrend.points.first().rollingAverage7dKg!!, 1e-9)
        } finally {
            vm.cancelAndJoinScope()
        }
    }

    private suspend fun StatisticsViewModel.awaitState(
        timeoutMs: Long = 5_000L,
        predicate: (StatisticsUiState) -> Boolean,
    ): StatisticsUiState = withTimeout(timeoutMs.milliseconds) {
        uiState.first(predicate)
    }

    private class FakeDiaryRepository : DiaryRepository {
        val summaries = MutableStateFlow<List<DailyNutritionSummary>>(emptyList())
        val mealTotalsByDate = MutableStateFlow<Map<String, List<MealSlotPeriodTotal>>>(emptyMap())
        val topFoodsByDate = MutableStateFlow<Map<String, List<TopLoggedFoodItem>>>(emptyMap())
        val loggedDates = MutableStateFlow<List<String>>(emptyList())

        val summaryRequestedRanges = mutableListOf<Pair<String, String>>()
        val mealSlotRequestedRanges = mutableListOf<Pair<String, String>>()
        val topFoodsRequestedRanges = mutableListOf<Pair<String, String>>()

        override fun observeLogsForDate(dateIso: String): Flow<List<FoodLogEntry>> = flowOf(emptyList())

        override fun observeDailySummary(dateIso: String): Flow<DailyNutritionSummary> =
            flowOf(DailyNutritionSummary(dateIso))

        override fun observeDailySummariesInRange(
            startDateIso: String,
            endDateIso: String,
        ): Flow<List<DailyNutritionSummary>> {
            summaryRequestedRanges += startDateIso to endDateIso
            return summaries.map { list ->
                list.filter { it.dateIso in startDateIso..endDateIso }.sortedBy { it.dateIso }
            }
        }

        override fun observeMealSlotTotalsInRange(
            startDateIso: String,
            endDateIso: String,
        ): Flow<List<MealSlotPeriodTotal>> {
            mealSlotRequestedRanges += startDateIso to endDateIso
            return mealTotalsByDate.map { byDate ->
                byDate.entries
                    .asSequence()
                    .filter { (dateIso, _) -> dateIso in startDateIso..endDateIso }
                    .flatMap { it.value.asSequence() }
                    .groupBy { it.mealSlot }
                    .map { (slot, items) ->
                        MealSlotPeriodTotal(
                            mealSlot = slot,
                            totalKcal = items.sumOf { it.totalKcal },
                            entryCount = items.sumOf { it.entryCount },
                        )
                    }
            }
        }

        override fun observeTopFoodsInRange(
            startDateIso: String,
            endDateIso: String,
            limit: Int,
        ): Flow<List<TopLoggedFoodItem>> {
            topFoodsRequestedRanges += startDateIso to endDateIso
            return topFoodsByDate.map { byDate ->
                byDate.entries
                    .asSequence()
                    .filter { (dateIso, _) -> dateIso in startDateIso..endDateIso }
                    .flatMap { it.value.asSequence() }
                    .groupBy { it.foodName }
                    .map { (name, items) ->
                        val count = items.sumOf { it.logCount }
                        val total = items.sumOf { it.totalKcal }
                        TopLoggedFoodItem(
                            foodName = name,
                            logCount = count,
                            totalKcal = total,
                            avgKcal = if (count > 0) total / count else 0.0,
                        )
                    }
                    .sortedWith(
                        compareByDescending<TopLoggedFoodItem> { it.logCount }
                            .thenByDescending { it.totalKcal }
                            .thenBy { it.foodName }
                    )
                    .take(limit)
            }
        }

        override fun observeLoggedDatesUpTo(endDateIso: String): Flow<List<String>> =
            loggedDates.map { list -> list.filter { it <= endDateIso }.distinct().sortedDescending() }

        override suspend fun logQuickAdd(
            date: LocalDate,
            mealSlot: MealSlot,
            foodName: String,
            kcal: Double,
            proteinG: Double,
            carbsG: Double,
            fatG: Double,
            grams: Double,
            notes: String,
            portionQuantity: Double?,
            portionUnit: String?,
        ): Long = 1L

        override suspend fun logCustomFood(
            date: LocalDate,
            mealSlot: MealSlot,
            customFoodId: Long,
            grams: Double,
            notes: String,
            portionQuantity: Double?,
            portionUnit: String?,
        ): Long = 1L

        override suspend fun logCatalogFood(
            date: LocalDate,
            mealSlot: MealSlot,
            catalogFoodId: Long,
            grams: Double,
            notes: String,
            catalogFoodOverride: CatalogFoodItem?,
            portionQuantity: Double?,
            portionUnit: String?,
        ): Long = 1L

        override suspend fun copyYesterdayLogs(targetDate: LocalDate): Int = 0

        override suspend fun softDeleteLog(logId: Long) {}

        override suspend fun undoSoftDeleteLog(logId: Long) {}
    }

    private class FakeGoalRepository : GoalRepository {
        val goals = MutableStateFlow<List<ActiveGoal>>(emptyList())

        override fun observeActiveGoal(dateIso: String): Flow<ActiveGoal?> =
            goals.map { list -> list.filter { it.effectiveDateIso <= dateIso }.maxByOrNull { it.effectiveDateIso } }

        override fun observeGoalsUpTo(endDateIso: String): Flow<List<ActiveGoal>> =
            goals.map { list -> list.filter { it.effectiveDateIso <= endDateIso }.sortedBy { it.effectiveDateIso } }

        override suspend fun getActiveGoal(dateIso: String): ActiveGoal? =
            goals.value.filter { it.effectiveDateIso <= dateIso }.maxByOrNull { it.effectiveDateIso }

        override suspend fun saveGoalPlan(plan: GoalPlan) {}
    }

    private class FakeWeightRepository : WeightRepository {
        val weights = MutableStateFlow<List<WeightLogEntry>>(emptyList())
        val requestedRanges = mutableListOf<Pair<String, String>>()

        override suspend fun getLatestWeightAsOf(dateIso: String): WeightLogEntry? =
            weights.value.filter { it.dateIso <= dateIso }.maxByOrNull { it.dateIso }

        override fun observeWeightForDate(dateIso: String): Flow<WeightLogEntry?> =
            weights.map { list -> list.firstOrNull { it.dateIso == dateIso } }

        override fun observeLatestWeightAsOf(dateIso: String): Flow<WeightLogEntry?> =
            weights.map { list -> list.filter { it.dateIso <= dateIso }.maxByOrNull { it.dateIso } }

        override fun observeSevenDayRollingAverage(dateIso: String): Flow<WeightRollingAverage> =
            flowOf(WeightRollingAverage(dateIso, dateIso, null, 0, emptyList()))

        override fun observeWeightsInRange(
            startDateIso: String,
            endDateIso: String,
        ): Flow<List<WeightLogEntry>> {
            requestedRanges += startDateIso to endDateIso
            return weights.map { list ->
                list.filter { it.dateIso in startDateIso..endDateIso }.sortedBy { it.dateIso }
            }
        }

        override suspend fun upsertWeight(date: LocalDate, weightKg: Double) {}

        override suspend fun softDeleteWeight(date: LocalDate): Int = 0
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    class MainDispatcherRule : TestWatcher() {
        private val testDispatcher = UnconfinedTestDispatcher()

        override fun starting(description: Description) {
            Dispatchers.setMain(testDispatcher)
        }

        override fun finished(description: Description) {
            Dispatchers.resetMain()
        }
    }
}
