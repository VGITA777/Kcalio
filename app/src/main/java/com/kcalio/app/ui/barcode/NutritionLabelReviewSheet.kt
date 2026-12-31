package com.kcalio.app.ui.barcode

import android.content.res.Configuration
import android.graphics.Bitmap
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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.computedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.kcalio.app.R
import com.kcalio.app.domain.model.BarcodeNormalizer
import com.kcalio.app.domain.model.FieldParseConfidence
import com.kcalio.app.domain.model.MealSlot
import com.kcalio.app.domain.model.NutritionLabelBasis
import com.kcalio.app.domain.model.PortionUnitNormalizer
import com.kcalio.app.domain.model.ScannerLaunchMode
import com.kcalio.app.domain.model.StandardPortionUnit
import com.kcalio.app.ui.components.PresetUnitSelectorTray
import com.kcalio.app.ui.components.SharedInputTransformations
import com.kcalio.app.ui.components.UnitFieldTrigger
import com.kcalio.app.ui.diary.MealSlotSelector
import com.kcalio.app.ui.diary.formatInputNumber
import com.kcalio.app.ui.diary.parseNonNegativeDecimal
import com.kcalio.app.ui.diary.parsePositiveDecimal
import com.kcalio.app.ui.theme.DataNumeralMediumStyle
import com.kcalio.app.ui.theme.DataNumeralSmallStyle
import com.kcalio.app.ui.theme.KcalioTheme
import kotlin.math.roundToInt

