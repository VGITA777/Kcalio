package com.kcalio.app.data.ai

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

@Serializable
data class GeminiGenerateContentRequest(
    val contents: List<GeminiContent>,
    val systemInstruction: GeminiContent? = null,
    val generationConfig: GeminiGenerationConfig,
    val tools: List<GeminiTool>? = null,
)

@Serializable
data class GeminiContent(
    val role: String? = null,
    val parts: List<GeminiPart> = emptyList(),
)

@Serializable
data class GeminiPart(
    val text: String? = null,
    val inlineData: GeminiInlineData? = null,
)

@Serializable
data class GeminiInlineData(
    val mimeType: String,
    val data: String,
)

@Serializable
data class GeminiGenerationConfig(
    val responseMimeType: String? = null,
    val responseJsonSchema: JsonObject? = null,
    val maxOutputTokens: Int? = null,
    val temperature: Double? = null,
)

@Serializable
data class GeminiTool(
    @SerialName("google_search")
    val googleSearch: JsonObject? = null,
)

@Serializable
data class GeminiGenerateContentResponse(
    val candidates: List<GeminiCandidate> = emptyList(),
    val error: GeminiApiErrorBody? = null,
)

@Serializable
data class GeminiCandidate(
    val content: GeminiContent? = null,
    val finishReason: String? = null,
)

@Serializable
data class GeminiApiErrorBody(
    val code: Int? = null,
    val message: String? = null,
    val status: String? = null,
)

internal fun buildParsedMealResponseSchema(): JsonObject = buildJsonObject {
    put("type", "object")
    putJsonObject("properties") {
        putJsonObject("items") {
            put("type", "array")
            putJsonObject("items") {
                put("type", "object")
                putJsonObject("properties") {
                    putJsonObject("name") {
                        put("type", "string")
                    }
                    putJsonObject("estimatedGrams") {
                        put("type", "number")
                        put("minimum", 0.1)
                    }
                    putJsonObject("kcal") {
                        put("type", "number")
                        put("minimum", 0)
                    }
                    putJsonObject("proteinG") {
                        put("type", "number")
                        put("minimum", 0)
                    }
                    putJsonObject("carbsG") {
                        put("type", "number")
                        put("minimum", 0)
                    }
                    putJsonObject("fatG") {
                        put("type", "number")
                        put("minimum", 0)
                    }
                    putJsonObject("servingQuantity") {
                        put("type", "number")
                        put("minimum", 0.01)
                    }
                    putJsonObject("servingUnit") {
                        put("type", "string")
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
