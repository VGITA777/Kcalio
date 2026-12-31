package com.kcalio.app.ui.navigation

import android.content.Context
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.ui.NavDisplay
import com.kcalio.app.BuildConfig
import com.kcalio.app.data.ai.GeminiNanoClient
import com.kcalio.app.data.ai.NetworkMonitor
import com.kcalio.app.di.AppDependencies
import com.kcalio.app.domain.model.MealSlot
import com.kcalio.app.domain.model.NutritionLabelDraftResult
import com.kcalio.app.domain.model.ScannerLaunchMode
import com.kcalio.app.domain.model.ScannerMode
import com.kcalio.app.domain.model.StatisticsFocusSection
import com.kcalio.app.ui.ai.AiEstimatorScreen
import com.kcalio.app.ui.ai.AiEstimatorViewModel
import com.kcalio.app.ui.barcode.BarcodeScannerScreen
import com.kcalio.app.ui.barcode.BarcodeScannerViewModel
import com.kcalio.app.ui.catalog.CatalogSearchScreen
import com.kcalio.app.ui.catalog.CatalogViewModel
import com.kcalio.app.ui.catalog.ProvideCatalogRowResources
import com.kcalio.app.ui.diary.DiaryScreen
import com.kcalio.app.ui.diary.DiaryViewModel
import com.kcalio.app.ui.diary.ProvideDiaryRowResources
import com.kcalio.app.ui.settings.PrivacyPolicyScreen
import com.kcalio.app.ui.settings.SettingsCategory
import com.kcalio.app.ui.settings.SettingsScreen
import com.kcalio.app.ui.settings.SettingsViewModel
import com.kcalio.app.ui.settings.TermsOfUseScreen
import com.kcalio.app.ui.statistics.ProvideStatisticsScreenResources
import com.kcalio.app.ui.statistics.StatisticsScreen
import com.kcalio.app.ui.statistics.StatisticsViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.serialization.json.Json
import java.time.LocalDate
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private val NavMotionScheme: MotionScheme = MotionScheme.standard()

