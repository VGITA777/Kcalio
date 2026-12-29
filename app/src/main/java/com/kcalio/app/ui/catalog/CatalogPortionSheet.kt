package com.kcalio.app.ui.catalog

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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.computedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.kcalio.app.R
import com.kcalio.app.domain.model.FoodOriginType
import com.kcalio.app.domain.model.FoodPortion
import com.kcalio.app.domain.model.MealSlot
import com.kcalio.app.domain.model.PortionUnitNormalizer
import com.kcalio.app.domain.model.UnifiedFoodItem
import com.kcalio.app.ui.components.FormFactorPreviews
import com.kcalio.app.ui.components.PortionInputSection
import com.kcalio.app.ui.components.computeTotalGramsForPortion
import com.kcalio.app.ui.components.formatLocalizedInteger
import com.kcalio.app.ui.components.formatLocalizedDate
import com.kcalio.app.ui.components.formatPortionInputNumber
import com.kcalio.app.ui.components.parsePositivePortionDecimal
import com.kcalio.app.ui.diary.MealSlotSelector
import com.kcalio.app.ui.diary.formatMacro
import com.kcalio.app.ui.theme.DataNumeralSmallStyle
import com.kcalio.app.ui.theme.KcalioTheme
import java.time.LocalDate
import kotlin.math.roundToInt

