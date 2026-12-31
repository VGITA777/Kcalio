package com.kcalio.app.ui.diary

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.sqlite.SQLiteException
import com.kcalio.app.cancelAndJoinScope
import com.kcalio.app.data.local.preferences.UserPreferencesStore
import com.kcalio.app.data.local.user.UserDatabase
import com.kcalio.app.data.local.user.UserDatabaseHolder
import com.kcalio.app.data.repository.CustomFoodRepository
import com.kcalio.app.data.repository.RoomCustomFoodRepository
import com.kcalio.app.data.repository.RoomDiaryRepository
import com.kcalio.app.data.repository.RoomGoalRepository
import com.kcalio.app.domain.model.AiRoutingMode
import com.kcalio.app.domain.model.AiSource
import com.kcalio.app.domain.model.CustomFoodItem
import com.kcalio.app.domain.model.FoodPortion
import com.kcalio.app.domain.model.GoalDirection
import com.kcalio.app.domain.model.GoalMode
import com.kcalio.app.domain.model.GoalPlan
import com.kcalio.app.domain.model.MealSlot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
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
import org.junit.rules.TemporaryFolder
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import java.io.File
import java.time.LocalDate
import kotlin.time.Duration.Companion.milliseconds

class DiaryViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val fixedToday: LocalDate = LocalDate.of(2026, 10, 15)

    @Test
    fun dateNavigation_andSavedStateHandlePersistence_surviveViewModelRecreation() = runBlocking {
        val db = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        val harness = createHarness(db)
        val savedStateHandle = SavedStateHandle()
        var vm1: DiaryViewModel? = null
        var vm2: DiaryViewModel? = null
        try {
            vm1 = DiaryViewModel(
                savedStateHandle = savedStateHandle,
                diaryRepository = harness.diaryRepo,
                customFoodRepository = harness.customFoodRepo,
                goalRepository = harness.goalRepo,
                todayProvider = { fixedToday },
            )

            val initial = vm1.awaitState { !it.isLoading }
            assertEquals("2026-10-15", initial.selectedDateIso)
            assertEquals(fixedToday, initial.selectedDate)
            assertEquals("2026-10-15", initial.todayIso)
            assertTrue(initial.isToday)

            vm1.previousDay()
            val prevState = vm1.awaitState { it.selectedDateIso == "2026-10-14" }
            assertFalse(prevState.isToday)

            vm1.nextDay()
            assertEquals("2026-10-15", vm1.awaitState { it.selectedDateIso == "2026-10-15" }.selectedDateIso)

            val customDate = LocalDate.of(2026, 10, 10)
            vm1.selectDate(customDate)
            val customState = vm1.awaitState { it.selectedDateIso == "2026-10-10" }
            assertFalse(customState.isToday)
            assertEquals("2026-10-10", savedStateHandle.get<String>(DiaryViewModel.SELECTED_DATE_KEY))

            // Recreate DiaryViewModel with the same SavedStateHandle (simulating process/config restoration)
            vm2 = DiaryViewModel(
                savedStateHandle = savedStateHandle,
                diaryRepository = harness.diaryRepo,
                customFoodRepository = harness.customFoodRepo,
                goalRepository = harness.goalRepo,
                todayProvider = { fixedToday },
            )
            val restored = vm2.awaitState { !it.isLoading }
            assertEquals("2026-10-10", restored.selectedDateIso)
            assertEquals(customDate, restored.selectedDate)
            assertFalse(restored.isToday)

            vm2.goToToday()
            val backToday = vm2.awaitState { it.selectedDateIso == "2026-10-15" }
            assertTrue(backToday.isToday)
        } finally {
            vm1?.cancelAndJoinScope()
            vm2?.cancelAndJoinScope()
            db.close()
        }
    }

    @Test
    fun quickAddLogging_aggregatesMealSlotSubtotalsAndDailySummary() = runBlocking {
        val db = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        val harness = createHarness(db)
        var vm: DiaryViewModel? = null
        try {
            vm = DiaryViewModel(
                savedStateHandle = SavedStateHandle(),
                diaryRepository = harness.diaryRepo,
                customFoodRepository = harness.customFoodRepo,
                goalRepository = harness.goalRepo,
                todayProvider = { fixedToday },
            )
            vm.awaitState { !it.isLoading }

            vm.logQuickAdd(MealSlot.BREAKFAST, "Oatmeal", 300.0, 10.0, 54.0, 5.0, grams = 80.0)
            vm.logQuickAdd(MealSlot.BREAKFAST, "Latte", 120.0, 6.0, 12.0, 4.5)
            vm.logQuickAdd(MealSlot.LUNCH, "Chicken Wrap", 480.0, 38.0, 42.0, 16.0)
            vm.logQuickAdd(MealSlot.DINNER, "Salmon Bowl", 650.0, 42.0, 58.0, 24.0)
            vm.logQuickAdd(MealSlot.SNACKS, "Apple", 95.0, 0.5, 25.0, 0.3)

            val state = vm.awaitState {
                it.summary.entryCount == 5 &&
                    it.mealSlotSections.sumOf { section -> section.entries.size } == 5
            }
            assertEquals(1645.0, state.summary.totalKcal, 1e-6)
            assertEquals(96.5, state.summary.totalProteinG, 1e-6)
            assertEquals(191.0, state.summary.totalCarbsG, 1e-6)
            assertEquals(49.8, state.summary.totalFatG, 1e-6)

            val bySlot = state.mealSlotSections.associateBy { it.mealSlot }
            val breakfast = bySlot.getValue(MealSlot.BREAKFAST)
            assertEquals(listOf("Oatmeal", "Latte"), breakfast.entries.map { it.foodName })
            assertEquals(420.0, breakfast.totalKcal, 1e-6)
            assertEquals(16.0, breakfast.totalProteinG, 1e-6)
            assertEquals(66.0, breakfast.totalCarbsG, 1e-6)
            assertEquals(9.5, breakfast.totalFatG, 1e-6)

            assertEquals(480.0, bySlot.getValue(MealSlot.LUNCH).totalKcal, 1e-6)
            assertEquals(650.0, bySlot.getValue(MealSlot.DINNER).totalKcal, 1e-6)
            assertEquals(95.0, bySlot.getValue(MealSlot.SNACKS).totalKcal, 1e-6)

            // Blank-name quick-add surfaces snackbar error without inserting or throwing
            state.snackbarEvent?.let { vm.consumeSnackbarEvent(it.id) }
            vm.awaitState { it.snackbarEvent == null }
            vm.logQuickAdd(
                mealSlot = MealSlot.DINNER,
                foodName = "   ",
                kcal = 100.0,
                proteinG = 5.0,
                carbsG = 10.0,
                fatG = 2.0,
            )
            val errState = vm.awaitState { it.snackbarEvent != null }
            assertEquals(5, errState.summary.entryCount)
            assertTrue(
                "Expected blank-name validation snackbar, got: ${errState.snackbarEvent!!.message}",
                errState.snackbarEvent!!.message.isNotBlank(),
            )
        } finally {
            vm?.cancelAndJoinScope()
            db.close()
        }
    }

    @Test
    fun customFoods_createSearchFavoriteLogAndSnapshotImmunity_reflectedInUiState() = runBlocking {
        val db = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        val harness = createHarness(db)
        var vm: DiaryViewModel? = null
        try {
            vm = DiaryViewModel(
                savedStateHandle = SavedStateHandle(),
                diaryRepository = harness.diaryRepo,
                customFoodRepository = harness.customFoodRepo,
                goalRepository = harness.goalRepo,
                todayProvider = { fixedToday },
            )
            vm.awaitState { !it.isLoading }

            vm.createCustomFood(
                name = "Skyr Plain",
                brand = "Icelandic",
                kcalPer100g = 63.0,
                proteinPer100g = 11.0,
                carbsPer100g = 4.0,
                fatPer100g = 0.2,
                portions = listOf(
                    FoodPortion(
                        unitLabel = "tub",
                        gramsPerUnit = 150.0,
                        defaultQuantity = 1.0,
                        sortOrder = 0,
                    ),
                    FoodPortion(
                        unitLabel = "tbsp",
                        gramsPerUnit = 15.0,
                        defaultQuantity = 2.0,
                        sortOrder = 1,
                    ),
                ),
            )
            vm.createCustomFood(
                name = "Almond Butter",
                brand = "Roasted",
                kcalPer100g = 614.0,
                proteinPer100g = 21.0,
                carbsPer100g = 19.0,
                fatPer100g = 56.0,
            )

            val createdState = vm.awaitState { it.customFoods.size == 2 }
            val skyr = createdState.customFoods.first { it.name == "Skyr Plain" }
            assertEquals(2, skyr.portions.size)
            assertEquals("tub", skyr.portions[0].unitLabel)
            assertEquals(150.0, skyr.defaultServingGrams, 1e-6)

            // Favorite toggle moves Almond Butter ahead of Skyr Plain
            val almond = createdState.customFoods.first { it.name == "Almond Butter" }
            vm.toggleCustomFoodFavorite(almond.id, true)
            val favState = vm.awaitState {
                it.customFoods.firstOrNull()?.id == almond.id && it.customFoods.first().isFavorite
            }
            assertTrue(favState.customFoods.first().isFavorite)

            // Search filtering
            vm.updateCustomFoodSearchQuery("skyr")
            val searchState = vm.awaitState {
                it.customFoodSearchQuery == "skyr" &&
                    it.customFoodSearchResults.map { f -> f.id } == listOf(skyr.id)
            }
            assertEquals(1, searchState.customFoodSearchResults.size)

            // Log 200g of Skyr Plain into SNACKS with canonical portion unit (plural normalization covered in dedicated test)
            vm.logCustomFood(
                customFoodId = skyr.id,
                mealSlot = MealSlot.SNACKS,
                grams = 200.0,
                portionQuantity = 1.33,
                portionUnit = "tub",
            )
            val loggedState = vm.awaitState {
                it.summary.entryCount == 1 &&
                    it.mealSlotSections.first { s -> s.mealSlot == MealSlot.SNACKS }.entries.size == 1
            }
            val loggedEntry = loggedState.mealSlotSections
                .first { it.mealSlot == MealSlot.SNACKS }
                .entries
                .single()
            assertEquals("Skyr Plain", loggedEntry.foodName)
            assertEquals(126.0, loggedEntry.kcal, 1e-6)
            assertEquals(22.0, loggedEntry.proteinG, 1e-6)
            assertEquals(1.33, loggedEntry.portionQuantity!!, 1e-6)
            assertEquals("tub", loggedEntry.portionUnit)
            assertEquals(AiSource.MANUAL, loggedEntry.aiSource)
            assertEquals(skyr.id, loggedEntry.customFoodId)

            // Edit custom food -> customFoods updates, logged entry & portion snapshot remain unchanged
            vm.updateCustomFood(
                id = skyr.id,
                name = "Chocolate Fudge",
                brand = "Dessert",
                kcalPer100g = 420.0,
                proteinPer100g = 4.0,
                carbsPer100g = 60.0,
                fatPer100g = 18.0,
                portions = listOf(
                    FoodPortion(
                        unitLabel = "square",
                        gramsPerUnit = 30.0,
                        defaultQuantity = 1.0,
                        sortOrder = 0,
                    ),
                ),
            )
            val editedState = vm.awaitState {
                it.customFoods.any { f -> f.id == skyr.id && f.name == "Chocolate Fudge" }
            }
            val editedSkyr = editedState.customFoods.first { it.id == skyr.id }
            assertEquals(listOf("square"), editedSkyr.portions.map { it.unitLabel })
            val afterEditEntry = editedState.mealSlotSections
                .first { it.mealSlot == MealSlot.SNACKS }
                .entries
                .single()
            assertEquals("Skyr Plain", afterEditEntry.foodName)
            assertEquals(126.0, afterEditEntry.kcal, 1e-6)
            assertEquals(22.0, afterEditEntry.proteinG, 1e-6)
            assertEquals(1.33, afterEditEntry.portionQuantity!!, 1e-6)
            assertEquals("tub", afterEditEntry.portionUnit)

            // Soft-delete custom food -> removed from customFoods, logged entry intact
            vm.softDeleteCustomFood(skyr.id)
            val softDeletedState = vm.awaitState { it.customFoods.none { f -> f.id == skyr.id } }
            val afterSoftDeleteEntry = softDeletedState.mealSlotSections
                .first { it.mealSlot == MealSlot.SNACKS }
                .entries
                .single()
            assertEquals("Skyr Plain", afterSoftDeleteEntry.foodName)
            assertEquals(126.0, afterSoftDeleteEntry.kcal, 1e-6)
            assertEquals("tub", afterSoftDeleteEntry.portionUnit)

            // Hard-delete custom food -> link cleared via CASCADE, logged entry snapshot intact
            vm.hardDeleteCustomFood(skyr.id)
            val hardDeletedState = vm.awaitState {
                val entry = it.mealSlotSections.first { s -> s.mealSlot == MealSlot.SNACKS }.entries.single()
                entry.customFoodId == null
            }
            val afterHardDeleteEntry = hardDeletedState.mealSlotSections
                .first { it.mealSlot == MealSlot.SNACKS }
                .entries
                .single()
            assertEquals("Skyr Plain", afterHardDeleteEntry.foodName)
            assertEquals(126.0, afterHardDeleteEntry.kcal, 1e-6)
            assertEquals(22.0, afterHardDeleteEntry.proteinG, 1e-6)
            assertEquals(1.33, afterHardDeleteEntry.portionQuantity!!, 1e-6)
            assertEquals("tub", afterHardDeleteEntry.portionUnit)
            assertEquals(126.0, hardDeletedState.summary.totalKcal, 1e-6)
        } finally {
            vm?.cancelAndJoinScope()
            db.close()
        }
    }

    @Test
    fun softDeleteAndUndoFoodLog_updateSummaryAndSnackbarEvent() = runBlocking {
        val db = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        val harness = createHarness(db)
        var vm: DiaryViewModel? = null
        try {
            vm = DiaryViewModel(
                savedStateHandle = SavedStateHandle(),
                diaryRepository = harness.diaryRepo,
                customFoodRepository = harness.customFoodRepo,
                goalRepository = harness.goalRepo,
                todayProvider = { fixedToday },
            )
            vm.awaitState { !it.isLoading }

            vm.logQuickAdd(MealSlot.LUNCH, "Turkey Sandwich", 410.0, 32.0, 44.0, 11.0)
            val added = vm.awaitState {
                it.summary.entryCount == 1 &&
                    it.mealSlotSections.first { s -> s.mealSlot == MealSlot.LUNCH }.entries.size == 1
            }
            val logId = added.mealSlotSections.first { it.mealSlot == MealSlot.LUNCH }.entries.single().id

            vm.softDeleteFoodLog(logId)
            val deleted = vm.awaitState {
                it.summary.entryCount == 0 &&
                    it.mealSlotSections.first { s -> s.mealSlot == MealSlot.LUNCH }.entries.isEmpty() &&
                    it.snackbarEvent?.undoLogId == logId
            }
            assertEquals(0.0, deleted.summary.totalKcal, 1e-6)
            assertNotNull(deleted.snackbarEvent)

            vm.undoSoftDeleteFoodLog(logId)
            val restored = vm.awaitState {
                it.summary.entryCount == 1 &&
                    it.mealSlotSections.first { s -> s.mealSlot == MealSlot.LUNCH }.entries.size == 1 &&
                    it.snackbarEvent == null
            }
            assertEquals(410.0, restored.summary.totalKcal, 1e-6)
            assertEquals(
                "Turkey Sandwich",
                restored.mealSlotSections.first { it.mealSlot == MealSlot.LUNCH }.entries.single().foodName,
            )

            // Also verify consumeSnackbarEvent clears non-undo snackbar
            vm.logQuickAdd(MealSlot.SNACKS, "Pear", 100.0, 0.5, 25.0, 0.2)
            val withSnack = vm.awaitState { it.snackbarEvent != null && it.summary.entryCount == 2 }
            val eventId = withSnack.snackbarEvent!!.id
            vm.consumeSnackbarEvent(eventId)
            val cleared = vm.awaitState { it.snackbarEvent == null }
            assertNull(cleared.snackbarEvent)
        } finally {
            vm?.cancelAndJoinScope()
            db.close()
        }
    }

    @Test
    fun activeGoalResolution_updatesAsLocalDateCrossesEffectiveDates() = runBlocking {
        val db = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        val harness = createHarness(db)
        var vm: DiaryViewModel? = null
        try {
            harness.goalRepo.saveGoalPlan(
                GoalPlan(
                    effectiveDateIso = "2026-10-10",
                    goalMode = GoalMode.TIMEFRAME_PLAN,
                    goalDirection = GoalDirection.LOSE,
                    kcalTarget = 1950,
                    proteinTargetG = 150,
                    carbsTargetG = 190,
                    fatTargetG = 65,
                    targetWeightChangeKg = 4.0,
                    timeframeWeeks = 8,
                )
            )
            harness.goalRepo.saveGoalPlan(
                GoalPlan(
                    effectiveDateIso = "2026-10-15",
                    goalMode = GoalMode.MANUAL,
                    goalDirection = GoalDirection.MAINTAIN,
                    kcalTarget = 2300,
                    proteinTargetG = 160,
                    carbsTargetG = 250,
                    fatTargetG = 73,
                )
            )

            vm = DiaryViewModel(
                savedStateHandle = SavedStateHandle(),
                diaryRepository = harness.diaryRepo,
                customFoodRepository = harness.customFoodRepo,
                goalRepository = harness.goalRepo,
                todayProvider = { fixedToday },
            )

            // On today (2026-10-15): MANUAL 2300 kcal active
            val onOct15 = vm.awaitState { !it.isLoading && it.activeGoal?.effectiveDateIso == "2026-10-15" }
            assertEquals(2300, onOct15.activeGoal?.kcalTarget)
            assertEquals(GoalMode.MANUAL, onOct15.activeGoal?.goalMode)

            // Navigate to 2026-10-14: earlier TIMEFRAME_PLAN 1950 kcal active
            vm.previousDay()
            val onOct14 = vm.awaitState {
                it.selectedDateIso == "2026-10-14" && it.activeGoal?.effectiveDateIso == "2026-10-10"
            }
            assertEquals(1950, onOct14.activeGoal?.kcalTarget)
            assertEquals(GoalMode.TIMEFRAME_PLAN, onOct14.activeGoal?.goalMode)

            // Navigate before first goal (2026-10-09): activeGoal is null
            vm.selectDate(LocalDate.of(2026, 10, 9))
            val onOct9 = vm.awaitState {
                it.selectedDateIso == "2026-10-09" && it.activeGoal == null
            }
            assertNull(onOct9.activeGoal)
        } finally {
            vm?.cancelAndJoinScope()
            db.close()
        }
    }

    @Test
    fun aiRoutingModeDisabled_setsIsAiEnabledFalse_andReEnablesForOtherModes() = runBlocking {
        val db = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        val harness = createHarness(db)
        val prefsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val dataStore = PreferenceDataStoreFactory.create(
            scope = prefsScope,
            produceFile = { File(tempFolder.newFolder(), "diary_ai_prefs.preferences_pb") },
        )
        val prefsStore = UserPreferencesStore(dataStore)
        var vm: DiaryViewModel? = null
        try {
            // Seed DISABLED first so DataStore hydration is proven to drive isAiEnabled
            // rather than merely matching the constructor default (true).
            prefsStore.setAiRoutingMode(AiRoutingMode.DISABLED)
            vm = DiaryViewModel(
                savedStateHandle = SavedStateHandle(),
                diaryRepository = harness.diaryRepo,
                customFoodRepository = harness.customFoodRepo,
                goalRepository = harness.goalRepo,
                todayProvider = { fixedToday },
                userPreferencesStore = prefsStore,
            )

            val hydratedDisabled = vm.awaitState { !it.isLoading && !it.isAiEnabled }
            assertFalse(hydratedDisabled.isAiEnabled)

            prefsStore.setAiRoutingMode(AiRoutingMode.BYOK_ONLY)
            val hydratedEnabled = vm.awaitState { it.isAiEnabled }
            assertTrue(hydratedEnabled.isAiEnabled)

            prefsStore.setAiRoutingMode(AiRoutingMode.DISABLED)
            val disabledAgain = vm.awaitState { !it.isAiEnabled }
            assertFalse(disabledAgain.isAiEnabled)

            prefsStore.setAiRoutingMode(AiRoutingMode.NANO_ONLY)
            val reEnabled = vm.awaitState { it.isAiEnabled }
            assertTrue(reEnabled.isAiEnabled)
        } finally {
            vm?.cancelAndJoinScope()
            prefsScope.coroutineContext.job.cancelAndJoin()
            db.close()
        }
    }

    @Test
    fun quickAddAndCustomFoodPortions_weightlessAndGramNormalization_persistedCorrectly() = runBlocking {
        val db = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        val harness = createHarness(db)
        var vm: DiaryViewModel? = null
        try {
            vm = DiaryViewModel(
                savedStateHandle = SavedStateHandle(),
                diaryRepository = harness.diaryRepo,
                customFoodRepository = harness.customFoodRepo,
                goalRepository = harness.goalRepo,
                todayProvider = { fixedToday },
            )
            vm.awaitState { !it.isLoading }

            // 1. Weightless non-gram Quick Add (2 slices, grams = 0.0)
            vm.logQuickAdd(
                mealSlot = MealSlot.BREAKFAST,
                foodName = "Sourdough Toast",
                kcal = 220.0,
                proteinG = 8.0,
                carbsG = 42.0,
                fatG = 1.5,
                grams = 0.0,
                portionQuantity = 2.0,
                portionUnit = "slices",
            )
            // 2. Quick Add with gram unit -> normalized to null/null
            vm.logQuickAdd(
                mealSlot = MealSlot.LUNCH,
                foodName = "Chicken Salad",
                kcal = 350.0,
                proteinG = 30.0,
                carbsG = 12.0,
                fatG = 18.0,
                grams = 250.0,
                portionQuantity = 250.0,
                portionUnit = "g",
            )
            // 3. Custom food logged in grams -> normalized to null/null
            vm.createCustomFood(
                name = "Granola",
                kcalPer100g = 450.0,
                proteinPer100g = 10.0,
                carbsPer100g = 65.0,
                fatPer100g = 15.0,
                portions = listOf(FoodPortion(unitLabel = "cup", gramsPerUnit = 80.0, defaultQuantity = 1.0, sortOrder = 0)),
            )
            val withFood = vm.awaitState { it.customFoods.size == 1 }
            val granolaId = withFood.customFoods.single().id
            vm.logCustomFood(
                customFoodId = granolaId,
                mealSlot = MealSlot.SNACKS,
                grams = 60.0,
                portionQuantity = 60.0,
                portionUnit = "g",
            )

            val logged = vm.awaitState { it.summary.entryCount == 3 }
            val bySlot = logged.mealSlotSections.associateBy { it.mealSlot }
            val toast = bySlot.getValue(MealSlot.BREAKFAST).entries.single()
            assertEquals(0.0, toast.grams, 1e-6)
            assertEquals(2.0, toast.portionQuantity!!, 1e-6)
            assertEquals("slice", toast.portionUnit)

            val salad = bySlot.getValue(MealSlot.LUNCH).entries.single()
            assertEquals(250.0, salad.grams, 1e-6)
            assertNull(salad.portionQuantity)
            assertNull(salad.portionUnit)

            val granola = bySlot.getValue(MealSlot.SNACKS).entries.single()
            assertEquals(60.0, granola.grams, 1e-6)
            assertNull(granola.portionQuantity)
            assertNull(granola.portionUnit)
        } finally {
            vm?.cancelAndJoinScope()
            db.close()
        }
    }

    @Test
    fun saveGoalPlan_invalidAndRepositoryFailure_emitSnackbarWithoutOverwritingGoal() = runBlocking {
        val db = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        val harness = createHarness(db)
        var vm: DiaryViewModel? = null
        try {
            val failingGoalRepo = object : com.kcalio.app.data.repository.GoalRepository by harness.goalRepo {
                override suspend fun saveGoalPlan(plan: GoalPlan) {
                    throw IllegalStateException("goal db write failed")
                }
            }
            vm = DiaryViewModel(
                savedStateHandle = SavedStateHandle(),
                diaryRepository = harness.diaryRepo,
                customFoodRepository = harness.customFoodRepo,
                goalRepository = failingGoalRepo,
                todayProvider = { fixedToday },
            )
            vm.awaitState { !it.isLoading }

            // 1. Invalid timeframe target -> NonPositiveCalorieTarget snackbar
            vm.saveGoalPlan(
                com.kcalio.app.domain.model.GoalCalculationInput.TimeframePlanInput(
                    sex = com.kcalio.app.domain.model.Sex.MALE,
                    ageYears = 30,
                    weightKg = 80.0,
                    heightCm = 180.0,
                    activityLevel = com.kcalio.app.domain.model.ActivityLevel.SEDENTARY,
                    goalDirection = GoalDirection.LOSE,
                    targetWeightChangeKg = 10.0,
                    timeframeWeeks = 2,
                    effectiveDate = fixedToday,
                ),
            )
            val invalidTimeframe = vm.awaitState { it.snackbarEvent != null }
            assertTrue(invalidTimeframe.snackbarEvent!!.message.contains("above 0"))
            assertNull(invalidTimeframe.activeGoal)
            vm.consumeSnackbarEvent(invalidTimeframe.snackbarEvent!!.id)
            vm.awaitState { it.snackbarEvent == null }

            // 2. Invalid body metrics -> snackbar error
            vm.saveGoalPlan(
                com.kcalio.app.domain.model.GoalCalculationInput.TimeframePlanInput(
                    sex = com.kcalio.app.domain.model.Sex.MALE,
                    ageYears = 0,
                    weightKg = 80.0,
                    heightCm = 180.0,
                    activityLevel = com.kcalio.app.domain.model.ActivityLevel.MODERATE,
                    goalDirection = GoalDirection.MAINTAIN,
                    effectiveDate = fixedToday,
                ),
            )
            val invalidMetrics = vm.awaitState { it.snackbarEvent != null }
            assertEquals("Enter valid age, weight, and height values", invalidMetrics.snackbarEvent!!.message)
            vm.consumeSnackbarEvent(invalidMetrics.snackbarEvent!!.id)
            vm.awaitState { it.snackbarEvent == null }

            // 3. Repository exception -> snackbar surfaces error cleanly without crashing
            vm.saveGoalPlan(
                com.kcalio.app.domain.model.GoalCalculationInput.ManualGoalInput(
                    kcalTarget = 2000,
                    goalDirection = GoalDirection.MAINTAIN,
                    effectiveDate = fixedToday,
                ),
            )
            val repoErr = vm.awaitState { it.snackbarEvent != null }
            assertEquals("goal db write failed", repoErr.snackbarEvent!!.message)
            assertNull(repoErr.activeGoal)
        } finally {
            vm?.cancelAndJoinScope()
            db.close()
        }
    }

    @Test
    fun customFoodSearch_sqliteExceptionEmitsEmptyAndKeepsFlowAlive() = runBlocking {
        val db = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        val harness = createHarness(db)
        val throwingSearchCustomRepo = object : CustomFoodRepository by harness.customFoodRepo {
            override suspend fun searchCustomFoods(query: String): List<CustomFoodItem> {
                if (query == "boom") {
                    throw SQLiteException("fts5 syntax error")
                }
                return harness.customFoodRepo.searchCustomFoods(query)
            }
        }
        var vm: DiaryViewModel? = null
        try {
            vm = DiaryViewModel(
                savedStateHandle = SavedStateHandle(),
                diaryRepository = harness.diaryRepo,
                customFoodRepository = throwingSearchCustomRepo,
                goalRepository = harness.goalRepo,
                todayProvider = { fixedToday },
            )
            vm.awaitState { !it.isLoading }

            vm.createCustomFood(
                name = "Rolled Oats",
                kcalPer100g = 380.0,
                proteinPer100g = 13.0,
                carbsPer100g = 67.0,
                fatPer100g = 7.0,
            )
            vm.awaitState { it.customFoods.size == 1 }

            // Search causing SQLiteException degrades to empty results without killing customFoodsFlow
            vm.updateCustomFoodSearchQuery("boom")
            val boomState = vm.awaitState { it.customFoodSearchQuery == "boom" }
            assertTrue(boomState.customFoodSearchResults.isEmpty())

            // Subsequent valid search still succeeds on the surviving flow
            vm.updateCustomFoodSearchQuery("oats")
            val recoveredState = vm.awaitState {
                it.customFoodSearchQuery == "oats" && it.customFoodSearchResults.size == 1
            }
            assertEquals("Rolled Oats", recoveredState.customFoodSearchResults.single().name)
        } finally {
            vm?.cancelAndJoinScope()
            db.close()
        }
    }

    @Test
    fun scannedFoodEntries_barcodeAndLabelOcr_surfaceInSectionsAndSupportDeleteUndo() = runBlocking {
        val db = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        val harness = createHarness(db)
        var vm: DiaryViewModel? = null
        try {
            vm = DiaryViewModel(
                savedStateHandle = SavedStateHandle(),
                diaryRepository = harness.diaryRepo,
                customFoodRepository = harness.customFoodRepo,
                goalRepository = harness.goalRepo,
                todayProvider = { fixedToday },
            )
            vm.awaitState { !it.isLoading }

            val linkedFoodId = harness.customFoodRepo.createCustomFood(
                name = "Protein Crunch Bar",
                brand = "Peak",
                kcalPer100g = 400.0,
                proteinPer100g = 33.3,
                carbsPer100g = 35.0,
                fatPer100g = 12.0,
                portions = listOf(FoodPortion(unitLabel = "bar", gramsPerUnit = 60.0, defaultQuantity = 1.0, sortOrder = 0)),
            )

            // Log one BARCODE entry (without custom food link) and one LABEL_OCR entry (linked to custom food)
            harness.diaryRepo.logScannedFood(
                date = fixedToday,
                mealSlot = MealSlot.BREAKFAST,
                foodName = "Greek Yogurt Cup",
                grams = 150.0,
                kcal = 90.0,
                proteinG = 15.0,
                carbsG = 5.0,
                fatG = 0.5,
                aiSource = AiSource.BARCODE,
                customFoodId = null,
                portionQuantity = 1.0,
                portionUnit = "cup",
            )
            val ocrLogId = harness.diaryRepo.logScannedFood(
                date = fixedToday,
                mealSlot = MealSlot.SNACKS,
                foodName = "Protein Crunch Bar",
                grams = 60.0,
                kcal = 240.0,
                proteinG = 20.0,
                carbsG = 21.0,
                fatG = 7.2,
                aiSource = AiSource.LABEL_OCR,
                customFoodId = linkedFoodId,
                portionQuantity = 1.0,
                portionUnit = "bar",
            )

            val loaded = vm.awaitState {
                it.summary.entryCount == 2 &&
                    it.loggedDaySummaries[fixedToday.toString()]?.entryCount == 2
            }
            assertEquals(330.0, loaded.summary.totalKcal, 1e-6)
            assertEquals(35.0, loaded.summary.totalProteinG, 1e-6)

            val bySlot = loaded.mealSlotSections.associateBy { it.mealSlot }
            val breakfast = bySlot.getValue(MealSlot.BREAKFAST)
            val barcodeEntry = breakfast.entries.single()
            assertEquals(AiSource.BARCODE, barcodeEntry.aiSource)
            assertNull(barcodeEntry.customFoodId)
            assertEquals("1 cup · 150g", breakfast.entryDisplays.single().portionLabel)
            assertEquals("90 kcal", breakfast.entryDisplays.single().kcalLabel)

            val snacks = bySlot.getValue(MealSlot.SNACKS)
            val ocrEntry = snacks.entries.single()
            assertEquals(AiSource.LABEL_OCR, ocrEntry.aiSource)
            assertEquals(linkedFoodId, ocrEntry.customFoodId)
            assertEquals("1 bar · 60g", snacks.entryDisplays.single().portionLabel)
            assertEquals("240 kcal", snacks.entryDisplays.single().kcalLabel)

            // Soft-delete & undo preserve AiSource.LABEL_OCR and customFoodId
            vm.softDeleteFoodLog(ocrLogId)
            val deleted = vm.awaitState {
                it.summary.entryCount == 1 && it.snackbarEvent?.undoLogId == ocrLogId
            }
            assertEquals(90.0, deleted.summary.totalKcal, 1e-6)

            vm.undoSoftDeleteFoodLog(ocrLogId)
            val restored = vm.awaitState {
                it.summary.entryCount == 2 && it.snackbarEvent == null
            }
            val restoredOcr = restored.mealSlotSections
                .first { it.mealSlot == MealSlot.SNACKS }
                .entries
                .single()
            assertEquals(AiSource.LABEL_OCR, restoredOcr.aiSource)
            assertEquals(linkedFoodId, restoredOcr.customFoodId)
        } finally {
            vm?.cancelAndJoinScope()
            db.close()
        }
    }

    private fun createHarness(db: UserDatabase): RepositoryHarness {
        var clockMs = 1_700_000_000_000L
        val nextClock: () -> Long = { ++clockMs }
        return RepositoryHarness(
            diaryRepo = RoomDiaryRepository(db, nowEpochMs = nextClock),
            customFoodRepo = RoomCustomFoodRepository(db, nowEpochMs = nextClock),
            goalRepo = RoomGoalRepository(db, nowEpochMs = nextClock),
        )
    }

    private suspend fun DiaryViewModel.awaitState(
        timeoutMs: Long = 5_000L,
        predicate: (DiaryUiState) -> Boolean,
    ): DiaryUiState = withTimeout(timeoutMs.milliseconds) {
        uiState.first(predicate)
    }

    private data class RepositoryHarness(
        val diaryRepo: RoomDiaryRepository,
        val customFoodRepo: RoomCustomFoodRepository,
        val goalRepo: RoomGoalRepository,
    )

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
