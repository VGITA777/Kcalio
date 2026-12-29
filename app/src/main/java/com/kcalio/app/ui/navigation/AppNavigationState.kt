package com.kcalio.app.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSerializable
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewmodel.compose.rememberViewModelStoreProvider
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberDecoratedNavEntries
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.runtime.serialization.NavKeySerializer
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

@Composable
fun rememberAppNavigationState(
    startRoute: Route = Route.Diary,
    topLevelRoutes: Set<Route> = TopLevelDestination.entries.mapTo(linkedSetOf()) { it.route },
    databaseGeneration: Long = 0L,
    initialSeedRoutes: Map<Route, List<Route>> = emptyMap(),
): AppNavigationState {
    require(startRoute in topLevelRoutes) {
        "startRoute ($startRoute) must be included in topLevelRoutes ($topLevelRoutes)."
    }

    val topLevelRoute = rememberSerializable<NavKey>(
        stateSerializer = NavKeySerializer(),
    ) {
        mutableStateOf(startRoute)
    }

    val backStacks: Map<NavKey, NavBackStack<NavKey>> = topLevelRoutes.associateWith { key ->
        val seed = initialSeedRoutes[key].orEmpty()
        if (seed.isNotEmpty()) {
            rememberNavBackStack(*seed.toTypedArray())
        } else {
            rememberNavBackStack(key)
        }
    }

    return remember(startRoute, topLevelRoutes, databaseGeneration) {
        AppNavigationState(
            startRoute = startRoute,
            topLevelRoute = topLevelRoute,
            backStacks = backStacks,
        )
    }
}

class AppNavigationState(
    val startRoute: NavKey,
    topLevelRoute: MutableState<NavKey>,
    val backStacks: Map<NavKey, NavBackStack<NavKey>>,
) {
    var topLevelRoute: NavKey by topLevelRoute

    val currentTopRoute: Route
        get() {
            val stack = backStacks[topLevelRoute]
            return (stack?.lastOrNull() ?: topLevelRoute) as Route
        }

    val isTopLevelRoute: Boolean
        get() {
            val stack = backStacks[topLevelRoute] ?: return false
            return stack.size == 1 && stack.lastOrNull() == topLevelRoute
        }

    @Composable
    fun toDecoratedEntries(
        databaseGeneration: Long = 0L,
        entryProvider: (NavKey) -> NavEntry<NavKey>,
    ): List<NavEntry<NavKey>> = toDecoratedNavigationEntries(
        databaseGeneration = databaseGeneration,
        entryProvider = entryProvider,
    ).activeEntries

    @Composable
    internal fun toDecoratedNavigationEntries(
        databaseGeneration: Long = 0L,
        entryProvider: (NavKey) -> NavEntry<NavKey>,
    ): DecoratedNavigationEntries {
        val decoratedEntries = backStacks.mapValues { (topRoute, stack) ->
            key(topRoute) {
                val tabViewModelStoreProvider = rememberViewModelStoreProvider(
                    key = "kcalio_nav_gen_${databaseGeneration}_${topRoute::class.qualifiedName}",
                )
                val decorators = listOf(
                    rememberSaveableStateHolderNavEntryDecorator<NavKey>(),
                    rememberViewModelStoreNavEntryDecorator<NavKey>(tabViewModelStoreProvider),
                )
                rememberDecoratedNavEntries(
                    backStack = stack,
                    entryDecorators = decorators,
                    entryProvider = entryProvider,
                )
            }
        }

        val activeEntries = getTopLevelRoutesInUse()
            .flatMap { decoratedEntries[it] ?: emptyList() }
        val rootEntriesByTopLevel = buildMap(decoratedEntries.size) {
            decoratedEntries.forEach { (topRoute, entries) ->
                val rootEntry = entries.firstOrNull()
                if (rootEntry != null) {
                    put(topRoute, rootEntry)
                }
            }
        }

        return DecoratedNavigationEntries(
            activeEntries = activeEntries,
            rootEntriesByTopLevel = rootEntriesByTopLevel,
        )
    }

    fun getTopLevelRoutesInUse(): List<NavKey> =
        if (topLevelRoute == startRoute) {
            listOf(startRoute)
        } else {
            listOf(startRoute, topLevelRoute)
        }
}

internal data class DecoratedNavigationEntries(
    val activeEntries: List<NavEntry<NavKey>>,
    val rootEntriesByTopLevel: Map<NavKey, NavEntry<NavKey>>,
)

class AppNavigator(
    val state: AppNavigationState,
) {
    private val _reselectEvents = MutableSharedFlow<Route>(extraBufferCapacity = 1)
    val reselectEvents: SharedFlow<Route> = _reselectEvents.asSharedFlow()

    val currentTopRoute: Route
        get() = state.currentTopRoute

    val isTopLevelRoute: Boolean
        get() = state.isTopLevelRoute

    fun selectTopLevel(route: Route) {
        val stack = state.backStacks[route] ?: return
        if (state.topLevelRoute == route) {
            if (stack.size <= 1) {
                _reselectEvents.tryEmit(route)
            } else {
                while (stack.size > 1) {
                    stack.removeAt(stack.lastIndex)
                }
            }
        } else {
            state.topLevelRoute = route
        }
    }

    fun pushDistinct(route: Route): Boolean {
        val stack = state.backStacks[state.topLevelRoute] ?: return false
        return stack.pushDistinct(route)
    }

    fun popSafely(expectedTop: Route? = null): Boolean {
        val stack = state.backStacks[state.topLevelRoute] ?: return false
        return stack.popSafely(expectedTop)
    }

    fun goBack(): Boolean {
        val currentStack = state.backStacks[state.topLevelRoute] ?: return false
        if (currentStack.size > 1) {
            return currentStack.popSafely()
        }
        if (state.topLevelRoute != state.startRoute) {
            state.topLevelRoute = state.startRoute
            return true
        }
        return false
    }
}
