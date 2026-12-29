package com.kcalio.app.ui.statistics.charts

import android.animation.ValueAnimator
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.SuspendingPointerInputModifierNode
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onVisibilityChanged
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs

fun Modifier.chartScrubGestures(
    bucketCount: Int,
    plotLeftPxProvider: () -> Float,
    plotRightPxProvider: () -> Float,
    onSelectIndex: (Int) -> Unit,
    onClearSelection: () -> Unit,
): Modifier = this then ChartScrubGesturesElement(
    bucketCount = bucketCount,
    plotLeftPxProvider = plotLeftPxProvider,
    plotRightPxProvider = plotRightPxProvider,
    onSelectIndex = onSelectIndex,
    onClearSelection = onClearSelection,
)

private class ChartScrubGesturesElement(
    private val bucketCount: Int,
    private val plotLeftPxProvider: () -> Float,
    private val plotRightPxProvider: () -> Float,
    private val onSelectIndex: (Int) -> Unit,
    private val onClearSelection: () -> Unit,
) : ModifierNodeElement<ChartScrubGesturesNode>() {

    override fun create(): ChartScrubGesturesNode = ChartScrubGesturesNode(
        bucketCount = bucketCount,
        plotLeftPxProvider = plotLeftPxProvider,
        plotRightPxProvider = plotRightPxProvider,
        onSelectIndex = onSelectIndex,
        onClearSelection = onClearSelection,
    )

    override fun update(node: ChartScrubGesturesNode) {
        node.updateParams(
            bucketCount = bucketCount,
            plotLeftPxProvider = plotLeftPxProvider,
            plotRightPxProvider = plotRightPxProvider,
            onSelectIndex = onSelectIndex,
            onClearSelection = onClearSelection,
        )
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "chartScrubGestures"
        properties["bucketCount"] = bucketCount
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ChartScrubGesturesElement) return false
        return bucketCount == other.bucketCount &&
            plotLeftPxProvider === other.plotLeftPxProvider &&
            plotRightPxProvider === other.plotRightPxProvider &&
            onSelectIndex === other.onSelectIndex &&
            onClearSelection === other.onClearSelection
    }

    override fun hashCode(): Int {
        var result = bucketCount
        result = 31 * result + plotLeftPxProvider.hashCode()
        result = 31 * result + plotRightPxProvider.hashCode()
        result = 31 * result + onSelectIndex.hashCode()
        result = 31 * result + onClearSelection.hashCode()
        return result
    }
}

private class ChartScrubGesturesNode(
    private var bucketCount: Int,
    private var plotLeftPxProvider: () -> Float,
    private var plotRightPxProvider: () -> Float,
    private var onSelectIndex: (Int) -> Unit,
    private var onClearSelection: () -> Unit,
) : DelegatingNode(), CompositionLocalConsumerModifierNode {

    private val pointerInputNode = delegate(
        SuspendingPointerInputModifierNode {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val count = bucketCount
                if (count <= 0) return@awaitEachGesture
                val touchSlop = currentValueOf(LocalViewConfiguration).touchSlop
                val haptic = currentValueOf(LocalHapticFeedback)

                val plotLeft = plotLeftPxProvider()
                val plotRight = plotRightPxProvider()
                if (plotRight <= plotLeft) return@awaitEachGesture
                val bounds = ChartPlotBounds(
                    left = plotLeft,
                    top = 0f,
                    right = plotRight,
                    bottom = 0f,
                )

                var isScrubbing = false
                var lastReportedIndex = -1
                var lastX = down.position.x

                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Main)
                    val change = event.changes.firstOrNull { it.id == down.id }
                        ?: event.changes.firstOrNull()
                        ?: break

                    if (!change.pressed) {
                        if (!isScrubbing && !change.isConsumed) {
                            val tapIndex = hitTestBucketIndex(change.position.x, count, bounds)
                            if (tapIndex >= 0) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelectIndex(tapIndex)
                                change.consume()
                            }
                        }
                        break
                    }

                    if (!isScrubbing && change.isConsumed) {
                        // Parent container (e.g. vertical LazyColumn) already claimed the gesture.
                        return@awaitEachGesture
                    }

                    if (change.positionChanged()) {
                        lastX = change.position.x
                        val dx = abs(change.position.x - down.position.x)
                        val dy = abs(change.position.y - down.position.y)

                        if (!isScrubbing) {
                            if (dy > touchSlop && dy > dx) {
                                // Yield vertical drags to parent scroll container.
                                return@awaitEachGesture
                            }
                            if (dx > touchSlop && dx >= dy) {
                                isScrubbing = true
                                change.consume()
                                val idx = hitTestBucketIndex(lastX, count, bounds)
                                if (idx >= 0 && idx != lastReportedIndex) {
                                    lastReportedIndex = idx
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onSelectIndex(idx)
                                }
                            }
                        } else {
                            change.consume()
                            val idx = hitTestBucketIndex(lastX, count, bounds)
                            if (idx >= 0 && idx != lastReportedIndex) {
                                lastReportedIndex = idx
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelectIndex(idx)
                            }
                        }
                    }
                }
            }
        },
    )

    fun updateParams(
        bucketCount: Int,
        plotLeftPxProvider: () -> Float,
        plotRightPxProvider: () -> Float,
        onSelectIndex: (Int) -> Unit,
        onClearSelection: () -> Unit,
    ) {
        val countChanged = this.bucketCount != bucketCount
        this.bucketCount = bucketCount
        this.plotLeftPxProvider = plotLeftPxProvider
        this.plotRightPxProvider = plotRightPxProvider
        this.onSelectIndex = onSelectIndex
        this.onClearSelection = onClearSelection
        if (countChanged) {
            pointerInputNode.resetPointerInputHandler()
        }
    }
}

