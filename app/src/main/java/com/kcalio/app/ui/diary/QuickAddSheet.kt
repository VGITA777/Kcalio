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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
import com.kcalio.app.ui.theme.KcalioTheme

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
    ) -> Unit,
) {
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    var selectedSlot by rememberSaveable(initialMealSlot) { mutableStateOf(initialMealSlot) }

    val foodNameState = rememberTextFieldState()
    val kcalState = rememberTextFieldState()
    val proteinState = rememberTextFieldState(initialText = "0")
    val carbsState = rememberTextFieldState(initialText = "0")
    val fatState = rememberTextFieldState(initialText = "0")
    val gramsState = rememberTextFieldState()
    val notesState = rememberTextFieldState()

    var validationError by rememberSaveable { mutableStateOf<String?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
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
                    colors = TextFieldDefaults.tonalColors(),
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
                    lineLimits = TextFieldLineLimits.SingleLine,
                    shape = TextFieldDefaults.roundedShape,
                    colors = TextFieldDefaults.tonalColors(),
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
                        state = carbsState,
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
                        state = fatState,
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

                TextField(
                    state = gramsState,
                    label = { Text("Weight in grams (optional)") },
                    placeholder = { Text("0") },
                    lineLimits = TextFieldLineLimits.SingleLine,
                    shape = TextFieldDefaults.roundedShape,
                    colors = TextFieldDefaults.tonalColors(),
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
                    colors = TextFieldDefaults.tonalColors(),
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

                val buttonHeight = ButtonDefaults.MediumContainerHeight
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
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
                            val name = foodNameState.text.toString().trim()
                            val kcal = parseNonNegativeDecimal(kcalState.text.toString())
                            val protein = parseNonNegativeDecimal(proteinState.text.toString().ifBlank { "0" })
                            val carbs = parseNonNegativeDecimal(carbsState.text.toString().ifBlank { "0" })
                            val fat = parseNonNegativeDecimal(fatState.text.toString().ifBlank { "0" })
                            val grams = parseNonNegativeDecimal(gramsState.text.toString().ifBlank { "0" })

                            when {
                                name.isBlank() -> validationError = "Enter a food name."
                                kcal == null -> validationError = "Enter a valid non-negative calorie value."
                                protein == null || carbs == null || fat == null ->
                                    validationError = "Macros must be valid non-negative numbers."
                                grams == null -> validationError = "Grams must be a valid non-negative number."
                                else -> {
                                    validationError = null
                                    onSubmit(
                                        selectedSlot,
                                        name,
                                        kcal,
                                        protein,
                                        carbs,
                                        fat,
                                        grams,
                                        notesState.text.toString().trim(),
                                    )
                                }
                            }
                        },
                        shapes = ButtonDefaults.shapesFor(buttonHeight),
                        contentPadding = ButtonDefaults.contentPaddingFor(buttonHeight),
                        modifier = Modifier
                            .weight(1f)
                            .height(buttonHeight),
                    ) {
                        Text(
                            text = "Add entry",
                            style = ButtonDefaults.textStyleFor(buttonHeight),
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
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
