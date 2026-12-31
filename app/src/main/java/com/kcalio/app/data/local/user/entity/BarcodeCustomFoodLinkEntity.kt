package com.kcalio.app.data.local.user.entity

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.ForeignKey
import androidx.room3.Index
import androidx.room3.PrimaryKey

@Entity(
    tableName = "barcode_custom_food_links",
    foreignKeys = [
        ForeignKey(
            entity = BarcodeProductEntity::class,
            parentColumns = ["barcode"],
            childColumns = ["barcode"],
            onUpdate = ForeignKey.NO_ACTION,
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = CustomFoodEntity::class,
            parentColumns = ["id"],
            childColumns = ["custom_food_id"],
            onUpdate = ForeignKey.NO_ACTION,
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(
            name = "idx_barcode_custom_food_links_food_id",
            value = ["custom_food_id", "barcode"],
        ),
    ],
)
data class BarcodeCustomFoodLinkEntity(
    @PrimaryKey
    @ColumnInfo(name = "barcode")
    val barcode: String,
    @ColumnInfo(name = "custom_food_id")
    val customFoodId: Long,
)
