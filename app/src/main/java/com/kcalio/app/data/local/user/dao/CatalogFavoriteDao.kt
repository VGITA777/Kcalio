package com.kcalio.app.data.local.user.dao

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query
import com.kcalio.app.data.local.user.entity.CatalogFavoriteEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface CatalogFavoriteDao {

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(entity: CatalogFavoriteEntity)

    @Query("DELETE FROM catalog_favorites WHERE catalog_food_id = :catalogFoodId")
    suspend fun deleteByCatalogFoodId(catalogFoodId: Long)

    @Query("SELECT EXISTS(SELECT 1 FROM catalog_favorites WHERE catalog_food_id = :catalogFoodId)")
    suspend fun isFavorite(catalogFoodId: Long): Boolean

    @Query("SELECT catalog_food_id FROM catalog_favorites ORDER BY created_at DESC")
    fun observeFavoriteIds(): Flow<List<Long>>

    @Query("SELECT catalog_food_id FROM catalog_favorites ORDER BY created_at DESC")
    suspend fun getFavoriteIds(): List<Long>

    @Query("SELECT * FROM catalog_favorites ORDER BY catalog_food_id ASC")
    suspend fun getAllFavorites(): List<CatalogFavoriteEntity>
}
