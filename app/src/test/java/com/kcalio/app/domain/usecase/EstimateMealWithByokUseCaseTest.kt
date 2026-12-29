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
import com.kcalio.app.data.repository.AiUsageRepository
import com.kcalio.app.data.repository.RoomAiUsageRepository
import com.kcalio.app.domain.model.AiSource
import com.kcalio.app.domain.model.AiUsageSummary
import com.kcalio.app.domain.model.ConfidenceLevel
import com.kcalio.app.domain.model.GeminiModelPreset
import com.kcalio.app.domain.model.ParsedFoodItem
import com.kcalio.app.domain.model.ParsedMealResult
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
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
    fun tearDown() = runBlocking {
        prefsScope.coroutineContext.job.cancelAndJoin()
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
    fun validationErrorMissingAndWhitespaceApiKeyDoNotInvokeNetworkOrLogUsage() = runBlocking {
        var networkCalls = 0
        val client = ByokGeminiRestClient(
            engine = MockEngine {
                networkCalls++
                respond("", HttpStatusCode.OK)
            },
        )
        try {
            val imagePreprocessor = FakeImagePreprocessor()
            val missingUseCase = EstimateMealWithByokUseCase(
                apiKeyStore = FakeApiKeyStore(initialKey = null),
                userPreferencesStore = userPreferencesStore,
                imagePreprocessor = imagePreprocessor,
                geminiCloudClient = client,
                aiUsageRepository = aiUsageRepository,
            )

            val validationOutcome = missingUseCase(prompt = "   ", imageUri = null)
            assertTrue(validationOutcome is EstimateMealByokOutcome.Failure.ValidationError)

            val missingKeyOutcome = missingUseCase(prompt = "2 scrambled eggs", imageUri = "content://photo/1")
            assertTrue(missingKeyOutcome is EstimateMealByokOutcome.Failure.MissingApiKey)

            val whitespaceKeyUseCase = EstimateMealWithByokUseCase(
                apiKeyStore = FakeApiKeyStore(initialKey = "   \t\n  "),
                userPreferencesStore = userPreferencesStore,
                imagePreprocessor = imagePreprocessor,
                geminiCloudClient = client,
                aiUsageRepository = aiUsageRepository,
            )
            val whitespaceKeyOutcome = whitespaceKeyUseCase(prompt = "2 scrambled eggs", imageUri = "content://photo/1")
            assertTrue(whitespaceKeyOutcome is EstimateMealByokOutcome.Failure.MissingApiKey)

            assertEquals(0, networkCalls)
            assertEquals(0, imagePreprocessor.callCount)
            assertEquals(
                AiUsageSummary(totalCount = 0, successCount = 0, failureCount = 0),
                aiUsageRepository.observeUsage(AiSource.CLOUD_BYOK).first(),
            )
        } finally {
            client.close()
        }
    }

    @Test
    fun imageOnlyPrompt_customModelAndGroundingFalsePropagateToClient() = runBlocking {
        userPreferencesStore.setCustomModel("custom-nutrition-model_2.0")
        userPreferencesStore.setGoogleSearchGroundingEnabled(false)

        var capturedModelId = ""
        var capturedPrompt = ""
        var capturedGrounding: Boolean? = null
        var capturedHasImage = false
        val fakeClient = object : GeminiCloudClient {
            override suspend fun estimateMeal(
                modelId: String,
                apiKey: String,
                prompt: String,
                image: EncodedMealImage?,
                enableGoogleSearchGrounding: Boolean,
            ): GeminiEstimateResult {
                capturedModelId = modelId
                capturedPrompt = prompt
                capturedGrounding = enableGoogleSearchGrounding
                capturedHasImage = image != null
                return GeminiEstimateResult.Success(
                    ParsedMealResult(
                        items = listOf(
                            ParsedFoodItem("Ramen", 400.0, 520.0, 22.0, 68.0, 16.0),
                        ),
                    ),
                )
            }

            override suspend fun testConnection(
                modelId: String,
                apiKey: String,
            ): GeminiTestConnectionResult = GeminiTestConnectionResult.Success
        }
        val imagePreprocessor = FakeImagePreprocessor()
        val useCase = EstimateMealWithByokUseCase(
            apiKeyStore = FakeApiKeyStore("valid-key-123"),
            userPreferencesStore = userPreferencesStore,
            imagePreprocessor = imagePreprocessor,
            geminiCloudClient = fakeClient,
            aiUsageRepository = aiUsageRepository,
        )

        val outcome = useCase(prompt = "   ", imageUri = "  content://photo/ramen.jpg  ")
        assertTrue(outcome is EstimateMealByokOutcome.Success)
        val success = outcome as EstimateMealByokOutcome.Success
        assertEquals("custom-nutrition-model_2.0", capturedModelId)
        assertEquals("custom-nutrition-model_2.0", success.modelId)
        assertEquals("", capturedPrompt)
        assertEquals(false, capturedGrounding)
        assertFalse(success.groundingUsed)
        assertTrue(capturedHasImage)
        assertEquals(1, imagePreprocessor.callCount)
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
        try {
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
        } finally {
            client.close()
        }
    }

    @Test
    fun successAndAllClientFailuresRecordUsageInAiUsageLogs() = runBlocking {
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
        try {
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

            // 2. 401 Unauthorized
            nextResponseStatus = HttpStatusCode.Unauthorized
            nextResponseBody = """{"error":{"code":401,"message":"API key invalid"}}"""
            val unauthorizedOutcome = useCase(prompt = "Toast", imageUri = null) as EstimateMealByokOutcome.Failure.ClientFailure
            assertTrue(unauthorizedOutcome.error is GeminiClientError.Unauthorized)
            assertEquals("gemini-3.6-flash", unauthorizedOutcome.modelId)

            // 3. 429 RateLimited
            nextResponseStatus = HttpStatusCode.TooManyRequests
            nextResponseBody = """{"error":{"code":429,"message":"Quota exceeded"}}"""
            val rateLimitedOutcome = useCase(prompt = "Salad", imageUri = null) as EstimateMealByokOutcome.Failure.ClientFailure
            assertTrue(rateLimitedOutcome.error is GeminiClientError.RateLimited)

            // 4. 503 ServerError
            nextResponseStatus = HttpStatusCode.ServiceUnavailable
            nextResponseBody = """{"error":{"code":503,"message":"Down"}}"""
            val serverOutcome = useCase(prompt = "Soup", imageUri = null) as EstimateMealByokOutcome.Failure.ClientFailure
            assertTrue(serverOutcome.error is GeminiClientError.ServerError)

            // 5. 400 BadRequest
            nextResponseStatus = HttpStatusCode.BadRequest
            nextResponseBody = """{"error":{"code":400,"message":"Bad request"}}"""
            val badReqOutcome = useCase(prompt = "Tea", imageUri = null) as EstimateMealByokOutcome.Failure.ClientFailure
            assertTrue(badReqOutcome.error is GeminiClientError.BadRequest)

            // 6. MalformedResponse
            nextResponseStatus = HttpStatusCode.OK
            nextResponseBody = """{"candidates":[{"content":{"parts":[{"text":"not-json"}]}}]}"""
            val malformedOutcome = useCase(prompt = "Cake", imageUri = null) as EstimateMealByokOutcome.Failure.ClientFailure
            assertTrue(malformedOutcome.error is GeminiClientError.MalformedResponse)

            assertEquals(
                AiUsageSummary(totalCount = 6, successCount = 1, failureCount = 5),
                aiUsageRepository.observeUsage(AiSource.CLOUD_BYOK).first(),
            )
        } finally {
            client.close()
        }

        // 7. NetworkError
        val networkErrorUseCase = EstimateMealWithByokUseCase(
            apiKeyStore = FakeApiKeyStore("valid-key-123"),
            userPreferencesStore = userPreferencesStore,
            imagePreprocessor = FakeImagePreprocessor(),
            geminiCloudClient = object : GeminiCloudClient {
                override suspend fun estimateMeal(
                    modelId: String,
                    apiKey: String,
                    prompt: String,
                    image: EncodedMealImage?,
                    enableGoogleSearchGrounding: Boolean,
                ): GeminiEstimateResult = GeminiEstimateResult.Failure(GeminiClientError.NetworkError("Offline"))

                override suspend fun testConnection(
                    modelId: String,
                    apiKey: String,
                ): GeminiTestConnectionResult = GeminiTestConnectionResult.Success
            },
            aiUsageRepository = aiUsageRepository,
        )
        val networkOutcome = networkErrorUseCase(prompt = "Pasta", imageUri = null) as EstimateMealByokOutcome.Failure.ClientFailure
        assertTrue(networkOutcome.error is GeminiClientError.NetworkError)
        assertEquals(
            AiUsageSummary(totalCount = 7, successCount = 1, failureCount = 6),
            aiUsageRepository.observeUsage(AiSource.CLOUD_BYOK).first(),
        )
    }

    @Test
    fun clientCancellationPropagatesWithoutRecordingUsage_andRecordUsageErrorPropagates() = runBlocking {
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

        val cancellingUseCase = EstimateMealWithByokUseCase(
            apiKeyStore = FakeApiKeyStore("valid-key"),
            userPreferencesStore = userPreferencesStore,
            imagePreprocessor = FakeImagePreprocessor(),
            geminiCloudClient = cancellingClient,
            aiUsageRepository = aiUsageRepository,
        )

        try {
            cancellingUseCase(prompt = "Coffee", imageUri = null)
            fail("Expected CancellationException to propagate")
        } catch (_: CancellationException) {
            // Expected
        }

        assertEquals(
            AiUsageSummary(totalCount = 0, successCount = 0, failureCount = 0),
            aiUsageRepository.observeUsage(AiSource.CLOUD_BYOK).first(),
        )

        // If recordUsage throws, it propagates instead of silently returning Success
        val throwingRepo = object : AiUsageRepository {
            override suspend fun recordUsage(engine: AiSource, success: Boolean): Long {
                throw IllegalStateException("DB write failed")
            }

            override fun observeUsage(engine: AiSource): Flow<AiUsageSummary> =
                MutableStateFlow(AiUsageSummary(0, 0, 0))
        }
        val throwingUseCase = EstimateMealWithByokUseCase(
            apiKeyStore = FakeApiKeyStore("valid-key"),
            userPreferencesStore = userPreferencesStore,
            imagePreprocessor = FakeImagePreprocessor(),
            geminiCloudClient = object : GeminiCloudClient {
                override suspend fun estimateMeal(
                    modelId: String,
                    apiKey: String,
                    prompt: String,
                    image: EncodedMealImage?,
                    enableGoogleSearchGrounding: Boolean,
                ): GeminiEstimateResult = GeminiEstimateResult.Success(
                    ParsedMealResult(listOf(ParsedFoodItem("Egg", 50.0, 72.0, 6.0, 0.4, 4.8))),
                )

                override suspend fun testConnection(
                    modelId: String,
                    apiKey: String,
                ): GeminiTestConnectionResult = GeminiTestConnectionResult.Success
            },
            aiUsageRepository = throwingRepo,
        )
        try {
            throwingUseCase(prompt = "Egg", imageUri = null)
            fail("Expected IllegalStateException from recordUsage to propagate")
        } catch (e: IllegalStateException) {
            assertEquals("DB write failed", e.message)
        }
    }
}
