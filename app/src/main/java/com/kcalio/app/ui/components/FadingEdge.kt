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
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.packFloats
import androidx.compose.ui.util.unpackFloat1
import androidx.compose.ui.util.unpackFloat2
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

private fun colorWithScaledAlpha(color: Color, factor: Float): Color = Color(
    red = color.red,
    green = color.green,
    blue = color.blue,
    alpha = (color.alpha * factor).coerceIn(0f, 1f),
    colorSpace = color.colorSpace,
)

private class SolidSurfaceFadeBrushCache(
    surfaceColor: Color,
) {
    private val solid = surfaceColor
    private val strong = colorWithScaledAlpha(surfaceColor, 0.68f)
    private val soft = colorWithScaledAlpha(surfaceColor, 0.24f)
    private val clear = colorWithScaledAlpha(surfaceColor, 0f)

    private var lastLeftWidthPx: Float = -1f
    private var leftBrush: Brush? = null

    private var lastRightStartPx: Float = -1f
    private var lastRightEndPx: Float = -1f
    private var rightBrush: Brush? = null

    fun getLeftBrush(leftFadePx: Float): Brush? {
        if (leftFadePx <= 0.5f) return null
        if (abs(leftFadePx - lastLeftWidthPx) >= 0.5f || leftBrush == null) {
            lastLeftWidthPx = leftFadePx
            leftBrush = Brush.horizontalGradient(
                0f to solid,
                0.35f to strong,
                0.70f to soft,
                1f to clear,
                startX = 0f,
                endX = leftFadePx,
            )
        }
        return leftBrush
    }

    fun getRightBrush(startX: Float, endX: Float): Brush? {
        if (endX - startX <= 0.5f) return null
        if (abs(startX - lastRightStartPx) >= 0.5f ||
            abs(endX - lastRightEndPx) >= 0.5f ||
            rightBrush == null
        ) {
            lastRightStartPx = startX
            lastRightEndPx = endX
            rightBrush = Brush.horizontalGradient(
                0f to clear,
                0.30f to soft,
                0.65f to strong,
                1f to solid,
                startX = startX,
                endX = endX,
            )
        }
        return rightBrush
    }
}

/**
 * Applies a scroll-aware alpha fade on the leading and trailing edges of a horizontally
 * scrolling [LazyRow] so overflowing items dissolve smoothly instead of showing a hard clip cut.
 *
 * When [surfaceColor] is specified (recommended for any solid-color container background), the
 * fade is drawn directly as edge-only [BlendMode.SrcOver] gradient strips with **zero**
 * offscreen GPU render-target allocation (`CompositingStrategy.Offscreen` is skipped entirely).
 * When [surfaceColor] is [Color.Unspecified], falls back to a surface-agnostic [BlendMode.DstIn]
 * alpha mask that skips the offscreen layer whenever the list does not overflow.
 */
fun Modifier.horizontalFadingEdge(
    listState: LazyListState,
    edgeWidth: Dp = DefaultHorizontalFadeWidth,
    surfaceColor: Color = Color.Unspecified,
): Modifier {
    val useSolidOverlay = surfaceColor.isSpecified
    val layerModifier = if (useSolidOverlay) {
        this
    } else {
        this.graphicsLayer {
            compositingStrategy = if (listState.canScrollBackward || listState.canScrollForward) {
                CompositingStrategy.Offscreen
            } else {
                CompositingStrategy.Auto
            }
        }
    }
    return layerModifier.drawWithCache {
        val dstInCache = if (useSolidOverlay) null else HorizontalFadeBrushCache()
        val solidCache = if (useSolidOverlay) SolidSurfaceFadeBrushCache(surfaceColor) else null
        val edgeWidthPx = edgeWidth.toPx()
        onDrawWithContent {
            drawContent()
            val canBackward = listState.canScrollBackward
            val canForward = listState.canScrollForward
            if (!canBackward && !canForward) return@onDrawWithContent

            val layoutInfo = listState.layoutInfo
            val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull()
            val packedFractions = computeLazyListFadeFractionsPacked(
                canScrollBackward = canBackward,
                canScrollForward = canForward,
                firstVisibleItemIndex = listState.firstVisibleItemIndex,
                firstVisibleItemScrollOffset = listState.firstVisibleItemScrollOffset,
                lastVisibleItemIndex = lastVisible?.index ?: -1,
                lastVisibleItemEndOffset = if (lastVisible != null) lastVisible.offset + lastVisible.size else -1,
                totalItemsCount = layoutInfo.totalItemsCount,
                viewportEndOffset = layoutInfo.viewportEndOffset,
                afterContentPadding = layoutInfo.afterContentPadding,
                edgeWidthPx = edgeWidthPx,
                reverseLayout = layoutInfo.reverseLayout,
            )
            drawHorizontalFade(
                dstInCache = dstInCache,
                solidCache = solidCache,
                startFraction = unpackFloat1(packedFractions),
                endFraction = unpackFloat2(packedFractions),
                edgeWidthPx = edgeWidthPx,
            )
        }
    }
}

