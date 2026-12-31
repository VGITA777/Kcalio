package com.kcalio.app.data.local

import androidx.room3.PooledConnection
import androidx.room3.useReaderConnection
import androidx.room3.useWriterConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.kcalio.app.data.local.user.UserDatabase
import com.kcalio.app.domain.model.FoodPortion
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import java.io.File

data class SeedCatalogFood(
    val id: Long,
    val name: String,
    val brand: String,
    val kcalPer100g: Double,
    val proteinPer100g: Double,
    val carbsPer100g: Double,
    val fatPer100g: Double,
    val portions: List<FoodPortion> = emptyList(),
)

object TestCatalogAndUserDbFixtures {

    private val schemaJson = Json { ignoreUnknownKeys = true }

    val CATALOG_FOODS_DOMAIN_VIOLATIONS_SQL: String = """
        SELECT COUNT(*) FROM catalog_foods
        WHERE (
            typeof(id) = 'integer' AND id > 0
            AND typeof(name) = 'text' AND length(trim(name, char(9, 10, 11, 12, 13, 32))) > 0
            AND typeof(brand) = 'text'
            AND typeof(kcal_per_100g) IN ('integer', 'real') AND kcal_per_100g != 9e999 AND kcal_per_100g != -9e999 AND kcal_per_100g >= 0.0 AND kcal_per_100g <= 1e9
            AND typeof(protein_per_100g) IN ('integer', 'real') AND protein_per_100g != 9e999 AND protein_per_100g != -9e999 AND protein_per_100g >= 0.0 AND protein_per_100g <= 1e9
            AND typeof(carbs_per_100g) IN ('integer', 'real') AND carbs_per_100g != 9e999 AND carbs_per_100g != -9e999 AND carbs_per_100g >= 0.0 AND carbs_per_100g <= 1e9
            AND typeof(fat_per_100g) IN ('integer', 'real') AND fat_per_100g != 9e999 AND fat_per_100g != -9e999 AND fat_per_100g >= 0.0 AND fat_per_100g <= 1e9
        ) IS NOT 1
    """.trimIndent()

    val CATALOG_FOOD_PORTIONS_DOMAIN_VIOLATIONS_SQL: String = """
        SELECT COUNT(*) FROM catalog_food_portions
        WHERE (
            typeof(id) = 'integer' AND id > 0
            AND typeof(catalog_food_id) = 'integer' AND catalog_food_id > 0
            AND typeof(unit_label) = 'text'
            AND length(trim(unit_label, char(9, 10, 11, 12, 13, 32))) > 0
            AND lower(trim(unit_label, char(9, 10, 11, 12, 13, 32))) != 'g'
            AND typeof(grams_per_unit) IN ('integer', 'real') AND grams_per_unit != 9e999 AND grams_per_unit != -9e999 AND grams_per_unit >= 0.1 AND grams_per_unit <= 1e9
            AND typeof(default_quantity) IN ('integer', 'real') AND default_quantity != 9e999 AND default_quantity != -9e999 AND default_quantity > 0.0 AND default_quantity <= 1e9
            AND typeof(sort_order) = 'integer' AND sort_order >= 0
        ) IS NOT 1
    """.trimIndent()

