package com.kcalio.app.ui.settings

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.SavedStateHandle
import com.kcalio.app.cancelAndJoinScope
import com.kcalio.app.data.ai.EncodedMealImage
import com.kcalio.app.data.ai.GeminiCloudClient
import com.kcalio.app.data.ai.GeminiEstimateResult
import com.kcalio.app.data.ai.GeminiTestConnectionResult
import com.kcalio.app.data.local.preferences.UserPreferencesStore
import com.kcalio.app.data.local.user.UserDatabaseHolder
import com.kcalio.app.data.repository.RoomAiUsageRepository
import com.kcalio.app.data.repository.RoomCustomFoodRepository
import com.kcalio.app.data.repository.RoomDiaryRepository
import com.kcalio.app.data.repository.RoomGoalRepository
import com.kcalio.app.data.repository.RoomWeightRepository
import com.kcalio.app.domain.model.ActivityLevel
import com.kcalio.app.domain.model.GoalCalculationInput
import com.kcalio.app.domain.model.GoalDirection
import com.kcalio.app.domain.model.GoalMode
import com.kcalio.app.domain.model.GoalSafetyWarning
import com.kcalio.app.domain.model.GoalValidationError
import com.kcalio.app.domain.model.MacroPreset
import com.kcalio.app.domain.model.Sex
import com.kcalio.app.domain.model.UserProfilePreferences
import com.kcalio.app.domain.usecase.CalculateGoalPlanUseCase
import com.kcalio.app.domain.usecase.SaveGoalPlanUseCase
import com.kcalio.app.ui.diary.DiaryViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.LocalDate
import kotlin.time.Duration.Companion.seconds

class SettingsGoalViewModelTest {

