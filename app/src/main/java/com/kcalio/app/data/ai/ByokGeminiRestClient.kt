package com.kcalio.app.data.ai

import com.kcalio.app.data.repository.ValidationGuards
import com.kcalio.app.domain.model.AiModelValidation
import com.kcalio.app.domain.model.ParsedMealResult
import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.network.sockets.SocketTimeoutException as KtorSocketTimeoutException
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.header
import io.ktor.client.request.preparePost
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.ContentType
import io.ktor.http.charset
import io.ktor.http.contentLength
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import io.ktor.utils.io.cancel
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.SocketTimeoutException as JavaSocketTimeoutException
import java.nio.channels.UnresolvedAddressException

internal val geminiJson: Json = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    encodeDefaults = true
}

internal fun stripMarkdownCodeFences(raw: String): String {
    val trimmed = raw.trim()
    if (!trimmed.startsWith("```")) {
        return trimmed
    }
    val firstNewline = trimmed.indexOf('\n')
    if (firstNewline == -1) {
        return trimmed.removePrefix("```").removeSuffix("```").trim()
    }
    val withoutOpening = trimmed.substring(firstNewline + 1)
    val closingFence = withoutOpening.lastIndexOf("```")
    return if (closingFence != -1) {
        withoutOpening.substring(0, closingFence).trim()
    } else {
        withoutOpening.trim()
    }
}

