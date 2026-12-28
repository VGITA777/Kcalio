package com.kcalio.app.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import com.kcalio.app.di.AppDependencies
import com.kcalio.app.ui.diary.DiaryScreen
import com.kcalio.app.ui.diary.DiaryViewModel

@Composable
fun AppNavDisplay(
    dependencies: AppDependencies,
) {
    val backStack = rememberNavBackStack(Route.Diary)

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
                )
            }
        },
    )
}
