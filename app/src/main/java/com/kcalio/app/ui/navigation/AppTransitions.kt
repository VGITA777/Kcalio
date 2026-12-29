package com.kcalio.app.ui.navigation

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MotionScheme
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.navigationevent.NavigationEvent

/**
 * Material 3 screen transitions driven strictly by [MotionScheme] spatial specs
 * (zero `tween()` calls).
 *
 * Transitions keep full opacity (`alpha = 1f`) on both full-screen scenes so Skia
 * executes pure RenderNode matrix transforms without allocating 1080x2400 offscreen
 * `saveLayer` render targets during navigation. Sliding popped destinations across
 * the full viewport width also guarantees an exiting screen never lingers invisibly
 * above the revealed screen's touch targets during rapid back-and-forth navigation.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
internal object AppTransitions {

    /**
     * Hierarchical forward navigation (e.g., Diary -> Catalog, Diary -> Settings,
     * AiEstimator -> Settings): opaque horizontal slide-in over a subtle parallax
     * receding slide + depth scale on the previous screen.
     */
    fun forwardHierarchy(
        motionScheme: MotionScheme,
        layoutDirection: LayoutDirection,
    ): ContentTransform {
        val dir = horizontalDirectionSign(layoutDirection)
        val spatialOffset = motionScheme.fastSpatialSpec<IntOffset>()
        val spatialScale = motionScheme.fastSpatialSpec<Float>()

        val enter = slideInHorizontally(
            animationSpec = spatialOffset,
            initialOffsetX = { fullWidth -> dir * fullWidth },
        )

        val exit = slideOutHorizontally(
            animationSpec = spatialOffset,
            targetOffsetX = { fullWidth -> -dir * (fullWidth / 5) },
        ) + scaleOut(
            targetScale = 0.96f,
            animationSpec = spatialScale,
        )

        return (enter togetherWith exit).apply {
            targetContentZIndex = 1f
        }
    }

    /**
     * Hierarchical back pop: exact reverse of [forwardHierarchy], sliding the popped
     * screen completely off-screen while the underlying destination glides back to rest.
     */
    fun popHierarchy(
        motionScheme: MotionScheme,
        layoutDirection: LayoutDirection,
    ): ContentTransform {
        val dir = horizontalDirectionSign(layoutDirection)
        val spatialOffset = motionScheme.fastSpatialSpec<IntOffset>()
        val spatialScale = motionScheme.fastSpatialSpec<Float>()

        val enter = slideInHorizontally(
            animationSpec = spatialOffset,
            initialOffsetX = { fullWidth -> -dir * (fullWidth / 5) },
        ) + scaleIn(
            initialScale = 0.96f,
            animationSpec = spatialScale,
        )

        val exit = slideOutHorizontally(
            animationSpec = spatialOffset,
            targetOffsetX = { fullWidth -> dir * fullWidth },
        )

        return (enter togetherWith exit).apply {
            targetContentZIndex = -1f
        }
    }

    /**
     * Interactive Android predictive back transition that respects the gesture's
     * starting edge ([NavigationEvent.EDGE_LEFT] vs [NavigationEvent.EDGE_RIGHT])
     * using transform-only layers (zero offscreen alpha `saveLayer` during drags).
     */
    fun predictivePop(
        motionScheme: MotionScheme,
        layoutDirection: LayoutDirection,
        swipeEdge: Int,
    ): ContentTransform {
        val exitDir = predictiveBackExitDirection(swipeEdge, layoutDirection)
        val spatialOffset = motionScheme.defaultSpatialSpec<IntOffset>()
        val spatialScale = motionScheme.defaultSpatialSpec<Float>()

        val enter = scaleIn(
            initialScale = 0.95f,
            animationSpec = spatialScale,
        ) + slideInHorizontally(
            animationSpec = spatialOffset,
            initialOffsetX = { fullWidth -> -exitDir * (fullWidth / 10) },
        )

        val exit = scaleOut(
            targetScale = 0.90f,
            animationSpec = spatialScale,
        ) + slideOutHorizontally(
            animationSpec = spatialOffset,
            targetOffsetX = { fullWidth -> exitDir * fullWidth },
        )

        return (enter togetherWith exit).apply {
            targetContentZIndex = -1f
        }
    }

    /**
     * Opaque vertical slide-up enter for focused creation flows opened from the bottom FAB
     * (such as [Route.AiEstimator]).
     */
    fun modalForward(motionScheme: MotionScheme): ContentTransform {
        val spatialOffset = motionScheme.fastSpatialSpec<IntOffset>()
        val spatialScale = motionScheme.fastSpatialSpec<Float>()

        val enter = slideInVertically(
            animationSpec = spatialOffset,
            initialOffsetY = { fullHeight -> fullHeight },
        )

        val exit = scaleOut(
            targetScale = 0.96f,
            animationSpec = spatialScale,
        )

        return (enter togetherWith exit).apply {
            targetContentZIndex = 1f
        }
    }

    /**
     * Opaque vertical slide-down dismiss matching [modalForward].
     */
    fun modalPop(motionScheme: MotionScheme): ContentTransform {
        val spatialOffset = motionScheme.fastSpatialSpec<IntOffset>()
        val spatialScale = motionScheme.fastSpatialSpec<Float>()

        val enter = scaleIn(
            initialScale = 0.96f,
            animationSpec = spatialScale,
        )

        val exit = slideOutVertically(
            animationSpec = spatialOffset,
            targetOffsetY = { fullHeight -> fullHeight },
        )

        return (enter togetherWith exit).apply {
            targetContentZIndex = -1f
        }
    }

    /**
     * Quick crossfade between peer top-level destinations (`Diary`, `Statistics`, `Foods`).
     */
    fun topLevelSwitch(motionScheme: MotionScheme): ContentTransform {
        val effectsSpec = motionScheme.fastEffectsSpec<Float>()
        return fadeIn(animationSpec = effectsSpec) togetherWith fadeOut(animationSpec = effectsSpec)
    }
}

internal fun horizontalDirectionSign(layoutDirection: LayoutDirection): Int {
    return if (layoutDirection == LayoutDirection.Rtl) -1 else 1
}

internal fun predictiveBackExitDirection(
    swipeEdge: Int,
    layoutDirection: LayoutDirection,
): Int {
    return when (swipeEdge) {
        NavigationEvent.EDGE_LEFT -> 1
        NavigationEvent.EDGE_RIGHT -> -1
        else -> horizontalDirectionSign(layoutDirection)
    }
}

internal fun <T> MutableList<T>.pushDistinct(destination: T): Boolean {
    if (lastOrNull() == destination) return false
    add(destination)
    return true
}

internal fun <T> MutableList<T>.popSafely(expectedTop: T? = null): Boolean {
    if (size <= 1) return false
    if (expectedTop != null && lastOrNull() != expectedTop) return false
    removeAt(lastIndex)
    return true
}
