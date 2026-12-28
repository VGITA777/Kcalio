package com.kcalio.app.ui.catalog

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.room3.useReaderConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.kcalio.app.data.local.catalog.CatalogDatabaseHolder
import com.kcalio.app.data.local.user.UserDatabase
import com.kcalio.app.data.local.user.UserDatabaseHolder
import com.kcalio.app.data.repository.CustomFoodRepository
import com.kcalio.app.data.repository.DiaryRepository
import com.kcalio.app.data.repository.FoodCatalogRepository
import com.kcalio.app.data.repository.RoomCustomFoodRepository
import com.kcalio.app.data.repository.RoomDiaryRepository
import com.kcalio.app.data.repository.RoomFoodCatalogRepository
import com.kcalio.app.domain.model.AiSource
import com.kcalio.app.domain.model.CatalogFilter
import com.kcalio.app.domain.model.CatalogFoodItem
import com.kcalio.app.domain.model.CustomFoodItem
import com.kcalio.app.domain.model.DailyNutritionSummary
import com.kcalio.app.domain.model.FoodLogEntry
import com.kcalio.app.domain.model.FoodOriginType
import com.kcalio.app.domain.model.MealSlot
import com.kcalio.app.domain.model.UnifiedFoodItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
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
import java.io.File
import java.time.LocalDate
import kotlin.time.Duration.Companion.milliseconds

@OptIn(ExperimentalCoroutinesApi::class)
class CatalogViewModelTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun searchDebounce_waits200msCoalescesRapidEdits_andFilterSwitchRunsImmediately() = runTest {
        val testDispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(testDispatcher)
        val fakeCatalogRepo = RecordingFakeFoodCatalogRepository()
        val fakeCustomRepo = FakeCustomFoodRepository()
        val fakeDiaryRepo = FakeDiaryRepository()

        val vm = CatalogViewModel(
            savedStateHandle = SavedStateHandle(),
            foodCatalogRepository = fakeCatalogRepo,
            customFoodRepository = fakeCustomRepo,
            diaryRepository = fakeDiaryRepo,
            todayProvider = { LocalDate.of(2026, 10, 15) },
        )

