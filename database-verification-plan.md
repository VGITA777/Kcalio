# Kcalio — Comprehensive Database Verification Plan & Real-SQLite Audit Report

> **Target Specification:** [`database-schema.md`](database-schema.md) (`catalog.db` v2 + `user.db` v2, 3NF / BCNF)  
> **Room & Driver Reference Audited:** `androidx.room3:room3-*:3.0.3` + `androidx.sqlite:sqlite-bundled:2.7.1` (`BundledSQLiteDriver`)  
> **Executable Harnesses:**  
> * [`scripts/verify-database-schema.cjs`](scripts/verify-database-schema.cjs) & [`scripts/verify-database-worker.cjs`](scripts/verify-database-worker.cjs) — **61 real-SQLite tests** across Suites 1–8 (`node:sqlite` SQLite `3.54.0`, `ENABLE_FTS5`, `THREADSAFE=1`, `worker_threads` + multi-process `child_process`)  
> * [`scripts/run-bundled-sqlite-verify.cjs`](scripts/run-bundled-sqlite-verify.cjs) & [`scripts/VerifyBundledSqliteDriver.java`](scripts/VerifyBundledSqliteDriver.java) — **10 native `BundledSQLiteDriver` tests** in Suite 9 (`androidx.sqlite:sqlite-bundled:2.7.1`, SQLite `3.50.1`, `THREADSAFE=2`, `ENABLE_FTS5`, `ENABLE_STAT4`)  
> **Latest Result:** **71 / 71 tests PASS** across **9 suites** (`0` failures, `0` deadlocks, `0` livelocks, `0` torn reads, `0` `SQLITE_BUSY` / integrity / FTS5 / Room schema-validation errors — verified across **3 consecutive dual-engine soak runs = 213 / 213 PASS**, executing **6,630 concurrent multi-threaded & multi-process write transactions**, **2,700 live MVCC invariant audits**, and **54 concurrent mid-stress `VACUUM INTO` backups**)

---

## 1. Scope & Dual-Engine Verification Strategy

This verification plan validates every structural, relational, domain, full-text, query-plan, multi-threaded & multi-process concurrency, deadlock-prevention, crash-recovery, backup/restore security, Room `3.0.3` schema-validator, and 5-year scale invariant defined in [`database-schema.md`](database-schema.md) against **two real on-disk SQLite engines**. Both harnesses parse the **verbatim SQLite DDL and audit queries** directly from `database-schema.md` on every run so the specification and runtime SQLite behavior can never drift.

### Real SQLite Engines & Databases Under Test

| Engine / Runtime | SQLite Version & Compile Flags | Why Both Are Required |
| :--- | :--- | :--- |
| **`node:sqlite` (`DatabaseSync`)** + `worker_threads` + `child_process` | SQLite `3.54.0` (`ENABLE_FTS5`, `THREADSAFE=1`, `DEFAULT_RECURSIVE_TRIGGERS=1`, `MAX_VARIABLE_NUMBER=32766`) | Zero-dependency host execution, multi-threaded hot-spot contention, **7-process OS kernel file-lock & `-shm` shared-memory WAL stress**, 21 adversarial `.sqlite` restore attacks, and 5-year heavy-user latency benchmarks. |
| **`BundledSQLiteDriver` (`androidx.sqlite:sqlite-bundled-jvm:2.7.1`)** | SQLite `3.50.1` (`ENABLE_FTS5`, **`ENABLE_STAT4`**, **`THREADSAFE=2` (`MULTI-THREAD`)**, **`default recursive_triggers = 0`**) | Executes the **exact native C SQLite binary** shipped by Kcalio on Android (`Room 3.0.3` + `sqlite-bundled:2.7.1`), verifying `sqlite_stat4` histogram query plans, `THREADSAFE=2` unmutexed connection confinement, `recursive_triggers = 0` FTS5 hazards, and `SQLITE_OPEN_READONLY` asset behavior. |
| *Host `sqlite3.exe` (`C:\PlatformTools`)* | *SQLite `3.50.6` (32-bit, **lacks `ENABLE_FTS5`**)* | *Fails `CREATE VIRTUAL TABLE ... USING FTS5(...)` with `no such module: fts5` — empirically proving why Kcalio MUST bundle `androidx.sqlite:sqlite-bundled:2.7.1` (`BundledSQLiteDriver`) rather than relying on host/device SQLite builds.* |

| Database | Runtime Contract Verified | Objects Verified |
| :--- | :--- | :--- |
| `catalog.db` | Built offline in `DELETE` mode (`PRAGMA user_version = 2`), FTS5 `rebuild` + `optimize` + `integrity-check(1)`, sealed via `VACUUM` (`header 1,1`, zero sidecars); opened strictly read-only (`SQLITE_OPEN_READONLY` & `chmod 444`) with `PRAGMA journal_mode = TRUNCATE`, plus simulated Room `createFromAsset()` first-open `checkIdentity` | 2 base tables (`catalog_foods`, `catalog_food_portions`), 1 external-content FTS5 table (`catalog_foods_fts`, backtick options) + 4 shadow tables, 1 `ON DELETE CASCADE` FK, 2 secondary indexes (`idx_catalog_foods_name`, unique `idx_catalog_food_portions_food_sort`) |
| `user.db` | Live `WAL` mode (`PRAGMA user_version = 2`, `PRAGMA foreign_keys = ON`, `PRAGMA busy_timeout >= 5000`), `VACUUM INTO ?` live MVCC snapshots (`header 1,1`), hardened `trusted_schema = OFF` + `cell_size_check = ON` staging restore | 11 base tables (`+ custom_food_portions`, `+ food_log_portions`), 1 external-content FTS5 table (`custom_foods_fts`, backtick options) + 4 shadow tables, 4 verbatim Room `3.0.3` FTS5 sync triggers, 6 `ON DELETE CASCADE` FKs, 7 secondary indexes (1 unique), `sqlite_sequence` (4 `AUTOINCREMENT` tables), `room_master_table` (+ optional `sqlite_stat1`/`sqlite_stat4`) |

---

## 2. Complete Defect, Deadlock & Security Audit Log (F1–F22)

Testing `database-schema.md` against real SQLite (`3.54.0` + `BundledSQLiteDriver 3.50.1`) and auditing the actual `androidx.room3:room3-*:3.0.3` compiler/runtime source code exposed **22 concrete schema, Room-compatibility, FTS5, concurrency/deadlock, cross-doc, and restore-security items (F1–F22)** — **all remediated in [`database-schema.md`](database-schema.md) and [`requirements.md`](requirements.md), and verified to 71 / 71 PASS**:

