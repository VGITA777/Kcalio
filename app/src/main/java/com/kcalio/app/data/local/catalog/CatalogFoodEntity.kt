package com.kcalio.app.data.local.catalog

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.Index
import androidx.room3.PrimaryKey

@Entity(
    tableName = "catalog_foods",
    indices = [
        Index(
            name = "idx_catalog_foods_name",
            value = ["name"],
        ),
    ],
)
data class CatalogFoodEntity(
    @PrimaryKey(autoGenerate = false)
    @ColumnInfo(name = "id")
    val id: Long,
    @ColumnInfo(name = "name", collate = ColumnInfo.NOCASE)
    val name: String,
    @ColumnInfo(name = "brand", defaultValue = "''")
    val brand: String = "",
    @ColumnInfo(name = "kcal_per_100g")
    val kcalPer100g: Double,
    @ColumnInfo(name = "protein_per_100g")
    val proteinPer100g: Double,
    @ColumnInfo(name = "carbs_per_100g")
    val carbsPer100g: Double,
    @ColumnInfo(name = "fat_per_100g")
    val fatPer100g: Double,
    @ColumnInfo(name = "default_serving_label", defaultValue = "'100g'")
    val defaultServingLabel: String = "100g",
    @ColumnInfo(name = "default_serving_grams", defaultValue = "100.0")
    val defaultServingGrams: Double = 100.0,
)
