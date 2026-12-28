package com.kcalio.app.domain.usecase

import com.kcalio.app.data.ai.AiRoutingEngine
import com.kcalio.app.domain.model.AiEstimateOutcome

class EstimateMealWithRoutingUseCase(
    private val aiRoutingEngine: AiRoutingEngine,
) {
    suspend operator fun invoke(
        prompt: String,
        imageUri: String? = null,
    ): AiEstimateOutcome = aiRoutingEngine.estimateMeal(
        prompt = prompt,
        imageUri = imageUri,
    )

    suspend fun useExplicitNanoFallback(
        prompt: String,
        imageUri: String? = null,
    ): AiEstimateOutcome = aiRoutingEngine.estimateWithExplicitNanoFallback(
        prompt = prompt,
        imageUri = imageUri,
    )
}
