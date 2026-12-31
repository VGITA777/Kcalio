package com.kcalio.app.data.ocr

import kotlin.math.max
import kotlin.math.min

data class DecodedWordSpan(
    val text: String,
    val confidence: Float,
    val startFraction: Float,
    val endFraction: Float,
)

data class DecodedLineResult(
    val text: String,
    val confidence: Float,
    val wordSpans: List<DecodedWordSpan>,
)

/**
 * Pure-Kotlin CTC greedy decoder matching RapidOCR / PP-OCRv5 `CTCLabelDecode`.
 * Supports word-level sub-box splitting across spaces and wide CTC timestep gaps.
 */
class CtcLabelDecoder(
    rawCharacterList: List<String>,
) {
    private val characters: List<String> = buildList(rawCharacterList.size + 2) {
        add(BLANK_TOKEN)
        addAll(rawCharacterList)
        add(" ")
    }

    val vocabularySize: Int get() = characters.size

    fun decode(
        logits: Array<FloatArray>,
        validTimestepRatio: Float = 1.0f,
    ): DecodedLineResult {
        val totalSteps = logits.size
        if (totalSteps == 0) {
            return DecodedLineResult(text = "", confidence = 0f, wordSpans = emptyList())
        }

        val effectiveSteps = max(1f, totalSteps.toFloat() * validTimestepRatio.coerceIn(0.05f, 1.0f))

        val charBuilder = StringBuilder()
        val keptChars = ArrayList<Char>(totalSteps)
        val keptConfs = ArrayList<Float>(totalSteps)
        val keptSteps = ArrayList<Int>(totalSteps)

        var prevIndex = -1
        for (t in 0 until totalSteps) {
            val row = logits[t]
            if (row.isEmpty()) continue
            var bestIdx = 0
            var bestVal = row[0]
            for (c in 1 until row.size) {
                val v = row[c]
                if (v > bestVal) {
                    bestVal = v
                    bestIdx = c
                }
            }

            if (bestIdx != prevIndex && bestIdx != BLANK_INDEX && bestIdx in characters.indices) {
                val token = characters[bestIdx]
                charBuilder.append(token)
                for (ch in token) {
                    keptChars.add(ch)
                    keptConfs.add(bestVal.coerceIn(0f, 1f))
                    keptSteps.add(t)
                }
            }
            prevIndex = bestIdx
        }

        if (keptConfs.isEmpty()) {
            return DecodedLineResult(text = "", confidence = 0f, wordSpans = emptyList())
        }

        val meanConf = keptConfs.sum() / keptConfs.size.toFloat()
        val wordSpans = extractWordSpans(keptChars, keptConfs, keptSteps, effectiveSteps)
        return DecodedLineResult(
            text = charBuilder.toString().trim(),
            confidence = meanConf,
            wordSpans = wordSpans,
        )
    }

    private fun extractWordSpans(
        chars: List<Char>,
        confs: List<Float>,
        steps: List<Int>,
        effectiveSteps: Float,
    ): List<DecodedWordSpan> {
        if (chars.isEmpty()) return emptyList()

        val spans = ArrayList<DecodedWordSpan>()
        val wordBuf = StringBuilder()
        var wordConfSum = 0f
        var wordCharCount = 0
        var wordStartStep = -1
        var wordLastStep = -1

        fun flushWord() {
            if (wordBuf.isNotEmpty() && wordCharCount > 0 && wordStartStep >= 0) {
                val startFrac = (wordStartStep.toFloat() / effectiveSteps).coerceIn(0f, 1f)
                val endFrac = ((wordLastStep + 1).toFloat() / effectiveSteps).coerceIn(startFrac, 1f)
                spans.add(
                    DecodedWordSpan(
                        text = wordBuf.toString(),
                        confidence = wordConfSum / wordCharCount.toFloat(),
                        startFraction = startFrac,
                        endFraction = endFrac,
                    ),
                )
            }
            wordBuf.setLength(0)
            wordConfSum = 0f
            wordCharCount = 0
            wordStartStep = -1
            wordLastStep = -1
        }

        for (i in chars.indices) {
            val ch = chars[i]
            val step = steps[i]
            if (ch.isWhitespace()) {
                flushWord()
                continue
            }

            if (wordLastStep >= 0 && (step - wordLastStep) > WIDE_STEP_GAP_THRESHOLD) {
                flushWord()
            }

            if (wordStartStep < 0) {
                wordStartStep = step
            }
            wordLastStep = step
            wordBuf.append(ch)
            wordConfSum += confs[i]
            wordCharCount++
        }
        flushWord()

        // Ensure spans never exceed 1.0f and stay ordered
        return spans.map { span ->
            val clampedStart = span.startFraction.coerceIn(0f, 1f)
            val clampedEnd = max(clampedStart + 0.01f, span.endFraction).coerceIn(clampedStart, 1f)
            span.copy(startFraction = clampedStart, endFraction = clampedEnd)
        }
    }

    companion object {
        private const val BLANK_INDEX = 0
        private const val BLANK_TOKEN = "blank"
        private const val WIDE_STEP_GAP_THRESHOLD = 4

        fun fromMetadataString(rawMetadata: String): CtcLabelDecoder {
            val normalized = rawMetadata.replace("\r\n", "\n").replace('\r', '\n')
            val lines = normalized.split('\n').toMutableList()
            while (lines.isNotEmpty() && lines.last().isEmpty()) {
                lines.removeAt(lines.lastIndex)
            }
            return CtcLabelDecoder(lines)
        }
    }
}
