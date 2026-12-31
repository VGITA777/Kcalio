package com.kcalio.app

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.SavedStateHandle
import androidx.room3.useReaderConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.google.crypto.tink.Aead
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.KeysetHandle
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.aead.AeadConfig
import com.kcalio.app.data.ai.ByokAiClient
import com.kcalio.app.data.ai.ByokEstimateResult
import com.kcalio.app.data.ai.ByokGeminiRestClient
import com.kcalio.app.data.ai.ByokRequestConfig
import com.kcalio.app.data.ai.ByokTestConnectionResult
import com.kcalio.app.data.ai.EncodedMealImage
import com.kcalio.app.data.ai.ImagePreprocessor
import com.kcalio.app.data.ai.MultiProviderByokClient
import com.kcalio.app.data.local.catalog.CatalogDatabaseHolder
import com.kcalio.app.data.local.preferences.UserPreferencesStore
import com.kcalio.app.data.local.security.ApiKeyStatus
import com.kcalio.app.data.local.security.ApiKeyStore
import com.kcalio.app.data.local.security.EncryptedApiKeyStore
import com.kcalio.app.data.local.user.UserDatabase
import com.kcalio.app.data.local.user.UserDatabaseHolder
import com.kcalio.app.data.repository.RoomAiUsageRepository
import com.kcalio.app.domain.model.AiProviderPreset
import com.kcalio.app.domain.model.AiProviderProtocol
import com.kcalio.app.domain.model.AiSource
import com.kcalio.app.domain.model.CatalogMatchSnapshot
import com.kcalio.app.domain.model.GeminiModelPreset
import com.kcalio.app.domain.model.MealSlot
import com.kcalio.app.domain.model.ParsedFoodItem
import com.kcalio.app.domain.model.ParsedMealResult
import com.kcalio.app.domain.model.ReviewMealItem
import com.kcalio.app.domain.usecase.ConfirmAiMealLogUseCase
import com.kcalio.app.domain.usecase.EstimateMealWithByokUseCase
import com.kcalio.app.domain.usecase.ReconcileAiItemsWithCatalogUseCase
import com.kcalio.app.ui.ai.AiEstimatorViewModel
import com.kcalio.app.ui.diary.parseNonNegativeDecimal
import com.kcalio.app.ui.diary.parsePositiveDecimal
import com.kcalio.app.ui.settings.SettingsViewModel
import com.kcalio.app.ui.settings.TestConnectionUiState
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.seconds

