package com.kcalio.app.data.local.backup

import android.content.ContentResolver
import android.net.Uri
import androidx.room3.useReaderConnection
import androidx.room3.useWriterConnection
import com.kcalio.app.data.local.user.UserDatabase
import com.kcalio.app.data.local.user.UserDatabaseHolder
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

class WalSafeSqliteBackupManager(
    private val liveDbFileProvider: () -> File,
    private val cacheDirProvider: () -> File,
    private val databaseProvider: suspend () -> UserDatabase,
    private val swapLockRunner: suspend (
        suspend (
            currentDb: UserDatabase?,
            closeCurrent: suspend () -> Unit,
            reopen: suspend () -> UserDatabase,
        ) -> RestoreResult,
    ) -> RestoreResult,
    private val onDatabaseRestored: suspend () -> Unit,
    private val contentResolver: ContentResolver? = null,
    private val validator: SqliteRestoreValidator = SqliteRestoreValidator(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {

    suspend fun exportSqliteBackup(destinationUri: Uri): BackupResult {
        val resolver = contentResolver
            ?: return BackupResult.Failure("ContentResolver is unavailable.")
        return withContext(ioDispatcher) {
            withVacuumedBackupFile { tempFile ->
                val stream = resolver.openOutputStream(destinationUri, "wt")
                    ?: return@withVacuumedBackupFile BackupResult.Failure(
                        "Could not open backup destination for writing.",
                    )
                stream.use { output ->
                    FileInputStream(tempFile).use { input ->
                        input.copyTo(output)
                    }
                    output.flush()
                }
                BackupResult.Success
            }
        }
    }

    suspend fun exportSqliteBackupToStream(output: OutputStream): BackupResult {
        return withContext(ioDispatcher) {
            withVacuumedBackupFile { tempFile ->
                FileInputStream(tempFile).use { input ->
                    input.copyTo(output)
                }
                output.flush()
                BackupResult.Success
            }
        }
    }

    suspend fun restoreSqliteBackup(sourceUri: Uri): RestoreResult {
        val resolver = contentResolver
            ?: return RestoreResult.Failure("ContentResolver is unavailable.")
        return withContext(ioDispatcher) {
            val stream = try {
                resolver.openInputStream(sourceUri)
            } catch (t: Throwable) {
                return@withContext RestoreResult.Failure(
                    "Could not open selected backup file: ${t.message ?: t::class.simpleName}",
                    t,
                )
            } ?: return@withContext RestoreResult.Failure("Could not open selected backup file.")

            stream.use { input ->
                restoreSqliteBackupFromStream(input)
            }
        }
    }

    suspend fun restoreSqliteBackupFromStream(input: InputStream): RestoreResult {
        val liveDbFile = liveDbFileProvider()
        val parentDir = liveDbFile.parentFile
            ?: return RestoreResult.Failure("Database parent directory is unavailable.")
        val dbName = liveDbFile.name
        val stagingFile = File(parentDir, "$dbName.staging")
        val rollbackFile = File(parentDir, "$dbName.rollback")
        val markerFile = File(parentDir, "$dbName.restore_in_progress")

        val stageValidation = withContext(ioDispatcher) {
            try {
                if (!parentDir.exists() && !parentDir.mkdirs()) {
                    return@withContext RestoreResult.Failure("Could not create database directory.")
                }
                if (stagingFile.exists() && !stagingFile.delete()) {
                    return@withContext RestoreResult.Failure("Could not clear stale staging file.")
                }
                FileOutputStream(stagingFile).use { output ->
                    input.copyTo(output)
                    output.flush()
                    try {
                        output.fd.sync()
                    } catch (_: Throwable) {
                        // Best-effort fsync.
                    }
                }
                when (val validation = validator.validateStagingFile(stagingFile)) {
                    is SqliteValidationResult.Valid -> null
                    is SqliteValidationResult.Invalid -> {
                        stagingFile.delete()
                        RestoreResult.Failure(validation.reason, validation.cause)
                    }
                }
            } catch (ce: CancellationException) {
                stagingFile.delete()
                throw ce
            } catch (t: Throwable) {
                stagingFile.delete()
                RestoreResult.Failure(
                    "Failed to stage SQLite backup: ${t.message ?: t::class.simpleName}",
                    t,
                )
            }
        }
        if (stageValidation != null) {
            return stageValidation
        }

        // Perform critical database swap & post-swap cleanup non-cancellably.
        val swapResult = withContext(NonCancellable + ioDispatcher) {
            val result = swapLockRunner { currentDb, closeCurrent, reopen ->
                var markerCreated = false
                try {
                    // VACUUM INTO fails if target file already exists; delete stale rollback first.
                    if (rollbackFile.exists() && !rollbackFile.delete()) {
                        return@swapLockRunner RestoreResult.Failure(
                            "Could not remove stale rollback snapshot.",
                        )
                    }

                    if (liveDbFile.exists()) {
                        createRollbackSnapshot(
                            liveDbFile = liveDbFile,
                            rollbackFile = rollbackFile,
                            currentDb = currentDb,
                        )
                        val rollbackHeader = validator.validateStandaloneNonWalHeader(rollbackFile)
                        if (rollbackHeader is SqliteValidationResult.Invalid) {
                            rollbackFile.delete()
                            return@swapLockRunner RestoreResult.Failure(
                                "Rollback snapshot failed header validation: ${rollbackHeader.reason}",
                                rollbackHeader.cause,
                            )
                        }
                    }

                    markerFile.writeText("restore_in_progress:${System.currentTimeMillis()}\n")
                    markerCreated = true

                    closeCurrent()
                    purgeSidecars(parentDir, dbName)

                    moveAtomicallyOrReplace(stagingFile.toPath(), liveDbFile.toPath())

                    val reopened = reopen()
                    verifyReopenedDatabase(reopened)

                    if (markerFile.exists()) markerFile.delete()
                    if (rollbackFile.exists()) rollbackFile.delete()
                    if (stagingFile.exists()) stagingFile.delete()

                    RestoreResult.Success
                } catch (t: Throwable) {
                    if (stagingFile.exists()) stagingFile.delete()
                    if (markerCreated) {
                        val rollbackError = attemptRollback(
                            parentDir = parentDir,
                            dbName = dbName,
                            liveDbFile = liveDbFile,
                            rollbackFile = rollbackFile,
                            markerFile = markerFile,
                            closeCurrent = closeCurrent,
                            reopen = reopen,
                        )
                        val message = if (rollbackError == null) {
                            "Restore failed and rolled back cleanly: ${t.message ?: t::class.simpleName}"
                        } else {
                            "Restore failed (${t.message}) and rollback error occurred: ${rollbackError.message}"
                        }
                        RestoreResult.Failure(message, t)
                    } else {
                        if (rollbackFile.exists()) rollbackFile.delete()
                        RestoreResult.Failure(
                            "Restore failed before database swap: ${t.message ?: t::class.simpleName}",
                            t,
                        )
                    }
                }
            }

            if (result is RestoreResult.Success) {
                try {
                    onDatabaseRestored()
                    result
                } catch (t: Throwable) {
                    RestoreResult.Failure(
                        "Database restored, but post-restore refresh failed: ${t.message ?: t::class.simpleName}",
                        t,
                    )
                }
            } else {
                result
            }
        }

        return swapResult
    }

    private suspend fun withVacuumedBackupFile(
        consumer: suspend (File) -> BackupResult,
    ): BackupResult {
        val backupTmpDir = File(cacheDirProvider(), "backup_tmp")
        if (!backupTmpDir.exists() && !backupTmpDir.mkdirs()) {
            return BackupResult.Failure("Could not create temporary backup directory.")
        }
        val tempFile = File(backupTmpDir, "kcalio_backup_${UUID.randomUUID()}.sqlite")
        if (tempFile.exists()) {
            tempFile.delete()
        }
        return try {
            val db = databaseProvider()
            db.useWriterConnection { conn ->
                if (conn.inTransaction()) {
                    throw IllegalStateException("VACUUM INTO must run outside an active transaction.")
                }
                conn.usePrepared("VACUUM INTO ?") { stmt ->
                    stmt.bindText(1, tempFile.absolutePath)
                    stmt.step()
                }
            }
            when (val headerResult = validator.validateStandaloneNonWalHeader(tempFile)) {
                is SqliteValidationResult.Invalid -> {
                    BackupResult.Failure(
                        "Generated backup failed standalone SQLite header verification: ${headerResult.reason}",
                        headerResult.cause,
                    )
                }

                is SqliteValidationResult.Valid -> consumer(tempFile)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            BackupResult.Failure(
                "SQLite backup failed: ${t.message ?: t::class.simpleName}",
                t,
            )
        } finally {
            try {
                if (tempFile.exists()) {
                    tempFile.delete()
                }
            } catch (_: Throwable) {
                // Best-effort temp file cleanup.
            }
        }
    }

    private suspend fun createRollbackSnapshot(
        liveDbFile: File,
        rollbackFile: File,
        currentDb: UserDatabase?,
    ) {
        if (currentDb != null) {
            currentDb.useWriterConnection { conn ->
                if (conn.inTransaction()) {
                    throw IllegalStateException("VACUUM INTO rollback must run outside a transaction.")
                }
                conn.usePrepared("VACUUM INTO ?") { stmt ->
                    stmt.bindText(1, rollbackFile.absolutePath)
                    stmt.step()
                }
            }
        } else {
            validator.withConfinedConnection(liveDbFile) { conn ->
                if (conn.inTransaction()) {
                    throw IllegalStateException("VACUUM INTO rollback must run outside a transaction.")
                }
                conn.prepare("VACUUM INTO ?").use { stmt ->
                    stmt.bindText(1, rollbackFile.absolutePath)
                    stmt.step()
                }
            }
        }
    }

    private suspend fun verifyReopenedDatabase(reopened: UserDatabase) {
        val identityHash = reopened.useReaderConnection { conn ->
            conn.usePrepared("SELECT identity_hash FROM room_master_table WHERE id = 42") { stmt ->
                if (!stmt.step()) {
                    throw IllegalStateException("Reopened database is missing room_master_table row 42.")
                }
                stmt.getText(0)
            }
        }
        if (identityHash != UserDatabaseHolder.USER_DB_IDENTITY_HASH) {
            throw IllegalStateException("Reopened database identity hash mismatch: $identityHash")
        }

        reopened.useWriterConnection { conn ->
            conn.usePrepared("INSERT INTO `custom_foods_fts`(`custom_foods_fts`) VALUES('rebuild')") { stmt ->
                stmt.step()
            }
            conn.usePrepared("INSERT INTO `custom_foods_fts`(`custom_foods_fts`, rank) VALUES('integrity-check', 1)") { stmt ->
                stmt.step()
            }
            val integrityRows = conn.usePrepared("PRAGMA integrity_check;") { stmt ->
                buildList {
                    while (stmt.step()) {
                        add(stmt.getText(0))
                    }
                }
            }
            if (integrityRows.size != 1 || !integrityRows[0].equals("ok", ignoreCase = true)) {
                throw IllegalStateException(
                    "Reopened database integrity_check failed: ${integrityRows.take(5).joinToString("; ")}",
                )
            }
        }
    }

    private suspend fun attemptRollback(
        parentDir: File,
        dbName: String,
        liveDbFile: File,
        rollbackFile: File,
        markerFile: File,
        closeCurrent: suspend () -> Unit,
        reopen: suspend () -> UserDatabase,
    ): Throwable? {
        return try {
            try {
                closeCurrent()
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                // Best-effort close before rollback file move.
            }
            purgeSidecars(parentDir, dbName)
            if (rollbackFile.exists()) {
                moveAtomicallyOrReplace(rollbackFile.toPath(), liveDbFile.toPath())
                try {
                    @Suppress("UNUSED_VARIABLE")
                    val restoredDb = reopen()
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    // Rollback file is already restored on disk.
                }
            } else if (liveDbFile.exists()) {
                liveDbFile.delete()
            }
            if (markerFile.exists()) markerFile.delete()
            null
        } catch (t: Throwable) {
            t
        }
    }

    private fun purgeSidecars(parentDir: File, dbName: String) {
        listOf(
            File(parentDir, "$dbName-wal"),
            File(parentDir, "$dbName-shm"),
            File(parentDir, "$dbName-journal"),
        ).forEach { sidecar ->
            if (sidecar.exists() && !sidecar.delete()) {
                throw IllegalStateException("Failed to delete stale sidecar ${sidecar.name}.")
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
}
