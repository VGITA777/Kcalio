package com.kcalio.app.domain.usecase

import com.kcalio.app.domain.model.ActiveGoal
import com.kcalio.app.domain.model.CalorieAdherenceStatus
import com.kcalio.app.domain.model.CalorieBucketPoint
import com.kcalio.app.domain.model.DailyNutritionSummary
import com.kcalio.app.domain.model.GoalDirection
import com.kcalio.app.domain.model.MacroDistributionSummary
import com.kcalio.app.domain.model.MealSlot
import com.kcalio.app.domain.model.MealSlotBreakdownItem
import com.kcalio.app.domain.model.MealSlotPeriodTotal
import com.kcalio.app.domain.model.StatisticsSnapshot
import com.kcalio.app.domain.model.StatisticsTimeframe
import com.kcalio.app.domain.model.TopLoggedFoodItem
import com.kcalio.app.domain.model.WeightChartPoint
import com.kcalio.app.domain.model.WeightLogEntry
import com.kcalio.app.domain.model.WeightTrendSummary
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

class CalculateStatisticsSnapshotUseCase {

    operator fun invoke(
        today: LocalDate,
        timeframe: StatisticsTimeframe,
        windowOffset: Int,
        dailySummaries: List<DailyNutritionSummary>,
        goalsUpToEnd: List<ActiveGoal>,
        weightsSeededInRange: List<WeightLogEntry>,
        mealTotals: List<MealSlotPeriodTotal>,
        topFoods: List<TopLoggedFoodItem>,
        loggedDatesUpToToday: List<String>,
    ): StatisticsSnapshot {
        val safeOffset = clampWindowOffset(
            today = today,
            timeframe = timeframe,
            windowOffset = windowOffset,
        )
        val (startDate, endDate) = windowBounds(
            today = today,
            timeframe = timeframe,
            windowOffset = safeOffset,
        )
        val totalDaysInWindow = timeframe.days
        val startDateIso = startDate.toString()
        val endDateIso = endDate.toString()
        val canStepForward = safeOffset < 0

        val dayDates = Array(totalDaysInWindow) { index ->
            startDate.plusDays(index.toLong())
        }
        val dayDateIsos = Array(totalDaysInWindow) { index ->
            dayDates[index].toString()
        }

        // Index active daily summaries inside [startDate, endDate].
        val summaryByDay = arrayOfNulls<DailyNutritionSummary>(totalDaysInWindow)
        for (i in dailySummaries.indices) {
            val summary = dailySummaries[i]
            if (summary.entryCount <= 0) continue
            val parsedDate = runCatching { LocalDate.parse(summary.dateIso) }.getOrNull() ?: continue
            val dayIndex = ChronoUnit.DAYS.between(startDate, parsedDate).toInt()
            if (dayIndex in 0 until totalDaysInWindow) {
                val existing = summaryByDay[dayIndex]
                summaryByDay[dayIndex] = if (existing == null) {
                    summary
                } else {
                    existing.copy(
                        totalKcal = existing.totalKcal + summary.totalKcal,
                        totalProteinG = existing.totalProteinG + summary.totalProteinG,
                        totalCarbsG = existing.totalCarbsG + summary.totalCarbsG,
                        totalFatG = existing.totalFatG + summary.totalFatG,
                        entryCount = existing.entryCount + summary.entryCount,
                    )
                }
            }
        }

        // Ensure goalsUpToEnd is sorted chronologically ascending for O(D + G) two-pointer sweep.
        val sortedGoals = ensureSortedGoals(goalsUpToEnd)
        val dayGoals = arrayOfNulls<ActiveGoal>(totalDaysInWindow)
        if (sortedGoals.isNotEmpty()) {
            var goalIndex = 0
            for (dayIndex in 0 until totalDaysInWindow) {
                val dayIso = dayDateIsos[dayIndex]
                while (goalIndex + 1 < sortedGoals.size &&
                    sortedGoals[goalIndex + 1].effectiveDateIso <= dayIso
                ) {
                    goalIndex++
                }
                val candidate = sortedGoals[goalIndex]
                if (candidate.effectiveDateIso <= dayIso) {
                    dayGoals[dayIndex] = candidate
                }
            }
        }

        // Window daily aggregates and adherence tallies.
        var loggedDaysCount = 0
        var totalWindowKcal = 0.0
        var totalWindowProteinG = 0.0
        var totalWindowCarbsG = 0.0
        var totalWindowFatG = 0.0

        var daysWithGoalAndLogsCount = 0
        var onTargetDaysCount = 0
        var sumGoalKcalOnLoggedDaysWithGoal = 0L
        var sumDeltaOnLoggedDaysWithGoal = 0.0
        var sumProteinTargetOnLoggedDaysWithGoal = 0L
        var sumCarbsTargetOnLoggedDaysWithGoal = 0L
        var sumFatTargetOnLoggedDaysWithGoal = 0L

        var longestStreakInWindowDays = 0
        var currentWindowRun = 0

        for (dayIndex in 0 until totalDaysInWindow) {
            val summary = summaryByDay[dayIndex]
            val goal = dayGoals[dayIndex]
            if (summary != null) {
                loggedDaysCount++
                totalWindowKcal += summary.totalKcal
                totalWindowProteinG += summary.totalProteinG
                totalWindowCarbsG += summary.totalCarbsG
                totalWindowFatG += summary.totalFatG

                currentWindowRun++
                if (currentWindowRun > longestStreakInWindowDays) {
                    longestStreakInWindowDays = currentWindowRun
                }

                if (goal != null && goal.kcalTarget > 0) {
                    daysWithGoalAndLogsCount++
                    sumGoalKcalOnLoggedDaysWithGoal += goal.kcalTarget
                    sumDeltaOnLoggedDaysWithGoal += (summary.totalKcal - goal.kcalTarget)
                    sumProteinTargetOnLoggedDaysWithGoal += goal.proteinTargetG
                    sumCarbsTargetOnLoggedDaysWithGoal += goal.carbsTargetG
                    sumFatTargetOnLoggedDaysWithGoal += goal.fatTargetG

                    val dayStatus = computeAdherenceStatus(
                        loggedDaysCount = 1,
                        avgKcal = summary.totalKcal,
                        goalKcal = goal.kcalTarget,
                        goalDirection = goal.goalDirection,
                    )
                    if (dayStatus == CalorieAdherenceStatus.ON_TARGET) {
                        onTargetDaysCount++
                    }
                }
            } else {
                currentWindowRun = 0
            }
        }

        val effectiveEndGoal = dayGoals[totalDaysInWindow - 1]

        val avgDailyKcal = if (loggedDaysCount > 0) {
            totalWindowKcal / loggedDaysCount
        } else {
            0.0
        }
        val avgGoalKcal = if (daysWithGoalAndLogsCount > 0) {
            (sumGoalKcalOnLoggedDaysWithGoal / daysWithGoalAndLogsCount.toDouble()).roundToInt()
        } else {
            effectiveEndGoal?.kcalTarget
        }
        val avgDailyDeltaKcal = if (daysWithGoalAndLogsCount > 0) {
            (sumDeltaOnLoggedDaysWithGoal / daysWithGoalAndLogsCount.toDouble()).roundToInt()
        } else {
            null
        }

        // Calorie buckets: daily (7D/14D/30D) or 13 weekly buckets (90D).
        val calorieBuckets = buildCalorieBuckets(
            timeframe = timeframe,
            totalDaysInWindow = totalDaysInWindow,
            dayDateIsos = dayDateIsos,
            summaryByDay = summaryByDay,
            dayGoals = dayGoals,
        )

        // Current consecutive logging streak up to today (or yesterday if today not logged).
        val currentStreakDays = computeCurrentStreakDays(
            today = today,
            loggedDatesUpToToday = loggedDatesUpToToday,
        )

        // Weight trend with seeded 7-day rolling average from [startDate - 6d, endDate].
        val weightTrend = buildWeightTrendSummary(
            startDate = startDate,
            endDate = endDate,
            startDateIso = startDateIso,
            endDateIso = endDateIso,
            totalDaysInWindow = totalDaysInWindow,
            dayDates = dayDates,
            dayDateIsos = dayDateIsos,
            weightsSeededInRange = weightsSeededInRange,
            effectiveEndGoal = effectiveEndGoal,
        )

        // Macro distribution & energy shares.
        val avgProteinG = if (loggedDaysCount > 0) totalWindowProteinG / loggedDaysCount else 0.0
        val avgCarbsG = if (loggedDaysCount > 0) totalWindowCarbsG / loggedDaysCount else 0.0
        val avgFatG = if (loggedDaysCount > 0) totalWindowFatG / loggedDaysCount else 0.0

        val proteinTargetG = if (daysWithGoalAndLogsCount > 0) {
            (sumProteinTargetOnLoggedDaysWithGoal / daysWithGoalAndLogsCount.toDouble()).roundToInt()
        } else {
            effectiveEndGoal?.proteinTargetG
        }
        val carbsTargetG = if (daysWithGoalAndLogsCount > 0) {
            (sumCarbsTargetOnLoggedDaysWithGoal / daysWithGoalAndLogsCount.toDouble()).roundToInt()
        } else {
            effectiveEndGoal?.carbsTargetG
        }
        val fatTargetG = if (daysWithGoalAndLogsCount > 0) {
            (sumFatTargetOnLoggedDaysWithGoal / daysWithGoalAndLogsCount.toDouble()).roundToInt()
        } else {
            effectiveEndGoal?.fatTargetG
        }

        val proteinKcal = 4.0 * avgProteinG
        val carbsKcal = 4.0 * avgCarbsG
        val fatKcal = 9.0 * avgFatG
        val totalMacroKcal = proteinKcal + carbsKcal + fatKcal
        val proteinKcalShare: Float
        val carbsKcalShare: Float
        val fatKcalShare: Float
        if (totalMacroKcal > 0.0) {
            proteinKcalShare = (proteinKcal / totalMacroKcal).toFloat()
            carbsKcalShare = (carbsKcal / totalMacroKcal).toFloat()
            fatKcalShare = (fatKcal / totalMacroKcal).toFloat()
        } else {
            proteinKcalShare = 0f
            carbsKcalShare = 0f
            fatKcalShare = 0f
        }

        val macroDistribution = MacroDistributionSummary(
            avgProteinG = avgProteinG,
            avgCarbsG = avgCarbsG,
            avgFatG = avgFatG,
            proteinTargetG = proteinTargetG,
            carbsTargetG = carbsTargetG,
            fatTargetG = fatTargetG,
            proteinKcalShare = proteinKcalShare,
            carbsKcalShare = carbsKcalShare,
            fatKcalShare = fatKcalShare,
            loggedDaysCount = loggedDaysCount,
        )

        // Meal breakdown across all 4 MealSlot entries in enum order.
        val mealBreakdown = buildMealBreakdown(
            mealTotals = mealTotals,
            loggedDaysCount = loggedDaysCount,
        )

        return StatisticsSnapshot(
            timeframe = timeframe,
            startDateIso = startDateIso,
            endDateIso = endDateIso,
            windowOffset = safeOffset,
            canStepForward = canStepForward,
            loggedDaysCount = loggedDaysCount,
            totalDaysInWindow = totalDaysInWindow,
            avgDailyKcal = avgDailyKcal,
            avgGoalKcal = avgGoalKcal,
            avgDailyDeltaKcal = avgDailyDeltaKcal,
            onTargetDaysCount = onTargetDaysCount,
            daysWithGoalAndLogsCount = daysWithGoalAndLogsCount,
            currentStreakDays = currentStreakDays,
            longestStreakInWindowDays = longestStreakInWindowDays,
            calorieBuckets = calorieBuckets,
            weightTrend = weightTrend,
            macroDistribution = macroDistribution,
            mealBreakdown = mealBreakdown,
            topFoods = topFoods,
        )
    }

