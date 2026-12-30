package com.kcalio.app.data.repository

import com.kcalio.app.data.local.countGoalSubtypeViolations
import com.kcalio.app.data.local.execRawSql
import com.kcalio.app.data.local.querySingleLong
import com.kcalio.app.data.local.user.UserDatabaseHolder
import com.kcalio.app.domain.model.FoodPortion
import com.kcalio.app.domain.model.GoalDirection
import com.kcalio.app.domain.model.GoalMode
import com.kcalio.app.domain.model.GoalPlan
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import kotlin.time.Duration.Companion.seconds

class RoomCustomFoodAndGoalRepositoryTest {

    @Test
    fun customFoodRepository_updateMissingAndSoftDeletedIds_throwNoSuchElement() = runBlocking {
        val db = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        var clockMs = 1_700_000_000_000L
        val repo = RoomCustomFoodRepository(db, nowEpochMs = { ++clockMs })
        try {
            // Missing ID
            assertThrowsNoSuchElement("update missing id") {
                repo.updateCustomFood(
                    id = 999L,
                    name = "Ghost Food",
                    kcalPer100g = 100.0,
                    proteinPer100g = 10.0,
                    carbsPer100g = 10.0,
                    fatPer100g = 2.0,
                )
            }

            // Soft-deleted ID
            val id = repo.createCustomFood(
                name = "Temp Food",
                kcalPer100g = 120.0,
                proteinPer100g = 8.0,
                carbsPer100g = 12.0,
                fatPer100g = 4.0,
            )
            repo.softDeleteCustomFood(id)
            assertNull(repo.getActiveCustomFoodById(id))
            assertThrowsNoSuchElement("update soft-deleted id") {
                repo.updateCustomFood(
                    id = id,
                    name = "Updated Temp Food",
                    kcalPer100g = 150.0,
                    proteinPer100g = 10.0,
                    carbsPer100g = 15.0,
                    fatPer100g = 5.0,
                )
            }
            assertEquals(1L, db.querySingleLong("SELECT COUNT(*) FROM custom_foods"))
            assertTrue(withTimeout(5.seconds) { repo.observeActiveCustomFoods().first() }.isEmpty())
        } finally {
            db.close()
        }
    }

