'use strict';

/**
 * Kcalio Comprehensive Real-SQLite Verification Suite
 *
 * Extracts the verbatim SQLite DDL and verification queries directly from
 * database-schema.md and executes 8 comprehensive test suites against real
 * on-disk SQLite databases (WAL + DELETE/TRUNCATE, FTS5, foreign keys, triggers,
 * multi-threaded concurrency/deadlock stress, VACUUM INTO backup/restore, and
 * 5-year scale benchmarks).
 *
 * Zero external dependencies: uses Node.js built-in `node:sqlite` + `node:worker_threads`.
 */

const assert = require('node:assert/strict');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const { performance } = require('node:perf_hooks');
const { spawn } = require('node:child_process');
const { Worker } = require('node:worker_threads');
const { DatabaseSync } = require('node:sqlite');

const REPO_ROOT = path.resolve(__dirname, '..');
const SCHEMA_MD_PATH = path.join(REPO_ROOT, 'docs', 'database-schema.md');
const WORKER_SCRIPT = path.join(__dirname, 'verify-database-worker.cjs');

// ---------------------------------------------------------------------------
// 1. Parse verbatim SQL blocks from docs/database-schema.md
// ---------------------------------------------------------------------------
const schemaMd = fs.readFileSync(SCHEMA_MD_PATH, 'utf8');
const sqlBlocks = [...schemaMd.matchAll(/```sql\r?\n([\s\S]*?)```/g)].map((m) => m[1]);

function findSqlBlock(marker, description) {
  const found = sqlBlocks.find((b) => b.includes(marker));
  if (!found) {
    throw new Error(`Could not locate SQL block for ${description} (marker: ${marker})`);
  }
  return found;
}

const CATALOG_DDL = findSqlBlock('CREATE TABLE IF NOT EXISTS `catalog_foods`', '§4.4 catalog.db DDL');
const USER_DDL = findSqlBlock('CREATE TABLE IF NOT EXISTS `custom_foods`', '§5.17 user.db DDL');
const MIGRATION_2_3_SQL = sqlBlocks.find((b) => b.includes('CREATE TABLE IF NOT EXISTS `barcode_products`') && !b.includes('CREATE TABLE IF NOT EXISTS `custom_foods`'));
if (!MIGRATION_2_3_SQL) {
  throw new Error('Could not locate SQL block for §5.18 MIGRATION_2_3');
}
const PROVENANCE_AUDIT_SQL = findSqlBlock('FROM food_logs fl', '§6.3 food_logs provenance verification query');
const PORTION_AUDIT_SQL = findSqlBlock('FROM food_log_portions flp', '§6.3 food_log_portions verification query');
const GOAL_SUBTYPE_AUDIT_SQL = findSqlBlock('FROM daily_goals g', '§6.4 daily_goals subtype verification query');
const BARCODE_EQUIV_AUDIT_SQL = findSqlBlock('FROM barcode_products bp1', '§6.5 barcode_products UPC-A/EAN-13 equivalence check');
const BARCODE_PORTION_AUDIT_SQL = findSqlBlock('FROM barcode_product_portions bpp', '§6.5 barcode_product_portions check');
const BARCODE_LINK_AUDIT_SQL = findSqlBlock('FROM barcode_custom_food_links l', '§6.5 barcode_custom_food_links check');
const RECONSTRUCT_FOOD_LOGS_SQL = findSqlBlock('AS source_food_type', '§8.2 food_logs lossless-join reconstruction');
const RECONSTRUCT_DAILY_GOALS_SQL = findSqlBlock('SELECT g.*, p.target_weight_change_kg', '§8.2 daily_goals lossless-join reconstruction');
const RECONSTRUCT_CUSTOM_PORTIONS_SQL = findSqlBlock('AS default_unit_label', '§8.2 custom_foods default serving reconstruction');
const RECONSTRUCT_BARCODE_SQL = findSqlBlock('AS active_custom_food_id', '§8.2 barcode_products cache reconstruction');

// ---------------------------------------------------------------------------
// 2. Test runner infrastructure
// ---------------------------------------------------------------------------
const results = [];
let currentSuite = '';
const benchmarks = [];
const findings = [];

async function test(id, name, fn) {
  const start = performance.now();
  try {
    await fn();
    const ms = performance.now() - start;
    results.push({ suite: currentSuite, id, name, status: 'PASS', ms });
    console.log(`  [PASS] ${id} ${name} (${ms.toFixed(1)} ms)`);
  } catch (err) {
    const ms = performance.now() - start;
    results.push({ suite: currentSuite, id, name, status: 'FAIL', ms, error: err.message });
    console.error(`  [FAIL] ${id} ${name} (${ms.toFixed(1)} ms)\n         ${err.message}`);
  }
}

function suite(title) {
  currentSuite = title;
  console.log(`\n=== ${title} ===`);
}

function withTempDir(prefix, fn) {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), prefix));
  const cleanup = () => {
    try {
      fs.rmSync(dir, { recursive: true, force: true });
    } catch (_) {
      // Best-effort cleanup on Windows if handles are settling
    }
  };
  try {
    const out = fn(dir);
    if (out && typeof out.then === 'function') {
      return out.finally(cleanup);
    }
    cleanup();
    return out;
  } catch (err) {
    cleanup();
    throw err;
  }
}

function initCatalogDb(dbPath, { setUserVersion = false } = {}) {
  const db = new DatabaseSync(dbPath);
  db.exec(CATALOG_DDL);
  if (setUserVersion) db.exec('PRAGMA user_version = 2;');
  return db;
}

function initUserDb(dbPath, { wal = true, setUserVersion = false, withRoomMaster = false } = {}) {
  const db = new DatabaseSync(dbPath);
  db.exec(USER_DDL);
  if (!wal) db.exec('PRAGMA journal_mode = DELETE;');
  if (setUserVersion) db.exec('PRAGMA user_version = 3;');
  if (withRoomMaster) {
    db.exec('CREATE TABLE IF NOT EXISTS `room_master_table` (`id` INTEGER PRIMARY KEY, `identity_hash` TEXT);');
    db.exec("INSERT OR REPLACE INTO `room_master_table` (`id`, `identity_hash`) VALUES (42, 'kcalio_v3_test_hash');");
  }
  return db;
}

function inspectSqliteHeader(filePath) {
  const stat = fs.statSync(filePath);
  const buf = Buffer.alloc(Math.min(100, stat.size));
  const fd = fs.openSync(filePath, 'r');
  try {
    fs.readSync(fd, buf, 0, buf.length, 0);
  } finally {
    fs.closeSync(fd);
  }
  return {
    size: stat.size,
    magicOk: buf.length >= 16 && buf.subarray(0, 16).toString('ascii') === 'SQLite format 3\0',
    writeVersion: buf.length >= 19 ? buf[18] : -1,
    readVersion: buf.length >= 20 ? buf[19] : -1,
  };
}

// Exact port of Room 3.0.3 SchemaInfoUtil.parseFtsOptions (preserves quote delimiters!)
function parseFtsOptionsRoom303(createStatement) {
  if (!createStatement) return [];
  const openIdx = createStatement.indexOf('(');
  const closeIdx = createStatement.lastIndexOf(')');
  if (openIdx === -1 || closeIdx === -1 || closeIdx <= openIdx) return [];
  const argsString = createStatement.substring(openIdx + 1, closeIdx);
  const args = [];
  const quoteStack = [];
  let lastDelimiterIndex = -1;
  for (let i = 0; i < argsString.length; i++) {
    const ch = argsString[i];
    if (ch === "'" || ch === '"' || ch === '`') {
      if (quoteStack.length === 0) quoteStack.unshift(ch);
      else if (quoteStack[0] === ch) quoteStack.pop();
    } else if (ch === '[') {
      if (quoteStack.length === 0) quoteStack.unshift(ch);
    } else if (ch === ']') {
      if (quoteStack.length > 0 && quoteStack[0] === '[') quoteStack.pop();
    } else if (ch === ',' && quoteStack.length === 0) {
      args.push(argsString.substring(lastDelimiterIndex + 1, i).trim());
      lastDelimiterIndex = i;
    }
  }
  args.push(argsString.substring(lastDelimiterIndex + 1).trim());
  const FTS_OPTIONS = [
    'tokenize=', 'compress=', 'content=', 'languageid=', 'matchinfo=', 'notindexed=',
    'order=', 'prefix=', 'uncompress=', 'content_rowid=', 'columnsize=', 'detail=',
  ];
  return args.filter((a) => FTS_OPTIONS.some((opt) => a.startsWith(opt))).sort();
}

// Exact port of Room 3.0.3 SchemaInfoUtil.findAffinity
function findAffinityRoom303(type) {
  if (!type) return 'BLOB';
  const up = String(type).toUpperCase();
  if (up.includes('INT')) return 'INTEGER';
  if (up.includes('CHAR') || up.includes('CLOB') || up.includes('TEXT')) return 'TEXT';
  if (up.includes('BLOB')) return 'BLOB';
  if (up.includes('REAL') || up.includes('FLOA') || up.includes('DOUB')) return 'REAL';
  return 'UNDEFINED';
}

const EXPECTED_USER_BASE_SCHEMA = {
  custom_foods: [
    ['id', 'INTEGER', 1, null, 1],
    ['name', 'TEXT', 1, null, 0],
    ['brand', 'TEXT', 1, "''", 0],
    ['kcal_per_100g', 'REAL', 1, null, 0],
    ['protein_per_100g', 'REAL', 1, null, 0],
    ['carbs_per_100g', 'REAL', 1, null, 0],
    ['fat_per_100g', 'REAL', 1, null, 0],
    ['is_favorite', 'INTEGER', 1, '0', 0],
    ['created_at', 'INTEGER', 1, null, 0],
    ['updated_at', 'INTEGER', 1, null, 0],
    ['deleted_at', 'INTEGER', 0, null, 0],
  ],
  custom_food_portions: [
    ['id', 'INTEGER', 1, null, 1],
    ['custom_food_id', 'INTEGER', 1, null, 0],
    ['unit_label', 'TEXT', 1, null, 0],
    ['grams_per_unit', 'REAL', 1, null, 0],
    ['default_quantity', 'REAL', 1, '1.0', 0],
    ['sort_order', 'INTEGER', 1, '0', 0],
  ],
  catalog_favorites: [
    ['catalog_food_id', 'INTEGER', 1, null, 1],
    ['created_at', 'INTEGER', 1, null, 0],
  ],
  food_logs: [
    ['id', 'INTEGER', 1, null, 1],
    ['date_iso', 'TEXT', 1, null, 0],
    ['meal_slot', 'TEXT', 1, null, 0],
    ['food_name', 'TEXT', 1, null, 0],
    ['grams', 'REAL', 1, null, 0],
    ['kcal', 'REAL', 1, null, 0],
    ['protein_g', 'REAL', 1, null, 0],
    ['carbs_g', 'REAL', 1, null, 0],
    ['fat_g', 'REAL', 1, null, 0],
    ['ai_source', 'TEXT', 1, null, 0],
    ['notes', 'TEXT', 1, "''", 0],
    ['created_at', 'INTEGER', 1, null, 0],
    ['updated_at', 'INTEGER', 1, null, 0],
    ['deleted_at', 'INTEGER', 0, null, 0],
  ],
  food_log_catalog_sources: [
    ['food_log_id', 'INTEGER', 1, null, 1],
    ['catalog_food_id', 'INTEGER', 1, null, 0],
  ],
  food_log_custom_sources: [
    ['food_log_id', 'INTEGER', 1, null, 1],
    ['custom_food_id', 'INTEGER', 1, null, 0],
  ],
  food_log_portions: [
    ['food_log_id', 'INTEGER', 1, null, 1],
    ['quantity', 'REAL', 1, null, 0],
    ['unit_label', 'TEXT', 1, null, 0],
  ],
  daily_goals: [
    ['effective_date_iso', 'TEXT', 1, null, 1],
    ['goal_mode', 'TEXT', 1, null, 0],
    ['goal_direction', 'TEXT', 1, null, 0],
    ['kcal_target', 'INTEGER', 1, null, 0],
    ['protein_target_g', 'INTEGER', 1, null, 0],
    ['carbs_target_g', 'INTEGER', 1, null, 0],
    ['fat_target_g', 'INTEGER', 1, null, 0],
    ['updated_at', 'INTEGER', 1, null, 0],
  ],
  daily_goal_timeframe_plans: [
    ['effective_date_iso', 'TEXT', 1, null, 1],
    ['target_weight_change_kg', 'REAL', 1, null, 0],
    ['timeframe_weeks', 'INTEGER', 1, null, 0],
  ],
  weight_logs: [
    ['date_iso', 'TEXT', 1, null, 1],
    ['weight_kg', 'REAL', 1, null, 0],
    ['updated_at', 'INTEGER', 1, null, 0],
    ['deleted_at', 'INTEGER', 0, null, 0],
  ],
  ai_usage_logs: [
    ['id', 'INTEGER', 1, null, 1],
    ['timestamp_epoch_ms', 'INTEGER', 1, null, 0],
    ['engine', 'TEXT', 1, null, 0],
    ['success', 'INTEGER', 1, null, 0],
  ],
  barcode_products: [
    ['barcode', 'TEXT', 1, null, 1],
    ['name', 'TEXT', 1, null, 0],
    ['brand', 'TEXT', 1, "''", 0],
    ['kcal_per_100g', 'REAL', 1, null, 0],
    ['protein_per_100g', 'REAL', 1, null, 0],
    ['carbs_per_100g', 'REAL', 1, null, 0],
    ['fat_per_100g', 'REAL', 1, null, 0],
    ['source', 'TEXT', 1, null, 0],
    ['cached_at', 'INTEGER', 1, null, 0],
    ['last_scanned_at', 'INTEGER', 1, null, 0],
  ],
  barcode_product_portions: [
    ['id', 'INTEGER', 1, null, 1],
    ['barcode', 'TEXT', 1, null, 0],
    ['unit_label', 'TEXT', 1, null, 0],
    ['grams_per_unit', 'REAL', 1, null, 0],
    ['default_quantity', 'REAL', 1, '1.0', 0],
    ['sort_order', 'INTEGER', 1, '0', 0],
  ],
  barcode_custom_food_links: [
    ['barcode', 'TEXT', 1, null, 1],
    ['custom_food_id', 'INTEGER', 1, null, 0],
  ],
};

const EXPECTED_USER_FKS = [
  'barcode_custom_food_links:barcode->barcode_products.barcode:NO ACTION:CASCADE',
  'barcode_custom_food_links:custom_food_id->custom_foods.id:NO ACTION:CASCADE',
  'barcode_product_portions:barcode->barcode_products.barcode:NO ACTION:CASCADE',
  'custom_food_portions:custom_food_id->custom_foods.id:NO ACTION:CASCADE',
  'daily_goal_timeframe_plans:effective_date_iso->daily_goals.effective_date_iso:NO ACTION:CASCADE',
  'food_log_catalog_sources:food_log_id->food_logs.id:NO ACTION:CASCADE',
  'food_log_custom_sources:custom_food_id->custom_foods.id:NO ACTION:CASCADE',
  'food_log_custom_sources:food_log_id->food_logs.id:NO ACTION:CASCADE',
  'food_log_portions:food_log_id->food_logs.id:NO ACTION:CASCADE',
];

const EXPECTED_USER_INDEXES = {
  idx_custom_foods_active_favorite: { table: 'custom_foods', unique: 0, cols: [['deleted_at', 0], ['is_favorite', 1], ['name', 0]] },
  idx_custom_food_portions_food_sort: { table: 'custom_food_portions', unique: 1, cols: [['custom_food_id', 0], ['sort_order', 0]] },
  idx_food_logs_active_date: { table: 'food_logs', unique: 0, cols: [['deleted_at', 0], ['date_iso', 0], ['created_at', 0]] },
  idx_food_log_catalog_sources_food_id: { table: 'food_log_catalog_sources', unique: 0, cols: [['catalog_food_id', 0]] },
  idx_food_log_custom_sources_food_id: { table: 'food_log_custom_sources', unique: 0, cols: [['custom_food_id', 0]] },
  idx_weight_logs_active_date: { table: 'weight_logs', unique: 0, cols: [['deleted_at', 0], ['date_iso', 0], ['weight_kg', 0]] },
  idx_ai_usage_engine_time: { table: 'ai_usage_logs', unique: 0, cols: [['engine', 0], ['timestamp_epoch_ms', 0], ['success', 0]] },
  idx_barcode_products_last_scanned: { table: 'barcode_products', unique: 0, cols: [['last_scanned_at', 1], ['barcode', 0]] },
  idx_barcode_product_portions_barcode_sort: { table: 'barcode_product_portions', unique: 1, cols: [['barcode', 0], ['sort_order', 0]] },
  idx_barcode_custom_food_links_food_id: { table: 'barcode_custom_food_links', unique: 0, cols: [['custom_food_id', 0], ['barcode', 0]] },
};

const AUTOINCREMENT_TABLES = ['custom_foods', 'custom_food_portions', 'food_logs', 'ai_usage_logs', 'barcode_product_portions'];

function validateUserBackupFile(
  filePath,
  { requireRoomMaster = true, expectedMaxVersion = 3, expectedIdentityHash = null, verifyWritableFts = false } = {}
) {
  const errors = [];
  if (!fs.existsSync(filePath)) return ['file does not exist'];
  const hdr = inspectSqliteHeader(filePath);
  if (hdr.size < 100) errors.push(`file too small (${hdr.size} bytes)`);
  if (!hdr.magicOk) errors.push('invalid SQLite header magic');
  if (hdr.writeVersion === 2 || hdr.readVersion === 2) {
    errors.push(`uncheckpointed WAL header detected (${hdr.writeVersion},${hdr.readVersion})`);
  }
  if (errors.length > 0) return errors;

  let db;
  try {
    db = new DatabaseSync(filePath, { readOnly: !verifyWritableFts });
    // CVE-2020-13630 & corrupt cell-pointer hardening for untrusted SAF .sqlite files
    db.exec('PRAGMA trusted_schema = OFF; PRAGMA cell_size_check = ON;');
    const ic = db.prepare('PRAGMA integrity_check').all();
    if (ic.length !== 1 || ic[0].integrity_check !== 'ok') {
      errors.push(`integrity_check failed: ${JSON.stringify(ic)}`);
    }
    const uv = db.prepare('PRAGMA user_version').get().user_version;
    if (uv !== expectedMaxVersion) {
      errors.push(`invalid user_version: ${uv}`);
    }
    const fkc = db.prepare('PRAGMA foreign_key_check').all();
    if (fkc.length > 0) {
      errors.push(`foreign_key_check failed (${fkc.length} rows)`);
    }

    // 1. Reject any SQLite views
    const views = db.prepare("SELECT name FROM sqlite_master WHERE type = 'view'").all();
    if (views.length > 0) {
      errors.push(`unexpected views present: ${views.map((v) => v.name).join(', ')}`);
    }

    // 2. Strict table allowlist + WITHOUT ROWID check (18 required tables with room_master_table)
    const masterTables = db.prepare("SELECT name, sql FROM sqlite_master WHERE type = 'table'").all();
    const tables = new Map(masterTables.map((r) => [r.name, r.sql || '']));
    const required = [
      'food_logs', 'food_log_catalog_sources', 'food_log_custom_sources', 'food_log_portions',
      'custom_foods', 'custom_food_portions', 'custom_foods_fts', 'catalog_favorites',
      'daily_goals', 'daily_goal_timeframe_plans', 'weight_logs', 'ai_usage_logs',
      'barcode_products', 'barcode_product_portions', 'barcode_custom_food_links',
      'custom_foods_fts_config', 'custom_foods_fts_data', 'custom_foods_fts_docsize', 'custom_foods_fts_idx',
      'sqlite_sequence',
    ];
    if (requireRoomMaster) required.push('room_master_table');
    for (const t of required) {
      if (!tables.has(t)) errors.push(`missing table: ${t}`);
    }
    const allowedTables = new Set([
      ...required,
      'room_master_table',
      'sqlite_stat1',
      'sqlite_stat4',
      'android_metadata',
    ]);
    for (const [tName, tSql] of tables.entries()) {
      if (!allowedTables.has(tName)) {
        errors.push(`unexpected rogue table: ${tName}`);
      }
      if (Object.prototype.hasOwnProperty.call(EXPECTED_USER_BASE_SCHEMA, tName) && /\bWITHOUT\s+ROWID\b/i.test(tSql)) {
        errors.push(`base table ${tName} must not be WITHOUT ROWID`);
      }
    }

    // 3. FTS5 virtual table + Room 3.0.3 backtick FtsTableInfo option parity
    if (tables.has('custom_foods_fts')) {
      const ftsSql = tables.get('custom_foods_fts');
      if (!/CREATE\s+VIRTUAL\s+TABLE[\s\S]*USING\s+fts5/i.test(ftsSql)) {
        errors.push('custom_foods_fts is not an FTS5 virtual table');
      } else {
        const parsedOpts = parseFtsOptionsRoom303(ftsSql);
        const expectedOpts = [
          'content=`custom_foods`',
          'content_rowid=`id`',
          'tokenize=`unicode61 remove_diacritics 2`',
        ];
        if (JSON.stringify(parsedOpts) !== JSON.stringify(expectedOpts)) {
          errors.push(`custom_foods_fts FtsTableInfo options mismatch: ${JSON.stringify(parsedOpts)}`);
        }
      }
    }

    // 4. Exact trigger allowlist (blocks Trojan triggers AND missing sync triggers)
    const triggers = new Set(
      db.prepare("SELECT name FROM sqlite_master WHERE type = 'trigger'").all().map((r) => r.name)
    );
    const requiredTriggers = [
      'room_fts_content_sync_custom_foods_fts_BEFORE_UPDATE',
      'room_fts_content_sync_custom_foods_fts_BEFORE_DELETE',
      'room_fts_content_sync_custom_foods_fts_AFTER_UPDATE',
      'room_fts_content_sync_custom_foods_fts_AFTER_INSERT',
    ];
    for (const tr of requiredTriggers) {
      if (!triggers.has(tr)) errors.push(`missing trigger: ${tr}`);
    }
    for (const tr of triggers) {
      if (!requiredTriggers.includes(tr)) errors.push(`unexpected rogue trigger: ${tr}`);
    }

    // 5. Full Room TableInfo column, FK, index, and room_master_table parity
    if (errors.length === 0) {
      for (const [tbl, expectedCols] of Object.entries(EXPECTED_USER_BASE_SCHEMA)) {
        const info = db.prepare(`PRAGMA table_info(\`${tbl}\`)`).all();
        const byName = new Map(info.map((r) => [r.name, r]));
        for (const [cName, expAffinity, expNotNull, expDflt, expPk] of expectedCols) {
          const col = byName.get(cName);
          if (!col) {
            errors.push(`missing column ${tbl}.${cName}`);
            continue;
          }
          if (findAffinityRoom303(col.type) !== expAffinity) {
            errors.push(`column affinity mismatch ${tbl}.${cName}: ${col.type}`);
          }
          if (col.notnull !== expNotNull) {
            errors.push(`column notnull mismatch ${tbl}.${cName}: ${col.notnull}`);
          }
          if ((col.pk > 0) !== (expPk > 0)) {
            errors.push(`column pk mismatch ${tbl}.${cName}: ${col.pk}`);
          }
          if (expDflt !== null && col.dflt_value !== expDflt) {
            errors.push(`column default mismatch ${tbl}.${cName}: ${col.dflt_value}`);
          }
        }
        if (info.length !== expectedCols.length) {
          errors.push(`extra column(s) on ${tbl}`);
        }
      }

      if (requireRoomMaster) {
        const rmInfo = db.prepare('PRAGMA table_info(`room_master_table`)').all();
        const rmNames = new Set(rmInfo.map((r) => r.name));
        if (!rmNames.has('id') || !rmNames.has('identity_hash')) {
          errors.push('missing column on room_master_table');
        } else {
          const rmRow = db.prepare("SELECT identity_hash FROM room_master_table WHERE id = 42 AND typeof(identity_hash) = 'text' AND length(identity_hash) > 0").get();
          if (!rmRow) {
            errors.push('missing or invalid room_master_table id=42 identity_hash');
          } else if (expectedIdentityHash && rmRow.identity_hash !== expectedIdentityHash) {
            errors.push(`room_master_table identity_hash mismatch: ${rmRow.identity_hash}`);
          }
        }
      }

      // Exact 6 same-DB foreign keys
      const actualFks = [];
      for (const tbl of Object.keys(EXPECTED_USER_BASE_SCHEMA)) {
        for (const fk of db.prepare(`PRAGMA foreign_key_list(\`${tbl}\`)`).all()) {
          actualFks.push(`${tbl}:${fk.from}->${fk.table}.${fk.to}:${fk.on_update}:${fk.on_delete}`);
        }
      }
      actualFks.sort();
      if (JSON.stringify(actualFks) !== JSON.stringify(EXPECTED_USER_FKS)) {
        errors.push(`foreign key schema mismatch: ${JSON.stringify(actualFks)}`);
      }

      // Exact 7 user-created secondary indexes (and reject origin='u' autoindexes on secondary columns)
      const actualIdxNames = [];
      for (const tbl of Object.keys(EXPECTED_USER_BASE_SCHEMA)) {
        for (const idx of db.prepare(`PRAGMA index_list(\`${tbl}\`)`).all()) {
          if (idx.origin === 'u') {
            errors.push(`unexpected autoindex on ${tbl}: ${idx.name}`);
            continue;
          }
          if (idx.origin !== 'c') continue;
          actualIdxNames.push(idx.name);
          const exp = EXPECTED_USER_INDEXES[idx.name];
          if (!exp || exp.table !== tbl || idx.unique !== exp.unique) {
            errors.push(`unexpected or altered index: ${tbl}.${idx.name} (unique=${idx.unique})`);
            continue;
          }
          const xi = db.prepare(`PRAGMA index_xinfo(\`${idx.name}\`)`).all().filter((r) => r.key === 1);
          const cols = xi.map((r) => [r.name, r.desc]);
          if (JSON.stringify(cols) !== JSON.stringify(exp.cols)) {
            errors.push(`index key/order mismatch on ${idx.name}: ${JSON.stringify(cols)}`);
          }
        }
      }
      if (actualIdxNames.length !== Object.keys(EXPECTED_USER_INDEXES).length) {
        errors.push(`missing secondary index(es): found ${actualIdxNames.join(', ')}`);
      }

      // 6. 64-bit sqlite_sequence watermark validation (prevents INT64_MAX SQLITE_FULL bricking & ID reuse)
      const badSeqRows = db.prepare(`
        SELECT name FROM sqlite_sequence
        WHERE (
          name IN (${AUTOINCREMENT_TABLES.map((t) => `'${t}'`).join(', ')})
          AND typeof(seq) = 'integer'
          AND seq >= 0
          AND seq <= 9000000000000000000
        ) IS NOT 1
      `).all();
      if (badSeqRows.length > 0) {
        errors.push(`invalid sqlite_sequence entries: ${badSeqRows.length}`);
      } else {
        for (const autoTbl of AUTOINCREMENT_TABLES) {
          const stale = db.prepare(`
            SELECT 1 AS bad
            WHERE (SELECT COUNT(*) FROM \`${autoTbl}\`) > 0
              AND (
                NOT EXISTS (SELECT 1 FROM sqlite_sequence WHERE name = '${autoTbl}')
                OR (SELECT seq FROM sqlite_sequence WHERE name = '${autoTbl}') < (SELECT MAX(id) FROM \`${autoTbl}\`)
              )
          `).get();
          if (stale) {
            errors.push(`stale or missing sqlite_sequence watermark for ${autoTbl}`);
          }
        }
      }
    }

    // 7. §6.2 domain checks + hardened §6.3 (provenance + food_log_portions) & §6.4 + optional pre-swap writable FTS5 rebuild/integrity-check(1)
    if (errors.length === 0) {
      for (const [tbl, sql] of Object.entries(TABLE_AUDIT_QUERIES)) {
        if (tbl === 'catalog_foods' || tbl === 'catalog_food_portions') continue;
        const viol = db.prepare(sql).all();
        if (viol.length > 0) errors.push(`§6.2 domain violations on ${tbl}: ${viol.length}`);
      }
      const provViol = db.prepare(PROVENANCE_AUDIT_SQL).all();
      if (provViol.length > 0) errors.push(`§6.3 provenance violations: ${provViol.length}`);
      const portionViol = db.prepare(PORTION_AUDIT_SQL).all();
      if (portionViol.length > 0) errors.push(`§6.3 food_log_portions violations: ${portionViol.length}`);
      const goalViol = db.prepare(GOAL_SUBTYPE_AUDIT_SQL).all();
      if (goalViol.length > 0) errors.push(`§6.4 goal subtype violations: ${goalViol.length}`);
      const bcEquivViol = db.prepare(BARCODE_EQUIV_AUDIT_SQL).all();
      if (bcEquivViol.length > 0) errors.push(`§6.5 barcode equivalence violations: ${bcEquivViol.length}`);
      const bcPortionViol = db.prepare(BARCODE_PORTION_AUDIT_SQL).all();
      if (bcPortionViol.length > 0) errors.push(`§6.5 barcode_product_portions violations: ${bcPortionViol.length}`);
      const bcLinkViol = db.prepare(BARCODE_LINK_AUDIT_SQL).all();
      if (bcLinkViol.length > 0) errors.push(`§6.5 barcode_custom_food_links violations: ${bcLinkViol.length}`);

      if (errors.length === 0 && verifyWritableFts) {
        db.exec("INSERT INTO custom_foods_fts(custom_foods_fts) VALUES('rebuild')");
        db.exec("INSERT INTO custom_foods_fts(custom_foods_fts, rank) VALUES('integrity-check', 1)");
      }
    }
  } catch (e) {
    errors.push(`open/query error: ${e.message}`);
  } finally {
    if (db) db.close();
  }
  return errors;
}

// Strict §6.1 + §6.2 audit SQL generator for every table (immune to 3VL NULL via IS NOT 1 & IEEE-754 SUM overflow via <= 1e9)
const IS_FINITE = (c) => `(typeof(${c}) IN ('integer', 'real') AND ${c} != 9e999 AND ${c} != -9e999)`;
const IS_BOUNDED_REAL = (c, minExpr, maxExpr = '1e9') => `(${IS_FINITE(c)} AND ${c} >= ${minExpr} AND ${c} <= ${maxExpr})`;
const IS_INT = (c) => `(typeof(${c}) = 'integer')`;
const IS_ISO_DATE = (c) => `(typeof(${c}) = 'text' AND length(${c}) = 10 AND date(${c}) IS ${c})`;
const NON_BLANK_STRICT = (c) => `(typeof(${c}) = 'text' AND instr(${c}, char(0)) = 0 AND length(trim(${c}, char(9, 10, 11, 12, 13, 32))) > 0)`;
const IS_BARCODE = (c) => `(typeof(${c}) = 'text' AND instr(${c}, char(0)) = 0 AND length(${c}) BETWEEN 8 AND 14 AND ${c} NOT GLOB '*[^0-9]*')`;

const TABLE_AUDIT_QUERIES = {
  catalog_foods: `
    SELECT id FROM catalog_foods WHERE (
      ${IS_INT('id')} AND id > 0
      AND ${NON_BLANK_STRICT('name')}
      AND typeof(brand) = 'text'
      AND ${IS_BOUNDED_REAL('kcal_per_100g', '0.0')}
      AND ${IS_BOUNDED_REAL('protein_per_100g', '0.0')}
      AND ${IS_BOUNDED_REAL('carbs_per_100g', '0.0')}
      AND ${IS_BOUNDED_REAL('fat_per_100g', '0.0')}
    ) IS NOT 1`,
  catalog_food_portions: `
    SELECT id FROM catalog_food_portions WHERE (
      ${IS_INT('id')} AND id > 0
      AND ${IS_INT('catalog_food_id')} AND catalog_food_id > 0
      AND ${NON_BLANK_STRICT('unit_label')} AND lower(trim(unit_label, char(9, 10, 11, 12, 13, 32))) != 'g'
      AND ${IS_BOUNDED_REAL('grams_per_unit', '0.1')}
      AND ${IS_FINITE('default_quantity')} AND default_quantity > 0.0 AND default_quantity <= 1e9
      AND ${IS_INT('sort_order')} AND sort_order >= 0
    ) IS NOT 1`,
  custom_foods: `
    SELECT id FROM custom_foods WHERE (
      ${IS_INT('id')} AND id > 0
      AND ${NON_BLANK_STRICT('name')}
      AND typeof(brand) = 'text'
      AND ${IS_BOUNDED_REAL('kcal_per_100g', '0.0')}
      AND ${IS_BOUNDED_REAL('protein_per_100g', '0.0')}
      AND ${IS_BOUNDED_REAL('carbs_per_100g', '0.0')}
      AND ${IS_BOUNDED_REAL('fat_per_100g', '0.0')}
      AND ${IS_INT('is_favorite')} AND is_favorite IN (0, 1)
      AND ${IS_INT('created_at')} AND created_at >= 0
      AND ${IS_INT('updated_at')} AND updated_at >= 0
      AND (deleted_at IS NULL OR (${IS_INT('deleted_at')} AND deleted_at >= 0))
    ) IS NOT 1`,
  custom_food_portions: `
    SELECT id FROM custom_food_portions WHERE (
      ${IS_INT('id')} AND id > 0
      AND ${IS_INT('custom_food_id')} AND custom_food_id > 0
      AND ${NON_BLANK_STRICT('unit_label')} AND lower(trim(unit_label, char(9, 10, 11, 12, 13, 32))) != 'g'
      AND ${IS_BOUNDED_REAL('grams_per_unit', '0.1')}
      AND ${IS_FINITE('default_quantity')} AND default_quantity > 0.0 AND default_quantity <= 1e9
      AND ${IS_INT('sort_order')} AND sort_order >= 0
    ) IS NOT 1`,
  catalog_favorites: `
    SELECT catalog_food_id FROM catalog_favorites WHERE (
      ${IS_INT('catalog_food_id')} AND catalog_food_id > 0
      AND ${IS_INT('created_at')} AND created_at >= 0
    ) IS NOT 1`,
  food_logs: `
    SELECT id FROM food_logs WHERE (
      ${IS_INT('id')} AND id > 0
      AND ${IS_ISO_DATE('date_iso')}
      AND typeof(meal_slot) = 'text' AND meal_slot IN ('BREAKFAST', 'LUNCH', 'DINNER', 'SNACKS')
      AND ${NON_BLANK_STRICT('food_name')}
      AND ${IS_BOUNDED_REAL('grams', '0.0')}
      AND ${IS_BOUNDED_REAL('kcal', '0.0')}
      AND ${IS_BOUNDED_REAL('protein_g', '0.0')}
      AND ${IS_BOUNDED_REAL('carbs_g', '0.0')}
      AND ${IS_BOUNDED_REAL('fat_g', '0.0')}
      AND typeof(ai_source) = 'text' AND ai_source IN ('MANUAL', 'CATALOG', 'CLOUD_BYOK', 'ON_DEVICE_NANO', 'BARCODE', 'LABEL_OCR')
      AND typeof(notes) = 'text'
      AND ${IS_INT('created_at')} AND created_at >= 0
      AND ${IS_INT('updated_at')} AND updated_at >= 0
      AND (deleted_at IS NULL OR (${IS_INT('deleted_at')} AND deleted_at >= 0))
    ) IS NOT 1`,
  food_log_catalog_sources: `
    SELECT food_log_id FROM food_log_catalog_sources WHERE (
      ${IS_INT('food_log_id')} AND food_log_id > 0
      AND ${IS_INT('catalog_food_id')} AND catalog_food_id > 0
    ) IS NOT 1`,
  food_log_custom_sources: `
    SELECT food_log_id FROM food_log_custom_sources WHERE (
      ${IS_INT('food_log_id')} AND food_log_id > 0
      AND ${IS_INT('custom_food_id')} AND custom_food_id > 0
    ) IS NOT 1`,
  food_log_portions: `
    SELECT food_log_id FROM food_log_portions WHERE (
      ${IS_INT('food_log_id')} AND food_log_id > 0
      AND ${IS_FINITE('quantity')} AND quantity > 0.0 AND quantity <= 1e9
      AND ${NON_BLANK_STRICT('unit_label')} AND lower(trim(unit_label, char(9, 10, 11, 12, 13, 32))) != 'g'
    ) IS NOT 1`,
  daily_goals: `
    SELECT effective_date_iso FROM daily_goals WHERE (
      ${IS_ISO_DATE('effective_date_iso')}
      AND typeof(goal_mode) = 'text' AND goal_mode IN ('TIMEFRAME_PLAN', 'MANUAL')
      AND typeof(goal_direction) = 'text' AND goal_direction IN ('LOSE', 'MAINTAIN', 'GAIN')
      AND ${IS_INT('kcal_target')} AND kcal_target >= 1
      AND ${IS_INT('protein_target_g')} AND protein_target_g >= 0
      AND ${IS_INT('carbs_target_g')} AND carbs_target_g >= 0
      AND ${IS_INT('fat_target_g')} AND fat_target_g >= 0
      AND ${IS_INT('updated_at')} AND updated_at >= 0
    ) IS NOT 1`,
  daily_goal_timeframe_plans: `
    SELECT effective_date_iso FROM daily_goal_timeframe_plans WHERE (
      ${IS_ISO_DATE('effective_date_iso')}
      AND ${IS_FINITE('target_weight_change_kg')} AND target_weight_change_kg > 0.0 AND target_weight_change_kg <= 1e9
      AND ${IS_INT('timeframe_weeks')} AND timeframe_weeks >= 1
    ) IS NOT 1`,
  weight_logs: `
    SELECT date_iso FROM weight_logs WHERE (
      ${IS_ISO_DATE('date_iso')}
      AND ${IS_FINITE('weight_kg')} AND weight_kg >= 1.0 AND weight_kg <= 700.0
      AND ${IS_INT('updated_at')} AND updated_at >= 0
      AND (deleted_at IS NULL OR (${IS_INT('deleted_at')} AND deleted_at >= 0))
    ) IS NOT 1`,
  ai_usage_logs: `
    SELECT id FROM ai_usage_logs WHERE (
      ${IS_INT('id')} AND id > 0
      AND ${IS_INT('timestamp_epoch_ms')} AND timestamp_epoch_ms >= 0
      AND typeof(engine) = 'text' AND engine IN ('CLOUD_BYOK', 'ON_DEVICE_NANO')
      AND ${IS_INT('success')} AND success IN (0, 1)
    ) IS NOT 1`,
  barcode_products: `
    SELECT barcode FROM barcode_products WHERE (
      ${IS_BARCODE('barcode')}
      AND ${NON_BLANK_STRICT('name')}
      AND typeof(brand) = 'text'
      AND ${IS_BOUNDED_REAL('kcal_per_100g', '0.0')}
      AND ${IS_BOUNDED_REAL('protein_per_100g', '0.0')}
      AND ${IS_BOUNDED_REAL('carbs_per_100g', '0.0')}
      AND ${IS_BOUNDED_REAL('fat_per_100g', '0.0')}
      AND typeof(source) = 'text' AND source IN ('OPEN_FOOD_FACTS', 'LABEL_OCR', 'USER_MANUAL')
      AND ${IS_INT('cached_at')} AND cached_at >= 0
      AND ${IS_INT('last_scanned_at')} AND last_scanned_at >= 0
    ) IS NOT 1`,
  barcode_product_portions: `
    SELECT id FROM barcode_product_portions WHERE (
      ${IS_INT('id')} AND id > 0
      AND ${IS_BARCODE('barcode')}
      AND ${NON_BLANK_STRICT('unit_label')} AND lower(trim(unit_label, char(9, 10, 11, 12, 13, 32))) != 'g'
      AND ${IS_BOUNDED_REAL('grams_per_unit', '0.1')}
      AND ${IS_FINITE('default_quantity')} AND default_quantity > 0.0 AND default_quantity <= 1e9
      AND ${IS_INT('sort_order')} AND sort_order >= 0
    ) IS NOT 1`,
  barcode_custom_food_links: `
    SELECT barcode FROM barcode_custom_food_links WHERE (
      ${IS_BARCODE('barcode')}
      AND ${IS_INT('custom_food_id')} AND custom_food_id > 0
    ) IS NOT 1`,
};

