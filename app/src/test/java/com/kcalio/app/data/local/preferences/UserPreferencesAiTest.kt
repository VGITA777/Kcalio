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
                    selectedPreset = GeminiModelPreset.GEMINI_HELIUM,
                    useCustomModel = false,
                    customModelId = "",
                    googleSearchGroundingEnabled = false,
                    routingMode = AiRoutingMode.AUTO,
                ),
                prefs,
            )
            assertEquals("gemini-helium", prefs.activeModelId)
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
    fun legacyPresetModelIdAndCorruptedValuesFallBackSafely() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val dataStore = createDataStore(scope)
            val store = UserPreferencesStore(dataStore)

            // 1. Legacy preset modelId string resolves to matching GeminiModelPreset (UserPreferencesStore.kt:75)
            dataStore.edit { prefs ->
                prefs[stringPreferencesKey("ai_model_preset")] = GeminiModelPreset.GEMINI_3_6_FLASH.modelId
            }
            assertEquals(GeminiModelPreset.GEMINI_3_6_FLASH, store.getAiPreferences().selectedPreset)

            // 2. Corrupted enum / invalid custom model ID fall back safely (UserPreferencesStore.kt:80)
            dataStore.edit { prefs ->
                prefs[stringPreferencesKey("ai_model_preset")] = "NOT_A_REAL_PRESET"
                prefs[booleanPreferencesKey("ai_use_custom_model")] = true
                prefs[stringPreferencesKey("ai_custom_model_id")] = "../evil-model"
                prefs[stringPreferencesKey("ai_routing_mode")] = "BOGUS_MODE"
                prefs[stringPreferencesKey("sex")] = "UNKNOWN_SEX"
                prefs[intPreferencesKey("age_years")] = 999
                prefs[doublePreferencesKey("height_cm")] = Double.NaN
                prefs[stringPreferencesKey("activity_level")] = "HYPER"
            }
            val aiPrefs = store.getAiPreferences()
            assertEquals(GeminiModelPreset.GEMINI_HELIUM, aiPrefs.selectedPreset)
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

            // Selecting a preset disables custom mode and restores preset activeModelId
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
                "a" + "b".repeat(128), // 129 chars
            )
            for (badId in invalidIds) {
                assertFalse("Expected invalid: $badId", AiModelValidation.isValidModelId(badId))
                try {
                    store.setCustomModel(badId)
                    fail("Expected IllegalArgumentException for '$badId'")
                } catch (_: IllegalArgumentException) {
                    // Expected
                }
            }

            // State remains unchanged
            val prefs = store.getAiPreferences()
            assertFalse(prefs.useCustomModel)
            assertEquals("gemini-3.6-flash", prefs.activeModelId)

            // Boundary valid IDs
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

            // Boundary valid values: age 1..120, height 50.0..300.0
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
                    // Expected
                }
            }

            val invalidHeights = listOf(49.99, 300.01, -10.0, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)
            for (badHeight in invalidHeights) {
                try {
                    store.updateProfilePreferences(Sex.FEMALE, 30, badHeight, ActivityLevel.MODERATE)
                    fail("Expected IllegalArgumentException for heightCm=$badHeight")
                } catch (_: IllegalArgumentException) {
                    // Expected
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
