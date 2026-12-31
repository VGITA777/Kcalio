package com.kcalio.app.data.ai

import com.kcalio.app.domain.model.AiProviderProtocol
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

class MultiProviderByokClientTest {

    @Test
    fun dispatchesGeminiOpenAiAndAnthropicProtocolsThroughSharedPool() = runBlocking {
        val seenCalls = mutableListOf<Triple<String, String?, String?>>()
        val client = MultiProviderByokClient(
            engine = MockEngine { request ->
                val url = request.url.toString()
                when {
                    url.contains(":generateContent") -> {
                        seenCalls.add(Triple(url, request.headers[ByokGeminiRestClient.API_KEY_HEADER], null))
                        respond(
                            content = """{"candidates":[{"content":{"parts":[{"text":"{\"items\":[{\"name\":\"Gemini Egg\",\"estimatedGrams\":50,\"kcal\":72,\"proteinG\":6,\"carbsG\":0,\"fatG\":5,\"assumptions\":\"boiled\",\"confidence\":\"HIGH\"}]}"}]}}]}""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json"),
                        )
                    }
                    url.endsWith("/chat/completions") -> {
                        seenCalls.add(Triple(url, request.headers[HttpHeaders.Authorization], null))
                        respond(
                            content = """{"choices":[{"message":{"content":"{\"items\":[{\"name\":\"OpenAI Rice\",\"estimatedGrams\":150,\"kcal\":195,\"proteinG\":4,\"carbsG\":42,\"fatG\":0.4,\"assumptions\":\"steamed\",\"confidence\":\"HIGH\"}]}"}}]}""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json"),
                        )
                    }
                    url.endsWith("/v1/messages") -> {
                        seenCalls.add(
                            Triple(
                                url,
                                request.headers[AnthropicRestClient.API_KEY_HEADER],
                                request.headers[AnthropicRestClient.ANTHROPIC_VERSION_HEADER],
                            ),
                        )
                        respond(
                            content = """{"content":[{"type":"text","text":"{\"items\":[{\"name\":\"Claude Toast\",\"estimatedGrams\":60,\"kcal\":160,\"proteinG\":5,\"carbsG\":30,\"fatG\":2,\"assumptions\":\"1 slice\",\"confidence\":\"HIGH\"}]}"}]}""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json"),
                        )
                    }
                    else -> error("Unexpected URL: $url")
                }
            },
        )
        try {
            val geminiRes = client.estimateMeal(
                ByokRequestConfig(
                    protocol = AiProviderProtocol.GEMINI,
                    baseUrl = "https://generativelanguage.googleapis.com",
                    modelId = "gemini-helium",
                    apiKey = "gem-key",
                ),
                prompt = "egg",
            )
            assertEquals("Gemini Egg", (geminiRes as ByokEstimateResult.Success).result.items.single().name)

            val openAiRes = client.estimateMeal(
                ByokRequestConfig(
                    protocol = AiProviderProtocol.OPENAI_COMPATIBLE,
                    baseUrl = "https://api.openai.com/v1",
                    modelId = "gpt-4o-mini",
                    apiKey = "oai-key",
                ),
                prompt = "rice",
            )
            assertEquals("OpenAI Rice", (openAiRes as ByokEstimateResult.Success).result.items.single().name)

            val anthropicRes = client.estimateMeal(
                ByokRequestConfig(
                    protocol = AiProviderProtocol.ANTHROPIC,
                    baseUrl = "https://api.anthropic.com",
                    modelId = "claude-sonnet-4-5",
                    apiKey = "ant-key",
                ),
                prompt = "toast",
            )
            assertEquals("Claude Toast", (anthropicRes as ByokEstimateResult.Success).result.items.single().name)

            assertEquals(3, seenCalls.size)
            assertEquals("gem-key", seenCalls[0].second)
            assertEquals("Bearer oai-key", seenCalls[1].second)
            assertEquals("ant-key", seenCalls[2].second)
            assertEquals("2023-06-01", seenCalls[2].third)
            assertEquals("MultiProviderByokClient", client.toString())
        } finally {
            client.close()
        }
    }

    @Test
    fun realOkHttpEngine_blocksDnsRebindingAndDisallowedLocalHttpWithZeroWireBytes() = runBlocking {
        val wireHits = AtomicInteger(0)
        val server = LoopbackHttpServer { _, _, out ->
            wireHits.incrementAndGet()
            val ok = """{"choices":[{"message":{"content":"{\"items\":[{\"name\":\"Soup\",\"estimatedGrams\":250,\"kcal\":150,\"proteinG\":6,\"carbsG\":18,\"fatG\":5,\"assumptions\":\"1 bowl\",\"confidence\":\"MEDIUM\"}]}"}}]}"""
                .toByteArray(Charsets.UTF_8)
            val headers = "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${ok.size}\r\nConnection: close\r\n\r\n"
            out.write(headers.toByteArray(Charsets.US_ASCII))
            out.write(ok)
            out.flush()
        }

        val dnsAddresses = AtomicReference<List<InetAddress>>(listOf(InetAddress.getLoopbackAddress()))
        val secretKey = "sk-dns-rebind-probe-777"
        val client = MultiProviderByokClient(
            engine = createNoRedirectOkHttpEngine(dnsLookup = { dnsAddresses.get() }),
        )
        try {
            val rebindTargets = listOf(
                listOf(InetAddress.getByAddress(byteArrayOf(93, 184.toByte(), 216.toByte(), 34))),
                listOf(InetAddress.getByAddress(byteArrayOf(169.toByte(), 254.toByte(), 169.toByte(), 254.toByte()))),
                listOf(InetAddress.getByAddress(byteArrayOf(0, 0, 0, 0))),
                listOf(
                    InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)),
                    InetAddress.getByAddress(byteArrayOf(93, 184.toByte(), 216.toByte(), 34)),
                ),
            )
            for (resolved in rebindTargets) {
                dnsAddresses.set(resolved)
                val estRes = client.estimateMeal(
                    ByokRequestConfig(
                        protocol = AiProviderProtocol.OPENAI_COMPATIBLE,
                        baseUrl = "http://ollama.local:${server.port}/v1",
                        modelId = "qwen2.5:7b",
                        apiKey = secretKey,
                        allowLocalHttp = true,
                        requiresApiKey = false,
                    ),
                    prompt = "soup",
                )
                assertTrue("Expected Failure for rebind target $resolved, got $estRes", estRes is ByokEstimateResult.Failure)
                val estErr = (estRes as ByokEstimateResult.Failure).error
                assertTrue("Expected BadRequest for rebind target $resolved, got $estErr", estErr is ByokClientError.BadRequest)
                assertFalse(estErr.message.contains(secretKey))

                val connRes = client.testConnection(
                    ByokRequestConfig(
                        protocol = AiProviderProtocol.OPENAI_COMPATIBLE,
                        baseUrl = "http://ollama.local:${server.port}/v1",
                        modelId = "qwen2.5:7b",
                        apiKey = secretKey,
                        allowLocalHttp = true,
                        requiresApiKey = false,
                    ),
                )
                assertTrue(connRes is ByokTestConnectionResult.Failure)
                assertTrue((connRes as ByokTestConnectionResult.Failure).error is ByokClientError.BadRequest)
            }

            // HTTPS also blocks resolved link-local / unspecified before any socket connect
            for (badHttpsAddr in listOf(
                listOf(InetAddress.getByAddress(byteArrayOf(169.toByte(), 254.toByte(), 169.toByte(), 254.toByte()))),
                listOf(InetAddress.getByAddress(byteArrayOf(0, 0, 0, 0))),
            )) {
                dnsAddresses.set(badHttpsAddr)
                val httpsRes = client.testConnection(
                    ByokRequestConfig(
                        protocol = AiProviderProtocol.OPENAI_COMPATIBLE,
                        baseUrl = "https://example.com:${server.port}/v1",
                        modelId = "gpt-4o-mini",
                        apiKey = secretKey,
                    ),
                )
                assertTrue(httpsRes is ByokTestConnectionResult.Failure)
                assertTrue((httpsRes as ByokTestConnectionResult.Failure).error is ByokClientError.BadRequest)
            }

            // allowLocalHttp=false rejects http://127.0.0.1 with zero wire bytes
            dnsAddresses.set(listOf(InetAddress.getLoopbackAddress()))
            val disallowedRes = client.estimateMeal(
                ByokRequestConfig(
                    protocol = AiProviderProtocol.OPENAI_COMPATIBLE,
                    baseUrl = "http://127.0.0.1:${server.port}/v1",
                    modelId = "qwen2.5:7b",
                    allowLocalHttp = false,
                    requiresApiKey = false,
                ),
                prompt = "soup",
            )
            assertTrue(disallowedRes is ByokEstimateResult.Failure)
            assertTrue((disallowedRes as ByokEstimateResult.Failure).error is ByokClientError.BadRequest)
            assertEquals("Zero HTTP requests/connections must be sent when policy rejects", 0, wireHits.get())

            // Allowed: http://ollama.local resolving to 127.0.0.1 with allowLocalHttp=true succeeds
            val allowedRes = client.estimateMeal(
                ByokRequestConfig(
                    protocol = AiProviderProtocol.OPENAI_COMPATIBLE,
                    baseUrl = "http://ollama.local:${server.port}/v1",
                    modelId = "qwen2.5:7b",
                    allowLocalHttp = true,
                    requiresApiKey = false,
                ),
                prompt = "soup",
            )
            assertTrue("Expected Success when ollama.local resolves to loopback, got $allowedRes", allowedRes is ByokEstimateResult.Success)
            assertEquals("Soup", (allowedRes as ByokEstimateResult.Success).result.items.single().name)
            assertEquals(1, wireHits.get())
        } finally {
            client.close()
            server.close()
        }
    }

    @Test
    fun realOkHttpEngine_blocksToctouDnsRebindingBetweenPreConnectAndSocketConnect() = runBlocking {
        val wireHits = AtomicInteger(0)
        val server = LoopbackHttpServer { _, _, out ->
            wireHits.incrementAndGet()
            val ok = """{"choices":[{"message":{"content":"{\"items\":[{\"name\":\"Bread\",\"estimatedGrams\":40,\"kcal\":100,\"proteinG\":3,\"carbsG\":20,\"fatG\":1,\"assumptions\":\"1 slice\",\"confidence\":\"HIGH\"}]}"}}]}"""
                .toByteArray(Charsets.UTF_8)
            val headers = "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${ok.size}\r\nConnection: close\r\n\r\n"
            out.write(headers.toByteArray(Charsets.US_ASCII))
            out.write(ok)
            out.flush()
        }

        val lookupCall = AtomicInteger(0)
        val client = MultiProviderByokClient(
            engine = createNoRedirectOkHttpEngine(
                dnsLookup = {
                    if (lookupCall.getAndIncrement() == 0) {
                        // Pre-connect application interceptor sees loopback
                        listOf(InetAddress.getLoopbackAddress())
                    } else {
                        // ConnectInterceptor DNS resolves to 0.0.0.0 (TOCTOU shift)
                        listOf(InetAddress.getByAddress(byteArrayOf(0, 0, 0, 0)))
                    }
                },
            ),
        )
        try {
            val res = client.estimateMeal(
                ByokRequestConfig(
                    protocol = AiProviderProtocol.OPENAI_COMPATIBLE,
                    baseUrl = "http://ollama.local:${server.port}/v1",
                    modelId = "qwen2.5:7b",
                    allowLocalHttp = true,
                    requiresApiKey = false,
                ),
                prompt = "bread",
            )
            assertTrue("TOCTOU rebind must never succeed", res is ByokEstimateResult.Failure)
            assertEquals("Zero HTTP bytes may be delivered to target on TOCTOU rebind", 0, wireHits.get())
        } finally {
            client.close()
            server.close()
        }
    }

    @Test
    fun realOkHttpEngine_doesNotFollow302Enforces1MiBCapAndRedactsApiKey() = runBlocking {
        val redirectHits = AtomicInteger(0)
        val leakTargetHits = AtomicInteger(0)
        val bytesSent = AtomicLong(0L)
        val chunkedDone = AtomicReference<CountDownLatch?>()
        val chunk = ByteArray(32_768) { ' '.code.toByte() }
        val chunkHeader = "${chunk.size.toString(16)}\r\n".toByteArray(Charsets.US_ASCII)
        val chunkTrailer = "\r\n".toByteArray(Charsets.US_ASCII)

        val server = LoopbackHttpServer { path, port, out ->
            when {
                path == "/redirect/chat/completions" -> {
                    redirectHits.incrementAndGet()
                    val response = "HTTP/1.1 302 Found\r\n" +
                        "Location: http://127.0.0.1:$port/leak\r\n" +
                        "Content-Length: 0\r\n" +
                        "Connection: close\r\n\r\n"
                    out.write(response.toByteArray(Charsets.US_ASCII))
                    out.flush()
                }
                path == "/leak" -> {
                    leakTargetHits.incrementAndGet()
                    out.write("HTTP/1.1 200 OK\r\nContent-Length: 2\r\nConnection: close\r\n\r\n{}".toByteArray(Charsets.US_ASCII))
                    out.flush()
                }
                path == "/huge/chat/completions" -> {
                    val headers = "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nTransfer-Encoding: chunked\r\nConnection: close\r\n\r\n"
                    out.write(headers.toByteArray(Charsets.US_ASCII))
                    out.flush()
                    var sent = 0L
                    try {
                        while (sent < 4L * 1024L * 1024L) {
                            out.write(chunkHeader)
                            out.write(chunk)
                            out.write(chunkTrailer)
                            out.flush()
                            sent += chunk.size
                        }
                    } catch (_: IOException) {
                        // Expected early abort when 1 MiB cap is exceeded
                    } finally {
                        bytesSent.set(sent)
                        chunkedDone.get()?.countDown()
                    }
                }
            }
        }

        val secretKey = "sk-loopback-secret-42"
        val client = MultiProviderByokClient(engine = createNoRedirectOkHttpEngine())
        try {
            // 1. 302 is NOT followed
            val redirectRes = client.estimateMeal(
                ByokRequestConfig(
                    protocol = AiProviderProtocol.OPENAI_COMPATIBLE,
                    baseUrl = "http://127.0.0.1:${server.port}/redirect",
                    modelId = "qwen2.5:7b",
                    apiKey = secretKey,
                    allowLocalHttp = true,
                    requiresApiKey = false,
                ),
                prompt = "apple",
            )
            assertTrue(redirectRes is ByokEstimateResult.Failure)
            val err = (redirectRes as ByokEstimateResult.Failure).error
            assertTrue(err is ByokClientError.ServerError)
            assertEquals(302, (err as ByokClientError.ServerError).statusCode)
            assertFalse(err.message.contains(secretKey))
            assertEquals(1, redirectHits.get())
            assertEquals(0, leakTargetHits.get())

            // 2. 1 MiB response cap aborts chunked stream early
            val latch = CountDownLatch(1)
            chunkedDone.set(latch)
            val hugeRes = client.estimateMeal(
                ByokRequestConfig(
                    protocol = AiProviderProtocol.OPENAI_COMPATIBLE,
                    baseUrl = "http://127.0.0.1:${server.port}/huge",
                    modelId = "qwen2.5:7b",
                    apiKey = secretKey,
                    allowLocalHttp = true,
                    requiresApiKey = false,
                ),
                prompt = "apple",
            )
            assertTrue(hugeRes is ByokEstimateResult.Failure)
            assertTrue((hugeRes as ByokEstimateResult.Failure).error is ByokClientError.MalformedResponse)
            assertTrue(latch.await(5, TimeUnit.SECONDS))
            assertTrue(bytesSent.get() >= MAX_RESPONSE_BYTES.toLong())
            assertTrue(bytesSent.get() < 4L * 1024L * 1024L)
        } finally {
            client.close()
            server.close()
        }
    }

    private class LoopbackHttpServer(
        private val handleRequest: (path: String, port: Int, out: OutputStream) -> Unit,
    ) : AutoCloseable {
        private val serverSocket = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
        private val closed = AtomicBoolean(false)
        private val executor = Executors.newCachedThreadPool { runnable ->
            Thread(runnable, "multi-provider-loopback").apply { isDaemon = true }
        }

        val port: Int
            get() = serverSocket.localPort

        init {
            executor.execute {
                while (!closed.get()) {
                    val socket = try {
                        serverSocket.accept()
                    } catch (_: IOException) {
                        break
                    }
                    executor.execute {
                        socket.use { client ->
                            client.soTimeout = 5_000
                            val input = BufferedInputStream(client.getInputStream())
                            val requestLine = readAsciiLine(input) ?: return@use
                            val path = requestLine.split(' ').getOrNull(1)?.substringBefore('?') ?: return@use
                            var contentLength = 0L
                            var isChunked = false
                            while (true) {
                                val headerLine = readAsciiLine(input) ?: break
                                if (headerLine.isEmpty()) break
                                val colon = headerLine.indexOf(':')
                                if (colon > 0) {
                                    val name = headerLine.substring(0, colon).trim().lowercase()
                                    val value = headerLine.substring(colon + 1).trim()
                                    when (name) {
                                        "content-length" -> contentLength = value.toLongOrNull() ?: 0L
                                        "transfer-encoding" -> isChunked = value.contains("chunked", ignoreCase = true)
                                    }
                                }
                            }
                            drainRequestBody(input, contentLength, isChunked)
                            handleRequest(path, port, client.getOutputStream())
                        }
                    }
                }
            }
        }

        override fun close() {
            if (closed.compareAndSet(false, true)) {
                try {
                    serverSocket.close()
                } catch (_: IOException) {
                }
                executor.shutdownNow()
            }
        }

        private fun readAsciiLine(input: InputStream): String? {
            val sb = StringBuilder()
            while (true) {
                val b = input.read()
                if (b == -1) return if (sb.isEmpty()) null else sb.toString()
                if (b == '\n'.code) {
                    if (sb.isNotEmpty() && sb[sb.length - 1] == '\r') {
                        sb.setLength(sb.length - 1)
                    }
                    return sb.toString()
                }
                sb.append(b.toChar())
            }
        }

        private fun drainRequestBody(input: InputStream, contentLength: Long, isChunked: Boolean) {
            if (isChunked) {
                val scratch = ByteArray(4096)
                while (true) {
                    val sizeLine = readAsciiLine(input) ?: break
                    val chunkSize = sizeLine.substringBefore(';').trim().toIntOrNull(16) ?: break
                    if (chunkSize == 0) {
                        while (!readAsciiLine(input).isNullOrEmpty()) {
                        }
                        break
                    }
                    var remaining = chunkSize
                    while (remaining > 0) {
                        val read = input.read(scratch, 0, minOf(remaining, scratch.size))
                        if (read <= 0) return
                        remaining -= read
                    }
                    readAsciiLine(input)
                }
            } else if (contentLength > 0L) {
                val scratch = ByteArray(4096)
                var remaining = contentLength
                while (remaining > 0L) {
                    val toRead = minOf(remaining, scratch.size.toLong()).toInt()
                    val read = input.read(scratch, 0, toRead)
                    if (read <= 0) break
                    remaining -= read
                }
            }
        }
    }
}
