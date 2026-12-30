package com.kcalio.app.ui.settings

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import com.kcalio.app.data.ai.GeminiCloudClient
import com.kcalio.app.data.ai.GeminiNanoClient
import com.kcalio.app.data.ai.GeminiTestConnectionResult
import com.kcalio.app.data.local.backup.BackupResult
import com.kcalio.app.data.local.backup.ExportResult
import com.kcalio.app.data.local.backup.JsonCsvExporter
import com.kcalio.app.data.local.backup.RestoreResult
import com.kcalio.app.data.local.backup.WalSafeSqliteBackupManager
import com.kcalio.app.data.local.preferences.UserPreferencesStore
import com.kcalio.app.data.local.security.ApiKeyStatus
import com.kcalio.app.data.local.security.ApiKeyStore
import com.kcalio.app.data.repository.AiUsageRepository
import com.kcalio.app.data.repository.GoalRepository
import com.kcalio.app.data.repository.WeightRepository
import com.kcalio.app.domain.model.ActiveGoal
import com.kcalio.app.domain.model.AiModelValidation
import com.kcalio.app.domain.model.AiPreferences
import com.kcalio.app.domain.model.AiRoutingMode
import com.kcalio.app.domain.model.AiSource
import com.kcalio.app.domain.model.AiUsageSummary
import com.kcalio.app.domain.model.AppColorPalette
import com.kcalio.app.domain.model.GeminiModelPreset
import com.kcalio.app.domain.model.GoalCalculationInput
import com.kcalio.app.domain.model.GoalCalculationResult
import com.kcalio.app.domain.model.GoalValidationError
import com.kcalio.app.domain.model.NanoAvailabilityState
import com.kcalio.app.domain.model.ThemeMode
import com.kcalio.app.domain.model.ThemePreferences
import com.kcalio.app.domain.model.UserProfilePreferences
import com.kcalio.app.domain.usecase.CalculateGoalPlanUseCase
import com.kcalio.app.domain.usecase.SaveGoalPlanUseCase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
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
    val isLoaded: Boolean = true,
)

