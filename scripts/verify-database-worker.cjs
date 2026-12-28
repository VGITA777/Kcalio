'use strict';

const { workerData, parentPort } = require('node:worker_threads');
const fs = require('node:fs');
const path = require('node:path');
const { DatabaseSync } = require('node:sqlite');

function openUserDb(dbPath, busyTimeoutMs) {
  const db = new DatabaseSync(dbPath);
  db.exec(`PRAGMA busy_timeout = ${busyTimeoutMs};`);
  db.exec('PRAGMA foreign_keys = ON;');
  return db;
}

function runWriter(cfg) {
  const { dbPath, catalogPath, workerId, iterations, busyTimeoutMs, seedCatalogIds } = cfg;
  const db = openUserDb(dbPath, busyTimeoutMs);
  const catDb = catalogPath ? new DatabaseSync(catalogPath, { readOnly: true }) : null;

  const insCustom = db.prepare(`
    INSERT INTO custom_foods (name, brand, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g, is_favorite, created_at, updated_at, deleted_at)
    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, NULL)
  `);
  const updCustomMeta = db.prepare('UPDATE custom_foods SET is_favorite = ?, updated_at = ? WHERE id = ?');
  const updCustomName = db.prepare('UPDATE custom_foods SET name = ?, brand = ?, updated_at = ? WHERE id = ?');
  const delCustom = db.prepare('DELETE FROM custom_foods WHERE id = ?');
  const insCustomPortion = db.prepare(`
    INSERT INTO custom_food_portions (custom_food_id, unit_label, grams_per_unit, default_quantity, sort_order)
    VALUES (?, ?, ?, ?, ?)
  `);
  const delCustomPortions = db.prepare('DELETE FROM custom_food_portions WHERE custom_food_id = ?');

  const insLog = db.prepare(`
    INSERT INTO food_logs (date_iso, meal_slot, food_name, grams, kcal, protein_g, carbs_g, fat_g, ai_source, notes, created_at, updated_at, deleted_at)
    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, NULL)
  `);
  const insCatLink = db.prepare('INSERT INTO food_log_catalog_sources (food_log_id, catalog_food_id) VALUES (?, ?)');
  const insCustLink = db.prepare('INSERT INTO food_log_custom_sources (food_log_id, custom_food_id) VALUES (?, ?)');
  const insLogPortion = db.prepare('INSERT INTO food_log_portions (food_log_id, quantity, unit_label) VALUES (?, ?, ?)');

  const upsertGoal = db.prepare(`
    INSERT INTO daily_goals (effective_date_iso, goal_mode, goal_direction, kcal_target, protein_target_g, carbs_target_g, fat_target_g, updated_at)
    VALUES (?, ?, ?, ?, ?, ?, ?, ?)
    ON CONFLICT(effective_date_iso) DO UPDATE SET
      goal_mode = excluded.goal_mode,
      goal_direction = excluded.goal_direction,
      kcal_target = excluded.kcal_target,
      protein_target_g = excluded.protein_target_g,
      carbs_target_g = excluded.carbs_target_g,
      fat_target_g = excluded.fat_target_g,
      updated_at = excluded.updated_at
  `);
  const upsertPlan = db.prepare(`
    INSERT INTO daily_goal_timeframe_plans (effective_date_iso, target_weight_change_kg, timeframe_weeks)
    VALUES (?, ?, ?)
    ON CONFLICT(effective_date_iso) DO UPDATE SET
      target_weight_change_kg = excluded.target_weight_change_kg,
      timeframe_weeks = excluded.timeframe_weeks
  `);
  const deletePlan = db.prepare('DELETE FROM daily_goal_timeframe_plans WHERE effective_date_iso = ?');

  const upsertWeight = db.prepare(`
    INSERT INTO weight_logs (date_iso, weight_kg, updated_at, deleted_at)
    VALUES (?, ?, ?, NULL)
    ON CONFLICT(date_iso) DO UPDATE SET
      weight_kg = excluded.weight_kg,
      updated_at = excluded.updated_at,
      deleted_at = NULL
  `);

  const insAi = db.prepare('INSERT INTO ai_usage_logs (timestamp_epoch_ms, engine, success) VALUES (?, ?, ?)');
  const upsertFav = db.prepare(`
    INSERT INTO catalog_favorites (catalog_food_id, created_at)
    VALUES (?, ?)
    ON CONFLICT(catalog_food_id) DO UPDATE SET created_at = excluded.created_at
  `);

  const searchCustomFts = db.prepare(`
    SELECT cf.id, bm25(custom_foods_fts) AS r
    FROM custom_foods_fts
    CROSS JOIN custom_foods cf ON cf.id = custom_foods_fts.rowid
    WHERE custom_foods_fts MATCH ? AND cf.deleted_at IS NULL
    ORDER BY r LIMIT 10
  `);
  const searchCatFts = catDb
    ? catDb.prepare(`
        SELECT c.id, bm25(catalog_foods_fts) AS r
        FROM catalog_foods_fts
        CROSS JOIN catalog_foods c ON c.id = catalog_foods_fts.rowid
        WHERE catalog_foods_fts MATCH ?
        ORDER BY r LIMIT 10
      `)
    : null;

  const createdCustomIds = [];
  const stats = {
    workerId,
    role: 'writer',
    txCommitted: 0,
    foodLogsInserted: 0,
    customFoodsInserted: 0,
    customFoodsHardDeleted: 0,
    aiUsageInserted: 0,
    errors: [],
  };

  const mealSlots = ['BREAKFAST', 'LUNCH', 'DINNER', 'SNACKS'];

  for (let i = 0; i < iterations; i++) {
    const now = 1766900000000 + workerId * 1000000 + i * 100;
    const dayNum = ((workerId * 7 + i) % 28) + 1;
    const dateIso = `2026-12-${String(dayNum).padStart(2, '0')}`;
    const slot = mealSlots[(workerId + i) % 4];

    try {
      if (searchCatFts && i % 4 === 0) {
        searchCatFts.all('chicken');
      }

      db.exec('BEGIN IMMEDIATE');
      const op = i % 7;

      if (op === 0) {
        const cfRes = insCustom.run(
          `W${workerId} Café Bowl ${i}`,
          `Brand${workerId}`,
          180.5, 14.2, 22.0, 4.1,
          i % 2, now, now
        );
        const cfId = Number(cfRes.lastInsertRowid);
        insCustomPortion.run(cfId, 'piece', 75.0, 2.0, 0);
        insCustomPortion.run(cfId, 'bowl', 250.0, 1.0, 1);
        createdCustomIds.push(cfId);
        stats.customFoodsInserted++;

        const flRes = insLog.run(dateIso, slot, `W${workerId} Café Bowl ${i}`, 150.0, 270.75, 21.3, 33.0, 6.15, 'MANUAL', '', now, now);
        const flId = Number(flRes.lastInsertRowid);
        insCustLink.run(flId, cfId);
        insLogPortion.run(flId, 2.0, 'piece');
        stats.foodLogsInserted++;
      } else if (op === 1) {
        const catId = seedCatalogIds[(workerId + i) % seedCatalogIds.length];
        const flRes = insLog.run(dateIso, slot, `Catalog Item ${catId}`, 100.0, 165.0, 31.0, 0.0, 3.6, 'CATALOG', '', now, now);
        const flId = Number(flRes.lastInsertRowid);
        insCatLink.run(flId, catId);
        insLogPortion.run(flId, 1.0, 'slice');
        upsertFav.run(catId, now);
        stats.foodLogsInserted++;
      } else if (op === 2) {
        const useCached = createdCustomIds.length > 0 && i % 2 === 0;
        const engine = i % 3 === 0 ? 'ON_DEVICE_NANO' : 'CLOUD_BYOK';
        const flRes = insLog.run(dateIso, slot, `AI Meal ${workerId}-${i}`, 200.0, 420.0, 30.0, 45.0, 12.0, engine, 'estimated', now, now);
        const flId = Number(flRes.lastInsertRowid);
        if (useCached) {
          const cfId = createdCustomIds[createdCustomIds.length - 1];
          insCustLink.run(flId, cfId);
        }
        if (i % 2 === 0) {
          insLogPortion.run(flId, 1.5, 'cup');
        }
        insAi.run(now, engine, i % 5 === 0 ? 0 : 1);
        stats.foodLogsInserted++;
        stats.aiUsageInserted++;
      } else if (op === 3) {
        const flRes = insLog.run(dateIso, slot, `Quick Snack ${workerId}-${i}`, 0.0, 120.0, 2.0, 20.0, 3.0, 'MANUAL', 'quick', now, now);
        if (i % 2 === 1) {
          insLogPortion.run(Number(flRes.lastInsertRowid), 2.0, 'slice');
        }
        stats.foodLogsInserted++;
      } else if (op === 4) {
        const goalDate = `2026-11-${String((i % 10) + 1).padStart(2, '0')}`;
        if ((workerId + i) % 2 === 0) {
          upsertGoal.run(goalDate, 'TIMEFRAME_PLAN', 'LOSE', 1850, 145, 180, 55, now);
          upsertPlan.run(goalDate, 4.5, 9);
        } else {
          upsertGoal.run(goalDate, 'MANUAL', 'MAINTAIN', 2100, 150, 210, 65, now);
          deletePlan.run(goalDate);
        }
      } else if (op === 5) {
        upsertWeight.run(dateIso, 72.5 - (i % 10) * 0.1, now);
        if (createdCustomIds.length > 0) {
          const cfId = createdCustomIds[0];
          if (i % 2 === 0) {
            updCustomMeta.run(i % 3 === 0 ? 1 : 0, now, cfId);
          } else {
            updCustomName.run(`W${workerId} Updated Phở ${i}`, `BrandNew${workerId}`, now, cfId);
            delCustomPortions.run(cfId);
            insCustomPortion.run(cfId, 'serving', 120.0, 1.0, 0);
            insCustomPortion.run(cfId, 'cup', 180.0, 1.0, 1);
          }
        }
      } else {
        if (createdCustomIds.length > 2) {
          const doomedId = createdCustomIds.shift();
          delCustom.run(doomedId);
          stats.customFoodsHardDeleted++;
        } else {
          insAi.run(now, 'CLOUD_BYOK', 1);
          stats.aiUsageInserted++;
        }
      }

      db.exec('COMMIT');
      stats.txCommitted++;

      if (i % 5 === 0) {
        searchCustomFts.all('cafe');
      }
    } catch (e) {
      try { db.exec('ROLLBACK'); } catch (_) {}
      stats.errors.push({ iteration: i, code: e.code, errcode: e.errcode, message: e.message });
    }
  }

  if (catDb) catDb.close();
  db.close();
  return stats;
}

