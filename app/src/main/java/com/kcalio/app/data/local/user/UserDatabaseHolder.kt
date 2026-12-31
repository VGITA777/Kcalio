package com.kcalio.app.data.local.user

import android.content.Context
import androidx.annotation.VisibleForTesting
import androidx.room3.Room
import androidx.room3.RoomDatabase
import androidx.room3.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

object UserDatabaseHolder {

    const val DATABASE_NAME = "user.db"
    const val USER_DB_IDENTITY_HASH = "238e3fa3b3fc3f7074ec963255107e26"
    const val USER_DB_SCHEMA_VERSION = 3
    internal const val DEFAULT_AI_IMAGE_ORPHAN_MAX_AGE_MS = 60L * 60L * 1000L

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
        nowEpochMs: Long = System.currentTimeMillis(),
        aiImageMaxAgeMs: Long = DEFAULT_AI_IMAGE_ORPHAN_MAX_AGE_MS,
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

            val aiImagesDir = File(cacheDir, "ai_images")
            if (aiImagesDir.exists() && aiImagesDir.isDirectory) {
                aiImagesDir.listFiles()?.forEach { orphan ->
                    val lastModified = orphan.lastModified()
                    val ageMs = if (lastModified > 0L) nowEpochMs - lastModified else aiImageMaxAgeMs
                    if (ageMs >= aiImageMaxAgeMs) {
                        try {
                            orphan.deleteRecursively()
                        } catch (_: Exception) {
                            // Best-effort orphan cleanup.
                        }
                    }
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

    @VisibleForTesting(otherwise = VisibleForTesting.NONE)
    internal fun createInMemoryUserDatabaseForTest(): UserDatabase {
        return Room.inMemoryDatabaseBuilder<UserDatabase>(
            factory = { UserDatabase_Impl() },
        )
            .setDriver(BusyTimeoutSQLiteDriver(BundledSQLiteDriver()))
            .build()
    }

    private val DESTRUCTIVE_MIGRATION_1_TO_2 = object : Migration(1, 2) {
        override suspend fun migrate(connection: SQLiteConnection) {
            // 1. Drop FTS5 sync triggers (if any remain) and external-content FTS5 virtual table
            // BEFORE dropping its content table `custom_foods`.
            connection.execSQL("DROP TRIGGER IF EXISTS `room_fts_content_sync_custom_foods_fts_BEFORE_UPDATE`")
            connection.execSQL("DROP TRIGGER IF EXISTS `room_fts_content_sync_custom_foods_fts_BEFORE_DELETE`")
            connection.execSQL("DROP TRIGGER IF EXISTS `room_fts_content_sync_custom_foods_fts_AFTER_UPDATE`")
            connection.execSQL("DROP TRIGGER IF EXISTS `room_fts_content_sync_custom_foods_fts_AFTER_INSERT`")
            connection.execSQL("DROP TABLE IF EXISTS `custom_foods_fts`")

            // 2. Drop child FK tables before parent tables (PRAGMA foreign_keys = ON is active).
            connection.execSQL("DROP TABLE IF EXISTS `daily_goal_timeframe_plans`")
            connection.execSQL("DROP TABLE IF EXISTS `food_log_catalog_sources`")
            connection.execSQL("DROP TABLE IF EXISTS `food_log_custom_sources`")
            connection.execSQL("DROP TABLE IF EXISTS `food_log_portions`")
            connection.execSQL("DROP TABLE IF EXISTS `custom_food_portions`")
            connection.execSQL("DROP TABLE IF EXISTS `food_logs`")
            connection.execSQL("DROP TABLE IF EXISTS `custom_foods`")
            connection.execSQL("DROP TABLE IF EXISTS `catalog_favorites`")
            connection.execSQL("DROP TABLE IF EXISTS `daily_goals`")
            connection.execSQL("DROP TABLE IF EXISTS `weight_logs`")
            connection.execSQL("DROP TABLE IF EXISTS `ai_usage_logs`")

            // 3. Reset sqlite_sequence so AUTOINCREMENT IDs start cleanly at 1.
            val hasSqliteSequence = connection.prepare(
                "SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = 'sqlite_sequence'",
            ).use { stmt ->
                stmt.step()
            }
            if (hasSqliteSequence) {
                connection.execSQL("DELETE FROM `sqlite_sequence`")
            }

            // 4. Recreate clean v2 schema verbatim matching UserDatabase_Impl.createAllTables.
            // Room's onPostMigrate recreates the 4 FTS5 sync triggers and onValidateSchema verifies everything.
            connection.execSQL("CREATE TABLE IF NOT EXISTS `custom_foods` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL COLLATE NOCASE, `brand` TEXT NOT NULL DEFAULT '', `kcal_per_100g` REAL NOT NULL, `protein_per_100g` REAL NOT NULL, `carbs_per_100g` REAL NOT NULL, `fat_per_100g` REAL NOT NULL, `is_favorite` INTEGER NOT NULL DEFAULT 0, `created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, `deleted_at` INTEGER)")
            connection.execSQL("CREATE INDEX IF NOT EXISTS `idx_custom_foods_active_favorite` ON `custom_foods` (`deleted_at` ASC, `is_favorite` DESC, `name` ASC)")
            connection.execSQL("CREATE TABLE IF NOT EXISTS `custom_food_portions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `custom_food_id` INTEGER NOT NULL, `unit_label` TEXT NOT NULL, `grams_per_unit` REAL NOT NULL, `default_quantity` REAL NOT NULL DEFAULT 1.0, `sort_order` INTEGER NOT NULL DEFAULT 0, FOREIGN KEY(`custom_food_id`) REFERENCES `custom_foods`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
            connection.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `idx_custom_food_portions_food_sort` ON `custom_food_portions` (`custom_food_id`, `sort_order`)")
            connection.execSQL("CREATE VIRTUAL TABLE IF NOT EXISTS `custom_foods_fts` USING FTS5(`name`, `brand`, tokenize=`unicode61 remove_diacritics 2`, content=`custom_foods`, content_rowid=`id`)")
            connection.execSQL("CREATE TABLE IF NOT EXISTS `catalog_favorites` (`catalog_food_id` INTEGER NOT NULL, `created_at` INTEGER NOT NULL, PRIMARY KEY(`catalog_food_id`))")
            connection.execSQL("CREATE TABLE IF NOT EXISTS `food_logs` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `date_iso` TEXT NOT NULL, `meal_slot` TEXT NOT NULL, `food_name` TEXT NOT NULL, `grams` REAL NOT NULL, `kcal` REAL NOT NULL, `protein_g` REAL NOT NULL, `carbs_g` REAL NOT NULL, `fat_g` REAL NOT NULL, `ai_source` TEXT NOT NULL, `notes` TEXT NOT NULL DEFAULT '', `created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, `deleted_at` INTEGER)")
            connection.execSQL("CREATE INDEX IF NOT EXISTS `idx_food_logs_active_date` ON `food_logs` (`deleted_at`, `date_iso`, `created_at`)")
            connection.execSQL("CREATE TABLE IF NOT EXISTS `food_log_catalog_sources` (`food_log_id` INTEGER NOT NULL, `catalog_food_id` INTEGER NOT NULL, PRIMARY KEY(`food_log_id`), FOREIGN KEY(`food_log_id`) REFERENCES `food_logs`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
            connection.execSQL("CREATE INDEX IF NOT EXISTS `idx_food_log_catalog_sources_food_id` ON `food_log_catalog_sources` (`catalog_food_id`)")
            connection.execSQL("CREATE TABLE IF NOT EXISTS `food_log_custom_sources` (`food_log_id` INTEGER NOT NULL, `custom_food_id` INTEGER NOT NULL, PRIMARY KEY(`food_log_id`), FOREIGN KEY(`food_log_id`) REFERENCES `food_logs`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , FOREIGN KEY(`custom_food_id`) REFERENCES `custom_foods`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
            connection.execSQL("CREATE INDEX IF NOT EXISTS `idx_food_log_custom_sources_food_id` ON `food_log_custom_sources` (`custom_food_id`)")
            connection.execSQL("CREATE TABLE IF NOT EXISTS `food_log_portions` (`food_log_id` INTEGER NOT NULL, `quantity` REAL NOT NULL, `unit_label` TEXT NOT NULL, PRIMARY KEY(`food_log_id`), FOREIGN KEY(`food_log_id`) REFERENCES `food_logs`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
            connection.execSQL("CREATE TABLE IF NOT EXISTS `daily_goals` (`effective_date_iso` TEXT NOT NULL, `goal_mode` TEXT NOT NULL, `goal_direction` TEXT NOT NULL, `kcal_target` INTEGER NOT NULL, `protein_target_g` INTEGER NOT NULL, `carbs_target_g` INTEGER NOT NULL, `fat_target_g` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, PRIMARY KEY(`effective_date_iso`))")
            connection.execSQL("CREATE TABLE IF NOT EXISTS `daily_goal_timeframe_plans` (`effective_date_iso` TEXT NOT NULL, `target_weight_change_kg` REAL NOT NULL, `timeframe_weeks` INTEGER NOT NULL, PRIMARY KEY(`effective_date_iso`), FOREIGN KEY(`effective_date_iso`) REFERENCES `daily_goals`(`effective_date_iso`) ON UPDATE NO ACTION ON DELETE CASCADE )")
            connection.execSQL("CREATE TABLE IF NOT EXISTS `weight_logs` (`date_iso` TEXT NOT NULL, `weight_kg` REAL NOT NULL, `updated_at` INTEGER NOT NULL, `deleted_at` INTEGER, PRIMARY KEY(`date_iso`))")
            connection.execSQL("CREATE INDEX IF NOT EXISTS `idx_weight_logs_active_date` ON `weight_logs` (`deleted_at`, `date_iso`, `weight_kg`)")
            connection.execSQL("CREATE TABLE IF NOT EXISTS `ai_usage_logs` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `timestamp_epoch_ms` INTEGER NOT NULL, `engine` TEXT NOT NULL, `success` INTEGER NOT NULL)")
            connection.execSQL("CREATE INDEX IF NOT EXISTS `idx_ai_usage_engine_time` ON `ai_usage_logs` (`engine`, `timestamp_epoch_ms`, `success`)")
        }
    }

    internal val MIGRATION_2_3 = object : Migration(2, 3) {
        override suspend fun migrate(connection: SQLiteConnection) {
            connection.execSQL(
                "CREATE TABLE IF NOT EXISTS `barcode_products` (`barcode` TEXT NOT NULL, `name` TEXT NOT NULL COLLATE NOCASE, `brand` TEXT NOT NULL DEFAULT '', `kcal_per_100g` REAL NOT NULL, `protein_per_100g` REAL NOT NULL, `carbs_per_100g` REAL NOT NULL, `fat_per_100g` REAL NOT NULL, `source` TEXT NOT NULL, `cached_at` INTEGER NOT NULL, `last_scanned_at` INTEGER NOT NULL, PRIMARY KEY(`barcode`))",
            )
            connection.execSQL(
                "CREATE INDEX IF NOT EXISTS `idx_barcode_products_last_scanned` ON `barcode_products` (`last_scanned_at` DESC, `barcode` ASC)",
            )
            connection.execSQL(
                "CREATE TABLE IF NOT EXISTS `barcode_product_portions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `barcode` TEXT NOT NULL, `unit_label` TEXT NOT NULL, `grams_per_unit` REAL NOT NULL, `default_quantity` REAL NOT NULL DEFAULT 1.0, `sort_order` INTEGER NOT NULL DEFAULT 0, FOREIGN KEY(`barcode`) REFERENCES `barcode_products`(`barcode`) ON UPDATE NO ACTION ON DELETE CASCADE)",
            )
            connection.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS `idx_barcode_product_portions_barcode_sort` ON `barcode_product_portions` (`barcode`, `sort_order`)",
            )
            connection.execSQL(
                "CREATE TABLE IF NOT EXISTS `barcode_custom_food_links` (`barcode` TEXT NOT NULL, `custom_food_id` INTEGER NOT NULL, PRIMARY KEY(`barcode`), FOREIGN KEY(`barcode`) REFERENCES `barcode_products`(`barcode`) ON UPDATE NO ACTION ON DELETE CASCADE, FOREIGN KEY(`custom_food_id`) REFERENCES `custom_foods`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)",
            )
            connection.execSQL(
                "CREATE INDEX IF NOT EXISTS `idx_barcode_custom_food_links_food_id` ON `barcode_custom_food_links` (`custom_food_id`, `barcode`)",
            )
        }
    }

    @VisibleForTesting(otherwise = VisibleForTesting.NONE)
    internal fun createFileUserDatabaseForTest(dbPath: String): UserDatabase {
        return Room.databaseBuilder<UserDatabase>(
            name = dbPath,
            factory = { UserDatabase_Impl() },
        )
            .setDriver(BusyTimeoutSQLiteDriver(BundledSQLiteDriver()))
            .setJournalMode(RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING)
            .addMigrations(DESTRUCTIVE_MIGRATION_1_TO_2, MIGRATION_2_3)
            .fallbackToDestructiveMigration(dropAllTables = true)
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
            .addMigrations(DESTRUCTIVE_MIGRATION_1_TO_2, MIGRATION_2_3)
            .fallbackToDestructiveMigration(dropAllTables = true)
            .build()
    }
}
