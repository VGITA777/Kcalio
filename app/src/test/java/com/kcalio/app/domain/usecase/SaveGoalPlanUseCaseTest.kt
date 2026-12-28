package com.kcalio.app.domain.usecase

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room3.useReaderConnection
import com.kcalio.app.data.local.preferences.UserPreferencesStore
import com.kcalio.app.data.local.user.UserDatabase
import com.kcalio.app.data.local.user.UserDatabaseHolder
import com.kcalio.app.data.repository.RoomGoalRepository
import com.kcalio.app.data.repository.RoomWeightRepository
import com.kcalio.app.domain.model.ActivityLevel
import com.kcalio.app.domain.model.GoalCalculationInput
import com.kcalio.app.domain.model.GoalCalculationResult
import com.kcalio.app.domain.model.GoalDirection
import com.kcalio.app.domain.model.GoalMode
import com.kcalio.app.domain.model.GoalValidationError
import com.kcalio.app.domain.model.MacroSplit
import com.kcalio.app.domain.model.Sex
import com.kcalio.app.domain.model.UserProfilePreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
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
            dataStoreScope.cancel()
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
            dataStoreScope.cancel()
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
            dataStoreScope.cancel()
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
