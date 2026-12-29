package com.kcalio.app

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import androidx.room3.PooledConnection
import androidx.room3.useReaderConnection
import androidx.room3.useWriterConnection
import com.kcalio.app.data.local.Fts5QuerySanitizer
import com.kcalio.app.data.local.user.UserDatabase
import com.kcalio.app.data.local.user.UserDatabaseHolder
import com.kcalio.app.data.repository.RoomCustomFoodRepository
import com.kcalio.app.data.repository.RoomDiaryRepository
import com.kcalio.app.data.repository.RoomGoalRepository
import com.kcalio.app.data.repository.RoomWeightRepository
import com.kcalio.app.domain.model.ActivityLevel
import com.kcalio.app.domain.model.AiSource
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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.text.Normalizer
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicLong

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
                                        )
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
                                        )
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
                                        )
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
                                diaryRepo.observeLogsForDate(dateIso).first()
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

                // Verify zero integrity, FK, provenance, subtype, or FTS5 violations.
                // Note: PRAGMA integrity_check is run on writer + fresh connections (Room's query_only=1
                // pooled readers can report a false-positive FTS5 integrity error in SQLite 3.50.1
                // even while returning exact FTS5 query results).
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

            // Rejected nutrition values (> 1e9, < 0, NaN, +/-Infinity)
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

            // Whitespace-only & NUL-containing names/labels rejected, plus 'g' & duplicate portion unit labels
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
            listOf("\t\n\r ", "g", "grams", "Bad\u0000Unit").forEach { badUnit ->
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
                        )
                    )
                }
            }

            // Weight boundaries: 0.99 / 700.01 / NaN / Inf rejected; 1.0 / 700.0 accepted
            listOf(0.99, 700.01, 0.0, -5.0, Double.NaN, Double.POSITIVE_INFINITY).forEach { badWeight ->
                assertThrowsIAE("weightKg=$badWeight") {
                    weightRepo.upsertWeight(LocalDate.of(2026, 6, 1), badWeight)
                }
            }
            weightRepo.upsertWeight(LocalDate.of(2026, 6, 1), 1.0)
            assertEquals(1.0, weightRepo.getLatestWeightAsOf("2026-06-01")!!.weightKg, 1e-9)
            weightRepo.upsertWeight(LocalDate.of(2026, 6, 2), 700.0)
            assertEquals(700.0, weightRepo.getLatestWeightAsOf("2026-06-02")!!.weightKg, 1e-9)

            assertEquals(0L, db.countFoodLogProvenanceViolations())
            assertEquals(0L, db.countGoalSubtypeViolations())
        } finally {
            db.close()
        }
    }

    @Test
    fun weightRepository_reupsertingSoftDeletedRow_clearsDeletedAtAndRestoresVisibility() = runBlocking {
        val db = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        var clockMs = 1_700_000_000_000L
        val weightRepo = RoomWeightRepository(db, nowEpochMs = { ++clockMs })
        val date = LocalDate.of(2026, 6, 10)
        val dateIso = date.toString()

        try {
            weightRepo.upsertWeight(date, 75.5)
            assertEquals(75.5, weightRepo.getLatestWeightAsOf(dateIso)?.weightKg!!, 1e-9)

            val softDeletedRows = db.weightDao().softDelete(dateIso, 1_700_000_010_000L)
            assertEquals(1, softDeletedRows)
            assertNull(weightRepo.getLatestWeightAsOf(dateIso))
            assertNotNull(db.querySingleNullableLong("SELECT deleted_at FROM weight_logs WHERE date_iso = '$dateIso'"))

            // Re-upsert same date -> deleted_at must be cleared to NULL
            weightRepo.upsertWeight(date, 74.2)
            assertNull(db.querySingleNullableLong("SELECT deleted_at FROM weight_logs WHERE date_iso = '$dateIso'"))
            val resurrected = weightRepo.getLatestWeightAsOf(dateIso)
            assertNotNull(resurrected)
            assertEquals(74.2, resurrected!!.weightKg, 1e-9)
        } finally {
            db.close()
        }
    }

    @Test
    fun calculateGoalPlanUseCase_extremeBoundaries_zeroOneRoundingCapsAndLowTdeeSafety() {
        val useCase = CalculateGoalPlanUseCase()

        // 1. Manual mode kcalTarget == 0 / -50 rejected; == 1 accepted with zero warnings
        assertEquals(
            GoalCalculationResult.Invalid(GoalValidationError.NonPositiveCalorieTarget(0)),
            useCase(GoalCalculationInput.ManualGoalInput(kcalTarget = 0)),
        )
        assertEquals(
            GoalCalculationResult.Invalid(GoalValidationError.NonPositiveCalorieTarget(-50)),
            useCase(GoalCalculationInput.ManualGoalInput(kcalTarget = -50)),
        )
        val manualOne = (useCase(GoalCalculationInput.ManualGoalInput(kcalTarget = 1))
            as GoalCalculationResult.Success).plan
        assertEquals(1, manualOne.kcalTarget)
        assertTrue(manualOne.safetyWarnings.isEmpty())

        // 2. TimeframePlanInput rounding boundary around 0.49 vs 0.50:
        // Male, age 20, weight 34.5 kg, height 160.0 cm, SEDENTARY (1.2):
        // BMR = 345 + 1000 - 100 + 5 = 1250.0 -> TDEE = 1500.0
        // If dailyDelta = 1499.5 (change = 1499.5 * 7 / 7700 = 1.3631818181818182 kg in 1 week):
        //   tdee - dailyDelta = 0.5 -> roundToInt() == 1 (accepted with LowCalorieTarget warning)
        // If dailyDelta = 1499.6 (change = 1499.6 * 7 / 7700 = 1.3632727272727272 kg in 1 week):
        //   tdee - dailyDelta = 0.4 -> roundToInt() == 0 (rejected!)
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
            )
        )
        val oneKcalPlan = (oneKcalResult as GoalCalculationResult.Success).plan
        assertEquals(1, oneKcalPlan.kcalTarget)
        assertEquals(0, oneKcalPlan.proteinTargetG)
        assertEquals(0, oneKcalPlan.carbsTargetG)
        assertEquals(0, oneKcalPlan.fatTargetG)
        val lowWarning = oneKcalPlan.safetyWarnings.filterIsInstance<GoalSafetyWarning.LowCalorieTarget>().single()
        assertEquals(1, lowWarning.kcalTarget)
        assertEquals(1500, lowWarning.recommendedMinKcal)
        // tdee == 1500.0 == minSafeKcal -> suggestedTimeframeWeeks MUST be null (not DivByZero/Inf/negative!)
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
            )
        )
        assertEquals(
            GoalCalculationResult.Invalid(GoalValidationError.NonPositiveCalorieTarget(0)),
            zeroKcalResult,
        )

        // 3. Female with tdee < minSafeKcal (1200): suggestedTimeframeWeeks MUST be null
        // Female, age 80, weight 40.0 kg, height 150.0 cm, SEDENTARY:
        // BMR = 400 + 937.5 - 400 - 161 = 776.5 -> TDEE = 931.8 (< 1200)
        // Lose 1.0 kg in 10 weeks -> dailyDelta = 110 -> kcalTarget = 822 (> 0, < 1200)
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
            )
        ) as GoalCalculationResult.Success).plan
        assertEquals(822, lowTdeeLose.kcalTarget)
        assertTrue(lowTdeeLose.tdee!! < 1200.0)
        val femaleWarning = lowTdeeLose.safetyWarnings
            .filterIsInstance<GoalSafetyWarning.LowCalorieTarget>()
            .single()
        assertEquals(1200, femaleWarning.recommendedMinKcal)
        assertNull(femaleWarning.suggestedTimeframeWeeks)

        // 4. Protein 40% cap binding when weightKg = 700.0 and kcalTarget is moderate, plus carbsG >= 0
        // Male, age 30, weight 700.0 kg, height 180.0 cm, SEDENTARY:
        // BMR = 7000 + 1125 - 150 + 5 = 7980 -> TDEE = 9576.0
        // Lose 11.0 kg in 1 week -> dailyDelta = 12100 -> negative (rejected);
        // Lose 8.0 kg in 1 week -> dailyDelta = 8800 -> kcalTarget = 776
        // 1.8 * 700 = 1260g, but 40% cap = floor(776 * 0.40 / 4.0) = 77g!
        // fatG = round(776 * 0.27 / 9.0) = 23g; carbsG = round((776 - 308 - 207) / 4) = 65g >= 0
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
            )
        ) as GoalCalculationResult.Success).plan
        assertEquals(776, highWeightLowKcal.kcalTarget)
        assertEquals(77, highWeightLowKcal.proteinTargetG)
        assertEquals(23, highWeightLowKcal.fatTargetG)
        assertTrue(highWeightLowKcal.carbsTargetG >= 0)

        // 5. Extreme GAIN (targetWeightChangeKg = 1e9, timeframeWeeks = 1) never crashes or overflows to negative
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
            )
        ) as GoalCalculationResult.Success).plan
        assertEquals(Int.MAX_VALUE, extremeGain.kcalTarget)
        assertTrue(extremeGain.proteinTargetG >= 0)
        assertTrue(extremeGain.carbsTargetG >= 0)
        assertTrue(extremeGain.fatTargetG >= 0)
    }

    @Test
    fun fts5Probes_adversarialTokensBm25WeightingAndExplainQueryPlan() = runBlocking {
        val db = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        var clockMs = 1_700_000_000_000L
        val customFoodRepo = RoomCustomFoodRepository(db, nowEpochMs = { ++clockMs })

        try {
            // Verify sanitizer on requested adversarial tokens
            assertNull(Fts5QuerySanitizer.sanitize(""))
            assertNull(Fts5QuerySanitizer.sanitize("---"))
            assertNull(Fts5QuerySanitizer.sanitize("'"))
            assertNull(Fts5QuerySanitizer.sanitize("-"))
            assertEquals(
                "\"OR\"* \"AND\"* \"foo\"* \"bar\"*",
                Fts5QuerySanitizer.sanitize("(OR) AND * \"foo:bar\""),
            )
            val nfdCreme = Normalizer.normalize("Crème Brûlée", Normalizer.Form.NFD)
            assertEquals("\"Crème\"* \"Brûlée\"*", Fts5QuerySanitizer.sanitize(nfdCreme))

            // Seed foods to verify bm25(custom_foods_fts, 10.0, 1.0) prioritizes name over brand
            val brandOnlyId = customFoodRepo.createCustomFood(
                name = "Green Tea Powder",
                brand = "Matcha",
                kcalPer100g = 300.0,
                proteinPer100g = 20.0,
                carbsPer100g = 40.0,
                fatPer100g = 5.0,
            )
            val nameMatchId = customFoodRepo.createCustomFood(
                name = "Matcha Latte",
                brand = "Cafe",
                kcalPer100g = 60.0,
                proteinPer100g = 3.0,
                carbsPer100g = 8.0,
                fatPer100g = 2.0,
            )
            val operatorFoodId = customFoodRepo.createCustomFood(
                name = "OR AND foo bar Mix",
                brand = "Test",
                kcalPer100g = 150.0,
                proteinPer100g = 5.0,
                carbsPer100g = 25.0,
                fatPer100g = 3.0,
            )
            val cremeId = customFoodRepo.createCustomFood(
                name = "Crème Brûlée",
                brand = "Patisserie",
                kcalPer100g = 290.0,
                proteinPer100g = 4.0,
                carbsPer100g = 27.0,
                fatPer100g = 18.0,
            )

            // bm25 ordering: name weight 10.0 ranks nameMatchId strictly ahead of brandOnlyId
            val matchaResults = customFoodRepo.searchCustomFoods("Matcha").map { it.id }
            assertEquals(listOf(nameMatchId, brandOnlyId), matchaResults)

            // Adversarial tokens do not throw and return expected fallback/matches
            val allActiveIds = customFoodRepo.searchCustomFoods("").map { it.id }
            assertEquals(4, allActiveIds.size)
            assertEquals(allActiveIds, customFoodRepo.searchCustomFoods("---").map { it.id })
            assertEquals(allActiveIds, customFoodRepo.searchCustomFoods("'").map { it.id })
            assertEquals(allActiveIds, customFoodRepo.searchCustomFoods("-").map { it.id })
            assertTrue(customFoodRepo.searchCustomFoods("'; DROP TABLE custom_foods; --").isEmpty())
            assertEquals(4L, db.querySingleLong("SELECT COUNT(*) FROM custom_foods"))
            assertEquals(
                listOf(operatorFoodId),
                customFoodRepo.searchCustomFoods("(OR) AND * \"foo:bar\"").map { it.id },
            )
            assertEquals(listOf(cremeId), customFoodRepo.searchCustomFoods(nfdCreme).map { it.id })

            // Verify EXPLAIN QUERY PLAN for FTS5 CROSS JOIN + hot index queries (zero TEMP B-TREE)
            val ftsPlan = db.explainQueryPlan(
                """
                SELECT cf.* FROM custom_foods_fts
                CROSS JOIN custom_foods cf ON cf.id = custom_foods_fts.rowid
                WHERE custom_foods_fts MATCH '"Matcha"*'
                  AND cf.deleted_at IS NULL
                ORDER BY bm25(custom_foods_fts, 10.0, 1.0) ASC, cf.name COLLATE NOCASE ASC
                """.trimIndent()
            )
            assertTrue(
                "Expected FTS5 virtual table scan in plan: $ftsPlan",
                ftsPlan.any { it.contains("custom_foods_fts VIRTUAL TABLE INDEX") },
            )
            assertTrue(
                "Expected PK lookup on cf in plan: $ftsPlan",
                ftsPlan.any { it.contains("SEARCH cf USING INTEGER PRIMARY KEY") },
            )

            val browsePlan = db.explainQueryPlan(
                """
                SELECT * FROM custom_foods
                WHERE deleted_at IS NULL
                ORDER BY is_favorite DESC, name COLLATE NOCASE ASC
                """.trimIndent()
            )
            assertTrue(
                "Expected idx_custom_foods_active_favorite without temp B-tree: $browsePlan",
                browsePlan.any { it.contains("idx_custom_foods_active_favorite") } &&
                    browsePlan.none { it.contains("TEMP B-TREE") },
            )

            val logsPlan = db.explainQueryPlan(
                """
                SELECT * FROM food_logs
                WHERE deleted_at IS NULL AND date_iso = '2026-06-01'
                ORDER BY created_at ASC, id ASC
                """.trimIndent()
            )
            assertTrue(
                "Expected idx_food_logs_active_date without temp B-tree: $logsPlan",
                logsPlan.any { it.contains("idx_food_logs_active_date") } &&
                    logsPlan.none { it.contains("TEMP B-TREE") },
            )

            val weightPlan = db.explainQueryPlan(
                """
                SELECT date_iso, weight_kg FROM weight_logs
                WHERE deleted_at IS NULL AND date_iso <= '2026-06-01'
                ORDER BY date_iso DESC LIMIT 1
                """.trimIndent()
            )
            assertTrue(
                "Expected covering idx_weight_logs_active_date without temp B-tree: $weightPlan",
                weightPlan.any { it.contains("COVERING INDEX idx_weight_logs_active_date") } &&
                    weightPlan.none { it.contains("TEMP B-TREE") },
            )

            val aiUsagePlan = db.explainQueryPlan(
                """
                SELECT COUNT(*) FROM ai_usage_logs
                WHERE engine = 'CLOUD_BYOK' AND timestamp_epoch_ms >= 0 AND success = 1
                """.trimIndent()
            )
            assertTrue(
                "Expected covering idx_ai_usage_engine_time: $aiUsagePlan",
                aiUsagePlan.any { it.contains("COVERING INDEX idx_ai_usage_engine_time") },
            )
        } finally {
            db.close()
        }
    }

    @Test
    fun snapshotImmunity_multipleLogsSameCustomFood_editSoftDeleteHardDeleteAndRecreateSameName() = runBlocking {
        val db = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        var clockMs = 1_700_000_000_000L
        val customFoodRepo = RoomCustomFoodRepository(db, nowEpochMs = { ++clockMs })
        val diaryRepo = RoomDiaryRepository(db, nowEpochMs = { ++clockMs })
        val day1 = LocalDate.of(2026, 7, 1)
        val day2 = LocalDate.of(2026, 7, 2)

        try {
            val originalId = customFoodRepo.createCustomFood(
                name = "House Granola",
                brand = "Kcalio Kitchen",
                kcalPer100g = 420.0,
                proteinPer100g = 12.0,
                carbsPer100g = 60.0,
                fatPer100g = 14.0,
                portions = listOf(
                    FoodPortion(unitLabel = "cup", gramsPerUnit = 100.0, defaultQuantity = 1.0, sortOrder = 0),
                ),
            )

            val log1Id = diaryRepo.logCustomFood(
                day1,
                MealSlot.BREAKFAST,
                originalId,
                50.0,
                "Morning bowl",
                portionQuantity = 0.5,
                portionUnit = "cup",
            )
            val log2Id = diaryRepo.logCustomFood(
                day2,
                MealSlot.SNACKS,
                originalId,
                125.0,
                "Afternoon crunch",
                portionQuantity = 1.25,
                portionUnit = "cups",
            )

            suspend fun assertBothSnapshots(expectedLinkId: Long?) {
                val day1Entry = diaryRepo.observeLogsForDate(day1.toString()).first().single()
                assertEquals(log1Id, day1Entry.id)
                assertEquals("House Granola", day1Entry.foodName)
                assertEquals(50.0, day1Entry.grams, 1e-9)
                assertEquals(210.0, day1Entry.kcal, 1e-9)
                assertEquals(6.0, day1Entry.proteinG, 1e-9)
                assertEquals(30.0, day1Entry.carbsG, 1e-9)
                assertEquals(7.0, day1Entry.fatG, 1e-9)
                assertEquals(0.5, day1Entry.portionQuantity!!, 1e-9)
                assertEquals("cup", day1Entry.portionUnit)
                assertEquals(AiSource.MANUAL, day1Entry.aiSource)
                assertEquals(expectedLinkId, day1Entry.customFoodId)

                val day2Entry = diaryRepo.observeLogsForDate(day2.toString()).first().single()
                assertEquals(log2Id, day2Entry.id)
                assertEquals("House Granola", day2Entry.foodName)
                assertEquals(125.0, day2Entry.grams, 1e-9)
                assertEquals(525.0, day2Entry.kcal, 1e-9)
                assertEquals(15.0, day2Entry.proteinG, 1e-9)
                assertEquals(75.0, day2Entry.carbsG, 1e-9)
                assertEquals(17.5, day2Entry.fatG, 1e-9)
                assertEquals(1.25, day2Entry.portionQuantity!!, 1e-9)
                assertEquals("cup", day2Entry.portionUnit)
                assertEquals(AiSource.MANUAL, day2Entry.aiSource)
                assertEquals(expectedLinkId, day2Entry.customFoodId)
            }

            assertBothSnapshots(expectedLinkId = originalId)

            // Edit (including replacing portions) -> both logs & portion snapshots unchanged
            customFoodRepo.updateCustomFood(
                id = originalId,
                name = "Completely Different Food",
                brand = "Other",
                kcalPer100g = 900.0,
                proteinPer100g = 0.0,
                carbsPer100g = 0.0,
                fatPer100g = 100.0,
                portions = listOf(
                    FoodPortion(unitLabel = "bar", gramsPerUnit = 40.0, defaultQuantity = 1.0, sortOrder = 0),
                ),
            )
            assertBothSnapshots(expectedLinkId = originalId)

            // Soft-delete -> both logs unchanged, link intact
            customFoodRepo.softDeleteCustomFood(originalId)
            assertBothSnapshots(expectedLinkId = originalId)

            // Hard-delete -> both logs unchanged, link cascades cleanly
            customFoodRepo.hardDeleteCustomFood(originalId)
            assertBothSnapshots(expectedLinkId = null)
            assertEquals(0L, db.querySingleLong("SELECT COUNT(*) FROM food_log_custom_sources"))

            // Re-create a new CustomFood with the exact same name -> distinct ID, no retroactive mutation
            val recreatedId = customFoodRepo.createCustomFood(
                name = "House Granola",
                brand = "New Recipe",
                kcalPer100g = 500.0,
                proteinPer100g = 15.0,
                carbsPer100g = 55.0,
                fatPer100g = 24.0,
            )
            assertNotEquals(originalId, recreatedId)
            assertBothSnapshots(expectedLinkId = null)
            assertEquals(0L, db.countForeignKeyViolations())
            assertEquals(0L, db.countFoodLogProvenanceViolations())
        } finally {
            db.close()
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun diaryViewModel_savedStateHandleNavigationLoggingAndAggregation() = runBlocking {
        val testDispatcher = UnconfinedTestDispatcher()
        Dispatchers.setMain(testDispatcher)
        val db = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        var clockMs = 1_700_000_000_000L
        val diaryRepo = RoomDiaryRepository(db, nowEpochMs = { ++clockMs })
        val customFoodRepo = RoomCustomFoodRepository(db, nowEpochMs = { ++clockMs })
        val goalRepo = RoomGoalRepository(db, nowEpochMs = { ++clockMs })
        val today = LocalDate.of(2026, 8, 10)
        val restoredDate = LocalDate.of(2026, 8, 8)

        val viewModelStore = ViewModelStore()
        var createdViewModel: DiaryViewModel? = null
        try {
            goalRepo.saveGoalPlan(
                GoalPlan(
                    effectiveDateIso = "2026-08-01",
                    goalMode = GoalMode.MANUAL,
                    goalDirection = GoalDirection.MAINTAIN,
                    kcalTarget = 2000,
                    proteinTargetG = 150,
                    carbsTargetG = 200,
                    fatTargetG = 67,
                )
            )
            goalRepo.saveGoalPlan(
                GoalPlan(
                    effectiveDateIso = "2026-08-10",
                    goalMode = GoalMode.MANUAL,
                    goalDirection = GoalDirection.LOSE,
                    kcalTarget = 1750,
                    proteinTargetG = 160,
                    carbsTargetG = 150,
                    fatTargetG = 58,
                )
            )

            // SavedStateHandle with pre-existing date simulates process-death restoration
            val savedStateHandle = SavedStateHandle(
                mapOf(DiaryViewModel.SELECTED_DATE_KEY to restoredDate.toString())
            )
            val viewModel = DiaryViewModel(
                savedStateHandle = savedStateHandle,
                diaryRepository = diaryRepo,
                customFoodRepository = customFoodRepo,
                goalRepository = goalRepo,
                todayProvider = { today },
            )
            createdViewModel = viewModel
            viewModelStore.put("diary", viewModel)

            // Restored date is preserved rather than overwritten by todayProvider()
            val initialRestoredState = viewModel.uiState.first {
                !it.isLoading && it.selectedDate == restoredDate && it.summary.dateIso == restoredDate.toString()
            }
            assertEquals("2026-08-08", initialRestoredState.selectedDateIso)
            assertFalse(initialRestoredState.isToday)
            assertEquals(2000, initialRestoredState.activeGoal?.kcalTarget)

            // Navigate to today -> activeGoal switches to 2026-08-10 goal (1750 kcal)
            viewModel.goToToday()
            val todayState = viewModel.uiState.first {
                it.selectedDate == today && it.summary.dateIso == today.toString() && it.activeGoal?.kcalTarget == 1750
            }
            assertTrue(todayState.isToday)
            assertEquals("2026-08-10", savedStateHandle.get<String>(DiaryViewModel.SELECTED_DATE_KEY))

            // Quick-Add logging + Custom Food creation + logging + aggregation
            viewModel.logQuickAdd(
                mealSlot = MealSlot.BREAKFAST,
                foodName = "  Espresso  ",
                kcal = 15.0,
                proteinG = 0.5,
                carbsG = 2.0,
                fatG = 0.5,
                grams = 0.0,
            )
            viewModel.createCustomFood(
                name = "Chicken Breast",
                brand = "Farm",
                kcalPer100g = 165.0,
                proteinPer100g = 31.0,
                carbsPer100g = 0.0,
                fatPer100g = 3.6,
            )
            val stateWithCustomFood = viewModel.uiState.first { it.customFoods.isNotEmpty() }
            val foodId = stateWithCustomFood.customFoods.single().id

            viewModel.logCustomFood(
                customFoodId = foodId,
                mealSlot = MealSlot.LUNCH,
                grams = 200.0,
            )

            val aggregatedState = viewModel.uiState.first {
                it.summary.entryCount == 2 && it.mealSlotSections.sumOf { s -> s.entries.size } == 2
            }
            assertEquals(345.0, aggregatedState.summary.totalKcal, 1e-9)
            assertEquals(62.5, aggregatedState.summary.totalProteinG, 1e-9)
            assertEquals(2.0, aggregatedState.summary.totalCarbsG, 1e-9)
            assertEquals(7.7, aggregatedState.summary.totalFatG, 1e-9)

            val breakfastSection = aggregatedState.mealSlotSections.first { it.mealSlot == MealSlot.BREAKFAST }
            val lunchSection = aggregatedState.mealSlotSections.first { it.mealSlot == MealSlot.LUNCH }
            assertEquals(15.0, breakfastSection.totalKcal, 1e-9)
            assertEquals(330.0, lunchSection.totalKcal, 1e-9)

            // Soft-delete + Undo
            val lunchLogId = lunchSection.entries.single().id
            viewModel.softDeleteFoodLog(lunchLogId)
            val afterDelete = viewModel.uiState.first {
                it.summary.entryCount == 1 && it.mealSlotSections.sumOf { s -> s.entries.size } == 1
            }
            assertEquals(15.0, afterDelete.summary.totalKcal, 1e-9)
            assertEquals(lunchLogId, afterDelete.snackbarEvent?.undoLogId)

            viewModel.undoSoftDeleteFoodLog(lunchLogId)
            val afterUndo = viewModel.uiState.first {
                it.summary.entryCount == 2 && it.mealSlotSections.sumOf { s -> s.entries.size } == 2
            }
            assertEquals(345.0, afterUndo.summary.totalKcal, 1e-9)

            // Navigate previous/next day
            viewModel.previousDay()
            assertEquals("2026-08-09", viewModel.uiState.first { it.selectedDateIso == "2026-08-09" }.selectedDateIso)
            viewModel.nextDay()
            assertEquals("2026-08-10", viewModel.uiState.first { it.selectedDateIso == "2026-08-10" }.selectedDateIso)

            // Invalid input surfaces snackbar error without throwing
            viewModel.logQuickAdd(
                mealSlot = MealSlot.DINNER,
                foodName = "   ",
                kcal = 100.0,
                proteinG = 0.0,
                carbsG = 0.0,
                fatG = 0.0,
            )
            val errorSnackbar = viewModel.uiState.first {
                it.snackbarEvent != null && it.snackbarEvent.message.contains("blank", ignoreCase = true)
            }.snackbarEvent
            assertNotNull(errorSnackbar)
        } finally {
            viewModelStore.clear()
            createdViewModel?.cancelAndJoinScope()
            Dispatchers.resetMain()
            db.close()
        }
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
            viewModel.uiState.first { !it.isLoading }

            // 1. Date transition must not emit new selectedDateIso paired with old summary.dateIso
            viewModel.goToToday()
            val afterNav = viewModel.uiState.first { it.selectedDateIso == "2026-08-10" }
            assertEquals(
                "Torn date transition state: selectedDateIso=${afterNav.selectedDateIso} vs summary.dateIso=${afterNav.summary.dateIso}",
                afterNav.selectedDateIso,
                afterNav.summary.dateIso,
            )

            // Wait for dateDataFlow to catch up to 2026-08-10
            viewModel.uiState.first { it.summary.dateIso == "2026-08-10" }

            // 2. Logging entries must not emit summary.entryCount ahead of mealSlotSections
            viewModel.logQuickAdd(
                mealSlot = MealSlot.BREAKFAST,
                foodName = "Espresso",
                kcal = 15.0,
                proteinG = 0.5,
                carbsG = 2.0,
                fatG = 0.5,
            )
            val afterFirst = viewModel.uiState.first { it.summary.entryCount == 1 }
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
            val afterSecond = viewModel.uiState.first { it.summary.entryCount == 2 }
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
            Dispatchers.resetMain()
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

    private suspend fun UserDatabase.assertFtsIntegrityValid() {
        useWriterConnection { conn ->
            conn.usePrepared("INSERT INTO custom_foods_fts(custom_foods_fts, rank) VALUES('integrity-check', 1)") { stmt ->
                stmt.step()
            }
        }
    }

    private suspend fun UserDatabase.explainQueryPlan(sql: String): List<String> {
        return useReaderConnection { conn ->
            conn.usePrepared("EXPLAIN QUERY PLAN $sql") { stmt ->
                buildList {
                    while (stmt.step()) {
                        add(stmt.getText(3))
                    }
                }
            }
        }
    }

    private suspend fun UserDatabase.countForeignKeyViolations(): Long {
        return useReaderConnection { conn ->
            conn.usePrepared("PRAGMA foreign_key_check;") { stmt ->
                var count = 0L
                while (stmt.step()) count++
                count
            }
        }
    }

    private suspend fun UserDatabase.countFoodLogProvenanceViolations(): Long {
        val sql = """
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
                    )
                ) IS NOT 1
            )
        """.trimIndent()
        return querySingleLong(sql)
    }

    private suspend fun UserDatabase.countGoalSubtypeViolations(): Long {
        val sql = """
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
        return querySingleLong(sql)
    }

    private suspend fun UserDatabase.querySingleLong(sql: String): Long {
        return useReaderConnection { it.singleLong(sql) }
    }

    private suspend fun UserDatabase.querySingleNullableLong(sql: String): Long? {
        return useReaderConnection { conn ->
            conn.usePrepared(sql) { stmt ->
                assertTrue("Expected row for SQL: $sql", stmt.step())
                if (stmt.isNull(0)) null else stmt.getLong(0)
            }
        }
    }

    private suspend fun UserDatabase.querySingleText(sql: String): String {
        return useReaderConnection { it.singleText(sql) }
    }

    private suspend fun PooledConnection.singleLong(sql: String): Long {
        return usePrepared(sql) { stmt ->
            assertTrue("Expected row for SQL: $sql", stmt.step())
            stmt.getLong(0)
        }
    }

    private suspend fun PooledConnection.singleText(sql: String): String {
        return usePrepared(sql) { stmt ->
            assertTrue("Expected row for SQL: $sql", stmt.step())
            stmt.getText(0)
        }
    }
}
