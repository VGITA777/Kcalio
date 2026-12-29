package com.kcalio.app.ui.diary

import android.animation.ValueAnimator
import android.os.Looper
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.computedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.CacheDrawModifierNode
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onVisibilityChanged
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastCoerceIn
import androidx.graphics.shapes.CornerRounding
import androidx.graphics.shapes.RoundedPolygon
import androidx.graphics.shapes.circle
import androidx.graphics.shapes.star
import androidx.lifecycle.compose.LifecycleResumeEffect
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Performance-engineered circular wavy progress ring for the Diary hero medallion.
 *
 * Preserves Material 3 Expressive's rounded-star circular waveform (including at 100%+ goal
 * progress) while minimizing CPU, Recomposer, and RenderThread cost:
 * 1. Stores wave phase in a plain [Float] field inside a [Modifier.Node] and triggers
 *    `invalidateDraw()` directly — zero [androidx.compose.runtime.MutableState] snapshot writes
 *    and zero `Recomposer:recompose` wakeups per animation frame.
 * 2. Isolates the ring in its own hardware `RenderNode` via [Modifier.graphicsLayer] so wave
 *    ticks never re-record parent `DailyHeroSummary` or `LazyColumn` display lists.
 * 3. Pauses automatically (zero frame callbacks, preserving exact phase with no snap) when
 *    scrolled out of viewport ([Modifier.onVisibilityChanged]), while actively scrolling,
 *    when covered by a sheet/FAB menu, when lifecycle is not RESUMED, when progress is 0,
 *    or when system animator duration scale is 0.
 * 4. Paces ambient motion to VSYNC-aligned ~30 FPS (`withFrameNanos` + 28 ms sleep), keeping
 *    slow `10 dp/s` motion sub-pixel smooth (<1 px/frame) while halving GPU buffer swaps.
 * 5. At full progress (>= 0.999f), rotates a single pre-cached wavy [Path] on the GPU with zero
 *    per-frame `PathMeasure.getSegment` or CPU vertex transformations. For partial arcs, reuses
 *    pre-allocated [Path] buffers via [Path.rewind] and performs rotation on the GPU.
 */
@Composable
internal fun HeroWavyProgressRing(
    progressProvider: () -> Float,
    hasActiveProgress: Boolean,
    color: Color,
    trackColor: Color,
    isScrollInProgressProvider: () -> Boolean,
    isForegroundActiveProvider: () -> Boolean,
    modifier: Modifier = Modifier,
    strokeWidth: Dp = 4.dp,
    gapSize: Dp = 4.dp,
    wavelength: Dp = 15.dp,
    waveSpeed: Dp = 10.dp,
) {
    // In-process API 26+ check avoids synchronous ContentResolver IPC on every Diary re-mount.
    val systemAnimationsEnabled = remember {
        runCatching { ValueAnimator.areAnimatorsEnabled() }.getOrDefault(true)
    }

    var isVisibleOnScreen by remember { mutableStateOf(true) }
    var isLifecycleResumed by remember { mutableStateOf(true) }

    LifecycleResumeEffect(Unit) {
        isLifecycleResumed = true
        onPauseOrDispose {
            isLifecycleResumed = false
        }
    }

    val shouldAnimate by remember(
        hasActiveProgress,
        systemAnimationsEnabled,
        isScrollInProgressProvider,
        isForegroundActiveProvider,
    ) {
        computedStateOf {
            shouldAnimateHeroWave(
                hasActiveProgress = hasActiveProgress,
                isVisibleOnScreen = isVisibleOnScreen,
                isLifecycleResumed = isLifecycleResumed,
                isScrollInProgress = isScrollInProgressProvider(),
                isForegroundActive = isForegroundActiveProvider(),
                systemAnimationsEnabled = systemAnimationsEnabled,
            )
        }
    }

    Spacer(
        modifier = modifier
            .onVisibilityChanged(minFractionVisible = 0.05f) { visible ->
                isVisibleOnScreen = visible
            }
            // Isolate wave invalidations into a dedicated hardware RenderNode.
            .graphicsLayer()
            .then(
                HeroWavyProgressElement(
                    progressProvider = progressProvider,
                    color = color,
                    trackColor = trackColor,
                    strokeWidth = strokeWidth,
                    gapSize = gapSize,
                    wavelength = wavelength,
                    waveSpeed = waveSpeed,
                    animateWave = shouldAnimate,
                ),
            )
            .semantics(mergeDescendants = true) {
                val raw = progressProvider()
                val clamped = if (raw.isNaN()) 0f else raw.fastCoerceIn(0f, 1f)
                progressBarRangeInfo = ProgressBarRangeInfo(
                    current = clamped,
                    range = 0f..1f,
                )
            },
    )
}

