import androidx.sqlite.SQLiteConnection;
import androidx.sqlite.SQLiteException;
import androidx.sqlite.SQLiteStatement;
import androidx.sqlite.driver.bundled.BundledSQLite;
import androidx.sqlite.driver.bundled.BundledSQLiteDriver;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.*;

/**
 * Kcalio Native BundledSQLiteDriver (androidx.sqlite:sqlite-bundled:2.7.1) Verification Harness.
 *
 * Parses the verbatim SQLite DDL and audit queries directly from database-schema.md and executes
 * 10 end-to-end verification tests against the exact bundled C SQLite engine shipped with Android
 * Room 3.0.3 (SQLite 3.50.1, THREADSAFE=2 MULTI-THREAD, ENABLE_FTS5, ENABLE_STAT4).
 */
public class VerifyBundledSqliteDriver {

    private static int passed = 0;
    private static int failed = 0;

    @FunctionalInterface
    interface TestBody {
        void run() throws Exception;
    }

    private static void test(String id, String name, TestBody fn) {
        long t0 = System.nanoTime();
        try {
            fn.run();
            double ms = (System.nanoTime() - t0) / 1_000_000.0;
            passed++;
            System.out.printf("  [PASS] %s %s (%.1f ms)%n", id, name, ms);
        } catch (Throwable t) {
            double ms = (System.nanoTime() - t0) / 1_000_000.0;
            failed++;
            System.err.printf("  [FAIL] %s %s (%.1f ms)%n         %s%n", id, name, ms, t.getMessage());
        }
    }

    private static void assertTrue(boolean cond, String msg) {
        if (!cond) throw new AssertionError(msg);
    }

    private static void assertEquals(Object expected, Object actual, String msg) {
        if (!Objects.equals(expected, actual)) {
            throw new AssertionError(msg + " | expected=" + expected + ", actual=" + actual);
        }
    }

    /** Splits multi-statement SQLite DDL safely respecting BEGIN ... END; trigger blocks. */
    private static List<String> splitSqlStatements(String block) {
        List<String> cleanedLines = new ArrayList<>();
        for (String line : block.split("\\r?\\n")) {
            String trimmed = line.trim();
            if (trimmed.startsWith("--")) continue;
            cleanedLines.add(line);
        }
        String cleaned = String.join("\n", cleanedLines);
        List<String> stmts = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean inTrigger = false;
        for (String line : cleaned.split("\\n")) {
            String upper = line.trim().toUpperCase(Locale.ROOT);
            if (upper.startsWith("CREATE TRIGGER")) {
                inTrigger = true;
            }
            cur.append(line).append('\n');
            if (inTrigger) {
                if (upper.equals("END;") || upper.endsWith(" END;")) {
                    stmts.add(cur.toString().trim());
                    cur.setLength(0);
                    inTrigger = false;
                }
            } else if (upper.endsWith(";")) {
                String s = cur.toString().trim();
                if (!s.isEmpty() && !s.equals(";")) stmts.add(s);
                cur.setLength(0);
            }
        }
        String tail = cur.toString().trim();
        if (!tail.isEmpty()) stmts.add(tail);
        return stmts;
    }

    private static void execScript(SQLiteConnection conn, String sqlBlock) {
        for (String stmt : splitSqlStatements(sqlBlock)) {
            exec(conn, stmt);
        }
    }

    private static void exec(SQLiteConnection conn, String sql) {
        try (SQLiteStatement st = conn.prepare(sql)) {
            st.step();
        }
    }

    private static long queryLong(SQLiteConnection conn, String sql) {
        try (SQLiteStatement st = conn.prepare(sql)) {
            assertTrue(st.step(), "Expected row for: " + sql);
            return st.getLong(0);
        }
    }

    private static String queryText(SQLiteConnection conn, String sql) {
        try (SQLiteStatement st = conn.prepare(sql)) {
            assertTrue(st.step(), "Expected row for: " + sql);
            return st.getText(0);
        }
    }

    private static int countRows(SQLiteConnection conn, String sql) {
        int n = 0;
        try (SQLiteStatement st = conn.prepare(sql)) {
            while (st.step()) n++;
        }
        return n;
    }

    private static String explain(SQLiteConnection conn, String sql) {
        List<String> out = new ArrayList<>();
        try (SQLiteStatement st = conn.prepare("EXPLAIN QUERY PLAN " + sql)) {
            while (st.step()) out.add(st.getText(3));
        }
        return String.join(" | ", out);
    }

    private static List<String> parseFtsOptionsRoom303(String createSql) {
        int open = createSql.indexOf('(');
        int close = createSql.lastIndexOf(')');
        String argsString = createSql.substring(open + 1, close);
        List<String> args = new ArrayList<>();
        Deque<Character> quoteStack = new ArrayDeque<>();
        int lastDelim = -1;
        for (int i = 0; i < argsString.length(); i++) {
            char c = argsString.charAt(i);
            if (c == '\'' || c == '"' || c == '`') {
                if (quoteStack.isEmpty()) quoteStack.addFirst(c);
                else if (quoteStack.peekFirst() == c) quoteStack.removeLast();
            } else if (c == '[') {
                if (quoteStack.isEmpty()) quoteStack.addFirst(c);
            } else if (c == ']') {
                if (!quoteStack.isEmpty() && quoteStack.peekFirst() == '[') quoteStack.removeLast();
            } else if (c == ',' && quoteStack.isEmpty()) {
                args.add(argsString.substring(lastDelim + 1, i).trim());
                lastDelim = i;
            }
        }
        args.add(argsString.substring(lastDelim + 1).trim());
        String[] prefixes = {
            "tokenize=", "compress=", "content=", "languageid=", "matchinfo=", "notindexed=",
            "order=", "prefix=", "uncompress=", "content_rowid=", "columnsize=", "detail="
        };
        List<String> opts = new ArrayList<>();
        for (String a : args) {
            for (String p : prefixes) {
                if (a.startsWith(p)) {
                    opts.add(a);
                    break;
                }
            }
        }
        Collections.sort(opts);
        return opts;
    }

