package com.kcalio.app.data.local.user

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL

class BusyTimeoutSQLiteDriver(
    private val delegate: SQLiteDriver = BundledSQLiteDriver(),
    private val busyTimeoutMs: Long = DEFAULT_BUSY_TIMEOUT_MS,
) : SQLiteDriver {

    init {
        require(busyTimeoutMs >= 0L) { "busyTimeoutMs must be non-negative, got $busyTimeoutMs" }
    }

    override val hasConnectionPool: Boolean
        get() = delegate.hasConnectionPool

    override fun open(fileName: String): SQLiteConnection {
        val connection = delegate.open(fileName)
        try {
            if (connection.inTransaction()) {
                throw IllegalStateException(
                    "SQLite connection opened already inside a transaction; cannot configure PRAGMAs safely."
                )
            }
            connection.execSQL("PRAGMA busy_timeout = $busyTimeoutMs;")
            connection.execSQL("PRAGMA foreign_keys = ON;")
        } catch (t: Throwable) {
            try {
                connection.close()
            } catch (_: Throwable) {
                // Preserve original pragma/configuration exception.
            }
            throw t
        }
        return connection
    }

    companion object {
        const val DEFAULT_BUSY_TIMEOUT_MS: Long = 5000L
    }
}
