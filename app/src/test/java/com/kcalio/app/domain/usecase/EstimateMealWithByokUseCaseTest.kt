package com.kcalio.app.domain.usecase

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.kcalio.app.data.ai.ByokAiClient
import com.kcalio.app.data.ai.ByokClientError
import com.kcalio.app.data.ai.ByokEstimateResult
import com.kcalio.app.data.ai.ByokGeminiRestClient
import com.kcalio.app.data.ai.ByokRequestConfig
import com.kcalio.app.data.ai.ByokTestConnectionResult
import com.kcalio.app.data.ai.EncodedMealImage
import com.kcalio.app.data.ai.ImagePreprocessor
import com.kcalio.app.data.local.preferences.UserPreferencesStore
import com.kcalio.app.data.local.security.ApiKeyStatus
import com.kcalio.app.data.local.security.ApiKeyStore
import com.kcalio.app.data.local.user.UserDatabase
import com.kcalio.app.data.local.user.UserDatabaseHolder
import com.kcalio.app.data.repository.AiUsageRepository
import com.kcalio.app.data.repository.RoomAiUsageRepository
import com.kcalio.app.domain.model.AiProviderPreset
import com.kcalio.app.domain.model.AiProviderProtocol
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
import kotlinx.coroutines.flow.map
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

    private class FakeApiKeyStore(initialGeminiKey: String? = null) : ApiKeyStore {
        private val keys = MutableStateFlow(
            buildMap {
                initialGeminiKey?.trim()?.takeIf { it.isNotEmpty() }?.let {
                    put(AiProviderPreset.GEMINI, it)
                }
            },
        )

        override fun statusFor(provider: AiProviderPreset): Flow<ApiKeyStatus> =
            keys.map { map ->
                val v = map[provider]
                ApiKeyStatus(isConfigured = !v.isNullOrBlank(), maskedPreview = null)
            }

        override suspend fun getApiKey(provider: AiProviderPreset): String? = keys.value[provider]
        override suspend fun hasApiKey(provider: AiProviderPreset): Boolean = !keys.value[provider].isNullOrBlank()
        override suspend fun saveApiKey(provider: AiProviderPreset, rawKey: String) {
            keys.value = keys.value + (provider to rawKey.trim())
        }

        override suspend fun clearApiKey(provider: AiProviderPreset) {
            keys.value = keys.value - provider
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
                apiKeyStore = FakeApiKeyStore(initialGeminiKey = null),
                userPreferencesStore = userPreferencesStore,
                imagePreprocessor = imagePreprocessor,
                byokAiClient = client,
                aiUsageRepository = aiUsageRepository,
            )

            val validationOutcome = missingUseCase(prompt = "   ", imageUri = null)
            assertTrue(validationOutcome is EstimateMealByokOutcome.Failure.ValidationError)

            val missingKeyOutcome = missingUseCase(prompt = "2 scrambled eggs", imageUri = "content://photo/1")
            assertTrue(missingKeyOutcome is EstimateMealByokOutcome.Failure.MissingApiKey)

            val whitespaceKeyUseCase = EstimateMealWithByokUseCase(
                apiKeyStore = FakeApiKeyStore(initialGeminiKey = "   \t\n  "),
                userPreferencesStore = userPreferencesStore,
                imagePreprocessor = imagePreprocessor,
                byokAiClient = client,
                aiUsageRepository = aiUsageRepository,
            )
            val whitespaceKeyOutcome = whitespaceKeyUseCase(prompt = "2 scrambled eggs", imageUri = "content://photo/1")
            assertTrue(whitespaceKeyOutcome is EstimateMealByokOutcome.Failure.MissingApiKey)

            // Invalid endpoint (CUSTOM with empty baseUrl) fails validation before image prep or network
            userPreferencesStore.selectProviderPreset(AiProviderPreset.CUSTOM)
            val invalidEndpointOutcome = missingUseCase(prompt = "2 scrambled eggs", imageUri = "content://photo/1")
            assertTrue(invalidEndpointOutcome is EstimateMealByokOutcome.Failure.ValidationError)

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

        var capturedConfig: ByokRequestConfig? = null
        var capturedPrompt = ""
        var capturedHasImage = false
        val fakeClient = object : ByokAiClient {
            override suspend fun estimateMeal(
                config: ByokRequestConfig,
                prompt: String,
                image: EncodedMealImage?,
            ): ByokEstimateResult {
                capturedConfig = config
                capturedPrompt = prompt
                capturedHasImage = image != null
                return ByokEstimateResult.Success(
                    ParsedMealResult(
                        items = listOf(
                            ParsedFoodItem("Ramen", 400.0, 520.0, 22.0, 68.0, 16.0),
                        ),
                    ),
                )
            }

            override suspend fun testConnection(config: ByokRequestConfig): ByokTestConnectionResult =
                ByokTestConnectionResult.Success
        }
        val imagePreprocessor = FakeImagePreprocessor()
        val useCase = EstimateMealWithByokUseCase(
            apiKeyStore = FakeApiKeyStore("valid-key-123"),
            userPreferencesStore = userPreferencesStore,
            imagePreprocessor = imagePreprocessor,
            byokAiClient = fakeClient,
            aiUsageRepository = aiUsageRepository,
        )

        val outcome = useCase(prompt = "   ", imageUri = "  content://photo/ramen.jpg  ")
        assertTrue(outcome is EstimateMealByokOutcome.Success)
        val success = outcome as EstimateMealByokOutcome.Success
        assertEquals("custom-nutrition-model_2.0", capturedConfig?.modelId)
        assertEquals("custom-nutrition-model_2.0", success.modelId)
        assertEquals("", capturedPrompt)
        assertEquals(false, capturedConfig?.enableGoogleSearchGrounding)
        assertFalse(success.groundingUsed)
        assertTrue(capturedHasImage)
        assertEquals(1, imagePreprocessor.callCount)
    }

    @Test
    fun keylessOllamaAndNonGeminiGroundingSuppressionPropagateCorrectByokRequestConfig() = runBlocking {
        var capturedConfig: ByokRequestConfig? = null
        val fakeClient = object : ByokAiClient {
            override suspend fun estimateMeal(
                config: ByokRequestConfig,
                prompt: String,
                image: EncodedMealImage?,
            ): ByokEstimateResult {
                capturedConfig = config
                return ByokEstimateResult.Success(
                    ParsedMealResult(listOf(ParsedFoodItem("Oats", 200.0, 150.0, 5.0, 27.0, 3.0))),
                )
            }

            override suspend fun testConnection(config: ByokRequestConfig): ByokTestConnectionResult =
                ByokTestConnectionResult.Success
        }
        val useCase = EstimateMealWithByokUseCase(
            apiKeyStore = FakeApiKeyStore(initialGeminiKey = "AIzaGeminiKeyOnly"),
            userPreferencesStore = userPreferencesStore,
            imagePreprocessor = FakeImagePreprocessor(),
            byokAiClient = fakeClient,
            aiUsageRepository = aiUsageRepository,
        )

        // Stored grounding=true + OLLAMA_LOCAL with no key -> succeeds with groundingUsed=false and requiresApiKey=false
        userPreferencesStore.setGoogleSearchGroundingEnabled(true)
        userPreferencesStore.selectProviderPreset(AiProviderPreset.OLLAMA_LOCAL)
        val outcome = useCase(prompt = "Oatmeal")
        assertTrue(outcome is EstimateMealByokOutcome.Success)
        val success = outcome as EstimateMealByokOutcome.Success
        assertFalse(success.groundingUsed)
        assertEquals(AiProviderPreset.OLLAMA_LOCAL.defaultModelId, success.modelId)

        val config = capturedConfig!!
        assertEquals(AiProviderProtocol.OPENAI_COMPATIBLE, config.protocol)
        assertEquals("http://127.0.0.1:11434/v1", config.baseUrl)
        assertEquals("", config.apiKey)
        assertTrue(config.allowLocalHttp)
        assertFalse(config.requiresApiKey)
        assertFalse(config.enableGoogleSearchGrounding)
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
            val apiKeyStore = FakeApiKeyStore(initialGeminiKey = "valid-key")

            for (exception in listOf(
                SecurityException("Permission denied"),
                FileNotFoundException("Not found"),
            )) {
                val useCase = EstimateMealWithByokUseCase(
                    apiKeyStore = apiKeyStore,
                    userPreferencesStore = userPreferencesStore,
                    imagePreprocessor = FakeImagePreprocessor { throw exception },
                    byokAiClient = client,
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

            val cancellingUseCase = EstimateMealWithByokUseCase(
                apiKeyStore = apiKeyStore,
                userPreferencesStore = userPreferencesStore,
                imagePreprocessor = FakeImagePreprocessor { throw CancellationException("cancelled") },
                byokAiClient = client,
                aiUsageRepository = aiUsageRepository,
            )
            try {
                cancellingUseCase(prompt = "Lunch", imageUri = "content://photo/cancel")
                fail("Expected CancellationException to propagate")
            } catch (_: CancellationException) {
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
                byokAiClient = client,
                aiUsageRepository = aiUsageRepository,
            )

            val successOutcome = useCase(prompt = "Salmon poke bowl", imageUri = "content://photo/1")
            assertTrue(successOutcome is EstimateMealByokOutcome.Success)
            val success = successOutcome as EstimateMealByokOutcome.Success
            assertEquals("gemini-3.6-flash", success.modelId)
            assertTrue(success.groundingUsed)
            assertEquals("Salmon Bowl", success.result.items.single().name)
            assertEquals(ConfidenceLevel.HIGH, success.result.items.single().confidence)

            nextResponseStatus = HttpStatusCode.Unauthorized
            nextResponseBody = """{"error":{"code":401,"message":"API key invalid"}}"""
            val unauthorizedOutcome = useCase(prompt = "Toast", imageUri = null) as EstimateMealByokOutcome.Failure.ClientFailure
            assertTrue(unauthorizedOutcome.error is ByokClientError.Unauthorized)
            assertEquals("gemini-3.6-flash", unauthorizedOutcome.modelId)

            nextResponseStatus = HttpStatusCode.TooManyRequests
            nextResponseBody = """{"error":{"code":429,"message":"Quota exceeded"}}"""
            val rateLimitedOutcome = useCase(prompt = "Salad", imageUri = null) as EstimateMealByokOutcome.Failure.ClientFailure
            assertTrue(rateLimitedOutcome.error is ByokClientError.RateLimited)

            nextResponseStatus = HttpStatusCode.ServiceUnavailable
            nextResponseBody = """{"error":{"code":503,"message":"Down"}}"""
            val serverOutcome = useCase(prompt = "Soup", imageUri = null) as EstimateMealByokOutcome.Failure.ClientFailure
            assertTrue(serverOutcome.error is ByokClientError.ServerError)

            nextResponseStatus = HttpStatusCode.BadRequest
            nextResponseBody = """{"error":{"code":400,"message":"Bad request"}}"""
            val badReqOutcome = useCase(prompt = "Tea", imageUri = null) as EstimateMealByokOutcome.Failure.ClientFailure
            assertTrue(badReqOutcome.error is ByokClientError.BadRequest)

            nextResponseStatus = HttpStatusCode.OK
            nextResponseBody = """{"candidates":[{"content":{"parts":[{"text":"not-json"}]}}]}"""
            val malformedOutcome = useCase(prompt = "Cake", imageUri = null) as EstimateMealByokOutcome.Failure.ClientFailure
            assertTrue(malformedOutcome.error is ByokClientError.MalformedResponse)

            assertEquals(
                AiUsageSummary(totalCount = 6, successCount = 1, failureCount = 5),
                aiUsageRepository.observeUsage(AiSource.CLOUD_BYOK).first(),
            )
        } finally {
            client.close()
        }

        val networkErrorUseCase = EstimateMealWithByokUseCase(
            apiKeyStore = FakeApiKeyStore("valid-key-123"),
            userPreferencesStore = userPreferencesStore,
            imagePreprocessor = FakeImagePreprocessor(),
            byokAiClient = object : ByokAiClient {
                override suspend fun estimateMeal(
                    config: ByokRequestConfig,
                    prompt: String,
                    image: EncodedMealImage?,
                ): ByokEstimateResult = ByokEstimateResult.Failure(ByokClientError.NetworkError("Offline"))

                override suspend fun testConnection(config: ByokRequestConfig): ByokTestConnectionResult =
                    ByokTestConnectionResult.Success
            },
            aiUsageRepository = aiUsageRepository,
        )
        val networkOutcome = networkErrorUseCase(prompt = "Pasta", imageUri = null) as EstimateMealByokOutcome.Failure.ClientFailure
        assertTrue(networkOutcome.error is ByokClientError.NetworkError)
        assertEquals(
            AiUsageSummary(totalCount = 7, successCount = 1, failureCount = 6),
            aiUsageRepository.observeUsage(AiSource.CLOUD_BYOK).first(),
        )
    }

    @Test
    fun clientCancellationPropagatesWithoutRecordingUsage_andRecordUsageErrorPropagates() = runBlocking {
        val cancellingClient = object : ByokAiClient {
            override suspend fun estimateMeal(
                config: ByokRequestConfig,
                prompt: String,
                image: EncodedMealImage?,
            ): ByokEstimateResult {
                throw CancellationException("Cancelled mid-flight")
            }

            override suspend fun testConnection(config: ByokRequestConfig): ByokTestConnectionResult =
                ByokTestConnectionResult.Success
        }

        val cancellingUseCase = EstimateMealWithByokUseCase(
            apiKeyStore = FakeApiKeyStore("valid-key"),
            userPreferencesStore = userPreferencesStore,
            imagePreprocessor = FakeImagePreprocessor(),
            byokAiClient = cancellingClient,
            aiUsageRepository = aiUsageRepository,
        )

        try {
            cancellingUseCase(prompt = "Coffee", imageUri = null)
            fail("Expected CancellationException to propagate")
        } catch (_: CancellationException) {
        }

        assertEquals(
            AiUsageSummary(totalCount = 0, successCount = 0, failureCount = 0),
            aiUsageRepository.observeUsage(AiSource.CLOUD_BYOK).first(),
        )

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
            byokAiClient = object : ByokAiClient {
                override suspend fun estimateMeal(
                    config: ByokRequestConfig,
                    prompt: String,
                    image: EncodedMealImage?,
                ): ByokEstimateResult = ByokEstimateResult.Success(
                    ParsedMealResult(listOf(ParsedFoodItem("Egg", 50.0, 72.0, 6.0, 0.4, 4.8))),
                )

                override suspend fun testConnection(config: ByokRequestConfig): ByokTestConnectionResult =
                    ByokTestConnectionResult.Success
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