internal fun shouldAnimateHeroWave(
    hasActiveProgress: Boolean,
    isVisibleOnScreen: Boolean,
    isLifecycleResumed: Boolean,
    isScrollInProgress: Boolean,
    isForegroundActive: Boolean,
    systemAnimationsEnabled: Boolean,
): Boolean =
    hasActiveProgress &&
        isVisibleOnScreen &&
        isLifecycleResumed &&
        !isScrollInProgress &&
        isForegroundActive &&
        systemAnimationsEnabled

internal fun computeHeroWaveVertexCount(
    minDimensionPx: Float,
    strokeWidthPx: Float,
    wavelengthPx: Float,
): Int {
    if (minDimensionPx <= 0f || wavelengthPx <= 0f) return MIN_HERO_WAVE_VERTICES
    val radius = (minDimensionPx / 2f - strokeWidthPx / 2f).coerceAtLeast(1f)
    return max(MIN_HERO_WAVE_VERTICES, (2.0 * PI * radius / wavelengthPx).roundToInt())
}

internal fun advanceHeroWavePhase(
    currentPhase: Float,
    deltaNanos: Long,
    waveSpeedPxPerSec: Float,
    circumferencePx: Float,
): Float {
    if (deltaNanos <= 0L || waveSpeedPxPerSec <= 0f || circumferencePx <= 0f) return currentPhase
    val clampedSeconds = (deltaNanos.coerceAtMost(MAX_FRAME_DELTA_NANOS)) / 1_000_000_000f
    val deltaPhase = (waveSpeedPxPerSec * clampedSeconds) / circumferencePx
    val next = (currentPhase + deltaPhase) % 1f
    return if (next < 0f) next + 1f else next
}

internal data class HeroUnitPolygons(
    val trackPolygon: RoundedPolygon,
    val wavyPolygon: RoundedPolygon,
)

private val heroUnitPolygonCache = ConcurrentHashMap<Int, HeroUnitPolygons>()

internal fun getOrCreateHeroUnitPolygons(numVertices: Int): HeroUnitPolygons {
    val safeVertices = numVertices.coerceAtLeast(MIN_HERO_WAVE_VERTICES)
    return heroUnitPolygonCache.computeIfAbsent(safeVertices) { count ->
        HeroUnitPolygons(
            trackPolygon = RoundedPolygon.circle(numVertices = count).normalized(),
            wavyPolygon = RoundedPolygon.star(
                numVerticesPerRadius = count,
                innerRadius = 0.75f,
                rounding = CornerRounding(radius = 0.35f, smoothing = 0.4f),
                innerRounding = CornerRounding(radius = 0.5f),
            ).normalized(),
        )
    }
}

private data class ScaledHeroGeometryKey(
    val widthBits: Int,
    val heightBits: Int,
    val strokeBits: Int,
    val wavelengthBits: Int,
)

private class CachedScaledHeroPaths(
    val circumferencePx: Float,
    val singleWavyPath: Path,
    val doubleWavyPath: Path,
    val fullTrackPath: Path,
)

// Main-thread-only geometry cache (at most 4 entries) so returning to Diary skips rebuilding
// RoundedPolygon cubics and Path transforms on Frame 1 draw.
private val scaledHeroPathsCache = HashMap<ScaledHeroGeometryKey, CachedScaledHeroPaths>(4)

