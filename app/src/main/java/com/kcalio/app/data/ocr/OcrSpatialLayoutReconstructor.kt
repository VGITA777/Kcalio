package com.kcalio.app.data.ocr

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

data class SpatialCell(
    val text: String,
    val confidence: Float,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val isPercentColumn: Boolean = false,
) {
    val centerX: Float get() = (left + right) * 0.5f
    val centerY: Float get() = (top + bottom) * 0.5f
    val width: Float get() = max(0f, right - left)
    val height: Float get() = max(0f, bottom - top)
}

data class SpatialRow(
    val cells: List<SpatialCell>,
    val centerY: Float,
) {
    fun text(excludePercentColumn: Boolean = false): String {
        val active = if (excludePercentColumn) cells.filterNot { it.isPercentColumn } else cells
        if (active.isEmpty()) return ""
        return buildRowString(active)
    }

    companion object {
        internal fun buildRowString(cells: List<SpatialCell>): String {
            if (cells.isEmpty()) return ""
            val medH = cells.map { it.height }.sorted()[cells.size / 2].coerceAtLeast(8f)
            val sb = StringBuilder()
            for (i in cells.indices) {
                val cell = cells[i]
                if (i > 0) {
                    val gap = cell.left - cells[i - 1].right
                    sb.append(if (gap > medH * 1.4f) "   " else " ")
                }
                sb.append(cell.text)
            }
            return sb.toString().trim()
        }
    }
}

data class SpatialNutritionTable(
    val rows: List<SpatialRow>,
    val skewAngleDeg: Float,
    val isDualColumn: Boolean,
    val per100gColumnCenterX: Float?,
    val perServingColumnCenterX: Float?,
    val percentColumnMinX: Float?,
    val renderedTranscript: String,
)

/**
 * Pure-Kotlin 2D spatial layout reconstructor for nutrition facts labels:
 * 1. Estimates dominant skew angle and deskews box coordinates.
 * 2. Isolates the Nutrition Facts panel from adjacent Ingredients / trademark columns.
 * 3. Clusters text boxes into slope-aware rows (supporting mildly curved packaging).
 * 4. Detects `% Daily Value` / `% REI/RNI` columns and dual-column X-centers (`Per 100g` vs `Per serving`).
 */
object OcrSpatialLayoutReconstructor {

    private val nutritionAnchorRegex = Regex(
        "(?:nutrition\\s*facts|valeur\\s*nutritive|nutrition\\s*information|valeurs?\\s*nutritionnelles?|n[äa]hrwerte|\\bcalories\\b|\\benergy\\b|\\btotal\\s+fat\\b|\\bfat\\s*/\\s*lipides\\b|\\btotal\\s+carb(?:ohydrate)?s?|\\bcarbohydrate\\b|\\bglucides\\b|\\bprotein\\b|\\bprot[eé]ines?\\b|\\bsodium\\b|\\bcholesterol\\b|\\bserving\\s*size\\b|\\bamount\\s+per\\s+serving\\b)",
        RegexOption.IGNORE_CASE,
    )

    private val sidePanelNoiseRegex = Regex(
        "(?:^ingredients?\\b|^ingr[eé]dients?\\b|\\ballergens?\\b|\\bmanufactured\\s+by\\b|\\bdistributed\\s+by\\b|\\bregistered\\s+trademark\\b|\\bmarque\\s+d[eé]pos[eé]e\\b|\\bcorporation\\b|\\bbest\\s+before\\b|\\bcooking\\s+instructions?\\b|\\bdirections?\\s*:)",
        RegexOption.IGNORE_CASE,
    )

    private val percentHeaderRegex = Regex(
        "(?:%\\s*(?:daily\\s*value|dv|valeur\\s*quotidienne|rei\\s*/\\s*rni|rni|reni|ri)\\b|^%$)",
        RegexOption.IGNORE_CASE,
    )

