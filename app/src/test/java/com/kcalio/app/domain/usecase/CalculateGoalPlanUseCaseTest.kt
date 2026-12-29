package com.kcalio.app.domain.usecase

import com.kcalio.app.domain.model.ActivityLevel
import com.kcalio.app.domain.model.GoalCalculationInput
import com.kcalio.app.domain.model.GoalCalculationResult
import com.kcalio.app.domain.model.GoalDirection
import com.kcalio.app.domain.model.GoalMode
import com.kcalio.app.domain.model.GoalSafetyWarning
import com.kcalio.app.domain.model.GoalValidationError
import com.kcalio.app.domain.model.MacroPreset
import com.kcalio.app.domain.model.MacroSplit
import com.kcalio.app.domain.model.Sex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import kotlin.math.roundToInt

class CalculateGoalPlanUseCaseTest {

    private val useCase = CalculateGoalPlanUseCase()

    @Test
    fun mifflinStJeor_bmrAndTdee_matchAllActivityLevelsForMaleAndFemale() {
        val date = LocalDate.of(2026, 5, 1)
        // Male: 10*80 + 6.25*180 - 5*30 + 5 = 800 + 1125 - 150 + 5 = 1780.0
        // Female: 10*60 + 6.25*165 - 5*28 - 161 = 600 + 1031.25 - 140 - 161 = 1330.25
        val cases = listOf(
            Triple(Sex.MALE, ActivityLevel.SEDENTARY, 1780.0 to (1780.0 * 1.2)),
            Triple(Sex.MALE, ActivityLevel.LIGHT, 1780.0 to (1780.0 * 1.375)),
            Triple(Sex.MALE, ActivityLevel.MODERATE, 1780.0 to (1780.0 * 1.55)),
            Triple(Sex.MALE, ActivityLevel.ACTIVE, 1780.0 to (1780.0 * 1.725)),
            Triple(Sex.FEMALE, ActivityLevel.SEDENTARY, 1330.25 to (1330.25 * 1.2)),
            Triple(Sex.FEMALE, ActivityLevel.LIGHT, 1330.25 to (1330.25 * 1.375)),
            Triple(Sex.FEMALE, ActivityLevel.MODERATE, 1330.25 to (1330.25 * 1.55)),
            Triple(Sex.FEMALE, ActivityLevel.ACTIVE, 1330.25 to (1330.25 * 1.725)),
        )

        cases.forEach { (sex, activity, expected) ->
            val (expectedBmr, expectedTdee) = expected
            val weight = if (sex == Sex.MALE) 80.0 else 60.0
            val height = if (sex == Sex.MALE) 180.0 else 165.0
            val age = if (sex == Sex.MALE) 30 else 28

            val result = useCase(
                GoalCalculationInput.TimeframePlanInput(
                    sex = sex,
                    ageYears = age,
                    weightKg = weight,
                    heightCm = height,
                    activityLevel = activity,
                    goalDirection = GoalDirection.MAINTAIN,
                    effectiveDate = date,
                )
            )
            val plan = (result as GoalCalculationResult.Success).plan
            assertEquals(expectedBmr, plan.bmr!!, 1e-6)
            assertEquals(expectedTdee, plan.tdee!!, 1e-6)
            assertEquals(expectedTdee.roundToInt(), plan.kcalTarget)
            assertEquals(GoalMode.TIMEFRAME_PLAN, plan.goalMode)
            assertEquals(GoalDirection.MAINTAIN, plan.goalDirection)
            assertNull(plan.targetWeightChangeKg)
            assertNull(plan.timeframeWeeks)
            assertNull(plan.weeklyRateKg)
            assertNull(plan.projectedFinishDateIso)
            assertTrue(plan.safetyWarnings.isEmpty())
        }
    }