private const val MIN_HERO_WAVE_VERTICES = 5
private const val MAX_FRAME_DELTA_NANOS = 100_000_000L // 100 ms clamp prevents jumps after stalls
private const val AMBIENT_WAVE_SLEEP_MS = 28L // VSYNC-aligned ~30 FPS pacing on 60/120 Hz displays
private const val MIN_WAVY_PROGRESS = 0.04f
private const val FULL_RING_THRESHOLD = 0.999f

private class HeroWavyProgressElement(
    private val progressProvider: () -> Float,
    private val color: Color,
    private val trackColor: Color,
    private val strokeWidth: Dp,
    private val gapSize: Dp,
    private val wavelength: Dp,
    private val waveSpeed: Dp,
    private val animateWave: Boolean,
) : ModifierNodeElement<HeroWavyProgressNode>() {

    override fun create(): HeroWavyProgressNode = HeroWavyProgressNode(
        progressProvider = progressProvider,
        color = color,
        trackColor = trackColor,
        strokeWidth = strokeWidth,
        gapSize = gapSize,
        wavelength = wavelength,
        waveSpeed = waveSpeed,
        animateWave = animateWave,
    )

    override fun update(node: HeroWavyProgressNode) {
        node.updateParams(
            progressProvider = progressProvider,
            color = color,
            trackColor = trackColor,
            strokeWidth = strokeWidth,
            gapSize = gapSize,
            wavelength = wavelength,
            waveSpeed = waveSpeed,
            animateWave = animateWave,
        )
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "heroWavyProgressRing"
        properties["color"] = color
        properties["trackColor"] = trackColor
        properties["strokeWidth"] = strokeWidth
        properties["gapSize"] = gapSize
        properties["wavelength"] = wavelength
        properties["waveSpeed"] = waveSpeed
        properties["animateWave"] = animateWave
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is HeroWavyProgressElement) return false
        return progressProvider === other.progressProvider &&
            color == other.color &&
            trackColor == other.trackColor &&
            strokeWidth == other.strokeWidth &&
            gapSize == other.gapSize &&
            wavelength == other.wavelength &&
            waveSpeed == other.waveSpeed &&
            animateWave == other.animateWave
    }

    override fun hashCode(): Int {
        var result = progressProvider.hashCode()
        result = 31 * result + color.hashCode()
        result = 31 * result + trackColor.hashCode()
        result = 31 * result + strokeWidth.hashCode()
        result = 31 * result + gapSize.hashCode()
        result = 31 * result + wavelength.hashCode()
        result = 31 * result + waveSpeed.hashCode()
        result = 31 * result + animateWave.hashCode()
        return result
    }
}

