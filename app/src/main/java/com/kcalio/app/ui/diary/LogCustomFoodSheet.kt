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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.SegmentedListItem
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.computedStateOf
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.kcalio.app.R
import com.kcalio.app.domain.model.CustomFoodItem
import com.kcalio.app.domain.model.FoodPortion
import com.kcalio.app.domain.model.MealSlot
import com.kcalio.app.domain.model.PortionFormatter
import com.kcalio.app.domain.model.PortionUnitNormalizer
import com.kcalio.app.domain.model.StandardPortionUnit
import com.kcalio.app.ui.components.FormFactorPreviews
import com.kcalio.app.ui.components.PortionInputSection
import com.kcalio.app.ui.components.formatLocalizedInteger
import com.kcalio.app.ui.theme.DataNumeralSmallStyle
import com.kcalio.app.ui.theme.KcalioTheme
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private const val MAX_COLLAPSED_FOODS = 4

@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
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
    onLogFood: (
        customFoodId: Long,
        mealSlot: MealSlot,
        grams: Double,
        notes: String,
        portionQuantity: Double?,
        portionUnit: String?,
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
        LogCustomFoodContent(
            initialMealSlot = initialMealSlot,
            customFoods = customFoods,
            searchQuery = searchQuery,
            selectedFoodId = selectedFoodId,
            onSelectFoodId = onSelectFoodId,
            onSearchQueryChange = onSearchQueryChange,
            onCreateNewFood = onCreateNewFood,
            onEditFood = onEditFood,
            onToggleFavorite = onToggleFavorite,
            onSoftDeleteFood = onSoftDeleteFood,
            onHardDeleteFood = onHardDeleteFood,
            onLogFood = onLogFood,
            onDismiss = onDismiss,
        )
    }
}

