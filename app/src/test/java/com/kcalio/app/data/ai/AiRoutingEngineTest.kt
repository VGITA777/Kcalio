package com.kcalio.app.data.ai

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.kcalio.app.data.local.preferences.UserPreferencesStore
import com.kcalio.app.data.local.security.ApiKeyStatus
import com.kcalio.app.data.local.security.ApiKeyStore
import com.kcalio.app.data.local.user.UserDatabase
import com.kcalio.app.data.local.user.UserDatabaseHolder
import com.kcalio.app.data.repository.RoomAiUsageRepository
import com.kcalio.app.domain.model.AiEstimateOutcome
import com.kcalio.app.domain.model.AiFallbackReason
import com.kcalio.app.domain.model.AiRoutingMode
import com.kcalio.app.domain.model.AiSource
import com.kcalio.app.domain.model.AiUsageSummary
import com.kcalio.app.domain.model.NanoFeatureStatus
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

class AiRoutingEngineTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun autoMode_onlineAndConfigured_usesCloudByokWithoutNano() = runBlocking {
        val harness = createHarness(
            initialOnline = true,
            initialApiKey = "AIzaValidCloudKey123",
            cloudHandler = {
                respond(
                    content = successCloudEnvelope("Avocado Toast", 320.0),
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            },
        )
        try {
            val outcome = harness.engine.estimateMeal("Avocado toast")
            assertTrue(outcome is AiEstimateOutcome.Success)
            val success = outcome as AiEstimateOutcome.Success
            assertEquals(AiSource.CLOUD_BYOK, success.engineUsed)
            assertNull(success.fallbackReason)
            assertEquals("Avocado Toast", success.result.items.single().name)

            assertEquals(1, harness.cloudRequestCount.get())
            assertEquals(0, harness.gateway.structuredCalls.get())
            assertEquals(0, harness.gateway.textCalls.get())
            assertEquals(
                AiUsageSummary(totalCount = 1, successCount = 1, failureCount = 0),
                harness.usageRepository.observeUsage(AiSource.CLOUD_BYOK).first(),
            )
            assertEquals(
                AiUsageSummary(totalCount = 0, successCount = 0, failureCount = 0),
                harness.usageRepository.observeUsage(AiSource.ON_DEVICE_NANO).first(),
            )
        } finally {
            harness.close()
        }
    }

    @Test
    fun autoMode_offlineAndMissingKey_fallBackToNanoWithoutNetworkCalls() = runBlocking {
        // 1. Offline -> OFFLINE
        val offlineHarness = createHarness(
            initialOnline = false,
            initialApiKey = "AIzaValidCloudKey123",
            cloudHandler = { error("Network must not be called while offline") },
        )
        try {
            val outcome = offlineHarness.engine.estimateMeal("Turkey wrap", imageUri = "content://photo/1")
            assertTrue(outcome is AiEstimateOutcome.Success)
            val success = outcome as AiEstimateOutcome.Success
            assertEquals(AiSource.ON_DEVICE_NANO, success.engineUsed)
            assertEquals(AiFallbackReason.OFFLINE, success.fallbackReason)
            assertEquals(GeminiNanoClient.MODEL_ID, success.modelId)
            assertFalse(success.groundingUsed)
            assertEquals(0, offlineHarness.cloudRequestCount.get())
            assertEquals(1, offlineHarness.nanoImagesClosed.get())
            assertEquals(
                AiUsageSummary(totalCount = 1, successCount = 1, failureCount = 0),
                offlineHarness.usageRepository.observeUsage(AiSource.ON_DEVICE_NANO).first(),
            )
        } finally {
            offlineHarness.close()
        }

        // 2. Online + missing key -> MISSING_API_KEY
        val missingKeyHarness = createHarness(
            initialOnline = true,
            initialApiKey = null,
            cloudHandler = { error("Network must not be called when API key is missing") },
        )
        try {
            val outcome = missingKeyHarness.engine.estimateMeal("Yogurt bowl")
            assertTrue(outcome is AiEstimateOutcome.Success)
            val success = outcome as AiEstimateOutcome.Success
            assertEquals(AiSource.ON_DEVICE_NANO, success.engineUsed)
            assertEquals(AiFallbackReason.MISSING_API_KEY, success.fallbackReason)
            assertEquals(0, missingKeyHarness.cloudRequestCount.get())
            assertEquals(
                AiUsageSummary(totalCount = 1, successCount = 1, failureCount = 0),
                missingKeyHarness.usageRepository.observeUsage(AiSource.ON_DEVICE_NANO).first(),
            )
        } finally {
            missingKeyHarness.close()
        }
    }