private const val LABEL_CUSTOM_UNIT_SENTINEL = "__custom__"
private val LABEL_COMMON_UNITS = listOf(
    "serving",
    "piece",
    "slice",
    "cup",
    "bowl",
    "tbsp",
    "tsp",
    "scoop",
    "pack",
)
private val LABEL_WEIGHT_VOLUME_UNITS = listOf("g", "oz", "ml")
private val LABEL_ALL_PRESET_UNITS = LABEL_COMMON_UNITS + LABEL_WEIGHT_VOLUME_UNITS

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun NutritionLabelReviewSheet(
    draft: LabelReviewDraft,
    launchMode: ScannerLaunchMode,
    selectedMealSlot: MealSlot,
    isAiEnabled: Boolean,
    isConfirming: Boolean,
    confirmError: String?,
    onSelectMealSlot: (MealSlot) -> Unit,
    onRetake: () -> Unit,
    onAdjustCrop: () -> Unit = {},
    onEnhanceWithAi: () -> Unit,
    onOpenSettings: () -> Unit,
    onConfirmOrApply: (
        name: String,
        brand: String,
        basis: NutritionLabelBasis,
        kcal: Double,
        proteinG: Double,
        carbsG: Double,
        fatG: Double,
        servingQuantity: Double?,
        servingUnit: String?,
        servingGrams: Double?,
        mealSlot: MealSlot,
        notes: String,
        barcode: String?,
    ) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        contentWindowInsets = { WindowInsets(0) },
    ) {
        NutritionLabelReviewContent(
            draft = draft,
            launchMode = launchMode,
            selectedMealSlot = selectedMealSlot,
            isAiEnabled = isAiEnabled,
            isConfirming = isConfirming,
            confirmError = confirmError,
            onSelectMealSlot = onSelectMealSlot,
            onRetake = onRetake,
            onAdjustCrop = onAdjustCrop,
            onEnhanceWithAi = onEnhanceWithAi,
            onOpenSettings = onOpenSettings,
            onConfirmOrApply = onConfirmOrApply,
            onDismiss = onDismiss,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
internal fun NutritionLabelReviewContent(
    draft: LabelReviewDraft,
    launchMode: ScannerLaunchMode,
    selectedMealSlot: MealSlot,
    isAiEnabled: Boolean,
    isConfirming: Boolean,
    confirmError: String?,
    onSelectMealSlot: (MealSlot) -> Unit,
    onRetake: () -> Unit,
    onAdjustCrop: () -> Unit = {},
    onEnhanceWithAi: () -> Unit,
    onOpenSettings: () -> Unit,
    onConfirmOrApply: (
        name: String,
        brand: String,
        basis: NutritionLabelBasis,
        kcal: Double,
        proteinG: Double,
        carbsG: Double,
        fatG: Double,
        servingQuantity: Double?,
        servingUnit: String?,
        servingGrams: Double?,
        mealSlot: MealSlot,
        notes: String,
        barcode: String?,
    ) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    cancelButtonLabel: String? = null,
) {
    val initialUnitNorm = remember(draft.servingUnit) {
        PortionUnitNormalizer.normalizeUnitLabel(draft.servingUnit)
            .ifBlank { StandardPortionUnit.SERVING.singular }
    }
    val initialUnitIsPreset = initialUnitNorm in LABEL_ALL_PRESET_UNITS

    var basis by rememberSaveable { mutableStateOf(draft.basis) }
    var unitPreset by rememberSaveable {
        mutableStateOf(if (initialUnitIsPreset) initialUnitNorm else LABEL_CUSTOM_UNIT_SENTINEL)
    }
    var unitTrayExpanded by rememberSaveable { mutableStateOf(false) }
    var showRawOcr by rememberSaveable { mutableStateOf(false) }
    var validationError by rememberSaveable { mutableStateOf<String?>(null) }

    val nameState = rememberTextFieldState(initialText = draft.name)
    val brandState = rememberTextFieldState(initialText = draft.brand)
    val kcalState = rememberTextFieldState(initialText = draft.kcalText)
    val proteinState = rememberTextFieldState(initialText = draft.proteinText)
    val carbsState = rememberTextFieldState(initialText = draft.carbsText)
    val fatState = rememberTextFieldState(initialText = draft.fatText)
    val servingQtyState = rememberTextFieldState(
        initialText = draft.servingQuantityText.ifBlank { "1" },
    )
    val customUnitState = rememberTextFieldState(
        initialText = if (initialUnitIsPreset) "" else initialUnitNorm,
    )
    val gramsPerUnitState = rememberTextFieldState(initialText = draft.servingGramsText)
    val notesState = rememberTextFieldState()

    var lastAppliedAiRevision by rememberSaveable { mutableStateOf(draft.aiAppliedRevision) }
    LaunchedEffect(draft.aiAppliedRevision) {
        if (draft.aiAppliedRevision > lastAppliedAiRevision) {
            if (draft.name.isNotBlank() && nameState.text.isBlank()) {
                nameState.setTextAndPlaceCursorAtEnd(draft.name)
            }
            if (draft.brand.isNotBlank() && brandState.text.isBlank()) {
                brandState.setTextAndPlaceCursorAtEnd(draft.brand)
            }
            basis = draft.basis
            kcalState.setTextAndPlaceCursorAtEnd(draft.kcalText)
            proteinState.setTextAndPlaceCursorAtEnd(draft.proteinText)
            carbsState.setTextAndPlaceCursorAtEnd(draft.carbsText)
            fatState.setTextAndPlaceCursorAtEnd(draft.fatText)
            servingQtyState.setTextAndPlaceCursorAtEnd(draft.servingQuantityText.ifBlank { "1" })
            val normUnit = PortionUnitNormalizer.normalizeUnitLabel(draft.servingUnit)
                .ifBlank { StandardPortionUnit.SERVING.singular }
            if (normUnit in LABEL_ALL_PRESET_UNITS) {
                unitPreset = normUnit
                customUnitState.setTextAndPlaceCursorAtEnd("")
            } else {
                unitPreset = LABEL_CUSTOM_UNIT_SENTINEL
                customUnitState.setTextAndPlaceCursorAtEnd(normUnit)
            }
            gramsPerUnitState.setTextAndPlaceCursorAtEnd(draft.servingGramsText)
            validationError = null
            lastAppliedAiRevision = draft.aiAppliedRevision
        }
    }

    val resolvedUnitState = remember(unitPreset, customUnitState) {
        computedStateOf {
            if (unitPreset == LABEL_CUSTOM_UNIT_SENTINEL) {
                PortionUnitNormalizer.normalizeUnitLabel(customUnitState.text.toString())
            } else {
                unitPreset
            }
        }
    }
    val unitIsGram by remember(unitPreset, customUnitState) {
        computedStateOf { PortionUnitNormalizer.isGramUnit(resolvedUnitState.value) }
    }

    val totalServingGramsState = remember(unitIsGram, servingQtyState, gramsPerUnitState) {
        computedStateOf {
            val qty = parsePositiveDecimal(servingQtyState.text.toString()) ?: return@computedStateOf null
            val gpu = if (unitIsGram) 1.0 else parsePositiveDecimal(gramsPerUnitState.text.toString())
            if (gpu == null || gpu < 0.1) return@computedStateOf null
            val total = qty * gpu
            total.takeIf { it.isFinite() && it >= 0.1 && it <= 1_000_000_000.0 }
        }
    }

    val per100gPreviewState = remember(
        basis,
        kcalState,
        proteinState,
        carbsState,
        fatState,
        totalServingGramsState,
    ) {
        computedStateOf {
            if (basis != NutritionLabelBasis.PER_SERVING) return@computedStateOf null
            val servingGrams = totalServingGramsState.value ?: return@computedStateOf null
            val kcal = parseNonNegativeDecimal(kcalState.text.toString()) ?: return@computedStateOf null
            val p = parseNonNegativeDecimal(proteinState.text.toString().ifBlank { "0" }) ?: 0.0
            val c = parseNonNegativeDecimal(carbsState.text.toString().ifBlank { "0" }) ?: 0.0
            val f = parseNonNegativeDecimal(fatState.text.toString().ifBlank { "0" }) ?: 0.0
            val scale = 100.0 / servingGrams
            Triple(
                (kcal * scale).roundToInt(),
                Triple(p * scale, c * scale, f * scale),
                servingGrams,
            )
        }
    }

    val baseFieldColors = TextFieldDefaults.tonalColors()
    val lowestContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest
    val fieldColors = remember(baseFieldColors, lowestContainerColor) {
        baseFieldColors.copy(
            focusedContainerColor = lowestContainerColor,
            unfocusedContainerColor = lowestContainerColor,
        )
    }

    val switchBasis: (NutritionLabelBasis) -> Unit = { targetBasis ->
        if (basis != targetBasis) {
            val servingGrams = totalServingGramsState.value
            if (servingGrams != null && servingGrams >= 0.1) {
                val factor = if (targetBasis == NutritionLabelBasis.PER_100G) {
                    100.0 / servingGrams
                } else {
                    servingGrams / 100.0
                }
                scaleFieldValue(kcalState, factor)
                scaleFieldValue(proteinState, factor)
                scaleFieldValue(carbsState, factor)
                scaleFieldValue(fatState, factor)
            }
            basis = targetBasis
            validationError = null
        }
    }

    val activePreviewBitmap = draft.previewBitmap?.takeIf { !it.isRecycled }
    val previewImageBitmap = remember(activePreviewBitmap) {
        activePreviewBitmap?.let { bmp ->
            runCatching {
                if (!bmp.isRecycled) bmp.asImageBitmap() else null
            }.getOrNull()
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .imePadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 420.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // Header
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (!draft.barcode.isNullOrBlank() || draft.isAiEnhanced) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (!draft.barcode.isNullOrBlank()) {
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                ) {
                                    Text(
                                        text = BarcodeNormalizer.formatForDisplay(draft.barcode),
                                        style = DataNumeralSmallStyle,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    )
                                }
                            }
                            if (draft.isAiEnhanced) {
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                ) {
                                    Text(
                                        text = stringResource(R.string.label_review_ai_enhanced_badge),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    )
                                }
                            }
                        }
                    }

                    Text(
                        text = stringResource(R.string.label_review_title),
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.semantics { heading() },
                    )
                    Text(
                        text = stringResource(R.string.label_review_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                // Thumbnail + Retake + conditional Enhance with AI
                if (previewImageBitmap != null || isAiEnabled) {
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            if (previewImageBitmap != null && activePreviewBitmap != null) {
                                Image(
                                    bitmap = previewImageBitmap,
                                    contentDescription = stringResource(R.string.label_review_thumbnail_cd),
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(width = 64.dp, height = 84.dp)
                                        .clip(MaterialTheme.shapes.medium),
                                )
                            }
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                val actionHeight = ButtonDefaults.MinHeight
                                val canAdjustCrop = (draft.sourceBitmap ?: draft.previewBitmap)
                                    ?.let { !it.isRecycled } == true
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    OutlinedButton(
                                        onClick = onRetake,
                                        enabled = !isConfirming && !draft.isAiEnhancing,
                                        shapes = ButtonDefaults.shapesFor(actionHeight),
                                        contentPadding = ButtonDefaults.ContentPadding,
                                        modifier = Modifier
                                            .weight(1f)
                                            .defaultMinSize(minHeight = 48.dp),
                                    ) {
                                        Icon(
                                            painter = painterResource(R.drawable.ic_photo_camera),
                                            contentDescription = null,
                                            modifier = Modifier.size(ButtonDefaults.iconSizeFor(actionHeight)),
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = stringResource(R.string.label_review_retake),
                                            style = ButtonDefaults.textStyleFor(actionHeight),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    if (canAdjustCrop) {
                                        OutlinedButton(
                                            onClick = onAdjustCrop,
                                            enabled = !isConfirming && !draft.isAiEnhancing,
                                            shapes = ButtonDefaults.shapesFor(actionHeight),
                                            contentPadding = ButtonDefaults.ContentPadding,
                                            modifier = Modifier
                                                .weight(1f)
                                                .defaultMinSize(minHeight = 48.dp),
                                        ) {
                                            Icon(
                                                painter = painterResource(R.drawable.ic_crop),
                                                contentDescription = null,
                                                modifier = Modifier.size(ButtonDefaults.iconSizeFor(actionHeight)),
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                text = stringResource(R.string.label_review_adjust_crop),
                                                style = ButtonDefaults.textStyleFor(actionHeight),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                                if (isAiEnabled && activePreviewBitmap != null) {
                                    val hasMissingOrUncertain =
                                        draft.atwaterMismatchWarning != null ||
                                            draft.kcalConfidence == FieldParseConfidence.MISSING ||
                                            draft.kcalConfidence == FieldParseConfidence.LOW ||
                                            draft.proteinConfidence == FieldParseConfidence.MISSING ||
                                            draft.carbsConfidence == FieldParseConfidence.MISSING ||
                                            draft.fatConfidence == FieldParseConfidence.MISSING
                                    FilledTonalButton(
                                        onClick = onEnhanceWithAi,
                                        enabled = !isConfirming && !draft.isAiEnhancing,
                                        shapes = ButtonDefaults.shapesFor(actionHeight),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .defaultMinSize(minHeight = 48.dp),
                                    ) {
                                        if (draft.isAiEnhancing) {
                                            LoadingIndicator(
                                                modifier = Modifier.size(18.dp),
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                text = stringResource(R.string.label_review_enhancing_ai),
                                                style = ButtonDefaults.textStyleFor(actionHeight),
                                                maxLines = 1,
                                            )
                                        } else {
                                            Icon(
                                                painter = painterResource(R.drawable.ic_auto_awesome),
                                                contentDescription = null,
                                                modifier = Modifier.size(ButtonDefaults.iconSizeFor(actionHeight)),
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                text = stringResource(R.string.label_review_enhance_ai),
                                                style = ButtonDefaults.textStyleFor(actionHeight),
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                    if (hasMissingOrUncertain && !draft.isAiEnhanced && !draft.isAiEnhancing) {
                                        Text(
                                            text = stringResource(R.string.label_review_enhance_ai_hint),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // AI Enhance error banner
                AnimatedVisibility(
                    visible = draft.aiEnhanceError != null,
                    enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) +
                        expandVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                    exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
                        shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                ) {
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_warning),
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                    modifier = Modifier
                                        .size(18.dp)
                                        .semantics { hideFromAccessibility() },
                                )
                                Text(
                                    text = draft.aiEnhanceError.orEmpty(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                                )
                            }
                            if (draft.aiEnhanceRequiresSettings) {
                                OutlinedButton(
                                    onClick = onOpenSettings,
                                    shapes = ButtonDefaults.shapesFor(ButtonDefaults.ExtraSmallContainerHeight),
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                                ) {
                                    Text(stringResource(R.string.ai_estimator_open_settings))
                                }
                            }
                        }
                    }
                }

                // Atwater mismatch warning banner
                AnimatedVisibility(
                    visible = !draft.atwaterMismatchWarning.isNullOrBlank(),
                    enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) +
                        expandVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                    exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
                        shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                ) {
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_warning),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier
                                    .size(20.dp)
                                    .semantics { hideFromAccessibility() },
                            )
                            Text(
                                text = draft.atwaterMismatchWarning.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                            )
                        }
                    }
                }

                // Connected basis ToggleButton group: Per serving | Per 100g
                val toggleColors = ToggleButtonDefaults.colors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    checkedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                    checkedContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
                ) {
                    ToggleButton(
                        checked = basis == NutritionLabelBasis.PER_SERVING,
                        onCheckedChange = { if (it) switchBasis(NutritionLabelBasis.PER_SERVING) },
                        shapes = ButtonGroupDefaults.connectedLeadingButtonShapes(),
                        colors = toggleColors,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .semantics { role = Role.RadioButton },
                    ) {
                        Text(
                            text = stringResource(R.string.label_review_basis_per_serving),
                            style = if (basis == NutritionLabelBasis.PER_SERVING) {
                                MaterialTheme.typography.labelLargeEmphasized
                            } else {
                                MaterialTheme.typography.labelLarge
                            },
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                    ToggleButton(
                        checked = basis == NutritionLabelBasis.PER_100G,
                        onCheckedChange = { if (it) switchBasis(NutritionLabelBasis.PER_100G) },
                        shapes = ButtonGroupDefaults.connectedTrailingButtonShapes(),
                        colors = toggleColors,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .semantics { role = Role.RadioButton },
                    ) {
                        Text(
                            text = stringResource(R.string.label_review_basis_per_100g),
                            style = if (basis == NutritionLabelBasis.PER_100G) {
                                MaterialTheme.typography.labelLargeEmphasized
                            } else {
                                MaterialTheme.typography.labelLarge
                            },
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }

                TextField(
                    state = nameState,
                    label = { Text(stringResource(R.string.label_review_name_label)) },
                    placeholder = { Text(stringResource(R.string.label_review_name_placeholder)) },
                    lineLimits = TextFieldLineLimits.SingleLine,
                    shape = TextFieldDefaults.roundedShape,
                    colors = fieldColors,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Sentences,
                        imeAction = ImeAction.Next,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )

                TextField(
                    state = brandState,
                    label = { Text(stringResource(R.string.label_review_brand_label)) },
                    lineLimits = TextFieldLineLimits.SingleLine,
                    shape = TextFieldDefaults.roundedShape,
                    colors = fieldColors,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Words,
                        imeAction = ImeAction.Next,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )

                NutritionFieldWithConfidence(
                    state = kcalState,
                    label = stringResource(R.string.label_review_kcal_label),
                    confidence = draft.kcalConfidence,
                    colors = fieldColors,
                    imeAction = ImeAction.Next,
                    modifier = Modifier.fillMaxWidth(),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    NutritionFieldWithConfidence(
                        state = proteinState,
                        label = stringResource(R.string.label_review_protein_label),
                        confidence = draft.proteinConfidence,
                        colors = fieldColors,
                        imeAction = ImeAction.Next,
                        modifier = Modifier.weight(1f),
                    )
                    NutritionFieldWithConfidence(
                        state = carbsState,
                        label = stringResource(R.string.label_review_carbs_label),
                        confidence = draft.carbsConfidence,
                        colors = fieldColors,
                        imeAction = ImeAction.Next,
                        modifier = Modifier.weight(1f),
                    )
                    NutritionFieldWithConfidence(
                        state = fatState,
                        label = stringResource(R.string.label_review_fat_label),
                        confidence = draft.fatConfidence,
                        colors = fieldColors,
                        imeAction = ImeAction.Next,
                        modifier = Modifier.weight(1f),
                    )
                }

                // Live normalized per-100g preview in Per serving mode
                AnimatedVisibility(
                    visible = basis == NutritionLabelBasis.PER_SERVING,
                    enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) +
                        expandVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                    exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
                        shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                ) {
                    val preview = per100gPreviewState.value
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = "Normalized per 100g",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (preview != null) {
                                val (kcal100, macros, servingG) = preview
                                val (p100, c100, f100) = macros
                                Text(
                                    text = "$kcal100 kcal · P ${formatInputNumber(p100)}g · C ${formatInputNumber(c100)}g · F ${formatInputNumber(f100)}g",
                                    style = DataNumeralMediumStyle,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = "From ${formatInputNumber(servingG)}g serving",
                                    style = DataNumeralSmallStyle,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            } else {
                                Text(
                                    text = "Enter calories and serving weight below to compute per-100g values.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }

                // Serving Unit / Quantity / Grams controls
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.label_review_serving_heading),
                        style = MaterialTheme.typography.titleSmallEmphasized,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.semantics { heading() },
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextField(
                            state = servingQtyState,
                            label = { Text(stringResource(R.string.label_review_serving_qty)) },
                            textStyle = DataNumeralMediumStyle,
                            inputTransformation = SharedInputTransformations.Decimal9,
                            lineLimits = TextFieldLineLimits.SingleLine,
                            shape = TextFieldDefaults.roundedShape,
                            colors = fieldColors,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Decimal,
                                imeAction = ImeAction.Next,
                            ),
                            modifier = Modifier.weight(0.85f),
                        )

                        UnitFieldTrigger(
                            selectedUnitLabel = resolvedUnitState.value.ifBlank {
                                stringResource(R.string.unit_option_custom)
                            },
                            expanded = unitTrayExpanded,
                            onClick = { unitTrayExpanded = !unitTrayExpanded },
                            caption = stringResource(R.string.label_review_serving_unit),
                            modifier = Modifier.weight(1.15f),
                        )
                    }

                    PresetUnitSelectorTray(
                        expanded = unitTrayExpanded,
                        selectedUnitKey = unitPreset,
                        commonUnits = LABEL_COMMON_UNITS,
                        weightVolumeUnits = LABEL_WEIGHT_VOLUME_UNITS,
                        customUnitKey = LABEL_CUSTOM_UNIT_SENTINEL,
                        onSelectUnit = { preset ->
                            unitPreset = preset
                            unitTrayExpanded = false
                            when (preset) {
                                "g" -> {
                                    gramsPerUnitState.setTextAndPlaceCursorAtEnd("1")
                                }
                                "oz" -> {
                                    if (gramsPerUnitState.text.isBlank()) {
                                        gramsPerUnitState.setTextAndPlaceCursorAtEnd("28.35")
                                    }
                                }
                            }
                            validationError = null
                        },
                    )

                    AnimatedVisibility(
                        visible = unitPreset == LABEL_CUSTOM_UNIT_SENTINEL,
                        enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) +
                            expandVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                        exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
                            shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                    ) {
                        TextField(
                            state = customUnitState,
                            label = { Text(stringResource(R.string.label_review_serving_custom_unit)) },
                            lineLimits = TextFieldLineLimits.SingleLine,
                            shape = TextFieldDefaults.roundedShape,
                            colors = fieldColors,
                            keyboardOptions = KeyboardOptions(
                                capitalization = KeyboardCapitalization.None,
                                imeAction = ImeAction.Next,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    AnimatedVisibility(
                        visible = !unitIsGram,
                        enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) +
                            expandVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                        exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
                            shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                    ) {
                        val displayUnit = resolvedUnitState.value.ifBlank { "serving" }
                        TextField(
                            state = gramsPerUnitState,
                            label = {
                                Text(
                                    text = if (basis == NutritionLabelBasis.PER_SERVING) {
                                        stringResource(R.string.label_review_serving_grams_per_unit, displayUnit)
                                    } else {
                                        stringResource(R.string.label_review_serving_grams_optional)
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            inputTransformation = SharedInputTransformations.Decimal9,
                            lineLimits = TextFieldLineLimits.SingleLine,
                            shape = TextFieldDefaults.roundedShape,
                            colors = fieldColors,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Decimal,
                                imeAction = ImeAction.Next,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                if (launchMode == ScannerLaunchMode.LOG_FOOD) {
                    MealSlotSelector(
                        selectedSlot = selectedMealSlot,
                        onSelectSlot = onSelectMealSlot,
                    )

                    TextField(
                        state = notesState,
                        label = { Text(stringResource(R.string.portion_note_label)) },
                        placeholder = { Text(stringResource(R.string.portion_note_placeholder)) },
                        lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 2),
                        shape = TextFieldDefaults.roundedShape,
                        colors = fieldColors,
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.Sentences,
                            imeAction = ImeAction.Done,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                // Collapsible Raw OCR text inspector
                if (draft.rawOcrText.isNotBlank()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        TextButton(
                            onClick = { showRawOcr = !showRawOcr },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_description),
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(
                                    if (showRawOcr) {
                                        R.string.label_review_raw_ocr_hide
                                    } else {
                                        R.string.label_review_raw_ocr_show
                                    },
                                ),
                            )
                        }
                        AnimatedVisibility(
                            visible = showRawOcr,
                            enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) +
                                expandVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                            exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
                                shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                        ) {
                            Surface(
                                shape = MaterialTheme.shapes.large,
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = draft.rawOcrText,
                                    style = DataNumeralSmallStyle,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(12.dp),
                                )
                            }
                        }
                    }
                }

                val displayError = validationError ?: confirmError
                AnimatedVisibility(
                    visible = displayError != null,
                    enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) +
                        expandVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                    exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
                        shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                ) {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = displayError.orEmpty(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
            }
        }

        // Pinned bottom action bar
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                val buttonHeight = ButtonDefaults.MediumContainerHeight
                val errName = stringResource(R.string.label_review_error_name)
                val errKcal = stringResource(R.string.label_review_error_kcal)
                val errMacros = stringResource(R.string.label_review_error_macros)
                val errServingGrams = stringResource(R.string.label_review_error_serving_grams)
                val errServingQty = stringResource(R.string.label_review_error_serving_qty)
                val errServingUnit = stringResource(R.string.label_review_error_serving_unit)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 460.dp)
                        .padding(horizontal = 24.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        enabled = !isConfirming,
                        shapes = ButtonDefaults.shapesFor(buttonHeight),
                        contentPadding = ButtonDefaults.contentPaddingFor(buttonHeight),
                        modifier = Modifier
                            .weight(0.9f)
                            .height(buttonHeight),
                    ) {
                        Text(
                            text = cancelButtonLabel ?: stringResource(R.string.portion_cancel),
                            style = ButtonDefaults.textStyleFor(buttonHeight),
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                    Button(
                        onClick = {
                            val cleanName = nameState.text.toString().trim()
                            val kcal = parseNonNegativeDecimal(kcalState.text.toString())
                            val protein = parseNonNegativeDecimal(proteinState.text.toString().ifBlank { "0" })
                            val carbs = parseNonNegativeDecimal(carbsState.text.toString().ifBlank { "0" })
                            val fat = parseNonNegativeDecimal(fatState.text.toString().ifBlank { "0" })
                            val normalizedUnit = resolvedUnitState.value
                            val qty = parsePositiveDecimal(servingQtyState.text.toString())
                            val gpu = if (unitIsGram) {
                                1.0
                            } else {
                                parsePositiveDecimal(gramsPerUnitState.text.toString())
                            }
                            val totalGrams = if (qty != null && gpu != null && gpu >= 0.1) {
                                qty * gpu
                            } else {
                                null
                            }

                            when {
                                cleanName.isEmpty() -> validationError = errName
                                kcal == null -> validationError = errKcal
                                protein == null || carbs == null || fat == null -> validationError = errMacros
                                normalizedUnit.isBlank() -> validationError = errServingUnit
                                qty == null -> validationError = errServingQty
                                basis == NutritionLabelBasis.PER_SERVING && (totalGrams == null || totalGrams < 0.1) -> {
                                    validationError = errServingGrams
                                }
                                !unitIsGram &&
                                    gramsPerUnitState.text.toString().isNotBlank() &&
                                    (gpu == null || gpu < 0.1) -> {
                                    validationError = errServingGrams
                                }
                                else -> {
                                    validationError = null
                                    onConfirmOrApply(
                                        cleanName,
                                        brandState.text.toString().trim(),
                                        basis,
                                        kcal,
                                        protein,
                                        carbs,
                                        fat,
                                        qty,
                                        normalizedUnit,
                                        totalGrams,
                                        selectedMealSlot,
                                        notesState.text.toString().trim(),
                                        draft.barcode,
                                    )
                                }
                            }
                        },
                        enabled = !isConfirming && !draft.isAiEnhancing,
                        shapes = ButtonDefaults.shapesFor(buttonHeight),
                        contentPadding = ButtonDefaults.contentPaddingFor(buttonHeight),
                        modifier = Modifier
                            .weight(1.3f)
                            .height(buttonHeight),
                    ) {
                        if (isConfirming) {
                            LoadingIndicator(
                                modifier = Modifier.size(20.dp),
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                        }
                        Text(
                            text = stringResource(
                                if (launchMode == ScannerLaunchMode.RETURN_NUTRITION_LABEL) {
                                    R.string.label_review_apply_custom_food_cta
                                } else {
                                    R.string.label_review_save_and_log_cta
                                },
                            ),
                            style = ButtonDefaults.textStyleFor(buttonHeight),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun NutritionFieldWithConfidence(
    state: TextFieldState,
    label: String,
    confidence: FieldParseConfidence,
    colors: androidx.compose.material3.TextFieldColors,
    imeAction: ImeAction,
    modifier: Modifier = Modifier,
) {
    val showConfidenceHint = confidence == FieldParseConfidence.LOW ||
        confidence == FieldParseConfidence.MISSING
    val isMissing = confidence == FieldParseConfidence.MISSING
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        TextField(
            state = state,
            label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            textStyle = DataNumeralMediumStyle,
            inputTransformation = SharedInputTransformations.Decimal9,
            isError = isMissing && state.text.isBlank(),
            lineLimits = TextFieldLineLimits.SingleLine,
            shape = TextFieldDefaults.roundedShape,
            colors = colors,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Decimal,
                imeAction = imeAction,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
        if (showConfidenceHint) {
            val hintColor = if (isMissing) {
                MaterialTheme.colorScheme.error
            } else {
                MaterialTheme.colorScheme.tertiary
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.padding(horizontal = 4.dp),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_warning),
                    contentDescription = null,
                    tint = hintColor,
                    modifier = Modifier
                        .size(12.dp)
                        .semantics { hideFromAccessibility() },
                )
                Text(
                    text = stringResource(
                        if (isMissing) {
                            R.string.label_review_confidence_missing
                        } else {
                            R.string.label_review_confidence_low
                        },
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = hintColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private fun scaleFieldValue(field: TextFieldState, factor: Double) {
    val value = parseNonNegativeDecimal(field.text.toString()) ?: return
    val scaled = value * factor
    if (scaled.isFinite() && scaled >= 0.0 && scaled <= 1_000_000_000.0) {
        field.setTextAndPlaceCursorAtEnd(formatInputNumber(scaled))
    }
}

@Preview(name = "Label Review Light", widthDp = 412, heightDp = 1000, showBackground = true)
@Preview(name = "Label Review Dark", widthDp = 412, heightDp = 1000, uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true)
@Composable
private fun NutritionLabelReviewContentPreview() {
    KcalioTheme(dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
            NutritionLabelReviewContent(
                draft = LabelReviewDraft(
                    name = "Roasted Almonds",
                    brand = "Kirkland Signature",
                    barcode = "0096619123456",
                    basis = NutritionLabelBasis.PER_SERVING,
                    kcalText = "170",
                    proteinText = "6",
                    carbsText = "5",
                    fatText = "15",
                    kcalConfidence = FieldParseConfidence.LOW,
                    proteinConfidence = FieldParseConfidence.HIGH,
                    carbsConfidence = FieldParseConfidence.HIGH,
                    fatConfidence = FieldParseConfidence.HIGH,
                    servingQuantityText = "1",
                    servingUnit = "oz",
                    servingGramsText = "28",
                    atwaterMismatchWarning = "Verify calories against printed label.",
                    rawOcrText = "Nutrition Facts\nServing size 1 oz (28g)\nCalories 170\nTotal Fat 15g\nTotal Carbohydrate 5g\nProtein 6g",
                ),
                launchMode = ScannerLaunchMode.LOG_FOOD,
                selectedMealSlot = MealSlot.SNACKS,
                isAiEnabled = true,
                isConfirming = false,
                confirmError = null,
                onSelectMealSlot = {},
                onRetake = {},
                onEnhanceWithAi = {},
                onOpenSettings = {},
                onConfirmOrApply = { _, _, _, _, _, _, _, _, _, _, _, _, _ -> },
                onDismiss = {},
            )
        }
    }
}