class Milestone3ChallengerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    companion object {
        @JvmStatic
        @BeforeClass
        fun registerTink() {
            AeadConfig.register()
        }
    }

    private fun newAead(): Aead {
        val handle = KeysetHandle.generateNew(KeyTemplates.get("AES256_GCM").toParameters())
        return handle.getPrimitive(RegistryConfiguration.get(), Aead::class.java)
    }

    // =========================================================================
    // 1. Security & Privacy Probes
    // =========================================================================

    @Test
    fun probe1_encryptedApiKeyStore_specialCharsWhitespaceAndConcurrentReadsWritesClears() = runBlocking {
        val storeFile = File(tempFolder.newFolder(), "concurrent_key.pb")
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val store = EncryptedApiKeyStore.createForAead(storeFile, newAead(), scope)
            val specialKey = "AIzaSy+Special/Key=With_Chars-1234"
            store.saveApiKey(" \t $specialKey \n ")
            assertEquals(specialKey, store.getApiKey())
            assertEquals(ApiKeyStatus(isConfigured = true, maskedPreview = "••••1234"), store.status.first())
            assertFalse(store.toString().contains(specialKey))

            // Concurrent writers, readers, and clearers
            val workerKeys = (0 until 8).map { "AIzaWorkerKey_${it}_999$it" }
            coroutineScope {
                val jobs = (0 until 8).map { workerIdx ->
                    async(Dispatchers.IO) {
                        repeat(12) { iter ->
                            val k = workerKeys[workerIdx]
                            retryOnWindowsRenameLock { store.saveApiKey(k) }
                            val readBack = store.getApiKey()
                            if (readBack != null) {
                                assertTrue(readBack.startsWith("AIzaWorkerKey_"))
                            }
                            store.status.first()
                            if (iter % 4 == 0) {
                                retryOnWindowsRenameLock { store.clearApiKey() }
                            }
                        }
                    }
                }
                jobs.awaitAll()
            }

            // Final write & verify status consistency with getApiKey(), and zero plaintext on disk
            val finalSecret = "AIzaFinalConcurrentSecret8765"
            retryOnWindowsRenameLock { store.saveApiKey(finalSecret) }
            val persistedKey = store.getApiKey()
            assertEquals(finalSecret, persistedKey)
            assertEquals(
                ApiKeyStatus(
                    isConfigured = !persistedKey.isNullOrBlank(),
                    maskedPreview = persistedKey?.let { "••••${it.takeLast(4)}" },
                ),
                store.status.first(),
            )
            val rawDisk = storeFile.readBytes().decodeToString()
            assertFalse(rawDisk.contains(finalSecret))
            workerKeys.forEach { assertFalse(rawDisk.contains(it)) }

            // Clear & verify status consistency
            retryOnWindowsRenameLock { store.clearApiKey() }
            assertNull(store.getApiKey())
            assertEquals(ApiKeyStatus(isConfigured = false, maskedPreview = null), store.status.first())
        } finally {
            scope.coroutineContext.job.cancelAndJoin()
        }
    }

    /**
     * On Windows NTFS, DataStore's `Files.move(tmp, target, REPLACE_EXISTING)` can transiently
     * fail with `AccessDeniedException` during rapid back-to-back renames in `%TEMP%` when
     * Defender/minifilters briefly hold a handle. Retries only that Windows-specific transient
     * cause without masking real I/O or concurrency failures.
     */
    private suspend fun <T> retryOnWindowsRenameLock(
        maxAttempts: Int = 6,
        block: suspend () -> T,
    ): T {
        val isWindows = System.getProperty("os.name").orEmpty().startsWith("Windows", ignoreCase = true)
        var attempt = 0
        while (true) {
            try {
                return block()
            } catch (e: java.io.IOException) {
                attempt++
                val isAccessDenied = generateSequence<Throwable>(e) { it.cause }
                    .any { it is java.nio.file.AccessDeniedException }
                if (!isWindows || !isAccessDenied || attempt >= maxAttempts) {
                    throw e
                }
                kotlinx.coroutines.delay(10L * attempt)
            }
        }
    }

    @Test
    fun probe1_byokClientWithOkHttp_controlCharApiKeyAndUnreachableHostSmokeCheck() = runBlocking {
        // Slim real-OkHttp engine smoke check [X-13]:
        // verifies header rejection does not throw/leak, and unreachable host returns NetworkError without leaking.
        val rawSecretWithNewline = "AIzaSecretLeakProbe1234\nX-Injected: true"
        val client = MultiProviderByokClient(engine = OkHttp.create())
        try {
            val testResult = client.testConnection(
                ByokRequestConfig(
                    protocol = AiProviderProtocol.GEMINI,
                    baseUrl = "https://127.0.0.1:1",
                    modelId = GeminiModelPreset.GEMINI_HELIUM.modelId,
                    apiKey = rawSecretWithNewline,
                ),
            )
            assertTrue(testResult is ByokTestConnectionResult.Failure)
            val errMsg = (testResult as ByokTestConnectionResult.Failure).error.message
            assertFalse("Error message must never leak API key: $errMsg", errMsg.contains("AIzaSecretLeakProbe1234"))

            val hostResult = client.testConnection(
                ByokRequestConfig(
                    protocol = AiProviderProtocol.GEMINI,
                    baseUrl = "https://127.0.0.1:1",
                    modelId = GeminiModelPreset.GEMINI_HELIUM.modelId,
                    apiKey = "AIzaValidUnreachableKey9999",
                ),
            )
            assertTrue(hostResult is ByokTestConnectionResult.Failure)
            val hostErr = (hostResult as ByokTestConnectionResult.Failure).error
            assertFalse(
                "Error message must never leak API key: ${hostErr.message}",
                hostErr.message.contains("AIzaValidUnreachableKey9999"),
            )
        } finally {
            client.close()
        }
    }

    // =========================================================================
    // 2. §6.3 Provenance & Scaling Probes
    // =========================================================================

    @Test
    fun probe3_gramsBoundaries_per100gOverflow_andRollbackAtomicity() = runBlocking {
        val userDb = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        var clock = 1_700_000_000_000L
        val confirm = ConfirmAiMealLogUseCase(userDb, nowEpochMs = { ++clock })
        val date = LocalDate.of(2026, 12, 28)

        try {
            // 0.0999g vs 0.1g boundary for saveToMyFoods
            val belowMin = ReviewMealItem(
                localId = "below",
                name = "Spice",
                estimatedGrams = 0.0999,
                kcal = 0.5,
                proteinG = 0.0,
                carbsG = 0.1,
                fatG = 0.0,
                originEngine = AiSource.CLOUD_BYOK,
            )
            assertFalse(belowMin.canSaveToMyFoods)
            assertFalse(belowMin.withSaveToMyFoods(true).saveToMyFoods)

            // Even if forcibly constructed with saveToMyFoods=true, ConfirmAiMealLogUseCase rejects < 0.1g
            try {
                confirm(date, MealSlot.SNACKS, listOf(belowMin.copy(saveToMyFoods = true)))
                fail("Expected rejection for saveToMyFoods with 0.0999g")
            } catch (_: IllegalArgumentException) {
                // Expected
            }

            // 0.1g with huge kcal = 1e8 -> per-100g = 1e11 > 1e9 -> rejected & rolled back
            val validFirst = ReviewMealItem(
                localId = "ok-1",
                name = "Toast",
                estimatedGrams = 50.0,
                kcal = 130.0,
                proteinG = 4.0,
                carbsG = 24.0,
                fatG = 1.5,
                originEngine = AiSource.CLOUD_BYOK,
                saveToMyFoods = true,
            )
            val overflowSecond = ReviewMealItem(
                localId = "overflow-2",
                name = "Dense Energy",
                estimatedGrams = 0.1,
                kcal = 100_000_000.0,
                proteinG = 0.0,
                carbsG = 0.0,
                fatG = 0.0,
                originEngine = AiSource.CLOUD_BYOK,
                saveToMyFoods = true,
            )
            try {
                confirm(date, MealSlot.BREAKFAST, listOf(validFirst, overflowSecond))
                fail("Expected rollback on item 2 per-100g overflow")
            } catch (_: IllegalArgumentException) {
                // Expected
            }
            assertEquals(0L, userDb.querySingleLong("SELECT COUNT(*) FROM food_logs"))
            assertEquals(0L, userDb.querySingleLong("SELECT COUNT(*) FROM custom_foods"))
            assertEquals(0L, userDb.querySingleLong("SELECT COUNT(*) FROM custom_food_portions"))
            assertEquals(0L, userDb.querySingleLong("SELECT COUNT(*) FROM food_log_custom_sources"))
            assertEquals(0L, userDb.querySingleLong("SELECT COUNT(*) FROM food_log_portions"))

            // Exact 0.1g boundary with valid per-100g nutrition succeeds and passes §6.3
            val exactMin = ReviewMealItem(
                localId = "exact-min",
                name = "Concentrate",
                estimatedGrams = 0.1,
                kcal = 10.0,
                proteinG = 1.0,
                carbsG = 1.0,
                fatG = 0.2,
                originEngine = AiSource.CLOUD_BYOK,
                saveToMyFoods = true,
            )
            assertTrue(exactMin.canSaveToMyFoods)
            val ids = confirm(date, MealSlot.SNACKS, listOf(exactMin))
            assertEquals(1, ids.size)
            assertEquals(1L, userDb.querySingleLong("SELECT COUNT(*) FROM custom_food_portions"))
            assertEquals(0L, userDb.countFoodLogProvenanceViolations())

            // Partial included selection: only included item is persisted
            val includedItem = validFirst.copy(localId = "inc-1", saveToMyFoods = false)
            val excludedInvalidItem = overflowSecond.copy(localId = "exc-2", included = false, name = "   ")
            val partialIds = confirm(date, MealSlot.LUNCH, listOf(includedItem, excludedInvalidItem))
            assertEquals(1, partialIds.size)
            assertEquals(0L, userDb.countFoodLogProvenanceViolations())
        } finally {
            userDb.close()
        }
    }

    @Test
    fun probe3_catalogMatch_largeGramsScaleOverflow_mustNotLeaveStaleMacros() {
        val catalogItem = ReviewMealItem(
            localId = "cat-1",
            name = "Chocolate",
            estimatedGrams = 100.0,
            kcal = 500.0,
            proteinG = 5.0,
            carbsG = 60.0,
            fatG = 25.0,
            catalogMatch = CatalogMatchSnapshot(
                catalogFoodId = 123L,
                originalName = "Chocolate",
                kcalPer100g = 500.0,
                proteinPer100g = 5.0,
                carbsPer100g = 60.0,
                fatPer100g = 25.0,
            ),
        )
        // Updating grams to 5e8 makes scaledKcal = 2.5e9 > MAX_DOMAIN_REAL (1e9).
        val updated = catalogItem.withUpdatedGrams(500_000_000.0)
        assertEquals(catalogItem, updated)
    }

    // =========================================================================
    // 3. ViewModel Concurrency, Double-Tap, SavedStateHandle & Input Probes
    // =========================================================================

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun probe4_settingsViewModel_rapidDoubleTapTestConnection_firesOnlyOnce() = runBlocking {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        var userDb: UserDatabase? = null
        var prefsScope: CoroutineScope? = null
        var vm: SettingsViewModel? = null
        val enteredGate = CompletableDeferred<Unit>()
        val releaseGate = CompletableDeferred<Unit>()

        try {
            userDb = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
            val usageRepo = RoomAiUsageRepository(userDb)
            prefsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            val dataStore = PreferenceDataStoreFactory.create(
                scope = prefsScope,
                produceFile = { File(tempFolder.newFolder(), "settings_dbltap_prefs.preferences_pb") },
            )
            val prefsStore = UserPreferencesStore(dataStore)
            val requestCount = AtomicInteger(0)

            val slowClient = object : ByokAiClient {
                override suspend fun estimateMeal(
                    config: ByokRequestConfig,
                    prompt: String,
                    image: EncodedMealImage?,
                ): ByokEstimateResult = error("unused")

                override suspend fun testConnection(
                    config: ByokRequestConfig,
                ): ByokTestConnectionResult {
                    requestCount.incrementAndGet()
                    enteredGate.complete(Unit)
                    releaseGate.await()
                    return ByokTestConnectionResult.Success
                }
            }
            val keyStore = object : ApiKeyStore {
                override fun statusFor(provider: AiProviderPreset): Flow<ApiKeyStatus> =
                    MutableStateFlow(ApiKeyStatus())
                override suspend fun getApiKey(provider: AiProviderPreset): String? = null
                override suspend fun hasApiKey(provider: AiProviderPreset): Boolean = false
                override suspend fun saveApiKey(provider: AiProviderPreset, rawKey: String) {}
                override suspend fun clearApiKey(provider: AiProviderPreset) {}
            }

            vm = SettingsViewModel(
                savedStateHandle = SavedStateHandle(),
                apiKeyStore = keyStore,
                userPreferencesStore = prefsStore,
                byokAiClient = slowClient,
                aiUsageRepository = usageRepo,
            )

            // Rapid double-tap before the first in-flight connection test releases
            vm.testConnection(unsavedKeyInput = "unsaved-key-1234")
            vm.testConnection(unsavedKeyInput = "unsaved-key-1234")

            withTimeout(5.seconds) { enteredGate.await() }
            assertEquals(1, requestCount.get())
            val testingState = withTimeout(5.seconds) {
                vm.uiState.first { it.testConnectionState is TestConnectionUiState.Testing }
            }
            assertTrue(testingState.testConnectionState is TestConnectionUiState.Testing)

            releaseGate.complete(Unit)
            val successState = withTimeout(5.seconds) {
                vm.uiState.first { it.testConnectionState is TestConnectionUiState.Success }
            }
            assertEquals(1, requestCount.get())
            assertTrue(successState.testConnectionState is TestConnectionUiState.Success)
        } finally {
            releaseGate.cancel()
            vm?.cancelAndJoinScope()
            prefsScope?.coroutineContext?.job?.cancelAndJoin()
            userDb?.close()
            Dispatchers.resetMain()
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun probe4_aiEstimatorViewModel_rapidDoubleTapEstimateAndConfirm_firesOnlyOnceEach() = runBlocking {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        var userDb: UserDatabase? = null
        var catalogDb: com.kcalio.app.data.local.catalog.CatalogDatabase? = null
        var prefsScope: CoroutineScope? = null
        var vm: AiEstimatorViewModel? = null
        val estimateEnteredGate = CompletableDeferred<Unit>()
        val estimateReleaseGate = CompletableDeferred<Unit>()

        try {
            userDb = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
            val catalogFile = createEmptyCatalogDb()
            catalogDb = CatalogDatabaseHolder.createFileCatalogDatabaseForTest(catalogFile.absolutePath)
            val usageRepo = RoomAiUsageRepository(userDb)
            prefsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            val dataStore = PreferenceDataStoreFactory.create(
                scope = prefsScope,
                produceFile = { File(tempFolder.newFolder(), "ai_dbltap_prefs.preferences_pb") },
            )
            val prefsStore = UserPreferencesStore(dataStore)
            val keyStore = object : ApiKeyStore {
                override fun statusFor(provider: AiProviderPreset): Flow<ApiKeyStatus> =
                    MutableStateFlow(ApiKeyStatus(true, "••••1234"))
                override suspend fun getApiKey(provider: AiProviderPreset): String = "AIzaTestKey1234"
                override suspend fun hasApiKey(provider: AiProviderPreset): Boolean = true
                override suspend fun saveApiKey(provider: AiProviderPreset, rawKey: String) {}
                override suspend fun clearApiKey(provider: AiProviderPreset) {}
            }

            val estimateCalls = AtomicInteger(0)
            val slowClient = object : ByokAiClient {
                override suspend fun estimateMeal(
                    config: ByokRequestConfig,
                    prompt: String,
                    image: EncodedMealImage?,
                ): ByokEstimateResult {
                    estimateCalls.incrementAndGet()
                    estimateEnteredGate.complete(Unit)
                    estimateReleaseGate.await()
                    return ByokEstimateResult.Success(
                        ParsedMealResult(
                            items = listOf(
                                ParsedFoodItem(
                                    name = "Custom Smoothie",
                                    estimatedGrams = 300.0,
                                    kcal = 250.0,
                                    proteinG = 20.0,
                                    carbsG = 30.0,
                                    fatG = 5.0,
                                ),
                            ),
                        ),
                    )
                }

                override suspend fun testConnection(
                    config: ByokRequestConfig,
                ): ByokTestConnectionResult = ByokTestConnectionResult.Success
            }
            val imagePreprocessor = object : ImagePreprocessor {
                override suspend fun prepareImage(uriString: String): EncodedMealImage =
                    EncodedMealImage("image/jpeg", "ZmFrZQ==", 100, 100, 10)
            }

            vm = AiEstimatorViewModel(
                savedStateHandle = SavedStateHandle(),
                apiKeyStore = keyStore,
                userPreferencesStore = prefsStore,
                estimateMealWithByokUseCase = EstimateMealWithByokUseCase(
                    apiKeyStore = keyStore,
                    userPreferencesStore = prefsStore,
                    imagePreprocessor = imagePreprocessor,
                    byokAiClient = slowClient,
                    aiUsageRepository = usageRepo,
                ),
                reconcileAiItemsWithCatalogUseCase = ReconcileAiItemsWithCatalogUseCase(catalogDb.catalogDao()),
                confirmAiMealLogUseCase = ConfirmAiMealLogUseCase(userDb),
                targetDateIso = "2026-12-28",
                initialMealSlotName = MealSlot.LUNCH.name,
            )

            vm.updatePromptText("Smoothie")
            vm.estimateMeal()
            vm.estimateMeal()

            withTimeout(5.seconds) { estimateEnteredGate.await() }
            assertEquals(1, estimateCalls.get())
            assertTrue(withTimeout(5.seconds) { vm.uiState.first { it.isEstimating } }.isEstimating)

            estimateReleaseGate.complete(Unit)
            val reviewState = withTimeout(5.seconds) { vm.uiState.first { it.isReviewSheetOpen } }
            assertEquals(1, estimateCalls.get())
            assertTrue(reviewState.isReviewSheetOpen)

            // Rapid double-tap confirmAndLog must persist exactly one food_logs row
            vm.confirmAndLog()
            vm.confirmAndLog()

            withTimeout(5.seconds) { vm.uiState.first { it.confirmedNavigationEventId != null } }
            val logCount = userDb.querySingleLong("SELECT COUNT(*) FROM food_logs")
            assertEquals(1L, logCount)
            assertEquals(0L, userDb.countFoodLogProvenanceViolations())
        } finally {
            estimateReleaseGate.cancel()
            vm?.cancelAndJoinScope()
            prefsScope?.coroutineContext?.job?.cancelAndJoin()
            catalogDb?.close()
            userDb?.close()
            Dispatchers.resetMain()
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun probe4_intermediateTextFieldValidation_andCorruptedSavedStateRecovery() = runBlocking {
        // Intermediate invalid TextFieldState strings rejected by live confirm validation helpers
        for (invalid in listOf("", "   ", ".", "-", "-5", "-0.1", "abc", "1000000001")) {
            assertNull("Expected null positive decimal for '$invalid'", parsePositiveDecimal(invalid))
        }
        for (invalidNonNeg in listOf("", "   ", ".", "-", "-5", "-0.1", "abc", "1000000001")) {
            assertNull("Expected null non-negative decimal for '$invalidNonNeg'", parseNonNegativeDecimal(invalidNonNeg))
        }
        assertNull(parsePositiveDecimal("0"))
        assertEquals(0.0, parseNonNegativeDecimal("0")!!, 1e-9)

        // Corrupted SavedStateHandle JSON does not crash AiEstimatorViewModel on restore
        Dispatchers.setMain(UnconfinedTestDispatcher())
        var userDb: UserDatabase? = null
        var catalogDb: com.kcalio.app.data.local.catalog.CatalogDatabase? = null
        var prefsScope: CoroutineScope? = null
        var client: ByokGeminiRestClient? = null
        var vm: AiEstimatorViewModel? = null
        try {
            val corruptedState = SavedStateHandle(
                mapOf(
                    AiEstimatorViewModel.KEY_REVIEW_ITEMS_JSON to "{not-valid-json",
                    AiEstimatorViewModel.KEY_REVIEW_SHEET_OPEN to true,
                    AiEstimatorViewModel.KEY_MEAL_SLOT to "INVALID_SLOT",
                    AiEstimatorViewModel.KEY_PENDING_CAPTURE_URI to "content://com.kcalio.app.fileprovider/ai_capture_images/pending.jpg",
                ),
            )
            userDb = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
            catalogDb = CatalogDatabaseHolder.createFileCatalogDatabaseForTest(createEmptyCatalogDb().absolutePath)
            prefsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            val prefsStore = UserPreferencesStore(
                PreferenceDataStoreFactory.create(
                    scope = prefsScope,
                    produceFile = { File(tempFolder.newFolder(), "corrupt_state_prefs.preferences_pb") },
                ),
            )
            val keyStore = object : ApiKeyStore {
                override fun statusFor(provider: AiProviderPreset): Flow<ApiKeyStatus> =
                    MutableStateFlow(ApiKeyStatus())
                override suspend fun getApiKey(provider: AiProviderPreset): String? = null
                override suspend fun hasApiKey(provider: AiProviderPreset): Boolean = false
                override suspend fun saveApiKey(provider: AiProviderPreset, rawKey: String) {}
                override suspend fun clearApiKey(provider: AiProviderPreset) {}
            }
            client = ByokGeminiRestClient(engine = MockEngine { respond("{}", HttpStatusCode.OK) })
            val imagePreprocessor = object : ImagePreprocessor {
                override suspend fun prepareImage(uriString: String): EncodedMealImage =
                    EncodedMealImage("image/jpeg", "ZmFrZQ==", 100, 100, 10)
            }
            vm = AiEstimatorViewModel(
                savedStateHandle = corruptedState,
                apiKeyStore = keyStore,
                userPreferencesStore = prefsStore,
                estimateMealWithByokUseCase = EstimateMealWithByokUseCase(
                    apiKeyStore = keyStore,
                    userPreferencesStore = prefsStore,
                    imagePreprocessor = imagePreprocessor,
                    byokAiClient = client,
                    aiUsageRepository = RoomAiUsageRepository(userDb),
                ),
                reconcileAiItemsWithCatalogUseCase = ReconcileAiItemsWithCatalogUseCase(catalogDb.catalogDao()),
                confirmAiMealLogUseCase = ConfirmAiMealLogUseCase(userDb),
                targetDateIso = "bad-date",
                initialMealSlotName = "BAD_SLOT",
                todayProvider = { LocalDate.of(2026, 12, 28) },
            )

            val state = withTimeout(5.seconds) { vm.uiState.first() }
            assertEquals(LocalDate.of(2026, 12, 28), state.targetDate)
            assertEquals(MealSlot.BREAKFAST, state.mealSlot)
            assertTrue(state.reviewItems.isEmpty())
            // Current contract: KEY_REVIEW_SHEET_OPEN is restored directly from SavedStateHandle even when
            // corrupted review items JSON decodes to an empty list.
            assertTrue(state.isReviewSheetOpen)
            assertEquals(
                "content://com.kcalio.app.fileprovider/ai_capture_images/pending.jpg",
                state.pendingCaptureUri,
            )
        } finally {
            vm?.cancelAndJoinScope()
            client?.close()
            prefsScope?.coroutineContext?.job?.cancelAndJoin()
            catalogDb?.close()
            userDb?.close()
            Dispatchers.resetMain()
        }
    }

    // =========================================================================
    // Helpers
    // =========================================================================

    private fun createEmptyCatalogDb(): File {
        val dbFile = File(tempFolder.newFolder(), "empty_catalog.db")
        val conn = BundledSQLiteDriver().open(dbFile.absolutePath)
        try {
            listOf(
                "PRAGMA journal_mode = DELETE;",
                """
                CREATE TABLE IF NOT EXISTS `catalog_foods` (
                    `id` INTEGER NOT NULL,
                    `name` TEXT NOT NULL COLLATE NOCASE,
                    `brand` TEXT NOT NULL DEFAULT '',
                    `kcal_per_100g` REAL NOT NULL,
                    `protein_per_100g` REAL NOT NULL,
                    `carbs_per_100g` REAL NOT NULL,
                    `fat_per_100g` REAL NOT NULL,
                    PRIMARY KEY(`id`)
                );
                """.trimIndent(),
                "CREATE INDEX IF NOT EXISTS `idx_catalog_foods_name` ON `catalog_foods` (`name`);",
                """
                CREATE TABLE IF NOT EXISTS `catalog_food_portions` (
                    `id` INTEGER NOT NULL,
                    `catalog_food_id` INTEGER NOT NULL,
                    `unit_label` TEXT NOT NULL,
                    `grams_per_unit` REAL NOT NULL,
                    `default_quantity` REAL NOT NULL DEFAULT 1.0,
                    `sort_order` INTEGER NOT NULL DEFAULT 0,
                    PRIMARY KEY(`id`),
                    FOREIGN KEY(`catalog_food_id`) REFERENCES `catalog_foods`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                );
                """.trimIndent(),
                "CREATE UNIQUE INDEX IF NOT EXISTS `idx_catalog_food_portions_food_sort` ON `catalog_food_portions` (`catalog_food_id`, `sort_order`);",
                "CREATE VIRTUAL TABLE IF NOT EXISTS `catalog_foods_fts` USING FTS5(`name`, `brand`, tokenize=`unicode61 remove_diacritics 2`, content=`catalog_foods`, content_rowid=`id`);",
                "CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY, identity_hash TEXT);",
                "INSERT OR REPLACE INTO room_master_table (id, identity_hash) VALUES(42, '62a03fa7535be933c2c1fdf5ecc17ded');",
                "PRAGMA user_version = 2;",
            ).forEach { sql ->
                conn.prepare(sql).use { it.step() }
            }
        } finally {
            conn.close()
        }
        return dbFile
    }

    private suspend fun UserDatabase.querySingleLong(sql: String): Long {
        return useReaderConnection { conn ->
            conn.usePrepared(sql) { stmt ->
                assertTrue("Expected row for SQL: $sql", stmt.step())
                stmt.getLong(0)
            }
        }
    }

    private suspend fun UserDatabase.countFoodLogProvenanceViolations(): Long {
        val sql = """
            SELECT COUNT(*) FROM (
                SELECT fl.id
                FROM food_logs fl
                LEFT JOIN food_log_catalog_sources flcat ON flcat.food_log_id = fl.id
                LEFT JOIN food_log_custom_sources flcust ON flcust.food_log_id = fl.id
                WHERE (
                    typeof(fl.grams) IN ('integer', 'real')
                    AND fl.grams != 9e999
                    AND fl.grams != -9e999
                    AND fl.grams <= 1e9
                    AND (
                        (fl.ai_source = 'MANUAL' AND flcat.food_log_id IS NULL AND flcust.food_log_id IS NULL AND fl.grams >= 0.0)
                        OR (fl.ai_source = 'MANUAL' AND flcat.food_log_id IS NULL AND flcust.food_log_id IS NOT NULL AND typeof(flcust.custom_food_id) = 'integer' AND flcust.custom_food_id > 0 AND fl.grams > 0.0)
                        OR (fl.ai_source = 'CATALOG' AND flcat.food_log_id IS NOT NULL AND typeof(flcat.catalog_food_id) = 'integer' AND flcat.catalog_food_id > 0 AND flcust.food_log_id IS NULL AND fl.grams > 0.0)
                        OR (fl.ai_source IN ('CLOUD_BYOK', 'ON_DEVICE_NANO') AND flcat.food_log_id IS NULL AND flcust.food_log_id IS NULL AND fl.grams > 0.0)
                        OR (fl.ai_source IN ('CLOUD_BYOK', 'ON_DEVICE_NANO') AND flcat.food_log_id IS NULL AND flcust.food_log_id IS NOT NULL AND typeof(flcust.custom_food_id) = 'integer' AND flcust.custom_food_id > 0 AND fl.grams >= 0.1)
                    )
                ) IS NOT 1
            )
        """.trimIndent()
        return querySingleLong(sql)
    }
}
