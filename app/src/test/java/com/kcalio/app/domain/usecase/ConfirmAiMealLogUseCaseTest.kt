package com.kcalio.app.domain.usecase

import androidx.room3.useReaderConnection
import androidx.room3.useWriterConnection
import com.kcalio.app.data.local.Fts5QuerySanitizer
import com.kcalio.app.data.local.user.UserDatabase
import com.kcalio.app.data.local.user.UserDatabaseHolder
import com.kcalio.app.data.repository.RoomDiaryRepository
import com.kcalio.app.domain.model.AiSource
import com.kcalio.app.domain.model.CatalogMatchSnapshot
import com.kcalio.app.domain.model.ConfidenceLevel
import com.kcalio.app.domain.model.FoodPortion
import com.kcalio.app.domain.model.MealSlot
import com.kcalio.app.domain.model.ReviewMealItem
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.time.LocalDate

class ConfirmAiMealLogUseCaseTest {

    @Test
    fun confirmsAllThreeProvenanceBranches_andPassesSchemaSection63Query() = runBlocking {
        val userDb = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        var clockMs = 1_700_000_000_000L
        val useCase = ConfirmAiMealLogUseCase(userDb, nowEpochMs = { ++clockMs })
        val diaryRepo = RoomDiaryRepository(userDb, nowEpochMs = { ++clockMs })
        val logDate = LocalDate.of(2026, 11, 5)
        val dateIso = logDate.toString()

        try {
            // Branch A: Unmodified catalog match (with updated grams + edited assumptions/confidence)
            val catalogItem = ReviewMealItem(
                localId = "cat-1",
                included = true,
                name = "Bananas, raw",
                estimatedGrams = 100.0,
                kcal = 89.0,
                proteinG = 1.09,
                carbsG = 22.84,
                fatG = 0.33,
                assumptions = "Initial note",
                confidence = ConfidenceLevel.MEDIUM,
                originEngine = AiSource.CLOUD_BYOK,
                catalogMatch = CatalogMatchSnapshot(
                    catalogFoodId = 173944L,
                    originalName = "Bananas, raw",
                    kcalPer100g = 89.0,
                    proteinPer100g = 1.09,
                    carbsPer100g = 22.84,
                    fatPer100g = 0.33,
                ),
                isModifiedFromCatalog = false,
                saveToMyFoods = false,
            )
                .withUpdatedGrams(150.0)
                .withEditedField(assumptions = "1 large banana", confidence = ConfidenceLevel.HIGH)

            // Branch B: Catalog match edited on nutrition + Save to My Foods enabled
            val editedCatalogSavedItem = ReviewMealItem(
                localId = "cat-edited-2",
                included = true,
                name = "Rolled Oats",
                estimatedGrams = 80.0,
                kcal = 304.0,
                proteinG = 10.4,
                carbsG = 54.4,
                fatG = 5.6,
                assumptions = "Cooked with splash of milk",
                confidence = ConfidenceLevel.MEDIUM,
                originEngine = AiSource.CLOUD_BYOK,
                catalogMatch = CatalogMatchSnapshot(
                    catalogFoodId = 4001L,
                    originalName = "Rolled Oats",
                    kcalPer100g = 380.0,
                    proteinPer100g = 13.0,
                    carbsPer100g = 68.0,
                    fatPer100g = 7.0,
                ),
                isModifiedFromCatalog = false,
                saveToMyFoods = false,
            )
                .withEditedField(name = "Protein Oats Bowl", kcal = 360.0)
                .withSaveToMyFoods(true)

            // Branch C: Unlinked AI item without Save to My Foods
            val aiOnlyItem = ReviewMealItem(
                localId = "ai-3",
                included = true,
                name = "Chicken Alfredo",
                estimatedGrams = 320.0,
                kcal = 620.0,
                proteinG = 32.0,
                carbsG = 48.0,
                fatG = 34.0,
                assumptions = "Creamy restaurant pasta",
                confidence = ConfidenceLevel.LOW,
                originEngine = AiSource.CLOUD_BYOK,
                catalogMatch = null,
                isModifiedFromCatalog = false,
                saveToMyFoods = false,
            )

            // Excluded item should be ignored
            val excludedItem = ReviewMealItem(
                localId = "excluded-4",
                included = false,
                name = "Ignored Cookie",
                estimatedGrams = 40.0,
                kcal = 200.0,
                proteinG = 2.0,
                carbsG = 28.0,
                fatG = 9.0,
            )

            val insertedIds = useCase(
                date = logDate,
                mealSlot = MealSlot.LUNCH,
                items = listOf(catalogItem, editedCatalogSavedItem, aiOnlyItem, excludedItem),
            )

            assertEquals(3, insertedIds.size)

            val logs = diaryRepo.observeLogsForDate(dateIso).first()
            assertEquals(3, logs.size)

            // Verify Branch A (CATALOG + food_log_catalog_sources)
            val logA = logs.first { it.id == insertedIds[0] }
            assertEquals("Bananas, raw", logA.foodName)
            assertEquals(150.0, logA.grams, 1e-9)
            assertEquals(89.0 * 1.5, logA.kcal, 1e-9)
            assertEquals(AiSource.CATALOG, logA.aiSource)
            assertEquals("1 large banana", logA.notes)
            assertEquals(173944L, logA.catalogFoodId)
            assertNull(logA.customFoodId)

            // Verify Branch B (CLOUD_BYOK + custom_foods + food_log_custom_sources)
            val logB = logs.first { it.id == insertedIds[1] }
            assertEquals("Protein Oats Bowl", logB.foodName)
            assertEquals(80.0, logB.grams, 1e-9)
            assertEquals(360.0, logB.kcal, 1e-9)
            assertEquals(AiSource.CLOUD_BYOK, logB.aiSource)
            assertEquals("Cooked with splash of milk", logB.notes)
            assertNull(logB.catalogFoodId)
            assertNotNull(logB.customFoodId)

            val customFood = userDb.customFoodDao().getActiveById(logB.customFoodId!!)
            assertNotNull(customFood)
            assertEquals("Protein Oats Bowl", customFood!!.name)
            assertEquals("", customFood.brand)
            assertEquals(360.0 * (100.0 / 80.0), customFood.kcalPer100g, 1e-9)
            assertEquals(10.4 * (100.0 / 80.0), customFood.proteinPer100g, 1e-9)
            assertEquals(54.4 * (100.0 / 80.0), customFood.carbsPer100g, 1e-9)
            assertEquals(5.6 * (100.0 / 80.0), customFood.fatPer100g, 1e-9)
            assertEquals("serving", customFood.defaultUnitLabel)
            assertEquals(80.0, customFood.defaultGramsPerUnit!!, 1e-9)
            assertEquals(1.0, customFood.defaultQuantity!!, 1e-9)
            assertEquals(false, customFood.isFavorite)
            assertNull(customFood.deletedAt)

            val savedPortions = userDb.customFoodDao().getPortionsForFood(customFood.id)
            assertEquals(1, savedPortions.size)
            assertEquals("serving", savedPortions[0].unitLabel)
            assertEquals(80.0, savedPortions[0].gramsPerUnit, 1e-9)
            assertEquals(1.0, savedPortions[0].defaultQuantity, 1e-9)
            assertEquals(0, savedPortions[0].sortOrder)

            // FTS5 sync trigger indexed the newly saved custom food
            val ftsResults = userDb.customFoodDao().searchFts(Fts5QuerySanitizer.sanitize("Protein Oats")!!)
            assertEquals(listOf(customFood.id), ftsResults.map { it.id })

            // Verify Branch C (CLOUD_BYOK without source link)
            val logC = logs.first { it.id == insertedIds[2] }
            assertEquals("Chicken Alfredo", logC.foodName)
            assertEquals(320.0, logC.grams, 1e-9)
            assertEquals(620.0, logC.kcal, 1e-9)
            assertEquals(AiSource.CLOUD_BYOK, logC.aiSource)
            assertEquals("Creamy restaurant pasta", logC.notes)
            assertNull(logC.catalogFoodId)
            assertNull(logC.customFoodId)

            // Verify table counts & database-schema.md §6.3 provenance query == 0
            assertEquals(3L, userDb.querySingleLong("SELECT COUNT(*) FROM food_logs"))
            assertEquals(1L, userDb.querySingleLong("SELECT COUNT(*) FROM food_log_catalog_sources"))
            assertEquals(1L, userDb.querySingleLong("SELECT COUNT(*) FROM food_log_custom_sources"))
            assertEquals(0L, userDb.querySingleLong("SELECT COUNT(*) FROM food_log_portions"))
            assertEquals(1L, userDb.querySingleLong("SELECT COUNT(*) FROM custom_foods"))
            assertEquals(1L, userDb.querySingleLong("SELECT COUNT(*) FROM custom_food_portions"))
            assertEquals(0L, userDb.countFoodLogProvenanceViolations())
            assertEquals(0L, userDb.countFoodLogPortionViolations())
            assertEquals(0L, userDb.countForeignKeyViolations())
        } finally {
            userDb.close()
        }
    }

