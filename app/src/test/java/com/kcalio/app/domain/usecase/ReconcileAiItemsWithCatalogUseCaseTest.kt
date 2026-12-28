package com.kcalio.app.domain.usecase

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.kcalio.app.data.local.catalog.CatalogDatabaseHolder
import com.kcalio.app.data.repository.ValidationGuards
import com.kcalio.app.domain.model.AiSource
import com.kcalio.app.domain.model.ConfidenceLevel
import com.kcalio.app.domain.model.ParsedFoodItem
import com.kcalio.app.domain.model.ParsedMealResult
import com.kcalio.app.domain.model.ReviewMealItem
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.text.Normalizer

class ReconcileAiItemsWithCatalogUseCaseTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun simpleWholeFoodWithUsdaCategoryInBrand_matchesAndScalesMacros() = runBlocking {
        val catalogFile = createSeededCatalogDb(
            listOf(
                SeedCatalogFood(
                    id = 173944L,
                    name = "Bananas, raw",
                    brand = "Fruits and Fruit Juices",
                    kcalPer100g = 89.0,
                    proteinPer100g = 1.09,
                    carbsPer100g = 22.84,
                    fatPer100g = 0.33,
                ),
                SeedCatalogFood(
                    id = 173945L,
                    name = "Banana pudding with vanilla wafers and whipped cream",
                    brand = "Sweets",
                    kcalPer100g = 160.0,
                    proteinPer100g = 2.5,
                    carbsPer100g = 25.0,
                    fatPer100g = 5.5,
                ),
                SeedCatalogFood(
                    id = 171477L,
                    name = "Chicken breast, grilled",
                    brand = "Poultry Products",
                    kcalPer100g = 165.0,
                    proteinPer100g = 31.0,
                    carbsPer100g = 0.0,
                    fatPer100g = 3.6,
                ),
            )
        )
        val catalogDb = CatalogDatabaseHolder.createFileCatalogDatabaseForTest(catalogFile.absolutePath)
        var counter = 0
        val useCase = ReconcileAiItemsWithCatalogUseCase(
            catalogDao = catalogDb.catalogDao(),
            idGenerator = { "item-${++counter}" },
        )

