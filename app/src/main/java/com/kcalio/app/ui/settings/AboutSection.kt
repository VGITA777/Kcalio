package com.kcalio.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.kcalio.app.BuildConfig
import com.kcalio.app.R
import com.kcalio.app.domain.model.AppColorPalette
import com.kcalio.app.ui.theme.DataNumeralSmallStyle
import com.kcalio.app.ui.theme.KcalioTheme

@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
)
@Composable
internal fun AboutSection(
    opensInBrowserLabel: String,
    onOpenGithubRepo: () -> Unit,
    onOpenPrivacyPolicy: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenTermsOfUse: () -> Unit = {},
    appVersionName: String = BuildConfig.VERSION_NAME,
    showHeader: Boolean = true,
) {
    val emblemShape = MaterialShapes.Cookie7Sided.toShape()
    val githubActionLabel = stringResource(R.string.settings_about_github_action)

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (showHeader) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.settings_about_heading),
                    style = MaterialTheme.typography.titleMediumEmphasized,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp)
                        .semantics { heading() },
                )
                Text(
                    text = stringResource(R.string.settings_about_version_format, appVersionName),
                    style = DataNumeralSmallStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainer, MaterialTheme.shapes.extraLarge)
                .padding(start = 16.dp, top = 14.dp, end = 12.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_launcher_monochrome),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .size(46.dp)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest, emblemShape)
                    .padding(2.dp),
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = stringResource(R.string.settings_about_tagline),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            TooltipBox(
                positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
                    TooltipAnchorPosition.Above,
                ),
                tooltip = {
                    PlainTooltip(caretShape = TooltipDefaults.caretShape()) {
                        Text(githubActionLabel)
                    }
                },
                state = rememberTooltipState(),
            ) {
                FilledTonalIconButton(
                    onClick = onOpenGithubRepo,
                    shapes = IconButtonDefaults.shapes(),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_github),
                        contentDescription = "$githubActionLabel, $opensInBrowserLabel",
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
            SettingsSegmentedRow(
                title = stringResource(R.string.settings_about_privacy_policy_title),
                supportingText = stringResource(R.string.settings_about_privacy_policy_summary),
                onClick = onOpenPrivacyPolicy,
                index = 0,
                count = 2,
                leadingContent = {
                    Icon(
                        painter = painterResource(R.drawable.ic_privacy_tip),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier
                            .size(40.dp)
                            .background(MaterialTheme.colorScheme.secondaryContainer, CircleShape)
                            .padding(10.dp),
                    )
                },
            )

            SettingsSegmentedRow(
                title = stringResource(R.string.settings_about_terms_of_use_title),
                supportingText = stringResource(R.string.settings_about_terms_of_use_summary),
                onClick = onOpenTermsOfUse,
                index = 1,
                count = 2,
                leadingContent = {
                    Icon(
                        painter = painterResource(R.drawable.ic_description),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier
                            .size(40.dp)
                            .background(MaterialTheme.colorScheme.tertiaryContainer, CircleShape)
                            .padding(10.dp),
                    )
                },
            )
        }
    }
}

@Preview(name = "About Section Light Sage", widthDp = 412, showBackground = true)
@Composable
private fun AboutSectionLightSagePreview() {
    KcalioTheme(darkTheme = false, palette = AppColorPalette.BOTANICAL_SAGE) {
        Surface(color = MaterialTheme.colorScheme.surface) {
            AboutSection(
                opensInBrowserLabel = "Opens in browser",
                onOpenGithubRepo = {},
                onOpenPrivacyPolicy = {},
                appVersionName = "1.0",
                modifier = Modifier.padding(16.dp),
            )
        }
    }
}

@Preview(name = "About Section Dark Sage", widthDp = 412, showBackground = true)
@Composable
private fun AboutSectionDarkSagePreview() {
    KcalioTheme(darkTheme = true, palette = AppColorPalette.BOTANICAL_SAGE) {
        Surface(color = MaterialTheme.colorScheme.surface) {
            AboutSection(
                opensInBrowserLabel = "Opens in browser",
                onOpenGithubRepo = {},
                onOpenPrivacyPolicy = {},
                appVersionName = "1.0",
                modifier = Modifier.padding(16.dp),
            )
        }
    }
}

@Preview(name = "About Section Light Terracotta", widthDp = 412, showBackground = true)
@Composable
private fun AboutSectionLightTerracottaPreview() {
    KcalioTheme(darkTheme = false, palette = AppColorPalette.TERRACOTTA_HARVEST) {
        Surface(color = MaterialTheme.colorScheme.surface) {
            AboutSection(
                opensInBrowserLabel = "Opens in browser",
                onOpenGithubRepo = {},
                onOpenPrivacyPolicy = {},
                appVersionName = "1.0",
                modifier = Modifier.padding(16.dp),
            )
        }
    }
}

@Preview(name = "About Section Large Font", widthDp = 360, fontScale = 1.3f, showBackground = true)
@Composable
private fun AboutSectionLargeFontPreview() {
    KcalioTheme(darkTheme = false, palette = AppColorPalette.BOTANICAL_SAGE) {
        Surface(color = MaterialTheme.colorScheme.surface) {
            AboutSection(
                opensInBrowserLabel = "Opens in browser",
                onOpenGithubRepo = {},
                onOpenPrivacyPolicy = {},
                appVersionName = "1.0",
                modifier = Modifier.padding(16.dp),
            )
        }
    }
}
