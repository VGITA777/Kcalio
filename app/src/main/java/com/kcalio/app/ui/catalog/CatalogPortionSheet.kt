package com.kcalio.app.ui.catalog

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kcalio.app.R
import com.kcalio.app.domain.model.FoodOriginType
import com.kcalio.app.domain.model.MealSlot
import com.kcalio.app.domain.model.UnifiedFoodItem
import com.kcalio.app.ui.components.horizontalFadingEdge
import com.kcalio.app.ui.diary.MealSlotSelector
import com.kcalio.app.ui.diary.formatInputNumber
import com.kcalio.app.ui.diary.formatMacro
import com.kcalio.app.ui.diary.formatServingChipLabel
import com.kcalio.app.ui.diary.formatServingRatioBadge
import com.kcalio.app.ui.diary.parseNonNegativeDecimal
import com.kcalio.app.ui.diary.parsePositiveDecimal
import com.kcalio.app.ui.theme.DataNumeralMediumStyle
import com.kcalio.app.ui.theme.DataNumeralSmallStyle
import com.kcalio.app.ui.theme.DataNumeralTitleStyle
import com.kcalio.app.ui.theme.HeroKcalNumeralStyle
import com.kcalio.app.ui.theme.KcalioTheme
import com.kcalio.app.ui.theme.MacroColorRole
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private val PortionDateFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("EEE, MMM d", Locale.getDefault())

private sealed interface CatalogPresetAction {
    data class SetGrams(val grams: Double) : CatalogPresetAction
    data class AddGrams(val deltaGrams: Double) : CatalogPresetAction
}