    private fun ensureSortedGoals(goals: List<ActiveGoal>): List<ActiveGoal> {
        if (goals.size <= 1) return goals
        for (i in 1 until goals.size) {
            if (goals[i].effectiveDateIso < goals[i - 1].effectiveDateIso) {
                return goals.sortedBy { it.effectiveDateIso }
            }
        }
        return goals
    }

    private fun buildCalorieBuckets(
        timeframe: StatisticsTimeframe,
        totalDaysInWindow: Int,
        dayDateIsos: Array<String>,
        summaryByDay: Array<DailyNutritionSummary?>,
        dayGoals: Array<ActiveGoal?>,
    ): List<CalorieBucketPoint> {
        if (!timeframe.usesWeeklyBuckets) {
            return List(totalDaysInWindow) { dayIndex ->
                val dayIso = dayDateIsos[dayIndex]
                val summary = summaryByDay[dayIndex]
                val goal = dayGoals[dayIndex]
                val loggedDays = if (summary != null) 1 else 0
                val totalKcal = summary?.totalKcal ?: 0.0
                val avgKcal = if (loggedDays > 0) totalKcal else 0.0
                val goalKcal = goal?.kcalTarget
                val status = computeAdherenceStatus(
                    loggedDaysCount = loggedDays,
                    avgKcal = avgKcal,
                    goalKcal = goalKcal,
                    goalDirection = goal?.goalDirection,
                )
                CalorieBucketPoint(
                    startDateIso = dayIso,
                    endDateIso = dayIso,
                    avgKcal = avgKcal,
                    totalKcal = totalKcal,
                    goalKcal = goalKcal,
                    loggedDaysCount = loggedDays,
                    totalDaysCount = 1,
                    avgProteinG = summary?.totalProteinG ?: 0.0,
                    avgCarbsG = summary?.totalCarbsG ?: 0.0,
                    avgFatG = summary?.totalFatG ?: 0.0,
                    status = status,
                )
            }
        }

        // 90D: 13 buckets covering 7-day spans [start + 7k, min(start + 7k + 6, end)].
        val bucketCount = (totalDaysInWindow + 6) / 7
        return List(bucketCount) { k ->
            val bStartIdx = k * 7
            val bEndIdx = minOf(bStartIdx + 6, totalDaysInWindow - 1)
            val totalDaysCount = bEndIdx - bStartIdx + 1

            var bucketLoggedDays = 0
            var bucketTotalKcal = 0.0
            var bucketTotalProteinG = 0.0
            var bucketTotalCarbsG = 0.0
            var bucketTotalFatG = 0.0
            var goalKcalSum = 0L
            var goalCount = 0
            var lastLoggedGoal: ActiveGoal? = null

            for (dayIdx in bStartIdx..bEndIdx) {
                val summary = summaryByDay[dayIdx]
                if (summary != null) {
                    bucketLoggedDays++
                    bucketTotalKcal += summary.totalKcal
                    bucketTotalProteinG += summary.totalProteinG
                    bucketTotalCarbsG += summary.totalCarbsG
                    bucketTotalFatG += summary.totalFatG

                    val goal = dayGoals[dayIdx]
                    if (goal != null && goal.kcalTarget > 0) {
                        goalKcalSum += goal.kcalTarget
                        goalCount++
                        lastLoggedGoal = goal
                    }
                }
            }

            val endGoal = dayGoals[bEndIdx]
            val avgKcal = if (bucketLoggedDays > 0) bucketTotalKcal / bucketLoggedDays else 0.0
            val goalKcal = if (bucketLoggedDays > 0) {
                if (goalCount > 0) (goalKcalSum / goalCount.toDouble()).roundToInt() else null
            } else {
                endGoal?.kcalTarget
            }
            val directionForBucket = lastLoggedGoal?.goalDirection ?: endGoal?.goalDirection
            val status = computeAdherenceStatus(
                loggedDaysCount = bucketLoggedDays,
                avgKcal = avgKcal,
                goalKcal = goalKcal,
                goalDirection = directionForBucket,
            )

            CalorieBucketPoint(
                startDateIso = dayDateIsos[bStartIdx],
                endDateIso = dayDateIsos[bEndIdx],
                avgKcal = avgKcal,
                totalKcal = bucketTotalKcal,
                goalKcal = goalKcal,
                loggedDaysCount = bucketLoggedDays,
                totalDaysCount = totalDaysCount,
                avgProteinG = if (bucketLoggedDays > 0) bucketTotalProteinG / bucketLoggedDays else 0.0,
                avgCarbsG = if (bucketLoggedDays > 0) bucketTotalCarbsG / bucketLoggedDays else 0.0,
                avgFatG = if (bucketLoggedDays > 0) bucketTotalFatG / bucketLoggedDays else 0.0,
                status = status,
            )
        }
    }

