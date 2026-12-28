package com.kcalio.app.data.ai

import com.kcalio.app.domain.model.ParsedMealResult

sealed interface GeminiClientError {
    val message: String

    data class Unauthorized(
        val statusCode: Int,
        override val message: String,
    ) : GeminiClientError

    data class RateLimited(
        override val message: String,
    ) : GeminiClientError

    data class ServerError(
        val statusCode: Int,
        override val message: String,
    ) : GeminiClientError

    data class BadRequest(
        val statusCode: Int,
        override val message: String,
    ) : GeminiClientError

    data class NetworkError(
        override val message: String,
    ) : GeminiClientError

    data class MalformedResponse(
        override val message: String,
    ) : GeminiClientError
}

sealed interface GeminiEstimateResult {
    data class Success(val result: ParsedMealResult) : GeminiEstimateResult
    data class Failure(val error: GeminiClientError) : GeminiEstimateResult
}

sealed interface GeminiTestConnectionResult {
    data object Success : GeminiTestConnectionResult
    data class Failure(val error: GeminiClientError) : GeminiTestConnectionResult
}

interface GeminiCloudClient {
    suspend fun estimateMeal(
        modelId: String,
        apiKey: String,
        prompt: String,
        image: EncodedMealImage? = null,
        enableGoogleSearchGrounding: Boolean = false,
    ): GeminiEstimateResult

    suspend fun testConnection(
        modelId: String,
        apiKey: String,
    ): GeminiTestConnectionResult
}
