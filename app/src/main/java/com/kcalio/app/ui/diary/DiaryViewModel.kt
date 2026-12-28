package com.kcalio.app.ui.diary

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import com.kcalio.app.data.repository.CustomFoodRepository
import com.kcalio.app.data.repository.DiaryRepository
import com.kcalio.app.data.repository.GoalRepository
import com.kcalio.app.domain.model.ActiveGoal
import com.kcalio.app.domain.model.CustomFoodItem
import com.kcalio.app.domain.model.DailyNutritionSummary
import com.kcalio.app.domain.model.FoodLogEntry
import com.kcalio.app.domain.model.MealSlot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicLong

data class MealSlotSection(
    val mealSlot: MealSlot,
    val entries: List<FoodLogEntry>,
    val totalKcal: Double,
    val totalProteinG: Double,
    val totalCarbsG: Double,
    val totalFatG: Double,
)

data class DiarySnackbarEvent(
    val id: Long,
    val message: String,
    val undoLogId: Long? = null,
)

data class DiaryUiState(
    val selectedDateIso: String,
    val selectedDate: LocalDate,
    val todayIso: String,
    val isToday: Boolean,
    val summary: DailyNutritionSummary,
    val activeGoal: ActiveGoal? = null,
    val mealSlotSections: List<MealSlotSection>,
    val customFoods: List<CustomFoodItem> = emptyList(),
    val customFoodSearchQuery: String = "",
    val customFoodSearchResults: List<CustomFoodItem> = emptyList(),
    val snackbarEvent: DiarySnackbarEvent? = null,
    val isLoading: Boolean = true,
)

