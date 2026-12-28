package com.kcalio.app.domain.model

enum class AiRoutingMode {
    AUTO,
    BYOK_ONLY,
    NANO_ONLY,
    DISABLED,
}

enum class GeminiModelPreset(
    val modelId: String,
    val displayName: String,
) {
    GEMINI_HELIUM("gemini-helium", "Gemini Helium (Default)"),
    GEMINI_3_5_FLASH_LITE("gemini-3.5-flash-lite", "Gemini 3.5 Flash-Lite"),
    GEMINI_3_6_FLASH("gemini-3.6-flash", "Gemini 3.6 Flash"),
}

private val GEMINI_MODEL_ID_REGEX = Regex("^[a-zA-Z0-9][a-zA-Z0-9._-]{0,127}$")

object AiModelValidation {
    fun isValidModelId(modelId: String): Boolean =
        GEMINI_MODEL_ID_REGEX.matches(modelId.trim())

    fun requireValidModelId(modelId: String): String {
        val trimmed = modelId.trim()
        require(GEMINI_MODEL_ID_REGEX.matches(trimmed)) {
            "Model ID must match ^[a-zA-Z0-9][a-zA-Z0-9._-]{0,127}$"
        }
        return trimmed
    }
}

data class AiPreferences(
    val selectedPreset: GeminiModelPreset = GeminiModelPreset.GEMINI_HELIUM,
    val useCustomModel: Boolean = false,
    val customModelId: String = "",
    val googleSearchGroundingEnabled: Boolean = false,
    val routingMode: AiRoutingMode = AiRoutingMode.AUTO,
) {
    val activeModelId: String
        get() = if (useCustomModel && customModelId.isNotBlank() && AiModelValidation.isValidModelId(customModelId)) {
            customModelId.trim()
        } else {
            selectedPreset.modelId
        }
}
