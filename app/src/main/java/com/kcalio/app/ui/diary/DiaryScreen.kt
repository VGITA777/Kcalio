package com.kcalio.app.ui.diary

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonMenu
import androidx.compose.material3.FloatingActionButtonMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleFloatingActionButton
import androidx.compose.material3.ToggleFloatingActionButtonDefaults
import androidx.compose.material3.ToggleFloatingActionButtonDefaults.animateIcon
import androidx.compose.material3.Typography
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.toPath
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.computedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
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
import com.kcalio.app.domain.model.NutritionLabelDraftResult
import com.kcalio.app.domain.model.PortionFormatter
import com.kcalio.app.domain.model.StatisticsFocusSection
import com.kcalio.app.domain.model.WeightLogEntry
import com.kcalio.app.domain.model.WeightRollingAverage
import com.kcalio.app.ui.components.formatLocalizedInteger
import com.kcalio.app.ui.components.horizontalFadingEdge
import com.kcalio.app.ui.components.rememberWindowBreakpoints
import com.kcalio.app.ui.navigation.AppNavigationShell
import com.kcalio.app.ui.navigation.FloatingNavigationPillOverlayHeight
import com.kcalio.app.ui.navigation.LocalBottomNavigationBarHeight
import com.kcalio.app.ui.navigation.LocalContentWindowBreakpoints
import com.kcalio.app.ui.navigation.LocalHasBottomNavigationBar
import com.kcalio.app.ui.navigation.Route
import com.kcalio.app.ui.settings.GoalCalculatorSheet
import com.kcalio.app.ui.theme.DataNumeralMediumStyle
import com.kcalio.app.ui.theme.DataNumeralSmallStyle
import com.kcalio.app.ui.theme.DataNumeralTitleStyle
import com.kcalio.app.ui.theme.DiaryMastheadDateStyle
import com.kcalio.app.ui.theme.HeroDiaryKcalStyle
import com.kcalio.app.ui.components.formatLocalizedDate
import com.kcalio.app.ui.theme.KcalioMacroColors
import com.kcalio.app.ui.theme.KcalioTheme
import com.kcalio.app.ui.theme.MacroColorRole
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import java.time.LocalDate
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

private const val HeaderDatePattern = "EEE, MMM d"
private const val HeaderAccessibleDatePattern = "EEEE, MMMM d, yyyy"

private val StringSetSaver = Saver<Set<String>, ArrayList<String>>(
    save = { ArrayList(it) },
    restore = { it.toSet() },
)

private val HeroTopStageShape = RoundedCornerShape(
    topStart = 32.dp,
    topEnd = 32.dp,
    bottomStart = 12.dp,
    bottomEnd = 12.dp,
)
private val HeroMacroDockShape = RoundedCornerShape(
    topStart = 12.dp,
    topEnd = 12.dp,
    bottomStart = 28.dp,
    bottomEnd = 28.dp,
)
private val DiaryEmptyCardShape = RoundedCornerShape(20.dp)
private val DiaryCardShape = RoundedCornerShape(24.dp)
private val DiaryHeaderExpandedShape = RoundedCornerShape(
    topStart = 24.dp,
    topEnd = 24.dp,
    bottomStart = 6.dp,
    bottomEnd = 6.dp,
)
private val DiaryRowMiddleShape = RoundedCornerShape(6.dp)
private val DiaryRowLastShape = RoundedCornerShape(
    topStart = 6.dp,
    topEnd = 6.dp,
    bottomStart = 24.dp,
    bottomEnd = 24.dp,
)

private val DiaryFilterChipShape = RoundedCornerShape(8.dp)
private val DiaryDateButtonShape = RoundedCornerShape(12.dp)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private val HeroEmblemMorph: Morph = Morph(MaterialShapes.Sunny, MaterialShapes.Cookie9Sided)

internal class DiaryRowResources(
    internal val visualsBySlot: Map<MealSlot, MealSlotVisual>,
    val addPainter: Painter,
    val closePainter: Painter,
    val searchPainter: Painter,
    val barcodeScannerPainter: Painter,
    val settingsPainter: Painter,
    val arrowDownPainter: Painter,
    val autoAwesomePainter: Painter,
    val boltPainter: Painter,
    val menuBookPainter: Painter,
    val monitorWeightPainter: Painter,
    val contentCopyPainter: Painter,
    val editPainter: Painter,
    val flagPainter: Painter,
    val checkPainter: Painter,
    val firePainter: Painter,
    val chevronLeftPainter: Painter,
    val chevronRightPainter: Painter,
    val deletePainter: Painter,
    val macroColors: KcalioMacroColors,
    val removeEntryText: String,
    val gemShape: Shape,
    val cloverShape: Shape,
    val sunnyShape: Shape,
    val cookie4Shape: Shape,
    val surfaceColor: Color,
    val surfaceContainerLowestColor: Color,
    val surfaceContainerLowColor: Color,
    val surfaceContainerColor: Color,
    val surfaceContainerHighColor: Color,
    val surfaceContainerHighestColor: Color,
    val outlineVariantColor: Color,
    val onSurfaceColor: Color,
    val onSurfaceVariantColor: Color,
    val primaryColor: Color,
    val onPrimaryColor: Color,
    val primaryContainerColor: Color,
    val onPrimaryContainerColor: Color,
    val secondaryContainerColor: Color,
    val onSecondaryContainerColor: Color,
    val tertiaryColor: Color,
    val tertiaryContainerColor: Color,
    val onTertiaryContainerColor: Color,
    val errorColor: Color,
    val errorContainerColor: Color,
    val onErrorContainerColor: Color,
    val mastheadKickerStyle: TextStyle,
    val mastheadDateStyle: TextStyle,
    val mealsHeadingStyle: TextStyle,
    val filterChipSelectedStyle: TextStyle,
    val filterChipUnselectedStyle: TextStyle,
    val collapseAllStyle: TextStyle,
    val utilityPrimaryNumeralStyle: TextStyle,
    val utilityPrimaryTextStyle: TextStyle,
    val utilitySecondaryNumeralStyle: TextStyle,
    val utilitySecondaryLabelStyle: TextStyle,
    val heroEditLabelStyle: TextStyle,
    val heroKickerStyle: TextStyle,
    val heroUnitStyle: TextStyle,
    val heroStatusStyle: TextStyle,
    val macroLabelStyle: TextStyle,
    val macroValueStyle: TextStyle,
    val macroTargetStyle: TextStyle,
    val emptyTitleStyle: TextStyle,
    val emptyPromptStyle: TextStyle,
    val sectionTitleStyle: TextStyle,
    val sectionPillStyle: TextStyle,
    val sectionMetaStyle: TextStyle,
    val foodNameStyle: TextStyle,
    val portionStyle: TextStyle,
    val kcalStyle: TextStyle,
    val notesStyle: TextStyle,
    val sourceBadgeStyle: TextStyle,
    val removeEntryStyle: TextStyle,
    val macroDotStyle: TextStyle,
    val fastSpatialFloatSpec: FiniteAnimationSpec<Float>,
    val fastSpatialIntSizeSpec: FiniteAnimationSpec<IntSize>,
    val slowSpatialFloatSpec: FiniteAnimationSpec<Float>,
    val defaultSpatialFloatSpec: FiniteAnimationSpec<Float>,
    val defaultEffectsIntSpec: FiniteAnimationSpec<Int>,
    val fastEffectsColorSpec: FiniteAnimationSpec<Color>,
)

private class FabMenuMountLatch(var hasMounted: Boolean)

internal val LocalDiaryRowResources = staticCompositionLocalOf<DiaryRowResources?> { null }

