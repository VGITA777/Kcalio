package com.kcalio.app.data.ai

import com.kcalio.app.domain.model.NanoFeatureStatus
import com.kcalio.app.domain.model.ParsedMealResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

class NoOpNanoPromptGateway : NanoPromptGateway {
    override suspend fun checkStatus(): NanoFeatureStatus = NanoFeatureStatus.UNAVAILABLE

    override fun download(): Flow<NanoDownloadEvent> = flowOf(
        NanoDownloadEvent.Failed(
            message = "On-device Gemini Nano is unavailable in the FOSS build.",
        ),
    )

    override suspend fun warmup() = Unit

    override suspend fun supportsStructuredOutput(): Boolean = false

    override suspend fun generateStructuredMeal(
        prompt: String,
        image: NanoMealImage?,
    ): ParsedMealResult? = null

    override suspend fun generateTextMeal(
        prompt: String,
        image: NanoMealImage?,
    ): String {
        throw NanoGatewayException(
            reason = NanoGatewayErrorReason.UNAVAILABLE,
            message = "On-device Gemini Nano is unavailable in the FOSS build.",
        )
    }

    override fun close() = Unit
}

fun createDefaultNanoPromptGateway(): NanoPromptGateway = NoOpNanoPromptGateway()
