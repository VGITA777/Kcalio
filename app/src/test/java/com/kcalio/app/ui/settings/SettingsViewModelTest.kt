package com.kcalio.app.ui.settings

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.kcalio.app.data.ai.ByokGeminiRestClient
import com.kcalio.app.data.ai.EncodedMealImage
import com.kcalio.app.data.ai.GeminiCloudClient
import com.kcalio.app.data.ai.GeminiEstimateResult
import com.kcalio.app.data.ai.GeminiTestConnectionResult
import com.kcalio.app.data.local.preferences.UserPreferencesStore
import com.kcalio.app.data.local.security.ApiKeyStatus
import com.kcalio.app.data.local.security.ApiKeyStore
import com.kcalio.app.data.local.user.UserDatabase
import com.kcalio.app.data.local.user.UserDatabaseHolder
import com.kcalio.app.data.repository.RoomAiUsageRepository
import com.kcalio.app.domain.model.AiSource
import com.kcalio.app.domain.model.AiUsageSummary
import com.kcalio.app.domain.model.GeminiModelPreset
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import java.io.File
import kotlin.time.Duration.Companion.milliseconds

class SettingsViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun saveAndClearApiKey_updatesStatusAndNeverPersistsRawKeyInSavedStateHandle() = runBlocking {
        val harness = createHarness()
        try {
            val savedStateHandle = SavedStateHandle()
            val vm = harness.createViewModel(savedStateHandle = savedStateHandle)
            val initial = vm.awaitState { !it.apiKeyStatus.isConfigured }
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

            // Verify raw API key is NEVER placed into SavedStateHandle
            val allBundleValues = savedStateHandle.keys().mapNotNull { key ->
                savedStateHandle.get<Any?>(key)?.toString()
            }
            assertTrue(allBundleValues.none { it.contains("AIzaSecretTestKey9876") })

            vm.clearApiKey()
            val cleared = vm.awaitState { !it.apiKeyStatus.isConfigured }
            assertNull(cleared.apiKeyStatus.maskedPreview)
            assertEquals("Gemini API key cleared.", cleared.keyFeedbackMessage)

            vm.viewModelScope.cancel()
        } finally {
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
        try {
            val vm = harness.createViewModel()
            vm.awaitState { true }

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

            vm.viewModelScope.cancel()
        } finally {
            harness.close()
        }
    }

