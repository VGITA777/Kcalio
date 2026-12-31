package com.kcalio.app.data.repository

import androidx.room3.withWriteTransaction
import com.kcalio.app.data.local.Fts5QuerySanitizer
import com.kcalio.app.data.local.isSqliteException
import com.kcalio.app.data.local.catalog.CatalogDatabase
import com.kcalio.app.data.local.catalog.CatalogFoodWithDefaultPortionRow
import com.kcalio.app.data.local.catalog.CatalogPortionEntity
import com.kcalio.app.data.local.user.UserDatabase
import com.kcalio.app.data.local.user.dao.CustomFoodWithDefaultPortionRow
import com.kcalio.app.data.local.user.entity.CatalogFavoriteEntity
import com.kcalio.app.data.local.user.entity.CustomFoodPortionEntity
import com.kcalio.app.domain.model.CatalogFilter
import com.kcalio.app.domain.model.CatalogFoodItem
import com.kcalio.app.domain.model.FoodOriginType
import com.kcalio.app.domain.model.FoodPortion
import com.kcalio.app.domain.model.UnifiedFoodItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.text.Normalizer
import java.util.Locale

interface FoodCatalogRepository {
    fun observeCatalogFavoriteIds(): Flow<Set<Long>>

    suspend fun searchFoods(
        query: String,
        filter: CatalogFilter = CatalogFilter.ALL,
        limit: Int = 60,
    ): List<UnifiedFoodItem>

    suspend fun warmUpDefaultBrowse(limit: Int = 60) = Unit

    fun getCachedDefaultBrowse(): List<UnifiedFoodItem>? = null

    suspend fun setCatalogFavorite(catalogFoodId: Long, isFavorite: Boolean)

    suspend fun setCustomFoodFavorite(customFoodId: Long, isFavorite: Boolean)

    suspend fun getCatalogFoodById(catalogFoodId: Long): CatalogFoodItem?

    suspend fun getPortionsForFood(sourceType: FoodOriginType, foodId: Long): List<FoodPortion> = emptyList()
}

