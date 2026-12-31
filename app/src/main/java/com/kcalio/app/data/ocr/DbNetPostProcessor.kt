package com.kcalio.app.data.ocr

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

data class DetectedQuad(
    val quad: OcrQuad,
    val score: Float,
)

/**
 * Pure-Kotlin Differentiable Binarization (DBNet) post-processor matching RapidOCR/PP-OCRv5.
 * Zero OpenCV, PyClipper, or Shapely dependencies.
 */
object DbNetPostProcessor {

    private const val DEFAULT_THRESH = 0.3f
    private const val DEFAULT_BOX_THRESH = 0.5f
    private const val DEFAULT_UNCLIP_RATIO = 1.6f
    private const val DEFAULT_MAX_CANDIDATES = 1000
    private const val MIN_COMPONENT_SIDE = 3.0f
    private const val MIN_OUTPUT_SIDE = 3.0f

    private val NEIGHBOR_DX = intArrayOf(-1, 0, 1, -1, 1, -1, 0, 1)
    private val NEIGHBOR_DY = intArrayOf(-1, -1, -1, 0, 0, 1, 1, 1)

    fun extractBoxes(
        probMap: FloatArray,
        mapWidth: Int,
        mapHeight: Int,
        origWidth: Int,
        origHeight: Int,
        thresh: Float = DEFAULT_THRESH,
        boxThresh: Float = DEFAULT_BOX_THRESH,
        unclipRatio: Float = DEFAULT_UNCLIP_RATIO,
        useDilation: Boolean = true,
        maxCandidates: Int = DEFAULT_MAX_CANDIDATES,
    ): List<DetectedQuad> {
        require(mapWidth > 0 && mapHeight > 0) { "map dimensions must be positive" }
        require(origWidth > 0 && origHeight > 0) { "original dimensions must be positive" }
        require(probMap.size >= mapWidth * mapHeight) {
            "probMap length (${probMap.size}) < mapWidth * mapHeight (${mapWidth * mapHeight})"
        }

        val pixelCount = mapWidth * mapHeight
        val binary = ByteArray(pixelCount)
        for (i in 0 until pixelCount) {
            if (probMap[i] > thresh) {
                binary[i] = 1
            }
        }

        val mask = if (useDilation) dilate2x2(binary, mapWidth, mapHeight) else binary
        val visited = ByteArray(pixelCount)
        val queue = IntArray(pixelCount)
        val results = ArrayList<DetectedQuad>(64)

        val scaleX = origWidth.toFloat() / mapWidth.toFloat()
        val scaleY = origHeight.toFloat() / mapHeight.toFloat()

        var candidatesSeen = 0
        for (startY in 0 until mapHeight) {
            val rowOffset = startY * mapWidth
            for (startX in 0 until mapWidth) {
                val startIdx = rowOffset + startX
                if (mask[startIdx].toInt() == 0 || visited[startIdx].toInt() != 0) continue

                if (candidatesSeen >= maxCandidates) break
                candidatesSeen++

                var qHead = 0
                var qTail = 0
                queue[qTail++] = startIdx
                visited[startIdx] = 1

                var minX = startX
                var maxX = startX
                var minY = startY
                var maxY = startY
                var compSize = 0
                val boundaryPoints = ArrayList<OcrPoint>(32)

                while (qHead < qTail) {
                    val idx = queue[qHead++]
                    val cx = idx % mapWidth
                    val cy = idx / mapWidth
                    compSize++

                    if (cx < minX) minX = cx
                    if (cx > maxX) maxX = cx
                    if (cy < minY) minY = cy
                    if (cy > maxY) maxY = cy

                    var isBoundary = cx == 0 || cx == mapWidth - 1 || cy == 0 || cy == mapHeight - 1
                    for (dir in 0 until 8) {
                        val nx = cx + NEIGHBOR_DX[dir]
                        val ny = cy + NEIGHBOR_DY[dir]
                        if (nx !in 0 until mapWidth || ny !in 0 until mapHeight) continue
                        val nIdx = ny * mapWidth + nx
                        if (mask[nIdx].toInt() == 0) {
                            isBoundary = true
                        } else if (visited[nIdx].toInt() == 0) {
                            visited[nIdx] = 1
                            queue[qTail++] = nIdx
                        }
                    }

                    if (isBoundary) {
                        boundaryPoints.add(OcrPoint(cx.toFloat(), cy.toFloat()))
                    }
                }

                if (compSize < 6 || boundaryPoints.size < 3) continue
                val roughW = (maxX - minX + 1).toFloat()
                val roughH = (maxY - minY + 1).toFloat()
                if (min(roughW, roughH) < MIN_COMPONENT_SIDE) continue

                val hull = convexHull(boundaryPoints)
                if (hull.size < 3) continue

                val minRect = minimumAreaBoundingRect(hull) ?: continue
                if (min(minRect.width, minRect.height) < MIN_COMPONENT_SIDE) continue

                val score = computeBoxMeanScore(probMap, mapWidth, mapHeight, minRect.corners)
                if (score < boxThresh) continue

                val expanded = unclipOrientedRect(minRect, unclipRatio)
                val ordered = orderPointsClockwise(expanded)

                val mapped = OcrQuad(
                    topLeft = clampPoint(
                        ordered.topLeft.x * scaleX,
                        ordered.topLeft.y * scaleY,
                        origWidth,
                        origHeight,
                    ),
                    topRight = clampPoint(
                        ordered.topRight.x * scaleX,
                        ordered.topRight.y * scaleY,
                        origWidth,
                        origHeight,
                    ),
                    bottomRight = clampPoint(
                        ordered.bottomRight.x * scaleX,
                        ordered.bottomRight.y * scaleY,
                        origWidth,
                        origHeight,
                    ),
                    bottomLeft = clampPoint(
                        ordered.bottomLeft.x * scaleX,
                        ordered.bottomLeft.y * scaleY,
                        origWidth,
                        origHeight,
                    ),
                )

                if (mapped.width <= MIN_OUTPUT_SIDE || mapped.height <= MIN_OUTPUT_SIDE) continue
                results.add(DetectedQuad(quad = mapped, score = score))
            }
            if (candidatesSeen >= maxCandidates) break
        }

        return sortReadingOrder(results)
    }

