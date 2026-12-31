package com.kcalio.app.data.ocr

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

internal const val DEFAULT_DET_MAX_SIDE_PX = 1280
internal const val DEFAULT_DET_MIN_UPSCALE_SIDE_PX = 640
internal const val DEFAULT_DET_MAX_UPSCALE_FACTOR = 3.0f
internal const val DEFAULT_REC_TARGET_HEIGHT_PX = 48
internal const val DEFAULT_REC_MIN_WIDTH_PX = 320
internal const val DEFAULT_REC_MAX_WIDTH_PX = 1280

internal data class RoiCropBounds(
    val left: Int,
    val top: Int,
    val width: Int,
    val height: Int,
)

internal data class RecBatchTensor(
    val data: FloatArray,
    val batchSize: Int,
    val height: Int,
    val width: Int,
    val validWidthRatios: FloatArray,
)

internal fun computeRoiCropBounds(
    imageWidth: Int,
    imageHeight: Int,
    leftFraction: Float,
    topFraction: Float,
    rightFraction: Float,
    bottomFraction: Float,
): RoiCropBounds {
    require(imageWidth > 0) { "imageWidth must be > 0, got $imageWidth" }
    require(imageHeight > 0) { "imageHeight must be > 0, got $imageHeight" }

    if (!leftFraction.isFinite() ||
        !topFraction.isFinite() ||
        !rightFraction.isFinite() ||
        !bottomFraction.isFinite()
    ) {
        return RoiCropBounds(0, 0, imageWidth, imageHeight)
    }

    val l = leftFraction.coerceIn(0f, 1f)
    val t = topFraction.coerceIn(0f, 1f)
    val r = rightFraction.coerceIn(0f, 1f)
    val b = bottomFraction.coerceIn(0f, 1f)

    if (r <= l || b <= t) {
        return RoiCropBounds(0, 0, imageWidth, imageHeight)
    }

    val leftPx = (l * imageWidth).toInt().coerceIn(0, imageWidth - 1)
    val topPx = (t * imageHeight).toInt().coerceIn(0, imageHeight - 1)
    val rightPx = (r * imageWidth).roundToInt().coerceIn(leftPx + 1, imageWidth)
    val bottomPx = (b * imageHeight).roundToInt().coerceIn(topPx + 1, imageHeight)

    return RoiCropBounds(
        left = leftPx,
        top = topPx,
        width = rightPx - leftPx,
        height = bottomPx - topPx,
    )
}

/**
 * Exact inverse of Compose `ContentScale.Crop` mapping a viewfinder-space reticle rectangle
 * onto normalized [0..1] coordinates of the captured upright bitmap.
 */
internal fun mapReticleToNormalizedBitmapRoi(
    viewfinderWidth: Float,
    viewfinderHeight: Float,
    reticleLeft: Float,
    reticleTop: Float,
    reticleRight: Float,
    reticleBottom: Float,
    bitmapWidth: Int,
    bitmapHeight: Int,
    marginFraction: Float = 0.06f,
): RectF {
    if (viewfinderWidth <= 0f ||
        viewfinderHeight <= 0f ||
        bitmapWidth <= 0 ||
        bitmapHeight <= 0 ||
        !viewfinderWidth.isFinite() ||
        !viewfinderHeight.isFinite() ||
        reticleRight <= reticleLeft ||
        reticleBottom <= reticleTop
    ) {
        return RectF(0f, 0f, 1f, 1f)
    }

    val bmW = bitmapWidth.toFloat()
    val bmH = bitmapHeight.toFloat()
    // ContentScale.Crop scales the bitmap uniformly by max(vfW / bmW, vfH / bmH) and centers it.
    val scale = max(viewfinderWidth / bmW, viewfinderHeight / bmH)
    val scaledW = bmW * scale
    val scaledH = bmH * scale
    val offsetX = (viewfinderWidth - scaledW) * 0.5f
    val offsetY = (viewfinderHeight - scaledH) * 0.5f

    val rawLeft = ((reticleLeft - offsetX) / scaledW).coerceIn(0f, 1f)
    val rawTop = ((reticleTop - offsetY) / scaledH).coerceIn(0f, 1f)
    val rawRight = ((reticleRight - offsetX) / scaledW).coerceIn(0f, 1f)
    val rawBottom = ((reticleBottom - offsetY) / scaledH).coerceIn(0f, 1f)

    if (rawRight <= rawLeft || rawBottom <= rawTop) {
        return RectF(0f, 0f, 1f, 1f)
    }

    val margin = marginFraction.coerceIn(0f, 0.25f)
    val expandX = (rawRight - rawLeft) * margin
    val expandY = (rawBottom - rawTop) * margin

    return RectF(
        (rawLeft - expandX).coerceIn(0f, 1f),
        (rawTop - expandY).coerceIn(0f, 1f),
        (rawRight + expandX).coerceIn(0f, 1f),
        (rawBottom + expandY).coerceIn(0f, 1f),
    )
}

