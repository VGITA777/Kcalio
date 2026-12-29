package com.kcalio.app.domain.usecase

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.kcalio.app.data.local.catalog.CatalogDao
import com.kcalio.app.data.local.catalog.CatalogDatabaseHolder
import com.kcalio.app.data.local.catalog.CatalogFoodWithDefaultPortionRow
import com.kcalio.app.data.local.catalog.CatalogPortionEntity
import com.kcalio.app.data.repository.ValidationGuards
import com.kcalio.app.domain.model.AiSource
import com.kcalio.app.domain.model.ConfidenceLevel
import com.kcalio.app.domain.model.ParsedFoodItem
import com.kcalio.app.domain.model.ParsedMealResult
import kotlinx.coroutines.runBlocking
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
    fun isBetterCandidate_prefersFewerExtraTokensThenExactMatchesThenFtsOrder() = runBlocking {
        // 1. Fewer extraTokens wins even when longer candidate appears first in FTS order
        val extraTokensDao = FakeCatalogDao(
            candidates = listOf(
                catalogRow(id = 1L, name = "Banana raw fresh organic"), // 3 extra tokens
                catalogRow(id = 2L, name = "Banana raw"), // 1 extra token -> winner
            )
        )
        val extraWinner = ReconcileAiItemsWithCatalogUseCase(extraTokensDao)(
            listOf(ParsedFoodItem(name = "Banana", estimatedGrams = 100.0, kcal = 89.0, proteinG = 1.0, carbsG = 23.0, fatG = 0.3))
        ).single()
        assertEquals(2L, extraWinner.catalogMatch?.catalogFoodId)

        // 2. Tied extraTokens: more exact token matches wins over prefix-only match even if later in FTS order
        val exactVsPrefixDao = FakeCatalogDao(
            candidates = listOf(
                catalogRow(id = 10L, name = "Oats rolled"), // query "oat" -> prefix match on "oats" (0 exact)
                catalogRow(id = 11L, name = "Oat flour"), // query "oat" -> exact match on "oat" (1 exact) -> winner
            )
        )
        val exactWinner = ReconcileAiItemsWithCatalogUseCase(exactVsPrefixDao)(
            listOf(ParsedFoodItem(name = "Oat", estimatedGrams = 50.0, kcal = 190.0, proteinG = 6.0, carbsG = 34.0, fatG = 3.0))
        ).single()
        assertEquals(11L, exactWinner.catalogMatch?.catalogFoodId)

        // 3. Tied extraTokens and exactMatchCount: earlier FTS order wins
        val tieBreakDao = FakeCatalogDao(
            candidates = listOf(
                catalogRow(id = 20L, name = "Apple raw"), // ftsOrder 0 -> winner
                catalogRow(id = 21L, name = "Apple fresh"), // ftsOrder 1
            )
        )
        val tieWinner = ReconcileAiItemsWithCatalogUseCase(tieBreakDao)(
            listOf(ParsedFoodItem(name = "Apple", estimatedGrams = 100.0, kcal = 52.0, proteinG = 0.3, carbsG = 14.0, fatG = 0.2))
        ).single()
        assertEquals(20L, tieWinner.catalogMatch?.catalogFoodId)
    }

    @Test
    fun edgeCases_invalidCatalogRows_unitWithoutQuantity_subMinPortion_andPureNumericUnit() = runBlocking {
        // Invalid catalog rows are skipped; valid row further down wins
        val mixedRowsDao = FakeCatalogDao(
            candidates = listOf(
                catalogRow(id = 0L, name = "Rice"), // id <= 0
                catalogRow(id = -5L, name = "Rice"), // negative id
                catalogRow(id = 1L, name = "   "), // blank name
                catalogRow(id = 2L, name = "Rice", kcal = Double.NaN), // non-finite kcal
                catalogRow(id = 3L, name = "Rice", protein = -1.0), // negative macro
                catalogRow(id = 4L, name = "Rice", fat = ValidationGuards.MAX_DOMAIN_REAL + 1.0), // > MAX_DOMAIN_REAL
                catalogRow(id = 5L, name = "Rice", kcal = 130.0, protein = 2.7, carbs = 28.0, fat = 0.3), // valid winner
            ),
            portionsByFoodId = mapOf(
                5L to listOf(
                    CatalogPortionEntity(id = 1L, catalogFoodId = 5L, unitLabel = "cup", gramsPerUnit = 160.0, defaultQuantity = 1.0, sortOrder = 0),
                    CatalogPortionEntity(id = 2L, catalogFoodId = 5L, unitLabel = "bowl", gramsPerUnit = 240.0, defaultQuantity = 1.0, sortOrder = 1),
                )
            ),
        )
        val useCase = ReconcileAiItemsWithCatalogUseCase(mixedRowsDao)

        val results = useCase(
            listOf(
                // servingUnit != null && servingQuantity == null, matching non-default catalog portion ("bowl")
                ParsedFoodItem(
                    name = "Rice",
                    estimatedGrams = 360.0,
                    kcal = 468.0,
                    proteinG = 9.7,
                    carbsG = 100.8,
                    fatG = 1.1,
                    servingQuantity = null,
                    servingUnit = "bowls",
                ),
                // servingUnit != null && servingQuantity == null, unknown unit -> falls back to default catalog portion ("cup")
                ParsedFoodItem(
                    name = "Rice",
                    estimatedGrams = 320.0,
                    kcal = 416.0,
                    proteinG = 8.6,
                    carbsG = 89.6,
                    fatG = 1.0,
                    servingQuantity = null,
                    servingUnit = "ladle",
                ),
                // gramsPerUnit < 0.1 on AI-detected portion for catalog match -> skips tiny unit, falls back to default portion
                ParsedFoodItem(
                    name = "Rice",
                    estimatedGrams = 1.0,
                    kcal = 1.3,
                    proteinG = 0.03,
                    carbsG = 0.28,
                    fatG = 0.0,
                    servingQuantity = 20.0,
                    servingUnit = "grains",
                ),
            )
        )

        assertEquals(5L, results[0].catalogMatch?.catalogFoodId)
        assertEquals("bowl", results[0].servingUnit)
        assertEquals(1.5, results[0].servingQuantity!!, 1e-9)

        assertEquals(5L, results[1].catalogMatch?.catalogFoodId)
        assertEquals("cup", results[1].servingUnit)
        assertEquals(2.0, results[1].servingQuantity!!, 1e-9)

        assertEquals(5L, results[2].catalogMatch?.catalogFoodId)
        assertEquals("cup", results[2].servingUnit)
        assertEquals(1.0 / 160.0, results[2].servingQuantity!!, 1e-9)
        assertFalse(results[2].availablePortions.any { it.unitLabel == "grain" })

        // Unlinked pure-numeric and fraction (including spaced fraction) servingUnit strings are stripped
        val unlinkedUseCase = ReconcileAiItemsWithCatalogUseCase(FakeCatalogDao(emptyList()))
        listOf("2", "0.5", "1/2", "3 / 4", "2 / 3").forEach { numericUnit ->
            val unlinked = unlinkedUseCase(
                listOf(
                    ParsedFoodItem(
                        name = "Mystery Food",
                        estimatedGrams = 100.0,
                        kcal = 200.0,
                        proteinG = 10.0,
                        carbsG = 20.0,
                        fatG = 8.0,
                        servingQuantity = 2.0,
                        servingUnit = numericUnit,
                    )
                )
            ).single()
            assertNull("Expected null servingUnit for '$numericUnit'", unlinked.servingUnit)
            assertNull("Expected null servingQuantity for '$numericUnit'", unlinked.servingQuantity)
            assertEquals(listOf("g", "oz"), unlinked.availablePortions.map { it.unitLabel })
        }
    }

    @Test
    fun adversarialAndDiacriticQueries_matchValidEntriesAndRejectNonMatches() = runBlocking {
        // Folded from [P-4] Milestone3ChallengerTest.probe3_realCatalogAsset_ftsAdversarialQueriesAndDiacritics
        val catalogFile = createSeededCatalogDb(
            listOf(
                SeedCatalogFood(6001L, "O'Brien's Corned Beef", "Deli", 251.0, 18.0, 0.5, 19.0),
                SeedCatalogFood(6002L, "Coca-Cola", "Beverages", 42.0, 0.0, 10.6, 0.0),
                SeedCatalogFood(6003L, "Jalapeño pepper", "Vegetables", 29.0, 0.91, 6.5, 0.37),
                SeedCatalogFood(6004L, "Crème brûlée", "Desserts", 292.0, 4.8, 22.0, 21.0),
                SeedCatalogFood(6005L, "Bananas, raw", "Fruits", 89.0, 1.09, 22.84, 0.33),
            )
        )
        val catalogDb = CatalogDatabaseHolder.createFileCatalogDatabaseForTest(catalogFile.absolutePath)
        val reconcile = ReconcileAiItemsWithCatalogUseCase(catalogDb.catalogDao())

        try {
            val expectedNonMatches = listOf(
                "",
                "   ",
                "*",
                "OR",
                "AND OR NOT *",
                "\"\"",
                "---",
                "Coca-Cola 10:00", // missing tokens "10", "00" in "Coca-Cola"
                "'; DROP TABLE catalog_foods; --",
            )
            val nonMatched = reconcile(
                expectedNonMatches.map { name ->
                    ParsedFoodItem(name = name, estimatedGrams = 100.0, kcal = 120.0, proteinG = 5.0, carbsG = 15.0, fatG = 4.0)
                }
            )
            nonMatched.forEachIndexed { idx, item ->
                assertNull("Expected non-match for '${expectedNonMatches[idx]}'", item.catalogMatch)
            }

            val expectedMatches = listOf(
                "O'Brien's" to 6001L,
                "Coca-Cola" to 6002L,
                Normalizer.normalize("Jalapeño", Normalizer.Form.NFD) to 6003L,
                Normalizer.normalize("Crème brûlée", Normalizer.Form.NFC) to 6004L,
            )
            val matched = reconcile(
                expectedMatches.map { (name, _) ->
                    ParsedFoodItem(name = name, estimatedGrams = 100.0, kcal = 120.0, proteinG = 5.0, carbsG = 15.0, fatG = 4.0)
                }
            )
            expectedMatches.forEachIndexed { idx, (name, expectedId) ->
                assertEquals("Expected catalog match for '$name'", expectedId, matched[idx].catalogMatch?.catalogFoodId)
            }

            // SQL injection payload left catalog intact
            assertEquals(5L, catalogDb.catalogDao().countFoods())
        } finally {
            catalogDb.close()
        }
    }

    @Test
    fun catalogMatch_hydratesPortionsAndAlignsAiServingUnits() = runBlocking {
        val catalogFile = createSeededCatalogDb(
            foods = listOf(
                SeedCatalogFood(
                    id = 90000001L,
                    name = "Jollibee Chickenjoy",
                    brand = "Jollibee",
                    kcalPer100g = 240.0,
                    proteinPer100g = 19.0,
                    carbsPer100g = 9.0,
                    fatPer100g = 14.0,
                ),
                SeedCatalogFood(
                    id = 90000002L,
                    name = "White Rice, steamed",
                    brand = "Staples",
                    kcalPer100g = 130.0,
                    proteinPer100g = 2.7,
                    carbsPer100g = 28.2,
                    fatPer100g = 0.3,
                ),
            ),
            portions = listOf(
                SeedCatalogPortion(
                    id = 1L,
                    catalogFoodId = 90000001L,
                    unitLabel = "piece",
                    gramsPerUnit = 120.0,
                    defaultQuantity = 1.0,
                    sortOrder = 0,
                ),
                SeedCatalogPortion(
                    id = 2L,
                    catalogFoodId = 90000002L,
                    unitLabel = "cup",
                    gramsPerUnit = 160.0,
                    defaultQuantity = 1.0,
                    sortOrder = 0,
                ),
                SeedCatalogPortion(
                    id = 3L,
                    catalogFoodId = 90000002L,
                    unitLabel = "bowl",
                    gramsPerUnit = 280.0,
                    defaultQuantity = 1.0,
                    sortOrder = 1,
                ),
            ),
        )
        val catalogDb = CatalogDatabaseHolder.createFileCatalogDatabaseForTest(catalogFile.absolutePath)
        val useCase = ReconcileAiItemsWithCatalogUseCase(catalogDb.catalogDao())

        try {
            val reconciled = useCase(
                listOf(
                    // 1. AI plural/alias unit ("pcs") matches catalog "piece"
                    ParsedFoodItem(
                        name = "Jollibee Chickenjoy",
                        estimatedGrams = 240.0,
                        kcal = 580.0,
                        proteinG = 45.0,
                        carbsG = 22.0,
                        fatG = 34.0,
                        servingQuantity = 2.0,
                        servingUnit = "pcs",
                    ),
                    // 2. AI omits servingUnit -> aligns to catalog default portion ("cup")
                    ParsedFoodItem(
                        name = "White Rice",
                        estimatedGrams = 240.0,
                        kcal = 312.0,
                        proteinG = 6.5,
                        carbsG = 67.7,
                        fatG = 0.7,
                    ),
                    // 3. AI specifies grams explicitly -> servingQuantity/servingUnit stay null ("g")
                    ParsedFoodItem(
                        name = "White Rice",
                        estimatedGrams = 160.0,
                        kcal = 208.0,
                        proteinG = 4.3,
                        carbsG = 45.1,
                        fatG = 0.5,
                        servingQuantity = 160.0,
                        servingUnit = "grams",
                    ),
                )
            )

            assertEquals(3, reconciled.size)

            val chickenjoy = reconciled[0]
            assertEquals(2.0, chickenjoy.servingQuantity!!, 1e-9)
            assertEquals("piece", chickenjoy.servingUnit)
            assertEquals(listOf("piece"), chickenjoy.catalogMatch!!.portions.map { it.unitLabel })
            assertEquals(listOf("piece", "g", "oz"), chickenjoy.availablePortions.map { it.unitLabel })

            val riceDefault = reconciled[1]
            assertEquals(1.5, riceDefault.servingQuantity!!, 1e-9)
            assertEquals("cup", riceDefault.servingUnit)
            assertEquals(listOf("cup", "bowl"), riceDefault.catalogMatch!!.portions.map { it.unitLabel })
            assertEquals(listOf("cup", "bowl", "g", "oz"), riceDefault.availablePortions.map { it.unitLabel })

            val riceGrams = reconciled[2]
            assertNull(riceGrams.servingQuantity)
            assertNull(riceGrams.servingUnit)
            assertEquals(listOf("cup", "bowl", "g", "oz"), riceGrams.availablePortions.map { it.unitLabel })
        } finally {
            catalogDb.close()
        }
    }

    @Test
    fun unlinkedAiItem_detectsValidNonGramPortionAndFallsBackWhenOutOfBounds() = runBlocking {
        val catalogFile = createSeededCatalogDb(emptyList())
        val catalogDb = CatalogDatabaseHolder.createFileCatalogDatabaseForTest(catalogFile.absolutePath)
        val useCase = ReconcileAiItemsWithCatalogUseCase(catalogDb.catalogDao())

        try {
            val reconciled = useCase(
                listOf(
                    // Valid unlinked portion: 2 slices at 90g -> 45g/slice in 0.1..1e9
                    ParsedFoodItem(
                        name = "Artisan Sourdough Pizza",
                        estimatedGrams = 90.0,
                        kcal = 250.0,
                        proteinG = 10.0,
                        carbsG = 32.0,
                        fatG = 9.0,
                        servingQuantity = 2.0,
                        servingUnit = "slices",
                    ),
                    // Gram unit on unlinked item -> only universal g & oz
                    ParsedFoodItem(
                        name = "Mystery Soup",
                        estimatedGrams = 300.0,
                        kcal = 180.0,
                        proteinG = 8.0,
                        carbsG = 22.0,
                        fatG = 6.0,
                        servingQuantity = 300.0,
                        servingUnit = "g",
                    ),
                    // gramsPerUnit = 1.0 / 20.0 = 0.05 < 0.1 -> fallback to universal only
                    ParsedFoodItem(
                        name = "Sesame Sprinkles",
                        estimatedGrams = 1.0,
                        kcal = 6.0,
                        proteinG = 0.2,
                        carbsG = 0.2,
                        fatG = 0.5,
                        servingQuantity = 20.0,
                        servingUnit = "pinches",
                    ),
                )
            )

            val pizza = reconciled[0]
            assertNull(pizza.catalogMatch)
            assertEquals(2.0, pizza.servingQuantity!!, 1e-9)
            assertEquals("slice", pizza.servingUnit)
            assertEquals(listOf("slice", "g", "oz"), pizza.availablePortions.map { it.unitLabel })
            assertEquals(45.0, pizza.availablePortions.first().gramsPerUnit, 1e-9)

            val soup = reconciled[1]
            assertNull(soup.servingQuantity)
            assertNull(soup.servingUnit)
            assertEquals(listOf("g", "oz"), soup.availablePortions.map { it.unitLabel })

            val sprinkles = reconciled[2]
            assertNull(sprinkles.servingQuantity)
            assertNull(sprinkles.servingUnit)
            assertEquals(listOf("g", "oz"), sprinkles.availablePortions.map { it.unitLabel })
        } finally {
            catalogDb.close()
        }
    }

    @Test
    fun catalogMatchWithEmptyOrNonMatchingPortions_preservesValidAiUnitInAvailablePortions() = runBlocking {
        val catalogFile = createSeededCatalogDb(
            foods = listOf(
                SeedCatalogFood(
                    id = 5001L,
                    name = "Pancit Canton",
                    brand = "Noodles",
                    kcalPer100g = 175.0,
                    proteinPer100g = 6.0,
                    carbsPer100g = 26.0,
                    fatPer100g = 5.0,
                ),
                SeedCatalogFood(
                    id = 5002L,
                    name = "Butter Croissant",
                    brand = "Bakery",
                    kcalPer100g = 406.0,
                    proteinPer100g = 8.2,
                    carbsPer100g = 45.8,
                    fatPer100g = 21.0,
                ),
            ),
            portions = listOf(
                SeedCatalogPortion(
                    id = 10L,
                    catalogFoodId = 5002L,
                    unitLabel = "oz",
                    gramsPerUnit = 28.35,
                    defaultQuantity = 1.0,
                    sortOrder = 0,
                ),
                SeedCatalogPortion(
                    id = 11L,
                    catalogFoodId = 5002L,
                    unitLabel = "croissant",
                    gramsPerUnit = 57.0,
                    defaultQuantity = 1.0,
                    sortOrder = 1,
                ),
            ),
        )
        val catalogDb = CatalogDatabaseHolder.createFileCatalogDatabaseForTest(catalogFile.absolutePath)
        val useCase = ReconcileAiItemsWithCatalogUseCase(catalogDb.catalogDao())

        try {
            val reconciled = useCase(
                listOf(
                    // (a) 0-portion catalog match + AI (1.0, "plate") -> preserves "plate" in availablePortions
                    ParsedFoodItem(
                        name = "Pancit Canton",
                        estimatedGrams = 250.0,
                        kcal = 437.5,
                        proteinG = 15.0,
                        carbsG = 65.0,
                        fatG = 12.5,
                        servingQuantity = 1.0,
                        servingUnit = "plate",
                    ),
                    // (b) Catalog match with [oz, croissant] + AI (1.0, "piece") -> preserves "piece" in availablePortions
                    ParsedFoodItem(
                        name = "Butter Croissant",
                        estimatedGrams = 60.0,
                        kcal = 243.6,
                        proteinG = 4.9,
                        carbsG = 27.5,
                        fatG = 12.6,
                        servingQuantity = 1.0,
                        servingUnit = "piece",
                    ),
                )
            )

            assertEquals(2, reconciled.size)

            val pancit = reconciled[0]
            assertNotNull(pancit.catalogMatch)
            assertEquals(5001L, pancit.catalogMatch?.catalogFoodId)
            assertEquals(1.0, pancit.servingQuantity!!, 1e-9)
            assertEquals("plate", pancit.servingUnit)
            assertEquals(listOf("plate", "g", "oz"), pancit.availablePortions.map { it.unitLabel })
            assertEquals(250.0, pancit.availablePortions.first { it.unitLabel == "plate" }.gramsPerUnit, 1e-9)

            val croissant = reconciled[1]
            assertNotNull(croissant.catalogMatch)
            assertEquals(5002L, croissant.catalogMatch?.catalogFoodId)
            assertEquals(1.0, croissant.servingQuantity!!, 1e-9)
            assertEquals("piece", croissant.servingUnit)
            assertEquals(listOf("oz", "croissant", "piece", "g"), croissant.availablePortions.map { it.unitLabel })
            assertEquals(60.0, croissant.availablePortions.first { it.unitLabel == "piece" }.gramsPerUnit, 1e-9)
        } finally {
            catalogDb.close()
        }
    }

    private fun catalogRow(
        id: Long,
        name: String,
        kcal: Double = 100.0,
        protein: Double = 5.0,
        carbs: Double = 15.0,
        fat: Double = 2.0,
    ) = CatalogFoodWithDefaultPortionRow(
        id = id,
        name = name,
        brand = "",
        kcalPer100g = kcal,
        proteinPer100g = protein,
        carbsPer100g = carbs,
        fatPer100g = fat,
        defaultUnitLabel = null,
        defaultGramsPerUnit = null,
        defaultQuantity = null,
    )

    private class FakeCatalogDao(
        private val candidates: List<CatalogFoodWithDefaultPortionRow>,
        private val portionsByFoodId: Map<Long, List<CatalogPortionEntity>> = emptyMap(),
    ) : CatalogDao {
        override suspend fun searchFts(sanitizedQuery: String, limit: Int): List<CatalogFoodWithDefaultPortionRow> =
            candidates.take(limit)
        override suspend fun browseAlphabetical(limit: Int): List<CatalogFoodWithDefaultPortionRow> = emptyList()
        override suspend fun browseCurated(limit: Int): List<CatalogFoodWithDefaultPortionRow> = emptyList()
        override suspend fun browseNonCurated(limit: Int): List<CatalogFoodWithDefaultPortionRow> = emptyList()
        override suspend fun getById(id: Long): CatalogFoodWithDefaultPortionRow? = null
        override suspend fun getByIds(ids: List<Long>): List<CatalogFoodWithDefaultPortionRow> = emptyList()
        override suspend fun getPortionsForFood(catalogFoodId: Long): List<CatalogPortionEntity> =
            portionsByFoodId[catalogFoodId].orEmpty()
        override suspend fun getPortionsForFoods(catalogFoodIds: List<Long>): List<CatalogPortionEntity> = emptyList()
        override suspend fun countFoods(): Long = candidates.size.toLong()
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

    private data class SeedCatalogPortion(
        val id: Long,
        val catalogFoodId: Long,
        val unitLabel: String,
        val gramsPerUnit: Double,
        val defaultQuantity: Double = 1.0,
        val sortOrder: Int = 0,
    )

    private fun resolveCatalogV2IdentityHash(): String {
        val schemaFile = listOf(
            File("schemas/com.kcalio.app.data.local.catalog.CatalogDatabase/2.json"),
            File("app/schemas/com.kcalio.app.data.local.catalog.CatalogDatabase/2.json"),
        ).firstOrNull { it.isFile }
        if (schemaFile != null) {
            val match = Regex("\"identityHash\"\\s*:\\s*\"([a-fA-F0-9]+)\"").find(schemaFile.readText())
            if (match != null) return match.groupValues[1]
        }
        return "00000000000000000000000000000000"
    }

    private fun createSeededCatalogDb(
        foods: List<SeedCatalogFood>,
        portions: List<SeedCatalogPortion> = emptyList(),
    ): File {
        val dbFile = File(tempFolder.newFolder(), "test_reconcile_catalog.db")
        val conn = BundledSQLiteDriver().open(dbFile.absolutePath)
        val identityHash = resolveCatalogV2IdentityHash()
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
                    PRIMARY KEY(`id`)
                );
                """.trimIndent(),
                "CREATE INDEX IF NOT EXISTS `idx_catalog_foods_name` ON `catalog_foods` (`name`);",
                """
                CREATE TABLE IF NOT EXISTS `catalog_food_portions` (
                    `id` INTEGER NOT NULL,
                    `catalog_food_id` INTEGER NOT NULL,
                    `unit_label` TEXT NOT NULL,
                    `grams_per_unit` REAL NOT NULL,
                    `default_quantity` REAL NOT NULL DEFAULT 1.0,
                    `sort_order` INTEGER NOT NULL DEFAULT 0,
                    PRIMARY KEY(`id`),
                    FOREIGN KEY(`catalog_food_id`) REFERENCES `catalog_foods`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                );
                """.trimIndent(),
                "CREATE UNIQUE INDEX IF NOT EXISTS `idx_catalog_food_portions_food_sort` ON `catalog_food_portions` (`catalog_food_id`, `sort_order`);",
                "CREATE VIRTUAL TABLE IF NOT EXISTS `catalog_foods_fts` USING FTS5(`name`, `brand`, tokenize=`unicode61 remove_diacritics 2`, content=`catalog_foods`, content_rowid=`id`);",
                "CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY, identity_hash TEXT);",
                "INSERT OR REPLACE INTO room_master_table (id, identity_hash) VALUES(42, '$identityHash');",
                "PRAGMA user_version = 2;",
            )
            ddlStatements.forEach { sql ->
                conn.prepare(sql).use { it.step() }
            }

            val insertSql = """
                INSERT INTO catalog_foods(
                    id, name, brand, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g
                ) VALUES (?, ?, ?, ?, ?, ?, ?);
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
                    stmt.step()
                }
            }

            val insertPortionSql = """
                INSERT INTO catalog_food_portions(
                    id, catalog_food_id, unit_label, grams_per_unit, default_quantity, sort_order
                ) VALUES (?, ?, ?, ?, ?, ?);
            """.trimIndent()
            portions.forEach { portion ->
                conn.prepare(insertPortionSql).use { stmt ->
                    stmt.bindLong(1, portion.id)
                    stmt.bindLong(2, portion.catalogFoodId)
                    stmt.bindText(3, portion.unitLabel)
                    stmt.bindDouble(4, portion.gramsPerUnit)
                    stmt.bindDouble(5, portion.defaultQuantity)
                    stmt.bindLong(6, portion.sortOrder.toLong())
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
