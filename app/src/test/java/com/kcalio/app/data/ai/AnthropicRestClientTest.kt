package com.kcalio.app.data.ai

import com.kcalio.app.domain.model.AiProviderProtocol
import com.kcalio.app.domain.model.ConfidenceLevel
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import io.ktor.utils.io.ByteReadChannel
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AnthropicRestClientTest {

    private val json = Json { ignoreUnknownKeys = true }

    private fun readRequestBody(content: OutgoingContent): String =
        when (content) {
            is TextContent -> content.text
            is OutgoingContent.ByteArrayContent -> content.bytes().decodeToString()
            else -> error("Unexpected OutgoingContent type: ${content::class.simpleName}")
        }

    @Test
    fun estimateMeal_sendsXApiKeyAnthropicVersionSystemPromptAndBase64ImageBlock() = runBlocking {
        var capturedUrl = ""
        var capturedMethod: HttpMethod? = null
        var capturedApiKey: String? = null
        var capturedVersion: String? = null
        var capturedBodyText = ""

        val client = AnthropicRestClient(
            engine = MockEngine { request ->
                capturedUrl = request.url.toString()
                capturedMethod = request.method
                capturedApiKey = request.headers[AnthropicRestClient.API_KEY_HEADER]
                capturedVersion = request.headers[AnthropicRestClient.ANTHROPIC_VERSION_HEADER]
                capturedBodyText = readRequestBody(request.body)

                respond(
                    content = """
                        {
                          "content": [
                            { "type": "thinking", "text": "ignoring internal thought" },
                            { "type": "text", "text": "```json\n{\"items\":[{\"name\":\"Grilled Salmon\",\"estimatedGrams\":170," },
                            { "type": "text", "text": "\"kcal\":350,\"proteinG\":35,\"carbsG\":0,\"fatG\":22,\"servingQuantity\":1,\"servingUnit\":\"fillet\",\"assumptions\":\"1 fillet\",\"confidence\":\"HIGH\"}]}\n```" }
                          ]
                        }
                    """.trimIndent(),
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            },
        )
        try {
            val image = EncodedMealImage(
                mimeType = "image/jpeg",
                base64Data = "ZmFrZUFudGhyb3BpYw==",
                widthPx = 800,
                heightPx = 600,
                byteSize = 768,
            )
            val res = client.estimateMeal(
                config = ByokRequestConfig(
                    protocol = AiProviderProtocol.ANTHROPIC,
                    baseUrl = "https://api.anthropic.com/",
                    modelId = "claude-sonnet-4-5",
                    apiKey = "sk-ant-test-key-1234",
                ),
                prompt = "Grilled salmon fillet",
                image = image,
            )

            assertEquals(HttpMethod.Post, capturedMethod)
            assertEquals("https://api.anthropic.com/v1/messages", capturedUrl)
            assertEquals("sk-ant-test-key-1234", capturedApiKey)
            assertEquals("2023-06-01", capturedVersion)

            val reqJson = json.parseToJsonElement(capturedBodyText).jsonObject
            assertEquals("claude-sonnet-4-5", reqJson["model"]!!.jsonPrimitive.content)
            assertEquals(ESTIMATE_MAX_OUTPUT_TOKENS, reqJson["max_tokens"]!!.jsonPrimitive.content.toInt())
            assertTrue(reqJson["system"]!!.jsonPrimitive.content.contains("JSON"))

            val contentBlocks = reqJson["messages"]!!.jsonArray[0].jsonObject["content"]!!.jsonArray
            assertEquals(2, contentBlocks.size)
            assertEquals("image", contentBlocks[0].jsonObject["type"]!!.jsonPrimitive.content)
            val source = contentBlocks[0].jsonObject["source"]!!.jsonObject
            assertEquals("base64", source["type"]!!.jsonPrimitive.content)
            assertEquals("image/jpeg", source["media_type"]!!.jsonPrimitive.content)
            assertEquals("ZmFrZUFudGhyb3BpYw==", source["data"]!!.jsonPrimitive.content)
            assertEquals("text", contentBlocks[1].jsonObject["type"]!!.jsonPrimitive.content)
            assertEquals("Grilled salmon fillet", contentBlocks[1].jsonObject["text"]!!.jsonPrimitive.content)

            assertTrue(res is ByokEstimateResult.Success)
            val item = (res as ByokEstimateResult.Success).result.items.single()
            assertEquals("Grilled Salmon", item.name)
            assertEquals(ConfidenceLevel.HIGH, item.confidence)
            assertEquals("fillet", item.servingUnit)
        } finally {
            client.close()
        }
    }

    @Test
    fun estimateMeal_andTestConnection_map529OverloadedAndStandardErrorsWithRedaction() = runBlocking {
        val secretKey = "sk-ant-secret-5555"

        // HTTP 529 Overloaded -> ServerError(529)
        val overloadedClient = AnthropicRestClient(
            engine = MockEngine {
                respond(
                    content = """{"type":"error","error":{"type":"overloaded_error","message":"Overloaded with $secretKey"}}""",
                    status = HttpStatusCode(529, "Overloaded"),
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            },
        )
        try {
            val estRes = overloadedClient.estimateMeal(
                config = ByokRequestConfig(
                    protocol = AiProviderProtocol.ANTHROPIC,
                    baseUrl = "https://api.anthropic.com",
                    modelId = "claude-sonnet-4-5",
                    apiKey = secretKey,
                ),
                prompt = "Toast",
            )
            assertTrue(estRes is ByokEstimateResult.Failure)
            val estErr = (estRes as ByokEstimateResult.Failure).error
            assertTrue("Expected ServerError for 529, got $estErr", estErr is ByokClientError.ServerError)
            assertEquals(529, (estErr as ByokClientError.ServerError).statusCode)
            assertFalse(estErr.message.contains(secretKey))

            val connRes = overloadedClient.testConnection(
                config = ByokRequestConfig(
                    protocol = AiProviderProtocol.ANTHROPIC,
                    baseUrl = "https://api.anthropic.com",
                    modelId = "claude-sonnet-4-5",
                    apiKey = secretKey,
                ),
            )
            assertTrue(connRes is ByokTestConnectionResult.Failure)
            val connErr = (connRes as ByokTestConnectionResult.Failure).error
            assertTrue("Expected ServerError for 529 in testConnection, got $connErr", connErr is ByokClientError.ServerError)
            assertEquals(529, (connErr as ByokClientError.ServerError).statusCode)
            assertFalse(connErr.message.contains(secretKey))
        } finally {
            overloadedClient.close()
        }

        // Standard 401, 403, 429, 500, 400
        val statusCases = listOf(
            HttpStatusCode.Unauthorized to ByokClientError.Unauthorized::class.java,
            HttpStatusCode.Forbidden to ByokClientError.Unauthorized::class.java,
            HttpStatusCode.TooManyRequests to ByokClientError.RateLimited::class.java,
            HttpStatusCode.InternalServerError to ByokClientError.ServerError::class.java,
            HttpStatusCode.BadRequest to ByokClientError.BadRequest::class.java,
        )
        for ((status, expectedClass) in statusCases) {
            val errClient = AnthropicRestClient(
                engine = MockEngine {
                    respond(
                        content = """{"error":{"message":"Error $secretKey"}}""",
                        status = status,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                },
            )
            try {
                val res = errClient.estimateMeal(
                    config = ByokRequestConfig(
                        protocol = AiProviderProtocol.ANTHROPIC,
                        baseUrl = "https://api.anthropic.com",
                        modelId = "claude-haiku-4-5",
                        apiKey = secretKey,
                    ),
                    prompt = "Apple",
                )
                assertTrue(res is ByokEstimateResult.Failure)
                val err = (res as ByokEstimateResult.Failure).error
                assertTrue("Expected ${expectedClass.simpleName} for $status, got $err", expectedClass.isInstance(err))
                assertFalse(err.message.contains(secretKey))
            } finally {
                errClient.close()
            }
        }

        // > 1 MiB response cap
        val oversizedClient = AnthropicRestClient(
            engine = MockEngine {
                respond(
                    content = ByteReadChannel(ByteArray(MAX_RESPONSE_BYTES + 1) { ' '.code.toByte() }),
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            },
        )
        try {
            val res = oversizedClient.estimateMeal(
                config = ByokRequestConfig(
                    protocol = AiProviderProtocol.ANTHROPIC,
                    baseUrl = "https://api.anthropic.com",
                    modelId = "claude-sonnet-4-5",
                    apiKey = secretKey,
                ),
                prompt = "Apple",
            )
            assertTrue(res is ByokEstimateResult.Failure)
            assertTrue((res as ByokEstimateResult.Failure).error is ByokClientError.MalformedResponse)
        } finally {
            oversizedClient.close()
        }
    }

    @Test
    fun testConnection_sendsPingOmitsKeyWhenOptionalAndRejects2xxHtml() = runBlocking {
        var capturedApiKeyHeader: String? = "unexpected"
        var capturedVersionHeader: String? = null
        var capturedBodyText = ""

        val okClient = AnthropicRestClient(
            engine = MockEngine { request ->
                capturedApiKeyHeader = request.headers[AnthropicRestClient.API_KEY_HEADER]
                capturedVersionHeader = request.headers[AnthropicRestClient.ANTHROPIC_VERSION_HEADER]
                capturedBodyText = readRequestBody(request.body)
                respond(
                    content = """{"content":[{"type":"text","text":"pong"}]}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            },
        )
        try {
            val res = okClient.testConnection(
                ByokRequestConfig(
                    protocol = AiProviderProtocol.ANTHROPIC,
                    baseUrl = "http://127.0.0.1:8080",
                    modelId = "claude-sonnet-4-5",
                    apiKey = "",
                    allowLocalHttp = true,
                    requiresApiKey = false,
                ),
            )
            assertEquals(ByokTestConnectionResult.Success, res)
            assertNull(capturedApiKeyHeader)
            assertEquals("2023-06-01", capturedVersionHeader)
            val reqJson = json.parseToJsonElement(capturedBodyText).jsonObject
            assertEquals(8, reqJson["max_tokens"]!!.jsonPrimitive.content.toInt())
            assertEquals("ping", reqJson["messages"]!!.jsonArray[0].jsonObject["content"]!!.jsonArray[0].jsonObject["text"]!!.jsonPrimitive.content)
        } finally {
            okClient.close()
        }

        val htmlClient = AnthropicRestClient(
            engine = MockEngine {
                respond(
                    content = "<html><body>Sign in</body></html>",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "text/html"),
                )
            },
        )
        try {
            val res = htmlClient.testConnection(
                ByokRequestConfig(
                    protocol = AiProviderProtocol.ANTHROPIC,
                    baseUrl = "https://api.anthropic.com",
                    modelId = "claude-sonnet-4-5",
                    apiKey = "sk-ant-valid",
                ),
            )
            assertTrue(res is ByokTestConnectionResult.Failure)
            assertTrue((res as ByokTestConnectionResult.Failure).error is ByokClientError.MalformedResponse)
        } finally {
            htmlClient.close()
        }
    }

    @Test
    fun close_respectsOwnsHttpClientFlag() {
        val sharedHttpClient = createByokHttpClient(MockEngine { respond("{}", HttpStatusCode.OK) })
        val nonOwning = AnthropicRestClient(httpClient = sharedHttpClient, ownsHttpClient = false)
        nonOwning.close()
        val secondRes = runBlocking {
            AnthropicRestClient(httpClient = sharedHttpClient, ownsHttpClient = false).testConnection(
                ByokRequestConfig(
                    protocol = AiProviderProtocol.ANTHROPIC,
                    baseUrl = "https://api.anthropic.com",
                    modelId = "claude-sonnet-4-5",
                    apiKey = "sk-ant-valid",
                ),
            )
        }
        assertEquals(ByokTestConnectionResult.Success, secondRes)
        sharedHttpClient.close()
    }
}
