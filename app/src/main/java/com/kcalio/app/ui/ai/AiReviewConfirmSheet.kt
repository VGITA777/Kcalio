package com.kcalio.app.ui.ai

import android.content.res.Configuration
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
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
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Devices
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.kcalio.app.R
import com.kcalio.app.domain.model.AiFallbackReason
import com.kcalio.app.domain.model.AiSource
import com.kcalio.app.domain.model.CatalogMatchSnapshot
import com.kcalio.app.domain.model.ConfidenceLevel
import com.kcalio.app.domain.model.FoodPortion
import com.kcalio.app.domain.model.MealSlot
import com.kcalio.app.domain.model.PortionFormatter
import com.kcalio.app.domain.model.PortionUnitNormalizer
import com.kcalio.app.domain.model.ReviewMealItem
import com.kcalio.app.domain.model.StandardPortionUnit
import com.kcalio.app.ui.components.FoodPortionSelectorTray
import com.kcalio.app.ui.components.UnitFieldTrigger
import com.kcalio.app.ui.diary.MealSlotSelector
import com.kcalio.app.ui.diary.formatInputNumber
import com.kcalio.app.ui.diary.parseNonNegativeDecimal
import com.kcalio.app.ui.components.formatLocalizedDate
import com.kcalio.app.ui.diary.parsePositiveDecimal
import com.kcalio.app.ui.theme.DataNumeralMediumStyle
import com.kcalio.app.ui.theme.DataNumeralSmallStyle
import com.kcalio.app.ui.theme.KcalioTheme
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.roundToInt

private fun formatReviewDate(date: LocalDate): String =
    formatLocalizedDate(date, "EEE, MMM d")

private fun resolveInitialPortion(initialItem: ReviewMealItem): Pair<Double, String> {
    val normalizedUnit = initialItem.servingUnit
        ?.let { PortionUnitNormalizer.normalizeUnitLabel(it) }
        ?.takeIf { it.isNotEmpty() && !PortionUnitNormalizer.isGramUnit(it) }
    val qty = initialItem.servingQuantity?.takeIf { it.isFinite() && it > 0.0 }
    return if (normalizedUnit != null && qty != null) {
        qty to normalizedUnit
    } else {
        initialItem.estimatedGrams to StandardPortionUnit.GRAM.singular
    }
}

private fun resolveAvailablePortions(item: ReviewMealItem): List<FoodPortion> {
    if (item.availablePortions.isNotEmpty()) {
        val hasUnit = item.servingUnit == null ||
            PortionUnitNormalizer.isGramUnit(item.servingUnit) ||
            item.availablePortions.any { it.unitLabel.equals(item.servingUnit, ignoreCase = true) }
        if (hasUnit) return item.availablePortions
    }
    val base = item.catalogMatch?.portions.orEmpty().toMutableList()
    val unit = item.servingUnit?.let { PortionUnitNormalizer.normalizeUnitLabel(it) }
    val qty = item.servingQuantity
    if (unit != null &&
        unit.isNotEmpty() &&
        !PortionUnitNormalizer.isGramUnit(unit) &&
        qty != null &&
        qty > 0.0 &&
        item.estimatedGrams > 0.0 &&
        base.none { it.unitLabel.equals(unit, ignoreCase = true) }
    ) {
        val perUnit = item.estimatedGrams / qty
        if (perUnit.isFinite() && perUnit >= 0.1) {
            base.add(
                0,
                FoodPortion(
                    unitLabel = unit,
                    gramsPerUnit = perUnit,
                    defaultQuantity = qty,
                    sortOrder = 0,
                ),
            )
        }
    }
    return PortionUnitNormalizer.buildAvailablePortions(base)
}

private fun resolveGramsPerUnit(
    item: ReviewMealItem,
    availablePortions: List<FoodPortion>,
    unit: String,
): Double {
    val normalized = PortionUnitNormalizer.normalizeUnitLabel(unit)
    if (PortionUnitNormalizer.isGramUnit(normalized)) return 1.0
    availablePortions.firstOrNull { it.unitLabel.equals(normalized, ignoreCase = true) }?.let {
        if (it.gramsPerUnit.isFinite() && it.gramsPerUnit > 0.0) return it.gramsPerUnit
    }
    if (normalized == StandardPortionUnit.OUNCE.singular) {
        return StandardPortionUnit.OUNCE.fixedGrams ?: 28.3495
    }
    val itemUnit = item.servingUnit?.let { PortionUnitNormalizer.normalizeUnitLabel(it) }
    val itemQty = item.servingQuantity
    if (itemUnit != null &&
        itemUnit.equals(normalized, ignoreCase = true) &&
        itemQty != null &&
        itemQty > 0.0 &&
        item.estimatedGrams > 0.0
    ) {
        return item.estimatedGrams / itemQty
    }
    return 1.0
}

private data class ConvertedPortion(
    val quantity: Double,
    val formattedQuantity: String,
    val grams: Double,
)

