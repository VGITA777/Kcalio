package com.kcalio.app.data.local.backup

import androidx.room3.useReaderConnection
import androidx.room3.useWriterConnection
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import com.kcalio.app.data.local.user.UserDatabase
import com.kcalio.app.data.local.user.UserDatabaseHolder
import com.kcalio.app.data.repository.RoomAiUsageRepository
import com.kcalio.app.data.repository.RoomCustomFoodRepository
import com.kcalio.app.data.repository.RoomDiaryRepository
import com.kcalio.app.data.repository.RoomGoalRepository
import com.kcalio.app.data.repository.RoomWeightRepository
import com.kcalio.app.domain.model.AiSource
import com.kcalio.app.domain.model.FoodPortion
import com.kcalio.app.domain.model.GoalDirection
import com.kcalio.app.domain.model.GoalMode
import com.kcalio.app.domain.model.GoalPlan
import com.kcalio.app.domain.model.MealSlot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicInteger

class WalSafeSqliteBackupManagerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun vacuumIntoExport_producesStandaloneNonWalFile_withoutSidecarsOrSecrets() = runBlocking {
        val dbDir = tempFolder.newFolder("db_export")
        val cacheDir = tempFolder.newFolder("cache_export")
        val liveDbFile = File(dbDir, "user.db")
        val holder = TestDbHolder(liveDbFile)
        val manager = createManager(liveDbFile, cacheDir, holder)