/**
 * Applies a scroll-aware alpha fade on the leading and trailing edges of a container using
 * `Modifier.horizontalScroll(scrollState)`. Pass [surfaceColor] on solid backgrounds to skip
 * offscreen GPU layer allocation entirely.
 */
fun Modifier.horizontalFadingEdge(
    scrollState: ScrollState,
    edgeWidth: Dp = DefaultHorizontalFadeWidth,
    reverseScrolling: Boolean = false,
    surfaceColor: Color = Color.Unspecified,
): Modifier {
    val useSolidOverlay = surfaceColor.isSpecified
    val layerModifier = if (useSolidOverlay) {
        this
    } else {
        this.graphicsLayer {
            val maxVal = scrollState.maxValue
            compositingStrategy = if (maxVal > 0 && maxVal != Int.MAX_VALUE) {
                CompositingStrategy.Offscreen
            } else {
                CompositingStrategy.Auto
            }
        }
    }
    return layerModifier.drawWithCache {
        val dstInCache = if (useSolidOverlay) null else HorizontalFadeBrushCache()
        val solidCache = if (useSolidOverlay) SolidSurfaceFadeBrushCache(surfaceColor) else null
        val edgeWidthPx = edgeWidth.toPx()
        onDrawWithContent {
            drawContent()
            val maxVal = scrollState.maxValue
            if (maxVal <= 0 || maxVal == Int.MAX_VALUE) return@onDrawWithContent

            val packedFractions = computeScrollStateFadeFractionsPacked(
                scrollValue = scrollState.value,
                maxValue = maxVal,
                edgeWidthPx = edgeWidthPx,
                reverseScrolling = reverseScrolling,
            )
            drawHorizontalFade(
                dstInCache = dstInCache,
                solidCache = solidCache,
                startFraction = unpackFloat1(packedFractions),
                endFraction = unpackFloat2(packedFractions),
                edgeWidthPx = edgeWidthPx,
            )
        }
    }
}

/**
 * Applies an explicit horizontal alpha fade with normalized start/end strengths in `[0f, 1f]`.
 */
fun Modifier.horizontalFadingEdge(
    startFadeFraction: Float,
    endFadeFraction: Float,
    edgeWidth: Dp = DefaultHorizontalFadeWidth,
    surfaceColor: Color = Color.Unspecified,
): Modifier {
    val useSolidOverlay = surfaceColor.isSpecified
    val clampedStart = startFadeFraction.coerceIn(0f, 1f)
    val clampedEnd = endFadeFraction.coerceIn(0f, 1f)
    val layerModifier = if (useSolidOverlay) {
        this
    } else {
        this.graphicsLayer {
            compositingStrategy = if (clampedStart > 0f || clampedEnd > 0f) {
                CompositingStrategy.Offscreen
            } else {
                CompositingStrategy.Auto
            }
        }
    }
    return layerModifier.drawWithCache {
        val dstInCache = if (useSolidOverlay) null else HorizontalFadeBrushCache()
        val solidCache = if (useSolidOverlay) SolidSurfaceFadeBrushCache(surfaceColor) else null
        val edgeWidthPx = edgeWidth.toPx()
        onDrawWithContent {
            drawContent()
            drawHorizontalFade(
                dstInCache = dstInCache,
                solidCache = solidCache,
                startFraction = clampedStart,
                endFraction = clampedEnd,
                edgeWidthPx = edgeWidthPx,
            )
        }
    }
}

