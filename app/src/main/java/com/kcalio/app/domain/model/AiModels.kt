package com.kcalio.app.domain.model

import kotlinx.serialization.Serializable

@Serializable
data class ParsedMealResult(
    val items: List<ParsedFoodItem>,
)

@Serializable
data class ParsedFoodItem(
    val name: String,
    val estimatedGrams: Double,
    val kcal: Double,
    val proteinG: Double,
    val carbsG: Double,
    val fatG: Double,
    val assumptions: String = "",
    val confidence: ConfidenceLevel = ConfidenceLevel.MEDIUM,
    val servingQuantity: Double? = null,
    val servingUnit: String? = null,
)

@Serializable
enum class ConfidenceLevel {
    HIGH,
    MEDIUM,
    LOW,
}

data class AiUsageSummary(
    val totalCount: Int = 0,
    val successCount: Int = 0,
    val failureCount: Int = 0,
)
