package com.kcalio.app.data.local.user.entity

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.ForeignKey
import androidx.room3.Index
import androidx.room3.PrimaryKey

@Entity(
    tableName = "barcode_product_portions",
    foreignKeys = [
        ForeignKey(
            entity = BarcodeProductEntity::class,
            parentColumns = ["barcode"],
            childColumns = ["barcode"],
            onUpdate = ForeignKey.NO_ACTION,
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(
            name = "idx_barcode_product_portions_barcode_sort",
            value = ["barcode", "sort_order"],
            unique = true,
        ),
    ],
)
data class BarcodeProductPortionEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "id")
    val id: Long = 0L,
    @ColumnInfo(name = "barcode")
    val barcode: String,
    @ColumnInfo(name = "unit_label")
    val unitLabel: String,
    @ColumnInfo(name = "grams_per_unit")
    val gramsPerUnit: Double,
    @ColumnInfo(name = "default_quantity", defaultValue = "1.0")
    val defaultQuantity: Double = 1.0,
    @ColumnInfo(name = "sort_order", defaultValue = "0")
    val sortOrder: Int = 0,
)
