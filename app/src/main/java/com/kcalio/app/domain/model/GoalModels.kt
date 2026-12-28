package com.kcalio.app.domain.model

import java.time.LocalDate

enum class Sex {
    MALE,
    FEMALE,
}

enum class ActivityLevel(val multiplier: Double) {
    SEDENTARY(1.2),
    LIGHT(1.375),
    MODERATE(1.55),
    ACTIVE(1.725),
}

enum class GoalMode {
    TIMEFRAME_PLAN,
    MANUAL,
}

enum class GoalDirection {
    LOSE,
    MAINTAIN,
    GAIN,
}

enum class MacroPreset(
    val proteinPct: Double,
    val carbsPct: Double,
    val fatPct: Double,
) {
    BALANCED_30_40_30(0.30, 0.40, 0.30),
    HIGH_PROTEIN_35_35_30(0.35, 0.35, 0.30),
}

data class MacroSplit(
    val proteinG: Int,
    val carbsG: Int,
    val fatG: Int,
)

sealed interface GoalSafetyWarning {
    data class LowCalorieTarget(
        val kcalTarget: Int,
        val recommendedMinKcal: Int,
        val suggestedTimeframeWeeks: Int?,
    ) : GoalSafetyWarning

    data class RapidWeightLossRate(
        val weeklyRateKg: Double,
        val maxSafeWeeklyRateKg: Double = 1.0,
        val suggestedTimeframeWeeks: Int?,
    ) : GoalSafetyWarning
}

sealed interface GoalCalculationInput {
    val effectiveDate: LocalDate

    data class TimeframePlanInput(
        val sex: Sex,
        val ageYears: Int,
        val weightKg: Double,
        val heightCm: Double,
        val activityLevel: ActivityLevel,
        val goalDirection: GoalDirection,
        val targetWeightChangeKg: Double? = null,
        val timeframeWeeks: Int? = null,
        val macroOverrides: MacroSplit? = null,
        override val effectiveDate: LocalDate = LocalDate.now(),
    ) : GoalCalculationInput

    data class ManualGoalInput(
        val kcalTarget: Int,
        val goalDirection: GoalDirection = GoalDirection.MAINTAIN,
        val macroSplit: MacroSplit? = null,
        val macroPreset: MacroPreset = MacroPreset.BALANCED_30_40_30,
        override val effectiveDate: LocalDate = LocalDate.now(),
    ) : GoalCalculationInput
}

sealed interface GoalValidationError {
    data class NonPositiveCalorieTarget(val computedKcal: Int) : GoalValidationError
    data object InvalidBodyMetrics : GoalValidationError
    data object InvalidTimeframeParameters : GoalValidationError
    data object InvalidMacros : GoalValidationError
}

data class GoalPlan(
    val effectiveDateIso: String,
    val goalMode: GoalMode,
    val goalDirection: GoalDirection,
    val kcalTarget: Int,
    val proteinTargetG: Int,
    val carbsTargetG: Int,
    val fatTargetG: Int,
    val targetWeightChangeKg: Double? = null,
    val timeframeWeeks: Int? = null,
    val bmr: Double? = null,
    val tdee: Double? = null,
    val weeklyRateKg: Double? = null,
    val projectedFinishDateIso: String? = null,
    val safetyWarnings: List<GoalSafetyWarning> = emptyList(),
)

sealed interface GoalCalculationResult {
    data class Success(val plan: GoalPlan) : GoalCalculationResult
    data class Invalid(val error: GoalValidationError) : GoalCalculationResult
}

data class ActiveGoal(
    val effectiveDateIso: String,
    val goalMode: GoalMode,
    val goalDirection: GoalDirection,
    val kcalTarget: Int,
    val proteinTargetG: Int,
    val carbsTargetG: Int,
    val fatTargetG: Int,
    val targetWeightChangeKg: Double? = null,
    val timeframeWeeks: Int? = null,
    val updatedAt: Long = 0L,
) {
    val weeklyRateKg: Double?
        get() = if (targetWeightChangeKg != null && timeframeWeeks != null && timeframeWeeks > 0) {
            targetWeightChangeKg / timeframeWeeks
        } else {
            null
        }

    val projectedFinishDateIso: String?
        get() = timeframeWeeks?.let {
            LocalDate.parse(effectiveDateIso).plusWeeks(it.toLong()).toString()
        }
}
