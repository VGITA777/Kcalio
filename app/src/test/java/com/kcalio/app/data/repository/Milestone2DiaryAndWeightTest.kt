package com.kcalio.app.data.repository

import androidx.room3.useReaderConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.kcalio.app.data.local.catalog.CatalogDatabaseHolder
import com.kcalio.app.data.local.user.UserDatabase
import com.kcalio.app.data.local.user.UserDatabaseHolder
import com.kcalio.app.domain.model.AiSource
import com.kcalio.app.domain.model.CatalogFoodItem
import com.kcalio.app.domain.model.FoodPortion
import com.kcalio.app.domain.model.MealSlot
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.LocalDate

class Milestone2DiaryAndWeightTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun logCatalogFood_insertsSnapshotAndCatalogSource_verifiesProvenance_andRejectsInvalidInputs() = runBlocking {
        val catalogFile = createSeededCatalogDb(
            listOf(
                SeedCatalogFood(
                    id = 501L,
                    name = "Chicken Breast, Skinless",
                    brand = "USDA",
                    kcalPer100g = 165.0,
                    proteinPer100g = 31.0,
                    carbsPer100g = 0.0,
                    fatPer100g = 3.6,
                ),
                SeedCatalogFood(
                    id = 502L,
                    name = "Dense Fat Sample",
                    brand = "Lab",
                    kcalPer100g = 1_000_000_000.0,
                    proteinPer100g = 0.0,
                    carbsPer100g = 0.0,
                    fatPer100g = 0.0,
                ),
            )
        )
        val catalogDb = CatalogDatabaseHolder.createFileCatalogDatabaseForTest(catalogFile.absolutePath)
        val userDb = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        var clockMs = 1_700_000_000_000L
        val diaryRepo = RoomDiaryRepository(userDb, nowEpochMs = { ++clockMs }, catalogDatabase = catalogDb)
        val logDate = LocalDate.of(2026, 9, 1)
        val dateIso = logDate.toString()

