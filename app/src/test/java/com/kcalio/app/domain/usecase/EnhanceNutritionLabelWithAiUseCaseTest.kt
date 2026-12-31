package com.kcalio.app.domain.usecase

import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.kcalio.app.data.ai.AiRoutingEngine
import com.kcalio.app.data.ai.ByokAiClient
import com.kcalio.app.data.ai.ByokEstimateResult
import com.kcalio.app.data.ai.ByokRequestConfig
import com.kcalio.app.data.ai.ByokTestConnectionResult
import com.kcalio.app.data.ai.EncodedMealImage
import com.kcalio.app.data.ai.GeminiNanoClient
import com.kcalio.app.data.ai.ImagePreprocessor
import com.kcalio.app.data.ai.MultiProviderByokClient
import com.kcalio.app.data.ai.NanoDownloadEvent
import com.kcalio.app.data.ai.NanoImagePreprocessor
import com.kcalio.app.data.ai.NanoMealImage
import com.kcalio.app.data.ai.NanoPromptGateway
import com.kcalio.app.data.ai.NetworkMonitor
import com.kcalio.app.data.local.preferences.UserPreferencesStore
import com.kcalio.app.data.local.security.ApiKeyStatus
import com.kcalio.app.data.local.security.ApiKeyStore
import com.kcalio.app.data.local.user.UserDatabase
import com.kcalio.app.data.local.user.UserDatabaseHolder
import com.kcalio.app.data.repository.RoomAiUsageRepository
import com.kcalio.app.domain.model.AiProviderPreset
import com.kcalio.app.domain.model.AiRoutingMode
import com.kcalio.app.domain.model.ConfidenceLevel
import com.kcalio.app.domain.model.FieldParseConfidence
import com.kcalio.app.domain.model.NanoFeatureStatus
import com.kcalio.app.domain.model.NutritionLabelBasis
import com.kcalio.app.domain.model.ParsedFoodItem
import com.kcalio.app.domain.model.ParsedMealResult
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class EnhanceNutritionLabelWithAiUseCaseTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun perServingCloudSuccess_extractsFieldsBrandNameAndCleansTempFile() = runBlocking {
        var seenImageUri: String? = null
        var fileExistedDuringCall = false
        val harness = createHarness(
            cloudHandler = {
                respond(
                    content = geminiEnvelope(
                        """{"items":[{"name":"Protein Bar","estimatedGrams":60.0,"kcal":220.0,"proteinG":20.0,"carbsG":22.0,"fatG":7.0,"servingQuantity":1.0,"servingUnit":"bars","assumptions":"Brand: FitCo; per bar","confidence":"HIGH"}]}""",
                    ),
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            },
            onCloudImageUri = { uri ->
                seenImageUri = uri
                val path = uri.removePrefix("file://")
                fileExistedDuringCall = File(path).isFile && File(path).length() > 0L
            },
        )
        try {
            val result = harness.useCase(harness.dummyBitmap)

            assertTrue("Expected Success, got $result", result is EnhanceLabelResult.Success)
            val success = result as EnhanceLabelResult.Success
            assertEquals("Protein Bar", success.suggestedName)
            assertEquals("FitCo", success.suggestedBrand)
            assertEquals(NutritionLabelBasis.PER_SERVING, success.label.basis)
            assertEquals(1.0, success.label.servingQuantity!!, 1e-6)
            assertEquals("bar", success.label.servingUnit)
            assertEquals(60.0, success.label.servingGrams!!, 1e-6)
            assertEquals(220.0, success.label.kcal.value!!, 1e-6)
            assertEquals(FieldParseConfidence.HIGH, success.label.kcal.confidence)
            assertEquals(20.0, success.label.proteinG.value!!, 1e-6)
            assertEquals(22.0, success.label.carbsG.value!!, 1e-6)
            assertEquals(7.0, success.label.fatG.value!!, 1e-6)
            assertNull(success.label.atwaterMismatchWarning)

            assertTrue(fileExistedDuringCall)
            assertNotNull(seenImageUri)
            assertEquals(0, harness.aiImagesDir().listFiles().orEmpty().size)
        } finally {
            harness.close()
        }
    }

    @Test
    fun per100gLabelWithGenericName_setsPer100gBasisAndOmitsGenericName() = runBlocking {
        val harness = createHarness(
            cloudHandler = {
                respond(
                    content = geminiEnvelope(
                        """{"items":[{"name":"Nutrition label","estimatedGrams":100.0,"kcal":380.0,"proteinG":13.0,"carbsG":68.0,"fatG":7.0,"servingQuantity":null,"servingUnit":null,"assumptions":"Values per 100g; Brand: Unknown","confidence":"MEDIUM"}]}""",
                    ),
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            },
        )
        try {
            val result = harness.useCase(harness.dummyBitmap) as EnhanceLabelResult.Success
            assertEquals(NutritionLabelBasis.PER_100G, result.label.basis)
            assertNull(result.label.servingQuantity)
            assertNull(result.label.servingUnit)
            assertNull(result.label.servingGrams)
            assertEquals(380.0, result.label.kcal.value!!, 1e-6)
            assertEquals(FieldParseConfidence.MEDIUM, result.label.kcal.confidence)
            assertNull(result.suggestedName)
            assertNull(result.suggestedBrand)
            assertEquals(0, harness.aiImagesDir().listFiles().orEmpty().size)
        } finally {
            harness.close()
        }
    }

    @Test
    fun multiItemAggregationAndAtwaterMismatchWarning_computedCorrectly() = runBlocking {
        val harness = createHarness(
            cloudHandler = {
                respond(
                    content = geminiEnvelope(
                        """{"items":[{"name":"Toast","estimatedGrams":30.0,"kcal":450.0,"proteinG":5.0,"carbsG":10.0,"fatG":2.0,"servingQuantity":1.0,"servingUnit":"slice","assumptions":"Slice 1","confidence":"HIGH"},{"name":"Toast","estimatedGrams":30.0,"kcal":150.0,"proteinG":5.0,"carbsG":10.0,"fatG":2.0,"servingQuantity":1.0,"servingUnit":"slice","assumptions":"Slice 2","confidence":"LOW"}]}""",
                    ),
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            },
        )
        try {
            val result = harness.useCase(harness.dummyBitmap) as EnhanceLabelResult.Success
            // Totals: grams=60, kcal=600, P=10, C=20, F=4 -> Atwater expected = 40+80+36 = 156
            assertEquals(60.0, result.label.servingGrams!!, 1e-6)
            assertEquals("slice", result.label.servingUnit)
            assertEquals(600.0, result.label.kcal.value!!, 1e-6)
            assertEquals(10.0, result.label.proteinG.value!!, 1e-6)
            assertEquals(20.0, result.label.carbsG.value!!, 1e-6)
            assertEquals(4.0, result.label.fatG.value!!, 1e-6)
            assertEquals(FieldParseConfidence.LOW, result.label.kcal.confidence)
            assertEquals(FieldParseConfidence.LOW, result.label.proteinG.confidence)
            assertNotNull(result.label.atwaterMismatchWarning)
            assertTrue(result.label.atwaterMismatchWarning!!.contains("600"))
        } finally {
            harness.close()
        }
    }

    @Test
    fun offlineAutoFallbackToNano_returnsSuccessAndDeletesTempFile() = runBlocking {
        val harness = createHarness(
            initialOnline = false,
            cloudHandler = { error("Cloud must not be called offline") },
            nanoResult = ParsedMealResult(
                items = listOf(
                    ParsedFoodItem(
                        name = "Cheddar Cheese",
                        estimatedGrams = 28.0,
                        kcal = 110.0,
                        proteinG = 7.0,
                        carbsG = 1.0,
                        fatG = 9.0,
                        servingQuantity = 1.0,
                        servingUnit = "oz",
                        assumptions = "per 28g serving",
                        confidence = ConfidenceLevel.MEDIUM,
                    ),
                ),
            ),
        )
        try {
            val result = harness.useCase(harness.dummyBitmap)
            assertTrue("Expected Success via Nano fallback, got $result", result is EnhanceLabelResult.Success)
            val success = result as EnhanceLabelResult.Success
            assertEquals("Cheddar Cheese", success.suggestedName)
            assertEquals(NutritionLabelBasis.PER_SERVING, success.label.basis)
            assertEquals("oz", success.label.servingUnit)
            assertEquals(28.0, success.label.servingGrams!!, 1e-6)
            assertEquals(0, harness.aiImagesDir().listFiles().orEmpty().size)
        } finally {
            harness.close()
        }
    }

    @Test
    fun disabledUnauthorizedInvalidAndEncodeFailures_mapToTypedFailureAndCleanupTempFile() = runBlocking {
        // 1. writeBitmapJpeg returns false
        val encodeFailHarness = createHarness(
            writeBitmapOk = false,
            cloudHandler = { error("AI must not be called when JPEG encoding fails") },
        )
        try {
            val res = encodeFailHarness.useCase(encodeFailHarness.dummyBitmap) as EnhanceLabelResult.Failure
            assertFalse(res.requiresSettingsAction)
            assertEquals(0, encodeFailHarness.aiImagesDir().listFiles().orEmpty().size)
        } finally {
            encodeFailHarness.close()
        }

        // 2. Disabled AI mode -> requiresSettingsAction = true
        val disabledHarness = createHarness(cloudHandler = { error("AI disabled") })
        try {
            disabledHarness.prefsStore.setAiRoutingMode(AiRoutingMode.DISABLED)
            val res = disabledHarness.useCase(disabledHarness.dummyBitmap) as EnhanceLabelResult.Failure
            assertTrue(res.requiresSettingsAction)
            assertEquals(0, disabledHarness.aiImagesDir().listFiles().orEmpty().size)
        } finally {
            disabledHarness.close()
        }

        // 3. Unauthorized 401 -> requiresSettingsAction = true
        val unauthHarness = createHarness(
            cloudHandler = {
                respond(
                    content = """{"error":{"code":401,"message":"Invalid API key"}}""",
                    status = HttpStatusCode.Unauthorized,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            },
        )
        try {
            val res = unauthHarness.useCase(unauthHarness.dummyBitmap) as EnhanceLabelResult.Failure
            assertTrue(res.requiresSettingsAction)
            assertTrue(res.message.contains("Invalid API key"))
            assertEquals(0, unauthHarness.aiImagesDir().listFiles().orEmpty().size)
        } finally {
            unauthHarness.close()
        }

        // 4. Invalid AI items rejected by MultiProviderByokClient -> Failure without settings action
        val invalidItemsHarness = createHarness(
            cloudHandler = {
                respond(
                    content = geminiEnvelope("""{"items":[{"name":"Bad","estimatedGrams":0.0,"kcal":100.0,"proteinG":5.0,"carbsG":10.0,"fatG":2.0}]}"""),
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            },
        )
        try {
            val res = invalidItemsHarness.useCase(invalidItemsHarness.dummyBitmap) as EnhanceLabelResult.Failure
            assertFalse(res.requiresSettingsAction)
            assertTrue(res.message.contains("invalid portion grams", ignoreCase = true))
            assertEquals(0, invalidItemsHarness.aiImagesDir().listFiles().orEmpty().size)
        } finally {
            invalidItemsHarness.close()
        }

        // 5. EnhanceNutritionLabelWithAiUseCase.mapSuccessItems defensive guard on zero-gram/empty items
        val mapGuardHarness = createHarness(
            cloudHandler = { error("unreachable") },
            overrideByokClient = object : ByokAiClient {
                override suspend fun estimateMeal(
                    config: ByokRequestConfig,
                    prompt: String,
                    image: EncodedMealImage?,
                ): ByokEstimateResult = ByokEstimateResult.Success(
                    ParsedMealResult(
                        items = listOf(
                            ParsedFoodItem(
                                name = "Zero Grams",
                                estimatedGrams = 0.0,
                                kcal = 100.0,
                                proteinG = 5.0,
                                carbsG = 10.0,
                                fatG = 2.0,
                            ),
                        ),
                    ),
                )

                override suspend fun testConnection(config: ByokRequestConfig): ByokTestConnectionResult =
                    ByokTestConnectionResult.Success
            },
        )
        try {
            val res = mapGuardHarness.useCase(mapGuardHarness.dummyBitmap) as EnhanceLabelResult.Failure
            assertFalse(res.requiresSettingsAction)
            assertTrue(res.message.contains("valid nutrition", ignoreCase = true))
            assertEquals(0, mapGuardHarness.aiImagesDir().listFiles().orEmpty().size)
        } finally {
            mapGuardHarness.close()
        }
    }

    @Test
    fun cancellationException_propagatesAndStillDeletesTempImage() = runBlocking {
        val harness = createHarness(
            cloudHandler = { error("unreachable") },
            onCloudImageUri = { throw CancellationException("Cancelled by user") },
        )
        try {
            try {
                harness.useCase(harness.dummyBitmap)
                fail("Expected CancellationException to propagate")
            } catch (_: CancellationException) {
            }
            assertEquals(0, harness.aiImagesDir().listFiles().orEmpty().size)
        } finally {
            harness.close()
        }
    }

    @Test
    fun buildPrompt_appendsBoundedOcrTranscriptContextWhenProvided() {
        val baseOnly = EnhanceNutritionLabelWithAiUseCase.buildPrompt("   ")
        assertEquals(EnhanceNutritionLabelWithAiUseCase.NUTRITION_LABEL_EXTRACTION_PROMPT, baseOnly)

        val withOcr = EnhanceNutritionLabelWithAiUseCase.buildPrompt("Calories (kcal) 305\nProtein (g) 8")
        assertTrue(withOcr.contains("Calories (kcal) 305"))
        assertTrue(withOcr.contains("always verify directly against the image"))

        val veryLong = "x".repeat(3000)
        val clipped = EnhanceNutritionLabelWithAiUseCase.buildPrompt(veryLong)
        assertTrue(clipped.length < EnhanceNutritionLabelWithAiUseCase.NUTRITION_LABEL_EXTRACTION_PROMPT.length + 1400)
    }

    private fun geminiEnvelope(jsonText: String): String {
        val escaped = jsonText.replace("\\", "\\\\").replace("\"", "\\\"")
        return """{"candidates":[{"content":{"parts":[{"text":"$escaped"}]}}]}"""
    }

    private class TestCacheContext : ContextWrapper(null) {
        lateinit var testCacheDir: File
        override fun getApplicationContext(): Context = this
        override fun getCacheDir(): File = testCacheDir
    }

    private fun createTestContext(cacheDir: File): Context {
        val ctx = runCatching { TestCacheContext() }
            .getOrElse { allocateWithoutConstructor(TestCacheContext::class.java) }
        ctx.testCacheDir = cacheDir
        return ctx
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> allocateWithoutConstructor(clazz: Class<T>): T {
        val unsafeClass = Class.forName("sun.misc.Unsafe")
        val field = unsafeClass.getDeclaredField("theUnsafe").apply { isAccessible = true }
        val unsafe = field.get(null)
        val allocateMethod = unsafeClass.getMethod("allocateInstance", Class::class.java)
        return allocateMethod.invoke(unsafe, clazz) as T
    }

    private inner class Harness(
        val cacheDir: File,
        val dummyBitmap: Bitmap,
        val userDb: UserDatabase,
        val prefsStore: UserPreferencesStore,
        val prefsScope: CoroutineScope,
        val nanoClient: GeminiNanoClient,
        val cloudClient: MultiProviderByokClient,
        val useCase: EnhanceNutritionLabelWithAiUseCase,
    ) {
        fun aiImagesDir(): File = File(cacheDir, "ai_images")

        suspend fun close() {
            nanoClient.close()
            cloudClient.close()
            prefsScope.coroutineContext.job.cancelAndJoin()
            userDb.close()
        }
    }

    private fun createHarness(
        initialOnline: Boolean = true,
        writeBitmapOk: Boolean = true,
        nanoResult: ParsedMealResult = ParsedMealResult(emptyList()),
        onCloudImageUri: (String) -> Unit = {},
        overrideByokClient: ByokAiClient? = null,
        cloudHandler: suspend io.ktor.client.engine.mock.MockRequestHandleScope.(
            io.ktor.client.request.HttpRequestData,
        ) -> io.ktor.client.request.HttpResponseData,
    ): Harness {
        val cacheDir = tempFolder.newFolder()
        val context = createTestContext(cacheDir)
        val dummyBitmap = allocateWithoutConstructor(Bitmap::class.java)
        val userDb = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        val prefsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val prefsStore = UserPreferencesStore(
            PreferenceDataStoreFactory.create(
                scope = prefsScope,
                produceFile = { File(tempFolder.newFolder(), "enhance_prefs.preferences_pb") },
            ),
        )
        val networkMonitor = object : NetworkMonitor {
            override val isOnline = MutableStateFlow(initialOnline)
        }
        val apiKeyStore = object : ApiKeyStore {
            private val keys = MutableStateFlow(mapOf(AiProviderPreset.GEMINI to "AIzaValidKey123"))
            override fun statusFor(provider: AiProviderPreset): Flow<ApiKeyStatus> =
                keys.map { ApiKeyStatus(isConfigured = true, maskedPreview = "••••123") }
            override suspend fun getApiKey(provider: AiProviderPreset): String? = keys.value[provider]
            override suspend fun hasApiKey(provider: AiProviderPreset): Boolean = true
            override suspend fun saveApiKey(provider: AiProviderPreset, rawKey: String) = Unit
            override suspend fun clearApiKey(provider: AiProviderPreset) = Unit
        }
        val gateway = object : NanoPromptGateway {
            override suspend fun checkStatus(): NanoFeatureStatus = NanoFeatureStatus.AVAILABLE
            override fun download(): Flow<NanoDownloadEvent> = emptyFlow()
            override suspend fun warmup() = Unit
            override suspend fun supportsStructuredOutput(): Boolean = true
            override suspend fun generateStructuredMeal(
                prompt: String,
                image: NanoMealImage?,
            ): ParsedMealResult = nanoResult
            override suspend fun generateTextMeal(prompt: String, image: NanoMealImage?): String = "{}"
            override fun close() = Unit
        }
        val nanoClient = GeminiNanoClient(
            gatewayFactory = { gateway },
            isAppInForeground = { true },
            ioDispatcher = Dispatchers.IO,
        )
        val cloudClient = MultiProviderByokClient(
            engine = MockEngine { request -> cloudHandler(request) },
        )
        val imagePreprocessor = object : ImagePreprocessor {
            override suspend fun prepareImage(uriString: String): EncodedMealImage {
                onCloudImageUri(uriString)
                return EncodedMealImage("image/jpeg", "ZmFrZQ==", 400, 300, 32)
            }
        }
        val nanoImagePreprocessor = object : NanoImagePreprocessor {
            override suspend fun prepareImageForNano(uriString: String): NanoMealImage {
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
            byokAiClient = overrideByokClient ?: cloudClient,
            geminiNanoClient = nanoClient,
            aiUsageRepository = RoomAiUsageRepository(userDb),
            onDeviceNanoSupported = true,
        )
        val useCase = EnhanceNutritionLabelWithAiUseCase(
            context = context,
            aiRoutingEngine = engine,
            ioDispatcher = Dispatchers.IO,
            writeBitmapJpeg = { _, dest ->
                if (writeBitmapOk) {
                    dest.writeBytes(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte()))
                    true
                } else {
                    false
                }
            },
        )
        return Harness(
            cacheDir = cacheDir,
            dummyBitmap = dummyBitmap,
            userDb = userDb,
            prefsStore = prefsStore,
            prefsScope = prefsScope,
            nanoClient = nanoClient,
            cloudClient = cloudClient,
            useCase = useCase,
        )
    }
}
