package com.kcalio.app.domain.usecase

import com.kcalio.app.data.ai.GeminiClientError
import com.kcalio.app.data.ai.GeminiCloudClient
import com.kcalio.app.data.ai.GeminiEstimateResult
import com.kcalio.app.data.ai.ImagePreprocessor
import com.kcalio.app.data.local.preferences.UserPreferencesStore
import com.kcalio.app.data.local.security.ApiKeyStore
import com.kcalio.app.data.repository.AiUsageRepository
import com.kcalio.app.domain.model.AiSource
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
            val error: GeminiClientError,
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
    private val geminiCloudClient: GeminiCloudClient,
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

        val apiKey = apiKeyStore.getApiKey()?.trim()?.takeIf { it.isNotEmpty() }
            ?: return EstimateMealByokOutcome.Failure.MissingApiKey(
                "Configure your Gemini API key in Settings before using Cloud BYOK."
            )

        val aiPreferences = userPreferencesStore.getAiPreferences()
        val activeModelId = aiPreferences.activeModelId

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

        val clientResult = try {
            geminiCloudClient.estimateMeal(
                modelId = activeModelId,
                apiKey = apiKey,
                prompt = trimmedPrompt,
                image = encodedImage,
                enableGoogleSearchGrounding = aiPreferences.googleSearchGroundingEnabled,
            )
        } catch (e: CancellationException) {
            throw e
        }

        aiUsageRepository.recordUsage(
            engine = AiSource.CLOUD_BYOK,
            success = clientResult is GeminiEstimateResult.Success,
        )

        return when (clientResult) {
            is GeminiEstimateResult.Success -> EstimateMealByokOutcome.Success(
                result = clientResult.result,
                modelId = activeModelId,
                groundingUsed = aiPreferences.googleSearchGroundingEnabled,
            )
            is GeminiEstimateResult.Failure -> EstimateMealByokOutcome.Failure.ClientFailure(
                error = clientResult.error,
                modelId = activeModelId,
            )
        }
    }
}
