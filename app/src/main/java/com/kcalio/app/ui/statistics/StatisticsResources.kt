package com.kcalio.app.ui.statistics

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import com.kcalio.app.R
import com.kcalio.app.ui.statistics.charts.ChartPalette
import com.kcalio.app.ui.statistics.charts.rememberChartPalette
import com.kcalio.app.ui.theme.DataNumeralMediumStyle
import com.kcalio.app.ui.theme.DataNumeralSmallStyle
import com.kcalio.app.ui.theme.DataNumeralTitleStyle
import com.kcalio.app.ui.theme.HeroKcalNumeralStyle

internal class StatisticsScreenResources(
    val chartPalette: ChartPalette,
    val settingsPainter: Painter,
    val chevronLeftPainter: Painter,
    val chevronRightPainter: Painter,
    val todayPainter: Painter,
    val firePainter: Painter,
    val checkPainter: Painter,
    val monitorWeightPainter: Painter,
    val nutritionPainter: Painter,
    val starPainter: Painter,
    val trendingUpPainter: Painter,
    val trendingDownPainter: Painter,
    val trendingFlatPainter: Painter,
    val diaryNavPainter: Painter,
    val closePainter: Painter,
    val breakfastPainter: Painter,
    val lunchPainter: Painter,
    val dinnerPainter: Painter,
    val gemShape: Shape,
    val cloverShape: Shape,
    val sunnyShape: Shape,
    val cookie4Shape: Shape,
    val archShape: Shape,
    val cookie7Shape: Shape,
    val surfaceColor: Color,
    val surfaceContainerLowestColor: Color,
    val surfaceContainerLowColor: Color,
    val surfaceContainerColor: Color,
    val surfaceContainerHighColor: Color,
    val surfaceContainerHighestColor: Color,
    val outlineVariantColor: Color,
    val onSurfaceColor: Color,
    val onSurfaceVariantColor: Color,
    val primaryColor: Color,
    val onPrimaryColor: Color,
    val primaryContainerColor: Color,
    val onPrimaryContainerColor: Color,
    val secondaryColor: Color,
    val onSecondaryColor: Color,
    val secondaryContainerColor: Color,
    val onSecondaryContainerColor: Color,
    val tertiaryColor: Color,
    val tertiaryContainerColor: Color,
    val onTertiaryContainerColor: Color,
    val errorColor: Color,
    val errorContainerColor: Color,
    val onErrorContainerColor: Color,
    val topBarTitleStyle: TextStyle,
    val timeframeSelectedStyle: TextStyle,
    val timeframeUnselectedStyle: TextStyle,
    val dateStepperStyle: TextStyle,
    val heroKickerStyle: TextStyle,
    val heroKcalStyle: TextStyle,
    val heroUnitStyle: TextStyle,
    val heroStatusStyle: TextStyle,
    val metricLabelStyle: TextStyle,
    val metricValueStyle: TextStyle,
    val sectionHeadingStyle: TextStyle,
    val foodNameStyle: TextStyle,
    val foodMetaStyle: TextStyle,
    val foodCountStyle: TextStyle,
    val foodTotalKcalStyle: TextStyle,
    val emptyTitleStyle: TextStyle,
    val emptyBodyStyle: TextStyle,
    val chartAxisLabelStyle: TextStyle,
    val chartLegendTextStyle: TextStyle,
    val chartTitleStyle: TextStyle,
    val chartSubtitleStyle: TextStyle,
    val chartBodyStyle: TextStyle,
    val chartNumeralMediumStyle: TextStyle,
    val chartNumeralSmallStyle: TextStyle,
    val chartScrubTitleStyle: TextStyle,
    val chartScrubSubtitleStyle: TextStyle,
    val weightTileValueStyle: TextStyle,
    val weightTileLabelStyle: TextStyle,
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun rememberStatisticsScreenResources(
    colorScheme: ColorScheme = MaterialTheme.colorScheme,
    typography: Typography = MaterialTheme.typography,
    chartPalette: ChartPalette = rememberChartPalette(),
): StatisticsScreenResources {
    val gemShape = MaterialShapes.Gem.toShape()
    val cloverShape = MaterialShapes.Clover4Leaf.toShape()
    val sunnyShape = MaterialShapes.Sunny.toShape()
    val cookie4Shape = MaterialShapes.Cookie4Sided.toShape()
    val archShape = MaterialShapes.Arch.toShape()
    val cookie7Shape = MaterialShapes.Cookie7Sided.toShape()

    val settingsPainter = painterResource(R.drawable.ic_settings)
    val chevronLeftPainter = painterResource(R.drawable.ic_chevron_left)
    val chevronRightPainter = painterResource(R.drawable.ic_chevron_right)
    val todayPainter = painterResource(R.drawable.ic_today)
    val firePainter = painterResource(R.drawable.ic_local_fire_department)
    val checkPainter = painterResource(R.drawable.ic_check)
    val monitorWeightPainter = painterResource(R.drawable.ic_monitor_weight)
    val nutritionPainter = painterResource(R.drawable.ic_nutrition)
    val starPainter = painterResource(R.drawable.ic_star_filled)
    val trendingUpPainter = painterResource(R.drawable.ic_trending_up)
    val trendingDownPainter = painterResource(R.drawable.ic_trending_down)
    val trendingFlatPainter = painterResource(R.drawable.ic_trending_flat)
    val diaryNavPainter = painterResource(R.drawable.ic_nav_diary)
    val closePainter = painterResource(R.drawable.ic_close)
    val breakfastPainter = painterResource(R.drawable.ic_bakery_dining)
    val lunchPainter = painterResource(R.drawable.ic_lunch_dining)
    val dinnerPainter = painterResource(R.drawable.ic_dinner_dining)

    return remember(
        chartPalette,
        colorScheme,
        typography,
        gemShape,
        cloverShape,
        sunnyShape,
        cookie4Shape,
        archShape,
        cookie7Shape,
        settingsPainter,
        chevronLeftPainter,
        chevronRightPainter,
        todayPainter,
        firePainter,
        checkPainter,
        monitorWeightPainter,
        nutritionPainter,
        starPainter,
        trendingUpPainter,
        trendingDownPainter,
        trendingFlatPainter,
        diaryNavPainter,
        closePainter,
        breakfastPainter,
        lunchPainter,
        dinnerPainter,
    ) {
        val onSurfaceNumeralMedium = DataNumeralMediumStyle.copy(color = colorScheme.onSurface)
        val onSurfaceVariantNumeralSmall = DataNumeralSmallStyle.copy(color = colorScheme.onSurfaceVariant)
        val onSurfaceNumeralTitle = DataNumeralTitleStyle.copy(color = colorScheme.onSurface)
        val onSurfaceVariantLabelSmall = typography.labelSmall.copy(color = colorScheme.onSurfaceVariant)
        StatisticsScreenResources(
            chartPalette = chartPalette,
            settingsPainter = settingsPainter,
            chevronLeftPainter = chevronLeftPainter,
            chevronRightPainter = chevronRightPainter,
            todayPainter = todayPainter,
            firePainter = firePainter,
            checkPainter = checkPainter,
            monitorWeightPainter = monitorWeightPainter,
            nutritionPainter = nutritionPainter,
            starPainter = starPainter,
            trendingUpPainter = trendingUpPainter,
            trendingDownPainter = trendingDownPainter,
            trendingFlatPainter = trendingFlatPainter,
            diaryNavPainter = diaryNavPainter,
            closePainter = closePainter,
            breakfastPainter = breakfastPainter,
            lunchPainter = lunchPainter,
            dinnerPainter = dinnerPainter,
            gemShape = gemShape,
            cloverShape = cloverShape,
            sunnyShape = sunnyShape,
            cookie4Shape = cookie4Shape,
            archShape = archShape,
            cookie7Shape = cookie7Shape,
            surfaceColor = colorScheme.surface,
            surfaceContainerLowestColor = colorScheme.surfaceContainerLowest,
            surfaceContainerLowColor = colorScheme.surfaceContainerLow,
            surfaceContainerColor = colorScheme.surfaceContainer,
            surfaceContainerHighColor = colorScheme.surfaceContainerHigh,
            surfaceContainerHighestColor = colorScheme.surfaceContainerHighest,
            outlineVariantColor = colorScheme.outlineVariant,
            onSurfaceColor = colorScheme.onSurface,
            onSurfaceVariantColor = colorScheme.onSurfaceVariant,
            primaryColor = colorScheme.primary,
            onPrimaryColor = colorScheme.onPrimary,
            primaryContainerColor = colorScheme.primaryContainer,
            onPrimaryContainerColor = colorScheme.onPrimaryContainer,
            secondaryColor = colorScheme.secondary,
            onSecondaryColor = colorScheme.onSecondary,
            secondaryContainerColor = colorScheme.secondaryContainer,
            onSecondaryContainerColor = colorScheme.onSecondaryContainer,
            tertiaryColor = colorScheme.tertiary,
            tertiaryContainerColor = colorScheme.tertiaryContainer,
            onTertiaryContainerColor = colorScheme.onTertiaryContainer,
            errorColor = colorScheme.error,
            errorContainerColor = colorScheme.errorContainer,
            onErrorContainerColor = colorScheme.onErrorContainer,
            topBarTitleStyle = typography.headlineMedium.copy(color = colorScheme.onSurface),
            timeframeSelectedStyle = typography.labelLargeEmphasized,
            timeframeUnselectedStyle = typography.labelLarge,
            dateStepperStyle = typography.titleSmallEmphasized.copy(
                color = colorScheme.onSurface,
                textAlign = TextAlign.Center,
            ),
            heroKickerStyle = typography.labelLargeEmphasized.copy(color = colorScheme.onPrimaryContainer),
            heroKcalStyle = HeroKcalNumeralStyle.copy(color = colorScheme.onPrimaryContainer),
            heroUnitStyle = typography.titleMedium.copy(color = colorScheme.onPrimaryContainer),
            heroStatusStyle = typography.bodyMediumEmphasized.copy(color = colorScheme.onPrimaryContainer),
            metricLabelStyle = typography.labelMedium.copy(color = colorScheme.onSurfaceVariant),
            metricValueStyle = onSurfaceNumeralTitle,
            sectionHeadingStyle = typography.titleMediumEmphasized.copy(color = colorScheme.onSurface),
            foodNameStyle = typography.bodyLarge.copy(color = colorScheme.onSurface),
            foodMetaStyle = onSurfaceVariantNumeralSmall,
            foodCountStyle = DataNumeralMediumStyle.copy(color = colorScheme.onSecondaryContainer),
            foodTotalKcalStyle = onSurfaceNumeralMedium,
            emptyTitleStyle = typography.titleMediumEmphasized.copy(color = colorScheme.onSurface),
            emptyBodyStyle = typography.bodyMedium.copy(color = colorScheme.onSurfaceVariant),
            chartAxisLabelStyle = onSurfaceVariantNumeralSmall,
            chartLegendTextStyle = onSurfaceVariantNumeralSmall,
            chartTitleStyle = typography.titleMediumEmphasized.copy(color = colorScheme.onSurface),
            chartSubtitleStyle = typography.bodySmall.copy(color = colorScheme.onSurfaceVariant),
            chartBodyStyle = typography.bodyMedium.copy(color = colorScheme.onSurface),
            chartNumeralMediumStyle = onSurfaceNumeralMedium,
            chartNumeralSmallStyle = DataNumeralSmallStyle.copy(color = colorScheme.onSurface),
            chartScrubTitleStyle = typography.labelLarge.copy(color = colorScheme.onSurface),
            chartScrubSubtitleStyle = onSurfaceVariantLabelSmall,
            weightTileValueStyle = onSurfaceNumeralTitle,
            weightTileLabelStyle = onSurfaceVariantLabelSmall,
        )
    }
}

internal val LocalStatisticsScreenResources =
    staticCompositionLocalOf<StatisticsScreenResources?> { null }

@Composable
internal fun ProvideStatisticsScreenResources(
    content: @Composable () -> Unit,
) {
    val resources = rememberStatisticsScreenResources()
    CompositionLocalProvider(
        LocalStatisticsScreenResources provides resources,
        content = content,
    )
}
