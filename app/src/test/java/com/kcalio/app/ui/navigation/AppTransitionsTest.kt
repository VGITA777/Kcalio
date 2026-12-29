package com.kcalio.app.ui.navigation

import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.unit.LayoutDirection
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.navigationevent.NavigationEvent
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalCoroutinesApi::class)
class AppTransitionsTest {

    @Test
    fun horizontalDirectionSign_flipsForRtl() {
        assertEquals(1, horizontalDirectionSign(LayoutDirection.Ltr))
        assertEquals(-1, horizontalDirectionSign(LayoutDirection.Rtl))
    }

    @Test
    fun predictiveBackExitDirection_respectsSwipeEdgeAndLayoutDirectionFallback() {
        assertEquals(1, predictiveBackExitDirection(NavigationEvent.EDGE_LEFT, LayoutDirection.Ltr))
        assertEquals(1, predictiveBackExitDirection(NavigationEvent.EDGE_LEFT, LayoutDirection.Rtl))
        assertEquals(-1, predictiveBackExitDirection(NavigationEvent.EDGE_RIGHT, LayoutDirection.Ltr))
        assertEquals(-1, predictiveBackExitDirection(NavigationEvent.EDGE_RIGHT, LayoutDirection.Rtl))
        assertEquals(1, predictiveBackExitDirection(NavigationEvent.EDGE_NONE, LayoutDirection.Ltr))
        assertEquals(-1, predictiveBackExitDirection(NavigationEvent.EDGE_NONE, LayoutDirection.Rtl))
    }

    @Test
    fun transitions_assignCorrectZIndexLayeringForForwardPopAndModal() {
        val scheme = MotionScheme.expressive()

        val forward = AppTransitions.forwardHierarchy(scheme, LayoutDirection.Ltr)
        val pop = AppTransitions.popHierarchy(scheme, LayoutDirection.Ltr)
        val predictiveLeft = AppTransitions.predictivePop(scheme, LayoutDirection.Ltr, NavigationEvent.EDGE_LEFT)
        val predictiveRight = AppTransitions.predictivePop(scheme, LayoutDirection.Ltr, NavigationEvent.EDGE_RIGHT)
        val modalIn = AppTransitions.modalForward(scheme)
        val modalOut = AppTransitions.modalPop(scheme)

        assertEquals(1f, forward.targetContentZIndex, 0.001f)
        assertEquals(-1f, pop.targetContentZIndex, 0.001f)
        assertEquals(-1f, predictiveLeft.targetContentZIndex, 0.001f)
        assertEquals(-1f, predictiveRight.targetContentZIndex, 0.001f)
        assertEquals(1f, modalIn.targetContentZIndex, 0.001f)
        assertEquals(-1f, modalOut.targetContentZIndex, 0.001f)
    }

    @Test
    fun standardMotionSchemeTransitions_preserveZIndexOrderingForRapidNavigation() {
        val scheme = MotionScheme.standard()

        val forward = AppTransitions.forwardHierarchy(scheme, LayoutDirection.Ltr)
        val pop = AppTransitions.popHierarchy(scheme, LayoutDirection.Ltr)
        val forwardRtl = AppTransitions.forwardHierarchy(scheme, LayoutDirection.Rtl)
        val popRtl = AppTransitions.popHierarchy(scheme, LayoutDirection.Rtl)
        val predictive = AppTransitions.predictivePop(scheme, LayoutDirection.Ltr, NavigationEvent.EDGE_LEFT)
        val modalIn = AppTransitions.modalForward(scheme)
        val modalOut = AppTransitions.modalPop(scheme)

        assertEquals(1f, forward.targetContentZIndex, 0.001f)
        assertEquals(-1f, pop.targetContentZIndex, 0.001f)
        assertEquals(1f, forwardRtl.targetContentZIndex, 0.001f)
        assertEquals(-1f, popRtl.targetContentZIndex, 0.001f)
        assertEquals(-1f, predictive.targetContentZIndex, 0.001f)
        assertEquals(1f, modalIn.targetContentZIndex, 0.001f)
        assertEquals(-1f, modalOut.targetContentZIndex, 0.001f)
    }

