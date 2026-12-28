package com.kcalio.app

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.room3.useWriterConnection
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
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
import com.kcalio.app.data.local.backup.ExportResult
import com.kcalio.app.data.local.backup.JsonCsvExporter
import com.kcalio.app.data.local.backup.KcalioJsonExport
import com.kcalio.app.data.local.backup.RestoreResult
import com.kcalio.app.data.local.backup.SqliteRestoreValidator
import com.kcalio.app.data.local.backup.SqliteValidationResult
import com.kcalio.app.data.local.backup.WalSafeSqliteBackupManager
import com.kcalio.app.data.local.preferences.UserPreferencesStore
import com.kcalio.app.data.local.security.EncryptedApiKeyStore
import com.kcalio.app.data.local.user.UserDatabase
import com.kcalio.app.data.local.user.UserDatabaseHolder
import com.kcalio.app.data.repository.RoomAiUsageRepository
import com.kcalio.app.data.repository.RoomCustomFoodRepository
import com.kcalio.app.data.repository.RoomDiaryRepository
import com.kcalio.app.data.repository.RoomGoalRepository
import com.kcalio.app.data.repository.RoomWeightRepository
import com.kcalio.app.domain.model.AiEstimateOutcome
import com.kcalio.app.domain.model.AiFallbackReason
import com.kcalio.app.domain.model.AiRoutingMode
import com.kcalio.app.domain.model.AiSource
import com.kcalio.app.domain.model.AiUsageSummary
import com.kcalio.app.domain.model.ConfidenceLevel
import com.kcalio.app.domain.model.GoalDirection
import com.kcalio.app.domain.model.GoalMode
import com.kcalio.app.domain.model.GoalPlan
import com.kcalio.app.domain.model.MealSlot
import com.kcalio.app.domain.model.NanoAvailabilityState
import com.kcalio.app.domain.model.NanoFeatureStatus
import com.kcalio.app.domain.usecase.ConfirmAiMealLogUseCase
import com.kcalio.app.domain.usecase.EstimateMealWithByokUseCase
import com.kcalio.app.domain.usecase.EstimateMealWithRoutingUseCase
import com.kcalio.app.domain.usecase.ReconcileAiItemsWithCatalogUseCase
import com.kcalio.app.ui.ai.AiEstimatorError
import com.kcalio.app.ui.ai.AiEstimatorViewModel
import com.kcalio.app.ui.ai.AiEstimatorViewModelTest
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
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
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.StringWriter
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.milliseconds

class Milestone4ChallengerTest {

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

    // -------------------------------------------------------------------------
    // 1. Reproducible Bug Probes
    // -------------------------------------------------------------------------

    @Test
    fun validator_rejectsExtraIndexOnNonBaseTable_suchAsRoomMasterOrFtsShadowTable() = runBlocking {
        val validator = SqliteRestoreValidator()
        val baseBytes = buildValidBackupBytes()

        val mutations = listOf(
            "extra index on room_master_table" to { conn: SQLiteConnection ->
                conn.execSQL("CREATE INDEX `evil_master_idx` ON `room_master_table`(`identity_hash`);")
            },
            "extra index on custom_foods_fts_data shadow table" to { conn: SQLiteConnection ->
                conn.execSQL("CREATE INDEX `evil_shadow_idx` ON `custom_foods_fts_data`(`id`);")
            },
        )

        for ((label, mutate) in mutations) {
            val candidateFile = File(tempFolder.newFolder(), "extra_nonbase_index.sqlite")
            candidateFile.writeBytes(baseBytes)
            val conn = BundledSQLiteDriver().open(candidateFile.absolutePath)
            try {
                mutate(conn)
            } finally {
                conn.close()
            }
            val result = validator.validateStagingFile(candidateFile)
            assertTrue(
                "[$label] Expected Invalid, got $result",
                result is SqliteValidationResult.Invalid,
            )
        }
    }

    @Test
    fun validator_rejectsExpressionColumnAppendedToExpectedSecondaryIndex() = runBlocking {
        val validator = SqliteRestoreValidator()
        val candidateFile = File(tempFolder.newFolder(), "expr_index.sqlite")
        candidateFile.writeBytes(buildValidBackupBytes())

        val conn = BundledSQLiteDriver().open(candidateFile.absolutePath)
        try {
            conn.execSQL("DROP INDEX `idx_food_logs_active_date`;")
            conn.execSQL(
                "CREATE INDEX `idx_food_logs_active_date` ON `food_logs` (`deleted_at`, `date_iso`, `created_at`, LOWER(`food_name`));",
            )
        } finally {
            conn.close()
        }

        val result = validator.validateStagingFile(candidateFile)
        assertTrue(
            "Expected Invalid for index with extra expression column, got $result",
            result is SqliteValidationResult.Invalid,
        )
    }

