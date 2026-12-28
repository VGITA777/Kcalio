package com.kcalio.app.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

// Sage / Botanical & Terracotta Nutrition Palette (Light)
val SagePrimaryLight = Color(0xFF266748)
val OnSagePrimaryLight = Color(0xFFFFFFFF)
val SagePrimaryContainerLight = Color(0xFFACF2C8)
val OnSagePrimaryContainerLight = Color(0xFF002112)

val WarmMossSecondaryLight = Color(0xFF4D6355)
val OnWarmMossSecondaryLight = Color(0xFFFFFFFF)
val WarmMossSecondaryContainerLight = Color(0xFFD0E8D7)
val OnWarmMossSecondaryContainerLight = Color(0xFF0A1F14)

val TerracottaTertiaryLight = Color(0xFF944B21)
val OnTerracottaTertiaryLight = Color(0xFFFFFFFF)
val TerracottaTertiaryContainerLight = Color(0xFFFFDBC9)
val OnTerracottaTertiaryContainerLight = Color(0xFF341100)

val ErrorLight = Color(0xFFBA1A1A)
val OnErrorLight = Color(0xFFFFFFFF)
val ErrorContainerLight = Color(0xFFFFDAD6)
val OnErrorContainerLight = Color(0xFF410002)

val BackgroundLight = Color(0xFFF6F8F3)
val OnBackgroundLight = Color(0xFF171D19)
val SurfaceLight = Color(0xFFF6F8F3)
val OnSurfaceLight = Color(0xFF171D19)
val SurfaceVariantLight = Color(0xFFDCE5DC)
val OnSurfaceVariantLight = Color(0xFF404942)
val OutlineLight = Color(0xFF707971)
val OutlineVariantLight = Color(0xFFC0C9C0)
val InverseSurfaceLight = Color(0xFF2C322D)
val InverseOnSurfaceLight = Color(0xFFEDF2EB)
val InversePrimaryLight = Color(0xFF91D5AD)

val SurfaceDimLight = Color(0xFFD6DBD4)
val SurfaceBrightLight = Color(0xFFF6F8F3)
val SurfaceContainerLowestLight = Color(0xFFFFFFFF)
val SurfaceContainerLowLight = Color(0xFFF0F4ED)
val SurfaceContainerLight = Color(0xFFEAEFE8)
val SurfaceContainerHighLight = Color(0xFFE4E9E2)
val SurfaceContainerHighestLight = Color(0xFFDFE4DC)

// Sage / Botanical & Terracotta Nutrition Palette (Dark)
val SagePrimaryDark = Color(0xFF91D5AD)
val OnSagePrimaryDark = Color(0xFF003821)
val SagePrimaryContainerDark = Color(0xFF035232)
val OnSagePrimaryContainerDark = Color(0xFFACF2C8)

val WarmMossSecondaryDark = Color(0xFFB4CCBC)
val OnWarmMossSecondaryDark = Color(0xFF203528)
val WarmMossSecondaryContainerDark = Color(0xFF364B3E)
val OnWarmMossSecondaryContainerDark = Color(0xFFD0E8D7)

val TerracottaTertiaryDark = Color(0xFFFFB68D)
val OnTerracottaTertiaryDark = Color(0xFF552100)
val TerracottaTertiaryContainerDark = Color(0xFF76340C)
val OnTerracottaTertiaryContainerDark = Color(0xFFFFDBC9)

val ErrorDark = Color(0xFFFFB4AB)
val OnErrorDark = Color(0xFF690005)
val ErrorContainerDark = Color(0xFF93000A)
val OnErrorContainerDark = Color(0xFFFFDAD6)

val BackgroundDark = Color(0xFF101511)
val OnBackgroundDark = Color(0xFFDFE4DC)
val SurfaceDark = Color(0xFF101511)
val OnSurfaceDark = Color(0xFFDFE4DC)
val SurfaceVariantDark = Color(0xFF404942)
val OnSurfaceVariantDark = Color(0xFFC0C9C0)
val OutlineDark = Color(0xFF8A938B)
val OutlineVariantDark = Color(0xFF404942)
val InverseSurfaceDark = Color(0xFFDFE4DC)
val InverseOnSurfaceDark = Color(0xFF2C322D)
val InversePrimaryDark = Color(0xFF266748)

