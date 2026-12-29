package com.kcalio.app.data.ai

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.FileNotFoundException
import java.io.IOException
import kotlin.math.max

@OptIn(ExperimentalCoroutinesApi::class)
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
        assertEquals(
            ScaledDimensions(width = 512, height = 512),
            calculateScaledDimensions(width = 512, height = 512, maxEdgePx = 1024),
        )
    }

    @Test
    fun calculateScaledDimensionsClampsExtremeAspectRatioAndRoundingBoundaries() {
        assertEquals(ScaledDimensions(width = 1024, height = 1), calculateScaledDimensions(width = 10_000, height = 1, maxEdgePx = 1024))
        assertEquals(ScaledDimensions(width = 1, height = 1024), calculateScaledDimensions(width = 1, height = 10_000, maxEdgePx = 1024))
        assertEquals(ScaledDimensions(width = 1024, height = 1), calculateScaledDimensions(width = 10_000, height = 2, maxEdgePx = 1024))
        assertEquals(ScaledDimensions(width = 1, height = 1024), calculateScaledDimensions(width = 2, height = 10_000, maxEdgePx = 1024))
        // Rounding boundary cases folded from Milestone3ChallengerTest [X-15]
        assertEquals(ScaledDimensions(width = 1024, height = 1023), calculateScaledDimensions(width = 1025, height = 1024, maxEdgePx = 1024))
        assertEquals(ScaledDimensions(width = 1023, height = 1024), calculateScaledDimensions(width = 1024, height = 1025, maxEdgePx = 1024))
        // Half-up rounding boundary: 300 * 1024 / 2048 = 150.0, 299 * 1024 / 2048 = 149.5 -> 150
        assertEquals(ScaledDimensions(width = 1024, height = 150), calculateScaledDimensions(width = 2048, height = 299, maxEdgePx = 1024))
    }

    @Test
    fun calculateScaledDimensionsRejectsNonPositiveInputs() {
        for ((w, h, maxEdge) in listOf(
            Triple(0, 100, 1024),
            Triple(100, 0, 1024),
            Triple(-50, 100, 1024),
            Triple(100, -50, 1024),
            Triple(100, 100, 0),
            Triple(100, 100, -1),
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
    fun calculateInSampleSizeChoosesPowerOfTwoAndGuardsNonPositiveAndExtremeRatios() {
        assertEquals(1, calculateInSampleSize(width = 800, height = 600, maxEdgePx = 1024))
        assertEquals(1, calculateInSampleSize(width = 1024, height = 768, maxEdgePx = 1024))
        assertEquals(1, calculateInSampleSize(width = 1025, height = 1024, maxEdgePx = 1024))
        assertEquals(1, calculateInSampleSize(width = 2047, height = 1536, maxEdgePx = 1024))
        assertEquals(2, calculateInSampleSize(width = 2048, height = 1536, maxEdgePx = 1024))
        assertEquals(2, calculateInSampleSize(width = 4032, height = 3024, maxEdgePx = 1024))
        assertEquals(4, calculateInSampleSize(width = 4096, height = 3072, maxEdgePx = 1024))
        assertEquals(8, calculateInSampleSize(width = 8192, height = 6144, maxEdgePx = 1024))

        // Extreme aspect ratio must not collapse shortest edge below 1
        assertEquals(1, calculateInSampleSize(width = 10_000, height = 1, maxEdgePx = 1024))
        assertEquals(1, calculateInSampleSize(width = 1, height = 10_000, maxEdgePx = 1024))
        assertEquals(2, calculateInSampleSize(width = 10_000, height = 2, maxEdgePx = 1024))
        assertEquals(2, calculateInSampleSize(width = 2, height = 10_000, maxEdgePx = 1024))

        // Non-positive guards
        for ((w, h, maxEdge) in listOf(
            Triple(0, 100, 1024),
            Triple(100, 0, 1024),
            Triple(-10, 100, 1024),
            Triple(100, -10, 1024),
            Triple(100, 100, 0),
            Triple(100, 100, -1),
        )) {
            try {
                calculateInSampleSize(w, h, maxEdge)
                fail("Expected IllegalArgumentException for ($w, $h, $maxEdge)")
            } catch (_: IllegalArgumentException) {
                // Expected
            }
        }
    }

    @Test
    fun executeImagePreparationUsesInjectedDispatcherAndMapsAllErrorTypes() = runTest {
        val deterministicDispatcher = StandardTestDispatcher(testScheduler)
        var processorInvocations = 0

        val result = executeImagePreparation(
            uriString = "content://media/external/images/media/42",
            defaultDispatcher = deterministicDispatcher,
        ) {
            processorInvocations++
            val scaled = calculateScaledDimensions(width = 2048, height = 1024)
            EncodedMealImage(
                mimeType = AndroidImagePreprocessor.JPEG_MIME_TYPE,
                base64Data = "ZmFrZUpwZWc=",
                widthPx = scaled.width,
                heightPx = scaled.height,
                byteSize = 8,
            )
        }

        assertEquals(1, processorInvocations)
        assertEquals("image/jpeg", result.mimeType)
        assertEquals(1024, result.widthPx)
        assertEquals(512, result.heightPx)

        // Blank URI maps to ImagePreprocessingException
        try {
            executeImagePreparation("   ", deterministicDispatcher) { error("unreachable") }
            fail("Expected ImagePreprocessingException for blank URI")
        } catch (_: ImagePreprocessingException) {
            // Expected
        }

        // Direct ImagePreprocessingException passes through without being re-wrapped
        // (coroutines debug stack-trace recovery may clone the exception with original as cause).
        val originalPrepEx = ImagePreprocessingException("Specific prep error")
        try {
            executeImagePreparation("content://photo/prep", deterministicDispatcher) {
                throw originalPrepEx
            }
            fail("Expected ImagePreprocessingException to pass through")
        } catch (caught: ImagePreprocessingException) {
            assertEquals("Specific prep error", caught.message)
            assertTrue(
                "Expected unwrapped ImagePreprocessingException (same instance or stack-trace-recovered copy)",
                caught === originalPrepEx || caught.cause === originalPrepEx,
            )
        }

        // Mapped exception and OutOfMemoryError types
        val mappedCases = listOf<Throwable>(
            SecurityException("denied"),
            FileNotFoundException("missing"),
            IllegalArgumentException("bad uri"),
            IOException("io"),
            OutOfMemoryError("oom"),
            RuntimeException("decode boom"),
        )
        for (ex in mappedCases) {
            try {
                executeImagePreparation("content://photo/1", deterministicDispatcher) {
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
            executeImagePreparation("content://photo/1", deterministicDispatcher) {
                throw CancellationException("cancelled")
            }
            fail("Expected CancellationException to propagate")
        } catch (_: CancellationException) {
            // Expected
        }
    }
}
