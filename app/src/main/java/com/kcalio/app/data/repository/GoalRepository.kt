package com.kcalio.app.data.repository

import androidx.room3.withWriteTransaction
import com.kcalio.app.data.local.user.UserDatabase
import com.kcalio.app.data.local.user.dao.ActiveGoalRow
import com.kcalio.app.domain.model.ActiveGoal
import com.kcalio.app.domain.model.GoalDirection
import com.kcalio.app.domain.model.GoalMode
import com.kcalio.app.domain.model.GoalPlan
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

interface GoalRepository {
    fun observeActiveGoal(dateIso: String): Flow<ActiveGoal?>

    fun observeGoalsUpTo(endDateIso: String): Flow<List<ActiveGoal>> = flowOf(emptyList())

    suspend fun getActiveGoal(dateIso: String): ActiveGoal?

    suspend fun saveGoalPlan(plan: GoalPlan)
}

class RoomGoalRepository(
    internal val database: UserDatabase,
    private val nowEpochMs: () -> Long = System::currentTimeMillis,
) : GoalRepository {

    private val goalDao = database.goalDao()

    override fun observeActiveGoal(dateIso: String): Flow<ActiveGoal?> {
        val canonicalDate = ValidationGuards.requireCanonicalDateIso(dateIso)
        return goalDao.observeActiveGoal(canonicalDate).map { row -> row?.toDomain() }
    }

    override fun observeGoalsUpTo(endDateIso: String): Flow<List<ActiveGoal>> {
        val canonicalEnd = ValidationGuards.requireCanonicalDateIso(endDateIso, "endDateIso")
        return goalDao.observeGoalsUpTo(canonicalEnd)
            .map { rows -> rows.map { it.toDomain() } }
            .flowOn(Dispatchers.Default)
    }

    override suspend fun getActiveGoal(dateIso: String): ActiveGoal? {
        val canonicalDate = ValidationGuards.requireCanonicalDateIso(dateIso)
        return goalDao.getActiveGoal(canonicalDate)?.toDomain()
    }

    override suspend fun saveGoalPlan(plan: GoalPlan) {
        val effectiveDateIso = ValidationGuards.requireCanonicalDateIso(
            plan.effectiveDateIso,
            "effectiveDateIso",
        )
        require(plan.kcalTarget >= 1) { "kcalTarget must be >= 1, got ${plan.kcalTarget}" }
        require(plan.proteinTargetG >= 0) { "proteinTargetG must be >= 0, got ${plan.proteinTargetG}" }
        require(plan.carbsTargetG >= 0) { "carbsTargetG must be >= 0, got ${plan.carbsTargetG}" }
        require(plan.fatTargetG >= 0) { "fatTargetG must be >= 0, got ${plan.fatTargetG}" }

        val requiresTimeframeSubtype =
            plan.goalMode == GoalMode.TIMEFRAME_PLAN && plan.goalDirection != GoalDirection.MAINTAIN
        if (requiresTimeframeSubtype) {
            val weightChange = plan.targetWeightChangeKg
                ?: throw IllegalArgumentException(
                    "targetWeightChangeKg is required for TIMEFRAME_PLAN with ${plan.goalDirection}"
                )
            require(
                weightChange.isFinite() &&
                    weightChange > 0.0 &&
                    weightChange <= ValidationGuards.MAX_DOMAIN_REAL
            ) {
                "targetWeightChangeKg must be finite and in (0.0..${ValidationGuards.MAX_DOMAIN_REAL}], got $weightChange"
            }
            val weeks = plan.timeframeWeeks
                ?: throw IllegalArgumentException(
                    "timeframeWeeks is required for TIMEFRAME_PLAN with ${plan.goalDirection}"
                )
            require(weeks >= 1) { "timeframeWeeks must be >= 1, got $weeks" }
        } else {
            require(plan.targetWeightChangeKg == null && plan.timeframeWeeks == null) {
                "Timeframe parameters must be null for (${plan.goalMode}, ${plan.goalDirection})"
            }
        }

        val now = ValidationGuards.requireNonNegativeEpochMs(nowEpochMs())

        database.withWriteTransaction {
            goalDao.upsertGoal(
                effectiveDateIso = effectiveDateIso,
                goalMode = plan.goalMode.name,
                goalDirection = plan.goalDirection.name,
                kcalTarget = plan.kcalTarget,
                proteinTargetG = plan.proteinTargetG,
                carbsTargetG = plan.carbsTargetG,
                fatTargetG = plan.fatTargetG,
                updatedAt = now,
            )
            if (requiresTimeframeSubtype) {
                goalDao.upsertTimeframePlan(
                    effectiveDateIso = effectiveDateIso,
                    targetWeightChangeKg = plan.targetWeightChangeKg!!,
                    timeframeWeeks = plan.timeframeWeeks!!,
                )
            } else {
                // Finding F4: explicitly delete any stale subtype row on transition.
                goalDao.deleteTimeframePlan(effectiveDateIso = effectiveDateIso)
            }
        }
    }

    private fun ActiveGoalRow.toDomain(): ActiveGoal = ActiveGoal(
        effectiveDateIso = effectiveDateIso,
        goalMode = GoalMode.valueOf(goalMode),
        goalDirection = GoalDirection.valueOf(goalDirection),
        kcalTarget = kcalTarget,
        proteinTargetG = proteinTargetG,
        carbsTargetG = carbsTargetG,
        fatTargetG = fatTargetG,
        targetWeightChangeKg = targetWeightChangeKg,
        timeframeWeeks = timeframeWeeks,
        updatedAt = updatedAt,
    )
}
