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
)

internal fun NanoParsedMealResult.toDomain(): ParsedMealResult =
    ParsedMealResult(
        items = items.map { item ->
            ParsedFoodItem(
                name = item.name.trim(),
                estimatedGrams = item.estimatedGrams,
                kcal = item.kcal,
                proteinG = item.proteinG,
                carbsG = item.carbsG,
                fatG = item.fatG,
                assumptions = item.assumptions.trim(),
                confidence = parseNanoConfidence(item.confidence),
            )
        }
    )

private fun parseNanoConfidence(raw: String): ConfidenceLevel =
    when (raw.trim().uppercase()) {
        "HIGH" -> ConfidenceLevel.HIGH
        "LOW" -> ConfidenceLevel.LOW
        else -> ConfidenceLevel.MEDIUM
    }