    val FOOD_LOG_PROVENANCE_VIOLATIONS_SQL: String = """
        SELECT COUNT(*) FROM (
            SELECT fl.id
            FROM food_logs fl
            LEFT JOIN food_log_catalog_sources flcat ON flcat.food_log_id = fl.id
            LEFT JOIN food_log_custom_sources flcust ON flcust.food_log_id = fl.id
            LEFT JOIN food_log_portions flp ON flp.food_log_id = fl.id
            WHERE (
                typeof(fl.grams) IN ('integer', 'real')
                AND fl.grams != 9e999
                AND fl.grams != -9e999
                AND fl.grams <= 1e9
                AND (
                    flp.food_log_id IS NULL
                    OR (
                        typeof(flp.quantity) IN ('integer', 'real')
                        AND flp.quantity != 9e999
                        AND flp.quantity != -9e999
                        AND flp.quantity > 0.0
                        AND flp.quantity <= 1e9
                        AND typeof(flp.unit_label) = 'text'
                        AND length(trim(flp.unit_label, char(9, 10, 11, 12, 13, 32))) > 0
                        AND lower(trim(flp.unit_label, char(9, 10, 11, 12, 13, 32))) != 'g'
                    )
                )
                AND (
                    (fl.ai_source = 'MANUAL' AND flcat.food_log_id IS NULL AND flcust.food_log_id IS NULL AND fl.grams >= 0.0)
                    OR (fl.ai_source = 'MANUAL' AND flcat.food_log_id IS NULL AND flcust.food_log_id IS NOT NULL AND typeof(flcust.custom_food_id) = 'integer' AND flcust.custom_food_id > 0 AND fl.grams > 0.0)
                    OR (fl.ai_source = 'CATALOG' AND flcat.food_log_id IS NOT NULL AND typeof(flcat.catalog_food_id) = 'integer' AND flcat.catalog_food_id > 0 AND flcust.food_log_id IS NULL AND fl.grams > 0.0)
                    OR (fl.ai_source IN ('CLOUD_BYOK', 'ON_DEVICE_NANO') AND flcat.food_log_id IS NULL AND flcust.food_log_id IS NULL AND fl.grams > 0.0)
                    OR (fl.ai_source IN ('CLOUD_BYOK', 'ON_DEVICE_NANO') AND flcat.food_log_id IS NULL AND flcust.food_log_id IS NOT NULL AND typeof(flcust.custom_food_id) = 'integer' AND flcust.custom_food_id > 0 AND fl.grams >= 0.1)
                    OR (fl.ai_source IN ('BARCODE', 'LABEL_OCR') AND flcat.food_log_id IS NULL AND flcust.food_log_id IS NULL AND fl.grams > 0.0)
                    OR (fl.ai_source IN ('BARCODE', 'LABEL_OCR') AND flcat.food_log_id IS NULL AND flcust.food_log_id IS NOT NULL AND typeof(flcust.custom_food_id) = 'integer' AND flcust.custom_food_id > 0 AND fl.grams > 0.0)
                )
            ) IS NOT 1
        )
    """.trimIndent()

    val GOAL_SUBTYPE_VIOLATIONS_SQL: String = """
        SELECT COUNT(*) FROM (
            SELECT g.effective_date_iso
            FROM daily_goals g
            LEFT JOIN daily_goal_timeframe_plans p ON p.effective_date_iso = g.effective_date_iso
            WHERE (
                (
                    g.goal_mode = 'TIMEFRAME_PLAN'
                    AND g.goal_direction IN ('LOSE', 'GAIN')
                    AND p.effective_date_iso IS NOT NULL
                    AND typeof(p.target_weight_change_kg) IN ('integer', 'real')
                    AND p.target_weight_change_kg != 9e999
                    AND p.target_weight_change_kg != -9e999
                    AND p.target_weight_change_kg > 0.0
                    AND p.target_weight_change_kg <= 1e9
                    AND typeof(p.timeframe_weeks) = 'integer'
                    AND p.timeframe_weeks >= 1
                )
                OR (g.goal_mode = 'TIMEFRAME_PLAN' AND g.goal_direction = 'MAINTAIN' AND p.effective_date_iso IS NULL)
                OR (g.goal_mode = 'MANUAL' AND g.goal_direction IN ('LOSE', 'MAINTAIN', 'GAIN') AND p.effective_date_iso IS NULL)
            ) IS NOT 1
        )
    """.trimIndent()

    fun resolveCatalogAssetFile(): File {
        return listOf(
            File("src/main/assets/databases/catalog.db"),
            File("app/src/main/assets/databases/catalog.db"),
        ).firstOrNull { it.isFile }
            ?: error("Could not locate catalog.db in src/main/assets/databases or app/src/main/assets/databases")
    }

    fun resolveCatalogSchemaFile(version: Int = 2): File {
        return listOf(
            File("schemas/com.kcalio.app.data.local.catalog.CatalogDatabase/$version.json"),
            File("app/schemas/com.kcalio.app.data.local.catalog.CatalogDatabase/$version.json"),
        ).firstOrNull { it.isFile }
            ?: error("Could not locate CatalogDatabase schema $version.json")
    }

