package com.kcalio.app.ui.catalog

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.IconToggleButtonShapes
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kcalio.app.R
import com.kcalio.app.domain.model.CatalogFilter
import com.kcalio.app.domain.model.FoodOriginType
import com.kcalio.app.domain.model.FoodPortion
import com.kcalio.app.domain.model.MealSlot
import com.kcalio.app.domain.model.PortionFormatter
import com.kcalio.app.domain.model.PortionUnitNormalizer
import com.kcalio.app.domain.model.UnifiedFoodItem
import com.kcalio.app.ui.components.FormFactorPreviews
import com.kcalio.app.ui.components.horizontalFadingEdge
import com.kcalio.app.ui.diary.CustomFoodSheet
import com.kcalio.app.ui.theme.DataNumeralMediumStyle
import com.kcalio.app.ui.theme.DataNumeralSmallStyle
import com.kcalio.app.ui.theme.KcalioMacroColors
import com.kcalio.app.ui.theme.KcalioTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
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
    onLogFood: (
        item: UnifiedFoodItem,
        quantity: Double,
        unit: String,
        grams: Double,
        mealSlot: MealSlot,
        notes: String,
    ) -> Unit,
    onCreateCustomFood: (
        name: String,
        brand: String,
        kcalPer100g: Double,
        proteinPer100g: Double,
        carbsPer100g: Double,
        fatPer100g: Double,
        portions: List<FoodPortion>,
    ) -> Unit,
    onUpdateCustomFood: (
        id: Long,
        name: String,
        brand: String,
        kcalPer100g: Double,
        proteinPer100g: Double,
        carbsPer100g: Double,
        fatPer100g: Double,
        portions: List<FoodPortion>,
    ) -> Unit,
    onSoftDeleteCustomFood: (id: Long) -> Unit,
    onHardDeleteCustomFood: (id: Long) -> Unit,
    onConsumeSnackbarEvent: (eventId: Long) -> Unit,
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val searchFieldState = rememberTextFieldState(initialText = uiState.query)
    val searchBarState = rememberSearchBarState()
    val keyboardController = LocalSoftwareKeyboardController.current
    val currentOnQueryChange by rememberUpdatedState(onQueryChange)

    var showPortionSheet by rememberSaveable { mutableStateOf(false) }
    var showCustomFoodSheet by rememberSaveable { mutableStateOf(false) }
    var editingCustomFoodId by rememberSaveable { mutableStateOf<Long?>(null) }

    LaunchedEffect(searchFieldState) {
        snapshotFlow { searchFieldState.text.toString() }
            .drop(1)
            .collect { query ->
                currentOnQueryChange(query)
            }
    }

    if (searchFieldState.text.toString() != uiState.query) {
        LaunchedEffect(uiState.query) {
            if (searchFieldState.text.toString() != uiState.query) {
                searchFieldState.setTextAndPlaceCursorAtEnd(uiState.query)
            }
        }
    }

    val activeSnackbarEvent = uiState.snackbarEvent
    if (activeSnackbarEvent != null) {
        LaunchedEffect(activeSnackbarEvent.id) {
            snackbarHostState.showSnackbar(
                message = activeSnackbarEvent.message,
                duration = SnackbarDuration.Short,
            )
            onConsumeSnackbarEvent(activeSnackbarEvent.id)
        }
    }

    val applyQuickQuery: (String) -> Unit = remember(searchFieldState, keyboardController) {
        { nextQuery ->
            val trimmedCurrent = searchFieldState.text.toString().trim()
            val target = if (trimmedCurrent.equals(nextQuery, ignoreCase = true)) "" else nextQuery
            searchFieldState.setTextAndPlaceCursorAtEnd(target)
            currentOnQueryChange(target)
            keyboardController?.hide()
        }
    }

    // Resolve window breakpoints directly without BoxWithConstraints SubcomposeLayout deferral.
    val windowSizePx = LocalWindowInfo.current.containerSize
    val density = LocalDensity.current
    val configuration = LocalConfiguration.current
    val windowWidthDp = if (windowSizePx.width > 0) {
        with(density) { windowSizePx.width.toDp() }
    } else {
        configuration.screenWidthDp.dp
    }
    val windowHeightDp = if (windowSizePx.height > 0) {
        with(density) { windowSizePx.height.toDp() }
    } else {
        configuration.screenHeightDp.dp
    }

    val isExpandedTwoPane = windowWidthDp >= 840.dp && windowHeightDp >= 480.dp
    val isLargeWindow = windowWidthDp >= 1200.dp
    val isWideSinglePane = windowWidthDp >= 600.dp
    val horizontalMargin = if (isWideSinglePane) 24.dp else 16.dp
    val headerSubtitle = remember(uiState.targetDate, uiState.defaultMealSlot) {
        "${uiState.targetDate.format(CatalogDateFormatter)} · ${uiState.defaultMealSlot.displayName}"
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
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
                            text = headerSubtitle,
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
            onLogFood = { item, quantity, unit, grams, slot, notes ->
                onLogFood(item, quantity, unit, grams, slot, notes)
                showPortionSheet = false
            },
            onDismiss = { showPortionSheet = false },
        )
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
            onSave = { editingId, name, brand, kcal, protein, carbs, fat, portions ->
                if (editingId == null) {
                    onCreateCustomFood(
                        name,
                        brand,
                        kcal,
                        protein,
                        carbs,
                        fat,
                        portions,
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
                        portions,
                    )
                }
                editingCustomFoodId = null
                showCustomFoodSheet = false
            },
        )
    }
}

