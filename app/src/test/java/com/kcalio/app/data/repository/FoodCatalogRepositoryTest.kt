package com.kcalio.app.data.repository

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.kcalio.app.data.local.SeedCatalogFood
import com.kcalio.app.data.local.TestCatalogAndUserDbFixtures
import com.kcalio.app.data.local.catalog.CatalogDatabaseHolder
import com.kcalio.app.data.local.execRawSql
import com.kcalio.app.data.local.user.UserDatabaseHolder
import com.kcalio.app.domain.model.CatalogFilter
import com.kcalio.app.domain.model.CatalogFoodItem
import com.kcalio.app.domain.model.FoodOriginType
import com.kcalio.app.domain.model.FoodPortion
import com.kcalio.app.domain.model.MealSlot
import com.kcalio.app.domain.model.UnifiedFoodItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.time.Duration.Companion.seconds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.LocalDate

class FoodCatalogRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun allFilter_searchesCatalogAndActiveCustomFoods_andExcludesSoftDeletedCustomFoods() = runBlocking {
        val catalogFile = createSeededCatalogDb(
            listOf(
                SeedCatalogFood(101L, "Chicken Breast, Raw", "USDA", 120.0, 22.5, 0.0, 2.6),
                SeedCatalogFood(102L, "Chicken Thigh, Roasted", "USDA", 209.0, 26.0, 0.0, 10.9),
                SeedCatalogFood(103L, "Atlantic Salmon", "USDA", 208.0, 20.0, 0.0, 13.0),
            )
        )
        val catalogDb = CatalogDatabaseHolder.createFileCatalogDatabaseForTest(catalogFile.absolutePath)
        val userDb = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        var clockMs = 1_700_000_000_000L
        val customRepo = RoomCustomFoodRepository(userDb, nowEpochMs = { ++clockMs })
        val repo = RoomFoodCatalogRepository(catalogDb, userDb, nowEpochMs = { ++clockMs })

