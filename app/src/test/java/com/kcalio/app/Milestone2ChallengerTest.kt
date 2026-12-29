package com.kcalio.app

import androidx.lifecycle.SavedStateHandle
import androidx.room3.useReaderConnection
import androidx.room3.useWriterConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.driver.bundled.SQLITE_OPEN_READONLY
import com.kcalio.app.data.local.Fts5QuerySanitizer
import com.kcalio.app.data.local.TestCatalogAndUserDbFixtures
import com.kcalio.app.data.local.catalog.CatalogDatabaseHolder
import com.kcalio.app.data.local.countFoodLogProvenanceViolations
import com.kcalio.app.data.local.countForeignKeyViolations
import com.kcalio.app.data.local.execRawSql
import com.kcalio.app.data.local.querySingleLong
import com.kcalio.app.data.local.querySingleNullableLong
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
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.time.Duration.Companion.seconds

class Milestone2ChallengerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    // =========================================================================
    // 1. Real catalog.db Asset Stress & Domain Probe
    // =========================================================================

    @Test
    fun probe1_realCatalogAsset_integrityDdlExplainPlanFtsCheckDomainAndSpotChecks() = runBlocking {
        val assetCatalog = TestCatalogAndUserDbFixtures.resolveCatalogAssetFile()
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
                "SELECT sql FROM sqlite_master WHERE type='table' AND name='catalog_foods'",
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
                "SELECT sql FROM sqlite_master WHERE type='table' AND name='catalog_food_portions'",
            ).use { stmt ->
                assertTrue(stmt.step())
                stmt.getText(0)
            }
            assertTrue(portionsSql.contains("`catalog_food_id` INTEGER NOT NULL"))
            assertTrue(portionsSql.contains("`unit_label` TEXT NOT NULL"))
            assertTrue(portionsSql.contains("`grams_per_unit` REAL NOT NULL"))
            assertTrue(portionsSql.contains("ON DELETE CASCADE"))

            val ftsSql = roConn.prepare(
                "SELECT sql FROM sqlite_master WHERE type='table' AND name='catalog_foods_fts'",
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
                """.trimIndent(),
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

            // Total row count threshold (USDA Foundation + SR Legacy + curated Philippine foods) & zero §6.2 domain violations
            val totalRows = roConn.prepare("SELECT COUNT(*) FROM catalog_foods").use { stmt ->
                assertTrue(stmt.step())
                stmt.getLong(0)
            }
            assertTrue("Expected >= 8000 catalog_foods rows, got $totalRows", totalRows >= 8000L)

            val violations = roConn.prepare(TestCatalogAndUserDbFixtures.CATALOG_FOODS_DOMAIN_VIOLATIONS_SQL).use { stmt ->
                assertTrue(stmt.step())
                stmt.getLong(0)
            }
            assertEquals(0L, violations)

            val portionViolations = roConn.prepare(
                TestCatalogAndUserDbFixtures.CATALOG_FOOD_PORTIONS_DOMAIN_VIOLATIONS_SQL,
            ).use { stmt ->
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

            // Unconditionally verify Foundation Food 321358 (Hummus, commercial) has Atwater energy & default portion
            roConn.prepare(
                """
                SELECT c.kcal_per_100g, p.unit_label, p.grams_per_unit
                FROM catalog_foods c
                LEFT JOIN catalog_food_portions p ON p.catalog_food_id = c.id AND p.sort_order = 0
                WHERE c.id = 321358
                """.trimIndent(),
            ).use { stmt ->
                assertTrue("Missing Foundation Food 321358 (Hummus, commercial)", stmt.step())
                assertTrue(stmt.getDouble(0) > 0.0)
                assertFalse("Expected non-null default portion unit for Hummus 321358", stmt.isNull(1))
                assertEquals("tbsp", stmt.getText(1))
                assertEquals(16.95, stmt.getDouble(2), 1e-6)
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
            val roomCount = catalogDb.catalogDao().countFoods()
            assertTrue("Expected >= 8000 catalog foods via Room, got $roomCount", roomCount >= 8000L)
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
        TestCatalogAndUserDbFixtures.resolveCatalogAssetFile().copyTo(assetCopy, overwrite = true)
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
            for (i in 1..50) {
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
            }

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

            // 3. Adversarial FTS5 & token queries across ALL, RECENTS, FAVORITES with explicit expected CUSTOM hits
            val nfdCreme = Normalizer.normalize("Crème Brûlée", Normalizer.Form.NFD)
            val expectedCustomHitsByQuery = listOf(
                nfdCreme to customCremeId,
                "O'Brien's" to customCremeId,
                "Coca-Cola" to customColaId,
                "10:00" to customColaId,
                "AND OR NOT *" to customColaId,
            )
            for (filter in listOf(CatalogFilter.ALL, CatalogFilter.RECENTS, CatalogFilter.FAVORITES)) {
                for ((query, expectedCustomId) in expectedCustomHitsByQuery) {
                    val res = catalogRepo.searchFoods(query = query, filter = filter, limit = 60)
                    assertTrue(
                        "Expected CUSTOM food $expectedCustomId for query='$query' filter=$filter, got ${res.map { it.sourceType to it.id }}",
                        res.any { it.sourceType == FoodOriginType.CUSTOM && it.id == expectedCustomId },
                    )
                }

                // Punctuation-only & blank queries fall back to populated browse list safely
                assertEquals(60, catalogRepo.searchFoods("", filter, 60).size)
                assertEquals(60, catalogRepo.searchFoods("---", filter, 60).size)
                assertEquals(60, catalogRepo.searchFoods("'", filter, 60).size)

                // SQL injection payload does not throw and matches nothing
                assertTrue(
                    catalogRepo.searchFoods("'; DROP TABLE catalog_foods; --", filter, 60).isEmpty(),
                )
            }

            // Verify Fts5QuerySanitizer handles punctuation-only & SQL injection strings safely
            assertNull(Fts5QuerySanitizer.sanitize(""))
            assertNull(Fts5QuerySanitizer.sanitize("   "))
            assertNull(Fts5QuerySanitizer.sanitize("---"))
            assertNull(Fts5QuerySanitizer.sanitize("'"))
            assertEquals("\"AND\"* \"OR\"* \"NOT\"*", Fts5QuerySanitizer.sanitize("AND OR NOT *"))
            assertEquals("\"OR\"* \"AND\"* \"foo\"* \"bar\"*", Fts5QuerySanitizer.sanitize("(OR) AND * \"foo:bar\""))

            // Verify catalog_foods was NOT dropped by SQL injection query
            val remainingCatalogRows = catalogDb.catalogDao().countFoods()
            assertTrue("Expected >= 8000 catalog rows after SQLi probe, got $remainingCatalogRows", remainingCatalogRows >= 8000L)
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
        TestCatalogAndUserDbFixtures.resolveCatalogAssetFile().copyTo(assetCopy, overwrite = true)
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
            val totalCopied = AtomicInteger(0)
            val totalSearches = AtomicInteger(0)
            coroutineScope {
                val jobs = (0 until workerCount).map { workerIdx ->
                    async(Dispatchers.IO) {
                        repeat(iterations) { iter ->
                            val date = baseDate.plusDays(((workerIdx + iter) % 4).toLong() + 1L)
                            val catId = sampleCatalogIds[(workerIdx + iter) % sampleCatalogIds.size]
                            val custId = seedCustomIds[(workerIdx + iter) % seedCustomIds.size]

                            val catalogLogId = diaryRepo.logCatalogFood(
                                date = date,
                                mealSlot = MealSlot.entries[(workerIdx + iter) % MealSlot.entries.size],
                                catalogFoodId = catId,
                                grams = 100.0 + iter,
                            )
                            assertTrue(catalogLogId > 0L)
                            val customLogId = diaryRepo.logCustomFood(
                                date = date,
                                mealSlot = MealSlot.DINNER,
                                customFoodId = custId,
                                grams = 75.0,
                            )
                            assertTrue(customLogId > 0L)
                            catalogRepo.setCatalogFavorite(catId, isFavorite = (iter % 2 == 0))
                            catalogRepo.setCustomFoodFavorite(custId, isFavorite = (workerIdx % 2 == 0))
                            weightRepo.upsertWeight(date, 70.0 + (workerIdx + iter) * 0.1)

                            if (iter % 5 == 0) {
                                val copied = diaryRepo.copyYesterdayLogs(date)
                                assertTrue("copyYesterdayLogs must return >= 0", copied >= 0)
                                totalCopied.addAndGet(copied)
                            }
                            if (iter % 3 == 0) {
                                val filter = CatalogFilter.entries[(workerIdx + iter) % CatalogFilter.entries.size]
                                val hits = catalogRepo.searchFoods("chicken", filter = filter, limit = 25)
                                if (filter == CatalogFilter.ALL) {
                                    assertTrue("Expected ALL search for 'chicken' to return matches", hits.isNotEmpty())
                                }
                                totalSearches.incrementAndGet()
                            }
                        }
                    }
                }
                jobs.awaitAll()
            }

            val directLogs = 3L + (workerCount * iterations * 2L)
            assertEquals(workerCount * (iterations / 3), totalSearches.get())
            assertTrue("Expected concurrent copyYesterdayLogs to copy at least 1 row", totalCopied.get() > 0)
            assertEquals(
                directLogs + totalCopied.get().toLong(),
                userDb.querySingleLong("SELECT COUNT(*) FROM food_logs"),
            )
            assertEquals(seedCustomIds.size.toLong(), userDb.querySingleLong("SELECT COUNT(*) FROM custom_foods"))
            assertEquals(4L, userDb.querySingleLong("SELECT COUNT(*) FROM weight_logs"))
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
        TestCatalogAndUserDbFixtures.resolveCatalogAssetFile().copyTo(assetCopy, overwrite = true)
        val catalogDb = CatalogDatabaseHolder.createFileCatalogDatabaseForTest(assetCopy.absolutePath)
        val userDb = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        val clock = AtomicLong(1_700_000_000_000L)
        val customRepo = RoomCustomFoodRepository(userDb, nowEpochMs = clock::incrementAndGet)
        val diaryRepo = RoomDiaryRepository(userDb, nowEpochMs = clock::incrementAndGet, catalogDatabase = catalogDb)

        try {
            val catalogItem = catalogDb.catalogDao().browseAlphabetical(1).first()
            val catalogId = catalogItem.id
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

            diaryRepo.logCatalogFood(
                date = leapDay,
                mealSlot = MealSlot.BREAKFAST,
                catalogFoodId = catalogId,
                grams = 100.0,
                notes = "Catalog leap",
                portionQuantity = 2.0,
                portionUnit = "servings",
            )
            diaryRepo.logCustomFood(
                date = leapDay,
                mealSlot = MealSlot.LUNCH,
                customFoodId = customId,
                grams = 150.0,
                notes = "Custom leap",
                portionQuantity = 1.5,
                portionUnit = "bowls",
            )
            diaryRepo.logQuickAdd(
                date = leapDay,
                mealSlot = MealSlot.SNACKS,
                foodName = "Manual Quick",
                kcal = 120.0,
                proteinG = 2.0,
                carbsG = 15.0,
                fatG = 4.0,
                grams = 0.0,
                notes = "Quick leap",
                portionQuantity = 1.0,
                portionUnit = "bar",
            )

            // Insert CLOUD_BYOK (both unlinked and custom-linked) and ON_DEVICE_NANO rows directly to test all §6.3 branches
            userDb.useReaderConnection { } // ensure opened
            val nowTs = clock.incrementAndGet()
            userDb.execRawSql(
                """
                INSERT INTO food_logs(date_iso, meal_slot, food_name, grams, kcal, protein_g, carbs_g, fat_g, ai_source, notes, created_at, updated_at, deleted_at)
                VALUES ('2024-02-29', 'DINNER', 'AI Cloud Unlinked', 180.0, 320.0, 22.0, 30.0, 12.0, 'CLOUD_BYOK', 'Est', $nowTs, $nowTs, NULL);
                """.trimIndent(),
            )
            userDb.execRawSql(
                """
                INSERT INTO food_logs(date_iso, meal_slot, food_name, grams, kcal, protein_g, carbs_g, fat_g, ai_source, notes, created_at, updated_at, deleted_at)
                VALUES ('2024-02-29', 'DINNER', 'AI Cloud Cached', 100.0, 200.0, 15.0, 20.0, 6.0, 'CLOUD_BYOK', 'Cached', ${nowTs + 1}, ${nowTs + 1}, NULL);
                """.trimIndent(),
            )
            val cachedByokId = userDb.querySingleLong("SELECT MAX(id) FROM food_logs")
            userDb.execRawSql(
                "INSERT INTO food_log_custom_sources(food_log_id, custom_food_id) VALUES ($cachedByokId, $customId);",
            )
            userDb.execRawSql(
                """
                INSERT INTO food_logs(date_iso, meal_slot, food_name, grams, kcal, protein_g, carbs_g, fat_g, ai_source, notes, created_at, updated_at, deleted_at)
                VALUES ('2024-02-29', 'SNACKS', 'AI Nano Estimate', 90.0, 150.0, 8.0, 18.0, 5.0, 'ON_DEVICE_NANO', 'Offline', ${nowTs + 2}, ${nowTs + 2}, NULL);
                """.trimIndent(),
            )

            val leapBefore = withTimeout(5.seconds) { diaryRepo.observeLogsForDate(leapDay.toString()).first() }
            assertEquals(6, leapBefore.size)

            val copiedLeapCount = diaryRepo.copyYesterdayLogs(marchFirstLeap)
            assertEquals(6, copiedLeapCount)

            // Prior-day immutability check
            val leapAfter = withTimeout(5.seconds) { diaryRepo.observeLogsForDate(leapDay.toString()).first() }
            assertEquals(leapBefore, leapAfter)

            val marchEntries = withTimeout(5.seconds) { diaryRepo.observeLogsForDate(marchFirstLeap.toString()).first() }
            assertEquals(6, marchEntries.size)

            val copiedCatalog = marchEntries.single { it.aiSource == AiSource.CATALOG }
            assertEquals(catalogId, copiedCatalog.catalogFoodId)
            assertEquals(100.0, copiedCatalog.grams, 1e-9)
            assertEquals(catalogItem.kcalPer100g, copiedCatalog.kcal, 1e-9)
            assertEquals("Catalog leap", copiedCatalog.notes)
            assertEquals(2.0, copiedCatalog.portionQuantity!!, 1e-9)
            assertEquals("serving", copiedCatalog.portionUnit)

            val copiedCustom = marchEntries.single { it.aiSource == AiSource.MANUAL && it.customFoodId == customId }
            assertEquals(150.0, copiedCustom.grams, 1e-9)
            assertEquals(300.0, copiedCustom.kcal, 1e-9)
            assertEquals("Custom leap", copiedCustom.notes)
            assertEquals(1.5, copiedCustom.portionQuantity!!, 1e-9)
            assertEquals("bowl", copiedCustom.portionUnit)

            val copiedQuick = marchEntries.single {
                it.aiSource == AiSource.MANUAL && it.catalogFoodId == null && it.customFoodId == null
            }
            assertEquals(0.0, copiedQuick.grams, 1e-9)
            assertEquals(120.0, copiedQuick.kcal, 1e-9)
            assertEquals("Quick leap", copiedQuick.notes)
            assertEquals(1.0, copiedQuick.portionQuantity!!, 1e-9)
            assertEquals("bar", copiedQuick.portionUnit)

            val copiedByokUnlinked = marchEntries.single { it.aiSource == AiSource.CLOUD_BYOK && it.customFoodId == null }
            assertEquals(180.0, copiedByokUnlinked.grams, 1e-9)
            assertEquals(320.0, copiedByokUnlinked.kcal, 1e-9)
            assertEquals("Est", copiedByokUnlinked.notes)
            assertNull(copiedByokUnlinked.portionQuantity)
            assertNull(copiedByokUnlinked.portionUnit)

            val copiedByokCached = marchEntries.single { it.aiSource == AiSource.CLOUD_BYOK && it.customFoodId == customId }
            assertEquals(100.0, copiedByokCached.grams, 1e-9)
            assertEquals(200.0, copiedByokCached.kcal, 1e-9)
            assertEquals("Cached", copiedByokCached.notes)

            val copiedNano = marchEntries.single { it.aiSource == AiSource.ON_DEVICE_NANO }
            assertEquals(90.0, copiedNano.grams, 1e-9)
            assertEquals(150.0, copiedNano.kcal, 1e-9)
            assertEquals("Offline", copiedNano.notes)

            // Non-leap month boundary: 2026-02-28 -> 2026-03-01 -> 2026-03-02
            val nonLeapFeb28 = LocalDate.of(2026, 2, 28)
            val march1 = LocalDate.of(2026, 3, 1)
            val march2 = LocalDate.of(2026, 3, 2)
            diaryRepo.logQuickAdd(nonLeapFeb28, MealSlot.BREAKFAST, "Feb 28 Toast", 140.0, 4.0, 26.0, 2.0)
            assertEquals(1, diaryRepo.copyYesterdayLogs(march1))
            assertEquals(1, diaryRepo.copyYesterdayLogs(march2))
            val march2Entry = withTimeout(5.seconds) { diaryRepo.observeLogsForDate(march2.toString()).first() }.single()
            assertEquals("Feb 28 Toast", march2Entry.foodName)
            assertEquals(140.0, march2Entry.kcal, 1e-9)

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
            val empty = withTimeout(5.seconds) { weightRepo.observeSevenDayRollingAverage(anchor.toString()).first() }
            assertEquals("2025-12-28", empty.windowStartIso)
            assertEquals("2026-01-03", empty.windowEndIso)
            assertNull(empty.averageKg)
            assertEquals(0, empty.sampleCount)

            // 1-sample window at boundary min 1.0 kg (and entry outside window ignored)
            weightRepo.upsertWeight(LocalDate.of(2025, 12, 27), 99.9) // outside
            weightRepo.upsertWeight(LocalDate.of(2025, 12, 28), 1.0)  // inside start endpoint
            val oneSample = withTimeout(5.seconds) { weightRepo.observeSevenDayRollingAverage(anchor.toString()).first() }
            assertEquals(1, oneSample.sampleCount)
            assertEquals(1.0, oneSample.averageKg!!, 1e-9)

            // Sparse window with boundary max 700.0 kg
            weightRepo.upsertWeight(LocalDate.of(2026, 1, 1), 700.0)
            val sparse = withTimeout(5.seconds) { weightRepo.observeSevenDayRollingAverage(anchor.toString()).first() }
            assertEquals(2, sparse.sampleCount)
            assertEquals(350.5, sparse.averageKg!!, 1e-9)

            // Soft delete + resurrection clears deleted_at
            assertEquals(1, weightRepo.softDeleteWeight(LocalDate.of(2026, 1, 1)))
            assertNotNull(userDb.querySingleNullableLong("SELECT deleted_at FROM weight_logs WHERE date_iso='2026-01-01'"))
            val afterDelete = withTimeout(5.seconds) { weightRepo.observeSevenDayRollingAverage(anchor.toString()).first() }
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

            val full = withTimeout(5.seconds) { weightRepo.observeSevenDayRollingAverage(anchor.toString()).first() }
            assertEquals(7, full.sampleCount)
            assertEquals(71.5, full.averageKg!!, 1e-9)
        } finally {
            userDb.close()
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun probe3_catalogViewModel_realCatalogDb_searchAndPortionLogFlow() = runBlocking {
        CatalogViewModel.prewarmDefaultBrowsePayload(null)
        val testDispatcher = UnconfinedTestDispatcher()
        Dispatchers.setMain(testDispatcher)
        val assetCopy = File(tempFolder.newFolder(), "catalog_vm_probe.db")
        TestCatalogAndUserDbFixtures.resolveCatalogAssetFile().copyTo(assetCopy, overwrite = true)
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
            val initialState = withTimeout(5.seconds) {
                vm.uiState.first { !it.isLoading && it.items.isNotEmpty() }
            }
            assertEquals(60, initialState.items.size)
            assertEquals(MealSlot.DINNER, initialState.defaultMealSlot)

            // Search real catalog.db for "hummus" (advance TestCoroutineScheduler so CatalogViewModel's 200ms debounce fires)
            vm.updateQuery("hummus")
            testDispatcher.scheduler.advanceTimeBy(CatalogViewModel.SEARCH_DEBOUNCE_MS)
            testDispatcher.scheduler.runCurrent()
            val hummusState = withTimeout(5.seconds) {
                vm.uiState.first { state ->
                    state.appliedQuery == "hummus" &&
                        state.items.any { it.id == 321358L }
                }
            }
            val hummusItem = hummusState.items.first { it.id == 321358L }

            // Log hummus using non-deprecated 6-arg logFood with explicit portion unit & quantity
            vm.logFood(
                item = hummusItem,
                quantity = 2.0,
                unit = "tbsp",
                grams = 33.9,
                mealSlot = MealSlot.DINNER,
                notes = "With pita",
            )
            val logged = withTimeout(5.seconds) {
                diaryRepo.observeLogsForDate(targetDate.toString()).first { it.isNotEmpty() }
            }.single()
            assertEquals(hummusItem.id, logged.catalogFoodId)
            assertEquals(AiSource.CATALOG, logged.aiSource)
            assertEquals(2.0, logged.portionQuantity!!, 1e-9)
            assertEquals("tbsp", logged.portionUnit)
            assertEquals(33.9, logged.grams, 1e-9)
            assertEquals("With pita", logged.notes)
            assertEquals(0L, userDb.countFoodLogProvenanceViolations())
        } finally {
            vm.cancelAndJoinScope()
            CatalogViewModel.prewarmDefaultBrowsePayload(null)
            userDb.close()
            catalogDb.close()
            Dispatchers.resetMain()
        }
    }
}