| ID | Severity | Location | Empirical Finding (Real SQLite + Room `3.0.3` Source Audit) | Status & Verification Test |
| :---: | :--- | :--- | :--- | :--- |
| **F1** | **High** | `database-schema.md` §4.3 & §5.12 | Verbatim §4.3 & §5.12 DDL originally left `PRAGMA user_version = 0` and omitted `PRAGMA journal_mode = DELETE;` in §4.3. | **Fixed & Verified (`1.2`, `9.2`):** Added `PRAGMA journal_mode = DELETE;` + `PRAGMA user_version = 1;` to §4.3 and `PRAGMA user_version = 1;` to §5.12. |
| **F2** | **High** | `database-schema.md` §6.4 | Original §6.4 query used `(g.goal_mode = 'MANUAL' OR g.goal_direction = 'MAINTAIN') AND p.effective_date_iso IS NULL`, passing invalid enum pairs like `('BOGUS_MODE', 'MAINTAIN')`. | **Fixed & Verified (`3.5`):** Enumerated all valid `(goal_mode, goal_direction, plan)` states across all 24 combinations. |
| **F3** | **High** | `database-schema.md` §6.5 | Missing SQLite WAL concurrency contract: `BEGIN DEFERRED` read-to-write upgrades fail in `0 ms` with `SQLITE_BUSY_SNAPSHOT (517)` or `SQLITE_BUSY (5)` ignoring `busy_timeout`; `busy_timeout = 0` fails concurrent writes; `PRAGMA foreign_keys = ON` inside a transaction is a silent no-op; `wal_checkpoint(TRUNCATE)` stalls under active readers. | **Fixed & Verified (`1.9`, `3.8`, `6.1`–`6.5`):** Documented mandatory `BEGIN IMMEDIATE`, per-connection open pragmas outside transactions, short-lived snapshots, and `VACUUM INTO ?`. |
| **F4** | **High** | `database-schema.md` §6.5 | `UPDATE` / `ON CONFLICT DO UPDATE` does **not** fire `ON DELETE CASCADE`, leaving illegal orphaned child rows in `daily_goal_timeframe_plans` or `food_log_*_sources` on mode/provenance switches. | **Fixed & Verified (`3.6`):** Documented mandatory **Subtype Transition Cleanup** inside the same `BEGIN IMMEDIATE` transaction. |
| **F5** | **Medium** | `database-schema.md` §6.1 & §6.2 | Bare SQLite `trim(col)` strips only space (`0x20`), letting `'\t'`, `'\n'`, `'\r\n'` pass `NON_BLANK`. | **Fixed & Verified (`2.3`):** Hardened `NON_BLANK(s)` to `trim(s, char(9, 10, 11, 12, 13, 32))` + Kotlin `String.isNotBlank()`. |
| **F6** | **Medium** | `database-schema.md` §6.1 & §6.2 | SQLite sorts `TEXT > INTEGER`, so `'abc' >= 1` and `1.5 >= 0` evaluate to **TRUE (`1`)** without `typeof(col) = 'integer'`. | **Fixed & Verified (`2.4`):** Combined all integer, boolean, ID, and timestamp checks with `IS_INT(col)`. |
| **F7** | **Info *(Cross-Doc)*** | `requirements.md` §4.1–§4.2, §6.5 & §7.3 | `requirements.md` previously referenced pre-3NF/v1 columns (`food_logs.sourceFoodType`/`sourceFoodId`, `daily_goals.targetWeightChangeKg`/`timeframeWeeks`) and listed only 8 restore tables. | **Fixed (v2 Sync):** Updated `requirements.md` §4.1, §4.2, §6.5, and §7.3 to match v2 (`catalog_food_portions`, `custom_food_portions`, `food_log_portions`, 11 required base tables, `user_version = 2`). |
| **F8** | **High** | `database-schema.md` §6.3 & §6.4 | Both cross-table verification queries missed `+Infinity`/`TEXT`/`BLOB` in `fl.grams`, unchecked child columns (`catalog_food_id`, `custom_food_id`, `target_weight_change_kg`, `timeframe_weeks`), and 3-valued `NULL` under `WHERE NOT (...)`. | **Fixed & Verified (`2.7`, `9.8`):** Hardened §6.3 & §6.4 with `WHERE (...) IS NOT 1`, `typeof(...)`, finite/range checks, and child-column assertions. |
| **F9** | **High** | `database-schema.md` §7.2 & §7.3 #4 | `INSERT INTO <fts>(<fts>, rank) VALUES('integrity-check', 1)` fails with `SQLITE_READONLY` on both `SQLITE_OPEN_READONLY` and `PRAGMA query_only = 1` connections even though it mutates zero bytes on disk. | **Fixed & Verified (`1.10`, `9.10`):** Documented mandatory RW connection (`useWriterConnection` / offline build pipeline / writable `user.db.staging`) for FTS5 `integrity-check(1)`. |
| **F10** | **High** | `database-schema.md` §7.3 #1 | Leaving a stale `user.db-wal` sidecar behind when replacing `user.db` with a valid `(1, 1)` `VACUUM INTO` backup causes SQLite to **silently replay old WAL frames over the restored DB** on WAL reopen. | **Fixed & Verified (`7.5`):** Documented mandatory **Sidecar Purge** (`-wal`, `-shm`, `-journal`) before atomic rename. |
| **F11** | **High** | `database-schema.md` §7.3 #5 | Restore check originally verified only table names and a subset of columns, accepting fake non-FTS5 `custom_foods_fts` tables, missing triggers, missing columns, and §6.2 domain violations. | **Fixed & Verified (`7.2`):** Expanded Check #5 to validate FTS5 virtual table, triggers, all columns, and all §6.2–§6.4 checks. |
| **F12** | **Medium** | `database-schema.md` §5.12, §6.5 & §7.1 | Added `busy_timeout`/`WAL` to §5.12 DDL; documented `UPDATE OR REPLACE` FTS5/FK hazard, `SAVEPOINT`-under-`DEFERRED` `517` abort, unclosed `SELECT` cursor WAL pinning, and `INNER JOIN` -> `CROSS JOIN` join-order flip on small `custom_foods` tables. | **Fixed & Verified (`1.2`, `4.6`, `4.8`, `6.1`, `6.2`):** Verified across all suites. |
| **F13** | **Medium** | `database-schema.md` §6.2 & §6.5 | Added `typeof(brand) = 'text'` and `typeof(notes) = 'text'` to §6.2 (`BLOB` rejection) and documented mandatory FTS5 query sanitization (`'coca-cola'`, `"o'brien"`, `'10:00'` crash raw `MATCH ?`). | **Fixed & Verified (`2.8`, `4.7`):** Verified with 30+ adversarial FTS5 fuzz inputs. |
| **F14** | **Low** | `database-schema.md` §7.3 #4 | Clarified OS read-only (`chmod 444`) `TRUNCATE` mode vs Room `createFromAsset()` writable internal copy. | **Fixed & Verified (`1.10`, `1.13`):** Documented in §7.3 Check #4. |
| **F15** | **Critical** | `database-schema.md` §1, §4.2–4.3, §5.2, §5.12 | **First-Launch Room `3.0.3` Crash:** Auditing `room3-compiler:3.0.3` (`FtsOptions.kt`) and `room3-runtime:3.0.3` (`SchemaInfoUtil.parseFtsOptions`) revealed Room emits **backtick-delimited** FTS5 options (``tokenize=`unicode61 remove_diacritics 2`, content=`catalog_foods`, content_rowid=`id` ``) and `parseFtsOptions` compares raw substrings **without stripping quotes**. Single quotes (`'...'`) in §4.3 & §5.12 fail `FtsTableInfo.equals()` and crash Room on open with `IllegalStateException: Pre-packaged database has an invalid schema`. | **Fixed & Verified (`1.12`, `7.7`, `9.3`):** Updated §4.3, §5.12, and prose to exact Room `3.0.3` backtick FTS5 syntax; verified `parseFtsOptions` parity on both engines. |
| **F16** | **High** | `database-schema.md` §5.2, §5.12 & §7.3 #4 | (1) `room3-compiler:3.0.3` (`FtsEntity.kt`) generates `BEFORE UPDATE`/`BEFORE DELETE` triggers using ``DELETE FROM `custom_foods_fts` WHERE `rowid`=OLD.`id`;`` rather than `VALUES('delete', ...)`; (2) `CatalogDatabase` (`createFromAsset` without `room_master_table`) runs `onPostMigrate` on first open (installing sync triggers + `room_master_table`), and `Flow` queries on `CatalogDao` trigger `InvalidationTracker.syncTriggers()` (`BEGIN IMMEDIATE`). | **Fixed & Verified (`1.12`, `1.13`, `4.1`, `9.3`):** Aligned §5.12 triggers verbatim with `FtsEntity.kt` and documented pre-seeded `room_master_table` + one-shot `suspend fun` `CatalogDao` queries. |
| **F17** | **Critical** | `database-schema.md` §6.5 | **`clearAllTables()` / Bulk-Clear `SQLITE_CORRUPT_VTAB (267)` Crash:** Executing `DELETE FROM custom_foods_fts` **before** `DELETE FROM custom_foods` deletes `custom_foods_fts_docsize` entries while rows remain in `custom_foods`, causing the subsequent `BEFORE DELETE ON custom_foods` trigger to abort/corrupt with **`Error code: 267, database disk image is malformed`**. Because `FtsEntity` has `emptyList()` FKs, Room's `EntityDeleteComparator` preserves `@Database(entities = [...])` order! | **Fixed & Verified (`4.9`, `9.6`):** Documented mandatory deletion order (`DELETE FROM custom_foods` only, never `custom_foods_fts` first) and required `CustomFoodEntity::class` **before** `CustomFoodFts::class` in `@Database(entities = [...])`. |
| **F18** | **High** | `database-schema.md` §5.12 & §6.5 | **Room `3.0.3` + `BundledSQLiteDriver 2.7.1` Concurrency Traps:** Source & native audit proved: (1) awaiting an independent-scope writer coroutine inside `useWriterConnection` / `@Transaction` **deadlocks forever** (`Semaphore(1)` + `onTimeout = LOG_TIMEOUT_EXCEPTION` infinite `while(true)` loop in `ConnectionPoolImpl.kt`); (2) reader pool connections enforce `PRAGMA query_only = 1` and throw on writer upgrade; (3) `Callback.onOpen` runs **only on connection #1** (pooled connections #2–#5 get `BUSY_TIMEOUT_MS = 3000` unless `BundledSQLiteDriver` is wrapped); (4) `BundledSQLiteDriver` uses **`THREADSAFE=2` (`MULTI-THREAD`, zero per-connection C mutexes)** and `default recursive_triggers = 0`; (5) Room `@Upsert` (`EntityUpsertAdapter`) is a non-atomic 2-statement `INSERT` + catch-`UPDATE` that loses writes if unwrapped under concurrent `DELETE`. | **Fixed & Verified (`6.8`, `9.1`, `9.5`, `9.9`):** Documented all 5 Room/driver concurrency rules in §5.12 & §6.5 and verified in Suites 6 & 9. |
| **F19** | **High** | `database-schema.md` §7.3 #5 | **`sqlite_sequence` `INT64_MAX` Restore-Bricking DoS & ID-Reuse Attack:** A backup with `sqlite_sequence.seq = 9223372036854775807` (`INT64_MAX`) passes `integrity_check = 'ok'` and all table checks, then **permanently bricks every post-restore `INSERT` into `custom_foods`, `food_logs`, or `ai_usage_logs` with `SQLITE_FULL` (`database or disk is full`)**; `seq < MAX(id)` or missing entries break `AUTOINCREMENT` monotonicity. | **Fixed & Verified (`7.7` Cases 20a/20b):** Added 64-bit SQL `sqlite_sequence` watermark validation (`MAX(id) <= seq <= 9000000000000000000`) to §7.3 Check #5. |
| **F20** | **High** | `database-schema.md` §7.3 #2 & #5 | **Untrusted `.sqlite` Restore Hardening (Trojan Triggers, Rogue Objects, `TableInfo` Drift, `trusted_schema`, `sqlite_stat4`):** Subset checks allowed Trojan triggers (`AFTER INSERT ON food_logs BEGIN DELETE ...`), views, rogue tables, `WITHOUT ROWID` tables, missing FKs/indexes, wrong index `ASC`/`DESC` order, mismatched `room_master_table` `identity_hash`, tampered `custom_foods_fts_config`, and schema-embedded functions (CVE-2020-13630), while `ANALYZE` under `BundledSQLiteDriver` (`ENABLE_STAT4`) legitimately creates `sqlite_stat1`/`sqlite_stat4`. | **Fixed & Verified (`7.7` Cases 12–21 + positive `ANALYZE` check):** Enforced `PRAGMA trusted_schema = OFF; PRAGMA cell_size_check = ON;`, exact `sqlite_master` allowlist (permitting `sqlite_stat1`/`sqlite_stat4`/`android_metadata`), full `TableInfo`/`FtsTableInfo`/FK/index parity, and pre-swap writable `user.db.staging` FTS5 `rebuild` + `integrity-check(1)`. |
| **F21** | **Medium** | `database-schema.md` §6.1–§6.4 | **IEEE-754 `SUM()` / Scaling `+Infinity` Overflow:** Two finite `1e308` rows individually pass `IS_FINITE(kcal) AND kcal >= 0.0` yet overflow `SELECT SUM(kcal)` and `(kcal_per_100g * grams) / 100.0` to `+Infinity` (`9e999`). | **Fixed & Verified (`2.9`, `9.8`):** Added `<= 1e9` (`1000000000.0`) ceiling across all 11 nutrition/gram/serving/plan `REAL` columns in §6.2–§6.4. |
| **F22** | **Medium** | `scripts/verify-database-*.cjs` & `VerifyBundledSqliteDriver.java` | Verification previously tested intra-process `worker_threads` on `node:sqlite` only, without testing separate **multi-process OS kernel file locks / `-shm` mmap contention** or the actual **`BundledSQLiteDriver 2.7.1` (`SQLite 3.50.1`, `THREADSAFE=2`, `ENABLE_STAT4`)** binary. | **Fixed & Verified (`6.9`, `9.1`–`9.10`):** Added 7-process OS WAL stress test (`child_process.spawn`) and 10-test native `BundledSQLiteDriver 2.7.1` JVM suite. |