private val NavOcrDraftJson = Json {
    ignoreUnknownKeys = true
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AppNavDisplay(
    dependencies: AppDependencies,
    databaseGeneration: Long = 0L,
    geminiNanoClient: GeminiNanoClient = dependencies.geminiNanoClient,
    networkMonitor: NetworkMonitor = dependencies.networkMonitor,
    consumePendingRestoreMessage: () -> String? = { null },
) {
    val layoutDirection = LocalLayoutDirection.current

    // Hoist shared screen row resources above NavDisplay so painters, MaterialShapes,
    // TextStyles, and SpanStyles survive across Diary <-> Stats <-> Catalog <-> Settings hops.
    ProvideDiaryRowResources {
        ProvideStatisticsScreenResources {
            ProvideCatalogRowResources {
                key(databaseGeneration) {
                val navigationState = rememberAppNavigationState(
                    startRoute = Route.Diary,
                    databaseGeneration = databaseGeneration,
                    initialSeedRoutes = if (databaseGeneration > 0L) {
                        mapOf(Route.Diary to listOf(Route.Diary, Route.Settings))
                    } else {
                        emptyMap()
                    },
                )
                val navigator = remember(navigationState) {
                    AppNavigator(navigationState)
                }
                var initialSettingsCategory by remember(databaseGeneration) {
                    mutableStateOf(
                        if (databaseGeneration > 0L) {
                            SettingsCategory.DATA_AND_BACKUP
                        } else {
                            null
                        },
                    )
                }
                var pendingDiaryDateIso by rememberSaveable(databaseGeneration) {
                    mutableStateOf<String?>(null)
                }
                var pendingStatsFocusSection by rememberSaveable(databaseGeneration) {
                    mutableStateOf<StatisticsFocusSection?>(null)
                }
                var pendingCustomFoodOcrDraftJson by rememberSaveable(databaseGeneration) {
                    mutableStateOf<String?>(null)
                }
                var pendingScannedFoodSnackbar by rememberSaveable(databaseGeneration) {
                    mutableStateOf<String?>(null)
                }
                val pendingCustomFoodOcrDraft = remember(pendingCustomFoodOcrDraftJson) {
                    pendingCustomFoodOcrDraftJson?.let { raw ->
                        runCatching {
                            NavOcrDraftJson.decodeFromString(
                                NutritionLabelDraftResult.serializer(),
                                raw,
                            )
                        }.getOrNull()
                    }
                }
                val navigateToDiaryDate: (String) -> Unit = { dateIso ->
                    pendingDiaryDateIso = dateIso
                    navigator.selectTopLevel(Route.Diary)
                    while (!navigator.isTopLevelRoute) {
                        if (!navigator.popSafely()) break
                    }
                }
                val appContext = LocalContext.current.applicationContext
                val focusManager = LocalFocusManager.current
                val keyboardController = LocalSoftwareKeyboardController.current
                val destinations = TopLevelDestination.entries
                val initialPage = remember(databaseGeneration) {
                    TopLevelDestination.indexOf(navigationState.topLevelRoute)
                }
                val pagerState = rememberPagerState(
                    initialPage = initialPage,
                    pageCount = { destinations.size },
                )
                val activeTopLevelIndex = TopLevelDestination.indexOf(navigationState.topLevelRoute)
                val isTopLevelRoute = navigator.isTopLevelRoute
                val pagerSpatialSpec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()

                // Keep pager in sync when navigation state changes programmatically (tab tap, back, cross-tab jump).
                LaunchedEffect(activeTopLevelIndex, isTopLevelRoute) {
                    if (pagerState.currentPage != activeTopLevelIndex ||
                        pagerState.currentPageOffsetFraction != 0f
                    ) {
                        if (isTopLevelRoute) {
                            pagerState.animateScrollToPage(
                                page = activeTopLevelIndex,
                                animationSpec = pagerSpatialSpec,
                            )
                        } else {
                            pagerState.requestScrollToPage(activeTopLevelIndex)
                        }
                    }
                }

                // Keep navigation state in sync when a user swipe or interrupted scroll settles on a tab.
                LaunchedEffect(pagerState, navigator) {
                    snapshotFlow { if (pagerState.isScrollInProgress) -1 else pagerState.settledPage }
                        .distinctUntilChanged()
                        .collect { settledPage ->
                            if (settledPage >= 0) {
                                val settledRoute = TopLevelDestination.fromIndex(settledPage).route
                                if (navigationState.topLevelRoute != settledRoute) {
                                    focusManager.clearFocus(force = true)
                                    keyboardController?.hide()
                                    navigator.selectTopLevel(settledRoute)
                                }
                            }
                        }
                }

                val pagerPositionProvider: () -> Float = remember(pagerState) {
                    { pagerState.currentPage + pagerState.currentPageOffsetFraction }
                }

                AppNavigationShell(
                    isTopLevelRoute = isTopLevelRoute,
                    currentTopLevelRoute = navigationState.topLevelRoute,
                    onSelectTopLevel = { route ->
                        if (route != navigationState.topLevelRoute) {
                            focusManager.clearFocus(force = true)
                            keyboardController?.hide()
                        }
                        navigator.selectTopLevel(route)
                    },
                    pagerPositionProvider = pagerPositionProvider,
                ) {
                    val decoratedNavigation = navigationState.toDecoratedNavigationEntries(
                        databaseGeneration = databaseGeneration,
                        entryProvider = entryProvider {
                            entry<Route.Diary>(metadata = TopLevelEntryMetadata) {
                                DiaryRoute(
                                    dependencies = dependencies,
                                    hasBottomNavigationBar = LocalHasBottomNavigationBar.current,
                                    reselectEvents = navigator.reselectEvents,
                                    pendingDiaryDateIso = pendingDiaryDateIso,
                                    onConsumePendingDiaryDate = { pendingDiaryDateIso = null },
                                    onOpenCatalog = { dateIso, mealSlot ->
                                        navigator.pushDistinct(
                                            Route.Catalog(
                                                targetDateIso = dateIso,
                                                initialMealSlotName = mealSlot?.name,
                                            ),
                                        )
                                    },
                                    onOpenAiEstimator = { dateIso, mealSlot ->
                                        navigator.pushDistinct(
                                            Route.AiEstimator(
                                                targetDateIso = dateIso,
                                                initialMealSlotName = mealSlot?.name,
                                            ),
                                        )
                                    },
                                    onOpenBarcodeScanner = { dateIso, mealSlot ->
                                        navigator.pushDistinct(
                                            Route.BarcodeScanner(
                                                targetDateIso = dateIso,
                                                initialMealSlotName = mealSlot?.name,
                                                initialModeName = ScannerMode.BARCODE.name,
                                                launchModeName = ScannerLaunchMode.LOG_FOOD.name,
                                            ),
                                        )
                                    },
                                    onOpenLabelScannerForCustomFood = {
                                        navigator.pushDistinct(
                                            Route.BarcodeScanner(
                                                initialModeName = ScannerMode.NUTRITION_LABEL.name,
                                                launchModeName = ScannerLaunchMode.RETURN_NUTRITION_LABEL.name,
                                            ),
                                        )
                                    },
                                    pendingCustomFoodOcrDraft = pendingCustomFoodOcrDraft,
                                    onConsumePendingCustomFoodOcrDraft = {
                                        pendingCustomFoodOcrDraftJson = null
                                    },
                                    externalSnackbarMessage = pendingScannedFoodSnackbar,
                                    onConsumeExternalSnackbarMessage = {
                                        pendingScannedFoodSnackbar = null
                                    },
                                    onOpenSettings = {
                                        initialSettingsCategory = null
                                        navigator.pushDistinct(Route.Settings)
                                    },
                                    onOpenStatistics = { focus ->
                                        pendingStatsFocusSection = focus
                                        navigator.selectTopLevel(Route.Statistics)
                                    },
                                )
                            }

                            entry<Route.Statistics>(metadata = TopLevelEntryMetadata) {
                                StatisticsRoute(
                                    dependencies = dependencies,
                                    hasBottomNavigationBar = LocalHasBottomNavigationBar.current,
                                    reselectEvents = navigator.reselectEvents,
                                    focusSection = pendingStatsFocusSection,
                                    onConsumeFocusSection = { pendingStatsFocusSection = null },
                                    onOpenDiaryDate = navigateToDiaryDate,
                                    onOpenLogWeight = navigateToDiaryDate,
                                    onOpenSettings = {
                                        initialSettingsCategory = null
                                        navigator.pushDistinct(Route.Settings)
                                    },
                                )
                            }

                            entry<Route.Foods>(metadata = TopLevelEntryMetadata) {
                                CatalogRoute(
                                    targetDateIso = null,
                                    initialMealSlotName = null,
                                    dependencies = dependencies,
                                    isTopLevelTab = true,
                                    hasBottomNavigationBar = LocalHasBottomNavigationBar.current,
                                    reselectEvents = navigator.reselectEvents,
                                    onNavigateBack = {},
                                    onOpenSettings = {
                                        initialSettingsCategory = null
                                        navigator.pushDistinct(Route.Settings)
                                    },
                                    onOpenBarcodeScanner = {
                                        navigator.pushDistinct(
                                            Route.BarcodeScanner(
                                                targetDateIso = null,
                                                initialMealSlotName = null,
                                                initialModeName = ScannerMode.BARCODE.name,
                                                launchModeName = ScannerLaunchMode.LOG_FOOD.name,
                                            ),
                                        )
                                    },
                                    onOpenLabelScannerForCustomFood = {
                                        navigator.pushDistinct(
                                            Route.BarcodeScanner(
                                                initialModeName = ScannerMode.NUTRITION_LABEL.name,
                                                launchModeName = ScannerLaunchMode.RETURN_NUTRITION_LABEL.name,
                                            ),
                                        )
                                    },
                                    pendingCustomFoodOcrDraft = pendingCustomFoodOcrDraft,
                                    onConsumePendingCustomFoodOcrDraft = {
                                        pendingCustomFoodOcrDraftJson = null
                                    },
                                    externalSnackbarMessage = pendingScannedFoodSnackbar,
                                    onConsumeExternalSnackbarMessage = {
                                        pendingScannedFoodSnackbar = null
                                    },
                                )
                            }

                            entry<Route.Catalog> { route ->
                                CatalogRoute(
                                    targetDateIso = route.targetDateIso,
                                    initialMealSlotName = route.initialMealSlotName,
                                    dependencies = dependencies,
                                    isTopLevelTab = false,
                                    hasBottomNavigationBar = false,
                                    reselectEvents = null,
                                    onNavigateBack = { navigator.popSafely(route) },
                                    onOpenSettings = null,
                                    onOpenBarcodeScanner = {
                                        navigator.pushDistinct(
                                            Route.BarcodeScanner(
                                                targetDateIso = route.targetDateIso,
                                                initialMealSlotName = route.initialMealSlotName,
                                                initialModeName = ScannerMode.BARCODE.name,
                                                launchModeName = ScannerLaunchMode.LOG_FOOD.name,
                                            ),
                                        )
                                    },
                                    onOpenLabelScannerForCustomFood = {
                                        navigator.pushDistinct(
                                            Route.BarcodeScanner(
                                                initialModeName = ScannerMode.NUTRITION_LABEL.name,
                                                launchModeName = ScannerLaunchMode.RETURN_NUTRITION_LABEL.name,
                                            ),
                                        )
                                    },
                                    pendingCustomFoodOcrDraft = pendingCustomFoodOcrDraft,
                                    onConsumePendingCustomFoodOcrDraft = {
                                        pendingCustomFoodOcrDraftJson = null
                                    },
                                    externalSnackbarMessage = pendingScannedFoodSnackbar,
                                    onConsumeExternalSnackbarMessage = {
                                        pendingScannedFoodSnackbar = null
                                    },
                                )
                            }

                            entry<Route.AiEstimator>(
                                metadata = NavDisplay.transitionSpec {
                                    AppTransitions.modalForward(NavMotionScheme)
                                } + NavDisplay.popTransitionSpec {
                                    AppTransitions.modalPop(NavMotionScheme)
                                } + NavDisplay.predictivePopTransitionSpec { swipeEdge ->
                                    AppTransitions.predictivePop(NavMotionScheme, layoutDirection, swipeEdge)
                                },
                            ) { route ->
                                AiEstimatorRoute(
                                    route = route,
                                    dependencies = dependencies,
                                    appContext = appContext,
                                    geminiNanoClient = geminiNanoClient,
                                    networkMonitor = networkMonitor,
                                    onNavigateBack = { navigator.popSafely(route) },
                                    onOpenSettings = {
                                        initialSettingsCategory = SettingsCategory.AI_ESTIMATOR
                                        navigator.pushDistinct(Route.Settings)
                                    },
                                )
                            }

                            entry<Route.BarcodeScanner>(
                                metadata = NavDisplay.transitionSpec {
                                    AppTransitions.modalForward(NavMotionScheme)
                                } + NavDisplay.popTransitionSpec {
                                    AppTransitions.modalPop(NavMotionScheme)
                                } + NavDisplay.predictivePopTransitionSpec { swipeEdge ->
                                    AppTransitions.predictivePop(NavMotionScheme, layoutDirection, swipeEdge)
                                },
                            ) { route ->
                                BarcodeScannerRoute(
                                    route = route,
                                    dependencies = dependencies,
                                    appContext = appContext,
                                    onNavigateBack = { navigator.popSafely(route) },
                                    onOpenSettings = {
                                        initialSettingsCategory = SettingsCategory.BARCODE_AND_OCR
                                        navigator.pushDistinct(Route.Settings)
                                    },
                                    onFoodLogged = { foodName, kcal ->
                                        pendingScannedFoodSnackbar =
                                            "Logged $foodName (${kcal.roundToInt()} kcal)"
                                        navigator.popSafely(route)
                                    },
                                    onApplyNutritionLabelResult = { draft ->
                                        pendingCustomFoodOcrDraftJson = NavOcrDraftJson.encodeToString(
                                            NutritionLabelDraftResult.serializer(),
                                            draft,
                                        )
                                        navigator.popSafely(route)
                                    },
                                )
                            }

                            entry<Route.Settings> {
                                SettingsRoute(
                                    databaseGeneration = databaseGeneration,
                                    dependencies = dependencies,
                                    geminiNanoClient = geminiNanoClient,
                                    consumePendingRestoreMessage = consumePendingRestoreMessage,
                                    initialCategory = initialSettingsCategory,
                                    onNavigateBack = { navigator.popSafely(Route.Settings) },
                                    onOpenPrivacyPolicy = {
                                        navigator.pushDistinct(Route.PrivacyPolicy)
                                    },
                                    onOpenTermsOfUse = {
                                        navigator.pushDistinct(Route.TermsOfUse)
                                    },
                                )
                            }

                            entry<Route.PrivacyPolicy> {
                                PrivacyPolicyScreen(
                                    onNavigateBack = { navigator.popSafely(Route.PrivacyPolicy) },
                                    onOpenTermsOfUse = {
                                        navigator.pushDistinct(Route.TermsOfUse)
                                    },
                                )
                            }

                            entry<Route.TermsOfUse> {
                                TermsOfUseScreen(
                                    onNavigateBack = { navigator.popSafely(Route.TermsOfUse) },
                                    onOpenPrivacyPolicy = {
                                        navigator.pushDistinct(Route.PrivacyPolicy)
                                    },
                                )
                            }
                        },
                    )

                    val currentRootEntriesByRoute by rememberUpdatedState(
                        decoratedNavigation.rootEntriesByTopLevel,
                    )
                    val canGoBackToStartRoute = navigationState.topLevelRoute != navigationState.startRoute
                    val currentCanGoBackToStartRoute by rememberUpdatedState(canGoBackToStartRoute)
                    val topLevelPagerSceneStrategy = remember(pagerState, navigator) {
                        TopLevelPagerSceneStrategy(
                            pagerState = pagerState,
                            rootEntriesByRouteProvider = { currentRootEntriesByRoute },
                            canGoBackToStartRouteProvider = { currentCanGoBackToStartRoute },
                            onGoBackToStartRoute = { navigator.goBack() },
                        )
                    }

                    NavDisplay(
                        entries = decoratedNavigation.activeEntries,
                        onBack = { navigator.goBack() },
                        sceneStrategies = listOf(topLevelPagerSceneStrategy),
                        transitionSpec = {
                            if (initialState.isTopLevelScene() && targetState.isTopLevelScene()) {
                                AppTransitions.topLevelSwitch(NavMotionScheme)
                            } else {
                                AppTransitions.forwardHierarchy(NavMotionScheme, layoutDirection)
                            }
                        },
                        popTransitionSpec = {
                            if (initialState.isTopLevelScene() && targetState.isTopLevelScene()) {
                                AppTransitions.topLevelSwitch(NavMotionScheme)
                            } else {
                                AppTransitions.popHierarchy(NavMotionScheme, layoutDirection)
                            }
                        },
                        predictivePopTransitionSpec = { swipeEdge ->
                            AppTransitions.predictivePop(NavMotionScheme, layoutDirection, swipeEdge)
                        },
                    )
                }
            }
        }
    }
}
}

@Composable
private fun DiaryRoute(
    dependencies: AppDependencies,
    hasBottomNavigationBar: Boolean,
    reselectEvents: Flow<Route>,
    pendingDiaryDateIso: String?,
    onConsumePendingDiaryDate: () -> Unit,
    onOpenCatalog: (dateIso: String, mealSlot: MealSlot?) -> Unit,
    onOpenAiEstimator: (dateIso: String, mealSlot: MealSlot?) -> Unit,
    onOpenBarcodeScanner: (dateIso: String, mealSlot: MealSlot?) -> Unit,
    onOpenLabelScannerForCustomFood: () -> Unit,
    pendingCustomFoodOcrDraft: NutritionLabelDraftResult?,
    onConsumePendingCustomFoodOcrDraft: () -> Unit,
    externalSnackbarMessage: String?,
    onConsumeExternalSnackbarMessage: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenStatistics: (StatisticsFocusSection) -> Unit,
) {
    val factory = remember(dependencies) {
        DiaryViewModel.factory(
            diaryRepository = dependencies.diaryRepository,
            customFoodRepository = dependencies.customFoodRepository,
            goalRepository = dependencies.goalRepository,
            weightRepository = dependencies.weightRepository,
            userPreferencesStore = dependencies.userPreferencesStore,
            saveGoalPlanUseCase = dependencies.saveGoalPlanUseCase,
            onDeviceNanoSupported = BuildConfig.ENABLE_ON_DEVICE_NANO,
        )
    }
    val diaryViewModel: DiaryViewModel = viewModel(factory = factory)
    DiaryRouteContent(
        diaryViewModel = diaryViewModel,
        hasBottomNavigationBar = hasBottomNavigationBar,
        reselectEvents = reselectEvents,
        pendingDiaryDateIso = pendingDiaryDateIso,
        onConsumePendingDiaryDate = onConsumePendingDiaryDate,
        onOpenCatalog = onOpenCatalog,
        onOpenAiEstimator = onOpenAiEstimator,
        onOpenBarcodeScanner = onOpenBarcodeScanner,
        onOpenLabelScannerForCustomFood = onOpenLabelScannerForCustomFood,
        pendingCustomFoodOcrDraft = pendingCustomFoodOcrDraft,
        onConsumePendingCustomFoodOcrDraft = onConsumePendingCustomFoodOcrDraft,
        externalSnackbarMessage = externalSnackbarMessage,
        onConsumeExternalSnackbarMessage = onConsumeExternalSnackbarMessage,
        onOpenSettings = onOpenSettings,
        onOpenStatistics = onOpenStatistics,
    )
}

@Composable
private fun DiaryRouteContent(
    diaryViewModel: DiaryViewModel,
    hasBottomNavigationBar: Boolean,
    reselectEvents: Flow<Route>,
    pendingDiaryDateIso: String?,
    onConsumePendingDiaryDate: () -> Unit,
    onOpenCatalog: (dateIso: String, mealSlot: MealSlot?) -> Unit,
    onOpenAiEstimator: (dateIso: String, mealSlot: MealSlot?) -> Unit,
    onOpenBarcodeScanner: (dateIso: String, mealSlot: MealSlot?) -> Unit,
    onOpenLabelScannerForCustomFood: () -> Unit,
    pendingCustomFoodOcrDraft: NutritionLabelDraftResult?,
    onConsumePendingCustomFoodOcrDraft: () -> Unit,
    externalSnackbarMessage: String?,
    onConsumeExternalSnackbarMessage: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenStatistics: (StatisticsFocusSection) -> Unit,
) {
    val uiState by diaryViewModel.uiState.collectAsState()

    if (pendingDiaryDateIso != null) {
        SideEffect(pendingDiaryDateIso) {
            val targetDate = runCatching { LocalDate.parse(pendingDiaryDateIso) }.getOrNull()
            if (targetDate != null) {
                diaryViewModel.selectDate(targetDate)
            }
            onConsumePendingDiaryDate()
        }
    }

    DiaryScreen(
        uiState = uiState,
        onPreviousDay = diaryViewModel::previousDay,
        onNextDay = diaryViewModel::nextDay,
        onGoToToday = diaryViewModel::goToToday,
        onUpdateCustomFoodSearchQuery = diaryViewModel::updateCustomFoodSearchQuery,
        onLogQuickAdd = diaryViewModel::logQuickAdd,
        onLogCustomFood = diaryViewModel::logCustomFood,
        onToggleCustomFoodFavorite = diaryViewModel::toggleCustomFoodFavorite,
        onSoftDeleteCustomFood = diaryViewModel::softDeleteCustomFood,
        onHardDeleteCustomFood = diaryViewModel::hardDeleteCustomFood,
        onSoftDeleteFoodLog = diaryViewModel::softDeleteFoodLog,
        onUndoSoftDeleteFoodLog = diaryViewModel::undoSoftDeleteFoodLog,
        onConsumeSnackbarEvent = diaryViewModel::consumeSnackbarEvent,
        onCreateCustomFoodWithPortions = { name, brand, kcal, protein, carbs, fat, portions ->
            diaryViewModel.createCustomFood(
                name = name,
                brand = brand,
                kcalPer100g = kcal,
                proteinPer100g = protein,
                carbsPer100g = carbs,
                fatPer100g = fat,
                portions = portions,
            )
        },
        onUpdateCustomFoodWithPortions = diaryViewModel::updateCustomFood,
        onOpenCatalog = onOpenCatalog,
        onOpenAiEstimator = onOpenAiEstimator,
        onOpenSettings = onOpenSettings,
        onCopyYesterday = diaryViewModel::copyYesterdayLogs,
        onUpsertWeight = diaryViewModel::upsertWeight,
        onSoftDeleteWeight = diaryViewModel::softDeleteWeight,
        onSaveGoalPlan = diaryViewModel::saveGoalPlan,
        onSelectDate = diaryViewModel::selectDate,
        hasBottomNavigationBar = hasBottomNavigationBar,
        reselectEvents = reselectEvents,
        onOpenStatistics = onOpenStatistics,
        onOpenBarcodeScanner = onOpenBarcodeScanner,
        onOpenLabelScannerForCustomFood = onOpenLabelScannerForCustomFood,
        pendingCustomFoodOcrDraft = pendingCustomFoodOcrDraft,
        onConsumePendingCustomFoodOcrDraft = onConsumePendingCustomFoodOcrDraft,
        externalSnackbarMessage = externalSnackbarMessage,
        onConsumeExternalSnackbarMessage = onConsumeExternalSnackbarMessage,
    )
}

@Composable
private fun StatisticsRoute(
    dependencies: AppDependencies,
    hasBottomNavigationBar: Boolean,
    reselectEvents: Flow<Route>,
    focusSection: StatisticsFocusSection?,
    onConsumeFocusSection: () -> Unit,
    onOpenDiaryDate: (String) -> Unit,
    onOpenLogWeight: (String) -> Unit,
    onOpenSettings: () -> Unit,
) {
    val factory = remember(dependencies) {
        StatisticsViewModel.factory(
            diaryRepository = dependencies.diaryRepository,
            goalRepository = dependencies.goalRepository,
            weightRepository = dependencies.weightRepository,
            calculateStatisticsSnapshotUseCase = dependencies.calculateStatisticsSnapshotUseCase,
        )
    }
    val statisticsViewModel: StatisticsViewModel = viewModel(factory = factory)
    val uiState by statisticsViewModel.uiState.collectAsStateWithLifecycle()

    StatisticsScreen(
        uiState = uiState,
        onSelectTimeframe = statisticsViewModel::selectTimeframe,
        onPreviousWindow = statisticsViewModel::previousWindow,
        onNextWindow = statisticsViewModel::nextWindow,
        onResetToCurrentWindow = statisticsViewModel::resetToCurrentWindow,
        onOpenDiaryDate = onOpenDiaryDate,
        onOpenSettings = onOpenSettings,
        onOpenLogWeight = onOpenLogWeight,
        hasBottomNavigationBar = hasBottomNavigationBar,
        reselectEvents = reselectEvents,
        focusSection = focusSection,
        onConsumeFocusSection = onConsumeFocusSection,
    )
}

@Composable
private fun CatalogRoute(
    targetDateIso: String?,
    initialMealSlotName: String?,
    dependencies: AppDependencies,
    isTopLevelTab: Boolean,
    hasBottomNavigationBar: Boolean,
    reselectEvents: Flow<Route>?,
    onNavigateBack: () -> Unit,
    onOpenSettings: (() -> Unit)?,
    onOpenBarcodeScanner: () -> Unit,
    onOpenLabelScannerForCustomFood: () -> Unit,
    pendingCustomFoodOcrDraft: NutritionLabelDraftResult?,
    onConsumePendingCustomFoodOcrDraft: () -> Unit,
    externalSnackbarMessage: String?,
    onConsumeExternalSnackbarMessage: () -> Unit,
) {
    val factory = remember(dependencies, targetDateIso, initialMealSlotName) {
        CatalogViewModel.factory(
            foodCatalogRepository = dependencies.foodCatalogRepository,
            customFoodRepository = dependencies.customFoodRepository,
            diaryRepository = dependencies.diaryRepository,
            targetDateIso = targetDateIso,
            initialMealSlotName = initialMealSlotName,
        )
    }
    val catalogViewModel: CatalogViewModel = viewModel(factory = factory)
    val uiState by catalogViewModel.uiState.collectAsState()

    CatalogSearchScreen(
        uiState = uiState,
        onNavigateBack = onNavigateBack,
        onQueryChange = catalogViewModel::updateQuery,
        onSelectFilter = catalogViewModel::selectFilter,
        onSelectItem = catalogViewModel::selectItem,
        onToggleFavorite = catalogViewModel::toggleFavorite,
        onLogFood = catalogViewModel::logFood,
        onCreateCustomFood = { name, brand, kcal, protein, carbs, fat, portions ->
            catalogViewModel.createCustomFood(
                name = name,
                brand = brand,
                kcalPer100g = kcal,
                proteinPer100g = protein,
                carbsPer100g = carbs,
                fatPer100g = fat,
                portions = portions,
            )
        },
        onUpdateCustomFood = catalogViewModel::updateCustomFood,
        onSoftDeleteCustomFood = catalogViewModel::softDeleteCustomFood,
        onHardDeleteCustomFood = catalogViewModel::hardDeleteCustomFood,
        onConsumeSnackbarEvent = catalogViewModel::consumeSnackbarEvent,
        isTopLevelTab = isTopLevelTab,
        hasBottomNavigationBar = hasBottomNavigationBar,
        reselectEvents = reselectEvents,
        onOpenSettings = onOpenSettings,
        onOpenBarcodeScanner = onOpenBarcodeScanner,
        onOpenLabelScannerForCustomFood = onOpenLabelScannerForCustomFood,
        pendingCustomFoodOcrDraft = pendingCustomFoodOcrDraft,
        onConsumePendingCustomFoodOcrDraft = onConsumePendingCustomFoodOcrDraft,
        externalSnackbarMessage = externalSnackbarMessage,
        onConsumeExternalSnackbarMessage = onConsumeExternalSnackbarMessage,
    )
}

@Composable
private fun BarcodeScannerRoute(
    route: Route.BarcodeScanner,
    dependencies: AppDependencies,
    appContext: Context,
    onNavigateBack: () -> Unit,
    onOpenSettings: () -> Unit,
    onFoodLogged: (foodName: String, kcal: Double) -> Unit,
    onApplyNutritionLabelResult: (NutritionLabelDraftResult) -> Unit,
) {
    val factory = remember(
        dependencies,
        route.targetDateIso,
        route.initialMealSlotName,
        route.initialModeName,
        route.launchModeName,
        appContext,
    ) {
        BarcodeScannerViewModel.factory(
            lookupBarcodeUseCase = dependencies.lookupBarcodeUseCase,
            saveAndLogBarcodeFoodUseCase = dependencies.saveAndLogBarcodeFoodUseCase,
            enhanceNutritionLabelWithAiUseCase = dependencies.enhanceNutritionLabelWithAiUseCase,
            ocrModelManager = dependencies.ocrModelManager,
            nutritionLabelOcrEngine = dependencies.nutritionLabelOcrEngine,
            barcodeRepository = dependencies.barcodeRepository,
            userPreferencesStore = dependencies.userPreferencesStore,
            targetDateIso = route.targetDateIso,
            initialMealSlotName = route.initialMealSlotName,
            initialModeName = route.initialModeName,
            launchModeName = route.launchModeName,
            appContext = appContext,
            onDeviceNanoSupported = BuildConfig.ENABLE_ON_DEVICE_NANO,
        )
    }
    val viewModel: BarcodeScannerViewModel = viewModel(factory = factory)

    BarcodeScannerScreen(
        viewModel = viewModel,
        onNavigateBack = onNavigateBack,
        onOpenSettings = onOpenSettings,
        onFoodLogged = onFoodLogged,
        onApplyNutritionLabelResult = onApplyNutritionLabelResult,
    )
}

@Composable
private fun AiEstimatorRoute(
    route: Route.AiEstimator,
    dependencies: AppDependencies,
    appContext: Context,
    geminiNanoClient: GeminiNanoClient,
    networkMonitor: NetworkMonitor,
    onNavigateBack: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val factory = remember(
        dependencies,
        route.targetDateIso,
        route.initialMealSlotName,
        appContext,
        geminiNanoClient,
        networkMonitor,
    ) {
        AiEstimatorViewModel.factory(
            apiKeyStore = dependencies.apiKeyStore,
            userPreferencesStore = dependencies.userPreferencesStore,
            estimateMealWithByokUseCase = dependencies.estimateMealWithByokUseCase,
            reconcileAiItemsWithCatalogUseCase = dependencies.reconcileAiItemsWithCatalogUseCase,
            confirmAiMealLogUseCase = dependencies.confirmAiMealLogUseCase,
            targetDateIso = route.targetDateIso,
            initialMealSlotName = route.initialMealSlotName,
            appContext = appContext,
            estimateMealWithRoutingUseCase = dependencies.estimateMealWithRoutingUseCase,
            geminiNanoClient = geminiNanoClient,
            networkMonitor = networkMonitor,
            onDeviceNanoSupported = BuildConfig.ENABLE_ON_DEVICE_NANO,
        )
    }
    val aiEstimatorViewModel: AiEstimatorViewModel = viewModel(factory = factory)
    val uiState by aiEstimatorViewModel.uiState.collectAsState()

    AiEstimatorScreen(
        uiState = uiState,
        onNavigateBack = onNavigateBack,
        onOpenSettings = onOpenSettings,
        onPromptTextChange = aiEstimatorViewModel::updatePromptText,
        onSelectMealSlot = aiEstimatorViewModel::selectMealSlot,
        onPhotoPicked = aiEstimatorViewModel::onPhotoPicked,
        onPrepareCameraCapture = aiEstimatorViewModel::prepareCameraCapture,
        onCameraCaptureResult = aiEstimatorViewModel::onCameraCaptureResult,
        onRemoveAttachedImage = aiEstimatorViewModel::removeAttachedImage,
        onEstimateMeal = aiEstimatorViewModel::estimateMeal,
        onOpenReviewSheet = aiEstimatorViewModel::openReviewSheet,
        onDismissReviewSheet = aiEstimatorViewModel::dismissReviewSheet,
        onToggleItemIncluded = aiEstimatorViewModel::toggleItemIncluded,
        onUpdateItemName = aiEstimatorViewModel::updateItemName,
        onUpdateItemGrams = aiEstimatorViewModel::updateItemGrams,
        onUpdateItemNutrition = aiEstimatorViewModel::updateItemNutrition,
        onUpdateItemAssumptions = aiEstimatorViewModel::updateItemAssumptions,
        onUpdateItemConfidence = aiEstimatorViewModel::updateItemConfidence,
        onToggleSaveToMyFoods = aiEstimatorViewModel::toggleSaveToMyFoods,
        onConfirmAndLog = aiEstimatorViewModel::confirmAndLog,
        onConsumeConfirmedNavigationEvent = aiEstimatorViewModel::consumeConfirmedNavigationEvent,
        onConfirmedLogged = onNavigateBack,
        onEstimatorOpened = aiEstimatorViewModel::onEstimatorOpened,
        onUseNanoFallback = aiEstimatorViewModel::useNanoFallbackAfterUnauthorized,
        onEnterManually = onNavigateBack,
        onUpdateItemPortion = aiEstimatorViewModel::updateItemPortion,
    )
}

@Composable
private fun SettingsRoute(
    databaseGeneration: Long,
    dependencies: AppDependencies,
    geminiNanoClient: GeminiNanoClient,
    consumePendingRestoreMessage: () -> String?,
    initialCategory: SettingsCategory?,
    onNavigateBack: () -> Unit,
    onOpenPrivacyPolicy: () -> Unit,
    onOpenTermsOfUse: () -> Unit,
) {
    val initialStatusMessage = remember(databaseGeneration) {
        consumePendingRestoreMessage()
    }
    val factory = remember(dependencies, geminiNanoClient, initialStatusMessage) {
        SettingsViewModel.factory(
            apiKeyStore = dependencies.apiKeyStore,
            userPreferencesStore = dependencies.userPreferencesStore,
            byokAiClient = dependencies.byokAiClient,
            aiUsageRepository = dependencies.aiUsageRepository,
            geminiNanoClient = geminiNanoClient,
            backupManager = dependencies.walSafeSqliteBackupManager,
            jsonCsvExporter = dependencies.jsonCsvExporter,
            initialStatusMessage = initialStatusMessage,
            goalRepository = dependencies.goalRepository,
            weightRepository = dependencies.weightRepository,
            saveGoalPlanUseCase = dependencies.saveGoalPlanUseCase,
            onDeviceNanoSupported = BuildConfig.ENABLE_ON_DEVICE_NANO,
            barcodeRepository = dependencies.barcodeRepository,
            ocrModelManager = dependencies.ocrModelManager,
        )
    }
    val settingsViewModel: SettingsViewModel = viewModel(factory = factory)
    val uiState by settingsViewModel.uiState.collectAsState()

    SettingsScreen(
        uiState = uiState,
        onNavigateBack = onNavigateBack,
        onSaveApiKey = settingsViewModel::saveApiKey,
        onClearApiKey = settingsViewModel::clearApiKey,
        onTestConnection = settingsViewModel::testConnection,
        onConsumeClearKeyInputEvent = settingsViewModel::consumeClearKeyInputEvent,
        onSelectPresetModel = settingsViewModel::selectPresetModel,
        onSelectCustomModelOption = settingsViewModel::selectCustomModelOption,
        onCustomModelDraftChange = settingsViewModel::updateCustomModelDraft,
        onApplyCustomModel = settingsViewModel::applyCustomModel,
        onToggleGoogleSearchGrounding = settingsViewModel::setGoogleSearchGroundingEnabled,
        onSelectRoutingMode = settingsViewModel::setAiRoutingMode,
        onRefreshNanoStatus = settingsViewModel::refreshNanoStatus,
        onStartNanoDownload = settingsViewModel::startNanoDownload,
        onBackupSqlite = settingsViewModel::backupSqlite,
        onRestoreSqlite = settingsViewModel::restoreSqlite,
        onExportJson = settingsViewModel::exportJson,
        onExportDiaryCsv = settingsViewModel::exportDiaryCsv,
        onExportWeightCsv = settingsViewModel::exportWeightCsv,
        onDismissVaultMessage = settingsViewModel::dismissVaultMessage,
        onSaveGoalPlan = settingsViewModel::saveGoalPlan,
        onDismissGoalFeedback = settingsViewModel::dismissGoalFeedback,
        onSelectThemeMode = settingsViewModel::setThemeMode,
        onSelectColorPalette = settingsViewModel::setColorPalette,
        onOpenPrivacyPolicy = onOpenPrivacyPolicy,
        onOpenTermsOfUse = onOpenTermsOfUse,
        initialCategory = initialCategory,
        onSelectProviderPreset = settingsViewModel::selectProviderPreset,
        onSelectCustomProtocol = settingsViewModel::setCustomProtocol,
        onEndpointUrlDraftChange = settingsViewModel::updateEndpointUrlDraft,
        onApplyEndpointUrl = settingsViewModel::applyEndpointUrl,
        onSetAllowLocalHttp = settingsViewModel::setAllowLocalHttp,
        onSelectModel = settingsViewModel::selectModel,
        onToggleBarcodeOnlineLookup = settingsViewModel::setBarcodeOnlineLookupEnabled,
        onDownloadOcrModel = settingsViewModel::downloadOcrModel,
        onCancelOcrModelDownload = settingsViewModel::cancelOcrModelDownload,
        onDeleteOcrModel = settingsViewModel::deleteOcrModel,
        onClearUnlinkedBarcodeCache = settingsViewModel::clearUnlinkedBarcodeCache,
        onClearBarcodeCacheMessage = settingsViewModel::clearBarcodeCacheMessage,
    )
}