    @Test
    fun rejectsInvalidItemsBeforeTransaction_andAllowsSubMinGramsWithoutSaveToMyFoods() = runBlocking {
        val userDb = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        var clockMs = 1_700_000_000_000L
        val useCase = ConfirmAiMealLogUseCase(userDb, nowEpochMs = { ++clockMs })
        val logDate = LocalDate.of(2026, 11, 6)

        try {
            // 1. All excluded / empty list rejected
            try {
                useCase(logDate, MealSlot.SNACKS, emptyList())
                fail("Expected IllegalArgumentException for empty list")
            } catch (_: IllegalArgumentException) {
                // expected
            }

            // 2. saveToMyFoods = true with grams < 0.1 rejected
            val subMinServingItem = ReviewMealItem(
                localId = "tiny-1",
                included = true,
                name = "Spice Pinch",
                estimatedGrams = 0.05,
                kcal = 1.0,
                proteinG = 0.0,
                carbsG = 0.2,
                fatG = 0.0,
                originEngine = AiSource.CLOUD_BYOK,
                saveToMyFoods = true,
            )
            try {
                useCase(logDate, MealSlot.SNACKS, listOf(subMinServingItem))
                fail("Expected IllegalArgumentException for saveToMyFoods with grams < 0.1")
            } catch (_: IllegalArgumentException) {
                // expected
            }

            // 3. Per-100g scaling overflow rejected when saveToMyFoods = true
            val overflowCustomFoodItem = ReviewMealItem(
                localId = "overflow-1",
                included = true,
                name = "Dense Energy",
                estimatedGrams = 0.1,
                kcal = 5_000_000.0, // * (100 / 0.1) = 5e9 > 1e9
                proteinG = 0.0,
                carbsG = 0.0,
                fatG = 0.0,
                originEngine = AiSource.CLOUD_BYOK,
                saveToMyFoods = true,
            )
            try {
                useCase(logDate, MealSlot.SNACKS, listOf(overflowCustomFoodItem))
                fail("Expected IllegalArgumentException for per-100g scaling overflow")
            } catch (_: IllegalArgumentException) {
                // expected
            }

            // 4. Multi-item batch with valid item 1 (saveToMyFoods = true) and invalid item 2
            //    fails pre-transaction validation (before withWriteTransaction) with zero writes
            val validFirstItem = ReviewMealItem(
                localId = "valid-1",
                included = true,
                name = "Homemade Smoothie",
                estimatedGrams = 250.0,
                kcal = 220.0,
                proteinG = 18.0,
                carbsG = 26.0,
                fatG = 4.0,
                originEngine = AiSource.CLOUD_BYOK,
                saveToMyFoods = true,
            )
            val invalidSecondItem = ReviewMealItem(
                localId = "invalid-2",
                included = true,
                name = "   ",
                estimatedGrams = 100.0,
                kcal = 100.0,
                proteinG = 5.0,
                carbsG = 10.0,
                fatG = 3.0,
                originEngine = AiSource.CLOUD_BYOK,
                saveToMyFoods = false,
            )
            try {
                useCase(logDate, MealSlot.BREAKFAST, listOf(validFirstItem, invalidSecondItem))
                fail("Expected IllegalArgumentException for blank food name on second item")
            } catch (_: IllegalArgumentException) {
                // expected
            }

            assertEquals(0L, userDb.querySingleLong("SELECT COUNT(*) FROM food_logs"))
            assertEquals(0L, userDb.querySingleLong("SELECT COUNT(*) FROM custom_foods"))
            assertEquals(0L, userDb.querySingleLong("SELECT COUNT(*) FROM food_log_catalog_sources"))
            assertEquals(0L, userDb.querySingleLong("SELECT COUNT(*) FROM food_log_custom_sources"))
            assertEquals(0L, userDb.countFoodLogProvenanceViolations())

            // 5. originEngine = MANUAL or CATALOG rejected on non-catalog-matched items
            listOf(AiSource.MANUAL, AiSource.CATALOG).forEach { badEngine ->
                try {
                    useCase(
                        logDate,
                        MealSlot.LUNCH,
                        listOf(validFirstItem.copy(originEngine = badEngine, saveToMyFoods = false)),
                    )
                    fail("Expected IllegalArgumentException for originEngine=$badEngine")
                } catch (_: IllegalArgumentException) {
                    // expected
                }
            }

            // 6. catalogFoodId <= 0 rejected for unmodified catalog match
            listOf(0L, -1L).forEach { badId ->
                val badCatalogItem = ReviewMealItem(
                    localId = "bad-cat-$badId",
                    included = true,
                    name = "Bad Catalog",
                    estimatedGrams = 100.0,
                    kcal = 100.0,
                    proteinG = 5.0,
                    carbsG = 10.0,
                    fatG = 3.0,
                    originEngine = AiSource.CLOUD_BYOK,
                    catalogMatch = CatalogMatchSnapshot(
                        catalogFoodId = badId,
                        originalName = "Bad Catalog",
                        kcalPer100g = 100.0,
                        proteinPer100g = 5.0,
                        carbsPer100g = 10.0,
                        fatPer100g = 3.0,
                    ),
                )
                try {
                    useCase(logDate, MealSlot.LUNCH, listOf(badCatalogItem))
                    fail("Expected IllegalArgumentException for catalogFoodId=$badId")
                } catch (_: IllegalArgumentException) {
                    // expected
                }
            }

            // 7. NUL character in assumptions rejected
            try {
                useCase(
                    logDate,
                    MealSlot.LUNCH,
                    listOf(validFirstItem.copy(assumptions = "bad\u0000note", saveToMyFoods = false)),
                )
                fail("Expected IllegalArgumentException for NUL in assumptions")
            } catch (_: IllegalArgumentException) {
                // expected
            }

            // 8. Invalid non-gram servingQuantity values consistently rejected before any DB write
            listOf(
                0.0,
                -1.0,
                Double.NaN,
                Double.NEGATIVE_INFINITY,
                Double.POSITIVE_INFINITY,
                1_000_000_001.0,
            ).forEach { invalidQty ->
                try {
                    useCase(
                        logDate,
                        MealSlot.LUNCH,
                        listOf(
                            validFirstItem.copy(
                                saveToMyFoods = false,
                                servingQuantity = invalidQty,
                                servingUnit = "cup",
                            ),
                        ),
                    )
                    fail("Expected IllegalArgumentException for servingQuantity=$invalidQty")
                } catch (_: IllegalArgumentException) {
                    // expected
                }
            }
            assertEquals(0L, userDb.querySingleLong("SELECT COUNT(*) FROM food_logs"))
            assertEquals(0L, userDb.querySingleLong("SELECT COUNT(*) FROM food_log_portions"))

            // 9. Sub-0.1g item WITHOUT saveToMyFoods IS valid (> 0.0) under §6.3
            val validPinch = subMinServingItem.copy(saveToMyFoods = false)
            val ids = useCase(logDate, MealSlot.SNACKS, listOf(validPinch))
            assertEquals(1, ids.size)
            assertEquals(0L, userDb.countFoodLogProvenanceViolations())
            assertEquals(0L, userDb.countFoodLogPortionViolations())
        } finally {
            userDb.close()
        }
    }

