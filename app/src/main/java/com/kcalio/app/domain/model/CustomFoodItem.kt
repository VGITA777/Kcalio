package com.kcalio.app.domain.model

data class CustomFoodItem(
    val id: Long,
    val name: String,
    val brand: String = "",
    val kcalPer100g: Double,
    val proteinPer100g: Double,
    val carbsPer100g: Double,
    val fatPer100g: Double,
    val defaultServingLabel: String = "100g",
    val defaultServingGrams: Double = 100.0,
    val isFavorite: Boolean = false,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
)
