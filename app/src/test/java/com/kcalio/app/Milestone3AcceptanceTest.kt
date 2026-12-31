package com.kcalio.app

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room3.useReaderConnection
import com.google.crypto.tink.Aead
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.KeysetHandle
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.aead.AeadConfig
import com.kcalio.app.data.ai.ByokGeminiRestClient
import com.kcalio.app.data.ai.EncodedMealImage
import com.kcalio.app.data.ai.ImagePreprocessor
import com.kcalio.app.data.ai.MultiProviderByokClient
import com.kcalio.app.data.local.Fts5QuerySanitizer
import com.kcalio.app.data.local.catalog.CatalogDatabaseHolder
import com.kcalio.app.data.local.preferences.UserPreferencesStore
import com.kcalio.app.data.local.security.ApiKeyStatus
import com.kcalio.app.data.local.security.EncryptedApiKeyEnvelope
import com.kcalio.app.data.local.security.EncryptedApiKeyStore
import com.kcalio.app.data.local.user.UserDatabase
import com.kcalio.app.data.local.user.UserDatabaseHolder
import com.kcalio.app.data.repository.RoomAiUsageRepository
import com.kcalio.app.data.repository.RoomDiaryRepository
import com.kcalio.app.domain.model.AiProviderPreset
import com.kcalio.app.domain.model.AiSource
import com.kcalio.app.domain.model.AiUsageSummary
import com.kcalio.app.domain.model.ConfidenceLevel
import com.kcalio.app.domain.model.MealSlot
import com.kcalio.app.domain.model.PortionUnitNormalizer
import com.kcalio.app.domain.usecase.ConfirmAiMealLogUseCase
import com.kcalio.app.domain.usecase.EstimateMealByokOutcome
import com.kcalio.app.domain.usecase.EstimateMealWithByokUseCase
import com.kcalio.app.domain.usecase.ReconcileAiItemsWithCatalogUseCase
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.content.TextContent
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.w3c.dom.Element
import java.io.File
import java.time.LocalDate
import javax.xml.parsers.DocumentBuilderFactory

