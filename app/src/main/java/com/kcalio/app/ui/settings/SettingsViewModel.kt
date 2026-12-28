package com.kcalio.app.ui.settings

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import com.kcalio.app.data.ai.GeminiCloudClient
import com.kcalio.app.data.ai.GeminiTestConnectionResult
import com.kcalio.app.data.local.preferences.UserPreferencesStore
import com.kcalio.app.data.local.security.ApiKeyStatus
import com.kcalio.app.data.local.security.ApiKeyStore
import com.kcalio.app.data.repository.AiUsageRepository
import com.kcalio.app.domain.model.AiModelValidation
import com.kcalio.app.domain.model.AiPreferences
import com.kcalio.app.domain.model.AiSource
import com.kcalio.app.domain.model.AiUsageSummary
import com.kcalio.app.domain.model.GeminiModelPreset
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong

sealed interface TestConnectionUiState {
    data object Idle : TestConnectionUiState
    data object Testing : TestConnectionUiState
    data class Success(val modelId: String) : TestConnectionUiState
    data class Error(val message: String) : TestConnectionUiState
}

data class SettingsUiState(
    val apiKeyStatus: ApiKeyStatus = ApiKeyStatus(),
    val aiPreferences: AiPreferences = AiPreferences(),
    val customModelDraft: String = "",
    val isCustomModelOptionSelected: Boolean = false,
    val customModelError: String? = null,
    val keyFeedbackMessage: String? = null,
    val keyFeedbackIsError: Boolean = false,
    val testConnectionState: TestConnectionUiState = TestConnectionUiState.Idle,
    val cloudByokUsage: AiUsageSummary = AiUsageSummary(),
    val clearKeyInputEventId: Long? = null,
)

