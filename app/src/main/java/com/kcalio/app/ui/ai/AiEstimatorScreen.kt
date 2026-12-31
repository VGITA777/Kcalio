package com.kcalio.app.ui.ai

import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.exifinterface.media.ExifInterface
import androidx.core.net.toUri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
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
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Devices
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.kcalio.app.R
import com.kcalio.app.data.local.security.ApiKeyStatus
import com.kcalio.app.domain.model.AiPreferences
import com.kcalio.app.domain.model.AiRoutingMode
import com.kcalio.app.domain.model.ConfidenceLevel
import com.kcalio.app.domain.model.MealSlot
import com.kcalio.app.domain.model.NanoAvailabilityState
import com.kcalio.app.ui.components.formatLocalizedDate
import com.kcalio.app.ui.components.rememberWindowBreakpoints
import com.kcalio.app.ui.diary.MealSlotSelector
import com.kcalio.app.ui.theme.KcalioTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import kotlin.math.max

private fun formatEstimatorDate(date: LocalDate): String =
    formatLocalizedDate(date, "EEE, MMM d")

@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
)
@Composable
fun AiEstimatorScreen(
    uiState: AiEstimatorUiState,
    onNavigateBack: () -> Unit,
    onOpenSettings: () -> Unit,
    onPromptTextChange: (String) -> Unit,
    onSelectMealSlot: (MealSlot) -> Unit,
    onPhotoPicked: (String?) -> Unit,
    onPrepareCameraCapture: (String) -> Unit,
    onCameraCaptureResult: (Boolean) -> Unit,
    onRemoveAttachedImage: () -> Unit,
    onEstimateMeal: () -> Unit,
    onOpenReviewSheet: () -> Unit,
    onDismissReviewSheet: () -> Unit,
    onToggleItemIncluded: (String, Boolean) -> Unit,
    onUpdateItemName: (String, String) -> Unit,
    onUpdateItemGrams: (String, Double) -> Unit,
    onUpdateItemNutrition: (String, Double, Double, Double, Double) -> Unit,
    onUpdateItemAssumptions: (String, String) -> Unit,
    onUpdateItemConfidence: (String, ConfidenceLevel) -> Unit,
    onToggleSaveToMyFoods: (String, Boolean) -> Unit,
    onConfirmAndLog: () -> Unit,
    onConsumeConfirmedNavigationEvent: (Long) -> Unit,
    onConfirmedLogged: () -> Unit,
    onEstimatorOpened: () -> Unit = {},
    onUseNanoFallback: () -> Unit = {},
    onEnterManually: () -> Unit = onNavigateBack,
    onUpdateItemPortion: (String, Double, String, Double) -> Unit = { _, _, _, _ -> },
) {
    val context = LocalContext.current
    val promptFieldState = rememberTextFieldState(initialText = uiState.promptText)
    val currentOnPromptTextChange by rememberUpdatedState(onPromptTextChange)

    SideEffect(Unit) {
        onEstimatorOpened()
    }

    LaunchedEffect(promptFieldState) {
        snapshotFlow { promptFieldState.text.toString() }.collect { text ->
            currentOnPromptTextChange(text)
        }
    }

    SideEffect(uiState.promptText) {
        if (!promptFieldState.text.contentEquals(uiState.promptText)) {
            promptFieldState.setTextAndPlaceCursorAtEnd(uiState.promptText)
        }
    }

    val confirmedEventId = uiState.confirmedNavigationEventId
    if (confirmedEventId != null) {
        SideEffect(confirmedEventId) {
            onConsumeConfirmedNavigationEvent(confirmedEventId)
            onConfirmedLogged()
        }
    }

    val pickVisualMediaLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        onPhotoPicked(uri?.toString())
    }

    val takePictureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture(),
    ) { success ->
        onCameraCaptureResult(success)
    }

    val thumbnailBitmap by rememberSampledThumbnail(uiState.attachedImageUri)

    val launchPickPhoto = {
        pickVisualMediaLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
        )
    }

    val launchTakePhoto = {
        val captureUri = AiEstimatorViewModel.createCaptureImageUri(context)
        onPrepareCameraCapture(captureUri.toString())
        takePictureLauncher.launch(captureUri)
    }

    val breakpoints = rememberWindowBreakpoints()
    val isExpandedTwoPane = breakpoints.isExpandedTwoPane
    val horizontalMargin = breakpoints.horizontalMargin
    val headerSubtitle = remember(uiState.targetDate, uiState.mealSlot) {
        "${formatEstimatorDate(uiState.targetDate)} · ${uiState.mealSlot.displayName}"
    }
    val stagedReviewItemCount = if (uiState.isReviewSheetOpen) 0 else uiState.reviewItems.size

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.surface,
            topBar = {
                TopAppBar(
                    title = {
                        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            Text(
                                text = stringResource(R.string.ai_estimator_title),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = headerSubtitle,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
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
                    actions = {
                        TooltipBox(
                            positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
                                TooltipAnchorPosition.Below,
                            ),
                            tooltip = {
                                PlainTooltip(caretShape = TooltipDefaults.caretShape()) {
                                    Text(stringResource(R.string.settings))
                                }
                            },
                            state = rememberTooltipState(),
                        ) {
                            IconButton(
                                onClick = onOpenSettings,
                                shapes = IconButtonDefaults.shapes(),
                                modifier = Modifier.padding(end = 8.dp),
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_settings),
                                    contentDescription = stringResource(R.string.settings),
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
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        if (!uiState.isAiDisabled) {
                            ActiveEnginePill(
                                apiKeyStatus = uiState.apiKeyStatus,
                                aiPreferences = uiState.aiPreferences,
                                isOnline = uiState.isOnline,
                                nanoAvailability = uiState.nanoAvailability,
                                onDeviceNanoSupported = uiState.onDeviceNanoSupported,
                                isEndpointLocalOrPrivate = uiState.isEndpointLocalOrPrivate,
                                onOpenSettings = onOpenSettings,
                            )
                        }
                        AiDisabledBanner(
                            visible = uiState.isAiDisabled,
                            onDeviceNanoSupported = uiState.onDeviceNanoSupported,
                            onOpenSettings = onOpenSettings,
                            onEnterManually = onEnterManually,
                        )
                        MealSlotSelector(
                            selectedSlot = uiState.mealSlot,
                            onSelectSlot = onSelectMealSlot,
                        )
                        TextField(
                            state = promptFieldState,
                            enabled = !uiState.isAiDisabled,
                            label = { Text(stringResource(R.string.ai_estimator_prompt_label)) },
                            placeholder = { Text(stringResource(R.string.ai_estimator_prompt_placeholder)) },
                            lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 3, maxHeightInLines = 6),
                            shape = TextFieldDefaults.roundedShape,
                            colors = TextFieldDefaults.tonalColors(),
                            keyboardOptions = KeyboardOptions(
                                capitalization = KeyboardCapitalization.Sentences,
                                imeAction = ImeAction.Done,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        EstimateActionSection(
                            canEstimate = uiState.canEstimate,
                            isEstimating = uiState.isEstimating,
                            stagedReviewItemCount = stagedReviewItemCount,
                            onEstimateMeal = onEstimateMeal,
                            onOpenReviewSheet = onOpenReviewSheet,
                        )
                    }

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        PhotoAttachmentSection(
                            attachedImageUri = uiState.attachedImageUri,
                            thumbnailBitmap = thumbnailBitmap,
                            enabled = !uiState.isAiDisabled,
                            onPickPhoto = launchPickPhoto,
                            onTakePhoto = launchTakePhoto,
                            onRemoveImage = onRemoveAttachedImage,
                            modifier = Modifier.widthIn(max = 520.dp),
                        )
                        val fallbackReason = uiState.fallbackReason
                        if (fallbackReason != null && !uiState.isReviewSheetOpen) {
                            AiFallbackNoticeBanner(
                                fallbackReason = fallbackReason,
                                modifier = Modifier.widthIn(max = 520.dp),
                            )
                        }
                        EstimationErrorBanner(
                            error = uiState.estimationError,
                            onDeviceNanoSupported = uiState.onDeviceNanoSupported,
                            onOpenSettings = onOpenSettings,
                            onUseNanoFallback = onUseNanoFallback,
                            onEnterManually = onEnterManually,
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
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        if (!uiState.isAiDisabled) {
                            ActiveEnginePill(
                                apiKeyStatus = uiState.apiKeyStatus,
                                aiPreferences = uiState.aiPreferences,
                                isOnline = uiState.isOnline,
                                nanoAvailability = uiState.nanoAvailability,
                                onDeviceNanoSupported = uiState.onDeviceNanoSupported,
                                isEndpointLocalOrPrivate = uiState.isEndpointLocalOrPrivate,
                                onOpenSettings = onOpenSettings,
                            )
                        }

                        AiDisabledBanner(
                            visible = uiState.isAiDisabled,
                            onDeviceNanoSupported = uiState.onDeviceNanoSupported,
                            onOpenSettings = onOpenSettings,
                            onEnterManually = onEnterManually,
                        )

                        MealSlotSelector(
                            selectedSlot = uiState.mealSlot,
                            onSelectSlot = onSelectMealSlot,
                        )

                        TextField(
                            state = promptFieldState,
                            enabled = !uiState.isAiDisabled,
                            label = { Text(stringResource(R.string.ai_estimator_prompt_label)) },
                            placeholder = { Text(stringResource(R.string.ai_estimator_prompt_placeholder)) },
                            lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 3, maxHeightInLines = 6),
                            shape = TextFieldDefaults.roundedShape,
                            colors = TextFieldDefaults.tonalColors(),
                            keyboardOptions = KeyboardOptions(
                                capitalization = KeyboardCapitalization.Sentences,
                                imeAction = ImeAction.Done,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        )

                        PhotoAttachmentSection(
                            attachedImageUri = uiState.attachedImageUri,
                            thumbnailBitmap = thumbnailBitmap,
                            enabled = !uiState.isAiDisabled,
                            onPickPhoto = launchPickPhoto,
                            onTakePhoto = launchTakePhoto,
                            onRemoveImage = onRemoveAttachedImage,
                        )

                        val fallbackReason = uiState.fallbackReason
                        if (fallbackReason != null && !uiState.isReviewSheetOpen) {
                            AiFallbackNoticeBanner(fallbackReason = fallbackReason)
                        }

                        EstimationErrorBanner(
                            error = uiState.estimationError,
                            onDeviceNanoSupported = uiState.onDeviceNanoSupported,
                            onOpenSettings = onOpenSettings,
                            onUseNanoFallback = onUseNanoFallback,
                            onEnterManually = onEnterManually,
                        )

                        EstimateActionSection(
                            canEstimate = uiState.canEstimate,
                            isEstimating = uiState.isEstimating,
                            stagedReviewItemCount = stagedReviewItemCount,
                            onEstimateMeal = onEstimateMeal,
                            onOpenReviewSheet = onOpenReviewSheet,
                        )

                        Spacer(modifier = Modifier.height(16.dp))
                    }
                }
            }
        }

    if (uiState.isReviewSheetOpen && uiState.reviewItems.isNotEmpty()) {
        AiReviewConfirmSheet(
            targetDate = uiState.targetDate,
            selectedMealSlot = uiState.mealSlot,
            items = uiState.reviewItems,
            isConfirming = uiState.isConfirming,
            confirmError = uiState.confirmError,
            onSelectMealSlot = onSelectMealSlot,
            onToggleIncluded = onToggleItemIncluded,
            onUpdateName = onUpdateItemName,
            onUpdateGrams = onUpdateItemGrams,
            onUpdateNutrition = onUpdateItemNutrition,
            onUpdateAssumptions = onUpdateItemAssumptions,
            onUpdateConfidence = onUpdateItemConfidence,
            onToggleSaveToMyFoods = onToggleSaveToMyFoods,
            onConfirm = onConfirmAndLog,
            onDismiss = onDismissReviewSheet,
            fallbackReason = uiState.fallbackReason,
            onUpdatePortion = onUpdateItemPortion,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ActiveEnginePill(
    apiKeyStatus: ApiKeyStatus,
    aiPreferences: AiPreferences,
    isOnline: Boolean,
    nanoAvailability: NanoAvailabilityState,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    onDeviceNanoSupported: Boolean = true,
    isEndpointLocalOrPrivate: Boolean = false,
) {
    val routingMode = aiPreferences.effectiveRoutingMode(onDeviceNanoSupported)
    val effectiveBaseUrl = aiPreferences.effectiveBaseUrl
    val requiresApiKey = aiPreferences.requiresApiKey
    val activeModelId = aiPreferences.activeModelId
    val modeLabel = when (routingMode) {
        AiRoutingMode.AUTO -> stringResource(R.string.ai_routing_mode_auto)
        AiRoutingMode.BYOK_ONLY -> stringResource(R.string.ai_routing_mode_byok_only)
        AiRoutingMode.NANO_ONLY -> stringResource(R.string.ai_routing_mode_nano_only)
        AiRoutingMode.DISABLED -> stringResource(R.string.ai_routing_mode_disabled)
    }
    val nanoStatusLabel = when (nanoAvailability) {
        NanoAvailabilityState.Checking -> stringResource(R.string.ai_nano_status_checking)
        NanoAvailabilityState.Available -> stringResource(R.string.ai_nano_status_available)
        NanoAvailabilityState.Downloadable -> stringResource(R.string.ai_nano_status_downloadable)
        is NanoAvailabilityState.Downloading -> stringResource(R.string.ai_nano_status_downloading)
        is NanoAvailabilityState.Unavailable -> stringResource(R.string.ai_nano_status_unavailable)
        is NanoAvailabilityState.DownloadFailed -> stringResource(R.string.ai_nano_status_download_failed)
    }

    val isKeyMissing = requiresApiKey && !apiKeyStatus.isConfigured
    val isEndpointMissing = effectiveBaseUrl.isBlank()
    val isNetworkBlocked = !isOnline && !isEndpointLocalOrPrivate

    val isWarningState = when (routingMode) {
        AiRoutingMode.AUTO -> isNetworkBlocked || isKeyMissing || isEndpointMissing
        AiRoutingMode.BYOK_ONLY -> isNetworkBlocked || isKeyMissing || isEndpointMissing
        AiRoutingMode.NANO_ONLY -> nanoAvailability !is NanoAvailabilityState.Available
        AiRoutingMode.DISABLED -> false
    }

    val containerColor = when {
        routingMode == AiRoutingMode.DISABLED -> MaterialTheme.colorScheme.surfaceContainerHighest
        isWarningState -> MaterialTheme.colorScheme.tertiaryContainer
        else -> MaterialTheme.colorScheme.secondaryContainer
    }
    val contentColor = when {
        routingMode == AiRoutingMode.DISABLED -> MaterialTheme.colorScheme.onSurfaceVariant
        isWarningState -> MaterialTheme.colorScheme.onTertiaryContainer
        else -> MaterialTheme.colorScheme.onSecondaryContainer
    }

    val providerName = aiPreferences.providerPreset.displayName
    val modelOrEndpoint = activeModelId.ifBlank { effectiveBaseUrl }
    val configuredTarget = if (modelOrEndpoint.isNotBlank()) {
        "$providerName · $modelOrEndpoint"
    } else {
        providerName
    }

    val subtitleText = when (routingMode) {
        AiRoutingMode.AUTO -> {
            if (!isNetworkBlocked && !isKeyMissing && !isEndpointMissing) {
                if (onDeviceNanoSupported) "$configuredTarget · $nanoStatusLabel" else configuredTarget
            } else {
                val reasonPrefix = when {
                    isNetworkBlocked -> stringResource(R.string.ai_network_offline)
                    isEndpointMissing -> stringResource(R.string.ai_estimator_configure_endpoint)
                    else -> stringResource(R.string.ai_estimator_configure_key)
                }
                if (onDeviceNanoSupported) "$reasonPrefix · $nanoStatusLabel" else reasonPrefix
            }
        }
        AiRoutingMode.BYOK_ONLY -> when {
            isEndpointMissing -> stringResource(R.string.ai_estimator_configure_endpoint)
            isKeyMissing -> stringResource(R.string.ai_estimator_configure_key)
            else -> configuredTarget
        }
        AiRoutingMode.NANO_ONLY -> nanoStatusLabel
        AiRoutingMode.DISABLED -> stringResource(R.string.ai_estimator_disabled_title)
    }

    val needsSettingsTap = (routingMode == AiRoutingMode.BYOK_ONLY || routingMode == AiRoutingMode.AUTO) &&
        (isKeyMissing || isEndpointMissing)

    val pillContent: @Composable () -> Unit = {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    painter = painterResource(
                        if (needsSettingsTap) R.drawable.ic_key else R.drawable.ic_auto_awesome,
                    ),
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = modeLabel,
                    style = MaterialTheme.typography.labelLargeEmphasized,
                    color = contentColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (routingMode != AiRoutingMode.DISABLED) {
                    val showLocal = isEndpointLocalOrPrivate && routingMode != AiRoutingMode.NANO_ONLY
                    val networkIcon = if (showLocal || isOnline) R.drawable.ic_public else R.drawable.ic_warning
                    val networkLabel = when {
                        showLocal -> stringResource(R.string.ai_network_local)
                        isOnline -> stringResource(R.string.ai_network_online)
                        else -> stringResource(R.string.ai_network_offline)
                    }
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surface,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                painter = painterResource(networkIcon),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(12.dp),
                            )
                            Text(
                                text = networkLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = subtitleText,
                    style = MaterialTheme.typography.bodySmall,
                    color = contentColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (aiPreferences.effectiveGoogleSearchGroundingEnabled &&
                    (routingMode == AiRoutingMode.AUTO || routingMode == AiRoutingMode.BYOK_ONLY) &&
                    !isKeyMissing
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surface,
                    ) {
                        Text(
                            text = stringResource(R.string.ai_estimator_grounded_badge),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }
            }
        }
    }

    if (needsSettingsTap) {
        Surface(
            onClick = onOpenSettings,
            shape = MaterialTheme.shapes.large,
            color = containerColor,
            modifier = modifier.fillMaxWidth(),
            content = pillContent,
        )
    } else {
        Surface(
            shape = MaterialTheme.shapes.large,
            color = containerColor,
            modifier = modifier.fillMaxWidth(),
            content = pillContent,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
private fun AiDisabledBanner(
    visible: Boolean,
    onOpenSettings: () -> Unit,
    onEnterManually: () -> Unit,
    modifier: Modifier = Modifier,
    onDeviceNanoSupported: Boolean = true,
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) +
            expandVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
        exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
            shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
        modifier = modifier,
    ) {
        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.tertiaryContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_warning),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.size(20.dp),
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.ai_estimator_disabled_title),
                            style = MaterialTheme.typography.titleSmallEmphasized,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.semantics { heading() },
                        )
                        Text(
                            text = stringResource(
                                if (onDeviceNanoSupported) {
                                    R.string.ai_estimator_disabled_body
                                } else {
                                    R.string.ai_estimator_disabled_body_foss
                                },
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                    }
                }
                val buttonHeight = ButtonDefaults.MinHeight
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilledTonalButton(
                        onClick = onOpenSettings,
                        shapes = ButtonDefaults.shapesFor(buttonHeight),
                        contentPadding = ButtonDefaults.contentPaddingFor(buttonHeight),
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_settings),
                            contentDescription = null,
                            modifier = Modifier.size(ButtonDefaults.iconSizeFor(buttonHeight)),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.ai_estimator_open_settings),
                            style = ButtonDefaults.textStyleFor(buttonHeight),
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                    OutlinedButton(
                        onClick = onEnterManually,
                        shapes = ButtonDefaults.shapesFor(buttonHeight),
                        contentPadding = ButtonDefaults.contentPaddingFor(buttonHeight),
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_edit),
                            contentDescription = null,
                            modifier = Modifier.size(ButtonDefaults.iconSizeFor(buttonHeight)),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.ai_estimator_enter_manually_cta),
                            style = ButtonDefaults.textStyleFor(buttonHeight),
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PhotoAttachmentSection(
    attachedImageUri: String?,
    thumbnailBitmap: ImageBitmap?,
    enabled: Boolean,
    onPickPhoto: () -> Unit,
    onTakePhoto: () -> Unit,
    onRemoveImage: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.ai_estimator_photo_heading),
                style = MaterialTheme.typography.titleSmallEmphasized,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.semantics { heading() },
            )

            AnimatedVisibility(
                visible = !attachedImageUri.isNullOrBlank(),
                enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) +
                    expandVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
                    shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(172.dp),
                ) {
                    if (thumbnailBitmap != null) {
                        Image(
                            bitmap = thumbnailBitmap,
                            contentDescription = stringResource(R.string.ai_estimator_photo_cd),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(MaterialTheme.shapes.medium),
                        )
                    } else {
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                ContainedLoadingIndicator()
                            }
                        }
                    }

                    FilledTonalIconButton(
                        onClick = onRemoveImage,
                        enabled = enabled,
                        shapes = IconButtonDefaults.shapes(),
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_close),
                            contentDescription = stringResource(R.string.ai_estimator_remove_photo),
                        )
                    }
                }
            }

            val buttonHeight = ButtonDefaults.MinHeight
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = onPickPhoto,
                    enabled = enabled,
                    shapes = ButtonDefaults.shapesFor(buttonHeight),
                    contentPadding = ButtonDefaults.contentPaddingFor(buttonHeight),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_photo_library),
                        contentDescription = null,
                        modifier = Modifier.size(ButtonDefaults.iconSizeFor(buttonHeight)),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.ai_estimator_pick_photo),
                        style = ButtonDefaults.textStyleFor(buttonHeight),
                        maxLines = 1,
                        softWrap = false,
                    )
                }

                OutlinedButton(
                    onClick = onTakePhoto,
                    enabled = enabled,
                    shapes = ButtonDefaults.shapesFor(buttonHeight),
                    contentPadding = ButtonDefaults.contentPaddingFor(buttonHeight),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_photo_camera),
                        contentDescription = null,
                        modifier = Modifier.size(ButtonDefaults.iconSizeFor(buttonHeight)),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.ai_estimator_take_photo),
                        style = ButtonDefaults.textStyleFor(buttonHeight),
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
private fun EstimationErrorBanner(
    error: AiEstimatorError?,
    onOpenSettings: () -> Unit,
    onUseNanoFallback: () -> Unit,
    onEnterManually: () -> Unit,
    modifier: Modifier = Modifier,
    onDeviceNanoSupported: Boolean = true,
) {
    AnimatedVisibility(
        visible = error != null,
        enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) +
            expandVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
        exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
            shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
        modifier = modifier,
    ) {
        val currentError = error ?: return@AnimatedVisibility
        val showSettingsAction = currentError.requiresSettingsAction
        val showNanoFallbackAction =
            onDeviceNanoSupported &&
                currentError is AiEstimatorError.Unauthorized &&
                currentError.canFallbackToNano
        val showManualEntryAction =
            currentError is AiEstimatorError.Unauthorized || currentError.suggestManualEntry

        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.errorContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_warning),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = currentError.message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.weight(1f),
                    )
                }
                if (showSettingsAction || showNanoFallbackAction || showManualEntryAction) {
                    val buttonHeight = ButtonDefaults.MinHeight
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (showNanoFallbackAction) {
                            Button(
                                onClick = onUseNanoFallback,
                                shapes = ButtonDefaults.shapesFor(buttonHeight),
                                contentPadding = ButtonDefaults.contentPaddingFor(buttonHeight),
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_auto_awesome),
                                    contentDescription = null,
                                    modifier = Modifier.size(ButtonDefaults.iconSizeFor(buttonHeight)),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.ai_estimator_use_nano_cta),
                                    style = ButtonDefaults.textStyleFor(buttonHeight),
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                        if (showSettingsAction) {
                            FilledTonalButton(
                                onClick = onOpenSettings,
                                shapes = ButtonDefaults.shapesFor(buttonHeight),
                                contentPadding = ButtonDefaults.contentPaddingFor(buttonHeight),
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_settings),
                                    contentDescription = null,
                                    modifier = Modifier.size(ButtonDefaults.iconSizeFor(buttonHeight)),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.ai_estimator_open_settings),
                                    style = ButtonDefaults.textStyleFor(buttonHeight),
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                        if (showManualEntryAction) {
                            OutlinedButton(
                                onClick = onEnterManually,
                                shapes = ButtonDefaults.shapesFor(buttonHeight),
                                contentPadding = ButtonDefaults.contentPaddingFor(buttonHeight),
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_edit),
                                    contentDescription = null,
                                    modifier = Modifier.size(ButtonDefaults.iconSizeFor(buttonHeight)),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.ai_estimator_enter_manually_cta),
                                    style = ButtonDefaults.textStyleFor(buttonHeight),
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun EstimateActionSection(
    canEstimate: Boolean,
    isEstimating: Boolean,
    stagedReviewItemCount: Int,
    onEstimateMeal: () -> Unit,
    onOpenReviewSheet: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val primaryHeight = ButtonDefaults.MediumContainerHeight
        Button(
            onClick = onEstimateMeal,
            enabled = canEstimate,
            shapes = ButtonDefaults.shapesFor(primaryHeight),
            contentPadding = ButtonDefaults.contentPaddingFor(primaryHeight),
            modifier = Modifier
                .fillMaxWidth()
                .height(primaryHeight),
        ) {
            if (isEstimating) {
                ContainedLoadingIndicator(
                    modifier = Modifier.size(24.dp),
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = stringResource(R.string.ai_estimator_estimating),
                    style = ButtonDefaults.textStyleFor(primaryHeight),
                    maxLines = 1,
                    softWrap = false,
                )
            } else {
                Icon(
                    painter = painterResource(R.drawable.ic_auto_awesome),
                    contentDescription = null,
                    modifier = Modifier.size(ButtonDefaults.iconSizeFor(primaryHeight)),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.ai_estimator_estimate_cta),
                    style = ButtonDefaults.textStyleFor(primaryHeight),
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }

        if (stagedReviewItemCount > 0) {
            val secondaryHeight = ButtonDefaults.MinHeight
            FilledTonalButton(
                onClick = onOpenReviewSheet,
                shapes = ButtonDefaults.shapesFor(secondaryHeight),
                contentPadding = ButtonDefaults.contentPaddingFor(secondaryHeight),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
            ) {
                Text(
                    text = stringResource(
                        R.string.ai_estimator_review_staged_cta,
                        stagedReviewItemCount,
                    ),
                    style = ButtonDefaults.textStyleFor(secondaryHeight),
                )
            }
        }
    }
}

@Composable
private fun rememberSampledThumbnail(uriString: String?): androidx.compose.runtime.State<ImageBitmap?> {
    val context = LocalContext.current
    return produceState<ImageBitmap?>(initialValue = null, key1 = uriString) {
        if (uriString.isNullOrBlank()) {
            value = null
            return@produceState
        }
        value = withContext(Dispatchers.IO) {
            decodeSampledThumbnail(context.applicationContext, uriString, maxEdgePx = 512)
        }
    }
}

private fun decodeSampledThumbnail(
    context: android.content.Context,
    uriString: String,
    maxEdgePx: Int,
): ImageBitmap? {
    return runCatching {
        val uri = uriString.toUri()
        val resolver = context.contentResolver

        val orientation = resolver.openInputStream(uri)?.use { stream ->
            runCatching {
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL,
                )
            }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        } ?: ExifInterface.ORIENTATION_NORMAL

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, bounds)
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sampleSize = 1
        val longest = max(bounds.outWidth, bounds.outHeight)
        while ((longest / (sampleSize * 2)) >= maxEdgePx) {
            sampleSize *= 2
        }

        val decodeOptions = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = resolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOptions)
        } ?: return null

        val rotated = rotateBitmapIfNeeded(decoded, orientation)
        if (rotated !== decoded && !decoded.isRecycled) {
            decoded.recycle()
        }
        rotated.asImageBitmap()
    }.getOrNull()
}

