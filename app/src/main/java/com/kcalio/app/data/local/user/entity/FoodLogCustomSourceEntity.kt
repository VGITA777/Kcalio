package com.kcalio.app.data.local.user.entity

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.ForeignKey
import androidx.room3.Index
import androidx.room3.PrimaryKey

@Entity(
    tableName = "food_log_custom_sources",
    foreignKeys = [
        ForeignKey(
            entity = FoodLogEntity::class,
            parentColumns = ["id"],
            childColumns = ["food_log_id"],
            onUpdate = ForeignKey.NO_ACTION,
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = CustomFoodEntity::class,
            parentColumns = ["id"],
            childColumns = ["custom_food_id"],
            onUpdate = ForeignKey.NO_ACTION,
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(
            name = "idx_food_log_custom_sources_food_id",
            value = ["custom_food_id"],
        ),
    ],
)
data class FoodLogCustomSourceEntity(
    @PrimaryKey
    @ColumnInfo(name = "food_log_id")
    val foodLogId: Long,
    @ColumnInfo(name = "custom_food_id")
    val customFoodId: Long,
)