val SurfaceDimDark = Color(0xFF101511)
val SurfaceBrightDark = Color(0xFF353A36)
val SurfaceContainerLowestDark = Color(0xFF0B0F0C)
val SurfaceContainerLowDark = Color(0xFF171D19)
val SurfaceContainerDark = Color(0xFF1B211D)
val SurfaceContainerHighDark = Color(0xFF262B27)
val SurfaceContainerHighestDark = Color(0xFF313632)

// Curated Brand Color Schemes (TonalSpot neutral surfaces, verified >= 4.5:1 text contrast)
internal val BotanicalSageLightColorScheme: ColorScheme = lightColorScheme(
    primary = SagePrimaryLight,
    onPrimary = OnSagePrimaryLight,
    primaryContainer = SagePrimaryContainerLight,
    onPrimaryContainer = OnSagePrimaryContainerLight,
    secondary = WarmMossSecondaryLight,
    onSecondary = OnWarmMossSecondaryLight,
    secondaryContainer = WarmMossSecondaryContainerLight,
    onSecondaryContainer = OnWarmMossSecondaryContainerLight,
    tertiary = TerracottaTertiaryLight,
    onTertiary = OnTerracottaTertiaryLight,
    tertiaryContainer = TerracottaTertiaryContainerLight,
    onTertiaryContainer = OnTerracottaTertiaryContainerLight,
    error = ErrorLight,
    onError = OnErrorLight,
    errorContainer = ErrorContainerLight,
    onErrorContainer = OnErrorContainerLight,
    background = BackgroundLight,
    onBackground = OnBackgroundLight,
    surface = SurfaceLight,
    onSurface = OnSurfaceLight,
    surfaceVariant = SurfaceVariantLight,
    onSurfaceVariant = OnSurfaceVariantLight,
    outline = OutlineLight,
    outlineVariant = OutlineVariantLight,
    inverseSurface = InverseSurfaceLight,
    inverseOnSurface = InverseOnSurfaceLight,
    inversePrimary = InversePrimaryLight,
    surfaceDim = SurfaceDimLight,
    surfaceBright = SurfaceBrightLight,
    surfaceContainerLowest = SurfaceContainerLowestLight,
    surfaceContainerLow = SurfaceContainerLowLight,
    surfaceContainer = SurfaceContainerLight,
    surfaceContainerHigh = SurfaceContainerHighLight,
    surfaceContainerHighest = SurfaceContainerHighestLight,
)

internal val BotanicalSageDarkColorScheme: ColorScheme = darkColorScheme(
    primary = SagePrimaryDark,
    onPrimary = OnSagePrimaryDark,
    primaryContainer = SagePrimaryContainerDark,
    onPrimaryContainer = OnSagePrimaryContainerDark,
    secondary = WarmMossSecondaryDark,
    onSecondary = OnWarmMossSecondaryDark,
    secondaryContainer = WarmMossSecondaryContainerDark,
    onSecondaryContainer = OnWarmMossSecondaryContainerDark,
    tertiary = TerracottaTertiaryDark,
    onTertiary = OnTerracottaTertiaryDark,
    tertiaryContainer = TerracottaTertiaryContainerDark,
    onTertiaryContainer = OnTerracottaTertiaryContainerDark,
    error = ErrorDark,
    onError = OnErrorDark,
    errorContainer = ErrorContainerDark,
    onErrorContainer = OnErrorContainerDark,
    background = BackgroundDark,
    onBackground = OnBackgroundDark,
    surface = SurfaceDark,
    onSurface = OnSurfaceDark,
    surfaceVariant = SurfaceVariantDark,
    onSurfaceVariant = OnSurfaceVariantDark,
    outline = OutlineDark,
    outlineVariant = OutlineVariantDark,
    inverseSurface = InverseSurfaceDark,
    inverseOnSurface = InverseOnSurfaceDark,
    inversePrimary = InversePrimaryDark,
    surfaceDim = SurfaceDimDark,
    surfaceBright = SurfaceBrightDark,
    surfaceContainerLowest = SurfaceContainerLowestDark,
    surfaceContainerLow = SurfaceContainerLowDark,
    surfaceContainer = SurfaceContainerDark,
    surfaceContainerHigh = SurfaceContainerHighDark,
    surfaceContainerHighest = SurfaceContainerHighestDark,
)