    @Test
    fun backStackGuards_preventDuplicatePushesAndAccidentalRootOrStalePops() {
        val stack = mutableListOf<Route>(Route.Diary)

        // Cannot pop root
        assertFalse(stack.popSafely())
        assertEquals(listOf(Route.Diary), stack)

        // Push Settings once; rapid duplicate ignored
        assertTrue(stack.pushDistinct(Route.Settings))
        assertFalse(stack.pushDistinct(Route.Settings))
        assertEquals(listOf(Route.Diary, Route.Settings), stack)

        // Stale pop for wrong route ignored
        assertFalse(stack.popSafely(expectedTop = Route.Catalog()))
        assertEquals(listOf(Route.Diary, Route.Settings), stack)

        // Matching pop succeeds; second rapid pop safely ignored
        assertTrue(stack.popSafely(expectedTop = Route.Settings))
        assertFalse(stack.popSafely(expectedTop = Route.Settings))
        assertEquals(listOf(Route.Diary), stack)
    }

    @Test
    fun privacyPolicyRoute_pushesDistinctFromSettingsAndPopsCleanlyBackToSettings() {
        val state = createNavigationState()
        val navigator = AppNavigator(state)

        assertTrue(navigator.pushDistinct(Route.Settings))
        assertTrue(navigator.pushDistinct(Route.PrivacyPolicy))
        assertFalse(navigator.pushDistinct(Route.PrivacyPolicy))
        assertEquals(Route.PrivacyPolicy, navigator.currentTopRoute)
        assertFalse(navigator.isTopLevelRoute)

        // Stale pop for Settings must not dismiss PrivacyPolicy
        assertFalse(navigator.popSafely(Route.Settings))
        assertEquals(Route.PrivacyPolicy, navigator.currentTopRoute)

        // Pop PrivacyPolicy -> returns to Settings
        assertTrue(navigator.popSafely(Route.PrivacyPolicy))
        assertEquals(Route.Settings, navigator.currentTopRoute)

        // Pop Settings -> returns to Diary root
        assertTrue(navigator.popSafely(Route.Settings))
        assertEquals(Route.Diary, navigator.currentTopRoute)
        assertTrue(navigator.isTopLevelRoute)
    }

    @Test
    fun topLevelSwitch_constructsFlatCrossfadeForExpressiveAndStandardSchemes() {
        val expressiveSwitch = AppTransitions.topLevelSwitch(MotionScheme.expressive())
        val standardSwitch = AppTransitions.topLevelSwitch(MotionScheme.standard())

        assertEquals(0f, expressiveSwitch.targetContentZIndex, 0.001f)
        assertEquals(0f, standardSwitch.targetContentZIndex, 0.001f)
    }

    @Test
    fun multiStackNavigator_switchesTabsEmitsReselectAndIsolatesSubRoutes() = runTest(UnconfinedTestDispatcher()) {
        val state = createNavigationState()
        val navigator = AppNavigator(state)
        val reselected = mutableListOf<Route>()
        val collectJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            navigator.reselectEvents.collect { reselected.add(it) }
        }

        // Initial root state on Diary
        assertEquals(Route.Diary, state.topLevelRoute)
        assertEquals(Route.Diary, navigator.currentTopRoute)
        assertTrue(navigator.isTopLevelRoute)
        assertEquals(listOf<NavKey>(Route.Diary), state.getTopLevelRoutesInUse())

        // Reselecting Diary at root emits on reselectEvents
        navigator.selectTopLevel(Route.Diary)
        assertEquals(listOf<Route>(Route.Diary), reselected)

        // Switching to Statistics updates active stack & top-level routes in use
        navigator.selectTopLevel(Route.Statistics)
        assertEquals(Route.Statistics, state.topLevelRoute)
        assertEquals(Route.Statistics, navigator.currentTopRoute)
        assertTrue(navigator.isTopLevelRoute)
        assertEquals(listOf<NavKey>(Route.Diary, Route.Statistics), state.getTopLevelRoutesInUse())

