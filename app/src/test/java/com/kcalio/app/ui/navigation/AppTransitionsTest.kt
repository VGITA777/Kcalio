package com.kcalio.app.ui.navigation

import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MotionScheme
import androidx.compose.ui.unit.LayoutDirection
import androidx.navigationevent.NavigationEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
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
}