        try {
            // Initial empty-query load executes immediately at t = 0
            runCurrent()
            assertEquals(listOf("" to CatalogFilter.ALL), fakeCatalogRepo.searchCalls)

            // Typing "chicken" must NOT trigger search at 199ms, and MUST trigger at 200ms
            vm.updateQuery("chicken")
            runCurrent()
            assertEquals("chicken", vm.uiState.value.query)
            assertEquals(1, fakeCatalogRepo.searchCalls.size)

            advanceTimeBy(199)
            runCurrent()
            assertEquals(
                "Search must not fire at 199 ms",
                listOf("" to CatalogFilter.ALL),
                fakeCatalogRepo.searchCalls,
            )

            advanceTimeBy(1)
            runCurrent()
            assertEquals(
                "Search must fire at 200 ms",
                listOf("" to CatalogFilter.ALL, "chicken" to CatalogFilter.ALL),
                fakeCatalogRepo.searchCalls,
            )

            // Rapid consecutive edits ("ch" -> "chic" -> "chicken") coalesce to a single search at 200ms
            fakeCatalogRepo.searchCalls.clear()
            vm.updateQuery("ch")
            runCurrent()
            advanceTimeBy(100)
            runCurrent()
            vm.updateQuery("chic")
            runCurrent()
            advanceTimeBy(100)
            runCurrent()
            vm.updateQuery("chicken")
            runCurrent()

            // Wait: current debounced query was already "chicken", so let's end on "chicken breast"
            // to ensure distinctUntilChanged emits and verify intermediate edits never ran!
            vm.updateQuery("chicken breast")
            runCurrent()
            advanceTimeBy(199)
            runCurrent()
            assertTrue(
                "Intermediate rapid edits must not trigger search before 200 ms: ${fakeCatalogRepo.searchCalls}",
                fakeCatalogRepo.searchCalls.isEmpty(),
            )

            advanceTimeBy(1)
            runCurrent()
            assertEquals(
                listOf("chicken breast" to CatalogFilter.ALL),
                fakeCatalogRepo.searchCalls,
            )

            // Filter switching (ALL -> RECENTS -> FAVORITES) executes immediately without 200ms debounce
            fakeCatalogRepo.searchCalls.clear()
            vm.selectFilter(CatalogFilter.RECENTS)
            runCurrent()
            assertEquals(CatalogFilter.RECENTS, vm.uiState.value.selectedFilter)
            assertEquals(
                listOf("chicken breast" to CatalogFilter.RECENTS),
                fakeCatalogRepo.searchCalls,
            )

            vm.selectFilter(CatalogFilter.FAVORITES)
            runCurrent()
            assertEquals(CatalogFilter.FAVORITES, vm.uiState.value.selectedFilter)
            assertEquals(
                listOf(
                    "chicken breast" to CatalogFilter.RECENTS,
                    "chicken breast" to CatalogFilter.FAVORITES,
                ),
                fakeCatalogRepo.searchCalls,
            )
        } finally {
            vm.viewModelScope.cancel()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun filtersFavoritesLoggingToTargetDateAndCustomFoodCrud_persistAndRefreshUiState() = runBlocking {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val catalogFile = createSeededCatalogDb(
            listOf(
                SeedCatalogFood(101L, "Chicken Breast, Raw", "USDA", 120.0, 22.5, 0.0, 2.6),
                SeedCatalogFood(102L, "Brown Rice, Cooked", "USDA", 111.0, 2.6, 23.0, 0.9),
            )
        )
        val catalogDb = CatalogDatabaseHolder.createFileCatalogDatabaseForTest(catalogFile.absolutePath)
        val userDb = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        var clockMs = 1_700_000_000_000L
        val nextClock = { ++clockMs }
        val foodCatalogRepo = RoomFoodCatalogRepository(catalogDb, userDb, nowEpochMs = nextClock)
        val customFoodRepo = RoomCustomFoodRepository(userDb, nowEpochMs = nextClock)
        val diaryRepo = RoomDiaryRepository(userDb, nowEpochMs = nextClock, catalogDatabase = catalogDb)

        val targetDate = LocalDate.of(2026, 8, 5)
        val today = LocalDate.of(2026, 10, 15)

        val vm = CatalogViewModel(
            savedStateHandle = SavedStateHandle(),
            foodCatalogRepository = foodCatalogRepo,
            customFoodRepository = customFoodRepo,
            diaryRepository = diaryRepo,
            targetDateIso = targetDate.toString(),
            initialMealSlotName = MealSlot.DINNER.name,
            todayProvider = { today },
        )

        try {
            val initial = vm.awaitState { !it.isLoading }
            assertEquals(targetDate, initial.targetDate)
            assertEquals("2026-08-05", initial.targetDateIso)
            assertEquals(MealSlot.DINNER, initial.defaultMealSlot)
            assertEquals(2, initial.items.size)

            // 1. Custom Food CRUD refreshes uiState.items immediately
            vm.createCustomFood(
                name = "Homemade Chili",
                brand = "Kitchen",
                kcalPer100g = 140.0,
                proteinPer100g = 12.0,
                carbsPer100g = 14.0,
                fatPer100g = 4.0,
                defaultServingLabel = "1 bowl",
                defaultServingGrams = 250.0,
                isFavorite = false,
            )
            val afterCreate = vm.awaitState { state ->
                state.items.any { it.sourceType == FoodOriginType.CUSTOM && it.name == "Homemade Chili" } &&
                    state.customFoods.any { it.name == "Homemade Chili" }
            }
            val chiliItem = afterCreate.items.first {
                it.sourceType == FoodOriginType.CUSTOM && it.name == "Homemade Chili"
            }

            vm.updateCustomFood(
                id = chiliItem.id,
                name = "Turkey Chili",
                brand = "Kitchen",
                kcalPer100g = 125.0,
                proteinPer100g = 15.0,
                carbsPer100g = 12.0,
                fatPer100g = 2.5,
                defaultServingLabel = "1 bowl",
                defaultServingGrams = 250.0,
            )
            val afterUpdate = vm.awaitState { state ->
                state.items.any { it.sourceType == FoodOriginType.CUSTOM && it.id == chiliItem.id && it.name == "Turkey Chili" } &&
                    state.customFoods.any { it.id == chiliItem.id && it.name == "Turkey Chili" && it.kcalPer100g == 125.0 }
            }
            val updatedChili = afterUpdate.items.first {
                it.sourceType == FoodOriginType.CUSTOM && it.id == chiliItem.id
            }
            assertEquals(125.0, updatedChili.kcalPer100g, 1e-6)

            // 2. Favorite toggling on both CATALOG and CUSTOM items
            val chickenCatalog = afterUpdate.items.first {
                it.sourceType == FoodOriginType.CATALOG && it.id == 101L
            }
            vm.toggleFavorite(chickenCatalog)
            vm.toggleFavorite(updatedChili)

            val afterFavToggle = vm.awaitState { state ->
                val catFav = state.items.firstOrNull { it.sourceType == FoodOriginType.CATALOG && it.id == 101L }?.isFavorite == true
                val custItemFav = state.items.firstOrNull { it.sourceType == FoodOriginType.CUSTOM && it.id == chiliItem.id }?.isFavorite == true
                val custListFav = state.customFoods.firstOrNull { it.id == chiliItem.id }?.isFavorite == true
                catFav && custItemFav && custListFav
            }
            assertTrue(afterFavToggle.items.first { it.sourceType == FoodOriginType.CATALOG && it.id == 101L }.isFavorite)

            // Filter -> FAVORITES shows both catalog and custom favorites
            vm.selectFilter(CatalogFilter.FAVORITES)
            val favoritesState = vm.awaitState {
                it.selectedFilter == CatalogFilter.FAVORITES && it.items.size == 2
            }
            assertEquals(
                setOf(FoodOriginType.CATALOG to 101L, FoodOriginType.CUSTOM to chiliItem.id),
                favoritesState.items.map { it.sourceType to it.id }.toSet(),
            )

            // 3. Logging both CATALOG and CUSTOM onto targetDateIso ("2026-08-05") and DINNER
            vm.selectFilter(CatalogFilter.ALL)
            vm.awaitState { it.selectedFilter == CatalogFilter.ALL }

            vm.logFood(item = chickenCatalog, mealSlot = MealSlot.DINNER, grams = 150.0, notes = "Pan seared")
            vm.logFood(item = updatedChili, mealSlot = MealSlot.DINNER, grams = 200.0, notes = "Bowl")

            val targetDateLogs = withTimeout(5_000.milliseconds) {
                diaryRepo.observeLogsForDate("2026-08-05").first { it.size == 2 }
            }
            // Must NOT log onto today's date ("2026-10-15")
            assertTrue(diaryRepo.observeLogsForDate(today.toString()).first().isEmpty())

            val loggedCatalog = targetDateLogs.first { it.aiSource == AiSource.CATALOG }
            assertEquals("2026-08-05", loggedCatalog.dateIso)
            assertEquals(MealSlot.DINNER, loggedCatalog.mealSlot)
            assertEquals(101L, loggedCatalog.catalogFoodId)
            assertNull(loggedCatalog.customFoodId)
            assertEquals(180.0, loggedCatalog.kcal, 1e-6)
            assertEquals("Pan seared", loggedCatalog.notes)

            val loggedCustom = targetDateLogs.first { it.customFoodId != null }
            assertEquals("2026-08-05", loggedCustom.dateIso)
            assertEquals(MealSlot.DINNER, loggedCustom.mealSlot)
            assertEquals(AiSource.MANUAL, loggedCustom.aiSource)
            assertEquals(chiliItem.id, loggedCustom.customFoodId)
            assertNull(loggedCustom.catalogFoodId)
            assertEquals(250.0, loggedCustom.kcal, 1e-6)

            assertEquals(1L, userDb.querySingleLong("SELECT COUNT(*) FROM food_log_catalog_sources"))
            assertEquals(1L, userDb.querySingleLong("SELECT COUNT(*) FROM food_log_custom_sources"))

            // Filter -> RECENTS immediately includes both logged items
            vm.selectFilter(CatalogFilter.RECENTS)
            val recentsState = vm.awaitState {
                it.selectedFilter == CatalogFilter.RECENTS && it.items.size == 2
            }
            assertEquals(
                setOf(FoodOriginType.CATALOG to 101L, FoodOriginType.CUSTOM to chiliItem.id),
                recentsState.items.map { it.sourceType to it.id }.toSet(),
            )

            // 4. softDeleteCustomFood and hardDeleteCustomFood refresh uiState.items and customFoods immediately
            vm.selectFilter(CatalogFilter.ALL)
            vm.awaitState { state ->
                state.selectedFilter == CatalogFilter.ALL &&
                    state.items.any { it.sourceType == FoodOriginType.CUSTOM && it.id == chiliItem.id }
            }

            vm.softDeleteCustomFood(chiliItem.id)
            val afterSoftDelete = vm.awaitState { state ->
                state.items.none { it.sourceType == FoodOriginType.CUSTOM && it.id == chiliItem.id } &&
                    state.customFoods.none { it.id == chiliItem.id }
            }
            assertFalse(afterSoftDelete.customFoods.any { it.id == chiliItem.id })

            vm.createCustomFood(
                name = "Temp Protein Bar",
                kcalPer100g = 350.0,
                proteinPer100g = 25.0,
                carbsPer100g = 30.0,
                fatPer100g = 12.0,
            )
            val withTempBar = vm.awaitState { state ->
                state.items.any { it.sourceType == FoodOriginType.CUSTOM && it.name == "Temp Protein Bar" } &&
                    state.customFoods.any { it.name == "Temp Protein Bar" }
            }
            val tempBarId = withTempBar.items.first {
                it.sourceType == FoodOriginType.CUSTOM && it.name == "Temp Protein Bar"
            }.id

            vm.hardDeleteCustomFood(tempBarId)
            val afterHardDelete = vm.awaitState { state ->
                state.items.none { it.sourceType == FoodOriginType.CUSTOM && it.id == tempBarId } &&
                    state.customFoods.none { it.id == tempBarId }
            }
            assertFalse(afterHardDelete.customFoods.any { it.id == tempBarId })
            assertEquals(
                0L,
                userDb.querySingleLong("SELECT COUNT(*) FROM custom_foods WHERE id = $tempBarId"),
            )
        } finally {
            vm.viewModelScope.cancel()
            userDb.close()
            catalogDb.close()
            Dispatchers.resetMain()
        }
    }

    private suspend fun CatalogViewModel.awaitState(
        timeoutMs: Long = 5_000L,
        predicate: (CatalogUiState) -> Boolean,
    ): CatalogUiState = withTimeout(timeoutMs.milliseconds) {
        uiState.first(predicate)
    }

    private class RecordingFakeFoodCatalogRepository : FoodCatalogRepository {
        val searchCalls = mutableListOf<Pair<String, CatalogFilter>>()
        private val favIds = MutableStateFlow<Set<Long>>(emptySet())

        override fun observeCatalogFavoriteIds(): Flow<Set<Long>> = favIds

        override suspend fun searchFoods(
            query: String,
            filter: CatalogFilter,
            limit: Int,
        ): List<UnifiedFoodItem> {
            searchCalls.add(query to filter)
            return listOf(
                UnifiedFoodItem(
                    sourceType = FoodOriginType.CATALOG,
                    id = 1L,
                    name = "Chicken Breast ($query / $filter)",
                    kcalPer100g = 165.0,
                    proteinPer100g = 31.0,
                    carbsPer100g = 0.0,
                    fatPer100g = 3.6,
                )
            )
        }

        override suspend fun setCatalogFavorite(catalogFoodId: Long, isFavorite: Boolean) {
            favIds.value = if (isFavorite) favIds.value + catalogFoodId else favIds.value - catalogFoodId
        }

        override suspend fun setCustomFoodFavorite(customFoodId: Long, isFavorite: Boolean) = Unit

        override suspend fun getCatalogFoodById(catalogFoodId: Long): CatalogFoodItem? = null
    }

    private class FakeCustomFoodRepository : CustomFoodRepository {
        private val items = MutableStateFlow<List<CustomFoodItem>>(emptyList())

        override fun observeActiveCustomFoods(): Flow<List<CustomFoodItem>> = items
        override suspend fun searchCustomFoods(query: String): List<CustomFoodItem> = items.value
        override suspend fun getActiveCustomFoodById(id: Long): CustomFoodItem? =
            items.value.firstOrNull { it.id == id }

        override suspend fun createCustomFood(
            name: String,
            brand: String,
            kcalPer100g: Double,
            proteinPer100g: Double,
            carbsPer100g: Double,
            fatPer100g: Double,
            defaultServingLabel: String,
            defaultServingGrams: Double,
            isFavorite: Boolean,
        ): Long = 1L

        override suspend fun updateCustomFood(
            id: Long,
            name: String,
            brand: String,
            kcalPer100g: Double,
            proteinPer100g: Double,
            carbsPer100g: Double,
            fatPer100g: Double,
            defaultServingLabel: String,
            defaultServingGrams: Double,
        ) = Unit

        override suspend fun setFavorite(id: Long, isFavorite: Boolean) = Unit
        override suspend fun softDeleteCustomFood(id: Long) = Unit
        override suspend fun hardDeleteCustomFood(id: Long) = Unit
    }

    private class FakeDiaryRepository : DiaryRepository {
        override fun observeLogsForDate(dateIso: String): Flow<List<FoodLogEntry>> =
            MutableStateFlow(emptyList())

        override fun observeDailySummary(dateIso: String): Flow<DailyNutritionSummary> =
            MutableStateFlow(DailyNutritionSummary(dateIso))

        override suspend fun logQuickAdd(
            date: LocalDate,
            mealSlot: MealSlot,
            foodName: String,
            kcal: Double,
            proteinG: Double,
            carbsG: Double,
            fatG: Double,
            grams: Double,
            notes: String,
        ): Long = 1L

        override suspend fun logCustomFood(
            date: LocalDate,
            mealSlot: MealSlot,
            customFoodId: Long,
            grams: Double,
            notes: String,
        ): Long = 1L

        override suspend fun logCatalogFood(
            date: LocalDate,
            mealSlot: MealSlot,
            catalogFoodId: Long,
            grams: Double,
            notes: String,
            catalogFoodOverride: CatalogFoodItem?,
        ): Long = 1L

        override suspend fun copyYesterdayLogs(targetDate: LocalDate): Int = 0
        override suspend fun softDeleteLog(logId: Long) = Unit
        override suspend fun undoSoftDeleteLog(logId: Long) = Unit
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
        val dbFile = File(tempFolder.newFolder(), "test_catalog_vm.db")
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
                    stmt.bindText(8, food.defaultServingLabel)
                    stmt.bindDouble(9, food.defaultServingGrams)
                    stmt.step()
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
}