class DiaryViewModel(
    private val savedStateHandle: SavedStateHandle,
    private val diaryRepository: DiaryRepository,
    private val customFoodRepository: CustomFoodRepository,
    private val goalRepository: GoalRepository,
    private val todayProvider: () -> LocalDate = LocalDate::now,
) : ViewModel() {

    private val initialDate: LocalDate = todayProvider()

    val selectedDateIso: StateFlow<String> = savedStateHandle.getStateFlow(
        key = SELECTED_DATE_KEY,
        initialValue = initialDate.toString(),
    )

    private val customFoodSearchQuery = MutableStateFlow("")
    private val snackbarEvent = MutableStateFlow<DiarySnackbarEvent?>(null)
    private val snackbarIdGenerator = AtomicLong(0L)

    private data class DateSnapshot(
        val dateIso: String,
        val logs: List<FoodLogEntry>,
        val summary: DailyNutritionSummary,
        val activeGoal: ActiveGoal?,
    )

    @OptIn(ExperimentalCoroutinesApi::class)
    private val dateDataFlow = selectedDateIso.flatMapLatest { dateIso ->
        combine(
            diaryRepository.observeLogsForDate(dateIso),
            goalRepository.observeActiveGoal(dateIso),
        ) { logs, activeGoal ->
            val summary = DailyNutritionSummary(
                dateIso = dateIso,
                totalKcal = logs.sumOf { it.kcal },
                totalProteinG = logs.sumOf { it.proteinG },
                totalCarbsG = logs.sumOf { it.carbsG },
                totalFatG = logs.sumOf { it.fatG },
                entryCount = logs.size,
            )
            DateSnapshot(
                dateIso = dateIso,
                logs = logs,
                summary = summary,
                activeGoal = activeGoal,
            )
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private val customFoodsFlow = combine(
        customFoodRepository.observeActiveCustomFoods(),
        customFoodSearchQuery,
    ) { activeFoods, query ->
        activeFoods to query
    }.mapLatest { (activeFoods, query) ->
        val filtered = if (query.isBlank()) {
            activeFoods
        } else {
            customFoodRepository.searchCustomFoods(query)
        }
        Triple(activeFoods, query, filtered)
    }

    val uiState: StateFlow<DiaryUiState> = combine(
        dateDataFlow,
        customFoodsFlow,
        snackbarEvent,
    ) { snapshot, (activeFoods, query, searchResults), currentSnackbar ->
        val dateIso = snapshot.dateIso
        val parsedDate = LocalDate.parse(dateIso)
        val today = todayProvider()
        val groupedBySlot = snapshot.logs.groupBy { it.mealSlot }
        val sections = MealSlot.entries.map { slot ->
            val slotEntries = groupedBySlot[slot].orEmpty()
            MealSlotSection(
                mealSlot = slot,
                entries = slotEntries,
                totalKcal = slotEntries.sumOf { it.kcal },
                totalProteinG = slotEntries.sumOf { it.proteinG },
                totalCarbsG = slotEntries.sumOf { it.carbsG },
                totalFatG = slotEntries.sumOf { it.fatG },
            )
        }
        DiaryUiState(
            selectedDateIso = dateIso,
            selectedDate = parsedDate,
            todayIso = today.toString(),
            isToday = parsedDate == today,
            summary = snapshot.summary,
            activeGoal = snapshot.activeGoal,
            mealSlotSections = sections,
            customFoods = activeFoods,
            customFoodSearchQuery = query,
            customFoodSearchResults = searchResults,
            snackbarEvent = currentSnackbar,
            isLoading = false,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = DiaryUiState(
            selectedDateIso = selectedDateIso.value,
            selectedDate = LocalDate.parse(selectedDateIso.value),
            todayIso = initialDate.toString(),
            isToday = LocalDate.parse(selectedDateIso.value) == initialDate,
            summary = DailyNutritionSummary(dateIso = selectedDateIso.value),
            mealSlotSections = MealSlot.entries.map { slot ->
                MealSlotSection(
                    mealSlot = slot,
                    entries = emptyList(),
                    totalKcal = 0.0,
                    totalProteinG = 0.0,
                    totalCarbsG = 0.0,
                    totalFatG = 0.0,
                )
            },
            isLoading = true,
        ),
    )

    fun selectDate(date: LocalDate) {
        savedStateHandle[SELECTED_DATE_KEY] = date.toString()
    }

    fun previousDay() {
        val current = LocalDate.parse(selectedDateIso.value)
        savedStateHandle[SELECTED_DATE_KEY] = current.minusDays(1).toString()
    }

    fun nextDay() {
        val current = LocalDate.parse(selectedDateIso.value)
        savedStateHandle[SELECTED_DATE_KEY] = current.plusDays(1).toString()
    }

    fun goToToday() {
        savedStateHandle[SELECTED_DATE_KEY] = todayProvider().toString()
    }

    fun updateCustomFoodSearchQuery(query: String) {
        customFoodSearchQuery.value = query
    }

    fun logQuickAdd(
        mealSlot: MealSlot,
        foodName: String,
        kcal: Double,
        proteinG: Double,
        carbsG: Double,
        fatG: Double,
        grams: Double = 0.0,
        notes: String = "",
    ) {
        val targetDate = LocalDate.parse(selectedDateIso.value)
        viewModelScope.launch {
            try {
                val trimmedName = foodName.trim()
                diaryRepository.logQuickAdd(
                    date = targetDate,
                    mealSlot = mealSlot,
                    foodName = trimmedName,
                    kcal = kcal,
                    proteinG = proteinG,
                    carbsG = carbsG,
                    fatG = fatG,
                    grams = grams,
                    notes = notes.trim(),
                )
                emitSnackbar("Added $trimmedName to ${mealSlot.displayName}")
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                emitSnackbar(e.message ?: "Could not add food entry")
            }
        }
    }

    fun createCustomFood(
        name: String,
        brand: String = "",
        kcalPer100g: Double,
        proteinPer100g: Double,
        carbsPer100g: Double,
        fatPer100g: Double,
        defaultServingLabel: String = "100g",
        defaultServingGrams: Double = 100.0,
        isFavorite: Boolean = false,
    ) {
        viewModelScope.launch {
            try {
                val trimmedName = name.trim()
                customFoodRepository.createCustomFood(
                    name = trimmedName,
                    brand = brand.trim(),
                    kcalPer100g = kcalPer100g,
                    proteinPer100g = proteinPer100g,
                    carbsPer100g = carbsPer100g,
                    fatPer100g = fatPer100g,
                    defaultServingLabel = defaultServingLabel.trim().ifEmpty { "100g" },
                    defaultServingGrams = defaultServingGrams,
                    isFavorite = isFavorite,
                )
                emitSnackbar("Saved custom food $trimmedName")
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                emitSnackbar(e.message ?: "Could not save custom food")
            }
        }
    }

    fun logCustomFood(
        customFoodId: Long,
        mealSlot: MealSlot,
        grams: Double,
        notes: String = "",
    ) {
        val targetDate = LocalDate.parse(selectedDateIso.value)
        viewModelScope.launch {
            try {
                diaryRepository.logCustomFood(
                    date = targetDate,
                    mealSlot = mealSlot,
                    customFoodId = customFoodId,
                    grams = grams,
                    notes = notes.trim(),
                )
                emitSnackbar("Logged to ${mealSlot.displayName}")
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                emitSnackbar(e.message ?: "Could not log custom food")
            }
        }
    }

    fun updateCustomFood(
        id: Long,
        name: String,
        brand: String = "",
        kcalPer100g: Double,
        proteinPer100g: Double,
        carbsPer100g: Double,
        fatPer100g: Double,
        defaultServingLabel: String = "100g",
        defaultServingGrams: Double = 100.0,
    ) {
        viewModelScope.launch {
            try {
                val trimmedName = name.trim()
                customFoodRepository.updateCustomFood(
                    id = id,
                    name = trimmedName,
                    brand = brand.trim(),
                    kcalPer100g = kcalPer100g,
                    proteinPer100g = proteinPer100g,
                    carbsPer100g = carbsPer100g,
                    fatPer100g = fatPer100g,
                    defaultServingLabel = defaultServingLabel.trim().ifEmpty { "100g" },
                    defaultServingGrams = defaultServingGrams,
                )
                emitSnackbar("Updated $trimmedName")
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                emitSnackbar(e.message ?: "Could not update custom food")
            }
        }
    }

    fun softDeleteCustomFood(id: Long) {
        viewModelScope.launch {
            try {
                customFoodRepository.softDeleteCustomFood(id)
                emitSnackbar("Custom food archived")
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                emitSnackbar(e.message ?: "Could not archive custom food")
            }
        }
    }

    fun hardDeleteCustomFood(id: Long) {
        viewModelScope.launch {
            try {
                customFoodRepository.hardDeleteCustomFood(id)
                emitSnackbar("Custom food deleted")
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                emitSnackbar(e.message ?: "Could not delete custom food")
            }
        }
    }

    fun toggleCustomFoodFavorite(id: Long, isFavorite: Boolean) {
        viewModelScope.launch {
            try {
                customFoodRepository.setFavorite(id = id, isFavorite = isFavorite)
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                emitSnackbar(e.message ?: "Could not update favorite")
            }
        }
    }

    fun softDeleteFoodLog(logId: Long) {
        viewModelScope.launch {
            try {
                diaryRepository.softDeleteLog(logId)
                emitSnackbar(message = "Entry deleted", undoLogId = logId)
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                emitSnackbar(e.message ?: "Could not delete entry")
            }
        }
    }

    fun undoSoftDeleteFoodLog(logId: Long) {
        viewModelScope.launch {
            try {
                diaryRepository.undoSoftDeleteLog(logId)
                if (snackbarEvent.value?.undoLogId == logId) {
                    snackbarEvent.value = null
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                emitSnackbar(e.message ?: "Could not restore entry")
            }
        }
    }

    fun consumeSnackbarEvent(eventId: Long) {
        if (snackbarEvent.value?.id == eventId) {
            snackbarEvent.value = null
        }
    }

    private fun emitSnackbar(message: String, undoLogId: Long? = null) {
        snackbarEvent.value = DiarySnackbarEvent(
            id = snackbarIdGenerator.incrementAndGet(),
            message = message,
            undoLogId = undoLogId,
        )
    }

    companion object {
        const val SELECTED_DATE_KEY = "selected_date_iso"

        fun factory(
            diaryRepository: DiaryRepository,
            customFoodRepository: CustomFoodRepository,
            goalRepository: GoalRepository,
            todayProvider: () -> LocalDate = LocalDate::now,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(
                modelClass: Class<T>,
                extras: CreationExtras,
            ): T {
                require(modelClass.isAssignableFrom(DiaryViewModel::class.java)) {
                    "Unknown ViewModel class: ${modelClass.name}"
                }
                val savedStateHandle = extras.createSavedStateHandle()
                return DiaryViewModel(
                    savedStateHandle = savedStateHandle,
                    diaryRepository = diaryRepository,
                    customFoodRepository = customFoodRepository,
                    goalRepository = goalRepository,
                    todayProvider = todayProvider,
                ) as T
            }
        }
    }
}
