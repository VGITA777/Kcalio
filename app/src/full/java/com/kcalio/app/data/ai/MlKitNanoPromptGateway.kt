package com.kcalio.app.data.ai

import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.ExperimentalGenAiApi
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.common.GenAiException
import com.google.mlkit.genai.prompt.Feature
import com.google.mlkit.genai.prompt.GenerateContentRequest
import com.google.mlkit.genai.prompt.Generation
import com.google.mlkit.genai.prompt.GenerativeModel
import com.google.mlkit.genai.prompt.ImagePart
import com.google.mlkit.genai.prompt.SystemInstruction
import com.google.mlkit.genai.prompt.TextPart
import com.google.mlkit.genai.prompt.generateContentRequest
import com.google.mlkit.genai.prompt.generateTypedContentRequest
import com.kcalio.app.domain.model.NanoFeatureStatus
import com.kcalio.app.domain.model.ParsedMealResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

class MlKitNanoPromptGateway(
    private val modelFactory: () -> GenerativeModel = { Generation.getClient() },
) : NanoPromptGateway {

    private val modelLock = Any()

    @Volatile
    private var model: GenerativeModel? = null

    private fun getOrCreateModel(): GenerativeModel {
        model?.let { return it }
        return synchronized(modelLock) {
            model ?: modelFactory().also { model = it }
        }
    }

    override suspend fun checkStatus(): NanoFeatureStatus {
        return try {
            when (getOrCreateModel().checkStatus()) {
                FeatureStatus.AVAILABLE -> NanoFeatureStatus.AVAILABLE
                FeatureStatus.DOWNLOADABLE -> NanoFeatureStatus.DOWNLOADABLE
                FeatureStatus.DOWNLOADING -> NanoFeatureStatus.DOWNLOADING
                else -> NanoFeatureStatus.UNAVAILABLE
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: GenAiException) {
            NanoFeatureStatus.UNAVAILABLE
        } catch (_: IllegalStateException) {
            NanoFeatureStatus.UNAVAILABLE
        } catch (_: UnsupportedOperationException) {
            NanoFeatureStatus.UNAVAILABLE
        } catch (_: SecurityException) {
            NanoFeatureStatus.UNAVAILABLE
        } catch (_: RuntimeException) {
            NanoFeatureStatus.UNAVAILABLE
        }
    }

    override fun download(): Flow<NanoDownloadEvent> {
        val generativeModel = try {
            getOrCreateModel()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val errorCode = (e as? GenAiException)?.errorCode
            return flowOf(
                NanoDownloadEvent.Failed(
                    message = e.message?.takeIf { it.isNotBlank() }
                        ?: "Gemini Nano is unavailable on this device.",
                    errorCode = errorCode,
                )
            )
        }

        return generativeModel.download()
            .map { status ->
                when (status) {
                    is DownloadStatus.DownloadStarted ->
                        NanoDownloadEvent.Started(status.bytesToDownload)
                    is DownloadStatus.DownloadProgress ->
                        NanoDownloadEvent.Progress(status.totalBytesDownloaded)
                    DownloadStatus.DownloadCompleted ->
                        NanoDownloadEvent.Completed
                    is DownloadStatus.DownloadFailed ->
                        NanoDownloadEvent.Failed(
                            message = status.e.message?.takeIf { it.isNotBlank() }
                                ?: "Gemini Nano download failed.",
                            errorCode = status.e.errorCode,
                        )
                }
            }
            .catch { cause ->
                if (cause is CancellationException) throw cause
                val errorCode = (cause as? GenAiException)?.errorCode
                emit(
                    NanoDownloadEvent.Failed(
                        message = cause.message?.takeIf { it.isNotBlank() }
                            ?: "Gemini Nano download failed.",
                        errorCode = errorCode,
                    )
                )
            }
    }

    override suspend fun warmup() {
        try {
            getOrCreateModel().warmup()
        } catch (e: CancellationException) {
            throw e
        } catch (e: GenAiException) {
            throw e.toNanoGatewayException(isStructuredOutputCall = false)
        }
    }

    @OptIn(ExperimentalGenAiApi::class)
    override suspend fun supportsStructuredOutput(): Boolean {
        return try {
            getOrCreateModel().getAvailableFeatures().contains(Feature.STRUCTURED_OUTPUT)
        } catch (e: CancellationException) {
            throw e
        } catch (_: GenAiException) {
            false
        } catch (_: IllegalStateException) {
            false
        } catch (_: UnsupportedOperationException) {
            false
        } catch (_: SecurityException) {
            false
        } catch (_: RuntimeException) {
            false
        }
    }

    @OptIn(ExperimentalGenAiApi::class)
    override suspend fun generateStructuredMeal(
        prompt: String,
        image: NanoMealImage?,
    ): ParsedMealResult? {
        return try {
            val generativeModel = getOrCreateModel()
            val userPrompt = buildStructuredPrompt(prompt)
            val systemInstruction = if (isSystemPromptSupported(generativeModel)) {
                SystemInstruction(STRUCTURED_SYSTEM_PROMPT)
            } else {
                null
            }
            val effectiveText = if (systemInstruction != null) {
                userPrompt
            } else {
                "$STRUCTURED_SYSTEM_PROMPT\n\n$userPrompt"
            }

            val baseRequest = buildBaseRequest(
                text = effectiveText,
                image = image,
                systemInstruction = systemInstruction,
            )
            val typedRequest = generateTypedContentRequest(
                generateContentRequest = baseRequest,
                outputClass = NanoParsedMealResult::class,
            )
            val typedResponse = generativeModel.generateContent(typedRequest)
            typedResponse.candidates.firstOrNull()?.response?.toDomain()
        } catch (e: CancellationException) {
            throw e
        } catch (e: GenAiException) {
            throw e.toNanoGatewayException(isStructuredOutputCall = true)
        }
    }

    @OptIn(ExperimentalGenAiApi::class)
    override suspend fun generateTextMeal(
        prompt: String,
        image: NanoMealImage?,
    ): String {
        return try {
            val generativeModel = getOrCreateModel()
            val userPrompt = buildTextJsonPrompt(prompt)
            val systemInstruction = if (isSystemPromptSupported(generativeModel)) {
                SystemInstruction(TEXT_JSON_SYSTEM_PROMPT)
            } else {
                null
            }
            val effectiveText = if (systemInstruction != null) {
                userPrompt
            } else {
                "$TEXT_JSON_SYSTEM_PROMPT\n\n$userPrompt"
            }

            val request = buildBaseRequest(
                text = effectiveText,
                image = image,
                systemInstruction = systemInstruction,
            )
            val response = generativeModel.generateContent(request)
            response.candidates.firstOrNull()?.text.orEmpty()
        } catch (e: CancellationException) {
            throw e
        } catch (e: GenAiException) {
            throw e.toNanoGatewayException(isStructuredOutputCall = false)
        }
    }

    private suspend fun isSystemPromptSupported(generativeModel: GenerativeModel): Boolean {
        return try {
            generativeModel.getAvailableFeatures().contains(Feature.SYSTEM_PROMPT)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }

    @OptIn(ExperimentalGenAiApi::class)
    private fun buildBaseRequest(
        text: String,
        image: NanoMealImage?,
        systemInstruction: SystemInstruction?,
    ): GenerateContentRequest {
        val textPart = TextPart(text)
        val imagePart = (image as? AndroidNanoMealImage)?.let { androidImage ->
            require(!androidImage.bitmap.isRecycled) { "Meal bitmap is already recycled." }
            ImagePart(androidImage.bitmap)
        }
        if (image != null && imagePart == null) {
            throw IllegalArgumentException("Unsupported NanoMealImage implementation.")
        }

        return when {
            systemInstruction != null && imagePart != null ->
                generateContentRequest(systemInstruction, imagePart, textPart) {
                    temperature = TEMPERATURE
                    maxOutputTokens = MAX_OUTPUT_TOKENS
                }
            systemInstruction != null ->
                generateContentRequest(systemInstruction, textPart) {
                    temperature = TEMPERATURE
                    maxOutputTokens = MAX_OUTPUT_TOKENS
                }
            imagePart != null ->
                generateContentRequest(imagePart, textPart) {
                    temperature = TEMPERATURE
                    maxOutputTokens = MAX_OUTPUT_TOKENS
                }
            else ->
                generateContentRequest(textPart) {
                    temperature = TEMPERATURE
                    maxOutputTokens = MAX_OUTPUT_TOKENS
                }
        }
    }

    private fun buildStructuredPrompt(rawPrompt: String): String {
        val trimmed = rawPrompt.trim()
        val mealInput = if (trimmed.isNotEmpty()) {
            trimmed
        } else {
            "Identify all foods in this meal photo and estimate portion grams, calories, and macros."
        }
        return "## Task\nExtract each distinct food item and its portion nutrition.\n\n<meal>\n$mealInput\n</meal>"
    }

    private fun buildTextJsonPrompt(rawPrompt: String): String {
        val trimmed = rawPrompt.trim()
        val mealInput = if (trimmed.isNotEmpty()) {
            trimmed
        } else {
            "Identify all foods in this meal photo and estimate portion grams, calories, and macros."
        }
        return "## Task\nEstimate portion grams, calories, proteinG, carbsG, and fatG for each food item " +
            "(plus optional servingQuantity and singular servingUnit when natural).\n" +
            "Return ONLY a valid JSON object matching:\n" +
            "{\"items\":[{\"name\":\"...\",\"estimatedGrams\":100.0,\"kcal\":200.0,\"proteinG\":10.0,\"carbsG\":20.0,\"fatG\":8.0,\"servingQuantity\":1.0,\"servingUnit\":\"piece\",\"assumptions\":\"...\",\"confidence\":\"MEDIUM\"}]}\n\n" +
            "<meal>\n$mealInput\n</meal>"
    }

    override fun close() {
        val toClose = synchronized(modelLock) {
            val current = model
            model = null
            current
        }
        try {
            toClose?.close()
        } catch (_: Exception) {
            // Best-effort cleanup.
        }
    }

    companion object {
        private const val TEMPERATURE = 0.2f
        private const val MAX_OUTPUT_TOKENS = 1024

        private const val STRUCTURED_SYSTEM_PROMPT =
            "You are a nutrition estimation assistant. Identify each distinct food item, " +
                "estimate portion grams (> 0), calories (kcal), proteinG, carbsG, fatG, optional " +
                "servingQuantity (> 0) and singular servingUnit (e.g., \"piece\", \"slice\", \"cup\", " +
                "\"bowl\", \"tbsp\", \"stick\") when natural, concise assumptions, " +
                "and confidence (HIGH, MEDIUM, or LOW)."

        private const val TEXT_JSON_SYSTEM_PROMPT =
            "You are a nutrition estimation assistant. Output ONLY valid JSON with an 'items' array. " +
                "Each item requires name, estimatedGrams (> 0), kcal, proteinG, carbsG, fatG, assumptions, " +
                "and confidence (HIGH, MEDIUM, or LOW), plus optional servingQuantity (> 0) and singular " +
                "servingUnit (e.g., \"piece\", \"slice\", \"cup\", \"bowl\", \"tbsp\", \"stick\") when natural. " +
                "No markdown or extra prose."

        internal fun mapGenAiReason(
            errorCode: Int,
            isStructuredOutputCall: Boolean,
        ): NanoGatewayErrorReason {
            if (isStructuredOutputCall && isStructuredOutputFallbackCode(errorCode)) {
                return NanoGatewayErrorReason.STRUCTURED_OUTPUT_FALLBACK
            }
            return when (errorCode) {
                GenAiException.ErrorCode.NOT_AVAILABLE,
                GenAiException.ErrorCode.NOT_SUPPORTED,
                GenAiException.ErrorCode.FEATURE_NOT_FOUND,
                GenAiException.ErrorCode.AICORE_INCOMPATIBLE,
                GenAiException.ErrorCode.NEEDS_SYSTEM_UPDATE ->
                    NanoGatewayErrorReason.UNAVAILABLE
                GenAiException.ErrorCode.BACKGROUND_USE_BLOCKED ->
                    NanoGatewayErrorReason.BACKGROUND_USE_BLOCKED
                GenAiException.ErrorCode.PER_APP_BATTERY_USE_QUOTA_EXCEEDED ->
                    NanoGatewayErrorReason.BATTERY_QUOTA_EXCEEDED
                GenAiException.ErrorCode.BUSY ->
                    NanoGatewayErrorReason.BUSY
                GenAiException.ErrorCode.REQUEST_TOO_LARGE ->
                    NanoGatewayErrorReason.REQUEST_TOO_LARGE
                GenAiException.ErrorCode.INVALID_INPUT_IMAGE ->
                    NanoGatewayErrorReason.INVALID_INPUT_IMAGE
                GenAiException.ErrorCode.STRUCTURED_OUTPUT_REQUEST_ERROR,
                GenAiException.ErrorCode.STRUCTURED_OUTPUT_RESPONSE_ERROR,
                GenAiException.ErrorCode.STRUCTURED_OUTPUT_MAX_TOKENS_ERROR ->
                    NanoGatewayErrorReason.STRUCTURED_OUTPUT_FALLBACK
                else -> NanoGatewayErrorReason.OTHER
            }
        }

        private fun isStructuredOutputFallbackCode(errorCode: Int): Boolean =
            errorCode == GenAiException.ErrorCode.STRUCTURED_OUTPUT_REQUEST_ERROR ||
                errorCode == GenAiException.ErrorCode.STRUCTURED_OUTPUT_RESPONSE_ERROR ||
                errorCode == GenAiException.ErrorCode.STRUCTURED_OUTPUT_MAX_TOKENS_ERROR ||
                errorCode == GenAiException.ErrorCode.FEATURE_NOT_FOUND ||
                errorCode == GenAiException.ErrorCode.NOT_SUPPORTED
    }
}

private fun GenAiException.toNanoGatewayException(
    isStructuredOutputCall: Boolean,
): NanoGatewayException =
    NanoGatewayException(
        reason = MlKitNanoPromptGateway.mapGenAiReason(
            errorCode = errorCode,
            isStructuredOutputCall = isStructuredOutputCall,
        ),
        message = message,
        cause = this,
    )

fun createDefaultNanoPromptGateway(): NanoPromptGateway = MlKitNanoPromptGateway()