    private val percentTokenRegex = Regex("^\\d+(?:[.,]\\d+)?\\s*%$")
    private val per100HeaderRegex = Regex("(?:per\\s*100\\s*(?:g|ml)|/\\s*100\\s*(?:g|ml)|^100\\s*(?:g|ml)$)", RegexOption.IGNORE_CASE)
    private val perServingHeaderRegex = Regex("(?:per\\s*(?:serving|portion)|/\\s*(?:serving|portion)|^serving$|^portion$)", RegexOption.IGNORE_CASE)
    private val unitBearingValueRegex = Regex("\\b(?:kcal|kj|mg|g|ml|oz)\\b", RegexOption.IGNORE_CASE)

    private data class DeskewedBox(
        val text: String,
        val confidence: Float,
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float,
    ) {
        val centerX: Float get() = (left + right) * 0.5f
        val centerY: Float get() = (top + bottom) * 0.5f
        val width: Float get() = max(1f, right - left)
        val height: Float get() = max(1f, bottom - top)
    }

    fun reconstruct(rawBoxes: List<OcrTextBox>): SpatialNutritionTable {
        val boxes = rawBoxes.filter { it.text.isNotBlank() }
        if (boxes.isEmpty()) {
            return SpatialNutritionTable(
                rows = emptyList(),
                skewAngleDeg = 0f,
                isDualColumn = false,
                per100gColumnCenterX = null,
                perServingColumnCenterX = null,
                percentColumnMinX = null,
                renderedTranscript = "",
            )
        }

        val skewAngleDeg = estimateDominantSkewDeg(boxes)
        val deskewed = deskewBoxes(boxes, skewAngleDeg)
        val medianHeight = computeMedianHeight(deskewed)
        val isolated = isolateNutritionPanel(deskewed, medianHeight)
        val clusteredRows = clusterIntoRows(isolated, medianHeight)
        val percentColumnMinX = detectPercentColumnMinX(clusteredRows, medianHeight)

        val taggedRows = clusteredRows.map { row ->
            val taggedCells = row.cells.map { cell ->
                val isPct = percentColumnMinX != null &&
                    cell.centerX >= percentColumnMinX &&
                    !unitBearingValueRegex.containsMatchIn(cell.text) &&
                    (percentTokenRegex.matches(cell.text.trim()) ||
                        percentHeaderRegex.containsMatchIn(cell.text) ||
                        cell.text.trim().matches(Regex("^\\d+(?:[.,]\\d+)?\\s*%?$")))
                cell.copy(isPercentColumn = isPct)
            }
            row.copy(cells = taggedCells)
        }

        val (per100X, perServingX) = detectDualColumnCenters(taggedRows, medianHeight)
        val isDualColumn = per100X != null && perServingX != null

        val transcript = taggedRows
            .map { it.text(excludePercentColumn = false) }
            .filter { it.isNotBlank() }
            .joinToString("\n")

        return SpatialNutritionTable(
            rows = taggedRows,
            skewAngleDeg = skewAngleDeg,
            isDualColumn = isDualColumn,
            per100gColumnCenterX = per100X,
            perServingColumnCenterX = perServingX,
            percentColumnMinX = percentColumnMinX,
            renderedTranscript = transcript,
        )
    }

    internal fun estimateDominantSkewDeg(boxes: List<OcrTextBox>): Float {
        val weightedAngles = ArrayList<Pair<Float, Float>>(boxes.size)
        for (box in boxes) {
            val w = box.quad.width
            val h = box.quad.height
            if (w < h * 1.4f || w < 12f) continue
            val angle = box.angleDeg
            if (abs(angle) <= 35f) {
                weightedAngles.add(angle to w)
            }
        }
        if (weightedAngles.isEmpty()) return 0f

        weightedAngles.sortBy { it.first }
        val totalWeight = weightedAngles.sumOf { it.second.toDouble() }
        var cumulative = 0.0
        for ((angle, weight) in weightedAngles) {
            cumulative += weight.toDouble()
            if (cumulative >= totalWeight * 0.5) {
                return if (abs(angle) < 1.0f) 0f else angle
            }
        }
        return weightedAngles.last().first
    }

