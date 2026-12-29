package com.kcalio.app.ui.diary

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.kcalio.app.cancelAndJoinScope
import com.kcalio.app.data.local.catalog.CatalogDatabaseHolder
import com.kcalio.app.data.local.user.UserDatabaseHolder
import com.kcalio.app.data.repository.DiaryRepository
import com.kcalio.app.data.repository.RoomCustomFoodRepository
import com.kcalio.app.data.repository.RoomDiaryRepository
import com.kcalio.app.data.repository.RoomGoalRepository
import com.kcalio.app.data.repository.RoomWeightRepository
import com.kcalio.app.data.repository.WeightRepository
import com.kcalio.app.domain.model.AiSource
import com.kcalio.app.domain.model.FoodPortion
import com.kcalio.app.domain.model.MealSlot
import com.kcalio.app.domain.model.WeightLogEntry
import com.kcalio.app.domain.model.WeightRollingAverage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import java.io.File
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.milliseconds

class DiaryViewModelMilestone2Test {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val fixedToday: LocalDate = LocalDate.of(2026, 10, 15)

    @Test
    fun copyYesterdayLogs_copiesActiveEntriesWithoutMutatingYesterday_andHandlesEmptyYesterday() = runBlocking {
        val catalogFile = createSeededCatalogDb(
            listOf(
                SeedCatalogFood(10L, "Steel Cut Oats", "USDA", 375.0, 12.5, 67.5, 6.25),
                SeedCatalogFood(11L, "Deleted Yogurt", "USDA", 60.0, 10.0, 4.0, 0.5),
            )
        )
        val catalogDb = CatalogDatabaseHolder.createFileCatalogDatabaseForTest(catalogFile.absolutePath)
        val userDb = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        var clockMs = 1_700_000_000_000L
        val nextClock = { ++clockMs }
        val customRepo = RoomCustomFoodRepository(userDb, nowEpochMs = nextClock)
        val diaryRepo = RoomDiaryRepository(userDb, nowEpochMs = nextClock, catalogDatabase = catalogDb)
        val goalRepo = RoomGoalRepository(userDb, nowEpochMs = nextClock)
        val weightRepo = RoomWeightRepository(userDb, nowEpochMs = nextClock)

        val vm = DiaryViewModel(
            savedStateHandle = SavedStateHandle(),
            diaryRepository = diaryRepo,
            customFoodRepository = customRepo,
            goalRepository = goalRepo,
            todayProvider = { fixedToday },
            weightRepository = weightRepo,
        )

        try {
            vm.awaitState { !it.isLoading }

            // 1. Empty yesterday -> emits "Nothing logged yesterday to copy"
            vm.copyYesterdayLogs()
            val emptyCopyState = vm.awaitState {
                it.snackbarEvent?.message == "Nothing logged yesterday to copy" && !it.isCopyingYesterday
            }
            assertEquals(0, emptyCopyState.summary.entryCount)
            vm.consumeSnackbarEvent(emptyCopyState.snackbarEvent!!.id)

            // 2. Seed yesterday (2026-10-14) with catalog + custom + quick-add + soft-deleted log
            val yesterday = fixedToday.minusDays(1)
            val customId = customRepo.createCustomFood(
                name = "Protein Pancakes",
                brand = "Home",
                kcalPer100g = 220.0,
                proteinPer100g = 18.0,
                carbsPer100g = 25.0,
                fatPer100g = 5.0,
                portions = listOf(
                    FoodPortion(unitLabel = "piece", gramsPerUnit = 75.0, defaultQuantity = 2.0, sortOrder = 0),
                ),
            )
            diaryRepo.logCatalogFood(
                yesterday,
                MealSlot.BREAKFAST,
                10L,
                80.0,
                notes = "Warm",
                portionQuantity = 1.0,
                portionUnit = "cup",
            )
            diaryRepo.logCustomFood(
                yesterday,
                MealSlot.LUNCH,
                customId,
                150.0,
                notes = "Syrup",
                portionQuantity = 2.0,
                portionUnit = "piece",
            )
            diaryRepo.logQuickAdd(yesterday, MealSlot.SNACKS, "Espresso", 10.0, 0.5, 1.5, 0.2)
            val deletedYesterdayId = diaryRepo.logCatalogFood(yesterday, MealSlot.DINNER, 11L, 100.0)
            diaryRepo.softDeleteLog(deletedYesterdayId)

            val yesterdaySnapshotBefore = diaryRepo.observeLogsForDate(yesterday.toString()).first()
            assertEquals(3, yesterdaySnapshotBefore.size)

            // 3. Copy yesterday -> today (2026-10-15)
            vm.copyYesterdayLogs()
            val copiedState = vm.awaitState {
                it.summary.entryCount == 3 &&
                    it.snackbarEvent?.message?.startsWith("Copied ") == true &&
                    !it.isCopyingYesterday
            }
            assertEquals("Copied 3 entries from yesterday", copiedState.snackbarEvent?.message)
            assertEquals(300.0 + 330.0 + 10.0, copiedState.summary.totalKcal, 1e-6)

            val copiedEntries = copiedState.mealSlotSections.flatMap { it.entries }
            assertEquals(3, copiedEntries.size)
            val copiedCatalog = copiedEntries.first { it.aiSource == AiSource.CATALOG && it.catalogFoodId == 10L }
            assertEquals(1.0, copiedCatalog.portionQuantity!!, 1e-6)
            assertEquals("cup", copiedCatalog.portionUnit)
            val copiedCustom = copiedEntries.first { it.customFoodId == customId }
            assertEquals(2.0, copiedCustom.portionQuantity!!, 1e-6)
            assertEquals("piece", copiedCustom.portionUnit)
            assertTrue(copiedEntries.any { it.foodName == "Espresso" && it.catalogFoodId == null && it.customFoodId == null })

            // Yesterday's entries remain untouched
            val yesterdaySnapshotAfter = diaryRepo.observeLogsForDate(yesterday.toString()).first()
            assertEquals(yesterdaySnapshotBefore, yesterdaySnapshotAfter)

            // 4. Single-entry copy message check on an isolated date (2026-10-20)
            val singleSourceDate = LocalDate.of(2026, 10, 19)
            diaryRepo.logQuickAdd(singleSourceDate, MealSlot.BREAKFAST, "Toast", 110.0, 3.0, 20.0, 1.5)
            vm.selectDate(LocalDate.of(2026, 10, 20))
            vm.awaitState { it.selectedDateIso == "2026-10-20" && it.summary.entryCount == 0 }
            vm.copyYesterdayLogs()
            val singleCopied = vm.awaitState {
                it.summary.entryCount == 1 &&
                    it.snackbarEvent?.message == "Copied 1 entry from yesterday"
            }
            assertEquals(110.0, singleCopied.summary.totalKcal, 1e-6)
        } finally {
            vm.cancelAndJoinScope()
            userDb.close()
            catalogDb.close()
        }
    }