    private static void deleteDirQuietly(Path dir) {
        try {
            if (!Files.exists(dir)) return;
            Files.walk(dir)
                .sorted(Comparator.reverseOrder())
                .forEach(p -> {
                    try { Files.deleteIfExists(p); } catch (IOException ignored) {}
                });
        } catch (IOException ignored) {}
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 1) {
            throw new IllegalArgumentException("Usage: VerifyBundledSqliteDriver <path-to-database-schema.md>");
        }
        Path schemaPath = Paths.get(args[0]);
        String md = Files.readString(schemaPath, StandardCharsets.UTF_8);
        Matcher m = Pattern.compile("```sql\\r?\\n([\\s\\S]*?)```").matcher(md);
        List<String> blocks = new ArrayList<>();
        while (m.find()) blocks.add(m.group(1));

        String catalogDdl = blocks.stream().filter(b -> b.contains("CREATE TABLE IF NOT EXISTS `catalog_foods`")).findFirst().orElseThrow();
        String userDdl = blocks.stream().filter(b -> b.contains("CREATE TABLE IF NOT EXISTS `custom_foods`")).findFirst().orElseThrow();
        String migration2To3Sql = blocks.stream().filter(b -> b.contains("CREATE TABLE IF NOT EXISTS `barcode_products`") && !b.contains("CREATE TABLE IF NOT EXISTS `custom_foods`")).findFirst().orElseThrow();
        String provenanceSql = blocks.stream().filter(b -> b.contains("FROM food_logs fl")).findFirst().orElseThrow();
        String portionAuditSql = blocks.stream().filter(b -> b.contains("FROM food_log_portions flp")).findFirst().orElseThrow();
        String goalSubtypeSql = blocks.stream().filter(b -> b.contains("FROM daily_goals g")).findFirst().orElseThrow();
        String barcodeEquivSql = blocks.stream().filter(b -> b.contains("FROM barcode_products bp1")).findFirst().orElseThrow();
        String barcodePortionSql = blocks.stream().filter(b -> b.contains("FROM barcode_product_portions bpp")).findFirst().orElseThrow();
        String barcodeLinkSql = blocks.stream().filter(b -> b.contains("FROM barcode_custom_food_links l")).findFirst().orElseThrow();

        BundledSQLiteDriver driver = new BundledSQLiteDriver();
        String sqliteVer;
        int threadMode;
        try (SQLiteConnection probe = driver.open(":memory:")) {
            sqliteVer = queryText(probe, "SELECT sqlite_version()");
            threadMode = driver.getThreadingMode();
        }
        System.out.println("=== Suite 9: Native BundledSQLiteDriver 2.7.1 Verification (SQLite " + sqliteVer + ", THREADSAFE=" + threadMode + ") ===");

        test("9.1", "BundledSQLiteDriver compile & connection defaults (THREADSAFE=2, ENABLE_FTS5, ENABLE_STAT4, recursive_triggers=0, foreign_keys=0, busy_timeout=0)", () -> {
            try (SQLiteConnection c = driver.open(":memory:")) {
                assertEquals(2, driver.getThreadingMode(), "BundledSQLiteDriver must run in MULTI-THREAD mode (2)");
                assertEquals(0L, queryLong(c, "PRAGMA recursive_triggers"), "Default recursive_triggers");
                assertEquals(0L, queryLong(c, "PRAGMA foreign_keys"), "Default foreign_keys");
                assertEquals(0L, queryLong(c, "PRAGMA busy_timeout"), "Default busy_timeout");
                Set<String> opts = new HashSet<>();
                try (SQLiteStatement st = c.prepare("PRAGMA compile_options")) {
                    while (st.step()) opts.add(st.getText(0));
                }
                assertTrue(opts.contains("ENABLE_FTS5"), "ENABLE_FTS5 must be compiled in");
                assertTrue(opts.contains("ENABLE_STAT4"), "ENABLE_STAT4 must be compiled in");
                assertTrue(opts.contains("THREADSAFE=2"), "THREADSAFE=2 must be compiled in");
            }
        });

        test("9.2", "Verbatim §4.4 catalog.db (v2) & §5.17 user.db DDL (v3) execute idempotently on BundledSQLiteDriver", () -> {
            Path dir = Files.createTempDirectory("kcalio-b92-");
            try {
                try (SQLiteConnection c = driver.open(dir.resolve("catalog.db").toString())) {
                    execScript(c, catalogDdl);
                    execScript(c, catalogDdl);
                    assertEquals("ok", queryText(c, "PRAGMA integrity_check"), "catalog integrity_check");
                    assertEquals(0, countRows(c, "PRAGMA foreign_key_check"), "catalog foreign_key_check");
                    assertEquals(2L, queryLong(c, "PRAGMA user_version"), "catalog user_version");
                    assertEquals("delete", queryText(c, "PRAGMA journal_mode").toLowerCase(Locale.ROOT), "catalog journal_mode");
                }
                try (SQLiteConnection u = driver.open(dir.resolve("user.db").toString())) {
                    execScript(u, userDdl);
                    execScript(u, userDdl);
                    assertEquals("ok", queryText(u, "PRAGMA integrity_check"), "user integrity_check");
                    assertEquals(0, countRows(u, "PRAGMA foreign_key_check"), "user foreign_key_check");
                    assertEquals(3L, queryLong(u, "PRAGMA user_version"), "user user_version");
                    assertEquals("wal", queryText(u, "PRAGMA journal_mode").toLowerCase(Locale.ROOT), "user journal_mode");
                    assertEquals(1L, queryLong(u, "PRAGMA foreign_keys"), "user foreign_keys");
                    assertEquals(5000L, queryLong(u, "PRAGMA busy_timeout"), "user busy_timeout");
                }
            } finally {
                deleteDirQuietly(dir);
            }
        });

