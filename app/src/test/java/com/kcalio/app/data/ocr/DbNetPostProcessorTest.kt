package com.kcalio.app.data.ocr

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DbNetPostProcessorTest {

    @Test
    fun extractBoxes_detectsTwoHorizontalTableCellsAndMapsToOriginalCoordinates() {
        val mapW = 128
        val mapH = 64
        val prob = FloatArray(mapW * mapH)

        // Draw left label box [10..50, 20..30] and right value box [80..105, 20..30]
        fillRect(prob, mapW, mapH, 10, 20, 50, 30, 0.92f)
        fillRect(prob, mapW, mapH, 80, 20, 105, 30, 0.90f)
        // Low-score noise should be rejected (< boxThresh = 0.5f)
        fillRect(prob, mapW, mapH, 10, 45, 30, 52, 0.38f)

        val boxes = DbNetPostProcessor.extractBoxes(
            probMap = prob,
            mapWidth = mapW,
            mapHeight = mapH,
            origWidth = 640,
            origHeight = 320,
        )

        assertEquals(2, boxes.size)
        // Ordered left-to-right on the same row
        assertTrue(boxes[0].quad.minX < boxes[1].quad.minX)
        // Mapped back to 5x scale (640/128 = 5, 320/64 = 5) with DBNet unclip expansion
        assertTrue(boxes[0].quad.topLeft.x <= 55f)
        assertTrue(boxes[0].quad.topRight.x >= 245f)
        assertTrue(boxes[1].quad.topLeft.x in 340f..405f)
        assertTrue(boxes[1].quad.topRight.x in 520f..580f)
        assertTrue(boxes.all { it.score >= 0.75f })
    }

    @Test
    fun extractBoxes_detectsTiltedTextRegionWithOrientedAngle() {
        val mapW = 160
        val mapH = 160
        val prob = FloatArray(mapW * mapH)
        val angleDeg = -14.0
        val rad = angleDeg * PI / 180.0
        val cosA = cos(rad)
        val sinA = sin(rad)
        val cx = 80.0
        val cy = 80.0

        // Paint a rotated 70x12 bar tilted by -14 degrees
        for (y in 0 until mapH) {
            for (x in 0 until mapW) {
                val dx = x - cx
                val dy = y - cy
                val u = dx * cosA + dy * sinA
                val v = -dx * sinA + dy * cosA
                if (abs(u) <= 35.0 && abs(v) <= 6.0) {
                    prob[y * mapW + x] = 0.95f
                }
            }
        }

        val boxes = DbNetPostProcessor.extractBoxes(
            probMap = prob,
            mapWidth = mapW,
            mapHeight = mapH,
            origWidth = 640,
            origHeight = 640,
            useDilation = false,
        )

        assertEquals(1, boxes.size)
        val quad = boxes.first().quad
        // Detected angle should closely match -14 degrees
        assertEquals(-14f, quad.angleDeg, 4.0f)
        // Width should be much greater than height
        assertTrue(quad.width > quad.height * 2.5f)
    }

    @Test
    fun orderPointsClockwise_alwaysReturnsTlTrBrBl() {
        val unordered = listOf(
            OcrPoint(100f, 50f),
            OcrPoint(20f, 50f),
            OcrPoint(100f, 10f),
            OcrPoint(20f, 10f),
        )
        val ordered = DbNetPostProcessor.orderPointsClockwise(unordered)
        assertEquals(OcrPoint(20f, 10f), ordered.topLeft)
        assertEquals(OcrPoint(100f, 10f), ordered.topRight)
        assertEquals(OcrPoint(100f, 50f), ordered.bottomRight)
        assertEquals(OcrPoint(20f, 50f), ordered.bottomLeft)
    }

    @Test
    fun extractBoxes_blankProbabilityMapReturnsEmptyList() {
        val boxes = DbNetPostProcessor.extractBoxes(
            probMap = FloatArray(64 * 64),
            mapWidth = 64,
            mapHeight = 64,
            origWidth = 320,
            origHeight = 320,
        )
        assertTrue(boxes.isEmpty())
    }

    private fun fillRect(
        map: FloatArray,
        w: Int,
        h: Int,
        x1: Int,
        y1: Int,
        x2: Int,
        y2: Int,
        value: Float,
    ) {
        for (y in y1.coerceIn(0, h - 1)..y2.coerceIn(0, h - 1)) {
            for (x in x1.coerceIn(0, w - 1)..x2.coerceIn(0, w - 1)) {
                map[y * w + x] = value
            }
        }
    }
}