fun Modifier.chartAccessibilitySemantics(
    contentDescription: String,
    bucketCount: Int,
    selectedIndex: Int?,
    previousLabel: String,
    nextLabel: String,
    clearLabel: String,
    onSelectIndex: (Int) -> Unit,
    onClearSelection: () -> Unit,
    selectedDescription: String? = null,
): Modifier = semantics {
    this.contentDescription = contentDescription
    if (selectedIndex != null && selectedDescription != null) {
        this.stateDescription = selectedDescription
    }
    if (bucketCount > 0) {
        val actions = ArrayList<CustomAccessibilityAction>(3)
        actions.add(
            CustomAccessibilityAction(previousLabel) {
                val target = when {
                    selectedIndex == null -> bucketCount - 1
                    selectedIndex > 0 -> selectedIndex - 1
                    else -> 0
                }
                if (target != selectedIndex) {
                    onSelectIndex(target)
                    true
                } else {
                    false
                }
            },
        )
        actions.add(
            CustomAccessibilityAction(nextLabel) {
                val target = when {
                    selectedIndex == null -> 0
                    selectedIndex < bucketCount - 1 -> selectedIndex + 1
                    else -> bucketCount - 1
                }
                if (target != selectedIndex) {
                    onSelectIndex(target)
                    true
                } else {
                    false
                }
            },
        )
        if (selectedIndex != null) {
            actions.add(
                CustomAccessibilityAction(clearLabel) {
                    onClearSelection()
                    true
                },
            )
        }
        customActions = actions
    }
}

internal fun areSystemAnimatorsEnabled(): Boolean =
    runCatching { ValueAnimator.areAnimatorsEnabled() }.getOrDefault(true)

internal class ChartRevealController(
    private val animatable: Animatable<Float, AnimationVector1D>,
    private val animationsEnabled: Boolean,
) {
    private var hasStarted: Boolean = !animationsEnabled
    val value: Float
        get() = animatable.value

    fun triggerIfNeeded(
        scope: CoroutineScope,
        animationSpec: AnimationSpec<Float>,
    ) {
        if (hasStarted) return
        hasStarted = true
        if (!animationsEnabled) return
        scope.launch {
            animatable.animateTo(
                targetValue = 1f,
                animationSpec = animationSpec,
            )
        }
    }
}

@Composable
internal fun rememberChartRevealController(): ChartRevealController {
    val animationsEnabled = remember { areSystemAnimatorsEnabled() }
    return remember(animationsEnabled) {
        ChartRevealController(
            animatable = Animatable(if (animationsEnabled) 0f else 1f),
            animationsEnabled = animationsEnabled,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun Modifier.onChartVisibilityReveal(
    controller: ChartRevealController,
    minFractionVisible: Float = 0.01f,
): Modifier {
    val scope = rememberCoroutineScope()
    val revealSpec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    return this.onVisibilityChanged(minFractionVisible = minFractionVisible) { visible ->
        if (visible) {
            controller.triggerIfNeeded(
                scope = scope,
                animationSpec = revealSpec,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun rememberChartRevealProgress(animationKey: Any): State<Float> {
    val animationsEnabled = remember { areSystemAnimatorsEnabled() }
    val animatable = remember {
        Animatable(if (animationsEnabled) 0f else 1f)
    }
    val revealSpec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()

    LaunchedEffect(animationsEnabled) {
        if (!animationsEnabled) {
            animatable.snapTo(1f)
        } else if (animatable.value < 1f) {
            animatable.animateTo(
                targetValue = 1f,
                animationSpec = revealSpec,
            )
        }
    }

    return animatable.asState()
}
