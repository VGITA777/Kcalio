package com.kcalio.app.data.local.user.entity

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.ForeignKey
import androidx.room3.PrimaryKey

@Entity(
    tableName = "food_log_portions",
    foreignKeys = [
        ForeignKey(
            entity = FoodLogEntity::class,
            parentColumns = ["id"],
            childColumns = ["food_log_id"],
            onUpdate = ForeignKey.NO_ACTION,
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class FoodLogPortionEntity(
    @PrimaryKey
    @ColumnInfo(name = "food_log_id")
    val foodLogId: Long,
    @ColumnInfo(name = "quantity")
    val quantity: Double,
    @ColumnInfo(name = "unit_label")
    val unitLabel: String,
)