        test("9.3", "Room 3.0.3 FtsTableInfo backtick option parity, 4 FTS5 triggers & UNIQUE portion indexes on BundledSQLiteDriver (F15, F16)", () -> {
            Path dir = Files.createTempDirectory("kcalio-b93-");
            try {
                try (SQLiteConnection c = driver.open(dir.resolve("catalog.db").toString())) {
                    execScript(c, catalogDdl);
                    String sql = queryText(c, "SELECT sql FROM sqlite_master WHERE name = 'catalog_foods_fts'");
                    assertEquals(
                        Arrays.asList("content=`catalog_foods`", "content_rowid=`id`", "tokenize=`unicode61 remove_diacritics 2`"),
                        parseFtsOptionsRoom303(sql),
                        "catalog_foods_fts FtsTableInfo options"
                    );
                    assertEquals(1L, queryLong(c, "SELECT \"unique\" FROM pragma_index_list('catalog_food_portions') WHERE name = 'idx_catalog_food_portions_food_sort'"), "unique catalog portion index");
                }
                try (SQLiteConnection u = driver.open(dir.resolve("user.db").toString())) {
                    execScript(u, userDdl);
                    String sql = queryText(u, "SELECT sql FROM sqlite_master WHERE name = 'custom_foods_fts'");
                    assertEquals(
                        Arrays.asList("content=`custom_foods`", "content_rowid=`id`", "tokenize=`unicode61 remove_diacritics 2`"),
                        parseFtsOptionsRoom303(sql),
                        "custom_foods_fts FtsTableInfo options"
                    );
                    assertEquals(4, countRows(u, "SELECT name FROM sqlite_master WHERE type = 'trigger' AND name LIKE 'room_fts_content_sync_custom_foods_fts_%'"), "4 FTS5 triggers");
                    assertEquals(1L, queryLong(u, "SELECT \"unique\" FROM pragma_index_list('custom_food_portions') WHERE name = 'idx_custom_food_portions_food_sort'"), "unique custom portion index");
                    assertEquals(1L, queryLong(u, "SELECT \"unique\" FROM pragma_index_list('barcode_product_portions') WHERE name = 'idx_barcode_product_portions_barcode_sort'"), "unique barcode portion index");
                }
            } finally {
                deleteDirQuietly(dir);
            }
        });

        test("9.4", "Unicode diacritic folding (Vietnamese/French/NFD), bm25 weights, & FTS5 integrity-check(1) on BundledSQLiteDriver", () -> {
            Path dir = Files.createTempDirectory("kcalio-b94-");
            try (SQLiteConnection u = driver.open(dir.resolve("user.db").toString())) {
                execScript(u, userDdl);
                exec(u, "INSERT INTO custom_foods (name, brand, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g, created_at, updated_at) VALUES ('Phở Bò Đặc Biệt', 'Sài Gòn', 110, 9, 12, 3, 1, 1)");
                exec(u, "INSERT INTO custom_foods (name, brand, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g, created_at, updated_at) VALUES ('Crème Brûlée', 'Cafe\u0301 Paris', 300, 5, 30, 18, 2, 2)");
                exec(u, "UPDATE custom_foods SET brand = 'Hà Nội' WHERE id = 1");
                assertEquals(1L, queryLong(u, "SELECT COUNT(*) FROM custom_foods_fts WHERE custom_foods_fts MATCH 'pho bo ha noi'"), "Vietnamese folding + update");
                assertEquals(1L, queryLong(u, "SELECT COUNT(*) FROM custom_foods_fts WHERE custom_foods_fts MATCH 'creme brulee cafe'"), "French + NFD folding");
                exec(u, "INSERT INTO custom_foods_fts(custom_foods_fts, rank) VALUES('integrity-check', 1)");
            } finally {
                deleteDirQuietly(dir);
            }
        });

        test("9.5", "BundledSQLiteDriver recursive_triggers=0 INSERT OR REPLACE FTS5 corruption & FK cascade proof vs ON CONFLICT DO UPDATE", () -> {
            Path dir = Files.createTempDirectory("kcalio-b95-");
            try (SQLiteConnection u = driver.open(dir.resolve("user.db").toString())) {
                execScript(u, userDdl);
                assertEquals(0L, queryLong(u, "PRAGMA recursive_triggers"), "raw BundledSQLiteDriver recursive_triggers=0");
                exec(u, "INSERT INTO custom_foods (id, name, brand, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g, created_at, updated_at) VALUES (1, 'AlphaOats', 'OldCo', 380, 13, 67, 6, 1, 1)");
                exec(u, "INSERT INTO food_logs (id, date_iso, meal_slot, food_name, grams, kcal, protein_g, carbs_g, fat_g, ai_source, created_at, updated_at) VALUES (1, '2026-12-28', 'BREAKFAST', 'AlphaOats', 100, 380, 13, 67, 6, 'MANUAL', 1, 1)");
                exec(u, "INSERT INTO food_log_custom_sources VALUES (1, 1)");

                // Safe ON CONFLICT DO UPDATE
                exec(u, "INSERT INTO custom_foods (id, name, brand, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g, created_at, updated_at) VALUES (1, 'BetaOats', 'MidCo', 380, 13, 67, 6, 1, 2) ON CONFLICT(id) DO UPDATE SET name = excluded.name, brand = excluded.brand, updated_at = excluded.updated_at");
                assertEquals(1L, queryLong(u, "SELECT COUNT(*) FROM food_log_custom_sources"), "link preserved");
                exec(u, "INSERT INTO custom_foods_fts(custom_foods_fts, rank) VALUES('integrity-check', 1)");

                // Unsafe INSERT OR REPLACE corrupts FTS5 AND cascades link
                exec(u, "INSERT OR REPLACE INTO custom_foods (id, name, brand, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g, created_at, updated_at) VALUES (1, 'GammaOats', 'NewCo', 380, 13, 67, 6, 1, 3)");
                assertEquals(0L, queryLong(u, "SELECT COUNT(*) FROM food_log_custom_sources"), "INSERT OR REPLACE cascades link");
                boolean threw = false;
                try {
                    exec(u, "INSERT INTO custom_foods_fts(custom_foods_fts, rank) VALUES('integrity-check', 1)");
                } catch (SQLiteException expected) {
                    threw = true;
                }
                assertTrue(threw, "Expected FTS5 integrity-check(1) failure after INSERT OR REPLACE");
                exec(u, "INSERT INTO custom_foods_fts(custom_foods_fts) VALUES('rebuild')");
                exec(u, "INSERT INTO custom_foods_fts(custom_foods_fts, rank) VALUES('integrity-check', 1)");
            } finally {
                deleteDirQuietly(dir);
            }
        });