/**
 * Computes PP-OCRv5 detector input dimensions (multiples of 32), capping large images
 * at [maxSidePx] and gently upscaling tiny images up to [maxUpscaleFactor].
 */
internal fun computeDetInputDimensions(
    width: Int,
    height: Int,
    maxSidePx: Int = DEFAULT_DET_MAX_SIDE_PX,
    minSideUpscalePx: Int = DEFAULT_DET_MIN_UPSCALE_SIDE_PX,
    maxUpscaleFactor: Float = DEFAULT_DET_MAX_UPSCALE_FACTOR,
): Pair<Int, Int> {
    require(width > 0) { "width must be > 0, got $width" }
    require(height > 0) { "height must be > 0, got $height" }
    require(maxSidePx >= 32) { "maxSidePx must be >= 32, got $maxSidePx" }

    val longest = max(width, height).toFloat()
    val scale = when {
        longest > maxSidePx -> maxSidePx.toFloat() / longest
        longest < minSideUpscalePx -> min(
            minSideUpscalePx.toFloat() / longest,
            maxUpscaleFactor.coerceAtLeast(1.0f),
        )
        else -> 1.0f
    }

    val targetW = roundToMultipleOf32((width * scale).roundToInt()).coerceIn(32, maxSidePx)
    val targetH = roundToMultipleOf32((height * scale).roundToInt()).coerceIn(32, maxSidePx)
    return targetW to targetH
}

private fun roundToMultipleOf32(value: Int): Int {
    if (value <= 32) return 32
    return ((value + 16) / 32) * 32
}

/**
 * Converts ARGB_8888 pixels into BGR NCHW float tensor normalized as `(c / 255 - mean) / std`,
 * matching RapidOCR's `LoadImage` + `DetPreProcess` (`mean = 0.5, std = 0.5`).
 */
internal fun bitmapPixelsToBgrNormalizedNchw(
    argbPixels: IntArray,
    width: Int,
    height: Int,
    mean: Float = 0.5f,
    std: Float = 0.5f,
): FloatArray {
    require(width > 0 && height > 0) { "width and height must be positive" }
    require(argbPixels.size == width * height) {
        "argbPixels length (${argbPixels.size}) must equal width * height (${width * height})"
    }
    require(std != 0f) { "std must be non-zero" }

    val planeSize = width * height
    val output = FloatArray(3 * planeSize)
    val invScale = 1f / (255f * std)
    val shift = mean / std

    val gOffset = planeSize
    val rOffset = planeSize * 2

    for (i in 0 until planeSize) {
        val pixel = argbPixels[i]
        val r = (pixel ushr 16) and 0xFF
        val g = (pixel ushr 8) and 0xFF
        val b = pixel and 0xFF
        output[i] = b * invScale - shift
        output[gOffset + i] = g * invScale - shift
        output[rOffset + i] = r * invScale - shift
    }
    return output
}