    @Test
    fun timeframePlan_loseAndGain_computeExactCaloriesMacrosRateAndFinishDate() {
        val effectiveDate = LocalDate.of(2026, 6, 1)

        // Male: BMR = 1780, MODERATE (1.55) -> TDEE = 2759.0
        // LOSE 5.0 kg in 10 weeks: dailyDelta = (5 * 7700) / 70 = 550.0 -> kcalTarget = 2209
        // Default macros:
        //   proteinMax = floor(2209 * 0.40 / 4.0) = 220; min(round(1.8 * 80) = 144, 220) = 144g
        //   fat = round(2209 * 0.27 / 9.0) = round(66.27) = 66g
        //   carbs = round((2209 - 144*4 - 66*9) / 4.0) = round((2209 - 576 - 594)/4.0) = round(259.75) = 260g
        val loseResult = useCase(
            GoalCalculationInput.TimeframePlanInput(
                sex = Sex.MALE,
                ageYears = 30,
                weightKg = 80.0,
                heightCm = 180.0,
                activityLevel = ActivityLevel.MODERATE,
                goalDirection = GoalDirection.LOSE,
                targetWeightChangeKg = 5.0,
                timeframeWeeks = 10,
                effectiveDate = effectiveDate,
            )
        )
        val losePlan = (loseResult as GoalCalculationResult.Success).plan
        assertEquals(2209, losePlan.kcalTarget)
        assertEquals(144, losePlan.proteinTargetG)
        assertEquals(66, losePlan.fatTargetG)
        assertEquals(260, losePlan.carbsTargetG)
        assertEquals(0.5, losePlan.weeklyRateKg!!, 1e-9)
        assertEquals("2026-08-10", losePlan.projectedFinishDateIso)
        assertTrue(losePlan.safetyWarnings.isEmpty())

        // GAIN 4.0 kg in 16 weeks: dailyDelta = (4 * 7700) / (16 * 7) = 275.0 -> kcalTarget = 3034
        val gainResult = useCase(
            GoalCalculationInput.TimeframePlanInput(
                sex = Sex.MALE,
                ageYears = 30,
                weightKg = 80.0,
                heightCm = 180.0,
                activityLevel = ActivityLevel.MODERATE,
                goalDirection = GoalDirection.GAIN,
                targetWeightChangeKg = 4.0,
                timeframeWeeks = 16,
                effectiveDate = effectiveDate,
            )
        )
        val gainPlan = (gainResult as GoalCalculationResult.Success).plan
        assertEquals(3034, gainPlan.kcalTarget)
        assertEquals(0.25, gainPlan.weeklyRateKg!!, 1e-9)
        assertEquals("2026-09-21", gainPlan.projectedFinishDateIso)
        assertTrue(gainPlan.safetyWarnings.isEmpty())

        // Verify protein cap at 40% kcal & carbs >= 0 clamp on lower calorie target with high weight
        // Male 150 kg, 175 cm, age 40, SEDENTARY: BMR = 1500 + 1093.75 - 200 + 5 = 2398.75, TDEE = 2878.5
        // Lose 7.0 kg in 7 weeks -> delta = 1100 -> kcalTarget = 1779
        // 1.8 * 150 = 270g (> 40% cap = floor(1779 * 0.4 / 4) = 177g) -> protein capped at 177g
        val cappedProteinResult = useCase(
            GoalCalculationInput.TimeframePlanInput(
                sex = Sex.MALE,
                ageYears = 40,
                weightKg = 150.0,
                heightCm = 175.0,
                activityLevel = ActivityLevel.SEDENTARY,
                goalDirection = GoalDirection.LOSE,
                targetWeightChangeKg = 7.0,
                timeframeWeeks = 7,
                effectiveDate = effectiveDate,
            )
        )
        val cappedPlan = (cappedProteinResult as GoalCalculationResult.Success).plan
        assertEquals(1779, cappedPlan.kcalTarget)
        assertEquals(177, cappedPlan.proteinTargetG)
        assertTrue(cappedPlan.carbsTargetG >= 0)
    }