    @Test
    fun inTransactionSqliteFailure_rollsBackPriorInsertedLogsSourcesAndCustomFoods() = runBlocking {
        val userDb = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        var clockMs = 1_700_000_000_000L
        val useCase = ConfirmAiMealLogUseCase(userDb, nowEpochMs = { ++clockMs })
        val logDate = LocalDate.of(2026, 11, 8)

        try {
            userDb.useWriterConnection { conn ->
                conn.usePrepared(
                    """
                    CREATE TEMP TRIGGER force_confirm_rollback
                    BEFORE INSERT ON food_logs
                    WHEN NEW.food_name = 'TRIGGER_ROLLBACK'
                    BEGIN
                        SELECT RAISE(ABORT, 'forced tx failure');
                    END;
                    """.trimIndent()
                ) { it.step() }
            }

            val catalogFirst = ReviewMealItem(
                localId = "tx-cat-1",
                included = true,
                name = "Bananas, raw",
                estimatedGrams = 100.0,
                kcal = 89.0,
                proteinG = 1.09,
                carbsG = 22.84,
                fatG = 0.33,
                originEngine = AiSource.CLOUD_BYOK,
                catalogMatch = CatalogMatchSnapshot(
                    catalogFoodId = 173944L,
                    originalName = "Bananas, raw",
                    kcalPer100g = 89.0,
                    proteinPer100g = 1.09,
                    carbsPer100g = 22.84,
                    fatPer100g = 0.33,
                ),
            )
            val savedCustomSecond = ReviewMealItem(
                localId = "tx-cust-2",
                included = true,
                name = "Homemade Shake",
                estimatedGrams = 300.0,
                kcal = 320.0,
                proteinG = 28.0,
                carbsG = 32.0,
                fatG = 8.0,
                originEngine = AiSource.CLOUD_BYOK,
                saveToMyFoods = true,
                servingQuantity = 1.0,
                servingUnit = "glass",
            )
            val failingThird = ReviewMealItem(
                localId = "tx-fail-3",
                included = true,
                name = "TRIGGER_ROLLBACK",
                estimatedGrams = 100.0,
                kcal = 150.0,
                proteinG = 10.0,
                carbsG = 15.0,
                fatG = 5.0,
                originEngine = AiSource.CLOUD_BYOK,
            )

            try {
                useCase(logDate, MealSlot.BREAKFAST, listOf(catalogFirst, savedCustomSecond, failingThird))
                fail("Expected SQLite abort exception from temporary trigger")
            } catch (e: Exception) {
                assertTrue(
                    "Expected forced tx failure message, got: ${e.message}",
                    e.message?.contains("forced tx failure") == true,
                )
            }

            assertEquals(0L, userDb.querySingleLong("SELECT COUNT(*) FROM food_logs"))
            assertEquals(0L, userDb.querySingleLong("SELECT COUNT(*) FROM food_log_catalog_sources"))
            assertEquals(0L, userDb.querySingleLong("SELECT COUNT(*) FROM food_log_custom_sources"))
            assertEquals(0L, userDb.querySingleLong("SELECT COUNT(*) FROM food_log_portions"))
            assertEquals(0L, userDb.querySingleLong("SELECT COUNT(*) FROM custom_foods"))
            assertEquals(0L, userDb.querySingleLong("SELECT COUNT(*) FROM custom_food_portions"))
        } finally {
            userDb.close()
        }
    }

