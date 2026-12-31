package com.kcalio.app.ui.ai

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import com.kcalio.app.data.ai.ByokClientError
import com.kcalio.app.data.ai.GeminiNanoClient
import com.kcalio.app.data.ai.NetworkMonitor
import com.kcalio.app.data.local.preferences.UserPreferencesStore
import com.kcalio.app.data.local.security.ApiKeyStatus
import com.kcalio.app.data.local.security.ApiKeyStore
import com.kcalio.app.domain.model.AiEndpointValidation
import com.kcalio.app.domain.model.AiEstimateOutcome
import com.kcalio.app.domain.model.AiFallbackReason
import com.kcalio.app.domain.model.AiPreferences
import com.kcalio.app.domain.model.AiProviderPreset
import com.kcalio.app.domain.model.AiRoutingMode
import com.kcalio.app.domain.model.AiSource
import com.kcalio.app.domain.model.ConfidenceLevel
import com.kcalio.app.domain.model.EndpointValidationResult
import com.kcalio.app.domain.model.MealSlot
import com.kcalio.app.domain.model.NanoAvailabilityState
import com.kcalio.app.domain.model.ReviewMealItem
import com.kcalio.app.domain.usecase.ConfirmAiMealLogUseCase
import com.kcalio.app.domain.usecase.EstimateMealByokOutcome
import com.kcalio.app.domain.usecase.EstimateMealWithByokUseCase
import com.kcalio.app.domain.usecase.EstimateMealWithRoutingUseCase
import com.kcalio.app.domain.usecase.ReconcileAiItemsWithCatalogUseCase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.time.LocalDate
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

sealed interface AiEstimatorError {
    val message: String
    val requiresSettingsAction: Boolean
    val suggestManualEntry: Boolean
        get() = false

    data class MissingApiKey(
        override val message: String,
    ) : AiEstimatorError {
        override val requiresSettingsAction: Boolean = true
    }

    data class Unauthorized(
        override val message: String,
        val canFallbackToNano: Boolean = false,
    ) : AiEstimatorError {
        override val requiresSettingsAction: Boolean = true
        override val suggestManualEntry: Boolean = true
    }

    data class General(
        override val message: String,
        override val requiresSettingsAction: Boolean = false,
        override val suggestManualEntry: Boolean = false,
    ) : AiEstimatorError
}

data class AiEstimatorUiState(
    val targetDate: LocalDate = LocalDate.now(),
    val targetDateIso: String = targetDate.toString(),
    val mealSlot: MealSlot = MealSlot.BREAKFAST,
    val promptText: String = "",
    val attachedImageUri: String? = null,
    val pendingCaptureUri: String? = null,
    val apiKeyStatus: ApiKeyStatus = ApiKeyStatus(),
    val aiPreferences: AiPreferences = AiPreferences(),
    val isEstimating: Boolean = false,
    val estimationError: AiEstimatorError? = null,
    val reviewItems: List<ReviewMealItem> = emptyList(),
    val isReviewSheetOpen: Boolean = false,
    val isConfirming: Boolean = false,
    val confirmError: String? = null,
    val confirmedNavigationEventId: Long? = null,
    val isOnline: Boolean = true,
    val nanoAvailability: NanoAvailabilityState = NanoAvailabilityState.Checking,
    val fallbackReason: AiFallbackReason? = null,
    val lastEngineUsed: AiSource? = null,
    val onDeviceNanoSupported: Boolean = true,
    val isEndpointLocalOrPrivate: Boolean = false,
) {
    val activeModelId: String
        get() = aiPreferences.activeModelId

    val routingMode: AiRoutingMode
        get() = aiPreferences.effectiveRoutingMode(onDeviceNanoSupported)

    val isAiDisabled: Boolean
        get() = routingMode == AiRoutingMode.DISABLED

    val canEstimate: Boolean
        get() = !isEstimating &&
            !isAiDisabled &&
            (promptText.isNotBlank() || !attachedImageUri.isNullOrBlank())
}

