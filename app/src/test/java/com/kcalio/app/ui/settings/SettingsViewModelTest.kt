package com.kcalio.app.ui.settings

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.SavedStateHandle
import com.kcalio.app.cancelAndJoinScope
import com.kcalio.app.data.ai.ByokAiClient
import com.kcalio.app.data.ai.ByokClientError
import com.kcalio.app.data.ai.ByokEstimateResult
import com.kcalio.app.data.ai.ByokGeminiRestClient
import com.kcalio.app.data.ai.ByokRequestConfig
import com.kcalio.app.data.ai.ByokTestConnectionResult
import com.kcalio.app.data.ai.EncodedMealImage
import com.kcalio.app.data.ai.GeminiNanoClient
import com.kcalio.app.data.ai.NanoDownloadEvent
import com.kcalio.app.data.ai.NanoMealImage
import com.kcalio.app.data.ai.NanoPromptGateway
import com.kcalio.app.data.local.backup.JsonCsvExporter
import com.kcalio.app.data.local.backup.WalSafeSqliteBackupManager
import com.kcalio.app.data.local.preferences.UserPreferencesStore
import com.kcalio.app.data.local.security.ApiKeyStore
import com.kcalio.app.data.local.user.UserDatabase
import com.kcalio.app.data.local.user.UserDatabaseHolder
import com.kcalio.app.data.ocr.OcrModelFiles
import com.kcalio.app.data.ocr.OcrModelManager
import com.kcalio.app.data.repository.BarcodeRepository
import com.kcalio.app.data.repository.RoomAiUsageRepository
import com.kcalio.app.data.repository.RoomBarcodeRepository
import com.kcalio.app.data.repository.RoomDiaryRepository
import com.kcalio.app.data.repository.RoomGoalRepository
import com.kcalio.app.domain.model.AiProviderPreset
import com.kcalio.app.domain.model.AiProviderProtocol
import com.kcalio.app.domain.model.AiRoutingMode
import com.kcalio.app.domain.model.AiSource
import com.kcalio.app.domain.model.AiUsageSummary
import com.kcalio.app.domain.model.AppColorPalette
import com.kcalio.app.domain.model.BarcodeProduct
import com.kcalio.app.domain.model.BarcodeProductSource
import com.kcalio.app.domain.model.GeminiModelPreset
import com.kcalio.app.domain.model.GoalCalculationInput
import com.kcalio.app.domain.model.GoalCalculationResult
import com.kcalio.app.domain.model.GoalDirection
import com.kcalio.app.domain.model.MealSlot
import com.kcalio.app.domain.model.NanoAvailabilityState
import com.kcalio.app.domain.model.NanoFeatureStatus
import com.kcalio.app.domain.model.OcrModelState
import com.kcalio.app.domain.model.ParsedMealResult
import com.kcalio.app.domain.model.ThemeMode
import com.kcalio.app.domain.model.ThemePreferences
import com.kcalio.app.domain.usecase.CalculateGoalPlanUseCase
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FilterOutputStream
import java.io.StringWriter
import java.io.Writer
import java.time.LocalDate
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.milliseconds

class SettingsViewModelTest {

    @get:Rule
    val mainDispatcherRule = SettingsMainDispatcherRule()

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun saveAndClearApiKey_updatesStatusAndNeverPersistsRawKeyInSavedStateHandle() = runBlocking {
        val harness = createHarness()
        val savedStateHandle = SavedStateHandle()
        var vm: SettingsViewModel? = null
        try {
            vm = harness.createViewModel(savedStateHandle = savedStateHandle)
            val initial = vm.awaitState { it.isLoaded && !it.apiKeyStatus.isConfigured }
            assertFalse(initial.apiKeyStatus.isConfigured)

            // Blank input rejected
            vm.saveApiKey("   ")
            val blankFeedback = vm.awaitState { it.keyFeedbackMessage != null }
            assertTrue(blankFeedback.keyFeedbackIsError)
            assertFalse(blankFeedback.apiKeyStatus.isConfigured)

            // Valid key saved
            vm.saveApiKey("  AIzaSecretTestKey9876  ")
            val configured = vm.awaitState { it.apiKeyStatus.isConfigured }
            assertEquals("••••9876", configured.apiKeyStatus.maskedPreview)
            assertNotNull(configured.clearKeyInputEventId)
            assertFalse(configured.keyFeedbackIsError)

            // consumeClearKeyInputEvent ignores mismatched ID and clears matching ID
            val clearEventId = configured.clearKeyInputEventId!!
            vm.consumeClearKeyInputEvent(clearEventId + 999L)
            assertEquals(clearEventId, vm.uiState.value.clearKeyInputEventId)
            vm.consumeClearKeyInputEvent(clearEventId)
            assertNull(vm.awaitState { it.clearKeyInputEventId == null }.clearKeyInputEventId)

            // Verify raw API key is NEVER placed into SavedStateHandle
            val allBundleValues = savedStateHandle.keys().mapNotNull { key ->
                savedStateHandle.get<Any?>(key)?.toString()
            }
            assertTrue(allBundleValues.none { it.contains("AIzaSecretTestKey9876") })

            vm.clearApiKey()
            val cleared = vm.awaitState { !it.apiKeyStatus.isConfigured && it.clearKeyInputEventId != null }
            assertNull(cleared.apiKeyStatus.maskedPreview)
            assertEquals("Google Gemini API key cleared.", cleared.keyFeedbackMessage)
            val clearAfterClearEventId = cleared.clearKeyInputEventId!!
            assertTrue(clearAfterClearEventId > clearEventId)
            vm.consumeClearKeyInputEvent(clearAfterClearEventId)
            assertNull(vm.awaitState { it.clearKeyInputEventId == null }.clearKeyInputEventId)
        } finally {
            vm?.cancelAndJoinScope()
            harness.close()
        }
    }

    @Test
    fun clearApiKey_doesNotEmitClearKeyInputEventWhenStoreFails() = runBlocking {
        val harness = createHarness()
        val failingKeyStore = object : ApiKeyStore by harness.apiKeyStore {
            override suspend fun clearApiKey(provider: AiProviderPreset) {
                throw IllegalStateException("Keystore clear failed")
            }
        }
        var vm: SettingsViewModel? = null
        try {
            vm = SettingsViewModel(
                savedStateHandle = SavedStateHandle(),
                apiKeyStore = failingKeyStore,
                userPreferencesStore = harness.userPreferencesStore,
                byokAiClient = harness.restClient,
                aiUsageRepository = harness.usageRepository,
            )
            vm.awaitState { it.isLoaded }

            vm.clearApiKey()
            val errorState = vm.awaitState { it.keyFeedbackIsError }
            assertNull(errorState.clearKeyInputEventId)
        } finally {
            vm?.cancelAndJoinScope()
            harness.close()
        }
    }