/**
 * Packs a batch of ARGB pixel buffers (already resized to height == [targetHeight]) into a single
 * `[batchSize, 3, targetHeight, batchWidth]` BGR NCHW float tensor, right-padded with `0.0f`
 * (representing mid-gray after `(x / 255 - 0.5) / 0.5` normalization, matching RapidOCR).
 */
internal fun packRecBatchPixelsToBgrNchw(
    cropPixels: List<Pair<IntArray, Int>>,
    targetHeight: Int = DEFAULT_REC_TARGET_HEIGHT_PX,
    minWidth: Int = DEFAULT_REC_MIN_WIDTH_PX,
    maxWidth: Int = DEFAULT_REC_MAX_WIDTH_PX,
): RecBatchTensor {
    require(cropPixels.isNotEmpty()) { "cropPixels must not be empty" }
    require(targetHeight > 0) { "targetHeight must be positive" }

    val maxCropWidth = cropPixels.maxOf { it.second }
    val batchWidth = max(minWidth, min(maxWidth, maxCropWidth))
    val batchSize = cropPixels.size
    val planeSize = targetHeight * batchWidth
    val sampleStride = 3 * planeSize
    val data = FloatArray(batchSize * sampleStride)
    val validRatios = FloatArray(batchSize)

    val invScale = 1f / 127.5f

    for (b in 0 until batchSize) {
        val (pixels, cropW) = cropPixels[b]
        val copyW = min(cropW, batchWidth)
        validRatios[b] = copyW.toFloat() / batchWidth.toFloat()
        val sampleBase = b * sampleStride
        val gBase = sampleBase + planeSize
        val rBase = sampleBase + planeSize * 2

        for (y in 0 until targetHeight) {
            val srcRow = y * cropW
            val dstRow = y * batchWidth
            for (x in 0 until copyW) {
                val px = pixels[srcRow + x]
                val r = (px ushr 16) and 0xFF
                val g = (px ushr 8) and 0xFF
                val blue = px and 0xFF
                data[sampleBase + dstRow + x] = blue * invScale - 1f
                data[gBase + dstRow + x] = g * invScale - 1f
                data[rBase + dstRow + x] = r * invScale - 1f
            }
        }
    }

    return RecBatchTensor(
        data = data,
        batchSize = batchSize,
        height = targetHeight,
        width = batchWidth,
        validWidthRatios = validRatios,
    )
}

class NutritionLabelPreprocessor {

    fun toSoftwareArgbBitmap(bitmap: Bitmap): Pair<Bitmap, Boolean> {
        require(!bitmap.isRecycled) { "Input bitmap must not be recycled." }
        require(bitmap.width > 0 && bitmap.height > 0) {
            "Input bitmap dimensions must be positive."
        }
        return if (bitmap.config == Bitmap.Config.HARDWARE || bitmap.config != Bitmap.Config.ARGB_8888) {
            val copy = bitmap.copy(Bitmap.Config.ARGB_8888, false)
                ?: throw IllegalStateException("Unable to copy bitmap to ARGB_8888.")
            copy to true
        } else {
            bitmap to false
        }
    }

    fun prepareDetectorInput(
        sourceBitmap: Bitmap,
        maxSidePx: Int = DEFAULT_DET_MAX_SIDE_PX,
    ): Triple<FloatArray, Int, Int> {
        val (targetW, targetH) = computeDetInputDimensions(
            width = sourceBitmap.width,
            height = sourceBitmap.height,
            maxSidePx = maxSidePx,
        )
        var scaled: Bitmap? = null
        return try {
            val working = if (sourceBitmap.width != targetW || sourceBitmap.height != targetH) {
                Bitmap.createScaledBitmap(sourceBitmap, targetW, targetH, true).also { scaled = it }
            } else {
                sourceBitmap
            }
            val pixels = IntArray(targetW * targetH)
            working.getPixels(pixels, 0, targetW, 0, 0, targetW, targetH)
            val tensor = bitmapPixelsToBgrNormalizedNchw(
                argbPixels = pixels,
                width = targetW,
                height = targetH,
                mean = 0.5f,
                std = 0.5f,
            )
            Triple(tensor, targetW, targetH)
        } finally {
            scaled?.let { if (!it.isRecycled && it !== sourceBitmap) it.recycle() }
        }
    }