function runHotspotWriter(cfg) {
  const { dbPath, workerId, iterations, busyTimeoutMs } = cfg;
  const db = openUserDb(dbPath, busyTimeoutMs);

  const HOT_DATE = '2026-12-28';
  const HOT_CAT_ID = 200001;

  const upsertGoal = db.prepare(`
    INSERT INTO daily_goals (effective_date_iso, goal_mode, goal_direction, kcal_target, protein_target_g, carbs_target_g, fat_target_g, updated_at)
    VALUES (?, ?, ?, ?, ?, ?, ?, ?)
    ON CONFLICT(effective_date_iso) DO UPDATE SET
      goal_mode = excluded.goal_mode,
      goal_direction = excluded.goal_direction,
      kcal_target = excluded.kcal_target,
      protein_target_g = excluded.protein_target_g,
      carbs_target_g = excluded.carbs_target_g,
      fat_target_g = excluded.fat_target_g,
      updated_at = excluded.updated_at
  `);
  const upsertPlan = db.prepare(`
    INSERT INTO daily_goal_timeframe_plans (effective_date_iso, target_weight_change_kg, timeframe_weeks)
    VALUES (?, ?, ?)
    ON CONFLICT(effective_date_iso) DO UPDATE SET
      target_weight_change_kg = excluded.target_weight_change_kg,
      timeframe_weeks = excluded.timeframe_weeks
  `);
  const deletePlan = db.prepare('DELETE FROM daily_goal_timeframe_plans WHERE effective_date_iso = ?');

  const upsertWeight = db.prepare(`
    INSERT INTO weight_logs (date_iso, weight_kg, updated_at, deleted_at)
    VALUES (?, ?, ?, ?)
    ON CONFLICT(date_iso) DO UPDATE SET
      weight_kg = excluded.weight_kg,
      updated_at = excluded.updated_at,
      deleted_at = excluded.deleted_at
  `);

  const upsertFav = db.prepare(`
    INSERT INTO catalog_favorites (catalog_food_id, created_at)
    VALUES (?, ?)
    ON CONFLICT(catalog_food_id) DO UPDATE SET created_at = excluded.created_at
  `);
  const delFav = db.prepare('DELETE FROM catalog_favorites WHERE catalog_food_id = ?');

  const insCustom = db.prepare(`
    INSERT INTO custom_foods (name, brand, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g, is_favorite, created_at, updated_at)
    VALUES (?, ?, 160, 15, 18, 4, 1, ?, ?)
  `);
  const insCustomPortion = db.prepare(`
    INSERT INTO custom_food_portions (custom_food_id, unit_label, grams_per_unit, default_quantity, sort_order)
    VALUES (?, ?, ?, ?, ?)
  `);
  const delCustomPortions = db.prepare('DELETE FROM custom_food_portions WHERE custom_food_id = ?');
  const pickSharedCustom = db.prepare('SELECT id FROM custom_foods ORDER BY id ASC LIMIT 1');
  const countCustom = db.prepare('SELECT COUNT(*) AS c FROM custom_foods');
  const delCustom = db.prepare('DELETE FROM custom_foods WHERE id = ?');
  const updSharedCustom = db.prepare('UPDATE custom_foods SET name = ?, updated_at = ? WHERE id = ?');

  const insLog = db.prepare(`
    INSERT INTO food_logs (date_iso, meal_slot, food_name, grams, kcal, protein_g, carbs_g, fat_g, ai_source, notes, created_at, updated_at, deleted_at)
    VALUES (?, 'LUNCH', ?, 120.0, 220.0, 20.0, 24.0, 5.0, ?, '', ?, ?, NULL)
  `);
  const insCustLink = db.prepare('INSERT INTO food_log_custom_sources (food_log_id, custom_food_id) VALUES (?, ?)');
  const insCatLink = db.prepare('INSERT INTO food_log_catalog_sources (food_log_id, catalog_food_id) VALUES (?, ?)');
  const insLogPortion = db.prepare('INSERT INTO food_log_portions (food_log_id, quantity, unit_label) VALUES (?, ?, ?)');
  const delCatLink = db.prepare('DELETE FROM food_log_catalog_sources WHERE food_log_id = ?');
  const updLogSource = db.prepare('UPDATE food_logs SET ai_source = ?, updated_at = ? WHERE id = ?');

  const stats = {
    workerId,
    role: 'hotspot_writer',
    txCommitted: 0,
    expectedFkRollbacks: 0,
    savepointRollbacks: 0,
    errors: [],
  };

  for (let i = 0; i < iterations; i++) {
    const now = 1766950000000 + workerId * 100000 + i * 10;
    const op = (workerId + i) % 6;

    try {
      db.exec('BEGIN IMMEDIATE');

      if (op === 0) {
        // Hot-spot daily_goals transitions across all 4 valid states on the EXACT SAME PK!
        const modeIdx = (workerId + i) % 4;
        if (modeIdx === 0) {
          upsertGoal.run(HOT_DATE, 'TIMEFRAME_PLAN', 'LOSE', 1800, 140, 180, 55, now);
          upsertPlan.run(HOT_DATE, 5.0, 10);
        } else if (modeIdx === 1) {
          upsertGoal.run(HOT_DATE, 'TIMEFRAME_PLAN', 'GAIN', 2600, 170, 310, 75, now);
          upsertPlan.run(HOT_DATE, 3.0, 12);
        } else if (modeIdx === 2) {
          upsertGoal.run(HOT_DATE, 'TIMEFRAME_PLAN', 'MAINTAIN', 2200, 150, 230, 65, now);
          deletePlan.run(HOT_DATE);
        } else {
          upsertGoal.run(HOT_DATE, 'MANUAL', 'MAINTAIN', 2000, 145, 200, 60, now);
          deletePlan.run(HOT_DATE);
        }
      } else if (op === 1) {
        // Hot-spot weight_logs active <-> soft-deleted <-> resurrected on EXACT SAME PK
        upsertWeight.run(HOT_DATE, 70.0 + ((workerId + i) % 20) * 0.1, now, i % 3 === 0 ? now : null);
      } else if (op === 2) {
        // Hot-spot catalog_favorites toggle on EXACT SAME PK
        if ((workerId + i) % 2 === 0) upsertFav.run(HOT_CAT_ID, now);
        else delFav.run(HOT_CAT_ID);
      } else if (op === 3) {
        // Shared custom_foods cross-worker contention: create, update+replace portions, link+portion, or hard-delete shared row!
        const cnt = countCustom.get().c;
        if (cnt < 4) {
          const cfId = Number(insCustom.run(`HotFood W${workerId}-${i}`, `HotBrand${workerId}`, now, now).lastInsertRowid);
          insCustomPortion.run(cfId, 'piece', 60.0, 2.0, 0);
          insCustomPortion.run(cfId, 'bowl', 220.0, 1.0, 1);
        } else {
          const target = pickSharedCustom.get();
          if (target) {
            if (i % 3 === 0) {
              // Hard-delete shared row -> cascades custom_food_portions + food_log_custom_sources + BEFORE DELETE FTS5
              delCustom.run(target.id);
            } else if (i % 3 === 1) {
              // Concurrent FTS5 name update + atomic portion replacement on shared row
              updSharedCustom.run(`HotPhở W${workerId}-${i}`, now, target.id);
              delCustomPortions.run(target.id);
              insCustomPortion.run(target.id, 'serving', 120.0, 1.0, 0);
              insCustomPortion.run(target.id, 'cup', 180.0, 1.0, 1);
            } else {
              // Check-and-link inside BEGIN IMMEDIATE with food_log_portions snapshot
              const flId = Number(insLog.run(HOT_DATE, `Linked ${target.id}`, 'CLOUD_BYOK', now, now).lastInsertRowid);
              insCustLink.run(flId, target.id);
              insLogPortion.run(flId, 2.0, 'piece');
            }
          }
        }
      } else if (op === 4) {
        // Provenance transition inside single tx: insert CATALOG + link, then transition to CLOUD_BYOK & delete catalog link
        const flId = Number(insLog.run(HOT_DATE, `Trans ${workerId}-${i}`, 'CATALOG', now, now).lastInsertRowid);
        insCatLink.run(flId, HOT_CAT_ID);
        insLogPortion.run(flId, 1.0, 'slice');
        updLogSource.run('CLOUD_BYOK', now + 1, flId);
        delCatLink.run(flId);
      } else {
        // Nested SAVEPOINT rollback inside BEGIN IMMEDIATE touching custom_foods FTS5 + custom_food_portions + food_logs + food_log_portions
        db.exec('SAVEPOINT sp_hot');
        const ghostCfId = Number(insCustom.run(`RollbackGhost W${workerId}-${i}`, 'GhostBrand', now, now).lastInsertRowid);
        insCustomPortion.run(ghostCfId, 'stick', 50.0, 1.0, 0);
        const ghostFlId = Number(insLog.run(HOT_DATE, 'RollbackLog', 'MANUAL', now, now).lastInsertRowid);
        insLogPortion.run(ghostFlId, 1.0, 'stick');
        db.exec('ROLLBACK TO sp_hot');
        db.exec('RELEASE sp_hot');
        stats.savepointRollbacks++;
      }

      db.exec('COMMIT');
      stats.txCommitted++;
    } catch (e) {
      try { db.exec('ROLLBACK'); } catch (_) {}
      stats.errors.push({ iteration: i, op, code: e.code, errcode: e.errcode, message: e.message });
    }
  }

  db.close();
  return stats;
}

