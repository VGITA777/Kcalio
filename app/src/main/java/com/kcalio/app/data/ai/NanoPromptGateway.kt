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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

sealed interface NanoDownloadEvent {
    data class Started(val bytesToDownload: Long) : NanoDownloadEvent
    data class Progress(val totalBytesDownloaded: Long) : NanoDownloadEvent
    data object Completed : NanoDownloadEvent
    data class Failed(val message: String, val errorCode: Int? = null) : NanoDownloadEvent
}

interface NanoPromptGateway : AutoCloseable {
    suspend fun checkStatus(): NanoFeatureStatus
    fun download(): Flow<NanoDownloadEvent>
    suspend fun warmup()
    suspend fun supportsStructuredOutput(): Boolean
    suspend fun generateStructuredMeal(prompt: String, image: NanoMealImage?): NanoParsedMealResult?
    suspend fun generateTextMeal(prompt: String, image: NanoMealImage?): String
    override fun close()
}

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
            return kotlinx.coroutines.flow.flowOf(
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
        getOrCreateModel().warmup()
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
    ): NanoParsedMealResult? {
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
        return typedResponse.candidates.firstOrNull()?.response
    }

    @OptIn(ExperimentalGenAiApi::class)
    override suspend fun generateTextMeal(
        prompt: String,
        image: NanoMealImage?,
    ): String {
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
        return response.candidates.firstOrNull()?.text.orEmpty()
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
    }
}
