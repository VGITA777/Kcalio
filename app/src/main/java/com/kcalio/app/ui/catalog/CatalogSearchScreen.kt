package com.kcalio.app.ui.catalog

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.TextFieldState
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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.SearchBarState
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kcalio.app.R
import com.kcalio.app.domain.model.CatalogFilter
import com.kcalio.app.domain.model.FoodOriginType
import com.kcalio.app.domain.model.MealSlot
import com.kcalio.app.domain.model.UnifiedFoodItem
import com.kcalio.app.ui.components.horizontalFadingEdge
import com.kcalio.app.ui.diary.CustomFoodSheet
import com.kcalio.app.ui.diary.formatInputNumber
import com.kcalio.app.ui.theme.DataNumeralMediumStyle
import com.kcalio.app.ui.theme.DataNumeralSmallStyle
import com.kcalio.app.ui.theme.KcalioTheme
import com.kcalio.app.ui.theme.KcalioMacroColors
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private val CatalogDateFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("EEE, MMM d", Locale.getDefault())

internal data class QuickBrowseCategory(
    val label: String,
    val query: String,
)

internal val DefaultQuickBrowseCategories: List<QuickBrowseCategory> = listOf(
    QuickBrowseCategory(label = "Jollibee", query = "Jollibee"),
    QuickBrowseCategory(label = "Chowking", query = "Chowking"),
    QuickBrowseCategory(label = "Mang Inasal", query = "Mang Inasal"),
    QuickBrowseCategory(label = "Adobo", query = "Adobo"),
    QuickBrowseCategory(label = "Sinigang", query = "Sinigang"),
    QuickBrowseCategory(label = "Silog", query = "silog"),
    QuickBrowseCategory(label = "Street food", query = "Filipino Street Food"),
    QuickBrowseCategory(label = "Bakery", query = "Filipino Bakery"),
    QuickBrowseCategory(label = "Chicken", query = "Chicken"),
    QuickBrowseCategory(label = "Rice", query = "Rice"),
    QuickBrowseCategory(label = "Coffee", query = "Coffee"),
)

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

    val applyQuickQuery: (String) -> Unit = { nextQuery ->
        val trimmedCurrent = searchFieldState.text.toString().trim()
        val target = if (trimmedCurrent.equals(nextQuery, ignoreCase = true)) "" else nextQuery
        searchFieldState.setTextAndPlaceCursorAtEnd(target)
        onQueryChange(target)
        keyboardController?.hide()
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
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            modifier = Modifier.padding(end = 12.dp),
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_add),
                                contentDescription = null,
                                modifier = Modifier.size(
                                    ButtonDefaults.iconSizeFor(ButtonDefaults.MinHeight),
                                ),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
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
            if (isExpandedTwoPane) {
                val leadingPaneWidth = if (isLargeWindow) 420.dp else 372.dp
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
                        edgeBleedPadding = 0.dp,
                        onClearQuery = {
                            searchFieldState.setTextAndPlaceCursorAtEnd("")
                            onQueryChange("")
                        },
                        onSearchSubmit = { keyboardController?.hide() },
                        onSelectFilter = onSelectFilter,
                        onSelectQuickQuery = applyQuickQuery,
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
                                    pinFooterBar = false,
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
                val edgeBleed = if (isWideSinglePane) 0.dp else horizontalMargin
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
                        .padding(horizontal = if (isWideSinglePane) horizontalMargin else 0.dp),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    CatalogListPane(
                        uiState = uiState,
                        searchFieldState = searchFieldState,
                        searchBarState = searchBarState,
                        highlightSelection = false,
                        edgeBleedPadding = edgeBleed,
                        onClearQuery = {
                            searchFieldState.setTextAndPlaceCursorAtEnd("")
                            onQueryChange("")
                        },
                        onSearchSubmit = { keyboardController?.hide() },
                        onSelectFilter = onSelectFilter,
                        onSelectQuickQuery = applyQuickQuery,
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
)
@Composable
private fun CatalogListPane(
    uiState: CatalogUiState,
    searchFieldState: TextFieldState,
    searchBarState: SearchBarState,
    highlightSelection: Boolean,
    edgeBleedPadding: Dp,
    onClearQuery: () -> Unit,
    onSearchSubmit: () -> Unit,
    onSelectFilter: (CatalogFilter) -> Unit,
    onSelectQuickQuery: (String) -> Unit,
    onItemClick: (UnifiedFoodItem) -> Unit,
    onToggleFavorite: (UnifiedFoodItem) -> Unit,
    onCreateCustomFoodClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val macroColors = KcalioTheme.macroColors
    val horizontalPad = Modifier.padding(horizontal = edgeBleedPadding)

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Spacer(modifier = Modifier.height(2.dp))

        // Contained search pill on surface
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier
                .fillMaxWidth()
                .then(horizontalPad)
                .widthIn(max = 720.dp),
        ) {
            SearchBarDefaults.InputField(
                textFieldState = searchFieldState,
                searchBarState = searchBarState,
                onSearch = { onSearchSubmit() },
                placeholder = {
                    Text(
                        text = stringResource(R.string.catalog_search_hint),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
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

        // Primary filter chips (static 4-item non-lazy Row with fading edge on narrow widths)
        val filterScrollState = rememberScrollState()
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .horizontalFadingEdge(scrollState = filterScrollState)
                .horizontalScroll(filterScrollState)
                .padding(horizontal = edgeBleedPadding),
        ) {
            CatalogFilterChip(
                label = stringResource(R.string.catalog_filter_all),
                selected = uiState.selectedFilter == CatalogFilter.ALL,
                iconRes = null,
                onClick = { onSelectFilter(CatalogFilter.ALL) },
            )
            CatalogFilterChip(
                label = stringResource(R.string.catalog_filter_custom),
                selected = uiState.selectedFilter == CatalogFilter.CUSTOM,
                iconRes = R.drawable.ic_nutrition,
                onClick = { onSelectFilter(CatalogFilter.CUSTOM) },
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

        // Quick-browse Philippine & staple shortcuts (scroll-faded single row)
        if (uiState.selectedFilter == CatalogFilter.ALL) {
            val quickListState = rememberLazyListState()
            val chipHeight = ButtonDefaults.ExtraSmallContainerHeight
            val normalizedQuery = uiState.query.trim()

            LazyRow(
                state = quickListState,
                contentPadding = PaddingValues(horizontal = edgeBleedPadding),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalFadingEdge(listState = quickListState),
            ) {
                items(
                    items = DefaultQuickBrowseCategories,
                    key = { it.label },
                    contentType = { "quick_browse_chip" },
                ) { category ->
                    val isActive = normalizedQuery.equals(category.query, ignoreCase = true)
                    if (isActive) {
                        FilledTonalButton(
                            onClick = { onSelectQuickQuery(category.query) },
                            shape = ButtonDefaults.squareShape,
                            contentPadding = ButtonDefaults.contentPaddingFor(chipHeight),
                            modifier = Modifier.heightIn(min = 36.dp),
                        ) {
                            Text(
                                text = category.label,
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    } else {
                        OutlinedButton(
                            onClick = { onSelectQuickQuery(category.query) },
                            shape = ButtonDefaults.squareShape,
                            contentPadding = ButtonDefaults.contentPaddingFor(chipHeight),
                            modifier = Modifier.heightIn(min = 36.dp),
                        ) {
                            Text(
                                text = category.label,
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
            }
        }

        var showDelayedLoading by remember { mutableStateOf(false) }
        LaunchedEffect(uiState.isLoading) {
            if (uiState.isLoading) {
                delay(200L)
                showDelayedLoading = true
            } else {
                showDelayedLoading = false
            }
        }

        if (uiState.isLoading) {
            if (showDelayedLoading) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    ContainedLoadingIndicator()
                }
            } else {
                Spacer(modifier = Modifier.weight(1f))
            }
        } else if (uiState.items.isEmpty()) {
            Surface(
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier
                    .fillMaxWidth()
                    .then(horizontalPad),
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    val emptyMessage = when {
                        uiState.query.isNotBlank() ->
                            "No foods match \"${uiState.query.trim()}\"."
                        uiState.selectedFilter == CatalogFilter.CUSTOM ->
                            "No custom foods saved yet. Create one to log your favorite meals and recipes in seconds."
                        uiState.selectedFilter == CatalogFilter.RECENTS ->
                            "Foods you log appear here for fast one-tap re-logging."
                        uiState.selectedFilter == CatalogFilter.FAVORITES ->
                            "Star catalog or custom foods to keep them pinned here."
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
            val shouldSplitByOrigin = uiState.selectedFilter == CatalogFilter.ALL &&
                uiState.query.isBlank()
            val customItems = remember(uiState.items, shouldSplitByOrigin) {
                if (shouldSplitByOrigin) {
                    uiState.items.filter { it.sourceType == FoodOriginType.CUSTOM }
                } else {
                    emptyList()
                }
            }
            val catalogItems = remember(uiState.items, shouldSplitByOrigin) {
                if (shouldSplitByOrigin) {
                    uiState.items.filter { it.sourceType == FoodOriginType.CATALOG }
                } else {
                    emptyList()
                }
            }

            val myFoodsHeading = stringResource(R.string.catalog_section_my_foods)
            val popularHeading = stringResource(R.string.catalog_section_popular)
            val catalogHeading = stringResource(R.string.catalog_section_catalog)
            val resultsHeading = when {
                uiState.query.isNotBlank() -> stringResource(R.string.catalog_section_results)
                uiState.selectedFilter == CatalogFilter.CUSTOM -> myFoodsHeading
                uiState.selectedFilter == CatalogFilter.RECENTS -> stringResource(R.string.catalog_filter_recents)
                uiState.selectedFilter == CatalogFilter.FAVORITES -> stringResource(R.string.catalog_filter_favorites)
                else -> catalogHeading
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(
                    start = edgeBleedPadding,
                    end = edgeBleedPadding,
                    top = 2.dp,
                    bottom = 28.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
            ) {
                if (shouldSplitByOrigin && customItems.isNotEmpty() && catalogItems.isNotEmpty()) {
                    catalogSectionBlock(
                        sectionKey = "section_custom",
                        heading = myFoodsHeading,
                        items = customItems,
                        showCustomPill = false,
                        highlightSelection = highlightSelection,
                        selectedItem = uiState.selectedItem,
                        macroColors = macroColors,
                        onItemClick = onItemClick,
                        onToggleFavorite = onToggleFavorite,
                    )
                    item(key = "section_gap", contentType = "section_spacer") {
                        Spacer(modifier = Modifier.height(14.dp))
                    }
                    catalogSectionBlock(
                        sectionKey = "section_popular",
                        heading = popularHeading,
                        items = catalogItems,
                        showCustomPill = false,
                        highlightSelection = highlightSelection,
                        selectedItem = uiState.selectedItem,
                        macroColors = macroColors,
                        onItemClick = onItemClick,
                        onToggleFavorite = onToggleFavorite,
                    )
                } else {
                    val headingText = if (shouldSplitByOrigin && catalogItems.isNotEmpty()) {
                        popularHeading
                    } else {
                        resultsHeading
                    }
                    catalogSectionBlock(
                        sectionKey = "section_unified",
                        heading = headingText,
                        items = uiState.items,
                        showCustomPill = uiState.selectedFilter != CatalogFilter.CUSTOM,
                        highlightSelection = highlightSelection,
                        selectedItem = uiState.selectedItem,
                        macroColors = macroColors,
                        onItemClick = onItemClick,
                        onToggleFavorite = onToggleFavorite,
                    )
                }
            }
        }
    }
}

private fun LazyListScope.catalogSectionBlock(
    sectionKey: String,
    heading: String,
    items: List<UnifiedFoodItem>,
    showCustomPill: Boolean,
    highlightSelection: Boolean,
    selectedItem: UnifiedFoodItem?,
    macroColors: KcalioMacroColors,
    onItemClick: (UnifiedFoodItem) -> Unit,
    onToggleFavorite: (UnifiedFoodItem) -> Unit,
) {
    item(key = "${sectionKey}_header", contentType = "section_header") {
        val countLabel = if (items.size == 1) "1 item" else "${items.size} items"
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 4.dp, end = 4.dp, bottom = 6.dp)
                .semantics {
                    heading()
                    liveRegion = LiveRegionMode.Polite
                },
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = heading,
                style = MaterialTheme.typography.titleSmallEmphasized,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = countLabel,
                style = DataNumeralSmallStyle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    itemsIndexed(
        items = items,
        key = { _, item -> "${item.sourceType.name}_${item.id}" },
        contentType = { _, _ -> "food_row" },
    ) { index, item ->
        val isSelected = highlightSelection &&
            selectedItem?.let {
                it.sourceType == item.sourceType && it.id == item.id
            } == true
        CatalogFoodRow(
            item = item,
            index = index,
            count = items.size,
            selected = isSelected,
            showCustomPill = showCustomPill && item.sourceType == FoodOriginType.CUSTOM,
            macroColors = macroColors,
            onClick = { onItemClick(item) },
            onToggleFavorite = { onToggleFavorite(item) },
            modifier = Modifier.animateItem(),
        )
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
        label = {
            Text(
                text = label,
                maxLines = 1,
                softWrap = false,
            )
        },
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
        shapes = FilterChipDefaults.shapes(),
        colors = FilterChipDefaults.tonalFilterChipColors(),
        modifier = Modifier.semantics { role = Role.RadioButton },
    )
}

@OptIn(
    ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalLayoutApi::class,
)
@Composable
private fun CatalogFoodRow(
    item: UnifiedFoodItem,
    index: Int,
    count: Int,
    selected: Boolean,
    showCustomPill: Boolean,
    macroColors: KcalioMacroColors,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val servingReadout = formatCatalogRowReadout(item)
    val subtitleText = formatCatalogRowSubtitle(item)
    val servingScale = (item.defaultServingGrams.takeIf { it > 0.0 } ?: 100.0) / 100.0

    SegmentedListItem(
        selected = selected,
        onClick = onClick,
        shapes = ListItemDefaults.segmentedShapes(index = index, count = count),
        colors = ListItemDefaults.segmentedColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
            selectedContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            selectedSupportingContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            selectedTrailingContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        ),
        supportingContent = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (subtitleText != null || showCustomPill) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (showCustomPill) {
                            FoodOriginBadge(sourceType = FoodOriginType.CUSTOM)
                        }
                        if (subtitleText != null) {
                            Text(
                                text = subtitleText,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    CompactMacroDotLabel(
                        prefix = "P",
                        grams = item.proteinPer100g * servingScale,
                        dotColor = macroColors.protein.color,
                    )
                    CompactMacroDotLabel(
                        prefix = "C",
                        grams = item.carbsPer100g * servingScale,
                        dotColor = macroColors.carbs.color,
                    )
                    CompactMacroDotLabel(
                        prefix = "F",
                        grams = item.fatPer100g * servingScale,
                        dotColor = macroColors.fat.color,
                    )
                }
            }
        },
        trailingContent = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = servingReadout.kcalText,
                        style = DataNumeralMediumStyle,
                        maxLines = 1,
                    )
                    Text(
                        text = servingReadout.unitText,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                    )
                }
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
                        tint = if (item.isFavorite) {
                            MaterialTheme.colorScheme.primary
                        } else if (selected) {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }
        },
        modifier = modifier,
    ) {
        Text(
            text = item.name,
            style = MaterialTheme.typography.titleSmallEmphasized,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun CompactMacroDotLabel(
    prefix: String,
    grams: Double,
    dotColor: Color,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(dotColor)
                .semantics { hideFromAccessibility() },
        )
        Text(
            text = "$prefix ${formatCompactMacroGrams(grams)}g",
            style = DataNumeralSmallStyle,
            maxLines = 1,
            softWrap = false,
        )
    }
}

internal fun formatCompactMacroGrams(value: Double): String {
    if (!value.isFinite() || value <= 0.0) return "0"
    return if (value >= 10.0) {
        value.roundToInt().toString()
    } else {
        val roundedOne = (value * 10.0).roundToInt() / 10.0
        if (roundedOne % 1.0 == 0.0) {
            roundedOne.roundToInt().toString()
        } else {
            String.format(Locale.US, "%.1f", roundedOne)
        }
    }
}

internal data class CatalogRowReadout(
    val kcalText: String,
    val unitText: String,
)

internal fun formatCatalogRowReadout(item: UnifiedFoodItem): CatalogRowReadout {
    val servingGrams = item.defaultServingGrams.takeIf { it > 0.0 } ?: 100.0
    val isStandard100g = abs(servingGrams - 100.0) < 0.05 &&
        (item.defaultServingLabel.isBlank() || item.defaultServingLabel.equals("100g", ignoreCase = true))
    return if (isStandard100g) {
        CatalogRowReadout(
            kcalText = formatCatalogKcal(item.kcalPer100g.roundToInt()),
            unitText = "kcal / 100g",
        )
    } else {
        val servingKcal = (item.kcalPer100g * (servingGrams / 100.0)).roundToInt()
        val shortLabel = item.defaultServingLabel.trim().takeIf {
            it.isNotEmpty() && !it.equals("1 serving", ignoreCase = true) && it.length <= 12
        } ?: "${formatInputNumber(servingGrams)}g"
        CatalogRowReadout(
            kcalText = formatCatalogKcal(servingKcal),
            unitText = "kcal · $shortLabel",
        )
    }
}

internal fun formatCatalogRowSubtitle(item: UnifiedFoodItem): String? {
    val brandPart = item.brand.trim().takeIf { brand ->
        brand.isNotEmpty() && !item.name.contains(brand, ignoreCase = true)
    }
    val grams = item.defaultServingGrams.takeIf { it > 0.0 } ?: 100.0
    val gramsText = "${formatInputNumber(grams)}g"
    val servingLabel = item.defaultServingLabel.trim()
    val servingPart = when {
        abs(grams - 100.0) < 0.05 && (servingLabel.isEmpty() || servingLabel.equals("100g", ignoreCase = true)) ->
            "Per 100g"
        servingLabel.isEmpty() ||
            servingLabel.equals("1 serving", ignoreCase = true) ||
            servingLabel.equals(gramsText, ignoreCase = true) ->
            "$gramsText serving"
        else -> "$servingLabel ($gramsText)"
    }
    return listOfNotNull(brandPart, servingPart).joinToString(" · ").takeIf { it.isNotEmpty() }
}

private fun sampleCatalogUiState(
    selectedFilter: CatalogFilter = CatalogFilter.ALL,
    selectedItem: UnifiedFoodItem? = null,
    query: String = "",
): CatalogUiState {
    val items = listOf(
        UnifiedFoodItem(
            sourceType = FoodOriginType.CUSTOM,
            id = 1L,
            name = "Chili Garlic Sauce",
            brand = "",
            kcalPer100g = 200.0,
            proteinPer100g = 3.3,
            carbsPer100g = 13.3,
            fatPer100g = 16.7,
            defaultServingLabel = "1 tbsp",
            defaultServingGrams = 15.0,
            isFavorite = true,
        ),
        UnifiedFoodItem(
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
        UnifiedFoodItem(
            sourceType = FoodOriginType.CATALOG,
            id = 90000031L,
            name = "Chowking Pork Chao Fan",
            brand = "Chowking",
            kcalPer100g = 176.0,
            proteinPer100g = 6.2,
            carbsPer100g = 24.0,
            fatPer100g = 6.1,
            defaultServingLabel = "1 bowl",
            defaultServingGrams = 270.0,
            isFavorite = false,
        ),
        UnifiedFoodItem(
            sourceType = FoodOriginType.CATALOG,
            id = 90000111L,
            name = "Pork Adobo",
            brand = "Filipino Home-Cooked",
            kcalPer100g = 248.0,
            proteinPer100g = 17.4,
            carbsPer100g = 3.8,
            fatPer100g = 18.1,
            defaultServingLabel = "1 cup",
            defaultServingGrams = 160.0,
            isFavorite = false,
        ),
        UnifiedFoodItem(
            sourceType = FoodOriginType.CATALOG,
            id = 90000178L,
            name = "Tapsilog (Beef Tapa, Garlic Rice & Fried Egg)",
            brand = "Filipino Breakfast & Silog",
            kcalPer100g = 182.0,
            proteinPer100g = 10.2,
            carbsPer100g = 19.6,
            fatPer100g = 7.0,
            defaultServingLabel = "1 plate",
            defaultServingGrams = 320.0,
            isFavorite = false,
        ),
    )
    return CatalogUiState(
        query = query,
        selectedFilter = selectedFilter,
        items = items,
        selectedItem = selectedItem,
        targetDate = LocalDate.of(2026, 12, 29),
        targetDateIso = "2026-12-29",
        defaultMealSlot = MealSlot.BREAKFAST,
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

@Preview(name = "Catalog Phone Dark 360dp", widthDp = 360, heightDp = 860, showBackground = true)
@Composable
private fun CatalogSearchPhoneDarkPreview() {
    KcalioTheme(darkTheme = true, dynamicColor = false) {
        CatalogSearchPreviewHarness(sampleCatalogUiState(selectedFilter = CatalogFilter.ALL, query = "Jollibee"))
    }
}

@Preview(name = "Catalog Tablet Expanded Light", widthDp = 1024, heightDp = 760, showBackground = true)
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
