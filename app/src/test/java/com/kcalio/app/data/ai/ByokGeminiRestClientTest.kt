package com.kcalio.app.data.ai

import com.kcalio.app.domain.model.ConfidenceLevel
import com.kcalio.app.domain.model.GeminiModelPreset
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
import kotlinx.coroutines.CancellationException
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
import org.junit.Test
import java.io.IOException
import java.nio.channels.UnresolvedAddressException

class ByokGeminiRestClientTest {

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
}
