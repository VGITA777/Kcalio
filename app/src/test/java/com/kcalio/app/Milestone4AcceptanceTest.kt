package com.kcalio.app

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.room3.useWriterConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.google.crypto.tink.Aead
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.KeysetHandle
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.aead.AeadConfig
import com.kcalio.app.data.ai.AiRoutingEngine
import com.kcalio.app.data.ai.ByokGeminiRestClient
import com.kcalio.app.data.ai.EncodedMealImage
import com.kcalio.app.data.ai.GeminiNanoClient
import com.kcalio.app.data.ai.ImagePreprocessor
import com.kcalio.app.data.ai.NanoDownloadEvent
import com.kcalio.app.data.ai.NanoImagePreprocessor
import com.kcalio.app.data.ai.NanoMealImage
import com.kcalio.app.data.ai.NanoParsedFoodItem
import com.kcalio.app.data.ai.NanoParsedMealResult
import com.kcalio.app.data.ai.NanoPromptGateway
import com.kcalio.app.data.ai.NetworkMonitor
import com.kcalio.app.data.local.backup.BackupResult
import com.kcalio.app.data.local.backup.JsonCsvExporter
import com.kcalio.app.data.local.backup.KcalioJsonExport
import com.kcalio.app.data.local.backup.RestoreResult
import com.kcalio.app.data.local.backup.WalSafeSqliteBackupManager
import com.kcalio.app.data.local.catalog.CatalogDatabaseHolder
import com.kcalio.app.data.local.preferences.UserPreferencesStore
import com.kcalio.app.data.local.security.EncryptedApiKeyStore
import com.kcalio.app.data.local.user.UserDatabase
import com.kcalio.app.data.local.user.UserDatabaseHolder
import com.kcalio.app.data.repository.RoomAiUsageRepository
import com.kcalio.app.data.repository.RoomDiaryRepository
import com.kcalio.app.domain.model.AiFallbackReason
import com.kcalio.app.domain.model.AiRoutingMode
import com.kcalio.app.domain.model.AiSource
import com.kcalio.app.domain.model.AiUsageSummary
import com.kcalio.app.domain.model.MealSlot
import com.kcalio.app.domain.model.NanoFeatureStatus
import com.kcalio.app.domain.usecase.ConfirmAiMealLogUseCase
import com.kcalio.app.domain.usecase.EstimateMealWithByokUseCase
import com.kcalio.app.domain.usecase.EstimateMealWithRoutingUseCase
import com.kcalio.app.domain.usecase.ReconcileAiItemsWithCatalogUseCase
import com.kcalio.app.ui.ai.AiEstimatorViewModel
import com.kcalio.app.ui.ai.AiEstimatorViewModelTest
import com.kcalio.app.ui.diary.DiaryViewModel
import com.kcalio.app.ui.settings.SettingsViewModel
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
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
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.StringWriter
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.time.Duration.Companion.milliseconds

class Milestone4AcceptanceTest {

