package com.kcalio.app

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputEventHandler
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.SuspendingPointerInputModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsConfiguration
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.ViewModelStoreProvider
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import com.kcalio.app.domain.model.CalorieAdherenceStatus
import com.kcalio.app.domain.model.CalorieBucketPoint
import com.kcalio.app.ui.components.WindowBreakpoints
import com.kcalio.app.ui.navigation.AppNavigationState
import com.kcalio.app.ui.navigation.AppNavigator
import com.kcalio.app.ui.navigation.Route
import com.kcalio.app.ui.statistics.charts.ChartPlotBounds
import com.kcalio.app.ui.statistics.charts.chartAccessibilitySemantics
import com.kcalio.app.ui.statistics.charts.chartScrubGestures
import com.kcalio.app.ui.statistics.charts.hitTestBucketIndex
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.Continuation
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.startCoroutine

@OptIn(ExperimentalCoroutinesApi::class)
class AppNavigationShard2ChallengerTest {

    // =========================================================================
    // 1. AppNavigationState & AppNavigator Edge Cases
    // =========================================================================

    @Test
    fun probe1_restoreSeededStack_initializesDiarySettingsAndPopsCleanly() {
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

        // goBack() pops Settings back to Diary root
        assertTrue(navigator.goBack())
        assertEquals(listOf<NavKey>(Route.Diary), state.backStacks.getValue(Route.Diary).toList())
        assertEquals(Route.Diary, navigator.currentTopRoute)
        assertTrue(navigator.isTopLevelRoute)

        // Second goBack() at Diary root returns false (system exit)
        assertFalse(navigator.goBack())
    }

    @Test
    fun probe1_rapidTabSwitchingAndReselectOnSubRoute_popsWithoutEmittingReselectUntilAtRoot() =
        runTest(UnconfinedTestDispatcher()) {
            val state = createNavigationState()
            val navigator = AppNavigator(state)
            val reselected = mutableListOf<Route>()
            val collectJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                navigator.reselectEvents.collect { reselected.add(it) }
            }

            // Rapid tab switching: Diary -> Stats -> Foods -> Stats -> Diary -> Stats
            navigator.selectTopLevel(Route.Statistics)
            navigator.selectTopLevel(Route.Foods)
            navigator.selectTopLevel(Route.Statistics)
            navigator.selectTopLevel(Route.Diary)
            navigator.selectTopLevel(Route.Statistics)
            assertEquals(Route.Statistics, state.topLevelRoute)
            assertTrue(reselected.isEmpty())

            // Push Settings onto Statistics stack
            assertTrue(navigator.pushDistinct(Route.Settings))
            assertFalse(navigator.isTopLevelRoute)
            assertEquals(Route.Settings, navigator.currentTopRoute)

            // First tap on Statistics tab while Settings is pushed: pops Settings to Statistics root, ZERO reselectEvents
            navigator.selectTopLevel(Route.Statistics)
            assertEquals(Route.Statistics, navigator.currentTopRoute)
            assertTrue(navigator.isTopLevelRoute)
            assertTrue("Reselect must NOT emit when popping sub-route", reselected.isEmpty())

            // Second tap on Statistics tab while already at root: emits Route.Statistics
            navigator.selectTopLevel(Route.Statistics)
            assertEquals(listOf<Route>(Route.Statistics), reselected)

