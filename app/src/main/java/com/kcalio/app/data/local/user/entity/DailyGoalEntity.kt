package com.kcalio.app.data.local.user.entity

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.PrimaryKey

@Entity(tableName = "daily_goals")
data class DailyGoalEntity(
    @PrimaryKey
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
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
)