    @Test
    fun timeframePlan_safetyWarnings_emitForLowCaloriesAndRapidLossWithoutBlocking() {
        // Female BMR=1330.25, SEDENTARY TDEE=1596.3
        // Lose 3.0 kg in 6 weeks (0.5 kg/wk -> no rapid warning, dailyDelta=550 -> kcal=1046 < 1200)
        // Suggested weeks = ceil((3 * 7700) / ((1596.3 - 1200) * 7)) = ceil(23100 / 2774.1) = 9
        val femaleLowKcal = useCase(
            GoalCalculationInput.TimeframePlanInput(
                sex = Sex.FEMALE,
                ageYears = 28,
                weightKg = 60.0,
                heightCm = 165.0,
                activityLevel = ActivityLevel.SEDENTARY,
                goalDirection = GoalDirection.LOSE,
                targetWeightChangeKg = 3.0,
                timeframeWeeks = 6,
            )
        )
        val femalePlan = (femaleLowKcal as GoalCalculationResult.Success).plan
        assertEquals(1046, femalePlan.kcalTarget)
        assertEquals(
            listOf(
                GoalSafetyWarning.LowCalorieTarget(
                    kcalTarget = 1046,
                    recommendedMinKcal = 1200,
                    suggestedTimeframeWeeks = 9,
                )
            ),
            femalePlan.safetyWarnings,
        )

        // Male BMR=1780, SEDENTARY TDEE=2136.0
        // Lose 6.0 kg in 4 weeks -> rate = 1.5 kg/wk (> 1.0), dailyDelta = 1650 -> kcal = 486 (< 1500)
        // Suggested low-kcal weeks = ceil((6 * 7700) / ((2136 - 1500) * 7)) = ceil(46200 / 4452) = 11
        // Suggested rapid-loss weeks = ceil(6.0) = 6
        val maleBothWarnings = useCase(
            GoalCalculationInput.TimeframePlanInput(
                sex = Sex.MALE,
                ageYears = 30,
                weightKg = 80.0,
                heightCm = 180.0,
                activityLevel = ActivityLevel.SEDENTARY,
                goalDirection = GoalDirection.LOSE,
                targetWeightChangeKg = 6.0,
                timeframeWeeks = 4,
            )
        )
        val malePlan = (maleBothWarnings as GoalCalculationResult.Success).plan
        assertEquals(486, malePlan.kcalTarget)
        assertEquals(2, malePlan.safetyWarnings.size)
        assertTrue(
            malePlan.safetyWarnings.contains(
                GoalSafetyWarning.LowCalorieTarget(
                    kcalTarget = 486,
                    recommendedMinKcal = 1500,
                    suggestedTimeframeWeeks = 11,
                )
            )
        )
        assertTrue(
            malePlan.safetyWarnings.contains(
                GoalSafetyWarning.RapidWeightLossRate(
                    weeklyRateKg = 1.5,
                    maxSafeWeeklyRateKg = 1.0,
                    suggestedTimeframeWeeks = 6,
                )
            )
        )

        // GAIN > 1.0 kg/wk does NOT trigger RapidWeightLossRate
        val rapidGain = useCase(
            GoalCalculationInput.TimeframePlanInput(
                sex = Sex.MALE,
                ageYears = 30,
                weightKg = 80.0,
                heightCm = 180.0,
                activityLevel = ActivityLevel.SEDENTARY,
                goalDirection = GoalDirection.GAIN,
                targetWeightChangeKg = 4.0,
                timeframeWeeks = 2,
            )
        )
        assertTrue((rapidGain as GoalCalculationResult.Success).plan.safetyWarnings.isEmpty())
    }