    @Test
    fun geminiNanoClient_closeDuringActiveDownload_resetsDownloadingStateAndAllowsRestart() = runBlocking {
        val firstDownloadStarted = CompletableDeferred<Unit>()
        val firstDownloadBlocker = CompletableDeferred<Unit>()
        val downloadAttempt = AtomicInteger(0)

        val gateway = object : NanoPromptGateway {
            override suspend fun checkStatus(): NanoFeatureStatus = NanoFeatureStatus.DOWNLOADABLE
            override fun download(): Flow<NanoDownloadEvent> = flow {
                val attempt = downloadAttempt.incrementAndGet()
                emit(NanoDownloadEvent.Started(bytesToDownload = 4_096_000L))
                if (attempt == 1) {
                    firstDownloadStarted.complete(Unit)
                    firstDownloadBlocker.await()
                } else {
                    emit(NanoDownloadEvent.Progress(totalBytesDownloaded = 4_096_000L))
                    emit(NanoDownloadEvent.Completed)
                }
            }
            override suspend fun warmup() = Unit
            override suspend fun supportsStructuredOutput(): Boolean = true
            override suspend fun generateStructuredMeal(prompt: String, image: NanoMealImage?): NanoParsedMealResult? = null
            override suspend fun generateTextMeal(prompt: String, image: NanoMealImage?): String = "{}"
            override fun close() = Unit
        }

        val client = GeminiNanoClient(
            gatewayFactory = { gateway },
            isAppInForeground = { true },
            ioDispatcher = Dispatchers.IO,
        )

        try {
            client.startDownload()
            firstDownloadStarted.await()
            withTimeout(5_000.milliseconds) {
                client.availabilityState.first { it is NanoAvailabilityState.Downloading }
            }

            // Closing while download is active must NOT leave availabilityState stuck in Downloading
            client.close()
            assertFalse(
                "Expected availabilityState to exit Downloading after close(), was ${client.availabilityState.value}",
                client.availabilityState.value is NanoAvailabilityState.Downloading,
            )

            // Subsequent startDownload() must re-instantiate and complete the download
            client.startDownload()
            val finalState = withTimeout(5_000.milliseconds) {
                client.availabilityState.first { it is NanoAvailabilityState.Available }
            }
            assertEquals(NanoAvailabilityState.Available, finalState)
            assertEquals(2, downloadAttempt.get())
        } finally {
            firstDownloadBlocker.cancel()
            client.close()
        }
    }

    // -------------------------------------------------------------------------
    // 2. SQLite Restore Validator Adversarial Matrix (§6.2–§6.4 & §7.2–§7.3)
    // -------------------------------------------------------------------------

