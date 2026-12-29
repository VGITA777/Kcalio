package com.kcalio.app.ui

import android.content.ComponentName
import android.content.res.Configuration
import android.graphics.drawable.AdaptiveIconDrawable
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.kcalio.app.MainActivity
import com.kcalio.app.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Locale

@RunWith(AndroidJUnit4::class)
class AppResourcesInstrumentedTest {

    @Test
    fun manifestLabelAndAdaptiveLauncherIconResolveCorrectly() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val pm = context.packageManager

        val activityInfo = pm.getActivityInfo(
            ComponentName(context.packageName, MainActivity::class.java.name),
            0,
        )
        assertEquals("Kcalio", activityInfo.loadLabel(pm).toString())

        val appIcon = pm.getApplicationIcon(context.packageName)
        assertTrue(
            "Expected AdaptiveIconDrawable from mipmap-anydpi, got ${appIcon::class.java.name}",
            appIcon is AdaptiveIconDrawable,
        )
    }

    @Test
    fun pluralResourcesFormatSingularAndPluralCorrectly() {
        val baseContext = InstrumentationRegistry.getInstrumentation().targetContext
        val previousLocale = Locale.getDefault()
        Locale.setDefault(Locale.US)
        try {
            val usConfig = Configuration(baseContext.resources.configuration).apply {
                setLocale(Locale.US)
            }
            val res = baseContext.createConfigurationContext(usConfig).resources

            assertEquals("Use 1 week", res.getQuantityString(R.plurals.goal_warning_use_weeks_cta, 1, 1))
            assertEquals("Use 12 weeks", res.getQuantityString(R.plurals.goal_warning_use_weeks_cta, 12, 12))

            assertEquals("1/1 day logged", res.getQuantityString(R.plurals.stats_scrub_logged_days_format, 1, 1, 1))
            assertEquals("3/7 days logged", res.getQuantityString(R.plurals.stats_scrub_logged_days_format, 7, 3, 7))

            assertEquals(
                "Calorie intake bar chart across 1 period. Swipe or use accessibility actions to inspect individual periods.",
                res.getQuantityString(R.plurals.stats_calorie_chart_cd, 1, 1),
            )
            assertEquals(
                "Calorie intake bar chart across 7 periods. Swipe or use accessibility actions to inspect individual periods.",
                res.getQuantityString(R.plurals.stats_calorie_chart_cd, 7, 7),
            )

            assertEquals(
                "Body weight trend chart across 1 day. Use accessibility actions to inspect daily weight and rolling averages.",
                res.getQuantityString(R.plurals.stats_weight_chart_cd, 1, 1),
            )
            assertEquals(
                "Body weight trend chart across 30 days. Use accessibility actions to inspect daily weight and rolling averages.",
                res.getQuantityString(R.plurals.stats_weight_chart_cd, 30, 30),
            )

            assertEquals(
                "Stacked macro intake bar chart across 1 period.",
                res.getQuantityString(R.plurals.stats_macro_chart_cd, 1, 1),
            )
            assertEquals(
                "Stacked macro intake bar chart across 4 periods.",
                res.getQuantityString(R.plurals.stats_macro_chart_cd, 4, 4),
            )

            assertEquals("0 entries", res.getQuantityString(R.plurals.stats_meal_entries, 0, 0))
            assertEquals("1 entry", res.getQuantityString(R.plurals.stats_meal_entries, 1, 1))
            assertEquals("5 entries", res.getQuantityString(R.plurals.stats_meal_entries, 5, 5))
        } finally {
            Locale.setDefault(previousLocale)
        }
    }
}