@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
)
@Composable
internal fun LogCustomFoodContent(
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
    onLogFood: (
        customFoodId: Long,
        mealSlot: MealSlot,
        grams: Double,
        notes: String,
        portionQuantity: Double?,
        portionUnit: String?,
    ) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var selectedSlot by rememberSaveable(initialMealSlot) { mutableStateOf(initialMealSlot) }
    var favoritesOnly by rememberSaveable { mutableStateOf(false) }
    var showAllFoods by rememberSaveable { mutableStateOf(false) }
    var showNoteField by rememberSaveable { mutableStateOf(false) }
    var validationError by rememberSaveable { mutableStateOf<String?>(null) }
    var showDeleteActions by rememberSaveable { mutableStateOf(false) }

    val favoriteCount = remember(customFoods) { customFoods.count { it.isFavorite } }
    val effectiveFavoritesOnly = favoritesOnly && favoriteCount > 0

    val filteredFoods = remember(customFoods, effectiveFavoritesOnly) {
        if (effectiveFavoritesOnly) customFoods.filter { it.isFavorite } else customFoods
    }
    val selectedFood = remember(filteredFoods, selectedFoodId) {
        filteredFoods.firstOrNull { it.id == selectedFoodId } ?: filteredFoods.firstOrNull()
    }

    val searchState = rememberTextFieldState(initialText = searchQuery)
    val initialDefaultPortion = selectedFood?.defaultPortion
    val quantityState = rememberTextFieldState(
        initialText = initialDefaultPortion?.let { formatInputNumber(it.defaultQuantity) } ?: "100",
    )
    var selectedUnit by rememberSaveable {
        mutableStateOf(initialDefaultPortion?.unitLabel ?: StandardPortionUnit.GRAM.singular)
    }
    val notesState = rememberTextFieldState()
    var lastAppliedFoodId by rememberSaveable { mutableStateOf(selectedFood?.id) }
    val currentOnSearchQueryChange by rememberUpdatedState(onSearchQueryChange)

    LaunchedEffect(searchState) {
        snapshotFlow { searchState.text.toString() }.collect { query ->
            currentOnSearchQueryChange(query)
        }
    }

    if (selectedFood != null) {
        SideEffect(selectedFood.id, selectedFood.portions) {
            if (lastAppliedFoodId != selectedFood.id) {
                lastAppliedFoodId = selectedFood.id
                val defaultPortion = selectedFood.defaultPortion
                if (defaultPortion != null) {
                    selectedUnit = defaultPortion.unitLabel
                    quantityState.setTextAndPlaceCursorAtEnd(formatInputNumber(defaultPortion.defaultQuantity))
                } else {
                    selectedUnit = StandardPortionUnit.GRAM.singular
                    quantityState.setTextAndPlaceCursorAtEnd("100")
                }
                validationError = null
                showDeleteActions = false
            } else {
                val normalizedSelected = PortionUnitNormalizer.normalizeUnitLabel(selectedUnit)
                val isUniversal = PortionUnitNormalizer.isGramUnit(normalizedSelected) ||
                    normalizedSelected.equals(StandardPortionUnit.OUNCE.singular, ignoreCase = true)
                val stillExists = selectedFood.portions.any {
                    PortionUnitNormalizer.normalizeUnitLabel(it.unitLabel)
                        .equals(normalizedSelected, ignoreCase = true)
                }
                if (!isUniversal && !stillExists) {
                    val defaultPortion = selectedFood.defaultPortion
                    if (defaultPortion != null) {
                        selectedUnit = defaultPortion.unitLabel
                        quantityState.setTextAndPlaceCursorAtEnd(formatInputNumber(defaultPortion.defaultQuantity))
                    } else {
                        selectedUnit = StandardPortionUnit.GRAM.singular
                        quantityState.setTextAndPlaceCursorAtEnd("100")
                    }
                    validationError = null
                }
            }
        }
    }

    val availablePortions = remember(selectedFood?.portions) {
        selectedFood?.let { PortionUnitNormalizer.buildAvailablePortions(it.portions) }.orEmpty()
    }
    val activePortion = remember(availablePortions, selectedUnit) {
        val normalized = PortionUnitNormalizer.normalizeUnitLabel(selectedUnit)
        availablePortions.firstOrNull { it.unitLabel.equals(normalized, ignoreCase = true) }
            ?: availablePortions.firstOrNull { PortionUnitNormalizer.isGramUnit(it.unitLabel) }
            ?: availablePortions.lastOrNull()
    }
    // Keep derived typing states as State holders (NOT `by` delegated here) so typing in
    // quantity, search, or notes never recomposes the entire LogCustomFoodContent sheet.
    val parsedQuantityState = remember(quantityState) {
        computedStateOf { parsePositiveDecimal(quantityState.text.toString()) }
    }
    val computedGramsState = remember(quantityState, activePortion) {
        computedStateOf {
            val qty = parsedQuantityState.value
            val portion = activePortion
            if (qty != null && portion != null) {
                (qty * portion.gramsPerUnit).takeIf {
                    it.isFinite() && it > 0.0 && it <= 1_000_000_000.0
                }
            } else {
                null
            }
        }
    }
    val scaledKcalState = remember(selectedFood, quantityState, activePortion) {
        computedStateOf {
            val food = selectedFood
            val grams = computedGramsState.value
            if (food != null && grams != null) {
                (food.kcalPer100g * (grams / 100.0)).roundToInt()
            } else {
                null
            }
        }
    }
    val hasSearchText by remember(searchState) {
        computedStateOf { searchState.text.isNotEmpty() }
    }
    val isSearchActive by remember(searchState) {
        computedStateOf { searchState.text.isNotBlank() }
    }
    val hasNoteText by remember(notesState) {
        computedStateOf { notesState.text.isNotEmpty() }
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
                .padding(horizontal = 20.dp, vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 420.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Log custom food",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp)
                            .semantics { heading() },
                    )
                    FilledTonalButton(
                        onClick = onCreateNewFood,
                        shapes = ButtonDefaults.shapesFor(ButtonDefaults.MinHeight),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_add),
                            contentDescription = null,
                            modifier = Modifier.size(ButtonDefaults.iconSizeFor(ButtonDefaults.MinHeight)),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "New food",
                            style = ButtonDefaults.textStyleFor(ButtonDefaults.MinHeight),
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }

                // Target meal slot
                MealSlotSelector(
                    selectedSlot = selectedSlot,
                    onSelectSlot = { selectedSlot = it },
                )

                // Search bar + optional Favorites filter
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                        trailingIcon = if (hasSearchText) {
                            {
                                IconButton(
                                    onClick = {
                                        searchState.clearText()
                                        onSearchQueryChange("")
                                    },
                                    shapes = IconButtonDefaults.shapes(),
                                ) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_close),
                                        contentDescription = "Clear search",
                                    )
                                }
                            }
                        } else {
                            null
                        },
                        lineLimits = TextFieldLineLimits.SingleLine,
                        shape = TextFieldDefaults.roundedShape,
                        colors = fieldColors,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    if (favoriteCount > 0) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            FilterChip(
                                selected = !favoritesOnly,
                                onClick = { favoritesOnly = false },
                                shapes = FilterChipDefaults.shapes(),
                                colors = FilterChipDefaults.tonalFilterChipColors(),
                                label = { Text("All (${customFoods.size})", maxLines = 1) },
                                modifier = Modifier.semantics { role = Role.RadioButton },
                            )
                            FilterChip(
                                selected = favoritesOnly,
                                onClick = { favoritesOnly = !favoritesOnly },
                                shapes = FilterChipDefaults.shapes(),
                                colors = FilterChipDefaults.tonalFilterChipColors(),
                                leadingIcon = {
                                    Icon(
                                        painter = painterResource(
                                            if (favoritesOnly) R.drawable.ic_star_filled else R.drawable.ic_star,
                                        ),
                                        contentDescription = null,
                                        modifier = Modifier.size(FilterChipDefaults.IconSize),
                                    )
                                },
                                label = { Text("Favorites ($favoriteCount)", maxLines = 1) },
                                modifier = Modifier.semantics { role = Role.RadioButton },
                            )
                        }
                    }
                }

                // Food picker list
                if (filteredFoods.isEmpty()) {
                    Surface(
                        shape = MaterialTheme.shapes.extraLarge,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(
                                text = when {
                                    searchQuery.isNotBlank() -> "No custom foods match \"$searchQuery\"."
                                    favoritesOnly -> "No favorite custom foods yet."
                                    else -> "No custom foods saved yet."
                                },
                                style = MaterialTheme.typography.titleSmallEmphasized,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = if (searchQuery.isBlank() && !favoritesOnly) {
                                    "Save your frequently eaten dishes, sauces, or recipes once and log them in seconds."
                                } else {
                                    "Try a different search term or create a new custom food."
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Button(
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
                                Text(
                                    text = "Create custom food",
                                    style = ButtonDefaults.textStyleFor(ButtonDefaults.MinHeight),
                                )
                            }
                        }
                    }
                } else {
                    val visibleFoods = remember(filteredFoods, selectedFood?.id, showAllFoods, isSearchActive) {
                        selectVisibleCustomFoods(
                            foods = filteredFoods,
                            selectedFoodId = selectedFood?.id,
                            expanded = showAllFoods || isSearchActive,
                            maxCollapsedCount = MAX_COLLAPSED_FOODS,
                        )
                    }
                    val hasHiddenFoods = !isSearchActive && filteredFoods.size > MAX_COLLAPSED_FOODS

                    val listItemColors = ListItemDefaults.segmentedColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                        selectedContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        selectedLeadingContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        selectedSupportingContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        selectedTrailingContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    )

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                            visibleFoods.forEachIndexed { index, item ->
                                val isSelected = selectedFood?.id == item.id
                                SegmentedListItem(
                                    selected = isSelected,
                                    onClick = {
                                        onSelectFoodId(item.id)
                                        lastAppliedFoodId = item.id
                                        val portion = item.defaultPortion
                                        if (portion != null) {
                                            selectedUnit = portion.unitLabel
                                            quantityState.setTextAndPlaceCursorAtEnd(
                                                formatInputNumber(portion.defaultQuantity),
                                            )
                                        } else {
                                            selectedUnit = StandardPortionUnit.GRAM.singular
                                            quantityState.setTextAndPlaceCursorAtEnd("100")
                                        }
                                        validationError = null
                                        showDeleteActions = false
                                    },
                                    shapes = ListItemDefaults.segmentedShapes(
                                        index = index,
                                        count = visibleFoods.size,
                                    ),
                                    colors = listItemColors,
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
                                            text = formatFoodSupportingLine(item),
                                            style = DataNumeralSmallStyle,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    },
                                    trailingContent = {
                                        TooltipBox(
                                            positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
                                                TooltipAnchorPosition.Above,
                                            ),
                                            tooltip = {
                                                PlainTooltip(caretShape = TooltipDefaults.caretShape()) {
                                                    Text(
                                                        if (item.isFavorite) "Remove favorite" else "Mark favorite",
                                                    )
                                                }
                                            },
                                            state = rememberTooltipState(),
                                        ) {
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
                                                    tint = if (item.isFavorite) {
                                                        MaterialTheme.colorScheme.primary
                                                    } else {
                                                        MaterialTheme.colorScheme.onSurfaceVariant
                                                    },
                                                )
                                            }
                                        }
                                    },
                                    modifier = Modifier.semantics { role = Role.RadioButton },
                                ) {
                                    Text(
                                        text = item.name,
                                        style = if (isSelected) {
                                            MaterialTheme.typography.titleSmallEmphasized
                                        } else {
                                            MaterialTheme.typography.titleSmall
                                        },
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }

                        if (hasHiddenFoods) {
                            TextButton(
                                onClick = { showAllFoods = !showAllFoods },
                                shapes = ButtonDefaults.shapes(),
                                modifier = Modifier.align(Alignment.CenterHorizontally),
                            ) {
                                Text(
                                    text = if (showAllFoods) {
                                        "Show fewer"
                                    } else {
                                        "Show all ${filteredFoods.size} custom foods"
                                    },
                                )
                            }
                        }
                    }
                }

                // Selected food portion editor + live hero nutrition card (via PortionInputSection)
                if (selectedFood != null) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = selectedFood.name,
                                    style = MaterialTheme.typography.titleMediumEmphasized,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 4.dp)
                                        .semantics { heading() },
                                )

                                Row(verticalAlignment = Alignment.CenterVertically) {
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
                                            onClick = { onEditFood(selectedFood) },
                                            shapes = IconButtonDefaults.shapes(),
                                        ) {
                                            Icon(
                                                painter = painterResource(R.drawable.ic_edit),
                                                contentDescription = "Edit ${selectedFood.name}",
                                            )
                                        }
                                    }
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
                                                contentDescription = "Delete ${selectedFood.name}",
                                            )
                                        }
                                    }
                                }
                            }

                            Text(
                                text = "Per 100g: ${selectedFood.kcalPer100g.roundToInt()} kcal · " +
                                    "P ${formatMacro(selectedFood.proteinPer100g)}g · " +
                                    "C ${formatMacro(selectedFood.carbsPer100g)}g · " +
                                    "F ${formatMacro(selectedFood.fatPer100g)}g",
                                style = DataNumeralSmallStyle,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        // Expandable Archive / Delete confirmation bar for selected food
                        AnimatedVisibility(
                            visible = showDeleteActions,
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
                                    TextButton(
                                        onClick = {
                                            showDeleteActions = false
                                            onSoftDeleteFood(selectedFood.id)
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
                                    TextButton(
                                        onClick = {
                                            showDeleteActions = false
                                            onHardDeleteFood(selectedFood.id)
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

                        PortionInputSection(
                            foodName = selectedFood.name,
                            kcalPer100g = selectedFood.kcalPer100g,
                            proteinPer100g = selectedFood.proteinPer100g,
                            carbsPer100g = selectedFood.carbsPer100g,
                            fatPer100g = selectedFood.fatPer100g,
                            portions = selectedFood.portions,
                            quantityState = quantityState,
                            selectedUnit = activePortion?.unitLabel ?: selectedUnit,
                            onSelectUnit = { newUnit, convertedQuantityText ->
                                selectedUnit = newUnit
                                quantityState.setTextAndPlaceCursorAtEnd(convertedQuantityText)
                                validationError = null
                            },
                            validationError = validationError,
                            onClearError = { validationError = null },
                            imeAction = if (showNoteField) ImeAction.Next else ImeAction.Done,
                            fadeSurfaceColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth(),
                        )

                        // Compact optional note toggle / input
                        if (!showNoteField && !hasNoteText) {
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
                            visible = showNoteField || hasNoteText,
                            enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) +
                                expandVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                            exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
                                shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                        ) {
                            TextField(
                                state = notesState,
                                label = { Text("Note (optional)") },
                                placeholder = { Text("e.g., extra spicy, pan-seared") },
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
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
            }
        }

        // Pinned bottom action bar — always visible without scrolling
        if (selectedFood != null) {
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
                                val qty = parsedQuantityState.value
                                val grams = computedGramsState.value
                                if (qty == null || grams == null || grams <= 0.0) {
                                    validationError = "Enter a valid portion greater than 0."
                                } else {
                                    validationError = null
                                    val loggedUnit = activePortion?.unitLabel ?: selectedUnit
                                    val isGram = PortionUnitNormalizer.isGramUnit(loggedUnit)
                                    onLogFood(
                                        selectedFood.id,
                                        selectedSlot,
                                        grams,
                                        notesState.text.toString().trim(),
                                        if (isGram) null else qty,
                                        if (isGram) null else PortionUnitNormalizer.normalizeUnitLabel(loggedUnit),
                                    )
                                }
                            },
                            shapes = ButtonDefaults.shapesFor(buttonHeight),
                            contentPadding = ButtonDefaults.contentPaddingFor(buttonHeight),
                            modifier = Modifier
                                .weight(1.3f)
                                .height(buttonHeight),
                        ) {
                            LogCustomFoodButtonLabel(
                                scaledKcalProvider = { scaledKcalState.value },
                                style = ButtonDefaults.textStyleFor(buttonHeight),
                            )
                        }
                    }
                }
            }
        } else {
            Spacer(modifier = Modifier.navigationBarsPadding().height(12.dp))
        }
    }
}