function runLiveAuditor(cfg) {
  const { dbPath, iterations, busyTimeoutMs, provenanceSql, portionAuditSql, goalSubtypeSql, tableAuditQueries } = cfg;
  const db = openUserDb(dbPath, busyTimeoutMs);

  const qProv = db.prepare(provenanceSql);
  const qPortion = portionAuditSql ? db.prepare(portionAuditSql) : null;
  const qGoal = db.prepare(goalSubtypeSql);
  const qFkc = db.prepare('PRAGMA foreign_key_check');
  const qFts = db.prepare(`
    SELECT cf.id, bm25(custom_foods_fts) AS r
    FROM custom_foods_fts
    CROSS JOIN custom_foods cf ON cf.id = custom_foods_fts.rowid
    WHERE custom_foods_fts MATCH 'hot*' AND cf.deleted_at IS NULL
    ORDER BY r LIMIT 20
  `);
  const tblStmts = Object.entries(tableAuditQueries).map(([name, sql]) => [name, db.prepare(sql)]);

  const stats = {
    role: 'live_auditor',
    auditsCompleted: 0,
    invariantViolations: [],
    errors: [],
  };

  for (let i = 0; i < iterations; i++) {
    try {
      // Pin a single consistent WAL MVCC snapshot across ALL invariant checks in this audit pass!
      db.exec('BEGIN DEFERRED');
      const pv = qProv.all();
      if (pv.length > 0) stats.invariantViolations.push({ iter: i, check: '§6.3 provenance', count: pv.length });
      if (qPortion) {
        const flpv = qPortion.all();
        if (flpv.length > 0) stats.invariantViolations.push({ iter: i, check: '§6.3 food_log_portions', count: flpv.length });
      }
      const gv = qGoal.all();
      if (gv.length > 0) stats.invariantViolations.push({ iter: i, check: '§6.4 goal subtype', count: gv.length });
      const fkv = qFkc.all();
      if (fkv.length > 0) stats.invariantViolations.push({ iter: i, check: 'foreign_key_check', count: fkv.length });
      for (const [tbl, st] of tblStmts) {
        const tv = st.all();
        if (tv.length > 0) stats.invariantViolations.push({ iter: i, check: `§6.2 ${tbl}`, count: tv.length });
      }
      qFts.all();
      db.exec('COMMIT');
      stats.auditsCompleted++;
    } catch (e) {
      try { db.exec('ROLLBACK'); } catch (_) {}
      stats.errors.push({ iteration: i, code: e.code, errcode: e.errcode, message: e.message });
    }
  }

  db.close();
  return stats;
}