    @Test
    fun autoMode_transientCloudErrors_429_5xx_andTimeoutOrIo_fallBackToNano() = runBlocking {
        data class CloudFailureCase(
            val label: String,
            val expectedReason: AiFallbackReason,
            val responder: suspend io.ktor.client.engine.mock.MockRequestHandleScope.() -> io.ktor.client.request.HttpResponseData,
        )

        val cases = listOf(
            CloudFailureCase(
                label = "HTTP 429",
                expectedReason = AiFallbackReason.RATE_LIMITED_429,
                responder = {
                    respond(
                        content = """{"error":{"code":429,"message":"Rate limit exceeded"}}""",
                        status = HttpStatusCode.TooManyRequests,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                },
            ),
            CloudFailureCase(
                label = "HTTP 503",
                expectedReason = AiFallbackReason.SERVER_ERROR_5XX,
                responder = {
                    respond(
                        content = """{"error":{"code":503,"message":"Service unavailable"}}""",
                        status = HttpStatusCode.ServiceUnavailable,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                },
            ),
            CloudFailureCase(
                label = "ConnectTimeout",
                expectedReason = AiFallbackReason.TIMEOUT_OR_NETWORK,
                responder = {
                    throw ConnectTimeoutException("Timed out connecting to Gemini")
                },
            ),
            CloudFailureCase(
                label = "IOException",
                expectedReason = AiFallbackReason.TIMEOUT_OR_NETWORK,
                responder = {
                    throw IOException("Connection reset by peer")
                },
            ),
        )

        for (case in cases) {
            val harness = createHarness(
                initialOnline = true,
                initialApiKey = "AIzaValidCloudKey123",
                cloudHandler = { case.responder(this) },
            )
            try {
                val outcome = harness.engine.estimateMeal("Chicken salad")
                assertTrue("[${case.label}] Expected Success, got $outcome", outcome is AiEstimateOutcome.Success)
                val success = outcome as AiEstimateOutcome.Success
                assertEquals("[${case.label}]", AiSource.ON_DEVICE_NANO, success.engineUsed)
                assertEquals("[${case.label}]", case.expectedReason, success.fallbackReason)
                assertEquals(
                    "[${case.label}] CLOUD_BYOK failure logged",
                    AiUsageSummary(totalCount = 1, successCount = 0, failureCount = 1),
                    harness.usageRepository.observeUsage(AiSource.CLOUD_BYOK).first(),
                )
                assertEquals(
                    "[${case.label}] ON_DEVICE_NANO success logged",
                    AiUsageSummary(totalCount = 1, successCount = 1, failureCount = 0),
                    harness.usageRepository.observeUsage(AiSource.ON_DEVICE_NANO).first(),
                )
            } finally {
                harness.close()
            }
        }
    }

    @Test
    fun autoMode_unauthorized401And403_doesNotAutoFallback_andExplicitFallbackLogsSeparately() = runBlocking {
        for (status in listOf(HttpStatusCode.Unauthorized, HttpStatusCode.Forbidden)) {
            val harness = createHarness(
                initialOnline = true,
                initialApiKey = "AIzaBadKey999",
                cloudHandler = {
                    respond(
                        content = """{"error":{"code":${status.value},"message":"Invalid API key"}}""",
                        status = status,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                },
            )
            try {
                harness.gateway.statusToReturn = NanoFeatureStatus.AVAILABLE
                val outcome = harness.engine.estimateMeal("Oatmeal")
                assertTrue(outcome is AiEstimateOutcome.UnauthorizedKeyError)
                val unauth = outcome as AiEstimateOutcome.UnauthorizedKeyError
                assertEquals(status.value, unauth.statusCode)
                assertTrue(unauth.canFallbackToNano)

                // Must NOT automatically invoke Nano inference on 401/403
                assertEquals(0, harness.gateway.structuredCalls.get())
                assertEquals(0, harness.gateway.textCalls.get())
                assertEquals(
                    AiUsageSummary(totalCount = 1, successCount = 0, failureCount = 1),
                    harness.usageRepository.observeUsage(AiSource.CLOUD_BYOK).first(),
                )
                assertEquals(
                    AiUsageSummary(totalCount = 0, successCount = 0, failureCount = 0),
                    harness.usageRepository.observeUsage(AiSource.ON_DEVICE_NANO).first(),
                )

                // Explicit user tap invokes Nano and logs ON_DEVICE_NANO separately
                val explicitOutcome = harness.engine.estimateWithExplicitNanoFallback("Oatmeal")
                assertTrue(explicitOutcome is AiEstimateOutcome.Success)
                val explicitSuccess = explicitOutcome as AiEstimateOutcome.Success
                assertEquals(AiSource.ON_DEVICE_NANO, explicitSuccess.engineUsed)
                assertEquals(AiFallbackReason.EXPLICIT_USER_AFTER_UNAUTHORIZED, explicitSuccess.fallbackReason)
                assertEquals(
                    AiUsageSummary(totalCount = 1, successCount = 0, failureCount = 1),
                    harness.usageRepository.observeUsage(AiSource.CLOUD_BYOK).first(),
                )
                assertEquals(
                    AiUsageSummary(totalCount = 1, successCount = 1, failureCount = 0),
                    harness.usageRepository.observeUsage(AiSource.ON_DEVICE_NANO).first(),
                )

                // When Nano is UNAVAILABLE, canFallbackToNano == false
                harness.gateway.statusToReturn = NanoFeatureStatus.UNAVAILABLE
                val unauthUnavailable = harness.engine.estimateMeal("Oatmeal") as AiEstimateOutcome.UnauthorizedKeyError
                assertFalse(unauthUnavailable.canFallbackToNano)
            } finally {
                harness.close()
            }
        }
    }

    @Test
    fun byokOnlyMode_neverCallsNano_andSetsCanFallbackToNanoFalse() = runBlocking {
        val harness = createHarness(
            initialOnline = false,
            initialApiKey = null,
            cloudHandler = {
                respond(
                    content = """{"error":{"code":401,"message":"Invalid API key"}}""",
                    status = HttpStatusCode.Unauthorized,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            },
        )
        try {
            harness.preferencesStore.setAiRoutingMode(AiRoutingMode.BYOK_ONLY)
            harness.gateway.statusToReturn = NanoFeatureStatus.AVAILABLE

            // 1. Missing key -> Failure requiring Settings, zero Nano calls
            val missingOutcome = harness.engine.estimateMeal("Toast")
            assertTrue(missingOutcome is AiEstimateOutcome.Failure)
            assertTrue((missingOutcome as AiEstimateOutcome.Failure).requiresSettingsAction)
            assertEquals(0, harness.gateway.structuredCalls.get())

            // 2. Offline with key -> Failure without Nano
            harness.apiKeyStore.saveApiKey("AIzaKey12345")
            val offlineOutcome = harness.engine.estimateMeal("Toast")
            assertTrue(offlineOutcome is AiEstimateOutcome.Failure)
            assertEquals(0, harness.gateway.structuredCalls.get())
            assertEquals(0, harness.cloudRequestCount.get())

            // 3. Online + 401 -> UnauthorizedKeyError with canFallbackToNano = false
            harness.networkMonitor.setOnline(true)
            val unauthOutcome = harness.engine.estimateMeal("Toast")
            assertTrue(unauthOutcome is AiEstimateOutcome.UnauthorizedKeyError)
            assertFalse((unauthOutcome as AiEstimateOutcome.UnauthorizedKeyError).canFallbackToNano)
            assertEquals(0, harness.gateway.structuredCalls.get())
        } finally {
            harness.close()
        }
    }

    @Test
    fun nanoOnlyMode_makesZeroNetworkCalls_andDegradesCleanlyWhenUnavailable() = runBlocking {
        val harness = createHarness(
            initialOnline = true,
            initialApiKey = "AIzaValidCloudKey123",
            cloudHandler = { error("BYOK network must NEVER be called in NANO_ONLY mode") },
        )
        try {
            harness.preferencesStore.setAiRoutingMode(AiRoutingMode.NANO_ONLY)

            // 1. AVAILABLE -> runs Nano cleanly
            harness.gateway.statusToReturn = NanoFeatureStatus.AVAILABLE
            val successOutcome = harness.engine.estimateMeal("Grilled salmon")
            assertTrue(successOutcome is AiEstimateOutcome.Success)
            assertEquals(AiSource.ON_DEVICE_NANO, (successOutcome as AiEstimateOutcome.Success).engineUsed)
            assertNull(successOutcome.fallbackReason)
            assertEquals(0, harness.cloudRequestCount.get())

            // 2. UNAVAILABLE -> degrades to Failure(suggestManualEntry = true) without crashing or logging failed inference
            harness.gateway.statusToReturn = NanoFeatureStatus.UNAVAILABLE
            val unavailableOutcome = harness.engine.estimateMeal("Grilled salmon")
            assertTrue(unavailableOutcome is AiEstimateOutcome.Failure)
            val failure = unavailableOutcome as AiEstimateOutcome.Failure
            assertTrue(failure.suggestManualEntry)
            assertFalse(failure.requiresSettingsAction)
            assertEquals(0, harness.cloudRequestCount.get())
            assertEquals(
                AiUsageSummary(totalCount = 1, successCount = 1, failureCount = 0),
                harness.usageRepository.observeUsage(AiSource.ON_DEVICE_NANO).first(),
            )

            // 3. DOWNLOADABLE -> sets requiresSettingsAction = true
            harness.gateway.statusToReturn = NanoFeatureStatus.DOWNLOADABLE
            val downloadableOutcome = harness.engine.estimateMeal("Grilled salmon") as AiEstimateOutcome.Failure
            assertTrue(downloadableOutcome.requiresSettingsAction)
        } finally {
            harness.close()
        }
    }

    @Test
    fun disabledMode_makesZeroAiOrUsageLogCalls() = runBlocking {
        val harness = createHarness(
            initialOnline = true,
            initialApiKey = "AIzaValidCloudKey123",
            cloudHandler = { error("BYOK network must NEVER be called in DISABLED mode") },
        )
        try {
            harness.preferencesStore.setAiRoutingMode(AiRoutingMode.DISABLED)

            val outcome = harness.engine.estimateMeal("Pizza")
            assertTrue(outcome is AiEstimateOutcome.Disabled)

            val explicitOutcome = harness.engine.estimateWithExplicitNanoFallback("Pizza")
            assertTrue(explicitOutcome is AiEstimateOutcome.Disabled)

            assertEquals(0, harness.cloudRequestCount.get())
            assertEquals(0, harness.gateway.structuredCalls.get())
            assertEquals(0, harness.gateway.textCalls.get())
            assertEquals(
                AiUsageSummary(0, 0, 0),
                harness.usageRepository.observeUsage(AiSource.CLOUD_BYOK).first(),
            )
            assertEquals(
                AiUsageSummary(0, 0, 0),
                harness.usageRepository.observeUsage(AiSource.ON_DEVICE_NANO).first(),
            )
        } finally {
            harness.close()
        }
    }

    private fun successCloudEnvelope(name: String, kcal: Double): String =
        """
        {
          "candidates": [{
            "content": {
              "parts": [{
                "text": "{\"items\":[{\"name\":\"$name\",\"estimatedGrams\":150.0,\"kcal\":$kcal,\"proteinG\":14.0,\"carbsG\":30.0,\"fatG\":14.0,\"assumptions\":\"1 serving\",\"confidence\":\"HIGH\"}]}"
              }]
            }
          }]
        }
        """.trimIndent()

    private class FakeNetworkMonitor(initialOnline: Boolean) : NetworkMonitor {
        private val _isOnline = MutableStateFlow(initialOnline)
        override val isOnline: StateFlow<Boolean> = _isOnline
        fun setOnline(online: Boolean) {
            _isOnline.value = online
        }
    }

    private class FakeApiKeyStore(initialKey: String?) : ApiKeyStore {
        private var key: String? = initialKey
        private val _status = MutableStateFlow(
            ApiKeyStatus(
                isConfigured = !initialKey.isNullOrBlank(),
                maskedPreview = initialKey?.let { "••••${it.takeLast(4)}" },
            ),
        )
        override val status: Flow<ApiKeyStatus> = _status
        override suspend fun getApiKey(): String? = key
        override suspend fun hasApiKey(): Boolean = !key.isNullOrBlank()
        override suspend fun saveApiKey(rawKey: String) {
            key = rawKey.trim()
            _status.value = ApiKeyStatus(isConfigured = true, maskedPreview = "••••${key!!.takeLast(4)}")
        }
        override suspend fun clearApiKey() {
            key = null
            _status.value = ApiKeyStatus()
        }
    }

    private class FakeNanoGateway : NanoPromptGateway {
        var statusToReturn: NanoFeatureStatus = NanoFeatureStatus.AVAILABLE
        val structuredCalls = AtomicInteger(0)
        val textCalls = AtomicInteger(0)

        override suspend fun checkStatus(): NanoFeatureStatus = statusToReturn
        override fun download(): Flow<NanoDownloadEvent> = emptyFlow()
        override suspend fun warmup() = Unit
        override suspend fun supportsStructuredOutput(): Boolean = true
        override suspend fun generateStructuredMeal(
            prompt: String,
            image: NanoMealImage?,
        ): NanoParsedMealResult {
            structuredCalls.incrementAndGet()
            return NanoParsedMealResult(
                items = listOf(
                    NanoParsedFoodItem(
                        name = "Nano Meal Estimate",
                        estimatedGrams = 175.0,
                        kcal = 280.0,
                        proteinG = 18.0,
                        carbsG = 28.0,
                        fatG = 9.0,
                        assumptions = "Estimated on-device",
                        confidence = "MEDIUM",
                    ),
                ),
            )
        }

        override suspend fun generateTextMeal(prompt: String, image: NanoMealImage?): String {
            textCalls.incrementAndGet()
            return "{}"
        }

        override fun close() = Unit
    }

    private inner class TestHarness(
        val userDatabase: UserDatabase,
        val usageRepository: RoomAiUsageRepository,
        val networkMonitor: FakeNetworkMonitor,
        val apiKeyStore: FakeApiKeyStore,
        val preferencesStore: UserPreferencesStore,
        val gateway: FakeNanoGateway,
        val nanoClient: GeminiNanoClient,
        val cloudClient: ByokGeminiRestClient,
        val engine: AiRoutingEngine,
        val prefsScope: CoroutineScope,
        val cloudRequestCount: AtomicInteger,
        val nanoImagesClosed: AtomicInteger,
    ) {
        fun close() {
            nanoClient.close()
            cloudClient.close()
            prefsScope.cancel()
            userDatabase.close()
        }
    }

    private fun createHarness(
        initialOnline: Boolean,
        initialApiKey: String?,
        cloudHandler: suspend io.ktor.client.engine.mock.MockRequestHandleScope.(
            io.ktor.client.request.HttpRequestData,
        ) -> io.ktor.client.request.HttpResponseData,
    ): TestHarness {
        val userDb = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        val usageRepo = RoomAiUsageRepository(userDb, nowEpochMs = { 1_735_400_000_000L })
        val prefsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val dataStore = PreferenceDataStoreFactory.create(
            scope = prefsScope,
            produceFile = { File(tempFolder.newFolder(), "routing_prefs.preferences_pb") },
        )
        val prefsStore = UserPreferencesStore(dataStore)
        val networkMonitor = FakeNetworkMonitor(initialOnline)
        val apiKeyStore = FakeApiKeyStore(initialApiKey)
        val gateway = FakeNanoGateway()
        val nanoClient = GeminiNanoClient(
            gatewayFactory = { gateway },
            isAppInForeground = { true },
            ioDispatcher = Dispatchers.IO,
        )
        val cloudRequestCount = AtomicInteger(0)
        val cloudClient = ByokGeminiRestClient(
            engine = MockEngine { request ->
                cloudRequestCount.incrementAndGet()
                cloudHandler(request)
            },
        )
        val imagePreprocessor = object : ImagePreprocessor {
            override suspend fun prepareImage(uriString: String): EncodedMealImage =
                EncodedMealImage("image/jpeg", "ZmFrZQ==", 640, 480, 128)
        }
        val nanoImagesClosed = AtomicInteger(0)
        val nanoImagePreprocessor = object : NanoImagePreprocessor {
            override suspend fun prepareImageForNano(uriString: String): NanoMealImage =
                object : NanoMealImage {
                    override fun close() {
                        nanoImagesClosed.incrementAndGet()
                    }
                }
        }
        val engine = AiRoutingEngine(
            networkMonitor = networkMonitor,
            apiKeyStore = apiKeyStore,
            userPreferencesStore = prefsStore,
            imagePreprocessor = imagePreprocessor,
            nanoImagePreprocessor = nanoImagePreprocessor,
            geminiCloudClient = cloudClient,
            geminiNanoClient = nanoClient,
            aiUsageRepository = usageRepo,
        )
        return TestHarness(
            userDatabase = userDb,
            usageRepository = usageRepo,
            networkMonitor = networkMonitor,
            apiKeyStore = apiKeyStore,
            preferencesStore = prefsStore,
            gateway = gateway,
            nanoClient = nanoClient,
            cloudClient = cloudClient,
            engine = engine,
            prefsScope = prefsScope,
            cloudRequestCount = cloudRequestCount,
            nanoImagesClosed = nanoImagesClosed,
        )
    }
}
