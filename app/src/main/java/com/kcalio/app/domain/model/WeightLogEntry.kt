package com.kcalio.app.domain.model

data class WeightLogEntry(
    val dateIso: String,
    val weightKg: Double,
    val updatedAt: Long = 0L,
)