function runReader(cfg) {
  const { dbPath, catalogPath, iterations, busyTimeoutMs } = cfg;
  const db = openUserDb(dbPath, busyTimeoutMs);
  const catDb = catalogPath ? new DatabaseSync(catalogPath, { readOnly: true }) : null;

  const qDiary = db.prepare(`
    SELECT fl.id, flp.quantity AS portion_quantity, flp.unit_label AS portion_unit
    FROM food_logs fl
    LEFT JOIN food_log_portions flp ON flp.food_log_id = fl.id
    WHERE fl.deleted_at IS NULL AND fl.date_iso = ?
    ORDER BY fl.created_at ASC, fl.id ASC
  `);
  const qFts = db.prepare(`
    SELECT cf.id, cf.name, p.unit_label AS default_unit_label, p.grams_per_unit AS default_grams_per_unit, bm25(custom_foods_fts) AS r
    FROM custom_foods_fts
    CROSS JOIN custom_foods cf ON cf.id = custom_foods_fts.rowid
    LEFT JOIN custom_food_portions p ON p.custom_food_id = cf.id AND p.sort_order = 0
    WHERE custom_foods_fts MATCH ? AND cf.deleted_at IS NULL
    ORDER BY r LIMIT 20
  `);
  const qRecents = db.prepare(`
    SELECT s.custom_food_id, MAX(fl.created_at) AS last_at
    FROM food_log_custom_sources s
    CROSS JOIN food_logs fl ON fl.id = s.food_log_id
    CROSS JOIN custom_foods cf ON cf.id = s.custom_food_id
    WHERE fl.deleted_at IS NULL AND cf.deleted_at IS NULL
    GROUP BY s.custom_food_id
    ORDER BY last_at DESC LIMIT 20
  `);
  const qGoal = db.prepare(`
    SELECT g.*, p.target_weight_change_kg, p.timeframe_weeks
    FROM daily_goals g
    LEFT JOIN daily_goal_timeframe_plans p ON p.effective_date_iso = g.effective_date_iso
    WHERE g.effective_date_iso <= ?
    ORDER BY g.effective_date_iso DESC LIMIT 1
  `);
  const qWeight = db.prepare("SELECT AVG(weight_kg) AS avg_w FROM weight_logs WHERE deleted_at IS NULL AND date_iso BETWEEN '2026-12-01' AND '2026-12-28'");
  const qCat = catDb
    ? catDb.prepare(`
        SELECT c.id, c.name, p.unit_label AS default_unit_label, p.grams_per_unit AS default_grams_per_unit, bm25(catalog_foods_fts) AS r
        FROM catalog_foods_fts
        CROSS JOIN catalog_foods c ON c.id = catalog_foods_fts.rowid
        LEFT JOIN catalog_food_portions p ON p.catalog_food_id = c.id AND p.sort_order = 0
        WHERE catalog_foods_fts MATCH 'chicken'
        ORDER BY r LIMIT 20
      `)
    : null;

  const stats = { role: 'reader', readsCompleted: 0, errors: [] };
  for (let i = 0; i < iterations; i++) {
    try {
      const dateIso = `2026-12-${String((i % 28) + 1).padStart(2, '0')}`;
      qDiary.all(dateIso);
      qFts.all(i % 2 === 0 ? 'cafe' : 'pho');
      qRecents.all();
      qGoal.get('2026-11-15');
      qWeight.get();
      if (qCat) qCat.all();
      stats.readsCompleted++;
    } catch (e) {
      stats.errors.push({ iteration: i, code: e.code, errcode: e.errcode, message: e.message });
    }
  }

  if (catDb) catDb.close();
  db.close();
  return stats;
}

