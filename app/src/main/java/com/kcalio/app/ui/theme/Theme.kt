package com.kcalio.app.ui.theme

import android.content.Context
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import com.kcalio.app.domain.model.AppColorPalette
import com.kcalio.app.domain.model.ThemePreferences

val LocalKcalioMacroColors = staticCompositionLocalOf { LightMacroColors }
val LocalKcalioDarkTheme = staticCompositionLocalOf { false }

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private val KcalioMotionScheme = MotionScheme.expressive()

object KcalioTheme {
    val macroColors: KcalioMacroColors
        @Composable
        @ReadOnlyComposable
        get() = LocalKcalioMacroColors.current

    val isDark: Boolean
        @Composable
        @ReadOnlyComposable
        get() = LocalKcalioDarkTheme.current
}

fun supportsDynamicColor(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

fun resolveKcalioColorScheme(
    palette: AppColorPalette,
    darkTheme: Boolean,
    context: Context? = null,
): ColorScheme {
    val effectivePalette = palette.effectivePalette(supportsDynamicColor = context != null && supportsDynamicColor())
    return when (effectivePalette) {
        AppColorPalette.DYNAMIC -> {
            if (context != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            } else {
                if (darkTheme) BotanicalSageDarkColorScheme else BotanicalSageLightColorScheme
            }
        }

        AppColorPalette.BOTANICAL_SAGE -> {
            if (darkTheme) BotanicalSageDarkColorScheme else BotanicalSageLightColorScheme
        }

        AppColorPalette.TERRACOTTA_HARVEST -> {
            if (darkTheme) TerracottaHarvestDarkColorScheme else TerracottaHarvestLightColorScheme
        }

        AppColorPalette.COASTAL_SLATE -> {
            if (darkTheme) CoastalSlateDarkColorScheme else CoastalSlateLightColorScheme
        }

        AppColorPalette.PLUM_ORCHARD -> {
            if (darkTheme) PlumOrchardDarkColorScheme else PlumOrchardLightColorScheme
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun KcalioTheme(
    themePreferences: ThemePreferences,
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val darkTheme = themePreferences.resolveDarkTheme(systemDark)
    KcalioTheme(
        darkTheme = darkTheme,
        palette = themePreferences.palette,
        content = content,
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun KcalioTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    palette: AppColorPalette = if (dynamicColor) AppColorPalette.DYNAMIC else AppColorPalette.BOTANICAL_SAGE,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val colorScheme = remember(palette, darkTheme, context) {
        resolveKcalioColorScheme(
            palette = palette,
            darkTheme = darkTheme,
            context = context,
        )
    }

    val macroColors = if (darkTheme) DarkMacroColors else LightMacroColors

    CompositionLocalProvider(
        LocalKcalioMacroColors provides macroColors,
        LocalKcalioDarkTheme provides darkTheme,
    ) {
        MaterialExpressiveTheme(
            colorScheme = colorScheme,
            motionScheme = KcalioMotionScheme,
            typography = KcalioTypography,
            content = content,
        )
    }
}
