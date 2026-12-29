package com.kcalio.app.ui.statistics.charts

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import com.kcalio.app.domain.model.CalorieAdherenceStatus
import com.kcalio.app.ui.theme.KcalioMacroColors
import com.kcalio.app.ui.theme.KcalioTheme

@Immutable
data class ChartPalette(
    val surface: Color,
    val surfaceContainerLowest: Color,
    val surfaceContainerLow: Color,
    val surfaceContainer: Color,
    val surfaceContainerHigh: Color,
    val surfaceContainerHighest: Color,
    val onSurface: Color,
    val onSurfaceVariant: Color,
    val outline: Color,
    val outlineVariant: Color,
    val primary: Color,
    val onPrimary: Color,
    val primaryContainer: Color,
    val onPrimaryContainer: Color,
    val secondary: Color,
    val onSecondary: Color,
    val secondaryContainer: Color,
    val onSecondaryContainer: Color,
    val tertiary: Color,
    val onTertiary: Color,
    val tertiaryContainer: Color,
    val onTertiaryContainer: Color,
    val error: Color,
    val onError: Color,
    val errorContainer: Color,
    val onErrorContainer: Color,
    val protein: Color,
    val onProtein: Color,
    val proteinContainer: Color,
    val onProteinContainer: Color,
    val carbs: Color,
    val onCarbs: Color,
    val carbsContainer: Color,
    val onCarbsContainer: Color,
    val fat: Color,
    val onFat: Color,
    val fatContainer: Color,
    val onFatContainer: Color,
) {
    fun calorieBarColor(status: CalorieAdherenceStatus): Color = when (status) {
        CalorieAdherenceStatus.ON_TARGET -> primary
        CalorieAdherenceStatus.UNDER_TARGET -> secondary
        CalorieAdherenceStatus.OVER_TARGET -> error
        CalorieAdherenceStatus.NO_GOAL -> outline
        CalorieAdherenceStatus.NO_DATA -> surfaceContainerHighest
    }

    companion object {
        fun fromTheme(
            colorScheme: ColorScheme,
            macroColors: KcalioMacroColors,
        ): ChartPalette = ChartPalette(
            surface = colorScheme.surface,
            surfaceContainerLowest = colorScheme.surfaceContainerLowest,
            surfaceContainerLow = colorScheme.surfaceContainerLow,
            surfaceContainer = colorScheme.surfaceContainer,
            surfaceContainerHigh = colorScheme.surfaceContainerHigh,
            surfaceContainerHighest = colorScheme.surfaceContainerHighest,
            onSurface = colorScheme.onSurface,
            onSurfaceVariant = colorScheme.onSurfaceVariant,
            outline = colorScheme.outline,
            outlineVariant = colorScheme.outlineVariant,
            primary = colorScheme.primary,
            onPrimary = colorScheme.onPrimary,
            primaryContainer = colorScheme.primaryContainer,
            onPrimaryContainer = colorScheme.onPrimaryContainer,
            secondary = colorScheme.secondary,
            onSecondary = colorScheme.onSecondary,
            secondaryContainer = colorScheme.secondaryContainer,
            onSecondaryContainer = colorScheme.onSecondaryContainer,
            tertiary = colorScheme.tertiary,
            onTertiary = colorScheme.onTertiary,
            tertiaryContainer = colorScheme.tertiaryContainer,
            onTertiaryContainer = colorScheme.onTertiaryContainer,
            error = colorScheme.error,
            onError = colorScheme.onError,
            errorContainer = colorScheme.errorContainer,
            onErrorContainer = colorScheme.onErrorContainer,
            protein = macroColors.protein.color,
            onProtein = macroColors.protein.onColor,
            proteinContainer = macroColors.protein.container,
            onProteinContainer = macroColors.protein.onContainer,
            carbs = macroColors.carbs.color,
            onCarbs = macroColors.carbs.onColor,
            carbsContainer = macroColors.carbs.container,
            onCarbsContainer = macroColors.carbs.onContainer,
            fat = macroColors.fat.color,
            onFat = macroColors.fat.onColor,
            fatContainer = macroColors.fat.container,
            onFatContainer = macroColors.fat.onContainer,
        )
    }
}

@Composable
fun rememberChartPalette(): ChartPalette {
    val colorScheme = MaterialTheme.colorScheme
    val macroColors = KcalioTheme.macroColors
    return remember(colorScheme, macroColors) {
        ChartPalette.fromTheme(
            colorScheme = colorScheme,
            macroColors = macroColors,
        )
    }
}
