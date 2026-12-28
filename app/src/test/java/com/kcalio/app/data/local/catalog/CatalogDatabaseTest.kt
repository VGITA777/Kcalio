package com.kcalio.app.data.local.catalog

import androidx.room3.useReaderConnection
import androidx.room3.useWriterConnection
import androidx.sqlite.SQLiteException
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.driver.bundled.SQLITE_OPEN_READONLY
import com.kcalio.app.data.local.Fts5QuerySanitizer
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
        val catalogFile = resolveCatalogAssetFile()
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

        // 2. Copy asset to temp folder and open through Room CatalogDatabaseHolder
        // (TRUNCATE + ReadOnlyCatalogSQLiteDriver) so Room's .lck file never pollutes assets/databases/
        val tempCopy = copyAssetToTemp(catalogFile)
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
            val schemaJson = resolveCatalogSchemaFile().readText()
            assertTrue(
                "Runtime identity hash $runtimeIdentityHash missing from CatalogDatabase/2.json",
                schemaJson.contains("\"identityHash\": \"$runtimeIdentityHash\""),
            )

            // Verify Foundation + SR Legacy population (> 7,000 foods) and zero §6.2 domain violations
            val totalCount = db.catalogDao().countFoods()
            assertTrue("Expected > 7000 catalog foods, got $totalCount", totalCount > 7000L)

            val violations = db.useReaderConnection { conn ->
                conn.usePrepared(CATALOG_FOODS_DOMAIN_VIOLATIONS_SQL) { stmt ->
                    assertTrue(stmt.step())
                    stmt.getLong(0)
                }
            }
            assertEquals("Expected zero §6.2 catalog_foods domain violations", 0L, violations)

            val portionViolations = db.useReaderConnection { conn ->
                conn.usePrepared(CATALOG_FOOD_PORTIONS_DOMAIN_VIOLATIONS_SQL) { stmt ->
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
        val catalogFile = resolveCatalogAssetFile()
        val assetDir = catalogFile.parentFile!!
        assertNoSidecarFiles(assetDir, catalogFile.name)
        val tempCopy = copyAssetToTemp(catalogFile)
        val db = CatalogDatabaseHolder.createFileCatalogDatabaseForTest(tempCopy.absolutePath)
        try {
            val dao = db.catalogDao()

            // Adversarial queries must sanitize and execute without SQLITE_ERROR
            val adversarialQueries = listOf(
                "Coca-Cola",
                "O'Brien's",
                "10:00",
                "\"roasted\"",
                "AND OR NOT *",
                "Crème Brûlée",
            )
            adversarialQueries.forEach { rawQuery ->
                val sanitized = Fts5QuerySanitizer.sanitize(rawQuery)
                assertNotNull("Expected non-null sanitized query for '$rawQuery'", sanitized)
                val results = dao.searchFts(sanitized!!, limit = 25)
                assertTrue(results.size <= 25)
            }

            // Common USDA Foundation / SR Legacy foods return concrete matches & valid hydration
            val chickenSanitized = Fts5QuerySanitizer.sanitize("chicken")!!
            val chickenMatches = dao.searchFts(chickenSanitized, limit = 20)
            assertTrue("Expected chicken matches in catalog.db", chickenMatches.isNotEmpty())
            val firstChicken = chickenMatches.first()
            assertEquals(firstChicken, dao.getById(firstChicken.id))
            assertTrue(dao.getByIds(chickenMatches.map { it.id }).size == chickenMatches.size)
            val batchPortions = dao.getPortionsForFoods(chickenMatches.map { it.id })
            if (firstChicken.defaultUnitLabel != null) {
                val singlePortions = dao.getPortionsForFood(firstChicken.id)
                assertTrue("Expected portion rows for ${firstChicken.name}", singlePortions.isNotEmpty())
                assertEquals(firstChicken.defaultUnitLabel, singlePortions.first().unitLabel)
                assertEquals(0, singlePortions.first().sortOrder)
                assertTrue(batchPortions.any { it.catalogFoodId == firstChicken.id })
            }

            val appleSanitized = Fts5QuerySanitizer.sanitize("apple")!!
            assertTrue("Expected apple matches in catalog.db", dao.searchFts(appleSanitized, limit = 20).isNotEmpty())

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

            // Verify browseCurated uses PRIMARY KEY range seek (no full-table temp B-Tree sort)
            val curated = dao.browseCuratedFirst(limit = 60)
            assertEquals(60, curated.size)
            assertTrue("Expected curated Philippine rows first", curated.all { it.id >= 90_000_000L })
            val planDetails = db.useReaderConnection { conn ->
                conn.usePrepared(
                    "EXPLAIN QUERY PLAN SELECT * FROM catalog_foods WHERE id >= 90000000 ORDER BY id ASC LIMIT 60",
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
        assertNoSidecarFiles(assetDir, catalogFile.name)
    }

    @Test
    fun catalogDatabaseHolder_invalidatesStaleCopyOnRevisionChangeAndKeepsCurrentCopy() {
        val dir = tempFolder.newFolder("catalog_rev_test")
        val dbFile = File(dir, "catalog.db").apply { writeText("old-catalog-copy") }
        val lckFile = File(dir, "catalog.db.lck").apply { writeText("lock") }
        val stampFile = File(dir, "catalog_asset_revision.txt")

        // Missing stamp -> treated as stale (deletes old local copy & sidecars)
        assertTrue(
            CatalogDatabaseHolder.invalidateStaleCatalogCopyIfNeeded(
                dbFile = dbFile,
                stampFile = stampFile,
                expectedRevision = 3,
            ),
        )
        assertFalse(dbFile.exists())
        assertFalse(lckFile.exists())

        // Recreate DB copy and write matching revision stamp -> preserved untouched
        dbFile.writeText("fresh-catalog-copy")
        stampFile.writeText("3")
        assertFalse(
            CatalogDatabaseHolder.invalidateStaleCatalogCopyIfNeeded(
                dbFile = dbFile,
                stampFile = stampFile,
                expectedRevision = 3,
            ),
        )
        assertTrue(dbFile.exists())
        assertEquals("fresh-catalog-copy", dbFile.readText())

        // Future revision bump -> invalidates copy again
        assertTrue(
            CatalogDatabaseHolder.invalidateStaleCatalogCopyIfNeeded(
                dbFile = dbFile,
                stampFile = stampFile,
                expectedRevision = 4,
            ),
        )
        assertFalse(dbFile.exists())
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

    private fun resolveCatalogAssetFile(): File {
        return listOf(
            File("src/main/assets/databases/catalog.db"),
            File("app/src/main/assets/databases/catalog.db"),
        ).firstOrNull { it.isFile }
            ?: error("Could not locate catalog.db in src/main/assets/databases or app/src/main/assets/databases")
    }

    private fun resolveCatalogSchemaFile(): File {
        return listOf(
            File("schemas/com.kcalio.app.data.local.catalog.CatalogDatabase/2.json"),
            File("app/schemas/com.kcalio.app.data.local.catalog.CatalogDatabase/2.json"),
        ).firstOrNull { it.isFile }
            ?: error("Could not locate CatalogDatabase schema 2.json")
    }

    private companion object {
        // Verbatim §6.2 catalog_foods & catalog_food_portions domain checks (hardened with IS NOT 1 against 3VL NULL)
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
