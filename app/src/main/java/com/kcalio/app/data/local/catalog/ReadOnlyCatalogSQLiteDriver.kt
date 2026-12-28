package com.kcalio.app.data.local.catalog

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.driver.bundled.SQLITE_OPEN_READONLY

class ReadOnlyCatalogSQLiteDriver(
    private val delegate: BundledSQLiteDriver = BundledSQLiteDriver(),
) : SQLiteDriver {

    override val hasConnectionPool: Boolean
        get() = delegate.hasConnectionPool

    override fun open(fileName: String): SQLiteConnection =
        delegate.open(fileName, SQLITE_OPEN_READONLY)
}
