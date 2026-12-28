package com.kcalio.app.ui.diary

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FloatingActionButtonMenu
import androidx.compose.material3.FloatingActionButtonMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumFlexibleTopAppBar
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleFloatingActionButton
import androidx.compose.material3.ToggleFloatingActionButtonDefaults.animateIcon
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.material3.toPath
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Morph
import com.kcalio.app.R
import com.kcalio.app.domain.model.ActiveGoal
import com.kcalio.app.domain.model.AiSource
import com.kcalio.app.domain.model.DailyNutritionSummary
import com.kcalio.app.domain.model.FoodLogEntry
import com.kcalio.app.domain.model.GoalDirection
import com.kcalio.app.domain.model.GoalMode
import com.kcalio.app.domain.model.MealSlot
import com.kcalio.app.domain.model.WeightLogEntry
import com.kcalio.app.domain.model.WeightRollingAverage
import com.kcalio.app.ui.theme.DataNumeralMediumStyle
import com.kcalio.app.ui.theme.DataNumeralSmallStyle
import com.kcalio.app.ui.theme.DataNumeralTitleStyle
import com.kcalio.app.ui.theme.HeroKcalNumeralStyle
import com.kcalio.app.ui.theme.KcalioTheme
import com.kcalio.app.ui.theme.MacroColorRole
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

private enum class ActiveDiarySheet {
    NONE,
    QUICK_ADD,
    LOG_CUSTOM_FOOD,
    CUSTOM_FOOD_FORM,
    WEIGHT_LOG,
}

private val HeaderDateFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("EEE, MMM d", Locale.getDefault())