@Deprecated("Use CatalogSearchScreen overload with portion parameters")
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
    CatalogSearchScreen(
        uiState = uiState,
        onNavigateBack = onNavigateBack,
        onQueryChange = onQueryChange,
        onSelectFilter = onSelectFilter,
        onSelectItem = onSelectItem,
        onToggleFavorite = onToggleFavorite,
        onLogFood = { item, _, _, grams, mealSlot, notes ->
            onLogFood(item, mealSlot, grams, notes)
        },
        onCreateCustomFood = { name, brand, kcal, protein, carbs, fat, portions ->
            val defaultPortion = portions.minByOrNull { it.sortOrder }
            val label = defaultPortion?.let {
                PortionFormatter.formatQuantityWithUnit(it.defaultQuantity, it.unitLabel)
            } ?: "100g"
            val grams = defaultPortion?.defaultTotalGrams ?: 100.0
            onCreateCustomFood(name, brand, kcal, protein, carbs, fat, label, grams)
        },
        onUpdateCustomFood = { id, name, brand, kcal, protein, carbs, fat, portions ->
            val defaultPortion = portions.minByOrNull { it.sortOrder }
            val label = defaultPortion?.let {
                PortionFormatter.formatQuantityWithUnit(it.defaultQuantity, it.unitLabel)
            } ?: "100g"
            val grams = defaultPortion?.defaultTotalGrams ?: 100.0
            onUpdateCustomFood(id, name, brand, kcal, protein, carbs, fat, label, grams)
        },
        onSoftDeleteCustomFood = onSoftDeleteCustomFood,
        onHardDeleteCustomFood = onHardDeleteCustomFood,
        onConsumeSnackbarEvent = onConsumeSnackbarEvent,
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private class CatalogRowResources(
    val listItemColors: ListItemColors,
    val singleShape: ListItemShapes,
    val topShape: ListItemShapes,
    val middleShape: ListItemShapes,
    val bottomShape: ListItemShapes,
    val favoriteToggleShapes: IconToggleButtonShapes,
    val starFilledPainter: Painter,
    val starOutlinedPainter: Painter,
    val titleStyle: TextStyle,
    val bodySmallStyle: TextStyle,
    val labelSmallStyle: TextStyle,
    val primaryColor: Color,
    val onSecondaryContainerColor: Color,
    val onSurfaceVariantColor: Color,
    val macroColors: KcalioMacroColors,
) {
    fun shapeFor(index: Int, count: Int): ListItemShapes = when {
        count <= 1 -> singleShape
        index == 0 -> topShape
        index == count - 1 -> bottomShape
        else -> middleShape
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
    val colorScheme = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val macroColors = KcalioTheme.macroColors
    val horizontalPad = Modifier.padding(horizontal = edgeBleedPadding)

    // Hoist all shared CompositionLocal, painter, color, and shape resolutions ONCE
    // outside LazyColumn so individual food rows perform zero repeated lookups during scroll/entry.
    val listItemColors = ListItemDefaults.segmentedColors(
        containerColor = colorScheme.surfaceContainerHigh,
        selectedContainerColor = colorScheme.secondaryContainer,
        selectedContentColor = colorScheme.onSecondaryContainer,
        selectedSupportingContentColor = colorScheme.onSecondaryContainer,
        selectedTrailingContentColor = colorScheme.onSecondaryContainer,
    )
    val singleShape = ListItemDefaults.segmentedShapes(index = 0, count = 1)
    val topShape = ListItemDefaults.segmentedShapes(index = 0, count = 3)
    val middleShape = ListItemDefaults.segmentedShapes(index = 1, count = 3)
    val bottomShape = ListItemDefaults.segmentedShapes(index = 2, count = 3)
    val favoriteToggleShapes = IconButtonDefaults.toggleableShapes()
    val starFilledPainter = painterResource(R.drawable.ic_star_filled)
    val starOutlinedPainter = painterResource(R.drawable.ic_star)

    val rowResources = remember(
        listItemColors,
        singleShape,
        topShape,
        middleShape,
        bottomShape,
        favoriteToggleShapes,
        starFilledPainter,
        starOutlinedPainter,
        typography,
        colorScheme.primary,
        colorScheme.onSecondaryContainer,
        colorScheme.onSurfaceVariant,
        macroColors,
    ) {
        CatalogRowResources(
            listItemColors = listItemColors,
            singleShape = singleShape,
            topShape = topShape,
            middleShape = middleShape,
            bottomShape = bottomShape,
            favoriteToggleShapes = favoriteToggleShapes,
            starFilledPainter = starFilledPainter,
            starOutlinedPainter = starOutlinedPainter,
            titleStyle = typography.titleSmallEmphasized,
            bodySmallStyle = typography.bodySmall,
            labelSmallStyle = typography.labelSmall,
            primaryColor = colorScheme.primary,
            onSecondaryContainerColor = colorScheme.onSecondaryContainer,
            onSurfaceVariantColor = colorScheme.onSurfaceVariant,
            macroColors = macroColors,
        )
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Spacer(modifier = Modifier.height(2.dp))

        // Contained search pill on surface
        Surface(
            shape = CircleShape,
            color = colorScheme.surfaceContainerHigh,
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
                        tint = colorScheme.onSurfaceVariant,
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

        // Primary filter chips (static 4-item non-lazy Row; skips offscreen FBO when it fits)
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
            val chipPadding = ButtonDefaults.contentPaddingFor(chipHeight)
            val chipShape = ButtonDefaults.squareShape
            val chipTextStyle = typography.labelLarge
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
                            shape = chipShape,
                            contentPadding = chipPadding,
                            modifier = Modifier.heightIn(min = 36.dp),
                        ) {
                            Text(
                                text = category.label,
                                style = chipTextStyle,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    } else {
                        OutlinedButton(
                            onClick = { onSelectQuickQuery(category.query) },
                            shape = chipShape,
                            contentPadding = chipPadding,
                            modifier = Modifier.heightIn(min = 36.dp),
                        ) {
                            Text(
                                text = category.label,
                                style = chipTextStyle,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
            }
        }

        if (uiState.isLoading) {
            var showDelayedLoading by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) {
                delay(200L)
                showDelayedLoading = true
            }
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
        } else if (uiState.displayRows.isEmpty()) {
            Surface(
                shape = MaterialTheme.shapes.extraLarge,
                color = colorScheme.surfaceContainerHigh,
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
                        style = typography.bodyMedium,
                        color = colorScheme.onSurfaceVariant,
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
            val customRows = uiState.customRows
            val catalogRows = uiState.catalogRows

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
                if (shouldSplitByOrigin && customRows.isNotEmpty() && catalogRows.isNotEmpty()) {
                    catalogSectionBlock(
                        sectionKey = "section_custom",
                        heading = myFoodsHeading,
                        rows = customRows,
                        showCustomPill = false,
                        highlightSelection = highlightSelection,
                        selectedItem = uiState.selectedItem,
                        resources = rowResources,
                        onItemClick = onItemClick,
                        onToggleFavorite = onToggleFavorite,
                    )
                    item(key = "section_gap", contentType = "section_spacer") {
                        Spacer(modifier = Modifier.height(14.dp))
                    }
                    catalogSectionBlock(
                        sectionKey = "section_popular",
                        heading = popularHeading,
                        rows = catalogRows,
                        showCustomPill = false,
                        highlightSelection = highlightSelection,
                        selectedItem = uiState.selectedItem,
                        resources = rowResources,
                        onItemClick = onItemClick,
                        onToggleFavorite = onToggleFavorite,
                    )
                } else {
                    val headingText = if (shouldSplitByOrigin && catalogRows.isNotEmpty()) {
                        popularHeading
                    } else {
                        resultsHeading
                    }
                    catalogSectionBlock(
                        sectionKey = "section_unified",
                        heading = headingText,
                        rows = uiState.displayRows,
                        showCustomPill = uiState.selectedFilter != CatalogFilter.CUSTOM,
                        highlightSelection = highlightSelection,
                        selectedItem = uiState.selectedItem,
                        resources = rowResources,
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
    rows: List<CatalogDisplayRow>,
    showCustomPill: Boolean,
    highlightSelection: Boolean,
    selectedItem: UnifiedFoodItem?,
    resources: CatalogRowResources,
    onItemClick: (UnifiedFoodItem) -> Unit,
    onToggleFavorite: (UnifiedFoodItem) -> Unit,
) {
    item(key = "${sectionKey}_header", contentType = "section_header") {
        val countLabel = if (rows.size == 1) "1 item" else "${rows.size} items"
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
                style = resources.titleStyle,
                color = resources.onSurfaceVariantColor,
            )
            Text(
                text = countLabel,
                style = DataNumeralSmallStyle,
                color = resources.onSurfaceVariantColor,
            )
        }
    }

    itemsIndexed(
        items = rows,
        key = { _, row -> row.key },
        contentType = { _, _ -> "food_row" },
    ) { index, row ->
        val item = row.item
        val isSelected = highlightSelection &&
            selectedItem?.let {
                it.sourceType == item.sourceType && it.id == item.id
            } == true
        CatalogFoodRow(
            row = row,
            shape = resources.shapeFor(index = index, count = rows.size),
            selected = isSelected,
            showCustomPill = showCustomPill && row.isCustom,
            resources = resources,
            onClick = { onItemClick(item) },
            onToggleFavorite = { onToggleFavorite(item) },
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

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CatalogFoodRow(
    row: CatalogDisplayRow,
    shape: ListItemShapes,
    selected: Boolean,
    showCustomPill: Boolean,
    resources: CatalogRowResources,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val item = row.item
    val macroColors = resources.macroColors
    val macroSummary = remember(row.proteinText, row.carbsText, row.fatText, macroColors) {
        buildAnnotatedString {
            withStyle(SpanStyle(color = macroColors.protein.color)) { append("●\u00A0") }
            append("P\u00A0")
            append(row.proteinText)
            append("g  ")
            withStyle(SpanStyle(color = macroColors.carbs.color)) { append("●\u00A0") }
            append("C\u00A0")
            append(row.carbsText)
            append("g  ")
            withStyle(SpanStyle(color = macroColors.fat.color)) { append("●\u00A0") }
            append("F\u00A0")
            append(row.fatText)
            append("g")
        }
    }

    SegmentedListItem(
        selected = selected,
        onClick = onClick,
        shapes = shape,
        colors = resources.listItemColors,
        supportingContent = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val subtitleText = row.subtitleText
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
                                style = resources.bodySmallStyle,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                Text(
                    text = macroSummary,
                    style = DataNumeralSmallStyle,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        trailingContent = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = row.kcalText,
                        style = DataNumeralMediumStyle,
                        maxLines = 1,
                    )
                    Text(
                        text = row.unitText,
                        style = resources.labelSmallStyle,
                        color = if (selected) {
                            resources.onSecondaryContainerColor
                        } else {
                            resources.onSurfaceVariantColor
                        },
                        maxLines = 1,
                    )
                }
                IconToggleButton(
                    checked = item.isFavorite,
                    onCheckedChange = { onToggleFavorite() },
                    shapes = resources.favoriteToggleShapes,
                ) {
                    Icon(
                        painter = if (item.isFavorite) {
                            resources.starFilledPainter
                        } else {
                            resources.starOutlinedPainter
                        },
                        contentDescription = if (item.isFavorite) {
                            "Remove ${item.name} from favorites"
                        } else {
                            "Add ${item.name} to favorites"
                        },
                        tint = if (item.isFavorite) {
                            resources.primaryColor
                        } else if (selected) {
                            resources.onSecondaryContainerColor
                        } else {
                            resources.onSurfaceVariantColor
                        },
                    )
                }
            }
        },
        modifier = modifier,
    ) {
        Text(
            text = item.name,
            style = resources.titleStyle,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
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
    val defaultPortion = item.defaultPortion
    val isStandard100g = defaultPortion == null ||
        (PortionUnitNormalizer.isGramUnit(defaultPortion.unitLabel) &&
            abs(defaultPortion.defaultTotalGrams - 100.0) < 0.05)
    return if (isStandard100g) {
        CatalogRowReadout(
            kcalText = formatCatalogKcal(item.kcalPer100g.roundToInt()),
            unitText = "kcal / 100g",
        )
    } else {
        val servingGrams = defaultPortion.defaultTotalGrams.takeIf { it > 0.0 } ?: 100.0
        val servingKcal = (item.kcalPer100g * (servingGrams / 100.0)).roundToInt()
        val formattedDefault = PortionFormatter.formatQuantityWithUnit(
            defaultPortion.defaultQuantity,
            defaultPortion.unitLabel,
        )
        val shortLabel = formattedDefault.takeIf {
            it.isNotEmpty() && !it.equals("1 serving", ignoreCase = true) && it.length <= 12
        } ?: "${PortionFormatter.formatQuantity(servingGrams)}g"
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
    val defaultPortion = item.defaultPortion
    val isStandard100g = defaultPortion == null ||
        (PortionUnitNormalizer.isGramUnit(defaultPortion.unitLabel) &&
            abs(defaultPortion.defaultTotalGrams - 100.0) < 0.05)
    val servingPart = if (isStandard100g) {
        "Per 100g"
    } else {
        PortionFormatter.formatServingChipLabel(defaultPortion)
    }
    val kcalPer100gPart = if (isStandard100g) {
        null
    } else {
        "${formatCatalogKcal(item.kcalPer100g.roundToInt())} kcal/100g"
    }
    return listOfNotNull(brandPart, servingPart, kcalPer100gPart)
        .joinToString(" · ")
        .takeIf { it.isNotEmpty() }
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
            portions = listOf(
                FoodPortion(unitLabel = "tbsp", gramsPerUnit = 15.0, defaultQuantity = 1.0, sortOrder = 0),
            ),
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
            portions = listOf(
                FoodPortion(unitLabel = "piece", gramsPerUnit = 120.0, defaultQuantity = 1.0, sortOrder = 0),
                FoodPortion(unitLabel = "bucket", gramsPerUnit = 960.0, defaultQuantity = 1.0, sortOrder = 1),
            ),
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
            portions = listOf(
                FoodPortion(unitLabel = "bowl", gramsPerUnit = 270.0, defaultQuantity = 1.0, sortOrder = 0),
            ),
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
            portions = listOf(
                FoodPortion(unitLabel = "cup", gramsPerUnit = 160.0, defaultQuantity = 1.0, sortOrder = 0),
                FoodPortion(unitLabel = "bowl", gramsPerUnit = 280.0, defaultQuantity = 1.0, sortOrder = 1),
            ),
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
            portions = listOf(
                FoodPortion(unitLabel = "plate", gramsPerUnit = 320.0, defaultQuantity = 1.0, sortOrder = 0),
            ),
            isFavorite = false,
        ),
    )
    val rows = items.map { it.toDisplayRow() }
    return CatalogUiState(
        query = query,
        selectedFilter = selectedFilter,
        items = items,
        displayRows = rows,
        customRows = rows.filter { it.isCustom },
        catalogRows = rows.filterNot { it.isCustom },
        selectedItem = selectedItem,
        targetDate = LocalDate.of(2026, 12, 29),
        targetDateIso = "2026-12-29",
        defaultMealSlot = MealSlot.BREAKFAST,
        isLoading = false,
    )
}

@FormFactorPreviews
@Composable
private fun CatalogSearchFormFactorPreview() {
    val state = sampleCatalogUiState()
    KcalioTheme(dynamicColor = false) {
        CatalogSearchPreviewHarness(state.copy(selectedItem = state.items[1]))
    }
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
        onLogFood = { _, _, _, _, _, _ -> },
        onCreateCustomFood = { _, _, _, _, _, _, _ -> },
        onUpdateCustomFood = { _, _, _, _, _, _, _, _ -> },
        onSoftDeleteCustomFood = {},
        onHardDeleteCustomFood = {},
        onConsumeSnackbarEvent = {},
    )
}
