package com.kcalio.app.data.ocr

import com.kcalio.app.BuildConfig
import com.kcalio.app.data.ai.createNoRedirectOkHttpEngine
import com.kcalio.app.domain.model.OcrModelState
import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpHeaders
import io.ktor.http.Url
import io.ktor.http.contentLength
import io.ktor.http.isSuccess
import io.ktor.utils.io.cancel
import io.ktor.utils.io.readAvailable
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.URI
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class OcrModelFiles(
    val detModelFile: File,
    val recModelFile: File,
)

data class OcrModelArtifactSpec(
    val id: String,
    val fileName: String,
    val primaryUrl: String,
    val fallbackUrl: String?,
    val expectedSha256: String,
    val expectedBytes: Long,
    val maxBytes: Long,
)

interface OcrModelManager : AutoCloseable {
    val state: StateFlow<OcrModelState>
    suspend fun downloadModelPack()
    fun cancelDownload()
    suspend fun deleteModelPack()
    fun getInstalledModelFiles(): OcrModelFiles?
    fun refreshState()
    override fun close() {}
}

class AndroidOcrModelManager private constructor(
    private val filesDir: File,
    engine: HttpClientEngine,
    private val ioDispatcher: CoroutineDispatcher,
    private val detSpec: OcrModelArtifactSpec,
    private val recSpec: OcrModelArtifactSpec,
    private val onModelsChanged: () -> Unit,
    @Suppress("UNUSED_PARAMETER") marker: Unit,
) : OcrModelManager {

    constructor(
        filesDir: File,
        engine: HttpClientEngine = createNoRedirectOkHttpEngine(allowQueryParameters = true),
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
        onModelsChanged: () -> Unit = {},
    ) : this(
        filesDir = filesDir,
        engine = engine,
        ioDispatcher = ioDispatcher,
        detSpec = DEFAULT_DET_SPEC,
        recSpec = DEFAULT_REC_SPEC,
        onModelsChanged = onModelsChanged,
        marker = Unit,
    )

    internal constructor(
        filesDir: File,
        engine: HttpClientEngine = createNoRedirectOkHttpEngine(allowQueryParameters = true),
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
        detSpec: OcrModelArtifactSpec = DEFAULT_DET_SPEC,
        recSpec: OcrModelArtifactSpec = DEFAULT_REC_SPEC,
        onModelsChanged: () -> Unit = {},
    ) : this(
        filesDir = filesDir,
        engine = engine,
        ioDispatcher = ioDispatcher,
        detSpec = detSpec,
        recSpec = recSpec,
        onModelsChanged = onModelsChanged,
        marker = Unit,
    )

    private val client = HttpClient(engine) {
        expectSuccess = false
        followRedirects = false
        install(HttpTimeout) {
            connectTimeoutMillis = CONNECT_TIMEOUT_MS
            requestTimeoutMillis = REQUEST_TIMEOUT_MS
            socketTimeoutMillis = SOCKET_TIMEOUT_MS
        }
    }

    private val operationMutex = Mutex()
    private val downloadControlLock = Any()
    private val isDownloading = AtomicBoolean(false)
    private val cancelRequested = AtomicBoolean(false)

    @Volatile
    private var activeDownloadJob: Job? = null

    private val _state = MutableStateFlow<OcrModelState>(OcrModelState.NotDownloaded)
    override val state: StateFlow<OcrModelState> = _state.asStateFlow()

    init {
        cleanupOrphanedFiles()
        cleanupLegacyTesseractArtifacts()
        refreshStateInternal()
    }

    override fun getInstalledModelFiles(): OcrModelFiles? {
        val detFile = targetFile(detSpec)
        val recFile = targetFile(recSpec)
        return if (isValidInstalledFile(detFile, detSpec) && isValidInstalledFile(recFile, recSpec)) {
            OcrModelFiles(detModelFile = detFile, recModelFile = recFile)
        } else {
            null
        }
    }

    override fun refreshState() {
        if (!isDownloading.get()) {
            cleanupOrphanedFiles()
            cleanupLegacyTesseractArtifacts()
            refreshStateInternal()
        }
    }

    override suspend fun downloadModelPack() {
        val started = synchronized(downloadControlLock) {
            if (!isDownloading.compareAndSet(false, true)) {
                false
            } else {
                cancelRequested.set(false)
                true
            }
        }
        if (!started) {
            return
        }

        try {
            withContext(ioDispatcher) {
                val downloadJob = currentCoroutineContext()[Job]
                synchronized(downloadControlLock) {
                    activeDownloadJob = downloadJob
                    if (cancelRequested.get()) {
                        downloadJob?.cancel()
                    }
                }
                try {
                    if (cancelRequested.get()) {
                        throw CancellationException("OCR model pack download cancelled.")
                    }
                    operationMutex.withLock {
                        if (cancelRequested.get()) {
                            throw CancellationException("OCR model pack download cancelled.")
                        }
                        val modelDir = modelDir()
                        if (!modelDir.exists() && !modelDir.mkdirs() && !modelDir.isDirectory) {
                            _state.value = OcrModelState.Error("Unable to create OCR model directory.")
                            return@withLock
                        }

                        val detTemp = tempFile(detSpec)
                        val recTemp = tempFile(recSpec)
                        deleteQuietly(detTemp)
                        deleteQuietly(recTemp)

                        val expectedTotalBytes = (detSpec.expectedBytes + recSpec.expectedBytes)
                            .takeIf { it > 0L }

                        _state.value = OcrModelState.Downloading(
                            progressFraction = 0f,
                            bytesRead = 0L,
                            totalBytes = expectedTotalBytes,
                        )

                        try {
                            val detBytes = downloadArtifactWithFallback(
                                spec = detSpec,
                                tempDestination = detTemp,
                                priorBytesCompleted = 0L,
                                combinedExpectedTotal = expectedTotalBytes,
                            )

                            val recBytes = downloadArtifactWithFallback(
                                spec = recSpec,
                                tempDestination = recTemp,
                                priorBytesCompleted = detBytes,
                                combinedExpectedTotal = expectedTotalBytes,
                            )

                            if (cancelRequested.get()) {
                                throw CancellationException("OCR model pack download cancelled.")
                            }

                            val detTarget = targetFile(detSpec)
                            val recTarget = targetFile(recSpec)
                            moveAtomically(detTemp, detTarget)
                            try {
                                moveAtomically(recTemp, recTarget)
                            } catch (e: IOException) {
                                deleteQuietly(detTarget)
                                throw e
                            }

                            cleanupLegacyTesseractArtifacts()
                            onModelsChanged()
                            _state.value = OcrModelState.Ready(detBytes + recBytes)
                        } catch (e: CancellationException) {
                            deleteQuietly(detTemp)
                            deleteQuietly(recTemp)
                            refreshStateInternal()
                            throw e
                        } catch (e: ModelValidationException) {
                            deleteQuietly(detTemp)
                            deleteQuietly(recTemp)
                            _state.value = OcrModelState.Error(
                                e.message ?: "OCR model verification failed.",
                            )
                        } catch (e: IOException) {
                            deleteQuietly(detTemp)
                            deleteQuietly(recTemp)
                            _state.value = OcrModelState.Error(
                                e.message?.takeIf { it.isNotBlank() }
                                    ?: "Network or storage error while downloading OCR model pack.",
                            )
                        } catch (e: Exception) {
                            deleteQuietly(detTemp)
                            deleteQuietly(recTemp)
                            _state.value = OcrModelState.Error(
                                e.message?.takeIf { it.isNotBlank() }
                                    ?: "Failed to download OCR model pack.",
                            )
                        }
                    }
                } finally {
                    synchronized(downloadControlLock) {
                        if (activeDownloadJob === downloadJob) {
                            activeDownloadJob = null
                        }
                    }
                }
            }
        } finally {
            synchronized(downloadControlLock) {
                isDownloading.set(false)
            }
        }
    }

    private suspend fun downloadArtifactWithFallback(
        spec: OcrModelArtifactSpec,
        tempDestination: File,
        priorBytesCompleted: Long,
        combinedExpectedTotal: Long?,
    ): Long {
        val candidateUrls = listOfNotNull(
            spec.primaryUrl.takeIf { it.isNotBlank() },
            spec.fallbackUrl?.takeIf { it.isNotBlank() && it != spec.primaryUrl },
        )
        var lastError: Throwable? = null
        for ((index, url) in candidateUrls.withIndex()) {
            deleteQuietly(tempDestination)
            try {
                return downloadSingleArtifact(
                    initialUrl = url,
                    spec = spec,
                    tempDestination = tempDestination,
                    priorBytesCompleted = priorBytesCompleted,
                    combinedExpectedTotal = combinedExpectedTotal,
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                lastError = t
                deleteQuietly(tempDestination)
                if (index == candidateUrls.lastIndex) {
                    throw t
                }
            }
        }
        throw lastError ?: IOException("No download URL configured for ${spec.fileName}.")
    }

    private suspend fun downloadSingleArtifact(
        initialUrl: String,
        spec: OcrModelArtifactSpec,
        tempDestination: File,
        priorBytesCompleted: Long,
        combinedExpectedTotal: Long?,
    ): Long {
        var currentUrl = initialUrl
        var hops = 0

        while (true) {
            if (!isAllowedDownloadUrl(currentUrl)) {
                throw ModelValidationException("Blocked disallowed OCR download URL.")
            }

            var nextRedirectUrl: String? = null
            var downloadedBytes = -1L

            client.prepareGet(currentUrl) {
                header(HttpHeaders.UserAgent, userAgent())
            }.execute { response ->
                val statusCode = response.status.value
                if (statusCode in REDIRECT_STATUS_CODES) {
                    response.bodyAsChannel().cancel()
                    if (hops >= MAX_REDIRECT_HOPS) {
                        throw ModelValidationException("Too many redirects while downloading OCR model.")
                    }
                    val location = response.headers[HttpHeaders.Location]?.trim()
                    if (location.isNullOrEmpty()) {
                        throw IOException("OCR model download redirect missing Location header.")
                    }
                    nextRedirectUrl = resolveRedirectUrl(currentUrl, location)
                    return@execute
                }

                if (!response.status.isSuccess()) {
                    throw IOException("Model download failed (HTTP $statusCode).")
                }

                val declaredLength = response.contentLength()?.takeIf { it > 0L }
                if (declaredLength != null && declaredLength > spec.maxBytes) {
                    response.bodyAsChannel().cancel()
                    throw ModelValidationException("Model file exceeds maximum allowed size.")
                }

                val channel = response.bodyAsChannel()
                val digest = MessageDigest.getInstance("SHA-256")
                val buffer = ByteArray(DOWNLOAD_BUFFER_BYTES)
                var bytesReadArtifact = 0L

                FileOutputStream(tempDestination).use { output ->
                    while (true) {
                        val read = channel.readAvailable(buffer, 0, buffer.size)
                        if (read == -1) break
                        if (read == 0) continue

                        if (bytesReadArtifact + read > spec.maxBytes) {
                            channel.cancel()
                            throw ModelValidationException("Model file exceeds maximum allowed size.")
                        }

                        output.write(buffer, 0, read)
                        digest.update(buffer, 0, read)
                        bytesReadArtifact += read

                        val totalRead = priorBytesCompleted + bytesReadArtifact
                        val progress = if (combinedExpectedTotal != null && combinedExpectedTotal > 0L) {
                            (totalRead.toFloat() / combinedExpectedTotal.toFloat()).coerceIn(0f, 1f)
                        } else {
                            0f
                        }
                        _state.value = OcrModelState.Downloading(
                            progressFraction = progress,
                            bytesRead = totalRead,
                            totalBytes = combinedExpectedTotal,
                        )
                    }
                    output.fd.sync()
                }

                channel.closedCause?.let { cause ->
                    var unwrapped: Throwable = cause
                    while (unwrapped is CancellationException) {
                        unwrapped = unwrapped.cause ?: break
                    }
                    if (unwrapped is IOException) {
                        throw unwrapped
                    }
                    throw cause
                }

                if (bytesReadArtifact <= 0L) {
                    throw ModelValidationException("Downloaded OCR model is empty.")
                }

                val actualSha256 = digest.digest().toHexStringLower()
                if (!actualSha256.equals(spec.expectedSha256, ignoreCase = true)) {
                    throw ModelValidationException("Downloaded OCR model checksum verification failed.")
                }

                downloadedBytes = bytesReadArtifact
            }

            if (nextRedirectUrl != null) {
                currentUrl = nextRedirectUrl
                hops++
                continue
            }

            if (downloadedBytes > 0L) {
                return downloadedBytes
            }
            throw IOException("Unexpected empty response while downloading ${spec.fileName}.")
        }
    }

    override fun cancelDownload() {
        synchronized(downloadControlLock) {
            if (isDownloading.get()) {
                cancelRequested.set(true)
                activeDownloadJob?.cancel()
            }
        }
    }

    override suspend fun deleteModelPack() {
        cancelDownload()
        withContext(ioDispatcher) {
            operationMutex.withLock {
                deleteQuietly(tempFile(detSpec))
                deleteQuietly(tempFile(recSpec))
                deleteQuietly(targetFile(detSpec))
                deleteQuietly(targetFile(recSpec))
                cleanupLegacyTesseractArtifacts()
                onModelsChanged()
                _state.value = OcrModelState.NotDownloaded
            }
        }
    }

    override fun close() {
        cancelDownload()
        try {
            client.close()
        } catch (_: Exception) {
        }
    }

    private fun refreshStateInternal() {
        val detFile = targetFile(detSpec)
        val recFile = targetFile(recSpec)
        _state.value = if (isValidInstalledFile(detFile, detSpec) && isValidInstalledFile(recFile, recSpec)) {
            OcrModelState.Ready(detFile.length() + recFile.length())
        } else {
            OcrModelState.NotDownloaded
        }
    }

    private fun isValidInstalledFile(file: File, spec: OcrModelArtifactSpec): Boolean {
        return file.isFile && file.length() in 1L..spec.maxBytes
    }

    private fun cleanupOrphanedFiles() {
        deleteQuietly(tempFile(detSpec))
        deleteQuietly(tempFile(recSpec))
    }

    private fun cleanupLegacyTesseractArtifacts() {
        val legacyDir = File(filesDir, LEGACY_TESSDATA_DIR_NAME)
        if (!legacyDir.exists()) return
        deleteQuietly(File(legacyDir, LEGACY_TESSDATA_FILE_NAME))
        deleteQuietly(File(legacyDir, LEGACY_TESSDATA_TEMP_NAME))
        if (legacyDir.isDirectory && legacyDir.list().isNullOrEmpty()) {
            legacyDir.delete()
        }
    }

    private fun modelDir(): File = File(File(filesDir, OCR_MODELS_ROOT_DIR_NAME), MODEL_PACK_SUBDIR_NAME)

    private fun targetFile(spec: OcrModelArtifactSpec): File = File(modelDir(), spec.fileName)

    private fun tempFile(spec: OcrModelArtifactSpec): File = File(modelDir(), "${spec.fileName}.tmp")

    private fun deleteQuietly(file: File) {
        if (file.exists()) {
            file.delete()
        }
    }

    private fun moveAtomically(source: File, destination: File) {
        try {
            Files.move(
                source.toPath(),
                destination.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING,
            )
        } catch (_: IOException) {
            try {
                Files.move(
                    source.toPath(),
                    destination.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                )
            } catch (e: IOException) {
                if (destination.exists() && !destination.delete()) {
                    throw IOException("Failed to replace existing OCR model file.", e)
                }
                if (!source.renameTo(destination)) {
                    throw IOException("Failed to finalize OCR model file.", e)
                }
            }
        }
    }

    private fun ByteArray.toHexStringLower(): String = buildString(size * 2) {
        for (byte in this@toHexStringLower) {
            val unsigned = byte.toInt() and 0xFF
            append(HEX_DIGITS[unsigned ushr 4])
            append(HEX_DIGITS[unsigned and 0x0F])
        }
    }

    private class ModelValidationException(message: String) : Exception(message)

    companion object {
        internal const val OCR_MODELS_ROOT_DIR_NAME = "ocr_models"
        internal const val MODEL_PACK_SUBDIR_NAME = "ppocr_v5_latin"

        internal const val LEGACY_TESSDATA_DIR_NAME = "tessdata"
        internal const val LEGACY_TESSDATA_FILE_NAME = "eng.traineddata"
        internal const val LEGACY_TESSDATA_TEMP_NAME = "eng.traineddata.tmp"

        const val DET_MODEL_FILE_NAME = "ch_PP-OCRv5_det_mobile.onnx"
        const val DET_MODEL_PRIMARY_URL =
            "https://www.modelscope.cn/models/RapidAI/RapidOCR/resolve/v3.10.0/onnx/PP-OCRv5/det/ch_PP-OCRv5_det_mobile.onnx"
        const val DET_MODEL_FALLBACK_URL =
            "https://huggingface.co/m92/rapidocr-pp-ocrv5-mobile-onnx/resolve/0983e1d52b02a0cd589857de12ef12062c1de77c/ch_PP-OCRv5_det_mobile.onnx"
        const val DET_MODEL_SHA256 =
            "4d97c44a20d30a81aad087d6a396b08f786c4635742afc391f6621f5c6ae78ae"
        const val DET_MODEL_EXPECTED_BYTES = 4_819_576L
        const val MAX_DET_MODEL_BYTES = 10_000_000L

        const val REC_MODEL_FILE_NAME = "latin_PP-OCRv5_rec_mobile.onnx"
        const val REC_MODEL_PRIMARY_URL =
            "https://www.modelscope.cn/models/RapidAI/RapidOCR/resolve/v3.10.0/onnx/PP-OCRv5/rec/latin_PP-OCRv5_rec_mobile.onnx"
        const val REC_MODEL_FALLBACK_URL =
            "https://huggingface.co/m92/rapidocr-pp-ocrv5-mobile-onnx/resolve/0983e1d52b02a0cd589857de12ef12062c1de77c/latin_PP-OCRv5_rec_mobile.onnx"
        const val REC_MODEL_SHA256 =
            "b20bd37c168a570f583afbc8cd7925603890efbcdc000a59e22c269d160b5f5a"
        const val REC_MODEL_EXPECTED_BYTES = 7_904_513L
        const val MAX_REC_MODEL_BYTES = 15_000_000L

        const val COMBINED_EXPECTED_BYTES = DET_MODEL_EXPECTED_BYTES + REC_MODEL_EXPECTED_BYTES
        internal const val MAX_REDIRECT_HOPS = 2

        val DEFAULT_DET_SPEC = OcrModelArtifactSpec(
            id = "det",
            fileName = DET_MODEL_FILE_NAME,
            primaryUrl = DET_MODEL_PRIMARY_URL,
            fallbackUrl = DET_MODEL_FALLBACK_URL,
            expectedSha256 = DET_MODEL_SHA256,
            expectedBytes = DET_MODEL_EXPECTED_BYTES,
            maxBytes = MAX_DET_MODEL_BYTES,
        )

        val DEFAULT_REC_SPEC = OcrModelArtifactSpec(
            id = "rec",
            fileName = REC_MODEL_FILE_NAME,
            primaryUrl = REC_MODEL_PRIMARY_URL,
            fallbackUrl = REC_MODEL_FALLBACK_URL,
            expectedSha256 = REC_MODEL_SHA256,
            expectedBytes = REC_MODEL_EXPECTED_BYTES,
            maxBytes = MAX_REC_MODEL_BYTES,
        )

        private val REDIRECT_STATUS_CODES = setOf(301, 302, 303, 307, 308)
        private val ALLOWED_EXACT_HOSTS = setOf(
            "www.modelscope.cn",
            "modelscope.cn",
            "huggingface.co",
        )
        private val ALLOWED_HOST_SUFFIXES = listOf(
            ".modelscope.cn",
            ".huggingface.co",
            ".hf.co",
        )

        internal fun isAllowedDownloadUrl(rawUrl: String): Boolean {
            val trimmed = rawUrl.trim()
            if (trimmed.isEmpty() || trimmed.contains('#')) return false
            val parsed = runCatching { Url(trimmed) }.getOrNull() ?: return false
            if (!parsed.protocol.name.equals("https", ignoreCase = true)) return false
            if (parsed.user != null || parsed.password != null) return false
            if (parsed.fragment.isNotEmpty()) return false
            val host = parsed.host.lowercase(Locale.ROOT).trimEnd('.')
            if (host.isEmpty()) return false
            return host in ALLOWED_EXACT_HOSTS ||
                ALLOWED_HOST_SUFFIXES.any { suffix -> host.endsWith(suffix) && host.length > suffix.length }
        }

        internal fun userAgent(): String =
            "Kcalio/${BuildConfig.VERSION_NAME} (https://github.com/VGITA777/Kcalio)"

        internal fun resolveRedirectUrl(currentUrl: String, location: String): String {
            return runCatching {
                URI(currentUrl).resolve(location).toString()
            }.getOrDefault(location)
        }

        private const val CONNECT_TIMEOUT_MS = 15_000L
        private const val REQUEST_TIMEOUT_MS = 180_000L
        private const val SOCKET_TIMEOUT_MS = 30_000L
        private const val DOWNLOAD_BUFFER_BYTES = 8192
        private val HEX_DIGITS = charArrayOf(
            '0', '1', '2', '3', '4', '5', '6', '7',
            '8', '9', 'a', 'b', 'c', 'd', 'e', 'f',
        )
    }
}
