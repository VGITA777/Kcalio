package com.kcalio.app.ui.settings

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import com.kcalio.app.data.ai.ByokAiClient
import com.kcalio.app.data.ai.ByokRequestConfig
import com.kcalio.app.data.ai.ByokTestConnectionResult
import com.kcalio.app.data.ai.GeminiNanoClient
import com.kcalio.app.data.local.backup.BackupResult
import com.kcalio.app.data.local.backup.ExportResult
import com.kcalio.app.data.local.backup.JsonCsvExporter
import com.kcalio.app.data.local.backup.RestoreResult
import com.kcalio.app.data.local.backup.WalSafeSqliteBackupManager
import com.kcalio.app.data.local.preferences.UserPreferencesStore
import com.kcalio.app.data.local.security.ApiKeyStatus
import com.kcalio.app.data.local.security.ApiKeyStore
import com.kcalio.app.data.ocr.OcrModelManager
import com.kcalio.app.data.repository.AiUsageRepository
import com.kcalio.app.data.repository.BarcodeRepository
import com.kcalio.app.data.repository.GoalRepository
import com.kcalio.app.data.repository.WeightRepository
import com.kcalio.app.domain.model.ActiveGoal
import com.kcalio.app.domain.model.AiEndpointValidation
import com.kcalio.app.domain.model.AiModelValidation
import com.kcalio.app.domain.model.AiPreferences
import com.kcalio.app.domain.model.AiProviderPreset
import com.kcalio.app.domain.model.AiProviderProtocol
import com.kcalio.app.domain.model.AiRoutingMode
import com.kcalio.app.domain.model.AiSource
import com.kcalio.app.domain.model.AiUsageSummary
import com.kcalio.app.domain.model.AppColorPalette
import com.kcalio.app.domain.model.EndpointValidationResult
import com.kcalio.app.domain.model.GeminiModelPreset
import com.kcalio.app.domain.model.GoalCalculationInput
import com.kcalio.app.domain.model.GoalCalculationResult
import com.kcalio.app.domain.model.GoalValidationError
import com.kcalio.app.domain.model.NanoAvailabilityState
import com.kcalio.app.domain.model.OcrModelState
import com.kcalio.app.domain.model.ThemeMode
import com.kcalio.app.domain.model.ThemePreferences
import com.kcalio.app.domain.model.UserProfilePreferences
import com.kcalio.app.domain.usecase.CalculateGoalPlanUseCase
import com.kcalio.app.domain.usecase.SaveGoalPlanUseCase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.InputStream
import java.io.OutputStream
import java.io.Writer
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicLong

sealed interface TestConnectionUiState {
    data object Idle : TestConnectionUiState
    data object Testing : TestConnectionUiState
    data class Success(val modelId: String) : TestConnectionUiState
    data class Error(val message: String) : TestConnectionUiState
}

data class VaultStatusMessage(
    val message: String,
    val isError: Boolean = false,
)

data class SettingsUiState(
    val themePreferences: ThemePreferences = ThemePreferences(),
    val apiKeyStatus: ApiKeyStatus = ApiKeyStatus(),
    val aiPreferences: AiPreferences = AiPreferences(),
    val customModelDraft: String = "",
    val isCustomModelOptionSelected: Boolean = false,
    val customModelError: String? = null,
    val endpointUrlDraft: String = "",
    val endpointUrlError: String? = null,
    val allowLocalHttpDraft: Boolean = false,
    val keyFeedbackMessage: String? = null,
    val keyFeedbackIsError: Boolean = false,
    val testConnectionState: TestConnectionUiState = TestConnectionUiState.Idle,
    val cloudByokUsage: AiUsageSummary = AiUsageSummary(),
    val clearKeyInputEventId: Long? = null,
    val nanoAvailabilityState: NanoAvailabilityState = NanoAvailabilityState.Checking,
    val onDeviceNanoUsage: AiUsageSummary = AiUsageSummary(),
    val isVaultBusy: Boolean = false,
    val vaultStatusMessage: VaultStatusMessage? = null,
    val activeGoal: ActiveGoal? = null,
    val profilePreferences: UserProfilePreferences = UserProfilePreferences(),
    val latestWeightKg: Double? = null,
    val goalFeedbackMessage: String? = null,
    val goalFeedbackIsError: Boolean = false,
    val todayDate: LocalDate = LocalDate.now(),
    val onDeviceNanoSupported: Boolean = true,
    val isLoaded: Boolean = true,
    val barcodeOnlineLookupEnabled: Boolean = true,
    val ocrModelState: OcrModelState = OcrModelState.NotDownloaded,
    val cachedBarcodeCount: Int = 0,
    val barcodeCacheMessage: String? = null,
) {
    val effectiveRoutingMode: AiRoutingMode
        get() = aiPreferences.effectiveRoutingMode(onDeviceNanoSupported)
}

