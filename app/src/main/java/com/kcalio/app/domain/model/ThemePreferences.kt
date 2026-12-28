package com.kcalio.app.domain.model

enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK,
}

enum class AppColorPalette {
    DYNAMIC,
    BOTANICAL_SAGE,
    TERRACOTTA_HARVEST,
    COASTAL_SLATE,
    PLUM_ORCHARD,
    ;

    fun effectivePalette(supportsDynamicColor: Boolean): AppColorPalette {
        return if (this == DYNAMIC && !supportsDynamicColor) {
            BOTANICAL_SAGE
        } else {
            this
        }
    }

    companion object {
        fun availablePalettes(supportsDynamicColor: Boolean): List<AppColorPalette> {
            return if (supportsDynamicColor) {
                entries
            } else {
                entries.filterNot { it == DYNAMIC }
            }
        }
    }
}

data class ThemePreferences(
    val mode: ThemeMode = ThemeMode.SYSTEM,
    val palette: AppColorPalette = AppColorPalette.DYNAMIC,
) {
    fun resolveDarkTheme(systemIsDark: Boolean): Boolean = when (mode) {
        ThemeMode.SYSTEM -> systemIsDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    fun effectivePalette(supportsDynamicColor: Boolean): AppColorPalette =
        palette.effectivePalette(supportsDynamicColor)
}
