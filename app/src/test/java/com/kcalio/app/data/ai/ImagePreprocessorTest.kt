package com.kcalio.app.data.ai

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.FileNotFoundException
import java.io.IOException
import kotlin.coroutines.CoroutineContext
import kotlin.math.max

class ImagePreprocessorTest {

    @Test
    fun calculateScaledDimensionsDownscalesLandscapeAndPortraitPreservingAspectRatio() {
        val landscape = calculateScaledDimensions(width = 4032, height = 3024, maxEdgePx = 1024)
        assertEquals(ScaledDimensions(width = 1024, height = 768), landscape)
        assertTrue(max(landscape.width, landscape.height) <= 1024)

        val portrait = calculateScaledDimensions(width = 3024, height = 4032, maxEdgePx = 1024)
        assertEquals(ScaledDimensions(width = 768, height = 1024), portrait)
        assertTrue(max(portrait.width, portrait.height) <= 1024)

        val square = calculateScaledDimensions(width = 2500, height = 2500, maxEdgePx = 1024)
        assertEquals(ScaledDimensions(width = 1024, height = 1024), square)
    }

    @Test
    fun calculateScaledDimensionsNeverUpscalesImagesAlreadyWithinLimit() {
        assertEquals(
            ScaledDimensions(width = 800, height = 600),
            calculateScaledDimensions(width = 800, height = 600, maxEdgePx = 1024),
        )
        assertEquals(
            ScaledDimensions(width = 1024, height = 512),
            calculateScaledDimensions(width = 1024, height = 512, maxEdgePx = 1024),
        )
        assertEquals(
            ScaledDimensions(width = 512, height = 1024),
            calculateScaledDimensions(width = 512, height = 1024, maxEdgePx = 1024),
        )
        assertEquals(
            ScaledDimensions(width = 1, height = 1),
            calculateScaledDimensions(width = 1, height = 1, maxEdgePx = 1024),
        )
    }

    @Test
    fun calculateScaledDimensionsClampsExtremeAspectRatioToAtLeastOnePx() {
        val extremeWide = calculateScaledDimensions(width = 10_000, height = 2, maxEdgePx = 1024)
        assertEquals(ScaledDimensions(width = 1024, height = 1), extremeWide)

        val extremeTall = calculateScaledDimensions(width = 2, height = 10_000, maxEdgePx = 1024)
        assertEquals(ScaledDimensions(width = 1, height = 1024), extremeTall)
    }

    @Test
    fun calculateScaledDimensionsRejectsNonPositiveInputs() {
        for ((w, h, maxEdge) in listOf(
            Triple(0, 100, 1024),
            Triple(100, 0, 1024),
            Triple(-50, 100, 1024),
            Triple(100, 100, 0),
        )) {
            try {
                calculateScaledDimensions(w, h, maxEdge)
                fail("Expected IllegalArgumentException for ($w, $h, $maxEdge)")
            } catch (_: IllegalArgumentException) {
                // Expected
            }
        }
    }

    @Test
    fun calculateInSampleSizeChoosesPowerOfTwoPreservingTargetEdge() {
        assertEquals(1, calculateInSampleSize(width = 800, height = 600, maxEdgePx = 1024))
        assertEquals(1, calculateInSampleSize(width = 1024, height = 768, maxEdgePx = 1024))
        assertEquals(2, calculateInSampleSize(width = 2048, height = 1536, maxEdgePx = 1024))
        assertEquals(2, calculateInSampleSize(width = 4032, height = 3024, maxEdgePx = 1024))
        assertEquals(4, calculateInSampleSize(width = 4096, height = 3072, maxEdgePx = 1024))
        assertEquals(8, calculateInSampleSize(width = 8192, height = 6144, maxEdgePx = 1024))
    }

    @Test
    fun executeImagePreparationSwitchesToDefaultDispatcherAndMapsErrors() = runBlocking {
        var dispatchCount = 0
        var executedThreadName = ""
        val recordingDefaultDispatcher = object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) {
                dispatchCount++
                Dispatchers.Default.dispatch(context) {
                    executedThreadName = Thread.currentThread().name
                    block.run()
                }
            }
        }

        val callerThread = Thread.currentThread().name
        val result = executeImagePreparation(
            uriString = "content://media/external/images/media/42",
            defaultDispatcher = recordingDefaultDispatcher,
        ) {
            val scaled = calculateScaledDimensions(width = 2048, height = 1024)
            EncodedMealImage(
                mimeType = AndroidImagePreprocessor.JPEG_MIME_TYPE,
                base64Data = "ZmFrZUpwZWc=",
                widthPx = scaled.width,
                heightPx = scaled.height,
                byteSize = 8,
            )
        }

        assertEquals(1, dispatchCount)
        assertTrue("Expected execution on DefaultDispatcher worker thread", executedThreadName.isNotBlank())
        assertTrue("Expected worker thread different from caller '$callerThread'", executedThreadName != callerThread)
        assertEquals("image/jpeg", result.mimeType)
        assertEquals(1024, result.widthPx)
        assertEquals(512, result.heightPx)

        // Blank URI maps to ImagePreprocessingException
        try {
            executeImagePreparation("   ", recordingDefaultDispatcher) { error("unreachable") }
            fail("Expected ImagePreprocessingException for blank URI")
        } catch (_: ImagePreprocessingException) {
            // Expected
        }

        // SecurityException / FileNotFoundException / IOException map to ImagePreprocessingException
        for (ex in listOf(
            SecurityException("denied"),
            FileNotFoundException("missing"),
            IOException("io"),
        )) {
            try {
                executeImagePreparation("content://photo/1", recordingDefaultDispatcher) {
                    throw ex
                }
                fail("Expected ImagePreprocessingException for ${ex::class.simpleName}")
            } catch (wrapped: ImagePreprocessingException) {
                val directCause = wrapped.cause
                assertTrue(
                    "Expected direct cause to be ${ex::class.simpleName}, got ${directCause?.let { it::class.simpleName }}",
                    ex::class.isInstance(directCause),
                )
                assertEquals(ex.message, directCause?.message)
            }
        }

        // CancellationException propagates cleanly
        try {
            executeImagePreparation("content://photo/1", recordingDefaultDispatcher) {
                throw CancellationException("cancelled")
            }
            fail("Expected CancellationException to propagate")
        } catch (_: CancellationException) {
            // Expected
        }
    }
}
