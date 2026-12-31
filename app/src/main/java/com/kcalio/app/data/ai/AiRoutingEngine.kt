package com.kcalio.app.data.ai

import com.kcalio.app.data.local.preferences.UserPreferencesStore
import com.kcalio.app.data.local.security.ApiKeyStore
import com.kcalio.app.data.repository.AiUsageRepository
import com.kcalio.app.domain.model.AiEndpointValidation
import com.kcalio.app.domain.model.AiEstimateOutcome
import com.kcalio.app.domain.model.AiFallbackReason
import com.kcalio.app.domain.model.AiPreferences
import com.kcalio.app.domain.model.AiRoutingMode
import com.kcalio.app.domain.model.AiSource
import com.kcalio.app.domain.model.EndpointValidationResult
import com.kcalio.app.domain.model.NanoFeatureStatus
import kotlinx.coroutines.CancellationException

class AiRoutingEngine(
    private val networkMonitor: NetworkMonitor,
    private val apiKeyStore: ApiKeyStore,
    private val userPreferencesStore: UserPreferencesStore,
    private val imagePreprocessor: ImagePreprocessor,
    private val nanoImagePreprocessor: NanoImagePreprocessor,
    private val byokAiClient: ByokAiClient,
    private val geminiNanoClient: GeminiNanoClient,
    private val aiUsageRepository: AiUsageRepository,
    private val onDeviceNanoSupported: Boolean = true,
) {
    suspend fun estimateMeal(
        prompt: String,
        imageUri: String? = null,
    ): AiEstimateOutcome {
        val prefs = userPreferencesStore.getAiPreferences()
        val effectiveMode = prefs.effectiveRoutingMode(onDeviceNanoSupported)
        if (effectiveMode == AiRoutingMode.DISABLED) {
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

        return when (effectiveMode) {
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
        val effectiveMode = prefs.effectiveRoutingMode(onDeviceNanoSupported)
        if (effectiveMode == AiRoutingMode.DISABLED) {
            return AiEstimateOutcome.Disabled(
                message = "AI estimation is disabled in Settings."
            )
        }
        if (!onDeviceNanoSupported) {
            return AiEstimateOutcome.Failure(
                message = "On-device Gemini Nano is not available in this build.",
                requiresSettingsAction = false,
                suggestManualEntry = true,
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
        val endpoint = when (
            val validation = AiEndpointValidation.validate(
                rawUrl = prefs.effectiveBaseUrl,
                allowLocalHttp = prefs.effectiveAllowLocalHttp,
            )
        ) {
            is EndpointValidationResult.Valid -> validation
            is EndpointValidationResult.Invalid -> {
                return AiEstimateOutcome.Failure(
                    message = validation.message,
                    requiresSettingsAction = true,
                    suggestManualEntry = true,
                )
            }
        }

        val apiKey = apiKeyStore.getApiKey(prefs.providerPreset)?.trim().orEmpty()
        if (prefs.requiresApiKey && apiKey.isEmpty()) {
            return AiEstimateOutcome.Failure(
                message = "Configure your ${prefs.providerPreset.displayName} API key in Settings before using Cloud BYOK.",
                requiresSettingsAction = true,
                suggestManualEntry = true,
            )
        }

        if (!endpoint.isPrivateOrLocalHost && !networkMonitor.isOnline.value) {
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

        val activeModelId = prefs.activeModelId
        val groundingUsed = prefs.effectiveGoogleSearchGroundingEnabled
        val config = ByokRequestConfig(
            protocol = prefs.effectiveProtocol,
            baseUrl = endpoint.normalizedUrl,
            modelId = activeModelId,
            apiKey = apiKey,
            allowLocalHttp = prefs.effectiveAllowLocalHttp,
            enableGoogleSearchGrounding = groundingUsed,
            requiresApiKey = prefs.requiresApiKey,
        )

        val clientResult = callByokAndRecordUsage(
            config = config,
            prompt = prompt,
            image = encodedImage,
        )

        return when (clientResult) {
            is ByokEstimateResult.Success -> AiEstimateOutcome.Success(
                result = clientResult.result,
                engineUsed = AiSource.CLOUD_BYOK,
                modelId = activeModelId,
                groundingUsed = groundingUsed,
                fallbackReason = null,
            )
            is ByokEstimateResult.Failure -> when (val error = clientResult.error) {
                is ByokClientError.Unauthorized -> AiEstimateOutcome.UnauthorizedKeyError(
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
        val endpoint = when (
            val validation = AiEndpointValidation.validate(
                rawUrl = prefs.effectiveBaseUrl,
                allowLocalHttp = prefs.effectiveAllowLocalHttp,
            )
        ) {
            is EndpointValidationResult.Valid -> validation
            is EndpointValidationResult.Invalid -> {
                return AiEstimateOutcome.Failure(
                    message = validation.message,
                    requiresSettingsAction = true,
                    suggestManualEntry = true,
                )
            }
        }

        if (!endpoint.isPrivateOrLocalHost && !networkMonitor.isOnline.value) {
            return runNanoEstimate(
                prompt = prompt,
                imageUri = imageUri,
                fallbackReason = AiFallbackReason.OFFLINE,
                cloudFailurePrefix = "Device is offline",
            )
        }

        val apiKey = apiKeyStore.getApiKey(prefs.providerPreset)?.trim().orEmpty()
        if (prefs.requiresApiKey && apiKey.isEmpty()) {
            return runNanoEstimate(
                prompt = prompt,
                imageUri = imageUri,
                fallbackReason = AiFallbackReason.MISSING_API_KEY,
                cloudFailurePrefix = "No ${prefs.providerPreset.displayName} API key configured",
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

        val activeModelId = prefs.activeModelId
        val groundingUsed = prefs.effectiveGoogleSearchGroundingEnabled
        val config = ByokRequestConfig(
            protocol = prefs.effectiveProtocol,
            baseUrl = endpoint.normalizedUrl,
            modelId = activeModelId,
            apiKey = apiKey,
            allowLocalHttp = prefs.effectiveAllowLocalHttp,
            enableGoogleSearchGrounding = groundingUsed,
            requiresApiKey = prefs.requiresApiKey,
        )

        val clientResult = callByokAndRecordUsage(
            config = config,
            prompt = prompt,
            image = encodedImage,
        )

        return when (clientResult) {
            is ByokEstimateResult.Success -> AiEstimateOutcome.Success(
                result = clientResult.result,
                engineUsed = AiSource.CLOUD_BYOK,
                modelId = activeModelId,
                groundingUsed = groundingUsed,
                fallbackReason = null,
            )
            is ByokEstimateResult.Failure -> when (val error = clientResult.error) {
                is ByokClientError.Unauthorized -> {
                    val nanoAvailable = onDeviceNanoSupported &&
                        geminiNanoClient.refreshStatus() == NanoFeatureStatus.AVAILABLE
                    AiEstimateOutcome.UnauthorizedKeyError(
                        statusCode = error.statusCode,
                        message = error.message,
                        canFallbackToNano = nanoAvailable,
                    )
                }
                is ByokClientError.RateLimited -> runNanoEstimate(
                    prompt = prompt,
                    imageUri = imageUri,
                    fallbackReason = AiFallbackReason.RATE_LIMITED_429,
                    cloudFailurePrefix = error.message,
                )
                is ByokClientError.ServerError -> runNanoEstimate(
                    prompt = prompt,
                    imageUri = imageUri,
                    fallbackReason = AiFallbackReason.SERVER_ERROR_5XX,
                    cloudFailurePrefix = error.message,
                )
                is ByokClientError.NetworkError -> runNanoEstimate(
                    prompt = prompt,
                    imageUri = imageUri,
                    fallbackReason = AiFallbackReason.TIMEOUT_OR_NETWORK,
                    cloudFailurePrefix = error.message,
                )
                is ByokClientError.BadRequest,
                is ByokClientError.MalformedResponse -> AiEstimateOutcome.Failure(
                    message = error.message,
                    requiresSettingsAction = false,
                    suggestManualEntry = true,
                )
            }
        }
    }

    private suspend fun callByokAndRecordUsage(
        config: ByokRequestConfig,
        prompt: String,
        image: EncodedMealImage?,
    ): ByokEstimateResult {
        val result = byokAiClient.estimateMeal(
            config = config,
            prompt = prompt,
            image = image,
        )
        aiUsageRepository.recordUsage(
            engine = AiSource.CLOUD_BYOK,
            success = result is ByokEstimateResult.Success,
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
