package com.kcalio.app.ui.components

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.kcalio.app.ui.theme.KcalioTheme
import kotlin.math.abs

val DefaultHorizontalFadeWidth: Dp = 40.dp

internal data class HorizontalFadeFractions(
    val startFraction: Float,
    val endFraction: Float,
)

private class HorizontalFadeBrushCache {
    var lastLeftFraction: Float = -1f
    var lastRightFraction: Float = -1f
    var lastWidthPx: Float = -1f
    var lastEdgeWidthPx: Float = -1f
    var cachedBrush: Brush? = null

    fun getOrBuildBrush(
        leftFraction: Float,
        rightFraction: Float,
        edgeWidthPx: Float,
        viewportWidthPx: Float,
    ): Brush? {
        if (abs(leftFraction - lastLeftFraction) < 0.002f &&
            abs(rightFraction - lastRightFraction) < 0.002f &&
            abs(viewportWidthPx - lastWidthPx) < 0.5f &&
            abs(edgeWidthPx - lastEdgeWidthPx) < 0.5f
        ) {
            return cachedBrush
        }
        lastLeftFraction = leftFraction
        lastRightFraction = rightFraction
        lastWidthPx = viewportWidthPx
        lastEdgeWidthPx = edgeWidthPx
        val stops = buildHorizontalFadeColorStops(
            leftFadeFraction = leftFraction,
            rightFadeFraction = rightFraction,
            edgeWidthPx = edgeWidthPx,
            viewportWidthPx = viewportWidthPx,
        )
        cachedBrush = stops?.let {
            Brush.horizontalGradient(
                colorStops = it,
                startX = 0f,
                endX = viewportWidthPx,
            )
        }
        return cachedBrush
    }
}

/**
 * Applies a scroll-aware, surface-agnostic alpha fade mask on the leading and trailing edges
 * of a horizontally scrolling [LazyRow] so overflowing items dissolve smoothly instead of
 * showing a hard clip cut.
 *
 * Reads scroll geometry in the draw phase for zero scroll-frame recompositions, skips
 * offscreen GPU layer allocation when the list does not overflow, and caches the gradient
 * brush across unchanged frames.
 */
fun Modifier.horizontalFadingEdge(
    listState: LazyListState,
    edgeWidth: Dp = DefaultHorizontalFadeWidth,
): Modifier = this
    .graphicsLayer {
        compositingStrategy = if (listState.canScrollBackward || listState.canScrollForward) {
            CompositingStrategy.Offscreen
        } else {
            CompositingStrategy.Auto
        }
    }
    .drawWithCache {
        val brushCache = HorizontalFadeBrushCache()
        val edgeWidthPx = edgeWidth.toPx()
        onDrawWithContent {
            drawContent()
            val canBackward = listState.canScrollBackward
            val canForward = listState.canScrollForward
            if (!canBackward && !canForward) return@onDrawWithContent

            val layoutInfo = listState.layoutInfo
            val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull()
            val fractions = computeLazyListFadeFractions(
                canScrollBackward = canBackward,
                canScrollForward = canForward,
                firstVisibleItemIndex = listState.firstVisibleItemIndex,
                firstVisibleItemScrollOffset = listState.firstVisibleItemScrollOffset,
                lastVisibleItemIndex = lastVisible?.index,
                lastVisibleItemEndOffset = lastVisible?.let { it.offset + it.size },
                totalItemsCount = layoutInfo.totalItemsCount,
                viewportEndOffset = layoutInfo.viewportEndOffset,
                afterContentPadding = layoutInfo.afterContentPadding,
                edgeWidthPx = edgeWidthPx,
                reverseLayout = layoutInfo.reverseLayout,
            )
            drawCachedHorizontalFadeMask(
                brushCache = brushCache,
                fractions = fractions,
                edgeWidthPx = edgeWidthPx,
            )
        }
    }

/**
 * Applies a scroll-aware, surface-agnostic alpha fade mask on the leading and trailing edges
 * of a container using `Modifier.horizontalScroll(scrollState)`.
 */
fun Modifier.horizontalFadingEdge(
    scrollState: ScrollState,
    edgeWidth: Dp = DefaultHorizontalFadeWidth,
    reverseScrolling: Boolean = false,
): Modifier = this
    .graphicsLayer {
        val maxVal = scrollState.maxValue
        compositingStrategy = if (maxVal > 0 && maxVal != Int.MAX_VALUE) {
            CompositingStrategy.Offscreen
        } else {
            CompositingStrategy.Auto
        }
    }
    .drawWithCache {
        val brushCache = HorizontalFadeBrushCache()
        val edgeWidthPx = edgeWidth.toPx()
        onDrawWithContent {
            drawContent()
            val maxVal = scrollState.maxValue
            if (maxVal <= 0 || maxVal == Int.MAX_VALUE) return@onDrawWithContent

            val fractions = computeScrollStateFadeFractions(
                scrollValue = scrollState.value,
                maxValue = maxVal,
                edgeWidthPx = edgeWidthPx,
                reverseScrolling = reverseScrolling,
            )
            drawCachedHorizontalFadeMask(
                brushCache = brushCache,
                fractions = fractions,
                edgeWidthPx = edgeWidthPx,
            )
        }
    }

