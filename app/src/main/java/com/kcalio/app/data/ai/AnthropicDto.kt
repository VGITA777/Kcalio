package com.kcalio.app.data.ai

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class AnthropicMessageRequest(
    val model: String,
    @SerialName("max_tokens")
    val maxTokens: Int,
    val system: String? = null,
    val messages: List<AnthropicInputMessage>,
    val temperature: Double? = null,
)

@Serializable
data class AnthropicInputMessage(
    val role: String,
    val content: List<AnthropicInputContentBlock>,
)

@Serializable
data class AnthropicInputContentBlock(
    val type: String,
    val text: String? = null,
    val source: AnthropicImageSource? = null,
)

@Serializable
data class AnthropicImageSource(
    val type: String = "base64",
    @SerialName("media_type")
    val mediaType: String,
    val data: String,
)

@Serializable
data class AnthropicMessageResponse(
    val content: List<AnthropicResponseContentBlock> = emptyList(),
    val error: AnthropicApiError? = null,
)

@Serializable
data class AnthropicResponseContentBlock(
    val type: String? = null,
    val text: String? = null,
)

@Serializable
data class AnthropicApiError(
    val type: String? = null,
    val message: String? = null,
)