            collectJob.cancel()
        }

    @Test
    fun probe1_crossTabOpenInDiary_popsExistingDiarySubRoutesAndPreservesTargetDateHandoff() {
        // Case A: Diary has [Diary, Catalog(...)] while user is on Statistics
        val stateA = createNavigationState(
            initialSeedRoutes = mapOf(
                Route.Diary to listOf(Route.Diary, Route.Catalog(targetDateIso = "2026-12-20")),
            ),
        )
        val navA = AppNavigator(stateA)
        navA.selectTopLevel(Route.Statistics)
        assertEquals(Route.Statistics, navA.currentTopRoute)

        // Simulate AppNavDisplay.navigateToDiaryDate("2026-12-25")
        val pendingDiaryDateIso = "2026-12-25"
        navA.selectTopLevel(Route.Diary)
        while (!navA.isTopLevelRoute) {
            if (!navA.popSafely()) break
        }
        assertEquals(Route.Diary, stateA.topLevelRoute)
        assertEquals(Route.Diary, navA.currentTopRoute)
        assertTrue(navA.isTopLevelRoute)
        assertEquals(listOf<NavKey>(Route.Diary), stateA.backStacks.getValue(Route.Diary).toList())
        assertEquals("2026-12-25", pendingDiaryDateIso)

        // Case B: Diary has deep sub-stack [Diary, AiEstimator, Settings] while user is on Statistics
        val stateB = createNavigationState(
            initialSeedRoutes = mapOf(
                Route.Diary to listOf(Route.Diary, Route.AiEstimator(), Route.Settings),
            ),
        )
        val navB = AppNavigator(stateB)
        navB.selectTopLevel(Route.Statistics)
        navB.selectTopLevel(Route.Diary)
        while (!navB.isTopLevelRoute) {
            if (!navB.popSafely()) break
        }
        assertEquals(Route.Diary, navB.currentTopRoute)
        assertTrue(navB.isTopLevelRoute)
        assertEquals(listOf<NavKey>(Route.Diary), stateB.backStacks.getValue(Route.Diary).toList())
    }

    @Test
    fun probe1_getTopLevelRoutesInUseAndPopSafelyGuards() {
        val state = createNavigationState()
        val navigator = AppNavigator(state)

        assertEquals(listOf<NavKey>(Route.Diary), state.getTopLevelRoutesInUse())

        navigator.selectTopLevel(Route.Statistics)
        assertEquals(listOf<NavKey>(Route.Diary, Route.Statistics), state.getTopLevelRoutesInUse())

        navigator.selectTopLevel(Route.Foods)
        assertEquals(listOf<NavKey>(Route.Diary, Route.Foods), state.getTopLevelRoutesInUse())

        // Push Catalog on Foods, test popSafely mismatch vs match
        assertTrue(navigator.pushDistinct(Route.Catalog()))
        assertFalse(navigator.popSafely(expectedTop = Route.Settings))
        assertEquals(Route.Catalog(), navigator.currentTopRoute)
        assertTrue(navigator.popSafely(expectedTop = Route.Catalog()))
        assertEquals(Route.Foods, navigator.currentTopRoute)

        // Cannot pop root
        assertFalse(navigator.popSafely(expectedTop = Route.Foods))
        assertFalse(navigator.popSafely())
    }

    @Test
    fun probe1_simultaneousSettingsAcrossAllTabs_isolatesBackStacksAndViewModelStoreProviders() {
        val state = createNavigationState(
            initialSeedRoutes = mapOf(
                Route.Diary to listOf(Route.Diary, Route.Settings),
                Route.Statistics to listOf(Route.Statistics, Route.Settings),
                Route.Foods to listOf(Route.Foods, Route.Settings),
            ),
        )

        // All 3 stacks simultaneously hold Route.Settings
        assertEquals(listOf<NavKey>(Route.Diary, Route.Settings), state.backStacks.getValue(Route.Diary).toList())
        assertEquals(listOf<NavKey>(Route.Statistics, Route.Settings), state.backStacks.getValue(Route.Statistics).toList())
        assertEquals(listOf<NavKey>(Route.Foods, Route.Settings), state.backStacks.getValue(Route.Foods).toList())

        // Verify ViewModelStoreProvider keys matching AppNavigationState.toDecoratedEntries isolate SettingsViewModels
        val rootStore = ViewModelStore()
        val databaseGeneration = 1L
        val settingsContentKey = NavEntry<NavKey>(Route.Settings) {}.contentKey

        val tabProviders = listOf(Route.Diary, Route.Statistics, Route.Foods).associateWith { topRoute ->
            ViewModelStoreProvider(
                parentKey = "kcalio_nav_gen_${databaseGeneration}_${topRoute::class.qualifiedName}",
                parentStore = rootStore,
            )
        }

        val diarySettingsStore = tabProviders.getValue(Route.Diary).getOrCreate(settingsContentKey)
        val statsSettingsStore = tabProviders.getValue(Route.Statistics).getOrCreate(settingsContentKey)
        val foodsSettingsStore = tabProviders.getValue(Route.Foods).getOrCreate(settingsContentKey)

        val diaryVm = ViewModelProvider.create(diarySettingsStore)[DummySettingsViewModel::class.java]
        val statsVm = ViewModelProvider.create(statsSettingsStore)[DummySettingsViewModel::class.java]
        val foodsVm = ViewModelProvider.create(foodsSettingsStore)[DummySettingsViewModel::class.java]

        assertNotEquals("Diary and Stats Settings VMs must be isolated", diaryVm.instanceId, statsVm.instanceId)
        assertNotEquals("Stats and Foods Settings VMs must be isolated", statsVm.instanceId, foodsVm.instanceId)
        assertNotEquals("Diary and Foods Settings VMs must be isolated", diaryVm.instanceId, foodsVm.instanceId)

        // Generation increment creates a separate namespace without colliding with gen 1
        val gen2DiaryProvider = ViewModelStoreProvider(
            parentKey = "kcalio_nav_gen_2_${Route.Diary::class.qualifiedName}",
            parentStore = rootStore,
        )
        val gen2DiaryVm = ViewModelProvider.create(
            gen2DiaryProvider.getOrCreate(settingsContentKey),
        )[DummySettingsViewModel::class.java]
        assertNotEquals(diaryVm.instanceId, gen2DiaryVm.instanceId)

        rootStore.clear()
    }

    // =========================================================================
    // 2. Chart Gesture & Semantics Probes
    // =========================================================================

    @Test
    fun probe2_chartScrubGestures_bucketCountZero_mustSuspendOnPointerEventsInsteadOfSpinning() =
        runTest(UnconfinedTestDispatcher()) {
            // Regression test for ChartInteraction.kt:
            // Checking `if (count <= 0) return@awaitEachGesture` BEFORE `awaitFirstDown()` causes
            // `awaitEachGesture`'s `while (currentContext.isActive)` loop to spin endlessly when
            // all pointers are up (100% CPU freeze / ANR on empty chart touch/hover).
            val selected = mutableListOf<Int>()
            val modifier = Modifier.chartScrubGestures(
                bucketCount = 0,
                plotLeftPxProvider = { 20f },
                plotRightPxProvider = { 320f },
                onSelectIndex = { selected.add(it) },
                onClearSelection = {},
            )

            val element = extractModifierElement(modifier)
            val node = element.create()
            val handler = extractPointerInputHandler(node)

            val scope = FakePointerInputScope(
                viewConfiguration = TestViewConfiguration(touchSlop = 18f),
                maxAwaitCallsWithoutSuspension = 25,
            )

            val job = launch(start = CoroutineStart.UNDISPATCHED) {
                with(handler) {
                    scope.invoke()
                }
            }
            // Deliver a released/hover pointer event (all pointers up)
            scope.sendEvent(
                PointerEvent(
                    changes = listOf(
                        PointerInputChange(
                            id = PointerId(0L),
                            uptimeMillis = 10L,
                            position = Offset(100f, 50f),
                            pressed = false,
                            pressure = 0f,
                            previousUptimeMillis = 0L,
                            previousPosition = Offset(100f, 50f),
                            previousPressed = false,
                            isInitiallyConsumed = false,
                            type = PointerType.Mouse,
                        ),
                    ),
                ),
            )
            val spinDetected = scope.spinLimitHit
            job.cancel()

            assertFalse(
                "chartScrubGestures(bucketCount = 0) spun ${scope.iterationCount} times without suspending!",
                spinDetected,
            )
            assertTrue(selected.isEmpty())
        }

    @Test
    fun probe2_chartScrubGestures_elementUpdateHandlesTimeframeBucketCountChangesCleanly() {
        val leftProvider = { 20f }
        val rightProvider = { 320f }
        val onSelect: (Int) -> Unit = {}
        val onClear: () -> Unit = {}

        val mod30 = Modifier.chartScrubGestures(30, leftProvider, rightProvider, onSelect, onClear)
        val mod7 = Modifier.chartScrubGestures(7, leftProvider, rightProvider, onSelect, onClear)
        val mod30Same = Modifier.chartScrubGestures(30, leftProvider, rightProvider, onSelect, onClear)

        val elem30 = extractModifierElement(mod30)
        val elem7 = extractModifierElement(mod7)
        val elem30Same = extractModifierElement(mod30Same)

        assertEquals(elem30, elem30Same)
        assertNotEquals(elem30, elem7)

        val node = elem30.create()
        elem7.update(node)
        // Updating back to 0 and 13 must not throw
        extractModifierElement(
            Modifier.chartScrubGestures(0, leftProvider, rightProvider, onSelect, onClear),
        ).update(node)
        extractModifierElement(
            Modifier.chartScrubGestures(13, leftProvider, rightProvider, onSelect, onClear),
        ).update(node)
    }

    @Test
    fun probe2_chartAccessibilitySemantics_stepsSafelyAcrossEmptySingleAndMultiBucketSeries() {
        var selectedIndex: Int? = null
        val config = SemanticsConfiguration()
        val mod = Modifier.chartAccessibilitySemantics(
            contentDescription = "Calories chart",
            bucketCount = 13,
            selectedIndex = selectedIndex,
            previousLabel = "Previous",
            nextLabel = "Next",
            clearLabel = "Clear",
            onSelectIndex = { selectedIndex = it },
            onClearSelection = { selectedIndex = null },
            selectedDescription = null,
        )
        applySemanticsToConfig(mod, config)

        val actions = config[SemanticsActions.CustomActions]
        assertEquals(2, actions.size) // Previous + Next (no Clear when null)

        // From null: Next -> 0
        assertTrue(actions[1].action())
        assertEquals(0, selectedIndex)

        // At 0: Previous returns false; Next -> 1
        val configAt0 = SemanticsConfiguration()
        applySemanticsToConfig(
            Modifier.chartAccessibilitySemantics(
                contentDescription = "Calories chart",
                bucketCount = 13,
                selectedIndex = 0,
                previousLabel = "Previous",
                nextLabel = "Next",
                clearLabel = "Clear",
                onSelectIndex = { selectedIndex = it },
                onClearSelection = { selectedIndex = null },
                selectedDescription = "Day 0",
            ),
            configAt0,
        )
        val actionsAt0 = configAt0[SemanticsActions.CustomActions]
        assertEquals(3, actionsAt0.size)
        assertEquals("Day 0", configAt0[SemanticsProperties.StateDescription])
        assertFalse(actionsAt0[0].action()) // Previous at 0
        assertTrue(actionsAt0[1].action()) // Next -> 1
        assertEquals(1, selectedIndex)
        assertTrue(actionsAt0[2].action()) // Clear -> null
        assertEquals(null, selectedIndex)

        // Single-bucket series (count == 1)
        var singleSel: Int? = 0
        val singleConfig = SemanticsConfiguration()
        applySemanticsToConfig(
            Modifier.chartAccessibilitySemantics(
                contentDescription = "Single bucket",
                bucketCount = 1,
                selectedIndex = singleSel,
                previousLabel = "Previous",
                nextLabel = "Next",
                clearLabel = "Clear",
                onSelectIndex = { singleSel = it },
                onClearSelection = { singleSel = null },
            ),
            singleConfig,
        )
        val singleActions = singleConfig[SemanticsActions.CustomActions]
        assertFalse(singleActions[0].action())
        assertFalse(singleActions[1].action())
        assertTrue(singleActions[2].action())
        assertEquals(null, singleSel)

        // bucketCount == 0 emits zero custom actions
        val emptyConfig = SemanticsConfiguration()
        applySemanticsToConfig(
            Modifier.chartAccessibilitySemantics(
                contentDescription = "Empty chart",
                bucketCount = 0,
                selectedIndex = null,
                previousLabel = "Previous",
                nextLabel = "Next",
                clearLabel = "Clear",
                onSelectIndex = {},
                onClearSelection = {},
            ),
            emptyConfig,
        )
        assertFalse(emptyConfig.contains(SemanticsActions.CustomActions))
    }

    @Test
    fun probe2_bucketSwitching_hitTestAndGetOrNullBoundsSafetyAcross90d7d30dAndDegenerateInputs() {
        val bounds = ChartPlotBounds(left = 40f, top = 10f, right = 340f, bottom = 180f)
        val bucket30 = (0 until 30).map { dummyBucket(it) }
        val selected25 = 25
        assertNotNull(bucket30.getOrNull(selected25))

        // Switching to 7D (7 buckets) or 90D (13 buckets): hitTest clamps within [0, count - 1]
        assertEquals(0, hitTestBucketIndex(-100f, 7, bounds))
        assertEquals(6, hitTestBucketIndex(10_000f, 7, bounds))
        assertEquals(12, hitTestBucketIndex(10_000f, 13, bounds))
        assertEquals(-1, hitTestBucketIndex(150f, 0, bounds))
        assertEquals(-1, hitTestBucketIndex(Float.NaN, 7, bounds))
        assertEquals(-1, hitTestBucketIndex(150f, 7, ChartPlotBounds(40f, 10f, 40f, 180f)))
    }

    // =========================================================================
    // 3. Adaptive Breakpoints & WideNavigationRail Layout Thresholds
    // =========================================================================

    @Test
    fun probe3_windowBreakpoints_railAndContentOffsetThresholds() {
        // Compact phone
        val compact = WindowBreakpoints(412.dp, 915.dp)
        assertFalse(compact.useNavigationRail)
        assertFalse(compact.defaultRailExpanded)
        assertFalse(compact.isExpandedTwoPane)

        // Short landscape phone (wide but < 480dp height) -> bottom bar, single pane
        val landscapePhone = WindowBreakpoints(860.dp, 412.dp)
        assertFalse(landscapePhone.useNavigationRail)
        assertFalse(landscapePhone.defaultRailExpanded)
        assertFalse(landscapePhone.isExpandedTwoPane)

        // Medium tablet (600..839dp) -> collapsed rail
        val medium = WindowBreakpoints(700.dp, 900.dp)
        assertTrue(medium.useNavigationRail)
        assertFalse(medium.defaultRailExpanded)
        val mediumContent = medium.withContentWidthOffset(96.dp)
        assertEquals(604.dp, mediumContent.widthDp)
        assertTrue(mediumContent.isWideSinglePane)
        assertFalse(mediumContent.isExpandedTwoPane)

        // Expanded just above 840dp (860dp) with collapsed rail (96dp) -> content 764dp adapts to single-pane
        val expandedEdge = WindowBreakpoints(860.dp, 800.dp)
        assertTrue(expandedEdge.useNavigationRail)
        assertFalse(expandedEdge.defaultRailExpanded)
        assertFalse(expandedEdge.withContentWidthOffset(96.dp).isExpandedTwoPane)

        // Large desktop (1200dp) -> rail expanded by default (220dp), content 980dp remains two-pane
        val large = WindowBreakpoints(1200.dp, 800.dp)
        assertTrue(large.useNavigationRail)
        assertTrue(large.defaultRailExpanded)
        val largeContent = large.withContentWidthOffset(220.dp)
        assertEquals(980.dp, largeContent.widthDp)
        assertTrue(largeContent.isExpandedTwoPane)
        assertFalse(largeContent.isLargeWindow)

        // Large desktop at 1420dp -> content 1200dp stays isLargeWindow
        val xlarge = WindowBreakpoints(1420.dp, 900.dp)
        assertTrue(xlarge.withContentWidthOffset(220.dp).isLargeWindow)
    }

    // =========================================================================
    // Helpers
    // =========================================================================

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

    private fun dummyBucket(idx: Int): CalorieBucketPoint {
        val day = LocalDate.of(2026, 3, 1).plusDays(idx.toLong()).toString()
        return CalorieBucketPoint(
            startDateIso = day,
            endDateIso = day,
            avgKcal = 2000.0,
            totalKcal = 2000.0,
            goalKcal = 2000,
            loggedDaysCount = 1,
            totalDaysCount = 1,
            avgProteinG = 150.0,
            avgCarbsG = 200.0,
            avgFatG = 67.0,
            status = CalorieAdherenceStatus.ON_TARGET,
        )
    }

    @Suppress("UNCHECKED_CAST")
    private fun extractModifierElement(modifier: Modifier): ModifierNodeElement<Modifier.Node> {
        var found: ModifierNodeElement<Modifier.Node>? = null
        modifier.any { elem ->
            if (elem is ModifierNodeElement<*>) {
                found = elem as ModifierNodeElement<Modifier.Node>
                true
            } else {
                false
            }
        }
        return requireNotNull(found) { "Expected ModifierNodeElement in modifier chain" }
    }

    private fun extractPointerInputHandler(node: Modifier.Node): PointerInputEventHandler {
        val field = node.javaClass.getDeclaredField("pointerInputNode").apply { isAccessible = true }
        val pointerNode = field.get(node) as SuspendingPointerInputModifierNode
        return pointerNode.pointerInputEventHandler
    }

    private fun applySemanticsToConfig(modifier: Modifier, config: SemanticsConfiguration) {
        modifier.foldIn(Unit) { _, element ->
            val propMethod = element.javaClass.methods.firstOrNull { it.name == "getSemanticsConfiguration" }
            if (propMethod != null) {
                val src = propMethod.invoke(element) as SemanticsConfiguration
                for ((key, value) in src) {
                    @Suppress("UNCHECKED_CAST")
                    config[key as androidx.compose.ui.semantics.SemanticsPropertyKey<Any?>] = value
                }
            }
        }
    }

    class DummySettingsViewModel : ViewModel() {
        val instanceId: Int = nextId.incrementAndGet()

        companion object {
            private val nextId = AtomicInteger(0)
        }
    }

    private class TestViewConfiguration(
        override val touchSlop: Float,
    ) : ViewConfiguration {
        override val longPressTimeoutMillis: Long = 400L
        override val doubleTapTimeoutMillis: Long = 300L
        override val doubleTapMinTimeMillis: Long = 40L
        override val minimumTouchTargetSize: DpSize = DpSize(48.dp, 48.dp)
    }

    private class FakePointerInputScope(
        override val viewConfiguration: ViewConfiguration,
        private val maxAwaitCallsWithoutSuspension: Int = Int.MAX_VALUE,
    ) : PointerInputScope {
        override val density: Float = 1f
        override val fontScale: Float = 1f
        override val size: IntSize = IntSize(400, 200)
        override var interceptOutOfBoundsChildEvents: Boolean = false

        var iterationCount: Int = 0
            private set
        var spinLimitHit: Boolean = false
            private set

        private var pendingContinuation: Continuation<PointerEvent>? = null
        private var currentEventState: PointerEvent = PointerEvent(emptyList())

        fun sendEvent(event: PointerEvent) {
            currentEventState = event
            val cont = pendingContinuation
            pendingContinuation = null
            cont?.resumeWith(Result.success(event))
        }

        override suspend fun <R> awaitPointerEventScope(
            block: suspend AwaitPointerEventScope.() -> R,
        ): R = suspendCancellableCoroutine { outerCont ->
            val scope = object : AwaitPointerEventScope, Continuation<R> {
                override val context: CoroutineContext
                    get() = EmptyCoroutineContext
                override val density: Float get() = this@FakePointerInputScope.density
                override val fontScale: Float get() = this@FakePointerInputScope.fontScale
                override val size: IntSize get() = this@FakePointerInputScope.size
                override val viewConfiguration: ViewConfiguration
                    get() = this@FakePointerInputScope.viewConfiguration
                override val currentEvent: PointerEvent
                    get() {
                        iterationCount++
                        if (iterationCount > maxAwaitCallsWithoutSuspension) {
                            spinLimitHit = true
                            throw CancellationException("Infinite awaitEachGesture spin detected")
                        }
                        return this@FakePointerInputScope.currentEventState
                    }

                override suspend fun awaitPointerEvent(pass: PointerEventPass): PointerEvent {
                    iterationCount = 0
                    return suspendCancellableCoroutine { cont ->
                        pendingContinuation = cont
                    }
                }

                override fun resumeWith(result: Result<R>) {
                    outerCont.resumeWith(result)
                }
            }
            block.startCoroutine(scope, scope)
        }
    }
}
