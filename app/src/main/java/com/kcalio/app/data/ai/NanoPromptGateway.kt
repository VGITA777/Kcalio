package com.kcalio.app.data.ai

import com.kcalio.app.domain.model.NanoFeatureStatus
import com.kcalio.app.domain.model.ParsedMealResult
import kotlinx.coroutines.flow.Flow

enum class NanoGatewayErrorReason {
    UNAVAILABLE,
    BACKGROUND_USE_BLOCKED,
    BATTERY_QUOTA_EXCEEDED,
    BUSY,
    REQUEST_TOO_LARGE,
    INVALID_INPUT_IMAGE,
    STRUCTURED_OUTPUT_FALLBACK,
    OTHER,
}

class NanoGatewayException(
    val reason: NanoGatewayErrorReason,
    message: String? = null,
    cause: Throwable? = null,
) : RuntimeException(message, cause)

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
    suspend fun generateStructuredMeal(prompt: String, image: NanoMealImage?): ParsedMealResult?
    suspend fun generateTextMeal(prompt: String, image: NanoMealImage?): String
    override fun close()
}
