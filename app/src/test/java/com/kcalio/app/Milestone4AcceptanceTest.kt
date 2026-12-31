package com.kcalio.app

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.SavedStateHandle
import androidx.room3.useWriterConnection
import com.google.crypto.tink.Aead
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.KeysetHandle
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.aead.AeadConfig
import com.kcalio.app.data.ai.AiRoutingEngine
import com.kcalio.app.data.ai.EncodedMealImage
import com.kcalio.app.data.ai.GeminiNanoClient
import com.kcalio.app.data.ai.ImagePreprocessor
import com.kcalio.app.data.ai.MultiProviderByokClient
import com.kcalio.app.data.ai.NanoDownloadEvent
import com.kcalio.app.data.ai.NanoImagePreprocessor
import com.kcalio.app.data.ai.NanoMealImage
import com.kcalio.app.data.ai.NanoPromptGateway
import com.kcalio.app.data.ai.NetworkMonitor
import com.kcalio.app.data.local.backup.BackupResult
import com.kcalio.app.data.local.backup.ExportResult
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
import com.kcalio.app.data.repository.RoomWeightRepository
import com.kcalio.app.domain.model.AiFallbackReason
import com.kcalio.app.domain.model.AiProviderPreset
import com.kcalio.app.domain.model.AiProviderProtocol
import com.kcalio.app.domain.model.AiRoutingMode
import com.kcalio.app.domain.model.AiSource
import com.kcalio.app.domain.model.AiUsageSummary
import com.kcalio.app.domain.model.ConfidenceLevel
import com.kcalio.app.domain.model.MealSlot
import com.kcalio.app.domain.model.NanoFeatureStatus
import com.kcalio.app.domain.model.ParsedFoodItem
import com.kcalio.app.domain.model.ParsedMealResult
import com.kcalio.app.domain.usecase.ConfirmAiMealLogUseCase
import com.kcalio.app.domain.usecase.EstimateMealWithByokUseCase
import com.kcalio.app.domain.usecase.EstimateMealWithRoutingUseCase
import com.kcalio.app.domain.usecase.ReconcileAiItemsWithCatalogUseCase
import com.kcalio.app.ui.ai.AiEstimatorViewModel
import com.kcalio.app.ui.ai.AiEstimatorViewModelTest
import com.kcalio.app.ui.settings.SettingsViewModel
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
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
import java.util.concurrent.atomic.AtomicInteger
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
        assertNotNull("mlkitGenai version must be declared in gradle/libs.versions.toml", mlkitVersionMatch)
        val mlkitVersion = mlkitVersionMatch!!.groupValues[1]
        assertTrue(
            "mlkitGenai version '$mlkitVersion' must be a valid semver string",
            Regex("""^\d+\.\d+\.\d+(?:-[0-9A-Za-z.\-]+)?$""").matches(mlkitVersion),
        )
        assertTrue(versionsToml.contains("""name = "genai-prompt""""))
        assertTrue(versionsToml.contains("""name = "genai-schema""""))
        assertTrue(versionsToml.contains("""name = "genai-schema-compiler""""))

        val buildGradle = resolveAppFile("build.gradle.kts").readText()
        assertTrue(buildGradle.contains(""""fullImplementation"(libs.mlkit.genai.prompt)"""))
        assertTrue(buildGradle.contains(""""fullImplementation"(libs.mlkit.genai.schema)"""))
        assertTrue(buildGradle.contains(""""kspFull"(libs.mlkit.genai.schema.compiler)"""))
        assertFalse(buildGradle.contains("implementation(libs.mlkit.genai.prompt)"))
        assertFalse(buildGradle.contains("implementation(libs.mlkit.genai.schema)"))
        assertFalse(buildGradle.contains("ksp(libs.mlkit.genai.schema.compiler)"))
        assertTrue(buildGradle.contains("flavorDimensions += \"distribution\""))
        assertTrue(buildGradle.contains("create(\"foss\")"))
        assertTrue(buildGradle.contains("create(\"full\")"))
        assertTrue(buildGradle.contains("dependenciesInfo"))
        assertTrue(buildGradle.contains("includeInApk = false"))
        assertTrue(buildGradle.contains("includeInBundle = false"))
        assertTrue(buildGradle.contains("vcsInfo"))
        assertTrue(buildGradle.contains("include = false"))
        assertTrue(buildGradle.contains("isPreserveFileTimestamps = false"))
        assertTrue(buildGradle.contains("isReproducibleFileOrder = true"))
        assertFalse(
            "release buildType must not unconditionally sign with debug keystore",
            buildGradle.contains("signingConfig = signingConfigs.getByName(\"debug\")\n            signingConfigs.findByName(\"release\")") ||
                buildGradle.contains("signingConfig = signingConfigs.getByName(\"debug\")\r\n            signingConfigs.findByName(\"release\")"),
        )
        assertTrue(buildGradle.contains("verifyFossDependencies"))
        assertTrue(buildGradle.contains("schemaDirectory("))

        val releaseWorkflow = resolveProjectFile(".github/workflows/release.yml").readText()
        assertTrue(
            "release.yml must build with JDK 21 matching JavaVersion.VERSION_21 / JvmTarget.JVM_21",
            releaseWorkflow.contains("java-version: \"21\""),
        )
        assertTrue(
            "release.yml must pin TZ: UTC for deterministic release builds",
            releaseWorkflow.contains("TZ: UTC"),
        )
        assertTrue(
            "release.yml must verify META-INF/version-control-info.textproto is absent from release APKs",
            releaseWorkflow.contains("META-INF/version-control-info.textproto"),
        )
        assertTrue(
            "release.yml must verify full and foss APKs share the same signing certificate SHA-256",
            releaseWorkflow.contains("FULL_CERT_SHA256") && releaseWorkflow.contains("FOSS_CERT_SHA256"),
        )

        val settingsGradle = resolveProjectFile("settings.gradle.kts").readText()
        assertFalse(
            "foojay-resolver-convention must be removed for F-Droid reproducibility",
            settingsGradle.contains("foojay-resolver-convention"),
        )
        val daemonJvmProps = listOf(
            File("gradle/gradle-daemon-jvm.properties"),
            File("../gradle/gradle-daemon-jvm.properties"),
        ).any { it.exists() }
        assertFalse("gradle/gradle-daemon-jvm.properties must be deleted for F-Droid compliance", daemonJvmProps)

        val userSchemaJson = resolveAppFile("schemas/com.kcalio.app.data.local.user.UserDatabase/3.json")
        assertTrue("Exported UserDatabase schema 3.json must exist", userSchemaJson.isFile)
        assertTrue(userSchemaJson.readText().contains(UserDatabaseHolder.USER_DB_IDENTITY_HASH))

        // AndroidManifest.xml permissions & optional camera hardware features
        val manifestRoot = parseXml(resolveAppFile("src/main/AndroidManifest.xml")).documentElement
        val declaredPermissions = manifestRoot.childElements("uses-permission")
            .map { it.getAttribute("android:name") }
            .toSet()
        assertTrue("android.permission.INTERNET" in declaredPermissions)
        assertTrue("android.permission.ACCESS_NETWORK_STATE" in declaredPermissions)
        assertTrue("android.permission.CAMERA" in declaredPermissions)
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
        assertTrue((declaredPermissions intersect forbiddenPermissions).isEmpty())

        // ProGuard / R8 keep rules for @Generable models belong strictly in full flavor
        val mainKeepRules = resolveAppFile("src/main/keepRules/rules.keep").readText()
        assertFalse(mainKeepRules.contains("NanoParsedMealResult"))
        assertFalse(mainKeepRules.contains("ComponentRegistrar"))

        val fullKeepRules = resolveAppFile("src/full/keepRules/rules.keep").readText()
        assertTrue(fullKeepRules.contains("com.kcalio.app.data.ai.NanoParsedMealResult"))
        assertTrue(fullKeepRules.contains("com.kcalio.app.data.ai.NanoParsedFoodItem"))
        assertTrue(fullKeepRules.contains("com.google.mlkit.genai.schema.guided.GenerableProvider"))
        assertTrue(fullKeepRules.contains("com.google.firebase.components.ComponentRegistrar"))

        // Recursively scan ALL subdirectories under ui/, ignoring comments.
        // Design token definitions in ui/theme/Color.kt are allowed to construct Color(0x...) literals.
        val uiRoot = resolveAppFile("src/main/java/com/kcalio/app/ui")
        val rawHexPattern = Regex("""Color\s*\(\s*0x[0-9A-Fa-f]+""")
        val forbiddenCodePatterns = listOf(
            Regex("""\bBasicTextField\s*\("""),
            Regex("""\bVisualTransformation\b"""),
            Regex("""\bSlider\s*\("""),
            Regex("""\.copy\s*\(\s*alpha\s*="""),
        )
        val ktFiles = uiRoot.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .toList()
        assertTrue(ktFiles.isNotEmpty())
        ktFiles.forEach { file ->
            val codeOnly = stripKotlinComments(file.readText())
            val relativePath = file.relativeTo(uiRoot).invariantSeparatorsPath
            forbiddenCodePatterns.forEach { pattern ->
                assertFalse(
                    "Forbidden UI pattern '${pattern.pattern}' found in $relativePath",
                    pattern.containsMatchIn(codeOnly),
                )
            }
            if (relativePath != "theme/Color.kt") {
                assertFalse(
                    "Forbidden raw hex color '${rawHexPattern.pattern}' found in $relativePath",
                    rawHexPattern.containsMatchIn(codeOnly),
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
            val restClient = MultiProviderByokClient(
                engine = MockEngine {
                    respond(
                        content = """{"error":{"code":429,"message":"Quota exceeded"}}""",
                        status = HttpStatusCode.TooManyRequests,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                },
            )
            val warmupCalls = AtomicInteger(0)
            val warmupCalled = CompletableDeferred<Unit>()
            val gateway = object : NanoPromptGateway {
                override suspend fun checkStatus(): NanoFeatureStatus = NanoFeatureStatus.AVAILABLE
                override fun download(): Flow<NanoDownloadEvent> = emptyFlow()
                override suspend fun warmup() {
                    warmupCalls.incrementAndGet()
                    warmupCalled.complete(Unit)
                }
                override suspend fun supportsStructuredOutput(): Boolean = true
                override suspend fun generateStructuredMeal(
                    prompt: String,
                    image: NanoMealImage?,
                ): ParsedMealResult {
                    return ParsedMealResult(
                        items = listOf(
                            ParsedFoodItem(
                                name = "Chicken Quinoa Bowl",
                                estimatedGrams = 380.0,
                                kcal = 510.0,
                                proteinG = 42.0,
                                carbsG = 52.0,
                                fatG = 14.0,
                                assumptions = "Grilled chicken, cooked quinoa, olive oil drizzle",
                                confidence = ConfidenceLevel.MEDIUM,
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

            var aiVm: AiEstimatorViewModel? = null
            var settingsVm: SettingsViewModel? = null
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
                val fixedToday = LocalDate.of(2026, 12, 28)
                RoomWeightRepository(db, nowEpochMs = { 1_735_400_005_000L }).upsertWeight(fixedToday, 73.4)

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
                    byokAiClient = restClient,
                    geminiNanoClient = nanoClient,
                    aiUsageRepository = usageRepo,
                )

                val activeAiVm = AiEstimatorViewModel(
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
                        byokAiClient = restClient,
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
                ).also { aiVm = it }

                // 2. onEstimatorOpened triggers Nano warmup(); online BYOK 429 fails over to Nano -> Review & Confirm
                activeAiVm.onEstimatorOpened()
                withTimeout(5_000.milliseconds) { warmupCalled.await() }
                assertEquals(1, warmupCalls.get())

                activeAiVm.updatePromptText("Chicken quinoa bowl")
                activeAiVm.estimateMeal()

                val staged = withTimeout(5_000.milliseconds) {
                    activeAiVm.uiState.first { !it.isEstimating && it.isReviewSheetOpen }
                }
                assertEquals(AiSource.ON_DEVICE_NANO, staged.lastEngineUsed)
                assertEquals(AiFallbackReason.RATE_LIMITED_429, staged.fallbackReason)
                assertEquals(AiSource.ON_DEVICE_NANO, staged.reviewItems.single().effectiveAiSource)

                activeAiVm.toggleSaveToMyFoods(staged.reviewItems.single().localId, true)
                activeAiVm.confirmAndLog()
                withTimeout(5_000.milliseconds) {
                    activeAiVm.uiState.first { it.confirmedNavigationEventId != null }
                }
                activeAiVm.cancelAndJoinScope()
                aiVm = null

                // 3. Wire REAL WalSafeSqliteBackupManager and JsonCsvExporter into SettingsViewModel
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
                val fixedClock = Clock.fixed(Instant.parse("2026-12-28T12:00:00Z"), ZoneOffset.UTC)
                val preRestoreExporter = JsonCsvExporter(
                    customFoodDao = db.customFoodDao(),
                    catalogFavoriteDao = db.catalogFavoriteDao(),
                    foodLogDao = db.foodLogDao(),
                    goalDao = db.goalDao(),
                    weightDao = db.weightDao(),
                    aiUsageLogDao = db.aiUsageLogDao(),
                    userPreferencesStore = prefsStore,
                    clock = fixedClock,
                )
                val activeSettingsVm = SettingsViewModel(
                    savedStateHandle = SavedStateHandle(),
                    apiKeyStore = apiKeyStore,
                    userPreferencesStore = prefsStore,
                    byokAiClient = restClient,
                    aiUsageRepository = usageRepo,
                    geminiNanoClient = nanoClient,
                    backupManager = backupManager,
                    jsonCsvExporter = preRestoreExporter,
                ).also { settingsVm = it }

                val settingsState = withTimeout(5_000.milliseconds) {
                    activeSettingsVm.uiState.first {
                        it.cloudByokUsage.totalCount == 1 && it.onDeviceNanoUsage.totalCount == 1
                    }
                }
                assertEquals(AiUsageSummary(1, 0, 1), settingsState.cloudByokUsage)
                assertEquals(AiUsageSummary(1, 1, 0), settingsState.onDeviceNanoUsage)

                // Exercise SettingsViewModel vault wiring (isVaultBusy -> vaultStatusMessage) for backup & exports
                val vmBackupOut = ByteArrayOutputStream()
                activeSettingsVm.backupSqliteToStream(vmBackupOut)
                val vmBackupState = withTimeout(5_000.milliseconds) {
                    activeSettingsVm.uiState.first {
                        !it.isVaultBusy &&
                            it.vaultStatusMessage?.message?.contains("backed up", ignoreCase = true) == true
                    }
                }
                assertFalse(vmBackupState.vaultStatusMessage!!.isError)
                val backupBytes = vmBackupOut.toByteArray()
                assertFalse(backupBytes.decodeToString().contains(secretApiKey))

                val vmJsonOut = ByteArrayOutputStream()
                activeSettingsVm.exportJsonToStream(vmJsonOut)
                val vmJsonState = withTimeout(5_000.milliseconds) {
                    activeSettingsVm.uiState.first {
                        !it.isVaultBusy &&
                            it.vaultStatusMessage?.message?.contains("JSON", ignoreCase = true) == true
                    }
                }
                assertFalse(vmJsonState.vaultStatusMessage!!.isError)
                assertFalse(vmJsonOut.toString(Charsets.UTF_8.name()).contains(secretApiKey))

                val vmDiaryWriter = StringWriter()
                activeSettingsVm.exportDiaryCsvToWriter(vmDiaryWriter)
                val vmDiaryState = withTimeout(5_000.milliseconds) {
                    activeSettingsVm.uiState.first {
                        !it.isVaultBusy &&
                            it.vaultStatusMessage?.message?.contains("Diary CSV", ignoreCase = true) == true
                    }
                }
                assertFalse(vmDiaryState.vaultStatusMessage!!.isError)
                assertTrue(vmDiaryWriter.toString().contains("Chicken Quinoa Bowl"))

                val vmWeightWriter = StringWriter()
                activeSettingsVm.exportWeightCsvToWriter(vmWeightWriter)
                val vmWeightState = withTimeout(5_000.milliseconds) {
                    activeSettingsVm.uiState.first {
                        !it.isVaultBusy &&
                            it.vaultStatusMessage?.message?.contains("Weight CSV", ignoreCase = true) == true
                    }
                }
                assertFalse(vmWeightState.vaultStatusMessage!!.isError)
                assertTrue(vmWeightWriter.toString().contains("2026-12-28,73.4,"))

                // Clear live DB completely before restoring through SettingsViewModel
                db.clearAllTables()
                assertTrue(RoomDiaryRepository(db).observeLogsForDate(fixedToday.toString()).first().isEmpty())

                activeSettingsVm.restoreSqliteFromStream(ByteArrayInputStream(backupBytes))
                val vmRestoreState = withTimeout(5_000.milliseconds) {
                    activeSettingsVm.uiState.first {
                        !it.isVaultBusy &&
                            it.vaultStatusMessage?.message?.contains("restored", ignoreCase = true) == true
                    }
                }
                assertFalse(vmRestoreState.vaultStatusMessage!!.isError)
                assertEquals(1, restoreCallbacks)
                activeSettingsVm.cancelAndJoinScope()
                settingsVm = null

                // 4. Verify restored DB log + saved custom_foods & custom_food_portions rows + preserved BYOK key
                val restoredDb = getOrCreateDb()
                val restoredLogs = RoomDiaryRepository(restoredDb).observeLogsForDate(fixedToday.toString()).first()
                assertEquals(1, restoredLogs.size)
                val restoredLog = restoredLogs.single()
                assertEquals("Chicken Quinoa Bowl", restoredLog.foodName)
                assertEquals(AiSource.ON_DEVICE_NANO, restoredLog.aiSource)
                val savedCustomFoodId = restoredLog.customFoodId
                assertNotNull("Expected toggleSaveToMyFoods(true) to link a custom_foods row", savedCustomFoodId)
                val restoredCustomFood = restoredDb.customFoodDao().getActiveById(savedCustomFoodId!!)
                assertNotNull("Expected restored custom_foods row to exist", restoredCustomFood)
                assertEquals("Chicken Quinoa Bowl", restoredCustomFood!!.name)
                val restoredPortions = restoredDb.customFoodDao().getPortionsForFood(savedCustomFoodId)
                assertTrue("Expected restored custom_food_portions rows to exist", restoredPortions.isNotEmpty())

                restoredDb.useWriterConnection { conn ->
                    conn.usePrepared("INSERT INTO `custom_foods_fts`(`custom_foods_fts`, rank) VALUES('integrity-check', 1)") { stmt ->
                        stmt.step()
                    }
                }
                assertEquals(secretApiKey, apiKeyStore.getApiKey())

                // 5. Key-free JSON & RFC 4180 CSV exports against restored DB with explicit ExportResult.Success checks
                val restoredExporter = JsonCsvExporter(
                    customFoodDao = restoredDb.customFoodDao(),
                    catalogFavoriteDao = restoredDb.catalogFavoriteDao(),
                    foodLogDao = restoredDb.foodLogDao(),
                    goalDao = restoredDb.goalDao(),
                    weightDao = restoredDb.weightDao(),
                    aiUsageLogDao = restoredDb.aiUsageLogDao(),
                    userPreferencesStore = prefsStore,
                    clock = fixedClock,
                )
                val jsonOut = ByteArrayOutputStream()
                assertEquals(ExportResult.Success, restoredExporter.exportJsonBackupToStream(jsonOut))
                val jsonText = jsonOut.toString(Charsets.UTF_8.name())
                assertFalse(jsonText.contains(secretApiKey))
                assertFalse(jsonText.contains("kcalio_tink_keyset"))
                val decodedJson = Json.decodeFromString(KcalioJsonExport.serializer(), jsonText)
                assertEquals("AUTO", decodedJson.settings.aiRoutingMode)
                assertEquals(AiProviderPreset.GEMINI.name, decodedJson.settings.aiProviderPreset)
                assertEquals(AiProviderProtocol.GEMINI.name, decodedJson.settings.aiProviderProtocol)
                assertFalse(decodedJson.settings.aiAllowLocalHttp)
                assertEquals("gemini-helium", decodedJson.settings.selectedModelId)
                assertEquals(1, decodedJson.data.foodLogs.size)
                assertEquals("ON_DEVICE_NANO", decodedJson.data.foodLogs.single().aiSource)
                assertEquals(1, decodedJson.data.customFoods.size)
                assertEquals(savedCustomFoodId, decodedJson.data.customFoods.single().id)
                assertTrue(decodedJson.data.customFoods.single().portions.isNotEmpty())

                val diaryCsvWriter = StringWriter()
                assertEquals(ExportResult.Success, restoredExporter.exportDiaryCsvToWriter(diaryCsvWriter))
                val diaryCsvText = diaryCsvWriter.toString()
                assertTrue(diaryCsvText.startsWith(JsonCsvExporter.DIARY_CSV_HEADER.joinToString(",") + "\r\n"))
                assertTrue(diaryCsvText.endsWith("\r\n"))
                assertTrue(diaryCsvText.contains("Chicken Quinoa Bowl"))
                assertFalse(diaryCsvText.contains(secretApiKey))

                val weightCsvWriter = StringWriter()
                assertEquals(ExportResult.Success, restoredExporter.exportWeightCsvToWriter(weightCsvWriter))
                val weightCsvText = weightCsvWriter.toString()
                assertTrue(weightCsvText.startsWith(JsonCsvExporter.WEIGHT_CSV_HEADER.joinToString(",") + "\r\n"))
                assertTrue(weightCsvText.endsWith("\r\n"))
                assertTrue(weightCsvText.contains("2026-12-28,73.4,"))
                assertFalse(weightCsvText.contains(secretApiKey))
            } finally {
                aiVm?.cancelAndJoinScope()
                settingsVm?.cancelAndJoinScope()
                nanoClient.close()
                restClient.close()
                scope.coroutineContext.job.cancelAndJoin()
                catalogDb.close()
                userDb?.close()
            }
        }

    private fun stripKotlinComments(source: String): String {
        val sb = StringBuilder(source.length)
        var i = 0
        var blockCommentDepth = 0
        var inLineComment = false
        var inString = false
        var inRawString = false
        var inChar = false

        while (i < source.length) {
            val ch = source[i]
            val next = if (i + 1 < source.length) source[i + 1] else '\u0000'
            when {
                inLineComment -> {
                    if (ch == '\n') {
                        inLineComment = false
                        sb.append(ch)
                    }
                    i++
                }
                blockCommentDepth > 0 -> {
                    if (ch == '/' && next == '*') {
                        blockCommentDepth++
                        i += 2
                    } else if (ch == '*' && next == '/') {
                        blockCommentDepth--
                        i += 2
                    } else {
                        if (ch == '\n') sb.append(ch)
                        i++
                    }
                }
                inRawString -> {
                    if (ch == '"' && next == '"' && i + 2 < source.length && source[i + 2] == '"') {
                        sb.append("\"\"\"")
                        inRawString = false
                        i += 3
                    } else {
                        sb.append(ch)
                        i++
                    }
                }
                inString -> {
                    if (ch == '\\' && i + 1 < source.length) {
                        sb.append(ch).append(next)
                        i += 2
                    } else {
                        sb.append(ch)
                        if (ch == '"') inString = false
                        i++
                    }
                }
                inChar -> {
                    if (ch == '\\' && i + 1 < source.length) {
                        sb.append(ch).append(next)
                        i += 2
                    } else {
                        sb.append(ch)
                        if (ch == '\'') inChar = false
                        i++
                    }
                }
                ch == '/' && next == '/' -> {
                    inLineComment = true
                    i += 2
                }
                ch == '/' && next == '*' -> {
                    blockCommentDepth = 1
                    i += 2
                }
                ch == '"' && next == '"' && i + 2 < source.length && source[i + 2] == '"' -> {
                    inRawString = true
                    sb.append("\"\"\"")
                    i += 3
                }
                ch == '"' -> {
                    inString = true
                    sb.append(ch)
                    i++
                }
                ch == '\'' -> {
                    inChar = true
                    sb.append(ch)
                    i++
                }
                else -> {
                    sb.append(ch)
                    i++
                }
            }
        }
        return sb.toString()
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
