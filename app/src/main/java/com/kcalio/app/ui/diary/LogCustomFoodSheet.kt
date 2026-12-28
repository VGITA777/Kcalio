package com.kcalio.app.ui.diary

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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kcalio.app.R
import com.kcalio.app.domain.model.CustomFoodItem
import com.kcalio.app.domain.model.MealSlot
import com.kcalio.app.ui.components.horizontalFadingEdge
import com.kcalio.app.ui.theme.DataNumeralMediumStyle
import com.kcalio.app.ui.theme.DataNumeralSmallStyle
import com.kcalio.app.ui.theme.DataNumeralTitleStyle
import com.kcalio.app.ui.theme.HeroKcalNumeralStyle
import com.kcalio.app.ui.theme.KcalioTheme
import com.kcalio.app.ui.theme.MacroColorRole
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private const val MAX_COLLAPSED_FOODS = 4

internal sealed interface PortionPresetAction {
    data class SetGrams(val grams: Double) : PortionPresetAction
    data class AddGrams(val deltaGrams: Double) : PortionPresetAction
}

internal data class PortionPreset(
    val id: String,
    val label: String,
    val action: PortionPresetAction,
)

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
    onLogFood: (customFoodId: Long, mealSlot: MealSlot, grams: Double, notes: String) -> Unit,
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
    onLogFood: (customFoodId: Long, mealSlot: MealSlot, grams: Double, notes: String) -> Unit,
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
    LaunchedEffect(favoriteCount) {
        if (favoriteCount == 0 && favoritesOnly) {
            favoritesOnly = false
        }
    }

    val filteredFoods = remember(customFoods, favoritesOnly) {
        if (favoritesOnly) customFoods.filter { it.isFavorite } else customFoods
    }
    val selectedFood = remember(filteredFoods, selectedFoodId) {
        filteredFoods.firstOrNull { it.id == selectedFoodId } ?: filteredFoods.firstOrNull()
    }

    val searchState = rememberTextFieldState(initialText = searchQuery)
    val gramsState = rememberTextFieldState(
        initialText = selectedFood?.defaultServingGrams?.let(::formatInputNumber) ?: "100",
    )
    val notesState = rememberTextFieldState()
    var lastAppliedFoodId by rememberSaveable { mutableStateOf(selectedFood?.id) }

    LaunchedEffect(searchState) {
        snapshotFlow { searchState.text.toString() }.collect { query ->
            onSearchQueryChange(query)
        }
    }

    LaunchedEffect(selectedFood?.id) {
        val current = selectedFood ?: return@LaunchedEffect
        if (lastAppliedFoodId != current.id) {
            lastAppliedFoodId = current.id
            gramsState.setTextAndPlaceCursorAtEnd(formatInputNumber(current.defaultServingGrams))
            validationError = null
            showDeleteActions = false
        }
    }

    val parsedGrams = parsePositiveDecimal(gramsState.text.toString())
    val scaledKcal = if (selectedFood != null && parsedGrams != null) {
        (selectedFood.kcalPer100g * (parsedGrams / 100.0)).roundToInt()
    } else {
        null
    }

    val fieldColors = TextFieldDefaults.tonalColors().copy(
        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
    )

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
                        trailingIcon = if (searchState.text.isNotEmpty()) {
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
                    val isSearchActive = searchState.text.isNotBlank()
                    val visibleFoods = remember(filteredFoods, selectedFood?.id, showAllFoods, isSearchActive) {
                        selectVisibleCustomFoods(
                            foods = filteredFoods,
                            selectedFoodId = selectedFood?.id,
                            expanded = showAllFoods || isSearchActive,
                            maxCollapsedCount = MAX_COLLAPSED_FOODS,
                        )
                    }
                    val hasHiddenFoods = !isSearchActive && filteredFoods.size > MAX_COLLAPSED_FOODS

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                            visibleFoods.forEachIndexed { index, item ->
                                val isSelected = selectedFood?.id == item.id
                                SegmentedListItem(
                                    selected = isSelected,
                                    onClick = {
                                        onSelectFoodId(item.id)
                                        lastAppliedFoodId = item.id
                                        gramsState.setTextAndPlaceCursorAtEnd(
                                            formatInputNumber(item.defaultServingGrams),
                                        )
                                        validationError = null
                                        showDeleteActions = false
                                    },
                                    shapes = ListItemDefaults.segmentedShapes(
                                        index = index,
                                        count = visibleFoods.size,
                                    ),
                                    colors = ListItemDefaults.segmentedColors(
                                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                                        selectedContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                        selectedLeadingContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                        selectedSupportingContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                        selectedTrailingContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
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

                // Selected food portion editor + live hero nutrition card
                if (selectedFood != null) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        // Selected food contextual header + Edit/Delete controls (single instance, zero row clutter)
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

                        // Hero live portion nutrition card
                        PortionHeroPreviewCard(
                            food = selectedFood,
                            grams = parsedGrams,
                        )

                        // Amount field with crisp "g" pill badge
                        TextField(
                            state = gramsState,
                            label = { Text("Amount") },
                            textStyle = DataNumeralTitleStyle,
                            inputTransformation = CustomPortionDecimalTransformation(),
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

                        // Horizontal scroll-faded quick portion presets (single row, no awkward wrap)
                        val presets = remember(selectedFood) { buildPortionPresets(selectedFood) }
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
                            ) { preset ->
                                val isActiveExact = when (val action = preset.action) {
                                    is PortionPresetAction.SetGrams ->
                                        parsedGrams != null && abs(parsedGrams - action.grams) < 0.05
                                    is PortionPresetAction.AddGrams -> false
                                }
                                if (isActiveExact) {
                                    FilledTonalButton(
                                        onClick = {
                                            applyPortionPreset(
                                                preset = preset,
                                                gramsStateText = gramsState.text.toString(),
                                                onSetText = {
                                                    gramsState.setTextAndPlaceCursorAtEnd(it)
                                                    validationError = null
                                                },
                                            )
                                        },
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
                                        onClick = {
                                            applyPortionPreset(
                                                preset = preset,
                                                gramsStateText = gramsState.text.toString(),
                                                onSetText = {
                                                    gramsState.setTextAndPlaceCursorAtEnd(it)
                                                    validationError = null
                                                },
                                            )
                                        },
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

                        // Compact optional note toggle / input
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
                                .weight(1.3f)
                                .height(buttonHeight),
                        ) {
                            Text(
                                text = if (scaledKcal != null) {
                                    "Log · ${formatWholeKcalCount(scaledKcal)} kcal"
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
            }
        } else {
            Spacer(modifier = Modifier.navigationBarsPadding().height(12.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PortionHeroPreviewCard(
    food: CustomFoodItem,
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
            val targetKcal = (food.kcalPer100g * scale).roundToInt().coerceAtLeast(0)
            val animatedKcal by animateIntAsState(
                targetValue = targetKcal,
                animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
                label = "custom_food_scaled_kcal",
            )
            val scaledProtein = food.proteinPer100g * scale
            val scaledCarbs = food.carbsPer100g * scale
            val scaledFat = food.fatPer100g * scale
            val ratioBadge = formatServingRatioBadge(grams = grams, defaultServingGrams = food.defaultServingGrams)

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
                            text = formatWholeKcalCount(animatedKcal.coerceAtLeast(0)),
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
                    PortionMacroCapsule(
                        label = "Protein",
                        grams = scaledProtein,
                        role = macroColors.protein,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    )
                    PortionMacroCapsule(
                        label = "Carbs",
                        grams = scaledCarbs,
                        role = macroColors.carbs,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    )
                    PortionMacroCapsule(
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
private fun PortionMacroCapsule(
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

private class CustomPortionDecimalTransformation : InputTransformation {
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

private fun applyPortionPreset(
    preset: PortionPreset,
    gramsStateText: String,
    onSetText: (String) -> Unit,
) {
    val nextGrams = when (val action = preset.action) {
        is PortionPresetAction.SetGrams -> action.grams
        is PortionPresetAction.AddGrams -> (parseNonNegativeDecimal(gramsStateText) ?: 0.0) + action.deltaGrams
    }
    onSetText(formatInputNumber(nextGrams))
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
    val brandPrefix = item.brand.trim().takeIf { brand ->
        brand.isNotEmpty() && !item.name.contains(brand, ignoreCase = true)
    }
    return listOfNotNull(brandPrefix, base, servingPart).joinToString(" · ")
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

internal fun buildPortionPresets(item: CustomFoodItem): List<PortionPreset> {
    val presets = mutableListOf<PortionPreset>()
    val serving = item.defaultServingGrams.takeIf { it > 0.0 } ?: 100.0
    val seenExactGrams = mutableListOf<Double>()

    fun addExactIfNew(id: String, label: String, grams: Double) {
        if (grams <= 0.0) return
        if (seenExactGrams.any { abs(it - grams) < 0.05 }) return
        seenExactGrams.add(grams)
        presets.add(PortionPreset(id = id, label = label, action = PortionPresetAction.SetGrams(grams)))
    }

    addExactIfNew(
        id = "serving_1x",
        label = formatServingChipLabel(item.defaultServingLabel, serving),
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
    presets.add(PortionPreset(id = "add_50", label = "+50g", action = PortionPresetAction.AddGrams(50.0)))
    presets.add(PortionPreset(id = "add_100", label = "+100g", action = PortionPresetAction.AddGrams(100.0)))
    return presets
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
    return NumberFormat.getIntegerInstance(Locale.getDefault()).format(value)
}

private fun sampleCustomFoods(): List<CustomFoodItem> = listOf(
    CustomFoodItem(
        id = 1L,
        name = "Chili Garlic Sauce",
        kcalPer100g = 200.0,
        proteinPer100g = 3.3,
        carbsPer100g = 13.3,
        fatPer100g = 16.7,
        defaultServingLabel = "1 serving",
        defaultServingGrams = 15.0,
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
        defaultServingLabel = "1 bowl",
        defaultServingGrams = 220.0,
        isFavorite = false,
    ),
    CustomFoodItem(
        id = 3L,
        name = "Pork Siomai",
        kcalPer100g = 225.0,
        proteinPer100g = 12.5,
        carbsPer100g = 15.0,
        fatPer100g = 12.5,
        defaultServingLabel = "4 pieces",
        defaultServingGrams = 100.0,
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
                onLogFood = { _, _, _, _ -> },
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
                onLogFood = { _, _, _, _ -> },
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
                onLogFood = { _, _, _, _ -> },
                onDismiss = {},
            )
        }
    }
}
