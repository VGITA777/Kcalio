package com.kcalio.app.domain.usecase

import com.kcalio.app.domain.model.GoalCalculationInput
import com.kcalio.app.domain.model.GoalCalculationResult
import com.kcalio.app.domain.model.GoalDirection
import com.kcalio.app.domain.model.GoalMode
import com.kcalio.app.domain.model.GoalPlan
import com.kcalio.app.domain.model.GoalSafetyWarning
import com.kcalio.app.domain.model.GoalValidationError
import com.kcalio.app.domain.model.MacroSplit
import com.kcalio.app.domain.model.Sex
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.roundToInt

class CalculateGoalPlanUseCase {

    operator fun invoke(input: GoalCalculationInput): GoalCalculationResult {
        return when (input) {
            is GoalCalculationInput.TimeframePlanInput -> calculateTimeframePlan(input)
            is GoalCalculationInput.ManualGoalInput -> calculateManualGoal(input)
        }
    }

    private fun calculateTimeframePlan(
        input: GoalCalculationInput.TimeframePlanInput,
    ): GoalCalculationResult {
        if (input.ageYears !in 1..120 ||
            !input.weightKg.isFinite() || input.weightKg !in 1.0..700.0 ||
            !input.heightCm.isFinite() || input.heightCm !in 50.0..300.0
        ) {
            return GoalCalculationResult.Invalid(GoalValidationError.InvalidBodyMetrics)
        }

        when (input.goalDirection) {
            GoalDirection.MAINTAIN -> {
                if (input.targetWeightChangeKg != null || input.timeframeWeeks != null) {
                    return GoalCalculationResult.Invalid(
                        GoalValidationError.InvalidTimeframeParameters
                    )
                }
            }

            GoalDirection.LOSE, GoalDirection.GAIN -> {
                val weightChange = input.targetWeightChangeKg
                val weeks = input.timeframeWeeks
                if (weightChange == null ||
                    !weightChange.isFinite() ||
                    weightChange <= 0.0 ||
                    weightChange > MAX_DOMAIN_REAL ||
                    weeks == null ||
                    weeks < 1
                ) {
                    return GoalCalculationResult.Invalid(
                        GoalValidationError.InvalidTimeframeParameters
                    )
                }
            }
        }

        val sexOffset = if (input.sex == Sex.MALE) 5.0 else -161.0
        val bmr = (10.0 * input.weightKg) +
            (6.25 * input.heightCm) -
            (5.0 * input.ageYears) +
            sexOffset
        val tdee = bmr * input.activityLevel.multiplier

        val dailyDelta = if (input.goalDirection == GoalDirection.MAINTAIN) {
            0.0
        } else {
            (input.targetWeightChangeKg!! * KCAL_PER_KG) / (input.timeframeWeeks!! * DAYS_PER_WEEK)
        }

        val kcalTarget = when (input.goalDirection) {
            GoalDirection.LOSE -> (tdee - dailyDelta).roundToInt()
            GoalDirection.GAIN -> (tdee + dailyDelta).roundToInt()
            GoalDirection.MAINTAIN -> tdee.roundToInt()
        }

        if (kcalTarget <= 0) {
            return GoalCalculationResult.Invalid(
                GoalValidationError.NonPositiveCalorieTarget(kcalTarget)
            )
        }

        val macros = if (input.macroOverrides != null) {
            if (!isValidMacroSplit(input.macroOverrides)) {
                return GoalCalculationResult.Invalid(GoalValidationError.InvalidMacros)
            }
            input.macroOverrides
        } else {
            val proteinMaxG = floor((kcalTarget * 0.40) / 4.0).toInt()
            val proteinG = min((1.8 * input.weightKg).roundToInt(), proteinMaxG).coerceAtLeast(0)
            val fatG = ((kcalTarget * 0.27) / 9.0).roundToInt().coerceAtLeast(0)
            val carbsG = ((kcalTarget - (proteinG * 4) - (fatG * 9)) / 4.0)
                .roundToInt()
                .coerceAtLeast(0)
            MacroSplit(proteinG = proteinG, carbsG = carbsG, fatG = fatG)
        }

        val weeklyRateKg = if (input.goalDirection == GoalDirection.MAINTAIN) {
            null
        } else {
            input.targetWeightChangeKg!! / input.timeframeWeeks!!
        }

        val projectedFinishDateIso = input.timeframeWeeks?.let { weeks ->
            input.effectiveDate.plusWeeks(weeks.toLong()).toString()
        }

        val warnings = buildList {
            val minSafeKcal = if (input.sex == Sex.FEMALE) 1200 else 1500
            if (kcalTarget < minSafeKcal) {
                val suggestedWeeks = if (
                    input.goalDirection == GoalDirection.LOSE &&
                    tdee > minSafeKcal
                ) {
                    ceil(
                        (input.targetWeightChangeKg!! * KCAL_PER_KG) /
                            ((tdee - minSafeKcal) * DAYS_PER_WEEK)
                    ).toInt()
                } else {
                    null
                }
                add(
                    GoalSafetyWarning.LowCalorieTarget(
                        kcalTarget = kcalTarget,
                        recommendedMinKcal = minSafeKcal,
                        suggestedTimeframeWeeks = suggestedWeeks,
                    )
                )
            }
            if (input.goalDirection == GoalDirection.LOSE &&
                weeklyRateKg != null &&
                weeklyRateKg > MAX_SAFE_WEEKLY_LOSS_KG
            ) {
                add(
                    GoalSafetyWarning.RapidWeightLossRate(
                        weeklyRateKg = weeklyRateKg,
                        maxSafeWeeklyRateKg = MAX_SAFE_WEEKLY_LOSS_KG,
                        suggestedTimeframeWeeks = ceil(input.targetWeightChangeKg!!).toInt(),
                    )
                )
            }
        }

        return GoalCalculationResult.Success(
            GoalPlan(
                effectiveDateIso = input.effectiveDate.toString(),
                goalMode = GoalMode.TIMEFRAME_PLAN,
                goalDirection = input.goalDirection,
                kcalTarget = kcalTarget,
                proteinTargetG = macros.proteinG,
                carbsTargetG = macros.carbsG,
                fatTargetG = macros.fatG,
                targetWeightChangeKg = input.targetWeightChangeKg,
                timeframeWeeks = input.timeframeWeeks,
                bmr = bmr,
                tdee = tdee,
                weeklyRateKg = weeklyRateKg,
                projectedFinishDateIso = projectedFinishDateIso,
                safetyWarnings = warnings,
            )
        )
    }