    private fun computeAdherenceStatus(
        loggedDaysCount: Int,
        avgKcal: Double,
        goalKcal: Int?,
        goalDirection: GoalDirection?,
    ): CalorieAdherenceStatus {
        if (loggedDaysCount <= 0) return CalorieAdherenceStatus.NO_DATA
        if (goalKcal == null || goalKcal <= 0) return CalorieAdherenceStatus.NO_GOAL

        val ratio = avgKcal / goalKcal.toDouble()
        return when (goalDirection) {
            GoalDirection.LOSE -> when {
                ratio < 0.80 -> CalorieAdherenceStatus.UNDER_TARGET
                ratio <= 1.05 -> CalorieAdherenceStatus.ON_TARGET
                else -> CalorieAdherenceStatus.OVER_TARGET
            }

            GoalDirection.GAIN -> when {
                ratio < 0.95 -> CalorieAdherenceStatus.UNDER_TARGET
                ratio <= 1.20 -> CalorieAdherenceStatus.ON_TARGET
                else -> CalorieAdherenceStatus.OVER_TARGET
            }

            GoalDirection.MAINTAIN, null -> when {
                ratio < 0.90 -> CalorieAdherenceStatus.UNDER_TARGET
                ratio <= 1.10 -> CalorieAdherenceStatus.ON_TARGET
                else -> CalorieAdherenceStatus.OVER_TARGET
            }
        }
    }