    fun resolveUserSchemaFile(version: Int = 3): File {
        return listOf(
            File("schemas/com.kcalio.app.data.local.user.UserDatabase/$version.json"),
            File("app/schemas/com.kcalio.app.data.local.user.UserDatabase/$version.json"),
        ).firstOrNull { it.isFile }
            ?: error("Could not locate UserDatabase schema $version.json")
    }

    fun resolveCatalogIdentityHash(version: Int = 2): String {
        val schemaFile = resolveCatalogSchemaFile(version)
        val root = schemaJson.parseToJsonElement(schemaFile.readText()).jsonObject
        val database = root["database"]?.jsonObject
            ?: error("Missing 'database' object in ${schemaFile.path}")
        return database["identityHash"]?.jsonPrimitive?.content
            ?.takeIf { it.isNotBlank() }
            ?: error("Missing or blank 'identityHash' in ${schemaFile.path}")
    }

    fun createSeededCatalogDb(
        dir: File,
        foods: List<SeedCatalogFood>,
        fileName: String = "test_catalog.db",
    ): File {
        val dbFile = File(dir, fileName)
        val identityHash = resolveCatalogIdentityHash(version = 2)
        val conn = BundledSQLiteDriver().open(dbFile.absolutePath)
        try {
            val ddlStatements = listOf(
                "PRAGMA journal_mode = DELETE;",
                """
                CREATE TABLE IF NOT EXISTS `catalog_foods` (
                    `id` INTEGER NOT NULL,
                    `name` TEXT NOT NULL COLLATE NOCASE,
                    `brand` TEXT NOT NULL DEFAULT '',
                    `kcal_per_100g` REAL NOT NULL,
                    `protein_per_100g` REAL NOT NULL,
                    `carbs_per_100g` REAL NOT NULL,
                    `fat_per_100g` REAL NOT NULL,
                    PRIMARY KEY(`id`)
                );
                """.trimIndent(),
                "CREATE INDEX IF NOT EXISTS `idx_catalog_foods_name` ON `catalog_foods` (`name`);",
                """
                CREATE TABLE IF NOT EXISTS `catalog_food_portions` (
                    `id` INTEGER NOT NULL,
                    `catalog_food_id` INTEGER NOT NULL,
                    `unit_label` TEXT NOT NULL,
                    `grams_per_unit` REAL NOT NULL,
                    `default_quantity` REAL NOT NULL DEFAULT 1.0,
                    `sort_order` INTEGER NOT NULL DEFAULT 0,
                    PRIMARY KEY(`id`),
                    FOREIGN KEY(`catalog_food_id`) REFERENCES `catalog_foods`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                );
                """.trimIndent(),
                "CREATE UNIQUE INDEX IF NOT EXISTS `idx_catalog_food_portions_food_sort` ON `catalog_food_portions` (`catalog_food_id`, `sort_order`);",
                "CREATE VIRTUAL TABLE IF NOT EXISTS `catalog_foods_fts` USING FTS5(`name`, `brand`, tokenize=`unicode61 remove_diacritics 2`, content=`catalog_foods`, content_rowid=`id`);",
                "CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY, identity_hash TEXT);",
                "INSERT OR REPLACE INTO room_master_table (id, identity_hash) VALUES(42, '$identityHash');",
                "PRAGMA user_version = 2;",
            )
            ddlStatements.forEach { sql ->
                conn.prepare(sql).use { it.step() }
            }

            val insertSql = """
                INSERT INTO catalog_foods(
                    id, name, brand, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g
                ) VALUES (?, ?, ?, ?, ?, ?, ?);
            """.trimIndent()
            val insertPortionSql = """
                INSERT INTO catalog_food_portions(
                    id, catalog_food_id, unit_label, grams_per_unit, default_quantity, sort_order
                ) VALUES (?, ?, ?, ?, ?, ?);
            """.trimIndent()
            var nextPortionId = 1L
            foods.forEach { food ->
                conn.prepare(insertSql).use { stmt ->
                    stmt.bindLong(1, food.id)
                    stmt.bindText(2, food.name)
                    stmt.bindText(3, food.brand)
                    stmt.bindDouble(4, food.kcalPer100g)
                    stmt.bindDouble(5, food.proteinPer100g)
                    stmt.bindDouble(6, food.carbsPer100g)
                    stmt.bindDouble(7, food.fatPer100g)
                    stmt.step()
                }
                food.portions.forEach { portion ->
                    conn.prepare(insertPortionSql).use { stmt ->
                        stmt.bindLong(1, nextPortionId++)
                        stmt.bindLong(2, food.id)
                        stmt.bindText(3, portion.unitLabel)
                        stmt.bindDouble(4, portion.gramsPerUnit)
                        stmt.bindDouble(5, portion.defaultQuantity)
                        stmt.bindLong(6, portion.sortOrder.toLong())
                        stmt.step()
                    }
                }
            }

            conn.prepare("INSERT INTO `catalog_foods_fts`(`catalog_foods_fts`) VALUES('rebuild');").use { it.step() }
        } finally {
            conn.close()
        }
        return dbFile
    }
}

