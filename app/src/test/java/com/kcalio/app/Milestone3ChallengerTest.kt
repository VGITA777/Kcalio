package com.kcalio.app

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.room3.useReaderConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.google.crypto.tink.Aead
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.KeysetHandle
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.aead.AeadConfig
import com.kcalio.app.data.ai.AndroidImagePreprocessor
import com.kcalio.app.data.ai.ByokGeminiRestClient
import com.kcalio.app.data.ai.EncodedMealImage
import com.kcalio.app.data.ai.GeminiClientError
import com.kcalio.app.data.ai.GeminiCloudClient
import com.kcalio.app.data.ai.GeminiEstimateResult
import com.kcalio.app.data.ai.GeminiTestConnectionResult
import com.kcalio.app.data.ai.ImagePreprocessor
import com.kcalio.app.data.ai.ScaledDimensions
import com.kcalio.app.data.ai.calculateInSampleSize
import com.kcalio.app.data.ai.calculateScaledDimensions
import com.kcalio.app.data.local.Fts5QuerySanitizer
import com.kcalio.app.data.local.catalog.CatalogDatabaseHolder
import com.kcalio.app.data.local.preferences.UserPreferencesStore
import com.kcalio.app.data.local.security.ApiKeyStatus
import com.kcalio.app.data.local.security.ApiKeyStore
import com.kcalio.app.data.local.security.EncryptedApiKeyStore
import com.kcalio.app.data.local.user.UserDatabase
import com.kcalio.app.data.local.user.UserDatabaseHolder
import com.kcalio.app.data.repository.RoomAiUsageRepository
import com.kcalio.app.data.repository.RoomDiaryRepository
import com.kcalio.app.domain.model.AiSource
import com.kcalio.app.domain.model.AiUsageSummary
import com.kcalio.app.domain.model.CatalogMatchSnapshot
import com.kcalio.app.domain.model.ConfidenceLevel
import com.kcalio.app.domain.model.GeminiModelPreset
import com.kcalio.app.domain.model.MealSlot
import com.kcalio.app.domain.model.ParsedFoodItem
import com.kcalio.app.domain.model.ParsedMealResult
import com.kcalio.app.domain.model.ReviewMealItem
import com.kcalio.app.domain.usecase.ConfirmAiMealLogUseCase
import com.kcalio.app.domain.usecase.EstimateMealByokOutcome
import com.kcalio.app.domain.usecase.EstimateMealWithByokUseCase
import com.kcalio.app.domain.usecase.ReconcileAiItemsWithCatalogUseCase
import com.kcalio.app.ui.ai.AiEstimatorUiState
import com.kcalio.app.ui.ai.AiEstimatorViewModel
import com.kcalio.app.ui.diary.parseNonNegativeDecimal
import com.kcalio.app.ui.diary.parsePositiveDecimal
import com.kcalio.app.ui.settings.SettingsViewModel
import com.kcalio.app.ui.settings.TestConnectionUiState
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.text.Normalizer
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.milliseconds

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
    fun probe1_manifestAndBackupRules_excludeSensitiveFilesAndOmitStoragePermissions() {
        val manifest = resolveAppFile("src/main/AndroidManifest.xml").readText()
        val backupRules = resolveAppFile("src/main/res/xml/backup_rules.xml").readText()
        val dataExtraction = resolveAppFile("src/main/res/xml/data_extraction_rules.xml").readText()
        val filePaths = resolveAppFile("src/main/res/xml/file_paths.xml").readText()

        assertTrue(manifest.contains("android.permission.INTERNET"))
        assertFalse(manifest.contains("READ_EXTERNAL_STORAGE"))
        assertFalse(manifest.contains("WRITE_EXTERNAL_STORAGE"))
        assertFalse(manifest.contains("android.permission.CAMERA"))
        assertTrue(manifest.contains("androidx.core.content.FileProvider"))
        assertTrue(manifest.contains("android:exported=\"false\""))
        assertTrue(manifest.contains("android:allowBackup=\"false\""))
        assertTrue(manifest.contains("@xml/backup_rules"))
        assertTrue(manifest.contains("@xml/data_extraction_rules"))
        assertTrue(filePaths.contains("path=\"ai_images/\""))

        for (xml in listOf(backupRules, dataExtraction)) {
            assertTrue(xml.contains("<exclude domain=\"root\" path=\".\" />"))
            assertTrue(xml.contains("<exclude domain=\"file\" path=\".\" />"))
            assertTrue(xml.contains("<exclude domain=\"database\" path=\".\" />"))
            assertTrue(xml.contains("<exclude domain=\"file\" path=\"datastore/.\" />"))
            assertTrue(xml.contains("<exclude domain=\"sharedpref\" path=\".\" />"))
            assertTrue(xml.contains("<exclude domain=\"external\" path=\".\" />"))
        }
        assertTrue(dataExtraction.contains("<cloud-backup>"))
        assertTrue(dataExtraction.contains("<device-transfer>"))
    }

    @Test
    fun probe1_encryptedApiKeyStore_specialCharsWhitespaceAndConcurrentReadsWritesClears() = runBlocking {
        val storeFile = File(tempFolder.newFolder(), "concurrent_key.pb")
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val store = EncryptedApiKeyStore.createForAead(storeFile, newAead(), scope)
            val specialKey = "AIzaSy+Special/Key=With_Chars-1234"
            store.saveApiKey(" \t $specialKey \n ")
            assertEquals(specialKey, store.getApiKey())
            assertEquals("••••1234", store.status.first().maskedPreview)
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

            // Final write & verify disk never contains any plaintext secret
            val finalSecret = "AIzaFinalConcurrentSecret8765"
            retryOnWindowsRenameLock { store.saveApiKey(finalSecret) }
            assertEquals(finalSecret, store.getApiKey())
            val rawDisk = storeFile.readBytes().decodeToString()
            assertFalse(rawDisk.contains(finalSecret))
            workerKeys.forEach { assertFalse(rawDisk.contains(it)) }
        } finally {
            scope.cancel()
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
    fun probe1_byokClientWithOkHttp_controlCharApiKeyMustNotThrowOrLeakKeyInErrorMessage() = runBlocking {
        val rawSecretWithNewline = "AIzaSecretLeakProbe1234\nX-Injected: true"
        val client = ByokGeminiRestClient(
            engine = OkHttp.create(),
            baseUrl = "https://127.0.0.1:1",
        )
        try {
            // Must return a structured failure without throwing IllegalArgumentException or leaking the raw key
            val testResult = client.testConnection(
                modelId = GeminiModelPreset.GEMINI_HELIUM.modelId,
                apiKey = rawSecretWithNewline,
            )
            assertTrue(testResult is GeminiTestConnectionResult.Failure)
            val errMsg = (testResult as GeminiTestConnectionResult.Failure).error.message
            assertFalse(
                "Error message must never leak API key: $errMsg",
                errMsg.contains("AIzaSecretLeakProbe1234"),
            )

            val estResult = client.estimateMeal(
                modelId = GeminiModelPreset.GEMINI_HELIUM.modelId,
                apiKey = rawSecretWithNewline,
                prompt = "apple",
            )
            assertTrue(estResult is GeminiEstimateResult.Failure)
            val estErrMsg = (estResult as GeminiEstimateResult.Failure).error.message
            assertFalse(
                "Estimate error message must never leak API key: $estErrMsg",
                estErrMsg.contains("AIzaSecretLeakProbe1234"),
            )
        } finally {
            client.close()
        }
    }

    // =========================================================================
    // 2. Gemini Client & Image Pipeline Probes
    // =========================================================================

    @Test
    fun probe2_malformedJsonWrappedInText_nonJsonHtmlErrors_andSpecialFloatValues() = runBlocking {
        val secretKey = "AIzaHtmlProbeKey7777"

        // 2a. Non-JSON HTML error bodies for 401/403/429/500/503
        val htmlErrorCases = listOf(
            HttpStatusCode.Unauthorized to GeminiClientError.Unauthorized::class.java,
            HttpStatusCode.Forbidden to GeminiClientError.Unauthorized::class.java,
            HttpStatusCode.TooManyRequests to GeminiClientError.RateLimited::class.java,
            HttpStatusCode.InternalServerError to GeminiClientError.ServerError::class.java,
            HttpStatusCode.ServiceUnavailable to GeminiClientError.ServerError::class.java,
        )
        for ((status, expectedClass) in htmlErrorCases) {
            val client = ByokGeminiRestClient(
                engine = MockEngine {
                    respond(
                        content = "<html><body><h1>${status.value} Error</h1><p>$secretKey</p></body></html>",
                        status = status,
                        headers = headersOf(HttpHeaders.ContentType, "text/html"),
                    )
                },
            )
            val est = client.estimateMeal("gemini-helium", secretKey, "salad")
            assertTrue(est is GeminiEstimateResult.Failure)
            val estErr = (est as GeminiEstimateResult.Failure).error
            assertTrue("Expected ${expectedClass.simpleName} for $status, got $estErr", expectedClass.isInstance(estErr))
            assertFalse(estErr.message.contains(secretKey))

            val testConn = client.testConnection("gemini-helium", secretKey)
            assertTrue(testConn is GeminiTestConnectionResult.Failure)
            val connErr = (testConn as GeminiTestConnectionResult.Failure).error
            assertTrue(expectedClass.isInstance(connErr))
            assertFalse(connErr.message.contains(secretKey))
            client.close()
        }

        // 2b. Malformed JSON wrapped in prose, partial items, NaN/Infinity/overflow, zero grams
        val proseWrapped = "Sure! Here is your nutrition estimate:\n" +
            "{\"items\":[{\"name\":\"Egg\",\"estimatedGrams\":50,\"kcal\":72,\"proteinG\":6.3,\"carbsG\":0.4,\"fatG\":4.8,\"assumptions\":\"\",\"confidence\":\"HIGH\"}]}"
        val partialItem = """{"items":[{"name":"Egg","estimatedGrams":50}]}"""
        val nanItem = """{"items":[{"name":"Egg","estimatedGrams":50,"kcal":NaN,"proteinG":6,"carbsG":0,"fatG":5,"assumptions":"","confidence":"HIGH"}]}"""
        val infItem = """{"items":[{"name":"Egg","estimatedGrams":50,"kcal":Infinity,"proteinG":6,"carbsG":0,"fatG":5,"assumptions":"","confidence":"HIGH"}]}"""
        val hugeExponentItem = """{"items":[{"name":"Egg","estimatedGrams":50,"kcal":1e309,"proteinG":6,"carbsG":0,"fatG":5,"assumptions":"","confidence":"HIGH"}]}"""
        val negMacroItem = """{"items":[{"name":"Egg","estimatedGrams":50,"kcal":72,"proteinG":-0.1,"carbsG":0,"fatG":5,"assumptions":"","confidence":"HIGH"}]}"""
        val zeroGramsItem = """{"items":[{"name":"Egg","estimatedGrams":0.0,"kcal":72,"proteinG":6,"carbsG":0,"fatG":5,"assumptions":"","confidence":"HIGH"}]}"""

        for (candidateText in listOf(proseWrapped, partialItem, nanItem, infItem, hugeExponentItem, negMacroItem, zeroGramsItem)) {
            val escaped = candidateText
                .replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
            val body = """{"candidates":[{"content":{"parts":[{"text":"$escaped"}]}}]}"""
            val client = ByokGeminiRestClient(
                engine = MockEngine {
                    respond(
                        content = body,
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                },
            )
            val result = client.estimateMeal("gemini-helium", secretKey, "egg")
            assertTrue("Expected MalformedResponse for $candidateText", result is GeminiEstimateResult.Failure)
            assertTrue((result as GeminiEstimateResult.Failure).error is GeminiClientError.MalformedResponse)
            client.close()
        }
    }

    @Test
    fun probe2_thinkingModel200WithoutText_succeedsInTestConnectionButFailsInEstimateMeal() = runBlocking {
        val thinkingBody = """{"candidates":[{"content":{"role":"model"},"finishReason":"MAX_TOKENS"}]}"""
        val client = ByokGeminiRestClient(
            engine = MockEngine {
                respond(
                    content = thinkingBody,
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            },
        )
        try {
            assertEquals(
                GeminiTestConnectionResult.Success,
                client.testConnection("gemini-3.6-flash", "valid-key"),
            )
            val est = client.estimateMeal("gemini-3.6-flash", "valid-key", "toast")
            assertTrue(est is GeminiEstimateResult.Failure)
            assertTrue((est as GeminiEstimateResult.Failure).error is GeminiClientError.MalformedResponse)
        } finally {
            client.close()
        }
    }

    @Test
    fun probe2_modelIdPathAndQueryInjectionRejected() = runBlocking {
        var calls = 0
        val client = ByokGeminiRestClient(
            engine = MockEngine {
                calls++
                respond("{}", HttpStatusCode.OK)
            },
        )
        val injections = listOf(
            "../other",
            "gemini-helium?key=stolen",
            "gemini-helium#fragment",
            "gemini-helium/../../v1/models",
            "gemini-helium%2Ffoo",
            " ",
        )
        try {
            for (badModel in injections) {
                val est = client.estimateMeal(badModel, "valid-key", "apple")
                assertTrue(est is GeminiEstimateResult.Failure)
                assertTrue((est as GeminiEstimateResult.Failure).error is GeminiClientError.BadRequest)

                val conn = client.testConnection(badModel, "valid-key")
                assertTrue(conn is GeminiTestConnectionResult.Failure)
                assertTrue((conn as GeminiTestConnectionResult.Failure).error is GeminiClientError.BadRequest)
            }
            assertEquals(0, calls)
        } finally {
            client.close()
        }
    }

    @Test
    fun probe2_bitmapExtremeDimensionsAndRounding() {
        assertEquals(ScaledDimensions(1024, 1), calculateScaledDimensions(10_000, 1))
        assertEquals(ScaledDimensions(1, 1024), calculateScaledDimensions(1, 10_000))
        assertEquals(ScaledDimensions(1024, 1023), calculateScaledDimensions(1025, 1024))
        assertEquals(ScaledDimensions(1023, 1024), calculateScaledDimensions(1024, 1025))
        assertEquals(ScaledDimensions(512, 512), calculateScaledDimensions(512, 512))

        // Extreme aspect ratio inSampleSize must not collapse shortest edge to 0
        assertEquals(1, calculateInSampleSize(10_000, 1, AndroidImagePreprocessor.MAX_EDGE_PX))
        assertEquals(1, calculateInSampleSize(1025, 1024, AndroidImagePreprocessor.MAX_EDGE_PX))
        assertEquals(1, calculateInSampleSize(512, 512, AndroidImagePreprocessor.MAX_EDGE_PX))
    }

    // =========================================================================
    // 3. Catalog Reconciliation & §6.3 Provenance Probes
    // =========================================================================

    @Test
    fun probe3_realCatalogAsset_ftsAdversarialQueriesAndDiacritics() = runBlocking {
        val assetCopy = File(tempFolder.newFolder(), "m3_real_catalog.db")
        resolveCatalogAssetFile().copyTo(assetCopy, overwrite = true)
        val catalogDb = CatalogDatabaseHolder.createFileCatalogDatabaseForTest(assetCopy.absolutePath)
        val reconcile = ReconcileAiItemsWithCatalogUseCase(catalogDb.catalogDao())

        try {
            val adversarialNames = listOf(
                "",
                "   ",
                "*",
                "OR",
                "AND OR NOT *",
                "\"\"",
                "---",
                "O'Brien's",
                "Coca-Cola 10:00",
                "'; DROP TABLE catalog_foods; --",
                Normalizer.normalize("Jalapeño", Normalizer.Form.NFD),
                Normalizer.normalize("Crème brûlée", Normalizer.Form.NFC),
            )
            val parsed = adversarialNames.map { name ->
                ParsedFoodItem(
                    name = name,
                    estimatedGrams = 100.0,
                    kcal = 120.0,
                    proteinG = 5.0,
                    carbsG = 15.0,
                    fatG = 4.0,
                )
            }
            val reviewed = reconcile(parsed)
            assertEquals(adversarialNames.size, reviewed.size)
            // Verify empty/punctuation-only items stay unlinked
            assertNull(reviewed[0].catalogMatch)
            assertNull(reviewed[1].catalogMatch)
            assertNull(reviewed[2].catalogMatch)
            assertNull(reviewed[5].catalogMatch)
            assertNull(reviewed[6].catalogMatch)
            // Verify catalog integrity untouched
            assertEquals(8455L, catalogDb.catalogDao().countFoods())
        } finally {
            catalogDb.close()
        }
    }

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
        // estimatedGrams must NOT become 5e8 while leaving kcal at stale 500.0!
        val updated = catalogItem.withUpdatedGrams(500_000_000.0)
        assertFalse(
            "Updated grams=5e8 with stale 100g kcal=500.0 violates catalog scaling invariant",
            updated.estimatedGrams == 500_000_000.0 && updated.kcal == 500.0,
        )
    }

    // =========================================================================
    // 4. ViewModel Concurrency, Double-Tap, SavedStateHandle & Input Probes
    // =========================================================================

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun probe4_settingsViewModel_rapidDoubleTapTestConnection_firesOnlyOnce() = runTest {
        val mainDispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(mainDispatcher)

        val userDb = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        val usageRepo = RoomAiUsageRepository(userDb)
        val prefsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val dataStore = PreferenceDataStoreFactory.create(
            scope = prefsScope,
            produceFile = { File(tempFolder.newFolder(), "settings_dbltap_prefs.preferences_pb") },
        )
        val prefsStore = UserPreferencesStore(dataStore)
        val gate = CompletableDeferred<Unit>()
        val requestCount = AtomicInteger(0)

        val slowClient = object : GeminiCloudClient {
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
                requestCount.incrementAndGet()
                gate.await()
                return GeminiTestConnectionResult.Success
            }
        }
        val keyStore = object : ApiKeyStore {
            override val status: Flow<ApiKeyStatus> = MutableStateFlow(ApiKeyStatus())
            override suspend fun getApiKey(): String? = null
            override suspend fun hasApiKey(): Boolean = false
            override suspend fun saveApiKey(rawKey: String) {}
            override suspend fun clearApiKey() {}
        }

        val vm = SettingsViewModel(
            savedStateHandle = SavedStateHandle(),
            apiKeyStore = keyStore,
            userPreferencesStore = prefsStore,
            geminiCloudClient = slowClient,
            aiUsageRepository = usageRepo,
        )

        try {
            runCurrent()
            // Rapid double-tap before dispatcher runs launched coroutine
            vm.testConnection(unsavedKeyInput = "unsaved-key-1234")
            vm.testConnection(unsavedKeyInput = "unsaved-key-1234")
            runCurrent()

            val testingDeadline = System.currentTimeMillis() + 5_000L
            while (vm.uiState.value.testConnectionState !is TestConnectionUiState.Testing &&
                System.currentTimeMillis() < testingDeadline
            ) {
                Thread.sleep(10)
                runCurrent()
            }
            assertTrue(vm.uiState.value.testConnectionState is TestConnectionUiState.Testing)

            // Ensure slowClient.testConnection has entered before releasing gate, and only once
            val reqDeadline = System.currentTimeMillis() + 5_000L
            while (requestCount.get() == 0 && System.currentTimeMillis() < reqDeadline) {
                Thread.sleep(10)
                runCurrent()
            }
            assertEquals(1, requestCount.get())

            gate.complete(Unit)
            val successDeadline = System.currentTimeMillis() + 5_000L
            while (vm.uiState.value.testConnectionState !is TestConnectionUiState.Success &&
                System.currentTimeMillis() < successDeadline
            ) {
                Thread.sleep(10)
                runCurrent()
            }

            assertEquals(1, requestCount.get())
            assertTrue(vm.uiState.value.testConnectionState is TestConnectionUiState.Success)
        } finally {
            vm.cancelAndJoinScope()
            prefsScope.cancel()
            userDb.close()
            Dispatchers.resetMain()
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun probe4_aiEstimatorViewModel_rapidDoubleTapEstimateAndConfirm_firesOnlyOnceEach() = runTest {
        val mainDispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(mainDispatcher)

        val userDb = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        val catalogFile = createEmptyCatalogDb()
        val catalogDb = CatalogDatabaseHolder.createFileCatalogDatabaseForTest(catalogFile.absolutePath)
        val usageRepo = RoomAiUsageRepository(userDb)
        val prefsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val dataStore = PreferenceDataStoreFactory.create(
            scope = prefsScope,
            produceFile = { File(tempFolder.newFolder(), "ai_dbltap_prefs.preferences_pb") },
        )
        val prefsStore = UserPreferencesStore(dataStore)
        val keyStore = object : ApiKeyStore {
            override val status: Flow<ApiKeyStatus> = MutableStateFlow(ApiKeyStatus(true, "••••1234"))
            override suspend fun getApiKey(): String = "AIzaTestKey1234"
            override suspend fun hasApiKey(): Boolean = true
            override suspend fun saveApiKey(rawKey: String) {}
            override suspend fun clearApiKey() {}
        }

        val estimateGate = CompletableDeferred<Unit>()
        val estimateCalls = AtomicInteger(0)
        val slowClient = object : GeminiCloudClient {
            override suspend fun estimateMeal(
                modelId: String,
                apiKey: String,
                prompt: String,
                image: EncodedMealImage?,
                enableGoogleSearchGrounding: Boolean,
            ): GeminiEstimateResult {
                estimateCalls.incrementAndGet()
                estimateGate.await()
                return GeminiEstimateResult.Success(
                    ParsedMealResult(
                        items = listOf(
                            ParsedFoodItem(
                                name = "Custom Smoothie",
                                estimatedGrams = 300.0,
                                kcal = 250.0,
                                proteinG = 20.0,
                                carbsG = 30.0,
                                fatG = 5.0,
                            )
                        )
                    )
                )
            }

            override suspend fun testConnection(
                modelId: String,
                apiKey: String,
            ): GeminiTestConnectionResult = GeminiTestConnectionResult.Success
        }
        val imagePreprocessor = object : ImagePreprocessor {
            override suspend fun prepareImage(uriString: String): EncodedMealImage =
                EncodedMealImage("image/jpeg", "ZmFrZQ==", 100, 100, 10)
        }

        val vm = AiEstimatorViewModel(
            savedStateHandle = SavedStateHandle(),
            apiKeyStore = keyStore,
            userPreferencesStore = prefsStore,
            estimateMealWithByokUseCase = EstimateMealWithByokUseCase(
                apiKeyStore = keyStore,
                userPreferencesStore = prefsStore,
                imagePreprocessor = imagePreprocessor,
                geminiCloudClient = slowClient,
                aiUsageRepository = usageRepo,
            ),
            reconcileAiItemsWithCatalogUseCase = ReconcileAiItemsWithCatalogUseCase(catalogDb.catalogDao()),
            confirmAiMealLogUseCase = ConfirmAiMealLogUseCase(userDb),
            targetDateIso = "2026-12-28",
            initialMealSlotName = MealSlot.LUNCH.name,
        )

        try {
            runCurrent()
            vm.updatePromptText("Smoothie")
            vm.estimateMeal()
            vm.estimateMeal()
            runCurrent()
            val estStartDeadline = System.currentTimeMillis() + 5_000L
            while (!vm.uiState.value.isEstimating && System.currentTimeMillis() < estStartDeadline) {
                Thread.sleep(10)
                runCurrent()
            }
            assertTrue(vm.uiState.value.isEstimating)
            estimateGate.complete(Unit)

            // Wait for IO/Default DB reconciliation
            val deadline = System.currentTimeMillis() + 5_000L
            while (!vm.uiState.value.isReviewSheetOpen && System.currentTimeMillis() < deadline) {
                Thread.sleep(10)
                runCurrent()
            }
            assertEquals(1, estimateCalls.get())
            assertTrue(vm.uiState.value.isReviewSheetOpen)

            // Rapid double-tap confirmAndLog
            vm.confirmAndLog()
            vm.confirmAndLog()
            runCurrent()
            assertTrue(
                vm.uiState.value.isConfirming ||
                    vm.uiState.value.confirmedNavigationEventId != null,
            )

            val confirmDeadline = System.currentTimeMillis() + 5_000L
            while (vm.uiState.value.confirmedNavigationEventId == null && System.currentTimeMillis() < confirmDeadline) {
                Thread.sleep(10)
                runCurrent()
            }

            val logCount = userDb.querySingleLong("SELECT COUNT(*) FROM food_logs")
            assertEquals(1L, logCount)
            assertEquals(0L, userDb.countFoodLogProvenanceViolations())
        } finally {
            vm.cancelAndJoinScope()
            prefsScope.cancel()
            catalogDb.close()
            userDb.close()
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
        val corruptedState = SavedStateHandle(
            mapOf(
                AiEstimatorViewModel.KEY_REVIEW_ITEMS_JSON to "{not-valid-json",
                AiEstimatorViewModel.KEY_REVIEW_SHEET_OPEN to true,
                AiEstimatorViewModel.KEY_MEAL_SLOT to "INVALID_SLOT",
                AiEstimatorViewModel.KEY_PENDING_CAPTURE_URI to "content://com.kcalio.app.fileprovider/ai_capture_images/pending.jpg",
            )
        )
        val userDb = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        val catalogDb = CatalogDatabaseHolder.createFileCatalogDatabaseForTest(createEmptyCatalogDb().absolutePath)
        val prefsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val prefsStore = UserPreferencesStore(
            PreferenceDataStoreFactory.create(
                scope = prefsScope,
                produceFile = { File(tempFolder.newFolder(), "corrupt_state_prefs.preferences_pb") },
            )
        )
        val keyStore = object : ApiKeyStore {
            override val status: Flow<ApiKeyStatus> = MutableStateFlow(ApiKeyStatus())
            override suspend fun getApiKey(): String? = null
            override suspend fun hasApiKey(): Boolean = false
            override suspend fun saveApiKey(rawKey: String) {}
            override suspend fun clearApiKey() {}
        }
        val client = ByokGeminiRestClient(engine = MockEngine { respond("{}", HttpStatusCode.OK) })
        val imagePreprocessor = object : ImagePreprocessor {
            override suspend fun prepareImage(uriString: String): EncodedMealImage =
                EncodedMealImage("image/jpeg", "ZmFrZQ==", 100, 100, 10)
        }
        val dispatcher = UnconfinedTestDispatcher()
        Dispatchers.setMain(dispatcher)
        val vm = AiEstimatorViewModel(
            savedStateHandle = corruptedState,
            apiKeyStore = keyStore,
            userPreferencesStore = prefsStore,
            estimateMealWithByokUseCase = EstimateMealWithByokUseCase(
                apiKeyStore = keyStore,
                userPreferencesStore = prefsStore,
                imagePreprocessor = imagePreprocessor,
                geminiCloudClient = client,
                aiUsageRepository = RoomAiUsageRepository(userDb),
            ),
            reconcileAiItemsWithCatalogUseCase = ReconcileAiItemsWithCatalogUseCase(catalogDb.catalogDao()),
            confirmAiMealLogUseCase = ConfirmAiMealLogUseCase(userDb),
            targetDateIso = "bad-date",
            initialMealSlotName = "BAD_SLOT",
            todayProvider = { LocalDate.of(2026, 12, 28) },
        )
        try {
            val state = withTimeout(3_000.milliseconds) { vm.uiState.first() }
            assertEquals(LocalDate.of(2026, 12, 28), state.targetDate)
            assertEquals(MealSlot.BREAKFAST, state.mealSlot)
            assertTrue(state.reviewItems.isEmpty())
            assertEquals(
                "content://com.kcalio.app.fileprovider/ai_capture_images/pending.jpg",
                state.pendingCaptureUri,
            )
        } finally {
            vm.cancelAndJoinScope()
            client.close()
            prefsScope.cancel()
            catalogDb.close()
            userDb.close()
            Dispatchers.resetMain()
        }
    }

    // =========================================================================
    // Helpers
    // =========================================================================

    private fun resolveAppFile(relativeToApp: String): File {
        return listOf(
            File(relativeToApp),
            File("app/$relativeToApp"),
        ).firstOrNull { it.isFile }
            ?: error("Could not locate $relativeToApp")
    }

    private fun resolveCatalogAssetFile(): File = resolveAppFile("src/main/assets/databases/catalog.db")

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
