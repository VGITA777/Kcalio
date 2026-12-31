package com.kcalio.app.domain.usecase

import com.kcalio.app.data.ai.ByokAiClient
import com.kcalio.app.data.ai.ByokClientError
import com.kcalio.app.data.ai.ByokEstimateResult
import com.kcalio.app.data.ai.ByokRequestConfig
import com.kcalio.app.data.ai.ImagePreprocessor
import com.kcalio.app.data.local.preferences.UserPreferencesStore
import com.kcalio.app.data.local.security.ApiKeyStore
import com.kcalio.app.data.repository.AiUsageRepository
import com.kcalio.app.domain.model.AiEndpointValidation
import com.kcalio.app.domain.model.AiSource
import com.kcalio.app.domain.model.EndpointValidationResult
import com.kcalio.app.domain.model.ParsedMealResult
import kotlinx.coroutines.CancellationException

sealed interface EstimateMealByokOutcome {
    data class Success(
        val result: ParsedMealResult,
        val modelId: String,
        val groundingUsed: Boolean,
    ) : EstimateMealByokOutcome

    sealed interface Failure : EstimateMealByokOutcome {
        val message: String

        data class ValidationError(
            override val message: String,
        ) : Failure

        data class MissingApiKey(
            override val message: String,
        ) : Failure

        data class ImagePreparationFailed(
            override val message: String,
        ) : Failure

        data class ClientFailure(
            val error: ByokClientError,
            val modelId: String,
        ) : Failure {
            override val message: String
                get() = error.message
        }
    }
}

class EstimateMealWithByokUseCase(
    private val apiKeyStore: ApiKeyStore,
    private val userPreferencesStore: UserPreferencesStore,
    private val imagePreprocessor: ImagePreprocessor,
    private val byokAiClient: ByokAiClient,
    private val aiUsageRepository: AiUsageRepository,
) {
    suspend operator fun invoke(
        prompt: String,
        imageUri: String? = null,
    ): EstimateMealByokOutcome {
        val trimmedPrompt = prompt.trim()
        val normalizedImageUri = imageUri?.trim()?.takeIf { it.isNotEmpty() }
        if (trimmedPrompt.isEmpty() && normalizedImageUri == null) {
            return EstimateMealByokOutcome.Failure.ValidationError(
                "Enter a meal description or attach a photo."
            )
        }

        val aiPreferences = userPreferencesStore.getAiPreferences()
        val endpoint = when (
            val validation = AiEndpointValidation.validate(
                rawUrl = aiPreferences.effectiveBaseUrl,
                allowLocalHttp = aiPreferences.effectiveAllowLocalHttp,
            )
        ) {
            is EndpointValidationResult.Valid -> validation
            is EndpointValidationResult.Invalid -> {
                return EstimateMealByokOutcome.Failure.ValidationError(validation.message)
            }
        }

        val apiKey = apiKeyStore.getApiKey(aiPreferences.providerPreset)?.trim().orEmpty()
        if (aiPreferences.requiresApiKey && apiKey.isEmpty()) {
            return EstimateMealByokOutcome.Failure.MissingApiKey(
                "Configure your ${aiPreferences.providerPreset.displayName} API key in Settings before using Cloud BYOK."
            )
        }

        val activeModelId = aiPreferences.activeModelId
        val groundingUsed = aiPreferences.effectiveGoogleSearchGroundingEnabled

        val encodedImage = if (normalizedImageUri != null) {
            try {
                imagePreprocessor.prepareImage(normalizedImageUri)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return EstimateMealByokOutcome.Failure.ImagePreparationFailed(
                    e.message?.takeIf { it.isNotBlank() }
                        ?: "Could not prepare the selected meal photo."
                )
            }
        } else {
            null
        }

        val config = ByokRequestConfig(
            protocol = aiPreferences.effectiveProtocol,
            baseUrl = endpoint.normalizedUrl,
            modelId = activeModelId,
            apiKey = apiKey,
            allowLocalHttp = aiPreferences.effectiveAllowLocalHttp,
            enableGoogleSearchGrounding = groundingUsed,
            requiresApiKey = aiPreferences.requiresApiKey,
        )

        val clientResult = try {
            byokAiClient.estimateMeal(
                config = config,
                prompt = trimmedPrompt,
                image = encodedImage,
            )
        } catch (e: CancellationException) {
            throw e
        }

        aiUsageRepository.recordUsage(
            engine = AiSource.CLOUD_BYOK,
            success = clientResult is ByokEstimateResult.Success,
        )

        return when (clientResult) {
            is ByokEstimateResult.Success -> EstimateMealByokOutcome.Success(
                result = clientResult.result,
                modelId = activeModelId,
                groundingUsed = groundingUsed,
            )
            is ByokEstimateResult.Failure -> EstimateMealByokOutcome.Failure.ClientFailure(
                error = clientResult.error,
                modelId = activeModelId,
            )
        }
    }
}