private class HeroWavyProgressNode(
    private var progressProvider: () -> Float,
    private var color: Color,
    private var trackColor: Color,
    private var strokeWidth: Dp,
    private var gapSize: Dp,
    private var wavelength: Dp,
    private var waveSpeed: Dp,
    private var animateWave: Boolean,
) : DelegatingNode() {

    // Plain Float field (not MutableState) so ambient ticks never notify Compose snapshots or
    // wake Recomposer:recompose — only this node's isolated RenderNode redraws.
    private var wavePhase: Float = 0f
    private var animationJob: Job? = null

    // Cached geometry & reusable Path/Matrix buffers (allocated once per node lifetime).
    private var cachedSize: Size = Size.Unspecified
    private var cachedStrokePx: Float = -1f
    private var cachedWavelengthPx: Float = -1f
    private var cachedWaveSpeedPx: Float = 0f
    private var cachedCircumferencePx: Float = 0f
    private var cachedSingleWavyPathLen: Float = -1f
    private var cachedTrackPathLen: Float = -1f
    private var progressMeasurePrepared: Boolean = false
    private var trackMeasurePrepared: Boolean = false

    private var lastPartialProgress: Float = -1f
    private var lastPartialPhase: Float = -1f
    private var lastTrackProgress: Float = -1f
    private var lastGapPx: Float = -1f

    private val scaleMatrix = Matrix()
    private val singleWavyPath = Path()
    private val doubleWavyPath = Path()
    private val fullTrackPath = Path()
    private val partialProgressPath = Path()
    private val partialTrackPath = Path()
    private val progressPathMeasure = PathMeasure()
    private val trackPathMeasure = PathMeasure()
    private var strokeStyle = Stroke(width = 0f, cap = StrokeCap.Round)

    private val cacheDrawNode = delegate(
        CacheDrawModifierNode {
            val strokePx = strokeWidth.toPx()
            val gapPx = gapSize.toPx()
            val wavelengthPx = wavelength.toPx()
            cachedWaveSpeedPx = waveSpeed.toPx()

            ensureBasePathsCached(
                size = size,
                strokePx = strokePx,
                wavelengthPx = wavelengthPx,
            )

            syncAnimationJob()

            onDrawBehind {
                val rawProgress = progressProvider()
                val progress = if (rawProgress.isNaN()) 0f else rawProgress.fastCoerceIn(0f, 1f)
                val center = size.center

                when {
                    progress <= 0.001f -> {
                        if (trackColor != Color.Transparent && trackColor != Color.Unspecified) {
                            drawPath(
                                path = fullTrackPath,
                                color = trackColor,
                                style = strokeStyle,
                            )
                        }
                    }

                    progress >= FULL_RING_THRESHOLD -> {
                        // Fast path: 0 PathMeasure calls, 0 CPU vertex transforms — GPU rotation only.
                        if (color != Color.Transparent && color != Color.Unspecified) {
                            withTransform({
                                rotate(degrees = -90f + wavePhase * 360f, pivot = center)
                            }) {
                                drawPath(
                                    path = singleWavyPath,
                                    color = color,
                                    style = strokeStyle,
                                )
                            }
                        }
                    }

                    else -> {
                        // Draw track arc (recomputed only when progress or gap changes).
                        if (trackColor != Color.Transparent && trackColor != Color.Unspecified) {
                            updatePartialTrackIfNeeded(progress = progress, gapPx = gapPx)
                            withTransform({
                                rotate(degrees = -90f, pivot = center)
                            }) {
                                drawPath(
                                    path = partialTrackPath,
                                    color = trackColor,
                                    style = strokeStyle,
                                )
                            }
                        }

                        if (color != Color.Transparent && color != Color.Unspecified) {
                            if (progress < MIN_WAVY_PROGRESS) {
                                // Smooth circular lead-in for very small percentages (<4%).
                                ensureTrackMeasurePrepared()
                                partialProgressPath.rewind()
                                trackPathMeasure.getSegment(
                                    startDistance = 0f,
                                    stopDistance = progress * cachedTrackPathLen,
                                    destination = partialProgressPath,
                                )
                                lastPartialProgress = -1f
                                withTransform({
                                    rotate(degrees = -90f, pivot = center)
                                }) {
                                    drawPath(
                                        path = partialProgressPath,
                                        color = color,
                                        style = strokeStyle,
                                    )
                                }
                            } else {
                                updatePartialWaveIfNeeded(progress = progress, phase = wavePhase)
                                withTransform({
                                    rotate(degrees = -90f + wavePhase * 360f, pivot = center)
                                }) {
                                    drawPath(
                                        path = partialProgressPath,
                                        color = color,
                                        style = strokeStyle,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
    )

    override fun onAttach() {
        syncAnimationJob()
    }

    override fun onDetach() {
        stopAnimationJob()
    }

    fun updateParams(
        progressProvider: () -> Float,
        color: Color,
        trackColor: Color,
        strokeWidth: Dp,
        gapSize: Dp,
        wavelength: Dp,
        waveSpeed: Dp,
        animateWave: Boolean,
    ) {
        val needsCacheRebuild = this.strokeWidth != strokeWidth ||
            this.gapSize != gapSize ||
            this.wavelength != wavelength ||
            this.waveSpeed != waveSpeed
        val needsDrawOnly = this.progressProvider !== progressProvider ||
            this.color != color ||
            this.trackColor != trackColor
        val animationToggled = this.animateWave != animateWave

        this.progressProvider = progressProvider
        this.color = color
        this.trackColor = trackColor
        this.strokeWidth = strokeWidth
        this.gapSize = gapSize
        this.wavelength = wavelength
        this.waveSpeed = waveSpeed
        this.animateWave = animateWave

        if (animationToggled || needsCacheRebuild) {
            syncAnimationJob()
        }
        when {
            needsCacheRebuild -> cacheDrawNode.invalidateDrawCache()
            needsDrawOnly -> cacheDrawNode.invalidateDraw()
        }
    }

    private fun ensureBasePathsCached(
        size: Size,
        strokePx: Float,
        wavelengthPx: Float,
    ) {
        if (
            cachedSize == size &&
            cachedStrokePx == strokePx &&
            cachedWavelengthPx == wavelengthPx
        ) {
            return
        }

        strokeStyle = Stroke(width = strokePx, cap = StrokeCap.Round)
        val isMainThread = Looper.myLooper() == Looper.getMainLooper()
        val cacheKey = ScaledHeroGeometryKey(
            widthBits = size.width.toRawBits(),
            heightBits = size.height.toRawBits(),
            strokeBits = strokePx.toRawBits(),
            wavelengthBits = wavelengthPx.toRawBits(),
        )
        val cachedScaled = if (isMainThread) scaledHeroPathsCache[cacheKey] else null

        if (cachedScaled != null) {
            cachedCircumferencePx = cachedScaled.circumferencePx
            singleWavyPath.rewind()
            singleWavyPath.addPath(cachedScaled.singleWavyPath)
            doubleWavyPath.rewind()
            doubleWavyPath.addPath(cachedScaled.doubleWavyPath)
            fullTrackPath.rewind()
            fullTrackPath.addPath(cachedScaled.fullTrackPath)
        } else {
            val radius = (size.minDimension / 2f - strokePx / 2f).coerceAtLeast(1f)
            cachedCircumferencePx = (2.0 * PI * radius).toFloat()

            val numVertices = computeHeroWaveVertexCount(
                minDimensionPx = size.minDimension,
                strokeWidthPx = strokePx,
                wavelengthPx = wavelengthPx,
            )

            val unitPolygons = getOrCreateHeroUnitPolygons(numVertices)

            val diameter = (size.minDimension - strokePx).coerceAtLeast(1f)
            scaleMatrix.reset()
            scaleMatrix.scale(x = diameter, y = diameter)

            unitPolygons.wavyPolygon.writeCubicsToPath(singleWavyPath, repeatCount = 1, closePath = true)
            scaleAndCenterPath(singleWavyPath, size)

            unitPolygons.wavyPolygon.writeCubicsToPath(doubleWavyPath, repeatCount = 2, closePath = true)
            scaleAndCenterPath(doubleWavyPath, size)

            unitPolygons.trackPolygon.writeCubicsToPath(fullTrackPath, repeatCount = 1, closePath = true)
            scaleAndCenterPath(fullTrackPath, size)

            if (isMainThread) {
                if (scaledHeroPathsCache.size >= 4) {
                    scaledHeroPathsCache.clear()
                }
                scaledHeroPathsCache[cacheKey] = CachedScaledHeroPaths(
                    circumferencePx = cachedCircumferencePx,
                    singleWavyPath = Path().apply { addPath(singleWavyPath) },
                    doubleWavyPath = Path().apply { addPath(doubleWavyPath) },
                    fullTrackPath = Path().apply { addPath(fullTrackPath) },
                )
            }
        }

        cachedSize = size
        cachedStrokePx = strokePx
        cachedWavelengthPx = wavelengthPx
        cachedSingleWavyPathLen = -1f
        cachedTrackPathLen = -1f
        progressMeasurePrepared = false
        trackMeasurePrepared = false
        lastPartialProgress = -1f
        lastPartialPhase = -1f
        lastTrackProgress = -1f
    }

    private fun ensureProgressMeasurePrepared() {
        if (progressMeasurePrepared) return
        progressPathMeasure.setPath(path = doubleWavyPath, forceClosed = true)
        cachedSingleWavyPathLen = progressPathMeasure.length / 2f
        progressMeasurePrepared = true
    }

    private fun ensureTrackMeasurePrepared() {
        if (trackMeasurePrepared) return
        trackPathMeasure.setPath(path = fullTrackPath, forceClosed = true)
        cachedTrackPathLen = trackPathMeasure.length
        trackMeasurePrepared = true
    }

    private fun scaleAndCenterPath(path: Path, size: Size) {
        path.transform(scaleMatrix)
        val bounds = path.getBounds()
        path.translate(size.center - bounds.center)
    }

    private fun updatePartialWaveIfNeeded(progress: Float, phase: Float) {
        if (lastPartialProgress == progress && lastPartialPhase == phase) return
        ensureProgressMeasurePrepared()
        partialProgressPath.rewind()
        val u = if (phase <= 0f) 0f else (1f - phase).fastCoerceIn(0f, 1f)
        val startDist = u * cachedSingleWavyPathLen
        val stopDist = startDist + progress * cachedSingleWavyPathLen
        progressPathMeasure.getSegment(
            startDistance = startDist,
            stopDistance = stopDist,
            destination = partialProgressPath,
        )
        lastPartialProgress = progress
        lastPartialPhase = phase
    }

    private fun updatePartialTrackIfNeeded(progress: Float, gapPx: Float) {
        if (lastTrackProgress == progress && lastGapPx == gapPx) return
        ensureTrackMeasurePrepared()
        partialTrackPath.rewind()
        val pStop = progress * cachedTrackPathLen
        val trackGap = minOf(pStop, gapPx)
        val capInset = minOf(pStop, cachedStrokePx / 2f)
        val spacing = capInset * 2f + trackGap
        val tStart = pStop + spacing
        val tStop = cachedTrackPathLen - spacing
        if (tStop > tStart) {
            trackPathMeasure.getSegment(
                startDistance = tStart,
                stopDistance = tStop,
                destination = partialTrackPath,
            )
        }
        lastTrackProgress = progress
        lastGapPx = gapPx
    }

    private fun syncAnimationJob() {
        val shouldRun = isAttached &&
            animateWave &&
            waveSpeed > 0.dp &&
            wavelength > 0.dp &&
            cachedCircumferencePx > 0f &&
            cachedWaveSpeedPx > 0f

        if (!shouldRun) {
            stopAnimationJob()
            return
        }
        if (animationJob?.isActive == true) return

        animationJob = coroutineScope.launch {
            var lastFrameNanos = withFrameNanos { it }
            while (isActive) {
                delay(AMBIENT_WAVE_SLEEP_MS)
                val nowNanos = withFrameNanos { it }
                val deltaNanos = nowNanos - lastFrameNanos
                lastFrameNanos = nowNanos
                val nextPhase = advanceHeroWavePhase(
                    currentPhase = wavePhase,
                    deltaNanos = deltaNanos,
                    waveSpeedPxPerSec = cachedWaveSpeedPx,
                    circumferencePx = cachedCircumferencePx,
                )
                if (nextPhase != wavePhase) {
                    wavePhase = nextPhase
                    cacheDrawNode.invalidateDraw()
                }
            }
        }
    }

    private fun stopAnimationJob() {
        animationJob?.cancel()
        animationJob = null
    }
}

private fun RoundedPolygon.writeCubicsToPath(
    path: Path,
    repeatCount: Int,
    closePath: Boolean,
) {
    path.rewind()
    val cubicsList = cubics
    if (cubicsList.isEmpty()) return
    val first = cubicsList[0]
    path.moveTo(first.anchor0X, first.anchor0Y)
    repeat(repeatCount) {
        for (i in cubicsList.indices) {
            val cubic = cubicsList[i]
            path.cubicTo(
                cubic.control0X,
                cubic.control0Y,
                cubic.control1X,
                cubic.control1Y,
                cubic.anchor1X,
                cubic.anchor1Y,
            )
        }
    }
    if (closePath) path.close()
}