@Composable
private fun LogCustomFoodButtonLabel(
    scaledKcalProvider: () -> Int?,
    style: androidx.compose.ui.text.TextStyle,
) {
    val scaledKcal = scaledKcalProvider()
    Text(
        text = if (scaledKcal != null) {
            "Log · ${formatWholeKcalCount(scaledKcal)} kcal"
        } else {
            "Log food"
        },
        style = style,
        maxLines = 1,
        softWrap = false,
    )
}

internal fun formatServingChipLabel(label: String, grams: Double): String {
    val cleanLabel = label.trim()
    val gramsText = "${formatInputNumber(grams)}g"
    return when {
        cleanLabel.isEmpty() || cleanLabel.equals(gramsText, ignoreCase = true) ->
            "1 serving · $gramsText"
        cleanLabel.equals("1 serving", ignoreCase = true) ||
            cleanLabel.equals("serving", ignoreCase = true) ->
            "1 serving · $gramsText"
        else -> "$cleanLabel · $gramsText"
    }
}

internal fun formatFoodSupportingLine(item: CustomFoodItem): String {
    val base = "${item.kcalPer100g.roundToInt()} kcal / 100g"
    val servingGrams = formatInputNumber(item.defaultServingGrams)
    val servingLabel = item.defaultServingLabel.trim()
    val servingPart = when {
        abs(item.defaultServingGrams - 100.0) < 0.05 &&
            (servingLabel.isEmpty() || servingLabel.equals("100g", ignoreCase = true)) -> null
        servingLabel.isEmpty() ||
            servingLabel.equals("1 serving", ignoreCase = true) ||
            servingLabel.equals("serving", ignoreCase = true) ||
            servingLabel.equals("${servingGrams}g", ignoreCase = true) ->
            "${servingGrams}g serving"
        else -> "$servingLabel (${servingGrams}g)"
    }
    val extraUnitsPart = if (item.portions.size > 1) {
        "+${item.portions.size - 1} more"
    } else {
        null
    }
    val brandPrefix = item.brand.trim().takeIf { brand ->
        brand.isNotEmpty() && !item.name.contains(brand, ignoreCase = true)
    }
    return listOfNotNull(brandPrefix, base, servingPart, extraUnitsPart).joinToString(" · ")
}