---

## 3. Concurrency, Deadlock & Crash-Safety Verification Architecture

```mermaid
flowchart TD
    A["Database Operation on user.db (WAL)"] --> B{"Connection & Coroutine Scope"}
    B -->|"Room Reader Pool (4 conns, PRAGMA query_only = 1)"| R["MVCC Snapshot Read (never blocks writers; writer call throws SQLITE_ERROR)"]
    B -->|"Room Writer Pool (1 conn, Semaphore(1)) / External Conn"| W{"Transaction Mode & Re-entrancy"}
    W -->|"BEGIN DEFERRED (or SAVEPOINT under DEFERRED)"| D1["0ms Deadlock Abort: SQLITE_BUSY_SNAPSHOT (517) or SQLITE_BUSY (5), ignores busy_timeout"]
    W -->|"Escaped Coroutine Scope inside useWriterConnection"| D2["Infinite Self-Deadlock: waits on sole writer permit in ConnectionPoolImpl while(true) loop"]
    W -->|"BEGIN IMMEDIATE + Inherited ConnectionElement"| G["Serializes cleanly via per-connection PRAGMA busy_timeout >= 5000ms (Driver Wrapper)"]
    G --> H["Atomic Parent + Subtype Write, Explicit Stale-Child Delete, Optional Nested SAVEPOINT, FTS5 Sync Triggers"]
    H --> I["COMMIT advances WAL MVCC mark (concurrent readers, live auditors, and VACUUM INTO unblocked)"]
```

### Empirically Proven Deadlock, Concurrency & Crash Invariants

