package com.kcalio.app.data.ai

import com.kcalio.app.domain.model.ConfidenceLevel
import com.kcalio.app.domain.model.ParsedFoodItem
import com.kcalio.app.domain.model.ParsedMealResult
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.network.sockets.SocketTimeoutException
import io.ktor.client.plugins.HttpRequestTimeoutException
import kotlinx.coroutines.CancellationException
import okhttp3.Address
import okhttp3.Authenticator
import okhttp3.Connection
import okhttp3.ConnectionSpec
import okhttp3.Dns
import okhttp3.Interceptor
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.Route
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.lang.reflect.Proxy
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy as JavaProxy
import java.net.ProxySelector
import java.nio.channels.UnresolvedAddressException
import java.util.concurrent.atomic.AtomicInteger
import javax.net.SocketFactory

class ByokHttpSupportTest {

    @Test
    fun byokEndpointPolicyException_extendsIoExceptionAndMapsToBadRequestWithRedactedKey() {
        val secretKey = "sk-policy-secret-9876"
        val ex = ByokEndpointPolicyException("Rejected endpoint using $secretKey")
        assertTrue(ex is IOException)

        val mapped = mapTransportException(ex, secretKey, "OpenAI")
        assertTrue(mapped is ByokClientError.BadRequest)
        val badRequest = mapped as ByokClientError.BadRequest
        assertEquals(400, badRequest.statusCode)
        assertFalse(badRequest.message.contains(secretKey))
        assertTrue(badRequest.message.contains("[REDACTED]"))
    }