@Composable
internal fun ProvideDiaryRowResources(
    content: @Composable () -> Unit,
) {
    val resources = rememberDiaryRowResources(
        colorScheme = MaterialTheme.colorScheme,
        typography = MaterialTheme.typography,
        macroColors = KcalioTheme.macroColors,
        motionScheme = MaterialTheme.motionScheme,
    )
    CompositionLocalProvider(
        LocalDiaryRowResources provides resources,
        content = content,
    )
}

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
    hasBottomNavigationBar: Boolean = false,
    reselectEvents: Flow<Route>? = null,
    onOpenStatistics: (StatisticsFocusSection) -> Unit = {},
    onOpenBarcodeScanner: (targetDateIso: String, mealSlot: MealSlot?) -> Unit = { _, _ -> },
    onOpenLabelScannerForCustomFood: () -> Unit = {},
    pendingCustomFoodOcrDraft: NutritionLabelDraftResult? = null,
    onConsumePendingCustomFoodOcrDraft: () -> Unit = {},
    externalSnackbarMessage: String? = null,
    onConsumeExternalSnackbarMessage: () -> Unit = {},
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val undoLabel = stringResource(R.string.undo)

    var activeSheet by rememberSaveable { mutableStateOf(ActiveDiarySheet.NONE) }
    var sheetMealSlot by rememberSaveable { mutableStateOf(MealSlot.BREAKFAST) }
    var selectedCustomFoodId by rememberSaveable { mutableStateOf<Long?>(null) }
    var editingCustomFoodId by rememberSaveable { mutableStateOf<Long?>(null) }
    var fabMenuExpanded by rememberSaveable { mutableStateOf(false) }
    var selectedMealFilter by rememberSaveable { mutableStateOf<MealSlot?>(null) }
    val collapsedSlotNamesState = rememberSaveable(stateSaver = StringSetSaver) {
        mutableStateOf(emptySet())
    }
    val expandedEntryIdState = rememberSaveable { mutableStateOf<Long?>(null) }

    val todayDate = remember(uiState.todayIso) {
        runCatching { LocalDate.parse(uiState.todayIso) }.getOrElse { LocalDate.now() }
    }
    val singlePaneListState = rememberLazyListState()
    val expandedLeadingScrollState = rememberScrollState()
    val expandedMealsListState = rememberLazyListState()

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
    val allPopulatedCollapsedState = remember(populatedSlotNames) {
        computedStateOf {
            populatedSlotNames.isNotEmpty() &&
                populatedSlotNames.all { it in collapsedSlotNamesState.value }
        }
    }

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

    val breakpoints = LocalContentWindowBreakpoints.current ?: rememberWindowBreakpoints()
    val isExpandedTwoPane = breakpoints.isExpandedTwoPane
    val isLargeWindow = breakpoints.isLargeWindow
    val isWideSinglePane = breakpoints.isWideSinglePane
    val horizontalMargin = breakpoints.horizontalMargin

    val currentIsExpandedTwoPane by rememberUpdatedState(isExpandedTwoPane)
    if (reselectEvents != null) {
        LaunchedEffect(reselectEvents) {
            reselectEvents.collect { route ->
                if (route == Route.Diary) {
                    if (currentIsExpandedTwoPane) {
                        launch { expandedMealsListState.animateScrollToItem(0) }
                        launch { expandedLeadingScrollState.animateScrollTo(0) }
                    } else {
                        singlePaneListState.animateScrollToItem(0)
                    }
                }
            }
        }
    }

    // Use Compose 1.13+ computedStateOf and keep as State holder (do NOT read .value here)
    // so crossing the 8px scroll threshold never recomposes DiaryScreen or LazyColumn.
    val isHeaderScrolledState = remember(
        isExpandedTwoPane,
        singlePaneListState,
        expandedLeadingScrollState,
        expandedMealsListState,
    ) {
        computedStateOf {
            if (isExpandedTwoPane) {
                expandedLeadingScrollState.value > 8 ||
                    expandedMealsListState.firstVisibleItemIndex > 0 ||
                    expandedMealsListState.firstVisibleItemScrollOffset > 8
            } else {
                singlePaneListState.firstVisibleItemIndex > 0 ||
                    singlePaneListState.firstVisibleItemScrollOffset > 8
            }
        }
    }

    val rowResources = LocalDiaryRowResources.current ?: rememberDiaryRowResources(
        colorScheme = MaterialTheme.colorScheme,
        typography = MaterialTheme.typography,
        macroColors = KcalioTheme.macroColors,
        motionScheme = MaterialTheme.motionScheme,
    )

    val entryCountLabel = when (uiState.summary.entryCount) {
        0 -> "Ready to log"
        1 -> "1 item"
        else -> "${uiState.summary.entryCount} items"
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

    // Single-pass Box + Column avoids Scaffold's 5-pass SubcomposeLayout on every Back return to Diary.
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            DiaryEditorialMasthead(
                selectedDate = uiState.selectedDate,
                todayDate = todayDate,
                isToday = uiState.isToday,
                entryCountLabel = entryCountLabel,
                isScrolledProvider = { isHeaderScrolledState.value },
                horizontalMargin = horizontalMargin,
                resources = rowResources,
                onOpenHistory = { activeSheet = ActiveDiarySheet.DATE_HISTORY },
                onGoToToday = onGoToToday,
                onOpenSettings = onOpenSettings,
            )

            if (uiState.isLoading) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(bottom = navBarBottomPadding),
                    contentAlignment = Alignment.Center,
                ) {
                    ContainedLoadingIndicator()
                }
            } else if (isExpandedTwoPane) {
                val leadingPaneWidth = if (isLargeWindow) 412.dp else 360.dp
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(horizontal = horizontalMargin),
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                ) {
                    Column(
                        modifier = Modifier
                            .width(leadingPaneWidth)
                            .fillMaxHeight()
                            .verticalScroll(expandedLeadingScrollState)
                            .padding(top = 8.dp, bottom = navBarBottomPadding + 8.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        DiaryWeekStrip(
                            selectedDate = uiState.selectedDate,
                            todayDate = todayDate,
                            loggedDaySummaries = uiState.loggedDaySummaries,
                            onSelectDate = onSelectDate,
                            onOpenHistory = { activeSheet = ActiveDiarySheet.DATE_HISTORY },
                            prevWeekPainter = rowResources.chevronLeftPainter,
                            nextWeekPainter = rowResources.chevronRightPainter,
                        )

                        DailyHeroSummary(
                            summary = uiState.summary,
                            activeGoal = uiState.activeGoal,
                            resources = rowResources,
                            onEditGoal = { activeSheet = ActiveDiarySheet.GOAL_CALCULATOR },
                            isScrollInProgressProvider = {
                                expandedLeadingScrollState.isScrollInProgress ||
                                    expandedMealsListState.isScrollInProgress
                            },
                            isForegroundActiveProvider = {
                                activeSheet == ActiveDiarySheet.NONE && !fabMenuExpanded
                            },
                        )

                        WeightStrip(
                            selectedDateWeight = uiState.selectedDateWeight,
                            latestWeightAsOfDate = uiState.latestWeightAsOfDate,
                            sevenDayAverageKg = uiState.sevenDayWeightAverage?.averageKg,
                            sevenDaySampleCount = uiState.sevenDayWeightAverage?.sampleCount ?: 0,
                            weightBadgeShape = rowResources.gemShape,
                            weightPainter = rowResources.monitorWeightPainter,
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
                                        painter = rowResources.searchPainter,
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
                                        painter = rowResources.boltPainter,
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
                                            onOpenBarcodeScanner(
                                                uiState.selectedDateIso,
                                                defaultMealSlot(uiState.mealSlotSections),
                                            )
                                        },
                                        shapes = ButtonDefaults.shapesFor(buttonHeight),
                                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Icon(
                                            painter = rowResources.barcodeScannerPainter,
                                            contentDescription = null,
                                            modifier = Modifier.size(ButtonDefaults.iconSizeFor(buttonHeight)),
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = stringResource(R.string.diary_scan_barcode),
                                            style = ButtonDefaults.textStyleFor(buttonHeight),
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                    }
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
                                            painter = rowResources.autoAwesomePainter,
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
                                }
                                CopyYesterdayButton(
                                    isCopying = uiState.isCopyingYesterday,
                                    copyPainter = rowResources.contentCopyPainter,
                                    onClick = onCopyYesterday,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            } else {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    FilledTonalButton(
                                        onClick = {
                                            onOpenBarcodeScanner(
                                                uiState.selectedDateIso,
                                                defaultMealSlot(uiState.mealSlotSections),
                                            )
                                        },
                                        shapes = ButtonDefaults.shapesFor(buttonHeight),
                                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Icon(
                                            painter = rowResources.barcodeScannerPainter,
                                            contentDescription = null,
                                            modifier = Modifier.size(ButtonDefaults.iconSizeFor(buttonHeight)),
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = stringResource(R.string.diary_scan_barcode),
                                            style = ButtonDefaults.textStyleFor(buttonHeight),
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                    }
                                    CopyYesterdayButton(
                                        isCopying = uiState.isCopyingYesterday,
                                        copyPainter = rowResources.contentCopyPainter,
                                        onClick = onCopyYesterday,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }

                    LazyColumn(
                        state = expandedMealsListState,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        contentPadding = PaddingValues(top = 8.dp, bottom = navBarBottomPadding + 32.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        item(
                            key = "meal_filter_strip",
                            contentType = "meal_filter_strip",
                        ) {
                            MealFilterStrip(
                                sections = uiState.mealSlotSections,
                                totalEntryCount = uiState.summary.entryCount,
                                selectedFilter = selectedMealFilter,
                                resources = rowResources,
                                onSelectFilter = { next ->
                                    selectedMealFilter = next
                                    if (next != null) {
                                        collapsedSlotNamesState.value =
                                            collapsedSlotNamesState.value - next.name
                                    }
                                },
                                showCollapseToggle = selectedMealFilter == null &&
                                    populatedSlotNames.size >= 2,
                                allCollapsedProvider = { allPopulatedCollapsedState.value },
                                onToggleCollapseAll = {
                                    collapsedSlotNamesState.value = if (allPopulatedCollapsedState.value) {
                                        emptySet()
                                    } else {
                                        populatedSlotNames
                                    }
                                },
                                modifier = Modifier.widthIn(max = 560.dp),
                            )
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
                                        section.mealSlot.name !in collapsedSlotNamesState.value
                                },
                                isEntryExpandedProvider = { entryId ->
                                    expandedEntryIdState.value == entryId
                                },
                                resources = rowResources,
                                onToggleExpanded = {
                                    val name = section.mealSlot.name
                                    val current = collapsedSlotNamesState.value
                                    collapsedSlotNamesState.value = if (name in current) {
                                        current - name
                                    } else {
                                        current + name
                                    }
                                },
                                onToggleEntryExpanded = { entryId ->
                                    expandedEntryIdState.value =
                                        if (expandedEntryIdState.value == entryId) null else entryId
                                },
                                onQuickAddClick = {
                                    sheetMealSlot = section.mealSlot
                                    activeSheet = ActiveDiarySheet.QUICK_ADD
                                },
                                onAddFoodClick = {
                                    onOpenCatalog(uiState.selectedDateIso, section.mealSlot)
                                },
                                onDeleteEntry = { id ->
                                    if (expandedEntryIdState.value == id) {
                                        expandedEntryIdState.value = null
                                    }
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
                val weekStripModifier = if (isWideSinglePane) {
                    Modifier.widthIn(max = 420.dp)
                } else {
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp)
                }
                val filterStripModifier = if (isWideSinglePane) {
                    Modifier.widthIn(max = 420.dp)
                } else {
                    Modifier.fillMaxWidth()
                }
                LazyColumn(
                    state = singlePaneListState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentPadding = PaddingValues(
                        start = if (isWideSinglePane) horizontalMargin else 0.dp,
                        end = if (isWideSinglePane) horizontalMargin else 0.dp,
                        top = 4.dp,
                        bottom = navBarBottomPadding + 104.dp,
                    ),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp),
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
                            prevWeekPainter = rowResources.chevronLeftPainter,
                            nextWeekPainter = rowResources.chevronRightPainter,
                            modifier = weekStripModifier,
                        )
                    }

                    item(
                        key = "daily_summary",
                        contentType = "daily_summary",
                    ) {
                        DailyHeroSummary(
                            summary = uiState.summary,
                            activeGoal = uiState.activeGoal,
                            resources = rowResources,
                            onEditGoal = { activeSheet = ActiveDiarySheet.GOAL_CALCULATOR },
                            isScrollInProgressProvider = { singlePaneListState.isScrollInProgress },
                            isForegroundActiveProvider = {
                                activeSheet == ActiveDiarySheet.NONE && !fabMenuExpanded
                            },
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
                            sevenDayAverageKg = uiState.sevenDayWeightAverage?.averageKg,
                            isCopyingYesterday = uiState.isCopyingYesterday,
                            resources = rowResources,
                            onWeightClick = { activeSheet = ActiveDiarySheet.WEIGHT_LOG },
                            onCopyYesterday = onCopyYesterday,
                            modifier = singlePaneModifier,
                        )
                    }

                    item(
                        key = "meal_filter_strip",
                        contentType = "meal_filter_strip",
                    ) {
                        MealFilterStrip(
                            sections = uiState.mealSlotSections,
                            totalEntryCount = uiState.summary.entryCount,
                            selectedFilter = selectedMealFilter,
                            resources = rowResources,
                            onSelectFilter = { next ->
                                selectedMealFilter = next
                                if (next != null) {
                                    collapsedSlotNamesState.value =
                                        collapsedSlotNamesState.value - next.name
                                }
                            },
                            showCollapseToggle = selectedMealFilter == null &&
                                populatedSlotNames.size >= 2,
                            allCollapsedProvider = { allPopulatedCollapsedState.value },
                            onToggleCollapseAll = {
                                collapsedSlotNamesState.value = if (allPopulatedCollapsedState.value) {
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

                    items(
                        items = visibleMealSections,
                        key = { it.mealSlot.name },
                        contentType = { "meal_slot_group" },
                    ) { section ->
                        MealSlotGroup(
                            section = section,
                            isExpandedProvider = {
                                selectedMealFilter != null ||
                                    section.mealSlot.name !in collapsedSlotNamesState.value
                            },
                            isEntryExpandedProvider = { entryId ->
                                expandedEntryIdState.value == entryId
                            },
                            resources = rowResources,
                            onToggleExpanded = {
                                val name = section.mealSlot.name
                                val current = collapsedSlotNamesState.value
                                collapsedSlotNamesState.value = if (name in current) {
                                    current - name
                                } else {
                                    current + name
                                }
                            },
                            onToggleEntryExpanded = { entryId ->
                                expandedEntryIdState.value =
                                    if (expandedEntryIdState.value == entryId) null else entryId
                            },
                            onQuickAddClick = {
                                sheetMealSlot = section.mealSlot
                                activeSheet = ActiveDiarySheet.QUICK_ADD
                            },
                            onAddFoodClick = {
                                onOpenCatalog(uiState.selectedDateIso, section.mealSlot)
                            },
                            onDeleteEntry = { id ->
                                if (expandedEntryIdState.value == id) {
                                    expandedEntryIdState.value = null
                                }
                                onSoftDeleteFoodLog(id)
                            },
                            modifier = singlePaneModifier.animateItem(),
                        )
                    }
                }
            }
        }

        if (!uiState.isLoading && !isExpandedTwoPane) {
            DiaryFabMenu(
                expanded = fabMenuExpanded,
                onExpandedChange = { fabMenuExpanded = it },
                isAiEnabled = uiState.isAiEnabled,
                resources = rowResources,
                onAddFood = {
                    fabMenuExpanded = false
                    onOpenCatalog(
                        uiState.selectedDateIso,
                        defaultMealSlot(uiState.mealSlotSections),
                    )
                },
                onScanBarcode = {
                    fabMenuExpanded = false
                    onOpenBarcodeScanner(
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
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .navigationBarsPadding()
                    .padding(
                        bottom = if (floatingBottomBarHeight > 0.dp) {
                            (floatingBottomBarHeight - 4.dp).coerceAtLeast(0.dp)
                        } else {
                            0.dp
                        },
                    ),
            )
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(
                    bottom = floatingBottomBarHeight +
                        if (!uiState.isLoading && !isExpandedTwoPane) 80.dp else 12.dp,
                ),
        )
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
                onScanNutritionLabel = onOpenLabelScannerForCustomFood,
                ocrPrefillDraft = if (editingCustomFoodId != null && editingFood == null) {
                    null
                } else {
                    pendingCustomFoodOcrDraft
                },
                onConsumeOcrPrefillDraft = onConsumePendingCustomFoodOcrDraft,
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
                onOpenWeightTrends = {
                    activeSheet = ActiveDiarySheet.NONE
                    onOpenStatistics(StatisticsFocusSection.WEIGHT)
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
private fun MastheadScrollBackground(
    isScrolledProvider: () -> Boolean,
    surfaceColor: Color,
    scrolledColor: Color,
    animationSpec: FiniteAnimationSpec<Color>,
    modifier: Modifier = Modifier,
) {
    // Leaf scope isolates scroll-threshold recomposition from masthead content & DiaryScreen.
    val isScrolled = isScrolledProvider()
    val containerColorState = animateColorAsState(
        targetValue = if (isScrolled) scrolledColor else surfaceColor,
        animationSpec = animationSpec,
        label = "masthead_bg",
    )
    Box(
        modifier = modifier.drawWithCache {
            onDrawBehind {
                drawRect(color = containerColorState.value)
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DiaryEditorialMasthead(
    selectedDate: LocalDate,
    todayDate: LocalDate,
    isToday: Boolean,
    entryCountLabel: String,
    isScrolledProvider: () -> Boolean,
    horizontalMargin: Dp,
    resources: DiaryRowResources,
    onOpenHistory: () -> Unit,
    onGoToToday: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val surfaceColor = resources.surfaceColor
    val scrolledColor = resources.surfaceContainerColor
    val primaryColor = resources.primaryColor
    val secondaryTextColor = resources.onSurfaceVariantColor

    val locale = LocalLocale.current.platformLocale
    val formattedDate = remember(selectedDate, locale) {
        formatLocalizedDate(selectedDate, HeaderDatePattern, locale)
    }
    val accessibleDateLabel = remember(selectedDate, locale) {
        "${formatLocalizedDate(selectedDate, HeaderAccessibleDatePattern, locale)}, open calendar and history"
    }
    val relativePrefix = remember(selectedDate, todayDate) {
        when (selectedDate) {
            todayDate -> "Today"
            todayDate.minusDays(1) -> "Yesterday"
            todayDate.plusDays(1) -> "Tomorrow"
            else -> selectedDate.year.toString()
        }
    }
    val kickerText = remember(relativePrefix, isToday, entryCountLabel, primaryColor, secondaryTextColor) {
        buildAnnotatedString {
            withStyle(
                SpanStyle(
                    color = if (isToday) primaryColor else secondaryTextColor,
                    fontWeight = if (isToday) FontWeight.SemiBold else FontWeight.Medium,
                ),
            ) {
                append(relativePrefix)
            }
            withStyle(SpanStyle(color = secondaryTextColor)) {
                append(" · ")
                append(entryCountLabel)
            }
        }
    }

    Box(modifier = Modifier.fillMaxWidth()) {
        MastheadScrollBackground(
            isScrolledProvider = isScrolledProvider,
            surfaceColor = surfaceColor,
            scrolledColor = scrolledColor,
            animationSpec = resources.fastEffectsColorSpec,
            modifier = Modifier.matchParentSize(),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(
                    start = horizontalMargin,
                    end = (horizontalMargin - 4.dp).coerceAtLeast(8.dp),
                    top = 12.dp,
                    bottom = 6.dp,
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart,
            ) {
                Column(
                    modifier = Modifier
                        .clip(DiaryDateButtonShape)
                        .clickable(role = Role.Button, onClick = onOpenHistory)
                        .semantics {
                            contentDescription = accessibleDateLabel
                        }
                        .padding(vertical = 2.dp, horizontal = 2.dp),
                    verticalArrangement = Arrangement.spacedBy(1.dp),
                ) {
                    BasicText(
                        text = kickerText,
                        style = resources.mastheadKickerStyle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        BasicText(
                            text = formattedDate,
                            style = resources.mastheadDateStyle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .semantics { heading() },
                        )
                        Icon(
                            painter = resources.arrowDownPainter,
                            contentDescription = null,
                            tint = secondaryTextColor,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (!isToday) {
                    val todayButtonHeight = ButtonDefaults.ExtraSmallContainerHeight
                    OutlinedButton(
                        onClick = onGoToToday,
                        shapes = ButtonDefaults.shapesFor(todayButtonHeight),
                        contentPadding = ButtonDefaults.contentPaddingFor(todayButtonHeight),
                    ) {
                        Text(
                            text = stringResource(R.string.today),
                            style = ButtonDefaults.textStyleFor(todayButtonHeight),
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }

                IconButton(onClick = onOpenSettings) {
                    Icon(
                        painter = resources.settingsPainter,
                        contentDescription = stringResource(R.string.settings),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DiaryFabMenu(
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    isAiEnabled: Boolean,
    resources: DiaryRowResources,
    onAddFood: () -> Unit,
    onScanBarcode: () -> Unit,
    onAiEstimate: () -> Unit,
    onQuickAdd: () -> Unit,
    onCustomFood: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Defer FloatingActionButtonMenu (and its 4 hidden menu items) until the user opens the FAB,
    // eliminating ~5ms of offscreen menu composition on every Back transition to Diary.
    val mountLatch = remember { FabMenuMountLatch(hasMounted = expanded) }
    if (expanded) {
        mountLatch.hasMounted = true
    }

    val logMealDesc = stringResource(R.string.log_meal_action)
    if (!mountLatch.hasMounted) {
        FloatingActionButton(
            onClick = {
                mountLatch.hasMounted = true
                onExpandedChange(true)
            },
            containerColor = resources.primaryColor,
            contentColor = resources.onPrimaryColor,
            modifier = modifier.padding(end = 16.dp, bottom = 16.dp),
        ) {
            Icon(
                painter = resources.addPainter,
                contentDescription = logMealDesc,
            )
        }
        return
    }

    val closeMenuDesc = stringResource(R.string.close_menu)
    val fabIconColor = ToggleFloatingActionButtonDefaults.iconColor(
        initialColor = resources.onPrimaryColor,
        finalColor = resources.onPrimaryContainerColor,
    )
    FloatingActionButtonMenu(
        expanded = expanded,
        modifier = modifier,
        button = {
            ToggleFloatingActionButton(
                checked = expanded,
                onCheckedChange = onExpandedChange,
                containerColor = ToggleFloatingActionButtonDefaults.containerColor(
                    initialColor = resources.primaryColor,
                    finalColor = resources.primaryContainerColor,
                ),
            ) {
                val showCloseIcon by remember { computedStateOf { checkedProgress > 0.5f } }
                Icon(
                    painter = if (showCloseIcon) resources.closePainter else resources.addPainter,
                    contentDescription = if (expanded) closeMenuDesc else logMealDesc,
                    modifier = Modifier.animateIcon(
                        checkedProgress = { checkedProgress },
                        color = fabIconColor,
                    ),
                )
            }
        },
    ) {
        FloatingActionButtonMenuItem(
            onClick = onAddFood,
            text = { Text(stringResource(R.string.add_food)) },
            icon = {
                Icon(
                    painter = resources.searchPainter,
                    contentDescription = null,
                )
            },
        )
        FloatingActionButtonMenuItem(
            onClick = onScanBarcode,
            text = { Text(stringResource(R.string.diary_scan_barcode)) },
            icon = {
                Icon(
                    painter = resources.barcodeScannerPainter,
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
                        painter = resources.autoAwesomePainter,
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
                    painter = resources.boltPainter,
                    contentDescription = null,
                )
            },
        )
        FloatingActionButtonMenuItem(
            onClick = onCustomFood,
            text = { Text(stringResource(R.string.custom_food)) },
            icon = {
                Icon(
                    painter = resources.menuBookPainter,
                    contentDescription = null,
                )
            },
        )
    }
}

@Composable
private fun CompactUtilityRow(
    selectedDateWeight: WeightLogEntry?,
    latestWeightAsOfDate: WeightLogEntry?,
    sevenDayAverageKg: Double?,
    isCopyingYesterday: Boolean,
    resources: DiaryRowResources,
    onWeightClick: () -> Unit,
    onCopyYesterday: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Varied form without IntrinsicSize.Min or Surface wrappers (avoids two-pass measurement
    // and CompositionLocalProvider overhead on every Diary mount).
    val hasWeight = selectedDateWeight != null || latestWeightAsOfDate != null
    val primaryWeight = when {
        selectedDateWeight != null ->
            "${formatWeightNumber(selectedDateWeight.weightKg)} kg"
        latestWeightAsOfDate != null ->
            "${formatWeightNumber(latestWeightAsOfDate.weightKg)} kg"
        else -> stringResource(R.string.weight_log_action)
    }
    val secondaryText = when {
        sevenDayAverageKg != null -> "7d avg ${formatWeightNumber(sevenDayAverageKg)}"
        selectedDateWeight == null && latestWeightAsOfDate != null -> "Latest · Tap to log"
        else -> stringResource(R.string.weight_strip_title)
    }

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .weight(1.28f)
                .heightIn(min = 56.dp)
                .clip(CircleShape)
                .background(resources.surfaceContainerLowColor)
                .clickable(role = Role.Button, onClick = onWeightClick)
                .padding(start = 10.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .background(resources.secondaryContainerColor, resources.gemShape)
                    .semantics { hideFromAccessibility() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = resources.monitorWeightPainter,
                    contentDescription = null,
                    tint = resources.onSecondaryContainerColor,
                    modifier = Modifier.size(18.dp),
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(1.dp),
            ) {
                BasicText(
                    text = primaryWeight,
                    style = if (hasWeight) {
                        resources.utilityPrimaryNumeralStyle
                    } else {
                        resources.utilityPrimaryTextStyle
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                BasicText(
                    text = secondaryText,
                    style = resources.utilitySecondaryNumeralStyle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Row(
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 56.dp)
                .clip(CircleShape)
                .background(resources.surfaceColor)
                .border(1.dp, resources.outlineVariantColor, CircleShape)
                .clickable(
                    enabled = !isCopyingYesterday,
                    role = Role.Button,
                    onClick = onCopyYesterday,
                )
                .semantics {
                    contentDescription = "Copy yesterday's meals"
                }
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                painter = resources.contentCopyPainter,
                contentDescription = null,
                tint = resources.primaryColor,
                modifier = Modifier.size(18.dp),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(1.dp),
            ) {
                BasicText(
                    text = stringResource(R.string.copy_yesterday_short),
                    style = resources.utilityPrimaryTextStyle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                BasicText(
                    text = "Copy meals",
                    style = resources.utilitySecondaryLabelStyle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun MealFilterStrip(
    sections: List<MealSlotSection>,
    totalEntryCount: Int,
    selectedFilter: MealSlot?,
    resources: DiaryRowResources,
    onSelectFilter: (MealSlot?) -> Unit,
    showCollapseToggle: Boolean,
    allCollapsedProvider: () -> Boolean,
    onToggleCollapseAll: () -> Unit,
    modifier: Modifier = Modifier,
    chipContentPadding: PaddingValues = PaddingValues(0.dp),
    headerHorizontalPadding: Dp = 4.dp,
) {
    // Non-lazy horizontal Row + lightweight tonal chips eliminate both nested LazyRow prefetch
    // and Material3 SelectableChip/AnimatingChipContent transition overhead (~12ms on Diary mount).
    val chipScrollState = rememberScrollState()
    val allLabel = stringResource(R.string.diary_filter_all)

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = headerHorizontalPadding),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            BasicText(
                text = stringResource(R.string.diary_meals_heading),
                style = resources.mealsHeadingStyle,
                modifier = Modifier.semantics { heading() },
            )
            if (showCollapseToggle) {
                CollapseAllToggleButton(
                    allCollapsedProvider = allCollapsedProvider,
                    resources = resources,
                    onClick = onToggleCollapseAll,
                )
            }
        }

        if (totalEntryCount > 0) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalFadingEdge(
                        scrollState = chipScrollState,
                        surfaceColor = resources.surfaceColor,
                    )
                    .horizontalScroll(chipScrollState)
                    .padding(chipContentPadding),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                DiaryFilterChip(
                    label = "$allLabel ($totalEntryCount)",
                    selected = selectedFilter == null,
                    resources = resources,
                    onClick = { onSelectFilter(null) },
                )
                sections.forEach { section ->
                    val count = section.entries.size
                    DiaryFilterChip(
                        label = if (count > 0) {
                            "${section.mealSlot.displayName} ($count)"
                        } else {
                            section.mealSlot.displayName
                        },
                        selected = selectedFilter == section.mealSlot,
                        resources = resources,
                        onClick = {
                            onSelectFilter(
                                if (selectedFilter == section.mealSlot) null else section.mealSlot,
                            )
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun DiaryFilterChip(
    label: String,
    selected: Boolean,
    resources: DiaryRowResources,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .heightIn(min = 32.dp)
            .clip(DiaryFilterChipShape)
            .then(
                if (selected) {
                    Modifier.background(resources.secondaryContainerColor)
                } else {
                    Modifier.border(1.dp, resources.outlineVariantColor, DiaryFilterChipShape)
                },
            )
            .clickable(role = Role.RadioButton, onClick = onClick)
            .semantics { this.selected = selected }
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            text = label,
            style = if (selected) {
                resources.filterChipSelectedStyle
            } else {
                resources.filterChipUnselectedStyle
            },
            maxLines = 1,
            softWrap = false,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun WeightStrip(
    selectedDateWeight: WeightLogEntry?,
    latestWeightAsOfDate: WeightLogEntry?,
    sevenDayAverageKg: Double?,
    sevenDaySampleCount: Int,
    weightBadgeShape: Shape,
    weightPainter: Painter,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .background(MaterialTheme.colorScheme.secondaryContainer, weightBadgeShape)
                    .semantics { hideFromAccessibility() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = weightPainter,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(20.dp),
                )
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
                Text(
                    text = if (sevenDayAverageKg != null) {
                        "${formatWeightNumber(sevenDayAverageKg)} kg"
                    } else {
                        "—"
                    },
                    style = DataNumeralMediumStyle,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "7d avg ($sevenDaySampleCount/7)",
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
    copyPainter: Painter,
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
            painter = copyPainter,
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
    color: Color,
    animationSpec: FiniteAnimationSpec<Int>,
    modifier: Modifier = Modifier,
) {
    val animatedKcal by animateIntAsState(
        targetValue = targetKcal,
        animationSpec = animationSpec,
        label = "hero_kcal",
    )
    val textStyle = remember(color) { HeroDiaryKcalStyle.copy(color = color) }
    BasicText(
        text = animatedKcal.coerceAtLeast(0).toString(),
        style = textStyle,
        maxLines = 1,
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun HeroPercentReadout(
    targetPercent: Int,
    color: Color,
    animationSpec: FiniteAnimationSpec<Int>,
) {
    val animatedPercent by animateIntAsState(
        targetValue = targetPercent,
        animationSpec = animationSpec,
        label = "hero_percent",
    )
    val textStyle = remember(color) { DataNumeralMediumStyle.copy(color = color) }
    BasicText(
        text = "${animatedPercent.coerceAtLeast(0)}%",
        style = textStyle,
        maxLines = 1,
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun HeroEnergyEmblem(
    morph: Morph,
    progressProvider: () -> Float,
    containerColor: Color,
    contentColor: Color,
    size: Dp,
    percentValue: Int?,
    isGoalReached: Boolean,
    resources: DiaryRowResources,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(size)
            .drawWithCache {
                val path = Path()
                val matrix = Matrix()
                var lastProgress = Float.NaN
                onDrawBehind {
                    val progress = progressProvider().coerceIn(0f, 1f)
                    if (progress != lastProgress) {
                        path.rewind()
                        morph.toPath(
                            progress = progress,
                            path = path,
                        )
                        matrix.reset()
                        matrix.scale(this.size.width, this.size.height)
                        path.transform(matrix)
                        lastProgress = progress
                    }
                    drawPath(path = path, color = containerColor)
                }
            }
            .semantics { hideFromAccessibility() },
        contentAlignment = Alignment.Center,
    ) {
        when {
            isGoalReached -> {
                Icon(
                    painter = resources.checkPainter,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(26.dp),
                )
            }
            percentValue != null && percentValue > 0 -> {
                HeroPercentReadout(
                    targetPercent = percentValue,
                    color = contentColor,
                    animationSpec = resources.defaultEffectsIntSpec,
                )
            }
            else -> {
                Icon(
                    painter = resources.firePainter,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(26.dp),
                )
            }
        }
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
    resources: DiaryRowResources,
    modifier: Modifier = Modifier,
    onEditGoal: () -> Unit = {},
    isScrollInProgressProvider: () -> Boolean = { false },
    isForegroundActiveProvider: () -> Boolean = { true },
) {
    val macroColors = resources.macroColors
    val totalKcalInt = summary.totalKcal.roundToInt().coerceAtLeast(0)

    val goalTarget = activeGoal?.kcalTarget ?: 0
    val rawProgress = if (goalTarget > 0) {
        (summary.totalKcal / goalTarget.toDouble()).toFloat().coerceIn(0f, 1f)
    } else if (summary.totalKcal > 0.0) {
        0.35f
    } else {
        0f
    }
    val pct = if (goalTarget > 0) {
        ((summary.totalKcal / goalTarget.toDouble()) * 100.0).roundToInt().coerceAtLeast(0)
    } else {
        0
    }
    // Keep State reference without reading .value in DailyHeroSummary composition;
    // both HeroWavyProgressRing and HeroEnergyEmblem (drawWithCache) read it in Draw phase.
    val animatedProgressState = animateFloatAsState(
        targetValue = rawProgress,
        animationSpec = resources.slowSpatialFloatSpec,
        label = "hero_progress",
    )

    val isOverGoal = activeGoal != null && totalKcalInt > activeGoal.kcalTarget
    val isGoalReached = activeGoal != null && totalKcalInt == activeGoal.kcalTarget
    val proteinBadgeShape = resources.cloverShape
    val carbsBadgeShape = resources.sunnyShape
    val fatBadgeShape = resources.cookie4Shape

    val heroContainerColor = when {
        activeGoal == null -> resources.tertiaryContainerColor
        isOverGoal -> resources.errorContainerColor
        else -> resources.primaryContainerColor
    }
    val heroContentColor = when {
        activeGoal == null -> resources.onTertiaryContainerColor
        isOverGoal -> resources.onErrorContainerColor
        else -> resources.onPrimaryContainerColor
    }
    val dialAccentColor = when {
        activeGoal == null -> resources.tertiaryColor
        isOverGoal -> resources.errorColor
        else -> resources.primaryColor
    }
    val kickerText = when {
        activeGoal == null -> stringResource(R.string.diary_hero_kicker_no_goal)
        isOverGoal -> stringResource(R.string.diary_hero_kicker_over)
        isGoalReached -> stringResource(R.string.diary_hero_kicker_reached)
        else -> stringResource(R.string.diary_hero_kicker_on_track)
    }

    // Connected sculptural two-tier hero:
    // Top tinted Energy Stage (primaryContainer / errorContainer / tertiaryContainer)
    // + neutral Macro Balance Dock below (guarantees >= 4.5:1 macro contrast & zero nested cards).
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(HeroTopStageShape)
                .background(heroContainerColor)
                .padding(horizontal = 20.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicText(
                    text = kickerText,
                    style = resources.heroKickerStyle.copy(color = heroContentColor),
                )
                if (activeGoal != null) {
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(resources.surfaceContainerLowestColor)
                            .clickable(role = Role.Button, onClick = onEditGoal)
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            painter = resources.editPainter,
                            contentDescription = null,
                            tint = dialAccentColor,
                            modifier = Modifier.size(14.dp),
                        )
                        BasicText(
                            text = stringResource(R.string.goal_edit_cta),
                            style = resources.heroEditLabelStyle,
                            maxLines = 1,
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
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        HeroKcalNumber(
                            targetKcal = totalKcalInt,
                            color = heroContentColor,
                            animationSpec = resources.defaultEffectsIntSpec,
                            modifier = Modifier.alignByBaseline(),
                        )
                        BasicText(
                            text = "kcal",
                            style = resources.heroUnitStyle.copy(color = heroContentColor),
                            modifier = Modifier.alignByBaseline(),
                        )
                    }

                    val statusText = if (activeGoal != null) {
                        val remaining = activeGoal.kcalTarget - totalKcalInt
                        val formattedGoal = formatLocalizedInteger(activeGoal.kcalTarget)
                        when {
                            remaining > 0 && totalKcalInt == 0 ->
                                "$formattedGoal kcal budget ready"
                            remaining > 0 ->
                                "${formatLocalizedInteger(remaining)} left of $formattedGoal goal"
                            remaining == 0 ->
                                "Right on your $formattedGoal goal"
                            else ->
                                "${formatLocalizedInteger(-remaining)} over $formattedGoal goal"
                        }
                    } else {
                        stringResource(R.string.diary_hero_no_goal_prompt)
                    }
                    BasicText(
                        text = statusText,
                        style = resources.heroStatusStyle.copy(color = heroContentColor),
                    )
                }

                Spacer(modifier = Modifier.width(12.dp))

                if (activeGoal != null && activeGoal.kcalTarget > 0) {
                    Box(
                        modifier = Modifier.size(92.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        HeroWavyProgressRing(
                            progressProvider = { animatedProgressState.value },
                            hasActiveProgress = rawProgress > 0.02f,
                            color = dialAccentColor,
                            trackColor = resources.surfaceContainerLowestColor,
                            isScrollInProgressProvider = isScrollInProgressProvider,
                            isForegroundActiveProvider = isForegroundActiveProvider,
                            modifier = Modifier
                                .fillMaxSize()
                                .semantics {
                                    contentDescription =
                                        "Calorie progress $pct percent of daily goal"
                                },
                        )
                        HeroEnergyEmblem(
                            morph = HeroEmblemMorph,
                            progressProvider = { animatedProgressState.value },
                            containerColor = resources.surfaceContainerLowestColor,
                            contentColor = dialAccentColor,
                            size = 60.dp,
                            percentValue = pct,
                            isGoalReached = isGoalReached,
                            resources = resources,
                        )
                    }
                } else {
                    HeroEnergyEmblem(
                        morph = HeroEmblemMorph,
                        progressProvider = { animatedProgressState.value },
                        containerColor = resources.surfaceContainerLowestColor,
                        contentColor = dialAccentColor,
                        size = 72.dp,
                        percentValue = null,
                        isGoalReached = false,
                        resources = resources,
                    )
                }
            }

            if (activeGoal == null || activeGoal.kcalTarget <= 0) {
                val buttonHeight = ButtonDefaults.MinHeight
                Button(
                    onClick = onEditGoal,
                    shapes = ButtonDefaults.shapesFor(buttonHeight),
                    contentPadding = ButtonDefaults.contentPaddingFor(buttonHeight),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(
                        painter = resources.flagPainter,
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
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(HeroMacroDockShape)
                .background(resources.surfaceContainerLowColor)
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            MacroEnergySplitBar(
                proteinG = summary.totalProteinG,
                carbsG = summary.totalCarbsG,
                fatG = summary.totalFatG,
                proteinColor = macroColors.protein.color,
                carbsColor = macroColors.carbs.color,
                fatColor = macroColors.fat.color,
                emptyTrackColor = resources.surfaceContainerHighestColor,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                MacroColumn(
                    label = "Protein",
                    actualG = summary.totalProteinG,
                    targetG = activeGoal?.proteinTargetG,
                    role = macroColors.protein,
                    badgeShape = proteinBadgeShape,
                    resources = resources,
                    modifier = Modifier.weight(1f),
                )
                MacroColumn(
                    label = "Carbs",
                    actualG = summary.totalCarbsG,
                    targetG = activeGoal?.carbsTargetG,
                    role = macroColors.carbs,
                    badgeShape = carbsBadgeShape,
                    resources = resources,
                    modifier = Modifier.weight(1f),
                )
                MacroColumn(
                    label = "Fat",
                    actualG = summary.totalFatG,
                    targetG = activeGoal?.fatTargetG,
                    role = macroColors.fat,
                    badgeShape = fatBadgeShape,
                    resources = resources,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun MacroEnergySplitBar(
    proteinG: Double,
    carbsG: Double,
    fatG: Double,
    proteinColor: Color,
    carbsColor: Color,
    fatColor: Color,
    emptyTrackColor: Color,
    modifier: Modifier = Modifier,
) {
    val pKcal = (proteinG.coerceAtLeast(0.0) * 4.0).toFloat()
    val cKcal = (carbsG.coerceAtLeast(0.0) * 4.0).toFloat()
    val fKcal = (fatG.coerceAtLeast(0.0) * 9.0).toFloat()
    val totalMacroKcal = pKcal + cKcal + fKcal

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(7.dp)
            .drawWithCache {
                val radius = CornerRadius(size.height / 2f, size.height / 2f)
                val gapPx = 3.dp.toPx()
                onDrawBehind {
                    if (totalMacroKcal <= 0.01f) {
                        drawRoundRect(
                            color = emptyTrackColor,
                            topLeft = Offset.Zero,
                            size = size,
                            cornerRadius = radius,
                        )
                    } else {
                        var activeCount = 0
                        if (pKcal > 0f) activeCount++
                        if (cKcal > 0f) activeCount++
                        if (fKcal > 0f) activeCount++
                        val totalGap = gapPx * (activeCount - 1).coerceAtLeast(0)
                        val usableWidth = (size.width - totalGap).coerceAtLeast(0f)
                        var currentX = 0f

                        if (pKcal > 0f) {
                            val w = usableWidth * (pKcal / totalMacroKcal)
                            drawRoundRect(
                                color = proteinColor,
                                topLeft = Offset(currentX, 0f),
                                size = Size(w, size.height),
                                cornerRadius = radius,
                            )
                            currentX += w + gapPx
                        }
                        if (cKcal > 0f) {
                            val w = usableWidth * (cKcal / totalMacroKcal)
                            drawRoundRect(
                                color = carbsColor,
                                topLeft = Offset(currentX, 0f),
                                size = Size(w, size.height),
                                cornerRadius = radius,
                            )
                            currentX += w + gapPx
                        }
                        if (fKcal > 0f) {
                            val w = (size.width - currentX).coerceAtLeast(0f)
                            drawRoundRect(
                                color = fatColor,
                                topLeft = Offset(currentX, 0f),
                                size = Size(w, size.height),
                                cornerRadius = radius,
                            )
                        }
                    }
                }
            }
            .semantics { hideFromAccessibility() },
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun MacroColumn(
    label: String,
    actualG: Double,
    targetG: Int?,
    role: MacroColorRole,
    badgeShape: Shape,
    resources: DiaryRowResources,
    modifier: Modifier = Modifier,
) {
    val targetFraction = if (targetG != null && targetG > 0) {
        (actualG / targetG.toDouble()).toFloat().coerceIn(0f, 1f)
    } else {
        0f
    }
    // Keep State reference so drawWithCache reads .value in Draw phase without recomposing.
    val animatedFractionState = animateFloatAsState(
        targetValue = targetFraction,
        animationSpec = resources.defaultSpatialFloatSpec,
        label = "macro_$label",
    )
    val actualInt = actualG.roundToInt().coerceAtLeast(0)
    val trackColor = resources.surfaceContainerHighestColor

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .background(role.color, badgeShape)
                    .semantics { hideFromAccessibility() },
            )
            BasicText(
                text = label,
                style = resources.macroLabelStyle,
                maxLines = 1,
            )
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            BasicText(
                text = if (targetG != null) "$actualInt" else "${actualInt}g",
                style = resources.macroValueStyle,
                maxLines = 1,
                modifier = Modifier.alignByBaseline(),
            )
            if (targetG != null) {
                BasicText(
                    text = "/${targetG}g",
                    style = resources.macroTargetStyle,
                    maxLines = 1,
                    modifier = Modifier.alignByBaseline(),
                )
            }
        }

        if (targetG != null && targetG > 0) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .drawWithCache {
                        val radius = CornerRadius(size.height / 2f, size.height / 2f)
                        onDrawBehind {
                            drawRoundRect(
                                color = trackColor,
                                topLeft = Offset.Zero,
                                size = size,
                                cornerRadius = radius,
                            )
                            val fillWidth = (size.width * animatedFractionState.value.coerceIn(0f, 1f))
                            if (fillWidth > 0.5f) {
                                drawRoundRect(
                                    color = role.color,
                                    topLeft = Offset.Zero,
                                    size = Size(fillWidth, size.height),
                                    cornerRadius = radius,
                                )
                            }
                        }
                    }
                    .semantics { hideFromAccessibility() },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun rememberDiaryRowResources(
    colorScheme: androidx.compose.material3.ColorScheme,
    typography: Typography,
    macroColors: KcalioMacroColors,
    motionScheme: MotionScheme,
): DiaryRowResources {
    val sunnyShape = MaterialShapes.Sunny.toShape()
    val cloverShape = MaterialShapes.Clover4Leaf.toShape()
    val archShape = MaterialShapes.Arch.toShape()
    val cookie7Shape = MaterialShapes.Cookie7Sided.toShape()
    val gemShape = MaterialShapes.Gem.toShape()
    val cookie4Shape = MaterialShapes.Cookie4Sided.toShape()

    val breakfastVisual = MealSlotVisual(
        iconPainter = painterResource(R.drawable.ic_bakery_dining),
        shape = sunnyShape,
        containerColor = colorScheme.tertiaryContainer,
        contentColor = colorScheme.onTertiaryContainer,
        emptyPrompt = stringResource(R.string.diary_empty_breakfast),
    )
    val lunchVisual = MealSlotVisual(
        iconPainter = painterResource(R.drawable.ic_lunch_dining),
        shape = cloverShape,
        containerColor = colorScheme.primaryContainer,
        contentColor = colorScheme.onPrimaryContainer,
        emptyPrompt = stringResource(R.string.diary_empty_lunch),
    )
    val dinnerVisual = MealSlotVisual(
        iconPainter = painterResource(R.drawable.ic_dinner_dining),
        shape = archShape,
        containerColor = colorScheme.secondaryContainer,
        contentColor = colorScheme.onSecondaryContainer,
        emptyPrompt = stringResource(R.string.diary_empty_dinner),
    )
    val snacksVisual = MealSlotVisual(
        iconPainter = painterResource(R.drawable.ic_nutrition),
        shape = cookie7Shape,
        containerColor = colorScheme.surfaceContainerHighest,
        contentColor = colorScheme.onSurface,
        emptyPrompt = stringResource(R.string.diary_empty_snacks),
    )
    val addPainter = painterResource(R.drawable.ic_add)
    val closePainter = painterResource(R.drawable.ic_close)
    val searchPainter = painterResource(R.drawable.ic_search)
    val barcodeScannerPainter = painterResource(R.drawable.ic_barcode_scanner)
    val settingsPainter = painterResource(R.drawable.ic_settings)
    val arrowDownPainter = painterResource(R.drawable.ic_keyboard_arrow_down)
    val autoAwesomePainter = painterResource(R.drawable.ic_auto_awesome)
    val boltPainter = painterResource(R.drawable.ic_bolt)
    val menuBookPainter = painterResource(R.drawable.ic_menu_book)
    val monitorWeightPainter = painterResource(R.drawable.ic_monitor_weight)
    val contentCopyPainter = painterResource(R.drawable.ic_content_copy)
    val editPainter = painterResource(R.drawable.ic_edit)
    val flagPainter = painterResource(R.drawable.ic_flag)
    val checkPainter = painterResource(R.drawable.ic_check)
    val firePainter = painterResource(R.drawable.ic_local_fire_department)
    val chevronLeftPainter = painterResource(R.drawable.ic_chevron_left)
    val chevronRightPainter = painterResource(R.drawable.ic_chevron_right)
    val deletePainter = painterResource(R.drawable.ic_delete)
    val removeEntryText = stringResource(R.string.diary_remove_entry)

    return remember(
        breakfastVisual,
        lunchVisual,
        dinnerVisual,
        snacksVisual,
        addPainter,
        closePainter,
        searchPainter,
        barcodeScannerPainter,
        settingsPainter,
        arrowDownPainter,
        autoAwesomePainter,
        boltPainter,
        menuBookPainter,
        monitorWeightPainter,
        contentCopyPainter,
        editPainter,
        flagPainter,
        checkPainter,
        firePainter,
        chevronLeftPainter,
        chevronRightPainter,
        deletePainter,
        macroColors,
        removeEntryText,
        gemShape,
        cloverShape,
        sunnyShape,
        cookie4Shape,
        colorScheme,
        typography,
        motionScheme,
    ) {
        DiaryRowResources(
            visualsBySlot = mapOf(
                MealSlot.BREAKFAST to breakfastVisual,
                MealSlot.LUNCH to lunchVisual,
                MealSlot.DINNER to dinnerVisual,
                MealSlot.SNACKS to snacksVisual,
            ),
            addPainter = addPainter,
            closePainter = closePainter,
            searchPainter = searchPainter,
            barcodeScannerPainter = barcodeScannerPainter,
            settingsPainter = settingsPainter,
            arrowDownPainter = arrowDownPainter,
            autoAwesomePainter = autoAwesomePainter,
            boltPainter = boltPainter,
            menuBookPainter = menuBookPainter,
            monitorWeightPainter = monitorWeightPainter,
            contentCopyPainter = contentCopyPainter,
            editPainter = editPainter,
            flagPainter = flagPainter,
            checkPainter = checkPainter,
            firePainter = firePainter,
            chevronLeftPainter = chevronLeftPainter,
            chevronRightPainter = chevronRightPainter,
            deletePainter = deletePainter,
            macroColors = macroColors,
            removeEntryText = removeEntryText,
            gemShape = gemShape,
            cloverShape = cloverShape,
            sunnyShape = sunnyShape,
            cookie4Shape = cookie4Shape,
            surfaceColor = colorScheme.surface,
            surfaceContainerLowestColor = colorScheme.surfaceContainerLowest,
            surfaceContainerLowColor = colorScheme.surfaceContainerLow,
            surfaceContainerColor = colorScheme.surfaceContainer,
            surfaceContainerHighColor = colorScheme.surfaceContainerHigh,
            surfaceContainerHighestColor = colorScheme.surfaceContainerHighest,
            outlineVariantColor = colorScheme.outlineVariant,
            onSurfaceColor = colorScheme.onSurface,
            onSurfaceVariantColor = colorScheme.onSurfaceVariant,
            primaryColor = colorScheme.primary,
            onPrimaryColor = colorScheme.onPrimary,
            primaryContainerColor = colorScheme.primaryContainer,
            onPrimaryContainerColor = colorScheme.onPrimaryContainer,
            secondaryContainerColor = colorScheme.secondaryContainer,
            onSecondaryContainerColor = colorScheme.onSecondaryContainer,
            tertiaryColor = colorScheme.tertiary,
            tertiaryContainerColor = colorScheme.tertiaryContainer,
            onTertiaryContainerColor = colorScheme.onTertiaryContainer,
            errorColor = colorScheme.error,
            errorContainerColor = colorScheme.errorContainer,
            onErrorContainerColor = colorScheme.onErrorContainer,
            mastheadKickerStyle = typography.labelLarge,
            mastheadDateStyle = DiaryMastheadDateStyle.copy(color = colorScheme.onSurface),
            mealsHeadingStyle = typography.titleLarge.copy(color = colorScheme.onSurface),
            filterChipSelectedStyle = typography.labelLarge.copy(color = colorScheme.onSecondaryContainer),
            filterChipUnselectedStyle = typography.labelLarge.copy(color = colorScheme.onSurfaceVariant),
            collapseAllStyle = typography.labelLarge.copy(color = colorScheme.primary),
            utilityPrimaryNumeralStyle = DataNumeralMediumStyle.copy(color = colorScheme.onSurface),
            utilityPrimaryTextStyle = typography.titleSmallEmphasized.copy(color = colorScheme.onSurface),
            utilitySecondaryNumeralStyle = DataNumeralSmallStyle.copy(color = colorScheme.onSurfaceVariant),
            utilitySecondaryLabelStyle = typography.labelSmall.copy(color = colorScheme.onSurfaceVariant),
            heroEditLabelStyle = typography.labelMediumEmphasized.copy(color = colorScheme.onSurface),
            heroKickerStyle = typography.labelLargeEmphasized,
            heroUnitStyle = typography.titleMedium,
            heroStatusStyle = typography.bodyMediumEmphasized,
            macroLabelStyle = typography.labelMedium.copy(color = colorScheme.onSurfaceVariant),
            macroValueStyle = DataNumeralTitleStyle.copy(color = colorScheme.onSurface),
            macroTargetStyle = DataNumeralSmallStyle.copy(color = colorScheme.onSurfaceVariant),
            emptyTitleStyle = typography.titleSmallEmphasized.copy(color = colorScheme.onSurface),
            emptyPromptStyle = typography.bodySmall.copy(color = colorScheme.onSurfaceVariant),
            sectionTitleStyle = typography.titleMediumEmphasized.copy(color = colorScheme.onSurface),
            sectionPillStyle = DataNumeralMediumStyle.copy(color = colorScheme.primary),
            sectionMetaStyle = DataNumeralSmallStyle.copy(color = colorScheme.onSurfaceVariant),
            foodNameStyle = typography.bodyLarge.copy(color = colorScheme.onSurface),
            portionStyle = DataNumeralSmallStyle.copy(color = colorScheme.onSurfaceVariant),
            kcalStyle = DataNumeralMediumStyle.copy(color = colorScheme.onSurface),
            notesStyle = typography.bodySmall.copy(color = colorScheme.onSurfaceVariant),
            sourceBadgeStyle = typography.labelSmall.copy(color = colorScheme.onSurfaceVariant),
            removeEntryStyle = typography.labelLarge.copy(color = colorScheme.error),
            macroDotStyle = DataNumeralSmallStyle.copy(color = colorScheme.onSurfaceVariant),
            fastSpatialFloatSpec = motionScheme.fastSpatialSpec(),
            fastSpatialIntSizeSpec = motionScheme.fastSpatialSpec(),
            slowSpatialFloatSpec = motionScheme.slowSpatialSpec(),
            defaultSpatialFloatSpec = motionScheme.defaultSpatialSpec(),
            defaultEffectsIntSpec = motionScheme.defaultEffectsSpec(),
            fastEffectsColorSpec = motionScheme.fastEffectsSpec(),
        )
    }
}

internal data class MealSlotVisual(
    val iconPainter: Painter,
    val shape: Shape,
    val containerColor: Color,
    val contentColor: Color,
    val emptyPrompt: String,
)

@Composable
private fun CollapseAllToggleButton(
    allCollapsedProvider: () -> Boolean,
    resources: DiaryRowResources,
    onClick: () -> Unit,
) {
    val allCollapsed = allCollapsedProvider()
    Box(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            text = stringResource(
                if (allCollapsed) R.string.diary_expand_all else R.string.diary_collapse_all,
            ),
            style = resources.collapseAllStyle,
        )
    }
}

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

    if (section.entries.isEmpty()) {
        // Quiet receding outline row for unlogged meals so populated meals lead hierarchy
        Row(
            modifier = modifier
                .fillMaxWidth()
                .clip(DiaryEmptyCardShape)
                .background(resources.surfaceColor)
                .border(1.dp, resources.outlineVariantColor, DiaryEmptyCardShape)
                .clickable(onClick = onAddFoodClick)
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
                BasicText(
                    text = section.mealSlot.displayName,
                    style = resources.emptyTitleStyle,
                    modifier = Modifier.semantics { heading() },
                )
                BasicText(
                    text = visual.emptyPrompt,
                    style = resources.emptyPromptStyle,
                )
            }

            IconButton(
                onClick = onQuickAddClick,
                shapes = IconButtonDefaults.shapes(),
            ) {
                Icon(
                    painter = resources.addPainter,
                    contentDescription = "Add to ${section.mealSlot.displayName}",
                    tint = resources.onSurfaceVariantColor,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        return
    }

    val isExpanded by remember(section.mealSlot.name, isExpandedProvider) {
        computedStateOf { isExpandedProvider() }
    }
    val chevronRotationState = animateFloatAsState(
        targetValue = if (isExpanded) 90f else 0f,
        animationSpec = resources.fastSpatialFloatSpec,
        label = "meal_chevron_${section.mealSlot.name}",
    )
    val headerShape = if (isExpanded) DiaryHeaderExpandedShape else DiaryCardShape

    Column(
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize(animationSpec = resources.fastSpatialIntSizeSpec),
        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
    ) {
        // Collapsible connected meal header with organic 38dp MaterialShape emblem & tonal kcal pill
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(headerShape)
                .background(resources.surfaceContainerHighColor)
                .clickable(onClick = onToggleExpanded)
                .semantics {
                    stateDescription = if (isExpanded) "Expanded" else "Collapsed"
                }
                .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .background(visual.containerColor, visual.shape)
                        .semantics { hideFromAccessibility() },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = visual.iconPainter,
                        contentDescription = null,
                        tint = visual.contentColor,
                        modifier = Modifier.size(20.dp),
                    )
                }

                BasicText(
                    text = section.mealSlot.displayName,
                    style = resources.sectionTitleStyle,
                    maxLines = 1,
                    modifier = Modifier
                        .weight(1f)
                        .semantics { heading() },
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .background(
                                color = resources.surfaceContainerLowestColor,
                                shape = CircleShape,
                            )
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        BasicText(
                            text = section.slotKcalLabel,
                            style = resources.sectionPillStyle,
                            maxLines = 1,
                        )
                    }

                    IconButton(
                        onClick = onQuickAddClick,
                        shapes = IconButtonDefaults.shapes(),
                    ) {
                        Icon(
                            painter = resources.addPainter,
                            contentDescription = "Add to ${section.mealSlot.displayName}",
                            tint = resources.onSurfaceVariantColor,
                            modifier = Modifier.size(20.dp),
                        )
                    }

                    Icon(
                        painter = resources.chevronRightPainter,
                        contentDescription = null,
                        tint = resources.onSurfaceVariantColor,
                        modifier = Modifier
                            .padding(end = 6.dp)
                            .size(18.dp)
                            .graphicsLayer { rotationZ = chevronRotationState.value },
                    )
                }
            }

            // Full-width compact macro + count subrow (aligned under title, never truncates)
            BasicText(
                text = section.metaLabel,
                style = resources.sectionMetaStyle,
                modifier = Modifier.padding(start = 48.dp, end = 12.dp),
            )
        }

        if (isExpanded) {
            val preformattedDisplays = section.entryDisplays
            section.entries.forEachIndexed { index, entry ->
                FoodLogSegmentedRow(
                    entry = entry,
                    display = preformattedDisplays.getOrNull(index),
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

@OptIn(
    ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalLayoutApi::class,
)
@Composable
private fun FoodLogSegmentedRow(
    entry: FoodLogEntry,
    display: DiaryEntryDisplay?,
    isLastInGroup: Boolean,
    isExpandedProvider: () -> Boolean,
    resources: DiaryRowResources,
    onToggleExpanded: () -> Unit,
    onDelete: () -> Unit,
) {
    val isExpanded by remember(entry.id, isExpandedProvider) {
        computedStateOf { isExpandedProvider() }
    }
    val macroColors = resources.macroColors
    val shape = if (isLastInGroup) DiaryRowLastShape else DiaryRowMiddleShape
    val containerColor = if (isExpanded) {
        resources.surfaceContainerColor
    } else {
        resources.surfaceContainerLowColor
    }
    val portionLabel = if (display != null) {
        display.portionLabel
    } else {
        PortionFormatter.formatDiaryPortion(
            grams = entry.grams,
            portionQuantity = entry.portionQuantity,
            portionUnit = entry.portionUnit,
        )
    }
    val kcalLabel = display?.kcalLabel ?: "${entry.kcal.roundToInt()} kcal"

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(containerColor)
            .clickable(onClick = onToggleExpanded)
            .semantics {
                stateDescription = if (isExpanded) "Details shown" else "Details hidden"
            }
            .animateContentSize(animationSpec = resources.fastSpatialIntSizeSpec)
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
                BasicText(
                    text = entry.foodName,
                    style = resources.foodNameStyle,
                )
                if (portionLabel != null) {
                    BasicText(
                        text = portionLabel,
                        style = resources.portionStyle,
                    )
                }
            }

            BasicText(
                text = kcalLabel,
                style = resources.kcalStyle,
            )
        }

        // Conditional composition + animateContentSize avoids per-row AnimatedVisibility Transition overhead at rest.
        if (isExpanded) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    InlineMacroDot(
                        label = "P",
                        grams = entry.proteinG,
                        color = macroColors.protein.color,
                        textStyle = resources.macroDotStyle,
                    )
                    InlineMacroDot(
                        label = "C",
                        grams = entry.carbsG,
                        color = macroColors.carbs.color,
                        textStyle = resources.macroDotStyle,
                    )
                    InlineMacroDot(
                        label = "F",
                        grams = entry.fatG,
                        color = macroColors.fat.color,
                        textStyle = resources.macroDotStyle,
                    )
                }

                if (entry.notes.isNotBlank()) {
                    BasicText(
                        text = entry.notes,
                        style = resources.notesStyle,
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
                        AiSource.BARCODE -> "Barcode"
                        AiSource.LABEL_OCR -> "Label scan"
                        AiSource.MANUAL -> null
                    }
                    if (sourceLabel != null) {
                        Box(
                            modifier = Modifier
                                .background(
                                    color = resources.surfaceContainerHighColor,
                                    shape = CircleShape,
                                )
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                        ) {
                            BasicText(
                                text = sourceLabel,
                                style = resources.sourceBadgeStyle,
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
                            tint = resources.errorColor,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        BasicText(
                            text = resources.removeEntryText,
                            style = resources.removeEntryStyle,
                        )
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
    textStyle: TextStyle,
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
        BasicText(
            text = "$label ${formatInputNumber(grams)}g",
            style = textStyle,
        )
    }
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
        loggedDaySummaries = linkedMapOf(
            selected.toString() to LoggedDaySummary(
                dateIso = selected.toString(),
                totalKcal = allEntries.sumOf { it.kcal },
                entryCount = allEntries.size,
            ),
            today.minusDays(1).toString() to LoggedDaySummary(
                dateIso = today.minusDays(1).toString(),
                totalKcal = 1940.0,
                entryCount = 6,
            ),
            today.minusDays(2).toString() to LoggedDaySummary(
                dateIso = today.minusDays(2).toString(),
                totalKcal = 2055.0,
                entryCount = 8,
            ),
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

@Preview(name = "Phone Over Goal Light", widthDp = 412, heightDp = 915, showBackground = true)
@Composable
private fun DiaryScreenOverGoalLightPreview() {
    KcalioTheme(darkTheme = false, dynamicColor = false) {
        DiaryScreenPreviewHarness(
            uiState = sampleDiaryUiState(isToday = true).copy(
                activeGoal = ActiveGoal(
                    effectiveDateIso = "2026-12-28",
                    goalMode = GoalMode.TIMEFRAME_PLAN,
                    goalDirection = GoalDirection.LOSE,
                    kcalTarget = 1309,
                    proteinTargetG = 113,
                    carbsTargetG = 127,
                    fatTargetG = 39,
                ),
            ),
        )
    }
}

@Preview(name = "Phone Over Goal Dark", widthDp = 412, heightDp = 915, showBackground = true)
@Composable
private fun DiaryScreenOverGoalDarkPreview() {
    KcalioTheme(darkTheme = true, dynamicColor = false) {
        DiaryScreenPreviewHarness(
            uiState = sampleDiaryUiState(isToday = true).copy(
                activeGoal = ActiveGoal(
                    effectiveDateIso = "2026-12-28",
                    goalMode = GoalMode.TIMEFRAME_PLAN,
                    goalDirection = GoalDirection.LOSE,
                    kcalTarget = 1309,
                    proteinTargetG = 113,
                    carbsTargetG = 127,
                    fatTargetG = 39,
                ),
            ),
        )
    }
}

@Preview(name = "Medium Single Pane Light", widthDp = 680, heightDp = 960, showBackground = true)
@Composable
private fun DiaryScreenMediumLightPreview() {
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

@Preview(name = "Phone No Goal Light", widthDp = 412, heightDp = 915, showBackground = true)
@Composable
private fun DiaryScreenNoGoalLightPreview() {
    KcalioTheme(darkTheme = false, dynamicColor = false) {
        DiaryScreenPreviewHarness(
            uiState = sampleDiaryUiState(isToday = true, empty = true).copy(activeGoal = null),
        )
    }
}

@Preview(name = "Phone With Bottom Nav Light", widthDp = 412, heightDp = 915, showBackground = true)
@Composable
private fun DiaryScreenWithBottomNavLightPreview() {
    KcalioTheme(darkTheme = false, dynamicColor = false) {
        AppNavigationShell(
            isTopLevelRoute = true,
            currentTopLevelRoute = Route.Diary,
            onSelectTopLevel = {},
        ) {
            DiaryScreenPreviewHarness(
                uiState = sampleDiaryUiState(isToday = true),
                hasBottomNavigationBar = LocalHasBottomNavigationBar.current,
            )
        }
    }
}

@Preview(name = "Phone With Bottom Nav Dark", widthDp = 412, heightDp = 915, showBackground = true)
@Composable
private fun DiaryScreenWithBottomNavDarkPreview() {
    KcalioTheme(darkTheme = true, dynamicColor = false) {
        AppNavigationShell(
            isTopLevelRoute = true,
            currentTopLevelRoute = Route.Diary,
            onSelectTopLevel = {},
        ) {
            DiaryScreenPreviewHarness(
                uiState = sampleDiaryUiState(isToday = true),
                hasBottomNavigationBar = LocalHasBottomNavigationBar.current,
            )
        }
    }
}

@Composable
private fun DiaryScreenPreviewHarness(
    uiState: DiaryUiState,
    hasBottomNavigationBar: Boolean = false,
) {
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
        hasBottomNavigationBar = hasBottomNavigationBar,
    )
}
