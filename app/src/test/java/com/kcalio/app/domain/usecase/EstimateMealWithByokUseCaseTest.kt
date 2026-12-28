package com.kcalio.app.domain.usecase

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.kcalio.app.data.ai.ByokGeminiRestClient
import com.kcalio.app.data.ai.EncodedMealImage
import com.kcalio.app.data.ai.GeminiClientError
import com.kcalio.app.data.ai.GeminiCloudClient
import com.kcalio.app.data.ai.GeminiEstimateResult
import com.kcalio.app.data.ai.GeminiTestConnectionResult
import com.kcalio.app.data.ai.ImagePreprocessor
import com.kcalio.app.data.local.preferences.UserPreferencesStore
import com.kcalio.app.data.local.security.ApiKeyStatus
import com.kcalio.app.data.local.security.ApiKeyStore
import com.kcalio.app.data.local.user.UserDatabase
import com.kcalio.app.data.local.user.UserDatabaseHolder
import com.kcalio.app.data.repository.RoomAiUsageRepository
import com.kcalio.app.domain.model.AiSource
import com.kcalio.app.domain.model.AiUsageSummary
import com.kcalio.app.domain.model.ConfidenceLevel
import com.kcalio.app.domain.model.GeminiModelPreset
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileNotFoundException

class EstimateMealWithByokUseCaseTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var userDatabase: UserDatabase
    private lateinit var aiUsageRepository: RoomAiUsageRepository
    private lateinit var prefsScope: CoroutineScope
    private lateinit var userPreferencesStore: UserPreferencesStore

    @Before
    fun setUp() {
        userDatabase = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        aiUsageRepository = RoomAiUsageRepository(userDatabase)
        prefsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val dataStore = PreferenceDataStoreFactory.create(
            scope = prefsScope,
            produceFile = { File(tempFolder.root, "ai_use_case_prefs.preferences_pb") },
        )
        userPreferencesStore = UserPreferencesStore(dataStore)
    }

    @After
    fun tearDown() {
        prefsScope.cancel()
        userDatabase.close()
    }

    private class FakeApiKeyStore(initialKey: String? = null) : ApiKeyStore {
        private var key: String? = initialKey
        private val statusFlow = MutableStateFlow(
            ApiKeyStatus(isConfigured = !initialKey.isNullOrBlank(), maskedPreview = null)
        )
        override val status: Flow<ApiKeyStatus> = statusFlow
        override suspend fun getApiKey(): String? = key
        override suspend fun hasApiKey(): Boolean = !key.isNullOrBlank()
        override suspend fun saveApiKey(rawKey: String) {
            key = rawKey.trim()
        }
        override suspend fun clearApiKey() {
            key = null
        }
    }

    private class FakeImagePreprocessor(
        private val handler: suspend (String) -> EncodedMealImage = {
            EncodedMealImage("image/jpeg", "ZmFrZQ==", 800, 600, 128)
        },
    ) : ImagePreprocessor {
        var callCount = 0
        override suspend fun prepareImage(uriString: String): EncodedMealImage {
            callCount++
            return handler(uriString)
        }
    }

    @Test
    fun validationErrorAndMissingApiKeyDoNotInvokeNetworkOrLogUsage() = runBlocking {
        var networkCalls = 0
        val client = ByokGeminiRestClient(
            engine = MockEngine {
                networkCalls++
                respond("", HttpStatusCode.OK)
            },
        )
        val imagePreprocessor = FakeImagePreprocessor()
        val apiKeyStore = FakeApiKeyStore(initialKey = null)
        val useCase = EstimateMealWithByokUseCase(
            apiKeyStore = apiKeyStore,
            userPreferencesStore = userPreferencesStore,
            imagePreprocessor = imagePreprocessor,
            geminiCloudClient = client,
            aiUsageRepository = aiUsageRepository,
        )

        val validationOutcome = useCase(prompt = "   ", imageUri = null)
        assertTrue(validationOutcome is EstimateMealByokOutcome.Failure.ValidationError)

        val missingKeyOutcome = useCase(prompt = "2 scrambled eggs", imageUri = "content://photo/1")
        assertTrue(missingKeyOutcome is EstimateMealByokOutcome.Failure.MissingApiKey)

        assertEquals(0, networkCalls)
        assertEquals(0, imagePreprocessor.callCount)
        assertEquals(
            AiUsageSummary(totalCount = 0, successCount = 0, failureCount = 0),
            aiUsageRepository.observeUsage(AiSource.CLOUD_BYOK).first(),
        )
        client.close()
    }

    @Test
    fun imagePreparationFailuresDoNotInvokeNetworkOrLogUsage() = runBlocking {
        var networkCalls = 0
        val client = ByokGeminiRestClient(
            engine = MockEngine {
                networkCalls++
                respond("", HttpStatusCode.OK)
            },
        )
        val apiKeyStore = FakeApiKeyStore(initialKey = "valid-key")

        for (exception in listOf(
            SecurityException("Permission denied"),
            FileNotFoundException("Not found"),
        )) {
            val useCase = EstimateMealWithByokUseCase(
                apiKeyStore = apiKeyStore,
                userPreferencesStore = userPreferencesStore,
                imagePreprocessor = FakeImagePreprocessor { throw exception },
                geminiCloudClient = client,
                aiUsageRepository = aiUsageRepository,
            )

            val outcome = useCase(prompt = "Lunch", imageUri = "content://photo/bad")
            assertTrue(outcome is EstimateMealByokOutcome.Failure.ImagePreparationFailed)
        }

        assertEquals(0, networkCalls)
        assertEquals(
            AiUsageSummary(totalCount = 0, successCount = 0, failureCount = 0),
            aiUsageRepository.observeUsage(AiSource.CLOUD_BYOK).first(),
        )

        // CancellationException during image preparation must propagate
        val cancellingUseCase = EstimateMealWithByokUseCase(
            apiKeyStore = apiKeyStore,
            userPreferencesStore = userPreferencesStore,
            imagePreprocessor = FakeImagePreprocessor { throw CancellationException("cancelled") },
            geminiCloudClient = client,
            aiUsageRepository = aiUsageRepository,
        )
        try {
            cancellingUseCase(prompt = "Lunch", imageUri = "content://photo/cancel")
            fail("Expected CancellationException to propagate")
        } catch (_: CancellationException) {
            // Expected
        }
        assertEquals(0, aiUsageRepository.observeUsage(AiSource.CLOUD_BYOK).first().totalCount)
        client.close()
    }

    @Test
    fun successAndClientFailuresRecordUsageInAiUsageLogs() = runBlocking {
        userPreferencesStore.selectPresetModel(GeminiModelPreset.GEMINI_3_6_FLASH)
        userPreferencesStore.setGoogleSearchGroundingEnabled(true)

        var nextResponseStatus = HttpStatusCode.OK
        var nextResponseBody = """
            {
              "candidates": [
                {
                  "content": {
                    "parts": [
                      {
                        "text": "{\"items\":[{\"name\":\"Salmon Bowl\",\"estimatedGrams\":350,\"kcal\":520,\"proteinG\":38,\"carbsG\":45,\"fatG\":20,\"assumptions\":\"Includes rice and avocado\",\"confidence\":\"HIGH\"}]}"
                      }
                    ]
                  }
                }
              ]
            }
        """.trimIndent()

        val client = ByokGeminiRestClient(
            engine = MockEngine {
                respond(
                    content = nextResponseBody,
                    status = nextResponseStatus,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            },
        )
        val useCase = EstimateMealWithByokUseCase(
            apiKeyStore = FakeApiKeyStore("valid-key-123"),
            userPreferencesStore = userPreferencesStore,
            imagePreprocessor = FakeImagePreprocessor(),
            geminiCloudClient = client,
            aiUsageRepository = aiUsageRepository,
        )

        // 1. Success attempt
        val successOutcome = useCase(prompt = "Salmon poke bowl", imageUri = "content://photo/1")
        assertTrue(successOutcome is EstimateMealByokOutcome.Success)
        val success = successOutcome as EstimateMealByokOutcome.Success
        assertEquals("gemini-3.6-flash", success.modelId)
        assertTrue(success.groundingUsed)
        assertEquals("Salmon Bowl", success.result.items.single().name)
        assertEquals(ConfidenceLevel.HIGH, success.result.items.single().confidence)

        assertEquals(
            AiUsageSummary(totalCount = 1, successCount = 1, failureCount = 0),
            aiUsageRepository.observeUsage(AiSource.CLOUD_BYOK).first(),
        )

        // 2. Failure attempt (401 Unauthorized)
        nextResponseStatus = HttpStatusCode.Unauthorized
        nextResponseBody = """{"error":{"code":401,"message":"API key invalid"}}"""
        val unauthorizedOutcome = useCase(prompt = "Toast", imageUri = null)
        assertTrue(unauthorizedOutcome is EstimateMealByokOutcome.Failure.ClientFailure)
        val unauthFailure = unauthorizedOutcome as EstimateMealByokOutcome.Failure.ClientFailure
        assertTrue(unauthFailure.error is GeminiClientError.Unauthorized)

        assertEquals(
            AiUsageSummary(totalCount = 2, successCount = 1, failureCount = 1),
            aiUsageRepository.observeUsage(AiSource.CLOUD_BYOK).first(),
        )

        // 3. Failure attempt (429 RateLimited)
        nextResponseStatus = HttpStatusCode.TooManyRequests
        nextResponseBody = """{"error":{"code":429,"message":"Quota exceeded"}}"""
        val rateLimitedOutcome = useCase(prompt = "Salad", imageUri = null)
        assertTrue(rateLimitedOutcome is EstimateMealByokOutcome.Failure.ClientFailure)
        assertTrue(
            (rateLimitedOutcome as EstimateMealByokOutcome.Failure.ClientFailure).error is GeminiClientError.RateLimited
        )

        assertEquals(
            AiUsageSummary(totalCount = 3, successCount = 1, failureCount = 2),
            aiUsageRepository.observeUsage(AiSource.CLOUD_BYOK).first(),
        )
        client.close()
    }

    @Test
    fun clientCancellationPropagatesWithoutRecordingUsage() = runBlocking {
        val cancellingClient = object : GeminiCloudClient {
            override suspend fun estimateMeal(
                modelId: String,
                apiKey: String,
                prompt: String,
                image: EncodedMealImage?,
                enableGoogleSearchGrounding: Boolean,
            ): GeminiEstimateResult {
                throw CancellationException("Cancelled mid-flight")
            }

            override suspend fun testConnection(
                modelId: String,
                apiKey: String,
            ): GeminiTestConnectionResult = GeminiTestConnectionResult.Success
        }

        val useCase = EstimateMealWithByokUseCase(
            apiKeyStore = FakeApiKeyStore("valid-key"),
            userPreferencesStore = userPreferencesStore,
            imagePreprocessor = FakeImagePreprocessor(),
            geminiCloudClient = cancellingClient,
            aiUsageRepository = aiUsageRepository,
        )

        try {
            useCase(prompt = "Coffee", imageUri = null)
            fail("Expected CancellationException to propagate")
        } catch (_: CancellationException) {
            // Expected
        }

        assertEquals(
            AiUsageSummary(totalCount = 0, successCount = 0, failureCount = 0),
            aiUsageRepository.observeUsage(AiSource.CLOUD_BYOK).first(),
        )
    }

    @Test
    fun aiUsageRepositoryRejectsNonAiEnginesAndIsolatesCountsByEngine() = runBlocking {
        for (invalidEngine in listOf(AiSource.MANUAL, AiSource.CATALOG)) {
            try {
                aiUsageRepository.recordUsage(invalidEngine, success = true)
                fail("Expected IllegalArgumentException for $invalidEngine")
            } catch (_: IllegalArgumentException) {
                // Expected
            }
            try {
                aiUsageRepository.observeUsage(invalidEngine)
                fail("Expected IllegalArgumentException for $invalidEngine")
            } catch (_: IllegalArgumentException) {
                // Expected
            }
        }

        aiUsageRepository.recordUsage(AiSource.CLOUD_BYOK, success = true)
        aiUsageRepository.recordUsage(AiSource.CLOUD_BYOK, success = false)
        aiUsageRepository.recordUsage(AiSource.ON_DEVICE_NANO, success = true)

        val byokSummary = aiUsageRepository.observeUsage(AiSource.CLOUD_BYOK).first()
        assertEquals(AiUsageSummary(totalCount = 2, successCount = 1, failureCount = 1), byokSummary)

        val nanoSummary = aiUsageRepository.observeUsage(AiSource.ON_DEVICE_NANO).first()
        assertEquals(AiUsageSummary(totalCount = 1, successCount = 1, failureCount = 0), nanoSummary)
        assertFalse(byokSummary == nanoSummary)
    }
}
