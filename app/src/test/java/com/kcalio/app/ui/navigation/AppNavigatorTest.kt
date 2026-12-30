package com.kcalio.app.ui.navigation

import androidx.compose.runtime.mutableStateOf
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AppNavigatorTest {

    @Test
    fun pushDistinct_preventsDuplicatesAndIsolatesStacksPerTab() {
        val state = createNavigationState()
        val navigator = AppNavigator(state)

        assertTrue(navigator.pushDistinct(Route.Settings))
        assertFalse(navigator.pushDistinct(Route.Settings))
        assertEquals(Route.Settings, navigator.currentTopRoute)
        assertFalse(navigator.isTopLevelRoute)
        assertEquals(listOf<NavKey>(Route.Diary, Route.Settings), state.backStacks.getValue(Route.Diary).toList())
        assertEquals(listOf<NavKey>(Route.Statistics), state.backStacks.getValue(Route.Statistics).toList())
        assertEquals(listOf<NavKey>(Route.Foods), state.backStacks.getValue(Route.Foods).toList())
    }

    @Test
    fun privacyPolicyRoute_pushesDistinctFromSettingsAndPopsSafelyBackToRoot() {
        val state = createNavigationState()
        val navigator = AppNavigator(state)

        assertTrue(navigator.pushDistinct(Route.Settings))
        assertTrue(navigator.pushDistinct(Route.PrivacyPolicy))
        assertFalse(navigator.pushDistinct(Route.PrivacyPolicy))
        assertEquals(Route.PrivacyPolicy, navigator.currentTopRoute)
        assertFalse(navigator.isTopLevelRoute)

        assertFalse(navigator.popSafely(expectedTop = Route.Settings))
        assertEquals(Route.PrivacyPolicy, navigator.currentTopRoute)

        assertTrue(navigator.popSafely(expectedTop = Route.PrivacyPolicy))
        assertEquals(Route.Settings, navigator.currentTopRoute)

        assertTrue(navigator.popSafely(expectedTop = Route.Settings))
        assertEquals(Route.Diary, navigator.currentTopRoute)
        assertTrue(navigator.isTopLevelRoute)
    }

    @Test
    fun termsOfUseRoute_pushesDistinctAndCrossNavigatesWithPrivacyPolicySafely() {
        val state = createNavigationState()
        val navigator = AppNavigator(state)

        assertTrue(navigator.pushDistinct(Route.Settings))
        assertTrue(navigator.pushDistinct(Route.TermsOfUse))
        assertFalse(navigator.pushDistinct(Route.TermsOfUse))
        assertEquals(Route.TermsOfUse, navigator.currentTopRoute)
        assertFalse(navigator.isTopLevelRoute)

        assertFalse(navigator.popSafely(expectedTop = Route.Settings))
        assertEquals(Route.TermsOfUse, navigator.currentTopRoute)

        // Cross-navigate from Terms of Use to Privacy Policy and unwind cleanly
        assertTrue(navigator.pushDistinct(Route.PrivacyPolicy))
        assertEquals(Route.PrivacyPolicy, navigator.currentTopRoute)

        assertTrue(navigator.popSafely(expectedTop = Route.PrivacyPolicy))
        assertEquals(Route.TermsOfUse, navigator.currentTopRoute)

        assertTrue(navigator.popSafely(expectedTop = Route.TermsOfUse))
        assertEquals(Route.Settings, navigator.currentTopRoute)

        assertTrue(navigator.popSafely(expectedTop = Route.Settings))
        assertEquals(Route.Diary, navigator.currentTopRoute)
        assertTrue(navigator.isTopLevelRoute)
    }

    @Test
    fun getTopLevelRoutesInUseAndPopSafelyGuards() {
        val state = createNavigationState()
        val navigator = AppNavigator(state)

        assertEquals(listOf<NavKey>(Route.Diary), state.getTopLevelRoutesInUse())

        navigator.selectTopLevel(Route.Statistics)
        assertEquals(listOf<NavKey>(Route.Diary, Route.Statistics), state.getTopLevelRoutesInUse())

        navigator.selectTopLevel(Route.Foods)
        assertEquals(listOf<NavKey>(Route.Diary, Route.Foods), state.getTopLevelRoutesInUse())

        assertTrue(navigator.pushDistinct(Route.Catalog()))
        assertFalse(navigator.popSafely(expectedTop = Route.Settings))
        assertEquals(Route.Catalog(), navigator.currentTopRoute)
        assertTrue(navigator.popSafely(expectedTop = Route.Catalog()))
        assertEquals(Route.Foods, navigator.currentTopRoute)

        assertFalse(navigator.popSafely(expectedTop = Route.Foods))
        assertFalse(navigator.popSafely())
    }

    @Test
    fun selectTopLevel_emitsReselectAtRootAndPopsToRootWithoutEmitWhenOnSubRoute() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val state = createNavigationState()
        val navigator = AppNavigator(state)
        val reselected = mutableListOf<Route>()
        val collectJob = backgroundScope.launch(dispatcher, start = CoroutineStart.UNDISPATCHED) {
            navigator.reselectEvents.collect { reselected.add(it) }
        }
        runCurrent()
        advanceUntilIdle()

        assertEquals(Route.Diary, state.topLevelRoute)
        assertEquals(Route.Diary, navigator.currentTopRoute)
        assertTrue(navigator.isTopLevelRoute)

        navigator.selectTopLevel(Route.Diary)
        runCurrent()
        advanceUntilIdle()
        assertEquals(listOf<Route>(Route.Diary), reselected)

        navigator.selectTopLevel(Route.Statistics)
        navigator.selectTopLevel(Route.Foods)
        navigator.selectTopLevel(Route.Statistics)
        runCurrent()
        advanceUntilIdle()
        assertEquals(Route.Statistics, state.topLevelRoute)
        assertEquals(listOf<Route>(Route.Diary), reselected)

        navigator.selectTopLevel(Route.Statistics)
        runCurrent()
        advanceUntilIdle()
        assertEquals(listOf<Route>(Route.Diary, Route.Statistics), reselected)

        // Push sub-route onto Statistics and switch away -> sub-route preserved
        assertTrue(navigator.pushDistinct(Route.Settings))
        navigator.selectTopLevel(Route.Foods)
        assertEquals(Route.Foods, navigator.currentTopRoute)
        assertTrue(navigator.isTopLevelRoute)

        navigator.selectTopLevel(Route.Statistics)
        assertEquals(Route.Settings, navigator.currentTopRoute)
        assertFalse(navigator.isTopLevelRoute)

        // First reselect while on Settings pops to Statistics root without emitting reselectEvent
        navigator.selectTopLevel(Route.Statistics)
        runCurrent()
        advanceUntilIdle()
        assertEquals(Route.Statistics, navigator.currentTopRoute)
        assertTrue(navigator.isTopLevelRoute)
        assertEquals(listOf<Route>(Route.Diary, Route.Statistics), reselected)

        // Second reselect at root emits Route.Statistics
        navigator.selectTopLevel(Route.Statistics)
        runCurrent()
        advanceUntilIdle()
        assertEquals(listOf<Route>(Route.Diary, Route.Statistics, Route.Statistics), reselected)

        collectJob.cancel()
    }

    @Test
    fun goBack_popsSubRoutesThenExitsThroughDiaryAndReturnsFalseAtRoot() {
        val state = createNavigationState()
        val navigator = AppNavigator(state)

        assertTrue(navigator.pushDistinct(Route.Catalog(targetDateIso = "2026-03-30")))
        navigator.selectTopLevel(Route.Foods)
        assertTrue(navigator.pushDistinct(Route.Settings))
        assertEquals(Route.Settings, navigator.currentTopRoute)

        assertTrue(navigator.goBack())
        assertEquals(Route.Foods, state.topLevelRoute)
        assertEquals(Route.Foods, navigator.currentTopRoute)
        assertTrue(navigator.isTopLevelRoute)

        assertTrue(navigator.goBack())
        assertEquals(Route.Diary, state.topLevelRoute)
        assertEquals(listOf<NavKey>(Route.Diary), state.getTopLevelRoutesInUse())
        assertEquals(Route.Catalog(targetDateIso = "2026-03-30"), navigator.currentTopRoute)
        assertFalse(navigator.isTopLevelRoute)

        assertFalse(navigator.popSafely(expectedTop = Route.Settings))
        assertTrue(navigator.goBack())
        assertEquals(Route.Diary, navigator.currentTopRoute)
        assertTrue(navigator.isTopLevelRoute)

        assertFalse(navigator.goBack())
    }

    @Test
    fun restoreSeededStack_initializesDiarySettingsAndPopsCleanly() {
        val state = createNavigationState(
            initialSeedRoutes = mapOf(
                Route.Diary to listOf(Route.Diary, Route.Settings),
            ),
        )
        val navigator = AppNavigator(state)

        assertEquals(Route.Diary, state.topLevelRoute)
        assertEquals(
            listOf<NavKey>(Route.Diary, Route.Settings),
            state.backStacks.getValue(Route.Diary).toList(),
        )
        assertEquals(Route.Settings, navigator.currentTopRoute)
        assertFalse(navigator.isTopLevelRoute)
        assertEquals(listOf<NavKey>(Route.Diary), state.getTopLevelRoutesInUse())

        assertTrue(navigator.goBack())
        assertEquals(listOf<NavKey>(Route.Diary), state.backStacks.getValue(Route.Diary).toList())
        assertEquals(Route.Diary, navigator.currentTopRoute)
        assertTrue(navigator.isTopLevelRoute)

        assertFalse(navigator.goBack())
    }

    private fun createNavigationState(
        initialSeedRoutes: Map<Route, List<Route>> = emptyMap(),
    ): AppNavigationState {
        val topLevelRoute = mutableStateOf<NavKey>(Route.Diary)
        val topLevelRoutes = listOf(Route.Diary, Route.Statistics, Route.Foods)
        val backStacks: Map<NavKey, NavBackStack<NavKey>> = topLevelRoutes.associateWith { key ->
            val seed = initialSeedRoutes[key].orEmpty()
            if (seed.isNotEmpty()) {
                NavBackStack(*seed.toTypedArray())
            } else {
                NavBackStack(key)
            }
        }
        return AppNavigationState(
            startRoute = Route.Diary,
            topLevelRoute = topLevelRoute,
            backStacks = backStacks,
        )
    }
}
