package com.kcalio.app.data.ai

import com.kcalio.app.domain.model.AiProviderProtocol
import com.kcalio.app.domain.model.ParsedMealResult

data class ByokRequestConfig(
    val protocol: AiProviderProtocol,
    val baseUrl: String,
    val modelId: String,
    val apiKey: String = "",
    val allowLocalHttp: Boolean = false,
    val enableGoogleSearchGrounding: Boolean = false,
    val requiresApiKey: Boolean = true,
) {
    override fun toString(): String =
        "ByokRequestConfig(protocol=$protocol, baseUrl=$baseUrl, modelId=$modelId, " +
            "hasApiKey=${apiKey.isNotBlank()}, allowLocalHttp=$allowLocalHttp, " +
            "enableGoogleSearchGrounding=$enableGoogleSearchGrounding, requiresApiKey=$requiresApiKey)"
}

sealed interface ByokClientError {
    val message: String

    data class Unauthorized(
        val statusCode: Int,
        override val message: String,
    ) : ByokClientError

    data class RateLimited(
        override val message: String,
    ) : ByokClientError

    data class ServerError(
        val statusCode: Int,
        override val message: String,
    ) : ByokClientError

    data class BadRequest(
        val statusCode: Int,
        override val message: String,
    ) : ByokClientError

    data class NetworkError(
        override val message: String,
    ) : ByokClientError

    data class MalformedResponse(
        override val message: String,
    ) : ByokClientError
}

sealed interface ByokEstimateResult {
    data class Success(val result: ParsedMealResult) : ByokEstimateResult
    data class Failure(val error: ByokClientError) : ByokEstimateResult
}

sealed interface ByokTestConnectionResult {
    data object Success : ByokTestConnectionResult
    data class Failure(val error: ByokClientError) : ByokTestConnectionResult
}

interface ByokAiClient {
    suspend fun estimateMeal(
        config: ByokRequestConfig,
        prompt: String,
        image: EncodedMealImage? = null,
    ): ByokEstimateResult

    suspend fun testConnection(
        config: ByokRequestConfig,
    ): ByokTestConnectionResult
}