| Hazard Class | Real-SQLite / Room `3.0.3` Empirical Proof | Mandatory Mitigation | Verified Tests |
| :--- | :--- | :--- | :---: |
| **WAL Stale-Snapshot & Live Upgrade Deadlocks** | Two WAL connections (`busy_timeout = 5000`) start `BEGIN DEFERRED` (including nested `SAVEPOINT`), read, and upgrade to write -> aborts in **`0 ms`** with `errcode = 517` (`SQLITE_BUSY_SNAPSHOT`) or `5` (`SQLITE_BUSY`), bypassing `busy_timeout`. | Start every write transaction with **`BEGIN IMMEDIATE`**; nest `SAVEPOINT` only inside `BEGIN IMMEDIATE`. | `6.1`, `3.9` |
| **Room `3.0.3` Escaped-Scope Infinite Self-Deadlock** | `ConnectionPoolImpl` uses `maxNumOfWriters = 1` and `onTimeout = LOG_TIMEOUT_EXCEPTION` inside `while (true)`. Spawning a writer DAO call on an independent `CoroutineScope` inside `@Transaction` / `useWriterConnection` loses `ConnectionElement` and deadlocks forever. | Never escape the transaction's `CoroutineContext` when calling DAOs inside `useWriterConnection` or `@Transaction`; never call write DAOs inside `useReaderConnection` (`PRAGMA query_only = 1`). | `6.8`, `9.9` |
| **Per-Connection Pragmas & `Callback.onOpen` Pool Gap** | Second raw connection resets `foreign_keys = 0` and `busy_timeout = 0`; `PRAGMA foreign_keys = ON` inside a tx is ignored; Room `3.0.3` runs `Callback.onOpen` only on connection #1 and sets `BUSY_TIMEOUT_MS = 3000`. | Wrap `BundledSQLiteDriver` in a decorating `SQLiteDriver` setting `PRAGMA busy_timeout = 5000;` (and `foreign_keys = ON` outside Room) on **every** opened connection outside any transaction. | `1.9`, `3.8`, `6.3` |
| **`BundledSQLiteDriver` `THREADSAFE=2` (`MULTI-THREAD`)** | Native `sqlite-bundled:2.7.1` reports `threadingMode = 2` (zero per-connection C mutexes) and `default recursive_triggers = 0`. | Never share a raw `BundledSQLiteConnection` across threads without a `Mutex` or `SQLITE_OPEN_FULLMUTEX`; never use `INSERT/UPDATE OR REPLACE`. | `9.1`, `9.5`, `9.9` |
| **Non-Atomic Room `@Upsert` Lost-Write Race** | `EntityUpsertAdapter` runs `INSERT`, catches `1555`/`2067`, then runs `UPDATE`. An interleaving `DELETE` between the two statements causes `UPDATE` to affect `0` rows (silently losing the write). | Execute contended upserts inside `BEGIN IMMEDIATE` (`@Transaction`) or use single-statement SQL `INSERT ... ON CONFLICT(...) DO UPDATE`. | `6.8` |
| **WAL Checkpoint Starvation & Live `VACUUM INTO`** | Both an open `BEGIN DEFERRED` reader and an unclosed `SELECT` iterator (`stmt.iterate()`) pin WAL, stalling `wal_checkpoint(TRUNCATE)` for `busy_timeout` (`busy = 1`), whereas `PASSIVE` and `VACUUM INTO ?` complete immediately even during an open uncommitted writer. | Close cursors promptly; avoid hot-path `wal_checkpoint(TRUNCATE)`; run `VACUUM INTO ?` outside any transaction to a non-existent temp file. | `6.2`, `6.6` |
| **Intra-Process Threads & Inter-Process OS Locks** | **8-thread** mixed stress (`840` write tx), **10-thread** single-row hot-spot stress (`720` tx + `300` live MVCC audits + `6` dual `VACUUM INTO`), **7-process** OS kernel lock stress (`400` cross-process tx + `200` live audits + `4` `VACUUM INTO`), and **6-thread `BundledSQLiteDriver`** (`THREADSAFE=2`) pool stress (`250` tx + `400` `query_only` audits + `4` `VACUUM INTO`). | `WAL` + `BEGIN IMMEDIATE` + `busy_timeout >= 5000` + atomic parent/subtype transactions + read-only `catalog.db`. | `6.4`, `6.5`, `6.7`, `6.9`, `9.9` |
| **Stale `-wal` Restore Overwrite & Sudden Crash** | Leaving an old `user.db-wal` during restore silently overwrites a clean `(1, 1)` backup on WAL reopen; deleting `-shm` with uncheckpointed committed frames in `-wal` recovers 100% of rows/FKs/FTS5 on next open. | Validate & rebuild FTS5 on writable `user.db.staging` first, snapshot `user.db.rollback` + marker, close DB, **delete `-wal`/`-shm`/`-journal`**, then atomic rename. | `7.3`, `7.5`, `7.6`, `7.7` |

---

## 4. Complete Verification Matrix (9 Suites, 71 Automated Real-SQLite Tests)

### Suite 1 — Schema DDL, Metadata, Pragmas & Room `3.0.3` Structural Parity (13 Tests)

| Test ID | Verification Case | Acceptance Criteria | Result |
| :---: | :--- | :--- | :---: |
| `1.1` | Verbatim §4.4 & §5.14 DDL execution & idempotency | Both DDL blocks parsed verbatim from `database-schema.md` execute twice (`IF NOT EXISTS`) cleanly; `integrity_check = 'ok'`; `foreign_key_check = 0`. | **PASS** |
| `1.2` | Verbatim DDL pragmas & `:memory:` compatibility | §4.4 sets `user_version = 2`, `journal_mode = 'delete'`; §5.14 sets `user_version = 2`, `journal_mode = 'wal'`, `foreign_keys = 1`, `busy_timeout = 5000`, and works on `:memory:`. | **PASS** |
| `1.3` | Exact `sqlite_master` inventory | `catalog.db`: 2 base + 1 FTS5 + 4 shadow tables, 2 indexes, 0 triggers. `user.db`: 11 base + 1 FTS5 + 4 shadow + `sqlite_sequence`, 7 secondary indexes, 4 Room FTS5 sync triggers. | **PASS** |
| `1.4` | Column metadata parity (`PRAGMA table_info`) | Exact column name, affinity type, `notnull`, default expression, and `pk` rank across all 13 base tables (`catalog_foods`, `catalog_food_portions`, and 11 `user.db` base tables). | **PASS** |
| `1.5` | Index key order, `unique` flags & `COLLATE NOCASE` metadata | `PRAGMA index_list` & `index_xinfo` verify `idx_catalog_foods_name (name ASC NOCASE)`, `idx_catalog_food_portions_food_sort (unique = 1)`, `idx_custom_foods_active_favorite (deleted_at ASC, is_favorite DESC, name ASC NOCASE)`, `idx_custom_food_portions_food_sort (unique = 1)`, and all 5 other secondary indexes. | **PASS** |
| `1.6` | Foreign key topology (`PRAGMA foreign_key_list`) | Exact 6 FKs in `user.db` and 1 FK in `catalog.db`, all `ON UPDATE NO ACTION ON DELETE CASCADE`; zero outbound FKs from `food_logs`. | **PASS** |
| `1.7` | `AUTOINCREMENT` monotonicity across delete + `VACUUM` | Deleting max row `id = 2` + `VACUUM` still assigns `id = 3` on next insert (`sqlite_sequence` preserved across `custom_foods` and `custom_food_portions`). | **PASS** |
| `1.8` | Read-only `catalog.db` + `TRUNCATE` mode & zero sidecars | Built with `rebuild` + `optimize` + `integrity-check(1)` + `VACUUM`; zero sidecars; read-only open accepts `PRAGMA journal_mode = TRUNCATE`, serves FTS5, and rejects writes (`SQLITE_READONLY`). | **PASS** |
| `1.9` | Per-connection vs persistent pragmas | Second raw connection observes persistent `journal_mode = 'wal'` & `user_version = 2`, while `foreign_keys = 0` & `busy_timeout = 0` reset per connection. | **PASS** |
| `1.10` | OS `chmod 444` `catalog.db` & FTS5 `integrity-check(1)` RW rule (F9) | `integrity-check(1)` fails with `SQLITE_READONLY` on `readOnly: true` and `PRAGMA query_only = ON`, succeeds byte-identically on RW handle; `chmod 444` read-only open supports `TRUNCATE` + FTS5. | **PASS** |
| `1.11` | Zero-Secret / Zero-PII schema boundary | Automated scan across all tables and columns in both DBs confirms zero secret, API key, token, credential, keyset, prompt, image, or `BLOB` columns exist. | **PASS** |
| `1.12` | Room `3.0.3` `FtsTableInfo.parseFtsOptions` & trigger parity (F15, F16) | Proves single-quote FTS5 options fail Room `3.0.3` `parseFtsOptions`, while verbatim §4.4 & §5.14 backtick options and `DELETE FROM custom_foods_fts WHERE rowid=OLD.id` triggers match Room `3.0.3` 100%. | **PASS** |
| `1.13` | Room `3.0.3` `CatalogDatabase` `createFromAsset()` lifecycle (F16) | Simulates `PrePackagedCopySQLiteDriver` + `RoomConnectionManager.checkIdentity` (`BEGIN EXCLUSIVE` -> `onValidateSchema` -> `onPostMigrate` sync triggers -> `room_master_table`) with `integrity-check(1)` passing. | **PASS** |

### Suite 2 — Domain Predicates, Boundary Values, Overflow Ceilings & Type-Affinity Traps (9 Tests)

