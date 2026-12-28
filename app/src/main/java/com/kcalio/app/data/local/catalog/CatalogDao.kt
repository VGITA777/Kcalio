package com.kcalio.app.data.local.catalog

import androidx.room3.Dao
import androidx.room3.Query

/**
 * Strictly one-shot `suspend fun` queries only — NO `Flow` methods, so Room's
 * `InvalidationTracker` never tries to install temp triggers or take a write lock
 * on the read-only `catalog.db`.
 */
@Dao
interface CatalogDao {

    @Query(
        """
        SELECT c.* FROM catalog_foods_fts
        CROSS JOIN catalog_foods c ON c.id = catalog_foods_fts.rowid
        WHERE catalog_foods_fts MATCH :sanitizedQuery
        ORDER BY bm25(catalog_foods_fts, 10.0, 1.0) ASC, c.name COLLATE NOCASE ASC
        LIMIT :limit
        """
    )
    suspend fun searchFts(sanitizedQuery: String, limit: Int = 60): List<CatalogFoodEntity>

    @Query(
        """
        SELECT * FROM catalog_foods
        ORDER BY name COLLATE NOCASE ASC
        LIMIT :limit
        """
    )
    suspend fun browseAlphabetical(limit: Int = 60): List<CatalogFoodEntity>

    @Query(
        """
        SELECT * FROM catalog_foods
        ORDER BY CASE WHEN id >= 90000000 THEN 0 ELSE 1 END ASC, id ASC
        LIMIT :limit
        """
    )
    suspend fun browseCuratedFirst(limit: Int = 60): List<CatalogFoodEntity>

    @Query(
        """
        SELECT * FROM catalog_foods
        WHERE id = :id
        LIMIT 1
        """
    )
    suspend fun getById(id: Long): CatalogFoodEntity?

    @Query(
        """
        SELECT * FROM catalog_foods
        WHERE id IN (:ids)
        """
    )
    suspend fun getByIds(ids: List<Long>): List<CatalogFoodEntity>

    @Query("SELECT COUNT(*) FROM catalog_foods")
    suspend fun countFoods(): Long
}
