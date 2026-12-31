package com.kcalio.app.data.ai

import com.kcalio.app.domain.model.AiEndpointValidation
import com.kcalio.app.domain.model.AiModelValidation
import com.kcalio.app.domain.model.AiProviderProtocol
import com.kcalio.app.domain.model.EndpointValidationResult
import com.kcalio.app.domain.model.ParsedMealResult
import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.request.header
import io.ktor.client.request.preparePost
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.buildJsonObject
import java.io.IOException

class ByokGeminiRestClient internal constructor(
    private val httpClient: HttpClient,
    private val ownsHttpClient: Boolean,
) : ByokAiClient, AutoCloseable {

    constructor(
        engine: HttpClientEngine = createNoRedirectOkHttpEngine(),
    ) : this(
        httpClient = createByokHttpClient(engine),
        ownsHttpClient = true,
    )

    private val parsedMealSchema = buildParsedMealResponseSchema()

    override suspend fun estimateMeal(
        config: ByokRequestConfig,
        prompt: String,
        image: EncodedMealImage?,
    ): ByokEstimateResult {
        if (!AiModelValidation.isValidModelId(config.modelId, AiProviderProtocol.GEMINI)) {
            return ByokEstimateResult.Failure(
                ByokClientError.BadRequest(
                    statusCode = 400,
                    message = "Invalid Gemini model ID.",
                )
            )
        }
        val normalizedBase = when (
            val endpoint = AiEndpointValidation.validate(config.baseUrl, config.allowLocalHttp)
        ) {
            is EndpointValidationResult.Valid -> endpoint.normalizedUrl
            is EndpointValidationResult.Invalid -> {
                return ByokEstimateResult.Failure(
                    ByokClientError.BadRequest(
                        statusCode = 400,
                        message = endpoint.message,
                    )
                )
            }
        }
        val trimmedKey = config.apiKey.trim()
        validateApiKeyOrError(
            rawKey = trimmedKey,
            requiresApiKey = config.requiresApiKey,
            providerLabel = PROVIDER_LABEL,
        )?.let { keyError ->
            return ByokEstimateResult.Failure(keyError)
        }
        val trimmedPrompt = prompt.trim()
        if (trimmedPrompt.isEmpty() && image == null) {
            return ByokEstimateResult.Failure(
                ByokClientError.BadRequest(
                    statusCode = 400,
                    message = "Enter a meal description or attach a photo.",
                )
            )
        }

        val normalizedModelId = config.modelId.trim()
        val requestParts = buildList {
            val userText = if (trimmedPrompt.isNotEmpty()) trimmedPrompt else PHOTO_DEFAULT_PROMPT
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
                parts = listOf(GeminiPart(text = NUTRITION_SYSTEM_PROMPT)),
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
            tools = if (config.enableGoogleSearchGrounding) {
                listOf(GeminiTool(googleSearch = buildJsonObject {}))
            } else {
                null
            },
        )

        val streamedResponse = try {
            executeGenerateContent(
                normalizedBaseUrl = normalizedBase,
                modelId = normalizedModelId,
                apiKey = trimmedKey,
                allowLocalHttp = config.allowLocalHttp,
                request = requestBody,
            )
        } catch (e: Throwable) {
            return ByokEstimateResult.Failure(
                mapTransportException(e, trimmedKey, PROVIDER_LABEL)
            )
        }

        val (statusCode, isSuccess, rawBody) = when (streamedResponse) {
            is StreamedResponse.Body -> Triple(
                streamedResponse.statusCode,
                streamedResponse.isSuccess,
                streamedResponse.text,
            )
            StreamedResponse.TooLarge -> {
                return ByokEstimateResult.Failure(
                    ByokClientError.MalformedResponse("Gemini response exceeded maximum allowed size.")
                )
            }
            is StreamedResponse.ReadIoFailure -> {
                return ByokEstimateResult.Failure(
                    ByokClientError.NetworkError("Failed to read Gemini response.")
                )
            }
        }

        val decodedEnvelope = decodeEnvelopeOrNull(rawBody)
        if (!isSuccess) {
            return ByokEstimateResult.Failure(
                mapHttpError(
                    statusCode = statusCode,
                    apiError = decodedEnvelope?.error,
                    apiKey = trimmedKey,
                )
            )
        }

        if (decodedEnvelope == null) {
            return ByokEstimateResult.Failure(
                ByokClientError.MalformedResponse("Gemini returned invalid response JSON.")
            )
        }

        decodedEnvelope.error?.let { apiError ->
            return ByokEstimateResult.Failure(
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
            return ByokEstimateResult.Failure(
                ByokClientError.MalformedResponse("Gemini returned no meal items.")
            )
        }

        val stripped = stripMarkdownCodeFences(candidateText)
        val jsonPayload = extractFirstBalancedJsonObject(stripped) ?: stripped
        val parsedMeal = try {
            byokJson.decodeFromString(ParsedMealResult.serializer(), jsonPayload)
        } catch (_: SerializationException) {
            return ByokEstimateResult.Failure(
                ByokClientError.MalformedResponse("Could not parse structured meal JSON from Gemini.")
            )
        } catch (_: IllegalArgumentException) {
            return ByokEstimateResult.Failure(
                ByokClientError.MalformedResponse("Could not parse structured meal JSON from Gemini.")
            )
        }

        val validationError = validateParsedMealResult(parsedMeal, PROVIDER_LABEL)
        if (validationError != null) {
            return ByokEstimateResult.Failure(
                ByokClientError.MalformedResponse(validationError)
            )
        }

        return ByokEstimateResult.Success(parsedMeal)
    }

    override suspend fun testConnection(
        config: ByokRequestConfig,
    ): ByokTestConnectionResult {
        if (!AiModelValidation.isValidModelId(config.modelId, AiProviderProtocol.GEMINI)) {
            return ByokTestConnectionResult.Failure(
                ByokClientError.BadRequest(
                    statusCode = 400,
                    message = "Invalid Gemini model ID.",
                )
            )
        }
        val normalizedBase = when (
            val endpoint = AiEndpointValidation.validate(config.baseUrl, config.allowLocalHttp)
        ) {
            is EndpointValidationResult.Valid -> endpoint.normalizedUrl
            is EndpointValidationResult.Invalid -> {
                return ByokTestConnectionResult.Failure(
                    ByokClientError.BadRequest(
                        statusCode = 400,
                        message = endpoint.message,
                    )
                )
            }
        }
        val trimmedKey = config.apiKey.trim()
        validateApiKeyOrError(
            rawKey = trimmedKey,
            requiresApiKey = config.requiresApiKey,
            providerLabel = PROVIDER_LABEL,
        )?.let { keyError ->
            return ByokTestConnectionResult.Failure(keyError)
        }

        val normalizedModelId = config.modelId.trim()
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
                normalizedBaseUrl = normalizedBase,
                modelId = normalizedModelId,
                apiKey = trimmedKey,
                allowLocalHttp = config.allowLocalHttp,
                request = requestBody,
            )
        } catch (e: Throwable) {
            return ByokTestConnectionResult.Failure(
                mapTransportException(e, trimmedKey, PROVIDER_LABEL)
            )
        }

        val (statusCode, isSuccess, rawBody) = when (streamedResponse) {
            is StreamedResponse.Body -> Triple(
                streamedResponse.statusCode,
                streamedResponse.isSuccess,
                streamedResponse.text,
            )
            StreamedResponse.TooLarge -> {
                return ByokTestConnectionResult.Failure(
                    ByokClientError.MalformedResponse("Gemini response exceeded maximum allowed size.")
                )
            }
            is StreamedResponse.ReadIoFailure -> {
                return ByokTestConnectionResult.Failure(
                    ByokClientError.NetworkError("Failed to read Gemini connection test response.")
                )
            }
        }

        val decodedEnvelope = if (rawBody.isBlank()) null else decodeEnvelopeOrNull(rawBody)
        if (!isSuccess) {
            return ByokTestConnectionResult.Failure(
                mapHttpError(
                    statusCode = statusCode,
                    apiError = decodedEnvelope?.error,
                    apiKey = trimmedKey,
                )
            )
        }

        if (rawBody.isNotBlank() && decodedEnvelope == null) {
            return ByokTestConnectionResult.Failure(
                ByokClientError.MalformedResponse("Gemini returned an unexpected response.")
            )
        }

        decodedEnvelope?.error?.let { apiError ->
            return ByokTestConnectionResult.Failure(
                mapApiErrorBody(apiError = apiError, apiKey = trimmedKey)
            )
        }

        return ByokTestConnectionResult.Success
    }

    private suspend fun executeGenerateContent(
        normalizedBaseUrl: String,
        modelId: String,
        apiKey: String,
        allowLocalHttp: Boolean,
        request: GeminiGenerateContentRequest,
    ): StreamedResponse {
        return httpClient.preparePost("$normalizedBaseUrl/v1beta/models/$modelId:generateContent") {
            contentType(ContentType.Application.Json)
            header(INTERNAL_ALLOW_LOCAL_HTTP_HEADER, allowLocalHttp.toString())
            if (apiKey.isNotEmpty()) {
                header(API_KEY_HEADER, apiKey)
            }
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

    private fun decodeEnvelopeOrNull(rawBody: String): GeminiGenerateContentResponse? {
        if (rawBody.isBlank()) return null
        return try {
            byokJson.decodeFromString(GeminiGenerateContentResponse.serializer(), rawBody)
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
    ): ByokClientError {
        val serverMessage = redactApiKey(apiError?.message, apiKey)?.takeIf { it.isNotBlank() }
        return when (statusCode) {
            401, 403 -> ByokClientError.Unauthorized(
                statusCode = statusCode,
                message = serverMessage
                    ?: "Gemini API key was rejected or lacks permission (HTTP $statusCode).",
            )
            429 -> ByokClientError.RateLimited(
                message = serverMessage
                    ?: "Gemini API rate limit reached. Wait a moment and try again.",
            )
            in 500..599 -> ByokClientError.ServerError(
                statusCode = statusCode,
                message = serverMessage
                    ?: "Gemini service is temporarily unavailable (HTTP $statusCode).",
            )
            in 400..499 -> ByokClientError.BadRequest(
                statusCode = statusCode,
                message = serverMessage
                    ?: "Gemini rejected the request (HTTP $statusCode).",
            )
            else -> ByokClientError.ServerError(
                statusCode = statusCode,
                message = serverMessage
                    ?: "Unexpected Gemini HTTP status $statusCode.",
            )
        }
    }

    private fun mapApiErrorBody(
        apiError: GeminiApiErrorBody,
        apiKey: String,
    ): ByokClientError {
        val code = apiError.code
        return if (code != null && code >= 400) {
            mapHttpError(statusCode = code, apiError = apiError, apiKey = apiKey)
        } else {
            ByokClientError.MalformedResponse(
                redactApiKey(apiError.message, apiKey)?.takeIf { it.isNotBlank() }
                    ?: "Gemini returned an error response."
            )
        }
    }

    override fun close() {
        if (ownsHttpClient) {
            httpClient.close()
        }
    }

    override fun toString(): String = "ByokGeminiRestClient"

    companion object {
        const val DEFAULT_BASE_URL = "https://generativelanguage.googleapis.com"
        const val API_KEY_HEADER = "x-goog-api-key"
        private const val PROVIDER_LABEL = "Gemini"
    }
}