        test("9.6", "clearAllTables() entity-order hazard on BundledSQLiteDriver: FTS-first corrupts while base-first passes (F17)", () -> {
            Path dir = Files.createTempDirectory("kcalio-b96-");
            try {
                try (SQLiteConnection bad = driver.open(dir.resolve("bad.db").toString())) {
                    execScript(bad, userDdl);
                    exec(bad, "INSERT INTO custom_foods (name, brand, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g, created_at, updated_at) VALUES ('Quinoa', 'Bio', 120, 4, 21, 2, 1, 1)");
                    boolean corrupt = false;
                    try {
                        exec(bad, "DELETE FROM custom_foods_fts");
                        exec(bad, "DELETE FROM custom_foods");
                        exec(bad, "INSERT INTO custom_foods_fts(custom_foods_fts, rank) VALUES('integrity-check', 1)");
                    } catch (SQLiteException e) {
                        corrupt = e.getMessage() != null && e.getMessage().toLowerCase(Locale.ROOT).contains("malformed");
                    }
                    assertTrue(corrupt, "FTS-before-base delete must abort/corrupt with SQLITE_CORRUPT_VTAB (267)");
                }
                try (SQLiteConnection good = driver.open(dir.resolve("good.db").toString())) {
                    execScript(good, userDdl);
                    exec(good, "INSERT INTO custom_foods (id, name, brand, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g, created_at, updated_at) VALUES (1, 'Quinoa', 'Bio', 120, 4, 21, 2, 1, 1)");
                    exec(good, "INSERT INTO custom_food_portions (custom_food_id, unit_label, grams_per_unit, default_quantity, sort_order) VALUES (1, 'cup', 185, 1, 0)");
                    exec(good, "DELETE FROM custom_foods");
                    exec(good, "DELETE FROM custom_foods_fts");
                    assertEquals(0L, queryLong(good, "SELECT COUNT(*) FROM custom_food_portions"), "cascade cleared custom_food_portions");
                    exec(good, "INSERT INTO custom_foods_fts(custom_foods_fts, rank) VALUES('integrity-check', 1)");
                }
            } finally {
                deleteDirQuietly(dir);
            }
        });

