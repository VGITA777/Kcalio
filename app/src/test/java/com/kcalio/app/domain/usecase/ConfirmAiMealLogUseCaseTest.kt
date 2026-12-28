package com.kcalio.app.domain.usecase

import androidx.room3.useReaderConnection
import com.kcalio.app.data.local.Fts5QuerySanitizer
import com.kcalio.app.data.local.user.UserDatabase
import com.kcalio.app.data.local.user.UserDatabaseHolder
import com.kcalio.app.data.repository.RoomDiaryRepository
import com.kcalio.app.domain.model.AiSource
import com.kcalio.app.domain.model.CatalogMatchSnapshot
import com.kcalio.app.domain.model.ConfidenceLevel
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
            assertEquals("1 serving", customFood.defaultServingLabel)
            assertEquals(80.0, customFood.defaultServingGrams, 1e-9)
            assertEquals(false, customFood.isFavorite)
            assertNull(customFood.deletedAt)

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
            assertEquals(1L, userDb.querySingleLong("SELECT COUNT(*) FROM custom_foods"))
            assertEquals(0L, userDb.countFoodLogProvenanceViolations())
            assertEquals(0L, userDb.countForeignKeyViolations())
        } finally {
            userDb.close()
        }
    }

    @Test
    fun rejectsGramsBelowMinServingWhenSaveToMyFoodsIsTrue_andRollsBackOnInvalidItem() = runBlocking {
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
            //    must roll back completely with zero partial writes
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

            // 5. Sub-0.1g item WITHOUT saveToMyFoods IS valid (> 0.0) under §6.3
            val validPinch = subMinServingItem.copy(saveToMyFoods = false)
            val ids = useCase(logDate, MealSlot.SNACKS, listOf(validPinch))
            assertEquals(1, ids.size)
            assertEquals(0L, userDb.countFoodLogProvenanceViolations())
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
}