    @Test
    fun customFoodRepository_validatesIdsTextMacrosPortionsAndSetFavoriteMissingId() = runBlocking {
        val db = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        var clockMs = 1_700_000_000_000L
        val repo = RoomCustomFoodRepository(db, nowEpochMs = { ++clockMs })
        try {
            val validId = repo.createCustomFood(
                name = "Base Oats",
                brand = "Pantry",
                kcalPer100g = 380.0,
                proteinPer100g = 13.0,
                carbsPer100g = 67.0,
                fatPer100g = 7.0,
                portions = listOf(
                    FoodPortion(unitLabel = "cup", gramsPerUnit = 80.0, defaultQuantity = 0.5, sortOrder = 0),
                ),
            )

            // Non-positive IDs rejected across all ID-taking operations
            listOf(0L, -1L).forEach { badId ->
                assertThrowsIAE("getActiveCustomFoodById($badId)") { repo.getActiveCustomFoodById(badId) }
                assertThrowsIAE("setFavorite($badId)") { repo.setFavorite(badId, true) }
                assertThrowsIAE("softDeleteCustomFood($badId)") { repo.softDeleteCustomFood(badId) }
                assertThrowsIAE("hardDeleteCustomFood($badId)") { repo.hardDeleteCustomFood(badId) }
                assertThrowsIAE("updateCustomFood($badId)") {
                    repo.updateCustomFood(badId, "Valid", "", 10.0, 1.0, 1.0, 1.0)
                }
            }

            // Invalid name and brand
            listOf("", "   ", "\t\n\r ", "Bad\u0000Name").forEach { badName ->
                assertThrowsIAE("create name='$badName'") {
                    repo.createCustomFood(badName, "", 10.0, 1.0, 1.0, 1.0)
                }
                assertThrowsIAE("update name='$badName'") {
                    repo.updateCustomFood(validId, badName, "", 10.0, 1.0, 1.0, 1.0)
                }
            }
            assertThrowsIAE("create NUL brand") {
                repo.createCustomFood("Valid", "Brand\u0000", 10.0, 1.0, 1.0, 1.0)
            }
            assertThrowsIAE("update NUL brand") {
                repo.updateCustomFood(validId, "Valid", "Brand\u0000", 10.0, 1.0, 1.0, 1.0)
            }

            // Invalid macros across all four fields on both create and update
            val badReals = listOf(
                -0.01,
                ValidationGuards.MAX_DOMAIN_REAL + 0.01,
                Double.NaN,
                Double.POSITIVE_INFINITY,
                Double.NEGATIVE_INFINITY,
            )
            badReals.forEach { bad ->
                assertThrowsIAE("create kcal=$bad") { repo.createCustomFood("X", "", bad, 0.0, 0.0, 0.0) }
                assertThrowsIAE("create protein=$bad") { repo.createCustomFood("X", "", 0.0, bad, 0.0, 0.0) }
                assertThrowsIAE("create carbs=$bad") { repo.createCustomFood("X", "", 0.0, 0.0, bad, 0.0) }
                assertThrowsIAE("create fat=$bad") { repo.createCustomFood("X", "", 0.0, 0.0, 0.0, bad) }
                assertThrowsIAE("update kcal=$bad") { repo.updateCustomFood(validId, "X", "", bad, 0.0, 0.0, 0.0) }
                assertThrowsIAE("update protein=$bad") { repo.updateCustomFood(validId, "X", "", 0.0, bad, 0.0, 0.0) }
                assertThrowsIAE("update carbs=$bad") { repo.updateCustomFood(validId, "X", "", 0.0, 0.0, bad, 0.0) }
                assertThrowsIAE("update fat=$bad") { repo.updateCustomFood(validId, "X", "", 0.0, 0.0, 0.0, bad) }
            }

            // Pure-numeric and fraction (including spaced fraction) portion unit labels rejected
            listOf("1", "1/2", "0.5", "1.5/2", "2 / 3", "2 /3", "2/ 3").forEach { numericUnit ->
                assertThrowsIAE("create numeric unit '$numericUnit'") {
                    repo.createCustomFood(
                        name = "Bad Unit",
                        kcalPer100g = 100.0,
                        proteinPer100g = 5.0,
                        carbsPer100g = 10.0,
                        fatPer100g = 2.0,
                        portions = listOf(FoodPortion(unitLabel = numericUnit, gramsPerUnit = 30.0)),
                    )
                }
                assertThrowsIAE("update numeric unit '$numericUnit'") {
                    repo.updateCustomFood(
                        id = validId,
                        name = "Base Oats",
                        kcalPer100g = 380.0,
                        proteinPer100g = 13.0,
                        carbsPer100g = 67.0,
                        fatPer100g = 7.0,
                        portions = listOf(FoodPortion(unitLabel = numericUnit, gramsPerUnit = 30.0)),
                    )
                }
            }

            // defaultQuantity <= 0, > MAX_DOMAIN_REAL, NaN, Infinity rejected
            listOf(0.0, -1.0, ValidationGuards.MAX_DOMAIN_REAL + 1.0, Double.NaN, Double.POSITIVE_INFINITY)
                .forEach { badQty ->
                    assertThrowsIAE("defaultQuantity=$badQty") {
                        repo.createCustomFood(
                            name = "Bad Qty",
                            kcalPer100g = 100.0,
                            proteinPer100g = 5.0,
                            carbsPer100g = 10.0,
                            fatPer100g = 2.0,
                            portions = listOf(
                                FoodPortion(
                                    unitLabel = "scoop",
                                    gramsPerUnit = 30.0,
                                    defaultQuantity = badQty,
                                    sortOrder = 0,
                                ),
                            ),
                        )
                    }
                }

            // Negative sortOrder and duplicate sortOrder rejected
            assertThrowsIAE("negative sortOrder") {
                repo.createCustomFood(
                    name = "Neg Sort",
                    kcalPer100g = 100.0,
                    proteinPer100g = 5.0,
                    carbsPer100g = 10.0,
                    fatPer100g = 2.0,
                    portions = listOf(
                        FoodPortion(unitLabel = "cup", gramsPerUnit = 80.0, defaultQuantity = 1.0, sortOrder = -1),
                    ),
                )
            }
            assertThrowsIAE("duplicate sortOrder") {
                repo.createCustomFood(
                    name = "Dup Sort",
                    kcalPer100g = 100.0,
                    proteinPer100g = 5.0,
                    carbsPer100g = 10.0,
                    fatPer100g = 2.0,
                    portions = listOf(
                        FoodPortion(unitLabel = "cup", gramsPerUnit = 80.0, defaultQuantity = 1.0, sortOrder = 0),
                        FoodPortion(unitLabel = "bowl", gramsPerUnit = 160.0, defaultQuantity = 1.0, sortOrder = 0),
                    ),
                )
            }

            // setFavorite on missing positive ID is currently a silent no-op (updates 0 rows, does not insert)
            repo.setFavorite(id = 42_424L, isFavorite = true)
            assertNull(repo.getActiveCustomFoodById(42_424L))
            assertEquals(1L, db.querySingleLong("SELECT COUNT(*) FROM custom_foods"))
            val existing = repo.getActiveCustomFoodById(validId)
            assertNotNull(existing)
            assertEquals(false, existing!!.isFavorite)
            assertEquals("Base Oats", existing.name)
            assertEquals(1, existing.portions.size)
        } finally {
            db.close()
        }
    }

