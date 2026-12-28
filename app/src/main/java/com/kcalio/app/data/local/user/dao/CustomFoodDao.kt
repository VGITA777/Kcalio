package com.kcalio.app.data.local.user.dao

import androidx.room3.ColumnInfo
import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query
import com.kcalio.app.data.local.user.entity.CustomFoodEntity
import com.kcalio.app.data.local.user.entity.CustomFoodPortionEntity
import kotlinx.coroutines.flow.Flow

data class CustomFoodWithDefaultPortionRow(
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
    @ColumnInfo(name = "is_favorite")
    val isFavorite: Boolean,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
    @ColumnInfo(name = "deleted_at")
    val deletedAt: Long?,
    @ColumnInfo(name = "default_unit_label")
    val defaultUnitLabel: String?,
    @ColumnInfo(name = "default_grams_per_unit")
    val defaultGramsPerUnit: Double?,
    @ColumnInfo(name = "default_quantity")
    val defaultQuantity: Double?,
)

@Dao
interface CustomFoodDao {

    @Query(
        """
        SELECT
            cf.id,
            cf.name,
            cf.brand,
            cf.kcal_per_100g,
            cf.protein_per_100g,
            cf.carbs_per_100g,
            cf.fat_per_100g,
            cf.is_favorite,
            cf.created_at,
            cf.updated_at,
            cf.deleted_at,
            p.unit_label AS default_unit_label,
            p.grams_per_unit AS default_grams_per_unit,
            p.default_quantity AS default_quantity
        FROM custom_foods cf
        LEFT JOIN custom_food_portions p ON p.custom_food_id = cf.id AND p.sort_order = 0
        WHERE cf.deleted_at IS NULL
        ORDER BY cf.is_favorite DESC, cf.name COLLATE NOCASE ASC
        """
    )
    fun observeActiveCustomFoods(): Flow<List<CustomFoodWithDefaultPortionRow>>

    @Query(
        """
        SELECT
            cf.id,
            cf.name,
            cf.brand,
            cf.kcal_per_100g,
            cf.protein_per_100g,
            cf.carbs_per_100g,
            cf.fat_per_100g,
            cf.is_favorite,
            cf.created_at,
            cf.updated_at,
            cf.deleted_at,
            p.unit_label AS default_unit_label,
            p.grams_per_unit AS default_grams_per_unit,
            p.default_quantity AS default_quantity
        FROM custom_foods cf
        LEFT JOIN custom_food_portions p ON p.custom_food_id = cf.id AND p.sort_order = 0
        WHERE cf.deleted_at IS NULL
        ORDER BY cf.is_favorite DESC, cf.name COLLATE NOCASE ASC
        """
    )
    suspend fun getActiveCustomFoods(): List<CustomFoodWithDefaultPortionRow>

    @Query(
        """
        SELECT
            cf.id,
            cf.name,
            cf.brand,
            cf.kcal_per_100g,
            cf.protein_per_100g,
            cf.carbs_per_100g,
            cf.fat_per_100g,
            cf.is_favorite,
            cf.created_at,
            cf.updated_at,
            cf.deleted_at,
            p.unit_label AS default_unit_label,
            p.grams_per_unit AS default_grams_per_unit,
            p.default_quantity AS default_quantity
        FROM custom_foods cf
        LEFT JOIN custom_food_portions p ON p.custom_food_id = cf.id AND p.sort_order = 0
        WHERE cf.deleted_at IS NULL
        ORDER BY cf.id ASC
        """
    )
    suspend fun getAllActiveOrderedById(): List<CustomFoodWithDefaultPortionRow>

    @Query(
        """
        SELECT
            cf.id,
            cf.name,
            cf.brand,
            cf.kcal_per_100g,
            cf.protein_per_100g,
            cf.carbs_per_100g,
            cf.fat_per_100g,
            cf.is_favorite,
            cf.created_at,
            cf.updated_at,
            cf.deleted_at,
            p.unit_label AS default_unit_label,
            p.grams_per_unit AS default_grams_per_unit,
            p.default_quantity AS default_quantity
        FROM custom_foods cf
        LEFT JOIN custom_food_portions p ON p.custom_food_id = cf.id AND p.sort_order = 0
        WHERE cf.id = :id AND cf.deleted_at IS NULL
        LIMIT 1
        """
    )
    suspend fun getActiveById(id: Long): CustomFoodWithDefaultPortionRow?

