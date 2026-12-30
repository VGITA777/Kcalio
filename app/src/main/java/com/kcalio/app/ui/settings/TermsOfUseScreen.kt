package com.kcalio.app.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.kcalio.app.R
import com.kcalio.app.domain.model.AppColorPalette
import com.kcalio.app.ui.settings.legal.LegalAccentTone
import com.kcalio.app.ui.settings.legal.LegalDocumentScreen
import com.kcalio.app.ui.settings.legal.LegalDocuments
import com.kcalio.app.ui.settings.legal.LegalInAppCrossLink
import com.kcalio.app.ui.settings.legal.LegalScreenConfig
import com.kcalio.app.ui.settings.legal.LegalSectionEmphasis
import com.kcalio.app.ui.theme.KcalioTheme

private val TermsShortTocLabels: Map<String, String> = mapOf(
    "acceptance of these terms" to "Acceptance",
    "health, medical & nutrition disclaimer" to "Health disclaimer",
    "accuracy of nutrition data, calculations & ai estimates" to "Data & AI accuracy",
    "assumption of risk & limitation of liability" to "Risk & liability",
    "disclaimer of warranties (\"as is\")" to "No warranty",
    "third-party services, byok api keys & external links" to "Third-party & BYOK",
    "local data, backups & user responsibility" to "Backups & data",
    "eligibility & acceptable use" to "Eligibility & use",
    "open-source license (gnu gpl v3.0)" to "GPLv3 license",
    "changes to these terms & contact" to "Changes & contact",
)

private val TermsHeroBulletIcons: List<Int> = listOf(
    R.drawable.ic_warning,
    R.drawable.ic_auto_awesome,
    R.drawable.ic_privacy_tip,
)

@Composable
fun TermsOfUseScreen(
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenPrivacyPolicy: (() -> Unit)? = null,
    onOpenExternalUrl: ((String) -> Unit)? = null,
    initialSectionNumber: Int? = null,
) {
    val config = remember(onOpenPrivacyPolicy) {
        LegalScreenConfig(
            topBarTitleRes = R.string.terms_of_use_title,
            topBarTitleMaxLines = 2,
            subtitleFormatRes = R.string.terms_of_use_subtitle_format,
            heroTitleRes = R.string.terms_of_use_hero_title,
            openOnlineActionRes = R.string.terms_of_use_open_online_action,
            readOnlineTitleRes = R.string.terms_of_use_read_online_title,
            heroIconRes = R.drawable.ic_warning,
            accentTone = LegalAccentTone.TERTIARY,
            onlineUrl = KcalioProjectLinks.TERMS_OF_USE_URL,
            onlineDisplayHost = KcalioProjectLinks.TERMS_OF_USE_DISPLAY_HOST,
            heroBulletIcons = TermsHeroBulletIcons,
            shortTocLabelsByNormalizedHeading = TermsShortTocLabels,
            sectionEmphasisProvider = { section ->
                val lower = section.title.lowercase()
                when {
                    lower.contains("health") || lower.contains("disclaimer") && lower.contains("medical") -> {
                        LegalSectionEmphasis.TERTIARY_CALLOUT_LEAD
                    }

                    lower.contains("license") -> {
                        LegalSectionEmphasis.SECONDARY_NOTICE
                    }

                    else -> LegalSectionEmphasis.STANDARD
                }
            },
            inAppCrossLink = onOpenPrivacyPolicy?.let { onOpenPrivacy ->
                LegalInAppCrossLink(
                    matchTargetUrl = KcalioProjectLinks.PRIVACY_POLICY_URL,
                    titleRes = R.string.terms_of_use_open_privacy_in_app_title,
                    supportingRes = R.string.terms_of_use_open_privacy_in_app_summary,
                    iconRes = R.drawable.ic_privacy_tip,
                    accentTone = LegalAccentTone.SECONDARY,
                    onClick = onOpenPrivacy,
                )
            },
        )
    }

    LegalDocumentScreen(
        document = LegalDocuments.termsOfUse,
        config = config,
        onNavigateBack = onNavigateBack,
        modifier = modifier,
        onOpenExternalUrl = onOpenExternalUrl,
        initialSectionNumber = initialSectionNumber,
    )
}

@Preview(name = "Terms Compact Light", widthDp = 412, heightDp = 915, showBackground = true)
@Composable
private fun TermsOfUseCompactLightPreview() {
    KcalioTheme(darkTheme = false, palette = AppColorPalette.BOTANICAL_SAGE) {
        TermsOfUseScreen(onNavigateBack = {}, onOpenPrivacyPolicy = {})
    }
}

@Preview(name = "Terms Compact Dark", widthDp = 412, heightDp = 915, showBackground = true)
@Composable
private fun TermsOfUseCompactDarkPreview() {
    KcalioTheme(darkTheme = true, palette = AppColorPalette.BOTANICAL_SAGE) {
        TermsOfUseScreen(onNavigateBack = {}, onOpenPrivacyPolicy = {})
    }
}

@Preview(
    name = "Terms Compact Large Font",
    widthDp = 360,
    heightDp = 915,
    fontScale = 1.3f,
    showBackground = true,
)
@Composable
private fun TermsOfUseCompactLargeFontPreview() {
    KcalioTheme(darkTheme = false, palette = AppColorPalette.BOTANICAL_SAGE) {
        TermsOfUseScreen(onNavigateBack = {}, onOpenPrivacyPolicy = {})
    }
}

@Preview(name = "Terms Health Disclaimer Light", widthDp = 412, heightDp = 1150, showBackground = true)
@Composable
private fun TermsOfUseHealthDisclaimerPreview() {
    KcalioTheme(darkTheme = false, palette = AppColorPalette.BOTANICAL_SAGE) {
        TermsOfUseScreen(
            onNavigateBack = {},
            initialSectionNumber = 2,
        )
    }
}

@Preview(name = "Terms Liability Dark", widthDp = 412, heightDp = 1150, showBackground = true)
@Composable
private fun TermsOfUseLiabilityDarkPreview() {
    KcalioTheme(darkTheme = true, palette = AppColorPalette.BOTANICAL_SAGE) {
        TermsOfUseScreen(
            onNavigateBack = {},
            initialSectionNumber = 4,
        )
    }
}

@Preview(name = "Terms Medium Terracotta", widthDp = 700, heightDp = 1000, showBackground = true)
@Composable
private fun TermsOfUseMediumLightPreview() {
    KcalioTheme(darkTheme = false, palette = AppColorPalette.TERRACOTTA_HARVEST) {
        TermsOfUseScreen(onNavigateBack = {}, onOpenPrivacyPolicy = {})
    }
}

@Preview(name = "Terms Expanded Light", widthDp = 1000, heightDp = 1100, showBackground = true)
@Composable
private fun TermsOfUseExpandedLightPreview() {
    KcalioTheme(darkTheme = false, palette = AppColorPalette.BOTANICAL_SAGE) {
        TermsOfUseScreen(onNavigateBack = {}, onOpenPrivacyPolicy = {})
    }
}

@Preview(name = "Terms Expanded Dark", widthDp = 1000, heightDp = 1100, showBackground = true)
@Composable
private fun TermsOfUseExpandedDarkPreview() {
    KcalioTheme(darkTheme = true, palette = AppColorPalette.BOTANICAL_SAGE) {
        TermsOfUseScreen(
            onNavigateBack = {},
            onOpenPrivacyPolicy = {},
            initialSectionNumber = 2,
        )
    }
}