internal fun formatServingRatioBadge(grams: Double, defaultServingGrams: Double): String {
    val gramsText = "${formatInputNumber(grams)}g"
    if (defaultServingGrams <= 0.0) return gramsText
    val ratio = grams / defaultServingGrams
    val roundedHalf = (ratio * 2.0).roundToInt() / 2.0
    return if (roundedHalf >= 0.5 && abs(ratio - roundedHalf) < 0.03) {
        val ratioLabel = when {
            abs(roundedHalf - 0.5) < 0.01 -> "½×"
            roundedHalf % 1.0 == 0.0 -> "${roundedHalf.roundToInt()}×"
            else -> "${formatInputNumber(roundedHalf)}×"
        }
        "$gramsText · $ratioLabel"
    } else {
        gramsText
    }
}

internal fun selectVisibleCustomFoods(
    foods: List<CustomFoodItem>,
    selectedFoodId: Long?,
    expanded: Boolean,
    maxCollapsedCount: Int = MAX_COLLAPSED_FOODS,
): List<CustomFoodItem> {
    if (expanded || foods.size <= maxCollapsedCount) return foods
    val head = foods.take(maxCollapsedCount)
    if (selectedFoodId == null || head.any { it.id == selectedFoodId }) {
        return head
    }
    val selected = foods.firstOrNull { it.id == selectedFoodId } ?: return head
    return foods.take((maxCollapsedCount - 1).coerceAtLeast(0)) + selected
}

