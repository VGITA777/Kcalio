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
    val portions: List<FoodPortion> = emptyList(),
    val isFavorite: Boolean = false,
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
    )
}

data class UnifiedFoodItem(
    val sourceType: FoodOriginType,
    val id: Long,
    val name: String,
    val brand: String = "",
    val kcalPer100g: Double,
    val proteinPer100g: Double,
    val carbsPer100g: Double,
    val fatPer100g: Double,
    val portions: List<FoodPortion> = emptyList(),
    val isFavorite: Boolean = false,
    val lastLoggedAt: Long? = null,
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
        sourceType: FoodOriginType,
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
        lastLoggedAt: Long? = null,
    ) : this(
        sourceType = sourceType,
        id = id,
        name = name,
        brand = brand,
        kcalPer100g = kcalPer100g,
        proteinPer100g = proteinPer100g,
        carbsPer100g = carbsPer100g,
        fatPer100g = fatPer100g,
        portions = legacyServingToPortions(defaultServingLabel, defaultServingGrams),
        isFavorite = isFavorite,
        lastLoggedAt = lastLoggedAt,
    )
}