// Terracotta Harvest Palette (Warm clay primary + warm umber secondary + botanical sage tertiary)
internal val TerracottaHarvestLightColorScheme: ColorScheme = lightColorScheme(
    primary = Color(0xFF98471D),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFFFDBC9),
    onPrimaryContainer = Color(0xFF361000),
    secondary = Color(0xFF765848),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFF6DDD0),
    onSecondaryContainer = Color(0xFF2B160B),
    tertiary = Color(0xFF3A6748),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFBCEEC7),
    onTertiaryContainer = Color(0xFF00210E),
    error = ErrorLight,
    onError = OnErrorLight,
    errorContainer = ErrorContainerLight,
    onErrorContainer = OnErrorContainerLight,
    background = Color(0xFFFFF8F5),
    onBackground = Color(0xFF221A16),
    surface = Color(0xFFFFF8F5),
    onSurface = Color(0xFF221A16),
    surfaceVariant = Color(0xFFF2DFD6),
    onSurfaceVariant = Color(0xFF52443D),
    outline = Color(0xFF84746C),
    outlineVariant = Color(0xFFD7C2B9),
    inverseSurface = Color(0xFF382E2A),
    inverseOnSurface = Color(0xFFFEEDE6),
    inversePrimary = Color(0xFFFFB692),
    surfaceDim = Color(0xFFE7D7D0),
    surfaceBright = Color(0xFFFFF8F5),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFEF1EB),
    surfaceContainer = Color(0xFFF8EBE5),
    surfaceContainerHigh = Color(0xFFF2E5DF),
    surfaceContainerHighest = Color(0xFFECE0D9),
)

internal val TerracottaHarvestDarkColorScheme: ColorScheme = darkColorScheme(
    primary = Color(0xFFFFB692),
    onPrimary = Color(0xFF562000),
    primaryContainer = Color(0xFF793007),
    onPrimaryContainer = Color(0xFFFFDBC9),
    secondary = Color(0xFFE6BEAC),
    onSecondary = Color(0xFF432B1E),
    secondaryContainer = Color(0xFF5C4032),
    onSecondaryContainer = Color(0xFFFFDBC9),
    tertiary = Color(0xFFA0D2AC),
    onTertiary = Color(0xFF08381E),
    tertiaryContainer = Color(0xFF224F32),
    onTertiaryContainer = Color(0xFFBCEEC7),
    error = ErrorDark,
    onError = OnErrorDark,
    errorContainer = ErrorContainerDark,
    onErrorContainer = OnErrorContainerDark,
    background = Color(0xFF1A120E),
    onBackground = Color(0xFFF0DFD8),
    surface = Color(0xFF1A120E),
    onSurface = Color(0xFFF0DFD8),
    surfaceVariant = Color(0xFF52443D),
    onSurfaceVariant = Color(0xFFD7C2B9),
    outline = Color(0xFF9F8D84),
    outlineVariant = Color(0xFF52443D),
    inverseSurface = Color(0xFFF0DFD8),
    inverseOnSurface = Color(0xFF382E2A),
    inversePrimary = Color(0xFF98471D),
    surfaceDim = Color(0xFF1A120E),
    surfaceBright = Color(0xFF413733),
    surfaceContainerLowest = Color(0xFF140D09),
    surfaceContainerLow = Color(0xFF221A16),
    surfaceContainer = Color(0xFF271E1A),
    surfaceContainerHigh = Color(0xFF322824),
    surfaceContainerHighest = Color(0xFF3D332E),
)