    @Test
    fun testConnection_usesUnsavedKeyWithoutPersisting_orFallsBackToStoredKey_andMapsErrors() = runBlocking {
        val observedHeaders = mutableListOf<String?>()
        val harness = createHarness(
            handler = { request ->
                val sentKey = request.headers[ByokGeminiRestClient.API_KEY_HEADER]
                observedHeaders.add(sentKey)
                when (sentKey) {
                    "unsaved-good-key" -> respond(
                        content = """{"candidates":[{"finishReason":"MAX_TOKENS"}]}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )

                    "stored-good-key" -> respond(
                        content = """{"candidates":[{"content":{"parts":[{"text":"ok"}]}}]}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )

                    else -> respond(
                        content = """{"error":{"code":401,"message":"API key invalid"}}""",
                        status = HttpStatusCode.Unauthorized,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                }
            },
        )
        var vm: SettingsViewModel? = null
        try {
            vm = harness.createViewModel()
            vm.awaitState { it.isLoaded }

            // 1. Neither unsaved nor stored key -> immediate error without hitting network
            vm.testConnection(unsavedKeyInput = "")
            val missingErr = vm.awaitState { it.testConnectionState is TestConnectionUiState.Error }
            assertTrue(observedHeaders.isEmpty())
            assertTrue(
                (missingErr.testConnectionState as TestConnectionUiState.Error).message
                    .contains("API key", ignoreCase = true),
            )

            // 2. Non-blank unsaved key is tested directly WITHOUT saving it to ApiKeyStore
            vm.testConnection(unsavedKeyInput = "  unsaved-good-key  ")
            val unsavedSuccess = vm.awaitState { it.testConnectionState is TestConnectionUiState.Success }
            assertEquals("gemini-helium", (unsavedSuccess.testConnectionState as TestConnectionUiState.Success).modelId)
            assertEquals(listOf("unsaved-good-key"), observedHeaders)
            assertFalse(harness.apiKeyStore.hasApiKey())

            // 3. Invalid unsaved key maps HTTP 401 cleanly
            vm.testConnection(unsavedKeyInput = "bad-key")
            val invalidErr = vm.awaitState { it.testConnectionState is TestConnectionUiState.Error }
            assertEquals(
                "API key invalid",
                (invalidErr.testConnectionState as TestConnectionUiState.Error).message,
            )

            // 4. Stored key fallback when unsaved input is blank
            vm.saveApiKey("stored-good-key")
            vm.awaitState { it.apiKeyStatus.isConfigured }
            vm.testConnection(unsavedKeyInput = "")
            val storedSuccess = vm.awaitState { it.testConnectionState is TestConnectionUiState.Success }
            assertEquals("gemini-helium", (storedSuccess.testConnectionState as TestConnectionUiState.Success).modelId)
            assertEquals("stored-good-key", observedHeaders.last())
        } finally {
            vm?.cancelAndJoinScope()
            harness.close()
        }
    }

    @Test
    fun modelSelectionAndSavedStateDrafts_groundingToggle_andLiveUsageCounter() = runBlocking {
        val harness = createHarness()
        val savedStateHandle = SavedStateHandle()
        var vm1: SettingsViewModel? = null
        var vm2: SettingsViewModel? = null
        try {
            vm1 = harness.createViewModel(savedStateHandle = savedStateHandle)
            vm1.awaitState { it.isLoaded && it.aiPreferences.activeModelId == "gemini-helium" }

            // Preset selection
            vm1.selectPresetModel(GeminiModelPreset.GEMINI_3_5_FLASH_LITE)
            val flashLiteState = vm1.awaitState {
                it.aiPreferences.selectedPreset == GeminiModelPreset.GEMINI_3_5_FLASH_LITE
            }
            assertEquals("gemini-3.5-flash-lite", flashLiteState.aiPreferences.activeModelId)
            assertFalse(flashLiteState.isCustomModelOptionSelected)

            // Unapplied custom model draft survives ViewModel recreation via SavedStateHandle
            vm1.selectCustomModelOption()
            vm1.updateCustomModelDraft("gemini-2.5-pro")
            vm1.awaitState {
                it.isCustomModelOptionSelected && it.customModelDraft == "gemini-2.5-pro"
            }
            vm1.cancelAndJoinScope()
            vm1 = null

            vm2 = harness.createViewModel(savedStateHandle = savedStateHandle)
            val restored = vm2.awaitState {
                it.isLoaded && it.isCustomModelOptionSelected && it.customModelDraft == "gemini-2.5-pro"
            }
            assertEquals("gemini-3.5-flash-lite", restored.aiPreferences.activeModelId)

            // Invalid custom model shows validation error without updating store
            vm2.updateCustomModelDraft("../bad-model")
            vm2.applyCustomModel()
            val invalidModelState = vm2.awaitState { it.customModelError != null }
            assertEquals("gemini-3.5-flash-lite", invalidModelState.aiPreferences.activeModelId)

            // Valid custom model updates activeModelId
            vm2.updateCustomModelDraft("gemini-2.5-pro")
            vm2.applyCustomModel()
            val appliedCustomState = vm2.awaitState {
                it.aiPreferences.useCustomModel && it.aiPreferences.activeModelId == "gemini-2.5-pro"
            }
            assertNull(appliedCustomState.customModelError)

            // Google Search grounding toggle
            vm2.setGoogleSearchGroundingEnabled(true)
            val groundedState = vm2.awaitState { it.aiPreferences.googleSearchGroundingEnabled }
            assertTrue(groundedState.aiPreferences.googleSearchGroundingEnabled)

            // Live Cloud BYOK usage counter from ai_usage_logs
            harness.usageRepository.recordUsage(AiSource.CLOUD_BYOK, success = true)
            harness.usageRepository.recordUsage(AiSource.CLOUD_BYOK, success = true)
            harness.usageRepository.recordUsage(AiSource.CLOUD_BYOK, success = false)
            // ON_DEVICE_NANO rows must not inflate CLOUD_BYOK stats
            harness.usageRepository.recordUsage(AiSource.ON_DEVICE_NANO, success = true)

            val usageState = vm2.awaitState { it.cloudByokUsage.totalCount == 3 }
            assertEquals(
                AiUsageSummary(totalCount = 3, successCount = 2, failureCount = 1),
                usageState.cloudByokUsage,
            )
        } finally {
            vm1?.cancelAndJoinScope()
            vm2?.cancelAndJoinScope()
            harness.close()
        }
    }

    @Test
    fun testConnection_doubleTapFiresOnce_saveAndClearCancelInFlight_andSecretsRedactedFromExceptions() = runBlocking {
        val userDb = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        val usageRepo = RoomAiUsageRepository(userDb)
        val prefsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val dataStore = PreferenceDataStoreFactory.create(
            scope = prefsScope,
            produceFile = { File(tempFolder.newFolder(), "settings_race_prefs.preferences_pb") },
        )
        val prefsStore = UserPreferencesStore(dataStore)
        val keyStore = FakeApiKeyStore()

        val entered = Array(5) { CompletableDeferred<Unit>() }
        val gates = Array(5) { CompletableDeferred<ByokTestConnectionResult>() }
        val finished = Array(5) { CompletableDeferred<Unit>() }
        val testCallCount = AtomicInteger(0)

        val controlledClient = object : ByokAiClient {
            override suspend fun estimateMeal(
                config: ByokRequestConfig,
                prompt: String,
                image: EncodedMealImage?,
            ): ByokEstimateResult = error("unused")

            override suspend fun testConnection(
                config: ByokRequestConfig,
            ): ByokTestConnectionResult {
                val idx = (testCallCount.incrementAndGet() - 1).coerceIn(0, entered.lastIndex)
                return try {
                    entered[idx].complete(Unit)
                    gates[idx].await()
                } finally {
                    finished[idx].complete(Unit)
                }
            }
        }

        val vm = SettingsViewModel(
            savedStateHandle = SavedStateHandle(),
            apiKeyStore = keyStore,
            userPreferencesStore = prefsStore,
            byokAiClient = controlledClient,
            aiUsageRepository = usageRepo,
        )
        var vmErr: SettingsViewModel? = null
        var vmFailureRedact: SettingsViewModel? = null

        try {
            vm.awaitState { it.isLoaded }

            // 1. Rapid double-tap synchronously sets Testing before coroutine runs, firing only once
            vm.testConnection(unsavedKeyInput = "double-tap-key-1111")
            vm.testConnection(unsavedKeyInput = "double-tap-key-1111")
            vm.awaitState { it.testConnectionState is TestConnectionUiState.Testing }
            withTimeout(5_000.milliseconds) { entered[0].await() }
            assertEquals(1, testCallCount.get())

            gates[0].complete(ByokTestConnectionResult.Success)
            withTimeout(5_000.milliseconds) { finished[0].await() }
            val successState = vm.awaitState { it.testConnectionState is TestConnectionUiState.Success }
            assertEquals("gemini-helium", (successState.testConnectionState as TestConnectionUiState.Success).modelId)
            assertEquals(1, testCallCount.get())

            // 2. saveApiKey cancels an in-flight testConnection and prevents stale completion from overwriting Idle
            vm.testConnection(unsavedKeyInput = "inflight-key-2222")
            vm.awaitState { it.testConnectionState is TestConnectionUiState.Testing }
            withTimeout(5_000.milliseconds) { entered[1].await() }
            assertEquals(2, testCallCount.get())

            vm.saveApiKey("saved-key-3333")
            withTimeout(5_000.milliseconds) { finished[1].await() }
            gates[1].complete(ByokTestConnectionResult.Success)
            val afterSave = vm.awaitState {
                it.apiKeyStatus.isConfigured && it.keyFeedbackMessage == "Google Gemini API key saved securely."
            }
            assertEquals(TestConnectionUiState.Idle, afterSave.testConnectionState)

            // 3. clearApiKey cancels an in-flight testConnection cleanly
            vm.testConnection(unsavedKeyInput = "")
            vm.awaitState { it.testConnectionState is TestConnectionUiState.Testing }
            withTimeout(5_000.milliseconds) { entered[2].await() }
            assertEquals(3, testCallCount.get())

            vm.clearApiKey()
            withTimeout(5_000.milliseconds) { finished[2].await() }
            gates[2].complete(ByokTestConnectionResult.Success)
            val afterClear = vm.awaitState {
                !it.apiKeyStatus.isConfigured && it.keyFeedbackMessage == "Google Gemini API key cleared."
            }
            assertEquals(TestConnectionUiState.Idle, afterClear.testConnectionState)

            // 4. selectPresetModel cancels an in-flight testConnection cleanly
            vm.testConnection(unsavedKeyInput = "preset-switch-key-4444")
            vm.awaitState { it.testConnectionState is TestConnectionUiState.Testing }
            withTimeout(5_000.milliseconds) { entered[3].await() }
            assertEquals(4, testCallCount.get())

            vm.selectPresetModel(GeminiModelPreset.GEMINI_3_5_FLASH_LITE)
            withTimeout(5_000.milliseconds) { finished[3].await() }
            gates[3].complete(ByokTestConnectionResult.Success)
            val afterPreset = vm.awaitState {
                it.aiPreferences.selectedPreset == GeminiModelPreset.GEMINI_3_5_FLASH_LITE
            }
            assertEquals(TestConnectionUiState.Idle, afterPreset.testConnectionState)

            // 5. applyCustomModel cancels an in-flight testConnection cleanly
            vm.testConnection(unsavedKeyInput = "custom-switch-key-5555")
            vm.awaitState { it.testConnectionState is TestConnectionUiState.Testing }
            withTimeout(5_000.milliseconds) { entered[4].await() }
            assertEquals(5, testCallCount.get())

            vm.updateCustomModelDraft("gemini-2.5-pro")
            vm.applyCustomModel()
            withTimeout(5_000.milliseconds) { finished[4].await() }
            gates[4].complete(ByokTestConnectionResult.Success)
            val afterCustom = vm.awaitState {
                it.aiPreferences.useCustomModel && it.aiPreferences.activeModelId == "gemini-2.5-pro"
            }
            assertEquals(TestConnectionUiState.Idle, afterCustom.testConnectionState)

            // 6. Unexpected exceptions containing raw API keys are redacted
            val throwingKeyStore = object : ApiKeyStore by keyStore {
                override suspend fun saveApiKey(provider: AiProviderPreset, rawKey: String) {
                    throw IllegalStateException("Store failed for key=$rawKey")
                }
            }
            val throwingClient = object : ByokAiClient by controlledClient {
                override suspend fun testConnection(config: ByokRequestConfig): ByokTestConnectionResult {
                    throw IllegalStateException("Transport failed with ${config.apiKey}")
                }
            }
            vmErr = SettingsViewModel(
                savedStateHandle = SavedStateHandle(),
                apiKeyStore = throwingKeyStore,
                userPreferencesStore = prefsStore,
                byokAiClient = throwingClient,
                aiUsageRepository = usageRepo,
            )
            vmErr.awaitState { it.isLoaded }
            vmErr.saveApiKey("secret-save-key-9999")
            val saveErr = vmErr.awaitState { it.keyFeedbackIsError }
            val saveErrMsg = requireNotNull(saveErr.keyFeedbackMessage)
            assertFalse(saveErrMsg.contains("secret-save-key-9999"))
            assertTrue(saveErrMsg.contains("[REDACTED]"))

            vmErr.testConnection(unsavedKeyInput = "secret-test-key-8888")
            val connErr = vmErr.awaitState { it.testConnectionState is TestConnectionUiState.Error }
            val errMsg = (connErr.testConnectionState as TestConnectionUiState.Error).message
            assertFalse(errMsg.contains("secret-test-key-8888"))
            assertTrue(errMsg.contains("[REDACTED]"))

            // 7. Non-exception ByokTestConnectionResult.Failure echoing raw API key is also redacted
            val failingResultClient = object : ByokAiClient by controlledClient {
                override suspend fun testConnection(config: ByokRequestConfig): ByokTestConnectionResult {
                    return ByokTestConnectionResult.Failure(
                        ByokClientError.ServerError(500, "Upstream echoed key=${config.apiKey}"),
                    )
                }
            }
            vmFailureRedact = SettingsViewModel(
                savedStateHandle = SavedStateHandle(),
                apiKeyStore = keyStore,
                userPreferencesStore = prefsStore,
                byokAiClient = failingResultClient,
                aiUsageRepository = usageRepo,
            )
            vmFailureRedact.awaitState { it.isLoaded }
            vmFailureRedact.testConnection(unsavedKeyInput = "secret-failure-key-7777")
            val failureErr = vmFailureRedact.awaitState { it.testConnectionState is TestConnectionUiState.Error }
            val failureMsg = (failureErr.testConnectionState as TestConnectionUiState.Error).message
            assertFalse(failureMsg.contains("secret-failure-key-7777"))
            assertTrue(failureMsg.contains("[REDACTED]"))
        } finally {
            gates.forEach { it.complete(ByokTestConnectionResult.Success) }
            vmFailureRedact?.cancelAndJoinScope()
            vmErr?.cancelAndJoinScope()
            vm.cancelAndJoinScope()
            prefsScope.coroutineContext.job.cancelAndJoin()
            userDb.close()
        }
    }

    @Test
    fun milestone4Settings_routingModeNanoDownloadDualUsageAndVaultStreams() = runBlocking {
        val dbDir = tempFolder.newFolder("settings_m4_db")
        val cacheDir = tempFolder.newFolder("settings_m4_cache")
        val liveDbFile = File(dbDir, "user.db")
        var userDb: UserDatabase? = UserDatabaseHolder.createFileUserDatabaseForTest(liveDbFile.absolutePath)
        fun currentDb(): UserDatabase = userDb ?: UserDatabaseHolder.createFileUserDatabaseForTest(liveDbFile.absolutePath).also { userDb = it }

        val prefsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val dataStore = PreferenceDataStoreFactory.create(
            scope = prefsScope,
            produceFile = { File(tempFolder.newFolder(), "settings_m4_prefs.preferences_pb") },
        )
        val prefsStore = UserPreferencesStore(dataStore)
        val keyStore = FakeApiKeyStore()
        val restClient = ByokGeminiRestClient(
            engine = MockEngine { respond("", HttpStatusCode.OK) },
        )

        val downloadGate = CompletableDeferred<Unit>()
        val fakeGateway = object : NanoPromptGateway {
            var status = NanoFeatureStatus.DOWNLOADABLE
            override suspend fun checkStatus(): NanoFeatureStatus = status
            override fun download(): Flow<NanoDownloadEvent> = flow {
                emit(NanoDownloadEvent.Started(4_096_000L))
                emit(NanoDownloadEvent.Progress(1_024_000L))
                downloadGate.await()
                status = NanoFeatureStatus.AVAILABLE
                emit(NanoDownloadEvent.Completed)
            }
            override suspend fun warmup() = Unit
            override suspend fun supportsStructuredOutput(): Boolean = true
            override suspend fun generateStructuredMeal(prompt: String, image: NanoMealImage?): ParsedMealResult? = null
            override suspend fun generateTextMeal(prompt: String, image: NanoMealImage?): String = ""
            override fun close() = Unit
        }
        val nanoClient = GeminiNanoClient(
            gatewayFactory = { fakeGateway },
            isAppInForeground = { true },
            ioDispatcher = Dispatchers.IO,
        )

        val db = currentDb()
        val usageRepo = RoomAiUsageRepository(db, nowEpochMs = { 1_735_400_000_000L })
        RoomDiaryRepository(db, nowEpochMs = { 1_735_400_000_000L }).logQuickAdd(
            date = LocalDate.of(2026, 12, 28),
            mealSlot = MealSlot.BREAKFAST,
            foodName = "Settings Vault Test Meal",
            kcal = 250.0,
            proteinG = 12.0,
            carbsG = 30.0,
            fatG = 8.0,
        )
        usageRepo.recordUsage(AiSource.CLOUD_BYOK, success = true)
        usageRepo.recordUsage(AiSource.ON_DEVICE_NANO, success = true)
        usageRepo.recordUsage(AiSource.ON_DEVICE_NANO, success = false)

        val backupManager = WalSafeSqliteBackupManager(
            liveDbFileProvider = { liveDbFile },
            cacheDirProvider = { cacheDir },
            databaseProvider = { currentDb() },
            swapLockRunner = { block ->
                block(
                    userDb,
                    {
                        userDb?.close()
                        userDb = null
                    },
                    { currentDb() },
                )
            },
            onDatabaseRestored = {},
            ioDispatcher = Dispatchers.IO,
        )
        val exporter = JsonCsvExporter(
            customFoodDao = db.customFoodDao(),
            catalogFavoriteDao = db.catalogFavoriteDao(),
            foodLogDao = db.foodLogDao(),
            goalDao = db.goalDao(),
            weightDao = db.weightDao(),
            aiUsageLogDao = db.aiUsageLogDao(),
            userPreferencesStore = prefsStore,
        )

        val vm = SettingsViewModel(
            savedStateHandle = SavedStateHandle(),
            apiKeyStore = keyStore,
            userPreferencesStore = prefsStore,
            byokAiClient = restClient,
            aiUsageRepository = usageRepo,
            geminiNanoClient = nanoClient,
            backupManager = backupManager,
            jsonCsvExporter = exporter,
            initialStatusMessage = "Database restored banner",
        )

        try {
            // 1. init triggers refreshStatus() -> Downloadable + initialStatusMessage + dual usage stats
            val ready = vm.awaitState {
                it.nanoAvailabilityState == NanoAvailabilityState.Downloadable &&
                    it.onDeviceNanoUsage.totalCount == 2 &&
                    it.cloudByokUsage.totalCount == 1
            }
            assertEquals("Database restored banner", ready.vaultStatusMessage?.message)
            assertEquals(AiUsageSummary(1, 1, 0), ready.cloudByokUsage)
            assertEquals(AiUsageSummary(2, 1, 1), ready.onDeviceNanoUsage)

            vm.dismissVaultMessage()
            val dismissed = vm.awaitState { it.vaultStatusMessage == null }
            assertNull(dismissed.vaultStatusMessage)

            // 2. Routing mode selection
            vm.setAiRoutingMode(AiRoutingMode.NANO_ONLY)
            val nanoModeState = vm.awaitState { it.aiPreferences.routingMode == AiRoutingMode.NANO_ONLY }
            assertEquals(AiRoutingMode.NANO_ONLY, nanoModeState.aiPreferences.routingMode)

            // 3. Nano download progress -> Available
            vm.startNanoDownload()
            val downloadingState = vm.awaitState {
                it.nanoAvailabilityState == NanoAvailabilityState.Downloading(1_024_000L)
            }
            assertEquals(NanoAvailabilityState.Downloading(1_024_000L), downloadingState.nanoAvailabilityState)
            downloadGate.complete(Unit)
            val availableState = vm.awaitState { it.nanoAvailabilityState == NanoAvailabilityState.Available }
            assertEquals(NanoAvailabilityState.Available, availableState.nanoAvailabilityState)

            // 4. Backup -> JSON/CSV exports -> Restore via stream/writer seams
            val backupOut = ByteArrayOutputStream()
            vm.backupSqliteToStream(backupOut)
            val backupMsg = vm.awaitState {
                !it.isVaultBusy &&
                    it.vaultStatusMessage?.message?.contains("backed up", ignoreCase = true) == true
            }
            assertFalse(backupMsg.vaultStatusMessage!!.isError)
            assertTrue(backupOut.size() >= 100)

            val jsonOut = ByteArrayOutputStream()
            vm.exportJsonToStream(jsonOut)
            val jsonMsg = vm.awaitState {
                !it.isVaultBusy &&
                    it.vaultStatusMessage?.message?.contains("JSON", ignoreCase = true) == true
            }
            assertFalse(jsonMsg.vaultStatusMessage!!.isError)
            assertTrue(jsonOut.toString(Charsets.UTF_8.name()).contains("Settings Vault Test Meal"))

            val diaryWriter = StringWriter()
            vm.exportDiaryCsvToWriter(diaryWriter)
            val diaryMsg = vm.awaitState {
                !it.isVaultBusy &&
                    it.vaultStatusMessage?.message?.contains("Diary CSV", ignoreCase = true) == true
            }
            assertFalse(diaryMsg.vaultStatusMessage!!.isError)
            assertTrue(diaryWriter.toString().contains("Settings Vault Test Meal"))

            val weightWriter = StringWriter()
            vm.exportWeightCsvToWriter(weightWriter)
            val weightMsg = vm.awaitState {
                !it.isVaultBusy &&
                    it.vaultStatusMessage?.message?.contains("Weight CSV", ignoreCase = true) == true
            }
            assertFalse(weightMsg.vaultStatusMessage!!.isError)
            assertTrue(weightWriter.toString().startsWith("date_iso,weight_kg,updated_at\r\n"))

            // 5. isVaultBusy double-tap guard (runs before restore closes exporter's initial DB handle)
            val firstWriteStarted = CompletableDeferred<Unit>()
            val releaseWrite = CountDownLatch(1)
            val backingFirst = ByteArrayOutputStream()
            val blockingFirst = object : FilterOutputStream(backingFirst) {
                override fun write(b: ByteArray, off: Int, len: Int) {
                    firstWriteStarted.complete(Unit)
                    check(releaseWrite.await(5, TimeUnit.SECONDS)) { "Timed out waiting to release export" }
                    super.write(b, off, len)
                }
            }
            val secondOut = ByteArrayOutputStream()
            vm.exportJsonToStream(blockingFirst)
            withTimeout(5_000.milliseconds) { firstWriteStarted.await() }
            assertTrue(vm.awaitState { it.isVaultBusy }.isVaultBusy)
            vm.exportJsonToStream(secondOut)
            releaseWrite.countDown()
            vm.awaitState { !it.isVaultBusy && it.vaultStatusMessage?.message?.contains("JSON") == true }
            assertTrue(backingFirst.size() > 0)
            assertEquals(0, secondOut.size())

            // 6. Vault Failure / exception branches on exporter & backup manager (isError == true)
            val throwingOut = object : java.io.OutputStream() {
                override fun write(b: Int) {
                    throw java.io.IOException("disk full")
                }
            }
            val throwingWriter = object : Writer() {
                override fun write(cbuf: CharArray, off: Int, len: Int) {
                    throw java.io.IOException("writer failed")
                }
                override fun flush() = Unit
                override fun close() = Unit
            }

            vm.dismissVaultMessage()
            vm.awaitState { it.vaultStatusMessage == null }
            vm.exportJsonToStream(throwingOut)
            assertTrue(vm.awaitState { !it.isVaultBusy && it.vaultStatusMessage != null }.vaultStatusMessage!!.isError)

            vm.dismissVaultMessage()
            vm.awaitState { it.vaultStatusMessage == null }
            vm.exportDiaryCsvToWriter(throwingWriter)
            assertTrue(vm.awaitState { !it.isVaultBusy && it.vaultStatusMessage != null }.vaultStatusMessage!!.isError)

            vm.dismissVaultMessage()
            vm.awaitState { it.vaultStatusMessage == null }
            vm.exportWeightCsvToWriter(throwingWriter)
            assertTrue(vm.awaitState { !it.isVaultBusy && it.vaultStatusMessage != null }.vaultStatusMessage!!.isError)

            vm.dismissVaultMessage()
            vm.awaitState { it.vaultStatusMessage == null }
            vm.backupSqliteToStream(throwingOut)
            assertTrue(vm.awaitState { !it.isVaultBusy && it.vaultStatusMessage != null }.vaultStatusMessage!!.isError)

            // Mutate DB after backup so restore proves actual pre-backup content comes back
            val mealDate = LocalDate.of(2026, 12, 28)
            RoomDiaryRepository(currentDb(), nowEpochMs = { 1_735_400_000_001L }).logQuickAdd(
                date = mealDate,
                mealSlot = MealSlot.DINNER,
                foodName = "Post-Backup Meal To Overwrite",
                kcal = 999.0,
                proteinG = 50.0,
                carbsG = 80.0,
                fatG = 40.0,
            )

            vm.restoreSqliteFromStream(ByteArrayInputStream(backupOut.toByteArray()))
            val restoreMsg = vm.awaitState {
                !it.isVaultBusy &&
                    it.vaultStatusMessage?.message?.contains("restored", ignoreCase = true) == true
            }
            assertFalse(restoreMsg.vaultStatusMessage!!.isError)
            val restoredLogs = RoomDiaryRepository(currentDb()).observeLogsForDate(mealDate.toString()).first()
            assertEquals(listOf("Settings Vault Test Meal"), restoredLogs.map { it.foodName })

            vm.dismissVaultMessage()
            vm.awaitState { it.vaultStatusMessage == null }
            vm.restoreSqliteFromStream(ByteArrayInputStream("not-a-sqlite-db".toByteArray()))
            val corruptRestore = vm.awaitState { !it.isVaultBusy && it.vaultStatusMessage != null }
            assertTrue(corruptRestore.vaultStatusMessage!!.isError)
        } finally {
            vm.cancelAndJoinScope()
            nanoClient.close()
            restClient.close()
            prefsScope.coroutineContext.job.cancelAndJoin()
            userDb?.close()
        }
    }

    @Test
    fun vaultActions_withNullManagerOrExporter_emitUnavailableErrors() = runBlocking {
        val harness = createHarness()
        var vm: SettingsViewModel? = null
        try {
            vm = SettingsViewModel(
                savedStateHandle = SavedStateHandle(),
                apiKeyStore = harness.apiKeyStore,
                userPreferencesStore = harness.userPreferencesStore,
                byokAiClient = harness.restClient,
                aiUsageRepository = harness.usageRepository,
                backupManager = null,
                jsonCsvExporter = null,
            )
            vm.awaitState { it.isLoaded }

            vm.backupSqliteToStream(ByteArrayOutputStream())
            val backupErr = vm.awaitState { it.vaultStatusMessage != null }.vaultStatusMessage!!
            assertTrue(backupErr.isError)
            assertTrue(backupErr.message.contains("unavailable", ignoreCase = true))

            vm.dismissVaultMessage()
            vm.awaitState { it.vaultStatusMessage == null }
            vm.restoreSqliteFromStream(ByteArrayInputStream(byteArrayOf()))
            val restoreErr = vm.awaitState { it.vaultStatusMessage != null }.vaultStatusMessage!!
            assertTrue(restoreErr.isError)
            assertTrue(restoreErr.message.contains("unavailable", ignoreCase = true))

            vm.dismissVaultMessage()
            vm.awaitState { it.vaultStatusMessage == null }
            vm.exportJsonToStream(ByteArrayOutputStream())
            val jsonErr = vm.awaitState { it.vaultStatusMessage != null }.vaultStatusMessage!!
            assertTrue(jsonErr.isError)
            assertTrue(jsonErr.message.contains("unavailable", ignoreCase = true))

            vm.dismissVaultMessage()
            vm.awaitState { it.vaultStatusMessage == null }
            vm.exportDiaryCsvToWriter(StringWriter())
            val diaryErr = vm.awaitState { it.vaultStatusMessage != null }.vaultStatusMessage!!
            assertTrue(diaryErr.isError)
            assertTrue(diaryErr.message.contains("unavailable", ignoreCase = true))

            vm.dismissVaultMessage()
            vm.awaitState { it.vaultStatusMessage == null }
            vm.exportWeightCsvToWriter(StringWriter())
            val weightErr = vm.awaitState { it.vaultStatusMessage != null }.vaultStatusMessage!!
            assertTrue(weightErr.isError)
            assertTrue(weightErr.message.contains("unavailable", ignoreCase = true))
        } finally {
            vm?.cancelAndJoinScope()
            harness.close()
        }
    }

    @Test
    fun firstLoadedEmission_atomicallyHydratesPersistedGoalKeyPreferencesAndCustomModelWithoutShift() = runBlocking {
        val harness = createHarness()
        val goalRepo = RoomGoalRepository(harness.userDatabase)
        val today = LocalDate.of(2026, 12, 28)
        var vm: SettingsViewModel? = null
        try {
            // Seed persisted state BEFORE creating SettingsViewModel (simulating re-entering Settings)
            harness.apiKeyStore.saveApiKey("AIzaPersistedKey1234")
            harness.userPreferencesStore.setAiRoutingMode(AiRoutingMode.BYOK_ONLY)
            harness.userPreferencesStore.setCustomModel("gemini-2.5-pro")
            harness.userPreferencesStore.setGoogleSearchGroundingEnabled(true)
            harness.userPreferencesStore.setThemeMode(ThemeMode.DARK)
            harness.userPreferencesStore.setColorPalette(AppColorPalette.COASTAL_SLATE)
            harness.usageRepository.recordUsage(AiSource.CLOUD_BYOK, success = true)
            val plan = (CalculateGoalPlanUseCase()(
                GoalCalculationInput.ManualGoalInput(
                    kcalTarget = 2100,
                    goalDirection = GoalDirection.LOSE,
                    effectiveDate = today,
                ),
            ) as GoalCalculationResult.Success).plan
            goalRepo.saveGoalPlan(plan)

            vm = SettingsViewModel(
                savedStateHandle = SavedStateHandle(),
                apiKeyStore = harness.apiKeyStore,
                userPreferencesStore = harness.userPreferencesStore,
                byokAiClient = harness.restClient,
                aiUsageRepository = harness.usageRepository,
                goalRepository = goalRepo,
                todayProvider = { today },
            )

            // The very first isLoaded == true emission must already contain every persisted field
            // so the screen never flashes empty/default cards and jumps layout afterward.
            val firstLoaded = vm.awaitState { it.isLoaded }
            assertTrue(firstLoaded.isLoaded)
            assertEquals(2100, firstLoaded.activeGoal?.kcalTarget)
            assertTrue(firstLoaded.apiKeyStatus.isConfigured)
            assertEquals("••••1234", firstLoaded.apiKeyStatus.maskedPreview)
            assertEquals(AiRoutingMode.BYOK_ONLY, firstLoaded.aiPreferences.routingMode)
            assertTrue(firstLoaded.aiPreferences.useCustomModel)
            assertTrue(firstLoaded.aiPreferences.googleSearchGroundingEnabled)
            assertTrue(firstLoaded.isCustomModelOptionSelected)
            assertEquals("gemini-2.5-pro", firstLoaded.customModelDraft)
            assertEquals(1, firstLoaded.cloudByokUsage.totalCount)
            assertEquals(
                ThemePreferences(mode = ThemeMode.DARK, palette = AppColorPalette.COASTAL_SLATE),
                firstLoaded.themePreferences,
            )

            // Updating theme mode and palette persists and immediately updates uiState
            vm.setThemeMode(ThemeMode.LIGHT)
            vm.setColorPalette(AppColorPalette.BOTANICAL_SAGE)
            val afterThemeChange = vm.awaitState {
                it.themePreferences == ThemePreferences(
                    mode = ThemeMode.LIGHT,
                    palette = AppColorPalette.BOTANICAL_SAGE,
                )
            }
            assertEquals(ThemeMode.LIGHT, afterThemeChange.themePreferences.mode)
            assertEquals(AppColorPalette.BOTANICAL_SAGE, afterThemeChange.themePreferences.palette)

            // Applying custom model directly from hydrated state without editing draft succeeds cleanly
            vm.applyCustomModel()
            val afterApply = vm.awaitState {
                it.isLoaded && it.customModelError == null && it.aiPreferences.activeModelId == "gemini-2.5-pro"
            }
            assertNull(afterApply.customModelError)
        } finally {
            vm?.cancelAndJoinScope()
            harness.close()
        }
    }

    @Test
    fun nanoStatusChecks_areGatedOutInDisabledAndByokOnlyModes_andRunWhenSwitchingToNanoModes() = runBlocking {
        suspend fun verifyGatedUntil(targetMode: AiRoutingMode) {
            val harness = createHarness()
            val recordedModes = Collections.synchronizedList(mutableListOf<AiRoutingMode>())
            val checkStatusCalled = CompletableDeferred<Unit>()
            val downloadCalls = AtomicInteger(0)
            val recordingGateway = object : NanoPromptGateway {
                override suspend fun checkStatus(): NanoFeatureStatus {
                    recordedModes.add(harness.userPreferencesStore.getAiPreferences().routingMode)
                    checkStatusCalled.complete(Unit)
                    return NanoFeatureStatus.AVAILABLE
                }
                override fun download(): Flow<NanoDownloadEvent> = flow {
                    downloadCalls.incrementAndGet()
                    emit(NanoDownloadEvent.Completed)
                }
                override suspend fun warmup() = Unit
                override suspend fun supportsStructuredOutput(): Boolean = true
                override suspend fun generateStructuredMeal(prompt: String, image: NanoMealImage?): ParsedMealResult? = null
                override suspend fun generateTextMeal(prompt: String, image: NanoMealImage?): String = ""
                override fun close() = Unit
            }
            val nanoClient = GeminiNanoClient(
                gatewayFactory = { recordingGateway },
                isAppInForeground = { true },
                ioDispatcher = Dispatchers.IO,
            )
            var vm: SettingsViewModel? = null
            try {
                harness.userPreferencesStore.setAiRoutingMode(AiRoutingMode.DISABLED)
                vm = SettingsViewModel(
                    savedStateHandle = SavedStateHandle(),
                    apiKeyStore = harness.apiKeyStore,
                    userPreferencesStore = harness.userPreferencesStore,
                    byokAiClient = harness.restClient,
                    aiUsageRepository = harness.usageRepository,
                    geminiNanoClient = nanoClient,
                )
                vm.awaitState { it.isLoaded && it.aiPreferences.routingMode == AiRoutingMode.DISABLED }
                vm.refreshNanoStatus()
                vm.startNanoDownload()

                vm.setAiRoutingMode(AiRoutingMode.BYOK_ONLY)
                vm.awaitState { it.isLoaded && it.aiPreferences.routingMode == AiRoutingMode.BYOK_ONLY }
                vm.refreshNanoStatus()
                vm.startNanoDownload()

                vm.setAiRoutingMode(targetMode)
                vm.awaitState {
                    it.isLoaded &&
                        it.aiPreferences.routingMode == targetMode &&
                        it.nanoAvailabilityState == NanoAvailabilityState.Available
                }
                withTimeout(5_000.milliseconds) { checkStatusCalled.await() }
                assertEquals(listOf(targetMode), recordedModes.toList())
                assertEquals(0, downloadCalls.get())
            } finally {
                vm?.cancelAndJoinScope()
                nanoClient.close()
                harness.close()
            }
        }

        verifyGatedUntil(AiRoutingMode.AUTO)
        verifyGatedUntil(AiRoutingMode.NANO_ONLY)
    }

    @Test
    fun providerPresetSwitching_updatesProtocolBaseUrlLocalHttp_clearsDraftsAndEmitsClearEvent() = runBlocking {
        val harness = createHarness()
        val savedStateHandle = SavedStateHandle()
        var vm: SettingsViewModel? = null
        try {
            vm = harness.createViewModel(savedStateHandle = savedStateHandle)
            vm.awaitState { it.isLoaded && it.aiPreferences.providerPreset == AiProviderPreset.GEMINI }

            // Seed custom model draft + error before switching presets
            vm.selectCustomModelOption()
            vm.updateCustomModelDraft("../bad-draft")
            vm.applyCustomModel()
            vm.awaitState { it.customModelError != null && it.isCustomModelOptionSelected }

            var lastClearId = vm.uiState.value.clearKeyInputEventId ?: 0L

            // Switch through all 7 presets and verify protocol, base URL, local HTTP flag, draft wipe, and clear event
            val expectedPresets = listOf(
                Triple(AiProviderPreset.OPENAI, AiProviderProtocol.OPENAI_COMPATIBLE, "https://api.openai.com/v1"),
                Triple(AiProviderPreset.ANTHROPIC, AiProviderProtocol.ANTHROPIC, "https://api.anthropic.com"),
                Triple(AiProviderPreset.OPENROUTER, AiProviderProtocol.OPENAI_COMPATIBLE, "https://openrouter.ai/api/v1"),
                Triple(AiProviderPreset.GROQ, AiProviderProtocol.OPENAI_COMPATIBLE, "https://api.groq.com/openai/v1"),
                Triple(AiProviderPreset.OLLAMA_LOCAL, AiProviderProtocol.OPENAI_COMPATIBLE, "http://127.0.0.1:11434/v1"),
                Triple(AiProviderPreset.CUSTOM, AiProviderProtocol.OPENAI_COMPATIBLE, ""),
                Triple(AiProviderPreset.GEMINI, AiProviderProtocol.GEMINI, "https://generativelanguage.googleapis.com"),
            )

            for ((preset, expectedProtocol, expectedBaseUrl) in expectedPresets) {
                vm.selectProviderPreset(preset)
                val state = vm.awaitState {
                    it.aiPreferences.providerPreset == preset &&
                        (it.clearKeyInputEventId ?: 0L) > lastClearId
                }
                lastClearId = state.clearKeyInputEventId!!
                assertEquals(expectedProtocol, state.aiPreferences.effectiveProtocol)
                assertEquals(expectedBaseUrl, state.aiPreferences.effectiveBaseUrl)
                assertEquals(expectedBaseUrl, state.endpointUrlDraft)
                assertEquals(preset.supportsLocalHttp && preset == AiProviderPreset.OLLAMA_LOCAL, state.allowLocalHttpDraft)
                assertEquals(preset.requiresApiKey, state.aiPreferences.requiresApiKey)
                assertFalse(state.isCustomModelOptionSelected)
                assertEquals("", state.customModelDraft)
                assertNull(state.customModelError)
                assertNull(state.endpointUrlError)
                assertNull(savedStateHandle.get<String>(SettingsViewModel.KEY_CUSTOM_MODEL_DRAFT))
                assertNull(savedStateHandle.get<Boolean>(SettingsViewModel.KEY_IS_CUSTOM_SELECTED_DRAFT))
            }
        } finally {
            vm?.cancelAndJoinScope()
            harness.close()
        }
    }

    @Test
    fun providerScopedKeys_saveClearAndObservePerPreset() = runBlocking {
        val harness = createHarness()
        var vm: SettingsViewModel? = null
        try {
            vm = harness.createViewModel()
            vm.awaitState { it.isLoaded }

            // Save Gemini key
            vm.saveApiKey("AIzaGeminiKey1111")
            val geminiSaved = vm.awaitState { it.apiKeyStatus.isConfigured }
            assertEquals("••••1111", geminiSaved.apiKeyStatus.maskedPreview)

            // Switch to OpenAI -> status is unconfigured for OpenAI
            vm.selectProviderPreset(AiProviderPreset.OPENAI)
            val openAiEmpty = vm.awaitState {
                it.aiPreferences.providerPreset == AiProviderPreset.OPENAI &&
                    !it.apiKeyStatus.isConfigured
            }
            assertNull(openAiEmpty.apiKeyStatus.maskedPreview)

            // Save OpenAI key -> status shows OpenAI key while Gemini stays intact
            vm.saveApiKey("sk-openai-key-2222")
            val openAiSaved = vm.awaitState { it.apiKeyStatus.isConfigured }
            assertEquals("••••2222", openAiSaved.apiKeyStatus.maskedPreview)
            assertEquals("AIzaGeminiKey1111", harness.apiKeyStore.getApiKey(AiProviderPreset.GEMINI))

            // Switch to Anthropic -> unconfigured, save Anthropic key
            vm.selectProviderPreset(AiProviderPreset.ANTHROPIC)
            vm.awaitState {
                it.aiPreferences.providerPreset == AiProviderPreset.ANTHROPIC &&
                    !it.apiKeyStatus.isConfigured
            }
            vm.saveApiKey("sk-ant-key-3333")
            val anthropicSaved = vm.awaitState { it.apiKeyStatus.isConfigured }
            assertEquals("••••3333", anthropicSaved.apiKeyStatus.maskedPreview)

            // Clear Anthropic key -> Gemini and OpenAI keys remain untouched
            vm.clearApiKey()
            val anthropicCleared = vm.awaitState { !it.apiKeyStatus.isConfigured }
            assertEquals("Anthropic Claude API key cleared.", anthropicCleared.keyFeedbackMessage)
            assertEquals("AIzaGeminiKey1111", harness.apiKeyStore.getApiKey(AiProviderPreset.GEMINI))
            assertEquals("sk-openai-key-2222", harness.apiKeyStore.getApiKey(AiProviderPreset.OPENAI))
            assertNull(harness.apiKeyStore.getApiKey(AiProviderPreset.ANTHROPIC))

            // Switching back to Gemini restores Gemini's masked preview
            vm.selectProviderPreset(AiProviderPreset.GEMINI)
            val backToGemini = vm.awaitState {
                it.aiPreferences.providerPreset == AiProviderPreset.GEMINI &&
                    it.apiKeyStatus.isConfigured
            }
            assertEquals("••••1111", backToGemini.apiKeyStatus.maskedPreview)
        } finally {
            vm?.cancelAndJoinScope()
            harness.close()
        }
    }

    @Test
    fun keylessTestConnection_forOllamaAndCustom_andEndpointValidationWithAllowLocalHttp() = runBlocking {
        val recordedConfigs = mutableListOf<ByokRequestConfig>()
        val recordingClient = object : ByokAiClient {
            override suspend fun estimateMeal(
                config: ByokRequestConfig,
                prompt: String,
                image: EncodedMealImage?,
            ): ByokEstimateResult = error("unused")

            override suspend fun testConnection(config: ByokRequestConfig): ByokTestConnectionResult {
                recordedConfigs.add(config)
                return ByokTestConnectionResult.Success
            }
        }
        val harness = createHarness()
        var vm: SettingsViewModel? = null
        try {
            vm = harness.createViewModel(byokAiClient = recordingClient)
            vm.awaitState { it.isLoaded }

            // 1. Ollama allows keyless testConnection out of the box
            vm.selectProviderPreset(AiProviderPreset.OLLAMA_LOCAL)
            vm.awaitState { it.aiPreferences.providerPreset == AiProviderPreset.OLLAMA_LOCAL }
            vm.testConnection(unsavedKeyInput = "")
            val ollamaSuccess = vm.awaitState { it.testConnectionState is TestConnectionUiState.Success }
            assertEquals("qwen2.5:7b", (ollamaSuccess.testConnectionState as TestConnectionUiState.Success).modelId)
            assertEquals(1, recordedConfigs.size)
            assertFalse(recordedConfigs.last().requiresApiKey)
            assertEquals("", recordedConfigs.last().apiKey)
            assertTrue(recordedConfigs.last().allowLocalHttp)
            assertEquals("http://127.0.0.1:11434/v1", recordedConfigs.last().baseUrl)

            // 2. Switch to CUSTOM: empty URL fails testConnection without hitting network
            vm.selectProviderPreset(AiProviderPreset.CUSTOM)
            vm.awaitState { it.aiPreferences.providerPreset == AiProviderPreset.CUSTOM }
            vm.testConnection(unsavedKeyInput = "")
            val emptyUrlErr = vm.awaitState { it.testConnectionState is TestConnectionUiState.Error }
            assertTrue(
                (emptyUrlErr.testConnectionState as TestConnectionUiState.Error).message
                    .contains("blank", ignoreCase = true),
            )
            assertEquals(1, recordedConfigs.size)

            // 3. Remote http:// URL rejected by applyEndpointUrl() even if Allow local HTTP is enabled
            vm.setAllowLocalHttp(true)
            vm.awaitState { it.allowLocalHttpDraft }
            vm.updateEndpointUrlDraft("http://api.example.com/v1")
            vm.applyEndpointUrl()
            val remoteHttpErr = vm.awaitState { it.endpointUrlError != null }
            assertTrue(remoteHttpErr.endpointUrlError!!.contains("https://", ignoreCase = true))
            assertEquals("", remoteHttpErr.aiPreferences.effectiveBaseUrl)

            // 4. Local http:// rejected when Allow local HTTP is false, then accepted when enabled
            vm.setAllowLocalHttp(false)
            vm.awaitState { !it.allowLocalHttpDraft }
            vm.updateEndpointUrlDraft("http://192.168.1.42:8080/v1/")
            vm.applyEndpointUrl()
            val blockedLocalErr = vm.awaitState { it.endpointUrlError != null }
            assertTrue(blockedLocalErr.endpointUrlError!!.contains("Allow local HTTP", ignoreCase = true))

            vm.setAllowLocalHttp(true)
            vm.awaitState { it.allowLocalHttpDraft && it.endpointUrlError == null }
            vm.applyEndpointUrl()
            val savedCustomUrl = vm.awaitState {
                it.endpointUrlError == null &&
                    it.aiPreferences.effectiveBaseUrl == "http://192.168.1.42:8080/v1"
            }
            assertEquals("http://192.168.1.42:8080/v1", savedCustomUrl.endpointUrlDraft)

            // 5. Custom protocol switching + model ID + keyless testConnection
            vm.setCustomProtocol(AiProviderProtocol.ANTHROPIC)
            vm.awaitState { it.aiPreferences.effectiveProtocol == AiProviderProtocol.ANTHROPIC }
            vm.updateCustomModelDraft("claude-sonnet-4-5")
            vm.applyCustomModel()
            vm.awaitState { it.aiPreferences.activeModelId == "claude-sonnet-4-5" }

            vm.testConnection(unsavedKeyInput = "")
            val customSuccess = vm.awaitState { it.testConnectionState is TestConnectionUiState.Success }
            assertEquals("claude-sonnet-4-5", (customSuccess.testConnectionState as TestConnectionUiState.Success).modelId)
            assertEquals(2, recordedConfigs.size)
            assertEquals(AiProviderProtocol.ANTHROPIC, recordedConfigs.last().protocol)
            assertEquals("http://192.168.1.42:8080/v1", recordedConfigs.last().baseUrl)
            assertFalse(recordedConfigs.last().requiresApiKey)

            // 6. Switching to a protocol that rejects '/' or ':' (GEMINI) clears incompatible custom model selection
            vm.updateCustomModelDraft("org/model:tag")
            vm.applyCustomModel()
            vm.awaitState { it.aiPreferences.useCustomModel && it.aiPreferences.activeModelId == "org/model:tag" }
            vm.setCustomProtocol(AiProviderProtocol.GEMINI)
            val geminiProtocolState = vm.awaitState {
                it.aiPreferences.effectiveProtocol == AiProviderProtocol.GEMINI
            }
            assertFalse(geminiProtocolState.aiPreferences.useCustomModel)
        } finally {
            vm?.cancelAndJoinScope()
            harness.close()
        }
    }

    @Test
    fun fossBuild_normalizesRoutingModes_ignoresNanoOnly_andSkipsNanoRefreshAndDownload() = runBlocking {
        val harness = createHarness()
        val checkStatusCalls = AtomicInteger(0)
        val downloadCalls = AtomicInteger(0)
        val gateway = object : NanoPromptGateway {
            override suspend fun checkStatus(): NanoFeatureStatus {
                checkStatusCalls.incrementAndGet()
                return NanoFeatureStatus.AVAILABLE
            }
            override fun download(): Flow<NanoDownloadEvent> = flow {
                downloadCalls.incrementAndGet()
                emit(NanoDownloadEvent.Completed)
            }
            override suspend fun warmup() = Unit
            override suspend fun supportsStructuredOutput(): Boolean = false
            override suspend fun generateStructuredMeal(prompt: String, image: NanoMealImage?): ParsedMealResult? = null
            override suspend fun generateTextMeal(prompt: String, image: NanoMealImage?): String = ""
            override fun close() = Unit
        }
        val nanoClient = GeminiNanoClient(
            gatewayFactory = { gateway },
            isAppInForeground = { true },
            ioDispatcher = Dispatchers.IO,
        )
        var vm: SettingsViewModel? = null
        try {
            // Seed NANO_ONLY in DataStore before opening Settings in FOSS flavor
            harness.userPreferencesStore.setAiRoutingMode(AiRoutingMode.NANO_ONLY)

            vm = harness.createViewModel(
                geminiNanoClient = nanoClient,
                onDeviceNanoSupported = false,
            )
            val initialFoss = vm.awaitState { it.isLoaded }
            assertFalse(initialFoss.onDeviceNanoSupported)
            assertEquals(AiRoutingMode.NANO_ONLY, initialFoss.aiPreferences.routingMode)
            assertEquals(AiRoutingMode.DISABLED, initialFoss.effectiveRoutingMode)

            // Stored AUTO normalizes to BYOK_ONLY in FOSS without mutating stored mode
            vm.setAiRoutingMode(AiRoutingMode.AUTO)
            val autoNormalized = vm.awaitState { it.aiPreferences.routingMode == AiRoutingMode.AUTO }
            assertEquals(AiRoutingMode.BYOK_ONLY, autoNormalized.effectiveRoutingMode)

            // setAiRoutingMode(NANO_ONLY) is ignored in FOSS
            vm.setAiRoutingMode(AiRoutingMode.NANO_ONLY)
            vm.refreshNanoStatus()
            vm.startNanoDownload()
            val afterIgnored = vm.awaitState { it.isLoaded }
            assertEquals(AiRoutingMode.AUTO, afterIgnored.aiPreferences.routingMode)
            assertEquals(AiRoutingMode.BYOK_ONLY, afterIgnored.effectiveRoutingMode)
            assertEquals(0, checkStatusCalls.get())
            assertEquals(0, downloadCalls.get())
        } finally {
            vm?.cancelAndJoinScope()
            nanoClient.close()
            harness.close()
        }
    }

    @Test
    fun groundingToggle_isGatedToGeminiProtocolOnly() = runBlocking {
        val harness = createHarness()
        var vm: SettingsViewModel? = null
        try {
            vm = harness.createViewModel()
            vm.awaitState { it.isLoaded }

            vm.setGoogleSearchGroundingEnabled(true)
            val geminiGrounded = vm.awaitState { it.aiPreferences.googleSearchGroundingEnabled }
            assertTrue(geminiGrounded.aiPreferences.effectiveGoogleSearchGroundingEnabled)

            for (nonGeminiPreset in listOf(
                AiProviderPreset.OPENAI,
                AiProviderPreset.ANTHROPIC,
                AiProviderPreset.OPENROUTER,
                AiProviderPreset.GROQ,
                AiProviderPreset.OLLAMA_LOCAL,
                AiProviderPreset.CUSTOM,
            )) {
                vm.selectProviderPreset(nonGeminiPreset)
                val state = vm.awaitState { it.aiPreferences.providerPreset == nonGeminiPreset }
                assertFalse(
                    "Grounding must be effectively disabled for $nonGeminiPreset",
                    state.aiPreferences.effectiveGoogleSearchGroundingEnabled,
                )
            }

            // CUSTOM + GEMINI protocol re-enables grounding when stored flag is true
            vm.setCustomProtocol(AiProviderProtocol.GEMINI)
            val customGemini = vm.awaitState {
                it.aiPreferences.effectiveProtocol == AiProviderProtocol.GEMINI
            }
            assertTrue(customGemini.aiPreferences.effectiveGoogleSearchGroundingEnabled)
        } finally {
            vm?.cancelAndJoinScope()
            harness.close()
        }
    }

    @Test
    fun barcodeAndOcrSettings_toggleOnlineLookup_ocrPackLifecycle_andClearUnlinkedCache() = runBlocking {
        val harness = createHarness()
        val barcodeRepo = RoomBarcodeRepository(harness.userDatabase, nowEpochMs = { 1_735_500_000_000L })
        val tessDir = tempFolder.newFolder("settings_tess")
        var activeDownloadGate: CompletableDeferred<Unit>? = null
        val ocrStateFlow = MutableStateFlow<OcrModelState>(OcrModelState.NotDownloaded)
        val cancelCalls = AtomicInteger(0)
        val deleteCalls = AtomicInteger(0)
        val fakeModelManager = object : OcrModelManager {
            override val state: StateFlow<OcrModelState> = ocrStateFlow

            override suspend fun downloadModelPack() {
                ocrStateFlow.value = OcrModelState.Downloading(
                    progressFraction = 0.5f,
                    bytesRead = 6_362_044L,
                    totalBytes = 12_724_089L,
                )
                activeDownloadGate?.await()
                if (ocrStateFlow.value is OcrModelState.Downloading) {
                    ocrStateFlow.value = OcrModelState.Ready(12_724_089L)
                }
            }

            override fun cancelDownload() {
                cancelCalls.incrementAndGet()
                ocrStateFlow.value = OcrModelState.NotDownloaded
                activeDownloadGate?.complete(Unit)
            }

            override suspend fun deleteModelPack() {
                deleteCalls.incrementAndGet()
                ocrStateFlow.value = OcrModelState.NotDownloaded
            }

            override fun getInstalledModelFiles(): OcrModelFiles? =
                if (ocrStateFlow.value is OcrModelState.Ready) {
                    OcrModelFiles(File(tessDir, "det.onnx"), File(tessDir, "rec.onnx"))
                } else {
                    null
                }

            override fun refreshState() = Unit
        }

        var vm1: SettingsViewModel? = null
        var vm2: SettingsViewModel? = null
        try {
            // Seed 2 unlinked products + 1 linked product before launching ViewModel
            barcodeRepo.cacheProduct(
                BarcodeProduct(
                    barcode = "3017620422003",
                    name = "Unlinked Spread",
                    kcalPer100g = 539.0,
                    proteinPer100g = 6.3,
                    carbsPer100g = 57.5,
                    fatPer100g = 30.9,
                    source = BarcodeProductSource.OPEN_FOOD_FACTS,
                ),
            )
            barcodeRepo.cacheProduct(
                BarcodeProduct(
                    barcode = "4006381333931",
                    name = "Unlinked Snack",
                    kcalPer100g = 350.0,
                    proteinPer100g = 8.0,
                    carbsPer100g = 60.0,
                    fatPer100g = 9.0,
                    source = BarcodeProductSource.USER_MANUAL,
                ),
            )
            barcodeRepo.saveAsCustomFoodAndLink(
                BarcodeProduct(
                    barcode = "5901234123457",
                    name = "Linked Oats",
                    kcalPer100g = 380.0,
                    proteinPer100g = 13.0,
                    carbsPer100g = 67.0,
                    fatPer100g = 7.0,
                    source = BarcodeProductSource.LABEL_OCR,
                ),
            )

            vm1 = harness.createViewModel(
                barcodeRepository = barcodeRepo,
                ocrModelManager = fakeModelManager,
            )
            val initial = vm1.awaitState { it.isLoaded }
            assertTrue(initial.barcodeOnlineLookupEnabled)
            assertEquals(OcrModelState.NotDownloaded, initial.ocrModelState)
            assertEquals(3, initial.cachedBarcodeCount)
            assertNull(initial.barcodeCacheMessage)

            // 1. Toggle online lookup off -> persists across ViewModel recreation, then toggle back on
            vm1.setBarcodeOnlineLookupEnabled(false)
            vm1.awaitState { !it.barcodeOnlineLookupEnabled }
            vm1.cancelAndJoinScope()
            vm1 = null

            vm2 = harness.createViewModel(
                barcodeRepository = barcodeRepo,
                ocrModelManager = fakeModelManager,
            )
            val reloaded = vm2.awaitState { it.isLoaded }
            assertFalse(reloaded.barcodeOnlineLookupEnabled)
            vm2.setBarcodeOnlineLookupEnabled(true)
            vm2.awaitState { it.barcodeOnlineLookupEnabled }

            // 2. OCR pack download -> cancel -> download -> ready -> delete
            val gate1 = CompletableDeferred<Unit>()
            activeDownloadGate = gate1
            vm2.downloadOcrModel()
            val downloading1 = vm2.awaitState { it.ocrModelState is OcrModelState.Downloading }
            assertEquals(0.5f, (downloading1.ocrModelState as OcrModelState.Downloading).progressFraction, 1e-4f)
            vm2.cancelOcrModelDownload()
            assertEquals(OcrModelState.NotDownloaded, vm2.awaitState { it.ocrModelState == OcrModelState.NotDownloaded }.ocrModelState)
            assertEquals(1, cancelCalls.get())

            val gate2 = CompletableDeferred<Unit>()
            activeDownloadGate = gate2
            vm2.downloadOcrModel()
            vm2.awaitState { it.ocrModelState is OcrModelState.Downloading }
            gate2.complete(Unit)
            val ready = vm2.awaitState { it.ocrModelState is OcrModelState.Ready }
            assertEquals(12_724_089L, (ready.ocrModelState as OcrModelState.Ready).fileSizeBytes)

            vm2.deleteOcrModel()
            assertEquals(OcrModelState.NotDownloaded, vm2.awaitState { it.ocrModelState == OcrModelState.NotDownloaded }.ocrModelState)
            assertEquals(1, deleteCalls.get())

            // 3. Clear unlinked cache deletes only unlinked entries, preserves linked entry, and updates message
            vm2.clearUnlinkedBarcodeCache()
            val afterClear = vm2.awaitState { it.cachedBarcodeCount == 1 && it.barcodeCacheMessage != null }
            assertEquals("Removed 2 unlinked cached products.", afterClear.barcodeCacheMessage)
            assertNull(barcodeRepo.findCachedProduct("3017620422003"))
            assertNull(barcodeRepo.findCachedProduct("4006381333931"))
            assertNotNull(barcodeRepo.findCachedProduct("5901234123457"))

            vm2.clearBarcodeCacheMessage()
            assertNull(vm2.awaitState { it.barcodeCacheMessage == null }.barcodeCacheMessage)

            // Clearing again with only linked product remaining emits empty-cache feedback
            vm2.clearUnlinkedBarcodeCache()
            val afterSecondClear = vm2.awaitState { it.barcodeCacheMessage != null }
            assertEquals("No unlinked cached products to remove.", afterSecondClear.barcodeCacheMessage)
            assertEquals(1, afterSecondClear.cachedBarcodeCount)
        } finally {
            activeDownloadGate?.complete(Unit)
            vm1?.cancelAndJoinScope()
            vm2?.cancelAndJoinScope()
            harness.close()
        }
    }

    private inner class TestHarness(
        val userDatabase: UserDatabase,
        val usageRepository: RoomAiUsageRepository,
        val apiKeyStore: FakeApiKeyStore,
        val userPreferencesStore: UserPreferencesStore,
        val restClient: ByokGeminiRestClient,
        val prefsScope: CoroutineScope,
    ) {
        fun createViewModel(
            savedStateHandle: SavedStateHandle = SavedStateHandle(),
            byokAiClient: ByokAiClient = restClient,
            geminiNanoClient: GeminiNanoClient? = null,
            onDeviceNanoSupported: Boolean = true,
            barcodeRepository: BarcodeRepository? = null,
            ocrModelManager: OcrModelManager? = null,
        ): SettingsViewModel {
            return SettingsViewModel(
                savedStateHandle = savedStateHandle,
                apiKeyStore = apiKeyStore,
                userPreferencesStore = userPreferencesStore,
                byokAiClient = byokAiClient,
                aiUsageRepository = usageRepository,
                geminiNanoClient = geminiNanoClient,
                onDeviceNanoSupported = onDeviceNanoSupported,
                barcodeRepository = barcodeRepository,
                ocrModelManager = ocrModelManager,
            )
        }

        suspend fun close() {
            restClient.close()
            prefsScope.coroutineContext.job.cancelAndJoin()
            userDatabase.close()
        }
    }

    private fun createHarness(
        handler: suspend io.ktor.client.engine.mock.MockRequestHandleScope.(
            io.ktor.client.request.HttpRequestData,
        ) -> io.ktor.client.request.HttpResponseData = {
            respond(
                content = """{"candidates":[{"finishReason":"STOP"}]}""",
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        },
    ): TestHarness {
        val userDb = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        val usageRepo = RoomAiUsageRepository(userDb)
        val prefsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val dataStore = PreferenceDataStoreFactory.create(
            scope = prefsScope,
            produceFile = { File(tempFolder.newFolder(), "settings_vm_prefs.preferences_pb") },
        )
        val prefsStore = UserPreferencesStore(dataStore)
        val restClient = ByokGeminiRestClient(engine = MockEngine(handler))
        return TestHarness(
            userDatabase = userDb,
            usageRepository = usageRepo,
            apiKeyStore = FakeApiKeyStore(),
            userPreferencesStore = prefsStore,
            restClient = restClient,
            prefsScope = prefsScope,
        )
    }

    private suspend fun SettingsViewModel.awaitState(
        predicate: (SettingsUiState) -> Boolean,
    ): SettingsUiState = withTimeout(5_000.milliseconds) {
        uiState.first(predicate)
    }
}