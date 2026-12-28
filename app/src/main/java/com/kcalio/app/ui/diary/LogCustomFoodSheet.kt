package com.kcalio.app.ui.diary

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberBottomSheetState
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.kcalio.app.R
import com.kcalio.app.domain.model.CustomFoodItem
import com.kcalio.app.domain.model.MealSlot
import com.kcalio.app.ui.theme.DataNumeralMediumStyle
import com.kcalio.app.ui.theme.DataNumeralSmallStyle
import com.kcalio.app.ui.theme.DataNumeralTitleStyle
import kotlin.math.roundToInt

@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalLayoutApi::class,
)
@Composable
fun LogCustomFoodSheet(
    initialMealSlot: MealSlot,
    customFoods: List<CustomFoodItem>,
    searchQuery: String,
    selectedFoodId: Long?,
    onSelectFoodId: (Long?) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onCreateNewFood: () -> Unit,
    onEditFood: (CustomFoodItem) -> Unit,
    onToggleFavorite: (id: Long, isFavorite: Boolean) -> Unit,
    onSoftDeleteFood: (id: Long) -> Unit,
    onHardDeleteFood: (id: Long) -> Unit,
    onLogFood: (customFoodId: Long, mealSlot: MealSlot, grams: Double, notes: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    var selectedSlot by rememberSaveable(initialMealSlot) { mutableStateOf(initialMealSlot) }

    val searchState = rememberTextFieldState(initialText = searchQuery)
    val gramsState = rememberTextFieldState(initialText = "100")
    val notesState = rememberTextFieldState()
    var validationError by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingDeleteFoodId by rememberSaveable { mutableStateOf<Long?>(null) }

    LaunchedEffect(searchState) {
        snapshotFlow { searchState.text.toString() }.collect { query ->
            onSearchQueryChange(query)
        }
    }

    val selectedFood = customFoods.firstOrNull { it.id == selectedFoodId } ?: customFoods.firstOrNull()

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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Log custom food",
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.semantics { heading() },
                    )
                    FilledTonalButton(
                        onClick = onCreateNewFood,
                        shapes = ButtonDefaults.shapesFor(ButtonDefaults.MinHeight),
                        contentPadding = ButtonDefaults.contentPaddingFor(ButtonDefaults.MinHeight),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_add),
                            contentDescription = null,
                            modifier = Modifier.size(ButtonDefaults.iconSizeFor(ButtonDefaults.MinHeight)),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("New food")
                    }
                }

                MealSlotSelector(
                    selectedSlot = selectedSlot,
                    onSelectSlot = { selectedSlot = it },
                )

                TextField(
                    state = searchState,
                    label = { Text("Search custom foods") },
                    placeholder = { Text("Name or brand") },
                    leadingIcon = {
                        Icon(
                            painter = painterResource(R.drawable.ic_search),
                            contentDescription = null,
                        )
                    },
                    lineLimits = TextFieldLineLimits.SingleLine,
                    shape = TextFieldDefaults.roundedShape,
                    colors = TextFieldDefaults.tonalColors(),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    modifier = Modifier.fillMaxWidth(),
                )

                if (customFoods.isEmpty()) {
                    Surface(
                        shape = MaterialTheme.shapes.largeIncreased,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = if (searchQuery.isBlank()) {
                                    "No custom foods saved yet."
                                } else {
                                    "No custom foods match \"$searchQuery\"."
                                },
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Button(
                                onClick = onCreateNewFood,
                                shapes = ButtonDefaults.shapesFor(ButtonDefaults.MinHeight),
                            ) {
                                Text("Create custom food")
                            }
                        }
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                        customFoods.forEachIndexed { index, item ->
                            val isSelected = selectedFood?.id == item.id
                            Column {
                                SegmentedListItem(
                                    onClick = {
                                        onSelectFoodId(item.id)
                                        gramsState.setTextAndPlaceCursorAtEnd(
                                            formatInputNumber(item.defaultServingGrams),
                                        )
                                        validationError = null
                                    },
                                    shapes = ListItemDefaults.segmentedShapes(
                                        index = index,
                                        count = customFoods.size,
                                    ),
                                    colors = ListItemDefaults.segmentedColors(
                                        containerColor = if (isSelected) {
                                            MaterialTheme.colorScheme.primaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.surfaceContainerHigh
                                        },
                                        contentColor = if (isSelected) {
                                            MaterialTheme.colorScheme.onPrimaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                        supportingContentColor = if (isSelected) {
                                            MaterialTheme.colorScheme.onPrimaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                    ),
                                    leadingContent = if (isSelected) {
                                        {
                                            Icon(
                                                painter = painterResource(R.drawable.ic_check),
                                                contentDescription = "Selected",
                                            )
                                        }
                                    } else {
                                        null
                                    },
                                    supportingContent = {
                                        Text(
                                            text = "${item.kcalPer100g.roundToInt()} kcal / 100g · " +
                                                "P ${formatMacro(item.proteinPer100g)}g · " +
                                                "C ${formatMacro(item.carbsPer100g)}g · " +
                                                "F ${formatMacro(item.fatPer100g)}g",
                                            style = DataNumeralSmallStyle,
                                        )
                                    },
                                    trailingContent = {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            IconToggleButton(
                                                checked = item.isFavorite,
                                                onCheckedChange = { onToggleFavorite(item.id, it) },
                                                shapes = IconButtonDefaults.toggleableShapes(),
                                            ) {
                                                Icon(
                                                    painter = painterResource(
                                                        if (item.isFavorite) {
                                                            R.drawable.ic_star_filled
                                                        } else {
                                                            R.drawable.ic_star
                                                        },
                                                    ),
                                                    contentDescription = if (item.isFavorite) {
                                                        "Remove favorite"
                                                    } else {
                                                        "Mark favorite"
                                                    },
                                                )
                                            }
                                            IconButton(
                                                onClick = { onEditFood(item) },
                                                shapes = IconButtonDefaults.shapes(),
                                            ) {
                                                Icon(
                                                    painter = painterResource(R.drawable.ic_edit),
                                                    contentDescription = "Edit custom food",
                                                )
                                            }
                                            IconButton(
                                                onClick = {
                                                    pendingDeleteFoodId = if (pendingDeleteFoodId == item.id) {
                                                        null
                                                    } else {
                                                        item.id
                                                    }
                                                },
                                                shapes = IconButtonDefaults.shapes(),
                                            ) {
                                                Icon(
                                                    painter = painterResource(R.drawable.ic_delete),
                                                    contentDescription = "Delete custom food",
                                                )
                                            }
                                        }
                                    },
                                ) {
                                    Text(
                                        text = if (item.brand.isNotBlank()) {
                                            "${item.name} (${item.brand})"
                                        } else {
                                            item.name
                                        },
                                        style = MaterialTheme.typography.titleMediumEmphasized,
                                    )
                                }

                                AnimatedVisibility(
                                    visible = pendingDeleteFoodId == item.id,
                                    enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) +
                                        expandVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                                    exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
                                        shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                                ) {
                                    Surface(
                                        shape = MaterialTheme.shapes.medium,
                                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = 4.dp),
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 12.dp, vertical = 4.dp),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            TextButton(
                                                onClick = {
                                                    pendingDeleteFoodId = null
                                                    onSoftDeleteFood(item.id)
                                                },
                                            ) {
                                                Icon(
                                                    painter = painterResource(R.drawable.ic_archive),
                                                    contentDescription = null,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text("Archive")
                                            }
                                            TextButton(
                                                onClick = {
                                                    pendingDeleteFoodId = null
                                                    onHardDeleteFood(item.id)
                                                },
                                            ) {
                                                Text(
                                                    text = "Delete permanently",
                                                    color = MaterialTheme.colorScheme.error,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                if (selectedFood != null) {
                    Spacer(modifier = Modifier.height(2.dp))

                    Text(
                        text = "Portion for ${selectedFood.name}",
                        style = MaterialTheme.typography.titleMediumEmphasized,
                        modifier = Modifier.semantics { heading() },
                    )

                    TextField(
                        state = gramsState,
                        label = { Text("Amount (g)") },
                        lineLimits = TextFieldLineLimits.SingleLine,
                        shape = TextFieldDefaults.roundedShape,
                        colors = TextFieldDefaults.tonalColors(),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Decimal,
                            imeAction = ImeAction.Next,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    val nudgeHeight = ButtonDefaults.ExtraSmallContainerHeight
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        OutlinedButton(
                            onClick = {
                                val current = parseNonNegativeDecimal(gramsState.text.toString()) ?: 0.0
                                gramsState.setTextAndPlaceCursorAtEnd(formatInputNumber(current + 50.0))
                            },
                            shape = ButtonDefaults.squareShape,
                            contentPadding = ButtonDefaults.contentPaddingFor(nudgeHeight),
                        ) {
                            Text("+50g", style = ButtonDefaults.textStyleFor(nudgeHeight))
                        }
                        OutlinedButton(
                            onClick = {
                                val current = parseNonNegativeDecimal(gramsState.text.toString()) ?: 0.0
                                gramsState.setTextAndPlaceCursorAtEnd(formatInputNumber(current + 100.0))
                            },
                            shape = ButtonDefaults.squareShape,
                            contentPadding = ButtonDefaults.contentPaddingFor(nudgeHeight),
                        ) {
                            Text("+100g", style = ButtonDefaults.textStyleFor(nudgeHeight))
                        }
                        OutlinedButton(
                            onClick = {
                                gramsState.setTextAndPlaceCursorAtEnd(
                                    formatInputNumber(selectedFood.defaultServingGrams),
                                )
                            },
                            shape = ButtonDefaults.squareShape,
                            contentPadding = ButtonDefaults.contentPaddingFor(nudgeHeight),
                        ) {
                            Text(
                                text = "1 serving (${selectedFood.defaultServingLabel} · " +
                                    "${formatInputNumber(selectedFood.defaultServingGrams)}g)",
                                style = ButtonDefaults.textStyleFor(nudgeHeight),
                            )
                        }
                    }

                    val parsedGrams = parsePositiveDecimal(gramsState.text.toString())
                    AnimatedVisibility(
                        visible = parsedGrams != null,
                        enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) +
                            expandVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                        exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
                            shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                    ) {
                        val grams = parsedGrams ?: return@AnimatedVisibility
                        val scale = grams / 100.0
                        val scaledKcal by animateIntAsState(
                            targetValue = (selectedFood.kcalPer100g * scale).roundToInt(),
                            animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
                            label = "scaled_kcal",
                        )
                        val scaledProtein = selectedFood.proteinPer100g * scale
                        val scaledCarbs = selectedFood.carbsPer100g * scale
                        val scaledFat = selectedFood.fatPer100g * scale

                        Surface(
                            shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = "Portion preview (${formatInputNumber(grams)}g)",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                                Text(
                                    text = "$scaledKcal kcal",
                                    style = DataNumeralTitleStyle,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                                Text(
                                    text = "P ${formatMacro(scaledProtein)}g · " +
                                        "C ${formatMacro(scaledCarbs)}g · " +
                                        "F ${formatMacro(scaledFat)}g",
                                    style = DataNumeralMediumStyle,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                            }
                        }
                    }

                    TextField(
                        state = notesState,
                        label = { Text("Notes (optional)") },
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
                                val grams = parsePositiveDecimal(gramsState.text.toString())
                                if (grams == null) {
                                    validationError = "Enter a portion greater than 0 g."
                                } else {
                                    validationError = null
                                    onLogFood(
                                        selectedFood.id,
                                        selectedSlot,
                                        grams,
                                        notesState.text.toString().trim(),
                                    )
                                }
                            },
                            shapes = ButtonDefaults.shapesFor(buttonHeight),
                            contentPadding = ButtonDefaults.contentPaddingFor(buttonHeight),
                            modifier = Modifier
                                .weight(1f)
                                .height(buttonHeight),
                        ) {
                            Text("Log food", style = ButtonDefaults.textStyleFor(buttonHeight))
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}

internal fun formatMacro(value: Double): String {
    return String.format(java.util.Locale.US, "%.1f", value)
}
