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
import com.kcalio.app.data.ai.GeminiClientError
import com.kcalio.app.data.local.preferences.UserPreferencesStore
import com.kcalio.app.data.local.security.ApiKeyStatus
import com.kcalio.app.data.local.security.ApiKeyStore
import com.kcalio.app.domain.model.AiPreferences
import com.kcalio.app.domain.model.AiSource
import com.kcalio.app.domain.model.ConfidenceLevel
import com.kcalio.app.domain.model.MealSlot
import com.kcalio.app.domain.model.ReviewMealItem
import com.kcalio.app.domain.usecase.ConfirmAiMealLogUseCase
import com.kcalio.app.domain.usecase.EstimateMealByokOutcome
import com.kcalio.app.domain.usecase.EstimateMealWithByokUseCase
import com.kcalio.app.domain.usecase.ReconcileAiItemsWithCatalogUseCase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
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

    data class MissingApiKey(
        override val message: String,
    ) : AiEstimatorError {
        override val requiresSettingsAction: Boolean = true
    }

    data class Unauthorized(
        override val message: String,
    ) : AiEstimatorError {
        override val requiresSettingsAction: Boolean = true
    }

    data class General(
        override val message: String,
    ) : AiEstimatorError {
        override val requiresSettingsAction: Boolean = false
    }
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
) {
    val activeModelId: String
        get() = aiPreferences.activeModelId

    val canEstimate: Boolean
        get() = !isEstimating && (promptText.isNotBlank() || !attachedImageUri.isNullOrBlank())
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

    private val reviewItemsFlow = reviewItemsJsonFlow.map { rawJson ->
        decodeReviewItems(rawJson)
    }

    private val isEstimatingFlow = MutableStateFlow(false)
    private val estimationErrorFlow = MutableStateFlow<AiEstimatorError?>(null)
    private val isConfirmingFlow = MutableStateFlow(false)
    private val confirmErrorFlow = MutableStateFlow<String?>(null)
    private val confirmedNavigationEventIdFlow = MutableStateFlow<Long?>(null)
    private val navigationEventGenerator = AtomicLong(0L)

    private data class DraftSnapshot(
        val promptText: String,
        val mealSlot: MealSlot,
        val attachedImageUri: String?,
        val pendingCaptureUri: String?,
        val reviewItems: List<ReviewMealItem>,
        val isReviewSheetOpen: Boolean,
    )

    private val draftFlow = combine(
        promptTextFlow,
        mealSlotNameFlow,
        attachedImageUriFlow,
        pendingCaptureUriFlow,
        reviewItemsFlow,
        isReviewSheetOpenFlow,
    ) { values ->
        val prompt = values[0] as String
        val slotName = values[1] as String
        val attachedUri = values[2] as String?
        val pendingUri = values[3] as String?
        @Suppress("UNCHECKED_CAST")
        val items = values[4] as List<ReviewMealItem>
        val sheetOpen = values[5] as Boolean
        DraftSnapshot(
            promptText = prompt,
            mealSlot = runCatching { MealSlot.valueOf(slotName) }.getOrDefault(initialMealSlot),
            attachedImageUri = attachedUri,
            pendingCaptureUri = pendingUri,
            reviewItems = items,
            isReviewSheetOpen = sheetOpen,
        )
    }

    private data class StatusSnapshot(
        val isEstimating: Boolean,
        val estimationError: AiEstimatorError?,
        val isConfirming: Boolean,
        val confirmError: String?,
        val confirmedNavigationEventId: Long?,
    )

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
    }

    val uiState: StateFlow<AiEstimatorUiState> = combine(
        draftFlow,
        apiKeyStore.status,
        userPreferencesStore.aiPreferences,
        statusFlow,
    ) { draft, keyStatus, aiPrefs, status ->
        AiEstimatorUiState(
            targetDate = targetDate,
            targetDateIso = targetDate.toString(),
            mealSlot = draft.mealSlot,
            promptText = draft.promptText,
            attachedImageUri = draft.attachedImageUri,
            pendingCaptureUri = draft.pendingCaptureUri,
            apiKeyStatus = keyStatus,
            aiPreferences = aiPrefs,
            isEstimating = status.isEstimating,
            estimationError = status.estimationError,
            reviewItems = draft.reviewItems,
            isReviewSheetOpen = draft.isReviewSheetOpen,
            isConfirming = status.isConfirming,
            confirmError = status.confirmError,
            confirmedNavigationEventId = status.confirmedNavigationEventId,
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
        ),
    )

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

        viewModelScope.launch {
            try {
                when (val outcome = estimateMealWithByokUseCase(
                    prompt = currentPrompt,
                    imageUri = currentImageUri,
                )) {
                    is EstimateMealByokOutcome.Success -> {
                        val reconciled = reconcileAiItemsWithCatalogUseCase(
                            result = outcome.result,
                            originEngine = AiSource.CLOUD_BYOK,
                        )
                        saveReviewItems(reconciled)
                        confirmErrorFlow.value = null
                        savedStateHandle[KEY_REVIEW_SHEET_OPEN] = true
                    }

                    is EstimateMealByokOutcome.Failure.MissingApiKey -> {
                        estimationErrorFlow.value = AiEstimatorError.MissingApiKey(outcome.message)
                    }

                    is EstimateMealByokOutcome.Failure.ClientFailure -> {
                        estimationErrorFlow.value = when (outcome.error) {
                            is GeminiClientError.Unauthorized ->
                                AiEstimatorError.Unauthorized(outcome.error.message)

                            else -> AiEstimatorError.General(outcome.error.message)
                        }
                    }

                    is EstimateMealByokOutcome.Failure.ValidationError,
                    is EstimateMealByokOutcome.Failure.ImagePreparationFailed -> {
                        estimationErrorFlow.value = AiEstimatorError.General(outcome.message)
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                estimationErrorFlow.value = AiEstimatorError.General(
                    e.message?.takeIf { it.isNotBlank() } ?: "Could not estimate meal.",
                )
            } finally {
                isEstimatingFlow.value = false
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
                if (!attached.isNullOrBlank()) {
                    tempImageCleaner(attached)
                }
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
        savedStateHandle[KEY_REVIEW_ITEMS_JSON] = if (items.isEmpty()) {
            null
        } else {
            reviewJson.encodeToString(ListSerializer(ReviewMealItem.serializer()), items)
        }
    }

    private fun decodeReviewItems(rawJson: String?): List<ReviewMealItem> {
        if (rawJson.isNullOrBlank()) return emptyList()
        return try {
            reviewJson.decodeFromString(ListSerializer(ReviewMealItem.serializer()), rawJson)
        } catch (_: SerializationException) {
            emptyList()
        } catch (_: IllegalArgumentException) {
            emptyList()
        }
    }

    companion object {
        const val KEY_PROMPT_TEXT = "ai_prompt_text"
        const val KEY_MEAL_SLOT = "ai_meal_slot"
        const val KEY_ATTACHED_IMAGE_URI = "ai_attached_image_uri"
        const val KEY_PENDING_CAPTURE_URI = "ai_pending_capture_uri"
        const val KEY_REVIEW_ITEMS_JSON = "ai_review_items_json"
        const val KEY_REVIEW_SHEET_OPEN = "ai_review_sheet_open"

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
                runCatching {
                    val canonicalDir = aiImagesDir.canonicalPath
                    if (target.canonicalPath.startsWith(canonicalDir + File.separator) && target.exists()) {
                        target.delete()
                    }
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
                ) as T
            }
        }
    }
}