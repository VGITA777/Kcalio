package com.kcalio.app.ui.barcode

import android.graphics.Bitmap
import android.graphics.RectF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.kcalio.app.R
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt

private enum class CropDragHandle {
    NONE,
    TOP_LEFT,
    TOP_RIGHT,
    BOTTOM_LEFT,
    BOTTOM_RIGHT,
    LEFT,
    TOP,
    RIGHT,
    BOTTOM,
    MOVE,
}

private const val MIN_CROP_FRACTION = 0.12f

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)
@Composable
internal fun LabelCropOverlay(
    sourceBitmap: Bitmap,
    initialCropRect: RectF,
    initialRotationQuarterTurns: Int,
    onConfirmCrop: (cropRect: RectF, rotationQuarterTurns: Int) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val activeBitmap = sourceBitmap.takeIf { !it.isRecycled }
    val imageBitmap = remember(activeBitmap) {
        activeBitmap?.let { bmp ->
            runCatching { if (!bmp.isRecycled) bmp.asImageBitmap() else null }.getOrNull()
        }
    }

    var quarterTurns by remember(sourceBitmap) {
        mutableIntStateOf(((initialRotationQuarterTurns % 4) + 4) % 4)
    }
    var cropLeft by remember(sourceBitmap) {
        mutableFloatStateOf(initialCropRect.left.coerceIn(0f, 1f - MIN_CROP_FRACTION))
    }
    var cropTop by remember(sourceBitmap) {
        mutableFloatStateOf(initialCropRect.top.coerceIn(0f, 1f - MIN_CROP_FRACTION))
    }
    var cropRight by remember(sourceBitmap) {
        mutableFloatStateOf(initialCropRect.right.coerceIn(cropLeft + MIN_CROP_FRACTION, 1f))
    }
    var cropBottom by remember(sourceBitmap) {
        mutableFloatStateOf(initialCropRect.bottom.coerceIn(cropTop + MIN_CROP_FRACTION, 1f))
    }

    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    val density = LocalDensity.current
    val canvasPaddingPx = with(density) { 20.dp.toPx() }
    val handleHitRadiusPx = with(density) { 36.dp.toPx() }
    val edgeHitSlopPx = with(density) { 24.dp.toPx() }

    val scrimColor = MaterialTheme.colorScheme.scrim
    val frameColor = MaterialTheme.colorScheme.primaryContainer
    val handleColor = MaterialTheme.colorScheme.primary
    val gridColor = MaterialTheme.colorScheme.onPrimaryContainer

    val srcW = activeBitmap?.width?.toFloat()?.coerceAtLeast(1f) ?: 1f
    val srcH = activeBitmap?.height?.toFloat()?.coerceAtLeast(1f) ?: 1f
    val rotatedW = if (quarterTurns % 2 == 1) srcH else srcW
    val rotatedH = if (quarterTurns % 2 == 1) srcW else srcH

    fun computeDisplayImageRect(): RectF {
        val cw = canvasSize.width.toFloat()
        val ch = canvasSize.height.toFloat()
        if (cw <= 0f || ch <= 0f) return RectF(0f, 0f, 1f, 1f)
        val availW = (cw - canvasPaddingPx * 2f).coerceAtLeast(1f)
        val availH = (ch - canvasPaddingPx * 2f).coerceAtLeast(1f)
        val scale = min(availW / rotatedW, availH / rotatedH)
        val dispW = rotatedW * scale
        val dispH = rotatedH * scale
        val left = (cw - dispW) * 0.5f
        val top = (ch - dispH) * 0.5f
        return RectF(left, top, left + dispW, top + dispH)
    }

    val cropRegionCd = stringResource(R.string.label_crop_region_cd)

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(scrimColor),
    ) {
        // Top bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            TooltipBox(
                positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
                    TooltipAnchorPosition.Below,
                ),
                tooltip = {
                    PlainTooltip(caretShape = TooltipDefaults.caretShape()) {
                        Text(stringResource(R.string.portion_cancel))
                    }
                },
                state = rememberTooltipState(),
            ) {
                FilledTonalIconButton(
                    onClick = onCancel,
                    shapes = IconButtonDefaults.shapes(),
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_close),
                        contentDescription = stringResource(R.string.portion_cancel),
                    )
                }
            }

            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Text(
                    text = stringResource(R.string.label_crop_title),
                    style = MaterialTheme.typography.titleSmallEmphasized,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .padding(horizontal = 14.dp, vertical = 7.dp)
                        .semantics { heading() },
                )
            }

            TooltipBox(
                positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
                    TooltipAnchorPosition.Below,
                ),
                tooltip = {
                    PlainTooltip(caretShape = TooltipDefaults.caretShape()) {
                        Text(stringResource(R.string.label_crop_rotate_cd))
                    }
                },
                state = rememberTooltipState(),
            ) {
                FilledTonalIconButton(
                    onClick = {
                        // Rotate normalized crop rect 90 degrees clockwise to stay locked on the same label region
                        val oldL = cropLeft
                        val oldT = cropTop
                        val oldR = cropRight
                        val oldB = cropBottom
                        quarterTurns = (quarterTurns + 1) % 4
                        cropLeft = (1f - oldB).coerceIn(0f, 1f - MIN_CROP_FRACTION)
                        cropTop = oldL.coerceIn(0f, 1f - MIN_CROP_FRACTION)
                        cropRight = (1f - oldT).coerceIn(cropLeft + MIN_CROP_FRACTION, 1f)
                        cropBottom = oldR.coerceIn(cropTop + MIN_CROP_FRACTION, 1f)
                    },
                    shapes = IconButtonDefaults.shapes(),
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_rotate_right),
                        contentDescription = stringResource(R.string.label_crop_rotate_cd),
                    )
                }
            }
        }

        // Interactive image + crop frame workspace
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .onSizeChanged { canvasSize = it }
                .semantics { contentDescription = cropRegionCd }
                .pointerInput(quarterTurns, canvasSize) {
                    var activeHandle = CropDragHandle.NONE
                    detectDragGestures(
                        onDragStart = { startOffset ->
                            val imgRect = computeDisplayImageRect()
                            val rectL = imgRect.left + cropLeft * imgRect.width()
                            val rectT = imgRect.top + cropTop * imgRect.height()
                            val rectR = imgRect.left + cropRight * imgRect.width()
                            val rectB = imgRect.top + cropBottom * imgRect.height()

                            val dTL = hypot((startOffset.x - rectL).toDouble(), (startOffset.y - rectT).toDouble()).toFloat()
                            val dTR = hypot((startOffset.x - rectR).toDouble(), (startOffset.y - rectT).toDouble()).toFloat()
                            val dBL = hypot((startOffset.x - rectL).toDouble(), (startOffset.y - rectB).toDouble()).toFloat()
                            val dBR = hypot((startOffset.x - rectR).toDouble(), (startOffset.y - rectB).toDouble()).toFloat()

                            val minCorner = minOf(dTL, dTR, dBL, dBR)
                            activeHandle = when {
                                minCorner <= handleHitRadiusPx && minCorner == dTL -> CropDragHandle.TOP_LEFT
                                minCorner <= handleHitRadiusPx && minCorner == dTR -> CropDragHandle.TOP_RIGHT
                                minCorner <= handleHitRadiusPx && minCorner == dBL -> CropDragHandle.BOTTOM_LEFT
                                minCorner <= handleHitRadiusPx && minCorner == dBR -> CropDragHandle.BOTTOM_RIGHT
                                abs(startOffset.x - rectL) <= edgeHitSlopPx && startOffset.y in rectT..rectB -> CropDragHandle.LEFT
                                abs(startOffset.x - rectR) <= edgeHitSlopPx && startOffset.y in rectT..rectB -> CropDragHandle.RIGHT
                                abs(startOffset.y - rectT) <= edgeHitSlopPx && startOffset.x in rectL..rectR -> CropDragHandle.TOP
                                abs(startOffset.y - rectB) <= edgeHitSlopPx && startOffset.x in rectL..rectR -> CropDragHandle.BOTTOM
                                startOffset.x in rectL..rectR && startOffset.y in rectT..rectB -> CropDragHandle.MOVE
                                else -> CropDragHandle.NONE
                            }
                        },
                        onDragEnd = { activeHandle = CropDragHandle.NONE },
                        onDragCancel = { activeHandle = CropDragHandle.NONE },
                        onDrag = { change, dragAmount ->
                            if (activeHandle == CropDragHandle.NONE) return@detectDragGestures
                            change.consume()
                            val imgRect = computeDisplayImageRect()
                            val dx = dragAmount.x / imgRect.width().coerceAtLeast(1f)
                            val dy = dragAmount.y / imgRect.height().coerceAtLeast(1f)

                            when (activeHandle) {
                                CropDragHandle.TOP_LEFT -> {
                                    cropLeft = (cropLeft + dx).coerceIn(0f, cropRight - MIN_CROP_FRACTION)
                                    cropTop = (cropTop + dy).coerceIn(0f, cropBottom - MIN_CROP_FRACTION)
                                }
                                CropDragHandle.TOP_RIGHT -> {
                                    cropRight = (cropRight + dx).coerceIn(cropLeft + MIN_CROP_FRACTION, 1f)
                                    cropTop = (cropTop + dy).coerceIn(0f, cropBottom - MIN_CROP_FRACTION)
                                }
                                CropDragHandle.BOTTOM_LEFT -> {
                                    cropLeft = (cropLeft + dx).coerceIn(0f, cropRight - MIN_CROP_FRACTION)
                                    cropBottom = (cropBottom + dy).coerceIn(cropTop + MIN_CROP_FRACTION, 1f)
                                }
                                CropDragHandle.BOTTOM_RIGHT -> {
                                    cropRight = (cropRight + dx).coerceIn(cropLeft + MIN_CROP_FRACTION, 1f)
                                    cropBottom = (cropBottom + dy).coerceIn(cropTop + MIN_CROP_FRACTION, 1f)
                                }
                                CropDragHandle.LEFT -> {
                                    cropLeft = (cropLeft + dx).coerceIn(0f, cropRight - MIN_CROP_FRACTION)
                                }
                                CropDragHandle.RIGHT -> {
                                    cropRight = (cropRight + dx).coerceIn(cropLeft + MIN_CROP_FRACTION, 1f)
                                }
                                CropDragHandle.TOP -> {
                                    cropTop = (cropTop + dy).coerceIn(0f, cropBottom - MIN_CROP_FRACTION)
                                }
                                CropDragHandle.BOTTOM -> {
                                    cropBottom = (cropBottom + dy).coerceIn(cropTop + MIN_CROP_FRACTION, 1f)
                                }
                                CropDragHandle.MOVE -> {
                                    val w = cropRight - cropLeft
                                    val h = cropBottom - cropTop
                                    val nextL = (cropLeft + dx).coerceIn(0f, 1f - w)
                                    val nextT = (cropTop + dy).coerceIn(0f, 1f - h)
                                    cropLeft = nextL
                                    cropTop = nextT
                                    cropRight = nextL + w
                                    cropBottom = nextT + h
                                }
                                CropDragHandle.NONE -> Unit
                            }
                        },
                    )
                },
        ) {
            // Layer 1: Rotated source photo
            if (imageBitmap != null) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val imgRect = computeDisplayImageRect()
                    val cx = imgRect.centerX()
                    val cy = imgRect.centerY()
                    val scale = min(imgRect.width() / rotatedW, imgRect.height() / rotatedH)
                    val drawW = (srcW * scale).roundToInt().coerceAtLeast(1)
                    val drawH = (srcH * scale).roundToInt().coerceAtLeast(1)
                    val dstX = (cx - drawW * 0.5f).roundToInt()
                    val dstY = (cy - drawH * 0.5f).roundToInt()

                    rotate(degrees = quarterTurns * 90f, pivot = Offset(cx, cy)) {
                        drawImage(
                            image = imageBitmap,
                            dstOffset = IntOffset(dstX, dstY),
                            dstSize = IntSize(drawW, drawH),
                        )
                    }
                }
            }

            // Layer 2: Scrim cutout, frame, thirds grid, and corner brackets
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen },
            ) {
                val imgRect = computeDisplayImageRect()
                val rectL = imgRect.left + cropLeft * imgRect.width()
                val rectT = imgRect.top + cropTop * imgRect.height()
                val rectR = imgRect.left + cropRight * imgRect.width()
                val rectB = imgRect.top + cropBottom * imgRect.height()
                val rectW = (rectR - rectL).coerceAtLeast(1f)
                val rectH = (rectB - rectT).coerceAtLeast(1f)

                // Dim outside crop rectangle
                drawRect(color = scrimColor, alpha = 0.58f)
                drawRect(
                    color = Color.Transparent,
                    topLeft = Offset(rectL, rectT),
                    size = Size(rectW, rectH),
                    blendMode = BlendMode.Clear,
                )

                // Subtle rule-of-thirds alignment grid
                val gridStroke = 1.dp.toPx()
                for (i in 1..2) {
                    val x = rectL + rectW * (i / 3f)
                    drawLine(
                        color = gridColor,
                        start = Offset(x, rectT),
                        end = Offset(x, rectB),
                        strokeWidth = gridStroke,
                        alpha = 0.28f,
                    )
                    val y = rectT + rectH * (i / 3f)
                    drawLine(
                        color = gridColor,
                        start = Offset(rectL, y),
                        end = Offset(rectR, y),
                        strokeWidth = gridStroke,
                        alpha = 0.28f,
                    )
                }

                // Crop border
                drawRect(
                    color = frameColor,
                    topLeft = Offset(rectL, rectT),
                    size = Size(rectW, rectH),
                    style = Stroke(width = 2.dp.toPx()),
                )

                // Bold corner brackets
                val bracketLen = min(26.dp.toPx(), min(rectW, rectH) * 0.35f)
                val bracketStroke = 4.5.dp.toPx()
                val corners = listOf(
                    Triple(Offset(rectL, rectT), Offset(rectL + bracketLen, rectT), Offset(rectL, rectT + bracketLen)),
                    Triple(Offset(rectR, rectT), Offset(rectR - bracketLen, rectT), Offset(rectR, rectT + bracketLen)),
                    Triple(Offset(rectL, rectB), Offset(rectL + bracketLen, rectB), Offset(rectL, rectB - bracketLen)),
                    Triple(Offset(rectR, rectB), Offset(rectR - bracketLen, rectB), Offset(rectR, rectB - bracketLen)),
                )
                for ((corner, horizEnd, vertEnd) in corners) {
                    drawLine(
                        color = handleColor,
                        start = corner,
                        end = horizEnd,
                        strokeWidth = bracketStroke,
                        cap = StrokeCap.Round,
                    )
                    drawLine(
                        color = handleColor,
                        start = corner,
                        end = vertEnd,
                        strokeWidth = bracketStroke,
                        cap = StrokeCap.Round,
                    )
                }
            }
        }

        // Bottom controls
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = stringResource(R.string.label_crop_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 460.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val secondaryHeight = ButtonDefaults.MinHeight
                    OutlinedButton(
                        onClick = {
                            cropLeft = 0.04f
                            cropTop = 0.04f
                            cropRight = 0.96f
                            cropBottom = 0.96f
                        },
                        shapes = ButtonDefaults.shapesFor(secondaryHeight),
                        modifier = Modifier
                            .weight(0.85f)
                            .defaultMinSize(minHeight = 48.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.label_crop_reset),
                            style = ButtonDefaults.textStyleFor(secondaryHeight),
                            maxLines = 1,
                        )
                    }

                    val primaryHeight = ButtonDefaults.MediumContainerHeight
                    Button(
                        onClick = {
                            onConfirmCrop(
                                RectF(cropLeft, cropTop, cropRight, cropBottom),
                                quarterTurns,
                            )
                        },
                        shapes = ButtonDefaults.shapesFor(primaryHeight),
                        contentPadding = ButtonDefaults.contentPaddingFor(primaryHeight),
                        modifier = Modifier
                            .weight(1.4f)
                            .height(primaryHeight),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_document_scanner),
                            contentDescription = null,
                            modifier = Modifier.size(ButtonDefaults.iconSizeFor(primaryHeight)),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.label_crop_scan_cta),
                            style = ButtonDefaults.textStyleFor(primaryHeight),
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}