private fun smartConvertPortion(
    currentQuantityText: String,
    currentUnit: String,
    targetPortion: FoodPortion,
    item: ReviewMealItem,
    availablePortions: List<FoodPortion>,
): ConvertedPortion {
    val currentQty = parsePositiveDecimal(currentQuantityText)
    val currentGramsPerUnit = resolveGramsPerUnit(item, availablePortions, currentUnit)
    val currentTotalGrams = if (currentQty != null) {
        (currentQty * currentGramsPerUnit).coerceIn(0.01, 1_000_000_000.0)
    } else {
        item.estimatedGrams.coerceIn(0.01, 1_000_000_000.0)
    }

    val targetGramsPerUnit = targetPortion.gramsPerUnit.takeIf { it.isFinite() && it > 0.0 } ?: 1.0
    val rawTargetQty = currentTotalGrams / targetGramsPerUnit

    val (snappedQty, wasSnapped) = if (PortionUnitNormalizer.isGramUnit(targetPortion.unitLabel)) {
        val nearestInt = rawTargetQty.roundToInt().toDouble()
        if (nearestInt >= 1.0 && abs(rawTargetQty - nearestInt) <= 0.2) {
            nearestInt to true
        } else {
            val rounded = ((rawTargetQty * 10.0).roundToInt() / 10.0).coerceAtLeast(0.1)
            rounded to false
        }
    } else {
        val nearestHalf = (rawTargetQty * 2.0).roundToInt() / 2.0
        if (nearestHalf >= 0.5 && abs(rawTargetQty - nearestHalf) <= 0.03) {
            nearestHalf to true
        } else {
            val rounded = ((rawTargetQty * 100.0).roundToInt() / 100.0).coerceAtLeast(0.01)
            rounded to false
        }
    }

    val finalGrams = if (wasSnapped) {
        (snappedQty * targetGramsPerUnit).coerceIn(0.01, 1_000_000_000.0)
    } else {
        currentTotalGrams
    }
    return ConvertedPortion(
        quantity = snappedQty,
        formattedQuantity = PortionFormatter.formatQuantity(snappedQty),
        grams = finalGrams,
    )
}

private class ReviewItemDraft(
    initialItem: ReviewMealItem,
) {
    private val initialPortion = resolveInitialPortion(initialItem)
    val nameState = TextFieldState(initialText = initialItem.name)
    val quantityState = TextFieldState(initialText = PortionFormatter.formatQuantity(initialPortion.first))
    var selectedUnit by mutableStateOf(initialPortion.second)
    val kcalState = TextFieldState(initialText = formatInputNumber(initialItem.kcal))
    val proteinState = TextFieldState(initialText = formatInputNumber(initialItem.proteinG))
    val carbsState = TextFieldState(initialText = formatInputNumber(initialItem.carbsG))
    val fatState = TextFieldState(initialText = formatInputNumber(initialItem.fatG))
    val assumptionsState = TextFieldState(initialText = initialItem.assumptions)

    // Guards against programmatic updates re-entering snapshotFlow as user edits.
    var expectedSyncedQuantity: String? = null
    var expectedSyncedKcal: String? = null
    var expectedSyncedProtein: String? = null
    var expectedSyncedCarbs: String? = null
    var expectedSyncedFat: String? = null
}