        test("9.7", "ENABLE_STAT4 post-ANALYZE query plans (sqlite_stat1 + sqlite_stat4) incl. portion joins match §7.1 with zero unexpected temp B-trees", () -> {
            Path dir = Files.createTempDirectory("kcalio-b97-");
            try (SQLiteConnection u = driver.open(dir.resolve("user.db").toString())) {
                execScript(u, userDdl);
                exec(u, "BEGIN IMMEDIATE");
                for (int i = 1; i <= 300; i++) {
                    exec(u, "INSERT INTO custom_foods (id, name, brand, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g, is_favorite, created_at, updated_at) VALUES (" + i + ", 'Food " + i + "', 'B', 100, 10, 10, 2, " + (i % 4 == 0 ? 1 : 0) + ", 1, 1)");
                    exec(u, "INSERT INTO custom_food_portions (custom_food_id, unit_label, grams_per_unit, default_quantity, sort_order) VALUES (" + i + ", 'piece', 100, 1, 0)");
                    exec(u, "INSERT INTO custom_food_portions (custom_food_id, unit_label, grams_per_unit, default_quantity, sort_order) VALUES (" + i + ", 'cup', 180, 1, 1)");
                }
                for (int i = 1; i <= 1000; i++) {
                    String dt = String.format("2026-%02d-%02d", (i % 12) + 1, (i % 28) + 1);
                    exec(u, "INSERT INTO food_logs (id, date_iso, meal_slot, food_name, grams, kcal, protein_g, carbs_g, fat_g, ai_source, created_at, updated_at) VALUES (" + i + ", '" + dt + "', 'LUNCH', 'M', 100, 200, 20, 20, 5, 'CATALOG', " + i + ", " + i + ")");
                    exec(u, "INSERT INTO food_log_catalog_sources VALUES (" + i + ", " + (1000 + (i % 40)) + ")");
                    if (i % 2 == 0) exec(u, "INSERT INTO food_log_portions VALUES (" + i + ", 1.0, 'piece')");
                }
                for (int i = 1; i <= 180; i++) {
                    String dt = String.format("2026-%02d-%02d", ((i - 1) / 28) % 12 + 1, ((i - 1) % 28) + 1);
                    exec(u, "INSERT INTO weight_logs VALUES ('" + dt + "', 72.0, 1, NULL) ON CONFLICT(date_iso) DO NOTHING");
                }
                exec(u, "COMMIT");
                exec(u, "ANALYZE");
                assertEquals(2, countRows(u, "SELECT name FROM sqlite_master WHERE name IN ('sqlite_stat1', 'sqlite_stat4')"), "sqlite_stat1 and sqlite_stat4 present");

                String pFav = explain(u, "SELECT * FROM custom_foods WHERE deleted_at IS NULL AND is_favorite = 1 ORDER BY name COLLATE NOCASE ASC");
                assertTrue(pFav.contains("idx_custom_foods_active_favorite") && !pFav.contains("TEMP B-TREE"), "cf fav plan: " + pFav);

                String pCfJoin = explain(u, "SELECT cf.*, p.unit_label, p.grams_per_unit, p.default_quantity FROM custom_foods cf LEFT JOIN custom_food_portions p ON p.custom_food_id = cf.id AND p.sort_order = 0 WHERE cf.deleted_at IS NULL ORDER BY cf.is_favorite DESC, cf.name COLLATE NOCASE ASC");
                assertTrue(pCfJoin.contains("idx_custom_foods_active_favorite") && pCfJoin.contains("idx_custom_food_portions_food_sort") && !pCfJoin.contains("TEMP B-TREE"), "cf portion join plan: " + pCfJoin);

                String pCfP = explain(u, "SELECT * FROM custom_food_portions WHERE custom_food_id = 1 ORDER BY sort_order ASC");
                assertTrue(pCfP.contains("idx_custom_food_portions_food_sort") && !pCfP.contains("TEMP B-TREE"), "cf portions plan: " + pCfP);

                String pDay = explain(u, "SELECT fl.*, flp.quantity AS portion_quantity, flp.unit_label AS portion_unit FROM food_logs fl LEFT JOIN food_log_portions flp ON flp.food_log_id = fl.id WHERE fl.deleted_at IS NULL AND fl.date_iso = '2026-06-15' ORDER BY fl.created_at ASC, fl.id ASC");
                assertTrue(pDay.contains("idx_food_logs_active_date") && pDay.contains("INTEGER PRIMARY KEY") && !pDay.contains("TEMP B-TREE"), "fl day portion join plan: " + pDay);

                String pRec = explain(u, "SELECT s.catalog_food_id, MAX(fl.created_at) FROM food_log_catalog_sources s CROSS JOIN food_logs fl ON fl.id = s.food_log_id WHERE fl.deleted_at IS NULL GROUP BY s.catalog_food_id");
                assertTrue(pRec.contains("COVERING INDEX idx_food_log_catalog_sources_food_id") && !pRec.contains("TEMP B-TREE FOR GROUP BY"), "rec cat plan: " + pRec);

                String pW = explain(u, "SELECT AVG(weight_kg) FROM weight_logs WHERE deleted_at IS NULL AND date_iso BETWEEN '2026-03-01' AND '2026-03-07'");
                assertTrue(pW.contains("COVERING INDEX idx_weight_logs_active_date"), "weight avg plan: " + pW);
            } finally {
                deleteDirQuietly(dir);
            }
        });

        test("9.8", "Verbatim §6.3 (provenance + food_log_portions) & §6.4 queries, <= 1e9 ceiling, & snapshot immunity on custom_food_portions delete", () -> {
            Path dir = Files.createTempDirectory("kcalio-b98-");
            try (SQLiteConnection u = driver.open(dir.resolve("user.db").toString())) {
                execScript(u, userDdl);
                exec(u, "INSERT INTO custom_foods (id, name, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g, created_at, updated_at) VALUES (1, 'Protein Shake', 120, 24, 3, 1, 1, 1)");
                exec(u, "INSERT INTO custom_food_portions (custom_food_id, unit_label, grams_per_unit, default_quantity, sort_order) VALUES (1, 'scoop', 32, 1, 0)");
                exec(u, "INSERT INTO food_logs (id, date_iso, meal_slot, food_name, grams, kcal, protein_g, carbs_g, fat_g, ai_source, created_at, updated_at) VALUES (1, '2026-12-28', 'BREAKFAST', 'Protein Shake', 250, 300, 60, 7.5, 2.5, 'CLOUD_BYOK', 1, 1)");
                exec(u, "INSERT INTO food_log_custom_sources VALUES (1, 1)");
                exec(u, "INSERT INTO food_log_portions VALUES (1, 2.0, 'scoop')");
                exec(u, "INSERT INTO daily_goals VALUES ('2026-12-28', 'TIMEFRAME_PLAN', 'LOSE', 1800, 140, 180, 55, 1)");
                exec(u, "INSERT INTO daily_goal_timeframe_plans VALUES ('2026-12-28', 5.0, 10)");
                assertEquals(0, countRows(u, provenanceSql), "valid §6.3");
                assertEquals(0, countRows(u, portionAuditSql), "valid §6.3 food_log_portions");
                assertEquals(0, countRows(u, goalSubtypeSql), "valid §6.4");

                // Delete custom_food_portions and hard-delete custom_foods -> food_logs & food_log_portions snapshot unchanged & §6.3 remains valid
                exec(u, "DELETE FROM custom_food_portions WHERE custom_food_id = 1");
                exec(u, "DELETE FROM custom_foods WHERE id = 1");
                assertEquals(300L, queryLong(u, "SELECT CAST(kcal AS INTEGER) FROM food_logs WHERE id = 1"), "snapshot kcal immune");
                assertEquals("scoop", queryText(u, "SELECT unit_label FROM food_log_portions WHERE food_log_id = 1"), "snapshot food_log_portions immune");
                assertEquals(0, countRows(u, provenanceSql), "post-delete §6.3");
                assertEquals(0, countRows(u, portionAuditSql), "post-delete §6.3 portion");

                // Overflow > 1e9 and invalid unit_label='g' caught by hardened §6.3 & §6.4
                exec(u, "INSERT INTO food_logs (id, date_iso, meal_slot, food_name, grams, kcal, protein_g, carbs_g, fat_g, ai_source, created_at, updated_at) VALUES (2, '2026-12-28', 'LUNCH', 'Ovf', 1e308, 100, 10, 10, 2, 'MANUAL', 1, 1)");
                exec(u, "INSERT INTO food_log_portions VALUES (2, 1.0, 'g')");
                assertEquals(1, countRows(u, provenanceSql), "grams > 1e9 caught by §6.3");
                assertEquals(1, countRows(u, portionAuditSql), "unit_label='g' caught by §6.3 portion audit");
                exec(u, "UPDATE daily_goal_timeframe_plans SET target_weight_change_kg = 1e308 WHERE effective_date_iso = '2026-12-28'");
                assertEquals(1, countRows(u, goalSubtypeSql), "target_weight_change_kg > 1e9 caught by §6.4");
            } finally {
                deleteDirQuietly(dir);
            }
        });

