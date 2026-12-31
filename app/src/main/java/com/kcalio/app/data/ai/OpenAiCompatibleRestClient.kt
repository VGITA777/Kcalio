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
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.IOException

class OpenAiCompatibleRestClient internal constructor(
    private val httpClient: HttpClient,
    private val ownsHttpClient: Boolean,
) : ByokAiClient, AutoCloseable {

    constructor(
        engine: HttpClientEngine = createNoRedirectOkHttpEngine(),
    ) : this(
        httpClient = createByokHttpClient(engine),
        ownsHttpClient = true,
    )

    private enum class ResponseFormatTier {
        JSON_SCHEMA,
        JSON_OBJECT,
        NONE,
    }

    private val jsonSchemaResponseFormat = buildOpenAiJsonSchemaResponseFormat()
    private val jsonObjectResponseFormat = buildOpenAiJsonObjectResponseFormat()

    override suspend fun estimateMeal(
        config: ByokRequestConfig,
        prompt: String,
        image: EncodedMealImage?,
    ): ByokEstimateResult {
        if (!AiModelValidation.isValidModelId(config.modelId, AiProviderProtocol.OPENAI_COMPATIBLE)) {
            return ByokEstimateResult.Failure(
                ByokClientError.BadRequest(
                    statusCode = 400,
                    message = "Invalid OpenAI-compatible model ID.",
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
        val messages = listOf(
            OpenAiMessage(
                role = "system",
                content = JsonPrimitive(NUTRITION_SYSTEM_PROMPT),
            ),
            OpenAiMessage(
                role = "user",
                content = buildOpenAiUserContent(userText = userText, image = image),
            ),
        )

        var tier = ResponseFormatTier.JSON_SCHEMA
        var useMaxCompletionTokens = false

        while (true) {
            val responseFormat: JsonObject? = when (tier) {
                ResponseFormatTier.JSON_SCHEMA -> jsonSchemaResponseFormat
                ResponseFormatTier.JSON_OBJECT -> jsonObjectResponseFormat
                ResponseFormatTier.NONE -> null
            }
            val requestBody = OpenAiChatRequest(
                model = normalizedModelId,
                messages = messages,
                temperature = ESTIMATE_TEMPERATURE,
                maxTokens = if (useMaxCompletionTokens) null else ESTIMATE_MAX_OUTPUT_TOKENS,
                maxCompletionTokens = if (useMaxCompletionTokens) ESTIMATE_MAX_OUTPUT_TOKENS else null,
                responseFormat = responseFormat,
            )

            val streamedResponse = try {
                executeChatCompletions(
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
                        ByokClientError.MalformedResponse("Provider response exceeded maximum allowed size.")
                    )
                }
                is StreamedResponse.ReadIoFailure -> {
                    return ByokEstimateResult.Failure(
                        ByokClientError.NetworkError("Failed to read provider response.")
                    )
                }
            }

            val decodedEnvelope = decodeEnvelopeOrNull(rawBody)
            if (!isSuccess) {
                if (statusCode == 400 || statusCode == 422) {
                    val errorHint = decodedEnvelope?.error?.message ?: rawBody
                    if (!useMaxCompletionTokens && mentionsMaxCompletionTokens(errorHint)) {
                        useMaxCompletionTokens = true
                        continue
                    }
                    if (tier != ResponseFormatTier.NONE) {
                        tier = when (tier) {
                            ResponseFormatTier.JSON_SCHEMA -> ResponseFormatTier.JSON_OBJECT
                            ResponseFormatTier.JSON_OBJECT -> ResponseFormatTier.NONE
                            ResponseFormatTier.NONE -> ResponseFormatTier.NONE
                        }
                        continue
                    }
                }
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
                    ByokClientError.MalformedResponse("Provider returned invalid response JSON.")
                )
            }

            decodedEnvelope.error?.let { apiError ->
                return ByokEstimateResult.Failure(
                    mapApiErrorBody(apiError = apiError, apiKey = trimmedKey)
                )
            }

            val contentText = extractOpenAiMessageText(
                decodedEnvelope.choices.firstOrNull()?.message?.content,
            )?.trim()

            if (contentText.isNullOrBlank()) {
                return ByokEstimateResult.Failure(
                    ByokClientError.MalformedResponse("Provider returned no meal items.")
                )
            }

            val stripped = stripMarkdownCodeFences(contentText)
            val jsonPayload = extractFirstBalancedJsonObject(stripped) ?: stripped
            val parsedMeal = try {
                byokJson.decodeFromString(ParsedMealResult.serializer(), jsonPayload)
            } catch (_: SerializationException) {
                return ByokEstimateResult.Failure(
                    ByokClientError.MalformedResponse("Could not parse structured meal JSON from provider.")
                )
            } catch (_: IllegalArgumentException) {
                return ByokEstimateResult.Failure(
                    ByokClientError.MalformedResponse("Could not parse structured meal JSON from provider.")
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
    }

    override suspend fun testConnection(
        config: ByokRequestConfig,
    ): ByokTestConnectionResult {
        if (!AiModelValidation.isValidModelId(config.modelId, AiProviderProtocol.OPENAI_COMPATIBLE)) {
            return ByokTestConnectionResult.Failure(
                ByokClientError.BadRequest(
                    statusCode = 400,
                    message = "Invalid OpenAI-compatible model ID.",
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
        val messages = listOf(
            OpenAiMessage(
                role = "user",
                content = JsonPrimitive("ping"),
            ),
        )

        var useMaxCompletionTokens = false
        while (true) {
            val requestBody = OpenAiChatRequest(
                model = normalizedModelId,
                messages = messages,
                temperature = TEST_CONNECTION_TEMPERATURE,
                maxTokens = if (useMaxCompletionTokens) null else TEST_CONNECTION_MAX_OUTPUT_TOKENS,
                maxCompletionTokens = if (useMaxCompletionTokens) TEST_CONNECTION_MAX_OUTPUT_TOKENS else null,
            )

            val streamedResponse = try {
                executeChatCompletions(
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
                        ByokClientError.MalformedResponse("Provider response exceeded maximum allowed size.")
                    )
                }
                is StreamedResponse.ReadIoFailure -> {
                    return ByokTestConnectionResult.Failure(
                        ByokClientError.NetworkError("Failed to read provider connection test response.")
                    )
                }
            }

            val decodedEnvelope = if (rawBody.isBlank()) null else decodeEnvelopeOrNull(rawBody)
            if (!isSuccess) {
                if ((statusCode == 400 || statusCode == 422) && !useMaxCompletionTokens) {
                    val errorHint = decodedEnvelope?.error?.message ?: rawBody
                    if (mentionsMaxCompletionTokens(errorHint)) {
                        useMaxCompletionTokens = true
                        continue
                    }
                }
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
                    ByokClientError.MalformedResponse("Provider returned an unexpected response.")
                )
            }

            decodedEnvelope?.error?.let { apiError ->
                return ByokTestConnectionResult.Failure(
                    mapApiErrorBody(apiError = apiError, apiKey = trimmedKey)
                )
            }

            return ByokTestConnectionResult.Success
        }
    }

    private suspend fun executeChatCompletions(
        normalizedBaseUrl: String,
        apiKey: String,
        allowLocalHttp: Boolean,
        request: OpenAiChatRequest,
    ): StreamedResponse {
        return httpClient.preparePost("$normalizedBaseUrl/chat/completions") {
            contentType(ContentType.Application.Json)
            header(INTERNAL_ALLOW_LOCAL_HTTP_HEADER, allowLocalHttp.toString())
            if (apiKey.isNotEmpty()) {
                header(HttpHeaders.Authorization, "Bearer $apiKey")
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

    private fun mentionsMaxCompletionTokens(text: String): Boolean =
        text.contains("max_tokens", ignoreCase = true) ||
            text.contains("max_completion_tokens", ignoreCase = true)

    private fun decodeEnvelopeOrNull(rawBody: String): OpenAiChatResponse? {
        if (rawBody.isBlank()) return null
        return try {
            byokJson.decodeFromString(OpenAiChatResponse.serializer(), rawBody)
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun mapHttpError(
        statusCode: Int,
        apiError: OpenAiApiError?,
        apiKey: String,
    ): ByokClientError {
        val serverMessage = redactApiKey(apiError?.message, apiKey)?.takeIf { it.isNotBlank() }
        return when (statusCode) {
            401, 403 -> ByokClientError.Unauthorized(
                statusCode = statusCode,
                message = serverMessage
                    ?: "API key was rejected or lacks permission (HTTP $statusCode).",
            )
            429 -> ByokClientError.RateLimited(
                message = serverMessage
                    ?: "API rate limit reached. Wait a moment and try again.",
            )
            in 500..599 -> ByokClientError.ServerError(
                statusCode = statusCode,
                message = serverMessage
                    ?: "Provider service is temporarily unavailable (HTTP $statusCode).",
            )
            in 400..499 -> ByokClientError.BadRequest(
                statusCode = statusCode,
                message = serverMessage
                    ?: "Provider rejected the request (HTTP $statusCode).",
            )
            else -> ByokClientError.ServerError(
                statusCode = statusCode,
                message = serverMessage
                    ?: "Unexpected provider HTTP status $statusCode.",
            )
        }
    }

    private fun mapApiErrorBody(
        apiError: OpenAiApiError,
        apiKey: String,
    ): ByokClientError {
        val msg = redactApiKey(apiError.message, apiKey)?.takeIf { it.isNotBlank() }
            ?: "Provider returned an error response."
        return ByokClientError.MalformedResponse(msg)
    }

    override fun close() {
        if (ownsHttpClient) {
            httpClient.close()
        }
    }

    override fun toString(): String = "OpenAiCompatibleRestClient"

    companion object {
        private const val PROVIDER_LABEL = "Provider"
    }
}