        try {
            // 1. Lookup directly from CatalogDatabase (catalogFoodOverride = null)
            val logId1 = diaryRepo.logCatalogFood(
                date = logDate,
                mealSlot = MealSlot.LUNCH,
                catalogFoodId = 501L,
                grams = 200.0,
                notes = "Grilled",
            )

            // 2. Explicit matching override (e.g., from CatalogFoodItem already in memory)
            val overrideItem = CatalogFoodItem(
                id = 777L,
                name = "Brown Rice, Cooked",
                brand = "USDA",
                kcalPer100g = 111.0,
                proteinPer100g = 2.6,
                carbsPer100g = 23.0,
                fatPer100g = 0.9,
            )
            val logId2 = diaryRepo.logCatalogFood(
                date = logDate,
                mealSlot = MealSlot.DINNER,
                catalogFoodId = 777L,
                grams = 150.0,
                notes = "Steamed",
                catalogFoodOverride = overrideItem,
            )

            val entries = diaryRepo.observeLogsForDate(dateIso).first()
            assertEquals(2, entries.size)

            val entry1 = entries.first { it.id == logId1 }
            assertEquals("Chicken Breast, Skinless", entry1.foodName)
            assertEquals(200.0, entry1.grams, 1e-9)
            assertEquals(330.0, entry1.kcal, 1e-9)
            assertEquals(62.0, entry1.proteinG, 1e-9)
            assertEquals(0.0, entry1.carbsG, 1e-9)
            assertEquals(7.2, entry1.fatG, 1e-9)
            assertEquals(AiSource.CATALOG, entry1.aiSource)
            assertEquals(501L, entry1.catalogFoodId)
            assertNull(entry1.customFoodId)
            assertEquals("Grilled", entry1.notes)

            val entry2 = entries.first { it.id == logId2 }
            assertEquals("Brown Rice, Cooked", entry2.foodName)
            assertEquals(150.0, entry2.grams, 1e-9)
            assertEquals(166.5, entry2.kcal, 1e-9)
            assertEquals(3.9, entry2.proteinG, 1e-9)
            assertEquals(34.5, entry2.carbsG, 1e-9)
            assertEquals(1.35, entry2.fatG, 1e-9)
            assertEquals(AiSource.CATALOG, entry2.aiSource)
            assertEquals(777L, entry2.catalogFoodId)
            assertNull(entry2.customFoodId)

            assertEquals(2L, userDb.querySingleLong("SELECT COUNT(*) FROM food_log_catalog_sources"))
            assertEquals(0L, userDb.querySingleLong("SELECT COUNT(*) FROM food_log_custom_sources"))
            assertEquals(0L, userDb.countFoodLogProvenanceViolations())

            // 3. Rejects mismatched catalogFoodOverride.id != catalogFoodId
            try {
                diaryRepo.logCatalogFood(
                    date = logDate,
                    mealSlot = MealSlot.SNACKS,
                    catalogFoodId = 501L,
                    grams = 100.0,
                    catalogFoodOverride = overrideItem, // id = 777 != 501
                )
                fail("Expected IllegalArgumentException for mismatched catalogFoodOverride.id")
            } catch (_: IllegalArgumentException) {
                // expected
            }

            // 4. Rejects missing catalog ID (when override is null)
            try {
                diaryRepo.logCatalogFood(
                    date = logDate,
                    mealSlot = MealSlot.SNACKS,
                    catalogFoodId = 999_999L,
                    grams = 100.0,
                )
                fail("Expected NoSuchElementException for missing catalogFoodId")
            } catch (_: NoSuchElementException) {
                // expected
            }

            // 5. Rejects non-positive id, invalid grams, and scaled macro overflow
            listOf(0L, -10L).forEach { badId ->
                try {
                    diaryRepo.logCatalogFood(logDate, MealSlot.BREAKFAST, badId, 100.0)
                    fail("Expected IllegalArgumentException for catalogFoodId=$badId")
                } catch (_: IllegalArgumentException) {
                    // expected
                }
            }
            listOf(0.0, -5.0, 1_000_000_000.1, Double.NaN, Double.POSITIVE_INFINITY).forEach { badGrams ->
                try {
                    diaryRepo.logCatalogFood(logDate, MealSlot.BREAKFAST, 501L, badGrams)
                    fail("Expected IllegalArgumentException for grams=$badGrams")
                } catch (_: IllegalArgumentException) {
                    // expected
                }
            }
            try {
                diaryRepo.logCatalogFood(logDate, MealSlot.BREAKFAST, 502L, 101.0) // 1.01e9 > 1e9
                fail("Expected IllegalArgumentException for scaled kcal > 1e9")
            } catch (_: IllegalArgumentException) {
                // expected
            }

            // Failed attempts must leave zero partial rows
            assertEquals(2L, userDb.querySingleLong("SELECT COUNT(*) FROM food_logs"))
            assertEquals(2L, userDb.querySingleLong("SELECT COUNT(*) FROM food_log_catalog_sources"))
            assertEquals(0L, userDb.countFoodLogProvenanceViolations())
        } finally {
            userDb.close()
            catalogDb.close()
        }
    }

    @Test
    fun copyYesterdayLogs_copiesActiveCatalogCustomAndQuickAddEntries_skipsSoftDeleted_andHandlesEmptyDay() = runBlocking {
        val catalogFile = createSeededCatalogDb(
            listOf(
                SeedCatalogFood(10L, "Oatmeal, Dry", "USDA", 389.0, 16.9, 66.3, 6.9),
                SeedCatalogFood(11L, "Banana, Raw", "USDA", 89.0, 1.1, 22.8, 0.3),
            )
        )
        val catalogDb = CatalogDatabaseHolder.createFileCatalogDatabaseForTest(catalogFile.absolutePath)
        val userDb = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        var clockMs = 1_700_000_000_000L
        val customRepo = RoomCustomFoodRepository(userDb, nowEpochMs = { ++clockMs })
        val diaryRepo = RoomDiaryRepository(userDb, nowEpochMs = { ++clockMs }, catalogDatabase = catalogDb)

        val emptyTargetDate = LocalDate.of(2026, 9, 10)
        val yesterday = LocalDate.of(2026, 9, 11)
        val today = LocalDate.of(2026, 9, 12)

        try {
            // 1. Empty yesterday -> returns 0 and inserts nothing
            assertEquals(0, diaryRepo.copyYesterdayLogs(emptyTargetDate))
            assertTrue(diaryRepo.observeLogsForDate(emptyTargetDate.toString()).first().isEmpty())

            // 2. Seed yesterday with catalog, custom, quick-add, and soft-deleted logs
            val customFoodId = customRepo.createCustomFood(
                name = "Whey Shake",
                brand = "Optimum",
                kcalPer100g = 400.0,
                proteinPer100g = 80.0,
                carbsPer100g = 10.0,
                fatPer100g = 4.0,
            )
            val yCatalogId = diaryRepo.logCatalogFood(
                date = yesterday,
                mealSlot = MealSlot.BREAKFAST,
                catalogFoodId = 10L,
                grams = 50.0,
                notes = "Morning oats",
                portionQuantity = 0.5,
                portionUnit = "cup",
            )
            val yCustomId = diaryRepo.logCustomFood(
                date = yesterday,
                mealSlot = MealSlot.LUNCH,
                customFoodId = customFoodId,
                grams = 30.0,
                notes = "Post-workout",
                portionQuantity = 1.0,
                portionUnit = "scoop",
            )
            val yQuickId = diaryRepo.logQuickAdd(
                date = yesterday,
                mealSlot = MealSlot.SNACKS,
                foodName = "Espresso",
                kcal = 10.0,
                proteinG = 0.5,
                carbsG = 1.5,
                fatG = 0.2,
                grams = 0.0,
                notes = "Shot",
                portionQuantity = 1.0,
                portionUnit = "cup",
            )
            val yDeletedId = diaryRepo.logCatalogFood(
                date = yesterday,
                mealSlot = MealSlot.DINNER,
                catalogFoodId = 11L,
                grams = 120.0,
            )
            diaryRepo.softDeleteLog(yDeletedId)

            val yesterdayBeforeCopy = diaryRepo.observeLogsForDate(yesterday.toString()).first()
            assertEquals(3, yesterdayBeforeCopy.size)

            // 3. Copy yesterday -> today
            val copiedCount = diaryRepo.copyYesterdayLogs(today)
            assertEquals(3, copiedCount)

            // Prior day entries remain completely unmutated
            val yesterdayAfterCopy = diaryRepo.observeLogsForDate(yesterday.toString()).first()
            assertEquals(yesterdayBeforeCopy, yesterdayAfterCopy)

            val todayEntries = diaryRepo.observeLogsForDate(today.toString()).first()
            assertEquals(3, todayEntries.size)

            val copiedCatalog = todayEntries.first { it.aiSource == AiSource.CATALOG }
            assertNotEquals(yCatalogId, copiedCatalog.id)
            assertEquals(today.toString(), copiedCatalog.dateIso)
            assertEquals(MealSlot.BREAKFAST, copiedCatalog.mealSlot)
            assertEquals("Oatmeal, Dry", copiedCatalog.foodName)
            assertEquals(50.0, copiedCatalog.grams, 1e-9)
            assertEquals(194.5, copiedCatalog.kcal, 1e-9)
            assertEquals(10L, copiedCatalog.catalogFoodId)
            assertNull(copiedCatalog.customFoodId)
            assertEquals("Morning oats", copiedCatalog.notes)
            assertEquals(0.5, copiedCatalog.portionQuantity!!, 1e-9)
            assertEquals("cup", copiedCatalog.portionUnit)

            val copiedCustom = todayEntries.first { it.customFoodId != null }
            assertNotEquals(yCustomId, copiedCustom.id)
            assertEquals(today.toString(), copiedCustom.dateIso)
            assertEquals(MealSlot.LUNCH, copiedCustom.mealSlot)
            assertEquals(AiSource.MANUAL, copiedCustom.aiSource)
            assertEquals("Whey Shake", copiedCustom.foodName)
            assertEquals(30.0, copiedCustom.grams, 1e-9)
            assertEquals(120.0, copiedCustom.kcal, 1e-9)
            assertEquals(customFoodId, copiedCustom.customFoodId)
            assertNull(copiedCustom.catalogFoodId)
            assertEquals("Post-workout", copiedCustom.notes)
            assertEquals(1.0, copiedCustom.portionQuantity!!, 1e-9)
            assertEquals("scoop", copiedCustom.portionUnit)

            val copiedQuick = todayEntries.first { it.catalogFoodId == null && it.customFoodId == null }
            assertNotEquals(yQuickId, copiedQuick.id)
            assertEquals(today.toString(), copiedQuick.dateIso)
            assertEquals(MealSlot.SNACKS, copiedQuick.mealSlot)
            assertEquals(AiSource.MANUAL, copiedQuick.aiSource)
            assertEquals("Espresso", copiedQuick.foodName)
            assertEquals(0.0, copiedQuick.grams, 1e-9)
            assertEquals(10.0, copiedQuick.kcal, 1e-9)
            assertEquals("Shot", copiedQuick.notes)
            assertEquals(1.0, copiedQuick.portionQuantity!!, 1e-9)
            assertEquals("cup", copiedQuick.portionUnit)

            // Daily summary for today reflects all 3 active copied entries and excludes soft-deleted banana
            val todaySummary = diaryRepo.observeDailySummary(today.toString()).first()
            assertEquals(3, todaySummary.entryCount)
            assertEquals(194.5 + 120.0 + 10.0, todaySummary.totalKcal, 1e-9)

            // Provenance & FK integrity hold across both days
            assertEquals(0L, userDb.countFoodLogProvenanceViolations())
            assertEquals(0L, userDb.countForeignKeyViolations())

            // Day whose yesterday had ONLY soft-deleted logs returns 0
            val onlyDeletedDay = LocalDate.of(2026, 9, 20)
            val onlyDeletedId = diaryRepo.logCatalogFood(onlyDeletedDay, MealSlot.BREAKFAST, 11L, 100.0)
            diaryRepo.softDeleteLog(onlyDeletedId)
            assertEquals(0, diaryRepo.copyYesterdayLogs(onlyDeletedDay.plusDays(1)))
            assertTrue(diaryRepo.observeLogsForDate(onlyDeletedDay.plusDays(1).toString()).first().isEmpty())
        } finally {
            userDb.close()
            catalogDb.close()
        }
    }

    @Test
    fun weightRepository_validatesBounds_resurrectsSoftDelete_andComputesSevenDayRollingAverage() = runBlocking {
        val userDb = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        var clockMs = 1_700_000_000_000L
        val weightRepo = RoomWeightRepository(userDb, nowEpochMs = { ++clockMs })
        val anchorDate = LocalDate.of(2026, 10, 10) // window: 2026-10-04 .. 2026-10-10
        val anchorIso = anchorDate.toString()

        try {
            // 1. Bounds validation: 1.0..700.0 accepted; outside or non-finite rejected
            listOf(0.99, 0.0, -10.0, 700.01, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)
                .forEach { badKg ->
                    try {
                        weightRepo.upsertWeight(anchorDate, badKg)
                        fail("Expected IllegalArgumentException for weightKg=$badKg")
                    } catch (_: IllegalArgumentException) {
                        // expected
                    }
                }

            val boundaryDateLow = LocalDate.of(2026, 1, 1)
            val boundaryDateHigh = LocalDate.of(2026, 1, 2)
            weightRepo.upsertWeight(boundaryDateLow, 1.0)
            weightRepo.upsertWeight(boundaryDateHigh, 700.0)
            assertEquals(1.0, weightRepo.observeWeightForDate(boundaryDateLow.toString()).first()!!.weightKg, 1e-9)
            assertEquals(700.0, weightRepo.observeWeightForDate(boundaryDateHigh.toString()).first()!!.weightKg, 1e-9)

            // 2. Empty 7-day rolling window
            val emptyWindow = weightRepo.observeSevenDayRollingAverage(anchorIso).first()
            assertEquals("2026-10-04", emptyWindow.windowStartIso)
            assertEquals("2026-10-10", emptyWindow.windowEndIso)
            assertNull(emptyWindow.averageKg)
            assertEquals(0, emptyWindow.sampleCount)
            assertTrue(emptyWindow.entries.isEmpty())

            // 3. Entries strictly outside [d-6, d] are ignored (d-7 and d+1)
            weightRepo.upsertWeight(anchorDate.minusDays(7), 99.0) // 2026-10-03
            weightRepo.upsertWeight(anchorDate.plusDays(1), 60.0)  // 2026-10-11
            val stillEmpty = weightRepo.observeSevenDayRollingAverage(anchorIso).first()
            assertNull(stillEmpty.averageKg)
            assertEquals(0, stillEmpty.sampleCount)

            // 4. Sparse window (3 entries inside [d-6, d], including both endpoints d-6 and d)
            weightRepo.upsertWeight(anchorDate.minusDays(6), 80.0) // 2026-10-04
            weightRepo.upsertWeight(anchorDate.minusDays(2), 79.0) // 2026-10-08
            weightRepo.upsertWeight(anchorDate, 78.0)              // 2026-10-10
            val sparseWindow = weightRepo.observeSevenDayRollingAverage(anchorIso).first()
            assertEquals(3, sparseWindow.sampleCount)
            assertEquals((80.0 + 79.0 + 78.0) / 3.0, sparseWindow.averageKg!!, 1e-9)
            assertEquals(
                listOf("2026-10-10", "2026-10-08", "2026-10-04"),
                sparseWindow.entries.map { it.dateIso },
            )

            // 5. Soft-delete excludes entry from rolling average and sets deleted_at;
            //    re-upserting the soft-deleted date clears deleted_at = NULL and restores visibility
            assertEquals(1, weightRepo.softDeleteWeight(anchorDate.minusDays(2)))
            assertNull(weightRepo.observeWeightForDate("2026-10-08").first())
            val deletedAtVal = userDb.querySingleNullableLong(
                "SELECT deleted_at FROM weight_logs WHERE date_iso = '2026-10-08'"
            )
            assertNotNull(deletedAtVal)

            val afterSoftDelete = weightRepo.observeSevenDayRollingAverage(anchorIso).first()
            assertEquals(2, afterSoftDelete.sampleCount)
            assertEquals((80.0 + 78.0) / 2.0, afterSoftDelete.averageKg!!, 1e-9)

            weightRepo.upsertWeight(anchorDate.minusDays(2), 77.5)
            val clearedDeletedAt = userDb.querySingleNullableLong(
                "SELECT deleted_at FROM weight_logs WHERE date_iso = '2026-10-08'"
            )
            assertNull(clearedDeletedAt)
            assertEquals(77.5, weightRepo.observeWeightForDate("2026-10-08").first()!!.weightKg, 1e-9)

            // 6. Full 7-day window (2026-10-04 .. 2026-10-10)
            weightRepo.upsertWeight(anchorDate.minusDays(5), 79.5) // 2026-10-05
            weightRepo.upsertWeight(anchorDate.minusDays(4), 79.2) // 2026-10-06
            weightRepo.upsertWeight(anchorDate.minusDays(3), 78.8) // 2026-10-07
            weightRepo.upsertWeight(anchorDate.minusDays(1), 77.8) // 2026-10-09

            val fullWindow = weightRepo.observeSevenDayRollingAverage(anchorIso).first()
            val expectedFullAvg = (80.0 + 79.5 + 79.2 + 78.8 + 77.5 + 77.8 + 78.0) / 7.0
            assertEquals(7, fullWindow.sampleCount)
            assertEquals(expectedFullAvg, fullWindow.averageKg!!, 1e-9)
            assertEquals(
                listOf(
                    "2026-10-10",
                    "2026-10-09",
                    "2026-10-08",
                    "2026-10-07",
                    "2026-10-06",
                    "2026-10-05",
                    "2026-10-04",
                ),
                fullWindow.entries.map { it.dateIso },
            )
        } finally {
            userDb.close()
        }
    }

    @Test
    fun logWithPortions_handlesWeightlessQuickAddGramOmissionAndRejectsInvalid() = runBlocking {
        val catalogFile = createSeededCatalogDb(
            listOf(
                SeedCatalogFood(
                    id = 801L,
                    name = "Grilled Salmon",
                    brand = "Seafood",
                    kcalPer100g = 208.0,
                    proteinPer100g = 20.0,
                    carbsPer100g = 0.0,
                    fatPer100g = 13.0,
                )
            )
        )
        val catalogDb = CatalogDatabaseHolder.createFileCatalogDatabaseForTest(catalogFile.absolutePath)
        val userDb = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        var clockMs = 1_700_000_000_000L
        val customRepo = RoomCustomFoodRepository(userDb, nowEpochMs = { ++clockMs })
        val diaryRepo = RoomDiaryRepository(userDb, nowEpochMs = { ++clockMs }, catalogDatabase = catalogDb)
        val logDate = LocalDate.of(2026, 11, 1)

        try {
            val customId = customRepo.createCustomFood(
                name = "Whey Protein",
                brand = "Optimum",
                kcalPer100g = 400.0,
                proteinPer100g = 80.0,
                carbsPer100g = 10.0,
                fatPer100g = 4.0,
                portions = listOf(FoodPortion(unitLabel = "scoop", gramsPerUnit = 30.0)),
            )

            // 1. Weightless non-gram Quick Add (grams = 0.0, 2 slices)
            val quickId = diaryRepo.logQuickAdd(
                date = logDate,
                mealSlot = MealSlot.BREAKFAST,
                foodName = "Sourdough Toast",
                kcal = 180.0,
                proteinG = 6.0,
                carbsG = 34.0,
                fatG = 1.5,
                grams = 0.0,
                portionQuantity = 2.0,
                portionUnit = "slices",
            )

            // 2. Catalog log in oz (non-gram)
            val catalogLogId = diaryRepo.logCatalogFood(
                date = logDate,
                mealSlot = MealSlot.DINNER,
                catalogFoodId = 801L,
                grams = 85.0485,
                portionQuantity = 3.0,
                portionUnit = "ounces",
            )

            // 3. Custom log with "g" / "grams" omits food_log_portions row
            val gramCustomLogId = diaryRepo.logCustomFood(
                date = logDate,
                mealSlot = MealSlot.SNACKS,
                customFoodId = customId,
                grams = 45.0,
                portionQuantity = 45.0,
                portionUnit = "grams",
            )

            val entries = diaryRepo.observeLogsForDate(logDate.toString()).first()
            assertEquals(3, entries.size)
            val quickEntry = entries.first { it.id == quickId }
            assertEquals(0.0, quickEntry.grams, 1e-9)
            assertEquals(2.0, quickEntry.portionQuantity!!, 1e-9)
            assertEquals("slice", quickEntry.portionUnit)

            val catalogEntry = entries.first { it.id == catalogLogId }
            assertEquals(3.0, catalogEntry.portionQuantity!!, 1e-9)
            assertEquals("oz", catalogEntry.portionUnit)

            val gramCustomEntry = entries.first { it.id == gramCustomLogId }
            assertNull(gramCustomEntry.portionQuantity)
            assertNull(gramCustomEntry.portionUnit)
            assertEquals(2L, userDb.querySingleLong("SELECT COUNT(*) FROM food_log_portions"))

            // 4. Rejects unpaired, non-positive, non-finite, and blank portion inputs
            val invalidAttempts: List<suspend () -> Long> = listOf(
                { diaryRepo.logQuickAdd(logDate, MealSlot.SNACKS, "Bad 1", 10.0, 0.0, 0.0, 0.0, portionQuantity = 2.0, portionUnit = null) },
                { diaryRepo.logQuickAdd(logDate, MealSlot.SNACKS, "Bad 2", 10.0, 0.0, 0.0, 0.0, portionQuantity = null, portionUnit = "slice") },
                { diaryRepo.logQuickAdd(logDate, MealSlot.SNACKS, "Bad 3", 10.0, 0.0, 0.0, 0.0, portionQuantity = 0.0, portionUnit = "slice") },
                { diaryRepo.logQuickAdd(logDate, MealSlot.SNACKS, "Bad 4", 10.0, 0.0, 0.0, 0.0, portionQuantity = Double.NaN, portionUnit = "slice") },
                { diaryRepo.logQuickAdd(logDate, MealSlot.SNACKS, "Bad 5", 10.0, 0.0, 0.0, 0.0, portionQuantity = 1.0, portionUnit = "   ") },
                { diaryRepo.logCustomFood(logDate, MealSlot.SNACKS, customId, 30.0, portionQuantity = -1.0, portionUnit = "scoop") },
                { diaryRepo.logCatalogFood(logDate, MealSlot.SNACKS, 801L, 100.0, portionQuantity = 1.0, portionUnit = "   ") },
            )
            for (attempt in invalidAttempts) {
                try {
                    attempt()
                    fail("Expected IllegalArgumentException for invalid portion input")
                } catch (_: IllegalArgumentException) {
                    // expected
                }
            }
            assertEquals(3L, userDb.querySingleLong("SELECT COUNT(*) FROM food_logs"))
            assertEquals(2L, userDb.querySingleLong("SELECT COUNT(*) FROM food_log_portions"))
        } finally {
            userDb.close()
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
        val portions: List<FoodPortion> = emptyList(),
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
        return "62a03fa7535be933c2c1fdf5ecc17ded"
    }

    private fun createSeededCatalogDb(foods: List<SeedCatalogFood>): File {
        val dbFile = File(tempFolder.newFolder(), "test_catalog_diary.db")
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
            val insertPortionSql = """
                INSERT INTO catalog_food_portions(
                    id, catalog_food_id, unit_label, grams_per_unit, default_quantity, sort_order
                ) VALUES (?, ?, ?, ?, ?, ?);
            """.trimIndent()
            var nextPortionId = 1L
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
                food.portions.forEach { portion ->
                    conn.prepare(insertPortionSql).use { stmt ->
                        stmt.bindLong(1, nextPortionId++)
                        stmt.bindLong(2, food.id)
                        stmt.bindText(3, portion.unitLabel)
                        stmt.bindDouble(4, portion.gramsPerUnit)
                        stmt.bindDouble(5, portion.defaultQuantity)
                        stmt.bindLong(6, portion.sortOrder.toLong())
                        stmt.step()
                    }
                }
            }

            conn.prepare("INSERT INTO `catalog_foods_fts`(`catalog_foods_fts`) VALUES('rebuild');").use { it.step() }
        } finally {
            conn.close()
        }
        return dbFile
    }

    private suspend fun UserDatabase.querySingleLong(sql: String): Long {
        return useReaderConnection { conn ->
            conn.usePrepared(sql) { stmt ->
                assertTrue("Expected row for SQL: $sql", stmt.step())
                stmt.getLong(0)
            }
        }
    }

    private suspend fun UserDatabase.querySingleNullableLong(sql: String): Long? {
        return useReaderConnection { conn ->
            conn.usePrepared(sql) { stmt ->
                assertTrue("Expected row for SQL: $sql", stmt.step())
                if (stmt.isNull(0)) null else stmt.getLong(0)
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