internal fun formatMacro(value: Double): String {
    return String.format(Locale.US, "%.1f", value)
}

private fun formatWholeKcalCount(value: Int): String {
    return formatLocalizedInteger(value)
}

private fun sampleCustomFoods(): List<CustomFoodItem> = listOf(
    CustomFoodItem(
        id = 1L,
        name = "Chili Garlic Sauce",
        kcalPer100g = 200.0,
        proteinPer100g = 3.3,
        carbsPer100g = 13.3,
        fatPer100g = 16.7,
        portions = listOf(
            FoodPortion(unitLabel = "serving", gramsPerUnit = 15.0, defaultQuantity = 1.0, sortOrder = 0),
            FoodPortion(unitLabel = "tbsp", gramsPerUnit = 15.0, defaultQuantity = 1.0, sortOrder = 1),
        ),
        isFavorite = true,
    ),
    CustomFoodItem(
        id = 2L,
        name = "Chowking Chinese Style Fried Rice",
        brand = "Chowking",
        kcalPer100g = 164.0,
        proteinPer100g = 3.2,
        carbsPer100g = 21.8,
        fatPer100g = 6.8,
        portions = listOf(
            FoodPortion(unitLabel = "bowl", gramsPerUnit = 220.0, defaultQuantity = 1.0, sortOrder = 0),
            FoodPortion(unitLabel = "cup", gramsPerUnit = 155.0, defaultQuantity = 1.0, sortOrder = 1),
        ),
        isFavorite = false,
    ),
    CustomFoodItem(
        id = 3L,
        name = "Pork Siomai",
        kcalPer100g = 225.0,
        proteinPer100g = 12.5,
        carbsPer100g = 15.0,
        fatPer100g = 12.5,
        portions = listOf(
            FoodPortion(unitLabel = "piece", gramsPerUnit = 25.0, defaultQuantity = 4.0, sortOrder = 0),
            FoodPortion(unitLabel = "pack", gramsPerUnit = 100.0, defaultQuantity = 1.0, sortOrder = 1),
        ),
        isFavorite = false,
    ),
)