| Test ID | Verification Case | Acceptance Criteria | Result |
| :---: | :--- | :--- | :---: |
| `2.1` | `IS_FINITE(x)` IEEE-754 & dynamic-type check | Accepts `0.0`, `-0.0`, `0.1`, `1e-12`, `1e308`, `42`; rejects `9e999`, `-9e999`, JS `Infinity`/`-Infinity`/`NaN`, `NULL`, `'abc'`. | **PASS** |
| `2.2` | `IS_ISO_DATE(d)` calendar accuracy | Accepts valid proleptic Gregorian dates (`2024-02-29`, `2000-02-29`, `0000-01-01`, `9999-12-31`); rejects non-leap `02-29`, `04-31`, `02-30`, month `00`/`13`, unpadded, padded, timestamps, `NULL`, integers. | **PASS** |
| `2.3` | `NON_BLANK(s)` whitespace trap (F5) | `trim(s, char(9, 10, 11, 12, 13, 32))` rejects `""`, spaces, `\t`, `\n`, `\r`, `\r\n`, mixed whitespace; accepts valid text, Vietnamese, emoji. | **PASS** |
| `2.4` | `IS_INT(x)` SQLite `TEXT > INTEGER` trap (F6) | Proves `'abc' >= 1`, `1.5 >= 0`, `'ts' >= 0` return `1` natively in SQLite and are caught by `typeof(col) = 'integer'`. | **PASS** |
| `2.5` | Per-table boundary matrix across all 13 base tables | All valid lower/upper boundaries pass (`weight_kg ∈ [1.0, 700.0]`, `grams_per_unit >= 0.1`, `default_quantity > 0.0`, `quantity > 0.0`, `unit_label != 'g'`, `sort_order >= 0`, weightless Quick Add `grams = 0.0` + `2 slices`, `kcal_target >= 1`, `target_weight_change_kg > 0.0`, `timeframe_weeks >= 1`); all out-of-bounds/invalid enums caught. | **PASS** |
| `2.6` | Aggregate `NULL`, `+Inf` `SUM` poisoning, `COLLATE NOCASE` | Empty `SUM`/`AVG` returns `NULL` (`COALESCE` -> `0.0`); `+Inf` poisons `SUM(kcal)` to `Infinity` and is caught by `IS_FINITE`; `COLLATE NOCASE` sorts `'apple' < 'avocado' < 'Banana'`. | **PASS** |
| `2.7` | Hardened §6.3 (provenance + `food_log_portions`) & §6.4 vs `+Inf`/`TEXT`/`BLOB`/child bounds/3VL `NULL` (F8) | Hardened §6.3 catches `+Inf`/`'abc'`/`X'31'` grams, `'g'`/`0.0` portions, zero child IDs, and forged `NULL`/orphan rows; hardened §6.4 catches all 7 invalid plan parameter types/ranges and forged `NULL` columns. | **PASS** |
| `2.8` | Explicit `id <= 0`, `BLOB` in text cols, clock skew, `0000-02-29`, NUL & NBSP | Catches `id = 0` / `-5` in `AUTOINCREMENT` and `BLOB` in `brand`/`notes`; permits `0000-02-29` and clock-skew `updated_at < created_at`; verifies NUL rejection & Unicode NBSP app-layer boundary. | **PASS** |
| `2.9` | IEEE-754 `<= 1e9` overflow ceiling across all 14 `REAL` columns (F21) | Proves two finite `1e308` values overflow `SUM(kcal)` to `+Infinity`; verifies `1e9` passes while `> 1e9` (`1e308`) is rejected across `catalog_foods`, `catalog_food_portions`, `custom_foods`, `custom_food_portions`, `food_logs` (§6.2 & §6.3), `food_log_portions` (§6.2 & §6.3), and `daily_goal_timeframe_plans` (§6.2 & §6.4). | **PASS** |

### Suite 3 — Relational Integrity, Foreign Keys, Cascades, Provenance/Subtype & Snapshot Immunity (10 Tests)

| Test ID | Verification Case | Acceptance Criteria | Result |
| :---: | :--- | :--- | :---: |
| `3.1` | FK enforcement (`ON`) vs orphan detection (`OFF`) | All 7 FKs (6 `user.db` + 1 `catalog.db`) reject nonexistent parents with `foreign_keys = ON`; orphans injected with `OFF` are all reported by `PRAGMA foreign_key_check`. | **PASS** |
| `3.2` | `ON UPDATE NO ACTION` & `ON DELETE CASCADE` | PK updates on referenced `catalog_foods`, `custom_foods`, `food_logs`, `daily_goals` fail with `FOREIGN KEY constraint failed`; parent deletes cascade cleanly to portions and link rows. | **PASS** |
| `3.3` | Historical `food_logs` & `food_log_portions` snapshot immunity | Editing/replacing/deleting `custom_foods` or `custom_food_portions` leaves all linked `food_logs` and `food_log_portions` byte-for-byte unchanged, excludes soft-deleted items from active recents, and keeps §6.3 + `foreign_key_check` at 0 violations. | **PASS** |
| `3.4` | Exhaustive §6.3 provenance matrix (48 combinations) | All 4 `ai_source` × 4 link states (`NONE`, `CAT`, `CUST`, `BOTH`) × 3 gram boundaries (`0.0`, `0.05`, `0.1`) match §6.3 with 100% precision. | **PASS** |
| `3.5` | Exhaustive §6.4 goal subtype matrix (24 combinations) | All 3 `goal_mode` × 4 `goal_direction` × 2 plan states match §6.4 with 100% precision. | **PASS** |
| `3.6` | `ON CONFLICT DO UPDATE` stale-subtype trap & fix (F4) | Reproduces orphaned child violations on `daily_goals` (`TIMEFRAME_PLAN -> MANUAL`) and `food_logs` (`CATALOG -> CLOUD_BYOK`), then verifies explicit transactional delete restores 0 violations. | **PASS** |
| `3.7` | Topological import, rollback, weight resurrection & §8.2 lossless joins | Child-before-parent import fails & rolls back cleanly; weight upsert clears `deleted_at`; §8.2 lossless-join SQL queries (`food_logs` + `food_log_portions`, `custom_foods` default portion, `daily_goals`) match exact 1:1 cardinality. | **PASS** |
| `3.8` | `PRAGMA foreign_keys` inside-tx trap, Copy Yesterday & retired `catalog_food_id` | Proves `PRAGMA foreign_keys = ON` inside `BEGIN` is ignored; 12 same-ms `food_logs` copy + soft-delete/undo succeed; retired `catalog_food_id` leaves `user.db` valid. | **PASS** |
| `3.9` | Soft-delete -> hard-delete parent -> undo soft-delete & `SAVEPOINT` rollback | Undo soft-delete on `food_logs` after `custom_foods` hard-delete preserves snapshot + §6.3 validity; nested `SAVEPOINT` `ROLLBACK TO` inside `BEGIN IMMEDIATE` preserves FKs & FTS5 `integrity-check(1)`. | **PASS** |
| `3.10` | `UNIQUE (food_id, sort_order)` & atomic `BEGIN IMMEDIATE` portion replacement | Duplicate `sort_order` rejected on both portion tables; `1:0..1` `sort_order = 0` join has zero fan-out; atomic `UPDATE` + `DELETE` + `INSERT` replaces portions cleanly. | **PASS** |

### Suite 4 — External-Content FTS5, Sync Triggers, `clearAllTables()` Order, Unicode & Sanitization (9 Tests)

