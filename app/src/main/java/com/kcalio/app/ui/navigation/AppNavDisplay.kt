package com.kcalio.app.ui.navigation

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
import com.kcalio.app.ui.ai.AiEstimatorScreen
import com.kcalio.app.ui.ai.AiEstimatorViewModel
import com.kcalio.app.ui.catalog.CatalogSearchScreen
import com.kcalio.app.ui.catalog.CatalogViewModel
import com.kcalio.app.ui.diary.DiaryScreen
import com.kcalio.app.ui.diary.DiaryViewModel
import com.kcalio.app.ui.settings.SettingsScreen
import com.kcalio.app.ui.settings.SettingsViewModel

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AppNavDisplay(
    dependencies: AppDependencies,
    databaseGeneration: Long = 0L,
    geminiNanoClient: GeminiNanoClient = dependencies.geminiNanoClient,
    networkMonitor: NetworkMonitor = dependencies.networkMonitor,
    consumePendingRestoreMessage: () -> String? = { null },
) {
    val motionScheme = MaterialTheme.motionScheme
    val layoutDirection = LocalLayoutDirection.current

    Surface(
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxSize(),
    ) {
        key(databaseGeneration) {
            val backStack = if (databaseGeneration > 0L) {
                rememberNavBackStack(Route.Diary, Route.Settings)
            } else {
                rememberNavBackStack(Route.Diary)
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
                    AppTransitions.forwardHierarchy(motionScheme, layoutDirection)
                },
                popTransitionSpec = {
                    AppTransitions.popHierarchy(motionScheme, layoutDirection)
                },
                predictivePopTransitionSpec = { swipeEdge ->
                    AppTransitions.predictivePop(motionScheme, layoutDirection, swipeEdge)
                },
                entryProvider = entryProvider {
                    entry<Route.Diary> {
                        val diaryViewModel: DiaryViewModel = viewModel(
                            factory = DiaryViewModel.factory(
                                diaryRepository = dependencies.diaryRepository,
                                customFoodRepository = dependencies.customFoodRepository,
                                goalRepository = dependencies.goalRepository,
                                weightRepository = dependencies.weightRepository,
                                userPreferencesStore = dependencies.userPreferencesStore,
                                saveGoalPlanUseCase = dependencies.saveGoalPlanUseCase,
                            ),
                        )
                        val uiState by diaryViewModel.uiState.collectAsStateWithLifecycle()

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
                                backStack.pushDistinct(Route.Settings)
                            },
                            onCopyYesterday = diaryViewModel::copyYesterdayLogs,
                            onUpsertWeight = diaryViewModel::upsertWeight,
                            onSoftDeleteWeight = diaryViewModel::softDeleteWeight,
                            onSaveGoalPlan = diaryViewModel::saveGoalPlan,
                            onSelectDate = diaryViewModel::selectDate,
                        )
                    }

                    entry<Route.Catalog> { route ->
                        val catalogViewModel: CatalogViewModel = viewModel(
                            factory = CatalogViewModel.factory(
                                foodCatalogRepository = dependencies.foodCatalogRepository,
                                customFoodRepository = dependencies.customFoodRepository,
                                diaryRepository = dependencies.diaryRepository,
                                targetDateIso = route.targetDateIso,
                                initialMealSlotName = route.initialMealSlotName,
                            ),
                        )
                        val uiState by catalogViewModel.uiState.collectAsStateWithLifecycle()

                        CatalogSearchScreen(
                            uiState = uiState,
                            onNavigateBack = { backStack.popSafely(route) },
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

                    entry<Route.AiEstimator>(
                        metadata = NavDisplay.transitionSpec {
                            AppTransitions.modalForward(motionScheme)
                        } + NavDisplay.popTransitionSpec {
                            AppTransitions.modalPop(motionScheme)
                        } + NavDisplay.predictivePopTransitionSpec { swipeEdge ->
                            AppTransitions.predictivePop(motionScheme, layoutDirection, swipeEdge)
                        },
                    ) { route ->
                        val aiEstimatorViewModel: AiEstimatorViewModel = viewModel(
                            factory = AiEstimatorViewModel.factory(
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
                            ),
                        )
                        val uiState by aiEstimatorViewModel.uiState.collectAsStateWithLifecycle()

                        AiEstimatorScreen(
                            uiState = uiState,
                            onNavigateBack = { backStack.popSafely(route) },
                            onOpenSettings = {
                                backStack.pushDistinct(Route.Settings)
                            },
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
                            onConfirmedLogged = { backStack.popSafely(route) },
                            onEstimatorOpened = aiEstimatorViewModel::onEstimatorOpened,
                            onUseNanoFallback = aiEstimatorViewModel::useNanoFallbackAfterUnauthorized,
                            onEnterManually = { backStack.popSafely(route) },
                            onUpdateItemPortion = aiEstimatorViewModel::updateItemPortion,
                        )
                    }

                    entry<Route.Settings> {
                        val initialStatusMessage = remember(databaseGeneration) {
                            consumePendingRestoreMessage()
                        }
                        val settingsViewModel: SettingsViewModel = viewModel(
                            factory = SettingsViewModel.factory(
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
                            ),
                        )
                        val uiState by settingsViewModel.uiState.collectAsStateWithLifecycle()

                        SettingsScreen(
                            uiState = uiState,
                            onNavigateBack = { backStack.popSafely(Route.Settings) },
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
                        )
                    }
                },
            )
        }
    }
}
