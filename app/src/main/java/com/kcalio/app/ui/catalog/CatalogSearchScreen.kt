package com.kcalio.app.ui.catalog

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberSearchBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kcalio.app.R
import com.kcalio.app.domain.model.CatalogFilter
import com.kcalio.app.domain.model.FoodOriginType
import com.kcalio.app.domain.model.FoodPortion
import com.kcalio.app.domain.model.MealSlot
import com.kcalio.app.domain.model.NutritionLabelDraftResult
import com.kcalio.app.domain.model.PortionFormatter
import com.kcalio.app.domain.model.PortionUnitNormalizer
import com.kcalio.app.domain.model.UnifiedFoodItem
import com.kcalio.app.ui.components.FormFactorPreviews
import com.kcalio.app.ui.components.horizontalFadingEdge
import com.kcalio.app.ui.components.rememberWindowBreakpoints
import com.kcalio.app.ui.diary.CustomFoodSheet
import com.kcalio.app.ui.navigation.AppNavigationShell
import com.kcalio.app.ui.navigation.FloatingNavigationPillOverlayHeight
import com.kcalio.app.ui.navigation.LocalBottomNavigationBarHeight
import com.kcalio.app.ui.navigation.LocalContentWindowBreakpoints
import com.kcalio.app.ui.navigation.LocalHasBottomNavigationBar
import com.kcalio.app.ui.navigation.Route
import com.kcalio.app.ui.components.formatLocalizedDate
import com.kcalio.app.ui.theme.DataNumeralMediumStyle
import com.kcalio.app.ui.theme.DataNumeralSmallStyle
import com.kcalio.app.ui.theme.KcalioTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.drop
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.roundToInt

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
    isTopLevelTab: Boolean = false,
    hasBottomNavigationBar: Boolean = false,
    reselectEvents: Flow<Route>? = null,
    onOpenSettings: (() -> Unit)? = null,
    onOpenBarcodeScanner: () -> Unit = {},
    onOpenLabelScannerForCustomFood: () -> Unit = {},
    pendingCustomFoodOcrDraft: NutritionLabelDraftResult? = null,
    onConsumePendingCustomFoodOcrDraft: () -> Unit = {},
    externalSnackbarMessage: String? = null,
    onConsumeExternalSnackbarMessage: () -> Unit = {},
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val searchFieldState = rememberTextFieldState(initialText = uiState.query)
    val keyboardController = LocalSoftwareKeyboardController.current
    val currentOnQueryChange by rememberUpdatedState(onQueryChange)
    val rowResources = LocalCatalogRowResources.current ?: rememberCatalogRowResources()

    var showPortionSheet by rememberSaveable { mutableStateOf(false) }
    var showCustomFoodSheet by rememberSaveable { mutableStateOf(false) }
    var editingCustomFoodId by rememberSaveable { mutableStateOf<Long?>(null) }

    val lastDispatchedQuery = remember { QuerySyncHolder(uiState.query) }

    LaunchedEffect(searchFieldState) {
        snapshotFlow { searchFieldState.text.toString() }
            .drop(1)
            .collect { query ->
                lastDispatchedQuery.value = query
                currentOnQueryChange(query)
            }
    }

    SideEffect(uiState.query) {
        if (uiState.query != lastDispatchedQuery.value &&
            searchFieldState.text.toString() != uiState.query
        ) {
            lastDispatchedQuery.value = uiState.query
            searchFieldState.setTextAndPlaceCursorAtEnd(uiState.query)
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

    val currentOnConsumeExternalSnackbar by rememberUpdatedState(onConsumeExternalSnackbarMessage)
    if (!externalSnackbarMessage.isNullOrBlank()) {
        LaunchedEffect(externalSnackbarMessage) {
            snackbarHostState.showSnackbar(
                message = externalSnackbarMessage,
                duration = SnackbarDuration.Short,
            )
            currentOnConsumeExternalSnackbar()
        }
    }

    val applyQuickQuery: (String) -> Unit = remember(searchFieldState, keyboardController) {
        { nextQuery ->
            val trimmedCurrent = searchFieldState.text.toString().trim()
            val target = if (trimmedCurrent.equals(nextQuery, ignoreCase = true)) "" else nextQuery
            lastDispatchedQuery.value = target
            searchFieldState.setTextAndPlaceCursorAtEnd(target)
            currentOnQueryChange(target)
            keyboardController?.hide()
        }
    }

    val clearSearchQuery: () -> Unit = remember(searchFieldState) {
        {
            lastDispatchedQuery.value = ""
            searchFieldState.setTextAndPlaceCursorAtEnd("")
            currentOnQueryChange("")
        }
    }

    val breakpoints = LocalContentWindowBreakpoints.current ?: rememberWindowBreakpoints()
    val isExpandedTwoPane = breakpoints.isExpandedTwoPane
    val isLargeWindow = breakpoints.isLargeWindow
    val isWideSinglePane = breakpoints.isWideSinglePane
    val horizontalMargin = breakpoints.horizontalMargin
    val locale = LocalLocale.current.platformLocale
    val headerSubtitle = remember(uiState.targetDate, uiState.defaultMealSlot, locale) {
        "${formatLocalizedDate(uiState.targetDate, "EEE, MMM d", locale)} · ${uiState.defaultMealSlot.displayName}"
    }
    val floatingBottomBarHeight = if (hasBottomNavigationBar) {
        val shellHeight = LocalBottomNavigationBarHeight.current
        if (shellHeight > 0.dp) shellHeight else FloatingNavigationPillOverlayHeight
    } else {
        0.dp
    }
    val navBarBottomPadding = WindowInsets.navigationBars
        .asPaddingValues()
        .calculateBottomPadding() + floatingBottomBarHeight

    // Single-pass Box + Column avoids Scaffold's 4-pass SubcomposeLayout on every Catalog entry.
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(rowResources.surfaceColor),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .heightIn(min = 64.dp)
                    .padding(
                        start = if (isTopLevelTab) horizontalMargin else 4.dp,
                        end = if (isTopLevelTab && onOpenSettings != null) {
                            (horizontalMargin - 4.dp).coerceAtLeast(8.dp)
                        } else {
                            12.dp
                        },
                    ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (!isTopLevelTab) {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            painter = rowResources.arrowBackPainter,
                            contentDescription = stringResource(R.string.navigate_back),
                            tint = rowResources.onSurfaceColor,
                        )
                    }
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(1.dp),
                ) {
                    BasicText(
                        text = stringResource(R.string.food_catalog),
                        style = rowResources.topBarTitleStyle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    BasicText(
                        text = headerSubtitle,
                        style = rowResources.topBarSubtitleStyle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Row(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .heightIn(min = 40.dp)
                        .clip(CircleShape)
                        .background(rowResources.secondaryContainerColor)
                        .clickable(role = Role.Button) {
                            editingCustomFoodId = null
                            showCustomFoodSheet = true
                        }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        painter = rowResources.addPainter,
                        contentDescription = null,
                        tint = rowResources.onSecondaryContainerColor,
                        modifier = Modifier.size(18.dp),
                    )
                    BasicText(
                        text = stringResource(R.string.new_food),
                        style = rowResources.newFoodButtonTextStyle,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
                if (isTopLevelTab && onOpenSettings != null) {
                    IconButton(
                        onClick = onOpenSettings,
                        shapes = IconButtonDefaults.shapes(),
                    ) {
                        Icon(
                            painter = rowResources.settingsPainter,
                            contentDescription = stringResource(R.string.settings),
                            tint = rowResources.onSurfaceColor,
                        )
                    }
                }
            }

            if (isExpandedTwoPane) {
                val leadingPaneWidth = if (isLargeWindow) 420.dp else 372.dp
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(horizontal = horizontalMargin),
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                ) {
                    CatalogListPane(
                        isLoading = uiState.isLoading,
                        appliedQuery = uiState.appliedQuery,
                        selectedFilter = uiState.selectedFilter,
                        displayRows = uiState.displayRows,
                        customRows = uiState.customRows,
                        catalogRows = uiState.catalogRows,
                        selectedItemKey = uiState.selectedItem?.let { "${it.sourceType.name}_${it.id}" },
                        highlightSelection = true,
                        searchFieldState = searchFieldState,
                        rowResources = rowResources,
                        edgeBleedPadding = 0.dp,
                        bottomContentPadding = navBarBottomPadding,
                        reselectEvents = reselectEvents,
                        onClearQuery = clearSearchQuery,
                        onSearchSubmit = { keyboardController?.hide() },
                        onOpenBarcodeScanner = onOpenBarcodeScanner,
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
                            .padding(top = 8.dp, bottom = navBarBottomPadding + 8.dp),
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
                                        painter = rowResources.searchPainter,
                                        contentDescription = null,
                                        tint = rowResources.onSurfaceVariantColor,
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
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(horizontal = if (isWideSinglePane) horizontalMargin else 0.dp),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    CatalogListPane(
                        isLoading = uiState.isLoading,
                        appliedQuery = uiState.appliedQuery,
                        selectedFilter = uiState.selectedFilter,
                        displayRows = uiState.displayRows,
                        customRows = uiState.customRows,
                        catalogRows = uiState.catalogRows,
                        selectedItemKey = null,
                        highlightSelection = false,
                        searchFieldState = searchFieldState,
                        rowResources = rowResources,
                        edgeBleedPadding = edgeBleed,
                        bottomContentPadding = navBarBottomPadding,
                        reselectEvents = reselectEvents,
                        onClearQuery = clearSearchQuery,
                        onSearchSubmit = { keyboardController?.hide() },
                        onOpenBarcodeScanner = onOpenBarcodeScanner,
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

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = floatingBottomBarHeight)
                .imePadding(),
        )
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
            onScanNutritionLabel = onOpenLabelScannerForCustomFood,
            ocrPrefillDraft = if (editingCustomFoodId != null && editingFood == null) {
                null
            } else {
                pendingCustomFoodOcrDraft
            },
            onConsumeOcrPrefillDraft = onConsumePendingCustomFoodOcrDraft,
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
    isTopLevelTab: Boolean = false,
    hasBottomNavigationBar: Boolean = false,
    reselectEvents: Flow<Route>? = null,
    onOpenSettings: (() -> Unit)? = null,
    onOpenBarcodeScanner: () -> Unit = {},
    onOpenLabelScannerForCustomFood: () -> Unit = {},
    pendingCustomFoodOcrDraft: NutritionLabelDraftResult? = null,
    onConsumePendingCustomFoodOcrDraft: () -> Unit = {},
    externalSnackbarMessage: String? = null,
    onConsumeExternalSnackbarMessage: () -> Unit = {},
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
        isTopLevelTab = isTopLevelTab,
        hasBottomNavigationBar = hasBottomNavigationBar,
        reselectEvents = reselectEvents,
        onOpenSettings = onOpenSettings,
    )
}

private class QuerySyncHolder(var value: String)

private fun findMatchingQuickBrowseQuery(raw: CharSequence): String? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return null
    for (i in DefaultQuickBrowseCategories.indices) {
        val candidate = DefaultQuickBrowseCategories[i].query
        if (trimmed.length == candidate.length && trimmed.toString().equals(candidate, ignoreCase = true)) {
            return candidate
        }
    }
    return null
}

private val CatalogFilterChipShape = RoundedCornerShape(8.dp)

internal class CatalogRowResources(
    val singleShape: Shape,
    val topShape: Shape,
    val middleShape: Shape,
    val bottomShape: Shape,
    val surfaceColor: Color,
    val containerColor: Color,
    val selectedContainerColor: Color,
    val secondaryContainerColor: Color,
    val onSurfaceColor: Color,
    val onSurfaceVariantColor: Color,
    val onSecondaryContainerColor: Color,
    val outlineVariantColor: Color,
    val customBadgeLabel: String,
    val arrowBackPainter: Painter,
    val settingsPainter: Painter,
    val addPainter: Painter,
    val searchPainter: Painter,
    val barcodeScannerPainter: Painter,
    val closePainter: Painter,
    val checkPainter: Painter,
    val nutritionPainter: Painter,
    val historyPainter: Painter,
    val starFilledPainter: Painter,
    val starOutlinedPainter: Painter,
    val topBarTitleStyle: TextStyle,
    val topBarSubtitleStyle: TextStyle,
    val newFoodButtonTextStyle: TextStyle,
    val searchInputTextStyle: TextStyle,
    val searchPlaceholderStyle: TextStyle,
    val filterChipSelectedTextStyle: TextStyle,
    val filterChipUnselectedTextStyle: TextStyle,
    val sectionTitleStyle: TextStyle,
    val sectionCountStyle: TextStyle,
    val titleStyle: TextStyle,
    val selectedTitleStyle: TextStyle,
    val subtitleStyle: TextStyle,
    val selectedSubtitleStyle: TextStyle,
    val macroStyle: TextStyle,
    val selectedMacroStyle: TextStyle,
    val kcalStyle: TextStyle,
    val selectedKcalStyle: TextStyle,
    val unitStyle: TextStyle,
    val selectedUnitStyle: TextStyle,
    val customBadgeStyle: TextStyle,
    val quickChipActiveTextStyle: TextStyle,
    val quickChipInactiveTextStyle: TextStyle,
    val starPrimaryColorFilter: ColorFilter,
    val starSupportingColorFilter: ColorFilter,
    val starSelectedColorFilter: ColorFilter,
    val proteinSpanStyle: SpanStyle,
    val carbsSpanStyle: SpanStyle,
    val fatSpanStyle: SpanStyle,
) {
    private val macroSummaryCache = HashMap<String, AnnotatedString>(128)

    fun shapeFor(index: Int, count: Int): Shape = when {
        count <= 1 -> singleShape
        index == 0 -> topShape
        index == count - 1 -> bottomShape
        else -> middleShape
    }

    fun macroSummaryFor(row: CatalogDisplayRow): AnnotatedString {
        val text = row.macroText
        macroSummaryCache[text]?.let { return it }
        if (macroSummaryCache.size >= 512) {
            macroSummaryCache.clear()
        }
        val spans = if (text.isNotEmpty() && row.carbsDotIndex >= 0 && row.fatDotIndex >= 0) {
            listOf(
                AnnotatedString.Range(proteinSpanStyle, 0, 1),
                AnnotatedString.Range(carbsSpanStyle, row.carbsDotIndex, row.carbsDotIndex + 1),
                AnnotatedString.Range(fatSpanStyle, row.fatDotIndex, row.fatDotIndex + 1),
            )
        } else {
            emptyList()
        }
        return AnnotatedString(text = text, spanStyles = spans).also {
            macroSummaryCache[text] = it
        }
    }
}

internal val LocalCatalogRowResources = staticCompositionLocalOf<CatalogRowResources?> { null }

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ProvideCatalogRowResources(
    content: @Composable () -> Unit,
) {
    val resources = rememberCatalogRowResources()
    CompositionLocalProvider(
        LocalCatalogRowResources provides resources,
        content = content,
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun rememberCatalogRowResources(): CatalogRowResources {
    val colorScheme = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val macroColors = KcalioTheme.macroColors

    val singleShape = ListItemDefaults.segmentedShapes(index = 0, count = 1).shape
    val topShape = ListItemDefaults.segmentedShapes(index = 0, count = 3).shape
    val middleShape = ListItemDefaults.segmentedShapes(index = 1, count = 3).shape
    val bottomShape = ListItemDefaults.segmentedShapes(index = 2, count = 3).shape
    val arrowBackPainter = painterResource(R.drawable.ic_arrow_back)
    val settingsPainter = painterResource(R.drawable.ic_settings)
    val addPainter = painterResource(R.drawable.ic_add)
    val searchPainter = painterResource(R.drawable.ic_search)
    val barcodeScannerPainter = painterResource(R.drawable.ic_barcode_scanner)
    val closePainter = painterResource(R.drawable.ic_close)
    val checkPainter = painterResource(R.drawable.ic_check)
    val nutritionPainter = painterResource(R.drawable.ic_nutrition)
    val historyPainter = painterResource(R.drawable.ic_history)
    val starFilledPainter = painterResource(R.drawable.ic_star_filled)
    val starOutlinedPainter = painterResource(R.drawable.ic_star)
    val customBadgeLabel = stringResource(R.string.catalog_badge_custom)

    return remember(
        singleShape,
        topShape,
        middleShape,
        bottomShape,
        colorScheme.surface,
        colorScheme.surfaceContainerHigh,
        colorScheme.secondaryContainer,
        colorScheme.outlineVariant,
        colorScheme.onSurface,
        colorScheme.onSecondaryContainer,
        colorScheme.onSurfaceVariant,
        colorScheme.primary,
        customBadgeLabel,
        arrowBackPainter,
        settingsPainter,
        addPainter,
        searchPainter,
        barcodeScannerPainter,
        closePainter,
        checkPainter,
        nutritionPainter,
        historyPainter,
        starFilledPainter,
        starOutlinedPainter,
        typography,
        macroColors,
    ) {
        CatalogRowResources(
            singleShape = singleShape,
            topShape = topShape,
            middleShape = middleShape,
            bottomShape = bottomShape,
            surfaceColor = colorScheme.surface,
            containerColor = colorScheme.surfaceContainerHigh,
            selectedContainerColor = colorScheme.secondaryContainer,
            secondaryContainerColor = colorScheme.secondaryContainer,
            onSurfaceColor = colorScheme.onSurface,
            onSurfaceVariantColor = colorScheme.onSurfaceVariant,
            onSecondaryContainerColor = colorScheme.onSecondaryContainer,
            outlineVariantColor = colorScheme.outlineVariant,
            customBadgeLabel = customBadgeLabel,
            arrowBackPainter = arrowBackPainter,
            settingsPainter = settingsPainter,
            addPainter = addPainter,
            searchPainter = searchPainter,
            barcodeScannerPainter = barcodeScannerPainter,
            closePainter = closePainter,
            checkPainter = checkPainter,
            nutritionPainter = nutritionPainter,
            historyPainter = historyPainter,
            starFilledPainter = starFilledPainter,
            starOutlinedPainter = starOutlinedPainter,
            topBarTitleStyle = typography.titleLarge.copy(color = colorScheme.onSurface),
            topBarSubtitleStyle = typography.labelMedium.copy(color = colorScheme.onSurfaceVariant),
            newFoodButtonTextStyle = typography.labelLarge.copy(color = colorScheme.onSecondaryContainer),
            searchInputTextStyle = typography.bodyLarge.copy(color = colorScheme.onSurface),
            searchPlaceholderStyle = typography.bodyLarge.copy(color = colorScheme.onSurfaceVariant),
            filterChipSelectedTextStyle = typography.labelLarge.copy(color = colorScheme.onSecondaryContainer),
            filterChipUnselectedTextStyle = typography.labelLarge.copy(color = colorScheme.onSurfaceVariant),
            sectionTitleStyle = typography.titleSmallEmphasized.copy(color = colorScheme.onSurfaceVariant),
            sectionCountStyle = DataNumeralSmallStyle.copy(color = colorScheme.onSurfaceVariant),
            titleStyle = typography.titleSmallEmphasized.copy(color = colorScheme.onSurface),
            selectedTitleStyle = typography.titleSmallEmphasized.copy(color = colorScheme.onSecondaryContainer),
            subtitleStyle = typography.bodySmall.copy(color = colorScheme.onSurfaceVariant),
            selectedSubtitleStyle = typography.bodySmall.copy(color = colorScheme.onSecondaryContainer),
            macroStyle = DataNumeralSmallStyle.copy(color = colorScheme.onSurfaceVariant),
            selectedMacroStyle = DataNumeralSmallStyle.copy(color = colorScheme.onSecondaryContainer),
            kcalStyle = DataNumeralMediumStyle.copy(color = colorScheme.onSurface),
            selectedKcalStyle = DataNumeralMediumStyle.copy(color = colorScheme.onSecondaryContainer),
            unitStyle = typography.labelSmall.copy(color = colorScheme.onSurfaceVariant),
            selectedUnitStyle = typography.labelSmall.copy(color = colorScheme.onSecondaryContainer),
            customBadgeStyle = typography.labelSmall.copy(color = colorScheme.onSecondaryContainer),
            quickChipActiveTextStyle = typography.labelLarge.copy(color = colorScheme.onSecondaryContainer),
            quickChipInactiveTextStyle = typography.labelLarge.copy(color = colorScheme.primary),
            starPrimaryColorFilter = ColorFilter.tint(colorScheme.primary),
            starSupportingColorFilter = ColorFilter.tint(colorScheme.onSurfaceVariant),
            starSelectedColorFilter = ColorFilter.tint(colorScheme.onSecondaryContainer),
            proteinSpanStyle = SpanStyle(color = macroColors.protein.color),
            carbsSpanStyle = SpanStyle(color = macroColors.carbs.color),
            fatSpanStyle = SpanStyle(color = macroColors.fat.color),
        )
    }
}

@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
)
@Composable
private fun CatalogListPane(
    isLoading: Boolean,
    appliedQuery: String,
    selectedFilter: CatalogFilter,
    displayRows: List<CatalogDisplayRow>,
    customRows: List<CatalogDisplayRow>,
    catalogRows: List<CatalogDisplayRow>,
    selectedItemKey: String?,
    highlightSelection: Boolean,
    searchFieldState: TextFieldState,
    rowResources: CatalogRowResources,
    edgeBleedPadding: Dp,
    bottomContentPadding: Dp,
    onClearQuery: () -> Unit,
    onSearchSubmit: () -> Unit,
    onOpenBarcodeScanner: () -> Unit,
    onSelectFilter: (CatalogFilter) -> Unit,
    onSelectQuickQuery: (String) -> Unit,
    onItemClick: (UnifiedFoodItem) -> Unit,
    onToggleFavorite: (UnifiedFoodItem) -> Unit,
    onCreateCustomFoodClick: () -> Unit,
    modifier: Modifier = Modifier,
    reselectEvents: Flow<Route>? = null,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Spacer(modifier = Modifier.height(2.dp))

        CatalogSearchBar(
            searchFieldState = searchFieldState,
            resources = rowResources,
            edgeBleedPadding = edgeBleedPadding,
            onClearQuery = onClearQuery,
            onSearchSubmit = onSearchSubmit,
            onOpenBarcodeScanner = onOpenBarcodeScanner,
        )

        CatalogFilterChipsRow(
            selectedFilter = selectedFilter,
            resources = rowResources,
            edgeBleedPadding = edgeBleedPadding,
            surfaceColor = rowResources.surfaceColor,
            onSelectFilter = onSelectFilter,
        )

        if (selectedFilter == CatalogFilter.ALL) {
            CatalogQuickBrowseRow(
                searchFieldState = searchFieldState,
                edgeBleedPadding = edgeBleedPadding,
                surfaceColor = rowResources.surfaceColor,
                rowResources = rowResources,
                onSelectQuickQuery = onSelectQuickQuery,
            )
        }

        CatalogResultsList(
            isLoading = isLoading,
            appliedQuery = appliedQuery,
            selectedFilter = selectedFilter,
            displayRows = displayRows,
            customRows = customRows,
            catalogRows = catalogRows,
            selectedItemKey = selectedItemKey,
            highlightSelection = highlightSelection,
            edgeBleedPadding = edgeBleedPadding,
            bottomContentPadding = bottomContentPadding,
            reselectEvents = reselectEvents,
            rowResources = rowResources,
            onItemClick = onItemClick,
            onToggleFavorite = onToggleFavorite,
            onCreateCustomFoodClick = onCreateCustomFoodClick,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        )
    }
}

@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
)
@Composable
private fun CatalogSearchBar(
    searchFieldState: TextFieldState,
    resources: CatalogRowResources,
    edgeBleedPadding: Dp,
    onClearQuery: () -> Unit,
    onSearchSubmit: () -> Unit,
    onOpenBarcodeScanner: () -> Unit,
) {
    val placeholderText = stringResource(R.string.catalog_search_hint)
    val scanBarcodeCd = stringResource(R.string.catalog_scan_barcode_cd)
    val hasQuery by remember(searchFieldState) {
        computedStateOf { searchFieldState.text.isNotEmpty() }
    }
    var isInputMounted by remember { mutableStateOf(false) }
    var requestFocusOnMount by remember { mutableStateOf(false) }

    if (!isInputMounted) {
        // Keep Material3 SearchBarDefaults.InputField (and its TextField/SearchBarState tree)
        // unmounted until the user taps the search pill to type manually. Quick-browse chips
        // only update the lightweight pill text + clear button (~6ms recompose + ~17ms layout savings).
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = edgeBleedPadding)
                .widthIn(max = 720.dp)
                .heightIn(min = 56.dp)
                .clip(CircleShape)
                .background(resources.containerColor)
                .clickable(role = Role.Button) {
                    requestFocusOnMount = true
                    isInputMounted = true
                }
                .padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Icon(
                painter = resources.searchPainter,
                contentDescription = null,
                tint = resources.onSurfaceVariantColor,
                modifier = Modifier.size(24.dp),
            )
            BasicText(
                text = if (hasQuery) searchFieldState.text.toString() else placeholderText,
                style = if (hasQuery) resources.searchInputTextStyle else resources.searchPlaceholderStyle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (hasQuery) {
                IconButton(onClick = onClearQuery) {
                    Icon(
                        painter = resources.closePainter,
                        contentDescription = stringResource(R.string.clear_search),
                        tint = resources.onSurfaceVariantColor,
                    )
                }
            }
            IconButton(onClick = onOpenBarcodeScanner) {
                Icon(
                    painter = resources.barcodeScannerPainter,
                    contentDescription = scanBarcodeCd,
                    tint = resources.onSurfaceVariantColor,
                )
            }
        }
        return
    }

    val searchBarState = rememberSearchBarState()
    val focusRequester = remember { FocusRequester() }
    if (requestFocusOnMount) {
        LaunchedEffect(Unit) {
            focusRequester.requestFocus()
            requestFocusOnMount = false
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = edgeBleedPadding)
            .widthIn(max = 720.dp)
            .clip(CircleShape)
            .background(resources.containerColor),
    ) {
        SearchBarDefaults.InputField(
            textFieldState = searchFieldState,
            searchBarState = searchBarState,
            onSearch = { onSearchSubmit() },
            placeholder = {
                Text(
                    text = placeholderText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            leadingIcon = {
                Icon(
                    painter = resources.searchPainter,
                    contentDescription = null,
                    tint = resources.onSurfaceVariantColor,
                )
            },
            trailingIcon = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (hasQuery) {
                        IconButton(onClick = onClearQuery) {
                            Icon(
                                painter = resources.closePainter,
                                contentDescription = stringResource(R.string.clear_search),
                                tint = resources.onSurfaceVariantColor,
                            )
                        }
                    }
                    IconButton(onClick = onOpenBarcodeScanner) {
                        Icon(
                            painter = resources.barcodeScannerPainter,
                            contentDescription = scanBarcodeCd,
                            tint = resources.onSurfaceVariantColor,
                        )
                    }
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focusRequester),
        )
    }
}

@Composable
private fun CatalogFilterChipsRow(
    selectedFilter: CatalogFilter,
    resources: CatalogRowResources,
    edgeBleedPadding: Dp,
    surfaceColor: Color,
    onSelectFilter: (CatalogFilter) -> Unit,
) {
    val filterScrollState = rememberScrollState()

    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .horizontalFadingEdge(
                scrollState = filterScrollState,
                surfaceColor = surfaceColor,
            )
            .horizontalScroll(filterScrollState)
            .padding(horizontal = edgeBleedPadding),
    ) {
        CatalogFilterChip(
            label = stringResource(R.string.catalog_filter_all),
            selected = selectedFilter == CatalogFilter.ALL,
            iconPainter = null,
            resources = resources,
            onClick = { onSelectFilter(CatalogFilter.ALL) },
        )
        CatalogFilterChip(
            label = stringResource(R.string.catalog_filter_custom),
            selected = selectedFilter == CatalogFilter.CUSTOM,
            iconPainter = resources.nutritionPainter,
            resources = resources,
            onClick = { onSelectFilter(CatalogFilter.CUSTOM) },
        )
        CatalogFilterChip(
            label = stringResource(R.string.catalog_filter_recents),
            selected = selectedFilter == CatalogFilter.RECENTS,
            iconPainter = resources.historyPainter,
            resources = resources,
            onClick = { onSelectFilter(CatalogFilter.RECENTS) },
        )
        CatalogFilterChip(
            label = stringResource(R.string.catalog_filter_favorites),
            selected = selectedFilter == CatalogFilter.FAVORITES,
            iconPainter = resources.starFilledPainter,
            resources = resources,
            onClick = { onSelectFilter(CatalogFilter.FAVORITES) },
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CatalogQuickBrowseRow(
    searchFieldState: TextFieldState,
    edgeBleedPadding: Dp,
    surfaceColor: Color,
    rowResources: CatalogRowResources,
    onSelectQuickQuery: (String) -> Unit,
) {
    // Non-lazy horizontal Row for bounded 11-item static shortcuts eliminates LazyRow
    // SubcomposeLayout passes on Frame 1 of entering Catalog.
    val quickScrollState = rememberScrollState()
    val chipHeight = ButtonDefaults.ExtraSmallContainerHeight
    val chipPadding = ButtonDefaults.contentPaddingFor(chipHeight)
    val chipShape = ButtonDefaults.squareShape
    // Keep as State holder (do not read .value here) so typing only invalidates matching leaf chips.
    val activeQuickQueryState = remember(searchFieldState) {
        computedStateOf { findMatchingQuickBrowseQuery(searchFieldState.text) }
    }

    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .horizontalFadingEdge(
                scrollState = quickScrollState,
                surfaceColor = surfaceColor,
            )
            .horizontalScroll(quickScrollState)
            .padding(horizontal = edgeBleedPadding),
    ) {
        DefaultQuickBrowseCategories.forEach { category ->
            QuickBrowseChip(
                label = category.label,
                isActiveProvider = { activeQuickQueryState.value == category.query },
                shape = chipShape,
                contentPadding = chipPadding,
                resources = rowResources,
                onClick = { onSelectQuickQuery(category.query) },
            )
        }
    }
}

@Composable
private fun QuickBrowseChip(
    label: String,
    isActiveProvider: () -> Boolean,
    shape: Shape,
    contentPadding: PaddingValues,
    resources: CatalogRowResources,
    onClick: () -> Unit,
) {
    val isActive = isActiveProvider()
    Box(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .heightIn(min = 36.dp)
            .clip(shape)
            .then(
                if (isActive) {
                    Modifier.background(resources.secondaryContainerColor)
                } else {
                    Modifier.border(1.dp, resources.outlineVariantColor, shape)
                },
            )
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { selected = isActive }
            .padding(contentPadding),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            text = label,
            style = if (isActive) {
                resources.quickChipActiveTextStyle
            } else {
                resources.quickChipInactiveTextStyle
            },
            maxLines = 1,
            softWrap = false,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CatalogResultsList(
    isLoading: Boolean,
    appliedQuery: String,
    selectedFilter: CatalogFilter,
    displayRows: List<CatalogDisplayRow>,
    customRows: List<CatalogDisplayRow>,
    catalogRows: List<CatalogDisplayRow>,
    selectedItemKey: String?,
    highlightSelection: Boolean,
    edgeBleedPadding: Dp,
    bottomContentPadding: Dp,
    rowResources: CatalogRowResources,
    onItemClick: (UnifiedFoodItem) -> Unit,
    onToggleFavorite: (UnifiedFoodItem) -> Unit,
    onCreateCustomFoodClick: () -> Unit,
    modifier: Modifier = Modifier,
    reselectEvents: Flow<Route>? = null,
) {
    val listState = rememberLazyListState()
    if (reselectEvents != null) {
        LaunchedEffect(reselectEvents) {
            reselectEvents.collect { route ->
                if (route == Route.Foods) {
                    listState.animateScrollToItem(0)
                }
            }
        }
    }

    if (isLoading) {
        var showDelayedLoading by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) {
            delay(200L)
            showDelayedLoading = true
        }
        if (showDelayedLoading) {
            Box(
                modifier = modifier,
                contentAlignment = Alignment.Center,
            ) {
                ContainedLoadingIndicator()
            }
        } else {
            Spacer(modifier = modifier)
        }
        return
    }

    if (displayRows.isEmpty()) {
        Box(modifier = modifier) {
            Surface(
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = edgeBleedPadding),
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    val emptyMessage = when {
                        appliedQuery.isNotBlank() ->
                            "No foods match \"${appliedQuery.trim()}\"."
                        selectedFilter == CatalogFilter.CUSTOM ->
                            "No custom foods saved yet. Create one to log your favorite meals and recipes in seconds."
                        selectedFilter == CatalogFilter.RECENTS ->
                            "Foods you log appear here for fast one-tap re-logging."
                        selectedFilter == CatalogFilter.FAVORITES ->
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
                            painter = rowResources.addPainter,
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
        }
        return
    }

    val shouldSplitByOrigin = selectedFilter == CatalogFilter.ALL && appliedQuery.isBlank()
    val hasSplitSections = shouldSplitByOrigin && customRows.isNotEmpty() && catalogRows.isNotEmpty()
    val myFoodsHeading = if (hasSplitSections || selectedFilter == CatalogFilter.CUSTOM) {
        stringResource(R.string.catalog_section_my_foods)
    } else {
        ""
    }
    val popularHeading = if (hasSplitSections || (shouldSplitByOrigin && catalogRows.isNotEmpty())) {
        stringResource(R.string.catalog_section_popular)
    } else {
        ""
    }
    val singleSectionHeading = if (hasSplitSections) {
        ""
    } else if (shouldSplitByOrigin && catalogRows.isNotEmpty()) {
        popularHeading
    } else {
        when {
            appliedQuery.isNotBlank() -> stringResource(R.string.catalog_section_results)
            selectedFilter == CatalogFilter.CUSTOM -> myFoodsHeading
            selectedFilter == CatalogFilter.RECENTS -> stringResource(R.string.catalog_filter_recents)
            selectedFilter == CatalogFilter.FAVORITES -> stringResource(R.string.catalog_filter_favorites)
            else -> stringResource(R.string.catalog_section_catalog)
        }
    }

    val selectedItemKeyState = rememberUpdatedState(selectedItemKey)
    val selectedItemKeyProvider: () -> String? = remember(selectedItemKeyState) {
        { selectedItemKeyState.value }
    }

    val listContentPadding = remember(edgeBleedPadding, bottomContentPadding) {
        PaddingValues(
            start = edgeBleedPadding,
            end = edgeBleedPadding,
            top = 2.dp,
            bottom = bottomContentPadding + 28.dp,
        )
    }

    LazyColumn(
        state = listState,
        modifier = modifier,
        contentPadding = listContentPadding,
        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
    ) {
        if (hasSplitSections) {
            catalogSectionBlock(
                sectionKey = "section_custom",
                heading = myFoodsHeading,
                rows = customRows,
                showCustomPill = false,
                highlightSelection = highlightSelection,
                selectedItemKeyProvider = selectedItemKeyProvider,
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
                selectedItemKeyProvider = selectedItemKeyProvider,
                resources = rowResources,
                onItemClick = onItemClick,
                onToggleFavorite = onToggleFavorite,
            )
        } else {
            catalogSectionBlock(
                sectionKey = "section_unified",
                heading = singleSectionHeading,
                rows = displayRows,
                showCustomPill = selectedFilter != CatalogFilter.CUSTOM,
                highlightSelection = highlightSelection,
                selectedItemKeyProvider = selectedItemKeyProvider,
                resources = rowResources,
                onItemClick = onItemClick,
                onToggleFavorite = onToggleFavorite,
            )
        }
    }
}

private val NoSelectionProvider: () -> Boolean = { false }

private fun LazyListScope.catalogSectionBlock(
    sectionKey: String,
    heading: String,
    rows: List<CatalogDisplayRow>,
    showCustomPill: Boolean,
    highlightSelection: Boolean,
    selectedItemKeyProvider: () -> String?,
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
            BasicText(
                text = heading,
                style = resources.sectionTitleStyle,
            )
            BasicText(
                text = countLabel,
                style = resources.sectionCountStyle,
            )
        }
    }

    itemsIndexed(
        items = rows,
        key = { _, row -> row.key },
        contentType = { _, _ -> "food_row" },
    ) { index, row ->
        val isSelectedProvider = if (highlightSelection) {
            val rowKey = row.key
            remember(rowKey, selectedItemKeyProvider) {
                { selectedItemKeyProvider() == rowKey }
            }
        } else {
            NoSelectionProvider
        }
        CatalogFoodRow(
            row = row,
            shape = resources.shapeFor(index = index, count = rows.size),
            isSelectedProvider = isSelectedProvider,
            highlightSelection = highlightSelection,
            showCustomPill = showCustomPill && row.isCustom,
            resources = resources,
            onItemClick = onItemClick,
            onToggleFavorite = onToggleFavorite,
        )
    }
}

@Composable
private fun CatalogFilterChip(
    label: String,
    selected: Boolean,
    iconPainter: Painter?,
    resources: CatalogRowResources,
    onClick: () -> Unit,
) {
    val leadingPainter = if (selected) resources.checkPainter else iconPainter
    val leadingTint = if (selected) {
        resources.onSecondaryContainerColor
    } else {
        resources.onSurfaceVariantColor
    }
    Row(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .heightIn(min = 32.dp)
            .clip(CatalogFilterChipShape)
            .then(
                if (selected) {
                    Modifier.background(resources.secondaryContainerColor)
                } else {
                    Modifier.border(1.dp, resources.outlineVariantColor, CatalogFilterChipShape)
                },
            )
            .clickable(role = Role.RadioButton, onClick = onClick)
            .semantics { this.selected = selected }
            .padding(
                start = if (leadingPainter != null) 8.dp else 16.dp,
                end = 16.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (leadingPainter != null) {
            Icon(
                painter = leadingPainter,
                contentDescription = null,
                tint = leadingTint,
                modifier = Modifier.size(18.dp),
            )
        }
        BasicText(
            text = label,
            style = if (selected) {
                resources.filterChipSelectedTextStyle
            } else {
                resources.filterChipUnselectedTextStyle
            },
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun CatalogFoodRow(
    row: CatalogDisplayRow,
    shape: Shape,
    isSelectedProvider: () -> Boolean,
    highlightSelection: Boolean,
    showCustomPill: Boolean,
    resources: CatalogRowResources,
    onItemClick: (UnifiedFoodItem) -> Unit,
    onToggleFavorite: (UnifiedFoodItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val selected = isSelectedProvider()
    val item = row.item
    val containerColor = if (selected) resources.selectedContainerColor else resources.containerColor
    val titleStyle = if (selected) resources.selectedTitleStyle else resources.titleStyle
    val subtitleStyle = if (selected) resources.selectedSubtitleStyle else resources.subtitleStyle
    val macroStyle = if (selected) resources.selectedMacroStyle else resources.macroStyle
    val kcalStyle = if (selected) resources.selectedKcalStyle else resources.kcalStyle
    val unitStyle = if (selected) resources.selectedUnitStyle else resources.unitStyle

    val macroSummary = resources.macroSummaryFor(row)

    val interactionModifier = if (highlightSelection) {
        Modifier.selectable(
            selected = selected,
            onClick = { onItemClick(item) },
        )
    } else {
        Modifier.clickable(onClick = { onItemClick(item) })
    }

    val starPainter = if (item.isFavorite) {
        resources.starFilledPainter
    } else {
        resources.starOutlinedPainter
    }
    val starColorFilter = when {
        item.isFavorite -> resources.starPrimaryColorFilter
        selected -> resources.starSelectedColorFilter
        else -> resources.starSupportingColorFilter
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(containerColor)
            .then(interactionModifier)
            .padding(start = 16.dp, top = 12.dp, end = 8.dp, bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            BasicText(
                text = item.name,
                style = titleStyle,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val subtitleText = row.subtitleText
            if (showCustomPill) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    BasicText(
                        text = resources.customBadgeLabel,
                        style = resources.customBadgeStyle,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier
                            .background(resources.secondaryContainerColor, CircleShape)
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                    if (subtitleText != null) {
                        BasicText(
                            text = subtitleText,
                            style = subtitleStyle,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            } else if (subtitleText != null) {
                BasicText(
                    text = subtitleText,
                    style = subtitleStyle,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            BasicText(
                text = macroSummary,
                style = macroStyle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Column(horizontalAlignment = Alignment.End) {
            BasicText(
                text = row.kcalText,
                style = kcalStyle,
                maxLines = 1,
                softWrap = false,
            )
            BasicText(
                text = row.unitText,
                style = unitStyle,
                maxLines = 1,
                softWrap = false,
            )
        }
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .semantics { contentDescription = row.favoriteContentDescription }
                .toggleable(
                    value = item.isFavorite,
                    role = Role.Checkbox,
                    onValueChange = { onToggleFavorite(item) },
                )
                .drawBehind {
                    val iconPx = 24.dp.toPx()
                    val offset = (size.width - iconPx) * 0.5f
                    translate(left = offset, top = offset) {
                        with(starPainter) {
                            draw(
                                size = Size(iconPx, iconPx),
                                colorFilter = starColorFilter,
                            )
                        }
                    }
                },
        )
    }
}

internal fun formatCompactMacroGrams(value: Double): String {
    if (!value.isFinite() || value <= 0.0) return "0"
    return if (value >= 10.0) {
        value.roundToInt().toString()
    } else {
        val tenths = (value * 10.0).roundToInt()
        val whole = tenths / 10
        val frac = tenths % 10
        if (frac == 0) {
            whole.toString()
        } else {
            "$whole.$frac"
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

@Preview(name = "Catalog Top-Level Tab Phone Light", widthDp = 412, heightDp = 915, showBackground = true)
@Composable
private fun CatalogSearchTopLevelTabLightPreview() {
    KcalioTheme(darkTheme = false, dynamicColor = false) {
        AppNavigationShell(
            isTopLevelRoute = true,
            currentTopLevelRoute = Route.Foods,
            onSelectTopLevel = {},
        ) {
            CatalogSearchPreviewHarness(
                uiState = sampleCatalogUiState(),
                isTopLevelTab = true,
                hasBottomNavigationBar = LocalHasBottomNavigationBar.current,
                onOpenSettings = {},
            )
        }
    }
}

@Preview(name = "Catalog Top-Level Tab Phone Dark", widthDp = 412, heightDp = 915, showBackground = true)
@Composable
private fun CatalogSearchTopLevelTabDarkPreview() {
    KcalioTheme(darkTheme = true, dynamicColor = false) {
        AppNavigationShell(
            isTopLevelRoute = true,
            currentTopLevelRoute = Route.Foods,
            onSelectTopLevel = {},
        ) {
            CatalogSearchPreviewHarness(
                uiState = sampleCatalogUiState(),
                isTopLevelTab = true,
                hasBottomNavigationBar = LocalHasBottomNavigationBar.current,
                onOpenSettings = {},
            )
        }
    }
}

@Composable
private fun CatalogSearchPreviewHarness(
    uiState: CatalogUiState,
    isTopLevelTab: Boolean = false,
    hasBottomNavigationBar: Boolean = false,
    onOpenSettings: (() -> Unit)? = null,
) {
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
        isTopLevelTab = isTopLevelTab,
        hasBottomNavigationBar = hasBottomNavigationBar,
        onOpenSettings = onOpenSettings,
    )
}
