package com.kcalio.app.data.local.user

import androidx.room3.PooledConnection
import androidx.room3.useReaderConnection
import androidx.room3.useWriterConnection
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.kcalio.app.data.local.Fts5QuerySanitizer
import com.kcalio.app.data.repository.RoomCustomFoodRepository
import com.kcalio.app.data.repository.RoomDiaryRepository
import com.kcalio.app.data.repository.RoomGoalRepository
import com.kcalio.app.domain.model.AiSource
import com.kcalio.app.domain.model.GoalDirection
import com.kcalio.app.domain.model.GoalMode
import com.kcalio.app.domain.model.GoalPlan
import com.kcalio.app.domain.model.MealSlot
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.text.Normalizer
import java.time.LocalDate

class UserDatabaseTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun busyTimeoutDriver_setsBusyTimeoutAndForeignKeysOnEveryConnection() {
        val dbFile = File(tempFolder.newFolder(), "driver_pragmas.db")
        val driver: SQLiteDriver = BusyTimeoutSQLiteDriver(BundledSQLiteDriver())

        val conn1 = driver.open(dbFile.absolutePath)
        val conn2 = driver.open(dbFile.absolutePath)
        try {
            listOf(conn1, conn2).forEach { conn ->
                val busyTimeout = conn.prepare("PRAGMA busy_timeout;").use { stmt ->
                    assertTrue(stmt.step())
                    stmt.getLong(0)
                }
                val foreignKeys = conn.prepare("PRAGMA foreign_keys;").use { stmt ->
                    assertTrue(stmt.step())
                    stmt.getLong(0)
                }
                assertTrue("Expected busy_timeout >= 5000, got $busyTimeout", busyTimeout >= 5000L)
                assertEquals(1L, foreignKeys)
            }
        } finally {
            conn1.close()
            conn2.close()
        }
    }

    @Test
    fun roomDatabases_inMemoryAndFile_applyBusyTimeoutForeignKeysAndWal() = runBlocking {
        val fileDbPath = File(tempFolder.newFolder(), "user_file.db").absolutePath
        val inMemoryDb = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        val fileDb = UserDatabaseHolder.createFileUserDatabaseForTest(fileDbPath)
        try {
            inMemoryDb.assertConnectionPragmas(expectedJournalMode = null)
            fileDb.assertConnectionPragmas(expectedJournalMode = "wal")
        } finally {
            inMemoryDb.close()
            fileDb.close()
        }
    }

    @Test
    fun schemaInventory_matchesDatabaseSchemaAndExportedJson() = runBlocking {
        val db = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        try {
            // Trigger schema creation on first query
            val tables = db.queryTextSet(
                "SELECT name FROM sqlite_master WHERE type = 'table' ORDER BY name"
            )
            val expectedBaseTables = setOf(
                "custom_foods",
                "catalog_favorites",
                "food_logs",
                "food_log_catalog_sources",
                "food_log_custom_sources",
                "daily_goals",
                "daily_goal_timeframe_plans",
                "weight_logs",
                "ai_usage_logs",
            )
            expectedBaseTables.forEach { table ->
                assertTrue("Missing base table '$table' in $tables", table in tables)
            }
            assertTrue("Missing FTS5 table custom_foods_fts", "custom_foods_fts" in tables)

            val triggers = db.queryTextSet(
                "SELECT name FROM sqlite_master WHERE type = 'trigger' ORDER BY name"
            )
            assertEquals(
                setOf(
                    "room_fts_content_sync_custom_foods_fts_BEFORE_UPDATE",
                    "room_fts_content_sync_custom_foods_fts_BEFORE_DELETE",
                    "room_fts_content_sync_custom_foods_fts_AFTER_UPDATE",
                    "room_fts_content_sync_custom_foods_fts_AFTER_INSERT",
                ),
                triggers,
            )

            val indexes = db.queryTextSet(
                "SELECT name FROM sqlite_master WHERE type = 'index' AND name NOT LIKE 'sqlite_autoindex_%'"
            )
            assertEquals(
                setOf(
                    "idx_custom_foods_active_favorite",
                    "idx_food_logs_active_date",
                    "idx_food_log_catalog_sources_food_id",
                    "idx_food_log_custom_sources_food_id",
                    "idx_weight_logs_active_date",
                    "idx_ai_usage_engine_time",
                ),
                indexes,
            )

            // Verify idx_custom_foods_active_favorite column sort order (ASC, DESC, ASC)
            val customFoodIndexCols = db.useReaderConnection { conn ->
                conn.usePrepared("PRAGMA index_xinfo('idx_custom_foods_active_favorite')") { stmt ->
                    buildList {
                        while (stmt.step()) {
                            val keyCol = stmt.getLong(5)
                            if (keyCol == 1L) {
                                val desc = stmt.getLong(3)
                                val colName = stmt.getText(2)
                                add(colName to desc)
                            }
                        }
                    }
                }
            }
            assertEquals(
                listOf("deleted_at" to 0L, "is_favorite" to 1L, "name" to 0L),
                customFoodIndexCols,
            )

            // Verify all 4 CASCADE foreign keys
            val allForeignKeys = buildList {
                listOf(
                    "food_log_catalog_sources",
                    "food_log_custom_sources",
                    "daily_goal_timeframe_plans",
                ).forEach { childTable ->
                    db.useReaderConnection { conn ->
                        conn.usePrepared("PRAGMA foreign_key_list('$childTable')") { stmt ->
                            while (stmt.step()) {
                                add(
                                    ForeignKeySpec(
                                        childTable = childTable,
                                        parentTable = stmt.getText(2),
                                        fromCol = stmt.getText(3),
                                        toCol = stmt.getText(4),
                                        onUpdate = stmt.getText(5),
                                        onDelete = stmt.getText(6),
                                    )
                                )
                            }
                        }
                    }
                }
            }
            assertEquals(
                setOf(
                    ForeignKeySpec("food_log_catalog_sources", "food_logs", "food_log_id", "id", "NO ACTION", "CASCADE"),
                    ForeignKeySpec("food_log_custom_sources", "food_logs", "food_log_id", "id", "NO ACTION", "CASCADE"),
                    ForeignKeySpec("food_log_custom_sources", "custom_foods", "custom_food_id", "id", "NO ACTION", "CASCADE"),
                    ForeignKeySpec("daily_goal_timeframe_plans", "daily_goals", "effective_date_iso", "effective_date_iso", "NO ACTION", "CASCADE"),
                ),
                allForeignKeys.toSet(),
            )

            // Verify FTS5 DDL options match Room 3.0.3 / database-schema.md verbatim backtick syntax
            val ftsCreateSql = db.querySingleText(
                "SELECT sql FROM sqlite_master WHERE type = 'table' AND name = 'custom_foods_fts'"
            )
            assertTrue(ftsCreateSql.contains("tokenize=`unicode61 remove_diacritics 2`"))
            assertTrue(ftsCreateSql.contains("content=`custom_foods`"))
            assertTrue(ftsCreateSql.contains("content_rowid=`id`"))

            // Verify room_master_table identity hash matches exported schema 1.json if reachable
            val runtimeIdentityHash = db.querySingleText(
                "SELECT identity_hash FROM room_master_table WHERE id = 42"
            )
            val schemaFile = listOf(
                File("schemas/com.kcalio.app.data.local.user.UserDatabase/1.json"),
                File("app/schemas/com.kcalio.app.data.local.user.UserDatabase/1.json"),
            ).firstOrNull { it.isFile }
            if (schemaFile != null) {
                val schemaJson = schemaFile.readText()
                assertTrue(
                    "Runtime identity hash $runtimeIdentityHash missing from ${schemaFile.path}",
                    schemaJson.contains("\"identityHash\": \"$runtimeIdentityHash\""),
                )
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun fts5QuerySanitizer_handlesPunctuationOperatorsAndDiacritics() {
        assertNull(Fts5QuerySanitizer.sanitize(""))
        assertNull(Fts5QuerySanitizer.sanitize("   \t\n "))
        assertNull(Fts5QuerySanitizer.sanitize("---!@#\$%^&*()_+:\"'"))

        assertEquals("\"Coca\"* \"Cola\"*", Fts5QuerySanitizer.sanitize("Coca-Cola"))
        assertEquals("\"O\"* \"Brien\"* \"s\"*", Fts5QuerySanitizer.sanitize("O'Brien's"))
        assertEquals("\"10\"* \"00\"*", Fts5QuerySanitizer.sanitize("10:00"))
        assertEquals("\"quoted\"*", Fts5QuerySanitizer.sanitize("\"quoted\""))
        assertEquals(
            "\"AND\"* \"OR\"* \"NOT\"*",
            Fts5QuerySanitizer.sanitize("AND OR NOT *"),
        )

        val nfdPho = Normalizer.normalize("Phở Bò", Normalizer.Form.NFD)
        val nfcPho = Normalizer.normalize("Phở Bò", Normalizer.Form.NFC)
        assertEquals(Fts5QuerySanitizer.sanitize(nfcPho), Fts5QuerySanitizer.sanitize(nfdPho))
        assertEquals("\"Phở\"* \"Bò\"*", Fts5QuerySanitizer.sanitize(nfdPho))
        assertEquals("\"Crème\"* \"Brûlée\"*", Fts5QuerySanitizer.sanitize("Crème Brûlée"))
    }

    @Test
    fun fts5Search_handlesAdversarialQueriesDiacriticsFallbacksAndSoftDeleteExclusion() = runBlocking {
        val db = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        var clockMs = 1_700_000_000_000L
        val customFoodRepo = RoomCustomFoodRepository(db, nowEpochMs = { ++clockMs })
        try {
            val colaId = customFoodRepo.createCustomFood(
                name = "Coca-Cola Zero",
                brand = "Coca-Cola",
                kcalPer100g = 0.0,
                proteinPer100g = 0.0,
                carbsPer100g = 0.0,
                fatPer100g = 0.0,
                isFavorite = true,
            )
            val obrienId = customFoodRepo.createCustomFood(
                name = "O'Brien's Beef Stew",
                brand = "O'Brien's",
                kcalPer100g = 110.0,
                proteinPer100g = 9.0,
                carbsPer100g = 8.0,
                fatPer100g = 4.5,
            )
            val snackId = customFoodRepo.createCustomFood(
                name = "10:00 Protein Bar",
                brand = "Morning",
                kcalPer100g = 360.0,
                proteinPer100g = 30.0,
                carbsPer100g = 35.0,
                fatPer100g = 10.0,
            )
            val quotedId = customFoodRepo.createCustomFood(
                name = "\"Quoted\" Oats",
                brand = "Home",
                kcalPer100g = 380.0,
                proteinPer100g = 13.0,
                carbsPer100g = 67.0,
                fatPer100g = 7.0,
            )
            val operatorId = customFoodRepo.createCustomFood(
                name = "AND OR NOT * Mix",
                brand = "Test",
                kcalPer100g = 250.0,
                proteinPer100g = 5.0,
                carbsPer100g = 40.0,
                fatPer100g = 7.0,
            )
            val phoId = customFoodRepo.createCustomFood(
                name = "Phở Bò",
                brand = "Saigon Kitchen",
                kcalPer100g = 85.0,
                proteinPer100g = 6.5,
                carbsPer100g = 10.0,
                fatPer100g = 2.0,
            )
            val cremeId = customFoodRepo.createCustomFood(
                name = "Crème Brûlée",
                brand = "Bistro",
                kcalPer100g = 290.0,
                proteinPer100g = 4.5,
                carbsPer100g = 26.0,
                fatPer100g = 18.5,
            )

            assertEquals(listOf(colaId), customFoodRepo.searchCustomFoods("Coca-Cola").map { it.id })
            assertEquals(listOf(obrienId), customFoodRepo.searchCustomFoods("O'Brien's").map { it.id })
            assertEquals(listOf(snackId), customFoodRepo.searchCustomFoods("10:00").map { it.id })
            assertEquals(listOf(quotedId), customFoodRepo.searchCustomFoods("\"quoted\"").map { it.id })
            assertEquals(listOf(operatorId), customFoodRepo.searchCustomFoods("AND OR NOT *").map { it.id })

            // Diacritic folding (unicode61 remove_diacritics 2)
            assertEquals(listOf(phoId), customFoodRepo.searchCustomFoods("pho bo").map { it.id })
            assertEquals(listOf(phoId), customFoodRepo.searchCustomFoods("Phở Bò").map { it.id })
            assertEquals(listOf(cremeId), customFoodRepo.searchCustomFoods("creme brulee").map { it.id })
            assertEquals(listOf(cremeId), customFoodRepo.searchCustomFoods("Crème Brûlée").map { it.id })

            // Blank and punctuation-only queries fall back to full active browse (favorite first)
            val blankResult = customFoodRepo.searchCustomFoods("   ")
            val punctResult = customFoodRepo.searchCustomFoods("---!@#")
            assertEquals(7, blankResult.size)
            assertEquals(colaId, blankResult.first().id)
            assertEquals(blankResult.map { it.id }, punctResult.map { it.id })

            // Soft-deleted custom foods are excluded from both FTS5 search and browse fallback
            customFoodRepo.softDeleteCustomFood(phoId)
            assertTrue(customFoodRepo.searchCustomFoods("pho bo").isEmpty())
            assertTrue(customFoodRepo.searchCustomFoods("").none { it.id == phoId })

            // FTS5 index integrity remains valid
            db.assertFtsIntegrityValid()
        } finally {
            db.close()
        }
    }

    @Test
    fun clearAllTables_succeedsWithoutFtsCorruptionAndDatabaseRemainsReusable() = runBlocking {
        val db = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        var clockMs = 1_700_000_000_000L
        val customFoodRepo = RoomCustomFoodRepository(db, nowEpochMs = { ++clockMs })
        val diaryRepo = RoomDiaryRepository(db, nowEpochMs = { ++clockMs })
        val goalRepo = RoomGoalRepository(db, nowEpochMs = { ++clockMs })
        try {
            val foodId = customFoodRepo.createCustomFood(
                name = "Chicken Breast",
                brand = "Fresh",
                kcalPer100g = 165.0,
                proteinPer100g = 31.0,
                carbsPer100g = 0.0,
                fatPer100g = 3.6,
            )
            diaryRepo.logCustomFood(LocalDate.of(2026, 3, 1), MealSlot.LUNCH, foodId, 150.0)
            goalRepo.saveGoalPlan(
                GoalPlan(
                    effectiveDateIso = "2026-03-01",
                    goalMode = GoalMode.TIMEFRAME_PLAN,
                    goalDirection = GoalDirection.LOSE,
                    kcalTarget = 2000,
                    proteinTargetG = 150,
                    carbsTargetG = 200,
                    fatTargetG = 60,
                    targetWeightChangeKg = 4.0,
                    timeframeWeeks = 8,
                )
            )

            // Must NOT throw SQLITE_CORRUPT_VTAB (267)
            db.clearAllTables()

            assertEquals(0L, db.querySingleLong("SELECT COUNT(*) FROM custom_foods"))
            assertEquals(0L, db.querySingleLong("SELECT COUNT(*) FROM custom_foods_fts"))
            assertEquals(0L, db.querySingleLong("SELECT COUNT(*) FROM food_logs"))
            assertEquals(0L, db.querySingleLong("SELECT COUNT(*) FROM food_log_custom_sources"))
            assertEquals(0L, db.querySingleLong("SELECT COUNT(*) FROM daily_goals"))
            assertEquals(0L, db.querySingleLong("SELECT COUNT(*) FROM daily_goal_timeframe_plans"))
            db.assertFtsIntegrityValid()

            // Verify database & FTS5 triggers are completely reusable after clearAllTables()
            val newId = customFoodRepo.createCustomFood(
                name = "Salmon Fillet",
                brand = "Wild",
                kcalPer100g = 208.0,
                proteinPer100g = 20.0,
                carbsPer100g = 0.0,
                fatPer100g = 13.0,
            )
            assertEquals(listOf(newId), customFoodRepo.searchCustomFoods("salmon").map { it.id })
            db.assertFtsIntegrityValid()
        } finally {
            db.close()
        }
    }

    @Test
    fun dailyGoals_effectiveDatedResolutionAndSubtypeTransitionCleanup() = runBlocking {
        val db = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        var clockMs = 1_700_000_000_000L
        val goalRepo = RoomGoalRepository(db, nowEpochMs = { ++clockMs })
        try {
            // 1. Save initial TIMEFRAME_PLAN LOSE effective 2026-01-01
            goalRepo.saveGoalPlan(
                GoalPlan(
                    effectiveDateIso = "2026-01-01",
                    goalMode = GoalMode.TIMEFRAME_PLAN,
                    goalDirection = GoalDirection.LOSE,
                    kcalTarget = 1900,
                    proteinTargetG = 145,
                    carbsTargetG = 195,
                    fatTargetG = 57,
                    targetWeightChangeKg = 5.0,
                    timeframeWeeks = 10,
                )
            )
            // 2. Save later TIMEFRAME_PLAN GAIN effective 2026-01-15
            goalRepo.saveGoalPlan(
                GoalPlan(
                    effectiveDateIso = "2026-01-15",
                    goalMode = GoalMode.TIMEFRAME_PLAN,
                    goalDirection = GoalDirection.GAIN,
                    kcalTarget = 2600,
                    proteinTargetG = 160,
                    carbsTargetG = 310,
                    fatTargetG = 78,
                    targetWeightChangeKg = 3.0,
                    timeframeWeeks = 12,
                )
            )

            // As-of-date resolution (date <= target ORDER BY date DESC LIMIT 1)
            assertNull(goalRepo.getActiveGoal("2025-12-31"))
            val onJan1 = goalRepo.getActiveGoal("2026-01-01")
            assertNotNull(onJan1)
            assertEquals("2026-01-01", onJan1!!.effectiveDateIso)
            assertEquals(1900, onJan1.kcalTarget)
            assertEquals(5.0, onJan1.targetWeightChangeKg!!, 1e-6)
            assertEquals(10, onJan1.timeframeWeeks)

            val onJan14 = goalRepo.getActiveGoal("2026-01-14")
            assertEquals("2026-01-01", onJan14?.effectiveDateIso)

            val onFeb1 = goalRepo.getActiveGoal("2026-02-01")
            assertEquals("2026-01-15", onFeb1?.effectiveDateIso)
            assertEquals(2600, onFeb1?.kcalTarget)

            // Transition 1: overwrite 2026-01-01 (TIMEFRAME_PLAN, LOSE) -> (MANUAL, MAINTAIN)
            goalRepo.saveGoalPlan(
                GoalPlan(
                    effectiveDateIso = "2026-01-01",
                    goalMode = GoalMode.MANUAL,
                    goalDirection = GoalDirection.MAINTAIN,
                    kcalTarget = 2200,
                    proteinTargetG = 165,
                    carbsTargetG = 220,
                    fatTargetG = 73,
                    targetWeightChangeKg = null,
                    timeframeWeeks = null,
                )
            )
            assertEquals(
                0L,
                db.querySingleLong(
                    "SELECT COUNT(*) FROM daily_goal_timeframe_plans WHERE effective_date_iso = '2026-01-01'"
                ),
            )
            val updatedJan10 = goalRepo.getActiveGoal("2026-01-10")
            assertEquals(GoalMode.MANUAL, updatedJan10?.goalMode)
            assertEquals(2200, updatedJan10?.kcalTarget)
            assertNull(updatedJan10?.targetWeightChangeKg)
            assertNull(updatedJan10?.timeframeWeeks)
            assertEquals(0L, db.countGoalSubtypeViolations())

            // Transition 2: overwrite 2026-01-15 (TIMEFRAME_PLAN, GAIN) -> (TIMEFRAME_PLAN, MAINTAIN)
            goalRepo.saveGoalPlan(
                GoalPlan(
                    effectiveDateIso = "2026-01-15",
                    goalMode = GoalMode.TIMEFRAME_PLAN,
                    goalDirection = GoalDirection.MAINTAIN,
                    kcalTarget = 2350,
                    proteinTargetG = 150,
                    carbsTargetG = 280,
                    fatTargetG = 70,
                    targetWeightChangeKg = null,
                    timeframeWeeks = null,
                )
            )
            assertEquals(
                0L,
                db.querySingleLong(
                    "SELECT COUNT(*) FROM daily_goal_timeframe_plans WHERE effective_date_iso = '2026-01-15'"
                ),
            )
            val updatedJan15 = goalRepo.getActiveGoal("2026-01-15")
            assertEquals(GoalDirection.MAINTAIN, updatedJan15?.goalDirection)
            assertEquals(2350, updatedJan15?.kcalTarget)
            assertNull(updatedJan15?.targetWeightChangeKg)
            assertNull(updatedJan15?.timeframeWeeks)
            assertEquals(0L, db.countGoalSubtypeViolations())
        } finally {
            db.close()
        }
    }

    @Test
    fun goalDao_upsertGoal_updatesInPlaceWithoutCascadeDeletingTimeframePlan() = runBlocking {
        val db = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        val goalDao = db.goalDao()
        val dateIso = "2026-05-01"
        try {
            goalDao.upsertGoal(
                effectiveDateIso = dateIso,
                goalMode = GoalMode.TIMEFRAME_PLAN.name,
                goalDirection = GoalDirection.LOSE.name,
                kcalTarget = 1900,
                proteinTargetG = 140,
                carbsTargetG = 190,
                fatTargetG = 60,
                updatedAt = 1_000L,
            )
            goalDao.upsertTimeframePlan(
                effectiveDateIso = dateIso,
                targetWeightChangeKg = 4.5,
                timeframeWeeks = 9,
            )

            // Updating daily_goals in place must NOT fire ON DELETE CASCADE on daily_goal_timeframe_plans
            goalDao.upsertGoal(
                effectiveDateIso = dateIso,
                goalMode = GoalMode.TIMEFRAME_PLAN.name,
                goalDirection = GoalDirection.LOSE.name,
                kcalTarget = 1850,
                proteinTargetG = 145,
                carbsTargetG = 180,
                fatTargetG = 58,
                updatedAt = 2_000L,
            )
            assertEquals(
                1L,
                db.querySingleLong(
                    "SELECT COUNT(*) FROM daily_goal_timeframe_plans WHERE effective_date_iso = '$dateIso'"
                ),
            )
            val afterGoalUpdate = goalDao.observeActiveGoal(dateIso).first()
            assertNotNull(afterGoalUpdate)
            assertEquals(1850, afterGoalUpdate!!.kcalTarget)
            assertEquals(2_000L, afterGoalUpdate.updatedAt)
            assertEquals(4.5, afterGoalUpdate.targetWeightChangeKg!!, 1e-9)
            assertEquals(9, afterGoalUpdate.timeframeWeeks)

            // Updating timeframe plan in place preserves daily_goals and updates plan fields
            goalDao.upsertTimeframePlan(
                effectiveDateIso = dateIso,
                targetWeightChangeKg = 6.0,
                timeframeWeeks = 12,
            )
            val afterPlanUpdate = goalDao.getActiveGoal(dateIso)
            assertNotNull(afterPlanUpdate)
            assertEquals(1850, afterPlanUpdate!!.kcalTarget)
            assertEquals(6.0, afterPlanUpdate.targetWeightChangeKg!!, 1e-9)
            assertEquals(12, afterPlanUpdate.timeframeWeeks)
            assertEquals(0L, db.countForeignKeyViolations())
            assertEquals(0L, db.countGoalSubtypeViolations())
        } finally {
            db.close()
        }
    }

    @Test
    fun weightDao_directUpsert_insertsUpdatesAndResurrectsSoftDeletedRow() = runBlocking {
        val db = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        val weightDao = db.weightDao()
        val dateIso = "2026-05-10"
        try {
            // Insert
            weightDao.upsertWeight(dateIso = dateIso, weightKg = 78.4, updatedAt = 1_000L)
            val inserted = weightDao.getLatestWeightAsOf(dateIso)
            assertNotNull(inserted)
            assertEquals(78.4, inserted!!.weightKg, 1e-9)
            assertEquals(1_000L, inserted.updatedAt)
            assertNull(inserted.deletedAt)

            // Update active row in place
            weightDao.upsertWeight(dateIso = dateIso, weightKg = 77.9, updatedAt = 2_000L)
            assertEquals(1L, db.querySingleLong("SELECT COUNT(*) FROM weight_logs"))
            val updated = weightDao.getLatestWeightAsOf(dateIso)
            assertNotNull(updated)
            assertEquals(77.9, updated!!.weightKg, 1e-9)
            assertEquals(2_000L, updated.updatedAt)
            assertNull(updated.deletedAt)

            // Soft-delete then resurrect via direct upsertWeight
            assertEquals(1, weightDao.softDelete(dateIso = dateIso, deletedAt = 3_000L))
            assertNull(weightDao.getLatestWeightAsOf(dateIso))

            weightDao.upsertWeight(dateIso = dateIso, weightKg = 77.2, updatedAt = 4_000L)
            assertEquals(1L, db.querySingleLong("SELECT COUNT(*) FROM weight_logs"))
            val resurrected = weightDao.getLatestWeightAsOf(dateIso)
            assertNotNull(resurrected)
            assertEquals(77.2, resurrected!!.weightKg, 1e-9)
            assertEquals(4_000L, resurrected.updatedAt)
            assertNull(resurrected.deletedAt)
        } finally {
            db.close()
        }
    }

    @Test
    fun snapshotImmunity_foodLogRemainsUnchangedAcrossEditSoftDeleteAndHardDelete() = runBlocking {
        val db = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        var clockMs = 1_700_000_000_000L
        val customFoodRepo = RoomCustomFoodRepository(db, nowEpochMs = { ++clockMs })
        val diaryRepo = RoomDiaryRepository(db, nowEpochMs = { ++clockMs })
        val logDate = LocalDate.of(2026, 4, 10)
        val dateIso = logDate.toString()
        try {
            val customFoodId = customFoodRepo.createCustomFood(
                name = "Greek Yogurt 0%",
                brand = "Fage",
                kcalPer100g = 59.0,
                proteinPer100g = 10.3,
                carbsPer100g = 3.6,
                fatPer100g = 0.0,
                defaultServingLabel = "170g cup",
                defaultServingGrams = 170.0,
            )

            val logId = diaryRepo.logCustomFood(
                date = logDate,
                mealSlot = MealSlot.BREAKFAST,
                customFoodId = customFoodId,
                grams = 250.0,
                notes = "With berries",
            )

            fun assertSnapshotIntact(expectedCustomFoodIdLink: Long?) = runBlocking {
                val logs = diaryRepo.observeLogsForDate(dateIso).first()
                assertEquals(1, logs.size)
                val entry = logs.single()
                assertEquals(logId, entry.id)
                assertEquals("Greek Yogurt 0%", entry.foodName)
                assertEquals(250.0, entry.grams, 1e-9)
                assertEquals(147.5, entry.kcal, 1e-9)
                assertEquals(25.75, entry.proteinG, 1e-9)
                assertEquals(9.0, entry.carbsG, 1e-9)
                assertEquals(0.0, entry.fatG, 1e-9)
                assertEquals(AiSource.MANUAL, entry.aiSource)
                assertEquals("With berries", entry.notes)
                assertEquals(expectedCustomFoodIdLink, entry.customFoodId)
                assertNull(entry.catalogFoodId)
                assertEquals(0L, db.countFoodLogProvenanceViolations())
            }

            // Baseline after logging
            assertSnapshotIntact(expectedCustomFoodIdLink = customFoodId)
            assertEquals(1L, db.querySingleLong("SELECT COUNT(*) FROM food_log_custom_sources"))

            // Step 1: Edit the CustomFood (new name + doubled macros)
            customFoodRepo.updateCustomFood(
                id = customFoodId,
                name = "Double Chocolate Cake",
                brand = "Bakery",
                kcalPer100g = 450.0,
                proteinPer100g = 6.0,
                carbsPer100g = 56.0,
                fatPer100g = 22.0,
                defaultServingLabel = "1 slice",
                defaultServingGrams = 120.0,
            )
            assertSnapshotIntact(expectedCustomFoodIdLink = customFoodId)
            assertEquals(1L, db.querySingleLong("SELECT COUNT(*) FROM food_log_custom_sources"))

            // Step 2: Soft-delete the CustomFood
            customFoodRepo.softDeleteCustomFood(customFoodId)
            assertSnapshotIntact(expectedCustomFoodIdLink = customFoodId)
            assertEquals(1L, db.querySingleLong("SELECT COUNT(*) FROM food_log_custom_sources"))

            // Step 3: Hard-delete the CustomFood -> link row cascades out, food_logs row stays immutable
            customFoodRepo.hardDeleteCustomFood(customFoodId)
            assertSnapshotIntact(expectedCustomFoodIdLink = null)
            assertEquals(0L, db.querySingleLong("SELECT COUNT(*) FROM food_log_custom_sources"))
            assertEquals(1L, db.querySingleLong("SELECT COUNT(*) FROM food_logs WHERE id = $logId"))
            assertEquals(0L, db.countForeignKeyViolations())

            // Soft-delete + undo on food_logs still preserves snapshot and daily summary
            diaryRepo.softDeleteLog(logId)
            assertEquals(0, diaryRepo.observeLogsForDate(dateIso).first().size)
            assertEquals(0.0, diaryRepo.observeDailySummary(dateIso).first().totalKcal, 1e-9)

            diaryRepo.undoSoftDeleteLog(logId)
            assertSnapshotIntact(expectedCustomFoodIdLink = null)
            assertEquals(147.5, diaryRepo.observeDailySummary(dateIso).first().totalKcal, 1e-9)
        } finally {
            db.close()
        }
    }

    @Test
    fun milestone4SchemaAndIntegrityCheckRank1_verifiesFullInventoryPragmasAndInvariants() = runBlocking {
        val db = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        var clockMs = 1_700_000_000_000L
        val customFoodRepo = RoomCustomFoodRepository(db, nowEpochMs = { ++clockMs })
        val diaryRepo = RoomDiaryRepository(db, nowEpochMs = { ++clockMs })
        val goalRepo = RoomGoalRepository(db, nowEpochMs = { ++clockMs })
        try {
            db.assertConnectionPragmas(expectedJournalMode = null)

            // Verify 9 base tables + custom_foods_fts + 4 triggers + 4 FKs + 6 secondary indexes
            val baseTables = setOf(
                "custom_foods",
                "catalog_favorites",
                "food_logs",
                "food_log_catalog_sources",
                "food_log_custom_sources",
                "daily_goals",
                "daily_goal_timeframe_plans",
                "weight_logs",
                "ai_usage_logs",
            )
            val allTables = db.queryTextSet(
                "SELECT name FROM sqlite_master WHERE type = 'table'",
            )
            assertTrue(allTables.containsAll(baseTables + "custom_foods_fts"))
            assertEquals(
                4,
                db.queryTextSet("SELECT name FROM sqlite_master WHERE type = 'trigger'").size,
            )
            assertEquals(
                6,
                db.queryTextSet(
                    "SELECT name FROM sqlite_master WHERE type = 'index' AND name NOT LIKE 'sqlite_autoindex_%'",
                ).size,
            )

            // Populate custom food, catalog/custom/AI food logs, and timeframe goal
            val customId = customFoodRepo.createCustomFood(
                name = "Quinoa Bowl",
                brand = "Homemade",
                kcalPer100g = 120.0,
                proteinPer100g = 4.4,
                carbsPer100g = 21.3,
                fatPer100g = 1.9,
            )
            diaryRepo.logCustomFood(LocalDate.of(2026, 12, 28), MealSlot.LUNCH, customId, 200.0)
            diaryRepo.logQuickAdd(LocalDate.of(2026, 12, 28), MealSlot.SNACKS, "Espresso", 5.0, 0.2, 0.8, 0.0)
            goalRepo.saveGoalPlan(
                GoalPlan(
                    effectiveDateIso = "2026-12-28",
                    goalMode = GoalMode.TIMEFRAME_PLAN,
                    goalDirection = GoalDirection.LOSE,
                    kcalTarget = 1900,
                    proteinTargetG = 145,
                    carbsTargetG = 190,
                    fatTargetG = 60,
                    targetWeightChangeKg = 4.0,
                    timeframeWeeks = 8,
                ),
            )

            assertEquals(0L, db.countFoodLogProvenanceViolations())
            assertEquals(0L, db.countGoalSubtypeViolations())
            assertEquals(0L, db.countForeignKeyViolations())

            // Verify FTS5 'integrity-check' with rank = 1 passes on writable connection
            db.assertFtsIntegrityValid()
        } finally {
            db.close()
        }
    }

    private suspend fun UserDatabase.assertConnectionPragmas(expectedJournalMode: String?) {
        useReaderConnection { conn ->
            val busyTimeout = conn.singleLong("PRAGMA busy_timeout;")
            val foreignKeys = conn.singleLong("PRAGMA foreign_keys;")
            assertTrue("Reader busy_timeout=$busyTimeout < 5000", busyTimeout >= 5000L)
            assertEquals(1L, foreignKeys)
            if (expectedJournalMode != null) {
                assertEquals(expectedJournalMode, conn.singleText("PRAGMA journal_mode;").lowercase())
            }
        }
        useWriterConnection { conn ->
            val busyTimeout = conn.singleLong("PRAGMA busy_timeout;")
            val foreignKeys = conn.singleLong("PRAGMA foreign_keys;")
            assertTrue("Writer busy_timeout=$busyTimeout < 5000", busyTimeout >= 5000L)
            assertEquals(1L, foreignKeys)
        }
    }

    private suspend fun UserDatabase.assertFtsIntegrityValid() {
        useWriterConnection { conn ->
            conn.usePrepared("INSERT INTO `custom_foods_fts`(`custom_foods_fts`, rank) VALUES('integrity-check', 1)") { stmt ->
                stmt.step()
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

    private suspend fun UserDatabase.countGoalSubtypeViolations(): Long {
        val sql = """
            SELECT COUNT(*) FROM (
                SELECT g.effective_date_iso
                FROM daily_goals g
                LEFT JOIN daily_goal_timeframe_plans p ON p.effective_date_iso = g.effective_date_iso
                WHERE (
                    (
                        g.goal_mode = 'TIMEFRAME_PLAN'
                        AND g.goal_direction IN ('LOSE', 'GAIN')
                        AND p.effective_date_iso IS NOT NULL
                        AND typeof(p.target_weight_change_kg) IN ('integer', 'real')
                        AND p.target_weight_change_kg != 9e999
                        AND p.target_weight_change_kg != -9e999
                        AND p.target_weight_change_kg > 0.0
                        AND p.target_weight_change_kg <= 1e9
                        AND typeof(p.timeframe_weeks) = 'integer'
                        AND p.timeframe_weeks >= 1
                    )
                    OR (g.goal_mode = 'TIMEFRAME_PLAN' AND g.goal_direction = 'MAINTAIN' AND p.effective_date_iso IS NULL)
                    OR (g.goal_mode = 'MANUAL' AND g.goal_direction IN ('LOSE', 'MAINTAIN', 'GAIN') AND p.effective_date_iso IS NULL)
                ) IS NOT 1
            )
        """.trimIndent()
        return querySingleLong(sql)
    }

    private suspend fun UserDatabase.querySingleLong(sql: String): Long {
        return useReaderConnection { it.singleLong(sql) }
    }

    private suspend fun UserDatabase.querySingleText(sql: String): String {
        return useReaderConnection { it.singleText(sql) }
    }

    private suspend fun UserDatabase.queryTextSet(sql: String): Set<String> {
        return useReaderConnection { conn ->
            conn.usePrepared(sql) { stmt ->
                buildSet {
                    while (stmt.step()) add(stmt.getText(0))
                }
            }
        }
    }

    private suspend fun PooledConnection.singleLong(sql: String): Long {
        return usePrepared(sql) { stmt ->
            assertTrue("Expected row for SQL: $sql", stmt.step())
            stmt.getLong(0)
        }
    }

    private suspend fun PooledConnection.singleText(sql: String): String {
        return usePrepared(sql) { stmt ->
            assertTrue("Expected row for SQL: $sql", stmt.step())
            stmt.getText(0)
        }
    }

    private data class ForeignKeySpec(
        val childTable: String,
        val parentTable: String,
        val fromCol: String,
        val toCol: String,
        val onUpdate: String,
        val onDelete: String,
    )
}