    @Test
    fun timeframePlan_nonPositiveTargetAndInvalidInputs_returnInvalidWithoutClamping() {
        // Extreme deficit: TDEE = 2136, lose 10 kg in 2 weeks (delta=5500 -> kcal = -3364 <= 0)
        val nonPositive = useCase(
            GoalCalculationInput.TimeframePlanInput(
                sex = Sex.MALE,
                ageYears = 30,
                weightKg = 80.0,
                heightCm = 180.0,
                activityLevel = ActivityLevel.SEDENTARY,
                goalDirection = GoalDirection.LOSE,
                targetWeightChangeKg = 10.0,
                timeframeWeeks = 2,
            )
        )
        assertEquals(
            GoalCalculationResult.Invalid(GoalValidationError.NonPositiveCalorieTarget(-3364)),
            nonPositive,
        )

        // MAINTAIN with non-null timeframe parameters
        val maintainWithChange = useCase(
            GoalCalculationInput.TimeframePlanInput(
                sex = Sex.FEMALE,
                ageYears = 30,
                weightKg = 60.0,
                heightCm = 165.0,
                activityLevel = ActivityLevel.LIGHT,
                goalDirection = GoalDirection.MAINTAIN,
                targetWeightChangeKg = 2.0,
                timeframeWeeks = null,
            )
        )
        assertEquals(
            GoalCalculationResult.Invalid(GoalValidationError.InvalidTimeframeParameters),
            maintainWithChange,
        )

        val maintainWithWeeks = useCase(
            GoalCalculationInput.TimeframePlanInput(
                sex = Sex.FEMALE,
                ageYears = 30,
                weightKg = 60.0,
                heightCm = 165.0,
                activityLevel = ActivityLevel.LIGHT,
                goalDirection = GoalDirection.MAINTAIN,
                targetWeightChangeKg = null,
                timeframeWeeks = 4,
            )
        )
        assertEquals(
            GoalCalculationResult.Invalid(GoalValidationError.InvalidTimeframeParameters),
            maintainWithWeeks,
        )

        // Invalid LOSE/GAIN parameters
        val invalidTimeframeCases = listOf(
            null to 10,
            5.0 to null,
            0.0 to 10,
            -2.0 to 10,
            Double.NaN to 10,
            2_000_000_000.0 to 10,
            5.0 to 0,
            5.0 to -1,
        )
        invalidTimeframeCases.forEach { (change, weeks) ->
            val res = useCase(
                GoalCalculationInput.TimeframePlanInput(
                    sex = Sex.MALE,
                    ageYears = 30,
                    weightKg = 80.0,
                    heightCm = 180.0,
                    activityLevel = ActivityLevel.MODERATE,
                    goalDirection = GoalDirection.LOSE,
                    targetWeightChangeKg = change,
                    timeframeWeeks = weeks,
                )
            )
            assertEquals(
                "Failed for change=$change, weeks=$weeks",
                GoalCalculationResult.Invalid(GoalValidationError.InvalidTimeframeParameters),
                res,
            )
        }

        // Invalid body metrics
        val invalidMetricCases = listOf(
            Triple(0, 70.0, 170.0),
            Triple(121, 70.0, 170.0),
            Triple(30, 0.9, 170.0),
            Triple(30, 700.1, 170.0),
            Triple(30, Double.NaN, 170.0),
            Triple(30, 70.0, 49.9),
            Triple(30, 70.0, 300.1),
            Triple(30, 70.0, Double.POSITIVE_INFINITY),
        )
        invalidMetricCases.forEach { (age, weight, height) ->
            val res = useCase(
                GoalCalculationInput.TimeframePlanInput(
                    sex = Sex.MALE,
                    ageYears = age,
                    weightKg = weight,
                    heightCm = height,
                    activityLevel = ActivityLevel.MODERATE,
                    goalDirection = GoalDirection.MAINTAIN,
                )
            )
            assertEquals(
                "Failed for age=$age, weight=$weight, height=$height",
                GoalCalculationResult.Invalid(GoalValidationError.InvalidBodyMetrics),
                res,
            )
        }

        // Negative macro override
        val badMacroOverride = useCase(
            GoalCalculationInput.TimeframePlanInput(
                sex = Sex.MALE,
                ageYears = 30,
                weightKg = 80.0,
                heightCm = 180.0,
                activityLevel = ActivityLevel.MODERATE,
                goalDirection = GoalDirection.MAINTAIN,
                macroOverrides = MacroSplit(proteinG = 150, carbsG = -1, fatG = 60),
            )
        )
        assertEquals(
            GoalCalculationResult.Invalid(GoalValidationError.InvalidMacros),
            badMacroOverride,
        )
    }

