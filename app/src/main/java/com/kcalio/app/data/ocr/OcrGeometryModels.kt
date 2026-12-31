package com.kcalio.app.data.ocr

import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

data class OcrPoint(
    val x: Float,
    val y: Float,
)

data class OcrQuad(
    val topLeft: OcrPoint,
    val topRight: OcrPoint,
    val bottomRight: OcrPoint,
    val bottomLeft: OcrPoint,
) {
    val minX: Float
        get() = min(min(topLeft.x, topRight.x), min(bottomRight.x, bottomLeft.x))

    val maxX: Float
        get() = max(max(topLeft.x, topRight.x), max(bottomRight.x, bottomLeft.x))

    val minY: Float
        get() = min(min(topLeft.y, topRight.y), min(bottomRight.y, bottomLeft.y))

    val maxY: Float
        get() = max(max(topLeft.y, topRight.y), max(bottomRight.y, bottomLeft.y))

    val width: Float
        get() = max(
            hypot((topRight.x - topLeft.x).toDouble(), (topRight.y - topLeft.y).toDouble()),
            hypot((bottomRight.x - bottomLeft.x).toDouble(), (bottomRight.y - bottomLeft.y).toDouble()),
        ).toFloat()

    val height: Float
        get() = max(
            hypot((bottomLeft.x - topLeft.x).toDouble(), (bottomLeft.y - topLeft.y).toDouble()),
            hypot((bottomRight.x - topRight.x).toDouble(), (bottomRight.y - topRight.y).toDouble()),
        ).toFloat()

    val angleDeg: Float
        get() {
            val dx = topRight.x - topLeft.x
            val dy = topRight.y - topLeft.y
            return Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
        }

    fun sliceHorizontal(startFraction: Float, endFraction: Float): OcrQuad {
        val s = startFraction.coerceIn(0f, 1f)
        val e = endFraction.coerceIn(s, 1f)
        return OcrQuad(
            topLeft = lerp(topLeft, topRight, s),
            topRight = lerp(topLeft, topRight, e),
            bottomRight = lerp(bottomLeft, bottomRight, e),
            bottomLeft = lerp(bottomLeft, bottomRight, s),
        )
    }

    companion object {
        private fun lerp(a: OcrPoint, b: OcrPoint, t: Float): OcrPoint =
            OcrPoint(x = a.x + (b.x - a.x) * t, y = a.y + (b.y - a.y) * t)

        fun fromAxisAligned(left: Float, top: Float, right: Float, bottom: Float): OcrQuad =
            OcrQuad(
                topLeft = OcrPoint(left, top),
                topRight = OcrPoint(right, top),
                bottomRight = OcrPoint(right, bottom),
                bottomLeft = OcrPoint(left, bottom),
            )
    }
}

data class OcrTextBox(
    val text: String,
    val confidence: Float,
    val quad: OcrQuad,
    val left: Float = quad.minX,
    val top: Float = quad.minY,
    val right: Float = quad.maxX,
    val bottom: Float = quad.maxY,
    val angleDeg: Float = quad.angleDeg,
) {
    val centerX: Float get() = (left + right) * 0.5f
    val centerY: Float get() = (top + bottom) * 0.5f
    val boxWidth: Float get() = max(0f, right - left)
    val boxHeight: Float get() = max(0f, bottom - top)
}
