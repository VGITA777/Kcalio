package com.kcalio.app.data.barcode

import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.kcalio.app.domain.model.BarcodeNormalizer
import zxingcpp.BarcodeReader
import java.util.concurrent.atomic.AtomicBoolean

class ZxingCppBarcodeAnalyzer internal constructor(
    private val onBarcodeConfirmed: (String) -> Unit,
    private val nowMs: () -> Long = System::currentTimeMillis,
    private val decodeRawTexts: (ImageProxy) -> List<String?>,
) : ImageAnalysis.Analyzer {

    constructor(
        onBarcodeConfirmed: (String) -> Unit,
        nowMs: () -> Long = System::currentTimeMillis,
    ) : this(
        onBarcodeConfirmed = onBarcodeConfirmed,
        nowMs = nowMs,
        decodeRawTexts = createDefaultZxingDecoder(),
    )

    private val paused = AtomicBoolean(false)
    private val stabilityLock = Any()
    private var lastCandidate: String? = null
    private var lastCandidateTimestampMs: Long = 0L

    fun setPaused(paused: Boolean) {
        synchronized(stabilityLock) {
            val previous = this.paused.getAndSet(paused)
            if (previous != paused) {
                lastCandidate = null
                lastCandidateTimestampMs = 0L
            }
        }
    }

    fun isPaused(): Boolean = paused.get()

    override fun analyze(imageProxy: ImageProxy) {
        imageProxy.use { proxy ->
            if (paused.get()) return

            val decodedTexts = try {
                decodeRawTexts(proxy)
            } catch (_: RuntimeException) {
                return
            }

            if (decodedTexts.isEmpty()) return

            var normalized: String? = null
            for (raw in decodedTexts) {
                if (raw.isNullOrBlank()) continue
                val candidate = BarcodeNormalizer.normalize(raw)
                if (candidate != null) {
                    normalized = candidate
                    break
                }
            }
            if (normalized == null) return

            val confirmedBarcode = synchronized(stabilityLock) {
                if (paused.get()) {
                    null
                } else {
                    val now = nowMs()
                    val previous = lastCandidate
                    val previousTimestamp = lastCandidateTimestampMs
                    if (previous == normalized && (now - previousTimestamp) in 0L..STABILITY_WINDOW_MS) {
                        lastCandidate = null
                        lastCandidateTimestampMs = 0L
                        paused.set(true)
                        normalized
                    } else {
                        lastCandidate = normalized
                        lastCandidateTimestampMs = now
                        null
                    }
                }
            }

            if (confirmedBarcode != null) {
                onBarcodeConfirmed(confirmedBarcode)
            }
        }
    }

    companion object {
        internal const val STABILITY_WINDOW_MS = 800L

        private val retailFormats: Set<BarcodeReader.Format> = setOf(
            BarcodeReader.Format.EAN_13,
            BarcodeReader.Format.EAN_8,
            BarcodeReader.Format.UPC_A,
            BarcodeReader.Format.UPC_E,
            BarcodeReader.Format.DATA_BAR,
            BarcodeReader.Format.DATA_BAR_EXP,
            BarcodeReader.Format.CODE_128,
        )

        private fun createDefaultZxingDecoder(): (ImageProxy) -> List<String?> {
            val lazyReader = lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
                BarcodeReader(
                    BarcodeReader.Options().apply {
                        formats = retailFormats
                        tryHarder = true
                        tryRotate = true
                        maxNumberOfSymbols = 1
                    },
                )
            }
            return { proxy ->
                lazyReader.value.read(proxy)
                    .filter { result ->
                        val error = result.error
                        error == null || error.type == BarcodeReader.ErrorType.NONE
                    }
                    .map { result -> result.text }
            }
        }
    }
}
