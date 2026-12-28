package com.kcalio.app.data.local.user.entity

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.Index
import androidx.room3.PrimaryKey

@Entity(
    tableName = "ai_usage_logs",
    indices = [
        Index(
            name = "idx_ai_usage_engine_time",
            value = ["engine", "timestamp_epoch_ms", "success"],
        ),
    ],
)
data class AiUsageLogEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "id")
    val id: Long = 0L,
    @ColumnInfo(name = "timestamp_epoch_ms")
    val timestampEpochMs: Long,
    @ColumnInfo(name = "engine")
    val engine: String,
    @ColumnInfo(name = "success")
    val success: Boolean,
)