// Coastal Slate Palette (Mineral ocean slate primary + mist secondary + warm sand tertiary)
internal val CoastalSlateLightColorScheme: ColorScheme = lightColorScheme(
    primary = Color(0xFF23647C),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFBCE9FF),
    onPrimaryContainer = Color(0xFF001F2A),
    secondary = Color(0xFF4D616B),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFD0E6F2),
    onSecondaryContainer = Color(0xFF091E26),
    tertiary = Color(0xFF7D5734),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFFDCBF),
    onTertiaryContainer = Color(0xFF2D1600),
    error = ErrorLight,
    onError = OnErrorLight,
    errorContainer = ErrorContainerLight,
    onErrorContainer = OnErrorContainerLight,
    background = Color(0xFFF6FAFC),
    onBackground = Color(0xFF171C1F),
    surface = Color(0xFFF6FAFC),
    onSurface = Color(0xFF171C1F),
    surfaceVariant = Color(0xFFDCE4E8),
    onSurfaceVariant = Color(0xFF40484D),
    outline = Color(0xFF70787D),
    outlineVariant = Color(0xFFC0C8CD),
    inverseSurface = Color(0xFF2C3134),
    inverseOnSurface = Color(0xFFEDF1F4),
    inversePrimary = Color(0xFF90CEE8),
    surfaceDim = Color(0xFFD6DBDE),
    surfaceBright = Color(0xFFF6FAFC),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF0F4F7),
    surfaceContainer = Color(0xFFEAEFF2),
    surfaceContainerHigh = Color(0xFFE4E9EC),
    surfaceContainerHighest = Color(0xFFDFE4E7),
)

internal val CoastalSlateDarkColorScheme: ColorScheme = darkColorScheme(
    primary = Color(0xFF90CEE8),
    onPrimary = Color(0xFF003546),
    primaryContainer = Color(0xFF004D64),
    onPrimaryContainer = Color(0xFFBCE9FF),
    secondary = Color(0xFFB4CAD6),
    onSecondary = Color(0xFF1F333C),
    secondaryContainer = Color(0xFF354A53),
    onSecondaryContainer = Color(0xFFD0E6F2),
    tertiary = Color(0xFFF0BE94),
    onTertiary = Color(0xFF482A0B),
    tertiaryContainer = Color(0xFF624020),
    onTertiaryContainer = Color(0xFFFFDCBF),
    error = ErrorDark,
    onError = OnErrorDark,
    errorContainer = ErrorContainerDark,
    onErrorContainer = OnErrorContainerDark,
    background = Color(0xFF0F1417),
    onBackground = Color(0xFFDFE4E7),
    surface = Color(0xFF0F1417),
    onSurface = Color(0xFFDFE4E7),
    surfaceVariant = Color(0xFF40484D),
    onSurfaceVariant = Color(0xFFC0C8CD),
    outline = Color(0xFF8A9297),
    outlineVariant = Color(0xFF40484D),
    inverseSurface = Color(0xFFDFE4E7),
    inverseOnSurface = Color(0xFF2C3134),
    inversePrimary = Color(0xFF23647C),
    surfaceDim = Color(0xFF0F1417),
    surfaceBright = Color(0xFF353A3D),
    surfaceContainerLowest = Color(0xFF0A0F11),
    surfaceContainerLow = Color(0xFF171C1F),
    surfaceContainer = Color(0xFF1B2023),
    surfaceContainerHigh = Color(0xFF262B2E),
    surfaceContainerHighest = Color(0xFF313639),
)

// Plum Orchard Palette (Editorial fig/plum primary + dusty mauve secondary + olive sage tertiary)
internal val PlumOrchardLightColorScheme: ColorScheme = lightColorScheme(
    primary = Color(0xFF6E4B7B),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFF6D8FF),
    onPrimaryContainer = Color(0xFF280B34),
    secondary = Color(0xFF645968),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFEBDCED),
    onSecondaryContainer = Color(0xFF201724),
    tertiary = Color(0xFF4A6547),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFCCEBC4),
    onTertiaryContainer = Color(0xFF082009),
    error = ErrorLight,
    onError = OnErrorLight,
    errorContainer = ErrorContainerLight,
    onErrorContainer = OnErrorContainerLight,
    background = Color(0xFFFCF8FC),
    onBackground = Color(0xFF1D1B1F),
    surface = Color(0xFFFCF8FC),
    onSurface = Color(0xFF1D1B1F),
    surfaceVariant = Color(0xFFE8E0EA),
    onSurfaceVariant = Color(0xFF4B454D),
    outline = Color(0xFF7C757E),
    outlineVariant = Color(0xFFCCC4CE),
    inverseSurface = Color(0xFF332F34),
    inverseOnSurface = Color(0xFFF5EFF6),
    inversePrimary = Color(0xFFDAB7E7),
    surfaceDim = Color(0xFFDCD8DD),
    surfaceBright = Color(0xFFFCF8FC),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF6F2F7),
    surfaceContainer = Color(0xFFF0ECF1),
    surfaceContainerHigh = Color(0xFFEAE6EC),
    surfaceContainerHighest = Color(0xFFE5E0E6),
)

