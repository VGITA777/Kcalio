package com.kcalio.app.data.ai

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import android.util.Base64
import androidx.exifinterface.media.ExifInterface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs

@RunWith(AndroidJUnit4::class)
class ImagePreprocessorInstrumentedTest {

    private data class OrientationCase(
        val exifOrientation: Int,
        val label: String,
        val expectedWidth: Int,
        val expectedHeight: Int,
        val expectedTopLeft: Int,
        val expectedTopRight: Int,
        val expectedBottomLeft: Int,
        val expectedBottomRight: Int,
    )

    @Test
    fun cloudAndNanoPreprocessorsApplyAllSevenNonNormalExifOrientationsToQuadrantMarker() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val cloudPreprocessor = AndroidImagePreprocessor(context)
        val nanoPreprocessor = AndroidNanoImagePreprocessor(context)

        // Source bitmap is 400x200 landscape:
        // TL = RED, TR = GREEN, BL = BLUE, BR = YELLOW
        val cases = listOf(
            OrientationCase(
                exifOrientation = ExifInterface.ORIENTATION_ROTATE_90,
                label = "ROTATE_90",
                expectedWidth = 200,
                expectedHeight = 400,
                expectedTopLeft = Color.BLUE,
                expectedTopRight = Color.RED,
                expectedBottomLeft = Color.YELLOW,
                expectedBottomRight = Color.GREEN,
            ),
            OrientationCase(
                exifOrientation = ExifInterface.ORIENTATION_ROTATE_180,
                label = "ROTATE_180",
                expectedWidth = 400,
                expectedHeight = 200,
                expectedTopLeft = Color.YELLOW,
                expectedTopRight = Color.BLUE,
                expectedBottomLeft = Color.GREEN,
                expectedBottomRight = Color.RED,
            ),
            OrientationCase(
                exifOrientation = ExifInterface.ORIENTATION_ROTATE_270,
                label = "ROTATE_270",
                expectedWidth = 200,
                expectedHeight = 400,
                expectedTopLeft = Color.GREEN,
                expectedTopRight = Color.YELLOW,
                expectedBottomLeft = Color.RED,
                expectedBottomRight = Color.BLUE,
            ),
            OrientationCase(
                exifOrientation = ExifInterface.ORIENTATION_FLIP_HORIZONTAL,
                label = "FLIP_HORIZONTAL",
                expectedWidth = 400,
                expectedHeight = 200,
                expectedTopLeft = Color.GREEN,
                expectedTopRight = Color.RED,
                expectedBottomLeft = Color.YELLOW,
                expectedBottomRight = Color.BLUE,
            ),
            OrientationCase(
                exifOrientation = ExifInterface.ORIENTATION_FLIP_VERTICAL,
                label = "FLIP_VERTICAL",
                expectedWidth = 400,
                expectedHeight = 200,
                expectedTopLeft = Color.BLUE,
                expectedTopRight = Color.YELLOW,
                expectedBottomLeft = Color.RED,
                expectedBottomRight = Color.GREEN,
            ),
            OrientationCase(
                exifOrientation = ExifInterface.ORIENTATION_TRANSPOSE,
                label = "TRANSPOSE",
                expectedWidth = 200,
                expectedHeight = 400,
                expectedTopLeft = Color.RED,
                expectedTopRight = Color.BLUE,
                expectedBottomLeft = Color.GREEN,
                expectedBottomRight = Color.YELLOW,
            ),
            OrientationCase(
                exifOrientation = ExifInterface.ORIENTATION_TRANSVERSE,
                label = "TRANSVERSE",
                expectedWidth = 200,
                expectedHeight = 400,
                expectedTopLeft = Color.YELLOW,
                expectedTopRight = Color.GREEN,
                expectedBottomLeft = Color.BLUE,
                expectedBottomRight = Color.RED,
            ),
        )

