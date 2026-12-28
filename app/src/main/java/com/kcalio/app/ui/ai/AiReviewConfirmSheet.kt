package com.kcalio.app.ui.ai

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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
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
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.kcalio.app.R
import com.kcalio.app.domain.model.AiFallbackReason
import com.kcalio.app.domain.model.AiSource
import com.kcalio.app.domain.model.CatalogMatchSnapshot
import com.kcalio.app.domain.model.ConfidenceLevel
import com.kcalio.app.domain.model.MealSlot
import com.kcalio.app.domain.model.ReviewMealItem
import com.kcalio.app.ui.diary.MealSlotSelector
import com.kcalio.app.ui.diary.formatInputNumber
import com.kcalio.app.ui.diary.parseNonNegativeDecimal
import com.kcalio.app.ui.diary.parsePositiveDecimal
import com.kcalio.app.ui.theme.DataNumeralMediumStyle
import com.kcalio.app.ui.theme.DataNumeralSmallStyle
import com.kcalio.app.ui.theme.KcalioTheme
import kotlinx.coroutines.flow.drop
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

private fun formatReviewDate(date: LocalDate): String =
    date.format(DateTimeFormatter.ofPattern("EEE, MMM d", Locale.getDefault()))

private class ReviewItemDraft(
    initialItem: ReviewMealItem,
) {
    val nameState = TextFieldState(initialText = initialItem.name)
    val gramsState = TextFieldState(initialText = formatInputNumber(initialItem.estimatedGrams))
    val kcalState = TextFieldState(initialText = formatInputNumber(initialItem.kcal))
    val proteinState = TextFieldState(initialText = formatInputNumber(initialItem.proteinG))
    val carbsState = TextFieldState(initialText = formatInputNumber(initialItem.carbsG))
    val fatState = TextFieldState(initialText = formatInputNumber(initialItem.fatG))
    val assumptionsState = TextFieldState(initialText = initialItem.assumptions)

    // Guards against programmatic macro rescale updates re-entering snapshotFlow as user edits.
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
) {
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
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
            .imePadding()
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
                    onAnyUserEdit = { localValidationError = null },
                    onToggleIncluded = { included ->
                        localValidationError = null
                        onToggleIncluded(item.localId, included)
                    },
                    onUpdateName = { name -> onUpdateName(item.localId, name) },
                    onUpdateGrams = { grams -> onUpdateGrams(item.localId, grams) },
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

            val buttonHeight = ButtonDefaults.MediumContainerHeight
            Row(
                modifier = Modifier.fillMaxWidth(),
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

            Spacer(modifier = Modifier.height(16.dp))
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
    onUpdateGrams: (Double) -> Unit,
    onUpdateNutrition: (kcal: Double, proteinG: Double, carbsG: Double, fatG: Double) -> Unit,
    onUpdateAssumptions: (String) -> Unit,
    onUpdateConfidence: (ConfidenceLevel) -> Unit,
    onToggleSaveToMyFoods: (Boolean) -> Unit,
) {
    val latestItem by rememberUpdatedState(item)

    // Sync rescaled macro numbers into TextFieldStates without flipping isModifiedFromCatalog.
    LaunchedEffect(item.kcal, item.proteinG, item.carbsG, item.fatG, item.isUnmodifiedCatalogMatch) {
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
        snapshotFlow { draft.nameState.text.toString() }
            .drop(1)
            .collect { rawName ->
                onAnyUserEdit()
                val trimmed = rawName.trim()
                if (trimmed.isNotEmpty() && trimmed != latestItem.name) {
                    onUpdateName(trimmed)
                }
            }
    }

    LaunchedEffect(draft) {
        snapshotFlow { draft.gramsState.text.toString() }
            .drop(1)
            .collect { rawGrams ->
                onAnyUserEdit()
                val parsed = parsePositiveDecimal(rawGrams)
                if (parsed != null && parsed != latestItem.estimatedGrams) {
                    onUpdateGrams(parsed)
                }
            }
    }

    LaunchedEffect(draft) {
        snapshotFlow { draft.kcalState.text.toString() }
            .drop(1)
            .collect { rawKcal ->
                if (rawKcal == draft.expectedSyncedKcal) {
                    draft.expectedSyncedKcal = null
                    return@collect
                }
                draft.expectedSyncedKcal = null
                onAnyUserEdit()
                val parsed = parseNonNegativeDecimal(rawKcal)
                if (parsed != null && parsed != latestItem.kcal) {
                    onUpdateNutrition(
                        parsed,
                        latestItem.proteinG,
                        latestItem.carbsG,
                        latestItem.fatG,
                    )
                }
            }
    }

    LaunchedEffect(draft) {
        snapshotFlow { draft.proteinState.text.toString() }
            .drop(1)
            .collect { rawProtein ->
                if (rawProtein == draft.expectedSyncedProtein) {
                    draft.expectedSyncedProtein = null
                    return@collect
                }
                draft.expectedSyncedProtein = null
                onAnyUserEdit()
                val parsed = parseNonNegativeDecimal(rawProtein)
                if (parsed != null && parsed != latestItem.proteinG) {
                    onUpdateNutrition(
                        latestItem.kcal,
                        parsed,
                        latestItem.carbsG,
                        latestItem.fatG,
                    )
                }
            }
    }

    LaunchedEffect(draft) {
        snapshotFlow { draft.carbsState.text.toString() }
            .drop(1)
            .collect { rawCarbs ->
                if (rawCarbs == draft.expectedSyncedCarbs) {
                    draft.expectedSyncedCarbs = null
                    return@collect
                }
                draft.expectedSyncedCarbs = null
                onAnyUserEdit()
                val parsed = parseNonNegativeDecimal(rawCarbs)
                if (parsed != null && parsed != latestItem.carbsG) {
                    onUpdateNutrition(
                        latestItem.kcal,
                        latestItem.proteinG,
                        parsed,
                        latestItem.fatG,
                    )
                }
            }
    }

    LaunchedEffect(draft) {
        snapshotFlow { draft.fatState.text.toString() }
            .drop(1)
            .collect { rawFat ->
                if (rawFat == draft.expectedSyncedFat) {
                    draft.expectedSyncedFat = null
                    return@collect
                }
                draft.expectedSyncedFat = null
                onAnyUserEdit()
                val parsed = parseNonNegativeDecimal(rawFat)
                if (parsed != null && parsed != latestItem.fatG) {
                    onUpdateNutrition(
                        latestItem.kcal,
                        latestItem.proteinG,
                        latestItem.carbsG,
                        parsed,
                    )
                }
            }
    }

    LaunchedEffect(draft) {
        snapshotFlow { draft.assumptionsState.text.toString() }
            .drop(1)
            .collect { rawAssumptions ->
                onAnyUserEdit()
                val trimmed = rawAssumptions.trim()
                if (trimmed != latestItem.assumptions) {
                    onUpdateAssumptions(trimmed)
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
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    TextField(
                        state = draft.nameState,
                        label = { Text("Food name") },
                        lineLimits = TextFieldLineLimits.SingleLine,
                        shape = TextFieldDefaults.roundedShape,
                        colors = TextFieldDefaults.tonalColors(),
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.Sentences,
                            imeAction = ImeAction.Next,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        TextField(
                            state = draft.gramsState,
                            label = { Text("Grams (g)") },
                            lineLimits = TextFieldLineLimits.SingleLine,
                            shape = TextFieldDefaults.roundedShape,
                            colors = TextFieldDefaults.tonalColors(),
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Decimal,
                                imeAction = ImeAction.Next,
                            ),
                            modifier = Modifier.weight(1f),
                        )
                        TextField(
                            state = draft.kcalState,
                            label = { Text("Calories (kcal)") },
                            lineLimits = TextFieldLineLimits.SingleLine,
                            shape = TextFieldDefaults.roundedShape,
                            colors = TextFieldDefaults.tonalColors(),
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Decimal,
                                imeAction = ImeAction.Next,
                            ),
                            modifier = Modifier.weight(1f),
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        TextField(
                            state = draft.proteinState,
                            label = { Text("Protein (g)") },
                            lineLimits = TextFieldLineLimits.SingleLine,
                            shape = TextFieldDefaults.roundedShape,
                            colors = TextFieldDefaults.tonalColors(),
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
                            colors = TextFieldDefaults.tonalColors(),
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
                            colors = TextFieldDefaults.tonalColors(),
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
                        colors = TextFieldDefaults.tonalColors(),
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
                        val liveGrams = parsePositiveDecimal(draft.gramsState.text.toString())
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
        AiSource.MANUAL -> MaterialTheme.colorScheme.surfaceContainerHighest
    }
    val contentColor = when (aiSource) {
        AiSource.CATALOG -> MaterialTheme.colorScheme.onTertiaryContainer
        AiSource.CLOUD_BYOK -> MaterialTheme.colorScheme.onSecondaryContainer
        AiSource.ON_DEVICE_NANO -> MaterialTheme.colorScheme.onPrimaryContainer
        AiSource.MANUAL -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val labelRes = when (aiSource) {
        AiSource.CATALOG -> R.string.ai_review_badge_catalog
        AiSource.CLOUD_BYOK -> R.string.ai_review_badge_cloud_byok
        AiSource.ON_DEVICE_NANO -> R.string.ai_review_badge_on_device_nano
        AiSource.MANUAL -> R.string.ai_review_badge_manual
    }

    Surface(
        shape = CircleShape,
        color = containerColor,
        modifier = modifier,
    ) {
        Text(
            text = stringResource(labelRes),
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
        if (parsePositiveDecimal(draft.gramsState.text.toString()) == null) {
            return "Enter valid portion grams (> 0) for '$name'."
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

@Preview(name = "AI Review Confirm Light", widthDp = 412, showBackground = true)
@Composable
private fun AiReviewConfirmPreviewLight() {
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
                        catalogMatch = CatalogMatchSnapshot(101L, "Banana, raw", 89.0, 1.1, 22.8, 0.3),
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