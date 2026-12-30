package com.kcalio.app.ui.catalog

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.room3.useReaderConnection
import androidx.sqlite.SQLiteException
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.kcalio.app.cancelAndJoinScope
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
import com.kcalio.app.domain.model.FoodPortion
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
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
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

    @Before
    fun clearWarmCacheBefore() {
        CatalogViewModel.prewarmDefaultBrowsePayload(null)
    }

    @After
    fun clearWarmCacheAfter() {
        CatalogViewModel.prewarmDefaultBrowsePayload(null)
    }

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
            computeDispatcher = testDispatcher,
        )

        try {
            // Initial empty-query load executes immediately at t = 0
            runCurrent()
            assertEquals(listOf("" to CatalogFilter.ALL), fakeCatalogRepo.searchCalls)

            // Typing "chicken" must NOT trigger search at 199ms, and MUST trigger at 200ms
            vm.updateQuery("chicken")
            runCurrent()
            assertEquals("chicken", vm.uiState.value.query)
            assertEquals("appliedQuery must stay at previous query during debounce", "", vm.uiState.value.appliedQuery)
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
            assertEquals("chicken", vm.uiState.value.appliedQuery)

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

            // Debounced distinctUntilChanged: editing to a new string and back to appliedQuery
            // within the 200ms window must NOT re-trigger searchFoods.
            fakeCatalogRepo.searchCalls.clear()
            vm.updateQuery("tofu")
            runCurrent()
            advanceTimeBy(100)
            runCurrent()
            vm.updateQuery("chicken breast")
            runCurrent()
            advanceTimeBy(250)
            runCurrent()
            assertTrue(
                "Expected distinctUntilChanged to suppress redundant search for unchanged query: ${fakeCatalogRepo.searchCalls}",
                fakeCatalogRepo.searchCalls.isEmpty(),
            )
        } finally {
            vm.cancelAndJoinScope()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun warmedCatalogCache_hydratesInitialUiStateWithoutLoadingFlashAndPrecomputesDisplayRows() = runBlocking {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val catalogFile = createSeededCatalogDb(
            listOf(
                SeedCatalogFood(
                    id = 90000001L,
                    name = "Jollibee Chickenjoy",
                    brand = "Jollibee",
                    kcalPer100g = 268.0,
                    proteinPer100g = 20.5,
                    carbsPer100g = 10.2,
                    fatPer100g = 16.2,
                    portions = listOf(
                        FoodPortion(unitLabel = "piece", gramsPerUnit = 120.0, defaultQuantity = 1.0, sortOrder = 0),
                    ),
                ),
                SeedCatalogFood(101L, "Brown Rice, Cooked", "USDA", 111.0, 2.6, 23.0, 0.9),
            ),
        )
        val catalogDb = CatalogDatabaseHolder.createFileCatalogDatabaseForTest(catalogFile.absolutePath)
        val userDb = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        val foodCatalogRepo = RoomFoodCatalogRepository(catalogDb, userDb)
        val customFoodRepo = RoomCustomFoodRepository(userDb)
        val diaryRepo = RoomDiaryRepository(userDb, catalogDatabase = catalogDb)

        try {
            assertNull(foodCatalogRepo.getCachedDefaultBrowse())
            foodCatalogRepo.warmUpDefaultBrowse()
            val cached = foodCatalogRepo.getCachedDefaultBrowse()
            assertNotNull(cached)
            assertEquals(2, cached!!.size)
            assertEquals(90000001L, cached.first().id)
            CatalogViewModel.prewarmDefaultBrowsePayload(cached)

            val vm = CatalogViewModel(
                savedStateHandle = SavedStateHandle(),
                foodCatalogRepository = foodCatalogRepo,
                customFoodRepository = customFoodRepo,
                diaryRepository = diaryRepo,
            )
            try {
                // Immediately available on frame 1 with isLoading == false and pre-formatted displayRows
                val firstSnapshot = vm.uiState.value
                assertFalse(firstSnapshot.isLoading)
                assertEquals(2, firstSnapshot.displayRows.size)
                assertEquals("322", firstSnapshot.displayRows.first().kcalText)
                assertEquals("kcal · 1 piece", firstSnapshot.displayRows.first().unitText)
                assertEquals(2, firstSnapshot.catalogRows.size)

                // Toggling favorite on row 0 must reuse exact DisplayRow instance for unchanged row 1
                val unchangedBefore = firstSnapshot.displayRows[1]
                vm.toggleFavorite(firstSnapshot.items[0])
                val afterToggle = vm.awaitState { it.items[0].isFavorite }
                assertTrue(
                    "Unchanged display row must preserve object identity for Strong Skipping",
                    afterToggle.displayRows[1] === unchangedBefore,
                )

                // Re-opening Catalog (creating a second CatalogViewModel) after visit 1 ran searchFoods
                // must STILL hit the refreshed warm cache with exact DisplayRow identity reuse (===).
                val secondVm = CatalogViewModel(
                    savedStateHandle = SavedStateHandle(),
                    foodCatalogRepository = foodCatalogRepo,
                    customFoodRepository = customFoodRepo,
                    diaryRepository = diaryRepo,
                )
                try {
                    val secondInitial = secondVm.uiState.value
                    assertFalse(secondInitial.isLoading)
                    assertEquals(2, secondInitial.displayRows.size)
                    assertTrue(
                        "Repeat Catalog open must reuse exact DisplayRow instances from refreshed warm cache",
                        secondInitial.displayRows[0] === afterToggle.displayRows[0] &&
                            secondInitial.displayRows[1] === afterToggle.displayRows[1],
                    )
                    assertTrue(
                        "Repeat Catalog open must keep updated favorite state immediately on frame 1",
                        secondInitial.items[0].isFavorite,
                    )
                } finally {
                    secondVm.cancelAndJoinScope()
                }
            } finally {
                CatalogViewModel.prewarmDefaultBrowsePayload(null)
                vm.cancelAndJoinScope()
            }
        } finally {
            userDb.close()
            catalogDb.close()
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
                portions = listOf(
                    FoodPortion(unitLabel = "bowl", gramsPerUnit = 250.0, defaultQuantity = 1.0, sortOrder = 0),
                ),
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
                portions = listOf(
                    FoodPortion(unitLabel = "bowl", gramsPerUnit = 250.0, defaultQuantity = 1.0, sortOrder = 0),
                ),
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

            vm.logFood(
                item = chickenCatalog,
                quantity = 150.0,
                unit = "g",
                grams = 150.0,
                mealSlot = MealSlot.DINNER,
                notes = "Pan seared",
            )
            vm.logFood(
                item = updatedChili,
                quantity = 200.0,
                unit = "g",
                grams = 200.0,
                mealSlot = MealSlot.DINNER,
                notes = "Bowl",
            )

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
            vm.cancelAndJoinScope()
            userDb.close()
            catalogDb.close()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun selectItem_hydratesFullPortionsAsynchronouslyAndPreservesAcrossFavoriteToggle() = runBlocking {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val catalogFile = createSeededCatalogDb(
            listOf(
                SeedCatalogFood(
                    id = 90000001L,
                    name = "Jollibee Chickenjoy",
                    brand = "Jollibee",
                    kcalPer100g = 268.0,
                    proteinPer100g = 20.5,
                    carbsPer100g = 10.2,
                    fatPer100g = 16.2,
                    portions = listOf(
                        FoodPortion(unitLabel = "piece", gramsPerUnit = 120.0, defaultQuantity = 1.0, sortOrder = 0),
                        FoodPortion(unitLabel = "bucket", gramsPerUnit = 960.0, defaultQuantity = 1.0, sortOrder = 1),
                    ),
                ),
            ),
        )
        val catalogDb = CatalogDatabaseHolder.createFileCatalogDatabaseForTest(catalogFile.absolutePath)
        val userDb = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        val foodCatalogRepo = RoomFoodCatalogRepository(catalogDb, userDb)
        val customFoodRepo = RoomCustomFoodRepository(userDb)
        val diaryRepo = RoomDiaryRepository(userDb, catalogDatabase = catalogDb)

        val vm = CatalogViewModel(
            savedStateHandle = SavedStateHandle(),
            foodCatalogRepository = foodCatalogRepo,
            customFoodRepository = customFoodRepo,
            diaryRepository = diaryRepo,
        )

        try {
            val loaded = vm.awaitState { !it.isLoading && it.items.isNotEmpty() }
            val searchItem = loaded.items.single()
            assertEquals(listOf("piece"), searchItem.portions.map { it.unitLabel })

            vm.selectItem(searchItem)
            val hydrated = vm.awaitState { it.selectedItem?.portions?.size == 2 }
            assertEquals(listOf("piece", "bucket"), hydrated.selectedItem!!.portions.map { it.unitLabel })

            // Favorite toggle refreshes search payload; hydrated portions must NOT be clobbered
            vm.toggleFavorite(hydrated.selectedItem!!)
            val afterFav = vm.awaitState { it.selectedItem?.isFavorite == true }
            assertEquals(listOf("piece", "bucket"), afterFav.selectedItem!!.portions.map { it.unitLabel })
        } finally {
            vm.cancelAndJoinScope()
            userDb.close()
            catalogDb.close()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun updateCustomFood_updatesPortionsOnCurrentlySelectedCustomFoodImmediately() = runBlocking {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val catalogFile = createSeededCatalogDb(emptyList())
        val catalogDb = CatalogDatabaseHolder.createFileCatalogDatabaseForTest(catalogFile.absolutePath)
        val userDb = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        var clockMs = 1_700_000_000_000L
        val nextClock = { ++clockMs }
        val foodCatalogRepo = RoomFoodCatalogRepository(catalogDb, userDb, nowEpochMs = nextClock)
        val customFoodRepo = RoomCustomFoodRepository(userDb, nowEpochMs = nextClock)
        val diaryRepo = RoomDiaryRepository(userDb, nowEpochMs = nextClock, catalogDatabase = catalogDb)

        val vm = CatalogViewModel(
            savedStateHandle = SavedStateHandle(),
            foodCatalogRepository = foodCatalogRepo,
            customFoodRepository = customFoodRepo,
            diaryRepository = diaryRepo,
        )

        try {
            vm.createCustomFood(
                name = "Pork Siomai",
                kcalPer100g = 225.0,
                proteinPer100g = 12.5,
                carbsPer100g = 15.0,
                fatPer100g = 12.5,
                portions = listOf(
                    FoodPortion(unitLabel = "piece", gramsPerUnit = 25.0, defaultQuantity = 4.0, sortOrder = 0),
                    FoodPortion(unitLabel = "pack", gramsPerUnit = 100.0, defaultQuantity = 1.0, sortOrder = 1),
                ),
            )
            val created = vm.awaitState { state ->
                state.items.any { it.sourceType == FoodOriginType.CUSTOM && it.name == "Pork Siomai" }
            }
            val customSearchItem = created.items.first {
                it.sourceType == FoodOriginType.CUSTOM && it.name == "Pork Siomai"
            }

            vm.selectItem(customSearchItem)
            val selectedTwoPortions = vm.awaitState { state ->
                state.selectedItem?.id == customSearchItem.id &&
                    state.selectedItem?.portions?.size == 2
            }
            assertEquals(
                listOf("piece", "pack"),
                selectedTwoPortions.selectedItem!!.portions.map { it.unitLabel },
            )

            // Edit the currently selected CUSTOM food: remove "pack" and update "piece" from 25g -> 30g
            vm.updateCustomFood(
                id = customSearchItem.id,
                name = "Pork Siomai",
                kcalPer100g = 225.0,
                proteinPer100g = 12.5,
                carbsPer100g = 15.0,
                fatPer100g = 12.5,
                portions = listOf(
                    FoodPortion(unitLabel = "piece", gramsPerUnit = 30.0, defaultQuantity = 4.0, sortOrder = 0),
                ),
            )

            val afterEdit = vm.awaitState { state ->
                val sel = state.selectedItem
                sel != null &&
                    sel.sourceType == FoodOriginType.CUSTOM &&
                    sel.id == customSearchItem.id &&
                    sel.portions.size == 1 &&
                    kotlin.math.abs(sel.portions.single().gramsPerUnit - 30.0) < 1e-6
            }
            assertEquals(listOf("piece"), afterEdit.selectedItem!!.portions.map { it.unitLabel })
            assertEquals(30.0, afterEdit.selectedItem!!.portions.single().gramsPerUnit, 1e-6)
        } finally {
            vm.cancelAndJoinScope()
            userDb.close()
            catalogDb.close()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun logFood_nonGramUnitPersistsFoodLogPortions_andGramUnitOmitsPortionRow() = runBlocking {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val catalogFile = createSeededCatalogDb(
            listOf(
                SeedCatalogFood(
                    id = 90000001L,
                    name = "Jollibee Chickenjoy",
                    brand = "Jollibee",
                    kcalPer100g = 268.0,
                    proteinPer100g = 20.5,
                    carbsPer100g = 10.2,
                    fatPer100g = 16.2,
                    portions = listOf(
                        FoodPortion(unitLabel = "piece", gramsPerUnit = 120.0, defaultQuantity = 1.0, sortOrder = 0),
                    ),
                ),
            ),
        )
        val catalogDb = CatalogDatabaseHolder.createFileCatalogDatabaseForTest(catalogFile.absolutePath)
        val userDb = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        var clockMs = 1_700_000_000_000L
        val nextClock = { ++clockMs }
        val foodCatalogRepo = RoomFoodCatalogRepository(catalogDb, userDb, nowEpochMs = nextClock)
        val customFoodRepo = RoomCustomFoodRepository(userDb, nowEpochMs = nextClock)
        val diaryRepo = RoomDiaryRepository(userDb, nowEpochMs = nextClock, catalogDatabase = catalogDb)
        val targetDate = LocalDate.of(2026, 9, 12)

        val vm = CatalogViewModel(
            savedStateHandle = SavedStateHandle(),
            foodCatalogRepository = foodCatalogRepo,
            customFoodRepository = customFoodRepo,
            diaryRepository = diaryRepo,
            targetDateIso = targetDate.toString(),
            initialMealSlotName = MealSlot.LUNCH.name,
        )

        try {
            vm.createCustomFood(
                name = "Homemade Chili",
                kcalPer100g = 140.0,
                proteinPer100g = 12.0,
                carbsPer100g = 14.0,
                fatPer100g = 4.0,
                portions = listOf(
                    FoodPortion(unitLabel = "bowl", gramsPerUnit = 250.0, defaultQuantity = 1.0, sortOrder = 0),
                ),
            )
            val ready = vm.awaitState { !it.isLoading && it.items.size == 2 }
            val catalogItem = ready.items.first { it.sourceType == FoodOriginType.CATALOG }
            val customItem = ready.items.first { it.sourceType == FoodOriginType.CUSTOM }

            vm.logFood(
                item = catalogItem,
                quantity = 2.0,
                unit = "piece",
                grams = 240.0,
                mealSlot = MealSlot.LUNCH,
            )
            vm.logFood(
                item = customItem,
                quantity = 1.5,
                unit = "bowl",
                grams = 375.0,
                mealSlot = MealSlot.DINNER,
            )
            vm.logFood(
                item = catalogItem,
                quantity = 150.0,
                unit = "g",
                grams = 150.0,
                mealSlot = MealSlot.SNACKS,
            )

            val logs = withTimeout(5_000.milliseconds) {
                diaryRepo.observeLogsForDate(targetDate.toString()).first { it.size == 3 }
            }
            val lunchLog = logs.first { it.mealSlot == MealSlot.LUNCH }
            assertEquals(240.0, lunchLog.grams, 1e-6)
            assertEquals(2.0, lunchLog.portionQuantity!!, 1e-6)
            assertEquals("piece", lunchLog.portionUnit)

            val dinnerLog = logs.first { it.mealSlot == MealSlot.DINNER }
            assertEquals(375.0, dinnerLog.grams, 1e-6)
            assertEquals(1.5, dinnerLog.portionQuantity!!, 1e-6)
            assertEquals("bowl", dinnerLog.portionUnit)

            val snackLog = logs.first { it.mealSlot == MealSlot.SNACKS }
            assertEquals(150.0, snackLog.grams, 1e-6)
            assertNull(snackLog.portionQuantity)
            assertNull(snackLog.portionUnit)

            assertEquals(2L, userDb.querySingleLong("SELECT COUNT(*) FROM food_log_portions"))
        } finally {
            vm.cancelAndJoinScope()
            userDb.close()
            catalogDb.close()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun snackbarConsumption_selectionClearingOnDelete_savedStateRecreation_andRepoFailures() = runTest {
        val testDispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(testDispatcher)
        val customItem = UnifiedFoodItem(
            sourceType = FoodOriginType.CUSTOM,
            id = 42L,
            name = "Oat Muffin",
            kcalPer100g = 280.0,
            proteinPer100g = 8.0,
            carbsPer100g = 42.0,
            fatPer100g = 9.0,
        )
        val customDomain = CustomFoodItem(
            id = 42L,
            name = "Oat Muffin",
            kcalPer100g = 280.0,
            proteinPer100g = 8.0,
            carbsPer100g = 42.0,
            fatPer100g = 9.0,
        )
        val customFlow = MutableStateFlow(listOf(customDomain))
        var shouldFail = false
        val failingCatalogRepo = object : FoodCatalogRepository {
            override fun observeCatalogFavoriteIds(): Flow<Set<Long>> = MutableStateFlow(emptySet())
            override suspend fun searchFoods(query: String, filter: CatalogFilter, limit: Int): List<UnifiedFoodItem> =
                if (customFlow.value.isEmpty()) emptyList() else listOf(customItem)
            override suspend fun setCatalogFavorite(catalogFoodId: Long, isFavorite: Boolean) {
                if (shouldFail) throw IllegalStateException("fav failed")
            }
            override suspend fun setCustomFoodFavorite(customFoodId: Long, isFavorite: Boolean) {
                if (shouldFail) throw IllegalStateException("custom fav failed")
            }
            override suspend fun getCatalogFoodById(catalogFoodId: Long): CatalogFoodItem? = null
            override suspend fun getPortionsForFood(sourceType: FoodOriginType, foodId: Long): List<FoodPortion> =
                emptyList()
        }
        val failingCustomRepo = object : CustomFoodRepository {
            override fun observeActiveCustomFoods(): Flow<List<CustomFoodItem>> = customFlow
            override suspend fun searchCustomFoods(query: String): List<CustomFoodItem> = customFlow.value
            override suspend fun getActiveCustomFoodById(id: Long): CustomFoodItem? =
                customFlow.value.firstOrNull { it.id == id }
            override suspend fun createCustomFood(
                name: String,
                brand: String,
                kcalPer100g: Double,
                proteinPer100g: Double,
                carbsPer100g: Double,
                fatPer100g: Double,
                portions: List<FoodPortion>,
                isFavorite: Boolean,
            ): Long {
                if (shouldFail) throw IllegalStateException("create failed")
                return 42L
            }
            override suspend fun updateCustomFood(
                id: Long,
                name: String,
                brand: String,
                kcalPer100g: Double,
                proteinPer100g: Double,
                carbsPer100g: Double,
                fatPer100g: Double,
                portions: List<FoodPortion>,
            ) {
                if (shouldFail) throw IllegalStateException("update failed")
            }
            override suspend fun setFavorite(id: Long, isFavorite: Boolean) = Unit
            override suspend fun softDeleteCustomFood(id: Long) {
                if (shouldFail) throw IllegalStateException("soft delete failed")
                customFlow.value = emptyList()
            }
            override suspend fun hardDeleteCustomFood(id: Long) {
                if (shouldFail) throw IllegalStateException("hard delete failed")
                customFlow.value = emptyList()
            }
        }
        val failingDiaryRepo = object : DiaryRepository by FakeDiaryRepository() {
            override suspend fun logCustomFood(
                date: LocalDate,
                mealSlot: MealSlot,
                customFoodId: Long,
                grams: Double,
                notes: String,
                portionQuantity: Double?,
                portionUnit: String?,
            ): Long {
                if (shouldFail) throw IllegalStateException("log failed")
                return 99L
            }
        }

        val savedState = SavedStateHandle()
        val vm = CatalogViewModel(
            savedStateHandle = savedState,
            foodCatalogRepository = failingCatalogRepo,
            customFoodRepository = failingCustomRepo,
            diaryRepository = failingDiaryRepo,
            todayProvider = { LocalDate.of(2026, 10, 15) },
            computeDispatcher = testDispatcher,
        )
        var recreatedVm: CatalogViewModel? = null
        try {
            runCurrent()
            // 1. selectItem + selectItem(null)
            vm.selectItem(customItem)
            runCurrent()
            assertEquals(42L, vm.uiState.value.selectedItem?.id)
            vm.selectItem(null)
            runCurrent()
            assertNull(vm.uiState.value.selectedItem)

            // 2. Repository failure paths emit snackbar errors and consumeSnackbarEvent clears them
            shouldFail = true
            vm.toggleFavorite(customItem)
            runCurrent()
            val favErr = vm.uiState.value.snackbarEvent!!
            assertEquals("custom fav failed", favErr.message)
            vm.consumeSnackbarEvent(favErr.id + 999L)
            runCurrent()
            assertNotNull(vm.uiState.value.snackbarEvent)
            vm.consumeSnackbarEvent(favErr.id)
            runCurrent()
            assertNull(vm.uiState.value.snackbarEvent)

            vm.logFood(
                item = customItem,
                quantity = 2.0,
                unit = "pieces",
                grams = 120.0,
                mealSlot = MealSlot.LUNCH,
                notes = "with butter",
            )
            runCurrent()
            assertEquals("log failed", vm.uiState.value.snackbarEvent?.message)

            vm.createCustomFood(
                name = "Bad",
                kcalPer100g = 100.0,
                proteinPer100g = 5.0,
                carbsPer100g = 10.0,
                fatPer100g = 2.0,
            )
            runCurrent()
            assertEquals("create failed", vm.uiState.value.snackbarEvent?.message)

            vm.updateCustomFood(
                id = 42L,
                name = "Bad",
                kcalPer100g = 100.0,
                proteinPer100g = 5.0,
                carbsPer100g = 10.0,
                fatPer100g = 2.0,
            )
            runCurrent()
            assertEquals("update failed", vm.uiState.value.snackbarEvent?.message)

            vm.softDeleteCustomFood(42L)
            runCurrent()
            assertEquals("soft delete failed", vm.uiState.value.snackbarEvent?.message)

            vm.hardDeleteCustomFood(42L)
            runCurrent()
            assertEquals("hard delete failed", vm.uiState.value.snackbarEvent?.message)

            // 3. Delete while selected clears selectedItem
            shouldFail = false
            vm.selectItem(customItem)
            runCurrent()
            assertEquals(42L, vm.uiState.value.selectedItem?.id)
            vm.softDeleteCustomFood(42L)
            runCurrent()
            assertNull(vm.uiState.value.selectedItem)
            assertEquals("Custom food archived", vm.uiState.value.snackbarEvent?.message)

            // 4. SavedStateHandle recreation restores query and filter
            vm.updateQuery("muffin")
            vm.selectFilter(CatalogFilter.FAVORITES)
            advanceTimeBy(200)
            runCurrent()

            recreatedVm = CatalogViewModel(
                savedStateHandle = savedState,
                foodCatalogRepository = failingCatalogRepo,
                customFoodRepository = failingCustomRepo,
                diaryRepository = failingDiaryRepo,
                todayProvider = { LocalDate.of(2026, 10, 15) },
                computeDispatcher = testDispatcher,
            )
            runCurrent()
            assertEquals("muffin", recreatedVm.uiState.value.query)
            assertEquals("muffin", recreatedVm.uiState.value.appliedQuery)
            assertEquals(CatalogFilter.FAVORITES, recreatedVm.uiState.value.selectedFilter)
        } finally {
            recreatedVm?.cancelAndJoinScope()
            vm.cancelAndJoinScope()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun searchFoods_sqliteExceptionEmitsEmptyAndKeepsSearchFlowAlive() = runTest {
        val testDispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(testDispatcher)
        val chickenItem = UnifiedFoodItem(
            sourceType = FoodOriginType.CATALOG,
            id = 101L,
            name = "Chicken Breast",
            kcalPer100g = 165.0,
            proteinPer100g = 31.0,
            carbsPer100g = 0.0,
            fatPer100g = 3.6,
        )
        val resilientCatalogRepo = object : FoodCatalogRepository {
            override fun observeCatalogFavoriteIds(): Flow<Set<Long>> = MutableStateFlow(emptySet())
            override suspend fun searchFoods(query: String, filter: CatalogFilter, limit: Int): List<UnifiedFoodItem> {
                if (query == "boom") {
                    throw SQLiteException("fts5 syntax error")
                }
                return if (query == "chicken") listOf(chickenItem) else emptyList()
            }

            override suspend fun setCatalogFavorite(catalogFoodId: Long, isFavorite: Boolean) = Unit
            override suspend fun setCustomFoodFavorite(customFoodId: Long, isFavorite: Boolean) = Unit
            override suspend fun getCatalogFoodById(catalogFoodId: Long): CatalogFoodItem? = null
        }

        val vm = CatalogViewModel(
            savedStateHandle = SavedStateHandle(),
            foodCatalogRepository = resilientCatalogRepo,
            customFoodRepository = FakeCustomFoodRepository(),
            diaryRepository = FakeDiaryRepository(),
            todayProvider = { LocalDate.of(2026, 10, 15) },
            computeDispatcher = testDispatcher,
        )
        try {
            runCurrent()
            vm.updateQuery("boom")
            advanceTimeBy(200)
            runCurrent()
            assertFalse(vm.uiState.value.isLoading)
            assertTrue(vm.uiState.value.items.isEmpty())

            // Flow must remain alive for subsequent searches after SQLiteException
            vm.updateQuery("chicken")
            advanceTimeBy(200)
            runCurrent()
            assertEquals(listOf(101L), vm.uiState.value.items.map { it.id })
        } finally {
            vm.cancelAndJoinScope()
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

        override suspend fun getPortionsForFood(sourceType: FoodOriginType, foodId: Long): List<FoodPortion> = emptyList()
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
            portions: List<FoodPortion>,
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
            portions: List<FoodPortion>,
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
            portionQuantity: Double?,
            portionUnit: String?,
        ): Long = 1L

        override suspend fun logCustomFood(
            date: LocalDate,
            mealSlot: MealSlot,
            customFoodId: Long,
            grams: Double,
            notes: String,
            portionQuantity: Double?,
            portionUnit: String?,
        ): Long = 1L

        override suspend fun logCatalogFood(
            date: LocalDate,
            mealSlot: MealSlot,
            catalogFoodId: Long,
            grams: Double,
            notes: String,
            catalogFoodOverride: CatalogFoodItem?,
            portionQuantity: Double?,
            portionUnit: String?,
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
        val portions: List<FoodPortion> = emptyList(),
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
}
