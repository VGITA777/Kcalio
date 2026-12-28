package com.kcalio.app.ui.diary

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.kcalio.app.domain.model.CustomFoodItem
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CustomFoodSheet(
    editingFood: CustomFoodItem? = null,
    onDismiss: () -> Unit,
    onSave: (
        editingId: Long?,
        name: String,
        brand: String,
        kcalPer100g: Double,
        proteinPer100g: Double,
        carbsPer100g: Double,
        fatPer100g: Double,
        defaultServingLabel: String,
        defaultServingGrams: Double,
    ) -> Unit,
) {
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        key(editingFood?.id ?: -1L) {
            val nameState = rememberTextFieldState(initialText = editingFood?.name.orEmpty())
            val brandState = rememberTextFieldState(initialText = editingFood?.brand.orEmpty())
            val kcalState = rememberTextFieldState(
                initialText = editingFood?.kcalPer100g?.let(::formatInputNumber).orEmpty(),
            )
            val proteinState = rememberTextFieldState(
                initialText = editingFood?.proteinPer100g?.let(::formatInputNumber) ?: "0",
            )
            val carbsState = rememberTextFieldState(
                initialText = editingFood?.carbsPer100g?.let(::formatInputNumber) ?: "0",
            )
            val fatState = rememberTextFieldState(
                initialText = editingFood?.fatPer100g?.let(::formatInputNumber) ?: "0",
            )
            val servingLabelState = rememberTextFieldState(
                initialText = editingFood?.defaultServingLabel ?: "100g",
            )
            val servingGramsState = rememberTextFieldState(
                initialText = editingFood?.defaultServingGrams?.let(::formatInputNumber) ?: "100",
            )

            var validationError by rememberSaveable { mutableStateOf<String?>(null) }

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
                        text = if (editingFood == null) "Create custom food" else "Edit custom food",
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.semantics { heading() },
                    )

                    Text(
                        text = "Nutrition values are stored per 100g so any logged portion scales automatically.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    TextField(
                        state = nameState,
                        label = { Text("Food name") },
                        placeholder = { Text("e.g., Rolled oats") },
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
                        state = brandState,
                        label = { Text("Brand (optional)") },
                        lineLimits = TextFieldLineLimits.SingleLine,
                        shape = TextFieldDefaults.roundedShape,
                        colors = TextFieldDefaults.tonalColors(),
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.Words,
                            imeAction = ImeAction.Next,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    TextField(
                        state = kcalState,
                        label = { Text("Calories per 100g (kcal)") },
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
                            label = { Text("Protein/100g") },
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
                            label = { Text("Carbs/100g") },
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
                            label = { Text("Fat/100g") },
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
                            state = servingLabelState,
                            label = { Text("Default serving") },
                            lineLimits = TextFieldLineLimits.SingleLine,
                            shape = TextFieldDefaults.roundedShape,
                            colors = TextFieldDefaults.tonalColors(),
                            keyboardOptions = KeyboardOptions(
                                capitalization = KeyboardCapitalization.None,
                                imeAction = ImeAction.Next,
                            ),
                            modifier = Modifier.weight(1f),
                        )
                        TextField(
                            state = servingGramsState,
                            label = { Text("Serving grams") },
                            lineLimits = TextFieldLineLimits.SingleLine,
                            shape = TextFieldDefaults.roundedShape,
                            colors = TextFieldDefaults.tonalColors(),
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Decimal,
                                imeAction = ImeAction.Done,
                            ),
                            modifier = Modifier.weight(1f),
                        )
                    }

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
                            Text("Cancel", style = ButtonDefaults.textStyleFor(buttonHeight))
                        }
                        Button(
                            onClick = {
                                val name = nameState.text.toString().trim()
                                val brand = brandState.text.toString().trim()
                                val kcal = parseNonNegativeDecimal(kcalState.text.toString())
                                val protein = parseNonNegativeDecimal(proteinState.text.toString().ifBlank { "0" })
                                val carbs = parseNonNegativeDecimal(carbsState.text.toString().ifBlank { "0" })
                                val fat = parseNonNegativeDecimal(fatState.text.toString().ifBlank { "0" })
                                val servingLabel = servingLabelState.text.toString().trim().ifEmpty { "100g" }
                                val servingGrams = parsePositiveDecimal(servingGramsState.text.toString())

                                when {
                                    name.isBlank() -> validationError = "Enter a food name."
                                    kcal == null -> validationError = "Enter a valid non-negative kcal per 100g."
                                    protein == null || carbs == null || fat == null ->
                                        validationError = "Macros per 100g must be valid non-negative numbers."
                                    servingGrams == null || servingGrams < 0.1 ->
                                        validationError = "Serving grams must be at least 0.1 g."
                                    else -> {
                                        validationError = null
                                        onSave(
                                            editingFood?.id,
                                            name,
                                            brand,
                                            kcal,
                                            protein,
                                            carbs,
                                            fat,
                                            servingLabel,
                                            servingGrams,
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
                                text = if (editingFood == null) "Save food" else "Update food",
                                style = ButtonDefaults.textStyleFor(buttonHeight),
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))
                }
            }
        }
    }
}

internal fun formatInputNumber(value: Double): String {
    val rounded = value.toLong()
    return if (abs(value - rounded.toDouble()) < 1e-6) {
        rounded.toString()
    } else {
        String.format(java.util.Locale.US, "%.1f", value)
    }
}
