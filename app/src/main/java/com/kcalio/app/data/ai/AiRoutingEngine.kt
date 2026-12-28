package com.kcalio.app.data.ai

import com.kcalio.app.data.local.preferences.UserPreferencesStore
import com.kcalio.app.data.local.security.ApiKeyStore
import com.kcalio.app.data.repository.AiUsageRepository
import com.kcalio.app.domain.model.AiEstimateOutcome
import com.kcalio.app.domain.model.AiFallbackReason
import com.kcalio.app.domain.model.AiPreferences
import com.kcalio.app.domain.model.AiRoutingMode
import com.kcalio.app.domain.model.AiSource
import com.kcalio.app.domain.model.NanoFeatureStatus
import kotlinx.coroutines.CancellationException

class AiRoutingEngine(
    private val networkMonitor: NetworkMonitor,
    private val apiKeyStore: ApiKeyStore,
    private val userPreferencesStore: UserPreferencesStore,
    private val imagePreprocessor: ImagePreprocessor,
    private val nanoImagePreprocessor: NanoImagePreprocessor,
    private val geminiCloudClient: GeminiCloudClient,
    private val geminiNanoClient: GeminiNanoClient,
    private val aiUsageRepository: AiUsageRepository,
) {
    suspend fun estimateMeal(
        prompt: String,
        imageUri: String? = null,
    ): AiEstimateOutcome {
        val prefs = userPreferencesStore.getAiPreferences()
        if (prefs.routingMode == AiRoutingMode.DISABLED) {
            return AiEstimateOutcome.Disabled(
                message = "AI estimation is disabled in Settings."
            )
        }

        val trimmedPrompt = prompt.trim()
        val normalizedImageUri = imageUri?.trim()?.takeIf { it.isNotEmpty() }
        if (trimmedPrompt.isEmpty() && normalizedImageUri == null) {
            return AiEstimateOutcome.Failure(
                message = "Enter a meal description or attach a photo.",
                requiresSettingsAction = false,
                suggestManualEntry = true,
            )
        }

        return when (prefs.routingMode) {
            AiRoutingMode.DISABLED -> AiEstimateOutcome.Disabled(
                message = "AI estimation is disabled in Settings."
            )
            AiRoutingMode.NANO_ONLY -> runNanoEstimate(
                prompt = trimmedPrompt,
                imageUri = normalizedImageUri,
                fallbackReason = null,
                cloudFailurePrefix = null,
            )
            AiRoutingMode.BYOK_ONLY -> estimateByokOnly(
                prompt = trimmedPrompt,
                imageUri = normalizedImageUri,
                prefs = prefs,
            )
            AiRoutingMode.AUTO -> estimateAuto(
                prompt = trimmedPrompt,
                imageUri = normalizedImageUri,
                prefs = prefs,
            )
        }
    }

    suspend fun estimateWithExplicitNanoFallback(
        prompt: String,
        imageUri: String? = null,
    ): AiEstimateOutcome {
        val prefs = userPreferencesStore.getAiPreferences()
        if (prefs.routingMode == AiRoutingMode.DISABLED) {
            return AiEstimateOutcome.Disabled(
                message = "AI estimation is disabled in Settings."
            )
        }

        val trimmedPrompt = prompt.trim()
        val normalizedImageUri = imageUri?.trim()?.takeIf { it.isNotEmpty() }
        if (trimmedPrompt.isEmpty() && normalizedImageUri == null) {
            return AiEstimateOutcome.Failure(
                message = "Enter a meal description or attach a photo.",
                requiresSettingsAction = false,
                suggestManualEntry = true,
            )
        }

        return runNanoEstimate(
            prompt = trimmedPrompt,
            imageUri = normalizedImageUri,
            fallbackReason = AiFallbackReason.EXPLICIT_USER_AFTER_UNAUTHORIZED,
            cloudFailurePrefix = null,
        )
    }

    private suspend fun estimateByokOnly(
        prompt: String,
        imageUri: String?,
        prefs: AiPreferences,
    ): AiEstimateOutcome {
        val apiKey = apiKeyStore.getApiKey()?.trim()?.takeIf { it.isNotEmpty() }
            ?: return AiEstimateOutcome.Failure(
                message = "Configure your Gemini API key in Settings before using Cloud BYOK.",
                requiresSettingsAction = true,
                suggestManualEntry = true,
            )

        if (!networkMonitor.isOnline.value) {
            return AiEstimateOutcome.Failure(
                message = "Device is offline and AI mode is set to Cloud BYOK Only.",
                requiresSettingsAction = false,
                suggestManualEntry = true,
            )
        }

        val encodedImage = if (imageUri != null) {
            try {
                imagePreprocessor.prepareImage(imageUri)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return AiEstimateOutcome.Failure(
                    message = e.message?.takeIf { it.isNotBlank() }
                        ?: "Could not prepare the selected meal photo.",
                    requiresSettingsAction = false,
                    suggestManualEntry = true,
                )
            }
        } else {
            null
        }

        val clientResult = callByokAndRecordUsage(
            modelId = prefs.activeModelId,
            apiKey = apiKey,
            prompt = prompt,
            image = encodedImage,
            enableGrounding = prefs.googleSearchGroundingEnabled,
        )

        return when (clientResult) {
            is GeminiEstimateResult.Success -> AiEstimateOutcome.Success(
                result = clientResult.result,
                engineUsed = AiSource.CLOUD_BYOK,
                modelId = prefs.activeModelId,
                groundingUsed = prefs.googleSearchGroundingEnabled,
                fallbackReason = null,
            )
            is GeminiEstimateResult.Failure -> when (val error = clientResult.error) {
                is GeminiClientError.Unauthorized -> AiEstimateOutcome.UnauthorizedKeyError(
                    statusCode = error.statusCode,
                    message = error.message,
                    canFallbackToNano = false,
                )
                else -> AiEstimateOutcome.Failure(
                    message = error.message,
                    requiresSettingsAction = false,
                    suggestManualEntry = true,
                )
            }
        }
    }

    private suspend fun estimateAuto(
        prompt: String,
        imageUri: String?,
        prefs: AiPreferences,
    ): AiEstimateOutcome {
        if (!networkMonitor.isOnline.value) {
            return runNanoEstimate(
                prompt = prompt,
                imageUri = imageUri,
                fallbackReason = AiFallbackReason.OFFLINE,
                cloudFailurePrefix = "Device is offline",
            )
        }

        val apiKey = apiKeyStore.getApiKey()?.trim()?.takeIf { it.isNotEmpty() }
        if (apiKey == null) {
            return runNanoEstimate(
                prompt = prompt,
                imageUri = imageUri,
                fallbackReason = AiFallbackReason.MISSING_API_KEY,
                cloudFailurePrefix = "No Gemini API key configured",
            )
        }

        val encodedImage = if (imageUri != null) {
            try {
                imagePreprocessor.prepareImage(imageUri)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return AiEstimateOutcome.Failure(
                    message = e.message?.takeIf { it.isNotBlank() }
                        ?: "Could not prepare the selected meal photo.",
                    requiresSettingsAction = false,
                    suggestManualEntry = true,
                )
            }
        } else {
            null
        }

        val clientResult = callByokAndRecordUsage(
            modelId = prefs.activeModelId,
            apiKey = apiKey,
            prompt = prompt,
            image = encodedImage,
            enableGrounding = prefs.googleSearchGroundingEnabled,
        )

        return when (clientResult) {
            is GeminiEstimateResult.Success -> AiEstimateOutcome.Success(
                result = clientResult.result,
                engineUsed = AiSource.CLOUD_BYOK,
                modelId = prefs.activeModelId,
                groundingUsed = prefs.googleSearchGroundingEnabled,
                fallbackReason = null,
            )
            is GeminiEstimateResult.Failure -> when (val error = clientResult.error) {
                is GeminiClientError.Unauthorized -> {
                    val nanoAvailable = geminiNanoClient.refreshStatus() == NanoFeatureStatus.AVAILABLE
                    AiEstimateOutcome.UnauthorizedKeyError(
                        statusCode = error.statusCode,
                        message = error.message,
                        canFallbackToNano = nanoAvailable,
                    )
                }
                is GeminiClientError.RateLimited -> runNanoEstimate(
                    prompt = prompt,
                    imageUri = imageUri,
                    fallbackReason = AiFallbackReason.RATE_LIMITED_429,
                    cloudFailurePrefix = error.message,
                )
                is GeminiClientError.ServerError -> runNanoEstimate(
                    prompt = prompt,
                    imageUri = imageUri,
                    fallbackReason = AiFallbackReason.SERVER_ERROR_5XX,
                    cloudFailurePrefix = error.message,
                )
                is GeminiClientError.NetworkError -> runNanoEstimate(
                    prompt = prompt,
                    imageUri = imageUri,
                    fallbackReason = AiFallbackReason.TIMEOUT_OR_NETWORK,
                    cloudFailurePrefix = error.message,
                )
                is GeminiClientError.BadRequest,
                is GeminiClientError.MalformedResponse -> AiEstimateOutcome.Failure(
                    message = error.message,
                    requiresSettingsAction = false,
                    suggestManualEntry = true,
                )
            }
        }
    }

    private suspend fun callByokAndRecordUsage(
        modelId: String,
        apiKey: String,
        prompt: String,
        image: EncodedMealImage?,
        enableGrounding: Boolean,
    ): GeminiEstimateResult {
        val result = geminiCloudClient.estimateMeal(
            modelId = modelId,
            apiKey = apiKey,
            prompt = prompt,
            image = image,
            enableGoogleSearchGrounding = enableGrounding,
        )
        aiUsageRepository.recordUsage(
            engine = AiSource.CLOUD_BYOK,
            success = result is GeminiEstimateResult.Success,
        )
        return result
    }

    private suspend fun runNanoEstimate(
        prompt: String,
        imageUri: String?,
        fallbackReason: AiFallbackReason?,
        cloudFailurePrefix: String?,
    ): AiEstimateOutcome {
        val nanoResult = if (imageUri != null) {
            val preparedImage = try {
                nanoImagePreprocessor.prepareImageForNano(imageUri)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return AiEstimateOutcome.Failure(
                    message = e.message?.takeIf { it.isNotBlank() }
                        ?: "Could not prepare the selected meal photo for on-device Gemini Nano.",
                    requiresSettingsAction = false,
                    suggestManualEntry = true,
                    fallbackReason = fallbackReason,
                )
            }
            preparedImage.use { nanoImage ->
                geminiNanoClient.estimateMeal(prompt = prompt, image = nanoImage)
            }
        } else {
            geminiNanoClient.estimateMeal(prompt = prompt, image = null)
        }

        return when (nanoResult) {
            is NanoEstimateResult.Success -> {
                aiUsageRepository.recordUsage(
                    engine = AiSource.ON_DEVICE_NANO,
                    success = true,
                )
                AiEstimateOutcome.Success(
                    result = nanoResult.result,
                    engineUsed = AiSource.ON_DEVICE_NANO,
                    modelId = GeminiNanoClient.MODEL_ID,
                    groundingUsed = false,
                    fallbackReason = fallbackReason,
                )
            }
            is NanoEstimateResult.Unavailable -> {
                val combinedMessage = combineFailureMessage(cloudFailurePrefix, nanoResult.message)
                AiEstimateOutcome.Failure(
                    message = combinedMessage,
                    requiresSettingsAction = nanoResult.status == NanoFeatureStatus.DOWNLOADABLE ||
                        fallbackReason == AiFallbackReason.MISSING_API_KEY,
                    suggestManualEntry = true,
                    fallbackReason = fallbackReason,
                )
            }
            is NanoEstimateResult.Failure -> {
                aiUsageRepository.recordUsage(
                    engine = AiSource.ON_DEVICE_NANO,
                    success = false,
                )
                val combinedMessage = combineFailureMessage(cloudFailurePrefix, nanoResult.message)
                AiEstimateOutcome.Failure(
                    message = combinedMessage,
                    requiresSettingsAction = fallbackReason == AiFallbackReason.MISSING_API_KEY,
                    suggestManualEntry = true,
                    fallbackReason = fallbackReason,
                )
            }
        }
    }

    private fun combineFailureMessage(prefix: String?, nanoMessage: String): String {
        val cleanPrefix = prefix?.trim()?.trimEnd('.')
        return if (cleanPrefix.isNullOrEmpty()) {
            nanoMessage
        } else {
            "$cleanPrefix. $nanoMessage"
        }
    }
}
