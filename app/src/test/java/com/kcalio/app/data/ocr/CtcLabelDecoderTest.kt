package com.kcalio.app.data.ocr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CtcLabelDecoderTest {

    @Test
    fun decode_collapsesDuplicatesRemovesBlanksAndComputesMeanConfidence() {
        // Metadata: C, a, l, 3, 0, 5 -> indices: 0=blank, 1=C, 2=a, 3=l, 4=3, 5=0, 6=5, 7=" "
        val decoder = CtcLabelDecoder.fromMetadataString("C\na\nl\n3\n0\n5\n")
        assertEquals(8, decoder.vocabularySize)

        // Timesteps: C, C, blank, a, l, space, 3, 0, 0, 5, blank
        val seq = intArrayOf(1, 1, 0, 2, 3, 7, 4, 5, 5, 6, 0)
        val confs = floatArrayOf(0.95f, 0.90f, 0.99f, 0.85f, 0.90f, 0.80f, 0.92f, 0.94f, 0.88f, 0.96f, 0.99f)
        val logits = Array(seq.size) { t ->
            FloatArray(decoder.vocabularySize) { c ->
                if (c == seq[t]) confs[t] else 0.01f
            }
        }

        val result = decoder.decode(logits, validTimestepRatio = 1.0f)

        assertEquals("Cal 305", result.text)
        assertTrue(result.confidence > 0.88f)
        assertEquals(2, result.wordSpans.size)
        assertEquals("Cal", result.wordSpans[0].text)
        assertEquals("305", result.wordSpans[1].text)
        assertTrue(result.wordSpans[0].endFraction < result.wordSpans[1].startFraction)
    }

    @Test
    fun decode_splitsWideTimestepGapIntoSeparateWordSpansEvenWithoutSpaceToken() {
        val decoder = CtcLabelDecoder.fromMetadataString("F\na\nt\n9\n")
        // "Fat" at steps 0..2, 6 blanks at steps 3..8, "9" at step 9
        val seq = intArrayOf(1, 2, 3, 0, 0, 0, 0, 0, 0, 4)
        val logits = Array(seq.size) { t ->
            FloatArray(decoder.vocabularySize) { c ->
                if (c == seq[t]) 0.95f else 0.01f
            }
        }

        val result = decoder.decode(logits, validTimestepRatio = 1.0f)
        assertEquals(2, result.wordSpans.size)
        assertEquals("Fat", result.wordSpans[0].text)
        assertEquals("9", result.wordSpans[1].text)
        assertTrue(result.wordSpans[0].startFraction < 0.1f)
        assertTrue(result.wordSpans[1].startFraction >= 0.85f)
    }

    @Test
    fun decode_allBlanksReturnsEmptyResult() {
        val decoder = CtcLabelDecoder.fromMetadataString("a\nb\n")
        val logits = Array(5) { FloatArray(decoder.vocabularySize) { c -> if (c == 0) 0.99f else 0.005f } }
        val result = decoder.decode(logits)
        assertEquals("", result.text)
        assertEquals(0f, result.confidence, 1e-6f)
        assertTrue(result.wordSpans.isEmpty())
    }
}
