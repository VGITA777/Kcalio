package com.kcalio.app.data.local.backup

import androidx.room3.useWriterConnection
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteException
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import com.kcalio.app.data.local.user.UserDatabase
import com.kcalio.app.data.local.user.UserDatabaseHolder
import com.kcalio.app.data.repository.RoomAiUsageRepository
import com.kcalio.app.data.repository.RoomBarcodeRepository
import com.kcalio.app.data.repository.RoomCustomFoodRepository
import com.kcalio.app.data.repository.RoomDiaryRepository
import com.kcalio.app.data.repository.RoomGoalRepository
import com.kcalio.app.data.repository.RoomWeightRepository
import com.kcalio.app.domain.model.AiSource
import com.kcalio.app.domain.model.BarcodeProduct
import com.kcalio.app.domain.model.BarcodeProductSource
import com.kcalio.app.domain.model.FoodPortion
import com.kcalio.app.domain.model.GoalDirection
import com.kcalio.app.domain.model.GoalMode
import com.kcalio.app.domain.model.GoalPlan
import com.kcalio.app.domain.model.MealSlot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.time.LocalDate

class SqliteRestoreValidatorTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val validator = SqliteRestoreValidator()

    @Test
    fun rejectsFileSmallerThan100Bytes() = runBlocking {
        val tinyFile = File(tempFolder.newFolder(), "tiny.sqlite").apply { writeBytes(ByteArray(64)) }
        assertInvalid(validator.validateStagingFile(tinyFile), "too small")
    }

    @Test
    fun rejectsNonSqliteMagicHeader() = runBlocking {
        val junkFile = File(tempFolder.newFolder(), "junk.sqlite").apply {
            writeBytes("NOT A SQLITE DATABASE HEADER ".repeat(10).toByteArray())
        }
        assertInvalid(validator.validateStagingFile(junkFile), "magic")
    }

    @Test
    fun rejectsRawWalModeDatabase() = runBlocking {
        val rawWalFile = File(tempFolder.newFolder("raw_wal"), "wal.sqlite")
        val walDb = UserDatabaseHolder.createFileUserDatabaseForTest(rawWalFile.absolutePath)
        try {
            seedSampleData(walDb, foodName = "Wal Food", logDate = LocalDate.of(2026, 12, 21))
        } finally {
            walDb.close()
        }
        assertInvalid(validator.validateStagingFile(rawWalFile), "WAL")
    }

    @Test
    fun rejectsCorruptBtreePage() = runBlocking {
        val corruptFile = File(tempFolder.newFolder(), "corrupt_btree.sqlite").apply {
            writeBytes(buildValidBackupBytes())
        }
        RandomAccessFile(corruptFile, "rw").use { raf ->
            assertTrue(raf.length() > 8192)
            raf.seek(4096L + 24L)
            raf.write(ByteArray(512) { 0x5A.toByte() })
        }
        assertInvalid(validator.validateStagingFile(corruptFile), "integrity_check")
    }

    @Test
    fun rejectsUserVersionZero() = runBlocking {
        assertMutatedInvalid("user_version") { conn ->
            conn.execSQL("PRAGMA user_version = 0;")
        }
    }

    @Test
    fun rejectsUserVersionOne() = runBlocking {
        assertMutatedInvalid("user_version") { conn ->
            conn.execSQL("PRAGMA user_version = 1;")
        }
    }

    @Test
    fun rejectsUserVersionTwo() = runBlocking {
        assertMutatedInvalid("user_version") { conn ->
            conn.execSQL("PRAGMA user_version = 2;")
        }
    }

    @Test
    fun rejectsUserVersionNinetyNine() = runBlocking {
        assertMutatedInvalid("user_version") { conn ->
            conn.execSQL("PRAGMA user_version = 99;")
        }
    }

    @Test
    fun rejectsMissingRequiredTableWeightLogs() = runBlocking {
        assertMutatedInvalid("Missing required table") { conn ->
            conn.execSQL("DROP TABLE `weight_logs`;")
        }
    }

    @Test
    fun rejectsMissingRequiredTableCustomFoodPortions() = runBlocking {
        assertMutatedInvalid("Missing required table") { conn ->
            conn.execSQL("DROP TABLE `custom_food_portions`;")
        }
    }

    @Test
    fun rejectsMissingRequiredTableFoodLogPortions() = runBlocking {
        assertMutatedInvalid("Missing required table") { conn ->
            conn.execSQL("DROP TABLE `food_log_portions`;")
        }
    }

    @Test
    fun rejectsNonUniqueCustomFoodPortionsIndex() = runBlocking {
        assertMutatedInvalid("idx_custom_food_portions_food_sort") { conn ->
            conn.execSQL("DROP INDEX `idx_custom_food_portions_food_sort`;")
            conn.execSQL(
                "CREATE INDEX `idx_custom_food_portions_food_sort` ON `custom_food_portions` (`custom_food_id`, `sort_order`);",
            )
        }
    }

    @Test
    fun rejectsMissingColumnOnCatalogFavorites() = runBlocking {
        assertMutatedInvalid("Column count mismatch on 'catalog_favorites'") { conn ->
            conn.execSQL("DROP TABLE `catalog_favorites`;")
            conn.execSQL("CREATE TABLE `catalog_favorites` (`catalog_food_id` INTEGER NOT NULL PRIMARY KEY);")
        }
    }

    @Test
    fun rejectsMissingForeignKeyOnDailyGoalTimeframePlans() = runBlocking {
        assertMutatedInvalid("Foreign key") { conn ->
            conn.execSQL("DROP TABLE `daily_goal_timeframe_plans`;")
            conn.execSQL(
                """
                CREATE TABLE `daily_goal_timeframe_plans` (
                    `effective_date_iso` TEXT NOT NULL PRIMARY KEY,
                    `target_weight_change_kg` REAL NOT NULL,
                    `timeframe_weeks` INTEGER NOT NULL
                );
                """.trimIndent(),
            )
        }
    }

    @Test
    fun rejectsMissingSecondaryIndexFoodLogsActiveDate() = runBlocking {
        assertMutatedInvalid("Secondary index") { conn ->
            conn.execSQL("DROP INDEX `idx_food_logs_active_date`;")
        }
    }

    @Test
    fun rejectsTrojanTrigger() = runBlocking {
        assertMutatedInvalid("Trigger") { conn ->
            conn.execSQL(
                """
                CREATE TRIGGER `evil_trigger` AFTER INSERT ON `weight_logs` BEGIN
                    SELECT 1;
                END;
                """.trimIndent(),
            )
        }
    }

    @Test
    fun rejectsRogueView() = runBlocking {
        assertMutatedInvalid("view") { conn ->
            conn.execSQL("CREATE VIEW `evil_view` AS SELECT * FROM `food_logs`;")
        }
    }

    @Test
    fun rejectsRogueTable() = runBlocking {
        assertMutatedInvalid("Unexpected table") { conn ->
            conn.execSQL("CREATE TABLE `evil_table` (`x` INTEGER PRIMARY KEY);")
        }
    }

    @Test
    fun rejectsWithoutRowIdBaseTable() = runBlocking {
        assertMutatedInvalid("WITHOUT ROWID") { conn ->
            conn.execSQL("DROP TABLE `catalog_favorites`;")
            conn.execSQL(
                """
                CREATE TABLE `catalog_favorites` (
                    `catalog_food_id` INTEGER NOT NULL PRIMARY KEY,
                    `created_at` INTEGER NOT NULL
                ) WITHOUT ROWID;
                """.trimIndent(),
            )
        }
    }

    @Test
    fun rejectsSingleQuoteFts5Options() = runBlocking {
        assertMutatedInvalid("FTS5") { conn ->
            conn.execSQL("DROP TRIGGER `room_fts_content_sync_custom_foods_fts_BEFORE_UPDATE`;")
            conn.execSQL("DROP TRIGGER `room_fts_content_sync_custom_foods_fts_BEFORE_DELETE`;")
            conn.execSQL("DROP TRIGGER `room_fts_content_sync_custom_foods_fts_AFTER_UPDATE`;")
            conn.execSQL("DROP TRIGGER `room_fts_content_sync_custom_foods_fts_AFTER_INSERT`;")
            conn.execSQL("DROP TABLE `custom_foods_fts`;")
            conn.execSQL(
                """
                CREATE VIRTUAL TABLE `custom_foods_fts` USING FTS5(
                    `name`,
                    `brand`,
                    tokenize='unicode61 remove_diacritics 2',
                    content='custom_foods',
                    content_rowid='id'
                );
                """.trimIndent(),
            )
            conn.execSQL(
                "CREATE TRIGGER room_fts_content_sync_custom_foods_fts_BEFORE_UPDATE BEFORE UPDATE ON `custom_foods` BEGIN DELETE FROM `custom_foods_fts` WHERE `rowid`=OLD.`id`; END",
            )
            conn.execSQL(
                "CREATE TRIGGER room_fts_content_sync_custom_foods_fts_BEFORE_DELETE BEFORE DELETE ON `custom_foods` BEGIN DELETE FROM `custom_foods_fts` WHERE `rowid`=OLD.`id`; END",
            )
            conn.execSQL(
                "CREATE TRIGGER room_fts_content_sync_custom_foods_fts_AFTER_UPDATE AFTER UPDATE ON `custom_foods` BEGIN INSERT INTO `custom_foods_fts`(`rowid`, `name`, `brand`) VALUES (NEW.`id`, NEW.`name`, NEW.`brand`); END",
            )
            conn.execSQL(
                "CREATE TRIGGER room_fts_content_sync_custom_foods_fts_AFTER_INSERT AFTER INSERT ON `custom_foods` BEGIN INSERT INTO `custom_foods_fts`(`rowid`, `name`, `brand`) VALUES (NEW.`id`, NEW.`name`, NEW.`brand`); END",
            )
        }
    }

    @Test
    fun rejectsSqliteSequenceInt64MaxOnFoodLogs() = runBlocking {
        assertMutatedInvalid("sqlite_sequence") { conn ->
            conn.execSQL("UPDATE sqlite_sequence SET seq = 9223372036854775807 WHERE name = 'food_logs';")
        }
    }

    @Test
    fun rejectsSqliteSequenceInt64MaxOnCustomFoodPortions() = runBlocking {
        assertMutatedInvalid("sqlite_sequence") { conn ->
            conn.execSQL("UPDATE sqlite_sequence SET seq = 9223372036854775807 WHERE name = 'custom_food_portions';")
        }
    }

    @Test
    fun rejectsSqliteSequenceStaleSeqBelowMaxId() = runBlocking {
        assertMutatedInvalid("sqlite_sequence") { conn ->
            conn.execSQL("UPDATE sqlite_sequence SET seq = 0 WHERE name = 'food_logs';")
        }
    }

    @Test
    fun rejectsWeightLogsInvalidDateIso() = runBlocking {
        assertMutatedInvalid("weight_logs") { conn ->
            conn.execSQL(
                "INSERT INTO `weight_logs`(`date_iso`, `weight_kg`, `updated_at`, `deleted_at`) VALUES ('2026-02-29', 70.0, 1000, NULL);",
            )
        }
    }

    @Test
    fun rejectsWeightLogsOutOfRange() = runBlocking {
        assertMutatedInvalid("weight_logs") { conn ->
            conn.execSQL(
                "INSERT INTO `weight_logs`(`date_iso`, `weight_kg`, `updated_at`, `deleted_at`) VALUES ('2026-12-22', 999.0, 1000, NULL);",
            )
        }
    }

    @Test
    fun rejectsFoodLogsBlankFoodName() = runBlocking {
        assertMutatedInvalid("food_logs") { conn ->
            conn.execSQL(
                """
                INSERT INTO `food_logs`(
                    `date_iso`, `meal_slot`, `food_name`, `grams`, `kcal`, `protein_g`, `carbs_g`, `fat_g`,
                    `ai_source`, `notes`, `created_at`, `updated_at`, `deleted_at`
                ) VALUES ('2026-12-22', 'SNACKS', '   ', 50.0, 100.0, 2.0, 15.0, 3.0, 'MANUAL', '', 1000, 1000, NULL);
                """.trimIndent(),
            )
        }
    }

    @Test
    fun rejectsCatalogFoodLogWithoutCatalogSourceLink() = runBlocking {
        assertMutatedInvalid("§6.3") { conn ->
            conn.execSQL(
                """
                INSERT INTO `food_logs`(
                    `date_iso`, `meal_slot`, `food_name`, `grams`, `kcal`, `protein_g`, `carbs_g`, `fat_g`,
                    `ai_source`, `notes`, `created_at`, `updated_at`, `deleted_at`
                ) VALUES ('2026-12-22', 'LUNCH', 'Orphan Catalog', 100.0, 120.0, 5.0, 20.0, 2.0, 'CATALOG', '', 1000, 1000, NULL);
                """.trimIndent(),
            )
        }
    }

    @Test
    fun rejectsTimeframePlanLoseMissingPlanSubtypeRow() = runBlocking {
        assertMutatedInvalid("§6.4") { conn ->
            conn.execSQL(
                """
                INSERT INTO `daily_goals`(
                    `effective_date_iso`, `goal_mode`, `goal_direction`, `kcal_target`, `protein_target_g`,
                    `carbs_target_g`, `fat_target_g`, `updated_at`
                ) VALUES ('2026-12-25', 'TIMEFRAME_PLAN', 'LOSE', 1800, 140, 180, 55, 1000);
                """.trimIndent(),
            )
        }
    }

    @Test
    fun rejectsManualGoalWithTimeframePlanSubtypeRow() = runBlocking {
        assertMutatedInvalid("§6.4") { conn ->
            conn.execSQL(
                """
                INSERT INTO `daily_goals`(
                    `effective_date_iso`, `goal_mode`, `goal_direction`, `kcal_target`, `protein_target_g`,
                    `carbs_target_g`, `fat_target_g`, `updated_at`
                ) VALUES ('2026-12-26', 'MANUAL', 'MAINTAIN', 2100, 150, 220, 70, 1000);
                """.trimIndent(),
            )
            conn.execSQL(
                """
                INSERT INTO `daily_goal_timeframe_plans`(
                    `effective_date_iso`, `target_weight_change_kg`, `timeframe_weeks`
                ) VALUES ('2026-12-26', 3.0, 6);
                """.trimIndent(),
            )
        }
    }

    @Test
    fun rejectsCustomFoodPortionsUnitLabelGram() = runBlocking {
        assertMutatedInvalid("custom_food_portions") { conn ->
            conn.execSQL(
                """
                INSERT INTO `custom_food_portions`(
                    `custom_food_id`, `unit_label`, `grams_per_unit`, `default_quantity`, `sort_order`
                ) VALUES (1, 'g', 100.0, 1.0, 99);
                """.trimIndent(),
            )
        }
    }

    @Test
    fun rejectsCustomFoodPortionsGramsPerUnitBelowMinimum() = runBlocking {
        assertMutatedInvalid("custom_food_portions") { conn ->
            conn.execSQL(
                """
                INSERT INTO `custom_food_portions`(
                    `custom_food_id`, `unit_label`, `grams_per_unit`, `default_quantity`, `sort_order`
                ) VALUES (1, 'pinch', 0.05, 1.0, 99);
                """.trimIndent(),
            )
        }
    }

    @Test
    fun rejectsFoodLogPortionsUnitLabelGram() = runBlocking {
        assertMutatedInvalid("food_log_portions") { conn ->
            conn.execSQL("DELETE FROM `food_log_portions` WHERE `food_log_id` = 1;")
            conn.execSQL(
                "INSERT INTO `food_log_portions`(`food_log_id`, `quantity`, `unit_label`) VALUES (1, 200.0, 'g');",
            )
        }
    }

    @Test
    fun rejectsFoodLogPortionsQuantityNonPositive() = runBlocking {
        assertMutatedInvalid("food_log_portions") { conn ->
            conn.execSQL("DELETE FROM `food_log_portions` WHERE `food_log_id` = 1;")
            conn.execSQL(
                "INSERT INTO `food_log_portions`(`food_log_id`, `quantity`, `unit_label`) VALUES (1, 0.0, 'cup');",
            )
        }
    }

    @Test
    fun rejectsExtraIndexOnRoomMasterTable() = runBlocking {
        assertMutatedInvalid("protected table 'room_master_table'") { conn ->
            conn.execSQL("CREATE INDEX `evil_master_idx` ON `room_master_table`(`identity_hash`);")
        }
    }

    @Test
    fun rejectsExtraIndexOnFtsShadowTable() = runBlocking {
        assertMutatedInvalid("protected table 'custom_foods_fts_data'") { conn ->
            conn.execSQL("CREATE INDEX `evil_shadow_idx` ON `custom_foods_fts_data`(`id`);")
        }
    }

    @Test
    fun rejectsExpressionColumnAppendedToExpectedSecondaryIndex() = runBlocking {
        assertMutatedInvalid("expression key column") { conn ->
            conn.execSQL("DROP INDEX `idx_food_logs_active_date`;")
            conn.execSQL(
                "CREATE INDEX `idx_food_logs_active_date` ON `food_logs` (`deleted_at`, `date_iso`, `created_at`, LOWER(`food_name`));",
            )
        }
    }

    @Test
    fun rejectsDualSourceProvenanceWithCatalogAndCustomLinks() = runBlocking {
        assertMutatedInvalid("§6.3") { conn ->
            conn.execSQL(
                """
                INSERT INTO `food_logs`(
                    `id`, `date_iso`, `meal_slot`, `food_name`, `grams`, `kcal`, `protein_g`, `carbs_g`, `fat_g`,
                    `ai_source`, `notes`, `created_at`, `updated_at`, `deleted_at`
                ) VALUES (99, '2026-12-28', 'LUNCH', 'Dual Source', 100.0, 200.0, 10.0, 20.0, 5.0, 'CATALOG', '', 1000, 1000, NULL);
                """.trimIndent(),
            )
            conn.execSQL("UPDATE sqlite_sequence SET seq = 99 WHERE name = 'food_logs';")
            conn.execSQL("INSERT INTO `food_log_catalog_sources`(`food_log_id`, `catalog_food_id`) VALUES (99, 173944);")
            conn.execSQL("INSERT INTO `food_log_custom_sources`(`food_log_id`, `custom_food_id`) VALUES (99, 1);")
        }
    }

    @Test
    fun rejectsManualFoodLogLinkedToCatalogSource() = runBlocking {
        assertMutatedInvalid("§6.3") { conn ->
            conn.execSQL(
                """
                INSERT INTO `food_logs`(
                    `id`, `date_iso`, `meal_slot`, `food_name`, `grams`, `kcal`, `protein_g`, `carbs_g`, `fat_g`,
                    `ai_source`, `notes`, `created_at`, `updated_at`, `deleted_at`
                ) VALUES (98, '2026-12-28', 'LUNCH', 'Bad Manual', 100.0, 200.0, 10.0, 20.0, 5.0, 'MANUAL', '', 1000, 1000, NULL);
                """.trimIndent(),
            )
            conn.execSQL("UPDATE sqlite_sequence SET seq = 98 WHERE name = 'food_logs';")
            conn.execSQL("INSERT INTO `food_log_catalog_sources`(`food_log_id`, `catalog_food_id`) VALUES (98, 173944);")
        }
    }

    @Test
    fun acceptsAiCachedCustomSourceAtExactMinimumGramsBoundary() = runBlocking {
        val candidateFile = mutateBackupFile { conn ->
            conn.execSQL(
                """
                INSERT INTO `food_logs`(
                    `id`, `date_iso`, `meal_slot`, `food_name`, `grams`, `kcal`, `protein_g`, `carbs_g`, `fat_g`,
                    `ai_source`, `notes`, `created_at`, `updated_at`, `deleted_at`
                ) VALUES (97, '2026-12-28', 'SNACKS', 'Exact Boundary Nano Cached', 0.1, 1.0, 0.1, 0.1, 0.0, 'ON_DEVICE_NANO', '', 1000, 1000, NULL);
                """.trimIndent(),
            )
            conn.execSQL("UPDATE sqlite_sequence SET seq = 97 WHERE name = 'food_logs';")
            conn.execSQL("INSERT INTO `food_log_custom_sources`(`food_log_id`, `custom_food_id`) VALUES (97, 1);")
        }
        val result = validator.validateStagingFile(candidateFile)
        assertTrue("Expected Valid at grams=0.1 boundary, got $result", result is SqliteValidationResult.Valid)
    }

    @Test
    fun rejectsAiCachedCustomSourceJustBelowMinimumGramsBoundary() = runBlocking {
        assertMutatedInvalid("§6.3") { conn ->
            conn.execSQL(
                """
                INSERT INTO `food_logs`(
                    `id`, `date_iso`, `meal_slot`, `food_name`, `grams`, `kcal`, `protein_g`, `carbs_g`, `fat_g`,
                    `ai_source`, `notes`, `created_at`, `updated_at`, `deleted_at`
                ) VALUES (97, '2026-12-28', 'SNACKS', 'Sub-Boundary Nano Cached', 0.0999, 1.0, 0.1, 0.1, 0.0, 'ON_DEVICE_NANO', '', 1000, 1000, NULL);
                """.trimIndent(),
            )
            conn.execSQL("UPDATE sqlite_sequence SET seq = 97 WHERE name = 'food_logs';")
            conn.execSQL("INSERT INTO `food_log_custom_sources`(`food_log_id`, `custom_food_id`) VALUES (97, 1);")
        }
    }

    @Test
    fun rejectsTimeframePlanMaintainWithForbiddenTimeframePlansRow() = runBlocking {
        assertMutatedInvalid("§6.4") { conn ->
            conn.execSQL(
                """
                INSERT INTO `daily_goals`(
                    `effective_date_iso`, `goal_mode`, `goal_direction`, `kcal_target`,
                    `protein_target_g`, `carbs_target_g`, `fat_target_g`, `updated_at`
                ) VALUES ('2026-12-29', 'TIMEFRAME_PLAN', 'MAINTAIN', 2100, 150, 220, 70, 1000);
                """.trimIndent(),
            )
            conn.execSQL(
                """
                INSERT INTO `daily_goal_timeframe_plans`(
                    `effective_date_iso`, `target_weight_change_kg`, `timeframe_weeks`
                ) VALUES ('2026-12-29', 2.0, 4);
                """.trimIndent(),
            )
        }
    }

    @Test
    fun rejectsAiUsageLogsInvalidEngine() = runBlocking {
        assertMutatedInvalid("ai_usage_logs") { conn ->
            conn.execSQL(
                "INSERT INTO `ai_usage_logs`(`timestamp_epoch_ms`, `engine`, `success`) VALUES (1000, 'MANUAL', 1);",
            )
        }
    }

    @Test
    fun rejectsAiUsageLogsNonBooleanSuccess() = runBlocking {
        assertMutatedInvalid("ai_usage_logs") { conn ->
            conn.execSQL(
                "INSERT INTO `ai_usage_logs`(`timestamp_epoch_ms`, `engine`, `success`) VALUES (1000, 'CLOUD_BYOK', 2);",
            )
        }
    }

    @Test
    fun rejectsCustomFoodsInfinityKcalPer100g() = runBlocking {
        assertMutatedInvalid("custom_foods") { conn ->
            conn.execSQL(
                """
                INSERT INTO `custom_foods`(
                    `name`, `brand`, `kcal_per_100g`, `protein_per_100g`, `carbs_per_100g`, `fat_per_100g`,
                    `is_favorite`, `created_at`, `updated_at`, `deleted_at`
                ) VALUES ('Infinity Food', '', 9e999, 1.0, 1.0, 1.0, 0, 1000, 1000, NULL);
                """.trimIndent(),
            )
        }
    }

    @Test
    fun rejectsUnexpectedPartialIndexOnBaseTable() = runBlocking {
        assertMutatedInvalid("Unexpected index 'idx_partial_food_logs'") { conn ->
            conn.execSQL(
                "CREATE INDEX `idx_partial_food_logs` ON `food_logs`(`date_iso`) WHERE `deleted_at` IS NULL;",
            )
        }
    }

    @Test
    fun validateStagingFile_rejectsExternalContentFts5DriftBeforeRebuild() = runBlocking {
        val driftedFile = mutateBackupFile { conn ->
            conn.execSQL(
                """
                INSERT INTO `custom_foods`(
                    `id`, `name`, `brand`, `kcal_per_100g`, `protein_per_100g`, `carbs_per_100g`, `fat_per_100g`,
                    `is_favorite`, `created_at`, `updated_at`, `deleted_at`
                ) VALUES (2, 'Tampered Orphan Ramen', 'Drift Kitchen', 130.0, 5.0, 20.0, 3.5, 0, 1000, 1000, NULL);
                """.trimIndent(),
            )
            conn.execSQL("UPDATE sqlite_sequence SET seq = 2 WHERE name = 'custom_foods';")
            conn.execSQL("DROP TRIGGER `room_fts_content_sync_custom_foods_fts_BEFORE_DELETE`;")
            conn.execSQL("DELETE FROM `custom_foods` WHERE `id` = 2;")
            conn.execSQL(
                "CREATE TRIGGER room_fts_content_sync_custom_foods_fts_BEFORE_DELETE BEFORE DELETE ON `custom_foods` BEGIN DELETE FROM `custom_foods_fts` WHERE `rowid`=OLD.`id`; END",
            )
        }

        // Verify the tampered file genuinely has external-content drift detectable by rank=1 (but missed by rank=0)
        val checkConn = BundledSQLiteDriver().open(driftedFile.absolutePath)
        try {
            checkConn.execSQL("INSERT INTO `custom_foods_fts`(`custom_foods_fts`, rank) VALUES('integrity-check', 0);")
            try {
                checkConn.execSQL("INSERT INTO `custom_foods_fts`(`custom_foods_fts`, rank) VALUES('integrity-check', 1);")
                fail("Expected FTS5 integrity-check rank=1 to detect external-content drift before validation")
            } catch (e: SQLiteException) {
                val msg = e.message.orEmpty().lowercase()
                assertTrue(
                    "Expected SQLITE_CORRUPT_VTAB malformed/corrupt message, got '${e.message}'",
                    "malformed" in msg || "corrupt" in msg,
                )
            }
        } finally {
            checkConn.close()
        }

        // Validator runs integrity-check rank=1 before any rebuild, rejecting drifted backups without repairing them.
        val result = validator.validateStagingFile(driftedFile)
        assertTrue(
            "Expected Invalid for FTS5 external-content drift, got $result",
            result is SqliteValidationResult.Invalid,
        )
        val reason = (result as SqliteValidationResult.Invalid).reason.lowercase()
        assertTrue(
            "Expected malformed/corrupt reason, got '${result.reason}'",
            "malformed" in reason || "corrupt" in reason,
        )

        // Confirm the validator did NOT silently repair custom_foods_fts.
        val afterConn = BundledSQLiteDriver().open(driftedFile.absolutePath)
        try {
            try {
                afterConn.execSQL("INSERT INTO `custom_foods_fts`(`custom_foods_fts`, rank) VALUES('integrity-check', 1);")
                fail("Expected drifted file to remain unrepaired after rejected validation")
            } catch (e: SQLiteException) {
                val msg = e.message.orEmpty().lowercase()
                assertTrue(
                    "Expected SQLITE_CORRUPT_VTAB malformed/corrupt message, got '${e.message}'",
                    "malformed" in msg || "corrupt" in msg,
                )
            }
        } finally {
            afterConn.close()
        }
    }

    @Test
    fun acceptsValidV3BackupWithBarcodeProductsPortionsLinksAndScannerProvenance() = runBlocking {
        val dir = tempFolder.newFolder()
        val cacheDir = tempFolder.newFolder()
        val dbFile = File(dir, "seed_v3.db")
        var db: UserDatabase? = UserDatabaseHolder.createFileUserDatabaseForTest(dbFile.absolutePath)
        fun getDb(): UserDatabase =
            db ?: UserDatabaseHolder.createFileUserDatabaseForTest(dbFile.absolutePath).also { db = it }

        val manager = WalSafeSqliteBackupManager(
            liveDbFileProvider = { dbFile },
            cacheDirProvider = { cacheDir },
            databaseProvider = { getDb() },
            swapLockRunner = { block ->
                block(db, { db?.close(); db = null }, { getDb() })
            },
            onDatabaseRestored = {},
            ioDispatcher = Dispatchers.IO,
        )
        val stagingFile = File(tempFolder.newFolder(), "valid_v3.sqlite")
        try {
            val activeDb = getDb()
            seedSampleData(activeDb, foodName = "Valid Seed Meal", logDate = LocalDate.of(2026, 12, 15))
            var clock = 1_735_400_000_000L
            val nextClock = { ++clock }
            val barcodeRepo = RoomBarcodeRepository(activeDb, nowEpochMs = nextClock)
            val diaryRepo = RoomDiaryRepository(activeDb, nowEpochMs = nextClock)

            val linkedFoodId = barcodeRepo.saveAsCustomFoodAndLink(
                BarcodeProduct(
                    barcode = "4006381333931",
                    name = "Hazelnut Spread",
                    brand = "Ferrero",
                    kcalPer100g = 539.0,
                    proteinPer100g = 6.3,
                    carbsPer100g = 57.5,
                    fatPer100g = 30.9,
                    portions = listOf(FoodPortion(unitLabel = "tbsp", gramsPerUnit = 15.0)),
                    source = BarcodeProductSource.OPEN_FOOD_FACTS,
                ),
            )
            barcodeRepo.cacheProduct(
                BarcodeProduct(
                    barcode = "012345678905",
                    name = "Oat Drink",
                    brand = "Oatly",
                    kcalPer100g = 45.0,
                    proteinPer100g = 1.0,
                    carbsPer100g = 6.5,
                    fatPer100g = 1.5,
                    portions = listOf(FoodPortion(unitLabel = "cup", gramsPerUnit = 240.0)),
                    source = BarcodeProductSource.USER_MANUAL,
                ),
            )
            diaryRepo.logScannedFood(
                date = LocalDate.of(2026, 12, 15),
                mealSlot = MealSlot.SNACKS,
                foodName = "Oat Drink",
                grams = 240.0,
                kcal = 108.0,
                proteinG = 2.4,
                carbsG = 15.6,
                fatG = 3.6,
                aiSource = AiSource.BARCODE,
                customFoodId = null,
                portionQuantity = 1.0,
                portionUnit = "cup",
            )
            diaryRepo.logScannedFood(
                date = LocalDate.of(2026, 12, 15),
                mealSlot = MealSlot.BREAKFAST,
                foodName = "Hazelnut Spread",
                grams = 15.0,
                kcal = 80.85,
                proteinG = 0.945,
                carbsG = 8.625,
                fatG = 4.635,
                aiSource = AiSource.LABEL_OCR,
                customFoodId = linkedFoodId,
                portionQuantity = 1.0,
                portionUnit = "tbsp",
            )
            stagingFile.outputStream().use { out ->
                assertEquals(BackupResult.Success, manager.exportSqliteBackupToStream(out))
            }
        } finally {
            db?.close()
            db = null
        }

        val result = validator.validateStagingFile(stagingFile)
        assertTrue("Expected Valid for populated v3 backup, got $result", result is SqliteValidationResult.Valid)
    }

    @Test
    fun rejectsDuplicateUpcAEan13EquivalencePeersInBarcodeProducts() = runBlocking {
        assertMutatedInvalid("§6.5") { conn ->
            conn.execSQL(
                """
                INSERT INTO `barcode_products`(
                    `barcode`, `name`, `brand`, `kcal_per_100g`, `protein_per_100g`, `carbs_per_100g`, `fat_per_100g`, `source`, `cached_at`, `last_scanned_at`
                ) VALUES
                    ('012345678905', 'Peer UPC-A', 'Brand', 100.0, 5.0, 15.0, 2.0, 'OPEN_FOOD_FACTS', 1000, 1000),
                    ('0012345678905', 'Peer EAN-13', 'Brand', 100.0, 5.0, 15.0, 2.0, 'OPEN_FOOD_FACTS', 1001, 1001);
                """.trimIndent(),
            )
        }
    }

    @Test
    fun rejectsNulSmuggledBarcodeAndUnitLabels() = runBlocking {
        assertMutatedInvalid("barcode_products") { conn ->
            conn.execSQL(
                "INSERT INTO `barcode_products` VALUES ('01234567' || char(0) || '89', 'Nul Barcode', '', 100.0, 1.0, 1.0, 1.0, 'OPEN_FOOD_FACTS', 1000, 1000);",
            )
        }
        assertMutatedInvalid("barcode_product_portions") { conn ->
            conn.execSQL(
                "INSERT INTO `barcode_products` VALUES ('012345678905', 'Clean Barcode', '', 100.0, 1.0, 1.0, 1.0, 'OPEN_FOOD_FACTS', 1000, 1000);",
            )
            conn.execSQL(
                "INSERT INTO `barcode_product_portions`(`barcode`, `unit_label`, `grams_per_unit`, `default_quantity`, `sort_order`) VALUES ('012345678905', 'cup' || char(0), 240.0, 1.0, 0);",
            )
        }
        assertMutatedInvalid("food_log_portions") { conn ->
            conn.execSQL("DELETE FROM `food_log_portions` WHERE `food_log_id` = 1;")
            conn.execSQL(
                "INSERT INTO `food_log_portions`(`food_log_id`, `quantity`, `unit_label`) VALUES (1, 1.0, 'cup' || char(0));",
            )
        }
    }

    @Test
    fun rejectsInvalidBarcodeProductSourceAndPortions() = runBlocking {
        assertMutatedInvalid("barcode_products") { conn ->
            conn.execSQL(
                "INSERT INTO `barcode_products` VALUES ('012345678905', 'Bad Source', '', 100.0, 1.0, 1.0, 1.0, 'MANUAL', 1000, 1000);",
            )
        }
        assertMutatedInvalid("barcode_product_portions") { conn ->
            conn.execSQL(
                "INSERT INTO `barcode_products` VALUES ('012345678905', 'Valid Product', '', 100.0, 1.0, 1.0, 1.0, 'LABEL_OCR', 1000, 1000);",
            )
            conn.execSQL(
                "INSERT INTO `barcode_product_portions`(`barcode`, `unit_label`, `grams_per_unit`, `default_quantity`, `sort_order`) VALUES ('012345678905', 'g', 100.0, 1.0, 0);",
            )
        }
        assertMutatedInvalid("barcode_product_portions") { conn ->
            conn.execSQL(
                "INSERT INTO `barcode_products` VALUES ('012345678905', 'Valid Product', '', 100.0, 1.0, 1.0, 1.0, 'USER_MANUAL', 1000, 1000);",
            )
            conn.execSQL(
                "INSERT INTO `barcode_product_portions`(`barcode`, `unit_label`, `grams_per_unit`, `default_quantity`, `sort_order`) VALUES ('012345678905', 'pinch', 0.05, 1.0, 0);",
            )
        }
    }

    @Test
    fun rejectsInvalidBarcodeAndLabelOcrProvenanceRows() = runBlocking {
        // BARCODE with grams == 0.0 violates §6.3 (must be > 0.0)
        assertMutatedInvalid("§6.3") { conn ->
            conn.execSQL(
                """
                INSERT INTO `food_logs`(
                    `id`, `date_iso`, `meal_slot`, `food_name`, `grams`, `kcal`, `protein_g`, `carbs_g`, `fat_g`,
                    `ai_source`, `notes`, `created_at`, `updated_at`, `deleted_at`
                ) VALUES (95, '2026-12-28', 'SNACKS', 'Zero Gram Barcode', 0.0, 100.0, 5.0, 10.0, 2.0, 'BARCODE', '', 1000, 1000, NULL);
                """.trimIndent(),
            )
            conn.execSQL("UPDATE sqlite_sequence SET seq = 95 WHERE name = 'food_logs';")
        }

        // LABEL_OCR linked to catalog_sources violates §6.3
        assertMutatedInvalid("§6.3") { conn ->
            conn.execSQL(
                """
                INSERT INTO `food_logs`(
                    `id`, `date_iso`, `meal_slot`, `food_name`, `grams`, `kcal`, `protein_g`, `carbs_g`, `fat_g`,
                    `ai_source`, `notes`, `created_at`, `updated_at`, `deleted_at`
                ) VALUES (96, '2026-12-28', 'LUNCH', 'Catalog Linked OCR', 100.0, 150.0, 8.0, 15.0, 4.0, 'LABEL_OCR', '', 1000, 1000, NULL);
                """.trimIndent(),
            )
            conn.execSQL("UPDATE sqlite_sequence SET seq = 96 WHERE name = 'food_logs';")
            conn.execSQL("INSERT INTO `food_log_catalog_sources`(`food_log_id`, `catalog_food_id`) VALUES (96, 173944);")
        }
    }

    private suspend fun assertMutatedInvalid(
        expectedReasonSubstring: String,
        mutate: (SQLiteConnection) -> Unit,
    ) {
        val candidateFile = mutateBackupFile(mutate)
        assertInvalid(validator.validateStagingFile(candidateFile), expectedReasonSubstring)
    }

    private suspend fun mutateBackupFile(mutate: (SQLiteConnection) -> Unit): File {
        val candidateFile = File(tempFolder.newFolder(), "mutated.sqlite")
        candidateFile.writeBytes(buildValidBackupBytes())
        val conn = BundledSQLiteDriver().open(candidateFile.absolutePath)
        try {
            mutate(conn)
        } finally {
            conn.close()
        }
        return candidateFile
    }

    private suspend fun buildValidBackupBytes(): ByteArray {
        val dir = tempFolder.newFolder()
        val cacheDir = tempFolder.newFolder()
        val dbFile = File(dir, "seed.db")
        var db: UserDatabase? = UserDatabaseHolder.createFileUserDatabaseForTest(dbFile.absolutePath)
        fun getDb(): UserDatabase =
            db ?: UserDatabaseHolder.createFileUserDatabaseForTest(dbFile.absolutePath).also { db = it }

        val manager = WalSafeSqliteBackupManager(
            liveDbFileProvider = { dbFile },
            cacheDirProvider = { cacheDir },
            databaseProvider = { getDb() },
            swapLockRunner = { block ->
                block(db, { db?.close(); db = null }, { getDb() })
            },
            onDatabaseRestored = {},
            ioDispatcher = Dispatchers.IO,
        )
        return try {
            seedSampleData(getDb(), foodName = "Valid Seed Meal", logDate = LocalDate.of(2026, 12, 15))
            ByteArrayOutputStream().also { out ->
                assertEquals(BackupResult.Success, manager.exportSqliteBackupToStream(out))
            }.toByteArray()
        } finally {
            db?.close()
            db = null
        }
    }

    private suspend fun seedSampleData(
        db: UserDatabase,
        foodName: String,
        logDate: LocalDate,
    ) {
        var clock = 1_735_300_000_000L
        val nextClock = { ++clock }
        val customRepo = RoomCustomFoodRepository(db, nowEpochMs = nextClock)
        val diaryRepo = RoomDiaryRepository(db, nowEpochMs = nextClock)
        val goalRepo = RoomGoalRepository(db, nowEpochMs = nextClock)
        val usageRepo = RoomAiUsageRepository(db, nowEpochMs = nextClock)

        val customId = customRepo.createCustomFood(
            name = foodName,
            brand = "Kcalio Kitchen",
            kcalPer100g = 150.0,
            proteinPer100g = 8.0,
            carbsPer100g = 22.0,
            fatPer100g = 3.0,
            portions = listOf(
                FoodPortion(unitLabel = "cup", gramsPerUnit = 100.0, defaultQuantity = 1.0, sortOrder = 0),
                FoodPortion(unitLabel = "tbsp", gramsPerUnit = 12.5, defaultQuantity = 2.0, sortOrder = 1),
            ),
        )
        diaryRepo.logCustomFood(
            date = logDate,
            mealSlot = MealSlot.BREAKFAST,
            customFoodId = customId,
            grams = 200.0,
            portionQuantity = 2.0,
            portionUnit = "cup",
        )
        goalRepo.saveGoalPlan(
            GoalPlan(
                effectiveDateIso = logDate.toString(),
                goalMode = GoalMode.TIMEFRAME_PLAN,
                goalDirection = GoalDirection.LOSE,
                kcalTarget = 1950,
                proteinTargetG = 145,
                carbsTargetG = 200,
                fatTargetG = 60,
                targetWeightChangeKg = 4.0,
                timeframeWeeks = 8,
            ),
        )
        usageRepo.recordUsage(AiSource.CLOUD_BYOK, success = true)
    }

    private fun assertInvalid(result: SqliteValidationResult, expectedSubstring: String) {
        assertTrue("Expected Invalid, got $result", result is SqliteValidationResult.Invalid)
        val reason = (result as SqliteValidationResult.Invalid).reason
        assertTrue(
            "Expected reason containing '$expectedSubstring', got '$reason'",
            reason.contains(expectedSubstring, ignoreCase = true),
        )
    }
}
