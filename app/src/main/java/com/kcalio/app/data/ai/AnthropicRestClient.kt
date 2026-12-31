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
import java.io.IOException

class AnthropicRestClient internal constructor(
    private val httpClient: HttpClient,
    private val ownsHttpClient: Boolean,
) : ByokAiClient, AutoCloseable {

    constructor(
        engine: HttpClientEngine = createNoRedirectOkHttpEngine(),
    ) : this(
        httpClient = createByokHttpClient(engine),
        ownsHttpClient = true,
    )

    override suspend fun estimateMeal(
        config: ByokRequestConfig,
        prompt: String,
        image: EncodedMealImage?,
    ): ByokEstimateResult {
        if (!AiModelValidation.isValidModelId(config.modelId, AiProviderProtocol.ANTHROPIC)) {
            return ByokEstimateResult.Failure(
                ByokClientError.BadRequest(
                    statusCode = 400,
                    message = "Invalid Anthropic model ID.",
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
        val userText = if (trimmedPrompt.isNotEmpty()) trimmedPrompt else PHOTO_DEFAULT_PROMPT
        val contentBlocks = buildList {
            if (image != null) {
                add(
                    AnthropicInputContentBlock(
                        type = "image",
                        source = AnthropicImageSource(
                            type = "base64",
                            mediaType = image.mimeType,
                            data = image.base64Data,
                        ),
                    )
                )
            }
            add(
                AnthropicInputContentBlock(
                    type = "text",
                    text = userText,
                )
            )
        }

        val requestBody = AnthropicMessageRequest(
            model = normalizedModelId,
            maxTokens = ESTIMATE_MAX_OUTPUT_TOKENS,
            system = NUTRITION_SYSTEM_PROMPT,
            messages = listOf(
                AnthropicInputMessage(
                    role = "user",
                    content = contentBlocks,
                )
            ),
            temperature = ESTIMATE_TEMPERATURE,
        )

        val streamedResponse = try {
            executeMessages(
                normalizedBaseUrl = normalizedBase,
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
                    ByokClientError.MalformedResponse("Anthropic response exceeded maximum allowed size.")
                )
            }
            is StreamedResponse.ReadIoFailure -> {
                return ByokEstimateResult.Failure(
                    ByokClientError.NetworkError("Failed to read Anthropic response.")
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
                ByokClientError.MalformedResponse("Anthropic returned invalid response JSON.")
            )
        }

        decodedEnvelope.error?.let { apiError ->
            return ByokEstimateResult.Failure(
                mapApiErrorBody(apiError = apiError, apiKey = trimmedKey)
            )
        }

        val candidateText = decodedEnvelope.content
            .filter { it.type == null || it.type == "text" }
            .mapNotNull { it.text }
            .joinToString(separator = "")
            .trim()

        if (candidateText.isBlank()) {
            return ByokEstimateResult.Failure(
                ByokClientError.MalformedResponse("Anthropic returned no meal items.")
            )
        }

        val stripped = stripMarkdownCodeFences(candidateText)
        val jsonPayload = extractFirstBalancedJsonObject(stripped) ?: stripped
        val parsedMeal = try {
            byokJson.decodeFromString(ParsedMealResult.serializer(), jsonPayload)
        } catch (_: SerializationException) {
            return ByokEstimateResult.Failure(
                ByokClientError.MalformedResponse("Could not parse structured meal JSON from Anthropic.")
            )
        } catch (_: IllegalArgumentException) {
            return ByokEstimateResult.Failure(
                ByokClientError.MalformedResponse("Could not parse structured meal JSON from Anthropic.")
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
        if (!AiModelValidation.isValidModelId(config.modelId, AiProviderProtocol.ANTHROPIC)) {
            return ByokTestConnectionResult.Failure(
                ByokClientError.BadRequest(
                    statusCode = 400,
                    message = "Invalid Anthropic model ID.",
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
        val requestBody = AnthropicMessageRequest(
            model = normalizedModelId,
            maxTokens = TEST_CONNECTION_MAX_OUTPUT_TOKENS,
            messages = listOf(
                AnthropicInputMessage(
                    role = "user",
                    content = listOf(AnthropicInputContentBlock(type = "text", text = "ping")),
                )
            ),
            temperature = TEST_CONNECTION_TEMPERATURE,
        )

        val streamedResponse = try {
            executeMessages(
                normalizedBaseUrl = normalizedBase,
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
                    ByokClientError.MalformedResponse("Anthropic response exceeded maximum allowed size.")
                )
            }
            is StreamedResponse.ReadIoFailure -> {
                return ByokTestConnectionResult.Failure(
                    ByokClientError.NetworkError("Failed to read Anthropic connection test response.")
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
                ByokClientError.MalformedResponse("Anthropic returned an unexpected response.")
            )
        }

        decodedEnvelope?.error?.let { apiError ->
            return ByokTestConnectionResult.Failure(
                mapApiErrorBody(apiError = apiError, apiKey = trimmedKey)
            )
        }

        return ByokTestConnectionResult.Success
    }

    private suspend fun executeMessages(
        normalizedBaseUrl: String,
        apiKey: String,
        allowLocalHttp: Boolean,
        request: AnthropicMessageRequest,
    ): StreamedResponse {
        return httpClient.preparePost("$normalizedBaseUrl/v1/messages") {
            contentType(ContentType.Application.Json)
            header(INTERNAL_ALLOW_LOCAL_HTTP_HEADER, allowLocalHttp.toString())
            header(ANTHROPIC_VERSION_HEADER, ANTHROPIC_VERSION)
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

    private fun decodeEnvelopeOrNull(rawBody: String): AnthropicMessageResponse? {
        if (rawBody.isBlank()) return null
        return try {
            byokJson.decodeFromString(AnthropicMessageResponse.serializer(), rawBody)
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun mapHttpError(
        statusCode: Int,
        apiError: AnthropicApiError?,
        apiKey: String,
    ): ByokClientError {
        val serverMessage = redactApiKey(apiError?.message, apiKey)?.takeIf { it.isNotBlank() }
        return when (statusCode) {
            401, 403 -> ByokClientError.Unauthorized(
                statusCode = statusCode,
                message = serverMessage
                    ?: "Anthropic API key was rejected or lacks permission (HTTP $statusCode).",
            )
            429 -> ByokClientError.RateLimited(
                message = serverMessage
                    ?: "Anthropic API rate limit reached. Wait a moment and try again.",
            )
            529 -> ByokClientError.ServerError(
                statusCode = 529,
                message = serverMessage
                    ?: "Anthropic service is temporarily overloaded (HTTP 529).",
            )
            in 500..599 -> ByokClientError.ServerError(
                statusCode = statusCode,
                message = serverMessage
                    ?: "Anthropic service is temporarily unavailable (HTTP $statusCode).",
            )
            in 400..499 -> ByokClientError.BadRequest(
                statusCode = statusCode,
                message = serverMessage
                    ?: "Anthropic rejected the request (HTTP $statusCode).",
            )
            else -> ByokClientError.ServerError(
                statusCode = statusCode,
                message = serverMessage
                    ?: "Unexpected Anthropic HTTP status $statusCode.",
            )
        }
    }

    private fun mapApiErrorBody(
        apiError: AnthropicApiError,
        apiKey: String,
    ): ByokClientError {
        val msg = redactApiKey(apiError.message, apiKey)?.takeIf { it.isNotBlank() }
            ?: "Anthropic returned an error response."
        return ByokClientError.MalformedResponse(msg)
    }

    override fun close() {
        if (ownsHttpClient) {
            httpClient.close()
        }
    }

    override fun toString(): String = "AnthropicRestClient"

    companion object {
        const val DEFAULT_BASE_URL = "https://api.anthropic.com"
        const val API_KEY_HEADER = "x-api-key"
        const val ANTHROPIC_VERSION_HEADER = "anthropic-version"
        const val ANTHROPIC_VERSION = "2023-06-01"
        private const val PROVIDER_LABEL = "Anthropic"
    }
}