        try {
            val db = holder.getOrCreate()
            seedSampleData(db, foodName = "Steel Cut Oats", logDate = LocalDate.of(2026, 12, 20))

            // Add more WAL writes so user.db-wal is actively non-empty before export
            val weightRepo = RoomWeightRepository(db, nowEpochMs = { 1_735_400_000_000L })
            weightRepo.upsertWeight(LocalDate.of(2026, 12, 20), 74.5)

            val output = ByteArrayOutputStream()
            val result = manager.exportSqliteBackupToStream(output)
            assertEquals(BackupResult.Success, result)

            val exportedBytes = output.toByteArray()
            assertTrue("Exported backup must be >= 100 bytes", exportedBytes.size >= 100)

            // Verify standalone SQLite header (magic + non-WAL format 1, 1)
            val magic = exportedBytes.copyOfRange(0, 16).toString(Charsets.US_ASCII)
            assertEquals("SQLite format 3\u0000", magic)
            assertEquals(1, exportedBytes[18].toInt() and 0xFF)
            assertEquals(1, exportedBytes[19].toInt() and 0xFF)

            // Verify temp dir has zero leftover files or -wal/-shm sidecars
            val backupTmpDir = File(cacheDir, "backup_tmp")
            val leftoverTempFiles = backupTmpDir.listFiles()?.toList().orEmpty()
            assertTrue("Expected empty backup_tmp, found $leftoverTempFiles", leftoverTempFiles.isEmpty())

            // Verify zero BYOK keys or Tink keysets
            val rawText = exportedBytes.decodeToString()
            assertFalse(rawText.contains("AIza"))
            assertFalse(rawText.contains("kcalio_tink_keyset"))
            assertFalse(rawText.contains("encrypted_api_key"))

            // Exported bytes pass full restore validator
            val exportedFile = File(tempFolder.newFolder("verify"), "exported.sqlite")
            exportedFile.writeBytes(exportedBytes)
            val validation = SqliteRestoreValidator().validateStagingFile(exportedFile)
            assertTrue("Expected Valid, got $validation", validation is SqliteValidationResult.Valid)
        } finally {
            holder.close()
        }
    }

    @Test
    fun validator_rejectsMalformedHeaderWalCorruptBtreeSchemaMismatchesAndInvariantViolations() = runBlocking {
        val validator = SqliteRestoreValidator()
        val baseValidBytes = buildValidBackupBytes()

        // 1. < 100-byte file
        val tinyFile = File(tempFolder.root, "tiny.sqlite").apply { writeBytes(ByteArray(64)) }
        assertInvalid(validator.validateStagingFile(tinyFile), "too small")

        // 2. Non-SQLite junk (>= 100 bytes)
        val junkFile = File(tempFolder.root, "junk.sqlite").apply {
            writeBytes("NOT A SQLITE DATABASE HEADER ".repeat(10).toByteArray())
        }
        assertInvalid(validator.validateStagingFile(junkFile), "magic")

        // 3. Raw WAL (2, 2) file
        val rawWalFile = File(tempFolder.newFolder("raw_wal"), "wal.sqlite")
        val walDb = UserDatabaseHolder.createFileUserDatabaseForTest(rawWalFile.absolutePath)
        try {
            seedSampleData(walDb, foodName = "Wal Food", logDate = LocalDate.of(2026, 12, 21))
        } finally {
            walDb.close()
        }
        assertInvalid(validator.validateStagingFile(rawWalFile), "WAL")

        // 4. Corrupt B-tree (flip payload bytes on a page beyond the 100-byte header)
        val corruptFile = File(tempFolder.root, "corrupt_btree.sqlite").apply { writeBytes(baseValidBytes) }
        RandomAccessFile(corruptFile, "rw").use { raf ->
            assertTrue(raf.length() > 8192)
            raf.seek(4096L + 24L)
            val corruptPayload = ByteArray(512) { 0x5A.toByte() }
            raf.write(corruptPayload)
        }
        assertInvalid(validator.validateStagingFile(corruptFile), "integrity_check")

        // 5. Table-driven SQL mutation rejections against cloned valid standalone DBs
        data class MutationCase(
            val label: String,
            val expectedSnippet: String? = null,
            val mutate: (SQLiteConnection) -> Unit,
        )

        val cases = listOf(
            MutationCase("user_version = 0", "user_version") { conn ->
                conn.execSQL("PRAGMA user_version = 0;")
            },
            MutationCase("user_version = 1", "user_version") { conn ->
                conn.execSQL("PRAGMA user_version = 1;")
            },
            MutationCase("user_version = 99", "user_version") { conn ->
                conn.execSQL("PRAGMA user_version = 99;")
            },
            MutationCase("missing required table weight_logs", "Missing required table") { conn ->
                conn.execSQL("DROP TABLE `weight_logs`;")
            },
            MutationCase("missing required table custom_food_portions", "Missing required table") { conn ->
                conn.execSQL("DROP TABLE `custom_food_portions`;")
            },
            MutationCase("missing required table food_log_portions", "Missing required table") { conn ->
                conn.execSQL("DROP TABLE `food_log_portions`;")
            },
            MutationCase("non-unique idx_custom_food_portions_food_sort", "idx_custom_food_portions_food_sort") { conn ->
                conn.execSQL("DROP INDEX `idx_custom_food_portions_food_sort`;")
                conn.execSQL(
                    "CREATE INDEX `idx_custom_food_portions_food_sort` ON `custom_food_portions` (`custom_food_id`, `sort_order`);",
                )
            },
            MutationCase("missing column on catalog_favorites") { conn ->
                conn.execSQL("DROP TABLE `catalog_favorites`;")
                conn.execSQL("CREATE TABLE `catalog_favorites` (`catalog_food_id` INTEGER NOT NULL PRIMARY KEY);")
            },
            MutationCase("missing FK on daily_goal_timeframe_plans", "Foreign key") { conn ->
                conn.execSQL("DROP TABLE `daily_goal_timeframe_plans`;")
                conn.execSQL(
                    """
                    CREATE TABLE `daily_goal_timeframe_plans` (
                        `effective_date_iso` TEXT NOT NULL PRIMARY KEY,
                        `target_weight_change_kg` REAL NOT NULL,
                        `timeframe_weeks` INTEGER NOT NULL
                    );
                    """.trimIndent(),
                )
            },
            MutationCase("missing secondary index idx_food_logs_active_date", "Secondary index") { conn ->
                conn.execSQL("DROP INDEX `idx_food_logs_active_date`;")
            },
            MutationCase("Trojan trigger", "Trigger") { conn ->
                conn.execSQL(
                    """
                    CREATE TRIGGER `evil_trigger` AFTER INSERT ON `weight_logs` BEGIN
                        SELECT 1;
                    END;
                    """.trimIndent(),
                )
            },
            MutationCase("rogue view", "view") { conn ->
                conn.execSQL("CREATE VIEW `evil_view` AS SELECT * FROM `food_logs`;")
            },
            MutationCase("rogue table", "Unexpected table") { conn ->
                conn.execSQL("CREATE TABLE `evil_table` (`x` INTEGER PRIMARY KEY);")
            },
            MutationCase("WITHOUT ROWID base table", "WITHOUT ROWID") { conn ->
                conn.execSQL("DROP TABLE `catalog_favorites`;")
                conn.execSQL(
                    """
                    CREATE TABLE `catalog_favorites` (
                        `catalog_food_id` INTEGER NOT NULL PRIMARY KEY,
                        `created_at` INTEGER NOT NULL
                    ) WITHOUT ROWID;
                    """.trimIndent(),
                )
            },
            MutationCase("single-quote FTS5 options", "FTS5") { conn ->
                conn.execSQL("DROP TRIGGER `room_fts_content_sync_custom_foods_fts_BEFORE_UPDATE`;")
                conn.execSQL("DROP TRIGGER `room_fts_content_sync_custom_foods_fts_BEFORE_DELETE`;")
                conn.execSQL("DROP TRIGGER `room_fts_content_sync_custom_foods_fts_AFTER_UPDATE`;")
                conn.execSQL("DROP TRIGGER `room_fts_content_sync_custom_foods_fts_AFTER_INSERT`;")
                conn.execSQL("DROP TABLE `custom_foods_fts`;")
                conn.execSQL(
                    """
                    CREATE VIRTUAL TABLE `custom_foods_fts` USING FTS5(
                        `name`,
                        `brand`,
                        tokenize='unicode61 remove_diacritics 2',
                        content='custom_foods',
                        content_rowid='id'
                    );
                    """.trimIndent(),
                )
                conn.execSQL(
                    "CREATE TRIGGER room_fts_content_sync_custom_foods_fts_BEFORE_UPDATE BEFORE UPDATE ON `custom_foods` BEGIN DELETE FROM `custom_foods_fts` WHERE `rowid`=OLD.`id`; END",
                )
                conn.execSQL(
                    "CREATE TRIGGER room_fts_content_sync_custom_foods_fts_BEFORE_DELETE BEFORE DELETE ON `custom_foods` BEGIN DELETE FROM `custom_foods_fts` WHERE `rowid`=OLD.`id`; END",
                )
                conn.execSQL(
                    "CREATE TRIGGER room_fts_content_sync_custom_foods_fts_AFTER_UPDATE AFTER UPDATE ON `custom_foods` BEGIN INSERT INTO `custom_foods_fts`(`rowid`, `name`, `brand`) VALUES (NEW.`id`, NEW.`name`, NEW.`brand`); END",
                )
                conn.execSQL(
                    "CREATE TRIGGER room_fts_content_sync_custom_foods_fts_AFTER_INSERT AFTER INSERT ON `custom_foods` BEGIN INSERT INTO `custom_foods_fts`(`rowid`, `name`, `brand`) VALUES (NEW.`id`, NEW.`name`, NEW.`brand`); END",
                )
            },
            MutationCase("sqlite_sequence INT64_MAX", "sqlite_sequence") { conn ->
                conn.execSQL("UPDATE sqlite_sequence SET seq = 9223372036854775807 WHERE name = 'food_logs';")
            },
            MutationCase("sqlite_sequence INT64_MAX on custom_food_portions", "sqlite_sequence") { conn ->
                conn.execSQL("UPDATE sqlite_sequence SET seq = 9223372036854775807 WHERE name = 'custom_food_portions';")
            },
            MutationCase("sqlite_sequence stale seq < MAX(id)", "sqlite_sequence") { conn ->
                conn.execSQL("UPDATE sqlite_sequence SET seq = 0 WHERE name = 'food_logs';")
            },
            MutationCase("§6.2 domain violation: invalid date_iso", "weight_logs") { conn ->
                conn.execSQL(
                    "INSERT INTO `weight_logs`(`date_iso`, `weight_kg`, `updated_at`, `deleted_at`) VALUES ('2026-02-29', 70.0, 1000, NULL);",
                )
            },
            MutationCase("§6.2 domain violation: weight out of range", "weight_logs") { conn ->
                conn.execSQL(
                    "INSERT INTO `weight_logs`(`date_iso`, `weight_kg`, `updated_at`, `deleted_at`) VALUES ('2026-12-22', 999.0, 1000, NULL);",
                )
            },
            MutationCase("§6.2 domain violation: blank food_name", "food_logs") { conn ->
                conn.execSQL(
                    """
                    INSERT INTO `food_logs`(
                        `date_iso`, `meal_slot`, `food_name`, `grams`, `kcal`, `protein_g`, `carbs_g`, `fat_g`,
                        `ai_source`, `notes`, `created_at`, `updated_at`, `deleted_at`
                    ) VALUES ('2026-12-22', 'SNACKS', '   ', 50.0, 100.0, 2.0, 15.0, 3.0, 'MANUAL', '', 1000, 1000, NULL);
                    """.trimIndent(),
                )
            },
            MutationCase("§6.3 provenance violation: CATALOG without link", "§6.3") { conn ->
                conn.execSQL(
                    """
                    INSERT INTO `food_logs`(
                        `date_iso`, `meal_slot`, `food_name`, `grams`, `kcal`, `protein_g`, `carbs_g`, `fat_g`,
                        `ai_source`, `notes`, `created_at`, `updated_at`, `deleted_at`
                    ) VALUES ('2026-12-22', 'LUNCH', 'Orphan Catalog', 100.0, 120.0, 5.0, 20.0, 2.0, 'CATALOG', '', 1000, 1000, NULL);
                    """.trimIndent(),
                )
            },
            MutationCase("§6.4 goal subtype violation: TIMEFRAME_PLAN LOSE missing plan", "§6.4") { conn ->
                conn.execSQL(
                    """
                    INSERT INTO `daily_goals`(
                        `effective_date_iso`, `goal_mode`, `goal_direction`, `kcal_target`, `protein_target_g`,
                        `carbs_target_g`, `fat_target_g`, `updated_at`
                    ) VALUES ('2026-12-25', 'TIMEFRAME_PLAN', 'LOSE', 1800, 140, 180, 55, 1000);
                    """.trimIndent(),
                )
            },
            MutationCase("§6.4 goal subtype violation: MANUAL with timeframe plan", "§6.4") { conn ->
                conn.execSQL(
                    """
                    INSERT INTO `daily_goals`(
                        `effective_date_iso`, `goal_mode`, `goal_direction`, `kcal_target`, `protein_target_g`,
                        `carbs_target_g`, `fat_target_g`, `updated_at`
                    ) VALUES ('2026-12-26', 'MANUAL', 'MAINTAIN', 2100, 150, 220, 70, 1000);
                    """.trimIndent(),
                )
                conn.execSQL(
                    """
                    INSERT INTO `daily_goal_timeframe_plans`(
                        `effective_date_iso`, `target_weight_change_kg`, `timeframe_weeks`
                    ) VALUES ('2026-12-26', 3.0, 6);
                    """.trimIndent(),
                )
            },
            MutationCase("§6.2 domain violation: custom_food_portions unit_label = g", "custom_food_portions") { conn ->
                conn.execSQL(
                    """
                    INSERT INTO `custom_food_portions`(
                        `custom_food_id`, `unit_label`, `grams_per_unit`, `default_quantity`, `sort_order`
                    ) VALUES (1, 'g', 100.0, 1.0, 99);
                    """.trimIndent(),
                )
            },
            MutationCase("§6.2 domain violation: custom_food_portions grams_per_unit < 0.1", "custom_food_portions") { conn ->
                conn.execSQL(
                    """
                    INSERT INTO `custom_food_portions`(
                        `custom_food_id`, `unit_label`, `grams_per_unit`, `default_quantity`, `sort_order`
                    ) VALUES (1, 'pinch', 0.05, 1.0, 99);
                    """.trimIndent(),
                )
            },
            MutationCase("§6.2 domain violation: food_log_portions unit_label = g", "food_log_portions") { conn ->
                conn.execSQL("DELETE FROM `food_log_portions` WHERE `food_log_id` = 1;")
                conn.execSQL(
                    "INSERT INTO `food_log_portions`(`food_log_id`, `quantity`, `unit_label`) VALUES (1, 200.0, 'g');",
                )
            },
            MutationCase("§6.2 domain violation: food_log_portions quantity <= 0", "food_log_portions") { conn ->
                conn.execSQL("DELETE FROM `food_log_portions` WHERE `food_log_id` = 1;")
                conn.execSQL(
                    "INSERT INTO `food_log_portions`(`food_log_id`, `quantity`, `unit_label`) VALUES (1, 0.0, 'cup');",
                )
            },
        )

        for (case in cases) {
            val candidateFile = File(tempFolder.newFolder(), "mutated.sqlite")
            candidateFile.writeBytes(baseValidBytes)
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
            if (case.expectedSnippet != null) {
                val reason = (result as SqliteValidationResult.Invalid).reason
                assertTrue(
                    "[${case.label}] Expected reason containing '${case.expectedSnippet}', got '$reason'",
                    reason.contains(case.expectedSnippet, ignoreCase = true),
                )
            }
        }
    }

    @Test
    fun validRestore_purgesStaleWalSidecars_swapsAtomically_verifiesFts5_andCleansArtifacts() = runBlocking {
        val dbDir = tempFolder.newFolder("db_restore")
        val cacheDir = tempFolder.newFolder("cache_restore")
        val liveDbFile = File(dbDir, "user.db")
        val holder = TestDbHolder(liveDbFile)
        val restoredCallbacks = AtomicInteger(0)
        val manager = createManager(
            liveDbFile = liveDbFile,
            cacheDir = cacheDir,
            holder = holder,
            onDatabaseRestored = { restoredCallbacks.incrementAndGet() },
        )

        try {
            // 1. Seed backup snapshot A ("Restored Quinoa Bowl") and export
            val dbA = holder.getOrCreate()
            seedSampleData(dbA, foodName = "Restored Quinoa Bowl", logDate = LocalDate.of(2026, 12, 10))
            val backupBytes = ByteArrayOutputStream().also { out ->
                assertEquals(BackupResult.Success, manager.exportSqliteBackupToStream(out))
            }.toByteArray()

            // 2. Mutate live WAL database with newer uncommitted-to-main-file WAL frames ("Stale WAL Burger")
            val diaryRepo = RoomDiaryRepository(dbA, nowEpochMs = { 1_735_400_500_000L })
            diaryRepo.logQuickAdd(
                date = LocalDate.of(2026, 12, 10),
                mealSlot = MealSlot.DINNER,
                foodName = "Stale WAL Burger",
                kcal = 950.0,
                proteinG = 45.0,
                carbsG = 80.0,
                fatG = 48.0,
            )
            // Ensure -wal sidecar exists on disk before restore
            val walFile = File(dbDir, "user.db-wal")
            val shmFile = File(dbDir, "user.db-shm")
            assertTrue("Expected live WAL file to exist before restore", walFile.exists() && walFile.length() > 0L)

            // 3. Restore backup A
            val restoreResult = manager.restoreSqliteBackupFromStream(ByteArrayInputStream(backupBytes))
            assertEquals(RestoreResult.Success, restoreResult)
            assertEquals(1, restoredCallbacks.get())

            // 4. Temp/rollback/marker artifacts must be cleaned up
            assertFalse(File(dbDir, "user.db.staging").exists())
            assertFalse(File(dbDir, "user.db.rollback").exists())
            assertFalse(File(dbDir, "user.db.restore_in_progress").exists())
            assertFalse(File(dbDir, "user.db-journal").exists())
            // Note: reopening in WAL mode recreates a fresh user.db-wal/-shm, so verify no stale WAL replay occurred!
            val reopened = holder.getOrCreate()
            val logsAfterRestore = RoomDiaryRepository(reopened).observeLogsForDate("2026-12-10").first()
            assertEquals(1, logsAfterRestore.size)
            assertEquals("Restored Quinoa Bowl", logsAfterRestore.single().foodName)
            assertEquals(2.0, logsAfterRestore.single().portionQuantity!!, 1e-9)
            assertEquals("cup", logsAfterRestore.single().portionUnit)
            assertFalse(logsAfterRestore.any { it.foodName == "Stale WAL Burger" })

            // Verify FTS5 integrity check with rank = 1 and search still work after restore
            reopened.useWriterConnection { conn ->
                conn.usePrepared("INSERT INTO `custom_foods_fts`(`custom_foods_fts`, rank) VALUES('integrity-check', 1)") { stmt ->
                    stmt.step()
                }
            }
            val customRepo = RoomCustomFoodRepository(reopened)
            val restoredCustom = customRepo.searchCustomFoods("Restored Quinoa")
            assertEquals(1, restoredCustom.size)
            assertEquals(listOf("cup", "tbsp"), restoredCustom.single().portions.map { it.unitLabel })
            // Ensure shmFile reference used cleanly
            assertTrue(shmFile.parentFile == dbDir)
        } finally {
            holder.close()
        }
    }

    @Test
    fun simulatedPostSwapReopenFailure_rollsBackCleanlyFromRollbackSnapshot() = runBlocking {
        val dbDir = tempFolder.newFolder("db_rollback")
        val cacheDir = tempFolder.newFolder("cache_rollback")
        val liveDbFile = File(dbDir, "user.db")
        val holder = TestDbHolder(liveDbFile)

        // Create a valid backup A first
        val backupBytes = run {
            val dbA = holder.getOrCreate()
            seedSampleData(dbA, foodName = "Backup A Salad", logDate = LocalDate.of(2026, 12, 1))
            val mgr = createManager(liveDbFile, cacheDir, holder)
            ByteArrayOutputStream().also { out ->
                assertEquals(BackupResult.Success, mgr.exportSqliteBackupToStream(out))
            }.toByteArray()
        }

        // Now add live data B ("Live Original Steak") that must survive a failed restore
        val dbLive = holder.getOrCreate()
        RoomDiaryRepository(dbLive, nowEpochMs = { 1_735_401_000_000L }).logQuickAdd(
            date = LocalDate.of(2026, 12, 1),
            mealSlot = MealSlot.DINNER,
            foodName = "Live Original Steak",
            kcal = 620.0,
            proteinG = 52.0,
            carbsG = 0.0,
            fatG = 42.0,
        )

        val restoredCallbacks = AtomicInteger(0)
        var failFirstReopen = true
        val failingManager = WalSafeSqliteBackupManager(
            liveDbFileProvider = { liveDbFile },
            cacheDirProvider = { cacheDir },
            databaseProvider = { holder.getOrCreate() },
            swapLockRunner = { block ->
                block(
                    holder.currentOrNull(),
                    { holder.close() },
                    {
                        if (failFirstReopen) {
                            failFirstReopen = false
                            throw IllegalStateException("Simulated post-swap reopen failure")
                        }
                        holder.getOrCreate()
                    },
                )
            },
            onDatabaseRestored = { restoredCallbacks.incrementAndGet() },
            ioDispatcher = Dispatchers.IO,
        )

        try {
            val result = failingManager.restoreSqliteBackupFromStream(ByteArrayInputStream(backupBytes))
            assertTrue("Expected RestoreResult.Failure, got $result", result is RestoreResult.Failure)
            assertTrue((result as RestoreResult.Failure).message.contains("rolled back", ignoreCase = true))
            assertEquals(0, restoredCallbacks.get())
            assertFalse(File(dbDir, "user.db.restore_in_progress").exists())
            assertFalse(File(dbDir, "user.db.staging").exists())
            assertFalse(File(dbDir, "user.db.rollback").exists())

            val recoveredDb = holder.getOrCreate()
            val logs = RoomDiaryRepository(recoveredDb).observeLogsForDate("2026-12-01").first()
            assertEquals(2, logs.size)
            assertTrue(logs.any { it.foodName == "Live Original Steak" })
        } finally {
            holder.close()
        }
    }

    @Test
    fun startupCrashRecovery_restoresFromRollbackWhenMarkerPresentAndSweepsOrphans() = runBlocking {
        val dbDir = tempFolder.newFolder("db_crash")
        val cacheDir = tempFolder.newFolder("cache_crash")
        val liveDbFile = File(dbDir, "user.db")
        val holder = TestDbHolder(liveDbFile)

        // Create a valid rollback snapshot on disk containing "Intact Pre-Crash Meal"
        val rollbackFile = File(dbDir, "user.db.rollback")
        val db = holder.getOrCreate()
        seedSampleData(db, foodName = "Intact Pre-Crash Meal", logDate = LocalDate.of(2026, 12, 5))
        db.useWriterConnection { conn ->
            conn.usePrepared("VACUUM INTO ?") { stmt ->
                stmt.bindText(1, rollbackFile.absolutePath)
                stmt.step()
            }
        }
        holder.close()

        // Simulate crash mid-swap: corrupt live user.db, stale sidecars, marker, staging, and backup_tmp orphan
        liveDbFile.writeBytes("CORRUPTED_PARTIAL_WRITE".toByteArray())
        val walFile = File(dbDir, "user.db-wal").apply { writeBytes(ByteArray(32)) }
        val shmFile = File(dbDir, "user.db-shm").apply { writeBytes(ByteArray(32)) }
        val journalFile = File(dbDir, "user.db-journal").apply { writeBytes(ByteArray(32)) }
        val markerFile = File(dbDir, "user.db.restore_in_progress").apply { writeText("crashed\n") }
        val stagingFile = File(dbDir, "user.db.staging").apply { writeBytes(ByteArray(32)) }
        val orphanBackupTmp = File(cacheDir, "backup_tmp").apply { mkdirs() }
        val orphanFile = File(orphanBackupTmp, "orphan.sqlite").apply { writeBytes(ByteArray(64)) }

        UserDatabaseHolder.recoverPendingRestoreAndSweepOrphans(
            dbFile = liveDbFile,
            cacheDir = cacheDir,
        )

        assertFalse(markerFile.exists())
        assertFalse(rollbackFile.exists())
        assertFalse(stagingFile.exists())
        assertFalse(walFile.exists())
        assertFalse(shmFile.exists())
        assertFalse(journalFile.exists())
        assertFalse(orphanFile.exists())
        assertTrue(liveDbFile.exists())

        val recoveredDb = UserDatabaseHolder.createFileUserDatabaseForTest(liveDbFile.absolutePath)
        try {
            val logs = RoomDiaryRepository(recoveredDb).observeLogsForDate("2026-12-05").first()
            assertEquals(1, logs.size)
            assertEquals("Intact Pre-Crash Meal", logs.single().foodName)
        } finally {
            recoveredDb.close()
        }
    }

    @Test
    fun startupOrphanSweep_deletesStaleAiImagesAndPreservesRecentCameraHandoffs() {
        val dbDir = tempFolder.newFolder("db_ai_sweep")
        val cacheDir = tempFolder.newFolder("cache_ai_sweep")
        val liveDbFile = File(dbDir, "user.db")
        val aiImagesDir = File(cacheDir, "ai_images").apply { mkdirs() }

        val fixedNowMs = 1_735_500_000_000L
        val staleFile = File(aiImagesDir, "meal_stale.jpg").apply {
            writeBytes(ByteArray(32))
            setLastModified(fixedNowMs - UserDatabaseHolder.DEFAULT_AI_IMAGE_ORPHAN_MAX_AGE_MS - 60_000L)
        }
        val boundaryFile = File(aiImagesDir, "meal_boundary.jpg").apply {
            writeBytes(ByteArray(32))
            setLastModified(fixedNowMs - UserDatabaseHolder.DEFAULT_AI_IMAGE_ORPHAN_MAX_AGE_MS)
        }
        val activeHandoffFile = File(aiImagesDir, "meal_active_handoff.jpg").apply {
            writeBytes(ByteArray(32))
            setLastModified(fixedNowMs - 5L * 60L * 1000L)
        }

        UserDatabaseHolder.recoverPendingRestoreAndSweepOrphans(
            dbFile = liveDbFile,
            cacheDir = cacheDir,
            nowEpochMs = fixedNowMs,
        )

        assertFalse("Stale abandoned capture (>1h old) must be deleted", staleFile.exists())
        assertFalse("Boundary capture (==1h old) must be deleted", boundaryFile.exists())
        assertTrue("Fresh active camera handoff (<1h old) must be preserved", activeHandoffFile.exists())
    }

    @Test
    fun validRestore_preservesWeightlessQuickAddPortionsAndMultiUnitCustomFoods() = runBlocking {
        val dbDir = tempFolder.newFolder("db_portion_parity")
        val cacheDir = tempFolder.newFolder("cache_portion_parity")
        val liveDbFile = File(dbDir, "user.db")
        val holder = TestDbHolder(liveDbFile)
        val manager = createManager(liveDbFile, cacheDir, holder)

        try {
            val db = holder.getOrCreate()
            var clock = 1_735_300_000_000L
            val diaryRepo = RoomDiaryRepository(db, nowEpochMs = { ++clock })
            val customRepo = RoomCustomFoodRepository(db, nowEpochMs = { ++clock })
            val logDate = LocalDate.of(2026, 12, 18)

            customRepo.createCustomFood(
                name = "Artisan Sourdough",
                brand = "Bakery",
                kcalPer100g = 250.0,
                proteinPer100g = 8.5,
                carbsPer100g = 49.0,
                fatPer100g = 1.0,
                portions = listOf(
                    FoodPortion(unitLabel = "slice", gramsPerUnit = 45.0, defaultQuantity = 2.0, sortOrder = 0),
                    FoodPortion(unitLabel = "loaf", gramsPerUnit = 720.0, defaultQuantity = 1.0, sortOrder = 1),
                ),
            )
            diaryRepo.logQuickAdd(
                date = logDate,
                mealSlot = MealSlot.BREAKFAST,
                foodName = "Toast",
                kcal = 180.0,
                proteinG = 6.0,
                carbsG = 34.0,
                fatG = 1.5,
                grams = 0.0,
                portionQuantity = 2.0,
                portionUnit = "slices",
            )

            val backupBytes = ByteArrayOutputStream().also { out ->
                assertEquals(BackupResult.Success, manager.exportSqliteBackupToStream(out))
            }.toByteArray()

            // Wipe live data then restore
            db.clearAllTables()
            assertEquals(RestoreResult.Success, manager.restoreSqliteBackupFromStream(ByteArrayInputStream(backupBytes)))

            val restoredDb = holder.getOrCreate()
            val restoredLogs = RoomDiaryRepository(restoredDb).observeLogsForDate(logDate.toString()).first()
            assertEquals(1, restoredLogs.size)
            val toast = restoredLogs.single()
            assertEquals(0.0, toast.grams, 1e-9)
            assertEquals(2.0, toast.portionQuantity!!, 1e-9)
            assertEquals("slice", toast.portionUnit)

            val restoredFood = RoomCustomFoodRepository(restoredDb).searchCustomFoods("Sourdough").single()
            assertEquals(listOf("slice", "loaf"), restoredFood.portions.map { it.unitLabel })
            assertEquals(listOf(45.0, 720.0), restoredFood.portions.map { it.gramsPerUnit })
        } finally {
            holder.close()
        }
    }

    private suspend fun buildValidBackupBytes(): ByteArray {
        val dir = tempFolder.newFolder()
        val cacheDir = tempFolder.newFolder()
        val dbFile = File(dir, "seed.db")
        val holder = TestDbHolder(dbFile)
        val manager = createManager(dbFile, cacheDir, holder)
        return try {
            val db = holder.getOrCreate()
            seedSampleData(db, foodName = "Valid Seed Meal", logDate = LocalDate.of(2026, 12, 15))
            ByteArrayOutputStream().also { out ->
                assertEquals(BackupResult.Success, manager.exportSqliteBackupToStream(out))
            }.toByteArray()
        } finally {
            holder.close()
        }
    }

    private suspend fun seedSampleData(
        db: UserDatabase,
        foodName: String,
        logDate: LocalDate,
    ) {
        var clock = 1_735_300_000_000L
        val nextClock = { ++clock }
        val customRepo = RoomCustomFoodRepository(db, nowEpochMs = nextClock)
        val diaryRepo = RoomDiaryRepository(db, nowEpochMs = nextClock)
        val goalRepo = RoomGoalRepository(db, nowEpochMs = nextClock)
        val usageRepo = RoomAiUsageRepository(db, nowEpochMs = nextClock)

        val customId = customRepo.createCustomFood(
            name = foodName,
            brand = "Kcalio Kitchen",
            kcalPer100g = 150.0,
            proteinPer100g = 8.0,
            carbsPer100g = 22.0,
            fatPer100g = 3.0,
            portions = listOf(
                FoodPortion(unitLabel = "cup", gramsPerUnit = 100.0, defaultQuantity = 1.0, sortOrder = 0),
                FoodPortion(unitLabel = "tbsp", gramsPerUnit = 12.5, defaultQuantity = 2.0, sortOrder = 1),
            ),
        )
        diaryRepo.logCustomFood(
            date = logDate,
            mealSlot = MealSlot.BREAKFAST,
            customFoodId = customId,
            grams = 200.0,
            portionQuantity = 2.0,
            portionUnit = "cup",
        )
        goalRepo.saveGoalPlan(
            GoalPlan(
                effectiveDateIso = logDate.toString(),
                goalMode = GoalMode.TIMEFRAME_PLAN,
                goalDirection = GoalDirection.LOSE,
                kcalTarget = 1950,
                proteinTargetG = 145,
                carbsTargetG = 200,
                fatTargetG = 60,
                targetWeightChangeKg = 4.0,
                timeframeWeeks = 8,
            ),
        )
        usageRepo.recordUsage(AiSource.CLOUD_BYOK, success = true)
    }

    private fun createManager(
        liveDbFile: File,
        cacheDir: File,
        holder: TestDbHolder,
        onDatabaseRestored: suspend () -> Unit = {},
    ): WalSafeSqliteBackupManager {
        return WalSafeSqliteBackupManager(
            liveDbFileProvider = { liveDbFile },
            cacheDirProvider = { cacheDir },
            databaseProvider = { holder.getOrCreate() },
            swapLockRunner = { block ->
                block(
                    holder.currentOrNull(),
                    { holder.close() },
                    { holder.getOrCreate() },
                )
            },
            onDatabaseRestored = onDatabaseRestored,
            ioDispatcher = Dispatchers.IO,
        )
    }

    private fun assertInvalid(result: SqliteValidationResult, expectedSubstring: String) {
        assertTrue("Expected Invalid, got $result", result is SqliteValidationResult.Invalid)
        val reason = (result as SqliteValidationResult.Invalid).reason
        assertTrue(
            "Expected reason containing '$expectedSubstring', got '$reason'",
            reason.contains(expectedSubstring, ignoreCase = true),
        )
    }

    private class TestDbHolder(private val dbFile: File) {
        private var db: UserDatabase? = null

        fun currentOrNull(): UserDatabase? = db

        fun getOrCreate(): UserDatabase {
            return db ?: UserDatabaseHolder.createFileUserDatabaseForTest(dbFile.absolutePath).also {
                db = it
            }
        }

        fun close() {
            db?.close()
            db = null
        }
    }
}