    @Test
    fun weightTracking_upsertSoftDeleteSevenDayAverage_andInvalidWeightRejection() = runBlocking {
        val userDb = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        var clockMs = 1_700_000_000_000L
        val nextClock = { ++clockMs }
        val customRepo = RoomCustomFoodRepository(userDb, nowEpochMs = nextClock)
        val diaryRepo = RoomDiaryRepository(userDb, nowEpochMs = nextClock)
        val goalRepo = RoomGoalRepository(userDb, nowEpochMs = nextClock)
        val weightRepo = RoomWeightRepository(userDb, nowEpochMs = nextClock)
        val deleteCompletions = MutableStateFlow(0)
        val trackedWeightRepo = object : WeightRepository by weightRepo {
            override suspend fun softDeleteWeight(date: LocalDate): Int {
                return weightRepo.softDeleteWeight(date).also {
                    deleteCompletions.value += 1
                }
            }
        }

        val vm = DiaryViewModel(
            savedStateHandle = SavedStateHandle(),
            diaryRepository = diaryRepo,
            customFoodRepository = customRepo,
            goalRepository = goalRepo,
            todayProvider = { fixedToday }, // 2026-10-15 -> window 2026-10-09 .. 2026-10-15
            weightRepository = trackedWeightRepo,
        )

        try {
            val initial = vm.awaitState { !it.isLoading }
            assertNull(initial.selectedDateWeight)
            assertNull(initial.latestWeightAsOfDate)
            assertEquals(0, initial.sevenDayWeightAverage?.sampleCount)
            assertNull(initial.sevenDayWeightAverage?.averageKg)

            // Seed out-of-window weight (d-7 = 2026-10-08) -> latestWeightAsOfDate sees it, 7-day average ignores it
            weightRepo.upsertWeight(fixedToday.minusDays(7), 85.0)
            val withOutOfWindow = vm.awaitState { it.latestWeightAsOfDate?.weightKg == 85.0 }
            assertNull(withOutOfWindow.selectedDateWeight)
            assertEquals(0, withOutOfWindow.sevenDayWeightAverage?.sampleCount)
            assertNull(withOutOfWindow.sevenDayWeightAverage?.averageKg)

            // Sparse window: add 2 prior days inside [d-6, d], then upsert selectedDate via ViewModel
            weightRepo.upsertWeight(fixedToday.minusDays(6), 80.0) // 2026-10-09
            weightRepo.upsertWeight(fixedToday.minusDays(3), 79.0) // 2026-10-12
            vm.upsertWeight(78.4)

            val sparseState = vm.awaitState {
                it.selectedDateWeight?.weightKg == 78.4 &&
                    it.latestWeightAsOfDate?.weightKg == 78.4 &&
                    it.sevenDayWeightAverage?.sampleCount == 3 &&
                    it.snackbarEvent?.message == "Saved weight 78.4 kg"
            }
            assertEquals(78.4, sparseState.latestWeightAsOfDate?.weightKg!!, 1e-9)
            assertEquals((80.0 + 79.0 + 78.4) / 3.0, sparseState.sevenDayWeightAverage?.averageKg!!, 1e-9)
            assertEquals("Saved weight 78.4 kg", sparseState.snackbarEvent?.message)
            vm.consumeSnackbarEvent(sparseState.snackbarEvent!!.id)

            // Invalid weight rejection emits error snackbar without mutating persisted weight
            for (badWeight in listOf(701.0, 0.99, 0.0, Double.NaN)) {
                vm.upsertWeight(badWeight)
                val invalidState = vm.awaitState { it.snackbarEvent != null }
                val invalidSnackbar = invalidState.snackbarEvent!!
                assertTrue(
                    "Expected bounds validation snackbar for $badWeight, got: ${invalidSnackbar.message}",
                    invalidSnackbar.message.contains("weightKg"),
                )
                assertEquals(78.4, invalidState.selectedDateWeight?.weightKg!!, 1e-9)
                vm.consumeSnackbarEvent(invalidSnackbar.id)
                vm.awaitState { it.snackbarEvent == null }
            }

            // Exact valid boundaries: 1.0 and 700.0
            vm.upsertWeight(1.0)
            val minBoundary = vm.awaitState {
                it.selectedDateWeight?.weightKg == 1.0 && it.snackbarEvent?.message == "Saved weight 1.0 kg"
            }
            vm.consumeSnackbarEvent(minBoundary.snackbarEvent!!.id)
            vm.awaitState { it.snackbarEvent == null }

            vm.upsertWeight(700.0)
            val maxBoundary = vm.awaitState {
                it.selectedDateWeight?.weightKg == 700.0 && it.snackbarEvent?.message == "Saved weight 700.0 kg"
            }
            vm.consumeSnackbarEvent(maxBoundary.snackbarEvent!!.id)
            vm.awaitState { it.snackbarEvent == null }

            // Restore 78.4 for rolling-average checks below
            vm.upsertWeight(78.4)
            val restoredState = vm.awaitState {
                it.selectedDateWeight?.weightKg == 78.4 && it.snackbarEvent?.message == "Saved weight 78.4 kg"
            }
            vm.consumeSnackbarEvent(restoredState.snackbarEvent!!.id)
            vm.awaitState { it.snackbarEvent == null }

            // Full 7-day window (2026-10-09 .. 2026-10-15)
            weightRepo.upsertWeight(fixedToday.minusDays(5), 79.8) // 2026-10-10
            weightRepo.upsertWeight(fixedToday.minusDays(4), 79.4) // 2026-10-11
            weightRepo.upsertWeight(fixedToday.minusDays(2), 78.8) // 2026-10-13
            weightRepo.upsertWeight(fixedToday.minusDays(1), 78.6) // 2026-10-14

            val fullWindowState = vm.awaitState { it.sevenDayWeightAverage?.sampleCount == 7 }
            val fullAvg = (80.0 + 79.8 + 79.4 + 79.0 + 78.8 + 78.6 + 78.4) / 7.0
            assertEquals(fullAvg, fullWindowState.sevenDayWeightAverage?.averageKg!!, 1e-9)

            // Soft-delete selectedDate weight -> selectedDateWeight = null, latestWeightAsOfDate falls back to d-1 (78.6),
            // 7-day average drops to 6 samples
            vm.softDeleteWeight()
            val afterDeleteState = vm.awaitState {
                it.selectedDateWeight == null &&
                    it.latestWeightAsOfDate?.weightKg == 78.6 &&
                    it.sevenDayWeightAverage?.sampleCount == 6 &&
                    it.snackbarEvent?.message == "Weight entry removed"
            }
            assertEquals(78.6, afterDeleteState.latestWeightAsOfDate?.weightKg!!, 1e-9)
            val sixDayAvg = (80.0 + 79.8 + 79.4 + 79.0 + 78.8 + 78.6) / 6.0
            assertEquals(sixDayAvg, afterDeleteState.sevenDayWeightAverage?.averageKg!!, 1e-9)
            vm.consumeSnackbarEvent(afterDeleteState.snackbarEvent!!.id)
            vm.awaitState { it.snackbarEvent == null }

            // Soft-delete when no weight entry exists on selectedDate stays safe without emitting removal snackbar
            vm.softDeleteWeight()
            withTimeout(5_000.milliseconds) { deleteCompletions.first { it == 2 } }
            vm.selectDate(fixedToday.minusDays(1))
            val afterMissingDelete = vm.awaitState { it.selectedDateIso == fixedToday.minusDays(1).toString() }
            assertNull(afterMissingDelete.snackbarEvent)
        } finally {
            vm.cancelAndJoinScope()
            userDb.close()
        }
    }

