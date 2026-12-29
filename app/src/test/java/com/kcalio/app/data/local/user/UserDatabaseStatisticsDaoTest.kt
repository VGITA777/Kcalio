package com.kcalio.app.data.local.user

import com.kcalio.app.data.repository.RoomDiaryRepository
import com.kcalio.app.data.repository.RoomGoalRepository
import com.kcalio.app.data.repository.RoomWeightRepository
import com.kcalio.app.domain.model.GoalDirection
import com.kcalio.app.domain.model.GoalMode
import com.kcalio.app.domain.model.GoalPlan
import com.kcalio.app.domain.model.MealSlot
import com.kcalio.app.domain.model.TopLoggedFoodItem
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.time.LocalDate
import kotlin.time.Duration.Companion.seconds

class UserDatabaseStatisticsDaoTest {

    @Test
    fun observeDailySummariesInRange_filtersBoundsAggregatesAndExcludesSoftDeleted() = runBlocking {
        val db = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        var clockMs = 1_700_000_000_000L
        val diaryRepo = RoomDiaryRepository(db, nowEpochMs = { ++clockMs })
        try {
            // Outside before range
            diaryRepo.logQuickAdd(
                date = LocalDate.of(2026, 3, 9),
                mealSlot = MealSlot.BREAKFAST,
                foodName = "Before Window",
                kcal = 400.0,
                proteinG = 20.0,
                carbsG = 40.0,
                fatG = 15.0,
            )
            // Start boundary (2 entries on same day)
            diaryRepo.logQuickAdd(
                date = LocalDate.of(2026, 3, 10),
                mealSlot = MealSlot.BREAKFAST,
                foodName = "Oats",
                kcal = 300.0,
                proteinG = 10.0,
                carbsG = 50.0,
                fatG = 6.0,
            )
            diaryRepo.logQuickAdd(
                date = LocalDate.of(2026, 3, 10),
                mealSlot = MealSlot.LUNCH,
                foodName = "Chicken Salad",
                kcal = 450.0,
                proteinG = 40.0,
                carbsG = 20.0,
                fatG = 22.0,
            )
            // Mid-range with one active and one soft-deleted entry
            diaryRepo.logQuickAdd(
                date = LocalDate.of(2026, 3, 13),
                mealSlot = MealSlot.DINNER,
                foodName = "Salmon",
                kcal = 520.0,
                proteinG = 38.0,
                carbsG = 5.0,
                fatG = 35.0,
            )
            val deletedLogId = diaryRepo.logQuickAdd(
                date = LocalDate.of(2026, 3, 13),
                mealSlot = MealSlot.SNACKS,
                foodName = "Deleted Donut",
                kcal = 350.0,
                proteinG = 4.0,
                carbsG = 45.0,
                fatG = 18.0,
            )
            diaryRepo.softDeleteLog(deletedLogId)

            // End boundary
            diaryRepo.logQuickAdd(
                date = LocalDate.of(2026, 3, 16),
                mealSlot = MealSlot.SNACKS,
                foodName = "Apple",
                kcal = 95.0,
                proteinG = 0.5,
                carbsG = 25.0,
                fatG = 0.3,
            )
            // Outside after range
            diaryRepo.logQuickAdd(
                date = LocalDate.of(2026, 3, 17),
                mealSlot = MealSlot.BREAKFAST,
                foodName = "After Window",
                kcal = 500.0,
                proteinG = 25.0,
                carbsG = 60.0,
                fatG = 16.0,
            )

            withCollectedFlow(diaryRepo.observeDailySummariesInRange("2026-03-10", "2026-03-16")) { awaitNext ->
                val summaries = awaitNext { it.size == 3 }
                assertEquals(listOf("2026-03-10", "2026-03-13", "2026-03-16"), summaries.map { it.dateIso })

                val mar10 = summaries[0]
                assertEquals(750.0, mar10.totalKcal, 1e-9)
                assertEquals(50.0, mar10.totalProteinG, 1e-9)
                assertEquals(70.0, mar10.totalCarbsG, 1e-9)
                assertEquals(28.0, mar10.totalFatG, 1e-9)
                assertEquals(2, mar10.entryCount)

                val mar13 = summaries[1]
                assertEquals(520.0, mar13.totalKcal, 1e-9)
                assertEquals(1, mar13.entryCount)

                val mar16 = summaries[2]
                assertEquals(95.0, mar16.totalKcal, 1e-9)
                assertEquals(1, mar16.entryCount)

                // Undo soft-delete reactively re-emits updated Mar 13 totals on active collector
                diaryRepo.undoSoftDeleteLog(deletedLogId)
                val afterUndo = awaitNext { it.size == 3 && it[1].entryCount == 2 }
                assertEquals(870.0, afterUndo[1].totalKcal, 1e-9)
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun observeWeightsInRange_filtersExcludesSoftDeletedAndSortsAscendingInRepo() = runBlocking {
        val db = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        var clockMs = 1_700_000_000_000L
        val weightRepo = RoomWeightRepository(db, nowEpochMs = { ++clockMs })
        val weightDao = db.weightDao()
        try {
            weightRepo.upsertWeight(LocalDate.of(2026, 4, 3), 79.8)
            weightRepo.upsertWeight(LocalDate.of(2026, 4, 10), 79.0)
            weightRepo.upsertWeight(LocalDate.of(2026, 4, 12), 78.6)
            weightRepo.upsertWeight(LocalDate.of(2026, 4, 14), 78.3)
            weightRepo.upsertWeight(LocalDate.of(2026, 4, 16), 78.0)
            weightRepo.upsertWeight(LocalDate.of(2026, 4, 17), 77.7)

            // Soft-delete one in-range entry
            assertEquals(1, weightRepo.softDeleteWeight(LocalDate.of(2026, 4, 12)))

            // DAO emits descending; repository emits ascending
            val daoRows = withTimeout(5.seconds) {
                weightDao.observeWeightsInRange("2026-04-10", "2026-04-16").first()
            }
            assertEquals(listOf("2026-04-16", "2026-04-14", "2026-04-10"), daoRows.map { it.dateIso })

            withCollectedFlow(weightRepo.observeWeightsInRange("2026-04-10", "2026-04-16")) { awaitNext ->
                val repoEntries = awaitNext { it.size == 3 }
                assertEquals(listOf("2026-04-10", "2026-04-14", "2026-04-16"), repoEntries.map { it.dateIso })
                assertEquals(listOf(79.0, 78.3, 78.0), repoEntries.map { it.weightKg })

                // Re-upserting resurrects soft-deleted date and re-emits ascending
                weightRepo.upsertWeight(LocalDate.of(2026, 4, 12), 78.5)
                val afterResurrect = awaitNext { it.size == 4 }
                assertEquals(
                    listOf("2026-04-10", "2026-04-12", "2026-04-14", "2026-04-16"),
                    afterResurrect.map { it.dateIso },
                )
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun observeMealSlotTotalsInRange_groupsBySlotAndExcludesSoftDeletedAndOutOfRange() = runBlocking {
        val db = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        var clockMs = 1_700_000_000_000L
        val diaryRepo = RoomDiaryRepository(db, nowEpochMs = { ++clockMs })
        try {
            // Out of range
            diaryRepo.logQuickAdd(LocalDate.of(2026, 5, 1), MealSlot.BREAKFAST, "Early", 300.0, 10.0, 40.0, 8.0)
            diaryRepo.logQuickAdd(LocalDate.of(2026, 5, 10), MealSlot.DINNER, "Late", 700.0, 40.0, 50.0, 25.0)

            // In range [2026-05-02, 2026-05-08]
            diaryRepo.logQuickAdd(LocalDate.of(2026, 5, 2), MealSlot.BREAKFAST, "Eggs", 220.0, 18.0, 2.0, 15.0)
            diaryRepo.logQuickAdd(LocalDate.of(2026, 5, 4), MealSlot.BREAKFAST, "Toast", 180.0, 6.0, 32.0, 2.5)
            diaryRepo.logQuickAdd(LocalDate.of(2026, 5, 5), MealSlot.LUNCH, "Bowl", 610.0, 35.0, 70.0, 20.0)
            val deletedSnack = diaryRepo.logQuickAdd(
                LocalDate.of(2026, 5, 6),
                MealSlot.SNACKS,
                "Deleted Cookie",
                250.0,
                3.0,
                35.0,
                11.0,
            )
            diaryRepo.softDeleteLog(deletedSnack)

            withCollectedFlow(diaryRepo.observeMealSlotTotalsInRange("2026-05-02", "2026-05-08")) { awaitNext ->
                val totalsBySlot = awaitNext { it.size == 2 }.associateBy { it.mealSlot }
                assertEquals(setOf(MealSlot.BREAKFAST, MealSlot.LUNCH), totalsBySlot.keys)
                assertEquals(400.0, totalsBySlot.getValue(MealSlot.BREAKFAST).totalKcal, 1e-9)
                assertEquals(2, totalsBySlot.getValue(MealSlot.BREAKFAST).entryCount)
                assertEquals(610.0, totalsBySlot.getValue(MealSlot.LUNCH).totalKcal, 1e-9)
                assertEquals(1, totalsBySlot.getValue(MealSlot.LUNCH).entryCount)
                assertNull(totalsBySlot[MealSlot.DINNER])
                assertNull(totalsBySlot[MealSlot.SNACKS])

                // Post-mutation re-emission: undo deleted snack -> SNACKS slot appears
                diaryRepo.undoSoftDeleteLog(deletedSnack)
                val afterUndo = awaitNext { it.size == 3 }.associateBy { it.mealSlot }
                assertEquals(250.0, afterUndo.getValue(MealSlot.SNACKS).totalKcal, 1e-9)
                assertEquals(1, afterUndo.getValue(MealSlot.SNACKS).entryCount)

                // Post-mutation re-emission: insert DINNER -> DINNER slot appears
                diaryRepo.logQuickAdd(LocalDate.of(2026, 5, 8), MealSlot.DINNER, "Pasta", 540.0, 18.0, 80.0, 14.0)
                val afterDinner = awaitNext { it.size == 4 }.associateBy { it.mealSlot }
                assertEquals(540.0, afterDinner.getValue(MealSlot.DINNER).totalKcal, 1e-9)
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun observeTopFoodsInRange_groupsCaseInsensitivelyBreaksTiesAndAppliesLimit() = runBlocking {
        val db = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        var clockMs = 1_700_000_000_000L
        val diaryRepo = RoomDiaryRepository(db, nowEpochMs = { ++clockMs })
        try {
            val start = LocalDate.of(2026, 6, 1)
            val end = LocalDate.of(2026, 6, 7)

            // Out of range & soft-deleted should not affect counts or totals
            diaryRepo.logQuickAdd(LocalDate.of(2026, 5, 31), MealSlot.BREAKFAST, "greek yogurt", 500.0, 20.0, 20.0, 10.0)
            val deletedId = diaryRepo.logQuickAdd(start, MealSlot.BREAKFAST, "greek yogurt", 500.0, 20.0, 20.0, 10.0)
            diaryRepo.softDeleteLog(deletedId)

            // Group 1: Case-insensitive "Greek Yogurt" -> 3 logs, total 450.0, avg 150.0
            diaryRepo.logQuickAdd(start, MealSlot.BREAKFAST, "greek yogurt", 120.0, 12.0, 6.0, 0.0)
            diaryRepo.logQuickAdd(start.plusDays(1), MealSlot.BREAKFAST, "Greek Yogurt", 150.0, 15.0, 8.0, 0.0)
            diaryRepo.logQuickAdd(start.plusDays(2), MealSlot.SNACKS, "GREEK YOGURT", 180.0, 18.0, 9.0, 0.0)

            // Group 2: 2 logs, total 600.0 (highest total_kcal among count == 2)
            diaryRepo.logQuickAdd(start.plusDays(1), MealSlot.LUNCH, "Chicken Wrap", 300.0, 25.0, 30.0, 8.0)
            diaryRepo.logQuickAdd(start.plusDays(3), MealSlot.LUNCH, "chicken wrap", 300.0, 25.0, 30.0, 8.0)

            // Group 3 & 4: Tie on log_count (2) AND total_kcal (300.0) -> NOCASE alphabetical: "apple" < "Banana"
            diaryRepo.logQuickAdd(start.plusDays(1), MealSlot.SNACKS, "Banana", 150.0, 1.5, 36.0, 0.4)
            diaryRepo.logQuickAdd(start.plusDays(4), MealSlot.SNACKS, "banana", 150.0, 1.5, 36.0, 0.4)

            diaryRepo.logQuickAdd(start.plusDays(2), MealSlot.SNACKS, "apple", 150.0, 0.5, 38.0, 0.3)
            diaryRepo.logQuickAdd(start.plusDays(5), MealSlot.SNACKS, "Apple", 150.0, 0.5, 38.0, 0.3)

            // Group 5: 1 log
            val soupId = diaryRepo.logQuickAdd(end, MealSlot.DINNER, "Zucchini Soup", 200.0, 6.0, 20.0, 10.0)

            withCollectedFlow(diaryRepo.observeTopFoodsInRange(start.toString(), end.toString(), limit = 10)) { awaitNext ->
                val topAll = awaitNext { it.size == 5 }

                // Verify order: Greek Yogurt (3) -> Chicken Wrap (2, 600) -> Apple (2, 300, 'a') -> Banana (2, 300, 'b') -> Zucchini Soup (1)
                assertEquals(
                    listOf("greek yogurt", "chicken wrap", "apple", "banana", "zucchini soup"),
                    topAll.map { it.foodName.lowercase() },
                )
                // Verify MIN(food_name) preserves original casing (SQLite BINARY collation: 'GREEK YOGURT' < 'Greek Yogurt' < 'greek yogurt')
                val yogurt: TopLoggedFoodItem = topAll[0]
                assertEquals("GREEK YOGURT", yogurt.foodName)
                assertEquals(3, yogurt.logCount)
                assertEquals(450.0, yogurt.totalKcal, 1e-9)
                assertEquals(150.0, yogurt.avgKcal, 1e-9)
                assertEquals("Chicken Wrap", topAll[1].foodName)
                assertEquals(2, topAll[1].logCount)
                assertEquals(600.0, topAll[1].totalKcal, 1e-9)
                assertEquals("Apple", topAll[2].foodName)
                assertEquals("Banana", topAll[3].foodName)

                // Verify post-mutation re-emission: soft-deleting Zucchini Soup removes it from emitted top list
                diaryRepo.softDeleteLog(soupId)
                val afterDelete = awaitNext { it.size == 4 }
                assertTrue(afterDelete.none { it.foodName.equals("Zucchini Soup", ignoreCase = true) })
            }

            // Verify limit truncation
            val top2 = withTimeout(5.seconds) {
                diaryRepo.observeTopFoodsInRange(start.toString(), end.toString(), limit = 2).first()
            }
            assertEquals(2, top2.size)
            assertEquals(listOf("greek yogurt", "chicken wrap"), top2.map { it.foodName.lowercase() })
        } finally {
            db.close()
        }
    }

    @Test
    fun observeGoalsUpTo_returnsGoalsChronologicallyAndJoinsTimeframePlans() = runBlocking {
        val db = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        var clockMs = 1_700_000_000_000L
        val goalRepo = RoomGoalRepository(db, nowEpochMs = { ++clockMs })
        try {
            // Insert out of chronological order
            goalRepo.saveGoalPlan(
                GoalPlan(
                    effectiveDateIso = "2026-07-15",
                    goalMode = GoalMode.MANUAL,
                    goalDirection = GoalDirection.MAINTAIN,
                    kcalTarget = 2200,
                    proteinTargetG = 165,
                    carbsTargetG = 220,
                    fatTargetG = 73,
                ),
            )
            goalRepo.saveGoalPlan(
                GoalPlan(
                    effectiveDateIso = "2026-07-01",
                    goalMode = GoalMode.TIMEFRAME_PLAN,
                    goalDirection = GoalDirection.LOSE,
                    kcalTarget = 1850,
                    proteinTargetG = 145,
                    carbsTargetG = 185,
                    fatTargetG = 58,
                    targetWeightChangeKg = 4.0,
                    timeframeWeeks = 8,
                ),
            )
            goalRepo.saveGoalPlan(
                GoalPlan(
                    effectiveDateIso = "2026-07-25",
                    goalMode = GoalMode.TIMEFRAME_PLAN,
                    goalDirection = GoalDirection.GAIN,
                    kcalTarget = 2600,
                    proteinTargetG = 170,
                    carbsTargetG = 310,
                    fatTargetG = 75,
                    targetWeightChangeKg = 3.0,
                    timeframeWeeks = 12,
                ),
            )

            withCollectedFlow(goalRepo.observeGoalsUpTo("2026-07-15")) { awaitNext ->
                val upToJul15 = awaitNext { it.size == 2 }
                assertEquals(listOf("2026-07-01", "2026-07-15"), upToJul15.map { it.effectiveDateIso })
                assertEquals(4.0, upToJul15[0].targetWeightChangeKg!!, 1e-9)
                assertEquals(8, upToJul15[0].timeframeWeeks)
                assertNull(upToJul15[1].targetWeightChangeKg)
                assertNull(upToJul15[1].timeframeWeeks)
                assertEquals(2200, upToJul15[1].kcalTarget)

                // Post-mutation re-emission: add an intermediate goal effective 2026-07-10
                goalRepo.saveGoalPlan(
                    GoalPlan(
                        effectiveDateIso = "2026-07-10",
                        goalMode = GoalMode.MANUAL,
                        goalDirection = GoalDirection.LOSE,
                        kcalTarget = 1950,
                        proteinTargetG = 155,
                        carbsTargetG = 195,
                        fatTargetG = 60,
                    ),
                )
                val updated = awaitNext { it.size == 3 }
                assertEquals(listOf("2026-07-01", "2026-07-10", "2026-07-15"), updated.map { it.effectiveDateIso })
                assertEquals(1950, updated[1].kcalTarget)
            }

            val upToJun30 = withTimeout(5.seconds) {
                goalRepo.observeGoalsUpTo("2026-06-30").first()
            }
            assertTrue(upToJun30.isEmpty())
        } finally {
            db.close()
        }
    }

    @Test
    fun observeLoggedDatesUpTo_returnsDistinctDatesDescendingAndExcludesSoftDeletedOnlyDays() = runBlocking {
        val db = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        var clockMs = 1_700_000_000_000L
        val diaryRepo = RoomDiaryRepository(db, nowEpochMs = { ++clockMs })
        try {
            // Two entries on 2026-08-12 -> distinct single entry
            diaryRepo.logQuickAdd(LocalDate.of(2026, 8, 12), MealSlot.BREAKFAST, "Eggs", 200.0, 14.0, 2.0, 14.0)
            diaryRepo.logQuickAdd(LocalDate.of(2026, 8, 12), MealSlot.LUNCH, "Rice", 250.0, 5.0, 54.0, 1.0)

            // Soft-deleted-only day on 2026-08-11 -> excluded
            val deletedOnlyId = diaryRepo.logQuickAdd(
                LocalDate.of(2026, 8, 11),
                MealSlot.DINNER,
                "Ghost Meal",
                500.0,
                20.0,
                50.0,
                20.0,
            )
            diaryRepo.softDeleteLog(deletedOnlyId)

            // Earlier active day
            diaryRepo.logQuickAdd(LocalDate.of(2026, 8, 10), MealSlot.SNACKS, "Nuts", 180.0, 6.0, 6.0, 15.0)
            // Future day beyond endDateIso -> excluded
            diaryRepo.logQuickAdd(LocalDate.of(2026, 8, 20), MealSlot.BREAKFAST, "Future", 300.0, 12.0, 40.0, 9.0)

            withCollectedFlow(diaryRepo.observeLoggedDatesUpTo("2026-08-15")) { awaitNext ->
                val dates = awaitNext { it.size == 2 }
                assertEquals(listOf("2026-08-12", "2026-08-10"), dates)

                // Post-mutation re-emission: undo soft-delete restores 2026-08-11
                diaryRepo.undoSoftDeleteLog(deletedOnlyId)
                val afterUndo = awaitNext { it.size == 3 }
                assertEquals(listOf("2026-08-12", "2026-08-11", "2026-08-10"), afterUndo)
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun statisticsRepositories_validateCanonicalDatesRangesAndLimit() {
        val db = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        val diaryRepo = RoomDiaryRepository(db)
        val goalRepo = RoomGoalRepository(db)
        val weightRepo = RoomWeightRepository(db)
        try {
            // Malformed start/end dates & reversed ranges
            assertThrowsIllegalArg { diaryRepo.observeDailySummariesInRange("2026-3-1", "2026-03-10") }
            assertThrowsIllegalArg { diaryRepo.observeDailySummariesInRange("2026-03-01", "2026-3-10") }
            assertThrowsIllegalArg { diaryRepo.observeDailySummariesInRange("2026-03-10", "2026-03-01") }
            assertThrowsIllegalArg { diaryRepo.observeMealSlotTotalsInRange("2026-03-01", "2026-02-30") }
            assertThrowsIllegalArg { diaryRepo.observeMealSlotTotalsInRange("2026-03-10", "2026-03-01") }
            assertThrowsIllegalArg { diaryRepo.observeTopFoodsInRange("2026-03-01", "not-a-date", limit = 5) }
            assertThrowsIllegalArg { diaryRepo.observeTopFoodsInRange("2026-03-10", "2026-03-01", limit = 5) }
            assertThrowsIllegalArg { diaryRepo.observeTopFoodsInRange("2026-03-01", "2026-03-10", limit = 0) }
            assertThrowsIllegalArg { diaryRepo.observeTopFoodsInRange("2026-03-01", "2026-03-10", limit = -1) }
            assertThrowsIllegalArg { diaryRepo.observeLoggedDatesUpTo("invalid-date") }
            assertThrowsIllegalArg { goalRepo.observeGoalsUpTo("2026-02-30") }
            assertThrowsIllegalArg { goalRepo.observeGoalsUpTo("2026-7-1") }
            assertThrowsIllegalArg { weightRepo.observeWeightsInRange("2026-03-01", "2026-3-10") }
            assertThrowsIllegalArg { weightRepo.observeWeightsInRange("2026-03-10", "2026-03-01") }
        } finally {
            db.close()
        }
    }

    private suspend fun <T> withCollectedFlow(
        flow: Flow<T>,
        block: suspend (awaitMatching: suspend ((T) -> Boolean) -> T) -> Unit,
    ) {
        val emissions = Channel<T>(Channel.UNLIMITED)
        kotlinx.coroutines.coroutineScope {
            val collectorJob = launch {
                flow.collect { value -> emissions.send(value) }
            }
            try {
                val awaitMatching: suspend ((T) -> Boolean) -> T = { predicate ->
                    withTimeout(5.seconds) {
                        while (true) {
                            val item = emissions.receive()
                            if (predicate(item)) return@withTimeout item
                        }
                        @Suppress("UNREACHABLE_CODE")
                        error("unreachable")
                    }
                }
                block(awaitMatching)
            } finally {
                collectorJob.cancelAndJoin()
                emissions.close()
            }
        }
    }

    private fun assertThrowsIllegalArg(block: () -> Unit) {
        try {
            block()
            fail("Expected IllegalArgumentException")
        } catch (_: IllegalArgumentException) {
            // expected
        }
    }
}
