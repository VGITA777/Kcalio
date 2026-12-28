package com.kcalio.app.domain.usecase

import com.kcalio.app.data.local.preferences.UserPreferencesStore
import com.kcalio.app.data.repository.GoalRepository
import com.kcalio.app.data.repository.WeightRepository
import com.kcalio.app.domain.model.GoalCalculationInput
import com.kcalio.app.domain.model.GoalCalculationResult

class SaveGoalPlanUseCase(
    private val calculateGoalPlanUseCase: CalculateGoalPlanUseCase = CalculateGoalPlanUseCase(),
    private val goalRepository: GoalRepository,
    private val weightRepository: WeightRepository,
    private val userPreferencesStore: UserPreferencesStore,
) {
    suspend operator fun invoke(input: GoalCalculationInput): GoalCalculationResult {
        val result = calculateGoalPlanUseCase(input)
        if (result is GoalCalculationResult.Success) {
            goalRepository.saveGoalPlan(result.plan)
            if (input is GoalCalculationInput.TimeframePlanInput) {
                userPreferencesStore.updateProfilePreferences(
                    sex = input.sex,
                    ageYears = input.ageYears,
                    heightCm = input.heightCm,
                    activityLevel = input.activityLevel,
                )
                weightRepository.upsertWeight(
                    date = input.effectiveDate,
                    weightKg = input.weightKg,
                )
            }
        }
        return result
    }
}
