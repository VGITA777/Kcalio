package com.kcalio.app.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kcalio.app.MainActivity
import com.kcalio.app.R
import com.kcalio.app.ui.navigation.AppNavigationState
import com.kcalio.app.ui.navigation.AppNavigator
import com.kcalio.app.ui.navigation.Route
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicInteger

@RunWith(AndroidJUnit4::class)
class AppNavigationInstrumentedTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun mainActivityNavigatesAcrossTopLevelTabsWithoutErrors() {
        val diaryTab = composeRule.activity.getString(R.string.nav_diary)
        val statsTab = composeRule.activity.getString(R.string.nav_stats)
        val foodsTab = composeRule.activity.getString(R.string.nav_foods)
        val statsTitle = composeRule.activity.getString(R.string.stats_title)
        val diaryMealsHeading = composeRule.activity.getString(R.string.diary_meals_heading)
        val myFoodsSection = composeRule.activity.getString(R.string.catalog_section_my_foods)
        val popularSection = composeRule.activity.getString(R.string.catalog_section_popular)
        val filterAll = composeRule.activity.getString(R.string.catalog_filter_all)

        composeRule.waitUntil(timeoutMillis = 15_000L) {
            composeRule.onAllNodesWithText(foodsTab).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText(diaryTab).assertIsDisplayed().assertIsSelected()

        composeRule.onNodeWithText(foodsTab).assertIsDisplayed().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText(myFoodsSection).fetchSemanticsNodes().isNotEmpty() ||
                composeRule.onAllNodesWithText(popularSection).fetchSemanticsNodes().isNotEmpty() ||
                composeRule.onAllNodesWithText(filterAll).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText(foodsTab).assertIsDisplayed().assertIsSelected()
        composeRule.onNodeWithText(filterAll).assertIsDisplayed()

        composeRule.onNodeWithText(statsTab).assertIsDisplayed().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText(statsTitle).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText(statsTab).assertIsDisplayed().assertIsSelected()
        composeRule.onNodeWithText(statsTitle).assertIsDisplayed()

        composeRule.onNodeWithText(diaryTab).assertIsDisplayed().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText(diaryMealsHeading).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText(diaryTab).assertIsDisplayed().assertIsSelected()
        composeRule.onNodeWithText(diaryMealsHeading).assertIsDisplayed()
    }

    @Test
    fun horizontalPagerSwipesBetweenTopLevelTabsAndUpdatesSelection() {
        val diaryTab = composeRule.activity.getString(R.string.nav_diary)
        val statsTab = composeRule.activity.getString(R.string.nav_stats)
        val foodsTab = composeRule.activity.getString(R.string.nav_foods)
        val statsTitle = composeRule.activity.getString(R.string.stats_title)
        val diaryMealsHeading = composeRule.activity.getString(R.string.diary_meals_heading)
        val filterAll = composeRule.activity.getString(R.string.catalog_filter_all)

        composeRule.waitUntil(timeoutMillis = 15_000L) {
            composeRule.onAllNodesWithText(diaryMealsHeading).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText(diaryTab).assertIsDisplayed().assertIsSelected()

        // Swipe left: Diary -> Stats
        composeRule.onRoot().performTouchInput {
            swipe(
                start = Offset(x = width * 0.88f, y = height * 0.55f),
                end = Offset(x = width * 0.12f, y = height * 0.55f),
            )
        }
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText(statsTitle).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText(statsTitle).assertIsDisplayed()
        composeRule.onNodeWithText(statsTab).assertIsDisplayed().assertIsSelected()

        // Swipe left: Stats -> Foods
        composeRule.onRoot().performTouchInput {
            swipe(
                start = Offset(x = width * 0.88f, y = height * 0.55f),
                end = Offset(x = width * 0.12f, y = height * 0.55f),
            )
        }
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText(filterAll).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText(filterAll).assertIsDisplayed()
        composeRule.onNodeWithText(foodsTab).assertIsDisplayed().assertIsSelected()

        // Swipe right: Foods -> Stats
        composeRule.onRoot().performTouchInput {
            swipe(
                start = Offset(x = width * 0.12f, y = height * 0.55f),
                end = Offset(x = width * 0.88f, y = height * 0.55f),
            )
        }
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText(statsTitle).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText(statsTitle).assertIsDisplayed()
        composeRule.onNodeWithText(statsTab).assertIsDisplayed().assertIsSelected()

        // Swipe right: Stats -> Diary
        composeRule.onRoot().performTouchInput {
            swipe(
                start = Offset(x = width * 0.12f, y = height * 0.55f),
                end = Offset(x = width * 0.88f, y = height * 0.55f),
            )
        }
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText(diaryMealsHeading).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText(diaryMealsHeading).assertIsDisplayed()
        composeRule.onNodeWithText(diaryTab).assertIsDisplayed().assertIsSelected()
    }
}

@RunWith(AndroidJUnit4::class)
class AppNavigationEntriesIsolationInstrumentedTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun toDecoratedNavigationEntries_isolatesSettingsViewModelsPerTabAndDatabaseGeneration() {
        val topLevelRoute = mutableStateOf<NavKey>(Route.Diary)
        val backStacks: Map<NavKey, NavBackStack<NavKey>> = linkedMapOf(
            Route.Diary to NavBackStack<NavKey>(Route.Diary, Route.Settings),
            Route.Statistics to NavBackStack<NavKey>(Route.Statistics, Route.Settings),
            Route.Foods to NavBackStack<NavKey>(Route.Foods, Route.Settings),
        )
        val state = AppNavigationState(
            startRoute = Route.Diary,
            topLevelRoute = topLevelRoute,
            backStacks = backStacks,
        )

