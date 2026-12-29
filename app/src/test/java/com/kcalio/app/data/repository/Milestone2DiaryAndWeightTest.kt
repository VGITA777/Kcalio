package com.kcalio.app.data.repository

import com.kcalio.app.data.local.SeedCatalogFood
import com.kcalio.app.data.local.TestCatalogAndUserDbFixtures
import com.kcalio.app.data.local.catalog.CatalogDatabaseHolder
import com.kcalio.app.data.local.countFoodLogProvenanceViolations
import com.kcalio.app.data.local.countForeignKeyViolations
import com.kcalio.app.data.local.querySingleLong
import com.kcalio.app.data.local.querySingleNullableLong
import com.kcalio.app.data.local.user.UserDatabaseHolder
import com.kcalio.app.domain.model.AiSource
import com.kcalio.app.domain.model.CatalogFoodItem
import com.kcalio.app.domain.model.FoodPortion
import com.kcalio.app.domain.model.LoggedDaySummary
import com.kcalio.app.domain.model.MealSlot
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.LocalDate
import kotlin.time.Duration.Companion.seconds

class Milestone2DiaryAndWeightTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun logCatalogFood_insertsSnapshotAndCatalogSource_verifiesProvenance_andRejectsInvalidInputs() = runBlocking {
        val catalogFile = TestCatalogAndUserDbFixtures.createSeededCatalogDb(
            tempFolder.newFolder(),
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
            ),
            fileName = "test_catalog_diary.db",
        )
        val catalogDb = CatalogDatabaseHolder.createFileCatalogDatabaseForTest(catalogFile.absolutePath)
        val userDb = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        var clockMs = 1_700_000_000_000L
        val diaryRepo = RoomDiaryRepository(userDb, nowEpochMs = { ++clockMs }, catalogDatabase = catalogDb)
        val diaryRepoWithoutCatalog = RoomDiaryRepository(userDb, nowEpochMs = { ++clockMs }, catalogDatabase = null)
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

            // 2b. catalogDatabase == null: lookup without override fails, explicit override succeeds
            assertThrowsNoSuchElement("logCatalogFood with null catalogDatabase and no override") {
                diaryRepoWithoutCatalog.logCatalogFood(
                    date = logDate,
                    mealSlot = MealSlot.SNACKS,
                    catalogFoodId = 501L,
                    grams = 100.0,
                )
            }
            val overrideLogWithNullCatalogId = diaryRepoWithoutCatalog.logCatalogFood(
                date = logDate,
                mealSlot = MealSlot.SNACKS,
                catalogFoodId = 777L,
                grams = 50.0,
                catalogFoodOverride = overrideItem,
            )
            diaryRepoWithoutCatalog.softDeleteLog(overrideLogWithNullCatalogId)

            val entries = withTimeout(5.seconds) { diaryRepo.observeLogsForDate(dateIso).first() }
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

            assertEquals(3L, userDb.querySingleLong("SELECT COUNT(*) FROM food_log_catalog_sources"))
            assertEquals(0L, userDb.querySingleLong("SELECT COUNT(*) FROM food_log_custom_sources"))
            assertEquals(0L, userDb.countFoodLogProvenanceViolations())

            // 3. Rejects mismatched catalogFoodOverride.id != catalogFoodId
            assertThrowsIAE("mismatched catalogFoodOverride.id") {
                diaryRepo.logCatalogFood(
                    date = logDate,
                    mealSlot = MealSlot.SNACKS,
                    catalogFoodId = 501L,
                    grams = 100.0,
                    catalogFoodOverride = overrideItem, // id = 777 != 501
                )
            }

            // 4. Rejects missing catalog ID (when override is null)
            assertThrowsNoSuchElement("missing catalogFoodId") {
                diaryRepo.logCatalogFood(
                    date = logDate,
                    mealSlot = MealSlot.SNACKS,
                    catalogFoodId = 999_999L,
                    grams = 100.0,
                )
            }

            // 5. Rejects non-positive id, invalid grams, and scaled macro overflow
            listOf(0L, -10L).forEach { badId ->
                assertThrowsIAE("catalogFoodId=$badId") {
                    diaryRepo.logCatalogFood(logDate, MealSlot.BREAKFAST, badId, 100.0)
                }
            }
            listOf(0.0, -5.0, 1_000_000_000.1, Double.NaN, Double.POSITIVE_INFINITY).forEach { badGrams ->
                assertThrowsIAE("grams=$badGrams") {
                    diaryRepo.logCatalogFood(logDate, MealSlot.BREAKFAST, 501L, badGrams)
                }
            }
            assertThrowsIAE("scaled kcal > 1e9") {
                diaryRepo.logCatalogFood(logDate, MealSlot.BREAKFAST, 502L, 101.0) // 1.01e9 > 1e9
            }

            // Failed attempts must leave zero extra rows
            assertEquals(3L, userDb.querySingleLong("SELECT COUNT(*) FROM food_logs"))
            assertEquals(3L, userDb.querySingleLong("SELECT COUNT(*) FROM food_log_catalog_sources"))
            assertEquals(0L, userDb.countFoodLogProvenanceViolations())
        } finally {
            userDb.close()
            catalogDb.close()
        }
    }

    @Test
    fun logCustomFoodAndQuickAdd_negativePaths_andSoftDeleteUndoInvalidAndIdempotency() = runBlocking {
        val userDb = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        var clockMs = 1_700_000_000_000L
        val customRepo = RoomCustomFoodRepository(userDb, nowEpochMs = { ++clockMs })
        val diaryRepo = RoomDiaryRepository(userDb, nowEpochMs = { ++clockMs })
        val day = LocalDate.of(2026, 9, 5)
        val dateIso = day.toString()

        try {
            val activeCustomId = customRepo.createCustomFood(
                name = "Turkey Breast",
                kcalPer100g = 135.0,
                proteinPer100g = 30.0,
                carbsPer100g = 0.0,
                fatPer100g = 1.0,
            )
            val deletedCustomId = customRepo.createCustomFood(
                name = "Archived Bar",
                kcalPer100g = 200.0,
                proteinPer100g = 15.0,
                carbsPer100g = 20.0,
                fatPer100g = 6.0,
            )
            customRepo.softDeleteCustomFood(deletedCustomId)
            val maxCustomId = customRepo.createCustomFood(
                name = "Max Macro Food",
                kcalPer100g = 1_000_000_000.0,
                proteinPer100g = 0.0,
                carbsPer100g = 0.0,
                fatPer100g = 0.0,
            )

            // logCustomFood negative paths
            listOf(0L, -5L).forEach { badId ->
                assertThrowsIAE("logCustomFood customFoodId=$badId") {
                    diaryRepo.logCustomFood(day, MealSlot.LUNCH, badId, 100.0)
                }
            }
            assertThrowsNoSuchElement("logCustomFood missing id") {
                diaryRepo.logCustomFood(day, MealSlot.LUNCH, 999_999L, 100.0)
            }
            assertThrowsNoSuchElement("logCustomFood soft-deleted id") {
                diaryRepo.logCustomFood(day, MealSlot.LUNCH, deletedCustomId, 100.0)
            }
            listOf(0.0, -1.0, 1_000_000_000.1, Double.NaN, Double.POSITIVE_INFINITY).forEach { badGrams ->
                assertThrowsIAE("logCustomFood grams=$badGrams") {
                    diaryRepo.logCustomFood(day, MealSlot.LUNCH, activeCustomId, badGrams)
                }
            }
            assertThrowsIAE("logCustomFood NUL notes") {
                diaryRepo.logCustomFood(day, MealSlot.LUNCH, activeCustomId, 100.0, notes = "bad\u0000note")
            }
            assertThrowsIAE("logCustomFood scaled kcal overflow") {
                diaryRepo.logCustomFood(day, MealSlot.LUNCH, maxCustomId, 101.0)
            }

            // logQuickAdd negative paths
            listOf("", "   ", "\t\n", "Bad\u0000Name").forEach { badName ->
                assertThrowsIAE("logQuickAdd foodName='$badName'") {
                    diaryRepo.logQuickAdd(day, MealSlot.BREAKFAST, badName, 100.0, 5.0, 10.0, 2.0)
                }
            }
            val badReals = listOf(-0.1, 1_000_000_000.1, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)
            badReals.forEach { bad ->
                assertThrowsIAE("logQuickAdd kcal=$bad") {
                    diaryRepo.logQuickAdd(day, MealSlot.BREAKFAST, "Item", bad, 0.0, 0.0, 0.0)
                }
                assertThrowsIAE("logQuickAdd proteinG=$bad") {
                    diaryRepo.logQuickAdd(day, MealSlot.BREAKFAST, "Item", 0.0, bad, 0.0, 0.0)
                }
                assertThrowsIAE("logQuickAdd carbsG=$bad") {
                    diaryRepo.logQuickAdd(day, MealSlot.BREAKFAST, "Item", 0.0, 0.0, bad, 0.0)
                }
                assertThrowsIAE("logQuickAdd fatG=$bad") {
                    diaryRepo.logQuickAdd(day, MealSlot.BREAKFAST, "Item", 0.0, 0.0, 0.0, bad)
                }
                assertThrowsIAE("logQuickAdd grams=$bad") {
                    diaryRepo.logQuickAdd(day, MealSlot.BREAKFAST, "Item", 0.0, 0.0, 0.0, 0.0, grams = bad)
                }
            }
            assertThrowsIAE("logQuickAdd NUL notes") {
                diaryRepo.logQuickAdd(day, MealSlot.BREAKFAST, "Item", 10.0, 1.0, 1.0, 0.0, notes = "bad\u0000note")
            }

            // No rows inserted from any rejected call
            assertEquals(0L, userDb.querySingleLong("SELECT COUNT(*) FROM food_logs"))

            // softDeleteLog / undoSoftDeleteLog invalid IDs & idempotency
            listOf(0L, -1L).forEach { badLogId ->
                assertThrowsIAE("softDeleteLog($badLogId)") { diaryRepo.softDeleteLog(badLogId) }
                assertThrowsIAE("undoSoftDeleteLog($badLogId)") { diaryRepo.undoSoftDeleteLog(badLogId) }
            }
            // Non-existent positive ID is a safe no-op
            diaryRepo.softDeleteLog(888_888L)
            diaryRepo.undoSoftDeleteLog(888_888L)

            val logId = diaryRepo.logQuickAdd(day, MealSlot.SNACKS, "Almonds", 160.0, 6.0, 6.0, 14.0)
            // Undo on already active row is idempotent
            diaryRepo.undoSoftDeleteLog(logId)
            assertEquals(1, withTimeout(5.seconds) { diaryRepo.observeLogsForDate(dateIso).first() }.size)

            // Double softDelete is idempotent and preserves original deleted_at
            diaryRepo.softDeleteLog(logId)
            val firstDeletedAt = userDb.querySingleNullableLong("SELECT deleted_at FROM food_logs WHERE id = $logId")
            assertNotNull(firstDeletedAt)
            diaryRepo.softDeleteLog(logId)
            val secondDeletedAt = userDb.querySingleNullableLong("SELECT deleted_at FROM food_logs WHERE id = $logId")
            assertEquals(firstDeletedAt, secondDeletedAt)
            assertTrue(withTimeout(5.seconds) { diaryRepo.observeLogsForDate(dateIso).first() }.isEmpty())

            // Double undo restores cleanly and stays idempotent
            diaryRepo.undoSoftDeleteLog(logId)
            diaryRepo.undoSoftDeleteLog(logId)
            assertNull(userDb.querySingleNullableLong("SELECT deleted_at FROM food_logs WHERE id = $logId"))
            assertEquals(1, withTimeout(5.seconds) { diaryRepo.observeLogsForDate(dateIso).first() }.size)
        } finally {
            userDb.close()
        }
    }

    @Test
    fun copyYesterdayLogs_copiesActiveCatalogCustomAndQuickAddEntries_skipsSoftDeleted_andHandlesEmptyDay() = runBlocking {
        val catalogFile = TestCatalogAndUserDbFixtures.createSeededCatalogDb(
            tempFolder.newFolder(),
            listOf(
                SeedCatalogFood(10L, "Oatmeal, Dry", "USDA", 389.0, 16.9, 66.3, 6.9),
                SeedCatalogFood(11L, "Banana, Raw", "USDA", 89.0, 1.1, 22.8, 0.3),
            ),
            fileName = "test_catalog_diary.db",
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
            assertTrue(
                withTimeout(5.seconds) { diaryRepo.observeLogsForDate(emptyTargetDate.toString()).first() }.isEmpty(),
            )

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

            val yesterdayBeforeCopy = withTimeout(5.seconds) {
                diaryRepo.observeLogsForDate(yesterday.toString()).first()
            }
            assertEquals(3, yesterdayBeforeCopy.size)

            // 3. Copy yesterday -> today
            val copiedCount = diaryRepo.copyYesterdayLogs(today)
            assertEquals(3, copiedCount)

            // Prior day entries remain completely unmutated
            val yesterdayAfterCopy = withTimeout(5.seconds) {
                diaryRepo.observeLogsForDate(yesterday.toString()).first()
            }
            assertEquals(yesterdayBeforeCopy, yesterdayAfterCopy)

            val todayEntries = withTimeout(5.seconds) {
                diaryRepo.observeLogsForDate(today.toString()).first()
            }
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
            val todaySummary = withTimeout(5.seconds) {
                diaryRepo.observeDailySummary(today.toString()).first()
            }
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
            assertTrue(
                withTimeout(5.seconds) {
                    diaryRepo.observeLogsForDate(onlyDeletedDay.plusDays(1).toString()).first()
                }.isEmpty(),
            )
        } finally {
            userDb.close()
            catalogDb.close()
        }
    }

    @Test
    fun observeLoggedDaySummaries_emptyDbAndPostSubscriptionInsertSoftDeleteUndo() = runBlocking {
        val userDb = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        var clockMs = 1_700_000_000_000L
        val diaryRepo = RoomDiaryRepository(userDb, nowEpochMs = { ++clockMs })
        val day1 = LocalDate.of(2026, 9, 15)
        val day2 = LocalDate.of(2026, 9, 16)
        val emissions = Channel<Map<String, LoggedDaySummary>>(Channel.UNLIMITED)

        try {
            coroutineScope {
                val job = launch {
                    diaryRepo.observeLoggedDaySummaries().collect { emissions.send(it) }
                }
                try {
                    // Empty DB initial emission
                    val initial = withTimeout(5.seconds) { emissions.receive() }
                    assertTrue(initial.isEmpty())

                    // Insert logs across two dates
                    val log1Id = diaryRepo.logQuickAdd(day1, MealSlot.BREAKFAST, "Oats", 300.0, 10.0, 50.0, 6.0)
                    val afterInsert1 = awaitEmission(emissions) { it.size == 1 }
                    assertEquals(LoggedDaySummary(day1.toString(), 300.0, 1), afterInsert1[day1.toString()])

                    diaryRepo.logQuickAdd(day1, MealSlot.LUNCH, "Soup", 200.0, 8.0, 20.0, 9.0)
                    val afterInsert2 = awaitEmission(emissions) { it[day1.toString()]?.entryCount == 2 }
                    assertEquals(LoggedDaySummary(day1.toString(), 500.0, 2), afterInsert2[day1.toString()])

                    val log3Id = diaryRepo.logQuickAdd(day2, MealSlot.DINNER, "Steak", 600.0, 45.0, 0.0, 45.0)
                    val afterInsert3 = awaitEmission(emissions) { it.size == 2 }
                    assertEquals(LoggedDaySummary(day2.toString(), 600.0, 1), afterInsert3[day2.toString()])

                    // Soft-delete removes day2 completely and decrements day1
                    diaryRepo.softDeleteLog(log3Id)
                    val afterDeleteDay2 = awaitEmission(emissions) { it.size == 1 && day2.toString() !in it }
                    assertEquals(2, afterDeleteDay2[day1.toString()]?.entryCount)

                    diaryRepo.softDeleteLog(log1Id)
                    val afterDeleteDay1Entry = awaitEmission(emissions) { it[day1.toString()]?.entryCount == 1 }
                    assertEquals(200.0, afterDeleteDay1Entry[day1.toString()]!!.totalKcal, 1e-9)

                    // Undo restores day2
                    diaryRepo.undoSoftDeleteLog(log3Id)
                    val afterUndo = awaitEmission(emissions) { it.size == 2 }
                    assertEquals(LoggedDaySummary(day2.toString(), 600.0, 1), afterUndo[day2.toString()])
                } finally {
                    job.cancelAndJoin()
                    emissions.close()
                }
            }
        } finally {
            userDb.close()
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
                    assertThrowsIAE("weightKg=$badKg") {
                        weightRepo.upsertWeight(anchorDate, badKg)
                    }
                }

            // softDeleteWeight on missing date returns 0
            assertEquals(0, weightRepo.softDeleteWeight(LocalDate.of(2026, 1, 5)))

            val boundaryDateLow = LocalDate.of(2026, 1, 1)
            val boundaryDateHigh = LocalDate.of(2026, 1, 2)
            weightRepo.upsertWeight(boundaryDateLow, 1.0)
            weightRepo.upsertWeight(boundaryDateHigh, 700.0)
            assertEquals(
                1.0,
                withTimeout(5.seconds) { weightRepo.observeWeightForDate(boundaryDateLow.toString()).first() }!!.weightKg,
                1e-9,
            )
            assertEquals(
                700.0,
                withTimeout(5.seconds) { weightRepo.observeWeightForDate(boundaryDateHigh.toString()).first() }!!.weightKg,
                1e-9,
            )

            // 2. Empty 7-day rolling window
            val emptyWindow = withTimeout(5.seconds) { weightRepo.observeSevenDayRollingAverage(anchorIso).first() }
            assertEquals("2026-10-04", emptyWindow.windowStartIso)
            assertEquals("2026-10-10", emptyWindow.windowEndIso)
            assertNull(emptyWindow.averageKg)
            assertEquals(0, emptyWindow.sampleCount)
            assertTrue(emptyWindow.entries.isEmpty())

            // 3. Entries strictly outside [d-6, d] are ignored (d-7 and d+1)
            weightRepo.upsertWeight(anchorDate.minusDays(7), 99.0) // 2026-10-03
            weightRepo.upsertWeight(anchorDate.plusDays(1), 60.0)  // 2026-10-11
            val stillEmpty = withTimeout(5.seconds) { weightRepo.observeSevenDayRollingAverage(anchorIso).first() }
            assertNull(stillEmpty.averageKg)
            assertEquals(0, stillEmpty.sampleCount)

            // 4. Sparse window (3 entries inside [d-6, d], including both endpoints d-6 and d)
            weightRepo.upsertWeight(anchorDate.minusDays(6), 80.0) // 2026-10-04
            weightRepo.upsertWeight(anchorDate.minusDays(2), 79.0) // 2026-10-08
            weightRepo.upsertWeight(anchorDate, 78.0)              // 2026-10-10
            val sparseWindow = withTimeout(5.seconds) { weightRepo.observeSevenDayRollingAverage(anchorIso).first() }
            assertEquals(3, sparseWindow.sampleCount)
            assertEquals((80.0 + 79.0 + 78.0) / 3.0, sparseWindow.averageKg!!, 1e-9)
            assertEquals(
                listOf("2026-10-10", "2026-10-08", "2026-10-04"),
                sparseWindow.entries.map { it.dateIso },
            )

            // 5. Soft-delete excludes entry from rolling average and sets deleted_at;
            //    deleting again returns 0; re-upserting clears deleted_at = NULL and restores visibility
            assertEquals(1, weightRepo.softDeleteWeight(anchorDate.minusDays(2)))
            assertEquals(0, weightRepo.softDeleteWeight(anchorDate.minusDays(2)))
            assertNull(withTimeout(5.seconds) { weightRepo.observeWeightForDate("2026-10-08").first() })
            val deletedAtVal = userDb.querySingleNullableLong(
                "SELECT deleted_at FROM weight_logs WHERE date_iso = '2026-10-08'",
            )
            assertNotNull(deletedAtVal)

            val afterSoftDelete = withTimeout(5.seconds) { weightRepo.observeSevenDayRollingAverage(anchorIso).first() }
            assertEquals(2, afterSoftDelete.sampleCount)
            assertEquals((80.0 + 78.0) / 2.0, afterSoftDelete.averageKg!!, 1e-9)

            weightRepo.upsertWeight(anchorDate.minusDays(2), 77.5)
            val clearedDeletedAt = userDb.querySingleNullableLong(
                "SELECT deleted_at FROM weight_logs WHERE date_iso = '2026-10-08'",
            )
            assertNull(clearedDeletedAt)
            assertEquals(
                77.5,
                withTimeout(5.seconds) { weightRepo.observeWeightForDate("2026-10-08").first() }!!.weightKg,
                1e-9,
            )

            // 6. Full 7-day window (2026-10-04 .. 2026-10-10)
            weightRepo.upsertWeight(anchorDate.minusDays(5), 79.5) // 2026-10-05
            weightRepo.upsertWeight(anchorDate.minusDays(4), 79.2) // 2026-10-06
            weightRepo.upsertWeight(anchorDate.minusDays(3), 78.8) // 2026-10-07
            weightRepo.upsertWeight(anchorDate.minusDays(1), 77.8) // 2026-10-09

            val fullWindow = withTimeout(5.seconds) { weightRepo.observeSevenDayRollingAverage(anchorIso).first() }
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
        val catalogFile = TestCatalogAndUserDbFixtures.createSeededCatalogDb(
            tempFolder.newFolder(),
            listOf(
                SeedCatalogFood(
                    id = 801L,
                    name = "Grilled Salmon",
                    brand = "Seafood",
                    kcalPer100g = 208.0,
                    proteinPer100g = 20.0,
                    carbsPer100g = 0.0,
                    fatPer100g = 13.0,
                ),
            ),
            fileName = "test_catalog_diary.db",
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

            val entries = withTimeout(5.seconds) { diaryRepo.observeLogsForDate(logDate.toString()).first() }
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

            // 4. Rejects unpaired, non-positive, non-finite, blank, and pure-numeric/fraction portion units
            val invalidAttempts: List<suspend () -> Long> = listOf(
                { diaryRepo.logQuickAdd(logDate, MealSlot.SNACKS, "Bad 1", 10.0, 0.0, 0.0, 0.0, portionQuantity = 2.0, portionUnit = null) },
                { diaryRepo.logQuickAdd(logDate, MealSlot.SNACKS, "Bad 2", 10.0, 0.0, 0.0, 0.0, portionQuantity = null, portionUnit = "slice") },
                { diaryRepo.logQuickAdd(logDate, MealSlot.SNACKS, "Bad 3", 10.0, 0.0, 0.0, 0.0, portionQuantity = 0.0, portionUnit = "slice") },
                { diaryRepo.logQuickAdd(logDate, MealSlot.SNACKS, "Bad 4", 10.0, 0.0, 0.0, 0.0, portionQuantity = Double.NaN, portionUnit = "slice") },
                { diaryRepo.logQuickAdd(logDate, MealSlot.SNACKS, "Bad 5", 10.0, 0.0, 0.0, 0.0, portionQuantity = 1.0, portionUnit = "   ") },
                { diaryRepo.logQuickAdd(logDate, MealSlot.SNACKS, "Bad 6", 10.0, 0.0, 0.0, 0.0, portionQuantity = 1.0, portionUnit = "1") },
                { diaryRepo.logQuickAdd(logDate, MealSlot.SNACKS, "Bad 7", 10.0, 0.0, 0.0, 0.0, portionQuantity = 1.0, portionUnit = "1/2") },
                { diaryRepo.logQuickAdd(logDate, MealSlot.SNACKS, "Bad 8", 10.0, 0.0, 0.0, 0.0, portionQuantity = 1.0, portionUnit = "0.5") },
                { diaryRepo.logCustomFood(logDate, MealSlot.SNACKS, customId, 30.0, portionQuantity = -1.0, portionUnit = "scoop") },
                { diaryRepo.logCustomFood(logDate, MealSlot.SNACKS, customId, 30.0, portionQuantity = 1.0, portionUnit = "1/2") },
                { diaryRepo.logCatalogFood(logDate, MealSlot.SNACKS, 801L, 100.0, portionQuantity = 1.0, portionUnit = "   ") },
                { diaryRepo.logCatalogFood(logDate, MealSlot.SNACKS, 801L, 100.0, portionQuantity = 1.0, portionUnit = "0.5") },
            )
            for (attempt in invalidAttempts) {
                assertThrowsIAE("invalid portion input") { attempt() }
            }
            assertEquals(3L, userDb.querySingleLong("SELECT COUNT(*) FROM food_logs"))
            assertEquals(2L, userDb.querySingleLong("SELECT COUNT(*) FROM food_log_portions"))
        } finally {
            userDb.close()
            catalogDb.close()
        }
    }

    private suspend fun <T> awaitEmission(
        channel: Channel<T>,
        predicate: (T) -> Boolean,
    ): T = withTimeout(5.seconds) {
        while (true) {
            val value = channel.receive()
            if (predicate(value)) return@withTimeout value
        }
        @Suppress("UNREACHABLE_CODE")
        error("unreachable")
    }

    private suspend fun assertThrowsIAE(label: String, block: suspend () -> Unit) {
        try {
            block()
            fail("Expected IllegalArgumentException for $label")
        } catch (_: IllegalArgumentException) {
            // expected
        }
    }

    private suspend fun assertThrowsNoSuchElement(label: String, block: suspend () -> Unit) {
        try {
            block()
            fail("Expected NoSuchElementException for $label")
        } catch (_: NoSuchElementException) {
            // expected
        }
    }
}