    @get:Rule
    val mainDispatcherRule = SettingsMainDispatcherRule()

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun settingsViewModel_savesTimeframeAndManualGoalsAndObservesProfileAndWeight() = runBlocking {
        val db = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        val dsScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val prefsStore = UserPreferencesStore(
            PreferenceDataStoreFactory.create(
                scope = dsScope,
                produceFile = { File(tempFolder.newFolder(), "goal_vm_prefs.preferences_pb") },
            ),
        )
        var clock = 1_700_000_000_000L
        val goalRepo = RoomGoalRepository(db, nowEpochMs = { ++clock })
        val weightRepo = RoomWeightRepository(db, nowEpochMs = { ++clock })
        val usageRepo = RoomAiUsageRepository(db, nowEpochMs = { ++clock })
        val saveGoalPlanUseCase = SaveGoalPlanUseCase(
            calculateGoalPlanUseCase = CalculateGoalPlanUseCase(),
            goalRepository = goalRepo,
            weightRepository = weightRepo,
            userPreferencesStore = prefsStore,
        )
        val today = LocalDate.of(2026, 12, 28)

        val vm = SettingsViewModel(
            savedStateHandle = SavedStateHandle(),
            apiKeyStore = FakeApiKeyStore(),
            userPreferencesStore = prefsStore,
            geminiCloudClient = NoOpCloudClient(),
            aiUsageRepository = usageRepo,
            goalRepository = goalRepo,
            weightRepository = weightRepo,
            saveGoalPlanUseCase = saveGoalPlanUseCase,
            todayProvider = { today },
        )

        try {
            // Initially no goal set (wait for isLoaded hydration before asserting defaults)
            val initial = vm.awaitState { it.isLoaded && it.todayDate == today }
            assertNull(initial.activeGoal)
            assertNull(initial.latestWeightKg)

            // 1. Save a Timeframe Plan ("Lose 5 kg in 10 weeks")
            vm.saveGoalPlan(
                GoalCalculationInput.TimeframePlanInput(
                    sex = Sex.MALE,
                    ageYears = 30,
                    weightKg = 80.0,
                    heightCm = 180.0,
                    activityLevel = ActivityLevel.MODERATE,
                    goalDirection = GoalDirection.LOSE,
                    targetWeightChangeKg = 5.0,
                    timeframeWeeks = 10,
                    effectiveDate = today,
                ),
            )
            val afterTimeframe = vm.awaitState {
                it.activeGoal?.goalMode == GoalMode.TIMEFRAME_PLAN &&
                    it.latestWeightKg != null &&
                    it.profilePreferences.ageYears == 30 &&
                    it.goalFeedbackMessage != null
            }
            val savedGoal = afterTimeframe.activeGoal!!
            assertEquals(2209, savedGoal.kcalTarget)
            assertEquals(144, savedGoal.proteinTargetG)
            assertEquals(260, savedGoal.carbsTargetG)
            assertEquals(66, savedGoal.fatTargetG)
            assertEquals(5.0, savedGoal.targetWeightChangeKg!!, 1e-6)
            assertEquals(10, savedGoal.timeframeWeeks)
            assertEquals("2027-03-08", savedGoal.projectedFinishDateIso)
            assertEquals(80.0, afterTimeframe.latestWeightKg!!, 1e-6)
            assertEquals(
                UserProfilePreferences(
                    sex = Sex.MALE,
                    ageYears = 30,
                    heightCm = 180.0,
                    activityLevel = ActivityLevel.MODERATE,
                ),
                afterTimeframe.profilePreferences,
            )
            assertFalse(afterTimeframe.goalFeedbackIsError)
            assertTrue(afterTimeframe.goalFeedbackMessage!!.contains("2209"))

            vm.dismissGoalFeedback()
            val dismissed = vm.awaitState { it.goalFeedbackMessage == null }
            assertNull(dismissed.goalFeedbackMessage)

            // 2. Save a Manual override (1850 kcal/day)
            vm.saveGoalPlan(
                GoalCalculationInput.ManualGoalInput(
                    kcalTarget = 1850,
                    goalDirection = GoalDirection.MAINTAIN,
                    macroPreset = MacroPreset.HIGH_PROTEIN_35_35_30,
                    effectiveDate = today,
                ),
            )
            val afterManual = vm.awaitState {
                it.activeGoal?.goalMode == GoalMode.MANUAL &&
                    it.goalFeedbackMessage != null
            }
            val manualGoal = afterManual.activeGoal!!
            assertEquals(1850, manualGoal.kcalTarget)
            assertNull(manualGoal.targetWeightChangeKg)
            assertNull(manualGoal.timeframeWeeks)
            assertEquals(80.0, afterManual.latestWeightKg!!, 1e-6)

            // 3. Reject non-positive target without overwriting existing valid goal
            vm.saveGoalPlan(
                GoalCalculationInput.TimeframePlanInput(
                    sex = Sex.MALE,
                    ageYears = 30,
                    weightKg = 80.0,
                    heightCm = 180.0,
                    activityLevel = ActivityLevel.SEDENTARY,
                    goalDirection = GoalDirection.LOSE,
                    targetWeightChangeKg = 10.0,
                    timeframeWeeks = 2,
                    effectiveDate = today,
                ),
            )
            val afterInvalid = vm.awaitState { it.goalFeedbackIsError }
            assertTrue(afterInvalid.goalFeedbackMessage!!.contains("above 0"))
            assertEquals(1850, afterInvalid.activeGoal!!.kcalTarget)
        } finally {
            vm.cancelAndJoinScope()
            dsScope.coroutineContext.job.cancelAndJoin()
            db.close()
        }
    }