    internal fun dilate2x2(binary: ByteArray, width: Int, height: Int): ByteArray {
        val out = ByteArray(binary.size)
        for (y in 0 until height) {
            val row = y * width
            val nextRow = if (y + 1 < height) (y + 1) * width else row
            for (x in 0 until width) {
                val nx = if (x + 1 < width) x + 1 else x
                if (binary[row + x].toInt() != 0 ||
                    binary[row + nx].toInt() != 0 ||
                    binary[nextRow + x].toInt() != 0 ||
                    binary[nextRow + nx].toInt() != 0
                ) {
                    out[row + x] = 1
                }
            }
        }
        return out
    }

    internal data class OrientedRect(
        val centerX: Float,
        val centerY: Float,
        val ux: Float,
        val uy: Float,
        val vx: Float,
        val vy: Float,
        val width: Float,
        val height: Float,
        val corners: List<OcrPoint>,
    )

    internal fun convexHull(points: List<OcrPoint>): List<OcrPoint> {
        if (points.size <= 3) return points
        val sorted = points.sortedWith(compareBy<OcrPoint> { it.x }.thenBy { it.y })
        val lower = ArrayList<OcrPoint>(sorted.size)
        for (p in sorted) {
            while (lower.size >= 2 && cross(lower[lower.size - 2], lower[lower.size - 1], p) <= 0f) {
                lower.removeAt(lower.size - 1)
            }
            lower.add(p)
        }
        val upper = ArrayList<OcrPoint>(sorted.size)
        for (i in sorted.indices.reversed()) {
            val p = sorted[i]
            while (upper.size >= 2 && cross(upper[upper.size - 2], upper[upper.size - 1], p) <= 0f) {
                upper.removeAt(upper.size - 1)
            }
            upper.add(p)
        }
        lower.removeAt(lower.size - 1)
        upper.removeAt(upper.size - 1)
        lower.addAll(upper)
        return lower
    }