class SettingsViewModel(
    private val savedStateHandle: SavedStateHandle,
    private val apiKeyStore: ApiKeyStore,
    private val userPreferencesStore: UserPreferencesStore,
    private val geminiCloudClient: GeminiCloudClient,
    private val aiUsageRepository: AiUsageRepository,
    private val geminiNanoClient: GeminiNanoClient? = null,
    private val backupManager: WalSafeSqliteBackupManager? = null,
    private val jsonCsvExporter: JsonCsvExporter? = null,
    initialStatusMessage: String? = null,
    private val goalRepository: GoalRepository? = null,
    private val weightRepository: WeightRepository? = null,
    private val saveGoalPlanUseCase: SaveGoalPlanUseCase? = null,
    private val todayProvider: () -> LocalDate = LocalDate::now,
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
    private val keyFeedbackFlow = MutableStateFlow<Pair<String, Boolean>?>(null)
    private val testConnectionStateFlow = MutableStateFlow<TestConnectionUiState>(TestConnectionUiState.Idle)
    private val clearKeyInputEventIdFlow = MutableStateFlow<Long?>(null)
    private val isVaultBusyFlow = MutableStateFlow(false)
    private val goalFeedbackFlow = MutableStateFlow<Pair<String, Boolean>?>(null)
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
        geminiNanoClient?.availabilityState ?: fallbackNanoAvailabilityFlow

    private val eventIdGenerator = AtomicLong(0L)
    private val testConnectionToken = AtomicLong(0L)
    private var testConnectionJob: Job? = null

    init {
        if (geminiNanoClient != null) {
            viewModelScope.launch {
                val routingMode = try {
                    userPreferencesStore.getAiPreferences().routingMode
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

    private data class DraftState(
        val customModelDraftOverride: String?,
        val isCustomSelectedOverride: Boolean?,
        val customModelError: String?,
        val keyFeedback: Pair<String, Boolean>?,
        val testConnectionState: TestConnectionUiState,
        val clearKeyInputEventId: Long?,
    )

    private data class VaultAndNanoState(
        val isVaultBusy: Boolean,
        val vaultStatusMessage: VaultStatusMessage?,
        val nanoAvailabilityState: NanoAvailabilityState,
        val activeGoal: ActiveGoal?,
        val profilePreferences: UserProfilePreferences,
        val latestWeightKg: Double?,
        val goalFeedback: Pair<String, Boolean>?,
        val themePreferences: ThemePreferences,
    )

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

    private data class GoalSnapshot(
        val activeGoal: ActiveGoal?,
        val profilePreferences: UserProfilePreferences,
        val latestWeightKg: Double?,
        val goalFeedback: Pair<String, Boolean>?,
    )

    private val transientDraftFlow = combine(
        customModelDraftOverrideFlow,
        isCustomSelectedOverrideFlow,
        customModelErrorFlow,
        keyFeedbackFlow,
        testConnectionStateFlow,
        clearKeyInputEventIdFlow,
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        DraftState(
            customModelDraftOverride = values[0] as String?,
            isCustomSelectedOverride = values[1] as Boolean?,
            customModelError = values[2] as String?,
            keyFeedback = values[3] as Pair<String, Boolean>?,
            testConnectionState = values[4] as TestConnectionUiState,
            clearKeyInputEventId = values[5] as Long?,
        )
    }.distinctUntilChanged()

    private val usagePairFlow = combine(
        aiUsageRepository.observeUsage(AiSource.CLOUD_BYOK).distinctUntilChanged(),
        aiUsageRepository.observeUsage(AiSource.ON_DEVICE_NANO).distinctUntilChanged(),
    ) { cloudByokUsage, onDeviceNanoUsage ->
        cloudByokUsage to onDeviceNanoUsage
    }.distinctUntilChanged()

    private val vaultAndNanoFlow = combine(
        isVaultBusyFlow,
        vaultStatusFlow,
        nanoAvailabilityFlow,
        goalStateFlow,
        userPreferencesStore.themePreferences,
    ) { isVaultBusy, vaultStatus, nanoAvailability, goalSnapshot, themePrefs ->
        VaultAndNanoState(
            isVaultBusy = isVaultBusy,
            vaultStatusMessage = vaultStatus,
            nanoAvailabilityState = nanoAvailability,
            activeGoal = goalSnapshot.activeGoal,
            profilePreferences = goalSnapshot.profilePreferences,
            latestWeightKg = goalSnapshot.latestWeightKg,
            goalFeedback = goalSnapshot.goalFeedback,
            themePreferences = themePrefs,
        )
    }.distinctUntilChanged()

    val uiState: StateFlow<SettingsUiState> = combine(
        apiKeyStore.status,
        userPreferencesStore.aiPreferences,
        usagePairFlow,
        transientDraftFlow,
        vaultAndNanoFlow,
    ) { keyStatus, aiPrefs, usagePair, draft, vaultAndNano ->
        SettingsUiState(
            themePreferences = vaultAndNano.themePreferences,
            apiKeyStatus = keyStatus,
            aiPreferences = aiPrefs,
            customModelDraft = draft.customModelDraftOverride ?: aiPrefs.customModelId,
            isCustomModelOptionSelected = draft.isCustomSelectedOverride ?: aiPrefs.useCustomModel,
            customModelError = draft.customModelError,
            keyFeedbackMessage = draft.keyFeedback?.first,
            keyFeedbackIsError = draft.keyFeedback?.second ?: false,
            testConnectionState = draft.testConnectionState,
            cloudByokUsage = usagePair.first,
            clearKeyInputEventId = draft.clearKeyInputEventId,
            nanoAvailabilityState = vaultAndNano.nanoAvailabilityState,
            onDeviceNanoUsage = usagePair.second,
            isVaultBusy = vaultAndNano.isVaultBusy,
            vaultStatusMessage = vaultAndNano.vaultStatusMessage,
            activeGoal = vaultAndNano.activeGoal,
            profilePreferences = vaultAndNano.profilePreferences,
            latestWeightKg = vaultAndNano.latestWeightKg,
            goalFeedbackMessage = vaultAndNano.goalFeedback?.first,
            goalFeedbackIsError = vaultAndNano.goalFeedback?.second ?: false,
            todayDate = todayDate,
            isLoaded = true,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = SettingsUiState(
            nanoAvailabilityState = nanoAvailabilityFlow.value,
            vaultStatusMessage = vaultStatusFlow.value,
            todayDate = todayDate,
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
            goalFeedbackFlow.value = "Goal storage is unavailable." to true
            return
        }
        viewModelScope.launch {
            try {
                when (val result = resolvedUseCase(input)) {
                    is GoalCalculationResult.Success -> {
                        goalFeedbackFlow.value =
                            "Daily goal saved: ${result.plan.kcalTarget} kcal/day." to false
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
                        goalFeedbackFlow.value = message to true
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                goalFeedbackFlow.value = (e.message ?: "Could not save daily goal.") to true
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
        viewModelScope.launch {
            try {
                userPreferencesStore.setAiRoutingMode(mode)
                if (geminiNanoClient != null &&
                    (mode == AiRoutingMode.AUTO || mode == AiRoutingMode.NANO_ONLY)
                ) {
                    geminiNanoClient.refreshStatus()
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                keyFeedbackFlow.value = (e.message ?: "Could not update AI routing mode.") to true
            }
        }
    }

    fun refreshNanoStatus() {
        val client = geminiNanoClient ?: return
        viewModelScope.launch {
            val routingMode = try {
                userPreferencesStore.getAiPreferences().routingMode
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
        val routingMode = uiState.value.aiPreferences.routingMode
        if (routingMode == AiRoutingMode.AUTO || routingMode == AiRoutingMode.NANO_ONLY) {
            geminiNanoClient?.startDownload()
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
                clearKeyInputEventIdFlow.value = eventIdGenerator.incrementAndGet()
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
        val candidate = (customModelDraftOverrideFlow.value ?: uiState.value.customModelDraft).trim()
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
        const val KEY_INITIAL_STATUS_DISMISSED = "settings_initial_status_dismissed"

        fun factory(
            apiKeyStore: ApiKeyStore,
            userPreferencesStore: UserPreferencesStore,
            geminiCloudClient: GeminiCloudClient,
            aiUsageRepository: AiUsageRepository,
            geminiNanoClient: GeminiNanoClient? = null,
            backupManager: WalSafeSqliteBackupManager? = null,
            jsonCsvExporter: JsonCsvExporter? = null,
            initialStatusMessage: String? = null,
            goalRepository: GoalRepository? = null,
            weightRepository: WeightRepository? = null,
            saveGoalPlanUseCase: SaveGoalPlanUseCase? = null,
            todayProvider: () -> LocalDate = LocalDate::now,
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
                    geminiNanoClient = geminiNanoClient,
                    backupManager = backupManager,
                    jsonCsvExporter = jsonCsvExporter,
                    initialStatusMessage = initialStatusMessage,
                    goalRepository = goalRepository,
                    weightRepository = weightRepository,
                    saveGoalPlanUseCase = saveGoalPlanUseCase,
                    todayProvider = todayProvider,
                ) as T
            }
        }
    }
}