    @Test
    fun softDeleteWeight_emitsSnackbarOnlyWhenDeletedRowCountIsPositive() = runBlocking {
        val userDb = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        var clockMs = 1_700_000_000_000L
        val nextClock = { ++clockMs }
        val customRepo = RoomCustomFoodRepository(userDb, nowEpochMs = nextClock)
        val diaryRepo = RoomDiaryRepository(userDb, nowEpochMs = nextClock)
        val goalRepo = RoomGoalRepository(userDb, nowEpochMs = nextClock)

        var nextDeletedRowCount = 0
        val stubWeightRepo = object : WeightRepository {
            override suspend fun getLatestWeightAsOf(dateIso: String): WeightLogEntry? = null
            override fun observeWeightForDate(dateIso: String): Flow<WeightLogEntry?> = flowOf(null)
            override fun observeLatestWeightAsOf(dateIso: String): Flow<WeightLogEntry?> = flowOf(null)
            override fun observeSevenDayRollingAverage(dateIso: String): Flow<WeightRollingAverage> =
                flowOf(WeightRollingAverage(dateIso, dateIso, null, 0, emptyList()))
            override suspend fun upsertWeight(date: LocalDate, weightKg: Double) = Unit
            override suspend fun softDeleteWeight(date: LocalDate): Int = nextDeletedRowCount
        }

        val vm = DiaryViewModel(
            savedStateHandle = SavedStateHandle(),
            diaryRepository = diaryRepo,
            customFoodRepository = customRepo,
            goalRepository = goalRepo,
            todayProvider = { fixedToday },
            weightRepository = stubWeightRepo,
        )

        try {
            vm.awaitState { !it.isLoading }

            // 0 deleted rows -> no snackbar emitted
            nextDeletedRowCount = 0
            vm.softDeleteWeight()
            assertNull(vm.uiState.value.snackbarEvent)

            // 1 deleted row -> emits "Weight entry removed"
            nextDeletedRowCount = 1
            vm.softDeleteWeight()
            val afterDelete = vm.awaitState { it.snackbarEvent != null }
            assertEquals("Weight entry removed", afterDelete.snackbarEvent?.message)
        } finally {
            vm.cancelAndJoinScope()
            userDb.close()
        }
    }