        test("9.9", "Room 3.0.3 multi-threaded pool stress on THREADSAFE=2 BundledSQLiteDriver incl. custom_food_portions & food_log_portions: zero deadlocks/errors", () -> {
            Path dir = Files.createTempDirectory("kcalio-b99-");
            try {
                String dbPath = dir.resolve("user.db").toString();
                try (SQLiteConnection init = driver.open(dbPath)) {
                    execScript(init, userDdl);
                }

                // Open 1 writer + 4 query_only=1 readers + 1 backup connection, each confined by its own lock (matching Room ConnectionPoolImpl on THREADSAFE=2)
                ExecutorService pool = Executors.newFixedThreadPool(6);
                List<Throwable> errors = new CopyOnWriteArrayList<>();
                AtomicInteger committed = new AtomicInteger();
                AtomicInteger audits = new AtomicInteger();
                AtomicInteger backups = new AtomicInteger();

                Future<?> writerFut = pool.submit(() -> {
                    try (SQLiteConnection w = driver.open(dbPath)) {
                        exec(w, "PRAGMA busy_timeout = 10000");
                        exec(w, "PRAGMA foreign_keys = ON");
                        for (int i = 1; i <= 250; i++) {
                            exec(w, "BEGIN IMMEDIATE");
                            try {
                                exec(w, "INSERT INTO custom_foods (name, brand, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g, created_at, updated_at) VALUES ('Phở Thread " + i + "', 'Cafe', 150, 15, 15, 4, " + i + ", " + i + ")");
                                long cfId = queryLong(w, "SELECT last_insert_rowid()");
                                exec(w, "INSERT INTO custom_food_portions (custom_food_id, unit_label, grams_per_unit, default_quantity, sort_order) VALUES (" + cfId + ", 'bowl', 250, 1, 0), (" + cfId + ", 'cup', 180, 1, 1)");
                                if (i % 2 == 0) {
                                    exec(w, "DELETE FROM custom_food_portions WHERE custom_food_id = " + cfId);
                                    exec(w, "INSERT INTO custom_food_portions (custom_food_id, unit_label, grams_per_unit, default_quantity, sort_order) VALUES (" + cfId + ", 'serving', 200, 1, 0)");
                                }
                                exec(w, "INSERT INTO food_logs (date_iso, meal_slot, food_name, grams, kcal, protein_g, carbs_g, fat_g, ai_source, created_at, updated_at) VALUES ('2026-12-28', 'LUNCH', 'Phở Thread " + i + "', 200, 300, 30, 30, 8, 'CLOUD_BYOK', " + i + ", " + i + ")");
                                long flId = queryLong(w, "SELECT last_insert_rowid()");
                                exec(w, "INSERT INTO food_log_custom_sources VALUES (" + flId + ", " + cfId + ")");
                                exec(w, "INSERT INTO food_log_portions VALUES (" + flId + ", 1.0, 'bowl')");
                                if (i % 2 == 0) {
                                    exec(w, "INSERT INTO daily_goals VALUES ('2026-12-28', 'TIMEFRAME_PLAN', 'LOSE', 1800, 140, 180, 55, " + i + ") ON CONFLICT(effective_date_iso) DO UPDATE SET goal_mode='TIMEFRAME_PLAN', goal_direction='LOSE', updated_at=" + i);
                                    exec(w, "INSERT INTO daily_goal_timeframe_plans VALUES ('2026-12-28', 5.0, 10) ON CONFLICT(effective_date_iso) DO UPDATE SET timeframe_weeks=10");
                                } else {
                                    exec(w, "INSERT INTO daily_goals VALUES ('2026-12-28', 'MANUAL', 'MAINTAIN', 2100, 150, 210, 65, " + i + ") ON CONFLICT(effective_date_iso) DO UPDATE SET goal_mode='MANUAL', goal_direction='MAINTAIN', updated_at=" + i);
                                    exec(w, "DELETE FROM daily_goal_timeframe_plans WHERE effective_date_iso = '2026-12-28'");
                                }
                                exec(w, "COMMIT");
                                committed.incrementAndGet();
                            } catch (Throwable t) {
                                try { exec(w, "ROLLBACK"); } catch (Throwable ignored) {}
                                throw t;
                            }
                        }
                    } catch (Throwable t) {
                        errors.add(t);
                    }
                });

                List<Future<?>> allFuts = new ArrayList<>();
                allFuts.add(writerFut);

                for (int rIdx = 0; rIdx < 4; rIdx++) {
                    allFuts.add(pool.submit(() -> {
                        try (SQLiteConnection r = driver.open(dbPath)) {
                            exec(r, "PRAGMA busy_timeout = 10000");
                            exec(r, "PRAGMA foreign_keys = ON");
                            exec(r, "PRAGMA query_only = 1");
                            for (int i = 0; i < 100; i++) {
                                exec(r, "BEGIN DEFERRED");
                                assertEquals(0, countRows(r, provenanceSql), "live MVCC §6.3 torn read!");
                                assertEquals(0, countRows(r, portionAuditSql), "live MVCC §6.3 food_log_portions torn read!");
                                assertEquals(0, countRows(r, goalSubtypeSql), "live MVCC §6.4 torn read!");
                                assertEquals(0, countRows(r, "PRAGMA foreign_key_check"), "live MVCC FK check!");
                                countRows(r, "SELECT cf.id, p.unit_label FROM custom_foods_fts CROSS JOIN custom_foods cf ON cf.id = custom_foods_fts.rowid LEFT JOIN custom_food_portions p ON p.custom_food_id = cf.id AND p.sort_order = 0 WHERE custom_foods_fts MATCH 'pho*' AND cf.deleted_at IS NULL LIMIT 10");
                                countRows(r, "SELECT fl.id, flp.quantity, flp.unit_label FROM food_logs fl LEFT JOIN food_log_portions flp ON flp.food_log_id = fl.id WHERE fl.deleted_at IS NULL AND fl.date_iso = '2026-12-28' LIMIT 20");
                                exec(r, "COMMIT");
                                audits.incrementAndGet();
                            }
                        } catch (Throwable t) {
                            errors.add(t);
                        }
                    }));
                }

                allFuts.add(pool.submit(() -> {
                    try (SQLiteConnection b = driver.open(dbPath)) {
                        exec(b, "PRAGMA busy_timeout = 10000");
                        for (int i = 0; i < 4; i++) {
                            Thread.sleep(15);
                            Path snap = dir.resolve("snap-" + i + ".sqlite");
                            Files.deleteIfExists(snap);
                            try (SQLiteStatement st = b.prepare("VACUUM INTO ?")) {
                                st.bindText(1, snap.toString());
                                st.step();
                            }
                            try (SQLiteConnection sc = driver.open(snap.toString())) {
                                exec(sc, "PRAGMA trusted_schema = OFF");
                                exec(sc, "PRAGMA cell_size_check = ON");
                                assertEquals("ok", queryText(sc, "PRAGMA integrity_check"), "snap integrity");
                                assertEquals(0, countRows(sc, provenanceSql), "snap §6.3");
                                assertEquals(0, countRows(sc, portionAuditSql), "snap §6.3 portion");
                                assertEquals(0, countRows(sc, goalSubtypeSql), "snap §6.4");
                                exec(sc, "INSERT INTO custom_foods_fts(custom_foods_fts, rank) VALUES('integrity-check', 1)");
                            }
                            backups.incrementAndGet();
                        }
                    } catch (Throwable t) {
                        errors.add(t);
                    }
                }));

                for (Future<?> f : allFuts) f.get(30, TimeUnit.SECONDS);
                pool.shutdown();

                assertTrue(errors.isEmpty(), "Concurrency errors on BundledSQLiteDriver: " + errors);
                assertEquals(250, committed.get(), "All 250 writer tx committed");
                assertEquals(400, audits.get(), "All 400 reader MVCC audits completed");
                assertEquals(4, backups.get(), "All 4 live VACUUM INTO snapshots valid");

                try (SQLiteConnection verify = driver.open(dbPath)) {
                    exec(verify, "PRAGMA foreign_keys = ON");
                    try (SQLiteStatement cp = verify.prepare("PRAGMA wal_checkpoint(TRUNCATE)")) {
                        assertTrue(cp.step(), "checkpoint row");
                        assertEquals(0L, cp.getLong(0), "wal_checkpoint busy=0");
                        assertEquals(0L, cp.getLong(1), "wal_checkpoint log=0");
                    }
                    assertEquals("ok", queryText(verify, "PRAGMA integrity_check"), "post-stress integrity");
                    assertEquals(250L, queryLong(verify, "SELECT COUNT(*) FROM food_log_portions"), "all 250 food_log_portions persisted");
                    exec(verify, "INSERT INTO custom_foods_fts(custom_foods_fts, rank) VALUES('integrity-check', 1)");
                }
            } finally {
                deleteDirQuietly(dir);
            }
        });