    private fun cross(o: OcrPoint, a: OcrPoint, b: OcrPoint): Float =
        (a.x - o.x) * (b.y - o.y) - (a.y - o.y) * (b.x - o.x)

    internal fun minimumAreaBoundingRect(hull: List<OcrPoint>): OrientedRect? {
        if (hull.size < 3) return null
        var bestArea = Float.POSITIVE_INFINITY
        var bestRect: OrientedRect? = null

        val n = hull.size
        for (i in 0 until n) {
            val p1 = hull[i]
            val p2 = hull[(i + 1) % n]
            val dx = p2.x - p1.x
            val dy = p2.y - p1.y
            val len = hypot(dx.toDouble(), dy.toDouble()).toFloat()
            if (len < 1e-5f) continue

            val ux = dx / len
            val uy = dy / len
            val vx = -uy
            val vy = ux

            var minU = Float.POSITIVE_INFINITY
            var maxU = Float.NEGATIVE_INFINITY
            var minV = Float.POSITIVE_INFINITY
            var maxV = Float.NEGATIVE_INFINITY

            for (p in hull) {
                val u = p.x * ux + p.y * uy
                val v = p.x * vx + p.y * vy
                if (u < minU) minU = u
                if (u > maxU) maxU = u
                if (v < minV) minV = v
                if (v > maxV) maxV = v
            }

            val w = maxU - minU
            val h = maxV - minV
            val area = w * h
            if (area < bestArea) {
                bestArea = area
                val cu = (minU + maxU) * 0.5f
                val cv = (minV + maxV) * 0.5f
                val cx = cu * ux + cv * vx
                val cy = cu * uy + cv * vy
                val c0 = OcrPoint(minU * ux + minV * vx, minU * uy + minV * vy)
                val c1 = OcrPoint(maxU * ux + minV * vx, maxU * uy + minV * vy)
                val c2 = OcrPoint(maxU * ux + maxV * vx, maxU * uy + maxV * vy)
                val c3 = OcrPoint(minU * ux + maxV * vx, minU * uy + maxV * vy)
                bestRect = OrientedRect(
                    centerX = cx,
                    centerY = cy,
                    ux = ux,
                    uy = uy,
                    vx = vx,
                    vy = vy,
                    width = w,
                    height = h,
                    corners = listOf(c0, c1, c2, c3),
                )
            }
        }
        return bestRect
    }

    internal fun unclipOrientedRect(rect: OrientedRect, unclipRatio: Float): List<OcrPoint> {
        val perimeter = 2f * (rect.width + rect.height)
        val distance = if (perimeter > 1e-4f) {
            (rect.width * rect.height * unclipRatio) / perimeter
        } else {
            0f
        }
        val halfW = rect.width * 0.5f + distance
        val halfH = rect.height * 0.5f + distance

        fun corner(su: Float, sv: Float): OcrPoint = OcrPoint(
            x = rect.centerX + su * rect.ux + sv * rect.vx,
            y = rect.centerY + su * rect.uy + sv * rect.vy,
        )

        return listOf(
            corner(-halfW, -halfH),
            corner(halfW, -halfH),
            corner(halfW, halfH),
            corner(-halfW, halfH),
        )
    }

