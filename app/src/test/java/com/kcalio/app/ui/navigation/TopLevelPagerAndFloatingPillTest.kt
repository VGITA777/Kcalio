package com.kcalio.app.ui.navigation

import androidx.compose.foundation.pager.PagerState
import androidx.compose.ui.unit.LayoutDirection
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.scene.SceneStrategyScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class TopLevelPagerAndFloatingPillTest {

    @Test
    fun topLevelDestination_indexMappingAndClamping_areConsistent() {
        assertEquals(0, TopLevelDestination.indexOf(Route.Diary))
        assertEquals(1, TopLevelDestination.indexOf(Route.Statistics))
        assertEquals(2, TopLevelDestination.indexOf(Route.Foods))
        // Sub-routes safely fall back to Diary (index 0)
        assertEquals(0, TopLevelDestination.indexOf(Route.Settings))
        assertEquals(0, TopLevelDestination.indexOf(Route.Catalog()))

        assertEquals(TopLevelDestination.DIARY, TopLevelDestination.fromIndex(-5))
        assertEquals(TopLevelDestination.DIARY, TopLevelDestination.fromIndex(0))
        assertEquals(TopLevelDestination.STATS, TopLevelDestination.fromIndex(1))
        assertEquals(TopLevelDestination.FOODS, TopLevelDestination.fromIndex(2))
        assertEquals(TopLevelDestination.FOODS, TopLevelDestination.fromIndex(99))
    }

    @Test
    fun computeFloatingPillIndicatorLeftPx_tracksFractionInLtrAndRtl() {
        val totalWidth = 300f
        val itemCount = 3

        // LTR: index 0 -> 0f, 0.5 -> 50f, 1 -> 100f, 1.5 -> 150f, 2 -> 200f
        assertEquals(0f, computeFloatingPillIndicatorLeftPx(totalWidth, itemCount, 0f, LayoutDirection.Ltr), 0.001f)
        assertEquals(50f, computeFloatingPillIndicatorLeftPx(totalWidth, itemCount, 0.5f, LayoutDirection.Ltr), 0.001f)
        assertEquals(100f, computeFloatingPillIndicatorLeftPx(totalWidth, itemCount, 1f, LayoutDirection.Ltr), 0.001f)
        assertEquals(150f, computeFloatingPillIndicatorLeftPx(totalWidth, itemCount, 1.5f, LayoutDirection.Ltr), 0.001f)
        assertEquals(200f, computeFloatingPillIndicatorLeftPx(totalWidth, itemCount, 2f, LayoutDirection.Ltr), 0.001f)

        // RTL: index 0 is rightmost (200f), index 1 is center (100f), index 2 is leftmost (0f)
        assertEquals(200f, computeFloatingPillIndicatorLeftPx(totalWidth, itemCount, 0f, LayoutDirection.Rtl), 0.001f)
        assertEquals(150f, computeFloatingPillIndicatorLeftPx(totalWidth, itemCount, 0.5f, LayoutDirection.Rtl), 0.001f)
        assertEquals(100f, computeFloatingPillIndicatorLeftPx(totalWidth, itemCount, 1f, LayoutDirection.Rtl), 0.001f)
        assertEquals(50f, computeFloatingPillIndicatorLeftPx(totalWidth, itemCount, 1.5f, LayoutDirection.Rtl), 0.001f)
        assertEquals(0f, computeFloatingPillIndicatorLeftPx(totalWidth, itemCount, 2f, LayoutDirection.Rtl), 0.001f)

        // Out-of-bounds and degenerate values clamp safely without NaN
        assertEquals(0f, computeFloatingPillIndicatorLeftPx(totalWidth, itemCount, -1.5f, LayoutDirection.Ltr), 0.001f)
        assertEquals(200f, computeFloatingPillIndicatorLeftPx(totalWidth, itemCount, 9f, LayoutDirection.Ltr), 0.001f)
        assertEquals(0f, computeFloatingPillIndicatorLeftPx(totalWidth, itemCount, Float.NaN, LayoutDirection.Ltr), 0.001f)
        assertEquals(0f, computeFloatingPillIndicatorLeftPx(0f, itemCount, 1f, LayoutDirection.Ltr), 0.001f)
        assertEquals(0f, computeFloatingPillIndicatorLeftPx(totalWidth, 0, 1f, LayoutDirection.Ltr), 0.001f)
    }

    @Test
    fun resolveNearestDestinationIndex_handlesMidpointsAndClamping() {
        assertEquals(0, resolveNearestDestinationIndex(0f, 3))
        assertEquals(0, resolveNearestDestinationIndex(0.49f, 3))
        assertEquals(1, resolveNearestDestinationIndex(0.51f, 3))
        assertEquals(1, resolveNearestDestinationIndex(1.49f, 3))
        assertEquals(2, resolveNearestDestinationIndex(1.51f, 3))
        assertEquals(0, resolveNearestDestinationIndex(-2f, 3))
        assertEquals(2, resolveNearestDestinationIndex(10f, 3))
        assertEquals(0, resolveNearestDestinationIndex(Float.NaN, 3))
        assertEquals(0, resolveNearestDestinationIndex(1f, 0))
    }

    @Test
    fun topLevelPagerSceneStrategy_matchesTopLevelRoutesAndYieldsForSubRoutes() {
        val pagerState = PagerState(currentPage = 0, currentPageOffsetFraction = 0f) { 3 }
        val diaryEntry = NavEntry<NavKey>(key = Route.Diary, metadata = TopLevelEntryMetadata) {}
        val statsEntry = NavEntry<NavKey>(key = Route.Statistics, metadata = TopLevelEntryMetadata) {}
        val foodsEntry = NavEntry<NavKey>(key = Route.Foods, metadata = TopLevelEntryMetadata) {}
        val settingsEntry = NavEntry<NavKey>(key = Route.Settings) {}
        val catalogEntry = NavEntry<NavKey>(key = Route.Catalog()) {}

        val rootEntries = mapOf<NavKey, NavEntry<NavKey>>(
            Route.Diary to diaryEntry,
            Route.Statistics to statsEntry,
            Route.Foods to foodsEntry,
        )
        var canGoBack = false
        val strategy = TopLevelPagerSceneStrategy(
            pagerState = pagerState,
            rootEntriesByRouteProvider = { rootEntries },
            canGoBackToStartRouteProvider = { canGoBack },
            onGoBackToStartRoute = {},
        )
        val scope = SceneStrategyScope<NavKey>()

        // Empty list returns null
        assertNull(with(strategy) { scope.calculateScene(emptyList()) })

        // Top-level Diary returns TopLevelPagerScene with stable key and empty previousEntries
        val diaryScene = with(strategy) { scope.calculateScene(listOf(diaryEntry)) }
        assertNotNull(diaryScene)
        assertSame(TopLevelPagerSceneKey, diaryScene!!.key)
        assertTrue(diaryScene.isTopLevelScene())
        assertTrue(diaryScene.previousEntries.isEmpty())
        assertEquals(listOf(diaryEntry), diaryScene.entries)

        // Switching to Statistics keeps the exact same Scene key so NavDisplay does not tear down the pager
        canGoBack = true
        val statsScene = with(strategy) { scope.calculateScene(listOf(diaryEntry, statsEntry)) }
        assertNotNull(statsScene)
        assertSame(TopLevelPagerSceneKey, statsScene!!.key)
        assertTrue(statsScene.isTopLevelScene())
        assertTrue(statsScene.previousEntries.isEmpty())
        assertEquals(listOf(statsEntry), statsScene.entries)

        // Sub-routes return null so NavDisplay falls back to SinglePaneScene for hierarchical push/pop & predictive back
        assertNull(with(strategy) { scope.calculateScene(listOf(diaryEntry, statsEntry, settingsEntry)) })
        assertNull(with(strategy) { scope.calculateScene(listOf(diaryEntry, catalogEntry)) })
        assertFalse(settingsEntry.isTopLevelEntry())
        assertTrue(diaryEntry.isTopLevelEntry())
    }
}
