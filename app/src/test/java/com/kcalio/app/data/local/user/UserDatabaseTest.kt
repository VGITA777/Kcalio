package com.kcalio.app.data.local.user

import androidx.room3.useReaderConnection
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.SQLiteStatement
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import com.kcalio.app.data.local.Fts5QuerySanitizer
import com.kcalio.app.data.local.TestCatalogAndUserDbFixtures
import com.kcalio.app.data.local.assertConnectionPragmas
import com.kcalio.app.data.local.assertFtsIntegrityValid
import com.kcalio.app.data.local.countFoodLogProvenanceViolations
import com.kcalio.app.data.local.countForeignKeyViolations
import com.kcalio.app.data.local.countGoalSubtypeViolations
import com.kcalio.app.data.local.querySingleLong
import com.kcalio.app.data.local.querySingleText
import com.kcalio.app.data.local.queryTextSet
import com.kcalio.app.data.repository.RoomCustomFoodRepository
import com.kcalio.app.data.repository.RoomDiaryRepository
import com.kcalio.app.data.repository.RoomGoalRepository
import com.kcalio.app.domain.model.AiSource
import com.kcalio.app.domain.model.FoodPortion
import com.kcalio.app.domain.model.GoalDirection
import com.kcalio.app.domain.model.GoalMode
import com.kcalio.app.domain.model.GoalPlan
import com.kcalio.app.domain.model.MealSlot
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.text.Normalizer
import java.time.LocalDate
import kotlin.time.Duration.Companion.seconds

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
                assertEquals(BusyTimeoutSQLiteDriver.DEFAULT_BUSY_TIMEOUT_MS, busyTimeout)
                assertEquals(5000L, busyTimeout)
                assertEquals(1L, foreignKeys)
            }
        } finally {
            conn1.close()
            conn2.close()
        }
    }

    @Test
    fun busyTimeoutDriver_rejectsNegativeTimeout_andClosesConnectionOnPragmaOrTransactionFailure() {
        listOf(-1L, Long.MIN_VALUE).forEach { badTimeout ->
            try {
                BusyTimeoutSQLiteDriver(BundledSQLiteDriver(), busyTimeoutMs = badTimeout)
                fail("Expected IllegalArgumentException for busyTimeoutMs=$badTimeout")
            } catch (_: IllegalArgumentException) {
                // expected
            }
        }

        val dbFile = File(tempFolder.newFolder(), "driver_failure.db")

        // 1. PRAGMA failure closes the opened connection and rethrows original exception
        val pragmaFailSpy = SpySQLiteDriver(
            delegate = BundledSQLiteDriver(),
            failOnPragmaPrepare = true,
        )
        try {
            BusyTimeoutSQLiteDriver(pragmaFailSpy).open(dbFile.absolutePath)
            fail("Expected simulated PRAGMA failure")
        } catch (e: IllegalStateException) {
            assertTrue(e.message.orEmpty().contains("Simulated PRAGMA failure"))
        }
        assertNotNull(pragmaFailSpy.lastConnection)
        assertTrue("Expected connection to be closed on PRAGMA failure", pragmaFailSpy.lastConnection!!.closed)

        // 2. Connection already inside transaction is rejected and closed
        val txSpy = SpySQLiteDriver(
            delegate = BundledSQLiteDriver(),
            reportInTransaction = true,
        )
        try {
            BusyTimeoutSQLiteDriver(txSpy).open(dbFile.absolutePath)
            fail("Expected IllegalStateException when connection opens inside a transaction")
        } catch (e: IllegalStateException) {
            assertTrue(e.message.orEmpty().contains("transaction"))
        }
        assertNotNull(txSpy.lastConnection)
        assertTrue("Expected connection to be closed when opened in transaction", txSpy.lastConnection!!.closed)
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
                "SELECT name FROM sqlite_master WHERE type = 'table' ORDER BY name",
            )
            val expectedBaseTables = setOf(
                "custom_foods",
                "custom_food_portions",
                "catalog_favorites",
                "food_logs",
                "food_log_catalog_sources",
                "food_log_custom_sources",
                "food_log_portions",
                "daily_goals",
                "daily_goal_timeframe_plans",
                "weight_logs",
                "ai_usage_logs",
                "barcode_products",
                "barcode_product_portions",
                "barcode_custom_food_links",
            )
            expectedBaseTables.forEach { table ->
                assertTrue("Missing base table '$table' in $tables", table in tables)
            }
            assertTrue("Missing FTS5 table custom_foods_fts", "custom_foods_fts" in tables)
            assertEquals(3L, db.querySingleLong("PRAGMA user_version;"))

            val triggers = db.queryTextSet(
                "SELECT name FROM sqlite_master WHERE type = 'trigger' ORDER BY name",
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
                "SELECT name FROM sqlite_master WHERE type = 'index' AND name NOT LIKE 'sqlite_autoindex_%'",
            )
            assertEquals(
                setOf(
                    "idx_custom_foods_active_favorite",
                    "idx_custom_food_portions_food_sort",
                    "idx_food_logs_active_date",
                    "idx_food_log_catalog_sources_food_id",
                    "idx_food_log_custom_sources_food_id",
                    "idx_weight_logs_active_date",
                    "idx_ai_usage_engine_time",
                    "idx_barcode_products_last_scanned",
                    "idx_barcode_product_portions_barcode_sort",
                    "idx_barcode_custom_food_links_food_id",
                ),
                indexes,
            )

            // Verify idx_custom_food_portions_food_sort and idx_barcode_product_portions_barcode_sort are unique
            val portionsIndexUnique = db.useReaderConnection { conn ->
                conn.usePrepared("PRAGMA index_list('custom_food_portions')") { stmt ->
                    var found = false
                    while (stmt.step()) {
                        if (stmt.getText(1) == "idx_custom_food_portions_food_sort") {
                            assertEquals(1L, stmt.getLong(2))
                            found = true
                        }
                    }
                    found
                }
            }
            assertTrue("Expected unique idx_custom_food_portions_food_sort", portionsIndexUnique)

            val barcodePortionsIndexUnique = db.useReaderConnection { conn ->
                conn.usePrepared("PRAGMA index_list('barcode_product_portions')") { stmt ->
                    var found = false
                    while (stmt.step()) {
                        if (stmt.getText(1) == "idx_barcode_product_portions_barcode_sort") {
                            assertEquals(1L, stmt.getLong(2))
                            found = true
                        }
                    }
                    found
                }
            }
            assertTrue("Expected unique idx_barcode_product_portions_barcode_sort", barcodePortionsIndexUnique)

            // Verify idx_barcode_products_last_scanned sort order (DESC, ASC)
            val barcodeScannedCols = db.useReaderConnection { conn ->
                conn.usePrepared("PRAGMA index_xinfo('idx_barcode_products_last_scanned')") { stmt ->
                    buildList {
                        while (stmt.step()) {
                            val keyCol = stmt.getLong(5)
                            if (keyCol == 1L) {
                                add(stmt.getText(2) to stmt.getLong(3))
                            }
                        }
                    }
                }
            }
            assertEquals(
                listOf("last_scanned_at" to 1L, "barcode" to 0L),
                barcodeScannedCols,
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

            // Verify all 9 CASCADE foreign keys
            val allForeignKeys = buildList {
                listOf(
                    "custom_food_portions",
                    "food_log_catalog_sources",
                    "food_log_custom_sources",
                    "food_log_portions",
                    "daily_goal_timeframe_plans",
                    "barcode_product_portions",
                    "barcode_custom_food_links",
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
                                    ),
                                )
                            }
                        }
                    }
                }
            }
            assertEquals(
                setOf(
                    ForeignKeySpec("custom_food_portions", "custom_foods", "custom_food_id", "id", "NO ACTION", "CASCADE"),
                    ForeignKeySpec("food_log_catalog_sources", "food_logs", "food_log_id", "id", "NO ACTION", "CASCADE"),
                    ForeignKeySpec("food_log_custom_sources", "food_logs", "food_log_id", "id", "NO ACTION", "CASCADE"),
                    ForeignKeySpec("food_log_custom_sources", "custom_foods", "custom_food_id", "id", "NO ACTION", "CASCADE"),
                    ForeignKeySpec("food_log_portions", "food_logs", "food_log_id", "id", "NO ACTION", "CASCADE"),
                    ForeignKeySpec("daily_goal_timeframe_plans", "daily_goals", "effective_date_iso", "effective_date_iso", "NO ACTION", "CASCADE"),
                    ForeignKeySpec("barcode_product_portions", "barcode_products", "barcode", "barcode", "NO ACTION", "CASCADE"),
                    ForeignKeySpec("barcode_custom_food_links", "barcode_products", "barcode", "barcode", "NO ACTION", "CASCADE"),
                    ForeignKeySpec("barcode_custom_food_links", "custom_foods", "custom_food_id", "id", "NO ACTION", "CASCADE"),
                ),
                allForeignKeys.toSet(),
            )

            // Verify FTS5 DDL options match Room 3.0.3 / database-schema.md verbatim backtick syntax
            val ftsCreateSql = db.querySingleText(
                "SELECT sql FROM sqlite_master WHERE type = 'table' AND name = 'custom_foods_fts'",
            )
            assertTrue(ftsCreateSql.contains("tokenize=`unicode61 remove_diacritics 2`"))
            assertTrue(ftsCreateSql.contains("content=`custom_foods`"))
            assertTrue(ftsCreateSql.contains("content_rowid=`id`"))

            // Verify room_master_table identity hash matches exported schema UserDatabase/3.json (fail explicitly if unreachable)
            val runtimeIdentityHash = db.querySingleText(
                "SELECT identity_hash FROM room_master_table WHERE id = 42",
            )
            val schemaFile = TestCatalogAndUserDbFixtures.resolveUserSchemaFile(version = 3)
            val schemaIdentityHash = schemaJson.parseToJsonElement(schemaFile.readText())
                .jsonObject["database"]!!
                .jsonObject["identityHash"]!!
                .jsonPrimitive.content
            assertEquals(
                "Runtime identity hash mismatch vs ${schemaFile.path}",
                schemaIdentityHash,
                runtimeIdentityHash,
            )
            assertEquals(UserDatabaseHolder.USER_DB_IDENTITY_HASH, runtimeIdentityHash)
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
        assertEquals(
            "\"OR\"* \"AND\"* \"foo\"* \"bar\"*",
            Fts5QuerySanitizer.sanitize("(OR) AND * \"foo:bar\""),
        )

        val nfdPho = Normalizer.normalize("Phở Bò", Normalizer.Form.NFD)
        val nfcPho = Normalizer.normalize("Phở Bò", Normalizer.Form.NFC)
        assertEquals(Fts5QuerySanitizer.sanitize(nfcPho), Fts5QuerySanitizer.sanitize(nfdPho))
        assertEquals("\"Phở\"* \"Bò\"*", Fts5QuerySanitizer.sanitize(nfdPho))
        assertEquals("\"Crème\"* \"Brûlée\"*", Fts5QuerySanitizer.sanitize("Crème Brûlée"))
    }

    @Test
    fun fts5Search_handlesAdversarialQueriesDiacriticsBm25WeightingAndSoftDeleteExclusion() = runBlocking {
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
            // bm25(custom_foods_fts, 10.0, 1.0) name-over-brand ordering
            val brandOnlyMatchaId = customFoodRepo.createCustomFood(
                name = "Green Tea Powder",
                brand = "Matcha",
                kcalPer100g = 300.0,
                proteinPer100g = 20.0,
                carbsPer100g = 40.0,
                fatPer100g = 5.0,
            )
            val nameMatchaId = customFoodRepo.createCustomFood(
                name = "Matcha Latte",
                brand = "Cafe",
                kcalPer100g = 60.0,
                proteinPer100g = 3.0,
                carbsPer100g = 8.0,
                fatPer100g = 2.0,
            )

            assertEquals(listOf(colaId), customFoodRepo.searchCustomFoods("Coca-Cola").map { it.id })
            assertEquals(listOf(obrienId), customFoodRepo.searchCustomFoods("O'Brien's").map { it.id })
            assertEquals(listOf(snackId), customFoodRepo.searchCustomFoods("10:00").map { it.id })
            assertEquals(listOf(quotedId), customFoodRepo.searchCustomFoods("\"quoted\"").map { it.id })
            assertEquals(listOf(operatorId), customFoodRepo.searchCustomFoods("AND OR NOT *").map { it.id })
            assertEquals(listOf(nameMatchaId, brandOnlyMatchaId), customFoodRepo.searchCustomFoods("Matcha").map { it.id })

            // Diacritic folding (unicode61 remove_diacritics 2) & NFD input
            assertEquals(listOf(phoId), customFoodRepo.searchCustomFoods("pho bo").map { it.id })
            assertEquals(listOf(phoId), customFoodRepo.searchCustomFoods("Phở Bò").map { it.id })
            assertEquals(listOf(cremeId), customFoodRepo.searchCustomFoods("creme brulee").map { it.id })
            assertEquals(listOf(cremeId), customFoodRepo.searchCustomFoods("Crème Brûlée").map { it.id })
            val nfdCreme = Normalizer.normalize("Crème Brûlée", Normalizer.Form.NFD)
            assertEquals(listOf(cremeId), customFoodRepo.searchCustomFoods(nfdCreme).map { it.id })

            // Blank and punctuation-only queries fall back to full active browse (favorite first)
            val blankResult = customFoodRepo.searchCustomFoods("   ")
            val punctResult = customFoodRepo.searchCustomFoods("---!@#")
            assertEquals(9, blankResult.size)
            assertEquals(colaId, blankResult.first().id)
            assertEquals(blankResult.map { it.id }, punctResult.map { it.id })
            assertTrue(customFoodRepo.searchCustomFoods("'; DROP TABLE custom_foods; --").isEmpty())
            assertEquals(9L, db.querySingleLong("SELECT COUNT(*) FROM custom_foods"))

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
                ),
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
                ),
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
                ),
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
                ),
            )
            assertEquals(
                0L,
                db.querySingleLong(
                    "SELECT COUNT(*) FROM daily_goal_timeframe_plans WHERE effective_date_iso = '2026-01-01'",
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
                ),
            )
            assertEquals(
                0L,
                db.querySingleLong(
                    "SELECT COUNT(*) FROM daily_goal_timeframe_plans WHERE effective_date_iso = '2026-01-15'",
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
                    "SELECT COUNT(*) FROM daily_goal_timeframe_plans WHERE effective_date_iso = '$dateIso'",
                ),
            )
            val afterGoalUpdate = withTimeout(5.seconds) { goalDao.observeActiveGoal(dateIso).first() }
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
    fun snapshotImmunity_foodLogRemainsUnchangedAcrossEditSoftDeleteHardDeleteAndRecreateSameName() = runBlocking {
        val db = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        var clockMs = 1_700_000_000_000L
        val customFoodRepo = RoomCustomFoodRepository(db, nowEpochMs = { ++clockMs })
        val diaryRepo = RoomDiaryRepository(db, nowEpochMs = { ++clockMs })
        val logDate1 = LocalDate.of(2026, 4, 10)
        val dateIso1 = logDate1.toString()
        val logDate2 = LocalDate.of(2026, 4, 11)
        val dateIso2 = logDate2.toString()
        try {
            val customFoodId = customFoodRepo.createCustomFood(
                name = "Greek Yogurt 0%",
                brand = "Fage",
                kcalPer100g = 59.0,
                proteinPer100g = 10.3,
                carbsPer100g = 3.6,
                fatPer100g = 0.0,
                portions = listOf(
                    FoodPortion(unitLabel = "cup", gramsPerUnit = 170.0, defaultQuantity = 1.0, sortOrder = 0),
                    FoodPortion(unitLabel = "tbsp", gramsPerUnit = 15.0, defaultQuantity = 1.0, sortOrder = 1),
                ),
            )

            val logId1 = diaryRepo.logCustomFood(
                date = logDate1,
                mealSlot = MealSlot.BREAKFAST,
                customFoodId = customFoodId,
                grams = 250.0,
                notes = "With berries",
                portionQuantity = 1.5,
                portionUnit = "cups",
            )
            val logId2 = diaryRepo.logCustomFood(
                date = logDate2,
                mealSlot = MealSlot.SNACKS,
                customFoodId = customFoodId,
                grams = 100.0,
                notes = "Afternoon snack",
                portionQuantity = 1.0,
                portionUnit = "cup",
            )

            suspend fun assertSnapshotsIntact(expectedCustomFoodIdLink: Long?) {
                val entry1 = withTimeout(5.seconds) { diaryRepo.observeLogsForDate(dateIso1).first() }.single()
                assertEquals(logId1, entry1.id)
                assertEquals("Greek Yogurt 0%", entry1.foodName)
                assertEquals(250.0, entry1.grams, 1e-9)
                assertEquals(147.5, entry1.kcal, 1e-9)
                assertEquals(25.75, entry1.proteinG, 1e-9)
                assertEquals(9.0, entry1.carbsG, 1e-9)
                assertEquals(0.0, entry1.fatG, 1e-9)
                assertEquals(AiSource.MANUAL, entry1.aiSource)
                assertEquals("With berries", entry1.notes)
                assertEquals(expectedCustomFoodIdLink, entry1.customFoodId)
                assertNull(entry1.catalogFoodId)
                assertEquals(1.5, entry1.portionQuantity!!, 1e-9)
                assertEquals("cup", entry1.portionUnit)

                val entry2 = withTimeout(5.seconds) { diaryRepo.observeLogsForDate(dateIso2).first() }.single()
                assertEquals(logId2, entry2.id)
                assertEquals("Greek Yogurt 0%", entry2.foodName)
                assertEquals(100.0, entry2.grams, 1e-9)
                assertEquals(59.0, entry2.kcal, 1e-9)
                assertEquals(10.3, entry2.proteinG, 1e-9)
                assertEquals(3.6, entry2.carbsG, 1e-9)
                assertEquals(0.0, entry2.fatG, 1e-9)
                assertEquals(AiSource.MANUAL, entry2.aiSource)
                assertEquals("Afternoon snack", entry2.notes)
                assertEquals(expectedCustomFoodIdLink, entry2.customFoodId)
                assertNull(entry2.catalogFoodId)
                assertEquals(1.0, entry2.portionQuantity!!, 1e-9)
                assertEquals("cup", entry2.portionUnit)

                assertEquals(0L, db.countFoodLogProvenanceViolations())
            }

            // Baseline after logging
            assertSnapshotsIntact(expectedCustomFoodIdLink = customFoodId)
            assertEquals(2L, db.querySingleLong("SELECT COUNT(*) FROM food_log_custom_sources"))
            assertEquals(2L, db.querySingleLong("SELECT COUNT(*) FROM food_log_portions"))
            assertEquals(2L, db.querySingleLong("SELECT COUNT(*) FROM custom_food_portions"))

            // Step 1: Edit the CustomFood (new name + doubled macros + replaced portions)
            customFoodRepo.updateCustomFood(
                id = customFoodId,
                name = "Double Chocolate Cake",
                brand = "Bakery",
                kcalPer100g = 450.0,
                proteinPer100g = 6.0,
                carbsPer100g = 56.0,
                fatPer100g = 22.0,
                portions = listOf(
                    FoodPortion(unitLabel = "slice", gramsPerUnit = 120.0, defaultQuantity = 1.0, sortOrder = 0),
                ),
            )
            assertSnapshotsIntact(expectedCustomFoodIdLink = customFoodId)
            assertEquals(2L, db.querySingleLong("SELECT COUNT(*) FROM food_log_custom_sources"))
            assertEquals(1L, db.querySingleLong("SELECT COUNT(*) FROM custom_food_portions WHERE custom_food_id = $customFoodId"))

            // Step 2: Soft-delete the CustomFood
            customFoodRepo.softDeleteCustomFood(customFoodId)
            assertSnapshotsIntact(expectedCustomFoodIdLink = customFoodId)
            assertEquals(2L, db.querySingleLong("SELECT COUNT(*) FROM food_log_custom_sources"))

            // Step 3: Hard-delete the CustomFood -> link rows + custom_food_portions cascade out, food_logs & food_log_portions stay immutable
            customFoodRepo.hardDeleteCustomFood(customFoodId)
            assertSnapshotsIntact(expectedCustomFoodIdLink = null)
            assertEquals(0L, db.querySingleLong("SELECT COUNT(*) FROM food_log_custom_sources"))
            assertEquals(0L, db.querySingleLong("SELECT COUNT(*) FROM custom_food_portions"))
            assertEquals(2L, db.querySingleLong("SELECT COUNT(*) FROM food_logs"))
            assertEquals(2L, db.querySingleLong("SELECT COUNT(*) FROM food_log_portions"))
            assertEquals(0L, db.countForeignKeyViolations())

            // Step 4: Recreate a new CustomFood with the exact same name -> distinct ID, no retroactive mutation
            val recreatedId = customFoodRepo.createCustomFood(
                name = "Greek Yogurt 0%",
                brand = "New Recipe",
                kcalPer100g = 120.0,
                proteinPer100g = 15.0,
                carbsPer100g = 8.0,
                fatPer100g = 2.5,
            )
            assertNotEquals(customFoodId, recreatedId)
            assertSnapshotsIntact(expectedCustomFoodIdLink = null)

            // Soft-delete + undo on food_logs still preserves snapshot and daily summary
            diaryRepo.softDeleteLog(logId1)
            assertEquals(0, withTimeout(5.seconds) { diaryRepo.observeLogsForDate(dateIso1).first() }.size)
            assertEquals(0.0, withTimeout(5.seconds) { diaryRepo.observeDailySummary(dateIso1).first() }.totalKcal, 1e-9)

            diaryRepo.undoSoftDeleteLog(logId1)
            assertSnapshotsIntact(expectedCustomFoodIdLink = null)
            assertEquals(147.5, withTimeout(5.seconds) { diaryRepo.observeDailySummary(dateIso1).first() }.totalKcal, 1e-9)
        } finally {
            db.close()
        }
    }

    @Test
    fun milestone4SeededInvariantsAndFtsIntegrityCheckRank1() = runBlocking {
        val db = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        var clockMs = 1_700_000_000_000L
        val customFoodRepo = RoomCustomFoodRepository(db, nowEpochMs = { ++clockMs })
        val diaryRepo = RoomDiaryRepository(db, nowEpochMs = { ++clockMs })
        val goalRepo = RoomGoalRepository(db, nowEpochMs = { ++clockMs })
        try {
            // Populate custom food with multi-unit portions, weightless non-gram Quick Add, and timeframe goal
            val customId = customFoodRepo.createCustomFood(
                name = "Quinoa Bowl",
                brand = "Homemade",
                kcalPer100g = 120.0,
                proteinPer100g = 4.4,
                carbsPer100g = 21.3,
                fatPer100g = 1.9,
                portions = listOf(
                    FoodPortion(unitLabel = "bowl", gramsPerUnit = 250.0, defaultQuantity = 1.0, sortOrder = 0),
                    FoodPortion(unitLabel = "cup", gramsPerUnit = 185.0, defaultQuantity = 1.0, sortOrder = 1),
                ),
            )
            diaryRepo.logCustomFood(
                date = LocalDate.of(2026, 12, 28),
                mealSlot = MealSlot.LUNCH,
                customFoodId = customId,
                grams = 250.0,
                portionQuantity = 1.0,
                portionUnit = "bowl",
            )
            diaryRepo.logQuickAdd(
                date = LocalDate.of(2026, 12, 28),
                mealSlot = MealSlot.SNACKS,
                foodName = "Toast",
                kcal = 160.0,
                proteinG = 5.0,
                carbsG = 30.0,
                fatG = 2.0,
                grams = 0.0,
                portionQuantity = 2.0,
                portionUnit = "slices",
            )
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
            assertEquals(0L, db.countForeignKeyViolations())
            assertEquals(0L, db.countGoalSubtypeViolations())

            // Verify FTS5 'integrity-check' with rank = 1 passes on writable connection
            db.assertFtsIntegrityValid()
        } finally {
            db.close()
        }
    }

    @Test
    fun customFoodRepository_multiUnitPortions_validatesNormalizesAndHydratesAcrossQueries() = runBlocking {
        val db = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        var clockMs = 1_700_000_000_000L
        val customFoodRepo = RoomCustomFoodRepository(db, nowEpochMs = { ++clockMs })
        try {
            val id = customFoodRepo.createCustomFood(
                name = "Homemade Pizza",
                brand = "Kitchen",
                kcalPer100g = 266.0,
                proteinPer100g = 11.0,
                carbsPer100g = 33.0,
                fatPer100g = 10.0,
                portions = listOf(
                    FoodPortion(unitLabel = "whole", gramsPerUnit = 760.0, defaultQuantity = 1.0, sortOrder = 5),
                    FoodPortion(unitLabel = "slices", gramsPerUnit = 95.0, defaultQuantity = 2.0, sortOrder = 2),
                ),
            )

            // Hydrated with contiguous sortOrder 0, 1 and normalized singular unit labels
            val fetched = customFoodRepo.getActiveCustomFoodById(id)
            assertNotNull(fetched)
            assertEquals(2, fetched!!.portions.size)
            assertEquals("slice", fetched.portions[0].unitLabel)
            assertEquals(0, fetched.portions[0].sortOrder)
            assertEquals(2.0, fetched.portions[0].defaultQuantity, 1e-9)
            assertEquals(95.0, fetched.portions[0].gramsPerUnit, 1e-9)
            assertEquals("whole", fetched.portions[1].unitLabel)
            assertEquals(1, fetched.portions[1].sortOrder)
            assertEquals("2 slices", fetched.defaultServingLabel)
            assertEquals(190.0, fetched.defaultServingGrams, 1e-9)

            // Observe & search hydrate full portions
            val observed = withTimeout(5.seconds) { customFoodRepo.observeActiveCustomFoods().first() }
            assertEquals(fetched.portions, observed.single().portions)
            val searched = customFoodRepo.searchCustomFoods("pizza")
            assertEquals(fetched.portions, searched.single().portions)

            // Update replaces portions atomically inside BEGIN IMMEDIATE transaction
            customFoodRepo.updateCustomFood(
                id = id,
                name = "Homemade Pizza",
                brand = "Kitchen",
                kcalPer100g = 266.0,
                proteinPer100g = 11.0,
                carbsPer100g = 33.0,
                fatPer100g = 10.0,
                portions = listOf(
                    FoodPortion(unitLabel = "piece", gramsPerUnit = 100.0, defaultQuantity = 1.0, sortOrder = 0),
                ),
            )
            val updated = customFoodRepo.getActiveCustomFoodById(id)!!
            assertEquals(1, updated.portions.size)
            assertEquals("piece", updated.portions.single().unitLabel)
            assertEquals(1L, db.querySingleLong("SELECT COUNT(*) FROM custom_food_portions WHERE custom_food_id = $id"))

            // Invalid portions rejected (gram unit, duplicate unit, < 0.1g)
            listOf(
                listOf(FoodPortion(unitLabel = "g", gramsPerUnit = 100.0)),
                listOf(FoodPortion(unitLabel = "grams", gramsPerUnit = 100.0)),
                listOf(
                    FoodPortion(unitLabel = "slice", gramsPerUnit = 90.0, sortOrder = 0),
                    FoodPortion(unitLabel = "slices", gramsPerUnit = 95.0, sortOrder = 1),
                ),
                listOf(FoodPortion(unitLabel = "pinch", gramsPerUnit = 0.05)),
            ).forEach { badPortions ->
                try {
                    customFoodRepo.createCustomFood(
                        name = "Bad Food",
                        kcalPer100g = 100.0,
                        proteinPer100g = 5.0,
                        carbsPer100g = 10.0,
                        fatPer100g = 4.0,
                        portions = badPortions,
                    )
                    fail("Expected IllegalArgumentException for $badPortions")
                } catch (_: IllegalArgumentException) {
                    // expected
                }
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun destructiveMigrationFromV1ToV2_dropsFtsBeforeCustomFoodsWithoutCrashing() = runBlocking {
        val v1File = File(tempFolder.newFolder(), "user_v1.db")
        val rawDriver = BusyTimeoutSQLiteDriver(BundledSQLiteDriver())
        val rawConn = rawDriver.open(v1File.absolutePath)
        try {
            rawConn.execSQL("PRAGMA journal_mode = WAL;")
            applyV1SchemaFromJson(rawConn)

            // Populate v1 data (populates custom_foods_fts triggers, FK children, and sqlite_sequence)
            rawConn.execSQL(
                """
                INSERT INTO `custom_foods`
                (`id`, `name`, `brand`, `kcal_per_100g`, `protein_per_100g`, `carbs_per_100g`, `fat_per_100g`, `default_serving_label`, `default_serving_grams`, `is_favorite`, `created_at`, `updated_at`, `deleted_at`)
                VALUES (1, 'Legacy Pandesal', 'Bakery', 290.0, 8.5, 56.0, 3.2, '1 pc', 35.0, 1, 1700000000000, 1700000000000, NULL)
                """.trimIndent(),
            )
            rawConn.execSQL(
                """
                INSERT INTO `food_logs`
                (`id`, `date_iso`, `meal_slot`, `food_name`, `grams`, `kcal`, `protein_g`, `carbs_g`, `fat_g`, `ai_source`, `notes`, `created_at`, `updated_at`, `deleted_at`)
                VALUES (1, '2026-01-10', 'BREAKFAST', 'Legacy Pandesal', 70.0, 203.0, 5.95, 39.2, 2.24, 'MANUAL', '', 1700000001000, 1700000001000, NULL)
                """.trimIndent(),
            )
            rawConn.execSQL(
                "INSERT INTO `food_log_custom_sources` (`food_log_id`, `custom_food_id`) VALUES (1, 1)",
            )
            rawConn.execSQL(
                """
                INSERT INTO `daily_goals`
                (`effective_date_iso`, `goal_mode`, `goal_direction`, `kcal_target`, `protein_target_g`, `carbs_target_g`, `fat_target_g`, `updated_at`)
                VALUES ('2026-01-01', 'TIMEFRAME_PLAN', 'LOSE', 1900, 145, 195, 57, 1700000000000)
                """.trimIndent(),
            )
            rawConn.execSQL(
                """
                INSERT INTO `daily_goal_timeframe_plans`
                (`effective_date_iso`, `target_weight_change_kg`, `timeframe_weeks`)
                VALUES ('2026-01-01', 4.0, 8)
                """.trimIndent(),
            )
            rawConn.execSQL("PRAGMA user_version = 1;")
        } finally {
            rawConn.close()
        }

        // Open existing populated v1 database through Room v3 holder (chains v1->v2->v3 without crashing on dropAllTables/FTS5)
        val db = UserDatabaseHolder.createFileUserDatabaseForTest(v1File.absolutePath)
        try {
            assertEquals(3L, db.querySingleLong("PRAGMA user_version;"))
            assertEquals(
                UserDatabaseHolder.USER_DB_IDENTITY_HASH,
                db.querySingleText("SELECT identity_hash FROM room_master_table WHERE id = 42"),
            )

            // Clean empty v3 tables exist
            val tables = db.queryTextSet("SELECT name FROM sqlite_master WHERE type = 'table'")
            assertTrue("custom_food_portions" in tables)
            assertTrue("food_log_portions" in tables)
            assertTrue("barcode_products" in tables)
            assertTrue("barcode_product_portions" in tables)
            assertTrue("barcode_custom_food_links" in tables)
            assertEquals(0L, db.querySingleLong("SELECT COUNT(*) FROM custom_foods"))
            assertEquals(0L, db.querySingleLong("SELECT COUNT(*) FROM custom_food_portions"))
            assertEquals(0L, db.querySingleLong("SELECT COUNT(*) FROM food_logs"))
            assertEquals(0L, db.querySingleLong("SELECT COUNT(*) FROM food_log_portions"))
            assertEquals(0L, db.querySingleLong("SELECT COUNT(*) FROM daily_goals"))
            assertEquals(0L, db.querySingleLong("SELECT COUNT(*) FROM custom_foods_fts"))
            assertEquals(0L, db.querySingleLong("SELECT COALESCE(MAX(seq), 0) FROM sqlite_sequence"))

            // Integrity, FK, and FTS5 checks
            assertEquals("ok", db.querySingleText("PRAGMA integrity_check;").lowercase())
            assertEquals(0L, db.countForeignKeyViolations())
            db.assertFtsIntegrityValid()

            // Inserting a new v2 custom food + portion + FTS5 search works cleanly starting at id = 1
            var clockMs = 1_700_000_010_000L
            val customFoodRepo = RoomCustomFoodRepository(db, nowEpochMs = { ++clockMs })
            val newId = customFoodRepo.createCustomFood(
                name = "Fresh Sourdough",
                brand = "Artisan",
                kcalPer100g = 250.0,
                proteinPer100g = 9.0,
                carbsPer100g = 50.0,
                fatPer100g = 1.2,
                portions = listOf(
                    FoodPortion(unitLabel = "slices", gramsPerUnit = 45.0, defaultQuantity = 2.0, sortOrder = 0),
                ),
            )
            assertEquals(1L, newId)
            val hits = customFoodRepo.searchCustomFoods("sourdough")
            assertEquals(1, hits.size)
            assertEquals("Fresh Sourdough", hits.single().name)
            assertEquals("slice", hits.single().portions.single().unitLabel)
            assertEquals(45.0, hits.single().portions.single().gramsPerUnit, 1e-9)
            db.assertFtsIntegrityValid()
        } finally {
            db.close()
        }
    }

    @Test
    fun destructiveMigrationFromV1ToV2_withoutSqliteSequence_succeedsCleanly() = runBlocking {
        val v1File = File(tempFolder.newFolder(), "user_v1_no_seq.db")
        val rawDriver = BusyTimeoutSQLiteDriver(BundledSQLiteDriver())
        val rawConn = rawDriver.open(v1File.absolutePath)
        try {
            rawConn.execSQL("PRAGMA journal_mode = WAL;")
            applyV1SchemaFromJson(rawConn, omitAutoincrement = true)
            // Verify sqlite_sequence is genuinely absent (AUTOINCREMENT omitted)
            val hasSeqTable = rawConn.prepare(
                "SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = 'sqlite_sequence'",
            ).use { stmt -> stmt.step() }
            assertFalse("Expected fresh v1 schema without sqlite_sequence", hasSeqTable)
            rawConn.execSQL("PRAGMA user_version = 1;")
        } finally {
            rawConn.close()
        }

        val db = UserDatabaseHolder.createFileUserDatabaseForTest(v1File.absolutePath)
        try {
            assertEquals(3L, db.querySingleLong("PRAGMA user_version;"))
            assertEquals(
                UserDatabaseHolder.USER_DB_IDENTITY_HASH,
                db.querySingleText("SELECT identity_hash FROM room_master_table WHERE id = 42"),
            )
            assertEquals("ok", db.querySingleText("PRAGMA integrity_check;").lowercase())
            assertEquals(0L, db.countForeignKeyViolations())
            db.assertFtsIntegrityValid()

            var clockMs = 1_700_000_020_000L
            val customFoodRepo = RoomCustomFoodRepository(db, nowEpochMs = { ++clockMs })
            val id = customFoodRepo.createCustomFood(
                name = "Migrated Oat Bowl",
                brand = "Home",
                kcalPer100g = 360.0,
                proteinPer100g = 12.0,
                carbsPer100g = 62.0,
                fatPer100g = 6.5,
            )
            assertEquals(1L, id)
            assertEquals(listOf(id), customFoodRepo.searchCustomFoods("oat").map { it.id })
        } finally {
            db.close()
        }
    }

    private fun applyV1SchemaFromJson(
        conn: SQLiteConnection,
        omitAutoincrement: Boolean = false,
    ) {
        val v1SchemaFile = TestCatalogAndUserDbFixtures.resolveUserSchemaFile(version = 1)
        val database = schemaJson.parseToJsonElement(v1SchemaFile.readText())
            .jsonObject["database"]!!.jsonObject
        val entities = database["entities"]!!.jsonArray
        for (entityElement in entities) {
            val entity = entityElement.jsonObject
            val tableName = entity["tableName"]!!.jsonPrimitive.content
            var createSql = entity["createSql"]!!.jsonPrimitive.content
                .replace("\${TABLE_NAME}", tableName)
            if (omitAutoincrement) {
                createSql = createSql.replace(" AUTOINCREMENT", "")
            }
            conn.execSQL(createSql)
            entity["indices"]?.jsonArray?.forEach { idxElement ->
                val idxSql = idxElement.jsonObject["createSql"]!!.jsonPrimitive.content
                    .replace("\${TABLE_NAME}", tableName)
                conn.execSQL(idxSql)
            }
            entity["contentSyncTriggers"]?.jsonArray?.forEach { triggerElement ->
                conn.execSQL(triggerElement.jsonPrimitive.content)
            }
        }
        database["setupQueries"]?.jsonArray?.forEach { queryElement ->
            conn.execSQL(queryElement.jsonPrimitive.content)
        }
    }

    private class ClosingSpyConnection(
        private val delegate: SQLiteConnection,
        private val failOnPragmaPrepare: Boolean,
        private val reportInTransaction: Boolean,
    ) : SQLiteConnection by delegate {
        var closed: Boolean = false
            private set

        override fun inTransaction(): Boolean =
            if (reportInTransaction) true else delegate.inTransaction()

        override fun prepare(sql: String): SQLiteStatement {
            if (failOnPragmaPrepare && sql.trimStart().startsWith("PRAGMA", ignoreCase = true)) {
                throw IllegalStateException("Simulated PRAGMA failure for $sql")
            }
            return delegate.prepare(sql)
        }

        override fun close() {
            closed = true
            delegate.close()
        }
    }

    private class SpySQLiteDriver(
        private val delegate: SQLiteDriver,
        private val failOnPragmaPrepare: Boolean = false,
        private val reportInTransaction: Boolean = false,
    ) : SQLiteDriver {
        override val hasConnectionPool: Boolean
            get() = delegate.hasConnectionPool

        var lastConnection: ClosingSpyConnection? = null
            private set

        override fun open(fileName: String): SQLiteConnection {
            return ClosingSpyConnection(
                delegate = delegate.open(fileName),
                failOnPragmaPrepare = failOnPragmaPrepare,
                reportInTransaction = reportInTransaction,
            ).also { lastConnection = it }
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

    private companion object {
        val schemaJson = Json { ignoreUnknownKeys = true }
    }
}