class AiEstimatorViewModel(
    private val savedStateHandle: SavedStateHandle,
    private val apiKeyStore: ApiKeyStore,
    private val userPreferencesStore: UserPreferencesStore,
    private val estimateMealWithByokUseCase: EstimateMealWithByokUseCase,
    private val reconcileAiItemsWithCatalogUseCase: ReconcileAiItemsWithCatalogUseCase,
    private val confirmAiMealLogUseCase: ConfirmAiMealLogUseCase,
    targetDateIso: String? = null,
    initialMealSlotName: String? = null,
    private val todayProvider: () -> LocalDate = LocalDate::now,
    private val tempImageCleaner: (String) -> Unit = {},
    private val estimateMealWithRoutingUseCase: EstimateMealWithRoutingUseCase? = null,
    private val geminiNanoClient: GeminiNanoClient? = null,
    private val networkMonitor: NetworkMonitor? = null,
    private val onDeviceNanoSupported: Boolean = true,
) : ViewModel() {

    val targetDate: LocalDate = targetDateIso?.let { raw ->
        runCatching { LocalDate.parse(raw) }.getOrNull()
    } ?: todayProvider()

    private val initialMealSlot: MealSlot = initialMealSlotName?.let { raw ->
        runCatching { MealSlot.valueOf(raw) }.getOrNull()
    } ?: MealSlot.BREAKFAST

    init {
        if (!savedStateHandle.contains(KEY_MEAL_SLOT)) {
            savedStateHandle[KEY_MEAL_SLOT] = initialMealSlot.name
        }
    }

    private val promptTextFlow: StateFlow<String> = savedStateHandle.getStateFlow(
        key = KEY_PROMPT_TEXT,
        initialValue = "",
    )
    private val mealSlotNameFlow: StateFlow<String> = savedStateHandle.getStateFlow(
        key = KEY_MEAL_SLOT,
        initialValue = initialMealSlot.name,
    )
    private val attachedImageUriFlow: StateFlow<String?> = savedStateHandle.getStateFlow(
        key = KEY_ATTACHED_IMAGE_URI,
        initialValue = null,
    )
    private val pendingCaptureUriFlow: StateFlow<String?> = savedStateHandle.getStateFlow(
        key = KEY_PENDING_CAPTURE_URI,
        initialValue = null,
    )
    private val reviewItemsJsonFlow: StateFlow<String?> = savedStateHandle.getStateFlow(
        key = KEY_REVIEW_ITEMS_JSON,
        initialValue = null,
    )
    private val isReviewSheetOpenFlow: StateFlow<Boolean> = savedStateHandle.getStateFlow(
        key = KEY_REVIEW_SHEET_OPEN,
        initialValue = false,
    )
    private val fallbackReasonNameFlow: StateFlow<String?> = savedStateHandle.getStateFlow(
        key = KEY_FALLBACK_REASON,
        initialValue = null,
    )
    private val lastEngineUsedNameFlow: StateFlow<String?> = savedStateHandle.getStateFlow(
        key = KEY_LAST_ENGINE_USED,
        initialValue = null,
    )

    private data class ReviewItemsCacheEntry(
        val rawJson: String,
        val items: List<ReviewMealItem>,
    )

    @Volatile
    private var reviewItemsCache: ReviewItemsCacheEntry? = null

    private data class InputDraftSnapshot(
        val promptText: String,
        val mealSlot: MealSlot,
        val attachedImageUri: String?,
        val pendingCaptureUri: String?,
    )

    private data class ReviewDraftSnapshot(
        val reviewItems: List<ReviewMealItem>,
        val isReviewSheetOpen: Boolean,
        val fallbackReason: AiFallbackReason?,
        val lastEngineUsed: AiSource?,
    )

    private val inputDraftFlow: Flow<InputDraftSnapshot> = combine(
        promptTextFlow,
        mealSlotNameFlow,
        attachedImageUriFlow,
        pendingCaptureUriFlow,
    ) { prompt, slotName, attachedUri, pendingUri ->
        InputDraftSnapshot(
            promptText = prompt,
            mealSlot = runCatching { MealSlot.valueOf(slotName) }.getOrDefault(initialMealSlot),
            attachedImageUri = attachedUri,
            pendingCaptureUri = pendingUri,
        )
    }.distinctUntilChanged()

    private val reviewDraftFlow: Flow<ReviewDraftSnapshot> = combine(
        reviewItemsJsonFlow,
        isReviewSheetOpenFlow,
        fallbackReasonNameFlow,
        lastEngineUsedNameFlow,
    ) { rawReviewJson, sheetOpen, rawFallbackReason, rawLastEngine ->
        ReviewDraftSnapshot(
            reviewItems = decodeReviewItems(rawReviewJson),
            isReviewSheetOpen = sheetOpen,
            fallbackReason = decodeFallbackReason(rawFallbackReason),
            lastEngineUsed = decodeAiSource(rawLastEngine),
        )
    }.distinctUntilChanged()

    private data class StatusSnapshot(
        val isEstimating: Boolean,
        val estimationError: AiEstimatorError?,
        val isConfirming: Boolean,
        val confirmError: String?,
        val confirmedNavigationEventId: Long?,
    )

    private val isEstimatingFlow = MutableStateFlow(false)
    private val estimationErrorFlow = MutableStateFlow<AiEstimatorError?>(null)
    private val isConfirmingFlow = MutableStateFlow(false)
    private val confirmErrorFlow = MutableStateFlow<String?>(null)
    private val confirmedNavigationEventIdFlow = MutableStateFlow<Long?>(null)
    private val navigationEventGenerator = AtomicLong(0L)

    private val statusFlow = combine(
        isEstimatingFlow,
        estimationErrorFlow,
        isConfirmingFlow,
        confirmErrorFlow,
        confirmedNavigationEventIdFlow,
    ) { estimating, estError, confirming, confError, navEventId ->
        StatusSnapshot(
            isEstimating = estimating,
            estimationError = estError,
            isConfirming = confirming,
            confirmError = confError,
            confirmedNavigationEventId = navEventId,
        )
    }.distinctUntilChanged()

    private data class AiConfigSnapshot(
        val aiPreferences: AiPreferences,
        val apiKeyStatus: ApiKeyStatus,
        val isEndpointLocalOrPrivate: Boolean,
    )

    private data class EnvironmentSnapshot(
        val isOnline: Boolean,
        val nanoAvailability: NanoAvailabilityState,
    )

    private val sharedAiPreferencesFlow: Flow<AiPreferences> =
        userPreferencesStore.aiPreferences
            .distinctUntilChanged()
            .shareIn(
                scope = viewModelScope,
                started = SharingStarted.Eagerly,
                replay = 1,
            )

    private val providerPresetFlow: Flow<AiProviderPreset> =
        sharedAiPreferencesFlow
            .map { it.providerPreset }
            .distinctUntilChanged()

    @OptIn(ExperimentalCoroutinesApi::class)
    private val apiKeyStatusFlow: Flow<ApiKeyStatus> =
        providerPresetFlow
            .flatMapLatest { preset -> apiKeyStore.statusFor(preset) }
            .distinctUntilChanged()

    private val aiConfigFlow: Flow<AiConfigSnapshot> = combine(
        sharedAiPreferencesFlow,
        apiKeyStatusFlow,
    ) { prefs, keyStatus ->
        val endpointValidation = AiEndpointValidation.validate(
            rawUrl = prefs.effectiveBaseUrl,
            allowLocalHttp = prefs.effectiveAllowLocalHttp,
        )
        val isLocalEndpoint = endpointValidation is EndpointValidationResult.Valid &&
            endpointValidation.isPrivateOrLocalHost
        AiConfigSnapshot(
            aiPreferences = prefs,
            apiKeyStatus = keyStatus,
            isEndpointLocalOrPrivate = isLocalEndpoint,
        )
    }.distinctUntilChanged()

    private val environmentFlow: Flow<EnvironmentSnapshot> = combine(
        networkMonitor?.isOnline ?: flowOf(true),
        if (onDeviceNanoSupported) {
            geminiNanoClient?.availabilityState ?: flowOf(NanoAvailabilityState.Unavailable())
        } else {
            flowOf(NanoAvailabilityState.Unavailable())
        },
    ) { online, nanoAvailability ->
        EnvironmentSnapshot(
            isOnline = online,
            nanoAvailability = nanoAvailability,
        )
    }.distinctUntilChanged()

    val uiState: StateFlow<AiEstimatorUiState> = combine(
        inputDraftFlow,
        reviewDraftFlow,
        aiConfigFlow,
        statusFlow,
        environmentFlow,
    ) { input, review, aiConfig, status, environment ->
        AiEstimatorUiState(
            targetDate = targetDate,
            targetDateIso = targetDate.toString(),
            mealSlot = input.mealSlot,
            promptText = input.promptText,
            attachedImageUri = input.attachedImageUri,
            pendingCaptureUri = input.pendingCaptureUri,
            apiKeyStatus = aiConfig.apiKeyStatus,
            aiPreferences = aiConfig.aiPreferences,
            isEstimating = status.isEstimating,
            estimationError = status.estimationError,
            reviewItems = review.reviewItems,
            isReviewSheetOpen = review.isReviewSheetOpen,
            isConfirming = status.isConfirming,
            confirmError = status.confirmError,
            confirmedNavigationEventId = status.confirmedNavigationEventId,
            isOnline = environment.isOnline,
            nanoAvailability = environment.nanoAvailability,
            fallbackReason = review.fallbackReason,
            lastEngineUsed = review.lastEngineUsed,
            onDeviceNanoSupported = onDeviceNanoSupported,
            isEndpointLocalOrPrivate = aiConfig.isEndpointLocalOrPrivate,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = AiEstimatorUiState(
            targetDate = targetDate,
            targetDateIso = targetDate.toString(),
            mealSlot = runCatching {
                MealSlot.valueOf(mealSlotNameFlow.value)
            }.getOrDefault(initialMealSlot),
            promptText = promptTextFlow.value,
            attachedImageUri = attachedImageUriFlow.value,
            pendingCaptureUri = pendingCaptureUriFlow.value,
            reviewItems = decodeReviewItems(reviewItemsJsonFlow.value),
            isReviewSheetOpen = isReviewSheetOpenFlow.value,
            isOnline = networkMonitor?.isOnline?.value ?: true,
            nanoAvailability = if (onDeviceNanoSupported) {
                geminiNanoClient?.availabilityState?.value ?: NanoAvailabilityState.Unavailable()
            } else {
                NanoAvailabilityState.Unavailable()
            },
            fallbackReason = decodeFallbackReason(fallbackReasonNameFlow.value),
            lastEngineUsed = decodeAiSource(lastEngineUsedNameFlow.value),
            onDeviceNanoSupported = onDeviceNanoSupported,
        ),
    )

    fun onEstimatorOpened() {
        if (!onDeviceNanoSupported) return
        val client = geminiNanoClient ?: return
        viewModelScope.launch {
            val mode = try {
                userPreferencesStore.getAiPreferences()
                    .effectiveRoutingMode(onDeviceNanoSupported = true)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                AiRoutingMode.DISABLED
            }
            if (mode == AiRoutingMode.AUTO || mode == AiRoutingMode.NANO_ONLY) {
                client.warmupIfAvailable()
            }
        }
    }

    override fun onCleared() {
        val attached = attachedImageUriFlow.value?.takeIf { it.isNotBlank() }
        val pending = pendingCaptureUriFlow.value?.takeIf { it.isNotBlank() }
        if (attached != null) {
            tempImageCleaner(attached)
        }
        if (pending != null && pending != attached) {
            tempImageCleaner(pending)
        }
        geminiNanoClient?.close()
    }

    fun updatePromptText(text: String) {
        if (savedStateHandle.get<String>(KEY_PROMPT_TEXT) != text) {
            savedStateHandle[KEY_PROMPT_TEXT] = text
        }
        if (estimationErrorFlow.value != null) {
            estimationErrorFlow.value = null
        }
    }

    fun selectMealSlot(mealSlot: MealSlot) {
        savedStateHandle[KEY_MEAL_SLOT] = mealSlot.name
        confirmErrorFlow.value = null
    }

    fun onPhotoPicked(uriString: String?) {
        val normalized = uriString?.trim()?.takeIf { it.isNotEmpty() } ?: return
        val previous = attachedImageUriFlow.value
        if (previous != null && previous != normalized) {
            tempImageCleaner(previous)
        }
        savedStateHandle[KEY_ATTACHED_IMAGE_URI] = normalized
        estimationErrorFlow.value = null
    }

    fun prepareCameraCapture(captureUriString: String) {
        val normalized = captureUriString.trim().takeIf { it.isNotEmpty() } ?: return
        val previousPending = pendingCaptureUriFlow.value
        if (previousPending != null && previousPending != normalized && previousPending != attachedImageUriFlow.value) {
            tempImageCleaner(previousPending)
        }
        savedStateHandle[KEY_PENDING_CAPTURE_URI] = normalized
    }

    fun onCameraCaptureResult(success: Boolean) {
        val pending = savedStateHandle.get<String?>(KEY_PENDING_CAPTURE_URI)
        savedStateHandle[KEY_PENDING_CAPTURE_URI] = null
        if (pending.isNullOrBlank()) return

        if (success) {
            val previousAttached = attachedImageUriFlow.value
            if (previousAttached != null && previousAttached != pending) {
                tempImageCleaner(previousAttached)
            }
            savedStateHandle[KEY_ATTACHED_IMAGE_URI] = pending
            estimationErrorFlow.value = null
        } else {
            if (pending != attachedImageUriFlow.value) {
                tempImageCleaner(pending)
            }
        }
    }

    fun removeAttachedImage() {
        val current = attachedImageUriFlow.value
        savedStateHandle[KEY_ATTACHED_IMAGE_URI] = null
        if (!current.isNullOrBlank()) {
            tempImageCleaner(current)
        }
    }

    fun dismissError() {
        estimationErrorFlow.value = null
    }

    fun estimateMeal() {
        if (isEstimatingFlow.value) return
        val currentPrompt = promptTextFlow.value
        val currentImageUri = attachedImageUriFlow.value
        isEstimatingFlow.value = true
        estimationErrorFlow.value = null
        savedStateHandle[KEY_FALLBACK_REASON] = null
        savedStateHandle[KEY_LAST_ENGINE_USED] = null

        viewModelScope.launch {
            try {
                val routingUseCase = estimateMealWithRoutingUseCase
                if (routingUseCase != null) {
                    val outcome = routingUseCase(
                        prompt = currentPrompt,
                        imageUri = currentImageUri,
                    )
                    handleRoutingOutcome(outcome)
                } else {
                    val mode = userPreferencesStore.getAiPreferences()
                        .effectiveRoutingMode(onDeviceNanoSupported)
                    if (mode == AiRoutingMode.DISABLED) {
                        estimationErrorFlow.value = AiEstimatorError.General(
                            message = "AI estimation is disabled in Settings.",
                            requiresSettingsAction = true,
                            suggestManualEntry = true,
                        )
                    } else {
                        handleLegacyByokOutcome(
                            estimateMealWithByokUseCase(
                                prompt = currentPrompt,
                                imageUri = currentImageUri,
                            ),
                        )
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                estimationErrorFlow.value = AiEstimatorError.General(
                    message = e.message?.takeIf { it.isNotBlank() } ?: "Could not estimate meal.",
                    suggestManualEntry = true,
                )
            } finally {
                isEstimatingFlow.value = false
            }
        }
    }

    fun useNanoFallbackAfterUnauthorized() {
        if (isEstimatingFlow.value) return
        val routingUseCase = estimateMealWithRoutingUseCase ?: return
        val currentPrompt = promptTextFlow.value
        val currentImageUri = attachedImageUriFlow.value
        isEstimatingFlow.value = true
        estimationErrorFlow.value = null
        savedStateHandle[KEY_FALLBACK_REASON] = null
        savedStateHandle[KEY_LAST_ENGINE_USED] = null

        viewModelScope.launch {
            try {
                val outcome = routingUseCase.useExplicitNanoFallback(
                    prompt = currentPrompt,
                    imageUri = currentImageUri,
                )
                handleRoutingOutcome(outcome)
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                estimationErrorFlow.value = AiEstimatorError.General(
                    message = e.message?.takeIf { it.isNotBlank() } ?: "Could not estimate meal.",
                    suggestManualEntry = true,
                )
            } finally {
                isEstimatingFlow.value = false
            }
        }
    }

    private suspend fun handleRoutingOutcome(outcome: AiEstimateOutcome) {
        when (outcome) {
            is AiEstimateOutcome.Success -> {
                val reconciled = reconcileAiItemsWithCatalogUseCase(
                    result = outcome.result,
                    originEngine = outcome.engineUsed,
                )
                saveReviewItems(reconciled)
                savedStateHandle[KEY_FALLBACK_REASON] = outcome.fallbackReason?.name
                savedStateHandle[KEY_LAST_ENGINE_USED] = outcome.engineUsed.name
                confirmErrorFlow.value = null
                savedStateHandle[KEY_REVIEW_SHEET_OPEN] = true
            }

            is AiEstimateOutcome.UnauthorizedKeyError -> {
                savedStateHandle[KEY_FALLBACK_REASON] = null
                savedStateHandle[KEY_LAST_ENGINE_USED] = null
                estimationErrorFlow.value = AiEstimatorError.Unauthorized(
                    message = outcome.message,
                    canFallbackToNano = outcome.canFallbackToNano,
                )
            }

            is AiEstimateOutcome.Disabled -> {
                savedStateHandle[KEY_FALLBACK_REASON] = null
                savedStateHandle[KEY_LAST_ENGINE_USED] = null
                estimationErrorFlow.value = AiEstimatorError.General(
                    message = outcome.message,
                    requiresSettingsAction = true,
                    suggestManualEntry = true,
                )
            }

            is AiEstimateOutcome.Failure -> {
                savedStateHandle[KEY_FALLBACK_REASON] = outcome.fallbackReason?.name
                savedStateHandle[KEY_LAST_ENGINE_USED] = null
                estimationErrorFlow.value = AiEstimatorError.General(
                    message = outcome.message,
                    requiresSettingsAction = outcome.requiresSettingsAction,
                    suggestManualEntry = outcome.suggestManualEntry,
                )
            }
        }
    }

    private suspend fun handleLegacyByokOutcome(outcome: EstimateMealByokOutcome) {
        when (outcome) {
            is EstimateMealByokOutcome.Success -> {
                val reconciled = reconcileAiItemsWithCatalogUseCase(
                    result = outcome.result,
                    originEngine = AiSource.CLOUD_BYOK,
                )
                saveReviewItems(reconciled)
                savedStateHandle[KEY_FALLBACK_REASON] = null
                savedStateHandle[KEY_LAST_ENGINE_USED] = AiSource.CLOUD_BYOK.name
                confirmErrorFlow.value = null
                savedStateHandle[KEY_REVIEW_SHEET_OPEN] = true
            }

            is EstimateMealByokOutcome.Failure.MissingApiKey -> {
                estimationErrorFlow.value = AiEstimatorError.MissingApiKey(outcome.message)
            }

            is EstimateMealByokOutcome.Failure.ClientFailure -> {
                estimationErrorFlow.value = when (outcome.error) {
                    is ByokClientError.Unauthorized ->
                        AiEstimatorError.Unauthorized(outcome.error.message)

                    else -> AiEstimatorError.General(
                        message = outcome.error.message,
                        suggestManualEntry = true,
                    )
                }
            }

            is EstimateMealByokOutcome.Failure.ValidationError,
            is EstimateMealByokOutcome.Failure.ImagePreparationFailed -> {
                estimationErrorFlow.value = AiEstimatorError.General(
                    message = outcome.message,
                    suggestManualEntry = true,
                )
            }
        }
    }

    fun openReviewSheet() {
        if (decodeReviewItems(reviewItemsJsonFlow.value).isNotEmpty()) {
            savedStateHandle[KEY_REVIEW_SHEET_OPEN] = true
        }
    }

    fun dismissReviewSheet() {
        savedStateHandle[KEY_REVIEW_SHEET_OPEN] = false
        confirmErrorFlow.value = null
    }

    fun toggleItemIncluded(localId: String, included: Boolean) {
        updateReviewItem(localId) { it.withIncluded(included) }
    }

    fun updateItemName(localId: String, name: String) {
        updateReviewItem(localId) { it.withEditedField(name = name) }
    }

    fun updateItemGrams(localId: String, grams: Double) {
        updateReviewItem(localId) { it.withUpdatedGrams(grams) }
    }

    fun updateItemPortion(localId: String, quantity: Double, unit: String, grams: Double) {
        updateReviewItem(localId) { it.withUpdatedPortion(quantity, unit, grams) }
    }

    fun updateItemNutrition(
        localId: String,
        kcal: Double,
        proteinG: Double,
        carbsG: Double,
        fatG: Double,
    ) {
        updateReviewItem(localId) {
            it.withEditedField(
                kcal = kcal,
                proteinG = proteinG,
                carbsG = carbsG,
                fatG = fatG,
            )
        }
    }

    fun updateItemAssumptions(localId: String, assumptions: String) {
        updateReviewItem(localId) { it.withEditedField(assumptions = assumptions) }
    }

    fun updateItemConfidence(localId: String, confidence: ConfidenceLevel) {
        updateReviewItem(localId) { it.withEditedField(confidence = confidence) }
    }

    fun toggleSaveToMyFoods(localId: String, enabled: Boolean) {
        updateReviewItem(localId) { it.withSaveToMyFoods(enabled) }
    }

    fun confirmAndLog() {
        if (isConfirmingFlow.value) return
        val currentItems = decodeReviewItems(reviewItemsJsonFlow.value)
        val slot = runCatching {
            MealSlot.valueOf(mealSlotNameFlow.value)
        }.getOrDefault(initialMealSlot)

        isConfirmingFlow.value = true
        confirmErrorFlow.value = null

        viewModelScope.launch {
            try {
                confirmAiMealLogUseCase(
                    date = targetDate,
                    mealSlot = slot,
                    items = currentItems,
                )
                val attached = attachedImageUriFlow.value
                savedStateHandle[KEY_REVIEW_SHEET_OPEN] = false
                savedStateHandle[KEY_REVIEW_ITEMS_JSON] = null
                savedStateHandle[KEY_ATTACHED_IMAGE_URI] = null
                savedStateHandle[KEY_FALLBACK_REASON] = null
                savedStateHandle[KEY_LAST_ENGINE_USED] = null
                if (!attached.isNullOrBlank()) {
                    tempImageCleaner(attached)
                }
                yield()
                confirmedNavigationEventIdFlow.value = navigationEventGenerator.incrementAndGet()
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                confirmErrorFlow.value = e.message?.takeIf { it.isNotBlank() }
                    ?: "Could not log meal items."
            } finally {
                isConfirmingFlow.value = false
            }
        }
    }

    fun consumeConfirmedNavigationEvent(eventId: Long) {
        if (confirmedNavigationEventIdFlow.value == eventId) {
            confirmedNavigationEventIdFlow.value = null
        }
    }

    private fun updateReviewItem(
        localId: String,
        transform: (ReviewMealItem) -> ReviewMealItem,
    ) {
        val current = decodeReviewItems(reviewItemsJsonFlow.value)
        var changed = false
        val updated = current.map { item ->
            if (item.localId == localId) {
                val next = transform(item)
                if (next != item) changed = true
                next
            } else {
                item
            }
        }
        if (changed) {
            saveReviewItems(updated)
        }
        if (confirmErrorFlow.value != null) {
            confirmErrorFlow.value = null
        }
    }

    private fun saveReviewItems(items: List<ReviewMealItem>) {
        if (items.isEmpty()) {
            savedStateHandle[KEY_REVIEW_ITEMS_JSON] = null
            return
        }
        var bounded = if (items.size > MAX_REVIEW_ITEMS) items.take(MAX_REVIEW_ITEMS) else items
        var encoded = reviewJson.encodeToString(ListSerializer(ReviewMealItem.serializer()), bounded)
        while (encoded.length > MAX_REVIEW_ITEMS_JSON_CHARS && bounded.isNotEmpty()) {
            bounded = bounded.dropLast(1)
            encoded = if (bounded.isEmpty()) {
                ""
            } else {
                reviewJson.encodeToString(ListSerializer(ReviewMealItem.serializer()), bounded)
            }
        }
        savedStateHandle[KEY_REVIEW_ITEMS_JSON] = encoded.takeIf { it.isNotEmpty() }
    }

    private fun decodeReviewItems(rawJson: String?): List<ReviewMealItem> {
        if (rawJson.isNullOrBlank() || rawJson.length > MAX_REVIEW_ITEMS_JSON_CHARS) return emptyList()
        val cached = reviewItemsCache
        if (cached != null && cached.rawJson == rawJson) {
            return cached.items
        }
        val decoded = try {
            reviewJson
                .decodeFromString(ListSerializer(ReviewMealItem.serializer()), rawJson)
                .take(MAX_REVIEW_ITEMS)
        } catch (_: SerializationException) {
            emptyList()
        } catch (_: IllegalArgumentException) {
            emptyList()
        }
        reviewItemsCache = ReviewItemsCacheEntry(rawJson = rawJson, items = decoded)
        return decoded
    }

    private fun decodeFallbackReason(rawName: String?): AiFallbackReason? {
        if (rawName.isNullOrBlank()) return null
        return runCatching { AiFallbackReason.valueOf(rawName) }.getOrNull()
    }

    private fun decodeAiSource(rawName: String?): AiSource? {
        if (rawName.isNullOrBlank()) return null
        return runCatching { AiSource.valueOf(rawName) }.getOrNull()
    }

    companion object {
        const val KEY_PROMPT_TEXT = "ai_prompt_text"
        const val KEY_MEAL_SLOT = "ai_meal_slot"
        const val KEY_ATTACHED_IMAGE_URI = "ai_attached_image_uri"
        const val KEY_PENDING_CAPTURE_URI = "ai_pending_capture_uri"
        const val KEY_REVIEW_ITEMS_JSON = "ai_review_items_json"
        const val KEY_REVIEW_SHEET_OPEN = "ai_review_sheet_open"
        const val KEY_FALLBACK_REASON = "ai_fallback_reason"
        const val KEY_LAST_ENGINE_USED = "ai_last_engine_used"
        const val MAX_REVIEW_ITEMS = 25
        const val MAX_REVIEW_ITEMS_JSON_CHARS = 131_072

        private val reviewJson = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

        fun createCaptureImageUri(context: Context): Uri {
            val appContext = context.applicationContext
            val dir = File(appContext.cacheDir, "ai_images").apply { mkdirs() }
            val file = File(dir, "meal_${UUID.randomUUID()}.jpg")
            return FileProvider.getUriForFile(
                appContext,
                "${appContext.packageName}.fileprovider",
                file,
            )
        }

        fun cleanupCacheAiImageUri(context: Context, uriString: String) {
            val appContext = context.applicationContext
            val parsed = runCatching { uriString.toUri() }.getOrNull() ?: return
            val expectedAuthority = "${appContext.packageName}.fileprovider"
            val aiImagesDir = File(appContext.cacheDir, "ai_images")

            val fileName = when (parsed.scheme) {
                "content" -> {
                    if (parsed.authority != expectedAuthority) return
                    val path = parsed.path ?: return
                    if (!path.startsWith("/ai_capture_images/")) return
                    path.removePrefix("/ai_capture_images/")
                }

                "file" -> {
                    val filePath = parsed.path ?: return
                    val candidate = File(filePath)
                    val canonicalDir = runCatching { aiImagesDir.canonicalPath }.getOrNull() ?: return
                    val canonicalCandidate = runCatching { candidate.canonicalPath }.getOrNull() ?: return
                    if (!canonicalCandidate.startsWith(canonicalDir + File.separator)) return
                    candidate.name
                }

                else -> return
            }

            if (fileName.isBlank() || '/' in fileName || '\\' in fileName || ".." in fileName) {
                return
            }

            val target = File(aiImagesDir, fileName)
            Dispatchers.IO.dispatch(kotlin.coroutines.EmptyCoroutineContext) {
                try {
                    val canonicalDir = aiImagesDir.canonicalPath
                    if (target.canonicalPath.startsWith(canonicalDir + File.separator) && target.exists()) {
                        target.delete()
                    }
                } catch (_: Exception) {
                    // Best-effort cache cleanup.
                }
            }
        }

        fun factory(
            apiKeyStore: ApiKeyStore,
            userPreferencesStore: UserPreferencesStore,
            estimateMealWithByokUseCase: EstimateMealWithByokUseCase,
            reconcileAiItemsWithCatalogUseCase: ReconcileAiItemsWithCatalogUseCase,
            confirmAiMealLogUseCase: ConfirmAiMealLogUseCase,
            targetDateIso: String? = null,
            initialMealSlotName: String? = null,
            todayProvider: () -> LocalDate = LocalDate::now,
            appContext: Context? = null,
            estimateMealWithRoutingUseCase: EstimateMealWithRoutingUseCase? = null,
            geminiNanoClient: GeminiNanoClient? = null,
            networkMonitor: NetworkMonitor? = null,
            onDeviceNanoSupported: Boolean = true,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(
                modelClass: Class<T>,
                extras: CreationExtras,
            ): T {
                require(modelClass.isAssignableFrom(AiEstimatorViewModel::class.java)) {
                    "Unknown ViewModel class: ${modelClass.name}"
                }
                val savedStateHandle = extras.createSavedStateHandle()
                val cleaner: (String) -> Unit = if (appContext != null) {
                    val capturedContext = appContext.applicationContext
                    { uri -> cleanupCacheAiImageUri(capturedContext, uri) }
                } else {
                    {}
                }
                return AiEstimatorViewModel(
                    savedStateHandle = savedStateHandle,
                    apiKeyStore = apiKeyStore,
                    userPreferencesStore = userPreferencesStore,
                    estimateMealWithByokUseCase = estimateMealWithByokUseCase,
                    reconcileAiItemsWithCatalogUseCase = reconcileAiItemsWithCatalogUseCase,
                    confirmAiMealLogUseCase = confirmAiMealLogUseCase,
                    targetDateIso = targetDateIso,
                    initialMealSlotName = initialMealSlotName,
                    todayProvider = todayProvider,
                    tempImageCleaner = cleaner,
                    estimateMealWithRoutingUseCase = estimateMealWithRoutingUseCase,
                    geminiNanoClient = geminiNanoClient,
                    networkMonitor = networkMonitor,
                    onDeviceNanoSupported = onDeviceNanoSupported,
                ) as T
            }
        }
    }
}
