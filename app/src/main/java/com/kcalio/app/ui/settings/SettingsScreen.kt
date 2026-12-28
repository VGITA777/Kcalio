package com.kcalio.app.ui.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.kcalio.app.R
import com.kcalio.app.data.local.security.ApiKeyStatus
import com.kcalio.app.domain.model.AiPreferences
import com.kcalio.app.domain.model.AiUsageSummary
import com.kcalio.app.domain.model.GeminiModelPreset
import com.kcalio.app.ui.theme.DataNumeralMediumStyle
import com.kcalio.app.ui.theme.DataNumeralTitleStyle
import com.kcalio.app.ui.theme.KcalioTheme
import kotlinx.coroutines.flow.drop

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
) {
    val apiKeyFieldState = rememberTextFieldState()
    val customModelFieldState = rememberTextFieldState(initialText = uiState.customModelDraft)

    LaunchedEffect(uiState.clearKeyInputEventId) {
        val eventId = uiState.clearKeyInputEventId ?: return@LaunchedEffect
        apiKeyFieldState.clearText()
        onConsumeClearKeyInputEvent(eventId)
    }

    LaunchedEffect(customModelFieldState) {
        snapshotFlow { customModelFieldState.text.toString() }
            .drop(1)
            .collect { draft ->
                onCustomModelDraftChange(draft)
            }
    }

    LaunchedEffect(uiState.customModelDraft) {
        if (customModelFieldState.text.toString() != uiState.customModelDraft) {
            customModelFieldState.setTextAndPlaceCursorAtEnd(uiState.customModelDraft)
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isExpandedTwoPane = maxWidth >= 840.dp && maxHeight >= 480.dp
        val isWideSinglePane = maxWidth >= 600.dp
        val horizontalMargin = if (isWideSinglePane) 24.dp else 16.dp

        Scaffold(
            containerColor = MaterialTheme.colorScheme.surface,
            topBar = {
                TopAppBar(
                    title = { Text(stringResource(R.string.settings_title)) },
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
                )
            },
        ) { innerPadding ->
            if (isExpandedTwoPane) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .consumeWindowInsets(innerPadding)
                        .imePadding()
                        .padding(horizontal = horizontalMargin, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                ) {
                    Column(
                        modifier = Modifier
                            .width(400.dp)
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(20.dp),
                    ) {
                        ApiKeySettingsSection(
                            apiKeyStatus = uiState.apiKeyStatus,
                            apiKeyFieldState = apiKeyFieldState,
                            keyFeedbackMessage = uiState.keyFeedbackMessage,
                            keyFeedbackIsError = uiState.keyFeedbackIsError,
                            testConnectionState = uiState.testConnectionState,
                            onSaveApiKey = { onSaveApiKey(apiKeyFieldState.text.toString()) },
                            onClearApiKey = onClearApiKey,
                            onTestConnection = { onTestConnection(apiKeyFieldState.text.toString()) },
                        )
                        UsageStatsSection(usage = uiState.cloudByokUsage)
                    }

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(20.dp),
                    ) {
                        ModelSelectionSection(
                            aiPreferences = uiState.aiPreferences,
                            isCustomSelected = uiState.isCustomModelOptionSelected,
                            customModelFieldState = customModelFieldState,
                            customModelError = uiState.customModelError,
                            onSelectPreset = onSelectPresetModel,
                            onSelectCustomOption = onSelectCustomModelOption,
                            onApplyCustomModel = onApplyCustomModel,
                            modifier = Modifier.widthIn(max = 520.dp),
                        )
                        GroundingSection(
                            enabled = uiState.aiPreferences.googleSearchGroundingEnabled,
                            onToggle = onToggleGoogleSearchGrounding,
                            modifier = Modifier.widthIn(max = 520.dp),
                        )
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .consumeWindowInsets(innerPadding)
                        .imePadding()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = horizontalMargin, vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 420.dp),
                        verticalArrangement = Arrangement.spacedBy(24.dp),
                    ) {
                        ApiKeySettingsSection(
                            apiKeyStatus = uiState.apiKeyStatus,
                            apiKeyFieldState = apiKeyFieldState,
                            keyFeedbackMessage = uiState.keyFeedbackMessage,
                            keyFeedbackIsError = uiState.keyFeedbackIsError,
                            testConnectionState = uiState.testConnectionState,
                            onSaveApiKey = { onSaveApiKey(apiKeyFieldState.text.toString()) },
                            onClearApiKey = onClearApiKey,
                            onTestConnection = { onTestConnection(apiKeyFieldState.text.toString()) },
                        )

                        ModelSelectionSection(
                            aiPreferences = uiState.aiPreferences,
                            isCustomSelected = uiState.isCustomModelOptionSelected,
                            customModelFieldState = customModelFieldState,
                            customModelError = uiState.customModelError,
                            onSelectPreset = onSelectPresetModel,
                            onSelectCustomOption = onSelectCustomModelOption,
                            onApplyCustomModel = onApplyCustomModel,
                        )

                        GroundingSection(
                            enabled = uiState.aiPreferences.googleSearchGroundingEnabled,
                            onToggle = onToggleGoogleSearchGrounding,
                        )

                        UsageStatsSection(usage = uiState.cloudByokUsage)

                        Spacer(modifier = Modifier.height(16.dp))
                    }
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
                modifier = Modifier.semantics { heading() },
            )
            ApiKeyStatusPill(status = apiKeyStatus)
        }

        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedSecureTextField(
                    state = apiKeyFieldState,
                    label = { Text(stringResource(R.string.settings_api_key_label)) },
                    placeholder = { Text(stringResource(R.string.settings_api_key_placeholder)) },
                    textObfuscationMode = if (revealKey) {
                        TextObfuscationMode.Visible
                    } else {
                        TextObfuscationMode.RevealLastTyped
                    },
                    shape = OutlinedTextFieldDefaults.shape,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done,
                    ),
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
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = content,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ModelSelectionSection(
    aiPreferences: AiPreferences,
    isCustomSelected: Boolean,
    customModelFieldState: TextFieldState,
    customModelError: String?,
    onSelectPreset: (GeminiModelPreset) -> Unit,
    onSelectCustomOption: () -> Unit,
    onApplyCustomModel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val presets = GeminiModelPreset.entries
    val totalRows = presets.size + 1

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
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
                modifier = Modifier.semantics { heading() },
            )
            Text(
                text = aiPreferences.activeModelId,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
            presets.forEachIndexed { index, preset ->
                val isSelected = !isCustomSelected &&
                    !aiPreferences.useCustomModel &&
                    aiPreferences.selectedPreset == preset
                SegmentedListItem(
                    onClick = { onSelectPreset(preset) },
                    shapes = ListItemDefaults.segmentedShapes(index = index, count = totalRows),
                    colors = ListItemDefaults.segmentedColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ),
                    leadingContent = {
                        RadioButton(
                            selected = isSelected,
                            onClick = null,
                        )
                    },
                    supportingContent = {
                        Text(
                            text = preset.modelId,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    },
                    modifier = Modifier.semantics {
                        selected = isSelected
                        role = Role.RadioButton
                    },
                ) {
                    Text(preset.displayName)
                }
            }

            SegmentedListItem(
                onClick = onSelectCustomOption,
                shapes = ListItemDefaults.segmentedShapes(index = presets.size, count = totalRows),
                colors = ListItemDefaults.segmentedColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                ),
                leadingContent = {
                    RadioButton(
                        selected = isCustomSelected,
                        onClick = null,
                    )
                },
                supportingContent = {
                    val activeCustom = aiPreferences.customModelId
                    if (aiPreferences.useCustomModel && activeCustom.isNotBlank()) {
                        Text("Active: $activeCustom", style = MaterialTheme.typography.bodySmall)
                    } else {
                        Text("Specify any Gemini model ID", style = MaterialTheme.typography.bodySmall)
                    }
                },
                modifier = Modifier.semantics {
                    selected = isCustomSelected
                    role = Role.RadioButton
                },
            ) {
                Text(stringResource(R.string.settings_custom_model_option))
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
                    Button(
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
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun GroundingSection(
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = stringResource(R.string.settings_grounding_heading),
            style = MaterialTheme.typography.titleMediumEmphasized,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.semantics { heading() },
        )

        SegmentedListItem(
            onClick = { onToggle(!enabled) },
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
                Text(stringResource(R.string.settings_grounding_summary))
            },
            trailingContent = {
                Switch(
                    checked = enabled,
                    onCheckedChange = null,
                )
            },
            modifier = Modifier.semantics {
                role = Role.Switch
                toggleableState = ToggleableState(enabled)
            },
        ) {
            Text(stringResource(R.string.settings_grounding_title))
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun UsageStatsSection(
    usage: AiUsageSummary,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = stringResource(R.string.settings_usage_heading),
            style = MaterialTheme.typography.titleMediumEmphasized,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.semantics { heading() },
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            UsageMetricCard(
                label = stringResource(R.string.settings_usage_total),
                count = usage.totalCount,
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            UsageMetricCard(
                label = stringResource(R.string.settings_usage_succeeded),
                count = usage.successCount,
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.weight(1f),
            )
            UsageMetricCard(
                label = stringResource(R.string.settings_usage_failed),
                count = usage.failureCount,
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = if (usage.failureCount > 0) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun UsageMetricCard(
    label: String,
    count: Int,
    containerColor: androidx.compose.ui.graphics.Color,
    contentColor: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = containerColor,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = count.toString(),
                style = DataNumeralTitleStyle,
                color = contentColor,
            )
            Text(
                text = label,
                style = DataNumeralMediumStyle,
                color = contentColor,
            )
        }
    }
}

@Preview(name = "Settings Compact Light", widthDp = 412, showBackground = true)
@Composable
private fun SettingsScreenLightPreview() {
    KcalioTheme(darkTheme = false, dynamicColor = false) {
        SettingsScreen(
            uiState = SettingsUiState(
                apiKeyStatus = ApiKeyStatus(isConfigured = true, maskedPreview = "••••4821"),
                aiPreferences = AiPreferences(
                    selectedPreset = GeminiModelPreset.GEMINI_HELIUM,
                    googleSearchGroundingEnabled = true,
                ),
                testConnectionState = TestConnectionUiState.Success("gemini-helium"),
                cloudByokUsage = AiUsageSummary(totalCount = 14, successCount = 13, failureCount = 1),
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

@Preview(name = "Settings Expanded Dark", widthDp = 960, heightDp = 640, showBackground = true)
@Composable
private fun SettingsScreenDarkExpandedPreview() {
    KcalioTheme(darkTheme = true, dynamicColor = false) {
        SettingsScreen(
            uiState = SettingsUiState(
                apiKeyStatus = ApiKeyStatus(isConfigured = false),
                isCustomModelOptionSelected = true,
                customModelDraft = "gemini-2.5-pro",
                testConnectionState = TestConnectionUiState.Error(
                    "Gemini API key was rejected or lacks permission (HTTP 401).",
                ),
                cloudByokUsage = AiUsageSummary(totalCount = 2, successCount = 0, failureCount = 2),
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