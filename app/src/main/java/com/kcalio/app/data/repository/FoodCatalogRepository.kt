package com.kcalio.app.data.repository

import androidx.room3.withWriteTransaction
import com.kcalio.app.data.local.Fts5QuerySanitizer
import com.kcalio.app.data.local.catalog.CatalogDatabase
import com.kcalio.app.data.local.catalog.CatalogFoodEntity
import com.kcalio.app.data.local.user.UserDatabase
import com.kcalio.app.data.local.user.entity.CatalogFavoriteEntity
import com.kcalio.app.data.local.user.entity.CustomFoodEntity
import com.kcalio.app.domain.model.CatalogFilter
import com.kcalio.app.domain.model.CatalogFoodItem
import com.kcalio.app.domain.model.FoodOriginType
import com.kcalio.app.domain.model.UnifiedFoodItem
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.text.Normalizer
import java.util.Locale

interface FoodCatalogRepository {
    fun observeCatalogFavoriteIds(): Flow<Set<Long>>

    suspend fun searchFoods(
        query: String,
        filter: CatalogFilter = CatalogFilter.ALL,
        limit: Int = 60,
    ): List<UnifiedFoodItem>

    suspend fun setCatalogFavorite(catalogFoodId: Long, isFavorite: Boolean)

    suspend fun setCustomFoodFavorite(customFoodId: Long, isFavorite: Boolean)

    suspend fun getCatalogFoodById(catalogFoodId: Long): CatalogFoodItem?
}

class RoomFoodCatalogRepository(
    private val catalogDatabase: CatalogDatabase,
    private val userDatabase: UserDatabase,
    private val nowEpochMs: () -> Long = System::currentTimeMillis,
) : FoodCatalogRepository {

    private val catalogDao = catalogDatabase.catalogDao()
    private val customFoodDao = userDatabase.customFoodDao()
    private val catalogFavoriteDao = userDatabase.catalogFavoriteDao()
    private val foodLogDao = userDatabase.foodLogDao()

    override fun observeCatalogFavoriteIds(): Flow<Set<Long>> {
        return catalogFavoriteDao.observeFavoriteIds().map { ids -> ids.toHashSet() }
    }

    override suspend fun searchFoods(
        query: String,
        filter: CatalogFilter,
        limit: Int,
    ): List<UnifiedFoodItem> {
        require(limit > 0) { "limit must be > 0, got $limit" }
        val sanitized = Fts5QuerySanitizer.sanitize(query)
        val queryTokens = extractNormalizedTokens(query)

        return when (filter) {
            CatalogFilter.ALL -> searchAll(sanitized, limit)
            CatalogFilter.CUSTOM -> searchCustom(queryTokens, limit)
            CatalogFilter.RECENTS -> searchRecents(queryTokens, limit)
            CatalogFilter.FAVORITES -> searchFavorites(queryTokens, limit)
        }
    }

    override suspend fun setCatalogFavorite(catalogFoodId: Long, isFavorite: Boolean) {
        ValidationGuards.requirePositiveId(catalogFoodId, "catalogFoodId")
        val now = ValidationGuards.requireNonNegativeEpochMs(nowEpochMs())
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
    }

    override suspend fun setCustomFoodFavorite(customFoodId: Long, isFavorite: Boolean) {
        ValidationGuards.requirePositiveId(customFoodId, "customFoodId")
        val now = ValidationGuards.requireNonNegativeEpochMs(nowEpochMs())
        userDatabase.withWriteTransaction {
            customFoodDao.setFavorite(
                id = customFoodId,
                isFavorite = isFavorite,
                updatedAt = now,
            )
        }
    }

    override suspend fun getCatalogFoodById(catalogFoodId: Long): CatalogFoodItem? {
        ValidationGuards.requirePositiveId(catalogFoodId, "catalogFoodId")
        val entity = catalogDao.getById(catalogFoodId) ?: return null
        val isFav = catalogFavoriteDao.isFavorite(catalogFoodId)
        return entity.toDomain(isFavorite = isFav)
    }

    private suspend fun searchAll(sanitized: String?, limit: Int): List<UnifiedFoodItem> {
        val favoriteIds = catalogFavoriteDao.getFavoriteIds().toHashSet()
        return if (sanitized == null) {
            val customItems = customFoodDao.getActiveCustomFoods().map { it.toUnified() }
            val catalogItems = catalogDao.browseCuratedFirst(limit).map { entity ->
                entity.toUnified(isFavorite = entity.id in favoriteIds)
            }
            (customItems + catalogItems).take(limit)
        } else {
            val customItems = customFoodDao.searchFts(sanitized).map { it.toUnified() }
            val catalogItems = catalogDao.searchFts(sanitized, limit).map { entity ->
                entity.toUnified(isFavorite = entity.id in favoriteIds)
            }
            (customItems + catalogItems)
                .sortedByDescending { it.isFavorite }
                .take(limit)
        }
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
            val entity = catalogById[row.foodId] ?: continue // Skip retired fdc_ids cleanly
            val item = entity.toUnified(
                isFavorite = entity.id in favoriteIds,
                lastLoggedAt = row.lastLoggedAt,
            )
            if (matchesQueryTokens(item.name, item.brand, queryTokens)) {
                candidates.add(RecentCandidate(item = item, lastLoggedAt = row.lastLoggedAt, lastLogId = row.lastLogId))
            }
        }
        for (row in recentCustomRows) {
            val entity = customById[row.foodId] ?: continue
            val item = entity.toUnified(lastLoggedAt = row.lastLoggedAt)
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

    private fun CatalogFoodEntity.toDomain(isFavorite: Boolean): CatalogFoodItem = CatalogFoodItem(
        id = id,
        name = name,
        brand = brand,
        kcalPer100g = kcalPer100g,
        proteinPer100g = proteinPer100g,
        carbsPer100g = carbsPer100g,
        fatPer100g = fatPer100g,
        defaultServingLabel = defaultServingLabel,
        defaultServingGrams = defaultServingGrams,
        isFavorite = isFavorite,
    )

    private fun CatalogFoodEntity.toUnified(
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
        defaultServingLabel = defaultServingLabel,
        defaultServingGrams = defaultServingGrams,
        isFavorite = isFavorite,
        lastLoggedAt = lastLoggedAt,
    )

    private fun CustomFoodEntity.toUnified(lastLoggedAt: Long? = null): UnifiedFoodItem = UnifiedFoodItem(
        sourceType = FoodOriginType.CUSTOM,
        id = id,
        name = name,
        brand = brand,
        kcalPer100g = kcalPer100g,
        proteinPer100g = proteinPer100g,
        carbsPer100g = carbsPer100g,
        fatPer100g = fatPer100g,
        defaultServingLabel = defaultServingLabel,
        defaultServingGrams = defaultServingGrams,
        isFavorite = isFavorite,
        lastLoggedAt = lastLoggedAt,
    )

    private data class RecentCandidate(
        val item: UnifiedFoodItem,
        val lastLoggedAt: Long,
        val lastLogId: Long,
    )

    private companion object {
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
