package com.kcalio.app.data.local.user.entity

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.PrimaryKey

@Entity(tableName = "catalog_favorites")
data class CatalogFavoriteEntity(
    @PrimaryKey
    @ColumnInfo(name = "catalog_food_id")
    val catalogFoodId: Long,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
)
