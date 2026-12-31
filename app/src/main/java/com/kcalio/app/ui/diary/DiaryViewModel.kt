package com.kcalio.app.ui.diary

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import com.kcalio.app.data.local.isSqliteException
import com.kcalio.app.data.local.preferences.UserPreferencesStore
import com.kcalio.app.data.repository.CustomFoodRepository
import com.kcalio.app.data.repository.DiaryRepository
import com.kcalio.app.data.repository.GoalRepository
import com.kcalio.app.data.repository.WeightRepository
import com.kcalio.app.domain.model.ActiveGoal
import com.kcalio.app.domain.model.AiRoutingMode
import com.kcalio.app.domain.model.CustomFoodItem
import com.kcalio.app.domain.model.DailyNutritionSummary
import com.kcalio.app.domain.model.FoodLogEntry
import com.kcalio.app.domain.model.FoodPortion
import com.kcalio.app.domain.model.GoalCalculationInput
import com.kcalio.app.domain.model.GoalCalculationResult
import com.kcalio.app.domain.model.GoalValidationError
import com.kcalio.app.domain.model.LoggedDaySummary
import com.kcalio.app.domain.model.MealSlot
import com.kcalio.app.domain.model.PortionFormatter
import com.kcalio.app.domain.model.PortionUnitNormalizer
import com.kcalio.app.domain.model.UserProfilePreferences
import com.kcalio.app.domain.model.WeightLogEntry
import com.kcalio.app.domain.model.WeightRollingAverage
import com.kcalio.app.domain.model.legacyServingToPortions
import com.kcalio.app.domain.usecase.CalculateGoalPlanUseCase
import com.kcalio.app.domain.usecase.SaveGoalPlanUseCase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.roundToInt

data class DiaryEntryDisplay(
    val kcalLabel: String,
    val portionLabel: String?,
)

internal fun formatMealSlotMetaLabel(
    entryCount: Int,
    proteinG: Double,
    carbsG: Double,
    fatG: Double,
): String {
    val countLabel = if (entryCount == 1) "1 item" else "$entryCount items"
    val nbsp = '\u00A0'
    return "$countLabel · P${nbsp}${proteinG.roundToInt()}g · C${nbsp}${carbsG.roundToInt()}g · F${nbsp}${fatG.roundToInt()}g"
}

data class MealSlotSection(
    val mealSlot: MealSlot,
    val entries: List<FoodLogEntry>,
    val totalKcal: Double,
    val totalProteinG: Double,
    val totalCarbsG: Double,
    val totalFatG: Double,
    val slotKcalLabel: String = "${totalKcal.roundToInt()} kcal",
    val metaLabel: String = formatMealSlotMetaLabel(
        entryCount = entries.size,
        proteinG = totalProteinG,
        carbsG = totalCarbsG,
        fatG = totalFatG,
    ),
    val entryDisplays: List<DiaryEntryDisplay> = emptyList(),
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
    val selectedDateWeight: WeightLogEntry? = null,
    val latestWeightAsOfDate: WeightLogEntry? = null,
    val sevenDayWeightAverage: WeightRollingAverage? = null,
    val isCopyingYesterday: Boolean = false,
    val isAiEnabled: Boolean = true,
    val todayActiveGoal: ActiveGoal? = null,
    val profilePreferences: UserProfilePreferences = UserProfilePreferences(),
    val latestWeightAsOfTodayKg: Double? = null,
    val loggedDaySummaries: Map<String, LoggedDaySummary> = emptyMap(),
)

