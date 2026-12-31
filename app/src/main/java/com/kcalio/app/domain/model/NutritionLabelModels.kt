package com.kcalio.app.domain.model

import kotlinx.serialization.Serializable

enum class NutritionLabelBasis {
    PER_SERVING,
    PER_100G,
}

enum class FieldParseConfidence {
    HIGH,
    MEDIUM,
    LOW,
    MISSING,
}

data class ParsedNutritionField<T>(
    val value: T?,
    val confidence: FieldParseConfidence,
)

data class ParsedNutritionLabel(
    val basis: NutritionLabelBasis,
    val servingQuantity: Double? = null,
    val servingUnit: String? = null,
    val servingGrams: Double? = null,
    val kcal: ParsedNutritionField<Double>,
    val proteinG: ParsedNutritionField<Double>,
    val carbsG: ParsedNutritionField<Double>,
    val fatG: ParsedNutritionField<Double>,
    val atwaterMismatchWarning: String? = null,
    val rawOcrText: String = "",
    val detectedValuesCount: Int = listOf(kcal, proteinG, carbsG, fatG).count { it.value != null },
)

sealed interface OcrModelState {
    data object NotDownloaded : OcrModelState
    data class Downloading(
        val progressFraction: Float,
        val bytesRead: Long,
        val totalBytes: Long?,
    ) : OcrModelState
    data class Ready(val fileSizeBytes: Long) : OcrModelState
    data class Error(val message: String) : OcrModelState
}

@Serializable
data class NutritionLabelDraftResult(
    val name: String = "",
    val brand: String = "",
    val basis: NutritionLabelBasis = NutritionLabelBasis.PER_SERVING,
    val kcal: Double? = null,
    val proteinG: Double? = null,
    val carbsG: Double? = null,
    val fatG: Double? = null,
    val servingQuantity: Double? = null,
    val servingUnit: String? = null,
    val servingGrams: Double? = null,
)
