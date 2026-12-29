package com.kcalio.app.data.local.backup

import androidx.room3.useWriterConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import com.google.crypto.tink.Aead
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.KeysetHandle
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.aead.AeadConfig
import com.kcalio.app.data.local.security.EncryptedApiKeyStore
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicInteger

class WalSafeSqliteBackupManagerTest {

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
    fun vacuumIntoExport_producesStandaloneNonWalFile_withoutSidecarsOrSeededSecrets() = runBlocking {
        val secretApiKey = "AIzaSyBackupSecretKey654321"
        val dbDir = tempFolder.newFolder("db_export")
        val cacheDir = tempFolder.newFolder("cache_export")
        val liveDbFile = File(dbDir, "user.db")
        val holder = TestDbHolder(liveDbFile)
        val manager = createManager(liveDbFile, cacheDir, holder)
        val keyScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        try {
            // Seed a real Tink AEAD keyset + EncryptedApiKeyStore alongside the DB dir so non-leak checks are meaningful.
            val aead: Aead = KeysetHandle
                .generateNew(KeyTemplates.get("AES256_GCM").toParameters())
                .getPrimitive(RegistryConfiguration.get(), Aead::class.java)
            val keyFile = File(tempFolder.newFolder("tink_keys"), EncryptedApiKeyStore.ENCRYPTED_API_KEY_FILE_NAME)
            val apiKeyStore = EncryptedApiKeyStore.createForAead(keyFile, aead, keyScope)
            apiKeyStore.saveApiKey(secretApiKey)
            assertEquals(secretApiKey, apiKeyStore.getApiKey())
            assertTrue(keyFile.exists() && keyFile.length() > 0L)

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
            assertFalse(rawText.contains(secretApiKey))
            assertFalse(rawText.contains("AIza"))
            assertFalse(rawText.contains("kcalio_tink_keyset"))
            assertFalse(rawText.contains("encrypted_api_key"))

            // Exported bytes pass full restore validator
            val exportedFile = File(tempFolder.newFolder("verify"), "exported.sqlite")
            exportedFile.writeBytes(exportedBytes)
            val validation = SqliteRestoreValidator().validateStagingFile(exportedFile)
            assertTrue("Expected Valid, got $validation", validation is SqliteValidationResult.Valid)
        } finally {
            keyScope.coroutineContext.job.cancelAndJoin()
            holder.close()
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
        } finally {
            holder.close()
        }
    }

    @Test
    fun restore_whenLiveDbFileMissing_succeedsWithoutRollbackSnapshot() = runBlocking {
        val dbDir = tempFolder.newFolder("db_missing_live")
        val cacheDir = tempFolder.newFolder("cache_missing_live")
        val liveDbFile = File(dbDir, "user.db")
        val holder = TestDbHolder(liveDbFile)
        val restoredCallbacks = AtomicInteger(0)
        val backupBytes = buildValidBackupBytes()
        val manager = createManager(
            liveDbFile = liveDbFile,
            cacheDir = cacheDir,
            holder = holder,
            onDatabaseRestored = { restoredCallbacks.incrementAndGet() },
        )

        try {
            assertFalse(liveDbFile.exists())
            val result = manager.restoreSqliteBackupFromStream(ByteArrayInputStream(backupBytes))
            assertEquals(RestoreResult.Success, result)
            assertEquals(1, restoredCallbacks.get())
            assertTrue(liveDbFile.exists())
            assertFalse(File(dbDir, "user.db.staging").exists())
            assertFalse(File(dbDir, "user.db.rollback").exists())
            assertFalse(File(dbDir, "user.db.restore_in_progress").exists())

            val logs = RoomDiaryRepository(holder.getOrCreate()).observeLogsForDate("2026-12-15").first()
            assertEquals(1, logs.size)
            assertEquals("Valid Seed Meal", logs.single().foodName)
        } finally {
            holder.close()
        }
    }

