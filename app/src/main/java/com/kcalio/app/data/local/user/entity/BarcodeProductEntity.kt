package com.kcalio.app.data.local.user.entity

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.Index
import androidx.room3.PrimaryKey

@Entity(
    tableName = "barcode_products",
    indices = [
        Index(
            name = "idx_barcode_products_last_scanned",
            value = ["last_scanned_at", "barcode"],
            orders = [Index.Order.DESC, Index.Order.ASC],
        ),
    ],
)
data class BarcodeProductEntity(
    @PrimaryKey
    @ColumnInfo(name = "barcode")
    val barcode: String,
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
    @ColumnInfo(name = "source")
    val source: String,
    @ColumnInfo(name = "cached_at")
    val cachedAt: Long,
    @ColumnInfo(name = "last_scanned_at")
    val lastScannedAt: Long,
)