    private fun deskewBoxes(boxes: List<OcrTextBox>, skewDeg: Float): List<DeskewedBox> {
        if (abs(skewDeg) < 0.5f) {
            return boxes.map { box ->
                DeskewedBox(
                    text = box.text.trim(),
                    confidence = box.confidence,
                    left = box.left,
                    top = box.top,
                    right = box.right,
                    bottom = box.bottom,
                )
            }
        }

        val cx = boxes.map { it.centerX }.sorted()[boxes.size / 2]
        val cy = boxes.map { it.centerY }.sorted()[boxes.size / 2]
        val rad = -skewDeg.toDouble() * PI / 180.0
        val cosA = cos(rad).toFloat()
        val sinA = sin(rad).toFloat()

        fun rotatePoint(p: OcrPoint): OcrPoint {
            val dx = p.x - cx
            val dy = p.y - cy
            return OcrPoint(
                x = cx + dx * cosA - dy * sinA,
                y = cy + dx * sinA + dy * cosA,
            )
        }

        return boxes.map { box ->
            val p0 = rotatePoint(box.quad.topLeft)
            val p1 = rotatePoint(box.quad.topRight)
            val p2 = rotatePoint(box.quad.bottomRight)
            val p3 = rotatePoint(box.quad.bottomLeft)
            val minX = min(min(p0.x, p1.x), min(p2.x, p3.x))
            val maxX = max(max(p0.x, p1.x), max(p2.x, p3.x))
            val minY = min(min(p0.y, p1.y), min(p2.y, p3.y))
            val maxY = max(max(p0.y, p1.y), max(p2.y, p3.y))
            DeskewedBox(
                text = box.text.trim(),
                confidence = box.confidence,
                left = minX,
                top = minY,
                right = maxX,
                bottom = maxY,
            )
        }
    }

    private fun computeMedianHeight(boxes: List<DeskewedBox>): Float {
        if (boxes.isEmpty()) return 16f
        val heights = boxes.map { it.height }.sorted()
        return heights[heights.size / 2].coerceAtLeast(8f)
    }

    private fun isolateNutritionPanel(
        boxes: List<DeskewedBox>,
        medianHeight: Float,
    ): List<DeskewedBox> {
        val anchorBoxes = boxes.filter { nutritionAnchorRegex.containsMatchIn(it.text) }
        val noiseBoxes = boxes.filter { sidePanelNoiseRegex.containsMatchIn(it.text) }

        if (anchorBoxes.size < 2 || noiseBoxes.isEmpty()) {
            return boxes
        }

        val anchorMedianLeft = anchorBoxes.map { it.left }.sorted()[anchorBoxes.size / 2]
        val anchorMaxRight = anchorBoxes.maxOf { it.right }

        // Right-hand side panel (e.g., Ingredients column next to Nutrition Facts)
        val rightNoise = noiseBoxes.filter { it.left > anchorMedianLeft + medianHeight * 4f }
        if (rightNoise.isNotEmpty()) {
            val rightPanelMinX = rightNoise.minOf { it.left }
            // Verify anchors sit genuinely to the left of the right-hand panel
            if (rightPanelMinX > anchorMedianLeft + medianHeight * 3f &&
                anchorBoxes.count { it.centerX < rightPanelMinX } >= 2
            ) {
                val cutoffX = rightPanelMinX - medianHeight * 0.35f
                val kept = boxes.filter { it.centerX < cutoffX }
                if (kept.size >= anchorBoxes.size) {
                    return kept
                }
            }
        }

        // Left-hand side panel (e.g., Ingredients to the left of Nutrition Facts)
        val leftNoise = noiseBoxes.filter { it.right < anchorMedianLeft - medianHeight * 1.5f }
        if (leftNoise.isNotEmpty() && anchorMaxRight > leftNoise.maxOf { it.right }) {
            val leftPanelMaxX = leftNoise.maxOf { it.right }
            val cutoffX = leftPanelMaxX + medianHeight * 0.35f
            val kept = boxes.filter { it.centerX > cutoffX }
            if (kept.size >= anchorBoxes.size) {
                return kept
            }
        }

        return boxes
    }

