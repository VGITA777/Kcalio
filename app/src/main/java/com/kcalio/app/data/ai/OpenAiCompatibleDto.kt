package com.kcalio.app.data.ai

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

@Serializable
data class OpenAiChatRequest(
    val model: String,
    val messages: List<OpenAiMessage>,
    val temperature: Double? = null,
    @SerialName("max_tokens")
    val maxTokens: Int? = null,
    @SerialName("max_completion_tokens")
    val maxCompletionTokens: Int? = null,
    @SerialName("response_format")
    val responseFormat: JsonObject? = null,
)

@Serializable
data class OpenAiMessage(
    val role: String,
    val content: JsonElement,
)

@Serializable
data class OpenAiChatResponse(
    val choices: List<OpenAiChoice> = emptyList(),
    val error: OpenAiApiError? = null,
)

@Serializable
data class OpenAiChoice(
    val message: OpenAiResponseMessage? = null,
    @SerialName("finish_reason")
    val finishReason: String? = null,
)

@Serializable
data class OpenAiResponseMessage(
    val role: String? = null,
    val content: JsonElement? = null,
)

@Serializable
data class OpenAiApiError(
    val message: String? = null,
    val type: String? = null,
    val code: JsonElement? = null,
)

internal fun buildOpenAiUserContent(
    userText: String,
    image: EncodedMealImage?,
): JsonElement {
    if (image == null) {
        return JsonPrimitive(userText)
    }
    return buildJsonArray {
        addJsonObject {
            put("type", "text")
            put("text", userText)
        }
        addJsonObject {
            put("type", "image_url")
            putJsonObject("image_url") {
                put("url", "data:${image.mimeType};base64,${image.base64Data}")
            }
        }
    }
}

internal fun extractOpenAiMessageText(content: JsonElement?): String? {
    if (content == null || content is JsonNull) return null
    if (content is JsonPrimitive) {
        return if (content.isString) content.content else null
    }
    if (content is JsonArray) {
        val parts = content.mapNotNull { part ->
            val obj = part as? JsonObject ?: return@mapNotNull null
            val partType = (obj["type"] as? JsonPrimitive)?.takeIf { it.isString }?.content
            if (partType != null && partType != "text" && partType != "output_text") {
                return@mapNotNull null
            }
            (obj["text"] as? JsonPrimitive)?.takeIf { it.isString }?.content
        }
        return parts.joinToString(separator = "").takeIf { it.isNotBlank() }
    }
    return null
}

internal fun buildOpenAiJsonSchemaResponseFormat(): JsonObject = buildJsonObject {
    put("type", "json_schema")
    putJsonObject("json_schema") {
        put("name", "parsed_meal_result")
        put("strict", true)
        putJsonObject("schema") {
            put("type", "object")
            put("additionalProperties", false)
            putJsonObject("properties") {
                putJsonObject("items") {
                    put("type", "array")
                    putJsonObject("items") {
                        put("type", "object")
                        put("additionalProperties", false)
                        putJsonObject("properties") {
                            putJsonObject("name") {
                                put("type", "string")
                            }
                            putJsonObject("estimatedGrams") {
                                put("type", "number")
                            }
                            putJsonObject("kcal") {
                                put("type", "number")
                            }
                            putJsonObject("proteinG") {
                                put("type", "number")
                            }
                            putJsonObject("carbsG") {
                                put("type", "number")
                            }
                            putJsonObject("fatG") {
                                put("type", "number")
                            }
                            putJsonObject("servingQuantity") {
                                putJsonArray("type") {
                                    add("number")
                                    add("null")
                                }
                            }
                            putJsonObject("servingUnit") {
                                putJsonArray("type") {
                                    add("string")
                                    add("null")
                                }
                            }
                            putJsonObject("assumptions") {
                                put("type", "string")
                            }
                            putJsonObject("confidence") {
                                put("type", "string")
                                putJsonArray("enum") {
                                    add("HIGH")
                                    add("MEDIUM")
                                    add("LOW")
                                }
                            }
                        }
                        putJsonArray("required") {
                            add("name")
                            add("estimatedGrams")
                            add("kcal")
                            add("proteinG")
                            add("carbsG")
                            add("fatG")
                            add("servingQuantity")
                            add("servingUnit")
                            add("assumptions")
                            add("confidence")
                        }
                    }
                }
            }
            putJsonArray("required") {
                add("items")
            }
        }
    }
}

internal fun buildOpenAiJsonObjectResponseFormat(): JsonObject = buildJsonObject {
    put("type", "json_object")
}