class RoomFoodCatalogRepository(
    private val catalogDatabase: CatalogDatabase,
    private val userDatabase: UserDatabase,
    private val nowEpochMs: () -> Long = System::currentTimeMillis,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : FoodCatalogRepository {

    private val catalogDao = catalogDatabase.catalogDao()
    private val customFoodDao = userDatabase.customFoodDao()
    private val catalogFavoriteDao = userDatabase.catalogFavoriteDao()
    private val foodLogDao = userDatabase.foodLogDao()

    @Volatile
    private var cachedCuratedCatalogRows: Pair<Int, List<CatalogFoodWithDefaultPortionRow>>? = null

    @Volatile
    private var cachedDefaultBrowseItems: List<UnifiedFoodItem>? = null

    private val defaultBrowseCacheMutex = Mutex()

    override fun observeCatalogFavoriteIds(): Flow<Set<Long>> {
        return catalogFavoriteDao.observeFavoriteIds().map { ids -> ids.toHashSet() }
    }

    override suspend fun warmUpDefaultBrowse(limit: Int) {
        require(limit > 0) { "limit must be > 0, got $limit" }
        withContext(ioDispatcher) {
            searchAll(sanitized = null, limit = limit)
        }
    }

    override fun getCachedDefaultBrowse(): List<UnifiedFoodItem>? = cachedDefaultBrowseItems

    override suspend fun searchFoods(
        query: String,
        filter: CatalogFilter,
        limit: Int,
    ): List<UnifiedFoodItem> {
        require(limit > 0) { "limit must be > 0, got $limit" }
        return withContext(ioDispatcher) {
            val sanitized = Fts5QuerySanitizer.sanitize(query)
            val queryTokens = extractNormalizedTokens(query)

            when (filter) {
                CatalogFilter.ALL -> searchAll(sanitized, limit)
                CatalogFilter.CUSTOM -> searchCustom(queryTokens, limit)
                CatalogFilter.RECENTS -> searchRecents(queryTokens, limit)
                CatalogFilter.FAVORITES -> searchFavorites(queryTokens, limit)
            }
        }
    }

    override suspend fun setCatalogFavorite(catalogFoodId: Long, isFavorite: Boolean) {
        ValidationGuards.requirePositiveId(catalogFoodId, "catalogFoodId")
        val now = ValidationGuards.requireNonNegativeEpochMs(nowEpochMs())
        withContext(ioDispatcher) {
            defaultBrowseCacheMutex.withLock {
                userDatabase.withWriteTransaction {
                    if (isFavorite) {
                        catalogFavoriteDao.insertIgnore(
                            CatalogFavoriteEntity(
                                catalogFoodId = catalogFoodId,
                                createdAt = now,
                            )
                        )
                    } else {
                        catalogFavoriteDao.deleteByCatalogFoodId(catalogFoodId)
                    }
                }
                cachedDefaultBrowseItems = null
            }
        }
    }

    override suspend fun setCustomFoodFavorite(customFoodId: Long, isFavorite: Boolean) {
        ValidationGuards.requirePositiveId(customFoodId, "customFoodId")
        val now = ValidationGuards.requireNonNegativeEpochMs(nowEpochMs())
        withContext(ioDispatcher) {
            defaultBrowseCacheMutex.withLock {
                userDatabase.withWriteTransaction {
                    customFoodDao.setFavorite(
                        id = customFoodId,
                        isFavorite = isFavorite,
                        updatedAt = now,
                    )
                }
                cachedDefaultBrowseItems = null
            }
        }
    }

    override suspend fun getCatalogFoodById(catalogFoodId: Long): CatalogFoodItem? {
        ValidationGuards.requirePositiveId(catalogFoodId, "catalogFoodId")
        val row = catalogDao.getById(catalogFoodId) ?: return null
        val isFav = catalogFavoriteDao.isFavorite(catalogFoodId)
        val portions = catalogDao.getPortionsForFood(catalogFoodId).map { it.toDomain() }
        return row.toDomain(isFavorite = isFav, portions = portions)
    }

    override suspend fun getPortionsForFood(
        sourceType: FoodOriginType,
        foodId: Long,
    ): List<FoodPortion> {
        ValidationGuards.requirePositiveId(foodId, "foodId")
        return withContext(ioDispatcher) {
            when (sourceType) {
                FoodOriginType.CATALOG -> catalogDao.getPortionsForFood(foodId).map { it.toDomain() }
                FoodOriginType.CUSTOM -> customFoodDao.getPortionsForFood(foodId).map { it.toDomain() }
            }
        }
    }

    private suspend fun searchAll(sanitized: String?, limit: Int): List<UnifiedFoodItem> {
        if (sanitized == null) {
            return if (limit == DEFAULT_WARMUP_LIMIT) {
                defaultBrowseCacheMutex.withLock {
                    val merged = loadDefaultBrowseItems(limit)
                    val existing = cachedDefaultBrowseItems
                    if (existing != null && existing == merged) {
                        existing
                    } else {
                        cachedDefaultBrowseItems = merged
                        merged
                    }
                }
            } else {
                loadDefaultBrowseItems(limit)
            }
        }

        val favoriteIds = catalogFavoriteDao.getFavoriteIds().toHashSet()
        val customItems = try {
            customFoodDao.searchFts(sanitized).map { it.toUnified() }
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            if (t.isSqliteException()) emptyList() else throw t
        }
        val catalogItems = try {
            catalogDao.searchFts(sanitized, limit).map { row ->
                row.toUnified(isFavorite = row.id in favoriteIds)
            }
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            if (t.isSqliteException()) emptyList() else throw t
        }
        return (customItems + catalogItems)
            .sortedByDescending { it.isFavorite }
            .take(limit)
    }

    private suspend fun loadDefaultBrowseItems(limit: Int): List<UnifiedFoodItem> {
        val favoriteIds = catalogFavoriteDao.getFavoriteIds().toHashSet()
        val customItems = customFoodDao.getActiveCustomFoods().map { it.toUnified() }
        val catalogRows = getOrLoadBrowseCatalogRows(limit)
        val catalogItems = catalogRows.map { row ->
            row.toUnified(isFavorite = row.id in favoriteIds)
        }
        return (customItems + catalogItems).take(limit)
    }

    private suspend fun getOrLoadBrowseCatalogRows(limit: Int): List<CatalogFoodWithDefaultPortionRow> {
        val cached = cachedCuratedCatalogRows
        if (cached != null && cached.first >= limit) {
            return if (cached.second.size <= limit) cached.second else cached.second.take(limit)
        }
        val loaded = catalogDao.browseCuratedFirst(limit)
        if (cached == null || limit > cached.first) {
            cachedCuratedCatalogRows = limit to loaded
        }
        return loaded
    }

    private suspend fun searchCustom(queryTokens: List<String>, limit: Int): List<UnifiedFoodItem> {
        return customFoodDao.getActiveCustomFoods()
            .map { it.toUnified() }
            .filter { matchesQueryTokens(it.name, it.brand, queryTokens) }
            .sortedWith(
                compareByDescending<UnifiedFoodItem> { it.isFavorite }
                    .thenBy { it.name.lowercase(Locale.ROOT) }
                    .thenBy { it.id }
            )
            .take(limit)
    }

    private suspend fun searchRecents(queryTokens: List<String>, limit: Int): List<UnifiedFoodItem> {
        val preFilterLimit = if (queryTokens.isEmpty()) limit else Int.MAX_VALUE
        val recentCatalogRows = foodLogDao.getRecentCatalogFoodRows(preFilterLimit)
        val recentCustomRows = foodLogDao.getRecentCustomFoodRows(preFilterLimit)

        val catalogIds = recentCatalogRows.map { it.foodId }.distinct()
        val catalogById = if (catalogIds.isEmpty()) {
            emptyMap()
        } else {
            catalogIds
                .chunked(SQLITE_BIND_CHUNK_SIZE)
                .flatMap { chunk -> catalogDao.getByIds(chunk) }
                .associateBy { it.id }
        }

        val customIds = recentCustomRows.map { it.foodId }.distinct()
        val customById = if (customIds.isEmpty()) {
            emptyMap()
        } else {
            customIds
                .chunked(SQLITE_BIND_CHUNK_SIZE)
                .flatMap { chunk -> customFoodDao.getActiveByIds(chunk) }
                .associateBy { it.id }
        }

        val favoriteIds = catalogFavoriteDao.getFavoriteIds().toHashSet()

        val candidates = ArrayList<RecentCandidate>(recentCatalogRows.size + recentCustomRows.size)
        for (row in recentCatalogRows) {
            val catalogRow = catalogById[row.foodId] ?: continue // Skip retired fdc_ids cleanly
            val item = catalogRow.toUnified(
                isFavorite = catalogRow.id in favoriteIds,
                lastLoggedAt = row.lastLoggedAt,
            )
            if (matchesQueryTokens(item.name, item.brand, queryTokens)) {
                candidates.add(RecentCandidate(item = item, lastLoggedAt = row.lastLoggedAt, lastLogId = row.lastLogId))
            }
        }
        for (row in recentCustomRows) {
            val customRow = customById[row.foodId] ?: continue
            val item = customRow.toUnified(lastLoggedAt = row.lastLoggedAt)
            if (matchesQueryTokens(item.name, item.brand, queryTokens)) {
                candidates.add(RecentCandidate(item = item, lastLoggedAt = row.lastLoggedAt, lastLogId = row.lastLogId))
            }
        }

        return candidates
            .sortedWith(
                compareByDescending<RecentCandidate> { it.lastLoggedAt }
                    .thenByDescending { it.lastLogId }
            )
            .take(limit)
            .map { it.item }
    }

    private suspend fun searchFavorites(queryTokens: List<String>, limit: Int): List<UnifiedFoodItem> {
        val favoriteCatalogIds = catalogFavoriteDao.getFavoriteIds().distinct()
        val catalogFavorites = if (favoriteCatalogIds.isEmpty()) {
            emptyList()
        } else {
            favoriteCatalogIds
                .chunked(SQLITE_BIND_CHUNK_SIZE)
                .flatMap { chunk -> catalogDao.getByIds(chunk) }
                .map { it.toUnified(isFavorite = true) }
        }
        val customFavorites = customFoodDao.getActiveCustomFoods()
            .filter { it.isFavorite }
            .map { it.toUnified() }

        return (customFavorites + catalogFavorites)
            .filter { matchesQueryTokens(it.name, it.brand, queryTokens) }
            .sortedWith(
                compareBy<UnifiedFoodItem> { it.name.lowercase(Locale.ROOT) }
                    .thenBy { it.sourceType.ordinal }
                    .thenBy { it.id }
            )
            .take(limit)
    }

    private fun defaultPortionList(
        unitLabel: String?,
        gramsPerUnit: Double?,
        defaultQuantity: Double?,
    ): List<FoodPortion> {
        return if (unitLabel != null && gramsPerUnit != null && defaultQuantity != null) {
            listOf(
                FoodPortion(
                    unitLabel = unitLabel,
                    gramsPerUnit = gramsPerUnit,
                    defaultQuantity = defaultQuantity,
                    sortOrder = 0,
                )
            )
        } else {
            emptyList()
        }
    }

    private fun CatalogPortionEntity.toDomain(): FoodPortion = FoodPortion(
        id = id,
        unitLabel = unitLabel,
        gramsPerUnit = gramsPerUnit,
        defaultQuantity = defaultQuantity,
        sortOrder = sortOrder,
    )

    private fun CustomFoodPortionEntity.toDomain(): FoodPortion = FoodPortion(
        id = id,
        unitLabel = unitLabel,
        gramsPerUnit = gramsPerUnit,
        defaultQuantity = defaultQuantity,
        sortOrder = sortOrder,
    )

    private fun CatalogFoodWithDefaultPortionRow.toDomain(
        isFavorite: Boolean,
        portions: List<FoodPortion>,
    ): CatalogFoodItem = CatalogFoodItem(
        id = id,
        name = name,
        brand = brand,
        kcalPer100g = kcalPer100g,
        proteinPer100g = proteinPer100g,
        carbsPer100g = carbsPer100g,
        fatPer100g = fatPer100g,
        portions = portions,
        isFavorite = isFavorite,
    )

    private fun CatalogFoodWithDefaultPortionRow.toUnified(
        isFavorite: Boolean,
        lastLoggedAt: Long? = null,
    ): UnifiedFoodItem = UnifiedFoodItem(
        sourceType = FoodOriginType.CATALOG,
        id = id,
        name = name,
        brand = brand,
        kcalPer100g = kcalPer100g,
        proteinPer100g = proteinPer100g,
        carbsPer100g = carbsPer100g,
        fatPer100g = fatPer100g,
        portions = defaultPortionList(defaultUnitLabel, defaultGramsPerUnit, defaultQuantity),
        isFavorite = isFavorite,
        lastLoggedAt = lastLoggedAt,
    )

    private fun CustomFoodWithDefaultPortionRow.toUnified(
        lastLoggedAt: Long? = null,
    ): UnifiedFoodItem = UnifiedFoodItem(
        sourceType = FoodOriginType.CUSTOM,
        id = id,
        name = name,
        brand = brand,
        kcalPer100g = kcalPer100g,
        proteinPer100g = proteinPer100g,
        carbsPer100g = carbsPer100g,
        fatPer100g = fatPer100g,
        portions = defaultPortionList(defaultUnitLabel, defaultGramsPerUnit, defaultQuantity),
        isFavorite = isFavorite,
        lastLoggedAt = lastLoggedAt,
    )

    private data class RecentCandidate(
        val item: UnifiedFoodItem,
        val lastLoggedAt: Long,
        val lastLogId: Long,
    )

    private companion object {
        const val DEFAULT_WARMUP_LIMIT = 60
        const val SQLITE_BIND_CHUNK_SIZE = 900
        val COMBINING_MARKS_REGEX = Regex("\\p{Mn}+")
        val TOKEN_REGEX = Regex("[\\p{L}\\p{N}]+")

        fun normalizeForMatch(text: String): String {
            val nfd = Normalizer.normalize(text, Normalizer.Form.NFD)
            return COMBINING_MARKS_REGEX.replace(nfd, "").lowercase(Locale.ROOT)
        }

        fun extractNormalizedTokens(text: String): List<String> {
            if (text.isBlank()) return emptyList()
            val normalized = normalizeForMatch(text)
            return TOKEN_REGEX.findAll(normalized).map { it.value }.toList()
        }

        fun matchesQueryTokens(name: String, brand: String, queryTokens: List<String>): Boolean {
            if (queryTokens.isEmpty()) return true
            val combinedNormalized = normalizeForMatch("$name $brand")
            val itemTokens = TOKEN_REGEX.findAll(combinedNormalized).map { it.value }.toList()
            return queryTokens.all { qToken ->
                itemTokens.any { it.startsWith(qToken) } || combinedNormalized.contains(qToken)
            }
        }
    }
}
