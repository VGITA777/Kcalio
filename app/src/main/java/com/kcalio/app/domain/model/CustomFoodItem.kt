package com.kcalio.app.domain.model

data class CustomFoodItem(
    val id: Long,
    val name: String,
    val brand: String = "",
    val kcalPer100g: Double,
    val proteinPer100g: Double,
    val carbsPer100g: Double,
    val fatPer100g: Double,
    val portions: List<FoodPortion> = emptyList(),
    val isFavorite: Boolean = false,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
) {
    val defaultPortion: FoodPortion?
        get() = portions.minByOrNull { it.sortOrder }

    val defaultServingLabel: String
        get() = defaultPortion?.let {
            PortionFormatter.formatQuantityWithUnit(it.defaultQuantity, it.unitLabel)
        } ?: "100g"

    val defaultServingGrams: Double
        get() = defaultPortion?.defaultTotalGrams ?: 100.0

    @Deprecated("Use primary constructor with portions: List<FoodPortion>")
    constructor(
        id: Long,
        name: String,
        brand: String = "",
        kcalPer100g: Double,
        proteinPer100g: Double,
        carbsPer100g: Double,
        fatPer100g: Double,
        defaultServingLabel: String,
        defaultServingGrams: Double,
        isFavorite: Boolean = false,
        createdAt: Long = 0L,
        updatedAt: Long = 0L,
    ) : this(
        id = id,
        name = name,
        brand = brand,
        kcalPer100g = kcalPer100g,
        proteinPer100g = proteinPer100g,
        carbsPer100g = carbsPer100g,
        fatPer100g = fatPer100g,
        portions = legacyServingToPortions(defaultServingLabel, defaultServingGrams),
        isFavorite = isFavorite,
        createdAt = createdAt,
        updatedAt = updatedAt,
    )
}
