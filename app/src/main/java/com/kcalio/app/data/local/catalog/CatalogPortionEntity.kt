package com.kcalio.app.data.local.catalog

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.ForeignKey
import androidx.room3.Index
import androidx.room3.PrimaryKey

@Entity(
    tableName = "catalog_food_portions",
    foreignKeys = [
        ForeignKey(
            entity = CatalogFoodEntity::class,
            parentColumns = ["id"],
            childColumns = ["catalog_food_id"],
            onUpdate = ForeignKey.NO_ACTION,
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(
            name = "idx_catalog_food_portions_food_sort",
            value = ["catalog_food_id", "sort_order"],
            unique = true,
        ),
    ],
)
data class CatalogPortionEntity(
    @PrimaryKey(autoGenerate = false)
    @ColumnInfo(name = "id")
    val id: Long,
    @ColumnInfo(name = "catalog_food_id")
    val catalogFoodId: Long,
    @ColumnInfo(name = "unit_label")
    val unitLabel: String,
    @ColumnInfo(name = "grams_per_unit")
    val gramsPerUnit: Double,
    @ColumnInfo(name = "default_quantity", defaultValue = "1.0")
    val defaultQuantity: Double = 1.0,
    @ColumnInfo(name = "sort_order", defaultValue = "0")
    val sortOrder: Int = 0,
)
