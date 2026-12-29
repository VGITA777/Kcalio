package com.kcalio.app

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
import com.kcalio.app.ui.components.WindowBreakpoints
import com.kcalio.app.ui.statistics.charts.chartAccessibilitySemantics
import com.kcalio.app.ui.statistics.charts.chartScrubGestures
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
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.Continuation
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.startCoroutine

@OptIn(ExperimentalCoroutinesApi::class)
class AppNavigationShard2ChallengerTest {

    // =========================================================================
    // 1. Chart Gesture & Semantics Probes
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

        val mod30 = Modifier.chartScrubGestures(30, leftProvider, rightProvider, onSelect)
        val mod7 = Modifier.chartScrubGestures(7, leftProvider, rightProvider, onSelect)
        val mod30Same = Modifier.chartScrubGestures(30, leftProvider, rightProvider, onSelect)

        val elem30 = extractModifierElement(mod30)
        val elem7 = extractModifierElement(mod7)
        val elem30Same = extractModifierElement(mod30Same)

        assertEquals(elem30, elem30Same)
        assertNotEquals(elem30, elem7)

        val node = elem30.create()
        val resetCalls = installResetPointerInputSpy(node)

        // Updating with identical bucketCount (30 -> 30) must NOT reset pointer input handler.
        elem30Same.update(node)
        assertEquals(0, resetCalls.get())

        // Updating bucketCount (30 -> 7 -> 0 -> 13) must invoke resetPointerInputHandler() each time.
        elem7.update(node)
        assertEquals(1, resetCalls.get())

        extractModifierElement(
            Modifier.chartScrubGestures(0, leftProvider, rightProvider, onSelect),
        ).update(node)
        assertEquals(2, resetCalls.get())

        extractModifierElement(
            Modifier.chartScrubGestures(13, leftProvider, rightProvider, onSelect),
        ).update(node)
        assertEquals(3, resetCalls.get())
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

        assertEquals(listOf("Calories chart"), config[SemanticsProperties.ContentDescription])
        val actions = config[SemanticsActions.CustomActions]
        assertEquals(2, actions.size) // Previous + Next (no Clear when null)

        // From null: Next -> 0
        assertTrue(actions[1].action())
        assertEquals(0, selectedIndex)

        // From null: Previous -> last bucket (12)
        val configNullPrev = SemanticsConfiguration()
        var nullPrevSelected: Int? = null
        applySemanticsToConfig(
            Modifier.chartAccessibilitySemantics(
                contentDescription = "Calories chart",
                bucketCount = 13,
                selectedIndex = null,
                previousLabel = "Previous",
                nextLabel = "Next",
                clearLabel = "Clear",
                onSelectIndex = { nullPrevSelected = it },
                onClearSelection = { nullPrevSelected = null },
            ),
            configNullPrev,
        )
        assertTrue(configNullPrev[SemanticsActions.CustomActions][0].action())
        assertEquals(12, nullPrevSelected)

        // At 0: Previous returns false; Next -> 1; Clear -> null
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
        assertEquals(listOf("Calories chart"), configAt0[SemanticsProperties.ContentDescription])
        val actionsAt0 = configAt0[SemanticsActions.CustomActions]
        assertEquals(3, actionsAt0.size)
        assertEquals("Day 0", configAt0[SemanticsProperties.StateDescription])
        assertFalse(actionsAt0[0].action()) // Previous at 0
        assertTrue(actionsAt0[1].action()) // Next -> 1
        assertEquals(1, selectedIndex)
        assertTrue(actionsAt0[2].action()) // Clear -> null
        assertEquals(null, selectedIndex)

        // At last bucket (12): Next returns false; Previous -> 11
        var atLastSelected: Int? = 12
        val configAtLast = SemanticsConfiguration()
        applySemanticsToConfig(
            Modifier.chartAccessibilitySemantics(
                contentDescription = "Calories chart",
                bucketCount = 13,
                selectedIndex = atLastSelected,
                previousLabel = "Previous",
                nextLabel = "Next",
                clearLabel = "Clear",
                onSelectIndex = { atLastSelected = it },
                onClearSelection = { atLastSelected = null },
                selectedDescription = "Day 12",
            ),
            configAtLast,
        )
        val actionsAtLast = configAtLast[SemanticsActions.CustomActions]
        assertEquals(listOf("Calories chart"), configAtLast[SemanticsProperties.ContentDescription])
        assertEquals("Day 12", configAtLast[SemanticsProperties.StateDescription])
        assertFalse(actionsAtLast[1].action()) // Next at last
        assertTrue(actionsAtLast[0].action()) // Previous -> 11
        assertEquals(11, atLastSelected)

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
        assertEquals(listOf("Single bucket"), singleConfig[SemanticsProperties.ContentDescription])
        val singleActions = singleConfig[SemanticsActions.CustomActions]
        assertFalse(singleActions[0].action())
        assertFalse(singleActions[1].action())
        assertTrue(singleActions[2].action())
        assertEquals(null, singleSel)

        // bucketCount == 0 emits content description and zero custom actions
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
        assertEquals(listOf("Empty chart"), emptyConfig[SemanticsProperties.ContentDescription])
        assertFalse(emptyConfig.contains(SemanticsActions.CustomActions))
    }

    // =========================================================================
    // 2. Adaptive Breakpoints & WideNavigationRail Layout Thresholds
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

    @Suppress("UNCHECKED_CAST", "ModifierFactoryExtensionFunction", "ModifierFactoryReturnType")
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

    private fun installResetPointerInputSpy(node: Modifier.Node): AtomicInteger {
        val field = node.javaClass.getDeclaredField("pointerInputNode").apply { isAccessible = true }
        val realNode = field.get(node) as SuspendingPointerInputModifierNode
        val resetCalls = AtomicInteger(0)
        val spy = Proxy.newProxyInstance(
            SuspendingPointerInputModifierNode::class.java.classLoader,
            arrayOf(SuspendingPointerInputModifierNode::class.java),
        ) { _, method, args ->
            if (method.name == "resetPointerInputHandler") {
                resetCalls.incrementAndGet()
            }
            if (args != null) {
                method.invoke(realNode, *args)
            } else {
                method.invoke(realNode)
            }
        } as SuspendingPointerInputModifierNode
        field.set(node, spy)
        return resetCalls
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