    @Test
    fun buildCustomFoodPortions_skipsInvalidDuplicateAndGramExtraPortions() = runBlocking {
        val userDb = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        var clockMs = 1_700_000_000_000L
        val useCase = ConfirmAiMealLogUseCase(userDb, nowEpochMs = { ++clockMs })
        val logDate = LocalDate.of(2026, 11, 9)

        try {
            val itemWithMixedExtraPortions = ReviewMealItem(
                localId = "mixed-extra",
                included = true,
                name = "Custom Granola",
                estimatedGrams = 60.0,
                kcal = 270.0,
                proteinG = 6.0,
                carbsG = 40.0,
                fatG = 9.0,
                originEngine = AiSource.CLOUD_BYOK,
                catalogMatch = CatalogMatchSnapshot(
                    catalogFoodId = 50001L,
                    originalName = "Granola",
                    kcalPer100g = 450.0,
                    proteinPer100g = 10.0,
                    carbsPer100g = 66.0,
                    fatPer100g = 15.0,
                    portions = listOf(
                        FoodPortion(unitLabel = "   ", gramsPerUnit = 30.0, defaultQuantity = 1.0, sortOrder = 0),
                        FoodPortion(unitLabel = "bad\u0000unit", gramsPerUnit = 30.0, defaultQuantity = 1.0, sortOrder = 1),
                        FoodPortion(unitLabel = "grams", gramsPerUnit = 1.0, defaultQuantity = 50.0, sortOrder = 2),
                        FoodPortion(unitLabel = "pinch", gramsPerUnit = 0.05, defaultQuantity = 1.0, sortOrder = 3),
                        FoodPortion(unitLabel = "nanUnit", gramsPerUnit = Double.NaN, defaultQuantity = 1.0, sortOrder = 4),
                        FoodPortion(unitLabel = "hugeUnit", gramsPerUnit = 1_000_000_001.0, defaultQuantity = 1.0, sortOrder = 5),
                        FoodPortion(unitLabel = "zeroQty", gramsPerUnit = 25.0, defaultQuantity = 0.0, sortOrder = 6),
                        FoodPortion(unitLabel = "infQty", gramsPerUnit = 25.0, defaultQuantity = Double.POSITIVE_INFINITY, sortOrder = 7),
                        FoodPortion(unitLabel = "CUPS", gramsPerUnit = 60.0, defaultQuantity = 1.0, sortOrder = 8), // dup of primary "cup"
                        FoodPortion(unitLabel = "bowl", gramsPerUnit = 120.0, defaultQuantity = 1.0, sortOrder = 9), // valid
                        FoodPortion(unitLabel = "bowls", gramsPerUnit = 150.0, defaultQuantity = 1.0, sortOrder = 10), // dup of "bowl"
                    ),
                ),
                isModifiedFromCatalog = true,
                saveToMyFoods = true,
                servingQuantity = 1.0,
                servingUnit = "cup",
            )

            val insertedIds = useCase(logDate, MealSlot.BREAKFAST, listOf(itemWithMixedExtraPortions))
            val log = RoomDiaryRepository(userDb).observeLogsForDate(logDate.toString()).first().single { it.id == insertedIds.single() }
            val savedPortions = userDb.customFoodDao().getPortionsForFood(log.customFoodId!!)

            assertEquals(listOf("cup", "bowl"), savedPortions.map { it.unitLabel })
            assertEquals(listOf(0, 1), savedPortions.map { it.sortOrder })
            assertEquals(60.0, savedPortions[0].gramsPerUnit, 1e-9)
            assertEquals(120.0, savedPortions[1].gramsPerUnit, 1e-9)
        } finally {
            userDb.close()
        }
    }

