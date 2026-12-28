package com.kcalio.app.ui.diary

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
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
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Morph
import com.kcalio.app.R
import com.kcalio.app.domain.model.ActiveGoal
import com.kcalio.app.domain.model.AiSource
import com.kcalio.app.domain.model.DailyNutritionSummary
import com.kcalio.app.domain.model.FoodLogEntry
import com.kcalio.app.domain.model.FoodPortion
import com.kcalio.app.domain.model.GoalCalculationInput
import com.kcalio.app.domain.model.GoalDirection
import com.kcalio.app.domain.model.GoalMode
import com.kcalio.app.domain.model.LoggedDaySummary
import com.kcalio.app.domain.model.MealSlot
import com.kcalio.app.domain.model.PortionFormatter
import com.kcalio.app.domain.model.WeightLogEntry
import com.kcalio.app.domain.model.WeightRollingAverage
import com.kcalio.app.ui.components.horizontalFadingEdge
import com.kcalio.app.ui.components.rememberWindowBreakpoints
import com.kcalio.app.ui.settings.GoalCalculatorSheet
import com.kcalio.app.ui.theme.DataNumeralMediumStyle
import com.kcalio.app.ui.theme.DataNumeralSmallStyle
import com.kcalio.app.ui.theme.DataNumeralTitleStyle
import com.kcalio.app.ui.theme.HeroKcalNumeralStyle
import com.kcalio.app.ui.theme.KcalioMacroColors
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
    GOAL_CALCULATOR,
    DATE_HISTORY,
}

private val HeaderDateFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("EEE, MMM d", Locale.getDefault())

private val StringSetSaver = Saver<Set<String>, ArrayList<String>>(
    save = { ArrayList(it) },
    restore = { it.toSet() },
)

private val DiaryCardShape = RoundedCornerShape(20.dp)
private val DiaryHeaderExpandedShape = RoundedCornerShape(
    topStart = 20.dp,
    topEnd = 20.dp,
    bottomStart = 6.dp,
    bottomEnd = 6.dp,
)
private val DiaryRowMiddleShape = RoundedCornerShape(6.dp)
private val DiaryRowLastShape = RoundedCornerShape(
    topStart = 6.dp,
    topEnd = 6.dp,
    bottomStart = 20.dp,
    bottomEnd = 20.dp,
)

