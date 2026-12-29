package com.kcalio.app.ui.diary

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.kcalio.app.cancelAndJoinScope
import com.kcalio.app.data.local.user.UserDatabaseHolder
import com.kcalio.app.data.repository.RoomCustomFoodRepository
import com.kcalio.app.data.repository.RoomDiaryRepository
import com.kcalio.app.data.repository.RoomGoalRepository
import com.kcalio.app.domain.model.MealSlot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale
import kotlin.time.Duration.Companion.seconds

class DiaryDateSelectorTest {

    @get:Rule
    val mainDispatcherRule = DiaryDateMainDispatcherRule()

    @Test
    fun weekDatesAndMonthCalendarCells_handleBoundariesAndFirstDayOfWeek() {
        val dec28 = LocalDate.of(2026, 12, 28) // Monday
        val monWeek = weekDatesFor(dec28, DayOfWeek.MONDAY)
        assertEquals(7, monWeek.size)
        assertEquals(LocalDate.of(2026, 12, 28), monWeek.first())
        assertEquals(LocalDate.of(2027, 1, 3), monWeek.last())
        assertEquals("Dec 2026 – Jan 2027", formatWeekHeaderLabel(monWeek, Locale.US))

        val sunWeek = weekDatesFor(dec28, DayOfWeek.SUNDAY)
        assertEquals(LocalDate.of(2026, 12, 27), sunWeek.first())
        assertEquals(LocalDate.of(2027, 1, 2), sunWeek.last())

        val midMonthWeek = weekDatesFor(LocalDate.of(2026, 12, 16), DayOfWeek.MONDAY)
        assertEquals("December 2026", formatWeekHeaderLabel(midMonthWeek, Locale.US))

        val crossMonthSameYear = weekDatesFor(LocalDate.of(2026, 11, 30), DayOfWeek.MONDAY)
        assertEquals("Nov – Dec 2026", formatWeekHeaderLabel(crossMonthSameYear, Locale.US))

        // Leap-year February 2028 (starts Tuesday)
        val feb2028Cells = buildMonthCalendarCells(YearMonth.of(2028, 2), DayOfWeek.MONDAY)
        assertEquals(0, feb2028Cells.size % 7)
        assertNull(feb2028Cells[0]) // Monday blank
        assertEquals(LocalDate.of(2028, 2, 1), feb2028Cells[1])
        assertEquals(29, feb2028Cells.count { it != null })
        assertEquals(LocalDate.of(2028, 2, 29), feb2028Cells.filterNotNull().last())
    }

    @Test
    fun formatRelativeHistoryDate_formatsTodayYesterdaySameYearAndPriorYear() {
        val today = LocalDate.of(2026, 12, 28)
        assertTrue(formatRelativeHistoryDate(today, today).startsWith("Today,"))
        assertTrue(formatRelativeHistoryDate(today.minusDays(1), today).startsWith("Yesterday,"))
        assertFalse(formatRelativeHistoryDate(LocalDate.of(2026, 12, 14), today).contains("2026"))
        assertTrue(formatRelativeHistoryDate(LocalDate.of(2025, 11, 5), today).contains("2025"))
    }

    @Test
    fun roomDiaryRepositoryAndViewModel_exposeLoggedDaySummariesAndExcludeSoftDeletedLogs() = runBlocking {
        val db = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        var clock = 1_700_000_000_000L
        val diaryRepo = RoomDiaryRepository(db, nowEpochMs = { ++clock })
        val customFoodRepo = RoomCustomFoodRepository(db, nowEpochMs = { ++clock })
        val goalRepo = RoomGoalRepository(db, nowEpochMs = { ++clock })

        val today = LocalDate.of(2026, 12, 28)
        val pastDay = LocalDate.of(2026, 12, 20)
        val deletedOnlyDay = LocalDate.of(2026, 12, 15)

        try {
            diaryRepo.logQuickAdd(today, MealSlot.BREAKFAST, "Oats", 320.0, 12.0, 52.0, 6.0)
            diaryRepo.logQuickAdd(today, MealSlot.LUNCH, "Chicken", 480.0, 45.0, 20.0, 14.0)
            diaryRepo.logQuickAdd(pastDay, MealSlot.DINNER, "Salmon", 610.0, 42.0, 18.0, 32.0)
            val toDeleteId = diaryRepo.logQuickAdd(deletedOnlyDay, MealSlot.SNACKS, "Cookie", 210.0, 2.0, 28.0, 9.0)
            diaryRepo.softDeleteLog(toDeleteId)

            val vm = DiaryViewModel(
                savedStateHandle = SavedStateHandle(),
                diaryRepository = diaryRepo,
                customFoodRepository = customFoodRepo,
                goalRepository = goalRepo,
                todayProvider = { today },
            )

            val loaded = withTimeout(3.seconds) {
                vm.uiState.first { it.loggedDaySummaries.size == 2 }
            }
            assertEquals(listOf("2026-12-28", "2026-12-20"), loaded.loggedDaySummaries.keys.toList())
            assertEquals(800.0, loaded.loggedDaySummaries["2026-12-28"]!!.totalKcal, 1e-6)
            assertEquals(2, loaded.loggedDaySummaries["2026-12-28"]!!.entryCount)
            assertEquals(610.0, loaded.loggedDaySummaries["2026-12-20"]!!.totalKcal, 1e-6)
            assertEquals(1, loaded.loggedDaySummaries["2026-12-20"]!!.entryCount)
            assertNull(loaded.loggedDaySummaries["2026-12-15"])

            // Selecting historical date via selectDate loads that day's entries immediately
            vm.selectDate(pastDay)
            val historicalState = withTimeout(3.seconds) {
                vm.uiState.first { it.selectedDate == pastDay && it.summary.entryCount == 1 }
            }
            assertFalse(historicalState.isToday)
            assertEquals(610.0, historicalState.summary.totalKcal, 1e-6)

            vm.cancelAndJoinScope()
        } finally {
            db.close()
        }
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class DiaryDateMainDispatcherRule : TestWatcher() {
    private val dispatcher = UnconfinedTestDispatcher()
    override fun starting(description: Description) {
        Dispatchers.setMain(dispatcher)
    }

    override fun finished(description: Description) {
        Dispatchers.resetMain()
    }
}