    @Test
    fun diaryViewModel_saveGoalPlanUpdatesActiveGoalAndEmitsSnackbar() = runBlocking {
        val db = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        val dsScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val prefsStore = UserPreferencesStore(
            PreferenceDataStoreFactory.create(
                scope = dsScope,
                produceFile = { File(tempFolder.newFolder(), "diary_goal_prefs.preferences_pb") },
            ),
        )
        var clock = 1_700_000_000_000L
        val diaryRepo = RoomDiaryRepository(db, nowEpochMs = { ++clock })
        val customFoodRepo = RoomCustomFoodRepository(db, nowEpochMs = { ++clock })
        val goalRepo = RoomGoalRepository(db, nowEpochMs = { ++clock })
        val weightRepo = RoomWeightRepository(db, nowEpochMs = { ++clock })
        val saveGoalPlanUseCase = SaveGoalPlanUseCase(
            calculateGoalPlanUseCase = CalculateGoalPlanUseCase(),
            goalRepository = goalRepo,
            weightRepository = weightRepo,
            userPreferencesStore = prefsStore,
        )
        val today = LocalDate.of(2026, 12, 28)

        val vm = DiaryViewModel(
            savedStateHandle = SavedStateHandle(),
            diaryRepository = diaryRepo,
            customFoodRepository = customFoodRepo,
            goalRepository = goalRepo,
            todayProvider = { today },
            weightRepository = weightRepo,
            userPreferencesStore = prefsStore,
            saveGoalPlanUseCase = saveGoalPlanUseCase,
        )

        try {
            vm.saveGoalPlan(
                GoalCalculationInput.ManualGoalInput(
                    kcalTarget = 1950,
                    goalDirection = GoalDirection.LOSE,
                    effectiveDate = today,
                ),
            )

            val updated = withTimeout(3.seconds) {
                vm.uiState.first {
                    it.activeGoal?.kcalTarget == 1950 &&
                        it.todayActiveGoal?.kcalTarget == 1950 &&
                        it.snackbarEvent != null
                }
            }
            val savedDiaryGoal = updated.activeGoal!!
            assertEquals(1950, savedDiaryGoal.kcalTarget)
            assertEquals(GoalDirection.LOSE, savedDiaryGoal.goalDirection)
            assertTrue(updated.snackbarEvent!!.message.contains("1950"))
        } finally {
            vm.cancelAndJoinScope()
            dsScope.coroutineContext.job.cancelAndJoin()
            db.close()
        }
    }

