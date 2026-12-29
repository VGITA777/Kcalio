package com.kcalio.app.ui.settings

import com.kcalio.app.domain.model.ActiveGoal
import com.kcalio.app.domain.model.ActivityLevel
import com.kcalio.app.domain.model.GoalCalculationInput
import com.kcalio.app.domain.model.GoalCalculationResult
import com.kcalio.app.domain.model.GoalDirection
import com.kcalio.app.domain.model.GoalMode
import com.kcalio.app.domain.model.MacroPreset
import com.kcalio.app.domain.model.MacroSplit
import com.kcalio.app.domain.model.Sex
import com.kcalio.app.domain.model.UserProfilePreferences
import com.kcalio.app.domain.usecase.CalculateGoalPlanUseCase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class GoalFormulaSnapshotTest {

    private val calculator = CalculateGoalPlanUseCase()
    private val date = LocalDate.of(2026, 12, 28)

    @Test
    fun timeframeLose_liveBreakdownMatchesCalculateGoalPlanUseCaseExactly() {
        val input = GoalCalculationInput.TimeframePlanInput(
            sex = Sex.MALE,
            ageYears = 30,
            weightKg = 80.0,
            heightCm = 180.0,
            activityLevel = ActivityLevel.MODERATE,
            goalDirection = GoalDirection.LOSE,
            targetWeightChangeKg = 5.0,
            timeframeWeeks = 10,
            effectiveDate = date,
        )
        val plan = (calculator(input) as GoalCalculationResult.Success).plan

        val snapshot = buildGoalFormulaSnapshot(
            mode = GoalMode.TIMEFRAME_PLAN,
            timeframeDirection = GoalDirection.LOSE,
            manualDirection = GoalDirection.MAINTAIN,
            sex = Sex.MALE,
            activityLevel = ActivityLevel.MODERATE,
            timeframeCustomMacros = false,
            manualMacroMode = ManualMacroMode.BALANCED,
            activeInput = input,
            activePlan = plan,
        )

        assertEquals(GoalMode.TIMEFRAME_PLAN, snapshot.mode)
        assertEquals(GoalDirection.LOSE, snapshot.direction)
        assertFalse(snapshot.usesCustomMacros)
        val live = snapshot.liveTimeframe
        assertNotNull(live)
        live!!
        assertEquals(5, live.sexOffset)
        assertEquals(1780.0, live.bmr, 1e-6)
        assertEquals(2759.0, live.tdee, 1e-6)
        assertEquals(550.0, live.dailyDelta, 1e-6)
        assertEquals(0.5, live.weeklyRateKg!!, 1e-6)
        assertEquals(2209, live.kcalTarget)
        assertEquals(144, live.proteinWeightBasedG)
        assertEquals(220, live.proteinCapG)
        assertEquals(144, live.proteinTargetG)
        assertEquals(66, live.fatTargetG)
        assertEquals(260, live.carbsTargetG)
        assertNull(live.customMacrosKcal)
    }

    @Test
    fun timeframeFemaleMaintain_usesNegativeSexOffsetAndZeroDailyDelta() {
        val input = GoalCalculationInput.TimeframePlanInput(
            sex = Sex.FEMALE,
            ageYears = 28,
            weightKg = 60.0,
            heightCm = 165.0,
            activityLevel = ActivityLevel.LIGHT,
            goalDirection = GoalDirection.MAINTAIN,
            effectiveDate = date,
        )
        val plan = (calculator(input) as GoalCalculationResult.Success).plan

        val snapshot = buildGoalFormulaSnapshot(
            mode = GoalMode.TIMEFRAME_PLAN,
            timeframeDirection = GoalDirection.MAINTAIN,
            manualDirection = GoalDirection.MAINTAIN,
            sex = Sex.FEMALE,
            activityLevel = ActivityLevel.LIGHT,
            timeframeCustomMacros = false,
            manualMacroMode = ManualMacroMode.BALANCED,
            activeInput = input,
            activePlan = plan,
        )

        val live = snapshot.liveTimeframe!!
        assertEquals(-161, live.sexOffset)
        assertEquals(1330.25, live.bmr, 1e-6)
        assertEquals(0.0, live.dailyDelta, 1e-6)
        assertNull(live.weeklyRateKg)
        assertEquals(plan.kcalTarget, live.kcalTarget)
        assertEquals(plan.proteinTargetG, live.proteinTargetG)
        assertEquals(plan.fatTargetG, live.fatTargetG)
        assertEquals(plan.carbsTargetG, live.carbsTargetG)
    }

    @Test
    fun timeframeCustomMacros_computesMacroEnergyKcal() {
        val input = GoalCalculationInput.TimeframePlanInput(
            sex = Sex.MALE,
            ageYears = 30,
            weightKg = 80.0,
            heightCm = 180.0,
            activityLevel = ActivityLevel.MODERATE,
            goalDirection = GoalDirection.GAIN,
            targetWeightChangeKg = 4.0,
            timeframeWeeks = 16,
            macroOverrides = MacroSplit(proteinG = 160, carbsG = 350, fatG = 80),
            effectiveDate = date,
        )
        val plan = (calculator(input) as GoalCalculationResult.Success).plan

        val snapshot = buildGoalFormulaSnapshot(
            mode = GoalMode.TIMEFRAME_PLAN,
            timeframeDirection = GoalDirection.GAIN,
            manualDirection = GoalDirection.MAINTAIN,
            sex = Sex.MALE,
            activityLevel = ActivityLevel.MODERATE,
            timeframeCustomMacros = true,
            manualMacroMode = ManualMacroMode.BALANCED,
            activeInput = input,
            activePlan = plan,
        )

        assertTrue(snapshot.usesCustomMacros)
        val live = snapshot.liveTimeframe!!
        assertEquals(4 * 160 + 4 * 350 + 9 * 80, live.customMacrosKcal)
    }

    @Test
    fun manualPresetAndCustom_snapshotsReflectExactPresetOrCustomEnergy() {
        val manualPresetInput = GoalCalculationInput.ManualGoalInput(
            kcalTarget = 2000,
            goalDirection = GoalDirection.MAINTAIN,
            macroPreset = MacroPreset.HIGH_PROTEIN_35_35_30,
            effectiveDate = date,
        )
        val presetPlan = (calculator(manualPresetInput) as GoalCalculationResult.Success).plan
        val presetSnapshot = buildGoalFormulaSnapshot(
            mode = GoalMode.MANUAL,
            timeframeDirection = GoalDirection.LOSE,
            manualDirection = GoalDirection.MAINTAIN,
            sex = Sex.MALE,
            activityLevel = ActivityLevel.MODERATE,
            timeframeCustomMacros = false,
            manualMacroMode = ManualMacroMode.HIGH_PROTEIN,
            activeInput = manualPresetInput,
            activePlan = presetPlan,
        )

        assertFalse(presetSnapshot.usesCustomMacros)
        val livePreset = presetSnapshot.liveManual!!
        assertEquals(MacroPreset.HIGH_PROTEIN_35_35_30, livePreset.preset)
        assertEquals(175, livePreset.proteinTargetG)
        assertEquals(175, livePreset.carbsTargetG)
        assertEquals(67, livePreset.fatTargetG)
        assertNull(livePreset.customMacrosKcal)

        val customInput = GoalCalculationInput.ManualGoalInput(
            kcalTarget = 2400,
            goalDirection = GoalDirection.GAIN,
            macroSplit = MacroSplit(proteinG = 180, carbsG = 260, fatG = 70),
            effectiveDate = date,
        )
        val customPlan = (calculator(customInput) as GoalCalculationResult.Success).plan
        val customSnapshot = buildGoalFormulaSnapshot(
            mode = GoalMode.MANUAL,
            timeframeDirection = GoalDirection.LOSE,
            manualDirection = GoalDirection.GAIN,
            sex = Sex.MALE,
            activityLevel = ActivityLevel.MODERATE,
            timeframeCustomMacros = false,
            manualMacroMode = ManualMacroMode.CUSTOM,
            activeInput = customInput,
            activePlan = customPlan,
        )

        assertTrue(customSnapshot.usesCustomMacros)
        val liveCustom = customSnapshot.liveManual!!
        assertNull(liveCustom.preset)
        assertEquals(2390, liveCustom.customMacrosKcal)
    }

    @Test
    fun buildFromActiveGoal_reconstructsTimeframeAndDetectsManualMacroMode() {
        val activeTimeframe = ActiveGoal(
            effectiveDateIso = "2026-12-28",
            goalMode = GoalMode.TIMEFRAME_PLAN,
            goalDirection = GoalDirection.LOSE,
            kcalTarget = 2209,
            proteinTargetG = 144,
            carbsTargetG = 260,
            fatTargetG = 66,
            targetWeightChangeKg = 5.0,
            timeframeWeeks = 10,
        )
        val tfSnapshot = buildGoalFormulaSnapshotFromActiveGoal(
            activeGoal = activeTimeframe,
            profilePreferences = UserProfilePreferences(
                sex = Sex.MALE,
                ageYears = 30,
                heightCm = 180.0,
                activityLevel = ActivityLevel.MODERATE,
            ),
            latestWeightKg = 80.0,
            calculator = calculator,
        )
        assertNotNull(tfSnapshot.liveTimeframe)
        assertEquals(2209, tfSnapshot.liveTimeframe!!.kcalTarget)
        assertFalse(tfSnapshot.usesCustomMacros)

        val activeManualBalanced = ActiveGoal(
            effectiveDateIso = "2026-12-28",
            goalMode = GoalMode.MANUAL,
            goalDirection = GoalDirection.MAINTAIN,
            kcalTarget = 2000,
            proteinTargetG = 150,
            carbsTargetG = 200,
            fatTargetG = 67,
        )
        val balancedSnapshot = buildGoalFormulaSnapshotFromActiveGoal(
            activeGoal = activeManualBalanced,
            profilePreferences = UserProfilePreferences(),
            latestWeightKg = null,
            calculator = calculator,
        )
        assertEquals(ManualMacroMode.BALANCED, balancedSnapshot.manualMacroMode)
        assertEquals(MacroPreset.BALANCED_30_40_30, balancedSnapshot.liveManual!!.preset)

        val activeManualCustom = activeManualBalanced.copy(proteinTargetG = 190)
        val customSnapshot = buildGoalFormulaSnapshotFromActiveGoal(
            activeGoal = activeManualCustom,
            profilePreferences = UserProfilePreferences(),
            latestWeightKg = null,
            calculator = calculator,
        )
        assertEquals(ManualMacroMode.CUSTOM, customSnapshot.manualMacroMode)
        assertTrue(customSnapshot.usesCustomMacros)
        assertEquals(4 * 190 + 4 * 200 + 9 * 67, customSnapshot.liveManual!!.customMacrosKcal)
    }

    @Test
    fun incompleteDraft_leavesLiveBreakdownsNullWhilePreservingSymbolicMode() {
        val snapshot = buildGoalFormulaSnapshot(
            mode = GoalMode.TIMEFRAME_PLAN,
            timeframeDirection = GoalDirection.LOSE,
            manualDirection = GoalDirection.MAINTAIN,
            sex = Sex.FEMALE,
            activityLevel = ActivityLevel.ACTIVE,
            timeframeCustomMacros = false,
            manualMacroMode = ManualMacroMode.BALANCED,
            activeInput = null,
            activePlan = null,
        )
        assertNull(snapshot.liveTimeframe)
        assertNull(snapshot.liveManual)
        assertEquals(Sex.FEMALE, snapshot.sex)
        assertEquals(ActivityLevel.ACTIVE, snapshot.activityLevel)
    }

    @Test
    fun buildFromActiveGoal_coversNullManualHighProteinTimeframeCustomMissingProfileAndInvalidDate() {
        // 1. activeGoal == null falls back to symbolic TIMEFRAME_PLAN LOSE with profile defaults
        val nullGoalSnapshot = buildGoalFormulaSnapshotFromActiveGoal(
            activeGoal = null,
            profilePreferences = UserProfilePreferences(
                sex = Sex.FEMALE,
                activityLevel = ActivityLevel.ACTIVE,
            ),
            latestWeightKg = null,
            calculator = calculator,
        )
        assertEquals(GoalMode.TIMEFRAME_PLAN, nullGoalSnapshot.mode)
        assertEquals(GoalDirection.LOSE, nullGoalSnapshot.direction)
        assertEquals(Sex.FEMALE, nullGoalSnapshot.sex)
        assertEquals(ActivityLevel.ACTIVE, nullGoalSnapshot.activityLevel)
        assertEquals(ManualMacroMode.BALANCED, nullGoalSnapshot.manualMacroMode)
        assertFalse(nullGoalSnapshot.usesCustomMacros)
        assertNull(nullGoalSnapshot.liveTimeframe)
        assertNull(nullGoalSnapshot.liveManual)

        // 2. MANUAL HIGH_PROTEIN detection
        val hpPlan = (calculator(
            GoalCalculationInput.ManualGoalInput(
                kcalTarget = 2000,
                goalDirection = GoalDirection.LOSE,
                macroPreset = MacroPreset.HIGH_PROTEIN_35_35_30,
                effectiveDate = date,
            ),
        ) as GoalCalculationResult.Success).plan
        val activeManualHp = ActiveGoal(
            effectiveDateIso = "2026-12-28",
            goalMode = GoalMode.MANUAL,
            goalDirection = GoalDirection.LOSE,
            kcalTarget = hpPlan.kcalTarget,
            proteinTargetG = hpPlan.proteinTargetG,
            carbsTargetG = hpPlan.carbsTargetG,
            fatTargetG = hpPlan.fatTargetG,
        )
        val hpSnapshot = buildGoalFormulaSnapshotFromActiveGoal(
            activeGoal = activeManualHp,
            profilePreferences = UserProfilePreferences(),
            latestWeightKg = null,
            calculator = calculator,
        )
        assertEquals(GoalMode.MANUAL, hpSnapshot.mode)
        assertEquals(ManualMacroMode.HIGH_PROTEIN, hpSnapshot.manualMacroMode)
        assertFalse(hpSnapshot.usesCustomMacros)
        assertEquals(MacroPreset.HIGH_PROTEIN_35_35_30, hpSnapshot.liveManual!!.preset)
        assertNull(hpSnapshot.liveManual!!.customMacrosKcal)

        // 3. TIMEFRAME_PLAN with custom macro overrides differing from default formula macros
        val profile = UserProfilePreferences(
            sex = Sex.MALE,
            ageYears = 30,
            heightCm = 180.0,
            activityLevel = ActivityLevel.MODERATE,
        )
        val activeTimeframeCustom = ActiveGoal(
            effectiveDateIso = "2026-12-28",
            goalMode = GoalMode.TIMEFRAME_PLAN,
            goalDirection = GoalDirection.LOSE,
            kcalTarget = 2209,
            proteinTargetG = 180,
            carbsTargetG = 220,
            fatTargetG = 65,
            targetWeightChangeKg = 5.0,
            timeframeWeeks = 10,
        )
        val tfCustomSnapshot = buildGoalFormulaSnapshotFromActiveGoal(
            activeGoal = activeTimeframeCustom,
            profilePreferences = profile,
            latestWeightKg = 80.0,
            calculator = calculator,
        )
        assertTrue(tfCustomSnapshot.usesCustomMacros)
        assertNotNull(tfCustomSnapshot.liveTimeframe)
        assertEquals(180, tfCustomSnapshot.liveTimeframe!!.proteinTargetG)
        assertEquals(220, tfCustomSnapshot.liveTimeframe!!.carbsTargetG)
        assertEquals(65, tfCustomSnapshot.liveTimeframe!!.fatTargetG)
        assertEquals(4 * 180 + 4 * 220 + 9 * 65, tfCustomSnapshot.liveTimeframe!!.customMacrosKcal)

        // 4. TIMEFRAME_PLAN missing profile fields (age/height/weight) leaves liveTimeframe null
        val missingAgeSnapshot = buildGoalFormulaSnapshotFromActiveGoal(
            activeGoal = activeTimeframeCustom,
            profilePreferences = profile.copy(ageYears = null),
            latestWeightKg = 80.0,
            calculator = calculator,
        )
        assertEquals(GoalMode.TIMEFRAME_PLAN, missingAgeSnapshot.mode)
        assertNull(missingAgeSnapshot.liveTimeframe)
        assertFalse(missingAgeSnapshot.usesCustomMacros)

        val missingHeightSnapshot = buildGoalFormulaSnapshotFromActiveGoal(
            activeGoal = activeTimeframeCustom,
            profilePreferences = profile.copy(heightCm = null),
            latestWeightKg = 80.0,
            calculator = calculator,
        )
        assertNull(missingHeightSnapshot.liveTimeframe)

        val missingWeightSnapshot = buildGoalFormulaSnapshotFromActiveGoal(
            activeGoal = activeTimeframeCustom,
            profilePreferences = profile,
            latestWeightKg = null,
            calculator = calculator,
        )
        assertNull(missingWeightSnapshot.liveTimeframe)

        // 5. Unparseable effectiveDateIso gracefully falls back to LocalDate.now() for both modes
        val badDateTimeframeSnapshot = buildGoalFormulaSnapshotFromActiveGoal(
            activeGoal = activeTimeframeCustom.copy(
                effectiveDateIso = "not-a-date",
                proteinTargetG = 144,
                carbsTargetG = 260,
                fatTargetG = 66,
            ),
            profilePreferences = profile,
            latestWeightKg = 80.0,
            calculator = calculator,
        )
        assertNotNull(badDateTimeframeSnapshot.liveTimeframe)
        assertEquals(2209, badDateTimeframeSnapshot.liveTimeframe!!.kcalTarget)
        assertFalse(badDateTimeframeSnapshot.usesCustomMacros)

        val badDateManualSnapshot = buildGoalFormulaSnapshotFromActiveGoal(
            activeGoal = activeManualHp.copy(effectiveDateIso = "invalid-iso"),
            profilePreferences = UserProfilePreferences(),
            latestWeightKg = null,
            calculator = calculator,
        )
        assertEquals(ManualMacroMode.HIGH_PROTEIN, badDateManualSnapshot.manualMacroMode)
        assertNotNull(badDateManualSnapshot.liveManual)
    }
}