    @Test
    fun manualMode_supportsPresetsOverridesDirectionsAndRejectsNonPositiveKcal() {
        val date = LocalDate.of(2026, 7, 1)

        // Default BALANCED_30_40_30 preset on 2000 kcal -> P=150g, C=200g, F=67g
        val balanced = useCase(
            GoalCalculationInput.ManualGoalInput(
                kcalTarget = 2000,
                effectiveDate = date,
            )
        )
        val balancedPlan = (balanced as GoalCalculationResult.Success).plan
        assertEquals(GoalMode.MANUAL, balancedPlan.goalMode)
        assertEquals(GoalDirection.MAINTAIN, balancedPlan.goalDirection)
        assertEquals(2000, balancedPlan.kcalTarget)
        assertEquals(150, balancedPlan.proteinTargetG)
        assertEquals(200, balancedPlan.carbsTargetG)
        assertEquals(67, balancedPlan.fatTargetG)
        assertNull(balancedPlan.targetWeightChangeKg)
        assertNull(balancedPlan.timeframeWeeks)
        assertNull(balancedPlan.bmr)
        assertNull(balancedPlan.tdee)
        assertNull(balancedPlan.weeklyRateKg)
        assertNull(balancedPlan.projectedFinishDateIso)
        assertTrue(balancedPlan.safetyWarnings.isEmpty())

        // HIGH_PROTEIN_35_35_30 preset on 2000 kcal -> P=175g, C=175g, F=67g
        val highProtein = useCase(
            GoalCalculationInput.ManualGoalInput(
                kcalTarget = 2000,
                goalDirection = GoalDirection.LOSE,
                macroPreset = MacroPreset.HIGH_PROTEIN_35_35_30,
                effectiveDate = date,
            )
        )
        val hpPlan = (highProtein as GoalCalculationResult.Success).plan
        assertEquals(GoalDirection.LOSE, hpPlan.goalDirection)
        assertEquals(175, hpPlan.proteinTargetG)
        assertEquals(175, hpPlan.carbsTargetG)
        assertEquals(67, hpPlan.fatTargetG)

        // Explicit macro override + GAIN direction
        val override = useCase(
            GoalCalculationInput.ManualGoalInput(
                kcalTarget = 1,
                goalDirection = GoalDirection.GAIN,
                macroSplit = MacroSplit(proteinG = 0, carbsG = 0, fatG = 0),
                effectiveDate = date,
            )
        )
        val overridePlan = (override as GoalCalculationResult.Success).plan
        assertEquals(1, overridePlan.kcalTarget)
        assertEquals(GoalDirection.GAIN, overridePlan.goalDirection)
        assertEquals(0, overridePlan.proteinTargetG)

        // Reject kcalTarget <= 0
        listOf(0, -500).forEach { badKcal ->
            assertEquals(
                GoalCalculationResult.Invalid(GoalValidationError.NonPositiveCalorieTarget(badKcal)),
                useCase(GoalCalculationInput.ManualGoalInput(kcalTarget = badKcal)),
            )
        }

        // Reject negative macro split
        assertEquals(
            GoalCalculationResult.Invalid(GoalValidationError.InvalidMacros),
            useCase(
                GoalCalculationInput.ManualGoalInput(
                    kcalTarget = 1800,
                    macroSplit = MacroSplit(proteinG = -10, carbsG = 200, fatG = 50),
                )
            ),
        )
    }