@Preview(name = "Log Custom Food Light 412dp", widthDp = 412, heightDp = 1040, showBackground = true)
@Composable
private fun LogCustomFoodLightPreview() {
    KcalioTheme(darkTheme = false, dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
            LogCustomFoodContent(
                initialMealSlot = MealSlot.BREAKFAST,
                customFoods = sampleCustomFoods(),
                searchQuery = "",
                selectedFoodId = 1L,
                onSelectFoodId = {},
                onSearchQueryChange = {},
                onCreateNewFood = {},
                onEditFood = {},
                onToggleFavorite = { _, _ -> },
                onSoftDeleteFood = {},
                onHardDeleteFood = {},
                onLogFood = { _, _, _, _, _, _ -> },
                onDismiss = {},
            )
        }
    }
}

@Preview(name = "Log Custom Food Dark 360dp", widthDp = 360, heightDp = 780, showBackground = true)
@Composable
private fun LogCustomFoodDarkNarrowPreview() {
    KcalioTheme(darkTheme = true, dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
            LogCustomFoodContent(
                initialMealSlot = MealSlot.LUNCH,
                customFoods = sampleCustomFoods(),
                searchQuery = "",
                selectedFoodId = 2L,
                onSelectFoodId = {},
                onSearchQueryChange = {},
                onCreateNewFood = {},
                onEditFood = {},
                onToggleFavorite = { _, _ -> },
                onSoftDeleteFood = {},
                onHardDeleteFood = {},
                onLogFood = { _, _, _, _, _, _ -> },
                onDismiss = {},
            )
        }
    }
}