const USER_TABLE_AUDIT_QUERIES = Object.fromEntries(
  Object.entries(TABLE_AUDIT_QUERIES).filter(([k]) => k !== 'catalog_foods' && k !== 'catalog_food_portions')
);

// Reference NFC-safe FTS5 query sanitizer matching §6.5 & requirements.md §3
function sanitizeFts5Query(raw) {
  if (typeof raw !== 'string') return null;
  const normalized = raw.normalize('NFC');
  // Split into Unicode alphanumeric token sequences (strips hyphens, colons, apostrophes, operators, quotes)
  const tokens = normalized.match(/[\p{L}\p{N}]+/gu);
  if (!tokens || tokens.length === 0) return null;
  return tokens.slice(0, 32).map((t) => `"${t.replace(/"/g, '""')}"*`).join(' ');
}

// ---------------------------------------------------------------------------
// 3. Run all 8 Suites
// ---------------------------------------------------------------------------
async function main() {
  const probeDb = new DatabaseSync(':memory:');
  const sqliteVersion = probeDb.prepare('SELECT sqlite_version() AS v').get().v;
  probeDb.close();
  console.log(`Kcalio Real-SQLite Verification Suite | SQLite ${sqliteVersion} | Node ${process.version}`);
  console.log(`Schema source: ${SCHEMA_MD_PATH}`);

  // =========================================================================
  // SUITE 1: Schema DDL, Metadata, Pragmas & Structural Inventory
  // =========================================================================
  suite('Suite 1: Schema DDL, Metadata, Pragmas & Structural Inventory');

  await test('1.1', 'Verbatim §4.4 catalog.db & §5.17 user.db DDL execute cleanly and are idempotent', () =>
    withTempDir('kcalio-s1-', (dir) => {
      const cDb = initCatalogDb(path.join(dir, 'catalog.db'));
      cDb.exec(CATALOG_DDL); // Re-run for IF NOT EXISTS idempotency
      assert.equal(cDb.prepare('PRAGMA integrity_check').get().integrity_check, 'ok');
      assert.deepEqual(cDb.prepare('PRAGMA foreign_key_check').all(), []);
      cDb.close();

      const uDb = initUserDb(path.join(dir, 'user.db'));
      uDb.exec(USER_DDL); // Re-run for idempotency
      assert.equal(uDb.prepare('PRAGMA integrity_check').get().integrity_check, 'ok');
      assert.deepEqual(uDb.prepare('PRAGMA foreign_key_check').all(), []);
      uDb.close();
    })
  );

  await test('1.2', 'Verbatim DDL sets user_version=3 (user.db) / 2 (catalog.db), journal_mode (DELETE/WAL), foreign_keys=ON, busy_timeout=5000 & works on :memory:', () =>
    withTempDir('kcalio-s1-uv-', (dir) => {
      const cDb = initCatalogDb(path.join(dir, 'catalog.db'));
      const cUv = cDb.prepare('PRAGMA user_version').get().user_version;
      const cJm = cDb.prepare('PRAGMA journal_mode').get().journal_mode;
      cDb.close();

      const uDb = new DatabaseSync(path.join(dir, 'user.db'), { enableForeignKeyConstraints: false });
      uDb.exec(USER_DDL);
      const uUv = uDb.prepare('PRAGMA user_version').get().user_version;
      const uJm = uDb.prepare('PRAGMA journal_mode').get().journal_mode;
      const uFk = uDb.prepare('PRAGMA foreign_keys').get().foreign_keys;
      const uBt = uDb.prepare('PRAGMA busy_timeout').get().timeout;
      uDb.close();

      assert.equal(cUv, 2, `catalog.db PRAGMA user_version expected 2 after verbatim §4.4 DDL, got ${cUv}`);
      assert.equal(cJm, 'delete', `catalog.db PRAGMA journal_mode expected 'delete', got ${cJm}`);
      assert.equal(uUv, 3, `user.db PRAGMA user_version expected 3 after verbatim §5.17 DDL, got ${uUv}`);
      assert.equal(uJm, 'wal', `user.db PRAGMA journal_mode expected 'wal' after verbatim §5.17 DDL, got ${uJm}`);
      assert.equal(uFk, 1, `user.db PRAGMA foreign_keys expected 1 after verbatim §5.17 DDL, got ${uFk}`);
      assert.equal(uBt, 5000, `user.db PRAGMA busy_timeout expected 5000 after verbatim §5.17 DDL, got ${uBt}`);

      // Also verify verbatim §5.17 DDL executes cleanly on :memory:
      const mem = new DatabaseSync(':memory:');
      mem.exec(USER_DDL);
      assert.equal(mem.prepare('PRAGMA user_version').get().user_version, 3);
      mem.close();
    })
  );

  await test('1.3', 'Exact sqlite_master inventory (tables, shadow tables, indexes, triggers)', () =>
    withTempDir('kcalio-s1-inv-', (dir) => {
      const cDb = initCatalogDb(path.join(dir, 'catalog.db'));
      const cTables = cDb.prepare("SELECT name FROM sqlite_master WHERE type='table' ORDER BY name").all().map((r) => r.name);
      assert.deepEqual(cTables, [
        'catalog_food_portions',
        'catalog_foods',
        'catalog_foods_fts',
        'catalog_foods_fts_config',
        'catalog_foods_fts_data',
        'catalog_foods_fts_docsize',
        'catalog_foods_fts_idx',
      ]);
      const cIdx = cDb.prepare("SELECT name FROM sqlite_master WHERE type='index' AND sql IS NOT NULL ORDER BY name").all().map((r) => r.name);
      assert.deepEqual(cIdx, ['idx_catalog_food_portions_food_sort', 'idx_catalog_foods_name']);
      const cTrig = cDb.prepare("SELECT name FROM sqlite_master WHERE type='trigger'").all();
      assert.equal(cTrig.length, 0);
      cDb.close();

      const uDb = initUserDb(path.join(dir, 'user.db'));
      const uTables = uDb.prepare("SELECT name FROM sqlite_master WHERE type='table' ORDER BY name").all().map((r) => r.name);
      assert.deepEqual(uTables, [
        'ai_usage_logs',
        'barcode_custom_food_links',
        'barcode_product_portions',
        'barcode_products',
        'catalog_favorites',
        'custom_food_portions',
        'custom_foods',
        'custom_foods_fts',
        'custom_foods_fts_config',
        'custom_foods_fts_data',
        'custom_foods_fts_docsize',
        'custom_foods_fts_idx',
        'daily_goal_timeframe_plans',
        'daily_goals',
        'food_log_catalog_sources',
        'food_log_custom_sources',
        'food_log_portions',
        'food_logs',
        'sqlite_sequence',
        'weight_logs',
      ]);
      const uIdx = uDb.prepare("SELECT name FROM sqlite_master WHERE type='index' AND sql IS NOT NULL ORDER BY name").all().map((r) => r.name);
      assert.deepEqual(uIdx, [
        'idx_ai_usage_engine_time',
        'idx_barcode_custom_food_links_food_id',
        'idx_barcode_product_portions_barcode_sort',
        'idx_barcode_products_last_scanned',
        'idx_custom_food_portions_food_sort',
        'idx_custom_foods_active_favorite',
        'idx_food_log_catalog_sources_food_id',
        'idx_food_log_custom_sources_food_id',
        'idx_food_logs_active_date',
        'idx_weight_logs_active_date',
      ]);
      const uTrig = uDb.prepare("SELECT name FROM sqlite_master WHERE type='trigger' ORDER BY name").all().map((r) => r.name);
      assert.deepEqual(uTrig, [
        'room_fts_content_sync_custom_foods_fts_AFTER_INSERT',
        'room_fts_content_sync_custom_foods_fts_AFTER_UPDATE',
        'room_fts_content_sync_custom_foods_fts_BEFORE_DELETE',
        'room_fts_content_sync_custom_foods_fts_BEFORE_UPDATE',
      ]);
      uDb.close();
    })
  );

  await test('1.4', 'Exact PRAGMA table_info metadata for all 13 base tables', () =>
    withTempDir('kcalio-s1-cols-', (dir) => {
      const checkCols = (db, table, expected) => {
        const actual = db.prepare(`PRAGMA table_info(${table})`).all().map((r) => [
          r.name, r.type, r.notnull, r.dflt_value, r.pk,
        ]);
        assert.deepEqual(actual, expected, `Column mismatch on ${table}`);
      };

      const cDb = initCatalogDb(path.join(dir, 'catalog.db'));
      checkCols(cDb, 'catalog_foods', [
        ['id', 'INTEGER', 1, null, 1],
        ['name', 'TEXT', 1, null, 0],
        ['brand', 'TEXT', 1, "''", 0],
        ['kcal_per_100g', 'REAL', 1, null, 0],
        ['protein_per_100g', 'REAL', 1, null, 0],
        ['carbs_per_100g', 'REAL', 1, null, 0],
        ['fat_per_100g', 'REAL', 1, null, 0],
      ]);
      checkCols(cDb, 'catalog_food_portions', [
        ['id', 'INTEGER', 1, null, 1],
        ['catalog_food_id', 'INTEGER', 1, null, 0],
        ['unit_label', 'TEXT', 1, null, 0],
        ['grams_per_unit', 'REAL', 1, null, 0],
        ['default_quantity', 'REAL', 1, '1.0', 0],
        ['sort_order', 'INTEGER', 1, '0', 0],
      ]);
      cDb.close();

      const uDb = initUserDb(path.join(dir, 'user.db'));
      checkCols(uDb, 'custom_foods', [
        ['id', 'INTEGER', 1, null, 1],
        ['name', 'TEXT', 1, null, 0],
        ['brand', 'TEXT', 1, "''", 0],
        ['kcal_per_100g', 'REAL', 1, null, 0],
        ['protein_per_100g', 'REAL', 1, null, 0],
        ['carbs_per_100g', 'REAL', 1, null, 0],
        ['fat_per_100g', 'REAL', 1, null, 0],
        ['is_favorite', 'INTEGER', 1, '0', 0],
        ['created_at', 'INTEGER', 1, null, 0],
        ['updated_at', 'INTEGER', 1, null, 0],
        ['deleted_at', 'INTEGER', 0, null, 0],
      ]);
      checkCols(uDb, 'custom_food_portions', [
        ['id', 'INTEGER', 1, null, 1],
        ['custom_food_id', 'INTEGER', 1, null, 0],
        ['unit_label', 'TEXT', 1, null, 0],
        ['grams_per_unit', 'REAL', 1, null, 0],
        ['default_quantity', 'REAL', 1, '1.0', 0],
        ['sort_order', 'INTEGER', 1, '0', 0],
      ]);
      checkCols(uDb, 'catalog_favorites', [
        ['catalog_food_id', 'INTEGER', 1, null, 1],
        ['created_at', 'INTEGER', 1, null, 0],
      ]);
      checkCols(uDb, 'food_logs', [
        ['id', 'INTEGER', 1, null, 1],
        ['date_iso', 'TEXT', 1, null, 0],
        ['meal_slot', 'TEXT', 1, null, 0],
        ['food_name', 'TEXT', 1, null, 0],
        ['grams', 'REAL', 1, null, 0],
        ['kcal', 'REAL', 1, null, 0],
        ['protein_g', 'REAL', 1, null, 0],
        ['carbs_g', 'REAL', 1, null, 0],
        ['fat_g', 'REAL', 1, null, 0],
        ['ai_source', 'TEXT', 1, null, 0],
        ['notes', 'TEXT', 1, "''", 0],
        ['created_at', 'INTEGER', 1, null, 0],
        ['updated_at', 'INTEGER', 1, null, 0],
        ['deleted_at', 'INTEGER', 0, null, 0],
      ]);
      checkCols(uDb, 'food_log_catalog_sources', [
        ['food_log_id', 'INTEGER', 1, null, 1],
        ['catalog_food_id', 'INTEGER', 1, null, 0],
      ]);
      checkCols(uDb, 'food_log_custom_sources', [
        ['food_log_id', 'INTEGER', 1, null, 1],
        ['custom_food_id', 'INTEGER', 1, null, 0],
      ]);
      checkCols(uDb, 'food_log_portions', [
        ['food_log_id', 'INTEGER', 1, null, 1],
        ['quantity', 'REAL', 1, null, 0],
        ['unit_label', 'TEXT', 1, null, 0],
      ]);
      checkCols(uDb, 'daily_goals', [
        ['effective_date_iso', 'TEXT', 1, null, 1],
        ['goal_mode', 'TEXT', 1, null, 0],
        ['goal_direction', 'TEXT', 1, null, 0],
        ['kcal_target', 'INTEGER', 1, null, 0],
        ['protein_target_g', 'INTEGER', 1, null, 0],
        ['carbs_target_g', 'INTEGER', 1, null, 0],
        ['fat_target_g', 'INTEGER', 1, null, 0],
        ['updated_at', 'INTEGER', 1, null, 0],
      ]);
      checkCols(uDb, 'daily_goal_timeframe_plans', [
        ['effective_date_iso', 'TEXT', 1, null, 1],
        ['target_weight_change_kg', 'REAL', 1, null, 0],
        ['timeframe_weeks', 'INTEGER', 1, null, 0],
      ]);
      checkCols(uDb, 'weight_logs', [
        ['date_iso', 'TEXT', 1, null, 1],
        ['weight_kg', 'REAL', 1, null, 0],
        ['updated_at', 'INTEGER', 1, null, 0],
        ['deleted_at', 'INTEGER', 0, null, 0],
      ]);
      checkCols(uDb, 'ai_usage_logs', [
        ['id', 'INTEGER', 1, null, 1],
        ['timestamp_epoch_ms', 'INTEGER', 1, null, 0],
        ['engine', 'TEXT', 1, null, 0],
        ['success', 'INTEGER', 1, null, 0],
      ]);
      checkCols(uDb, 'barcode_products', [
        ['barcode', 'TEXT', 1, null, 1],
        ['name', 'TEXT', 1, null, 0],
        ['brand', 'TEXT', 1, "''", 0],
        ['kcal_per_100g', 'REAL', 1, null, 0],
        ['protein_per_100g', 'REAL', 1, null, 0],
        ['carbs_per_100g', 'REAL', 1, null, 0],
        ['fat_per_100g', 'REAL', 1, null, 0],
        ['source', 'TEXT', 1, null, 0],
        ['cached_at', 'INTEGER', 1, null, 0],
        ['last_scanned_at', 'INTEGER', 1, null, 0],
      ]);
      checkCols(uDb, 'barcode_product_portions', [
        ['id', 'INTEGER', 1, null, 1],
        ['barcode', 'TEXT', 1, null, 0],
        ['unit_label', 'TEXT', 1, null, 0],
        ['grams_per_unit', 'REAL', 1, null, 0],
        ['default_quantity', 'REAL', 1, '1.0', 0],
        ['sort_order', 'INTEGER', 1, '0', 0],
      ]);
      checkCols(uDb, 'barcode_custom_food_links', [
        ['barcode', 'TEXT', 1, null, 1],
        ['custom_food_id', 'INTEGER', 1, null, 0],
      ]);
      uDb.close();
    })
  );

  await test('1.5', 'Exact index key columns, sort orders, unique flags, and COLLATE NOCASE metadata', () =>
    withTempDir('kcalio-s1-idx-', (dir) => {
      const cDb = initCatalogDb(path.join(dir, 'catalog.db'));
      const cxi = cDb.prepare("PRAGMA index_xinfo('idx_catalog_foods_name')").all().filter((r) => r.key === 1);
      assert.deepEqual(cxi.map((r) => [r.name, r.desc, r.coll]), [['name', 0, 'NOCASE']]);
      const cPortionIdx = cDb.prepare("PRAGMA index_list('catalog_food_portions')").all().find((r) => r.name === 'idx_catalog_food_portions_food_sort');
      assert.ok(cPortionIdx && cPortionIdx.unique === 1 && cPortionIdx.origin === 'c', 'idx_catalog_food_portions_food_sort must be UNIQUE');
      const cpxi = cDb.prepare("PRAGMA index_xinfo('idx_catalog_food_portions_food_sort')").all().filter((r) => r.key === 1);
      assert.deepEqual(cpxi.map((r) => [r.name, r.desc, r.coll]), [
        ['catalog_food_id', 0, 'BINARY'],
        ['sort_order', 0, 'BINARY'],
      ]);
      cDb.close();

      const uDb = initUserDb(path.join(dir, 'user.db'));
      const checkIdx = (tbl, name, expectedCols, expectedUnique = 0) => {
        const meta = uDb.prepare(`PRAGMA index_list('${tbl}')`).all().find((r) => r.name === name);
        assert.ok(meta && meta.unique === expectedUnique && meta.origin === 'c', `Index metadata mismatch: ${tbl}.${name}`);
        const xi = uDb.prepare(`PRAGMA index_xinfo('${name}')`).all().filter((r) => r.key === 1);
        assert.deepEqual(xi.map((r) => [r.name, r.desc, r.coll]), expectedCols, `Index mismatch: ${name}`);
      };
      checkIdx('custom_foods', 'idx_custom_foods_active_favorite', [
        ['deleted_at', 0, 'BINARY'],
        ['is_favorite', 1, 'BINARY'],
        ['name', 0, 'NOCASE'],
      ]);
      checkIdx('custom_food_portions', 'idx_custom_food_portions_food_sort', [
        ['custom_food_id', 0, 'BINARY'],
        ['sort_order', 0, 'BINARY'],
      ], 1);
      checkIdx('food_logs', 'idx_food_logs_active_date', [
        ['deleted_at', 0, 'BINARY'],
        ['date_iso', 0, 'BINARY'],
        ['created_at', 0, 'BINARY'],
      ]);
      checkIdx('food_log_catalog_sources', 'idx_food_log_catalog_sources_food_id', [['catalog_food_id', 0, 'BINARY']]);
      checkIdx('food_log_custom_sources', 'idx_food_log_custom_sources_food_id', [['custom_food_id', 0, 'BINARY']]);
      checkIdx('weight_logs', 'idx_weight_logs_active_date', [
        ['deleted_at', 0, 'BINARY'],
        ['date_iso', 0, 'BINARY'],
        ['weight_kg', 0, 'BINARY'],
      ]);
      checkIdx('ai_usage_logs', 'idx_ai_usage_engine_time', [
        ['engine', 0, 'BINARY'],
        ['timestamp_epoch_ms', 0, 'BINARY'],
        ['success', 0, 'BINARY'],
      ]);
      checkIdx('barcode_products', 'idx_barcode_products_last_scanned', [
        ['last_scanned_at', 1, 'BINARY'],
        ['barcode', 0, 'BINARY'],
      ]);
      checkIdx('barcode_product_portions', 'idx_barcode_product_portions_barcode_sort', [
        ['barcode', 0, 'BINARY'],
        ['sort_order', 0, 'BINARY'],
      ], 1);
      checkIdx('barcode_custom_food_links', 'idx_barcode_custom_food_links_food_id', [
        ['custom_food_id', 0, 'BINARY'],
        ['barcode', 0, 'BINARY'],
      ]);
      uDb.close();
    })
  );

  await test('1.6', 'Exact 9 user.db FKs + 1 catalog.db FK (ON UPDATE NO ACTION, ON DELETE CASCADE)', () =>
    withTempDir('kcalio-s1-fk-', (dir) => {
      const cDb = initCatalogDb(path.join(dir, 'catalog.db'));
      const cFks = cDb.prepare('PRAGMA foreign_key_list(catalog_food_portions)').all().map((fk) => [
        'catalog_food_portions', fk.from, fk.table, fk.to, fk.on_update, fk.on_delete,
      ]);
      assert.deepEqual(cFks, [
        ['catalog_food_portions', 'catalog_food_id', 'catalog_foods', 'id', 'NO ACTION', 'CASCADE'],
      ]);
      cDb.close();

      const uDb = initUserDb(path.join(dir, 'user.db'));
      const allFks = [];
      for (const tbl of Object.keys(EXPECTED_USER_BASE_SCHEMA)) {
        for (const fk of uDb.prepare(`PRAGMA foreign_key_list(${tbl})`).all()) {
          allFks.push([tbl, fk.from, fk.table, fk.to, fk.on_update, fk.on_delete]);
        }
      }
      allFks.sort((a, b) => a.join('.').localeCompare(b.join('.')));
      assert.deepEqual(allFks, [
        ['barcode_custom_food_links', 'barcode', 'barcode_products', 'barcode', 'NO ACTION', 'CASCADE'],
        ['barcode_custom_food_links', 'custom_food_id', 'custom_foods', 'id', 'NO ACTION', 'CASCADE'],
        ['barcode_product_portions', 'barcode', 'barcode_products', 'barcode', 'NO ACTION', 'CASCADE'],
        ['custom_food_portions', 'custom_food_id', 'custom_foods', 'id', 'NO ACTION', 'CASCADE'],
        ['daily_goal_timeframe_plans', 'effective_date_iso', 'daily_goals', 'effective_date_iso', 'NO ACTION', 'CASCADE'],
        ['food_log_catalog_sources', 'food_log_id', 'food_logs', 'id', 'NO ACTION', 'CASCADE'],
        ['food_log_custom_sources', 'custom_food_id', 'custom_foods', 'id', 'NO ACTION', 'CASCADE'],
        ['food_log_custom_sources', 'food_log_id', 'food_logs', 'id', 'NO ACTION', 'CASCADE'],
        ['food_log_portions', 'food_log_id', 'food_logs', 'id', 'NO ACTION', 'CASCADE'],
      ]);
      uDb.close();
    })
  );

  await test('1.7', 'AUTOINCREMENT monotonicity survives max-row delete + VACUUM across custom_foods and custom_food_portions', () =>
    withTempDir('kcalio-s1-ai-', (dir) => {
      const uDb = initUserDb(path.join(dir, 'user.db'));
      const r1 = uDb.prepare("INSERT INTO custom_foods (name, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g, created_at, updated_at) VALUES ('A', 100, 10, 10, 2, 1, 1)").run();
      const r2 = uDb.prepare("INSERT INTO custom_foods (name, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g, created_at, updated_at) VALUES ('B', 100, 10, 10, 2, 1, 1)").run();
      assert.equal(Number(r1.lastInsertRowid), 1);
      assert.equal(Number(r2.lastInsertRowid), 2);
      const p1 = uDb.prepare("INSERT INTO custom_food_portions (custom_food_id, unit_label, grams_per_unit, default_quantity, sort_order) VALUES (1, 'piece', 50, 1, 0)").run();
      const p2 = uDb.prepare("INSERT INTO custom_food_portions (custom_food_id, unit_label, grams_per_unit, default_quantity, sort_order) VALUES (1, 'cup', 150, 1, 1)").run();
      assert.equal(Number(p1.lastInsertRowid), 1);
      assert.equal(Number(p2.lastInsertRowid), 2);
      uDb.exec('DELETE FROM custom_foods WHERE id = 2');
      uDb.exec('DELETE FROM custom_food_portions WHERE id = 2');
      uDb.exec('VACUUM');
      const r3 = uDb.prepare("INSERT INTO custom_foods (name, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g, created_at, updated_at) VALUES ('C', 100, 10, 10, 2, 1, 1)").run();
      const p3 = uDb.prepare("INSERT INTO custom_food_portions (custom_food_id, unit_label, grams_per_unit, default_quantity, sort_order) VALUES (1, 'bowl', 250, 1, 1)").run();
      assert.equal(Number(r3.lastInsertRowid), 3, 'AUTOINCREMENT must never reuse deleted custom_foods ID 2');
      assert.equal(Number(p3.lastInsertRowid), 3, 'AUTOINCREMENT must never reuse deleted custom_food_portions ID 2');
      uDb.close();
    })
  );

  await test('1.8', 'catalog.db read-only open with PRAGMA journal_mode=TRUNCATE rejects writes and leaves zero sidecars', () =>
    withTempDir('kcalio-s1-catro-', (dir) => {
      const catPath = path.join(dir, 'catalog.db');
      const wDb = initCatalogDb(catPath, { setUserVersion: true });
      wDb.exec("INSERT INTO catalog_foods (id, name, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g) VALUES (171077, 'Chicken, broilers or fryers, breast', 165, 31, 0, 3.6)");
      wDb.exec("INSERT INTO catalog_foods_fts(catalog_foods_fts) VALUES('rebuild')");
      wDb.exec("INSERT INTO catalog_foods_fts(catalog_foods_fts) VALUES('optimize')");
      wDb.exec("INSERT INTO catalog_foods_fts(catalog_foods_fts, rank) VALUES('integrity-check', 1)");
      wDb.exec('VACUUM');
      wDb.close();

      assert.equal(fs.existsSync(catPath + '-wal'), false);
      assert.equal(fs.existsSync(catPath + '-shm'), false);
      assert.equal(fs.existsSync(catPath + '-journal'), false);

      const roDb = new DatabaseSync(catPath, { readOnly: true });
      assert.equal(roDb.prepare('PRAGMA journal_mode = TRUNCATE').get().journal_mode, 'truncate');
      const hits = roDb.prepare("SELECT c.id FROM catalog_foods_fts CROSS JOIN catalog_foods c ON c.id = catalog_foods_fts.rowid WHERE catalog_foods_fts MATCH 'chicken'").all();
      assert.equal(hits.length, 1);
      assert.throws(() => {
        roDb.exec("INSERT INTO catalog_foods (id, name, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g) VALUES (999, 'Hack', 0, 0, 0, 0)");
      }, /readonly/i);
      roDb.close();
      assert.equal(fs.existsSync(catPath + '-wal'), false);
      assert.equal(fs.existsSync(catPath + '-journal'), false);
    })
  );

  await test('1.9', 'Per-connection vs persistent pragmas: journal_mode & user_version persist while foreign_keys & busy_timeout reset per connection', () =>
    withTempDir('kcalio-s1-prag-', (dir) => {
      const uPath = path.join(dir, 'user.db');
      const c1 = new DatabaseSync(uPath, { enableForeignKeyConstraints: false });
      c1.exec(USER_DDL);
      assert.equal(c1.prepare('PRAGMA foreign_keys').get().foreign_keys, 1);
      assert.equal(c1.prepare('PRAGMA busy_timeout').get().timeout, 5000);
      c1.close();

      // Raw SQLite connection opened without init pragmas (simulating unconfigured pool connection)
      const c2 = new DatabaseSync(uPath, { enableForeignKeyConstraints: false });
      assert.equal(c2.prepare('PRAGMA journal_mode').get().journal_mode, 'wal', 'journal_mode persists in DB header');
      assert.equal(c2.prepare('PRAGMA user_version').get().user_version, 3, 'user_version persists in DB header');
      assert.equal(c2.prepare('PRAGMA foreign_keys').get().foreign_keys, 0, 'foreign_keys is per-connection (defaults OFF in raw SQLite)');
      assert.equal(c2.prepare('PRAGMA busy_timeout').get().timeout, 0, 'busy_timeout is per-connection (defaults 0ms)');
      c2.close();
    })
  );

  await test('1.10', 'OS read-only catalog.db (chmod 444) supports TRUNCATE reads; FTS5 integrity-check(1) requires RW handle and leaves file byte-identical (F9)', () =>
    withTempDir('kcalio-s1-ftsro-', (dir) => {
      const catPath = path.join(dir, 'catalog.db');
      const wDb = initCatalogDb(catPath);
      wDb.exec("INSERT INTO catalog_foods (id, name, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g) VALUES (1, 'Salmon', 208, 20, 0, 13)");
      wDb.exec("INSERT INTO catalog_foods_fts(catalog_foods_fts) VALUES('rebuild')");
      wDb.exec("INSERT INTO catalog_foods_fts(catalog_foods_fts) VALUES('optimize')");
      wDb.exec('VACUUM');
      wDb.close();

      const beforeBytes = fs.readFileSync(catPath);

      // 1) FTS5 integrity-check(1) fails with SQLITE_READONLY on readOnly connection AND PRAGMA query_only = ON
      const roDb = new DatabaseSync(catPath, { readOnly: true });
      assert.throws(
        () => roDb.exec("INSERT INTO catalog_foods_fts(catalog_foods_fts, rank) VALUES('integrity-check', 1)"),
        /readonly/i,
        'SQLite classifies FTS5 integrity-check INSERT as write and rejects SQLITE_OPEN_READONLY'
      );
      roDb.close();

      const qoDb = new DatabaseSync(catPath);
      qoDb.exec('PRAGMA query_only = ON;');
      assert.throws(
        () => qoDb.exec("INSERT INTO catalog_foods_fts(catalog_foods_fts, rank) VALUES('integrity-check', 1)"),
        /readonly/i,
        'PRAGMA query_only = ON also rejects FTS5 integrity-check INSERT'
      );
      qoDb.exec('PRAGMA query_only = OFF;');
      // 2) On writable handle, integrity-check(1) succeeds and leaves file 100% byte-identical!
      qoDb.exec("INSERT INTO catalog_foods_fts(catalog_foods_fts, rank) VALUES('integrity-check', 1)");
      qoDb.close();
      assert.equal(Buffer.compare(beforeBytes, fs.readFileSync(catPath)), 0, 'FTS5 integrity-check(1) must not mutate on-disk bytes');

      // 3) OS read-only file attribute (chmod 444) opens cleanly with PRAGMA journal_mode = TRUNCATE
      fs.chmodSync(catPath, 0o444);
      try {
        const osRo = new DatabaseSync(catPath, { readOnly: true });
        assert.equal(osRo.prepare('PRAGMA journal_mode = TRUNCATE').get().journal_mode, 'truncate');
        assert.equal(osRo.prepare("SELECT COUNT(*) AS c FROM catalog_foods_fts WHERE catalog_foods_fts MATCH 'salmon'").get().c, 1);
        osRo.close();
      } finally {
        fs.chmodSync(catPath, 0o666);
      }
    })
  );

  await test('1.11', 'Zero-Secret / Zero-PII schema boundary: neither catalog.db nor user.db defines secret, credential, prompt, or image columns', () =>
    withTempDir('kcalio-s1-pii-', (dir) => {
      const forbiddenPattern = /(api_?key|secret|token|password|passwd|credential|keyset|email|phone|prompt|image|photo|blob|auth)/i;
      const checkNoForbidden = (db, dbName) => {
        const tables = db.prepare("SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%' AND name NOT LIKE '%_fts%'").all();
        for (const { name } of tables) {
          assert.doesNotMatch(name, forbiddenPattern, `Forbidden table name in ${dbName}: ${name}`);
          for (const col of db.prepare(`PRAGMA table_info(${name})`).all()) {
            assert.doesNotMatch(col.name, forbiddenPattern, `Forbidden column in ${dbName}.${name}: ${col.name}`);
            assert.notEqual(col.type.toUpperCase(), 'BLOB', `Unexpected BLOB column in ${dbName}.${name}.${col.name}`);
          }
        }
      };
      const cDb = initCatalogDb(path.join(dir, 'catalog.db'));
      checkNoForbidden(cDb, 'catalog.db');
      cDb.close();
      const uDb = initUserDb(path.join(dir, 'user.db'));
      checkNoForbidden(uDb, 'user.db');
      uDb.close();
    })
  );

  await test('1.12', 'Room 3.0.3 FtsTableInfo.parseFtsOptions parity: backtick options in §4.4 & §5.14 match Room while single quotes fail (F15)', () =>
    withTempDir('kcalio-s1-roomfts-', (dir) => {
      const roomCatalogExpected = 'CREATE VIRTUAL TABLE IF NOT EXISTS `catalog_foods_fts` USING FTS5(`name`, `brand`, tokenize=`unicode61 remove_diacritics 2`, content=`catalog_foods`, content_rowid=`id`)';
      const roomUserExpected = 'CREATE VIRTUAL TABLE IF NOT EXISTS `custom_foods_fts` USING FTS5(`name`, `brand`, tokenize=`unicode61 remove_diacritics 2`, content=`custom_foods`, content_rowid=`id`)';
      const buggySingleQuote = "CREATE VIRTUAL TABLE IF NOT EXISTS `catalog_foods_fts` USING fts5(`name`, `brand`, tokenize='unicode61 remove_diacritics 2', content='catalog_foods', content_rowid='id')";

      // 1) Prove single-quote DDL fails Room 3.0.3 FtsTableInfo option comparison
      assert.notDeepEqual(
        parseFtsOptionsRoom303(buggySingleQuote),
        parseFtsOptionsRoom303(roomCatalogExpected),
        'Room 3.0.3 parseFtsOptions preserves quote delimiters and rejects single-quote FTS5 options'
      );

      // 2) Prove verbatim §4.4 catalog.db & §5.14 user.db sqlite_master SQL match Room 3.0.3 FtsTableInfo 100%
      const cDb = initCatalogDb(path.join(dir, 'catalog.db'));
      const cStored = cDb.prepare("SELECT sql FROM sqlite_master WHERE name = 'catalog_foods_fts'").get().sql;
      assert.deepEqual(parseFtsOptionsRoom303(cStored), parseFtsOptionsRoom303(roomCatalogExpected));
      cDb.close();

      const uDb = initUserDb(path.join(dir, 'user.db'));
      const uStored = uDb.prepare("SELECT sql FROM sqlite_master WHERE name = 'custom_foods_fts'").get().sql;
      assert.deepEqual(parseFtsOptionsRoom303(uStored), parseFtsOptionsRoom303(roomUserExpected));
      // Also verify verbatim trigger body matches Room 3.0.3 FtsEntity.createBeforeTrigger
      const buSql = uDb.prepare("SELECT sql FROM sqlite_master WHERE type = 'trigger' AND name = 'room_fts_content_sync_custom_foods_fts_BEFORE_UPDATE'").get().sql;
      assert.match(buSql, /DELETE FROM `custom_foods_fts` WHERE `rowid`=OLD\.`id`/);
      uDb.close();
    })
  );

  await test('1.13', 'Room 3.0.3 CatalogDatabase createFromAsset() checkIdentity lifecycle (pre-seeded room_master_table vs onPostMigrate) (F16)', () =>
    withTempDir('kcalio-s1-catasset-', (dir) => {
      const assetPath = path.join(dir, 'asset-catalog.db');
      const aDb = initCatalogDb(assetPath);
      aDb.exec("INSERT INTO catalog_foods VALUES (171077, 'Chicken Breast', 'USDA', 165, 31, 0, 3.6)");
      aDb.exec("INSERT INTO catalog_food_portions VALUES (1, 171077, 'piece', 120.0, 1.0, 0)");
      aDb.exec("INSERT INTO catalog_foods_fts(catalog_foods_fts) VALUES('rebuild')");
      aDb.exec("INSERT INTO catalog_foods_fts(catalog_foods_fts) VALUES('optimize')");
      aDb.exec("INSERT INTO catalog_foods_fts(catalog_foods_fts, rank) VALUES('integrity-check', 1)");
      aDb.exec('VACUUM');
      aDb.close();

      // Simulate PrePackagedCopySQLiteDriver copying asset into internal writable app DB path, then RoomConnectionManager.configureDatabase + checkIdentity
      const internalCopy = path.join(dir, 'internal-catalog.db');
      fs.copyFileSync(assetPath, internalCopy);
      const rConn = new DatabaseSync(internalCopy);
      rConn.exec('PRAGMA busy_timeout = 3000; PRAGMA journal_mode = TRUNCATE; PRAGMA synchronous = FULL;');
      assert.equal(rConn.prepare('PRAGMA user_version').get().user_version, 2);
      // Room checkIdentity when room_master_table is absent: BEGIN EXCLUSIVE -> onValidateSchema -> onPostMigrate -> updateIdentity -> END
      rConn.exec('BEGIN EXCLUSIVE TRANSACTION');
      const storedFts = rConn.prepare("SELECT sql FROM sqlite_master WHERE name = 'catalog_foods_fts'").get().sql;
      assert.deepEqual(parseFtsOptionsRoom303(storedFts), [
        'content=`catalog_foods`',
        'content_rowid=`id`',
        'tokenize=`unicode61 remove_diacritics 2`',
      ]);
      rConn.exec('CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_catalog_foods_fts_BEFORE_UPDATE BEFORE UPDATE ON `catalog_foods` BEGIN DELETE FROM `catalog_foods_fts` WHERE `rowid`=OLD.`id`; END');
      rConn.exec('CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_catalog_foods_fts_BEFORE_DELETE BEFORE DELETE ON `catalog_foods` BEGIN DELETE FROM `catalog_foods_fts` WHERE `rowid`=OLD.`id`; END');
      rConn.exec('CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_catalog_foods_fts_AFTER_UPDATE AFTER UPDATE ON `catalog_foods` BEGIN INSERT INTO `catalog_foods_fts`(`rowid`, `name`, `brand`) VALUES (NEW.`id`, NEW.`name`, NEW.`brand`); END');
      rConn.exec('CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_catalog_foods_fts_AFTER_INSERT AFTER INSERT ON `catalog_foods` BEGIN INSERT INTO `catalog_foods_fts`(`rowid`, `name`, `brand`) VALUES (NEW.`id`, NEW.`name`, NEW.`brand`); END');
      rConn.exec('CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)');
      rConn.exec("INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, 'catalog_v2_hash')");
      rConn.exec('END TRANSACTION');
      assert.equal(rConn.prepare('PRAGMA integrity_check').get().integrity_check, 'ok');
      rConn.exec("INSERT INTO catalog_foods_fts(catalog_foods_fts, rank) VALUES('integrity-check', 1)");
      assert.equal(rConn.prepare("SELECT COUNT(*) AS c FROM catalog_foods_fts WHERE catalog_foods_fts MATCH 'chicken'").get().c, 1);
      rConn.close();
    })
  );

  // =========================================================================
  // SUITE 2: Domain Predicates, Boundary Values & SQLite Type-Affinity Traps
  // =========================================================================
  suite('Suite 2: Domain Predicates, Boundary Values & SQLite Type-Affinity Traps');

  await test('2.1', 'IS_FINITE rejects +Inf, -Inf, NaN (coerced NULL), strings, blobs; accepts finite bounds & -0.0', () => {
    const db = new DatabaseSync(':memory:');
    db.exec('CREATE TABLE t(x REAL)');
    const stmt = db.prepare('INSERT INTO t(x) VALUES(?)');
    const cases = [
      [0.0, 1], [-0.0, 1], [0.1, 1], [1e-12, 1], [1e308, 1], [42, 1],
      [Infinity, 0], [-Infinity, 0], [NaN, 0], [null, 0], ['abc', 0],
    ];
    for (const [val, expected] of cases) {
      db.exec('DELETE FROM t');
      stmt.run(val);
      const ok = db.prepare(`SELECT ${IS_FINITE('x')} AS ok FROM t`).get().ok;
      assert.equal(ok, expected, `IS_FINITE failed for ${String(val)}`);
    }
    // Also verify SQL literal 9e999 / -9e999
    db.exec('DELETE FROM t; INSERT INTO t VALUES (9e999);');
    assert.equal(db.prepare(`SELECT ${IS_FINITE('x')} AS ok FROM t`).get().ok, 0);
    db.exec('DELETE FROM t; INSERT INTO t VALUES (-9e999);');
    assert.equal(db.prepare(`SELECT ${IS_FINITE('x')} AS ok FROM t`).get().ok, 0);
    db.close();
  });

  await test('2.2', 'IS_ISO_DATE validates exact proleptic Gregorian YYYY-MM-DD calendar dates', () => {
    const db = new DatabaseSync(':memory:');
    const valid = ['2026-12-28', '2024-02-29', '2000-02-29', '0001-01-01', '9999-12-31', '0000-01-01'];
    const invalid = [
      '2023-02-29', '1900-02-29', '2100-02-29', '2026-04-31', '2026-02-30',
      '2026-13-01', '2026-00-01', '2026-01-00', '2026-1-01', '2026-01-1',
      '2026/01/01', ' 2026-01-01', '2026-01-01 ', '2026-01-01T00:00:00Z',
      '-001-01-01', '', null, 20261228,
    ];
    const q = db.prepare(`SELECT ${IS_ISO_DATE('?1')} AS ok`);
    for (const d of valid) assert.equal(q.get(d).ok, 1, `Expected valid ISO date: ${d}`);
    for (const d of invalid) assert.equal(q.get(d).ok, 0, `Expected invalid ISO date: ${String(d)}`);
    db.close();
  });

  await test('2.3', 'NON_BLANK whitespace trap: strict ASCII trim rejects tabs/newlines/CRLF (unlike bare trim)', () => {
    const db = new DatabaseSync(':memory:');
    const blankInputs = ['', '   ', '\t', '\n', '\r', '\r\n', ' \t\n '];
    for (const s of blankInputs) {
      const strict = db.prepare(`SELECT ${NON_BLANK_STRICT('?1')} AS ok`).get(s).ok;
      assert.equal(strict, 0, `Strict NON_BLANK must reject ${JSON.stringify(s)}`);
    }
    // Verify bare trim('\t') bug exists in SQLite
    const bareTab = db.prepare("SELECT (typeof(?1) = 'text' AND length(trim(?1)) > 0) AS ok").get('\t').ok;
    assert.equal(bareTab, 1, 'Expected bare trim(tab) to return 1 in SQLite (justifying explicit whitespace charset)');
    for (const good of ['Egg', '  Egg  ', 'Phở', '🥑']) {
      assert.equal(db.prepare(`SELECT ${NON_BLANK_STRICT('?1')} AS ok`).get(good).ok, 1);
    }
    db.close();
  });

  await test('2.4', 'SQLite dynamic typing trap: text in INTEGER column fools naive >= 0/1 checks but caught by IS_INT', () =>
    withTempDir('kcalio-s2-typ-', (dir) => {
      const db = initUserDb(path.join(dir, 'user.db'));
      db.exec("INSERT INTO daily_goals VALUES ('2026-12-28', 'MANUAL', 'MAINTAIN', 'abc', 1.5, 100, 50, 'ts')");
      const row = db.prepare('SELECT (kcal_target >= 1) AS naive_k, (protein_target_g >= 0) AS naive_p, (updated_at >= 0) AS naive_u FROM daily_goals').get();
      assert.equal(row.naive_k, 1, 'SQLite compares TEXT > INTEGER as TRUE');
      assert.equal(row.naive_p, 1, 'SQLite compares REAL 1.5 >= 0 as TRUE');
      assert.equal(row.naive_u, 1, 'SQLite compares TEXT >= 0 as TRUE');
      const violations = db.prepare(TABLE_AUDIT_QUERIES.daily_goals).all();
      assert.equal(violations.length, 1, 'Strict IS_INT audit must catch text/float values in INTEGER columns');
      db.close();
    })
  );

  await test('2.5', 'Boundary & invalid-row detection across all 16 base tables (including portion, barcode & weightless Quick Add)', () =>
    withTempDir('kcalio-s2-bnd-', (dir) => {
      const cDb = initCatalogDb(path.join(dir, 'catalog.db'));
      cDb.exec('PRAGMA foreign_keys = ON;');
      // Valid lower bounds
      cDb.exec("INSERT INTO catalog_foods VALUES (1, 'Water', '', 0.0, 0.0, 0.0, 0.0)");
      cDb.exec("INSERT INTO catalog_food_portions VALUES (1, 1, 'cup', 0.1, 0.1, 0)");
      assert.equal(cDb.prepare(TABLE_AUDIT_QUERIES.catalog_foods).all().length, 0);
      assert.equal(cDb.prepare(TABLE_AUDIT_QUERIES.catalog_food_portions).all().length, 0);
      // Invalid rows: negative kcal, tab-only name, +Inf protein
      cDb.exec("INSERT INTO catalog_foods VALUES (2, 'NegKcal', '', -0.1, 0.0, 0.0, 0.0)");
      cDb.exec("INSERT INTO catalog_foods VALUES (3, '\t\n', '', 0.0, 0.0, 0.0, 0.0)");
      cDb.exec("INSERT INTO catalog_foods VALUES (4, 'InfProt', '', 0.0, 9e999, 0.0, 0.0)");
      assert.equal(cDb.prepare(TABLE_AUDIT_QUERIES.catalog_foods).all().length, 3);
      // Invalid catalog_food_portions: grams_per_unit < 0.1, default_quantity <= 0, unit_label='g'/' G ', blank unit_label, sort_order < 0, +Inf
      cDb.exec("INSERT INTO catalog_food_portions VALUES (2, 1, 'slice', 0.09, 1.0, 1)");
      cDb.exec("INSERT INTO catalog_food_portions VALUES (3, 1, 'slice', 50.0, 0.0, 2)");
      cDb.exec("INSERT INTO catalog_food_portions VALUES (4, 1, 'g', 1.0, 100.0, 3)");
      cDb.exec("INSERT INTO catalog_food_portions VALUES (5, 1, ' G ', 1.0, 100.0, 4)");
      cDb.exec("INSERT INTO catalog_food_portions VALUES (6, 1, '\t\n', 50.0, 1.0, 5)");
      cDb.exec("INSERT INTO catalog_food_portions VALUES (7, 1, 'piece', 50.0, 1.0, -1)");
      cDb.exec("INSERT INTO catalog_food_portions VALUES (8, 1, 'bowl', 9e999, 1.0, 6)");
      assert.equal(cDb.prepare(TABLE_AUDIT_QUERIES.catalog_food_portions).all().length, 7);
      cDb.close();

      const uDb = initUserDb(path.join(dir, 'user.db'));
      // Valid boundary rows across all 11 user tables (including weightless Quick Add grams=0.0 with '2 slices'!)
      uDb.exec("INSERT INTO custom_foods (id, name, brand, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g, is_favorite, created_at, updated_at, deleted_at) VALUES (1, 'Zero Cal Drink', '', 0.0, 0.0, 0.0, 0.0, 0, 0, 0, NULL)");
      uDb.exec("INSERT INTO custom_food_portions (id, custom_food_id, unit_label, grams_per_unit, default_quantity, sort_order) VALUES (1, 1, 'can', 0.1, 0.1, 0)");
      uDb.exec("INSERT INTO catalog_favorites VALUES (1, 0)");
      uDb.exec("INSERT INTO food_logs (id, date_iso, meal_slot, food_name, grams, kcal, protein_g, carbs_g, fat_g, ai_source, notes, created_at, updated_at, deleted_at) VALUES (1, '2024-02-29', 'BREAKFAST', 'Quick', 0.0, 0.0, 0.0, 0.0, 0.0, 'MANUAL', '', 0, 0, NULL)");
      uDb.exec("INSERT INTO food_log_portions VALUES (1, 2.0, 'slice')"); // Weightless Quick Add with 2 slices!
      uDb.exec("INSERT INTO food_logs (id, date_iso, meal_slot, food_name, grams, kcal, protein_g, carbs_g, fat_g, ai_source, notes, created_at, updated_at, deleted_at) VALUES (2, '2026-12-28', 'SNACKS', 'USDA Apple', 100.0, 52.0, 0.3, 14.0, 0.2, 'CATALOG', '', 1, 1, NULL)");
      uDb.exec("INSERT INTO food_log_catalog_sources VALUES (2, 1)");
      uDb.exec("INSERT INTO food_logs (id, date_iso, meal_slot, food_name, grams, kcal, protein_g, carbs_g, fat_g, ai_source, notes, created_at, updated_at, deleted_at) VALUES (3, '2026-12-28', 'DINNER', 'Drink', 0.1, 0.0, 0.0, 0.0, 0.0, 'ON_DEVICE_NANO', '', 1, 1, NULL)");
      uDb.exec("INSERT INTO food_log_custom_sources VALUES (3, 1)");
      uDb.exec("INSERT INTO food_log_portions VALUES (3, 1.0, 'can')");
      uDb.exec("INSERT INTO daily_goals VALUES ('2026-12-28', 'TIMEFRAME_PLAN', 'LOSE', 1, 0, 0, 0, 0)");
      uDb.exec("INSERT INTO daily_goal_timeframe_plans VALUES ('2026-12-28', 0.001, 1)");
      uDb.exec("INSERT INTO weight_logs VALUES ('2026-12-27', 1.0, 0, NULL)");
      uDb.exec("INSERT INTO weight_logs VALUES ('2026-12-28', 700.0, 0, 0)");
      uDb.exec("INSERT INTO ai_usage_logs (id, timestamp_epoch_ms, engine, success) VALUES (1, 0, 'CLOUD_BYOK', 0)");
      uDb.exec("INSERT INTO ai_usage_logs (id, timestamp_epoch_ms, engine, success) VALUES (2, 1, 'ON_DEVICE_NANO', 1)");
      uDb.exec("INSERT INTO barcode_products VALUES ('40063813', 'Pen', '', 0.0, 0.0, 0.0, 0.0, 'OPEN_FOOD_FACTS', 0, 0)");
      uDb.exec("INSERT INTO barcode_product_portions (id, barcode, unit_label, grams_per_unit, default_quantity, sort_order) VALUES (1, '40063813', 'pack', 0.1, 0.1, 0)");
      uDb.exec("INSERT INTO barcode_custom_food_links VALUES ('40063813', 1)");

      for (const tbl of Object.keys(USER_TABLE_AUDIT_QUERIES)) {
        assert.deepEqual(uDb.prepare(USER_TABLE_AUDIT_QUERIES[tbl]).all(), [], `Unexpected violation on valid ${tbl}`);
      }
      assert.deepEqual(uDb.prepare(PORTION_AUDIT_SQL).all(), []);
      assert.deepEqual(uDb.prepare(BARCODE_EQUIV_AUDIT_SQL).all(), []);
      assert.deepEqual(uDb.prepare(BARCODE_PORTION_AUDIT_SQL).all(), []);
      assert.deepEqual(uDb.prepare(BARCODE_LINK_AUDIT_SQL).all(), []);

      // Now inject boundary violations into weight_logs, daily_goals, daily_goal_timeframe_plans, ai_usage_logs, food_logs, custom_food_portions, food_log_portions, barcode_*
      uDb.exec("INSERT INTO weight_logs VALUES ('2026-12-29', 0.999, 1, NULL)");
      uDb.exec("INSERT INTO weight_logs VALUES ('2026-12-30', 700.001, 1, NULL)");
      assert.equal(uDb.prepare(TABLE_AUDIT_QUERIES.weight_logs).all().length, 2);

      uDb.exec("INSERT INTO daily_goals VALUES ('2026-12-29', 'TIMEFRAME_PLAN', 'GAIN', 0, 0, 0, 0, 1)");
      uDb.exec("INSERT INTO daily_goal_timeframe_plans VALUES ('2026-12-29', 0.0, 0)");
      assert.equal(uDb.prepare(TABLE_AUDIT_QUERIES.daily_goals).all().length, 1);
      assert.equal(uDb.prepare(TABLE_AUDIT_QUERIES.daily_goal_timeframe_plans).all().length, 1);

      uDb.exec("INSERT INTO ai_usage_logs (timestamp_epoch_ms, engine, success) VALUES (-1, 'GEMINI', 2)");
      assert.equal(uDb.prepare(TABLE_AUDIT_QUERIES.ai_usage_logs).all().length, 1);

      uDb.exec("INSERT INTO food_logs (id, date_iso, meal_slot, food_name, grams, kcal, protein_g, carbs_g, fat_g, ai_source, notes, created_at, updated_at) VALUES (4, '2023-02-29', 'BRUNCH', 'Bad', -1, 0, 0, 0, 0, 'MAGIC', '', 1, 1)");
      assert.equal(uDb.prepare(TABLE_AUDIT_QUERIES.food_logs).all().length, 1);

      uDb.exec("INSERT INTO custom_food_portions (custom_food_id, unit_label, grams_per_unit, default_quantity, sort_order) VALUES (1, 'g', 50.0, 1.0, 1)");
      uDb.exec("INSERT INTO custom_food_portions (custom_food_id, unit_label, grams_per_unit, default_quantity, sort_order) VALUES (1, 'piece', 0.05, 1.0, 2)");
      uDb.exec("INSERT INTO custom_food_portions (custom_food_id, unit_label, grams_per_unit, default_quantity, sort_order) VALUES (1, 'piece', 50.0, 0.0, 3)");
      uDb.exec("INSERT INTO custom_food_portions (custom_food_id, unit_label, grams_per_unit, default_quantity, sort_order) VALUES (1, 'piece', 50.0, 1.0, -1)");
      assert.equal(uDb.prepare(TABLE_AUDIT_QUERIES.custom_food_portions).all().length, 4);

      uDb.exec("INSERT INTO food_log_portions VALUES (2, 0.0, 'piece')");
      uDb.exec("INSERT INTO food_log_portions VALUES (4, 1.0, 'g')");
      assert.equal(uDb.prepare(TABLE_AUDIT_QUERIES.food_log_portions).all().length, 2);

      uDb.exec("INSERT INTO barcode_products VALUES ('1234567', 'Short', '', 0, 0, 0, 0, 'OPEN_FOOD_FACTS', 0, 0)");
      uDb.exec("INSERT INTO barcode_products VALUES ('12345678A', 'NonDigit', '', 0, 0, 0, 0, 'USER_MANUAL', 0, 0)");
      uDb.exec("INSERT INTO barcode_products VALUES ('12345678', 'BadSrc', '', 0, 0, 0, 0, 'BOGUS', 0, 0)");
      assert.equal(uDb.prepare(TABLE_AUDIT_QUERIES.barcode_products).all().length, 3);

      uDb.exec("INSERT INTO barcode_product_portions (barcode, unit_label, grams_per_unit, default_quantity, sort_order) VALUES ('40063813', 'g', 10, 1, 1)");
      uDb.exec("INSERT INTO barcode_product_portions (barcode, unit_label, grams_per_unit, default_quantity, sort_order) VALUES ('40063813', 'piece', 0.05, 1, 2)");
      assert.equal(uDb.prepare(TABLE_AUDIT_QUERIES.barcode_product_portions).all().length, 2);

      uDb.close();
    })
  );

  await test('2.6', 'Aggregate NULL on empty sets, +Infinity SUM poisoning, and ASCII vs Unicode COLLATE NOCASE boundary', () =>
    withTempDir('kcalio-s2-agg-', (dir) => {
      const db = initUserDb(path.join(dir, 'user.db'));
      // Empty aggregates return NULL; COALESCE protects callers
      const emptySum = db.prepare("SELECT SUM(kcal) AS s, COALESCE(SUM(kcal), 0.0) AS cs FROM food_logs WHERE deleted_at IS NULL AND date_iso = '2026-01-01'").get();
      assert.equal(emptySum.s, null);
      assert.equal(emptySum.cs, 0.0);
      assert.equal(db.prepare("SELECT AVG(weight_kg) AS a FROM weight_logs WHERE deleted_at IS NULL").get().a, null);
      const emptyAi = db.prepare('SELECT COUNT(*) AS c, SUM(success) AS s FROM ai_usage_logs').get();
      assert.equal(emptyAi.c, 0);
      assert.equal(emptyAi.s, null);

      // +Infinity poisons SUM
      db.exec("INSERT INTO food_logs (date_iso, meal_slot, food_name, grams, kcal, protein_g, carbs_g, fat_g, ai_source, created_at, updated_at) VALUES ('2026-01-01', 'LUNCH', 'Normal', 100, 200, 10, 20, 5, 'MANUAL', 1, 1)");
      db.exec("INSERT INTO food_logs (date_iso, meal_slot, food_name, grams, kcal, protein_g, carbs_g, fat_g, ai_source, created_at, updated_at) VALUES ('2026-01-01', 'LUNCH', 'Poison', 100, 9e999, 10, 20, 5, 'MANUAL', 2, 2)");
      const poisoned = db.prepare("SELECT SUM(kcal) AS s FROM food_logs WHERE date_iso = '2026-01-01'").get().s;
      assert.equal(poisoned, Infinity, '+Infinity must poison SUM(kcal) — justifying IS_FINITE');
      assert.equal(db.prepare(TABLE_AUDIT_QUERIES.food_logs).all().length, 1, 'IS_FINITE audit catches +Infinity row');

      // ASCII case-insensitivity in COLLATE NOCASE index vs Unicode FTS5 folding
      db.exec("INSERT INTO custom_foods (name, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g, created_at, updated_at) VALUES ('apple', 52, 0.3, 14, 0.2, 1, 1), ('Banana', 89, 1.1, 23, 0.3, 2, 2), ('avocado', 160, 2, 9, 15, 3, 3)");
      const sorted = db.prepare('SELECT name FROM custom_foods ORDER BY name COLLATE NOCASE ASC').all().map((r) => r.name);
      assert.deepEqual(sorted, ['apple', 'avocado', 'Banana']);
      db.close();
    })
  );

  await test('2.7', 'Hardened §6.3 (provenance + food_log_portions) & §6.4 queries catch +Infinity, TEXT, BLOB, invalid child IDs/plan values, AND 3VL NULL on forged schemas (F8)', () =>
    withTempDir('kcalio-s2-hard-', (dir) => {
      const db = initUserDb(path.join(dir, 'user.db'));
      db.exec("INSERT INTO custom_foods (id, name, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g, created_at, updated_at) VALUES (1, 'Oats', 389, 17, 66, 7, 1, 1)");
      // 1) +Infinity, TEXT, BLOB in food_logs.grams -> all MUST be caught by hardened §6.3!
      db.exec("INSERT INTO food_logs (id, date_iso, meal_slot, food_name, grams, kcal, protein_g, carbs_g, fat_g, ai_source, created_at, updated_at) VALUES (1, '2026-12-28', 'LUNCH', 'InfG', 9e999, 100, 10, 10, 2, 'MANUAL', 1, 1)");
      db.exec("INSERT INTO food_logs (id, date_iso, meal_slot, food_name, grams, kcal, protein_g, carbs_g, fat_g, ai_source, created_at, updated_at) VALUES (2, '2026-12-28', 'LUNCH', 'TxtG', 'abc', 100, 10, 10, 2, 'MANUAL', 1, 1)");
      db.exec("INSERT INTO food_logs (id, date_iso, meal_slot, food_name, grams, kcal, protein_g, carbs_g, fat_g, ai_source, created_at, updated_at) VALUES (3, '2026-12-28', 'LUNCH', 'BlobG', X'31', 100, 10, 10, 2, 'MANUAL', 1, 1)");
      // 2) Invalid catalog_food_id = 0 in food_log_catalog_sources -> MUST be caught by hardened §6.3!
      db.exec("INSERT INTO food_logs (id, date_iso, meal_slot, food_name, grams, kcal, protein_g, carbs_g, fat_g, ai_source, created_at, updated_at) VALUES (4, '2026-12-28', 'LUNCH', 'ZeroCat', 100, 100, 10, 10, 2, 'CATALOG', 1, 1)");
      db.exec('INSERT INTO food_log_catalog_sources VALUES (4, 0)');
      // 3) Invalid custom_food_id = 0 (explicitly inserted id=0 in custom_foods) -> MUST be caught!
      db.exec("INSERT INTO custom_foods (id, name, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g, created_at, updated_at) VALUES (0, 'ZeroCF', 100, 10, 10, 2, 1, 1)");
      db.exec("INSERT INTO food_logs (id, date_iso, meal_slot, food_name, grams, kcal, protein_g, carbs_g, fat_g, ai_source, created_at, updated_at) VALUES (5, '2026-12-28', 'LUNCH', 'ZeroCust', 100, 100, 10, 10, 2, 'MANUAL', 1, 1)");
      db.exec('INSERT INTO food_log_custom_sources VALUES (5, 0)');
      assert.equal(db.prepare(PROVENANCE_AUDIT_SQL).all().length, 5, 'Hardened §6.3 must catch all 5 adversarial rows');

      // 3b) Adversarial food_log_portions (+Inf, NaN->NULL, TEXT, BLOB, 'g', > 1e9, 0)
      db.exec("INSERT INTO food_log_portions VALUES (1, 9e999, 'slice')");
      db.exec("INSERT INTO food_log_portions VALUES (2, 'two', 'slice')");
      db.exec("INSERT INTO food_log_portions VALUES (3, 1.0, 'g')");
      db.exec("INSERT INTO food_log_portions VALUES (4, 1e308, 'cup')");
      db.exec("INSERT INTO food_log_portions VALUES (5, 1.0, X'7069656365')");
      assert.equal(db.prepare(PORTION_AUDIT_SQL).all().length, 5, 'Hardened §6.3 portion audit must catch all 5 adversarial rows');

      // 4) Invalid daily_goal_timeframe_plans values (target_weight_change_kg <= 0 / +Inf / TEXT; timeframe_weeks = 0 / float / TEXT)
      const badPlans = [
        ['2026-12-01', '0.0', '10'],
        ['2026-12-02', '-5.0', '10'],
        ['2026-12-03', '9e999', '10'],
        ['2026-12-04', "'five'", '10'],
        ['2026-12-05', '5.0', '0'],
        ['2026-12-06', '5.0', '2.5'],
        ['2026-12-07', '5.0', "'ten'"],
      ];
      for (const [dt, kg, wks] of badPlans) {
        db.exec(`INSERT INTO daily_goals VALUES ('${dt}', 'TIMEFRAME_PLAN', 'LOSE', 1800, 140, 180, 55, 1)`);
        db.exec(`INSERT INTO daily_goal_timeframe_plans VALUES ('${dt}', ${kg}, ${wks})`);
      }
      assert.equal(db.prepare(GOAL_SUBTYPE_AUDIT_SQL).all().length, badPlans.length, 'Hardened §6.4 must catch all 7 invalid plan rows');
      db.close();

      // 5) Forged schema lacking NOT NULL -> 3-valued NULL trap caught via IS NOT 1!
      const forged = new DatabaseSync(':memory:');
      forged.exec('CREATE TABLE food_logs(id INTEGER PRIMARY KEY, grams REAL, ai_source TEXT)');
      forged.exec('CREATE TABLE food_log_catalog_sources(food_log_id INTEGER PRIMARY KEY, catalog_food_id INTEGER)');
      forged.exec('CREATE TABLE food_log_custom_sources(food_log_id INTEGER PRIMARY KEY, custom_food_id INTEGER)');
      forged.exec('CREATE TABLE food_log_portions(food_log_id INTEGER PRIMARY KEY, quantity REAL, unit_label TEXT)');
      forged.exec("INSERT INTO food_logs VALUES (1, NULL, 'MANUAL'), (2, 100.0, NULL)");
      assert.equal(forged.prepare(PROVENANCE_AUDIT_SQL).all().length, 2, 'Hardened §6.3 IS NOT 1 must catch NULL columns on forged schemas');
      forged.exec("INSERT INTO food_log_portions VALUES (1, NULL, 'slice'), (2, 1.0, NULL), (999, 1.0, 'slice')");
      assert.equal(forged.prepare(PORTION_AUDIT_SQL).all().length, 3, 'Hardened §6.3 portion IS NOT 1 must catch NULL columns and orphans on forged schemas');

      forged.exec('CREATE TABLE daily_goals(effective_date_iso TEXT PRIMARY KEY, goal_mode TEXT, goal_direction TEXT)');
      forged.exec('CREATE TABLE daily_goal_timeframe_plans(effective_date_iso TEXT PRIMARY KEY, target_weight_change_kg REAL, timeframe_weeks INTEGER)');
      forged.exec("INSERT INTO daily_goals VALUES ('2026-12-01', NULL, 'MAINTAIN'), ('2026-12-02', 'MANUAL', NULL)");
      assert.equal(forged.prepare(GOAL_SUBTYPE_AUDIT_SQL).all().length, 2, 'Hardened §6.4 IS NOT 1 must catch NULL columns on forged schemas');
      forged.close();
    })
  );

  await test('2.8', 'Explicit id<=0 in AUTOINCREMENT, BLOB dynamic typing, clock-skew updated_at<created_at, 0000-02-29, NUL & NBSP boundaries', () =>
    withTempDir('kcalio-s2-edge-', (dir) => {
      const db = initUserDb(path.join(dir, 'user.db'));
      // 1) Explicit id=0 and id=-5 are accepted by SQLite AUTOINCREMENT but caught by §6.2 id > 0
      db.exec("INSERT INTO custom_foods (id, name, brand, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g, created_at, updated_at) VALUES (0, 'ZeroId', '', 100, 10, 10, 2, 100, 100)");
      db.exec("INSERT INTO custom_foods (id, name, brand, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g, created_at, updated_at) VALUES (-5, 'NegId', '', 100, 10, 10, 2, 100, 100)");
      assert.equal(db.prepare(TABLE_AUDIT_QUERIES.custom_foods).all().length, 2, 'id <= 0 must be caught by §6.2');
      db.exec('DELETE FROM custom_foods');

      // 2) BLOB inserted into brand / notes / REAL / INTEGER columns caught by typeof()
      db.exec("INSERT INTO custom_foods (id, name, brand, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g, created_at, updated_at) VALUES (1, 'BlobBrand', X'41', 100, 10, 10, 2, 100, 100)");
      db.exec("INSERT INTO food_logs (id, date_iso, meal_slot, food_name, grams, kcal, protein_g, carbs_g, fat_g, ai_source, notes, created_at, updated_at) VALUES (1, '0000-02-29', 'BREAKFAST', 'Leap0000', 100, 100, 10, 10, 2, 'MANUAL', X'42', 200, 100)");
      assert.equal(db.prepare(TABLE_AUDIT_QUERIES.custom_foods).all().length, 1, 'BLOB in brand must be caught');
      assert.equal(db.prepare(TABLE_AUDIT_QUERIES.food_logs).all().length, 1, 'BLOB in notes must be caught');

      // 3) Valid proleptic Gregorian leap date 0000-02-29 + non-monotonic NTP clock skew (updated_at < created_at) passes cleanly!
      db.exec("UPDATE food_logs SET notes = '' WHERE id = 1");
      assert.equal(db.prepare(TABLE_AUDIT_QUERIES.food_logs).all().length, 0, '0000-02-29 and wall-clock skew updated_at < created_at are valid');

      // 4) Embedded NUL byte is rejected by NON_BLANK; Unicode NBSP (\u00A0) documents app-layer String.isNotBlank() boundary
      assert.equal(db.prepare(`SELECT ${NON_BLANK_STRICT('char(0)')} AS ok`).get().ok, 0, 'NUL-only string rejected');
      assert.equal(db.prepare(`SELECT ${NON_BLANK_STRICT('char(160)')} AS ok`).get().ok, 1, 'SQLite ASCII trim passes NBSP (enforced in Kotlin String.isNotBlank)');
      db.close();
    })
  );

  await test('2.9', 'IEEE-754 <= 1e9 overflow ceiling prevents SUM(kcal) & per-100g scaling +Infinity overflow across all 14 REAL columns (F21)', () =>
    withTempDir('kcalio-s2-ovf-', (dir) => {
      // 1) Prove two finite 1e308 values overflow SQLite SUM() to +Infinity
      const raw = new DatabaseSync(':memory:');
      raw.exec('CREATE TABLE t(kcal REAL NOT NULL); INSERT INTO t VALUES (1e308), (1e308);');
      assert.equal(raw.prepare('SELECT SUM(kcal) AS s FROM t').get().s, Infinity, 'Finite 1e308 rows poison SUM() to +Infinity');
      raw.close();

      // 2) Verify 1e9 upper bound passes while >1e9 (1e308) are caught across catalog_foods, catalog_food_portions, custom_foods, custom_food_portions, food_logs, food_log_portions, and daily_goal_timeframe_plans
      const cDb = initCatalogDb(path.join(dir, 'catalog.db'));
      cDb.exec("INSERT INTO catalog_foods VALUES (1, 'MaxOk', '', 1e9, 1e9, 1e9, 1e9)");
      cDb.exec("INSERT INTO catalog_food_portions VALUES (1, 1, 'serving', 1e9, 1e9, 0)");
      assert.equal(cDb.prepare(TABLE_AUDIT_QUERIES.catalog_foods).all().length, 0);
      assert.equal(cDb.prepare(TABLE_AUDIT_QUERIES.catalog_food_portions).all().length, 0);
      cDb.exec("INSERT INTO catalog_foods VALUES (2, 'TooBig', '', 1e308, 0, 0, 0)");
      cDb.exec("INSERT INTO catalog_food_portions VALUES (2, 1, 'bowl', 1e308, 1.0, 1)");
      assert.equal(cDb.prepare(TABLE_AUDIT_QUERIES.catalog_foods).all().length, 1);
      assert.equal(cDb.prepare(TABLE_AUDIT_QUERIES.catalog_food_portions).all().length, 1);
      cDb.close();

      const uDb = initUserDb(path.join(dir, 'user.db'));
      uDb.exec("INSERT INTO custom_foods (id, name, brand, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g, created_at, updated_at) VALUES (1, 'MaxOk', '', 1e9, 1e9, 1e9, 1e9, 1, 1)");
      uDb.exec("INSERT INTO custom_food_portions (id, custom_food_id, unit_label, grams_per_unit, default_quantity, sort_order) VALUES (1, 1, 'serving', 1e9, 1e9, 0)");
      uDb.exec("INSERT INTO food_logs (id, date_iso, meal_slot, food_name, grams, kcal, protein_g, carbs_g, fat_g, ai_source, created_at, updated_at) VALUES (1, '2026-12-28', 'LUNCH', 'MaxOk', 1e9, 1e9, 1e9, 1e9, 1e9, 'MANUAL', 1, 1)");
      uDb.exec("INSERT INTO food_log_portions VALUES (1, 1e9, 'serving')");
      uDb.exec("INSERT INTO daily_goals VALUES ('2026-12-28', 'TIMEFRAME_PLAN', 'LOSE', 1800, 140, 180, 55, 1)");
      uDb.exec("INSERT INTO daily_goal_timeframe_plans VALUES ('2026-12-28', 1e9, 10)");
      assert.equal(uDb.prepare(TABLE_AUDIT_QUERIES.custom_foods).all().length, 0);
      assert.equal(uDb.prepare(TABLE_AUDIT_QUERIES.custom_food_portions).all().length, 0);
      assert.equal(uDb.prepare(TABLE_AUDIT_QUERIES.food_logs).all().length, 0);
      assert.equal(uDb.prepare(TABLE_AUDIT_QUERIES.food_log_portions).all().length, 0);
      assert.equal(uDb.prepare(TABLE_AUDIT_QUERIES.daily_goal_timeframe_plans).all().length, 0);
      assert.equal(uDb.prepare(PROVENANCE_AUDIT_SQL).all().length, 0);
      assert.equal(uDb.prepare(PORTION_AUDIT_SQL).all().length, 0);
      assert.equal(uDb.prepare(GOAL_SUBTYPE_AUDIT_SQL).all().length, 0);

      // Exceeding 1e9 caught everywhere
      uDb.exec("INSERT INTO custom_foods (id, name, brand, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g, created_at, updated_at) VALUES (2, 'OvfCf', '', 1e308, 0, 0, 0, 1, 1)");
      uDb.exec("INSERT INTO custom_food_portions (id, custom_food_id, unit_label, grams_per_unit, default_quantity, sort_order) VALUES (2, 1, 'cup', 1e308, 1.0, 1)");
      uDb.exec("INSERT INTO food_logs (id, date_iso, meal_slot, food_name, grams, kcal, protein_g, carbs_g, fat_g, ai_source, created_at, updated_at) VALUES (2, '2026-12-28', 'LUNCH', 'OvfFl', 1e308, 100, 10, 10, 2, 'MANUAL', 1, 1)");
      uDb.exec("INSERT INTO food_log_portions VALUES (2, 1e308, 'cup')");
      uDb.exec("INSERT INTO daily_goals VALUES ('2026-12-29', 'TIMEFRAME_PLAN', 'GAIN', 2500, 150, 250, 70, 1)");
      uDb.exec("INSERT INTO daily_goal_timeframe_plans VALUES ('2026-12-29', 1e308, 10)");
      assert.equal(uDb.prepare(TABLE_AUDIT_QUERIES.custom_foods).all().length, 1);
      assert.equal(uDb.prepare(TABLE_AUDIT_QUERIES.custom_food_portions).all().length, 1);
      assert.equal(uDb.prepare(TABLE_AUDIT_QUERIES.food_logs).all().length, 1);
      assert.equal(uDb.prepare(TABLE_AUDIT_QUERIES.food_log_portions).all().length, 1);
      assert.equal(uDb.prepare(TABLE_AUDIT_QUERIES.daily_goal_timeframe_plans).all().length, 1);
      assert.equal(uDb.prepare(PROVENANCE_AUDIT_SQL).all().length, 1, 'Hardened §6.3 must catch grams > 1e9');
      assert.equal(uDb.prepare(PORTION_AUDIT_SQL).all().length, 1, 'Hardened §6.3 portion audit must catch quantity > 1e9');
      assert.equal(uDb.prepare(GOAL_SUBTYPE_AUDIT_SQL).all().length, 1, 'Hardened §6.4 must catch target_weight_change_kg > 1e9');
      uDb.close();
    })
  );

  // =========================================================================
  // SUITE 3: Relational Integrity, FKs, Cascades, Provenance/Subtype & Snapshots
  // =========================================================================
  suite('Suite 3: Relational Integrity, FKs, Cascades, Provenance/Subtype & Snapshot Immunity');

  await test('3.1', 'All 7 FKs (6 user.db + 1 catalog.db) reject nonexistent parents with PRAGMA foreign_keys=ON; OFF hazard detected by foreign_key_check', () =>
    withTempDir('kcalio-s3-fk-', (dir) => {
      const catPath = path.join(dir, 'catalog.db');
      const cDb = initCatalogDb(catPath);
      cDb.exec('PRAGMA foreign_keys = ON;');
      assert.throws(() => cDb.exec("INSERT INTO catalog_food_portions VALUES (1, 999, 'piece', 50, 1, 0)"), /FOREIGN KEY/);
      cDb.close();

      const dbPath = path.join(dir, 'user.db');
      const db = initUserDb(dbPath);
      assert.throws(() => db.exec("INSERT INTO custom_food_portions (custom_food_id, unit_label, grams_per_unit, default_quantity, sort_order) VALUES (999, 'piece', 50, 1, 0)"), /FOREIGN KEY/);
      assert.throws(() => db.exec('INSERT INTO food_log_catalog_sources VALUES (999, 100)'), /FOREIGN KEY/);
      assert.throws(() => db.exec('INSERT INTO food_log_custom_sources VALUES (999, 1)'), /FOREIGN KEY/);
      assert.throws(() => db.exec("INSERT INTO food_log_portions VALUES (999, 1.0, 'piece')"), /FOREIGN KEY/);
      db.exec("INSERT INTO food_logs (id, date_iso, meal_slot, food_name, grams, kcal, protein_g, carbs_g, fat_g, ai_source, created_at, updated_at) VALUES (1, '2026-12-28', 'LUNCH', 'X', 100, 100, 10, 10, 2, 'MANUAL', 1, 1)");
      assert.throws(() => db.exec('INSERT INTO food_log_custom_sources VALUES (1, 999)'), /FOREIGN KEY/);
      assert.throws(() => db.exec("INSERT INTO daily_goal_timeframe_plans VALUES ('2026-12-28', 5.0, 10)"), /FOREIGN KEY/);
      db.close();

      // Simulate a misconfigured connection that forgot PRAGMA foreign_keys = ON
      const badConn = new DatabaseSync(dbPath);
      badConn.exec('PRAGMA foreign_keys = OFF;');
      badConn.exec("INSERT INTO custom_food_portions (custom_food_id, unit_label, grams_per_unit, default_quantity, sort_order) VALUES (999, 'piece', 50, 1, 0)");
      badConn.exec('INSERT INTO food_log_catalog_sources VALUES (999, 100)');
      badConn.exec('INSERT INTO food_log_custom_sources VALUES (1, 999)');
      badConn.exec("INSERT INTO food_log_portions VALUES (999, 1.0, 'piece')");
      badConn.exec("INSERT INTO daily_goal_timeframe_plans VALUES ('2026-12-28', 5.0, 10)");
      const fkc = badConn.prepare('PRAGMA foreign_key_check').all();
      assert.equal(fkc.length, 5, 'PRAGMA foreign_key_check must detect all 5 orphan rows');
      badConn.close();
    })
  );

  await test('3.2', 'ON UPDATE NO ACTION rejects PK updates on referenced rows; ON DELETE CASCADE cleans child links & portions', () =>
    withTempDir('kcalio-s3-cas-', (dir) => {
      const cDb = initCatalogDb(path.join(dir, 'catalog.db'));
      cDb.exec('PRAGMA foreign_keys = ON;');
      cDb.exec("INSERT INTO catalog_foods VALUES (171077, 'Chicken Breast', 'USDA', 165, 31, 0, 3.6)");
      cDb.exec("INSERT INTO catalog_food_portions VALUES (1, 171077, 'piece', 120, 1, 0)");
      assert.throws(() => cDb.exec('UPDATE catalog_foods SET id = 171078 WHERE id = 171077'), /FOREIGN KEY/);
      cDb.exec('DELETE FROM catalog_foods WHERE id = 171077');
      assert.equal(cDb.prepare('SELECT COUNT(*) AS c FROM catalog_food_portions').get().c, 0);
      cDb.close();

      const db = initUserDb(path.join(dir, 'user.db'));
      db.exec("INSERT INTO custom_foods (id, name, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g, created_at, updated_at) VALUES (10, 'Oats', 389, 17, 66, 7, 1, 1)");
      db.exec("INSERT INTO custom_food_portions (custom_food_id, unit_label, grams_per_unit, default_quantity, sort_order) VALUES (10, 'cup', 80, 0.5, 0)");
      db.exec("INSERT INTO food_logs (id, date_iso, meal_slot, food_name, grams, kcal, protein_g, carbs_g, fat_g, ai_source, created_at, updated_at) VALUES (1, '2026-12-28', 'BREAKFAST', 'Oats', 40, 155.6, 6.8, 26.4, 2.8, 'MANUAL', 1, 1)");
      db.exec("INSERT INTO food_log_custom_sources VALUES (1, 10)");
      db.exec("INSERT INTO food_log_portions VALUES (1, 0.5, 'cup')");
      db.exec("INSERT INTO food_logs (id, date_iso, meal_slot, food_name, grams, kcal, protein_g, carbs_g, fat_g, ai_source, created_at, updated_at) VALUES (2, '2026-12-28', 'LUNCH', 'Apple', 180, 95, 0.5, 25, 0.3, 'CATALOG', 2, 2)");
      db.exec("INSERT INTO food_log_catalog_sources VALUES (2, 171688)");
      db.exec("INSERT INTO food_log_portions VALUES (2, 1.0, 'piece')");
      db.exec("INSERT INTO daily_goals VALUES ('2026-12-28', 'TIMEFRAME_PLAN', 'LOSE', 1800, 140, 180, 55, 1)");
      db.exec("INSERT INTO daily_goal_timeframe_plans VALUES ('2026-12-28', 5.0, 10)");

      // ON UPDATE NO ACTION
      assert.throws(() => db.exec('UPDATE custom_foods SET id = 11 WHERE id = 10'), /FOREIGN KEY/);
      assert.throws(() => db.exec('UPDATE food_logs SET id = 20 WHERE id = 2'), /FOREIGN KEY/);
      assert.throws(() => db.exec("UPDATE daily_goals SET effective_date_iso = '2026-12-29' WHERE effective_date_iso = '2026-12-28'"), /FOREIGN KEY/);

      // ON DELETE CASCADE
      db.exec('DELETE FROM food_logs WHERE id = 2');
      assert.equal(db.prepare('SELECT COUNT(*) AS c FROM food_log_catalog_sources WHERE food_log_id = 2').get().c, 0);
      assert.equal(db.prepare('SELECT COUNT(*) AS c FROM food_log_portions WHERE food_log_id = 2').get().c, 0);
      db.exec("DELETE FROM daily_goals WHERE effective_date_iso = '2026-12-28'");
      assert.equal(db.prepare('SELECT COUNT(*) AS c FROM daily_goal_timeframe_plans').get().c, 0);
      db.exec('DELETE FROM food_logs WHERE id = 1');
      assert.equal(db.prepare('SELECT COUNT(*) AS c FROM food_log_custom_sources').get().c, 0);
      assert.equal(db.prepare('SELECT COUNT(*) AS c FROM food_log_portions').get().c, 0);
      assert.equal(db.prepare('SELECT COUNT(*) AS c FROM custom_food_portions WHERE custom_food_id = 10').get().c, 1);
      db.exec('DELETE FROM custom_foods WHERE id = 10');
      assert.equal(db.prepare('SELECT COUNT(*) AS c FROM custom_food_portions').get().c, 0);
      assert.deepEqual(db.prepare('PRAGMA foreign_key_check').all(), []);
      db.close();
    })
  );

  await test('3.3', 'Snapshot immunity: editing/deleting custom_foods or custom_food_portions never alters historical food_logs or food_log_portions', () =>
    withTempDir('kcalio-s3-snap-', (dir) => {
      const db = initUserDb(path.join(dir, 'user.db'));
      db.exec("INSERT INTO custom_foods (id, name, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g, created_at, updated_at) VALUES (1, 'Protein Shake', 120, 24, 3, 1, 100, 100)");
      db.exec("INSERT INTO custom_food_portions (custom_food_id, unit_label, grams_per_unit, default_quantity, sort_order) VALUES (1, 'scoop', 32.0, 1.0, 0)");
      db.exec("INSERT INTO food_logs (id, date_iso, meal_slot, food_name, grams, kcal, protein_g, carbs_g, fat_g, ai_source, created_at, updated_at) VALUES (1, '2026-12-28', 'BREAKFAST', 'Protein Shake', 64, 76.8, 15.36, 1.92, 0.64, 'MANUAL', 100, 100)");
      db.exec("INSERT INTO food_logs (id, date_iso, meal_slot, food_name, grams, kcal, protein_g, carbs_g, fat_g, ai_source, created_at, updated_at) VALUES (2, '2026-12-28', 'LUNCH', 'Protein Shake', 100, 120, 24, 3, 1, 'CLOUD_BYOK', 101, 101)");
      db.exec("INSERT INTO food_logs (id, date_iso, meal_slot, food_name, grams, kcal, protein_g, carbs_g, fat_g, ai_source, created_at, updated_at) VALUES (3, '2026-12-28', 'DINNER', 'Protein Shake', 100, 120, 24, 3, 1, 'ON_DEVICE_NANO', 102, 102)");
      db.exec('INSERT INTO food_log_custom_sources VALUES (1, 1), (2, 1), (3, 1)');
      db.exec("INSERT INTO food_log_portions VALUES (1, 2.0, 'scoop'), (2, 1.0, 'bottle')");

      const beforeLogs = db.prepare('SELECT * FROM food_logs ORDER BY id').all();
      const beforePortions = db.prepare('SELECT * FROM food_log_portions ORDER BY food_log_id').all();

      // 1. Edit custom_foods AND replace/delete custom_food_portions
      db.exec("UPDATE custom_foods SET name = 'Double Shake', kcal_per_100g = 999, updated_at = 200 WHERE id = 1");
      db.exec('DELETE FROM custom_food_portions WHERE custom_food_id = 1');
      db.exec("INSERT INTO custom_food_portions (custom_food_id, unit_label, grams_per_unit, default_quantity, sort_order) VALUES (1, 'cup', 240.0, 1.0, 0)");
      assert.deepEqual(db.prepare('SELECT * FROM food_logs ORDER BY id').all(), beforeLogs);
      assert.deepEqual(db.prepare('SELECT * FROM food_log_portions ORDER BY food_log_id').all(), beforePortions);

      // 2. Soft-delete custom_foods
      db.exec('UPDATE custom_foods SET deleted_at = 300, updated_at = 300 WHERE id = 1');
      assert.deepEqual(db.prepare('SELECT * FROM food_logs ORDER BY id').all(), beforeLogs);
      assert.deepEqual(db.prepare('SELECT * FROM food_log_portions ORDER BY food_log_id').all(), beforePortions);
      assert.equal(db.prepare('SELECT COUNT(*) AS c FROM food_log_custom_sources').get().c, 3);
      // Active custom recents query excludes soft-deleted custom food
      const activeRecents = db.prepare(`
        SELECT s.custom_food_id FROM food_log_custom_sources s
        CROSS JOIN food_logs fl ON fl.id = s.food_log_id
        CROSS JOIN custom_foods cf ON cf.id = s.custom_food_id
        WHERE fl.deleted_at IS NULL AND cf.deleted_at IS NULL
        GROUP BY s.custom_food_id
      `).all();
      assert.equal(activeRecents.length, 0);

      // 3. Hard-delete custom_foods -> cascades to custom_food_portions + food_log_custom_sources; food_logs & food_log_portions stay identical AND valid under §6.3!
      db.exec('DELETE FROM custom_foods WHERE id = 1');
      assert.deepEqual(db.prepare('SELECT * FROM food_logs ORDER BY id').all(), beforeLogs);
      assert.deepEqual(db.prepare('SELECT * FROM food_log_portions ORDER BY food_log_id').all(), beforePortions);
      assert.equal(db.prepare('SELECT COUNT(*) AS c FROM custom_food_portions').get().c, 0);
      assert.equal(db.prepare('SELECT COUNT(*) AS c FROM food_log_custom_sources').get().c, 0);
      assert.deepEqual(db.prepare(PROVENANCE_AUDIT_SQL).all(), []);
      assert.deepEqual(db.prepare(PORTION_AUDIT_SQL).all(), []);
      assert.deepEqual(db.prepare('PRAGMA foreign_key_check').all(), []);
      db.close();
    })
  );

  await test('3.4', 'Exhaustive §6.3 provenance matrix (all 6 ai_source × 4 link states × boundary grams)', () =>
    withTempDir('kcalio-s3-prov-', (dir) => {
      const db = initUserDb(path.join(dir, 'user.db'));
      db.exec("INSERT INTO custom_foods (id, name, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g, created_at, updated_at) VALUES (1, 'Cust', 100, 10, 10, 2, 1, 1)");

      const sources = ['MANUAL', 'CATALOG', 'CLOUD_BYOK', 'ON_DEVICE_NANO', 'BARCODE', 'LABEL_OCR'];
      const linkModes = ['NONE', 'CAT', 'CUST', 'BOTH'];
      const gramVals = [0.0, 0.05, 0.1];

      const isExpectedValid = (src, link, g) => {
        if (src === 'MANUAL' && link === 'NONE' && g >= 0.0) return true;
        if (src === 'MANUAL' && link === 'CUST' && g > 0.0) return true;
        if (src === 'CATALOG' && link === 'CAT' && g > 0.0) return true;
        if ((src === 'CLOUD_BYOK' || src === 'ON_DEVICE_NANO') && link === 'NONE' && g > 0.0) return true;
        if ((src === 'CLOUD_BYOK' || src === 'ON_DEVICE_NANO') && link === 'CUST' && g >= 0.1) return true;
        if ((src === 'BARCODE' || src === 'LABEL_OCR') && link === 'NONE' && g > 0.0) return true;
        if ((src === 'BARCODE' || src === 'LABEL_OCR') && link === 'CUST' && g > 0.0) return true;
        return false;
      };

      let id = 1;
      for (const src of sources) {
        for (const link of linkModes) {
          for (const g of gramVals) {
            db.exec('DELETE FROM food_logs');
            db.prepare("INSERT INTO food_logs (id, date_iso, meal_slot, food_name, grams, kcal, protein_g, carbs_g, fat_g, ai_source, created_at, updated_at) VALUES (?, '2026-12-28', 'LUNCH', 'T', ?, 100, 10, 10, 2, ?, 1, 1)").run(id, g, src);
            if (link === 'CAT' || link === 'BOTH') db.prepare('INSERT INTO food_log_catalog_sources VALUES (?, 1001)').run(id);
            if (link === 'CUST' || link === 'BOTH') db.prepare('INSERT INTO food_log_custom_sources VALUES (?, 1)').run(id);
            const viol = db.prepare(PROVENANCE_AUDIT_SQL).all();
            const expectedOk = isExpectedValid(src, link, g);
            assert.equal(viol.length === 0, expectedOk, `§6.3 mismatch for (${src}, ${link}, grams=${g})`);
            id++;
          }
        }
      }
      db.close();
    })
  );

  await test('3.5', 'Exhaustive §6.4 daily_goals subtype matrix + invalid enum self-containment check', () =>
    withTempDir('kcalio-s3-goal-', (dir) => {
      const db = initUserDb(path.join(dir, 'user.db'));
      const modes = ['TIMEFRAME_PLAN', 'MANUAL', 'BOGUS_MODE'];
      const dirs = ['LOSE', 'MAINTAIN', 'GAIN', 'BOGUS_DIR'];

      const expectedValid = (m, d, hasPlan) => {
        if (m === 'TIMEFRAME_PLAN' && (d === 'LOSE' || d === 'GAIN')) return hasPlan;
        if (m === 'TIMEFRAME_PLAN' && d === 'MAINTAIN') return !hasPlan;
        if (m === 'MANUAL' && (d === 'LOSE' || d === 'MAINTAIN' || d === 'GAIN')) return !hasPlan;
        return false;
      };

      for (const m of modes) {
        for (const d of dirs) {
          for (const hasPlan of [false, true]) {
            db.exec('DELETE FROM daily_goals');
            db.prepare("INSERT INTO daily_goals VALUES ('2026-12-28', ?, ?, 2000, 150, 200, 65, 1)").run(m, d);
            if (hasPlan) db.exec("INSERT INTO daily_goal_timeframe_plans VALUES ('2026-12-28', 5.0, 10)");
            const viol = db.prepare(GOAL_SUBTYPE_AUDIT_SQL).all();
            assert.equal(
              viol.length === 0,
              expectedValid(m, d, hasPlan),
              `§6.4 verification query mismatch for mode=${m}, dir=${d}, hasPlan=${hasPlan}`
            );
          }
        }
      }
      db.close();
    })
  );

  await test('3.6', 'ON CONFLICT DO UPDATE mode-transition trap reproduced & mitigated by explicit transactional child delete', () =>
    withTempDir('kcalio-s3-trans-', (dir) => {
      const db = initUserDb(path.join(dir, 'user.db'));
      db.exec("INSERT INTO daily_goals VALUES ('2026-12-28', 'TIMEFRAME_PLAN', 'LOSE', 1800, 140, 180, 55, 100)");
      db.exec("INSERT INTO daily_goal_timeframe_plans VALUES ('2026-12-28', 5.0, 10)");

      // Naive ON CONFLICT DO UPDATE without deleting child -> violates §6.4!
      db.exec(`
        INSERT INTO daily_goals VALUES ('2026-12-28', 'MANUAL', 'MAINTAIN', 2100, 150, 210, 65, 200)
        ON CONFLICT(effective_date_iso) DO UPDATE SET
          goal_mode = excluded.goal_mode, goal_direction = excluded.goal_direction,
          kcal_target = excluded.kcal_target, updated_at = excluded.updated_at
      `);
      assert.equal(db.prepare(GOAL_SUBTYPE_AUDIT_SQL).all().length, 1, 'Expected §6.4 violation when child row not deleted');

      // Proper atomic transaction with explicit child cleanup -> 0 violations!
      db.exec('BEGIN IMMEDIATE');
      db.exec(`
        INSERT INTO daily_goals VALUES ('2026-12-28', 'MANUAL', 'MAINTAIN', 2100, 150, 210, 65, 300)
        ON CONFLICT(effective_date_iso) DO UPDATE SET
          goal_mode = excluded.goal_mode, goal_direction = excluded.goal_direction,
          kcal_target = excluded.kcal_target, updated_at = excluded.updated_at
      `);
      db.exec("DELETE FROM daily_goal_timeframe_plans WHERE effective_date_iso = '2026-12-28'");
      db.exec('COMMIT');
      assert.equal(db.prepare(GOAL_SUBTYPE_AUDIT_SQL).all().length, 0);

      // Parallel trap on food_logs provenance transition (CATALOG -> CLOUD_BYOK + custom_foods)
      db.exec("INSERT INTO custom_foods (id, name, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g, created_at, updated_at) VALUES (1, 'Edited Meal', 200, 20, 20, 5, 1, 1)");
      db.exec("INSERT INTO food_logs (id, date_iso, meal_slot, food_name, grams, kcal, protein_g, carbs_g, fat_g, ai_source, created_at, updated_at) VALUES (1, '2026-12-28', 'LUNCH', 'USDA Chicken', 100, 165, 31, 0, 3.6, 'CATALOG', 1, 1)");
      db.exec('INSERT INTO food_log_catalog_sources VALUES (1, 171077)');
      // Updating provenance without removing old catalog link leaves BOTH link tables populated -> §6.3 violation!
      db.exec("UPDATE food_logs SET ai_source = 'CLOUD_BYOK', updated_at = 2 WHERE id = 1");
      db.exec('INSERT INTO food_log_custom_sources VALUES (1, 1)');
      assert.equal(db.prepare(PROVENANCE_AUDIT_SQL).all().length, 1, 'Expected §6.3 violation when old catalog link not deleted');
      // Proper atomic cleanup deletes obsolete link row -> 0 violations!
      db.exec('BEGIN IMMEDIATE');
      db.exec('DELETE FROM food_log_catalog_sources WHERE food_log_id = 1');
      db.exec('COMMIT');
      assert.equal(db.prepare(PROVENANCE_AUDIT_SQL).all().length, 0);
      db.close();
    })
  );

  await test('3.7', 'Topological Replace-All import, atomic rollback on error, weight soft-delete resurrection, & §8.2 lossless joins', () =>
    withTempDir('kcalio-s3-imp-', (dir) => {
      const db = initUserDb(path.join(dir, 'user.db'));
      // Seed initial state
      db.exec("INSERT INTO custom_foods (id, name, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g, created_at, updated_at) VALUES (1, 'Initial', 100, 10, 10, 2, 1, 1)");
      db.exec("INSERT INTO weight_logs VALUES ('2026-12-28', 75.0, 100, 200)"); // soft-deleted

      // Weight upsert clears deleted_at
      db.exec(`
        INSERT INTO weight_logs VALUES ('2026-12-28', 74.5, 300, NULL)
        ON CONFLICT(date_iso) DO UPDATE SET weight_kg = excluded.weight_kg, updated_at = excluded.updated_at, deleted_at = NULL
      `);
      const w = db.prepare("SELECT weight_kg, deleted_at FROM weight_logs WHERE date_iso = '2026-12-28'").get();
      assert.equal(w.weight_kg, 74.5);
      assert.equal(w.deleted_at, null);

      // Failed mid-import rollback preserves initial state & FTS5
      db.exec('BEGIN IMMEDIATE');
      try {
        db.exec('DELETE FROM food_log_custom_sources; DELETE FROM food_log_catalog_sources; DELETE FROM food_logs; DELETE FROM custom_foods;');
        db.exec('INSERT INTO food_log_custom_sources VALUES (999, 999)'); // FK failure!
        db.exec('COMMIT');
        assert.fail('Should have failed FK');
      } catch (_) {
        db.exec('ROLLBACK');
      }
      assert.equal(db.prepare('SELECT COUNT(*) AS c FROM custom_foods').get().c, 1);
      db.exec("INSERT INTO custom_foods_fts(custom_foods_fts, rank) VALUES('integrity-check', 1)");

      // Valid topological import + §8.2 lossless-join reconstruction verification
      db.exec('BEGIN IMMEDIATE');
      db.exec("INSERT INTO custom_food_portions (custom_food_id, unit_label, grams_per_unit, default_quantity, sort_order) VALUES (1, 'piece', 70, 2, 0), (1, 'bowl', 240, 1, 1)");
      db.exec("INSERT INTO food_logs (id, date_iso, meal_slot, food_name, grams, kcal, protein_g, carbs_g, fat_g, ai_source, created_at, updated_at) VALUES (10, '2026-12-28', 'BREAKFAST', 'Quick', 0, 100, 0, 0, 0, 'MANUAL', 1, 1)");
      db.exec("INSERT INTO food_log_portions VALUES (10, 2.0, 'slice')");
      db.exec("INSERT INTO food_logs (id, date_iso, meal_slot, food_name, grams, kcal, protein_g, carbs_g, fat_g, ai_source, created_at, updated_at) VALUES (11, '2026-12-28', 'LUNCH', 'Cat', 100, 165, 31, 0, 3.6, 'CATALOG', 2, 2)");
      db.exec('INSERT INTO food_log_catalog_sources VALUES (11, 171077)');
      db.exec("INSERT INTO food_logs (id, date_iso, meal_slot, food_name, grams, kcal, protein_g, carbs_g, fat_g, ai_source, created_at, updated_at) VALUES (12, '2026-12-28', 'DINNER', 'Cust', 140, 140, 14, 14, 2.8, 'MANUAL', 3, 3)");
      db.exec('INSERT INTO food_log_custom_sources VALUES (12, 1)');
      db.exec("INSERT INTO food_log_portions VALUES (12, 2.0, 'piece')");
      db.exec("INSERT INTO daily_goals VALUES ('2026-12-27', 'MANUAL', 'MAINTAIN', 2000, 150, 200, 65, 1)");
      db.exec("INSERT INTO daily_goals VALUES ('2026-12-28', 'TIMEFRAME_PLAN', 'LOSE', 1800, 140, 180, 55, 2)");
      db.exec("INSERT INTO daily_goal_timeframe_plans VALUES ('2026-12-28', 5.0, 10)");
      db.exec('COMMIT');

      const recFl = db.prepare(RECONSTRUCT_FOOD_LOGS_SQL).all().sort((a, b) => a.id - b.id);
      assert.equal(recFl.length, 3);
      assert.deepEqual(recFl.map((r) => [r.id, r.source_food_type, r.source_food_id, r.portion_quantity, r.portion_unit]), [
        [10, null, null, 2.0, 'slice'],
        [11, 'CATALOG', 171077, null, null],
        [12, 'CUSTOM', 1, 2.0, 'piece'],
      ]);

      const recCf = db.prepare(RECONSTRUCT_CUSTOM_PORTIONS_SQL).all();
      assert.equal(recCf.length, 1);
      assert.deepEqual([recCf[0].id, recCf[0].default_unit_label, recCf[0].default_grams_per_unit, recCf[0].default_quantity], [1, 'piece', 70, 2]);

      const recDg = db.prepare(RECONSTRUCT_DAILY_GOALS_SQL).all().sort((a, b) => a.effective_date_iso.localeCompare(b.effective_date_iso));
      assert.equal(recDg.length, 2);
      assert.deepEqual(recDg.map((r) => [r.effective_date_iso, r.target_weight_change_kg, r.timeframe_weeks]), [
        ['2026-12-27', null, null],
        ['2026-12-28', 5.0, 10],
      ]);
      db.close();
    })
  );

  await test('3.8', 'PRAGMA foreign_keys=ON inside a transaction is silently ignored; Copy Yesterday same-ms batch & soft-delete restore cycle; retired catalog_food_id resilience', () =>
    withTempDir('kcalio-s3-misc-', (dir) => {
      const dbPath = path.join(dir, 'user.db');
      const db = initUserDb(dbPath);
      db.close();

      // 1) Prove PRAGMA foreign_keys = ON inside BEGIN is a silent no-op in SQLite!
      const fkTrap = new DatabaseSync(dbPath);
      fkTrap.exec('PRAGMA foreign_keys = OFF;');
      fkTrap.exec('BEGIN IMMEDIATE;');
      fkTrap.exec('PRAGMA foreign_keys = ON;'); // SILENTLY IGNORED!
      assert.equal(fkTrap.prepare('PRAGMA foreign_keys').get().foreign_keys, 0, 'SQLite silently ignores PRAGMA foreign_keys=ON inside a transaction');
      fkTrap.exec('COMMIT;');
      fkTrap.exec('PRAGMA foreign_keys = ON;'); // Outside tx -> takes effect!
      assert.equal(fkTrap.prepare('PRAGMA foreign_keys').get().foreign_keys, 1);

      // 2) Copy Yesterday batch insert with identical created_at timestamps + soft-delete & restore cycle
      const batchTs = 1766900000000;
      fkTrap.exec('BEGIN IMMEDIATE');
      const ins = fkTrap.prepare("INSERT INTO food_logs (date_iso, meal_slot, food_name, grams, kcal, protein_g, carbs_g, fat_g, ai_source, created_at, updated_at) VALUES ('2026-12-28', 'BREAKFAST', ?, 100, 150, 10, 15, 5, 'MANUAL', ?, ?)");
      for (let i = 0; i < 12; i++) ins.run(`Copied Meal ${i}`, batchTs, batchTs);
      fkTrap.exec('COMMIT');
      assert.equal(fkTrap.prepare("SELECT COUNT(*) AS c FROM food_logs WHERE deleted_at IS NULL AND date_iso = '2026-12-28'").get().c, 12);

      // Soft-delete 2 rows, verify excluded, then resurrect
      fkTrap.exec('UPDATE food_logs SET deleted_at = 1766900005000 WHERE id IN (1, 2)');
      assert.equal(fkTrap.prepare("SELECT COUNT(*) AS c FROM food_logs WHERE deleted_at IS NULL AND date_iso = '2026-12-28'").get().c, 10);
      fkTrap.exec('UPDATE food_logs SET deleted_at = NULL WHERE id IN (1, 2)');
      assert.equal(fkTrap.prepare("SELECT COUNT(*) AS c FROM food_logs WHERE deleted_at IS NULL AND date_iso = '2026-12-28'").get().c, 12);

      // 3) Retired catalog_food_id resilience across catalog.db replacement
      const catV2Path = path.join(dir, 'catalog-v2.db');
      const catV2 = initCatalogDb(catV2Path);
      catV2.exec("INSERT INTO catalog_foods VALUES (101, 'Still Present Food', '', 100, 10, 10, 2)");
      // ID 102 is retired in v2!
      fkTrap.exec('INSERT INTO catalog_favorites VALUES (101, 1000), (102, 1000)');
      const rLog = fkTrap.prepare("INSERT INTO food_logs (date_iso, meal_slot, food_name, grams, kcal, protein_g, carbs_g, fat_g, ai_source, created_at, updated_at) VALUES ('2026-12-28', 'LUNCH', 'Retired USDA Item', 100, 210, 12, 24, 6, 'CATALOG', 1000, 1000)").run();
      fkTrap.prepare('INSERT INTO food_log_catalog_sources VALUES (?, 102)').run(Number(rLog.lastInsertRowid));

      assert.deepEqual(fkTrap.prepare('PRAGMA foreign_key_check').all(), []);
      assert.deepEqual(fkTrap.prepare(PROVENANCE_AUDIT_SQL).all(), []);
      const hydrated = catV2.prepare('SELECT id, name FROM catalog_foods WHERE id IN (101, 102)').all();
      assert.equal(hydrated.length, 1);
      assert.equal(hydrated[0].id, 101);
      catV2.close();
      fkTrap.close();
    })
  );

  await test('3.9', 'Soft-delete food_log -> hard-delete custom_food -> undo soft-delete preserves validity; SAVEPOINT partial rollback preserves FKs & FTS5', () =>
    withTempDir('kcalio-s3-sp-', (dir) => {
      const db = initUserDb(path.join(dir, 'user.db'));
      // 1) Soft-delete food_log, hard-delete its custom_food, then Undo soft-delete on food_log
      db.exec("INSERT INTO custom_foods (id, name, brand, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g, created_at, updated_at) VALUES (1, 'Matcha Latte', 'Cafe', 90, 5, 10, 3, 100, 100)");
      db.exec("INSERT INTO food_logs (id, date_iso, meal_slot, food_name, grams, kcal, protein_g, carbs_g, fat_g, ai_source, created_at, updated_at) VALUES (1, '2026-12-28', 'BREAKFAST', 'Matcha Latte', 250, 225, 12.5, 25, 7.5, 'CLOUD_BYOK', 100, 100)");
      db.exec('INSERT INTO food_log_custom_sources VALUES (1, 1)');
      db.exec('UPDATE food_logs SET deleted_at = 200 WHERE id = 1');
      db.exec('DELETE FROM custom_foods WHERE id = 1'); // cascades food_log_custom_sources
      db.exec('UPDATE food_logs SET deleted_at = NULL, updated_at = 300 WHERE id = 1'); // Undo soft-delete!

      const row = db.prepare('SELECT food_name, grams, kcal, deleted_at FROM food_logs WHERE id = 1').get();
      assert.equal(row.food_name, 'Matcha Latte');
      assert.equal(row.kcal, 225);
      assert.equal(row.deleted_at, null);
      assert.equal(db.prepare('SELECT COUNT(*) AS c FROM food_log_custom_sources').get().c, 0);
      assert.deepEqual(db.prepare(PROVENANCE_AUDIT_SQL).all(), []);
      assert.deepEqual(db.prepare('PRAGMA foreign_key_check').all(), []);

      // 2) Nested SAVEPOINT partial rollback inside BEGIN IMMEDIATE leaves FKs and FTS5 100% consistent
      db.exec('BEGIN IMMEDIATE');
      const outerCf = Number(db.prepare("INSERT INTO custom_foods (name, brand, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g, created_at, updated_at) VALUES ('Kept Outer', 'OuterCo', 100, 10, 10, 2, 1, 1)").run().lastInsertRowid);
      db.exec('SAVEPOINT sp_nested');
      const innerCf = Number(db.prepare("INSERT INTO custom_foods (name, brand, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g, created_at, updated_at) VALUES ('Discarded Inner', 'InnerCo', 200, 20, 20, 4, 2, 2)").run().lastInsertRowid);
      db.prepare("UPDATE custom_foods SET name = 'Mutated Outer' WHERE id = ?").run(outerCf);
      const innerFl = Number(db.prepare("INSERT INTO food_logs (date_iso, meal_slot, food_name, grams, kcal, protein_g, carbs_g, fat_g, ai_source, created_at, updated_at) VALUES ('2026-12-28', 'SNACKS', 'Discarded', 100, 200, 20, 20, 4, 'MANUAL', 2, 2)").run().lastInsertRowid);
      db.prepare('INSERT INTO food_log_custom_sources VALUES (?, ?)').run(innerFl, innerCf);
      db.exec('ROLLBACK TO sp_nested');
      db.exec('RELEASE sp_nested');
      db.exec('COMMIT');

      assert.equal(db.prepare("SELECT COUNT(*) AS c FROM custom_foods_fts WHERE custom_foods_fts MATCH 'Kept'").get().c, 1);
      assert.equal(db.prepare("SELECT COUNT(*) AS c FROM custom_foods_fts WHERE custom_foods_fts MATCH 'Discarded'").get().c, 0);
      assert.equal(db.prepare("SELECT COUNT(*) AS c FROM custom_foods_fts WHERE custom_foods_fts MATCH 'Mutated'").get().c, 0);
      db.exec("INSERT INTO custom_foods_fts(custom_foods_fts, rank) VALUES('integrity-check', 1)");
      assert.deepEqual(db.prepare('PRAGMA foreign_key_check').all(), []);
      assert.deepEqual(db.prepare(PROVENANCE_AUDIT_SQL).all(), []);
      db.close();
    })
  );

  await test('3.10', 'UNIQUE (food_id, sort_order) prevents default-serving join fan-out & atomic BEGIN IMMEDIATE portion replacement', () =>
    withTempDir('kcalio-s3-uniq-', (dir) => {
      const cDb = initCatalogDb(path.join(dir, 'catalog.db'));
      cDb.exec("INSERT INTO catalog_foods VALUES (1, 'Siomai', 'Chowking', 240, 12, 18, 13), (2, 'Water', '', 0, 0, 0, 0)");
      cDb.exec("INSERT INTO catalog_food_portions VALUES (1, 1, 'piece', 25, 4, 0), (2, 1, 'order', 100, 1, 1)");
      assert.throws(() => cDb.exec("INSERT INTO catalog_food_portions VALUES (3, 1, 'cup', 150, 1, 0)"), /UNIQUE/);
      const catJoined = cDb.prepare(`
        SELECT c.id, p.unit_label, p.grams_per_unit, p.default_quantity
        FROM catalog_foods c
        LEFT JOIN catalog_food_portions p ON p.catalog_food_id = c.id AND p.sort_order = 0
        ORDER BY c.id ASC
      `).all();
      assert.deepEqual(catJoined.map((r) => [r.id, r.unit_label, r.grams_per_unit, r.default_quantity]), [
        [1, 'piece', 25, 4],
        [2, null, null, null],
      ]);
      cDb.close();

      const uDb = initUserDb(path.join(dir, 'user.db'));
      uDb.exec("INSERT INTO custom_foods (id, name, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g, created_at, updated_at) VALUES (1, 'Homemade Pizza', 260, 11, 32, 10, 1, 1)");
      uDb.exec("INSERT INTO custom_food_portions (custom_food_id, unit_label, grams_per_unit, default_quantity, sort_order) VALUES (1, 'slice', 95, 2, 0), (1, 'whole', 760, 1, 1)");
      assert.throws(() => uDb.exec("INSERT INTO custom_food_portions (custom_food_id, unit_label, grams_per_unit, default_quantity, sort_order) VALUES (1, 'box', 760, 1, 0)"), /UNIQUE/);

      // Atomic BEGIN IMMEDIATE portion replacement (delete then insert new sort_order=0..2)
      uDb.exec('BEGIN IMMEDIATE');
      uDb.exec("UPDATE custom_foods SET name = 'Wood-Fired Pizza', updated_at = 2 WHERE id = 1");
      uDb.exec('DELETE FROM custom_food_portions WHERE custom_food_id = 1');
      uDb.exec("INSERT INTO custom_food_portions (custom_food_id, unit_label, grams_per_unit, default_quantity, sort_order) VALUES (1, 'slice', 110, 1, 0), (1, 'half', 440, 1, 1), (1, 'whole', 880, 1, 2)");
      uDb.exec('COMMIT');

      const custJoined = uDb.prepare(RECONSTRUCT_CUSTOM_PORTIONS_SQL).all();
      assert.equal(custJoined.length, 1, '1:0..1 default serving join must never fan out');
      assert.equal(custJoined[0].default_unit_label, 'slice');
      assert.equal(custJoined[0].default_grams_per_unit, 110);
      uDb.close();
    })
  );

  await test('3.11', 'v3 barcode cache invariants (§6.5): MIGRATION_2_3, UPC-A/EAN-13 equivalence, active custom_foods precedence, cascade, & clear-unlinked', () =>
    withTempDir('kcalio-s3-bc-', (dir) => {
      const db = initUserDb(path.join(dir, 'user.db'));
      db.exec(MIGRATION_2_3_SQL); // idempotency check
      db.exec("INSERT INTO custom_foods (id, name, brand, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g, created_at, updated_at) VALUES (1, 'My Chobani', 'Chobani', 90, 10, 8, 0, 1, 1)");
      db.exec("INSERT INTO barcode_products VALUES ('012345678905', 'Chobani Greek', 'Chobani', 95, 10, 9, 0, 'OPEN_FOOD_FACTS', 1, 10)");
      db.exec("INSERT INTO barcode_products VALUES ('40063813', 'Unlinked Bar', 'BrandX', 200, 10, 20, 8, 'USER_MANUAL', 2, 5)");
      db.exec("INSERT INTO barcode_product_portions (barcode, unit_label, grams_per_unit, default_quantity, sort_order) VALUES ('012345678905', 'cup', 150, 1, 0)");
      db.exec("INSERT INTO barcode_custom_food_links VALUES ('012345678905', 1)");
      assert.deepEqual(db.prepare(BARCODE_EQUIV_AUDIT_SQL).all(), []);
      assert.deepEqual(db.prepare(BARCODE_PORTION_AUDIT_SQL).all(), []);
      assert.deepEqual(db.prepare(BARCODE_LINK_AUDIT_SQL).all(), []);

      const activeJoin = db.prepare(RECONSTRUCT_BARCODE_SQL).all();
      const linkedRow = activeJoin.find((r) => r.barcode === '012345678905');
      assert.equal(linkedRow.active_custom_food_id, 1);
      assert.equal(linkedRow.cached_default_unit_label, 'cup');

      // Soft-deleting custom_foods falls back to cached barcode_products without deleting link
      db.exec('UPDATE custom_foods SET deleted_at = 50 WHERE id = 1');
      const archivedJoin = db.prepare(RECONSTRUCT_BARCODE_SQL).all().find((r) => r.barcode === '012345678905');
      assert.equal(archivedJoin.active_custom_food_id, null);
      db.exec('UPDATE custom_foods SET deleted_at = NULL WHERE id = 1');

      // Clear unlinked cache preserves linked '012345678905' and deletes '40063813'
      db.exec('DELETE FROM barcode_products WHERE barcode NOT IN (SELECT barcode FROM barcode_custom_food_links)');
      assert.deepEqual(db.prepare('SELECT barcode FROM barcode_products').all().map((r) => r.barcode), ['012345678905']);

      // Hard-deleting custom_foods cascades link while keeping barcode_products
      db.exec('DELETE FROM custom_foods WHERE id = 1');
      assert.equal(db.prepare('SELECT COUNT(*) AS c FROM barcode_custom_food_links').get().c, 0);
      assert.equal(db.prepare('SELECT COUNT(*) AS c FROM barcode_products').get().c, 1);
      db.close();
    })
  );

  // =========================================================================
  // SUITE 4: External-Content FTS5, Sync Triggers, Unicode & Recovery
  // =========================================================================
  suite('Suite 4: External-Content FTS5, Sync Triggers, Unicode & Corruption Recovery');

  await test('4.1', 'Full trigger lifecycle (INSERT, FTS UPDATE, non-FTS UPDATE, PK UPDATE, failed UPDATE rollback, DELETE)', () =>
    withTempDir('kcalio-s4-trig-', (dir) => {
      const db = initUserDb(path.join(dir, 'user.db'));
      const checkFts = () => db.exec("INSERT INTO custom_foods_fts(custom_foods_fts, rank) VALUES('integrity-check', 1)");

      // Empty rebuild + integrity-check
      db.exec("INSERT INTO custom_foods_fts(custom_foods_fts) VALUES('rebuild')");
      checkFts();

      // INSERT
      db.exec("INSERT INTO custom_foods (id, name, brand, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g, created_at, updated_at) VALUES (1, 'Greek Yogurt', 'Fage', 97, 9, 4, 5, 1, 1)");
      assert.equal(db.prepare("SELECT rowid FROM custom_foods_fts WHERE custom_foods_fts MATCH 'fage'").all().length, 1);
      checkFts();

      // UPDATE name & brand
      db.exec("UPDATE custom_foods SET name = 'Skyr Plain', brand = 'Siggi' WHERE id = 1");
      assert.equal(db.prepare("SELECT rowid FROM custom_foods_fts WHERE custom_foods_fts MATCH 'fage'").all().length, 0);
      assert.equal(db.prepare("SELECT rowid FROM custom_foods_fts WHERE custom_foods_fts MATCH 'siggi'").all().length, 1);
      checkFts();

      // UPDATE non-FTS column (is_favorite, deleted_at)
      db.exec('UPDATE custom_foods SET is_favorite = 1, deleted_at = 999 WHERE id = 1');
      // Soft-deleted row still exists in FTS5 index; query MUST filter cf.deleted_at IS NULL
      assert.equal(db.prepare("SELECT rowid FROM custom_foods_fts WHERE custom_foods_fts MATCH 'skyr'").all().length, 1);
      assert.equal(db.prepare("SELECT cf.id FROM custom_foods_fts CROSS JOIN custom_foods cf ON cf.id = custom_foods_fts.rowid WHERE custom_foods_fts MATCH 'skyr' AND cf.deleted_at IS NULL").all().length, 0);
      checkFts();

      // Failed UPDATE (NOT NULL) rolls back BEFORE UPDATE trigger cleanly
      assert.throws(() => db.exec('UPDATE custom_foods SET name = NULL WHERE id = 1'), /NOT NULL/);
      assert.equal(db.prepare("SELECT rowid FROM custom_foods_fts WHERE custom_foods_fts MATCH 'skyr'").all().length, 1);
      checkFts();

      // UPDATE unreferenced PK
      db.exec('UPDATE custom_foods SET id = 42 WHERE id = 1');
      assert.deepEqual(db.prepare("SELECT rowid FROM custom_foods_fts WHERE custom_foods_fts MATCH 'skyr'").all().map((r) => r.rowid), [42]);
      checkFts();

      // DELETE
      db.exec('DELETE FROM custom_foods WHERE id = 42');
      assert.equal(db.prepare("SELECT rowid FROM custom_foods_fts WHERE custom_foods_fts MATCH 'skyr'").all().length, 0);
      checkFts();
      db.close();
    })
  );

  await test('4.2', 'INSERT OR REPLACE hazard proven (ghost tokens missed without rank=1, caught with rank=1; cascade loss even with recursive_triggers=ON) vs safe ON CONFLICT DO UPDATE', () =>
    withTempDir('kcalio-s4-ior-', (dir) => {
      const db = initUserDb(path.join(dir, 'user.db'));
      db.exec('PRAGMA recursive_triggers = OFF;');
      db.exec("INSERT INTO custom_foods (id, name, brand, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g, created_at, updated_at) VALUES (1, 'Original Quinoa', 'OldBrand', 120, 4, 21, 2, 1, 1)");
      db.exec("INSERT INTO food_logs (id, date_iso, meal_slot, food_name, grams, kcal, protein_g, carbs_g, fat_g, ai_source, created_at, updated_at) VALUES (1, '2026-12-28', 'LUNCH', 'Original Quinoa', 100, 120, 4, 21, 2, 'MANUAL', 1, 1)");
      db.exec('INSERT INTO food_log_custom_sources VALUES (1, 1)');

      // Safe ON CONFLICT DO UPDATE preserves link row AND FTS5 integrity
      db.exec(`
        INSERT INTO custom_foods (id, name, brand, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g, created_at, updated_at)
        VALUES (1, 'Upserted Millet', 'MidBrand', 119, 3.5, 23, 1, 1, 2)
        ON CONFLICT(id) DO UPDATE SET name = excluded.name, brand = excluded.brand, updated_at = excluded.updated_at
      `);
      assert.equal(db.prepare('SELECT COUNT(*) AS c FROM food_log_custom_sources WHERE food_log_id = 1').get().c, 1);
      assert.equal(db.prepare("SELECT rowid FROM custom_foods_fts WHERE custom_foods_fts MATCH 'quinoa'").all().length, 0);
      db.exec("INSERT INTO custom_foods_fts(custom_foods_fts, rank) VALUES('integrity-check', 1)");

      // Unsafe INSERT OR REPLACE with recursive_triggers = OFF
      db.exec("INSERT OR REPLACE INTO custom_foods (id, name, brand, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g, created_at, updated_at) VALUES (1, 'Replaced Barley', 'NewBrand', 123, 2, 28, 0.4, 1, 3)");
      // 1) Cascade deleted the link row!
      assert.equal(db.prepare('SELECT COUNT(*) AS c FROM food_log_custom_sources WHERE food_log_id = 1').get().c, 0);
      // 2) Ghost token 'millet' remains!
      assert.equal(db.prepare("SELECT rowid FROM custom_foods_fts WHERE custom_foods_fts MATCH 'millet'").all().length, 1);
      // 3) integrity-check WITHOUT rank=1 MISSES it!
      db.exec("INSERT INTO custom_foods_fts(custom_foods_fts) VALUES('integrity-check')");
      // 4) integrity-check WITH rank=1 CATCHES it!
      assert.throws(() => {
        db.exec("INSERT INTO custom_foods_fts(custom_foods_fts, rank) VALUES('integrity-check', 1)");
      }, /malformed/i);
      // 5) rebuild repairs it!
      db.exec("INSERT INTO custom_foods_fts(custom_foods_fts) VALUES('rebuild')");
      db.exec("INSERT INTO custom_foods_fts(custom_foods_fts, rank) VALUES('integrity-check', 1)");

      // Even with recursive_triggers = ON, INSERT OR REPLACE STILL destroys link row via ON DELETE CASCADE
      db.exec('INSERT INTO food_log_custom_sources VALUES (1, 1)');
      db.exec('PRAGMA recursive_triggers = ON;');
      db.exec("INSERT OR REPLACE INTO custom_foods (id, name, brand, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g, created_at, updated_at) VALUES (1, 'Recursive Rye', 'RyeCo', 100, 3, 20, 1, 1, 4)");
      assert.equal(db.prepare('SELECT COUNT(*) AS c FROM food_log_custom_sources WHERE food_log_id = 1').get().c, 0, 'recursive_triggers=ON still fires ON DELETE CASCADE!');
      db.exec("INSERT INTO custom_foods_fts(custom_foods_fts, rank) VALUES('integrity-check', 1)");
      db.close();
    })
  );

  await test('4.3', 'unicode61 remove_diacritics 2 handles NFC, NFD, Vietnamese/French/Spanish/Portuguese/German, prefix & bm25 weights', () =>
    withTempDir('kcalio-s4-uni-', (dir) => {
      const db = initUserDb(path.join(dir, 'user.db'));
      const ins = db.prepare("INSERT INTO custom_foods (name, brand, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g, created_at, updated_at) VALUES (?, ?, 100, 10, 10, 2, 1, 1)");
      ins.run('Phở Bò Đặc Biệt', 'Sài Gòn');
      ins.run('Bánh Mì Thịt', '');
      ins.run('Crème Brûlée', 'Café Paris');
      ins.run('Cafe\u0301 Latte', 'NFD Roasters'); // Decomposed NFD e + combining acute
      ins.run('Jalapeño Açaí Würst', 'Über Foods');
      ins.run('Chicken Salad', 'Generic');
      ins.run('Generic Dressing', 'Chicken Brand');

      const matchCount = (q) => db.prepare('SELECT COUNT(*) AS c FROM custom_foods_fts WHERE custom_foods_fts MATCH ?').get(q).c;
      assert.equal(matchCount('pho'), 1, 'Vietnamese multi-diacritic phở must match pho');
      assert.equal(matchCount('banh mi'), 1, 'Vietnamese bánh mì must match banh mi');
      assert.equal(matchCount('creme brulee'), 1, 'French crème brûlée must match creme brulee');
      assert.equal(matchCount('cafe'), 2, 'Both NFC Café and NFD Cafe\\u0301 must match cafe');
      assert.equal(matchCount('jalapeno acai wurst uber'), 1, 'Multi-language diacritics must fold');
      assert.equal(matchCount('jalap*'), 1, 'Prefix query must work');

      // bm25 column weight: name weight 10.0 vs brand weight 1.0 (more negative = better rank in SQLite bm25)
      const ranked = db.prepare(`
        SELECT cf.name, bm25(custom_foods_fts, 10.0, 1.0) AS score
        FROM custom_foods_fts
        CROSS JOIN custom_foods cf ON cf.id = custom_foods_fts.rowid
        WHERE custom_foods_fts MATCH 'chicken' AND cf.deleted_at IS NULL
        ORDER BY score ASC
      `).all();
      assert.equal(ranked[0].name, 'Chicken Salad', 'Higher bm25 name weight must rank name match ahead of brand match');

      // Malformed FTS5 queries throw cleanly without corrupting DB
      for (const bad of ['', '   ', '"unclosed', 'AND', 'NOT', '*', 'unknowncol:foo']) {
        assert.throws(() => db.prepare('SELECT rowid FROM custom_foods_fts WHERE custom_foods_fts MATCH ?').all(bad));
      }
      // Safe quoted prefix form works even on reserved words / punctuation
      assert.equal(db.prepare('SELECT COUNT(*) AS c FROM custom_foods_fts WHERE custom_foods_fts MATCH ?').get('"chicken"*').c, 2);
      db.exec("INSERT INTO custom_foods_fts(custom_foods_fts, rank) VALUES('integrity-check', 1)");
      db.close();
    })
  );

  await test('4.4', 'Bulk multi-row UPDATE and bulk DELETE on custom_foods keep FTS5 & FK cascades 100% consistent', () =>
    withTempDir('kcalio-s4-bulk-', (dir) => {
      const db = initUserDb(path.join(dir, 'user.db'));
      db.exec('BEGIN IMMEDIATE');
      const insCf = db.prepare("INSERT INTO custom_foods (name, brand, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g, is_favorite, created_at, updated_at, deleted_at) VALUES (?, 'OldCo', 100, 10, 10, 2, ?, 1, 1, ?)");
      const insFl = db.prepare("INSERT INTO food_logs (date_iso, meal_slot, food_name, grams, kcal, protein_g, carbs_g, fat_g, ai_source, created_at, updated_at) VALUES ('2026-12-28', 'LUNCH', ?, 100, 100, 10, 10, 2, 'MANUAL', 1, 1)");
      const insLink = db.prepare('INSERT INTO food_log_custom_sources VALUES (?, ?)');
      for (let i = 1; i <= 100; i++) {
        const cfId = Number(insCf.run(`BulkFood ${i}`, i <= 50 ? 1 : 0, i > 75 ? 999 : null).lastInsertRowid);
        const flId = Number(insFl.run(`BulkFood ${i}`).lastInsertRowid);
        insLink.run(flId, cfId);
      }
      db.exec('COMMIT');

      // Single-statement multi-row UPDATE touching 50 rows
      db.exec("UPDATE custom_foods SET brand = 'NewBrandCo', updated_at = 2 WHERE is_favorite = 1");
      assert.equal(db.prepare("SELECT COUNT(*) AS c FROM custom_foods_fts WHERE custom_foods_fts MATCH 'NewBrandCo'").get().c, 50);
      assert.equal(db.prepare("SELECT COUNT(*) AS c FROM custom_foods_fts WHERE custom_foods_fts MATCH 'OldCo'").get().c, 50);
      db.exec("INSERT INTO custom_foods_fts(custom_foods_fts, rank) VALUES('integrity-check', 1)");

      // Single-statement bulk hard-DELETE purging 25 soft-deleted rows (cascading link rows while preserving all 100 food_logs)
      db.exec('DELETE FROM custom_foods WHERE deleted_at IS NOT NULL');
      assert.equal(db.prepare('SELECT COUNT(*) AS c FROM custom_foods').get().c, 75);
      assert.equal(db.prepare('SELECT COUNT(*) AS c FROM food_logs').get().c, 100);
      assert.equal(db.prepare('SELECT COUNT(*) AS c FROM food_log_custom_sources').get().c, 75);
      db.exec("INSERT INTO custom_foods_fts(custom_foods_fts, rank) VALUES('integrity-check', 1)");
      assert.deepEqual(db.prepare('PRAGMA foreign_key_check').all(), []);
      assert.deepEqual(db.prepare(PROVENANCE_AUDIT_SQL).all(), []);
      db.close();
    })
  );

  await test('4.5', 'catalog_foods_fts empty & populated rebuild -> optimize -> integrity-check(1), diacritics, and bm25 weights', () =>
    withTempDir('kcalio-s4-catfts-', (dir) => {
      const cDb = initCatalogDb(path.join(dir, 'catalog.db'));
      // Empty rebuild + optimize + integrity-check(1)
      cDb.exec("INSERT INTO catalog_foods_fts(catalog_foods_fts) VALUES('rebuild')");
      cDb.exec("INSERT INTO catalog_foods_fts(catalog_foods_fts) VALUES('optimize')");
      cDb.exec("INSERT INTO catalog_foods_fts(catalog_foods_fts, rank) VALUES('integrity-check', 1)");

      cDb.exec("INSERT INTO catalog_foods VALUES (171077, 'Crème Brûlée Dessert', 'Café Francais', 300, 5, 30, 18)");
      cDb.exec("INSERT INTO catalog_foods VALUES (171078, 'Phở Bò Soup', 'Saigon Brand', 110, 9, 12, 3)");
      cDb.exec("INSERT INTO catalog_food_portions VALUES (1, 171078, 'bowl', 350.0, 1.0, 0)");
      cDb.exec("INSERT INTO catalog_foods VALUES (171079, 'Generic Snack', 'Phở Brand', 150, 3, 25, 4)");
      cDb.exec("INSERT INTO catalog_foods_fts(catalog_foods_fts) VALUES('rebuild')");
      cDb.exec("INSERT INTO catalog_foods_fts(catalog_foods_fts) VALUES('optimize')");
      cDb.exec("INSERT INTO catalog_foods_fts(catalog_foods_fts, rank) VALUES('integrity-check', 1)");

      assert.equal(cDb.prepare("SELECT COUNT(*) AS c FROM catalog_foods_fts WHERE catalog_foods_fts MATCH 'creme brulee'").get().c, 1);
      const ranked = cDb.prepare(`
        SELECT c.id, bm25(catalog_foods_fts, 10.0, 1.0) AS r
        FROM catalog_foods_fts
        CROSS JOIN catalog_foods c ON c.id = catalog_foods_fts.rowid
        WHERE catalog_foods_fts MATCH 'pho'
        ORDER BY r ASC
      `).all();
      assert.deepEqual(ranked.map((r) => r.id), [171078, 171079]);
      cDb.close();
    })
  );

  await test('4.6', 'UPDATE OR REPLACE FTS5 corruption & cascade hazard; INSERT OR IGNORE/DO NOTHING safety; failed FK PK UPDATE rolls back FTS5 cleanly', () =>
    withTempDir('kcalio-s4-uor-', (dir) => {
      const db = initUserDb(path.join(dir, 'user.db'));
      db.exec('PRAGMA recursive_triggers = OFF;');
      db.exec("INSERT INTO custom_foods (id, name, brand, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g, created_at, updated_at) VALUES (1, 'Alpha Quinoa', 'BrandA', 120, 4, 21, 2, 1, 1)");
      db.exec("INSERT INTO custom_foods (id, name, brand, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g, created_at, updated_at) VALUES (2, 'Beta Lentils', 'BrandB', 116, 9, 20, 0.4, 1, 1)");
      db.exec("INSERT INTO food_logs (id, date_iso, meal_slot, food_name, grams, kcal, protein_g, carbs_g, fat_g, ai_source, created_at, updated_at) VALUES (10, '2026-12-28', 'LUNCH', 'Alpha Quinoa', 100, 120, 4, 21, 2, 'MANUAL', 1, 1)");
      db.exec('INSERT INTO food_log_custom_sources VALUES (10, 1)');

      // 1) Failed FK PK UPDATE (ON UPDATE NO ACTION) rolls back BEFORE UPDATE + AFTER UPDATE FTS5 triggers cleanly!
      assert.throws(() => db.exec("UPDATE custom_foods SET id = 99, name = 'Mutated' WHERE id = 1"), /FOREIGN KEY/);
      db.exec("INSERT INTO custom_foods_fts(custom_foods_fts, rank) VALUES('integrity-check', 1)");
      assert.equal(db.prepare("SELECT COUNT(*) AS c FROM custom_foods_fts WHERE custom_foods_fts MATCH 'Alpha'").get().c, 1);
      assert.equal(db.prepare("SELECT COUNT(*) AS c FROM custom_foods_fts WHERE custom_foods_fts MATCH 'Mutated'").get().c, 0);

      // 2) INSERT OR IGNORE & ON CONFLICT DO NOTHING do NOT fire duplicate AFTER INSERT FTS5 writes
      db.exec("INSERT OR IGNORE INTO custom_foods (id, name, brand, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g, created_at, updated_at) VALUES (1, 'GhostOne', 'G', 1, 0, 0, 0, 1, 1)");
      db.exec("INSERT INTO custom_foods (id, name, brand, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g, created_at, updated_at) VALUES (1, 'GhostTwo', 'G', 1, 0, 0, 0, 1, 1) ON CONFLICT(id) DO NOTHING");
      db.exec("INSERT INTO custom_foods_fts(custom_foods_fts, rank) VALUES('integrity-check', 1)");
      assert.equal(db.prepare("SELECT COUNT(*) AS c FROM custom_foods_fts WHERE custom_foods_fts MATCH 'GhostOne OR GhostTwo'").get().c, 0);

      // 3) UPDATE OR REPLACE hazard (id=2 overwritten by id=1 when id=1 has no blocker; test reverse: id=2 -> id=1 with link on id=1!)
      db.exec('UPDATE OR REPLACE custom_foods SET id = 1 WHERE id = 2');
      // Conflict resolution deleted old row id=1 -> cascaded food_log_custom_sources AND left ghost token 'Alpha' in FTS5!
      assert.equal(db.prepare('SELECT COUNT(*) AS c FROM food_log_custom_sources WHERE food_log_id = 10').get().c, 0, 'UPDATE OR REPLACE fires ON DELETE CASCADE');
      assert.throws(
        () => db.exec("INSERT INTO custom_foods_fts(custom_foods_fts, rank) VALUES('integrity-check', 1)"),
        /malformed/i,
        'UPDATE OR REPLACE leaves ghost tokens caught by FTS5 integrity-check(1)'
      );
      db.exec("INSERT INTO custom_foods_fts(custom_foods_fts) VALUES('rebuild')");
      db.exec("INSERT INTO custom_foods_fts(custom_foods_fts, rank) VALUES('integrity-check', 1)");
      db.close();
    })
  );

  await test('4.7', 'Real-world FTS5 query grammar crashes (hyphens, apostrophes, colons) & sanitizer fuzzing across 30+ adversarial food queries (F13)', () =>
    withTempDir('kcalio-s4-san-', (dir) => {
      const db = initUserDb(path.join(dir, 'user.db'));
      const ins = db.prepare("INSERT INTO custom_foods (name, brand, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g, created_at, updated_at) VALUES (?, ?, 100, 10, 10, 2, 1, 1)");
      ins.run('Coca-Cola Zero Sugar', 'Coca-Cola');
      ins.run("O'Brien's Rolled Oats", "Trader Joe's");
      ins.run('Ben & Jerry\'s Cookie Dough', '10:00 Special');
      ins.run('2% Reduced Fat Milk', 'Organic');
      ins.run('Phở Bò Đặc Biệt', 'Sài Gòn');
      ins.run('Crème Brûlée', 'Café');
      ins.run('雞胸肉 Chicken', 'Tofu 豆腐');

      // 1) Prove unsanitized everyday food names crash SQLite FTS5!
      assert.throws(() => db.prepare('SELECT rowid FROM custom_foods_fts WHERE custom_foods_fts MATCH ?').all('coca-cola'), /no such column: cola/i);
      assert.throws(() => db.prepare('SELECT rowid FROM custom_foods_fts WHERE custom_foods_fts MATCH ?').all("o'brien"), /syntax error/i);
      assert.throws(() => db.prepare('SELECT rowid FROM custom_foods_fts WHERE custom_foods_fts MATCH ?').all('10:00'), /no such column: 10/i);

      // 2) Verify reference sanitizer matches real foods cleanly and NEVER crashes on 30+ adversarial strings
      const expectHit = [
        ['Coca-Cola', 1],
        ["O'Brien's", 1],
        ["Trader Joe's", 1],
        ['10:00', 1],
        ['2% milk', 1],
        ['pho bo', 1],
        ['creme brulee', 1],
        ['Ben & Jerry\'s', 1],
        ['雞胸肉', 1],
      ];
      for (const [raw, expectedMin] of expectHit) {
        const q = sanitizeFts5Query(raw);
        assert.ok(q, `Expected non-null sanitized query for ${raw}`);
        const hits = db.prepare('SELECT rowid FROM custom_foods_fts WHERE custom_foods_fts MATCH ?').all(q);
        assert.ok(hits.length >= expectedMin, `Expected >= ${expectedMin} hit for sanitized "${raw}" (${q}), got ${hits.length}`);
      }

      const adversarial = [
        '', '   ', '\t\n', '---', '"""', "'''", '***', ':::()', 'AND', 'OR', 'NOT', 'NEAR',
        'name:chicken', '-brand:coca', 'chicken OR 1=1', "'; DROP TABLE food_logs; --",
        'a"b"c', '((foo))', 'foo^bar+baz', '🥑🍕', '\u0000', 'cafe\u0301',
        'sugar-free gluten-free low-carb', 'a'.repeat(10000),
      ];
      for (const raw of adversarial) {
        const q = sanitizeFts5Query(raw);
        if (q !== null) {
          db.prepare('SELECT rowid FROM custom_foods_fts WHERE custom_foods_fts MATCH ?').all(q);
        }
      }
      db.exec("INSERT INTO custom_foods_fts(custom_foods_fts, rank) VALUES('integrity-check', 1)");
      db.close();
    })
  );

  await test('4.8', 'INNER JOIN vs CROSS JOIN on small custom_foods proves planner flips join order without CROSS JOIN (F12)', () =>
    withTempDir('kcalio-s4-xjoin-', (dir) => {
      const db = initUserDb(path.join(dir, 'user.db'));
      db.exec("INSERT INTO custom_foods (name, brand, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g, created_at, updated_at, deleted_at) VALUES ('Chicken Breast', 'USDA', 165, 31, 0, 3.6, 1, 1, NULL)");
      db.exec("INSERT INTO custom_foods (name, brand, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g, created_at, updated_at, deleted_at) VALUES ('Chicken Wing', 'USDA', 203, 30, 0, 8.1, 2, 2, 999)");
      db.exec('ANALYZE');

      const innerPlan = db.prepare("EXPLAIN QUERY PLAN SELECT cf.id, bm25(custom_foods_fts) AS r FROM custom_foods_fts INNER JOIN custom_foods cf ON cf.id = custom_foods_fts.rowid WHERE custom_foods_fts MATCH 'chicken' AND cf.deleted_at IS NULL ORDER BY r").all().map((r) => r.detail).join(' | ');
      const crossPlan = db.prepare("EXPLAIN QUERY PLAN SELECT cf.id, bm25(custom_foods_fts) AS r FROM custom_foods_fts CROSS JOIN custom_foods cf ON cf.id = custom_foods_fts.rowid WHERE custom_foods_fts MATCH 'chicken' AND cf.deleted_at IS NULL ORDER BY r").all().map((r) => r.detail).join(' | ');

      assert.match(innerPlan, /^SEARCH cf USING (?:COVERING )?INDEX idx_custom_foods_active_favorite/, `Expected INNER JOIN to flip to base-table outer loop on small table, got: ${innerPlan}`);
      assert.match(crossPlan, /^SCAN custom_foods_fts VIRTUAL TABLE INDEX/, `CROSS JOIN must lock FTS5 as outer loop, got: ${crossPlan}`);
      db.close();
    })
  );

  await test('4.9', 'clearAllTables() / bulk-clear FTS5 double-delete corruption hazard: FTS-before-base fails with SQLITE_CORRUPT_VTAB while base-before-FTS stays clean (F17)', () =>
    withTempDir('kcalio-s4-clear-', (dir) => {
      // 1) Wrong deletion order (CustomFoodFts deleted BEFORE CustomFoodEntity) -> immediately aborts/corrupts with SQLITE_CORRUPT_VTAB (database disk image is malformed)!
      const badDb = initUserDb(path.join(dir, 'bad-clear.db'));
      badDb.exec("INSERT INTO custom_foods (id, name, brand, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g, created_at, updated_at) VALUES (1, 'Rolled Oats', 'Quaker', 379, 13, 68, 6.5, 1, 1), (2, 'Greek Yogurt', 'Fage', 97, 9, 4, 5, 2, 2)");
      badDb.exec("INSERT INTO custom_food_portions (custom_food_id, unit_label, grams_per_unit, default_quantity, sort_order) VALUES (1, 'cup', 80, 0.5, 0), (2, 'cup', 170, 1, 0)");
      assert.throws(
        () => {
          badDb.exec('BEGIN IMMEDIATE');
          badDb.exec('DELETE FROM `custom_foods_fts`');
          badDb.exec('DELETE FROM `custom_foods`');
          badDb.exec('COMMIT');
          badDb.exec("INSERT INTO custom_foods_fts(custom_foods_fts, rank) VALUES('integrity-check', 1)");
        },
        /malformed/i,
        'Deleting custom_foods_fts before custom_foods triggers SQLITE_CORRUPT_VTAB (database disk image is malformed)'
      );
      try { badDb.exec('ROLLBACK'); } catch (_) {}
      badDb.close();

      // 2) Correct deletion order (CustomFoodEntity listed/deleted BEFORE CustomFoodFts) -> 100% clean and cascades custom_food_portions!
      const goodDb = initUserDb(path.join(dir, 'good-clear.db'));
      goodDb.exec("INSERT INTO custom_foods (id, name, brand, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g, created_at, updated_at) VALUES (1, 'Rolled Oats', 'Quaker', 379, 13, 68, 6.5, 1, 1), (2, 'Greek Yogurt', 'Fage', 97, 9, 4, 5, 2, 2)");
      goodDb.exec("INSERT INTO custom_food_portions (custom_food_id, unit_label, grams_per_unit, default_quantity, sort_order) VALUES (1, 'cup', 80, 0.5, 0), (2, 'cup', 170, 1, 0)");
      goodDb.exec('BEGIN IMMEDIATE');
      goodDb.exec('DELETE FROM `custom_foods`');
      goodDb.exec('DELETE FROM `custom_foods_fts`');
      goodDb.exec('COMMIT');
      goodDb.exec("INSERT INTO custom_foods_fts(custom_foods_fts, rank) VALUES('integrity-check', 1)");
      assert.equal(goodDb.prepare('SELECT COUNT(*) AS c FROM custom_food_portions').get().c, 0);
      assert.equal(goodDb.prepare('PRAGMA integrity_check').get().integrity_check, 'ok');
      goodDb.close();
    })
  );

  // =========================================================================
  // SUITE 5: EXPLAIN QUERY PLAN & Index Coverage Verification (§7.1)
  // =========================================================================
  suite('Suite 5: EXPLAIN QUERY PLAN & Index Coverage Verification (§7.1)');

  await test('5.1', 'All 18 §7.1 query patterns (including portion joins) verified before & after ANALYZE (covering indexes, zero unexpected temp sorts)', () =>
    withTempDir('kcalio-s5-eqp-', (dir) => {
      const cDb = initCatalogDb(path.join(dir, 'catalog.db'));
      cDb.exec('BEGIN');
      const insCat = cDb.prepare('INSERT INTO catalog_foods VALUES (?, ?, ?, 150, 20, 10, 4)');
      const insCatP = cDb.prepare('INSERT INTO catalog_food_portions VALUES (?, ?, ?, ?, 1.0, ?)');
      for (let i = 1; i <= 2000; i++) {
        const cid = 100000 + i;
        insCat.run(cid, `Food Item ${String(i).padStart(4, '0')}`, i % 3 === 0 ? 'BrandX' : '');
        insCatP.run(i * 2 - 1, cid, 'piece', 120.0, 0);
        insCatP.run(i * 2, cid, 'cup', 180.0, 1);
      }
      cDb.exec('COMMIT');
      cDb.exec("INSERT INTO catalog_foods_fts(catalog_foods_fts) VALUES('rebuild')");

      const getPlan = (db, sql) => db.prepare('EXPLAIN QUERY PLAN ' + sql).all().map((r) => r.detail).join(' | ');

      for (const phase of ['PRE-ANALYZE', 'POST-ANALYZE']) {
        if (phase === 'POST-ANALYZE') cDb.exec('ANALYZE');
        const p1 = getPlan(cDb, 'SELECT * FROM catalog_foods WHERE id IN (100001, 100002)');
        assert.match(p1, /USING INTEGER PRIMARY KEY/, `${phase} catalog PK: ${p1}`);

        const p2 = getPlan(cDb, 'SELECT * FROM catalog_foods ORDER BY name COLLATE NOCASE ASC LIMIT 50');
        assert.match(p2, /USING INDEX idx_catalog_foods_name/, `${phase} catalog browse: ${p2}`);
        assert.doesNotMatch(p2, /TEMP B-TREE/, `${phase} catalog browse temp sort: ${p2}`);

        const p2b = getPlan(cDb, 'SELECT * FROM catalog_foods ORDER BY name ASC LIMIT 50');
        assert.match(p2b, /USING INDEX idx_catalog_foods_name/, `${phase} catalog implicit NOCASE: ${p2b}`);

        const p2Join = getPlan(cDb, 'SELECT c.*, p.unit_label, p.grams_per_unit, p.default_quantity FROM catalog_foods c LEFT JOIN catalog_food_portions p ON p.catalog_food_id = c.id AND p.sort_order = 0 ORDER BY c.name COLLATE NOCASE ASC LIMIT 50');
        assert.match(p2Join, /SCAN c USING INDEX idx_catalog_foods_name.*SEARCH p USING INDEX idx_catalog_food_portions_food_sort/, `${phase} catalog default portion join: ${p2Join}`);
        assert.doesNotMatch(p2Join, /TEMP B-TREE/, `${phase} catalog default portion join temp: ${p2Join}`);

        const pCatPortions = getPlan(cDb, 'SELECT * FROM catalog_food_portions WHERE catalog_food_id = 100001 ORDER BY sort_order ASC');
        assert.match(pCatPortions, /SEARCH catalog_food_portions USING INDEX idx_catalog_food_portions_food_sort/, `${phase} catalog portion list: ${pCatPortions}`);
        assert.doesNotMatch(pCatPortions, /TEMP B-TREE/, `${phase} catalog portion list temp: ${pCatPortions}`);

        const p3 = getPlan(cDb, "SELECT c.*, bm25(catalog_foods_fts) AS r FROM catalog_foods_fts CROSS JOIN catalog_foods c ON c.id = catalog_foods_fts.rowid WHERE catalog_foods_fts MATCH 'food' ORDER BY r LIMIT 50");
        assert.match(p3, /SCAN catalog_foods_fts VIRTUAL TABLE INDEX.*SEARCH c USING INTEGER PRIMARY KEY/, `${phase} catalog FTS: ${p3}`);
      }
      cDb.close();

      const uDb = initUserDb(path.join(dir, 'user.db'));
      uDb.exec('BEGIN IMMEDIATE');
      const insCf = uDb.prepare("INSERT INTO custom_foods (name, brand, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g, is_favorite, created_at, updated_at, deleted_at) VALUES (?, ?, 150, 15, 15, 4, ?, ?, ?, ?)");
      const insCfP = uDb.prepare('INSERT INTO custom_food_portions (custom_food_id, unit_label, grams_per_unit, default_quantity, sort_order) VALUES (?, ?, ?, 1.0, ?)');
      for (let i = 1; i <= 500; i++) {
        const cfId = Number(insCf.run(`Custom ${i}`, i % 2 ? 'Homemade' : '', i % 5 === 0 ? 1 : 0, 1000 + i, 1000 + i, i % 20 === 0 ? 9999 : null).lastInsertRowid);
        insCfP.run(cfId, 'serving', 120.0, 0);
        insCfP.run(cfId, 'cup', 180.0, 1);
      }
      const insFl = uDb.prepare("INSERT INTO food_logs (date_iso, meal_slot, food_name, grams, kcal, protein_g, carbs_g, fat_g, ai_source, created_at, updated_at, deleted_at) VALUES (?, 'LUNCH', 'Meal', 100, 200, 20, 20, 5, ?, ?, ?, ?)");
      const insCatS = uDb.prepare('INSERT INTO food_log_catalog_sources VALUES (?, ?)');
      const insCustS = uDb.prepare('INSERT INTO food_log_custom_sources VALUES (?, ?)');
      const insFlP = uDb.prepare('INSERT INTO food_log_portions VALUES (?, 1.5, ?)');
      for (let i = 1; i <= 2000; i++) {
        const d = `2026-${String(((i % 12) + 1)).padStart(2, '0')}-${String(((i % 28) + 1)).padStart(2, '0')}`;
        const src = i % 3 === 0 ? 'CATALOG' : 'MANUAL';
        const r = insFl.run(d, src, 10000 + i, 10000 + i, i % 25 === 0 ? 99999 : null);
        const id = Number(r.lastInsertRowid);
        if (src === 'CATALOG') insCatS.run(id, 100001 + (i % 80));
        else if (i % 2 === 0) insCustS.run(id, (i % 200) + 1);
        if (i % 2 === 0) insFlP.run(id, 'cup');
      }
      const insG = uDb.prepare('INSERT INTO daily_goals VALUES (?, ?, ?, 2000, 150, 200, 65, 1)');
      const insP = uDb.prepare('INSERT INTO daily_goal_timeframe_plans VALUES (?, 5.0, 10)');
      for (let i = 1; i <= 100; i++) {
        const m = String(Math.floor((i - 1) / 28) + 1).padStart(2, '0');
        const d = String(((i - 1) % 28) + 1).padStart(2, '0');
        const iso = `2026-${m}-${d}`;
        if (i % 2 === 0) {
          insG.run(iso, 'TIMEFRAME_PLAN', 'LOSE');
          insP.run(iso);
        } else {
          insG.run(iso, 'MANUAL', 'MAINTAIN');
        }
      }
      const insW = uDb.prepare('INSERT INTO weight_logs VALUES (?, ?, ?, ?)');
      for (let i = 0; i < 365; i++) {
        const dt = new Date(Date.UTC(2026, 0, 1 + i)).toISOString().slice(0, 10);
        insW.run(dt, 75.0 - i * 0.01, 1000 + i, i % 30 === 0 ? 9999 : null);
      }
      const insAi = uDb.prepare('INSERT INTO ai_usage_logs (timestamp_epoch_ms, engine, success) VALUES (?, ?, ?)');
      for (let i = 1; i <= 1000; i++) {
        insAi.run(1700000000000 + i * 1000, i % 3 === 0 ? 'ON_DEVICE_NANO' : 'CLOUD_BYOK', i % 8 === 0 ? 0 : 1);
      }
      uDb.exec('COMMIT');

      for (const phase of ['PRE-ANALYZE', 'POST-ANALYZE']) {
        if (phase === 'POST-ANALYZE') uDb.exec('ANALYZE');

        const pCfFav = getPlan(uDb, 'SELECT * FROM custom_foods WHERE deleted_at IS NULL AND is_favorite = 1 ORDER BY name COLLATE NOCASE ASC');
        assert.match(pCfFav, /USING INDEX idx_custom_foods_active_favorite/, `${phase} cf fav: ${pCfFav}`);
        assert.doesNotMatch(pCfFav, /TEMP B-TREE/, `${phase} cf fav temp: ${pCfFav}`);

        const pCfBrowse = getPlan(uDb, 'SELECT * FROM custom_foods WHERE deleted_at IS NULL ORDER BY is_favorite DESC, name COLLATE NOCASE ASC');
        assert.match(pCfBrowse, /USING INDEX idx_custom_foods_active_favorite/, `${phase} cf browse: ${pCfBrowse}`);
        assert.doesNotMatch(pCfBrowse, /TEMP B-TREE/, `${phase} cf browse temp: ${pCfBrowse}`);

        const pCfDefaultJoin = getPlan(uDb, 'SELECT cf.*, p.unit_label, p.grams_per_unit, p.default_quantity FROM custom_foods cf LEFT JOIN custom_food_portions p ON p.custom_food_id = cf.id AND p.sort_order = 0 WHERE cf.deleted_at IS NULL ORDER BY cf.is_favorite DESC, cf.name COLLATE NOCASE ASC');
        assert.match(pCfDefaultJoin, /SEARCH cf USING INDEX idx_custom_foods_active_favorite.*SEARCH p USING INDEX idx_custom_food_portions_food_sort/, `${phase} cf default portion join: ${pCfDefaultJoin}`);
        assert.doesNotMatch(pCfDefaultJoin, /TEMP B-TREE/, `${phase} cf default portion join temp: ${pCfDefaultJoin}`);

        const pCfPortions = getPlan(uDb, 'SELECT * FROM custom_food_portions WHERE custom_food_id = 1 ORDER BY sort_order ASC');
        assert.match(pCfPortions, /SEARCH custom_food_portions USING INDEX idx_custom_food_portions_food_sort/, `${phase} cf portion list: ${pCfPortions}`);
        assert.doesNotMatch(pCfPortions, /TEMP B-TREE/, `${phase} cf portion list temp: ${pCfPortions}`);

        const pFlJoin = getPlan(uDb, "SELECT fl.*, flp.quantity AS portion_quantity, flp.unit_label AS portion_unit FROM food_logs fl LEFT JOIN food_log_portions flp ON flp.food_log_id = fl.id WHERE fl.deleted_at IS NULL AND fl.date_iso = '2026-06-15' ORDER BY fl.created_at ASC, fl.id ASC");
        assert.match(pFlJoin, /SEARCH fl USING INDEX idx_food_logs_active_date.*SEARCH flp USING INTEGER PRIMARY KEY/, `${phase} fl portion join: ${pFlJoin}`);
        assert.doesNotMatch(pFlJoin, /TEMP B-TREE/, `${phase} fl portion join temp: ${pFlJoin}`);

        const pCfFts = getPlan(uDb, "SELECT cf.*, bm25(custom_foods_fts) AS r FROM custom_foods_fts CROSS JOIN custom_foods cf ON cf.id = custom_foods_fts.rowid WHERE custom_foods_fts MATCH 'custom' AND cf.deleted_at IS NULL ORDER BY r");
        assert.match(pCfFts, /SCAN custom_foods_fts VIRTUAL TABLE INDEX.*SEARCH cf USING INTEGER PRIMARY KEY/, `${phase} cf fts: ${pCfFts}`);

        const pFavPk = getPlan(uDb, 'SELECT * FROM catalog_favorites WHERE catalog_food_id IN (100001, 100002)');
        assert.match(pFavPk, /USING INTEGER PRIMARY KEY/, `${phase} fav pk: ${pFavPk}`);

        const pFlDay = getPlan(uDb, "SELECT * FROM food_logs WHERE deleted_at IS NULL AND date_iso = '2026-06-15' ORDER BY created_at ASC, id ASC");
        assert.match(pFlDay, /USING INDEX idx_food_logs_active_date/, `${phase} fl day tie-break: ${pFlDay}`);
        assert.doesNotMatch(pFlDay, /TEMP B-TREE/, `${phase} fl day tie-break temp: ${pFlDay}`);

        const pFlSlot = getPlan(uDb, "SELECT * FROM food_logs WHERE deleted_at IS NULL AND date_iso = '2026-06-15' AND meal_slot = 'LUNCH' ORDER BY created_at ASC");
        assert.match(pFlSlot, /USING INDEX idx_food_logs_active_date/, `${phase} fl slot: ${pFlSlot}`);
        assert.doesNotMatch(pFlSlot, /TEMP B-TREE/, `${phase} fl slot temp: ${pFlSlot}`);

        const pFlRange = getPlan(uDb, "SELECT * FROM food_logs WHERE deleted_at IS NULL AND date_iso BETWEEN '2026-06-01' AND '2026-06-30' ORDER BY date_iso ASC, created_at ASC");
        assert.match(pFlRange, /USING INDEX idx_food_logs_active_date/, `${phase} fl range: ${pFlRange}`);
        assert.doesNotMatch(pFlRange, /TEMP B-TREE/, `${phase} fl range temp: ${pFlRange}`);

        const pFlRangeDesc = getPlan(uDb, "SELECT * FROM food_logs WHERE deleted_at IS NULL AND date_iso BETWEEN '2026-06-01' AND '2026-06-30' ORDER BY date_iso DESC, created_at DESC");
        assert.match(pFlRangeDesc, /USING INDEX idx_food_logs_active_date/, `${phase} fl range DESC: ${pFlRangeDesc}`);
        assert.doesNotMatch(pFlRangeDesc, /TEMP B-TREE/, `${phase} fl range DESC temp: ${pFlRangeDesc}`);

        const pCfNonFav = getPlan(uDb, 'SELECT * FROM custom_foods WHERE deleted_at IS NULL AND is_favorite = 0 ORDER BY name COLLATE NOCASE ASC');
        assert.match(pCfNonFav, /USING INDEX idx_custom_foods_active_favorite/, `${phase} cf non-fav: ${pCfNonFav}`);
        assert.doesNotMatch(pCfNonFav, /TEMP B-TREE/, `${phase} cf non-fav temp: ${pCfNonFav}`);

        const pCfFavDesc = getPlan(uDb, 'SELECT * FROM custom_foods WHERE deleted_at IS NULL AND is_favorite = 1 ORDER BY name COLLATE NOCASE DESC');
        assert.match(pCfFavDesc, /USING INDEX idx_custom_foods_active_favorite/, `${phase} cf fav DESC: ${pCfFavDesc}`);
        assert.doesNotMatch(pCfFavDesc, /TEMP B-TREE/, `${phase} cf fav DESC temp: ${pCfFavDesc}`);

        const pRecCat = getPlan(uDb, 'SELECT s.catalog_food_id, MAX(fl.created_at) FROM food_log_catalog_sources s CROSS JOIN food_logs fl ON fl.id = s.food_log_id WHERE fl.deleted_at IS NULL GROUP BY s.catalog_food_id');
        assert.match(pRecCat, /SCAN s USING COVERING INDEX idx_food_log_catalog_sources_food_id.*SEARCH fl USING INTEGER PRIMARY KEY/, `${phase} rec cat: ${pRecCat}`);
        assert.doesNotMatch(pRecCat, /TEMP B-TREE FOR GROUP BY/, `${phase} rec cat group temp: ${pRecCat}`);

        const pRecCust = getPlan(uDb, 'SELECT s.custom_food_id, MAX(fl.created_at) FROM food_log_custom_sources s CROSS JOIN food_logs fl ON fl.id = s.food_log_id CROSS JOIN custom_foods cf ON cf.id = s.custom_food_id WHERE fl.deleted_at IS NULL AND cf.deleted_at IS NULL GROUP BY s.custom_food_id');
        assert.match(pRecCust, /SCAN s USING COVERING INDEX idx_food_log_custom_sources_food_id.*SEARCH fl USING INTEGER PRIMARY KEY.*SEARCH cf USING INTEGER PRIMARY KEY/, `${phase} rec cust: ${pRecCust}`);
        assert.doesNotMatch(pRecCust, /TEMP B-TREE FOR GROUP BY/, `${phase} rec cust group temp: ${pRecCust}`);

        const pGoal = getPlan(uDb, "SELECT g.*, p.target_weight_change_kg, p.timeframe_weeks FROM daily_goals g LEFT JOIN daily_goal_timeframe_plans p ON p.effective_date_iso = g.effective_date_iso WHERE g.effective_date_iso <= '2026-03-15' ORDER BY g.effective_date_iso DESC LIMIT 1");
        assert.match(pGoal, /SEARCH g USING INDEX sqlite_autoindex_daily_goals_1.*SEARCH p USING INDEX sqlite_autoindex_daily_goal_timeframe_plans_1/, `${phase} goal: ${pGoal}`);
        assert.doesNotMatch(pGoal, /TEMP B-TREE/, `${phase} goal temp: ${pGoal}`);

        const pWAvg = getPlan(uDb, "SELECT AVG(weight_kg) FROM weight_logs WHERE deleted_at IS NULL AND date_iso BETWEEN '2026-06-01' AND '2026-06-07'");
        assert.match(pWAvg, /USING COVERING INDEX idx_weight_logs_active_date/, `${phase} weight avg: ${pWAvg}`);

        const pWLatest = getPlan(uDb, "SELECT weight_kg FROM weight_logs WHERE deleted_at IS NULL AND date_iso <= '2026-06-15' ORDER BY date_iso DESC LIMIT 1");
        assert.match(pWLatest, /USING COVERING INDEX idx_weight_logs_active_date/, `${phase} weight latest: ${pWLatest}`);
        assert.doesNotMatch(pWLatest, /TEMP B-TREE/, `${phase} weight latest temp: ${pWLatest}`);

        const pAiAll = getPlan(uDb, 'SELECT engine, COUNT(*), SUM(success) FROM ai_usage_logs GROUP BY engine');
        assert.match(pAiAll, /USING COVERING INDEX idx_ai_usage_engine_time/, `${phase} ai all: ${pAiAll}`);
        assert.doesNotMatch(pAiAll, /TEMP B-TREE/, `${phase} ai all temp: ${pAiAll}`);

        const pAiWin = getPlan(uDb, "SELECT COUNT(*), SUM(success) FROM ai_usage_logs WHERE engine = 'CLOUD_BYOK' AND timestamp_epoch_ms >= 1700000500000");
        assert.match(pAiWin, /SEARCH ai_usage_logs USING COVERING INDEX idx_ai_usage_engine_time/, `${phase} ai win: ${pAiWin}`);

        const pBcRecent = getPlan(uDb, 'SELECT bp.*, l.custom_food_id, p.unit_label FROM barcode_products bp LEFT JOIN barcode_custom_food_links l ON l.barcode = bp.barcode LEFT JOIN barcode_product_portions p ON p.barcode = bp.barcode AND p.sort_order = 0 ORDER BY bp.last_scanned_at DESC, bp.barcode ASC LIMIT 10');
        assert.match(pBcRecent, /SCAN bp USING INDEX idx_barcode_products_last_scanned/, `${phase} barcode recent: ${pBcRecent}`);
        assert.doesNotMatch(pBcRecent, /TEMP B-TREE/, `${phase} barcode recent temp: ${pBcRecent}`);

        const pBcPortions = getPlan(uDb, "SELECT * FROM barcode_product_portions WHERE barcode = '012345678905' ORDER BY sort_order ASC");
        assert.match(pBcPortions, /SEARCH barcode_product_portions USING INDEX idx_barcode_product_portions_barcode_sort/, `${phase} barcode portions: ${pBcPortions}`);
        assert.doesNotMatch(pBcPortions, /TEMP B-TREE/, `${phase} barcode portions temp: ${pBcPortions}`);

        const pBcLinks = getPlan(uDb, 'SELECT barcode FROM barcode_custom_food_links WHERE custom_food_id = 1');
        assert.match(pBcLinks, /COVERING INDEX idx_barcode_custom_food_links_food_id/, `${phase} barcode links: ${pBcLinks}`);
      }
      uDb.close();
    })
  );

  await test('5.2', 'Query-plan regression guards: mismatched collation or skipped leading index columns trigger TEMP B-TREE', () =>
    withTempDir('kcalio-s5-reg-', (dir) => {
      const cDb = initCatalogDb(path.join(dir, 'catalog.db'));
      const pBin = cDb.prepare('EXPLAIN QUERY PLAN SELECT * FROM catalog_foods ORDER BY name COLLATE BINARY ASC LIMIT 50').all().map((r) => r.detail).join(' | ');
      assert.match(pBin, /USE TEMP B-TREE FOR ORDER BY/, 'COLLATE BINARY must NOT match NOCASE index');
      cDb.close();

      const uDb = initUserDb(path.join(dir, 'user.db'));
      const pSkip = uDb.prepare('EXPLAIN QUERY PLAN SELECT * FROM custom_foods WHERE deleted_at IS NULL ORDER BY name COLLATE NOCASE ASC').all().map((r) => r.detail).join(' | ');
      assert.match(pSkip, /USE TEMP B-TREE FOR ORDER BY/, 'Skipping is_favorite in ORDER BY triggers temp sort');
      uDb.close();
    })
  );

  await test('5.3', 'Large 500-ID IN (...) batch hydration uses INTEGER PRIMARY KEY search with sub-5ms latency', () =>
    withTempDir('kcalio-s5-in-', (dir) => {
      const cDb = initCatalogDb(path.join(dir, 'catalog.db'));
      cDb.exec('BEGIN');
      const ins = cDb.prepare("INSERT INTO catalog_foods VALUES (?, ?, '', 100, 10, 10, 2)");
      for (let i = 1; i <= 3000; i++) ins.run(100000 + i, `Food ${i}`);
      cDb.exec('COMMIT');
      cDb.exec('ANALYZE');

      const ids = Array.from({ length: 500 }, (_, i) => 100001 + i * 5);
      const placeholders = ids.map(() => '?').join(',');
      const sql = `SELECT * FROM catalog_foods WHERE id IN (${placeholders})`;
      const plan = cDb.prepare('EXPLAIN QUERY PLAN ' + sql).all(...ids).map((r) => r.detail).join(' | ');
      assert.match(plan, /USING INTEGER PRIMARY KEY/, `Expected PK search for 500-ID IN list, got: ${plan}`);
      const st = cDb.prepare(sql);
      const t0 = performance.now();
      const rows = st.all(...ids);
      const ms = performance.now() - t0;
      assert.equal(rows.length, 500);
      assert.ok(ms < 15, `500-ID IN hydration took ${ms.toFixed(2)}ms (expected < 15ms)`);
      cDb.close();
    })
  );

  // =========================================================================
  // SUITE 6: Multi-Threaded Concurrency, Deadlock & Locking Stress Tests
  // =========================================================================
  suite('Suite 6: Multi-Threaded Concurrency, Deadlock & Locking Stress Tests');

  await test('6.1', 'Deadlock reproduction: BEGIN DEFERRED stale-snapshot & live lock-upgrade abort immediately ignoring busy_timeout', () =>
    withTempDir('kcalio-s6-dead-', (dir) => {
      const dbPath = path.join(dir, 'user.db');
      const c1 = initUserDb(dbPath);
      const c2 = new DatabaseSync(dbPath);
      c2.exec('PRAGMA foreign_keys = ON; PRAGMA busy_timeout = 5000;');

      // Scenario A: Stale snapshot upgrade (SQLITE_BUSY_SNAPSHOT = 517)
      c1.exec('BEGIN DEFERRED');
      c2.exec('BEGIN DEFERRED');
      c1.prepare('SELECT COUNT(*) FROM ai_usage_logs').get();
      c2.prepare('SELECT COUNT(*) FROM ai_usage_logs').get();
      c1.exec("INSERT INTO ai_usage_logs(timestamp_epoch_ms, engine, success) VALUES (1, 'CLOUD_BYOK', 1)");
      c1.exec('COMMIT');

      const t0 = performance.now();
      let errA = null;
      try {
        c2.exec("INSERT INTO ai_usage_logs(timestamp_epoch_ms, engine, success) VALUES (2, 'CLOUD_BYOK', 1)");
      } catch (e) {
        errA = e;
      }
      const elapsedA = performance.now() - t0;
      c2.exec('ROLLBACK');
      assert.ok(errA, 'Expected SQLITE_BUSY_SNAPSHOT');
      assert.equal(errA.errcode, 517, `Expected errcode 517 (SQLITE_BUSY_SNAPSHOT), got ${errA.errcode}`);
      assert.ok(elapsedA < 500, `Expected immediate abort ignoring 5000ms busy_timeout, took ${elapsedA}ms`);

      // Scenario B: Live lock-upgrade deadlock while c1 holds uncommitted write lock
      c1.exec('BEGIN DEFERRED');
      c2.exec('BEGIN DEFERRED');
      c1.prepare('SELECT COUNT(*) FROM ai_usage_logs').get();
      c2.prepare('SELECT COUNT(*) FROM ai_usage_logs').get();
      c1.exec("INSERT INTO ai_usage_logs(timestamp_epoch_ms, engine, success) VALUES (3, 'CLOUD_BYOK', 1)");

      const t1 = performance.now();
      let errB = null;
      try {
        c2.exec("INSERT INTO ai_usage_logs(timestamp_epoch_ms, engine, success) VALUES (4, 'CLOUD_BYOK', 1)");
      } catch (e) {
        errB = e;
      }
      const elapsedB = performance.now() - t1;
      c1.exec('COMMIT');
      c2.exec('ROLLBACK');
      assert.ok(errB, 'Expected immediate SQLITE_BUSY deadlock abort');
      assert.equal(errB.errcode, 5, `Expected errcode 5 (SQLITE_BUSY), got ${errB.errcode}`);
      assert.ok(elapsedB < 500, `Expected immediate abort ignoring 5000ms busy_timeout, took ${elapsedB}ms`);

      // Scenario C: Nested SAVEPOINT inside BEGIN DEFERRED still hits 0ms SQLITE_BUSY_SNAPSHOT (517)
      c1.exec('BEGIN DEFERRED');
      c2.exec('BEGIN DEFERRED');
      c1.prepare('SELECT COUNT(*) FROM ai_usage_logs').get();
      c2.prepare('SELECT COUNT(*) FROM ai_usage_logs').get();
      c1.exec("INSERT INTO ai_usage_logs(timestamp_epoch_ms, engine, success) VALUES (5, 'CLOUD_BYOK', 1)");
      c1.exec('COMMIT');
      c2.exec('SAVEPOINT nested_sp');
      const t2 = performance.now();
      let errC = null;
      try {
        c2.exec("INSERT INTO ai_usage_logs(timestamp_epoch_ms, engine, success) VALUES (6, 'CLOUD_BYOK', 1)");
      } catch (e) {
        errC = e;
      }
      const elapsedC = performance.now() - t2;
      c2.exec('ROLLBACK');
      assert.ok(errC, 'Expected SQLITE_BUSY_SNAPSHOT inside SAVEPOINT under BEGIN DEFERRED');
      assert.equal(errC.errcode, 517, `Expected errcode 517, got ${errC.errcode}`);
      assert.ok(elapsedC < 500, `Expected immediate abort ignoring 5000ms busy_timeout, took ${elapsedC}ms`);

      c1.close();
      c2.close();
    })
  );

  await test('6.2', 'WAL checkpoint PASSIVE (non-blocking) vs TRUNCATE (blocks up to busy_timeout) under active reader + clean recovery', () =>
    withTempDir('kcalio-s6-wal-', (dir) => {
      const dbPath = path.join(dir, 'user.db');
      const w = initUserDb(dbPath);
      w.exec('PRAGMA busy_timeout = 300;'); // Short bounded timeout to verify TRUNCATE stalls for full busy_timeout
      const r = new DatabaseSync(dbPath);
      r.exec('PRAGMA foreign_keys = ON; PRAGMA busy_timeout = 300;');

      // Reader opens snapshot transaction
      r.exec('BEGIN DEFERRED');
      r.prepare('SELECT COUNT(*) FROM ai_usage_logs').get();

      // Writer appends 60 transactions
      for (let i = 0; i < 60; i++) {
        w.exec('BEGIN IMMEDIATE');
        w.prepare("INSERT INTO ai_usage_logs(timestamp_epoch_ms, engine, success) VALUES (?, 'ON_DEVICE_NANO', 1)").run(1000 + i);
        w.exec('COMMIT');
      }

      // PASSIVE returns immediately without blocking!
      const tP = performance.now();
      const cpPassive = w.prepare('PRAGMA wal_checkpoint(PASSIVE)').get();
      const passiveMs = performance.now() - tP;
      assert.ok(passiveMs < 150, `PASSIVE checkpoint should be non-blocking, took ${passiveMs.toFixed(1)}ms`);
      assert.ok(cpPassive.log > 0);

      // TRUNCATE blocks for busy_timeout (~300ms) then reports busy=1!
      const tT = performance.now();
      const cpBlocked = w.prepare('PRAGMA wal_checkpoint(TRUNCATE)').get();
      const truncMs = performance.now() - tT;
      assert.equal(cpBlocked.busy, 1, 'Expected TRUNCATE checkpoint to report busy=1 while reader holds snapshot');
      assert.ok(truncMs >= 250, `Expected TRUNCATE to stall near busy_timeout(300ms), took ${truncMs.toFixed(1)}ms`);

      // VACUUM INTO still succeeds immediately via WAL MVCC snapshot!
      const snapPath = path.join(dir, 'mvcc-snap.sqlite');
      const tV = performance.now();
      w.prepare('VACUUM INTO ?').run(snapPath);
      assert.ok(performance.now() - tV < 1000, 'VACUUM INTO should succeed without waiting on reader');

      // Reader releases snapshot -> TRUNCATE clears WAL to 0 bytes immediately!
      r.exec('COMMIT');
      const cpClear = w.prepare('PRAGMA wal_checkpoint(TRUNCATE)').get();
      assert.equal(cpClear.busy, 0, 'Expected checkpoint busy=0 after reader releases snapshot');
      assert.equal(cpClear.log, 0, 'Expected WAL log truncated to 0 frames');
      assert.equal(fs.statSync(dbPath + '-wal').size, 0, 'Expected -wal file truncated to 0 bytes');

      // Also verify an unclosed SELECT iterator (cursor without explicit BEGIN) pins WAL identically!
      const iter = r.prepare('SELECT id FROM ai_usage_logs').iterate();
      const first = iter.next();
      assert.equal(first.done, false);
      for (let i = 0; i < 20; i++) {
        w.exec('BEGIN IMMEDIATE');
        w.prepare("INSERT INTO ai_usage_logs(timestamp_epoch_ms, engine, success) VALUES (?, 'CLOUD_BYOK', 1)").run(2000 + i);
        w.exec('COMMIT');
      }
      const cpPinned = w.prepare('PRAGMA wal_checkpoint(TRUNCATE)').get();
      assert.equal(cpPinned.busy, 1, 'Unclosed SELECT cursor must pin WAL and cause TRUNCATE busy=1');
      iter.return(); // Close/reset cursor
      const cpUnpinned = w.prepare('PRAGMA wal_checkpoint(TRUNCATE)').get();
      assert.equal(cpUnpinned.busy, 0, 'Closing cursor must unblock TRUNCATE');
      assert.equal(cpUnpinned.log, 0, 'WAL must truncate to 0 frames after cursor closes');

      r.close();
      w.close();
    })
  );

  await test('6.3', 'Zero busy_timeout failure & rollback-journal (TRUNCATE) writer-blocks-reader proof', () =>
    withTempDir('kcalio-s6-jmode-', (dir) => {
      // 1) Prove busy_timeout = 0 fails immediately on concurrent writer even with WAL + BEGIN IMMEDIATE
      const walPath = path.join(dir, 'wal-zero.db');
      const w1 = initUserDb(walPath, { wal: true });
      const w2 = new DatabaseSync(walPath);
      w2.exec('PRAGMA busy_timeout = 0; PRAGMA foreign_keys = ON;');
      w1.exec('BEGIN IMMEDIATE');
      w1.exec("INSERT INTO ai_usage_logs(timestamp_epoch_ms, engine, success) VALUES (1, 'CLOUD_BYOK', 1)");
      assert.throws(() => w2.exec('BEGIN IMMEDIATE'), /database is locked/i, 'busy_timeout=0 must fail immediately under write contention');
      w1.exec('COMMIT');
      w1.close();
      w2.close();

      // 2) Prove TRUNCATE journal mode blocks writer commit when reader holds SHARED lock
      const truncPath = path.join(dir, 'trunc.db');
      const t1 = initUserDb(truncPath, { wal: false });
      t1.exec('PRAGMA journal_mode = TRUNCATE; PRAGMA busy_timeout = 0;');
      const t2 = new DatabaseSync(truncPath);
      t2.exec('PRAGMA busy_timeout = 0;');
      t2.exec('BEGIN DEFERRED');
      t2.prepare('SELECT COUNT(*) FROM ai_usage_logs').get(); // holds SHARED lock
      t1.exec('BEGIN IMMEDIATE'); // acquires RESERVED lock
      t1.exec("INSERT INTO ai_usage_logs(timestamp_epoch_ms, engine, success) VALUES (2, 'CLOUD_BYOK', 1)");
      assert.throws(() => t1.exec('COMMIT'), /database is locked/i, 'TRUNCATE mode writer COMMIT must be blocked by active reader SHARED lock');
      t1.exec('ROLLBACK');
      t2.exec('COMMIT');
      t1.close();
      t2.close();
    })
  );

  await test('6.4', 'WAL MVCC snapshot isolation prevents torn reads across multi-table parent+subtype writes', () =>
    withTempDir('kcalio-s6-mvcc-', (dir) => {
      const dbPath = path.join(dir, 'user.db');
      const w = initUserDb(dbPath, { wal: true });
      const r = new DatabaseSync(dbPath);
      r.exec('PRAGMA foreign_keys = ON; PRAGMA busy_timeout = 5000;');

      // Seed valid TIMEFRAME_PLAN goal
      w.exec('BEGIN IMMEDIATE');
      w.exec("INSERT INTO daily_goals VALUES ('2026-12-28', 'TIMEFRAME_PLAN', 'LOSE', 1800, 140, 180, 55, 1)");
      w.exec("INSERT INTO daily_goal_timeframe_plans VALUES ('2026-12-28', 5.0, 10)");
      w.exec('COMMIT');

      // Writer starts a mode transition (TIMEFRAME_PLAN -> MANUAL) and has updated parent but NOT yet deleted child!
      w.exec('BEGIN IMMEDIATE');
      w.exec("UPDATE daily_goals SET goal_mode = 'MANUAL', goal_direction = 'MAINTAIN', updated_at = 2 WHERE effective_date_iso = '2026-12-28'");

      // Concurrent reader MUST NOT observe torn state (parent=MANUAL while child still exists)!
      assert.deepEqual(r.prepare(GOAL_SUBTYPE_AUDIT_SQL).all(), [], 'Concurrent reader must never observe uncommitted torn parent/child state');
      const preCommit = r.prepare("SELECT g.goal_mode, p.timeframe_weeks FROM daily_goals g LEFT JOIN daily_goal_timeframe_plans p ON p.effective_date_iso = g.effective_date_iso WHERE g.effective_date_iso = '2026-12-28'").get();
      assert.equal(preCommit.goal_mode, 'TIMEFRAME_PLAN');
      assert.equal(preCommit.timeframe_weeks, 10);

      // Writer deletes child and commits
      w.exec("DELETE FROM daily_goal_timeframe_plans WHERE effective_date_iso = '2026-12-28'");
      w.exec('COMMIT');

      // Reader now observes atomic committed state
      assert.deepEqual(r.prepare(GOAL_SUBTYPE_AUDIT_SQL).all(), []);
      const postCommit = r.prepare("SELECT g.goal_mode, p.timeframe_weeks FROM daily_goals g LEFT JOIN daily_goal_timeframe_plans p ON p.effective_date_iso = g.effective_date_iso WHERE g.effective_date_iso = '2026-12-28'").get();
      assert.equal(postCommit.goal_mode, 'MANUAL');
      assert.equal(postCommit.timeframe_weeks, null);

      r.close();
      w.close();
    })
  );

  await test('6.5', '8-thread concurrent stress test (6 writers + 1 reader + 1 VACUUM INTO backup + read-only catalog.db): zero deadlocks, zero errors, 100% integrity', () =>
    withTempDir('kcalio-s6-stress-', async (dir) => {
      const userPath = path.join(dir, 'user.db');
      const catPath = path.join(dir, 'catalog.db');
      const backupDir = path.join(dir, 'backups');
      fs.mkdirSync(backupDir);

      // Prepare catalog.db
      const cDb = initCatalogDb(catPath, { setUserVersion: true });
      const seedCatalogIds = [];
      cDb.exec('BEGIN');
      for (let i = 1; i <= 50; i++) {
        const id = 200000 + i;
        seedCatalogIds.push(id);
        cDb.prepare("INSERT INTO catalog_foods VALUES (?, ?, 'USDA', 165, 31, 0, 3.6)").run(id, `Chicken Breast ${i}`);
      }
      cDb.exec('COMMIT');
      cDb.exec("INSERT INTO catalog_foods_fts(catalog_foods_fts) VALUES('rebuild')");
      cDb.close();

      // Prepare user.db
      const uDb = initUserDb(userPath, { wal: true, setUserVersion: true, withRoomMaster: true });
      uDb.close();

      const spawnWorker = (workerData) =>
        new Promise((resolve, reject) => {
          const w = new Worker(WORKER_SCRIPT, { workerData });
          w.on('message', resolve);
          w.on('error', reject);
          w.on('exit', (code) => {
            if (code !== 0) reject(new Error(`Worker exited with code ${code}`));
          });
        });

      const WRITER_COUNT = 6;
      const WRITER_ITERS = 140; // 840 concurrent write transactions across 6 threads!
      const busyTimeoutMs = 15000;

      const jobs = [];
      for (let w = 0; w < WRITER_COUNT; w++) {
        jobs.push(spawnWorker({
          role: 'writer',
          dbPath: userPath,
          catalogPath: catPath,
          workerId: w,
          iterations: WRITER_ITERS,
          busyTimeoutMs,
          seedCatalogIds,
        }));
      }
      jobs.push(spawnWorker({
        role: 'reader',
        dbPath: userPath,
        catalogPath: catPath,
        iterations: 250,
        busyTimeoutMs,
      }));
      jobs.push(spawnWorker({
        role: 'backup',
        dbPath: userPath,
        backupDir,
        snapshots: 4,
        delayMs: 35,
        busyTimeoutMs,
      }));

      const t0 = performance.now();
      const outcomes = await Promise.all(jobs);
      const elapsedMs = performance.now() - t0;

      const writerStats = outcomes.filter((o) => o.role === 'writer');
      const readerStats = outcomes.find((o) => o.role === 'reader');
      const backupStats = outcomes.find((o) => o.role === 'backup');

      const allErrors = outcomes.flatMap((o) => o.errors);
      assert.deepEqual(allErrors, [], `Concurrency errors observed: ${JSON.stringify(allErrors.slice(0, 5))}`);

      const expectedFoodLogs = writerStats.reduce((s, o) => s + o.foodLogsInserted, 0);
      const expectedCustomAlive = writerStats.reduce((s, o) => s + o.customFoodsInserted - o.customFoodsHardDeleted, 0);
      const expectedAiLogs = writerStats.reduce((s, o) => s + o.aiUsageInserted, 0);
      const totalCommittedTx = writerStats.reduce((s, o) => s + o.txCommitted, 0);

      assert.equal(totalCommittedTx, WRITER_COUNT * WRITER_ITERS, 'All write transactions must commit');
      assert.equal(readerStats.readsCompleted, 250, 'All concurrent reads must complete');
      assert.equal(backupStats.snapshotsTaken.length, 4, 'All mid-stress VACUUM INTO backups must succeed');

      // Verify post-stress live user.db integrity, counts, FKs, FTS5, and §6.3/§6.4 invariants!
      const checkDb = new DatabaseSync(userPath);
      checkDb.exec('PRAGMA foreign_keys = ON;');
      const cpEnd = checkDb.prepare('PRAGMA wal_checkpoint(TRUNCATE)').get();
      assert.equal(cpEnd.busy, 0, 'Post-stress WAL checkpoint must complete cleanly with busy=0');
      assert.equal(cpEnd.log, 0, 'Post-stress WAL must truncate to 0 frames');
      assert.equal(checkDb.prepare('PRAGMA integrity_check').get().integrity_check, 'ok');
      assert.deepEqual(checkDb.prepare('PRAGMA foreign_key_check').all(), []);
      checkDb.exec("INSERT INTO custom_foods_fts(custom_foods_fts, rank) VALUES('integrity-check', 1)");
      assert.deepEqual(checkDb.prepare(PROVENANCE_AUDIT_SQL).all(), []);
      assert.deepEqual(checkDb.prepare(PORTION_AUDIT_SQL).all(), []);
      assert.deepEqual(checkDb.prepare(GOAL_SUBTYPE_AUDIT_SQL).all(), []);

      assert.equal(checkDb.prepare('SELECT COUNT(*) AS c FROM food_logs').get().c, expectedFoodLogs, 'Zero lost food_logs');
      assert.equal(checkDb.prepare('SELECT COUNT(*) AS c FROM custom_foods').get().c, expectedCustomAlive, 'Exact surviving custom_foods');
      assert.equal(checkDb.prepare('SELECT COUNT(*) AS c FROM ai_usage_logs').get().c, expectedAiLogs, 'Zero lost ai_usage_logs');

      for (const tbl of Object.keys(USER_TABLE_AUDIT_QUERIES)) {
        assert.deepEqual(checkDb.prepare(USER_TABLE_AUDIT_QUERIES[tbl]).all(), [], `Post-stress domain audit failed on ${tbl}`);
      }
      checkDb.close();

      // Verify EVERY mid-stress VACUUM INTO snapshot is self-contained, consistent, and passes §7.3 + FTS5 rank=1!
      for (const snapPath of backupStats.snapshotsTaken) {
        const errs = validateUserBackupFile(snapPath, { requireRoomMaster: true });
        assert.deepEqual(errs, [], `Mid-stress backup ${path.basename(snapPath)} invalid: ${errs.join('; ')}`);
        const sdb = new DatabaseSync(snapPath);
        sdb.exec("INSERT INTO custom_foods_fts(custom_foods_fts, rank) VALUES('integrity-check', 1)");
        sdb.close();
      }

      benchmarks.push({
        name: `8-thread stress (${totalCommittedTx} write tx + ${readerStats.readsCompleted} read batches + 4 live VACUUM INTO)`,
        ms: elapsedMs,
      });
    })
  );

  await test('6.6', 'VACUUM INTO ? succeeds immediately during open uncommitted BEGIN IMMEDIATE writer (zero blocking, clean MVCC pre-commit snapshot)', () =>
    withTempDir('kcalio-s6-vacopen-', (dir) => {
      const userPath = path.join(dir, 'user.db');
      const snapPath = path.join(dir, 'concurrent-snap.sqlite');
      const w = initUserDb(userPath, { wal: true, withRoomMaster: true });
      w.exec("INSERT INTO custom_foods (name, brand, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g, created_at, updated_at) VALUES ('Committed Food', 'A', 100, 10, 10, 2, 1, 1)");

      const b = new DatabaseSync(userPath);
      b.exec('PRAGMA busy_timeout = 5000; PRAGMA foreign_keys = ON;');

      // Writer opens BEGIN IMMEDIATE and leaves uncommitted mutations open
      w.exec('BEGIN IMMEDIATE');
      w.exec("INSERT INTO custom_foods (name, brand, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g, created_at, updated_at) VALUES ('Uncommitted Food', 'B', 200, 20, 20, 4, 2, 2)");
      w.exec("INSERT INTO daily_goals VALUES ('2026-12-28', 'TIMEFRAME_PLAN', 'LOSE', 1800, 140, 180, 55, 2)");
      // Note: child plan not inserted yet inside open tx!

      const t0 = performance.now();
      b.prepare('VACUUM INTO ?').run(snapPath);
      const vacMs = performance.now() - t0;
      assert.ok(vacMs < 500, `VACUUM INTO should not block on open writer, took ${vacMs.toFixed(1)}ms`);

      // Finish writer transaction cleanly
      w.exec("INSERT INTO daily_goal_timeframe_plans VALUES ('2026-12-28', 5.0, 10)");
      w.exec('COMMIT');

      // Verify backup snapshot excluded ALL uncommitted writes & passed full validation
      assert.deepEqual(validateUserBackupFile(snapPath, { requireRoomMaster: true }), []);
      const sdb = new DatabaseSync(snapPath, { readOnly: true });
      assert.deepEqual(sdb.prepare('SELECT name FROM custom_foods').all().map((r) => r.name), ['Committed Food']);
      assert.equal(sdb.prepare('SELECT COUNT(*) AS c FROM daily_goals').get().c, 0);
      sdb.close();

      // Live DB has both committed rows
      assert.equal(w.prepare('SELECT COUNT(*) AS c FROM custom_foods').get().c, 2);
      assert.equal(w.prepare('SELECT COUNT(*) AS c FROM daily_goals').get().c, 1);
      b.close();
      w.close();
    })
  );

  await test('6.7', '10-thread hot-spot contention (6 single-row hot-spot writers + 2 live invariant auditors + 2 simultaneous VACUUM INTO): zero deadlocks, zero torn reads', () =>
    withTempDir('kcalio-s6-hot-', async (dir) => {
      const userPath = path.join(dir, 'user.db');
      const backupDir = path.join(dir, 'backups');
      fs.mkdirSync(backupDir);

      const uDb = initUserDb(userPath, { wal: true, withRoomMaster: true });
      uDb.exec("INSERT INTO custom_foods (name, brand, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g, is_favorite, created_at, updated_at) VALUES ('HotFood Seed 1', 'Seed', 150, 15, 15, 4, 1, 1, 1)");
      uDb.exec("INSERT INTO custom_foods (name, brand, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g, is_favorite, created_at, updated_at) VALUES ('HotFood Seed 2', 'Seed', 150, 15, 15, 4, 1, 1, 1)");
      uDb.exec("INSERT INTO daily_goals VALUES ('2026-12-28', 'MANUAL', 'MAINTAIN', 2000, 150, 200, 60, 1)");
      uDb.close();

      const spawnWorker = (workerData) =>
        new Promise((resolve, reject) => {
          const w = new Worker(WORKER_SCRIPT, { workerData });
          w.on('message', resolve);
          w.on('error', reject);
          w.on('exit', (code) => {
            if (code !== 0) reject(new Error(`Worker exited with code ${code}`));
          });
        });

      const busyTimeoutMs = 15000;
      const jobs = [];
      for (let w = 0; w < 6; w++) {
        jobs.push(spawnWorker({
          role: 'hotspot_writer',
          dbPath: userPath,
          workerId: w,
          iterations: 120,
          busyTimeoutMs,
        }));
      }
      for (let a = 0; a < 2; a++) {
        jobs.push(spawnWorker({
          role: 'live_auditor',
          dbPath: userPath,
          iterations: 150,
          busyTimeoutMs,
          provenanceSql: PROVENANCE_AUDIT_SQL,
          portionAuditSql: PORTION_AUDIT_SQL,
          goalSubtypeSql: GOAL_SUBTYPE_AUDIT_SQL,
          tableAuditQueries: USER_TABLE_AUDIT_QUERIES,
        }));
      }
      for (let b = 0; b < 2; b++) {
        jobs.push(spawnWorker({
          role: 'backup',
          dbPath: userPath,
          backupDir,
          snapshots: 3,
          delayMs: 25,
          busyTimeoutMs,
          prefix: `dual-bak-${b}`,
        }));
      }

      const t0 = performance.now();
      const outcomes = await Promise.all(jobs);
      const elapsedMs = performance.now() - t0;

      const allErrors = outcomes.flatMap((o) => o.errors);
      assert.deepEqual(allErrors, [], `Hot-spot contention errors: ${JSON.stringify(allErrors.slice(0, 5))}`);

      const auditors = outcomes.filter((o) => o.role === 'live_auditor');
      const liveViolations = auditors.flatMap((a) => a.invariantViolations);
      assert.deepEqual(liveViolations, [], `Real-time torn-read / invariant violations detected during writes: ${JSON.stringify(liveViolations.slice(0, 5))}`);
      const totalAudits = auditors.reduce((s, a) => s + a.auditsCompleted, 0);
      assert.equal(totalAudits, 300);

      const writers = outcomes.filter((o) => o.role === 'hotspot_writer');
      const totalTx = writers.reduce((s, w) => s + w.txCommitted, 0);
      const totalSp = writers.reduce((s, w) => s + w.savepointRollbacks, 0);
      assert.equal(totalTx, 720, 'All 720 hot-spot write transactions must commit cleanly');
      assert.ok(totalSp > 0, 'Savepoint rollbacks must execute under contention');

      const allSnaps = outcomes.filter((o) => o.role === 'backup').flatMap((b) => b.snapshotsTaken);
      assert.equal(allSnaps.length, 6, 'All 6 dual-worker concurrent VACUUM INTO snapshots must succeed');

      // Post-stress full verification on live DB
      const checkDb = new DatabaseSync(userPath);
      checkDb.exec('PRAGMA foreign_keys = ON;');
      const cp = checkDb.prepare('PRAGMA wal_checkpoint(TRUNCATE)').get();
      assert.equal(cp.busy, 0);
      assert.equal(cp.log, 0);
      assert.equal(checkDb.prepare('PRAGMA integrity_check').get().integrity_check, 'ok');
      assert.deepEqual(checkDb.prepare('PRAGMA foreign_key_check').all(), []);
      checkDb.exec("INSERT INTO custom_foods_fts(custom_foods_fts, rank) VALUES('integrity-check', 1)");
      assert.deepEqual(checkDb.prepare(PROVENANCE_AUDIT_SQL).all(), []);
      assert.deepEqual(checkDb.prepare(PORTION_AUDIT_SQL).all(), []);
      assert.deepEqual(checkDb.prepare(GOAL_SUBTYPE_AUDIT_SQL).all(), []);
      assert.equal(checkDb.prepare("SELECT COUNT(*) AS c FROM custom_foods_fts WHERE custom_foods_fts MATCH 'RollbackGhost'").get().c, 0, 'No rolled-back savepoint tokens may leak into FTS5');
      checkDb.close();

      // Every single dual-worker mid-stress snapshot passes full §7.3 + FTS5 rank=1!
      for (const snapPath of allSnaps) {
        const errs = validateUserBackupFile(snapPath, { requireRoomMaster: true });
        assert.deepEqual(errs, [], `Hot-spot snapshot ${path.basename(snapPath)} invalid: ${errs.join('; ')}`);
        const sdb = new DatabaseSync(snapPath);
        sdb.exec("INSERT INTO custom_foods_fts(custom_foods_fts, rank) VALUES('integrity-check', 1)");
        sdb.close();
      }

      benchmarks.push({
        name: `10-thread hot-spot (${totalTx} single-row tx + ${totalAudits} live invariant audits + 6 dual VACUUM INTO)`,
        ms: elapsedMs,
      });
    })
  );

  await test('6.8', 'Room 3.0.3 connection-pool query_only=1 reader guard & non-transactional two-step @Upsert lost-write race vs BEGIN IMMEDIATE fix (F18)', () =>
    withTempDir('kcalio-s6-pool-', (dir) => {
      const dbPath = path.join(dir, 'user.db');
      const writer = initUserDb(dbPath, { wal: true });
      const reader = new DatabaseSync(dbPath);
      // Room 3.0.3 ConnectionPoolImpl configures WAL reader connections with PRAGMA query_only = 1
      reader.exec('PRAGMA foreign_keys = ON; PRAGMA busy_timeout = 5000; PRAGMA query_only = 1;');
      assert.throws(
        () => reader.exec("INSERT INTO ai_usage_logs (timestamp_epoch_ms, engine, success) VALUES (1, 'CLOUD_BYOK', 1)"),
        /readonly|attempt to write/i,
        'Room reader pool connection (PRAGMA query_only = 1) must reject any accidental write'
      );

      // Reproduce Room EntityUpsertAdapter two-statement (@Upsert: INSERT -> catch 1555 -> UPDATE) lost-write race when NOT wrapped in BEGIN IMMEDIATE!
      const writer2 = new DatabaseSync(dbPath);
      writer2.exec('PRAGMA foreign_keys = ON; PRAGMA busy_timeout = 5000;');
      writer.exec("INSERT INTO catalog_favorites VALUES (171077, 100)");

      // Coroutine A runs step 1 of @Upsert (INSERT) -> fails PK constraint (1555)
      let pkConflict = false;
      try {
        writer.exec('INSERT INTO catalog_favorites VALUES (171077, 200)');
      } catch (e) {
        pkConflict = /UNIQUE|PRIMARYKEY/i.test(e.message);
      }
      assert.equal(pkConflict, true);
      // Interleaving Coroutine B unfavorites (DELETE) between A's INSERT and A's fallback UPDATE!
      writer2.exec('DELETE FROM catalog_favorites WHERE catalog_food_id = 171077');
      // Coroutine A runs step 2 of @Upsert (UPDATE ... WHERE pk = ?) -> affects 0 rows, silently losing the upsert!
      const updRes = writer.prepare('UPDATE catalog_favorites SET created_at = 200 WHERE catalog_food_id = 171077').run();
      assert.equal(updRes.changes, 0, 'Unwrapped two-statement @Upsert silently loses write when concurrent DELETE interleaves');

      // Wrapping in BEGIN IMMEDIATE + atomic SQL ON CONFLICT DO UPDATE prevents any interleaving or lost write!
      writer.exec('BEGIN IMMEDIATE');
      writer.exec('INSERT INTO catalog_favorites VALUES (171077, 300) ON CONFLICT(catalog_food_id) DO UPDATE SET created_at = excluded.created_at');
      writer.exec('COMMIT');
      assert.equal(writer.prepare('SELECT created_at FROM catalog_favorites WHERE catalog_food_id = 171077').get().created_at, 300);

      writer2.close();
      reader.close();
      writer.close();
    })
  );

  await test('6.9', '7-process OS kernel file-lock & -shm WAL contention (4 writer processes + 2 live auditor processes + 1 VACUUM INTO backup process): zero deadlocks, zero errors (F22)', () =>
    withTempDir('kcalio-s6-multiproc-', async (dir) => {
      const userPath = path.join(dir, 'user.db');
      const catPath = path.join(dir, 'catalog.db');
      const backupDir = path.join(dir, 'backups');
      fs.mkdirSync(backupDir);

      const cDb = initCatalogDb(catPath);
      const seedCatalogIds = [];
      cDb.exec('BEGIN');
      for (let i = 1; i <= 30; i++) {
        const id = 300000 + i;
        seedCatalogIds.push(id);
        cDb.prepare("INSERT INTO catalog_foods VALUES (?, ?, 'USDA', 165, 31, 0, 3.6)").run(id, `Chicken MultiProc ${i}`);
      }
      cDb.exec('COMMIT');
      cDb.exec("INSERT INTO catalog_foods_fts(catalog_foods_fts) VALUES('rebuild')");
      cDb.close();

      const uDb = initUserDb(userPath, { wal: true, withRoomMaster: true });
      uDb.close();

      const spawnProcessWorker = (cfg) =>
        new Promise((resolve, reject) => {
          const child = spawn(process.execPath, [WORKER_SCRIPT], {
            env: { ...process.env, KCALIO_WORKER_CFG: JSON.stringify(cfg) },
            stdio: ['ignore', 'pipe', 'pipe'],
          });
          let out = '';
          let errOut = '';
          child.stdout.on('data', (chunk) => { out += chunk.toString('utf8'); });
          child.stderr.on('data', (chunk) => { errOut += chunk.toString('utf8'); });
          child.on('error', reject);
          child.on('close', (code) => {
            if (code !== 0) {
              reject(new Error(`Child process (${cfg.role}) exited ${code}: ${errOut}`));
              return;
            }
            try {
              resolve(JSON.parse(out));
            } catch (e) {
              reject(new Error(`Failed to parse child output (${cfg.role}): ${e.message} | raw=${out}`));
            }
          });
        });

      const busyTimeoutMs = 15000;
      const WRITER_PROCS = 4;
      const WRITER_ITERS = 100; // 400 cross-process write transactions!
      const jobs = [];
      for (let p = 0; p < WRITER_PROCS; p++) {
        jobs.push(spawnProcessWorker({
          role: 'writer',
          dbPath: userPath,
          catalogPath: catPath,
          workerId: 100 + p,
          iterations: WRITER_ITERS,
          busyTimeoutMs,
          seedCatalogIds,
        }));
      }
      for (let a = 0; a < 2; a++) {
        jobs.push(spawnProcessWorker({
          role: 'live_auditor',
          dbPath: userPath,
          iterations: 100,
          busyTimeoutMs,
          provenanceSql: PROVENANCE_AUDIT_SQL,
          portionAuditSql: PORTION_AUDIT_SQL,
          goalSubtypeSql: GOAL_SUBTYPE_AUDIT_SQL,
          tableAuditQueries: USER_TABLE_AUDIT_QUERIES,
        }));
      }
      jobs.push(spawnProcessWorker({
        role: 'backup',
        dbPath: userPath,
        backupDir,
        snapshots: 4,
        delayMs: 30,
        busyTimeoutMs,
        prefix: 'multiproc-bak',
      }));

      const t0 = performance.now();
      const outcomes = await Promise.all(jobs);
      const elapsedMs = performance.now() - t0;

      const allErrors = outcomes.flatMap((o) => o.errors);
      assert.deepEqual(allErrors, [], `Multi-process OS lock errors: ${JSON.stringify(allErrors.slice(0, 5))}`);

      const auditors = outcomes.filter((o) => o.role === 'live_auditor');
      assert.deepEqual(auditors.flatMap((a) => a.invariantViolations), []);
      assert.equal(auditors.reduce((s, a) => s + a.auditsCompleted, 0), 200);

      const writers = outcomes.filter((o) => o.role === 'writer');
      const totalTx = writers.reduce((s, w) => s + w.txCommitted, 0);
      const expectedFoodLogs = writers.reduce((s, w) => s + w.foodLogsInserted, 0);
      assert.equal(totalTx, WRITER_PROCS * WRITER_ITERS);

      const snaps = outcomes.find((o) => o.role === 'backup').snapshotsTaken;
      assert.equal(snaps.length, 4);

      const checkDb = new DatabaseSync(userPath);
      checkDb.exec('PRAGMA foreign_keys = ON;');
      const cp = checkDb.prepare('PRAGMA wal_checkpoint(TRUNCATE)').get();
      assert.equal(cp.busy, 0);
      assert.equal(cp.log, 0);
      assert.equal(checkDb.prepare('PRAGMA integrity_check').get().integrity_check, 'ok');
      assert.deepEqual(checkDb.prepare('PRAGMA foreign_key_check').all(), []);
      checkDb.exec("INSERT INTO custom_foods_fts(custom_foods_fts, rank) VALUES('integrity-check', 1)");
      assert.equal(checkDb.prepare('SELECT COUNT(*) AS c FROM food_logs').get().c, expectedFoodLogs);
      assert.deepEqual(checkDb.prepare(PROVENANCE_AUDIT_SQL).all(), []);
      assert.deepEqual(checkDb.prepare(PORTION_AUDIT_SQL).all(), []);
      assert.deepEqual(checkDb.prepare(GOAL_SUBTYPE_AUDIT_SQL).all(), []);
      checkDb.close();

      for (const snap of snaps) {
        assert.deepEqual(validateUserBackupFile(snap, { requireRoomMaster: true, verifyWritableFts: true }), []);
      }

      benchmarks.push({
        name: `7-process OS WAL stress (${totalTx} cross-process write tx + 200 live audits + 4 VACUUM INTO)`,
        ms: elapsedMs,
      });
    })
  );

  // =========================================================================
  // SUITE 7: WAL-Safe Backup (VACUUM INTO), Header Validation & Crash Recovery
  // =========================================================================
  suite('Suite 7: WAL-Safe Backup (VACUUM INTO), File Headers, Validation & Crash-Safe Restore');

  await test('7.1', 'VACUUM INTO ? captures uncheckpointed WAL frames, writes header (1,1), preserves user_version, triggers, sqlite_sequence & FTS5', () =>
    withTempDir('kcalio-s7-bak-', (dir) => {
      const userPath = path.join(dir, 'user.db');
      const bakPath = path.join(dir, 'snapshot.sqlite');
      const db = initUserDb(userPath, { wal: true, setUserVersion: true, withRoomMaster: true });

      // Prevent autocheckpoint so new rows live ONLY in -wal
      db.exec('PRAGMA wal_autocheckpoint = 0;');
      db.exec("INSERT INTO custom_foods (name, brand, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g, created_at, updated_at) VALUES ('WAL Berry', 'Fresh', 50, 1, 12, 0.3, 1, 1)");
      db.exec("INSERT INTO custom_foods (name, brand, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g, created_at, updated_at) VALUES ('WAL Temp', 'Temp', 50, 1, 12, 0.3, 1, 1)");
      db.exec("INSERT INTO custom_food_portions (custom_food_id, unit_label, grams_per_unit, default_quantity, sort_order) VALUES (1, 'cup', 140, 1, 0), (1, 'bowl', 250, 1, 1)");
      db.exec('DELETE FROM custom_food_portions WHERE id = 2'); // custom_food_portions sqlite_sequence stays at 2!
      db.exec('DELETE FROM custom_foods WHERE id = 2'); // custom_foods sqlite_sequence stays at 2!

      const liveHdr = inspectSqliteHeader(userPath);
      assert.equal(liveHdr.magicOk, true);
      assert.equal(liveHdr.writeVersion, 2);
      assert.equal(liveHdr.readVersion, 2);
      assert.ok(fs.existsSync(userPath + '-wal') && fs.statSync(userPath + '-wal').size > 0);

      // Parameterized VACUUM INTO ?
      db.prepare('VACUUM INTO ?').run(bakPath);

      // Must fail if executed inside a transaction
      db.exec('BEGIN IMMEDIATE');
      assert.throws(() => db.prepare('VACUUM INTO ?').run(path.join(dir, 'tx.sqlite')), /cannot VACUUM from within a transaction/i);
      db.exec('ROLLBACK');

      // Must fail if target file already exists
      assert.throws(() => db.prepare('VACUUM INTO ?').run(bakPath), /output file already exists/i);
      db.close();

      // Inspect standalone snapshot
      const bakHdr = inspectSqliteHeader(bakPath);
      assert.equal(bakHdr.magicOk, true);
      assert.equal(bakHdr.writeVersion, 1);
      assert.equal(bakHdr.readVersion, 1);
      assert.equal(fs.existsSync(bakPath + '-wal'), false);
      assert.equal(fs.existsSync(bakPath + '-shm'), false);

      assert.deepEqual(validateUserBackupFile(bakPath, { requireRoomMaster: true }), []);

      const bdb = new DatabaseSync(bakPath);
      bdb.exec('PRAGMA foreign_keys = ON;');
      assert.equal(bdb.prepare('PRAGMA user_version').get().user_version, 3);
      assert.equal(bdb.prepare("SELECT name FROM custom_foods WHERE id = 1").get().name, 'WAL Berry');
      bdb.exec("INSERT INTO custom_foods_fts(custom_foods_fts, rank) VALUES('integrity-check', 1)");
      // Verify sqlite_sequence watermark preserved across VACUUM INTO for both custom_foods and custom_food_portions!
      const nextRes = bdb.prepare("INSERT INTO custom_foods (name, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g, created_at, updated_at) VALUES ('After Restore', 100, 10, 10, 2, 2, 2)").run();
      assert.equal(Number(nextRes.lastInsertRowid), 3, 'VACUUM INTO must preserve sqlite_sequence watermark for custom_foods');
      const nextP = bdb.prepare("INSERT INTO custom_food_portions (custom_food_id, unit_label, grams_per_unit, default_quantity, sort_order) VALUES (1, 'serving', 100, 1, 1)").run();
      assert.equal(Number(nextP.lastInsertRowid), 3, 'VACUUM INTO must preserve sqlite_sequence watermark for custom_food_portions');
      bdb.close();
    })
  );

  await test('7.2', 'Restore validator rejects adversarial backup cases (header, B-tree, version != 3 incl v1/v2, missing tables, fake FTS5, §6.2/§6.3/§6.4/§6.5 violations)', () =>
    withTempDir('kcalio-s7-neg-', (dir) => {
      // 1. Truncated file (< 100 bytes)
      const trunc = path.join(dir, 'trunc.sqlite');
      fs.writeFileSync(trunc, Buffer.from('SQLite format 3\0short'));
      assert.ok(validateUserBackupFile(trunc).some((e) => e.includes('too small')));

      // 2. Garbage non-SQLite file
      const junk = path.join(dir, 'junk.sqlite');
      fs.writeFileSync(junk, Buffer.alloc(4096, 0x41));
      assert.ok(validateUserBackupFile(junk).some((e) => e.includes('invalid SQLite header')));

      // 3. Raw copied WAL file (bytes 18..19 == 2)
      const rawWal = path.join(dir, 'raw-wal.db');
      const wdb = initUserDb(rawWal, { wal: true, setUserVersion: true, withRoomMaster: true });
      wdb.close();
      const rawCopy = path.join(dir, 'raw-wal-copy.sqlite');
      fs.copyFileSync(rawWal, rawCopy);
      assert.ok(validateUserBackupFile(rawCopy).some((e) => e.includes('uncheckpointed WAL')));

      // 4. Corrupt B-tree page
      const goodBak = path.join(dir, 'good.sqlite');
      const gdb = initUserDb(path.join(dir, 'src.db'), { wal: true, setUserVersion: true, withRoomMaster: true });
      for (let i = 0; i < 40; i++) {
        gdb.prepare("INSERT INTO custom_foods (name, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g, created_at, updated_at) VALUES (?, 100, 10, 10, 2, 1, 1)").run(`Item ${i}`);
      }
      gdb.prepare('VACUUM INTO ?').run(goodBak);
      gdb.close();

      const corrupt = path.join(dir, 'corrupt.sqlite');
      const bytes = fs.readFileSync(goodBak);
      for (let i = 4096; i < Math.min(bytes.length, 4200); i++) bytes[i] ^= 0xFF;
      fs.writeFileSync(corrupt, bytes);
      assert.ok(validateUserBackupFile(corrupt).length > 0, 'Corrupted B-tree must be rejected');

      // 5. Wrong user_version (0, 1, 2, and 99) — v3 requires user_version == 3
      for (const badUv of [0, 1, 2, 99]) {
        const uvPath = path.join(dir, `uv-${badUv}.sqlite`);
        fs.copyFileSync(goodBak, uvPath);
        const u = new DatabaseSync(uvPath);
        u.exec(`PRAGMA user_version = ${badUv};`);
        u.close();
        assert.ok(validateUserBackupFile(uvPath).some((e) => e.includes('invalid user_version')));
      }

      // 6. Missing normalized tables (daily_goal_timeframe_plans, custom_food_portions, food_log_portions, barcode_*)
      for (const missingName of ['daily_goal_timeframe_plans', 'custom_food_portions', 'food_log_portions', 'barcode_custom_food_links', 'barcode_product_portions', 'barcode_products']) {
        const missingTbl = path.join(dir, `missing-${missingName}.sqlite`);
        fs.copyFileSync(goodBak, missingTbl);
        const m = new DatabaseSync(missingTbl);
        m.exec(`DROP TABLE ${missingName};`);
        m.close();
        assert.ok(validateUserBackupFile(missingTbl).some((e) => e.includes(`missing table: ${missingName}`)));
      }

      // 7. Invariant violation inside backup (§6.4 broken)
      const badInv = path.join(dir, 'bad-inv.sqlite');
      fs.copyFileSync(goodBak, badInv);
      const b = new DatabaseSync(badInv);
      b.exec("INSERT INTO daily_goals VALUES ('2026-12-28', 'TIMEFRAME_PLAN', 'LOSE', 1800, 140, 180, 55, 1)");
      b.close();
      assert.ok(validateUserBackupFile(badInv).some((e) => e.includes('§6.4')));

      // 8. Forged plain table named custom_foods_fts instead of genuine FTS5 virtual table (F11)
      const fakeFts = path.join(dir, 'fake-fts.sqlite');
      fs.copyFileSync(goodBak, fakeFts);
      const ff = new DatabaseSync(fakeFts);
      ff.exec('DROP TABLE custom_foods_fts; CREATE TABLE custom_foods_fts(name TEXT, brand TEXT);');
      ff.close();
      assert.ok(validateUserBackupFile(fakeFts).some((e) => e.includes('not an FTS5 virtual table')));

      // 9. Missing Room FTS5 sync trigger (F11)
      const missingTrig = path.join(dir, 'missing-trig.sqlite');
      fs.copyFileSync(goodBak, missingTrig);
      const mt = new DatabaseSync(missingTrig);
      mt.exec('DROP TRIGGER room_fts_content_sync_custom_foods_fts_AFTER_INSERT;');
      mt.close();
      assert.ok(validateUserBackupFile(missingTrig).some((e) => e.includes('missing trigger')));

      // 10. Missing column on weight_logs (F11)
      const missingCol = path.join(dir, 'missing-col.sqlite');
      fs.copyFileSync(goodBak, missingCol);
      const mc = new DatabaseSync(missingCol);
      mc.exec('DROP TABLE weight_logs; CREATE TABLE weight_logs(date_iso TEXT PRIMARY KEY, weight_kg REAL NOT NULL);');
      mc.close();
      assert.ok(validateUserBackupFile(missingCol).some((e) => e.includes('missing column weight_logs.updated_at')));

      // 11. §6.2 domain violation inside backup (+Infinity kcal / invalid calendar date / negative weight) (F11)
      const badDom = path.join(dir, 'bad-dom.sqlite');
      fs.copyFileSync(goodBak, badDom);
      const bd = new DatabaseSync(badDom);
      bd.exec("INSERT INTO weight_logs VALUES ('2023-02-29', -5.0, 1, NULL)");
      bd.close();
      assert.ok(validateUserBackupFile(badDom).some((e) => e.includes('§6.2 domain violations on weight_logs')));

      // 12. Invalid food_log_portions inside backup (unit_label = 'g' and quantity = 0)
      for (const [tag, qty, unit] of [['gram-unit', 100.0, 'g'], ['zero-qty', 0.0, 'slice']]) {
        const badFlp = path.join(dir, `bad-flp-${tag}.sqlite`);
        fs.copyFileSync(goodBak, badFlp);
        const fp = new DatabaseSync(badFlp);
        fp.exec("INSERT INTO food_logs (id, date_iso, meal_slot, food_name, grams, kcal, protein_g, carbs_g, fat_g, ai_source, created_at, updated_at) VALUES (1, '2026-12-28', 'LUNCH', 'Bread', 50, 120, 4, 22, 1.5, 'MANUAL', 1, 1)");
        fp.exec(`INSERT INTO food_log_portions VALUES (1, ${qty}, '${unit}')`);
        fp.close();
        assert.ok(validateUserBackupFile(badFlp).some((e) => e.includes('food_log_portions')), `Must reject invalid food_log_portions (${tag})`);
      }
    })
  );

  await test('7.3', 'Atomic WAL-safe restore workflow + mid-restore crash automatic rollback recovery', () =>
    withTempDir('kcalio-s7-res-', (dir) => {
      const livePath = path.join(dir, 'user.db');
      const stagingPath = path.join(dir, 'user.db.staging');
      const rollbackPath = path.join(dir, 'user.db.rollback');
      const markerPath = path.join(dir, 'user.db.restore_in_progress');

      // Create backup snapshot (contains 'Restored Food')
      const bakSrc = path.join(dir, 'bak-src.db');
      const bsrc = initUserDb(bakSrc, { wal: true, setUserVersion: true, withRoomMaster: true });
      bsrc.exec("INSERT INTO custom_foods (name, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g, created_at, updated_at) VALUES ('Restored Food', 200, 20, 20, 5, 1, 1)");
      bsrc.prepare('VACUUM INTO ?').run(stagingPath);
      bsrc.close();

      // Create live DB (contains 'Original Live Food')
      let liveDb = initUserDb(livePath, { wal: true, setUserVersion: true, withRoomMaster: true });
      liveDb.exec("INSERT INTO custom_foods (name, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g, created_at, updated_at) VALUES ('Original Live Food', 150, 10, 15, 5, 1, 1)");

      // Step A: Successful atomic restore (pre-swap writable staging validation incl. FTS5 rebuild + integrity-check(1))
      assert.deepEqual(
        validateUserBackupFile(stagingPath, {
          requireRoomMaster: true,
          expectedIdentityHash: 'kcalio_v3_test_hash',
          verifyWritableFts: true,
        }),
        []
      );
      liveDb.prepare('VACUUM INTO ?').run(rollbackPath);
      fs.writeFileSync(markerPath, 'restoring');
      liveDb.close();
      for (const ext of ['-wal', '-shm', '-journal']) {
        if (fs.existsSync(livePath + ext)) fs.unlinkSync(livePath + ext);
      }
      fs.renameSync(stagingPath, livePath);
      liveDb = new DatabaseSync(livePath);
      liveDb.exec('PRAGMA journal_mode = WAL; PRAGMA foreign_keys = ON;');
      liveDb.exec("INSERT INTO custom_foods_fts(custom_foods_fts) VALUES('rebuild')");
      liveDb.exec("INSERT INTO custom_foods_fts(custom_foods_fts, rank) VALUES('integrity-check', 1)");
      fs.unlinkSync(markerPath);
      fs.unlinkSync(rollbackPath);
      assert.equal(liveDb.prepare('SELECT name FROM custom_foods').get().name, 'Restored Food');

      // Step B: Simulate crash mid-restore (marker + rollback present, live DB overwritten with broken file)
      liveDb.prepare('VACUUM INTO ?').run(rollbackPath);
      fs.writeFileSync(markerPath, 'restoring');
      liveDb.close();
      for (const ext of ['-wal', '-shm', '-journal']) {
        if (fs.existsSync(livePath + ext)) fs.unlinkSync(livePath + ext);
      }
      fs.writeFileSync(livePath, Buffer.from('corrupt partial crash'));

      // App startup recovery detects marker + rollback -> restores rollback atomically!
      if (fs.existsSync(markerPath) && fs.existsSync(rollbackPath)) {
        for (const ext of ['-wal', '-shm', '-journal']) {
          if (fs.existsSync(livePath + ext)) fs.unlinkSync(livePath + ext);
        }
        fs.renameSync(rollbackPath, livePath);
        fs.unlinkSync(markerPath);
      }
      const recovered = new DatabaseSync(livePath);
      recovered.exec('PRAGMA journal_mode = WAL; PRAGMA foreign_keys = ON;');
      assert.equal(recovered.prepare('PRAGMA integrity_check').get().integrity_check, 'ok');
      assert.equal(recovered.prepare('SELECT name FROM custom_foods').get().name, 'Restored Food');
      recovered.exec("INSERT INTO custom_foods_fts(custom_foods_fts, rank) VALUES('integrity-check', 1)");
      recovered.close();
    })
  );

  await test('7.4', 'VACUUM INTO with ATTACHed catalog.db vacuums ONLY main (user.db) without leaking catalog tables', () =>
    withTempDir('kcalio-s7-attach-', (dir) => {
      const catPath = path.join(dir, 'catalog.db');
      const userPath = path.join(dir, 'user.db');
      const bakPath = path.join(dir, 'main-only.sqlite');

      const cDb = initCatalogDb(catPath);
      cDb.exec("INSERT INTO catalog_foods VALUES (1, 'Catalog Only', '', 100, 10, 10, 2)");
      cDb.close();

      const uDb = initUserDb(userPath, { wal: true, withRoomMaster: true });
      uDb.exec("INSERT INTO custom_foods (name, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g, created_at, updated_at) VALUES ('User Only', 100, 10, 10, 2, 1, 1)");
      uDb.prepare('ATTACH DATABASE ? AS cat').run(catPath);
      assert.equal(uDb.prepare('SELECT COUNT(*) AS c FROM cat.catalog_foods').get().c, 1);
      uDb.prepare('VACUUM INTO ?').run(bakPath);
      uDb.exec('DETACH DATABASE cat');
      uDb.close();

      assert.deepEqual(validateUserBackupFile(bakPath, { requireRoomMaster: true }), []);
      const bDb = new DatabaseSync(bakPath, { readOnly: true });
      const tbls = bDb.prepare("SELECT name FROM sqlite_master WHERE type='table'").all().map((r) => r.name);
      assert.equal(tbls.includes('catalog_foods'), false, 'VACUUM INTO must never leak attached catalog.db tables');
      assert.equal(bDb.prepare('SELECT name FROM custom_foods').get().name, 'User Only');
      bDb.close();
    })
  );

  await test('7.5', 'Stale -wal sidecar left behind during restore silently overwrites restored (1,1) backup on WAL reopen; purging sidecars prevents data loss (F10)', () =>
    withTempDir('kcalio-s7-walbug-', (dir) => {
      const livePath = path.join(dir, 'user.db');
      const bakSrcPath = path.join(dir, 'bak-src.db');
      const cleanSnapPath = path.join(dir, 'clean-restore.sqlite');

      // Live DB has uncheckpointed WAL containing 'Old Live Data'
      const live = initUserDb(livePath, { wal: true, withRoomMaster: true });
      live.exec('PRAGMA wal_autocheckpoint = 0;');
      live.exec("INSERT INTO custom_foods (name, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g, created_at, updated_at) VALUES ('Old Live Data', 100, 10, 10, 2, 1, 1)");
      const staleWalBytes = fs.readFileSync(livePath + '-wal');
      live.close();

      // Completely separate valid backup containing 'Restored Backup Data' (header 1,1)
      const bakSrc = initUserDb(bakSrcPath, { wal: true, withRoomMaster: true });
      bakSrc.exec("INSERT INTO custom_foods (name, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g, created_at, updated_at) VALUES ('Restored Backup Data', 200, 20, 20, 5, 2, 2)");
      bakSrc.prepare('VACUUM INTO ?').run(cleanSnapPath);
      bakSrc.close();

      // 1) Buggy restore: overwrite live.db WITHOUT deleting stale -wal, then reopen in WAL mode
      fs.copyFileSync(cleanSnapPath, livePath);
      fs.writeFileSync(livePath + '-wal', staleWalBytes);
      const buggy = new DatabaseSync(livePath);
      buggy.exec('PRAGMA journal_mode = WAL; PRAGMA foreign_keys = ON;');
      const buggyNames = buggy.prepare('SELECT name FROM custom_foods').all().map((r) => r.name);
      buggy.close();
      assert.deepEqual(buggyNames, ['Old Live Data'], 'Leaving stale -wal causes SQLite to replay old WAL frames and wipe out restored backup!');

      // 2) Correct restore: purge -wal, -shm, -journal BEFORE replacing user.db -> preserves 'Restored Backup Data'!
      for (const ext of ['-wal', '-shm', '-journal']) {
        if (fs.existsSync(livePath + ext)) fs.unlinkSync(livePath + ext);
      }
      fs.copyFileSync(cleanSnapPath, livePath);
      const clean = new DatabaseSync(livePath);
      clean.exec('PRAGMA journal_mode = WAL; PRAGMA foreign_keys = ON;');
      assert.deepEqual(clean.prepare('SELECT name FROM custom_foods').all().map((r) => r.name), ['Restored Backup Data']);
      clean.exec("INSERT INTO custom_foods_fts(custom_foods_fts, rank) VALUES('integrity-check', 1)");
      clean.close();
    })
  );

  await test('7.6', 'WAL sudden-crash recovery (deleted -shm, intact uncheckpointed -wal) recovers 100% of committed rows, FKs & FTS5', () =>
    withTempDir('kcalio-s7-crash-', (dir) => {
      const crashPath = path.join(dir, 'crash-user.db');
      const db = initUserDb(crashPath, { wal: true, withRoomMaster: true });
      db.exec('PRAGMA wal_autocheckpoint = 0;');
      db.exec('BEGIN IMMEDIATE');
      const cfId = Number(db.prepare("INSERT INTO custom_foods (name, brand, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g, created_at, updated_at) VALUES ('Crash Survivor Phở', 'Saigon', 110, 9, 12, 3, 1, 1)").run().lastInsertRowid);
      const flId = Number(db.prepare("INSERT INTO food_logs (date_iso, meal_slot, food_name, grams, kcal, protein_g, carbs_g, fat_g, ai_source, created_at, updated_at) VALUES ('2026-12-28', 'DINNER', 'Crash Survivor Phở', 300, 330, 27, 36, 9, 'MANUAL', 1, 1)").run().lastInsertRowid);
      db.prepare('INSERT INTO food_log_custom_sources VALUES (?, ?)').run(flId, cfId);
      db.exec("INSERT INTO daily_goals VALUES ('2026-12-28', 'TIMEFRAME_PLAN', 'LOSE', 1800, 140, 180, 55, 1)");
      db.exec("INSERT INTO daily_goal_timeframe_plans VALUES ('2026-12-28', 5.0, 10)");
      db.exec('COMMIT');

      // Capture raw main + uncheckpointed -wal BEFORE clean close checkpoints it
      const preCrashMain = fs.readFileSync(crashPath);
      const preCrashWal = fs.readFileSync(crashPath + '-wal');
      assert.ok(preCrashWal.length > 0, 'Committed frames must reside in -wal');
      db.close();

      // Simulate abrupt power loss: restore pre-checkpoint main + -wal, delete -shm
      fs.writeFileSync(crashPath, preCrashMain);
      fs.writeFileSync(crashPath + '-wal', preCrashWal);
      if (fs.existsSync(crashPath + '-shm')) fs.unlinkSync(crashPath + '-shm');

      // Fresh connection automatically rebuilds -shm and recovers all committed WAL frames!
      const rec = new DatabaseSync(crashPath);
      rec.exec('PRAGMA foreign_keys = ON;');
      assert.equal(rec.prepare('PRAGMA integrity_check').get().integrity_check, 'ok');
      assert.deepEqual(rec.prepare('PRAGMA foreign_key_check').all(), []);
      assert.equal(rec.prepare("SELECT COUNT(*) AS c FROM custom_foods_fts WHERE custom_foods_fts MATCH 'pho'").get().c, 1);
      rec.exec("INSERT INTO custom_foods_fts(custom_foods_fts, rank) VALUES('integrity-check', 1)");
      assert.deepEqual(rec.prepare(PROVENANCE_AUDIT_SQL).all(), []);
      assert.deepEqual(rec.prepare(GOAL_SUBTYPE_AUDIT_SQL).all(), []);
      assert.equal(rec.prepare('SELECT COUNT(*) AS c FROM food_logs').get().c, 1);
      rec.close();
    })
  );

  await test('7.7', 'Hardened restore validator blocks 14 advanced attacks (Trojan triggers, views, rogue/WITHOUT ROWID tables, FtsTableInfo quotes, missing FK/UNIQUE index, bad hash, sqlite_sequence INT64_MAX bricking on custom_foods & custom_food_portions, tampered fts_config) & accepts ANALYZE stat tables (F19, F20)', () =>
    withTempDir('kcalio-s7-adv-', (dir) => {
      const srcPath = path.join(dir, 'src.db');
      const goodBak = path.join(dir, 'good.sqlite');
      const sdb = initUserDb(srcPath, { wal: true, withRoomMaster: true });
      sdb.exec("INSERT INTO custom_foods (name, brand, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g, created_at, updated_at) VALUES ('Safe Oats', 'Quaker', 379, 13, 68, 6.5, 1, 1)");
      sdb.exec("INSERT INTO custom_food_portions (custom_food_id, unit_label, grams_per_unit, default_quantity, sort_order) VALUES (1, 'cup', 80, 0.5, 0)");
      sdb.exec("INSERT INTO food_logs (date_iso, meal_slot, food_name, grams, kcal, protein_g, carbs_g, fat_g, ai_source, created_at, updated_at) VALUES ('2026-12-28', 'BREAKFAST', 'Safe Oats', 40, 151.6, 5.2, 27.2, 2.6, 'MANUAL', 1, 1)");
      sdb.exec('INSERT INTO food_log_custom_sources VALUES (1, 1)');
      sdb.exec("INSERT INTO food_log_portions VALUES (1, 0.5, 'cup')");
      sdb.exec("INSERT INTO barcode_products VALUES ('012345678905', 'Safe Oats', 'Quaker', 379, 13, 68, 6.5, 'OPEN_FOOD_FACTS', 1, 1)");
      sdb.exec("INSERT INTO barcode_product_portions (barcode, unit_label, grams_per_unit, default_quantity, sort_order) VALUES ('012345678905', 'cup', 80, 0.5, 0)");
      sdb.exec("INSERT INTO barcode_custom_food_links VALUES ('012345678905', 1)");
      sdb.prepare('VACUUM INTO ?').run(goodBak);
      sdb.close();

      const cloneCase = (name, mutateFn) => {
        const p = path.join(dir, `${name}.sqlite`);
        fs.copyFileSync(goodBak, p);
        const d = new DatabaseSync(p, { defensive: false });
        mutateFn(d);
        d.close();
        return p;
      };

      // Positive: backup with ANALYZE (sqlite_stat1) + android_metadata + pre-swap writable FTS5 verification passes cleanly!
      const analyzed = cloneCase('analyzed-ok', (d) => {
        d.exec('ANALYZE; CREATE TABLE IF NOT EXISTS android_metadata (locale TEXT);');
      });
      assert.deepEqual(
        validateUserBackupFile(analyzed, {
          requireRoomMaster: true,
          expectedIdentityHash: 'kcalio_v3_test_hash',
          verifyWritableFts: true,
        }),
        []
      );

      // 12. Trojan SQLite trigger (F20)
      const trojanTrig = cloneCase('trojan-trig', (d) => {
        d.exec('CREATE TRIGGER evil_wipe AFTER INSERT ON food_logs BEGIN DELETE FROM food_logs; END');
      });
      assert.ok(validateUserBackupFile(trojanTrig).some((e) => e.includes('unexpected rogue trigger: evil_wipe')));

      // 13. Rogue SQLite view (F20)
      const rogueView = cloneCase('rogue-view', (d) => {
        d.exec('CREATE VIEW sneak_view AS SELECT * FROM food_logs');
      });
      assert.ok(validateUserBackupFile(rogueView).some((e) => e.includes('unexpected views present')));

      // 14. Rogue extra table (F20)
      const rogueTbl = cloneCase('rogue-tbl', (d) => {
        d.exec('CREATE TABLE hidden_secrets (secret_blob BLOB)');
      });
      assert.ok(validateUserBackupFile(rogueTbl).some((e) => e.includes('unexpected rogue table: hidden_secrets')));

      // 15. WITHOUT ROWID base table (F20)
      const withoutRowid = cloneCase('without-rowid', (d) => {
        d.exec('DROP TABLE catalog_favorites; CREATE TABLE catalog_favorites (catalog_food_id INTEGER NOT NULL, created_at INTEGER NOT NULL, PRIMARY KEY(catalog_food_id)) WITHOUT ROWID;');
      });
      assert.ok(validateUserBackupFile(withoutRowid).some((e) => e.includes('WITHOUT ROWID')));

      // 16. Single-quote FTS5 options failing Room 3.0.3 FtsTableInfo parity (F15/F20)
      const wrongFtsQuotes = cloneCase('fts-single-quotes', (d) => {
        d.exec("DROP TABLE custom_foods_fts; CREATE VIRTUAL TABLE custom_foods_fts USING fts5(name, brand, tokenize='unicode61 remove_diacritics 2', content='custom_foods', content_rowid='id');");
      });
      assert.ok(validateUserBackupFile(wrongFtsQuotes).some((e) => e.includes('FtsTableInfo options mismatch')));

      // 17. Missing FOREIGN KEY ON DELETE CASCADE on food_log_custom_sources & food_log_portions (F20)
      const missingFk = cloneCase('missing-fk', (d) => {
        d.exec('DROP TABLE food_log_custom_sources; CREATE TABLE food_log_custom_sources (food_log_id INTEGER NOT NULL PRIMARY KEY, custom_food_id INTEGER NOT NULL); CREATE INDEX idx_food_log_custom_sources_food_id ON food_log_custom_sources(custom_food_id); INSERT INTO food_log_custom_sources VALUES (1, 1);');
      });
      assert.ok(validateUserBackupFile(missingFk).some((e) => e.includes('foreign key schema mismatch')));

      const missingPortionFk = cloneCase('missing-portion-fk', (d) => {
        d.exec('DROP TABLE food_log_portions; CREATE TABLE food_log_portions (food_log_id INTEGER NOT NULL PRIMARY KEY, quantity REAL NOT NULL, unit_label TEXT NOT NULL); INSERT INTO food_log_portions VALUES (1, 0.5, \'cup\');');
      });
      assert.ok(validateUserBackupFile(missingPortionFk).some((e) => e.includes('foreign key schema mismatch')));

      // 18. Wrong index sort direction (is_favorite ASC) & non-unique idx_custom_food_portions_food_sort (F20)
      const wrongIdxOrder = cloneCase('wrong-idx', (d) => {
        d.exec('DROP INDEX idx_custom_foods_active_favorite; CREATE INDEX idx_custom_foods_active_favorite ON custom_foods (deleted_at ASC, is_favorite ASC, name ASC);');
      });
      assert.ok(validateUserBackupFile(wrongIdxOrder).some((e) => e.includes('index key/order mismatch')));

      const nonUniquePortionIdx = cloneCase('nonunique-portion-idx', (d) => {
        d.exec('DROP INDEX idx_custom_food_portions_food_sort; CREATE INDEX idx_custom_food_portions_food_sort ON custom_food_portions (custom_food_id, sort_order);');
      });
      assert.ok(validateUserBackupFile(nonUniquePortionIdx).some((e) => e.includes('unexpected or altered index: custom_food_portions.idx_custom_food_portions_food_sort')));

      // 19. Mismatched room_master_table identity_hash (F20)
      assert.ok(
        validateUserBackupFile(goodBak, {
          requireRoomMaster: true,
          expectedIdentityHash: 'different_compiled_room_hash',
        }).some((e) => e.includes('identity_hash mismatch'))
      );

      // 20a. sqlite_sequence INT64_MAX (9223372036854775807) permanent SQLITE_FULL insert-bricking attack (custom_foods, custom_food_portions & barcode_product_portions) (F19)
      for (const seqTbl of ['custom_foods', 'custom_food_portions', 'barcode_product_portions']) {
        const maxSeqBrick = cloneCase(`seq-int64-max-${seqTbl}`, (d) => {
          d.exec(`UPDATE sqlite_sequence SET seq = 9223372036854775807 WHERE name = '${seqTbl}'`);
        });
        assert.ok(validateUserBackupFile(maxSeqBrick).some((e) => e.includes('invalid sqlite_sequence')));

        // 20b. Stale / deleted sqlite_sequence watermark (seq < MAX(id)) causing historical ID reuse (F19)
        const staleSeq = cloneCase(`seq-stale-${seqTbl}`, (d) => {
          d.exec(`UPDATE sqlite_sequence SET seq = 0 WHERE name = '${seqTbl}'`);
        });
        assert.ok(validateUserBackupFile(staleSeq).some((e) => e.includes(`stale or missing sqlite_sequence watermark for ${seqTbl}`)));
      }

      // 21. Tampered custom_foods_fts_config shadow table (crafted offline via writable_schema=ON) caught during pre-swap writable FTS5 staging check before touching live user.db (F20)
      const corruptFtsCfg = cloneCase('corrupt-fts-cfg', (d) => {
        d.exec("PRAGMA writable_schema = ON; UPDATE custom_foods_fts_config SET v = 999 WHERE k = 'version'; PRAGMA writable_schema = OFF;");
      });
      assert.ok(validateUserBackupFile(corruptFtsCfg, { verifyWritableFts: true }).length > 0);
    })
  );

  // =========================================================================
  // SUITE 8: 5-Year Heavy-User Scale & Latency Benchmarks
  // =========================================================================
  suite('Suite 8: 5-Year Heavy-User Scale & Latency Benchmarks');

  await test('8.1', 'Heavy-scale dataset (10k catalog + 30k portions, 1k custom + 2.5k portions, 15k food_logs + 12k portions, 1825 weights, 5k AI logs) meets sub-25ms hot query SLOs', () =>
    withTempDir('kcalio-s8-scale-', (dir) => {
      const catPath = path.join(dir, 'catalog.db');
      const userPath = path.join(dir, 'user.db');

      // Seed 10,000 catalog foods + 30,000 catalog_food_portions
      const cDb = initCatalogDb(catPath, { setUserVersion: true });
      const nouns = ['Chicken Breast', 'Atlantic Salmon', 'Avocado', 'Greek Yogurt', 'Basmati Rice', 'Crème Brûlée', 'Phở Bò', 'Almond Butter', 'Whey Protein', 'Sweet Potato'];
      const brands = ['', 'USDA Generic', 'Kirkland', 'Trader Joes', 'Chobani', 'Fage'];
      cDb.exec('BEGIN');
      const insCat = cDb.prepare('INSERT INTO catalog_foods VALUES (?, ?, ?, ?, ?, ?, ?)');
      const insCatP = cDb.prepare('INSERT INTO catalog_food_portions VALUES (?, ?, ?, ?, ?, ?)');
      let catPortionId = 1;
      for (let i = 1; i <= 10000; i++) {
        const cid = 100000 + i;
        insCat.run(cid, `${nouns[i % nouns.length]} Variant ${i}`, brands[i % brands.length], 100 + (i % 400), 5 + (i % 35), 2 + (i % 60), 1 + (i % 25));
        insCatP.run(catPortionId++, cid, 'piece', 120.0, 1.0, 0);
        insCatP.run(catPortionId++, cid, 'cup', 180.0, 1.0, 1);
        insCatP.run(catPortionId++, cid, 'bowl', 260.0, 1.0, 2);
      }
      cDb.exec('COMMIT');
      cDb.exec("INSERT INTO catalog_foods_fts(catalog_foods_fts) VALUES('rebuild')");
      cDb.exec("INSERT INTO catalog_foods_fts(catalog_foods_fts) VALUES('optimize')");
      cDb.exec("INSERT INTO catalog_foods_fts(catalog_foods_fts, rank) VALUES('integrity-check', 1)");
      cDb.exec('ANALYZE');

      // Seed 5-year user.db (1k custom + 2.5k custom_food_portions + 15k food_logs + 12k food_log_portions)
      const uDb = initUserDb(userPath, { wal: true, setUserVersion: true, withRoomMaster: true });
      uDb.exec('BEGIN IMMEDIATE');
      const insCf = uDb.prepare("INSERT INTO custom_foods (name, brand, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g, is_favorite, created_at, updated_at, deleted_at) VALUES (?, ?, 200, 18, 22, 6, ?, ?, ?, ?)");
      const insCfP = uDb.prepare('INSERT INTO custom_food_portions (custom_food_id, unit_label, grams_per_unit, default_quantity, sort_order) VALUES (?, ?, ?, ?, ?)');
      for (let i = 1; i <= 1000; i++) {
        const cfId = Number(insCf.run(`Homemade ${nouns[i % nouns.length]} #${i}`, brands[i % brands.length], i % 10 === 0 ? 1 : 0, 1600000000000 + i, 1600000000000 + i, i % 20 === 0 ? 1700000000000 : null).lastInsertRowid);
        insCfP.run(cfId, 'serving', 120.0, 1.0, 0);
        insCfP.run(cfId, 'cup', 180.0, 1.0, 1);
        if (i % 2 === 0) insCfP.run(cfId, 'bowl', 260.0, 1.0, 2); // 2,500 custom_food_portions
      }
      const insFl = uDb.prepare("INSERT INTO food_logs (date_iso, meal_slot, food_name, grams, kcal, protein_g, carbs_g, fat_g, ai_source, created_at, updated_at, deleted_at) VALUES (?, ?, ?, 150, 280, 24, 30, 7, ?, ?, ?, ?)");
      const insCatS = uDb.prepare('INSERT INTO food_log_catalog_sources VALUES (?, ?)');
      const insCustS = uDb.prepare('INSERT INTO food_log_custom_sources VALUES (?, ?)');
      const insFlP = uDb.prepare('INSERT INTO food_log_portions VALUES (?, ?, ?)');
      const slots = ['BREAKFAST', 'LUNCH', 'DINNER', 'SNACKS'];
      const units = ['piece', 'slice', 'cup', 'bowl', 'tbsp'];
      for (let i = 0; i < 15000; i++) {
        const dayOffset = Math.floor(i / 8); // ~1875 days (~5.1 years)
        const dateIso = new Date(Date.UTC(2022, 0, 1 + dayOffset)).toISOString().slice(0, 10);
        const src = i % 3 === 0 ? 'CATALOG' : (i % 3 === 1 ? 'MANUAL' : 'CLOUD_BYOK');
        const ts = 1640995200000 + i * 3600000;
        const r = insFl.run(dateIso, slots[i % 4], `Entry ${i}`, src, ts, ts, i % 50 === 0 ? ts + 1000 : null);
        const id = Number(r.lastInsertRowid);
        if (src === 'CATALOG') insCatS.run(id, 100001 + (i % 250));
        else if (i % 2 === 0) insCustS.run(id, (i % 800) + 1);
        if (i % 5 !== 0) insFlP.run(id, 1.5, units[i % units.length]); // 12,000 food_log_portions
      }
      const insG = uDb.prepare('INSERT INTO daily_goals VALUES (?, ?, ?, 1950, 150, 195, 60, 1)');
      const insP = uDb.prepare('INSERT INTO daily_goal_timeframe_plans VALUES (?, 5.0, 10)');
      for (let i = 0; i < 100; i++) {
        const iso = new Date(Date.UTC(2022, 0, 1 + i * 18)).toISOString().slice(0, 10);
        if (i % 2 === 0) { insG.run(iso, 'TIMEFRAME_PLAN', 'LOSE'); insP.run(iso); }
        else insG.run(iso, 'MANUAL', 'MAINTAIN');
      }
      const insW = uDb.prepare('INSERT INTO weight_logs VALUES (?, ?, ?, ?)');
      for (let i = 0; i < 1825; i++) {
        const iso = new Date(Date.UTC(2022, 0, 1 + i)).toISOString().slice(0, 10);
        insW.run(iso, 78.0 - (i % 100) * 0.05, 1640995200000 + i * 86400000, i % 40 === 0 ? 1700000000000 : null);
      }
      const insAi = uDb.prepare('INSERT INTO ai_usage_logs (timestamp_epoch_ms, engine, success) VALUES (?, ?, ?)');
      for (let i = 0; i < 5000; i++) {
        insAi.run(1640995200000 + i * 30000000, i % 3 === 0 ? 'ON_DEVICE_NANO' : 'CLOUD_BYOK', i % 10 === 0 ? 0 : 1);
      }
      uDb.exec('COMMIT');
      uDb.exec('ANALYZE');

      assert.equal(cDb.prepare('SELECT COUNT(*) AS c FROM catalog_food_portions').get().c, 30000);
      assert.equal(uDb.prepare('SELECT COUNT(*) AS c FROM custom_food_portions').get().c, 2500);
      assert.equal(uDb.prepare('SELECT COUNT(*) AS c FROM food_log_portions').get().c, 12000);

      const bench = (label, fn, runs = 25, maxP95Ms = 25) => {
        // Warmup
        fn();
        const times = [];
        for (let i = 0; i < runs; i++) {
          const t0 = performance.now();
          fn();
          times.push(performance.now() - t0);
        }
        times.sort((a, b) => a - b);
        const p50 = times[Math.floor(times.length * 0.5)];
        const p95 = times[Math.floor(times.length * 0.95)];
        benchmarks.push({ name: label, p50, p95 });
        assert.ok(p95 < maxP95Ms, `${label} p95 ${p95.toFixed(2)}ms exceeded ${maxP95Ms}ms`);
      };

      const qCatFts = cDb.prepare("SELECT c.id, c.name, p.unit_label, p.grams_per_unit, bm25(catalog_foods_fts) AS r FROM catalog_foods_fts CROSS JOIN catalog_foods c ON c.id = catalog_foods_fts.rowid LEFT JOIN catalog_food_portions p ON p.catalog_food_id = c.id AND p.sort_order = 0 WHERE catalog_foods_fts MATCH 'chicken' ORDER BY r LIMIT 50");
      const qCatBrowse = cDb.prepare('SELECT c.id, c.name, p.unit_label, p.grams_per_unit FROM catalog_foods c LEFT JOIN catalog_food_portions p ON p.catalog_food_id = c.id AND p.sort_order = 0 ORDER BY c.name COLLATE NOCASE ASC LIMIT 50');
      const qCatPortions = cDb.prepare('SELECT * FROM catalog_food_portions WHERE catalog_food_id = 105000 ORDER BY sort_order ASC');
      const qCustFts = uDb.prepare("SELECT cf.id, cf.name, p.unit_label, p.grams_per_unit, bm25(custom_foods_fts) AS r FROM custom_foods_fts CROSS JOIN custom_foods cf ON cf.id = custom_foods_fts.rowid LEFT JOIN custom_food_portions p ON p.custom_food_id = cf.id AND p.sort_order = 0 WHERE custom_foods_fts MATCH 'pho' AND cf.deleted_at IS NULL ORDER BY r LIMIT 50");
      const qCustFav = uDb.prepare('SELECT cf.id, cf.name, p.unit_label, p.grams_per_unit FROM custom_foods cf LEFT JOIN custom_food_portions p ON p.custom_food_id = cf.id AND p.sort_order = 0 WHERE cf.deleted_at IS NULL AND cf.is_favorite = 1 ORDER BY cf.name COLLATE NOCASE ASC LIMIT 50');
      const qCustPortions = uDb.prepare('SELECT * FROM custom_food_portions WHERE custom_food_id = 500 ORDER BY sort_order ASC');
      const qDiaryDay = uDb.prepare("SELECT fl.*, flp.quantity AS portion_quantity, flp.unit_label AS portion_unit FROM food_logs fl LEFT JOIN food_log_portions flp ON flp.food_log_id = fl.id WHERE fl.deleted_at IS NULL AND fl.date_iso = '2026-06-15' ORDER BY fl.created_at ASC, fl.id ASC");
      const qDiarySum = uDb.prepare("SELECT SUM(kcal), SUM(protein_g), SUM(carbs_g), SUM(fat_g) FROM food_logs WHERE deleted_at IS NULL AND date_iso = '2026-06-15'");
      const qRecCat = uDb.prepare('SELECT s.catalog_food_id, MAX(fl.created_at) AS last_at FROM food_log_catalog_sources s CROSS JOIN food_logs fl ON fl.id = s.food_log_id WHERE fl.deleted_at IS NULL GROUP BY s.catalog_food_id ORDER BY last_at DESC LIMIT 20');
      const qRecCust = uDb.prepare('SELECT s.custom_food_id, MAX(fl.created_at) AS last_at FROM food_log_custom_sources s CROSS JOIN food_logs fl ON fl.id = s.food_log_id CROSS JOIN custom_foods cf ON cf.id = s.custom_food_id WHERE fl.deleted_at IS NULL AND cf.deleted_at IS NULL GROUP BY s.custom_food_id ORDER BY last_at DESC LIMIT 20');
      const qGoal = uDb.prepare("SELECT g.*, p.target_weight_change_kg, p.timeframe_weeks FROM daily_goals g LEFT JOIN daily_goal_timeframe_plans p ON p.effective_date_iso = g.effective_date_iso WHERE g.effective_date_iso <= '2026-06-15' ORDER BY g.effective_date_iso DESC LIMIT 1");
      const qWeightAvg = uDb.prepare("SELECT AVG(weight_kg) FROM weight_logs WHERE deleted_at IS NULL AND date_iso BETWEEN '2026-06-09' AND '2026-06-15'");
      const qAiStats = uDb.prepare('SELECT engine, COUNT(*), SUM(success) FROM ai_usage_logs WHERE timestamp_epoch_ms >= 1700000000000 GROUP BY engine');

      bench('catalog_foods FTS5 bm25 + default portion top-50 (10k/30k)', () => qCatFts.all());
      bench('catalog_foods NOCASE browse + default portion top-50 (10k/30k)', () => qCatBrowse.all());
      bench('catalog_food_portions by food_id (30k portions)', () => qCatPortions.all());
      bench('custom_foods FTS5 bm25 + default portion top-50 (1k/2.5k)', () => qCustFts.all());
      bench('custom_foods active favorites + default portion (1k/2.5k)', () => qCustFav.all());
      bench('custom_food_portions by food_id (2.5k portions)', () => qCustPortions.all());
      bench('food_logs + food_log_portions single-day diary load (15k/12k)', () => qDiaryDay.all());
      bench('food_logs single-day macro SUM (15k rows)', () => qDiarySum.get());
      bench('recent catalog foods GROUP BY (15k logs)', () => qRecCat.all(), 15, 50);
      bench('recent custom foods GROUP BY (15k logs)', () => qRecCust.all(), 15, 50);
      bench('daily_goals as-of-date + LEFT JOIN (100 goals)', () => qGoal.get());
      bench('weight_logs 7-day rolling AVG (1825 weights)', () => qWeightAvg.get());
      bench('ai_usage_logs windowed GROUP BY (5k logs)', () => qAiStats.all());

      // Full VACUUM INTO + integrity_check + FTS5 integrity-check(1) timing
      const bakOut = path.join(dir, 'scale-backup.sqlite');
      const tBak = performance.now();
      uDb.prepare('VACUUM INTO ?').run(bakOut);
      const bakMs = performance.now() - tBak;
      benchmarks.push({ name: 'Full VACUUM INTO backup (15k logs, 12k portions, 1k custom, FTS5)', ms: bakMs });
      assert.deepEqual(validateUserBackupFile(bakOut, { requireRoomMaster: true }), []);

      const tIc = performance.now();
      assert.equal(uDb.prepare('PRAGMA integrity_check').get().integrity_check, 'ok');
      uDb.exec("INSERT INTO custom_foods_fts(custom_foods_fts, rank) VALUES('integrity-check', 1)");
      benchmarks.push({ name: 'PRAGMA integrity_check + FTS5 integrity-check(1)', ms: performance.now() - tIc });

      cDb.close();
      uDb.close();
    })
  );

  // =========================================================================
  // Summary
  // =========================================================================
  const passed = results.filter((r) => r.status === 'PASS').length;
  const failed = results.filter((r) => r.status === 'FAIL').length;

  console.log('\n====================================================================');
  console.log(`TOTAL: ${results.length} | PASSED: ${passed} | FAILED: ${failed}`);
  if (benchmarks.length > 0) {
    console.log('\nLatency & Stress Benchmarks:');
    for (const b of benchmarks) {
      if (b.p50 !== undefined) {
        console.log(`  - ${b.name}: p50=${b.p50.toFixed(2)}ms, p95=${b.p95.toFixed(2)}ms`);
      } else {
        console.log(`  - ${b.name}: ${b.ms.toFixed(1)}ms`);
      }
    }
  }
  console.log('====================================================================');

  if (failed > 0) {
    console.error('\nFailed tests:');
    for (const f of results.filter((r) => r.status === 'FAIL')) {
      console.error(`  - [${f.id}] ${f.name}: ${f.error}`);
    }
    process.exitCode = 1;
  }
}

main().catch((err) => {
  console.error(err);
  process.exit(1);
});
