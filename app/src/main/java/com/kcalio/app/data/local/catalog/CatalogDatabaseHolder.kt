package com.kcalio.app.data.local.catalog

import android.content.Context
import androidx.room3.Room
import androidx.room3.RoomDatabase
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

object CatalogDatabaseHolder {

    private const val DATABASE_NAME = "catalog.db"
    private const val ASSET_PATH = "databases/catalog.db"

    private val mutex = Mutex()

    @Volatile
    private var instance: CatalogDatabase? = null

    suspend fun getDatabase(context: Context): CatalogDatabase {
        instance?.let { return it }
        return mutex.withLock {
            instance ?: buildRuntimeDatabase(context.applicationContext).also { created ->
                instance = created
            }
        }
    }

    suspend fun closeDatabase() {
        mutex.withLock {
            instance?.close()
            instance = null
        }
    }

    fun createFileCatalogDatabaseForTest(dbPath: String): CatalogDatabase {
        return Room.databaseBuilder<CatalogDatabase>(
            name = dbPath,
            factory = { CatalogDatabase_Impl() },
        )
            .setDriver(ReadOnlyCatalogSQLiteDriver(BundledSQLiteDriver()))
            .setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
            .build()
    }

    private fun buildRuntimeDatabase(appContext: Context): CatalogDatabase {
        return Room.databaseBuilder<CatalogDatabase>(
            context = appContext,
            name = DATABASE_NAME,
            factory = { CatalogDatabase_Impl() },
        )
            .createFromAsset(ASSET_PATH)
            .setDriver(ReadOnlyCatalogSQLiteDriver(BundledSQLiteDriver()))
            .setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
            .build()
    }
}
