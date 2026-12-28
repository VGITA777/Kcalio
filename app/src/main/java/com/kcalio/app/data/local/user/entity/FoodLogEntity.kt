package com.kcalio.app.data.local.user.entity

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.Index
import androidx.room3.PrimaryKey

@Entity(
    tableName = "food_logs",
    indices = [
        Index(
            name = "idx_food_logs_active_date",
            value = ["deleted_at", "date_iso", "created_at"],
        ),
    ],
)
data class FoodLogEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "id")
    val id: Long = 0L,
    @ColumnInfo(name = "date_iso")
    val dateIso: String,
    @ColumnInfo(name = "meal_slot")
    val mealSlot: String,
    @ColumnInfo(name = "food_name")
    val foodName: String,
    @ColumnInfo(name = "grams")
    val grams: Double,
    @ColumnInfo(name = "kcal")
    val kcal: Double,
    @ColumnInfo(name = "protein_g")
    val proteinG: Double,
    @ColumnInfo(name = "carbs_g")
    val carbsG: Double,
    @ColumnInfo(name = "fat_g")
    val fatG: Double,
    @ColumnInfo(name = "ai_source")
    val aiSource: String,
    @ColumnInfo(name = "notes", defaultValue = "''")
    val notes: String = "",
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
    @ColumnInfo(name = "deleted_at")
    val deletedAt: Long? = null,
)
