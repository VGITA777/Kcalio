package com.kcalio.app.data.local.catalog

import android.content.Context
import androidx.annotation.VisibleForTesting
import androidx.room3.Room
import androidx.room3.RoomDatabase
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

object CatalogDatabaseHolder {

    private const val DATABASE_NAME = "catalog.db"
    private const val ASSET_PATH = "databases/catalog.db"
    private const val STAMP_FILE_NAME = "catalog_asset_revision.txt"

    /**
     * Increment whenever the bundled read-only `assets/databases/catalog.db` content
     * is updated so existing app installs automatically refresh their local read-only copy.
     */
    internal const val CATALOG_CONTENT_REVISION = 3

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

    @VisibleForTesting(otherwise = VisibleForTesting.NONE)
    internal fun createFileCatalogDatabaseForTest(dbPath: String): CatalogDatabase {
        return Room.databaseBuilder<CatalogDatabase>(
            name = dbPath,
            factory = { CatalogDatabase_Impl() },
        )
            .setDriver(ReadOnlyCatalogSQLiteDriver(BundledSQLiteDriver()))
            .setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
            .build()
    }

    internal fun invalidateStaleCatalogCopyIfNeeded(
        dbFile: File,
        stampFile: File,
        expectedRevision: Int = CATALOG_CONTENT_REVISION,
    ): Boolean {
        val currentRevision = runCatching { stampFile.readText().trim().toIntOrNull() }.getOrNull()
        if (currentRevision == expectedRevision && dbFile.isFile) {
            return false
        }
        val parent = dbFile.parentFile
        if (parent != null) {
            listOf(
                dbFile,
                File(parent, "${dbFile.name}-wal"),
                File(parent, "${dbFile.name}-shm"),
                File(parent, "${dbFile.name}-journal"),
                File(parent, "${dbFile.name}.lck"),
            ).forEach { candidate ->
                if (candidate.exists()) {
                    candidate.delete()
                }
            }
        }
        return true
    }

    private fun buildRuntimeDatabase(appContext: Context): CatalogDatabase {
        val dbFile = appContext.getDatabasePath(DATABASE_NAME)
        val stampFile = File(appContext.noBackupFilesDir, STAMP_FILE_NAME)
        val needsStampUpdate = invalidateStaleCatalogCopyIfNeeded(dbFile, stampFile)

        val database = Room.databaseBuilder<CatalogDatabase>(
            context = appContext,
            name = DATABASE_NAME,
            factory = { CatalogDatabase_Impl() },
        )
            .createFromAsset(ASSET_PATH)
            .setDriver(ReadOnlyCatalogSQLiteDriver(BundledSQLiteDriver()))
            .setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
            .build()

        if (needsStampUpdate) {
            try {
                stampFile.parentFile?.mkdirs()
                stampFile.writeText(CATALOG_CONTENT_REVISION.toString())
            } catch (_: Throwable) {
                // Best-effort revision stamp; next launch will safely re-verify.
            }
        }
        return database
    }
}
