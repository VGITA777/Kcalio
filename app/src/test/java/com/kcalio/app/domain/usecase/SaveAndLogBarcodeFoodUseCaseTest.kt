package com.kcalio.app.domain.usecase

import androidx.room3.useWriterConnection
import com.kcalio.app.data.local.Fts5QuerySanitizer
import com.kcalio.app.data.local.assertFtsIntegrityValid
import com.kcalio.app.data.local.countForeignKeyViolations
import com.kcalio.app.data.local.querySingleLong
import com.kcalio.app.data.local.user.UserDatabase
import com.kcalio.app.data.local.user.UserDatabaseHolder
import com.kcalio.app.data.repository.RoomBarcodeRepository
import com.kcalio.app.data.repository.RoomCustomFoodRepository
import com.kcalio.app.data.repository.RoomDiaryRepository
import com.kcalio.app.domain.model.AiSource
import com.kcalio.app.domain.model.BarcodeProduct
import com.kcalio.app.domain.model.BarcodeProductSource
import com.kcalio.app.domain.model.FoodPortion
import com.kcalio.app.domain.model.MealSlot
import com.kcalio.app.domain.model.NutritionLabelBasis
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class SaveAndLogBarcodeFoodUseCaseTest {

    @Test
    fun confirmBarcodeLog_withoutSavingToMyFoods_logsBarcodeEntryWithoutCustomFood() = runBlocking {
        val harness = createHarness()
        val date = LocalDate.of(2026, 12, 1)
        try {
            val product = BarcodeProduct(
                barcode = "049000042566",
                name = "Sparkling Water",
                brand = "FizzCo",
                kcalPer100g = 40.0,
                proteinPer100g = 0.0,
                carbsPer100g = 10.0,
                fatPer100g = 0.0,
                portions = listOf(
                    FoodPortion(unitLabel = "cans", gramsPerUnit = 355.0, defaultQuantity = 1.0, sortOrder = 0),
                ),
                source = BarcodeProductSource.OPEN_FOOD_FACTS,
            )

            val result = harness.useCase.confirmBarcodeLog(
                product = product,
                date = date,
                mealSlot = MealSlot.SNACKS,
                grams = 355.0,
                editedNutrition = false,
                saveToMyFoods = false,
                portionQuantity = 1.0,
                portionUnit = "cans",
                notes = "Afternoon drink",
            )

            assertNull(result.customFoodId)
            assertNotNull(result.foodLogId)
            assertEquals("049000042566", result.effectiveBarcode)

            val logs = harness.diaryRepo.observeLogsForDate(date.toString()).first()
            assertEquals(1, logs.size)
            val log = logs.single()
            assertEquals(AiSource.BARCODE, log.aiSource)
            assertEquals("Sparkling Water", log.foodName)
            assertEquals(355.0, log.grams, 1e-6)
            assertEquals(40.0 * 3.55, log.kcal, 1e-6)
            assertEquals(10.0 * 3.55, log.carbsG, 1e-6)
            assertEquals(1.0, log.portionQuantity!!, 1e-6)
            assertEquals("can", log.portionUnit)
            assertEquals("Afternoon drink", log.notes)
            assertNull(log.customFoodId)

            assertEquals(0L, harness.userDb.querySingleLong("SELECT COUNT(*) FROM custom_foods"))
            assertEquals(0L, harness.userDb.querySingleLong("SELECT COUNT(*) FROM food_log_custom_sources"))
            assertEquals(0L, harness.userDb.querySingleLong("SELECT COUNT(*) FROM barcode_custom_food_links"))
            assertEquals(1L, harness.userDb.querySingleLong("SELECT COUNT(*) FROM food_log_portions"))
            assertEquals(0L, harness.userDb.countForeignKeyViolations())
            assertEquals(0L, harness.userDb.countV3BarcodeAndProvenanceViolations())
        } finally {
            harness.close()
        }
    }

    @Test
    fun confirmBarcodeLog_withSaveToMyFoods_persistsCustomFoodLinkPortionsAndBarcodeLog() = runBlocking {
        val harness = createHarness()
        val date = LocalDate.of(2026, 12, 2)
        try {
            val product = BarcodeProduct(
                barcode = "4800016644801",
                name = "Greek Yogurt Cup",
                brand = "DairyPure",
                kcalPer100g = 90.0,
                proteinPer100g = 10.0,
                carbsPer100g = 5.0,
                fatPer100g = 3.0,
                portions = listOf(
                    FoodPortion(unitLabel = "cup", gramsPerUnit = 170.0, defaultQuantity = 1.0, sortOrder = 0),
                ),
                source = BarcodeProductSource.OPEN_FOOD_FACTS,
            )

            val result = harness.useCase.confirmBarcodeLog(
                product = product,
                date = date,
                mealSlot = MealSlot.BREAKFAST,
                grams = 170.0,
                editedNutrition = false,
                saveToMyFoods = true,
                portionQuantity = 1.0,
                portionUnit = "cup",
            )

            assertNotNull(result.customFoodId)
            assertNotNull(result.foodLogId)
            assertEquals("4800016644801", result.effectiveBarcode)

            // Verify custom_foods + custom_food_portions + FTS5
            val savedCustomFood = harness.customFoodRepo.getActiveCustomFoodById(result.customFoodId!!)
            assertNotNull(savedCustomFood)
            assertEquals("Greek Yogurt Cup", savedCustomFood!!.name)
            assertEquals("DairyPure", savedCustomFood.brand)
            assertEquals(90.0, savedCustomFood.kcalPer100g, 1e-6)
            assertEquals(1, savedCustomFood.portions.size)
            assertEquals("cup", savedCustomFood.portions.single().unitLabel)
            assertEquals(170.0, savedCustomFood.portions.single().gramsPerUnit, 1e-6)

            val ftsHits = harness.userDb.customFoodDao().searchFts(Fts5QuerySanitizer.sanitize("Greek Yogurt")!!)
            assertEquals(listOf(result.customFoodId), ftsHits.map { it.id })

            // Verify barcode_products + barcode_custom_food_links
            val cachedRows = harness.userDb.barcodeProductDao().getByBarcodes(listOf("4800016644801"))
            assertEquals(1, cachedRows.size)
            assertEquals(result.customFoodId, cachedRows.single().customFoodId)
            assertEquals(BarcodeProductSource.OPEN_FOOD_FACTS.name, cachedRows.single().source)

            // Verify food_logs + food_log_custom_sources + food_log_portions
            val log = harness.diaryRepo.observeLogsForDate(date.toString()).first().single()
            assertEquals(AiSource.BARCODE, log.aiSource)
            assertEquals(result.customFoodId, log.customFoodId)
            assertEquals(170.0, log.grams, 1e-6)
            assertEquals(90.0 * 1.7, log.kcal, 1e-6)
            assertEquals(1.0, log.portionQuantity!!, 1e-6)
            assertEquals("cup", log.portionUnit)

            harness.userDb.assertFtsIntegrityValid()
            assertEquals(0L, harness.userDb.countForeignKeyViolations())
            assertEquals(0L, harness.userDb.countV3BarcodeAndProvenanceViolations())
        } finally {
            harness.close()
        }
    }

    @Test
    fun confirmBarcodeLog_withEditedNutritionAndEquivalencePeer_updatesPeerAndLinkedFoodInPlace() = runBlocking {
        val harness = createHarness()
        val date = LocalDate.of(2026, 12, 3)
        try {
            // Seed existing 12-digit UPC-A product + linked custom food
            val original = BarcodeProduct(
                barcode = "049000042566",
                name = "Original Granola",
                brand = "CrunchCo",
                kcalPer100g = 400.0,
                proteinPer100g = 8.0,
                carbsPer100g = 64.0,
                fatPer100g = 12.0,
                portions = listOf(
                    FoodPortion(unitLabel = "serving", gramsPerUnit = 50.0, defaultQuantity = 1.0, sortOrder = 0),
                ),
                source = BarcodeProductSource.OPEN_FOOD_FACTS,
            )
            val existingCustomFoodId = harness.barcodeRepo.saveAsCustomFoodAndLink(original)

            // Scan 13-digit EAN-13 equivalent ("0" + 12-digit) with edited nutrition + saveToMyFoods = true
            val editedViaPeer = original.copy(
                barcode = "0049000042566",
                name = "Corrected Granola",
                kcalPer100g = 450.0,
                proteinPer100g = 10.0,
                portions = listOf(
                    FoodPortion(unitLabel = "bowl", gramsPerUnit = 60.0, defaultQuantity = 1.0, sortOrder = 0),
                ),
            )

            val result = harness.useCase.confirmBarcodeLog(
                product = editedViaPeer,
                date = date,
                mealSlot = MealSlot.BREAKFAST,
                grams = 60.0,
                editedNutrition = true,
                saveToMyFoods = true,
                portionQuantity = 1.0,
                portionUnit = "bowl",
            )

            // Updates existing peer PK ("049000042566") and existing customFoodId in place
            assertEquals("049000042566", result.effectiveBarcode)
            assertEquals(existingCustomFoodId, result.customFoodId)
            assertEquals(1L, harness.userDb.querySingleLong("SELECT COUNT(*) FROM barcode_products"))
            assertEquals(1L, harness.userDb.querySingleLong("SELECT COUNT(*) FROM custom_foods"))

            val daoRow = harness.userDb.barcodeProductDao().getByBarcodes(listOf("049000042566")).single()
            assertEquals(BarcodeProductSource.USER_MANUAL.name, daoRow.source)
            assertEquals("Corrected Granola", daoRow.name)
            assertEquals(450.0, daoRow.kcalPer100g, 1e-6)

            val updatedCustom = harness.customFoodRepo.getActiveCustomFoodById(existingCustomFoodId)!!
            assertEquals("Corrected Granola", updatedCustom.name)
            assertEquals(450.0, updatedCustom.kcalPer100g, 1e-6)
            assertEquals("bowl", updatedCustom.portions.single().unitLabel)
            assertEquals(60.0, updatedCustom.portions.single().gramsPerUnit, 1e-6)
            assertEquals(0L, harness.userDb.countV3BarcodeAndProvenanceViolations())
        } finally {
            harness.close()
        }
    }

    @Test
    fun confirmNutritionLabel_perServingWithBarcode_normalizesPer100gLinksAndLogsLabelOcr() = runBlocking {
        val harness = createHarness()
        val date = LocalDate.of(2026, 12, 4)
        try {
            // 2 bars = 80g total -> 40g per bar, 360 kcal per 80g -> 450 kcal/100g
            val result = harness.useCase.confirmNutritionLabel(
                name = "Protein Crunch Bar",
                brand = "FitFoods",
                basis = NutritionLabelBasis.PER_SERVING,
                kcal = 360.0,
                proteinG = 32.0,
                carbsG = 40.0,
                fatG = 8.0,
                servingQuantity = 2.0,
                servingUnit = "bars",
                servingGrams = 80.0,
                barcode = "5012345678900",
                date = date,
                mealSlot = MealSlot.SNACKS,
                saveOnly = false,
            )

            assertNotNull(result.customFoodId)
            assertNotNull(result.foodLogId)
            assertEquals("5012345678900", result.effectiveBarcode)

            val customFood = harness.customFoodRepo.getActiveCustomFoodById(result.customFoodId!!)!!
            assertEquals(450.0, customFood.kcalPer100g, 1e-6)
            assertEquals(40.0, customFood.proteinPer100g, 1e-6)
            assertEquals(50.0, customFood.carbsPer100g, 1e-6)
            assertEquals(10.0, customFood.fatPer100g, 1e-6)
            assertEquals("bar", customFood.portions.single().unitLabel)
            assertEquals(40.0, customFood.portions.single().gramsPerUnit, 1e-6)
            assertEquals(2.0, customFood.portions.single().defaultQuantity, 1e-6)

            val barcodeRow = harness.userDb.barcodeProductDao().getByBarcodes(listOf("5012345678900")).single()
            assertEquals(BarcodeProductSource.LABEL_OCR.name, barcodeRow.source)
            assertEquals(result.customFoodId, barcodeRow.customFoodId)

            val log = harness.diaryRepo.observeLogsForDate(date.toString()).first().single()
            assertEquals(AiSource.LABEL_OCR, log.aiSource)
            assertEquals(result.customFoodId, log.customFoodId)
            assertEquals(80.0, log.grams, 1e-6)
            assertEquals(360.0, log.kcal, 1e-6)
            assertEquals(2.0, log.portionQuantity!!, 1e-6)
            assertEquals("bar", log.portionUnit)

            assertEquals(0L, harness.userDb.countForeignKeyViolations())
            assertEquals(0L, harness.userDb.countV3BarcodeAndProvenanceViolations())
        } finally {
            harness.close()
        }
    }

    @Test
    fun confirmNutritionLabel_saveOnlyPer100gWithoutBarcode_savesCustomFoodOnly() = runBlocking {
        val harness = createHarness()
        try {
            val result = harness.useCase.confirmNutritionLabel(
                name = "Rolled Oats",
                brand = "MillCo",
                basis = NutritionLabelBasis.PER_100G,
                kcal = 380.0,
                proteinG = 13.0,
                carbsG = 67.0,
                fatG = 6.5,
                barcode = null,
                saveOnly = true,
                isFavorite = true,
            )

            assertNotNull(result.customFoodId)
            assertNull(result.foodLogId)
            assertNull(result.effectiveBarcode)

            val customFood = harness.customFoodRepo.getActiveCustomFoodById(result.customFoodId!!)!!
            assertTrue(customFood.isFavorite)
            assertEquals(380.0, customFood.kcalPer100g, 1e-6)
            assertTrue(customFood.portions.isEmpty())

            assertEquals(0L, harness.userDb.querySingleLong("SELECT COUNT(*) FROM food_logs"))
            assertEquals(0L, harness.userDb.querySingleLong("SELECT COUNT(*) FROM barcode_products"))
        } finally {
            harness.close()
        }
    }

    @Test
    fun validationFailureAndTransactionRollback_leaveZeroPartialWrites() = runBlocking {
        val harness = createHarness()
        val date = LocalDate.of(2026, 12, 5)
        try {
            // 1. Pre-transaction validation rejects invalid barcode & missing PER_SERVING grams
            try {
                harness.useCase.confirmBarcodeLog(
                    product = BarcodeProduct(
                        barcode = "123",
                        name = "Bad",
                        kcalPer100g = 100.0,
                        proteinPer100g = 1.0,
                        carbsPer100g = 1.0,
                        fatPer100g = 1.0,
                        source = BarcodeProductSource.USER_MANUAL,
                    ),
                    date = date,
                    mealSlot = MealSlot.LUNCH,
                    grams = 100.0,
                )
                fail("Expected IllegalArgumentException for invalid barcode")
            } catch (_: IllegalArgumentException) {
            }

            try {
                harness.useCase.confirmNutritionLabel(
                    name = "Missing Serving Grams",
                    basis = NutritionLabelBasis.PER_SERVING,
                    kcal = 100.0,
                    proteinG = 5.0,
                    carbsG = 10.0,
                    fatG = 3.0,
                    servingGrams = null,
                    date = date,
                )
                fail("Expected IllegalArgumentException for missing servingGrams")
            } catch (_: IllegalArgumentException) {
            }

            assertEquals(0L, harness.userDb.querySingleLong("SELECT COUNT(*) FROM custom_foods"))
            assertEquals(0L, harness.userDb.querySingleLong("SELECT COUNT(*) FROM barcode_products"))
            assertEquals(0L, harness.userDb.querySingleLong("SELECT COUNT(*) FROM food_logs"))

            // 2. Mid-transaction SQLite failure on food_logs rolls back custom_foods + barcode_products + link
            harness.userDb.useWriterConnection { conn ->
                conn.usePrepared(
                    """
                    CREATE TEMP TRIGGER abort_scanned_log
                    BEFORE INSERT ON food_logs
                    WHEN NEW.food_name = 'ABORT_TX'
                    BEGIN
                        SELECT RAISE(ABORT, 'forced rollback');
                    END;
                    """.trimIndent(),
                ) { it.step() }
            }

            try {
                harness.useCase.confirmNutritionLabel(
                    name = "ABORT_TX",
                    basis = NutritionLabelBasis.PER_100G,
                    kcal = 200.0,
                    proteinG = 10.0,
                    carbsG = 20.0,
                    fatG = 8.0,
                    barcode = "5012345678900",
                    date = date,
                    mealSlot = MealSlot.DINNER,
                    saveOnly = false,
                )
                fail("Expected SQLite abort exception")
            } catch (e: Exception) {
                assertTrue(e.message?.contains("forced rollback") == true)
            }

            assertEquals(0L, harness.userDb.querySingleLong("SELECT COUNT(*) FROM custom_foods"))
            assertEquals(0L, harness.userDb.querySingleLong("SELECT COUNT(*) FROM barcode_products"))
            assertEquals(0L, harness.userDb.querySingleLong("SELECT COUNT(*) FROM barcode_custom_food_links"))
            assertEquals(0L, harness.userDb.querySingleLong("SELECT COUNT(*) FROM food_logs"))
        } finally {
            harness.close()
        }
    }

    @Test
    fun confirmNutritionLabel_onBarcodeAlreadyLinkedToActiveCustomFood_updatesAndReusesExistingFoodWithoutDuplicate() = runBlocking {
        val harness = createHarness()
        val date = LocalDate.of(2026, 12, 6)
        try {
            val original = BarcodeProduct(
                barcode = "049000042566",
                name = "Old Protein Shake",
                brand = "OldBrand",
                kcalPer100g = 60.0,
                proteinPer100g = 8.0,
                carbsPer100g = 4.0,
                fatPer100g = 1.5,
                portions = listOf(
                    FoodPortion(unitLabel = "bottle", gramsPerUnit = 250.0, defaultQuantity = 1.0, sortOrder = 0),
                ),
                source = BarcodeProductSource.OPEN_FOOD_FACTS,
            )
            val existingFoodId = harness.barcodeRepo.saveAsCustomFoodAndLink(original)
            assertEquals(1L, harness.userDb.querySingleLong("SELECT COUNT(*) FROM custom_foods"))

            // Confirm label via EAN-13 equivalence peer ("0" + 12-digit UPC-A)
            val result = harness.useCase.confirmNutritionLabel(
                name = "Updated Protein Shake",
                brand = "NewBrand",
                basis = NutritionLabelBasis.PER_SERVING,
                kcal = 180.0,
                proteinG = 30.0,
                carbsG = 6.0,
                fatG = 3.0,
                servingQuantity = 1.0,
                servingUnit = "cartons",
                servingGrams = 300.0,
                barcode = "0049000042566",
                date = date,
                mealSlot = MealSlot.SNACKS,
                saveOnly = false,
                isFavorite = true,
            )

            assertEquals(existingFoodId, result.customFoodId)
            assertNotNull(result.foodLogId)
            assertEquals("049000042566", result.effectiveBarcode)

            assertEquals(1L, harness.userDb.querySingleLong("SELECT COUNT(*) FROM custom_foods"))
            assertEquals(1L, harness.userDb.querySingleLong("SELECT COUNT(*) FROM barcode_products"))
            assertEquals(1L, harness.userDb.querySingleLong("SELECT COUNT(*) FROM barcode_custom_food_links"))

            val updatedFood = harness.customFoodRepo.getActiveCustomFoodById(existingFoodId)!!
            assertEquals("Updated Protein Shake", updatedFood.name)
            assertEquals("NewBrand", updatedFood.brand)
            assertTrue(updatedFood.isFavorite)
            assertEquals(60.0, updatedFood.kcalPer100g, 1e-6)
            assertEquals(10.0, updatedFood.proteinPer100g, 1e-6)
            assertEquals("carton", updatedFood.portions.single().unitLabel)
            assertEquals(300.0, updatedFood.portions.single().gramsPerUnit, 1e-6)

            val log = harness.diaryRepo.observeLogsForDate(date.toString()).first().single()
            assertEquals(AiSource.LABEL_OCR, log.aiSource)
            assertEquals(existingFoodId, log.customFoodId)
            assertEquals(
                existingFoodId,
                harness.userDb.querySingleLong(
                    "SELECT custom_food_id FROM food_log_custom_sources WHERE food_log_id = ${result.foodLogId}",
                ),
            )
            assertEquals(0L, harness.userDb.countForeignKeyViolations())
            assertEquals(0L, harness.userDb.countV3BarcodeAndProvenanceViolations())
        } finally {
            harness.close()
        }
    }

    @Test
    fun confirmBarcodeLog_saveToMyFoodsFalse_onLinkedBarcode_preservesCustomFoodLinkAndUpdatesWhenEdited() = runBlocking {
        val harness = createHarness()
        val date = LocalDate.of(2026, 12, 7)
        try {
            val seeded = BarcodeProduct(
                barcode = "4800016644801",
                name = "Linked Almond Butter",
                brand = "NutHouse",
                kcalPer100g = 600.0,
                proteinPer100g = 21.0,
                carbsPer100g = 19.0,
                fatPer100g = 52.0,
                portions = listOf(
                    FoodPortion(unitLabel = "tbsp", gramsPerUnit = 16.0, defaultQuantity = 2.0, sortOrder = 0),
                ),
                source = BarcodeProductSource.OPEN_FOOD_FACTS,
            )
            val existingFoodId = harness.barcodeRepo.saveAsCustomFoodAndLink(seeded)

            // 1. saveToMyFoods = false, editedNutrition = false -> preserves customFoodId & food_log_custom_sources
            val uneditedResult = harness.useCase.confirmBarcodeLog(
                product = seeded,
                date = date,
                mealSlot = MealSlot.BREAKFAST,
                grams = 32.0,
                editedNutrition = false,
                saveToMyFoods = false,
                portionQuantity = 2.0,
                portionUnit = "tbsp",
            )
            assertEquals(existingFoodId, uneditedResult.customFoodId)
            assertNotNull(uneditedResult.foodLogId)
            assertEquals(1L, harness.userDb.querySingleLong("SELECT COUNT(*) FROM custom_foods"))
            assertEquals(
                existingFoodId,
                harness.userDb.querySingleLong(
                    "SELECT custom_food_id FROM food_log_custom_sources WHERE food_log_id = ${uneditedResult.foodLogId}",
                ),
            )

            // 2. saveToMyFoods = false, editedNutrition = true -> preserves customFoodId & updates linked custom food in place
            val editedProduct = seeded.copy(
                name = "Roasted Almond Butter",
                brand = "NutHouse Reserve",
                kcalPer100g = 625.0,
                proteinPer100g = 22.0,
                portions = listOf(
                    FoodPortion(unitLabel = "spoon", gramsPerUnit = 15.0, defaultQuantity = 1.0, sortOrder = 0),
                ),
            )
            val editedResult = harness.useCase.confirmBarcodeLog(
                product = editedProduct,
                date = date,
                mealSlot = MealSlot.SNACKS,
                grams = 15.0,
                editedNutrition = true,
                saveToMyFoods = false,
                portionQuantity = 1.0,
                portionUnit = "spoon",
            )

            assertEquals(existingFoodId, editedResult.customFoodId)
            assertNotNull(editedResult.foodLogId)
            assertEquals(1L, harness.userDb.querySingleLong("SELECT COUNT(*) FROM custom_foods"))
            assertEquals(
                existingFoodId,
                harness.userDb.querySingleLong(
                    "SELECT custom_food_id FROM food_log_custom_sources WHERE food_log_id = ${editedResult.foodLogId}",
                ),
            )

            val updatedFood = harness.customFoodRepo.getActiveCustomFoodById(existingFoodId)!!
            assertEquals("Roasted Almond Butter", updatedFood.name)
            assertEquals("NutHouse Reserve", updatedFood.brand)
            assertEquals(625.0, updatedFood.kcalPer100g, 1e-6)
            assertEquals("spoon", updatedFood.portions.single().unitLabel)
            assertEquals(15.0, updatedFood.portions.single().gramsPerUnit, 1e-6)

            val daoRow = harness.userDb.barcodeProductDao().getByBarcodes(listOf("4800016644801")).single()
            assertEquals(BarcodeProductSource.USER_MANUAL.name, daoRow.source)
            assertEquals(existingFoodId, daoRow.customFoodId)

            val logs = harness.diaryRepo.observeLogsForDate(date.toString()).first()
            assertEquals(2, logs.size)
            assertTrue(logs.all { it.customFoodId == existingFoodId && it.aiSource == AiSource.BARCODE })
            assertEquals(0L, harness.userDb.countForeignKeyViolations())
            assertEquals(0L, harness.userDb.countV3BarcodeAndProvenanceViolations())
        } finally {
            harness.close()
        }
    }

    private suspend fun UserDatabase.countV3BarcodeAndProvenanceViolations(): Long {
        val provenanceViolations = querySingleLong(
            """
            SELECT COUNT(*) FROM (
                SELECT fl.id
                FROM food_logs fl
                LEFT JOIN food_log_catalog_sources flcat ON flcat.food_log_id = fl.id
                LEFT JOIN food_log_custom_sources flcust ON flcust.food_log_id = fl.id
                WHERE (
                    (fl.ai_source IN ('BARCODE', 'LABEL_OCR') AND flcat.food_log_id IS NULL AND flcust.food_log_id IS NULL AND fl.grams > 0.0)
                    OR (fl.ai_source IN ('BARCODE', 'LABEL_OCR') AND flcat.food_log_id IS NULL AND flcust.food_log_id IS NOT NULL AND typeof(flcust.custom_food_id) = 'integer' AND flcust.custom_food_id > 0 AND fl.grams >= 0.1)
                ) IS NOT 1
            )
            """.trimIndent(),
        )
        val duplicateEquivPeers = querySingleLong(
            """
            SELECT COUNT(*) FROM barcode_products a
            JOIN barcode_products b
              ON length(a.barcode) = 12
             AND length(b.barcode) = 13
             AND b.barcode = ('0' || a.barcode)
            """.trimIndent(),
        )
        return provenanceViolations + duplicateEquivPeers
    }

    private inner class Harness(
        val userDb: UserDatabase,
        val barcodeRepo: RoomBarcodeRepository,
        val customFoodRepo: RoomCustomFoodRepository,
        val diaryRepo: RoomDiaryRepository,
        val useCase: SaveAndLogBarcodeFoodUseCase,
    ) {
        suspend fun close() {
            userDb.close()
        }
    }

    private fun createHarness(): Harness {
        val userDb = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        var clockMs = 1_700_000_000_000L
        val barcodeRepo = RoomBarcodeRepository(userDb, nowEpochMs = { ++clockMs })
        val customFoodRepo = RoomCustomFoodRepository(userDb, nowEpochMs = { ++clockMs })
        val diaryRepo = RoomDiaryRepository(userDb, nowEpochMs = { ++clockMs })
        val useCase = SaveAndLogBarcodeFoodUseCase(
            userDatabase = userDb,
            barcodeRepository = barcodeRepo,
            diaryRepository = diaryRepo,
            customFoodRepository = customFoodRepo,
            nowEpochMs = { ++clockMs },
        )
        return Harness(userDb, barcodeRepo, customFoodRepo, diaryRepo, useCase)
    }
}
