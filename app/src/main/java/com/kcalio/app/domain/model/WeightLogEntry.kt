package com.kcalio.app.domain.model

data class WeightLogEntry(
    val dateIso: String,
    val weightKg: Double,
    val updatedAt: Long = 0L,
)

data class WeightRollingAverage(
    val windowStartIso: String,
    val windowEndIso: String,
    val averageKg: Double?,
    val sampleCount: Int,
    val entries: List<WeightLogEntry>,
)