class ByokGeminiRestClient(
    engine: HttpClientEngine = OkHttp.create {
        config {
            followRedirects(false)
            followSslRedirects(false)
        }
    },
    private val baseUrl: String = DEFAULT_BASE_URL,
) : GeminiCloudClient, AutoCloseable {

    private val parsedMealSchema = buildParsedMealResponseSchema()

    private val httpClient: HttpClient = HttpClient(engine) {
        expectSuccess = false
        followRedirects = false
        install(ContentNegotiation) {
            json(geminiJson)
        }
        install(HttpTimeout) {
            connectTimeoutMillis = CONNECT_TIMEOUT_MS
            requestTimeoutMillis = REQUEST_TIMEOUT_MS
            socketTimeoutMillis = SOCKET_TIMEOUT_MS
        }
        // Never install Ktor Logging at header/body level so x-goog-api-key cannot leak to Logcat.
    }

    override suspend fun estimateMeal(
        modelId: String,
        apiKey: String,
        prompt: String,
        image: EncodedMealImage?,
        enableGoogleSearchGrounding: Boolean,
    ): GeminiEstimateResult {
        if (!AiModelValidation.isValidModelId(modelId)) {
            return GeminiEstimateResult.Failure(
                GeminiClientError.BadRequest(
                    statusCode = 400,
                    message = "Invalid Gemini model ID.",
                )
            )
        }
        val trimmedKey = apiKey.trim()
        validateApiKeyOrError(trimmedKey)?.let { keyError ->
            return GeminiEstimateResult.Failure(keyError)
        }
        val trimmedPrompt = prompt.trim()
        if (trimmedPrompt.isEmpty() && image == null) {
            return GeminiEstimateResult.Failure(
                GeminiClientError.BadRequest(
                    statusCode = 400,
                    message = "Enter a meal description or attach a photo.",
                )
            )
        }

        val normalizedModelId = modelId.trim()
        val requestParts = buildList {
            val userText = if (trimmedPrompt.isNotEmpty()) {
                trimmedPrompt
            } else {
                "Identify all foods in this meal photo and estimate portion grams, calories, and macros."
            }
            add(GeminiPart(text = userText))
            if (image != null) {
                add(
                    GeminiPart(
                        inlineData = GeminiInlineData(
                            mimeType = image.mimeType,
                            data = image.base64Data,
                        )
                    )
                )
            }
        }

        val requestBody = GeminiGenerateContentRequest(
            systemInstruction = GeminiContent(
                parts = listOf(GeminiPart(text = SYSTEM_INSTRUCTION_PROMPT)),
            ),
            contents = listOf(
                GeminiContent(
                    role = "user",
                    parts = requestParts,
                )
            ),
            generationConfig = GeminiGenerationConfig(
                responseMimeType = "application/json",
                responseJsonSchema = parsedMealSchema,
                maxOutputTokens = ESTIMATE_MAX_OUTPUT_TOKENS,
                temperature = ESTIMATE_TEMPERATURE,
            ),
            tools = if (enableGoogleSearchGrounding) {
                listOf(GeminiTool(googleSearch = buildJsonObject {}))
            } else {
                null
            },
        )

        val streamedResponse = try {
            executeGenerateContent(
                modelId = normalizedModelId,
                apiKey = trimmedKey,
                request = requestBody,
            )
        } catch (e: HttpRequestTimeoutException) {
            return GeminiEstimateResult.Failure(
                GeminiClientError.NetworkError("Request timed out while contacting Gemini.")
            )
        } catch (e: KtorSocketTimeoutException) {
            return GeminiEstimateResult.Failure(
                GeminiClientError.NetworkError("Socket timed out while contacting Gemini.")
            )
        } catch (e: ConnectTimeoutException) {
            return GeminiEstimateResult.Failure(
                GeminiClientError.NetworkError("Connection timed out while contacting Gemini.")
            )
        } catch (e: JavaSocketTimeoutException) {
            return GeminiEstimateResult.Failure(
                GeminiClientError.NetworkError("Connection timed out while contacting Gemini.")
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: UnresolvedAddressException) {
            return GeminiEstimateResult.Failure(
                GeminiClientError.NetworkError("Could not reach Gemini API host.")
            )
        } catch (e: IllegalArgumentException) {
            return GeminiEstimateResult.Failure(mapPostIllegalArgument(e))
        } catch (e: IOException) {
            return GeminiEstimateResult.Failure(
                GeminiClientError.NetworkError(
                    redactApiKey(e.message, trimmedKey)
                        ?.takeIf { it.isNotBlank() }
                        ?: "Network error while contacting Gemini."
                )
            )
        }

        val (statusCode, isSuccess, rawBody) = when (streamedResponse) {
            is StreamedResponse.Body -> Triple(
                streamedResponse.statusCode,
                streamedResponse.isSuccess,
                streamedResponse.text,
            )
            StreamedResponse.TooLarge -> {
                return GeminiEstimateResult.Failure(
                    GeminiClientError.MalformedResponse("Gemini response exceeded maximum allowed size.")
                )
            }
            is StreamedResponse.ReadIoFailure -> {
                return GeminiEstimateResult.Failure(
                    GeminiClientError.NetworkError("Failed to read Gemini response.")
                )
            }
        }

        val decodedEnvelope = decodeEnvelopeOrNull(rawBody)
        if (!isSuccess) {
            return GeminiEstimateResult.Failure(
                mapHttpError(
                    statusCode = statusCode,
                    apiError = decodedEnvelope?.error,
                    apiKey = trimmedKey,
                )
            )
        }

        if (decodedEnvelope == null) {
            return GeminiEstimateResult.Failure(
                GeminiClientError.MalformedResponse("Gemini returned invalid response JSON.")
            )
        }

        decodedEnvelope.error?.let { apiError ->
            return GeminiEstimateResult.Failure(
                mapApiErrorBody(apiError = apiError, apiKey = trimmedKey)
            )
        }

        val candidateText = decodedEnvelope.candidates
            .firstOrNull()
            ?.content
            ?.parts
            ?.mapNotNull { it.text }
            ?.joinToString(separator = "")
            ?.trim()

        if (candidateText.isNullOrBlank()) {
            return GeminiEstimateResult.Failure(
                GeminiClientError.MalformedResponse("Gemini returned no meal items.")
            )
        }

        val cleanedJson = stripMarkdownCodeFences(candidateText)
        val parsedMeal = try {
            geminiJson.decodeFromString(ParsedMealResult.serializer(), cleanedJson)
        } catch (_: SerializationException) {
            return GeminiEstimateResult.Failure(
                GeminiClientError.MalformedResponse("Could not parse structured meal JSON from Gemini.")
            )
        } catch (_: IllegalArgumentException) {
            return GeminiEstimateResult.Failure(
                GeminiClientError.MalformedResponse("Could not parse structured meal JSON from Gemini.")
            )
        }

        val validationError = validateParsedMealResult(parsedMeal)
        if (validationError != null) {
            return GeminiEstimateResult.Failure(
                GeminiClientError.MalformedResponse(validationError)
            )
        }

        return GeminiEstimateResult.Success(parsedMeal)
    }

    override suspend fun testConnection(
        modelId: String,
        apiKey: String,
    ): GeminiTestConnectionResult {
        if (!AiModelValidation.isValidModelId(modelId)) {
            return GeminiTestConnectionResult.Failure(
                GeminiClientError.BadRequest(
                    statusCode = 400,
                    message = "Invalid Gemini model ID.",
                )
            )
        }
        val trimmedKey = apiKey.trim()
        validateApiKeyOrError(trimmedKey)?.let { keyError ->
            return GeminiTestConnectionResult.Failure(keyError)
        }

        val normalizedModelId = modelId.trim()
        val requestBody = GeminiGenerateContentRequest(
            contents = listOf(
                GeminiContent(
                    role = "user",
                    parts = listOf(GeminiPart(text = "ping")),
                )
            ),
            generationConfig = GeminiGenerationConfig(
                maxOutputTokens = TEST_CONNECTION_MAX_OUTPUT_TOKENS,
                temperature = TEST_CONNECTION_TEMPERATURE,
            ),
        )

        val streamedResponse = try {
            executeGenerateContent(
                modelId = normalizedModelId,
                apiKey = trimmedKey,
                request = requestBody,
            )
        } catch (e: HttpRequestTimeoutException) {
            return GeminiTestConnectionResult.Failure(
                GeminiClientError.NetworkError("Connection test timed out.")
            )
        } catch (e: KtorSocketTimeoutException) {
            return GeminiTestConnectionResult.Failure(
                GeminiClientError.NetworkError("Connection test timed out.")
            )
        } catch (e: ConnectTimeoutException) {
            return GeminiTestConnectionResult.Failure(
                GeminiClientError.NetworkError("Connection test timed out.")
            )
        } catch (e: JavaSocketTimeoutException) {
            return GeminiTestConnectionResult.Failure(
                GeminiClientError.NetworkError("Connection test timed out.")
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: UnresolvedAddressException) {
            return GeminiTestConnectionResult.Failure(
                GeminiClientError.NetworkError("Could not reach Gemini API host.")
            )
        } catch (e: IllegalArgumentException) {
            return GeminiTestConnectionResult.Failure(mapPostIllegalArgument(e))
        } catch (e: IOException) {
            return GeminiTestConnectionResult.Failure(
                GeminiClientError.NetworkError(
                    redactApiKey(e.message, trimmedKey)
                        ?.takeIf { it.isNotBlank() }
                        ?: "Network error while testing Gemini connection."
                )
            )
        }

        val (statusCode, isSuccess, rawBody) = when (streamedResponse) {
            is StreamedResponse.Body -> Triple(
                streamedResponse.statusCode,
                streamedResponse.isSuccess,
                streamedResponse.text,
            )
            StreamedResponse.TooLarge -> {
                return GeminiTestConnectionResult.Failure(
                    GeminiClientError.MalformedResponse("Gemini response exceeded maximum allowed size.")
                )
            }
            is StreamedResponse.ReadIoFailure -> {
                return GeminiTestConnectionResult.Failure(
                    GeminiClientError.NetworkError("Failed to read Gemini connection test response.")
                )
            }
        }

        val decodedEnvelope = if (rawBody.isBlank()) null else decodeEnvelopeOrNull(rawBody)
        if (!isSuccess) {
            return GeminiTestConnectionResult.Failure(
                mapHttpError(
                    statusCode = statusCode,
                    apiError = decodedEnvelope?.error,
                    apiKey = trimmedKey,
                )
            )
        }

        if (rawBody.isNotBlank() && decodedEnvelope == null) {
            return GeminiTestConnectionResult.Failure(
                GeminiClientError.MalformedResponse("Gemini returned an unexpected response.")
            )
        }

        decodedEnvelope?.error?.let { apiError ->
            return GeminiTestConnectionResult.Failure(
                mapApiErrorBody(apiError = apiError, apiKey = trimmedKey)
            )
        }

        // Succeed on any 2xx response where error == null, even if a thinking model omits candidate text
        // when maxOutputTokens = 8 (e.g., finishReason = "MAX_TOKENS").
        return GeminiTestConnectionResult.Success
    }

    private sealed interface StreamedResponse {
        data class Body(val statusCode: Int, val isSuccess: Boolean, val text: String) : StreamedResponse
        data object TooLarge : StreamedResponse
        data class ReadIoFailure(val exception: IOException) : StreamedResponse
    }

    private suspend fun executeGenerateContent(
        modelId: String,
        apiKey: String,
        request: GeminiGenerateContentRequest,
    ): StreamedResponse {
        val trimmedBase = baseUrl.trimEnd('/')
        return httpClient.preparePost("$trimmedBase/v1beta/models/$modelId:generateContent") {
            contentType(ContentType.Application.Json)
            header(API_KEY_HEADER, apiKey)
            setBody(request)
        }.execute { response ->
            val bodyResult = try {
                readBoundedResponseBody(response)
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                return@execute StreamedResponse.ReadIoFailure(e)
            }
            when (bodyResult) {
                is BoundedBodyResult.Success -> StreamedResponse.Body(
                    statusCode = response.status.value,
                    isSuccess = response.status.isSuccess(),
                    text = bodyResult.text,
                )
                BoundedBodyResult.TooLarge -> StreamedResponse.TooLarge
            }
        }
    }

    private sealed interface BoundedBodyResult {
        data class Success(val text: String) : BoundedBodyResult
        data object TooLarge : BoundedBodyResult
    }

    private suspend fun readBoundedResponseBody(response: HttpResponse): BoundedBodyResult {
        val declaredLength = response.contentLength()
        if (declaredLength != null && declaredLength > MAX_RESPONSE_BYTES) {
            response.bodyAsChannel().cancel()
            return BoundedBodyResult.TooLarge
        }
        val channel = response.bodyAsChannel()
        val output = ByteArrayOutputStream(
            declaredLength?.toInt()?.coerceIn(0, MAX_RESPONSE_BYTES) ?: RESPONSE_READ_BUFFER_BYTES,
        )
        val buffer = ByteArray(RESPONSE_READ_BUFFER_BYTES)
        var totalBytes = 0
        while (true) {
            val bytesRead = channel.readAvailable(buffer, 0, buffer.size)
            if (bytesRead == -1) break
            if (bytesRead == 0) continue
            if (totalBytes + bytesRead > MAX_RESPONSE_BYTES) {
                channel.cancel()
                return BoundedBodyResult.TooLarge
            }
            output.write(buffer, 0, bytesRead)
            totalBytes += bytesRead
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
        val charset = response.charset() ?: Charsets.UTF_8
        return BoundedBodyResult.Success(String(output.toByteArray(), charset))
    }

    private fun decodeEnvelopeOrNull(rawBody: String): GeminiGenerateContentResponse? {
        if (rawBody.isBlank()) return null
        return try {
            geminiJson.decodeFromString(GeminiGenerateContentResponse.serializer(), rawBody)
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun mapHttpError(
        statusCode: Int,
        apiError: GeminiApiErrorBody?,
        apiKey: String,
    ): GeminiClientError {
        val serverMessage = redactApiKey(apiError?.message, apiKey)?.takeIf { it.isNotBlank() }
        return when (statusCode) {
            401, 403 -> GeminiClientError.Unauthorized(
                statusCode = statusCode,
                message = serverMessage
                    ?: "Gemini API key was rejected or lacks permission (HTTP $statusCode).",
            )
            429 -> GeminiClientError.RateLimited(
                message = serverMessage
                    ?: "Gemini API rate limit reached. Wait a moment and try again.",
            )
            in 500..599 -> GeminiClientError.ServerError(
                statusCode = statusCode,
                message = serverMessage
                    ?: "Gemini service is temporarily unavailable (HTTP $statusCode).",
            )
            in 400..499 -> GeminiClientError.BadRequest(
                statusCode = statusCode,
                message = serverMessage
                    ?: "Gemini rejected the request (HTTP $statusCode).",
            )
            else -> GeminiClientError.ServerError(
                statusCode = statusCode,
                message = serverMessage
                    ?: "Unexpected Gemini HTTP status $statusCode.",
            )
        }
    }

    private fun mapApiErrorBody(
        apiError: GeminiApiErrorBody,
        apiKey: String,
    ): GeminiClientError {
        val code = apiError.code
        return if (code != null && code >= 400) {
            mapHttpError(statusCode = code, apiError = apiError, apiKey = apiKey)
        } else {
            GeminiClientError.MalformedResponse(
                redactApiKey(apiError.message, apiKey)?.takeIf { it.isNotBlank() }
                    ?: "Gemini returned an error response."
            )
        }
    }

    private fun validateParsedMealResult(result: ParsedMealResult): String? {
        if (result.items.isEmpty()) {
            return "Gemini returned no food items."
        }
        if (result.items.size > MAX_AI_MEAL_ITEMS) {
            return "Gemini returned too many food items (max $MAX_AI_MEAL_ITEMS)."
        }
        for (item in result.items) {
            if (item.name.isBlank() || '\u0000' in item.name || item.name.length > MAX_AI_FOOD_NAME_LENGTH) {
                return "Gemini returned an item with an invalid name."
            }
            if ('\u0000' in item.assumptions || item.assumptions.length > MAX_AI_ASSUMPTIONS_LENGTH) {
                return "Gemini returned an item with invalid assumptions text."
            }
            if (!item.estimatedGrams.isFinite() ||
                item.estimatedGrams <= 0.0 ||
                item.estimatedGrams > ValidationGuards.MAX_DOMAIN_REAL
            ) {
                return "Gemini returned invalid portion grams for '${item.name}'."
            }
            if (!isValidMacro(item.kcal) ||
                !isValidMacro(item.proteinG) ||
                !isValidMacro(item.carbsG) ||
                !isValidMacro(item.fatG)
            ) {
                return "Gemini returned invalid macro values for '${item.name}'."
            }
            val servingQty = item.servingQuantity
            if (servingQty != null &&
                (!servingQty.isFinite() ||
                    servingQty <= 0.0 ||
                    servingQty > ValidationGuards.MAX_DOMAIN_REAL)
            ) {
                return "Gemini returned an invalid serving quantity for '${item.name}'."
            }
            val servingUnit = item.servingUnit
            if (servingUnit != null && ('\u0000' in servingUnit || servingUnit.length > MAX_AI_SERVING_UNIT_LENGTH)) {
                return "Gemini returned an invalid serving unit for '${item.name}'."
            }
        }
        return null
    }

    private fun isValidMacro(value: Double): Boolean =
        value.isFinite() && value >= 0.0 && value <= ValidationGuards.MAX_DOMAIN_REAL

    private fun validateApiKeyOrError(trimmedKey: String): GeminiClientError.Unauthorized? {
        if (trimmedKey.isEmpty()) {
            return GeminiClientError.Unauthorized(
                statusCode = 401,
                message = "Gemini API key is missing.",
            )
        }
        if (trimmedKey.any { it.isISOControl() || it.code !in 0x21..0x7E }) {
            return GeminiClientError.Unauthorized(
                statusCode = 401,
                message = "Gemini API key contains invalid characters.",
            )
        }
        return null
    }

    private fun mapPostIllegalArgument(error: IllegalArgumentException): GeminiClientError {
        val isHeaderError = error::class.simpleName?.contains("Header", ignoreCase = true) == true ||
            error.message?.contains("header", ignoreCase = true) == true
        return if (isHeaderError) {
            GeminiClientError.Unauthorized(
                statusCode = 401,
                message = "Gemini API key contains invalid header characters.",
            )
        } else {
            GeminiClientError.BadRequest(
                statusCode = 400,
                message = "Invalid Gemini request configuration.",
            )
        }
    }

    private fun redactApiKey(text: String?, apiKey: String): String? {
        if (text == null) return null
        if (apiKey.isEmpty()) return text
        return text.replace(apiKey, "[REDACTED]")
    }

    override fun close() {
        httpClient.close()
    }

    override fun toString(): String = "ByokGeminiRestClient(baseUrl=$baseUrl)"

    companion object {
        const val DEFAULT_BASE_URL = "https://generativelanguage.googleapis.com"
        const val API_KEY_HEADER = "x-goog-api-key"
        const val CONNECT_TIMEOUT_MS = 15_000L
        const val REQUEST_TIMEOUT_MS = 45_000L
        const val SOCKET_TIMEOUT_MS = 45_000L
        private const val ESTIMATE_TEMPERATURE = 0.2
        internal const val ESTIMATE_MAX_OUTPUT_TOKENS = 4096
        internal const val MAX_RESPONSE_BYTES = 1_048_576
        private const val RESPONSE_READ_BUFFER_BYTES = 8192
        internal const val MAX_AI_MEAL_ITEMS = 25
        internal const val MAX_AI_FOOD_NAME_LENGTH = 200
        internal const val MAX_AI_ASSUMPTIONS_LENGTH = 500
        internal const val MAX_AI_SERVING_UNIT_LENGTH = 40
        private const val TEST_CONNECTION_MAX_OUTPUT_TOKENS = 8
        private const val TEST_CONNECTION_TEMPERATURE = 0.0

        private const val SYSTEM_INSTRUCTION_PROMPT =
            "You are a nutrition estimation assistant. Identify each distinct food item in the meal, " +
                "estimate portion weight in grams (estimatedGrams > 0), and estimate calories (kcal), " +
                "proteinG, carbsG, and fatG for that portion. When natural for the food, also provide " +
                "servingQuantity (> 0) and a singular servingUnit (e.g., \"piece\", \"slice\", \"cup\", " +
                "\"bowl\", \"tbsp\", \"stick\"). Provide concise assumptions and confidence " +
                "(HIGH, MEDIUM, or LOW). Output strictly matching the JSON schema."
    }
}
