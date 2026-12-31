package com.kcalio.app.data.barcode

import androidx.camera.core.ImageProxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy
import java.util.concurrent.atomic.AtomicInteger

class ZxingCppBarcodeAnalyzerTest {

    @Test
    fun twoFrameStabilityWithin800Ms_confirmsAndPauses_outOfWindowDoesNotConfirmOnFrame2() {
        var nowMs = 1_000L
        val confirmed = mutableListOf<String>()
        var currentDecoded: List<String?> = listOf("4006381333931")

        val analyzer = ZxingCppBarcodeAnalyzer(
            onBarcodeConfirmed = { confirmed.add(it) },
            nowMs = { nowMs },
            decodeRawTexts = { currentDecoded },
        )

        // Frame 1 at t = 1000 ms -> pending candidate, not confirmed
        val frame1 = FakeImageProxy()
        analyzer.analyze(frame1.proxy)
        assertEquals(1, frame1.closeCount.get())
        assertTrue(confirmed.isEmpty())
        assertFalse(analyzer.isPaused())

        // Frame 2 at t = 1801 ms (> 800 ms window) -> resets window, still not confirmed
        nowMs = 1_801L
        val frame2 = FakeImageProxy()
        analyzer.analyze(frame2.proxy)
        assertEquals(1, frame2.closeCount.get())
        assertTrue(confirmed.isEmpty())
        assertFalse(analyzer.isPaused())

        // Frame 3 at t = 2601 ms (exact 800 ms boundary from frame 2) -> confirms and pauses
        nowMs = 2_601L
        val frame3 = FakeImageProxy()
        analyzer.analyze(frame3.proxy)
        assertEquals(1, frame3.closeCount.get())
        assertEquals(listOf("4006381333931"), confirmed)
        assertTrue(analyzer.isPaused())
    }

    @Test
    fun repeatedSetPausedFalse_whenAlreadyUnpaused_doesNotClearPendingCandidate() {
        var nowMs = 5_000L
        val confirmed = mutableListOf<String>()
        val analyzer = ZxingCppBarcodeAnalyzer(
            onBarcodeConfirmed = { confirmed.add(it) },
            nowMs = { nowMs },
            decodeRawTexts = { listOf(" 4006-3813-3393-1 ") },
        )

        // Frame 1 records pending candidate
        val frame1 = FakeImageProxy()
        analyzer.analyze(frame1.proxy)
        assertEquals(1, frame1.closeCount.get())
        assertTrue(confirmed.isEmpty())
        assertFalse(analyzer.isPaused())

        // Repeated setPaused(false) while already unpaused must keep pending candidate
        analyzer.setPaused(false)
        analyzer.setPaused(false)
        assertFalse(analyzer.isPaused())

        // Frame 2 within 800 ms confirms immediately
        nowMs = 5_350L
        val frame2 = FakeImageProxy()
        analyzer.analyze(frame2.proxy)
        assertEquals(1, frame2.closeCount.get())
        assertEquals(listOf("4006381333931"), confirmed)
        assertTrue(analyzer.isPaused())
    }