suspend fun UserDatabase.execRawSql(sql: String) {
    useWriterConnection { conn ->
        conn.usePrepared(sql) { it.step() }
    }
}

suspend fun UserDatabase.querySingleLong(sql: String): Long {
    return useReaderConnection { it.singleLong(sql) }
}

suspend fun UserDatabase.querySingleNullableLong(sql: String): Long? {
    return useReaderConnection { conn ->
        conn.usePrepared(sql) { stmt ->
            assertTrue("Expected row for SQL: $sql", stmt.step())
            if (stmt.isNull(0)) null else stmt.getLong(0)
        }
    }
}

suspend fun UserDatabase.querySingleText(sql: String): String {
    return useReaderConnection { it.singleText(sql) }
}

suspend fun UserDatabase.queryTextSet(sql: String): Set<String> {
    return useReaderConnection { conn ->
        conn.usePrepared(sql) { stmt ->
            buildSet {
                while (stmt.step()) add(stmt.getText(0))
            }
        }
    }
}

suspend fun UserDatabase.assertFtsIntegrityValid() {
    useWriterConnection { conn ->
        conn.usePrepared("INSERT INTO `custom_foods_fts`(`custom_foods_fts`, rank) VALUES('integrity-check', 1)") { stmt ->
            stmt.step()
        }
    }
}

suspend fun UserDatabase.countForeignKeyViolations(): Long {
    return useReaderConnection { conn ->
        conn.usePrepared("PRAGMA foreign_key_check;") { stmt ->
            var count = 0L
            while (stmt.step()) count++
            count
        }
    }
}

suspend fun UserDatabase.countFoodLogProvenanceViolations(): Long {
    return querySingleLong(TestCatalogAndUserDbFixtures.FOOD_LOG_PROVENANCE_VIOLATIONS_SQL)
}

suspend fun UserDatabase.countGoalSubtypeViolations(): Long {
    return querySingleLong(TestCatalogAndUserDbFixtures.GOAL_SUBTYPE_VIOLATIONS_SQL)
}

suspend fun UserDatabase.assertConnectionPragmas(expectedJournalMode: String?) {
    useReaderConnection { conn ->
        val busyTimeout = conn.singleLong("PRAGMA busy_timeout;")
        val foreignKeys = conn.singleLong("PRAGMA foreign_keys;")
        assertTrue("Reader busy_timeout=$busyTimeout < 5000", busyTimeout >= 5000L)
        assertEquals(1L, foreignKeys)
        if (expectedJournalMode != null) {
            assertEquals(expectedJournalMode, conn.singleText("PRAGMA journal_mode;").lowercase())
        }
    }
    useWriterConnection { conn ->
        val busyTimeout = conn.singleLong("PRAGMA busy_timeout;")
        val foreignKeys = conn.singleLong("PRAGMA foreign_keys;")
        assertTrue("Writer busy_timeout=$busyTimeout < 5000", busyTimeout >= 5000L)
        assertEquals(1L, foreignKeys)
    }
}

suspend fun PooledConnection.singleLong(sql: String): Long {
    return usePrepared(sql) { stmt ->
        assertTrue("Expected row for SQL: $sql", stmt.step())
        stmt.getLong(0)
    }
}

suspend fun PooledConnection.singleText(sql: String): String {
    return usePrepared(sql) { stmt ->
        assertTrue("Expected row for SQL: $sql", stmt.step())
        stmt.getText(0)
    }
}
