package com.kcalio.app.data.local.backup

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import com.kcalio.app.data.local.user.UserDatabaseHolder
import java.io.File
import java.io.FileInputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

sealed interface SqliteValidationResult {
    data object Valid : SqliteValidationResult
    data class Invalid(
        val reason: String,
        val cause: Throwable? = null,
    ) : SqliteValidationResult
}

class SqliteRestoreValidator(
    private val sqliteDriver: SQLiteDriver = BundledSQLiteDriver(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val connectionMutex = Mutex()

    suspend fun <T> withConfinedConnection(
        dbFile: File,
        block: (SQLiteConnection) -> T,
    ): T {
        return connectionMutex.withLock {
            withContext(ioDispatcher) {
                val connection = sqliteDriver.open(dbFile.absolutePath)
                try {
                    block(connection)
                } finally {
                    try {
                        connection.close()
                    } catch (_: Throwable) {
                        // Best-effort connection close on cleanup.
                    }
                }
            }
        }
    }

    fun validateStandaloneNonWalHeader(file: File): SqliteValidationResult {
        if (!file.exists() || !file.isFile) {
            return SqliteValidationResult.Invalid("Backup file does not exist.")
        }
        val fileLength = file.length()
        if (fileLength < MIN_SQLITE_FILE_BYTES) {
            return SqliteValidationResult.Invalid(
                "File is too small ($fileLength bytes) to be a valid SQLite database.",
            )
        }
        val header = ByteArray(MIN_SQLITE_FILE_BYTES.toInt())
        val bytesRead = try {
            FileInputStream(file).use { input ->
                var offset = 0
                while (offset < header.size) {
                    val read = input.read(header, offset, header.size - offset)
                    if (read < 0) break
                    offset += read
                }
                offset
            }
        } catch (t: Throwable) {
            return SqliteValidationResult.Invalid("Failed to read SQLite file header.", t)
        }
        if (bytesRead < MIN_SQLITE_FILE_BYTES.toInt()) {
            return SqliteValidationResult.Invalid("Incomplete SQLite header ($bytesRead bytes).")
        }
        for (i in SQLITE_MAGIC_BYTES.indices) {
            if (header[i] != SQLITE_MAGIC_BYTES[i]) {
                return SqliteValidationResult.Invalid("Invalid SQLite file header magic bytes.")
            }
        }
        val writeFormatVersion = header[18].toInt() and 0xFF
        val readFormatVersion = header[19].toInt() and 0xFF
        if (writeFormatVersion == 2 || readFormatVersion == 2) {
            return SqliteValidationResult.Invalid(
                "Uncheckpointed WAL-mode database files (format $writeFormatVersion/$readFormatVersion) cannot be restored directly.",
            )
        }
        if (writeFormatVersion != 1 || readFormatVersion != 1) {
            return SqliteValidationResult.Invalid(
                "Unsupported SQLite file format version ($writeFormatVersion/$readFormatVersion).",
            )
        }
        return SqliteValidationResult.Valid
    }

    suspend fun validateStagingFile(stagingFile: File): SqliteValidationResult {
        val headerCheck = validateStandaloneNonWalHeader(stagingFile)
        if (headerCheck is SqliteValidationResult.Invalid) {
            return headerCheck
        }

        return try {
            withConfinedConnection(stagingFile) { conn ->
                validateConnection(conn)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            SqliteValidationResult.Invalid(
                "SQLite validation failed: ${t.message ?: t::class.simpleName}",
                t,
            )
        }
    }

    private fun validateConnection(conn: SQLiteConnection): SqliteValidationResult {
        if (conn.inTransaction()) {
            return SqliteValidationResult.Invalid("Connection opened inside an unexpected transaction.")
        }

        // Security hardening & integrity PRAGMAs outside any transaction
        conn.execSQL("PRAGMA trusted_schema = OFF;")
        conn.execSQL("PRAGMA cell_size_check = ON;")
        conn.execSQL("PRAGMA busy_timeout = 5000;")
        conn.execSQL("PRAGMA foreign_keys = ON;")

        val fkEnabled = conn.querySingleLong("PRAGMA foreign_keys;")
        if (fkEnabled != 1L) {
            return SqliteValidationResult.Invalid("Could not enable foreign_keys PRAGMA.")
        }

        // Full B-tree and secondary index integrity check
        val integrityRows = conn.queryTextList("PRAGMA integrity_check;")
        if (integrityRows.size != 1 || !integrityRows[0].equals("ok", ignoreCase = true)) {
            val detail = integrityRows.take(5).joinToString("; ")
            return SqliteValidationResult.Invalid("PRAGMA integrity_check failed: $detail")
        }

        // Foreign key consistency check
        val fkViolationCount = conn.prepare("PRAGMA foreign_key_check;").use { stmt ->
            var count = 0
            while (stmt.step()) {
                count++
            }
            count
        }
        if (fkViolationCount > 0) {
            return SqliteValidationResult.Invalid(
                "PRAGMA foreign_key_check found $fkViolationCount violation(s).",
            )
        }

        // Schema user_version check
        val expectedUserVersion = UserDatabaseHolder.USER_DB_SCHEMA_VERSION.toLong()
        val userVersion = conn.querySingleLong("PRAGMA user_version;")
        if (userVersion != expectedUserVersion) {
            return SqliteValidationResult.Invalid(
                "Unsupported schema user_version $userVersion (expected $expectedUserVersion).",
            )
        }

        // sqlite_master allowlist
        validateSqliteMaster(conn)?.let { return it }

        // room_master_table identity hash & table parity
        validateRoomMasterTable(conn)?.let { return it }
        validateBaseTablesParity(conn)?.let { return it }
        validateForeignKeysParity(conn)?.let { return it }
        validateIndexesParity(conn)?.let { return it }
        validateSqliteSequenceWatermarks(conn)?.let { return it }

        // Pre-swap FTS5 integrity-check (rank = 1) BEFORE rebuild so drifted/tampered backups are rejected
        conn.execSQL("INSERT INTO `custom_foods_fts`(`custom_foods_fts`, rank) VALUES('integrity-check', 1);")
        conn.execSQL("INSERT INTO `custom_foods_fts`(`custom_foods_fts`) VALUES('rebuild');")
        conn.execSQL("INSERT INTO `custom_foods_fts`(`custom_foods_fts`, rank) VALUES('integrity-check', 1);")

        // Domain checks (§6.2), food_logs provenance (§6.3), daily_goals subtype (§6.4)
        validateDomainChecks(conn)?.let { return it }
        validateCrossTableInvariants(conn)?.let { return it }

        return SqliteValidationResult.Valid
    }

    private fun validateSqliteMaster(conn: SQLiteConnection): SqliteValidationResult.Invalid? {
        data class MasterObject(
            val type: String,
            val name: String,
            val tblName: String,
            val sql: String?,
        )

        val objects = conn.prepare(
            "SELECT type, name, tbl_name, sql FROM sqlite_master",
        ).use { stmt ->
            buildList {
                while (stmt.step()) {
                    add(
                        MasterObject(
                            type = stmt.getText(0),
                            name = stmt.getText(1),
                            tblName = stmt.getText(2),
                            sql = if (stmt.isNull(3)) null else stmt.getText(3),
                        ),
                    )
                }
            }
        }

        // 0 views allowed
        val views = objects.filter { it.type == "view" }
        if (views.isNotEmpty()) {
            return SqliteValidationResult.Invalid(
                "Unexpected SQLite view(s): ${views.joinToString { it.name }}",
            )
        }

        // Index allowlist in sqlite_master (reject extra indexes on base or non-base tables)
        val masterIndexes = objects.filter { it.type == "index" }
        for (idx in masterIndexes) {
            if (idx.tblName == "room_master_table" || idx.tblName in FTS5_SHADOW_TABLES) {
                return SqliteValidationResult.Invalid(
                    "Unexpected index '${idx.name}' on protected table '${idx.tblName}'.",
                )
            }
            if (idx.tblName !in EXPECTED_BASE_TABLES.keys) {
                return SqliteValidationResult.Invalid(
                    "Unexpected index '${idx.name}' on non-base table '${idx.tblName}'.",
                )
            }
            if (idx.sql != null && idx.name !in EXPECTED_INDEXES.keys) {
                return SqliteValidationResult.Invalid(
                    "Unexpected index '${idx.name}' on table '${idx.tblName}'.",
                )
            }
            if (idx.sql == null && !idx.name.startsWith("sqlite_autoindex_")) {
                return SqliteValidationResult.Invalid(
                    "Unexpected internal index '${idx.name}' on table '${idx.tblName}'.",
                )
            }
        }

        // Exact 4 Room FTS sync triggers
        val triggers = objects.filter { it.type == "trigger" }
        val triggerNames = triggers.map { it.name }.toSet()
        if (triggerNames != EXPECTED_TRIGGERS.keys || triggers.size != EXPECTED_TRIGGERS.size) {
            return SqliteValidationResult.Invalid(
                "Trigger set mismatch: found $triggerNames, expected ${EXPECTED_TRIGGERS.keys}.",
            )
        }
        for (trigger in triggers) {
            if (trigger.tblName != "custom_foods") {
                return SqliteValidationResult.Invalid(
                    "Trigger ${trigger.name} targets unexpected table ${trigger.tblName}.",
                )
            }
            val normalizedSql = normalizeSql(trigger.sql.orEmpty())
            val expectedNormalized = EXPECTED_TRIGGERS.getValue(trigger.name)
            if (normalizedSql != expectedNormalized) {
                return SqliteValidationResult.Invalid(
                    "Trigger ${trigger.name} SQL does not match expected Room FTS5 sync trigger.",
                )
            }
        }

        // Tables allowlist
        val tables = objects.filter { it.type == "table" }
        val tableNames = tables.map { it.name }.toSet()
        val missingRequired = REQUIRED_TABLES - tableNames
        if (missingRequired.isNotEmpty()) {
            return SqliteValidationResult.Invalid(
                "Missing required table(s): $missingRequired",
            )
        }
        val unknownTables = tableNames - ALLOWED_TABLES
        if (unknownTables.isNotEmpty()) {
            return SqliteValidationResult.Invalid(
                "Unexpected table(s) in database: $unknownTables",
            )
        }

        // Reject WITHOUT ROWID on any of the 11 base tables
        val tablesByName = tables.associateBy { it.name }
        for (baseTable in EXPECTED_BASE_TABLES.keys) {
            val tableSql = tablesByName[baseTable]?.sql.orEmpty()
            if (WITHOUT_ROWID_REGEX.containsMatchIn(tableSql)) {
                return SqliteValidationResult.Invalid(
                    "Table '$baseTable' must not be WITHOUT ROWID.",
                )
            }
            val hasRowId = try {
                conn.prepare("SELECT _rowid_ FROM `$baseTable` LIMIT 0").use { stmt ->
                    stmt.step()
                    true
                }
            } catch (_: Throwable) {
                false
            }
            if (!hasRowId) {
                return SqliteValidationResult.Invalid(
                    "Table '$baseTable' lacks ROWID (WITHOUT ROWID is not permitted).",
                )
            }
        }

        // Verify custom_foods_fts DDL & columns
        val ftsSql = tablesByName["custom_foods_fts"]?.sql.orEmpty()
        if (!ftsSql.contains("USING FTS5", ignoreCase = true) ||
            !ftsSql.contains("tokenize=`unicode61 remove_diacritics 2`") ||
            !ftsSql.contains("content=`custom_foods`") ||
            !ftsSql.contains("content_rowid=`id`")
        ) {
            return SqliteValidationResult.Invalid(
                "custom_foods_fts virtual table DDL does not match expected FTS5 backtick options.",
            )
        }

        val ftsColumns = conn.prepare("PRAGMA table_info('custom_foods_fts')").use { stmt ->
            buildList {
                while (stmt.step()) {
                    add(stmt.getText(1))
                }
            }
        }
        if (ftsColumns != listOf("name", "brand")) {
            return SqliteValidationResult.Invalid(
                "custom_foods_fts columns mismatch: $ftsColumns",
            )
        }

        return null
    }

    private fun validateRoomMasterTable(conn: SQLiteConnection): SqliteValidationResult.Invalid? {
        val columns = readTableColumns(conn, "room_master_table")
        val expected = listOf(
            ExpectedColumn("id", "INTEGER", notNull = false, pk = 1, defaultValue = null),
            ExpectedColumn("identity_hash", "TEXT", notNull = false, pk = 0, defaultValue = null),
        )
        // Room creates room_master_table as (id INTEGER PRIMARY KEY, identity_hash TEXT)
        if (columns.map { Triple(it.name, it.type.uppercase(), it.pk) } !=
            expected.map { Triple(it.name, it.type, it.pk) }
        ) {
            return SqliteValidationResult.Invalid("room_master_table schema mismatch: $columns")
        }

        val rows = conn.prepare("SELECT id, identity_hash FROM room_master_table").use { stmt ->
            buildList {
                while (stmt.step()) {
                    val id = if (stmt.isNull(0)) null else stmt.getLong(0)
                    val hash = if (stmt.isNull(1)) null else stmt.getText(1)
                    add(id to hash)
                }
            }
        }
        if (rows.size != 1 || rows[0].first != 42L || rows[0].second != UserDatabaseHolder.USER_DB_IDENTITY_HASH) {
            return SqliteValidationResult.Invalid(
                "room_master_table identity hash mismatch: $rows",
            )
        }
        return null
    }

    private fun validateBaseTablesParity(conn: SQLiteConnection): SqliteValidationResult.Invalid? {
        for ((tableName, expectedColumns) in EXPECTED_BASE_TABLES) {
            val actualColumns = readTableColumns(conn, tableName)
            if (actualColumns.size != expectedColumns.size) {
                return SqliteValidationResult.Invalid(
                    "Column count mismatch on '$tableName': expected ${expectedColumns.size}, got ${actualColumns.size}.",
                )
            }
            val actualByName = actualColumns.associateBy { it.name }
            for (exp in expectedColumns) {
                val act = actualByName[exp.name]
                    ?: return SqliteValidationResult.Invalid(
                        "Missing column '${exp.name}' on '$tableName'.",
                    )
                if (!act.type.equals(exp.type, ignoreCase = true) ||
                    act.notNull != exp.notNull ||
                    act.pk != exp.pk ||
                    act.defaultValue != exp.defaultValue
                ) {
                    return SqliteValidationResult.Invalid(
                        "Column '$tableName.${exp.name}' mismatch: expected $exp, got $act.",
                    )
                }
            }
        }
        return null
    }

    private fun validateForeignKeysParity(conn: SQLiteConnection): SqliteValidationResult.Invalid? {
        val actualForeignKeys = mutableSetOf<ExpectedForeignKey>()
        for (tableName in EXPECTED_BASE_TABLES.keys) {
            conn.prepare("PRAGMA foreign_key_list('$tableName')").use { stmt ->
                while (stmt.step()) {
                    actualForeignKeys.add(
                        ExpectedForeignKey(
                            childTable = tableName,
                            parentTable = stmt.getText(2),
                            fromCol = stmt.getText(3),
                            toCol = stmt.getText(4),
                            onUpdate = stmt.getText(5).uppercase(),
                            onDelete = stmt.getText(6).uppercase(),
                        ),
                    )
                }
            }
        }
        if (actualForeignKeys != EXPECTED_FOREIGN_KEYS) {
            return SqliteValidationResult.Invalid(
                "Foreign key parity mismatch: found $actualForeignKeys, expected $EXPECTED_FOREIGN_KEYS.",
            )
        }
        return null
    }

    private fun validateIndexesParity(conn: SQLiteConnection): SqliteValidationResult.Invalid? {
        val foundSecondaryIndexes = mutableMapOf<String, Pair<String, Boolean>>()
        for (tableName in EXPECTED_BASE_TABLES.keys) {
            conn.prepare("PRAGMA index_list('$tableName')").use { stmt ->
                while (stmt.step()) {
                    val indexName = stmt.getText(1)
                    val unique = stmt.getLong(2) != 0L
                    val origin = stmt.getText(3)
                    val partial = stmt.getLong(4) != 0L
                    when (origin) {
                        "pk" -> Unit // sqlite_autoindex_* for TEXT PK tables is permitted
                        "u" -> {
                            return SqliteValidationResult.Invalid(
                                "Unexpected UNIQUE index '$indexName' on '$tableName'.",
                            )
                        }

                        "c" -> {
                            if (partial) {
                                return SqliteValidationResult.Invalid(
                                    "Unexpected partial index '$indexName' on '$tableName'.",
                                )
                            }
                            if (foundSecondaryIndexes.containsKey(indexName)) {
                                return SqliteValidationResult.Invalid(
                                    "Duplicate index name '$indexName'.",
                                )
                            }
                            foundSecondaryIndexes[indexName] = tableName to unique
                        }

                        else -> {
                            return SqliteValidationResult.Invalid(
                                "Unexpected index origin '$origin' for '$indexName' on '$tableName'.",
                            )
                        }
                    }
                }
            }
        }

        // Also ensure room_master_table and FTS5 shadow tables have no created or unique indexes
        for (protectedTable in PROTECTED_NON_BASE_INDEX_TABLES) {
            conn.prepare("PRAGMA index_list('$protectedTable')").use { stmt ->
                while (stmt.step()) {
                    val indexName = stmt.getText(1)
                    val origin = stmt.getText(3)
                    if (origin != "pk") {
                        return SqliteValidationResult.Invalid(
                            "Unexpected index '$indexName' (origin '$origin') on '$protectedTable'.",
                        )
                    }
                }
            }
        }

        if (foundSecondaryIndexes.keys != EXPECTED_INDEXES.keys) {
            return SqliteValidationResult.Invalid(
                "Secondary index set mismatch: found ${foundSecondaryIndexes.keys}, expected ${EXPECTED_INDEXES.keys}.",
            )
        }

        for ((indexName, expectedSpec) in EXPECTED_INDEXES) {
            val (actualTable, actualUnique) = foundSecondaryIndexes.getValue(indexName)
            if (actualTable != expectedSpec.tableName || actualUnique != expectedSpec.unique) {
                return SqliteValidationResult.Invalid(
                    "Index '$indexName' metadata mismatch (table=$actualTable, unique=$actualUnique, expectedUnique=${expectedSpec.unique}).",
                )
            }
            val keyCols = mutableListOf<Triple<Long, String, Boolean>>()
            conn.prepare("PRAGMA index_xinfo('$indexName')").use { stmt ->
                while (stmt.step()) {
                    val seqno = stmt.getLong(0)
                    val colName = if (stmt.isNull(2)) null else stmt.getText(2)
                    val desc = stmt.getLong(3) != 0L
                    val isKeyCol = stmt.getLong(5) == 1L
                    if (isKeyCol) {
                        if (colName == null) {
                            return SqliteValidationResult.Invalid(
                                "Index '$indexName' contains unsupported expression key column.",
                            )
                        }
                        keyCols.add(Triple(seqno, colName, desc))
                    }
                }
            }
            val actualCols = keyCols.sortedBy { it.first }.map { it.second to it.third }
            if (actualCols != expectedSpec.columns) {
                return SqliteValidationResult.Invalid(
                    "Index '$indexName' columns/sort mismatch: found $actualCols, expected ${expectedSpec.columns}.",
                )
            }
        }

        return null
    }

    private fun validateSqliteSequenceWatermarks(
        conn: SQLiteConnection,
    ): SqliteValidationResult.Invalid? {
        val sequenceEntries = mutableMapOf<String, Long>()
        conn.prepare("SELECT name, typeof(seq), seq FROM sqlite_sequence").use { stmt ->
            while (stmt.step()) {
                val name = if (stmt.isNull(0)) "" else stmt.getText(0)
                val seqType = stmt.getText(1)
                if (name !in AUTOINCREMENT_TABLES) {
                    return SqliteValidationResult.Invalid(
                        "Unexpected sqlite_sequence entry '$name'.",
                    )
                }
                if (seqType != "integer") {
                    return SqliteValidationResult.Invalid(
                        "sqlite_sequence.seq for '$name' has invalid type '$seqType'.",
                    )
                }
                val seq = stmt.getLong(2)
                if (sequenceEntries.containsKey(name)) {
                    return SqliteValidationResult.Invalid(
                        "Duplicate sqlite_sequence entry for '$name'.",
                    )
                }
                sequenceEntries[name] = seq
            }
        }

        for (table in AUTOINCREMENT_TABLES) {
            val (rowCount, maxIdType, maxId) = conn.prepare(
                "SELECT COUNT(*), typeof(MAX(id)), COALESCE(MAX(id), 0) FROM `$table`",
            ).use { stmt ->
                if (!stmt.step()) {
                    Triple(0L, "null", 0L)
                } else {
                    val count = stmt.getLong(0)
                    val type = stmt.getText(1)
                    val maxVal = if (type == "integer") stmt.getLong(2) else 0L
                    Triple(count, type, maxVal)
                }
            }
            if (rowCount > 0L) {
                if (maxIdType != "integer") {
                    return SqliteValidationResult.Invalid(
                        "Non-integer id detected in '$table'.",
                    )
                }
                val seq = sequenceEntries[table]
                    ?: return SqliteValidationResult.Invalid(
                        "Non-empty AUTOINCREMENT table '$table' is missing sqlite_sequence entry.",
                    )
                if (seq < maxId || seq > MAX_SQLITE_SEQUENCE) {
                    return SqliteValidationResult.Invalid(
                        "sqlite_sequence.seq ($seq) out of range [$maxId..$MAX_SQLITE_SEQUENCE] for '$table'.",
                    )
                }
            } else {
                val seq = sequenceEntries[table]
                if (seq != null && (seq < 0L || seq > MAX_SQLITE_SEQUENCE)) {
                    return SqliteValidationResult.Invalid(
                        "sqlite_sequence.seq ($seq) out of range [0..$MAX_SQLITE_SEQUENCE] for empty '$table'.",
                    )
                }
            }
        }

        return null
    }

    private fun validateDomainChecks(conn: SQLiteConnection): SqliteValidationResult.Invalid? {
        for ((tableName, validRowPredicate) in DOMAIN_ROW_PREDICATES) {
            val hasInvalidRow = conn.prepare(
                "SELECT 1 FROM `$tableName` WHERE ($validRowPredicate) IS NOT 1 LIMIT 1",
            ).use { stmt ->
                stmt.step()
            }
            if (hasInvalidRow) {
                return SqliteValidationResult.Invalid(
                    "Domain validation failed on table '$tableName'.",
                )
            }
        }
        return null
    }

    private fun validateCrossTableInvariants(
        conn: SQLiteConnection,
    ): SqliteValidationResult.Invalid? {
        val badFoodLogProvenance = conn.prepare(FOOD_LOGS_PROVENANCE_CHECK_SQL).use { stmt ->
            stmt.step()
        }
        if (badFoodLogProvenance) {
            return SqliteValidationResult.Invalid(
                "food_logs cross-table provenance invariant check (§6.3) failed.",
            )
        }

        val badGoalSubtype = conn.prepare(DAILY_GOALS_SUBTYPE_CHECK_SQL).use { stmt ->
            stmt.step()
        }
        if (badGoalSubtype) {
            return SqliteValidationResult.Invalid(
                "daily_goals cross-table subtype invariant check (§6.4) failed.",
            )
        }

        val badFoodLogPortion = conn.prepare(FOOD_LOG_PORTIONS_CHECK_SQL).use { stmt ->
            stmt.step()
        }
        if (badFoodLogPortion) {
            return SqliteValidationResult.Invalid(
                "food_log_portions cross-table invariant check (§6.3) failed.",
            )
        }

        val badBarcodeEquivalence = conn.prepare(BARCODE_PRODUCTS_EQUIVALENCE_CHECK_SQL).use { stmt ->
            stmt.step()
        }
        if (badBarcodeEquivalence) {
            return SqliteValidationResult.Invalid(
                "barcode_products UPC-A/EAN-13 equivalence check (§6.5) failed.",
            )
        }

        val badBarcodePortion = conn.prepare(BARCODE_PRODUCT_PORTIONS_CHECK_SQL).use { stmt ->
            stmt.step()
        }
        if (badBarcodePortion) {
            return SqliteValidationResult.Invalid(
                "barcode_product_portions cross-table invariant check (§6.5) failed.",
            )
        }

        val badBarcodeLink = conn.prepare(BARCODE_CUSTOM_FOOD_LINKS_CHECK_SQL).use { stmt ->
            stmt.step()
        }
        if (badBarcodeLink) {
            return SqliteValidationResult.Invalid(
                "barcode_custom_food_links cross-table invariant check (§6.5) failed.",
            )
        }

        return null
    }

    private fun readTableColumns(
        conn: SQLiteConnection,
        tableName: String,
    ): List<ExpectedColumn> {
        return conn.prepare("PRAGMA table_info('$tableName')").use { stmt ->
            buildList {
                while (stmt.step()) {
                    add(
                        ExpectedColumn(
                            name = stmt.getText(1),
                            type = stmt.getText(2),
                            notNull = stmt.getLong(3) != 0L,
                            pk = stmt.getLong(5).toInt(),
                            defaultValue = if (stmt.isNull(4)) null else stmt.getText(4),
                        ),
                    )
                }
            }
        }
    }

    private fun SQLiteConnection.querySingleLong(sql: String): Long {
        return prepare(sql).use { stmt ->
            check(stmt.step()) { "Expected row from '$sql'" }
            stmt.getLong(0)
        }
    }

    private fun SQLiteConnection.queryTextList(sql: String): List<String> {
        return prepare(sql).use { stmt ->
            buildList {
                while (stmt.step()) {
                    add(stmt.getText(0))
                }
            }
        }
    }

    private data class ExpectedColumn(
        val name: String,
        val type: String,
        val notNull: Boolean,
        val pk: Int,
        val defaultValue: String?,
    )

    private data class ExpectedForeignKey(
        val childTable: String,
        val parentTable: String,
        val fromCol: String,
        val toCol: String,
        val onUpdate: String,
        val onDelete: String,
    )

    private data class ExpectedIndex(
        val tableName: String,
        val columns: List<Pair<String, Boolean>>,
        val unique: Boolean = false,
    )

    companion object {
        private const val MIN_SQLITE_FILE_BYTES = 100L
        private const val MAX_SQLITE_SEQUENCE = 9_000_000_000_000_000_000L

        private val SQLITE_MAGIC_BYTES = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)
        private val WITHOUT_ROWID_REGEX = Regex("\\bWITHOUT\\s+ROWID\\b", RegexOption.IGNORE_CASE)

        private fun normalizeSql(sql: String): String =
            sql.replace(Regex("\\s+"), " ").trim()

        private val EXPECTED_TRIGGERS = mapOf(
            "room_fts_content_sync_custom_foods_fts_BEFORE_UPDATE" to normalizeSql(
                "CREATE TRIGGER room_fts_content_sync_custom_foods_fts_BEFORE_UPDATE BEFORE UPDATE ON `custom_foods` BEGIN DELETE FROM `custom_foods_fts` WHERE `rowid`=OLD.`id`; END",
            ),
            "room_fts_content_sync_custom_foods_fts_BEFORE_DELETE" to normalizeSql(
                "CREATE TRIGGER room_fts_content_sync_custom_foods_fts_BEFORE_DELETE BEFORE DELETE ON `custom_foods` BEGIN DELETE FROM `custom_foods_fts` WHERE `rowid`=OLD.`id`; END",
            ),
            "room_fts_content_sync_custom_foods_fts_AFTER_UPDATE" to normalizeSql(
                "CREATE TRIGGER room_fts_content_sync_custom_foods_fts_AFTER_UPDATE AFTER UPDATE ON `custom_foods` BEGIN INSERT INTO `custom_foods_fts`(`rowid`, `name`, `brand`) VALUES (NEW.`id`, NEW.`name`, NEW.`brand`); END",
            ),
            "room_fts_content_sync_custom_foods_fts_AFTER_INSERT" to normalizeSql(
                "CREATE TRIGGER room_fts_content_sync_custom_foods_fts_AFTER_INSERT AFTER INSERT ON `custom_foods` BEGIN INSERT INTO `custom_foods_fts`(`rowid`, `name`, `brand`) VALUES (NEW.`id`, NEW.`name`, NEW.`brand`); END",
            ),
        )

        private val AUTOINCREMENT_TABLES = setOf(
            "custom_foods",
            "custom_food_portions",
            "food_logs",
            "ai_usage_logs",
            "barcode_product_portions",
        )

        private val FTS5_SHADOW_TABLES = setOf(
            "custom_foods_fts_config",
            "custom_foods_fts_data",
            "custom_foods_fts_docsize",
            "custom_foods_fts_idx",
        )

        private val PROTECTED_NON_BASE_INDEX_TABLES = setOf("room_master_table") + FTS5_SHADOW_TABLES

        private val REQUIRED_TABLES = setOf(
            "custom_foods",
            "custom_food_portions",
            "custom_foods_fts",
            "catalog_favorites",
            "food_logs",
            "food_log_catalog_sources",
            "food_log_custom_sources",
            "food_log_portions",
            "daily_goals",
            "daily_goal_timeframe_plans",
            "weight_logs",
            "ai_usage_logs",
            "barcode_products",
            "barcode_product_portions",
            "barcode_custom_food_links",
            "room_master_table",
            "sqlite_sequence",
        ) + FTS5_SHADOW_TABLES

        private val OPTIONAL_METADATA_TABLES = setOf(
            "sqlite_stat1",
            "sqlite_stat4",
            "android_metadata",
        )

        private val ALLOWED_TABLES = REQUIRED_TABLES + OPTIONAL_METADATA_TABLES

        private val EXPECTED_BASE_TABLES: Map<String, List<ExpectedColumn>> = mapOf(
            "custom_foods" to listOf(
                ExpectedColumn("id", "INTEGER", notNull = true, pk = 1, defaultValue = null),
                ExpectedColumn("name", "TEXT", notNull = true, pk = 0, defaultValue = null),
                ExpectedColumn("brand", "TEXT", notNull = true, pk = 0, defaultValue = "''"),
                ExpectedColumn("kcal_per_100g", "REAL", notNull = true, pk = 0, defaultValue = null),
                ExpectedColumn("protein_per_100g", "REAL", notNull = true, pk = 0, defaultValue = null),
                ExpectedColumn("carbs_per_100g", "REAL", notNull = true, pk = 0, defaultValue = null),
                ExpectedColumn("fat_per_100g", "REAL", notNull = true, pk = 0, defaultValue = null),
                ExpectedColumn("is_favorite", "INTEGER", notNull = true, pk = 0, defaultValue = "0"),
                ExpectedColumn("created_at", "INTEGER", notNull = true, pk = 0, defaultValue = null),
                ExpectedColumn("updated_at", "INTEGER", notNull = true, pk = 0, defaultValue = null),
                ExpectedColumn("deleted_at", "INTEGER", notNull = false, pk = 0, defaultValue = null),
            ),
            "custom_food_portions" to listOf(
                ExpectedColumn("id", "INTEGER", notNull = true, pk = 1, defaultValue = null),
                ExpectedColumn("custom_food_id", "INTEGER", notNull = true, pk = 0, defaultValue = null),
                ExpectedColumn("unit_label", "TEXT", notNull = true, pk = 0, defaultValue = null),
                ExpectedColumn("grams_per_unit", "REAL", notNull = true, pk = 0, defaultValue = null),
                ExpectedColumn("default_quantity", "REAL", notNull = true, pk = 0, defaultValue = "1.0"),
                ExpectedColumn("sort_order", "INTEGER", notNull = true, pk = 0, defaultValue = "0"),
            ),
            "catalog_favorites" to listOf(
                ExpectedColumn("catalog_food_id", "INTEGER", notNull = true, pk = 1, defaultValue = null),
                ExpectedColumn("created_at", "INTEGER", notNull = true, pk = 0, defaultValue = null),
            ),
            "food_logs" to listOf(
                ExpectedColumn("id", "INTEGER", notNull = true, pk = 1, defaultValue = null),
                ExpectedColumn("date_iso", "TEXT", notNull = true, pk = 0, defaultValue = null),
                ExpectedColumn("meal_slot", "TEXT", notNull = true, pk = 0, defaultValue = null),
                ExpectedColumn("food_name", "TEXT", notNull = true, pk = 0, defaultValue = null),
                ExpectedColumn("grams", "REAL", notNull = true, pk = 0, defaultValue = null),
                ExpectedColumn("kcal", "REAL", notNull = true, pk = 0, defaultValue = null),
                ExpectedColumn("protein_g", "REAL", notNull = true, pk = 0, defaultValue = null),
                ExpectedColumn("carbs_g", "REAL", notNull = true, pk = 0, defaultValue = null),
                ExpectedColumn("fat_g", "REAL", notNull = true, pk = 0, defaultValue = null),
                ExpectedColumn("ai_source", "TEXT", notNull = true, pk = 0, defaultValue = null),
                ExpectedColumn("notes", "TEXT", notNull = true, pk = 0, defaultValue = "''"),
                ExpectedColumn("created_at", "INTEGER", notNull = true, pk = 0, defaultValue = null),
                ExpectedColumn("updated_at", "INTEGER", notNull = true, pk = 0, defaultValue = null),
                ExpectedColumn("deleted_at", "INTEGER", notNull = false, pk = 0, defaultValue = null),
            ),
            "food_log_catalog_sources" to listOf(
                ExpectedColumn("food_log_id", "INTEGER", notNull = true, pk = 1, defaultValue = null),
                ExpectedColumn("catalog_food_id", "INTEGER", notNull = true, pk = 0, defaultValue = null),
            ),
            "food_log_custom_sources" to listOf(
                ExpectedColumn("food_log_id", "INTEGER", notNull = true, pk = 1, defaultValue = null),
                ExpectedColumn("custom_food_id", "INTEGER", notNull = true, pk = 0, defaultValue = null),
            ),
            "food_log_portions" to listOf(
                ExpectedColumn("food_log_id", "INTEGER", notNull = true, pk = 1, defaultValue = null),
                ExpectedColumn("quantity", "REAL", notNull = true, pk = 0, defaultValue = null),
                ExpectedColumn("unit_label", "TEXT", notNull = true, pk = 0, defaultValue = null),
            ),
            "daily_goals" to listOf(
                ExpectedColumn("effective_date_iso", "TEXT", notNull = true, pk = 1, defaultValue = null),
                ExpectedColumn("goal_mode", "TEXT", notNull = true, pk = 0, defaultValue = null),
                ExpectedColumn("goal_direction", "TEXT", notNull = true, pk = 0, defaultValue = null),
                ExpectedColumn("kcal_target", "INTEGER", notNull = true, pk = 0, defaultValue = null),
                ExpectedColumn("protein_target_g", "INTEGER", notNull = true, pk = 0, defaultValue = null),
                ExpectedColumn("carbs_target_g", "INTEGER", notNull = true, pk = 0, defaultValue = null),
                ExpectedColumn("fat_target_g", "INTEGER", notNull = true, pk = 0, defaultValue = null),
                ExpectedColumn("updated_at", "INTEGER", notNull = true, pk = 0, defaultValue = null),
            ),
            "daily_goal_timeframe_plans" to listOf(
                ExpectedColumn("effective_date_iso", "TEXT", notNull = true, pk = 1, defaultValue = null),
                ExpectedColumn("target_weight_change_kg", "REAL", notNull = true, pk = 0, defaultValue = null),
                ExpectedColumn("timeframe_weeks", "INTEGER", notNull = true, pk = 0, defaultValue = null),
            ),
            "weight_logs" to listOf(
                ExpectedColumn("date_iso", "TEXT", notNull = true, pk = 1, defaultValue = null),
                ExpectedColumn("weight_kg", "REAL", notNull = true, pk = 0, defaultValue = null),
                ExpectedColumn("updated_at", "INTEGER", notNull = true, pk = 0, defaultValue = null),
                ExpectedColumn("deleted_at", "INTEGER", notNull = false, pk = 0, defaultValue = null),
            ),
            "ai_usage_logs" to listOf(
                ExpectedColumn("id", "INTEGER", notNull = true, pk = 1, defaultValue = null),
                ExpectedColumn("timestamp_epoch_ms", "INTEGER", notNull = true, pk = 0, defaultValue = null),
                ExpectedColumn("engine", "TEXT", notNull = true, pk = 0, defaultValue = null),
                ExpectedColumn("success", "INTEGER", notNull = true, pk = 0, defaultValue = null),
            ),
            "barcode_products" to listOf(
                ExpectedColumn("barcode", "TEXT", notNull = true, pk = 1, defaultValue = null),
                ExpectedColumn("name", "TEXT", notNull = true, pk = 0, defaultValue = null),
                ExpectedColumn("brand", "TEXT", notNull = true, pk = 0, defaultValue = "''"),
                ExpectedColumn("kcal_per_100g", "REAL", notNull = true, pk = 0, defaultValue = null),
                ExpectedColumn("protein_per_100g", "REAL", notNull = true, pk = 0, defaultValue = null),
                ExpectedColumn("carbs_per_100g", "REAL", notNull = true, pk = 0, defaultValue = null),
                ExpectedColumn("fat_per_100g", "REAL", notNull = true, pk = 0, defaultValue = null),
                ExpectedColumn("source", "TEXT", notNull = true, pk = 0, defaultValue = null),
                ExpectedColumn("cached_at", "INTEGER", notNull = true, pk = 0, defaultValue = null),
                ExpectedColumn("last_scanned_at", "INTEGER", notNull = true, pk = 0, defaultValue = null),
            ),
            "barcode_product_portions" to listOf(
                ExpectedColumn("id", "INTEGER", notNull = true, pk = 1, defaultValue = null),
                ExpectedColumn("barcode", "TEXT", notNull = true, pk = 0, defaultValue = null),
                ExpectedColumn("unit_label", "TEXT", notNull = true, pk = 0, defaultValue = null),
                ExpectedColumn("grams_per_unit", "REAL", notNull = true, pk = 0, defaultValue = null),
                ExpectedColumn("default_quantity", "REAL", notNull = true, pk = 0, defaultValue = "1.0"),
                ExpectedColumn("sort_order", "INTEGER", notNull = true, pk = 0, defaultValue = "0"),
            ),
            "barcode_custom_food_links" to listOf(
                ExpectedColumn("barcode", "TEXT", notNull = true, pk = 1, defaultValue = null),
                ExpectedColumn("custom_food_id", "INTEGER", notNull = true, pk = 0, defaultValue = null),
            ),
        )

        private val EXPECTED_FOREIGN_KEYS = setOf(
            ExpectedForeignKey("custom_food_portions", "custom_foods", "custom_food_id", "id", "NO ACTION", "CASCADE"),
            ExpectedForeignKey("food_log_catalog_sources", "food_logs", "food_log_id", "id", "NO ACTION", "CASCADE"),
            ExpectedForeignKey("food_log_custom_sources", "food_logs", "food_log_id", "id", "NO ACTION", "CASCADE"),
            ExpectedForeignKey("food_log_custom_sources", "custom_foods", "custom_food_id", "id", "NO ACTION", "CASCADE"),
            ExpectedForeignKey("food_log_portions", "food_logs", "food_log_id", "id", "NO ACTION", "CASCADE"),
            ExpectedForeignKey("daily_goal_timeframe_plans", "daily_goals", "effective_date_iso", "effective_date_iso", "NO ACTION", "CASCADE"),
            ExpectedForeignKey("barcode_product_portions", "barcode_products", "barcode", "barcode", "NO ACTION", "CASCADE"),
            ExpectedForeignKey("barcode_custom_food_links", "barcode_products", "barcode", "barcode", "NO ACTION", "CASCADE"),
            ExpectedForeignKey("barcode_custom_food_links", "custom_foods", "custom_food_id", "id", "NO ACTION", "CASCADE"),
        )

        private val EXPECTED_INDEXES = mapOf(
            "idx_custom_foods_active_favorite" to ExpectedIndex(
                tableName = "custom_foods",
                columns = listOf("deleted_at" to false, "is_favorite" to true, "name" to false),
            ),
            "idx_custom_food_portions_food_sort" to ExpectedIndex(
                tableName = "custom_food_portions",
                columns = listOf("custom_food_id" to false, "sort_order" to false),
                unique = true,
            ),
            "idx_food_logs_active_date" to ExpectedIndex(
                tableName = "food_logs",
                columns = listOf("deleted_at" to false, "date_iso" to false, "created_at" to false),
            ),
            "idx_food_log_catalog_sources_food_id" to ExpectedIndex(
                tableName = "food_log_catalog_sources",
                columns = listOf("catalog_food_id" to false),
            ),
            "idx_food_log_custom_sources_food_id" to ExpectedIndex(
                tableName = "food_log_custom_sources",
                columns = listOf("custom_food_id" to false),
            ),
            "idx_weight_logs_active_date" to ExpectedIndex(
                tableName = "weight_logs",
                columns = listOf("deleted_at" to false, "date_iso" to false, "weight_kg" to false),
            ),
            "idx_ai_usage_engine_time" to ExpectedIndex(
                tableName = "ai_usage_logs",
                columns = listOf("engine" to false, "timestamp_epoch_ms" to false, "success" to false),
            ),
            "idx_barcode_products_last_scanned" to ExpectedIndex(
                tableName = "barcode_products",
                columns = listOf("last_scanned_at" to true, "barcode" to false),
            ),
            "idx_barcode_product_portions_barcode_sort" to ExpectedIndex(
                tableName = "barcode_product_portions",
                columns = listOf("barcode" to false, "sort_order" to false),
                unique = true,
            ),
            "idx_barcode_custom_food_links_food_id" to ExpectedIndex(
                tableName = "barcode_custom_food_links",
                columns = listOf("custom_food_id" to false, "barcode" to false),
            ),
        )

        private fun isFiniteRange(col: String, minSql: String, maxSql: String = "1e9"): String =
            "typeof($col) IN ('integer', 'real') AND $col != 9e999 AND $col != -9e999 AND $col >= $minSql AND $col <= $maxSql"

        private fun isFiniteGreaterThanZero(col: String, maxSql: String = "1e9"): String =
            "typeof($col) IN ('integer', 'real') AND $col != 9e999 AND $col != -9e999 AND $col > 0.0 AND $col <= $maxSql"

        private fun isIsoDate(col: String): String =
            "typeof($col) = 'text' AND length($col) = 10 AND date($col) IS $col"

        private fun nonBlankText(col: String): String =
            "typeof($col) = 'text' AND instr($col, char(0)) = 0 AND length(trim($col, char(9, 10, 11, 12, 13, 32))) > 0"

        private fun isBarcode(col: String): String =
            "typeof($col) = 'text' AND instr($col, char(0)) = 0 AND length($col) BETWEEN 8 AND 14 AND $col NOT GLOB '*[^0-9]*'"

        private fun nonBlankUnitNotGram(col: String): String =
            "${nonBlankText(col)} AND lower(trim($col, char(9, 10, 11, 12, 13, 32))) != 'g'"

        private fun isPositiveInt(col: String): String =
            "typeof($col) = 'integer' AND $col > 0"

        private fun isNonNegInt(col: String): String =
            "typeof($col) = 'integer' AND $col >= 0"

        private fun isBooleanInt(col: String): String =
            "typeof($col) = 'integer' AND $col IN (0, 1)"

        private val DOMAIN_ROW_PREDICATES: List<Pair<String, String>> = listOf(
            "custom_foods" to listOf(
                isPositiveInt("id"),
                nonBlankText("name"),
                "typeof(brand) = 'text'",
                isFiniteRange("kcal_per_100g", "0.0"),
                isFiniteRange("protein_per_100g", "0.0"),
                isFiniteRange("carbs_per_100g", "0.0"),
                isFiniteRange("fat_per_100g", "0.0"),
                isBooleanInt("is_favorite"),
                isNonNegInt("created_at"),
                isNonNegInt("updated_at"),
                "(deleted_at IS NULL OR (typeof(deleted_at) = 'integer' AND deleted_at >= 0))",
            ).joinToString(" AND "),
            "custom_food_portions" to listOf(
                isPositiveInt("id"),
                isPositiveInt("custom_food_id"),
                nonBlankUnitNotGram("unit_label"),
                isFiniteRange("grams_per_unit", "0.1"),
                isFiniteGreaterThanZero("default_quantity"),
                isNonNegInt("sort_order"),
            ).joinToString(" AND "),
            "catalog_favorites" to listOf(
                isPositiveInt("catalog_food_id"),
                isNonNegInt("created_at"),
            ).joinToString(" AND "),
            "food_logs" to listOf(
                isPositiveInt("id"),
                isIsoDate("date_iso"),
                "typeof(meal_slot) = 'text' AND meal_slot IN ('BREAKFAST', 'LUNCH', 'DINNER', 'SNACKS')",
                nonBlankText("food_name"),
                isFiniteRange("grams", "0.0"),
                isFiniteRange("kcal", "0.0"),
                isFiniteRange("protein_g", "0.0"),
                isFiniteRange("carbs_g", "0.0"),
                isFiniteRange("fat_g", "0.0"),
                "typeof(ai_source) = 'text' AND ai_source IN ('MANUAL', 'CATALOG', 'CLOUD_BYOK', 'ON_DEVICE_NANO', 'BARCODE', 'LABEL_OCR')",
                "typeof(notes) = 'text'",
                isNonNegInt("created_at"),
                isNonNegInt("updated_at"),
                "(deleted_at IS NULL OR (typeof(deleted_at) = 'integer' AND deleted_at >= 0))",
            ).joinToString(" AND "),
            "food_log_catalog_sources" to listOf(
                isPositiveInt("food_log_id"),
                isPositiveInt("catalog_food_id"),
            ).joinToString(" AND "),
            "food_log_custom_sources" to listOf(
                isPositiveInt("food_log_id"),
                isPositiveInt("custom_food_id"),
            ).joinToString(" AND "),
            "food_log_portions" to listOf(
                isPositiveInt("food_log_id"),
                isFiniteGreaterThanZero("quantity"),
                nonBlankUnitNotGram("unit_label"),
            ).joinToString(" AND "),
            "daily_goals" to listOf(
                isIsoDate("effective_date_iso"),
                "typeof(goal_mode) = 'text' AND goal_mode IN ('TIMEFRAME_PLAN', 'MANUAL')",
                "typeof(goal_direction) = 'text' AND goal_direction IN ('LOSE', 'MAINTAIN', 'GAIN')",
                "typeof(kcal_target) = 'integer' AND kcal_target >= 1",
                isNonNegInt("protein_target_g"),
                isNonNegInt("carbs_target_g"),
                isNonNegInt("fat_target_g"),
                isNonNegInt("updated_at"),
            ).joinToString(" AND "),
            "daily_goal_timeframe_plans" to listOf(
                isIsoDate("effective_date_iso"),
                isFiniteGreaterThanZero("target_weight_change_kg"),
                "typeof(timeframe_weeks) = 'integer' AND timeframe_weeks >= 1",
            ).joinToString(" AND "),
            "weight_logs" to listOf(
                isIsoDate("date_iso"),
                isFiniteRange("weight_kg", "1.0", "700.0"),
                isNonNegInt("updated_at"),
                "(deleted_at IS NULL OR (typeof(deleted_at) = 'integer' AND deleted_at >= 0))",
            ).joinToString(" AND "),
            "ai_usage_logs" to listOf(
                isPositiveInt("id"),
                isNonNegInt("timestamp_epoch_ms"),
                "typeof(engine) = 'text' AND engine IN ('CLOUD_BYOK', 'ON_DEVICE_NANO')",
                isBooleanInt("success"),
            ).joinToString(" AND "),
            "barcode_products" to listOf(
                isBarcode("barcode"),
                nonBlankText("name"),
                "typeof(brand) = 'text'",
                isFiniteRange("kcal_per_100g", "0.0"),
                isFiniteRange("protein_per_100g", "0.0"),
                isFiniteRange("carbs_per_100g", "0.0"),
                isFiniteRange("fat_per_100g", "0.0"),
                "typeof(source) = 'text' AND source IN ('OPEN_FOOD_FACTS', 'LABEL_OCR', 'USER_MANUAL')",
                isNonNegInt("cached_at"),
                isNonNegInt("last_scanned_at"),
            ).joinToString(" AND "),
            "barcode_product_portions" to listOf(
                isPositiveInt("id"),
                isBarcode("barcode"),
                nonBlankUnitNotGram("unit_label"),
                isFiniteRange("grams_per_unit", "0.1"),
                isFiniteGreaterThanZero("default_quantity"),
                isNonNegInt("sort_order"),
            ).joinToString(" AND "),
            "barcode_custom_food_links" to listOf(
                isBarcode("barcode"),
                isPositiveInt("custom_food_id"),
            ).joinToString(" AND "),
        )

        private val FOOD_LOGS_PROVENANCE_CHECK_SQL = """
            SELECT fl.id
            FROM food_logs fl
            LEFT JOIN food_log_catalog_sources flcat ON flcat.food_log_id = fl.id
            LEFT JOIN food_log_custom_sources flcust ON flcust.food_log_id = fl.id
            WHERE (
                typeof(fl.grams) IN ('integer', 'real')
                AND fl.grams != 9e999
                AND fl.grams != -9e999
                AND fl.grams <= 1e9
                AND (
                    (fl.ai_source = 'MANUAL' AND flcat.food_log_id IS NULL AND flcust.food_log_id IS NULL AND fl.grams >= 0.0)
                    OR (fl.ai_source = 'MANUAL' AND flcat.food_log_id IS NULL AND flcust.food_log_id IS NOT NULL AND typeof(flcust.custom_food_id) = 'integer' AND flcust.custom_food_id > 0 AND fl.grams > 0.0)
                    OR (fl.ai_source = 'CATALOG' AND flcat.food_log_id IS NOT NULL AND typeof(flcat.catalog_food_id) = 'integer' AND flcat.catalog_food_id > 0 AND flcust.food_log_id IS NULL AND fl.grams > 0.0)
                    OR (fl.ai_source IN ('CLOUD_BYOK', 'ON_DEVICE_NANO') AND flcat.food_log_id IS NULL AND flcust.food_log_id IS NULL AND fl.grams > 0.0)
                    OR (fl.ai_source IN ('CLOUD_BYOK', 'ON_DEVICE_NANO') AND flcat.food_log_id IS NULL AND flcust.food_log_id IS NOT NULL AND typeof(flcust.custom_food_id) = 'integer' AND flcust.custom_food_id > 0 AND fl.grams >= 0.1)
                    OR (fl.ai_source IN ('BARCODE', 'LABEL_OCR') AND flcat.food_log_id IS NULL AND flcust.food_log_id IS NULL AND fl.grams > 0.0)
                    OR (fl.ai_source IN ('BARCODE', 'LABEL_OCR') AND flcat.food_log_id IS NULL AND flcust.food_log_id IS NOT NULL AND typeof(flcust.custom_food_id) = 'integer' AND flcust.custom_food_id > 0 AND fl.grams > 0.0)
                )
            ) IS NOT 1;
        """.trimIndent()

        private val DAILY_GOALS_SUBTYPE_CHECK_SQL = """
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
            ) IS NOT 1;
        """.trimIndent()

        private val FOOD_LOG_PORTIONS_CHECK_SQL = """
            SELECT flp.food_log_id
            FROM food_log_portions flp
            LEFT JOIN food_logs fl ON fl.id = flp.food_log_id
            WHERE (
                fl.id IS NOT NULL
                AND typeof(flp.food_log_id) = 'integer'
                AND flp.food_log_id > 0
                AND typeof(flp.quantity) IN ('integer', 'real')
                AND flp.quantity != 9e999
                AND flp.quantity != -9e999
                AND flp.quantity > 0.0
                AND flp.quantity <= 1e9
                AND typeof(flp.unit_label) = 'text'
                AND instr(flp.unit_label, char(0)) = 0
                AND length(trim(flp.unit_label, char(9, 10, 11, 12, 13, 32))) > 0
                AND lower(trim(flp.unit_label, char(9, 10, 11, 12, 13, 32))) != 'g'
            ) IS NOT 1;
        """.trimIndent()

        private val BARCODE_PRODUCTS_EQUIVALENCE_CHECK_SQL = """
            SELECT bp1.barcode
            FROM barcode_products bp1
            JOIN barcode_products bp2 ON bp2.barcode = '0' || bp1.barcode
            WHERE length(bp1.barcode) = 12 AND instr(bp1.barcode, char(0)) = 0;
        """.trimIndent()

        private val BARCODE_PRODUCT_PORTIONS_CHECK_SQL = """
            SELECT bpp.id
            FROM barcode_product_portions bpp
            LEFT JOIN barcode_products bp ON bp.barcode = bpp.barcode
            WHERE (
                bp.barcode IS NOT NULL
                AND typeof(bpp.id) = 'integer'
                AND bpp.id > 0
                AND typeof(bpp.barcode) = 'text'
                AND instr(bpp.barcode, char(0)) = 0
                AND length(bpp.barcode) BETWEEN 8 AND 14
                AND bpp.barcode NOT GLOB '*[^0-9]*'
                AND typeof(bpp.unit_label) = 'text'
                AND instr(bpp.unit_label, char(0)) = 0
                AND length(trim(bpp.unit_label, char(9, 10, 11, 12, 13, 32))) > 0
                AND lower(trim(bpp.unit_label, char(9, 10, 11, 12, 13, 32))) != 'g'
                AND typeof(bpp.grams_per_unit) IN ('integer', 'real')
                AND bpp.grams_per_unit != 9e999
                AND bpp.grams_per_unit != -9e999
                AND bpp.grams_per_unit >= 0.1
                AND bpp.grams_per_unit <= 1e9
                AND typeof(bpp.default_quantity) IN ('integer', 'real')
                AND bpp.default_quantity != 9e999
                AND bpp.default_quantity != -9e999
                AND bpp.default_quantity > 0.0
                AND bpp.default_quantity <= 1e9
                AND typeof(bpp.sort_order) = 'integer'
                AND bpp.sort_order >= 0
            ) IS NOT 1;
        """.trimIndent()

        private val BARCODE_CUSTOM_FOOD_LINKS_CHECK_SQL = """
            SELECT l.barcode
            FROM barcode_custom_food_links l
            LEFT JOIN barcode_products bp ON bp.barcode = l.barcode
            LEFT JOIN custom_foods cf ON cf.id = l.custom_food_id
            WHERE (
                bp.barcode IS NOT NULL
                AND cf.id IS NOT NULL
                AND typeof(l.barcode) = 'text'
                AND instr(l.barcode, char(0)) = 0
                AND length(l.barcode) BETWEEN 8 AND 14
                AND l.barcode NOT GLOB '*[^0-9]*'
                AND typeof(l.custom_food_id) = 'integer'
                AND l.custom_food_id > 0
            ) IS NOT 1;
        """.trimIndent()
    }
}
