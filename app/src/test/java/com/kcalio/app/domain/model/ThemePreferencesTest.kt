package com.kcalio.app.domain.model

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.kcalio.app.data.local.preferences.UserPreferencesStore
import com.kcalio.app.ui.theme.BotanicalSageDarkColorScheme
import com.kcalio.app.ui.theme.BotanicalSageLightColorScheme
import com.kcalio.app.ui.theme.CoastalSlateDarkColorScheme
import com.kcalio.app.ui.theme.CoastalSlateLightColorScheme
import com.kcalio.app.ui.theme.PlumOrchardDarkColorScheme
import com.kcalio.app.ui.theme.PlumOrchardLightColorScheme
import com.kcalio.app.ui.theme.TerracottaHarvestDarkColorScheme
import com.kcalio.app.ui.theme.TerracottaHarvestLightColorScheme
import com.kcalio.app.ui.theme.resolveKcalioColorScheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ThemePreferencesTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun resolveDarkTheme_honorsSystemLightAndDarkOverrides() {
        val system = ThemePreferences(mode = ThemeMode.SYSTEM)
        assertFalse(system.resolveDarkTheme(systemIsDark = false))
        assertTrue(system.resolveDarkTheme(systemIsDark = true))

        val light = ThemePreferences(mode = ThemeMode.LIGHT)
        assertFalse(light.resolveDarkTheme(systemIsDark = false))
        assertFalse(light.resolveDarkTheme(systemIsDark = true))

        val dark = ThemePreferences(mode = ThemeMode.DARK)
        assertTrue(dark.resolveDarkTheme(systemIsDark = false))
        assertTrue(dark.resolveDarkTheme(systemIsDark = true))
    }

    @Test
    fun effectivePaletteAndAvailablePalettes_fallbackGracefullyWithoutDynamicColor() {
        assertEquals(
            AppColorPalette.DYNAMIC,
            AppColorPalette.DYNAMIC.effectivePalette(supportsDynamicColor = true),
        )
        assertEquals(
            AppColorPalette.BOTANICAL_SAGE,
            AppColorPalette.DYNAMIC.effectivePalette(supportsDynamicColor = false),
        )
        assertEquals(
            AppColorPalette.TERRACOTTA_HARVEST,
            AppColorPalette.TERRACOTTA_HARVEST.effectivePalette(supportsDynamicColor = false),
        )

        val withDynamic = AppColorPalette.availablePalettes(supportsDynamicColor = true)
        assertTrue(AppColorPalette.DYNAMIC in withDynamic)
        assertEquals(AppColorPalette.entries.size, withDynamic.size)

        val withoutDynamic = AppColorPalette.availablePalettes(supportsDynamicColor = false)
        assertFalse(AppColorPalette.DYNAMIC in withoutDynamic)
        assertEquals(AppColorPalette.entries.size - 1, withoutDynamic.size)
    }

    @Test
    fun resolveKcalioColorScheme_matchesExpectedSchemesAndFallsBackForDynamicWithoutContext() {
        val expectedSchemes = listOf(
            Triple(AppColorPalette.BOTANICAL_SAGE, BotanicalSageLightColorScheme, BotanicalSageDarkColorScheme),
            Triple(AppColorPalette.TERRACOTTA_HARVEST, TerracottaHarvestLightColorScheme, TerracottaHarvestDarkColorScheme),
            Triple(AppColorPalette.COASTAL_SLATE, CoastalSlateLightColorScheme, CoastalSlateDarkColorScheme),
            Triple(AppColorPalette.PLUM_ORCHARD, PlumOrchardLightColorScheme, PlumOrchardDarkColorScheme),
        )

        expectedSchemes.forEach { (palette, expectedLight, expectedDark) ->
            val light = resolveKcalioColorScheme(palette = palette, darkTheme = false, context = null)
            val dark = resolveKcalioColorScheme(palette = palette, darkTheme = true, context = null)

            assertEquals("$palette light primary", expectedLight.primary, light.primary)
            assertEquals("$palette light surface", expectedLight.surface, light.surface)
            assertEquals("$palette light primaryContainer", expectedLight.primaryContainer, light.primaryContainer)
            assertEquals("$palette light tertiary", expectedLight.tertiary, light.tertiary)

            assertEquals("$palette dark primary", expectedDark.primary, dark.primary)
            assertEquals("$palette dark surface", expectedDark.surface, dark.surface)
            assertEquals("$palette dark primaryContainer", expectedDark.primaryContainer, dark.primaryContainer)
            assertEquals("$palette dark tertiary", expectedDark.tertiary, dark.tertiary)
        }

        // DYNAMIC with context == null falls back to Botanical Sage (Theme.kt:48-54)
        val dynamicLightFallback = resolveKcalioColorScheme(
            palette = AppColorPalette.DYNAMIC,
            darkTheme = false,
            context = null,
        )
        val dynamicDarkFallback = resolveKcalioColorScheme(
            palette = AppColorPalette.DYNAMIC,
            darkTheme = true,
            context = null,
        )
        assertEquals(BotanicalSageLightColorScheme.primary, dynamicLightFallback.primary)
        assertEquals(BotanicalSageLightColorScheme.surface, dynamicLightFallback.surface)
        assertEquals(BotanicalSageDarkColorScheme.primary, dynamicDarkFallback.primary)
        assertEquals(BotanicalSageDarkColorScheme.surface, dynamicDarkFallback.surface)
    }

    @Test
    fun userPreferencesStore_persistsAndRestoresThemeModeAndColorPalette() = runBlocking {
        val prefsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val dataStore = PreferenceDataStoreFactory.create(
            scope = prefsScope,
            produceFile = { File(tempFolder.newFolder(), "theme_prefs.preferences_pb") },
        )
        val store = UserPreferencesStore(dataStore)
        try {
            assertEquals(
                ThemePreferences(mode = ThemeMode.SYSTEM, palette = AppColorPalette.DYNAMIC),
                store.getThemePreferences(),
            )

            store.setThemeMode(ThemeMode.DARK)
            store.setColorPalette(AppColorPalette.TERRACOTTA_HARVEST)
            assertEquals(
                ThemePreferences(mode = ThemeMode.DARK, palette = AppColorPalette.TERRACOTTA_HARVEST),
                store.getThemePreferences(),
            )

            store.setThemeMode(ThemeMode.LIGHT)
            store.setColorPalette(AppColorPalette.PLUM_ORCHARD)
            assertEquals(
                ThemePreferences(mode = ThemeMode.LIGHT, palette = AppColorPalette.PLUM_ORCHARD),
                store.getThemePreferences(),
            )
        } finally {
            prefsScope.coroutineContext.job.cancelAndJoin()
        }
    }
}
