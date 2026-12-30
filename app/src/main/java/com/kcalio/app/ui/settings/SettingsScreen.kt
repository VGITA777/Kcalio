package com.kcalio.app.ui.settings

import android.net.Uri
import android.os.Looper
import android.view.Window
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumFlexibleTopAppBar
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SecureTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.kcalio.app.R
import com.kcalio.app.data.local.security.ApiKeyStatus
import com.kcalio.app.domain.model.ActiveGoal
import com.kcalio.app.domain.model.AiPreferences
import com.kcalio.app.domain.model.AiRoutingMode
import com.kcalio.app.domain.model.AiUsageSummary
import com.kcalio.app.domain.model.AppColorPalette
import com.kcalio.app.domain.model.GeminiModelPreset
import com.kcalio.app.domain.model.GoalCalculationInput
import com.kcalio.app.domain.model.GoalDirection
import com.kcalio.app.domain.model.GoalMode
import com.kcalio.app.domain.model.NanoAvailabilityState
import com.kcalio.app.domain.model.ThemeMode
import com.kcalio.app.domain.model.ThemePreferences
import com.kcalio.app.domain.model.UserProfilePreferences
import com.kcalio.app.ui.components.formatLocalizedInteger
import com.kcalio.app.ui.components.rememberWindowBreakpoints
import com.kcalio.app.ui.settings.legal.LegalDocuments
import com.kcalio.app.ui.theme.DataNumeralHeadlineStyle
import com.kcalio.app.ui.theme.DataNumeralSmallStyle
import com.kcalio.app.ui.theme.KcalioTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.util.WeakHashMap
import kotlin.math.roundToInt

enum class SettingsCategory(
    @param:StringRes val titleRes: Int,
    @param:DrawableRes val iconRes: Int,
) {
    GOAL_FORMULA(
        titleRes = R.string.settings_category_goal_formula_title,
        iconRes = R.drawable.ic_menu_book,
    ),
    AI_ESTIMATOR(
        titleRes = R.string.settings_category_ai_title,
        iconRes = R.drawable.ic_auto_awesome,
    ),
    DATA_AND_BACKUP(
        titleRes = R.string.settings_category_data_title,
        iconRes = R.drawable.ic_archive,
    ),
}

private val AllSettingsCategories: Array<SettingsCategory> = SettingsCategory.entries.toTypedArray()
private val AllGeminiModelPresets: Array<GeminiModelPreset> = GeminiModelPreset.entries.toTypedArray()

private val UsageTileLeadingShape = RoundedCornerShape(
    topStart = 20.dp,
    bottomStart = 20.dp,
    topEnd = 6.dp,
    bottomEnd = 6.dp,
)
private val UsageTileMiddleShape = RoundedCornerShape(6.dp)
private val UsageTileTrailingShape = RoundedCornerShape(
    topStart = 6.dp,
    bottomStart = 6.dp,
    topEnd = 20.dp,
    bottomEnd = 20.dp,
)

private data class RoutingModeDescriptor(
    val mode: AiRoutingMode,
    @param:StringRes val titleRes: Int,
    @param:StringRes val summaryRes: Int,
)

private val RoutingModeDescriptors = arrayOf(
    RoutingModeDescriptor(
        mode = AiRoutingMode.AUTO,
        titleRes = R.string.settings_routing_auto_title,
        summaryRes = R.string.settings_routing_auto_summary,
    ),
    RoutingModeDescriptor(
        mode = AiRoutingMode.BYOK_ONLY,
        titleRes = R.string.settings_routing_byok_title,
        summaryRes = R.string.settings_routing_byok_summary,
    ),
    RoutingModeDescriptor(
        mode = AiRoutingMode.NANO_ONLY,
        titleRes = R.string.settings_routing_nano_title,
        summaryRes = R.string.settings_routing_nano_summary,
    ),
    RoutingModeDescriptor(
        mode = AiRoutingMode.DISABLED,
        titleRes = R.string.settings_routing_disabled_title,
        summaryRes = R.string.settings_routing_disabled_summary,
    ),
)

private data class SecureWindowEntry(
    var count: Int,
    val hadSecureFlag: Boolean,
)

private object SecureWindowFlagCoordinator {
    private val windowEntries = WeakHashMap<Window, SecureWindowEntry>()