    @Test
    fun restore_whenOnDatabaseRestoredThrows_rollsBackToPreviousDatabase() = runBlocking {
        val dbDir = tempFolder.newFolder("db_post_restore_throw")
        val cacheDir = tempFolder.newFolder("cache_post_restore_throw")
        val liveDbFile = File(dbDir, "user.db")
        val holder = TestDbHolder(liveDbFile)
        val backupBytes = buildValidBackupBytes()
        val manager = createManager(
            liveDbFile = liveDbFile,
            cacheDir = cacheDir,
            holder = holder,
            onDatabaseRestored = { throw IllegalStateException("Post-restore cache refresh boom") },
        )

        try {
            val dbLive = holder.getOrCreate()
            RoomDiaryRepository(dbLive, nowEpochMs = { 1_735_400_900_000L }).logQuickAdd(
                date = LocalDate.of(2026, 12, 15),
                mealSlot = MealSlot.DINNER,
                foodName = "Pre-Restore Dinner",
                kcal = 500.0,
                proteinG = 30.0,
                carbsG = 50.0,
                fatG = 15.0,
            )

            val result = manager.restoreSqliteBackupFromStream(ByteArrayInputStream(backupBytes))
            assertTrue("Expected RestoreResult.Failure, got $result", result is RestoreResult.Failure)
            result as RestoreResult.Failure
            assertTrue(result.message.contains("rolled back cleanly", ignoreCase = true))
            assertTrue(result.message.contains("Post-restore cache refresh boom"))
            assertTrue(result.cause is IllegalStateException)

            assertFalse(File(dbDir, "user.db.restore_in_progress").exists())
            assertFalse(File(dbDir, "user.db.staging").exists())
            assertFalse(File(dbDir, "user.db.rollback").exists())

            // Pre-restore DB must be rolled back on disk (not the aborted backup).
            val logs = RoomDiaryRepository(holder.getOrCreate()).observeLogsForDate("2026-12-15").first()
            assertEquals(1, logs.size)
            assertEquals("Pre-Restore Dinner", logs.single().foodName)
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

        val backupBytes = run {
            val dbA = holder.getOrCreate()
            seedSampleData(dbA, foodName = "Backup A Salad", logDate = LocalDate.of(2026, 12, 1))
            val mgr = createManager(liveDbFile, cacheDir, holder)
            ByteArrayOutputStream().also { out ->
                assertEquals(BackupResult.Success, mgr.exportSqliteBackupToStream(out))
            }.toByteArray()
        }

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
    fun rollbackReopenFailure_reportsRollbackErrorInsteadOfCleanRollback() = runBlocking {
        val dbDir = tempFolder.newFolder("db_rollback_reopen_fail")
        val cacheDir = tempFolder.newFolder("cache_rollback_reopen_fail")
        val liveDbFile = File(dbDir, "user.db")
        val holder = TestDbHolder(liveDbFile)

        val backupBytes = buildValidBackupBytes()
        val dbLive = holder.getOrCreate()
        RoomDiaryRepository(dbLive, nowEpochMs = { 1_735_401_500_000L }).logQuickAdd(
            date = LocalDate.of(2026, 12, 15),
            mealSlot = MealSlot.DINNER,
            foodName = "Surviving Steak",
            kcal = 600.0,
            proteinG = 50.0,
            carbsG = 0.0,
            fatG = 40.0,
        )

        val reopenCalls = AtomicInteger(0)
        val manager = WalSafeSqliteBackupManager(
            liveDbFileProvider = { liveDbFile },
            cacheDirProvider = { cacheDir },
            databaseProvider = { holder.getOrCreate() },
            swapLockRunner = { block ->
                block(
                    holder.currentOrNull(),
                    { holder.close() },
                    {
                        val call = reopenCalls.incrementAndGet()
                        throw IllegalStateException("Reopen failure #$call")
                    },
                )
            },
            onDatabaseRestored = {},
            ioDispatcher = Dispatchers.IO,
        )

        try {
            val result = manager.restoreSqliteBackupFromStream(ByteArrayInputStream(backupBytes))
            assertTrue("Expected RestoreResult.Failure, got $result", result is RestoreResult.Failure)
            result as RestoreResult.Failure
            assertEquals(2, reopenCalls.get())
            assertFalse(result.message.contains("rolled back cleanly", ignoreCase = true))
            assertTrue(result.message.contains("rollback error occurred", ignoreCase = true))
            assertTrue(result.message.contains("Reopen failure #1"))
            assertTrue(result.message.contains("Reopen failure #2"))
            assertTrue(result.cause?.suppressed?.any { it.message == "Reopen failure #2" } == true)
            assertFalse(File(dbDir, "user.db.restore_in_progress").exists())
            assertFalse(File(dbDir, "user.db.staging").exists())
            assertFalse(File(dbDir, "user.db.rollback").exists())

            val logs = RoomDiaryRepository(holder.getOrCreate()).observeLogsForDate("2026-12-15").first()
            assertEquals(1, logs.size)
            assertEquals("Surviving Steak", logs.single().foodName)
        } finally {
            holder.close()
        }
    }

    @Test
    fun verifyReopenedDatabase_rejectsTamperedIdentityHashAndRollsBackAtomically() = runBlocking {
        val dbDir = tempFolder.newFolder("db_verify_reopen_tamper")
        val cacheDir = tempFolder.newFolder("cache_verify_reopen_tamper")
        val liveDbFile = File(dbDir, "user.db")
        val holder = TestDbHolder(liveDbFile)
        val tamperedDbFile = File(tempFolder.newFolder("tampered_reopen"), "tampered.db")
        val restoredCallbacks = AtomicInteger(0)

        val backupBytes = buildValidBackupBytes()
        val dbLive = holder.getOrCreate()
        RoomDiaryRepository(dbLive, nowEpochMs = { 1_735_402_000_000L }).logQuickAdd(
            date = LocalDate.of(2026, 12, 15),
            mealSlot = MealSlot.LUNCH,
            foodName = "Original Unmodified Meal",
            kcal = 450.0,
            proteinG = 35.0,
            carbsG = 40.0,
            fatG = 14.0,
        )

        tamperedDbFile.writeBytes(backupBytes)
        val tamperConn = BundledSQLiteDriver().open(tamperedDbFile.absolutePath)
        try {
            tamperConn.execSQL("UPDATE room_master_table SET identity_hash = 'deadbeef' WHERE id = 42;")
        } finally {
            tamperConn.close()
        }

        var tamperedDb: UserDatabase? = null
        var firstReopen = true
        val manager = WalSafeSqliteBackupManager(
            liveDbFileProvider = { liveDbFile },
            cacheDirProvider = { cacheDir },
            databaseProvider = { holder.getOrCreate() },
            swapLockRunner = { block ->
                block(
                    holder.currentOrNull(),
                    {
                        tamperedDb?.close()
                        tamperedDb = null
                        holder.close()
                    },
                    {
                        if (firstReopen) {
                            firstReopen = false
                            UserDatabaseHolder.createFileUserDatabaseForTest(tamperedDbFile.absolutePath).also {
                                tamperedDb = it
                            }
                        } else {
                            holder.getOrCreate()
                        }
                    },
                )
            },
            onDatabaseRestored = { restoredCallbacks.incrementAndGet() },
            ioDispatcher = Dispatchers.IO,
        )

        try {
            val result = manager.restoreSqliteBackupFromStream(ByteArrayInputStream(backupBytes))
            assertTrue("Expected RestoreResult.Failure, got $result", result is RestoreResult.Failure)
            result as RestoreResult.Failure
            assertTrue(result.message.contains("rolled back cleanly", ignoreCase = true))
            assertTrue(
                "Expected identity hash rejection message, got '${result.message}'",
                result.message.contains("identity hash", ignoreCase = true) &&
                    result.message.contains("deadbeef", ignoreCase = true),
            )
            assertEquals(0, restoredCallbacks.get())
            assertFalse(File(dbDir, "user.db.restore_in_progress").exists())
            assertFalse(File(dbDir, "user.db.staging").exists())
            assertFalse(File(dbDir, "user.db.rollback").exists())

            val logs = RoomDiaryRepository(holder.getOrCreate()).observeLogsForDate("2026-12-15").first()
            assertEquals(1, logs.size)
            assertEquals("Original Unmodified Meal", logs.single().foodName)
        } finally {
            tamperedDb?.close()
            holder.close()
        }
    }

    @Test
    fun startupCrashRecovery_restoresFromRollbackWhenMarkerPresentAndSweepsOrphans() = runBlocking {
        val dbDir = tempFolder.newFolder("db_crash")
        val cacheDir = tempFolder.newFolder("cache_crash")
        val liveDbFile = File(dbDir, "user.db")
        val holder = TestDbHolder(liveDbFile)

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
    fun startupCrashRecovery_markerWithoutRollback_deletesMarkerAndStagingAndPreservesLiveDb() = runBlocking {
        val dbDir = tempFolder.newFolder("db_marker_only")
        val cacheDir = tempFolder.newFolder("cache_marker_only")
        val liveDbFile = File(dbDir, "user.db")
        val db = UserDatabaseHolder.createFileUserDatabaseForTest(liveDbFile.absolutePath)
        try {
            seedSampleData(db, foodName = "Marker Only Survivor", logDate = LocalDate.of(2026, 12, 6))
        } finally {
            db.close()
        }

        val markerFile = File(dbDir, "user.db.restore_in_progress").apply { writeText("stale_marker\n") }
        val stagingFile = File(dbDir, "user.db.staging").apply { writeBytes(ByteArray(16)) }

        UserDatabaseHolder.recoverPendingRestoreAndSweepOrphans(
            dbFile = liveDbFile,
            cacheDir = cacheDir,
        )

        assertFalse(markerFile.exists())
        assertFalse(stagingFile.exists())
        assertTrue(liveDbFile.exists())

        val reopened = UserDatabaseHolder.createFileUserDatabaseForTest(liveDbFile.absolutePath)
        try {
            val logs = RoomDiaryRepository(reopened).observeLogsForDate("2026-12-06").first()
            assertEquals(1, logs.size)
            assertEquals("Marker Only Survivor", logs.single().foodName)
        } finally {
            reopened.close()
        }
    }

    @Test
    fun startupCrashRecovery_withoutMarker_sweepsOrphanStagingAndRollbackAndPreservesLiveDb() = runBlocking {
        val dbDir = tempFolder.newFolder("db_no_marker_orphans")
        val cacheDir = tempFolder.newFolder("cache_no_marker_orphans")
        val liveDbFile = File(dbDir, "user.db")
        val db = UserDatabaseHolder.createFileUserDatabaseForTest(liveDbFile.absolutePath)
        try {
            seedSampleData(db, foodName = "Live Without Marker", logDate = LocalDate.of(2026, 12, 7))
        } finally {
            db.close()
        }

        val stagingFile = File(dbDir, "user.db.staging").apply { writeBytes(ByteArray(32)) }
        val rollbackFile = File(dbDir, "user.db.rollback").apply { writeBytes(ByteArray(32)) }

        UserDatabaseHolder.recoverPendingRestoreAndSweepOrphans(
            dbFile = liveDbFile,
            cacheDir = cacheDir,
        )

        assertFalse(stagingFile.exists())
        assertFalse(rollbackFile.exists())
        assertTrue(liveDbFile.exists())

        val reopened = UserDatabaseHolder.createFileUserDatabaseForTest(liveDbFile.absolutePath)
        try {
            val logs = RoomDiaryRepository(reopened).observeLogsForDate("2026-12-07").first()
            assertEquals(1, logs.size)
            assertEquals("Live Without Marker", logs.single().foodName)
        } finally {
            reopened.close()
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