        try {
            val activeCustomId = customRepo.createCustomFood(
                name = "Chicken Salad Bowl",
                brand = "Kitchen",
                kcalPer100g = 145.0,
                proteinPer100g = 14.0,
                carbsPer100g = 8.0,
                fatPer100g = 6.0,
                isFavorite = false,
            )
            val favCustomId = customRepo.createCustomFood(
                name = "Spicy Chicken Wrap",
                brand = "Kitchen",
                kcalPer100g = 210.0,
                proteinPer100g = 15.0,
                carbsPer100g = 20.0,
                fatPer100g = 7.0,
                isFavorite = true,
            )
            val deletedCustomId = customRepo.createCustomFood(
                name = "Deleted Chicken Soup",
                brand = "Kitchen",
                kcalPer100g = 80.0,
                proteinPer100g = 6.0,
                carbsPer100g = 9.0,
                fatPer100g = 2.0,
            )
            customRepo.softDeleteCustomFood(deletedCustomId)

            val results = repo.searchFoods(query = "chicken", filter = CatalogFilter.ALL, limit = 60)
            val resultKeys = results.map { it.sourceType to it.id }.toSet()

            assertEquals(
                setOf(
                    FoodOriginType.CUSTOM to favCustomId,
                    FoodOriginType.CUSTOM to activeCustomId,
                    FoodOriginType.CATALOG to 101L,
                    FoodOriginType.CATALOG to 102L,
                ),
                resultKeys,
            )
            // Soft-deleted custom food & non-matching catalog food must be excluded
            assertFalse((FoodOriginType.CUSTOM to deletedCustomId) in resultKeys)
            assertFalse((FoodOriginType.CATALOG to 103L) in resultKeys)
            // Favorite ranks first
            assertTrue(results.first().isFavorite)
            assertEquals(favCustomId, results.first().id)

            // Blank query browses active custom + catalog foods up to limit
            val browse = repo.searchFoods(query = "   ", filter = CatalogFilter.ALL, limit = 10)
            assertEquals(5, browse.size)
            assertTrue(browse.none { it.sourceType == FoodOriginType.CUSTOM && it.id == deletedCustomId })

            // CUSTOM filter returns only active custom foods, ranking favorites first and filtering by query
            val allCustom = repo.searchFoods(query = "", filter = CatalogFilter.CUSTOM, limit = 60)
            assertEquals(
                listOf(FoodOriginType.CUSTOM to favCustomId, FoodOriginType.CUSTOM to activeCustomId),
                allCustom.map { it.sourceType to it.id },
            )
            val filteredCustom = repo.searchFoods(query = "salad", filter = CatalogFilter.CUSTOM, limit = 60)
            assertEquals(
                listOf(FoodOriginType.CUSTOM to activeCustomId),
                filteredCustom.map { it.sourceType to it.id },
            )
        } finally {
            userDb.close()
            catalogDb.close()
        }
    }

    @Test
    fun favoritesFilter_mergesCatalogAndCustomFavorites_reactsToUpdates_andExcludesSoftDeleted() = runBlocking {
        val catalogFile = createSeededCatalogDb(
            listOf(
                SeedCatalogFood(201L, "Greek Yogurt", "USDA", 59.0, 10.0, 3.6, 0.4),
                SeedCatalogFood(202L, "Crème Brûlée", "Bistro", 290.0, 4.5, 26.0, 18.5),
                SeedCatalogFood(203L, "Rolled Oats", "USDA", 389.0, 16.9, 66.3, 6.9),
            )
        )
        val catalogDb = CatalogDatabaseHolder.createFileCatalogDatabaseForTest(catalogFile.absolutePath)
        val userDb = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        var clockMs = 1_700_000_000_000L
        val customRepo = RoomCustomFoodRepository(userDb, nowEpochMs = { ++clockMs })
        val repo = RoomFoodCatalogRepository(catalogDb, userDb, nowEpochMs = { ++clockMs })

        try {
            assertEquals(emptySet<Long>(), repo.observeCatalogFavoriteIds().first())

            val customFavId = customRepo.createCustomFood(
                name = "Almond Protein Smoothie",
                brand = "Home",
                kcalPer100g = 110.0,
                proteinPer100g = 12.0,
                carbsPer100g = 8.0,
                fatPer100g = 3.0,
                isFavorite = true,
            )
            val customNonFavId = customRepo.createCustomFood(
                name = "Plain Rice",
                brand = "Home",
                kcalPer100g = 130.0,
                proteinPer100g = 2.7,
                carbsPer100g = 28.0,
                fatPer100g = 0.3,
                isFavorite = false,
            )
            val customDeletedFavId = customRepo.createCustomFood(
                name = "Old Favorite Cake",
                brand = "Home",
                kcalPer100g = 350.0,
                proteinPer100g = 4.0,
                carbsPer100g = 50.0,
                fatPer100g = 15.0,
                isFavorite = true,
            )
            customRepo.softDeleteCustomFood(customDeletedFavId)

            repo.setCatalogFavorite(201L, isFavorite = true)
            repo.setCatalogFavorite(202L, isFavorite = true)

            assertEquals(setOf(201L, 202L), repo.observeCatalogFavoriteIds().first())
            assertTrue(repo.getCatalogFoodById(201L)?.isFavorite == true)
            assertFalse(repo.getCatalogFoodById(203L)?.isFavorite == true)
            assertNull(repo.getCatalogFoodById(999_999L))

            val allFavs = repo.searchFoods("", filter = CatalogFilter.FAVORITES, limit = 60)
            assertEquals(
                setOf(
                    FoodOriginType.CUSTOM to customFavId,
                    FoodOriginType.CATALOG to 201L,
                    FoodOriginType.CATALOG to 202L,
                ),
                allFavs.map { it.sourceType to it.id }.toSet(),
            )
            assertTrue(allFavs.all { it.isFavorite })
            assertTrue(allFavs.none { it.sourceType == FoodOriginType.CUSTOM && it.id == customNonFavId })
            assertTrue(allFavs.none { it.sourceType == FoodOriginType.CUSTOM && it.id == customDeletedFavId })

            // Diacritic-insensitive token matching inside FAVORITES
            val cremeFav = repo.searchFoods("creme", filter = CatalogFilter.FAVORITES)
            assertEquals(listOf(FoodOriginType.CATALOG to 202L), cremeFav.map { it.sourceType to it.id })

            // Reactive removal of favorites
            repo.setCatalogFavorite(201L, isFavorite = false)
            repo.setCustomFoodFavorite(customFavId, isFavorite = false)

            assertEquals(setOf(202L), repo.observeCatalogFavoriteIds().first())
            val remainingFavs = repo.searchFoods("", filter = CatalogFilter.FAVORITES)
            assertEquals(listOf(FoodOriginType.CATALOG to 202L), remainingFavs.map { it.sourceType to it.id })
        } finally {
            userDb.close()
            catalogDb.close()
        }
    }

    @Test
    fun recentsFilter_ordersDistinctMostRecent_handlesDeletesRetiredIdsTruncationAndDiacritics() = runBlocking {
        val seedFoods = buildList {
            add(SeedCatalogFood(1L, "Matcha Green Tea", "Kyoto", 2.0, 0.2, 0.3, 0.0))
            add(SeedCatalogFood(2L, "Coca-Cola Zero", "Coca-Cola", 0.0, 0.0, 0.0, 0.0))
            add(SeedCatalogFood(3L, "Crème Brûlée", "Bistro", 290.0, 4.5, 26.0, 18.5))
            for (id in 4L..70L) {
                add(SeedCatalogFood(id, "Catalog Item $id", "USDA", 100.0 + id, 5.0, 10.0, 2.0))
            }
        }
        val catalogFile = createSeededCatalogDb(seedFoods)
        val catalogDb = CatalogDatabaseHolder.createFileCatalogDatabaseForTest(catalogFile.absolutePath)
        val userDb = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        var clockMs = 1_700_000_000_000L
        val customRepo = RoomCustomFoodRepository(userDb, nowEpochMs = { ++clockMs })
        val diaryRepo = RoomDiaryRepository(userDb, nowEpochMs = { ++clockMs }, catalogDatabase = catalogDb)
        val repo = RoomFoodCatalogRepository(catalogDb, userDb, nowEpochMs = { ++clockMs })
        val day = LocalDate.of(2026, 8, 1)

        try {
            val activeCustomId = customRepo.createCustomFood(
                name = "Morning Protein Oats",
                brand = "Home",
                kcalPer100g = 350.0,
                proteinPer100g = 20.0,
                carbsPer100g = 50.0,
                fatPer100g = 6.0,
            )
            val deletedCustomId = customRepo.createCustomFood(
                name = "Deleted Berry Shake",
                brand = "Home",
                kcalPer100g = 120.0,
                proteinPer100g = 10.0,
                carbsPer100g = 15.0,
                fatPer100g = 2.0,
            )

            // 1. Log Matcha (id=1) FIRST so it sits at rank > 60 among 70+ distinct items
            diaryRepo.logCatalogFood(day, MealSlot.BREAKFAST, 1L, 250.0)

            // 2. Log catalog items 4..70 (67 distinct catalog items)
            for (id in 4L..70L) {
                diaryRepo.logCatalogFood(day, MealSlot.LUNCH, id, 100.0)
            }

            // 3. Log Coca-Cola (id=2), then Crème Brûlée (id=3), then Coca-Cola (id=2) AGAIN
            diaryRepo.logCatalogFood(day, MealSlot.SNACKS, 2L, 330.0)
            diaryRepo.logCatalogFood(day, MealSlot.DINNER, 3L, 120.0)
            diaryRepo.logCatalogFood(day, MealSlot.SNACKS, 2L, 330.0)

            // 4. Log a retired catalog food id not present in catalog.db
            diaryRepo.logCatalogFood(
                date = day,
                mealSlot = MealSlot.SNACKS,
                catalogFoodId = 999_999L,
                grams = 100.0,
                catalogFoodOverride = CatalogFoodItem(
                    id = 999_999L,
                    name = "Retired Legacy Bar",
                    kcalPer100g = 250.0,
                    proteinPer100g = 10.0,
                    carbsPer100g = 30.0,
                    fatPer100g = 9.0,
                ),
            )

            // 5. Log active custom food, soft-deleted custom food, a soft-deleted log, and a quick-add
            diaryRepo.logCustomFood(day, MealSlot.BREAKFAST, activeCustomId, 80.0)
            diaryRepo.logCustomFood(day, MealSlot.BREAKFAST, deletedCustomId, 200.0)
            val softDeletedLogId = diaryRepo.logCatalogFood(day, MealSlot.LUNCH, 69L, 150.0)
            diaryRepo.softDeleteLog(softDeletedLogId)
            diaryRepo.logQuickAdd(day, MealSlot.SNACKS, "Quick Coffee", 5.0, 0.0, 1.0, 0.0)

            customRepo.softDeleteCustomFood(deletedCustomId)

            // Mark Crème Brûlée as favorite and verify flag propagates into RECENTS
            repo.setCatalogFavorite(3L, isFavorite = true)

            val recentTop60 = repo.searchFoods("", filter = CatalogFilter.RECENTS, limit = 60)
            assertEquals(60, recentTop60.size)

            // Most recent ordering: activeCustomId -> Coca-Cola (2L, distinct, moved above 3L) -> Crème Brûlée (3L) -> 70L
            assertEquals(FoodOriginType.CUSTOM to activeCustomId, recentTop60[0].sourceType to recentTop60[0].id)
            assertEquals(FoodOriginType.CATALOG to 2L, recentTop60[1].sourceType to recentTop60[1].id)
            assertFalse(recentTop60[1].isFavorite)
            assertEquals(FoodOriginType.CATALOG to 3L, recentTop60[2].sourceType to recentTop60[2].id)
            assertTrue("Expected favorite flag on catalog recent 3L", recentTop60[2].isFavorite)
            assertEquals(FoodOriginType.CATALOG to 70L, recentTop60[3].sourceType to recentTop60[3].id)

            // Coca-Cola (2L) appears exactly once; deleted custom & retired catalog IDs are absent
            assertEquals(1, recentTop60.count { it.sourceType == FoodOriginType.CATALOG && it.id == 2L })
            assertTrue(recentTop60.none { it.sourceType == FoodOriginType.CUSTOM && it.id == deletedCustomId })
            assertTrue(recentTop60.none { it.sourceType == FoodOriginType.CATALOG && it.id == 999_999L })

            // Matcha (id=1) is older than top 60 so omitted from unfiltered top-60,
            // MUST still be found when searching RECENTS (no pre-filter LIMIT truncation!)
            assertTrue(recentTop60.none { it.sourceType == FoodOriginType.CATALOG && it.id == 1L })
            val matchaRecent = repo.searchFoods("Matcha", filter = CatalogFilter.RECENTS, limit = 60)
            assertEquals(listOf(FoodOriginType.CATALOG to 1L), matchaRecent.map { it.sourceType to it.id })
            assertNotNull(matchaRecent.single().lastLoggedAt)

            // Tokenized diacritic-insensitive matching on RECENTS
            val colaSearch = repo.searchFoods("Coca-Cola", filter = CatalogFilter.RECENTS, limit = 60)
            assertEquals(listOf(FoodOriginType.CATALOG to 2L), colaSearch.map { it.sourceType to it.id })

            val cremeSearch = repo.searchFoods("Crème", filter = CatalogFilter.RECENTS, limit = 60)
            assertEquals(listOf(FoodOriginType.CATALOG to 3L), cremeSearch.map { it.sourceType to it.id })

            val asciiCremeSearch = repo.searchFoods("creme brulee", filter = CatalogFilter.RECENTS, limit = 60)
            assertEquals(listOf(FoodOriginType.CATALOG to 3L), asciiCremeSearch.map { it.sourceType to it.id })

            // Undo soft-delete on log for 69L moves 69L back to latest position? No, created_at stayed earlier,
            // so verify single-log soft delete removes 1L from recents and undo restores it.
            val singleLogId = diaryRepo.logCatalogFood(day, MealSlot.BREAKFAST, 1L, 100.0)
            assertEquals(FoodOriginType.CATALOG to 1L, repo.searchFoods("", CatalogFilter.RECENTS, 5).first().let { it.sourceType to it.id })
            diaryRepo.softDeleteLog(singleLogId)
            // After soft deleting the newer log for 1L, 1L falls back to its older log timestamp (>60th)
            assertTrue(repo.searchFoods("", CatalogFilter.RECENTS, 60).none { it.id == 1L && it.sourceType == FoodOriginType.CATALOG })
            diaryRepo.undoSoftDeleteLog(singleLogId)
            assertEquals(FoodOriginType.CATALOG to 1L, repo.searchFoods("", CatalogFilter.RECENTS, 5).first().let { it.sourceType to it.id })
        } finally {
            userDb.close()
            catalogDb.close()
        }
    }

    @Test
    fun getPortionsForFood_andBrowseDefaultPortionHydration_workAcrossCatalogAndCustomFoods() = runBlocking {
        val catalogFile = createSeededCatalogDb(
            listOf(
                SeedCatalogFood(
                    id = 301L,
                    name = "Jollibee Chickenjoy",
                    brand = "Jollibee",
                    kcalPer100g = 240.0,
                    proteinPer100g = 18.0,
                    carbsPer100g = 9.0,
                    fatPer100g = 14.0,
                    portions = listOf(
                        FoodPortion(unitLabel = "piece", gramsPerUnit = 120.0, defaultQuantity = 1.0, sortOrder = 0),
                        FoodPortion(unitLabel = "bucket", gramsPerUnit = 960.0, defaultQuantity = 1.0, sortOrder = 1),
                    ),
                ),
                SeedCatalogFood(
                    id = 302L,
                    name = "Plain Sugar",
                    brand = "Pantry",
                    kcalPer100g = 387.0,
                    proteinPer100g = 0.0,
                    carbsPer100g = 100.0,
                    fatPer100g = 0.0,
                    portions = emptyList(),
                ),
            )
        )
        val catalogDb = CatalogDatabaseHolder.createFileCatalogDatabaseForTest(catalogFile.absolutePath)
        val userDb = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        var clockMs = 1_700_000_000_000L
        val customRepo = RoomCustomFoodRepository(userDb, nowEpochMs = { ++clockMs })
        val repo = RoomFoodCatalogRepository(catalogDb, userDb, nowEpochMs = { ++clockMs })

        try {
            val customId = customRepo.createCustomFood(
                name = "Homemade Pandesal",
                brand = "Bakery",
                kcalPer100g = 280.0,
                proteinPer100g = 9.0,
                carbsPer100g = 52.0,
                fatPer100g = 4.0,
                portions = listOf(
                    FoodPortion(unitLabel = "piece", gramsPerUnit = 35.0, defaultQuantity = 2.0, sortOrder = 0),
                    FoodPortion(unitLabel = "pack", gramsPerUnit = 350.0, defaultQuantity = 1.0, sortOrder = 1),
                ),
            )

            // Search rows hydrate 0-or-1 default portion (sort_order = 0)
            val chickenResults = repo.searchFoods("Chickenjoy", filter = CatalogFilter.ALL)
            assertEquals(1, chickenResults.size)
            assertEquals(1, chickenResults.single().portions.size)
            assertEquals("piece", chickenResults.single().portions.single().unitLabel)
            assertEquals("1 piece", chickenResults.single().defaultServingLabel)
            assertEquals(120.0, chickenResults.single().defaultServingGrams, 1e-9)

            // Food with 0 portions falls back to 100g default
            val sugarResults = repo.searchFoods("Sugar", filter = CatalogFilter.ALL)
            assertEquals(1, sugarResults.size)
            assertTrue(sugarResults.single().portions.isEmpty())
            assertEquals("100g", sugarResults.single().defaultServingLabel)
            assertEquals(100.0, sugarResults.single().defaultServingGrams, 1e-9)

            // Full portion lists loaded via getPortionsForFood and getCatalogFoodById
            val catalogPortions = repo.getPortionsForFood(FoodOriginType.CATALOG, 301L)
            assertEquals(listOf("piece", "bucket"), catalogPortions.map { it.unitLabel })
            assertEquals(listOf(0, 1), catalogPortions.map { it.sortOrder })

            val fullCatalogItem = repo.getCatalogFoodById(301L)
            assertNotNull(fullCatalogItem)
            assertEquals(listOf("piece", "bucket"), fullCatalogItem!!.portions.map { it.unitLabel })

            val customPortions = repo.getPortionsForFood(FoodOriginType.CUSTOM, customId)
            assertEquals(listOf("piece", "pack"), customPortions.map { it.unitLabel })
            assertEquals(listOf(2.0, 1.0), customPortions.map { it.defaultQuantity })
        } finally {
            userDb.close()
            catalogDb.close()
        }
    }

    @Test
    fun searchAll_guardsIndependentlyAgainstSqliteExceptionFromCustomAndCatalogFts() = runBlocking {
        val catalogFile = createSeededCatalogDb(
            listOf(
                SeedCatalogFood(401L, "Chicken Breast", "USDA", 120.0, 22.5, 0.0, 2.6),
            ),
        )
        val catalogDb = CatalogDatabaseHolder.createFileCatalogDatabaseForTest(catalogFile.absolutePath)
        val userDb = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        var clockMs = 1_700_000_000_000L
        val customRepo = RoomCustomFoodRepository(userDb, nowEpochMs = { ++clockMs })
        val repo = RoomFoodCatalogRepository(catalogDb, userDb, nowEpochMs = { ++clockMs })

        try {
            val customId = customRepo.createCustomFood(
                name = "Chicken Curry",
                kcalPer100g = 180.0,
                proteinPer100g = 16.0,
                carbsPer100g = 10.0,
                fatPer100g = 8.0,
            )

            // Baseline: both sources return matches
            val both = repo.searchFoods("chicken", filter = CatalogFilter.ALL)
            assertEquals(
                setOf(FoodOriginType.CUSTOM to customId, FoodOriginType.CATALOG to 401L),
                both.map { it.sourceType to it.id }.toSet(),
            )

            // 1. Drop custom_foods_fts -> custom FTS fails with SQLiteException, catalog results still returned
            userDb.execRawSql("DROP TABLE custom_foods_fts;")
            val catalogOnly = repo.searchFoods("chicken", filter = CatalogFilter.ALL)
            assertEquals(
                listOf(FoodOriginType.CATALOG to 401L),
                catalogOnly.map { it.sourceType to it.id },
            )

            // 2. Drop catalog_foods_fts -> both FTS queries fail with SQLiteException, returns emptyList() cleanly
            BundledSQLiteDriver().open(catalogFile.absolutePath).use { conn ->
                conn.prepare("DROP TABLE catalog_foods_fts;").use { it.step() }
            }
            val none = repo.searchFoods("chicken", filter = CatalogFilter.ALL)
            assertTrue(none.isEmpty())
        } finally {
            userDb.close()
            catalogDb.close()
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun favoriteToggles_neverClobberRefreshedDefaultBrowseCacheUnderReactiveObserver() = runBlocking {
        val catalogFile = createSeededCatalogDb(
            listOf(
                SeedCatalogFood(90000001L, "Jollibee Chickenjoy", "Jollibee", 268.0, 20.5, 10.2, 16.2),
                SeedCatalogFood(101L, "Brown Rice, Cooked", "USDA", 111.0, 2.6, 23.0, 0.9),
            ),
        )
        val catalogDb = CatalogDatabaseHolder.createFileCatalogDatabaseForTest(catalogFile.absolutePath)
        val userDb = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        var clockMs = 1_700_000_000_000L
        val repo = RoomFoodCatalogRepository(catalogDb, userDb, nowEpochMs = { ++clockMs })

        val latestItems = MutableStateFlow<List<UnifiedFoodItem>>(emptyList())
        val collectorJob = launch(Dispatchers.Default) {
            repo.observeCatalogFavoriteIds()
                .mapLatest { repo.searchFoods("", filter = CatalogFilter.ALL, limit = 60) }
                .collect { items -> latestItems.value = items }
        }

        try {
            repo.warmUpDefaultBrowse()
            withTimeout(5.seconds) {
                latestItems.first { it.size == 2 && !it[0].isFavorite }
            }

            repeat(25) { index ->
                val expectedFavorite = index % 2 == 0
                val toggleJob = launch(Dispatchers.Default) {
                    repo.setCatalogFavorite(90000001L, expectedFavorite)
                }
                val observed = withTimeout(5.seconds) {
                    latestItems.first { it.size == 2 && it[0].isFavorite == expectedFavorite }
                }
                toggleJob.join()

                val cached = requireNotNull(repo.getCachedDefaultBrowse()) {
                    "Warm cache must not be clobbered after reactive refresh (iteration $index)"
                }
                assertEquals(observed, cached)
                assertEquals(expectedFavorite, cached.first().isFavorite)
            }
        } finally {
            collectorJob.cancel()
            userDb.close()
            catalogDb.close()
        }
    }

    private fun createSeededCatalogDb(foods: List<SeedCatalogFood>) =
        TestCatalogAndUserDbFixtures.createSeededCatalogDb(tempFolder.newFolder(), foods)
}