    internal fun orderPointsClockwise(pts: List<OcrPoint>): OcrQuad {
        require(pts.size == 4) { "Expected 4 corners, got ${pts.size}" }
        val xSorted = pts.sortedWith(compareBy<OcrPoint> { it.x }.thenBy { it.y })
        val leftMost = xSorted.subList(0, 2).sortedBy { it.y }
        val rightMost = xSorted.subList(2, 4).sortedBy { it.y }
        val tl = leftMost[0]
        val bl = leftMost[1]
        val tr = rightMost[0]
        val br = rightMost[1]
        return OcrQuad(topLeft = tl, topRight = tr, bottomRight = br, bottomLeft = bl)
    }

    private fun computeBoxMeanScore(
        probMap: FloatArray,
        mapWidth: Int,
        mapHeight: Int,
        corners: List<OcrPoint>,
    ): Float {
        var minXf = Float.POSITIVE_INFINITY
        var maxXf = Float.NEGATIVE_INFINITY
        var minYf = Float.POSITIVE_INFINITY
        var maxYf = Float.NEGATIVE_INFINITY
        for (p in corners) {
            if (p.x < minXf) minXf = p.x
            if (p.x > maxXf) maxXf = p.x
            if (p.y < minYf) minYf = p.y
            if (p.y > maxYf) maxYf = p.y
        }
        val xMin = floor(minXf.toDouble()).toInt().coerceIn(0, mapWidth - 1)
        val xMax = ceil(maxXf.toDouble()).toInt().coerceIn(0, mapWidth - 1)
        val yMin = floor(minYf.toDouble()).toInt().coerceIn(0, mapHeight - 1)
        val yMax = ceil(maxYf.toDouble()).toInt().coerceIn(0, mapHeight - 1)

        var sum = 0.0
        var count = 0
        for (y in yMin..yMax) {
            val rowOffset = y * mapWidth
            val py = y.toFloat()
            for (x in xMin..xMax) {
                if (pointInConvexQuad(x.toFloat(), py, corners)) {
                    sum += probMap[rowOffset + x].toDouble()
                    count++
                }
            }
        }
        if (count == 0) {
            // Fallback to AABB center sample for degenerate ultra-thin polygons
            val cx = ((xMin + xMax) / 2).coerceIn(0, mapWidth - 1)
            val cy = ((yMin + yMax) / 2).coerceIn(0, mapHeight - 1)
            return probMap[cy * mapWidth + cx]
        }
        return (sum / count.toDouble()).toFloat()
    }

    private fun pointInConvexQuad(px: Float, py: Float, quad: List<OcrPoint>): Boolean {
        var sign = 0
        val n = quad.size
        for (i in 0 until n) {
            val a = quad[i]
            val b = quad[(i + 1) % n]
            val c = (b.x - a.x) * (py - a.y) - (b.y - a.y) * (px - a.x)
            if (abs(c) < 1e-4f) continue
            val currentSign = if (c > 0f) 1 else -1
            if (sign == 0) {
                sign = currentSign
            } else if (sign != currentSign) {
                return false
            }
        }
        return true
    }

    private fun clampPoint(x: Float, y: Float, origWidth: Int, origHeight: Int): OcrPoint =
        OcrPoint(
            x = x.coerceIn(0f, (origWidth - 1).toFloat()),
            y = y.coerceIn(0f, (origHeight - 1).toFloat()),
        )

    private fun sortReadingOrder(boxes: List<DetectedQuad>): List<DetectedQuad> {
        if (boxes.size <= 1) return boxes
        val sorted = boxes.sortedWith(
            compareBy<DetectedQuad> { it.quad.topLeft.y }.thenBy { it.quad.topLeft.x },
        ).toMutableList()

        for (i in 0 until sorted.size - 1) {
            for (j in i downTo 0) {
                val curr = sorted[j + 1]
                val prev = sorted[j]
                if (abs(curr.quad.topLeft.y - prev.quad.topLeft.y) < 10f &&
                    curr.quad.topLeft.x < prev.quad.topLeft.x
                ) {
                    sorted[j + 1] = prev
                    sorted[j] = curr
                } else {
                    break
                }
            }
        }
        return sorted
    }
}
