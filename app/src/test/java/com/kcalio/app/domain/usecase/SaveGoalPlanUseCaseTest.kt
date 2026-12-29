package com.kcalio.app.domain.usecase

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.room3.useReaderConnection
import com.kcalio.app.data.local.preferences.UserPreferencesStore
import com.kcalio.app.data.local.user.UserDatabase
import com.kcalio.app.data.local.user.UserDatabaseHolder
import com.kcalio.app.data.repository.RoomGoalRepository
import com.kcalio.app.data.repository.RoomWeightRepository
import com.kcalio.app.data.repository.WeightRepository
import com.kcalio.app.domain.model.ActivityLevel
import com.kcalio.app.domain.model.GoalCalculationInput
import com.kcalio.app.domain.model.GoalCalculationResult
import com.kcalio.app.domain.model.GoalDirection
import com.kcalio.app.domain.model.GoalMode
import com.kcalio.app.domain.model.GoalValidationError
import com.kcalio.app.domain.model.MacroSplit
import com.kcalio.app.domain.model.Sex
import com.kcalio.app.domain.model.UserProfilePreferences
import com.kcalio.app.domain.model.WeightLogEntry
import com.kcalio.app.domain.model.WeightRollingAverage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.time.LocalDate

class SaveGoalPlanUseCaseTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun timeframePlan_persistsGoalTimeframeSubtypeWeightLogAndUserPreferences() = runBlocking {
        val db = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        val dataStoreScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val prefsFile = File(tempFolder.newFolder(), "kcalio_test.preferences_pb")
        val prefsStore = UserPreferencesStore(
            PreferenceDataStoreFactory.create(
                scope = dataStoreScope,
                produceFile = { prefsFile },
            )
        )
        var clockMs = 1_700_000_000_000L
        val goalRepo = RoomGoalRepository(db, nowEpochMs = { ++clockMs })
        val weightRepo = RoomWeightRepository(db, nowEpochMs = { ++clockMs })
        val saveUseCase = SaveGoalPlanUseCase(
            calculateGoalPlanUseCase = CalculateGoalPlanUseCase(),
            goalRepository = goalRepo,
            weightRepository = weightRepo,
            userPreferencesStore = prefsStore,
        )