@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
)
@Composable
fun AiReviewConfirmSheet(
    targetDate: LocalDate,
    selectedMealSlot: MealSlot,
    items: List<ReviewMealItem>,
    isConfirming: Boolean,
    confirmError: String?,
    onSelectMealSlot: (MealSlot) -> Unit,
    onToggleIncluded: (localId: String, included: Boolean) -> Unit,
    onUpdateName: (localId: String, name: String) -> Unit,
    onUpdateGrams: (localId: String, grams: Double) -> Unit,
    onUpdateNutrition: (
        localId: String,
        kcal: Double,
        proteinG: Double,
        carbsG: Double,
        fatG: Double,
    ) -> Unit,
    onUpdateAssumptions: (localId: String, assumptions: String) -> Unit,
    onUpdateConfidence: (localId: String, confidence: ConfidenceLevel) -> Unit,
    onToggleSaveToMyFoods: (localId: String, enabled: Boolean) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    fallbackReason: AiFallbackReason? = null,
    onUpdatePortion: (localId: String, quantity: Double, unit: String, grams: Double) -> Unit = { _, _, _, _ -> },
    initialExpandedUnitItemId: String? = null,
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
        AiReviewConfirmSheetContent(
            targetDate = targetDate,
            selectedMealSlot = selectedMealSlot,
            items = items,
            isConfirming = isConfirming,
            confirmError = confirmError,
            onSelectMealSlot = onSelectMealSlot,
            onToggleIncluded = onToggleIncluded,
            onUpdateName = onUpdateName,
            onUpdateGrams = onUpdateGrams,
            onUpdateNutrition = onUpdateNutrition,
            onUpdateAssumptions = onUpdateAssumptions,
            onUpdateConfidence = onUpdateConfidence,
            onToggleSaveToMyFoods = onToggleSaveToMyFoods,
            onConfirm = onConfirm,
            onDismiss = onDismiss,
            fallbackReason = fallbackReason,
            onUpdatePortion = onUpdatePortion,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun AiReviewConfirmSheetContent(
    targetDate: LocalDate,
    selectedMealSlot: MealSlot,
    items: List<ReviewMealItem>,
    isConfirming: Boolean,
    confirmError: String?,
    onSelectMealSlot: (MealSlot) -> Unit,
    onToggleIncluded: (localId: String, included: Boolean) -> Unit,
    onUpdateName: (localId: String, name: String) -> Unit,
    onUpdateGrams: (localId: String, grams: Double) -> Unit,
    onUpdateNutrition: (
        localId: String,
        kcal: Double,
        proteinG: Double,
        carbsG: Double,
        fatG: Double,
    ) -> Unit,
    onUpdateAssumptions: (localId: String, assumptions: String) -> Unit,
    onUpdateConfidence: (localId: String, confidence: ConfidenceLevel) -> Unit,
    onToggleSaveToMyFoods: (localId: String, enabled: Boolean) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    fallbackReason: AiFallbackReason? = null,
    onUpdatePortion: (localId: String, quantity: Double, unit: String, grams: Double) -> Unit = { _, _, _, _ -> },
    initialExpandedUnitItemId: String? = null,
) {
    val itemIdsKey = items.map { it.localId }
    val draftsById = remember(itemIdsKey) {
        items.associate { it.localId to ReviewItemDraft(it) }
    }
    var localValidationError by rememberSaveable(itemIdsKey) { mutableStateOf<String?>(null) }
    val includedItems = items.filter { it.included }
    val totalIncludedKcal = includedItems.sumOf { it.kcal }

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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top,
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.ai_review_title),
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.semantics { heading() },
                        )
                        Text(
                            text = stringResource(R.string.ai_review_subtitle),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    Column(
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = "${totalIncludedKcal.roundToInt()} kcal",
                            style = DataNumeralMediumStyle,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = formatReviewDate(targetDate),
                            style = DataNumeralSmallStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                if (fallbackReason != null) {
                    AiFallbackNoticeBanner(fallbackReason = fallbackReason)
                }

                MealSlotSelector(
                    selectedSlot = selectedMealSlot,
                    onSelectSlot = {
                        localValidationError = null
                        onSelectMealSlot(it)
                    },
                )

                items.forEachIndexed { index, item ->
                    val draft = draftsById.getValue(item.localId)
                    ReviewMealItemCard(
                        index = index,
                        item = item,
                        draft = draft,
                        initialUnitMenuExpanded = item.localId == initialExpandedUnitItemId,
                        onAnyUserEdit = { localValidationError = null },
                        onToggleIncluded = { included ->
                            localValidationError = null
                            onToggleIncluded(item.localId, included)
                        },
                        onUpdateName = { name -> onUpdateName(item.localId, name) },
                        onUpdatePortion = { quantity, unit, grams ->
                            onUpdatePortion(item.localId, quantity, unit, grams)
                        },
                        onUpdateNutrition = { kcal, protein, carbs, fat ->
                            onUpdateNutrition(item.localId, kcal, protein, carbs, fat)
                        },
                        onUpdateAssumptions = { assumptions ->
                            onUpdateAssumptions(item.localId, assumptions)
                        },
                        onUpdateConfidence = { confidence ->
                            localValidationError = null
                            onUpdateConfidence(item.localId, confidence)
                        },
                        onToggleSaveToMyFoods = { enabled ->
                            localValidationError = null
                            onToggleSaveToMyFoods(item.localId, enabled)
                        },
                    )
                }

                val displayError = localValidationError ?: confirmError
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
                            .weight(1f)
                            .height(buttonHeight),
                    ) {
                        Text(
                            text = "Cancel",
                            style = ButtonDefaults.textStyleFor(buttonHeight),
                        )
                    }
                    Button(
                        onClick = {
                            val liveError = validateLiveReviewDrafts(items, draftsById)
                            if (liveError != null) {
                                localValidationError = liveError
                            } else {
                                localValidationError = null
                                onConfirm()
                            }
                        },
                        enabled = !isConfirming,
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
                            text = stringResource(R.string.ai_review_confirm_cta),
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
private fun ReviewMealItemCard(
    index: Int,
    item: ReviewMealItem,
    draft: ReviewItemDraft,
    onAnyUserEdit: () -> Unit,
    onToggleIncluded: (Boolean) -> Unit,
    onUpdateName: (String) -> Unit,
    onUpdatePortion: (quantity: Double, unit: String, grams: Double) -> Unit,
    onUpdateNutrition: (kcal: Double, proteinG: Double, carbsG: Double, fatG: Double) -> Unit,
    onUpdateAssumptions: (String) -> Unit,
    onUpdateConfidence: (ConfidenceLevel) -> Unit,
    onToggleSaveToMyFoods: (Boolean) -> Unit,
    initialUnitMenuExpanded: Boolean = false,
) {
    val availablePortions = remember(item.localId, item.availablePortions, item.catalogMatch, item.servingUnit) {
        resolveAvailablePortions(item)
    }
    val latestItem by rememberUpdatedState(item)
    val latestAvailablePortions by rememberUpdatedState(availablePortions)
    val latestOnAnyUserEdit by rememberUpdatedState(onAnyUserEdit)
    val latestOnUpdateName by rememberUpdatedState(onUpdateName)
    val latestOnUpdatePortion by rememberUpdatedState(onUpdatePortion)
    val latestOnUpdateNutrition by rememberUpdatedState(onUpdateNutrition)
    val latestOnUpdateAssumptions by rememberUpdatedState(onUpdateAssumptions)
    var unitMenuExpanded by rememberSaveable(item.localId) { mutableStateOf(initialUnitMenuExpanded) }

    // Sync rescaled macro numbers into TextFieldStates without flipping isModifiedFromCatalog.
    SideEffect(item.kcal, item.proteinG, item.carbsG, item.fatG, item.isUnmodifiedCatalogMatch) {
        if (item.isUnmodifiedCatalogMatch) {
            val targetKcal = formatInputNumber(item.kcal)
            val targetProtein = formatInputNumber(item.proteinG)
            val targetCarbs = formatInputNumber(item.carbsG)
            val targetFat = formatInputNumber(item.fatG)

            if (draft.kcalState.text.toString() != targetKcal) {
                draft.expectedSyncedKcal = targetKcal
                draft.kcalState.setTextAndPlaceCursorAtEnd(targetKcal)
            }
            if (draft.proteinState.text.toString() != targetProtein) {
                draft.expectedSyncedProtein = targetProtein
                draft.proteinState.setTextAndPlaceCursorAtEnd(targetProtein)
            }
            if (draft.carbsState.text.toString() != targetCarbs) {
                draft.expectedSyncedCarbs = targetCarbs
                draft.carbsState.setTextAndPlaceCursorAtEnd(targetCarbs)
            }
            if (draft.fatState.text.toString() != targetFat) {
                draft.expectedSyncedFat = targetFat
                draft.fatState.setTextAndPlaceCursorAtEnd(targetFat)
            }
        }
    }

    LaunchedEffect(draft) {
        launch {
            snapshotFlow { draft.nameState.text.toString() }
                .drop(1)
                .collect { rawName ->
                    latestOnAnyUserEdit()
                    val trimmed = rawName.trim()
                    if (trimmed.isNotEmpty() && trimmed != latestItem.name) {
                        latestOnUpdateName(trimmed)
                    }
                }
        }

        launch {
            snapshotFlow { draft.quantityState.text.toString() }
                .drop(1)
                .collect { rawQuantity ->
                    if (rawQuantity == draft.expectedSyncedQuantity) {
                        draft.expectedSyncedQuantity = null
                        return@collect
                    }
                    draft.expectedSyncedQuantity = null
                    latestOnAnyUserEdit()
                    val parsedQty = parsePositiveDecimal(rawQuantity)
                    if (parsedQty != null) {
                        val currentUnit = draft.selectedUnit
                        val gramsPerUnit = resolveGramsPerUnit(
                            item = latestItem,
                            availablePortions = latestAvailablePortions,
                            unit = currentUnit,
                        )
                        val newGrams = parsedQty * gramsPerUnit
                        if (newGrams.isFinite() && newGrams > 0.0 && newGrams <= 1_000_000_000.0) {
                            latestOnUpdatePortion(parsedQty, currentUnit, newGrams)
                        }
                    }
                }
        }

        launch {
            snapshotFlow { draft.kcalState.text.toString() }
                .drop(1)
                .collect { rawKcal ->
                    if (rawKcal == draft.expectedSyncedKcal) {
                        draft.expectedSyncedKcal = null
                        return@collect
                    }
                    draft.expectedSyncedKcal = null
                    latestOnAnyUserEdit()
                    val parsed = parseNonNegativeDecimal(rawKcal)
                    if (parsed != null && parsed != latestItem.kcal) {
                        latestOnUpdateNutrition(
                            parsed,
                            latestItem.proteinG,
                            latestItem.carbsG,
                            latestItem.fatG,
                        )
                    }
                }
        }

        launch {
            snapshotFlow { draft.proteinState.text.toString() }
                .drop(1)
                .collect { rawProtein ->
                    if (rawProtein == draft.expectedSyncedProtein) {
                        draft.expectedSyncedProtein = null
                        return@collect
                    }
                    draft.expectedSyncedProtein = null
                    latestOnAnyUserEdit()
                    val parsed = parseNonNegativeDecimal(rawProtein)
                    if (parsed != null && parsed != latestItem.proteinG) {
                        latestOnUpdateNutrition(
                            latestItem.kcal,
                            parsed,
                            latestItem.carbsG,
                            latestItem.fatG,
                        )
                    }
                }
        }

        launch {
            snapshotFlow { draft.carbsState.text.toString() }
                .drop(1)
                .collect { rawCarbs ->
                    if (rawCarbs == draft.expectedSyncedCarbs) {
                        draft.expectedSyncedCarbs = null
                        return@collect
                    }
                    draft.expectedSyncedCarbs = null
                    latestOnAnyUserEdit()
                    val parsed = parseNonNegativeDecimal(rawCarbs)
                    if (parsed != null && parsed != latestItem.carbsG) {
                        latestOnUpdateNutrition(
                            latestItem.kcal,
                            latestItem.proteinG,
                            parsed,
                            latestItem.fatG,
                        )
                    }
                }
        }

        launch {
            snapshotFlow { draft.fatState.text.toString() }
                .drop(1)
                .collect { rawFat ->
                    if (rawFat == draft.expectedSyncedFat) {
                        draft.expectedSyncedFat = null
                        return@collect
                    }
                    draft.expectedSyncedFat = null
                    latestOnAnyUserEdit()
                    val parsed = parseNonNegativeDecimal(rawFat)
                    if (parsed != null && parsed != latestItem.fatG) {
                        latestOnUpdateNutrition(
                            latestItem.kcal,
                            latestItem.proteinG,
                            latestItem.carbsG,
                            parsed,
                        )
                    }
                }
        }

        launch {
            snapshotFlow { draft.assumptionsState.text.toString() }
                .drop(1)
                .collect { rawAssumptions ->
                    latestOnAnyUserEdit()
                    val trimmed = rawAssumptions.trim()
                    if (trimmed != latestItem.assumptions) {
                        latestOnUpdateAssumptions(trimmed)
                    }
                }
        }
    }

    Surface(
        shape = MaterialTheme.shapes.large,
        color = if (item.included) {
            MaterialTheme.colorScheme.surfaceContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Checkbox(
                        checked = item.included,
                        onCheckedChange = onToggleIncluded,
                    )
                    Text(
                        text = "Item ${index + 1}",
                        style = MaterialTheme.typography.titleSmallEmphasized,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }

                ProvenanceBadge(aiSource = item.effectiveAiSource)
            }

            AnimatedVisibility(
                visible = item.included,
                enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) +
                    expandVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
                    shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
            ) {
                val liveQty = parsePositiveDecimal(draft.quantityState.text.toString())
                val activeGramsPerUnit = resolveGramsPerUnit(item, availablePortions, draft.selectedUnit)
                val liveGrams = liveQty?.let { it * activeGramsPerUnit }
                val showGramsEquivalence = !PortionUnitNormalizer.isGramUnit(draft.selectedUnit) &&
                    liveGrams != null &&
                    liveGrams.isFinite() &&
                    liveGrams > 0.0
                val cardFieldColors = TextFieldDefaults.tonalColors().copy(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                )

                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    TextField(
                        state = draft.nameState,
                        label = { Text("Food name") },
                        lineLimits = TextFieldLineLimits.SingleLine,
                        shape = TextFieldDefaults.roundedShape,
                        colors = cardFieldColors,
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.Sentences,
                            imeAction = ImeAction.Next,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        val selectedPortionMatch = availablePortions.firstOrNull {
                            it.unitLabel.equals(draft.selectedUnit, ignoreCase = true)
                        }
                        val unitSupportingDetail = if (selectedPortionMatch != null && !selectedPortionMatch.isUniversal) {
                            "${PortionFormatter.formatQuantity(selectedPortionMatch.gramsPerUnit)}g"
                        } else {
                            null
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            TextField(
                                state = draft.quantityState,
                                label = { Text("Quantity") },
                                textStyle = DataNumeralMediumStyle,
                                lineLimits = TextFieldLineLimits.SingleLine,
                                shape = TextFieldDefaults.roundedShape,
                                colors = cardFieldColors,
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Decimal,
                                    imeAction = ImeAction.Next,
                                ),
                                modifier = Modifier.weight(1f),
                            )

                            UnitFieldTrigger(
                                selectedUnitLabel = draft.selectedUnit,
                                supportingDetail = unitSupportingDetail,
                                expanded = unitMenuExpanded,
                                onClick = { unitMenuExpanded = !unitMenuExpanded },
                                unexpandedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                modifier = Modifier.weight(1f),
                            )
                        }

                        FoodPortionSelectorTray(
                            expanded = unitMenuExpanded,
                            availablePortions = availablePortions,
                            selectedUnitLabel = draft.selectedUnit,
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            itemContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                            onSelectPortion = { portion ->
                                unitMenuExpanded = false
                                val isSelected = portion.unitLabel.equals(
                                    draft.selectedUnit,
                                    ignoreCase = true,
                                )
                                if (!isSelected) {
                                    val converted = smartConvertPortion(
                                        currentQuantityText = draft.quantityState.text.toString(),
                                        currentUnit = draft.selectedUnit,
                                        targetPortion = portion,
                                        item = latestItem,
                                        availablePortions = availablePortions,
                                    )
                                    draft.selectedUnit = portion.unitLabel
                                    if (draft.quantityState.text.toString() != converted.formattedQuantity) {
                                        draft.expectedSyncedQuantity = converted.formattedQuantity
                                        draft.quantityState.setTextAndPlaceCursorAtEnd(
                                            converted.formattedQuantity,
                                        )
                                    }
                                    onAnyUserEdit()
                                    onUpdatePortion(
                                        converted.quantity,
                                        portion.unitLabel,
                                        converted.grams,
                                    )
                                }
                            },
                        )

                        AnimatedVisibility(
                            visible = showGramsEquivalence,
                            enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) +
                                expandVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                            exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
                                shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                        ) {
                            Text(
                                text = "≈ ${PortionFormatter.formatQuantity(liveGrams ?: item.estimatedGrams)}g",
                                style = DataNumeralSmallStyle,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 4.dp),
                            )
                        }
                    }

                    TextField(
                        state = draft.kcalState,
                        label = { Text("Calories (kcal)") },
                        lineLimits = TextFieldLineLimits.SingleLine,
                        shape = TextFieldDefaults.roundedShape,
                        colors = cardFieldColors,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Decimal,
                            imeAction = ImeAction.Next,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        TextField(
                            state = draft.proteinState,
                            label = { Text("Protein (g)") },
                            lineLimits = TextFieldLineLimits.SingleLine,
                            shape = TextFieldDefaults.roundedShape,
                            colors = cardFieldColors,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Decimal,
                                imeAction = ImeAction.Next,
                            ),
                            modifier = Modifier.weight(1f),
                        )
                        TextField(
                            state = draft.carbsState,
                            label = { Text("Carbs (g)") },
                            lineLimits = TextFieldLineLimits.SingleLine,
                            shape = TextFieldDefaults.roundedShape,
                            colors = cardFieldColors,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Decimal,
                                imeAction = ImeAction.Next,
                            ),
                            modifier = Modifier.weight(1f),
                        )
                        TextField(
                            state = draft.fatState,
                            label = { Text("Fat (g)") },
                            lineLimits = TextFieldLineLimits.SingleLine,
                            shape = TextFieldDefaults.roundedShape,
                            colors = cardFieldColors,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Decimal,
                                imeAction = ImeAction.Next,
                            ),
                            modifier = Modifier.weight(1f),
                        )
                    }

                    ConfidenceSelectorRow(
                        selectedConfidence = item.confidence,
                        onSelectConfidence = onUpdateConfidence,
                    )

                    TextField(
                        state = draft.assumptionsState,
                        label = { Text("Assumptions / notes") },
                        lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 2),
                        shape = TextFieldDefaults.roundedShape,
                        colors = cardFieldColors,
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.Sentences,
                            imeAction = ImeAction.Done,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    AnimatedVisibility(
                        visible = !item.isUnmodifiedCatalogMatch,
                        enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) +
                            expandVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                        exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
                            shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                    ) {
                        val canSaveLive = item.canSaveToMyFoods && (liveGrams == null || liveGrams >= 0.1)
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Surface(
                                shape = MaterialTheme.shapes.medium,
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .toggleable(
                                        value = item.saveToMyFoods,
                                        enabled = canSaveLive,
                                        role = Role.Switch,
                                        onValueChange = onToggleSaveToMyFoods,
                                    ),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = stringResource(R.string.ai_review_save_to_my_foods),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = if (canSaveLive) {
                                            MaterialTheme.colorScheme.onSurface
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                    )
                                    Switch(
                                        checked = item.saveToMyFoods,
                                        onCheckedChange = null,
                                        enabled = canSaveLive,
                                    )
                                }
                            }
                            if (!canSaveLive) {
                                Text(
                                    text = stringResource(R.string.ai_review_save_disabled_min_grams),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 4.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProvenanceBadge(
    aiSource: AiSource,
    modifier: Modifier = Modifier,
) {
    val containerColor = when (aiSource) {
        AiSource.CATALOG -> MaterialTheme.colorScheme.tertiaryContainer
        AiSource.CLOUD_BYOK -> MaterialTheme.colorScheme.secondaryContainer
        AiSource.ON_DEVICE_NANO -> MaterialTheme.colorScheme.primaryContainer
        AiSource.BARCODE -> MaterialTheme.colorScheme.tertiaryContainer
        AiSource.LABEL_OCR -> MaterialTheme.colorScheme.secondaryContainer
        AiSource.MANUAL -> MaterialTheme.colorScheme.surfaceContainerHighest
    }
    val contentColor = when (aiSource) {
        AiSource.CATALOG -> MaterialTheme.colorScheme.onTertiaryContainer
        AiSource.CLOUD_BYOK -> MaterialTheme.colorScheme.onSecondaryContainer
        AiSource.ON_DEVICE_NANO -> MaterialTheme.colorScheme.onPrimaryContainer
        AiSource.BARCODE -> MaterialTheme.colorScheme.onTertiaryContainer
        AiSource.LABEL_OCR -> MaterialTheme.colorScheme.onSecondaryContainer
        AiSource.MANUAL -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val labelText = when (aiSource) {
        AiSource.CATALOG -> stringResource(R.string.ai_review_badge_catalog)
        AiSource.CLOUD_BYOK -> stringResource(R.string.ai_review_badge_cloud_byok)
        AiSource.ON_DEVICE_NANO -> stringResource(R.string.ai_review_badge_on_device_nano)
        AiSource.BARCODE -> "Barcode"
        AiSource.LABEL_OCR -> "Label scan"
        AiSource.MANUAL -> stringResource(R.string.ai_review_badge_manual)
    }

    Surface(
        shape = CircleShape,
        color = containerColor,
        modifier = modifier,
    ) {
        Text(
            text = labelText,
            style = MaterialTheme.typography.labelSmall,
            color = contentColor,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun AiFallbackNoticeBanner(
    fallbackReason: AiFallbackReason,
    modifier: Modifier = Modifier,
) {
    val reasonRes = when (fallbackReason) {
        AiFallbackReason.OFFLINE -> R.string.ai_fallback_offline
        AiFallbackReason.MISSING_API_KEY -> R.string.ai_fallback_missing_key
        AiFallbackReason.RATE_LIMITED_429 -> R.string.ai_fallback_rate_limited
        AiFallbackReason.SERVER_ERROR_5XX -> R.string.ai_fallback_server_error
        AiFallbackReason.TIMEOUT_OR_NETWORK -> R.string.ai_fallback_timeout_network
        AiFallbackReason.EXPLICIT_USER_AFTER_UNAUTHORIZED -> R.string.ai_fallback_explicit_nano
    }

    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.tertiaryContainer,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_auto_awesome),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.size(18.dp),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = stringResource(R.string.ai_fallback_notice_title),
                    style = MaterialTheme.typography.labelLargeEmphasized,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                )
                Text(
                    text = stringResource(reasonRes),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ConfidenceSelectorRow(
    selectedConfidence: ConfidenceLevel,
    onSelectConfidence: (ConfidenceLevel) -> Unit,
    modifier: Modifier = Modifier,
) {
    val options = ConfidenceLevel.entries
    val colors = ToggleButtonDefaults.colors(
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        checkedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
        checkedContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    )

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = "Confidence",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
        ) {
            options.forEachIndexed { index, level ->
                val selected = selectedConfidence == level
                val shapes = when (index) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                }
                val label = when (level) {
                    ConfidenceLevel.HIGH -> "High"
                    ConfidenceLevel.MEDIUM -> "Medium"
                    ConfidenceLevel.LOW -> "Low"
                }
                ToggleButton(
                    checked = selected,
                    onCheckedChange = { onSelectConfidence(level) },
                    shapes = shapes,
                    colors = colors,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                    modifier = Modifier
                        .weight(1f)
                        .semantics { role = Role.RadioButton },
                ) {
                    Text(
                        text = label,
                        style = if (selected) {
                            MaterialTheme.typography.labelLargeEmphasized
                        } else {
                            MaterialTheme.typography.labelLarge
                        },
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

private fun validateLiveReviewDrafts(
    items: List<ReviewMealItem>,
    draftsById: Map<String, ReviewItemDraft>,
): String? {
    val included = items.filter { it.included }
    if (included.isEmpty()) {
        return "Select at least one food item to log."
    }
    for (item in included) {
        val draft = draftsById[item.localId] ?: continue
        val name = draft.nameState.text.toString().trim()
        if (name.isEmpty()) {
            return "Every included item must have a food name."
        }
        if (parsePositiveDecimal(draft.quantityState.text.toString()) == null) {
            return "Enter a valid portion quantity (> 0) for '$name'."
        }
        if (parseNonNegativeDecimal(draft.kcalState.text.toString()) == null) {
            return "Enter valid calories for '$name'."
        }
        if (parseNonNegativeDecimal(draft.proteinState.text.toString()) == null ||
            parseNonNegativeDecimal(draft.carbsState.text.toString()) == null ||
            parseNonNegativeDecimal(draft.fatState.text.toString()) == null
        ) {
            return "Enter valid macro values for '$name'."
        }
    }
    return null
}

@Preview(name = "Phone Light", device = Devices.PHONE, showBackground = true)
@Preview(name = "Phone Dark", device = Devices.PHONE, uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true)
@Preview(name = "Foldable Light", device = Devices.FOLDABLE, showBackground = true)
@Preview(name = "Foldable Dark", device = Devices.FOLDABLE, uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true)
@Preview(name = "Tablet Light", device = Devices.TABLET, showBackground = true)
@Preview(name = "Tablet Dark", device = Devices.TABLET, uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true)
@Preview(name = "Desktop Light", device = Devices.DESKTOP, showBackground = true)
@Preview(name = "Desktop Dark", device = Devices.DESKTOP, uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true)
private annotation class ReviewFormFactorPreviews

@ReviewFormFactorPreviews
@Composable
private fun AiReviewConfirmFormFactorPreview() {
    val bananaPortions = listOf(
        FoodPortion(id = 1L, unitLabel = "piece", gramsPerUnit = 118.0, defaultQuantity = 1.0, sortOrder = 0),
        FoodPortion(id = 2L, unitLabel = "slice", gramsPerUnit = 10.0, defaultQuantity = 5.0, sortOrder = 1),
    )
    KcalioTheme(dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
            AiReviewConfirmSheetContent(
                targetDate = LocalDate.of(2026, 12, 28),
                selectedMealSlot = MealSlot.LUNCH,
                items = listOf(
                    ReviewMealItem(
                        localId = "1",
                        name = "Banana, raw",
                        estimatedGrams = 118.0,
                        kcal = 105.0,
                        proteinG = 1.3,
                        carbsG = 27.0,
                        fatG = 0.4,
                        assumptions = "1 medium peeled banana",
                        confidence = ConfidenceLevel.HIGH,
                        originEngine = AiSource.CLOUD_BYOK,
                        catalogMatch = CatalogMatchSnapshot(
                            101L,
                            "Banana, raw",
                            89.0,
                            1.1,
                            22.8,
                            0.3,
                            portions = bananaPortions,
                        ),
                        servingQuantity = 1.0,
                        servingUnit = "piece",
                        availablePortions = PortionUnitNormalizer.buildAvailablePortions(bananaPortions),
                    ),
                    ReviewMealItem(
                        localId = "2",
                        name = "Protein oat latte",
                        estimatedGrams = 320.0,
                        kcal = 210.0,
                        proteinG = 18.0,
                        carbsG = 16.0,
                        fatG = 6.5,
                        assumptions = "12 oz unsweetened oat milk + 1/2 scoop whey",
                        confidence = ConfidenceLevel.MEDIUM,
                        originEngine = AiSource.CLOUD_BYOK,
                        servingQuantity = 1.0,
                        servingUnit = "cup",
                    ),
                ),
                isConfirming = false,
                confirmError = null,
                onSelectMealSlot = {},
                onToggleIncluded = { _, _ -> },
                onUpdateName = { _, _ -> },
                onUpdateGrams = { _, _ -> },
                onUpdateNutrition = { _, _, _, _, _ -> },
                onUpdateAssumptions = { _, _ -> },
                onUpdateConfidence = { _, _ -> },
                onToggleSaveToMyFoods = { _, _ -> },
                onConfirm = {},
                onDismiss = {},
            )
        }
    }
}

@Preview(name = "AI Review Unit Tray Open Light", widthDp = 412, heightDp = 1040, showBackground = true)
@Composable
private fun AiReviewConfirmUnitTrayOpenLightPreview() {
    val bananaPortions = listOf(
        FoodPortion(id = 1L, unitLabel = "piece", gramsPerUnit = 118.0, defaultQuantity = 1.0, sortOrder = 0),
        FoodPortion(id = 2L, unitLabel = "slice", gramsPerUnit = 10.0, defaultQuantity = 5.0, sortOrder = 1),
        FoodPortion(id = 3L, unitLabel = "cup, sliced", gramsPerUnit = 150.0, defaultQuantity = 1.0, sortOrder = 2),
    )
    KcalioTheme(darkTheme = false, dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
            AiReviewConfirmSheetContent(
                targetDate = LocalDate.of(2026, 12, 28),
                selectedMealSlot = MealSlot.LUNCH,
                items = listOf(
                    ReviewMealItem(
                        localId = "1",
                        name = "Banana, raw",
                        estimatedGrams = 118.0,
                        kcal = 105.0,
                        proteinG = 1.3,
                        carbsG = 27.0,
                        fatG = 0.4,
                        assumptions = "1 medium peeled banana",
                        confidence = ConfidenceLevel.HIGH,
                        originEngine = AiSource.CLOUD_BYOK,
                        catalogMatch = CatalogMatchSnapshot(
                            101L,
                            "Banana, raw",
                            89.0,
                            1.1,
                            22.8,
                            0.3,
                            portions = bananaPortions,
                        ),
                        servingQuantity = 1.0,
                        servingUnit = "piece",
                        availablePortions = PortionUnitNormalizer.buildAvailablePortions(bananaPortions),
                    ),
                ),
                isConfirming = false,
                confirmError = null,
                onSelectMealSlot = {},
                onToggleIncluded = { _, _ -> },
                onUpdateName = { _, _ -> },
                onUpdateGrams = { _, _ -> },
                onUpdateNutrition = { _, _, _, _, _ -> },
                onUpdateAssumptions = { _, _ -> },
                onUpdateConfidence = { _, _ -> },
                onToggleSaveToMyFoods = { _, _ -> },
                onConfirm = {},
                onDismiss = {},
                initialExpandedUnitItemId = "1",
            )
        }
    }
}

@Preview(name = "AI Review Confirm Nano Dark", widthDp = 412, showBackground = true)
@Composable
private fun AiReviewConfirmNanoPreviewDark() {
    KcalioTheme(darkTheme = true, dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
            AiReviewConfirmSheetContent(
                targetDate = LocalDate.of(2026, 12, 28),
                selectedMealSlot = MealSlot.DINNER,
                fallbackReason = AiFallbackReason.OFFLINE,
                items = listOf(
                    ReviewMealItem(
                        localId = "1",
                        name = "Grilled chicken salad",
                        estimatedGrams = 280.0,
                        kcal = 340.0,
                        proteinG = 36.0,
                        carbsG = 14.0,
                        fatG = 15.0,
                        assumptions = "Light olive oil vinaigrette",
                        confidence = ConfidenceLevel.MEDIUM,
                        originEngine = AiSource.ON_DEVICE_NANO,
                        servingQuantity = 1.0,
                        servingUnit = "bowl",
                    ),
                ),
                isConfirming = false,
                confirmError = null,
                onSelectMealSlot = {},
                onToggleIncluded = { _, _ -> },
                onUpdateName = { _, _ -> },
                onUpdateGrams = { _, _ -> },
                onUpdateNutrition = { _, _, _, _, _ -> },
                onUpdateAssumptions = { _, _ -> },
                onUpdateConfidence = { _, _ -> },
                onToggleSaveToMyFoods = { _, _ -> },
                onConfirm = {},
                onDismiss = {},
            )
        }
    }
}