        for (case in cases) {
            val jpegFile = File(context.cacheDir, "verify_exif_${case.label}.jpg")
            try {
                writeQuadrantJpeg(jpegFile, width = 400, height = 200, exifOrientation = case.exifOrientation)
                val uri = Uri.fromFile(jpegFile).toString()

                // Cloud preprocessor
                val encoded = cloudPreprocessor.prepareImage(uri)
                assertEquals(case.label, "image/jpeg", encoded.mimeType)
                assertEquals(case.label, case.expectedWidth, encoded.widthPx)
                assertEquals(case.label, case.expectedHeight, encoded.heightPx)
                val decodedBytes = Base64.decode(encoded.base64Data, Base64.DEFAULT)
                val roundtrip = BitmapFactory.decodeByteArray(decodedBytes, 0, decodedBytes.size)
                try {
                    assertEquals(case.label, case.expectedWidth, roundtrip.width)
                    assertEquals(case.label, case.expectedHeight, roundtrip.height)
                    assertQuadrantColors("cloud-${case.label}", roundtrip, case)
                } finally {
                    roundtrip.recycle()
                }

                // Nano preprocessor
                val nanoImg = nanoPreprocessor.prepareImageForNano(uri) as AndroidNanoMealImage
                nanoImg.use {
                    assertEquals(case.label, case.expectedWidth, it.bitmap.width)
                    assertEquals(case.label, case.expectedHeight, it.bitmap.height)
                    assertEquals(case.label, Bitmap.Config.ARGB_8888, it.bitmap.config)
                    assertQuadrantColors("nano-${case.label}", it.bitmap, case)
                }
            } finally {
                jpegFile.delete()
            }
        }
    }

    @Test
    fun cloudAndNanoPreprocessorsDownsampleLargeJpegWithInSampleSizeAndPreservePlainPng() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val largeJpegFile = File(context.cacheDir, "verify_large_3000x2000.jpg")
        val pngFile = File(context.cacheDir, "verify_plain.png")
        try {
            // 3000x2000 triggers calculateInSampleSize == 2 -> decoded 1500x1000 -> scaled 1024x683
            assertTrue(calculateInSampleSize(3000, 2000, AndroidImagePreprocessor.MAX_EDGE_PX) > 1)
            writeQuadrantJpeg(
                file = largeJpegFile,
                width = 3000,
                height = 2000,
                exifOrientation = ExifInterface.ORIENTATION_ROTATE_90,
            )

            // 600x400 PNG without EXIF -> stays 600x400 without upscaling
            val pngBitmap = createQuadrantBitmap(600, 400)
            FileOutputStream(pngFile).use { out ->
                assertTrue(pngBitmap.compress(Bitmap.CompressFormat.PNG, 100, out))
            }
            pngBitmap.recycle()

            val cloudPreprocessor = AndroidImagePreprocessor(context)
            val nanoPreprocessor = AndroidNanoImagePreprocessor(context)

            val rotatedCase = OrientationCase(
                exifOrientation = ExifInterface.ORIENTATION_ROTATE_90,
                label = "LARGE_ROTATE_90",
                expectedWidth = 683,
                expectedHeight = 1024,
                expectedTopLeft = Color.BLUE,
                expectedTopRight = Color.RED,
                expectedBottomLeft = Color.YELLOW,
                expectedBottomRight = Color.GREEN,
            )

            val largeUri = Uri.fromFile(largeJpegFile).toString()
            val encodedLarge = cloudPreprocessor.prepareImage(largeUri)
            assertEquals(683, encodedLarge.widthPx)
            assertEquals(1024, encodedLarge.heightPx)
            assertTrue(maxOf(encodedLarge.widthPx, encodedLarge.heightPx) <= AndroidImagePreprocessor.MAX_EDGE_PX)
            val largeBytes = Base64.decode(encodedLarge.base64Data, Base64.DEFAULT)
            val largeRoundtrip = BitmapFactory.decodeByteArray(largeBytes, 0, largeBytes.size)
            try {
                assertQuadrantColors("cloud-large", largeRoundtrip, rotatedCase)
            } finally {
                largeRoundtrip.recycle()
            }

            (nanoPreprocessor.prepareImageForNano(largeUri) as AndroidNanoMealImage).use { nanoLarge ->
                assertEquals(683, nanoLarge.bitmap.width)
                assertEquals(1024, nanoLarge.bitmap.height)
                assertQuadrantColors("nano-large", nanoLarge.bitmap, rotatedCase)
            }

            val normalPngCase = OrientationCase(
                exifOrientation = ExifInterface.ORIENTATION_NORMAL,
                label = "PLAIN_PNG",
                expectedWidth = 600,
                expectedHeight = 400,
                expectedTopLeft = Color.RED,
                expectedTopRight = Color.GREEN,
                expectedBottomLeft = Color.BLUE,
                expectedBottomRight = Color.YELLOW,
            )

            val pngUri = Uri.fromFile(pngFile).toString()
            val encodedPng = cloudPreprocessor.prepareImage(pngUri)
            assertEquals(600, encodedPng.widthPx)
            assertEquals(400, encodedPng.heightPx)
            val pngBytes = Base64.decode(encodedPng.base64Data, Base64.DEFAULT)
            val pngRoundtrip = BitmapFactory.decodeByteArray(pngBytes, 0, pngBytes.size)
            try {
                assertQuadrantColors("cloud-png", pngRoundtrip, normalPngCase)
            } finally {
                pngRoundtrip.recycle()
            }

            (nanoPreprocessor.prepareImageForNano(pngUri) as AndroidNanoMealImage).use { nanoPng ->
                assertEquals(600, nanoPng.bitmap.width)
                assertEquals(400, nanoPng.bitmap.height)
                assertEquals(Bitmap.Config.ARGB_8888, nanoPng.bitmap.config)
                assertQuadrantColors("nano-png", nanoPng.bitmap, normalPngCase)
            }
        } finally {
            largeJpegFile.delete()
            pngFile.delete()
        }
    }

    @Test
    fun preprocessorsRejectBlankMissingAndCorruptUris() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val missingFile = File(context.cacheDir, "does_not_exist_${System.nanoTime()}.jpg")
        val corruptFile = File(context.cacheDir, "corrupt_bytes.jpg")
        try {
            corruptFile.writeBytes("NOT_A_REAL_IMAGE_FILE".toByteArray())
            val cloudPreprocessor = AndroidImagePreprocessor(context)
            val nanoPreprocessor = AndroidNanoImagePreprocessor(context)

            val invalidUris = listOf(
                "",
                "   ",
                Uri.fromFile(missingFile).toString(),
                Uri.fromFile(corruptFile).toString(),
            )

            for (badUri in invalidUris) {
                assertThrowsImagePreprocessingException("cloud($badUri)") {
                    cloudPreprocessor.prepareImage(badUri)
                }
                assertThrowsImagePreprocessingException("nano($badUri)") {
                    nanoPreprocessor.prepareImageForNano(badUri)
                }
            }
        } finally {
            corruptFile.delete()
        }
    }

    @Test
    fun androidNanoMealImageCloseRecyclesBitmapAndIsIdempotent() {
        val bitmap = createQuadrantBitmap(16, 16)
        val nanoImage = AndroidNanoMealImage(bitmap)
        assertFalse(nanoImage.bitmap.isRecycled)

        nanoImage.close()
        assertTrue(nanoImage.bitmap.isRecycled)

        // Second close must be a safe no-op
        nanoImage.close()
        assertTrue(nanoImage.bitmap.isRecycled)
    }

    private fun createQuadrantBitmap(width: Int, height: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint()
        val midX = width / 2f
        val midY = height / 2f

        paint.color = Color.RED
        canvas.drawRect(0f, 0f, midX, midY, paint)
        paint.color = Color.GREEN
        canvas.drawRect(midX, 0f, width.toFloat(), midY, paint)
        paint.color = Color.BLUE
        canvas.drawRect(0f, midY, midX, height.toFloat(), paint)
        paint.color = Color.YELLOW
        canvas.drawRect(midX, midY, width.toFloat(), height.toFloat(), paint)
        return bitmap
    }

    private fun writeQuadrantJpeg(file: File, width: Int, height: Int, exifOrientation: Int) {
        val bitmap = createQuadrantBitmap(width, height)
        try {
            FileOutputStream(file).use { out ->
                assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 95, out))
            }
        } finally {
            bitmap.recycle()
        }
        val exif = ExifInterface(file.absolutePath)
        exif.setAttribute(ExifInterface.TAG_ORIENTATION, exifOrientation.toString())
        exif.saveAttributes()
    }

    private fun assertQuadrantColors(label: String, bitmap: Bitmap, case: OrientationCase) {
        val leftX = bitmap.width / 4
        val rightX = (bitmap.width * 3) / 4
        val topY = bitmap.height / 4
        val bottomY = (bitmap.height * 3) / 4

        assertColorNear("$label TL", case.expectedTopLeft, bitmap.getPixel(leftX, topY))
        assertColorNear("$label TR", case.expectedTopRight, bitmap.getPixel(rightX, topY))
        assertColorNear("$label BL", case.expectedBottomLeft, bitmap.getPixel(leftX, bottomY))
        assertColorNear("$label BR", case.expectedBottomRight, bitmap.getPixel(rightX, bottomY))
    }

    private fun assertColorNear(label: String, expected: Int, actual: Int, tolerance: Int = 60) {
        val dr = abs(Color.red(expected) - Color.red(actual))
        val dg = abs(Color.green(expected) - Color.green(actual))
        val db = abs(Color.blue(expected) - Color.blue(actual))
        assertTrue(
            "$label expected=${hexColor(expected)} actual=${hexColor(actual)} (diff=$dr,$dg,$db)",
            dr <= tolerance && dg <= tolerance && db <= tolerance,
        )
    }

    private fun hexColor(color: Int): String = String.format("#%06X", 0xFFFFFF and color)

    private suspend fun assertThrowsImagePreprocessingException(
        label: String,
        block: suspend () -> Unit,
    ) {
        try {
            block()
            fail("Expected ImagePreprocessingException for $label")
        } catch (_: ImagePreprocessingException) {
            // Expected
        }
    }
}
