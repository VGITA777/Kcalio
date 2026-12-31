package com.kcalio.app.data.ocr

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OcrSpatialLayoutReconstructorTest {

    @Test
    fun reconstruct_deskewsTiltedTwoPanelLabelAndExcludesRightIngredientsColumn() {
        val angleDeg = -14f
        val cx = 500f
        val cy = 500f

        fun tiltedBox(
            text: String,
            x: Float,
            y: Float,
            w: Float,
            h: Float,
            conf: Float = 0.95f,
        ): OcrTextBox {
            val rad = angleDeg.toDouble() * PI / 180.0
            val cosA = cos(rad).toFloat()
            val sinA = sin(rad).toFloat()
            fun rot(px: Float, py: Float): OcrPoint {
                val dx = px - cx
                val dy = py - cy
                return OcrPoint(cx + dx * cosA - dy * sinA, cy + dx * sinA + dy * cosA)
            }
            val quad = OcrQuad(
                topLeft = rot(x, y),
                topRight = rot(x + w, y),
                bottomRight = rot(x + w, y + h),
                bottomLeft = rot(x, y + h),
            )
            return OcrTextBox(text = text, confidence = conf, quad = quad)
        }

        val boxes = listOf(
            // Left panel: Canadian bilingual Nutrition Facts
            tiltedBox("Nutrition Facts", 50f, 100f, 220f, 32f),
            tiltedBox("Per 1/6 can (55 g)", 50f, 150f, 210f, 24f),
            tiltedBox("Calories 180", 50f, 200f, 160f, 26f),
            tiltedBox("% Daily Value*", 280f, 200f, 120f, 22f),
            tiltedBox("Fat / Lipides 16 g", 50f, 245f, 190f, 24f),
            tiltedBox("21 %", 340f, 245f, 55f, 24f),
            tiltedBox("Carbohydrate / Glucides 1 g", 50f, 290f, 240f, 24f),
            tiltedBox("0 %", 350f, 290f, 45f, 24f),
            tiltedBox("Protein / Protéines 7 g", 50f, 335f, 210f, 24f),
            // Right panel: Ingredients & trademark (must be isolated out!)
            tiltedBox("Ingredients: Pork,", 520f, 100f, 200f, 26f),
            tiltedBox("Water, Salt, Modified", 520f, 140f, 220f, 24f),
            tiltedBox("potato starch, Sugar,", 520f, 180f, 210f, 24f),
            tiltedBox("Sodium nitrite.", 520f, 220f, 170f, 24f),
            tiltedBox("SPAM IS A REGISTERED", 520f, 280f, 230f, 22f),
            tiltedBox("TRADEMARK OF HORMEL", 520f, 315f, 230f, 22f),
        )

        val table = OcrSpatialLayoutReconstructor.reconstruct(boxes)

        assertEquals(-14f, table.skewAngleDeg, 2.5f)
        assertFalse(table.renderedTranscript.contains("Ingredients", ignoreCase = true))
        assertFalse(table.renderedTranscript.contains("HORMEL", ignoreCase = true))
        assertTrue(table.renderedTranscript.contains("Calories 180"))
        assertTrue(table.renderedTranscript.contains("Fat / Lipides 16 g"))
        assertTrue(table.renderedTranscript.contains("Protein / Protéines 7 g"))
        assertNotNull(table.percentColumnMinX)
    }

    @Test
    fun reconstruct_clustersCurvedRowCellsAndFlagsPercentColumn() {
        fun box(text: String, x: Float, y: Float, w: Float, h: Float = 24f): OcrTextBox =
            OcrTextBox(
                text = text,
                confidence = 0.94f,
                quad = OcrQuad.fromAxisAligned(x, y, x + w, y + h),
            )

        // Simulate gently curved Philippine pouch where right side dips by ~10px
        val boxes = listOf(
            box("Nutrition Facts", 40f, 40f, 240f, 34f),
            box("Serving Size", 40f, 90f, 140f),
            box("75g", 320f, 95f, 50f),
            box("Calories (kcal)", 40f, 150f, 160f),
            box("305", 290f, 154f, 55f),
            box("Calories from Fat 77", 410f, 158f, 190f),
            box("13%", 650f, 162f, 45f),
            box("Total Fat (g)", 40f, 195f, 140f),
            box("9", 310f, 199f, 24f),
            box("Total Carbohydrate (g)", 40f, 240f, 220f),
            box("49", 300f, 244f, 36f),
            box("Protein (g)", 40f, 285f, 120f),
            box("8", 310f, 289f, 24f),
            box("11%", 650f, 294f, 45f),
        )

        val table = OcrSpatialLayoutReconstructor.reconstruct(boxes)

        val carbRow = table.rows.firstOrNull { it.text(true).contains("Total Carbohydrate") }
        assertNotNull(carbRow)
        assertTrue(carbRow!!.text(true).contains("49"))

        val proteinRow = table.rows.firstOrNull { it.text(false).contains("Protein") }
        assertNotNull(proteinRow)
        assertTrue(proteinRow!!.cells.any { it.text == "11%" && it.isPercentColumn })
        assertFalse(proteinRow.text(excludePercentColumn = true).contains("11%"))
    }

    @Test
    fun reconstruct_detectsDualColumnCentersForPer100gAndPerServing() {
        fun box(text: String, x: Float, y: Float, w: Float, h: Float = 22f): OcrTextBox =
            OcrTextBox(
                text = text,
                confidence = 0.93f,
                quad = OcrQuad.fromAxisAligned(x, y, x + w, y + h),
            )

        val boxes = listOf(
            box("Nutrition Information", 20f, 20f, 240f),
            box("Per serving (30g)", 280f, 60f, 140f),
            box("Per 100g", 480f, 60f, 100f),
            box("Energy", 20f, 100f, 90f),
            box("133 kcal", 290f, 100f, 90f),
            box("442 kcal", 480f, 100f, 90f),
            box("Fat", 20f, 140f, 50f),
            box("4.3g", 300f, 140f, 60f),
            box("14.2g", 485f, 140f, 70f),
        )

        val table = OcrSpatialLayoutReconstructor.reconstruct(boxes)

        assertTrue(table.isDualColumn)
        assertNotNull(table.per100gColumnCenterX)
        assertNotNull(table.perServingColumnCenterX)
        assertTrue(table.per100gColumnCenterX!! > table.perServingColumnCenterX!!)
    }
}