class SettingsViewModel(
    private val savedStateHandle: SavedStateHandle,
    private val apiKeyStore: ApiKeyStore,
    private val userPreferencesStore: UserPreferencesStore,
    private val byokAiClient: ByokAiClient,
    private val aiUsageRepository: AiUsageRepository,
    private val geminiNanoClient: GeminiNanoClient? = null,
    private val backupManager: WalSafeSqliteBackupManager? = null,
    private val jsonCsvExporter: JsonCsvExporter? = null,
    initialStatusMessage: String? = null,
    private val goalRepository: GoalRepository? = null,
    private val weightRepository: WeightRepository? = null,
    private val saveGoalPlanUseCase: SaveGoalPlanUseCase? = null,
    private val todayProvider: () -> LocalDate = LocalDate::now,
    private val onDeviceNanoSupported: Boolean = true,
    private val barcodeRepository: BarcodeRepository? = null,
    private val ocrModelManager: OcrModelManager? = null,
) : ViewModel() {

    private val customModelDraftOverrideFlow: StateFlow<String?> = savedStateHandle.getStateFlow(
        key = KEY_CUSTOM_MODEL_DRAFT,
        initialValue = null,
    )
    private val isCustomSelectedOverrideFlow: StateFlow<Boolean?> = savedStateHandle.getStateFlow(
        key = KEY_IS_CUSTOM_SELECTED_DRAFT,
        initialValue = null,
    )

    private val customModelErrorFlow = MutableStateFlow<String?>(null)
    private val endpointUrlDraftOverrideFlow = MutableStateFlow<String?>(null)
    private val endpointUrlErrorFlow = MutableStateFlow<String?>(null)
    private val allowLocalHttpDraftOverrideFlow = MutableStateFlow<Boolean?>(null)
    private val keyFeedbackFlow = MutableStateFlow<VaultStatusMessage?>(null)
    private val testConnectionStateFlow = MutableStateFlow<TestConnectionUiState>(TestConnectionUiState.Idle)
    private val clearKeyInputEventIdFlow = MutableStateFlow<Long?>(null)
    private val isVaultBusyFlow = MutableStateFlow(false)
    private val goalFeedbackFlow = MutableStateFlow<VaultStatusMessage?>(null)
    private val barcodeCacheMessageFlow = MutableStateFlow<String?>(null)
    private val todayDate: LocalDate = todayProvider()
    private val todayIso: String = todayDate.toString()
    private val vaultStatusFlow = MutableStateFlow<VaultStatusMessage?>(
        initialStatusMessage
            ?.takeIf { it.isNotBlank() && savedStateHandle.get<Boolean>(KEY_INITIAL_STATUS_DISMISSED) != true }
            ?.let { VaultStatusMessage(message = it, isError = false) },
    )
    private val fallbackNanoAvailabilityFlow: StateFlow<NanoAvailabilityState> = MutableStateFlow(
        NanoAvailabilityState.Unavailable("On-device Gemini Nano is not available on this device."),
    )
    private val nanoAvailabilityFlow: StateFlow<NanoAvailabilityState> =
        if (onDeviceNanoSupported) {
            geminiNanoClient?.availabilityState ?: fallbackNanoAvailabilityFlow
        } else {
            fallbackNanoAvailabilityFlow
        }
    private val ocrModelStateFlow: StateFlow<OcrModelState> =
        ocrModelManager?.state ?: MutableStateFlow(OcrModelState.NotDownloaded)

    private val eventIdGenerator = AtomicLong(0L)
    private val testConnectionToken = AtomicLong(0L)
    private var testConnectionJob: Job? = null
    private val endpointConfigMutex = Mutex()
    private val endpointUrlDraftToken = AtomicLong(0L)
    private val allowLocalHttpDraftToken = AtomicLong(0L)

    init {
        if (onDeviceNanoSupported && geminiNanoClient != null) {
            viewModelScope.launch {
                val routingMode = try {
                    userPreferencesStore.getAiPreferences()
                        .effectiveRoutingMode(onDeviceNanoSupported = true)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Exception) {
                    AiRoutingMode.DISABLED
                }
                if (routingMode == AiRoutingMode.AUTO || routingMode == AiRoutingMode.NANO_ONLY) {
                    geminiNanoClient.refreshStatus()
                }
            }
        }
    }

    private data class ModelDraftState(
        val customModelDraftOverride: String?,
        val isCustomSelectedOverride: Boolean?,
        val customModelError: String?,
    )

    private data class EndpointDraftState(
        val endpointUrlDraftOverride: String?,
        val endpointUrlError: String?,
        val allowLocalHttpDraftOverride: Boolean?,
    )

    private data class FeedbackDraftState(
        val keyFeedback: VaultStatusMessage?,
        val testConnectionState: TestConnectionUiState,
        val clearKeyInputEventId: Long?,
    )

    private data class AiSectionSnapshot(
        val aiPreferences: AiPreferences,
        val apiKeyStatus: ApiKeyStatus,
        val cloudByokUsage: AiUsageSummary,
        val onDeviceNanoUsage: AiUsageSummary,
    )

    private data class BarcodeAndOcrSnapshot(
        val barcodeOnlineLookupEnabled: Boolean,
        val ocrModelState: OcrModelState,
        val cachedBarcodeCount: Int,
        val barcodeCacheMessage: String?,
    )

    private data class VaultAndNanoState(
        val isVaultBusy: Boolean,
        val vaultStatusMessage: VaultStatusMessage?,
        val nanoAvailabilityState: NanoAvailabilityState,
        val activeGoal: ActiveGoal?,
        val profilePreferences: UserProfilePreferences,
        val latestWeightKg: Double?,
        val goalFeedback: VaultStatusMessage?,
        val themePreferences: ThemePreferences,
        val barcodeAndOcr: BarcodeAndOcrSnapshot,
    )

    private data class GoalSnapshot(
        val activeGoal: ActiveGoal?,
        val profilePreferences: UserProfilePreferences,
        val latestWeightKg: Double?,
        val goalFeedback: VaultStatusMessage?,
    )

    @OptIn(ExperimentalCoroutinesApi::class)
    private val apiKeyStatusFlow: Flow<ApiKeyStatus> =
        userPreferencesStore.aiPreferences
            .map { it.providerPreset }
            .distinctUntilChanged()
            .flatMapLatest { preset -> apiKeyStore.statusFor(preset) }
            .distinctUntilChanged()

    private val aiSectionFlow: Flow<AiSectionSnapshot> = combine(
        userPreferencesStore.aiPreferences,
        apiKeyStatusFlow,
        aiUsageRepository.observeUsage(AiSource.CLOUD_BYOK).distinctUntilChanged(),
        aiUsageRepository.observeUsage(AiSource.ON_DEVICE_NANO).distinctUntilChanged(),
    ) { aiPrefs, keyStatus, cloudByokUsage, onDeviceNanoUsage ->
        AiSectionSnapshot(
            aiPreferences = aiPrefs,
            apiKeyStatus = keyStatus,
            cloudByokUsage = cloudByokUsage,
            onDeviceNanoUsage = onDeviceNanoUsage,
        )
    }.distinctUntilChanged()

    private val goalStateFlow = combine(
        goalRepository?.observeActiveGoal(todayIso)?.distinctUntilChanged() ?: flowOf(null),
        userPreferencesStore.profilePreferences,
        weightRepository?.observeLatestWeightAsOf(todayIso)
            ?.map { it?.weightKg }
            ?.distinctUntilChanged() ?: flowOf(null),
        goalFeedbackFlow,
    ) { activeGoal, profilePrefs, latestWeightKg, goalFeedback ->
        GoalSnapshot(
            activeGoal = activeGoal,
            profilePreferences = profilePrefs,
            latestWeightKg = latestWeightKg,
            goalFeedback = goalFeedback,
        )
    }.distinctUntilChanged()

    private val modelDraftFlow = combine(
        customModelDraftOverrideFlow,
        isCustomSelectedOverrideFlow,
        customModelErrorFlow,
    ) { customDraft, isCustomSelected, customError ->
        ModelDraftState(
            customModelDraftOverride = customDraft,
            isCustomSelectedOverride = isCustomSelected,
            customModelError = customError,
        )
    }.distinctUntilChanged()

    private val endpointDraftFlow = combine(
        endpointUrlDraftOverrideFlow,
        endpointUrlErrorFlow,
        allowLocalHttpDraftOverrideFlow,
    ) { urlDraft, urlError, allowLocalOverride ->
        EndpointDraftState(
            endpointUrlDraftOverride = urlDraft,
            endpointUrlError = urlError,
            allowLocalHttpDraftOverride = allowLocalOverride,
        )
    }.distinctUntilChanged()

    private val feedbackDraftFlow = combine(
        keyFeedbackFlow,
        testConnectionStateFlow,
        clearKeyInputEventIdFlow,
    ) { keyFeedback, testState, clearEventId ->
        FeedbackDraftState(
            keyFeedback = keyFeedback,
            testConnectionState = testState,
            clearKeyInputEventId = clearEventId,
        )
    }.distinctUntilChanged()

    private val barcodeAndOcrFlow = combine(
        userPreferencesStore.barcodeOnlineLookupEnabled,
        ocrModelStateFlow,
        barcodeRepository?.observeCachedCount()?.distinctUntilChanged() ?: flowOf(0),
        barcodeCacheMessageFlow,
    ) { onlineLookupEnabled, ocrState, cachedCount, cacheMessage ->
        BarcodeAndOcrSnapshot(
            barcodeOnlineLookupEnabled = onlineLookupEnabled,
            ocrModelState = ocrState,
            cachedBarcodeCount = cachedCount,
            barcodeCacheMessage = cacheMessage,
        )
    }.distinctUntilChanged()

    private val vaultAndNanoFlow = combine(
        isVaultBusyFlow,
        vaultStatusFlow,
        nanoAvailabilityFlow,
        goalStateFlow,
        combine(userPreferencesStore.themePreferences, barcodeAndOcrFlow, ::Pair),
    ) { isVaultBusy, vaultStatus, nanoAvailability, goalSnapshot, (themePrefs, barcodeAndOcr) ->
        VaultAndNanoState(
            isVaultBusy = isVaultBusy,
            vaultStatusMessage = vaultStatus,
            nanoAvailabilityState = nanoAvailability,
            activeGoal = goalSnapshot.activeGoal,
            profilePreferences = goalSnapshot.profilePreferences,
            latestWeightKg = goalSnapshot.latestWeightKg,
            goalFeedback = goalSnapshot.goalFeedback,
            themePreferences = themePrefs,
            barcodeAndOcr = barcodeAndOcr,
        )
    }.distinctUntilChanged()

    val uiState: StateFlow<SettingsUiState> = combine(
        aiSectionFlow,
        modelDraftFlow,
        endpointDraftFlow,
        feedbackDraftFlow,
        vaultAndNanoFlow,
    ) { aiSection, modelDraft, endpointDraft, feedbackDraft, vaultAndNano ->
        val aiPrefs = aiSection.aiPreferences
        SettingsUiState(
            themePreferences = vaultAndNano.themePreferences,
            apiKeyStatus = aiSection.apiKeyStatus,
            aiPreferences = aiPrefs,
            customModelDraft = modelDraft.customModelDraftOverride ?: aiPrefs.customModelId,
            isCustomModelOptionSelected = modelDraft.isCustomSelectedOverride ?: aiPrefs.useCustomModel,
            customModelError = modelDraft.customModelError,
            endpointUrlDraft = endpointDraft.endpointUrlDraftOverride ?: aiPrefs.effectiveBaseUrl,
            endpointUrlError = endpointDraft.endpointUrlError,
            allowLocalHttpDraft = if (aiPrefs.providerPreset.supportsLocalHttp) {
                endpointDraft.allowLocalHttpDraftOverride ?: aiPrefs.effectiveAllowLocalHttp
            } else {
                false
            },
            keyFeedbackMessage = feedbackDraft.keyFeedback?.message,
            keyFeedbackIsError = feedbackDraft.keyFeedback?.isError ?: false,
            testConnectionState = feedbackDraft.testConnectionState,
            cloudByokUsage = aiSection.cloudByokUsage,
            clearKeyInputEventId = feedbackDraft.clearKeyInputEventId,
            nanoAvailabilityState = vaultAndNano.nanoAvailabilityState,
            onDeviceNanoUsage = aiSection.onDeviceNanoUsage,
            isVaultBusy = vaultAndNano.isVaultBusy,
            vaultStatusMessage = vaultAndNano.vaultStatusMessage,
            activeGoal = vaultAndNano.activeGoal,
            profilePreferences = vaultAndNano.profilePreferences,
            latestWeightKg = vaultAndNano.latestWeightKg,
            goalFeedbackMessage = vaultAndNano.goalFeedback?.message,
            goalFeedbackIsError = vaultAndNano.goalFeedback?.isError ?: false,
            todayDate = todayDate,
            onDeviceNanoSupported = onDeviceNanoSupported,
            isLoaded = true,
            barcodeOnlineLookupEnabled = vaultAndNano.barcodeAndOcr.barcodeOnlineLookupEnabled,
            ocrModelState = vaultAndNano.barcodeAndOcr.ocrModelState,
            cachedBarcodeCount = vaultAndNano.barcodeAndOcr.cachedBarcodeCount,
            barcodeCacheMessage = vaultAndNano.barcodeAndOcr.barcodeCacheMessage,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = SettingsUiState(
            nanoAvailabilityState = nanoAvailabilityFlow.value,
            vaultStatusMessage = vaultStatusFlow.value,
            todayDate = todayDate,
            onDeviceNanoSupported = onDeviceNanoSupported,
            ocrModelState = ocrModelStateFlow.value,
            isLoaded = false,
        ),
    )

    fun saveGoalPlan(input: GoalCalculationInput) {
        val resolvedUseCase = saveGoalPlanUseCase ?: run {
            val gRepo = goalRepository
            val wRepo = weightRepository
            if (gRepo != null && wRepo != null) {
                SaveGoalPlanUseCase(
                    calculateGoalPlanUseCase = CalculateGoalPlanUseCase(),
                    goalRepository = gRepo,
                    weightRepository = wRepo,
                    userPreferencesStore = userPreferencesStore,
                )
            } else {
                null
            }
        }
        if (resolvedUseCase == null) {
            goalFeedbackFlow.value = VaultStatusMessage("Goal storage is unavailable.", isError = true)
            return
        }
        viewModelScope.launch {
            try {
                when (val result = resolvedUseCase(input)) {
                    is GoalCalculationResult.Success -> {
                        goalFeedbackFlow.value = VaultStatusMessage(
                            message = "Daily goal saved: ${result.plan.kcalTarget} kcal/day.",
                            isError = false,
                        )
                    }

                    is GoalCalculationResult.Invalid -> {
                        val message = when (val err = result.error) {
                            is GoalValidationError.NonPositiveCalorieTarget ->
                                "Calculated target (${err.computedKcal} kcal/day) must be above 0."
                            GoalValidationError.InvalidBodyMetrics ->
                                "Enter valid age, weight, and height values."
                            GoalValidationError.InvalidTimeframeParameters ->
                                "Enter a valid weight change and timeframe in weeks."
                            GoalValidationError.InvalidMacros ->
                                "Enter valid non-negative macro gram targets."
                        }
                        goalFeedbackFlow.value = VaultStatusMessage(message = message, isError = true)
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                goalFeedbackFlow.value = VaultStatusMessage(
                    message = e.message ?: "Could not save daily goal.",
                    isError = true,
                )
            }
        }
    }

    fun dismissGoalFeedback() {
        goalFeedbackFlow.value = null
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch {
            try {
                userPreferencesStore.setThemeMode(mode)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                // Keep UI resilient if DataStore write fails transiently.
            }
        }
    }

    fun setColorPalette(palette: AppColorPalette) {
        viewModelScope.launch {
            try {
                userPreferencesStore.setColorPalette(palette)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                // Keep UI resilient if DataStore write fails transiently.
            }
        }
    }

    fun setAiRoutingMode(mode: AiRoutingMode) {
        if (!onDeviceNanoSupported && mode == AiRoutingMode.NANO_ONLY) {
            return
        }
        viewModelScope.launch {
            try {
                userPreferencesStore.setAiRoutingMode(mode)
                if (onDeviceNanoSupported &&
                    geminiNanoClient != null &&
                    (mode == AiRoutingMode.AUTO || mode == AiRoutingMode.NANO_ONLY)
                ) {
                    geminiNanoClient.refreshStatus()
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                keyFeedbackFlow.value = VaultStatusMessage(
                    message = e.message ?: "Could not update AI routing mode.",
                    isError = true,
                )
            }
        }
    }

    fun refreshNanoStatus() {
        if (!onDeviceNanoSupported) return
        val client = geminiNanoClient ?: return
        viewModelScope.launch {
            val routingMode = try {
                userPreferencesStore.getAiPreferences()
                    .effectiveRoutingMode(onDeviceNanoSupported = true)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                AiRoutingMode.DISABLED
            }
            if (routingMode == AiRoutingMode.AUTO || routingMode == AiRoutingMode.NANO_ONLY) {
                client.refreshStatus()
            }
        }
    }

    fun startNanoDownload() {
        if (!onDeviceNanoSupported) return
        val routingMode = uiState.value.effectiveRoutingMode
        if (routingMode == AiRoutingMode.AUTO || routingMode == AiRoutingMode.NANO_ONLY) {
            geminiNanoClient?.startDownload()
        }
    }

    fun selectProviderPreset(preset: AiProviderPreset) {
        cancelInFlightTestConnection()
        savedStateHandle[KEY_CUSTOM_MODEL_DRAFT] = null
        savedStateHandle[KEY_IS_CUSTOM_SELECTED_DRAFT] = null
        customModelErrorFlow.value = null
        endpointUrlDraftToken.incrementAndGet()
        allowLocalHttpDraftToken.incrementAndGet()
        endpointUrlDraftOverrideFlow.value = null
        endpointUrlErrorFlow.value = null
        allowLocalHttpDraftOverrideFlow.value = null
        keyFeedbackFlow.value = null
        clearKeyInputEventIdFlow.value = eventIdGenerator.incrementAndGet()

        viewModelScope.launch {
            try {
                endpointConfigMutex.withLock {
                    userPreferencesStore.selectProviderPreset(preset)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                keyFeedbackFlow.value = VaultStatusMessage(
                    message = e.message ?: "Could not switch AI provider.",
                    isError = true,
                )
            }
        }
    }

    fun setCustomProtocol(protocol: AiProviderProtocol) {
        cancelInFlightTestConnection()
        customModelErrorFlow.value = null
        viewModelScope.launch {
            try {
                endpointConfigMutex.withLock {
                    userPreferencesStore.setCustomProtocol(protocol)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                endpointUrlErrorFlow.value = e.message ?: "Could not update protocol."
            }
        }
    }

    fun updateEndpointUrlDraft(draft: String) {
        if (endpointUrlDraftOverrideFlow.value != draft) {
            endpointUrlDraftToken.incrementAndGet()
            endpointUrlDraftOverrideFlow.value = draft
        }
        if (endpointUrlErrorFlow.value != null) {
            endpointUrlErrorFlow.value = null
        }
    }

    fun applyEndpointUrl() {
        val candidate = (endpointUrlDraftOverrideFlow.value ?: uiState.value.endpointUrlDraft).trim()
        val currentState = uiState.value
        val allowLocal = currentState.aiPreferences.providerPreset.supportsLocalHttp &&
            (allowLocalHttpDraftOverrideFlow.value ?: currentState.allowLocalHttpDraft)
        val validation = AiEndpointValidation.validate(candidate, allowLocal)
        if (validation is EndpointValidationResult.Invalid) {
            endpointUrlErrorFlow.value = validation.message
            return
        }
        val normalized = (validation as EndpointValidationResult.Valid).normalizedUrl
        val urlToken = endpointUrlDraftToken.incrementAndGet()
        val allowLocalToken = allowLocalHttpDraftToken.incrementAndGet()
        endpointUrlErrorFlow.value = null
        endpointUrlDraftOverrideFlow.value = normalized
        cancelInFlightTestConnection()
        viewModelScope.launch {
            try {
                endpointConfigMutex.withLock {
                    userPreferencesStore.updateEndpointConfig(
                        baseUrl = normalized,
                        allowLocalHttp = allowLocal,
                    )
                }
                if (endpointUrlDraftToken.get() == urlToken) {
                    endpointUrlDraftOverrideFlow.value = null
                }
                if (allowLocalHttpDraftToken.get() == allowLocalToken) {
                    allowLocalHttpDraftOverrideFlow.value = null
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                endpointUrlErrorFlow.value = e.message ?: "Could not save endpoint URL."
            }
        }
    }

    fun setAllowLocalHttp(enabled: Boolean) {
        cancelInFlightTestConnection()
        val allowLocalToken = allowLocalHttpDraftToken.incrementAndGet()
        allowLocalHttpDraftOverrideFlow.value = enabled
        endpointUrlErrorFlow.value = null
        viewModelScope.launch {
            try {
                endpointConfigMutex.withLock {
                    userPreferencesStore.setAllowLocalHttp(enabled)
                }
                if (allowLocalHttpDraftToken.get() == allowLocalToken) {
                    allowLocalHttpDraftOverrideFlow.value = null
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                endpointUrlErrorFlow.value = e.message ?: "Could not update local HTTP setting."
            }
        }
    }

    fun backupSqlite(uri: Uri) {
        val manager = backupManager ?: run {
            vaultStatusFlow.value = VaultStatusMessage("SQLite backup manager is unavailable.", isError = true)
            return
        }
        runVaultAction {
            when (val result = manager.exportSqliteBackup(uri)) {
                BackupResult.Success -> VaultStatusMessage(
                    message = "SQLite database backed up successfully (BYOK keys excluded).",
                    isError = false,
                )
                is BackupResult.Failure -> VaultStatusMessage(
                    message = result.message,
                    isError = true,
                )
            }
        }
    }

    internal fun backupSqliteToStream(output: OutputStream) {
        val manager = backupManager ?: run {
            vaultStatusFlow.value = VaultStatusMessage("SQLite backup manager is unavailable.", isError = true)
            return
        }
        runVaultAction {
            when (val result = manager.exportSqliteBackupToStream(output)) {
                BackupResult.Success -> VaultStatusMessage(
                    message = "SQLite database backed up successfully (BYOK keys excluded).",
                    isError = false,
                )
                is BackupResult.Failure -> VaultStatusMessage(
                    message = result.message,
                    isError = true,
                )
            }
        }
    }

    fun restoreSqlite(uri: Uri) {
        val manager = backupManager ?: run {
            vaultStatusFlow.value = VaultStatusMessage("SQLite backup manager is unavailable.", isError = true)
            return
        }
        savedStateHandle[KEY_INITIAL_STATUS_DISMISSED] = false
        runVaultAction {
            when (val result = manager.restoreSqliteBackup(uri)) {
                RestoreResult.Success -> VaultStatusMessage(
                    message = "Database restored. BYOK API keys remain separate and unchanged.",
                    isError = false,
                )
                is RestoreResult.Failure -> VaultStatusMessage(
                    message = result.message,
                    isError = true,
                )
            }
        }
    }

    internal fun restoreSqliteFromStream(input: InputStream) {
        val manager = backupManager ?: run {
            vaultStatusFlow.value = VaultStatusMessage("SQLite backup manager is unavailable.", isError = true)
            return
        }
        savedStateHandle[KEY_INITIAL_STATUS_DISMISSED] = false
        runVaultAction {
            when (val result = manager.restoreSqliteBackupFromStream(input)) {
                RestoreResult.Success -> VaultStatusMessage(
                    message = "Database restored. BYOK API keys remain separate and unchanged.",
                    isError = false,
                )
                is RestoreResult.Failure -> VaultStatusMessage(
                    message = result.message,
                    isError = true,
                )
            }
        }
    }

    fun exportJson(uri: Uri) {
        val exporter = jsonCsvExporter ?: run {
            vaultStatusFlow.value = VaultStatusMessage("JSON/CSV exporter is unavailable.", isError = true)
            return
        }
        runVaultAction {
            when (val result = exporter.exportJsonBackup(uri)) {
                ExportResult.Success -> VaultStatusMessage(
                    message = "Key-free JSON export saved.",
                    isError = false,
                )
                is ExportResult.Failure -> VaultStatusMessage(
                    message = result.message,
                    isError = true,
                )
            }
        }
    }

    internal fun exportJsonToStream(output: OutputStream) {
        val exporter = jsonCsvExporter ?: run {
            vaultStatusFlow.value = VaultStatusMessage("JSON/CSV exporter is unavailable.", isError = true)
            return
        }
        runVaultAction {
            when (val result = exporter.exportJsonBackupToStream(output)) {
                ExportResult.Success -> VaultStatusMessage(
                    message = "Key-free JSON export saved.",
                    isError = false,
                )
                is ExportResult.Failure -> VaultStatusMessage(
                    message = result.message,
                    isError = true,
                )
            }
        }
    }

    fun exportDiaryCsv(uri: Uri) {
        val exporter = jsonCsvExporter ?: run {
            vaultStatusFlow.value = VaultStatusMessage("JSON/CSV exporter is unavailable.", isError = true)
            return
        }
        runVaultAction {
            when (val result = exporter.exportDiaryCsv(uri)) {
                ExportResult.Success -> VaultStatusMessage(
                    message = "Diary CSV exported.",
                    isError = false,
                )
                is ExportResult.Failure -> VaultStatusMessage(
                    message = result.message,
                    isError = true,
                )
            }
        }
    }

    internal fun exportDiaryCsvToWriter(writer: Writer) {
        val exporter = jsonCsvExporter ?: run {
            vaultStatusFlow.value = VaultStatusMessage("JSON/CSV exporter is unavailable.", isError = true)
            return
        }
        runVaultAction {
            when (val result = exporter.exportDiaryCsvToWriter(writer)) {
                ExportResult.Success -> VaultStatusMessage(
                    message = "Diary CSV exported.",
                    isError = false,
                )
                is ExportResult.Failure -> VaultStatusMessage(
                    message = result.message,
                    isError = true,
                )
            }
        }
    }

    fun exportWeightCsv(uri: Uri) {
        val exporter = jsonCsvExporter ?: run {
            vaultStatusFlow.value = VaultStatusMessage("JSON/CSV exporter is unavailable.", isError = true)
            return
        }
        runVaultAction {
            when (val result = exporter.exportWeightCsv(uri)) {
                ExportResult.Success -> VaultStatusMessage(
                    message = "Weight CSV exported.",
                    isError = false,
                )
                is ExportResult.Failure -> VaultStatusMessage(
                    message = result.message,
                    isError = true,
                )
            }
        }
    }

    internal fun exportWeightCsvToWriter(writer: Writer) {
        val exporter = jsonCsvExporter ?: run {
            vaultStatusFlow.value = VaultStatusMessage("JSON/CSV exporter is unavailable.", isError = true)
            return
        }
        runVaultAction {
            when (val result = exporter.exportWeightCsvToWriter(writer)) {
                ExportResult.Success -> VaultStatusMessage(
                    message = "Weight CSV exported.",
                    isError = false,
                )
                is ExportResult.Failure -> VaultStatusMessage(
                    message = result.message,
                    isError = true,
                )
            }
        }
    }

    fun dismissVaultMessage() {
        vaultStatusFlow.value = null
        savedStateHandle[KEY_INITIAL_STATUS_DISMISSED] = true
    }

    private fun runVaultAction(block: suspend () -> VaultStatusMessage) {
        if (isVaultBusyFlow.value) return
        isVaultBusyFlow.value = true
        vaultStatusFlow.value = null
        viewModelScope.launch {
            try {
                vaultStatusFlow.value = block()
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                vaultStatusFlow.value = VaultStatusMessage(
                    message = t.message?.takeIf { it.isNotBlank() } ?: "Vault operation failed.",
                    isError = true,
                )
            } finally {
                isVaultBusyFlow.value = false
            }
        }
    }

    fun saveApiKey(rawKey: String) {
        val trimmed = rawKey.trim()
        if (trimmed.isEmpty()) {
            keyFeedbackFlow.value = VaultStatusMessage("Enter an API key before saving.", isError = true)
            return
        }
        cancelInFlightTestConnection()
        viewModelScope.launch {
            val preset = try {
                endpointConfigMutex.withLock {
                    userPreferencesStore.getAiPreferences().providerPreset
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                AiProviderPreset.GEMINI
            }
            try {
                apiKeyStore.saveApiKey(preset, trimmed)
                keyFeedbackFlow.value = VaultStatusMessage(
                    message = "${preset.displayName} API key saved securely.",
                    isError = false,
                )
                cancelInFlightTestConnection()
                clearKeyInputEventIdFlow.value = eventIdGenerator.incrementAndGet()
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                val safeMessage = redactSecret(e.message, trimmed)
                    ?.takeIf { it.isNotBlank() }
                    ?: "Could not save API key."
                keyFeedbackFlow.value = VaultStatusMessage(message = safeMessage, isError = true)
            }
        }
    }

    fun clearApiKey() {
        cancelInFlightTestConnection()
        viewModelScope.launch {
            val preset = try {
                endpointConfigMutex.withLock {
                    userPreferencesStore.getAiPreferences().providerPreset
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                AiProviderPreset.GEMINI
            }
            try {
                apiKeyStore.clearApiKey(preset)
                keyFeedbackFlow.value = VaultStatusMessage(
                    message = "${preset.displayName} API key cleared.",
                    isError = false,
                )
                cancelInFlightTestConnection()
                clearKeyInputEventIdFlow.value = eventIdGenerator.incrementAndGet()
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                val safeMessage = e.message?.takeIf { it.isNotBlank() }
                    ?: "Could not clear API key."
                keyFeedbackFlow.value = VaultStatusMessage(message = safeMessage, isError = true)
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
                val aiPrefs = endpointConfigMutex.withLock {
                    userPreferencesStore.getAiPreferences()
                }
                val candidateUrl = (endpointUrlDraftOverrideFlow.value ?: aiPrefs.effectiveBaseUrl).trim()
                val candidateAllowLocal = aiPrefs.providerPreset.supportsLocalHttp &&
                    (allowLocalHttpDraftOverrideFlow.value ?: aiPrefs.effectiveAllowLocalHttp)
                val endpoint = when (
                    val validation = AiEndpointValidation.validate(candidateUrl, candidateAllowLocal)
                ) {
                    is EndpointValidationResult.Valid -> validation
                    is EndpointValidationResult.Invalid -> {
                        if (testConnectionToken.get() == requestToken) {
                            testConnectionStateFlow.value = TestConnectionUiState.Error(validation.message)
                        }
                        return@launch
                    }
                }

                val keyToTest = if (unsavedTrimmed.isNotEmpty()) {
                    unsavedTrimmed
                } else {
                    apiKeyStore.getApiKey(aiPrefs.providerPreset)?.trim().orEmpty().also { stored ->
                        if (stored.isNotEmpty()) {
                            resolvedKey = stored
                        }
                    }
                }
                if (aiPrefs.requiresApiKey && keyToTest.isEmpty()) {
                    if (testConnectionToken.get() == requestToken) {
                        testConnectionStateFlow.value = TestConnectionUiState.Error(
                            "Enter or save a ${aiPrefs.providerPreset.displayName} API key before testing connection.",
                        )
                    }
                    return@launch
                }

                val modelId = aiPrefs.activeModelId
                if (!AiModelValidation.isValidModelId(modelId, aiPrefs.effectiveProtocol)) {
                    if (testConnectionToken.get() == requestToken) {
                        testConnectionStateFlow.value = TestConnectionUiState.Error(
                            "Enter and apply a valid model ID before testing connection.",
                        )
                    }
                    return@launch
                }

                val config = ByokRequestConfig(
                    protocol = aiPrefs.effectiveProtocol,
                    baseUrl = endpoint.normalizedUrl,
                    modelId = modelId,
                    apiKey = keyToTest,
                    allowLocalHttp = candidateAllowLocal,
                    enableGoogleSearchGrounding = false,
                    requiresApiKey = aiPrefs.requiresApiKey,
                )
                val result = byokAiClient.testConnection(config)
                if (testConnectionToken.get() != requestToken) {
                    return@launch
                }
                when (result) {
                    is ByokTestConnectionResult.Success -> {
                        testConnectionStateFlow.value = TestConnectionUiState.Success(modelId)
                    }

                    is ByokTestConnectionResult.Failure -> {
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

    fun selectModel(modelId: String) {
        savedStateHandle[KEY_IS_CUSTOM_SELECTED_DRAFT] = false
        customModelErrorFlow.value = null
        cancelInFlightTestConnection()
        viewModelScope.launch {
            try {
                endpointConfigMutex.withLock {
                    userPreferencesStore.selectModel(modelId)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                customModelErrorFlow.value = e.message ?: "Could not select model."
            }
        }
    }

    fun selectPresetModel(preset: GeminiModelPreset) {
        savedStateHandle[KEY_IS_CUSTOM_SELECTED_DRAFT] = false
        customModelErrorFlow.value = null
        cancelInFlightTestConnection()
        viewModelScope.launch {
            try {
                endpointConfigMutex.withLock {
                    userPreferencesStore.selectPresetModel(preset)
                }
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
        val candidate = (customModelDraftOverrideFlow.value ?: uiState.value.customModelDraft).trim()
        cancelInFlightTestConnection()
        viewModelScope.launch {
            try {
                endpointConfigMutex.withLock {
                    val protocol = userPreferencesStore.getAiPreferences().effectiveProtocol
                    if (!AiModelValidation.isValidModelId(candidate, protocol)) {
                        customModelErrorFlow.value = when (protocol) {
                            AiProviderProtocol.GEMINI ->
                                "Enter a valid model ID (letters, numbers, '.', '_', '-', up to 128 chars)."
                            AiProviderProtocol.OPENAI_COMPATIBLE,
                            AiProviderProtocol.ANTHROPIC ->
                                "Enter a valid model ID (1–128 chars; letters, numbers, '.', '_', ':', '/', '-', no '..' or '//')."
                        }
                    } else {
                        customModelErrorFlow.value = null
                        savedStateHandle[KEY_CUSTOM_MODEL_DRAFT] = candidate
                        savedStateHandle[KEY_IS_CUSTOM_SELECTED_DRAFT] = true
                        userPreferencesStore.setCustomModel(candidate)
                    }
                }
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
                keyFeedbackFlow.value = VaultStatusMessage(
                    message = e.message ?: "Could not update grounding setting.",
                    isError = true,
                )
            }
        }
    }

    fun setBarcodeOnlineLookupEnabled(enabled: Boolean) {
        viewModelScope.launch {
            try {
                userPreferencesStore.setBarcodeOnlineLookupEnabled(enabled)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                // Keep UI resilient if DataStore write fails transiently.
            }
        }
    }

    fun downloadOcrModel() {
        val manager = ocrModelManager ?: return
        viewModelScope.launch {
            try {
                manager.downloadModelPack()
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                // OcrModelManager exposes failures via OcrModelState.Error.
            }
        }
    }

    fun cancelOcrModelDownload() {
        ocrModelManager?.cancelDownload()
    }

    fun deleteOcrModel() {
        val manager = ocrModelManager ?: return
        viewModelScope.launch {
            try {
                manager.deleteModelPack()
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                // OcrModelManager exposes failures via OcrModelState.Error.
            }
        }
    }

    fun clearUnlinkedBarcodeCache() {
        val repo = barcodeRepository ?: return
        viewModelScope.launch {
            try {
                val removed = repo.clearUnlinkedCache()
                barcodeCacheMessageFlow.value = if (removed > 0) {
                    "Removed $removed unlinked cached products."
                } else {
                    "No unlinked cached products to remove."
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                barcodeCacheMessageFlow.value = e.message?.takeIf { it.isNotBlank() }
                    ?: "Could not clear cached barcode products."
            }
        }
    }

    fun clearBarcodeCacheMessage() {
        barcodeCacheMessageFlow.value = null
    }

    companion object {
        const val KEY_CUSTOM_MODEL_DRAFT = "settings_custom_model_draft"
        const val KEY_IS_CUSTOM_SELECTED_DRAFT = "settings_is_custom_selected_draft"
        const val KEY_INITIAL_STATUS_DISMISSED = "settings_initial_status_dismissed"

        fun factory(
            apiKeyStore: ApiKeyStore,
            userPreferencesStore: UserPreferencesStore,
            byokAiClient: ByokAiClient,
            aiUsageRepository: AiUsageRepository,
            geminiNanoClient: GeminiNanoClient? = null,
            backupManager: WalSafeSqliteBackupManager? = null,
            jsonCsvExporter: JsonCsvExporter? = null,
            initialStatusMessage: String? = null,
            goalRepository: GoalRepository? = null,
            weightRepository: WeightRepository? = null,
            saveGoalPlanUseCase: SaveGoalPlanUseCase? = null,
            todayProvider: () -> LocalDate = LocalDate::now,
            onDeviceNanoSupported: Boolean = true,
            barcodeRepository: BarcodeRepository? = null,
            ocrModelManager: OcrModelManager? = null,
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
                    byokAiClient = byokAiClient,
                    aiUsageRepository = aiUsageRepository,
                    geminiNanoClient = geminiNanoClient,
                    backupManager = backupManager,
                    jsonCsvExporter = jsonCsvExporter,
                    initialStatusMessage = initialStatusMessage,
                    goalRepository = goalRepository,
                    weightRepository = weightRepository,
                    saveGoalPlanUseCase = saveGoalPlanUseCase,
                    todayProvider = todayProvider,
                    onDeviceNanoSupported = onDeviceNanoSupported,
                    barcodeRepository = barcodeRepository,
                    ocrModelManager = ocrModelManager,
                ) as T
            }
        }
    }
}