/**
 * Applies an explicit horizontal alpha fade mask with normalized start/end strengths in `[0f, 1f]`.
 */
fun Modifier.horizontalFadingEdge(
    startFadeFraction: Float,
    endFadeFraction: Float,
    edgeWidth: Dp = DefaultHorizontalFadeWidth,
): Modifier = this
    .graphicsLayer {
        compositingStrategy = if (startFadeFraction > 0f || endFadeFraction > 0f) {
            CompositingStrategy.Offscreen
        } else {
            CompositingStrategy.Auto
        }
    }
    .drawWithCache {
        val brushCache = HorizontalFadeBrushCache()
        val edgeWidthPx = edgeWidth.toPx()
        val clampedFractions = HorizontalFadeFractions(
            startFraction = startFadeFraction.coerceIn(0f, 1f),
            endFraction = endFadeFraction.coerceIn(0f, 1f),
        )
        onDrawWithContent {
            drawContent()
            drawCachedHorizontalFadeMask(
                brushCache = brushCache,
                fractions = clampedFractions,
                edgeWidthPx = edgeWidthPx,
            )
        }
    }

private fun ContentDrawScope.drawCachedHorizontalFadeMask(
    brushCache: HorizontalFadeBrushCache,
    fractions: HorizontalFadeFractions,
    edgeWidthPx: Float,
) {
    val leftFraction = if (layoutDirection == LayoutDirection.Ltr) {
        fractions.startFraction
    } else {
        fractions.endFraction
    }
    val rightFraction = if (layoutDirection == LayoutDirection.Ltr) {
        fractions.endFraction
    } else {
        fractions.startFraction
    }
    val brush = brushCache.getOrBuildBrush(
        leftFraction = leftFraction,
        rightFraction = rightFraction,
        edgeWidthPx = edgeWidthPx,
        viewportWidthPx = size.width,
    ) ?: return

    drawRect(
        brush = brush,
        blendMode = BlendMode.DstIn,
    )
}

internal fun computeLazyListFadeFractions(
    canScrollBackward: Boolean,
    canScrollForward: Boolean,
    firstVisibleItemIndex: Int,
    firstVisibleItemScrollOffset: Int,
    lastVisibleItemIndex: Int?,
    lastVisibleItemEndOffset: Int?,
    totalItemsCount: Int,
    viewportEndOffset: Int,
    afterContentPadding: Int,
    edgeWidthPx: Float,
    reverseLayout: Boolean = false,
): HorizontalFadeFractions {
    if (edgeWidthPx <= 0f || totalItemsCount <= 0) {
        return HorizontalFadeFractions(startFraction = 0f, endFraction = 0f)
    }

    val rawStart = when {
        !canScrollBackward -> 0f
        firstVisibleItemIndex == 0 -> (firstVisibleItemScrollOffset.toFloat() / edgeWidthPx).coerceIn(0f, 1f)
        else -> 1f
    }

    val rawEnd = when {
        !canScrollForward -> 0f
        lastVisibleItemIndex != null &&
            lastVisibleItemEndOffset != null &&
            lastVisibleItemIndex >= totalItemsCount - 1 -> {
            val remainingPx = (lastVisibleItemEndOffset - (viewportEndOffset - afterContentPadding)).toFloat()
            (remainingPx / edgeWidthPx).coerceIn(0f, 1f)
        }
        else -> 1f
    }

    return if (reverseLayout) {
        HorizontalFadeFractions(startFraction = rawEnd, endFraction = rawStart)
    } else {
        HorizontalFadeFractions(startFraction = rawStart, endFraction = rawEnd)
    }
}

internal fun computeScrollStateFadeFractions(
    scrollValue: Int,
    maxValue: Int,
    edgeWidthPx: Float,
    reverseScrolling: Boolean = false,
): HorizontalFadeFractions {
    if (edgeWidthPx <= 0f || maxValue <= 0 || maxValue == Int.MAX_VALUE) {
        return HorizontalFadeFractions(startFraction = 0f, endFraction = 0f)
    }
    val rawStart = (scrollValue.toFloat() / edgeWidthPx).coerceIn(0f, 1f)
    val rawEnd = ((maxValue - scrollValue).toFloat() / edgeWidthPx).coerceIn(0f, 1f)
    return if (reverseScrolling) {
        HorizontalFadeFractions(startFraction = rawEnd, endFraction = rawStart)
    } else {
        HorizontalFadeFractions(startFraction = rawStart, endFraction = rawEnd)
    }
}

