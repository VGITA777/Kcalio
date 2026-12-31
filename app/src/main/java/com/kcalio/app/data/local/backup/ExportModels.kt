package com.kcalio.app.data.local.backup

import com.kcalio.app.domain.model.AiProviderPreset
import com.kcalio.app.domain.model.AiProviderProtocol
import com.kcalio.app.domain.model.AppColorPalette
import com.kcalio.app.domain.model.GeminiModelPreset
import com.kcalio.app.domain.model.ThemeMode
import kotlinx.serialization.Serializable

sealed interface BackupResult {
    data object Success : BackupResult
    data class Failure(
        val message: String,
        val cause: Throwable? = null,
    ) : BackupResult
}

sealed interface RestoreResult {
    data object Success : RestoreResult
    data class Failure(
        val message: String,
        val cause: Throwable? = null,
    ) : RestoreResult
}

sealed interface ExportResult {
    data object Success : ExportResult
    data class Failure(
        val message: String,
        val cause: Throwable? = null,
    ) : ExportResult
}

@Serializable
data class KcalioJsonExport(
    val formatVersion: Int = 2,
    val exportedAtIso: String,
    val databaseSchemaVersion: Int = 3,
    val settings: ExportedNonSecretSettings,
    val data: ExportedUserData,
)

@Serializable
data class ExportedNonSecretSettings(
    val sex: String? = null,
    val ageYears: Int? = null,
    val heightCm: Double? = null,
    val activityLevel: String? = null,
    val aiRoutingMode: String,
    val selectedModelPreset: String,
    val useCustomModel: Boolean,
    val customModelId: String,
    val googleSearchGroundingEnabled: Boolean,
    val themeMode: String = ThemeMode.SYSTEM.name,
    val colorPalette: String = AppColorPalette.DYNAMIC.name,
    val aiProviderPreset: String = AiProviderPreset.GEMINI.name,
    val aiProviderProtocol: String = AiProviderProtocol.GEMINI.name,
    val aiProviderBaseUrl: String = AiProviderPreset.GEMINI.defaultBaseUrl,
    val aiAllowLocalHttp: Boolean = false,
    val selectedModelId: String = GeminiModelPreset.GEMINI_HELIUM.modelId,
    val barcodeOnlineLookupEnabled: Boolean = true,
)

@Serializable
data class ExportedUserData(
    val customFoods: List<ExportedCustomFood>,
    val catalogFavorites: List<ExportedCatalogFavorite>,
    val foodLogs: List<ExportedFoodLog>,
    val dailyGoals: List<ExportedDailyGoal>,
    val weightLogs: List<ExportedWeightLog>,
    val aiUsageLogs: List<ExportedAiUsageLog>,
    val barcodeProducts: List<ExportedBarcodeProduct> = emptyList(),
)

@Serializable
data class ExportedFoodPortion(
    val unitLabel: String,
    val gramsPerUnit: Double,
    val defaultQuantity: Double = 1.0,
    val sortOrder: Int = 0,
)

@Serializable
data class ExportedCustomFood(
    val id: Long,
    val name: String,
    val brand: String,
    val kcalPer100g: Double,
    val proteinPer100g: Double,
    val carbsPer100g: Double,
    val fatPer100g: Double,
    val portions: List<ExportedFoodPortion> = emptyList(),
    val isFavorite: Boolean,
    val createdAt: Long,
    val updatedAt: Long,
)

@Serializable
data class ExportedCatalogFavorite(
    val catalogFoodId: Long,
    val createdAt: Long,
)

@Serializable
data class ExportedFoodLog(
    val id: Long,
    val dateIso: String,
    val mealSlot: String,
    val foodName: String,
    val grams: Double,
    val kcal: Double,
    val proteinG: Double,
    val carbsG: Double,
    val fatG: Double,
    val aiSource: String,
    val notes: String,
    val catalogFoodId: Long? = null,
    val customFoodId: Long? = null,
    val portionQuantity: Double? = null,
    val portionUnit: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
)

@Serializable
data class ExportedDailyGoal(
    val effectiveDateIso: String,
    val goalMode: String,
    val goalDirection: String,
    val kcalTarget: Int,
    val proteinTargetG: Int,
    val carbsTargetG: Int,
    val fatTargetG: Int,
    val targetWeightChangeKg: Double? = null,
    val timeframeWeeks: Int? = null,
    val updatedAt: Long,
)

@Serializable
data class ExportedWeightLog(
    val dateIso: String,
    val weightKg: Double,
    val updatedAt: Long,
)

@Serializable
data class ExportedAiUsageLog(
    val id: Long,
    val timestampEpochMs: Long,
    val engine: String,
    val success: Boolean,
)

@Serializable
data class ExportedBarcodeProduct(
    val barcode: String,
    val name: String,
    val brand: String,
    val kcalPer100g: Double,
    val proteinPer100g: Double,
    val carbsPer100g: Double,
    val fatPer100g: Double,
    val portions: List<ExportedFoodPortion> = emptyList(),
    val source: String,
    val linkedCustomFoodId: Long? = null,
    val cachedAt: Long,
    val lastScannedAt: Long,
)
