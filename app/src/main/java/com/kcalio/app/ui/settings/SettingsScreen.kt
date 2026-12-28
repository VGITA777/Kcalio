package com.kcalio.app.ui.settings

import android.net.Uri
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SecureTextField
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.nestedscroll.nestedScroll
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
import com.kcalio.app.ui.components.rememberWindowBreakpoints
import com.kcalio.app.ui.theme.DataNumeralHeadlineStyle
import com.kcalio.app.ui.theme.DataNumeralSmallStyle
import com.kcalio.app.ui.theme.KcalioTheme
import kotlinx.coroutines.flow.drop
import java.time.LocalDate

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
) {
    val apiKeyFieldState = rememberTextFieldState()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val compactListState = rememberLazyListState()
    val leftPaneScrollState = rememberScrollState()
    val rightPaneScrollState = rememberScrollState()
    var showGoalCalculatorSheet by rememberSaveable { mutableStateOf(false) }

    val clearKeyEventId = uiState.clearKeyInputEventId
    if (clearKeyEventId != null) {
        SideEffect(clearKeyEventId) {
            apiKeyFieldState.clearText()
            onConsumeClearKeyInputEvent(clearKeyEventId)
        }
    }

    val emphasizeGoalPrimary = uiState.activeGoal == null
    val emphasizeNanoPrimary = !emphasizeGoalPrimary &&
        uiState.aiPreferences.routingMode == AiRoutingMode.NANO_ONLY &&
        uiState.nanoAvailabilityState is NanoAvailabilityState.Downloadable
    val emphasizeSaveKeyPrimary = !emphasizeGoalPrimary && !emphasizeNanoPrimary
    val subtitleText = settingsReadinessSubtitle(uiState)

    val breakpoints = rememberWindowBreakpoints()
    val isExpandedTwoPane = breakpoints.isExpandedTwoPane
    val horizontalMargin = breakpoints.horizontalMargin

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.surface,
            topBar = {
                MediumFlexibleTopAppBar(
                    title = {
                        Text(
                            text = stringResource(R.string.settings_title),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    subtitle = {
                        Text(
                            text = if (uiState.isLoaded) subtitleText else "",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    navigationIcon = {
                        TooltipBox(
                            positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
                                TooltipAnchorPosition.Below,
                            ),
                            tooltip = {
                                PlainTooltip(caretShape = TooltipDefaults.caretShape()) {
                                    Text(stringResource(R.string.navigate_back))
                                }
                            },
                            state = rememberTooltipState(),
                        ) {
                            IconButton(
                                onClick = onNavigateBack,
                                shapes = IconButtonDefaults.shapes(),
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_arrow_back),
                                    contentDescription = stringResource(R.string.navigate_back),
                                )
                            }
                        }
                    },
                    scrollBehavior = scrollBehavior,
                )
            },
        ) { innerPadding ->
            AnimatedVisibility(
                visible = uiState.isLoaded,
                enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()),
                exit = ExitTransition.None,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .consumeWindowInsets(innerPadding)
                    .imePadding(),
            ) {
                val customModelFieldState = rememberTextFieldState(
                    initialText = uiState.customModelDraft,
                )
                val latestCustomModelDraft by rememberUpdatedState(uiState.customModelDraft)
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

                SideEffect(uiState.customModelDraft) {
                    if (customModelFieldState.text.toString() != uiState.customModelDraft) {
                        customModelFieldState.setTextAndPlaceCursorAtEnd(uiState.customModelDraft)
                    }
                }

                if (isExpandedTwoPane) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = horizontalMargin, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(24.dp),
                    ) {
                        Column(
                            modifier = Modifier
                                .width(400.dp)
                                .fillMaxHeight()
                                .verticalScroll(leftPaneScrollState),
                            verticalArrangement = Arrangement.spacedBy(24.dp),
                        ) {
                            DailyGoalSection(
                                activeGoal = uiState.activeGoal,
                                goalFeedbackMessage = uiState.goalFeedbackMessage,
                                goalFeedbackIsError = uiState.goalFeedbackIsError,
                                emphasizePrimaryCta = emphasizeGoalPrimary,
                                onOpenGoalCalculator = { showGoalCalculatorSheet = true },
                                onDismissFeedback = onDismissGoalFeedback,
                            )
                            AiRoutingModeSection(
                                selectedMode = uiState.aiPreferences.routingMode,
                                onSelectMode = onSelectRoutingMode,
                            )
                            ApiKeySettingsSection(
                                apiKeyStatus = uiState.apiKeyStatus,
                                apiKeyFieldState = apiKeyFieldState,
                                keyFeedbackMessage = uiState.keyFeedbackMessage,
                                keyFeedbackIsError = uiState.keyFeedbackIsError,
                                testConnectionState = uiState.testConnectionState,
                                emphasizePrimarySave = emphasizeSaveKeyPrimary,
                                onSaveApiKey = { onSaveApiKey(apiKeyFieldState.text.toString()) },
                                onClearApiKey = onClearApiKey,
                                onTestConnection = { onTestConnection(apiKeyFieldState.text.toString()) },
                            )
                            ModelAndGroundingSection(
                                aiPreferences = uiState.aiPreferences,
                                isCustomSelected = uiState.isCustomModelOptionSelected,
                                customModelFieldState = customModelFieldState,
                                customModelError = uiState.customModelError,
                                onSelectPreset = onSelectPresetModel,
                                onSelectCustomOption = onSelectCustomModelOption,
                                onApplyCustomModel = onApplyCustomModel,
                                onToggleGoogleSearchGrounding = onToggleGoogleSearchGrounding,
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                        }

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .verticalScroll(rightPaneScrollState),
                            verticalArrangement = Arrangement.spacedBy(24.dp),
                        ) {
                            ThemeSettingsSection(
                                themePreferences = uiState.themePreferences,
                                onSelectThemeMode = onSelectThemeMode,
                                onSelectColorPalette = onSelectColorPalette,
                                modifier = Modifier.widthIn(max = 480.dp),
                            )
                            NanoDownloadCard(
                                availabilityState = uiState.nanoAvailabilityState,
                                emphasizePrimaryAction = emphasizeNanoPrimary,
                                onStartDownload = onStartNanoDownload,
                                onRefreshStatus = onRefreshNanoStatus,
                                modifier = Modifier.widthIn(max = 480.dp),
                            )
                            UsageStatsSection(
                                cloudByokUsage = uiState.cloudByokUsage,
                                onDeviceNanoUsage = uiState.onDeviceNanoUsage,
                                modifier = Modifier.widthIn(max = 480.dp),
                            )
                            BackupRestoreSection(
                                isVaultBusy = uiState.isVaultBusy,
                                vaultStatusMessage = uiState.vaultStatusMessage,
                                onBackupSqlite = onBackupSqlite,
                                onRestoreSqlite = onRestoreSqlite,
                                onExportJson = onExportJson,
                                onExportDiaryCsv = onExportDiaryCsv,
                                onExportWeightCsv = onExportWeightCsv,
                                onDismissVaultMessage = onDismissVaultMessage,
                                modifier = Modifier.widthIn(max = 480.dp),
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                        }
                    }
                } else {
                    val sectionModifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 420.dp)
                    LazyColumn(
                        state = compactListState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            horizontal = horizontalMargin,
                            vertical = 12.dp,
                        ),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(28.dp),
                    ) {
                        item(key = "daily_goal", contentType = "daily_goal") {
                            DailyGoalSection(
                                activeGoal = uiState.activeGoal,
                                goalFeedbackMessage = uiState.goalFeedbackMessage,
                                goalFeedbackIsError = uiState.goalFeedbackIsError,
                                emphasizePrimaryCta = emphasizeGoalPrimary,
                                onOpenGoalCalculator = { showGoalCalculatorSheet = true },
                                onDismissFeedback = onDismissGoalFeedback,
                                modifier = sectionModifier,
                            )
                        }

                        item(key = "theme_settings", contentType = "theme_settings") {
                            ThemeSettingsSection(
                                themePreferences = uiState.themePreferences,
                                onSelectThemeMode = onSelectThemeMode,
                                onSelectColorPalette = onSelectColorPalette,
                                modifier = sectionModifier,
                            )
                        }

                        item(key = "ai_routing", contentType = "ai_routing") {
                            AiRoutingModeSection(
                                selectedMode = uiState.aiPreferences.routingMode,
                                onSelectMode = onSelectRoutingMode,
                                modifier = sectionModifier,
                            )
                        }

                        item(key = "nano_download", contentType = "nano_download") {
                            NanoDownloadCard(
                                availabilityState = uiState.nanoAvailabilityState,
                                emphasizePrimaryAction = emphasizeNanoPrimary,
                                onStartDownload = onStartNanoDownload,
                                onRefreshStatus = onRefreshNanoStatus,
                                modifier = sectionModifier,
                            )
                        }

                        item(key = "api_key", contentType = "api_key") {
                            ApiKeySettingsSection(
                                apiKeyStatus = uiState.apiKeyStatus,
                                apiKeyFieldState = apiKeyFieldState,
                                keyFeedbackMessage = uiState.keyFeedbackMessage,
                                keyFeedbackIsError = uiState.keyFeedbackIsError,
                                testConnectionState = uiState.testConnectionState,
                                emphasizePrimarySave = emphasizeSaveKeyPrimary,
                                onSaveApiKey = { onSaveApiKey(apiKeyFieldState.text.toString()) },
                                onClearApiKey = onClearApiKey,
                                onTestConnection = { onTestConnection(apiKeyFieldState.text.toString()) },
                                modifier = sectionModifier,
                            )
                        }

                        item(key = "model_grounding", contentType = "model_grounding") {
                            ModelAndGroundingSection(
                                aiPreferences = uiState.aiPreferences,
                                isCustomSelected = uiState.isCustomModelOptionSelected,
                                customModelFieldState = customModelFieldState,
                                customModelError = uiState.customModelError,
                                onSelectPreset = onSelectPresetModel,
                                onSelectCustomOption = onSelectCustomModelOption,
                                onApplyCustomModel = onApplyCustomModel,
                                onToggleGoogleSearchGrounding = onToggleGoogleSearchGrounding,
                                modifier = sectionModifier,
                            )
                        }

                        item(key = "usage_stats", contentType = "usage_stats") {
                            UsageStatsSection(
                                cloudByokUsage = uiState.cloudByokUsage,
                                onDeviceNanoUsage = uiState.onDeviceNanoUsage,
                                modifier = sectionModifier,
                            )
                        }

                        item(key = "backup_restore", contentType = "backup_restore") {
                            BackupRestoreSection(
                                isVaultBusy = uiState.isVaultBusy,
                                vaultStatusMessage = uiState.vaultStatusMessage,
                                onBackupSqlite = onBackupSqlite,
                                onRestoreSqlite = onRestoreSqlite,
                                onExportJson = onExportJson,
                                onExportDiaryCsv = onExportDiaryCsv,
                                onExportWeightCsv = onExportWeightCsv,
                                onDismissVaultMessage = onDismissVaultMessage,
                                modifier = sectionModifier,
                            )
                        }

                        item(key = "bottom_spacer", contentType = "spacer") {
                            Spacer(modifier = Modifier.height(16.dp))
                        }
                    }
                }
            }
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
    val options = listOf(
        Triple(
            AiRoutingMode.AUTO,
            stringResource(R.string.settings_routing_auto_title),
            stringResource(R.string.settings_routing_auto_summary),
        ),
        Triple(
            AiRoutingMode.BYOK_ONLY,
            stringResource(R.string.settings_routing_byok_title),
            stringResource(R.string.settings_routing_byok_summary),
        ),
        Triple(
            AiRoutingMode.NANO_ONLY,
            stringResource(R.string.settings_routing_nano_title),
            stringResource(R.string.settings_routing_nano_summary),
        ),
        Triple(
            AiRoutingMode.DISABLED,
            stringResource(R.string.settings_routing_disabled_title),
            stringResource(R.string.settings_routing_disabled_summary),
        ),
    )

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

        val segmentedColors = ListItemDefaults.segmentedColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
            selectedContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            selectedLeadingContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            selectedSupportingContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        )

        Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
            options.forEachIndexed { index, (mode, title, summary) ->
                val isSelected = selectedMode == mode
                SegmentedListItem(
                    selected = isSelected,
                    onClick = { onSelectMode(mode) },
                    shapes = ListItemDefaults.segmentedShapes(index = index, count = options.size),
                    colors = segmentedColors,
                    leadingContent = {
                        RadioButton(
                            selected = isSelected,
                            onClick = null,
                        )
                    },
                    supportingContent = {
                        Text(
                            text = summary,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    },
                    modifier = Modifier.semantics {
                        role = Role.RadioButton
                    },
                ) {
                    Text(
                        text = title,
                        style = if (isSelected) {
                            MaterialTheme.typography.bodyLargeEmphasized
                        } else {
                            MaterialTheme.typography.bodyLarge
                        },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ApiKeySettingsSection(
    apiKeyStatus: ApiKeyStatus,
    apiKeyFieldState: TextFieldState,
    keyFeedbackMessage: String?,
    keyFeedbackIsError: Boolean,
    testConnectionState: TestConnectionUiState,
    emphasizePrimarySave: Boolean,
    onSaveApiKey: () -> Unit,
    onClearApiKey: () -> Unit,
    onTestConnection: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var revealKey by rememberSaveable { mutableStateOf(false) }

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

        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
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
                        TextObfuscationMode.RevealLastTyped
                    },
                    shape = TextFieldDefaults.roundedShape,
                    colors = TextFieldDefaults.tonalColors().copy(
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                    ),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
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

                AnimatedVisibility(
                    visible = apiKeyStatus.isConfigured,
                    enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) +
                        expandVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                    exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
                        shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                ) {
                    OutlinedButton(
                        onClick = onClearApiKey,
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

                AnimatedVisibility(
                    visible = keyFeedbackMessage != null,
                    enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) +
                        expandVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                    exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
                        shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                ) {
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
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = container,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = keyFeedbackMessage.orEmpty(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = content,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }

                AnimatedVisibility(
                    visible = testConnectionState is TestConnectionUiState.Success ||
                        testConnectionState is TestConnectionUiState.Error,
                    enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) +
                        expandVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                    exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
                        shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                ) {
                    when (testConnectionState) {
                        is TestConnectionUiState.Success -> {
                            Surface(
                                shape = MaterialTheme.shapes.medium,
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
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
                        }

                        is TestConnectionUiState.Error -> {
                            Surface(
                                shape = MaterialTheme.shapes.medium,
                                color = MaterialTheme.colorScheme.errorContainer,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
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
                        }

                        TestConnectionUiState.Idle,
                        TestConnectionUiState.Testing -> Unit
                    }
                }
            }
        }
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

    Surface(
        shape = CircleShape,
        color = container,
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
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
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ModelAndGroundingSection(
    aiPreferences: AiPreferences,
    isCustomSelected: Boolean,
    customModelFieldState: TextFieldState,
    customModelError: String?,
    onSelectPreset: (GeminiModelPreset) -> Unit,
    onSelectCustomOption: () -> Unit,
    onApplyCustomModel: () -> Unit,
    onToggleGoogleSearchGrounding: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val presets = GeminiModelPreset.entries
    val totalRows = presets.size + 1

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
                text = stringResource(R.string.settings_model_heading),
                style = MaterialTheme.typography.titleMediumEmphasized,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp)
                    .semantics { heading() },
            )
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Text(
                    text = aiPreferences.activeModelId,
                    style = DataNumeralSmallStyle,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }

        val segmentedColors = ListItemDefaults.segmentedColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
            selectedContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            selectedLeadingContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            selectedSupportingContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        )

        Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
            presets.forEachIndexed { index, preset ->
                val isSelected = !isCustomSelected &&
                    !aiPreferences.useCustomModel &&
                    aiPreferences.selectedPreset == preset
                SegmentedListItem(
                    selected = isSelected,
                    onClick = { onSelectPreset(preset) },
                    shapes = ListItemDefaults.segmentedShapes(index = index, count = totalRows),
                    colors = segmentedColors,
                    leadingContent = {
                        RadioButton(
                            selected = isSelected,
                            onClick = null,
                        )
                    },
                    supportingContent = {
                        Text(
                            text = preset.modelId,
                            style = DataNumeralSmallStyle,
                        )
                    },
                    modifier = Modifier.semantics {
                        role = Role.RadioButton
                    },
                ) {
                    Text(
                        text = preset.displayName,
                        style = if (isSelected) {
                            MaterialTheme.typography.bodyLargeEmphasized
                        } else {
                            MaterialTheme.typography.bodyLarge
                        },
                    )
                }
            }

            SegmentedListItem(
                selected = isCustomSelected,
                onClick = onSelectCustomOption,
                shapes = ListItemDefaults.segmentedShapes(index = presets.size, count = totalRows),
                colors = segmentedColors,
                leadingContent = {
                    RadioButton(
                        selected = isCustomSelected,
                        onClick = null,
                    )
                },
                supportingContent = {
                    val activeCustom = aiPreferences.customModelId
                    if (aiPreferences.useCustomModel && activeCustom.isNotBlank()) {
                        Text(
                            text = "Active: $activeCustom",
                            style = DataNumeralSmallStyle,
                        )
                    } else {
                        Text(
                            text = "Specify any Gemini model ID",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                },
                modifier = Modifier.semantics {
                    role = Role.RadioButton
                },
            ) {
                Text(
                    text = stringResource(R.string.settings_custom_model_option),
                    style = if (isCustomSelected) {
                        MaterialTheme.typography.bodyLargeEmphasized
                    } else {
                        MaterialTheme.typography.bodyLarge
                    },
                )
            }
        }

        AnimatedVisibility(
            visible = isCustomSelected,
            enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) +
                expandVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
            exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
                shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
        ) {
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

        SegmentedListItem(
            onClick = { onToggleGoogleSearchGrounding(!aiPreferences.googleSearchGroundingEnabled) },
            shapes = ListItemDefaults.segmentedShapes(index = 0, count = 1),
            colors = ListItemDefaults.segmentedColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            ),
            leadingContent = {
                Icon(
                    painter = painterResource(R.drawable.ic_public),
                    contentDescription = null,
                )
            },
            supportingContent = {
                Text(
                    text = stringResource(R.string.settings_grounding_summary),
                    style = MaterialTheme.typography.bodySmall,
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
        ) {
            Text(stringResource(R.string.settings_grounding_title))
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

        val leadingShape = RoundedCornerShape(
            topStart = 20.dp,
            bottomStart = 20.dp,
            topEnd = 6.dp,
            bottomEnd = 6.dp,
        )
        val middleShape = RoundedCornerShape(6.dp)
        val trailingShape = RoundedCornerShape(
            topStart = 6.dp,
            bottomStart = 6.dp,
            topEnd = 20.dp,
            bottomEnd = 20.dp,
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
        ) {
            UsageMetricTile(
                label = stringResource(R.string.settings_usage_total),
                count = usage.totalCount,
                shape = leadingShape,
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                valueColor = MaterialTheme.colorScheme.onSurface,
                labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            )
            UsageMetricTile(
                label = stringResource(R.string.settings_usage_succeeded),
                count = usage.successCount,
                shape = middleShape,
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
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            )
            UsageMetricTile(
                label = stringResource(R.string.settings_usage_failed),
                count = usage.failureCount,
                shape = trailingShape,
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
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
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
    Surface(
        shape = shape,
        color = containerColor,
        modifier = modifier.semantics(mergeDescendants = true) {},
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
        ) {
            Text(
                text = count.toString(),
                style = DataNumeralHeadlineStyle,
                color = valueColor,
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
                )
            }
        }
    }
}

@Preview(name = "Settings Compact Light", widthDp = 412, heightDp = 1100, showBackground = true)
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
                apiKeyStatus = ApiKeyStatus(isConfigured = true, maskedPreview = "••••4821"),
                aiPreferences = AiPreferences(
                    selectedPreset = GeminiModelPreset.GEMINI_HELIUM,
                    googleSearchGroundingEnabled = true,
                    routingMode = AiRoutingMode.AUTO,
                ),
                testConnectionState = TestConnectionUiState.Success("gemini-helium"),
                cloudByokUsage = AiUsageSummary(totalCount = 14, successCount = 13, failureCount = 1),
                nanoAvailabilityState = NanoAvailabilityState.Downloading(12_582_912L),
                onDeviceNanoUsage = AiUsageSummary(totalCount = 4, successCount = 4, failureCount = 0),
                vaultStatusMessage = VaultStatusMessage(
                    message = "SQLite database backed up successfully (BYOK keys excluded).",
                    isError = false,
                ),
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
                    customModelFieldState = rememberTextFieldState(),
                    customModelError = null,
                    onSelectPreset = {},
                    onSelectCustomOption = {},
                    onApplyCustomModel = {},
                    onToggleGoogleSearchGrounding = {},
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

@Preview(name = "Settings Compact Light Lower", widthDp = 412, heightDp = 1050, showBackground = true)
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
            }
        }
    }
}

@Preview(name = "Settings Expanded Dark", widthDp = 960, heightDp = 760, showBackground = true)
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