private data class CatalogPortionPreset(
    val id: String,
    val label: String,
    val action: CatalogPresetAction,
)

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
    onLogFood: (item: UnifiedFoodItem, mealSlot: MealSlot, grams: Double, notes: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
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
    onLogFood: (item: UnifiedFoodItem, mealSlot: MealSlot, grams: Double, notes: String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    pinFooterBar: Boolean = false,
) {
    key(item.sourceType, item.id) {
        var selectedSlot by rememberSaveable(initialMealSlot) { mutableStateOf(initialMealSlot) }
        val gramsState = rememberTextFieldState(
            initialText = formatInputNumber(item.defaultServingGrams),
        )
        val notesState = rememberTextFieldState()
        var showNoteField by rememberSaveable { mutableStateOf(false) }
        var validationError by rememberSaveable { mutableStateOf<String?>(null) }
        var showDeleteActions by rememberSaveable { mutableStateOf(false) }

        val parsedGrams = parsePositiveDecimal(gramsState.text.toString())
        val scaledKcal = parsedGrams?.let { grams ->
            (item.kcalPer100g * (grams / 100.0)).roundToInt()
        }
        val fieldColors = TextFieldDefaults.tonalColors().copy(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        )

        val submitLog = {
            val grams = parsePositiveDecimal(gramsState.text.toString())
            if (grams == null) {
                validationError = "Enter a portion greater than 0 g."
            } else {
                validationError = null
                onLogFood(
                    item,
                    selectedSlot,
                    grams,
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
                                    text = targetDate.format(PortionDateFormatter),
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
                            TooltipBox(
                                positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
                                    TooltipAnchorPosition.Above,
                                ),
                                tooltip = {
                                    PlainTooltip(caretShape = TooltipDefaults.caretShape()) {
                                        Text(if (item.isFavorite) "Remove favorite" else "Mark favorite")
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
                                        contentDescription = if (item.isFavorite) {
                                            "Remove favorite"
                                        } else {
                                            "Mark favorite"
                                        },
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
                                            Text("Edit food")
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
                                            contentDescription = "Edit custom food",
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
                                            Text("Archive or delete")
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
                                            contentDescription = "Delete custom food options",
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Text(
                        text = "Per 100g: ${item.kcalPer100g.roundToInt()} kcal · " +
                            "P ${formatMacro(item.proteinPer100g)}g · " +
                            "C ${formatMacro(item.carbsPer100g)}g · " +
                            "F ${formatMacro(item.fatPer100g)}g",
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
                                        text = "Archive",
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
                                        text = "Delete permanently",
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

                // Hero live nutrition readout card
                CatalogPortionHeroCard(
                    item = item,
                    grams = parsedGrams,
                )

                // Amount input with crisp "g" pill badge
                TextField(
                    state = gramsState,
                    label = { Text("Amount") },
                    textStyle = DataNumeralTitleStyle,
                    inputTransformation = CatalogDecimalInputTransformation(),
                    trailingIcon = {
                        Surface(
                            shape = CircleShape,
                            color = if (validationError != null) {
                                MaterialTheme.colorScheme.errorContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                            modifier = Modifier.padding(end = 8.dp),
                        ) {
                            Text(
                                text = "g",
                                style = DataNumeralSmallStyle,
                                color = if (validationError != null) {
                                    MaterialTheme.colorScheme.onErrorContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                    },
                    isError = validationError != null,
                    lineLimits = TextFieldLineLimits.SingleLine,
                    shape = TextFieldDefaults.roundedShape,
                    colors = fieldColors,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Decimal,
                        imeAction = if (showNoteField) ImeAction.Next else ImeAction.Done,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )

                AnimatedVisibility(
                    visible = validationError != null,
                    enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) +
                        expandVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                    exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
                        shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                ) {
                    Text(
                        text = validationError.orEmpty(),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }

                // Single-row fading-edge quick portion presets
                val presets = remember(item.defaultServingLabel, item.defaultServingGrams) {
                    buildCatalogPortionPresets(
                        servingLabel = item.defaultServingLabel,
                        servingGrams = item.defaultServingGrams,
                    )
                }
                val presetListState = rememberLazyListState()
                val presetHeight = ButtonDefaults.ExtraSmallContainerHeight

                LazyRow(
                    state = presetListState,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalFadingEdge(listState = presetListState),
                ) {
                    items(
                        items = presets,
                        key = { it.id },
                        contentType = { "portion_preset" },
                    ) { preset ->
                        val isActiveExact = when (val action = preset.action) {
                            is CatalogPresetAction.SetGrams ->
                                parsedGrams != null && abs(parsedGrams - action.grams) < 0.05
                            is CatalogPresetAction.AddGrams -> false
                        }
                        val onPresetClick = {
                            val nextGrams = when (val action = preset.action) {
                                is CatalogPresetAction.SetGrams -> action.grams
                                is CatalogPresetAction.AddGrams ->
                                    (parseNonNegativeDecimal(gramsState.text.toString()) ?: 0.0) + action.deltaGrams
                            }
                            gramsState.setTextAndPlaceCursorAtEnd(formatInputNumber(nextGrams))
                            validationError = null
                        }
                        if (isActiveExact) {
                            FilledTonalButton(
                                onClick = onPresetClick,
                                shape = ButtonDefaults.squareShape,
                                contentPadding = ButtonDefaults.contentPaddingFor(presetHeight),
                                modifier = Modifier.heightIn(min = 40.dp),
                            ) {
                                Text(
                                    text = preset.label,
                                    style = DataNumeralSmallStyle,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        } else {
                            OutlinedButton(
                                onClick = onPresetClick,
                                shape = ButtonDefaults.squareShape,
                                contentPadding = ButtonDefaults.contentPaddingFor(presetHeight),
                                modifier = Modifier.heightIn(min = 40.dp),
                            ) {
                                Text(
                                    text = preset.label,
                                    style = DataNumeralSmallStyle,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }
                }

                // Quiet optional note toggle
                if (!showNoteField && notesState.text.isEmpty()) {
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
                        Text("Add note (optional)")
                    }
                }

                AnimatedVisibility(
                    visible = showNoteField || notesState.text.isNotEmpty(),
                    enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) +
                        expandVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                    exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
                        shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                ) {
                    TextField(
                        state = notesState,
                        label = { Text("Note (optional)") },
                        placeholder = { Text("e.g., extra gravy, grilled") },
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
                        scaledKcal = scaledKcal,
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
                            scaledKcal = scaledKcal,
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
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CatalogActionButtonsRow(
    showDismissAction: Boolean,
    scaledKcal: Int?,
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
                    text = "Cancel",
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
            Text(
                text = if (scaledKcal != null) {
                    "Log · ${formatCatalogKcal(scaledKcal)} kcal"
                } else {
                    "Log food"
                },
                style = ButtonDefaults.textStyleFor(buttonHeight),
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CatalogPortionHeroCard(
    item: UnifiedFoodItem,
    grams: Double?,
    modifier: Modifier = Modifier,
) {
    val macroColors = KcalioTheme.macroColors
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier.fillMaxWidth(),
    ) {
        if (grams == null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_nutrition),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = "Enter an amount above 0 g to calculate calories and macros.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            val scale = grams / 100.0
            val targetKcal = (item.kcalPer100g * scale).roundToInt().coerceAtLeast(0)
            val animatedKcal by animateIntAsState(
                targetValue = targetKcal,
                animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
                label = "catalog_scaled_kcal",
            )
            val scaledProtein = item.proteinPer100g * scale
            val scaledCarbs = item.carbsPer100g * scale
            val scaledFat = item.fatPer100g * scale
            val ratioBadge = formatServingRatioBadge(
                grams = grams,
                defaultServingGrams = item.defaultServingGrams,
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top,
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = formatCatalogKcal(animatedKcal.coerceAtLeast(0)),
                            style = HeroKcalNumeralStyle.copy(
                                fontSize = 36.sp,
                                lineHeight = 42.sp,
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.alignByBaseline(),
                        )
                        Text(
                            text = "kcal",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.alignByBaseline(),
                        )
                    }

                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                    ) {
                        Text(
                            text = ratioBadge,
                            style = DataNumeralSmallStyle,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CatalogMacroCapsule(
                        label = "Protein",
                        grams = scaledProtein,
                        role = macroColors.protein,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    )
                    CatalogMacroCapsule(
                        label = "Carbs",
                        grams = scaledCarbs,
                        role = macroColors.carbs,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    )
                    CatalogMacroCapsule(
                        label = "Fat",
                        grams = scaledFat,
                        role = macroColors.fat,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    )
                }
            }
        }
    }
}

@Composable
private fun CatalogMacroCapsule(
    label: String,
    grams: Double,
    role: MacroColorRole,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        modifier = modifier.semantics(mergeDescendants = true) {},
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(role.color)
                        .semantics { hideFromAccessibility() },
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            Text(
                text = "${formatMacro(grams)}g",
                style = DataNumeralMediumStyle,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
            )
        }
    }
}

private class CatalogDecimalInputTransformation : InputTransformation {
    override fun TextFieldBuffer.transformInput() {
        val current = asCharSequence()
        var separators = 0
        val valid = current.length <= 7 && current.all { ch ->
            when {
                ch.isDigit() -> true
                ch == '.' || ch == ',' -> {
                    separators += 1
                    separators <= 1
                }
                else -> false
            }
        }
        if (!valid) {
            revertAllChanges()
        }
    }
}

private fun buildCatalogPortionPresets(
    servingLabel: String,
    servingGrams: Double,
): List<CatalogPortionPreset> {
    val presets = mutableListOf<CatalogPortionPreset>()
    val serving = servingGrams.takeIf { it > 0.0 } ?: 100.0
    val seenExact = mutableListOf<Double>()

    fun addExactIfNew(id: String, label: String, grams: Double) {
        if (grams <= 0.0) return
        if (seenExact.any { abs(it - grams) < 0.05 }) return
        seenExact.add(grams)
        presets.add(CatalogPortionPreset(id = id, label = label, action = CatalogPresetAction.SetGrams(grams)))
    }

    addExactIfNew(
        id = "serving_1x",
        label = formatServingChipLabel(servingLabel, serving),
        grams = serving,
    )
    if (serving >= 10.0) {
        val half = serving * 0.5
        addExactIfNew(
            id = "serving_half",
            label = "½× · ${formatInputNumber(half)}g",
            grams = half,
        )
    }
    val twice = serving * 2.0
    addExactIfNew(
        id = "serving_2x",
        label = "2× · ${formatInputNumber(twice)}g",
        grams = twice,
    )
    addExactIfNew(
        id = "grams_100",
        label = "100g",
        grams = 100.0,
    )
    presets.add(CatalogPortionPreset(id = "add_50", label = "+50g", action = CatalogPresetAction.AddGrams(50.0)))
    presets.add(CatalogPortionPreset(id = "add_100", label = "+100g", action = CatalogPresetAction.AddGrams(100.0)))
    return presets
}

internal fun formatCatalogKcal(value: Int): String {
    return NumberFormat.getIntegerInstance(Locale.getDefault()).format(value)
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

@Preview(name = "Catalog Portion Light", widthDp = 412, heightDp = 760, showBackground = true)
@Composable
private fun CatalogPortionContentLightPreview() {
    KcalioTheme(darkTheme = false, dynamicColor = false) {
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
                    defaultServingLabel = "1 pc",
                    defaultServingGrams = 120.0,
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
                onLogFood = { _, _, _, _ -> },
                onDismiss = {},
            )
        }
    }
}
