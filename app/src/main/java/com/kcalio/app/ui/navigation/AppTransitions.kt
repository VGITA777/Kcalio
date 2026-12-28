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
 * Material 3 Expressive screen transitions driven strictly by [MotionScheme]
 * (spatial specs for motion/scale, effects specs for opacity; zero `tween()` calls).
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
internal object AppTransitions {

    /**
     * Hierarchical forward navigation (e.g., Diary -> Catalog, Diary -> Settings,
     * AiEstimator -> Settings): subtle Shared-Axis X travel with receding depth scale
     * and high-alpha exit so the root surface never flashes through.
     */
    fun forwardHierarchy(
        motionScheme: MotionScheme,
        layoutDirection: LayoutDirection,
    ): ContentTransform {
        val dir = horizontalDirectionSign(layoutDirection)
        val spatialOffset = motionScheme.defaultSpatialSpec<IntOffset>()
        val spatialScale = motionScheme.defaultSpatialSpec<Float>()
        val fastEffects = motionScheme.fastEffectsSpec<Float>()

        val enter = slideInHorizontally(
            animationSpec = spatialOffset,
            initialOffsetX = { fullWidth -> dir * (fullWidth / 4) },
        ) + fadeIn(animationSpec = fastEffects)

        val exit = slideOutHorizontally(
            animationSpec = spatialOffset,
            targetOffsetX = { fullWidth -> -dir * (fullWidth / 8) },
        ) + scaleOut(
            targetScale = 0.97f,
            animationSpec = spatialScale,
        ) + fadeOut(
            animationSpec = fastEffects,
            targetAlpha = 0.85f,
        )

        return (enter togetherWith exit).apply {
            targetContentZIndex = 1f
        }
    }

    /**
     * Hierarchical back pop: exact reverse of [forwardHierarchy], keeping the popped
     * screen layered on top as it glides out to reveal the previous destination.
     */
    fun popHierarchy(
        motionScheme: MotionScheme,
        layoutDirection: LayoutDirection,
    ): ContentTransform {
        val dir = horizontalDirectionSign(layoutDirection)
        val spatialOffset = motionScheme.defaultSpatialSpec<IntOffset>()
        val spatialScale = motionScheme.defaultSpatialSpec<Float>()
        val fastEffects = motionScheme.fastEffectsSpec<Float>()

        val enter = slideInHorizontally(
            animationSpec = spatialOffset,
            initialOffsetX = { fullWidth -> -dir * (fullWidth / 8) },
        ) + scaleIn(
            initialScale = 0.97f,
            animationSpec = spatialScale,
        ) + fadeIn(
            animationSpec = fastEffects,
            initialAlpha = 0.85f,
        )

        val exit = slideOutHorizontally(
            animationSpec = spatialOffset,
            targetOffsetX = { fullWidth -> dir * (fullWidth / 3) },
        ) + fadeOut(animationSpec = fastEffects)

        return (enter togetherWith exit).apply {
            targetContentZIndex = -1f
        }
    }

    /**
     * Interactive Android predictive back transition that respects the gesture's
     * starting edge ([NavigationEvent.EDGE_LEFT] vs [NavigationEvent.EDGE_RIGHT]).
     */
    fun predictivePop(
        motionScheme: MotionScheme,
        layoutDirection: LayoutDirection,
        swipeEdge: Int,
    ): ContentTransform {
        val exitDir = predictiveBackExitDirection(swipeEdge, layoutDirection)
        val spatialOffset = motionScheme.defaultSpatialSpec<IntOffset>()
        val spatialScale = motionScheme.defaultSpatialSpec<Float>()
        val defaultEffects = motionScheme.defaultEffectsSpec<Float>()

        val enter = scaleIn(
            initialScale = 0.95f,
            animationSpec = spatialScale,
        ) + slideInHorizontally(
            animationSpec = spatialOffset,
            initialOffsetX = { fullWidth -> -exitDir * (fullWidth / 12) },
        ) + fadeIn(
            animationSpec = defaultEffects,
            initialAlpha = 0.82f,
        )

        val exit = scaleOut(
            targetScale = 0.90f,
            animationSpec = spatialScale,
        ) + slideOutHorizontally(
            animationSpec = spatialOffset,
            targetOffsetX = { fullWidth -> exitDir * (fullWidth / 5) },
        ) + fadeOut(animationSpec = defaultEffects)

        return (enter togetherWith exit).apply {
            targetContentZIndex = -1f
        }
    }

    /**
     * Vertical Shared-Axis Y enter for focused creation flows opened from the bottom FAB
     * (such as [Route.AiEstimator]).
     */
    fun modalForward(motionScheme: MotionScheme): ContentTransform {
        val spatialOffset = motionScheme.defaultSpatialSpec<IntOffset>()
        val spatialScale = motionScheme.defaultSpatialSpec<Float>()
        val fastEffects = motionScheme.fastEffectsSpec<Float>()

        val enter = slideInVertically(
            animationSpec = spatialOffset,
            initialOffsetY = { fullHeight -> fullHeight / 6 },
        ) + fadeIn(animationSpec = fastEffects)

        val exit = scaleOut(
            targetScale = 0.97f,
            animationSpec = spatialScale,
        ) + fadeOut(
            animationSpec = fastEffects,
            targetAlpha = 0.85f,
        )

        return (enter togetherWith exit).apply {
            targetContentZIndex = 1f
        }
    }

    /**
     * Vertical Shared-Axis Y dismiss matching [modalForward].
     */
    fun modalPop(motionScheme: MotionScheme): ContentTransform {
        val spatialOffset = motionScheme.defaultSpatialSpec<IntOffset>()
        val spatialScale = motionScheme.defaultSpatialSpec<Float>()
        val fastEffects = motionScheme.fastEffectsSpec<Float>()

        val enter = scaleIn(
            initialScale = 0.97f,
            animationSpec = spatialScale,
        ) + fadeIn(
            animationSpec = fastEffects,
            initialAlpha = 0.85f,
        )

        val exit = slideOutVertically(
            animationSpec = spatialOffset,
            targetOffsetY = { fullHeight -> fullHeight / 5 },
        ) + fadeOut(animationSpec = fastEffects)

        return (enter togetherWith exit).apply {
            targetContentZIndex = -1f
        }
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
