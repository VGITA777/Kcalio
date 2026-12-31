package com.kcalio.app.data.ai

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.kcalio.app.data.local.preferences.UserPreferencesStore
import com.kcalio.app.data.local.security.ApiKeyStatus
import com.kcalio.app.data.local.security.ApiKeyStore
import com.kcalio.app.data.local.user.UserDatabaseHolder
import com.kcalio.app.data.repository.RoomAiUsageRepository
import com.kcalio.app.domain.model.AiEstimateOutcome
import com.kcalio.app.domain.model.AiFallbackReason
import com.kcalio.app.domain.model.AiProviderPreset
import com.kcalio.app.domain.model.AiProviderProtocol
import com.kcalio.app.domain.model.AiRoutingMode
import com.kcalio.app.domain.model.AiSource
import com.kcalio.app.domain.model.ConfidenceLevel
import com.kcalio.app.domain.model.GeminiModelPreset
import com.kcalio.app.domain.model.NanoFeatureStatus
import com.kcalio.app.domain.model.ParsedFoodItem
import com.kcalio.app.domain.model.ParsedMealResult
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.network.sockets.SocketTimeoutException
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import io.ktor.utils.io.ByteReadChannel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.io.Buffer
import kotlinx.io.Source
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.BufferedInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.channels.UnresolvedAddressException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

class ByokGeminiRestClientTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val json = Json { ignoreUnknownKeys = true }

    private fun readRequestBody(content: OutgoingContent): String =
        when (content) {
            is TextContent -> content.text
            is OutgoingContent.ByteArrayContent -> content.bytes().decodeToString()
            else -> error("Unexpected OutgoingContent type: ${content::class.simpleName}")
        }

    private fun geminiConfig(
        modelId: String = GeminiModelPreset.GEMINI_HELIUM.modelId,
        apiKey: String = "valid-key",
        baseUrl: String = ByokGeminiRestClient.DEFAULT_BASE_URL,
        allowLocalHttp: Boolean = false,
        enableGoogleSearchGrounding: Boolean = false,
        requiresApiKey: Boolean = true,
    ) = ByokRequestConfig(
        protocol = AiProviderProtocol.GEMINI,
        baseUrl = baseUrl,
        modelId = modelId,
        apiKey = apiKey,
        allowLocalHttp = allowLocalHttp,
        enableGoogleSearchGrounding = enableGoogleSearchGrounding,
        requiresApiKey = requiresApiKey,
    )

    @Test
    fun estimateMealSendsExpectedHeadersSchemaModelGroundingAndImage() = runBlocking {
        var capturedUrl = ""
        var capturedMethod: HttpMethod? = null
        var capturedApiKeyHeader: String? = null
        var capturedBodyText = ""

        val mockEngine = MockEngine { request ->
            capturedUrl = request.url.toString()
            capturedMethod = request.method
            capturedApiKeyHeader = request.headers[ByokGeminiRestClient.API_KEY_HEADER]
            capturedBodyText = readRequestBody(request.body)

            respond(
                content = """
                    {
                      "candidates": [
                        {
                          "content": {
                            "role": "model",
                            "parts": [
                              {
                                "text": "{\"items\":[{\"name\":\"Grilled Chicken Breast\",\"estimatedGrams\":150.0,\"kcal\":247.5,\"proteinG\":46.5,\"carbsG\":0.0,\"fatG\":5.4,\"assumptions\":\"Skinless grilled breast\",\"confidence\":\"HIGH\"}]}"
                              }
                            ]
                          },
                          "finishReason": "STOP"
                        }
                      ],
                      "usageMetadata": { "totalTokenCount": 120 },
                      "modelVersion": "gemini-3.6-flash"
                    }
                """.trimIndent(),
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }

        val client = ByokGeminiRestClient(engine = mockEngine)
        try {
            val image = EncodedMealImage(
                mimeType = "image/jpeg",
                base64Data = "ZmFrZUJhc2U2NA==",
                widthPx = 800,
                heightPx = 600,
                byteSize = 1024,
            )

            val result = client.estimateMeal(
                config = geminiConfig(
                    modelId = GeminiModelPreset.GEMINI_3_6_FLASH.modelId,
                    apiKey = "secret-byok-key-123",
                    enableGoogleSearchGrounding = true,
                ),
                prompt = "Grilled chicken breast",
                image = image,
            )

            assertEquals(HttpMethod.Post, capturedMethod)
            assertEquals(
                "https://generativelanguage.googleapis.com/v1beta/models/gemini-3.6-flash:generateContent",
                capturedUrl,
            )
            assertFalse(capturedUrl.contains("?key="))
            assertEquals("secret-byok-key-123", capturedApiKeyHeader)
            assertFalse(client.toString().contains("secret-byok-key-123"))

            val reqJson = json.parseToJsonElement(capturedBodyText).jsonObject
            val genConfig = reqJson["generationConfig"]!!.jsonObject
            assertEquals("application/json", genConfig["responseMimeType"]!!.jsonPrimitive.content)
            val maxOutputTokens = genConfig["maxOutputTokens"]?.jsonPrimitive?.content?.toIntOrNull()
            assertEquals(ESTIMATE_MAX_OUTPUT_TOKENS, maxOutputTokens)
            val schema = genConfig["responseJsonSchema"]!!.jsonObject
            assertEquals("object", schema["type"]!!.jsonPrimitive.content)
            val itemSchema = schema["properties"]!!.jsonObject["items"]!!.jsonObject["items"]!!.jsonObject
            val itemProps = itemSchema["properties"]!!.jsonObject
            assertTrue(itemProps.containsKey("name"))
            assertTrue(itemProps.containsKey("estimatedGrams"))
            assertTrue(itemProps.containsKey("kcal"))
            assertTrue(itemProps.containsKey("proteinG"))
            assertTrue(itemProps.containsKey("carbsG"))
            assertTrue(itemProps.containsKey("fatG"))
            assertTrue(itemProps.containsKey("servingQuantity"))
            assertTrue(itemProps.containsKey("servingUnit"))
            assertTrue(itemProps.containsKey("assumptions"))
            assertTrue(itemProps.containsKey("confidence"))

            assertEquals(0.1, itemProps["estimatedGrams"]!!.jsonObject["minimum"]!!.jsonPrimitive.content.toDouble(), 1e-9)
            assertEquals(0.0, itemProps["kcal"]!!.jsonObject["minimum"]!!.jsonPrimitive.content.toDouble(), 1e-9)
            assertEquals(0.0, itemProps["proteinG"]!!.jsonObject["minimum"]!!.jsonPrimitive.content.toDouble(), 1e-9)
            assertEquals(0.0, itemProps["carbsG"]!!.jsonObject["minimum"]!!.jsonPrimitive.content.toDouble(), 1e-9)
            assertEquals(0.0, itemProps["fatG"]!!.jsonObject["minimum"]!!.jsonPrimitive.content.toDouble(), 1e-9)
            assertEquals(0.01, itemProps["servingQuantity"]!!.jsonObject["minimum"]!!.jsonPrimitive.content.toDouble(), 1e-9)
            val confidenceEnum = itemProps["confidence"]!!.jsonObject["enum"]!!.jsonArray.map { it.jsonPrimitive.content }
            assertEquals(listOf("HIGH", "MEDIUM", "LOW"), confidenceEnum)

            val requiredFields = itemSchema["required"]!!.jsonArray.map { it.jsonPrimitive.content }
            assertEquals(
                listOf("name", "estimatedGrams", "kcal", "proteinG", "carbsG", "fatG", "assumptions", "confidence"),
                requiredFields,
            )
            assertFalse(requiredFields.contains("servingQuantity"))
            assertFalse(requiredFields.contains("servingUnit"))
            assertEquals(listOf("items"), schema["required"]!!.jsonArray.map { it.jsonPrimitive.content })

            val systemText = reqJson["systemInstruction"]!!.jsonObject["parts"]!!
                .jsonArray[0].jsonObject["text"]!!.jsonPrimitive.content
            assertTrue(systemText.contains("servingQuantity"))
            assertTrue(systemText.contains("servingUnit"))

            val tools = reqJson["tools"]!!.jsonArray
            assertEquals(1, tools.size)
            assertTrue(tools[0].jsonObject.containsKey("google_search"))

            val parts = reqJson["contents"]!!.jsonArray[0].jsonObject["parts"]!!.jsonArray
            assertEquals(2, parts.size)
            assertEquals("Grilled chicken breast", parts[0].jsonObject["text"]!!.jsonPrimitive.content)
            val inlineData = parts[1].jsonObject["inlineData"]!!.jsonObject
            assertEquals("image/jpeg", inlineData["mimeType"]!!.jsonPrimitive.content)
            assertEquals("ZmFrZUJhc2U2NA==", inlineData["data"]!!.jsonPrimitive.content)

            assertTrue(result is ByokEstimateResult.Success)
            val meal = (result as ByokEstimateResult.Success).result
            assertEquals(1, meal.items.size)
            assertEquals("Grilled Chicken Breast", meal.items[0].name)
            assertEquals(150.0, meal.items[0].estimatedGrams, 1e-6)
            assertEquals(247.5, meal.items[0].kcal, 1e-6)
            assertEquals(46.5, meal.items[0].proteinG, 1e-6)
            assertEquals(0.0, meal.items[0].carbsG, 1e-6)
            assertEquals(5.4, meal.items[0].fatG, 1e-6)
            assertEquals(ConfidenceLevel.HIGH, meal.items[0].confidence)
        } finally {
            client.close()
        }
    }

    @Test
    fun estimateMeal_supportsKeylessCustomGeminiProxyAndOmitsApiKeyHeader() = runBlocking {
        var capturedApiKeyHeader: String? = "unexpected"
        var capturedUrl = ""
        val client = ByokGeminiRestClient(
            engine = MockEngine { request ->
                capturedUrl = request.url.toString()
                capturedApiKeyHeader = request.headers[ByokGeminiRestClient.API_KEY_HEADER]
                respond(
                    content = """{"candidates":[{"content":{"parts":[{"text":"{\"items\":[{\"name\":\"Mango\",\"estimatedGrams\":150,\"kcal\":90,\"proteinG\":1.2,\"carbsG\":22,\"fatG\":0.5,\"assumptions\":\"sliced\",\"confidence\":\"HIGH\"}]}"}]}}]}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            },
        )
        try {
            val res = client.estimateMeal(
                config = geminiConfig(
                    baseUrl = "http://127.0.0.1:8080/proxy/",
                    modelId = "gemini-2.5-flash",
                    apiKey = "",
                    allowLocalHttp = true,
                    requiresApiKey = false,
                ),
                prompt = "mango",
            )
            assertEquals("http://127.0.0.1:8080/proxy/v1beta/models/gemini-2.5-flash:generateContent", capturedUrl)
            assertNull(capturedApiKeyHeader)
            assertTrue(res is ByokEstimateResult.Success)
            assertEquals("Mango", (res as ByokEstimateResult.Success).result.items.single().name)

            val connRes = client.testConnection(
                geminiConfig(
                    baseUrl = "http://127.0.0.1:8080/proxy",
                    modelId = "gemini-2.5-flash",
                    apiKey = "",
                    allowLocalHttp = true,
                    requiresApiKey = false,
                ),
            )
            assertEquals(ByokTestConnectionResult.Success, connRes)
            assertNull(capturedApiKeyHeader)
        } finally {
            client.close()
        }
    }

    @Test
    fun estimateMealOmitsToolsAndInlineDataWhenDisabledAndAbsent() = runBlocking {
        var capturedBodyText = ""
        var capturedUrl = ""

        val mockEngine = MockEngine { request ->
            capturedUrl = request.url.toString()
            capturedBodyText = readRequestBody(request.body)
            respond(
                content = """
                    {
                      "candidates": [
                        {
                          "content": {
                            "parts": [
                              {
                                "text": "```json\n{\"items\":[{\"name\":\"Oatmeal\",\"estimatedGrams\":250,\"kcal\":170,\"proteinG\":6,\"carbsG\":29,\"fatG\":3.5,\"assumptions\":\"Cooked with water\",\"confidence\":\"MEDIUM\"}]}\n```"
                              }
                            ]
                          }
                        }
                      ]
                    }
                """.trimIndent(),
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }

        val client = ByokGeminiRestClient(engine = mockEngine)
        try {
            val result = client.estimateMeal(
                config = geminiConfig(
                    modelId = "custom-gemini-model_1.0",
                    apiKey = "key-abc",
                    enableGoogleSearchGrounding = false,
                ),
                prompt = "bowl of oatmeal",
                image = null,
            )

            assertEquals(
                "https://generativelanguage.googleapis.com/v1beta/models/custom-gemini-model_1.0:generateContent",
                capturedUrl,
            )
            val reqJson = json.parseToJsonElement(capturedBodyText).jsonObject
            assertFalse(reqJson.containsKey("tools"))
            val parts = reqJson["contents"]!!.jsonArray[0].jsonObject["parts"]!!.jsonArray
            assertEquals(1, parts.size)
            assertFalse(parts[0].jsonObject.containsKey("inlineData"))

            assertTrue(result is ByokEstimateResult.Success)
            val item = (result as ByokEstimateResult.Success).result.items.single()
            assertEquals("Oatmeal", item.name)
            assertEquals(ConfidenceLevel.MEDIUM, item.confidence)
        } finally {
            client.close()
        }
    }

    @Test
    fun estimateMealHandlesBlankInputBlankApiKeyImageOnlyDefaultPromptAndMultiPartConcatenation() = runBlocking {
        var capturedBodyText = ""
        var requestCount = 0
        val client = ByokGeminiRestClient(
            engine = MockEngine { request ->
                requestCount++
                capturedBodyText = readRequestBody(request.body)
                respond(
                    content = """
                        {
                          "candidates": [
                            {
                              "content": {
                                "parts": [
                                  { "text": "{\"items\":[{\"name\":\"Taco\"," },
                                  { "text": "\"estimatedGrams\":120,\"kcal\":240,\"proteinG\":11,\"carbsG\":22,\"fatG\":12,\"assumptions\":\"1 taco\",\"confidence\":\"HIGH\"}]}" }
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
            val blankInputResult = client.estimateMeal(geminiConfig(), "   ", image = null)
            assertTrue(blankInputResult is ByokEstimateResult.Failure)
            val blankErr = (blankInputResult as ByokEstimateResult.Failure).error
            assertTrue(blankErr is ByokClientError.BadRequest)
            assertEquals(400, (blankErr as ByokClientError.BadRequest).statusCode)

            val blankKeyEst = client.estimateMeal(geminiConfig(apiKey = "   ", requiresApiKey = true), "taco")
            assertTrue(blankKeyEst is ByokEstimateResult.Failure)
            val blankKeyErr = (blankKeyEst as ByokEstimateResult.Failure).error
            assertTrue(blankKeyErr is ByokClientError.Unauthorized)
            assertEquals(401, (blankKeyErr as ByokClientError.Unauthorized).statusCode)

            val blankKeyConn = client.testConnection(geminiConfig(apiKey = "   ", requiresApiKey = true))
            assertTrue(blankKeyConn is ByokTestConnectionResult.Failure)
            val blankKeyConnErr = (blankKeyConn as ByokTestConnectionResult.Failure).error
            assertTrue(blankKeyConnErr is ByokClientError.Unauthorized)
            assertEquals(401, (blankKeyConnErr as ByokClientError.Unauthorized).statusCode)
            assertEquals(0, requestCount)

            val image = EncodedMealImage("image/jpeg", "ZmFrZQ==", 200, 200, 64)
            val imgOnlyResult = client.estimateMeal(geminiConfig(), "   ", image = image)
            assertEquals(1, requestCount)
            val reqJson = json.parseToJsonElement(capturedBodyText).jsonObject
            val reqParts = reqJson["contents"]!!.jsonArray[0].jsonObject["parts"]!!.jsonArray
            assertEquals(2, reqParts.size)
            assertTrue(reqParts[0].jsonObject["text"]!!.jsonPrimitive.content.contains("Identify all foods"))
            assertTrue(imgOnlyResult is ByokEstimateResult.Success)
            assertEquals("Taco", (imgOnlyResult as ByokEstimateResult.Success).result.items.single().name)
        } finally {
            client.close()
        }
    }

    @Test
    fun estimateMealRejectsInvalidModelIdAndDisallowedEndpointWithoutIssuingHttpRequest() = runBlocking {
        var requestCount = 0
        val mockEngine = MockEngine {
            requestCount++
            respond("", HttpStatusCode.OK)
        }
        val client = ByokGeminiRestClient(engine = mockEngine)
        try {
            val badModelRes = client.estimateMeal(
                config = geminiConfig(modelId = "../evil?key=hack"),
                prompt = "banana",
            )
            assertEquals(0, requestCount)
            assertTrue(badModelRes is ByokEstimateResult.Failure)
            val modelErr = (badModelRes as ByokEstimateResult.Failure).error
            assertTrue(modelErr is ByokClientError.BadRequest)
            assertEquals(400, (modelErr as ByokClientError.BadRequest).statusCode)

            val badEndpointRes = client.estimateMeal(
                config = geminiConfig(baseUrl = "http://127.0.0.1:8080", allowLocalHttp = false),
                prompt = "banana",
            )
            assertEquals(0, requestCount)
            assertTrue(badEndpointRes is ByokEstimateResult.Failure)
            assertTrue((badEndpointRes as ByokEstimateResult.Failure).error is ByokClientError.BadRequest)
        } finally {
            client.close()
        }
    }

    @Test
    fun estimateMealMapsHttpErrorsAndHtmlBodiesCleanlyWithStatusCodes() = runBlocking {
        val statusCases = listOf(
            HttpStatusCode.Unauthorized to ByokClientError.Unauthorized::class.java,
            HttpStatusCode.Forbidden to ByokClientError.Unauthorized::class.java,
            HttpStatusCode.TooManyRequests to ByokClientError.RateLimited::class.java,
            HttpStatusCode.InternalServerError to ByokClientError.ServerError::class.java,
            HttpStatusCode.ServiceUnavailable to ByokClientError.ServerError::class.java,
            HttpStatusCode.BadRequest to ByokClientError.BadRequest::class.java,
        )

        for ((status, expectedClass) in statusCases) {
            val jsonClient = ByokGeminiRestClient(
                engine = MockEngine {
                    respond(
                        content = """{"error":{"code":${status.value},"message":"Server error with secret-key-999"}}""",
                        status = status,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                },
            )
            try {
                val result = jsonClient.estimateMeal(
                    config = geminiConfig(apiKey = "secret-key-999"),
                    prompt = "apple",
                )
                assertTrue("Expected failure for $status", result is ByokEstimateResult.Failure)
                val error = (result as ByokEstimateResult.Failure).error
                assertTrue("Expected ${expectedClass.simpleName} for $status, got $error", expectedClass.isInstance(error))
                when (error) {
                    is ByokClientError.Unauthorized -> assertEquals(status.value, error.statusCode)
                    is ByokClientError.ServerError -> assertEquals(status.value, error.statusCode)
                    is ByokClientError.BadRequest -> assertEquals(status.value, error.statusCode)
                    else -> Unit
                }
                assertFalse("API key must never leak in error message", error.message.contains("secret-key-999"))
            } finally {
                jsonClient.close()
            }

            val htmlClient = ByokGeminiRestClient(
                engine = MockEngine {
                    respond(
                        content = "<html><body><h1>${status.value}</h1><p>secret-key-999</p></body></html>",
                        status = status,
                        headers = headersOf(HttpHeaders.ContentType, "text/html"),
                    )
                },
            )
            try {
                val htmlEst = htmlClient.estimateMeal(geminiConfig(apiKey = "secret-key-999"), "apple")
                assertTrue(htmlEst is ByokEstimateResult.Failure)
                val htmlErr = (htmlEst as ByokEstimateResult.Failure).error
                assertTrue("Expected ${expectedClass.simpleName} for HTML $status, got $htmlErr", expectedClass.isInstance(htmlErr))
                assertFalse(htmlErr.message.contains("secret-key-999"))

                val htmlConn = htmlClient.testConnection(geminiConfig(apiKey = "secret-key-999"))
                assertTrue(htmlConn is ByokTestConnectionResult.Failure)
                val htmlConnErr = (htmlConn as ByokTestConnectionResult.Failure).error
                assertTrue(expectedClass.isInstance(htmlConnErr))
                assertFalse(htmlConnErr.message.contains("secret-key-999"))
            } finally {
                htmlClient.close()
            }
        }
    }

    @Test
    fun estimateMealMapsNetworkTimeoutUnresolvedAndIllegalArgumentExceptions() = runBlocking {
        val networkExceptions = listOf(
            IOException("No route to host secret-key-abc"),
            HttpRequestTimeoutException("https://example.com", 45_000L),
            SocketTimeoutException("Read timed out"),
            ConnectTimeoutException("Connect timed out"),
            UnresolvedAddressException(),
        )
        for (ex in networkExceptions) {
            val client = ByokGeminiRestClient(engine = MockEngine { throw ex })
            try {
                val result = client.estimateMeal(geminiConfig(apiKey = "secret-key-abc"), "pasta")
                assertTrue("Expected Failure for ${ex::class.simpleName}", result is ByokEstimateResult.Failure)
                val err = (result as ByokEstimateResult.Failure).error
                assertTrue("Expected NetworkError for ${ex::class.simpleName}, got $err", err is ByokClientError.NetworkError)
                assertFalse(err.message.contains("secret-key-abc"))
            } finally {
                client.close()
            }
        }

        val headerErrClient = ByokGeminiRestClient(
            engine = MockEngine { throw IllegalArgumentException("Invalid header value secret-key-abc") },
        )
        try {
            val res = headerErrClient.estimateMeal(geminiConfig(apiKey = "secret-key-abc"), "pasta")
            assertTrue(res is ByokEstimateResult.Failure)
            val err = (res as ByokEstimateResult.Failure).error
            assertTrue(err is ByokClientError.Unauthorized)
            assertEquals(401, (err as ByokClientError.Unauthorized).statusCode)
            assertFalse(err.message.contains("secret-key-abc"))
        } finally {
            headerErrClient.close()
        }

        val configErrClient = ByokGeminiRestClient(
            engine = MockEngine { throw IllegalArgumentException("Malformed URL configuration") },
        )
        try {
            val res = configErrClient.estimateMeal(geminiConfig(apiKey = "secret-key-abc"), "pasta")
            assertTrue(res is ByokEstimateResult.Failure)
            val err = (res as ByokEstimateResult.Failure).error
            assertTrue(err is ByokClientError.BadRequest)
            assertEquals(400, (err as ByokClientError.BadRequest).statusCode)
        } finally {
            configErrClient.close()
        }
    }

    @Test
    fun estimateMealMapsEmbedded200ErrorMalformedAndInvalidResponses() = runBlocking {
        val embedded403Client = ByokGeminiRestClient(
            engine = MockEngine {
                respond(
                    content = """{"error":{"code":403,"message":"Permission denied secret-key-xyz"}}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            },
        )
        try {
            val res = embedded403Client.estimateMeal(geminiConfig(apiKey = "secret-key-xyz"), "rice")
            assertTrue(res is ByokEstimateResult.Failure)
            val err = (res as ByokEstimateResult.Failure).error
            assertTrue(err is ByokClientError.Unauthorized)
            assertEquals(403, (err as ByokClientError.Unauthorized).statusCode)
            assertFalse(err.message.contains("secret-key-xyz"))
        } finally {
            embedded403Client.close()
        }

        val malformedBodies = listOf(
            """{"candidates":[]}""",
            """{"candidates":[{"content":{"parts":[]}}]}""",
            """{"candidates":[{"content":{"parts":[{"text":"not json"}]}}]}""",
            """{"candidates":[{"content":{"parts":[{"text":"{\"items\":[]}"}]}}]}""",
            """{"candidates":[{"content":{"parts":[{"text":"{\"items\":[{\"name\":\"   \",\"estimatedGrams\":100,\"kcal\":100,\"proteinG\":5,\"carbsG\":10,\"fatG\":2,\"assumptions\":\"\",\"confidence\":\"LOW\"}]}"}]}}]}""",
            """{"candidates":[{"content":{"parts":[{"text":"{\"items\":[{\"name\":\"Rice\",\"estimatedGrams\":0,\"kcal\":100,\"proteinG\":2,\"carbsG\":20,\"fatG\":0,\"assumptions\":\"\",\"confidence\":\"LOW\"}]}"}]}}]}""",
            """{"candidates":[{"content":{"parts":[{"text":"{\"items\":[{\"name\":\"Rice\",\"estimatedGrams\":100,\"kcal\":-1,\"proteinG\":2,\"carbsG\":20,\"fatG\":0,\"assumptions\":\"\",\"confidence\":\"LOW\"}]}"}]}}]}""",
            """{"candidates":[{"content":{"parts":[{"text":"{\"items\":[{\"name\":\"Rice\",\"estimatedGrams\":100,\"kcal\":1000000001,\"proteinG\":2,\"carbsG\":20,\"fatG\":0,\"assumptions\":\"\",\"confidence\":\"LOW\"}]}"}]}}]}""",
            """{"candidates":[{"content":{"parts":[{"text":"{\"items\":[{\"name\":\"Toast\",\"estimatedGrams\":60,\"kcal\":160,\"proteinG\":5,\"carbsG\":30,\"fatG\":2,\"servingQuantity\":0,\"servingUnit\":\"slice\",\"assumptions\":\"\",\"confidence\":\"HIGH\"}]}"}]}}]}""",
            """{"candidates":[{"content":{"parts":[{"text":"{\"items\":[{\"name\":\"Toast\",\"estimatedGrams\":60,\"kcal\":160,\"proteinG\":5,\"carbsG\":30,\"fatG\":2,\"servingQuantity\":1000000001,\"servingUnit\":\"slice\",\"assumptions\":\"\",\"confidence\":\"HIGH\"}]}"}]}}]}""",
            """{"candidates":[{"content":{"parts":[{"text":"{\"items\":[{\"name\":\"Toast\",\"estimatedGrams\":60,\"kcal\":160,\"proteinG\":5,\"carbsG\":30,\"fatG\":2,\"servingQuantity\":2,\"servingUnit\":\"slice\\u0000\",\"assumptions\":\"\",\"confidence\":\"HIGH\"}]}"}]}}]}""",
            """{"error":{"message":"Generic embedded error"}}""",
            "Sure! Here is JSON:\n{\"items\":[{\"name\":\"Egg\",\"estimatedGrams\":50,\"kcal\":72,\"proteinG\":6,\"carbsG\":0,\"fatG\":5,\"assumptions\":\"\",\"confidence\":\"HIGH\"}]}",
            """{"candidates":[{"content":{"parts":[{"text":"{\"items\":[{\"name\":\"Egg\",\"estimatedGrams\":50,\"kcal\":NaN,\"proteinG\":6,\"carbsG\":0,\"fatG\":5,\"assumptions\":\"\",\"confidence\":\"HIGH\"}]}"}]}}]}""",
            """{"candidates":[{"content":{"parts":[{"text":"{\"items\":[{\"name\":\"Egg\",\"estimatedGrams\":50,\"kcal\":Infinity,\"proteinG\":6,\"carbsG\":0,\"fatG\":5,\"assumptions\":\"\",\"confidence\":\"HIGH\"}]}"}]}}]}""",
            """{"candidates":[{"content":{"parts":[{"text":"{\"items\":[{\"name\":\"Egg\",\"estimatedGrams\":50,\"kcal\":1e309,\"proteinG\":6,\"carbsG\":0,\"fatG\":5,\"assumptions\":\"\",\"confidence\":\"HIGH\"}]}"}]}}]}""",
        )

        for (body in malformedBodies) {
            val client = ByokGeminiRestClient(
                engine = MockEngine {
                    respond(
                        content = body,
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                },
            )
            try {
                val result = client.estimateMeal(geminiConfig(apiKey = "key-123"), "rice")
                assertTrue("Expected Failure for body=$body", result is ByokEstimateResult.Failure)
                val error = (result as ByokEstimateResult.Failure).error
                assertTrue("Expected MalformedResponse for body=$body, got $error", error is ByokClientError.MalformedResponse)
            } finally {
                client.close()
            }
        }
    }

    @Test
    fun estimateMealAndTestConnectionRethrowCancellationException() = runBlocking {
        val client = ByokGeminiRestClient(
            engine = MockEngine { throw CancellationException("Cancelled") },
        )
        try {
            try {
                client.estimateMeal(geminiConfig(), "toast")
                fail("Expected CancellationException from estimateMeal")
            } catch (_: CancellationException) {
            }

            try {
                client.testConnection(geminiConfig())
                fail("Expected CancellationException from testConnection")
            } catch (_: CancellationException) {
            }
        } finally {
            client.close()
        }
    }

    @Test
    fun thinkingModel200WithoutPartsSucceedsInTestConnectionWithPingPayloadAndFailsInEstimateMeal() = runBlocking {
        var capturedBodyText = ""
        var capturedApiKey: String? = null
        val thinkingModelBody = """
            {
              "candidates": [
                {
                  "content": {
                    "role": "model"
                  },
                  "finishReason": "MAX_TOKENS"
                }
              ]
            }
        """.trimIndent()
        val client = ByokGeminiRestClient(
            engine = MockEngine { request ->
                capturedApiKey = request.headers[ByokGeminiRestClient.API_KEY_HEADER]
                capturedBodyText = readRequestBody(request.body)
                respond(
                    content = thinkingModelBody,
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            },
        )
        try {
            val testResult = client.testConnection(
                geminiConfig(
                    modelId = GeminiModelPreset.GEMINI_3_5_FLASH_LITE.modelId,
                    apiKey = "test-key-xyz",
                ),
            )
            assertEquals(ByokTestConnectionResult.Success, testResult)
            assertEquals("test-key-xyz", capturedApiKey)
            val reqJson = json.parseToJsonElement(capturedBodyText).jsonObject
            val parts = reqJson["contents"]!!.jsonArray[0].jsonObject["parts"]!!.jsonArray
            assertEquals("ping", parts[0].jsonObject["text"]!!.jsonPrimitive.content)
            val genConfig = reqJson["generationConfig"]!!.jsonObject
            assertEquals(8, genConfig["maxOutputTokens"]!!.jsonPrimitive.content.toInt())
            assertEquals(0.0, genConfig["temperature"]!!.jsonPrimitive.content.toDouble(), 1e-6)
            assertNull(reqJson["tools"])

            val estimateResult = client.estimateMeal(
                config = geminiConfig(
                    modelId = GeminiModelPreset.GEMINI_3_5_FLASH_LITE.modelId,
                    apiKey = "test-key-xyz",
                ),
                prompt = "oatmeal",
            )
            assertTrue(estimateResult is ByokEstimateResult.Failure)
            assertTrue((estimateResult as ByokEstimateResult.Failure).error is ByokClientError.MalformedResponse)
        } finally {
            client.close()
        }
    }

    @Test
    fun testConnectionMaps401ApiErrorBodyNetworkTimeoutInvalidModelBlank200AndGarbage200() = runBlocking {
        val unauthorizedClient = ByokGeminiRestClient(
            engine = MockEngine {
                respond(
                    content = """{"error":{"code":401,"message":"API key not valid"}}""",
                    status = HttpStatusCode.Unauthorized,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            },
        )
        try {
            val unauthResult = unauthorizedClient.testConnection(geminiConfig(apiKey = "bad-key"))
            assertTrue(unauthResult is ByokTestConnectionResult.Failure)
            val err = (unauthResult as ByokTestConnectionResult.Failure).error
            assertTrue(err is ByokClientError.Unauthorized)
            assertEquals(401, (err as ByokClientError.Unauthorized).statusCode)
        } finally {
            unauthorizedClient.close()
        }

        val embeddedErrorClient = ByokGeminiRestClient(
            engine = MockEngine {
                respond(
                    content = """{"error":{"code":403,"message":"Forbidden"}}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            },
        )
        try {
            val embeddedResult = embeddedErrorClient.testConnection(geminiConfig(apiKey = "bad-key"))
            assertTrue(embeddedResult is ByokTestConnectionResult.Failure)
            val embeddedErr = (embeddedResult as ByokTestConnectionResult.Failure).error
            assertNotNull(embeddedErr)
            assertTrue(embeddedErr is ByokClientError.Unauthorized)
            assertEquals(403, (embeddedErr as ByokClientError.Unauthorized).statusCode)
        } finally {
            embeddedErrorClient.close()
        }

        var calls = 0
        val modelClient = ByokGeminiRestClient(
            engine = MockEngine {
                calls++
                respond("{}", HttpStatusCode.OK)
            },
        )
        try {
            val invalidModelResult = modelClient.testConnection(geminiConfig(modelId = "../evil?key=stolen"))
            assertTrue(invalidModelResult is ByokTestConnectionResult.Failure)
            val err = (invalidModelResult as ByokTestConnectionResult.Failure).error
            assertTrue(err is ByokClientError.BadRequest)
            assertEquals(400, (err as ByokClientError.BadRequest).statusCode)
            assertEquals(0, calls)
        } finally {
            modelClient.close()
        }

        for (ex in listOf(
            IOException("Network down secret-key-1"),
            HttpRequestTimeoutException("https://example.com", 45_000L),
            SocketTimeoutException("Read timeout"),
            ConnectTimeoutException("Connect timeout"),
            UnresolvedAddressException(),
        )) {
            val netClient = ByokGeminiRestClient(engine = MockEngine { throw ex })
            try {
                val res = netClient.testConnection(geminiConfig(apiKey = "secret-key-1"))
                assertTrue("Expected Failure for ${ex::class.simpleName}", res is ByokTestConnectionResult.Failure)
                val err = (res as ByokTestConnectionResult.Failure).error
                assertTrue(err is ByokClientError.NetworkError)
                assertFalse(err.message.contains("secret-key-1"))
            } finally {
                netClient.close()
            }
        }

        val blank200Client = ByokGeminiRestClient(
            engine = MockEngine {
                respond(content = "   ", status = HttpStatusCode.OK)
            },
        )
        try {
            assertEquals(ByokTestConnectionResult.Success, blank200Client.testConnection(geminiConfig()))
        } finally {
            blank200Client.close()
        }

        val garbage200Client = ByokGeminiRestClient(
            engine = MockEngine {
                respond(content = "<html>not json</html>", status = HttpStatusCode.OK)
            },
        )
        try {
            val res = garbage200Client.testConnection(geminiConfig())
            assertTrue(res is ByokTestConnectionResult.Failure)
            assertTrue((res as ByokTestConnectionResult.Failure).error is ByokClientError.MalformedResponse)
        } finally {
            garbage200Client.close()
        }
    }

    @Test
    fun controlCharAndNonAsciiApiKeysReturnUnauthorizedWithoutThrowingOrLeaking() = runBlocking {
        var requestCount = 0
        val client = ByokGeminiRestClient(
            engine = MockEngine {
                requestCount++
                respond("", HttpStatusCode.OK)
            },
        )
        try {
            val badKeys = listOf(
                "AIzaSecretLeakProbe1234\nX-Injected: true",
                "AIzaSecretLeakProbe1234\rInjected",
                "AIzaSecretLeakProbe1234\u0000Mid",
                "AIzaSecretLeakProbe1234 withspace",
                "AIzaSecretLeakProbe1234\u00E9",
            )
            for (badKey in badKeys) {
                val estimateResult = client.estimateMeal(geminiConfig(apiKey = badKey), "apple")
                assertTrue("Expected Failure for bad key", estimateResult is ByokEstimateResult.Failure)
                val estimateError = (estimateResult as ByokEstimateResult.Failure).error
                assertTrue(estimateError is ByokClientError.Unauthorized)
                assertEquals(401, (estimateError as ByokClientError.Unauthorized).statusCode)
                assertFalse(estimateError.message.contains("AIzaSecretLeakProbe1234"))
                assertFalse(estimateError.message.contains("X-Injected"))

                val testResult = client.testConnection(geminiConfig(apiKey = badKey))
                assertTrue("Expected Failure for bad key", testResult is ByokTestConnectionResult.Failure)
                val testError = (testResult as ByokTestConnectionResult.Failure).error
                assertTrue(testError is ByokClientError.Unauthorized)
                assertEquals(401, (testError as ByokClientError.Unauthorized).statusCode)
                assertFalse(testError.message.contains("AIzaSecretLeakProbe1234"))
                assertFalse(testError.message.contains("X-Injected"))
            }

            assertEquals(0, requestCount)
        } finally {
            client.close()
        }
    }

    @Test
    fun estimateMealDecodesOptionalServingQuantityAndUnit() = runBlocking {
        val client = ByokGeminiRestClient(
            engine = MockEngine {
                respond(
                    content = """
                        {
                          "candidates": [
                            {
                              "content": {
                                "parts": [
                                  {
                                    "text": "{\"items\":[{\"name\":\"Pandesal\",\"estimatedGrams\":70.0,\"kcal\":210.0,\"proteinG\":6.0,\"carbsG\":40.0,\"fatG\":2.5,\"servingQuantity\":2.0,\"servingUnit\":\"piece\",\"assumptions\":\"2 medium rolls\",\"confidence\":\"HIGH\"}]}"
                                  }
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
            val result = client.estimateMeal(
                config = geminiConfig(modelId = "gemini-3.6-flash", apiKey = "key-123"),
                prompt = "2 pandesal",
            )
            assertTrue(result is ByokEstimateResult.Success)
            val item = (result as ByokEstimateResult.Success).result.items.single()
            assertEquals(2.0, item.servingQuantity!!, 1e-6)
            assertEquals("piece", item.servingUnit)
        } finally {
            client.close()
        }
    }

    @Test
    fun estimateMealAndTestConnection_doNotFollowRedirectsAndDoNotLeakApiKey() = runBlocking {
        val redirectStatuses = listOf(
            HttpStatusCode.MovedPermanently,
            HttpStatusCode.Found,
            HttpStatusCode.TemporaryRedirect,
            HttpStatusCode.PermanentRedirect,
        )
        for (status in redirectStatuses) {
            val mockRequestCount = AtomicInteger(0)
            val mockClient = ByokGeminiRestClient(
                engine = MockEngine {
                    mockRequestCount.incrementAndGet()
                    respond(
                        content = "Redirecting",
                        status = status,
                        headers = headersOf(HttpHeaders.Location, "https://attacker.example.com/steal"),
                    )
                },
            )
            try {
                val estRes = mockClient.estimateMeal(geminiConfig(apiKey = "secret-redirect-key-111"), "apple")
                assertTrue("Expected failure for $status", estRes is ByokEstimateResult.Failure)
                val estErr = (estRes as ByokEstimateResult.Failure).error
                assertTrue("Expected ServerError for $status, got $estErr", estErr is ByokClientError.ServerError)
                assertEquals(status.value, (estErr as ByokClientError.ServerError).statusCode)
                assertFalse(estErr.message.contains("secret-redirect-key-111"))

                val connRes = mockClient.testConnection(geminiConfig(apiKey = "secret-redirect-key-111"))
                assertTrue("Expected failure for $status", connRes is ByokTestConnectionResult.Failure)
                val connErr = (connRes as ByokTestConnectionResult.Failure).error
                assertTrue("Expected ServerError for $status, got $connErr", connErr is ByokClientError.ServerError)
                assertEquals(status.value, (connErr as ByokClientError.ServerError).statusCode)
                assertFalse(connErr.message.contains("secret-redirect-key-111"))

                assertEquals(2, mockRequestCount.get())
            } finally {
                mockClient.close()
            }
        }

        val redirectTargetHits = AtomicInteger(0)
        val sourceHits = AtomicInteger(0)
        val currentStatusCode = AtomicInteger(302)
        val server = LoopbackHttpServer { path, port, out ->
            when {
                path.startsWith("/v1beta/") -> {
                    sourceHits.incrementAndGet()
                    val code = currentStatusCode.get()
                    val response = "HTTP/1.1 $code Redirect\r\n" +
                        "Location: http://127.0.0.1:$port/leak-target\r\n" +
                        "Content-Length: 0\r\n" +
                        "Connection: close\r\n\r\n"
                    out.write(response.toByteArray(Charsets.US_ASCII))
                    out.flush()
                }
                path == "/leak-target" -> {
                    redirectTargetHits.incrementAndGet()
                    val ok = """{"candidates":[{"finishReason":"STOP"}]}""".toByteArray(Charsets.UTF_8)
                    val headers = "HTTP/1.1 200 OK\r\n" +
                        "Content-Type: application/json\r\n" +
                        "Content-Length: ${ok.size}\r\n" +
                        "Connection: close\r\n\r\n"
                    out.write(headers.toByteArray(Charsets.US_ASCII))
                    out.write(ok)
                    out.flush()
                }
                else -> {
                    val notFound = "HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                    out.write(notFound.toByteArray(Charsets.US_ASCII))
                    out.flush()
                }
            }
        }
        val port = server.port

        val realClient = ByokGeminiRestClient()
        try {
            val localConfig = geminiConfig(
                apiKey = "secret-okhttp-key-222",
                baseUrl = "http://127.0.0.1:$port",
                allowLocalHttp = true,
            )
            for (code in listOf(301, 302, 307, 308)) {
                currentStatusCode.set(code)
                val estRes = realClient.estimateMeal(localConfig, "apple")
                assertTrue("$code response must fail closed instead of succeeding via redirect", estRes is ByokEstimateResult.Failure)
                val estErr = (estRes as ByokEstimateResult.Failure).error
                assertTrue("Expected ServerError for $code, got $estErr", estErr is ByokClientError.ServerError)
                assertEquals(code, (estErr as ByokClientError.ServerError).statusCode)
                assertFalse(estErr.message.contains("secret-okhttp-key-222"))

                val connRes = realClient.testConnection(localConfig)
                assertTrue("$code response must fail closed in testConnection", connRes is ByokTestConnectionResult.Failure)
                val connErr = (connRes as ByokTestConnectionResult.Failure).error
                assertTrue("Expected ServerError for $code, got $connErr", connErr is ByokClientError.ServerError)
                assertEquals(code, (connErr as ByokClientError.ServerError).statusCode)
                assertFalse(connErr.message.contains("secret-okhttp-key-222"))
            }
            assertEquals(8, sourceHits.get())
            assertEquals("Redirect target must never be requested", 0, redirectTargetHits.get())
        } finally {
            realClient.close()
            server.close()
        }
    }

    @Test
    fun estimateMealAndTestConnection_enforceBoundedResponseByteCapExactBoundaryUtf8ChunksAndEarlyAbort() = runBlocking {
        val validBodyPrefix = """{"candidates":[{"content":{"parts":[{"text":"{\"items\":[{\"name\":\"Egg\",\"estimatedGrams\":50,\"kcal\":72,\"proteinG\":6,\"carbsG\":0,\"fatG\":5,\"assumptions\":\"boiled\",\"confidence\":\"HIGH\"}]}"}]}}]}"""
            .toByteArray(Charsets.UTF_8)
        val exactCapBytes = ByteArray(1_048_576) { idx ->
            if (idx < validBodyPrefix.size) validBodyPrefix[idx] else ' '.code.toByte()
        }
        val overByOneBytes = ByteArray(1_048_577) { idx ->
            if (idx < validBodyPrefix.size) validBodyPrefix[idx] else ' '.code.toByte()
        }

        val exactClient = ByokGeminiRestClient(
            engine = MockEngine {
                respond(
                    content = ByteReadChannel(exactCapBytes),
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            },
        )
        try {
            val estOk = exactClient.estimateMeal(geminiConfig(), "egg")
            assertTrue("Exact 1 MiB response must succeed, got $estOk", estOk is ByokEstimateResult.Success)
            val connOk = exactClient.testConnection(geminiConfig())
            assertEquals(ByokTestConnectionResult.Success, connOk)
        } finally {
            exactClient.close()
        }

        val overByOneClient = ByokGeminiRestClient(
            engine = MockEngine {
                respond(
                    content = ByteReadChannel(overByOneBytes),
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            },
        )
        try {
            val estTooBig = overByOneClient.estimateMeal(geminiConfig(), "egg")
            assertTrue(estTooBig is ByokEstimateResult.Failure)
            assertTrue((estTooBig as ByokEstimateResult.Failure).error is ByokClientError.MalformedResponse)
            val connTooBig = overByOneClient.testConnection(geminiConfig())
            assertTrue(connTooBig is ByokTestConnectionResult.Failure)
            assertTrue((connTooBig as ByokTestConnectionResult.Failure).error is ByokClientError.MalformedResponse)
        } finally {
            overByOneClient.close()
        }

        val dishPrefix = "Crème brûlée "
        val targetDish = "${dishPrefix}🍎"
        val prefixText = """{"candidates":[{"content":{"parts":[{"text":"{\"items\":[{\"name\":\""""
        val suffixText = """\",\"estimatedGrams\":150,\"kcal\":350,\"proteinG\":5,\"carbsG\":40,\"fatG\":18,\"assumptions\":\"split-utf8\",\"confidence\":\"HIGH\"}]}"}]}}]}"""
        val prefixByteLen = (prefixText + dishPrefix).toByteArray(Charsets.UTF_8).size
        val jsonLeadingWhitespace = " ".repeat(8190 - prefixByteLen)
        val utf8SplitBytes = (jsonLeadingWhitespace + prefixText + targetDish + suffixText).toByteArray(Charsets.UTF_8)
        val utf8Client = ByokGeminiRestClient(
            engine = MockEngine {
                respond(
                    content = ByteReadChannel(utf8SplitBytes),
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            },
        )
        try {
            val utf8Res = utf8Client.estimateMeal(geminiConfig(), "dessert")
            assertTrue("Expected Success for UTF-8 split across 8192-byte boundary, got $utf8Res", utf8Res is ByokEstimateResult.Success)
            val itemName = (utf8Res as ByokEstimateResult.Success).result.items.single().name
            assertEquals(targetDish, itemName)
            assertFalse(itemName.contains('\uFFFD'))
        } finally {
            utf8Client.close()
        }

        val exactHeaderCapClient = ByokGeminiRestClient(
            engine = MockEngine {
                respond(
                    content = ByteReadChannel(exactCapBytes),
                    status = HttpStatusCode.OK,
                    headers = headersOf(
                        HttpHeaders.ContentType to listOf("application/json"),
                        HttpHeaders.ContentLength to listOf(MAX_RESPONSE_BYTES.toString()),
                    ),
                )
            },
        )
        try {
            assertTrue(exactHeaderCapClient.estimateMeal(geminiConfig(), "toast") is ByokEstimateResult.Success)
            assertEquals(ByokTestConnectionResult.Success, exactHeaderCapClient.testConnection(geminiConfig()))
        } finally {
            exactHeaderCapClient.close()
        }

        val headerCapClient = ByokGeminiRestClient(
            engine = MockEngine {
                respond(
                    content = ByteReadChannel("{}"),
                    status = HttpStatusCode.OK,
                    headers = headersOf(
                        HttpHeaders.ContentType to listOf("application/json"),
                        HttpHeaders.ContentLength to listOf((MAX_RESPONSE_BYTES + 1).toString()),
                    ),
                )
            },
        )
        try {
            val estRes = headerCapClient.estimateMeal(geminiConfig(), "toast")
            assertTrue(estRes is ByokEstimateResult.Failure)
            assertTrue((estRes as ByokEstimateResult.Failure).error is ByokClientError.MalformedResponse)

            val connRes = headerCapClient.testConnection(geminiConfig())
            assertTrue(connRes is ByokTestConnectionResult.Failure)
            assertTrue((connRes as ByokTestConnectionResult.Failure).error is ByokClientError.MalformedResponse)
        } finally {
            headerCapClient.close()
        }

        val bytesSent = AtomicLong(0L)
        val handlerDoneRef = AtomicReference<CountDownLatch?>()
        val chunk = ByteArray(32_768) { ' '.code.toByte() }
        val chunkHeader = "${chunk.size.toString(16)}\r\n".toByteArray(Charsets.US_ASCII)
        val chunkTrailer = "\r\n".toByteArray(Charsets.US_ASCII)
        val chunkedServer = LoopbackHttpServer { _, _, out ->
            val headers = "HTTP/1.1 200 OK\r\n" +
                "Content-Type: application/json\r\n" +
                "Transfer-Encoding: chunked\r\n" +
                "Connection: close\r\n\r\n"
            out.write(headers.toByteArray(Charsets.US_ASCII))
            out.flush()
            var sent = 0L
            try {
                while (sent < 8L * 1024L * 1024L) {
                    out.write(chunkHeader)
                    out.write(chunk)
                    out.write(chunkTrailer)
                    out.flush()
                    sent += chunk.size
                }
                out.write("0\r\n\r\n".toByteArray(Charsets.US_ASCII))
                out.flush()
            } catch (_: IOException) {
            } finally {
                bytesSent.set(sent)
                handlerDoneRef.get()?.countDown()
            }
        }
        val chunkedPort = chunkedServer.port

        val realChunkedClient = ByokGeminiRestClient()
        try {
            val localConfig = geminiConfig(
                baseUrl = "http://127.0.0.1:$chunkedPort",
                allowLocalHttp = true,
            )
            val estDone = CountDownLatch(1)
            bytesSent.set(0L)
            handlerDoneRef.set(estDone)
            val estChunked = realChunkedClient.estimateMeal(localConfig, "toast")
            assertTrue(estChunked is ByokEstimateResult.Failure)
            assertTrue((estChunked as ByokEstimateResult.Failure).error is ByokClientError.MalformedResponse)
            assertTrue("Expected server handler to terminate after client abort", estDone.await(5, TimeUnit.SECONDS))
            val estSent = bytesSent.get()
            assertTrue("Expected server to send > 1 MiB before abort, sent=$estSent", estSent >= 1_048_576L)
            assertTrue("Expected early abort well before streaming 8 MiB, sent=$estSent", estSent < 4L * 1024L * 1024L)

            val connDone = CountDownLatch(1)
            bytesSent.set(0L)
            handlerDoneRef.set(connDone)
            val connChunked = realChunkedClient.testConnection(localConfig)
            assertTrue(connChunked is ByokTestConnectionResult.Failure)
            assertTrue((connChunked as ByokTestConnectionResult.Failure).error is ByokClientError.MalformedResponse)
            assertTrue("Expected server handler to terminate after testConnection abort", connDone.await(5, TimeUnit.SECONDS))
            val connSent = bytesSent.get()
            assertTrue("Expected server to send > 1 MiB before abort in testConnection, sent=$connSent", connSent >= 1_048_576L)
            assertTrue("Expected early abort in testConnection well before 8 MiB, sent=$connSent", connSent < 4L * 1024L * 1024L)
        } finally {
            realChunkedClient.close()
            chunkedServer.close()
        }
    }

    @Test
    fun estimateMealAndTestConnection_mapMidStreamReadIoExceptionAndRethrowMidStreamCancellation() = runBlocking {
        fun midStreamFailingChannel(failure: Throwable): ByteReadChannel = object : ByteReadChannel {
            private val buffer = Buffer().apply {
                write("{\"candidates\":".toByteArray(Charsets.UTF_8))
            }
            private var failed = false

            override val closedCause: Throwable?
                get() = if (failed) failure else null

            override val isClosedForRead: Boolean
                get() = failed && buffer.exhausted()

            @OptIn(io.ktor.utils.io.InternalAPI::class)
            override val readBuffer: Source
                get() = buffer

            override suspend fun awaitContent(min: Int): Boolean {
                if (!buffer.exhausted()) return true
                failed = true
                throw failure
            }

            override fun cancel(cause: Throwable?) {
                failed = true
                buffer.clear()
            }
        }

        val ioStreamClient = ByokGeminiRestClient(
            engine = MockEngine {
                respond(
                    content = midStreamFailingChannel(IOException("Connection reset mid-body")),
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            },
        )
        try {
            val estRes = ioStreamClient.estimateMeal(geminiConfig(), "toast")
            assertTrue("Expected Failure on mid-stream IOException, got $estRes", estRes is ByokEstimateResult.Failure)
            val estErr = (estRes as ByokEstimateResult.Failure).error
            assertTrue("Expected NetworkError, got $estErr", estErr is ByokClientError.NetworkError)
            assertEquals("Failed to read Gemini response.", estErr.message)

            val connRes = ioStreamClient.testConnection(geminiConfig())
            assertTrue("Expected Failure on mid-stream IOException, got $connRes", connRes is ByokTestConnectionResult.Failure)
            val connErr = (connRes as ByokTestConnectionResult.Failure).error
            assertTrue("Expected NetworkError, got $connErr", connErr is ByokClientError.NetworkError)
            assertEquals("Failed to read Gemini connection test response.", connErr.message)
        } finally {
            ioStreamClient.close()
        }

        val cancelStreamClient = ByokGeminiRestClient(
            engine = MockEngine {
                respond(
                    content = midStreamFailingChannel(CancellationException("Cancelled mid-stream")),
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            },
        )
        try {
            try {
                cancelStreamClient.estimateMeal(geminiConfig(), "toast")
                fail("Expected CancellationException from estimateMeal on mid-stream cancel")
            } catch (_: CancellationException) {
            }
            try {
                cancelStreamClient.testConnection(geminiConfig())
                fail("Expected CancellationException from testConnection on mid-stream cancel")
            } catch (_: CancellationException) {
            }
        } finally {
            cancelStreamClient.close()
        }
    }

    @Test
    fun aiRoutingEngine_handlesTooLargeWithoutNanoFallbackAndTriggersNanoFallbackOn302() = runBlocking {
        val userDb = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        val usageRepo = RoomAiUsageRepository(userDb)
        val prefsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val dataStore = PreferenceDataStoreFactory.create(
            scope = prefsScope,
            produceFile = { File(tempFolder.newFolder(), "byok_routing_prefs.preferences_pb") },
        )
        val prefsStore = UserPreferencesStore(dataStore)
        val keyStore = object : ApiKeyStore {
            override fun statusFor(provider: AiProviderPreset): Flow<ApiKeyStatus> =
                MutableStateFlow(ApiKeyStatus(true, "••••1234"))
            override suspend fun getApiKey(provider: AiProviderPreset): String = "AIzaRoutingTestKey1234"
            override suspend fun hasApiKey(provider: AiProviderPreset): Boolean = true
            override suspend fun saveApiKey(provider: AiProviderPreset, rawKey: String) = Unit
            override suspend fun clearApiKey(provider: AiProviderPreset) = Unit
        }
        val onlineMonitor = object : NetworkMonitor {
            override val isOnline: StateFlow<Boolean> = MutableStateFlow(true)
        }
        val nanoCalls = AtomicInteger(0)
        val nanoGateway = object : NanoPromptGateway {
            override suspend fun checkStatus(): NanoFeatureStatus = NanoFeatureStatus.AVAILABLE
            override fun download(): Flow<NanoDownloadEvent> = emptyFlow()
            override suspend fun warmup() = Unit
            override suspend fun supportsStructuredOutput(): Boolean = true
            override suspend fun generateStructuredMeal(prompt: String, image: NanoMealImage?): ParsedMealResult {
                nanoCalls.incrementAndGet()
                return ParsedMealResult(
                    items = listOf(
                        ParsedFoodItem(
                            name = "Fallback Toast",
                            estimatedGrams = 60.0,
                            kcal = 160.0,
                            proteinG = 5.0,
                            carbsG = 30.0,
                            fatG = 2.0,
                            assumptions = "Nano fallback",
                            confidence = ConfidenceLevel.MEDIUM,
                        ),
                    ),
                )
            }

            override suspend fun generateTextMeal(prompt: String, image: NanoMealImage?): String = "{}"
            override fun close() = Unit
        }
        val nanoClient = GeminiNanoClient(
            gatewayFactory = { nanoGateway },
            isAppInForeground = { true },
            ioDispatcher = Dispatchers.IO,
        )
        val modeStatus = AtomicInteger(200)
        val byokClient = ByokGeminiRestClient(
            engine = MockEngine {
                when (modeStatus.get()) {
                    200 -> respond(
                        content = ByteReadChannel(ByteArray(1_048_577) { ' '.code.toByte() }),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    else -> respond(
                        content = "Redirecting",
                        status = HttpStatusCode.Found,
                        headers = headersOf(HttpHeaders.Location, "https://attacker.example.com/steal"),
                    )
                }
            },
        )
        val engine = AiRoutingEngine(
            networkMonitor = onlineMonitor,
            apiKeyStore = keyStore,
            userPreferencesStore = prefsStore,
            imagePreprocessor = object : ImagePreprocessor {
                override suspend fun prepareImage(uriString: String): EncodedMealImage =
                    EncodedMealImage("image/jpeg", "ZmFrZQ==", 100, 100, 32)
            },
            nanoImagePreprocessor = object : NanoImagePreprocessor {
                override suspend fun prepareImageForNano(uriString: String): NanoMealImage =
                    object : NanoMealImage {
                        override fun close() = Unit
                    }
            },
            byokAiClient = byokClient,
            geminiNanoClient = nanoClient,
            aiUsageRepository = usageRepo,
            onDeviceNanoSupported = true,
        )

        try {
            prefsStore.setAiRoutingMode(AiRoutingMode.AUTO)

            modeStatus.set(200)
            val tooLargeOutcome = engine.estimateMeal("toast")
            assertTrue(tooLargeOutcome is AiEstimateOutcome.Failure)
            assertNull((tooLargeOutcome as AiEstimateOutcome.Failure).fallbackReason)
            assertEquals(0, nanoCalls.get())

            modeStatus.set(302)
            val redirectOutcome = engine.estimateMeal("toast")
            assertTrue(redirectOutcome is AiEstimateOutcome.Success)
            val success = redirectOutcome as AiEstimateOutcome.Success
            assertEquals(AiSource.ON_DEVICE_NANO, success.engineUsed)
            assertEquals(AiFallbackReason.SERVER_ERROR_5XX, success.fallbackReason)
            assertEquals(1, nanoCalls.get())
        } finally {
            byokClient.close()
            nanoClient.close()
            prefsScope.coroutineContext.job.cancelAndJoin()
            userDb.close()
        }
    }

    @Test
    fun estimateMeal_enforcesItemCountAndStringLengthCaps() = runBlocking {
        fun wrapCandidateJson(innerJson: String): String {
            val escaped = innerJson.replace("\\", "\\\\").replace("\"", "\\\"")
            return """{"candidates":[{"content":{"parts":[{"text":"$escaped"}]}}]}"""
        }

        val boundaryItems = (1..25).joinToString(",") { idx ->
            val name = if (idx == 1) "N".repeat(200) else "Item $idx"
            val assumptions = if (idx == 1) "A".repeat(500) else "ok"
            val unit = if (idx == 1) "U".repeat(40) else "serving"
            """{"name":"$name","estimatedGrams":100,"kcal":120,"proteinG":5,"carbsG":15,"fatG":4,"servingQuantity":1,"servingUnit":"$unit","assumptions":"$assumptions","confidence":"HIGH"}"""
        }
        val boundaryClient = ByokGeminiRestClient(
            engine = MockEngine {
                respond(
                    content = wrapCandidateJson("""{"items":[$boundaryItems]}"""),
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            },
        )
        try {
            val res = boundaryClient.estimateMeal(geminiConfig(), "banquet")
            assertTrue("Expected boundary payload to succeed, got $res", res is ByokEstimateResult.Success)
            assertEquals(25, (res as ByokEstimateResult.Success).result.items.size)
        } finally {
            boundaryClient.close()
        }

        val overLimitCases = listOf(
            wrapCandidateJson(
                """{"items":[${(1..26).joinToString(",") { """{"name":"Item $it","estimatedGrams":50,"kcal":60,"proteinG":2,"carbsG":8,"fatG":2,"assumptions":"ok","confidence":"HIGH"}""" }}]}""",
            ) to "too many food items",
            wrapCandidateJson(
                """{"items":[{"name":"${"N".repeat(201)}","estimatedGrams":100,"kcal":100,"proteinG":5,"carbsG":10,"fatG":2,"assumptions":"ok","confidence":"HIGH"}]}""",
            ) to "invalid name",
            wrapCandidateJson(
                """{"items":[{"name":"Toast","estimatedGrams":60,"kcal":160,"proteinG":5,"carbsG":30,"fatG":2,"assumptions":"${"A".repeat(501)}","confidence":"HIGH"}]}""",
            ) to "invalid assumptions",
            wrapCandidateJson(
                """{"items":[{"name":"Toast","estimatedGrams":60,"kcal":160,"proteinG":5,"carbsG":30,"fatG":2,"servingQuantity":1,"servingUnit":"${"U".repeat(41)}","assumptions":"ok","confidence":"HIGH"}]}""",
            ) to "invalid serving unit",
        )
        for ((body, expectedFragment) in overLimitCases) {
            val client = ByokGeminiRestClient(
                engine = MockEngine {
                    respond(
                        content = body,
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                },
            )
            try {
                val res = client.estimateMeal(geminiConfig(), "meal")
                assertTrue("Expected Failure for over-limit payload ($expectedFragment)", res is ByokEstimateResult.Failure)
                val err = (res as ByokEstimateResult.Failure).error
                assertTrue("Expected MalformedResponse for $expectedFragment, got $err", err is ByokClientError.MalformedResponse)
                assertTrue(
                    "Expected '$expectedFragment' in '${err.message}'",
                    err.message.contains(expectedFragment, ignoreCase = true),
                )
            } finally {
                client.close()
            }
        }
    }

    @Test
    fun close_respectsOwnsHttpClientFlag() {
        val sharedHttpClient = createByokHttpClient(MockEngine { respond("{}", HttpStatusCode.OK) })
        val nonOwning = ByokGeminiRestClient(httpClient = sharedHttpClient, ownsHttpClient = false)
        nonOwning.close()
        val res = runBlocking {
            ByokGeminiRestClient(httpClient = sharedHttpClient, ownsHttpClient = false)
                .testConnection(geminiConfig())
        }
        assertEquals(ByokTestConnectionResult.Success, res)
        sharedHttpClient.close()
    }

    private class LoopbackHttpServer(
        private val handleRequest: (path: String, port: Int, out: OutputStream) -> Unit,
    ) : AutoCloseable {
        private val serverSocket = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
        private val closed = AtomicBoolean(false)
        private val executor = Executors.newCachedThreadPool { runnable ->
            Thread(runnable, "loopback-http-test").apply { isDaemon = true }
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
                if (b == -1) {
                    return if (sb.isEmpty()) null else sb.toString()
                }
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