| Test ID | Verification Case | Acceptance Criteria | Result |
| :---: | :--- | :--- | :---: |
| `4.1` | Complete 4-trigger sync lifecycle & statement rollback | Empty `rebuild`, `INSERT`, FTS `UPDATE`, non-FTS `UPDATE`, failed `NOT NULL` `UPDATE`, unreferenced PK `UPDATE`, and `DELETE` all pass `integrity-check(1)`. | **PASS** |
| `4.2` | `INSERT OR REPLACE` corruption & cascade proof vs `ON CONFLICT DO UPDATE` | With `recursive_triggers = OFF`, `INSERT OR REPLACE` leaves ghost tokens missed without `rank = 1`, caught with `rank = 1`, and repaired by `rebuild`; with `ON`, cascade still deletes links; `ON CONFLICT DO UPDATE` preserves both. | **PASS** |
| `4.3` | `unicode61 remove_diacritics 2`, NFC/NFD, prefix, `bm25` weights | Vietnamese, French, Spanish, Portuguese, German, and NFD accents fold cleanly; `bm25(fts, 10.0, 1.0)` ranks `name` over `brand`; malformed syntax throws without DB corruption. | **PASS** |
| `4.4` | Bulk multi-row `UPDATE` (50 rows) & bulk `DELETE` (25 rows) | Single-statement multi-row updates and cascading purges leave FTS5 `integrity-check(1)`, `foreign_key_check`, and §6.3 at 0 errors. | **PASS** |
| `4.5` | `catalog_foods_fts` rebuild -> optimize -> `integrity-check(1)` | Empty and populated `catalog.db` FTS5 builds pass `rebuild`, `optimize`, `integrity-check(1)`, diacritic folding, and `bm25` weighting. | **PASS** |
| `4.6` | `UPDATE OR REPLACE` hazard, `INSERT OR IGNORE`/`DO NOTHING`, & FK-failed `UPDATE` rollback (F12) | `UPDATE OR REPLACE` corrupts FTS5 & cascades links; `INSERT OR IGNORE`/`DO NOTHING` do not duplicate FTS5 entries; failed FK PK `UPDATE` cleanly rolls back `BEFORE`/`AFTER UPDATE` triggers. | **PASS** |
| `4.7` | Real-world FTS5 query crashes & 30+ adversarial sanitizer fuzz inputs (F13) | Proves raw `'coca-cola'`, `"o'brien"`, `'10:00'` throw `SQLITE_ERROR`; verifies NFC sanitizer (`"token"*`) matches real food names and survives 30+ adversarial/injection/10KB inputs cleanly. | **PASS** |
| `4.8` | `INNER JOIN` vs `CROSS JOIN` join-order flip proof on small `custom_foods` (F12) | Proves `INNER JOIN` flips to base-table outer loop on small tables, while `CROSS JOIN` locks FTS5 as outer loop unconditionally. | **PASS** |
| `4.9` | `clearAllTables()` / bulk-clear FTS5 double-delete corruption hazard (F17) | Proves deleting `custom_foods_fts` before `custom_foods` aborts/corrupts with `SQLITE_CORRUPT_VTAB` (`database disk image is malformed`), while deleting `custom_foods` before `custom_foods_fts` passes `integrity-check(1)`. | **PASS** |

### Suite 5 — `EXPLAIN QUERY PLAN` & Index Coverage Verification (3 Tests)

| Test ID | Verification Case | Acceptance Criteria | Result |
| :---: | :--- | :--- | :---: |
| `5.1` | All 18 §7.1 access plans (incl. portion joins) pre- & post-`ANALYZE` | Verified on 2,000 `catalog_foods` (4,000 portions), 500 `custom_foods` (1,000 portions), 2,000 `food_logs` (1,000 portions), 100 `daily_goals`, 365 `weight_logs`, 1,000 `ai_usage_logs`: exact PK searches, `idx_catalog_food_portions_food_sort`, `idx_custom_food_portions_food_sort`, `food_log_portions` PK `LEFT JOIN`, `COVERING INDEX` on all 4 covering tables, zero unexpected `USE TEMP B-TREE`. | **PASS** |
| `5.2` | Index regression guards | Confirms `COLLATE BINARY` on `catalog_foods` and omitting `is_favorite` from `ORDER BY` on `custom_foods` introduce `USE TEMP B-TREE FOR ORDER BY`. | **PASS** |
| `5.3` | 500-ID `IN (...)` batch hydration | `SELECT * FROM catalog_foods WHERE id IN (? ... 500)` uses `INTEGER PRIMARY KEY` search in `< 15 ms` (measured `< 2 ms`). | **PASS** |

### Suite 6 — Multi-Threaded & Multi-Process Concurrency, Deadlock & Pool Stress Tests (9 Tests)

| Test ID | Verification Case | Acceptance Criteria | Result |
| :---: | :--- | :--- | :---: |
| `6.1` | `BEGIN DEFERRED` & `SAVEPOINT`-under-`DEFERRED` deadlock reproductions | Reproduces stale-snapshot (`517`), live lock-upgrade (`5`), and nested `SAVEPOINT`-under-`BEGIN DEFERRED` (`517`) `< 500 ms` aborts ignoring `busy_timeout = 5000`. | **PASS** |
| `6.2` | WAL checkpoint `PASSIVE` vs `TRUNCATE` under open tx AND unclosed cursor | Proves both `BEGIN DEFERRED` and unclosed `SELECT` iterator pin WAL (`TRUNCATE` `busy = 1`), while `PASSIVE` and `VACUUM INTO ?` stay non-blocking and closing reader/cursor zeroes `-wal`. | **PASS** |
| `6.3` | `busy_timeout = 0` & `TRUNCATE` journal-mode contention | Proves `busy_timeout = 0` fails concurrent `BEGIN IMMEDIATE` and `TRUNCATE` reader `SHARED` lock blocks writer `COMMIT`. | **PASS** |
| `6.4` | WAL MVCC torn-read prevention | Proves concurrent reader never observes intermediate parent-updated/child-uncleaned state during `daily_goals` transition. | **PASS** |
| `6.5` | **8-thread mixed stress** (`6` writers × `140` tx = `840` tx incl. `custom_food_portions` & `food_log_portions` + `1` reader × `250` batches + `1` `VACUUM INTO` × `4` backups + read-only `catalog.db`) | Completes in **~1.20 s** with **0 deadlocks, 0 errors, 0 lost writes**, clean `wal_checkpoint(TRUNCATE)`, full §6.2–§6.4 + FTS5 `integrity-check(1)`, and `4/4` valid snapshots. | **PASS** |
| `6.6` | `VACUUM INTO ?` during open uncommitted `BEGIN IMMEDIATE` writer | Completes in `< 50 ms` without blocking, captures clean pre-commit MVCC snapshot excluding partial uncommitted writes, and lets writer `COMMIT` cleanly. | **PASS** |
| `6.7` | **10-thread hot-spot contention** (`6` single-row hot-spot writers × `120` tx = `720` tx incl. portion replacement & `food_log_portions` + `2` live invariant auditors × `150` = `300` real-time checks + `2` simultaneous `VACUUM INTO` × `3` = `6` backups) | Completes in **~1.13 s** with **0 deadlocks, 0 errors, 0 real-time torn reads**, 0 leaked `SAVEPOINT` FTS5 tokens, clean `wal_checkpoint(TRUNCATE)`, and `6/6` valid snapshots. | **PASS** |
| `6.8` | Room `3.0.3` `PRAGMA query_only = 1` reader guard & non-transactional `@Upsert` lost-write race (F18) | Verifies `query_only = 1` blocks writes (`SQLITE_READONLY`), reproduces unwrapped 2-step `EntityUpsertAdapter` lost update on concurrent `DELETE`, and proves `BEGIN IMMEDIATE` + `ON CONFLICT DO UPDATE` eliminates it. | **PASS** |
| `6.9` | **7-process OS kernel file-lock & `-shm` WAL stress** (`4` child OS writer processes × `100` tx = `400` tx + `2` child live auditor processes × `100` = `200` audits + `1` child `VACUUM INTO` process × `4` backups) (F22) | Completes in **~0.55 s** across 7 separate OS processes with **0 deadlocks, 0 `SQLITE_BUSY`, 0 torn reads, 0 lost writes**, clean `wal_checkpoint(TRUNCATE)`, and `4/4` valid snapshots. | **PASS** |

### Suite 7 — WAL-Safe Backup (`VACUUM INTO`), 29 Adversarial Restore Security Cases & Crash Recovery (7 Tests)