    @Test
    fun persistsFoodLogPortionsAndCustomFoodPortions_andFallsBackWhenGramsPerUnitBelowMin() = runBlocking {
        val userDb = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        var clockMs = 1_700_000_000_000L
        val useCase = ConfirmAiMealLogUseCase(userDb, nowEpochMs = { ++clockMs })
        val diaryRepo = RoomDiaryRepository(userDb, nowEpochMs = { ++clockMs })
        val logDate = LocalDate.of(2026, 11, 7)

        try {
            // 1. Unmodified catalog match with non-gram portion -> persists food_log_portions
            val catalogWithPortion = ReviewMealItem(
                localId = "cat-portion",
                included = true,
                name = "Jollibee Chickenjoy",
                estimatedGrams = 240.0,
                kcal = 576.0,
                proteinG = 45.6,
                carbsG = 21.6,
                fatG = 33.6,
                originEngine = AiSource.CLOUD_BYOK,
                catalogMatch = CatalogMatchSnapshot(
                    catalogFoodId = 90000001L,
                    originalName = "Jollibee Chickenjoy",
                    kcalPer100g = 240.0,
                    proteinPer100g = 19.0,
                    carbsPer100g = 9.0,
                    fatPer100g = 14.0,
                    portions = listOf(
                        FoodPortion(unitLabel = "piece", gramsPerUnit = 120.0, defaultQuantity = 1.0, sortOrder = 0)
                    ),
                ),
                servingQuantity = 2.0,
                servingUnit = "pieces",
            )

            // 2. Modified catalog match saved to My Foods with non-gram unit + extra catalog portions
            val savedWithExtraPortions = ReviewMealItem(
                localId = "saved-portion",
                included = true,
                name = "Garlic Fried Rice",
                estimatedGrams = 320.0,
                kcal = 480.0,
                proteinG = 9.0,
                carbsG = 90.0,
                fatG = 8.0,
                originEngine = AiSource.ON_DEVICE_NANO,
                catalogMatch = CatalogMatchSnapshot(
                    catalogFoodId = 90000002L,
                    originalName = "White Rice, steamed",
                    kcalPer100g = 130.0,
                    proteinPer100g = 2.7,
                    carbsPer100g = 28.2,
                    fatPer100g = 0.3,
                    portions = listOf(
                        FoodPortion(unitLabel = "cup", gramsPerUnit = 160.0, defaultQuantity = 1.0, sortOrder = 0),
                        FoodPortion(unitLabel = "bowl", gramsPerUnit = 280.0, defaultQuantity = 1.0, sortOrder = 1),
                    ),
                ),
                isModifiedFromCatalog = true,
                saveToMyFoods = true,
                servingQuantity = 2.0,
                servingUnit = "cup",
            )

            // 3. saveToMyFoods = true where gramsPerUnit = 1.0 / 20.0 = 0.05 < 0.1
            //    -> food_log_portions still records (20.0, "drop"), while custom_food_portions
            //       falls back cleanly to ("serving", 1.0g, defaultQuantity = 1.0)
            val subMinPerUnitSaved = ReviewMealItem(
                localId = "sub-min-per-unit",
                included = true,
                name = "Chili Oil Drops",
                estimatedGrams = 1.0,
                kcal = 9.0,
                proteinG = 0.0,
                carbsG = 0.0,
                fatG = 1.0,
                originEngine = AiSource.CLOUD_BYOK,
                saveToMyFoods = true,
                servingQuantity = 20.0,
                servingUnit = "drops",
            )

            // 4. Gram unit on unlinked item -> omits food_log_portions
            val gramOnlyItem = ReviewMealItem(
                localId = "gram-only",
                included = true,
                name = "Steamed Broccoli",
                estimatedGrams = 120.0,
                kcal = 42.0,
                proteinG = 3.4,
                carbsG = 8.4,
                fatG = 0.5,
                originEngine = AiSource.CLOUD_BYOK,
                servingQuantity = 120.0,
                servingUnit = "g",
            )

            val insertedIds = useCase(
                date = logDate,
                mealSlot = MealSlot.DINNER,
                items = listOf(catalogWithPortion, savedWithExtraPortions, subMinPerUnitSaved, gramOnlyItem),
            )
            assertEquals(4, insertedIds.size)

            val logs = diaryRepo.observeLogsForDate(logDate.toString()).first()
            assertEquals(4, logs.size)

            // Check food_log_portions for item 1
            val log1 = logs.first { it.id == insertedIds[0] }
            assertEquals(2.0, log1.portionQuantity!!, 1e-9)
            assertEquals("piece", log1.portionUnit)

            // Check food_log_portions + custom_food_portions for item 2
            val log2 = logs.first { it.id == insertedIds[1] }
            assertEquals(2.0, log2.portionQuantity!!, 1e-9)
            assertEquals("cup", log2.portionUnit)
            val savedCustom2Portions = userDb.customFoodDao().getPortionsForFood(log2.customFoodId!!)
            assertEquals(2, savedCustom2Portions.size)
            assertEquals("cup", savedCustom2Portions[0].unitLabel)
            assertEquals(160.0, savedCustom2Portions[0].gramsPerUnit, 1e-9)
            assertEquals(2.0, savedCustom2Portions[0].defaultQuantity, 1e-9)
            assertEquals(0, savedCustom2Portions[0].sortOrder)
            assertEquals("bowl", savedCustom2Portions[1].unitLabel)
            assertEquals(280.0, savedCustom2Portions[1].gramsPerUnit, 1e-9)
            assertEquals(1, savedCustom2Portions[1].sortOrder)

            // Check food_log_portions + custom_food_portions < 0.1 fallback for item 3
            val log3 = logs.first { it.id == insertedIds[2] }
            assertEquals(20.0, log3.portionQuantity!!, 1e-9)
            assertEquals("drop", log3.portionUnit)
            val savedCustom3Portions = userDb.customFoodDao().getPortionsForFood(log3.customFoodId!!)
            assertEquals(1, savedCustom3Portions.size)
            assertEquals("serving", savedCustom3Portions[0].unitLabel)
            assertEquals(1.0, savedCustom3Portions[0].gramsPerUnit, 1e-9)
            assertEquals(1.0, savedCustom3Portions[0].defaultQuantity, 1e-9)
            assertEquals(0, savedCustom3Portions[0].sortOrder)

            // Check gram-only item 4 omits food_log_portions
            val log4 = logs.first { it.id == insertedIds[3] }
            assertNull(log4.portionQuantity)
            assertNull(log4.portionUnit)

            assertEquals(3L, userDb.querySingleLong("SELECT COUNT(*) FROM food_log_portions"))
            assertEquals(0L, userDb.countFoodLogProvenanceViolations())
            assertEquals(0L, userDb.countFoodLogPortionViolations())
            assertEquals(0L, userDb.countForeignKeyViolations())
        } finally {
            userDb.close()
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

    private suspend fun UserDatabase.countFoodLogPortionViolations(): Long {
        val sql = """
            SELECT COUNT(*) FROM food_log_portions flp
            LEFT JOIN food_logs fl ON fl.id = flp.food_log_id
            WHERE (
                fl.id IS NOT NULL
                AND typeof(flp.quantity) IN ('integer', 'real')
                AND flp.quantity != 9e999
                AND flp.quantity != -9e999
                AND flp.quantity > 0.0
                AND flp.quantity <= 1e9
                AND typeof(flp.unit_label) = 'text'
                AND length(trim(flp.unit_label, char(9, 10, 11, 12, 13, 32))) > 0
                AND lower(trim(flp.unit_label, char(9, 10, 11, 12, 13, 32))) != 'g'
            ) IS NOT 1
        """.trimIndent()
        return querySingleLong(sql)
    }
}
