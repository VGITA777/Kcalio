package com.kcalio.app.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.exifinterface.media.ExifInterface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.kcalio.app.domain.model.ActiveGoal
import com.kcalio.app.domain.model.ActivityLevel
import com.kcalio.app.domain.model.CalorieAdherenceStatus
import com.kcalio.app.domain.model.CalorieBucketPoint
import com.kcalio.app.domain.model.FoodOriginType
import com.kcalio.app.domain.model.GoalCalculationInput
import com.kcalio.app.domain.model.GoalDirection
import com.kcalio.app.domain.model.GoalMode
import com.kcalio.app.domain.model.MealSlot
import com.kcalio.app.domain.model.MealSlotBreakdownItem
import com.kcalio.app.domain.model.ReviewMealItem
import com.kcalio.app.domain.model.Sex
import com.kcalio.app.domain.model.UnifiedFoodItem
import com.kcalio.app.domain.model.UserProfilePreferences
import com.kcalio.app.domain.model.WeightChartPoint
import com.kcalio.app.domain.model.WeightTrendSummary
import com.kcalio.app.ui.ai.AiEstimatorScreen
import com.kcalio.app.ui.ai.AiEstimatorUiState
import com.kcalio.app.ui.ai.AiReviewConfirmSheetContent
import com.kcalio.app.ui.catalog.CatalogPortionContent
import com.kcalio.app.ui.diary.DiaryDateHistoryContent
import com.kcalio.app.ui.diary.DiaryWeekStrip
import com.kcalio.app.ui.diary.WeightLogContent
import com.kcalio.app.ui.settings.GoalCalculatorContent
import com.kcalio.app.ui.statistics.DateRangeStepper
import com.kcalio.app.ui.statistics.charts.CalorieBarChart
import com.kcalio.app.ui.statistics.charts.MacroStackedBarChart
import com.kcalio.app.ui.statistics.charts.MealDistributionChart
import com.kcalio.app.ui.statistics.charts.WeightTrendChart
import com.kcalio.app.ui.statistics.charts.rememberChartPalette
import com.kcalio.app.ui.statistics.rememberStatisticsScreenResources
import com.kcalio.app.ui.theme.KcalioTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream
import java.time.LocalDate
import java.util.Locale

@RunWith(AndroidJUnit4::class)
class LocalizationAndPluralsInstrumentedTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun diaryWeekStripRendersLocalizedDates() = withPinnedLocale(Locale.US) {
        val sampleDate = LocalDate.of(2026, 12, 28)
        composeRule.setContent {
            KcalioTheme(dynamicColor = false) {
                DiaryWeekStrip(
                    selectedDate = sampleDate,
                    todayDate = sampleDate,
                    loggedDaySummaries = emptyMap(),
                    onSelectDate = {},
                )
            }
        }