    @Test
    fun goalRepository_saveGoalPlan_validatesAllGuards_andCleansUpTimeframeSubtypeOnMaintainTransition() = runBlocking {
        val db = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        var clockMs = 1_700_000_000_000L
        val repo = RoomGoalRepository(db, nowEpochMs = { ++clockMs })
        try {
            // 1. Canonical date guard
            listOf("", "2026-3-1", "2026-02-29", "invalid", "2026-03-01\u0000").forEach { badDate ->
                assertThrowsIAE("effectiveDateIso='$badDate'") {
                    repo.saveGoalPlan(
                        GoalPlan(
                            effectiveDateIso = badDate,
                            goalMode = GoalMode.MANUAL,
                            goalDirection = GoalDirection.MAINTAIN,
                            kcalTarget = 2000,
                            proteinTargetG = 150,
                            carbsTargetG = 200,
                            fatTargetG = 67,
                        ),
                    )
                }
            }

            // 2. Calorie & macro target guards
            listOf(0, -1, -500).forEach { badKcal ->
                assertThrowsIAE("kcalTarget=$badKcal") {
                    repo.saveGoalPlan(
                        GoalPlan(
                            effectiveDateIso = "2026-03-01",
                            goalMode = GoalMode.MANUAL,
                            goalDirection = GoalDirection.MAINTAIN,
                            kcalTarget = badKcal,
                            proteinTargetG = 150,
                            carbsTargetG = 200,
                            fatTargetG = 67,
                        ),
                    )
                }
            }
            assertThrowsIAE("proteinTargetG < 0") {
                repo.saveGoalPlan(
                    GoalPlan("2026-03-01", GoalMode.MANUAL, GoalDirection.MAINTAIN, 2000, -1, 200, 67),
                )
            }
            assertThrowsIAE("carbsTargetG < 0") {
                repo.saveGoalPlan(
                    GoalPlan("2026-03-01", GoalMode.MANUAL, GoalDirection.MAINTAIN, 2000, 150, -1, 67),
                )
            }
            assertThrowsIAE("fatTargetG < 0") {
                repo.saveGoalPlan(
                    GoalPlan("2026-03-01", GoalMode.MANUAL, GoalDirection.MAINTAIN, 2000, 150, 200, -1),
                )
            }

            // 3. TIMEFRAME_PLAN + LOSE/GAIN require finite positive targetWeightChangeKg <= MAX_DOMAIN_REAL & weeks >= 1
            listOf(GoalDirection.LOSE, GoalDirection.GAIN).forEach { dir ->
                assertThrowsIAE("$dir null weightChange") {
                    repo.saveGoalPlan(
                        GoalPlan("2026-03-01", GoalMode.TIMEFRAME_PLAN, dir, 1900, 140, 190, 60, null, 8),
                    )
                }
                listOf(0.0, -2.5, ValidationGuards.MAX_DOMAIN_REAL + 1.0, Double.NaN, Double.POSITIVE_INFINITY)
                    .forEach { badChange ->
                        assertThrowsIAE("$dir weightChange=$badChange") {
                            repo.saveGoalPlan(
                                GoalPlan(
                                    "2026-03-01",
                                    GoalMode.TIMEFRAME_PLAN,
                                    dir,
                                    1900,
                                    140,
                                    190,
                                    60,
                                    badChange,
                                    8,
                                ),
                            )
                        }
                    }
                assertThrowsIAE("$dir null weeks") {
                    repo.saveGoalPlan(
                        GoalPlan("2026-03-01", GoalMode.TIMEFRAME_PLAN, dir, 1900, 140, 190, 60, 4.0, null),
                    )
                }
                listOf(0, -4).forEach { badWeeks ->
                    assertThrowsIAE("$dir weeks=$badWeeks") {
                        repo.saveGoalPlan(
                            GoalPlan("2026-03-01", GoalMode.TIMEFRAME_PLAN, dir, 1900, 140, 190, 60, 4.0, badWeeks),
                        )
                    }
                }
            }

            // 4. TIMEFRAME_PLAN + MAINTAIN and MANUAL + any direction reject non-null timeframe parameters
            val nonSubtypeCombos = listOf(
                GoalMode.TIMEFRAME_PLAN to GoalDirection.MAINTAIN,
                GoalMode.MANUAL to GoalDirection.LOSE,
                GoalMode.MANUAL to GoalDirection.MAINTAIN,
                GoalMode.MANUAL to GoalDirection.GAIN,
            )
            nonSubtypeCombos.forEach { (mode, dir) ->
                assertThrowsIAE("$mode/$dir with weightChange") {
                    repo.saveGoalPlan(GoalPlan("2026-03-01", mode, dir, 2000, 150, 200, 67, 4.0, null))
                }
                assertThrowsIAE("$mode/$dir with weeks") {
                    repo.saveGoalPlan(GoalPlan("2026-03-01", mode, dir, 2000, 150, 200, 67, null, 8))
                }
                assertThrowsIAE("$mode/$dir with both") {
                    repo.saveGoalPlan(GoalPlan("2026-03-01", mode, dir, 2000, 150, 200, 67, 4.0, 8))
                }
            }
            assertEquals(0L, db.querySingleLong("SELECT COUNT(*) FROM daily_goals"))
            assertEquals(0L, db.querySingleLong("SELECT COUNT(*) FROM daily_goal_timeframe_plans"))

            // 5. Transition: TIMEFRAME_PLAN + LOSE -> TIMEFRAME_PLAN + MAINTAIN deletes stale subtype row
            repo.saveGoalPlan(
                GoalPlan(
                    effectiveDateIso = "2026-04-01",
                    goalMode = GoalMode.TIMEFRAME_PLAN,
                    goalDirection = GoalDirection.LOSE,
                    kcalTarget = 1850,
                    proteinTargetG = 145,
                    carbsTargetG = 180,
                    fatTargetG = 58,
                    targetWeightChangeKg = 5.0,
                    timeframeWeeks = 10,
                ),
            )
            assertEquals(
                1L,
                db.querySingleLong(
                    "SELECT COUNT(*) FROM daily_goal_timeframe_plans WHERE effective_date_iso = '2026-04-01'",
                ),
            )

            repo.saveGoalPlan(
                GoalPlan(
                    effectiveDateIso = "2026-04-01",
                    goalMode = GoalMode.TIMEFRAME_PLAN,
                    goalDirection = GoalDirection.MAINTAIN,
                    kcalTarget = 2250,
                    proteinTargetG = 150,
                    carbsTargetG = 260,
                    fatTargetG = 68,
                    targetWeightChangeKg = null,
                    timeframeWeeks = null,
                ),
            )
            assertEquals(
                0L,
                db.querySingleLong(
                    "SELECT COUNT(*) FROM daily_goal_timeframe_plans WHERE effective_date_iso = '2026-04-01'",
                ),
            )
            val active = repo.getActiveGoal("2026-04-01")
            assertNotNull(active)
            assertEquals(GoalMode.TIMEFRAME_PLAN, active!!.goalMode)
            assertEquals(GoalDirection.MAINTAIN, active.goalDirection)
            assertEquals(2250, active.kcalTarget)
            assertNull(active.targetWeightChangeKg)
            assertNull(active.timeframeWeeks)
            assertEquals(0L, db.countGoalSubtypeViolations())
        } finally {
            db.close()
        }
    }

