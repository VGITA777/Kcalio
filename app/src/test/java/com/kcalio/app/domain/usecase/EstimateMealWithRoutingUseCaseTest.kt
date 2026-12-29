package com.kcalio.app.domain.usecase

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.kcalio.app.data.ai.AiRoutingEngine
import com.kcalio.app.data.ai.EncodedMealImage
import com.kcalio.app.data.ai.GeminiClientError
import com.kcalio.app.data.ai.GeminiCloudClient
import com.kcalio.app.data.ai.GeminiEstimateResult
import com.kcalio.app.data.ai.GeminiNanoClient
import com.kcalio.app.data.ai.GeminiTestConnectionResult
import com.kcalio.app.data.ai.ImagePreprocessor
import com.kcalio.app.data.ai.NanoDownloadEvent
import com.kcalio.app.data.ai.NanoImagePreprocessor
import com.kcalio.app.data.ai.NanoMealImage
import com.kcalio.app.data.ai.NanoParsedFoodItem
import com.kcalio.app.data.ai.NanoParsedMealResult
import com.kcalio.app.data.ai.NanoPromptGateway
import com.kcalio.app.data.ai.NetworkMonitor
import com.kcalio.app.data.local.preferences.UserPreferencesStore
import com.kcalio.app.data.local.security.ApiKeyStatus
import com.kcalio.app.data.local.security.ApiKeyStore
import com.kcalio.app.data.local.user.UserDatabaseHolder
import com.kcalio.app.data.repository.RoomAiUsageRepository
import com.kcalio.app.domain.model.AiEstimateOutcome
import com.kcalio.app.domain.model.AiFallbackReason
import com.kcalio.app.domain.model.AiSource
import com.kcalio.app.domain.model.NanoFeatureStatus
import com.kcalio.app.domain.model.ParsedFoodItem
import com.kcalio.app.domain.model.ParsedMealResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class EstimateMealWithRoutingUseCaseTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun invoke_forwardsPromptAndNullableImageUriAndPreservesOutcomes() = runBlocking {
        var lastPrompt: String? = null
        var lastImage: EncodedMealImage? = null
        var nextCloudResult: GeminiEstimateResult = GeminiEstimateResult.Success(
            ParsedMealResult(
                items = listOf(
                    ParsedFoodItem(
                        name = "Cloud Bowl",
                        estimatedGrams = 250.0,
                        kcal = 380.0,
                        proteinG = 22.0,
                        carbsG = 40.0,
                        fatG = 14.0,
                    ),
                ),
            ),
        )
        val receivedImageUris = mutableListOf<String>()

        val harness = createHarness(
            cloudHandler = { prompt, image ->
                lastPrompt = prompt
                lastImage = image
                nextCloudResult
            },
            onCloudImageUri = { receivedImageUris.add(it) },
        )
        try {
            // Text-only (null imageUri)
            val textOutcome = harness.useCase(prompt = "Rice bowl", imageUri = null)
            assertTrue(textOutcome is AiEstimateOutcome.Success)
            val textSuccess = textOutcome as AiEstimateOutcome.Success
            assertEquals(AiSource.CLOUD_BYOK, textSuccess.engineUsed)
            assertEquals("Cloud Bowl", textSuccess.result.items.single().name)
            assertEquals("Rice bowl", lastPrompt)
            assertNull(lastImage)
            assertTrue(receivedImageUris.isEmpty())

            // Non-null imageUri forwarded to preprocessor and cloud client
            val imageOutcome = harness.useCase(prompt = "Salad", imageUri = "content://photo/1")
            assertTrue(imageOutcome is AiEstimateOutcome.Success)
            assertEquals("Salad", lastPrompt)
            assertEquals(listOf("content://photo/1"), receivedImageUris)
            assertTrue(lastImage != null)

            // UnauthorizedKeyError outcome preserved unchanged
            nextCloudResult = GeminiEstimateResult.Failure(
                GeminiClientError.Unauthorized(statusCode = 401, message = "Invalid key"),
            )
            val unauthOutcome = harness.useCase(prompt = "Soup", imageUri = null)
            assertTrue(unauthOutcome is AiEstimateOutcome.UnauthorizedKeyError)
            val unauth = unauthOutcome as AiEstimateOutcome.UnauthorizedKeyError
            assertEquals(401, unauth.statusCode)
            assertTrue(unauth.canFallbackToNano)
        } finally {
            harness.close()
        }
    }

    @Test
    fun useExplicitNanoFallback_forwardsPromptAndNullableImageUriAndPreservesOutcome() = runBlocking {
        val nanoImageUris = mutableListOf<String>()
        val nanoPrompts = mutableListOf<String>()
        val nanoImagesPresent = mutableListOf<Boolean>()

        val harness = createHarness(
            cloudHandler = { _, _ -> error("Cloud must not be called for explicit Nano fallback") },
            onNanoImageUri = { nanoImageUris.add(it) },
            onNanoCall = { prompt, hasImage ->
                nanoPrompts.add(prompt)
                nanoImagesPresent.add(hasImage)
            },
        )
        try {
            // Null imageUri
            val textOutcome = harness.useCase.useExplicitNanoFallback(prompt = "Oatmeal", imageUri = null)
            assertTrue(textOutcome is AiEstimateOutcome.Success)
            val textSuccess = textOutcome as AiEstimateOutcome.Success
            assertEquals(AiSource.ON_DEVICE_NANO, textSuccess.engineUsed)
            assertEquals(AiFallbackReason.EXPLICIT_USER_AFTER_UNAUTHORIZED, textSuccess.fallbackReason)

            // Non-null imageUri
            val imgOutcome = harness.useCase.useExplicitNanoFallback(prompt = "Sandwich", imageUri = "content://photo/2")
            assertTrue(imgOutcome is AiEstimateOutcome.Success)
            val imgSuccess = imgOutcome as AiEstimateOutcome.Success
            assertEquals(AiSource.ON_DEVICE_NANO, imgSuccess.engineUsed)
            assertEquals(AiFallbackReason.EXPLICIT_USER_AFTER_UNAUTHORIZED, imgSuccess.fallbackReason)

            assertEquals(listOf("Oatmeal", "Sandwich"), nanoPrompts)
            assertEquals(listOf(false, true), nanoImagesPresent)
            assertEquals(listOf("content://photo/2"), nanoImageUris)
        } finally {
            harness.close()
        }
    }

    private inner class Harness(
        val useCase: EstimateMealWithRoutingUseCase,
        private val nanoClient: GeminiNanoClient,
        private val prefsScope: CoroutineScope,
        private val userDb: com.kcalio.app.data.local.user.UserDatabase,
    ) {
        suspend fun close() {
            nanoClient.close()
            prefsScope.coroutineContext.job.cancelAndJoin()
            userDb.close()
        }
    }

    private fun createHarness(
        cloudHandler: suspend (String, EncodedMealImage?) -> GeminiEstimateResult,
        onCloudImageUri: (String) -> Unit = {},
        onNanoImageUri: (String) -> Unit = {},
        onNanoCall: (String, Boolean) -> Unit = { _, _ -> },
    ): Harness {
        val userDb = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        val prefsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val prefsStore = UserPreferencesStore(
            PreferenceDataStoreFactory.create(
                scope = prefsScope,
                produceFile = { File(tempFolder.newFolder(), "usecase_routing.preferences_pb") },
            ),
        )
        val networkMonitor = object : NetworkMonitor {
            override val isOnline: StateFlow<Boolean> = MutableStateFlow(true)
        }
        val apiKeyStore = object : ApiKeyStore {
            override val status: Flow<ApiKeyStatus> = MutableStateFlow(ApiKeyStatus(true, "••••1234"))
            override suspend fun getApiKey(): String = "AIzaTestKey1234"
            override suspend fun hasApiKey(): Boolean = true
            override suspend fun saveApiKey(rawKey: String) = Unit
            override suspend fun clearApiKey() = Unit
        }
        val gateway = object : NanoPromptGateway {
            override suspend fun checkStatus(): NanoFeatureStatus = NanoFeatureStatus.AVAILABLE
            override fun download(): Flow<NanoDownloadEvent> = emptyFlow()
            override suspend fun warmup() = Unit
            override suspend fun supportsStructuredOutput(): Boolean = true
            override suspend fun generateStructuredMeal(
                prompt: String,
                image: NanoMealImage?,
            ): NanoParsedMealResult {
                onNanoCall(prompt, image != null)
                return NanoParsedMealResult(
                    items = listOf(
                        NanoParsedFoodItem(
                            name = "Nano Fallback Item",
                            estimatedGrams = 150.0,
                            kcal = 220.0,
                            proteinG = 12.0,
                            carbsG = 24.0,
                            fatG = 8.0,
                            assumptions = "On-device estimate",
                            confidence = "MEDIUM",
                        ),
                    ),
                )
            }

            override suspend fun generateTextMeal(prompt: String, image: NanoMealImage?): String = "{}"
            override fun close() = Unit
        }
        val nanoClient = GeminiNanoClient(
            gatewayFactory = { gateway },
            isAppInForeground = { true },
            ioDispatcher = Dispatchers.IO,
        )
        val cloudClient = object : GeminiCloudClient {
            override suspend fun estimateMeal(
                modelId: String,
                apiKey: String,
                prompt: String,
                image: EncodedMealImage?,
                enableGoogleSearchGrounding: Boolean,
            ): GeminiEstimateResult = cloudHandler(prompt, image)

            override suspend fun testConnection(
                modelId: String,
                apiKey: String,
            ): GeminiTestConnectionResult = GeminiTestConnectionResult.Success
        }
        val imagePreprocessor = object : ImagePreprocessor {
            override suspend fun prepareImage(uriString: String): EncodedMealImage {
                onCloudImageUri(uriString)
                return EncodedMealImage("image/jpeg", "ZmFrZQ==", 200, 200, 64)
            }
        }
        val nanoImagePreprocessor = object : NanoImagePreprocessor {
            override suspend fun prepareImageForNano(uriString: String): NanoMealImage {
                onNanoImageUri(uriString)
                return object : NanoMealImage {
                    override fun close() = Unit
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
            aiUsageRepository = RoomAiUsageRepository(userDb),
        )
        return Harness(
            useCase = EstimateMealWithRoutingUseCase(engine),
            nanoClient = nanoClient,
            prefsScope = prefsScope,
            userDb = userDb,
        )
    }
}