        composeRule.onAllNodesWithContentDescription(
            "Monday, December 28, 2026, Today",
            substring = true,
        ).assertCountEquals(1)
        composeRule.onNodeWithContentDescription(
            "Monday, December 28, 2026, Today",
            substring = true,
        ).assertIsDisplayed()
    }

    @Test
    fun diaryDateHistoryContentRendersLocalizedDates() = withPinnedLocale(Locale.US) {
        val sampleDate = LocalDate.of(2026, 12, 28)
        composeRule.setContent {
            KcalioTheme(dynamicColor = false) {
                DiaryDateHistoryContent(
                    selectedDate = sampleDate,
                    todayDate = sampleDate,
                    loggedDaySummaries = emptyMap(),
                    onSelectDate = {},
                )
            }
        }

        composeRule.onNodeWithText("December 2026").assertIsDisplayed()
        composeRule.onNodeWithContentDescription(
            "Monday, December 28, 2026, Today",
            substring = true,
        ).assertIsDisplayed()
    }

    @Test
    fun weightLogSheetRendersLocalizedDateAndSavesSelectedWeight() = withPinnedLocale(Locale.US) {
        val sampleDate = LocalDate.of(2026, 12, 28)
        var savedWeight: Double? = null
        composeRule.setContent {
            KcalioTheme(dynamicColor = false) {
                WeightLogContent(
                    selectedDate = sampleDate,
                    selectedDateWeight = null,
                    latestWeightAsOfDate = null,
                    sevenDayWeightAverage = null,
                    onDismiss = {},
                    onSave = { savedWeight = it },
                    onDelete = {},
                )
            }
        }

        composeRule.onNodeWithText("Mon, Dec 28").assertIsDisplayed()
        // Nudge seeds from 70.0 when empty -> +0.5 kg = 70.5 kg
        composeRule.onNodeWithText("+0.5 kg").assertIsDisplayed().performClick()
        composeRule.onNodeWithText("Save weight").performScrollTo().assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(70.5, savedWeight!!, 0.001)
    }

    @Test
    fun catalogPortionSheetRendersLocalizedDateAndFiresFavoriteAndLogCallbacks() = withPinnedLocale(Locale.US) {
        val sampleDate = LocalDate.of(2026, 12, 28)
        var toggledFavorite: Boolean? = null
        var loggedItem: UnifiedFoodItem? = null
        val sampleFood = UnifiedFoodItem(
            sourceType = FoodOriginType.CATALOG,
            id = 1L,
            name = "Steamed White Rice",
            kcalPer100g = 130.0,
            proteinPer100g = 2.7,
            carbsPer100g = 28.0,
            fatPer100g = 0.3,
        )
        composeRule.setContent {
            KcalioTheme(dynamicColor = false) {
                var isFav by remember { mutableStateOf(false) }
                CatalogPortionContent(
                    item = sampleFood.copy(isFavorite = isFav),
                    targetDate = sampleDate,
                    initialMealSlot = MealSlot.LUNCH,
                    showDismissAction = true,
                    pinFooterBar = true,
                    onToggleFavorite = { clicked ->
                        val next = !clicked.isFavorite
                        isFav = next
                        toggledFavorite = next
                    },
                    onEditCustomFood = null,
                    onSoftDeleteCustomFood = null,
                    onHardDeleteCustomFood = null,
                    onLogFood = { item, _, _, _, _, _ -> loggedItem = item },
                    onDismiss = {},
                )
            }
        }

        composeRule.onNodeWithText("Mon, Dec 28").assertIsDisplayed()
        composeRule.onNodeWithText("Steamed White Rice").assertIsDisplayed()

        composeRule.onNodeWithContentDescription("Mark favorite").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(true, toggledFavorite)
        composeRule.onNodeWithContentDescription("Remove favorite").assertIsDisplayed()

        composeRule.onNodeWithText("Log", substring = true).assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(sampleFood.id, loggedItem?.id)
    }

    @Test
    fun statisticsDateStepperAndChartsRenderLocalizedDatesAndPlurals() = withPinnedLocale(Locale.US) {
        val singleBucket = listOf(
            CalorieBucketPoint(
                startDateIso = "2026-12-28",
                endDateIso = "2026-12-28",
                avgKcal = 1950.0,
                totalKcal = 1950.0,
                goalKcal = 2000,
                loggedDaysCount = 1,
                totalDaysCount = 1,
                avgProteinG = 140.0,
                avgCarbsG = 210.0,
                avgFatG = 60.0,
                status = CalorieAdherenceStatus.ON_TARGET,
            ),
        )
        val mealItems = listOf(
            MealSlotBreakdownItem(MealSlot.BREAKFAST, 450.0, 450.0, 0.3f, entryCount = 1),
            MealSlotBreakdownItem(MealSlot.LUNCH, 1050.0, 1050.0, 0.7f, entryCount = 3),
        )
        val weightSummary = WeightTrendSummary(
            points = listOf(WeightChartPoint("2026-12-28", 0, 72.5, 72.5)),
            latestWeightKg = 72.5,
            latestWeightDateIso = "2026-12-28",
            periodStartWeightKg = 72.5,
            periodDeltaKg = 0.0,
            rollingAverageLatestKg = 72.5,
            minWeightKg = 72.5,
            maxWeightKg = 72.5,
            weighInCount = 1,
            observedWeeklyRateKg = null,
            plannedWeeklyRateKg = null,
            goalDirection = null,
        )

        composeRule.setContent {
            KcalioTheme(dynamicColor = false) {
                val palette = rememberChartPalette()
                val statsResources = rememberStatisticsScreenResources(chartPalette = palette)
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    DateRangeStepper(
                        startDateIso = "2026-12-22",
                        endDateIso = "2026-12-28",
                        canStepForward = false,
                        windowOffset = 0,
                        onPreviousWindow = {},
                        onNextWindow = {},
                        onResetToCurrentWindow = {},
                        resources = statsResources,
                    )
                    CalorieBarChart(
                        buckets = singleBucket,
                        palette = palette,
                        onOpenDiaryDate = {},
                    )
                    MacroStackedBarChart(
                        buckets = singleBucket,
                        palette = palette,
                    )
                    MealDistributionChart(
                        mealBreakdown = mealItems,
                        palette = palette,
                    )
                    WeightTrendChart(
                        weightTrend = weightSummary,
                        palette = palette,
                        onLogWeight = {},
                    )
                }
            }
        }

        composeRule.onNodeWithText("Dec 22 – Dec 28").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithContentDescription(
            "Calorie intake bar chart across 1 period.",
            substring = true,
        ).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithContentDescription(
            "Stacked macro intake bar chart across 1 period.",
            substring = true,
        ).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("1 entry", substring = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("3 entries", substring = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithContentDescription(
            "Body weight trend chart across 1 day.",
            substring = true,
        ).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun calorieBarChartMultiDayScrubRendersPluralLoggedDays() = withPinnedLocale(Locale.US) {
        val weeklyBuckets = listOf(
            CalorieBucketPoint(
                startDateIso = "2026-12-22",
                endDateIso = "2026-12-28",
                avgKcal = 1900.0,
                totalKcal = 5700.0,
                goalKcal = 2000,
                loggedDaysCount = 3,
                totalDaysCount = 7,
                avgProteinG = 140.0,
                avgCarbsG = 200.0,
                avgFatG = 60.0,
                status = CalorieAdherenceStatus.ON_TARGET,
            ),
        )

        composeRule.setContent {
            KcalioTheme(dynamicColor = false) {
                CalorieBarChart(
                    buckets = weeklyBuckets,
                    palette = rememberChartPalette(),
                    onOpenDiaryDate = {},
                )
            }
        }

        composeRule.onNodeWithContentDescription(
            "Calorie intake bar chart across 1 period.",
            substring = true,
        ).performClick()

        composeRule.onNodeWithText("3/7 days logged").assertIsDisplayed()
        composeRule.onNodeWithText("Dec 22 – Dec 28").assertIsDisplayed()
    }

    @Test
    fun goalCalculatorSheetAppliesSuggestedWeeksCtaAndSavesUpdatedGoal() = withPinnedLocale(Locale.US) {
        val today = LocalDate.of(2026, 12, 28)
        var savedInput: GoalCalculationInput? = null
        val aggressiveGoal = ActiveGoal(
            effectiveDateIso = today.toString(),
            goalMode = GoalMode.TIMEFRAME_PLAN,
            goalDirection = GoalDirection.LOSE,
            kcalTarget = 1275,
            proteinTargetG = 100,
            carbsTargetG = 120,
            fatTargetG = 40,
            targetWeightChangeKg = 5.0,
            timeframeWeeks = 4,
        )
        val profile = UserProfilePreferences(
            sex = Sex.MALE,
            ageYears = 28,
            heightCm = 175.0,
            activityLevel = ActivityLevel.MODERATE,
        )

        composeRule.setContent {
            KcalioTheme(dynamicColor = false) {
                GoalCalculatorContent(
                    activeGoal = aggressiveGoal,
                    profilePreferences = profile,
                    latestWeightKg = 75.0,
                    todayDate = today,
                    onDismiss = {},
                    onSave = { savedInput = it },
                )
            }
        }

        // Rapid weight loss (5 kg in 4 weeks = 1.25 kg/wk) triggers suggested weeks CTA
        composeRule.onNodeWithText("Jan 25, 2027", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("Use 5 weeks").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        // After applying 5 weeks, projected finish date moves 1 week later (Feb 1, 2027)
        composeRule.onNodeWithText("Feb 1, 2027", substring = true).assertIsDisplayed()

        composeRule.onNodeWithText("Save goal").performScrollTo().assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertNotNull(savedInput)
        val timeframeInput = savedInput as GoalCalculationInput.TimeframePlanInput
        assertEquals(5, timeframeInput.timeframeWeeks)
    }

    @Test
    fun aiEstimatorScreenRendersLocalizedDateAndDecodesExifRotatedThumbnail() = withPinnedLocale(Locale.US) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val jpegFile = File(context.cacheDir, "verify_estimator_thumb.jpg")
        try {
            // Asymmetric 4-quadrant marker: TL=RED, TR=GREEN, BL=BLUE, BR=YELLOW
            val bitmap = Bitmap.createBitmap(400, 200, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            val paint = Paint()
            paint.color = Color.RED
            canvas.drawRect(0f, 0f, 200f, 100f, paint)
            paint.color = Color.GREEN
            canvas.drawRect(200f, 0f, 400f, 100f, paint)
            paint.color = Color.BLUE
            canvas.drawRect(0f, 100f, 200f, 200f, paint)
            paint.color = Color.YELLOW
            canvas.drawRect(200f, 100f, 400f, 200f, paint)
            FileOutputStream(jpegFile).use { out ->
                assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 95, out))
            }
            bitmap.recycle()

            val exif = ExifInterface(jpegFile.absolutePath)
            exif.setAttribute(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_ROTATE_90.toString(),
            )
            exif.saveAttributes()

            val sampleDate = LocalDate.of(2026, 12, 28)
            composeRule.setContent {
                KcalioTheme(dynamicColor = false) {
                    AiEstimatorScreen(
                        uiState = AiEstimatorUiState(
                            targetDate = sampleDate,
                            mealSlot = MealSlot.LUNCH,
                            attachedImageUri = Uri.fromFile(jpegFile).toString(),
                        ),
                        onNavigateBack = {},
                        onOpenSettings = {},
                        onPromptTextChange = {},
                        onSelectMealSlot = {},
                        onPhotoPicked = {},
                        onPrepareCameraCapture = {},
                        onCameraCaptureResult = {},
                        onRemoveAttachedImage = {},
                        onEstimateMeal = {},
                        onOpenReviewSheet = {},
                        onDismissReviewSheet = {},
                        onToggleItemIncluded = { _, _ -> },
                        onUpdateItemName = { _, _ -> },
                        onUpdateItemGrams = { _, _ -> },
                        onUpdateItemNutrition = { _, _, _, _, _ -> },
                        onUpdateItemAssumptions = { _, _ -> },
                        onUpdateItemConfidence = { _, _ -> },
                        onToggleSaveToMyFoods = { _, _ -> },
                        onConfirmAndLog = {},
                        onConsumeConfirmedNavigationEvent = {},
                        onConfirmedLogged = {},
                    )
                }
            }

            composeRule.onNodeWithText("Mon, Dec 28 · Lunch").assertIsDisplayed()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithContentDescription("Attached meal photo preview")
                    .fetchSemanticsNodes()
                    .isNotEmpty()
            }
            val thumbNode = composeRule.onNodeWithContentDescription("Attached meal photo preview")
                .assertIsDisplayed()
            val bounds = thumbNode.getUnclippedBoundsInRoot()
            assertTrue("Expected positive preview width, got $bounds", bounds.right - bounds.left > 0.dp)
            assertTrue("Expected positive preview height, got $bounds", bounds.bottom - bounds.top > 0.dp)
        } finally {
            jpegFile.delete()
        }
    }

    @Test
    fun aiReviewConfirmSheetRendersLocalizedDateAndHandlesToggleAndConfirm() = withPinnedLocale(Locale.US) {
        val sampleDate = LocalDate.of(2026, 12, 28)
        var toggledEvent: Pair<String, Boolean>? = null
        var confirmedCount = 0
        val initialItems = listOf(
            ReviewMealItem(
                localId = "item-1",
                included = true,
                name = "Grilled Chicken Breast",
                estimatedGrams = 150.0,
                kcal = 248.0,
                proteinG = 46.5,
                carbsG = 0.0,
                fatG = 5.4,
            ),
        )

        composeRule.setContent {
            var items by remember { mutableStateOf(initialItems) }
            KcalioTheme(dynamicColor = false) {
                AiReviewConfirmSheetContent(
                    targetDate = sampleDate,
                    selectedMealSlot = MealSlot.DINNER,
                    items = items,
                    isConfirming = false,
                    confirmError = null,
                    onSelectMealSlot = {},
                    onToggleIncluded = { id, included ->
                        toggledEvent = id to included
                        items = items.map { if (it.localId == id) it.copy(included = included) else it }
                    },
                    onUpdateName = { _, _ -> },
                    onUpdateGrams = { _, _ -> },
                    onUpdateNutrition = { _, _, _, _, _ -> },
                    onUpdateAssumptions = { _, _ -> },
                    onUpdateConfidence = { _, _ -> },
                    onToggleSaveToMyFoods = { _, _ -> },
                    onConfirm = { confirmedCount += 1 },
                    onDismiss = {},
                )
            }
        }

        composeRule.onNodeWithText("Mon, Dec 28").assertIsDisplayed()
        composeRule.onNodeWithText("248 kcal").assertIsDisplayed()

        // Toggle checkbox off -> included total becomes 0 kcal
        val checkboxMatcher = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox)
        composeRule.onNode(checkboxMatcher).assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals("item-1" to false, toggledEvent)
        composeRule.onNodeWithText("0 kcal").assertIsDisplayed()

        // Toggle checkbox back on and confirm
        composeRule.onNode(checkboxMatcher).performClick()
        composeRule.waitForIdle()
        assertEquals("item-1" to true, toggledEvent)
        composeRule.onNodeWithText("248 kcal").assertIsDisplayed()

        composeRule.onNodeWithText("Confirm & Log").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(1, confirmedCount)
    }

    private fun withPinnedLocale(locale: Locale, block: () -> Unit) {
        val original = Locale.getDefault()
        Locale.setDefault(locale)
        try {
            block()
        } finally {
            Locale.setDefault(original)
        }
    }
}