    private fun clusterIntoRows(
        boxes: List<DeskewedBox>,
        medianHeight: Float,
    ): List<SpatialRow> {
        val sortedByY = boxes.sortedWith(compareBy<DeskewedBox> { it.centerY }.thenBy { it.left })
        val rowBuckets = ArrayList<MutableList<DeskewedBox>>()

        for (box in sortedByY) {
            var bestRowIndex = -1
            var bestScore = Float.POSITIVE_INFINITY

            for (rowIdx in rowBuckets.indices) {
                val row = rowBuckets[rowIdx]
                val anchorY = row.first().centerY
                // Prevent runaway drift across multiple rows while allowing gentle curve tracking
                if (abs(box.centerY - anchorY) > medianHeight * 1.05f) continue

                val nearest = row.minByOrNull { abs(it.centerX - box.centerX) } ?: continue
                val overlapTop = max(box.top, nearest.top)
                val overlapBottom = min(box.bottom, nearest.bottom)
                val overlapY = max(0f, overlapBottom - overlapTop)
                val minH = min(box.height, nearest.height).coerceAtLeast(1f)
                val overlapRatio = overlapY / minH
                val dy = abs(box.centerY - nearest.centerY)
                val yTolerance = max(medianHeight, minH) * 0.55f

                if (overlapRatio >= 0.35f || dy <= yTolerance) {
                    if (dy < bestScore) {
                        bestScore = dy
                        bestRowIndex = rowIdx
                    }
                }
            }

            if (bestRowIndex >= 0) {
                rowBuckets[bestRowIndex].add(box)
            } else {
                rowBuckets.add(mutableListOf(box))
            }
        }

        return rowBuckets
            .map { bucket ->
                val sortedCells = bucket
                    .sortedBy { it.left }
                    .map { b ->
                        SpatialCell(
                            text = b.text,
                            confidence = b.confidence,
                            left = b.left,
                            top = b.top,
                            right = b.right,
                            bottom = b.bottom,
                        )
                    }
                SpatialRow(
                    cells = sortedCells,
                    centerY = sortedCells.first().centerY,
                )
            }
            .sortedBy { it.centerY }
    }

    private fun detectPercentColumnMinX(
        rows: List<SpatialRow>,
        medianHeight: Float,
    ): Float? {
        val percentCells = ArrayList<SpatialCell>()
        var headerMinX: Float? = null

        for (row in rows) {
            for (cell in row.cells) {
                val trimmed = cell.text.trim()
                if (percentHeaderRegex.containsMatchIn(trimmed)) {
                    val candidate = cell.left - medianHeight * 0.4f
                    headerMinX = if (headerMinX == null) candidate else min(headerMinX, candidate)
                }
                if (percentTokenRegex.matches(trimmed)) {
                    percentCells.add(cell)
                }
            }
        }

        if (percentCells.size >= 2) {
            // Take the right-most aligned cluster of % tokens
            val maxRight = percentCells.maxOf { it.right }
            val rightCluster = percentCells.filter { (maxRight - it.right) <= medianHeight * 3.5f }
            if (rightCluster.size >= 2) {
                val clusterMinLeft = rightCluster.minOf { it.left } - medianHeight * 0.5f
                return if (headerMinX != null && headerMinX > clusterMinLeft - medianHeight * 4f) {
                    min(clusterMinLeft, headerMinX)
                } else {
                    clusterMinLeft
                }
            }
        }

        return headerMinX
    }

    private fun detectDualColumnCenters(
        rows: List<SpatialRow>,
        medianHeight: Float,
    ): Pair<Float?, Float?> {
        val headerRows = rows.take(10)
        var per100X: Float? = null
        var perServingX: Float? = null

        for (row in headerRows) {
            var row100X: Float? = null
            var rowServX: Float? = null
            for (cell in row.cells) {
                if (per100HeaderRegex.containsMatchIn(cell.text)) {
                    row100X = cell.centerX
                } else if (perServingHeaderRegex.containsMatchIn(cell.text)) {
                    rowServX = cell.centerX
                }
            }
            if (row100X != null && rowServX != null && abs(row100X - rowServX) >= medianHeight * 2f) {
                return row100X to rowServX
            }
            if (row100X != null && per100X == null) per100X = row100X
            if (rowServX != null && perServingX == null) perServingX = rowServX
        }

        return if (per100X != null && perServingX != null && abs(per100X - perServingX) >= medianHeight * 2f) {
            per100X to perServingX
        } else {
            null to null
        }
    }
}
