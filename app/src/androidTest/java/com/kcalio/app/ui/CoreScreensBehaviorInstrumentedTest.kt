package com.kcalio.app.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kcalio.app.BuildConfig
import com.kcalio.app.R
import com.kcalio.app.data.local.security.ApiKeyStatus
import com.kcalio.app.domain.model.AiPreferences
import com.kcalio.app.domain.model.AiProviderPreset
import com.kcalio.app.domain.model.AiRoutingMode
import com.kcalio.app.domain.model.AiSource
import com.kcalio.app.domain.model.DailyNutritionSummary
import com.kcalio.app.domain.model.FoodLogEntry
import com.kcalio.app.domain.model.MealSlot
import com.kcalio.app.domain.model.NanoAvailabilityState
import com.kcalio.app.ui.ai.AiEstimatorError
import com.kcalio.app.ui.ai.AiEstimatorScreen
import com.kcalio.app.ui.ai.AiEstimatorUiState
import com.kcalio.app.ui.diary.CustomFoodSheetContent
import com.kcalio.app.ui.diary.DiaryScreen
import com.kcalio.app.ui.diary.DiarySnackbarEvent
import com.kcalio.app.ui.diary.DiaryUiState
import com.kcalio.app.ui.diary.MealSlotSection
import com.kcalio.app.ui.diary.QuickAddContent
import com.kcalio.app.ui.settings.BackupRestoreSection
import com.kcalio.app.ui.settings.NanoDownloadCard
import com.kcalio.app.ui.settings.VaultStatusMessage
import com.kcalio.app.ui.theme.KcalioTheme
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class CoreScreensBehaviorInstrumentedTest {

    @get:Rule
    val composeRule = createComposeRule()

    // =========================================================================
    // DiaryScreen
    // =========================================================================

    @Test
    fun diaryScreen_hidesAiEstimateActionWhenDisabledAndShowsWhenEnabled() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val logMealDesc = context.getString(R.string.log_meal_action)
        val aiEstimateLabel = context.getString(R.string.ai_estimate)
        val quickAddLabel = context.getString(R.string.quick_add)

        var aiEnabled by mutableStateOf(false)
        composeRule.setContent {
            KcalioTheme(dynamicColor = false) {
                DiaryScreen(
                    uiState = sampleDiaryUiState(isAiEnabled = aiEnabled),
                    onPreviousDay = {},
                    onNextDay = {},
                    onGoToToday = {},
                    onUpdateCustomFoodSearchQuery = {},
                    onLogQuickAdd = { _, _, _, _, _, _, _, _, _, _ -> },
                    onLogCustomFood = { _, _, _, _, _, _ -> },
                    onToggleCustomFoodFavorite = { _, _ -> },
                    onSoftDeleteCustomFood = {},
                    onHardDeleteCustomFood = {},
                    onSoftDeleteFoodLog = {},
                    onUndoSoftDeleteFoodLog = {},
                    onConsumeSnackbarEvent = {},
                )
            }
        }

        composeRule.onNodeWithContentDescription(logMealDesc).assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(quickAddLabel).assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithText(aiEstimateLabel).fetchSemanticsNodes().isEmpty())

        composeRule.runOnIdle { aiEnabled = true }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(aiEstimateLabel).assertIsDisplayed()
    }

    @Test
    fun diaryScreen_expandsMealEntryDeletesAndTriggersUndoSnackbarCallback() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val removeLabel = context.getString(R.string.diary_remove_entry)
        val undoLabel = context.getString(R.string.undo)

        var deletedId: Long? = null
        var undoneId: Long? = null
        var consumedSnackbarId: Long? = null

        val entry = FoodLogEntry(
            id = 42L,
            dateIso = "2026-12-28",
            mealSlot = MealSlot.BREAKFAST,
            foodName = "Oatmeal Bowl",
            grams = 250.0,
            kcal = 310.0,
            proteinG = 12.0,
            carbsG = 52.0,
            fatG = 6.0,
            aiSource = AiSource.MANUAL,
        )
        var uiState by mutableStateOf(sampleDiaryUiState(entries = listOf(entry)))

        composeRule.setContent {
            KcalioTheme(dynamicColor = false) {
                DiaryScreen(
                    uiState = uiState,
                    onPreviousDay = {},
                    onNextDay = {},
                    onGoToToday = {},
                    onUpdateCustomFoodSearchQuery = {},
                    onLogQuickAdd = { _, _, _, _, _, _, _, _, _, _ -> },
                    onLogCustomFood = { _, _, _, _, _, _ -> },
                    onToggleCustomFoodFavorite = { _, _ -> },
                    onSoftDeleteCustomFood = {},
                    onHardDeleteCustomFood = {},
                    onSoftDeleteFoodLog = { id ->
                        deletedId = id
                        uiState = sampleDiaryUiState(
                            entries = emptyList(),
                            snackbarEvent = DiarySnackbarEvent(
                                id = 7L,
                                message = "Removed Oatmeal Bowl",
                                undoLogId = id,
                            ),
                        )
                    },
                    onUndoSoftDeleteFoodLog = { id -> undoneId = id },
                    onConsumeSnackbarEvent = { id ->
                        consumedSnackbarId = id
                        uiState = uiState.copy(snackbarEvent = null)
                    },
                )
            }
        }

        // Collapse and re-expand the Breakfast meal slot header (LazyColumn uses performScrollToNode)
        val breakfastExpanded = hasText("Breakfast") and hasStateDescription("Expanded")
        val breakfastCollapsed = hasText("Breakfast") and hasStateDescription("Collapsed")
        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(breakfastExpanded)
        composeRule.onNode(breakfastExpanded).assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNode(breakfastCollapsed).assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithText("Oatmeal Bowl").fetchSemanticsNodes().isEmpty())

        composeRule.onNode(breakfastCollapsed).assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNode(breakfastExpanded).assertIsDisplayed()
        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Oatmeal Bowl"))
        composeRule.onNodeWithText("Oatmeal Bowl").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        // Delete entry -> snackbar appears with Undo -> click Undo invokes callback
        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(removeLabel))
        composeRule.onNodeWithText(removeLabel).assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(42L, deletedId)

        composeRule.onNodeWithText("Removed Oatmeal Bowl").assertIsDisplayed()
        composeRule.onNodeWithText(undoLabel).assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(42L, undoneId)
        assertEquals(7L, consumedSnackbarId)
    }

    // =========================================================================
    // QuickAddContent
    // =========================================================================

    @Test
    fun quickAddContent_validatesInputsSyncsOzToGramsAndSubmitsPayload() {
        var submitted: SubmittedQuickAdd? = null

        composeRule.setContent {
            KcalioTheme(dynamicColor = false) {
                QuickAddContent(
                    initialMealSlot = MealSlot.LUNCH,
                    onDismiss = {},
                    onSubmit = { slot, name, kcal, p, c, f, grams, notes, qty, unit ->
                        submitted = SubmittedQuickAdd(slot, name, kcal, p, c, f, grams, notes, qty, unit)
                    },
                )
            }
        }

        // Blank name -> validation error
        composeRule.onNodeWithText("Add entry").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Enter a food name.").performScrollTo().assertIsDisplayed()
        assertNull(submitted)

        // Name filled, calories blank -> validation error
        composeRule.onNodeWithText("Food name").performScrollTo().performTextInput("Almond Butter")
        composeRule.onNodeWithText("Add entry").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Enter a valid non-negative calorie value.").performScrollTo().assertIsDisplayed()
        assertNull(submitted)

        // Switch unit to "oz" and enter quantity "2" -> grams auto-syncs to 56.7
        composeRule.onNodeWithText("serving").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("oz").performScrollTo().assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Quantity").performScrollTo().performTextInput("2")
        composeRule.waitForIdle()
        composeRule.onNodeWithText("56.7").performScrollTo().assertIsDisplayed()

        // Fill calories and submit valid entry
        composeRule.onNodeWithText("Calories (kcal)").performScrollTo().performTextInput("380")
        composeRule.onNodeWithText("Add entry").performClick()
        composeRule.waitForIdle()

        val payload = requireNotNull(submitted)
        assertEquals(MealSlot.LUNCH, payload.mealSlot)
        assertEquals("Almond Butter", payload.foodName)
        assertEquals(380.0, payload.kcal, 0.001)
        assertEquals(56.7, payload.grams, 0.1)
        assertEquals(2.0, requireNotNull(payload.portionQuantity), 0.001)
        assertEquals("oz", payload.portionUnit)
    }

    // =========================================================================
    // CustomFoodSheetContent
    // =========================================================================

    @Test
    fun customFoodSheetContent_togglesEntryModeAndValidatesErrors() {
        var saveCalled = false
        composeRule.setContent {
            KcalioTheme(dynamicColor = false) {
                CustomFoodSheetContent(
                    editingFood = null,
                    onDismiss = {},
                    onSave = { _, _, _, _, _, _, _, _ -> saveCalled = true },
                )
            }
        }

        // Starts in Per serving mode showing live per-100g normalization preview
        composeRule.onNodeWithText("Normalized per 100g").performScrollTo().assertIsDisplayed()

        // Blank food name error
        composeRule.onNodeWithText("Save food").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Enter a food name.").performScrollTo().assertIsDisplayed()
        assertTrue(!saveCalled)

        // Switch to Per 100g mode -> normalization preview hides and per-100g error applies
        composeRule.onNodeWithText("Per 100g").performScrollTo().assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertTrue(composeRule.onAllNodesWithText("Normalized per 100g").fetchSemanticsNodes().isEmpty())

        composeRule.onNodeWithText("Food name").performScrollTo().performTextInput("Rolled Oats")
        Espresso.closeSoftKeyboard()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Save food").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Enter valid non-negative calories per 100g.").performScrollTo().assertIsDisplayed()
        assertTrue(!saveCalled)

        // Toggle back to Per serving mode -> preview returns
        composeRule.onNodeWithText("Per serving").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Normalized per 100g").performScrollTo().assertIsDisplayed()
    }

    // =========================================================================
    // AiEstimatorScreen
    // =========================================================================

    @Test
    fun aiEstimatorScreen_disabledModeShowsBannerAndDisablesControls() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        composeRule.setContent {
            KcalioTheme(dynamicColor = false) {
                AiEstimatorScreen(
                    uiState = AiEstimatorUiState(
                        targetDate = LocalDate.of(2026, 12, 28),
                        mealSlot = MealSlot.DINNER,
                        aiPreferences = AiPreferences(routingMode = AiRoutingMode.DISABLED),
                    ),
                    onNavigateBack = {},
                    onOpenSettings = {},
                    onPromptTextChange = {},
                    onSelectMealSlot = {},
                    onPhotoPicked = {},
                    onPrepareCameraCapture = {},
                    onCameraCaptureResult = {},
                    onRemoveAttachedImage = {},
                    onEstimateMeal = {},
                    onOpenReviewSheet = {},
                    onDismissReviewSheet = {},
                    onToggleItemIncluded = { _, _ -> },
                    onUpdateItemName = { _, _ -> },
                    onUpdateItemGrams = { _, _ -> },
                    onUpdateItemNutrition = { _, _, _, _, _ -> },
                    onUpdateItemAssumptions = { _, _ -> },
                    onUpdateItemConfidence = { _, _ -> },
                    onToggleSaveToMyFoods = { _, _ -> },
                    onConfirmAndLog = {},
                    onConsumeConfirmedNavigationEvent = {},
                    onConfirmedLogged = {},
                )
            }
        }

        composeRule.onNodeWithText(context.getString(R.string.ai_estimator_disabled_title))
            .assertIsDisplayed()
        composeRule.onNode(
            hasText(context.getString(R.string.ai_estimator_disabled_title)) and isHeading(),
        ).assertIsDisplayed()
        assertTrue(
            composeRule.onAllNodesWithText(context.getString(R.string.ai_routing_mode_disabled))
                .fetchSemanticsNodes()
                .isEmpty(),
        )
        composeRule.onNodeWithText(context.getString(R.string.ai_estimator_disabled_body))
            .assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.ai_estimator_prompt_label))
            .performScrollTo()
            .assertIsNotEnabled()
        composeRule.onNodeWithText(context.getString(R.string.ai_estimator_pick_photo))
            .performScrollTo()
            .assertIsNotEnabled()
        composeRule.onNodeWithText(context.getString(R.string.ai_estimator_take_photo))
            .performScrollTo()
            .assertIsNotEnabled()
        composeRule.onNodeWithText(context.getString(R.string.ai_estimator_estimate_cta))
            .performScrollTo()
            .assertIsNotEnabled()
    }

    @Test
    fun aiEstimatorScreen_unauthorizedErrorShowsBannerAndInvokesNanoFallback() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        var fallbackClicks = 0

        composeRule.setContent {
            KcalioTheme(dynamicColor = false) {
                AiEstimatorScreen(
                    uiState = AiEstimatorUiState(
                        targetDate = LocalDate.of(2026, 12, 28),
                        mealSlot = MealSlot.LUNCH,
                        promptText = "Chicken adobo and rice",
                        aiPreferences = AiPreferences(routingMode = AiRoutingMode.AUTO),
                        estimationError = AiEstimatorError.Unauthorized(
                            message = "API key rejected (401)",
                            canFallbackToNano = true,
                        ),
                    ),
                    onNavigateBack = {},
                    onOpenSettings = {},
                    onPromptTextChange = {},
                    onSelectMealSlot = {},
                    onPhotoPicked = {},
                    onPrepareCameraCapture = {},
                    onCameraCaptureResult = {},
                    onRemoveAttachedImage = {},
                    onEstimateMeal = {},
                    onOpenReviewSheet = {},
                    onDismissReviewSheet = {},
                    onToggleItemIncluded = { _, _ -> },
                    onUpdateItemName = { _, _ -> },
                    onUpdateItemGrams = { _, _ -> },
                    onUpdateItemNutrition = { _, _, _, _, _ -> },
                    onUpdateItemAssumptions = { _, _ -> },
                    onUpdateItemConfidence = { _, _ -> },
                    onToggleSaveToMyFoods = { _, _ -> },
                    onConfirmAndLog = {},
                    onConsumeConfirmedNavigationEvent = {},
                    onConfirmedLogged = {},
                    onUseNanoFallback = { fallbackClicks += 1 },
                )
            }
        }

        composeRule.onNodeWithText("API key rejected (401)").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.ai_estimator_use_nano_cta))
            .performScrollTo()
            .assertIsDisplayed()
            .assertIsEnabled()
            .performClick()
        composeRule.waitForIdle()
        assertEquals(1, fallbackClicks)
    }

    @Test
    fun aiEstimatorScreen_fossModeHidesNanoUiNormalizesRoutingAndShowsFossDisabledCopy() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val byokOnlyLabel = context.getString(R.string.ai_routing_mode_byok_only)
        val autoLabel = context.getString(R.string.ai_routing_mode_auto)
        val disabledTitle = context.getString(R.string.ai_estimator_disabled_title)
        val fossDisabledBody = context.getString(R.string.ai_estimator_disabled_body_foss)
        val fullDisabledBody = context.getString(R.string.ai_estimator_disabled_body)
        val useNanoCta = context.getString(R.string.ai_estimator_use_nano_cta)
        val nanoStatuses = listOf(
            context.getString(R.string.ai_nano_status_checking),
            context.getString(R.string.ai_nano_status_available),
            context.getString(R.string.ai_nano_status_downloadable),
            context.getString(R.string.ai_nano_status_downloading),
            context.getString(R.string.ai_nano_status_unavailable),
            context.getString(R.string.ai_nano_status_download_failed),
        )

        var uiState by mutableStateOf(
            AiEstimatorUiState(
                targetDate = LocalDate.of(2026, 12, 28),
                mealSlot = MealSlot.LUNCH,
                promptText = "Chicken adobo and rice",
                apiKeyStatus = ApiKeyStatus(isConfigured = true, maskedPreview = "••••1234"),
                aiPreferences = AiPreferences(
                    providerPreset = AiProviderPreset.GEMINI,
                    routingMode = AiRoutingMode.AUTO,
                ),
                nanoAvailability = NanoAvailabilityState.Available,
                estimationError = AiEstimatorError.Unauthorized(
                    message = "API key rejected (401)",
                    canFallbackToNano = true,
                ),
                onDeviceNanoSupported = false,
            ),
        )

        composeRule.setContent {
            KcalioTheme(dynamicColor = false) {
                AiEstimatorScreen(
                    uiState = uiState,
                    onNavigateBack = {},
                    onOpenSettings = {},
                    onPromptTextChange = {},
                    onSelectMealSlot = {},
                    onPhotoPicked = {},
                    onPrepareCameraCapture = {},
                    onCameraCaptureResult = {},
                    onRemoveAttachedImage = {},
                    onEstimateMeal = {},
                    onOpenReviewSheet = {},
                    onDismissReviewSheet = {},
                    onToggleItemIncluded = { _, _ -> },
                    onUpdateItemName = { _, _ -> },
                    onUpdateItemGrams = { _, _ -> },
                    onUpdateItemNutrition = { _, _, _, _, _ -> },
                    onUpdateItemAssumptions = { _, _ -> },
                    onUpdateItemConfidence = { _, _ -> },
                    onToggleSaveToMyFoods = { _, _ -> },
                    onConfirmAndLog = {},
                    onConsumeConfirmedNavigationEvent = {},
                    onConfirmedLogged = {},
                )
            }
        }

        // AUTO normalizes to BYOK_ONLY in FOSS; Nano status & Nano fallback CTA stay hidden
        composeRule.onNodeWithText(byokOnlyLabel).assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithText(autoLabel).fetchSemanticsNodes().isEmpty())
        for (statusText in nanoStatuses) {
            assertTrue(
                "FOSS must hide Nano status '$statusText'",
                composeRule.onAllNodesWithText(statusText, substring = true).fetchSemanticsNodes().isEmpty(),
            )
        }
        composeRule.onNodeWithText("API key rejected (401)").performScrollTo().assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithText(useNanoCta).fetchSemanticsNodes().isEmpty())

        // NANO_ONLY normalizes to DISABLED in FOSS with FOSS-specific disabled banner copy
        composeRule.runOnIdle {
            uiState = uiState.copy(
                aiPreferences = uiState.aiPreferences.copy(routingMode = AiRoutingMode.NANO_ONLY),
                estimationError = null,
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(disabledTitle).assertIsDisplayed()
        composeRule.onNodeWithText(fossDisabledBody).assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithText(fullDisabledBody).fetchSemanticsNodes().isEmpty())
        composeRule.onNodeWithText(context.getString(R.string.ai_estimator_prompt_label))
            .performScrollTo()
            .assertIsNotEnabled()
        composeRule.onNodeWithText(context.getString(R.string.ai_estimator_estimate_cta))
            .performScrollTo()
            .assertIsNotEnabled()
    }

    @Test
    fun aiEstimatorScreen_multiProviderLocalBadgeAndGroundingBadgeRespectProviderAndBuildConfig() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val localLabel = context.getString(R.string.ai_network_local)
        val offlineLabel = context.getString(R.string.ai_network_offline)
        val configureKeyLabel = context.getString(R.string.ai_estimator_configure_key)
        val groundedBadge = context.getString(R.string.ai_estimator_grounded_badge)

        var uiState by mutableStateOf(
            AiEstimatorUiState(
                targetDate = LocalDate.of(2026, 12, 28),
                mealSlot = MealSlot.DINNER,
                apiKeyStatus = ApiKeyStatus(isConfigured = false, maskedPreview = null),
                aiPreferences = AiPreferences(
                    providerPreset = AiProviderPreset.OLLAMA_LOCAL,
                    allowLocalHttp = true,
                    selectedModelId = "qwen2.5:7b",
                    googleSearchGroundingEnabled = true,
                    routingMode = AiRoutingMode.AUTO,
                ),
                isOnline = false,
                nanoAvailability = NanoAvailabilityState.Available,
                onDeviceNanoSupported = BuildConfig.ENABLE_ON_DEVICE_NANO,
                isEndpointLocalOrPrivate = true,
            ),
        )

        composeRule.setContent {
            KcalioTheme(dynamicColor = false) {
                AiEstimatorScreen(
                    uiState = uiState,
                    onNavigateBack = {},
                    onOpenSettings = {},
                    onPromptTextChange = {},
                    onSelectMealSlot = {},
                    onPhotoPicked = {},
                    onPrepareCameraCapture = {},
                    onCameraCaptureResult = {},
                    onRemoveAttachedImage = {},
                    onEstimateMeal = {},
                    onOpenReviewSheet = {},
                    onDismissReviewSheet = {},
                    onToggleItemIncluded = { _, _ -> },
                    onUpdateItemName = { _, _ -> },
                    onUpdateItemGrams = { _, _ -> },
                    onUpdateItemNutrition = { _, _, _, _, _ -> },
                    onUpdateItemAssumptions = { _, _ -> },
                    onUpdateItemConfidence = { _, _ -> },
                    onToggleSaveToMyFoods = { _, _ -> },
                    onConfirmAndLog = {},
                    onConsumeConfirmedNavigationEvent = {},
                    onConfirmedLogged = {},
                )
            }
        }

        // Local Ollama endpoint bypasses offline & missing-key warnings, and never shows Grounded
        composeRule.onNodeWithText(localLabel).assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithText(offlineLabel).fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText(configureKeyLabel).fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText(groundedBadge).fetchSemanticsNodes().isEmpty())
        composeRule.onNodeWithText("Ollama (Local) · qwen2.5:7b", substring = true).assertIsDisplayed()

        // Verify active flavor matches BuildConfig.ENABLE_ON_DEVICE_NANO
        val expectedModeLabel = if (BuildConfig.ENABLE_ON_DEVICE_NANO) {
            context.getString(R.string.ai_routing_mode_auto)
        } else {
            context.getString(R.string.ai_routing_mode_byok_only)
        }
        composeRule.onNodeWithText(expectedModeLabel).assertIsDisplayed()

        // Non-Gemini cloud preset suppresses Grounded badge even if googleSearchGroundingEnabled = true
        composeRule.runOnIdle {
            uiState = uiState.copy(
                apiKeyStatus = ApiKeyStatus(isConfigured = true, maskedPreview = "••••9999"),
                aiPreferences = AiPreferences(
                    providerPreset = AiProviderPreset.OPENAI,
                    selectedModelId = "gpt-4o-mini",
                    googleSearchGroundingEnabled = true,
                    routingMode = AiRoutingMode.BYOK_ONLY,
                ),
                isOnline = true,
                isEndpointLocalOrPrivate = false,
            )
        }
        composeRule.waitForIdle()
        assertTrue(composeRule.onAllNodesWithText(groundedBadge).fetchSemanticsNodes().isEmpty())

        // Gemini preset shows Grounded badge when grounding is enabled and key is configured
        composeRule.runOnIdle {
            uiState = uiState.copy(
                aiPreferences = AiPreferences(
                    providerPreset = AiProviderPreset.GEMINI,
                    selectedModelId = "gemini-helium",
                    googleSearchGroundingEnabled = true,
                    routingMode = AiRoutingMode.BYOK_ONLY,
                ),
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(groundedBadge).assertIsDisplayed()
    }

    // =========================================================================
    // BackupRestoreSection & NanoDownloadCard
    // =========================================================================

    @Test
    fun backupRestoreSection_handlesBusyErrorAndSuccessStates() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val busyLabel = context.getString(R.string.settings_vault_busy)
        val backupTitle = context.getString(R.string.settings_vault_backup_sqlite_title)
        val restoreTitle = context.getString(R.string.settings_vault_restore_sqlite_title)
        val dismissLabel = context.getString(R.string.settings_vault_dismiss)

        var isBusy by mutableStateOf(true)
        var statusMessage by mutableStateOf<VaultStatusMessage?>(null)
        var dismissClicks = 0

        composeRule.setContent {
            KcalioTheme(dynamicColor = false) {
                BackupRestoreSection(
                    isVaultBusy = isBusy,
                    vaultStatusMessage = statusMessage,
                    onBackupSqlite = {},
                    onRestoreSqlite = {},
                    onExportJson = {},
                    onExportDiaryCsv = {},
                    onExportWeightCsv = {},
                    onDismissVaultMessage = {
                        dismissClicks += 1
                        statusMessage = null
                    },
                )
            }
        }

        composeRule.onNodeWithText(busyLabel).assertIsDisplayed()
        composeRule.onNodeWithText(backupTitle).assertIsNotEnabled()
        composeRule.onNodeWithText(restoreTitle).assertIsNotEnabled()

        // Error banner + dismiss
        composeRule.runOnIdle {
            isBusy = false
            statusMessage = VaultStatusMessage(message = "Restore failed: corrupt file", isError = true)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Restore failed: corrupt file").assertIsDisplayed()
        composeRule.onNodeWithText(backupTitle).assertIsEnabled()
        composeRule.onNodeWithContentDescription(dismissLabel).assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(1, dismissClicks)
        assertTrue(composeRule.onAllNodesWithText("Restore failed: corrupt file").fetchSemanticsNodes().isEmpty())

        // Success banner + dismiss
        composeRule.runOnIdle {
            statusMessage = VaultStatusMessage(message = "Backup saved successfully", isError = false)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Backup saved successfully").assertIsDisplayed()
        composeRule.onNodeWithContentDescription(dismissLabel).performClick()
        composeRule.waitForIdle()
        assertEquals(2, dismissClicks)
    }

    @Test
    fun nanoDownloadCard_rendersDownloadingUnavailableAndFailedStatesWithActions() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val retryLabel = context.getString(R.string.settings_nano_retry_cta)
        val refreshLabel = context.getString(R.string.settings_nano_refresh)

        var state by mutableStateOf<NanoAvailabilityState>(
            NanoAvailabilityState.Downloading(totalBytesDownloaded = 512L * 1024L),
        )
        var downloadStarts = 0
        var refreshCalls = 0

        composeRule.setContent {
            KcalioTheme(dynamicColor = false) {
                NanoDownloadCard(
                    availabilityState = state,
                    onStartDownload = { downloadStarts += 1 },
                    onRefreshStatus = { refreshCalls += 1 },
                )
            }
        }

        composeRule.onNodeWithText(context.getString(R.string.settings_nano_status_downloading)).assertIsDisplayed()
        composeRule.onNodeWithText("512 KB downloaded").assertIsDisplayed()

        composeRule.runOnIdle {
            state = NanoAvailabilityState.Unavailable(reason = "AICore not present")
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(context.getString(R.string.settings_nano_status_unavailable)).assertIsDisplayed()
        composeRule.onNodeWithText("AICore not present").assertIsDisplayed()

        composeRule.runOnIdle {
            state = NanoAvailabilityState.DownloadFailed(message = "Download timed out")
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(context.getString(R.string.settings_nano_status_failed)).assertIsDisplayed()
        composeRule.onNodeWithText("Download timed out").assertIsDisplayed()

        composeRule.onNodeWithText(retryLabel).assertIsDisplayed().performClick()
        composeRule.onNodeWithContentDescription(refreshLabel).assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(1, downloadStarts)
        assertEquals(1, refreshCalls)
    }

    private fun sampleDiaryUiState(
        isAiEnabled: Boolean = true,
        entries: List<FoodLogEntry> = emptyList(),
        snackbarEvent: DiarySnackbarEvent? = null,
    ): DiaryUiState {
        val date = LocalDate.of(2026, 12, 28)
        val sections = MealSlot.entries.map { slot ->
            val slotEntries = entries.filter { it.mealSlot == slot }
            MealSlotSection(
                mealSlot = slot,
                entries = slotEntries,
                totalKcal = slotEntries.sumOf { it.kcal },
                totalProteinG = slotEntries.sumOf { it.proteinG },
                totalCarbsG = slotEntries.sumOf { it.carbsG },
                totalFatG = slotEntries.sumOf { it.fatG },
            )
        }
        return DiaryUiState(
            selectedDateIso = date.toString(),
            selectedDate = date,
            todayIso = date.toString(),
            isToday = true,
            summary = DailyNutritionSummary(
                dateIso = date.toString(),
                totalKcal = entries.sumOf { it.kcal },
                totalProteinG = entries.sumOf { it.proteinG },
                totalCarbsG = entries.sumOf { it.carbsG },
                totalFatG = entries.sumOf { it.fatG },
                entryCount = entries.size,
            ),
            mealSlotSections = sections,
            snackbarEvent = snackbarEvent,
            isLoading = false,
            isAiEnabled = isAiEnabled,
        )
    }

    private data class SubmittedQuickAdd(
        val mealSlot: MealSlot,
        val foodName: String,
        val kcal: Double,
        val proteinG: Double,
        val carbsG: Double,
        val fatG: Double,
        val grams: Double,
        val notes: String,
        val portionQuantity: Double?,
        val portionUnit: String?,
    )
}
