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
            assertEquals(1L, userVersion)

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
            assertEquals(1L, roomUserVersion)

            // Verify table and index inventory
            val tables = db.useReaderConnection { conn ->
                conn.usePrepared("SELECT name FROM sqlite_master WHERE type = 'table'") { stmt ->
                    buildSet {
                        while (stmt.step()) add(stmt.getText(0))
                    }
                }
            }
            assertTrue("Missing catalog_foods in $tables", "catalog_foods" in tables)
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

            // Verify room_master_table identity_hash matches exported schema 1.json
            val runtimeIdentityHash = db.useReaderConnection { conn ->
                conn.usePrepared("SELECT identity_hash FROM room_master_table WHERE id = 42") { stmt ->
                    assertTrue("Missing row id=42 in room_master_table", stmt.step())
                    stmt.getText(0)
                }
            }
            val schemaJson = resolveCatalogSchemaFile().readText()
            assertTrue(
                "Runtime identity hash $runtimeIdentityHash missing from CatalogDatabase/1.json",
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

            // Writes on CatalogDatabase must fail with SQLITE_READONLY
            val writeStatements = listOf(
                "DELETE FROM catalog_foods WHERE id = ${firstChicken.id}",
                "UPDATE catalog_foods SET name = 'Tampered' WHERE id = ${firstChicken.id}",
                "INSERT INTO catalog_foods(id, name, brand, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g, default_serving_label, default_serving_grams) VALUES (99999999, 'Hack', '', 0.0, 0.0, 0.0, 0.0, '100g', 100.0)",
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
                expectedRevision = 2,
            ),
        )
        assertFalse(dbFile.exists())
        assertFalse(lckFile.exists())

        // Recreate DB copy and write matching revision stamp -> preserved untouched
        dbFile.writeText("fresh-catalog-copy")
        stampFile.writeText("2")
        assertFalse(
            CatalogDatabaseHolder.invalidateStaleCatalogCopyIfNeeded(
                dbFile = dbFile,
                stampFile = stampFile,
                expectedRevision = 2,
            ),
        )
        assertTrue(dbFile.exists())
        assertEquals("fresh-catalog-copy", dbFile.readText())

        // Future revision bump -> invalidates copy again
        assertTrue(
            CatalogDatabaseHolder.invalidateStaleCatalogCopyIfNeeded(
                dbFile = dbFile,
                stampFile = stampFile,
                expectedRevision = 3,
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
            File("schemas/com.kcalio.app.data.local.catalog.CatalogDatabase/1.json"),
            File("app/schemas/com.kcalio.app.data.local.catalog.CatalogDatabase/1.json"),
        ).firstOrNull { it.isFile }
            ?: error("Could not locate CatalogDatabase schema 1.json")
    }

    private companion object {
        // Verbatim §6.2 catalog_foods domain checks (hardened with IS NOT 1 against 3VL NULL)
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
                AND typeof(default_serving_label) = 'text' AND length(trim(default_serving_label, char(9, 10, 11, 12, 13, 32))) > 0
                AND typeof(default_serving_grams) IN ('integer', 'real') AND default_serving_grams != 9e999 AND default_serving_grams != -9e999 AND default_serving_grams >= 0.1 AND default_serving_grams <= 1e9
            ) IS NOT 1
        """.trimIndent()
    }
}
