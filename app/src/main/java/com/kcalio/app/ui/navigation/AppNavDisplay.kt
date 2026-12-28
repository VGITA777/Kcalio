package com.kcalio.app.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import com.kcalio.app.di.AppDependencies
import com.kcalio.app.ui.ai.AiEstimatorScreen
import com.kcalio.app.ui.ai.AiEstimatorViewModel
import com.kcalio.app.ui.catalog.CatalogSearchScreen
import com.kcalio.app.ui.catalog.CatalogViewModel
import com.kcalio.app.ui.diary.DiaryScreen
import com.kcalio.app.ui.diary.DiaryViewModel
import com.kcalio.app.ui.settings.SettingsScreen
import com.kcalio.app.ui.settings.SettingsViewModel

@Composable
fun AppNavDisplay(
    dependencies: AppDependencies,
) {
    val backStack = rememberNavBackStack(Route.Diary)
    val appContext = LocalContext.current.applicationContext

    NavDisplay(
        backStack = backStack,
        onBack = {
            if (backStack.size > 1) {
                backStack.removeLastOrNull()
            }
        },
        entryDecorators = listOf(
            rememberSaveableStateHolderNavEntryDecorator(),
            rememberViewModelStoreNavEntryDecorator(),
        ),
        entryProvider = entryProvider {
            entry<Route.Diary> {
                val diaryViewModel: DiaryViewModel = viewModel(
                    factory = DiaryViewModel.factory(
                        diaryRepository = dependencies.diaryRepository,
                        customFoodRepository = dependencies.customFoodRepository,
                        goalRepository = dependencies.goalRepository,
                        weightRepository = dependencies.weightRepository,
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
                    onCreateCustomFood = { name, brand, kcal, protein, carbs, fat, servingLabel, servingGrams ->
                        diaryViewModel.createCustomFood(
                            name = name,
                            brand = brand,
                            kcalPer100g = kcal,
                            proteinPer100g = protein,
                            carbsPer100g = carbs,
                            fatPer100g = fat,
                            defaultServingLabel = servingLabel,
                            defaultServingGrams = servingGrams,
                        )
                    },
                    onUpdateCustomFood = diaryViewModel::updateCustomFood,
                    onLogCustomFood = diaryViewModel::logCustomFood,
                    onToggleCustomFoodFavorite = diaryViewModel::toggleCustomFoodFavorite,
                    onSoftDeleteCustomFood = diaryViewModel::softDeleteCustomFood,
                    onHardDeleteCustomFood = diaryViewModel::hardDeleteCustomFood,
                    onSoftDeleteFoodLog = diaryViewModel::softDeleteFoodLog,
                    onUndoSoftDeleteFoodLog = diaryViewModel::undoSoftDeleteFoodLog,
                    onConsumeSnackbarEvent = diaryViewModel::consumeSnackbarEvent,
                    onOpenCatalog = { dateIso, mealSlot ->
                        backStack.add(
                            Route.Catalog(
                                targetDateIso = dateIso,
                                initialMealSlotName = mealSlot?.name,
                            ),
                        )
                    },
                    onOpenAiEstimator = { dateIso, mealSlot ->
                        backStack.add(
                            Route.AiEstimator(
                                targetDateIso = dateIso,
                                initialMealSlotName = mealSlot?.name,
                            ),
                        )
                    },
                    onOpenSettings = {
                        backStack.add(Route.Settings)
                    },
                    onCopyYesterday = diaryViewModel::copyYesterdayLogs,
                    onUpsertWeight = diaryViewModel::upsertWeight,
                    onSoftDeleteWeight = diaryViewModel::softDeleteWeight,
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
                    onNavigateBack = {
                        if (backStack.size > 1) {
                            backStack.removeLastOrNull()
                        }
                    },
                    onQueryChange = catalogViewModel::updateQuery,
                    onSelectFilter = catalogViewModel::selectFilter,
                    onSelectItem = catalogViewModel::selectItem,
                    onToggleFavorite = catalogViewModel::toggleFavorite,
                    onLogFood = catalogViewModel::logFood,
                    onCreateCustomFood = { name, brand, kcal, protein, carbs, fat, servingLabel, servingGrams ->
                        catalogViewModel.createCustomFood(
                            name = name,
                            brand = brand,
                            kcalPer100g = kcal,
                            proteinPer100g = protein,
                            carbsPer100g = carbs,
                            fatPer100g = fat,
                            defaultServingLabel = servingLabel,
                            defaultServingGrams = servingGrams,
                        )
                    },
                    onUpdateCustomFood = catalogViewModel::updateCustomFood,
                    onSoftDeleteCustomFood = catalogViewModel::softDeleteCustomFood,
                    onHardDeleteCustomFood = catalogViewModel::hardDeleteCustomFood,
                    onConsumeSnackbarEvent = catalogViewModel::consumeSnackbarEvent,
                )
            }

            entry<Route.AiEstimator> { route ->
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
                    ),
                )
                val uiState by aiEstimatorViewModel.uiState.collectAsStateWithLifecycle()

                AiEstimatorScreen(
                    uiState = uiState,
                    onNavigateBack = {
                        if (backStack.size > 1) {
                            backStack.removeLastOrNull()
                        }
                    },
                    onOpenSettings = {
                        backStack.add(Route.Settings)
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
                    onConfirmedLogged = {
                        if (backStack.size > 1) {
                            backStack.removeLastOrNull()
                        }
                    },
                )
            }

            entry<Route.Settings> {
                val settingsViewModel: SettingsViewModel = viewModel(
                    factory = SettingsViewModel.factory(
                        apiKeyStore = dependencies.apiKeyStore,
                        userPreferencesStore = dependencies.userPreferencesStore,
                        geminiCloudClient = dependencies.geminiCloudClient,
                        aiUsageRepository = dependencies.aiUsageRepository,
                    ),
                )
                val uiState by settingsViewModel.uiState.collectAsStateWithLifecycle()

                SettingsScreen(
                    uiState = uiState,
                    onNavigateBack = {
                        if (backStack.size > 1) {
                            backStack.removeLastOrNull()
                        }
                    },
                    onSaveApiKey = settingsViewModel::saveApiKey,
                    onClearApiKey = settingsViewModel::clearApiKey,
                    onTestConnection = settingsViewModel::testConnection,
                    onConsumeClearKeyInputEvent = settingsViewModel::consumeClearKeyInputEvent,
                    onSelectPresetModel = settingsViewModel::selectPresetModel,
                    onSelectCustomModelOption = settingsViewModel::selectCustomModelOption,
                    onCustomModelDraftChange = settingsViewModel::updateCustomModelDraft,
                    onApplyCustomModel = settingsViewModel::applyCustomModel,
                    onToggleGoogleSearchGrounding = settingsViewModel::setGoogleSearchGroundingEnabled,
                )
            }
        },
    )
}