private val FullDateFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("EEEE, MMM d, yyyy", Locale.getDefault())

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun DiaryScreen(
    uiState: DiaryUiState,
    onPreviousDay: () -> Unit,
    onNextDay: () -> Unit,
    onGoToToday: () -> Unit,
    onUpdateCustomFoodSearchQuery: (String) -> Unit,
    onLogQuickAdd: (
        mealSlot: MealSlot,
        foodName: String,
        kcal: Double,
        proteinG: Double,
        carbsG: Double,
        fatG: Double,
        grams: Double,
        notes: String,
    ) -> Unit,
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
    onLogCustomFood: (customFoodId: Long, mealSlot: MealSlot, grams: Double, notes: String) -> Unit,
    onToggleCustomFoodFavorite: (id: Long, isFavorite: Boolean) -> Unit,
    onSoftDeleteCustomFood: (id: Long) -> Unit,
    onHardDeleteCustomFood: (id: Long) -> Unit,
    onSoftDeleteFoodLog: (logId: Long) -> Unit,
    onUndoSoftDeleteFoodLog: (logId: Long) -> Unit,
    onConsumeSnackbarEvent: (eventId: Long) -> Unit,
    onOpenCatalog: (targetDateIso: String, mealSlot: MealSlot?) -> Unit = { _, _ -> },
    onOpenAiEstimator: (targetDateIso: String, mealSlot: MealSlot?) -> Unit = { _, _ -> },
    onOpenSettings: () -> Unit = {},
    onCopyYesterday: () -> Unit = {},
    onUpsertWeight: (weightKg: Double) -> Unit = {},
    onSoftDeleteWeight: () -> Unit = {},
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val undoLabel = stringResource(R.string.undo)

    var activeSheet by rememberSaveable { mutableStateOf(ActiveDiarySheet.NONE) }
    var sheetMealSlot by rememberSaveable { mutableStateOf(MealSlot.BREAKFAST) }
    var selectedCustomFoodId by rememberSaveable { mutableStateOf<Long?>(null) }
    var editingCustomFoodId by rememberSaveable { mutableStateOf<Long?>(null) }
    var fabMenuExpanded by rememberSaveable { mutableStateOf(false) }

    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    LaunchedEffect(uiState.snackbarEvent?.id) {
        val event = uiState.snackbarEvent ?: return@LaunchedEffect
        val result = snackbarHostState.showSnackbar(
            message = event.message,
            actionLabel = if (event.undoLogId != null) undoLabel else null,
            duration = SnackbarDuration.Short,
        )
        if (result == SnackbarResult.ActionPerformed && event.undoLogId != null) {
            onUndoSoftDeleteFoodLog(event.undoLogId)
        }
        onConsumeSnackbarEvent(event.id)
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isExpandedTwoPane = maxWidth >= 840.dp && maxHeight >= 480.dp
        val isLargeWindow = maxWidth >= 1200.dp
        val isWideSinglePane = maxWidth >= 600.dp
        val isMediumWindow = maxWidth >= 600.dp && maxHeight >= 480.dp
        val horizontalMargin = if (isWideSinglePane) 24.dp else 16.dp

        val entryCountLabel = when (uiState.summary.entryCount) {
            0 -> "No meals logged yet"
            1 -> "1 item logged"
            else -> "${uiState.summary.entryCount} items logged"
        }

        Scaffold(
            modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
            containerColor = MaterialTheme.colorScheme.surface,
            topBar = {
                MediumFlexibleTopAppBar(
                    title = { Text(stringResource(R.string.diary_title)) },
                    subtitle = {
                        Text(
                            text = if (uiState.isToday) {
                                "Today · $entryCountLabel"
                            } else {
                                "${uiState.selectedDate.format(HeaderDateFormatter)} · $entryCountLabel"
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    actions = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(end = 12.dp),
                        ) {
                            AnimatedVisibility(
                                visible = !uiState.isToday,
                                enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) +
                                    scaleIn(MaterialTheme.motionScheme.fastSpatialSpec()),
                                exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
                                    scaleOut(MaterialTheme.motionScheme.fastSpatialSpec()),
                            ) {
                                OutlinedButton(
                                    onClick = onGoToToday,
                                    shapes = ButtonDefaults.shapesFor(ButtonDefaults.MinHeight),
                                    contentPadding = ButtonDefaults.contentPaddingFor(
                                        ButtonDefaults.MinHeight,
                                    ),
                                ) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_today),
                                        contentDescription = null,
                                        modifier = Modifier.size(
                                            ButtonDefaults.iconSizeFor(ButtonDefaults.MinHeight),
                                        ),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = stringResource(R.string.today),
                                        style = ButtonDefaults.textStyleFor(ButtonDefaults.MinHeight),
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                            }

                            TooltipBox(
                                positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
                                    TooltipAnchorPosition.Below,
                                ),
                                tooltip = {
                                    PlainTooltip(caretShape = TooltipDefaults.caretShape()) {
                                        Text(stringResource(R.string.food_catalog))
                                    }
                                },
                                state = rememberTooltipState(),
                            ) {
                                FilledTonalIconButton(
                                    onClick = { onOpenCatalog(uiState.selectedDateIso, null) },
                                    shapes = IconButtonDefaults.shapes(),
                                ) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_search),
                                        contentDescription = stringResource(R.string.food_catalog),
                                    )
                                }
                            }

                            TooltipBox(
                                positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
                                    TooltipAnchorPosition.Below,
                                ),
                                tooltip = {
                                    PlainTooltip(caretShape = TooltipDefaults.caretShape()) {
                                        Text(stringResource(R.string.settings))
                                    }
                                },
                                state = rememberTooltipState(),
                            ) {
                                IconButton(
                                    onClick = onOpenSettings,
                                    shapes = IconButtonDefaults.shapes(),
                                ) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_settings),
                                        contentDescription = stringResource(R.string.settings),
                                    )
                                }
                            }
                        }
                    },
                    scrollBehavior = scrollBehavior,
                )
            },
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            floatingActionButton = {
                if (!uiState.isLoading && !isExpandedTwoPane) {
                    DiaryFabMenu(
                        expanded = fabMenuExpanded,
                        onExpandedChange = { fabMenuExpanded = it },
                        onAddFood = {
                            fabMenuExpanded = false
                            onOpenCatalog(
                                uiState.selectedDateIso,
                                defaultMealSlot(uiState.mealSlotSections),
                            )
                        },
                        onAiEstimate = {
                            fabMenuExpanded = false
                            onOpenAiEstimator(
                                uiState.selectedDateIso,
                                defaultMealSlot(uiState.mealSlotSections),
                            )
                        },
                        onQuickAdd = {
                            fabMenuExpanded = false
                            sheetMealSlot = defaultMealSlot(uiState.mealSlotSections)
                            activeSheet = ActiveDiarySheet.QUICK_ADD
                        },
                        onCustomFood = {
                            fabMenuExpanded = false
                            sheetMealSlot = defaultMealSlot(uiState.mealSlotSections)
                            activeSheet = ActiveDiarySheet.LOG_CUSTOM_FOOD
                        },
                    )
                }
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
                    Column(
                        modifier = Modifier
                            .width(leadingPaneWidth)
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState())
                            .padding(vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        DateSwitcherPill(
                            selectedDate = uiState.selectedDate,
                            isToday = uiState.isToday,
                            onPreviousDay = onPreviousDay,
                            onNextDay = onNextDay,
                        )

                        DailyHeroSummary(
                            summary = uiState.summary,
                            activeGoal = uiState.activeGoal,
                        )

                        WeightStrip(
                            selectedDateWeight = uiState.selectedDateWeight,
                            latestWeightAsOfDate = uiState.latestWeightAsOfDate,
                            sevenDayWeightAverage = uiState.sevenDayWeightAverage,
                            onClick = { activeSheet = ActiveDiarySheet.WEIGHT_LOG },
                        )

                        // Repositioned primary actions for expanded two-pane layouts
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            val buttonHeight = ButtonDefaults.MinHeight
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Button(
                                    onClick = {
                                        onOpenCatalog(
                                            uiState.selectedDateIso,
                                            defaultMealSlot(uiState.mealSlotSections),
                                        )
                                    },
                                    shapes = ButtonDefaults.shapesFor(buttonHeight),
                                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_search),
                                        contentDescription = null,
                                        modifier = Modifier.size(ButtonDefaults.iconSizeFor(buttonHeight)),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = stringResource(R.string.add_food),
                                        style = ButtonDefaults.textStyleFor(buttonHeight),
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                                FilledTonalButton(
                                    onClick = {
                                        sheetMealSlot = defaultMealSlot(uiState.mealSlotSections)
                                        activeSheet = ActiveDiarySheet.QUICK_ADD
                                    },
                                    shapes = ButtonDefaults.shapesFor(buttonHeight),
                                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_bolt),
                                        contentDescription = null,
                                        modifier = Modifier.size(ButtonDefaults.iconSizeFor(buttonHeight)),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = stringResource(R.string.quick_add),
                                        style = ButtonDefaults.textStyleFor(buttonHeight),
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                FilledTonalButton(
                                    onClick = {
                                        onOpenAiEstimator(
                                            uiState.selectedDateIso,
                                            defaultMealSlot(uiState.mealSlotSections),
                                        )
                                    },
                                    shapes = ButtonDefaults.shapesFor(buttonHeight),
                                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_auto_awesome),
                                        contentDescription = null,
                                        modifier = Modifier.size(ButtonDefaults.iconSizeFor(buttonHeight)),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = stringResource(R.string.ai_estimate),
                                        style = ButtonDefaults.textStyleFor(buttonHeight),
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                                CopyYesterdayButton(
                                    isCopying = uiState.isCopyingYesterday,
                                    onClick = onCopyYesterday,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }

                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        contentPadding = PaddingValues(top = 12.dp, bottom = 32.dp),
                        verticalArrangement = Arrangement.spacedBy(20.dp),
                    ) {
                        items(
                            items = uiState.mealSlotSections,
                            key = { it.mealSlot.name },
                        ) { section ->
                            MealSlotGroup(
                                section = section,
                                onQuickAddClick = {
                                    sheetMealSlot = section.mealSlot
                                    activeSheet = ActiveDiarySheet.QUICK_ADD
                                },
                                onAddFoodClick = {
                                    onOpenCatalog(uiState.selectedDateIso, section.mealSlot)
                                },
                                onDeleteEntry = onSoftDeleteFoodLog,
                                modifier = Modifier
                                    .widthIn(max = 560.dp)
                                    .animateItem(),
                            )
                        }
                    }
                }
            } else {
                val singlePaneModifier = if (isWideSinglePane) {
                    Modifier.widthIn(max = 420.dp)
                } else {
                    Modifier.fillMaxWidth()
                }
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .consumeWindowInsets(innerPadding),
                    contentPadding = PaddingValues(
                        start = horizontalMargin,
                        end = horizontalMargin,
                        top = innerPadding.calculateTopPadding() + 8.dp,
                        bottom = innerPadding.calculateBottomPadding() + 96.dp,
                    ),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    item(key = "date_switcher") {
                        DateSwitcherPill(
                            selectedDate = uiState.selectedDate,
                            isToday = uiState.isToday,
                            onPreviousDay = onPreviousDay,
                            onNextDay = onNextDay,
                            modifier = singlePaneModifier,
                        )
                    }

                    item(key = "daily_summary") {
                        DailyHeroSummary(
                            summary = uiState.summary,
                            activeGoal = uiState.activeGoal,
                            modifier = singlePaneModifier,
                        )
                    }

                    item(key = "weight_and_copy_strip") {
                        Column(
                            modifier = singlePaneModifier,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            WeightStrip(
                                selectedDateWeight = uiState.selectedDateWeight,
                                latestWeightAsOfDate = uiState.latestWeightAsOfDate,
                                sevenDayWeightAverage = uiState.sevenDayWeightAverage,
                                onClick = { activeSheet = ActiveDiarySheet.WEIGHT_LOG },
                            )
                            CopyYesterdayButton(
                                isCopying = uiState.isCopyingYesterday,
                                onClick = onCopyYesterday,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }

                    items(
                        items = uiState.mealSlotSections,
                        key = { it.mealSlot.name },
                    ) { section ->
                        MealSlotGroup(
                            section = section,
                            onQuickAddClick = {
                                sheetMealSlot = section.mealSlot
                                activeSheet = ActiveDiarySheet.QUICK_ADD
                            },
                            onAddFoodClick = {
                                onOpenCatalog(uiState.selectedDateIso, section.mealSlot)
                            },
                            onDeleteEntry = onSoftDeleteFoodLog,
                            modifier = singlePaneModifier.animateItem(),
                        )
                    }
                }
            }
        }
    }

    when (activeSheet) {
        ActiveDiarySheet.NONE -> Unit

        ActiveDiarySheet.QUICK_ADD -> {
            QuickAddSheet(
                initialMealSlot = sheetMealSlot,
                onDismiss = { activeSheet = ActiveDiarySheet.NONE },
                onSubmit = { slot, name, kcal, protein, carbs, fat, grams, notes ->
                    onLogQuickAdd(slot, name, kcal, protein, carbs, fat, grams, notes)
                    activeSheet = ActiveDiarySheet.NONE
                },
            )
        }

        ActiveDiarySheet.LOG_CUSTOM_FOOD -> {
            LogCustomFoodSheet(
                initialMealSlot = sheetMealSlot,
                customFoods = uiState.customFoodSearchResults,
                searchQuery = uiState.customFoodSearchQuery,
                selectedFoodId = selectedCustomFoodId,
                onSelectFoodId = { selectedCustomFoodId = it },
                onSearchQueryChange = onUpdateCustomFoodSearchQuery,
                onCreateNewFood = {
                    editingCustomFoodId = null
                    activeSheet = ActiveDiarySheet.CUSTOM_FOOD_FORM
                },
                onEditFood = { food ->
                    editingCustomFoodId = food.id
                    activeSheet = ActiveDiarySheet.CUSTOM_FOOD_FORM
                },
                onToggleFavorite = onToggleCustomFoodFavorite,
                onSoftDeleteFood = { id ->
                    if (selectedCustomFoodId == id) selectedCustomFoodId = null
                    onSoftDeleteCustomFood(id)
                },
                onHardDeleteFood = { id ->
                    if (selectedCustomFoodId == id) selectedCustomFoodId = null
                    onHardDeleteCustomFood(id)
                },
                onLogFood = { foodId, slot, grams, notes ->
                    onLogCustomFood(foodId, slot, grams, notes)
                    activeSheet = ActiveDiarySheet.NONE
                },
                onDismiss = { activeSheet = ActiveDiarySheet.NONE },
            )
        }

        ActiveDiarySheet.CUSTOM_FOOD_FORM -> {
            val editingFood = editingCustomFoodId?.let { id ->
                uiState.customFoods.firstOrNull { it.id == id }
            }
            CustomFoodSheet(
                editingFood = editingFood,
                onDismiss = { activeSheet = ActiveDiarySheet.LOG_CUSTOM_FOOD },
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
                    activeSheet = ActiveDiarySheet.LOG_CUSTOM_FOOD
                },
            )
        }

        ActiveDiarySheet.WEIGHT_LOG -> {
            WeightLogSheet(
                selectedDate = uiState.selectedDate,
                selectedDateWeight = uiState.selectedDateWeight,
                latestWeightAsOfDate = uiState.latestWeightAsOfDate,
                sevenDayWeightAverage = uiState.sevenDayWeightAverage,
                onDismiss = { activeSheet = ActiveDiarySheet.NONE },
                onSave = { weightKg ->
                    onUpsertWeight(weightKg)
                    activeSheet = ActiveDiarySheet.NONE
                },
                onDelete = {
                    onSoftDeleteWeight()
                    activeSheet = ActiveDiarySheet.NONE
                },
            )
        }
    }
}

