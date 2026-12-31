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
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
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
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.kcalio.app.BuildConfig
import com.kcalio.app.R
import com.kcalio.app.data.local.security.ApiKeyStatus
import com.kcalio.app.domain.model.AiPreferences
import com.kcalio.app.domain.model.AiProviderPreset
import com.kcalio.app.domain.model.AiProviderProtocol
import com.kcalio.app.domain.model.AiRoutingMode
import com.kcalio.app.ui.settings.AiProviderLinks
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
        composeRule.onNodeWithText(apiKeyLabel).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Show API key").performScrollTo().assertIsDisplayed()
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

    @Test
    fun settingsScreen_sevenPresetSelectorSwitchesProvidersWipesKeyDraftAndUpdatesLinksAndModels() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val providerHeading = context.getString(R.string.settings_provider_heading)
        val keylessBadge = context.getString(R.string.settings_provider_keyless_badge)
        val apiKeyLabel = context.getString(R.string.settings_api_key_label)
        val testConnLabel = context.getString(R.string.settings_api_key_test)
        val showKeyCd = context.getString(R.string.settings_api_key_show_cd)
        val hideKeyCd = context.getString(R.string.settings_api_key_hide_cd)
        val endpointHeading = context.getString(R.string.settings_endpoint_heading)

        var uiState by mutableStateOf(
            SettingsUiState(
                aiPreferences = AiPreferences(
                    providerPreset = AiProviderPreset.GEMINI,
                    routingMode = AiRoutingMode.BYOK_ONLY,
                ),
                isLoaded = true,
            ),
        )
        val selectedPresets = mutableListOf<AiProviderPreset>()
        val selectedModels = mutableListOf<String>()
        val testedKeys = mutableListOf<String>()

        composeRule.setContent {
            KcalioTheme(dynamicColor = false) {
                SettingsScreen(
                    uiState = uiState,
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
                    onSelectProviderPreset = { preset ->
                        selectedPresets.add(preset)
                        uiState = uiState.copy(
                            aiPreferences = uiState.aiPreferences.copy(
                                providerPreset = preset,
                                selectedModelId = preset.defaultModelId,
                                useCustomModel = false,
                                allowLocalHttp = preset == AiProviderPreset.OLLAMA_LOCAL,
                            ),
                            endpointUrlDraft = preset.defaultBaseUrl,
                            allowLocalHttpDraft = preset == AiProviderPreset.OLLAMA_LOCAL,
                        )
                    },
                    onSelectModel = { modelId ->
                        selectedModels.add(modelId)
                        uiState = uiState.copy(
                            aiPreferences = uiState.aiPreferences.copy(
                                selectedModelId = modelId,
                                useCustomModel = false,
                            ),
                        )
                    },
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText(providerHeading).performScrollTo().assertIsDisplayed()

        // All 7 presets render in the selector, with Key optional badges on Ollama & Custom
        for (preset in AiProviderPreset.entries) {
            composeRule.onNodeWithText(preset.displayName).performScrollTo().assertIsDisplayed()
        }
        composeRule.onAllNodesWithText(keylessBadge).assertCountEquals(2)
        assertTrue(composeRule.onAllNodesWithText(endpointHeading).fetchSemanticsNodes().isEmpty())

        // Gemini links are shown initially
        val geminiLinks = requireNotNull(AiProviderLinks.linksFor(AiProviderPreset.GEMINI))
        composeRule.onNodeWithText(geminiLinks.apiKeysDisplayHost).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(geminiLinks.modelIdsDisplayHost).performScrollTo().assertIsDisplayed()

        // Enter an unsaved key draft & reveal it, then switch to OpenAI -> draft & reveal must wipe
        composeRule.onNodeWithText(apiKeyLabel).performScrollTo().performTextInput("AIzaSwitchWipe")
        composeRule.onNodeWithContentDescription(showKeyCd).performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(hideKeyCd).assertIsDisplayed()

        composeRule.onNodeWithText(AiProviderPreset.OPENAI.displayName).performScrollTo().performClick()
        composeRule.waitForIdle()

        assertEquals(listOf(AiProviderPreset.OPENAI), selectedPresets)
        composeRule.onNode(hasText(AiProviderPreset.OPENAI.displayName) and isSelected())
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithContentDescription(showKeyCd).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(apiKeyLabel).performScrollTo().assert(isPasswordObfuscated(true))
        composeRule.onNodeWithText(testConnLabel).performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals("", testedKeys.last())

        // Ctrl+Z must not resurrect the cleared draft from the prior provider
        composeRule.onNodeWithText(apiKeyLabel).performScrollTo().performClick()
        composeRule.onNodeWithText(apiKeyLabel).performKeyInput {
            withKeyDown(Key.CtrlLeft) { pressKey(Key.Z) }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(testConnLabel).performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals("", testedKeys.last())

        // OpenAI links & model options appear, and selecting a non-Gemini model invokes onSelectModel
        val openAiLinks = requireNotNull(AiProviderLinks.linksFor(AiProviderPreset.OPENAI))
        composeRule.onNodeWithText(openAiLinks.apiKeysDisplayHost).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(openAiLinks.modelIdsDisplayHost).performScrollTo().assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithText(geminiLinks.apiKeysDisplayHost).fetchSemanticsNodes().isEmpty())

        composeRule.onNodeWithText("GPT-4.1 mini").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("gpt-4.1-mini"), selectedModels)
    }

    @Test
    fun settingsScreen_ollamaAndCustomEndpointControlsToggleLocalHttpValidateUrlAndHideProviderLinks() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val endpointHeading = context.getString(R.string.settings_endpoint_heading)
        val protocolHeading = context.getString(R.string.settings_protocol_heading)
        val protocolGemini = context.getString(R.string.settings_protocol_gemini)
        val protocolOpenAi = context.getString(R.string.settings_protocol_openai)
        val protocolAnthropic = context.getString(R.string.settings_protocol_anthropic)
        val baseUrlLabel = context.getString(R.string.settings_endpoint_url_label)
        val applyLabel = context.getString(R.string.settings_endpoint_url_apply)
        val allowLocalHttpTitle = context.getString(R.string.settings_allow_local_http_title)
        val optionalKeyPill = context.getString(R.string.settings_api_key_optional_not_configured)
        val testConnLabel = context.getString(R.string.settings_api_key_test)
        val studioLinkTitle = context.getString(R.string.settings_api_key_studio_link_title)
        val modelIdsLinkTitle = context.getString(R.string.settings_model_ids_link_title)
        val customModelLabel = context.getString(R.string.settings_custom_model_label)

        var uiState by mutableStateOf(
            SettingsUiState(
                apiKeyStatus = ApiKeyStatus(isConfigured = false, maskedPreview = null),
                aiPreferences = AiPreferences(
                    providerPreset = AiProviderPreset.OLLAMA_LOCAL,
                    customBaseUrl = AiProviderPreset.OLLAMA_LOCAL.defaultBaseUrl,
                    allowLocalHttp = true,
                    selectedModelId = AiProviderPreset.OLLAMA_LOCAL.defaultModelId,
                    routingMode = AiRoutingMode.BYOK_ONLY,
                ),
                endpointUrlDraft = AiProviderPreset.OLLAMA_LOCAL.defaultBaseUrl,
                allowLocalHttpDraft = true,
                isLoaded = true,
            ),
        )
        var applyEndpointCalls = 0
        val localHttpToggles = mutableListOf<Boolean>()
        val selectedProtocols = mutableListOf<AiProviderProtocol>()
        var keylessTests = 0

        composeRule.setContent {
            KcalioTheme(dynamicColor = false) {
                SettingsScreen(
                    uiState = uiState,
                    onNavigateBack = {},
                    onSaveApiKey = {},
                    onClearApiKey = {},
                    onTestConnection = { keylessTests++ },
                    onConsumeClearKeyInputEvent = {},
                    onSelectPresetModel = {},
                    onSelectCustomModelOption = {},
                    onCustomModelDraftChange = {},
                    onApplyCustomModel = {},
                    onToggleGoogleSearchGrounding = {},
                    initialCategory = SettingsCategory.AI_ESTIMATOR,
                    onSelectCustomProtocol = { protocol ->
                        selectedProtocols.add(protocol)
                        uiState = uiState.copy(
                            aiPreferences = uiState.aiPreferences.copy(customProtocol = protocol),
                        )
                    },
                    onEndpointUrlDraftChange = { draft ->
                        uiState = uiState.copy(endpointUrlDraft = draft, endpointUrlError = null)
                    },
                    onApplyEndpointUrl = { applyEndpointCalls++ },
                    onSetAllowLocalHttp = { enabled ->
                        localHttpToggles.add(enabled)
                        uiState = uiState.copy(allowLocalHttpDraft = enabled)
                    },
                )
            }
        }

        composeRule.waitForIdle()
        // Ollama shows Endpoint & local network, Base URL, Allow local HTTP (ON), Optional key, keyless Test, and hides Custom protocol & external links
        composeRule.onNodeWithText(endpointHeading).performScrollTo().assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithText(protocolHeading).fetchSemanticsNodes().isEmpty())
        composeRule.onNodeWithText(baseUrlLabel).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(allowLocalHttpTitle).performScrollTo().assertIsOn()
        composeRule.onNodeWithText(optionalKeyPill).performScrollTo().assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithText(studioLinkTitle).fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText(modelIdsLinkTitle).fetchSemanticsNodes().isEmpty())

        // Keyless Test connection fires cleanly without a saved key
        composeRule.onNodeWithText(testConnLabel).performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(1, keylessTests)

        // Toggle Allow local HTTP off, edit Base URL, click Apply, and display endpoint error
        composeRule.onNodeWithText(allowLocalHttpTitle).performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(false), localHttpToggles)
        composeRule.onNodeWithText(allowLocalHttpTitle).assertIsOff()

        composeRule.onNodeWithText(baseUrlLabel).performScrollTo().performTextReplacement("http://192.168.1.50:11434/v1")
        composeRule.waitForIdle()
        assertEquals("http://192.168.1.50:11434/v1", uiState.endpointUrlDraft)

        composeRule.onNodeWithText(applyLabel).performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(1, applyEndpointCalls)

        composeRule.runOnIdle {
            uiState = uiState.copy(
                endpointUrlError = "Cleartext http:// endpoints require enabling Allow local HTTP.",
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Cleartext http:// endpoints require enabling Allow local HTTP.")
            .performScrollTo()
            .assertIsDisplayed()

        // Custom preset reveals 3-protocol selector, auto-expands Custom Model ID input, and keeps external links hidden
        composeRule.runOnIdle {
            uiState = uiState.copy(
                aiPreferences = AiPreferences(
                    providerPreset = AiProviderPreset.CUSTOM,
                    customProtocol = AiProviderProtocol.OPENAI_COMPATIBLE,
                    customBaseUrl = "https://llm.internal/v1",
                    allowLocalHttp = false,
                    selectedModelId = "",
                    routingMode = AiRoutingMode.BYOK_ONLY,
                ),
                endpointUrlDraft = "https://llm.internal/v1",
                endpointUrlError = null,
                allowLocalHttpDraft = false,
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(protocolHeading).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(protocolGemini).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(protocolOpenAi).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(protocolAnthropic).performScrollTo().assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(AiProviderProtocol.ANTHROPIC), selectedProtocols)
        composeRule.onNodeWithText(customModelLabel).performScrollTo().assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithText(studioLinkTitle).fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText(modelIdsLinkTitle).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun settingsScreen_googleSearchGroundingShownOnlyForGeminiProtocol() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val groundingTitle = context.getString(R.string.settings_grounding_title)

        var uiState by mutableStateOf(
            SettingsUiState(
                aiPreferences = AiPreferences(
                    providerPreset = AiProviderPreset.GEMINI,
                    routingMode = AiRoutingMode.BYOK_ONLY,
                ),
                isLoaded = true,
            ),
        )

        composeRule.setContent {
            KcalioTheme(dynamicColor = false) {
                SettingsScreen(
                    uiState = uiState,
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

        // Visible for GEMINI preset
        composeRule.onNodeWithText(groundingTitle).performScrollTo().assertIsDisplayed()

        // Hidden for all non-Gemini cloud & local presets
        val nonGeminiPresets = listOf(
            AiProviderPreset.OPENAI,
            AiProviderPreset.ANTHROPIC,
            AiProviderPreset.OPENROUTER,
            AiProviderPreset.GROQ,
            AiProviderPreset.OLLAMA_LOCAL,
        )
        for (preset in nonGeminiPresets) {
            composeRule.runOnIdle {
                uiState = uiState.copy(
                    aiPreferences = AiPreferences(
                        providerPreset = preset,
                        selectedModelId = preset.defaultModelId,
                        routingMode = AiRoutingMode.BYOK_ONLY,
                    ),
                )
            }
            composeRule.waitForIdle()
            assertTrue(
                "Google Search grounding must be hidden for ${preset.name}",
                composeRule.onAllNodesWithText(groundingTitle).fetchSemanticsNodes().isEmpty(),
            )
        }

        // CUSTOM with OPENAI_COMPATIBLE or ANTHROPIC hides grounding; CUSTOM with GEMINI protocol shows it
        composeRule.runOnIdle {
            uiState = uiState.copy(
                aiPreferences = AiPreferences(
                    providerPreset = AiProviderPreset.CUSTOM,
                    customProtocol = AiProviderProtocol.ANTHROPIC,
                    routingMode = AiRoutingMode.BYOK_ONLY,
                ),
            )
        }
        composeRule.waitForIdle()
        assertTrue(composeRule.onAllNodesWithText(groundingTitle).fetchSemanticsNodes().isEmpty())

        composeRule.runOnIdle {
            uiState = uiState.copy(
                aiPreferences = AiPreferences(
                    providerPreset = AiProviderPreset.CUSTOM,
                    customProtocol = AiProviderProtocol.GEMINI,
                    routingMode = AiRoutingMode.BYOK_ONLY,
                ),
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(groundingTitle).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun settingsScreen_fossFlavorHidesNanoUiAndNormalizesNanoRoutingModes() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val autoModeTitle = context.getString(R.string.settings_routing_auto_title)
        val nanoModeTitle = context.getString(R.string.settings_routing_nano_title)
        val byokModeTitle = context.getString(R.string.settings_routing_byok_title)
        val fossByokSummary = context.getString(R.string.settings_routing_foss_byok_summary)
        val nanoHeading = context.getString(R.string.settings_nano_heading)
        val nanoUsageHeading = context.getString(R.string.settings_usage_nano_heading)
        val byokUsageHeading = context.getString(R.string.settings_usage_byok_heading)
        val providerHeading = context.getString(R.string.settings_provider_heading)
        val fossDisabledNote = context.getString(R.string.settings_ai_disabled_detail_note_foss)
        val fullDisabledNote = context.getString(R.string.settings_ai_disabled_detail_note)

        var uiState by mutableStateOf(
            SettingsUiState(
                aiPreferences = AiPreferences(
                    providerPreset = AiProviderPreset.GEMINI,
                    routingMode = AiRoutingMode.AUTO,
                ),
                onDeviceNanoSupported = false,
                isLoaded = true,
            ),
        )

        composeRule.setContent {
            KcalioTheme(dynamicColor = false) {
                SettingsScreen(
                    uiState = uiState,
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

        // In FOSS, AUTO normalizes to BYOK_ONLY; Nano routing rows, download card, and Nano usage stay hidden
        composeRule.onNodeWithText(byokModeTitle).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(fossByokSummary).performScrollTo().assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithText(autoModeTitle).fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText(nanoModeTitle).fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText(nanoHeading).fetchSemanticsNodes().isEmpty())
        composeRule.onNodeWithText(providerHeading).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(byokUsageHeading).performScrollTo().assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithText(nanoUsageHeading).fetchSemanticsNodes().isEmpty())

        // Stored NANO_ONLY normalizes to DISABLED in FOSS with FOSS-specific note and hidden BYOK controls
        composeRule.runOnIdle {
            uiState = uiState.copy(
                aiPreferences = uiState.aiPreferences.copy(routingMode = AiRoutingMode.NANO_ONLY),
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(fossDisabledNote).performScrollTo().assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithText(fullDisabledNote).fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText(providerHeading).fetchSemanticsNodes().isEmpty())

        // Verify BuildConfig.ENABLE_ON_DEVICE_NANO matches the active build flavor
        composeRule.runOnIdle {
            uiState = uiState.copy(
                aiPreferences = uiState.aiPreferences.copy(routingMode = AiRoutingMode.AUTO),
                onDeviceNanoSupported = BuildConfig.ENABLE_ON_DEVICE_NANO,
            )
        }
        composeRule.waitForIdle()
        if (BuildConfig.ENABLE_ON_DEVICE_NANO) {
            composeRule.onNodeWithText(autoModeTitle).performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithText(nanoHeading).performScrollTo().assertIsDisplayed()
        } else {
            assertTrue(composeRule.onAllNodesWithText(autoModeTitle).fetchSemanticsNodes().isEmpty())
            assertTrue(composeRule.onAllNodesWithText(nanoHeading).fetchSemanticsNodes().isEmpty())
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