    @Test
    fun validator_rejectsDualSourceProvenance_lowGrams_maintainWithPlan_partialIndex_andInvalidUsageLogs() =
        runBlocking {
            val validator = SqliteRestoreValidator()
            val baseBytes = buildValidBackupBytes()

            data class Case(val label: String, val mutate: (SQLiteConnection) -> Unit)

            val cases = listOf(
                Case("§6.3 food_logs with BOTH catalog and custom sources simultaneously") { conn ->
                    conn.execSQL(
                        """
                        INSERT INTO `food_logs`(
                            `id`, `date_iso`, `meal_slot`, `food_name`, `grams`, `kcal`, `protein_g`, `carbs_g`, `fat_g`,
                            `ai_source`, `notes`, `created_at`, `updated_at`, `deleted_at`
                        ) VALUES (99, '2026-12-28', 'LUNCH', 'Dual Source', 100.0, 200.0, 10.0, 20.0, 5.0, 'CATALOG', '', 1000, 1000, NULL);
                        """.trimIndent(),
                    )
                    conn.execSQL("UPDATE sqlite_sequence SET seq = 99 WHERE name = 'food_logs';")
                    conn.execSQL("INSERT INTO `food_log_catalog_sources`(`food_log_id`, `catalog_food_id`) VALUES (99, 173944);")
                    conn.execSQL("INSERT INTO `food_log_custom_sources`(`food_log_id`, `custom_food_id`) VALUES (99, 1);")
                },
                Case("§6.3 MANUAL food_log linked to catalog_food_sources") { conn ->
                    conn.execSQL(
                        """
                        INSERT INTO `food_logs`(
                            `id`, `date_iso`, `meal_slot`, `food_name`, `grams`, `kcal`, `protein_g`, `carbs_g`, `fat_g`,
                            `ai_source`, `notes`, `created_at`, `updated_at`, `deleted_at`
                        ) VALUES (98, '2026-12-28', 'LUNCH', 'Bad Manual', 100.0, 200.0, 10.0, 20.0, 5.0, 'MANUAL', '', 1000, 1000, NULL);
                        """.trimIndent(),
                    )
                    conn.execSQL("UPDATE sqlite_sequence SET seq = 98 WHERE name = 'food_logs';")
                    conn.execSQL("INSERT INTO `food_log_catalog_sources`(`food_log_id`, `catalog_food_id`) VALUES (98, 173944);")
                },
                Case("§6.3 ON_DEVICE_NANO cached in custom_sources with grams < 0.1") { conn ->
                    conn.execSQL(
                        """
                        INSERT INTO `food_logs`(
                            `id`, `date_iso`, `meal_slot`, `food_name`, `grams`, `kcal`, `protein_g`, `carbs_g`, `fat_g`,
                            `ai_source`, `notes`, `created_at`, `updated_at`, `deleted_at`
                        ) VALUES (97, '2026-12-28', 'SNACKS', 'Tiny Nano Cached', 0.05, 1.0, 0.1, 0.1, 0.0, 'ON_DEVICE_NANO', '', 1000, 1000, NULL);
                        """.trimIndent(),
                    )
                    conn.execSQL("UPDATE sqlite_sequence SET seq = 97 WHERE name = 'food_logs';")
                    conn.execSQL("INSERT INTO `food_log_custom_sources`(`food_log_id`, `custom_food_id`) VALUES (97, 1);")
                },
                Case("§6.4 TIMEFRAME_PLAN MAINTAIN with forbidden timeframe_plans row") { conn ->
                    conn.execSQL(
                        """
                        INSERT INTO `daily_goals`(
                            `effective_date_iso`, `goal_mode`, `goal_direction`, `kcal_target`,
                            `protein_target_g`, `carbs_target_g`, `fat_target_g`, `updated_at`
                        ) VALUES ('2026-12-29', 'TIMEFRAME_PLAN', 'MAINTAIN', 2100, 150, 220, 70, 1000);
                        """.trimIndent(),
                    )
                    conn.execSQL(
                        """
                        INSERT INTO `daily_goal_timeframe_plans`(
                            `effective_date_iso`, `target_weight_change_kg`, `timeframe_weeks`
                        ) VALUES ('2026-12-29', 2.0, 4);
                        """.trimIndent(),
                    )
                },
                Case("§6.2 ai_usage_logs invalid engine") { conn ->
                    conn.execSQL(
                        "INSERT INTO `ai_usage_logs`(`timestamp_epoch_ms`, `engine`, `success`) VALUES (1000, 'MANUAL', 1);",
                    )
                },
                Case("§6.2 ai_usage_logs non-boolean success = 2") { conn ->
                    conn.execSQL(
                        "INSERT INTO `ai_usage_logs`(`timestamp_epoch_ms`, `engine`, `success`) VALUES (1000, 'CLOUD_BYOK', 2);",
                    )
                },
                Case("§6.1/§6.2 custom_foods Infinity kcal_per_100g") { conn ->
                    conn.execSQL(
                        """
                        INSERT INTO `custom_foods`(
                            `name`, `brand`, `kcal_per_100g`, `protein_per_100g`, `carbs_per_100g`, `fat_per_100g`,
                            `is_favorite`, `created_at`, `updated_at`, `deleted_at`
                        ) VALUES ('Infinity Food', '', 9e999, 1.0, 1.0, 1.0, 0, 1000, 1000, NULL);
                        """.trimIndent(),
                    )
                },
                Case("partial index on base table") { conn ->
                    conn.execSQL(
                        "CREATE INDEX `idx_partial_food_logs` ON `food_logs`(`date_iso`) WHERE `deleted_at` IS NULL;",
                    )
                },
            )

            for (case in cases) {
                val candidateFile = File(tempFolder.newFolder(), "invalid_case.sqlite")
                candidateFile.writeBytes(baseBytes)
                val conn = BundledSQLiteDriver().open(candidateFile.absolutePath)
                try {
                    case.mutate(conn)
                } finally {
                    conn.close()
                }
                val result = validator.validateStagingFile(candidateFile)
                assertTrue(
                    "[${case.label}] Expected Invalid, got $result",
                    result is SqliteValidationResult.Invalid,
                )
            }
        }

