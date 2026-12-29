package com.kcalio.app.ui.statistics

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import com.kcalio.app.data.repository.DiaryRepository
import com.kcalio.app.data.repository.GoalRepository
import com.kcalio.app.data.repository.WeightRepository
import com.kcalio.app.domain.model.ActiveGoal
import com.kcalio.app.domain.model.DailyNutritionSummary
import com.kcalio.app.domain.model.MealSlotPeriodTotal
import com.kcalio.app.domain.model.StatisticsSnapshot
import com.kcalio.app.domain.model.StatisticsTimeframe
import com.kcalio.app.domain.model.TopLoggedFoodItem
import com.kcalio.app.domain.model.WeightLogEntry
import com.kcalio.app.domain.usecase.CalculateStatisticsSnapshotUseCase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate

data class StatisticsUiState(
    val isLoading: Boolean = true,
    val timeframe: StatisticsTimeframe = StatisticsTimeframe.WEEK,
    val windowOffset: Int = 0,
    val snapshot: StatisticsSnapshot? = null,
)

class StatisticsViewModel(
    private val savedStateHandle: SavedStateHandle,
    private val diaryRepository: DiaryRepository,
    private val goalRepository: GoalRepository,
    private val weightRepository: WeightRepository,
    private val calculateStatisticsSnapshotUseCase: CalculateStatisticsSnapshotUseCase =
        CalculateStatisticsSnapshotUseCase(),
    private val todayProvider: () -> LocalDate = LocalDate::now,
) : ViewModel() {

    private val timeframeFlow = savedStateHandle
        .getStateFlow(STATS_TIMEFRAME_KEY, StatisticsTimeframe.WEEK.name)
        .map { parseTimeframe(it) }
        .distinctUntilChanged()

    private val rawWindowOffsetFlow = savedStateHandle
        .getStateFlow(STATS_WINDOW_OFFSET_KEY, 0)

    private data class WindowQueryParams(
        val today: LocalDate,
        val timeframe: StatisticsTimeframe,
        val safeOffset: Int,
    )

    private data class DiaryWindowInputs(
        val dailySummaries: List<DailyNutritionSummary>,
        val mealTotals: List<MealSlotPeriodTotal>,
        val topFoods: List<TopLoggedFoodItem>,
        val loggedDatesUpToToday: List<String>,
    )

    private data class GoalAndWeightInputs(
        val goalsUpToEnd: List<ActiveGoal>,
        val weightsSeededInRange: List<WeightLogEntry>,
    )

    @OptIn(ExperimentalCoroutinesApi::class)
    val uiState: StateFlow<StatisticsUiState> = combine(
        timeframeFlow,
        rawWindowOffsetFlow,
    ) { timeframe, rawOffset ->
        val today = todayProvider()
        val safeOffset = CalculateStatisticsSnapshotUseCase.clampWindowOffset(
            today = today,
            timeframe = timeframe,
            windowOffset = rawOffset,
        )
        WindowQueryParams(
            today = today,
            timeframe = timeframe,
            safeOffset = safeOffset,
        )
    }
        .distinctUntilChanged()
        .flatMapLatest { (today, timeframe, safeOffset) ->
            val todayIso = today.toString()
            val (startDate, endDate) = CalculateStatisticsSnapshotUseCase.windowBounds(
                today = today,
                timeframe = timeframe,
                windowOffset = safeOffset,
            )
            val startDateIso = startDate.toString()
            val endDateIso = endDate.toString()
            val seededWeightStartIso = startDate.minusDays(6).toString()

            val diaryInputsFlow = combine(
                diaryRepository.observeDailySummariesInRange(startDateIso, endDateIso)
                    .distinctUntilChanged(),
                diaryRepository.observeMealSlotTotalsInRange(startDateIso, endDateIso)
                    .distinctUntilChanged(),
                diaryRepository.observeTopFoodsInRange(startDateIso, endDateIso)
                    .distinctUntilChanged(),
                diaryRepository.observeLoggedDatesUpTo(todayIso)
                    .distinctUntilChanged(),
            ) { summaries, mealTotals, topFoods, loggedDates ->
                DiaryWindowInputs(
                    dailySummaries = summaries,
                    mealTotals = mealTotals,
                    topFoods = topFoods,
                    loggedDatesUpToToday = loggedDates,
                )
            }

            val goalAndWeightFlow = combine(
                goalRepository.observeGoalsUpTo(endDateIso).distinctUntilChanged(),
                weightRepository.observeWeightsInRange(seededWeightStartIso, endDateIso)
                    .distinctUntilChanged(),
            ) { goals, weights ->
                GoalAndWeightInputs(
                    goalsUpToEnd = goals,
                    weightsSeededInRange = weights,
                )
            }

            combine(diaryInputsFlow, goalAndWeightFlow) { diaryInputs, goalAndWeight ->
                val snapshot = calculateStatisticsSnapshotUseCase(
                    today = today,
                    timeframe = timeframe,
                    windowOffset = safeOffset,
                    dailySummaries = diaryInputs.dailySummaries,
                    goalsUpToEnd = goalAndWeight.goalsUpToEnd,
                    weightsSeededInRange = goalAndWeight.weightsSeededInRange,
                    mealTotals = diaryInputs.mealTotals,
                    topFoods = diaryInputs.topFoods,
                    loggedDatesUpToToday = diaryInputs.loggedDatesUpToToday,
                )
                StatisticsUiState(
                    isLoading = false,
                    timeframe = timeframe,
                    windowOffset = safeOffset,
                    snapshot = snapshot,
                )
            }
        }
        .flowOn(Dispatchers.Default)
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = StatisticsUiState(),
        )

    fun selectTimeframe(timeframe: StatisticsTimeframe) {
        savedStateHandle[STATS_TIMEFRAME_KEY] = timeframe.name
    }

    fun previousWindow() {
        val today = todayProvider()
        val timeframe = parseTimeframe(
            savedStateHandle.get<String>(STATS_TIMEFRAME_KEY) ?: StatisticsTimeframe.WEEK.name,
        )
        val raw = savedStateHandle.get<Int>(STATS_WINDOW_OFFSET_KEY) ?: 0
        val clamped = CalculateStatisticsSnapshotUseCase.clampWindowOffset(
            today = today,
            timeframe = timeframe,
            windowOffset = raw,
        )
        val minOffset = CalculateStatisticsSnapshotUseCase.minWindowOffset(
            today = today,
            timeframe = timeframe,
        )
        savedStateHandle[STATS_WINDOW_OFFSET_KEY] = (clamped - 1).coerceAtLeast(minOffset)
    }

    fun nextWindow() {
        val today = todayProvider()
        val timeframe = parseTimeframe(
            savedStateHandle.get<String>(STATS_TIMEFRAME_KEY) ?: StatisticsTimeframe.WEEK.name,
        )
        val raw = savedStateHandle.get<Int>(STATS_WINDOW_OFFSET_KEY) ?: 0
        val clamped = CalculateStatisticsSnapshotUseCase.clampWindowOffset(
            today = today,
            timeframe = timeframe,
            windowOffset = raw,
        )
        savedStateHandle[STATS_WINDOW_OFFSET_KEY] = (clamped + 1).coerceAtMost(0)
    }

    fun resetToCurrentWindow() {
        savedStateHandle[STATS_WINDOW_OFFSET_KEY] = 0
    }

    private fun parseTimeframe(raw: String): StatisticsTimeframe =
        runCatching { StatisticsTimeframe.valueOf(raw) }
            .getOrDefault(StatisticsTimeframe.WEEK)

    companion object {
        const val STATS_TIMEFRAME_KEY = "stats_timeframe"
        const val STATS_WINDOW_OFFSET_KEY = "stats_window_offset"

        fun factory(
            diaryRepository: DiaryRepository,
            goalRepository: GoalRepository,
            weightRepository: WeightRepository,
            calculateStatisticsSnapshotUseCase: CalculateStatisticsSnapshotUseCase =
                CalculateStatisticsSnapshotUseCase(),
            todayProvider: () -> LocalDate = LocalDate::now,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(
                modelClass: Class<T>,
                extras: CreationExtras,
            ): T {
                require(modelClass.isAssignableFrom(StatisticsViewModel::class.java)) {
                    "Unknown ViewModel class: ${modelClass.name}"
                }
                val savedStateHandle = extras.createSavedStateHandle()
                return StatisticsViewModel(
                    savedStateHandle = savedStateHandle,
                    diaryRepository = diaryRepository,
                    goalRepository = goalRepository,
                    weightRepository = weightRepository,
                    calculateStatisticsSnapshotUseCase = calculateStatisticsSnapshotUseCase,
                    todayProvider = todayProvider,
                ) as T
            }
        }
    }
}