        try {
            val effectiveDate = LocalDate.of(2026, 8, 1)
            val result = saveUseCase(
                GoalCalculationInput.TimeframePlanInput(
                    sex = Sex.FEMALE,
                    ageYears = 28,
                    weightKg = 62.5,
                    heightCm = 165.0,
                    activityLevel = ActivityLevel.MODERATE,
                    goalDirection = GoalDirection.LOSE,
                    targetWeightChangeKg = 4.0,
                    timeframeWeeks = 10,
                    effectiveDate = effectiveDate,
                )
            )
            assertTrue(result is GoalCalculationResult.Success)
            val expectedPlan = (result as GoalCalculationResult.Success).plan

            // Verify daily_goals + daily_goal_timeframe_plans persisted
            val activeGoal = goalRepo.getActiveGoal("2026-08-01")
            assertNotNull(activeGoal)
            assertEquals(GoalMode.TIMEFRAME_PLAN, activeGoal!!.goalMode)
            assertEquals(GoalDirection.LOSE, activeGoal.goalDirection)
            assertEquals(expectedPlan.kcalTarget, activeGoal.kcalTarget)
            assertEquals(expectedPlan.proteinTargetG, activeGoal.proteinTargetG)
            assertEquals(expectedPlan.carbsTargetG, activeGoal.carbsTargetG)
            assertEquals(expectedPlan.fatTargetG, activeGoal.fatTargetG)
            assertEquals(4.0, activeGoal.targetWeightChangeKg!!, 1e-9)
            assertEquals(10, activeGoal.timeframeWeeks)

            // Verify weight_logs upserted for effectiveDate
            val weightLog = weightRepo.getLatestWeightAsOf("2026-08-01")
            assertNotNull(weightLog)
            assertEquals("2026-08-01", weightLog!!.dateIso)
            assertEquals(62.5, weightLog.weightKg, 1e-9)

            // Verify UserPreferencesStore persisted profile attributes
            assertEquals(
                UserProfilePreferences(
                    sex = Sex.FEMALE,
                    ageYears = 28,
                    heightCm = 165.0,
                    activityLevel = ActivityLevel.MODERATE,
                ),
                prefsStore.getProfilePreferences(),
            )
        } finally {
            dataStoreScope.coroutineContext.job.cancelAndJoin()
            db.close()
        }
    }

    @Test
    fun manualMode_savesGoalCleansUpPriorTimeframeSubtypeAndLeavesWeightAndProfileUntouched() = runBlocking {
        val db = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        val dataStoreScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val prefsFile = File(tempFolder.newFolder(), "kcalio_manual_test.preferences_pb")
        val prefsStore = UserPreferencesStore(
            PreferenceDataStoreFactory.create(
                scope = dataStoreScope,
                produceFile = { prefsFile },
            )
        )
        var clockMs = 1_700_000_000_000L
        val goalRepo = RoomGoalRepository(db, nowEpochMs = { ++clockMs })
        val weightRepo = RoomWeightRepository(db, nowEpochMs = { ++clockMs })
        val saveUseCase = SaveGoalPlanUseCase(
            calculateGoalPlanUseCase = CalculateGoalPlanUseCase(),
            goalRepository = goalRepo,
            weightRepository = weightRepo,
            userPreferencesStore = prefsStore,
        )

        try {
            val date = LocalDate.of(2026, 8, 5)
            // Seed an initial timeframe plan on 2026-08-05 so we also verify subtype cleanup on overwrite
            saveUseCase(
                GoalCalculationInput.TimeframePlanInput(
                    sex = Sex.MALE,
                    ageYears = 32,
                    weightKg = 82.0,
                    heightCm = 182.0,
                    activityLevel = ActivityLevel.LIGHT,
                    goalDirection = GoalDirection.LOSE,
                    targetWeightChangeKg = 5.0,
                    timeframeWeeks = 10,
                    effectiveDate = date,
                )
            )
            // Record a distinct weight on a later date to ensure manual mode doesn't overwrite weight
            val manualDate = LocalDate.of(2026, 8, 6)
            val manualOnSameDate = saveUseCase(
                GoalCalculationInput.ManualGoalInput(
                    kcalTarget = 1850,
                    goalDirection = GoalDirection.MAINTAIN,
                    macroSplit = MacroSplit(proteinG = 140, carbsG = 190, fatG = 58),
                    effectiveDate = date,
                )
            )
            assertTrue(manualOnSameDate is GoalCalculationResult.Success)
            val savedSameDate = goalRepo.getActiveGoal("2026-08-05")!!
            assertEquals(GoalMode.MANUAL, savedSameDate.goalMode)
            assertEquals(1850, savedSameDate.kcalTarget)
            assertNull(savedSameDate.targetWeightChangeKg)
            assertNull(savedSameDate.timeframeWeeks)
            assertEquals(0L, db.countTimeframeRows("2026-08-05"))

            // Manual save on a fresh date does not create weight_logs or overwrite profile prefs
            val manualFresh = saveUseCase(
                GoalCalculationInput.ManualGoalInput(
                    kcalTarget = 2100,
                    effectiveDate = manualDate,
                )
            )
            assertTrue(manualFresh is GoalCalculationResult.Success)
            assertEquals("2026-08-05", weightRepo.getLatestWeightAsOf("2026-08-06")?.dateIso)
            assertEquals(
                UserProfilePreferences(
                    sex = Sex.MALE,
                    ageYears = 32,
                    heightCm = 182.0,
                    activityLevel = ActivityLevel.LIGHT,
                ),
                prefsStore.getProfilePreferences(),
            )
        } finally {
            dataStoreScope.coroutineContext.job.cancelAndJoin()
            db.close()
        }
    }

    @Test
    fun invalidInput_makesNoDatabaseOrPreferenceWrites() = runBlocking {
        val db = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        val dataStoreScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val prefsFile = File(tempFolder.newFolder(), "kcalio_invalid_test.preferences_pb")
        val prefsStore = UserPreferencesStore(
            PreferenceDataStoreFactory.create(
                scope = dataStoreScope,
                produceFile = { prefsFile },
            )
        )
        var clockMs = 1_700_000_000_000L
        val goalRepo = RoomGoalRepository(db, nowEpochMs = { ++clockMs })
        val weightRepo = RoomWeightRepository(db, nowEpochMs = { ++clockMs })
        val saveUseCase = SaveGoalPlanUseCase(
            calculateGoalPlanUseCase = CalculateGoalPlanUseCase(),
            goalRepository = goalRepo,
            weightRepository = weightRepo,
            userPreferencesStore = prefsStore,
        )

        try {
            val result = saveUseCase(
                GoalCalculationInput.TimeframePlanInput(
                    sex = Sex.FEMALE,
                    ageYears = 30,
                    weightKg = 55.0,
                    heightCm = 160.0,
                    activityLevel = ActivityLevel.SEDENTARY,
                    goalDirection = GoalDirection.LOSE,
                    targetWeightChangeKg = 10.0,
                    timeframeWeeks = 2,
                    effectiveDate = LocalDate.of(2026, 9, 1),
                )
            )
            assertTrue(
                result is GoalCalculationResult.Invalid &&
                    result.error is GoalValidationError.NonPositiveCalorieTarget
            )
            assertNull(goalRepo.getActiveGoal("2026-09-01"))
            assertNull(weightRepo.getLatestWeightAsOf("2026-09-01"))
            assertEquals(UserProfilePreferences(), prefsStore.getProfilePreferences())
        } finally {
            dataStoreScope.coroutineContext.job.cancelAndJoin()
            db.close()
        }
    }

    @Test
    fun timeframePlanLoseOverwrittenByTimeframeMaintain_cleansUpSubtypeRow() = runBlocking {
        val db = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        val dataStoreScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val prefsFile = File(tempFolder.newFolder(), "kcalio_maintain_overwrite.preferences_pb")
        val prefsStore = UserPreferencesStore(
            PreferenceDataStoreFactory.create(
                scope = dataStoreScope,
                produceFile = { prefsFile },
            )
        )
        var clockMs = 1_700_000_000_000L
        val goalRepo = RoomGoalRepository(db, nowEpochMs = { ++clockMs })
        val weightRepo = RoomWeightRepository(db, nowEpochMs = { ++clockMs })
        val saveUseCase = SaveGoalPlanUseCase(
            calculateGoalPlanUseCase = CalculateGoalPlanUseCase(),
            goalRepository = goalRepo,
            weightRepository = weightRepo,
            userPreferencesStore = prefsStore,
        )

        try {
            val date = LocalDate.of(2026, 8, 10)
            val loseResult = saveUseCase(
                GoalCalculationInput.TimeframePlanInput(
                    sex = Sex.FEMALE,
                    ageYears = 29,
                    weightKg = 64.0,
                    heightCm = 166.0,
                    activityLevel = ActivityLevel.LIGHT,
                    goalDirection = GoalDirection.LOSE,
                    targetWeightChangeKg = 4.0,
                    timeframeWeeks = 8,
                    effectiveDate = date,
                )
            )
            assertTrue(loseResult is GoalCalculationResult.Success)
            assertEquals(1L, db.countTimeframeRows("2026-08-10"))

            val maintainResult = saveUseCase(
                GoalCalculationInput.TimeframePlanInput(
                    sex = Sex.FEMALE,
                    ageYears = 29,
                    weightKg = 63.0,
                    heightCm = 166.0,
                    activityLevel = ActivityLevel.MODERATE,
                    goalDirection = GoalDirection.MAINTAIN,
                    targetWeightChangeKg = null,
                    timeframeWeeks = null,
                    effectiveDate = date,
                )
            )
            assertTrue(maintainResult is GoalCalculationResult.Success)
            val expectedMaintain = (maintainResult as GoalCalculationResult.Success).plan

            val savedGoal = goalRepo.getActiveGoal("2026-08-10")!!
            assertEquals(GoalMode.TIMEFRAME_PLAN, savedGoal.goalMode)
            assertEquals(GoalDirection.MAINTAIN, savedGoal.goalDirection)
            assertEquals(expectedMaintain.kcalTarget, savedGoal.kcalTarget)
            assertNull(savedGoal.targetWeightChangeKg)
            assertNull(savedGoal.timeframeWeeks)
            assertEquals(0L, db.countTimeframeRows("2026-08-10"))
            assertEquals(63.0, weightRepo.getLatestWeightAsOf("2026-08-10")!!.weightKg, 1e-9)
            assertEquals(ActivityLevel.MODERATE, prefsStore.getProfilePreferences().activityLevel)
        } finally {
            dataStoreScope.coroutineContext.job.cancelAndJoin()
            db.close()
        }
    }

    @Test
    fun timeframePlan_whenPrefsWriteFails_rollsBackRoomWritesCleanly() = runBlocking {
        val db = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        val expectedException = IOException("forced prefs write failure")
        val failingPrefsStore = UserPreferencesStore(
            object : DataStore<Preferences> {
                override val data: Flow<Preferences> = flowOf(emptyPreferences())
                override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
                    throw expectedException
                }
            }
        )
        var clockMs = 1_700_000_000_000L
        val goalRepo = RoomGoalRepository(db, nowEpochMs = { ++clockMs })
        val weightRepo = RoomWeightRepository(db, nowEpochMs = { ++clockMs })
        val saveUseCase = SaveGoalPlanUseCase(
            calculateGoalPlanUseCase = CalculateGoalPlanUseCase(),
            goalRepository = goalRepo,
            weightRepository = weightRepo,
            userPreferencesStore = failingPrefsStore,
        )

        try {
            val date = LocalDate.of(2026, 9, 5)
            try {
                saveUseCase(
                    GoalCalculationInput.TimeframePlanInput(
                        sex = Sex.MALE,
                        ageYears = 31,
                        weightKg = 78.0,
                        heightCm = 178.0,
                        activityLevel = ActivityLevel.MODERATE,
                        goalDirection = GoalDirection.LOSE,
                        targetWeightChangeKg = 4.0,
                        timeframeWeeks = 8,
                        effectiveDate = date,
                    )
                )
                fail("Expected IOException from userPreferencesStore.updateProfilePreferences")
            } catch (e: IOException) {
                assertEquals(expectedException.message, e.message)
                assertTrue(e === expectedException || e.cause === expectedException)
            }

            // Room writes must roll back cleanly so no partial goal, timeframe subtype, or weight remains
            assertNull(goalRepo.getActiveGoal("2026-09-05"))
            assertEquals(0L, db.countTimeframeRows("2026-09-05"))
            assertNull(weightRepo.getLatestWeightAsOf("2026-09-05"))
        } finally {
            db.close()
        }
    }

    @Test
    fun timeframePlan_whenWeightWriteFails_rollsBackGoalAndLeavesProfilePrefsUntouched() = runBlocking {
        val db = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        val dataStoreScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val prefsFile = File(tempFolder.newFolder(), "kcalio_weight_fail.preferences_pb")
        val prefsStore = UserPreferencesStore(
            PreferenceDataStoreFactory.create(
                scope = dataStoreScope,
                produceFile = { prefsFile },
            )
        )
        val expectedException = IllegalStateException("forced weight write failure")
        val failingWeightRepo = object : WeightRepository {
            override suspend fun getLatestWeightAsOf(dateIso: String): WeightLogEntry? = null
            override fun observeWeightForDate(dateIso: String): Flow<WeightLogEntry?> = flowOf(null)
            override fun observeLatestWeightAsOf(dateIso: String): Flow<WeightLogEntry?> = flowOf(null)
            override fun observeSevenDayRollingAverage(dateIso: String): Flow<WeightRollingAverage> =
                flowOf(WeightRollingAverage(dateIso, dateIso, null, 0, emptyList()))
            override fun observeWeightsInRange(startDateIso: String, endDateIso: String): Flow<List<WeightLogEntry>> =
                flowOf(emptyList())
            override suspend fun upsertWeight(date: LocalDate, weightKg: Double) {
                throw expectedException
            }
            override suspend fun softDeleteWeight(date: LocalDate): Int = 0
        }
        var clockMs = 1_700_000_000_000L
        val goalRepo = RoomGoalRepository(db, nowEpochMs = { ++clockMs })
        val saveUseCase = SaveGoalPlanUseCase(
            calculateGoalPlanUseCase = CalculateGoalPlanUseCase(),
            goalRepository = goalRepo,
            weightRepository = failingWeightRepo,
            userPreferencesStore = prefsStore,
        )

        try {
            val date = LocalDate.of(2026, 9, 6)
            try {
                saveUseCase(
                    GoalCalculationInput.TimeframePlanInput(
                        sex = Sex.FEMALE,
                        ageYears = 27,
                        weightKg = 60.0,
                        heightCm = 164.0,
                        activityLevel = ActivityLevel.ACTIVE,
                        goalDirection = GoalDirection.GAIN,
                        targetWeightChangeKg = 3.0,
                        timeframeWeeks = 10,
                        effectiveDate = date,
                    )
                )
                fail("Expected IllegalStateException from weightRepository.upsertWeight")
            } catch (e: IllegalStateException) {
                assertEquals(expectedException.message, e.message)
                assertTrue(e === expectedException || e.cause === expectedException)
            }

            // Room goal write must roll back and DataStore profile prefs must remain untouched
            assertNull(goalRepo.getActiveGoal("2026-09-06"))
            assertEquals(0L, db.countTimeframeRows("2026-09-06"))
            assertEquals(UserProfilePreferences(), prefsStore.getProfilePreferences())
            assertNull(RoomWeightRepository(db).getLatestWeightAsOf("2026-09-06"))
        } finally {
            dataStoreScope.coroutineContext.job.cancelAndJoin()
            db.close()
        }
    }

    @Test
    fun timeframePlan_whenPrefsWriteFailsOnOverwrite_preservesPriorGoalAndWeightAtomically() = runBlocking {
        val db = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        val dataStoreScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val prefsFile = File(tempFolder.newFolder(), "kcalio_overwrite_fail.preferences_pb")
        val realDataStore = PreferenceDataStoreFactory.create(
            scope = dataStoreScope,
            produceFile = { prefsFile },
        )
        var failNextPrefsUpdate = false
        val expectedException = IOException("forced overwrite prefs failure")
        val toggleablePrefsStore = UserPreferencesStore(
            object : DataStore<Preferences> {
                override val data: Flow<Preferences> = realDataStore.data
                override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
                    if (failNextPrefsUpdate) throw expectedException
                    return realDataStore.updateData(transform)
                }
            }
        )
        var clockMs = 1_700_000_000_000L
        val goalRepo = RoomGoalRepository(db, nowEpochMs = { ++clockMs })
        val weightRepo = RoomWeightRepository(db, nowEpochMs = { ++clockMs })
        val saveUseCase = SaveGoalPlanUseCase(
            calculateGoalPlanUseCase = CalculateGoalPlanUseCase(),
            goalRepository = goalRepo,
            weightRepository = weightRepo,
            userPreferencesStore = toggleablePrefsStore,
        )

        try {
            val date = LocalDate.of(2026, 9, 7)
            val initialResult = saveUseCase(
                GoalCalculationInput.TimeframePlanInput(
                    sex = Sex.MALE,
                    ageYears = 30,
                    weightKg = 80.0,
                    heightCm = 180.0,
                    activityLevel = ActivityLevel.LIGHT,
                    goalDirection = GoalDirection.LOSE,
                    targetWeightChangeKg = 4.0,
                    timeframeWeeks = 8,
                    effectiveDate = date,
                )
            )
            assertTrue(initialResult is GoalCalculationResult.Success)
            val initialPlan = (initialResult as GoalCalculationResult.Success).plan

            failNextPrefsUpdate = true
            try {
                saveUseCase(
                    GoalCalculationInput.TimeframePlanInput(
                        sex = Sex.FEMALE,
                        ageYears = 25,
                        weightKg = 58.0,
                        heightCm = 162.0,
                        activityLevel = ActivityLevel.ACTIVE,
                        goalDirection = GoalDirection.MAINTAIN,
                        targetWeightChangeKg = null,
                        timeframeWeeks = null,
                        effectiveDate = date,
                    )
                )
                fail("Expected IOException on second prefs write")
            } catch (e: IOException) {
                assertEquals(expectedException.message, e.message)
            }

            // Original goal, timeframe subtype, weight, and profile prefs must all remain intact
            val preservedGoal = goalRepo.getActiveGoal("2026-09-07")!!
            assertEquals(initialPlan.kcalTarget, preservedGoal.kcalTarget)
            assertEquals(GoalDirection.LOSE, preservedGoal.goalDirection)
            assertEquals(4.0, preservedGoal.targetWeightChangeKg!!, 1e-9)
            assertEquals(8, preservedGoal.timeframeWeeks)
            assertEquals(1L, db.countTimeframeRows("2026-09-07"))
            assertEquals(80.0, weightRepo.getLatestWeightAsOf("2026-09-07")!!.weightKg, 1e-9)
            assertEquals(
                UserProfilePreferences(
                    sex = Sex.MALE,
                    ageYears = 30,
                    heightCm = 180.0,
                    activityLevel = ActivityLevel.LIGHT,
                ),
                toggleablePrefsStore.getProfilePreferences(),
            )
        } finally {
            dataStoreScope.coroutineContext.job.cancelAndJoin()
            db.close()
        }
    }

    private suspend fun UserDatabase.countTimeframeRows(effectiveDateIso: String): Long {
        return useReaderConnection { conn ->
            conn.usePrepared(
                "SELECT COUNT(*) FROM daily_goal_timeframe_plans WHERE effective_date_iso = ?"
            ) { stmt ->
                stmt.bindText(1, effectiveDateIso)
                assertTrue(stmt.step())
                stmt.getLong(0)
            }
        }
    }
}