class DiaryViewModel(
    private val savedStateHandle: SavedStateHandle,
    private val diaryRepository: DiaryRepository,
    private val customFoodRepository: CustomFoodRepository,
    private val goalRepository: GoalRepository,
    private val todayProvider: () -> LocalDate = LocalDate::now,
    private val weightRepository: WeightRepository? = null,
    private val userPreferencesStore: UserPreferencesStore? = null,
    private val saveGoalPlanUseCase: SaveGoalPlanUseCase? = null,
    private val onDeviceNanoSupported: Boolean = true,
) : ViewModel() {

    private val initialDate: LocalDate = todayProvider()

    val selectedDateIso: StateFlow<String> = savedStateHandle.getStateFlow(
        key = SELECTED_DATE_KEY,
        initialValue = initialDate.toString(),
    )

    private val customFoodSearchQuery = MutableStateFlow("")
    private val snackbarEvent = MutableStateFlow<DiarySnackbarEvent?>(null)
    private val isCopyingYesterdayFlow = MutableStateFlow(false)
    private val snackbarIdGenerator = AtomicLong(0L)

    private data class DateSnapshot(
        val dateIso: String,
        val parsedDate: LocalDate,
        val summary: DailyNutritionSummary,
        val mealSlotSections: List<MealSlotSection>,
        val activeGoal: ActiveGoal?,
        val selectedDateWeight: WeightLogEntry?,
        val latestWeightAsOfDate: WeightLogEntry?,
        val sevenDayWeightAverage: WeightRollingAverage?,
    )

    @OptIn(ExperimentalCoroutinesApi::class)
    private val dateDataFlow = selectedDateIso.flatMapLatest { dateIso ->
        val selectedWeightFlow = weightRepository?.observeWeightForDate(dateIso) ?: flowOf(null)
        val latestWeightFlow = weightRepository?.observeLatestWeightAsOf(dateIso) ?: flowOf(null)
        val sevenDayAvgFlow = weightRepository?.observeSevenDayRollingAverage(dateIso) ?: flowOf(null)

        combine(
            diaryRepository.observeLogsForDate(dateIso).distinctUntilChanged(),
            goalRepository.observeActiveGoal(dateIso).distinctUntilChanged(),
            selectedWeightFlow.distinctUntilChanged(),
            latestWeightFlow.distinctUntilChanged(),
            sevenDayAvgFlow.distinctUntilChanged(),
        ) { logs, activeGoal, selectedWeight, latestWeight, rollingAverage ->
            var totalKcal = 0.0
            var totalProtein = 0.0
            var totalCarbs = 0.0
            var totalFat = 0.0
            val groupedBySlot = HashMap<MealSlot, MutableList<FoodLogEntry>>(4)
            for (i in logs.indices) {
                val entry = logs[i]
                totalKcal += entry.kcal
                totalProtein += entry.proteinG
                totalCarbs += entry.carbsG
                totalFat += entry.fatG
                groupedBySlot.getOrPut(entry.mealSlot) { ArrayList() }.add(entry)
            }
            val summary = DailyNutritionSummary(
                dateIso = dateIso,
                totalKcal = totalKcal,
                totalProteinG = totalProtein,
                totalCarbsG = totalCarbs,
                totalFatG = totalFat,
                entryCount = logs.size,
            )
            // Compute mealSlotSections here so snackbar/search/preference emissions preserve
            // identical MealSlotSection + List instances (===) for Strong Skipping in LazyColumn.
            val sections = MealSlot.entries.map { slot ->
                val slotEntries = groupedBySlot[slot] ?: emptyList()
                var slotKcal = 0.0
                var slotP = 0.0
                var slotC = 0.0
                var slotF = 0.0
                val entryDisplays = if (slotEntries.isEmpty()) {
                    emptyList()
                } else {
                    ArrayList<DiaryEntryDisplay>(slotEntries.size)
                }
                for (i in slotEntries.indices) {
                    val e = slotEntries[i]
                    slotKcal += e.kcal
                    slotP += e.proteinG
                    slotC += e.carbsG
                    slotF += e.fatG
                    (entryDisplays as ArrayList<DiaryEntryDisplay>).add(
                        DiaryEntryDisplay(
                            kcalLabel = "${e.kcal.roundToInt()} kcal",
                            portionLabel = PortionFormatter.formatDiaryPortion(
                                grams = e.grams,
                                portionQuantity = e.portionQuantity,
                                portionUnit = e.portionUnit,
                            ),
                        ),
                    )
                }
                MealSlotSection(
                    mealSlot = slot,
                    entries = slotEntries,
                    totalKcal = slotKcal,
                    totalProteinG = slotP,
                    totalCarbsG = slotC,
                    totalFatG = slotF,
                    slotKcalLabel = "${slotKcal.roundToInt()} kcal",
                    metaLabel = formatMealSlotMetaLabel(
                        entryCount = slotEntries.size,
                        proteinG = slotP,
                        carbsG = slotC,
                        fatG = slotF,
                    ),
                    entryDisplays = entryDisplays,
                )
            }
            DateSnapshot(
                dateIso = dateIso,
                parsedDate = LocalDate.parse(dateIso),
                summary = summary,
                mealSlotSections = sections,
                activeGoal = activeGoal,
                selectedDateWeight = selectedWeight,
                latestWeightAsOfDate = latestWeight,
                sevenDayWeightAverage = rollingAverage,
            )
        }
    }.flowOn(Dispatchers.Default).distinctUntilChanged()

    @OptIn(ExperimentalCoroutinesApi::class)
    private val customFoodsFlow = combine(
        customFoodRepository.observeActiveCustomFoods().distinctUntilChanged(),
        customFoodSearchQuery,
    ) { activeFoods, query ->
        activeFoods to query
    }.mapLatest { (activeFoods, query) ->
        val filtered = if (query.isBlank()) {
            activeFoods
        } else {
            try {
                customFoodRepository.searchCustomFoods(query)
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                if (t.isSqliteException()) emptyList() else throw t
            }
        }
        Triple(activeFoods, query, filtered)
    }.distinctUntilChanged()

    private data class GlobalPreferencesSnapshot(
        val isAiEnabled: Boolean,
        val todayActiveGoal: ActiveGoal?,
        val profilePreferences: UserProfilePreferences,
        val latestWeightAsOfTodayKg: Double?,
        val loggedDaySummaries: Map<String, LoggedDaySummary>,
    )

    private val globalPreferencesFlow = combine(
        userPreferencesStore?.aiPreferences
            ?.map { it.effectiveRoutingMode(onDeviceNanoSupported) != AiRoutingMode.DISABLED }
            ?.distinctUntilChanged()
            ?: flowOf(true),
        goalRepository.observeActiveGoal(initialDate.toString()).distinctUntilChanged(),
        userPreferencesStore?.profilePreferences?.distinctUntilChanged()
            ?: flowOf(UserProfilePreferences()),
        weightRepository?.observeLatestWeightAsOf(initialDate.toString())
            ?.map { it?.weightKg }
            ?.distinctUntilChanged()
            ?: flowOf(null),
        diaryRepository.observeLoggedDaySummaries().distinctUntilChanged(),
    ) { aiEnabled, todayGoal, profilePrefs, latestTodayWeightKg, loggedDays ->
        GlobalPreferencesSnapshot(
            isAiEnabled = aiEnabled,
            todayActiveGoal = todayGoal,
            profilePreferences = profilePrefs,
            latestWeightAsOfTodayKg = latestTodayWeightKg,
            loggedDaySummaries = loggedDays,
        )
    }.distinctUntilChanged()

    val uiState: StateFlow<DiaryUiState> = combine(
        dateDataFlow,
        customFoodsFlow,
        snackbarEvent,
        isCopyingYesterdayFlow,
        globalPreferencesFlow,
    ) { snapshot, (activeFoods, query, searchResults), currentSnackbar, copyingYesterday, globalPrefs ->
        val today = todayProvider()
        DiaryUiState(
            selectedDateIso = snapshot.dateIso,
            selectedDate = snapshot.parsedDate,
            todayIso = today.toString(),
            isToday = snapshot.parsedDate == today,
            summary = snapshot.summary,
            activeGoal = snapshot.activeGoal,
            mealSlotSections = snapshot.mealSlotSections,
            customFoods = activeFoods,
            customFoodSearchQuery = query,
            customFoodSearchResults = searchResults,
            snackbarEvent = currentSnackbar,
            isLoading = false,
            selectedDateWeight = snapshot.selectedDateWeight,
            latestWeightAsOfDate = snapshot.latestWeightAsOfDate,
            sevenDayWeightAverage = snapshot.sevenDayWeightAverage,
            isCopyingYesterday = copyingYesterday,
            isAiEnabled = globalPrefs.isAiEnabled,
            todayActiveGoal = globalPrefs.todayActiveGoal,
            profilePreferences = globalPrefs.profilePreferences,
            latestWeightAsOfTodayKg = globalPrefs.latestWeightAsOfTodayKg,
            loggedDaySummaries = globalPrefs.loggedDaySummaries,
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

    fun copyYesterdayLogs() {
        if (isCopyingYesterdayFlow.value) return
        val targetDate = LocalDate.parse(selectedDateIso.value)
        isCopyingYesterdayFlow.value = true
        viewModelScope.launch {
            try {
                val copiedCount = diaryRepository.copyYesterdayLogs(targetDate)
                val message = when (copiedCount) {
                    0 -> "Nothing logged yesterday to copy"
                    1 -> "Copied 1 entry from yesterday"
                    else -> "Copied $copiedCount entries from yesterday"
                }
                emitSnackbar(message)
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                emitSnackbar(e.message ?: "Could not copy yesterday's entries")
            } finally {
                isCopyingYesterdayFlow.value = false
            }
        }
    }

    fun upsertWeight(weightKg: Double) {
        val repo = weightRepository ?: return
        val targetDate = LocalDate.parse(selectedDateIso.value)
        viewModelScope.launch {
            try {
                repo.upsertWeight(date = targetDate, weightKg = weightKg)
                emitSnackbar("Saved weight ${String.format(Locale.US, "%.1f", weightKg)} kg")
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                emitSnackbar(e.message ?: "Could not save weight")
            }
        }
    }

    fun softDeleteWeight() {
        val repo = weightRepository ?: return
        val targetDate = LocalDate.parse(selectedDateIso.value)
        viewModelScope.launch {
            try {
                val deletedRows = repo.softDeleteWeight(date = targetDate)
                if (deletedRows > 0) {
                    emitSnackbar("Weight entry removed")
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                emitSnackbar(e.message ?: "Could not remove weight entry")
            }
        }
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
        portionQuantity: Double? = null,
        portionUnit: String? = null,
    ) {
        val targetDate = LocalDate.parse(selectedDateIso.value)
        val (normalizedQty, normalizedUnit) = normalizeOptionalPortion(portionQuantity, portionUnit)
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
                    portionQuantity = normalizedQty,
                    portionUnit = normalizedUnit,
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
        portions: List<FoodPortion> = emptyList(),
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
                    portions = portions,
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

    @Deprecated("Use createCustomFood with portions: List<FoodPortion>")
    fun createCustomFood(
        name: String,
        brand: String = "",
        kcalPer100g: Double,
        proteinPer100g: Double,
        carbsPer100g: Double,
        fatPer100g: Double,
        defaultServingLabel: String,
        defaultServingGrams: Double,
        isFavorite: Boolean = false,
    ) {
        createCustomFood(
            name = name,
            brand = brand,
            kcalPer100g = kcalPer100g,
            proteinPer100g = proteinPer100g,
            carbsPer100g = carbsPer100g,
            fatPer100g = fatPer100g,
            portions = legacyServingToPortions(
                defaultServingLabel = defaultServingLabel.trim().ifEmpty { "100g" },
                defaultServingGrams = defaultServingGrams,
            ),
            isFavorite = isFavorite,
        )
    }

    fun logCustomFood(
        customFoodId: Long,
        mealSlot: MealSlot,
        grams: Double,
        notes: String = "",
        portionQuantity: Double? = null,
        portionUnit: String? = null,
    ) {
        val targetDate = LocalDate.parse(selectedDateIso.value)
        val (normalizedQty, normalizedUnit) = normalizeOptionalPortion(portionQuantity, portionUnit)
        viewModelScope.launch {
            try {
                diaryRepository.logCustomFood(
                    date = targetDate,
                    mealSlot = mealSlot,
                    customFoodId = customFoodId,
                    grams = grams,
                    notes = notes.trim(),
                    portionQuantity = normalizedQty,
                    portionUnit = normalizedUnit,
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
        portions: List<FoodPortion> = emptyList(),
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
                    portions = portions,
                )
                emitSnackbar("Updated $trimmedName")
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                emitSnackbar(e.message ?: "Could not update custom food")
            }
        }
    }

    @Deprecated("Use updateCustomFood with portions: List<FoodPortion>")
    fun updateCustomFood(
        id: Long,
        name: String,
        brand: String = "",
        kcalPer100g: Double,
        proteinPer100g: Double,
        carbsPer100g: Double,
        fatPer100g: Double,
        defaultServingLabel: String,
        defaultServingGrams: Double,
    ) {
        updateCustomFood(
            id = id,
            name = name,
            brand = brand,
            kcalPer100g = kcalPer100g,
            proteinPer100g = proteinPer100g,
            carbsPer100g = carbsPer100g,
            fatPer100g = fatPer100g,
            portions = legacyServingToPortions(
                defaultServingLabel = defaultServingLabel.trim().ifEmpty { "100g" },
                defaultServingGrams = defaultServingGrams,
            ),
        )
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

    fun saveGoalPlan(input: GoalCalculationInput) {
        viewModelScope.launch {
            try {
                val resolvedUseCase = saveGoalPlanUseCase ?: run {
                    val wRepo = weightRepository
                    val prefs = userPreferencesStore
                    if (wRepo != null && prefs != null) {
                        SaveGoalPlanUseCase(
                            calculateGoalPlanUseCase = CalculateGoalPlanUseCase(),
                            goalRepository = goalRepository,
                            weightRepository = wRepo,
                            userPreferencesStore = prefs,
                        )
                    } else {
                        null
                    }
                }
                val result = if (resolvedUseCase != null) {
                    resolvedUseCase(input)
                } else {
                    val calculated = CalculateGoalPlanUseCase()(input)
                    if (calculated is GoalCalculationResult.Success) {
                        goalRepository.saveGoalPlan(calculated.plan)
                    }
                    calculated
                }
                when (result) {
                    is GoalCalculationResult.Success -> {
                        emitSnackbar("Daily goal saved: ${result.plan.kcalTarget} kcal/day")
                    }

                    is GoalCalculationResult.Invalid -> {
                        val message = when (val err = result.error) {
                            is GoalValidationError.NonPositiveCalorieTarget ->
                                "Calculated target (${err.computedKcal} kcal/day) must be above 0"
                            GoalValidationError.InvalidBodyMetrics ->
                                "Enter valid age, weight, and height values"
                            GoalValidationError.InvalidTimeframeParameters ->
                                "Enter a valid weight change and timeframe"
                            GoalValidationError.InvalidMacros ->
                                "Enter valid non-negative macro targets"
                        }
                        emitSnackbar(message)
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                emitSnackbar(e.message ?: "Could not save daily goal")
            }
        }
    }

    fun consumeSnackbarEvent(eventId: Long) {
        if (snackbarEvent.value?.id == eventId) {
            snackbarEvent.value = null
        }
    }

    private fun normalizeOptionalPortion(
        portionQuantity: Double?,
        portionUnit: String?,
    ): Pair<Double?, String?> {
        if (portionUnit != null && PortionUnitNormalizer.isGramUnit(portionUnit)) {
            return null to null
        }
        return portionQuantity to portionUnit?.trim()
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
            weightRepository: WeightRepository? = null,
            userPreferencesStore: UserPreferencesStore? = null,
            saveGoalPlanUseCase: SaveGoalPlanUseCase? = null,
            onDeviceNanoSupported: Boolean = true,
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
                    weightRepository = weightRepository,
                    userPreferencesStore = userPreferencesStore,
                    saveGoalPlanUseCase = saveGoalPlanUseCase,
                    onDeviceNanoSupported = onDeviceNanoSupported,
                ) as T
            }
        }
    }
}