    @Test
    fun evaluateGoalDraft_handlesIncompleteDecimalsWarningsNonPositiveAndCustomMacros() {
        val calc = CalculateGoalPlanUseCase()
        val date = LocalDate.of(2026, 12, 28)

        // Incomplete body metrics
        val incomplete = evaluateGoalDraft(
            calculator = calc,
            mode = GoalMode.TIMEFRAME_PLAN,
            timeframeDirection = GoalDirection.LOSE,
            manualDirection = GoalDirection.MAINTAIN,
            sex = Sex.MALE,
            activityLevel = ActivityLevel.MODERATE,
            ageRaw = "",
            weightRaw = "80",
            heightRaw = "180",
            weightChangeRaw = "5",
            weeksRaw = "10",
            manualKcalRaw = "",
            timeframeCustomMacros = false,
            manualMacroMode = ManualMacroMode.BALANCED,
            proteinRaw = "",
            carbsRaw = "",
            fatRaw = "",
            effectiveDate = date,
        )
        assertTrue(incomplete is GoalDraftEvaluation.Incomplete)

        // Comma decimal + safety warnings (non-blocking)
        val withWarnings = evaluateGoalDraft(
            calculator = calc,
            mode = GoalMode.TIMEFRAME_PLAN,
            timeframeDirection = GoalDirection.LOSE,
            manualDirection = GoalDirection.MAINTAIN,
            sex = Sex.MALE,
            activityLevel = ActivityLevel.SEDENTARY,
            ageRaw = "30",
            weightRaw = "80,0",
            heightRaw = "180",
            weightChangeRaw = "6,0",
            weeksRaw = "4",
            manualKcalRaw = "",
            timeframeCustomMacros = false,
            manualMacroMode = ManualMacroMode.BALANCED,
            proteinRaw = "",
            carbsRaw = "",
            fatRaw = "",
            effectiveDate = date,
        )
        assertTrue(withWarnings is GoalDraftEvaluation.Calculated)
        val warningPlan = (withWarnings as GoalDraftEvaluation.Calculated).plan
        assertEquals(486, warningPlan.kcalTarget)
        assertEquals(2, warningPlan.safetyWarnings.size)
        assertTrue(warningPlan.safetyWarnings.any { it is GoalSafetyWarning.LowCalorieTarget })
        assertTrue(warningPlan.safetyWarnings.any { it is GoalSafetyWarning.RapidWeightLossRate })

        // Non-positive calorie target blocked
        val nonPositive = evaluateGoalDraft(
            calculator = calc,
            mode = GoalMode.TIMEFRAME_PLAN,
            timeframeDirection = GoalDirection.LOSE,
            manualDirection = GoalDirection.MAINTAIN,
            sex = Sex.MALE,
            activityLevel = ActivityLevel.SEDENTARY,
            ageRaw = "30",
            weightRaw = "80",
            heightRaw = "180",
            weightChangeRaw = "10",
            weeksRaw = "2",
            manualKcalRaw = "",
            timeframeCustomMacros = false,
            manualMacroMode = ManualMacroMode.BALANCED,
            proteinRaw = "",
            carbsRaw = "",
            fatRaw = "",
            effectiveDate = date,
        )
        assertTrue(nonPositive is GoalDraftEvaluation.ValidationFailed)
        assertTrue(
            (nonPositive as GoalDraftEvaluation.ValidationFailed).error
                is GoalValidationError.NonPositiveCalorieTarget,
        )

        // Manual mode with custom macros
        val manualCustom = evaluateGoalDraft(
            calculator = calc,
            mode = GoalMode.MANUAL,
            timeframeDirection = GoalDirection.LOSE,
            manualDirection = GoalDirection.GAIN,
            sex = Sex.MALE,
            activityLevel = ActivityLevel.MODERATE,
            ageRaw = "",
            weightRaw = "",
            heightRaw = "",
            weightChangeRaw = "",
            weeksRaw = "",
            manualKcalRaw = "2400",
            timeframeCustomMacros = false,
            manualMacroMode = ManualMacroMode.CUSTOM,
            proteinRaw = "180",
            carbsRaw = "260",
            fatRaw = "70",
            effectiveDate = date,
        )
        assertTrue(manualCustom is GoalDraftEvaluation.Calculated)
        val manualPlan = (manualCustom as GoalDraftEvaluation.Calculated).plan
        assertEquals(GoalMode.MANUAL, manualPlan.goalMode)
        assertEquals(GoalDirection.GAIN, manualPlan.goalDirection)
        assertEquals(2400, manualPlan.kcalTarget)
        assertEquals(180, manualPlan.proteinTargetG)
        assertEquals(260, manualPlan.carbsTargetG)
        assertEquals(70, manualPlan.fatTargetG)

        // TIMEFRAME_PLAN MAINTAIN ignores weightChange/weeks inputs
        val maintain = evaluateGoalDraft(
            calculator = calc,
            mode = GoalMode.TIMEFRAME_PLAN,
            timeframeDirection = GoalDirection.MAINTAIN,
            manualDirection = GoalDirection.MAINTAIN,
            sex = Sex.FEMALE,
            activityLevel = ActivityLevel.LIGHT,
            ageRaw = "28",
            weightRaw = "60",
            heightRaw = "165",
            weightChangeRaw = "",
            weeksRaw = "",
            manualKcalRaw = "",
            timeframeCustomMacros = false,
            manualMacroMode = ManualMacroMode.BALANCED,
            proteinRaw = "",
            carbsRaw = "",
            fatRaw = "",
            effectiveDate = date,
        )
        assertTrue(maintain is GoalDraftEvaluation.Calculated)
        val maintainPlan = (maintain as GoalDraftEvaluation.Calculated).plan
        assertEquals(GoalDirection.MAINTAIN, maintainPlan.goalDirection)
        assertNull(maintainPlan.targetWeightChangeKg)
        assertNull(maintainPlan.timeframeWeeks)

        // TIMEFRAME_PLAN with custom macros override
        val timeframeCustom = evaluateGoalDraft(
            calculator = calc,
            mode = GoalMode.TIMEFRAME_PLAN,
            timeframeDirection = GoalDirection.LOSE,
            manualDirection = GoalDirection.MAINTAIN,
            sex = Sex.MALE,
            activityLevel = ActivityLevel.MODERATE,
            ageRaw = "30",
            weightRaw = "80",
            heightRaw = "180",
            weightChangeRaw = "5",
            weeksRaw = "10",
            manualKcalRaw = "",
            timeframeCustomMacros = true,
            manualMacroMode = ManualMacroMode.BALANCED,
            proteinRaw = "170",
            carbsRaw = "220",
            fatRaw = "65",
            effectiveDate = date,
        )
        assertTrue(timeframeCustom is GoalDraftEvaluation.Calculated)
        val tfCustomPlan = (timeframeCustom as GoalDraftEvaluation.Calculated).plan
        assertEquals(170, tfCustomPlan.proteinTargetG)
        assertEquals(220, tfCustomPlan.carbsTargetG)
        assertEquals(65, tfCustomPlan.fatTargetG)

        // InvalidBodyMetrics
        val invalidBody = evaluateGoalDraft(
            calculator = calc,
            mode = GoalMode.TIMEFRAME_PLAN,
            timeframeDirection = GoalDirection.MAINTAIN,
            manualDirection = GoalDirection.MAINTAIN,
            sex = Sex.MALE,
            activityLevel = ActivityLevel.MODERATE,
            ageRaw = "abc",
            weightRaw = "80",
            heightRaw = "180",
            weightChangeRaw = "",
            weeksRaw = "",
            manualKcalRaw = "",
            timeframeCustomMacros = false,
            manualMacroMode = ManualMacroMode.BALANCED,
            proteinRaw = "",
            carbsRaw = "",
            fatRaw = "",
            effectiveDate = date,
        )
        assertEquals(
            GoalDraftEvaluation.ValidationFailed(GoalValidationError.InvalidBodyMetrics),
            invalidBody,
        )

        // InvalidTimeframeParameters
        val invalidTimeframe = evaluateGoalDraft(
            calculator = calc,
            mode = GoalMode.TIMEFRAME_PLAN,
            timeframeDirection = GoalDirection.LOSE,
            manualDirection = GoalDirection.MAINTAIN,
            sex = Sex.MALE,
            activityLevel = ActivityLevel.MODERATE,
            ageRaw = "30",
            weightRaw = "80",
            heightRaw = "180",
            weightChangeRaw = "NaN",
            weeksRaw = "10",
            manualKcalRaw = "",
            timeframeCustomMacros = false,
            manualMacroMode = ManualMacroMode.BALANCED,
            proteinRaw = "",
            carbsRaw = "",
            fatRaw = "",
            effectiveDate = date,
        )
        assertEquals(
            GoalDraftEvaluation.ValidationFailed(GoalValidationError.InvalidTimeframeParameters),
            invalidTimeframe,
        )

        // MANUAL HIGH_PROTEIN preset
        val manualHp = evaluateGoalDraft(
            calculator = calc,
            mode = GoalMode.MANUAL,
            timeframeDirection = GoalDirection.LOSE,
            manualDirection = GoalDirection.LOSE,
            sex = Sex.MALE,
            activityLevel = ActivityLevel.MODERATE,
            ageRaw = "",
            weightRaw = "",
            heightRaw = "",
            weightChangeRaw = "",
            weeksRaw = "",
            manualKcalRaw = "2000",
            timeframeCustomMacros = false,
            manualMacroMode = ManualMacroMode.HIGH_PROTEIN,
            proteinRaw = "",
            carbsRaw = "",
            fatRaw = "",
            effectiveDate = date,
        )
        assertTrue(manualHp is GoalDraftEvaluation.Calculated)
        val hpPlan = (manualHp as GoalDraftEvaluation.Calculated).plan
        assertEquals(175, hpPlan.proteinTargetG)
        assertEquals(175, hpPlan.carbsTargetG)
        assertEquals(67, hpPlan.fatTargetG)

        // MANUAL invalid CUSTOM macros
        val invalidCustom = evaluateGoalDraft(
            calculator = calc,
            mode = GoalMode.MANUAL,
            timeframeDirection = GoalDirection.LOSE,
            manualDirection = GoalDirection.MAINTAIN,
            sex = Sex.MALE,
            activityLevel = ActivityLevel.MODERATE,
            ageRaw = "",
            weightRaw = "",
            heightRaw = "",
            weightChangeRaw = "",
            weeksRaw = "",
            manualKcalRaw = "2000",
            timeframeCustomMacros = false,
            manualMacroMode = ManualMacroMode.CUSTOM,
            proteinRaw = "-10",
            carbsRaw = "200",
            fatRaw = "60",
            effectiveDate = date,
        )
        assertEquals(
            GoalDraftEvaluation.ValidationFailed(GoalValidationError.InvalidMacros),
            invalidCustom,
        )
    }

