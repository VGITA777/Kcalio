package com.kcalio.app.ui.diary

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.kcalio.app.domain.model.MealSlot
import com.kcalio.app.domain.model.PortionUnitNormalizer
import com.kcalio.app.domain.model.StandardPortionUnit
import com.kcalio.app.ui.components.FormFactorPreviews
import com.kcalio.app.ui.components.PresetUnitSelectorTray
import com.kcalio.app.ui.components.SharedInputTransformations
import com.kcalio.app.ui.components.UnitFieldTrigger
import com.kcalio.app.ui.theme.DataNumeralMediumStyle
import com.kcalio.app.ui.theme.KcalioTheme

private const val CUSTOM_QUICK_UNIT_SENTINEL = "__custom__"
private val QUICK_ADD_COMMON_UNITS = listOf(
    "serving",
    "piece",
    "slice",
    "cup",
    "bowl",
    "tbsp",
    "tsp",
    "pack",
)
private val QUICK_ADD_WEIGHT_VOLUME_UNITS = listOf("g", "oz", "ml")

@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
)
@Composable
fun QuickAddSheet(
    initialMealSlot: MealSlot,
    onDismiss: () -> Unit,
    onSubmit: (
        mealSlot: MealSlot,
        foodName: String,
        kcal: Double,
        proteinG: Double,
        carbsG: Double,
        fatG: Double,
        grams: Double,
        notes: String,
        portionQuantity: Double?,
        portionUnit: String?,
    ) -> Unit,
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
        QuickAddContent(
            initialMealSlot = initialMealSlot,
            onDismiss = onDismiss,
            onSubmit = onSubmit,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun QuickAddContent(
    initialMealSlot: MealSlot,
    onDismiss: () -> Unit,
    onSubmit: (
        mealSlot: MealSlot,
        foodName: String,
        kcal: Double,
        proteinG: Double,
        carbsG: Double,
        fatG: Double,
        grams: Double,
        notes: String,
        portionQuantity: Double?,
        portionUnit: String?,
    ) -> Unit,
    modifier: Modifier = Modifier,
    initialUnitMenuExpanded: Boolean = false,
) {
    var selectedSlot by rememberSaveable(initialMealSlot) { mutableStateOf(initialMealSlot) }
    var selectedUnitPreset by rememberSaveable { mutableStateOf("serving") }
    var unitMenuExpanded by rememberSaveable { mutableStateOf(initialUnitMenuExpanded) }

    val foodNameState = rememberTextFieldState()
    val kcalState = rememberTextFieldState()
    val proteinState = rememberTextFieldState(initialText = "0")
    val carbsState = rememberTextFieldState(initialText = "0")
    val fatState = rememberTextFieldState(initialText = "0")
    val portionQuantityState = rememberTextFieldState()
    val customUnitState = rememberTextFieldState()
    val gramsState = rememberTextFieldState()
    val notesState = rememberTextFieldState()

    var validationError by rememberSaveable { mutableStateOf<String?>(null) }

    // Keep as State holder so typing in customUnitState doesn't recompose the entire sheet.
    val unitTriggerLabelState = remember(selectedUnitPreset, customUnitState) {
        computedStateOf {
            if (selectedUnitPreset == CUSTOM_QUICK_UNIT_SENTINEL) {
                customUnitState.text.toString().trim().ifBlank { "Custom" }
            } else {
                selectedUnitPreset
            }
        }
    }

    // Only run auto-grams observation for weight presets ("g" / "oz") where conversion applies.
    if (selectedUnitPreset == "g" || selectedUnitPreset == "oz") {
        LaunchedEffect(portionQuantityState, selectedUnitPreset) {
            snapshotFlow { portionQuantityState.text.toString() }.collect { qtyText ->
                val autoGrams = computeQuickAddAutoGrams(
                    qtyRaw = qtyText,
                    unit = selectedUnitPreset,
                )
                if (autoGrams != null) {
                    val formatted = formatInputNumber(autoGrams)
                    if (gramsState.text.toString() != formatted) {
                        gramsState.setTextAndPlaceCursorAtEnd(formatted)
                    }
                }
            }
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

    Column(
        modifier = modifier
            .fillMaxWidth()
            .imePadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Scrollable sheet body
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
                Text(
                    text = "Quick add food",
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.semantics { heading() },
                )

                MealSlotSelector(
                    selectedSlot = selectedSlot,
                    onSelectSlot = { selectedSlot = it },
                )

                TextField(
                    state = foodNameState,
                    label = { Text("Food name") },
                    placeholder = { Text("e.g., Greek yogurt bowl") },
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
                    state = kcalState,
                    label = { Text("Calories (kcal)") },
                    placeholder = { Text("e.g., 280") },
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

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TextField(
                        state = proteinState,
                        label = { Text("Protein (g)") },
                        inputTransformation = SharedInputTransformations.Decimal9,
                        lineLimits = TextFieldLineLimits.SingleLine,
                        shape = TextFieldDefaults.roundedShape,
                        colors = fieldColors,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Decimal,
                            imeAction = ImeAction.Next,
                        ),
                        modifier = Modifier.weight(1f),
                    )
                    TextField(
                        state = carbsState,
                        label = { Text("Carbs (g)") },
                        inputTransformation = SharedInputTransformations.Decimal9,
                        lineLimits = TextFieldLineLimits.SingleLine,
                        shape = TextFieldDefaults.roundedShape,
                        colors = fieldColors,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Decimal,
                            imeAction = ImeAction.Next,
                        ),
                        modifier = Modifier.weight(1f),
                    )
                    TextField(
                        state = fatState,
                        label = { Text("Fat (g)") },
                        inputTransformation = SharedInputTransformations.Decimal9,
                        lineLimits = TextFieldLineLimits.SingleLine,
                        shape = TextFieldDefaults.roundedShape,
                        colors = fieldColors,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Decimal,
                            imeAction = ImeAction.Next,
                        ),
                        modifier = Modifier.weight(1f),
                    )
                }

                // Portion (optional) Quantity + Unit picker
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Portion (optional)",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextField(
                            state = portionQuantityState,
                            label = { Text("Quantity") },
                            placeholder = { Text("e.g., 2") },
                            textStyle = DataNumeralMediumStyle,
                            inputTransformation = SharedInputTransformations.Decimal9,
                            lineLimits = TextFieldLineLimits.SingleLine,
                            shape = TextFieldDefaults.roundedShape,
                            colors = fieldColors,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Decimal,
                                imeAction = ImeAction.Next,
                            ),
                            modifier = Modifier.weight(1f),
                        )

                        QuickAddUnitTriggerSlot(
                            labelProvider = { unitTriggerLabelState.value },
                            expanded = unitMenuExpanded,
                            onClick = { unitMenuExpanded = !unitMenuExpanded },
                            modifier = Modifier.weight(0.92f),
                        )
                    }

                    PresetUnitSelectorTray(
                        expanded = unitMenuExpanded,
                        selectedUnitKey = selectedUnitPreset,
                        commonUnits = QUICK_ADD_COMMON_UNITS,
                        weightVolumeUnits = QUICK_ADD_WEIGHT_VOLUME_UNITS,
                        customUnitKey = CUSTOM_QUICK_UNIT_SENTINEL,
                        onSelectUnit = { unit ->
                            selectedUnitPreset = unit
                            unitMenuExpanded = false
                            validationError = null
                        },
                    )

                    AnimatedVisibility(
                        visible = selectedUnitPreset == CUSTOM_QUICK_UNIT_SENTINEL,
                        enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) +
                            expandVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                        exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
                            shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                    ) {
                        TextField(
                            state = customUnitState,
                            label = { Text("Custom unit (e.g., bottle, stick)") },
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
                }

                TextField(
                    state = gramsState,
                    label = { Text("Weight in grams (optional)") },
                    placeholder = { Text("0") },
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

                TextField(
                    state = notesState,
                    label = { Text("Notes (optional)") },
                    lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 3),
                    shape = TextFieldDefaults.roundedShape,
                    colors = fieldColors,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Sentences,
                        imeAction = ImeAction.Done,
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
                        style = MaterialTheme.typography.bodyMedium,
                    )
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
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 460.dp)
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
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
                    Button(
                        onClick = {
                            val resolvedPortionUnit = if (selectedUnitPreset == CUSTOM_QUICK_UNIT_SENTINEL) {
                                customUnitState.text.toString().trim()
                            } else {
                                selectedUnitPreset
                            }
                            val result = resolveQuickAddSubmission(
                                foodNameRaw = foodNameState.text.toString(),
                                kcalRaw = kcalState.text.toString(),
                                proteinRaw = proteinState.text.toString(),
                                carbsRaw = carbsState.text.toString(),
                                fatRaw = fatState.text.toString(),
                                gramsRaw = gramsState.text.toString(),
                                portionQtyRaw = portionQuantityState.text.toString(),
                                portionUnitRaw = resolvedPortionUnit,
                                notesRaw = notesState.text.toString(),
                            )
                            when (result) {
                                is QuickAddValidationResult.Error -> {
                                    validationError = result.message
                                }
                                is QuickAddValidationResult.Success -> {
                                    validationError = null
                                    onSubmit(
                                        selectedSlot,
                                        result.foodName,
                                        result.kcal,
                                        result.proteinG,
                                        result.carbsG,
                                        result.fatG,
                                        result.grams,
                                        result.notes,
                                        result.portionQuantity,
                                        result.portionUnit,
                                    )
                                }
                            }
                        },
                        shapes = ButtonDefaults.shapesFor(buttonHeight),
                        contentPadding = ButtonDefaults.contentPaddingFor(buttonHeight),
                        modifier = Modifier
                            .weight(1.3f)
                            .height(buttonHeight),
                    ) {
                        Text(
                            text = "Add entry",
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

internal fun computeQuickAddAutoGrams(qtyRaw: String, unit: String): Double? {
    val qty = parsePositiveDecimal(qtyRaw) ?: return null
    val normalized = PortionUnitNormalizer.normalizeUnitLabel(unit)
    return when (normalized) {
        StandardPortionUnit.GRAM.singular -> qty
        StandardPortionUnit.OUNCE.singular -> qty * (StandardPortionUnit.OUNCE.fixedGrams ?: 28.3495)
        else -> null
    }
}

internal sealed interface QuickAddValidationResult {
    data class Success(
        val foodName: String,
        val kcal: Double,
        val proteinG: Double,
        val carbsG: Double,
        val fatG: Double,
        val grams: Double,
        val notes: String,
        val portionQuantity: Double?,
        val portionUnit: String?,
    ) : QuickAddValidationResult

    data class Error(val message: String) : QuickAddValidationResult
}

internal fun resolveQuickAddSubmission(
    foodNameRaw: String,
    kcalRaw: String,
    proteinRaw: String,
    carbsRaw: String,
    fatRaw: String,
    gramsRaw: String,
    portionQtyRaw: String,
    portionUnitRaw: String,
    notesRaw: String,
): QuickAddValidationResult {
    val name = foodNameRaw.trim()
    val kcal = parseNonNegativeDecimal(kcalRaw)
    val protein = parseNonNegativeDecimal(proteinRaw.ifBlank { "0" })
    val carbs = parseNonNegativeDecimal(carbsRaw.ifBlank { "0" })
    val fat = parseNonNegativeDecimal(fatRaw.ifBlank { "0" })
    val gramsParsed = parseNonNegativeDecimal(gramsRaw.ifBlank { "0" })

    if (name.isBlank()) {
        return QuickAddValidationResult.Error("Enter a food name.")
    }
    if (kcal == null) {
        return QuickAddValidationResult.Error("Enter a valid non-negative calorie value.")
    }
    if (protein == null || carbs == null || fat == null) {
        return QuickAddValidationResult.Error("Macros must be valid non-negative numbers.")
    }
    if (gramsParsed == null) {
        return QuickAddValidationResult.Error("Grams must be a valid non-negative number.")
    }

    val qtyTrimmed = portionQtyRaw.trim()
    val resolvedPortionQty: Double?
    val resolvedPortionUnit: String?
    var finalGrams = gramsParsed

    if (qtyTrimmed.isEmpty()) {
        resolvedPortionQty = null
        resolvedPortionUnit = null
    } else {
        val parsedQty = parsePositiveDecimal(qtyTrimmed)
            ?: return QuickAddValidationResult.Error("Portion quantity must be greater than 0.")
        val normalizedUnit = PortionUnitNormalizer.normalizeUnitLabel(portionUnitRaw)
        if (normalizedUnit.isBlank()) {
            return QuickAddValidationResult.Error("Enter a portion unit name.")
        }
        if (PortionUnitNormalizer.isGramUnit(normalizedUnit)) {
            resolvedPortionQty = null
            resolvedPortionUnit = null
            if (gramsRaw.isBlank()) {
                finalGrams = parsedQty
            }
        } else {
            resolvedPortionQty = parsedQty
            resolvedPortionUnit = normalizedUnit
            if (gramsRaw.isBlank() && normalizedUnit == StandardPortionUnit.OUNCE.singular) {
                finalGrams = parsedQty * (StandardPortionUnit.OUNCE.fixedGrams ?: 28.3495)
            }
        }
    }

    return QuickAddValidationResult.Success(
        foodName = name,
        kcal = kcal,
        proteinG = protein,
        carbsG = carbs,
        fatG = fat,
        grams = finalGrams,
        notes = notesRaw.trim(),
        portionQuantity = resolvedPortionQty,
        portionUnit = resolvedPortionUnit,
    )
}

@Composable
private fun QuickAddUnitTriggerSlot(
    labelProvider: () -> String,
    expanded: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    UnitFieldTrigger(
        selectedUnitLabel = labelProvider(),
        expanded = expanded,
        onClick = onClick,
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun MealSlotSelector(
    selectedSlot: MealSlot,
    onSelectSlot: (MealSlot) -> Unit,
    modifier: Modifier = Modifier,
) {
    val slots = MealSlot.entries
    val colors = ToggleButtonDefaults.colors(
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        checkedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
        checkedContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    )

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
    ) {
        slots.forEachIndexed { index, slot ->
            val selected = selectedSlot == slot
            val shapes = when (index) {
                0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                slots.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
            }
            val weight = if (slot == MealSlot.BREAKFAST) 1.24f else 1f
            ToggleButton(
                checked = selected,
                onCheckedChange = { onSelectSlot(slot) },
                shapes = shapes,
                colors = colors,
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 10.dp),
                modifier = Modifier
                    .weight(weight)
                    .heightIn(min = 48.dp)
                    .semantics { role = Role.RadioButton },
            ) {
                Text(
                    text = slot.displayName,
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

internal fun parseNonNegativeDecimal(raw: String): Double? {
    val parsed = raw.trim().replace(',', '.').toDoubleOrNull() ?: return null
    return parsed.takeIf { it.isFinite() && it >= 0.0 && it <= 1_000_000_000.0 }
}

internal fun parsePositiveDecimal(raw: String): Double? {
    val parsed = raw.trim().replace(',', '.').toDoubleOrNull() ?: return null
    return parsed.takeIf { it.isFinite() && it > 0.0 && it <= 1_000_000_000.0 }
}

@Preview(name = "Quick Add Light", widthDp = 412, heightDp = 960, showBackground = true)
@Composable
private fun QuickAddLightPreview() {
    KcalioTheme(darkTheme = false, dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
            QuickAddContent(
                initialMealSlot = MealSlot.BREAKFAST,
                onDismiss = {},
                onSubmit = { _, _, _, _, _, _, _, _, _, _ -> },
            )
        }
    }
}

@Preview(name = "Quick Add Unit Picker Open Light", widthDp = 412, heightDp = 960, showBackground = true)
@Composable
private fun QuickAddUnitPickerOpenLightPreview() {
    KcalioTheme(darkTheme = false, dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
            QuickAddContent(
                initialMealSlot = MealSlot.BREAKFAST,
                initialUnitMenuExpanded = true,
                onDismiss = {},
                onSubmit = { _, _, _, _, _, _, _, _, _, _ -> },
            )
        }
    }
}

@Preview(name = "Quick Add Unit Picker Open Dark", widthDp = 360, heightDp = 960, showBackground = true)
@Composable
private fun QuickAddUnitPickerOpenDarkPreview() {
    KcalioTheme(darkTheme = true, dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
            QuickAddContent(
                initialMealSlot = MealSlot.LUNCH,
                initialUnitMenuExpanded = true,
                onDismiss = {},
                onSubmit = { _, _, _, _, _, _, _, _, _, _ -> },
            )
        }
    }
}

@FormFactorPreviews
@Composable
private fun QuickAddFormFactorsPreview() {
    KcalioTheme(darkTheme = true, dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
            QuickAddContent(
                initialMealSlot = MealSlot.LUNCH,
                onDismiss = {},
                onSubmit = { _, _, _, _, _, _, _, _, _, _ -> },
            )
        }
    }
}

@Preview(name = "Meal Slot Selector Compact Light", widthDp = 360, showBackground = true)
@Composable
private fun MealSlotSelectorPreview() {
    KcalioTheme(darkTheme = false, dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
            Column(
                modifier = Modifier.padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                MealSlotSelector(selectedSlot = MealSlot.BREAKFAST, onSelectSlot = {})
                MealSlotSelector(selectedSlot = MealSlot.LUNCH, onSelectSlot = {})
                MealSlotSelector(selectedSlot = MealSlot.SNACKS, onSelectSlot = {})
            }
        }
    }
}

@Preview(name = "Meal Slot Selector Compact Dark", widthDp = 360, showBackground = true)
@Composable
private fun MealSlotSelectorDarkPreview() {
    KcalioTheme(darkTheme = true, dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
            Column(
                modifier = Modifier.padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                MealSlotSelector(selectedSlot = MealSlot.BREAKFAST, onSelectSlot = {})
                MealSlotSelector(selectedSlot = MealSlot.DINNER, onSelectSlot = {})
            }
        }
    }
}