private class DiaryRowResources(
    val visualsBySlot: Map<MealSlot, MealSlotVisual>,
    val addPainter: Painter,
    val chevronRightPainter: Painter,
    val deletePainter: Painter,
    val macroColors: KcalioMacroColors,
    val tapToLogText: String,
    val removeEntryText: String,
)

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
        portionQuantity: Double?,
        portionUnit: String?,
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
    ) -> Unit = { _, _, _, _, _, _, _, _ -> },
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
    ) -> Unit = { _, _, _, _, _, _, _, _, _ -> },
    onLogCustomFood: (
        customFoodId: Long,
        mealSlot: MealSlot,
        grams: Double,
        notes: String,
        portionQuantity: Double?,
        portionUnit: String?,
    ) -> Unit,
    onToggleCustomFoodFavorite: (id: Long, isFavorite: Boolean) -> Unit,
    onSoftDeleteCustomFood: (id: Long) -> Unit,
    onHardDeleteCustomFood: (id: Long) -> Unit,
    onSoftDeleteFoodLog: (logId: Long) -> Unit,
    onUndoSoftDeleteFoodLog: (logId: Long) -> Unit,
    onConsumeSnackbarEvent: (eventId: Long) -> Unit,
    onCreateCustomFoodWithPortions: ((
        name: String,
        brand: String,
        kcalPer100g: Double,
        proteinPer100g: Double,
        carbsPer100g: Double,
        fatPer100g: Double,
        portions: List<FoodPortion>,
    ) -> Unit)? = null,
    onUpdateCustomFoodWithPortions: ((
        id: Long,
        name: String,
        brand: String,
        kcalPer100g: Double,
        proteinPer100g: Double,
        carbsPer100g: Double,
        fatPer100g: Double,
        portions: List<FoodPortion>,
    ) -> Unit)? = null,
    onOpenCatalog: (targetDateIso: String, mealSlot: MealSlot?) -> Unit = { _, _ -> },
    onOpenAiEstimator: (targetDateIso: String, mealSlot: MealSlot?) -> Unit = { _, _ -> },
    onOpenSettings: () -> Unit = {},
    onCopyYesterday: () -> Unit = {},
    onUpsertWeight: (weightKg: Double) -> Unit = {},
    onSoftDeleteWeight: () -> Unit = {},
    onSaveGoalPlan: (GoalCalculationInput) -> Unit = {},
    onSelectDate: (LocalDate) -> Unit = {},
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val undoLabel = stringResource(R.string.undo)

    var activeSheet by rememberSaveable { mutableStateOf(ActiveDiarySheet.NONE) }
    var sheetMealSlot by rememberSaveable { mutableStateOf(MealSlot.BREAKFAST) }
    var selectedCustomFoodId by rememberSaveable { mutableStateOf<Long?>(null) }
    var editingCustomFoodId by rememberSaveable { mutableStateOf<Long?>(null) }
    var fabMenuExpanded by rememberSaveable { mutableStateOf(false) }
    var selectedMealFilter by rememberSaveable { mutableStateOf<MealSlot?>(null) }
    var collapsedSlotNames by rememberSaveable(stateSaver = StringSetSaver) {
        mutableStateOf(emptySet())
    }
    var expandedEntryId by rememberSaveable { mutableStateOf<Long?>(null) }

    val todayDate = remember(uiState.todayIso) {
        runCatching { LocalDate.parse(uiState.todayIso) }.getOrElse { LocalDate.now() }
    }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    val visibleMealSections = remember(uiState.mealSlotSections, selectedMealFilter) {
        val filter = selectedMealFilter
        if (filter == null) {
            uiState.mealSlotSections
        } else {
            uiState.mealSlotSections.filter { it.mealSlot == filter }
        }
    }
    val populatedSlotNames = remember(uiState.mealSlotSections) {
        uiState.mealSlotSections.filter { it.entries.isNotEmpty() }.map { it.mealSlot.name }.toSet()
    }
    val allPopulatedCollapsed = populatedSlotNames.isNotEmpty() &&
        populatedSlotNames.all { it in collapsedSlotNames }

    val currentOnUndoSoftDelete by rememberUpdatedState(onUndoSoftDeleteFoodLog)
    val currentOnConsumeSnackbar by rememberUpdatedState(onConsumeSnackbarEvent)
    val activeSnackbar = uiState.snackbarEvent
    if (activeSnackbar != null) {
        LaunchedEffect(activeSnackbar.id) {
            val result = snackbarHostState.showSnackbar(
                message = activeSnackbar.message,
                actionLabel = if (activeSnackbar.undoLogId != null) undoLabel else null,
                duration = SnackbarDuration.Short,
            )
            if (result == SnackbarResult.ActionPerformed && activeSnackbar.undoLogId != null) {
                currentOnUndoSoftDelete(activeSnackbar.undoLogId)
            }
            currentOnConsumeSnackbar(activeSnackbar.id)
        }
    }

    val breakpoints = rememberWindowBreakpoints()
    val isExpandedTwoPane = breakpoints.isExpandedTwoPane
    val isLargeWindow = breakpoints.isLargeWindow
    val isWideSinglePane = breakpoints.isWideSinglePane
    val horizontalMargin = breakpoints.horizontalMargin

    val rowResources = rememberDiaryRowResources()

    val entryCountLabel = when (uiState.summary.entryCount) {
        0 -> "No meals logged yet"
        1 -> "1 item logged"
        else -> "${uiState.summary.entryCount} items logged"
    }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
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
                        isAiEnabled = uiState.isAiEnabled,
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
                        DiaryWeekStrip(
                            selectedDate = uiState.selectedDate,
                            todayDate = todayDate,
                            loggedDaySummaries = uiState.loggedDaySummaries,
                            onSelectDate = onSelectDate,
                            onOpenHistory = { activeSheet = ActiveDiarySheet.DATE_HISTORY },
                        )

                        DailyHeroSummary(
                            summary = uiState.summary,
                            activeGoal = uiState.activeGoal,
                            onEditGoal = { activeSheet = ActiveDiarySheet.GOAL_CALCULATOR },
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
                            if (uiState.isAiEnabled) {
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
                            } else {
                                CopyYesterdayButton(
                                    isCopying = uiState.isCopyingYesterday,
                                    onClick = onCopyYesterday,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }

                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        contentPadding = PaddingValues(top = 12.dp, bottom = 32.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (uiState.summary.entryCount > 0) {
                            item(
                                key = "meal_filter_strip",
                                contentType = "meal_filter_strip",
                            ) {
                                MealFilterStrip(
                                    sections = uiState.mealSlotSections,
                                    totalEntryCount = uiState.summary.entryCount,
                                    selectedFilter = selectedMealFilter,
                                    onSelectFilter = { next ->
                                        selectedMealFilter = next
                                        if (next != null) {
                                            collapsedSlotNames = collapsedSlotNames - next.name
                                        }
                                    },
                                    showCollapseToggle = selectedMealFilter == null &&
                                        populatedSlotNames.size >= 2,
                                    allCollapsed = allPopulatedCollapsed,
                                    onToggleCollapseAll = {
                                        collapsedSlotNames = if (allPopulatedCollapsed) {
                                            emptySet()
                                        } else {
                                            populatedSlotNames
                                        }
                                    },
                                    modifier = Modifier.widthIn(max = 560.dp),
                                )
                            }
                        }

                        items(
                            items = visibleMealSections,
                            key = { it.mealSlot.name },
                            contentType = { "meal_slot_group" },
                        ) { section ->
                            MealSlotGroup(
                                section = section,
                                isExpandedProvider = {
                                    selectedMealFilter != null ||
                                        section.mealSlot.name !in collapsedSlotNames
                                },
                                isEntryExpandedProvider = { entryId -> expandedEntryId == entryId },
                                resources = rowResources,
                                onToggleExpanded = {
                                    val name = section.mealSlot.name
                                    collapsedSlotNames = if (name in collapsedSlotNames) {
                                        collapsedSlotNames - name
                                    } else {
                                        collapsedSlotNames + name
                                    }
                                },
                                onToggleEntryExpanded = { entryId ->
                                    expandedEntryId = if (expandedEntryId == entryId) null else entryId
                                },
                                onQuickAddClick = {
                                    sheetMealSlot = section.mealSlot
                                    activeSheet = ActiveDiarySheet.QUICK_ADD
                                },
                                onAddFoodClick = {
                                    onOpenCatalog(uiState.selectedDateIso, section.mealSlot)
                                },
                                onDeleteEntry = { id ->
                                    if (expandedEntryId == id) expandedEntryId = null
                                    onSoftDeleteFoodLog(id)
                                },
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
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = horizontalMargin)
                }
                val filterStripModifier = if (isWideSinglePane) {
                    Modifier.widthIn(max = 420.dp)
                } else {
                    Modifier.fillMaxWidth()
                }
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .consumeWindowInsets(innerPadding),
                    contentPadding = PaddingValues(
                        start = if (isWideSinglePane) horizontalMargin else 0.dp,
                        end = if (isWideSinglePane) horizontalMargin else 0.dp,
                        top = innerPadding.calculateTopPadding() + 6.dp,
                        bottom = innerPadding.calculateBottomPadding() + 104.dp,
                    ),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item(
                        key = "date_switcher",
                        contentType = "date_switcher",
                    ) {
                        DiaryWeekStrip(
                            selectedDate = uiState.selectedDate,
                            todayDate = todayDate,
                            loggedDaySummaries = uiState.loggedDaySummaries,
                            onSelectDate = onSelectDate,
                            onOpenHistory = { activeSheet = ActiveDiarySheet.DATE_HISTORY },
                            modifier = singlePaneModifier,
                        )
                    }

                    item(
                        key = "daily_summary",
                        contentType = "daily_summary",
                    ) {
                        DailyHeroSummary(
                            summary = uiState.summary,
                            activeGoal = uiState.activeGoal,
                            onEditGoal = { activeSheet = ActiveDiarySheet.GOAL_CALCULATOR },
                            modifier = singlePaneModifier,
                        )
                    }

                    item(
                        key = "weight_and_copy_strip",
                        contentType = "weight_and_copy_strip",
                    ) {
                        CompactUtilityRow(
                            selectedDateWeight = uiState.selectedDateWeight,
                            latestWeightAsOfDate = uiState.latestWeightAsOfDate,
                            sevenDayWeightAverage = uiState.sevenDayWeightAverage,
                            isCopyingYesterday = uiState.isCopyingYesterday,
                            onWeightClick = { activeSheet = ActiveDiarySheet.WEIGHT_LOG },
                            onCopyYesterday = onCopyYesterday,
                            modifier = singlePaneModifier,
                        )
                    }

                    if (uiState.summary.entryCount > 0) {
                        item(
                            key = "meal_filter_strip",
                            contentType = "meal_filter_strip",
                        ) {
                            MealFilterStrip(
                                sections = uiState.mealSlotSections,
                                totalEntryCount = uiState.summary.entryCount,
                                selectedFilter = selectedMealFilter,
                                onSelectFilter = { next ->
                                    selectedMealFilter = next
                                    if (next != null) {
                                        collapsedSlotNames = collapsedSlotNames - next.name
                                    }
                                },
                                showCollapseToggle = selectedMealFilter == null &&
                                    populatedSlotNames.size >= 2,
                                allCollapsed = allPopulatedCollapsed,
                                onToggleCollapseAll = {
                                    collapsedSlotNames = if (allPopulatedCollapsed) {
                                        emptySet()
                                    } else {
                                        populatedSlotNames
                                    }
                                },
                                chipContentPadding = PaddingValues(
                                    horizontal = if (isWideSinglePane) 0.dp else horizontalMargin,
                                ),
                                headerHorizontalPadding = if (isWideSinglePane) {
                                    4.dp
                                } else {
                                    horizontalMargin + 4.dp
                                },
                                modifier = filterStripModifier,
                            )
                        }
                    }

                    items(
                        items = visibleMealSections,
                        key = { it.mealSlot.name },
                        contentType = { "meal_slot_group" },
                    ) { section ->
                        MealSlotGroup(
                            section = section,
                            isExpandedProvider = {
                                selectedMealFilter != null ||
                                    section.mealSlot.name !in collapsedSlotNames
                            },
                            isEntryExpandedProvider = { entryId -> expandedEntryId == entryId },
                            resources = rowResources,
                            onToggleExpanded = {
                                val name = section.mealSlot.name
                                collapsedSlotNames = if (name in collapsedSlotNames) {
                                    collapsedSlotNames - name
                                } else {
                                    collapsedSlotNames + name
                                }
                            },
                            onToggleEntryExpanded = { entryId ->
                                expandedEntryId = if (expandedEntryId == entryId) null else entryId
                            },
                            onQuickAddClick = {
                                sheetMealSlot = section.mealSlot
                                activeSheet = ActiveDiarySheet.QUICK_ADD
                            },
                            onAddFoodClick = {
                                onOpenCatalog(uiState.selectedDateIso, section.mealSlot)
                            },
                            onDeleteEntry = { id ->
                                if (expandedEntryId == id) expandedEntryId = null
                                onSoftDeleteFoodLog(id)
                            },
                            modifier = singlePaneModifier.animateItem(),
                        )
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
                onSubmit = { slot, name, kcal, protein, carbs, fat, grams, notes, portionQty, portionUnit ->
                    onLogQuickAdd(slot, name, kcal, protein, carbs, fat, grams, notes, portionQty, portionUnit)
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
                onLogFood = { foodId, slot, grams, notes, portionQty, portionUnit ->
                    onLogCustomFood(foodId, slot, grams, notes, portionQty, portionUnit)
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
                onSave = { editingId, name, brand, kcal, protein, carbs, fat, portions ->
                    val defaultPortion = portions.minByOrNull { it.sortOrder }
                    val defaultLabel = defaultPortion?.let {
                        PortionFormatter.formatQuantityWithUnit(it.defaultQuantity, it.unitLabel)
                    } ?: "100g"
                    val defaultGrams = defaultPortion?.defaultTotalGrams ?: 100.0
                    if (editingId == null) {
                        if (onCreateCustomFoodWithPortions != null) {
                            onCreateCustomFoodWithPortions(
                                name,
                                brand,
                                kcal,
                                protein,
                                carbs,
                                fat,
                                portions,
                            )
                        } else {
                            onCreateCustomFood(
                                name,
                                brand,
                                kcal,
                                protein,
                                carbs,
                                fat,
                                defaultLabel,
                                defaultGrams,
                            )
                        }
                    } else {
                        if (onUpdateCustomFoodWithPortions != null) {
                            onUpdateCustomFoodWithPortions(
                                editingId,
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
                                defaultLabel,
                                defaultGrams,
                            )
                        }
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

        ActiveDiarySheet.GOAL_CALCULATOR -> {
            GoalCalculatorSheet(
                activeGoal = uiState.todayActiveGoal ?: uiState.activeGoal,
                profilePreferences = uiState.profilePreferences,
                latestWeightKg = uiState.latestWeightAsOfTodayKg
                    ?: uiState.latestWeightAsOfDate?.weightKg,
                todayDate = todayDate,
                onDismiss = { activeSheet = ActiveDiarySheet.NONE },
                onSave = { input ->
                    onSaveGoalPlan(input)
                    activeSheet = ActiveDiarySheet.NONE
                },
            )
        }

        ActiveDiarySheet.DATE_HISTORY -> {
            DiaryDateHistorySheet(
                selectedDate = uiState.selectedDate,
                todayDate = todayDate,
                loggedDaySummaries = uiState.loggedDaySummaries,
                onSelectDate = onSelectDate,
                onDismiss = { activeSheet = ActiveDiarySheet.NONE },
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
    isAiEnabled: Boolean,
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
        if (isAiEnabled) {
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
        }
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
private fun CompactUtilityRow(
    selectedDateWeight: WeightLogEntry?,
    latestWeightAsOfDate: WeightLogEntry?,
    sevenDayWeightAverage: WeightRollingAverage?,
    isCopyingYesterday: Boolean,
    onWeightClick: () -> Unit,
    onCopyYesterday: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Surface(
            onClick = onWeightClick,
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier
                .weight(1.35f)
                .fillMaxHeight(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier
                        .size(34.dp)
                        .semantics { hideFromAccessibility() },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            painter = painterResource(R.drawable.ic_monitor_weight),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(1.dp),
                ) {
                    val primaryWeight = when {
                        selectedDateWeight != null ->
                            "${formatWeightNumber(selectedDateWeight.weightKg)} kg"
                        latestWeightAsOfDate != null ->
                            "${formatWeightNumber(latestWeightAsOfDate.weightKg)} kg"
                        else -> stringResource(R.string.weight_log_action)
                    }
                    Text(
                        text = primaryWeight,
                        style = if (selectedDateWeight != null || latestWeightAsOfDate != null) {
                            DataNumeralMediumStyle
                        } else {
                            MaterialTheme.typography.titleSmallEmphasized
                        },
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                    )
                    val avgKg = sevenDayWeightAverage?.averageKg
                    val secondaryText = when {
                        avgKg != null -> "7d avg ${formatWeightNumber(avgKg)} kg"
                        selectedDateWeight == null && latestWeightAsOfDate != null -> "Latest · Tap to log"
                        else -> stringResource(R.string.weight_strip_title)
                    }
                    Text(
                        text = secondaryText,
                        style = DataNumeralSmallStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
        }

        Surface(
            onClick = onCopyYesterday,
            enabled = !isCopyingYesterday,
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .semantics {
                    role = Role.Button
                    contentDescription = "Copy yesterday's meals"
                },
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_content_copy),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(1.dp),
                ) {
                    Text(
                        text = stringResource(R.string.copy_yesterday_short),
                        style = MaterialTheme.typography.titleSmallEmphasized,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                    )
                    Text(
                        text = "Copy meals",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun MealFilterStrip(
    sections: List<MealSlotSection>,
    totalEntryCount: Int,
    selectedFilter: MealSlot?,
    onSelectFilter: (MealSlot?) -> Unit,
    showCollapseToggle: Boolean,
    allCollapsed: Boolean,
    onToggleCollapseAll: () -> Unit,
    modifier: Modifier = Modifier,
    chipContentPadding: PaddingValues = PaddingValues(0.dp),
    headerHorizontalPadding: Dp = 4.dp,
) {
    // Non-lazy horizontal Row for bounded 5-chip strip (All + 4 MealSlots):
    // eliminates nested LazyRow virtualization & compose:lazy:prefetch:nested inside Diary LazyColumn.
    val chipScrollState = rememberScrollState()
    val chipShapes = FilterChipDefaults.shapes()
    val chipColors = FilterChipDefaults.tonalFilterChipColors()
    val allLabel = stringResource(R.string.diary_filter_all)

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalFadingEdge(scrollState = chipScrollState)
                .horizontalScroll(chipScrollState)
                .padding(chipContentPadding),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilterChip(
                selected = selectedFilter == null,
                onClick = { onSelectFilter(null) },
                shapes = chipShapes,
                colors = chipColors,
                label = {
                    Text(
                        text = "$allLabel ($totalEntryCount)",
                        maxLines = 1,
                        softWrap = false,
                    )
                },
                modifier = Modifier.semantics { role = Role.RadioButton },
            )
            sections.forEach { section ->
                val count = section.entries.size
                FilterChip(
                    selected = selectedFilter == section.mealSlot,
                    onClick = {
                        onSelectFilter(
                            if (selectedFilter == section.mealSlot) null else section.mealSlot,
                        )
                    },
                    shapes = chipShapes,
                    colors = chipColors,
                    label = {
                        Text(
                            text = if (count > 0) {
                                "${section.mealSlot.displayName} ($count)"
                            } else {
                                section.mealSlot.displayName
                            },
                            maxLines = 1,
                            softWrap = false,
                        )
                    },
                    modifier = Modifier.semantics { role = Role.RadioButton },
                )
            }
        }

        if (showCollapseToggle) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = headerHorizontalPadding),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Meals",
                    style = MaterialTheme.typography.titleSmallEmphasized,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.semantics { heading() },
                )
                TextButton(
                    onClick = onToggleCollapseAll,
                    shapes = ButtonDefaults.shapes(),
                ) {
                    Text(
                        text = stringResource(
                            if (allCollapsed) R.string.diary_expand_all else R.string.diary_collapse_all,
                        ),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
        }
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
                shape = CircleShape,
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

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun HeroKcalNumber(
    targetKcal: Int,
    modifier: Modifier = Modifier,
) {
    val animatedKcal by animateIntAsState(
        targetValue = targetKcal,
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "hero_kcal",
    )
    Text(
        text = animatedKcal.coerceAtLeast(0).toString(),
        style = HeroKcalNumeralStyle,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun HeroEnergyEmblem(
    morph: Morph,
    progressProvider: () -> Float,
    containerColor: Color,
    contentColor: Color,
    isGoalReached: Boolean,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(64.dp)
            .drawWithCache {
                val path = Path()
                val matrix = Matrix()
                onDrawBehind {
                    path.rewind()
                    morph.toPath(
                        progress = progressProvider().coerceIn(0f, 1f),
                        path = path,
                    )
                    matrix.reset()
                    matrix.scale(size.width, size.height)
                    path.transform(matrix)
                    drawPath(path = path, color = containerColor)
                }
            }
            .semantics { hideFromAccessibility() },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(
                if (isGoalReached) R.drawable.ic_check else R.drawable.ic_local_fire_department,
            ),
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(28.dp),
        )
    }
}

@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
)
@Composable
private fun DailyHeroSummary(
    summary: DailyNutritionSummary,
    activeGoal: ActiveGoal?,
    onEditGoal: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val macroColors = KcalioTheme.macroColors
    val totalKcalInt = summary.totalKcal.roundToInt().coerceAtLeast(0)

    val goalTarget = activeGoal?.kcalTarget ?: 0
    val rawProgress = if (goalTarget > 0) {
        (summary.totalKcal / goalTarget.toDouble()).toFloat().coerceIn(0f, 1f)
    } else if (summary.totalKcal > 0.0) {
        0.35f
    } else {
        0f
    }
    // Keep State reference without reading .value in DailyHeroSummary composition;
    // both HeroEnergyEmblem (drawWithCache) and LinearWavyProgressIndicator read it in Draw phase.
    val animatedProgressState = animateFloatAsState(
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
            modifier = Modifier.padding(
                start = 18.dp,
                end = 18.dp,
                top = if (activeGoal != null) 8.dp else 18.dp,
                bottom = 18.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (activeGoal != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.energy_logged),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(
                        onClick = onEditGoal,
                        shapes = ButtonDefaults.shapes(),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_edit),
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.goal_edit_cta),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    if (activeGoal == null) {
                        Text(
                            text = stringResource(R.string.energy_logged),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        HeroKcalNumber(
                            targetKcal = totalKcalInt,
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

                // Morphing organic energy emblem (Draw-phase deferred, reuses cached Path & Matrix)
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
                HeroEnergyEmblem(
                    morph = emblemMorph,
                    progressProvider = { animatedProgressState.value },
                    containerColor = emblemContainer,
                    contentColor = emblemContent,
                    isGoalReached = isGoalReached,
                )
            }

            if (activeGoal != null && activeGoal.kcalTarget > 0) {
                val pct = (rawProgress * 100).roundToInt()
                LinearWavyProgressIndicator(
                    progress = { animatedProgressState.value },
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
            } else {
                val buttonHeight = ButtonDefaults.MinHeight
                FilledTonalButton(
                    onClick = onEditGoal,
                    shapes = ButtonDefaults.shapesFor(buttonHeight),
                    contentPadding = ButtonDefaults.contentPaddingFor(buttonHeight),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_flag),
                        contentDescription = null,
                        modifier = Modifier.size(ButtonDefaults.iconSizeFor(buttonHeight)),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.goal_set_cta),
                        style = ButtonDefaults.textStyleFor(buttonHeight),
                    )
                }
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
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .background(role.color, CircleShape)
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
private fun rememberDiaryRowResources(): DiaryRowResources {
    val colorScheme = MaterialTheme.colorScheme
    val macroColors = KcalioTheme.macroColors
    val breakfastVisual = MealSlotVisual(
        iconPainter = painterResource(R.drawable.ic_bakery_dining),
        shape = MaterialShapes.Sunny.toShape(),
        containerColor = colorScheme.tertiaryContainer,
        contentColor = colorScheme.onTertiaryContainer,
    )
    val lunchVisual = MealSlotVisual(
        iconPainter = painterResource(R.drawable.ic_lunch_dining),
        shape = MaterialShapes.Clover4Leaf.toShape(),
        containerColor = colorScheme.primaryContainer,
        contentColor = colorScheme.onPrimaryContainer,
    )
    val dinnerVisual = MealSlotVisual(
        iconPainter = painterResource(R.drawable.ic_dinner_dining),
        shape = MaterialShapes.Arch.toShape(),
        containerColor = colorScheme.secondaryContainer,
        contentColor = colorScheme.onSecondaryContainer,
    )
    val snacksVisual = MealSlotVisual(
        iconPainter = painterResource(R.drawable.ic_nutrition),
        shape = MaterialShapes.Cookie7Sided.toShape(),
        containerColor = colorScheme.surfaceContainerHighest,
        contentColor = colorScheme.onSurface,
    )
    val addPainter = painterResource(R.drawable.ic_add)
    val chevronRightPainter = painterResource(R.drawable.ic_chevron_right)
    val deletePainter = painterResource(R.drawable.ic_delete)
    val tapToLogText = stringResource(R.string.diary_tap_to_log)
    val removeEntryText = stringResource(R.string.diary_remove_entry)

    return remember(
        breakfastVisual,
        lunchVisual,
        dinnerVisual,
        snacksVisual,
        addPainter,
        chevronRightPainter,
        deletePainter,
        macroColors,
        tapToLogText,
        removeEntryText,
    ) {
        DiaryRowResources(
            visualsBySlot = mapOf(
                MealSlot.BREAKFAST to breakfastVisual,
                MealSlot.LUNCH to lunchVisual,
                MealSlot.DINNER to dinnerVisual,
                MealSlot.SNACKS to snacksVisual,
            ),
            addPainter = addPainter,
            chevronRightPainter = chevronRightPainter,
            deletePainter = deletePainter,
            macroColors = macroColors,
            tapToLogText = tapToLogText,
            removeEntryText = removeEntryText,
        )
    }
}

private data class MealSlotVisual(
    val iconPainter: Painter,
    val shape: Shape,
    val containerColor: Color,
    val contentColor: Color,
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun MealSlotGroup(
    section: MealSlotSection,
    isExpandedProvider: () -> Boolean,
    isEntryExpandedProvider: (Long) -> Boolean,
    resources: DiaryRowResources,
    onToggleExpanded: () -> Unit,
    onToggleEntryExpanded: (Long) -> Unit,
    onQuickAddClick: () -> Unit,
    onAddFoodClick: () -> Unit,
    onDeleteEntry: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val visual = resources.visualsBySlot.getValue(section.mealSlot)
    val slotKcal = section.totalKcal.roundToInt()

    if (section.entries.isEmpty()) {
        // Quiet single-row card for empty meals (half the vertical footprint)
        Surface(
            onClick = onAddFoodClick,
            shape = DiaryCardShape,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .background(visual.containerColor, visual.shape)
                        .semantics { hideFromAccessibility() },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = visual.iconPainter,
                        contentDescription = null,
                        tint = visual.contentColor,
                        modifier = Modifier.size(18.dp),
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(1.dp),
                ) {
                    Text(
                        text = section.mealSlot.displayName,
                        style = MaterialTheme.typography.titleSmallEmphasized,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.semantics { heading() },
                    )
                    Text(
                        text = resources.tapToLogText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                TooltipBox(
                    positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
                        TooltipAnchorPosition.Above,
                    ),
                    tooltip = {
                        PlainTooltip(caretShape = TooltipDefaults.caretShape()) {
                            Text("Quick add to ${section.mealSlot.displayName.lowercase()}")
                        }
                    },
                    state = rememberTooltipState(),
                ) {
                    IconButton(
                        onClick = onQuickAddClick,
                        shapes = IconButtonDefaults.shapes(),
                    ) {
                        Icon(
                            painter = resources.addPainter,
                            contentDescription = "Add to ${section.mealSlot.displayName}",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }
        return
    }

    val isExpanded = isExpandedProvider()
    val chevronRotationState = animateFloatAsState(
        targetValue = if (isExpanded) 90f else 0f,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "meal_chevron_${section.mealSlot.name}",
    )
    val headerShape = if (isExpanded) DiaryHeaderExpandedShape else DiaryCardShape
    val itemCountLabel = if (section.entries.size == 1) {
        "1 item"
    } else {
        "${section.entries.size} items"
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
    ) {
        // Collapsible connected meal header (2-tier layout so narrow 360dp screens never clip)
        Surface(
            onClick = onToggleExpanded,
            shape = headerShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier
                .fillMaxWidth()
                .semantics {
                    stateDescription = if (isExpanded) "Expanded" else "Collapsed"
                },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .background(visual.containerColor, visual.shape)
                            .semantics { hideFromAccessibility() },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = visual.iconPainter,
                            contentDescription = null,
                            tint = visual.contentColor,
                            modifier = Modifier.size(18.dp),
                        )
                    }

                    Text(
                        text = section.mealSlot.displayName,
                        style = MaterialTheme.typography.titleMediumEmphasized,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        modifier = Modifier
                            .weight(1f)
                            .semantics { heading() },
                    )

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = "$slotKcal kcal",
                            style = DataNumeralTitleStyle,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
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
                            IconButton(
                                onClick = onQuickAddClick,
                                shapes = IconButtonDefaults.shapes(),
                            ) {
                                Icon(
                                    painter = resources.addPainter,
                                    contentDescription = "Add to ${section.mealSlot.displayName}",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }

                        Icon(
                            painter = resources.chevronRightPainter,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .padding(end = 6.dp)
                                .size(18.dp)
                                .graphicsLayer { rotationZ = chevronRotationState.value },
                        )
                    }
                }

                // Full-width compact macro + count subrow (aligned under title, never truncates)
                Text(
                    text = "$itemCountLabel · ${
                        formatWholeMacros(
                            proteinG = section.totalProteinG,
                            carbsG = section.totalCarbsG,
                            fatG = section.totalFatG,
                        )
                    }",
                    style = DataNumeralSmallStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 42.dp, end = 12.dp),
                )
            }
        }

        AnimatedVisibility(
            visible = isExpanded,
            enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) +
                expandVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
            exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
                shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                section.entries.forEachIndexed { index, entry ->
                    FoodLogSegmentedRow(
                        entry = entry,
                        isLastInGroup = index == section.entries.lastIndex,
                        isExpandedProvider = { isEntryExpandedProvider(entry.id) },
                        resources = resources,
                        onToggleExpanded = { onToggleEntryExpanded(entry.id) },
                        onDelete = { onDeleteEntry(entry.id) },
                    )
                }
            }
        }
    }
}

@OptIn(
    ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalLayoutApi::class,
)
@Composable
private fun FoodLogSegmentedRow(
    entry: FoodLogEntry,
    isLastInGroup: Boolean,
    isExpandedProvider: () -> Boolean,
    resources: DiaryRowResources,
    onToggleExpanded: () -> Unit,
    onDelete: () -> Unit,
) {
    val isExpanded = isExpandedProvider()
    val macroColors = resources.macroColors
    val shape = if (isLastInGroup) DiaryRowLastShape else DiaryRowMiddleShape
    val containerColor = if (isExpanded) {
        MaterialTheme.colorScheme.surfaceContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }

    Surface(
        onClick = onToggleExpanded,
        shape = shape,
        color = containerColor,
        modifier = Modifier
            .fillMaxWidth()
            .semantics {
                stateDescription = if (isExpanded) "Details shown" else "Details hidden"
            },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 11.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Sleek resting line: food name (+ subtle portion) on left, tabular kcal on right
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(1.dp),
                ) {
                    Text(
                        text = entry.foodName,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    val portionLabel = PortionFormatter.formatDiaryPortion(
                        grams = entry.grams,
                        portionQuantity = entry.portionQuantity,
                        portionUnit = entry.portionUnit,
                    )
                    if (portionLabel != null) {
                        Text(
                            text = portionLabel,
                            style = DataNumeralSmallStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Text(
                    text = "${entry.kcal.roundToInt()} kcal",
                    style = DataNumeralMediumStyle,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }

            // Tap-to-expand inline macro breakdown, provenance, notes, and Remove action
            AnimatedVisibility(
                visible = isExpanded,
                enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) +
                    expandVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
                    shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        InlineMacroDot(
                            label = "P",
                            grams = entry.proteinG,
                            color = macroColors.protein.color,
                        )
                        InlineMacroDot(
                            label = "C",
                            grams = entry.carbsG,
                            color = macroColors.carbs.color,
                        )
                        InlineMacroDot(
                            label = "F",
                            grams = entry.fatG,
                            color = macroColors.fat.color,
                        )
                    }

                    if (entry.notes.isNotBlank()) {
                        Text(
                            text = entry.notes,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        val sourceLabel = when (entry.aiSource) {
                            AiSource.CLOUD_BYOK -> "Cloud BYOK"
                            AiSource.ON_DEVICE_NANO -> "On-device Nano"
                            AiSource.CATALOG -> "Catalog"
                            AiSource.MANUAL -> null
                        }
                        if (sourceLabel != null) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            ) {
                                Text(
                                    text = sourceLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                )
                            }
                        } else {
                            Spacer(modifier = Modifier.width(1.dp))
                        }

                        TextButton(
                            onClick = onDelete,
                            shapes = ButtonDefaults.shapes(),
                        ) {
                            Icon(
                                painter = resources.deletePainter,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = resources.removeEntryText,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InlineMacroDot(
    label: String,
    grams: Double,
    color: Color,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .background(color, CircleShape)
                .semantics { hideFromAccessibility() },
        )
        Text(
            text = "$label ${formatInputNumber(grams)}g",
            style = DataNumeralSmallStyle,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun formatWholeMacros(
    proteinG: Double,
    carbsG: Double,
    fatG: Double,
): String {
    val nbsp = '\u00A0'
    return "P${nbsp}${proteinG.roundToInt()}g · " +
        "C${nbsp}${carbsG.roundToInt()}g · " +
        "F${nbsp}${fatG.roundToInt()}g"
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
            portionQuantity = 1.0,
            portionUnit = "bowl",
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
            portionQuantity = 1.0,
            portionUnit = "cup",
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

@Preview(name = "Phone Heavy 360dp Light", widthDp = 360, heightDp = 1280, showBackground = true)
@Composable
private fun DiaryScreenHeavyLightPreview() {
    KcalioTheme(darkTheme = false, dynamicColor = false) {
        DiaryScreenPreviewHarness(uiState = sampleHeavyDiaryUiState())
    }
}

@Preview(name = "Phone Heavy Dark", widthDp = 412, heightDp = 1200, showBackground = true)
@Composable
private fun DiaryScreenHeavyDarkPreview() {
    KcalioTheme(darkTheme = true, dynamicColor = false) {
        DiaryScreenPreviewHarness(uiState = sampleHeavyDiaryUiState())
    }
}

@Preview(name = "Tablet Expanded Light", widthDp = 1024, heightDp = 760, showBackground = true)
@Composable
private fun DiaryScreenTabletLightPreview() {
    KcalioTheme(darkTheme = false, dynamicColor = false) {
        DiaryScreenPreviewHarness(uiState = sampleHeavyDiaryUiState())
    }
}

private fun sampleHeavyDiaryUiState(): DiaryUiState {
    val today = LocalDate.of(2026, 12, 28)
    val dateIso = today.toString()
    val breakfast = listOf(
        FoodLogEntry(1L, dateIso, MealSlot.BREAKFAST, foodName = "Greek yogurt & toasted oats", grams = 240.0, kcal = 340.0, proteinG = 24.0, carbsG = 42.0, fatG = 8.0, aiSource = AiSource.CATALOG),
        FoodLogEntry(2L, dateIso, MealSlot.BREAKFAST, foodName = "Fresh blueberries", grams = 80.0, kcal = 46.0, proteinG = 0.6, carbsG = 11.5, fatG = 0.3, aiSource = AiSource.CATALOG),
        FoodLogEntry(3L, dateIso, MealSlot.BREAKFAST, foodName = "Flat white", grams = 0.0, kcal = 115.0, proteinG = 6.0, carbsG = 10.0, fatG = 5.5, aiSource = AiSource.MANUAL),
        FoodLogEntry(4L, dateIso, MealSlot.BREAKFAST, foodName = "Boiled egg", grams = 50.0, kcal = 78.0, proteinG = 6.3, carbsG = 0.6, fatG = 5.3, aiSource = AiSource.CATALOG),
    )
    val lunch = listOf(
        FoodLogEntry(5L, dateIso, MealSlot.LUNCH, foodName = "Herb roasted chicken breast", grams = 180.0, kcal = 297.0, proteinG = 55.8, carbsG = 0.0, fatG = 6.5, aiSource = AiSource.CLOUD_BYOK),
        FoodLogEntry(6L, dateIso, MealSlot.LUNCH, foodName = "Steamed jasmine rice", grams = 160.0, kcal = 208.0, proteinG = 4.3, carbsG = 45.0, fatG = 0.4, aiSource = AiSource.CATALOG),
        FoodLogEntry(7L, dateIso, MealSlot.LUNCH, foodName = "Roasted broccoli & olive oil", grams = 140.0, kcal = 92.0, proteinG = 3.8, carbsG = 9.2, fatG = 4.8, aiSource = AiSource.CLOUD_BYOK),
        FoodLogEntry(8L, dateIso, MealSlot.LUNCH, foodName = "Sparkling yuzu water", grams = 0.0, kcal = 15.0, proteinG = 0.0, carbsG = 3.5, fatG = 0.0, aiSource = AiSource.MANUAL),
    )
    val dinner = listOf(
        FoodLogEntry(9L, dateIso, MealSlot.DINNER, foodName = "Miso glazed salmon fillet", grams = 170.0, kcal = 354.0, proteinG = 34.0, carbsG = 8.0, fatG = 20.4, aiSource = AiSource.ON_DEVICE_NANO),
        FoodLogEntry(10L, dateIso, MealSlot.DINNER, foodName = "Soba noodles", grams = 150.0, kcal = 149.0, proteinG = 7.6, carbsG = 32.0, fatG = 0.2, aiSource = AiSource.CATALOG),
        FoodLogEntry(11L, dateIso, MealSlot.DINNER, foodName = "Cucumber sesame salad", grams = 120.0, kcal = 64.0, proteinG = 1.8, carbsG = 7.0, fatG = 3.4, aiSource = AiSource.MANUAL),
        FoodLogEntry(12L, dateIso, MealSlot.DINNER, foodName = "Edamame pods", grams = 90.0, kcal = 109.0, proteinG = 10.7, carbsG = 8.0, fatG = 4.6, aiSource = AiSource.CATALOG),
    )
    val snacks = listOf(
        FoodLogEntry(13L, dateIso, MealSlot.SNACKS, foodName = "Honeycrisp apple", grams = 182.0, kcal = 95.0, proteinG = 0.5, carbsG = 25.0, fatG = 0.3, aiSource = AiSource.CATALOG),
        FoodLogEntry(14L, dateIso, MealSlot.SNACKS, foodName = "Roasted almonds", grams = 28.0, kcal = 164.0, proteinG = 6.0, carbsG = 6.1, fatG = 14.2, aiSource = AiSource.CATALOG),
    )
    val all = breakfast + lunch + dinner + snacks
    fun section(slot: MealSlot, entries: List<FoodLogEntry>) = MealSlotSection(
        mealSlot = slot,
        entries = entries,
        totalKcal = entries.sumOf { it.kcal },
        totalProteinG = entries.sumOf { it.proteinG },
        totalCarbsG = entries.sumOf { it.carbsG },
        totalFatG = entries.sumOf { it.fatG },
    )
    return sampleDiaryUiState(isToday = true).copy(
        summary = DailyNutritionSummary(
            dateIso = dateIso,
            totalKcal = all.sumOf { it.kcal },
            totalProteinG = all.sumOf { it.proteinG },
            totalCarbsG = all.sumOf { it.carbsG },
            totalFatG = all.sumOf { it.fatG },
            entryCount = all.size,
        ),
        mealSlotSections = listOf(
            section(MealSlot.BREAKFAST, breakfast),
            section(MealSlot.LUNCH, lunch),
            section(MealSlot.DINNER, dinner),
            section(MealSlot.SNACKS, snacks),
        ),
        loggedDaySummaries = linkedMapOf(
            dateIso to LoggedDaySummary(dateIso, all.sumOf { it.kcal }, all.size),
            today.minusDays(1).toString() to LoggedDaySummary(today.minusDays(1).toString(), 1940.0, 6),
            today.minusDays(2).toString() to LoggedDaySummary(today.minusDays(2).toString(), 2055.0, 8),
            today.minusDays(4).toString() to LoggedDaySummary(today.minusDays(4).toString(), 1820.0, 5),
        ),
    )
}

@Preview(name = "Phone Empty State Light", widthDp = 412, heightDp = 915, showBackground = true)
@Composable
private fun DiaryScreenEmptyLightPreview() {
    KcalioTheme(darkTheme = false, dynamicColor = false) {
        DiaryScreenPreviewHarness(uiState = sampleDiaryUiState(isToday = true, empty = true))
    }
}

@Preview(name = "Phone No Goal Light", widthDp = 412, heightDp = 915, showBackground = true)
@Composable
private fun DiaryScreenNoGoalLightPreview() {
    KcalioTheme(darkTheme = false, dynamicColor = false) {
        DiaryScreenPreviewHarness(
            uiState = sampleDiaryUiState(isToday = true, empty = true).copy(activeGoal = null),
        )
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
        onLogQuickAdd = { _, _, _, _, _, _, _, _, _, _ -> },
        onCreateCustomFood = { _, _, _, _, _, _, _, _ -> },
        onUpdateCustomFood = { _, _, _, _, _, _, _, _, _ -> },
        onLogCustomFood = { _, _, _, _, _, _ -> },
        onToggleCustomFoodFavorite = { _, _ -> },
        onSoftDeleteCustomFood = {},
        onHardDeleteCustomFood = {},
        onSoftDeleteFoodLog = {},
        onUndoSoftDeleteFoodLog = {},
        onConsumeSnackbarEvent = {},
    )
}
