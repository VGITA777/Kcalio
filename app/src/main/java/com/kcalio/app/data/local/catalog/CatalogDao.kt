package com.kcalio.app.data.local.catalog

import androidx.room3.ColumnInfo
import androidx.room3.Dao
import androidx.room3.Query

data class CatalogFoodWithDefaultPortionRow(
    @ColumnInfo(name = "id")
    val id: Long,
    @ColumnInfo(name = "name")
    val name: String,
    @ColumnInfo(name = "brand")
    val brand: String,
    @ColumnInfo(name = "kcal_per_100g")
    val kcalPer100g: Double,
    @ColumnInfo(name = "protein_per_100g")
    val proteinPer100g: Double,
    @ColumnInfo(name = "carbs_per_100g")
    val carbsPer100g: Double,
    @ColumnInfo(name = "fat_per_100g")
    val fatPer100g: Double,
    @ColumnInfo(name = "default_unit_label")
    val defaultUnitLabel: String?,
    @ColumnInfo(name = "default_grams_per_unit")
    val defaultGramsPerUnit: Double?,
    @ColumnInfo(name = "default_quantity")
    val defaultQuantity: Double?,
)

/**
 * Strictly one-shot `suspend fun` queries only — NO `Flow` methods, so Room's
 * `InvalidationTracker` never tries to install temp triggers or take a write lock
 * on the read-only `catalog.db`.
 */
@Dao
interface CatalogDao {

    @Query(
        """
        SELECT
            c.id,
            c.name,
            c.brand,
            c.kcal_per_100g,
            c.protein_per_100g,
            c.carbs_per_100g,
            c.fat_per_100g,
            p.unit_label AS default_unit_label,
            p.grams_per_unit AS default_grams_per_unit,
            p.default_quantity AS default_quantity
        FROM catalog_foods_fts
        CROSS JOIN catalog_foods c ON c.id = catalog_foods_fts.rowid
        LEFT JOIN catalog_food_portions p ON p.catalog_food_id = c.id AND p.sort_order = 0
        WHERE catalog_foods_fts MATCH :sanitizedQuery
        ORDER BY bm25(catalog_foods_fts, 10.0, 1.0) ASC, c.name COLLATE NOCASE ASC
        LIMIT :limit
        """
    )
    suspend fun searchFts(
        sanitizedQuery: String,
        limit: Int = 60,
    ): List<CatalogFoodWithDefaultPortionRow>

    @Query(
        """
        SELECT
            c.id,
            c.name,
            c.brand,
            c.kcal_per_100g,
            c.protein_per_100g,
            c.carbs_per_100g,
            c.fat_per_100g,
            p.unit_label AS default_unit_label,
            p.grams_per_unit AS default_grams_per_unit,
            p.default_quantity AS default_quantity
        FROM catalog_foods c
        LEFT JOIN catalog_food_portions p ON p.catalog_food_id = c.id AND p.sort_order = 0
        ORDER BY c.name COLLATE NOCASE ASC
        LIMIT :limit
        """
    )
    suspend fun browseAlphabetical(limit: Int = 60): List<CatalogFoodWithDefaultPortionRow>

    @Query(
        """
        SELECT
            c.id,
            c.name,
            c.brand,
            c.kcal_per_100g,
            c.protein_per_100g,
            c.carbs_per_100g,
            c.fat_per_100g,
            p.unit_label AS default_unit_label,
            p.grams_per_unit AS default_grams_per_unit,
            p.default_quantity AS default_quantity
        FROM catalog_foods c
        LEFT JOIN catalog_food_portions p ON p.catalog_food_id = c.id AND p.sort_order = 0
        WHERE c.id >= 90000000
        ORDER BY c.id ASC
        LIMIT :limit
        """
    )
    suspend fun browseCurated(limit: Int = 60): List<CatalogFoodWithDefaultPortionRow>

    @Query(
        """
        SELECT
            c.id,
            c.name,
            c.brand,
            c.kcal_per_100g,
            c.protein_per_100g,
            c.carbs_per_100g,
            c.fat_per_100g,
            p.unit_label AS default_unit_label,
            p.grams_per_unit AS default_grams_per_unit,
            p.default_quantity AS default_quantity
        FROM catalog_foods c
        LEFT JOIN catalog_food_portions p ON p.catalog_food_id = c.id AND p.sort_order = 0
        WHERE c.id < 90000000
        ORDER BY c.id ASC
        LIMIT :limit
        """
    )
    suspend fun browseNonCurated(limit: Int = 60): List<CatalogFoodWithDefaultPortionRow>

    suspend fun browseCuratedFirst(limit: Int = 60): List<CatalogFoodWithDefaultPortionRow> {
        val curated = browseCurated(limit)
        if (curated.size >= limit) return curated
        val remaining = limit - curated.size
        return curated + browseNonCurated(remaining)
    }

    @Query(
        """
        SELECT
            c.id,
            c.name,
            c.brand,
            c.kcal_per_100g,
            c.protein_per_100g,
            c.carbs_per_100g,
            c.fat_per_100g,
            p.unit_label AS default_unit_label,
            p.grams_per_unit AS default_grams_per_unit,
            p.default_quantity AS default_quantity
        FROM catalog_foods c
        LEFT JOIN catalog_food_portions p ON p.catalog_food_id = c.id AND p.sort_order = 0
        WHERE c.id = :id
        LIMIT 1
        """
    )
    suspend fun getById(id: Long): CatalogFoodWithDefaultPortionRow?

    @Query(
        """
        SELECT
            c.id,
            c.name,
            c.brand,
            c.kcal_per_100g,
            c.protein_per_100g,
            c.carbs_per_100g,
            c.fat_per_100g,
            p.unit_label AS default_unit_label,
            p.grams_per_unit AS default_grams_per_unit,
            p.default_quantity AS default_quantity
        FROM catalog_foods c
        LEFT JOIN catalog_food_portions p ON p.catalog_food_id = c.id AND p.sort_order = 0
        WHERE c.id IN (:ids)
        """
    )
    suspend fun getByIds(ids: List<Long>): List<CatalogFoodWithDefaultPortionRow>

    @Query(
        """
        SELECT * FROM catalog_food_portions
        WHERE catalog_food_id = :catalogFoodId
        ORDER BY sort_order ASC
        """
    )
    suspend fun getPortionsForFood(catalogFoodId: Long): List<CatalogPortionEntity>

    @Query(
        """
        SELECT * FROM catalog_food_portions
        WHERE catalog_food_id IN (:catalogFoodIds)
        ORDER BY catalog_food_id ASC, sort_order ASC
        """
    )
    suspend fun getPortionsForFoods(catalogFoodIds: List<Long>): List<CatalogPortionEntity>

    @Query("SELECT COUNT(*) FROM catalog_foods")
    suspend fun countFoods(): Long
}
