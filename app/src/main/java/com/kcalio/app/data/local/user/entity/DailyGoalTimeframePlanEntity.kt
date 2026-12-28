package com.kcalio.app.data.local.user.entity

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.ForeignKey
import androidx.room3.PrimaryKey

@Entity(
    tableName = "daily_goal_timeframe_plans",
    foreignKeys = [
        ForeignKey(
            entity = DailyGoalEntity::class,
            parentColumns = ["effective_date_iso"],
            childColumns = ["effective_date_iso"],
            onUpdate = ForeignKey.NO_ACTION,
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class DailyGoalTimeframePlanEntity(
    @PrimaryKey
    @ColumnInfo(name = "effective_date_iso")
    val effectiveDateIso: String,
    @ColumnInfo(name = "target_weight_change_kg")
    val targetWeightChangeKg: Double,
    @ColumnInfo(name = "timeframe_weeks")
    val timeframeWeeks: Int,
)
