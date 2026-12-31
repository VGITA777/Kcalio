package com.kcalio.app.data.ocr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class NutritionLabelPreprocessorTest {

    @Test
    fun computeRoiCropBounds_computesExpectedPixelsForStandardFractions() {
        val bounds = computeRoiCropBounds(
            imageWidth = 1000,
            imageHeight = 2000,
            leftFraction = 0.1f,
            topFraction = 0.25f,
            rightFraction = 0.9f,
            bottomFraction = 0.75f,
        )

        assertEquals(RoiCropBounds(left = 100, top = 500, width = 800, height = 1000), bounds)
    }

    @Test
    fun computeRoiCropBounds_clampsOutOfRangeAndHandlesNonFiniteOrInvertedRoi() {
        val clamped = computeRoiCropBounds(
            imageWidth = 800,
            imageHeight = 600,
            leftFraction = -0.25f,
            topFraction = -0.1f,
            rightFraction = 1.5f,
            bottomFraction = 1.2f,
        )
        assertEquals(RoiCropBounds(0, 0, 800, 600), clamped)

        val nonFiniteCases = listOf(
            floatArrayOf(Float.NaN, 0.1f, 0.9f, 0.9f),
            floatArrayOf(0.1f, Float.POSITIVE_INFINITY, 0.9f, 0.9f),
            floatArrayOf(0.1f, 0.1f, Float.NEGATIVE_INFINITY, 0.9f),
            floatArrayOf(0.1f, 0.1f, 0.9f, Float.NaN),
        )
        for (fractions in nonFiniteCases) {
            assertEquals(
                RoiCropBounds(0, 0, 800, 600),
                computeRoiCropBounds(800, 600, fractions[0], fractions[1], fractions[2], fractions[3]),
            )
        }

        assertEquals(
            RoiCropBounds(0, 0, 800, 600),
            computeRoiCropBounds(800, 600, 0.6f, 0.2f, 0.4f, 0.8f),
        )
        assertEquals(
            RoiCropBounds(0, 0, 800, 600),
            computeRoiCropBounds(800, 600, 0.2f, 0.5f, 0.8f, 0.5f),
        )

        val tinyEdge = computeRoiCropBounds(
            imageWidth = 100,
            imageHeight = 100,
            leftFraction = 0.999f,
            topFraction = 0.999f,
            rightFraction = 1.0f,
            bottomFraction = 1.0f,
        )
        assertTrue(tinyEdge.width >= 1)
        assertTrue(tinyEdge.height >= 1)
        assertTrue(tinyEdge.left + tinyEdge.width <= 100)
        assertTrue(tinyEdge.top + tinyEdge.height <= 100)
    }

    @Test
    fun computeRoiCropBounds_rejectsNonPositiveImageDimensions() {
        for ((w, h) in listOf(0 to 100, 100 to 0, -5 to 100, 100 to -5)) {
            try {
                computeRoiCropBounds(w, h, 0.1f, 0.1f, 0.9f, 0.9f)
                fail("Expected IllegalArgumentException for ($w, $h)")
            } catch (_: IllegalArgumentException) {
            }
        }
    }

    @Test
    fun computeDetInputDimensions_roundsToMultiplesOf32CapsLargeAndUpscalesTiny() {
        // Large portrait photo (1500x2000 -> capped at 1280 longest edge, both % 32 == 0)
        val (w1, h1) = computeDetInputDimensions(1500, 2000)
        assertEquals(960, w1)
        assertEquals(1280, h1)
        assertEquals(0, w1 % 32)
        assertEquals(0, h1 % 32)

        // Medium photo (975x1390 -> capped at 1280)
        val (w2, h2) = computeDetInputDimensions(975, 1390)
        assertEquals(896, w2)
        assertEquals(1280, h2)
        assertEquals(0, w2 % 32)
        assertEquals(0, h2 % 32)

        // Tiny 225x225 screenshot -> gently upscaled (~2.84x -> 640x640)
        val (w3, h3) = computeDetInputDimensions(225, 225)
        assertEquals(640, w3)
        assertEquals(640, h3)

        // Already mid-sized 800x600 -> stays close, rounded to 32
        val (w4, h4) = computeDetInputDimensions(800, 600)
        assertEquals(800, w4)
        assertEquals(608, h4)
    }

    @Test
    fun bitmapPixelsToBgrNormalizedNchw_ordersBgrChannelsAndNormalizesToMinusOnePlusOne() {
        // 2x1 pixels: pure Red (255, 0, 0), pure Blue (0, 0, 255)
        val pixels = intArrayOf(
            0xFFFF0000.toInt(),
            0xFF0000FF.toInt(),
        )
        val tensor = bitmapPixelsToBgrNormalizedNchw(pixels, width = 2, height = 1, mean = 0.5f, std = 0.5f)
        assertEquals(6, tensor.size)

        // Channel 0 (B): [0 -> -1.0, 255 -> +1.0]
        assertEquals(-1.0f, tensor[0], 1e-4f)
        assertEquals(1.0f, tensor[1], 1e-4f)
        // Channel 1 (G): [0 -> -1.0, 0 -> -1.0]
        assertEquals(-1.0f, tensor[2], 1e-4f)
        assertEquals(-1.0f, tensor[3], 1e-4f)
        // Channel 2 (R): [255 -> +1.0, 0 -> -1.0]
        assertEquals(1.0f, tensor[4], 1e-4f)
        assertEquals(-1.0f, tensor[5], 1e-4f)
    }

    @Test
    fun packRecBatchPixelsToBgrNchw_padsShortCropsWithZerosAndComputesValidRatios() {
        val h = 4
        val crop1W = 4
        val crop2W = 8
        val whitePixels1 = IntArray(crop1W * h) { 0xFFFFFFFF.toInt() }
        val blackPixels2 = IntArray(crop2W * h) { 0xFF000000.toInt() }

        val batch = packRecBatchPixelsToBgrNchw(
            cropPixels = listOf(whitePixels1 to crop1W, blackPixels2 to crop2W),
            targetHeight = h,
            minWidth = 8,
            maxWidth = 32,
        )

        assertEquals(2, batch.batchSize)
        assertEquals(4, batch.height)
        assertEquals(8, batch.width)
        assertEquals(0.5f, batch.validWidthRatios[0], 1e-4f)
        assertEquals(1.0f, batch.validWidthRatios[1], 1e-4f)

        // Sample 0, channel 0, row 0: cols 0..3 are white (+1.0), cols 4..7 are zero-padded (0.0)
        assertEquals(1.0f, batch.data[0], 1e-4f)
        assertEquals(1.0f, batch.data[3], 1e-4f)
        assertEquals(0.0f, batch.data[4], 1e-4f)
        assertEquals(0.0f, batch.data[7], 1e-4f)
    }
}
