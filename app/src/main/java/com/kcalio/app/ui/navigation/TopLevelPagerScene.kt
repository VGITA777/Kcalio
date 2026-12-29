package com.kcalio.app.ui.navigation

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.scene.Scene
import androidx.navigation3.scene.SceneStrategy
import androidx.navigation3.scene.SceneStrategyScope
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventDispatcherOwner
import androidx.navigationevent.compose.rememberNavigationEventState

internal const val TOP_LEVEL_ENTRY_KEY = "kcalio_top_level_entry"
internal val TopLevelEntryMetadata: Map<String, Any> = mapOf(TOP_LEVEL_ENTRY_KEY to true)

internal object TopLevelPagerSceneKey

internal fun NavEntry<NavKey>.isTopLevelEntry(): Boolean {
    return metadata[TOP_LEVEL_ENTRY_KEY] == true
}

internal fun Scene<NavKey>.isTopLevelScene(): Boolean {
    return this is TopLevelPagerScene ||
        entries.lastOrNull()?.isTopLevelEntry() == true
}

/**
 * Navigation 3 [Scene] that hosts all top-level destinations (`Diary`, `Stats`, `Foods`) inside
 * a shared [HorizontalPager], keeping each tab's decorated [NavEntry] (`SaveableStateHolder` +
 * isolated `ViewModelStore`) intact while enabling 1:1 horizontal swipe navigation between tabs.
 */
internal data class TopLevelPagerScene(
    override val entries: List<NavEntry<NavKey>>,
    private val pagerState: PagerState,
    private val rootEntriesByRoute: Map<NavKey, NavEntry<NavKey>>,
    private val canGoBackToStartRoute: Boolean,
    private val onGoBackToStartRoute: () -> Unit,
) : Scene<NavKey> {
    override val key: Any = TopLevelPagerSceneKey
    override val previousEntries: List<NavEntry<NavKey>> = emptyList()

    override val content: @Composable () -> Unit = {
        val backEventState = rememberNavigationEventState(currentInfo = NavigationEventInfo.None)
        NavigationBackHandler(
            state = backEventState,
            isBackEnabled = canGoBackToStartRoute,
            onBackCompleted = onGoBackToStartRoute,
        )

        val destinations = TopLevelDestination.entries
        HorizontalPager(
            state = pagerState,
            beyondViewportPageCount = 0,
            key = { index -> destinations[index].name },
            modifier = Modifier.fillMaxSize(),
        ) { pageIndex ->
            val destination = destinations[pageIndex]
            val entry = rootEntriesByRoute[destination.route]
            if (entry != null) {
                val isPageActive = pagerState.settledPage == pageIndex
                val pageDispatcherOwner = rememberNavigationEventDispatcherOwner(
                    enabled = isPageActive,
                )
                CompositionLocalProvider(
                    LocalNavigationEventDispatcherOwner provides pageDispatcherOwner,
                ) {
                    entry.Content()
                }
            }
        }
    }
}

internal class TopLevelPagerSceneStrategy(
    private val pagerState: PagerState,
    private val rootEntriesByRouteProvider: () -> Map<NavKey, NavEntry<NavKey>>,
    private val canGoBackToStartRouteProvider: () -> Boolean,
    private val onGoBackToStartRoute: () -> Unit,
) : SceneStrategy<NavKey> {
    override fun SceneStrategyScope<NavKey>.calculateScene(
        entries: List<NavEntry<NavKey>>,
    ): Scene<NavKey>? {
        val topEntry = entries.lastOrNull() ?: return null
        if (!topEntry.isTopLevelEntry()) return null
        return TopLevelPagerScene(
            entries = listOf(topEntry),
            pagerState = pagerState,
            rootEntriesByRoute = rootEntriesByRouteProvider(),
            canGoBackToStartRoute = canGoBackToStartRouteProvider(),
            onGoBackToStartRoute = onGoBackToStartRoute,
        )
    }
}