    private fun computeCurrentStreakDays(
        today: LocalDate,
        loggedDatesUpToToday: List<String>,
    ): Int {
        if (loggedDatesUpToToday.isEmpty()) return 0
        val loggedSet = HashSet<LocalDate>(loggedDatesUpToToday.size)
        for (i in loggedDatesUpToToday.indices) {
            val parsed = runCatching { LocalDate.parse(loggedDatesUpToToday[i]) }.getOrNull()
            if (parsed != null) {
                loggedSet.add(parsed)
            }
        }
        var cursor = when {
            today in loggedSet -> today
            today.minusDays(1) in loggedSet -> today.minusDays(1)
            else -> return 0
        }
        var streak = 0
        while (cursor in loggedSet) {
            streak++
            cursor = cursor.minusDays(1)
        }
        return streak
    }

    private fun buildWeightTrendSummary(
        startDate: LocalDate,
        endDate: LocalDate,
        startDateIso: String,
        endDateIso: String,
        totalDaysInWindow: Int,
        dayDates: Array<LocalDate>,
        dayDateIsos: Array<String>,
        weightsSeededInRange: List<WeightLogEntry>,
        effectiveEndGoal: ActiveGoal?,
    ): WeightTrendSummary {
        val seedStartIso = startDate.minusDays(6).toString()

        // Filter & sort seeded weights ascending by canonical dateIso, deduplicating by date if needed.
        val seededByDate = LinkedHashMap<String, WeightLogEntry>(weightsSeededInRange.size)
        val sortedSeededInput = ensureSortedWeights(weightsSeededInRange)
        for (i in sortedSeededInput.indices) {
            val entry = sortedSeededInput[i]
            if (entry.dateIso in seedStartIso..endDateIso) {
                seededByDate[entry.dateIso] = entry
            }
        }
        val sortedSeeded = seededByDate.values.toList()

        // Sliding window over sortedSeeded for exact 7-day rolling average on each day in [startDate, endDate].
        var leftIdx = 0
        var rightExclusive = 0
        val points = List(totalDaysInWindow) { dayIndex ->
            val dayDate = dayDates[dayIndex]
            val dayIso = dayDateIsos[dayIndex]
            val rollStartIso = dayDate.minusDays(6).toString()

            while (rightExclusive < sortedSeeded.size && sortedSeeded[rightExclusive].dateIso <= dayIso) {
                rightExclusive++
            }
            while (leftIdx < rightExclusive && sortedSeeded[leftIdx].dateIso < rollStartIso) {
                leftIdx++
            }

            val countIn7d = rightExclusive - leftIdx
            val rollingAverage7dKg = if (countIn7d > 0) {
                var sum = 0.0
                for (wIdx in leftIdx until rightExclusive) {
                    sum += sortedSeeded[wIdx].weightKg
                }
                sum / countIn7d
            } else {
                null
            }

            WeightChartPoint(
                dateIso = dayIso,
                dayIndex = dayIndex,
                actualWeightKg = seededByDate[dayIso]?.weightKg,
                rollingAverage7dKg = rollingAverage7dKg,
            )
        }

        // Window-only weigh-in metrics strictly inside [startDate, endDate].
        val inWindowWeights = sortedSeeded.filter { it.dateIso in startDateIso..endDateIso }
        val weighInCount = inWindowWeights.size
        val firstInWindow = inWindowWeights.firstOrNull()
        val latestInWindow = inWindowWeights.lastOrNull()

        val periodDeltaKg = if (weighInCount >= 2) {
            latestInWindow!!.weightKg - firstInWindow!!.weightKg
        } else {
            null
        }

        val observedWeeklyRateKg = if (weighInCount >= 2) {
            val firstDate = LocalDate.parse(firstInWindow!!.dateIso)
            val lastDate = LocalDate.parse(latestInWindow!!.dateIso)
            val daysBetween = ChronoUnit.DAYS.between(firstDate, lastDate)
            if (daysBetween >= 3L) {
                (latestInWindow.weightKg - firstInWindow.weightKg) / (daysBetween / 7.0)
            } else {
                null
            }
        } else {
            null
        }

        var minWeightKg: Double? = null
        var maxWeightKg: Double? = null
        for (i in inWindowWeights.indices) {
            val weight = inWindowWeights[i].weightKg
            if (minWeightKg == null || weight < minWeightKg) minWeightKg = weight
            if (maxWeightKg == null || weight > maxWeightKg) maxWeightKg = weight
        }

        val rollingAverageLatestKg = points.lastOrNull { it.rollingAverage7dKg != null }?.rollingAverage7dKg

        return WeightTrendSummary(
            points = points,
            latestWeightKg = latestInWindow?.weightKg,
            latestWeightDateIso = latestInWindow?.dateIso,
            periodStartWeightKg = firstInWindow?.weightKg,
            periodDeltaKg = periodDeltaKg,
            rollingAverageLatestKg = rollingAverageLatestKg,
            minWeightKg = minWeightKg,
            maxWeightKg = maxWeightKg,
            weighInCount = weighInCount,
            observedWeeklyRateKg = observedWeeklyRateKg,
            plannedWeeklyRateKg = effectiveEndGoal?.weeklyRateKg,
            goalDirection = effectiveEndGoal?.goalDirection,
        )
    }