    @Test
    fun copyYesterdayLogs_doubleTapGuardFiresOnce_andErrorPathResetsBusyStateAndShowsSnackbar() = runBlocking {
        val userDb = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        var clockMs = 1_700_000_000_000L
        val nextClock = { ++clockMs }
        val customRepo = RoomCustomFoodRepository(userDb, nowEpochMs = nextClock)
        val realDiaryRepo = RoomDiaryRepository(userDb, nowEpochMs = nextClock)
        val goalRepo = RoomGoalRepository(userDb, nowEpochMs = nextClock)

        val callCount = AtomicInteger(0)
        val copyEntered = CompletableDeferred<Unit>()
        val copyGate = CompletableDeferred<Int>()
        val shouldThrow = CompletableDeferred<Boolean>()

        val controlledDiaryRepo = object : DiaryRepository by realDiaryRepo {
            override suspend fun copyYesterdayLogs(targetDate: LocalDate): Int {
                callCount.incrementAndGet()
                copyEntered.complete(Unit)
                if (shouldThrow.isCompleted && shouldThrow.await()) {
                    throw IllegalStateException("copy boom")
                }
                return copyGate.await()
            }
        }

        val vm = DiaryViewModel(
            savedStateHandle = SavedStateHandle(),
            diaryRepository = controlledDiaryRepo,
            customFoodRepository = customRepo,
            goalRepository = goalRepo,
            todayProvider = { fixedToday },
        )

        try {
            vm.awaitState { !it.isLoading }

            // 1. Rapid double-tap while first copy is in flight invokes repository only once
            vm.copyYesterdayLogs()
            vm.copyYesterdayLogs()
            vm.awaitState { it.isCopyingYesterday }
            withTimeout(5_000.milliseconds) { copyEntered.await() }
            assertEquals(1, callCount.get())

            copyGate.complete(2)
            val afterSuccess = vm.awaitState { !it.isCopyingYesterday && it.snackbarEvent != null }
            assertEquals("Copied 2 entries from yesterday", afterSuccess.snackbarEvent?.message)
            assertEquals(1, callCount.get())
            vm.consumeSnackbarEvent(afterSuccess.snackbarEvent!!.id)
            vm.awaitState { it.snackbarEvent == null }

            // 2. Repository error resets isCopyingYesterday and emits error snackbar
            shouldThrow.complete(true)
            vm.copyYesterdayLogs()
            val afterError = vm.awaitState { !it.isCopyingYesterday && it.snackbarEvent != null }
            assertEquals("copy boom", afterError.snackbarEvent?.message)
            assertEquals(2, callCount.get())
        } finally {
            copyGate.complete(0)
            shouldThrow.complete(false)
            vm.cancelAndJoinScope()
            userDb.close()
        }
    }

