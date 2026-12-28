package com.kcalio.app.data.local.user.dao

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query
import com.kcalio.app.data.local.user.entity.CatalogFavoriteEntity

@Dao
interface CatalogFavoriteDao {

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(entity: CatalogFavoriteEntity)

    @Query("DELETE FROM catalog_favorites WHERE catalog_food_id = :catalogFoodId")
    suspend fun deleteByCatalogFoodId(catalogFoodId: Long)

    @Query("SELECT EXISTS(SELECT 1 FROM catalog_favorites WHERE catalog_food_id = :catalogFoodId)")
    suspend fun isFavorite(catalogFoodId: Long): Boolean
}