    private fun ensureSortedWeights(weights: List<WeightLogEntry>): List<WeightLogEntry> {
        if (weights.size <= 1) return weights
        for (i in 1 until weights.size) {
            if (weights[i].dateIso < weights[i - 1].dateIso) {
                return weights.sortedBy { it.dateIso }
            }
        }
        return weights
    }

    private fun buildMealBreakdown(
        mealTotals: List<MealSlotPeriodTotal>,
        loggedDaysCount: Int,
    ): List<MealSlotBreakdownItem> {
        val slots = MealSlot.entries
        val totalKcalBySlot = DoubleArray(slots.size)
        val entryCountBySlot = IntArray(slots.size)
        var totalWindowMealKcal = 0.0

        for (i in mealTotals.indices) {
            val item = mealTotals[i]
            val idx = item.mealSlot.ordinal
            totalKcalBySlot[idx] += item.totalKcal
            entryCountBySlot[idx] += item.entryCount
            totalWindowMealKcal += item.totalKcal
        }

        return List(slots.size) { idx ->
            val slotTotalKcal = totalKcalBySlot[idx]
            MealSlotBreakdownItem(
                mealSlot = slots[idx],
                totalKcal = slotTotalKcal,
                avgKcalPerLoggedDay = if (loggedDaysCount > 0) slotTotalKcal / loggedDaysCount else 0.0,
                shareFraction = if (totalWindowMealKcal > 0.0) {
                    (slotTotalKcal / totalWindowMealKcal).toFloat()
                } else {
                    0f
                },
                entryCount = entryCountBySlot[idx],
            )
        }
    }

