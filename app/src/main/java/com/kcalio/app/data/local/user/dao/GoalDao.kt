package com.kcalio.app.data.local.user.dao

import androidx.room3.ColumnInfo
import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query
import androidx.room3.Transaction
import com.kcalio.app.data.local.user.entity.DailyGoalEntity
import com.kcalio.app.data.local.user.entity.DailyGoalTimeframePlanEntity
import kotlinx.coroutines.flow.Flow

data class ActiveGoalRow(
    @ColumnInfo(name = "effective_date_iso")
    val effectiveDateIso: String,
    @ColumnInfo(name = "goal_mode")
    val goalMode: String,
    @ColumnInfo(name = "goal_direction")
    val goalDirection: String,
    @ColumnInfo(name = "kcal_target")
    val kcalTarget: Int,
    @ColumnInfo(name = "protein_target_g")
    val proteinTargetG: Int,
    @ColumnInfo(name = "carbs_target_g")
    val carbsTargetG: Int,
    @ColumnInfo(name = "fat_target_g")
    val fatTargetG: Int,
    @ColumnInfo(name = "target_weight_change_kg")
    val targetWeightChangeKg: Double?,
    @ColumnInfo(name = "timeframe_weeks")
    val timeframeWeeks: Int?,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
)

@Dao
interface GoalDao {

    @Query(
        """
        SELECT
            g.effective_date_iso,
            g.goal_mode,
            g.goal_direction,
            g.kcal_target,
            g.protein_target_g,
            g.carbs_target_g,
            g.fat_target_g,
            p.target_weight_change_kg,
            p.timeframe_weeks,
            g.updated_at
        FROM daily_goals g
        LEFT JOIN daily_goal_timeframe_plans p
            ON p.effective_date_iso = g.effective_date_iso
        WHERE g.effective_date_iso <= :dateIso
        ORDER BY g.effective_date_iso DESC
        LIMIT 1
        """
    )
    fun observeActiveGoal(dateIso: String): Flow<ActiveGoalRow?>

    @Query(
        """
        SELECT
            g.effective_date_iso,
            g.goal_mode,
            g.goal_direction,
            g.kcal_target,
            g.protein_target_g,
            g.carbs_target_g,
            g.fat_target_g,
            p.target_weight_change_kg,
            p.timeframe_weeks,
            g.updated_at
        FROM daily_goals g
        LEFT JOIN daily_goal_timeframe_plans p
            ON p.effective_date_iso = g.effective_date_iso
        WHERE g.effective_date_iso <= :dateIso
        ORDER BY g.effective_date_iso DESC
        LIMIT 1
        """
    )
    suspend fun getActiveGoal(dateIso: String): ActiveGoalRow?

    @Query(
        """
        SELECT
            g.effective_date_iso,
            g.goal_mode,
            g.goal_direction,
            g.kcal_target,
            g.protein_target_g,
            g.carbs_target_g,
            g.fat_target_g,
            p.target_weight_change_kg,
            p.timeframe_weeks,
            g.updated_at
        FROM daily_goals g
        LEFT JOIN daily_goal_timeframe_plans p
            ON p.effective_date_iso = g.effective_date_iso
        ORDER BY g.effective_date_iso ASC
        """
    )
    suspend fun getAllGoalsWithTimeframePlans(): List<ActiveGoalRow>

    @Query(
        """
        SELECT
            g.effective_date_iso,
            g.goal_mode,
            g.goal_direction,
            g.kcal_target,
            g.protein_target_g,
            g.carbs_target_g,
            g.fat_target_g,
            p.target_weight_change_kg,
            p.timeframe_weeks,
            g.updated_at
        FROM daily_goals g
        LEFT JOIN daily_goal_timeframe_plans p
            ON p.effective_date_iso = g.effective_date_iso
        WHERE g.effective_date_iso <= :endDateIso
        ORDER BY g.effective_date_iso ASC
        """
    )
    fun observeGoalsUpTo(endDateIso: String): Flow<List<ActiveGoalRow>>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertGoal(entity: DailyGoalEntity)

    @Query(
        """
        UPDATE daily_goals
        SET goal_mode = :goalMode,
            goal_direction = :goalDirection,
            kcal_target = :kcalTarget,
            protein_target_g = :proteinTargetG,
            carbs_target_g = :carbsTargetG,
            fat_target_g = :fatTargetG,
            updated_at = :updatedAt
        WHERE effective_date_iso = :effectiveDateIso
        """
    )
    suspend fun updateGoal(
        effectiveDateIso: String,
        goalMode: String,
        goalDirection: String,
        kcalTarget: Int,
        proteinTargetG: Int,
        carbsTargetG: Int,
        fatTargetG: Int,
        updatedAt: Long,
    ): Int

    @Transaction
    suspend fun upsertGoal(
        effectiveDateIso: String,
        goalMode: String,
        goalDirection: String,
        kcalTarget: Int,
        proteinTargetG: Int,
        carbsTargetG: Int,
        fatTargetG: Int,
        updatedAt: Long,
    ) {
        val updatedRows = updateGoal(
            effectiveDateIso = effectiveDateIso,
            goalMode = goalMode,
            goalDirection = goalDirection,
            kcalTarget = kcalTarget,
            proteinTargetG = proteinTargetG,
            carbsTargetG = carbsTargetG,
            fatTargetG = fatTargetG,
            updatedAt = updatedAt,
        )
        if (updatedRows == 0) {
            insertGoal(
                DailyGoalEntity(
                    effectiveDateIso = effectiveDateIso,
                    goalMode = goalMode,
                    goalDirection = goalDirection,
                    kcalTarget = kcalTarget,
                    proteinTargetG = proteinTargetG,
                    carbsTargetG = carbsTargetG,
                    fatTargetG = fatTargetG,
                    updatedAt = updatedAt,
                )
            )
        }
    }

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertTimeframePlan(entity: DailyGoalTimeframePlanEntity)

    @Query(
        """
        UPDATE daily_goal_timeframe_plans
        SET target_weight_change_kg = :targetWeightChangeKg,
            timeframe_weeks = :timeframeWeeks
        WHERE effective_date_iso = :effectiveDateIso
        """
    )
    suspend fun updateTimeframePlan(
        effectiveDateIso: String,
        targetWeightChangeKg: Double,
        timeframeWeeks: Int,
    ): Int

    @Transaction
    suspend fun upsertTimeframePlan(
        effectiveDateIso: String,
        targetWeightChangeKg: Double,
        timeframeWeeks: Int,
    ) {
        val updatedRows = updateTimeframePlan(
            effectiveDateIso = effectiveDateIso,
            targetWeightChangeKg = targetWeightChangeKg,
            timeframeWeeks = timeframeWeeks,
        )
        if (updatedRows == 0) {
            insertTimeframePlan(
                DailyGoalTimeframePlanEntity(
                    effectiveDateIso = effectiveDateIso,
                    targetWeightChangeKg = targetWeightChangeKg,
                    timeframeWeeks = timeframeWeeks,
                )
            )
        }
    }

    @Query("DELETE FROM daily_goal_timeframe_plans WHERE effective_date_iso = :effectiveDateIso")
    suspend fun deleteTimeframePlan(effectiveDateIso: String)
}