    fun acquire(window: Window) {
        check(Looper.myLooper() == Looper.getMainLooper()) {
            "SecureWindowFlagCoordinator must be called on the main thread."
        }
        val existing = windowEntries[window]
        if (existing == null) {
            val hadSecureFlag = (window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE) != 0
            if (!hadSecureFlag) {
                window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
            windowEntries[window] = SecureWindowEntry(count = 1, hadSecureFlag = hadSecureFlag)
        } else {
            existing.count += 1
        }
    }

    fun release(window: Window) {
        check(Looper.myLooper() == Looper.getMainLooper()) {
            "SecureWindowFlagCoordinator must be called on the main thread."
        }
        val existing = windowEntries[window] ?: return
        existing.count -= 1
        if (existing.count <= 0) {
            windowEntries.remove(window)
            if (!existing.hadSecureFlag) {
                window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        }
    }
}

private fun clearApiKeyDraft(fieldState: TextFieldState) {
    fieldState.clearText()
    fieldState.undoState.clearHistory()
}

@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
)
@Composable
fun SettingsScreen(
    uiState: SettingsUiState,
    onNavigateBack: () -> Unit,
    onSaveApiKey: (String) -> Unit,
    onClearApiKey: () -> Unit,
    onTestConnection: (unsavedKeyInput: String) -> Unit,
    onConsumeClearKeyInputEvent: (Long) -> Unit,
    onSelectPresetModel: (GeminiModelPreset) -> Unit,
    onSelectCustomModelOption: () -> Unit,
    onCustomModelDraftChange: (String) -> Unit,
    onApplyCustomModel: () -> Unit,
    onToggleGoogleSearchGrounding: (Boolean) -> Unit,
    onSelectRoutingMode: (AiRoutingMode) -> Unit = {},
    onRefreshNanoStatus: () -> Unit = {},
    onStartNanoDownload: () -> Unit = {},
    onBackupSqlite: (Uri) -> Unit = {},
    onRestoreSqlite: (Uri) -> Unit = {},
    onExportJson: (Uri) -> Unit = {},
    onExportDiaryCsv: (Uri) -> Unit = {},
    onExportWeightCsv: (Uri) -> Unit = {},
    onDismissVaultMessage: () -> Unit = {},
    onSaveGoalPlan: (GoalCalculationInput) -> Unit = {},
    onDismissGoalFeedback: () -> Unit = {},
    onSelectThemeMode: (ThemeMode) -> Unit = {},
    onSelectColorPalette: (AppColorPalette) -> Unit = {},
    onOpenPrivacyPolicy: () -> Unit = {},
    onOpenTermsOfUse: () -> Unit = {},
    onOpenExternalUrl: ((String) -> Unit)? = null,
    initialCategory: SettingsCategory? = null,
) {
    val apiKeyFieldState = remember { TextFieldState() }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    var showGoalCalculatorSheet by rememberSaveable { mutableStateOf(false) }
    var pendingRestoreUriString by rememberSaveable { mutableStateOf<String?>(null) }
    var activeCategory by rememberSaveable(initialCategory) { mutableStateOf(initialCategory) }

    // Pre-parse legal Markdown documents off the main thread while the user is in Settings so
    // first navigation to Privacy Policy or Terms of Use incurs zero main-thread parsing cost.
    LaunchedEffect(Unit) {
        withContext(Dispatchers.Default) {
            LegalDocuments.warmUp()
        }
    }

    // Hoist LocalUriHandler once at screen root instead of reading it inside LazyColumn items.
    val uriHandler = LocalUriHandler.current
    val snackbarHostState = remember { SnackbarHostState() }
    val snackbarScope = rememberCoroutineScope()
    val noBrowserMessage = stringResource(R.string.settings_external_link_no_browser)
    val opensInBrowserLabel = stringResource(R.string.settings_external_link_opens_browser)
    val currentOnOpenExternalUrl by rememberUpdatedState(onOpenExternalUrl)
    val currentNoBrowserMessage by rememberUpdatedState(noBrowserMessage)

    val openExternalUrl = remember(uriHandler, snackbarHostState, snackbarScope) {
        { url: String ->
            val customHandler = currentOnOpenExternalUrl
            if (customHandler != null) {
                customHandler(url)
            } else if (!GoogleAiStudioLinks.openExternalUriSafely(uriHandler, url)) {
                snackbarScope.launch {
                    snackbarHostState.showSnackbar(currentNoBrowserMessage)
                }
            }
        }
    }
    val onOpenApiKeysStudio = remember(openExternalUrl) {
        { openExternalUrl(GoogleAiStudioLinks.API_KEYS_URL) }
    }
    val onOpenModelIdsDocs = remember(openExternalUrl) {
        { openExternalUrl(GoogleAiStudioLinks.MODEL_IDS_URL) }
    }
    val onOpenGithubRepo = remember(openExternalUrl) {
        { openExternalUrl(KcalioProjectLinks.GITHUB_REPO_URL) }
    }

    // Hoist all 5 ActivityResultLaunchers once at screen root so switching subscreens
    // never unregisters/re-registers ActivityResultRegistry contracts.
    val vaultLaunchers = rememberSettingsVaultLaunchers(
        onBackupSqlite = onBackupSqlite,
        onRestoreUriPicked = { uri -> pendingRestoreUriString = uri.toString() },
        onExportJson = onExportJson,
        onExportDiaryCsv = onExportDiaryCsv,
        onExportWeightCsv = onExportWeightCsv,
    )

    val clearKeyEventId = uiState.clearKeyInputEventId
    if (clearKeyEventId != null) {
        SideEffect(clearKeyEventId) {
            clearApiKeyDraft(apiKeyFieldState)
            onConsumeClearKeyInputEvent(clearKeyEventId)
        }
    }

    val formulaSnapshot = remember(
        uiState.activeGoal,
        uiState.profilePreferences,
        uiState.latestWeightKg,
    ) {
        buildGoalFormulaSnapshotFromActiveGoal(
            activeGoal = uiState.activeGoal,
            profilePreferences = uiState.profilePreferences,
            latestWeightKg = uiState.latestWeightKg,
        )
    }

    val breakpoints = rememberWindowBreakpoints()
    val isExpandedTwoPane = breakpoints.isExpandedTwoPane
    val horizontalMargin = breakpoints.horizontalMargin
    val selectedExpandedCategory = activeCategory ?: SettingsCategory.GOAL_FORMULA
    val isAiEstimatorActive =
        (if (isExpandedTwoPane) selectedExpandedCategory else activeCategory) ==
            SettingsCategory.AI_ESTIMATOR

    LaunchedEffect(isAiEstimatorActive) {
        if (!isAiEstimatorActive) {
            clearApiKeyDraft(apiKeyFieldState)
        }
    }

    DisposableEffect(apiKeyFieldState) {
        onDispose {
            clearApiKeyDraft(apiKeyFieldState)
        }
    }

    val emphasizeGoalPrimary = uiState.activeGoal == null
    val detailCanLeadPrimary = !isExpandedTwoPane || !emphasizeGoalPrimary
    val emphasizeNanoPrimary = detailCanLeadPrimary &&
        uiState.aiPreferences.routingMode == AiRoutingMode.NANO_ONLY &&
        uiState.nanoAvailabilityState is NanoAvailabilityState.Downloadable
    val emphasizeSaveKeyPrimary = detailCanLeadPrimary && !emphasizeNanoPrimary &&
        (uiState.aiPreferences.routingMode == AiRoutingMode.AUTO ||
            uiState.aiPreferences.routingMode == AiRoutingMode.BYOK_ONLY) &&
        !uiState.apiKeyStatus.isConfigured

    BackHandler(enabled = !isExpandedTwoPane && activeCategory != null) {
        if (activeCategory == SettingsCategory.AI_ESTIMATOR) {
            clearApiKeyDraft(apiKeyFieldState)
        }
        scrollBehavior.state.heightOffset = 0f
        activeCategory = null
    }

    val compactSubscreen = if (!isExpandedTwoPane) activeCategory else null
    val goalFormulaSummary = if (uiState.isLoaded) {
        goalFormulaCategorySummary(formulaSnapshot)
    } else {
        ""
    }
    val aiEstimatorSummary = if (uiState.isLoaded) {
        settingsReadinessSubtitle(uiState)
    } else {
        ""
    }
    val dataBackupSummary = if (uiState.isLoaded) {
        dataBackupCategorySummary(
            isVaultBusy = uiState.isVaultBusy,
            vaultStatusMessage = uiState.vaultStatusMessage,
        )
    } else {
        ""
    }
    val topBarTitle = if (compactSubscreen != null) {
        stringResource(compactSubscreen.titleRes)
    } else {
        stringResource(R.string.settings_title)
    }
    val topBarSubtitle = when (compactSubscreen) {
        SettingsCategory.GOAL_FORMULA -> goalFormulaSummary
        SettingsCategory.AI_ESTIMATOR -> aiEstimatorSummary
        SettingsCategory.DATA_AND_BACKUP -> dataBackupSummary
        null -> ""
    }
    val onTopBarBack: () -> Unit = if (compactSubscreen != null) {
        {
            if (activeCategory == SettingsCategory.AI_ESTIMATOR) {
                clearApiKeyDraft(apiKeyFieldState)
            }
            scrollBehavior.state.heightOffset = 0f
            activeCategory = null
        }
    } else {
        {
            clearApiKeyDraft(apiKeyFieldState)
            onNavigateBack()
        }
    }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.surface,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            MediumFlexibleTopAppBar(
                title = {
                    Text(
                        text = topBarTitle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                subtitle = if (topBarSubtitle.isNotEmpty()) {
                    {
                        Text(
                            text = topBarSubtitle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                } else {
                    null
                },
                navigationIcon = {
                    IconButton(
                        onClick = onTopBarBack,
                        shapes = IconButtonDefaults.shapes(),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_arrow_back),
                            contentDescription = stringResource(R.string.navigate_back),
                        )
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { innerPadding ->
        if (uiState.isLoaded) {
            val contentModifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .imePadding()

            if (isExpandedTwoPane) {
                val leftPaneScrollState = rememberScrollState()
                Row(
                    modifier = contentModifier.padding(
                        horizontal = horizontalMargin,
                        vertical = 12.dp,
                    ),
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                ) {
                    Column(
                        modifier = Modifier
                            .width(380.dp)
                            .fillMaxHeight()
                            .verticalScroll(leftPaneScrollState),
                        verticalArrangement = Arrangement.spacedBy(20.dp),
                    ) {
                        DailyGoalSection(
                            activeGoal = uiState.activeGoal,
                            goalFeedbackMessage = uiState.goalFeedbackMessage,
                            goalFeedbackIsError = uiState.goalFeedbackIsError,
                            emphasizePrimaryCta = emphasizeGoalPrimary,
                            onOpenGoalCalculator = { showGoalCalculatorSheet = true },
                            onDismissFeedback = onDismissGoalFeedback,
                        )

                        ThemeSettingsSection(
                            themePreferences = uiState.themePreferences,
                            onSelectThemeMode = onSelectThemeMode,
                            onSelectColorPalette = onSelectColorPalette,
                        )

                        SettingsCategoryList(
                            goalFormulaSummary = goalFormulaSummary,
                            aiEstimatorSummary = aiEstimatorSummary,
                            dataBackupSummary = dataBackupSummary,
                            selectedCategory = selectedExpandedCategory,
                            showSelectionHighlight = true,
                            onSelectCategory = { selected ->
                                if (selected != SettingsCategory.AI_ESTIMATOR) {
                                    clearApiKeyDraft(apiKeyFieldState)
                                }
                                activeCategory = selected
                            },
                        )

                        AboutSection(
                            opensInBrowserLabel = opensInBrowserLabel,
                            onOpenGithubRepo = onOpenGithubRepo,
                            onOpenPrivacyPolicy = onOpenPrivacyPolicy,
                            onOpenTermsOfUse = onOpenTermsOfUse,
                        )

                        Spacer(modifier = Modifier.height(16.dp))
                    }

                    Surface(
                        shape = MaterialTheme.shapes.extraLarge,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    ) {
                        val effectsSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
                        AnimatedContent(
                            targetState = selectedExpandedCategory,
                            transitionSpec = { fadeIn(effectsSpec) togetherWith fadeOut(effectsSpec) },
                            label = "settings_expanded_detail",
                        ) { category ->
                            val detailScrollState = rememberScrollState()
                            val detailSubtitle = when (category) {
                                SettingsCategory.GOAL_FORMULA -> goalFormulaSummary
                                SettingsCategory.AI_ESTIMATOR -> aiEstimatorSummary
                                SettingsCategory.DATA_AND_BACKUP -> dataBackupSummary
                            }
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(detailScrollState)
                                    .padding(24.dp),
                                horizontalAlignment = Alignment.Start,
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .widthIn(max = 520.dp),
                                    verticalArrangement = Arrangement.spacedBy(20.dp),
                                ) {
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(
                                            text = stringResource(category.titleRes),
                                            style = MaterialTheme.typography.headlineSmall,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.semantics { heading() },
                                        )
                                        Text(
                                            text = detailSubtitle,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }

                                    SettingsCategoryDetailContent(
                                        category = category,
                                        uiState = uiState,
                                        formulaSnapshot = formulaSnapshot,
                                        apiKeyFieldState = apiKeyFieldState,
                                        isAiEstimatorActive = isAiEstimatorActive,
                                        emphasizeNanoPrimary = emphasizeNanoPrimary,
                                        emphasizeSaveKeyPrimary = emphasizeSaveKeyPrimary,
                                        vaultLaunchers = vaultLaunchers,
                                        opensInBrowserLabel = opensInBrowserLabel,
                                        onSelectRoutingMode = onSelectRoutingMode,
                                        onStartNanoDownload = onStartNanoDownload,
                                        onRefreshNanoStatus = onRefreshNanoStatus,
                                        onSaveApiKey = { onSaveApiKey(apiKeyFieldState.text.toString()) },
                                        onClearApiKey = {
                                            clearApiKeyDraft(apiKeyFieldState)
                                            onClearApiKey()
                                        },
                                        onTestConnection = { onTestConnection(apiKeyFieldState.text.toString()) },
                                        onOpenApiKeysStudio = onOpenApiKeysStudio,
                                        onSelectPresetModel = onSelectPresetModel,
                                        onSelectCustomModelOption = onSelectCustomModelOption,
                                        onCustomModelDraftChange = onCustomModelDraftChange,
                                        onApplyCustomModel = onApplyCustomModel,
                                        onToggleGoogleSearchGrounding = onToggleGoogleSearchGrounding,
                                        onOpenModelIdsDocs = onOpenModelIdsDocs,
                                        onBackupSqlite = onBackupSqlite,
                                        onRestoreSqlite = onRestoreSqlite,
                                        onExportJson = onExportJson,
                                        onExportDiaryCsv = onExportDiaryCsv,
                                        onExportWeightCsv = onExportWeightCsv,
                                        onDismissVaultMessage = onDismissVaultMessage,
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                // Hoist hub scroll state above AnimatedContent so returning from a subscreen
                // preserves the user's exact scroll offset without recreating ScrollState.
                val hubScrollState = rememberScrollState()
                val spatialSpec = MaterialTheme.motionScheme.defaultSpatialSpec<androidx.compose.ui.unit.IntOffset>()
                val effectsSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
                AnimatedContent(
                    targetState = activeCategory,
                    modifier = contentModifier,
                    transitionSpec = {
                        val enteringSubscreen = targetState != null && initialState == null
                        if (enteringSubscreen) {
                            (slideInHorizontally(spatialSpec) { it / 5 } + fadeIn(effectsSpec)) togetherWith
                                (slideOutHorizontally(spatialSpec) { -it / 8 } + fadeOut(effectsSpec))
                        } else {
                            (slideInHorizontally(spatialSpec) { -it / 5 } + fadeIn(effectsSpec)) togetherWith
                                (slideOutHorizontally(spatialSpec) { it / 8 } + fadeOut(effectsSpec))
                        }
                    },
                    label = "settings_compact_navigation",
                ) { category ->
                    val sectionModifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 420.dp)

                    if (category == null) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(hubScrollState)
                                .padding(
                                    horizontal = horizontalMargin,
                                    vertical = 12.dp,
                                ),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(24.dp),
                        ) {
                            DailyGoalSection(
                                activeGoal = uiState.activeGoal,
                                goalFeedbackMessage = uiState.goalFeedbackMessage,
                                goalFeedbackIsError = uiState.goalFeedbackIsError,
                                emphasizePrimaryCta = emphasizeGoalPrimary,
                                onOpenGoalCalculator = { showGoalCalculatorSheet = true },
                                onDismissFeedback = onDismissGoalFeedback,
                                modifier = sectionModifier,
                            )

                            ThemeSettingsSection(
                                themePreferences = uiState.themePreferences,
                                onSelectThemeMode = onSelectThemeMode,
                                onSelectColorPalette = onSelectColorPalette,
                                modifier = sectionModifier,
                            )

                            SettingsCategoryList(
                                goalFormulaSummary = goalFormulaSummary,
                                aiEstimatorSummary = aiEstimatorSummary,
                                dataBackupSummary = dataBackupSummary,
                                selectedCategory = null,
                                showSelectionHighlight = false,
                                onSelectCategory = { selected ->
                                    if (selected != SettingsCategory.AI_ESTIMATOR) {
                                        clearApiKeyDraft(apiKeyFieldState)
                                    }
                                    scrollBehavior.state.heightOffset = 0f
                                    activeCategory = selected
                                },
                                modifier = sectionModifier,
                            )

                            AboutSection(
                                opensInBrowserLabel = opensInBrowserLabel,
                                onOpenGithubRepo = onOpenGithubRepo,
                                onOpenPrivacyPolicy = onOpenPrivacyPolicy,
                                onOpenTermsOfUse = onOpenTermsOfUse,
                                modifier = sectionModifier,
                            )

                            Spacer(modifier = Modifier.height(16.dp))
                        }
                    } else {
                        val subscreenScrollState = rememberScrollState()
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(subscreenScrollState)
                                .padding(horizontal = horizontalMargin, vertical = 12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            SettingsCategoryDetailContent(
                                category = category,
                                uiState = uiState,
                                formulaSnapshot = formulaSnapshot,
                                apiKeyFieldState = apiKeyFieldState,
                                isAiEstimatorActive = isAiEstimatorActive,
                                emphasizeNanoPrimary = emphasizeNanoPrimary,
                                emphasizeSaveKeyPrimary = emphasizeSaveKeyPrimary,
                                vaultLaunchers = vaultLaunchers,
                                opensInBrowserLabel = opensInBrowserLabel,
                                onSelectRoutingMode = onSelectRoutingMode,
                                onStartNanoDownload = onStartNanoDownload,
                                onRefreshNanoStatus = onRefreshNanoStatus,
                                onSaveApiKey = { onSaveApiKey(apiKeyFieldState.text.toString()) },
                                onClearApiKey = {
                                    clearApiKeyDraft(apiKeyFieldState)
                                    onClearApiKey()
                                },
                                onTestConnection = { onTestConnection(apiKeyFieldState.text.toString()) },
                                onOpenApiKeysStudio = onOpenApiKeysStudio,
                                onSelectPresetModel = onSelectPresetModel,
                                onSelectCustomModelOption = onSelectCustomModelOption,
                                onCustomModelDraftChange = onCustomModelDraftChange,
                                onApplyCustomModel = onApplyCustomModel,
                                onToggleGoogleSearchGrounding = onToggleGoogleSearchGrounding,
                                onOpenModelIdsDocs = onOpenModelIdsDocs,
                                onBackupSqlite = onBackupSqlite,
                                onRestoreSqlite = onRestoreSqlite,
                                onExportJson = onExportJson,
                                onExportDiaryCsv = onExportDiaryCsv,
                                onExportWeightCsv = onExportWeightCsv,
                                onDismissVaultMessage = onDismissVaultMessage,
                                modifier = sectionModifier,
                            )
                            Spacer(modifier = Modifier.height(24.dp))
                        }
                    }
                }
            }
        }
    }

    if (pendingRestoreUriString != null) {
        RestoreDatabaseConfirmDialog(
            onConfirm = {
                val uri = pendingRestoreUriString?.toUri()
                pendingRestoreUriString = null
                if (uri != null) onRestoreSqlite(uri)
            },
            onDismiss = { pendingRestoreUriString = null },
        )
    }

    if (showGoalCalculatorSheet) {
        GoalCalculatorSheet(
            activeGoal = uiState.activeGoal,
            profilePreferences = uiState.profilePreferences,
            latestWeightKg = uiState.latestWeightKg,
            todayDate = uiState.todayDate,
            onDismiss = { showGoalCalculatorSheet = false },
            onSave = { input ->
                onSaveGoalPlan(input)
                showGoalCalculatorSheet = false
            },
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SettingsCategoryList(
    goalFormulaSummary: String,
    aiEstimatorSummary: String,
    dataBackupSummary: String,
    selectedCategory: SettingsCategory?,
    showSelectionHighlight: Boolean,
    onSelectCategory: (SettingsCategory) -> Unit,
    modifier: Modifier = Modifier,
) {
    val count = AllSettingsCategories.size
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(R.string.settings_hub_preferences_heading),
            style = MaterialTheme.typography.titleMediumEmphasized,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.semantics { heading() },
        )

        Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
            for (index in AllSettingsCategories.indices) {
                val category = AllSettingsCategories[index]
                val isSelected = showSelectionHighlight && selectedCategory == category
                val summary = when (category) {
                    SettingsCategory.GOAL_FORMULA -> goalFormulaSummary
                    SettingsCategory.AI_ESTIMATOR -> aiEstimatorSummary
                    SettingsCategory.DATA_AND_BACKUP -> dataBackupSummary
                }
                val badgeBg = if (isSelected) {
                    MaterialTheme.colorScheme.surfaceContainerLowest
                } else {
                    MaterialTheme.colorScheme.secondaryContainer
                }
                val badgeFg = if (isSelected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSecondaryContainer
                }

                SettingsSegmentedRow(
                    title = stringResource(category.titleRes),
                    supportingText = summary,
                    selected = if (showSelectionHighlight) isSelected else null,
                    onClick = { onSelectCategory(category) },
                    index = index,
                    count = count,
                    leadingContent = {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .background(badgeBg, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                painter = painterResource(category.iconRes),
                                contentDescription = null,
                                tint = badgeFg,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SettingsCategoryDetailContent(
    category: SettingsCategory,
    uiState: SettingsUiState,
    formulaSnapshot: GoalFormulaSnapshot,
    apiKeyFieldState: TextFieldState,
    isAiEstimatorActive: Boolean = true,
    emphasizeNanoPrimary: Boolean,
    emphasizeSaveKeyPrimary: Boolean,
    vaultLaunchers: SettingsVaultLaunchers,
    opensInBrowserLabel: String,
    onSelectRoutingMode: (AiRoutingMode) -> Unit,
    onStartNanoDownload: () -> Unit,
    onRefreshNanoStatus: () -> Unit,
    onSaveApiKey: () -> Unit,
    onClearApiKey: () -> Unit,
    onTestConnection: () -> Unit,
    onOpenApiKeysStudio: () -> Unit,
    onSelectPresetModel: (GeminiModelPreset) -> Unit,
    onSelectCustomModelOption: () -> Unit,
    onCustomModelDraftChange: (String) -> Unit,
    onApplyCustomModel: () -> Unit,
    onToggleGoogleSearchGrounding: (Boolean) -> Unit,
    onOpenModelIdsDocs: () -> Unit,
    onBackupSqlite: (Uri) -> Unit,
    onRestoreSqlite: (Uri) -> Unit,
    onExportJson: (Uri) -> Unit,
    onExportDiaryCsv: (Uri) -> Unit,
    onExportWeightCsv: (Uri) -> Unit,
    onDismissVaultMessage: () -> Unit,
    modifier: Modifier = Modifier,
) {
    when (category) {
        SettingsCategory.GOAL_FORMULA -> {
            GoalFormulaSection(
                snapshot = formulaSnapshot,
                showHeader = false,
                modifier = modifier,
            )
        }

        SettingsCategory.AI_ESTIMATOR -> {
            val routingMode = uiState.aiPreferences.routingMode
            val showNano = routingMode == AiRoutingMode.AUTO || routingMode == AiRoutingMode.NANO_ONLY
            val showCloud = routingMode == AiRoutingMode.AUTO || routingMode == AiRoutingMode.BYOK_ONLY
            val isDisabled = routingMode == AiRoutingMode.DISABLED

            LaunchedEffect(showCloud) {
                if (!showCloud) {
                    clearApiKeyDraft(apiKeyFieldState)
                }
            }

            Column(
                modifier = modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                AiRoutingModeSection(
                    selectedMode = routingMode,
                    onSelectMode = onSelectRoutingMode,
                )

                AnimatedVisibility(
                    visible = isDisabled,
                    enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) +
                        expandVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                    exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
                        shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                ) {
                    Text(
                        text = stringResource(R.string.settings_ai_disabled_detail_note),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(MaterialTheme.shapes.extraLarge)
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            .padding(16.dp),
                    )
                }

                AnimatedVisibility(
                    visible = showNano,
                    enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) +
                        expandVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                    exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
                        shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                ) {
                    NanoDownloadCard(
                        availabilityState = uiState.nanoAvailabilityState,
                        emphasizePrimaryAction = emphasizeNanoPrimary,
                        onStartDownload = onStartNanoDownload,
                        onRefreshStatus = onRefreshNanoStatus,
                    )
                }

                AnimatedVisibility(
                    visible = showCloud,
                    enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) +
                        expandVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                    exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
                        shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(24.dp)) {
                        ApiKeySettingsSection(
                            apiKeyStatus = uiState.apiKeyStatus,
                            apiKeyFieldState = apiKeyFieldState,
                            keyFeedbackMessage = uiState.keyFeedbackMessage,
                            keyFeedbackIsError = uiState.keyFeedbackIsError,
                            testConnectionState = uiState.testConnectionState,
                            emphasizePrimarySave = emphasizeSaveKeyPrimary,
                            onSaveApiKey = onSaveApiKey,
                            onClearApiKey = onClearApiKey,
                            onTestConnection = onTestConnection,
                            onOpenApiKeysStudio = onOpenApiKeysStudio,
                            opensInBrowserLabel = opensInBrowserLabel,
                            isCategoryActive = isAiEstimatorActive,
                        )

                        ModelAndGroundingSection(
                            aiPreferences = uiState.aiPreferences,
                            isCustomSelected = uiState.isCustomModelOptionSelected,
                            customModelDraft = uiState.customModelDraft,
                            customModelError = uiState.customModelError,
                            onSelectPreset = onSelectPresetModel,
                            onSelectCustomOption = onSelectCustomModelOption,
                            onCustomModelDraftChange = onCustomModelDraftChange,
                            onApplyCustomModel = onApplyCustomModel,
                            onToggleGoogleSearchGrounding = onToggleGoogleSearchGrounding,
                            onOpenModelIdsDocs = onOpenModelIdsDocs,
                            opensInBrowserLabel = opensInBrowserLabel,
                        )
                    }
                }

                UsageStatsSection(
                    cloudByokUsage = uiState.cloudByokUsage,
                    onDeviceNanoUsage = uiState.onDeviceNanoUsage,
                )
            }
        }

        SettingsCategory.DATA_AND_BACKUP -> {
            BackupRestoreSection(
                isVaultBusy = uiState.isVaultBusy,
                vaultStatusMessage = uiState.vaultStatusMessage,
                onBackupSqlite = onBackupSqlite,
                onRestoreSqlite = onRestoreSqlite,
                onExportJson = onExportJson,
                onExportDiaryCsv = onExportDiaryCsv,
                onExportWeightCsv = onExportWeightCsv,
                onDismissVaultMessage = onDismissVaultMessage,
                hoistedLaunchers = vaultLaunchers,
                showHeader = false,
                modifier = modifier,
            )
        }
    }
}

@Composable
private fun goalFormulaCategorySummary(
    formulaSnapshot: GoalFormulaSnapshot,
): String {
    val liveTf = formulaSnapshot.liveTimeframe
    val liveManual = formulaSnapshot.liveManual
    return when {
        liveTf != null -> {
            "Mifflin-St Jeor · BMR ${formatLocalizedInteger(liveTf.bmr.roundToInt())} · " +
                "TDEE ${formatLocalizedInteger(liveTf.tdee.roundToInt())}"
        }

        liveManual != null -> when (formulaSnapshot.manualMacroMode) {
            ManualMacroMode.BALANCED -> "Manual target · Balanced 30/40/30"
            ManualMacroMode.HIGH_PROTEIN -> "Manual target · High protein 35/35/30"
            ManualMacroMode.CUSTOM ->
                "Manual target · Custom (${liveManual.proteinTargetG}P · ${liveManual.carbsTargetG}C · ${liveManual.fatTargetG}F)"
        }

        else -> stringResource(R.string.settings_category_goal_formula_default_summary)
    }
}

@Composable
private fun dataBackupCategorySummary(
    isVaultBusy: Boolean,
    vaultStatusMessage: VaultStatusMessage?,
): String = when {
    isVaultBusy -> stringResource(R.string.settings_vault_busy)
    vaultStatusMessage != null -> vaultStatusMessage.message
    else -> stringResource(R.string.settings_category_data_summary)
}

@Composable
private fun settingsReadinessSubtitle(uiState: SettingsUiState): String {
    val modeLabel = when (uiState.aiPreferences.routingMode) {
        AiRoutingMode.AUTO -> stringResource(R.string.settings_routing_auto_title)
        AiRoutingMode.BYOK_ONLY -> stringResource(R.string.settings_routing_byok_title)
        AiRoutingMode.NANO_ONLY -> stringResource(R.string.settings_routing_nano_title)
        AiRoutingMode.DISABLED -> return stringResource(R.string.ai_estimator_disabled_title)
    }
    val detail = when (uiState.aiPreferences.routingMode) {
        AiRoutingMode.NANO_ONLY -> when (uiState.nanoAvailabilityState) {
            NanoAvailabilityState.Available -> stringResource(R.string.settings_nano_status_available)
            NanoAvailabilityState.Downloadable -> stringResource(R.string.settings_nano_status_downloadable)
            is NanoAvailabilityState.Downloading -> stringResource(R.string.settings_nano_status_downloading)
            NanoAvailabilityState.Checking -> stringResource(R.string.settings_nano_status_checking)
            is NanoAvailabilityState.Unavailable -> stringResource(R.string.settings_nano_status_unavailable)
            is NanoAvailabilityState.DownloadFailed -> stringResource(R.string.settings_nano_status_failed)
        }

        AiRoutingMode.AUTO,
        AiRoutingMode.BYOK_ONLY -> if (uiState.apiKeyStatus.isConfigured) {
            uiState.aiPreferences.activeModelId
        } else {
            stringResource(R.string.settings_api_key_not_configured)
        }

        AiRoutingMode.DISABLED -> ""
    }
    return "$modeLabel · $detail"
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AiRoutingModeSection(
    selectedMode: AiRoutingMode,
    onSelectMode: (AiRoutingMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(R.string.settings_routing_heading),
            style = MaterialTheme.typography.titleMediumEmphasized,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.semantics { heading() },
        )

        Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
            val count = RoutingModeDescriptors.size
            for (index in RoutingModeDescriptors.indices) {
                val descriptor = RoutingModeDescriptors[index]
                val isSelected = selectedMode == descriptor.mode
                SettingsSegmentedRow(
                    title = stringResource(descriptor.titleRes),
                    supportingText = stringResource(descriptor.summaryRes),
                    selected = isSelected,
                    onClick = { onSelectMode(descriptor.mode) },
                    index = index,
                    count = count,
                    leadingContent = {
                        RadioButton(
                            selected = isSelected,
                            onClick = null,
                        )
                    },
                    modifier = Modifier.semantics {
                        role = Role.RadioButton
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ApiKeySettingsSection(
    apiKeyStatus: ApiKeyStatus,
    apiKeyFieldState: TextFieldState,
    keyFeedbackMessage: String?,
    keyFeedbackIsError: Boolean,
    testConnectionState: TestConnectionUiState,
    emphasizePrimarySave: Boolean,
    onSaveApiKey: () -> Unit,
    onClearApiKey: () -> Unit,
    onTestConnection: () -> Unit,
    onOpenApiKeysStudio: () -> Unit,
    opensInBrowserLabel: String,
    modifier: Modifier = Modifier,
    isCategoryActive: Boolean = true,
) {
    var revealKey by remember { mutableStateOf(false) }
    val activity = LocalActivity.current

    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) {
        revealKey = false
    }

    LaunchedEffect(isCategoryActive) {
        if (!isCategoryActive) {
            revealKey = false
        }
    }

    DisposableEffect(apiKeyFieldState) {
        onDispose {
            revealKey = false
            clearApiKeyDraft(apiKeyFieldState)
        }
    }

    DisposableEffect(activity) {
        val window = activity?.window
        if (window != null) {
            SecureWindowFlagCoordinator.acquire(window)
        }
        onDispose {
            if (window != null) {
                SecureWindowFlagCoordinator.release(window)
            }
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = stringResource(R.string.settings_api_key_heading),
                style = MaterialTheme.typography.titleMediumEmphasized,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp)
                    .semantics { heading() },
            )
            ApiKeyStatusPill(status = apiKeyStatus)
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.extraLarge)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .animateContentSize(animationSpec = MaterialTheme.motionScheme.fastSpatialSpec())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SecureTextField(
                state = apiKeyFieldState,
                label = { Text(stringResource(R.string.settings_api_key_label)) },
                placeholder = { Text(stringResource(R.string.settings_api_key_placeholder)) },
                textObfuscationMode = if (revealKey) {
                    TextObfuscationMode.Visible
                } else {
                    TextObfuscationMode.Hidden
                },
                shape = TextFieldDefaults.roundedShape,
                colors = TextFieldDefaults.tonalColors().copy(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                ),
                keyboardOptions = KeyboardOptions(
                    autoCorrectEnabled = false,
                    keyboardType = if (revealKey) {
                        KeyboardType.PasswordVisible
                    } else {
                        KeyboardType.Password
                    },
                    imeAction = ImeAction.Done,
                ),
                leadingIcon = {
                    Icon(
                        painter = painterResource(R.drawable.ic_key),
                        contentDescription = null,
                    )
                },
                trailingIcon = {
                    IconToggleButton(
                        checked = revealKey,
                        onCheckedChange = { revealKey = it },
                        shapes = IconButtonDefaults.toggleableShapes(),
                    ) {
                        Icon(
                            painter = painterResource(
                                if (revealKey) R.drawable.ic_visibility_off else R.drawable.ic_visibility,
                            ),
                            contentDescription = if (revealKey) "Hide API key" else "Show API key",
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )

            val buttonHeight = ButtonDefaults.MinHeight
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (emphasizePrimarySave) {
                    Button(
                        onClick = onSaveApiKey,
                        shapes = ButtonDefaults.shapesFor(buttonHeight),
                        contentPadding = ButtonDefaults.contentPaddingFor(buttonHeight),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.settings_api_key_save),
                            style = ButtonDefaults.textStyleFor(buttonHeight),
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                } else {
                    FilledTonalButton(
                        onClick = onSaveApiKey,
                        shapes = ButtonDefaults.shapesFor(buttonHeight),
                        contentPadding = ButtonDefaults.contentPaddingFor(buttonHeight),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.settings_api_key_save),
                            style = ButtonDefaults.textStyleFor(buttonHeight),
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }

                FilledTonalButton(
                    onClick = onTestConnection,
                    enabled = testConnectionState !is TestConnectionUiState.Testing,
                    shapes = ButtonDefaults.shapesFor(buttonHeight),
                    contentPadding = ButtonDefaults.contentPaddingFor(buttonHeight),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp),
                ) {
                    if (testConnectionState is TestConnectionUiState.Testing) {
                        LoadingIndicator(modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.settings_api_key_testing),
                            style = ButtonDefaults.textStyleFor(buttonHeight),
                            maxLines = 1,
                            softWrap = false,
                        )
                    } else {
                        Text(
                            text = stringResource(R.string.settings_api_key_test),
                            style = ButtonDefaults.textStyleFor(buttonHeight),
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }

            if (apiKeyStatus.isConfigured) {
                OutlinedButton(
                    onClick = {
                        clearApiKeyDraft(apiKeyFieldState)
                        onClearApiKey()
                    },
                    shapes = ButtonDefaults.shapesFor(buttonHeight),
                    contentPadding = ButtonDefaults.contentPaddingFor(buttonHeight),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_delete),
                        contentDescription = null,
                        modifier = Modifier.size(ButtonDefaults.iconSizeFor(buttonHeight)),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.settings_api_key_clear),
                        style = ButtonDefaults.textStyleFor(buttonHeight),
                    )
                }
            }

            if (keyFeedbackMessage != null) {
                val container = if (keyFeedbackIsError) {
                    MaterialTheme.colorScheme.errorContainer
                } else {
                    MaterialTheme.colorScheme.secondaryContainer
                }
                val content = if (keyFeedbackIsError) {
                    MaterialTheme.colorScheme.onErrorContainer
                } else {
                    MaterialTheme.colorScheme.onSecondaryContainer
                }
                Text(
                    text = keyFeedbackMessage,
                    style = MaterialTheme.typography.bodyMedium,
                    color = content,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.medium)
                        .background(container)
                        .padding(12.dp),
                )
            }

            when (testConnectionState) {
                is TestConnectionUiState.Success -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(MaterialTheme.shapes.medium)
                            .background(MaterialTheme.colorScheme.secondaryContainer)
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_check),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = "Connected to ${testConnectionState.modelId}.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }

                is TestConnectionUiState.Error -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(MaterialTheme.shapes.medium)
                            .background(MaterialTheme.colorScheme.errorContainer)
                            .padding(12.dp),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_warning),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = testConnectionState.message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                }

                TestConnectionUiState.Idle,
                TestConnectionUiState.Testing -> Unit
            }
        }

        SettingsExternalLinkRow(
            title = stringResource(R.string.settings_api_key_studio_link_title),
            urlLabel = GoogleAiStudioLinks.API_KEYS_DISPLAY_HOST,
            leadingIconRes = R.drawable.ic_key,
            opensInBrowserLabel = opensInBrowserLabel,
            onClick = onOpenApiKeysStudio,
        )
    }
}

@Composable
private fun ApiKeyStatusPill(
    status: ApiKeyStatus,
    modifier: Modifier = Modifier,
) {
    val container = if (status.isConfigured) {
        MaterialTheme.colorScheme.secondaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerHighest
    }
    val content = if (status.isConfigured) {
        MaterialTheme.colorScheme.onSecondaryContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    val label = if (status.isConfigured) {
        val preview = status.maskedPreview
        if (preview != null) "Configured ($preview)" else "Configured"
    } else {
        stringResource(R.string.settings_api_key_not_configured)
    }

    Row(
        modifier = modifier
            .background(container, CircleShape)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (status.isConfigured) {
            Icon(
                painter = painterResource(R.drawable.ic_check),
                contentDescription = null,
                tint = content,
                modifier = Modifier.size(14.dp),
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = content,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ModelAndGroundingSection(
    aiPreferences: AiPreferences,
    isCustomSelected: Boolean,
    customModelDraft: String,
    customModelError: String?,
    onSelectPreset: (GeminiModelPreset) -> Unit,
    onSelectCustomOption: () -> Unit,
    onCustomModelDraftChange: (String) -> Unit,
    onApplyCustomModel: () -> Unit,
    onToggleGoogleSearchGrounding: (Boolean) -> Unit,
    onOpenModelIdsDocs: () -> Unit,
    opensInBrowserLabel: String,
    modifier: Modifier = Modifier,
) {
    val presets = AllGeminiModelPresets
    val totalRows = presets.size + 1

    Column(
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize(animationSpec = MaterialTheme.motionScheme.fastSpatialSpec()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = stringResource(R.string.settings_model_heading),
                style = MaterialTheme.typography.titleMediumEmphasized,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp)
                    .semantics { heading() },
            )
            Text(
                text = aiPreferences.activeModelId,
                style = DataNumeralSmallStyle,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
            for (index in presets.indices) {
                val preset = presets[index]
                val isSelected = !isCustomSelected &&
                    !aiPreferences.useCustomModel &&
                    aiPreferences.selectedPreset == preset
                SettingsSegmentedRow(
                    title = preset.displayName,
                    supportingText = preset.modelId,
                    supportingStyle = DataNumeralSmallStyle,
                    selected = isSelected,
                    onClick = { onSelectPreset(preset) },
                    index = index,
                    count = totalRows,
                    leadingContent = {
                        RadioButton(
                            selected = isSelected,
                            onClick = null,
                        )
                    },
                    modifier = Modifier.semantics {
                        role = Role.RadioButton
                    },
                )
            }

            val activeCustom = aiPreferences.customModelId
            val hasActiveCustom = aiPreferences.useCustomModel && activeCustom.isNotBlank()
            SettingsSegmentedRow(
                title = stringResource(R.string.settings_custom_model_option),
                supportingText = if (hasActiveCustom) {
                    "Active: $activeCustom"
                } else {
                    "Specify any Gemini model ID"
                },
                supportingStyle = if (hasActiveCustom) {
                    DataNumeralSmallStyle
                } else {
                    MaterialTheme.typography.bodySmall
                },
                selected = isCustomSelected,
                onClick = onSelectCustomOption,
                index = presets.size,
                count = totalRows,
                leadingContent = {
                    RadioButton(
                        selected = isCustomSelected,
                        onClick = null,
                    )
                },
                modifier = Modifier.semantics {
                    role = Role.RadioButton
                },
            )
        }

        if (isCustomSelected) {
            CustomModelInputRow(
                customModelDraft = customModelDraft,
                customModelError = customModelError,
                onCustomModelDraftChange = onCustomModelDraftChange,
                onApplyCustomModel = onApplyCustomModel,
            )
        }

        SettingsExternalLinkRow(
            title = stringResource(R.string.settings_model_ids_link_title),
            urlLabel = GoogleAiStudioLinks.MODEL_IDS_DISPLAY_HOST,
            leadingIconRes = R.drawable.ic_auto_awesome,
            opensInBrowserLabel = opensInBrowserLabel,
            onClick = onOpenModelIdsDocs,
        )

        SettingsSegmentedRow(
            title = stringResource(R.string.settings_grounding_title),
            supportingText = stringResource(R.string.settings_grounding_summary),
            onClick = { onToggleGoogleSearchGrounding(!aiPreferences.googleSearchGroundingEnabled) },
            index = 0,
            count = 1,
            leadingContent = {
                Icon(
                    painter = painterResource(R.drawable.ic_public),
                    contentDescription = null,
                )
            },
            trailingContent = {
                Switch(
                    checked = aiPreferences.googleSearchGroundingEnabled,
                    onCheckedChange = null,
                )
            },
            modifier = Modifier.semantics {
                role = Role.Switch
                toggleableState = ToggleableState(aiPreferences.googleSearchGroundingEnabled)
            },
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CustomModelInputRow(
    customModelDraft: String,
    customModelError: String?,
    onCustomModelDraftChange: (String) -> Unit,
    onApplyCustomModel: () -> Unit,
) {
    val customModelFieldState = rememberTextFieldState(initialText = customModelDraft)
    val latestCustomModelDraft by rememberUpdatedState(customModelDraft)
    val currentOnCustomModelDraftChange by rememberUpdatedState(onCustomModelDraftChange)

    LaunchedEffect(customModelFieldState) {
        snapshotFlow { customModelFieldState.text.toString() }
            .drop(1)
            .collect { draft ->
                if (draft != latestCustomModelDraft) {
                    currentOnCustomModelDraftChange(draft)
                }
            }
    }

    SideEffect(customModelDraft) {
        if (customModelFieldState.text.toString() != customModelDraft) {
            customModelFieldState.setTextAndPlaceCursorAtEnd(customModelDraft)
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TextField(
                state = customModelFieldState,
                label = { Text(stringResource(R.string.settings_custom_model_label)) },
                placeholder = { Text("e.g., gemini-2.5-pro") },
                lineLimits = TextFieldLineLimits.SingleLine,
                shape = TextFieldDefaults.roundedShape,
                colors = TextFieldDefaults.tonalColors(),
                keyboardOptions = KeyboardOptions(
                    imeAction = ImeAction.Done,
                ),
                modifier = Modifier.weight(1f),
            )
            val buttonHeight = ButtonDefaults.MinHeight
            FilledTonalButton(
                onClick = onApplyCustomModel,
                shapes = ButtonDefaults.shapesFor(buttonHeight),
                contentPadding = ButtonDefaults.contentPaddingFor(buttonHeight),
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(
                    text = stringResource(R.string.settings_custom_model_apply),
                    style = ButtonDefaults.textStyleFor(buttonHeight),
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
        if (customModelError != null) {
            Text(
                text = customModelError,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun UsageStatsSection(
    cloudByokUsage: AiUsageSummary,
    onDeviceNanoUsage: AiUsageSummary,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            text = stringResource(R.string.settings_usage_section_heading),
            style = MaterialTheme.typography.titleMediumEmphasized,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.semantics { heading() },
        )

        UsageEngineBlock(
            title = stringResource(R.string.settings_usage_byok_heading),
            iconRes = R.drawable.ic_auto_awesome,
            usage = cloudByokUsage,
        )

        UsageEngineBlock(
            title = stringResource(R.string.settings_usage_nano_heading),
            iconRes = R.drawable.ic_bolt,
            usage = onDeviceNanoUsage,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun UsageEngineBlock(
    title: String,
    @DrawableRes iconRes: Int,
    usage: AiUsageSummary,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmallEmphasized,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }

        // Uniform 3-column single-line metric tiles do not need IntrinsicSize.Min double-measure.
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
        ) {
            UsageMetricTile(
                label = stringResource(R.string.settings_usage_total),
                count = usage.totalCount,
                shape = UsageTileLeadingShape,
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                valueColor = MaterialTheme.colorScheme.onSurface,
                labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            UsageMetricTile(
                label = stringResource(R.string.settings_usage_succeeded),
                count = usage.successCount,
                shape = UsageTileMiddleShape,
                containerColor = if (usage.successCount > 0) {
                    MaterialTheme.colorScheme.secondaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                },
                valueColor = if (usage.successCount > 0) {
                    MaterialTheme.colorScheme.onSecondaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                labelColor = if (usage.successCount > 0) {
                    MaterialTheme.colorScheme.onSecondaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.weight(1f),
            )
            UsageMetricTile(
                label = stringResource(R.string.settings_usage_failed),
                count = usage.failureCount,
                shape = UsageTileTrailingShape,
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                valueColor = if (usage.failureCount > 0) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                labelColor = if (usage.failureCount > 0) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                labelIconRes = if (usage.failureCount > 0) R.drawable.ic_warning else null,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun UsageMetricTile(
    label: String,
    count: Int,
    shape: Shape,
    containerColor: Color,
    valueColor: Color,
    labelColor: Color,
    modifier: Modifier = Modifier,
    @DrawableRes labelIconRes: Int? = null,
) {
    Column(
        modifier = modifier
            .clip(shape)
            .background(containerColor)
            .semantics(mergeDescendants = true) {}
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
    ) {
        Text(
            text = count.toString(),
            style = DataNumeralHeadlineStyle,
            color = valueColor,
            maxLines = 1,
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (labelIconRes != null) {
                Icon(
                    painter = painterResource(labelIconRes),
                    contentDescription = null,
                    tint = labelColor,
                    modifier = Modifier.size(14.dp),
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = labelColor,
                maxLines = 1,
            )
        }
    }
}

@Preview(name = "Settings Compact Light", widthDp = 412, heightDp = 1220, showBackground = true)
@Composable
private fun SettingsScreenLightPreview() {
    KcalioTheme(darkTheme = false, dynamicColor = false) {
        SettingsScreen(
            uiState = SettingsUiState(
                themePreferences = ThemePreferences(
                    mode = ThemeMode.SYSTEM,
                    palette = AppColorPalette.BOTANICAL_SAGE,
                ),
                activeGoal = ActiveGoal(
                    effectiveDateIso = "2026-12-28",
                    goalMode = GoalMode.TIMEFRAME_PLAN,
                    goalDirection = GoalDirection.LOSE,
                    kcalTarget = 2209,
                    proteinTargetG = 144,
                    carbsTargetG = 260,
                    fatTargetG = 66,
                    targetWeightChangeKg = 5.0,
                    timeframeWeeks = 10,
                ),
                profilePreferences = UserProfilePreferences(
                    sex = com.kcalio.app.domain.model.Sex.MALE,
                    ageYears = 30,
                    heightCm = 180.0,
                    activityLevel = com.kcalio.app.domain.model.ActivityLevel.MODERATE,
                ),
                latestWeightKg = 80.0,
                apiKeyStatus = ApiKeyStatus(isConfigured = true, maskedPreview = "••••4821"),
                aiPreferences = AiPreferences(
                    selectedPreset = GeminiModelPreset.GEMINI_HELIUM,
                    googleSearchGroundingEnabled = true,
                    routingMode = AiRoutingMode.AUTO,
                ),
                testConnectionState = TestConnectionUiState.Success("gemini-helium"),
                cloudByokUsage = AiUsageSummary(totalCount = 14, successCount = 13, failureCount = 1),
                nanoAvailabilityState = NanoAvailabilityState.Available,
                onDeviceNanoUsage = AiUsageSummary(totalCount = 4, successCount = 4, failureCount = 0),
                todayDate = LocalDate.of(2026, 12, 28),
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
        )
    }
}

@Preview(name = "Settings Compact Dark Hub", widthDp = 412, heightDp = 1220, showBackground = true)
@Composable
private fun SettingsScreenDarkHubPreview() {
    KcalioTheme(darkTheme = true, dynamicColor = false) {
        SettingsScreen(
            uiState = SettingsUiState(
                themePreferences = ThemePreferences(
                    mode = ThemeMode.DARK,
                    palette = AppColorPalette.BOTANICAL_SAGE,
                ),
                activeGoal = ActiveGoal(
                    effectiveDateIso = "2026-12-28",
                    goalMode = GoalMode.TIMEFRAME_PLAN,
                    goalDirection = GoalDirection.LOSE,
                    kcalTarget = 2209,
                    proteinTargetG = 144,
                    carbsTargetG = 260,
                    fatTargetG = 66,
                    targetWeightChangeKg = 5.0,
                    timeframeWeeks = 10,
                ),
                profilePreferences = UserProfilePreferences(
                    sex = com.kcalio.app.domain.model.Sex.MALE,
                    ageYears = 30,
                    heightCm = 180.0,
                    activityLevel = com.kcalio.app.domain.model.ActivityLevel.MODERATE,
                ),
                latestWeightKg = 80.0,
                apiKeyStatus = ApiKeyStatus(isConfigured = true, maskedPreview = "••••4821"),
                aiPreferences = AiPreferences(
                    selectedPreset = GeminiModelPreset.GEMINI_HELIUM,
                    routingMode = AiRoutingMode.AUTO,
                ),
                nanoAvailabilityState = NanoAvailabilityState.Available,
                todayDate = LocalDate.of(2026, 12, 28),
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
        )
    }
}

@Preview(name = "Settings Goal Formula Subscreen Light", widthDp = 412, heightDp = 1280, showBackground = true)
@Composable
private fun SettingsGoalFormulaSubscreenPreview() {
    KcalioTheme(darkTheme = false, dynamicColor = false) {
        SettingsScreen(
            uiState = SettingsUiState(
                activeGoal = ActiveGoal(
                    effectiveDateIso = "2026-12-28",
                    goalMode = GoalMode.TIMEFRAME_PLAN,
                    goalDirection = GoalDirection.LOSE,
                    kcalTarget = 2209,
                    proteinTargetG = 144,
                    carbsTargetG = 260,
                    fatTargetG = 66,
                    targetWeightChangeKg = 5.0,
                    timeframeWeeks = 10,
                ),
                profilePreferences = UserProfilePreferences(
                    sex = com.kcalio.app.domain.model.Sex.MALE,
                    ageYears = 30,
                    heightCm = 180.0,
                    activityLevel = com.kcalio.app.domain.model.ActivityLevel.MODERATE,
                ),
                latestWeightKg = 80.0,
                todayDate = LocalDate.of(2026, 12, 28),
            ),
            initialCategory = SettingsCategory.GOAL_FORMULA,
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
        )
    }
}

@Preview(name = "Settings AI Subscreen Nano Dark", widthDp = 412, heightDp = 1020, showBackground = true)
@Composable
private fun SettingsAiNanoSubscreenDarkPreview() {
    KcalioTheme(darkTheme = true, dynamicColor = false) {
        SettingsScreen(
            uiState = SettingsUiState(
                aiPreferences = AiPreferences(routingMode = AiRoutingMode.NANO_ONLY),
                nanoAvailabilityState = NanoAvailabilityState.Downloadable,
                cloudByokUsage = AiUsageSummary(totalCount = 2, successCount = 2, failureCount = 0),
                onDeviceNanoUsage = AiUsageSummary(totalCount = 8, successCount = 8, failureCount = 0),
            ),
            initialCategory = SettingsCategory.AI_ESTIMATOR,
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
        )
    }
}

@Preview(name = "Settings AI Studio Links Light", widthDp = 412, heightDp = 1120, showBackground = true)
@Composable
private fun SettingsAiStudioLinksLightPreview() {
    KcalioTheme(darkTheme = false, dynamicColor = false) {
        val apiKeyFieldState = remember { TextFieldState() }
        Surface(color = MaterialTheme.colorScheme.surface) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(28.dp),
            ) {
                ApiKeySettingsSection(
                    apiKeyStatus = ApiKeyStatus(isConfigured = false),
                    apiKeyFieldState = apiKeyFieldState,
                    keyFeedbackMessage = null,
                    keyFeedbackIsError = false,
                    testConnectionState = TestConnectionUiState.Idle,
                    emphasizePrimarySave = true,
                    onSaveApiKey = {},
                    onClearApiKey = {},
                    onTestConnection = {},
                    onOpenApiKeysStudio = {},
                    opensInBrowserLabel = "Opens in browser",
                )
                ModelAndGroundingSection(
                    aiPreferences = AiPreferences(
                        selectedPreset = GeminiModelPreset.GEMINI_HELIUM,
                        googleSearchGroundingEnabled = true,
                        routingMode = AiRoutingMode.AUTO,
                    ),
                    isCustomSelected = true,
                    customModelDraft = "gemini-2.5-pro",
                    customModelError = null,
                    onSelectPreset = {},
                    onSelectCustomOption = {},
                    onCustomModelDraftChange = {},
                    onApplyCustomModel = {},
                    onToggleGoogleSearchGrounding = {},
                    onOpenModelIdsDocs = {},
                    opensInBrowserLabel = "Opens in browser",
                )
            }
        }
    }
}

@Preview(name = "Settings AI Studio Links Dark", widthDp = 412, heightDp = 1180, showBackground = true)
@Composable
private fun SettingsAiStudioLinksDarkPreview() {
    KcalioTheme(darkTheme = true, dynamicColor = false) {
        val apiKeyFieldState = remember { TextFieldState() }
        Surface(color = MaterialTheme.colorScheme.surface) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(28.dp),
            ) {
                ApiKeySettingsSection(
                    apiKeyStatus = ApiKeyStatus(isConfigured = true, maskedPreview = "••••4821"),
                    apiKeyFieldState = apiKeyFieldState,
                    keyFeedbackMessage = null,
                    keyFeedbackIsError = false,
                    testConnectionState = TestConnectionUiState.Success("gemini-helium"),
                    emphasizePrimarySave = true,
                    onSaveApiKey = {},
                    onClearApiKey = {},
                    onTestConnection = {},
                    onOpenApiKeysStudio = {},
                    opensInBrowserLabel = "Opens in browser",
                )
                ModelAndGroundingSection(
                    aiPreferences = AiPreferences(
                        selectedPreset = GeminiModelPreset.GEMINI_3_6_FLASH,
                        googleSearchGroundingEnabled = false,
                        routingMode = AiRoutingMode.BYOK_ONLY,
                    ),
                    isCustomSelected = false,
                    customModelDraft = "",
                    customModelError = null,
                    onSelectPreset = {},
                    onSelectCustomOption = {},
                    onCustomModelDraftChange = {},
                    onApplyCustomModel = {},
                    onToggleGoogleSearchGrounding = {},
                    onOpenModelIdsDocs = {},
                    opensInBrowserLabel = "Opens in browser",
                )
            }
        }
    }
}

@Preview(name = "Settings Expanded Light", widthDp = 960, heightDp = 1220, showBackground = true)
@Composable
private fun SettingsScreenLightExpandedPreview() {
    KcalioTheme(darkTheme = false, dynamicColor = false) {
        SettingsScreen(
            uiState = SettingsUiState(
                themePreferences = ThemePreferences(
                    mode = ThemeMode.LIGHT,
                    palette = AppColorPalette.BOTANICAL_SAGE,
                ),
                activeGoal = ActiveGoal(
                    effectiveDateIso = "2026-12-28",
                    goalMode = GoalMode.TIMEFRAME_PLAN,
                    goalDirection = GoalDirection.LOSE,
                    kcalTarget = 2209,
                    proteinTargetG = 144,
                    carbsTargetG = 260,
                    fatTargetG = 66,
                    targetWeightChangeKg = 5.0,
                    timeframeWeeks = 10,
                ),
                profilePreferences = UserProfilePreferences(
                    sex = com.kcalio.app.domain.model.Sex.MALE,
                    ageYears = 30,
                    heightCm = 180.0,
                    activityLevel = com.kcalio.app.domain.model.ActivityLevel.MODERATE,
                ),
                latestWeightKg = 80.0,
                apiKeyStatus = ApiKeyStatus(isConfigured = false),
                aiPreferences = AiPreferences(
                    routingMode = AiRoutingMode.AUTO,
                ),
                isCustomModelOptionSelected = true,
                customModelDraft = "gemini-2.5-pro",
                cloudByokUsage = AiUsageSummary(totalCount = 6, successCount = 6, failureCount = 0),
                nanoAvailabilityState = NanoAvailabilityState.Available,
                onDeviceNanoUsage = AiUsageSummary(totalCount = 2, successCount = 2, failureCount = 0),
            ),
            initialCategory = SettingsCategory.GOAL_FORMULA,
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
        )
    }
}

@Preview(name = "Settings Compact Dark Usage", widthDp = 412, heightDp = 960, showBackground = true)
@Composable
private fun SettingsScreenDarkUsagePreview() {
    KcalioTheme(darkTheme = true, dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.surface) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(28.dp),
            ) {
                ModelAndGroundingSection(
                    aiPreferences = AiPreferences(
                        selectedPreset = GeminiModelPreset.GEMINI_HELIUM,
                        googleSearchGroundingEnabled = false,
                        routingMode = AiRoutingMode.AUTO,
                    ),
                    isCustomSelected = false,
                    customModelDraft = "",
                    customModelError = null,
                    onSelectPreset = {},
                    onSelectCustomOption = {},
                    onCustomModelDraftChange = {},
                    onApplyCustomModel = {},
                    onToggleGoogleSearchGrounding = {},
                    onOpenModelIdsDocs = {},
                    opensInBrowserLabel = "Opens in browser",
                )
                UsageStatsSection(
                    cloudByokUsage = AiUsageSummary(totalCount = 0, successCount = 0, failureCount = 0),
                    onDeviceNanoUsage = AiUsageSummary(totalCount = 1, successCount = 1, failureCount = 0),
                )
                UsageStatsSection(
                    cloudByokUsage = AiUsageSummary(totalCount = 14, successCount = 12, failureCount = 2),
                    onDeviceNanoUsage = AiUsageSummary(totalCount = 5, successCount = 5, failureCount = 0),
                )
            }
        }
    }
}

@Preview(name = "Settings Compact Light Lower", widthDp = 412, heightDp = 1220, showBackground = true)
@Composable
private fun SettingsScreenLightLowerPreview() {
    KcalioTheme(darkTheme = false, dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.surface) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(28.dp),
            ) {
                UsageStatsSection(
                    cloudByokUsage = AiUsageSummary(totalCount = 14, successCount = 12, failureCount = 2),
                    onDeviceNanoUsage = AiUsageSummary(totalCount = 1, successCount = 1, failureCount = 0),
                )
                BackupRestoreSection(
                    isVaultBusy = false,
                    vaultStatusMessage = VaultStatusMessage(
                        message = "SQLite database backed up successfully (BYOK keys excluded).",
                        isError = false,
                    ),
                    onBackupSqlite = {},
                    onRestoreSqlite = {},
                    onExportJson = {},
                    onExportDiaryCsv = {},
                    onExportWeightCsv = {},
                    onDismissVaultMessage = {},
                )
                AboutSection(
                    opensInBrowserLabel = "Opens in browser",
                    onOpenGithubRepo = {},
                    onOpenPrivacyPolicy = {},
                    appVersionName = "1.0",
                )
            }
        }
    }
}

@Preview(name = "Settings Expanded Dark", widthDp = 960, heightDp = 1120, showBackground = true)
@Composable
private fun SettingsScreenDarkExpandedPreview() {
    KcalioTheme(darkTheme = true, dynamicColor = false) {
        SettingsScreen(
            uiState = SettingsUiState(
                themePreferences = ThemePreferences(
                    mode = ThemeMode.DARK,
                    palette = AppColorPalette.BOTANICAL_SAGE,
                ),
                apiKeyStatus = ApiKeyStatus(isConfigured = false),
                aiPreferences = AiPreferences(
                    routingMode = AiRoutingMode.NANO_ONLY,
                ),
                isCustomModelOptionSelected = true,
                customModelDraft = "gemini-2.5-pro",
                testConnectionState = TestConnectionUiState.Error(
                    "Gemini API key was rejected or lacks permission (HTTP 401).",
                ),
                cloudByokUsage = AiUsageSummary(totalCount = 2, successCount = 0, failureCount = 2),
                nanoAvailabilityState = NanoAvailabilityState.Downloadable,
                onDeviceNanoUsage = AiUsageSummary(totalCount = 6, successCount = 5, failureCount = 1),
            ),
            initialCategory = SettingsCategory.AI_ESTIMATOR,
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
        )
    }
}