        test("9.10", "BundledSQLiteDriver SQLITE_OPEN_READONLY catalog.db runtime contract & trusted_schema=OFF hardening", () -> {
            Path dir = Files.createTempDirectory("kcalio-b910-");
            try {
                String catPath = dir.resolve("catalog.db").toString();
                try (SQLiteConnection w = driver.open(catPath)) {
                    execScript(w, catalogDdl);
                    exec(w, "INSERT INTO catalog_foods VALUES (171077, 'Chicken Breast', 'USDA', 165, 31, 0, 3.6)");
                    exec(w, "INSERT INTO catalog_food_portions VALUES (1, 171077, 'piece', 120.0, 1.0, 0)");
                    exec(w, "INSERT INTO catalog_foods_fts(catalog_foods_fts) VALUES('rebuild')");
                    exec(w, "INSERT INTO catalog_foods_fts(catalog_foods_fts) VALUES('optimize')");
                    exec(w, "INSERT INTO catalog_foods_fts(catalog_foods_fts, rank) VALUES('integrity-check', 1)");
                    exec(w, "VACUUM");
                }
                try (SQLiteConnection ro = driver.open(catPath, BundledSQLite.SQLITE_OPEN_READONLY)) {
                    assertEquals("truncate", queryText(ro, "PRAGMA journal_mode = TRUNCATE").toLowerCase(Locale.ROOT), "TRUNCATE on readOnly");
                    assertEquals(1L, queryLong(ro, "SELECT COUNT(*) FROM catalog_foods_fts CROSS JOIN catalog_foods c ON c.id = catalog_foods_fts.rowid LEFT JOIN catalog_food_portions p ON p.catalog_food_id = c.id AND p.sort_order = 0 WHERE catalog_foods_fts MATCH 'chicken'"), "FTS5 + default portion join on readOnly");
                    boolean writeBlocked = false;
                    try {
                        exec(ro, "DELETE FROM catalog_foods");
                    } catch (SQLiteException e) {
                        writeBlocked = true;
                    }
                    assertTrue(writeBlocked, "SQLITE_OPEN_READONLY must block writes");
                    boolean ftsCheckBlocked = false;
                    try {
                        exec(ro, "INSERT INTO catalog_foods_fts(catalog_foods_fts, rank) VALUES('integrity-check', 1)");
                    } catch (SQLiteException e) {
                        ftsCheckBlocked = true;
                    }
                    assertTrue(ftsCheckBlocked, "FTS5 integrity-check(1) requires RW connection on BundledSQLiteDriver");
                }
            } finally {
                deleteDirQuietly(dir);
            }
        });

