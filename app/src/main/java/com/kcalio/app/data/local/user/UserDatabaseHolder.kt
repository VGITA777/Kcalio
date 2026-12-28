package com.kcalio.app.data.local.user

import android.content.Context
import androidx.room3.Room
import androidx.room3.RoomDatabase
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

object UserDatabaseHolder {

    private const val DATABASE_NAME = "user.db"

    private val mutex = Mutex()

    @Volatile
    private var instance: UserDatabase? = null

    suspend fun getDatabase(context: Context): UserDatabase {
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
