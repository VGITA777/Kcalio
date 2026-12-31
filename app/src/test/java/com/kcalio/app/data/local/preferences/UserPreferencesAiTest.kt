package com.kcalio.app.data.local.preferences

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.kcalio.app.domain.model.ActivityLevel
import com.kcalio.app.domain.model.AiModelValidation
import com.kcalio.app.domain.model.AiPreferences
import com.kcalio.app.domain.model.AiProviderPreset
import com.kcalio.app.domain.model.AiProviderProtocol
import com.kcalio.app.domain.model.AiRoutingMode
import com.kcalio.app.domain.model.GeminiModelPreset
import com.kcalio.app.domain.model.Sex
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class UserPreferencesAiTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun createDataStore(scope: CoroutineScope, fileName: String = "prefs.preferences_pb") =
        PreferenceDataStoreFactory.create(
            scope = scope,
            produceFile = { File(tempFolder.newFolder(), fileName) },
        )

    @Test
    fun defaultsUseGeminiHeliumGroundingDisabledAndAutoRouting() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val store = UserPreferencesStore(createDataStore(scope))
            val prefs = store.getAiPreferences()
            assertEquals(
                AiPreferences(
                    providerPreset = AiProviderPreset.GEMINI,
                    customProtocol = AiProviderProtocol.OPENAI_COMPATIBLE,
                    customBaseUrl = "",
                    allowLocalHttp = false,
                    selectedModelId = GeminiModelPreset.GEMINI_HELIUM.modelId,
                    selectedPreset = GeminiModelPreset.GEMINI_HELIUM,
                    useCustomModel = false,
                    customModelId = "",
                    googleSearchGroundingEnabled = false,
                    routingMode = AiRoutingMode.AUTO,
                ),
                prefs,
            )
            assertEquals("gemini-helium", prefs.activeModelId)
            assertEquals(AiProviderProtocol.GEMINI, prefs.effectiveProtocol)
            assertEquals("https://generativelanguage.googleapis.com", prefs.effectiveBaseUrl)
            assertFalse(prefs.effectiveAllowLocalHttp)
        } finally {
            scope.coroutineContext.job.cancelAndJoin()
        }
    }

    @Test
    fun setAiRoutingMode_persistsAllEnumValues() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val store = UserPreferencesStore(createDataStore(scope))
            for (mode in AiRoutingMode.entries) {
                store.setAiRoutingMode(mode)
                assertEquals(mode, store.getAiPreferences().routingMode)
                assertEquals(mode, store.aiPreferences.first().routingMode)
            }
        } finally {
            scope.coroutineContext.job.cancelAndJoin()
        }
    }

    @Test
    fun legacyGeminiSettingsMigrateCleanlyAndCorruptedValuesFallBackSafely() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val dataStore = createDataStore(scope)
            val store = UserPreferencesStore(dataStore)

            // 1. Legacy Gemini settings (no ai_provider_preset / ai_selected_model_id) migrate cleanly
            dataStore.edit { prefs ->
                prefs[stringPreferencesKey("ai_model_preset")] = GeminiModelPreset.GEMINI_3_6_FLASH.modelId
                prefs[booleanPreferencesKey("ai_google_search_grounding")] = true
                prefs[stringPreferencesKey("ai_routing_mode")] = AiRoutingMode.BYOK_ONLY.name
            }
            val migrated = store.getAiPreferences()
            assertEquals(AiProviderPreset.GEMINI, migrated.providerPreset)
            assertEquals(AiProviderProtocol.GEMINI, migrated.effectiveProtocol)
            assertEquals(GeminiModelPreset.GEMINI_3_6_FLASH, migrated.selectedPreset)
            assertEquals(GeminiModelPreset.GEMINI_3_6_FLASH.modelId, migrated.selectedModelId)
            assertEquals(GeminiModelPreset.GEMINI_3_6_FLASH.modelId, migrated.activeModelId)
            assertTrue(migrated.effectiveGoogleSearchGroundingEnabled)
            assertEquals(AiRoutingMode.BYOK_ONLY, migrated.routingMode)

            // 2. Corrupted enum / invalid custom model ID / invalid selected model ID fall back safely
            dataStore.edit { prefs ->
                prefs[stringPreferencesKey("ai_provider_preset")] = "BOGUS_PROVIDER"
                prefs[stringPreferencesKey("ai_provider_protocol")] = "BOGUS_PROTOCOL"
                prefs[stringPreferencesKey("ai_model_preset")] = "NOT_A_REAL_PRESET"
                prefs[stringPreferencesKey("ai_selected_model_id")] = "invalid/gemini/model"
                prefs[booleanPreferencesKey("ai_use_custom_model")] = true
                prefs[stringPreferencesKey("ai_custom_model_id")] = "../evil-model"
                prefs[stringPreferencesKey("ai_routing_mode")] = "BOGUS_MODE"
                prefs[stringPreferencesKey("sex")] = "UNKNOWN_SEX"
                prefs[intPreferencesKey("age_years")] = 999
                prefs[doublePreferencesKey("height_cm")] = Double.NaN
                prefs[stringPreferencesKey("activity_level")] = "HYPER"
            }
            val aiPrefs = store.getAiPreferences()
            assertEquals(AiProviderPreset.GEMINI, aiPrefs.providerPreset)
            assertEquals(AiProviderProtocol.OPENAI_COMPATIBLE, aiPrefs.customProtocol)
            assertEquals(GeminiModelPreset.GEMINI_HELIUM, aiPrefs.selectedPreset)
            assertEquals("gemini-helium", aiPrefs.selectedModelId)
            assertFalse(aiPrefs.useCustomModel)
            assertEquals("", aiPrefs.customModelId)
            assertEquals(AiRoutingMode.AUTO, aiPrefs.routingMode)
            assertEquals("gemini-helium", aiPrefs.activeModelId)

            val profile = store.getProfilePreferences()
            assertNull(profile.sex)
            assertNull(profile.ageYears)
            assertNull(profile.heightCm)
            assertNull(profile.activityLevel)
        } finally {
            scope.coroutineContext.job.cancelAndJoin()
        }
    }

    @Test
    fun selectProviderPreset_coversAllSevenPresets_andClearsOllamaUrlAndLocalHttpOnCustomSwitch() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val dataStore = createDataStore(scope)
            val store = UserPreferencesStore(dataStore)

            for (preset in AiProviderPreset.entries) {
                store.selectProviderPreset(preset)
                val prefs = store.getAiPreferences()
                assertEquals(preset, prefs.providerPreset)
                assertEquals(preset.defaultProtocol, prefs.effectiveProtocol)
                assertEquals(preset.defaultBaseUrl, prefs.effectiveBaseUrl)
                assertEquals(preset.defaultModelId, prefs.selectedModelId)
                assertFalse(prefs.useCustomModel)
                assertEquals(preset == AiProviderPreset.OLLAMA_LOCAL, prefs.effectiveAllowLocalHttp)
            }

            // OLLAMA_LOCAL with absent ai_allow_local_http defaults allowLocalHttp = true
            store.selectProviderPreset(AiProviderPreset.OLLAMA_LOCAL)
            dataStore.edit { it.remove(booleanPreferencesKey("ai_allow_local_http")) }
            assertTrue(store.getAiPreferences().allowLocalHttp)
            assertTrue(store.getAiPreferences().effectiveAllowLocalHttp)

            // Switching OLLAMA_LOCAL -> CUSTOM clears baseUrl and disables allowLocalHttp
            store.setProviderBaseUrl("http://192.168.1.50:11434/v1")
            assertEquals("http://192.168.1.50:11434/v1", store.getAiPreferences().effectiveBaseUrl)

            store.selectProviderPreset(AiProviderPreset.CUSTOM)
            val customPrefs = store.getAiPreferences()
            assertEquals(AiProviderPreset.CUSTOM, customPrefs.providerPreset)
            assertEquals("", customPrefs.customBaseUrl)
            assertEquals("", customPrefs.effectiveBaseUrl)
            assertFalse(customPrefs.allowLocalHttp)
            assertFalse(customPrefs.effectiveAllowLocalHttp)
        } finally {
            scope.coroutineContext.job.cancelAndJoin()
        }
    }

    @Test
    fun selectModel_customProtocol_andUpdateEndpointConfig_enforceValidationAndClearIncompatibleCustomModel() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val store = UserPreferencesStore(createDataStore(scope))

            // OpenRouter allows '/' in model IDs
            store.selectProviderPreset(AiProviderPreset.OPENROUTER)
            store.selectModel("openai/gpt-4o-mini")
            assertEquals("openai/gpt-4o-mini", store.getAiPreferences().activeModelId)

            store.setCustomModel("anthropic/claude-sonnet-4.5:beta")
            assertTrue(store.getAiPreferences().useCustomModel)
            assertEquals("anthropic/claude-sonnet-4.5:beta", store.getAiPreferences().activeModelId)

            // Custom endpoint rejects http:// when allowLocalHttp=false and rejects public http:// when allowLocalHttp=true
            store.selectProviderPreset(AiProviderPreset.CUSTOM)
            for (badEndpoint in listOf(
                "http://127.0.0.1:8080/v1" to false,
                "http://example.com/v1" to true,
                "http://169.254.169.254/v1" to true,
                "http://0.0.0.0:11434/v1" to true,
                "https://api.example.com/v1?q=1" to false,
            )) {
                try {
                    store.updateEndpointConfig(badEndpoint.first, allowLocalHttp = badEndpoint.second)
                    fail("Expected IllegalArgumentException for ${badEndpoint.first} (allowLocalHttp=${badEndpoint.second})")
                } catch (_: IllegalArgumentException) {
                    // Expected
                }
            }
            assertEquals("", store.getAiPreferences().effectiveBaseUrl)

            // Valid custom HTTPS + OPENAI_COMPATIBLE with '/' model, then switching customProtocol -> GEMINI disables incompatible custom model
            store.updateEndpointConfig(
                baseUrl = "https://proxy.example.com/v1/",
                allowLocalHttp = false,
                protocol = AiProviderProtocol.OPENAI_COMPATIBLE,
            )
            store.setCustomModel("org/model:v1")
            assertEquals("https://proxy.example.com/v1", store.getAiPreferences().effectiveBaseUrl)
            assertTrue(store.getAiPreferences().useCustomModel)
            assertEquals("org/model:v1", store.getAiPreferences().activeModelId)

            store.setCustomProtocol(AiProviderProtocol.GEMINI)
            val afterProtocolSwitch = store.getAiPreferences()
            assertEquals(AiProviderProtocol.GEMINI, afterProtocolSwitch.effectiveProtocol)
            assertFalse("Incompatible 'org/model:v1' must disable useCustomModel under GEMINI", afterProtocolSwitch.useCustomModel)

            // setProviderBaseUrl rejects invalid URL without overwriting valid one
            try {
                store.setProviderBaseUrl("http://192.168.1.50:8080/v1")
                fail("Expected IllegalArgumentException when allowLocalHttp is false")
            } catch (_: IllegalArgumentException) {
            }
            assertEquals("https://proxy.example.com/v1", store.getAiPreferences().effectiveBaseUrl)

            store.setAllowLocalHttp(true)
            store.setProviderBaseUrl("http://192.168.1.50:8080/v1/")
            assertEquals("http://192.168.1.50:8080/v1", store.getAiPreferences().effectiveBaseUrl)
        } finally {
            scope.coroutineContext.job.cancelAndJoin()
        }
    }

    @Test
    fun presetSelectionAndCustomModelSwitchActiveModelId() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val store = UserPreferencesStore(createDataStore(scope))

            store.selectPresetModel(GeminiModelPreset.GEMINI_3_5_FLASH_LITE)
            var prefs = store.aiPreferences.first()
            assertEquals(GeminiModelPreset.GEMINI_3_5_FLASH_LITE, prefs.selectedPreset)
            assertFalse(prefs.useCustomModel)
            assertEquals("gemini-3.5-flash-lite", prefs.activeModelId)

            store.selectPresetModel(GeminiModelPreset.GEMINI_3_6_FLASH)
            prefs = store.aiPreferences.first()
            assertEquals(GeminiModelPreset.GEMINI_3_6_FLASH, prefs.selectedPreset)
            assertEquals("gemini-3.6-flash", prefs.activeModelId)

            store.setCustomModel("  gemini-2.5-pro-exp.01_2  ")
            prefs = store.aiPreferences.first()
            assertTrue(prefs.useCustomModel)
            assertEquals("gemini-2.5-pro-exp.01_2", prefs.customModelId)
            assertEquals("gemini-2.5-pro-exp.01_2", prefs.activeModelId)

            store.selectPresetModel(GeminiModelPreset.GEMINI_HELIUM)
            prefs = store.aiPreferences.first()
            assertEquals(GeminiModelPreset.GEMINI_HELIUM, prefs.selectedPreset)
            assertFalse(prefs.useCustomModel)
            assertEquals("gemini-helium", prefs.activeModelId)
        } finally {
            scope.coroutineContext.job.cancelAndJoin()
        }
    }

    @Test
    fun customModelValidationRejectsUnsafeAndMalformedIds() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val store = UserPreferencesStore(createDataStore(scope))
            store.selectPresetModel(GeminiModelPreset.GEMINI_3_6_FLASH)

            val invalidIds = listOf(
                "",
                "   ",
                "../evil",
                "models/gemini-pro",
                "gemini?key=abc",
                "gemini&foo=bar",
                ".leading-dot",
                "-leading-dash",
                "has space",
                "a" + "b".repeat(128),
            )
            for (badId in invalidIds) {
                assertFalse("Expected invalid: $badId", AiModelValidation.isValidModelId(badId))
                try {
                    store.setCustomModel(badId)
                    fail("Expected IllegalArgumentException for '$badId'")
                } catch (_: IllegalArgumentException) {
                }
            }

            val prefs = store.getAiPreferences()
            assertFalse(prefs.useCustomModel)
            assertEquals("gemini-3.6-flash", prefs.activeModelId)

            val maxValid = "a" + "b".repeat(127)
            assertTrue(AiModelValidation.isValidModelId("a"))
            assertTrue(AiModelValidation.isValidModelId(maxValid))
            store.setCustomModel(maxValid)
            assertEquals(maxValid, store.getAiPreferences().activeModelId)
        } finally {
            scope.coroutineContext.job.cancelAndJoin()
        }
    }

    @Test
    fun updateProfilePreferences_enforcesAgeAndHeightBoundsAndRejectsNonFinite() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val store = UserPreferencesStore(createDataStore(scope))

            store.updateProfilePreferences(Sex.MALE, ageYears = 1, heightCm = 50.0, activityLevel = ActivityLevel.SEDENTARY)
            assertEquals(1, store.getProfilePreferences().ageYears)
            assertEquals(50.0, store.getProfilePreferences().heightCm!!, 1e-6)

            store.updateProfilePreferences(Sex.FEMALE, ageYears = 120, heightCm = 300.0, activityLevel = ActivityLevel.ACTIVE)
            assertEquals(120, store.getProfilePreferences().ageYears)
            assertEquals(300.0, store.getProfilePreferences().heightCm!!, 1e-6)

            val invalidAges = listOf(0, -1, 121)
            for (badAge in invalidAges) {
                try {
                    store.updateProfilePreferences(Sex.FEMALE, badAge, 170.0, ActivityLevel.MODERATE)
                    fail("Expected IllegalArgumentException for ageYears=$badAge")
                } catch (_: IllegalArgumentException) {
                }
            }

            val invalidHeights = listOf(49.99, 300.01, -10.0, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)
            for (badHeight in invalidHeights) {
                try {
                    store.updateProfilePreferences(Sex.FEMALE, 30, badHeight, ActivityLevel.MODERATE)
                    fail("Expected IllegalArgumentException for heightCm=$badHeight")
                } catch (_: IllegalArgumentException) {
                }
            }
        } finally {
            scope.coroutineContext.job.cancelAndJoin()
        }
    }

    @Test
    fun groundingToggleAndProfilePreferencesCoexistIndependently() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val store = UserPreferencesStore(createDataStore(scope))

            store.updateProfilePreferences(
                sex = Sex.FEMALE,
                ageYears = 29,
                heightCm = 168.0,
                activityLevel = ActivityLevel.MODERATE,
            )
            store.setGoogleSearchGroundingEnabled(true)

            var aiPrefs = store.getAiPreferences()
            assertTrue(aiPrefs.googleSearchGroundingEnabled)
            val profile = store.getProfilePreferences()
            assertEquals(Sex.FEMALE, profile.sex)
            assertEquals(29, profile.ageYears)
            assertEquals(168.0, profile.heightCm!!, 1e-6)
            assertEquals(ActivityLevel.MODERATE, profile.activityLevel)

            store.setGoogleSearchGroundingEnabled(false)
            aiPrefs = store.getAiPreferences()
            assertFalse(aiPrefs.googleSearchGroundingEnabled)

            store.clearProfilePreferences()
            assertFalse(store.getAiPreferences().googleSearchGroundingEnabled)
            assertEquals("gemini-helium", store.getAiPreferences().activeModelId)
        } finally {
            scope.coroutineContext.job.cancelAndJoin()
        }
    }
}
