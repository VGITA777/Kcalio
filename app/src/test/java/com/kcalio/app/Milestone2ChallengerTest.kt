package com.kcalio.app

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.room3.useReaderConnection
import androidx.room3.useWriterConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.driver.bundled.SQLITE_OPEN_READONLY
import com.kcalio.app.data.local.Fts5QuerySanitizer
import com.kcalio.app.data.local.catalog.CatalogDatabaseHolder
import com.kcalio.app.data.local.user.UserDatabase
import com.kcalio.app.data.local.user.UserDatabaseHolder
import com.kcalio.app.data.repository.RoomCustomFoodRepository
import com.kcalio.app.data.repository.RoomDiaryRepository
import com.kcalio.app.data.repository.RoomFoodCatalogRepository
import com.kcalio.app.data.repository.RoomWeightRepository
import com.kcalio.app.domain.model.AiSource
import com.kcalio.app.domain.model.CatalogFilter
import com.kcalio.app.domain.model.FoodOriginType
import com.kcalio.app.domain.model.MealSlot
import com.kcalio.app.ui.catalog.CatalogViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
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
import java.util.concurrent.atomic.AtomicLong

class Milestone2ChallengerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    // =========================================================================
    // 1. Real catalog.db Asset Stress & Domain Probe
    // =========================================================================

    @Test
    fun probe1_realCatalogAsset_integrityDdlExplainPlanFtsCheckDomainAndSpotChecks() = runBlocking {
        val assetCatalog = resolveCatalogAssetFile()
        val assetDir = assetCatalog.parentFile!!

        // Verify zero SQLite journal/WAL/SHM sidecars in assets/databases/
        listOf("-wal", "-shm", "-journal").forEach { suffix ->
            assertFalse(
                "Unexpected sidecar in assets/databases: ${assetCatalog.name}$suffix",
                File(assetDir, "${assetCatalog.name}$suffix").exists(),
            )
        }

        // Open real asset directly via BundledSQLiteDriver(SQLITE_OPEN_READONLY)
        val roConn = BundledSQLiteDriver().open(assetCatalog.absolutePath, SQLITE_OPEN_READONLY)
        try {
            val integrity = roConn.prepare("PRAGMA integrity_check;").use { stmt ->
                assertTrue(stmt.step())
                stmt.getText(0)
            }
            assertEquals("ok", integrity)

            val userVersion = roConn.prepare("PRAGMA user_version;").use { stmt ->
                assertTrue(stmt.step())
                stmt.getLong(0)
            }
            assertEquals(2L, userVersion)

            val journalMode = roConn.prepare("PRAGMA journal_mode;").use { stmt ->
                assertTrue(stmt.step())
                stmt.getText(0).lowercase()
            }
            assertEquals("delete", journalMode)

            // Exact §4.3 / v2 DDL check
            val baseSql = roConn.prepare(
                "SELECT sql FROM sqlite_master WHERE type='table' AND name='catalog_foods'"
            ).use { stmt ->
                assertTrue(stmt.step())
                stmt.getText(0)
            }
            assertTrue(baseSql.contains("`id` INTEGER NOT NULL"))
            assertTrue(baseSql.contains("`name` TEXT NOT NULL COLLATE NOCASE"))
            assertTrue(baseSql.contains("PRIMARY KEY(`id`)"))
            assertFalse("default_serving_label must be removed in v2", baseSql.contains("default_serving_label"))
            assertFalse("default_serving_grams must be removed in v2", baseSql.contains("default_serving_grams"))

            val portionsSql = roConn.prepare(
                "SELECT sql FROM sqlite_master WHERE type='table' AND name='catalog_food_portions'"
            ).use { stmt ->
                assertTrue(stmt.step())
                stmt.getText(0)
            }
            assertTrue(portionsSql.contains("`catalog_food_id` INTEGER NOT NULL"))
            assertTrue(portionsSql.contains("`unit_label` TEXT NOT NULL"))
            assertTrue(portionsSql.contains("`grams_per_unit` REAL NOT NULL"))
            assertTrue(portionsSql.contains("ON DELETE CASCADE"))

            val ftsSql = roConn.prepare(
                "SELECT sql FROM sqlite_master WHERE type='table' AND name='catalog_foods_fts'"
            ).use { stmt ->
                assertTrue(stmt.step())
                stmt.getText(0)
            }
            assertTrue(ftsSql.contains("USING FTS5"))
            assertTrue(ftsSql.contains("tokenize=`unicode61 remove_diacritics 2`"))
            assertTrue(ftsSql.contains("content=`catalog_foods`"))
            assertTrue(ftsSql.contains("content_rowid=`id`"))

            // idx_catalog_foods_name + idx_catalog_food_portions_food_sort EXPLAIN QUERY PLAN (zero TEMP B-TREE)
            val browsePlan = roConn.prepare(
                """
                EXPLAIN QUERY PLAN
                SELECT c.*, p.unit_label, p.grams_per_unit, p.default_quantity
                FROM catalog_foods c
                LEFT JOIN catalog_food_portions p ON p.catalog_food_id = c.id AND p.sort_order = 0
                ORDER BY c.name COLLATE NOCASE ASC LIMIT 60
                """.trimIndent()
            ).use { stmt ->
                buildList {
                    while (stmt.step()) add(stmt.getText(3))
                }
            }
            assertTrue(
                "Expected idx_catalog_foods_name + idx_catalog_food_portions_food_sort without TEMP B-TREE, got: $browsePlan",
                browsePlan.any { "idx_catalog_foods_name" in it } &&
                    browsePlan.any { "idx_catalog_food_portions_food_sort" in it } &&
                    browsePlan.none { "TEMP B-TREE" in it },
            )

            // Total row count (8,200 Foundation + SR Legacy rows + 255 curated Philippine foods) & zero §6.2 domain violations
            val totalRows = roConn.prepare("SELECT COUNT(*) FROM catalog_foods").use { stmt ->
                assertTrue(stmt.step())
                stmt.getLong(0)
            }
            assertEquals(8455L, totalRows)

            val violations = roConn.prepare(CATALOG_FOODS_DOMAIN_VIOLATIONS_SQL).use { stmt ->
                assertTrue(stmt.step())
                stmt.getLong(0)
            }
            assertEquals(0L, violations)

            val portionViolations = roConn.prepare(CATALOG_FOOD_PORTIONS_DOMAIN_VIOLATIONS_SQL).use { stmt ->
                assertTrue(stmt.step())
                stmt.getLong(0)
            }
            assertEquals(0L, portionViolations)

            val portionCount = roConn.prepare("SELECT COUNT(*) FROM catalog_food_portions").use { stmt ->
                assertTrue(stmt.step())
                stmt.getLong(0)
            }
            assertTrue("Expected > 8000 catalog_food_portions rows, got $portionCount", portionCount > 8000L)

            // Spot-check Foundation Foods (e.g., 321358 Hummus, commercial) & SR Legacy (167512+)
            val foundationCount = roConn.prepare("SELECT COUNT(*) FROM catalog_foods WHERE id >= 300000 AND id < 90000000").use { stmt ->
                assertTrue(stmt.step())
                stmt.getLong(0)
            }
            val srLegacyCount = roConn.prepare("SELECT COUNT(*) FROM catalog_foods WHERE id < 300000").use { stmt ->
                assertTrue(stmt.step())
                stmt.getLong(0)
            }
            assertTrue("Expected > 300 Foundation Foods, got $foundationCount", foundationCount > 300L)
            assertTrue("Expected > 7,500 SR Legacy Foods, got $srLegacyCount", srLegacyCount > 7500L)

            // Verify Foundation Foods that rely on Atwater 958/957 energy (e.g. Hummus 321358)
            roConn.prepare(
                """
                SELECT c.kcal_per_100g, p.unit_label, p.grams_per_unit
                FROM catalog_foods c
                LEFT JOIN catalog_food_portions p ON p.catalog_food_id = c.id AND p.sort_order = 0
                WHERE c.id = 321358
                """.trimIndent()
            ).use { stmt ->
                assertTrue("Missing Foundation Food 321358 (Hummus, commercial)", stmt.step())
                assertTrue(stmt.getDouble(0) > 0.0)
                if (!stmt.isNull(1)) {
                    assertTrue(stmt.getText(1).isNotBlank())
                    assertTrue(stmt.getDouble(2) >= 0.1)
                }
            }
        } finally {
            roConn.close()
        }

        // Copy to temp writable path for FTS5 'integrity-check' (rank = 1) and Room open test
        val copyFile = File(tempFolder.newFolder(), "catalog_probe.db")
        assetCatalog.copyTo(copyFile, overwrite = true)

        val rwConn = BundledSQLiteDriver().open(copyFile.absolutePath)
        try {
            rwConn.prepare("INSERT INTO `catalog_foods_fts`(`catalog_foods_fts`, rank) VALUES('integrity-check', 1);").use {
                it.step()
            }
        } finally {
            rwConn.close()
        }

        // Verify Room CatalogDatabaseHolder opens cleanly in read-only TRUNCATE mode
        val catalogDb = CatalogDatabaseHolder.createFileCatalogDatabaseForTest(copyFile.absolutePath)
        try {
            assertEquals(8455L, catalogDb.catalogDao().countFoods())
        } finally {
            catalogDb.close()
        }
    }

    // =========================================================================
    // 2. Adversarial FTS5, Chunking (>900 IDs), & Cross-DB Search Probe
    // =========================================================================

    @Test
    fun probe2_adversarialFtsTokens_acrossAllRecentsAndFavorites_andChunkingOver950Ids() = runBlocking {
        val assetCopy = File(tempFolder.newFolder(), "catalog_probe2.db")
        resolveCatalogAssetFile().copyTo(assetCopy, overwrite = true)
        val catalogDb = CatalogDatabaseHolder.createFileCatalogDatabaseForTest(assetCopy.absolutePath)
        val userDbFile = File(tempFolder.newFolder(), "user_probe2.db")
        val userDb = UserDatabaseHolder.createFileUserDatabaseForTest(userDbFile.absolutePath)
        val clock = AtomicLong(1_700_000_000_000L)
        val customRepo = RoomCustomFoodRepository(userDb, nowEpochMs = clock::incrementAndGet)
        val diaryRepo = RoomDiaryRepository(userDb, nowEpochMs = clock::incrementAndGet, catalogDatabase = catalogDb)
        val catalogRepo = RoomFoodCatalogRepository(catalogDb, userDb, nowEpochMs = clock::incrementAndGet)
        val day = LocalDate.of(2026, 5, 10)

        try {
            // Seed custom foods with tricky characters (apostrophe, hyphen, colon, diacritics)
            val customCremeId = customRepo.createCustomFood(
                name = "Crème Brûlée Maison",
                brand = "O'Brien's Bakery",
                kcalPer100g = 310.0,
                proteinPer100g = 5.0,
                carbsPer100g = 28.0,
                fatPer100g = 19.0,
                isFavorite = true,
            )
            val customColaId = customRepo.createCustomFood(
                name = "Coca-Cola 10:00 Special",
                brand = "AND OR NOT *",
                kcalPer100g = 42.0,
                proteinPer100g = 0.0,
                carbsPer100g = 10.6,
                fatPer100g = 0.0,
                isFavorite = true,
            )
            diaryRepo.logCustomFood(day, MealSlot.SNACKS, customCremeId, 100.0)
            diaryRepo.logCustomFood(day, MealSlot.SNACKS, customColaId, 250.0)

            // Collect >960 distinct real catalog IDs from catalog.db (exceeds SQLite's 999 bind-parameter limit!)
            val catalogIds960 = catalogDb.useReaderConnection { conn ->
                conn.usePrepared("SELECT id FROM catalog_foods ORDER BY id ASC LIMIT 960") { stmt ->
                    buildList {
                        while (stmt.step()) add(stmt.getLong(0))
                    }
                }
            }
            assertEquals(960, catalogIds960.size)

            // Favorite & log all 960 catalog foods + 50 extra custom foods to stress >900 IN (...) chunking
            val oldestCatalogId = catalogIds960.first()
            val extraCustomIds = (1..50).map { i ->
                val id = customRepo.createCustomFood(
                    name = "Batch Custom Food $i",
                    brand = "Probe",
                    kcalPer100g = 100.0 + i,
                    proteinPer100g = 10.0,
                    carbsPer100g = 10.0,
                    fatPer100g = 2.0,
                    isFavorite = false,
                )
                diaryRepo.logCustomFood(day, MealSlot.LUNCH, id, 100.0)
                id
            }
            assertEquals(50, extraCustomIds.size)

            // Bulk-log & favorite 960 catalog foods
            for (cid in catalogIds960) {
                catalogRepo.setCatalogFavorite(cid, isFavorite = true)
            }
            // Log oldestCatalogId first, then remaining 959 so oldestCatalogId sits far beyond LIMIT 60
            for (cid in catalogIds960) {
                diaryRepo.logCatalogFood(day, MealSlot.BREAKFAST, cid, 100.0)
            }

            // 1. Verify FAVORITES and RECENTS do not throw SQLITE_ERROR: too many SQL variables (>960 IDs)
            val favsAll = catalogRepo.searchFoods("", filter = CatalogFilter.FAVORITES, limit = 1200)
            assertEquals(962, favsAll.size) // 960 catalog + 2 custom favorites

            val recentsAll = catalogRepo.searchFoods("", filter = CatalogFilter.RECENTS, limit = 1200)
            assertEquals(1012, recentsAll.size) // 960 catalog + 52 custom

            // 2. Verify RECENTS search finds oldestCatalogId (well past rank 70 / 900) without pre-filter LIMIT truncation
            val oldestEntity = catalogDb.catalogDao().getById(oldestCatalogId)!!
            val oldestKeyword = oldestEntity.name.split(Regex("[^A-Za-z0-9]+")).first { it.length >= 4 }
            val recentMatchOldest = catalogRepo.searchFoods(oldestKeyword, filter = CatalogFilter.RECENTS, limit = 60)
            assertTrue(
                "Expected oldest logged catalog food $oldestCatalogId (${oldestEntity.name}) to be found in RECENTS",
                recentMatchOldest.any { it.sourceType == FoodOriginType.CATALOG && it.id == oldestCatalogId },
            )

            // 3. Adversarial FTS5 & token queries across ALL, RECENTS, FAVORITES
            val nfdCreme = Normalizer.normalize("Crème Brûlée", Normalizer.Form.NFD)
            val adversarialQueries = listOf(
                "",
                "   ",
                "---",
                "'",
                "O'Brien's",
                "Coca-Cola",
                "10:00",
                "AND OR NOT *",
                "(OR) AND * \"foo:bar\"",
                "'; DROP TABLE catalog_foods; --",
                nfdCreme,
            )

            for (filter in CatalogFilter.entries) {
                for (q in adversarialQueries) {
                    val res = catalogRepo.searchFoods(query = q, filter = filter, limit = 60)
                    assertTrue(res.size <= 60)
                }
            }

            // Verify specific adversarial matches work accurately
            assertTrue(
                catalogRepo.searchFoods(nfdCreme, CatalogFilter.ALL, 60)
                    .any { it.sourceType == FoodOriginType.CUSTOM && it.id == customCremeId },
            )
            assertTrue(
                catalogRepo.searchFoods(nfdCreme, CatalogFilter.RECENTS, 60)
                    .any { it.sourceType == FoodOriginType.CUSTOM && it.id == customCremeId },
            )
            assertTrue(
                catalogRepo.searchFoods(nfdCreme, CatalogFilter.FAVORITES, 60)
                    .any { it.sourceType == FoodOriginType.CUSTOM && it.id == customCremeId },
            )
            assertTrue(
                catalogRepo.searchFoods("O'Brien's", CatalogFilter.ALL, 60)
                    .any { it.sourceType == FoodOriginType.CUSTOM && it.id == customCremeId },
            )
            assertTrue(
                catalogRepo.searchFoods("Coca-Cola", CatalogFilter.ALL, 60)
                    .any { it.sourceType == FoodOriginType.CUSTOM && it.id == customColaId },
            )
            assertTrue(
                catalogRepo.searchFoods("10:00", CatalogFilter.RECENTS, 60)
                    .any { it.sourceType == FoodOriginType.CUSTOM && it.id == customColaId },
            )

            // Verify Fts5QuerySanitizer handles punctuation-only & SQL injection strings safely
            assertNull(Fts5QuerySanitizer.sanitize(""))
            assertNull(Fts5QuerySanitizer.sanitize("   "))
            assertNull(Fts5QuerySanitizer.sanitize("---"))
            assertNull(Fts5QuerySanitizer.sanitize("'"))
            assertEquals("\"AND\"* \"OR\"* \"NOT\"*", Fts5QuerySanitizer.sanitize("AND OR NOT *"))
            assertEquals("\"OR\"* \"AND\"* \"foo\"* \"bar\"*", Fts5QuerySanitizer.sanitize("(OR) AND * \"foo:bar\""))

            // Verify catalog_foods was NOT dropped by SQL injection query
            assertEquals(8455L, catalogDb.catalogDao().countFoods())
        } finally {
            userDb.close()
            catalogDb.close()
        }
    }

    // =========================================================================
    // 3. copyYesterdayLogs, §6.3 Provenance, Concurrency & Weight 7-Day Window
    // =========================================================================

    @Test
    fun probe3_concurrentCatalogLogCopyFavoritesWeight_zeroBusyReadOnlyOrProvenanceViolations() = runBlocking {
        val assetCopy = File(tempFolder.newFolder(), "catalog_probe3_conc.db")
        resolveCatalogAssetFile().copyTo(assetCopy, overwrite = true)
        val catalogDb = CatalogDatabaseHolder.createFileCatalogDatabaseForTest(assetCopy.absolutePath)
        val userDbFile = File(tempFolder.newFolder(), "user_probe3_conc.db")
        val userDb = UserDatabaseHolder.createFileUserDatabaseForTest(userDbFile.absolutePath)

        val clock = AtomicLong(1_700_000_000_000L)
        val customRepo = RoomCustomFoodRepository(userDb, nowEpochMs = clock::incrementAndGet)
        val diaryRepo = RoomDiaryRepository(userDb, nowEpochMs = clock::incrementAndGet, catalogDatabase = catalogDb)
        val catalogRepo = RoomFoodCatalogRepository(catalogDb, userDb, nowEpochMs = clock::incrementAndGet)
        val weightRepo = RoomWeightRepository(userDb, nowEpochMs = clock::incrementAndGet)

        try {
            val sampleCatalogIds = catalogDb.catalogDao().browseAlphabetical(12).map { it.id }
            val seedCustomIds = (1..4).map { idx ->
                customRepo.createCustomFood(
                    name = "Concurrent Seed $idx",
                    brand = "Probe",
                    kcalPer100g = 150.0,
                    proteinPer100g = 15.0,
                    carbsPer100g = 15.0,
                    fatPer100g = 3.0,
                )
            }

            // Seed day-1 so concurrent copyYesterdayLogs has real rows to copy
            val baseDate = LocalDate.of(2026, 7, 1)
            diaryRepo.logCatalogFood(baseDate, MealSlot.BREAKFAST, sampleCatalogIds[0], 100.0)
            diaryRepo.logCustomFood(baseDate, MealSlot.LUNCH, seedCustomIds[0], 120.0)
            diaryRepo.logQuickAdd(baseDate, MealSlot.SNACKS, "Quick Seed", 50.0, 1.0, 5.0, 1.0)

            val workerCount = 10
            val iterations = 15
            coroutineScope {
                val jobs = (0 until workerCount).map { workerIdx ->
                    async(Dispatchers.IO) {
                        repeat(iterations) { iter ->
                            val date = baseDate.plusDays(((workerIdx + iter) % 4).toLong() + 1L)
                            val catId = sampleCatalogIds[(workerIdx + iter) % sampleCatalogIds.size]
                            val custId = seedCustomIds[(workerIdx + iter) % seedCustomIds.size]

                            diaryRepo.logCatalogFood(
                                date = date,
                                mealSlot = MealSlot.entries[(workerIdx + iter) % MealSlot.entries.size],
                                catalogFoodId = catId,
                                grams = 100.0 + iter,
                            )
                            diaryRepo.logCustomFood(
                                date = date,
                                mealSlot = MealSlot.DINNER,
                                customFoodId = custId,
                                grams = 75.0,
                            )
                            catalogRepo.setCatalogFavorite(catId, isFavorite = (iter % 2 == 0))
                            catalogRepo.setCustomFoodFavorite(custId, isFavorite = (workerIdx % 2 == 0))
                            weightRepo.upsertWeight(date, 70.0 + (workerIdx + iter) * 0.1)

                            if (iter % 5 == 0) {
                                diaryRepo.copyYesterdayLogs(date)
                            }
                            if (iter % 3 == 0) {
                                val filter = CatalogFilter.entries[(workerIdx + iter) % CatalogFilter.entries.size]
                                catalogRepo.searchFoods("chicken", filter = filter, limit = 25)
                            }
                        }
                    }
                }
                jobs.awaitAll()
            }

            assertEquals(0L, userDb.countFoodLogProvenanceViolations())
            assertEquals(0L, userDb.countForeignKeyViolations())
            val writerIntegrity = userDb.useWriterConnection { conn ->
                conn.usePrepared("PRAGMA integrity_check;") { stmt ->
                    assertTrue(stmt.step())
                    stmt.getText(0)
                }
            }
            assertEquals("ok", writerIntegrity)
            userDb.useWriterConnection { conn ->
                conn.usePrepared("INSERT INTO `custom_foods_fts`(`custom_foods_fts`, rank) VALUES('integrity-check', 1)") { stmt ->
                    stmt.step()
                }
                Unit
            }
        } finally {
            userDb.close()
            catalogDb.close()
        }
    }

    @Test
    fun probe3_copyYesterdayLogs_leapYearMonthBoundaries_andAllAiSourceProvenance() = runBlocking {
        val assetCopy = File(tempFolder.newFolder(), "catalog_probe3_copy.db")
        resolveCatalogAssetFile().copyTo(assetCopy, overwrite = true)
        val catalogDb = CatalogDatabaseHolder.createFileCatalogDatabaseForTest(assetCopy.absolutePath)
        val userDb = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        val clock = AtomicLong(1_700_000_000_000L)
        val customRepo = RoomCustomFoodRepository(userDb, nowEpochMs = clock::incrementAndGet)
        val diaryRepo = RoomDiaryRepository(userDb, nowEpochMs = clock::incrementAndGet, catalogDatabase = catalogDb)

        try {
            val catalogId = catalogDb.catalogDao().browseAlphabetical(1).first().id
            val customId = customRepo.createCustomFood(
                name = "Custom Bowl",
                brand = "Home",
                kcalPer100g = 200.0,
                proteinPer100g = 15.0,
                carbsPer100g = 20.0,
                fatPer100g = 6.0,
            )

            // Leap-year boundary: 2024-02-29 -> 2024-03-01
            val leapDay = LocalDate.of(2024, 2, 29)
            val marchFirstLeap = LocalDate.of(2024, 3, 1)

            diaryRepo.logCatalogFood(leapDay, MealSlot.BREAKFAST, catalogId, 100.0, notes = "Catalog leap")
            diaryRepo.logCustomFood(leapDay, MealSlot.LUNCH, customId, 150.0, notes = "Custom leap")
            diaryRepo.logQuickAdd(leapDay, MealSlot.SNACKS, "Manual Quick", 120.0, 2.0, 15.0, 4.0)

            // Insert CLOUD_BYOK (both unlinked and custom-linked) and ON_DEVICE_NANO rows directly to test all §6.3 branches
            userDb.useReaderConnection { } // ensure opened
            val nowTs = clock.incrementAndGet()
            userDb.execRawSql(
                """
                INSERT INTO food_logs(date_iso, meal_slot, food_name, grams, kcal, protein_g, carbs_g, fat_g, ai_source, notes, created_at, updated_at, deleted_at)
                VALUES ('2024-02-29', 'DINNER', 'AI Cloud Unlinked', 180.0, 320.0, 22.0, 30.0, 12.0, 'CLOUD_BYOK', 'Est', $nowTs, $nowTs, NULL);
                """.trimIndent()
            )
            userDb.execRawSql(
                """
                INSERT INTO food_logs(date_iso, meal_slot, food_name, grams, kcal, protein_g, carbs_g, fat_g, ai_source, notes, created_at, updated_at, deleted_at)
                VALUES ('2024-02-29', 'DINNER', 'AI Cloud Cached', 100.0, 200.0, 15.0, 20.0, 6.0, 'CLOUD_BYOK', 'Cached', ${nowTs + 1}, ${nowTs + 1}, NULL);
                """.trimIndent()
            )
            val cachedByokId = userDb.querySingleLong("SELECT MAX(id) FROM food_logs")
            userDb.execRawSql(
                "INSERT INTO food_log_custom_sources(food_log_id, custom_food_id) VALUES ($cachedByokId, $customId);"
            )
            userDb.execRawSql(
                """
                INSERT INTO food_logs(date_iso, meal_slot, food_name, grams, kcal, protein_g, carbs_g, fat_g, ai_source, notes, created_at, updated_at, deleted_at)
                VALUES ('2024-02-29', 'SNACKS', 'AI Nano Estimate', 90.0, 150.0, 8.0, 18.0, 5.0, 'ON_DEVICE_NANO', 'Offline', ${nowTs + 2}, ${nowTs + 2}, NULL);
                """.trimIndent()
            )

            val leapBefore = diaryRepo.observeLogsForDate(leapDay.toString()).first()
            assertEquals(6, leapBefore.size)

            val copiedLeapCount = diaryRepo.copyYesterdayLogs(marchFirstLeap)
            assertEquals(6, copiedLeapCount)

            // Prior-day immutability check
            val leapAfter = diaryRepo.observeLogsForDate(leapDay.toString()).first()
            assertEquals(leapBefore, leapAfter)

            val marchEntries = diaryRepo.observeLogsForDate(marchFirstLeap.toString()).first()
            assertEquals(6, marchEntries.size)
            assertTrue(marchEntries.any { it.aiSource == AiSource.CATALOG && it.catalogFoodId == catalogId })
            assertTrue(marchEntries.any { it.aiSource == AiSource.MANUAL && it.customFoodId == customId })
            assertTrue(marchEntries.any { it.aiSource == AiSource.MANUAL && it.catalogFoodId == null && it.customFoodId == null })
            assertTrue(marchEntries.any { it.aiSource == AiSource.CLOUD_BYOK && it.customFoodId == null })
            assertTrue(marchEntries.any { it.aiSource == AiSource.CLOUD_BYOK && it.customFoodId == customId })
            assertTrue(marchEntries.any { it.aiSource == AiSource.ON_DEVICE_NANO && it.customFoodId == null })

            // Non-leap month boundary: 2026-03-01 -> 2026-03-02 (2026-02-28 -> 2026-03-01 has no 2026-02-29)
            val nonLeapFeb28 = LocalDate.of(2026, 2, 28)
            val march1 = LocalDate.of(2026, 3, 1)
            val march2 = LocalDate.of(2026, 3, 2)
            assertEquals(LocalDate.of(2026, 2, 28), march1.minusDays(1))
            diaryRepo.logQuickAdd(nonLeapFeb28, MealSlot.BREAKFAST, "Feb 28 Toast", 140.0, 4.0, 26.0, 2.0)
            assertEquals(1, diaryRepo.copyYesterdayLogs(march1))
            assertEquals(1, diaryRepo.copyYesterdayLogs(march2))

            assertEquals(0L, userDb.countFoodLogProvenanceViolations())
            assertEquals(0L, userDb.countForeignKeyViolations())
        } finally {
            userDb.close()
            catalogDb.close()
        }
    }

    @Test
    fun probe3_weightRepository_boundariesSoftDeleteResurrectionAndYearBoundaryWindow() = runBlocking {
        val userDb = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        val clock = AtomicLong(1_700_000_000_000L)
        val weightRepo = RoomWeightRepository(userDb, nowEpochMs = clock::incrementAndGet)

        try {
            // Exact boundary rejections & acceptances
            val anchor = LocalDate.of(2026, 1, 3) // 7-day window crosses year boundary: 2025-12-28 .. 2026-01-03
            listOf(0.99, 700.01, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY).forEach { bad ->
                try {
                    weightRepo.upsertWeight(anchor, bad)
                    fail("Expected rejection for weight=$bad")
                } catch (_: IllegalArgumentException) {
                    // expected
                }
            }

            // Empty window
            val empty = weightRepo.observeSevenDayRollingAverage(anchor.toString()).first()
            assertEquals("2025-12-28", empty.windowStartIso)
            assertEquals("2026-01-03", empty.windowEndIso)
            assertNull(empty.averageKg)
            assertEquals(0, empty.sampleCount)

            // 1-sample window at boundary min 1.0 kg (and entry outside window ignored)
            weightRepo.upsertWeight(LocalDate.of(2025, 12, 27), 99.9) // outside
            weightRepo.upsertWeight(LocalDate.of(2025, 12, 28), 1.0)  // inside start endpoint
            val oneSample = weightRepo.observeSevenDayRollingAverage(anchor.toString()).first()
            assertEquals(1, oneSample.sampleCount)
            assertEquals(1.0, oneSample.averageKg!!, 1e-9)

            // Sparse window with boundary max 700.0 kg
            weightRepo.upsertWeight(LocalDate.of(2026, 1, 1), 700.0)
            val sparse = weightRepo.observeSevenDayRollingAverage(anchor.toString()).first()
            assertEquals(2, sparse.sampleCount)
            assertEquals(350.5, sparse.averageKg!!, 1e-9)

            // Soft delete + resurrection clears deleted_at
            assertEquals(1, weightRepo.softDeleteWeight(LocalDate.of(2026, 1, 1)))
            assertNotNull(userDb.querySingleNullableLong("SELECT deleted_at FROM weight_logs WHERE date_iso='2026-01-01'"))
            val afterDelete = weightRepo.observeSevenDayRollingAverage(anchor.toString()).first()
            assertEquals(1, afterDelete.sampleCount)
            assertEquals(1.0, afterDelete.averageKg!!, 1e-9)

            weightRepo.upsertWeight(LocalDate.of(2026, 1, 1), 72.0)
            assertNull(userDb.querySingleNullableLong("SELECT deleted_at FROM weight_logs WHERE date_iso='2026-01-01'"))

            // Fill remaining days to make full 7-day window across 2025-12-28 .. 2026-01-03
            weightRepo.upsertWeight(LocalDate.of(2025, 12, 28), 70.0)
            weightRepo.upsertWeight(LocalDate.of(2025, 12, 29), 70.5)
            weightRepo.upsertWeight(LocalDate.of(2025, 12, 30), 71.0)
            weightRepo.upsertWeight(LocalDate.of(2025, 12, 31), 71.5)
            weightRepo.upsertWeight(LocalDate.of(2026, 1, 2), 72.5)
            weightRepo.upsertWeight(LocalDate.of(2026, 1, 3), 73.0)

            val full = weightRepo.observeSevenDayRollingAverage(anchor.toString()).first()
            assertEquals(7, full.sampleCount)
            assertEquals(71.5, full.averageKg!!, 1e-9)
        } finally {
            userDb.close()
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun probe3_catalogViewModel_realCatalogDb_debounce200msAndLogFlow() = runTest {
        val testDispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(testDispatcher)
        val assetCopy = File(tempFolder.newFolder(), "catalog_vm_probe.db")
        resolveCatalogAssetFile().copyTo(assetCopy, overwrite = true)
        val catalogDb = CatalogDatabaseHolder.createFileCatalogDatabaseForTest(assetCopy.absolutePath)
        val userDb = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        val clock = AtomicLong(1_700_000_000_000L)
        val customRepo = RoomCustomFoodRepository(userDb, nowEpochMs = clock::incrementAndGet)
        val diaryRepo = RoomDiaryRepository(userDb, nowEpochMs = clock::incrementAndGet, catalogDatabase = catalogDb)
        val catalogRepo = RoomFoodCatalogRepository(catalogDb, userDb, nowEpochMs = clock::incrementAndGet)
        val targetDate = LocalDate.of(2026, 12, 28)

        val vm = CatalogViewModel(
            savedStateHandle = SavedStateHandle(),
            foodCatalogRepository = catalogRepo,
            customFoodRepository = customRepo,
            diaryRepository = diaryRepo,
            targetDateIso = targetDate.toString(),
            initialMealSlotName = MealSlot.DINNER.name,
            todayProvider = { targetDate },
        )

        try {
            runCurrent()
            // Wait for initial IO search completion
            val initialDeadline = System.currentTimeMillis() + 5000L
            while (vm.uiState.value.isLoading && System.currentTimeMillis() < initialDeadline) {
                Thread.sleep(10)
                runCurrent()
            }
            assertFalse(vm.uiState.value.isLoading)
            assertEquals(60, vm.uiState.value.items.size)
            assertEquals(MealSlot.DINNER, vm.uiState.value.defaultMealSlot)

            // Type "hummus" -> wait 199ms (must not update to hummus yet) -> +1ms (200ms) -> triggers search
            vm.updateQuery("hummus")
            runCurrent()
            advanceTimeBy(199)
            runCurrent()
            assertFalse(vm.uiState.value.items.all { "hummus" in it.name.lowercase() })

            advanceTimeBy(1)
            runCurrent()
            val searchDeadline = System.currentTimeMillis() + 5000L
            while (vm.uiState.value.items.none { "hummus" in it.name.lowercase() } &&
                System.currentTimeMillis() < searchDeadline
            ) {
                Thread.sleep(10)
                runCurrent()
            }
            val hummusItem = vm.uiState.value.items.first { "hummus" in it.name.lowercase() }

            // Log hummus and verify provenance
            vm.logFood(hummusItem, MealSlot.DINNER, 150.0, "With pita")
            val logDeadline = System.currentTimeMillis() + 5000L
            while (diaryRepo.observeLogsForDate(targetDate.toString()).first().isEmpty() &&
                System.currentTimeMillis() < logDeadline
            ) {
                Thread.sleep(10)
                runCurrent()
            }
            val logged = diaryRepo.observeLogsForDate(targetDate.toString()).first().single()
            assertEquals(hummusItem.id, logged.catalogFoodId)
            assertEquals(AiSource.CATALOG, logged.aiSource)
            assertEquals(0L, userDb.countFoodLogProvenanceViolations())
        } finally {
            vm.viewModelScope.cancel()
            userDb.close()
            catalogDb.close()
            Dispatchers.resetMain()
        }
    }

    // =========================================================================
    // Helpers
    // =========================================================================

    private fun resolveCatalogAssetFile(): File {
        return listOf(
            File("src/main/assets/databases/catalog.db"),
            File("app/src/main/assets/databases/catalog.db"),
        ).firstOrNull { it.isFile }
            ?: error("Could not locate catalog.db in src/main/assets/databases or app/src/main/assets/databases")
    }

    private suspend fun UserDatabase.execRawSql(sql: String) {
        useWriterConnection { conn ->
            conn.usePrepared(sql) { it.step() }
        }
    }

    private suspend fun UserDatabase.querySingleLong(sql: String): Long {
        return useReaderConnection { conn ->
            conn.usePrepared(sql) { stmt ->
                assertTrue("Expected row for SQL: $sql", stmt.step())
                stmt.getLong(0)
            }
        }
    }

    private suspend fun UserDatabase.querySingleNullableLong(sql: String): Long? {
        return useReaderConnection { conn ->
            conn.usePrepared(sql) { stmt ->
                assertTrue("Expected row for SQL: $sql", stmt.step())
                if (stmt.isNull(0)) null else stmt.getLong(0)
            }
        }
    }

    private suspend fun UserDatabase.querySingleText(sql: String): String {
        return useReaderConnection { conn ->
            conn.usePrepared(sql) { stmt ->
                assertTrue("Expected row for SQL: $sql", stmt.step())
                stmt.getText(0)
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
                LEFT JOIN food_log_portions flp ON flp.food_log_id = fl.id
                WHERE (
                    typeof(fl.grams) IN ('integer', 'real')
                    AND fl.grams != 9e999
                    AND fl.grams != -9e999
                    AND fl.grams <= 1e9
                    AND (
                        flp.food_log_id IS NULL
                        OR (
                            typeof(flp.quantity) IN ('integer', 'real')
                            AND flp.quantity != 9e999
                            AND flp.quantity != -9e999
                            AND flp.quantity > 0.0
                            AND flp.quantity <= 1e9
                            AND typeof(flp.unit_label) = 'text'
                            AND length(trim(flp.unit_label, char(9, 10, 11, 12, 13, 32))) > 0
                            AND lower(trim(flp.unit_label, char(9, 10, 11, 12, 13, 32))) != 'g'
                        )
                    )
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

    private companion object {
        val CATALOG_FOODS_DOMAIN_VIOLATIONS_SQL = """
            SELECT COUNT(*) FROM catalog_foods
            WHERE (
                typeof(id) = 'integer' AND id > 0
                AND typeof(name) = 'text' AND length(trim(name, char(9, 10, 11, 12, 13, 32))) > 0
                AND typeof(brand) = 'text'
                AND typeof(kcal_per_100g) IN ('integer', 'real') AND kcal_per_100g != 9e999 AND kcal_per_100g != -9e999 AND kcal_per_100g >= 0.0 AND kcal_per_100g <= 1e9
                AND typeof(protein_per_100g) IN ('integer', 'real') AND protein_per_100g != 9e999 AND protein_per_100g != -9e999 AND protein_per_100g >= 0.0 AND protein_per_100g <= 1e9
                AND typeof(carbs_per_100g) IN ('integer', 'real') AND carbs_per_100g != 9e999 AND carbs_per_100g != -9e999 AND carbs_per_100g >= 0.0 AND carbs_per_100g <= 1e9
                AND typeof(fat_per_100g) IN ('integer', 'real') AND fat_per_100g != 9e999 AND fat_per_100g != -9e999 AND fat_per_100g >= 0.0 AND fat_per_100g <= 1e9
            ) IS NOT 1
        """.trimIndent()

        val CATALOG_FOOD_PORTIONS_DOMAIN_VIOLATIONS_SQL = """
            SELECT COUNT(*) FROM catalog_food_portions
            WHERE (
                typeof(id) = 'integer' AND id > 0
                AND typeof(catalog_food_id) = 'integer' AND catalog_food_id > 0
                AND typeof(unit_label) = 'text'
                AND length(trim(unit_label, char(9, 10, 11, 12, 13, 32))) > 0
                AND lower(trim(unit_label, char(9, 10, 11, 12, 13, 32))) != 'g'
                AND typeof(grams_per_unit) IN ('integer', 'real') AND grams_per_unit != 9e999 AND grams_per_unit != -9e999 AND grams_per_unit >= 0.1 AND grams_per_unit <= 1e9
                AND typeof(default_quantity) IN ('integer', 'real') AND default_quantity != 9e999 AND default_quantity != -9e999 AND default_quantity > 0.0 AND default_quantity <= 1e9
                AND typeof(sort_order) = 'integer' AND sort_order >= 0
            ) IS NOT 1
        """.trimIndent()
    }
}