    @Test
    fun customFoodRepository_searchCustomFoodsGuardsAgainstSqliteException() = runBlocking {
        val db = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        var clockMs = 1_700_000_000_000L
        val repo = RoomCustomFoodRepository(db, nowEpochMs = { ++clockMs })
        try {
            repo.createCustomFood(
                name = "Base Oats",
                kcalPer100g = 380.0,
                proteinPer100g = 13.0,
                carbsPer100g = 67.0,
                fatPer100g = 7.0,
            )
            assertEquals(1, repo.searchCustomFoods("oats").size)

            // Drop FTS5 virtual table so customFoodDao.searchFts throws androidx.sqlite.SQLiteException
            db.execRawSql("DROP TABLE custom_foods_fts;")

            val ftsFallback = repo.searchCustomFoods("oats")
            assertTrue(ftsFallback.isEmpty())

            // Blank query bypasses FTS and still returns active custom foods
            val blankQueryResults = repo.searchCustomFoods("   ")
            assertEquals(1, blankQueryResults.size)
        } finally {
            db.close()
        }
    }

    private suspend fun assertThrowsIAE(label: String, block: suspend () -> Unit) {
        try {
            block()
            fail("Expected IllegalArgumentException for $label")
        } catch (_: IllegalArgumentException) {
            // expected
        }
    }

    private suspend fun assertThrowsNoSuchElement(label: String, block: suspend () -> Unit) {
        try {
            block()
            fail("Expected NoSuchElementException for $label")
        } catch (_: NoSuchElementException) {
            // expected
        }
    }
}