/**
 * Builds eased alpha-mask gradient stops for [BlendMode.DstIn] (`Color.Transparent` -> `Color.Black`).
 * Returns `null` when both fade widths are effectively zero so the caller can skip the mask pass.
 */
internal fun buildHorizontalFadeColorStops(
    leftFadeFraction: Float,
    rightFadeFraction: Float,
    edgeWidthPx: Float,
    viewportWidthPx: Float,
): Array<Pair<Float, Color>>? {
    if (viewportWidthPx <= 0f || edgeWidthPx <= 0f) return null

    val maxEdgePx = viewportWidthPx / 2f
    val leftFadePx = (edgeWidthPx * leftFadeFraction.coerceIn(0f, 1f)).coerceAtMost(maxEdgePx)
    val rightFadePx = (edgeWidthPx * rightFadeFraction.coerceIn(0f, 1f)).coerceAtMost(maxEdgePx)

    if (leftFadePx <= 0.5f && rightFadePx <= 0.5f) return null

    val leftStop = (leftFadePx / viewportWidthPx).coerceIn(0f, 0.5f)
    val rightStop = (1f - rightFadePx / viewportWidthPx).coerceIn(0.5f, 1f)

    // Smooth ease-out alpha stops eliminate the visible linear "knee" at full opacity
    // while dissolving high-contrast borders smoothly before the viewport boundary.
    val midSoftMask = Color(red = 0f, green = 0f, blue = 0f, alpha = 0.32f)
    val midStrongMask = Color(red = 0f, green = 0f, blue = 0f, alpha = 0.76f)

    val stops = ArrayList<Pair<Float, Color>>(8)
    if (leftStop > 0f) {
        stops.add(0f to Color.Transparent)
        stops.add((leftStop * 0.35f) to midSoftMask)
        stops.add((leftStop * 0.70f) to midStrongMask)
        stops.add(leftStop to Color.Black)
    } else {
        stops.add(0f to Color.Black)
    }

    if (rightStop < 1f) {
        val rightSpan = 1f - rightStop
        stops.add(rightStop to Color.Black)
        stops.add((rightStop + rightSpan * 0.30f) to midStrongMask)
        stops.add((rightStop + rightSpan * 0.65f) to midSoftMask)
        stops.add(1f to Color.Transparent)
    } else {
        stops.add(1f to Color.Black)
    }

    return stops.toTypedArray()
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Preview(name = "Horizontal Fade States Light", widthDp = 360, showBackground = true)
@Composable
private fun HorizontalFadingEdgeStatesLightPreview() {
    KcalioTheme(darkTheme = false, dynamicColor = false) {
        HorizontalFadingEdgeShowcase()
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Preview(name = "Horizontal Fade States Dark", widthDp = 360, showBackground = true)
@Composable
private fun HorizontalFadingEdgeStatesDarkPreview() {
    KcalioTheme(darkTheme = true, dynamicColor = false) {
        HorizontalFadingEdgeShowcase()
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun HorizontalFadingEdgeShowcase() {
    val chips = listOf("All (14)", "Breakfast (4)", "Lunch (4)", "Dinner (4)", "Snacks (2)")
    Surface(color = MaterialTheme.colorScheme.surface) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = "Start (end edge fades)",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            val startState = rememberLazyListState(initialFirstVisibleItemIndex = 0)
            LazyRow(
                state = startState,
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalFadingEdge(listState = startState),
            ) {
                items(chips, key = { it }, contentType = { "preview_chip" }) { label ->
                    FilterChip(
                        selected = label.startsWith("All"),
                        onClick = {},
                        shapes = FilterChipDefaults.shapes(),
                        colors = FilterChipDefaults.tonalFilterChipColors(),
                        label = { Text(label, maxLines = 1) },
                    )
                }
            }

            Text(
                text = "Scrolled mid-way (both edges fade)",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            val midState = rememberLazyListState(
                initialFirstVisibleItemIndex = 1,
                initialFirstVisibleItemScrollOffset = 48,
            )
            LazyRow(
                state = midState,
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalFadingEdge(listState = midState),
            ) {
                items(chips, key = { it }, contentType = { "preview_chip" }) { label ->
                    FilterChip(
                        selected = label.startsWith("Lunch"),
                        onClick = {},
                        shapes = FilterChipDefaults.shapes(),
                        colors = FilterChipDefaults.tonalFilterChipColors(),
                        label = { Text(label, maxLines = 1) },
                    )
                }
            }
        }
    }
}
