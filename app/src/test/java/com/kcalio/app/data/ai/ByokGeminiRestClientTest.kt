package com.kcalio.app.data.ai

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.kcalio.app.data.local.preferences.UserPreferencesStore
import com.kcalio.app.data.local.user.UserDatabaseHolder
import com.kcalio.app.data.repository.RoomAiUsageRepository
import com.kcalio.app.domain.model.AiEstimateOutcome
import com.kcalio.app.domain.model.AiFallbackReason
import com.kcalio.app.domain.model.AiRoutingMode
import com.kcalio.app.domain.model.AiSource
import com.kcalio.app.domain.model.ConfidenceLevel
import com.kcalio.app.domain.model.GeminiModelPreset
import com.kcalio.app.domain.model.NanoFeatureStatus
import com.kcalio.app.ui.settings.FakeApiKeyStore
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
import kotlinx.io.Buffer
import kotlinx.io.Source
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
                modelId = GeminiModelPreset.GEMINI_3_6_FLASH.modelId,
                apiKey = "secret-byok-key-123",
                prompt = "Grilled chicken breast",
                image = image,
                enableGoogleSearchGrounding = true,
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
            assertEquals(ByokGeminiRestClient.ESTIMATE_MAX_OUTPUT_TOKENS, maxOutputTokens)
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

            // Schema numeric minimums and confidence enum (GeminiDto.kt:71-136)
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

            assertTrue(result is GeminiEstimateResult.Success)
            val meal = (result as GeminiEstimateResult.Success).result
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
                modelId = "custom-gemini-model_1.0",
                apiKey = "key-abc",
                prompt = "bowl of oatmeal",
                image = null,
                enableGoogleSearchGrounding = false,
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

            assertTrue(result is GeminiEstimateResult.Success)
            val item = (result as GeminiEstimateResult.Success).result.items.single()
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
            // Blank prompt + null image -> BadRequest(400), no HTTP call
            val blankInputResult = client.estimateMeal("gemini-helium", "valid-key", "   ", image = null)
            assertTrue(blankInputResult is GeminiEstimateResult.Failure)
            val blankErr = (blankInputResult as GeminiEstimateResult.Failure).error
            assertTrue(blankErr is GeminiClientError.BadRequest)
            assertEquals(400, (blankErr as GeminiClientError.BadRequest).statusCode)

            // Blank API key -> Unauthorized(401), no HTTP call
            val blankKeyEst = client.estimateMeal("gemini-helium", "   ", "taco")
            assertTrue(blankKeyEst is GeminiEstimateResult.Failure)
            val blankKeyErr = (blankKeyEst as GeminiEstimateResult.Failure).error
            assertTrue(blankKeyErr is GeminiClientError.Unauthorized)
            assertEquals(401, (blankKeyErr as GeminiClientError.Unauthorized).statusCode)

            val blankKeyConn = client.testConnection("gemini-helium", "   ")
            assertTrue(blankKeyConn is GeminiTestConnectionResult.Failure)
            val blankKeyConnErr = (blankKeyConn as GeminiTestConnectionResult.Failure).error
            assertTrue(blankKeyConnErr is GeminiClientError.Unauthorized)
            assertEquals(401, (blankKeyConnErr as GeminiClientError.Unauthorized).statusCode)
            assertEquals(0, requestCount)

            // Image-only prompt sends default instruction text + concatenates split response parts
            val image = EncodedMealImage("image/jpeg", "ZmFrZQ==", 200, 200, 64)
            val imgOnlyResult = client.estimateMeal("gemini-helium", "valid-key", "   ", image = image)
            assertEquals(1, requestCount)
            val reqJson = json.parseToJsonElement(capturedBodyText).jsonObject
            val reqParts = reqJson["contents"]!!.jsonArray[0].jsonObject["parts"]!!.jsonArray
            assertEquals(2, reqParts.size)
            assertTrue(reqParts[0].jsonObject["text"]!!.jsonPrimitive.content.contains("Identify all foods"))
            assertTrue(imgOnlyResult is GeminiEstimateResult.Success)
            assertEquals("Taco", (imgOnlyResult as GeminiEstimateResult.Success).result.items.single().name)
        } finally {
            client.close()
        }
    }

    @Test
    fun estimateMealRejectsInvalidModelIdWithoutIssuingHttpRequest() = runBlocking {
        var requestCount = 0
        val mockEngine = MockEngine {
            requestCount++
            respond("", HttpStatusCode.OK)
        }
        val client = ByokGeminiRestClient(engine = mockEngine)
        try {
            val result = client.estimateMeal(
                modelId = "../evil?key=hack",
                apiKey = "valid-key",
                prompt = "banana",
            )

            assertEquals(0, requestCount)
            assertTrue(result is GeminiEstimateResult.Failure)
            val err = (result as GeminiEstimateResult.Failure).error
            assertTrue(err is GeminiClientError.BadRequest)
            assertEquals(400, (err as GeminiClientError.BadRequest).statusCode)
        } finally {
            client.close()
        }
    }

    @Test
    fun estimateMealMapsHttpErrorsAndHtmlBodiesCleanlyWithStatusCodes() = runBlocking {
        val statusCases = listOf(
            HttpStatusCode.Unauthorized to GeminiClientError.Unauthorized::class.java,
            HttpStatusCode.Forbidden to GeminiClientError.Unauthorized::class.java,
            HttpStatusCode.TooManyRequests to GeminiClientError.RateLimited::class.java,
            HttpStatusCode.InternalServerError to GeminiClientError.ServerError::class.java,
            HttpStatusCode.ServiceUnavailable to GeminiClientError.ServerError::class.java,
            HttpStatusCode.BadRequest to GeminiClientError.BadRequest::class.java,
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
                    modelId = GeminiModelPreset.GEMINI_HELIUM.modelId,
                    apiKey = "secret-key-999",
                    prompt = "apple",
                )
                assertTrue("Expected failure for $status", result is GeminiEstimateResult.Failure)
                val error = (result as GeminiEstimateResult.Failure).error
                assertTrue("Expected ${expectedClass.simpleName} for $status, got $error", expectedClass.isInstance(error))
                when (error) {
                    is GeminiClientError.Unauthorized -> assertEquals(status.value, error.statusCode)
                    is GeminiClientError.ServerError -> assertEquals(status.value, error.statusCode)
                    is GeminiClientError.BadRequest -> assertEquals(status.value, error.statusCode)
                    else -> Unit
                }
                assertFalse("API key must never leak in error message", error.message.contains("secret-key-999"))
            } finally {
                jsonClient.close()
            }

            // Non-JSON HTML error body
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
                val htmlEst = htmlClient.estimateMeal("gemini-helium", "secret-key-999", "apple")
                assertTrue(htmlEst is GeminiEstimateResult.Failure)
                val htmlErr = (htmlEst as GeminiEstimateResult.Failure).error
                assertTrue("Expected ${expectedClass.simpleName} for HTML $status, got $htmlErr", expectedClass.isInstance(htmlErr))
                assertFalse(htmlErr.message.contains("secret-key-999"))

                val htmlConn = htmlClient.testConnection("gemini-helium", "secret-key-999")
                assertTrue(htmlConn is GeminiTestConnectionResult.Failure)
                val htmlConnErr = (htmlConn as GeminiTestConnectionResult.Failure).error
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
                val result = client.estimateMeal("gemini-helium", "secret-key-abc", "pasta")
                assertTrue("Expected Failure for ${ex::class.simpleName}", result is GeminiEstimateResult.Failure)
                val err = (result as GeminiEstimateResult.Failure).error
                assertTrue("Expected NetworkError for ${ex::class.simpleName}, got $err", err is GeminiClientError.NetworkError)
                assertFalse(err.message.contains("secret-key-abc"))
            } finally {
                client.close()
            }
        }

        // mapPostIllegalArgument: header-related -> Unauthorized(401), other -> BadRequest(400)
        val headerErrClient = ByokGeminiRestClient(
            engine = MockEngine { throw IllegalArgumentException("Invalid header value secret-key-abc") },
        )
        try {
            val res = headerErrClient.estimateMeal("gemini-helium", "secret-key-abc", "pasta")
            assertTrue(res is GeminiEstimateResult.Failure)
            val err = (res as GeminiEstimateResult.Failure).error
            assertTrue(err is GeminiClientError.Unauthorized)
            assertEquals(401, (err as GeminiClientError.Unauthorized).statusCode)
            assertFalse(err.message.contains("secret-key-abc"))
        } finally {
            headerErrClient.close()
        }

        val configErrClient = ByokGeminiRestClient(
            engine = MockEngine { throw IllegalArgumentException("Malformed URL configuration") },
        )
        try {
            val res = configErrClient.estimateMeal("gemini-helium", "secret-key-abc", "pasta")
            assertTrue(res is GeminiEstimateResult.Failure)
            val err = (res as GeminiEstimateResult.Failure).error
            assertTrue(err is GeminiClientError.BadRequest)
            assertEquals(400, (err as GeminiClientError.BadRequest).statusCode)
        } finally {
            configErrClient.close()
        }
    }

    @Test
    fun estimateMealMapsEmbedded200ErrorMalformedAndInvalidResponses() = runBlocking {
        // HTTP 200 with embedded error object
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
            val res = embedded403Client.estimateMeal("gemini-helium", "secret-key-xyz", "rice")
            assertTrue(res is GeminiEstimateResult.Failure)
            val err = (res as GeminiEstimateResult.Failure).error
            assertTrue(err is GeminiClientError.Unauthorized)
            assertEquals(403, (err as GeminiClientError.Unauthorized).statusCode)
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
                val result = client.estimateMeal("gemini-helium", "key-123", "rice")
                assertTrue("Expected Failure for body=$body", result is GeminiEstimateResult.Failure)
                val error = (result as GeminiEstimateResult.Failure).error
                assertTrue("Expected MalformedResponse for body=$body, got $error", error is GeminiClientError.MalformedResponse)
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
                client.estimateMeal("gemini-helium", "key-123", "toast")
                fail("Expected CancellationException from estimateMeal")
            } catch (_: CancellationException) {
                // Expected
            }

            try {
                client.testConnection("gemini-helium", "key-123")
                fail("Expected CancellationException from testConnection")
            } catch (_: CancellationException) {
                // Expected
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
                modelId = GeminiModelPreset.GEMINI_3_5_FLASH_LITE.modelId,
                apiKey = "test-key-xyz",
            )
            assertEquals(GeminiTestConnectionResult.Success, testResult)
            assertEquals("test-key-xyz", capturedApiKey)
            val reqJson = json.parseToJsonElement(capturedBodyText).jsonObject
            val parts = reqJson["contents"]!!.jsonArray[0].jsonObject["parts"]!!.jsonArray
            assertEquals("ping", parts[0].jsonObject["text"]!!.jsonPrimitive.content)
            val genConfig = reqJson["generationConfig"]!!.jsonObject
            assertEquals(8, genConfig["maxOutputTokens"]!!.jsonPrimitive.content.toInt())
            assertEquals(0.0, genConfig["temperature"]!!.jsonPrimitive.content.toDouble(), 1e-6)
            assertNull(reqJson["tools"])

            val estimateResult = client.estimateMeal(
                modelId = GeminiModelPreset.GEMINI_3_5_FLASH_LITE.modelId,
                apiKey = "test-key-xyz",
                prompt = "oatmeal",
            )
            assertTrue(estimateResult is GeminiEstimateResult.Failure)
            assertTrue((estimateResult as GeminiEstimateResult.Failure).error is GeminiClientError.MalformedResponse)
        } finally {
            client.close()
        }
    }

    @Test
    fun testConnectionMaps401ApiErrorBodyNetworkTimeoutInvalidModelBlank200AndGarbage200() = runBlocking {
        // 1. HTTP 401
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
            val unauthResult = unauthorizedClient.testConnection("gemini-helium", "bad-key")
            assertTrue(unauthResult is GeminiTestConnectionResult.Failure)
            val err = (unauthResult as GeminiTestConnectionResult.Failure).error
            assertTrue(err is GeminiClientError.Unauthorized)
            assertEquals(401, (err as GeminiClientError.Unauthorized).statusCode)
        } finally {
            unauthorizedClient.close()
        }

        // 2. HTTP 200 with embedded error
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
            val embeddedResult = embeddedErrorClient.testConnection("gemini-helium", "bad-key")
            assertTrue(embeddedResult is GeminiTestConnectionResult.Failure)
            val embeddedErr = (embeddedResult as GeminiTestConnectionResult.Failure).error
            assertNotNull(embeddedErr)
            assertTrue(embeddedErr is GeminiClientError.Unauthorized)
            assertEquals(403, (embeddedErr as GeminiClientError.Unauthorized).statusCode)
        } finally {
            embeddedErrorClient.close()
        }

        // 3. Invalid model IDs rejected without HTTP call
        var calls = 0
        val modelClient = ByokGeminiRestClient(
            engine = MockEngine {
                calls++
                respond("{}", HttpStatusCode.OK)
            },
        )
        try {
            val invalidModelResult = modelClient.testConnection("../evil?key=stolen", "valid-key")
            assertTrue(invalidModelResult is GeminiTestConnectionResult.Failure)
            val err = (invalidModelResult as GeminiTestConnectionResult.Failure).error
            assertTrue(err is GeminiClientError.BadRequest)
            assertEquals(400, (err as GeminiClientError.BadRequest).statusCode)
            assertEquals(0, calls)
        } finally {
            modelClient.close()
        }

        // 4. Network, timeout, and unresolved address exceptions
        for (ex in listOf(
            IOException("Network down secret-key-1"),
            HttpRequestTimeoutException("https://example.com", 45_000L),
            SocketTimeoutException("Read timeout"),
            ConnectTimeoutException("Connect timeout"),
            UnresolvedAddressException(),
        )) {
            val netClient = ByokGeminiRestClient(engine = MockEngine { throw ex })
            try {
                val res = netClient.testConnection("gemini-helium", "secret-key-1")
                assertTrue("Expected Failure for ${ex::class.simpleName}", res is GeminiTestConnectionResult.Failure)
                val err = (res as GeminiTestConnectionResult.Failure).error
                assertTrue(err is GeminiClientError.NetworkError)
                assertFalse(err.message.contains("secret-key-1"))
            } finally {
                netClient.close()
            }
        }

        // 5. Blank 200 succeeds
        val blank200Client = ByokGeminiRestClient(
            engine = MockEngine {
                respond(content = "   ", status = HttpStatusCode.OK)
            },
        )
        try {
            assertEquals(GeminiTestConnectionResult.Success, blank200Client.testConnection("gemini-helium", "valid-key"))
        } finally {
            blank200Client.close()
        }

        // 6. Garbage non-JSON 200 -> MalformedResponse
        val garbage200Client = ByokGeminiRestClient(
            engine = MockEngine {
                respond(content = "<html>not json</html>", status = HttpStatusCode.OK)
            },
        )
        try {
            val res = garbage200Client.testConnection("gemini-helium", "valid-key")
            assertTrue(res is GeminiTestConnectionResult.Failure)
            assertTrue((res as GeminiTestConnectionResult.Failure).error is GeminiClientError.MalformedResponse)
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
                val estimateResult = client.estimateMeal("gemini-helium", badKey, "apple")
                assertTrue("Expected Failure for bad key", estimateResult is GeminiEstimateResult.Failure)
                val estimateError = (estimateResult as GeminiEstimateResult.Failure).error
                assertTrue(estimateError is GeminiClientError.Unauthorized)
                assertEquals(401, (estimateError as GeminiClientError.Unauthorized).statusCode)
                assertFalse(estimateError.message.contains("AIzaSecretLeakProbe1234"))
                assertFalse(estimateError.message.contains("X-Injected"))

                val testResult = client.testConnection("gemini-helium", badKey)
                assertTrue("Expected Failure for bad key", testResult is GeminiTestConnectionResult.Failure)
                val testError = (testResult as GeminiTestConnectionResult.Failure).error
                assertTrue(testError is GeminiClientError.Unauthorized)
                assertEquals(401, (testError as GeminiClientError.Unauthorized).statusCode)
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
            val result = client.estimateMeal("gemini-3.6-flash", "key-123", "2 pandesal")
            assertTrue(result is GeminiEstimateResult.Success)
            val item = (result as GeminiEstimateResult.Success).result.items.single()
            assertEquals(2.0, item.servingQuantity!!, 1e-6)
            assertEquals("piece", item.servingUnit)
        } finally {
            client.close()
        }
    }

    @Test
    fun estimateMealAndTestConnection_doNotFollowRedirectsAndDoNotLeakApiKey() = runBlocking {
        // 1. MockEngine verifies Ktor followRedirects = false across 301/302/307/308
        val redirectStatuses = listOf(
            HttpStatusCode.MovedPermanently, // 301
            HttpStatusCode.Found, // 302
            HttpStatusCode.TemporaryRedirect, // 307
            HttpStatusCode.PermanentRedirect, // 308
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
                val estRes = mockClient.estimateMeal("gemini-helium", "secret-redirect-key-111", "apple")
                assertTrue("Expected failure for $status", estRes is GeminiEstimateResult.Failure)
                val estErr = (estRes as GeminiEstimateResult.Failure).error
                assertTrue("Expected ServerError for $status, got $estErr", estErr is GeminiClientError.ServerError)
                assertEquals(status.value, (estErr as GeminiClientError.ServerError).statusCode)
                assertFalse(estErr.message.contains("secret-redirect-key-111"))

                val connRes = mockClient.testConnection("gemini-helium", "secret-redirect-key-111")
                assertTrue("Expected failure for $status", connRes is GeminiTestConnectionResult.Failure)
                val connErr = (connRes as GeminiTestConnectionResult.Failure).error
                assertTrue("Expected ServerError for $status, got $connErr", connErr is GeminiClientError.ServerError)
                assertEquals(status.value, (connErr as GeminiClientError.ServerError).statusCode)
                assertFalse(connErr.message.contains("secret-redirect-key-111"))

                assertEquals(2, mockRequestCount.get())
            } finally {
                mockClient.close()
            }
        }

        // 2. Real loopback HTTP server verifies default OkHttp engine (followRedirects=false) across 301/302/307/308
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

        val realClient = ByokGeminiRestClient(baseUrl = "http://127.0.0.1:$port")
        try {
            for (code in listOf(301, 302, 307, 308)) {
                currentStatusCode.set(code)
                val estRes = realClient.estimateMeal("gemini-helium", "secret-okhttp-key-222", "apple")
                assertTrue("$code response must fail closed instead of succeeding via redirect", estRes is GeminiEstimateResult.Failure)
                val estErr = (estRes as GeminiEstimateResult.Failure).error
                assertTrue("Expected ServerError for $code, got $estErr", estErr is GeminiClientError.ServerError)
                assertEquals(code, (estErr as GeminiClientError.ServerError).statusCode)
                assertFalse(estErr.message.contains("secret-okhttp-key-222"))

                val connRes = realClient.testConnection("gemini-helium", "secret-okhttp-key-222")
                assertTrue("$code response must fail closed in testConnection", connRes is GeminiTestConnectionResult.Failure)
                val connErr = (connRes as GeminiTestConnectionResult.Failure).error
                assertTrue("Expected ServerError for $code, got $connErr", connErr is GeminiClientError.ServerError)
                assertEquals(code, (connErr as GeminiClientError.ServerError).statusCode)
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
        // 1. Exact 1,048,576 vs 1,048,577 byte boundary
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
            val estOk = exactClient.estimateMeal("gemini-helium", "key-123", "egg")
            assertTrue("Exact 1 MiB response must succeed, got $estOk", estOk is GeminiEstimateResult.Success)
            val connOk = exactClient.testConnection("gemini-helium", "key-123")
            assertEquals(GeminiTestConnectionResult.Success, connOk)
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
            val estTooBig = overByOneClient.estimateMeal("gemini-helium", "key-123", "egg")
            assertTrue(estTooBig is GeminiEstimateResult.Failure)
            assertTrue((estTooBig as GeminiEstimateResult.Failure).error is GeminiClientError.MalformedResponse)
            val connTooBig = overByOneClient.testConnection("gemini-helium", "key-123")
            assertTrue(connTooBig is GeminiTestConnectionResult.Failure)
            assertTrue((connTooBig as GeminiTestConnectionResult.Failure).error is GeminiClientError.MalformedResponse)
        } finally {
            overByOneClient.close()
        }

        // 2. UTF-8 multi-byte characters split across an 8192-byte chunk boundary decode cleanly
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
            val utf8Res = utf8Client.estimateMeal("gemini-helium", "key-123", "dessert")
            assertTrue("Expected Success for UTF-8 split across 8192-byte boundary, got $utf8Res", utf8Res is GeminiEstimateResult.Success)
            val itemName = (utf8Res as GeminiEstimateResult.Success).result.items.single().name
            assertEquals(targetDish, itemName)
            assertFalse(itemName.contains('\uFFFD'))
        } finally {
            utf8Client.close()
        }

        // 3. Content-Length header pre-check exact boundary (1,048,576 accepted vs 1,048,577 rejected without buffering)
        val exactHeaderCapClient = ByokGeminiRestClient(
            engine = MockEngine {
                respond(
                    content = ByteReadChannel(exactCapBytes),
                    status = HttpStatusCode.OK,
                    headers = headersOf(
                        HttpHeaders.ContentType to listOf("application/json"),
                        HttpHeaders.ContentLength to listOf(ByokGeminiRestClient.MAX_RESPONSE_BYTES.toString()),
                    ),
                )
            },
        )
        try {
            assertTrue(exactHeaderCapClient.estimateMeal("gemini-helium", "key-123", "toast") is GeminiEstimateResult.Success)
            assertEquals(GeminiTestConnectionResult.Success, exactHeaderCapClient.testConnection("gemini-helium", "key-123"))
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
                        HttpHeaders.ContentLength to listOf((ByokGeminiRestClient.MAX_RESPONSE_BYTES + 1).toString()),
                    ),
                )
            },
        )
        try {
            val estRes = headerCapClient.estimateMeal("gemini-helium", "key-123", "toast")
            assertTrue(estRes is GeminiEstimateResult.Failure)
            assertTrue((estRes as GeminiEstimateResult.Failure).error is GeminiClientError.MalformedResponse)

            val connRes = headerCapClient.testConnection("gemini-helium", "key-123")
            assertTrue(connRes is GeminiTestConnectionResult.Failure)
            assertTrue((connRes as GeminiTestConnectionResult.Failure).error is GeminiClientError.MalformedResponse)
        } finally {
            headerCapClient.close()
        }

        // 4. Real loopback HTTP server chunked 8 MiB response aborts early without streaming all 8 MiB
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
                // Expected when client cancels stream early upon exceeding MAX_RESPONSE_BYTES
            } finally {
                bytesSent.set(sent)
                handlerDoneRef.get()?.countDown()
            }
        }
        val chunkedPort = chunkedServer.port

        val realChunkedClient = ByokGeminiRestClient(baseUrl = "http://127.0.0.1:$chunkedPort")
        try {
            val estDone = CountDownLatch(1)
            bytesSent.set(0L)
            handlerDoneRef.set(estDone)
            val estChunked = realChunkedClient.estimateMeal("gemini-helium", "key-123", "toast")
            assertTrue(estChunked is GeminiEstimateResult.Failure)
            assertTrue((estChunked as GeminiEstimateResult.Failure).error is GeminiClientError.MalformedResponse)
            assertTrue("Expected server handler to terminate after client abort", estDone.await(5, TimeUnit.SECONDS))
            val estSent = bytesSent.get()
            assertTrue("Expected server to send > 1 MiB before abort, sent=$estSent", estSent >= 1_048_576L)
            assertTrue("Expected early abort well before streaming 8 MiB, sent=$estSent", estSent < 4L * 1024L * 1024L)

            val connDone = CountDownLatch(1)
            bytesSent.set(0L)
            handlerDoneRef.set(connDone)
            val connChunked = realChunkedClient.testConnection("gemini-helium", "key-123")
            assertTrue(connChunked is GeminiTestConnectionResult.Failure)
            assertTrue((connChunked as GeminiTestConnectionResult.Failure).error is GeminiClientError.MalformedResponse)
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

        // 1. Mid-stream IOException during readBoundedResponseBody maps to NetworkError via ReadIoFailure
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
            val estRes = ioStreamClient.estimateMeal("gemini-helium", "key-123", "toast")
            assertTrue("Expected Failure on mid-stream IOException, got $estRes", estRes is GeminiEstimateResult.Failure)
            val estErr = (estRes as GeminiEstimateResult.Failure).error
            assertTrue("Expected NetworkError, got $estErr", estErr is GeminiClientError.NetworkError)
            assertEquals("Failed to read Gemini response.", estErr.message)

            val connRes = ioStreamClient.testConnection("gemini-helium", "key-123")
            assertTrue("Expected Failure on mid-stream IOException, got $connRes", connRes is GeminiTestConnectionResult.Failure)
            val connErr = (connRes as GeminiTestConnectionResult.Failure).error
            assertTrue("Expected NetworkError, got $connErr", connErr is GeminiClientError.NetworkError)
            assertEquals("Failed to read Gemini connection test response.", connErr.message)
        } finally {
            ioStreamClient.close()
        }

        // 2. Mid-stream CancellationException during readBoundedResponseBody is rethrown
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
                cancelStreamClient.estimateMeal("gemini-helium", "key-123", "toast")
                fail("Expected CancellationException from estimateMeal on mid-stream cancel")
            } catch (_: CancellationException) {
                // expected
            }
            try {
                cancelStreamClient.testConnection("gemini-helium", "key-123")
                fail("Expected CancellationException from testConnection on mid-stream cancel")
            } catch (_: CancellationException) {
                // expected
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
        val keyStore = FakeApiKeyStore("AIzaRoutingTestKey1234")
        val onlineMonitor = object : NetworkMonitor {
            override val isOnline: StateFlow<Boolean> = MutableStateFlow(true)
        }
        val nanoCalls = AtomicInteger(0)
        val nanoGateway = object : NanoPromptGateway {
            override suspend fun checkStatus(): NanoFeatureStatus = NanoFeatureStatus.AVAILABLE
            override fun download(): Flow<NanoDownloadEvent> = emptyFlow()
            override suspend fun warmup() = Unit
            override suspend fun supportsStructuredOutput(): Boolean = true
            override suspend fun generateStructuredMeal(prompt: String, image: NanoMealImage?): NanoParsedMealResult {
                nanoCalls.incrementAndGet()
                return NanoParsedMealResult(
                    items = listOf(
                        NanoParsedFoodItem(
                            name = "Fallback Toast",
                            estimatedGrams = 60.0,
                            kcal = 160.0,
                            proteinG = 5.0,
                            carbsG = 30.0,
                            fatG = 2.0,
                            assumptions = "Nano fallback",
                            confidence = "MEDIUM",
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
            geminiCloudClient = byokClient,
            geminiNanoClient = nanoClient,
            aiUsageRepository = usageRepo,
        )

        try {
            prefsStore.setAiRoutingMode(AiRoutingMode.AUTO)

            // 1. TooLarge maps to MalformedResponse -> AiEstimateOutcome.Failure WITHOUT Nano fallback
            modeStatus.set(200)
            val tooLargeOutcome = engine.estimateMeal("toast")
            assertTrue(tooLargeOutcome is AiEstimateOutcome.Failure)
            assertNull((tooLargeOutcome as AiEstimateOutcome.Failure).fallbackReason)
            assertEquals(0, nanoCalls.get())

            // 2. 302 redirect is NOT followed and maps to ServerError -> falls back to Nano cleanly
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

        // 1. Exact boundary limits (25 items, 200-char name, 500-char assumptions, 40-char servingUnit) succeed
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
            val res = boundaryClient.estimateMeal("gemini-helium", "key-123", "banquet")
            assertTrue("Expected boundary payload to succeed, got $res", res is GeminiEstimateResult.Success)
            assertEquals(25, (res as GeminiEstimateResult.Success).result.items.size)
        } finally {
            boundaryClient.close()
        }

        // 2. Exceeding item count (26), name (>200), assumptions (>500), or servingUnit (>40) fails with specific messages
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
                val res = client.estimateMeal("gemini-helium", "key-123", "meal")
                assertTrue("Expected Failure for over-limit payload ($expectedFragment)", res is GeminiEstimateResult.Failure)
                val err = (res as GeminiEstimateResult.Failure).error
                assertTrue("Expected MalformedResponse for $expectedFragment, got $err", err is GeminiClientError.MalformedResponse)
                assertTrue(
                    "Expected '$expectedFragment' in '${err.message}'",
                    err.message.contains(expectedFragment, ignoreCase = true),
                )
            } finally {
                client.close()
            }
        }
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
                    // Best-effort shutdown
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
                            // drain trailing headers
                        }
                        break
                    }
                    var remaining = chunkSize
                    while (remaining > 0) {
                        val read = input.read(scratch, 0, minOf(remaining, scratch.size))
                        if (read <= 0) return
                        remaining -= read
                    }
                    readAsciiLine(input) // trailing CRLF after chunk payload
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