function runBackupWorker(cfg) {
  const { dbPath, backupDir, snapshots, delayMs, busyTimeoutMs, prefix = 'stress-backup' } = cfg;
  const db = openUserDb(dbPath, busyTimeoutMs);
  const stats = { role: 'backup', snapshotsTaken: [], errors: [] };

  const sleepBuf = new Int32Array(new SharedArrayBuffer(4));
  for (let i = 0; i < snapshots; i++) {
    Atomics.wait(sleepBuf, 0, 0, delayMs);
    const outPath = path.join(backupDir, `${prefix}-${i}.sqlite`);
    try {
      if (fs.existsSync(outPath)) fs.unlinkSync(outPath);
      db.prepare('VACUUM INTO ?').run(outPath);
      stats.snapshotsTaken.push(outPath);
    } catch (e) {
      stats.errors.push({ snapshot: i, code: e.code, errcode: e.errcode, message: e.message });
    }
  }

  db.close();
  return stats;
}

const cfg = parentPort ? workerData : JSON.parse(process.env.KCALIO_WORKER_CFG);

let result;
if (cfg.role === 'writer') {
  result = runWriter(cfg);
} else if (cfg.role === 'hotspot_writer') {
  result = runHotspotWriter(cfg);
} else if (cfg.role === 'live_auditor') {
  result = runLiveAuditor(cfg);
} else if (cfg.role === 'reader') {
  result = runReader(cfg);
} else if (cfg.role === 'backup') {
  result = runBackupWorker(cfg);
} else {
  throw new Error(`Unknown worker role: ${cfg.role}`);
}

if (parentPort) {
  parentPort.postMessage(result);
} else {
  process.stdout.write(JSON.stringify(result));
}
