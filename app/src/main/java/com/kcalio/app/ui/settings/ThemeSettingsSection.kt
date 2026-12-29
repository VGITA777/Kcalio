package com.kcalio.app.ui.settings

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.kcalio.app.R
import com.kcalio.app.domain.model.AppColorPalette
import com.kcalio.app.domain.model.ThemeMode
import com.kcalio.app.domain.model.ThemePreferences
import com.kcalio.app.ui.components.horizontalFadingEdge
import com.kcalio.app.ui.theme.KcalioTheme
import com.kcalio.app.ui.theme.resolveKcalioColorScheme
import com.kcalio.app.ui.theme.supportsDynamicColor
import kotlin.math.max

private val PaletteTileShape = RoundedCornerShape(16.dp)

private data class ThemeModeDescriptor(
    val mode: ThemeMode,
    @param:StringRes val labelRes: Int,
    @param:DrawableRes val iconRes: Int,
)

private val ThemeModeDescriptors = arrayOf(
    ThemeModeDescriptor(
        mode = ThemeMode.SYSTEM,
        labelRes = R.string.settings_theme_mode_system,
        iconRes = R.drawable.ic_contrast,
    ),
    ThemeModeDescriptor(
        mode = ThemeMode.LIGHT,
        labelRes = R.string.settings_theme_mode_light,
        iconRes = R.drawable.ic_light_mode,
    ),
    ThemeModeDescriptor(
        mode = ThemeMode.DARK,
        labelRes = R.string.settings_theme_mode_dark,
        iconRes = R.drawable.ic_dark_mode,
    ),
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ThemeSettingsSection(
    themePreferences: ThemePreferences,
    onSelectThemeMode: (ThemeMode) -> Unit,
    onSelectColorPalette: (AppColorPalette) -> Unit,
    modifier: Modifier = Modifier,
    dynamicColorSupported: Boolean = supportsDynamicColor(),
    showHeader: Boolean = true,
) {
    val activePalette = themePreferences.effectivePalette(dynamicColorSupported)
    val availablePalettes = remember(dynamicColorSupported) {
        AppColorPalette.availablePalettes(dynamicColorSupported)
    }
    val modeLabel = themeModeLabel(themePreferences.mode)
    val modeSummary = themeModeSummary(themePreferences.mode)
    val paletteShortLabel = paletteShortLabel(activePalette)
    val paletteFullLabel = paletteFullLabel(activePalette)
    val cardSurfaceColor = MaterialTheme.colorScheme.surfaceContainerHigh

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
                    text = stringResource(R.string.settings_category_appearance_title),
                    style = MaterialTheme.typography.titleMediumEmphasized,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp)
                        .semantics { heading() },
                )
                Text(
                    text = "$modeLabel · $paletteShortLabel",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .background(cardSurfaceColor, CircleShape)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(SettingsSegmentedFirstShape)
                    .background(cardSurfaceColor)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = stringResource(R.string.settings_theme_mode_label),
                        style = MaterialTheme.typography.titleSmallEmphasized,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = modeSummary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                ThemeModeConnectedGroup(
                    selectedMode = themePreferences.mode,
                    onSelectMode = onSelectThemeMode,
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(SettingsSegmentedLastShape)
                    .background(cardSurfaceColor)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stringResource(R.string.settings_theme_palette_label),
                        style = MaterialTheme.typography.titleSmallEmphasized,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = paletteFullLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                ColorPaletteSwatchRow(
                    palettes = availablePalettes,
                    selectedPalette = activePalette,
                    isDarkPreview = KcalioTheme.isDark,
                    fadeSurfaceColor = cardSurfaceColor,
                    onSelectPalette = onSelectColorPalette,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ThemeModeConnectedGroup(
    selectedMode: ThemeMode,
    onSelectMode: (ThemeMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val toggleColors = ToggleButtonDefaults.colors(
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        checkedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
        checkedContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
    ) {
        val lastIndex = ThemeModeDescriptors.lastIndex
        for (index in ThemeModeDescriptors.indices) {
            val option = ThemeModeDescriptors[index]
            val isSelected = selectedMode == option.mode
            val shapes = when (index) {
                0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
            }
            ToggleButton(
                checked = isSelected,
                onCheckedChange = { checked ->
                    if (checked) onSelectMode(option.mode)
                },
                shapes = shapes,
                colors = toggleColors,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .semantics { role = Role.RadioButton },
            ) {
                Icon(
                    painter = painterResource(option.iconRes),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(option.labelRes),
                    style = if (isSelected) {
                        MaterialTheme.typography.labelLargeEmphasized
                    } else {
                        MaterialTheme.typography.labelLarge
                    },
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ColorPaletteSwatchRow(
    palettes: List<AppColorPalette>,
    selectedPalette: AppColorPalette,
    isDarkPreview: Boolean,
    fadeSurfaceColor: Color,
    onSelectPalette: (AppColorPalette) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val checkPainter = painterResource(R.drawable.ic_check)
    val tileSpacing = 6.dp
    val scrollSpacing = 8.dp
    val minFitTileWidth = 60.dp
    val scrollTileWidth = 66.dp
    val scrollState = rememberScrollState()

    // Single-pass custom Layout eliminates BoxWithConstraints SubcomposeLayout overhead;
    // passing solid fadeSurfaceColor eliminates offscreen GPU layer allocation on narrow viewports.
    Layout(
        modifier = modifier
            .fillMaxWidth()
            .selectableGroup()
            .horizontalFadingEdge(
                scrollState = scrollState,
                edgeWidth = 28.dp,
                surfaceColor = fadeSurfaceColor,
            )
            .horizontalScroll(scrollState),
        content = {
            for (i in palettes.indices) {
                val palette = palettes[i]
                val isSelected = palette == selectedPalette
                val previewScheme = remember(palette, isDarkPreview, context) {
                    resolveKcalioColorScheme(
                        palette = palette,
                        darkTheme = isDarkPreview,
                        context = context,
                    )
                }
                PaletteSwatchOption(
                    shortLabel = paletteShortLabel(palette),
                    fullLabel = paletteFullLabel(palette),
                    previewScheme = previewScheme,
                    isSelected = isSelected,
                    checkPainter = checkPainter,
                    onSelect = { onSelectPalette(palette) },
                )
            }
        },
    ) { measurables, constraints ->
        val count = measurables.size
        if (count == 0) {
            return@Layout layout(constraints.minWidth, constraints.minHeight) {}
        }
        val availableWidth = if (constraints.hasBoundedWidth) {
            constraints.maxWidth
        } else {
            constraints.minWidth
        }
        val fitSpacingPx = tileSpacing.roundToPx()
        val scrollSpacingPx = scrollSpacing.roundToPx()
        val minFitWidthPx = minFitTileWidth.roundToPx()
        val scrollWidthPx = scrollTileWidth.roundToPx()
        val totalFitSpacing = fitSpacingPx * (count - 1).coerceAtLeast(0)
        val fitsWithoutScroll = availableWidth >= (minFitWidthPx * count + totalFitSpacing)

        val spacingPx: Int
        val placeables = ArrayList<Placeable>(count)
        var totalTileWidths = 0
        var maxHeight = constraints.minHeight

        if (fitsWithoutScroll && availableWidth > 0) {
            spacingPx = fitSpacingPx
            val usableWidth = (availableWidth - totalFitSpacing).coerceAtLeast(0)
            val baseTileWidth = usableWidth / count
            val remainder = usableWidth % count
            for (index in 0 until count) {
                val tileWidth = baseTileWidth + if (index < remainder) 1 else 0
                val placeable = measurables[index].measure(
                    Constraints(
                        minWidth = tileWidth,
                        maxWidth = tileWidth,
                        minHeight = constraints.minHeight,
                        maxHeight = constraints.maxHeight,
                    ),
                )
                placeables.add(placeable)
                totalTileWidths += placeable.width
                maxHeight = max(maxHeight, placeable.height)
            }
        } else {
            spacingPx = scrollSpacingPx
            val tileConstraints = Constraints(
                minWidth = scrollWidthPx,
                maxWidth = Constraints.Infinity,
                minHeight = constraints.minHeight,
                maxHeight = constraints.maxHeight,
            )
            for (index in 0 until count) {
                val placeable = measurables[index].measure(tileConstraints)
                placeables.add(placeable)
                totalTileWidths += placeable.width
                maxHeight = max(maxHeight, placeable.height)
            }
        }

        val totalWidth = totalTileWidths + spacingPx * (count - 1).coerceAtLeast(0)
        layout(totalWidth, maxHeight) {
            var x = 0
            for (i in 0 until count) {
                val placeable = placeables[i]
                placeable.placeRelative(x, 0)
                x += placeable.width + spacingPx
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PaletteSwatchOption(
    shortLabel: String,
    fullLabel: String,
    previewScheme: ColorScheme,
    isSelected: Boolean,
    checkPainter: androidx.compose.ui.graphics.painter.Painter,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val containerColor = if (isSelected) {
        MaterialTheme.colorScheme.secondaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerLowest
    }
    val labelColor = if (isSelected) {
        MaterialTheme.colorScheme.onSecondaryContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    val tileModifier = modifier
        .heightIn(min = 78.dp)
        .clip(PaletteTileShape)
        .background(containerColor)
        .then(
            if (isSelected) {
                Modifier.border(1.5.dp, MaterialTheme.colorScheme.primary, PaletteTileShape)
            } else {
                Modifier
            },
        )
        .selectable(
            selected = isSelected,
            role = Role.RadioButton,
            onClick = onSelect,
        )
        .semantics(mergeDescendants = true) {
            contentDescription = fullLabel
        }

    Column(
        modifier = tileModifier.padding(horizontal = 6.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        PaletteSwatchCircle(
            previewScheme = previewScheme,
            isSelected = isSelected,
            checkPainter = checkPainter,
        )

        Text(
            text = shortLabel,
            style = if (isSelected) {
                MaterialTheme.typography.labelSmallEmphasized
            } else {
                MaterialTheme.typography.labelSmall
            },
            color = labelColor,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.semantics { hideFromAccessibility() },
        )
    }
}

@Composable
private fun PaletteSwatchCircle(
    previewScheme: ColorScheme,
    isSelected: Boolean,
    checkPainter: androidx.compose.ui.graphics.painter.Painter,
    modifier: Modifier = Modifier,
) {
    val primaryContainerColor = previewScheme.primaryContainer
    val primaryColor = previewScheme.primary
    val tertiaryColor = previewScheme.tertiary
    val outlineVariantColor = previewScheme.outlineVariant

    Box(
        modifier = modifier
            .size(40.dp)
            .drawWithCache {
                val strokePx = 1.dp.toPx()
                val inset = strokePx / 2f
                val arcSize = Size(size.width - strokePx, size.height - strokePx)
                val topLeft = Offset(inset, inset)
                val outlineRadius = (size.minDimension - strokePx) / 2f
                val outlineStroke = Stroke(width = strokePx)
                onDrawBehind {
                    drawArc(
                        color = primaryContainerColor,
                        startAngle = 180f,
                        sweepAngle = 180f,
                        useCenter = true,
                        topLeft = topLeft,
                        size = arcSize,
                    )
                    drawArc(
                        color = primaryColor,
                        startAngle = 90f,
                        sweepAngle = 90f,
                        useCenter = true,
                        topLeft = topLeft,
                        size = arcSize,
                    )
                    drawArc(
                        color = tertiaryColor,
                        startAngle = 0f,
                        sweepAngle = 90f,
                        useCenter = true,
                        topLeft = topLeft,
                        size = arcSize,
                    )
                    drawCircle(
                        color = outlineVariantColor,
                        radius = outlineRadius,
                        style = outlineStroke,
                    )
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        if (isSelected) {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .background(previewScheme.primary, CircleShape)
                    .border(1.5.dp, previewScheme.surface, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = checkPainter,
                    contentDescription = null,
                    tint = previewScheme.onPrimary,
                    modifier = Modifier.size(13.dp),
                )
            }
        }
    }
}

@Composable
private fun themeModeLabel(mode: ThemeMode): String = when (mode) {
    ThemeMode.SYSTEM -> stringResource(R.string.settings_theme_mode_system)
    ThemeMode.LIGHT -> stringResource(R.string.settings_theme_mode_light)
    ThemeMode.DARK -> stringResource(R.string.settings_theme_mode_dark)
}

@Composable
private fun themeModeSummary(mode: ThemeMode): String = when (mode) {
    ThemeMode.SYSTEM -> stringResource(R.string.settings_theme_mode_system_summary)
    ThemeMode.LIGHT -> stringResource(R.string.settings_theme_mode_light_summary)
    ThemeMode.DARK -> stringResource(R.string.settings_theme_mode_dark_summary)
}

@Composable
private fun paletteShortLabel(palette: AppColorPalette): String = when (palette) {
    AppColorPalette.DYNAMIC -> stringResource(R.string.settings_theme_palette_dynamic_short)
    AppColorPalette.BOTANICAL_SAGE -> stringResource(R.string.settings_theme_palette_sage_short)
    AppColorPalette.TERRACOTTA_HARVEST -> stringResource(R.string.settings_theme_palette_terracotta_short)
    AppColorPalette.COASTAL_SLATE -> stringResource(R.string.settings_theme_palette_slate_short)
    AppColorPalette.PLUM_ORCHARD -> stringResource(R.string.settings_theme_palette_plum_short)
}

@Composable
private fun paletteFullLabel(palette: AppColorPalette): String = when (palette) {
    AppColorPalette.DYNAMIC -> stringResource(R.string.settings_theme_palette_dynamic_full)
    AppColorPalette.BOTANICAL_SAGE -> stringResource(R.string.settings_theme_palette_sage_full)
    AppColorPalette.TERRACOTTA_HARVEST -> stringResource(R.string.settings_theme_palette_terracotta_full)
    AppColorPalette.COASTAL_SLATE -> stringResource(R.string.settings_theme_palette_slate_full)
    AppColorPalette.PLUM_ORCHARD -> stringResource(R.string.settings_theme_palette_plum_full)
}

@Preview(name = "Theme Selector Light Sage", widthDp = 412, showBackground = true)
@Composable
private fun ThemeSettingsSectionLightSagePreview() {
    KcalioTheme(darkTheme = false, palette = AppColorPalette.BOTANICAL_SAGE) {
        Surface(color = MaterialTheme.colorScheme.surface) {
            ThemeSettingsSection(
                themePreferences = ThemePreferences(
                    mode = ThemeMode.SYSTEM,
                    palette = AppColorPalette.BOTANICAL_SAGE,
                ),
                onSelectThemeMode = {},
                onSelectColorPalette = {},
                dynamicColorSupported = true,
                modifier = Modifier.padding(16.dp),
            )
        }
    }
}

@Preview(name = "Theme Selector Dark Terracotta", widthDp = 412, showBackground = true)
@Composable
private fun ThemeSettingsSectionDarkTerracottaPreview() {
    KcalioTheme(darkTheme = true, palette = AppColorPalette.TERRACOTTA_HARVEST) {
        Surface(color = MaterialTheme.colorScheme.surface) {
            ThemeSettingsSection(
                themePreferences = ThemePreferences(
                    mode = ThemeMode.DARK,
                    palette = AppColorPalette.TERRACOTTA_HARVEST,
                ),
                onSelectThemeMode = {},
                onSelectColorPalette = {},
                dynamicColorSupported = true,
                modifier = Modifier.padding(16.dp),
            )
        }
    }
}

@Preview(name = "Theme Selector Light Coastal Slate", widthDp = 412, showBackground = true)
@Composable
private fun ThemeSettingsSectionLightSlatePreview() {
    KcalioTheme(darkTheme = false, palette = AppColorPalette.COASTAL_SLATE) {
        Surface(color = MaterialTheme.colorScheme.surface) {
            ThemeSettingsSection(
                themePreferences = ThemePreferences(
                    mode = ThemeMode.LIGHT,
                    palette = AppColorPalette.COASTAL_SLATE,
                ),
                onSelectThemeMode = {},
                onSelectColorPalette = {},
                dynamicColorSupported = false,
                modifier = Modifier.padding(16.dp),
            )
        }
    }
}

@Preview(name = "Theme Selector Dark Plum", widthDp = 412, showBackground = true)
@Composable
private fun ThemeSettingsSectionDarkPlumPreview() {
    KcalioTheme(darkTheme = true, palette = AppColorPalette.PLUM_ORCHARD) {
        Surface(color = MaterialTheme.colorScheme.surface) {
            ThemeSettingsSection(
                themePreferences = ThemePreferences(
                    mode = ThemeMode.DARK,
                    palette = AppColorPalette.PLUM_ORCHARD,
                ),
                onSelectThemeMode = {},
                onSelectColorPalette = {},
                dynamicColorSupported = true,
                modifier = Modifier.padding(16.dp),
            )
        }
    }
}
