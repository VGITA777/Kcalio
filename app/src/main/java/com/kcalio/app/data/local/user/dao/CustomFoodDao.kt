package com.kcalio.app.data.local.user.dao

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query
import com.kcalio.app.data.local.user.entity.CustomFoodEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface CustomFoodDao {

    @Query(
        """
        SELECT * FROM custom_foods
        WHERE deleted_at IS NULL
        ORDER BY is_favorite DESC, name COLLATE NOCASE ASC
        """
    )
    fun observeActiveCustomFoods(): Flow<List<CustomFoodEntity>>

    @Query(
        """
        SELECT * FROM custom_foods
        WHERE deleted_at IS NULL
        ORDER BY is_favorite DESC, name COLLATE NOCASE ASC
        """
    )
    suspend fun getActiveCustomFoods(): List<CustomFoodEntity>

    @Query(
        """
        SELECT * FROM custom_foods
        WHERE deleted_at IS NULL
        ORDER BY id ASC
        """
    )
    suspend fun getAllActiveOrderedById(): List<CustomFoodEntity>

    @Query(
        """
        SELECT * FROM custom_foods
        WHERE id = :id AND deleted_at IS NULL
        LIMIT 1
        """
    )
    suspend fun getActiveById(id: Long): CustomFoodEntity?

    @Query(
        """
        SELECT * FROM custom_foods
        WHERE id IN (:ids) AND deleted_at IS NULL
        """
    )
    suspend fun getActiveByIds(ids: List<Long>): List<CustomFoodEntity>

    @Query(
        """
        SELECT cf.* FROM custom_foods_fts
        CROSS JOIN custom_foods cf ON cf.id = custom_foods_fts.rowid
        WHERE custom_foods_fts MATCH :sanitizedQuery
          AND cf.deleted_at IS NULL
        ORDER BY bm25(custom_foods_fts, 10.0, 1.0) ASC, cf.name COLLATE NOCASE ASC
        """
    )
    suspend fun searchFts(sanitizedQuery: String): List<CustomFoodEntity>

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
            default_serving_label = :defaultServingLabel,
            default_serving_grams = :defaultServingGrams,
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
        defaultServingLabel: String,
        defaultServingGrams: Double,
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
}