        try {
            val result = useCase(
                ParsedMealResult(
                    items = listOf(
                        ParsedFoodItem(
                            name = "Banana",
                            estimatedGrams = 120.0,
                            kcal = 105.0,
                            proteinG = 1.3,
                            carbsG = 27.0,
                            fatG = 0.4,
                            assumptions = "1 medium peeled banana",
                            confidence = ConfidenceLevel.HIGH,
                        ),
                        ParsedFoodItem(
                            name = "Chicken breast",
                            estimatedGrams = 150.0,
                            kcal = 250.0,
                            proteinG = 46.0,
                            carbsG = 0.0,
                            fatG = 5.5,
                            assumptions = "Grilled skinless",
                            confidence = ConfidenceLevel.MEDIUM,
                        ),
                    )
                )
            )

            assertEquals(2, result.size)

            val banana = result[0]
            assertEquals("item-1", banana.localId)
            assertTrue(banana.included)
            assertEquals("Bananas, raw", banana.name)
            assertEquals(120.0, banana.estimatedGrams, 1e-9)
            assertEquals(89.0 * 1.2, banana.kcal, 1e-9)
            assertEquals(1.09 * 1.2, banana.proteinG, 1e-9)
            assertEquals(22.84 * 1.2, banana.carbsG, 1e-9)
            assertEquals(0.33 * 1.2, banana.fatG, 1e-9)
            assertEquals("1 medium peeled banana", banana.assumptions)
            assertEquals(ConfidenceLevel.HIGH, banana.confidence)
            assertTrue(banana.isUnmodifiedCatalogMatch)
            assertFalse(banana.canSaveToMyFoods)
            assertFalse(banana.saveToMyFoods)
            assertEquals(AiSource.CATALOG, banana.effectiveAiSource)
            assertNotNull(banana.catalogMatch)
            assertEquals(173944L, banana.catalogMatch?.catalogFoodId)

            val chicken = result[1]
            assertEquals("Chicken breast, grilled", chicken.name)
            assertTrue(chicken.isUnmodifiedCatalogMatch)
            assertEquals(165.0 * 1.5, chicken.kcal, 1e-9)
            assertEquals(31.0 * 1.5, chicken.proteinG, 1e-9)
            assertEquals(0.0, chicken.carbsG, 1e-9)
            assertEquals(3.6 * 1.5, chicken.fatG, 1e-9)
            assertEquals(171477L, chicken.catalogMatch?.catalogFoodId)
        } finally {
            catalogDb.close()
        }
    }

    @Test
    fun diacriticsNfcAndNfd_matchesAccentFoldedCatalogEntries() = runBlocking {
        val catalogFile = createSeededCatalogDb(
            listOf(
                SeedCatalogFood(
                    id = 1001L,
                    name = "Jalapeño pepper, raw",
                    brand = "Vegetables and Vegetable Products",
                    kcalPer100g = 29.0,
                    proteinPer100g = 0.91,
                    carbsPer100g = 6.5,
                    fatPer100g = 0.37,
                ),
                SeedCatalogFood(
                    id = 1002L,
                    name = "Café espresso",
                    brand = "Beverages",
                    kcalPer100g = 9.0,
                    proteinPer100g = 0.12,
                    carbsPer100g = 1.67,
                    fatPer100g = 0.18,
                ),
            )
        )
        val catalogDb = CatalogDatabaseHolder.createFileCatalogDatabaseForTest(catalogFile.absolutePath)
        val useCase = ReconcileAiItemsWithCatalogUseCase(catalogDb.catalogDao())

        try {
            val nfdJalapeno = Normalizer.normalize("jalapeño", Normalizer.Form.NFD)
            val nfcCafe = Normalizer.normalize("café", Normalizer.Form.NFC)

            val reconciled = useCase(
                listOf(
                    ParsedFoodItem(
                        name = nfdJalapeno,
                        estimatedGrams = 50.0,
                        kcal = 15.0,
                        proteinG = 0.5,
                        carbsG = 3.0,
                        fatG = 0.2,
                    ),
                    ParsedFoodItem(
                        name = nfcCafe,
                        estimatedGrams = 60.0,
                        kcal = 6.0,
                        proteinG = 0.1,
                        carbsG = 1.0,
                        fatG = 0.1,
                    ),
                    ParsedFoodItem(
                        name = "jalapeno",
                        estimatedGrams = 25.0,
                        kcal = 8.0,
                        proteinG = 0.2,
                        carbsG = 1.5,
                        fatG = 0.1,
                    ),
                )
            )

            assertEquals(3, reconciled.size)
            assertTrue(reconciled[0].isUnmodifiedCatalogMatch)
            assertEquals(1001L, reconciled[0].catalogMatch?.catalogFoodId)
            assertEquals(14.5, reconciled[0].kcal, 1e-9)

            assertTrue(reconciled[1].isUnmodifiedCatalogMatch)
            assertEquals(1002L, reconciled[1].catalogMatch?.catalogFoodId)
            assertEquals(5.4, reconciled[1].kcal, 1e-9)

            assertTrue(reconciled[2].isUnmodifiedCatalogMatch)
            assertEquals(1001L, reconciled[2].catalogMatch?.catalogFoodId)
            assertEquals(7.25, reconciled[2].kcal, 1e-9)
        } finally {
            catalogDb.close()
        }
    }

    @Test
    fun compositeDishesAndTooLongCandidates_remainUnlinkedAiItems() = runBlocking {
        val catalogFile = createSeededCatalogDb(
            listOf(
                SeedCatalogFood(
                    id = 2001L,
                    name = "Chicken, broilers or fryers, breast, meat only, cooked, roasted",
                    brand = "Poultry Products",
                    kcalPer100g = 165.0,
                    proteinPer100g = 31.0,
                    carbsPer100g = 0.0,
                    fatPer100g = 3.6,
                ),
                SeedCatalogFood(
                    id = 2002L,
                    name = "Pasta with cream sauce, garlic, herbs, and parmesan cheese",
                    brand = "Meals, Entrees, and Side Dishes",
                    kcalPer100g = 220.0,
                    proteinPer100g = 8.0,
                    carbsPer100g = 24.0,
                    fatPer100g = 10.0,
                ),
                SeedCatalogFood(
                    id = 2003L,
                    name = "Avocado",
                    brand = "Fruits and Fruit Juices",
                    kcalPer100g = 160.0,
                    proteinPer100g = 2.0,
                    carbsPer100g = 8.5,
                    fatPer100g = 14.7,
                ),
            )
        )
        val catalogDb = CatalogDatabaseHolder.createFileCatalogDatabaseForTest(catalogFile.absolutePath)
        val useCase = ReconcileAiItemsWithCatalogUseCase(catalogDb.catalogDao())

        try {
            val reconciled = useCase(
                listOf(
                    // > 4 query tokens (composite dish) -> must not match
                    ParsedFoodItem(
                        name = "Chicken Alfredo with garlic bread and salad",
                        estimatedGrams = 420.0,
                        kcal = 780.0,
                        proteinG = 35.0,
                        carbsG = 65.0,
                        fatG = 40.0,
                        assumptions = "Restaurant portion",
                        confidence = ConfidenceLevel.LOW,
                    ),
                    // 1 query token, but candidate has 9 tokens (> 1 + 3) -> must not match
                    ParsedFoodItem(
                        name = "Pasta",
                        estimatedGrams = 200.0,
                        kcal = 260.0,
                        proteinG = 9.0,
                        carbsG = 50.0,
                        fatG = 2.0,
                    ),
                    // 2 query tokens, candidate missing "alfredo" -> must not match
                    ParsedFoodItem(
                        name = "Chicken alfredo",
                        estimatedGrams = 300.0,
                        kcal = 520.0,
                        proteinG = 28.0,
                        carbsG = 42.0,
                        fatG = 26.0,
                    ),
                    // Exact 1-token match still works cleanly
                    ParsedFoodItem(
                        name = "Avocado",
                        estimatedGrams = 75.0,
                        kcal = 120.0,
                        proteinG = 1.5,
                        carbsG = 6.0,
                        fatG = 11.0,
                    ),
                )
            )

            assertEquals(4, reconciled.size)

            reconciled.take(3).forEach { unlinked ->
                assertNull(unlinked.catalogMatch)
                assertFalse(unlinked.isUnmodifiedCatalogMatch)
                assertFalse(unlinked.isModifiedFromCatalog)
                assertTrue(unlinked.canSaveToMyFoods)
                assertEquals(AiSource.CLOUD_BYOK, unlinked.effectiveAiSource)
            }
            assertEquals("Chicken Alfredo with garlic bread and salad", reconciled[0].name)
            assertEquals(780.0, reconciled[0].kcal, 1e-9)

            assertTrue(reconciled[3].isUnmodifiedCatalogMatch)
            assertEquals(2003L, reconciled[3].catalogMatch?.catalogFoodId)
            assertEquals(120.0, reconciled[3].kcal, 1e-9)
        } finally {
            catalogDb.close()
        }
    }

    @Test
    fun scaledMacroOverflowOrInvalidGrams_fallsBackToUnlinkedAiItem() = runBlocking {
        val catalogFile = createSeededCatalogDb(
            listOf(
                SeedCatalogFood(
                    id = 3001L,
                    name = "Pure Olive Oil",
                    brand = "Fats and Oils",
                    kcalPer100g = ValidationGuards.MAX_DOMAIN_REAL,
                    proteinPer100g = 0.0,
                    carbsPer100g = 0.0,
                    fatPer100g = 100.0,
                ),
            )
        )
        val catalogDb = CatalogDatabaseHolder.createFileCatalogDatabaseForTest(catalogFile.absolutePath)
        val useCase = ReconcileAiItemsWithCatalogUseCase(catalogDb.catalogDao())

        try {
            val reconciled = useCase(
                listOf(
                    // 101g * MAX_DOMAIN_REAL / 100g > MAX_DOMAIN_REAL -> must fall back to unlinked
                    ParsedFoodItem(
                        name = "Olive Oil",
                        estimatedGrams = 101.0,
                        kcal = 890.0,
                        proteinG = 0.0,
                        carbsG = 0.0,
                        fatG = 100.0,
                    ),
                    // 0g -> must fall back to unlinked
                    ParsedFoodItem(
                        name = "Olive Oil",
                        estimatedGrams = 0.0,
                        kcal = 0.0,
                        proteinG = 0.0,
                        carbsG = 0.0,
                        fatG = 0.0,
                    ),
                )
            )

            assertNull(reconciled[0].catalogMatch)
            assertEquals(890.0, reconciled[0].kcal, 1e-9)
            assertNull(reconciled[1].catalogMatch)
        } finally {
            catalogDb.close()
        }
    }

    @Test
    fun reviewMealItem_stagingTransitionsAndJsonSerialization() = runBlocking {
        val catalogFile = createSeededCatalogDb(
            listOf(
                SeedCatalogFood(
                    id = 4001L,
                    name = "Rolled Oats",
                    brand = "Cereal Grains and Pasta",
                    kcalPer100g = 380.0,
                    proteinPer100g = 13.0,
                    carbsPer100g = 68.0,
                    fatPer100g = 7.0,
                ),
            )
        )
        val catalogDb = CatalogDatabaseHolder.createFileCatalogDatabaseForTest(catalogFile.absolutePath)
        val useCase = ReconcileAiItemsWithCatalogUseCase(catalogDb.catalogDao())

        try {
            val initial = useCase(
                listOf(
                    ParsedFoodItem(
                        name = "Rolled Oats",
                        estimatedGrams = 50.0,
                        kcal = 190.0,
                        proteinG = 6.5,
                        carbsG = 34.0,
                        fatG = 3.5,
                    )
                )
            ).single()

            // Updating grams on unmodified catalog match rescales macros and preserves CATALOG provenance
            val rescaled = initial.withUpdatedGrams(100.0)
            assertTrue(rescaled.isUnmodifiedCatalogMatch)
            assertEquals(AiSource.CATALOG, rescaled.effectiveAiSource)
            assertEquals(380.0, rescaled.kcal, 1e-9)
            assertEquals(13.0, rescaled.proteinG, 1e-9)
            assertFalse(rescaled.canSaveToMyFoods)

            // Updating assumptions or confidence preserves CATALOG provenance
            val annotated = rescaled.withEditedField(
                assumptions = "Dry weight",
                confidence = ConfidenceLevel.HIGH,
            )
            assertTrue(annotated.isUnmodifiedCatalogMatch)
            assertEquals(AiSource.CATALOG, annotated.effectiveAiSource)
            assertEquals("Dry weight", annotated.assumptions)
            assertEquals(ConfidenceLevel.HIGH, annotated.confidence)

            // Editing name or nutrition breaks catalog link -> CLOUD_BYOK & saveable
            val editedKcal = annotated.withEditedField(kcal = 405.0)
            assertFalse(editedKcal.isUnmodifiedCatalogMatch)
            assertTrue(editedKcal.isModifiedFromCatalog)
            assertEquals(AiSource.CLOUD_BYOK, editedKcal.effectiveAiSource)
            assertTrue(editedKcal.canSaveToMyFoods)

            val savedFlagOn = editedKcal.withSaveToMyFoods(true)
            assertTrue(savedFlagOn.saveToMyFoods)

            // Dropping grams below 0.1 forces saveToMyFoods = false
            val tinyGrams = savedFlagOn.withUpdatedGrams(0.05)
            assertFalse(tinyGrams.canSaveToMyFoods)
            assertFalse(tinyGrams.saveToMyFoods)

            // Large-grams scale overflow on unmodified catalog match must return item unchanged (no stale macros)
            val overflowRescale = rescaled.withUpdatedGrams(500_000_000.0)
            assertEquals(rescaled, overflowRescale)
            assertEquals(100.0, overflowRescale.estimatedGrams, 1e-9)
            assertEquals(380.0, overflowRescale.kcal, 1e-9)

            // Out-of-bounds, non-positive, or non-finite grams must return item unchanged
            assertEquals(rescaled, rescaled.withUpdatedGrams(ValidationGuards.MAX_DOMAIN_REAL + 1.0))
            assertEquals(rescaled, rescaled.withUpdatedGrams(0.0))
            assertEquals(rescaled, rescaled.withUpdatedGrams(-10.0))
            assertEquals(rescaled, rescaled.withUpdatedGrams(Double.NaN))
            assertEquals(savedFlagOn, savedFlagOn.withUpdatedGrams(ValidationGuards.MAX_DOMAIN_REAL + 1.0))

            // JSON serialization round-trip (SavedStateHandle compatibility)
            val json = Json.encodeToString(listOf(annotated, savedFlagOn))
            val decoded = Json.decodeFromString<List<ReviewMealItem>>(json)
            assertEquals(listOf(annotated, savedFlagOn), decoded)
        } finally {
            catalogDb.close()
        }
    }

    private data class SeedCatalogFood(
        val id: Long,
        val name: String,
        val brand: String,
        val kcalPer100g: Double,
        val proteinPer100g: Double,
        val carbsPer100g: Double,
        val fatPer100g: Double,
    )

    private fun createSeededCatalogDb(foods: List<SeedCatalogFood>): File {
        val dbFile = File(tempFolder.newFolder(), "test_reconcile_catalog.db")
        val conn = BundledSQLiteDriver().open(dbFile.absolutePath)
        try {
            val ddlStatements = listOf(
                "PRAGMA journal_mode = DELETE;",
                """
                CREATE TABLE IF NOT EXISTS `catalog_foods` (
                    `id` INTEGER NOT NULL,
                    `name` TEXT NOT NULL COLLATE NOCASE,
                    `brand` TEXT NOT NULL DEFAULT '',
                    `kcal_per_100g` REAL NOT NULL,
                    `protein_per_100g` REAL NOT NULL,
                    `carbs_per_100g` REAL NOT NULL,
                    `fat_per_100g` REAL NOT NULL,
                    `default_serving_label` TEXT NOT NULL DEFAULT '100g',
                    `default_serving_grams` REAL NOT NULL DEFAULT 100.0,
                    PRIMARY KEY(`id`)
                );
                """.trimIndent(),
                "CREATE INDEX IF NOT EXISTS `idx_catalog_foods_name` ON `catalog_foods` (`name`);",
                "CREATE VIRTUAL TABLE IF NOT EXISTS `catalog_foods_fts` USING FTS5(`name`, `brand`, tokenize=`unicode61 remove_diacritics 2`, content=`catalog_foods`, content_rowid=`id`);",
                "CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY, identity_hash TEXT);",
                "INSERT OR REPLACE INTO room_master_table (id, identity_hash) VALUES(42, 'cc7a792961198b8dd80de9377cf7fdaf');",
                "PRAGMA user_version = 1;",
            )
            ddlStatements.forEach { sql ->
                conn.prepare(sql).use { it.step() }
            }

            val insertSql = """
                INSERT INTO catalog_foods(
                    id, name, brand, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g, default_serving_label, default_serving_grams
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?);
            """.trimIndent()
            foods.forEach { food ->
                conn.prepare(insertSql).use { stmt ->
                    stmt.bindLong(1, food.id)
                    stmt.bindText(2, food.name)
                    stmt.bindText(3, food.brand)
                    stmt.bindDouble(4, food.kcalPer100g)
                    stmt.bindDouble(5, food.proteinPer100g)
                    stmt.bindDouble(6, food.carbsPer100g)
                    stmt.bindDouble(7, food.fatPer100g)
                    stmt.bindText(8, "100g")
                    stmt.bindDouble(9, 100.0)
                    stmt.step()
                }
            }

            conn.prepare("INSERT INTO `catalog_foods_fts`(`catalog_foods_fts`) VALUES('rebuild');").use { it.step() }
        } finally {
            conn.close()
        }
        return dbFile
    }
}
