package com.kcalio.app.data.local.catalog

import androidx.room3.useReaderConnection
import androidx.room3.useWriterConnection
import androidx.sqlite.SQLiteException
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.driver.bundled.SQLITE_OPEN_READONLY
import com.kcalio.app.data.local.Fts5QuerySanitizer
import com.kcalio.app.data.local.TestCatalogAndUserDbFixtures
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class CatalogDatabaseTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun assetCatalogDb_hasValidIntegrityPragmasSchemaAndZeroSidecars() = runBlocking {
        val catalogFile = TestCatalogAndUserDbFixtures.resolveCatalogAssetFile()
        val assetDir = catalogFile.parentFile!!
        assertNoSidecarFiles(assetDir, catalogFile.name)

        // 1. Inspect the raw asset file directly with BundledSQLiteDriver in read-only mode
        val rawDriver = BundledSQLiteDriver()
        val rawConn = rawDriver.open(catalogFile.absolutePath, SQLITE_OPEN_READONLY)
        try {
            val integrity = rawConn.prepare("PRAGMA integrity_check;").use { stmt ->
                assertTrue(stmt.step())
                stmt.getText(0)
            }
            assertEquals("ok", integrity)

            val userVersion = rawConn.prepare("PRAGMA user_version;").use { stmt ->
                assertTrue(stmt.step())
                stmt.getLong(0)
            }
            assertEquals(2L, userVersion)

            val journalMode = rawConn.prepare("PRAGMA journal_mode;").use { stmt ->
                assertTrue(stmt.step())
                stmt.getText(0).lowercase()
            }
            assertEquals("delete", journalMode)
        } finally {
            rawConn.close()
        }

        // 2. Copy asset to temp folder and verify FTS5 integrity-check (rank=1) on writable temp copy
        val tempCopy = copyAssetToTemp(catalogFile)
        val rwConn = BundledSQLiteDriver().open(tempCopy.absolutePath)
        try {
            rwConn.prepare("INSERT INTO `catalog_foods_fts`(`catalog_foods_fts`, rank) VALUES('integrity-check', 1);").use {
                it.step()
            }
        } finally {
            rwConn.close()
        }

        // 3. Open temp copy through Room CatalogDatabaseHolder
        // (TRUNCATE + ReadOnlyCatalogSQLiteDriver) so Room's .lck file never pollutes assets/databases/
        val db = CatalogDatabaseHolder.createFileCatalogDatabaseForTest(tempCopy.absolutePath)
        try {
            val roomJournalMode = db.useReaderConnection { conn ->
                conn.usePrepared("PRAGMA journal_mode;") { stmt ->
                    assertTrue(stmt.step())
                    stmt.getText(0).lowercase()
                }
            }
            assertEquals("truncate", roomJournalMode)

            val roomIntegrity = db.useReaderConnection { conn ->
                conn.usePrepared("PRAGMA integrity_check;") { stmt ->
                    assertTrue(stmt.step())
                    stmt.getText(0)
                }
            }
            assertEquals("ok", roomIntegrity)

            val roomUserVersion = db.useReaderConnection { conn ->
                conn.usePrepared("PRAGMA user_version;") { stmt ->
                    assertTrue(stmt.step())
                    stmt.getLong(0)
                }
            }
            assertEquals(2L, roomUserVersion)

            // Verify table and index inventory
            val tables = db.useReaderConnection { conn ->
                conn.usePrepared("SELECT name FROM sqlite_master WHERE type = 'table'") { stmt ->
                    buildSet {
                        while (stmt.step()) add(stmt.getText(0))
                    }
                }
            }
            assertTrue("Missing catalog_foods in $tables", "catalog_foods" in tables)
            assertTrue("Missing catalog_food_portions in $tables", "catalog_food_portions" in tables)
            assertTrue("Missing catalog_foods_fts in $tables", "catalog_foods_fts" in tables)
            assertTrue("Missing room_master_table in $tables", "room_master_table" in tables)

            val indexes = db.useReaderConnection { conn ->
                conn.usePrepared("SELECT name FROM sqlite_master WHERE type = 'index'") { stmt ->
                    buildSet {
                        while (stmt.step()) add(stmt.getText(0))
                    }
                }
            }
            assertTrue("Missing idx_catalog_foods_name in $indexes", "idx_catalog_foods_name" in indexes)
            assertTrue(
                "Missing idx_catalog_food_portions_food_sort in $indexes",
                "idx_catalog_food_portions_food_sort" in indexes,
            )

            // Verify unique index & FK on catalog_food_portions
            val portionIndexUnique = db.useReaderConnection { conn ->
                conn.usePrepared("PRAGMA index_list('catalog_food_portions')") { stmt ->
                    var foundUnique = false
                    while (stmt.step()) {
                        if (stmt.getText(1) == "idx_catalog_food_portions_food_sort") {
                            assertEquals(1L, stmt.getLong(2))
                            foundUnique = true
                        }
                    }
                    foundUnique
                }
            }
            assertTrue("Expected unique idx_catalog_food_portions_food_sort", portionIndexUnique)

            val portionFkCount = db.useReaderConnection { conn ->
                conn.usePrepared("PRAGMA foreign_key_list('catalog_food_portions')") { stmt ->
                    var count = 0
                    while (stmt.step()) {
                        assertEquals("catalog_foods", stmt.getText(2))
                        assertEquals("catalog_food_id", stmt.getText(3))
                        assertEquals("id", stmt.getText(4))
                        assertEquals("NO ACTION", stmt.getText(5).uppercase())
                        assertEquals("CASCADE", stmt.getText(6).uppercase())
                        count++
                    }
                    count
                }
            }
            assertEquals(1, portionFkCount)

            val fkViolations = db.useReaderConnection { conn ->
                conn.usePrepared("PRAGMA foreign_key_check;") { stmt ->
                    var count = 0
                    while (stmt.step()) count++
                    count
                }
            }
            assertEquals(0, fkViolations)

            // Verify catalog_foods and catalog_foods_fts DDL options match Room 3.0.3 verbatim backtick syntax
            val baseTableSql = db.useReaderConnection { conn ->
                conn.usePrepared("SELECT sql FROM sqlite_master WHERE type = 'table' AND name = 'catalog_foods'") { stmt ->
                    assertTrue(stmt.step())
                    stmt.getText(0)
                }
            }
            assertTrue(baseTableSql.contains("`id` INTEGER NOT NULL"))
            assertTrue(baseTableSql.contains("`name` TEXT NOT NULL COLLATE NOCASE"))
            assertTrue(baseTableSql.contains("PRIMARY KEY(`id`)"))

            val ftsCreateSql = db.useReaderConnection { conn ->
                conn.usePrepared("SELECT sql FROM sqlite_master WHERE type = 'table' AND name = 'catalog_foods_fts'") { stmt ->
                    assertTrue(stmt.step())
                    stmt.getText(0)
                }
            }
            assertTrue("Unexpected FTS5 DDL: $ftsCreateSql", ftsCreateSql.contains("USING FTS5"))
            assertTrue("Missing backtick tokenizer in: $ftsCreateSql", ftsCreateSql.contains("tokenize=`unicode61 remove_diacritics 2`"))
            assertTrue("Missing backtick content in: $ftsCreateSql", ftsCreateSql.contains("content=`catalog_foods`"))
            assertTrue("Missing backtick content_rowid in: $ftsCreateSql", ftsCreateSql.contains("content_rowid=`id`"))

            // Verify room_master_table identity_hash matches exported schema 2.json
            val runtimeIdentityHash = db.useReaderConnection { conn ->
                conn.usePrepared("SELECT identity_hash FROM room_master_table WHERE id = 42") { stmt ->
                    assertTrue("Missing row id=42 in room_master_table", stmt.step())
                    stmt.getText(0)
                }
            }
            val expectedIdentityHash = TestCatalogAndUserDbFixtures.resolveCatalogIdentityHash(version = 2)
            assertEquals(
                "Runtime identity hash mismatch vs CatalogDatabase/2.json",
                expectedIdentityHash,
                runtimeIdentityHash,
            )

            // Verify Foundation + SR Legacy population (> 7,000 foods) and zero §6.2 domain violations
            val totalCount = db.catalogDao().countFoods()
            assertTrue("Expected > 7000 catalog foods, got $totalCount", totalCount > 7000L)

            val violations = db.useReaderConnection { conn ->
                conn.usePrepared(TestCatalogAndUserDbFixtures.CATALOG_FOODS_DOMAIN_VIOLATIONS_SQL) { stmt ->
                    assertTrue(stmt.step())
                    stmt.getLong(0)
                }
            }
            assertEquals("Expected zero §6.2 catalog_foods domain violations", 0L, violations)

            val portionViolations = db.useReaderConnection { conn ->
                conn.usePrepared(TestCatalogAndUserDbFixtures.CATALOG_FOOD_PORTIONS_DOMAIN_VIOLATIONS_SQL) { stmt ->
                    assertTrue(stmt.step())
                    stmt.getLong(0)
                }
            }
            assertEquals("Expected zero §6.2 catalog_food_portions domain violations", 0L, portionViolations)
        } finally {
            db.close()
        }

        // Opening catalog.db must leave zero sidecar files in assets/databases/
        assertNoSidecarFiles(assetDir, catalogFile.name)
    }

    @Test
    fun catalogDao_searchFtsSanitizedQueriesAndReadOnlyEnforcement() = runBlocking {
        val catalogFile = TestCatalogAndUserDbFixtures.resolveCatalogAssetFile()
        val tempCopy = copyAssetToTemp(catalogFile)
        val db = CatalogDatabaseHolder.createFileCatalogDatabaseForTest(tempCopy.absolutePath)
        try {
            val dao = db.catalogDao()

            // Queries expected to return concrete matching rows in catalog.db
            val colaResults = dao.searchFts(Fts5QuerySanitizer.sanitize("Coca-Cola")!!, limit = 25)
            assertTrue("Expected non-empty matches for 'Coca-Cola'", colaResults.isNotEmpty())
            assertTrue(
                "Expected Coca-Cola catalog row 171884 in $colaResults",
                colaResults.any { it.id == 171884L },
            )

            val obrienResults = dao.searchFts(Fts5QuerySanitizer.sanitize("O'Brien")!!, limit = 25)
            assertTrue("Expected non-empty matches for 'O'Brien'", obrienResults.isNotEmpty())
            assertTrue(
                "Expected O'Brien potatoes rows in $obrienResults",
                obrienResults.map { it.id }.containsAll(listOf(170453L, 170454L, 170498L)),
            )

            val roastedResults = dao.searchFts(Fts5QuerySanitizer.sanitize("\"roasted\"")!!, limit = 25)
            assertTrue("Expected non-empty matches for '\"roasted\"'", roastedResults.isNotEmpty())
            assertTrue(
                "Expected all results to match 'roasted'",
                roastedResults.all {
                    "roasted" in it.name.lowercase() || "roasted" in it.brand.lowercase()
                },
            )

            // Adversarial punctuation/operator/diacritic queries must sanitize and execute without SQLITE_ERROR
            val nonMatchingAdversarial = listOf(
                "O'Brien's" to "\"O\"* \"Brien\"* \"s\"*",
                "10:00" to "\"10\"* \"00\"*",
                "AND OR NOT *" to "\"AND\"* \"OR\"* \"NOT\"*",
                "Crème Brûlée" to "\"Crème\"* \"Brûlée\"*",
            )
            nonMatchingAdversarial.forEach { (rawQuery, expectedSanitized) ->
                val sanitized = Fts5QuerySanitizer.sanitize(rawQuery)
                assertNotNull("Expected non-null sanitized query for '$rawQuery'", sanitized)
                assertEquals(expectedSanitized, sanitized)
                val results = dao.searchFts(sanitized!!, limit = 25)
                if (rawQuery == "10:00" || rawQuery == "Crème Brûlée") {
                    assertTrue("Expected no catalog matches for '$rawQuery'", results.isEmpty())
                }
            }

            // Common USDA Foundation / SR Legacy foods return concrete matches & valid hydration
            val chickenSanitized = Fts5QuerySanitizer.sanitize("chicken")!!
            val chickenMatches = dao.searchFts(chickenSanitized, limit = 20)
            assertTrue("Expected chicken matches in catalog.db", chickenMatches.isNotEmpty())
            assertTrue(
                "Expected every chicken match to contain 'chicken' in name or brand",
                chickenMatches.all {
                    "chicken" in it.name.lowercase() || "chicken" in it.brand.lowercase()
                },
            )
            val firstChicken = chickenMatches.first()
            assertEquals(firstChicken, dao.getById(firstChicken.id))
            assertEquals(
                chickenMatches.map { it.id }.toSet(),
                dao.getByIds(chickenMatches.map { it.id }).map { it.id }.toSet(),
            )

            // Unconditionally verify portion hydration on a known chicken entry with portions (167659)
            val chickenWithPortion = dao.getById(167659L)
            assertNotNull("Expected catalog food 167659 to exist", chickenWithPortion)
            assertEquals("cup", chickenWithPortion!!.defaultUnitLabel)
            val singlePortions = dao.getPortionsForFood(167659L)
            assertTrue("Expected portion rows for ${chickenWithPortion.name}", singlePortions.isNotEmpty())
            assertEquals("cup", singlePortions.first().unitLabel)
            assertEquals(0, singlePortions.first().sortOrder)
            val batchPortions = dao.getPortionsForFoods(listOf(167659L) + chickenMatches.map { it.id })
            assertTrue(batchPortions.any { it.catalogFoodId == 167659L })

            val appleSanitized = Fts5QuerySanitizer.sanitize("apple")!!
            val appleMatches = dao.searchFts(appleSanitized, limit = 20)
            assertTrue("Expected apple matches in catalog.db", appleMatches.isNotEmpty())
            assertTrue(
                appleMatches.all { "apple" in it.name.lowercase() || "apple" in it.brand.lowercase() },
            )

            // Curated Philippine staples and chains are indexed in FTS5 and retrievable
            listOf(
                "jollibee",
                "chowking",
                "adobo",
                "sinigang",
                "tapsilog",
                "mang inasal",
                "pandesal",
                "halo-halo",
                "lumpiang shanghai",
            ).forEach { query ->
                val sanitized = Fts5QuerySanitizer.sanitize(query)!!
                val matches = dao.searchFts(sanitized, limit = 20)
                assertTrue("Expected Philippine catalog matches for '$query'", matches.isNotEmpty())
            }

            val browsed = dao.browseAlphabetical(limit = 15)
            assertEquals(15, browsed.size)

            // Verify exact CatalogDao.browseCurated query (including LEFT JOIN catalog_food_portions)
            // uses PRIMARY KEY range seek + unique portion index (no full-table temp B-Tree sort)
            val curated = dao.browseCuratedFirst(limit = 60)
            assertEquals(60, curated.size)
            assertTrue("Expected curated Philippine rows first", curated.all { it.id >= 90_000_000L })
            val planDetails = db.useReaderConnection { conn ->
                conn.usePrepared(
                    """
                    EXPLAIN QUERY PLAN
                    SELECT
                        c.id,
                        c.name,
                        c.brand,
                        c.kcal_per_100g,
                        c.protein_per_100g,
                        c.carbs_per_100g,
                        c.fat_per_100g,
                        p.unit_label AS default_unit_label,
                        p.grams_per_unit AS default_grams_per_unit,
                        p.default_quantity AS default_quantity
                    FROM catalog_foods c
                    LEFT JOIN catalog_food_portions p ON p.catalog_food_id = c.id AND p.sort_order = 0
                    WHERE c.id >= 90000000
                    ORDER BY c.id ASC
                    LIMIT 60
                    """.trimIndent(),
                ) { stmt ->
                    buildList {
                        while (stmt.step()) add(stmt.getText(3))
                    }
                }
            }.joinToString(" | ")
            assertFalse(
                "browseCurated must not use TEMP B-TREE sort; got plan: $planDetails",
                planDetails.contains("TEMP B-TREE", ignoreCase = true),
            )
            assertTrue(
                "Expected PRIMARY KEY range search; got plan: $planDetails",
                planDetails.contains("SEARCH", ignoreCase = true) &&
                    planDetails.contains("INTEGER PRIMARY KEY", ignoreCase = true),
            )
            assertTrue(
                "Expected idx_catalog_food_portions_food_sort LEFT-JOIN lookup; got plan: $planDetails",
                planDetails.contains("idx_catalog_food_portions_food_sort", ignoreCase = true) &&
                    planDetails.contains("LEFT-JOIN", ignoreCase = true),
            )

            // Writes on CatalogDatabase must fail with SQLITE_READONLY
            val writeStatements = listOf(
                "DELETE FROM catalog_foods WHERE id = ${firstChicken.id}",
                "UPDATE catalog_foods SET name = 'Tampered' WHERE id = ${firstChicken.id}",
                "INSERT INTO catalog_foods(id, name, brand, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g) VALUES (99999999, 'Hack', '', 0.0, 0.0, 0.0, 0.0)",
                "INSERT INTO catalog_food_portions(id, catalog_food_id, unit_label, grams_per_unit, default_quantity, sort_order) VALUES (99999999, ${firstChicken.id}, 'piece', 100.0, 1.0, 99)",
            )
            writeStatements.forEach { sql ->
                try {
                    db.useWriterConnection { conn ->
                        conn.usePrepared(sql) { stmt ->
                            stmt.step()
                        }
                    }
                    fail("Expected SQLITE_READONLY failure for write SQL: $sql")
                } catch (e: SQLiteException) {
                    val msg = e.message.orEmpty().lowercase()
                    assertTrue(
                        "Expected SQLITE_READONLY message for '$sql', got: ${e.message}",
                        "readonly" in msg || "read-only" in msg,
                    )
                }
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun catalogDatabaseHolder_invalidatesStaleCopyOnRevisionChangeAndKeepsCurrentCopy() {
        val dir = tempFolder.newFolder("catalog_rev_test")
        val dbFile = File(dir, "catalog.db")
        val walFile = File(dir, "catalog.db-wal")
        val shmFile = File(dir, "catalog.db-shm")
        val journalFile = File(dir, "catalog.db-journal")
        val lckFile = File(dir, "catalog.db.lck")
        val stampFile = File(dir, "catalog_asset_revision.txt")
        val currentRevision = CatalogDatabaseHolder.CATALOG_CONTENT_REVISION

        fun seedDbAndSidecars(content: String) {
            dbFile.writeText(content)
            walFile.writeText("wal")
            shmFile.writeText("shm")
            journalFile.writeText("journal")
            lckFile.writeText("lock")
        }

        fun assertAllDeleted() {
            assertFalse(dbFile.exists())
            assertFalse(walFile.exists())
            assertFalse(shmFile.exists())
            assertFalse(journalFile.exists())
            assertFalse(lckFile.exists())
        }

        // 1. Missing stamp -> treated as stale (deletes old local copy & all sidecars)
        seedDbAndSidecars("old-catalog-copy")
        assertTrue(
            CatalogDatabaseHolder.invalidateStaleCatalogCopyIfNeeded(
                dbFile = dbFile,
                stampFile = stampFile,
                expectedRevision = currentRevision,
            ),
        )
        assertAllDeleted()

        // 2. Corrupt non-integer stamp file -> recovers cleanly by invalidating copy & all sidecars
        seedDbAndSidecars("corrupt-stamp-copy")
        stampFile.writeText("not-a-number\n")
        assertTrue(
            CatalogDatabaseHolder.invalidateStaleCatalogCopyIfNeeded(
                dbFile = dbFile,
                stampFile = stampFile,
                expectedRevision = currentRevision,
            ),
        )
        assertAllDeleted()

        // 3. Matching revision stamp -> preserved untouched
        seedDbAndSidecars("fresh-catalog-copy")
        stampFile.writeText(currentRevision.toString())
        assertFalse(
            CatalogDatabaseHolder.invalidateStaleCatalogCopyIfNeeded(
                dbFile = dbFile,
                stampFile = stampFile,
                expectedRevision = currentRevision,
            ),
        )
        assertTrue(dbFile.exists())
        assertTrue(walFile.exists())
        assertTrue(shmFile.exists())
        assertTrue(journalFile.exists())
        assertTrue(lckFile.exists())
        assertEquals("fresh-catalog-copy", dbFile.readText())

        // 4. Future revision bump -> invalidates copy & all sidecars again
        assertTrue(
            CatalogDatabaseHolder.invalidateStaleCatalogCopyIfNeeded(
                dbFile = dbFile,
                stampFile = stampFile,
                expectedRevision = currentRevision + 1,
            ),
        )
        assertAllDeleted()
    }

    private fun copyAssetToTemp(catalogFile: File): File {
        val dest = File(tempFolder.newFolder(), catalogFile.name)
        catalogFile.copyTo(dest, overwrite = true)
        return dest
    }

    private fun assertNoSidecarFiles(dir: File, baseName: String) {
        listOf("-wal", "-shm", "-journal", ".lck").forEach { suffix ->
            val sidecar = File(dir, "$baseName$suffix")
            assertFalse("Unexpected sidecar file present: ${sidecar.absolutePath}", sidecar.exists())
        }
        val entries = dir.listFiles()?.map { it.name }?.sorted().orEmpty()
        assertEquals("Expected only $baseName in ${dir.absolutePath}, found $entries", listOf(baseName), entries)
    }
}