    @Test
    fun setPausedTrueThenFalse_resetsStabilityWindow_andPausedAnalyzerSkipsDecoding() {
        var nowMs = 10_000L
        val confirmed = mutableListOf<String>()
        val decodeCalls = AtomicInteger(0)
        val analyzer = ZxingCppBarcodeAnalyzer(
            onBarcodeConfirmed = { confirmed.add(it) },
            nowMs = { nowMs },
            decodeRawTexts = {
                decodeCalls.incrementAndGet()
                listOf("3017620422003")
            },
        )

        // Frame 1 records candidate
        val frame1 = FakeImageProxy()
        analyzer.analyze(frame1.proxy)
        assertEquals(1, frame1.closeCount.get())
        assertEquals(1, decodeCalls.get())
        assertTrue(confirmed.isEmpty())

        // Pause -> analyze while paused skips decodeRawTexts but still closes ImageProxy
        analyzer.setPaused(true)
        assertTrue(analyzer.isPaused())
        nowMs = 10_100L
        val pausedFrame = FakeImageProxy()
        analyzer.analyze(pausedFrame.proxy)
        assertEquals(1, pausedFrame.closeCount.get())
        assertEquals(1, decodeCalls.get())
        assertTrue(confirmed.isEmpty())

        // Resume -> stability window must have been reset
        analyzer.setPaused(false)
        assertFalse(analyzer.isPaused())

        // Frame 2 after resume is within 800 ms of frame 1, yet must NOT confirm
        nowMs = 10_200L
        val frame2 = FakeImageProxy()
        analyzer.analyze(frame2.proxy)
        assertEquals(1, frame2.closeCount.get())
        assertEquals(2, decodeCalls.get())
        assertTrue(confirmed.isEmpty())
        assertFalse(analyzer.isPaused())

        // Frame 3 within 800 ms of frame 2 confirms
        nowMs = 10_500L
        val frame3 = FakeImageProxy()
        analyzer.analyze(frame3.proxy)
        assertEquals(1, frame3.closeCount.get())
        assertEquals(listOf("3017620422003"), confirmed)
        assertTrue(analyzer.isPaused())
    }

    @Test
    fun invalidGtinCheckDigitsIgnored_validSubsequentSymbolAccepted_andClosesProxyOnException() {
        var nowMs = 20_000L
        val confirmed = mutableListOf<String>()
        var mode = 0
        val analyzer = ZxingCppBarcodeAnalyzer(
            onBarcodeConfirmed = { confirmed.add(it) },
            nowMs = { nowMs },
            decodeRawTexts = {
                when (mode) {
                    // Blank, null, invalid GTIN check digit (4006381333932), then valid (4006381333931)
                    0 -> listOf(null, "   ", "4006381333932", "4006381333931")
                    // Only invalid GTIN symbols
                    1 -> listOf("4006381333932", "12345")
                    // Throws RuntimeException
                    else -> throw RuntimeException("Simulated decoder failure")
                }
            },
        )

        // Mode 2: decoder throws RuntimeException -> still closes ImageProxy and does not crash or confirm
        mode = 2
        val throwingFrame = FakeImageProxy()
        analyzer.analyze(throwingFrame.proxy)
        assertEquals(1, throwingFrame.closeCount.get())
        assertTrue(confirmed.isEmpty())
        assertFalse(analyzer.isPaused())

        // Mode 1: all invalid GTINs -> ignored, closes ImageProxy
        mode = 1
        val invalidOnlyFrame = FakeImageProxy()
        analyzer.analyze(invalidOnlyFrame.proxy)
        assertEquals(1, invalidOnlyFrame.closeCount.get())
        assertTrue(confirmed.isEmpty())
        assertFalse(analyzer.isPaused())

        // Mode 0: invalid symbols skipped, valid subsequent symbol accepted across 2 frames
        mode = 0
        val validFrame1 = FakeImageProxy()
        analyzer.analyze(validFrame1.proxy)
        assertEquals(1, validFrame1.closeCount.get())
        assertTrue(confirmed.isEmpty())

        nowMs = 20_250L
        val validFrame2 = FakeImageProxy()
        analyzer.analyze(validFrame2.proxy)
        assertEquals(1, validFrame2.closeCount.get())
        assertEquals(listOf("4006381333931"), confirmed)
        assertTrue(analyzer.isPaused())
    }

    private class FakeImageProxy {
        val closeCount = AtomicInteger(0)

        val proxy: ImageProxy = Proxy.newProxyInstance(
            ImageProxy::class.java.classLoader,
            arrayOf(ImageProxy::class.java),
        ) { self, method, args ->
            when (method.name) {
                "close" -> {
                    closeCount.incrementAndGet()
                    null
                }
                "equals" -> self === args?.firstOrNull()
                "hashCode" -> System.identityHashCode(self)
                "toString" -> "FakeImageProxy(closeCount=${closeCount.get()})"
                else -> throw UnsupportedOperationException("Unexpected ImageProxy call: ${method.name}")
            }
        } as ImageProxy
    }
}