    @Query(
        """
        SELECT
            cf.id,
            cf.name,
            cf.brand,
            cf.kcal_per_100g,
            cf.protein_per_100g,
            cf.carbs_per_100g,
            cf.fat_per_100g,
            cf.is_favorite,
            cf.created_at,
            cf.updated_at,
            cf.deleted_at,
            p.unit_label AS default_unit_label,
            p.grams_per_unit AS default_grams_per_unit,
            p.default_quantity AS default_quantity
        FROM custom_foods cf
        LEFT JOIN custom_food_portions p ON p.custom_food_id = cf.id AND p.sort_order = 0
        WHERE cf.id IN (:ids) AND cf.deleted_at IS NULL
        """
    )
    suspend fun getActiveByIds(ids: List<Long>): List<CustomFoodWithDefaultPortionRow>

    @Query(
        """
        SELECT
            cf.id,
            cf.name,
            cf.brand,
            cf.kcal_per_100g,
            cf.protein_per_100g,
            cf.carbs_per_100g,
            cf.fat_per_100g,
            cf.is_favorite,
            cf.created_at,
            cf.updated_at,
            cf.deleted_at,
            p.unit_label AS default_unit_label,
            p.grams_per_unit AS default_grams_per_unit,
            p.default_quantity AS default_quantity
        FROM custom_foods_fts
        CROSS JOIN custom_foods cf ON cf.id = custom_foods_fts.rowid
        LEFT JOIN custom_food_portions p ON p.custom_food_id = cf.id AND p.sort_order = 0
        WHERE custom_foods_fts MATCH :sanitizedQuery
          AND cf.deleted_at IS NULL
        ORDER BY bm25(custom_foods_fts, 10.0, 1.0) ASC, cf.name COLLATE NOCASE ASC
        """
    )
    suspend fun searchFts(sanitizedQuery: String): List<CustomFoodWithDefaultPortionRow>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: CustomFoodEntity): Long

    @Query(
        """
        UPDATE custom_foods
        SET name = :name,
            brand = :brand,
            kcal_per_100g = :kcalPer100g,
            protein_per_100g = :proteinPer100g,
            carbs_per_100g = :carbsPer100g,
            fat_per_100g = :fatPer100g,
            updated_at = :updatedAt
        WHERE id = :id AND deleted_at IS NULL
        """
    )
    suspend fun updateActive(
        id: Long,
        name: String,
        brand: String,
        kcalPer100g: Double,
        proteinPer100g: Double,
        carbsPer100g: Double,
        fatPer100g: Double,
        updatedAt: Long,
    ): Int

    @Query(
        """
        UPDATE custom_foods
        SET is_favorite = :isFavorite,
            updated_at = :updatedAt
        WHERE id = :id AND deleted_at IS NULL
        """
    )
    suspend fun setFavorite(id: Long, isFavorite: Boolean, updatedAt: Long): Int

    @Query(
        """
        UPDATE custom_foods
        SET deleted_at = :deletedAt,
            updated_at = :deletedAt
        WHERE id = :id AND deleted_at IS NULL
        """
    )
    suspend fun softDelete(id: Long, deletedAt: Long): Int

    @Query("DELETE FROM custom_foods WHERE id = :id")
    suspend fun hardDelete(id: Long): Int

    @Query(
        """
        SELECT * FROM custom_food_portions
        WHERE custom_food_id = :customFoodId
        ORDER BY sort_order ASC
        """
    )
    suspend fun getPortionsForFood(customFoodId: Long): List<CustomFoodPortionEntity>

    @Query(
        """
        SELECT * FROM custom_food_portions
        WHERE custom_food_id IN (:customFoodIds)
        ORDER BY custom_food_id ASC, sort_order ASC
        """
    )
    suspend fun getPortionsForFoods(customFoodIds: List<Long>): List<CustomFoodPortionEntity>

    @Query(
        """
        SELECT p.* FROM custom_food_portions p
        INNER JOIN custom_foods cf ON cf.id = p.custom_food_id
        WHERE cf.deleted_at IS NULL
        ORDER BY p.custom_food_id ASC, p.sort_order ASC
        """
    )
    fun observeAllActivePortions(): Flow<List<CustomFoodPortionEntity>>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertPortions(portions: List<CustomFoodPortionEntity>)

    @Query("DELETE FROM custom_food_portions WHERE custom_food_id = :customFoodId")
    suspend fun deletePortionsByFoodId(customFoodId: Long)
}
