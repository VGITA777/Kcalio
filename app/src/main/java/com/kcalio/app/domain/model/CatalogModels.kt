package com.kcalio.app.domain.model

enum class FoodOriginType {
    CATALOG,
    CUSTOM,
}

enum class CatalogFilter {
    ALL,
    CUSTOM,
    RECENTS,
    FAVORITES,
}

data class CatalogFoodItem(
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
)

data class UnifiedFoodItem(
    val sourceType: FoodOriginType,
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
    val lastLoggedAt: Long? = null,
)
