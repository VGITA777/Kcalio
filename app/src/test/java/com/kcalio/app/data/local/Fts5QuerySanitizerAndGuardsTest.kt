package com.kcalio.app.data.local

import androidx.sqlite.SQLiteException
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.kcalio.app.data.local.catalog.CatalogDao
import com.kcalio.app.data.local.catalog.CatalogDatabaseHolder
import com.kcalio.app.data.local.catalog.CatalogFoodWithDefaultPortionRow
import com.kcalio.app.data.local.catalog.CatalogPortionEntity
import com.kcalio.app.domain.model.AiSource
import com.kcalio.app.domain.model.ConfidenceLevel
import com.kcalio.app.domain.model.ParsedFoodItem
import com.kcalio.app.domain.model.ParsedMealResult
import com.kcalio.app.domain.usecase.ReconcileAiItemsWithCatalogUseCase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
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

class Fts5QuerySanitizerAndGuardsTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun sanitize_preservesExistingNullOperatorAndEscapingBehavior() {
        assertNull(Fts5QuerySanitizer.sanitize(""))
        assertNull(Fts5QuerySanitizer.sanitize("   \t\n  "))
        assertNull(Fts5QuerySanitizer.sanitize("--- *** !!! \"\""))

        assertEquals(
            "\"AND\"* \"OR\"* \"NOT\"*",
            Fts5QuerySanitizer.sanitize("AND OR NOT *"),
        )
        assertEquals(
            "\"O\"* \"Brien\"* \"s\"*",
            Fts5QuerySanitizer.sanitize("O'Brien's"),
        )
        val nfdCafe = Normalizer.normalize("café", Normalizer.Form.NFD)
        assertEquals(
            "\"${Normalizer.normalize("café", Normalizer.Form.NFC)}\"*",
            Fts5QuerySanitizer.sanitize(nfdCafe),
        )
    }

    @Test
    fun sanitize_capsTokenCountAndTokenLengthAndLongRawQueries() {
        // 1. Token count cap (max 16 tokens)
        val twentyFiveTokens = (1..25).joinToString(" ") { "word$it" }
        val sanitizedCount = Fts5QuerySanitizer.sanitize(twentyFiveTokens)!!
        val expectedSixteen = (1..16).joinToString(" ") { "\"word$it\"*" }
        assertEquals(expectedSixteen, sanitizedCount)

        // 2. Token length cap (max 64 chars per token)
        val longToken = "a".repeat(120)
        val sanitizedLength = Fts5QuerySanitizer.sanitize(longToken)!!
        assertEquals("\"${"a".repeat(64)}\"*", sanitizedLength)

        // 3. Raw input truncation at MAX_RAW_QUERY_LENGTH (4096) drops tokens past char 4096
        val boundaryFit4096 = "apple " + "-".repeat(4088) + "ok"
        assertEquals(4096, boundaryFit4096.length)
        assertEquals("\"apple\"* \"ok\"*", Fts5QuerySanitizer.sanitize(boundaryFit4096))

        val overRawCap4096 = "apple " + "-".repeat(4090) + "tail"
        assertEquals(4100, overRawCap4096.length)
        assertEquals("\"apple\"*", Fts5QuerySanitizer.sanitize(overRawCap4096))

        // 4. Oversized multi-token input (> 4096 chars) stays bounded in both count and token length
        val hugeInput = "   " + (1..200).joinToString(" ") { idx -> "tok${idx}_${"z".repeat(100)}" }
        val sanitizedHuge = Fts5QuerySanitizer.sanitize(hugeInput)!!
        val terms = sanitizedHuge.split(" ")
        assertEquals(16, terms.size)
        terms.forEach { term ->
            assertTrue(term.startsWith("\"") && term.endsWith("\"*"))
            val inner = term.removePrefix("\"").removeSuffix("\"*")
            assertTrue("Expected inner token <= 64 chars, got ${inner.length}", inner.length <= 64)
        }
    }

    @Test
    fun sanitize_surrogatePairsEmojiCombiningMarksQuotesAnd10kStringsExecuteSafelyInBundledFts5() {
        val dbFile = File(tempFolder.newFolder(), "fts_regression.db")
        val conn = BundledSQLiteDriver().open(dbFile.absolutePath)
        try {
            conn.prepare(
                "CREATE VIRTUAL TABLE docs_fts USING FTS5(name, tokenize='unicode61 remove_diacritics 2');",
            ).use { it.step() }
            listOf(
                "apple pie",
                "éclair",
                "O'Brien's corned beef",
                "1 serving",
            ).forEach { doc ->
                conn.prepare("INSERT INTO docs_fts(name) VALUES (?);").use { stmt ->
                    stmt.bindText(1, doc)
                    stmt.step()
                }
            }

            fun assertNoLoneSurrogates(text: String) {
                var i = 0
                while (i < text.length) {
                    val ch = text[i]
                    if (Character.isHighSurrogate(ch)) {
                        assertTrue("Lone high surrogate at index $i", i + 1 < text.length && Character.isLowSurrogate(text[i + 1]))
                        i += 2
                    } else {
                        assertFalse("Lone low surrogate at index $i", Character.isLowSurrogate(ch))
                        i += 1
                    }
                }
            }

            fun runFtsMatch(sanitized: String): Int {
                var count = 0
                conn.prepare("SELECT rowid FROM docs_fts WHERE docs_fts MATCH ?;").use { stmt ->
                    stmt.bindText(1, sanitized)
                    while (stmt.step()) count++
                }
                return count
            }

            // 1. Surrogate pair straddling 64-char token boundary ("a" + 40 * U+1D41A)
            val surrogate64 = "a" + "\uD835\uDC1A".repeat(40)
            val sanitized64 = Fts5QuerySanitizer.sanitize(surrogate64)
            assertNotNull(sanitized64)
            assertNoLoneSurrogates(sanitized64!!)
            assertEquals(0, runFtsMatch(sanitized64))

            // 2. Surrogate pair straddling 4096-char raw query boundary inside a short token
            val surrogateSplit4096 = "-".repeat(4094) + "a" + "\uD835\uDC1A" + " tail"
            val sanitizedSplit4096 = Fts5QuerySanitizer.sanitize(surrogateSplit4096)
            assertEquals("\"a\"*", sanitizedSplit4096)
            assertNoLoneSurrogates(sanitizedSplit4096!!)
            assertEquals(1, runFtsMatch(sanitizedSplit4096)) // matches "apple pie"

            // Surrogate pair ending exactly at index 4095 fits within 4096 and is preserved intact
            val surrogateFits4096 = "-".repeat(4093) + "a" + "\uD835\uDC1A"
            assertEquals(4096, surrogateFits4096.length)
            val sanitizedFits4096 = Fts5QuerySanitizer.sanitize(surrogateFits4096)
            assertEquals("\"a\uD835\uDC1A\"*", sanitizedFits4096)
            assertNoLoneSurrogates(sanitizedFits4096!!)
            assertEquals(0, runFtsMatch(sanitizedFits4096))

            // 3. Emoji, combining marks, quotes, and 10k-char ASCII strings execute cleanly against FTS5
            assertNull(Fts5QuerySanitizer.sanitize("🍎🍔👨‍👩‍👧‍👦"))

            val appleEmoji = Fts5QuerySanitizer.sanitize("apple 🍎 pie")!!
            assertNoLoneSurrogates(appleEmoji)
            assertEquals(1, runFtsMatch(appleEmoji))

            val keycapOne = Fts5QuerySanitizer.sanitize("1️⃣")!!
            assertNoLoneSurrogates(keycapOne)
            assertEquals(1, runFtsMatch(keycapOne))

            val combiningEclair = Fts5QuerySanitizer.sanitize("e\u0301clair")!!
            assertNoLoneSurrogates(combiningEclair)
            assertEquals(1, runFtsMatch(combiningEclair))

            val quoted = Fts5QuerySanitizer.sanitize("\"quoted\" 'single' O'Brien\"\"s")!!
            assertNoLoneSurrogates(quoted)
            assertEquals(0, runFtsMatch(quoted))

            val tenK = Fts5QuerySanitizer.sanitize("x".repeat(10_000))!!
            assertEquals("\"${"x".repeat(64)}\"*", tenK)
            assertEquals(0, runFtsMatch(tenK))
        } finally {
            conn.close()
        }
    }

    @Test
    fun isSqliteException_matchesDirectAndWrappedWithinDepthLimitAndRejectsNonSqlite() {
        assertTrue(SQLiteException("fts5 syntax error").isSqliteException())

        // Wrapped at depth 1 (root -> SQLiteException) and depth 7 (within depth < 8)
        assertTrue(RuntimeException("wrapper", SQLiteException("inner")).isSqliteException())
        var depth7: Throwable = SQLiteException("depth 7")
        repeat(7) { depth7 = RuntimeException("level $it", depth7) }
        assertTrue(depth7.isSqliteException())

        // Wrapped at depth 8 exceeds the depth < 8 guard
        val depth8 = RuntimeException("level 8", depth7)
        assertFalse(depth8.isSqliteException())

        // Non-SQLite exceptions must not match
        assertFalse(IllegalStateException("db closed").isSqliteException())
        assertFalse(RuntimeException("unrelated", IllegalArgumentException("bad")).isSqliteException())
    }

    @Test
    fun reconcileAiItemsWithCatalog_guardsAgainstSqliteExceptionFromFtsSearch() = runBlocking {
        // 1. DAO throwing androidx.sqlite.SQLiteException degrades to unlinked review item
        val throwingDao = object : CatalogDao {
            override suspend fun searchFts(sanitizedQuery: String, limit: Int): List<CatalogFoodWithDefaultPortionRow> {
                throw SQLiteException("fts5: syntax error near query")
            }

            override suspend fun browseAlphabetical(limit: Int) = emptyList<CatalogFoodWithDefaultPortionRow>()
            override suspend fun browseCurated(limit: Int) = emptyList<CatalogFoodWithDefaultPortionRow>()
            override suspend fun browseNonCurated(limit: Int) = emptyList<CatalogFoodWithDefaultPortionRow>()
            override suspend fun getById(id: Long): CatalogFoodWithDefaultPortionRow? = null
            override suspend fun getByIds(ids: List<Long>) = emptyList<CatalogFoodWithDefaultPortionRow>()
            override suspend fun getPortionsForFood(catalogFoodId: Long) = emptyList<CatalogPortionEntity>()
            override suspend fun getPortionsForFoods(catalogFoodIds: List<Long>) = emptyList<CatalogPortionEntity>()
            override suspend fun countFoods(): Long = 0L
        }
        val fakeUseCase = ReconcileAiItemsWithCatalogUseCase(
            catalogDao = throwingDao,
            idGenerator = { "id-1" },
        )
        val result = fakeUseCase(
            ParsedMealResult(
                items = listOf(
                    ParsedFoodItem(
                        name = "Banana",
                        estimatedGrams = 120.0,
                        kcal = 105.0,
                        proteinG = 1.3,
                        carbsG = 27.0,
                        fatG = 0.4,
                        assumptions = "1 medium",
                        confidence = ConfidenceLevel.HIGH,
                    ),
                ),
            ),
        )
        assertEquals(1, result.size)
        val item = result.single()
        assertEquals("id-1", item.localId)
        assertNull(item.catalogMatch)
        assertEquals("Banana", item.name)
        assertEquals(105.0, item.kcal, 1e-6)
        assertEquals(AiSource.CLOUD_BYOK, item.effectiveAiSource)

        // 2. Real CatalogDatabase whose FTS table is dropped triggers real SQLiteException and degrades cleanly
        val catalogFile = TestCatalogAndUserDbFixtures.createSeededCatalogDb(
            dir = tempFolder.newFolder(),
            foods = listOf(SeedCatalogFood(101L, "Banana", "Fruits", 89.0, 1.1, 22.8, 0.3)),
        )
        val catalogDb = CatalogDatabaseHolder.createFileCatalogDatabaseForTest(catalogFile.absolutePath)
        try {
            assertEquals(1L, catalogDb.catalogDao().countFoods())
            BundledSQLiteDriver().open(catalogFile.absolutePath).use { conn ->
                conn.prepare("DROP TABLE catalog_foods_fts;").use { it.step() }
            }
            val realUseCase = ReconcileAiItemsWithCatalogUseCase(
                catalogDao = catalogDb.catalogDao(),
                idGenerator = { "id-real" },
            )
            val realResult = realUseCase(
                listOf(
                    ParsedFoodItem(
                        name = "Banana",
                        estimatedGrams = 100.0,
                        kcal = 90.0,
                        proteinG = 1.0,
                        carbsG = 23.0,
                        fatG = 0.3,
                    ),
                ),
            )
            assertEquals(1, realResult.size)
            assertNull(realResult.single().catalogMatch)
            assertEquals("Banana", realResult.single().name)
            assertEquals(90.0, realResult.single().kcal, 1e-6)
        } finally {
            catalogDb.close()
        }

        // 3. CancellationException and non-SQLite exceptions must be rethrown (never swallowed)
        fun throwingUseCase(exception: Throwable): ReconcileAiItemsWithCatalogUseCase {
            val dao = object : CatalogDao {
                override suspend fun searchFts(sanitizedQuery: String, limit: Int): List<CatalogFoodWithDefaultPortionRow> {
                    throw exception
                }

                override suspend fun browseAlphabetical(limit: Int) = emptyList<CatalogFoodWithDefaultPortionRow>()
                override suspend fun browseCurated(limit: Int) = emptyList<CatalogFoodWithDefaultPortionRow>()
                override suspend fun browseNonCurated(limit: Int) = emptyList<CatalogFoodWithDefaultPortionRow>()
                override suspend fun getById(id: Long): CatalogFoodWithDefaultPortionRow? = null
                override suspend fun getByIds(ids: List<Long>) = emptyList<CatalogFoodWithDefaultPortionRow>()
                override suspend fun getPortionsForFood(catalogFoodId: Long) = emptyList<CatalogPortionEntity>()
                override suspend fun getPortionsForFoods(catalogFoodIds: List<Long>) = emptyList<CatalogPortionEntity>()
                override suspend fun countFoods(): Long = 0L
            }
            return ReconcileAiItemsWithCatalogUseCase(catalogDao = dao, idGenerator = { "id-err" })
        }

        val probeItem = listOf(
            ParsedFoodItem(
                name = "Banana",
                estimatedGrams = 100.0,
                kcal = 90.0,
                proteinG = 1.0,
                carbsG = 23.0,
                fatG = 0.3,
            ),
        )
        try {
            throwingUseCase(CancellationException("cancelled"))(probeItem)
            fail("Expected CancellationException to be rethrown")
        } catch (_: CancellationException) {
            // expected
        }
        try {
            throwingUseCase(IllegalStateException("db closed"))(probeItem)
            fail("Expected non-SQLite IllegalStateException to be rethrown")
        } catch (_: IllegalStateException) {
            // expected
        }
    }
}