    @Test
    fun fts5IntegrityCheck_rank1CatchesExternalContentDriftThatRank0Misses() = runBlocking {
        val dbFile = File(tempFolder.newFolder(), "fts_drift.db")
        val db = UserDatabaseHolder.createFileUserDatabaseForTest(dbFile.absolutePath)
        try {
            val repo = RoomCustomFoodRepository(db, nowEpochMs = { 1_735_400_000_000L })
            val id = repo.createCustomFood(
                name = "Miso Ramen",
                brand = "Noodle Bar",
                kcalPer100g = 130.0,
                proteinPer100g = 5.0,
                carbsPer100g = 20.0,
                fatPer100g = 3.5,
            )

            // Introduce content drift between custom_foods and custom_foods_fts without corrupting FTS B-trees
            db.useWriterConnection { conn ->
                conn.usePrepared("DROP TRIGGER `room_fts_content_sync_custom_foods_fts_BEFORE_DELETE`") { it.step() }
                conn.usePrepared("DELETE FROM `custom_foods` WHERE `id` = ?") { stmt ->
                    stmt.bindLong(1, id)
                    stmt.step()
                }

                // rank = 0 passes (internal FTS pages alone are internally consistent)
                conn.usePrepared("INSERT INTO `custom_foods_fts`(`custom_foods_fts`, rank) VALUES('integrity-check', 0)") { stmt ->
                    stmt.step()
                }

                // rank = 1 MUST fail because it cross-checks external content table custom_foods
                try {
                    conn.usePrepared("INSERT INTO `custom_foods_fts`(`custom_foods_fts`, rank) VALUES('integrity-check', 1)") { stmt ->
                        stmt.step()
                    }
                    fail("Expected FTS5 integrity-check with rank = 1 to detect base-table drift")
                } catch (_: Throwable) {
                    // Expected SQLITE_CORRUPT_VTAB
                }
            }
        } finally {
            db.close()
        }
    }

    // -------------------------------------------------------------------------
    // 3. Real Tink-Encrypted Keystore + Non-ASCII/Emoji/CRLF/Formula CSV & JSON
    // -------------------------------------------------------------------------