@FormFactorPreviews
@Composable
private fun LogCustomFoodFormFactorsPreview() {
    KcalioTheme(darkTheme = false, dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
            LogCustomFoodContent(
                initialMealSlot = MealSlot.DINNER,
                customFoods = sampleCustomFoods(),
                searchQuery = "",
                selectedFoodId = 3L,
                onSelectFoodId = {},
                onSearchQueryChange = {},
                onCreateNewFood = {},
                onEditFood = {},
                onToggleFavorite = { _, _ -> },
                onSoftDeleteFood = {},
                onHardDeleteFood = {},
                onLogFood = { _, _, _, _, _, _ -> },
                onDismiss = {},
            )
        }
    }
}

@Preview(name = "Log Custom Food Empty Light", widthDp = 412, heightDp = 560, showBackground = true)
@Composable
private fun LogCustomFoodEmptyLightPreview() {
    KcalioTheme(darkTheme = false, dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
            LogCustomFoodContent(
                initialMealSlot = MealSlot.DINNER,
                customFoods = emptyList(),
                searchQuery = "",
                selectedFoodId = null,
                onSelectFoodId = {},
                onSearchQueryChange = {},
                onCreateNewFood = {},
                onEditFood = {},
                onToggleFavorite = { _, _ -> },
                onSoftDeleteFood = {},
                onHardDeleteFood = {},
                onLogFood = { _, _, _, _, _, _ -> },
                onDismiss = {},
            )
        }
    }
}
