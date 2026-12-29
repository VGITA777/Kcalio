package com.kcalio.app.ui.navigation

import android.content.Context
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.lifecycle.viewmodel.compose.rememberViewModelStoreProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import com.kcalio.app.data.ai.GeminiNanoClient
import com.kcalio.app.data.ai.NetworkMonitor
import com.kcalio.app.di.AppDependencies
import com.kcalio.app.domain.model.MealSlot
import com.kcalio.app.ui.ai.AiEstimatorScreen
import com.kcalio.app.ui.ai.AiEstimatorViewModel
import com.kcalio.app.ui.catalog.CatalogSearchScreen
import com.kcalio.app.ui.catalog.CatalogViewModel
import com.kcalio.app.ui.catalog.ProvideCatalogRowResources
import com.kcalio.app.ui.diary.DiaryScreen
import com.kcalio.app.ui.diary.DiaryViewModel
import com.kcalio.app.ui.diary.ProvideDiaryRowResources
import com.kcalio.app.ui.settings.SettingsCategory
import com.kcalio.app.ui.settings.SettingsScreen
import com.kcalio.app.ui.settings.SettingsViewModel

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private val NavMotionScheme: MotionScheme = MotionScheme.standard()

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
    // TextStyles, and SpanStyles survive across Diary <-> Catalog <-> Settings hops.
    ProvideDiaryRowResources {
        ProvideCatalogRowResources {
            key(databaseGeneration) {
                val backStack = if (databaseGeneration > 0L) {
                    rememberNavBackStack(Route.Diary, Route.Settings)
                } else {
                    rememberNavBackStack(Route.Diary)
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
                val appContext = LocalContext.current.applicationContext
                val viewModelStoreProvider = rememberViewModelStoreProvider(
                    key = "kcalio_nav_gen_$databaseGeneration",
                )

                NavDisplay(
                    backStack = backStack,
                    onBack = { backStack.popSafely() },
                    entryDecorators = listOf(
                        rememberSaveableStateHolderNavEntryDecorator(),
                        rememberViewModelStoreNavEntryDecorator(viewModelStoreProvider),
                    ),
                    transitionSpec = {
                        AppTransitions.forwardHierarchy(NavMotionScheme, layoutDirection)
                    },
                    popTransitionSpec = {
                        AppTransitions.popHierarchy(NavMotionScheme, layoutDirection)
                    },
                    predictivePopTransitionSpec = { swipeEdge ->
                        AppTransitions.predictivePop(NavMotionScheme, layoutDirection, swipeEdge)
                    },
                    entryProvider = entryProvider {
                        entry<Route.Diary> {
                            DiaryRoute(
                                dependencies = dependencies,
                                onOpenCatalog = { dateIso, mealSlot ->
                                    backStack.pushDistinct(
                                        Route.Catalog(
                                            targetDateIso = dateIso,
                                            initialMealSlotName = mealSlot?.name,
                                        ),
                                    )
                                },
                                onOpenAiEstimator = { dateIso, mealSlot ->
                                    backStack.pushDistinct(
                                        Route.AiEstimator(
                                            targetDateIso = dateIso,
                                            initialMealSlotName = mealSlot?.name,
                                        ),
                                    )
                                },
                                onOpenSettings = {
                                    initialSettingsCategory = null
                                    backStack.pushDistinct(Route.Settings)
                                },
                            )
                        }

                        entry<Route.Catalog> { route ->
                            CatalogRoute(
                                route = route,
                                dependencies = dependencies,
                                onNavigateBack = { backStack.popSafely(route) },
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
                                onNavigateBack = { backStack.popSafely(route) },
                                onOpenSettings = {
                                    initialSettingsCategory = SettingsCategory.AI_ESTIMATOR
                                    backStack.pushDistinct(Route.Settings)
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
                                onNavigateBack = { backStack.popSafely(Route.Settings) },
                            )
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun DiaryRoute(
    dependencies: AppDependencies,
    onOpenCatalog: (dateIso: String, mealSlot: MealSlot?) -> Unit,
    onOpenAiEstimator: (dateIso: String, mealSlot: MealSlot?) -> Unit,
    onOpenSettings: () -> Unit,
) {
    val factory = remember(dependencies) {
        DiaryViewModel.factory(
            diaryRepository = dependencies.diaryRepository,
            customFoodRepository = dependencies.customFoodRepository,
            goalRepository = dependencies.goalRepository,
            weightRepository = dependencies.weightRepository,
            userPreferencesStore = dependencies.userPreferencesStore,
            saveGoalPlanUseCase = dependencies.saveGoalPlanUseCase,
        )
    }
    val diaryViewModel: DiaryViewModel = viewModel(factory = factory)
    DiaryRouteContent(
        diaryViewModel = diaryViewModel,
        onOpenCatalog = onOpenCatalog,
        onOpenAiEstimator = onOpenAiEstimator,
        onOpenSettings = onOpenSettings,
    )
}

@Composable
private fun DiaryRouteContent(
    diaryViewModel: DiaryViewModel,
    onOpenCatalog: (dateIso: String, mealSlot: MealSlot?) -> Unit,
    onOpenAiEstimator: (dateIso: String, mealSlot: MealSlot?) -> Unit,
    onOpenSettings: () -> Unit,
) {
    val uiState by diaryViewModel.uiState.collectAsState()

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
    )
}

@Composable
private fun CatalogRoute(
    route: Route.Catalog,
    dependencies: AppDependencies,
    onNavigateBack: () -> Unit,
) {
    val factory = remember(dependencies, route.targetDateIso, route.initialMealSlotName) {
        CatalogViewModel.factory(
            foodCatalogRepository = dependencies.foodCatalogRepository,
            customFoodRepository = dependencies.customFoodRepository,
            diaryRepository = dependencies.diaryRepository,
            targetDateIso = route.targetDateIso,
            initialMealSlotName = route.initialMealSlotName,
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
) {
    val initialStatusMessage = remember(databaseGeneration) {
        consumePendingRestoreMessage()
    }
    val factory = remember(dependencies, geminiNanoClient, initialStatusMessage) {
        SettingsViewModel.factory(
            apiKeyStore = dependencies.apiKeyStore,
            userPreferencesStore = dependencies.userPreferencesStore,
            geminiCloudClient = dependencies.geminiCloudClient,
            aiUsageRepository = dependencies.aiUsageRepository,
            geminiNanoClient = geminiNanoClient,
            backupManager = dependencies.walSafeSqliteBackupManager,
            jsonCsvExporter = dependencies.jsonCsvExporter,
            initialStatusMessage = initialStatusMessage,
            goalRepository = dependencies.goalRepository,
            weightRepository = dependencies.weightRepository,
            saveGoalPlanUseCase = dependencies.saveGoalPlanUseCase,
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
        initialCategory = initialCategory,
    )
}
