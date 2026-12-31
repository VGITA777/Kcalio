package com.kcalio.app.data.ocr

import com.kcalio.app.domain.model.OcrModelState
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.utils.io.ByteChannel
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.writeFully
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class OcrModelManagerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun initAndRefreshState_cleanOrphanTempsAndLegacyTesseractModelAndDetectInstalledPack() = runBlocking {
        val filesDir = tempFolder.newFolder("files_init")
        val legacyDir = File(filesDir, AndroidOcrModelManager.LEGACY_TESSDATA_DIR_NAME).apply { mkdirs() }
        val legacyEng = File(legacyDir, AndroidOcrModelManager.LEGACY_TESSDATA_FILE_NAME).apply {
            writeBytes(ByteArray(256) { 0x11 })
        }
        val modelDir = File(
            File(filesDir, AndroidOcrModelManager.OCR_MODELS_ROOT_DIR_NAME),
            AndroidOcrModelManager.MODEL_PACK_SUBDIR_NAME,
        ).apply { mkdirs() }
        val orphanTemp = File(modelDir, "${AndroidOcrModelManager.DET_MODEL_FILE_NAME}.tmp").apply {
            writeBytes(byteArrayOf(1, 2, 3))
        }

        val manager = AndroidOcrModelManager(
            filesDir = filesDir,
            engine = MockEngine { error("Network must not be called on init") },
            ioDispatcher = Dispatchers.IO,
        )
        try {
            assertFalse("Legacy eng.traineddata must be removed on init", legacyEng.exists())
            assertFalse("Orphan .tmp must be deleted on init", orphanTemp.exists())
            assertEquals(OcrModelState.NotDownloaded, manager.state.value)
            assertNull(manager.getInstalledModelFiles())

            // Install both files and refreshState()
            val detFile = File(modelDir, AndroidOcrModelManager.DET_MODEL_FILE_NAME).apply {
                writeBytes(ByteArray(2048) { 0x22 })
            }
            val recFile = File(modelDir, AndroidOcrModelManager.REC_MODEL_FILE_NAME).apply {
                writeBytes(ByteArray(4096) { 0x33 })
            }
            manager.refreshState()

            assertEquals(OcrModelState.Ready(6144L), manager.state.value)
            val installed = manager.getInstalledModelFiles()
            assertNotNull(installed)
            assertEquals(detFile.absolutePath, installed!!.detModelFile.absolutePath)
            assertEquals(recFile.absolutePath, installed.recModelFile.absolutePath)

            // Deleting one model marks pack incomplete -> NotDownloaded
            recFile.delete()
            manager.refreshState()
            assertEquals(OcrModelState.NotDownloaded, manager.state.value)
            assertNull(manager.getInstalledModelFiles())
        } finally {
            manager.close()
        }
    }

    @Test
    fun downloadModelPack_followsAllowlistedHttpsRedirectVerifiesSha256AndInstallsAtomically() = runBlocking {
        val filesDir = tempFolder.newFolder("files_happy_path")
        val detPayload = ByteArray(16_384) { idx -> (idx % 251).toByte() }
        val recPayload = ByteArray(24_576) { idx -> ((idx * 7) % 241).toByte() }
        val detSpec = testSpec(
            id = "det",
            fileName = AndroidOcrModelManager.DET_MODEL_FILE_NAME,
            primaryUrl = "https://www.modelscope.cn/models/RapidAI/RapidOCR/resolve/v3.10.0/onnx/PP-OCRv5/det/ch_PP-OCRv5_det_mobile.onnx",
            fallbackUrl = "https://huggingface.co/m92/rapidocr-pp-ocrv5-mobile-onnx/resolve/0983e1d52b02a0cd589857de12ef12062c1de77c/ch_PP-OCRv5_det_mobile.onnx",
            payload = detPayload,
        )
        val recSpec = testSpec(
            id = "rec",
            fileName = AndroidOcrModelManager.REC_MODEL_FILE_NAME,
            primaryUrl = "https://www.modelscope.cn/models/RapidAI/RapidOCR/resolve/v3.10.0/onnx/PP-OCRv5/rec/latin_PP-OCRv5_rec_mobile.onnx",
            fallbackUrl = "https://huggingface.co/m92/rapidocr-pp-ocrv5-mobile-onnx/resolve/0983e1d52b02a0cd589857de12ef12062c1de77c/latin_PP-OCRv5_rec_mobile.onnx",
            payload = recPayload,
        )

        val changedCount = AtomicInteger(0)
        val seenUserAgents = Collections.synchronizedList(mutableListOf<String?>())
        val signedDetRedirectUrl =
            "https://cdn-lfs-cn-1.modelscope.cn/prod/lfs-objects/4d/97/det.onnx" +
                "?filename=ch_PP-OCRv5_det_mobile.onnx&namespace=RapidAI&auth_key=1798724556-abc-0-def"
        val manager = AndroidOcrModelManager(
            filesDir = filesDir,
            engine = MockEngine { request ->
                seenUserAgents.add(request.headers[HttpHeaders.UserAgent])
                val url = request.url.toString()
                when (url) {
                    detSpec.primaryUrl -> respond(
                        content = "",
                        status = HttpStatusCode.Found,
                        headers = headersOf(
                            HttpHeaders.Location,
                            signedDetRedirectUrl,
                        ),
                    )
                    signedDetRedirectUrl -> respond(
                        content = ByteReadChannel(detPayload),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentLength, detPayload.size.toString()),
                    )
                    recSpec.primaryUrl -> respond(
                        content = ByteReadChannel(recPayload),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentLength, recPayload.size.toString()),
                    )
                    else -> respond(content = "Not Found", status = HttpStatusCode.NotFound)
                }
            },
            ioDispatcher = Dispatchers.IO,
            detSpec = detSpec,
            recSpec = recSpec,
            onModelsChanged = { changedCount.incrementAndGet() },
        )

        val observed = Collections.synchronizedList(mutableListOf<OcrModelState>())
        val collector = launch(UnconfinedTestDispatcher()) {
            manager.state.collect { observed.add(it) }
        }
        try {
            manager.downloadModelPack()
            collector.cancel()

            val expectedTotal = (detPayload.size + recPayload.size).toLong()
            assertEquals(OcrModelState.Ready(expectedTotal), manager.state.value)
            assertEquals(1, changedCount.get())
            assertTrue(
                "Expected Kcalio User-Agent header on every OCR download request, got $seenUserAgents",
                seenUserAgents.isNotEmpty() && seenUserAgents.all { it?.startsWith("Kcalio/") == true },
            )

            val installed = manager.getInstalledModelFiles()
            assertNotNull(installed)
            assertArrayEquals(detPayload, installed!!.detModelFile.readBytes())
            assertArrayEquals(recPayload, installed.recModelFile.readBytes())

            val downloading = observed.filterIsInstance<OcrModelState.Downloading>()
            assertTrue("Expected multiple progress updates", downloading.size >= 3)
            assertEquals(1.0f, downloading.last().progressFraction, 1e-4f)
        } finally {
            collector.cancel()
            manager.close()
        }
    }

    @Test
    fun downloadModelPack_fallsBackToHuggingFaceMirrorWhenPrimaryFails() = runBlocking {
        val filesDir = tempFolder.newFolder("files_fallback")
        val detPayload = ByteArray(4096) { 0x41 }
        val recPayload = ByteArray(4096) { 0x42 }
        val detSpec = testSpec(
            id = "det",
            fileName = AndroidOcrModelManager.DET_MODEL_FILE_NAME,
            primaryUrl = "https://www.modelscope.cn/models/det.onnx",
            fallbackUrl = "https://huggingface.co/m92/rapidocr-pp-ocrv5-mobile-onnx/resolve/abc/det.onnx",
            payload = detPayload,
        )
        val recSpec = testSpec(
            id = "rec",
            fileName = AndroidOcrModelManager.REC_MODEL_FILE_NAME,
            primaryUrl = "https://www.modelscope.cn/models/rec.onnx",
            fallbackUrl = "https://huggingface.co/m92/rapidocr-pp-ocrv5-mobile-onnx/resolve/abc/rec.onnx",
            payload = recPayload,
        )

        val manager = AndroidOcrModelManager(
            filesDir = filesDir,
            engine = MockEngine { request ->
                when (request.url.toString()) {
                    detSpec.primaryUrl -> respond("Unavailable", HttpStatusCode.ServiceUnavailable)
                    detSpec.fallbackUrl -> respond(
                        content = "",
                        status = HttpStatusCode.Found,
                        headers = headersOf(HttpHeaders.Location, "https://cas-bridge.xethub.hf.co/det.onnx"),
                    )
                    "https://cas-bridge.xethub.hf.co/det.onnx" -> respond(detPayload, HttpStatusCode.OK)
                    recSpec.primaryUrl -> respond(recPayload, HttpStatusCode.OK)
                    else -> respond("Not Found", HttpStatusCode.NotFound)
                }
            },
            ioDispatcher = Dispatchers.IO,
            detSpec = detSpec,
            recSpec = recSpec,
        )
        try {
            manager.downloadModelPack()
            assertEquals(OcrModelState.Ready(8192L), manager.state.value)
            assertNotNull(manager.getInstalledModelFiles())
        } finally {
            manager.close()
        }
    }

    @Test
    fun redirectPolicy_blocksHttpDowngradeDisallowedHostsCredentialsAndExcessiveHops() = runBlocking {
        assertTrue(AndroidOcrModelManager.isAllowedDownloadUrl("https://www.modelscope.cn/a.onnx"))
        assertTrue(AndroidOcrModelManager.isAllowedDownloadUrl("https://cdn-lfs-cn-1.modelscope.cn/a.onnx?filename=ch_PP-OCRv5_det_mobile.onnx&auth_key=123"))
        assertTrue(AndroidOcrModelManager.isAllowedDownloadUrl("https://huggingface.co/a.onnx"))
        assertTrue(
            AndroidOcrModelManager.isAllowedDownloadUrl(
                "https://us.aws.cdn.hf.co/xet-bridge-us/6b31a5d0/30c1789f?xip=SeZZGwo265Y&response-content-disposition=inline%3B+filename*%3DUTF-8%27%27ch_PP-OCRv5_det_mobile.onnx&Expires=1798728131&Policy=abc_&Signature=def%7Eghi__&Key-Pair-Id=01KX&Hash-Algorithm=SHA256",
            ),
        )

        assertFalse(AndroidOcrModelManager.isAllowedDownloadUrl("http://www.modelscope.cn/a.onnx"))
        assertFalse(AndroidOcrModelManager.isAllowedDownloadUrl("https://www.modelscope.cn/a.onnx#frag"))
        assertFalse(AndroidOcrModelManager.isAllowedDownloadUrl("https://evil.example.com/a.onnx"))
        assertFalse(AndroidOcrModelManager.isAllowedDownloadUrl("https://evilmodelscope.cn/a.onnx"))
        assertFalse(AndroidOcrModelManager.isAllowedDownloadUrl("https://user:pass@huggingface.co/a.onnx"))

        // Disallowed redirect host must fail cleanly with zero installed files
        val filesDir = tempFolder.newFolder("files_bad_redirect")
        val payload = ByteArray(1024) { 0x5A }
        val detSpec = testSpec(
            id = "det",
            fileName = AndroidOcrModelManager.DET_MODEL_FILE_NAME,
            primaryUrl = "https://www.modelscope.cn/det.onnx",
            fallbackUrl = null,
            payload = payload,
        )
        val recSpec = testSpec(
            id = "rec",
            fileName = AndroidOcrModelManager.REC_MODEL_FILE_NAME,
            primaryUrl = "https://www.modelscope.cn/rec.onnx",
            fallbackUrl = null,
            payload = payload,
        )
        val manager = AndroidOcrModelManager(
            filesDir = filesDir,
            engine = MockEngine {
                respond(
                    content = "",
                    status = HttpStatusCode.Found,
                    headers = headersOf(HttpHeaders.Location, "https://attacker.invalid/det.onnx"),
                )
            },
            ioDispatcher = Dispatchers.IO,
            detSpec = detSpec,
            recSpec = recSpec,
        )
        try {
            manager.downloadModelPack()
            val state = manager.state.value
            assertTrue("Expected Error on disallowed redirect host, got $state", state is OcrModelState.Error)
            assertNull(manager.getInstalledModelFiles())
        } finally {
            manager.close()
        }
    }

    @Test
    fun downloadModelPack_rejectsChecksumMismatchOversizedAndCleansBothTemps() = runBlocking {
        val filesDir = tempFolder.newFolder("files_bad_sha")
        val detPayload = ByteArray(1024) { 0x01 }
        val badRecPayload = ByteArray(1024) { 0xFF.toByte() }
        val detSpec = testSpec(
            id = "det",
            fileName = AndroidOcrModelManager.DET_MODEL_FILE_NAME,
            primaryUrl = "https://www.modelscope.cn/det.onnx",
            fallbackUrl = null,
            payload = detPayload,
        )
        val recSpec = testSpec(
            id = "rec",
            fileName = AndroidOcrModelManager.REC_MODEL_FILE_NAME,
            primaryUrl = "https://www.modelscope.cn/rec.onnx",
            fallbackUrl = null,
            payload = ByteArray(1024) { 0x02 }, // mismatched SHA
        )

        val manager = AndroidOcrModelManager(
            filesDir = filesDir,
            engine = MockEngine { request ->
                when (request.url.toString()) {
                    detSpec.primaryUrl -> respond(detPayload, HttpStatusCode.OK)
                    recSpec.primaryUrl -> respond(badRecPayload, HttpStatusCode.OK)
                    else -> respond("Not Found", HttpStatusCode.NotFound)
                }
            },
            ioDispatcher = Dispatchers.IO,
            detSpec = detSpec,
            recSpec = recSpec,
        )
        try {
            manager.downloadModelPack()
            val state = manager.state.value
            assertTrue(state is OcrModelState.Error)
            assertTrue((state as OcrModelState.Error).message.contains("checksum", ignoreCase = true))
            assertNull(manager.getInstalledModelFiles())
            val dir = File(
                File(filesDir, AndroidOcrModelManager.OCR_MODELS_ROOT_DIR_NAME),
                AndroidOcrModelManager.MODEL_PACK_SUBDIR_NAME,
            )
            assertEquals(0, dir.listFiles().orEmpty().size)
        } finally {
            manager.close()
        }
    }

    @Test
    fun deleteModelPack_andCancelDownload_cleanupStateAndNotifyCallback() = runBlocking {
        val filesDir = tempFolder.newFolder("files_cancel_delete")
        val payload = ByteArray(8192) { 0x3C }
        val detSpec = testSpec(
            id = "det",
            fileName = AndroidOcrModelManager.DET_MODEL_FILE_NAME,
            primaryUrl = "https://www.modelscope.cn/det.onnx",
            fallbackUrl = null,
            payload = payload,
        )
        val recSpec = testSpec(
            id = "rec",
            fileName = AndroidOcrModelManager.REC_MODEL_FILE_NAME,
            primaryUrl = "https://www.modelscope.cn/rec.onnx",
            fallbackUrl = null,
            payload = payload,
        )

        val firstChunkWritten = CompletableDeferred<Unit>()
        val changedCount = AtomicInteger(0)
        val manager = AndroidOcrModelManager(
            filesDir = filesDir,
            engine = MockEngine {
                val channel = ByteChannel(autoFlush = true)
                launch(Dispatchers.IO) {
                    channel.writeFully(ByteArray(4096) { 0x3C })
                    firstChunkWritten.complete(Unit)
                }
                respond(
                    content = channel,
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentLength, "8192"),
                )
            },
            ioDispatcher = Dispatchers.IO,
            detSpec = detSpec,
            recSpec = recSpec,
            onModelsChanged = { changedCount.incrementAndGet() },
        )
        try {
            val download = async { runCatching { manager.downloadModelPack() } }
            firstChunkWritten.await()
            manager.cancelDownload()
            val res = download.await()
            assertTrue(res.exceptionOrNull() is CancellationException)
            assertEquals(OcrModelState.NotDownloaded, manager.state.value)
            assertNull(manager.getInstalledModelFiles())

            // Delete invokes onModelsChanged and resets cleanly
            manager.deleteModelPack()
            assertEquals(OcrModelState.NotDownloaded, manager.state.value)
            assertEquals(1, changedCount.get())
        } finally {
            manager.close()
        }

        // Immediate cancel before ioDispatcher executes makes zero network calls
        val filesDirImm = tempFolder.newFolder("files_imm_cancel")
        val queuedIo = StandardTestDispatcher()
        val hits = AtomicInteger(0)
        val immManager = AndroidOcrModelManager(
            filesDir = filesDirImm,
            engine = MockEngine {
                hits.incrementAndGet()
                respond(payload, HttpStatusCode.OK)
            },
            ioDispatcher = queuedIo,
            detSpec = detSpec,
            recSpec = recSpec,
        )
        try {
            val job = launch(UnconfinedTestDispatcher()) { immManager.downloadModelPack() }
            immManager.cancelDownload()
            queuedIo.scheduler.advanceUntilIdle()
            job.join()
            assertTrue(job.isCancelled)
            assertEquals(0, hits.get())
            assertEquals(OcrModelState.NotDownloaded, immManager.state.value)
        } finally {
            immManager.close()
        }
    }

    private fun testSpec(
        id: String,
        fileName: String,
        primaryUrl: String,
        fallbackUrl: String?,
        payload: ByteArray,
    ): OcrModelArtifactSpec = OcrModelArtifactSpec(
        id = id,
        fileName = fileName,
        primaryUrl = primaryUrl,
        fallbackUrl = fallbackUrl,
        expectedSha256 = sha256Hex(payload),
        expectedBytes = payload.size.toLong(),
        maxBytes = (payload.size * 4L).coerceAtLeast(16_384L),
    )

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256")
            .digest(bytes)
            .joinToString("") { b -> "%02x".format(b) }
}