@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
)
@Composable
fun CatalogPortionSheet(
    item: UnifiedFoodItem,
    targetDate: LocalDate,
    initialMealSlot: MealSlot,
    onToggleFavorite: (UnifiedFoodItem) -> Unit,
    onEditCustomFood: ((Long) -> Unit)?,
    onSoftDeleteCustomFood: ((Long) -> Unit)?,
    onHardDeleteCustomFood: ((Long) -> Unit)?,
    onLogFood: (
        item: UnifiedFoodItem,
        quantity: Double,
        unit: String,
        grams: Double,
        mealSlot: MealSlot,
        notes: String,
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
        CatalogPortionContent(
            item = item,
            targetDate = targetDate,
            initialMealSlot = initialMealSlot,
            showDismissAction = true,
            pinFooterBar = true,
            onToggleFavorite = onToggleFavorite,
            onEditCustomFood = onEditCustomFood,
            onSoftDeleteCustomFood = onSoftDeleteCustomFood,
            onHardDeleteCustomFood = onHardDeleteCustomFood,
            onLogFood = onLogFood,
            onDismiss = onDismiss,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
)
@Composable
internal fun CatalogPortionContent(
    item: UnifiedFoodItem,
    targetDate: LocalDate,
    initialMealSlot: MealSlot,
    showDismissAction: Boolean,
    onToggleFavorite: (UnifiedFoodItem) -> Unit,
    onEditCustomFood: ((Long) -> Unit)?,
    onSoftDeleteCustomFood: ((Long) -> Unit)?,
    onHardDeleteCustomFood: ((Long) -> Unit)?,
    onLogFood: (
        item: UnifiedFoodItem,
        quantity: Double,
        unit: String,
        grams: Double,
        mealSlot: MealSlot,
        notes: String,
    ) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    pinFooterBar: Boolean = false,
) {
    val foodKey = "${item.sourceType.name}_${item.id}"
    var lastAppliedFoodKey by rememberSaveable { mutableStateOf(foodKey) }
    val defaultUnit = item.defaultPortion?.unitLabel ?: "g"
    val defaultQuantityText = formatPortionInputNumber(
        item.defaultPortion?.defaultQuantity ?: 100.0,
    )

    var selectedSlot by rememberSaveable(initialMealSlot) { mutableStateOf(initialMealSlot) }
    var selectedUnit by rememberSaveable { mutableStateOf(defaultUnit) }
    val quantityState = rememberTextFieldState(initialText = defaultQuantityText)
    val notesState = rememberTextFieldState()
    var showNoteField by rememberSaveable { mutableStateOf(false) }
    var validationError by rememberSaveable { mutableStateOf<String?>(null) }
    var showDeleteActions by rememberSaveable { mutableStateOf(false) }

    SideEffect(foodKey, item.portions) {
        if (lastAppliedFoodKey != foodKey) {
            lastAppliedFoodKey = foodKey
            val nextUnit = item.defaultPortion?.unitLabel ?: "g"
            val nextQtyText = formatPortionInputNumber(
                item.defaultPortion?.defaultQuantity ?: 100.0,
            )
            selectedUnit = nextUnit
            quantityState.setTextAndPlaceCursorAtEnd(nextQtyText)
            validationError = null
            showDeleteActions = false
        } else {
            val normalizedSelected = PortionUnitNormalizer.normalizeUnitLabel(selectedUnit)
            val isUniversal = PortionUnitNormalizer.isGramUnit(normalizedSelected) ||
                normalizedSelected.equals("oz", ignoreCase = true)
            val stillExists = item.portions.any {
                PortionUnitNormalizer.normalizeUnitLabel(it.unitLabel)
                    .equals(normalizedSelected, ignoreCase = true)
            }
            if (!isUniversal && !stillExists) {
                val nextPortion = item.defaultPortion
                selectedUnit = nextPortion?.unitLabel ?: "g"
                val nextQtyText = formatPortionInputNumber(nextPortion?.defaultQuantity ?: 100.0)
                quantityState.setTextAndPlaceCursorAtEnd(nextQtyText)
                validationError = null
            }
        }
    }

    val availablePortions = remember(item.portions) {
        PortionUnitNormalizer.buildAvailablePortions(item.portions)
    }
    val effectiveUnit = remember(selectedUnit, item.portions) {
        val normalized = PortionUnitNormalizer.normalizeUnitLabel(selectedUnit)
        val isUniversal = PortionUnitNormalizer.isGramUnit(normalized) ||
            normalized.equals("oz", ignoreCase = true)
        val exists = item.portions.any {
            PortionUnitNormalizer.normalizeUnitLabel(it.unitLabel)
                .equals(normalized, ignoreCase = true)
        }
        if (isUniversal || exists) selectedUnit else (item.defaultPortion?.unitLabel ?: "g")
    }
    val activePortion = remember(availablePortions, effectiveUnit) {
        val normalized = PortionUnitNormalizer.normalizeUnitLabel(effectiveUnit)
        availablePortions.firstOrNull {
            it.unitLabel.equals(normalized, ignoreCase = true)
        } ?: availablePortions.firstOrNull {
            PortionUnitNormalizer.isGramUnit(it.unitLabel)
        } ?: availablePortions.first()
    }

    // Keep as State object so typing quantity only recomposes the Log CTA button text, not the entire sheet.
    val scaledKcalState = remember(quantityState, activePortion, item.kcalPer100g) {
        computedStateOf {
            val qty = parsePositivePortionDecimal(quantityState.text.toString()) ?: return@computedStateOf null
            val grams = (qty * activePortion.gramsPerUnit)
                .takeIf { it.isFinite() && it > 0.0 && it <= 1_000_000_000.0 }
                ?: return@computedStateOf null
            (item.kcalPer100g * (grams / 100.0)).roundToInt()
        }
    }
    val hasNotes by remember(notesState) {
        computedStateOf { notesState.text.isNotEmpty() }
    }

    val positiveErrorText = stringResource(R.string.portion_error_positive)
    val submitLog = {
        val qty = parsePositivePortionDecimal(quantityState.text.toString())
        val grams = computeTotalGramsForPortion(
            quantityText = quantityState.text.toString(),
            selectedUnit = effectiveUnit,
            portions = item.portions,
        )
        if (qty == null || grams == null) {
            validationError = positiveErrorText
        } else {
            validationError = null
            onLogFood(
                item,
                qty,
                effectiveUnit,
                grams,
                selectedSlot,
                notesState.text.toString().trim(),
            )
        }
    }

    val bodyContent: @Composable (Modifier) -> Unit = { bodyModifier ->
        Column(
            modifier = bodyModifier,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Header: badge, target date, food title, favorite/edit/delete
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top,
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FoodOriginBadge(sourceType = item.sourceType)
                            Text(
                                text = formatLocalizedDate(
                                    date = targetDate,
                                    pattern = "EEE, MMM d",
                                    locale = LocalLocale.current.platformLocale,
                                ),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            text = item.name,
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.semantics { heading() },
                        )
                        val distinctBrand = item.brand.trim().takeIf { brand ->
                            brand.isNotEmpty() && !item.name.contains(brand, ignoreCase = true)
                        }
                        if (distinctBrand != null) {
                            Text(
                                text = distinctBrand,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val favoriteLabel = stringResource(
                            if (item.isFavorite) {
                                R.string.portion_favorite_remove
                            } else {
                                R.string.portion_favorite_add
                            },
                        )
                        TooltipBox(
                            positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
                                TooltipAnchorPosition.Above,
                            ),
                            tooltip = {
                                PlainTooltip(caretShape = TooltipDefaults.caretShape()) {
                                    Text(favoriteLabel)
                                }
                            },
                            state = rememberTooltipState(),
                        ) {
                            IconToggleButton(
                                checked = item.isFavorite,
                                onCheckedChange = { onToggleFavorite(item) },
                                shapes = IconButtonDefaults.toggleableShapes(),
                            ) {
                                Icon(
                                    painter = painterResource(
                                        if (item.isFavorite) R.drawable.ic_star_filled else R.drawable.ic_star,
                                    ),
                                    contentDescription = favoriteLabel,
                                    tint = if (item.isFavorite) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                            }
                        }
                        if (item.sourceType == FoodOriginType.CUSTOM && onEditCustomFood != null) {
                            TooltipBox(
                                positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
                                    TooltipAnchorPosition.Above,
                                ),
                                tooltip = {
                                    PlainTooltip(caretShape = TooltipDefaults.caretShape()) {
                                        Text(stringResource(R.string.portion_edit_food))
                                    }
                                },
                                state = rememberTooltipState(),
                            ) {
                                IconButton(
                                    onClick = { onEditCustomFood(item.id) },
                                    shapes = IconButtonDefaults.shapes(),
                                ) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_edit),
                                        contentDescription = stringResource(R.string.portion_edit_custom_food_cd),
                                    )
                                }
                            }
                        }
                        if (item.sourceType == FoodOriginType.CUSTOM &&
                            (onSoftDeleteCustomFood != null || onHardDeleteCustomFood != null)
                        ) {
                            TooltipBox(
                                positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
                                    TooltipAnchorPosition.Above,
                                ),
                                tooltip = {
                                    PlainTooltip(caretShape = TooltipDefaults.caretShape()) {
                                        Text(stringResource(R.string.portion_archive_or_delete))
                                    }
                                },
                                state = rememberTooltipState(),
                            ) {
                                IconButton(
                                    onClick = { showDeleteActions = !showDeleteActions },
                                    shapes = IconButtonDefaults.shapes(),
                                ) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_delete),
                                        contentDescription = stringResource(R.string.portion_delete_options_cd),
                                    )
                                }
                            }
                        }
                    }
                }

                Text(
                    text = stringResource(
                        R.string.portion_per_100g_summary,
                        formatCatalogKcal(item.kcalPer100g.roundToInt()),
                        formatMacro(item.proteinPer100g),
                        formatMacro(item.carbsPer100g),
                        formatMacro(item.fatPer100g),
                    ),
                    style = DataNumeralSmallStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            AnimatedVisibility(
                visible = showDeleteActions && item.sourceType == FoodOriginType.CUSTOM,
                enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) +
                    expandVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
                    shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
            ) {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (onSoftDeleteCustomFood != null) {
                            TextButton(
                                onClick = {
                                    showDeleteActions = false
                                    onSoftDeleteCustomFood(item.id)
                                },
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_archive),
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.portion_archive),
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                )
                            }
                        }
                        if (onHardDeleteCustomFood != null) {
                            TextButton(
                                onClick = {
                                    showDeleteActions = false
                                    onHardDeleteCustomFood(item.id)
                                },
                            ) {
                                Text(
                                    text = stringResource(R.string.portion_delete_permanently),
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    style = MaterialTheme.typography.labelLargeEmphasized,
                                )
                            }
                        }
                    }
                }
            }

            MealSlotSelector(
                selectedSlot = selectedSlot,
                onSelectSlot = { selectedSlot = it },
            )

            PortionInputSection(
                foodName = item.name,
                kcalPer100g = item.kcalPer100g,
                proteinPer100g = item.proteinPer100g,
                carbsPer100g = item.carbsPer100g,
                fatPer100g = item.fatPer100g,
                portions = item.portions,
                quantityState = quantityState,
                selectedUnit = effectiveUnit,
                onSelectUnit = { newUnit, convertedQuantityText ->
                    selectedUnit = newUnit
                    quantityState.setTextAndPlaceCursorAtEnd(convertedQuantityText)
                    validationError = null
                },
                validationError = validationError,
                onClearError = { validationError = null },
                imeAction = if (showNoteField) ImeAction.Next else ImeAction.Done,
                fadeSurfaceColor = MaterialTheme.colorScheme.surfaceContainerLow,
            )

            // Quiet optional note toggle
            if (!showNoteField && !hasNotes) {
                TextButton(
                    onClick = { showNoteField = true },
                    shapes = ButtonDefaults.shapes(),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_add),
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.portion_add_note))
                }
            }

            AnimatedVisibility(
                visible = showNoteField || hasNotes,
                enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) +
                    expandVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
                    shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
            ) {
                val fieldColors = TextFieldDefaults.tonalColors().copy(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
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

            if (!pinFooterBar) {
                CatalogActionButtonsRow(
                    showDismissAction = showDismissAction,
                    scaledKcalProvider = { scaledKcalState.value },
                    onDismiss = onDismiss,
                    onSubmit = submitLog,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }

    if (pinFooterBar) {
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
                    .padding(horizontal = 20.dp, vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                bodyContent(
                    Modifier
                        .fillMaxWidth()
                        .widthIn(max = 420.dp),
                )
                Spacer(modifier = Modifier.height(8.dp))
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
                    CatalogActionButtonsRow(
                        showDismissAction = showDismissAction,
                        scaledKcalProvider = { scaledKcalState.value },
                        onDismiss = onDismiss,
                        onSubmit = submitLog,
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 460.dp)
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                    )
                }
            }
        }
    } else {
        bodyContent(modifier)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CatalogActionButtonsRow(
    showDismissAction: Boolean,
    scaledKcalProvider: () -> Int?,
    onDismiss: () -> Unit,
    onSubmit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val buttonHeight = ButtonDefaults.MediumContainerHeight
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (showDismissAction) {
            OutlinedButton(
                onClick = onDismiss,
                shapes = ButtonDefaults.shapesFor(buttonHeight),
                contentPadding = ButtonDefaults.contentPaddingFor(buttonHeight),
                modifier = Modifier
                    .weight(0.9f)
                    .height(buttonHeight),
            ) {
                Text(
                    text = stringResource(R.string.portion_cancel),
                    style = ButtonDefaults.textStyleFor(buttonHeight),
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
        Button(
            onClick = onSubmit,
            shapes = ButtonDefaults.shapesFor(buttonHeight),
            contentPadding = ButtonDefaults.contentPaddingFor(buttonHeight),
            modifier = Modifier
                .weight(if (showDismissAction) 1.3f else 1f)
                .height(buttonHeight),
        ) {
            val scaledKcal = scaledKcalProvider()
            Text(
                text = if (scaledKcal != null) {
                    stringResource(R.string.portion_log_with_kcal, formatCatalogKcal(scaledKcal))
                } else {
                    stringResource(R.string.portion_log_action)
                },
                style = ButtonDefaults.textStyleFor(buttonHeight),
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

internal fun formatCatalogKcal(value: Int): String {
    return formatLocalizedInteger(value)
}

@Composable
internal fun FoodOriginBadge(
    sourceType: FoodOriginType,
    modifier: Modifier = Modifier,
) {
    val containerColor = when (sourceType) {
        FoodOriginType.CATALOG -> MaterialTheme.colorScheme.surfaceContainerHighest
        FoodOriginType.CUSTOM -> MaterialTheme.colorScheme.secondaryContainer
    }
    val contentColor = when (sourceType) {
        FoodOriginType.CATALOG -> MaterialTheme.colorScheme.onSurfaceVariant
        FoodOriginType.CUSTOM -> MaterialTheme.colorScheme.onSecondaryContainer
    }
    val labelRes = when (sourceType) {
        FoodOriginType.CATALOG -> R.string.catalog_badge_usda
        FoodOriginType.CUSTOM -> R.string.catalog_badge_custom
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
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

@FormFactorPreviews
@Composable
private fun CatalogPortionContentFormFactorPreview() {
    KcalioTheme(dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
            CatalogPortionContent(
                item = UnifiedFoodItem(
                    sourceType = FoodOriginType.CATALOG,
                    id = 90000001L,
                    name = "Jollibee Chickenjoy Original (1 pc, with skin)",
                    brand = "Jollibee",
                    kcalPer100g = 268.0,
                    proteinPer100g = 20.5,
                    carbsPer100g = 10.2,
                    fatPer100g = 16.2,
                    portions = listOf(
                        FoodPortion(id = 1L, unitLabel = "piece", gramsPerUnit = 120.0, defaultQuantity = 1.0, sortOrder = 0),
                        FoodPortion(id = 2L, unitLabel = "bucket", gramsPerUnit = 960.0, defaultQuantity = 1.0, sortOrder = 1),
                    ),
                    isFavorite = true,
                ),
                targetDate = LocalDate.of(2026, 12, 29),
                initialMealSlot = MealSlot.LUNCH,
                showDismissAction = true,
                pinFooterBar = true,
                onToggleFavorite = {},
                onEditCustomFood = null,
                onSoftDeleteCustomFood = null,
                onHardDeleteCustomFood = null,
                onLogFood = { _, _, _, _, _, _ -> },
                onDismiss = {},
            )
        }
    }
}