        var databaseGeneration by mutableLongStateOf(1L)
        val observedSettingsVmIds = mutableMapOf<String, Int>()

        composeRule.setContent {
            val decorated = state.toDecoratedNavigationEntries(
                databaseGeneration = databaseGeneration,
                entryProvider = entryProvider {
                    entry<Route.Diary> {}
                    entry<Route.Statistics> {}
                    entry<Route.Foods> {}
                    entry<Route.Settings> {
                        val vm = viewModel<DummyTabSettingsViewModel>()
                        observedSettingsVmIds["gen_${databaseGeneration}_${state.topLevelRoute}"] = vm.instanceId
                    }
                },
            )
            // Render the active top entry so its ViewModelStoreNavEntryDecorator attaches.
            decorated.activeEntries.lastOrNull()?.Content()
        }

        composeRule.waitForIdle()
        val diaryGen1Id = observedSettingsVmIds.getValue("gen_1_${Route.Diary}")

        composeRule.runOnIdle { topLevelRoute.value = Route.Statistics }
        composeRule.waitForIdle()
        val statsGen1Id = observedSettingsVmIds.getValue("gen_1_${Route.Statistics}")

        composeRule.runOnIdle { topLevelRoute.value = Route.Foods }
        composeRule.waitForIdle()
        val foodsGen1Id = observedSettingsVmIds.getValue("gen_1_${Route.Foods}")

        // All three tabs simultaneously hosting Route.Settings must have isolated ViewModels.
        assertNotEquals(diaryGen1Id, statsGen1Id)
        assertNotEquals(statsGen1Id, foodsGen1Id)
        assertNotEquals(diaryGen1Id, foodsGen1Id)

        // Switching back to Diary within the same generation preserves Diary's Settings ViewModel.
        composeRule.runOnIdle { topLevelRoute.value = Route.Diary }
        composeRule.waitForIdle()
        assertEquals(diaryGen1Id, observedSettingsVmIds.getValue("gen_1_${Route.Diary}"))

        // Bumping databaseGeneration creates a separate ViewModelStoreProvider namespace.
        composeRule.runOnIdle { databaseGeneration = 2L }
        composeRule.waitForIdle()
        val diaryGen2Id = observedSettingsVmIds.getValue("gen_2_${Route.Diary}")
        assertNotEquals(diaryGen1Id, diaryGen2Id)
    }

    @Test
    fun crossTabNavigateToDiary_popsExistingDiarySubRoutesCleanly() {
        val topLevelRoute = mutableStateOf<NavKey>(Route.Statistics)
        val backStacks: Map<NavKey, NavBackStack<NavKey>> = linkedMapOf(
            Route.Diary to NavBackStack<NavKey>(
                Route.Diary,
                Route.Catalog(targetDateIso = "2026-12-20"),
                Route.Settings,
            ),
            Route.Statistics to NavBackStack<NavKey>(Route.Statistics),
            Route.Foods to NavBackStack<NavKey>(Route.Foods),
        )
        val state = AppNavigationState(
            startRoute = Route.Diary,
            topLevelRoute = topLevelRoute,
            backStacks = backStacks,
        )
        val navigator = AppNavigator(state)

        assertEquals(Route.Statistics, navigator.currentTopRoute)
        assertTrue(navigator.isTopLevelRoute)

        // Mirrors AppNavDisplay.navigateToDiaryDate(...)
        navigator.selectTopLevel(Route.Diary)
        assertFalse(navigator.isTopLevelRoute)
        while (!navigator.isTopLevelRoute) {
            if (!navigator.popSafely()) break
        }

        assertEquals(Route.Diary, state.topLevelRoute)
        assertEquals(Route.Diary, navigator.currentTopRoute)
        assertTrue(navigator.isTopLevelRoute)
        assertEquals(listOf<NavKey>(Route.Diary), state.backStacks.getValue(Route.Diary).toList())
    }

    class DummyTabSettingsViewModel : ViewModel() {
        val instanceId: Int = nextId.incrementAndGet()

        companion object {
            private val nextId = AtomicInteger(0)
        }
    }
}
