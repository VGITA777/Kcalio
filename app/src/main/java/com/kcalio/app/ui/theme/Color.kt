package com.kcalio.app.ui.theme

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
