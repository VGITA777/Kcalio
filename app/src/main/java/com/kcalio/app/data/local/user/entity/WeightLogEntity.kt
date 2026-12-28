package com.kcalio.app.data.local.user.entity

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.Index
import androidx.room3.PrimaryKey

@Entity(
    tableName = "weight_logs",
    indices = [
        Index(
            name = "idx_weight_logs_active_date",
            value = ["deleted_at", "date_iso", "weight_kg"],
        ),
    ],
)
data class WeightLogEntity(
    @PrimaryKey
    @ColumnInfo(name = "date_iso")
    val dateIso: String,
    @ColumnInfo(name = "weight_kg")
    val weightKg: Double,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
    @ColumnInfo(name = "deleted_at")
    val deletedAt: Long? = null,
)