    @Test
    fun backwardCompatibility_nullWeightRepository_emitsNullWeightFieldsAndDoesNotCrash() = runBlocking {
        val userDb = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        var clockMs = 1_700_000_000_000L
        val nextClock = { ++clockMs }
        val customRepo = RoomCustomFoodRepository(userDb, nowEpochMs = nextClock)
        val diaryRepo = RoomDiaryRepository(userDb, nowEpochMs = nextClock)
        val goalRepo = RoomGoalRepository(userDb, nowEpochMs = nextClock)

        val vm = DiaryViewModel(
            savedStateHandle = SavedStateHandle(),
            diaryRepository = diaryRepo,
            customFoodRepository = customRepo,
            goalRepository = goalRepo,
            todayProvider = { fixedToday },
            weightRepository = null,
        )

        try {
            val state = vm.awaitState { !it.isLoading }
            assertNull(state.selectedDateWeight)
            assertNull(state.latestWeightAsOfDate)
            assertNull(state.sevenDayWeightAverage)
            assertFalse(state.isCopyingYesterday)

            // Calling weight mutations when weightRepository == null must be safe no-ops
            vm.upsertWeight(75.0)
            vm.softDeleteWeight()
            vm.selectDate(fixedToday.minusDays(1))

            val afterNav = vm.awaitState { it.selectedDateIso == "2026-10-14" }
            assertNull(afterNav.selectedDateWeight)
            assertNull(afterNav.latestWeightAsOfDate)
            assertNull(afterNav.sevenDayWeightAverage)
            assertNull(afterNav.snackbarEvent)
        } finally {
            vm.cancelAndJoinScope()
            userDb.close()
        }
    }

    private suspend fun DiaryViewModel.awaitState(
        timeoutMs: Long = 5_000L,
        predicate: (DiaryUiState) -> Boolean,
    ): DiaryUiState = withTimeout(timeoutMs.milliseconds) {
        uiState.first(predicate)
    }

    private data class SeedCatalogFood(
        val id: Long,
        val name: String,
        val brand: String,
        val kcalPer100g: Double,
        val proteinPer100g: Double,
        val carbsPer100g: Double,
        val fatPer100g: Double,
        val defaultServingLabel: String = "100g",
        val defaultServingGrams: Double = 100.0,
    )

    private fun createSeededCatalogDb(foods: List<SeedCatalogFood>): File {
        val dbFile = File(tempFolder.newFolder(), "test_catalog_diary_vm.db")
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
                "INSERT OR REPLACE INTO room_master_table (id, identity_hash) VALUES(42, '62a03fa7535be933c2c1fdf5ecc17ded');",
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
                ) VALUES (?, ?, ?, ?, 1.0, 0);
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
                if (food.defaultServingGrams > 0.0 && !food.defaultServingLabel.equals("100g", ignoreCase = true)) {
                    conn.prepare(insertPortionSql).use { stmt ->
                        stmt.bindLong(1, nextPortionId++)
                        stmt.bindLong(2, food.id)
                        stmt.bindText(3, food.defaultServingLabel)
                        stmt.bindDouble(4, food.defaultServingGrams)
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

    @OptIn(ExperimentalCoroutinesApi::class)
    class MainDispatcherRule : TestWatcher() {
        private val testDispatcher = UnconfinedTestDispatcher()

        override fun starting(description: Description) {
            Dispatchers.setMain(testDispatcher)
        }

        override fun finished(description: Description) {
            Dispatchers.resetMain()
        }
    }
}
