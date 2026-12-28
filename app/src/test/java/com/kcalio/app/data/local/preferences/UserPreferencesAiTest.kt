package com.kcalio.app.data.local.preferences

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.kcalio.app.domain.model.ActivityLevel
import com.kcalio.app.domain.model.AiModelValidation
import com.kcalio.app.domain.model.AiPreferences
import com.kcalio.app.domain.model.GeminiModelPreset
import com.kcalio.app.domain.model.Sex
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class UserPreferencesAiTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun createStore(scope: CoroutineScope, fileName: String = "prefs.preferences_pb"): UserPreferencesStore {
        val dataStore = PreferenceDataStoreFactory.create(
            scope = scope,
            produceFile = { File(tempFolder.root, fileName) },
        )
        return UserPreferencesStore(dataStore)
    }

    @Test
    fun defaultsUseGeminiHeliumAndGroundingDisabled() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val store = createStore(scope)
            val prefs = store.getAiPreferences()
            assertEquals(
                AiPreferences(
                    selectedPreset = GeminiModelPreset.GEMINI_HELIUM,
                    useCustomModel = false,
                    customModelId = "",
                    googleSearchGroundingEnabled = false,
                ),
                prefs,
            )
            assertEquals("gemini-helium", prefs.activeModelId)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun presetSelectionAndCustomModelSwitchActiveModelId() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val store = createStore(scope)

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
            scope.cancel()
        }
    }

    @Test
    fun customModelValidationRejectsUnsafeAndMalformedIds() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val store = createStore(scope)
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
            scope.cancel()
        }
    }

    @Test
    fun groundingToggleAndProfilePreferencesCoexistIndependently() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val store = createStore(scope)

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
            scope.cancel()
        }
    }
}
