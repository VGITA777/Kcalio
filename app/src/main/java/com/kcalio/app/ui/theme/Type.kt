package com.kcalio.app.ui.theme

import androidx.annotation.FontRes
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Typography
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.kcalio.app.R

@OptIn(ExperimentalTextApi::class)
private fun TextStyle.voice(
    @FontRes font: Int,
    weight: Int,
    vararg axes: FontVariation.Setting,
): TextStyle = copy(
    fontFamily = FontFamily(
        Font(
            resId = font,
            weight = FontWeight(weight),
            variationSettings = FontVariation.Settings(
                FontVariation.weight(weight),
                FontVariation.opticalSizing(fontSize),
                *axes,
            ),
        ),
    ),
    fontWeight = FontWeight(weight),
)

private val frauncesSoft = arrayOf(
    FontVariation.Setting("SOFT", 100f),
    FontVariation.Setting("WONK", 1f),
)

private val base = Typography()

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
val KcalioTypography = base.copy(
    // Display, Headline, and Title Large carry the warm editorial Fraunces voice
    displayLarge = base.displayLarge.voice(R.font.fraunces, 600, *frauncesSoft)
        .copy(letterSpacing = (-0.5).sp),
    displayMedium = base.displayMedium.voice(R.font.fraunces, 600, *frauncesSoft)
        .copy(letterSpacing = (-0.25).sp),
    displaySmall = base.displaySmall.voice(R.font.fraunces, 600, *frauncesSoft),
    headlineLarge = base.headlineLarge.voice(R.font.fraunces, 600, *frauncesSoft),
    headlineMedium = base.headlineMedium.voice(R.font.fraunces, 600, *frauncesSoft),
    headlineSmall = base.headlineSmall.voice(R.font.fraunces, 600, *frauncesSoft),
    titleLarge = base.titleLarge.voice(R.font.fraunces, 600, *frauncesSoft),

    // Plain UI text: Google Sans Flex at default axes
    titleMedium = base.titleMedium.voice(R.font.google_sans_flex, 500),
    titleSmall = base.titleSmall.voice(R.font.google_sans_flex, 500),
    bodyLarge = base.bodyLarge.voice(R.font.google_sans_flex, 400),
    bodyMedium = base.bodyMedium.voice(R.font.google_sans_flex, 400),
    bodySmall = base.bodySmall.voice(R.font.google_sans_flex, 400),
    labelLarge = base.labelLarge.voice(R.font.google_sans_flex, 500),
    labelMedium = base.labelMedium.voice(R.font.google_sans_flex, 500),
    labelSmall = base.labelSmall.voice(R.font.google_sans_flex, 500),

    // Emphasized counterparts (one weight step heavier)
    displayLargeEmphasized = base.displayLargeEmphasized.voice(R.font.fraunces, 700, *frauncesSoft)
        .copy(letterSpacing = (-0.5).sp),
    displayMediumEmphasized = base.displayMediumEmphasized.voice(R.font.fraunces, 700, *frauncesSoft)
        .copy(letterSpacing = (-0.25).sp),
    displaySmallEmphasized = base.displaySmallEmphasized.voice(R.font.fraunces, 700, *frauncesSoft),
    headlineLargeEmphasized = base.headlineLargeEmphasized.voice(R.font.fraunces, 700, *frauncesSoft),
    headlineMediumEmphasized = base.headlineMediumEmphasized.voice(R.font.fraunces, 700, *frauncesSoft),
    headlineSmallEmphasized = base.headlineSmallEmphasized.voice(R.font.fraunces, 700, *frauncesSoft),
    titleLargeEmphasized = base.titleLargeEmphasized.voice(R.font.fraunces, 700, *frauncesSoft),
    titleMediumEmphasized = base.titleMediumEmphasized.voice(R.font.google_sans_flex, 700),
    titleSmallEmphasized = base.titleSmallEmphasized.voice(R.font.google_sans_flex, 700),
    bodyLargeEmphasized = base.bodyLargeEmphasized.voice(R.font.google_sans_flex, 500),
    bodyMediumEmphasized = base.bodyMediumEmphasized.voice(R.font.google_sans_flex, 500),
    bodySmallEmphasized = base.bodySmallEmphasized.voice(R.font.google_sans_flex, 500),
    labelLargeEmphasized = base.labelLargeEmphasized.voice(R.font.google_sans_flex, 700),
    labelMediumEmphasized = base.labelMediumEmphasized.voice(R.font.google_sans_flex, 700),
    labelSmallEmphasized = base.labelSmallEmphasized.voice(R.font.google_sans_flex, 700),
)

// Tabular numeral voices for live-changing nutrition numbers
val DiaryMastheadDateStyle: TextStyle = TextStyle(
    fontSize = 30.sp,
    lineHeight = 36.sp,
    letterSpacing = (-0.5).sp,
).voice(R.font.fraunces, 600, *frauncesSoft)

val HeroDiaryKcalStyle: TextStyle = TextStyle(
    fontSize = 60.sp,
    lineHeight = 64.sp,
    letterSpacing = (-1.5).sp,
    fontFeatureSettings = "tnum",
).voice(R.font.fraunces, 700, *frauncesSoft)

val HeroKcalNumeralStyle: TextStyle = TextStyle(
    fontSize = 52.sp,
    lineHeight = 58.sp,
    letterSpacing = (-1.0).sp,
    fontFeatureSettings = "tnum",
).voice(R.font.fraunces, 700, *frauncesSoft)

val DataNumeralHeadlineStyle: TextStyle = base.headlineSmall
    .voice(R.font.google_sans_code, 600)
    .copy(
        fontSize = 24.sp,
        lineHeight = 30.sp,
        letterSpacing = (-0.25).sp,
        fontFeatureSettings = "tnum",
    )

val DataNumeralTitleStyle: TextStyle = base.titleMedium
    .voice(R.font.google_sans_code, 600)
    .copy(fontFeatureSettings = "tnum")

val DataNumeralMediumStyle: TextStyle = base.labelLarge
    .voice(R.font.google_sans_code, 600)
    .copy(fontFeatureSettings = "tnum")

val DataNumeralSmallStyle: TextStyle = base.labelMedium
    .voice(R.font.google_sans_code, 500)
    .copy(
        fontSize = 11.5.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.sp,
        fontFeatureSettings = "tnum",
    )
