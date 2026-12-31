package com.kcalio.app.data.ai

import com.google.mlkit.genai.schema.annotations.Generable
import com.google.mlkit.genai.schema.annotations.Guide
import com.kcalio.app.domain.model.ConfidenceLevel
import com.kcalio.app.domain.model.ParsedFoodItem
import com.kcalio.app.domain.model.ParsedMealResult

@Generable(description = "Nutrition estimation breakdown of all distinct food items in a meal.")
data class NanoParsedMealResult(
    @Guide(
        description = "List of distinct food items identified in the meal",
        minItems = 1,
        maxItems = 12,
    )
    val items: List<NanoParsedFoodItem>,
)

@Generable(description = "Estimated nutrition and portion details for a single food item.")
data class NanoParsedFoodItem(
    @Guide(description = "Short descriptive name of the food item")
    val name: String,
    @Guide(
        description = "Estimated portion weight in grams",
        minimum = 0.1,
        maximum = 100000.0,
    )
    val estimatedGrams: Double,
    @Guide(
        description = "Estimated kilocalories for this portion",
        minimum = 0.0,
        maximum = 100000.0,
    )
    val kcal: Double,
    @Guide(
        description = "Estimated protein in grams for this portion",
        minimum = 0.0,
        maximum = 10000.0,
    )
    val proteinG: Double,
    @Guide(
        description = "Estimated carbohydrates in grams for this portion",
        minimum = 0.0,
        maximum = 10000.0,
    )
    val carbsG: Double,
    @Guide(
        description = "Estimated fat in grams for this portion",
        minimum = 0.0,
        maximum = 10000.0,
    )
    val fatG: Double,
    @Guide(description = "Brief portion or preparation assumptions")
    val assumptions: String,
    @Guide(
        description = "Confidence level for this estimate",
        enumValues = ["HIGH", "MEDIUM", "LOW"],
    )
    val confidence: String,
    @Guide(
        description = "Optional natural serving quantity (e.g., 2 for 2 slices, 1.5 for 1.5 cups)",
        minimum = 0.01,
        maximum = 100000.0,
    )
    val servingQuantity: Double? = null,
    @Guide(
        description = "Optional singular serving unit (e.g., piece, slice, cup, bowl, tbsp, stick)",
    )
    val servingUnit: String? = null,
)

internal fun NanoParsedMealResult.toDomain(): ParsedMealResult =
    ParsedMealResult(
        items = items.map { item ->
            val sanitizedUnit = item.servingUnit?.let { raw ->
                if ('\u0000' in raw) raw else raw.trim().takeIf { it.isNotEmpty() }
            }
            ParsedFoodItem(
                name = item.name.trim(),
                estimatedGrams = item.estimatedGrams,
                kcal = item.kcal,
                proteinG = item.proteinG,
                carbsG = item.carbsG,
                fatG = item.fatG,
                assumptions = item.assumptions.trim(),
                confidence = parseNanoConfidence(item.confidence),
                servingQuantity = item.servingQuantity,
                servingUnit = sanitizedUnit,
            )
        }
    )

private fun parseNanoConfidence(raw: String): ConfidenceLevel =
    when (raw.trim().uppercase()) {
        "HIGH" -> ConfidenceLevel.HIGH
        "LOW" -> ConfidenceLevel.LOW
        else -> ConfidenceLevel.MEDIUM
    }