private fun ContentDrawScope.drawHorizontalFade(
    dstInCache: HorizontalFadeBrushCache?,
    solidCache: SolidSurfaceFadeBrushCache?,
    startFraction: Float,
    endFraction: Float,
    edgeWidthPx: Float,
) {
    val leftFraction = if (layoutDirection == LayoutDirection.Ltr) startFraction else endFraction
    val rightFraction = if (layoutDirection == LayoutDirection.Ltr) endFraction else startFraction
    val viewportWidthPx = size.width
    if (viewportWidthPx <= 0f || edgeWidthPx <= 0f) return

    if (solidCache != null) {
        val maxEdgePx = viewportWidthPx * 0.5f
        val leftFadePx = (edgeWidthPx * leftFraction.coerceIn(0f, 1f)).coerceAtMost(maxEdgePx)
        val rightFadePx = (edgeWidthPx * rightFraction.coerceIn(0f, 1f)).coerceAtMost(maxEdgePx)
        val heightPx = size.height
        val leftBrush = solidCache.getLeftBrush(leftFadePx)
        if (leftBrush != null) {
            drawRect(
                brush = leftBrush,
                topLeft = Offset.Zero,
                size = Size(leftFadePx, heightPx),
            )
        }
        if (rightFadePx > 0.5f) {
            val rightStartX = viewportWidthPx - rightFadePx
            val rightBrush = solidCache.getRightBrush(rightStartX, viewportWidthPx)
            if (rightBrush != null) {
                drawRect(
                    brush = rightBrush,
                    topLeft = Offset(rightStartX, 0f),
                    size = Size(rightFadePx, heightPx),
                )
            }
        }
        return
    }

    val brush = dstInCache?.getOrBuildBrush(
        leftFraction = leftFraction,
        rightFraction = rightFraction,
        edgeWidthPx = edgeWidthPx,
        viewportWidthPx = viewportWidthPx,
    ) ?: return

    drawRect(
        brush = brush,
        blendMode = BlendMode.DstIn,
    )
}

private fun computeLazyListFadeFractionsPacked(
    canScrollBackward: Boolean,
    canScrollForward: Boolean,
    firstVisibleItemIndex: Int,
    firstVisibleItemScrollOffset: Int,
    lastVisibleItemIndex: Int,
    lastVisibleItemEndOffset: Int,
    totalItemsCount: Int,
    viewportEndOffset: Int,
    afterContentPadding: Int,
    edgeWidthPx: Float,
    reverseLayout: Boolean = false,
): Long {
    if (edgeWidthPx <= 0f || totalItemsCount <= 0) {
        return packFloats(0f, 0f)
    }

    val rawStart = when {
        !canScrollBackward -> 0f
        firstVisibleItemIndex == 0 -> (firstVisibleItemScrollOffset.toFloat() / edgeWidthPx).coerceIn(0f, 1f)
        else -> 1f
    }

    val rawEnd = when {
        !canScrollForward -> 0f
        lastVisibleItemIndex >= 0 && lastVisibleItemIndex >= totalItemsCount - 1 -> {
            val remainingPx = (lastVisibleItemEndOffset - (viewportEndOffset - afterContentPadding)).toFloat()
            (remainingPx / edgeWidthPx).coerceIn(0f, 1f)
        }
        else -> 1f
    }

    return if (reverseLayout) {
        packFloats(rawEnd, rawStart)
    } else {
        packFloats(rawStart, rawEnd)
    }
}

private fun computeScrollStateFadeFractionsPacked(
    scrollValue: Int,
    maxValue: Int,
    edgeWidthPx: Float,
    reverseScrolling: Boolean = false,
): Long {
    if (edgeWidthPx <= 0f || maxValue <= 0 || maxValue == Int.MAX_VALUE) {
        return packFloats(0f, 0f)
    }
    val rawStart = (scrollValue.toFloat() / edgeWidthPx).coerceIn(0f, 1f)
    val rawEnd = ((maxValue - scrollValue).toFloat() / edgeWidthPx).coerceIn(0f, 1f)
    return if (reverseScrolling) {
        packFloats(rawEnd, rawStart)
    } else {
        packFloats(rawStart, rawEnd)
    }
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
    val packed = computeLazyListFadeFractionsPacked(
        canScrollBackward = canScrollBackward,
        canScrollForward = canScrollForward,
        firstVisibleItemIndex = firstVisibleItemIndex,
        firstVisibleItemScrollOffset = firstVisibleItemScrollOffset,
        lastVisibleItemIndex = lastVisibleItemIndex ?: -1,
        lastVisibleItemEndOffset = lastVisibleItemEndOffset ?: -1,
        totalItemsCount = totalItemsCount,
        viewportEndOffset = viewportEndOffset,
        afterContentPadding = afterContentPadding,
        edgeWidthPx = edgeWidthPx,
        reverseLayout = reverseLayout,
    )
    return HorizontalFadeFractions(
        startFraction = unpackFloat1(packed),
        endFraction = unpackFloat2(packed),
    )
}

internal fun computeScrollStateFadeFractions(
    scrollValue: Int,
    maxValue: Int,
    edgeWidthPx: Float,
    reverseScrolling: Boolean = false,
): HorizontalFadeFractions {
    val packed = computeScrollStateFadeFractionsPacked(
        scrollValue = scrollValue,
        maxValue = maxValue,
        edgeWidthPx = edgeWidthPx,
        reverseScrolling = reverseScrolling,
    )
    return HorizontalFadeFractions(
        startFraction = unpackFloat1(packed),
        endFraction = unpackFloat2(packed),
    )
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