| Test ID | Verification Case | Acceptance Criteria | Result |
| :---: | :--- | :--- | :---: |
| `7.1` | Live `VACUUM INTO ?` completeness & guards | Captures uncheckpointed WAL frames (`wal_autocheckpoint = 0`), outputs standalone `(1, 1)` file with zero sidecars, preserves `user_version = 2`, triggers, `sqlite_sequence` (`custom_foods` & `custom_food_portions`), and FTS5; rejects inside-tx and pre-existing target. | **PASS** |
| `7.2` | **15 core restore-validator rejection cases** (§7.3, F11) | Rejects: (1) `< 100`-byte truncated; (2) non-SQLite junk; (3) raw WAL `(2,2)`; (4) corrupted B-tree; (5) `user_version = 0`, `1`, & `99`; (6) missing `daily_goal_timeframe_plans`, `custom_food_portions`, or `food_log_portions`; (7) §6.4 violation; (8) plain non-FTS5 table `custom_foods_fts`; (9) missing FTS5 trigger; (10) missing `weight_logs` column; (11) §6.2 domain violation (`2023-02-29`, `-5.0` kg); (12) invalid `food_log_portions` (`unit_label = 'g'` and `quantity = 0`). | **PASS** |
| `7.3` | Atomic restore (with pre-swap writable staging FTS5 verification) & mid-restore crash rollback | Full stage -> `trusted_schema = OFF` + full schema/domain + writable staging FTS5 `rebuild` & `integrity-check(1)` -> rollback snapshot -> marker -> close -> purge sidecars -> atomic rename -> reopen -> cleanup; simulated crash auto-recovers from `user.db.rollback`. | **PASS** |
| `7.4` | `ATTACH DATABASE` backup isolation | `VACUUM INTO ?` on `user.db` while `catalog.db` is `ATTACH`ed vacuums only `main` and never leaks `catalog_foods`. | **PASS** |
| `7.5` | Stale `-wal` sidecar overwrite corruption proof (F10) | Proves leaving old `user.db-wal` behind silently replays old data over a clean `(1, 1)` restore on WAL reopen, while purging `-wal`/`-shm`/`-journal` preserves restored data 100%. | **PASS** |
| `7.6` | WAL sudden-crash recovery (deleted `-shm`, intact `-wal`) | Deleting `-shm` while uncheckpointed frames sit in `-wal` recovers 100% of committed `custom_foods`, `food_logs`, FKs, `daily_goals`, and FTS5 on fresh open. | **PASS** |
| `7.7` | **14 advanced restore security & Room-parity attacks** + `ANALYZE` acceptance (F15, F19, F20) | Accepts valid `ANALYZE` (`sqlite_stat1`) + `android_metadata` backups; rejects: Trojan trigger (`evil_wipe`), rogue view, rogue extra table, `WITHOUT ROWID` base table, single-quote FTS5 options, missing FK (`food_log_custom_sources` / `food_log_portions`), wrong index sort order, non-unique `idx_custom_food_portions_food_sort`, mismatched `room_master_table` `identity_hash`, `sqlite_sequence` `INT64_MAX` bricking & stale `seq < MAX(id)` on both `custom_foods` & `custom_food_portions`, and tampered `custom_foods_fts_config`. | **PASS** |

### Suite 8 — 5-Year Heavy-User Scale & Latency Benchmarks (1 Comprehensive Suite)

Tested on **10,000 `catalog_foods` + 30,000 `catalog_food_portions`**, **1,000 `custom_foods` + 2,500 `custom_food_portions`**, **15,000 `food_logs` + 12,000 `food_log_portions`** (~8 meals/day for 5.1 years) + link rows, **100 `daily_goals`**, **1,825 `weight_logs`** (5 years daily), and **5,000 `ai_usage_logs`** (post-`ANALYZE`):

| Workload | Target SLO | Measured p50 | Measured p95 | Status |
| :--- | :---: | :---: | :---: | :---: |
| `catalog_foods` FTS5 `bm25` + default portion top-50 (10k / 30k) | `< 25 ms` | `0.94 ms` | `1.12 ms` | **PASS** |
| `catalog_foods` `COLLATE NOCASE` browse + default portion top-50 (10k / 30k) | `< 25 ms` | `0.08 ms` | `0.09 ms` | **PASS** |
| `catalog_food_portions` by `catalog_food_id` (30k portions) | `< 25 ms` | `0.05 ms` | `0.06 ms` | **PASS** |
| `custom_foods` FTS5 `bm25` + default portion top-50 (1k / 2.5k) | `< 25 ms` | `0.17 ms` | `0.19 ms` | **PASS** |
| `custom_foods` active favorites + default portion (1k / 2.5k) | `< 25 ms` | `0.03 ms` | `0.04 ms` | **PASS** |
| `custom_food_portions` by `custom_food_id` (2.5k portions) | `< 25 ms` | `0.01 ms` | `0.01 ms` | **PASS** |
| `food_logs` + `food_log_portions` single-day diary load (15k / 12k) | `< 25 ms` | `0.01 ms` | `0.02 ms` | **PASS** |
| `food_logs` single-day macro `SUM` (15k rows) | `< 25 ms` | `0.00 ms` | `0.01 ms` | **PASS** |
| Recent catalog foods `GROUP BY` top-20 (15k logs) | `< 50 ms` | `0.94 ms` | `1.17 ms` | **PASS** |
| Recent custom foods `GROUP BY` top-20 (15k logs) | `< 50 ms` | `1.14 ms` | `1.45 ms` | **PASS** |
| `daily_goals` as-of-date + `LEFT JOIN` plan (100 goals) | `< 25 ms` | `0.00 ms` | `0.01 ms` | **PASS** |
| `weight_logs` 7-day rolling `AVG` (1,825 rows) | `< 25 ms` | `0.00 ms` | `0.00 ms` | **PASS** |
| `ai_usage_logs` windowed `GROUP BY` (5k rows) | `< 25 ms` | `0.19 ms` | `0.25 ms` | **PASS** |
| Full `VACUUM INTO` backup (15k logs, 12k portions, 1k custom, FTS5) | `< 500 ms` | — | `21.4 ms` *(single run)* | **PASS** |
| `PRAGMA integrity_check` + FTS5 `integrity-check(1)` | `< 250 ms` | — | `17.7 ms` *(single run)* | **PASS** |

### Suite 9 — Native `BundledSQLiteDriver 2.7.1` (`SQLite 3.50.1`, `THREADSAFE=2`, `ENABLE_STAT4`) Verification (10 Tests)

| Test ID | Verification Case | Acceptance Criteria | Result |
| :---: | :--- | :--- | :---: |
| `9.1` | Native `BundledSQLiteDriver` compile & pragma defaults | Confirms SQLite `3.50.1`, `threadingMode = 2` (`THREADSAFE=2`), `ENABLE_FTS5`, `ENABLE_STAT4`, `recursive_triggers = 0`, `foreign_keys = 0`, `busy_timeout = 0`. | **PASS** |
| `9.2` | Verbatim §4.4 & §5.14 DDL idempotency on `BundledSQLiteDriver` | Both verbatim v2 DDL blocks execute twice cleanly with `integrity_check = 'ok'`, `foreign_key_check = 0`, `user_version = 2`, `delete`/`wal` journal modes. | **PASS** |
| `9.3` | Room `3.0.3` `FtsTableInfo` backtick parity, 4 triggers & UNIQUE portion indexes (F15, F16) | `sqlite_master` FTS5 SQL on `BundledSQLiteDriver` parses to exact Room `3.0.3` backtick options; all 4 sync triggers and both unique portion indexes installed. | **PASS** |
| `9.4` | Unicode diacritics (`Phở Bò`, `Crème Brûlée`, NFD) & `integrity-check(1)` | `unicode61 remove_diacritics 2` folds NFC/NFD multi-language accents across `INSERT`/`UPDATE` and passes `integrity-check(1)`. | **PASS** |
| `9.5` | `recursive_triggers = 0` `INSERT OR REPLACE` FTS5 corruption & cascade proof | Proves raw `BundledSQLiteDriver` (`recursive_triggers = 0`) corrupts FTS5 and cascades `food_log_custom_sources` on `INSERT OR REPLACE`, while `ON CONFLICT DO UPDATE` preserves both. | **PASS** |
| `9.6` | `clearAllTables()` entity-order `SQLITE_CORRUPT_VTAB (267)` hazard (F17) | Proves `DELETE FROM custom_foods_fts` before `custom_foods` fails with error `267` (`database disk image is malformed`), while base-before-FTS passes `integrity-check(1)` and cascades `custom_food_portions`. | **PASS** |
| `9.7` | `ENABLE_STAT4` (`sqlite_stat1` + `sqlite_stat4`) post-`ANALYZE` query plans incl. portion joins | Verifies `ANALYZE` populates both `sqlite_stat1` and `sqlite_stat4` and preserves §7.1 covering-index / zero-temp-sort plans across portion joins. | **PASS** |
| `9.8` | Verbatim §6.3 (provenance + `food_log_portions`) & §6.4 queries, `<= 1e9` ceiling, & snapshot immunity | Verifies snapshot immunity on `custom_food_portions` + `custom_foods` hard-delete and catches `> 1e9` overflow values and `unit_label = 'g'` in §6.3 and §6.4 on `BundledSQLiteDriver`. | **PASS** |
| `9.9` | **6-thread Room-style pool stress on `THREADSAFE=2` `BundledSQLiteDriver`** | `1` confined writer (`250` `BEGIN IMMEDIATE` multi-table tx incl. `custom_food_portions` replace + `food_log_portions`) + `4` confined `PRAGMA query_only = 1` readers (`400` live MVCC audits) + `1` concurrent `VACUUM INTO` backup (`4` snapshots) -> **0 deadlocks, 0 errors, clean `wal_checkpoint(TRUNCATE)`**. | **PASS** |
| `9.10` | `BundledSQLite.SQLITE_OPEN_READONLY` `catalog.db` & `trusted_schema = OFF` | Verifies `driver.open(catPath, SQLITE_OPEN_READONLY)` accepts `PRAGMA journal_mode = TRUNCATE`, serves FTS5 + portion joins, and blocks writes & `integrity-check(1)`. | **PASS** |

