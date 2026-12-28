package com.kcalio.app.domain.model

import com.kcalio.app.data.repository.ValidationGuards
import kotlinx.serialization.Serializable

@Serializable
data class CatalogMatchSnapshot(
    val catalogFoodId: Long,
    val originalName: String,
    val kcalPer100g: Double,
    val proteinPer100g: Double,
    val carbsPer100g: Double,
    val fatPer100g: Double,
)

@Serializable
data class ReviewMealItem(
    val localId: String,
    val included: Boolean = true,
    val name: String,
    val estimatedGrams: Double,
    val kcal: Double,
    val proteinG: Double,
    val carbsG: Double,
    val fatG: Double,
    val assumptions: String = "",
    val confidence: ConfidenceLevel = ConfidenceLevel.MEDIUM,
    val originEngine: AiSource = AiSource.CLOUD_BYOK,
    val catalogMatch: CatalogMatchSnapshot? = null,
    val isModifiedFromCatalog: Boolean = false,
    val saveToMyFoods: Boolean = false,
) {
    val isUnmodifiedCatalogMatch: Boolean
        get() = catalogMatch != null && !isModifiedFromCatalog

    val canSaveToMyFoods: Boolean
        get() = !isUnmodifiedCatalogMatch &&
            estimatedGrams.isFinite() &&
            estimatedGrams >= ValidationGuards.MIN_SERVING_GRAMS

    val effectiveAiSource: AiSource
        get() = if (isUnmodifiedCatalogMatch) AiSource.CATALOG else originEngine

    fun withIncluded(included: Boolean): ReviewMealItem = copy(included = included)

    fun withSaveToMyFoods(enabled: Boolean): ReviewMealItem =
        copy(saveToMyFoods = enabled && canSaveToMyFoods)

    fun withUpdatedGrams(newGrams: Double): ReviewMealItem {
        if (!newGrams.isFinite() ||
            newGrams <= 0.0 ||
            newGrams > ValidationGuards.MAX_DOMAIN_REAL
        ) {
            return this
        }

        val validForMyFoods = !isUnmodifiedCatalogMatch &&
            newGrams >= ValidationGuards.MIN_SERVING_GRAMS
        val nextSaveToMyFoods = if (validForMyFoods) saveToMyFoods else false

        if (isUnmodifiedCatalogMatch) {
            val match = catalogMatch!!
            val scale = newGrams / 100.0
            val scaledKcal = match.kcalPer100g * scale
            val scaledProtein = match.proteinPer100g * scale
            val scaledCarbs = match.carbsPer100g * scale
            val scaledFat = match.fatPer100g * scale
            val scaledWithinBounds = scaledKcal.isFinite() &&
                scaledKcal >= 0.0 &&
                scaledKcal <= ValidationGuards.MAX_DOMAIN_REAL &&
                scaledProtein.isFinite() &&
                scaledProtein >= 0.0 &&
                scaledProtein <= ValidationGuards.MAX_DOMAIN_REAL &&
                scaledCarbs.isFinite() &&
                scaledCarbs >= 0.0 &&
                scaledCarbs <= ValidationGuards.MAX_DOMAIN_REAL &&
                scaledFat.isFinite() &&
                scaledFat >= 0.0 &&
                scaledFat <= ValidationGuards.MAX_DOMAIN_REAL

            return if (scaledWithinBounds) {
                copy(
                    estimatedGrams = newGrams,
                    kcal = scaledKcal,
                    proteinG = scaledProtein,
                    carbsG = scaledCarbs,
                    fatG = scaledFat,
                    isModifiedFromCatalog = false,
                    saveToMyFoods = false,
                )
            } else {
                this
            }
        }

        return copy(
            estimatedGrams = newGrams,
            saveToMyFoods = nextSaveToMyFoods,
        )
    }

    fun withEditedField(
        name: String = this.name,
        kcal: Double = this.kcal,
        proteinG: Double = this.proteinG,
        carbsG: Double = this.carbsG,
        fatG: Double = this.fatG,
        assumptions: String = this.assumptions,
        confidence: ConfidenceLevel = this.confidence,
    ): ReviewMealItem {
        val identityOrNutritionChanged = name != this.name ||
            kcal != this.kcal ||
            proteinG != this.proteinG ||
            carbsG != this.carbsG ||
            fatG != this.fatG

        val nextModified = if (identityOrNutritionChanged) {
            catalogMatch != null
        } else {
            isModifiedFromCatalog
        }

        val stillUnmodifiedCatalog = catalogMatch != null && !nextModified
        val nextSaveToMyFoods = if (!stillUnmodifiedCatalog &&
            estimatedGrams.isFinite() &&
            estimatedGrams >= ValidationGuards.MIN_SERVING_GRAMS
        ) {
            saveToMyFoods
        } else {
            false
        }

        return copy(
            name = name,
            kcal = kcal,
            proteinG = proteinG,
            carbsG = carbsG,
            fatG = fatG,
            assumptions = assumptions,
            confidence = confidence,
            isModifiedFromCatalog = nextModified,
            saveToMyFoods = nextSaveToMyFoods,
        )
    }
}