internal val PlumOrchardDarkColorScheme: ColorScheme = darkColorScheme(
    primary = Color(0xFFDAB7E7),
    onPrimary = Color(0xFF3E1F4A),
    primaryContainer = Color(0xFF553462),
    onPrimaryContainer = Color(0xFFF6D8FF),
    secondary = Color(0xFFCEC0D1),
    onSecondary = Color(0xFF352C39),
    secondaryContainer = Color(0xFF4C4250),
    onSecondaryContainer = Color(0xFFEBDCED),
    tertiary = Color(0xFFB0CFA9),
    onTertiary = Color(0xFF1D361B),
    tertiaryContainer = Color(0xFF334D30),
    onTertiaryContainer = Color(0xFFCCEBC4),
    error = ErrorDark,
    onError = OnErrorDark,
    errorContainer = ErrorContainerDark,
    onErrorContainer = OnErrorContainerDark,
    background = Color(0xFF151216),
    onBackground = Color(0xFFE7E1E7),
    surface = Color(0xFF151216),
    onSurface = Color(0xFFE7E1E7),
    surfaceVariant = Color(0xFF4B454D),
    onSurfaceVariant = Color(0xFFCCC4CE),
    outline = Color(0xFF958E98),
    outlineVariant = Color(0xFF4B454D),
    inverseSurface = Color(0xFFE7E1E7),
    inverseOnSurface = Color(0xFF332F34),
    inversePrimary = Color(0xFF6E4B7B),
    surfaceDim = Color(0xFF151216),
    surfaceBright = Color(0xFF3B373D),
    surfaceContainerLowest = Color(0xFF100D11),
    surfaceContainerLow = Color(0xFF1D1B1F),
    surfaceContainer = Color(0xFF211E23),
    surfaceContainerHigh = Color(0xFF2C292D),
    surfaceContainerHighest = Color(0xFF373338),
)

// Semantic Macro Role Pairs (3 distinct unharmonized categories, light/dark contrast >= 4.5:1)
@Immutable
data class MacroColorRole(
    val color: Color,
    val onColor: Color,
    val container: Color,
    val onContainer: Color,
)

@Immutable
data class KcalioMacroColors(
    val protein: MacroColorRole,
    val carbs: MacroColorRole,
    val fat: MacroColorRole,
)

val LightMacroColors = KcalioMacroColors(
    protein = MacroColorRole(
        color = Color(0xFF1E6D4F),
        onColor = Color(0xFFFFFFFF),
        container = Color(0xFFC6F3DC),
        onContainer = Color(0xFF002114),
    ),
    carbs = MacroColorRole(
        color = Color(0xFF965A00),
        onColor = Color(0xFFFFFFFF),
        container = Color(0xFFFFE0B7),
        onContainer = Color(0xFF311B00),
    ),
    fat = MacroColorRole(
        color = Color(0xFF674E9D),
        onColor = Color(0xFFFFFFFF),
        container = Color(0xFFE9DDFF),
        onContainer = Color(0xFF230857),
    ),
)

val DarkMacroColors = KcalioMacroColors(
    protein = MacroColorRole(
        color = Color(0xFF89DBB6),
        onColor = Color(0xFF003824),
        container = Color(0xFF065237),
        onContainer = Color(0xFFC6F3DC),
    ),
    carbs = MacroColorRole(
        color = Color(0xFFFFBA66),
        onColor = Color(0xFF4F2D00),
        container = Color(0xFF724300),
        onContainer = Color(0xFFFFE0B7),
    ),
    fat = MacroColorRole(
        color = Color(0xFFD0BCFF),
        onColor = Color(0xFF381E72),
        container = Color(0xFF4F3784),
        onContainer = Color(0xFFE9DDFF),
    ),
)