class Milestone3AcceptanceTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    companion object {
        @JvmStatic
        @BeforeClass
        fun registerTinkAead() {
            AeadConfig.register()
        }
    }

    @Test
    fun manifestXmlConfigsAndDependencyVersionEntries_satisfyMilestone3SecurityAndBackupRules() {
        val versionsToml = resolveProjectFile("gradle/libs.versions.toml").readText()
        val requiredVersionKeys = listOf(
            "room3",
            "composeBom",
            "datastore",
            "datastorePreferences",
            "tink",
            "ktor",
            "kotlinxSerializationJson",
        )
        val semverOrCalverRegex = Regex("""^\d+\.\d+\.\d+(?:[-+][0-9A-Za-z.-]+)?$""")
        requiredVersionKeys.forEach { key ->
            val regex = Regex("""(?m)^\s*${Regex.escape(key)}\s*=\s*"([^"]+)"\s*$""")
            val match = regex.find(versionsToml)
            assertNotNull("Missing version key '$key' in gradle/libs.versions.toml", match)
            val version = match!!.groupValues[1]
            assertTrue(
                "Version '$version' for '$key' must be valid semver/calver format",
                semverOrCalverRegex.matches(version),
            )
        }

        // AndroidManifest.xml verification
        val manifestDoc = parseXml(resolveAppFile("src/main/AndroidManifest.xml"))
        val manifestRoot = manifestDoc.documentElement

        val declaredPermissions = manifestRoot.childElements("uses-permission")
            .map { it.getAttribute("android:name") }
            .toSet()
        assertTrue(
            "INTERNET permission must be declared",
            "android.permission.INTERNET" in declaredPermissions,
        )
        assertTrue(
            "CAMERA permission must be declared for in-app barcode & nutrition label scanner",
            "android.permission.CAMERA" in declaredPermissions,
        )
        val declaredFeatures = manifestRoot.childElements("uses-feature")
            .associate { it.getAttribute("android:name") to it.getAttribute("android:required") }
        assertEquals("false", declaredFeatures["android.hardware.camera"])
        assertEquals("false", declaredFeatures["android.hardware.camera.autofocus"])
        val forbiddenPermissions = setOf(
            "android.permission.READ_EXTERNAL_STORAGE",
            "android.permission.WRITE_EXTERNAL_STORAGE",
            "android.permission.MANAGE_EXTERNAL_STORAGE",
            "android.permission.READ_MEDIA_IMAGES",
        )
        assertTrue(
            "Legacy storage permissions must not be requested: ${declaredPermissions intersect forbiddenPermissions}",
            (declaredPermissions intersect forbiddenPermissions).isEmpty(),
        )

        val application = manifestRoot.childElements("application").single()
        assertEquals("false", application.getAttribute("android:allowBackup"))
        assertEquals("@xml/backup_rules", application.getAttribute("android:fullBackupContent"))
        assertEquals("@xml/data_extraction_rules", application.getAttribute("android:dataExtractionRules"))
        assertEquals("@xml/network_security_config", application.getAttribute("android:networkSecurityConfig"))

        val networkSecurityConfig = resolveAppFile("src/main/res/xml/network_security_config.xml").readText()
        assertTrue(networkSecurityConfig.contains("cleartextTrafficPermitted=\"true\""))

        val fileProvider = application.childElements("provider")
            .single { it.getAttribute("android:name") == "androidx.core.content.FileProvider" }
        assertEquals("\${applicationId}.fileprovider", fileProvider.getAttribute("android:authorities"))
        assertEquals("false", fileProvider.getAttribute("android:exported"))
        assertEquals("true", fileProvider.getAttribute("android:grantUriPermissions"))
        val fileProviderMeta = fileProvider.childElements("meta-data").single()
        assertEquals("android.support.FILE_PROVIDER_PATHS", fileProviderMeta.getAttribute("android:name"))
        assertEquals("@xml/file_paths", fileProviderMeta.getAttribute("android:resource"))

        // backup_rules.xml (API 30) exclusions
        val backupDoc = parseXml(resolveAppFile("src/main/res/xml/backup_rules.xml"))
        assertExcludesSensitiveDomains(backupDoc.documentElement, "full-backup-content")

        // data_extraction_rules.xml (API 31+) exclusions for cloud-backup and device-transfer
        val dataExtractionDoc = parseXml(resolveAppFile("src/main/res/xml/data_extraction_rules.xml"))
        val cloudBackup = dataExtractionDoc.documentElement.childElements("cloud-backup").single()
        val deviceTransfer = dataExtractionDoc.documentElement.childElements("device-transfer").single()
        assertExcludesSensitiveDomains(cloudBackup, "cloud-backup")
        assertExcludesSensitiveDomains(deviceTransfer, "device-transfer")

        // file_paths.xml (internal cache only)
        val filePathsDoc = parseXml(resolveAppFile("src/main/res/xml/file_paths.xml"))
        val cachePaths = filePathsDoc.documentElement.childElements("cache-path")
        assertEquals(1, cachePaths.size)
        assertEquals("ai_capture_images", cachePaths.single().getAttribute("name"))
        assertEquals("ai_images/", cachePaths.single().getAttribute("path"))
        assertTrue(filePathsDoc.documentElement.childElements("external-path").isEmpty())
        assertTrue(filePathsDoc.documentElement.childElements("external-files-path").isEmpty())
    }

    @Test
    fun endToEndByokPipeline_reconcilesStagesConfirmsPassesSection63AndTracksUsage() = runBlocking {
        val secretApiKey = "AIzaSyMilestone3AcceptanceKey9876"
        val userDb = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        val catalogCopy = File(tempFolder.newFolder(), "catalog.db")
        resolveAppFile("src/main/assets/databases/catalog.db").copyTo(catalogCopy, overwrite = true)
        val catalogDb = CatalogDatabaseHolder.createFileCatalogDatabaseForTest(catalogCopy.absolutePath)

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val capturedRequests = mutableListOf<CapturedHttpRequest>()
        var respondWithRateLimit = false

        val restClient = MultiProviderByokClient(
            engine = MockEngine { request ->
                capturedRequests.add(request.capture())
                if (respondWithRateLimit) {
                    respond(
                        content = """{"error":{"code":429,"message":"Rate limit reached"}}""",
                        status = HttpStatusCode.TooManyRequests,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                } else {
                    respond(
                        content = """
                            {
                              "candidates": [
                                {
                                  "content": {
                                    "parts": [
                                      {
                                        "text": "{\"items\":[{\"name\":\"Banana\",\"estimatedGrams\":118,\"kcal\":105,\"proteinG\":1.3,\"carbsG\":27,\"fatG\":0.4,\"assumptions\":\"1 medium peeled banana\",\"confidence\":\"HIGH\"},{\"name\":\"Apple\",\"estimatedGrams\":180,\"kcal\":95,\"proteinG\":0.5,\"carbsG\":25,\"fatG\":0.3,\"servingQuantity\":1,\"servingUnit\":\"piece\",\"assumptions\":\"1 medium apple\",\"confidence\":\"HIGH\"},{\"name\":\"Spicy Tuna Roll\",\"estimatedGrams\":185,\"kcal\":290,\"proteinG\":16,\"carbsG\":36,\"fatG\":9,\"servingQuantity\":6,\"servingUnit\":\"pieces\",\"assumptions\":\"6-piece sushi roll with spicy mayo\",\"confidence\":\"MEDIUM\"},{\"name\":\"Miso Soup\",\"estimatedGrams\":240,\"kcal\":55,\"proteinG\":4,\"carbsG\":5,\"fatG\":2,\"assumptions\":\"Restaurant side cup\",\"confidence\":\"LOW\"}]}"
                                      }
                                    ]
                                  }
                                }
                              ]
                            }
                        """.trimIndent(),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                }
            },
        )

        try {
            // 1. Store encrypted API key with real Tink AEAD + DataStore
            val aead: Aead = KeysetHandle
                .generateNew(KeyTemplates.get("AES256_GCM").toParameters())
                .getPrimitive(RegistryConfiguration.get(), Aead::class.java)
            val keyFile = File(tempFolder.root, "encrypted_api_key.pb")
            val apiKeyStore = EncryptedApiKeyStore.createForAead(keyFile, aead, scope)
            apiKeyStore.saveApiKey(secretApiKey)
            assertFalse(
                "Encrypted key file must not contain plaintext key",
                keyFile.readBytes().decodeToString().contains(secretApiKey),
            )

            // 2. Configure non-secret AI settings in UserPreferencesStore
            val prefsDataStore = PreferenceDataStoreFactory.create(
                scope = scope,
                produceFile = { File(tempFolder.root, "kcalio_preferences.preferences_pb") },
            )
            val preferencesStore = UserPreferencesStore(prefsDataStore)
            preferencesStore.setCustomModel("gemini-3.6-flash")
            preferencesStore.setGoogleSearchGroundingEnabled(true)

            // 3. Run EstimateMealWithByokUseCase with fake-encoded meal photo
            val aiUsageRepo = RoomAiUsageRepository(userDb, nowEpochMs = { 1_735_380_000_000L })
            val imagePreprocessor = object : ImagePreprocessor {
                override suspend fun prepareImage(uriString: String): EncodedMealImage {
                    return EncodedMealImage(
                        mimeType = "image/jpeg",
                        base64Data = "/9j/4AAQSkZJRg==",
                        widthPx = 1024,
                        heightPx = 768,
                        byteSize = 4096,
                    )
                }
            }
            val estimateUseCase = EstimateMealWithByokUseCase(
                apiKeyStore = apiKeyStore,
                userPreferencesStore = preferencesStore,
                imagePreprocessor = imagePreprocessor,
                byokAiClient = restClient,
                aiUsageRepository = aiUsageRepo,
            )

            val estimateOutcome = estimateUseCase(
                prompt = "Banana, apple, spicy tuna roll and miso soup",
                imageUri = "content://com.kcalio.app.fileprovider/ai_capture_images/meal_test.jpg",
            )
            assertTrue("Expected Success outcome, got $estimateOutcome", estimateOutcome is EstimateMealByokOutcome.Success)
            val successOutcome = estimateOutcome as EstimateMealByokOutcome.Success
            assertEquals("gemini-3.6-flash", successOutcome.modelId)
            assertTrue(successOutcome.groundingUsed)

            // Verify outbound Ktor request contract
            assertEquals(1, capturedRequests.size)
            val sentRequest = capturedRequests.single()
            assertTrue(sentRequest.url.endsWith("/v1beta/models/gemini-3.6-flash:generateContent"))
            assertEquals(secretApiKey, sentRequest.apiKeyHeader)
            val requestJson = Json.parseToJsonElement(sentRequest.bodyText).jsonObject
            val genConfig = requestJson["generationConfig"]!!.jsonObject
            assertEquals("application/json", genConfig["responseMimeType"]!!.jsonPrimitive.content)
            assertNotNull(genConfig["responseJsonSchema"])
            assertNotNull(requestJson["tools"]?.jsonArray?.single()?.jsonObject?.get("google_search"))
            val parts = requestJson["contents"]!!.jsonArray.single().jsonObject["parts"]!!.jsonArray
            val inlineData = parts[1].jsonObject["inlineData"]!!.jsonObject
            assertEquals("image/jpeg", inlineData["mimeType"]!!.jsonPrimitive.content)
            assertEquals("/9j/4AAQSkZJRg==", inlineData["data"]!!.jsonPrimitive.content)

            // 4. Reconcile against real bundled catalog.db via FTS5
            var idSeq = 0
            val reconcileUseCase = ReconcileAiItemsWithCatalogUseCase(
                catalogDao = catalogDb.catalogDao(),
                idGenerator = { "acc-${++idSeq}" },
            )
            val stagedItems = reconcileUseCase(successOutcome.result, originEngine = AiSource.CLOUD_BYOK)
            assertEquals(4, stagedItems.size)

            // Raw AI estimates MUST NOT be written to food_logs before Review & Confirm
            assertEquals(0L, userDb.querySingleLong("SELECT COUNT(*) FROM food_logs"))

            // Item 0: Banana -> matched in catalog.db; user rescales portion & adds note (stays CATALOG)
            val bananaReview = stagedItems[0]
            assertTrue("Expected Banana to match bundled catalog.db", bananaReview.isUnmodifiedCatalogMatch)
            assertFalse(bananaReview.canSaveToMyFoods)
            val bananaConfirmed = bananaReview
                .withUpdatedGrams(150.0)
                .withEditedField(assumptions = "Verified scale weight", confidence = ConfidenceLevel.HIGH)
            assertTrue(bananaConfirmed.isUnmodifiedCatalogMatch)
            assertEquals(AiSource.CATALOG, bananaConfirmed.effectiveAiSource)

            // Item 1: Apple -> matched in catalog.db; user edits nutrition & saves to My Foods (flips to CLOUD_BYOK)
            val appleReview = stagedItems[1]
            assertTrue("Expected Apple to match bundled catalog.db", appleReview.isUnmodifiedCatalogMatch)
            val appleConfirmed = appleReview
                .withEditedField(name = "Honeycrisp Apple w/ Cinnamon", kcal = 115.0)
                .withSaveToMyFoods(true)
            assertFalse(appleConfirmed.isUnmodifiedCatalogMatch)
            assertEquals(AiSource.CLOUD_BYOK, appleConfirmed.effectiveAiSource)
            assertTrue(appleConfirmed.saveToMyFoods)

            // Item 2: Spicy Tuna Roll -> unlinked AI item, logged without saving to My Foods
            val rollConfirmed = stagedItems[2]
            assertNull(rollConfirmed.catalogMatch)
            assertEquals(AiSource.CLOUD_BYOK, rollConfirmed.effectiveAiSource)

            // Item 3: Miso Soup -> excluded by user in Review & Confirm sheet
            val misoExcluded = stagedItems[3].withIncluded(false)

            // 5. Confirm via ConfirmAiMealLogUseCase and verify user.db provenance & §6.3 SQL query
            val logDate = LocalDate.of(2026, 12, 28)
            val confirmUseCase = ConfirmAiMealLogUseCase(userDb, nowEpochMs = { 1_735_380_050_000L })
            val insertedIds = confirmUseCase(
                date = logDate,
                mealSlot = MealSlot.LUNCH,
                items = listOf(bananaConfirmed, appleConfirmed, rollConfirmed, misoExcluded),
            )
            assertEquals(3, insertedIds.size)

            val diaryRepo = RoomDiaryRepository(database = userDb, catalogDatabase = catalogDb)
            val persistedLogs = diaryRepo.observeLogsForDate(logDate.toString()).first()
            assertEquals(3, persistedLogs.size)

            val persistedBanana = persistedLogs.first { it.id == insertedIds[0] }
            assertEquals(AiSource.CATALOG, persistedBanana.aiSource)
            assertEquals(bananaConfirmed.catalogMatch!!.catalogFoodId, persistedBanana.catalogFoodId)
            assertNull(persistedBanana.customFoodId)
            // Deterministic portion metadata parity without fragile conditional branching [X-21]
            assertFalse(
                "Catalog-reconciled servingUnit must never be a gram unit",
                bananaConfirmed.servingUnit?.let(PortionUnitNormalizer::isGramUnit) == true,
            )
            assertEquals(bananaConfirmed.servingUnit, persistedBanana.portionUnit)
            assertEquals(bananaConfirmed.servingQuantity, persistedBanana.portionQuantity)

            val persistedApple = persistedLogs.first { it.id == insertedIds[1] }
            assertEquals("Honeycrisp Apple w/ Cinnamon", persistedApple.foodName)
            assertEquals(AiSource.CLOUD_BYOK, persistedApple.aiSource)
            assertNull(persistedApple.catalogFoodId)
            assertNotNull(persistedApple.customFoodId)
            assertEquals(1.0, persistedApple.portionQuantity!!, 1e-6)
            assertEquals("piece", persistedApple.portionUnit)

            val persistedRoll = persistedLogs.first { it.id == insertedIds[2] }
            assertEquals("Spicy Tuna Roll", persistedRoll.foodName)
            assertEquals(AiSource.CLOUD_BYOK, persistedRoll.aiSource)
            assertNull(persistedRoll.catalogFoodId)
            assertNull(persistedRoll.customFoodId)
            assertEquals(6.0, persistedRoll.portionQuantity!!, 1e-6)
            assertEquals("piece", persistedRoll.portionUnit)

            // Verify custom_foods FTS5 sync for saved item
            val ftsMatchIds = userDb.customFoodDao()
                .searchFts(Fts5QuerySanitizer.sanitize("Honeycrisp Cinnamon")!!)
                .map { it.id }
            assertEquals(listOf(persistedApple.customFoodId!!), ftsMatchIds)

            // Verify table counts and database-schema.md §6.3 SQL provenance & portion invariants == 0 invalid rows
            assertEquals(3L, userDb.querySingleLong("SELECT COUNT(*) FROM food_logs"))
            assertEquals(1L, userDb.querySingleLong("SELECT COUNT(*) FROM food_log_catalog_sources"))
            assertEquals(1L, userDb.querySingleLong("SELECT COUNT(*) FROM food_log_custom_sources"))
            assertEquals(1L, userDb.querySingleLong("SELECT COUNT(*) FROM custom_foods"))
            val savedApplePortions = userDb.customFoodDao().getPortionsForFood(persistedApple.customFoodId!!)
            val expectedPortionCount = 1L + (appleConfirmed.catalogMatch?.portions?.count {
                val normalized = PortionUnitNormalizer.normalizeUnitLabel(it.unitLabel)
                normalized.isNotBlank() &&
                    !PortionUnitNormalizer.isGramUnit(normalized) &&
                    !normalized.equals("piece", ignoreCase = true)
            } ?: 0)
            assertEquals(expectedPortionCount, userDb.querySingleLong("SELECT COUNT(*) FROM custom_food_portions"))
            val primaryApplePortion = savedApplePortions.first { it.sortOrder == 0 }
            assertEquals("piece", primaryApplePortion.unitLabel)
            assertEquals(180.0, primaryApplePortion.gramsPerUnit, 1e-6)
            assertEquals(1.0, primaryApplePortion.defaultQuantity, 1e-6)
            val expectedLogPortionCount = listOf(bananaConfirmed, appleConfirmed, rollConfirmed).count {
                it.servingQuantity != null &&
                    it.servingUnit != null &&
                    !PortionUnitNormalizer.isGramUnit(it.servingUnit)
            }.toLong()
            assertTrue(expectedLogPortionCount >= 2L)
            assertEquals(expectedLogPortionCount, userDb.querySingleLong("SELECT COUNT(*) FROM food_log_portions"))
            assertEquals(0L, userDb.countSection63ProvenanceViolations())
            assertEquals(0L, userDb.countFoodLogPortionViolations())
            assertEquals(0L, userDb.countForeignKeyViolations())

            // 6. Execute a failing Cloud BYOK attempt and verify ai_usage_logs telemetry counters
            respondWithRateLimit = true
            val failedOutcome = estimateUseCase(prompt = "Espresso", imageUri = null)
            assertTrue(failedOutcome is EstimateMealByokOutcome.Failure.ClientFailure)

            assertEquals(
                AiUsageSummary(totalCount = 2, successCount = 1, failureCount = 1),
                aiUsageRepo.observeUsage(AiSource.CLOUD_BYOK).first(),
            )
            assertEquals(
                AiUsageSummary(totalCount = 0, successCount = 0, failureCount = 0),
                aiUsageRepo.observeUsage(AiSource.ON_DEVICE_NANO).first(),
            )
        } finally {
            restClient.close()
            scope.coroutineContext.job.cancelAndJoin()
            catalogDb.close()
            userDb.close()
        }
    }

    @Test
    fun sourceAndRuntimeSecretHygiene_noHardcodedKeysOrHeaderLogging() = runBlocking {
        val sensitiveFiles = listOf(
            "src/main/java/com/kcalio/app/data/ai/ByokHttpSupport.kt",
            "src/main/java/com/kcalio/app/data/ai/ByokGeminiRestClient.kt",
            "src/main/java/com/kcalio/app/data/ai/OpenAiCompatibleRestClient.kt",
            "src/main/java/com/kcalio/app/data/ai/AnthropicRestClient.kt",
            "src/main/java/com/kcalio/app/data/ai/MultiProviderByokClient.kt",
            "src/main/java/com/kcalio/app/data/ai/GeminiNanoClient.kt",
            "src/main/java/com/kcalio/app/data/local/security/EncryptedApiKeyStore.kt",
            "src/main/java/com/kcalio/app/data/local/security/TinkKeyStoreManager.kt",
            "src/main/java/com/kcalio/app/data/local/preferences/UserPreferencesStore.kt",
            "src/main/java/com/kcalio/app/ui/settings/SettingsViewModel.kt",
            "src/main/java/com/kcalio/app/ui/settings/SettingsScreen.kt",
            "src/main/java/com/kcalio/app/ui/ai/AiEstimatorViewModel.kt",
        )

        val hardcodedGoogleKeyRegex = Regex("""AIza[0-9A-Za-z\-_]{15,}""")
        val androidLogCallRegex = Regex("""\bLog\.(v|d|i|w|e|wtf)\s*\(""")
        val stdoutPrintRegex = Regex("""\bprintln\s*\(""")

        sensitiveFiles.forEach { relPath ->
            val sourceText = resolveAppFile(relPath).readText()
            assertFalse(
                "Hardcoded Gemini API key pattern detected in $relPath",
                hardcodedGoogleKeyRegex.containsMatchIn(sourceText),
            )
            assertFalse(
                "Logcat call detected in secret-handling file $relPath",
                androidLogCallRegex.containsMatchIn(sourceText),
            )
            assertFalse(
                "println() call detected in secret-handling file $relPath",
                stdoutPrintRegex.containsMatchIn(sourceText),
            )
        }

        // Verify BYOK HTTP support and REST clients never install Ktor Logging plugin
        listOf(
            "src/main/java/com/kcalio/app/data/ai/ByokHttpSupport.kt",
            "src/main/java/com/kcalio/app/data/ai/ByokGeminiRestClient.kt",
            "src/main/java/com/kcalio/app/data/ai/OpenAiCompatibleRestClient.kt",
            "src/main/java/com/kcalio/app/data/ai/AnthropicRestClient.kt",
            "src/main/java/com/kcalio/app/data/ai/MultiProviderByokClient.kt",
        ).forEach { relPath ->
            val clientSource = resolveAppFile(relPath).readText()
            assertFalse(
                "$relPath must not import or install Ktor Logging",
                clientSource.contains("io.ktor.client.plugins.logging"),
            )
        }

        // Verify EncryptedApiKeyEnvelope.toString() and EncryptedApiKeyStore status/toString() redact secret contents
        val probeSecret = "AIzaSyTopSecretValue0000"
        val legacyEnvelope = EncryptedApiKeyEnvelope(apiKey = probeSecret)
        assertEquals("EncryptedApiKeyEnvelope(configured=true)", legacyEnvelope.toString())
        assertFalse(legacyEnvelope.toString().contains(probeSecret))

        val multiProviderEnvelope = EncryptedApiKeyEnvelope(
            keysByProvider = mapOf(AiProviderPreset.GEMINI.name to probeSecret),
        )
        assertEquals("EncryptedApiKeyEnvelope(configured=true)", multiProviderEnvelope.toString())
        assertFalse(multiProviderEnvelope.toString().contains(probeSecret))

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val aead: Aead = KeysetHandle
                .generateNew(KeyTemplates.get("AES256_GCM").toParameters())
                .getPrimitive(RegistryConfiguration.get(), Aead::class.java)
            val store = EncryptedApiKeyStore.createForAead(
                File(tempFolder.newFolder(), "hygiene_key.pb"),
                aead,
                scope,
            )
            store.saveApiKey(probeSecret)
            val status = store.status.first()
            assertEquals(ApiKeyStatus(isConfigured = true, maskedPreview = "••••0000"), status)
            assertFalse(status.toString().contains(probeSecret))
            assertFalse(store.toString().contains(probeSecret))
        } finally {
            scope.coroutineContext.job.cancelAndJoin()
        }

        // Verify ViewModels declare no SavedStateHandle keys for API secrets
        val settingsVmClass = com.kcalio.app.ui.settings.SettingsViewModel::class.java
        val settingsKeyConstants = settingsVmClass.declaredFields
            .filter { it.name.startsWith("KEY_") && it.type == String::class.java }
            .map {
                it.isAccessible = true
                it.get(null) as String
            }
        assertTrue(settingsKeyConstants.none { "api_key" in it.lowercase() })

        val aiVmClass = com.kcalio.app.ui.ai.AiEstimatorViewModel::class.java
        val aiKeyConstants = aiVmClass.declaredFields
            .filter { it.name.startsWith("KEY_") && it.type == String::class.java }
            .map {
                it.isAccessible = true
                it.get(null) as String
            }
        assertTrue(aiKeyConstants.none { "api_key" in it.lowercase() })
    }

    private data class CapturedHttpRequest(
        val url: String,
        val apiKeyHeader: String?,
        val bodyText: String,
    )

    private fun HttpRequestData.capture(): CapturedHttpRequest {
        val text = (body as? TextContent)?.text ?: ""
        return CapturedHttpRequest(
            url = url.toString(),
            apiKeyHeader = headers[ByokGeminiRestClient.API_KEY_HEADER],
            bodyText = text,
        )
    }

    private fun assertExcludesSensitiveDomains(container: Element, label: String) {
        val excludes = container.childElements("exclude")
            .map { it.getAttribute("domain") to it.getAttribute("path") }
            .toSet()
        assertTrue(
            "[$label] must exclude root='.' (found $excludes)",
            ("root" to ".") in excludes,
        )
        assertTrue(
            "[$label] must exclude file='.' (found $excludes)",
            ("file" to ".") in excludes,
        )
        assertTrue(
            "[$label] must exclude database='.' (found $excludes)",
            ("database" to ".") in excludes,
        )
        assertTrue(
            "[$label] must exclude file='datastore/.' (found $excludes)",
            ("file" to "datastore/.") in excludes,
        )
        assertTrue(
            "[$label] must exclude sharedpref='.' (found $excludes)",
            ("sharedpref" to ".") in excludes,
        )
        assertTrue(
            "[$label] must exclude external='.' (found $excludes)",
            ("external" to ".") in excludes,
        )
    }

    private fun parseXml(file: File): org.w3c.dom.Document {
        val factory = DocumentBuilderFactory.newInstance()
        factory.isNamespaceAware = false
        return factory.newDocumentBuilder().parse(file)
    }

    private fun Element.childElements(tagName: String): List<Element> {
        val list = mutableListOf<Element>()
        val nodes = childNodes
        for (i in 0 until nodes.length) {
            val node = nodes.item(i)
            if (node is Element && node.tagName == tagName) {
                list.add(node)
            }
        }
        return list
    }

    private fun resolveAppFile(relativeFromApp: String): File {
        return listOf(
            File(relativeFromApp),
            File("app", relativeFromApp),
        ).firstOrNull { it.exists() }
            ?: error("Could not locate app file '$relativeFromApp'")
    }

    private fun resolveProjectFile(relativeFromRoot: String): File {
        return listOf(
            File(relativeFromRoot),
            File("..", relativeFromRoot),
        ).firstOrNull { it.exists() }
            ?: error("Could not locate project file '$relativeFromRoot'")
    }

    private suspend fun UserDatabase.querySingleLong(sql: String): Long {
        return useReaderConnection { conn ->
            conn.usePrepared(sql) { stmt ->
                assertTrue("Expected row for SQL: $sql", stmt.step())
                stmt.getLong(0)
            }
        }
    }

    private suspend fun UserDatabase.countForeignKeyViolations(): Long {
        return useReaderConnection { conn ->
            conn.usePrepared("PRAGMA foreign_key_check;") { stmt ->
                var count = 0L
                while (stmt.step()) count++
                count
            }
        }
    }

    private suspend fun UserDatabase.countSection63ProvenanceViolations(): Long {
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

    private suspend fun UserDatabase.countFoodLogPortionViolations(): Long {
        val sql = """
            SELECT COUNT(*) FROM food_log_portions flp
            LEFT JOIN food_logs fl ON fl.id = flp.food_log_id
            WHERE fl.id IS NULL
               OR typeof(flp.quantity) NOT IN ('integer', 'real')
               OR flp.quantity <= 0.0
               OR flp.quantity > 1e9
               OR typeof(flp.unit_label) != 'text'
               OR length(trim(flp.unit_label)) = 0
               OR lower(trim(flp.unit_label)) = 'g'
        """.trimIndent()
        return querySingleLong(sql)
    }
}