    @get:Rule
    val mainDispatcherRule = AiEstimatorViewModelTest.MainDispatcherRule()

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
    fun buildDepsManifestKeepRulesAndUiApis_satisfyMilestone4Constraints() {
        val versionsToml = resolveProjectFile("gradle/libs.versions.toml").readText()
        val mlkitVersionMatch = Regex("""(?m)^\s*mlkitGenai\s*=\s*"([^"]+)"\s*$""").find(versionsToml)
        assertNotNull("mlkitGenai version must be pinned in gradle/libs.versions.toml", mlkitVersionMatch)
        assertEquals("1.0.0", mlkitVersionMatch!!.groupValues[1])
        assertTrue(versionsToml.contains("""name = "genai-prompt""""))
        assertTrue(versionsToml.contains("""name = "genai-schema""""))
        assertTrue(versionsToml.contains("""name = "genai-schema-compiler""""))

        val buildGradle = resolveAppFile("build.gradle.kts").readText()
        assertTrue(buildGradle.contains("implementation(libs.mlkit.genai.prompt)"))
        assertTrue(buildGradle.contains("implementation(libs.mlkit.genai.schema)"))
        assertTrue(buildGradle.contains("ksp(libs.mlkit.genai.schema.compiler)"))
        assertTrue(buildGradle.contains("schemaDirectory("))

        val userSchemaJson = resolveAppFile("schemas/com.kcalio.app.data.local.user.UserDatabase/2.json")
        assertTrue("Exported UserDatabase schema 2.json must exist", userSchemaJson.isFile)
        assertTrue(userSchemaJson.readText().contains(UserDatabaseHolder.USER_DB_IDENTITY_HASH))

        // AndroidManifest.xml permissions
        val manifestRoot = parseXml(resolveAppFile("src/main/AndroidManifest.xml")).documentElement
        val declaredPermissions = manifestRoot.childElements("uses-permission")
            .map { it.getAttribute("android:name") }
            .toSet()
        assertTrue("android.permission.INTERNET" in declaredPermissions)
        assertTrue("android.permission.ACCESS_NETWORK_STATE" in declaredPermissions)
        val forbiddenPermissions = setOf(
            "android.permission.READ_EXTERNAL_STORAGE",
            "android.permission.WRITE_EXTERNAL_STORAGE",
            "android.permission.MANAGE_EXTERNAL_STORAGE",
            "android.permission.READ_MEDIA_IMAGES",
            "android.permission.CAMERA",
        )
        assertTrue((declaredPermissions intersect forbiddenPermissions).isEmpty())

        // ProGuard / R8 keep rules for @Generable models
        val keepRules = resolveAppFile("src/main/keepRules/rules.keep").readText()
        assertTrue(keepRules.contains("com.kcalio.app.data.ai.NanoParsedMealResult"))
        assertTrue(keepRules.contains("com.kcalio.app.data.ai.NanoParsedFoodItem"))

        // Milestone 4 UI files: TextFieldState / SliderState only, no deprecated BasicTextField + VisualTransformation,
        // no stateless Slider(...), and no raw hex colors or .copy(alpha = ...)
        val uiDirs = listOf(
            resolveAppFile("src/main/java/com/kcalio/app/ui/settings"),
            resolveAppFile("src/main/java/com/kcalio/app/ui/ai"),
            resolveAppFile("src/main/java/com/kcalio/app/ui/diary"),
            resolveAppFile("src/main/java/com/kcalio/app/ui/components"),
            resolveAppFile("src/main/java/com/kcalio/app/ui/catalog"),
        )
        val deprecatedPatterns = listOf(
            Regex("""\bBasicTextField\s*\("""),
            Regex("""\bVisualTransformation\b"""),
            Regex("""\bSlider\s*\("""),
            Regex("""Color\s*\(\s*0x[0-9A-Fa-f]+"""),
            Regex("""\.copy\s*\(\s*alpha\s*="""),
        )
        val ktFiles = uiDirs.flatMap { dir ->
            dir.listFiles { f -> f.isFile && f.extension == "kt" }?.toList().orEmpty()
        }
        assertTrue(ktFiles.isNotEmpty())
        ktFiles.forEach { file ->
            val content = file.readText()
            deprecatedPatterns.forEach { pattern ->
                assertFalse(
                    "Forbidden UI pattern '${pattern.pattern}' found in ${file.name}",
                    pattern.containsMatchIn(content),
                )
            }
        }
    }

    @Test
    fun endToEndMilestone4Flow_auto429FailoverToNano_confirmLog_sqliteVaultBackupRestore_andKeyFreeExports() =
        runBlocking {
            val secretApiKey = "AIzaSyMilestone4AcceptanceKey4321"
            val dbDir = tempFolder.newFolder("m4_e2e_db")
            val cacheDir = tempFolder.newFolder("m4_e2e_cache")
            val liveDbFile = File(dbDir, "user.db")
            var userDb: UserDatabase? = UserDatabaseHolder.createFileUserDatabaseForTest(liveDbFile.absolutePath)
            fun getOrCreateDb(): UserDatabase =
                userDb ?: UserDatabaseHolder.createFileUserDatabaseForTest(liveDbFile.absolutePath).also { userDb = it }

            val catalogCopy = File(tempFolder.newFolder(), "catalog.db")
            resolveAppFile("src/main/assets/databases/catalog.db").copyTo(catalogCopy, overwrite = true)
            val catalogDb = CatalogDatabaseHolder.createFileCatalogDatabaseForTest(catalogCopy.absolutePath)

            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            val restClient = ByokGeminiRestClient(
                engine = MockEngine {
                    respond(
                        content = """{"error":{"code":429,"message":"Quota exceeded"}}""",
                        status = HttpStatusCode.TooManyRequests,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                },
            )
            val gateway = object : NanoPromptGateway {
                override suspend fun checkStatus(): NanoFeatureStatus = NanoFeatureStatus.AVAILABLE
                override fun download(): Flow<NanoDownloadEvent> = emptyFlow()
                override suspend fun warmup() = Unit
                override suspend fun supportsStructuredOutput(): Boolean = true
                override suspend fun generateStructuredMeal(
                    prompt: String,
                    image: NanoMealImage?,
                ): NanoParsedMealResult {
                    return NanoParsedMealResult(
                        items = listOf(
                            NanoParsedFoodItem(
                                name = "Chicken Quinoa Bowl",
                                estimatedGrams = 380.0,
                                kcal = 510.0,
                                proteinG = 42.0,
                                carbsG = 52.0,
                                fatG = 14.0,
                                assumptions = "Grilled chicken, cooked quinoa, olive oil drizzle",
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

            try {
                // 1. Tink-encrypted BYOK key + non-secret preferences
                val aead: Aead = KeysetHandle
                    .generateNew(KeyTemplates.get("AES256_GCM").toParameters())
                    .getPrimitive(RegistryConfiguration.get(), Aead::class.java)
                val keyFile = File(tempFolder.root, "m4_encrypted_api_key.pb")
                val apiKeyStore = EncryptedApiKeyStore.createForAead(keyFile, aead, scope)
                apiKeyStore.saveApiKey(secretApiKey)

                val prefsDataStore = PreferenceDataStoreFactory.create(
                    scope = scope,
                    produceFile = { File(tempFolder.root, "m4_preferences.preferences_pb") },
                )
                val prefsStore = UserPreferencesStore(prefsDataStore)
                prefsStore.setAiRoutingMode(AiRoutingMode.AUTO)

                val db = getOrCreateDb()
                val usageRepo = RoomAiUsageRepository(db, nowEpochMs = { 1_735_400_000_000L })
                val networkMonitor = object : NetworkMonitor {
                    override val isOnline: StateFlow<Boolean> = MutableStateFlow(true)
                }
                val routingEngine = AiRoutingEngine(
                    networkMonitor = networkMonitor,
                    apiKeyStore = apiKeyStore,
                    userPreferencesStore = prefsStore,
                    imagePreprocessor = object : ImagePreprocessor {
                        override suspend fun prepareImage(uriString: String): EncodedMealImage =
                            EncodedMealImage("image/jpeg", "ZmFrZQ==", 640, 480, 128)
                    },
                    nanoImagePreprocessor = object : NanoImagePreprocessor {
                        override suspend fun prepareImageForNano(uriString: String): NanoMealImage =
                            object : NanoMealImage {
                                override fun close() = Unit
                            }
                    },
                    geminiCloudClient = restClient,
                    geminiNanoClient = nanoClient,
                    aiUsageRepository = usageRepo,
                )

                val fixedToday = LocalDate.of(2026, 12, 28)
                val aiVm = AiEstimatorViewModel(
                    savedStateHandle = SavedStateHandle(),
                    apiKeyStore = apiKeyStore,
                    userPreferencesStore = prefsStore,
                    estimateMealWithByokUseCase = EstimateMealWithByokUseCase(
                        apiKeyStore = apiKeyStore,
                        userPreferencesStore = prefsStore,
                        imagePreprocessor = object : ImagePreprocessor {
                            override suspend fun prepareImage(uriString: String): EncodedMealImage =
                                EncodedMealImage("image/jpeg", "ZmFrZQ==", 640, 480, 128)
                        },
                        geminiCloudClient = restClient,
                        aiUsageRepository = usageRepo,
                    ),
                    reconcileAiItemsWithCatalogUseCase = ReconcileAiItemsWithCatalogUseCase(
                        catalogDao = catalogDb.catalogDao(),
                        idGenerator = { "m4-item-1" },
                    ),
                    confirmAiMealLogUseCase = ConfirmAiMealLogUseCase(db, nowEpochMs = { 1_735_400_010_000L }),
                    targetDateIso = fixedToday.toString(),
                    initialMealSlotName = MealSlot.LUNCH.name,
                    todayProvider = { fixedToday },
                    estimateMealWithRoutingUseCase = EstimateMealWithRoutingUseCase(routingEngine),
                    geminiNanoClient = nanoClient,
                    networkMonitor = networkMonitor,
                )

                // 2. Online BYOK 429 automatically falls back to Gemini Nano -> Review & Confirm
                aiVm.onEstimatorOpened()
                aiVm.updatePromptText("Chicken quinoa bowl")
                aiVm.estimateMeal()

                val staged = withTimeout(5_000.milliseconds) {
                    aiVm.uiState.first { !it.isEstimating && it.isReviewSheetOpen }
                }
                assertEquals(AiSource.ON_DEVICE_NANO, staged.lastEngineUsed)
                assertEquals(AiFallbackReason.RATE_LIMITED_429, staged.fallbackReason)
                assertEquals(AiSource.ON_DEVICE_NANO, staged.reviewItems.single().effectiveAiSource)

                aiVm.toggleSaveToMyFoods(staged.reviewItems.single().localId, true)
                aiVm.confirmAndLog()
                withTimeout(5_000.milliseconds) {
                    aiVm.uiState.first { it.confirmedNavigationEventId != null }
                }
                aiVm.viewModelScope.cancel()

                // 3. Verify SettingsViewModel dual usage counters
                val settingsVm = SettingsViewModel(
                    savedStateHandle = SavedStateHandle(),
                    apiKeyStore = apiKeyStore,
                    userPreferencesStore = prefsStore,
                    geminiCloudClient = restClient,
                    aiUsageRepository = usageRepo,
                    geminiNanoClient = nanoClient,
                )
                val settingsState = withTimeout(5_000.milliseconds) {
                    settingsVm.uiState.first {
                        it.cloudByokUsage.totalCount == 1 && it.onDeviceNanoUsage.totalCount == 1
                    }
                }
                assertEquals(AiUsageSummary(1, 0, 1), settingsState.cloudByokUsage)
                assertEquals(AiUsageSummary(1, 1, 0), settingsState.onDeviceNanoUsage)
                settingsVm.viewModelScope.cancel()

                // 4. WAL-safe .sqlite backup -> wipe live DB -> restore -> verify restored DB + preserved BYOK key
                var restoreCallbacks = 0
                val backupManager = WalSafeSqliteBackupManager(
                    liveDbFileProvider = { liveDbFile },
                    cacheDirProvider = { cacheDir },
                    databaseProvider = { getOrCreateDb() },
                    swapLockRunner = { block ->
                        block(
                            userDb,
                            {
                                userDb?.close()
                                userDb = null
                            },
                            { getOrCreateDb() },
                        )
                    },
                    onDatabaseRestored = { restoreCallbacks++ },
                    ioDispatcher = Dispatchers.IO,
                )

                val backupOut = ByteArrayOutputStream()
                assertEquals(BackupResult.Success, backupManager.exportSqliteBackupToStream(backupOut))
                val backupBytes = backupOut.toByteArray()
                assertFalse(backupBytes.decodeToString().contains(secretApiKey))

                // Clear live DB completely before restoring
                db.clearAllTables()
                assertTrue(RoomDiaryRepository(db).observeLogsForDate(fixedToday.toString()).first().isEmpty())

                assertEquals(
                    RestoreResult.Success,
                    backupManager.restoreSqliteBackupFromStream(ByteArrayInputStream(backupBytes)),
                )
                assertEquals(1, restoreCallbacks)

                val restoredDb = getOrCreateDb()
                val restoredLogs = RoomDiaryRepository(restoredDb).observeLogsForDate(fixedToday.toString()).first()
                assertEquals(1, restoredLogs.size)
                assertEquals("Chicken Quinoa Bowl", restoredLogs.single().foodName)
                assertEquals(AiSource.ON_DEVICE_NANO, restoredLogs.single().aiSource)

                restoredDb.useWriterConnection { conn ->
                    conn.usePrepared("INSERT INTO `custom_foods_fts`(`custom_foods_fts`, rank) VALUES('integrity-check', 1)") { stmt ->
                        stmt.step()
                    }
                }
                assertEquals(secretApiKey, apiKeyStore.getApiKey())

                // 5. Key-free JSON & RFC 4180 CSV exports
                val exporter = JsonCsvExporter(
                    customFoodDao = restoredDb.customFoodDao(),
                    catalogFavoriteDao = restoredDb.catalogFavoriteDao(),
                    foodLogDao = restoredDb.foodLogDao(),
                    goalDao = restoredDb.goalDao(),
                    weightDao = restoredDb.weightDao(),
                    aiUsageLogDao = restoredDb.aiUsageLogDao(),
                    userPreferencesStore = prefsStore,
                    clock = Clock.fixed(Instant.parse("2026-12-28T12:00:00Z"), ZoneOffset.UTC),
                )
                val jsonOut = ByteArrayOutputStream()
                exporter.exportJsonBackupToStream(jsonOut)
                val jsonText = jsonOut.toString(Charsets.UTF_8.name())
                assertFalse(jsonText.contains(secretApiKey))
                assertFalse(jsonText.contains("kcalio_tink_keyset"))
                val decodedJson = Json.decodeFromString(KcalioJsonExport.serializer(), jsonText)
                assertEquals("AUTO", decodedJson.settings.aiRoutingMode)
                assertEquals(1, decodedJson.data.foodLogs.size)
                assertEquals("ON_DEVICE_NANO", decodedJson.data.foodLogs.single().aiSource)

                val csvWriter = StringWriter()
                exporter.exportDiaryCsvToWriter(csvWriter)
                val csvText = csvWriter.toString()
                assertTrue(csvText.contains("\r\n"))
                assertTrue(csvText.contains("Chicken Quinoa Bowl"))
                assertFalse(csvText.contains(secretApiKey))

                // 6. DiaryViewModel hides AI entry points when DISABLED
                val diaryVm = DiaryViewModel(
                    savedStateHandle = SavedStateHandle(),
                    diaryRepository = RoomDiaryRepository(restoredDb),
                    customFoodRepository = com.kcalio.app.data.repository.RoomCustomFoodRepository(restoredDb),
                    goalRepository = com.kcalio.app.data.repository.RoomGoalRepository(restoredDb),
                    todayProvider = { fixedToday },
                    userPreferencesStore = prefsStore,
                )
                prefsStore.setAiRoutingMode(AiRoutingMode.DISABLED)
                val diaryDisabled = withTimeout(5_000.milliseconds) {
                    diaryVm.uiState.first { !it.isLoading && !it.isAiEnabled }
                }
                assertFalse(diaryDisabled.isAiEnabled)
                diaryVm.viewModelScope.cancel()
            } finally {
                nanoClient.close()
                restClient.close()
                scope.cancel()
                catalogDb.close()
                userDb?.close()
            }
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
}