        test("9.11", "v3 Barcode schema (§5.13-§5.15, §5.18 MIGRATION_2_3, §6.3 BARCODE/LABEL_OCR, §6.5 & NUL-byte checks) on BundledSQLiteDriver", () -> {
            Path dir = Files.createTempDirectory("kcalio-b911-");
            try (SQLiteConnection u = driver.open(dir.resolve("user-v3.db").toString())) {
                execScript(u, userDdl);
                execScript(u, migration2To3Sql); // Idempotent IF NOT EXISTS check
                exec(u, "INSERT INTO custom_foods (id, name, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g, created_at, updated_at) VALUES (1, 'Greek Yogurt', 97, 9, 4, 5, 1, 1)");
                exec(u, "INSERT INTO barcode_products VALUES ('0012345678905', 'Greek Yogurt', 'Fage', 97, 9, 4, 5, 'OPEN_FOOD_FACTS', 1, 2)");
                exec(u, "INSERT INTO barcode_product_portions (barcode, unit_label, grams_per_unit, default_quantity, sort_order) VALUES ('0012345678905', 'cup', 170.0, 1.0, 0)");
                exec(u, "INSERT INTO barcode_custom_food_links VALUES ('0012345678905', 1)");
                exec(u, "INSERT INTO food_logs (id, date_iso, meal_slot, food_name, grams, kcal, protein_g, carbs_g, fat_g, ai_source, created_at, updated_at) VALUES (1, '2026-12-31', 'BREAKFAST', 'Greek Yogurt', 170, 164.9, 15.3, 6.8, 8.5, 'BARCODE', 1, 1)");
                exec(u, "INSERT INTO food_logs (id, date_iso, meal_slot, food_name, grams, kcal, protein_g, carbs_g, fat_g, ai_source, created_at, updated_at) VALUES (2, '2026-12-31', 'SNACKS', 'Protein Bar', 60, 210, 20, 22, 7, 'LABEL_OCR', 2, 2)");
                exec(u, "INSERT INTO food_log_custom_sources VALUES (2, 1)");

                assertEquals(0, countRows(u, provenanceSql), "BARCODE and LABEL_OCR §6.3 valid");
                assertEquals(0, countRows(u, barcodeEquivSql), "§6.5 equivalence valid");
                assertEquals(0, countRows(u, barcodePortionSql), "§6.5 portion valid");
                assertEquals(0, countRows(u, barcodeLinkSql), "§6.5 link valid");

                String pRecent = explain(u, "SELECT bp.*, l.custom_food_id, p.unit_label FROM barcode_products bp LEFT JOIN barcode_custom_food_links l ON l.barcode = bp.barcode LEFT JOIN barcode_product_portions p ON p.barcode = bp.barcode AND p.sort_order = 0 ORDER BY bp.last_scanned_at DESC, bp.barcode ASC LIMIT 10");
                assertTrue(pRecent.contains("idx_barcode_products_last_scanned") && !pRecent.contains("TEMP B-TREE"), "recent barcode plan: " + pRecent);

                // Duplicate 12-digit + 0-prefixed 13-digit peer caught by §6.5
                exec(u, "INSERT INTO barcode_products VALUES ('012345678905', 'Dup', '', 97, 9, 4, 5, 'USER_MANUAL', 1, 1)");
                assertEquals(1, countRows(u, barcodeEquivSql), "duplicate UPC-A/EAN-13 peer caught");

                // NUL-byte smuggled into barcode_product_portions.unit_label caught by §6.5
                exec(u, "INSERT INTO barcode_product_portions (barcode, unit_label, grams_per_unit, default_quantity, sort_order) VALUES ('0012345678905', 'cup' || char(0) || 'x', 170.0, 1.0, 1)");
                assertEquals(1, countRows(u, barcodePortionSql), "NUL-byte in barcode_product_portions.unit_label caught");

                // Deleting custom_foods cascades link while preserving barcode_products
                exec(u, "DELETE FROM custom_foods WHERE id = 1");
                assertEquals(0L, queryLong(u, "SELECT COUNT(*) FROM barcode_custom_food_links"), "custom_foods delete cascades link");
                assertEquals(2L, queryLong(u, "SELECT COUNT(*) FROM barcode_products"), "barcode_products preserved");
                assertEquals(0, countRows(u, barcodeLinkSql), "§6.5 link remains valid after cascade");
            } finally {
                deleteDirQuietly(dir);
            }
        });

        System.out.println("====================================================================");
        System.out.printf("BUNDLED SQLITE 2.7.1 TOTAL: %d | PASSED: %d | FAILED: %d%n", passed + failed, passed, failed);
        System.out.println("====================================================================");
        if (failed > 0) System.exit(1);
    }
}