private fun defaultMealSlot(sections: List<MealSlotSection>): MealSlot {
    return sections.firstOrNull { it.entries.isEmpty() }?.mealSlot ?: MealSlot.SNACKS
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DiaryFabMenu(
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onAddFood: () -> Unit,
    onAiEstimate: () -> Unit,
    onQuickAdd: () -> Unit,
    onCustomFood: () -> Unit,
) {
    FloatingActionButtonMenu(
        expanded = expanded,
        button = {
            ToggleFloatingActionButton(
                checked = expanded,
                onCheckedChange = onExpandedChange,
            ) {
                val iconRes = if (checkedProgress > 0.5f) R.drawable.ic_close else R.drawable.ic_add
                Icon(
                    painter = painterResource(iconRes),
                    contentDescription = stringResource(
                        if (expanded) R.string.close_menu else R.string.log_meal_action,
                    ),
                    modifier = Modifier.animateIcon({ checkedProgress }),
                )
            }
        },
    ) {
        FloatingActionButtonMenuItem(
            onClick = onAddFood,
            text = { Text(stringResource(R.string.add_food)) },
            icon = {
                Icon(
                    painter = painterResource(R.drawable.ic_search),
                    contentDescription = null,
                )
            },
        )
        FloatingActionButtonMenuItem(
            onClick = onAiEstimate,
            text = { Text(stringResource(R.string.ai_estimate)) },
            icon = {
                Icon(
                    painter = painterResource(R.drawable.ic_auto_awesome),
                    contentDescription = null,
                )
            },
        )
        FloatingActionButtonMenuItem(
            onClick = onQuickAdd,
            text = { Text(stringResource(R.string.quick_add)) },
            icon = {
                Icon(
                    painter = painterResource(R.drawable.ic_bolt),
                    contentDescription = null,
                )
            },
        )
        FloatingActionButtonMenuItem(
            onClick = onCustomFood,
            text = { Text(stringResource(R.string.custom_food)) },
            icon = {
                Icon(
                    painter = painterResource(R.drawable.ic_menu_book),
                    contentDescription = null,
                )
            },
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun WeightStrip(
    selectedDateWeight: WeightLogEntry?,
    latestWeightAsOfDate: WeightLogEntry?,
    sevenDayWeightAverage: WeightRollingAverage?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                shape = MaterialShapes.Circle.toShape(),
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier
                    .size(40.dp)
                    .semantics { hideFromAccessibility() },
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        painter = painterResource(R.drawable.ic_monitor_weight),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = stringResource(R.string.weight_strip_title),
                    style = MaterialTheme.typography.titleSmallEmphasized,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                val subtitleText = when {
                    selectedDateWeight != null ->
                        "Logged: ${formatWeightNumber(selectedDateWeight.weightKg)} kg"
                    latestWeightAsOfDate != null ->
                        "Latest: ${formatWeightNumber(latestWeightAsOfDate.weightKg)} kg · Tap to log"
                    else -> "Tap to log today's weight"
                }
                Text(
                    text = subtitleText,
                    style = DataNumeralSmallStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                val avgKg = sevenDayWeightAverage?.averageKg
                Text(
                    text = if (avgKg != null) {
                        "${formatWeightNumber(avgKg)} kg"
                    } else {
                        "—"
                    },
                    style = DataNumeralMediumStyle,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                val count = sevenDayWeightAverage?.sampleCount ?: 0
                Text(
                    text = "7d avg ($count/7)",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CopyYesterdayButton(
    isCopying: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val height = ButtonDefaults.MinHeight
    OutlinedButton(
        onClick = onClick,
        enabled = !isCopying,
        shapes = ButtonDefaults.shapesFor(height),
        contentPadding = ButtonDefaults.contentPaddingFor(height),
        modifier = modifier,
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_content_copy),
            contentDescription = null,
            modifier = Modifier.size(ButtonDefaults.iconSizeFor(height)),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = stringResource(R.string.copy_yesterday),
            style = ButtonDefaults.textStyleFor(height),
            maxLines = 1,
            softWrap = false,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DateSwitcherPill(
    selectedDate: LocalDate,
    isToday: Boolean,
    onPreviousDay: () -> Unit,
    onNextDay: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spatialSpec = MaterialTheme.motionScheme.fastSpatialSpec<androidx.compose.ui.unit.IntOffset>()
    val effectsSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()

    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            TooltipBox(
                positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
                    TooltipAnchorPosition.Below,
                ),
                tooltip = {
                    PlainTooltip(caretShape = TooltipDefaults.caretShape()) {
                        Text(stringResource(R.string.previous_day))
                    }
                },
                state = rememberTooltipState(),
            ) {
                IconButton(
                    onClick = onPreviousDay,
                    shapes = IconButtonDefaults.shapes(),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_chevron_left),
                        contentDescription = stringResource(R.string.previous_day),
                    )
                }
            }

            AnimatedContent(
                targetState = selectedDate to isToday,
                transitionSpec = {
                    val direction = if (targetState.first.isAfter(initialState.first)) 1 else -1
                    (fadeIn(effectsSpec) + slideInVertically(spatialSpec) { it / 3 * direction })
                        .togetherWith(
                            fadeOut(effectsSpec) + slideOutVertically(spatialSpec) { -it / 3 * direction },
                        )
                },
                label = "date_switcher_label",
                modifier = Modifier.weight(1f),
            ) { (date, today) ->
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = if (today) {
                            "Today, ${date.format(HeaderDateFormatter)}"
                        } else {
                            date.format(FullDateFormatter)
                        },
                        style = MaterialTheme.typography.titleSmallEmphasized,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            TooltipBox(
                positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
                    TooltipAnchorPosition.Below,
                ),
                tooltip = {
                    PlainTooltip(caretShape = TooltipDefaults.caretShape()) {
                        Text(stringResource(R.string.next_day))
                    }
                },
                state = rememberTooltipState(),
            ) {
                IconButton(
                    onClick = onNextDay,
                    shapes = IconButtonDefaults.shapes(),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_chevron_right),
                        contentDescription = stringResource(R.string.next_day),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private class MorphingPolygonShape(
    private val morph: Morph,
    private val progress: Float,
) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline {
        val path = morph.toPath(progress = progress.coerceIn(0f, 1f))
        val matrix = Matrix().apply { scale(size.width, size.height) }
        path.transform(matrix)
        return Outline.Generic(path)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DailyHeroSummary(
    summary: DailyNutritionSummary,
    activeGoal: ActiveGoal?,
    modifier: Modifier = Modifier,
) {
    val macroColors = KcalioTheme.macroColors
    val totalKcalInt = summary.totalKcal.roundToInt()
    val animatedKcal by animateIntAsState(
        targetValue = totalKcalInt,
        animationSpec = MaterialTheme.motionScheme.slowSpatialSpec(),
        label = "hero_kcal",
    )

    val goalTarget = activeGoal?.kcalTarget ?: 0
    val rawProgress = if (goalTarget > 0) {
        (summary.totalKcal / goalTarget.toDouble()).toFloat().coerceIn(0f, 1f)
    } else if (summary.totalKcal > 0.0) {
        0.35f
    } else {
        0f
    }
    val animatedProgress by animateFloatAsState(
        targetValue = rawProgress,
        animationSpec = MaterialTheme.motionScheme.slowSpatialSpec(),
        label = "hero_progress",
    )

    val isOverGoal = activeGoal != null && totalKcalInt > activeGoal.kcalTarget
    val isGoalReached = activeGoal != null && totalKcalInt >= activeGoal.kcalTarget && !isOverGoal
    val emblemMorph = remember { Morph(MaterialShapes.Sunny, MaterialShapes.Cookie9Sided) }

    Surface(
        shape = MaterialTheme.shapes.extraLargeIncreased,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = stringResource(R.string.energy_logged),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = animatedKcal.toString(),
                            style = HeroKcalNumeralStyle,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.alignByBaseline(),
                        )
                        Text(
                            text = "kcal",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.alignByBaseline(),
                        )
                    }

                    val statusText = if (activeGoal != null) {
                        val remaining = activeGoal.kcalTarget - totalKcalInt
                        when {
                            remaining > 0 -> "$remaining kcal left of ${activeGoal.kcalTarget} goal"
                            remaining == 0 -> "Daily target of ${activeGoal.kcalTarget} kcal reached"
                            else -> "${-remaining} kcal over ${activeGoal.kcalTarget} goal"
                        }
                    } else {
                        stringResource(R.string.no_goal_set)
                    }
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (isOverGoal) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }

                Spacer(modifier = Modifier.width(12.dp))

                // Morphing organic energy emblem (one custom animated hero element)
                val emblemContainer = when {
                    isOverGoal -> MaterialTheme.colorScheme.errorContainer
                    isGoalReached -> MaterialTheme.colorScheme.primaryContainer
                    else -> MaterialTheme.colorScheme.tertiaryContainer
                }
                val emblemContent = when {
                    isOverGoal -> MaterialTheme.colorScheme.onErrorContainer
                    isGoalReached -> MaterialTheme.colorScheme.onPrimaryContainer
                    else -> MaterialTheme.colorScheme.onTertiaryContainer
                }
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(MorphingPolygonShape(emblemMorph, animatedProgress))
                        .background(emblemContainer)
                        .semantics { hideFromAccessibility() },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(
                            if (isGoalReached) R.drawable.ic_check else R.drawable.ic_local_fire_department,
                        ),
                        contentDescription = null,
                        tint = emblemContent,
                        modifier = Modifier.size(28.dp),
                    )
                }
            }

            if (activeGoal != null && activeGoal.kcalTarget > 0) {
                val pct = (rawProgress * 100).roundToInt()
                LinearWavyProgressIndicator(
                    progress = { animatedProgress },
                    color = if (isOverGoal) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                    trackColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics {
                            contentDescription = "Calorie progress $pct percent of daily goal"
                        },
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MacroCapsule(
                    label = "Protein",
                    actualG = summary.totalProteinG,
                    targetG = activeGoal?.proteinTargetG,
                    role = macroColors.protein,
                    modifier = Modifier.weight(1f),
                )
                MacroCapsule(
                    label = "Carbs",
                    actualG = summary.totalCarbsG,
                    targetG = activeGoal?.carbsTargetG,
                    role = macroColors.carbs,
                    modifier = Modifier.weight(1f),
                )
                MacroCapsule(
                    label = "Fat",
                    actualG = summary.totalFatG,
                    targetG = activeGoal?.fatTargetG,
                    role = macroColors.fat,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun MacroCapsule(
    label: String,
    actualG: Double,
    targetG: Int?,
    role: MacroColorRole,
    modifier: Modifier = Modifier,
) {
    val targetFraction = if (targetG != null && targetG > 0) {
        (actualG / targetG.toDouble()).toFloat().coerceIn(0f, 1f)
    } else {
        0f
    }
    val animatedFraction by animateFloatAsState(
        targetValue = targetFraction,
        animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
        label = "macro_$label",
    )

    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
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
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }

            Text(
                text = if (targetG != null) {
                    "${actualG.roundToInt()}/${targetG}g"
                } else {
                    "${actualG.roundToInt()}g"
                },
                style = DataNumeralMediumStyle,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
            )

            if (targetG != null && targetG > 0) {
                LinearProgressIndicator(
                    progress = { animatedFraction },
                    color = role.color,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(CircleShape),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun mealSlotVisuals(mealSlot: MealSlot): MealSlotVisual {
    return when (mealSlot) {
        MealSlot.BREAKFAST -> MealSlotVisual(
            iconRes = R.drawable.ic_bakery_dining,
            shape = MaterialShapes.Sunny.toShape(),
            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        )

        MealSlot.LUNCH -> MealSlotVisual(
            iconRes = R.drawable.ic_lunch_dining,
            shape = MaterialShapes.Clover4Leaf.toShape(),
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        )

        MealSlot.DINNER -> MealSlotVisual(
            iconRes = R.drawable.ic_dinner_dining,
            shape = MaterialShapes.Arch.toShape(),
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        )

        MealSlot.SNACKS -> MealSlotVisual(
            iconRes = R.drawable.ic_nutrition,
            shape = MaterialShapes.Cookie7Sided.toShape(),
            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            contentColor = MaterialTheme.colorScheme.onSurface,
        )
    }
}

private data class MealSlotVisual(
    @DrawableRes val iconRes: Int,
    val shape: Shape,
    val containerColor: Color,
    val contentColor: Color,
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun MealSlotGroup(
    section: MealSlotSection,
    onQuickAddClick: () -> Unit,
    onAddFoodClick: () -> Unit,
    onDeleteEntry: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val visual = mealSlotVisuals(section.mealSlot)
    val slotKcal = section.totalKcal.roundToInt()

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Open section header with distinct organic shape badge
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp)
                .semantics { heading() },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.weight(1f),
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(visual.shape)
                        .background(visual.containerColor)
                        .semantics { hideFromAccessibility() },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(visual.iconRes),
                        contentDescription = null,
                        tint = visual.contentColor,
                        modifier = Modifier.size(20.dp),
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(
                        text = section.mealSlot.displayName,
                        style = MaterialTheme.typography.titleMediumEmphasized,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    if (section.entries.isNotEmpty()) {
                        Text(
                            text = formatCompactMacros(
                                proteinG = section.totalProteinG,
                                carbsG = section.totalCarbsG,
                                fatG = section.totalFatG,
                            ),
                            style = DataNumeralSmallStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "$slotKcal kcal",
                    style = DataNumeralTitleStyle,
                    color = if (slotKcal > 0) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )

                TooltipBox(
                    positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
                        TooltipAnchorPosition.Above,
                    ),
                    tooltip = {
                        PlainTooltip(caretShape = TooltipDefaults.caretShape()) {
                            Text("Add to ${section.mealSlot.displayName.lowercase()}")
                        }
                    },
                    state = rememberTooltipState(),
                ) {
                    FilledTonalIconButton(
                        onClick = onQuickAddClick,
                        shapes = IconButtonDefaults.shapes(),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_add),
                            contentDescription = "Add to ${section.mealSlot.displayName}",
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }

        if (section.entries.isEmpty()) {
            SegmentedListItem(
                onClick = onQuickAddClick,
                shapes = ListItemDefaults.segmentedShapes(index = 0, count = 1),
                colors = ListItemDefaults.segmentedColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                ),
                trailingContent = {
                    OutlinedButton(
                        onClick = onAddFoodClick,
                        shape = ButtonDefaults.squareShape,
                        contentPadding = ButtonDefaults.contentPaddingFor(
                            ButtonDefaults.ExtraSmallContainerHeight,
                        ),
                    ) {
                        Text(
                            text = stringResource(R.string.add_food),
                            style = ButtonDefaults.textStyleFor(
                                ButtonDefaults.ExtraSmallContainerHeight,
                            ),
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                },
            ) {
                Text(
                    text = "Tap to log ${section.mealSlot.displayName.lowercase()}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                section.entries.forEachIndexed { index, entry ->
                    FoodLogSegmentedRow(
                        entry = entry,
                        index = index,
                        count = section.entries.size,
                        onDelete = { onDeleteEntry(entry.id) },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun FoodLogSegmentedRow(
    entry: FoodLogEntry,
    index: Int,
    count: Int,
    onDelete: () -> Unit,
) {
    Surface(
        shape = ListItemDefaults.segmentedShapes(index = index, count = count).shape,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = entry.foodName,
                    style = MaterialTheme.typography.bodyLargeEmphasized,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                val weightPrefix = if (entry.grams > 0.0) "${formatInputNumber(entry.grams)}g · " else ""
                Text(
                    text = weightPrefix + formatCompactMacros(
                        proteinG = entry.proteinG,
                        carbsG = entry.carbsG,
                        fatG = entry.fatG,
                    ),
                    style = DataNumeralSmallStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = "${entry.kcal.roundToInt()} kcal",
                    style = DataNumeralMediumStyle,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                TooltipBox(
                    positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
                        TooltipAnchorPosition.Above,
                    ),
                    tooltip = {
                        PlainTooltip(caretShape = TooltipDefaults.caretShape()) {
                            Text("Delete ${entry.foodName}")
                        }
                    },
                    state = rememberTooltipState(),
                ) {
                    IconButton(
                        onClick = onDelete,
                        shapes = IconButtonDefaults.shapes(),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_delete),
                            contentDescription = "Delete ${entry.foodName}",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

private fun formatCompactMacros(
    proteinG: Double,
    carbsG: Double,
    fatG: Double,
): String {
    val nbsp = '\u00A0'
    return "P${nbsp}${formatInputNumber(proteinG)}g · " +
        "C${nbsp}${formatInputNumber(carbsG)}g · " +
        "F${nbsp}${formatInputNumber(fatG)}g"
}

private fun sampleDiaryUiState(isToday: Boolean = true, empty: Boolean = false): DiaryUiState {
    val today = LocalDate.of(2026, 12, 28)
    val selected = if (isToday) today else today.minusDays(1)
    if (empty) {
        return DiaryUiState(
            selectedDateIso = selected.toString(),
            selectedDate = selected,
            todayIso = today.toString(),
            isToday = isToday,
            summary = DailyNutritionSummary(dateIso = selected.toString()),
            activeGoal = ActiveGoal(
                effectiveDateIso = today.toString(),
                goalMode = GoalMode.MANUAL,
                goalDirection = GoalDirection.MAINTAIN,
                kcalTarget = 2100,
                proteinTargetG = 155,
                carbsTargetG = 210,
                fatTargetG = 70,
            ),
            mealSlotSections = MealSlot.entries.map { slot ->
                MealSlotSection(
                    mealSlot = slot,
                    entries = emptyList(),
                    totalKcal = 0.0,
                    totalProteinG = 0.0,
                    totalCarbsG = 0.0,
                    totalFatG = 0.0,
                )
            },
            isLoading = false,
        )
    }
    val breakfastEntries = listOf(
        FoodLogEntry(
            id = 1L,
            dateIso = selected.toString(),
            mealSlot = MealSlot.BREAKFAST,
            foodName = "Greek yogurt & toasted oats",
            grams = 240.0,
            kcal = 340.0,
            proteinG = 24.0,
            carbsG = 42.0,
            fatG = 8.0,
            aiSource = AiSource.MANUAL,
        ),
        FoodLogEntry(
            id = 2L,
            dateIso = selected.toString(),
            mealSlot = MealSlot.BREAKFAST,
            foodName = "Flat white",
            grams = 0.0,
            kcal = 115.0,
            proteinG = 6.0,
            carbsG = 10.0,
            fatG = 5.5,
            aiSource = AiSource.MANUAL,
        ),
    )
    val lunchEntries = listOf(
        FoodLogEntry(
            id = 3L,
            dateIso = selected.toString(),
            mealSlot = MealSlot.LUNCH,
            foodName = "Herb roasted chicken grain bowl",
            grams = 380.0,
            kcal = 585.0,
            proteinG = 48.0,
            carbsG = 54.0,
            fatG = 18.0,
            aiSource = AiSource.MANUAL,
        ),
    )
    val dinnerEntries = listOf(
        FoodLogEntry(
            id = 4L,
            dateIso = selected.toString(),
            mealSlot = MealSlot.DINNER,
            foodName = "Miso glazed salmon & greens",
            grams = 320.0,
            kcal = 510.0,
            proteinG = 41.0,
            carbsG = 26.0,
            fatG = 24.0,
            aiSource = AiSource.MANUAL,
        ),
    )
    val allEntries = breakfastEntries + lunchEntries + dinnerEntries
    return DiaryUiState(
        selectedDateIso = selected.toString(),
        selectedDate = selected,
        todayIso = today.toString(),
        isToday = isToday,
        summary = DailyNutritionSummary(
            dateIso = selected.toString(),
            totalKcal = allEntries.sumOf { it.kcal },
            totalProteinG = allEntries.sumOf { it.proteinG },
            totalCarbsG = allEntries.sumOf { it.carbsG },
            totalFatG = allEntries.sumOf { it.fatG },
            entryCount = allEntries.size,
        ),
        activeGoal = ActiveGoal(
            effectiveDateIso = today.toString(),
            goalMode = GoalMode.TIMEFRAME_PLAN,
            goalDirection = GoalDirection.LOSE,
            kcalTarget = 2100,
            proteinTargetG = 155,
            carbsTargetG = 210,
            fatTargetG = 70,
        ),
        mealSlotSections = listOf(
            MealSlotSection(
                mealSlot = MealSlot.BREAKFAST,
                entries = breakfastEntries,
                totalKcal = breakfastEntries.sumOf { it.kcal },
                totalProteinG = breakfastEntries.sumOf { it.proteinG },
                totalCarbsG = breakfastEntries.sumOf { it.carbsG },
                totalFatG = breakfastEntries.sumOf { it.fatG },
            ),
            MealSlotSection(
                mealSlot = MealSlot.LUNCH,
                entries = lunchEntries,
                totalKcal = lunchEntries.sumOf { it.kcal },
                totalProteinG = lunchEntries.sumOf { it.proteinG },
                totalCarbsG = lunchEntries.sumOf { it.carbsG },
                totalFatG = lunchEntries.sumOf { it.fatG },
            ),
            MealSlotSection(
                mealSlot = MealSlot.DINNER,
                entries = dinnerEntries,
                totalKcal = dinnerEntries.sumOf { it.kcal },
                totalProteinG = dinnerEntries.sumOf { it.proteinG },
                totalCarbsG = dinnerEntries.sumOf { it.carbsG },
                totalFatG = dinnerEntries.sumOf { it.fatG },
            ),
            MealSlotSection(
                mealSlot = MealSlot.SNACKS,
                entries = emptyList(),
                totalKcal = 0.0,
                totalProteinG = 0.0,
                totalCarbsG = 0.0,
                totalFatG = 0.0,
            ),
        ),
        selectedDateWeight = WeightLogEntry(
            dateIso = selected.toString(),
            weightKg = 74.2,
        ),
        latestWeightAsOfDate = WeightLogEntry(
            dateIso = selected.toString(),
            weightKg = 74.2,
        ),
        sevenDayWeightAverage = WeightRollingAverage(
            windowStartIso = selected.minusDays(6).toString(),
            windowEndIso = selected.toString(),
            averageKg = 74.5,
            sampleCount = 4,
            entries = emptyList(),
        ),
        isLoading = false,
    )
}

@Preview(name = "Phone Light", widthDp = 412, heightDp = 915, showBackground = true)
@Composable
private fun DiaryScreenPhoneLightPreview() {
    KcalioTheme(darkTheme = false, dynamicColor = false) {
        DiaryScreenPreviewHarness(uiState = sampleDiaryUiState(isToday = true))
    }
}

@Preview(name = "Phone Dark", widthDp = 412, heightDp = 915, showBackground = true)
@Composable
private fun DiaryScreenPhoneDarkPreview() {
    KcalioTheme(darkTheme = true, dynamicColor = false) {
        DiaryScreenPreviewHarness(uiState = sampleDiaryUiState(isToday = false))
    }
}

@Preview(name = "Tablet Expanded Light", widthDp = 1024, heightDp = 720, showBackground = true)
@Composable
private fun DiaryScreenTabletLightPreview() {
    KcalioTheme(darkTheme = false, dynamicColor = false) {
        DiaryScreenPreviewHarness(uiState = sampleDiaryUiState(isToday = true))
    }
}

@Preview(name = "Phone Empty State Light", widthDp = 412, heightDp = 915, showBackground = true)
@Composable
private fun DiaryScreenEmptyLightPreview() {
    KcalioTheme(darkTheme = false, dynamicColor = false) {
        DiaryScreenPreviewHarness(uiState = sampleDiaryUiState(isToday = true, empty = true))
    }
}

@Composable
private fun DiaryScreenPreviewHarness(uiState: DiaryUiState) {
    DiaryScreen(
        uiState = uiState,
        onPreviousDay = {},
        onNextDay = {},
        onGoToToday = {},
        onUpdateCustomFoodSearchQuery = {},
        onLogQuickAdd = { _, _, _, _, _, _, _, _ -> },
        onCreateCustomFood = { _, _, _, _, _, _, _, _ -> },
        onUpdateCustomFood = { _, _, _, _, _, _, _, _, _ -> },
        onLogCustomFood = { _, _, _, _ -> },
        onToggleCustomFoodFavorite = { _, _ -> },
        onSoftDeleteCustomFood = {},
        onHardDeleteCustomFood = {},
        onSoftDeleteFoodLog = {},
        onUndoSoftDeleteFoodLog = {},
        onConsumeSnackbarEvent = {},
    )
}
