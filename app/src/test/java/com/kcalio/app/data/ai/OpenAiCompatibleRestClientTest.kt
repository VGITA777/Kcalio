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

class OpenAiCompatibleRestClientTest {

    private val json = Json { ignoreUnknownKeys = true }

    private fun readRequestBody(content: OutgoingContent): String =
        when (content) {
            is TextContent -> content.text
            is OutgoingContent.ByteArrayContent -> content.bytes().decodeToString()
            else -> error("Unexpected OutgoingContent type: ${content::class.simpleName}")
        }

    private fun successResponseJson(contentJsonString: String): String {
        val escaped = contentJsonString.replace("\\", "\\\\").replace("\"", "\\\"")
        return """{"choices":[{"message":{"role":"assistant","content":"$escaped"},"finish_reason":"stop"}]}"""
    }

    @Test
    fun estimateMeal_sendsBearerAuthJsonSchemaSystemPromptAndBase64JpegImageUrl() = runBlocking {
        var capturedUrl = ""
        var capturedMethod: HttpMethod? = null
        var capturedAuthHeader: String? = null
        var capturedBodyText = ""

        val client = OpenAiCompatibleRestClient(
            engine = MockEngine { request ->
                capturedUrl = request.url.toString()
                capturedMethod = request.method
                capturedAuthHeader = request.headers[HttpHeaders.Authorization]
                capturedBodyText = readRequestBody(request.body)
                respond(
                    content = successResponseJson(
                        """{"items":[{"name":"Chicken Rice Bowl","estimatedGrams":320,"kcal":480,"proteinG":34,"carbsG":52,"fatG":14,"servingQuantity":1,"servingUnit":"bowl","assumptions":"1 bowl","confidence":"HIGH"}]}""",
                    ),
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            },
        )
        try {
            val image = EncodedMealImage(
                mimeType = "image/jpeg",
                base64Data = "ZmFrZUpwZWc=",
                widthPx = 640,
                heightPx = 480,
                byteSize = 512,
            )
            val result = client.estimateMeal(
                config = ByokRequestConfig(
                    protocol = AiProviderProtocol.OPENAI_COMPATIBLE,
                    baseUrl = "https://openrouter.ai/api/v1/",
                    modelId = "google/gemini-2.5-flash",
                    apiKey = "sk-or-test-key-1234",
                    requiresApiKey = true,
                ),
                prompt = "Chicken rice bowl",
                image = image,
            )

            assertEquals(HttpMethod.Post, capturedMethod)
            assertEquals("https://openrouter.ai/api/v1/chat/completions", capturedUrl)
            assertEquals("Bearer sk-or-test-key-1234", capturedAuthHeader)

            val reqJson = json.parseToJsonElement(capturedBodyText).jsonObject
            assertEquals("google/gemini-2.5-flash", reqJson["model"]!!.jsonPrimitive.content)
            assertEquals(ESTIMATE_MAX_OUTPUT_TOKENS, reqJson["max_tokens"]!!.jsonPrimitive.content.toInt())
            assertNull(reqJson["max_completion_tokens"])

            val responseFormat = reqJson["response_format"]!!.jsonObject
            assertEquals("json_schema", responseFormat["type"]!!.jsonPrimitive.content)
            val jsonSchemaObj = responseFormat["json_schema"]!!.jsonObject
            assertEquals("true", jsonSchemaObj["strict"]!!.jsonPrimitive.content)

            val messages = reqJson["messages"]!!.jsonArray
            assertEquals("system", messages[0].jsonObject["role"]!!.jsonPrimitive.content)
            assertTrue(messages[0].jsonObject["content"]!!.jsonPrimitive.content.contains("JSON"))

            val userContent = messages[1].jsonObject["content"]!!.jsonArray
            assertEquals("text", userContent[0].jsonObject["type"]!!.jsonPrimitive.content)
            assertEquals("Chicken rice bowl", userContent[0].jsonObject["text"]!!.jsonPrimitive.content)
            assertEquals("image_url", userContent[1].jsonObject["type"]!!.jsonPrimitive.content)
            assertEquals(
                "data:image/jpeg;base64,ZmFrZUpwZWc=",
                userContent[1].jsonObject["image_url"]!!.jsonObject["url"]!!.jsonPrimitive.content,
            )

            assertTrue(result is ByokEstimateResult.Success)
            val item = (result as ByokEstimateResult.Success).result.items.single()
            assertEquals("Chicken Rice Bowl", item.name)
            assertEquals(ConfidenceLevel.HIGH, item.confidence)
        } finally {
            client.close()
        }
    }

    @Test
    fun estimateMeal_keylessLocalOllamaOmitsAuthorizationHeaderAndHandlesTextOnly() = runBlocking {
        var capturedAuthHeader: String? = "unexpected"
        var capturedBodyText = ""
        var capturedUrl = ""

        val client = OpenAiCompatibleRestClient(
            engine = MockEngine { request ->
                capturedUrl = request.url.toString()
                capturedAuthHeader = request.headers[HttpHeaders.Authorization]
                capturedBodyText = readRequestBody(request.body)
                respond(
                    content = successResponseJson(
                        """{"items":[{"name":"Oatmeal","estimatedGrams":200,"kcal":150,"proteinG":5,"carbsG":27,"fatG":3,"assumptions":"plain","confidence":"MEDIUM"}]}""",
                    ),
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            },
        )
        try {
            val result = client.estimateMeal(
                config = ByokRequestConfig(
                    protocol = AiProviderProtocol.OPENAI_COMPATIBLE,
                    baseUrl = "http://127.0.0.1:11434/v1",
                    modelId = "qwen2.5:7b",
                    apiKey = "",
                    allowLocalHttp = true,
                    requiresApiKey = false,
                ),
                prompt = "Oatmeal",
                image = null,
            )

            assertEquals("http://127.0.0.1:11434/v1/chat/completions", capturedUrl)
            assertNull(capturedAuthHeader)
            val reqJson = json.parseToJsonElement(capturedBodyText).jsonObject
            val userContent = reqJson["messages"]!!.jsonArray[1].jsonObject["content"]!!
            assertEquals("Oatmeal", userContent.jsonPrimitive.content)
            assertTrue(result is ByokEstimateResult.Success)
            assertEquals("Oatmeal", (result as ByokEstimateResult.Success).result.items.single().name)
        } finally {
            client.close()
        }
    }

    @Test
    fun estimateMeal_downgradesThreeTiersOn400And422_andPreservesMaxCompletionTokensAcrossDowngrades() = runBlocking {
        // 1. Pure 3-tier downgrade: json_schema -> (400) -> json_object -> (422) -> omitted -> (200)
        val tierRequests = mutableListOf<String>()
        val tierClient = OpenAiCompatibleRestClient(
            engine = MockEngine { request ->
                val body = readRequestBody(request.body)
                tierRequests.add(body)
                when (tierRequests.size) {
                    1 -> respond(
                        content = """{"error":{"message":"json_schema not supported"}}""",
                        status = HttpStatusCode.BadRequest,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    2 -> respond(
                        content = """{"error":{"message":"json_object not supported"}}""",
                        status = HttpStatusCode.UnprocessableEntity,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    else -> respond(
                        content = successResponseJson(
                            """{"items":[{"name":"Tofu Soup","estimatedGrams":250,"kcal":180,"proteinG":14,"carbsG":10,"fatG":8,"assumptions":"1 bowl","confidence":"MEDIUM"}]}""",
                        ),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                }
            },
        )
        try {
            val res = tierClient.estimateMeal(
                config = ByokRequestConfig(
                    protocol = AiProviderProtocol.OPENAI_COMPATIBLE,
                    baseUrl = "https://api.openai.com/v1",
                    modelId = "gpt-4o-mini",
                    apiKey = "sk-tier-key",
                ),
                prompt = "Tofu soup",
            )
            assertTrue(res is ByokEstimateResult.Success)
            assertEquals("Tofu Soup", (res as ByokEstimateResult.Success).result.items.single().name)
            assertEquals(3, tierRequests.size)

            val req1 = json.parseToJsonElement(tierRequests[0]).jsonObject
            val req2 = json.parseToJsonElement(tierRequests[1]).jsonObject
            val req3 = json.parseToJsonElement(tierRequests[2]).jsonObject
            assertEquals("json_schema", req1["response_format"]!!.jsonObject["type"]!!.jsonPrimitive.content)
            assertEquals("json_object", req2["response_format"]!!.jsonObject["type"]!!.jsonPrimitive.content)
            assertFalse(req3.containsKey("response_format"))
        } finally {
            tierClient.close()
        }

        // 2. Stateful max_tokens -> max_completion_tokens preserved across subsequent tier downgrades
        val statefulRequests = mutableListOf<String>()
        val statefulClient = OpenAiCompatibleRestClient(
            engine = MockEngine { request ->
                val body = readRequestBody(request.body)
                statefulRequests.add(body)
                when (statefulRequests.size) {
                    1 -> respond(
                        content = """{"error":{"message":"Unsupported parameter: 'max_tokens' is not supported with this model. Use 'max_completion_tokens' instead."}}""",
                        status = HttpStatusCode.BadRequest,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    2 -> respond(
                        content = """{"error":{"message":"response_format json_schema unsupported"}}""",
                        status = HttpStatusCode.BadRequest,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    3 -> respond(
                        content = """{"error":{"message":"response_format json_object unsupported"}}""",
                        status = HttpStatusCode.UnprocessableEntity,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    else -> respond(
                        content = successResponseJson(
                            """{"items":[{"name":"Steak","estimatedGrams":200,"kcal":450,"proteinG":42,"carbsG":0,"fatG":30,"assumptions":"ribeye","confidence":"HIGH"}]}""",
                        ),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                }
            },
        )
        try {
            val res = statefulClient.estimateMeal(
                config = ByokRequestConfig(
                    protocol = AiProviderProtocol.OPENAI_COMPATIBLE,
                    baseUrl = "https://api.openai.com/v1",
                    modelId = "o3-mini",
                    apiKey = "sk-o3-key",
                ),
                prompt = "Steak",
            )
            assertTrue(res is ByokEstimateResult.Success)
            assertEquals(4, statefulRequests.size)

            val r1 = json.parseToJsonElement(statefulRequests[0]).jsonObject
            val r2 = json.parseToJsonElement(statefulRequests[1]).jsonObject
            val r3 = json.parseToJsonElement(statefulRequests[2]).jsonObject
            val r4 = json.parseToJsonElement(statefulRequests[3]).jsonObject

            // Attempt 1: json_schema + max_tokens
            assertEquals("json_schema", r1["response_format"]!!.jsonObject["type"]!!.jsonPrimitive.content)
            assertTrue(r1.containsKey("max_tokens"))
            assertFalse(r1.containsKey("max_completion_tokens"))

            // Attempt 2: same tier (json_schema) + max_completion_tokens
            assertEquals("json_schema", r2["response_format"]!!.jsonObject["type"]!!.jsonPrimitive.content)
            assertFalse(r2.containsKey("max_tokens"))
            assertEquals(ESTIMATE_MAX_OUTPUT_TOKENS, r2["max_completion_tokens"]!!.jsonPrimitive.content.toInt())

            // Attempt 3: downgraded to json_object, STILL preserves max_completion_tokens
            assertEquals("json_object", r3["response_format"]!!.jsonObject["type"]!!.jsonPrimitive.content)
            assertFalse(r3.containsKey("max_tokens"))
            assertEquals(ESTIMATE_MAX_OUTPUT_TOKENS, r3["max_completion_tokens"]!!.jsonPrimitive.content.toInt())

            // Attempt 4: downgraded to NONE (no response_format), STILL preserves max_completion_tokens
            assertFalse(r4.containsKey("response_format"))
            assertFalse(r4.containsKey("max_tokens"))
            assertEquals(ESTIMATE_MAX_OUTPUT_TOKENS, r4["max_completion_tokens"]!!.jsonPrimitive.content.toInt())
        } finally {
            statefulClient.close()
        }
    }

    @Test
    fun estimateMeal_extractsArrayOfPartsContentAndStripsMarkdownFences() = runBlocking {
        val client = OpenAiCompatibleRestClient(
            engine = MockEngine {
                respond(
                    content = """
                        {
                          "choices": [
                            {
                              "message": {
                                "role": "assistant",
                                "content": [
                                  {"type": "reasoning", "text": "thinking..."},
                                  {"type": "text", "text": "```json\n{\"items\":[{\"name\":\"Salmon\","},
                                  {"type": "output_text", "text": "\"estimatedGrams\":150,\"kcal\":310,\"proteinG\":30,\"carbsG\":0,\"fatG\":20,\"assumptions\":\"baked\",\"confidence\":\"HIGH\"}]}\n```"}
                                ]
                              }
                            }
                          ]
                        }
                    """.trimIndent(),
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            },
        )
        try {
            val res = client.estimateMeal(
                config = ByokRequestConfig(
                    protocol = AiProviderProtocol.OPENAI_COMPATIBLE,
                    baseUrl = "https://api.openai.com/v1",
                    modelId = "gpt-4o",
                    apiKey = "sk-array-key",
                ),
                prompt = "Baked salmon",
            )
            assertTrue(res is ByokEstimateResult.Success)
            val item = (res as ByokEstimateResult.Success).result.items.single()
            assertEquals("Salmon", item.name)
            assertEquals(150.0, item.estimatedGrams, 1e-6)
        } finally {
            client.close()
        }
    }

    @Test
    fun estimateMeal_mapsErrorsRedactsApiKeyAndEnforcesSizeCap() = runBlocking {
        val secretKey = "sk-leak-probe-9999"
        val errorStatuses = listOf(
            HttpStatusCode.Unauthorized to ByokClientError.Unauthorized::class.java,
            HttpStatusCode.Forbidden to ByokClientError.Unauthorized::class.java,
            HttpStatusCode.TooManyRequests to ByokClientError.RateLimited::class.java,
            HttpStatusCode.ServiceUnavailable to ByokClientError.ServerError::class.java,
            HttpStatusCode.BadRequest to ByokClientError.BadRequest::class.java,
        )
        for ((status, expectedClass) in errorStatuses) {
            val errClient = OpenAiCompatibleRestClient(
                engine = MockEngine {
                    respond(
                        content = """{"error":{"message":"Failure for $secretKey"}}""",
                        status = status,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                },
            )
            try {
                val res = errClient.estimateMeal(
                    config = ByokRequestConfig(
                        protocol = AiProviderProtocol.OPENAI_COMPATIBLE,
                        baseUrl = "https://api.openai.com/v1",
                        modelId = "gpt-4o-mini",
                        apiKey = secretKey,
                    ),
                    prompt = "apple",
                )
                assertTrue(res is ByokEstimateResult.Failure)
                val err = (res as ByokEstimateResult.Failure).error
                assertTrue("Expected ${expectedClass.simpleName} for $status, got $err", expectedClass.isInstance(err))
                assertFalse(err.message.contains(secretKey))
            } finally {
                errClient.close()
            }
        }

        // Oversized >1 MiB body -> MalformedResponse
        val oversizedClient = OpenAiCompatibleRestClient(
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
                    protocol = AiProviderProtocol.OPENAI_COMPATIBLE,
                    baseUrl = "https://api.openai.com/v1",
                    modelId = "gpt-4o-mini",
                    apiKey = secretKey,
                ),
                prompt = "apple",
            )
            assertTrue(res is ByokEstimateResult.Failure)
            assertTrue((res as ByokEstimateResult.Failure).error is ByokClientError.MalformedResponse)
        } finally {
            oversizedClient.close()
        }
    }

    @Test
    fun testConnection_supportsKeylessMaxCompletionTokensRetryAndRejects2xxHtml() = runBlocking {
        // 1. Keyless + max_tokens -> max_completion_tokens retry
        val bodies = mutableListOf<String>()
        var sawAuthHeader = false
        val retryClient = OpenAiCompatibleRestClient(
            engine = MockEngine { request ->
                if (request.headers[HttpHeaders.Authorization] != null) sawAuthHeader = true
                bodies.add(readRequestBody(request.body))
                if (bodies.size == 1) {
                    respond(
                        content = """{"error":{"message":"Use max_completion_tokens instead of max_tokens"}}""",
                        status = HttpStatusCode.BadRequest,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                } else {
                    respond(
                        content = """{"choices":[{"message":{"role":"assistant","content":"pong"}}]}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                }
            },
        )
        try {
            val res = retryClient.testConnection(
                ByokRequestConfig(
                    protocol = AiProviderProtocol.OPENAI_COMPATIBLE,
                    baseUrl = "http://127.0.0.1:11434/v1",
                    modelId = "qwen2.5:7b",
                    apiKey = "",
                    allowLocalHttp = true,
                    requiresApiKey = false,
                ),
            )
            assertEquals(ByokTestConnectionResult.Success, res)
            assertFalse(sawAuthHeader)
            assertEquals(2, bodies.size)
            val firstReq = json.parseToJsonElement(bodies[0]).jsonObject
            val secondReq = json.parseToJsonElement(bodies[1]).jsonObject
            assertEquals(8, firstReq["max_tokens"]!!.jsonPrimitive.content.toInt())
            assertEquals(8, secondReq["max_completion_tokens"]!!.jsonPrimitive.content.toInt())
            assertFalse(secondReq.containsKey("max_tokens"))
        } finally {
            retryClient.close()
        }

        // 2. 2xx HTML captive portal rejected as MalformedResponse
        val htmlClient = OpenAiCompatibleRestClient(
            engine = MockEngine {
                respond(
                    content = "<html><body>Captive Portal Login</body></html>",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "text/html"),
                )
            },
        )
        try {
            val res = htmlClient.testConnection(
                ByokRequestConfig(
                    protocol = AiProviderProtocol.OPENAI_COMPATIBLE,
                    baseUrl = "https://api.openai.com/v1",
                    modelId = "gpt-4o-mini",
                    apiKey = "sk-test",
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
        val nonOwning = OpenAiCompatibleRestClient(httpClient = sharedHttpClient, ownsHttpClient = false)
        nonOwning.close()
        // Shared client remains usable when non-owning wrapper closes
        val secondRes = runBlocking {
            val secondWrapper = OpenAiCompatibleRestClient(httpClient = sharedHttpClient, ownsHttpClient = false)
            secondWrapper.testConnection(
                ByokRequestConfig(
                    protocol = AiProviderProtocol.OPENAI_COMPATIBLE,
                    baseUrl = "https://api.openai.com/v1",
                    modelId = "gpt-4o-mini",
                    apiKey = "sk-test",
                ),
            )
        }
        assertEquals(ByokTestConnectionResult.Success, secondRes)
        sharedHttpClient.close()
    }
}
