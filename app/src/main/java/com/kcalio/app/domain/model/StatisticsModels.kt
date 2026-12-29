package com.kcalio.app.domain.model

enum class StatisticsTimeframe(
    val days: Int,
    val usesWeeklyBuckets: Boolean,
) {
    WEEK(days = 7, usesWeeklyBuckets = false),
    TWO_WEEKS(days = 14, usesWeeklyBuckets = false),
    MONTH(days = 30, usesWeeklyBuckets = false),
    QUARTER(days = 90, usesWeeklyBuckets = true),
}

enum class StatisticsFocusSection {
    OVERVIEW,
    WEIGHT,
}

enum class CalorieAdherenceStatus {
    NO_DATA,
    NO_GOAL,
    UNDER_TARGET,
    ON_TARGET,
    OVER_TARGET,
}

data class MealSlotPeriodTotal(
    val mealSlot: MealSlot,
    val totalKcal: Double,
    val entryCount: Int,
)

data class CalorieBucketPoint(
    val startDateIso: String,
    val endDateIso: String,
    val avgKcal: Double,
    val totalKcal: Double,
    val goalKcal: Int?,
    val loggedDaysCount: Int,
    val totalDaysCount: Int,
    val avgProteinG: Double,
    val avgCarbsG: Double,
    val avgFatG: Double,
    val status: CalorieAdherenceStatus,
)

data class WeightChartPoint(
    val dateIso: String,
    val dayIndex: Int,
    val actualWeightKg: Double?,
    val rollingAverage7dKg: Double?,
)

data class WeightTrendSummary(
    val points: List<WeightChartPoint>,
    val latestWeightKg: Double?,
    val latestWeightDateIso: String?,
    val periodStartWeightKg: Double?,
    val periodDeltaKg: Double?,
    val rollingAverageLatestKg: Double?,
    val minWeightKg: Double?,
    val maxWeightKg: Double?,
    val weighInCount: Int,
    val observedWeeklyRateKg: Double?,
    val plannedWeeklyRateKg: Double?,
    val goalDirection: GoalDirection?,
)

data class MacroDistributionSummary(
    val avgProteinG: Double,
    val avgCarbsG: Double,
    val avgFatG: Double,
    val proteinTargetG: Int?,
    val carbsTargetG: Int?,
    val fatTargetG: Int?,
    val proteinKcalShare: Float,
    val carbsKcalShare: Float,
    val fatKcalShare: Float,
    val loggedDaysCount: Int,
)

data class MealSlotBreakdownItem(
    val mealSlot: MealSlot,
    val totalKcal: Double,
    val avgKcalPerLoggedDay: Double,
    val shareFraction: Float,
    val entryCount: Int,
)

data class TopLoggedFoodItem(
    val foodName: String,
    val logCount: Int,
    val totalKcal: Double,
    val avgKcal: Double,
)

data class StatisticsSnapshot(
    val timeframe: StatisticsTimeframe,
    val startDateIso: String,
    val endDateIso: String,
    val windowOffset: Int,
    val canStepForward: Boolean,
    val loggedDaysCount: Int,
    val totalDaysInWindow: Int,
    val avgDailyKcal: Double,
    val avgGoalKcal: Int?,
    val avgDailyDeltaKcal: Int?,
    val onTargetDaysCount: Int,
    val daysWithGoalAndLogsCount: Int,
    val currentStreakDays: Int,
    val longestStreakInWindowDays: Int,
    val calorieBuckets: List<CalorieBucketPoint>,
    val weightTrend: WeightTrendSummary,
    val macroDistribution: MacroDistributionSummary,
    val mealBreakdown: List<MealSlotBreakdownItem>,
    val topFoods: List<TopLoggedFoodItem>,
)