private fun rotateBitmapIfNeeded(bitmap: Bitmap, orientation: Int): Bitmap {
    val matrix = Matrix()
    when (orientation) {
        ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
        ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
        ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
        ExifInterface.ORIENTATION_TRANSPOSE -> {
            matrix.postRotate(90f)
            matrix.postScale(-1f, 1f)
        }
        ExifInterface.ORIENTATION_TRANSVERSE -> {
            matrix.postRotate(270f)
            matrix.postScale(-1f, 1f)
        }
        else -> return bitmap
    }
    return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
}

@Preview(name = "Phone Light", device = Devices.PHONE, showBackground = true)
@Preview(name = "Phone Dark", device = Devices.PHONE, uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true)
@Preview(name = "Foldable Light", device = Devices.FOLDABLE, showBackground = true)
@Preview(name = "Foldable Dark", device = Devices.FOLDABLE, uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true)
@Preview(name = "Tablet Light", device = Devices.TABLET, showBackground = true)
@Preview(name = "Tablet Dark", device = Devices.TABLET, uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true)
@Preview(name = "Desktop Light", device = Devices.DESKTOP, showBackground = true)
@Preview(name = "Desktop Dark", device = Devices.DESKTOP, uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true)
private annotation class EstimatorFormFactorPreviews

@EstimatorFormFactorPreviews
@Composable
private fun AiEstimatorScreenFormFactorPreview() {
    KcalioTheme(dynamicColor = false) {
        AiEstimatorScreen(
            uiState = AiEstimatorUiState(
                targetDate = LocalDate.of(2026, 12, 28),
                mealSlot = MealSlot.LUNCH,
                promptText = "Grilled salmon bowl with brown rice and avocado",
                apiKeyStatus = ApiKeyStatus(isConfigured = true, maskedPreview = "••••4821"),
                aiPreferences = AiPreferences(googleSearchGroundingEnabled = true),
                isOnline = true,
                nanoAvailability = NanoAvailabilityState.Available,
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

@Preview(name = "AI Estimator Expanded Dark", widthDp = 960, heightDp = 640, showBackground = true)
@Composable
private fun AiEstimatorScreenExpandedDarkPreview() {
    KcalioTheme(darkTheme = true, dynamicColor = false) {
        AiEstimatorScreen(
            uiState = AiEstimatorUiState(
                targetDate = LocalDate.of(2026, 12, 28),
                mealSlot = MealSlot.DINNER,
                apiKeyStatus = ApiKeyStatus(isConfigured = true, maskedPreview = "••••4821"),
                isOnline = true,
                nanoAvailability = NanoAvailabilityState.Available,
                estimationError = AiEstimatorError.Unauthorized(
                    message = "Your Gemini API key was rejected (HTTP 401).",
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
        )
    }
}

@Preview(name = "AI Estimator Disabled Light", widthDp = 412, showBackground = true)
@Composable
private fun AiEstimatorScreenDisabledPreview() {
    KcalioTheme(darkTheme = false, dynamicColor = false) {
        AiEstimatorScreen(
            uiState = AiEstimatorUiState(
                targetDate = LocalDate.of(2026, 12, 28),
                mealSlot = MealSlot.BREAKFAST,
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