package com.kcalio.app.data.local.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import com.kcalio.app.domain.model.ActivityLevel
import com.kcalio.app.domain.model.AiEndpointValidation
import com.kcalio.app.domain.model.AiModelValidation
import com.kcalio.app.domain.model.AiPreferences
import com.kcalio.app.domain.model.AiProviderPreset
import com.kcalio.app.domain.model.AiProviderProtocol
import com.kcalio.app.domain.model.AiRoutingMode
import com.kcalio.app.domain.model.AppColorPalette
import com.kcalio.app.domain.model.GeminiModelPreset
import com.kcalio.app.domain.model.Sex
import com.kcalio.app.domain.model.ThemeMode
import com.kcalio.app.domain.model.ThemePreferences
import com.kcalio.app.domain.model.UserProfilePreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

class UserPreferencesStore(
    private val dataStore: DataStore<Preferences>,
) {

    val profilePreferences: Flow<UserProfilePreferences> = dataStore.data.map { prefs ->
        UserProfilePreferences(
            sex = prefs[KEY_SEX]?.let { raw -> runCatching { Sex.valueOf(raw) }.getOrNull() },
            ageYears = prefs[KEY_AGE_YEARS]?.takeIf { it in 1..120 },
            heightCm = prefs[KEY_HEIGHT_CM]?.takeIf { it.isFinite() && it in 50.0..300.0 },
            activityLevel = prefs[KEY_ACTIVITY_LEVEL]?.let { raw ->
                runCatching { ActivityLevel.valueOf(raw) }.getOrNull()
            },
        )
    }.distinctUntilChanged()

    suspend fun getProfilePreferences(): UserProfilePreferences = profilePreferences.first()

    suspend fun updateProfilePreferences(
        sex: Sex,
        ageYears: Int,
        heightCm: Double,
        activityLevel: ActivityLevel,
    ) {
        require(ageYears in 1..120) { "ageYears must be in 1..120, got $ageYears" }
        require(heightCm.isFinite() && heightCm in 50.0..300.0) {
            "heightCm must be finite and in 50.0..300.0, got $heightCm"
        }
        dataStore.edit { prefs ->
            prefs[KEY_SEX] = sex.name
            prefs[KEY_AGE_YEARS] = ageYears
            prefs[KEY_HEIGHT_CM] = heightCm
            prefs[KEY_ACTIVITY_LEVEL] = activityLevel.name
        }
    }

    suspend fun clearProfilePreferences() {
        dataStore.edit { prefs ->
            prefs.remove(KEY_SEX)
            prefs.remove(KEY_AGE_YEARS)
            prefs.remove(KEY_HEIGHT_CM)
            prefs.remove(KEY_ACTIVITY_LEVEL)
        }
    }

    suspend fun restoreProfilePreferences(profile: UserProfilePreferences) {
        dataStore.edit { prefs ->
            if (profile.sex != null) {
                prefs[KEY_SEX] = profile.sex.name
            } else {
                prefs.remove(KEY_SEX)
            }
            if (profile.ageYears != null) {
                prefs[KEY_AGE_YEARS] = profile.ageYears
            } else {
                prefs.remove(KEY_AGE_YEARS)
            }
            if (profile.heightCm != null) {
                prefs[KEY_HEIGHT_CM] = profile.heightCm
            } else {
                prefs.remove(KEY_HEIGHT_CM)
            }
            if (profile.activityLevel != null) {
                prefs[KEY_ACTIVITY_LEVEL] = profile.activityLevel.name
            } else {
                prefs.remove(KEY_ACTIVITY_LEVEL)
            }
        }
    }

    val aiPreferences: Flow<AiPreferences> = dataStore.data.map { prefs ->
        val providerPreset = prefs.resolveProviderPreset()
        val customProtocol = prefs.resolveCustomProtocol()
        val effectiveProtocol = if (providerPreset == AiProviderPreset.CUSTOM) {
            customProtocol
        } else {
            providerPreset.defaultProtocol
        }

        val selectedPreset = prefs[KEY_AI_MODEL_PRESET]?.let { raw ->
            runCatching { GeminiModelPreset.valueOf(raw) }.getOrNull()
                ?: GeminiModelPreset.entries.firstOrNull { it.modelId == raw }
        } ?: GeminiModelPreset.GEMINI_HELIUM

        val selectedModelId = prefs[KEY_AI_SELECTED_MODEL_ID]?.trim()
            ?.takeIf { AiModelValidation.isValidModelId(it, effectiveProtocol) }
            ?: if (providerPreset == AiProviderPreset.GEMINI) {
                selectedPreset.modelId
            } else {
                providerPreset.defaultModelId
            }

        val rawCustomId = prefs[KEY_AI_CUSTOM_MODEL_ID]?.trim().orEmpty()
        val validCustomId = rawCustomId.takeIf {
            AiModelValidation.isValidModelId(it, effectiveProtocol)
        }.orEmpty()
        val useCustom = (prefs[KEY_AI_USE_CUSTOM_MODEL] ?: false) && validCustomId.isNotEmpty()

        val customBaseUrl = prefs[KEY_AI_PROVIDER_BASE_URL]?.trim().orEmpty()
        val allowLocalHttp = if (providerPreset == AiProviderPreset.OLLAMA_LOCAL &&
            KEY_AI_ALLOW_LOCAL_HTTP !in prefs
        ) {
            true
        } else {
            prefs[KEY_AI_ALLOW_LOCAL_HTTP] ?: false
        }

        val routingMode = prefs[KEY_AI_ROUTING_MODE]?.let { raw ->
            runCatching { AiRoutingMode.valueOf(raw) }.getOrNull()
        } ?: AiRoutingMode.AUTO

        AiPreferences(
            providerPreset = providerPreset,
            customProtocol = customProtocol,
            customBaseUrl = customBaseUrl,
            allowLocalHttp = allowLocalHttp,
            selectedModelId = selectedModelId,
            selectedPreset = selectedPreset,
            useCustomModel = useCustom,
            customModelId = validCustomId,
            googleSearchGroundingEnabled = prefs[KEY_AI_GROUNDING_ENABLED] ?: false,
            routingMode = routingMode,
        )
    }.distinctUntilChanged()

    suspend fun getAiPreferences(): AiPreferences = aiPreferences.first()

    suspend fun selectProviderPreset(preset: AiProviderPreset) {
        dataStore.edit { prefs ->
            val previousPreset = prefs.resolveProviderPreset()
            prefs[KEY_AI_PROVIDER_PRESET] = preset.name
            prefs[KEY_AI_USE_CUSTOM_MODEL] = false
            prefs[KEY_AI_SELECTED_MODEL_ID] = preset.defaultModelId
            when (preset) {
                AiProviderPreset.GEMINI -> {
                    prefs[KEY_AI_MODEL_PRESET] = GeminiModelPreset.GEMINI_HELIUM.name
                    prefs[KEY_AI_ALLOW_LOCAL_HTTP] = false
                }
                AiProviderPreset.OLLAMA_LOCAL -> {
                    prefs[KEY_AI_ALLOW_LOCAL_HTTP] = true
                    if (previousPreset != AiProviderPreset.OLLAMA_LOCAL ||
                        prefs[KEY_AI_PROVIDER_BASE_URL].isNullOrBlank()
                    ) {
                        prefs[KEY_AI_PROVIDER_BASE_URL] = preset.defaultBaseUrl
                    }
                }
                AiProviderPreset.CUSTOM -> {
                    if (previousPreset != AiProviderPreset.CUSTOM) {
                        prefs.remove(KEY_AI_PROVIDER_BASE_URL)
                        prefs[KEY_AI_ALLOW_LOCAL_HTTP] = false
                    }
                }
                AiProviderPreset.OPENAI,
                AiProviderPreset.ANTHROPIC,
                AiProviderPreset.OPENROUTER,
                AiProviderPreset.GROQ -> {
                    prefs[KEY_AI_ALLOW_LOCAL_HTTP] = false
                }
            }
        }
    }

    suspend fun selectModel(modelId: String) {
        dataStore.edit { prefs ->
            val preset = prefs.resolveProviderPreset()
            val protocol = prefs.resolveEffectiveProtocol(preset)
            val validated = AiModelValidation.requireValidModelId(modelId, protocol)
            prefs[KEY_AI_SELECTED_MODEL_ID] = validated
            prefs[KEY_AI_USE_CUSTOM_MODEL] = false
            if (preset == AiProviderPreset.GEMINI) {
                GeminiModelPreset.entries.firstOrNull { it.modelId == validated }?.let { matched ->
                    prefs[KEY_AI_MODEL_PRESET] = matched.name
                }
            }
        }
    }

    suspend fun selectPresetModel(preset: GeminiModelPreset) {
        dataStore.edit { prefs ->
            prefs[KEY_AI_PROVIDER_PRESET] = AiProviderPreset.GEMINI.name
            prefs[KEY_AI_MODEL_PRESET] = preset.name
            prefs[KEY_AI_SELECTED_MODEL_ID] = preset.modelId
            prefs[KEY_AI_USE_CUSTOM_MODEL] = false
            prefs[KEY_AI_ALLOW_LOCAL_HTTP] = false
        }
    }

    suspend fun setCustomModel(modelId: String) {
        dataStore.edit { prefs ->
            val preset = prefs.resolveProviderPreset()
            val protocol = prefs.resolveEffectiveProtocol(preset)
            val validated = AiModelValidation.requireValidModelId(modelId, protocol)
            prefs[KEY_AI_CUSTOM_MODEL_ID] = validated
            prefs[KEY_AI_USE_CUSTOM_MODEL] = true
        }
    }

    suspend fun setCustomProtocol(protocol: AiProviderProtocol) {
        dataStore.edit { prefs ->
            prefs[KEY_AI_PROVIDER_PROTOCOL] = protocol.name
            val rawCustom = prefs[KEY_AI_CUSTOM_MODEL_ID]?.trim().orEmpty()
            if (rawCustom.isNotEmpty() && !AiModelValidation.isValidModelId(rawCustom, protocol)) {
                prefs[KEY_AI_USE_CUSTOM_MODEL] = false
            }
        }
    }

    suspend fun updateEndpointConfig(
        baseUrl: String,
        allowLocalHttp: Boolean,
        protocol: AiProviderProtocol? = null,
    ) {
        val trimmed = baseUrl.trim()
        val normalized = if (trimmed.isNotEmpty()) {
            AiEndpointValidation.normalizeAndValidate(trimmed, allowLocalHttp)
        } else {
            ""
        }
        dataStore.edit { prefs ->
            if (normalized.isNotEmpty()) {
                prefs[KEY_AI_PROVIDER_BASE_URL] = normalized
            } else {
                prefs.remove(KEY_AI_PROVIDER_BASE_URL)
            }
            prefs[KEY_AI_ALLOW_LOCAL_HTTP] = allowLocalHttp
            if (protocol != null) {
                prefs[KEY_AI_PROVIDER_PROTOCOL] = protocol.name
                val rawCustom = prefs[KEY_AI_CUSTOM_MODEL_ID]?.trim().orEmpty()
                if (rawCustom.isNotEmpty() && !AiModelValidation.isValidModelId(rawCustom, protocol)) {
                    prefs[KEY_AI_USE_CUSTOM_MODEL] = false
                }
            }
        }
    }

    suspend fun setProviderBaseUrl(baseUrl: String) {
        dataStore.edit { prefs ->
            val preset = prefs.resolveProviderPreset()
            val storedAllowLocal = if (preset == AiProviderPreset.OLLAMA_LOCAL &&
                KEY_AI_ALLOW_LOCAL_HTTP !in prefs
            ) {
                true
            } else {
                prefs[KEY_AI_ALLOW_LOCAL_HTTP] ?: false
            }
            val effectiveAllowLocal = preset.supportsLocalHttp && storedAllowLocal
            val trimmed = baseUrl.trim()
            if (trimmed.isEmpty()) {
                prefs.remove(KEY_AI_PROVIDER_BASE_URL)
            } else {
                prefs[KEY_AI_PROVIDER_BASE_URL] = AiEndpointValidation.normalizeAndValidate(
                    rawUrl = trimmed,
                    allowLocalHttp = effectiveAllowLocal,
                )
            }
        }
    }

    suspend fun setAllowLocalHttp(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_AI_ALLOW_LOCAL_HTTP] = enabled
        }
    }

    private fun Preferences.resolveProviderPreset(): AiProviderPreset =
        this[KEY_AI_PROVIDER_PRESET]?.let { raw ->
            runCatching { AiProviderPreset.valueOf(raw) }.getOrNull()
        } ?: AiProviderPreset.GEMINI

    private fun Preferences.resolveCustomProtocol(): AiProviderProtocol =
        this[KEY_AI_PROVIDER_PROTOCOL]?.let { raw ->
            runCatching { AiProviderProtocol.valueOf(raw) }.getOrNull()
        } ?: AiProviderProtocol.OPENAI_COMPATIBLE

    private fun Preferences.resolveEffectiveProtocol(preset: AiProviderPreset): AiProviderProtocol =
        if (preset == AiProviderPreset.CUSTOM) resolveCustomProtocol() else preset.defaultProtocol

    suspend fun setGoogleSearchGroundingEnabled(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_AI_GROUNDING_ENABLED] = enabled
        }
    }

    suspend fun setAiRoutingMode(mode: AiRoutingMode) {
        dataStore.edit { prefs ->
            prefs[KEY_AI_ROUTING_MODE] = mode.name
        }
    }

    val themePreferences: Flow<ThemePreferences> = dataStore.data.map { prefs ->
        val mode = prefs[KEY_THEME_MODE]?.let { raw ->
            runCatching { ThemeMode.valueOf(raw) }.getOrNull()
        } ?: ThemeMode.SYSTEM

        val palette = prefs[KEY_THEME_PALETTE]?.let { raw ->
            runCatching { AppColorPalette.valueOf(raw) }.getOrNull()
        } ?: AppColorPalette.DYNAMIC

        ThemePreferences(
            mode = mode,
            palette = palette,
        )
    }.distinctUntilChanged()

    suspend fun getThemePreferences(): ThemePreferences = themePreferences.first()

    suspend fun setThemeMode(mode: ThemeMode) {
        dataStore.edit { prefs ->
            prefs[KEY_THEME_MODE] = mode.name
        }
    }

    suspend fun setColorPalette(palette: AppColorPalette) {
        dataStore.edit { prefs ->
            prefs[KEY_THEME_PALETTE] = palette.name
        }
    }

    val barcodeOnlineLookupEnabled: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[KEY_BARCODE_ONLINE_LOOKUP_ENABLED] ?: true
    }.distinctUntilChanged()

    suspend fun getBarcodeOnlineLookupEnabled(): Boolean = barcodeOnlineLookupEnabled.first()

    suspend fun setBarcodeOnlineLookupEnabled(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_BARCODE_ONLINE_LOOKUP_ENABLED] = enabled
        }
    }

    companion object {
        const val PREFERENCES_FILE_NAME = "kcalio_preferences"

        private val KEY_SEX = stringPreferencesKey("sex")
        private val KEY_AGE_YEARS = intPreferencesKey("age_years")
        private val KEY_HEIGHT_CM = doublePreferencesKey("height_cm")
        private val KEY_ACTIVITY_LEVEL = stringPreferencesKey("activity_level")

        private val KEY_AI_PROVIDER_PRESET = stringPreferencesKey("ai_provider_preset")
        private val KEY_AI_PROVIDER_PROTOCOL = stringPreferencesKey("ai_provider_protocol")
        private val KEY_AI_PROVIDER_BASE_URL = stringPreferencesKey("ai_provider_base_url")
        private val KEY_AI_ALLOW_LOCAL_HTTP = booleanPreferencesKey("ai_allow_local_http")
        private val KEY_AI_SELECTED_MODEL_ID = stringPreferencesKey("ai_selected_model_id")
        private val KEY_AI_MODEL_PRESET = stringPreferencesKey("ai_model_preset")
        private val KEY_AI_USE_CUSTOM_MODEL = booleanPreferencesKey("ai_use_custom_model")
        private val KEY_AI_CUSTOM_MODEL_ID = stringPreferencesKey("ai_custom_model_id")
        private val KEY_AI_GROUNDING_ENABLED = booleanPreferencesKey("ai_google_search_grounding")
        private val KEY_AI_ROUTING_MODE = stringPreferencesKey("ai_routing_mode")

        private val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        private val KEY_THEME_PALETTE = stringPreferencesKey("theme_palette")
        private val KEY_BARCODE_ONLINE_LOOKUP_ENABLED = booleanPreferencesKey("barcode_online_lookup_enabled")

        @Volatile
        private var instance: UserPreferencesStore? = null

        fun create(context: Context): UserPreferencesStore {
            instance?.let { return it }
            return synchronized(this) {
                instance ?: run {
                    val appContext = context.applicationContext
                    val dataStore = PreferenceDataStoreFactory.create(
                        produceFile = { appContext.preferencesDataStoreFile(PREFERENCES_FILE_NAME) },
                    )
                    UserPreferencesStore(dataStore).also { instance = it }
                }
            }
        }
    }
}