---

## 5. Android Room `3.0.3` + `BundledSQLiteDriver 2.7.1` Implementation Gate Checklist

When implementing Milestones 1–4 in Kotlin (`app/src/main/java/com/kcalio/app/data/local/`), enforce every verified contract below:

1. **`@Database` Entity Ordering & Exported Schema Parity (`exportSchema = true`):**
   * In `UserDatabase`, declare `CustomFoodEntity::class` **strictly before** `CustomFoodFts::class` in `@Database(entities = [...])` so `clearAllTables()` never hits `SQLITE_CORRUPT_VTAB (267)` (F17).
   * Declare `@Index(name = "idx_custom_foods_active_favorite", value = ["deleted_at", "is_favorite", "name"], orders = [Index.Order.ASC, Index.Order.DESC, Index.Order.ASC])`, `@Index(name = "idx_custom_food_portions_food_sort", value = ["custom_food_id", "sort_order"], unique = true)` (and explicit `name = "idx_..."` on all 7 secondary indexes in `user.db` and 2 in `catalog.db`) plus `@ColumnInfo(collate = ColumnInfo.NOCASE)` on `catalog_foods.name` and `custom_foods.name`.
   * Diff generated `schemas/.../CatalogDatabase/2.json` and `.../UserDatabase/2.json` against [`database-schema.md`](database-schema.md) §4.4 & §5.14.
2. **Decorating `BundledSQLiteDriver` & Per-Connection Pragmas (F18):**
   * Wrap `BundledSQLiteDriver()` in a small `SQLiteDriver` decorator that executes `PRAGMA busy_timeout = 5000;` on **every** opened connection (do **not** rely on `RoomDatabase.Callback.onOpen`, which Room `3.0.3` runs only on connection #1 while defaulting connections #2–#5 to `3000 ms`).
   * Configure `CatalogDatabase` with `.setJournalMode(RoomDatabase.JournalMode.TRUNCATE)`, zero write DAOs, and one-shot `suspend fun` read DAOs (avoiding `Flow` on `CatalogDao` so `InvalidationTracker.syncTriggers()` never acquires a `BEGIN IMMEDIATE` lock on `catalog.db`).
   * Never share a raw `BundledSQLiteDriver().open(...)` connection across threads without a `Mutex` or `SQLITE_OPEN_FULLMUTEX` (`THREADSAFE=2`).
3. **Coroutine Transactions, Conflict Handling & Subtype Cleanup (F4, F18):**
   * Execute all multi-table mutations (`DiaryRepository.logFood`, `GoalRepository.saveGoal`, Replace-All JSON import) inside `userDatabase.useWriterConnection { it.immediateTransaction { ... } }` (or DAO `@Transaction suspend fun`), **never** escaping the coroutine scope (`ConnectionElement`) while holding the writer connection, and **never** calling write DAOs inside `useReaderConnection`.
   * Never use `@Insert(onConflict = OnConflictStrategy.REPLACE)` or `@Update(onConflict = OnConflictStrategy.REPLACE)` on `custom_foods`, `food_logs`, or `daily_goals`; wrap `@Upsert` or `INSERT ... ON CONFLICT DO UPDATE` in an `IMMEDIATE` transaction and explicitly delete obsolete rows in `daily_goal_timeframe_plans`, `food_log_catalog_sources`, or `food_log_custom_sources` on mode/provenance transitions.
   * Use `CROSS JOIN` on all `catalog_foods_fts` and `custom_foods_fts` `MATCH` queries, passing all user search text through `Fts5QuerySanitizer` (`NFC` -> `"token"*`).
4. **Hardened SAF `.sqlite` Backup & Restore (`WalSafeSqliteBackupManager`, F10, F19, F20):**
   * Backup: run `VACUUM INTO ?` outside any transaction targeting a fresh temp file, stream to SAF `"wt"`, and delete temp files.
   * Restore: copy SAF input to `user.db.staging`; validate header (`size >= 100`, magic, bytes `18..19 != 2`); open `user.db.staging` with `PRAGMA trusted_schema = OFF; PRAGMA cell_size_check = ON;`; verify `PRAGMA integrity_check == "ok"`, `user_version == 2`, `PRAGMA foreign_key_check` empty, `0` views, exact 4 FTS5 triggers (zero Trojan triggers), exact 18-table allowlist (allowing optional `sqlite_stat1`/`sqlite_stat4`/`android_metadata`, zero `WITHOUT ROWID` base tables), full `TableInfo`/`FtsTableInfo`/6-FK/7-index parity (incl. unique `idx_custom_food_portions_food_sort`), `room_master_table` `id = 42` `identity_hash`, 64-bit `sqlite_sequence` bounds (`MAX(id) <= seq <= 9000000000000000000` across all 4 `AUTOINCREMENT` tables), all §6.2–§6.4 row audits, and writable staging FTS5 `'rebuild'` + `'integrity-check'` (`rank = 1`) **before** touching live `user.db`. Then under `UserDatabaseHolder` `Mutex`: snapshot `user.db.rollback`, write `user.db.restore_in_progress`, close `UserDatabase`, **purge `-wal`, `-shm`, `-journal`**, atomically move `user.db.staging -> user.db`, reopen Room, and remove marker/rollback.

---

## 6. Cross-Document Sync Status for `requirements.md` (F7 — Resolved)

[`requirements.md`](requirements.md) has been updated to match [`database-schema.md`](database-schema.md) v2:
* **§4.1 & §4.2 (`CatalogDatabase` & `UserDatabase` v2):** Updated to `catalog_food_portions`, `custom_food_portions`, `food_log_catalog_sources`, `food_log_custom_sources`, `food_log_portions`, and `daily_goal_timeframe_plans` (`user_version = 2`).
* **§6.5 (Hybrid Catalog Reconciliation):** Updated prose from `sourceFoodType` to `food_log_custom_sources` + `custom_food_portions` + `food_log_portions`.
* **§7.3 (WAL-Safe `.sqlite` Restore):** Updated to `user_version == 2` and all 11 required base tables + FTS5/metadata tables per [`database-schema.md`](database-schema.md) §7.3 Check #1–#5.

---

## 7. Execution Commands & CI Release Gate

### Primary Real-SQLite Suite (61 Tests — `node:sqlite` + Threads + 7-Process OS WAL Stress)

```powershell
node scripts/verify-database-schema.cjs
```

### Native `BundledSQLiteDriver 2.7.1` Suite (10 Tests — Android/KMP Bundled C SQLite `3.50.1`, `THREADSAFE=2`, `ENABLE_STAT4`)

```powershell
node scripts/run-bundled-sqlite-verify.cjs
```

### Multi-Run Concurrency & Multi-Process Soak Gate (3× Consecutive Runs = 213 Real-SQLite Tests)

```powershell
for ($i = 1; $i -le 3; $i++) {
    node scripts/verify-database-schema.cjs; if ($LASTEXITCODE -ne 0) { exit 1 }
    node scripts/run-bundled-sqlite-verify.cjs; if ($LASTEXITCODE -ne 0) { exit 1 }
}
```

* **Disk Hygiene:** All test databases, `-wal`/`-shm` sidecars, and `VACUUM INTO` snapshots execute inside ephemeral `os.tmpdir()` directories cleaned up automatically after every test. Zero `.db` or `.sqlite` artifacts are written to the repository.
* **CI Release Gate:** Both suites MUST exit with code `0` (`61 / 61 PASS` + `10 / 10 PASS` = **`71 / 71 PASS`**, `0` failures).
