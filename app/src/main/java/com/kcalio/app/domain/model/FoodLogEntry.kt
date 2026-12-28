package com.kcalio.app.domain.model

data class FoodLogEntry(
    val id: Long,
    val dateIso: String,
    val mealSlot: MealSlot,
    val foodName: String,
    val grams: Double,
    val kcal: Double,
    val proteinG: Double,
    val carbsG: Double,
    val fatG: Double,
    val aiSource: AiSource,
    val notes: String = "",
    val catalogFoodId: Long? = null,
    val customFoodId: Long? = null,
    val portionQuantity: Double? = null,
    val portionUnit: String? = null,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
)

data class DailyNutritionSummary(
    val dateIso: String,
    val totalKcal: Double = 0.0,
    val totalProteinG: Double = 0.0,
    val totalCarbsG: Double = 0.0,
    val totalFatG: Double = 0.0,
    val entryCount: Int = 0,
)

data class LoggedDaySummary(
    val dateIso: String,
    val totalKcal: Double,
    val entryCount: Int,
)
