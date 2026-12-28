package com.kcalio.app.data.local.catalog

import androidx.room3.Database
import androidx.room3.RoomDatabase

@Database(
    entities = [
        CatalogFoodEntity::class,
        CatalogPortionEntity::class,
        CatalogFoodFts::class,
    ],
    version = 2,
    exportSchema = true,
)
abstract class CatalogDatabase : RoomDatabase() {
    abstract fun catalogDao(): CatalogDao
}