    /**
     * Perspective-rectifies a detected text quad into an upright horizontal crop using
     * `Matrix.setPolyToPoly`. Rotates 90 degrees CCW if the crop is strongly vertical.
     */
    fun warpQuadCrop(source: Bitmap, quad: OcrQuad): Bitmap {
        val cropW = max(1, quad.width.roundToInt())
        val cropH = max(1, quad.height.roundToInt())

        val srcPts = floatArrayOf(
            quad.topLeft.x,
            quad.topLeft.y,
            quad.topRight.x,
            quad.topRight.y,
            quad.bottomRight.x,
            quad.bottomRight.y,
            quad.bottomLeft.x,
            quad.bottomLeft.y,
        )
        val dstPts = floatArrayOf(
            0f,
            0f,
            cropW.toFloat(),
            0f,
            cropW.toFloat(),
            cropH.toFloat(),
            0f,
            cropH.toFloat(),
        )

        val matrix = Matrix()
        val mapped = matrix.setPolyToPoly(srcPts, 0, dstPts, 0, 4)

        val warped = Bitmap.createBitmap(cropW, cropH, Bitmap.Config.ARGB_8888)
        if (mapped) {
            val canvas = Canvas(warped)
            val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
            canvas.drawBitmap(source, matrix, paint)
        } else {
            val left = quad.minX.toInt().coerceIn(0, source.width - 1)
            val top = quad.minY.toInt().coerceIn(0, source.height - 1)
            val right = ceil(quad.maxX.toDouble()).toInt().coerceIn(left + 1, source.width)
            val bottom = ceil(quad.maxY.toDouble()).toInt().coerceIn(top + 1, source.height)
            val fallback = Bitmap.createBitmap(source, left, top, right - left, bottom - top)
            warped.recycle()
            return fallback
        }

        if (cropH.toFloat() >= cropW.toFloat() * 1.5f) {
            val rotMatrix = Matrix().apply { postRotate(-90f) }
            val rotated = Bitmap.createBitmap(warped, 0, 0, warped.width, warped.height, rotMatrix, true)
            if (rotated !== warped && !warped.isRecycled) {
                warped.recycle()
            }
            return rotated
        }
        return warped
    }

    internal fun prepareRecognizerBatch(
        crops: List<Bitmap>,
        targetHeight: Int = DEFAULT_REC_TARGET_HEIGHT_PX,
        minWidth: Int = DEFAULT_REC_MIN_WIDTH_PX,
        maxWidth: Int = DEFAULT_REC_MAX_WIDTH_PX,
    ): RecBatchTensor {
        val resizedList = ArrayList<Pair<IntArray, Int>>(crops.size)
        for (crop in crops) {
            val ratio = crop.width.toFloat() / max(1, crop.height).toFloat()
            val resizedW = ceil((targetHeight * ratio).toDouble())
                .toInt()
                .coerceIn(1, maxWidth)
            var scaled: Bitmap? = null
            try {
                val working = if (crop.width != resizedW || crop.height != targetHeight) {
                    Bitmap.createScaledBitmap(crop, resizedW, targetHeight, true).also { scaled = it }
                } else {
                    crop
                }
                val pixels = IntArray(resizedW * targetHeight)
                working.getPixels(pixels, 0, resizedW, 0, 0, resizedW, targetHeight)
                resizedList.add(pixels to resizedW)
            } finally {
                scaled?.let { if (!it.isRecycled && it !== crop) it.recycle() }
            }
        }
        return packRecBatchPixelsToBgrNchw(
            cropPixels = resizedList,
            targetHeight = targetHeight,
            minWidth = minWidth,
            maxWidth = maxWidth,
        )
    }
}