    @Test
    fun modelSelectionAndSavedStateDrafts_groundingToggle_andLiveUsageCounter() = runBlocking {
        val harness = createHarness()
        try {
            val savedStateHandle = SavedStateHandle()
            val vm1 = harness.createViewModel(savedStateHandle = savedStateHandle)
            vm1.awaitState { it.aiPreferences.activeModelId == "gemini-helium" }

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
            vm1.viewModelScope.cancel()

            val vm2 = harness.createViewModel(savedStateHandle = savedStateHandle)
            val restored = vm2.awaitState {
                it.isCustomModelOptionSelected && it.customModelDraft == "gemini-2.5-pro"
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

            vm2.viewModelScope.cancel()
        } finally {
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

        val firstGate = CompletableDeferred<GeminiTestConnectionResult>()
        val secondGate = CompletableDeferred<GeminiTestConnectionResult>()
        val thirdGate = CompletableDeferred<GeminiTestConnectionResult>()
        var testCallCount = 0

        val controlledClient = object : GeminiCloudClient {
            override suspend fun estimateMeal(
                modelId: String,
                apiKey: String,
                prompt: String,
                image: EncodedMealImage?,
                enableGoogleSearchGrounding: Boolean,
            ): GeminiEstimateResult = error("unused")

            override suspend fun testConnection(
                modelId: String,
                apiKey: String,
            ): GeminiTestConnectionResult {
                testCallCount++
                return when (testCallCount) {
                    1 -> firstGate.await()
                    2 -> secondGate.await()
                    else -> thirdGate.await()
                }
            }
        }

        val vm = SettingsViewModel(
            savedStateHandle = SavedStateHandle(),
            apiKeyStore = keyStore,
            userPreferencesStore = prefsStore,
            geminiCloudClient = controlledClient,
            aiUsageRepository = usageRepo,
        )

        try {
            vm.awaitState { true }

            // 1. Rapid double-tap synchronously sets Testing before coroutine runs, firing only once
            vm.testConnection(unsavedKeyInput = "double-tap-key-1111")
            vm.testConnection(unsavedKeyInput = "double-tap-key-1111")
            vm.awaitState { it.testConnectionState is TestConnectionUiState.Testing }
            assertEquals(1, testCallCount)

            firstGate.complete(GeminiTestConnectionResult.Success)
            val successState = vm.awaitState { it.testConnectionState is TestConnectionUiState.Success }
            assertEquals("gemini-helium", (successState.testConnectionState as TestConnectionUiState.Success).modelId)

            // 2. saveApiKey cancels an in-flight testConnection and prevents stale completion from overwriting Idle
            vm.testConnection(unsavedKeyInput = "inflight-key-2222")
            vm.awaitState { it.testConnectionState is TestConnectionUiState.Testing }
            assertEquals(2, testCallCount)

            vm.saveApiKey("saved-key-3333")
            secondGate.complete(GeminiTestConnectionResult.Success)
            val afterSave = vm.awaitState {
                it.apiKeyStatus.isConfigured && it.keyFeedbackMessage == "Gemini API key saved securely."
            }
            assertEquals(TestConnectionUiState.Idle, afterSave.testConnectionState)

            // 3. clearApiKey cancels an in-flight testConnection cleanly
            vm.testConnection(unsavedKeyInput = "")
            vm.awaitState { it.testConnectionState is TestConnectionUiState.Testing }
            assertEquals(3, testCallCount)

            vm.clearApiKey()
            thirdGate.complete(GeminiTestConnectionResult.Success)
            val afterClear = vm.awaitState {
                !it.apiKeyStatus.isConfigured && it.keyFeedbackMessage == "Gemini API key cleared."
            }
            assertEquals(TestConnectionUiState.Idle, afterClear.testConnectionState)

            // 4. Unexpected exceptions containing raw API keys are redacted
            val throwingKeyStore = object : ApiKeyStore by keyStore {
                override suspend fun saveApiKey(rawKey: String) {
                    throw IllegalStateException("Store failed for key=$rawKey")
                }
            }
            val throwingClient = object : GeminiCloudClient by controlledClient {
                override suspend fun testConnection(modelId: String, apiKey: String): GeminiTestConnectionResult {
                    throw IllegalStateException("Transport failed with $apiKey")
                }
            }
            val vmErr = SettingsViewModel(
                savedStateHandle = SavedStateHandle(),
                apiKeyStore = throwingKeyStore,
                userPreferencesStore = prefsStore,
                geminiCloudClient = throwingClient,
                aiUsageRepository = usageRepo,
            )
            vmErr.awaitState { true }
            vmErr.saveApiKey("secret-save-key-9999")
            val saveErr = vmErr.awaitState { it.keyFeedbackIsError }
            assertFalse(saveErr.keyFeedbackMessage!!.contains("secret-save-key-9999"))
            assertTrue(saveErr.keyFeedbackMessage!!.contains("[REDACTED]"))

            vmErr.testConnection(unsavedKeyInput = "secret-test-key-8888")
            val connErr = vmErr.awaitState { it.testConnectionState is TestConnectionUiState.Error }
            val errMsg = (connErr.testConnectionState as TestConnectionUiState.Error).message
            assertFalse(errMsg.contains("secret-test-key-8888"))
            assertTrue(errMsg.contains("[REDACTED]"))

            vmErr.viewModelScope.cancel()
            vm.viewModelScope.cancel()
        } finally {
            prefsScope.cancel()
            userDb.close()
        }
    }

    private class FakeApiKeyStore : ApiKeyStore {
        private var key: String? = null
        private val _status = MutableStateFlow(ApiKeyStatus())
        override val status: Flow<ApiKeyStatus> = _status
        override suspend fun getApiKey(): String? = key
        override suspend fun hasApiKey(): Boolean = !key.isNullOrBlank()
        override suspend fun saveApiKey(rawKey: String) {
            val trimmed = rawKey.trim()
            key = trimmed
            _status.value = ApiKeyStatus(
                isConfigured = true,
                maskedPreview = if (trimmed.length >= 8) "••••${trimmed.takeLast(4)}" else "••••",
            )
        }
        override suspend fun clearApiKey() {
            key = null
            _status.value = ApiKeyStatus()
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
        ): SettingsViewModel {
            return SettingsViewModel(
                savedStateHandle = savedStateHandle,
                apiKeyStore = apiKeyStore,
                userPreferencesStore = userPreferencesStore,
                geminiCloudClient = restClient,
                aiUsageRepository = usageRepository,
            )
        }

        fun close() {
            restClient.close()
            prefsScope.cancel()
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

    class MainDispatcherRule : TestWatcher() {
        @OptIn(ExperimentalCoroutinesApi::class)
        private val testDispatcher = UnconfinedTestDispatcher()

        @OptIn(ExperimentalCoroutinesApi::class)
        override fun starting(description: Description) {
            Dispatchers.setMain(testDispatcher)
        }

        @OptIn(ExperimentalCoroutinesApi::class)
        override fun finished(description: Description) {
            Dispatchers.resetMain()
        }
    }
}