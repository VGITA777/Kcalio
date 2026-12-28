package com.kcalio.app.ui.catalog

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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.kcalio.app.R
import com.kcalio.app.domain.model.FoodOriginType
import com.kcalio.app.domain.model.MealSlot
import com.kcalio.app.domain.model.UnifiedFoodItem
import com.kcalio.app.ui.diary.MealSlotSelector
import com.kcalio.app.ui.diary.formatInputNumber
import com.kcalio.app.ui.diary.formatMacro
import com.kcalio.app.ui.diary.parseNonNegativeDecimal
import com.kcalio.app.ui.diary.parsePositiveDecimal
import com.kcalio.app.ui.theme.DataNumeralMediumStyle
import com.kcalio.app.ui.theme.DataNumeralSmallStyle
import com.kcalio.app.ui.theme.DataNumeralTitleStyle
import com.kcalio.app.ui.theme.KcalioTheme
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

private val PortionDateFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("EEE, MMM d", Locale.getDefault())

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
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            CatalogPortionContent(
                item = item,
                targetDate = targetDate,
                initialMealSlot = initialMealSlot,
                showDismissAction = true,
                onToggleFavorite = onToggleFavorite,
                onEditCustomFood = onEditCustomFood,
                onSoftDeleteCustomFood = onSoftDeleteCustomFood,
                onHardDeleteCustomFood = onHardDeleteCustomFood,
                onLogFood = onLogFood,
                onDismiss = onDismiss,
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 420.dp),
            )
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@OptIn(
    ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalLayoutApi::class,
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
) {
    key(item.sourceType, item.id) {
        var selectedSlot by rememberSaveable(initialMealSlot) { mutableStateOf(initialMealSlot) }
        val gramsState = rememberTextFieldState(
            initialText = formatInputNumber(item.defaultServingGrams),
        )
        val notesState = rememberTextFieldState()
        var validationError by rememberSaveable { mutableStateOf<String?>(null) }
        var showDeleteActions by rememberSaveable { mutableStateOf(false) }

        Column(
            modifier = modifier,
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
                    if (item.brand.isNotBlank()) {
                        Text(
                            text = item.brand,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        text = "${item.kcalPer100g.roundToInt()} kcal / 100g · " +
                            "P ${formatMacro(item.proteinPer100g)}g · " +
                            "C ${formatMacro(item.carbsPer100g)}g · " +
                            "F ${formatMacro(item.fatPer100g)}g",
                        style = DataNumeralSmallStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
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
                        )
                    }
                    if (item.sourceType == FoodOriginType.CUSTOM && onEditCustomFood != null) {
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
                    if (item.sourceType == FoodOriginType.CUSTOM &&
                        (onSoftDeleteCustomFood != null || onHardDeleteCustomFood != null)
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

            AnimatedVisibility(
                visible = showDeleteActions && item.sourceType == FoodOriginType.CUSTOM,
                enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) +
                    expandVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
                    shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
            ) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 4.dp),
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
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Archive")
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
                                    color = MaterialTheme.colorScheme.error,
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
                        validationError = null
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
                        validationError = null
                    },
                    shape = ButtonDefaults.squareShape,
                    contentPadding = ButtonDefaults.contentPaddingFor(nudgeHeight),
                ) {
                    Text("+100g", style = ButtonDefaults.textStyleFor(nudgeHeight))
                }
                OutlinedButton(
                    onClick = {
                        gramsState.setTextAndPlaceCursorAtEnd(
                            formatInputNumber(item.defaultServingGrams),
                        )
                        validationError = null
                    },
                    shape = ButtonDefaults.squareShape,
                    contentPadding = ButtonDefaults.contentPaddingFor(nudgeHeight),
                ) {
                    Text(
                        text = "1 serving (${item.defaultServingLabel} · " +
                            "${formatInputNumber(item.defaultServingGrams)}g)",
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
                    targetValue = (item.kcalPer100g * scale).roundToInt(),
                    animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
                    label = "catalog_scaled_kcal",
                )
                val scaledProtein = item.proteinPer100g * scale
                val scaledCarbs = item.carbsPer100g * scale
                val scaledFat = item.fatPer100g * scale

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
                if (showDismissAction) {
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
                }
                Button(
                    onClick = {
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
    }
}

@Composable
internal fun FoodOriginBadge(
    sourceType: FoodOriginType,
    modifier: Modifier = Modifier,
) {
    val containerColor = when (sourceType) {
        FoodOriginType.CATALOG -> MaterialTheme.colorScheme.tertiaryContainer
        FoodOriginType.CUSTOM -> MaterialTheme.colorScheme.secondaryContainer
    }
    val contentColor = when (sourceType) {
        FoodOriginType.CATALOG -> MaterialTheme.colorScheme.onTertiaryContainer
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

@Preview(name = "Catalog Portion Light", widthDp = 412, showBackground = true)
@Composable
private fun CatalogPortionContentLightPreview() {
    KcalioTheme(darkTheme = false, dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
            CatalogPortionContent(
                item = UnifiedFoodItem(
                    sourceType = FoodOriginType.CATALOG,
                    id = 1001L,
                    name = "Chicken breast, skinless, grilled",
                    brand = "Poultry Products",
                    kcalPer100g = 165.0,
                    proteinPer100g = 31.0,
                    carbsPer100g = 0.0,
                    fatPer100g = 3.6,
                    defaultServingLabel = "1 fillet",
                    defaultServingGrams = 140.0,
                    isFavorite = true,
                ),
                targetDate = LocalDate.of(2026, 12, 28),
                initialMealSlot = MealSlot.LUNCH,
                showDismissAction = true,
                onToggleFavorite = {},
                onEditCustomFood = null,
                onSoftDeleteCustomFood = null,
                onHardDeleteCustomFood = null,
                onLogFood = { _, _, _, _ -> },
                onDismiss = {},
                modifier = Modifier.padding(24.dp),
            )
        }
    }
}
