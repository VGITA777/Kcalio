package com.kcalio.app.data.local.user

import android.content.Context
import androidx.room3.Room
import androidx.room3.RoomDatabase
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

object UserDatabaseHolder {

    const val DATABASE_NAME = "user.db"
    const val USER_DB_IDENTITY_HASH = "46c0472a59be1462aeb5c20afb4aa53e"
    const val USER_DB_SCHEMA_VERSION = 1

    private val mutex = Mutex()

    @Volatile
    private var instance: UserDatabase? = null

    suspend fun getDatabase(context: Context): UserDatabase {
        instance?.let { return it }
        return mutex.withLock {
            instance ?: run {
                val appContext = context.applicationContext
                recoverPendingRestoreAndSweepOrphans(
                    dbFile = appContext.getDatabasePath(DATABASE_NAME),
                    cacheDir = appContext.cacheDir,
                )
                buildRuntimeDatabase(appContext).also { created ->
                    instance = created
                }
            }
        }
    }

    suspend fun closeDatabase() {
        mutex.withLock {
            instance?.close()
            instance = null
        }
    }

    suspend fun reopenDatabase(context: Context): UserDatabase {
        val appContext = context.applicationContext
        return mutex.withLock {
            instance ?: buildRuntimeDatabase(appContext).also { created ->
                instance = created
            }
        }
    }

    suspend fun <T> withDatabaseSwapLock(block: suspend () -> T): T {
        return mutex.withLock {
            block()
        }
    }

    suspend fun <T> withDatabaseSwapLock(
        context: Context,
        block: suspend (
            liveDbFile: File,
            currentDb: UserDatabase?,
            closeCurrent: suspend () -> Unit,
            reopen: suspend () -> UserDatabase,
        ) -> T,
    ): T {
        val appContext = context.applicationContext
        val liveDbFile = appContext.getDatabasePath(DATABASE_NAME)
        return mutex.withLock {
            val closeCurrent: suspend () -> Unit = {
                instance?.close()
                instance = null
            }
            val reopen: suspend () -> UserDatabase = {
                instance ?: buildRuntimeDatabase(appContext).also { created ->
                    instance = created
                }
            }
            block(liveDbFile, instance, closeCurrent, reopen)
        }
    }

    internal fun recoverPendingRestoreAndSweepOrphans(
        dbFile: File,
        cacheDir: File?,
    ) {
        val parentDir = dbFile.parentFile
        if (parentDir != null) {
            val dbName = dbFile.name
            val markerFile = File(parentDir, "$dbName.restore_in_progress")
            val rollbackFile = File(parentDir, "$dbName.rollback")
            val stagingFile = File(parentDir, "$dbName.staging")

            if (markerFile.exists()) {
                if (rollbackFile.exists()) {
                    listOf(
                        File(parentDir, "$dbName-wal"),
                        File(parentDir, "$dbName-shm"),
                        File(parentDir, "$dbName-journal"),
                    ).forEach { sidecar ->
                        if (sidecar.exists()) {
                            sidecar.delete()
                        }
                    }
                    moveAtomicallyOrReplace(rollbackFile.toPath(), dbFile.toPath())
                    if (markerFile.exists()) markerFile.delete()
                    if (stagingFile.exists()) stagingFile.delete()
                } else {
                    markerFile.delete()
                }
            }

            if (stagingFile.exists()) {
                stagingFile.delete()
            }
            if (rollbackFile.exists()) {
                rollbackFile.delete()
            }
        }

        if (cacheDir != null) {
            val backupTmpDir = File(cacheDir, "backup_tmp")
            if (backupTmpDir.exists() && backupTmpDir.isDirectory) {
                backupTmpDir.listFiles()?.forEach { orphan ->
                    orphan.deleteRecursively()
                }
            }
        }
    }

    private fun moveAtomicallyOrReplace(source: Path, target: Path) {
        try {
            Files.move(
                source,
                target,
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING,
            )
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(
                source,
                target,
                StandardCopyOption.REPLACE_EXISTING,
            )
        }
    }

    fun createInMemoryUserDatabaseForTest(): UserDatabase {
        return Room.inMemoryDatabaseBuilder<UserDatabase>(
            factory = { UserDatabase_Impl() },
        )
            .setDriver(BusyTimeoutSQLiteDriver(BundledSQLiteDriver()))
            .build()
    }

    fun createFileUserDatabaseForTest(dbPath: String): UserDatabase {
        return Room.databaseBuilder<UserDatabase>(
            name = dbPath,
            factory = { UserDatabase_Impl() },
        )
            .setDriver(BusyTimeoutSQLiteDriver(BundledSQLiteDriver()))
            .setJournalMode(RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING)
            .build()
    }

    private fun buildRuntimeDatabase(appContext: Context): UserDatabase {
        return Room.databaseBuilder<UserDatabase>(
            context = appContext,
            name = DATABASE_NAME,
            factory = { UserDatabase_Impl() },
        )
            .setDriver(BusyTimeoutSQLiteDriver(BundledSQLiteDriver()))
            .setJournalMode(RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING)
            .build()
    }
}
