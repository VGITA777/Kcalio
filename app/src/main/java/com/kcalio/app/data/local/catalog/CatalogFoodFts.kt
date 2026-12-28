package com.kcalio.app.data.local.catalog

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.Fts5
import androidx.room3.FtsOptions

@Fts5(
    contentEntity = CatalogFoodEntity::class,
    contentRowId = "id",
    tokenizer = FtsOptions.TOKENIZER_UNICODE61,
    tokenizerArgs = ["remove_diacritics", "2"],
)
@Entity(tableName = "catalog_foods_fts")
data class CatalogFoodFts(
    @ColumnInfo(name = "name")
    val name: String,
    @ColumnInfo(name = "brand")
    val brand: String,
)
