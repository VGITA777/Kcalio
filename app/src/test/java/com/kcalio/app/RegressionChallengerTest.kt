package com.kcalio.app

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import androidx.room3.useReaderConnection
import androidx.room3.useWriterConnection
import com.kcalio.app.data.local.TestCatalogAndUserDbFixtures
import com.kcalio.app.data.local.assertFtsIntegrityValid
import com.kcalio.app.data.local.countFoodLogProvenanceViolations
import com.kcalio.app.data.local.countForeignKeyViolations
import com.kcalio.app.data.local.countGoalSubtypeViolations
import com.kcalio.app.data.local.querySingleLong
import com.kcalio.app.data.local.singleLong
import com.kcalio.app.data.local.singleText
import com.kcalio.app.data.local.user.UserDatabaseHolder
import com.kcalio.app.data.repository.RoomCustomFoodRepository
import com.kcalio.app.data.repository.RoomDiaryRepository
import com.kcalio.app.data.repository.RoomGoalRepository
import com.kcalio.app.data.repository.RoomWeightRepository
import com.kcalio.app.domain.model.ActivityLevel
import com.kcalio.app.domain.model.FoodPortion
import com.kcalio.app.domain.model.GoalCalculationInput
import com.kcalio.app.domain.model.GoalCalculationResult
import com.kcalio.app.domain.model.GoalDirection
import com.kcalio.app.domain.model.GoalMode
import com.kcalio.app.domain.model.GoalPlan
import com.kcalio.app.domain.model.GoalSafetyWarning
import com.kcalio.app.domain.model.GoalValidationError
import com.kcalio.app.domain.model.MealSlot
import com.kcalio.app.domain.model.Sex
import com.kcalio.app.domain.usecase.CalculateGoalPlanUseCase
import com.kcalio.app.ui.diary.DiaryViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicLong
import kotlin.time.Duration.Companion.seconds

class RegressionChallengerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun concurrencyProbe_fileBackedWal_concurrentWritesAndReads_zeroErrorsAndZeroOrphans() = runBlocking {
        repeat(10) { round ->
            val dbFile = File(tempFolder.newFolder(), "concurrent_probe_$round.db")
            val db = UserDatabaseHolder.createFileUserDatabaseForTest(dbFile.absolutePath)
            val clock = AtomicLong(1_700_000_000_000L)
            val customFoodRepo = RoomCustomFoodRepository(db, nowEpochMs = clock::incrementAndGet)
            val diaryRepo = RoomDiaryRepository(db, nowEpochMs = clock::incrementAndGet)
            val goalRepo = RoomGoalRepository(db, nowEpochMs = clock::incrementAndGet)
            val weightRepo = RoomWeightRepository(db, nowEpochMs = clock::incrementAndGet)

            try {
                val seedFoodIds = (1..4).map { idx ->
                    customFoodRepo.createCustomFood(
                        name = "Seed Protein $idx",
                        brand = "Brand $idx",
                        kcalPer100g = 120.0 + idx * 10,
                        proteinPer100g = 20.0,
                        carbsPer100g = 5.0,
                        fatPer100g = 2.0,
                    )
                }

                val workerCount = 12
                val iterationsPerWorker = 20

                val createdCustomFoodIds = coroutineScope {
                    val writers = (0 until workerCount).map { workerIdx ->
                        async(Dispatchers.IO) {
                            val localFoodIds = mutableListOf<Long>()
                            repeat(iterationsPerWorker) { iter ->
                                val dayOffset = (workerIdx + iter) % 5
                                val date = LocalDate.of(2026, 6, 1 + dayOffset)
                                val dateIso = date.toString()

                                // 1. Concurrent createCustomFood
                                val createdId = customFoodRepo.createCustomFood(
                                    name = "Concurrent Food w${workerIdx}_i$iter",
                                    brand = "Lab",
                                    kcalPer100g = 200.0,
                                    proteinPer100g = 15.0,
                                    carbsPer100g = 20.0,
                                    fatPer100g = 6.0,
                                )
                                localFoodIds += createdId

                                // 2. Concurrent logCustomFood on shared seed foods
                                val seedId = seedFoodIds[(workerIdx + iter) % seedFoodIds.size]
                                diaryRepo.logCustomFood(
                                    date = date,
                                    mealSlot = MealSlot.entries[(workerIdx + iter) % MealSlot.entries.size],
                                    customFoodId = seedId,
                                    grams = 150.0,
                                )

                                // 3. Concurrent logQuickAdd with grams = 0.0
                                diaryRepo.logQuickAdd(
                                    date = date,
                                    mealSlot = MealSlot.SNACKS,
                                    foodName = "Quick w${workerIdx}_i$iter",
                                    kcal = 100.0,
                                    proteinG = 5.0,
                                    carbsG = 10.0,
                                    fatG = 4.0,
                                    grams = 0.0,
                                )

                                // 4. Concurrent saveGoalPlan subtype transitions on overlapping dates
                                val modeSelector = (workerIdx + iter) % 3
                                when (modeSelector) {
                                    0 -> goalRepo.saveGoalPlan(
                                        GoalPlan(
                                            effectiveDateIso = dateIso,
                                            goalMode = GoalMode.TIMEFRAME_PLAN,
                                            goalDirection = GoalDirection.LOSE,
                                            kcalTarget = 1900,
                                            proteinTargetG = 140,
                                            carbsTargetG = 190,
                                            fatTargetG = 60,
                                            targetWeightChangeKg = 4.0,
                                            timeframeWeeks = 8,
                                        ),
                                    )

                                    1 -> goalRepo.saveGoalPlan(
                                        GoalPlan(
                                            effectiveDateIso = dateIso,
                                            goalMode = GoalMode.TIMEFRAME_PLAN,
                                            goalDirection = GoalDirection.MAINTAIN,
                                            kcalTarget = 2300,
                                            proteinTargetG = 150,
                                            carbsTargetG = 250,
                                            fatTargetG = 70,
                                            targetWeightChangeKg = null,
                                            timeframeWeeks = null,
                                        ),
                                    )

                                    else -> goalRepo.saveGoalPlan(
                                        GoalPlan(
                                            effectiveDateIso = dateIso,
                                            goalMode = GoalMode.MANUAL,
                                            goalDirection = GoalDirection.GAIN,
                                            kcalTarget = 2600,
                                            proteinTargetG = 160,
                                            carbsTargetG = 300,
                                            fatTargetG = 80,
                                            targetWeightChangeKg = null,
                                            timeframeWeeks = null,
                                        ),
                                    )
                                }

                                // 5. Concurrent upsertWeight on overlapping dates
                                weightRepo.upsertWeight(
                                    date = date,
                                    weightKg = 70.0 + ((workerIdx + iter) % 10) * 0.1,
                                )
                            }
                            localFoodIds
                        }
                    }

                    // Concurrent readers hammering WAL alongside writers
                    val readers = (0 until 4).map { readerIdx ->
                        async(Dispatchers.IO) {
                            repeat(iterationsPerWorker * 2) { iter ->
                                val dateIso = LocalDate.of(2026, 6, 1 + (iter % 5)).toString()
                                withTimeout(5.seconds) { diaryRepo.observeLogsForDate(dateIso).first() }
                                goalRepo.getActiveGoal(dateIso)
                                customFoodRepo.searchCustomFoods(if (readerIdx % 2 == 0) "Concurrent" else "Seed")
                                weightRepo.getLatestWeightAsOf(dateIso)
                            }
                        }
                    }

                    val writerResults = writers.awaitAll()
                    readers.awaitAll()
                    writerResults.flatten()
                }

                val expectedCreatedFoods = workerCount * iterationsPerWorker
                val expectedFoodLogs = workerCount * iterationsPerWorker * 2L

                assertEquals(expectedCreatedFoods, createdCustomFoodIds.distinct().size)
                assertEquals(
                    seedFoodIds.size + expectedCreatedFoods.toLong(),
                    db.querySingleLong("SELECT COUNT(*) FROM custom_foods"),
                )
                assertEquals(expectedFoodLogs, db.querySingleLong("SELECT COUNT(*) FROM food_logs"))
                assertEquals(
                    (workerCount * iterationsPerWorker).toLong(),
                    db.querySingleLong("SELECT COUNT(*) FROM food_log_custom_sources"),
                )
                assertEquals(5L, db.querySingleLong("SELECT COUNT(*) FROM daily_goals"))
                assertEquals(5L, db.querySingleLong("SELECT COUNT(*) FROM weight_logs"))

                assertEquals(0L, db.countForeignKeyViolations())
                assertEquals(0L, db.countFoodLogProvenanceViolations())
                assertEquals(0L, db.countGoalSubtypeViolations())
                val readerFtsMatchCount = db.useReaderConnection {
                    it.singleLong("SELECT COUNT(*) FROM custom_foods_fts WHERE custom_foods_fts MATCH '\"Concurrent\"*'")
                }
                assertEquals(expectedCreatedFoods.toLong(), readerFtsMatchCount)
                val writerIntegrity = db.useWriterConnection { it.singleText("PRAGMA integrity_check;") }
                assertEquals("Round $round Writer PRAGMA integrity_check", "ok", writerIntegrity)
                val freshIntegrity = androidx.sqlite.driver.bundled.BundledSQLiteDriver()
                    .open(dbFile.absolutePath)
                    .let { conn ->
                        try {
                            conn.prepare("PRAGMA integrity_check;").use { stmt ->
                                assertTrue(stmt.step())
                                stmt.getText(0)
                            }
                        } finally {
                            conn.close()
                        }
                    }
                assertEquals("Round $round Fresh PRAGMA integrity_check", "ok", freshIntegrity)
                db.assertFtsIntegrityValid()
            } finally {
                db.close()
            }
        }
    }

    @Test
    fun repositoryBoundaries_nutritionRealBoundsWhitespaceDatesAndAtomicRollback() = runBlocking {
        val db = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        var clockMs = 1_700_000_000_000L
        val customFoodRepo = RoomCustomFoodRepository(db, nowEpochMs = { ++clockMs })
        val diaryRepo = RoomDiaryRepository(db, nowEpochMs = { ++clockMs })
        val goalRepo = RoomGoalRepository(db, nowEpochMs = { ++clockMs })
        val weightRepo = RoomWeightRepository(db, nowEpochMs = { ++clockMs })

        try {
            // Accepted boundary custom foods: 0.0 nutrition + 0.1 serving grams; and 1e9 nutrition + 1e9 serving grams
            val zeroFoodId = customFoodRepo.createCustomFood(
                name = "Water",
                brand = "",
                kcalPer100g = 0.0,
                proteinPer100g = 0.0,
                carbsPer100g = 0.0,
                fatPer100g = 0.0,
                portions = listOf(
                    FoodPortion(unitLabel = "drop", gramsPerUnit = 0.1, defaultQuantity = 1.0, sortOrder = 0),
                ),
            )
            val maxFoodId = customFoodRepo.createCustomFood(
                name = "Dense Energy",
                brand = "Max",
                kcalPer100g = 1_000_000_000.0,
                proteinPer100g = 1_000_000_000.0,
                carbsPer100g = 1_000_000_000.0,
                fatPer100g = 1_000_000_000.0,
                portions = listOf(
                    FoodPortion(unitLabel = "max", gramsPerUnit = 1_000_000_000.0, defaultQuantity = 1.0, sortOrder = 0),
                ),
            )
            assertTrue(zeroFoodId > 0L)
            assertTrue(maxFoodId > 0L)

            // Rejected nutrition values (> 1e9, < 0, NaN, +/-Infinity) across all 4 nutrition fields
            val badReals = listOf(
                -0.0001,
                1_000_000_000.001,
                Double.NaN,
                Double.POSITIVE_INFINITY,
                Double.NEGATIVE_INFINITY,
            )
            badReals.forEach { bad ->
                assertThrowsIAE("createCustomFood kcal=$bad") {
                    customFoodRepo.createCustomFood(
                        name = "Bad",
                        kcalPer100g = bad,
                        proteinPer100g = 0.0,
                        carbsPer100g = 0.0,
                        fatPer100g = 0.0,
                    )
                }
                assertThrowsIAE("createCustomFood protein=$bad") {
                    customFoodRepo.createCustomFood(
                        name = "Bad",
                        kcalPer100g = 10.0,
                        proteinPer100g = bad,
                        carbsPer100g = 0.0,
                        fatPer100g = 0.0,
                    )
                }
                assertThrowsIAE("createCustomFood fat=$bad") {
                    customFoodRepo.createCustomFood(
                        name = "Bad",
                        kcalPer100g = 10.0,
                        proteinPer100g = 0.0,
                        carbsPer100g = 0.0,
                        fatPer100g = bad,
                    )
                }
                assertThrowsIAE("updateCustomFood carbs=$bad") {
                    customFoodRepo.updateCustomFood(
                        id = zeroFoodId,
                        name = "Water",
                        kcalPer100g = 0.0,
                        proteinPer100g = 0.0,
                        carbsPer100g = bad,
                        fatPer100g = 0.0,
                    )
                }
                assertThrowsIAE("updateCustomFood fat=$bad") {
                    customFoodRepo.updateCustomFood(
                        id = zeroFoodId,
                        name = "Water",
                        kcalPer100g = 0.0,
                        proteinPer100g = 0.0,
                        carbsPer100g = 0.0,
                        fatPer100g = bad,
                    )
                }
            }

            // portion gramsPerUnit boundary: 0.09, 0.0, -1.0, >1e9, NaN, Infinity rejected
            listOf(0.09, 0.099999, 0.0, -1.0, 1_000_000_000.1, Double.NaN, Double.POSITIVE_INFINITY)
                .forEach { badServing ->
                    assertThrowsIAE("gramsPerUnit=$badServing") {
                        customFoodRepo.createCustomFood(
                            name = "Bad Serving",
                            kcalPer100g = 10.0,
                            proteinPer100g = 1.0,
                            carbsPer100g = 1.0,
                            fatPer100g = 0.0,
                            portions = listOf(
                                FoodPortion(
                                    unitLabel = "serving",
                                    gramsPerUnit = badServing,
                                    defaultQuantity = 1.0,
                                    sortOrder = 0,
                                ),
                            ),
                        )
                    }
                }

            // portion defaultQuantity <= 0 / non-finite / >1e9 rejected
            listOf(0.0, -1.0, 1_000_000_000.1, Double.NaN, Double.POSITIVE_INFINITY).forEach { badQty ->
                assertThrowsIAE("defaultQuantity=$badQty") {
                    customFoodRepo.createCustomFood(
                        name = "Bad Qty",
                        kcalPer100g = 10.0,
                        proteinPer100g = 1.0,
                        carbsPer100g = 1.0,
                        fatPer100g = 0.0,
                        portions = listOf(
                            FoodPortion(
                                unitLabel = "serving",
                                gramsPerUnit = 10.0,
                                defaultQuantity = badQty,
                                sortOrder = 0,
                            ),
                        ),
                    )
                }
            }

            // Negative & duplicate portion sortOrder rejected
            assertThrowsIAE("negative sortOrder") {
                customFoodRepo.createCustomFood(
                    name = "Bad Sort",
                    kcalPer100g = 10.0,
                    proteinPer100g = 1.0,
                    carbsPer100g = 1.0,
                    fatPer100g = 0.0,
                    portions = listOf(
                        FoodPortion(unitLabel = "serving", gramsPerUnit = 10.0, defaultQuantity = 1.0, sortOrder = -1),
                    ),
                )
            }
            assertThrowsIAE("duplicate sortOrder") {
                customFoodRepo.createCustomFood(
                    name = "Dup Sort",
                    kcalPer100g = 10.0,
                    proteinPer100g = 1.0,
                    carbsPer100g = 1.0,
                    fatPer100g = 0.0,
                    portions = listOf(
                        FoodPortion(unitLabel = "cup", gramsPerUnit = 100.0, defaultQuantity = 1.0, sortOrder = 0),
                        FoodPortion(unitLabel = "bowl", gramsPerUnit = 200.0, defaultQuantity = 1.0, sortOrder = 0),
                    ),
                )
            }

            // Whitespace-only & NUL-containing names/labels rejected, plus 'g', pure numeric/fraction & duplicate portion unit labels
            listOf("", " ", "\t\n\r ", "Bad\u0000Name").forEach { badName ->
                assertThrowsIAE("name='$badName'") {
                    customFoodRepo.createCustomFood(
                        name = badName,
                        kcalPer100g = 10.0,
                        proteinPer100g = 1.0,
                        carbsPer100g = 1.0,
                        fatPer100g = 0.0,
                    )
                }
                assertThrowsIAE("quickAdd foodName='$badName'") {
                    diaryRepo.logQuickAdd(
                        date = LocalDate.of(2026, 6, 1),
                        mealSlot = MealSlot.BREAKFAST,
                        foodName = badName,
                        kcal = 10.0,
                        proteinG = 1.0,
                        carbsG = 1.0,
                        fatG = 0.0,
                    )
                }
            }
            listOf("\t\n\r ", "g", "grams", "Bad\u0000Unit", "1", "1/2", "0.5", "2 / 3", "3 / 4").forEach { badUnit ->
                assertThrowsIAE("portion unitLabel='$badUnit'") {
                    customFoodRepo.createCustomFood(
                        name = "Valid",
                        kcalPer100g = 10.0,
                        proteinPer100g = 1.0,
                        carbsPer100g = 1.0,
                        fatPer100g = 0.0,
                        portions = listOf(
                            FoodPortion(unitLabel = badUnit, gramsPerUnit = 10.0, defaultQuantity = 1.0, sortOrder = 0),
                        ),
                    )
                }
            }
            assertThrowsIAE("duplicate portion units") {
                customFoodRepo.createCustomFood(
                    name = "Valid",
                    kcalPer100g = 10.0,
                    proteinPer100g = 1.0,
                    carbsPer100g = 1.0,
                    fatPer100g = 0.0,
                    portions = listOf(
                        FoodPortion(unitLabel = "slice", gramsPerUnit = 30.0, defaultQuantity = 1.0, sortOrder = 0),
                        FoodPortion(unitLabel = "slices", gramsPerUnit = 30.0, defaultQuantity = 2.0, sortOrder = 1),
                    ),
                )
            }
            assertThrowsIAE("NUL brand") {
                customFoodRepo.createCustomFood(
                    name = "Valid",
                    brand = "Brand\u0000X",
                    kcalPer100g = 10.0,
                    proteinPer100g = 1.0,
                    carbsPer100g = 1.0,
                    fatPer100g = 0.0,
                )
            }

            // Mismatched portion pairs rejected on quick-add and custom-food logging
            assertThrowsIAE("quickAdd qty without unit") {
                diaryRepo.logQuickAdd(
                    date = LocalDate.of(2026, 6, 1),
                    mealSlot = MealSlot.SNACKS,
                    foodName = "Valid",
                    kcal = 10.0,
                    proteinG = 1.0,
                    carbsG = 1.0,
                    fatG = 0.0,
                    portionQuantity = 2.0,
                    portionUnit = null,
                )
            }
            assertThrowsIAE("quickAdd unit without qty") {
                diaryRepo.logQuickAdd(
                    date = LocalDate.of(2026, 6, 1),
                    mealSlot = MealSlot.SNACKS,
                    foodName = "Valid",
                    kcal = 10.0,
                    proteinG = 1.0,
                    carbsG = 1.0,
                    fatG = 0.0,
                    portionQuantity = null,
                    portionUnit = "slice",
                )
            }
            assertThrowsIAE("custom qty without unit") {
                diaryRepo.logCustomFood(
                    date = LocalDate.of(2026, 6, 1),
                    mealSlot = MealSlot.LUNCH,
                    customFoodId = zeroFoodId,
                    grams = 100.0,
                    portionQuantity = 1.0,
                    portionUnit = null,
                )
            }
            assertThrowsIAE("custom unit without qty") {
                diaryRepo.logCustomFood(
                    date = LocalDate.of(2026, 6, 1),
                    mealSlot = MealSlot.LUNCH,
                    customFoodId = zeroFoodId,
                    grams = 100.0,
                    portionQuantity = null,
                    portionUnit = "drop",
                )
            }

            // Quick-Add MANUAL allows grams = 0.0; logCustomFood rejects grams <= 0.0 or > 1e9 or non-finite
            val quickId = diaryRepo.logQuickAdd(
                date = LocalDate.of(2024, 2, 29), // valid leap-year date
                mealSlot = MealSlot.BREAKFAST,
                foodName = "Black Coffee",
                kcal = 5.0,
                proteinG = 0.0,
                carbsG = 1.0,
                fatG = 0.0,
                grams = 0.0,
            )
            assertTrue(quickId > 0L)

            listOf(0.0, -1.0, 1_000_000_000.1, Double.NaN, Double.POSITIVE_INFINITY).forEach { badGrams ->
                assertThrowsIAE("logCustomFood grams=$badGrams") {
                    diaryRepo.logCustomFood(
                        date = LocalDate.of(2026, 6, 1),
                        mealSlot = MealSlot.LUNCH,
                        customFoodId = zeroFoodId,
                        grams = badGrams,
                    )
                }
            }

            // Scaling overflow: maxFoodId has 1e9 kcal/100g; logging 100.0g -> 1e9 (accepted),
            // logging 101.0g -> 1.01e9 > 1e9 (rejected cleanly with zero partial rows)
            val scaledOkId = diaryRepo.logCustomFood(
                date = LocalDate.of(2026, 6, 1),
                mealSlot = MealSlot.DINNER,
                customFoodId = maxFoodId,
                grams = 100.0,
            )
            assertTrue(scaledOkId > 0L)
            val beforeOverflowCount = db.querySingleLong("SELECT COUNT(*) FROM food_logs")
            assertThrowsIAE("scaled kcal > 1e9") {
                diaryRepo.logCustomFood(
                    date = LocalDate.of(2026, 6, 1),
                    mealSlot = MealSlot.DINNER,
                    customFoodId = maxFoodId,
                    grams = 101.0,
                )
            }
            assertEquals(beforeOverflowCount, db.querySingleLong("SELECT COUNT(*) FROM food_logs"))

            // Invalid LocalDate strings rejected across repositories
            listOf(
                "2026-02-29",
                "2026-13-01",
                "2026-6-1",
                "2026-06-01T00:00:00",
                "not-a-date",
                "",
                "2026-06-01\u0000",
            ).forEach { badDate ->
                assertThrowsIAE("observeLogsForDate('$badDate')") {
                    diaryRepo.observeLogsForDate(badDate)
                }
                assertThrowsIAE("observeDailySummary('$badDate')") {
                    diaryRepo.observeDailySummary(badDate)
                }
                assertThrowsIAE("getActiveGoal('$badDate')") {
                    goalRepo.getActiveGoal(badDate)
                }
                assertThrowsIAE("observeActiveGoal('$badDate')") {
                    goalRepo.observeActiveGoal(badDate)
                }
                assertThrowsIAE("getLatestWeightAsOf('$badDate')") {
                    weightRepo.getLatestWeightAsOf(badDate)
                }
                assertThrowsIAE("saveGoalPlan('$badDate')") {
                    goalRepo.saveGoalPlan(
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

            assertEquals(0L, db.countFoodLogProvenanceViolations())
            assertEquals(0L, db.countGoalSubtypeViolations())
        } finally {
            db.close()
        }
    }

    @Test
    fun calculateGoalPlanUseCase_extremeBoundaries_roundingCapsAndLowTdeeSafety() {
        val useCase = CalculateGoalPlanUseCase()

        // 1. TimeframePlanInput rounding boundary around 0.49 vs 0.50:
        // Male, age 20, weight 34.5 kg, height 160.0 cm, SEDENTARY (1.2):
        // BMR = 345 + 1000 - 100 + 5 = 1250.0 -> TDEE = 1500.0
        // If dailyDelta = 1499.5 -> tdee - dailyDelta = 0.5 -> roundToInt() == 1 (accepted with LowCalorieTarget warning)
        // If dailyDelta = 1499.6 -> tdee - dailyDelta = 0.4 -> roundToInt() == 0 (rejected!)
        val oneKcalResult = useCase(
            GoalCalculationInput.TimeframePlanInput(
                sex = Sex.MALE,
                ageYears = 20,
                weightKg = 34.5,
                heightCm = 160.0,
                activityLevel = ActivityLevel.SEDENTARY,
                goalDirection = GoalDirection.LOSE,
                targetWeightChangeKg = (1499.5 * 7.0) / 7700.0,
                timeframeWeeks = 1,
            ),
        )
        val oneKcalPlan = (oneKcalResult as GoalCalculationResult.Success).plan
        assertEquals(1, oneKcalPlan.kcalTarget)
        assertEquals(0, oneKcalPlan.proteinTargetG)
        assertEquals(0, oneKcalPlan.carbsTargetG)
        assertEquals(0, oneKcalPlan.fatTargetG)
        val lowWarning = oneKcalPlan.safetyWarnings.filterIsInstance<GoalSafetyWarning.LowCalorieTarget>().single()
        assertEquals(1, lowWarning.kcalTarget)
        assertEquals(1500, lowWarning.recommendedMinKcal)
        assertNull(lowWarning.suggestedTimeframeWeeks)

        val zeroKcalResult = useCase(
            GoalCalculationInput.TimeframePlanInput(
                sex = Sex.MALE,
                ageYears = 20,
                weightKg = 34.5,
                heightCm = 160.0,
                activityLevel = ActivityLevel.SEDENTARY,
                goalDirection = GoalDirection.LOSE,
                targetWeightChangeKg = (1499.6 * 7.0) / 7700.0,
                timeframeWeeks = 1,
            ),
        )
        assertEquals(
            GoalCalculationResult.Invalid(GoalValidationError.NonPositiveCalorieTarget(0)),
            zeroKcalResult,
        )

        // 2. Female with tdee < minSafeKcal (1200): suggestedTimeframeWeeks MUST be null
        val lowTdeeLose = (useCase(
            GoalCalculationInput.TimeframePlanInput(
                sex = Sex.FEMALE,
                ageYears = 80,
                weightKg = 40.0,
                heightCm = 150.0,
                activityLevel = ActivityLevel.SEDENTARY,
                goalDirection = GoalDirection.LOSE,
                targetWeightChangeKg = 1.0,
                timeframeWeeks = 10,
            ),
        ) as GoalCalculationResult.Success).plan
        assertEquals(822, lowTdeeLose.kcalTarget)
        assertTrue(lowTdeeLose.tdee!! < 1200.0)
        val femaleWarning = lowTdeeLose.safetyWarnings
            .filterIsInstance<GoalSafetyWarning.LowCalorieTarget>()
            .single()
        assertEquals(1200, femaleWarning.recommendedMinKcal)
        assertNull(femaleWarning.suggestedTimeframeWeeks)

        // 3. Protein 40% cap binding when weightKg = 700.0 and kcalTarget is moderate, plus carbsG >= 0
        val highWeightLowKcal = (useCase(
            GoalCalculationInput.TimeframePlanInput(
                sex = Sex.MALE,
                ageYears = 30,
                weightKg = 700.0,
                heightCm = 180.0,
                activityLevel = ActivityLevel.SEDENTARY,
                goalDirection = GoalDirection.LOSE,
                targetWeightChangeKg = 8.0,
                timeframeWeeks = 1,
            ),
        ) as GoalCalculationResult.Success).plan
        assertEquals(776, highWeightLowKcal.kcalTarget)
        assertEquals(77, highWeightLowKcal.proteinTargetG)
        assertEquals(23, highWeightLowKcal.fatTargetG)
        assertTrue(highWeightLowKcal.carbsTargetG >= 0)

        // 4. Extreme GAIN (targetWeightChangeKg = 1e9, timeframeWeeks = 1) never crashes or overflows to negative
        val extremeGain = (useCase(
            GoalCalculationInput.TimeframePlanInput(
                sex = Sex.MALE,
                ageYears = 30,
                weightKg = 80.0,
                heightCm = 180.0,
                activityLevel = ActivityLevel.ACTIVE,
                goalDirection = GoalDirection.GAIN,
                targetWeightChangeKg = 1_000_000_000.0,
                timeframeWeeks = 1,
            ),
        ) as GoalCalculationResult.Success).plan
        assertEquals(Int.MAX_VALUE, extremeGain.kcalTarget)
        assertTrue(extremeGain.proteinTargetG >= 0)
        assertTrue(extremeGain.carbsTargetG >= 0)
        assertTrue(extremeGain.fatTargetG >= 0)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun diaryViewModel_regression_dateSwitchAndLogUpdatesDoNotEmitTornUiState() = runBlocking {
        val testDispatcher = UnconfinedTestDispatcher()
        Dispatchers.setMain(testDispatcher)
        val db = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        var clockMs = 1_700_000_000_000L
        val diaryRepo = RoomDiaryRepository(db, nowEpochMs = { ++clockMs })
        val customFoodRepo = RoomCustomFoodRepository(db, nowEpochMs = { ++clockMs })
        val goalRepo = RoomGoalRepository(db, nowEpochMs = { ++clockMs })
        val today = LocalDate.of(2026, 8, 10)
        val viewModelStore = ViewModelStore()
        var createdViewModel: DiaryViewModel? = null

        try {
            val viewModel = DiaryViewModel(
                savedStateHandle = SavedStateHandle(mapOf(DiaryViewModel.SELECTED_DATE_KEY to "2026-08-08")),
                diaryRepository = diaryRepo,
                customFoodRepository = customFoodRepo,
                goalRepository = goalRepo,
                todayProvider = { today },
            )
            createdViewModel = viewModel
            viewModelStore.put("diary", viewModel)
            withTimeout(5.seconds) { viewModel.uiState.first { !it.isLoading } }

            // 1. Date transition must not emit new selectedDateIso paired with old summary.dateIso
            viewModel.goToToday()
            val afterNav = withTimeout(5.seconds) { viewModel.uiState.first { it.selectedDateIso == "2026-08-10" } }
            assertEquals(
                "Torn date transition state: selectedDateIso=${afterNav.selectedDateIso} vs summary.dateIso=${afterNav.summary.dateIso}",
                afterNav.selectedDateIso,
                afterNav.summary.dateIso,
            )

            // 2. Logging entries must not emit summary.entryCount ahead of mealSlotSections
            viewModel.logQuickAdd(
                mealSlot = MealSlot.BREAKFAST,
                foodName = "Espresso",
                kcal = 15.0,
                proteinG = 0.5,
                carbsG = 2.0,
                fatG = 0.5,
            )
            val afterFirst = withTimeout(5.seconds) { viewModel.uiState.first { it.summary.entryCount == 1 } }
            assertEquals(
                "Torn log state after 1st entry: summary.entryCount=1 vs sections=${afterFirst.mealSlotSections.sumOf { it.entries.size }}",
                1,
                afterFirst.mealSlotSections.sumOf { it.entries.size },
            )

            val foodId = customFoodRepo.createCustomFood(
                name = "Chicken Breast",
                kcalPer100g = 165.0,
                proteinPer100g = 31.0,
                carbsPer100g = 0.0,
                fatPer100g = 3.6,
            )
            viewModel.logCustomFood(customFoodId = foodId, mealSlot = MealSlot.LUNCH, grams = 200.0)
            val afterSecond = withTimeout(5.seconds) { viewModel.uiState.first { it.summary.entryCount == 2 } }
            assertEquals(
                "Torn log state after 2nd entry: summary.entryCount=2 vs sections=${afterSecond.mealSlotSections.sumOf { it.entries.size }}",
                2,
                afterSecond.mealSlotSections.sumOf { it.entries.size },
            )
            assertEquals(
                afterSecond.summary.totalKcal,
                afterSecond.mealSlotSections.sumOf { it.totalKcal },
                1e-9,
            )
        } finally {
            viewModelStore.clear()
            createdViewModel?.cancelAndJoinScope()
            db.close()
            Dispatchers.resetMain()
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
}
