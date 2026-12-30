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

private val PrivacyShortTocLabels: Map<String, String> = mapOf(
    "overview" to "Overview",
    "data stored locally on your device" to "Local data",
    "data we do not collect" to "Not collected",
    "optional ai meal estimation" to "AI estimation",
    "meal photos, camera capture, and exif metadata" to "Photos & EXIF",
    "android permissions" to "Permissions",
    "data security, encryption, and backups" to "Security & backups",
    "external links" to "External links",
    "data retention, control, and deletion" to "Control & deletion",
    "health & nutrition information notice" to "Health notice",
    "children's privacy" to "Children's privacy",
    "changes to this privacy policy" to "Changes",
    "contact" to "Contact",
)

private val PrivacyHeroBulletIcons: List<Int> = listOf(
    R.drawable.ic_privacy_tip,
    R.drawable.ic_check,
    R.drawable.ic_visibility_off,
    R.drawable.ic_archive,
)

@Composable
fun PrivacyPolicyScreen(
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenTermsOfUse: (() -> Unit)? = null,
    onOpenExternalUrl: ((String) -> Unit)? = null,
    initialSectionNumber: Int? = null,
) {
    val config = remember(onOpenTermsOfUse) {
        LegalScreenConfig(
            topBarTitleRes = R.string.privacy_policy_title,
            subtitleFormatRes = R.string.privacy_policy_subtitle_format,
            heroTitleRes = R.string.privacy_policy_hero_title,
            openOnlineActionRes = R.string.privacy_policy_open_online_action,
            readOnlineTitleRes = R.string.privacy_policy_read_online_title,
            heroIconRes = R.drawable.ic_privacy_tip,
            accentTone = LegalAccentTone.SECONDARY,
            onlineUrl = KcalioProjectLinks.PRIVACY_POLICY_URL,
            onlineDisplayHost = KcalioProjectLinks.PRIVACY_POLICY_DISPLAY_HOST,
            heroBulletIcons = PrivacyHeroBulletIcons,
            shortTocLabelsByNormalizedHeading = PrivacyShortTocLabels,
            sectionEmphasisProvider = { section ->
                if (section.title.contains("health", ignoreCase = true)) {
                    LegalSectionEmphasis.SECONDARY_NOTICE
                } else {
                    LegalSectionEmphasis.STANDARD
                }
            },
            inAppCrossLink = onOpenTermsOfUse?.let { onOpenTerms ->
                LegalInAppCrossLink(
                    matchTargetUrl = KcalioProjectLinks.TERMS_OF_USE_URL,
                    titleRes = R.string.privacy_policy_open_terms_in_app_title,
                    supportingRes = R.string.privacy_policy_open_terms_in_app_summary,
                    iconRes = R.drawable.ic_description,
                    accentTone = LegalAccentTone.TERTIARY,
                    onClick = onOpenTerms,
                )
            },
        )
    }

    LegalDocumentScreen(
        document = LegalDocuments.privacyPolicy,
        config = config,
        onNavigateBack = onNavigateBack,
        modifier = modifier,
        onOpenExternalUrl = onOpenExternalUrl,
        initialSectionNumber = initialSectionNumber,
    )
}

@Preview(name = "Privacy Policy Compact Light", widthDp = 412, heightDp = 915, showBackground = true)
@Composable
private fun PrivacyPolicyCompactLightPreview() {
    KcalioTheme(darkTheme = false, palette = AppColorPalette.BOTANICAL_SAGE) {
        PrivacyPolicyScreen(onNavigateBack = {}, onOpenTermsOfUse = {})
    }
}

@Preview(name = "Privacy Policy Compact Dark", widthDp = 412, heightDp = 915, showBackground = true)
@Composable
private fun PrivacyPolicyCompactDarkPreview() {
    KcalioTheme(darkTheme = true, palette = AppColorPalette.BOTANICAL_SAGE) {
        PrivacyPolicyScreen(onNavigateBack = {}, onOpenTermsOfUse = {})
    }
}

@Preview(
    name = "Privacy Policy Compact Large Font",
    widthDp = 360,
    heightDp = 915,
    fontScale = 1.3f,
    showBackground = true,
)
@Composable
private fun PrivacyPolicyCompactLargeFontPreview() {
    KcalioTheme(darkTheme = false, palette = AppColorPalette.BOTANICAL_SAGE) {
        PrivacyPolicyScreen(onNavigateBack = {}, onOpenTermsOfUse = {})
    }
}

@Preview(name = "Privacy Policy AI & ML Kit Section", widthDp = 412, heightDp = 1150, showBackground = true)
@Composable
private fun PrivacyPolicyAiSectionPreview() {
    KcalioTheme(darkTheme = false, palette = AppColorPalette.BOTANICAL_SAGE) {
        PrivacyPolicyScreen(
            onNavigateBack = {},
            initialSectionNumber = 4,
        )
    }
}

@Preview(name = "Privacy Policy Permissions Section Dark", widthDp = 412, heightDp = 1150, showBackground = true)
@Composable
private fun PrivacyPolicyPermissionsDarkPreview() {
    KcalioTheme(darkTheme = true, palette = AppColorPalette.BOTANICAL_SAGE) {
        PrivacyPolicyScreen(
            onNavigateBack = {},
            initialSectionNumber = 6,
        )
    }
}

@Preview(name = "Privacy Policy Medium Terracotta", widthDp = 700, heightDp = 1000, showBackground = true)
@Composable
private fun PrivacyPolicyMediumLightPreview() {
    KcalioTheme(darkTheme = false, palette = AppColorPalette.TERRACOTTA_HARVEST) {
        PrivacyPolicyScreen(onNavigateBack = {}, onOpenTermsOfUse = {})
    }
}

@Preview(name = "Privacy Policy Expanded Light", widthDp = 1000, heightDp = 1100, showBackground = true)
@Composable
private fun PrivacyPolicyExpandedLightPreview() {
    KcalioTheme(darkTheme = false, palette = AppColorPalette.BOTANICAL_SAGE) {
        PrivacyPolicyScreen(onNavigateBack = {}, onOpenTermsOfUse = {})
    }
}

@Preview(name = "Privacy Policy Expanded Dark", widthDp = 1000, heightDp = 1100, showBackground = true)
@Composable
private fun PrivacyPolicyExpandedDarkPreview() {
    KcalioTheme(darkTheme = true, palette = AppColorPalette.BOTANICAL_SAGE) {
        PrivacyPolicyScreen(
            onNavigateBack = {},
            onOpenTermsOfUse = {},
            initialSectionNumber = 2,
        )
    }
}