    companion object {
        private val MIN_SEEDED_DATE: LocalDate = LocalDate.of(1, 1, 7)

        fun minWindowOffset(
            today: LocalDate,
            timeframe: StatisticsTimeframe,
        ): Int {
            val availableDays = ChronoUnit.DAYS.between(MIN_SEEDED_DATE, today)
            val spanMinusOne = timeframe.days.toLong() - 1L
            if (availableDays <= spanMinusOne) {
                return 0
            }
            val maxStepsBack = (availableDays - spanMinusOne) / timeframe.days.toLong()
            val clampedStepsBack = maxStepsBack.coerceAtMost(Int.MAX_VALUE.toLong())
            return -clampedStepsBack.toInt()
        }

        fun clampWindowOffset(
            today: LocalDate,
            timeframe: StatisticsTimeframe,
            windowOffset: Int,
        ): Int = windowOffset.coerceIn(minWindowOffset(today, timeframe), 0)

        fun windowBounds(
            today: LocalDate,
            timeframe: StatisticsTimeframe,
            windowOffset: Int,
        ): Pair<LocalDate, LocalDate> {
            val safeOffset = clampWindowOffset(
                today = today,
                timeframe = timeframe,
                windowOffset = windowOffset,
            )
            val endDate = today.plusDays(safeOffset.toLong() * timeframe.days.toLong())
            val startDate = endDate.minusDays(timeframe.days.toLong() - 1L)
            return startDate to endDate
        }
    }
}
