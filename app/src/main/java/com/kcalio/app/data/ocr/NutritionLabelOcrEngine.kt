package com.kcalio.app.data.ocr

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.graphics.Bitmap
import com.kcalio.app.domain.model.ParsedNutritionLabel
import java.io.File
import java.nio.FloatBuffer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

interface NutritionLabelOcrEngine {
    suspend fun recognizeLabel(bitmap: Bitmap): Result<ParsedNutritionLabel>
}

class OnnxNutritionLabelOcrEngine(
    private val modelManager: OcrModelManager,
    private val preprocessor: NutritionLabelPreprocessor = NutritionLabelPreprocessor(),
    private val defaultDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : NutritionLabelOcrEngine, AutoCloseable {

    private data class LoadedSessions(
        val detPath: String,
        val detLastModified: Long,
        val recPath: String,
        val recLastModified: Long,
        val detSession: OrtSession,
        val recSession: OrtSession,
        val detInputName: String,
        val recInputName: String,
        val decoder: CtcLabelDecoder,
    ) : AutoCloseable {
        override fun close() {
            try {
                detSession.close()
            } catch (_: Throwable) {
            }
            try {
                recSession.close()
            } catch (_: Throwable) {
            }
        }
    }

    private val ocrMutex = Mutex()
    private val sessionLock = Any()

    @Volatile
    private var loadedSessions: LoadedSessions? = null

    fun invalidateSessions() {
        val old = synchronized(sessionLock) {
            val current = loadedSessions
            loadedSessions = null
            current
        }
        old?.close()
    }

    override fun close() {
        invalidateSessions()
    }

    override suspend fun recognizeLabel(bitmap: Bitmap): Result<ParsedNutritionLabel> {
        return ocrMutex.withLock {
            withContext(defaultDispatcher) {
                var softwareCopy: Bitmap? = null
                try {
                    val modelFiles = modelManager.getInstalledModelFiles()
                        ?: return@withContext Result.failure(
                            IllegalStateException("OCR model pack is not downloaded."),
                        )

                    val sessions = getOrLoadSessions(modelFiles)
                    val (source, ownsCopy) = preprocessor.toSoftwareArgbBitmap(bitmap)
                    if (ownsCopy) {
                        softwareCopy = source
                    }

                    val textBoxes = runDetectionAndRecognition(sessions, source)
                    val parsed = NutritionLabelParser.parseSpatial(textBoxes)
                    Result.success(parsed)
                } catch (e: CancellationException) {
                    throw e
                } catch (t: Throwable) {
                    Result.failure(t)
                } finally {
                    softwareCopy?.let { bmp ->
                        if (!bmp.isRecycled && bmp !== bitmap) {
                            bmp.recycle()
                        }
                    }
                }
            }
        }
    }

    private fun getOrLoadSessions(files: OcrModelFiles): LoadedSessions {
        val detPath = files.detModelFile.absolutePath
        val recPath = files.recModelFile.absolutePath
        val detMod = files.detModelFile.lastModified()
        val recMod = files.recModelFile.lastModified()

        synchronized(sessionLock) {
            val existing = loadedSessions
            if (existing != null &&
                existing.detPath == detPath &&
                existing.recPath == recPath &&
                existing.detLastModified == detMod &&
                existing.recLastModified == recMod
            ) {
                return existing
            }
            existing?.close()
            loadedSessions = null

            val env = OrtEnvironment.getEnvironment()
            val detSession = createSession(env, files.detModelFile)
            val recSession = try {
                createSession(env, files.recModelFile)
            } catch (t: Throwable) {
                try {
                    detSession.close()
                } catch (_: Throwable) {
                }
                throw t
            }

            try {
                val detInputName = detSession.inputNames.firstOrNull()
                    ?: throw IllegalStateException("Detector ONNX model has no inputs.")
                val recInputName = recSession.inputNames.firstOrNull()
                    ?: throw IllegalStateException("Recognizer ONNX model has no inputs.")

                val charMetadata = recSession.metadata.customMetadata[CHARACTER_METADATA_KEY]
                    ?.takeIf { it.isNotBlank() }
                    ?: throw IllegalStateException("Recognizer ONNX model is missing character dictionary metadata.")

                val decoder = CtcLabelDecoder.fromMetadataString(charMetadata)
                return LoadedSessions(
                    detPath = detPath,
                    detLastModified = detMod,
                    recPath = recPath,
                    recLastModified = recMod,
                    detSession = detSession,
                    recSession = recSession,
                    detInputName = detInputName,
                    recInputName = recInputName,
                    decoder = decoder,
                ).also { loadedSessions = it }
            } catch (t: Throwable) {
                try {
                    detSession.close()
                } catch (_: Throwable) {
                }
                try {
                    recSession.close()
                } catch (_: Throwable) {
                }
                throw t
            }
        }
    }

    private fun createSession(env: OrtEnvironment, modelFile: File): OrtSession {
        val cores = Runtime.getRuntime().availableProcessors().coerceIn(1, MAX_INTRA_OP_THREADS)
        OrtSession.SessionOptions().use { opts ->
            opts.setIntraOpNumThreads(cores)
            opts.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            opts.setCPUArenaAllocator(false)
            return env.createSession(modelFile.absolutePath, opts)
        }
    }

    private fun runDetectionAndRecognition(
        sessions: LoadedSessions,
        source: Bitmap,
    ): List<OcrTextBox> {
        val env = OrtEnvironment.getEnvironment()
        val (detInputData, detW, detH) = preprocessor.prepareDetectorInput(source)

        val detectedQuads = OnnxTensor.createTensor(
            env,
            FloatBuffer.wrap(detInputData),
            longArrayOf(1L, 3L, detH.toLong(), detW.toLong()),
        ).use { inputTensor ->
            sessions.detSession.run(mapOf(sessions.detInputName to inputTensor)).use { result ->
                val outTensor = result[0] as OnnxTensor
                val outShape = outTensor.info.shape
                val outH = outShape[outShape.size - 2].toInt()
                val outW = outShape[outShape.size - 1].toInt()
                val floatBuf = outTensor.floatBuffer
                val probMap = FloatArray(outW * outH)
                floatBuf.get(probMap)
                DbNetPostProcessor.extractBoxes(
                    probMap = probMap,
                    mapWidth = outW,
                    mapHeight = outH,
                    origWidth = source.width,
                    origHeight = source.height,
                )
            }
        }

        if (detectedQuads.isEmpty()) {
            return emptyList()
        }

        // Sort by aspect ratio so crops within each batch have similar widths (less padding waste)
        val indexedQuads = detectedQuads
            .mapIndexed { idx, detected -> idx to detected }
            .sortedBy { (_, detected) ->
                detected.quad.width / detected.quad.height.coerceAtLeast(1f)
            }

        val textBoxes = ArrayList<OcrTextBox>(detectedQuads.size * 2)

        var batchStart = 0
        while (batchStart < indexedQuads.size) {
            val batchEnd = minOf(batchStart + REC_BATCH_SIZE, indexedQuads.size)
            val batchSlice = indexedQuads.subList(batchStart, batchEnd)
            val crops = ArrayList<Bitmap>(batchSlice.size)

            try {
                for ((_, detected) in batchSlice) {
                    crops.add(preprocessor.warpQuadCrop(source, detected.quad))
                }

                val batchTensor = preprocessor.prepareRecognizerBatch(crops)
                OnnxTensor.createTensor(
                    env,
                    FloatBuffer.wrap(batchTensor.data),
                    longArrayOf(
                        batchTensor.batchSize.toLong(),
                        3L,
                        batchTensor.height.toLong(),
                        batchTensor.width.toLong(),
                    ),
                ).use { inputTensor ->
                    sessions.recSession.run(mapOf(sessions.recInputName to inputTensor)).use { result ->
                        val outTensor = result[0] as OnnxTensor
                        val outShape = outTensor.info.shape
                        val outBatch = outShape[0].toInt()
                        val timeSteps = outShape[1].toInt()
                        val numClasses = outShape[2].toInt()
                        val floatBuf = outTensor.floatBuffer

                        for (b in 0 until outBatch) {
                            val logits = Array(timeSteps) { FloatArray(numClasses) }
                            for (t in 0 until timeSteps) {
                                floatBuf.get(logits[t])
                            }

                            val decoded = sessions.decoder.decode(
                                logits = logits,
                                validTimestepRatio = batchTensor.validWidthRatios[b],
                            )
                            if (decoded.text.isBlank() || decoded.confidence < MIN_TEXT_SCORE) {
                                continue
                            }

                            val quad = batchSlice[b].second.quad
                            if (decoded.wordSpans.size > 1) {
                                for (span in decoded.wordSpans) {
                                    if (span.text.isBlank()) continue
                                    val subQuad = quad.sliceHorizontal(
                                        startFraction = span.startFraction,
                                        endFraction = span.endFraction,
                                    )
                                    textBoxes.add(
                                        OcrTextBox(
                                            text = span.text,
                                            confidence = span.confidence,
                                            quad = subQuad,
                                        ),
                                    )
                                }
                            } else {
                                textBoxes.add(
                                    OcrTextBox(
                                        text = decoded.text,
                                        confidence = decoded.confidence,
                                        quad = quad,
                                    ),
                                )
                            }
                        }
                    }
                }
            } finally {
                for (crop in crops) {
                    if (!crop.isRecycled) {
                        crop.recycle()
                    }
                }
            }

            batchStart = batchEnd
        }

        return textBoxes
    }

    companion object {
        private const val CHARACTER_METADATA_KEY = "character"
        private const val MAX_INTRA_OP_THREADS = 4
        private const val REC_BATCH_SIZE = 6
        private const val MIN_TEXT_SCORE = 0.45f
    }
}
