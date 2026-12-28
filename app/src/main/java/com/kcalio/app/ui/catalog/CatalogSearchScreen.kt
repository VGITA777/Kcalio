package com.kcalio.app.ui.catalog

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberSearchBarState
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
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.kcalio.app.R
import com.kcalio.app.domain.model.CatalogFilter
import com.kcalio.app.domain.model.FoodOriginType
import com.kcalio.app.domain.model.MealSlot
import com.kcalio.app.domain.model.UnifiedFoodItem
import com.kcalio.app.ui.diary.CustomFoodSheet
import com.kcalio.app.ui.diary.formatMacro
import com.kcalio.app.ui.theme.DataNumeralSmallStyle
import com.kcalio.app.ui.theme.KcalioTheme
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

private val CatalogDateFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("EEE, MMM d", Locale.getDefault())

@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
)
@Composable
fun CatalogSearchScreen(
    uiState: CatalogUiState,
    onNavigateBack: () -> Unit,
    onQueryChange: (String) -> Unit,
    onSelectFilter: (CatalogFilter) -> Unit,
    onSelectItem: (UnifiedFoodItem?) -> Unit,
    onToggleFavorite: (UnifiedFoodItem) -> Unit,
    onLogFood: (item: UnifiedFoodItem, mealSlot: MealSlot, grams: Double, notes: String) -> Unit,
    onCreateCustomFood: (
        name: String,
        brand: String,
        kcalPer100g: Double,
        proteinPer100g: Double,
        carbsPer100g: Double,
        fatPer100g: Double,
        defaultServingLabel: String,
        defaultServingGrams: Double,
    ) -> Unit,
    onUpdateCustomFood: (
        id: Long,
        name: String,
        brand: String,
        kcalPer100g: Double,
        proteinPer100g: Double,
        carbsPer100g: Double,
        fatPer100g: Double,
        defaultServingLabel: String,
        defaultServingGrams: Double,
    ) -> Unit,
    onSoftDeleteCustomFood: (id: Long) -> Unit,
    onHardDeleteCustomFood: (id: Long) -> Unit,
    onConsumeSnackbarEvent: (eventId: Long) -> Unit,
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val searchFieldState = rememberTextFieldState(initialText = uiState.query)
    val searchBarState = rememberSearchBarState()
    val keyboardController = LocalSoftwareKeyboardController.current

    var showPortionSheet by rememberSaveable { mutableStateOf(false) }
    var showCustomFoodSheet by rememberSaveable { mutableStateOf(false) }
    var editingCustomFoodId by rememberSaveable { mutableStateOf<Long?>(null) }

    LaunchedEffect(searchFieldState) {
        snapshotFlow { searchFieldState.text.toString() }.collect { query ->
            onQueryChange(query)
        }
    }

    LaunchedEffect(uiState.query) {
        if (searchFieldState.text.toString() != uiState.query) {
            searchFieldState.setTextAndPlaceCursorAtEnd(uiState.query)
        }
    }

    LaunchedEffect(uiState.snackbarEvent?.id) {
        val event = uiState.snackbarEvent ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(
            message = event.message,
            duration = SnackbarDuration.Short,
        )
        onConsumeSnackbarEvent(event.id)
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isExpandedTwoPane = maxWidth >= 840.dp && maxHeight >= 480.dp
        val isLargeWindow = maxWidth >= 1200.dp
        val isWideSinglePane = maxWidth >= 600.dp
        val horizontalMargin = if (isWideSinglePane) 24.dp else 16.dp

        Scaffold(
            containerColor = MaterialTheme.colorScheme.surface,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            topBar = {
                TopAppBar(
                    title = {
                        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            Text(
                                text = stringResource(R.string.food_catalog),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${uiState.targetDate.format(CatalogDateFormatter)} · ${uiState.defaultMealSlot.displayName}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    },
                    navigationIcon = {
                        TooltipBox(
                            positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
                                TooltipAnchorPosition.Below,
                            ),
                            tooltip = {
                                PlainTooltip(caretShape = TooltipDefaults.caretShape()) {
                                    Text(stringResource(R.string.navigate_back))
                                }
                            },
                            state = rememberTooltipState(),
                        ) {
                            IconButton(
                                onClick = onNavigateBack,
                                shapes = IconButtonDefaults.shapes(),
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_arrow_back),
                                    contentDescription = stringResource(R.string.navigate_back),
                                )
                            }
                        }
                    },
                    actions = {
                        FilledTonalButton(
                            onClick = {
                                editingCustomFoodId = null
                                showCustomFoodSheet = true
                            },
                            shapes = ButtonDefaults.shapesFor(ButtonDefaults.MinHeight),
                            contentPadding = ButtonDefaults.contentPaddingFor(
                                ButtonDefaults.MinHeight,
                            ),
                            modifier = Modifier.padding(end = 12.dp),
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_add),
                                contentDescription = null,
                                modifier = Modifier.size(
                                    ButtonDefaults.iconSizeFor(ButtonDefaults.MinHeight),
                                ),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.new_food),
                                style = ButtonDefaults.textStyleFor(ButtonDefaults.MinHeight),
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    },
                )
            },
        ) { innerPadding ->
            if (uiState.isLoading) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .consumeWindowInsets(innerPadding),
                    contentAlignment = Alignment.Center,
                ) {
                    ContainedLoadingIndicator()
                }
            } else if (isExpandedTwoPane) {
                val leadingPaneWidth = if (isLargeWindow) 412.dp else 360.dp
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .consumeWindowInsets(innerPadding)
                        .padding(horizontal = horizontalMargin),
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                ) {
                    CatalogListPane(
                        uiState = uiState,
                        searchFieldState = searchFieldState,
                        searchBarState = searchBarState,
                        highlightSelection = true,
                        onClearQuery = {
                            searchFieldState.setTextAndPlaceCursorAtEnd("")
                            onQueryChange("")
                        },
                        onSearchSubmit = { keyboardController?.hide() },
                        onSelectFilter = onSelectFilter,
                        onItemClick = { item -> onSelectItem(item) },
                        onToggleFavorite = onToggleFavorite,
                        onCreateCustomFoodClick = {
                            editingCustomFoodId = null
                            showCustomFoodSheet = true
                        },
                        modifier = Modifier
                            .width(leadingPaneWidth)
                            .fillMaxHeight(),
                    )

                    Surface(
                        shape = MaterialTheme.shapes.extraLarge,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .padding(vertical = 8.dp),
                    ) {
                        val selected = uiState.selectedItem
                        if (selected == null) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(32.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_search),
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier
                                            .size(36.dp)
                                            .semantics { hideFromAccessibility() },
                                    )
                                    Text(
                                        text = stringResource(R.string.catalog_select_prompt),
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        } else {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .imePadding()
                                    .verticalScroll(rememberScrollState())
                                    .padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                CatalogPortionContent(
                                    item = selected,
                                    targetDate = uiState.targetDate,
                                    initialMealSlot = uiState.defaultMealSlot,
                                    showDismissAction = false,
                                    onToggleFavorite = onToggleFavorite,
                                    onEditCustomFood = { id ->
                                        editingCustomFoodId = id
                                        showCustomFoodSheet = true
                                    },
                                    onSoftDeleteCustomFood = onSoftDeleteCustomFood,
                                    onHardDeleteCustomFood = onHardDeleteCustomFood,
                                    onLogFood = onLogFood,
                                    onDismiss = { onSelectItem(null) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .widthIn(max = 520.dp),
                                )
                            }
                        }
                    }
                }
            } else {
                val singlePaneModifier = if (isWideSinglePane) {
                    Modifier.widthIn(max = 420.dp)
                } else {
                    Modifier.fillMaxWidth()
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .consumeWindowInsets(innerPadding)
                        .padding(horizontal = horizontalMargin),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    CatalogListPane(
                        uiState = uiState,
                        searchFieldState = searchFieldState,
                        searchBarState = searchBarState,
                        highlightSelection = false,
                        onClearQuery = {
                            searchFieldState.setTextAndPlaceCursorAtEnd("")
                            onQueryChange("")
                        },
                        onSearchSubmit = { keyboardController?.hide() },
                        onSelectFilter = onSelectFilter,
                        onItemClick = { item ->
                            onSelectItem(item)
                            showPortionSheet = true
                        },
                        onToggleFavorite = onToggleFavorite,
                        onCreateCustomFoodClick = {
                            editingCustomFoodId = null
                            showCustomFoodSheet = true
                        },
                        modifier = singlePaneModifier.fillMaxHeight(),
                    )
                }
            }
        }

        if (!isExpandedTwoPane && showPortionSheet && uiState.selectedItem != null) {
            val selected = uiState.selectedItem
            CatalogPortionSheet(
                item = selected,
                targetDate = uiState.targetDate,
                initialMealSlot = uiState.defaultMealSlot,
                onToggleFavorite = onToggleFavorite,
                onEditCustomFood = { id ->
                    editingCustomFoodId = id
                    showCustomFoodSheet = true
                },
                onSoftDeleteCustomFood = { id ->
                    showPortionSheet = false
                    onSoftDeleteCustomFood(id)
                },
                onHardDeleteCustomFood = { id ->
                    showPortionSheet = false
                    onHardDeleteCustomFood(id)
                },
                onLogFood = { item, slot, grams, notes ->
                    onLogFood(item, slot, grams, notes)
                    showPortionSheet = false
                },
                onDismiss = { showPortionSheet = false },
            )
        }
    }

    if (showCustomFoodSheet) {
        val editingFood = editingCustomFoodId?.let { id ->
            uiState.customFoods.firstOrNull { it.id == id }
        }
        CustomFoodSheet(
            editingFood = editingFood,
            onDismiss = {
                editingCustomFoodId = null
                showCustomFoodSheet = false
            },
            onSave = { editingId, name, brand, kcal, protein, carbs, fat, servingLabel, servingGrams ->
                if (editingId == null) {
                    onCreateCustomFood(
                        name,
                        brand,
                        kcal,
                        protein,
                        carbs,
                        fat,
                        servingLabel,
                        servingGrams,
                    )
                } else {
                    onUpdateCustomFood(
                        editingId,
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
                editingCustomFoodId = null
                showCustomFoodSheet = false
            },
        )
    }
}

@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalLayoutApi::class,
)
@Composable
private fun CatalogListPane(
    uiState: CatalogUiState,
    searchFieldState: androidx.compose.foundation.text.input.TextFieldState,
    searchBarState: androidx.compose.material3.SearchBarState,
    highlightSelection: Boolean,
    onClearQuery: () -> Unit,
    onSearchSubmit: () -> Unit,
    onSelectFilter: (CatalogFilter) -> Unit,
    onItemClick: (UnifiedFoodItem) -> Unit,
    onToggleFavorite: (UnifiedFoodItem) -> Unit,
    onCreateCustomFoodClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Spacer(modifier = Modifier.height(2.dp))

        // Contained search pill on surface
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 720.dp),
        ) {
            SearchBarDefaults.InputField(
                textFieldState = searchFieldState,
                searchBarState = searchBarState,
                onSearch = { onSearchSubmit() },
                placeholder = { Text(stringResource(R.string.catalog_search_hint)) },
                leadingIcon = {
                    Icon(
                        painter = painterResource(R.drawable.ic_search),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                trailingIcon = {
                    if (uiState.query.isNotEmpty()) {
                        IconButton(
                            onClick = onClearQuery,
                            shapes = IconButtonDefaults.shapes(),
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_close),
                                contentDescription = stringResource(R.string.clear_search),
                            )
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }

        // Filter chips row
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            CatalogFilterChip(
                label = stringResource(R.string.catalog_filter_all),
                selected = uiState.selectedFilter == CatalogFilter.ALL,
                iconRes = null,
                onClick = { onSelectFilter(CatalogFilter.ALL) },
            )
            CatalogFilterChip(
                label = stringResource(R.string.catalog_filter_recents),
                selected = uiState.selectedFilter == CatalogFilter.RECENTS,
                iconRes = R.drawable.ic_history,
                onClick = { onSelectFilter(CatalogFilter.RECENTS) },
            )
            CatalogFilterChip(
                label = stringResource(R.string.catalog_filter_favorites),
                selected = uiState.selectedFilter == CatalogFilter.FAVORITES,
                iconRes = R.drawable.ic_star_filled,
                onClick = { onSelectFilter(CatalogFilter.FAVORITES) },
            )
        }

        val resultsLabel = when (uiState.items.size) {
            0 -> "No results"
            1 -> "1 result"
            else -> "${uiState.items.size} results"
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp)
                .semantics {
                    heading()
                    liveRegion = LiveRegionMode.Polite
                },
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Results",
                style = MaterialTheme.typography.titleSmallEmphasized,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = resultsLabel,
                style = DataNumeralSmallStyle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (uiState.items.isEmpty()) {
            Surface(
                shape = MaterialTheme.shapes.largeIncreased,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    val emptyMessage = when {
                        uiState.query.isNotBlank() ->
                            "No foods match \"${uiState.query.trim()}\"."
                        uiState.selectedFilter == CatalogFilter.RECENTS ->
                            "Foods you log appear here for fast one-tap re-logging."
                        uiState.selectedFilter == CatalogFilter.FAVORITES ->
                            "Star USDA or custom foods to keep them pinned here."
                        else -> "No catalog foods available."
                    }
                    Text(
                        text = emptyMessage,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FilledTonalButton(
                        onClick = onCreateCustomFoodClick,
                        shapes = ButtonDefaults.shapesFor(ButtonDefaults.MinHeight),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_add),
                            contentDescription = null,
                            modifier = Modifier.size(
                                ButtonDefaults.iconSizeFor(ButtonDefaults.MinHeight),
                            ),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.new_food))
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
            ) {
                itemsIndexed(
                    items = uiState.items,
                    key = { _, item -> "${item.sourceType.name}_${item.id}" },
                ) { index, item ->
                    val isSelected = highlightSelection &&
                        uiState.selectedItem?.let {
                            it.sourceType == item.sourceType && it.id == item.id
                        } == true
                    CatalogFoodRow(
                        item = item,
                        index = index,
                        count = uiState.items.size,
                        selected = isSelected,
                        onClick = { onItemClick(item) },
                        onToggleFavorite = { onToggleFavorite(item) },
                        modifier = Modifier.animateItem(),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CatalogFilterChip(
    label: String,
    selected: Boolean,
    iconRes: Int?,
    onClick: () -> Unit,
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        leadingIcon = if (selected) {
            {
                Icon(
                    painter = painterResource(R.drawable.ic_check),
                    contentDescription = null,
                    modifier = Modifier.size(FilterChipDefaults.IconSize),
                )
            }
        } else if (iconRes != null) {
            {
                Icon(
                    painter = painterResource(iconRes),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(FilterChipDefaults.IconSize),
                )
            }
        } else {
            null
        },
        shape = FilterChipDefaults.shapes().shape,
        colors = FilterChipDefaults.tonalFilterChipColors(),
        modifier = Modifier.semantics { role = Role.RadioButton },
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CatalogFoodRow(
    item: UnifiedFoodItem,
    index: Int,
    count: Int,
    selected: Boolean,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val containerColor = if (selected) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val contentColor = if (selected) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val supportingColor = if (selected) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    SegmentedListItem(
        onClick = onClick,
        shapes = ListItemDefaults.segmentedShapes(index = index, count = count),
        colors = ListItemDefaults.segmentedColors(
            containerColor = containerColor,
            contentColor = contentColor,
            supportingContentColor = supportingColor,
        ),
        supportingContent = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (item.brand.isNotBlank()) {
                    Text(
                        text = item.brand,
                        style = MaterialTheme.typography.bodySmall,
                        color = supportingColor,
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FoodOriginBadge(sourceType = item.sourceType)
                    Text(
                        text = "${item.kcalPer100g.roundToInt()} kcal/100g · " +
                            "P${formatMacro(item.proteinPer100g)} " +
                            "C${formatMacro(item.carbsPer100g)} " +
                            "F${formatMacro(item.fatPer100g)}",
                        style = DataNumeralSmallStyle,
                        color = supportingColor,
                    )
                }
            }
        },
        trailingContent = {
            IconToggleButton(
                checked = item.isFavorite,
                onCheckedChange = { onToggleFavorite() },
                shapes = IconButtonDefaults.toggleableShapes(),
            ) {
                Icon(
                    painter = painterResource(
                        if (item.isFavorite) R.drawable.ic_star_filled else R.drawable.ic_star,
                    ),
                    contentDescription = if (item.isFavorite) {
                        "Remove ${item.name} from favorites"
                    } else {
                        "Add ${item.name} to favorites"
                    },
                )
            }
        },
        modifier = modifier,
    ) {
        Text(
            text = item.name,
            style = MaterialTheme.typography.titleMediumEmphasized,
            color = contentColor,
        )
    }
}

private fun sampleCatalogUiState(
    selectedFilter: CatalogFilter = CatalogFilter.ALL,
    selectedItem: UnifiedFoodItem? = null,
): CatalogUiState {
    val items = listOf(
        UnifiedFoodItem(
            sourceType = FoodOriginType.CUSTOM,
            id = 1L,
            name = "Overnight Skyr & Berries",
            brand = "Home Kitchen",
            kcalPer100g = 112.0,
            proteinPer100g = 11.4,
            carbsPer100g = 12.8,
            fatPer100g = 1.6,
            defaultServingLabel = "1 jar",
            defaultServingGrams = 220.0,
            isFavorite = true,
        ),
        UnifiedFoodItem(
            sourceType = FoodOriginType.CATALOG,
            id = 171477L,
            name = "Chicken, broilers or fryers, breast, meat only, cooked, roasted",
            brand = "Poultry Products",
            kcalPer100g = 165.0,
            proteinPer100g = 31.0,
            carbsPer100g = 0.0,
            fatPer100g = 3.6,
            defaultServingLabel = "1 breast",
            defaultServingGrams = 140.0,
            isFavorite = true,
        ),
        UnifiedFoodItem(
            sourceType = FoodOriginType.CATALOG,
            id = 170285L,
            name = "Oats, rolled, dry",
            brand = "Cereal Grains and Pasta",
            kcalPer100g = 379.0,
            proteinPer100g = 13.2,
            carbsPer100g = 67.7,
            fatPer100g = 6.5,
            defaultServingLabel = "1/2 cup",
            defaultServingGrams = 40.0,
            isFavorite = false,
        ),
    )
    return CatalogUiState(
        query = "",
        selectedFilter = selectedFilter,
        items = items,
        selectedItem = selectedItem,
        targetDate = LocalDate.of(2026, 12, 28),
        targetDateIso = "2026-12-28",
        defaultMealSlot = MealSlot.LUNCH,
        isLoading = false,
    )
}

@Preview(name = "Catalog Phone Light", widthDp = 412, heightDp = 915, showBackground = true)
@Composable
private fun CatalogSearchPhoneLightPreview() {
    KcalioTheme(darkTheme = false, dynamicColor = false) {
        CatalogSearchPreviewHarness(sampleCatalogUiState())
    }
}

@Preview(name = "Catalog Phone Dark", widthDp = 412, heightDp = 915, showBackground = true)
@Composable
private fun CatalogSearchPhoneDarkPreview() {
    KcalioTheme(darkTheme = true, dynamicColor = false) {
        CatalogSearchPreviewHarness(sampleCatalogUiState(selectedFilter = CatalogFilter.FAVORITES))
    }
}

@Preview(name = "Catalog Tablet Expanded Light", widthDp = 1024, heightDp = 720, showBackground = true)
@Composable
private fun CatalogSearchTabletLightPreview() {
    val state = sampleCatalogUiState()
    KcalioTheme(darkTheme = false, dynamicColor = false) {
        CatalogSearchPreviewHarness(state.copy(selectedItem = state.items[1]))
    }
}

@Composable
private fun CatalogSearchPreviewHarness(uiState: CatalogUiState) {
    CatalogSearchScreen(
        uiState = uiState,
        onNavigateBack = {},
        onQueryChange = {},
        onSelectFilter = {},
        onSelectItem = {},
        onToggleFavorite = {},
        onLogFood = { _, _, _, _ -> },
        onCreateCustomFood = { _, _, _, _, _, _, _, _ -> },
        onUpdateCustomFood = { _, _, _, _, _, _, _, _, _ -> },
        onSoftDeleteCustomFood = {},
        onHardDeleteCustomFood = {},
        onConsumeSnackbarEvent = {},
    )
}
