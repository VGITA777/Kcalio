package com.kcalio.app.ui

import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.kcalio.app.R
import com.kcalio.app.data.local.security.ApiKeyStatus
import com.kcalio.app.domain.model.AiPreferences
import com.kcalio.app.domain.model.AiRoutingMode
import com.kcalio.app.ui.settings.ApiKeySettingsSection
import com.kcalio.app.ui.settings.SettingsCategory
import com.kcalio.app.ui.settings.SettingsScreen
import com.kcalio.app.ui.settings.SettingsUiState
import com.kcalio.app.ui.settings.TestConnectionUiState
import com.kcalio.app.ui.theme.KcalioTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class SettingsPrivacyBehaviorInstrumentedTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun apiKeySection_appliesAndClearsFlagSecure_masksInput_resetsRevealOnPauseAndExit() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val aiCategoryTitle = context.getString(R.string.settings_category_ai_title)
        val goalCategoryTitle = context.getString(R.string.settings_category_goal_formula_title)
        val apiKeyLabel = context.getString(R.string.settings_api_key_label)
        val saveKeyLabel = context.getString(R.string.settings_api_key_save)
        val clearKeyLabel = context.getString(R.string.settings_api_key_clear)
        val testConnLabel = context.getString(R.string.settings_api_key_test)
        val navigateBackDesc = context.getString(R.string.navigate_back)
        val disabledModeTitle = context.getString(R.string.settings_routing_disabled_title)
        val autoModeTitle = context.getString(R.string.settings_routing_auto_title)

        var uiState by mutableStateOf(
            SettingsUiState(
                apiKeyStatus = ApiKeyStatus(isConfigured = true, maskedPreview = "••••1234"),
                aiPreferences = AiPreferences(routingMode = AiRoutingMode.AUTO),
                isLoaded = true,
            ),
        )
        var showSettings by mutableStateOf(true)
        var nextEventId = 1L
        val testedKeys = mutableListOf<String>()

        composeRule.setContent {
            KcalioTheme(dynamicColor = false) {
                if (showSettings) {
                    SettingsScreen(
                        uiState = uiState,
                        onNavigateBack = {},
                        onSaveApiKey = {
                            val eventId = nextEventId++
                            uiState = uiState.copy(
                                apiKeyStatus = ApiKeyStatus(isConfigured = true, maskedPreview = "••••9999"),
                                clearKeyInputEventId = eventId,
                            )
                        },
                        onClearApiKey = {
                            val eventId = nextEventId++
                            uiState = uiState.copy(
                                apiKeyStatus = ApiKeyStatus(isConfigured = false, maskedPreview = null),
                                clearKeyInputEventId = eventId,
                            )
                        },
                        onTestConnection = { unsaved -> testedKeys.add(unsaved) },
                        onConsumeClearKeyInputEvent = { id ->
                            if (uiState.clearKeyInputEventId == id) {
                                uiState = uiState.copy(clearKeyInputEventId = null)
                            }
                        },
                        onSelectPresetModel = {},
                        onSelectCustomModelOption = {},
                        onCustomModelDraftChange = {},
                        onApplyCustomModel = {},
                        onToggleGoogleSearchGrounding = {},
                        onSelectRoutingMode = { mode ->
                            uiState = uiState.copy(
                                aiPreferences = uiState.aiPreferences.copy(routingMode = mode),
                            )
                        },
                    )
                }
            }
        }

        composeRule.waitForIdle()
        // 1. On initial Hub / Goal category, ApiKeySettingsSection is not composed -> FLAG_SECURE is off
        assertFalse(hasFlagSecure())

        // Enter AI Estimator category
        composeRule.onNodeWithText(aiCategoryTitle).performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(apiKeyLabel).performScrollTo().assertIsDisplayed()
        assertTrue("FLAG_SECURE must be active while ApiKeySettingsSection is composed", hasFlagSecure())

        // 2. Masked by default (Password semantics + IsPasswordObfuscated = true), toggle reveal unobfuscates
        composeRule.onNodeWithText(apiKeyLabel)
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Password))
            .assert(isPasswordObfuscated(true))
        composeRule.onNodeWithContentDescription("Show API key").assertIsDisplayed()
        composeRule.onNodeWithText(apiKeyLabel).performTextInput("AIzaSecret9999")
        composeRule.waitForIdle()
        composeRule.onNodeWithText(apiKeyLabel)
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Password))
            .assert(isPasswordObfuscated(true))
        composeRule.onNodeWithText(testConnLabel).performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals("AIzaSecret9999", testedKeys.last())

        composeRule.onNodeWithContentDescription("Show API key").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Hide API key").assertIsDisplayed()
        composeRule.onNodeWithText(apiKeyLabel)
            .assert(isPasswordObfuscated(false))

        // 3. Lifecycle ON_PAUSE resets revealKey to false and restores obfuscation
        composeRule.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        composeRule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Show API key").assertIsDisplayed()
        composeRule.onNodeWithText(apiKeyLabel)
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Password))
            .assert(isPasswordObfuscated(true))

        // 4. Save clears text + undo history (positive control confirmed "AIzaSecret9999" above)
        composeRule.onNodeWithText(saveKeyLabel).performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(testConnLabel).performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals("", testedKeys.last())
        // Undo must not restore the saved secret
        composeRule.onNodeWithText(apiKeyLabel).performScrollTo().performClick()
        composeRule.onNodeWithText(apiKeyLabel).performKeyInput {
            withKeyDown(Key.CtrlLeft) { pressKey(Key.Z) }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(testConnLabel).performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals("", testedKeys.last())

        // 5. Clear button clears text + undo history immediately
        composeRule.onNodeWithText(apiKeyLabel).performScrollTo().performTextInput("AIzaTempDraft88")
        composeRule.waitForIdle()
        composeRule.onNodeWithText(testConnLabel).performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals("AIzaTempDraft88", testedKeys.last())
        composeRule.onNodeWithText(clearKeyLabel).performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(testConnLabel).performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals("", testedKeys.last())
        composeRule.onNodeWithText(apiKeyLabel).performScrollTo().performClick()
        composeRule.onNodeWithText(apiKeyLabel).performKeyInput {
            withKeyDown(Key.CtrlLeft) { pressKey(Key.Z) }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(testConnLabel).performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals("", testedKeys.last())

        // 6. Leaving AI_ESTIMATOR clears FLAG_SECURE, resets revealKey, and wipes draft + undo history
        composeRule.onNodeWithText(apiKeyLabel).performScrollTo().performTextInput("AIzaLeaveDraft77")
        composeRule.onNodeWithContentDescription("Show API key").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Hide API key").assertIsDisplayed()

        // Navigate back (compact) or switch category (expanded two-pane)
        val isTwoPane = composeRule.onAllNodesWithText(goalCategoryTitle)
            .fetchSemanticsNodes().isNotEmpty()
        if (isTwoPane) {
            composeRule.onNodeWithText(goalCategoryTitle).performClick()
        } else {
            composeRule.onNodeWithContentDescription(navigateBackDesc).performClick()
        }
        composeRule.waitForIdle()
        assertFalse("FLAG_SECURE must be cleared after leaving AI_ESTIMATOR", hasFlagSecure())

        // Re-enter AI_ESTIMATOR -> revealKey reset to false, field empty, undo history empty
        composeRule.onNodeWithText(aiCategoryTitle).performScrollTo().performClick()
        composeRule.waitForIdle()
        assertTrue(hasFlagSecure())
        composeRule.onNodeWithContentDescription("Show API key").assertIsDisplayed()
        composeRule.onNodeWithText(testConnLabel).performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals("", testedKeys.last())
        composeRule.onNodeWithText(apiKeyLabel).performScrollTo().performClick()
        composeRule.onNodeWithText(apiKeyLabel).performKeyInput {
            withKeyDown(Key.CtrlLeft) { pressKey(Key.Z) }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(testConnLabel).performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals("", testedKeys.last())

        // 7. Switching routing mode away from Cloud BYOK disposes ApiKeySettingsSection -> clears FLAG_SECURE & wipes draft
        composeRule.onNodeWithText(apiKeyLabel).performScrollTo().performTextInput("AIzaModeDraft66")
        composeRule.onNodeWithText(testConnLabel).performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals("AIzaModeDraft66", testedKeys.last())
        composeRule.onNodeWithText(disabledModeTitle).performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithContentDescription("Show API key").fetchSemanticsNodes().isEmpty() &&
                !hasFlagSecure()
        }
        composeRule.onNodeWithText(autoModeTitle).performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText(apiKeyLabel).fetchSemanticsNodes().isNotEmpty() &&
                hasFlagSecure()
        }
        composeRule.onNodeWithText(testConnLabel).performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals("", testedKeys.last())

        // 8. Disposing SettingsScreen clears FLAG_SECURE
        composeRule.runOnIdle { showSettings = false }
        composeRule.waitForIdle()
        assertFalse(hasFlagSecure())
    }

    @Test
    fun settingsScreen_directAiEntrySetsFlagSecureAndClearsOnDispose() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val apiKeyLabel = context.getString(R.string.settings_api_key_label)
        var showSettings by mutableStateOf(true)

        composeRule.setContent {
            KcalioTheme(dynamicColor = false) {
                if (showSettings) {
                    SettingsScreen(
                        uiState = SettingsUiState(
                            aiPreferences = AiPreferences(routingMode = AiRoutingMode.BYOK_ONLY),
                            isLoaded = true,
                        ),
                        onNavigateBack = {},
                        onSaveApiKey = {},
                        onClearApiKey = {},
                        onTestConnection = {},
                        onConsumeClearKeyInputEvent = {},
                        onSelectPresetModel = {},
                        onSelectCustomModelOption = {},
                        onCustomModelDraftChange = {},
                        onApplyCustomModel = {},
                        onToggleGoogleSearchGrounding = {},
                        initialCategory = SettingsCategory.AI_ESTIMATOR,
                    )
                }
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText(apiKeyLabel).performScrollTo().assertIsDisplayed()
        assertTrue(hasFlagSecure())

        composeRule.runOnIdle { showSettings = false }
        composeRule.waitForIdle()
        assertFalse(hasFlagSecure())
    }

    @Test
    fun apiKeySection_preservesPreExistingFlagSecure_refCountsOverlap_andWipesUndoHistoryDirectly() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val apiKeyLabel = context.getString(R.string.settings_api_key_label)
        val clearKeyLabel = context.getString(R.string.settings_api_key_clear)

        val fieldState = TextFieldState()
        var showFirst by mutableStateOf(false)
        var showSecond by mutableStateOf(false)
        var clearCallbacks = 0

        composeRule.setContent {
            KcalioTheme(dynamicColor = false) {
                Column {
                    if (showFirst) {
                        ApiKeySettingsSection(
                            apiKeyStatus = ApiKeyStatus(isConfigured = true, maskedPreview = "••••1234"),
                            apiKeyFieldState = fieldState,
                            keyFeedbackMessage = null,
                            keyFeedbackIsError = false,
                            testConnectionState = TestConnectionUiState.Idle,
                            emphasizePrimarySave = false,
                            onSaveApiKey = {},
                            onClearApiKey = { clearCallbacks++ }, // Intentionally no clearKeyInputEventId
                            onTestConnection = {},
                            onOpenApiKeysStudio = {},
                            opensInBrowserLabel = "Opens in browser",
                        )
                    }
                    if (showSecond) {
                        ApiKeySettingsSection(
                            apiKeyStatus = ApiKeyStatus(isConfigured = false, maskedPreview = null),
                            apiKeyFieldState = TextFieldState(),
                            keyFeedbackMessage = null,
                            keyFeedbackIsError = false,
                            testConnectionState = TestConnectionUiState.Idle,
                            emphasizePrimarySave = false,
                            onSaveApiKey = {},
                            onClearApiKey = {},
                            onTestConnection = {},
                            onOpenApiKeysStudio = {},
                            opensInBrowserLabel = "Opens in browser",
                        )
                    }
                }
            }
        }

        // 1. Overlapping acquire/release ref-counts FLAG_SECURE until the final consumer disposes
        assertFalse(hasFlagSecure())
        composeRule.runOnIdle {
            showFirst = true
            showSecond = true
        }
        composeRule.waitForIdle()
        assertTrue(hasFlagSecure())

        composeRule.runOnIdle { showSecond = false }
        composeRule.waitForIdle()
        assertTrue("FLAG_SECURE must stay active while first section is still composed", hasFlagSecure())

        // 2. Direct TextFieldState.undoState check: Clear button wipes text + undo history without event emission
        composeRule.onNodeWithText(apiKeyLabel).performTextInput("AIzaUndoProof1")
        composeRule.waitForIdle()
        assertEquals("AIzaUndoProof1", fieldState.text.toString())
        assertTrue("Expected undo history to be populated after typing", fieldState.undoState.canUndo)

        composeRule.onNodeWithText(clearKeyLabel).performClick()
        composeRule.waitForIdle()
        assertEquals(1, clearCallbacks)
        assertEquals("", fieldState.text.toString())
        assertFalse("Clear button must wipe TextFieldState undo history", fieldState.undoState.canUndo)

        // 3. Disposing ApiKeySettingsSection wipes both draft text and undo history and releases FLAG_SECURE
        composeRule.onNodeWithText(apiKeyLabel).performTextInput("AIzaDisposeProof2")
        composeRule.waitForIdle()
        assertTrue(fieldState.undoState.canUndo)

        composeRule.runOnIdle { showFirst = false }
        composeRule.waitForIdle()
        assertEquals("", fieldState.text.toString())
        assertFalse("Disposing ApiKeySettingsSection must wipe undo history", fieldState.undoState.canUndo)
        assertFalse(hasFlagSecure())

        // 4. Pre-existing FLAG_SECURE on Activity window must be preserved on dispose
        composeRule.runOnUiThread {
            composeRule.activity.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        try {
            assertTrue(hasFlagSecure())
            composeRule.runOnIdle { showFirst = true }
            composeRule.waitForIdle()
            assertTrue(hasFlagSecure())

            composeRule.runOnIdle { showFirst = false }
            composeRule.waitForIdle()
            assertTrue(
                "Pre-existing FLAG_SECURE on the window must not be cleared on section dispose",
                hasFlagSecure(),
            )
        } finally {
            composeRule.runOnUiThread {
                composeRule.activity.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        }
    }

    @Test
    fun settingsScreen_doesNotPersistApiKeyDraftOrRevealStateAcrossStateRestoration() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val apiKeyLabel = context.getString(R.string.settings_api_key_label)
        val testConnLabel = context.getString(R.string.settings_api_key_test)
        val restorationTester = StateRestorationTester(composeRule)
        val testedKeys = mutableListOf<String>()

        restorationTester.setContent {
            KcalioTheme(dynamicColor = false) {
                SettingsScreen(
                    uiState = SettingsUiState(
                        aiPreferences = AiPreferences(routingMode = AiRoutingMode.BYOK_ONLY),
                        isLoaded = true,
                    ),
                    onNavigateBack = {},
                    onSaveApiKey = {},
                    onClearApiKey = {},
                    onTestConnection = { unsaved -> testedKeys.add(unsaved) },
                    onConsumeClearKeyInputEvent = {},
                    onSelectPresetModel = {},
                    onSelectCustomModelOption = {},
                    onCustomModelDraftChange = {},
                    onApplyCustomModel = {},
                    onToggleGoogleSearchGrounding = {},
                    initialCategory = SettingsCategory.AI_ESTIMATOR,
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText(apiKeyLabel).performScrollTo().performTextInput("AIzaNeverSaveMe")
        composeRule.onNodeWithContentDescription("Show API key").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Hide API key").assertIsDisplayed()
        composeRule.onNodeWithText(testConnLabel).performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals("AIzaNeverSaveMe", testedKeys.last())

        // Emulate Activity/state restoration: non-saveable draft & revealKey must NOT survive
        restorationTester.emulateSavedInstanceStateRestore()
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription("Show API key").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(apiKeyLabel)
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Password))
            .assert(isPasswordObfuscated(true))
        composeRule.onNodeWithText(testConnLabel).performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals("", testedKeys.last())
    }

    @Test
    fun settingsScreen_systemBackFromCompactAiEstimatorWipesDraftAndClearsFlagSecure() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val aiCategoryTitle = context.getString(R.string.settings_category_ai_title)
        val goalCategoryTitle = context.getString(R.string.settings_category_goal_formula_title)
        val apiKeyLabel = context.getString(R.string.settings_api_key_label)
        val testConnLabel = context.getString(R.string.settings_api_key_test)
        val testedKeys = mutableListOf<String>()

        composeRule.setContent {
            KcalioTheme(dynamicColor = false) {
                SettingsScreen(
                    uiState = SettingsUiState(
                        aiPreferences = AiPreferences(routingMode = AiRoutingMode.BYOK_ONLY),
                        isLoaded = true,
                    ),
                    onNavigateBack = {},
                    onSaveApiKey = {},
                    onClearApiKey = {},
                    onTestConnection = { unsaved -> testedKeys.add(unsaved) },
                    onConsumeClearKeyInputEvent = {},
                    onSelectPresetModel = {},
                    onSelectCustomModelOption = {},
                    onCustomModelDraftChange = {},
                    onApplyCustomModel = {},
                    onToggleGoogleSearchGrounding = {},
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText(aiCategoryTitle).performScrollTo().performClick()
        composeRule.waitForIdle()
        assertTrue(hasFlagSecure())

        composeRule.onNodeWithText(apiKeyLabel).performScrollTo().performTextInput("AIzaSystemBack99")
        composeRule.onNodeWithText(testConnLabel).performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals("AIzaSystemBack99", testedKeys.last())

        val isTwoPane = composeRule.onAllNodesWithText(goalCategoryTitle)
            .fetchSemanticsNodes().isNotEmpty()
        if (!isTwoPane) {
            composeRule.runOnUiThread {
                composeRule.activity.onBackPressedDispatcher.onBackPressed()
            }
            composeRule.waitForIdle()
            assertFalse("System back from AI_ESTIMATOR must clear FLAG_SECURE", hasFlagSecure())

            composeRule.onNodeWithText(aiCategoryTitle).performScrollTo().performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText(testConnLabel).performScrollTo().performClick()
            composeRule.waitForIdle()
            assertEquals("", testedKeys.last())
        }
    }

    private fun isPasswordObfuscated(expected: Boolean): SemanticsMatcher =
        SemanticsMatcher("IsPasswordObfuscated == $expected") { node ->
            node.config.any { (key, value) ->
                key.name == "IsPasswordObfuscated" && value == expected
            }
        }

    private fun hasFlagSecure(): Boolean {
        var isSet = false
        composeRule.runOnUiThread {
            val flags = composeRule.activity.window.attributes.flags
            isSet = (flags and WindowManager.LayoutParams.FLAG_SECURE) != 0
        }
        return isSet
    }
}