    @Test
    fun timeframePlan_roundingThresholdsValidBodyBoundariesAndHugeGainClamping() {
        val date = LocalDate.of(2026, 7, 15)

        // 0.4 vs 0.5 rounding check on TDEE (MAINTAIN):
        // Female weight=60, height=160, age=30, SEDENTARY (1.2):
        //   BMR = 600 + 1000 - 150 - 161 = 1289.0; TDEE = 1289 * 1.2 = 1546.8 -> 1547
        // For exact .4: Male weight=70, height=170, age=30, SEDENTARY (1.2):
        //   BMR = 700 + 1062.5 - 150 + 5 = 1617.5; TDEE = 1617.5 * 1.2 = 1941.0
        //   Use LOSE delta = 1941.0 - 1900.4 = 40.6 -> targetWeightChangeKg = (40.6 * 7) / 7700 = 0.03690909...
        val roundDown = useCase(
            GoalCalculationInput.TimeframePlanInput(
                sex = Sex.MALE,
                ageYears = 30,
                weightKg = 70.0,
                heightCm = 170.0,
                activityLevel = ActivityLevel.SEDENTARY,
                goalDirection = GoalDirection.LOSE,
                targetWeightChangeKg = 40.6 / 1100.0,
                timeframeWeeks = 1,
                effectiveDate = date,
            )
        ) as GoalCalculationResult.Success
        assertEquals(1900, roundDown.plan.kcalTarget)

        // Exact .5 rounds up (roundToInt):
        // Male BMR = 1617.5, TDEE = 1941.0; LOSE delta = 40.5 -> 1900.5 -> 1901
        val roundUp = useCase(
            GoalCalculationInput.TimeframePlanInput(
                sex = Sex.MALE,
                ageYears = 30,
                weightKg = 70.0,
                heightCm = 170.0,
                activityLevel = ActivityLevel.SEDENTARY,
                goalDirection = GoalDirection.LOSE,
                targetWeightChangeKg = 40.5 / 1100.0,
                timeframeWeeks = 1,
                effectiveDate = date,
            )
        ) as GoalCalculationResult.Success
        assertEquals(1901, roundUp.plan.kcalTarget)

        // Valid body-metric boundaries: age 1/120, weight 1.0/700.0, height 50.0/300.0
        val boundaryCases = listOf(
            Triple(1, 1.0, 50.0),
            Triple(120, 700.0, 300.0),
        )
        boundaryCases.forEach { (age, weight, height) ->
            val res = useCase(
                GoalCalculationInput.TimeframePlanInput(
                    sex = Sex.MALE,
                    ageYears = age,
                    weightKg = weight,
                    heightCm = height,
                    activityLevel = ActivityLevel.MODERATE,
                    goalDirection = GoalDirection.MAINTAIN,
                    effectiveDate = date,
                )
            )
            assertTrue(
                "Expected Success for boundary age=$age, weight=$weight, height=$height, got $res",
                res is GoalCalculationResult.Success,
            )
        }

        // Exact safety warning thresholds:
        // 1) weeklyRateKg == 1.0 does NOT trigger RapidWeightLossRate
        // Male 80kg, 180cm, 30, ACTIVE (1.725): BMR=1780, TDEE=3070.5
        // Lose 2.0 kg in 2 weeks -> rate = 1.0, dailyDelta = 1100 -> kcal = 1971 (>= 1500)
        val exactRate = useCase(
            GoalCalculationInput.TimeframePlanInput(
                sex = Sex.MALE,
                ageYears = 30,
                weightKg = 80.0,
                heightCm = 180.0,
                activityLevel = ActivityLevel.ACTIVE,
                goalDirection = GoalDirection.LOSE,
                targetWeightChangeKg = 2.0,
                timeframeWeeks = 2,
                effectiveDate = date,
            )
        ) as GoalCalculationResult.Success
        assertEquals(1.0, exactRate.plan.weeklyRateKg!!, 1e-9)
        assertTrue(exactRate.plan.safetyWarnings.isEmpty())

        // Just above 1.0 kg/wk DOES trigger RapidWeightLossRate
        val aboveRate = useCase(
            GoalCalculationInput.TimeframePlanInput(
                sex = Sex.MALE,
                ageYears = 30,
                weightKg = 80.0,
                heightCm = 180.0,
                activityLevel = ActivityLevel.ACTIVE,
                goalDirection = GoalDirection.LOSE,
                targetWeightChangeKg = 2.02,
                timeframeWeeks = 2,
                effectiveDate = date,
            )
        ) as GoalCalculationResult.Success
        assertEquals(1, aboveRate.plan.safetyWarnings.size)
        assertTrue(aboveRate.plan.safetyWarnings.single() is GoalSafetyWarning.RapidWeightLossRate)

        // 2) Female exact 1200 kcal -> no warning; 1199 kcal -> LowCalorieTarget
        // Female 60kg, 165cm, 28, SEDENTARY (1.2): TDEE = 1596.3
        val femaleExact1200 = useCase(
            GoalCalculationInput.TimeframePlanInput(
                sex = Sex.FEMALE,
                ageYears = 28,
                weightKg = 60.0,
                heightCm = 165.0,
                activityLevel = ActivityLevel.SEDENTARY,
                goalDirection = GoalDirection.LOSE,
                targetWeightChangeKg = (1596.3 - 1200.0) / 1100.0,
                timeframeWeeks = 1,
                effectiveDate = date,
            )
        ) as GoalCalculationResult.Success
        assertEquals(1200, femaleExact1200.plan.kcalTarget)
        assertTrue(femaleExact1200.plan.safetyWarnings.isEmpty())

        val female1199 = useCase(
            GoalCalculationInput.TimeframePlanInput(
                sex = Sex.FEMALE,
                ageYears = 28,
                weightKg = 60.0,
                heightCm = 165.0,
                activityLevel = ActivityLevel.SEDENTARY,
                goalDirection = GoalDirection.LOSE,
                targetWeightChangeKg = (1596.3 - 1199.0) / 1100.0,
                timeframeWeeks = 1,
                effectiveDate = date,
            )
        ) as GoalCalculationResult.Success
        assertEquals(1199, female1199.plan.kcalTarget)
        assertTrue(female1199.plan.safetyWarnings.single() is GoalSafetyWarning.LowCalorieTarget)

        // 3) Male exact 1500 kcal -> no warning; 1499 kcal -> LowCalorieTarget
        // Male 80kg, 180cm, 30, SEDENTARY (1.2): TDEE = 2136.0
        val maleExact1500 = useCase(
            GoalCalculationInput.TimeframePlanInput(
                sex = Sex.MALE,
                ageYears = 30,
                weightKg = 80.0,
                heightCm = 180.0,
                activityLevel = ActivityLevel.SEDENTARY,
                goalDirection = GoalDirection.LOSE,
                targetWeightChangeKg = (2136.0 - 1500.0) / 1100.0,
                timeframeWeeks = 1,
                effectiveDate = date,
            )
        ) as GoalCalculationResult.Success
        assertEquals(1500, maleExact1500.plan.kcalTarget)
        assertTrue(maleExact1500.plan.safetyWarnings.isEmpty())

        val male1499 = useCase(
            GoalCalculationInput.TimeframePlanInput(
                sex = Sex.MALE,
                ageYears = 30,
                weightKg = 80.0,
                heightCm = 180.0,
                activityLevel = ActivityLevel.SEDENTARY,
                goalDirection = GoalDirection.LOSE,
                targetWeightChangeKg = (2136.0 - 1499.0) / 1100.0,
                timeframeWeeks = 1,
                effectiveDate = date,
            )
        ) as GoalCalculationResult.Success
        assertEquals(1499, male1499.plan.kcalTarget)
        assertTrue(male1499.plan.safetyWarnings.single() is GoalSafetyWarning.LowCalorieTarget)

        // Int.MAX_VALUE clamping guard on huge GAIN target (MAX_DOMAIN_REAL kg in 1 week)
        val hugeGain = useCase(
            GoalCalculationInput.TimeframePlanInput(
                sex = Sex.MALE,
                ageYears = 30,
                weightKg = 80.0,
                heightCm = 180.0,
                activityLevel = ActivityLevel.MODERATE,
                goalDirection = GoalDirection.GAIN,
                targetWeightChangeKg = 1_000_000_000.0,
                timeframeWeeks = 1,
                effectiveDate = date,
            )
        ) as GoalCalculationResult.Success
        assertEquals(Int.MAX_VALUE, hugeGain.plan.kcalTarget)
        assertTrue(hugeGain.plan.proteinTargetG >= 0)
        assertTrue(hugeGain.plan.carbsTargetG >= 0)
        assertTrue(hugeGain.plan.fatTargetG >= 0)
    }
}