class SettingsViewModel(
    private val savedStateHandle: SavedStateHandle,
    private val apiKeyStore: ApiKeyStore,
    private val userPreferencesStore: UserPreferencesStore,
    private val geminiCloudClient: GeminiCloudClient,
    private val aiUsageRepository: AiUsageRepository,
) : ViewModel() {

    private val customModelDraftFlow: StateFlow<String> = savedStateHandle.getStateFlow(
        key = KEY_CUSTOM_MODEL_DRAFT,
        initialValue = "",
    )
    private val isCustomSelectedDraftFlow: StateFlow<Boolean> = savedStateHandle.getStateFlow(
        key = KEY_IS_CUSTOM_SELECTED_DRAFT,
        initialValue = false,
    )

    private val customModelErrorFlow = MutableStateFlow<String?>(null)
    private val keyFeedbackFlow = MutableStateFlow<Pair<String, Boolean>?>(null)
    private val testConnectionStateFlow = MutableStateFlow<TestConnectionUiState>(TestConnectionUiState.Idle)
    private val clearKeyInputEventIdFlow = MutableStateFlow<Long?>(null)
    private val eventIdGenerator = AtomicLong(0L)
    private val testConnectionToken = AtomicLong(0L)
    private var testConnectionJob: Job? = null

    init {
        viewModelScope.launch {
            val prefs = userPreferencesStore.aiPreferences.first()
            if (!savedStateHandle.contains(KEY_CUSTOM_MODEL_DRAFT)) {
                savedStateHandle[KEY_CUSTOM_MODEL_DRAFT] = prefs.customModelId
            }
            if (!savedStateHandle.contains(KEY_IS_CUSTOM_SELECTED_DRAFT)) {
                savedStateHandle[KEY_IS_CUSTOM_SELECTED_DRAFT] = prefs.useCustomModel
            }
        }
    }

    private data class DraftState(
        val customModelDraft: String,
        val isCustomSelected: Boolean,
        val customModelError: String?,
        val keyFeedback: Pair<String, Boolean>?,
        val testConnectionState: TestConnectionUiState,
        val clearKeyInputEventId: Long?,
    )

    private val transientDraftFlow = combine(
        customModelDraftFlow,
        isCustomSelectedDraftFlow,
        customModelErrorFlow,
        keyFeedbackFlow,
        testConnectionStateFlow,
        clearKeyInputEventIdFlow,
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        DraftState(
            customModelDraft = values[0] as String,
            isCustomSelected = values[1] as Boolean,
            customModelError = values[2] as String?,
            keyFeedback = values[3] as Pair<String, Boolean>?,
            testConnectionState = values[4] as TestConnectionUiState,
            clearKeyInputEventId = values[5] as Long?,
        )
    }

    val uiState: StateFlow<SettingsUiState> = combine(
        apiKeyStore.status,
        userPreferencesStore.aiPreferences,
        aiUsageRepository.observeUsage(AiSource.CLOUD_BYOK),
        transientDraftFlow,
    ) { keyStatus, aiPrefs, usage, draft ->
        SettingsUiState(
            apiKeyStatus = keyStatus,
            aiPreferences = aiPrefs,
            customModelDraft = draft.customModelDraft,
            isCustomModelOptionSelected = draft.isCustomSelected,
            customModelError = draft.customModelError,
            keyFeedbackMessage = draft.keyFeedback?.first,
            keyFeedbackIsError = draft.keyFeedback?.second ?: false,
            testConnectionState = draft.testConnectionState,
            cloudByokUsage = usage,
            clearKeyInputEventId = draft.clearKeyInputEventId,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = SettingsUiState(
            customModelDraft = customModelDraftFlow.value,
            isCustomModelOptionSelected = isCustomSelectedDraftFlow.value,
        ),
    )

    fun saveApiKey(rawKey: String) {
        val trimmed = rawKey.trim()
        if (trimmed.isEmpty()) {
            keyFeedbackFlow.value = "Enter a Gemini API key before saving." to true
            return
        }
        cancelInFlightTestConnection()
        viewModelScope.launch {
            try {
                apiKeyStore.saveApiKey(trimmed)
                keyFeedbackFlow.value = "Gemini API key saved securely." to false
                cancelInFlightTestConnection()
                clearKeyInputEventIdFlow.value = eventIdGenerator.incrementAndGet()
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                val safeMessage = redactSecret(e.message, trimmed)
                    ?.takeIf { it.isNotBlank() }
                    ?: "Could not save API key."
                keyFeedbackFlow.value = safeMessage to true
            }
        }
    }

    fun clearApiKey() {
        cancelInFlightTestConnection()
        viewModelScope.launch {
            try {
                apiKeyStore.clearApiKey()
                keyFeedbackFlow.value = "Gemini API key cleared." to false
                cancelInFlightTestConnection()
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                val safeMessage = e.message?.takeIf { it.isNotBlank() }
                    ?: "Could not clear API key."
                keyFeedbackFlow.value = safeMessage to true
            }
        }
    }

    fun consumeClearKeyInputEvent(eventId: Long) {
        if (clearKeyInputEventIdFlow.value == eventId) {
            clearKeyInputEventIdFlow.value = null
        }
    }

    fun testConnection(unsavedKeyInput: String = "") {
        if (testConnectionStateFlow.value is TestConnectionUiState.Testing) return
        val unsavedTrimmed = unsavedKeyInput.trim()
        val requestToken = testConnectionToken.incrementAndGet()
        testConnectionStateFlow.value = TestConnectionUiState.Testing

        testConnectionJob = viewModelScope.launch {
            var resolvedKey: String? = unsavedTrimmed.ifEmpty { null }
            try {
                val keyToTest = if (unsavedTrimmed.isNotEmpty()) {
                    unsavedTrimmed
                } else {
                    apiKeyStore.getApiKey()?.trim().orEmpty().also { stored ->
                        if (stored.isNotEmpty()) {
                            resolvedKey = stored
                        }
                    }
                }
                if (keyToTest.isEmpty()) {
                    if (testConnectionToken.get() == requestToken) {
                        testConnectionStateFlow.value = TestConnectionUiState.Error(
                            "Enter or save a Gemini API key before testing connection.",
                        )
                    }
                    return@launch
                }

                val modelId = userPreferencesStore.getAiPreferences().activeModelId
                val result = geminiCloudClient.testConnection(modelId = modelId, apiKey = keyToTest)
                if (testConnectionToken.get() != requestToken) {
                    return@launch
                }
                when (result) {
                    is GeminiTestConnectionResult.Success -> {
                        testConnectionStateFlow.value = TestConnectionUiState.Success(modelId)
                    }

                    is GeminiTestConnectionResult.Failure -> {
                        val safeMessage = redactSecret(
                            redactSecret(result.error.message, unsavedTrimmed),
                            resolvedKey,
                        )?.takeIf { it.isNotBlank() } ?: "Connection test failed."
                        testConnectionStateFlow.value = TestConnectionUiState.Error(safeMessage)
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                if (testConnectionToken.get() == requestToken) {
                    val safeMessage = redactSecret(
                        redactSecret(e.message, unsavedTrimmed),
                        resolvedKey,
                    )?.takeIf { it.isNotBlank() } ?: "Connection test failed."
                    testConnectionStateFlow.value = TestConnectionUiState.Error(safeMessage)
                }
            }
        }
    }

    fun selectPresetModel(preset: GeminiModelPreset) {
        savedStateHandle[KEY_IS_CUSTOM_SELECTED_DRAFT] = false
        customModelErrorFlow.value = null
        cancelInFlightTestConnection()
        viewModelScope.launch {
            try {
                userPreferencesStore.selectPresetModel(preset)
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                customModelErrorFlow.value = e.message ?: "Could not select model."
            }
        }
    }

    fun selectCustomModelOption() {
        savedStateHandle[KEY_IS_CUSTOM_SELECTED_DRAFT] = true
        customModelErrorFlow.value = null
    }

    fun updateCustomModelDraft(draft: String) {
        if (savedStateHandle.get<String>(KEY_CUSTOM_MODEL_DRAFT) != draft) {
            savedStateHandle[KEY_CUSTOM_MODEL_DRAFT] = draft
        }
        if (customModelErrorFlow.value != null) {
            customModelErrorFlow.value = null
        }
    }

    fun applyCustomModel() {
        val candidate = customModelDraftFlow.value.trim()
        if (!AiModelValidation.isValidModelId(candidate)) {
            customModelErrorFlow.value =
                "Enter a valid model ID (letters, numbers, '.', '_', '-', up to 128 chars)."
            return
        }
        customModelErrorFlow.value = null
        cancelInFlightTestConnection()
        savedStateHandle[KEY_CUSTOM_MODEL_DRAFT] = candidate
        savedStateHandle[KEY_IS_CUSTOM_SELECTED_DRAFT] = true
        viewModelScope.launch {
            try {
                userPreferencesStore.setCustomModel(candidate)
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                customModelErrorFlow.value = e.message ?: "Could not apply custom model ID."
            }
        }
    }

    private fun cancelInFlightTestConnection() {
        testConnectionToken.incrementAndGet()
        testConnectionJob?.cancel()
        testConnectionJob = null
        testConnectionStateFlow.value = TestConnectionUiState.Idle
    }

    private fun redactSecret(rawMessage: String?, secret: String?): String? {
        if (rawMessage == null) return null
        val trimmedSecret = secret?.trim().orEmpty()
        if (trimmedSecret.isEmpty()) return rawMessage
        return rawMessage.replace(trimmedSecret, "[REDACTED]")
    }

    fun setGoogleSearchGroundingEnabled(enabled: Boolean) {
        viewModelScope.launch {
            try {
                userPreferencesStore.setGoogleSearchGroundingEnabled(enabled)
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                keyFeedbackFlow.value = (e.message ?: "Could not update grounding setting.") to true
            }
        }
    }

    companion object {
        const val KEY_CUSTOM_MODEL_DRAFT = "settings_custom_model_draft"
        const val KEY_IS_CUSTOM_SELECTED_DRAFT = "settings_is_custom_selected_draft"

        fun factory(
            apiKeyStore: ApiKeyStore,
            userPreferencesStore: UserPreferencesStore,
            geminiCloudClient: GeminiCloudClient,
            aiUsageRepository: AiUsageRepository,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(
                modelClass: Class<T>,
                extras: CreationExtras,
            ): T {
                require(modelClass.isAssignableFrom(SettingsViewModel::class.java)) {
                    "Unknown ViewModel class: ${modelClass.name}"
                }
                val savedStateHandle = extras.createSavedStateHandle()
                return SettingsViewModel(
                    savedStateHandle = savedStateHandle,
                    apiKeyStore = apiKeyStore,
                    userPreferencesStore = userPreferencesStore,
                    geminiCloudClient = geminiCloudClient,
                    aiUsageRepository = aiUsageRepository,
                ) as T
            }
        }
    }
}