    @Test
    fun realTinkKeystoreOnDisk_neverLeaksIntoSqliteJsonOrCsv_andRfc4180HandlesAdversarialStrings() =
        runBlocking {
            val secretApiKey = "AIzaRealTinkDiskSecret998877"
            val dbDir = tempFolder.newFolder("tink_db")
            val cacheDir = tempFolder.newFolder("tink_cache")
            val liveDbFile = File(dbDir, "user.db")
            var userDb: UserDatabase? = UserDatabaseHolder.createFileUserDatabaseForTest(liveDbFile.absolutePath)
            fun getOrCreateDb(): UserDatabase =
                userDb ?: UserDatabaseHolder.createFileUserDatabaseForTest(liveDbFile.absolutePath).also { userDb = it }

            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            val aead: Aead = KeysetHandle
                .generateNew(KeyTemplates.get("AES256_GCM").toParameters())
                .getPrimitive(RegistryConfiguration.get(), Aead::class.java)
            val tinkKeyFile = File(tempFolder.newFolder("tink_store"), "encrypted_api_key.pb")
            val apiKeyStore = EncryptedApiKeyStore.createForAead(tinkKeyFile, aead, scope)
            apiKeyStore.saveApiKey(secretApiKey)

            val prefsDataStore = PreferenceDataStoreFactory.create(
                scope = scope,
                produceFile = { File(tempFolder.newFolder("tink_prefs"), "prefs.preferences_pb") },
            )
            val prefsStore = UserPreferencesStore(prefsDataStore)

            try {
                val db = getOrCreateDb()
                var clockMs = 1_735_400_000_000L
                val nextClock = { ++clockMs }
                val diaryRepo = RoomDiaryRepository(db, nowEpochMs = nextClock)
                val customRepo = RoomCustomFoodRepository(db, nowEpochMs = nextClock)

                val adversarialName = "=SUM(A1), \"Phở Bò\" 🍜"
                val adversarialNotes = "Line1\r\nLine2,\"quoted\",end"
                val customId = customRepo.createCustomFood(
                    name = adversarialName,
                    brand = "Sài Gòn 🍲",
                    kcalPer100g = 110.0,
                    proteinPer100g = 8.0,
                    carbsPer100g = 14.0,
                    fatPer100g = 2.5,
                )
                diaryRepo.logCustomFood(
                    date = LocalDate.of(2026, 12, 28),
                    mealSlot = MealSlot.DINNER,
                    customFoodId = customId,
                    grams = 300.0,
                    notes = adversarialNotes,
                )
                diaryRepo.logQuickAdd(
                    date = LocalDate.of(2026, 12, 28),
                    mealSlot = MealSlot.SNACKS,
                    foodName = "Plain Apple",
                    kcal = 95.0,
                    proteinG = 0.5,
                    carbsG = 25.0,
                    fatG = 0.3,
                    notes = "",
                )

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
                    onDatabaseRestored = {},
                    ioDispatcher = Dispatchers.IO,
                )
                val sqliteOut = ByteArrayOutputStream()
                assertEquals(BackupResult.Success, backupManager.exportSqliteBackupToStream(sqliteOut))
                val sqliteRaw = sqliteOut.toByteArray().decodeToString()
                assertFalse(sqliteRaw.contains(secretApiKey))
                assertFalse(sqliteRaw.contains("998877"))
                assertFalse(sqliteRaw.contains("encrypted_api_key"))

                val exporter = JsonCsvExporter(
                    customFoodDao = db.customFoodDao(),
                    catalogFavoriteDao = db.catalogFavoriteDao(),
                    foodLogDao = db.foodLogDao(),
                    goalDao = db.goalDao(),
                    weightDao = db.weightDao(),
                    aiUsageLogDao = db.aiUsageLogDao(),
                    userPreferencesStore = prefsStore,
                    clock = Clock.fixed(Instant.parse("2026-12-28T13:00:00Z"), ZoneOffset.UTC),
                )

                val jsonOut = ByteArrayOutputStream()
                assertEquals(ExportResult.Success, exporter.exportJsonBackupToStream(jsonOut))
                val jsonText = jsonOut.toString(Charsets.UTF_8.name())
                assertFalse(jsonText.contains(secretApiKey))
                assertFalse(jsonText.contains("998877"))
                assertFalse(jsonText.contains("encrypted_api_key"))
                val decoded = Json.decodeFromString(KcalioJsonExport.serializer(), jsonText)
                assertEquals(adversarialName, decoded.data.customFoods.single().name)
                assertEquals(adversarialNotes, decoded.data.foodLogs.first { it.customFoodId != null }.notes)

                val csvWriter = StringWriter()
                assertEquals(ExportResult.Success, exporter.exportDiaryCsvToWriter(csvWriter))
                val csvText = csvWriter.toString()
                assertFalse(csvText.contains(secretApiKey))
                assertFalse(csvText.contains("998877"))
                val records = parseRfc4180Csv(csvText)
                assertEquals(3, records.size)
                assertEquals(adversarialName, records[1][2])
                assertEquals(adversarialNotes, records[1][11])
                assertEquals("", records[2][11])

                // Stored encrypted key on disk remains intact
                assertEquals(secretApiKey, apiKeyStore.getApiKey())
            } finally {
                scope.cancel()
                userDb?.close()
            }
        }

    // -------------------------------------------------------------------------
    // 4. GeminiNanoClient, AiRoutingEngine & AiEstimatorViewModel Edge Cases
    // -------------------------------------------------------------------------

    @Test
    fun extractFirstBalancedJsonObject_handlesEscapedQuotesBracesAndTruncatedJson() {
        val escaped = """Prose before {"items":[{"name":"Soup","assumptions":"\"{\"1 cup\"}\""}]} prose after"""
        assertEquals(
            """{"items":[{"name":"Soup","assumptions":"\"{\"1 cup\"}\""}]}""",
            GeminiNanoClient.extractFirstBalancedJsonObject(escaped),
        )

        val unmatchedTrailingBefore = """noise } {"items":[{"name":"Tea"}]}"""
        assertEquals(
            """{"items":[{"name":"Tea"}]}""",
            GeminiNanoClient.extractFirstBalancedJsonObject(unmatchedTrailingBefore),
        )

        assertNull(GeminiNanoClient.extractFirstBalancedJsonObject("""{"items":[{"name":"Incomplete""""))
    }

    @Test
    fun aiRoutingEngine_401WhenNanoDownloadable_setsCanFallbackFalse_andNanoOnlyClosesImageOnUnavailableOrThrow() =
        runBlocking {
            val userDb = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
            val usageRepo = RoomAiUsageRepository(userDb, nowEpochMs = { 1_735_400_000_000L })
            val prefsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            val prefsStore = UserPreferencesStore(
                PreferenceDataStoreFactory.create(
                    scope = prefsScope,
                    produceFile = { File(tempFolder.newFolder(), "edge_routing_prefs.preferences_pb") },
                ),
            )
            val networkMonitor = object : NetworkMonitor {
                override val isOnline: StateFlow<Boolean> = MutableStateFlow(true)
            }
            val apiKeyStore = object : com.kcalio.app.data.local.security.ApiKeyStore {
                override val status = MutableStateFlow(
                    com.kcalio.app.data.local.security.ApiKeyStatus(true, "••••1234"),
                )
                override suspend fun getApiKey(): String = "AIzaBadKey1234"
                override suspend fun hasApiKey(): Boolean = true
                override suspend fun saveApiKey(rawKey: String) = Unit
                override suspend fun clearApiKey() = Unit
            }
            val cloudClient = ByokGeminiRestClient(
                engine = MockEngine {
                    respond(
                        content = """{"error":{"code":401,"message":"Invalid API key"}}""",
                        status = HttpStatusCode.Unauthorized,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                },
            )
            val nanoImagesClosed = AtomicInteger(0)
            val nanoImagePreprocessor = object : NanoImagePreprocessor {
                override suspend fun prepareImageForNano(uriString: String): NanoMealImage =
                    object : NanoMealImage {
                        override fun close() {
                            nanoImagesClosed.incrementAndGet()
                        }
                    }
            }
            val gateway = object : NanoPromptGateway {
                var status = NanoFeatureStatus.DOWNLOADABLE
                var throwOnGenerate = false
                override suspend fun checkStatus(): NanoFeatureStatus = status
                override fun download(): Flow<NanoDownloadEvent> = emptyFlow()
                override suspend fun warmup() = Unit
                override suspend fun supportsStructuredOutput(): Boolean = true
                override suspend fun generateStructuredMeal(prompt: String, image: NanoMealImage?): NanoParsedMealResult? {
                    if (throwOnGenerate) throw RuntimeException("AICore crash")
                    return null
                }
                override suspend fun generateTextMeal(prompt: String, image: NanoMealImage?): String = "{}"
                override fun close() = Unit
            }
            val nanoClient = GeminiNanoClient(
                gatewayFactory = { gateway },
                isAppInForeground = { true },
                ioDispatcher = Dispatchers.IO,
            )
            val engine = AiRoutingEngine(
                networkMonitor = networkMonitor,
                apiKeyStore = apiKeyStore,
                userPreferencesStore = prefsStore,
                imagePreprocessor = object : ImagePreprocessor {
                    override suspend fun prepareImage(uriString: String): EncodedMealImage =
                        EncodedMealImage("image/jpeg", "ZmFrZQ==", 640, 480, 128)
                },
                nanoImagePreprocessor = nanoImagePreprocessor,
                geminiCloudClient = cloudClient,
                geminiNanoClient = nanoClient,
                aiUsageRepository = usageRepo,
            )

            try {
                // 1. AUTO + 401 when Nano is DOWNLOADABLE (not AVAILABLE) -> canFallbackToNano == false
                prefsStore.setAiRoutingMode(AiRoutingMode.AUTO)
                gateway.status = NanoFeatureStatus.DOWNLOADABLE
                val unauth = engine.estimateMeal("Omelette") as AiEstimateOutcome.UnauthorizedKeyError
                assertEquals(401, unauth.statusCode)
                assertFalse(unauth.canFallbackToNano)

                // 2. NANO_ONLY + image when Unavailable -> NanoMealImage.close() still invoked
                prefsStore.setAiRoutingMode(AiRoutingMode.NANO_ONLY)
                gateway.status = NanoFeatureStatus.UNAVAILABLE
                val unavailable = engine.estimateMeal("Omelette", imageUri = "content://photo/1")
                assertTrue(unavailable is AiEstimateOutcome.Failure)
                assertEquals(1, nanoImagesClosed.get())

                // 3. NANO_ONLY + image when gateway throws -> NanoMealImage.close() still invoked
                gateway.status = NanoFeatureStatus.AVAILABLE
                gateway.throwOnGenerate = true
                val crashed = engine.estimateMeal("Omelette", imageUri = "content://photo/2")
                assertTrue(crashed is AiEstimateOutcome.Failure)
                assertEquals(2, nanoImagesClosed.get())
            } finally {
                nanoClient.close()
                cloudClient.close()
                prefsScope.cancel()
                userDb.close()
            }
        }

    @Test
    fun aiEstimatorViewModel_savedStatePreservesFallbackReasonOnOfflineFailure() = runBlocking {
        val userDb = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        val usageRepo = RoomAiUsageRepository(userDb, nowEpochMs = { 1_735_400_000_000L })
        val prefsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val prefsStore = UserPreferencesStore(
            PreferenceDataStoreFactory.create(
                scope = prefsScope,
                produceFile = { File(tempFolder.newFolder(), "vm_fallback_prefs.preferences_pb") },
            ),
        )
        val networkMonitor = object : NetworkMonitor {
            override val isOnline: StateFlow<Boolean> = MutableStateFlow(false)
        }
        val apiKeyStore = object : com.kcalio.app.data.local.security.ApiKeyStore {
            override val status = MutableStateFlow(com.kcalio.app.data.local.security.ApiKeyStatus())
            override suspend fun getApiKey(): String? = null
            override suspend fun hasApiKey(): Boolean = false
            override suspend fun saveApiKey(rawKey: String) = Unit
            override suspend fun clearApiKey() = Unit
        }
        val cloudClient = ByokGeminiRestClient(
            engine = MockEngine { error("Must not call network when offline") },
        )
        val gateway = object : NanoPromptGateway {
            override suspend fun checkStatus(): NanoFeatureStatus = NanoFeatureStatus.UNAVAILABLE
            override fun download(): Flow<NanoDownloadEvent> = emptyFlow()
            override suspend fun warmup() = Unit
            override suspend fun supportsStructuredOutput(): Boolean = false
            override suspend fun generateStructuredMeal(prompt: String, image: NanoMealImage?): NanoParsedMealResult? = null
            override suspend fun generateTextMeal(prompt: String, image: NanoMealImage?): String = "{}"
            override fun close() = Unit
        }
        val nanoClient = GeminiNanoClient(
            gatewayFactory = { gateway },
            isAppInForeground = { true },
            ioDispatcher = Dispatchers.IO,
        )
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
            geminiCloudClient = cloudClient,
            geminiNanoClient = nanoClient,
            aiUsageRepository = usageRepo,
        )
        val catalogDb = com.kcalio.app.data.local.catalog.CatalogDatabaseHolder.createFileCatalogDatabaseForTest(
            createEmptyCatalogDb().absolutePath,
        )
        val fixedToday = LocalDate.of(2026, 12, 28)
        val savedState = SavedStateHandle()

        try {
            val vm1 = AiEstimatorViewModel(
                savedStateHandle = savedState,
                apiKeyStore = apiKeyStore,
                userPreferencesStore = prefsStore,
                estimateMealWithByokUseCase = EstimateMealWithByokUseCase(
                    apiKeyStore = apiKeyStore,
                    userPreferencesStore = prefsStore,
                    imagePreprocessor = object : ImagePreprocessor {
                        override suspend fun prepareImage(uriString: String): EncodedMealImage =
                            EncodedMealImage("image/jpeg", "ZmFrZQ==", 640, 480, 128)
                    },
                    geminiCloudClient = cloudClient,
                    aiUsageRepository = usageRepo,
                ),
                reconcileAiItemsWithCatalogUseCase = ReconcileAiItemsWithCatalogUseCase(catalogDb.catalogDao()),
                confirmAiMealLogUseCase = ConfirmAiMealLogUseCase(userDb),
                targetDateIso = fixedToday.toString(),
                initialMealSlotName = MealSlot.DINNER.name,
                todayProvider = { fixedToday },
                estimateMealWithRoutingUseCase = EstimateMealWithRoutingUseCase(routingEngine),
                geminiNanoClient = nanoClient,
                networkMonitor = networkMonitor,
            )

            vm1.updatePromptText("Salmon and rice")
            vm1.estimateMeal()

            val failed = withTimeout(5_000.milliseconds) {
                vm1.uiState.first { !it.isEstimating && it.estimationError != null }
            }
            assertTrue(failed.estimationError is AiEstimatorError.General)
            assertTrue(failed.estimationError!!.suggestManualEntry)
            assertEquals(AiFallbackReason.OFFLINE, failed.fallbackReason)
            assertNull(failed.lastEngineUsed)
            vm1.viewModelScope.cancel()

            // Recreate with same SavedStateHandle -> fallbackReason survives
            val vm2 = AiEstimatorViewModel(
                savedStateHandle = savedState,
                apiKeyStore = apiKeyStore,
                userPreferencesStore = prefsStore,
                estimateMealWithByokUseCase = EstimateMealWithByokUseCase(
                    apiKeyStore = apiKeyStore,
                    userPreferencesStore = prefsStore,
                    imagePreprocessor = object : ImagePreprocessor {
                        override suspend fun prepareImage(uriString: String): EncodedMealImage =
                            EncodedMealImage("image/jpeg", "ZmFrZQ==", 640, 480, 128)
                    },
                    geminiCloudClient = cloudClient,
                    aiUsageRepository = usageRepo,
                ),
                reconcileAiItemsWithCatalogUseCase = ReconcileAiItemsWithCatalogUseCase(catalogDb.catalogDao()),
                confirmAiMealLogUseCase = ConfirmAiMealLogUseCase(userDb),
                targetDateIso = fixedToday.toString(),
                initialMealSlotName = MealSlot.DINNER.name,
                todayProvider = { fixedToday },
                estimateMealWithRoutingUseCase = EstimateMealWithRoutingUseCase(routingEngine),
                geminiNanoClient = nanoClient,
                networkMonitor = networkMonitor,
            )
            val restored = withTimeout(5_000.milliseconds) {
                vm2.uiState.first { it.fallbackReason == AiFallbackReason.OFFLINE }
            }
            assertEquals(AiFallbackReason.OFFLINE, restored.fallbackReason)
            vm2.viewModelScope.cancel()
        } finally {
            nanoClient.close()
            cloudClient.close()
            prefsScope.cancel()
            catalogDb.close()
            userDb.close()
        }
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private suspend fun buildValidBackupBytes(): ByteArray {
        val dbDir = tempFolder.newFolder()
        val cacheDir = tempFolder.newFolder()
        val dbFile = File(dbDir, "seed.db")
        var db: UserDatabase? = UserDatabaseHolder.createFileUserDatabaseForTest(dbFile.absolutePath)
        fun getDb(): UserDatabase = db ?: UserDatabaseHolder.createFileUserDatabaseForTest(dbFile.absolutePath).also { db = it }

        val manager = WalSafeSqliteBackupManager(
            liveDbFileProvider = { dbFile },
            cacheDirProvider = { cacheDir },
            databaseProvider = { getDb() },
            swapLockRunner = { block ->
                block(getDb(), { db?.close(); db = null }, { getDb() })
            },
            onDatabaseRestored = {},
            ioDispatcher = Dispatchers.IO,
        )
        return try {
            val active = getDb()
            var clockMs = 1_735_300_000_000L
            val next = { ++clockMs }
            val customRepo = RoomCustomFoodRepository(active, nowEpochMs = next)
            val diaryRepo = RoomDiaryRepository(active, nowEpochMs = next)
            val goalRepo = RoomGoalRepository(active, nowEpochMs = next)
            val weightRepo = RoomWeightRepository(active, nowEpochMs = next)
            val usageRepo = RoomAiUsageRepository(active, nowEpochMs = next)

            val customId = customRepo.createCustomFood("Seed Oats", "Kcalio", 150.0, 6.0, 24.0, 3.0)
            diaryRepo.logCustomFood(LocalDate.of(2026, 12, 28), MealSlot.BREAKFAST, customId, 100.0)
            goalRepo.saveGoalPlan(
                GoalPlan(
                    effectiveDateIso = "2026-12-28",
                    goalMode = GoalMode.TIMEFRAME_PLAN,
                    goalDirection = GoalDirection.LOSE,
                    kcalTarget = 1900,
                    proteinTargetG = 140,
                    carbsTargetG = 200,
                    fatTargetG = 60,
                    targetWeightChangeKg = 4.0,
                    timeframeWeeks = 8,
                ),
            )
            weightRepo.upsertWeight(LocalDate.of(2026, 12, 28), 72.0)
            usageRepo.recordUsage(AiSource.CLOUD_BYOK, success = true)

            ByteArrayOutputStream().also { out ->
                assertEquals(BackupResult.Success, manager.exportSqliteBackupToStream(out))
            }.toByteArray()
        } finally {
            db?.close()
        }
    }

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

    private fun parseRfc4180Csv(csv: String): List<List<String>> {
        val records = mutableListOf<List<String>>()
        var currentRecord = mutableListOf<String>()
        val currentField = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < csv.length) {
            val ch = csv[i]
            if (inQuotes) {
                if (ch == '"') {
                    if (i + 1 < csv.length && csv[i + 1] == '"') {
                        currentField.append('"')
                        i += 2
                    } else {
                        inQuotes = false
                        i++
                    }
                } else {
                    currentField.append(ch)
                    i++
                }
            } else {
                when (ch) {
                    '"' -> {
                        inQuotes = true
                        i++
                    }
                    ',' -> {
                        currentRecord.add(currentField.toString())
                        currentField.clear()
                        i++
                    }
                    '\r' -> {
                        assertTrue("Expected LF after CR in RFC 4180 CSV", i + 1 < csv.length && csv[i + 1] == '\n')
                        currentRecord.add(currentField.toString())
                        currentField.clear()
                        records.add(currentRecord)
                        currentRecord = mutableListOf()
                        i += 2
                    }
                    '\n' -> fail("Unexpected bare LF outside quoted CSV field")
                    else -> {
                        currentField.append(ch)
                        i++
                    }
                }
            }
        }
        assertFalse("Unclosed CSV quote", inQuotes)
        return records
    }
}