        // Reselecting Statistics at root emits on reselectEvents
        navigator.selectTopLevel(Route.Statistics)
        assertEquals(listOf<Route>(Route.Diary, Route.Statistics), reselected)

        // Pushing sub-route onto Statistics stack isolates it from Diary & Foods
        assertTrue(navigator.pushDistinct(Route.Settings))
        assertFalse(navigator.pushDistinct(Route.Settings))
        assertEquals(Route.Settings, navigator.currentTopRoute)
        assertFalse(navigator.isTopLevelRoute)
        assertEquals(listOf<NavKey>(Route.Diary), state.backStacks.getValue(Route.Diary).toList())
        assertEquals(listOf<NavKey>(Route.Foods), state.backStacks.getValue(Route.Foods).toList())

        // Switching away to Foods preserves Statistics sub-route
        navigator.selectTopLevel(Route.Foods)
        assertEquals(Route.Foods, navigator.currentTopRoute)
        assertTrue(navigator.isTopLevelRoute)
        assertEquals(listOf<NavKey>(Route.Diary, Route.Foods), state.getTopLevelRoutesInUse())

        // Switching back to Statistics restores its sub-route
        navigator.selectTopLevel(Route.Statistics)
        assertEquals(Route.Settings, navigator.currentTopRoute)
        assertFalse(navigator.isTopLevelRoute)

        // Reselecting active Statistics tab while on a sub-route pops to root without emitting reselect
        navigator.selectTopLevel(Route.Statistics)
        assertEquals(Route.Statistics, navigator.currentTopRoute)
        assertTrue(navigator.isTopLevelRoute)
        assertEquals(listOf<Route>(Route.Diary, Route.Statistics), reselected)

        collectJob.cancel()
    }

    @Test
    fun multiStackNavigator_goBack_popsSubRoutesThenExitsThroughDiary() {
        val state = createNavigationState()
        val navigator = AppNavigator(state)

        // Push Catalog on Diary, then switch to Foods and push Settings
        assertTrue(navigator.pushDistinct(Route.Catalog(targetDateIso = "2026-03-30")))
        navigator.selectTopLevel(Route.Foods)
        assertTrue(navigator.pushDistinct(Route.Settings))
        assertEquals(Route.Settings, navigator.currentTopRoute)

        // Back #1: pops Foods sub-route (Settings -> Foods root)
        assertTrue(navigator.goBack())
        assertEquals(Route.Foods, state.topLevelRoute)
        assertEquals(Route.Foods, navigator.currentTopRoute)
        assertTrue(navigator.isTopLevelRoute)

        // Back #2: exits Foods root back through Diary (preserving Diary's Catalog sub-route)
        assertTrue(navigator.goBack())
        assertEquals(Route.Diary, state.topLevelRoute)
        assertEquals(listOf<NavKey>(Route.Diary), state.getTopLevelRoutesInUse())
        assertEquals(Route.Catalog(targetDateIso = "2026-03-30"), navigator.currentTopRoute)
        assertFalse(navigator.isTopLevelRoute)

        // Stale popSafely fails; goBack() pops Catalog back to Diary root
        assertFalse(navigator.popSafely(expectedTop = Route.Settings))
        assertTrue(navigator.goBack())
        assertEquals(Route.Diary, navigator.currentTopRoute)
        assertTrue(navigator.isTopLevelRoute)

        // Back #4 at Diary root returns false (system exit)
        assertFalse(navigator.goBack())
    }

    private fun createNavigationState(): AppNavigationState {
        val topLevelRoute = mutableStateOf<NavKey>(Route.Diary)
        val backStacks: Map<NavKey, NavBackStack<NavKey>> = linkedMapOf(
            Route.Diary to NavBackStack<NavKey>(Route.Diary),
            Route.Statistics to NavBackStack<NavKey>(Route.Statistics),
            Route.Foods to NavBackStack<NavKey>(Route.Foods),
        )
        return AppNavigationState(
            startRoute = Route.Diary,
            topLevelRoute = topLevelRoute,
            backStacks = backStacks,
        )
    }
}
