# Kcalio — Database Schema (3NF / BCNF)

> **Engine:** Local SQLite 3 with FTS5 (`unicode61` tokenizer, `remove_diacritics 2`)  
> **Schema Version:** `PRAGMA user_version = 2` (both databases)  
> **Normalization:** Verified **3NF** and **BCNF** across all 13 base tables (see §8)

Kcalio stores all structured data across **two local SQLite databases**:

| Database File | Access Mode | Journal Mode | Schema Version | Objects |
| :--- | :--- | :--- | :---: | :--- |
| `catalog.db` | Read-Only | `DELETE` *(packaged single file, no sidecars)*; opened `TRUNCATE` *(non-WAL)* | `2` | 2 base tables (`catalog_foods`, `catalog_food_portions`), 1 FTS5 virtual table (`catalog_foods_fts`), 1 same-DB foreign key, 2 secondary indexes (1 unique) |
| `user.db` | Read-Write | `WAL` *(snapshots via `VACUUM INTO` use `DELETE`)* | `2` | 11 base tables, 1 FTS5 virtual table (`custom_foods_fts`), 4 FTS5 sync triggers, 6 same-DB foreign keys, 7 secondary indexes (1 unique) |

---

## 1. Schema Conventions

* **Identifiers:** All SQLite tables, virtual tables, columns, indexes, and triggers use `snake_case`.
* **Calendar Dates (`TEXT`):** Canonical ISO-8601 local calendar date strings `YYYY-MM-DD`, never Unix epoch timestamps.
* **Timestamps (`INTEGER`):** UTC Unix epoch milliseconds (`>= 0`).
* **Booleans (`INTEGER`):** `0` (`false`) or `1` (`true`).
* **Soft Deletes (`INTEGER` nullable):** `custom_foods`, `food_logs`, and `weight_logs` use a nullable `deleted_at` UTC epoch-millisecond tombstone (`NULL` = active; non-null = soft-deleted). Active queries, aggregations, and FTS5 joins filter `deleted_at IS NULL`.
* **Foreign Keys & Snapshot Immunity (`PRAGMA foreign_keys = ON`):** Same-database 1:0..1 subtype, link, and portion tables enforce SQLite `FOREIGN KEY` constraints (`ON UPDATE NO ACTION ON DELETE CASCADE`): `catalog_food_portions.catalog_food_id -> catalog_foods.id` (in `catalog.db`), and in `user.db`: `custom_food_portions.custom_food_id -> custom_foods.id`, `food_log_catalog_sources.food_log_id -> food_logs.id`, `food_log_custom_sources.food_log_id -> food_logs.id`, `food_log_custom_sources.custom_food_id -> custom_foods.id`, `food_log_portions.food_log_id -> food_logs.id`, and `daily_goal_timeframe_plans.effective_date_iso -> daily_goals.effective_date_iso`. Because `food_logs` and `food_log_portions` store self-contained point-in-time nutrition and portion snapshots and hold **no** foreign keys to `catalog_food_portions` or `custom_food_portions`, editing, soft-deleting, or hard-deleting `custom_foods` or `custom_food_portions` NEVER mutates or deletes historical `food_logs` or `food_log_portions` rows (hard-deleting a `custom_foods` row cascades only to `custom_food_portions` and its optional link row in `food_log_custom_sources`). Cross-database references (`catalog_favorites.catalog_food_id` and `food_log_catalog_sources.catalog_food_id`, pointing from `user.db` to `catalog.db`) remain logical only because SQLite forbids cross-database foreign keys and newer `catalog.db` releases may retire older USDA `fdc_id`s.
* **Singular `unit_label` & Default Portion Contract:** Portion tables (`catalog_food_portions`, `custom_food_portions`, `food_log_portions`) store strictly **singular** `unit_label` values (e.g., `'piece'`, `'slice'`, `'cup'`, `'bowl'`, `'tbsp'`, `'oz'`), never redundant `plural_label` columns (pluralization is computed deterministically in Kotlin) and never `'g'` (grams are universal on `food_logs.grams`). `sort_order = 0` in `catalog_food_portions` / `custom_food_portions` is the single source of truth for a food's default serving (falling back to `100g` when no portion rows exist).
* **External-Content FTS5:** Full-text search virtual tables bind to their base table via ``content=`<table>` `` and ``content_rowid=`id` `` with ``tokenize=`unicode61 remove_diacritics 2` `` (using backtick delimiters to match Room `3.0.3`'s `FtsTableInfo` option parser verbatim) so searchable text is not duplicated on disk.
* **Third Normal Form (3NF / BCNF):** Every base table has strictly atomic homogeneous domains (no polymorphic foreign keys), no redundant cross-table default serving columns, no `unit_label -> plural_label` transitive dependencies, and zero conditional/subtype dependencies (formal verification in §8).

---

## 2. Entity-Relationship Diagram & Relationships

> Solid lines represent physical same-database constraints or bindings (FTS5 external-content `rowid = id` bindings and SQLite `FOREIGN KEY` constraints). Dashed lines represent logical cross-database references (`user.db` -> `catalog.db`) without SQLite `FOREIGN KEY` constraints. `weight_logs` and `ai_usage_logs` are standalone tables in `user.db`.

```mermaid
erDiagram
    CATALOG_FOODS ||--|| CATALOG_FOODS_FTS : "external content (rowid = id)"
    CATALOG_FOODS ||--o{ CATALOG_FOOD_PORTIONS : "FK (catalog_food_id, CASCADE)"
    CUSTOM_FOODS ||--|| CUSTOM_FOODS_FTS : "external content (rowid = id)"
    CUSTOM_FOODS ||--o{ CUSTOM_FOOD_PORTIONS : "FK (custom_food_id, CASCADE)"
    CATALOG_FOODS |o..o| CATALOG_FAVORITES : "logical cross-DB ref (id = catalog_food_id)"
    FOOD_LOGS ||--o| FOOD_LOG_CATALOG_SOURCES : "FK (id = food_log_id, CASCADE)"
    CATALOG_FOODS |o..o{ FOOD_LOG_CATALOG_SOURCES : "logical cross-DB ref (id = catalog_food_id)"
    FOOD_LOGS ||--o| FOOD_LOG_CUSTOM_SOURCES : "FK (id = food_log_id, CASCADE)"
    CUSTOM_FOODS ||--o{ FOOD_LOG_CUSTOM_SOURCES : "FK (custom_food_id, CASCADE)"
    FOOD_LOGS ||--o| FOOD_LOG_PORTIONS : "FK (id = food_log_id, CASCADE)"
    DAILY_GOALS ||--o| DAILY_GOAL_TIMEFRAME_PLANS : "FK (effective_date_iso, CASCADE)"

    CATALOG_FOODS {
        INTEGER id PK "USDA fdc_id or curated >= 90000000 (> 0)"
        TEXT name "COLLATE NOCASE"
        TEXT brand "default ''"
        REAL kcal_per_100g "0.0..1e9"
        REAL protein_per_100g "0.0..1e9"
        REAL carbs_per_100g "0.0..1e9"
        REAL fat_per_100g "0.0..1e9"
    }

    CATALOG_FOOD_PORTIONS {
        INTEGER id PK "INTEGER PRIMARY KEY (> 0)"
        INTEGER catalog_food_id FK "-> catalog_foods.id (CASCADE)"
        TEXT unit_label "NON_BLANK singular, lower != 'g'"
        REAL grams_per_unit "0.1..1e9"
        REAL default_quantity "> 0.0..1e9, default 1.0"
        INTEGER sort_order ">= 0, UNIQUE(catalog_food_id, sort_order)"
    }

    CATALOG_FOODS_FTS {
        INTEGER rowid "-> catalog_foods.id"
        TEXT name
        TEXT brand
    }

    CUSTOM_FOODS {
        INTEGER id PK "AUTOINCREMENT"
        TEXT name "COLLATE NOCASE"
        TEXT brand "default ''"
        REAL kcal_per_100g "0.0..1e9"
        REAL protein_per_100g "0.0..1e9"
        REAL carbs_per_100g "0.0..1e9"
        REAL fat_per_100g "0.0..1e9"
        INTEGER is_favorite "0 or 1, default 0"
        INTEGER created_at "UTC epoch ms >= 0"
        INTEGER updated_at "UTC epoch ms >= 0"
        INTEGER deleted_at "nullable tombstone"
    }

    CUSTOM_FOOD_PORTIONS {
        INTEGER id PK "AUTOINCREMENT"
        INTEGER custom_food_id FK "-> custom_foods.id (CASCADE)"
        TEXT unit_label "NON_BLANK singular, lower != 'g'"
        REAL grams_per_unit "0.1..1e9"
        REAL default_quantity "> 0.0..1e9, default 1.0"
        INTEGER sort_order ">= 0, UNIQUE(custom_food_id, sort_order)"
    }

    CUSTOM_FOODS_FTS {
        INTEGER rowid "-> custom_foods.id"
        TEXT name
        TEXT brand
    }

    CATALOG_FAVORITES {
        INTEGER catalog_food_id PK "USDA fdc_id (> 0)"
        INTEGER created_at "UTC epoch ms >= 0"
    }

    FOOD_LOGS {
        INTEGER id PK "AUTOINCREMENT"
        TEXT date_iso "YYYY-MM-DD"
        TEXT meal_slot "BREAKFAST|LUNCH|DINNER|SNACKS"
        TEXT food_name "snapshotted"
        REAL grams "snapshotted 0.0..1e9"
        REAL kcal "snapshotted 0.0..1e9"
        REAL protein_g "snapshotted 0.0..1e9"
        REAL carbs_g "snapshotted 0.0..1e9"
        REAL fat_g "snapshotted 0.0..1e9"
        TEXT ai_source "MANUAL|CATALOG|CLOUD_BYOK|ON_DEVICE_NANO"
        TEXT notes "default ''"
        INTEGER created_at "UTC epoch ms >= 0"
        INTEGER updated_at "UTC epoch ms >= 0"
        INTEGER deleted_at "nullable tombstone"
    }

    FOOD_LOG_CATALOG_SOURCES {
        INTEGER food_log_id PK,FK "-> food_logs.id"
        INTEGER catalog_food_id "USDA fdc_id (> 0)"
    }

    FOOD_LOG_CUSTOM_SOURCES {
        INTEGER food_log_id PK,FK "-> food_logs.id"
        INTEGER custom_food_id FK "-> custom_foods.id (> 0)"
    }

    FOOD_LOG_PORTIONS {
        INTEGER food_log_id PK,FK "-> food_logs.id (CASCADE)"
        REAL quantity "snapshotted > 0.0..1e9"
        TEXT unit_label "snapshotted NON_BLANK, lower != 'g'"
    }

    DAILY_GOALS {
        TEXT effective_date_iso PK "YYYY-MM-DD"
        TEXT goal_mode "TIMEFRAME_PLAN|MANUAL"
        TEXT goal_direction "LOSE|MAINTAIN|GAIN"
        INTEGER kcal_target ">= 1"
        INTEGER protein_target_g ">= 0"
        INTEGER carbs_target_g ">= 0"
        INTEGER fat_target_g ">= 0"
        INTEGER updated_at "UTC epoch ms >= 0"
    }

    DAILY_GOAL_TIMEFRAME_PLANS {
        TEXT effective_date_iso PK,FK "-> daily_goals.effective_date_iso"
        REAL target_weight_change_kg "> 0.0"
        INTEGER timeframe_weeks ">= 1"
    }

    WEIGHT_LOGS {
        TEXT date_iso PK "YYYY-MM-DD"
        REAL weight_kg "1.0..700.0"
        INTEGER updated_at "UTC epoch ms >= 0"
        INTEGER deleted_at "nullable tombstone"
    }

    AI_USAGE_LOGS {
        INTEGER id PK "AUTOINCREMENT"
        INTEGER timestamp_epoch_ms "UTC epoch ms >= 0"
        TEXT engine "CLOUD_BYOK|ON_DEVICE_NANO"
        INTEGER success "0 or 1"
    }
```

### Relationship Summary

| Source | Target | Kind | Cardinality | Notes |
| :--- | :--- | :--- | :---: | :--- |
| `catalog_foods_fts.rowid` | `catalog_foods.id` | Physical (FTS5 external content) | `1 : 1` | Same DB (`catalog.db`); prebuilt read-only inverted index. |
| `catalog_food_portions.catalog_food_id` | `catalog_foods.id` | Physical FK (`ON DELETE CASCADE`) | `0..N : 1` | Same DB (`catalog.db`); `UNIQUE (catalog_food_id, sort_order)` where `sort_order = 0` is default serving. |
| `custom_foods_fts.rowid` | `custom_foods.id` | Physical (FTS5 external content) | `1 : 1` | Same DB (`user.db`); synchronized via 4 SQLite triggers on `custom_foods`. |
| `custom_food_portions.custom_food_id` | `custom_foods.id` | Physical FK (`ON DELETE CASCADE`) | `0..N : 1` | Same DB (`user.db`); `UNIQUE (custom_food_id, sort_order)` where `sort_order = 0` is default serving. |
| `catalog_favorites.catalog_food_id` | `catalog_foods.id` | Logical (Cross-DB) | `0..1 : 0..1` | No FK; PK prevents duplicate favorites per `fdc_id`; retired IDs in a newer `catalog.db` may be absent. |
| `food_log_catalog_sources.food_log_id` | `food_logs.id` | Physical FK (`ON DELETE CASCADE`) | `0..1 : 1` | Same DB (`user.db`); exists iff `food_logs.ai_source = 'CATALOG'`. |
| `food_log_catalog_sources.catalog_food_id` | `catalog_foods.id` | Logical (Cross-DB) | `0..N : 0..1` | No FK; snapshots on `food_logs` decouple historical entries from catalog updates or retired `fdc_id`s. |
| `food_log_custom_sources.food_log_id` | `food_logs.id` | Physical FK (`ON DELETE CASCADE`) | `0..1 : 1` | Same DB (`user.db`); mutually exclusive with `food_log_catalog_sources`; allowed only when `ai_source != 'CATALOG'`. |
| `food_log_custom_sources.custom_food_id` | `custom_foods.id` | Physical FK (`ON DELETE CASCADE`) | `0..N : 1` | Same DB (`user.db`); edits or soft-deletes on `custom_foods` leave both link and log intact; hard-deletes remove only the link row, leaving `food_logs` immutable. |
| `food_log_portions.food_log_id` | `food_logs.id` | Physical FK (`ON DELETE CASCADE`) | `0..1 : 1` | Same DB (`user.db`); stores snapshotted non-gram portion `(quantity, unit_label)` for any `food_logs` row; no FK to `*_food_portions`. |
| `daily_goal_timeframe_plans.effective_date_iso` | `daily_goals.effective_date_iso` | Physical FK (`ON DELETE CASCADE`) | `0..1 : 1` | Same DB (`user.db`); exists iff `goal_mode = 'TIMEFRAME_PLAN'` and `goal_direction IN ('LOSE', 'GAIN')`. |
| `weight_logs`, `ai_usage_logs` | *(none)* | Standalone | — | Independent tables in `user.db` with no inbound or outbound references. |

---

## 3. Closed-Domain Text Columns

All enumerated columns store uppercase `TEXT` values:

| Database | Table.Column | Nullable | Allowed Values |
| :--- | :--- | :---: | :--- |
| `user.db` | `food_logs.meal_slot` | No | `'BREAKFAST'`, `'LUNCH'`, `'DINNER'`, `'SNACKS'` |
| `user.db` | `food_logs.ai_source` | No | `'MANUAL'`, `'CATALOG'`, `'CLOUD_BYOK'`, `'ON_DEVICE_NANO'` |
| `user.db` | `daily_goals.goal_mode` | No | `'TIMEFRAME_PLAN'`, `'MANUAL'` |
| `user.db` | `daily_goals.goal_direction` | No | `'LOSE'`, `'MAINTAIN'`, `'GAIN'` |
| `user.db` | `ai_usage_logs.engine` | No | `'CLOUD_BYOK'`, `'ON_DEVICE_NANO'` |

---

## 4. `catalog.db` Schema (Read-Only, Version 2)

### 4.1 `catalog_foods`

Pre-packaged USDA FoodData Central (*Foundation Foods* + *SR Legacy*) and curated Philippine food reference table. Strictly read-only at runtime.

| Column | SQLite Type | Nullable | Default | Constraints & Notes |
| :--- | :--- | :---: | :--- | :--- |
| `id` | `INTEGER` | No | — | **PRIMARY KEY** (non-autoincrement). Stable USDA `fdc_id` (`> 0`) or curated ID (`>= 90000000`). |
| `name` | `TEXT COLLATE NOCASE` | No | — | Non-blank food name. Indexed in `idx_catalog_foods_name` and `catalog_foods_fts`. |
| `brand` | `TEXT` | No | `''` | Optional brand/category label (`''` for generic foods). Indexed in `catalog_foods_fts`. |
| `kcal_per_100g` | `REAL` | No | — | Finite, `0.0..1e9`. |
| `protein_per_100g` | `REAL` | No | — | Finite, `0.0..1e9`. |
| `carbs_per_100g` | `REAL` | No | — | Finite, `0.0..1e9`. |
| `fat_per_100g` | `REAL` | No | — | Finite, `0.0..1e9`. |

* **Index:** `idx_catalog_foods_name` on `catalog_foods (name)` — serves case-insensitive alphabetical browsing (`ORDER BY name COLLATE NOCASE ASC`) without a temporary sort.

### 4.2 `catalog_food_portions`

Normalized multi-unit portion definitions per `catalog_foods` entry. Single source of truth for default servings (`sort_order = 0`) and selectable household/countable units (`piece`, `slice`, `cup`, `bowl`, `stick`, `tbsp`, `oz`, etc.).

| Column | SQLite Type | Nullable | Default | Constraints & Notes |
| :--- | :--- | :---: | :--- | :--- |
| `id` | `INTEGER` | No | — | **PRIMARY KEY** (non-autoincrement, `> 0`). |
| `catalog_food_id` | `INTEGER` | No | — | **FOREIGN KEY** -> `catalog_foods(id)` `ON UPDATE NO ACTION ON DELETE CASCADE` (`> 0`). |
| `unit_label` | `TEXT` | No | — | Singular non-blank unit label; `lower(WS_TRIM(unit_label)) != 'g'`. |
| `grams_per_unit` | `REAL` | No | — | Finite, `0.1..1e9`. |
| `default_quantity` | `REAL` | No | `1.0` | Finite, `> 0.0` and `<= 1e9`. |
| `sort_order` | `INTEGER` | No | `0` | Integer `>= 0`; `sort_order = 0` is the default serving for `catalog_food_id`. |

* **Index:** `idx_catalog_food_portions_food_sort` (`UNIQUE`) on `catalog_food_portions (catalog_food_id, sort_order)` — guarantees `1:0..1` default serving lookup (`sort_order = 0`) with zero fan-out and serves ordered portion lists (`ORDER BY sort_order ASC`) without a temporary sort.

### 4.3 `catalog_foods_fts`

* **Type:** External-content FTS5 virtual table (``content=`catalog_foods` ``, ``content_rowid=`id` ``).
* **Indexed Columns:** `name`, `brand`.
* **Tokenizer:** ``tokenize=`unicode61 remove_diacritics 2` `` *(backtick-quoted to match Room `3.0.3` `FtsOptions` & `SchemaInfoUtil.parseFtsOptions` verbatim)*.
* **Shadow Tables (SQLite internal):** `catalog_foods_fts_data`, `catalog_foods_fts_idx`, `catalog_foods_fts_docsize`, `catalog_foods_fts_config`.

### 4.4 SQLite DDL (`catalog.db`, Version 2)

```sql
PRAGMA journal_mode = DELETE;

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

CREATE INDEX IF NOT EXISTS `idx_catalog_foods_name`
    ON `catalog_foods` (`name`);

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

CREATE UNIQUE INDEX IF NOT EXISTS `idx_catalog_food_portions_food_sort`
    ON `catalog_food_portions` (`catalog_food_id`, `sort_order`);

CREATE VIRTUAL TABLE IF NOT EXISTS `catalog_foods_fts` USING FTS5(
    `name`,
    `brand`,
    tokenize=`unicode61 remove_diacritics 2`,
    content=`catalog_foods`,
    content_rowid=`id`
);

PRAGMA user_version = 2;
```

---

## 5. `user.db` Schema (Read-Write, Version 2)

### 5.1 `custom_foods`

User-created and cached custom food definitions.

| Column | SQLite Type | Nullable | Default | Constraints & Notes |
| :--- | :--- | :---: | :--- | :--- |
| `id` | `INTEGER` | No | *(auto)* | **PRIMARY KEY `AUTOINCREMENT`**. Maps `1:1` to `custom_foods_fts.rowid`. |
| `name` | `TEXT COLLATE NOCASE` | No | — | Non-blank display name. Indexed in `idx_custom_foods_active_favorite` and `custom_foods_fts`. |
| `brand` | `TEXT` | No | `''` | Optional brand/restaurant label. Indexed in `custom_foods_fts`. |
| `kcal_per_100g` | `REAL` | No | — | Finite, `0.0..1e9`. |
| `protein_per_100g` | `REAL` | No | — | Finite, `0.0..1e9`. |
| `carbs_per_100g` | `REAL` | No | — | Finite, `0.0..1e9`. |
| `fat_per_100g` | `REAL` | No | — | Finite, `0.0..1e9`. |
| `is_favorite` | `INTEGER` | No | `0` | Boolean (`0` or `1`). |
| `created_at` | `INTEGER` | No | — | UTC epoch ms (`>= 0`). Immutable after insert. |
| `updated_at` | `INTEGER` | No | — | UTC epoch ms (`>= 0`). |
| `deleted_at` | `INTEGER` | Yes | `NULL` | Soft-delete tombstone (`NULL` = active; `>= 0` when deleted). |

* **Index:** `idx_custom_foods_active_favorite` on `custom_foods (deleted_at ASC, is_favorite DESC, name ASC)` — serves active favorites (`WHERE deleted_at IS NULL AND is_favorite = 1 ORDER BY name COLLATE NOCASE ASC`) and active browse favorites-first (`WHERE deleted_at IS NULL ORDER BY is_favorite DESC, name COLLATE NOCASE ASC`) with zero temporary sort.

### 5.2 `custom_foods_fts` & Content-Sync Triggers

* **Type:** External-content FTS5 virtual table (``content=`custom_foods` ``, ``content_rowid=`id` ``).
* **Indexed Columns:** `name`, `brand`.
* **Tokenizer:** ``tokenize=`unicode61 remove_diacritics 2` `` *(backtick-quoted to match Room `3.0.3` `FtsTableInfo` verbatim)*.
* **Triggers:** Synchronized automatically via 4 Room `3.0.3`-generated triggers on `custom_foods`:
  * `room_fts_content_sync_custom_foods_fts_BEFORE_UPDATE` — executes ``DELETE FROM `custom_foods_fts` WHERE `rowid`=OLD.`id` `` while `OLD.(id, name, brand)` is still present in `custom_foods` *(equivalent to FTS5's `'delete'` command and matching `androidx.room3.vo.FtsEntity` output verbatim)*.
  * `room_fts_content_sync_custom_foods_fts_BEFORE_DELETE` — executes ``DELETE FROM `custom_foods_fts` WHERE `rowid`=OLD.`id` `` before the backing row is removed.
  * `room_fts_content_sync_custom_foods_fts_AFTER_UPDATE` — inserts `NEW.(id, name, brand)`.
  * `room_fts_content_sync_custom_foods_fts_AFTER_INSERT` — inserts `NEW.(id, name, brand)`.
* **Soft-Delete Behavior:** Soft-deleted `custom_foods` rows remain in the base table and FTS5 index; search queries join `custom_foods` and filter `deleted_at IS NULL`.
* **Shadow Tables (SQLite internal):** `custom_foods_fts_data`, `custom_foods_fts_idx`, `custom_foods_fts_docsize`, `custom_foods_fts_config`.

### 5.3 `custom_food_portions`

Normalized multi-unit portion definitions per `custom_foods` entry. Single source of truth for default servings (`sort_order = 0`) and user-defined additional units.

| Column | SQLite Type | Nullable | Default | Constraints & Notes |
| :--- | :--- | :---: | :--- | :--- |
| `id` | `INTEGER` | No | *(auto)* | **PRIMARY KEY `AUTOINCREMENT`**. |
| `custom_food_id` | `INTEGER` | No | — | **FOREIGN KEY** -> `custom_foods(id)` `ON UPDATE NO ACTION ON DELETE CASCADE` (`> 0`). |
| `unit_label` | `TEXT` | No | — | Singular non-blank unit label; `lower(WS_TRIM(unit_label)) != 'g'`. |
| `grams_per_unit` | `REAL` | No | — | Finite, `0.1..1e9`. |
| `default_quantity` | `REAL` | No | `1.0` | Finite, `> 0.0` and `<= 1e9`. |
| `sort_order` | `INTEGER` | No | `0` | Integer `>= 0`; `sort_order = 0` is the default serving for `custom_food_id`. |

* **Index:** `idx_custom_food_portions_food_sort` (`UNIQUE`) on `custom_food_portions (custom_food_id, sort_order)` — serves `1:0..1` default serving joins (`sort_order = 0`), ordered portion lists, and `ON DELETE CASCADE` lookups with zero temporary sort.

### 5.4 `catalog_favorites`

Stores favorited `catalog.db` USDA `fdc_id` keys so `catalog.db` stays read-only. Hard-deleted on unfavorite (no `deleted_at`).

| Column | SQLite Type | Nullable | Default | Constraints & Notes |
| :--- | :--- | :---: | :--- | :--- |
| `catalog_food_id` | `INTEGER` | No | — | **PRIMARY KEY**. Logical ref (`> 0`) to `catalog.db -> catalog_foods.id`. |
| `created_at` | `INTEGER` | No | — | UTC epoch ms (`>= 0`). |

* **Indexes:** Primary key (`INTEGER PRIMARY KEY` rowid alias) on `catalog_food_id` only.

### 5.5 `food_logs`

Diary ledger storing immutable point-in-time snapshotted nutrition entries. Optional catalog or custom food provenance links are normalized into `food_log_catalog_sources` (§5.6) and `food_log_custom_sources` (§5.7); optional non-gram display portion snapshots are normalized into `food_log_portions` (§5.8).

| Column | SQLite Type | Nullable | Default | Constraints & Notes |
| :--- | :--- | :---: | :--- | :--- |
| `id` | `INTEGER` | No | *(auto)* | **PRIMARY KEY `AUTOINCREMENT`**. |
| `date_iso` | `TEXT` | No | — | Canonical ISO-8601 local date `YYYY-MM-DD`. |
| `meal_slot` | `TEXT` | No | — | `'BREAKFAST'`, `'LUNCH'`, `'DINNER'`, or `'SNACKS'`. |
| `food_name` | `TEXT` | No | — | Non-blank snapshotted food name. |
| `grams` | `REAL` | No | — | Finite; `0.0..1e9` (stricter lower bounds per provenance matrix in §6.3). |
| `kcal` | `REAL` | No | — | Finite, `0.0..1e9` (snapshotted). |
| `protein_g` | `REAL` | No | — | Finite, `0.0..1e9` (snapshotted). |
| `carbs_g` | `REAL` | No | — | Finite, `0.0..1e9` (snapshotted). |
| `fat_g` | `REAL` | No | — | Finite, `0.0..1e9` (snapshotted). |
| `ai_source` | `TEXT` | No | — | `'MANUAL'`, `'CATALOG'`, `'CLOUD_BYOK'`, or `'ON_DEVICE_NANO'`. |
| `notes` | `TEXT` | No | `''` | Optional entry notes or estimation assumptions. |
| `created_at` | `INTEGER` | No | — | UTC epoch ms (`>= 0`). |
| `updated_at` | `INTEGER` | No | — | UTC epoch ms (`>= 0`). |
| `deleted_at` | `INTEGER` | Yes | `NULL` | Soft-delete tombstone (`NULL` = active; `>= 0` when deleted). |

* **Index:** `idx_food_logs_active_date` on `food_logs (deleted_at, date_iso, created_at)` — serves daily diary lookups, daily macro sums, previous-day copies, and chronological date-range exports without a temporary sort.

### 5.6 `food_log_catalog_sources`

1:0..1 subtype link table recording the originating USDA catalog food for catalog-sourced `food_logs` rows (`ai_source = 'CATALOG'`). Eliminates polymorphic key overloading and the `{ai_source, source_food_id} -> source_food_type` transitive dependency.

| Column | SQLite Type | Nullable | Default | Constraints & Notes |
| :--- | :--- | :---: | :--- | :--- |
| `food_log_id` | `INTEGER` | No | — | **PRIMARY KEY**, **FOREIGN KEY** -> `food_logs(id)` `ON UPDATE NO ACTION ON DELETE CASCADE`. |
| `catalog_food_id` | `INTEGER` | No | — | Logical cross-DB ref (`> 0`) to `catalog.db -> catalog_foods.id`. |

* **Index:** `idx_food_log_catalog_sources_food_id` on `food_log_catalog_sources (catalog_food_id)` — covering index (implicitly includes rowid alias `food_log_id`) for distinct recent catalog-food aggregations (`GROUP BY catalog_food_id`) with zero temporary B-tree.

### 5.7 `food_log_custom_sources`

1:0..1 subtype link table recording the originating `custom_foods` entry for custom-food-sourced or cached-AI `food_logs` rows (`ai_source IN ('MANUAL', 'CLOUD_BYOK', 'ON_DEVICE_NANO')`). Mutually exclusive with `food_log_catalog_sources`.

| Column | SQLite Type | Nullable | Default | Constraints & Notes |
| :--- | :--- | :---: | :--- | :--- |
| `food_log_id` | `INTEGER` | No | — | **PRIMARY KEY**, **FOREIGN KEY** -> `food_logs(id)` `ON UPDATE NO ACTION ON DELETE CASCADE`. |
| `custom_food_id` | `INTEGER` | No | — | **FOREIGN KEY** -> `custom_foods(id)` `ON UPDATE NO ACTION ON DELETE CASCADE` (`> 0`). |

* **Index:** `idx_food_log_custom_sources_food_id` on `food_log_custom_sources (custom_food_id)` — covering index (implicitly includes rowid alias `food_log_id`) for `ON DELETE CASCADE` lookups on `custom_foods` and distinct recent custom-food aggregations (`GROUP BY custom_food_id`) with zero temporary B-tree.

### 5.8 `food_log_portions`

1:0..1 subtype table storing snapshotted non-gram display portions (`quantity > 0.0`, singular `unit_label != 'g'`) for any `food_logs` row (including weightless Quick Adds where `food_logs.grams = 0.0`, e.g., `2 slices`). Gram-only logs omit a row here, eliminating coupled empty/nullable columns and the `unit_label = 'g' => quantity = grams` conditional dependency.

| Column | SQLite Type | Nullable | Default | Constraints & Notes |
| :--- | :--- | :---: | :--- | :--- |
| `food_log_id` | `INTEGER` | No | — | **PRIMARY KEY**, **FOREIGN KEY** -> `food_logs(id)` `ON UPDATE NO ACTION ON DELETE CASCADE` (`> 0`). |
| `quantity` | `REAL` | No | — | Snapshotted finite quantity `> 0.0` and `<= 1e9`. |
| `unit_label` | `TEXT` | No | — | Snapshotted singular non-blank unit label; `lower(WS_TRIM(unit_label)) != 'g'`. |

* **Indexes:** Primary key (`INTEGER PRIMARY KEY` rowid alias) on `food_log_id` serves `1:0..1` `LEFT JOIN` lookups (`SEARCH flp USING INTEGER PRIMARY KEY (rowid=?)`) and `ON DELETE CASCADE` maintenance with zero secondary index overhead.

### 5.9 `daily_goals`

Effective-dated ledger of daily calorie and macro targets. A row applies from `effective_date_iso` onward until superseded by a row with a later `effective_date_iso`. Timeframe weight-change plan parameters are normalized into `daily_goal_timeframe_plans` (§5.10).

| Column | SQLite Type | Nullable | Default | Constraints & Notes |
| :--- | :--- | :---: | :--- | :--- |
| `effective_date_iso` | `TEXT` | No | — | **PRIMARY KEY**. Canonical ISO-8601 local date `YYYY-MM-DD`. |
| `goal_mode` | `TEXT` | No | — | `'TIMEFRAME_PLAN'` or `'MANUAL'`. |
| `goal_direction` | `TEXT` | No | — | `'LOSE'`, `'MAINTAIN'`, or `'GAIN'` *(defaults to `'MAINTAIN'` in `'MANUAL'` mode while permitting all three)*. |
| `kcal_target` | `INTEGER` | No | — | `>= 1` kcal/day. |
| `protein_target_g` | `INTEGER` | No | — | `>= 0` g/day. |
| `carbs_target_g` | `INTEGER` | No | — | `>= 0` g/day. |
| `fat_target_g` | `INTEGER` | No | — | `>= 0` g/day. |
| `updated_at` | `INTEGER` | No | — | UTC epoch ms (`>= 0`). |

* **Indexes:** Primary key auto-index (`sqlite_autoindex_daily_goals_1`) on `effective_date_iso` serves as-of-date lookups (`WHERE effective_date_iso <= ? ORDER BY effective_date_iso DESC LIMIT 1`).

### 5.10 `daily_goal_timeframe_plans`

1:0..1 subtype table storing weight-change timeframe parameters for `daily_goals` rows where `goal_mode = 'TIMEFRAME_PLAN'` and `goal_direction IN ('LOSE', 'GAIN')`. Eliminates inapplicable `NULL` bundles and conditional dependencies on `(goal_mode, goal_direction)`.

| Column | SQLite Type | Nullable | Default | Constraints & Notes |
| :--- | :--- | :---: | :--- | :--- |
| `effective_date_iso` | `TEXT` | No | — | **PRIMARY KEY**, **FOREIGN KEY** -> `daily_goals(effective_date_iso)` `ON UPDATE NO ACTION ON DELETE CASCADE`. Canonical ISO-8601 local date `YYYY-MM-DD`. |
| `target_weight_change_kg` | `REAL` | No | — | Finite, `> 0.0` and `<= 1e9`. |
| `timeframe_weeks` | `INTEGER` | No | — | Whole weeks `>= 1`. |

* **Indexes:** Primary key auto-index (`sqlite_autoindex_daily_goal_timeframe_plans_1`) on `effective_date_iso` serves `1:0..1` joins from `daily_goals` and `ON DELETE CASCADE` maintenance.

### 5.11 `weight_logs`

At most one body-weight record per local calendar date.

| Column | SQLite Type | Nullable | Default | Constraints & Notes |
| :--- | :--- | :---: | :--- | :--- |
| `date_iso` | `TEXT` | No | — | **PRIMARY KEY**. Canonical ISO-8601 local date `YYYY-MM-DD`. |
| `weight_kg` | `REAL` | No | — | Finite, `1.0 <= weight_kg <= 700.0`. |
| `updated_at` | `INTEGER` | No | — | UTC epoch ms (`>= 0`). |
| `deleted_at` | `INTEGER` | Yes | `NULL` | Soft-delete tombstone (`NULL` = active; `>= 0` when deleted). |

* **Index:** `idx_weight_logs_active_date` on `weight_logs (deleted_at, date_iso, weight_kg)` — covering index for 7-day rolling averages (`BETWEEN ? AND ?`), latest `weight_kg` as-of date (`date_iso <= ? ORDER BY date_iso DESC LIMIT 1`), and chronological exports.

### 5.12 `ai_usage_logs`

Append-only telemetry table tracking AI request counts and outcomes (contains zero PII, prompts, media, or credentials).

| Column | SQLite Type | Nullable | Default | Constraints & Notes |
| :--- | :--- | :---: | :--- | :--- |
| `id` | `INTEGER` | No | *(auto)* | **PRIMARY KEY `AUTOINCREMENT`**. |
| `timestamp_epoch_ms` | `INTEGER` | No | — | UTC epoch ms (`>= 0`). |
| `engine` | `TEXT` | No | — | `'CLOUD_BYOK'` or `'ON_DEVICE_NANO'`. |
| `success` | `INTEGER` | No | — | Boolean (`0` = failure, `1` = success). |

* **Index:** `idx_ai_usage_engine_time` on `ai_usage_logs (engine, timestamp_epoch_ms, success)` — covering index for all-time and time-windowed per-engine count/success aggregations without temporary sorting or base-table lookups.

### 5.13 Internal SQLite & Schema-Metadata Tables

In addition to the 12 user tables/virtual tables above (11 base tables + `custom_foods_fts`), `sqlite_master` (`type = 'table'`) in `user.db` contains:
* `sqlite_sequence` — SQLite internal `AUTOINCREMENT` sequence tracker (`custom_foods`, `custom_food_portions`, `food_logs`, `ai_usage_logs`).
* `custom_foods_fts_data`, `custom_foods_fts_idx`, `custom_foods_fts_docsize`, `custom_foods_fts_config` — SQLite FTS5 internal shadow tables.
* `room_master_table` (`id INTEGER PRIMARY KEY, identity_hash TEXT`) — schema identity checksum table (`id = 42`).
* *(Optional planner/platform metadata tables)* `sqlite_stat1`, `sqlite_stat4` (created when `ANALYZE` or `PRAGMA optimize` runs under `BundledSQLiteDriver`'s `ENABLE_STAT4` build), and `android_metadata`.

### 5.14 SQLite DDL (`user.db`, Version 2)

> Every connection to `user.db` MUST execute `PRAGMA foreign_keys = ON;` and `PRAGMA busy_timeout = 5000;` (or higher) on open, **outside** any transaction (SQLite silently ignores `PRAGMA foreign_keys = ON` inside a transaction; Room `3.0.3` enables foreign keys automatically when entities declare `@ForeignKey`, but defaults `BUSY_TIMEOUT_MS = 3000` and invokes `RoomDatabase.Callback.onOpen` only on the first connection — wrap `BundledSQLiteDriver` to apply `busy_timeout >= 5000` across all pooled connections).

```sql
PRAGMA busy_timeout = 5000;
PRAGMA journal_mode = WAL;
PRAGMA foreign_keys = ON;

-- 1. custom_foods
CREATE TABLE IF NOT EXISTS `custom_foods` (
    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
    `name` TEXT NOT NULL COLLATE NOCASE,
    `brand` TEXT NOT NULL DEFAULT '',
    `kcal_per_100g` REAL NOT NULL,
    `protein_per_100g` REAL NOT NULL,
    `carbs_per_100g` REAL NOT NULL,
    `fat_per_100g` REAL NOT NULL,
    `is_favorite` INTEGER NOT NULL DEFAULT 0,
    `created_at` INTEGER NOT NULL,
    `updated_at` INTEGER NOT NULL,
    `deleted_at` INTEGER
);
CREATE INDEX IF NOT EXISTS `idx_custom_foods_active_favorite`
    ON `custom_foods` (`deleted_at` ASC, `is_favorite` DESC, `name` ASC);

-- 1b. custom_food_portions
CREATE TABLE IF NOT EXISTS `custom_food_portions` (
    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
    `custom_food_id` INTEGER NOT NULL,
    `unit_label` TEXT NOT NULL,
    `grams_per_unit` REAL NOT NULL,
    `default_quantity` REAL NOT NULL DEFAULT 1.0,
    `sort_order` INTEGER NOT NULL DEFAULT 0,
    FOREIGN KEY(`custom_food_id`) REFERENCES `custom_foods`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
);
CREATE UNIQUE INDEX IF NOT EXISTS `idx_custom_food_portions_food_sort`
    ON `custom_food_portions` (`custom_food_id`, `sort_order`);

-- 2. custom_foods_fts + external-content sync triggers (verbatim Room 3.0.3 FtsEntity output)
CREATE VIRTUAL TABLE IF NOT EXISTS `custom_foods_fts` USING FTS5(
    `name`,
    `brand`,
    tokenize=`unicode61 remove_diacritics 2`,
    content=`custom_foods`,
    content_rowid=`id`
);
CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_custom_foods_fts_BEFORE_UPDATE
BEFORE UPDATE ON `custom_foods` BEGIN
    DELETE FROM `custom_foods_fts` WHERE `rowid`=OLD.`id`;
END;
CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_custom_foods_fts_BEFORE_DELETE
BEFORE DELETE ON `custom_foods` BEGIN
    DELETE FROM `custom_foods_fts` WHERE `rowid`=OLD.`id`;
END;
CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_custom_foods_fts_AFTER_UPDATE
AFTER UPDATE ON `custom_foods` BEGIN
    INSERT INTO `custom_foods_fts`(`rowid`, `name`, `brand`)
    VALUES (NEW.`id`, NEW.`name`, NEW.`brand`);
END;
CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_custom_foods_fts_AFTER_INSERT
AFTER INSERT ON `custom_foods` BEGIN
    INSERT INTO `custom_foods_fts`(`rowid`, `name`, `brand`)
    VALUES (NEW.`id`, NEW.`name`, NEW.`brand`);
END;

-- 3. catalog_favorites
CREATE TABLE IF NOT EXISTS `catalog_favorites` (
    `catalog_food_id` INTEGER NOT NULL,
    `created_at` INTEGER NOT NULL,
    PRIMARY KEY(`catalog_food_id`)
);

-- 4. food_logs
CREATE TABLE IF NOT EXISTS `food_logs` (
    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
    `date_iso` TEXT NOT NULL,
    `meal_slot` TEXT NOT NULL,
    `food_name` TEXT NOT NULL,
    `grams` REAL NOT NULL,
    `kcal` REAL NOT NULL,
    `protein_g` REAL NOT NULL,
    `carbs_g` REAL NOT NULL,
    `fat_g` REAL NOT NULL,
    `ai_source` TEXT NOT NULL,
    `notes` TEXT NOT NULL DEFAULT '',
    `created_at` INTEGER NOT NULL,
    `updated_at` INTEGER NOT NULL,
    `deleted_at` INTEGER
);
CREATE INDEX IF NOT EXISTS `idx_food_logs_active_date`
    ON `food_logs` (`deleted_at`, `date_iso`, `created_at`);

-- 5. food_log_catalog_sources
CREATE TABLE IF NOT EXISTS `food_log_catalog_sources` (
    `food_log_id` INTEGER NOT NULL,
    `catalog_food_id` INTEGER NOT NULL,
    PRIMARY KEY(`food_log_id`),
    FOREIGN KEY(`food_log_id`) REFERENCES `food_logs`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
);
CREATE INDEX IF NOT EXISTS `idx_food_log_catalog_sources_food_id`
    ON `food_log_catalog_sources` (`catalog_food_id`);

-- 6. food_log_custom_sources
CREATE TABLE IF NOT EXISTS `food_log_custom_sources` (
    `food_log_id` INTEGER NOT NULL,
    `custom_food_id` INTEGER NOT NULL,
    PRIMARY KEY(`food_log_id`),
    FOREIGN KEY(`food_log_id`) REFERENCES `food_logs`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
    FOREIGN KEY(`custom_food_id`) REFERENCES `custom_foods`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
);
CREATE INDEX IF NOT EXISTS `idx_food_log_custom_sources_food_id`
    ON `food_log_custom_sources` (`custom_food_id`);

-- 6b. food_log_portions
CREATE TABLE IF NOT EXISTS `food_log_portions` (
    `food_log_id` INTEGER NOT NULL,
    `quantity` REAL NOT NULL,
    `unit_label` TEXT NOT NULL,
    PRIMARY KEY(`food_log_id`),
    FOREIGN KEY(`food_log_id`) REFERENCES `food_logs`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
);

-- 7. daily_goals
CREATE TABLE IF NOT EXISTS `daily_goals` (
    `effective_date_iso` TEXT NOT NULL,
    `goal_mode` TEXT NOT NULL,
    `goal_direction` TEXT NOT NULL,
    `kcal_target` INTEGER NOT NULL,
    `protein_target_g` INTEGER NOT NULL,
    `carbs_target_g` INTEGER NOT NULL,
    `fat_target_g` INTEGER NOT NULL,
    `updated_at` INTEGER NOT NULL,
    PRIMARY KEY(`effective_date_iso`)
);

-- 8. daily_goal_timeframe_plans
CREATE TABLE IF NOT EXISTS `daily_goal_timeframe_plans` (
    `effective_date_iso` TEXT NOT NULL,
    `target_weight_change_kg` REAL NOT NULL,
    `timeframe_weeks` INTEGER NOT NULL,
    PRIMARY KEY(`effective_date_iso`),
    FOREIGN KEY(`effective_date_iso`) REFERENCES `daily_goals`(`effective_date_iso`) ON UPDATE NO ACTION ON DELETE CASCADE
);

-- 9. weight_logs
CREATE TABLE IF NOT EXISTS `weight_logs` (
    `date_iso` TEXT NOT NULL,
    `weight_kg` REAL NOT NULL,
    `updated_at` INTEGER NOT NULL,
    `deleted_at` INTEGER,
    PRIMARY KEY(`date_iso`)
);
CREATE INDEX IF NOT EXISTS `idx_weight_logs_active_date`
    ON `weight_logs` (`deleted_at`, `date_iso`, `weight_kg`);

-- 10. ai_usage_logs
CREATE TABLE IF NOT EXISTS `ai_usage_logs` (
    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
    `timestamp_epoch_ms` INTEGER NOT NULL,
    `engine` TEXT NOT NULL,
    `success` INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS `idx_ai_usage_engine_time`
    ON `ai_usage_logs` (`engine`, `timestamp_epoch_ms`, `success`);

PRAGMA user_version = 2;
```

---

## 6. Checks & Integrity Constraints

> Inline `CHECK (...)` clauses are omitted from the `CREATE TABLE` DDL above for Room 3.0 schema compatibility; every insert, update, bulk import, and pre-packaged dataset MUST satisfy all check predicates below.

### 6.1 Universal Domain Checks

| Rule | SQLite Predicate | Rationale |
| :--- | :--- | :--- |
| **Finite `REAL` & Overflow Ceiling** | `typeof(col) IN ('integer', 'real') AND col != 9e999 AND col != -9e999` *(plus `col <= 1e9` on nutrition/gram/plan columns and `1.0..700.0` on `weight_kg`)* | SQLite coerces IEEE-754 `NaN` to `NULL`, stores `±Infinity` verbatim, and overflows `SUM()` / per-100g scaling to `+Infinity` on near-`DBL_MAX` (`1e308`) inputs; capping domain `REAL` values at `<= 1e9` prevents IEEE-754 overflow across $10^8+$ rows. |
| **Canonical ISO-8601 Date** | `typeof(col) = 'text' AND length(col) = 10 AND date(col) IS col` | Enforces valid `YYYY-MM-DD` calendar dates (rejects non-leap `02-29`, month `13`, unpadded dates, and timestamps). |
| **Non-Blank Required Text** | `typeof(col) = 'text' AND length(trim(col, char(9, 10, 11, 12, 13, 32))) > 0` | Prevents empty or ASCII-whitespace-only names and serving labels (SQLite's bare `trim(col)` strips only space `0x20` and misses `\t`, `\n`, `\r`; app validation also enforces full Unicode `String.isNotBlank()`). |
| **Strict `INTEGER`** | `typeof(col) = 'integer'` | Prevents SQLite dynamic typing from storing fractional floats or numeric strings in `INTEGER` columns (`id`, `food_log_id`, `catalog_food_id`, `custom_food_id`, `timeframe_weeks`, `*_target*`, `is_favorite`, `success`, timestamps) — critical because SQLite sorts `TEXT > INTEGER` (so `'abc' >= 1` would otherwise evaluate to true). |
| **Non-Negative Timestamp** | `typeof(col) = 'integer' AND col >= 0` | Enforces valid UTC epoch milliseconds (`created_at`, `updated_at`, non-null `deleted_at`, `timestamp_epoch_ms`). |
| **Boolean Integer** | `typeof(col) = 'integer' AND col IN (0, 1)` | Enforces strict SQLite integer booleans (`is_favorite`, `success`). |
| **Positive Identifiers** | `typeof(col) = 'integer' AND col > 0` | Required on all explicit integer keys (`id`, `food_log_id`, `catalog_food_id`, `custom_food_id`). |

### 6.2 Per-Table Check Predicates

Let `IS_FINITE(x)` denote `typeof(x) IN ('integer', 'real') AND x != 9e999 AND x != -9e999`, `IS_INT(x)` denote `typeof(x) = 'integer'`, `IS_ISO_DATE(d)` denote `typeof(d) = 'text' AND length(d) = 10 AND date(d) IS d`, and `NON_BLANK(s)` denote `typeof(s) = 'text' AND length(trim(s, char(9, 10, 11, 12, 13, 32))) > 0`. All integer range, boolean, identifier, and timestamp checks below MUST combine with `IS_INT(col)` (per §6.1). When auditing untrusted/restored `.sqlite` files via SQL queries, negate row-validity predicates with `WHERE (...) IS NOT 1` (never bare `WHERE NOT (...)`) so SQLite three-valued `NULL` cannot silently hide malformed rows on schemas lacking `NOT NULL`.

| Table | Mandatory Row Checks |
| :--- | :--- |
| **`catalog_foods`** | `id > 0` · `NON_BLANK(name)` · `typeof(brand) = 'text'` · `IS_FINITE(kcal_per_100g) AND kcal_per_100g >= 0.0 AND kcal_per_100g <= 1e9` · `IS_FINITE(protein_per_100g) AND protein_per_100g >= 0.0 AND protein_per_100g <= 1e9` · `IS_FINITE(carbs_per_100g) AND carbs_per_100g >= 0.0 AND carbs_per_100g <= 1e9` · `IS_FINITE(fat_per_100g) AND fat_per_100g >= 0.0 AND fat_per_100g <= 1e9` |
| **`catalog_food_portions`** | `id > 0` · `catalog_food_id > 0` · `NON_BLANK(unit_label) AND lower(trim(unit_label, char(9, 10, 11, 12, 13, 32))) != 'g'` · `IS_FINITE(grams_per_unit) AND grams_per_unit >= 0.1 AND grams_per_unit <= 1e9` · `IS_FINITE(default_quantity) AND default_quantity > 0.0 AND default_quantity <= 1e9` · `IS_INT(sort_order) AND sort_order >= 0` · FK `catalog_food_id -> catalog_foods.id` · `UNIQUE (catalog_food_id, sort_order)` |
| **`custom_foods`** | `id > 0` · `NON_BLANK(name)` · `typeof(brand) = 'text'` · `IS_FINITE(kcal_per_100g) AND kcal_per_100g >= 0.0 AND kcal_per_100g <= 1e9` · `IS_FINITE(protein_per_100g) AND protein_per_100g >= 0.0 AND protein_per_100g <= 1e9` · `IS_FINITE(carbs_per_100g) AND carbs_per_100g >= 0.0 AND carbs_per_100g <= 1e9` · `IS_FINITE(fat_per_100g) AND fat_per_100g >= 0.0 AND fat_per_100g <= 1e9` · `is_favorite IN (0, 1)` · `created_at >= 0` · `updated_at >= 0` · `(deleted_at IS NULL OR deleted_at >= 0)` |
| **`custom_food_portions`** | `id > 0` · `custom_food_id > 0` · `NON_BLANK(unit_label) AND lower(trim(unit_label, char(9, 10, 11, 12, 13, 32))) != 'g'` · `IS_FINITE(grams_per_unit) AND grams_per_unit >= 0.1 AND grams_per_unit <= 1e9` · `IS_FINITE(default_quantity) AND default_quantity > 0.0 AND default_quantity <= 1e9` · `IS_INT(sort_order) AND sort_order >= 0` · FK `custom_food_id -> custom_foods.id` · `UNIQUE (custom_food_id, sort_order)` |
| **`catalog_favorites`** | `catalog_food_id > 0` · `created_at >= 0` |
| **`food_logs`** | `id > 0` · `IS_ISO_DATE(date_iso)` · `typeof(meal_slot) = 'text' AND meal_slot IN ('BREAKFAST', 'LUNCH', 'DINNER', 'SNACKS')` · `NON_BLANK(food_name)` · `IS_FINITE(grams) AND grams >= 0.0 AND grams <= 1e9` · `IS_FINITE(kcal) AND kcal >= 0.0 AND kcal <= 1e9` · `IS_FINITE(protein_g) AND protein_g >= 0.0 AND protein_g <= 1e9` · `IS_FINITE(carbs_g) AND carbs_g >= 0.0 AND carbs_g <= 1e9` · `IS_FINITE(fat_g) AND fat_g >= 0.0 AND fat_g <= 1e9` · `typeof(ai_source) = 'text' AND ai_source IN ('MANUAL', 'CATALOG', 'CLOUD_BYOK', 'ON_DEVICE_NANO')` · `typeof(notes) = 'text'` · `created_at >= 0` · `updated_at >= 0` · `(deleted_at IS NULL OR deleted_at >= 0)` · Cross-Table Provenance Check (§6.3) |
| **`food_log_catalog_sources`** | `food_log_id > 0` · `catalog_food_id > 0` · FK `food_log_id -> food_logs.id` · Cross-Table Provenance Check (§6.3) |
| **`food_log_custom_sources`** | `food_log_id > 0` · `custom_food_id > 0` · FK `food_log_id -> food_logs.id` · FK `custom_food_id -> custom_foods.id` · Cross-Table Provenance Check (§6.3) |
| **`food_log_portions`** | `food_log_id > 0` · `IS_FINITE(quantity) AND quantity > 0.0 AND quantity <= 1e9` · `NON_BLANK(unit_label) AND lower(trim(unit_label, char(9, 10, 11, 12, 13, 32))) != 'g'` · FK `food_log_id -> food_logs.id` · Cross-Table Portion Check (§6.3) |
| **`daily_goals`** | `IS_ISO_DATE(effective_date_iso)` · `typeof(goal_mode) = 'text' AND goal_mode IN ('TIMEFRAME_PLAN', 'MANUAL')` · `typeof(goal_direction) = 'text' AND goal_direction IN ('LOSE', 'MAINTAIN', 'GAIN')` · `kcal_target >= 1` · `protein_target_g >= 0` · `carbs_target_g >= 0` · `fat_target_g >= 0` · `updated_at >= 0` · Cross-Table Subtype Check (§6.4) |
| **`daily_goal_timeframe_plans`** | `IS_ISO_DATE(effective_date_iso)` · `IS_FINITE(target_weight_change_kg) AND target_weight_change_kg > 0.0 AND target_weight_change_kg <= 1e9` · `timeframe_weeks >= 1` · FK `effective_date_iso -> daily_goals.effective_date_iso` · Cross-Table Subtype Check (§6.4) |
| **`weight_logs`** | `IS_ISO_DATE(date_iso)` · `IS_FINITE(weight_kg) AND weight_kg >= 1.0 AND weight_kg <= 700.0` · `updated_at >= 0` · `(deleted_at IS NULL OR deleted_at >= 0)` |
| **`ai_usage_logs`** | `id > 0` · `timestamp_epoch_ms >= 0` · `typeof(engine) = 'text' AND engine IN ('CLOUD_BYOK', 'ON_DEVICE_NANO')` · `success IN (0, 1)` |

*(Note: `updated_at >= created_at` is intentionally not enforced because device wall-clock epoch milliseconds (`System.currentTimeMillis()`) are non-monotonic across NTP or manual clock adjustments.)*

### 6.3 `food_logs` Cross-Table Provenance & `food_log_portions` Matrix

Every `food_logs` row (together with its optional 1:0..1 link rows in `food_log_catalog_sources` and `food_log_custom_sources`) MUST satisfy one of these mutually exclusive combinations. Writes to `food_logs`, its source link table, and its optional `food_log_portions` row MUST occur inside a single transaction.

| Origin | `food_logs.ai_source` | `food_log_catalog_sources` Row | `food_log_custom_sources` Row | `food_logs.grams` | `food_log_portions` Row |
| :--- | :--- | :---: | :---: | :--- | :--- |
| Quick Add (weightless or weighted) | `'MANUAL'` | Absent | Absent | `0.0..1e9` | Optional (`0..1`, e.g., `2 slices` even when `grams = 0.0`) |
| Custom food log | `'MANUAL'` | Absent | Present (`custom_food_id > 0`) | `> 0.0` (`<= 1e9`) | Optional (`0..1`, present iff unit != `'g'`) |
| Catalog food log / unmodified AI catalog match | `'CATALOG'` | Present (`catalog_food_id > 0`) | Absent | `> 0.0` (`<= 1e9`) | Optional (`0..1`, present iff unit != `'g'`) |
| AI estimate / edited catalog match (not cached to `custom_foods`) | `'CLOUD_BYOK'` \| `'ON_DEVICE_NANO'` | Absent | Absent | `> 0.0` (`<= 1e9`) | Optional (`0..1`, present iff unit != `'g'`) |
| AI estimate / edited catalog match (cached to `custom_foods`) | `'CLOUD_BYOK'` \| `'ON_DEVICE_NANO'` | Absent | Present (`custom_food_id > 0`) | `0.1..1e9` | Optional (`0..1`, present iff unit != `'g'`) |

Provenance verification query (MUST return zero rows; hardened against SQLite dynamic typing, `±Infinity`, overflow values, invalid child IDs, and 3-valued `NULL`):

```sql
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
    )
) IS NOT 1;
```

Portion subtype verification query (MUST return zero rows; enforces valid parent `food_logs` reference, positive finite `quantity <= 1e9`, and non-blank non-gram singular `unit_label` while permitting weightless Quick Add `grams = 0.0`):

```sql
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
    AND length(trim(flp.unit_label, char(9, 10, 11, 12, 13, 32))) > 0
    AND lower(trim(flp.unit_label, char(9, 10, 11, 12, 13, 32))) != 'g'
) IS NOT 1;
```

### 6.4 `daily_goals` Cross-Table Subtype Matrix

Every `daily_goals` row (together with its optional 1:0..1 subtype row in `daily_goal_timeframe_plans`) MUST satisfy this existence matrix. Writes to `daily_goals` and `daily_goal_timeframe_plans` MUST occur inside a single transaction.

| `daily_goals.goal_mode` | `daily_goals.goal_direction` | `daily_goal_timeframe_plans` Row |
| :--- | :--- | :--- |
| `'TIMEFRAME_PLAN'` | `'LOSE'` \| `'GAIN'` | **Required** (`0.0 < target_weight_change_kg <= 1e9`, `timeframe_weeks >= 1`) |
| `'TIMEFRAME_PLAN'` | `'MAINTAIN'` | **Forbidden** (absent) |
| `'MANUAL'` | `'LOSE'` \| `'MAINTAIN'` \| `'GAIN'` *(defaults to `'MAINTAIN'`)* | **Forbidden** (absent) |

Verification query (MUST return zero rows; hardened against SQLite dynamic typing, `±Infinity`, overflow values, invalid plan parameters, and 3-valued `NULL`):

```sql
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
```

### 6.5 Relational, Snapshot, Foreign Key, Trigger & Concurrency Invariants

* **Snapshot Immunity:** Updates or soft-deletes on `custom_foods` or `custom_food_portions`, or replacements of `catalog.db` (`catalog_foods` / `catalog_food_portions`), NEVER mutate existing `food_logs` or `food_log_portions` rows. `food_log_portions` holds a foreign key **only** to `food_logs(id)`, never to `catalog_food_portions` or `custom_food_portions`. If a `custom_foods` row is hard-deleted, `ON DELETE CASCADE` deletes only its `custom_food_portions` rows and its optional link row in `food_log_custom_sources`, leaving historical `food_logs` and `food_log_portions` rows intact (still valid under §6.3 because `'MANUAL'`, `'CLOUD_BYOK'`, and `'ON_DEVICE_NANO'` all permit unlinked snapshots).
* **Atomic Portion Replacement (`BEGIN IMMEDIATE`):** Updating a `custom_foods` row and its `custom_food_portions` list MUST execute inside a single `BEGIN IMMEDIATE` transaction (`UPDATE custom_foods ...` -> `DELETE FROM custom_food_portions WHERE custom_food_id = ?` -> `INSERT INTO custom_food_portions ...` with contiguous `sort_order = 0, 1, ...`), never via `INSERT OR REPLACE` / `UPDATE OR REPLACE` on `custom_foods`.
* **Soft-Delete Consistency:** Active reads, aggregations, exports, and `custom_foods_fts` joins filter `deleted_at IS NULL`. Recent custom-food queries join `food_log_custom_sources` to `food_logs` and `custom_foods` filtering `fl.deleted_at IS NULL AND cf.deleted_at IS NULL`; recent catalog-food queries join `food_log_catalog_sources` to `food_logs` filtering `fl.deleted_at IS NULL`. Upserting a previously soft-deleted `weight_logs.date_iso` clears `deleted_at = NULL` and updates `updated_at`.
* **Cross-DB Logical References:** Retired `catalog_foods.id` keys in `catalog_favorites` or `food_log_catalog_sources` are structurally valid because cross-database SQLite foreign keys are unsupported and `catalog.db` is replaceable across releases.
* **Topological Import & Bulk-Purge Order (`clearAllTables()` FTS5 Double-Delete Hazard):** With `PRAGMA foreign_keys = ON`, parent tables (`custom_foods`, `food_logs`, `daily_goals`) MUST be inserted before their child tables (`custom_food_portions`, `food_log_custom_sources`, `food_log_catalog_sources`, `food_log_portions`, `daily_goal_timeframe_plans`). During Replace-All clears or purges, **never** execute `DELETE FROM custom_foods_fts` before `DELETE FROM custom_foods` while sync triggers exist: clearing the FTS5 index first deletes `custom_foods_fts_docsize` entries while rows remain in `custom_foods`, causing the subsequent `BEFORE DELETE ON custom_foods` trigger (`DELETE FROM custom_foods_fts WHERE rowid=OLD.id`) to immediately fail or corrupt `custom_foods_fts` with `SQLITE_CORRUPT_VTAB` (`267: database disk image is malformed`). Delete from `custom_foods` directly (which clears `custom_foods_fts` via triggers), and declare `CustomFoodEntity::class` **before** `CustomFoodFts::class` in `@Database(entities = [...])` so Room `3.0.3`'s `EntityDeleteComparator` tie-break never deletes `custom_foods_fts` ahead of `custom_foods` during `clearAllTables()`.
* **FTS5 Trigger, Cascade & `@Upsert` Safety (`INSERT OR REPLACE` / `UPDATE OR REPLACE` Hazard):** Never execute `INSERT OR REPLACE` or `UPDATE OR REPLACE` against `custom_foods`, `food_logs`, or `daily_goals` (and never use Room `@Insert(onConflict = REPLACE)` or `@Update(onConflict = REPLACE)` on them): with `PRAGMA recursive_triggers = OFF` (default on raw `BundledSQLiteDriver` connections), conflict replacement on `custom_foods` deletes the existing row without firing `DELETE` triggers (leaving stale ghost tokens in `custom_foods_fts`) AND triggers `ON DELETE CASCADE` on `custom_food_portions` and `food_log_custom_sources`; even with `PRAGMA recursive_triggers = ON` (enabled on Room-managed writer connections by `InvalidationTracker`), conflict replacement on `custom_foods`, `food_logs`, or `daily_goals` still fires `ON DELETE CASCADE` on child subtype and portion tables. Use explicit `INSERT`, `UPDATE`, or SQL `INSERT ... ON CONFLICT(...) DO UPDATE` instead; if using Room's `@Upsert` (`EntityUpsertAdapter`, which executes `INSERT` then catches uniqueness errors to run a separate `UPDATE`), wrap contended upserts inside an `IMMEDIATE` transaction so concurrent delete/upsert interleavings cannot lose updates.
* **FTS5 Query Sanitization:** Never pass raw user input directly to `MATCH ?`. Unsanitized food names containing hyphens (`Coca-Cola` -> `no such column: cola`), apostrophes (`O'Brien's` -> syntax error), colons (`10:00` -> `no such column: 10`), unmatched quotes, or FTS5 operators (`AND`/`OR`/`NOT`/`NEAR`/`*`) throw `SQLITE_ERROR`. Tokenize user queries into sanitized double-quoted prefix terms (`"token"*` with internal `"` escaped as `""`) before binding to `MATCH ?`.
* **Subtype Transition Cleanup (`ON CONFLICT DO UPDATE` Hazard):** Because `UPDATE` and `INSERT ... ON CONFLICT(...) DO UPDATE` do **not** fire `ON DELETE CASCADE`, transitioning an existing `daily_goals` row from `('TIMEFRAME_PLAN', 'LOSE' | 'GAIN')` to `('MANUAL', *)` or `('TIMEFRAME_PLAN', 'MAINTAIN')` MUST explicitly `DELETE FROM daily_goal_timeframe_plans WHERE effective_date_iso = ?` inside the same transaction. Likewise, if a `food_logs` row's provenance ever changes on update, any obsolete row in `food_log_catalog_sources` or `food_log_custom_sources` MUST be explicitly deleted inside the same transaction so §6.3 and §6.4 remain satisfied.
* **Concurrency, Locking & Deadlock Prevention:**
  * **Write Transactions (`BEGIN IMMEDIATE`):** Every write transaction on `user.db` (especially multi-table parent+subtype writes and read-modify-write upserts) MUST start with `BEGIN IMMEDIATE` (Room's writer transaction mode), NEVER `BEGIN DEFERRED`. In WAL mode, concurrent `BEGIN DEFERRED` read-to-write upgrades (including writes nested inside a `SAVEPOINT` under `BEGIN DEFERRED`) fail immediately with `SQLITE_BUSY_SNAPSHOT` (code `517`) or `SQLITE_BUSY` (code `5`), completely bypassing `PRAGMA busy_timeout`. Nested `SAVEPOINT`s are safe inside an outer `BEGIN IMMEDIATE` transaction.
  * **Room `3.0.3` Coroutine Connection-Pool Deadlock & Reader-Upgrade Rules:** In `WAL` mode with `BundledSQLiteDriver`, Room `3.0.3` opens `4` reader connections (enforcing `PRAGMA query_only = 1`) and `1` writer connection (`Semaphore(1)`). Never invoke a write DAO inside `useReaderConnection` (throws `SQLITE_ERROR: Cannot upgrade connection from reader to writer`), and never `await` an independent `CoroutineScope` task that requests a writer connection from inside `useWriterConnection` or `@Transaction`: losing Room's `ConnectionElement` from `CoroutineContext` causes the inner coroutine to block on the sole writer permit held by the outer coroutine — **deadlocking indefinitely** because `ConnectionPoolImpl` defaults `onTimeout = LOG_TIMEOUT_EXCEPTION` inside an infinite `while (true)` loop.
  * **Connection Initialization Pragmas & `BundledSQLiteDriver` Threading (`THREADSAFE = 2`):** `PRAGMA busy_timeout` and `PRAGMA foreign_keys` are **per-connection** (unlike persistent `journal_mode` and `user_version`). Every `user.db` connection MUST configure `PRAGMA busy_timeout = 5000;` (or higher) and `PRAGMA foreign_keys = ON;` on open **outside** any transaction (`PRAGMA foreign_keys = ON` is silently ignored inside an active transaction, and `busy_timeout = 0` causes immediate `SQLITE_BUSY` failures). Because Room `3.0.3` sets `BUSY_TIMEOUT_MS = 3000` and invokes `RoomDatabase.Callback.onOpen` **only on the initial connection** (skipping pooled connections `2..5`), wrap `BundledSQLiteDriver` in a decorating `SQLiteDriver` to apply `PRAGMA busy_timeout = 5000;` to every opened connection. Furthermore, `androidx.sqlite:sqlite-bundled` (`2.7.1`, SQLite `3.50.1`) compiles with `THREADSAFE = 2` (`MULTI-THREAD`, zero per-connection C mutexes): raw connections opened outside Room's mutex-guarded pool (e.g., backup/restore validators) MUST be strictly single-thread/Mutex-confined or opened with `SQLITE_OPEN_FULLMUTEX`.
  * **WAL Snapshot Discipline & Checkpoints:** Keep read transactions and open `SELECT` cursors/iterators short-lived (even a single unclosed cursor without an explicit `BEGIN` pins the WAL read mark, starving checkpoints). Avoid running `PRAGMA wal_checkpoint(TRUNCATE)` while active readers exist (it blocks for up to `busy_timeout` before returning `busy = 1`); use `VACUUM INTO ?` (outside any transaction, targeting a non-existent temp file) for live WAL-safe backups via MVCC snapshot read (does not block or wait on concurrent writers or readers).
  * **Strict Read-Only `catalog.db` & One-Shot Catalog DAOs:** Open `catalog.db` strictly read-only (`TRUNCATE` non-WAL, zero runtime writes) so cross-DB access with `user.db` can never form a write-lock cycle. Expose `CatalogDao` reads as one-shot `suspend fun` queries rather than `Flow` so Room's `InvalidationTracker.syncTriggers()` never acquires a `BEGIN IMMEDIATE` write lock on `catalog.db` to install temp tracking triggers.
* **Zero-Secret / Zero-PII Boundary:** Neither `catalog.db` nor `user.db` stores API keys, encryption keysets, prompts, images, or user account credentials.

---

## 7. Indexes & SQLite Integrity Checks

### 7.1 Index Inventory & Verified Access Plans

| Database | Table | Index / Key | Columns & Order | Covering | Target Query Pattern | Verified `EXPLAIN QUERY PLAN` |
| :--- | :--- | :--- | :--- | :---: | :--- | :--- |
| `catalog.db` | `catalog_foods` | Primary Key | `(id)` *(rowid alias)* | — | `WHERE id IN (...)` (favorites/recents hydration) | `SEARCH catalog_foods USING INTEGER PRIMARY KEY (rowid=?)` |
| `catalog.db` | `catalog_foods` | `idx_catalog_foods_name` | `(name)` *(`COLLATE NOCASE`)* | No | `SELECT c.*, p.unit_label, p.grams_per_unit, p.default_quantity FROM catalog_foods c LEFT JOIN catalog_food_portions p ON p.catalog_food_id = c.id AND p.sort_order = 0 ORDER BY c.name COLLATE NOCASE ASC LIMIT ?` | `SCAN c USING INDEX idx_catalog_foods_name` + `SEARCH p USING INDEX idx_catalog_food_portions_food_sort (catalog_food_id=? AND sort_order=?) LEFT-JOIN` *(no temp sort)* |
| `catalog.db` | `catalog_food_portions` | `idx_catalog_food_portions_food_sort` *(UNIQUE)* | `(catalog_food_id, sort_order)` | No | `WHERE catalog_food_id = ? ORDER BY sort_order ASC` and `1:0..1` `sort_order = 0` join | `SEARCH catalog_food_portions USING INDEX idx_catalog_food_portions_food_sort (catalog_food_id=?)` *(zero `USE TEMP B-TREE FOR ORDER BY`)* |
| `catalog.db` | `catalog_foods_fts` | FTS5 Inverted Index | `name`, `brand` | — | `FROM catalog_foods_fts CROSS JOIN catalog_foods c ON c.id = catalog_foods_fts.rowid LEFT JOIN catalog_food_portions p ON p.catalog_food_id = c.id AND p.sort_order = 0 WHERE catalog_foods_fts MATCH ?` | `SCAN catalog_foods_fts VIRTUAL TABLE INDEX` + PK `SEARCH c` + `SEARCH p USING INDEX idx_catalog_food_portions_food_sort` *(`CROSS JOIN` guarantees `bm25()` context)* |
| `user.db` | `custom_foods` | `idx_custom_foods_active_favorite` | `(deleted_at ASC, is_favorite DESC, name ASC)` *(`name COLLATE NOCASE`)* | No | `WHERE deleted_at IS NULL AND is_favorite = 1 ORDER BY name COLLATE NOCASE ASC` and `LEFT JOIN custom_food_portions p ON p.custom_food_id = cf.id AND p.sort_order = 0 WHERE cf.deleted_at IS NULL ORDER BY cf.is_favorite DESC, cf.name COLLATE NOCASE ASC` | `SEARCH cf USING INDEX idx_custom_foods_active_favorite` + `SEARCH p USING INDEX idx_custom_food_portions_food_sort (custom_food_id=? AND sort_order=?) LEFT-JOIN` *(zero `USE TEMP B-TREE FOR ORDER BY`)* |
| `user.db` | `custom_food_portions` | `idx_custom_food_portions_food_sort` *(UNIQUE)* | `(custom_food_id, sort_order)` | No | `WHERE custom_food_id = ? ORDER BY sort_order ASC`, `1:0..1` `sort_order = 0` join, and `custom_foods` `ON DELETE CASCADE` lookup | `SEARCH custom_food_portions USING INDEX idx_custom_food_portions_food_sort (custom_food_id=?)` *(zero `USE TEMP B-TREE FOR ORDER BY`)* |
| `user.db` | `custom_foods_fts` | FTS5 Inverted Index | `name`, `brand` | — | `FROM custom_foods_fts CROSS JOIN custom_foods cf ON cf.id = custom_foods_fts.rowid LEFT JOIN custom_food_portions p ON p.custom_food_id = cf.id AND p.sort_order = 0 WHERE custom_foods_fts MATCH ? AND cf.deleted_at IS NULL` | `SCAN custom_foods_fts VIRTUAL TABLE INDEX` + PK `SEARCH cf` + `SEARCH p USING INDEX idx_custom_food_portions_food_sort` *(`CROSS JOIN` prevents planner join-order flip on small tables)* |
| `user.db` | `catalog_favorites` | Primary Key | `(catalog_food_id)` *(rowid alias)* | — | `WHERE catalog_food_id = ?` / `IN (...)` | `SEARCH catalog_favorites USING INTEGER PRIMARY KEY (rowid=?)` |
| `user.db` | `food_logs` | `idx_food_logs_active_date` | `(deleted_at, date_iso, created_at)` | No | `SELECT fl.*, flp.quantity AS portion_quantity, flp.unit_label AS portion_unit FROM food_logs fl LEFT JOIN food_log_portions flp ON flp.food_log_id = fl.id WHERE fl.deleted_at IS NULL AND fl.date_iso = ? ORDER BY fl.created_at ASC, fl.id ASC` and `BETWEEN ? AND ?` | `SEARCH fl USING INDEX idx_food_logs_active_date` + `SEARCH flp USING INTEGER PRIMARY KEY (rowid=?) LEFT-JOIN` *(zero temp sort for chronological, tie-broken, or reverse ranges)* |
| `user.db` | `food_log_catalog_sources` | `idx_food_log_catalog_sources_food_id` | `(catalog_food_id)` *(implicitly includes rowid `food_log_id`)* | **Yes** *(on link table)* | `FROM food_log_catalog_sources s CROSS JOIN food_logs fl ON fl.id = s.food_log_id WHERE fl.deleted_at IS NULL GROUP BY s.catalog_food_id` | `SCAN s USING COVERING INDEX idx_food_log_catalog_sources_food_id` + PK `SEARCH fl` *(zero `USE TEMP B-TREE FOR GROUP BY`)* |
| `user.db` | `food_log_custom_sources` | `idx_food_log_custom_sources_food_id` | `(custom_food_id)` *(implicitly includes rowid `food_log_id`)* | **Yes** *(on link table)* | `FROM food_log_custom_sources s CROSS JOIN food_logs fl ON fl.id = s.food_log_id CROSS JOIN custom_foods cf ON cf.id = s.custom_food_id WHERE fl.deleted_at IS NULL AND cf.deleted_at IS NULL GROUP BY s.custom_food_id` & `custom_foods` FK cascade | `SCAN s USING COVERING INDEX idx_food_log_custom_sources_food_id` + PK `SEARCH fl` + PK `SEARCH cf` *(zero `USE TEMP B-TREE FOR GROUP BY`)* |
| `user.db` | `food_log_portions` | Primary Key | `(food_log_id)` *(rowid alias)* | — | 1:0..1 `LEFT JOIN` from `food_logs` & `ON DELETE CASCADE` lookup | `SEARCH flp USING INTEGER PRIMARY KEY (rowid=?) LEFT-JOIN` *(zero secondary index overhead)* |
| `user.db` | `daily_goals` | Primary Key (`sqlite_autoindex_daily_goals_1`) | `(effective_date_iso)` | No | `FROM daily_goals g LEFT JOIN daily_goal_timeframe_plans p ON p.effective_date_iso = g.effective_date_iso WHERE g.effective_date_iso <= ? ORDER BY g.effective_date_iso DESC LIMIT 1` | `SEARCH g USING INDEX sqlite_autoindex_daily_goals_1 (effective_date_iso<?)` *(zero temp sort)* |
| `user.db` | `daily_goal_timeframe_plans` | Primary Key (`sqlite_autoindex_daily_goal_timeframe_plans_1`) | `(effective_date_iso)` | No | 1:0..1 `LEFT JOIN` from `daily_goals` & `ON DELETE CASCADE` lookup | `SEARCH p USING INDEX sqlite_autoindex_daily_goal_timeframe_plans_1 (effective_date_iso=?) LEFT-JOIN` |
| `user.db` | `weight_logs` | `idx_weight_logs_active_date` | `(deleted_at, date_iso, weight_kg)` | **Yes** *(for `date_iso`, `weight_kg`)* | 7-day rolling `AVG(weight_kg)` (`BETWEEN ? AND ?`), latest `weight_kg` (`date_iso <= ? ORDER BY date_iso DESC LIMIT 1`), and chronological `date_iso, weight_kg` exports | `SEARCH weight_logs USING COVERING INDEX idx_weight_logs_active_date` *(zero base-table lookups or temp sort)* |
| `user.db` | `ai_usage_logs` | `idx_ai_usage_engine_time` | `(engine, timestamp_epoch_ms, success)` | **Yes** | Per-engine or `GROUP BY engine` counts & `SUM(success)` (all-time or `timestamp_epoch_ms >= ?`) | `SEARCH` / `SCAN ai_usage_logs USING COVERING INDEX idx_ai_usage_engine_time` *(zero `USE TEMP B-TREE FOR GROUP BY`)* |

### 7.2 FTS5 Index Integrity & Rebuild Checks

For external-content FTS5 tables, passing `rank = 1` to `'integrity-check'` is required to cross-check the FTS5 index against the backing base table (omitting `rank` checks only internal FTS5 pages and misses content drift or ghost tokens). **Read-Write Connection Requirement:** SQLite classifies all `INSERT` statements as write operations at the VDBE layer, so `'integrity-check'` fails with `SQLITE_READONLY` on `SQLITE_OPEN_READONLY` or `PRAGMA query_only = ON` connections even though it performs zero page writes (the database file remains byte-identical). Execute `'integrity-check'` with `rank = 1` during the offline `catalog.db` build pipeline before opening read-only, and on a writable `user.db` connection during restore validation or post-reopen verification:

```sql
-- catalog.db offline build: rebuild, optimize, then verify final on-disk index (writable connection)
INSERT INTO `catalog_foods_fts`(`catalog_foods_fts`) VALUES('rebuild');
INSERT INTO `catalog_foods_fts`(`catalog_foods_fts`) VALUES('optimize');
INSERT INTO `catalog_foods_fts`(`catalog_foods_fts`, rank) VALUES('integrity-check', 1);

-- user.db verification (post-restore / post-bulk-import, writable connection)
INSERT INTO `custom_foods_fts`(`custom_foods_fts`) VALUES('rebuild');
INSERT INTO `custom_foods_fts`(`custom_foods_fts`, rank) VALUES('integrity-check', 1);
```

### 7.3 SQLite File, B-Tree, Foreign Key & Schema Integrity Checks

1. **SQLite File Header & Sidecar Purge Check (Standalone `.sqlite` Files & Restore Safety):**
   * File length MUST be `>= 100` bytes.
   * Bytes `0..15` MUST equal ASCII `"SQLite format 3\0"`.
   * Bytes `18` and `19` (write/read format versions) MUST NOT equal `2` (rejects uncheckpointed raw WAL files lacking `-wal` sidecars). Files finalized via `VACUUM INTO` or `PRAGMA journal_mode = DELETE; VACUUM;` carry bytes `18..19 = 1, 1`.
   * **Mandatory Sidecar Purge on Restore:** Before atomically moving a validated standalone `.sqlite` file into `user.db`, close all connections to `user.db` and delete any existing `user.db-wal`, `user.db-shm`, and `user.db-journal` files. Leaving a stale `user.db-wal` sidecar behind causes SQLite to silently replay old WAL frames over the newly restored database when reopened in `WAL` mode, destroying restored data.
2. **Untrusted Schema Hardening, Full B-Tree, Secondary Index & Foreign Key Check:**
   * When validating an untrusted `.sqlite` file selected via SAF (`user.db.staging`), execute `PRAGMA trusted_schema = OFF;` and `PRAGMA cell_size_check = ON;` immediately on open before running any `PRAGMA` or `SELECT` query (neutralizing CVE-2020-13630 schema-embedded function execution and corrupt cell-pointer attacks).
   * `PRAGMA integrity_check;` MUST return a single row `'ok'` (do not substitute `PRAGMA quick_check;`, which skips secondary B-tree index checks).
   * On `user.db`, `PRAGMA foreign_keys = ON;` MUST be active on every connection and `PRAGMA foreign_key_check;` MUST return zero rows.
3. **Schema Version Check:**
   * `PRAGMA user_version;` MUST equal `current_schema_version` (`user_version == 2` for v2; `0`, `1`, and `> 2` are rejected because v2 is a clean schema reset whose `TableInfo`/`identity_hash` is incompatible with v1 backups).
4. **Catalog Single-File & Room `FtsTableInfo` Check (`catalog.db`):**
   * `SELECT name FROM sqlite_master WHERE type = 'table'` contains `catalog_foods`, `catalog_food_portions`, and `catalog_foods_fts` (verified as a virtual FTS5 table using backtick-delimited options ``tokenize=`unicode61 remove_diacritics 2`, content=`catalog_foods`, content_rowid=`id` `` so Room `3.0.3`'s `FtsTableInfo` validation passes without quote mismatch); `PRAGMA user_version` = `2`; `PRAGMA journal_mode` = `'delete'`; `PRAGMA integrity_check` = `'ok'`; `PRAGMA foreign_key_check` is empty; `idx_catalog_foods_name` (`unique = 0`) and `idx_catalog_food_portions_food_sort` (`unique = 1`) exist; FTS5 `'integrity-check'` with `rank = 1` succeeds during the offline writable build pipeline; and zero `-wal`, `-shm`, or `-journal` sidecars exist after `VACUUM`. At runtime, strictly read-only connections (`SQLITE_OPEN_READONLY`) accept `PRAGMA journal_mode = TRUNCATE` without mutating the file; when copied via Room `createFromAsset()` into writable app storage, either pre-seed `room_master_table` with the exact compiled `identity_hash` (zero first-open writes) or allow Room's one-time `checkIdentity` transaction (`onValidateSchema` + `onPostMigrate` sync triggers + `room_master_table` insert).
5. **Exact `sqlite_master` Allowlist, `TableInfo`/`FtsTableInfo` Parity, `sqlite_sequence` Watermark & Domain Checks (`user.db`):**
   * **Exact `sqlite_master` Object Allowlist (Zero Trojan Triggers / Rogue Objects):**
     * `SELECT name FROM sqlite_master WHERE type = 'view'` MUST return **zero rows**.
     * `SELECT name FROM sqlite_master WHERE type = 'trigger'` MUST equal **only** the exact 4 Room FTS5 sync triggers (`room_fts_content_sync_custom_foods_fts_BEFORE_UPDATE`, `..._BEFORE_DELETE`, `..._AFTER_UPDATE`, `..._AFTER_INSERT`) — rejecting any extra/Trojan trigger.
     * `SELECT name FROM sqlite_master WHERE type = 'table'` MUST contain all 18 required tables (`food_logs`, `food_log_catalog_sources`, `food_log_custom_sources`, `food_log_portions`, `custom_foods`, `custom_food_portions`, `custom_foods_fts`, `catalog_favorites`, `daily_goals`, `daily_goal_timeframe_plans`, `weight_logs`, `ai_usage_logs`, `room_master_table`, plus FTS5's 4 shadow tables `custom_foods_fts_config`, `..._data`, `..._docsize`, `..._idx`, and `sqlite_sequence`), permitting only optional SQLite/Android metadata tables (`sqlite_stat1`, `sqlite_stat4`, `android_metadata`) and rejecting any unknown table or `WITHOUT ROWID` base table.
     * `custom_foods_fts` MUST be a genuine FTS5 virtual table whose parsed FTS options match Room `3.0.3`'s `FtsTableInfo` (``tokenize=`unicode61 remove_diacritics 2` ``, ``content=`custom_foods` ``, ``content_rowid=`id` ``).
   * **Full Column, Foreign Key & Index Metadata Parity (`RoomOpenDelegate.onValidateSchema`):**
     * `PRAGMA table_info(...)` MUST confirm exact column set, normalized type affinity (`INTEGER`/`REAL`/`TEXT`), `notnull` flag, `pk` rank, and default values across all 11 base tables + `room_master_table` (`id`, `identity_hash`, with `id = 42` matching `expectedIdentityHash` at `user_version == 2`).
     * `PRAGMA foreign_key_list(...)` MUST confirm the exact 6 `ON UPDATE NO ACTION ON DELETE CASCADE` foreign keys across `user.db` (`custom_food_portions.custom_food_id -> custom_foods.id`, `food_log_catalog_sources.food_log_id -> food_logs.id`, `food_log_custom_sources.food_log_id -> food_logs.id`, `food_log_custom_sources.custom_food_id -> custom_foods.id`, `food_log_portions.food_log_id -> food_logs.id`, `daily_goal_timeframe_plans.effective_date_iso -> daily_goals.effective_date_iso`), with zero missing or altered FK rules.
     * `PRAGMA index_list(...)` and `PRAGMA index_xinfo(...)` MUST confirm all 7 user-created secondary indexes (`origin = 'c'`): `idx_custom_foods_active_favorite` (`unique = 0`), `idx_custom_food_portions_food_sort` (**`unique = 1`**, cols `[('custom_food_id', 0), ('sort_order', 0)]`), `idx_food_logs_active_date` (`unique = 0`), `idx_food_log_catalog_sources_food_id` (`unique = 0`), `idx_food_log_custom_sources_food_id` (`unique = 0`), `idx_weight_logs_active_date` (`unique = 0`), and `idx_ai_usage_engine_time` (`unique = 0`), rejecting any `origin = 'u'` autoindex on secondary columns or mismatched `unique` flags.
   * **`sqlite_sequence` `AUTOINCREMENT` Watermark Check:** Every row in `sqlite_sequence` MUST satisfy `name IN ('custom_foods', 'custom_food_portions', 'food_logs', 'ai_usage_logs')`, `typeof(seq) = 'integer'`, and `COALESCE(MAX(id), 0) <= seq <= 9000000000000000000` (and every non-empty `AUTOINCREMENT` table MUST have a `sqlite_sequence` entry) — preventing crafted `INT64_MAX` (`9223372036854775807`) sequences from permanently bricking post-restore inserts with `SQLITE_FULL` and preventing stale watermarks from reusing historical IDs.
   * **Pre-Swap FTS5 Rebuild & Full Domain/Invariant Audit:** On the writable staging copy (`user.db.staging`, *before* closing or replacing live `user.db`), execute FTS5 `'rebuild'` + `'integrity-check'` (`rank = 1`), and verify that all §6.2 per-table domain checks AND all cross-table invariant verification queries (§6.3 provenance, §6.3 `food_log_portions`, and §6.4 goal subtype) return zero rows.

---

## 8. 3NF & BCNF Normalization Verification

A relation schema $R$ is in **Third Normal Form (3NF)** with respect to functional dependencies $F$ iff it is in 1NF and for every non-trivial FD $X \to A$ in $F^+$, either $X$ is a superkey of $R$ or $A$ is a prime attribute. It is in **Boyce-Codd Normal Form (BCNF)** iff $X$ is a superkey for every non-trivial FD $X \to A \in F^+$.

### 8.1 Per-Table Normalization Matrix

| Database | Base Table | Candidate Key(s) | Non-Trivial FDs ($F$) | 1NF | 2NF | 3NF | BCNF |
| :--- | :--- | :--- | :--- | :---: | :---: | :---: | :---: |
| `catalog.db` | `catalog_foods` | `{id}` | `id -> {name, brand, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g}` | Pass | Pass | Pass | Pass |
| `catalog.db` | `catalog_food_portions` | `{id}`, `{catalog_food_id, sort_order}` | `{id} -> all`, `{catalog_food_id, sort_order} -> {id, unit_label, grams_per_unit, default_quantity}` | Pass | Pass | Pass | Pass |
| `user.db` | `custom_foods` | `{id}` | `id -> {name, brand, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g, is_favorite, created_at, updated_at, deleted_at}` | Pass | Pass | Pass | Pass |
| `user.db` | `custom_food_portions` | `{id}`, `{custom_food_id, sort_order}` | `{id} -> all`, `{custom_food_id, sort_order} -> {id, unit_label, grams_per_unit, default_quantity}` | Pass | Pass | Pass | Pass |
| `user.db` | `catalog_favorites` | `{catalog_food_id}` | `catalog_food_id -> created_at` | Pass | Pass | Pass | Pass |
| `user.db` | `food_logs` | `{id}` | `id -> {date_iso, meal_slot, food_name, grams, kcal, protein_g, carbs_g, fat_g, ai_source, notes, created_at, updated_at, deleted_at}` | Pass | Pass | Pass | Pass |
| `user.db` | `food_log_catalog_sources` | `{food_log_id}` | `food_log_id -> catalog_food_id` | Pass | Pass | Pass | Pass |
| `user.db` | `food_log_custom_sources` | `{food_log_id}` | `food_log_id -> custom_food_id` | Pass | Pass | Pass | Pass |
| `user.db` | `food_log_portions` | `{food_log_id}` | `food_log_id -> {quantity, unit_label}` | Pass | Pass | Pass | Pass |
| `user.db` | `daily_goals` | `{effective_date_iso}` | `effective_date_iso -> {goal_mode, goal_direction, kcal_target, protein_target_g, carbs_target_g, fat_target_g, updated_at}` | Pass | Pass | Pass | Pass |
| `user.db` | `daily_goal_timeframe_plans` | `{effective_date_iso}` | `effective_date_iso -> {target_weight_change_kg, timeframe_weeks}` | Pass | Pass | Pass | Pass |
| `user.db` | `weight_logs` | `{date_iso}` | `date_iso -> {weight_kg, updated_at, deleted_at}` | Pass | Pass | Pass | Pass |
| `user.db` | `ai_usage_logs` | `{id}` | `id -> {timestamp_epoch_ms, engine, success}` | Pass | Pass | Pass | Pass |

*(External-content FTS5 virtual tables `catalog_foods_fts` and `custom_foods_fts` are physical inverted indexes over their backing base tables, not logical base relations.)*

### 8.2 Transformations Applied to Reach 3NF

1. **`food_logs` Decomposition -> `food_logs` + `food_log_catalog_sources` + `food_log_custom_sources` + `food_log_portions`:**
   * **Violations Eliminated:**
     * *Transitive FD (3NF violation):* In the unnormalized `food_logs` table, `{ai_source, source_food_id} -> source_food_type` held unconditionally across all valid rows (`source_food_id IS NULL => NULL`; `source_food_id IS NOT NULL AND ai_source = 'CATALOG' => 'CATALOG'`; otherwise `'CUSTOM'`), while `{ai_source, source_food_id}` was not a superkey and `source_food_type` was non-prime.
     * *Polymorphic Foreign Key (1NF domain-homogeneity violation):* `source_food_id` overloaded two disjoint entity domains (`catalog_foods.id` in `catalog.db` and `custom_foods.id` in `user.db`), requiring a sibling discriminator `source_food_type` and preventing same-DB referential integrity on `custom_foods`.
     * *Coupled Optional `NULL`s & Conditional Portion FD:* `(source_food_type IS NULL) = (source_food_id IS NULL)` embedded an optional 0..1 provenance link, and putting `(serving_quantity, serving_unit)` directly on `food_logs` would introduce coupled empty/nullable columns (`serving_unit = '' <=> serving_quantity = 0.0`) plus the conditional FD `serving_unit = 'g' => serving_quantity = grams`. Decomposing non-gram portions into the `1:0..1` subtype table `food_log_portions` eliminates both.
   * **Lossless-Join Reconstruction:**
     ```sql
     SELECT
         fl.*,
         CASE
             WHEN flcat.food_log_id IS NOT NULL THEN 'CATALOG'
             WHEN flcust.food_log_id IS NOT NULL THEN 'CUSTOM'
             ELSE NULL
         END AS source_food_type,
         COALESCE(flcat.catalog_food_id, flcust.custom_food_id) AS source_food_id,
         flp.quantity AS portion_quantity,
         flp.unit_label AS portion_unit
     FROM food_logs fl
     LEFT JOIN food_log_catalog_sources flcat ON flcat.food_log_id = fl.id
     LEFT JOIN food_log_custom_sources flcust ON flcust.food_log_id = fl.id
     LEFT JOIN food_log_portions flp ON flp.food_log_id = fl.id;
     ```

2. **`daily_goals` Decomposition -> `daily_goals` + `daily_goal_timeframe_plans`:**
   * **Violations Eliminated:**
     * *Conditional / Subtype Transitive Dependencies:* In the single-table-inheritance `daily_goals` table, `goal_mode = 'MANUAL'` and `goal_direction = 'MAINTAIN'` forced `(target_weight_change_kg, timeframe_weeks) = (NULL, NULL)`; conversely, for all weight-change goals (`goal_direction IN ('LOSE', 'GAIN')`), `(goal_direction, target_weight_change_kg) -> goal_mode` and `(goal_direction, timeframe_weeks) -> goal_mode`, and any non-null value of either column determined `goal_mode = 'TIMEFRAME_PLAN'`.
     * *Coupled Inapplicable `NULL`s:* `(target_weight_change_kg IS NULL) = (timeframe_weeks IS NULL)` carried subtype-only attributes on rows to which they did not apply.
   * **Lossless-Join Reconstruction:**
     ```sql
     SELECT g.*, p.target_weight_change_kg, p.timeframe_weeks
     FROM daily_goals g
     LEFT JOIN daily_goal_timeframe_plans p ON p.effective_date_iso = g.effective_date_iso;
     ```

3. **`catalog_foods` & `custom_foods` Decomposition -> `catalog_food_portions` & `custom_food_portions`:**
   * **Violations Eliminated:**
     * *Cross-Table Redundancy & Update Anomalies:* Storing `default_serving_label` and `default_serving_grams` on `catalog_foods` / `custom_foods` alongside a multi-portion child table duplicates the `sort_order = 0` portion and permits contradictory default weights/labels. Removing those parent columns makes `sort_order = 0` (enforced `1:0..1` by `UNIQUE (food_id, sort_order)`) the single source of truth.
     * *Transitive FD (`unit_label -> plural_label`):* Storing `plural_label` alongside `unit_label` introduces a non-key transitive dependency because English pluralization is a pure function of singular `unit_label`. Only singular `unit_label` is persisted in SQLite.
   * **Lossless-Join Default Serving Reconstruction:**
     ```sql
     SELECT
         cf.*,
         p.unit_label AS default_unit_label,
         p.grams_per_unit AS default_grams_per_unit,
         p.default_quantity AS default_quantity
     FROM custom_foods cf
     LEFT JOIN custom_food_portions p
         ON p.custom_food_id = cf.id AND p.sort_order = 0;
     ```

### 8.3 Verified Non-Dependencies (Explicit Counterexamples)

The following attribute groups were audited and proved **not** to be functional dependencies (therefore requiring no decomposition):

* **`(protein_per_100g, carbs_per_100g, fat_per_100g) -/-> kcal_per_100g`** (`catalog_foods`, `custom_foods`) and **`(protein_g, carbs_g, fat_g) -/-> kcal`** (`food_logs`): USDA FoodData Central uses food-specific Atwater factors (not fixed 4/4/9), and energy includes alcohol (~7 kcal/g), organic acids, sugar alcohols, insoluble fiber adjustments, and Nutrition Facts label rounding (e.g., 80-proof vodka and water both have `(0, 0, 0)` macros with `231` vs `0` kcal/100g; Quick Add allows `kcal > 0` with `0` macros).
* **`(catalog_food_id | custom_food_id, grams) -/-> (food_name, kcal, protein_g, carbs_g, fat_g)`** (`food_logs`): `food_logs` records immutable **point-in-time historical snapshots**. Editing a `custom_foods` entry or updating `catalog.db` legitimately produces different `food_name` and macro values across logs sharing the same source food ID and `grams` (exact relational analogue of `order_items.unit_price_at_purchase`).
* **`unit_label -/-> grams_per_unit` and vice versa** (`catalog_food_portions`, `custom_food_portions`): Serving weights are food-specific (`'slice'` of bread = `32g` vs `'slice'` of pizza = `95g`; `'cup'` of raw spinach = `30g` vs `'cup'` of cooked rice = `158g`; `100.0g` maps to `'fillet'`, `'bowl'`, `'cup'`, etc.).
* **`(quantity, unit_label) -/-> grams`** (`food_log_portions ⋈ food_logs`): Historical diary entries record point-in-time snapshots across changing portion definitions, food-specific unit weights, rounded unit conversions (`3 oz` = `85.0g` vs exact `85.049g`), and weightless Quick Adds (`grams = 0.0` with `2 slices`).
* **`(protein_target_g, carbs_target_g, fat_target_g) -/-> kcal_target`** (`daily_goals`): Targets are independently editable rounded integers; manual mode allows setting `kcal_target >= 1` with `0` macro targets.
* **Closed-Domain Text Columns & `brand`:** `meal_slot`, `ai_source`, `goal_mode`, `goal_direction`, `engine`, and `brand` are atomic scalar attributes with zero dependent attributes in their tables; extracting single-column lookup tables is neither required by 3NF nor compatible with external-content FTS5 indexing on `brand`.