    @Test
    fun byokEndpointNetworkInterceptor_rejectsToctouReboundAndInvalidSocketsWithoutProceeding() {
        val interceptor = ByokEndpointNetworkInterceptor()

        fun fakeChain(
            request: Request,
            connectedAddress: InetAddress?,
            port: Int = 11434,
            hasConnection: Boolean = true,
            proceedCounter: AtomicInteger,
        ): Interceptor.Chain {
            val connection: Connection? = if (hasConnection && connectedAddress != null) {
                val address = Address(
                    uriHost = request.url.host,
                    uriPort = port,
                    dns = Dns.SYSTEM,
                    socketFactory = SocketFactory.getDefault(),
                    sslSocketFactory = null,
                    hostnameVerifier = null,
                    certificatePinner = null,
                    proxyAuthenticator = Authenticator.NONE,
                    proxy = JavaProxy.NO_PROXY,
                    protocols = listOf(Protocol.HTTP_1_1),
                    connectionSpecs = listOf(ConnectionSpec.CLEARTEXT),
                    proxySelector = ProxySelector.getDefault(),
                )
                val route = Route(address, JavaProxy.NO_PROXY, InetSocketAddress(connectedAddress, port))
                Proxy.newProxyInstance(
                    Connection::class.java.classLoader,
                    arrayOf(Connection::class.java),
                ) { _, method, _ ->
                    when (method.name) {
                        "route" -> route
                        else -> null
                    }
                } as Connection
            } else {
                null
            }

            return Proxy.newProxyInstance(
                Interceptor.Chain::class.java.classLoader,
                arrayOf(Interceptor.Chain::class.java),
            ) { _, method, args ->
                when (method.name) {
                    "request" -> request
                    "connection" -> connection
                    "proceed" -> {
                        proceedCounter.incrementAndGet()
                        val passedRequest = args!![0] as Request
                        Response.Builder()
                            .request(passedRequest)
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body(ResponseBody.EMPTY)
                            .build()
                    }
                    else -> null
                }
            } as Interceptor.Chain
        }

        // 1. TOCTOU DNS rebinding on http://ollama.local with allowLocalHttp=true -> public/link-local/unspecified rejected
        val reboundAddresses = listOf(
            InetAddress.getByAddress(byteArrayOf(93, 184.toByte(), 216.toByte(), 34)),
            InetAddress.getByAddress(byteArrayOf(169.toByte(), 254.toByte(), 169.toByte(), 254.toByte())),
            InetAddress.getByAddress(byteArrayOf(0, 0, 0, 0)),
            InetAddress.getByName("fe80::1"),
            InetAddress.getByAddress(byteArrayOf(224.toByte(), 0, 0, 1)),
        )
        for (addr in reboundAddresses) {
            val proceedCount = AtomicInteger(0)
            val req = Request.Builder()
                .url("http://ollama.local:11434/v1/chat/completions")
                .tag(EndpointPolicyTag::class.java, EndpointPolicyTag(allowLocalHttp = true))
                .build()
            try {
                interceptor.intercept(fakeChain(req, addr, proceedCounter = proceedCount))
                fail("Expected ByokEndpointPolicyException for rebound socket $addr")
            } catch (_: ByokEndpointPolicyException) {
                assertEquals(0, proceedCount.get())
            }
        }

        // 2. Missing EndpointPolicyTag defaults to fail-closed allowLocalHttp=false -> rejects http://127.0.0.1
        run {
            val proceedCount = AtomicInteger(0)
            val req = Request.Builder()
                .url("http://127.0.0.1:11434/v1/chat/completions")
                .build()
            try {
                interceptor.intercept(
                    fakeChain(
                        req,
                        InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)),
                        proceedCounter = proceedCount,
                    ),
                )
                fail("Expected ByokEndpointPolicyException when EndpointPolicyTag is absent")
            } catch (_: ByokEndpointPolicyException) {
                assertEquals(0, proceedCount.get())
            }
        }

        // 3. Null connection rejected fail-closed
        run {
            val proceedCount = AtomicInteger(0)
            val req = Request.Builder()
                .url("http://127.0.0.1:11434/v1/chat/completions")
                .tag(EndpointPolicyTag::class.java, EndpointPolicyTag(allowLocalHttp = true))
                .build()
            try {
                interceptor.intercept(
                    fakeChain(req, connectedAddress = null, hasConnection = false, proceedCounter = proceedCount),
                )
                fail("Expected ByokEndpointPolicyException when connection is null")
            } catch (_: ByokEndpointPolicyException) {
                assertEquals(0, proceedCount.get())
            }
        }

        // 4. HTTPS also rejects unspecified, link-local, or multicast socket addresses
        for (addr in listOf(
            InetAddress.getByAddress(byteArrayOf(0, 0, 0, 0)),
            InetAddress.getByAddress(byteArrayOf(169.toByte(), 254.toByte(), 169.toByte(), 254.toByte())),
            InetAddress.getByName("fe80::1"),
            InetAddress.getByAddress(byteArrayOf(224.toByte(), 0, 0, 1)),
        )) {
            val proceedCount = AtomicInteger(0)
            val req = Request.Builder()
                .url("https://api.openai.com/v1/chat/completions")
                .tag(EndpointPolicyTag::class.java, EndpointPolicyTag(allowLocalHttp = false))
                .build()
            try {
                interceptor.intercept(fakeChain(req, addr, port = 443, proceedCounter = proceedCount))
                fail("Expected ByokEndpointPolicyException for HTTPS socket $addr")
            } catch (_: ByokEndpointPolicyException) {
                assertEquals(0, proceedCount.get())
            }
        }

        // 5. Valid local/private sockets for http:// with allowLocalHttp=true proceed cleanly
        for (addr in listOf(
            InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)),
            InetAddress.getByAddress(byteArrayOf(192.toByte(), 168.toByte(), 1, 50)),
            InetAddress.getByName("fd00::1"),
        )) {
            val proceedCount = AtomicInteger(0)
            val req = Request.Builder()
                .url("http://ollama.local:11434/v1/chat/completions")
                .tag(EndpointPolicyTag::class.java, EndpointPolicyTag(allowLocalHttp = true))
                .build()
            val response = interceptor.intercept(fakeChain(req, addr, proceedCounter = proceedCount))
            assertEquals(200, response.code)
            assertEquals(1, proceedCount.get())
        }

        // 6. Query parameters are rejected by default (BYOK fail-closed), allowed when tagged for OFF
        val offUrl = "https://world.openfoodfacts.org/api/v2/product/4807770270055.json" +
            "?fields=code,product_name,nutriments"
        val publicAddr = InetAddress.getByAddress(byteArrayOf(213.toByte(), 36, 253.toByte(), 214.toByte()))
        run {
            val proceedCount = AtomicInteger(0)
            val req = Request.Builder()
                .url(offUrl)
                .tag(EndpointPolicyTag::class.java, EndpointPolicyTag(allowLocalHttp = false))
                .build()
            try {
                interceptor.intercept(fakeChain(req, publicAddr, port = 443, proceedCounter = proceedCount))
                fail("Expected ByokEndpointPolicyException for query parameters when allowQueryParameters=false")
            } catch (_: ByokEndpointPolicyException) {
                assertEquals(0, proceedCount.get())
            }
        }
        run {
            val proceedCount = AtomicInteger(0)
            val req = Request.Builder()
                .url(offUrl)
                .tag(
                    EndpointPolicyTag::class.java,
                    EndpointPolicyTag(allowLocalHttp = false, allowQueryParameters = true),
                )
                .build()
            val response = interceptor.intercept(fakeChain(req, publicAddr, port = 443, proceedCounter = proceedCount))
            assertEquals(200, response.code)
            assertEquals(1, proceedCount.get())
        }

        // Signed CDN redirect URLs (ModelScope & Hugging Face Xet) with query parameters pass when allowQueryParameters=true
        val signedOcrCdnUrls = listOf(
            "https://cdn-lfs-cn-1.modelscope.cn/prod/lfs-objects/4d/97/c44a?filename=ch_PP-OCRv5_det_mobile.onnx&auth_key=1798724556-abc-0-def",
            "https://us.aws.cdn.hf.co/xet-bridge-us/6b31a5d0/30c1789f?xip=SeZZGwo265Y&response-content-disposition=inline%3B+filename*%3DUTF-8%27%27ch_PP-OCRv5_det_mobile.onnx&Expires=1798728131&Policy=eyJTdGF0ZW1lbnQiOltdfQ_&Signature=MEQCIEOT%7EP2medz__&Key-Pair-Id=01KXEF4K&Hash-Algorithm=SHA256",
        )
        for (cdnUrl in signedOcrCdnUrls) {
            val proceedCount = AtomicInteger(0)
            val req = Request.Builder()
                .url(cdnUrl)
                .tag(
                    EndpointPolicyTag::class.java,
                    EndpointPolicyTag(allowLocalHttp = false, allowQueryParameters = true),
                )
                .build()
            val response = interceptor.intercept(fakeChain(req, publicAddr, port = 443, proceedCounter = proceedCount))
            assertEquals(200, response.code)
            assertEquals(1, proceedCount.get())
        }

        // 7. Even with allowQueryParameters=true, fragments, cleartext remote http, and disallowed sockets are rejected
        for ((badUrl, badAddr, port) in listOf(
            Triple("$offUrl#frag", publicAddr, 443),
            Triple("http://world.openfoodfacts.org/api/v2/product/4807770270055.json?fields=code", publicAddr, 80),
            Triple(offUrl, InetAddress.getByAddress(byteArrayOf(169.toByte(), 254.toByte(), 169.toByte(), 254.toByte())), 443),
        )) {
            val proceedCount = AtomicInteger(0)
            val req = Request.Builder()
                .url(badUrl)
                .tag(
                    EndpointPolicyTag::class.java,
                    EndpointPolicyTag(allowLocalHttp = false, allowQueryParameters = true),
                )
                .build()
            try {
                interceptor.intercept(fakeChain(req, badAddr, port = port, proceedCounter = proceedCount))
                fail("Expected ByokEndpointPolicyException for $badUrl / $badAddr")
            } catch (_: ByokEndpointPolicyException) {
                assertEquals(0, proceedCount.get())
            }
        }
    }

    @Test
    fun helpers_redactStripFencesExtractJsonAndValidateMealResults() {
        assertNull(redactApiKey(null, "secret"))
        assertEquals("Failed with [REDACTED] and [REDACTED]", redactApiKey("Failed with  abc-123  and abc-123", " abc-123 "))

        assertEquals(
            "{\"items\":[]}",
            stripMarkdownCodeFences("```json\n{\"items\":[]}\n```"),
        )
        assertEquals(
            "{\"items\":[]}",
            stripMarkdownCodeFences("```{\"items\":[]}```"),
        )

        assertNull(extractFirstBalancedJsonObject("no json"))
        assertNull(extractFirstBalancedJsonObject("{\"unclosed\":1"))
        assertEquals(
            "{\"a\":\"{inner}\"}",
            extractFirstBalancedJsonObject("prose {\"a\":\"{inner}\"} {\"b\":2}"),
        )

        assertTrue(NUTRITION_SYSTEM_PROMPT.contains("JSON"))

        val valid = ParsedMealResult(
            items = listOf(
                ParsedFoodItem("Rice", 150.0, 195.0, 4.0, 42.0, 0.4, "1 cup", ConfidenceLevel.HIGH, 1.0, "cup"),
            ),
        )
        assertNull(validateParsedMealResult(valid, "Test"))
        assertNotNull(validateParsedMealResult(ParsedMealResult(emptyList()), "Test"))
        assertNotNull(validateParsedMealResult(valid.copy(items = List(26) { valid.items.single() }), "Test"))
        assertNotNull(validateParsedMealResult(valid.copy(items = listOf(valid.items.single().copy(name = "  "))), "Test"))
        assertNotNull(validateParsedMealResult(valid.copy(items = listOf(valid.items.single().copy(estimatedGrams = 0.0))), "Test"))
        assertNotNull(validateParsedMealResult(valid.copy(items = listOf(valid.items.single().copy(kcal = -1.0))), "Test"))
        assertNotNull(validateParsedMealResult(valid.copy(items = listOf(valid.items.single().copy(servingUnit = "u".repeat(41)))), "Test"))

        // Key validation
        assertNull(validateApiKeyOrError("", requiresApiKey = false, providerLabel = "Ollama"))
        assertNotNull(validateApiKeyOrError("", requiresApiKey = true, providerLabel = "OpenAI"))
        assertNotNull(validateApiKeyOrError("bad\nkey", requiresApiKey = false, providerLabel = "Ollama"))
    }

    @Test
    fun mapTransportException_mapsTimeoutsUnresolvedHeaderErrorsAndRethrowsCancellation() {
        val secret = "sk-transport-secret"
        assertTrue(mapTransportException(HttpRequestTimeoutException("https://a", 10L), secret, "OpenAI") is ByokClientError.NetworkError)
        assertTrue(mapTransportException(SocketTimeoutException("read"), secret, "OpenAI") is ByokClientError.NetworkError)
        assertTrue(mapTransportException(ConnectTimeoutException("conn"), secret, "OpenAI") is ByokClientError.NetworkError)
        assertTrue(mapTransportException(UnresolvedAddressException(), secret, "OpenAI") is ByokClientError.NetworkError)

        val ioErr = mapTransportException(IOException("reset $secret"), secret, "OpenAI")
        assertTrue(ioErr is ByokClientError.NetworkError)
        assertFalse(ioErr.message.contains(secret))

        val hdrErr = mapTransportException(IllegalArgumentException("Invalid header $secret"), secret, "OpenAI")
        assertTrue(hdrErr is ByokClientError.Unauthorized)
        assertEquals(401, (hdrErr as ByokClientError.Unauthorized).statusCode)

        val cfgErr = mapTransportException(IllegalArgumentException("Bad config"), secret, "OpenAI")
        assertTrue(cfgErr is ByokClientError.BadRequest)

        try {
            mapTransportException(CancellationException("cancel"), secret, "OpenAI")
            fail("Expected CancellationException to be rethrown")
        } catch (_: CancellationException) {
            // Expected
        }
    }
}
