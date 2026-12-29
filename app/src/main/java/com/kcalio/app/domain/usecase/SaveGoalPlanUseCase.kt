package com.kcalio.app.domain.usecase

import androidx.room3.withWriteTransaction
import com.kcalio.app.data.local.preferences.UserPreferencesStore
import com.kcalio.app.data.local.user.UserDatabase
import com.kcalio.app.data.repository.GoalRepository
import com.kcalio.app.data.repository.RoomGoalRepository
import com.kcalio.app.data.repository.RoomWeightRepository
import com.kcalio.app.data.repository.WeightRepository
import com.kcalio.app.domain.model.GoalCalculationInput
import com.kcalio.app.domain.model.GoalCalculationResult
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

class SaveGoalPlanUseCase(
    private val calculateGoalPlanUseCase: CalculateGoalPlanUseCase = CalculateGoalPlanUseCase(),
    private val goalRepository: GoalRepository,
    private val weightRepository: WeightRepository,
    private val userPreferencesStore: UserPreferencesStore,
    private val userDatabase: UserDatabase? = null,
) {
    suspend operator fun invoke(input: GoalCalculationInput): GoalCalculationResult {
        val result = calculateGoalPlanUseCase(input)
        if (result !is GoalCalculationResult.Success) {
            return result
        }

        if (input !is GoalCalculationInput.TimeframePlanInput) {
            goalRepository.saveGoalPlan(result.plan)
            return result
        }

        val previousProfile = runCatching { userPreferencesStore.getProfilePreferences() }.getOrNull()
        var prefsUpdated = false
        val transactionDb = resolveTransactionDatabase()

        try {
            val performWrites: suspend () -> Unit = {
                goalRepository.saveGoalPlan(result.plan)
                weightRepository.upsertWeight(
                    date = input.effectiveDate,
                    weightKg = input.weightKg,
                )
                userPreferencesStore.updateProfilePreferences(
                    sex = input.sex,
                    ageYears = input.ageYears,
                    heightCm = input.heightCm,
                    activityLevel = input.activityLevel,
                )
                prefsUpdated = true
            }

            if (transactionDb != null) {
                transactionDb.withWriteTransaction {
                    performWrites()
                }
            } else {
                performWrites()
            }
        } catch (t: Throwable) {
            if (prefsUpdated && previousProfile != null) {
                withContext(NonCancellable) {
                    runCatching {
                        userPreferencesStore.restoreProfilePreferences(previousProfile)
                    }
                }
            }
            throw t
        }
        return result
    }

    private fun resolveTransactionDatabase(): UserDatabase? {
        return userDatabase
            ?: (goalRepository as? RoomGoalRepository)?.database
            ?: (weightRepository as? RoomWeightRepository)?.database
    }
}