    @Test
    fun fieldRangeValidators_acceptValidBoundariesAndRejectOutOfRangeOrMalformed() {
        assertTrue(isValidAgeInput("1"))
        assertTrue(isValidAgeInput("30"))
        assertTrue(isValidAgeInput("120"))
        assertFalse(isValidAgeInput("0"))
        assertFalse(isValidAgeInput("121"))
        assertFalse(isValidAgeInput("abc"))

        assertTrue(isValidWeightInput("1.0"))
        assertTrue(isValidWeightInput("62,5"))
        assertTrue(isValidWeightInput("700"))
        assertFalse(isValidWeightInput("0.5"))
        assertFalse(isValidWeightInput("701"))

        assertTrue(isValidHeightInput("50"))
        assertTrue(isValidHeightInput("175,5"))
        assertTrue(isValidHeightInput("300"))
        assertFalse(isValidHeightInput("49.9"))
        assertFalse(isValidHeightInput("301"))

        assertTrue(isValidWeightChangeInput("0.5"))
        assertTrue(isValidWeightChangeInput("5,0"))
        assertTrue(isValidWeightChangeInput("1e9"))
        assertFalse(isValidWeightChangeInput("1000000001"))
        assertFalse(isValidWeightChangeInput("NaN"))
        assertFalse(isValidWeightChangeInput("Infinity"))
        assertFalse(isValidWeightChangeInput("-Infinity"))
        assertFalse(isValidWeightChangeInput("0"))
        assertFalse(isValidWeightChangeInput("-2"))

        assertTrue(isValidTimeframeWeeksInput("1"))
        assertTrue(isValidTimeframeWeeksInput("12"))
        assertFalse(isValidTimeframeWeeksInput("0"))
        assertFalse(isValidTimeframeWeeksInput("-1"))
    }

    private suspend fun SettingsViewModel.awaitState(
        predicate: (SettingsUiState) -> Boolean,
    ): SettingsUiState = withTimeout(3.seconds) {
        uiState.first(predicate)
    }

    private class NoOpCloudClient : GeminiCloudClient {
        override suspend fun testConnection(
            modelId: String,
            apiKey: String,
        ): GeminiTestConnectionResult = GeminiTestConnectionResult.Success

        override suspend fun estimateMeal(
            modelId: String,
            apiKey: String,
            prompt: String,
            image: EncodedMealImage?,
            enableGoogleSearchGrounding: Boolean,
        ): GeminiEstimateResult {
            error("Not used in goal test")
        }
    }
}