    private fun calculateManualGoal(
        input: GoalCalculationInput.ManualGoalInput,
    ): GoalCalculationResult {
        if (input.kcalTarget <= 0) {
            return GoalCalculationResult.Invalid(
                GoalValidationError.NonPositiveCalorieTarget(input.kcalTarget)
            )
        }

        val macros = if (input.macroSplit != null) {
            if (!isValidMacroSplit(input.macroSplit)) {
                return GoalCalculationResult.Invalid(GoalValidationError.InvalidMacros)
            }
            input.macroSplit
        } else {
            val proteinG = ((input.kcalTarget * input.macroPreset.proteinPct) / 4.0)
                .roundToInt()
                .coerceAtLeast(0)
            val fatG = ((input.kcalTarget * input.macroPreset.fatPct) / 9.0)
                .roundToInt()
                .coerceAtLeast(0)
            val carbsG = ((input.kcalTarget * input.macroPreset.carbsPct) / 4.0)
                .roundToInt()
                .coerceAtLeast(0)
            MacroSplit(proteinG = proteinG, carbsG = carbsG, fatG = fatG)
        }

        return GoalCalculationResult.Success(
            GoalPlan(
                effectiveDateIso = input.effectiveDate.toString(),
                goalMode = GoalMode.MANUAL,
                goalDirection = input.goalDirection,
                kcalTarget = input.kcalTarget,
                proteinTargetG = macros.proteinG,
                carbsTargetG = macros.carbsG,
                fatTargetG = macros.fatG,
                targetWeightChangeKg = null,
                timeframeWeeks = null,
                bmr = null,
                tdee = null,
                weeklyRateKg = null,
                projectedFinishDateIso = null,
                safetyWarnings = emptyList(),
            )
        )
    }

    private fun isValidMacroSplit(split: MacroSplit): Boolean {
        return split.proteinG >= 0 && split.carbsG >= 0 && split.fatG >= 0
    }

    private companion object {
        const val KCAL_PER_KG = 7700.0
        const val DAYS_PER_WEEK = 7.0
        const val MAX_SAFE_WEEKLY_LOSS_KG = 1.0
        const val MAX_DOMAIN_REAL = 1_000_000_000.0
    }
}
