package com.kcalio.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColor
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.kcalio.app.R
import com.kcalio.app.domain.model.FoodPortion
import com.kcalio.app.domain.model.PortionFormatter
import com.kcalio.app.domain.model.PortionUnitNormalizer
import com.kcalio.app.domain.model.StandardPortionUnit
import com.kcalio.app.ui.theme.DataNumeralMediumStyle
import com.kcalio.app.ui.theme.DataNumeralSmallStyle
import com.kcalio.app.ui.theme.KcalioTheme

/**
 * Input-matched Material 3 Expressive trigger for opening an inline unit selector tray.
 * Matches `TextField`'s 56dp height and 16dp rounded geometry so Quantity + Unit read as a
 * cohesive control pair instead of a detached floating button + overflowing popup.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun UnitFieldTrigger(
    selectedUnitLabel: String,
    expanded: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    caption: String = "Unit",
    supportingDetail: String? = null,
    unexpandedContainerColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    unexpandedBorderColor: Color? = null,
) {
    val motionScheme = MaterialTheme.motionScheme
    val effectsSpec = motionScheme.fastEffectsSpec<Color>()
    val spatialSpec = motionScheme.fastSpatialSpec<Float>()
    val transition = updateTransition(targetState = expanded, label = "unit_trigger")

    val containerColorState = transition.animateColor(
        transitionSpec = { effectsSpec },
        label = "unit_trigger_container",
    ) { isExpanded ->
        if (isExpanded) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            unexpandedContainerColor
        }
    }
    val labelColorState = transition.animateColor(
        transitionSpec = { effectsSpec },
        label = "unit_trigger_caption",
    ) { isExpanded ->
        if (isExpanded) {
            MaterialTheme.colorScheme.onSecondaryContainer
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        }
    }
    val valueColorState = transition.animateColor(
        transitionSpec = { effectsSpec },
        label = "unit_trigger_value",
    ) { isExpanded ->
        if (isExpanded) {
            MaterialTheme.colorScheme.onSecondaryContainer
        } else {
            MaterialTheme.colorScheme.onSurface
        }
    }
    val chevronRotationState = transition.animateFloat(
        transitionSpec = { spatialSpec },
        label = "unit_trigger_chevron",
    ) { isExpanded ->
        if (isExpanded) 180f else 0f
    }
    val border = if (!expanded && unexpandedBorderColor != null) {
        BorderStroke(1.dp, unexpandedBorderColor)
    } else {
        null
    }

    val stateDesc = if (expanded) "Expanded" else "Collapsed"
    val cdText = if (supportingDetail != null) {
        "$caption: $selectedUnitLabel ($supportingDetail)"
    } else {
        "$caption: $selectedUnitLabel"
    }

    Surface(
        onClick = onClick,
        shape = TextFieldDefaults.roundedShape,
        color = Color.Transparent,
        border = border,
        modifier = modifier
            .heightIn(min = 56.dp)
            .semantics {
                role = Role.DropdownList
                stateDescription = stateDesc
                contentDescription = cdText
            },
    ) {
        Row(
            modifier = Modifier
                .drawBehind { drawRect(containerColorState.value) }
                .padding(start = 14.dp, end = 10.dp, top = 7.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(
                modifier = Modifier.weight(1f, fill = false),
                verticalArrangement = Arrangement.spacedBy(1.dp),
            ) {
                BasicText(
                    text = if (supportingDetail != null) "$caption · $supportingDetail" else caption,
                    style = MaterialTheme.typography.labelSmall,
                    color = { labelColorState.value },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                BasicText(
                    text = selectedUnitLabel,
                    style = MaterialTheme.typography.titleSmallEmphasized,
                    color = { valueColorState.value },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(modifier = Modifier.width(6.dp))
            Icon(
                painter = painterResource(R.drawable.ic_keyboard_arrow_down),
                contentDescription = null,
                tint = { labelColorState.value },
                modifier = Modifier
                    .size(20.dp)
                    .graphicsLayer { rotationZ = chevronRotationState.value }
                    .semantics { hideFromAccessibility() },
            )
        }
    }
}

/**
 * Inline Material 3 Expressive preset unit tray for forms (Quick Add, Custom Food).
 * Stays cleanly inside its parent sheet with wrapping chip groups, two selection cues
 * (checkmark + tonal secondaryContainer pill morph), and zero floating popup overflow.
 */
@OptIn(
    ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalLayoutApi::class,
)
@Composable
fun PresetUnitSelectorTray(
    expanded: Boolean,
    selectedUnitKey: String,
    commonUnits: List<String>,
    weightVolumeUnits: List<String>,
    customUnitKey: String?,
    onSelectUnit: (String) -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    chipUnselectedContainerColor: Color = MaterialTheme.colorScheme.surfaceContainerLowest,
) {
    AnimatedVisibility(
        visible = expanded,
        enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) +
            expandVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
        exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
            shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
        modifier = modifier.fillMaxWidth(),
    ) {
        val chipColors = FilterChipDefaults.filterChipColors(
            containerColor = chipUnselectedContainerColor,
            labelColor = MaterialTheme.colorScheme.onSurface,
            iconColor = MaterialTheme.colorScheme.onSurfaceVariant,
            selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
            selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
            selectedLeadingIconColor = MaterialTheme.colorScheme.onSecondaryContainer,
        )

        Surface(
            shape = RoundedCornerShape(20.dp),
            color = containerColor,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (commonUnits.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                        Text(
                            text = stringResource(R.string.unit_group_common),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .padding(bottom = 2.dp)
                                .semantics { heading() },
                        )
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(0.dp),
                        ) {
                            commonUnits.forEach { unit ->
                                val isSelected = selectedUnitKey == unit
                                UnitPresetChip(
                                    label = unit,
                                    selected = isSelected,
                                    isCustom = false,
                                    colors = chipColors,
                                    onClick = { onSelectUnit(unit) },
                                )
                            }
                        }
                    }
                }

                if (weightVolumeUnits.isNotEmpty() || customUnitKey != null) {
                    Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                        Text(
                            text = stringResource(R.string.unit_group_weight_volume),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .padding(bottom = 2.dp)
                                .semantics { heading() },
                        )
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(0.dp),
                        ) {
                            weightVolumeUnits.forEach { unit ->
                                val isSelected = selectedUnitKey == unit
                                UnitPresetChip(
                                    label = unit,
                                    selected = isSelected,
                                    isCustom = false,
                                    colors = chipColors,
                                    onClick = { onSelectUnit(unit) },
                                )
                            }
                            if (customUnitKey != null) {
                                UnitPresetChip(
                                    label = stringResource(R.string.unit_option_custom),
                                    selected = selectedUnitKey == customUnitKey,
                                    isCustom = true,
                                    colors = chipColors,
                                    onClick = { onSelectUnit(customUnitKey) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun UnitPresetChip(
    label: String,
    selected: Boolean,
    isCustom: Boolean,
    colors: androidx.compose.material3.SelectableChipColors,
    onClick: () -> Unit,
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        shapes = FilterChipDefaults.shapes(),
        colors = colors,
        border = null,
        leadingIcon = if (selected) {
            {
                Icon(
                    painter = painterResource(R.drawable.ic_check),
                    contentDescription = null,
                    modifier = Modifier.size(FilterChipDefaults.IconSize),
                )
            }
        } else if (isCustom) {
            {
                Icon(
                    painter = painterResource(R.drawable.ic_edit),
                    contentDescription = null,
                    modifier = Modifier.size(FilterChipDefaults.IconSize),
                )
            }
        } else {
            null
        },
        label = {
            Text(
                text = label,
                style = if (selected) {
                    MaterialTheme.typography.labelLargeEmphasized
                } else {
                    MaterialTheme.typography.labelLarge
                },
                maxLines = 1,
                softWrap = false,
            )
        },
        modifier = Modifier.semantics { role = Role.RadioButton },
    )
}

/**
 * Inline Material 3 Expressive food portion tray (for Catalog, Custom Food logging, and AI Review).
 * Renders food-specific portions as SegmentedListItems with tabular gram weights on the right,
 * and universal weight units (`g`, `oz`) as a compact connected ToggleButton pair below.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun FoodPortionSelectorTray(
    expanded: Boolean,
    availablePortions: List<FoodPortion>,
    selectedUnitLabel: String,
    onSelectPortion: (FoodPortion) -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    itemContainerColor: Color = MaterialTheme.colorScheme.surfaceContainerLowest,
) {
    val foodPortions = remember(availablePortions) {
        availablePortions.filter {
            !it.isUniversal && !it.unitLabel.equals(StandardPortionUnit.OUNCE.singular, ignoreCase = true)
        }
    }
    val weightPortions = remember(availablePortions) {
        availablePortions.filter {
            it.isUniversal || it.unitLabel.equals(StandardPortionUnit.OUNCE.singular, ignoreCase = true)
        }
    }

    AnimatedVisibility(
        visible = expanded,
        enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) +
            expandVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
        exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
            shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
        modifier = modifier.fillMaxWidth(),
    ) {
        val segmentedColors = ListItemDefaults.segmentedColors(
            containerColor = itemContainerColor,
            contentColor = MaterialTheme.colorScheme.onSurface,
            supportingContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            trailingContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
            selectedContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            selectedLeadingContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            selectedSupportingContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            selectedTrailingContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        )
        val weightToggleColors = ToggleButtonDefaults.colors(
            containerColor = itemContainerColor,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            checkedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
            checkedContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        )

        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = containerColor,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (foodPortions.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = stringResource(R.string.portion_unit_group_food),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .padding(horizontal = 4.dp)
                                .semantics { heading() },
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                            foodPortions.forEachIndexed { index, portion ->
                                val isSelected = portion.unitLabel.equals(
                                    selectedUnitLabel,
                                    ignoreCase = true,
                                )
                                SegmentedListItem(
                                    selected = isSelected,
                                    onClick = { onSelectPortion(portion) },
                                    shapes = ListItemDefaults.segmentedShapes(
                                        index = index,
                                        count = foodPortions.size,
                                    ),
                                    colors = segmentedColors,
                                    leadingContent = if (isSelected) {
                                        {
                                            Icon(
                                                painter = painterResource(R.drawable.ic_check),
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                    } else {
                                        null
                                    },
                                    trailingContent = {
                                        Text(
                                            text = "${PortionFormatter.formatQuantity(portion.gramsPerUnit)}g",
                                            style = DataNumeralSmallStyle,
                                            maxLines = 1,
                                        )
                                    },
                                    modifier = Modifier.semantics { role = Role.RadioButton },
                                ) {
                                    Text(
                                        text = portion.unitLabel,
                                        style = if (isSelected) {
                                            MaterialTheme.typography.titleSmallEmphasized
                                        } else {
                                            MaterialTheme.typography.bodyMedium
                                        },
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }

                if (weightPortions.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = stringResource(R.string.portion_unit_group_weight),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .padding(horizontal = 4.dp)
                                .semantics { heading() },
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
                        ) {
                            weightPortions.forEachIndexed { index, portion ->
                                val isSelected = portion.unitLabel.equals(
                                    selectedUnitLabel,
                                    ignoreCase = true,
                                )
                                val shapes = when {
                                    weightPortions.size == 1 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                                    index == 0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                                    index == weightPortions.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                                }
                                val displayLabel = when {
                                    PortionUnitNormalizer.isGramUnit(portion.unitLabel) ->
                                        stringResource(R.string.portion_unit_grams_chip)
                                    portion.unitLabel.equals(StandardPortionUnit.OUNCE.singular, ignoreCase = true) ->
                                        stringResource(R.string.portion_unit_ounces_chip)
                                    else -> portion.unitLabel
                                }
                                ToggleButton(
                                    checked = isSelected,
                                    onCheckedChange = { onSelectPortion(portion) },
                                    shapes = shapes,
                                    colors = weightToggleColors,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .semantics { role = Role.RadioButton },
                                ) {
                                    if (isSelected) {
                                        Icon(
                                            painter = painterResource(R.drawable.ic_check),
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                    }
                                    Text(
                                        text = displayLabel,
                                        style = if (isSelected) {
                                            DataNumeralMediumStyle
                                        } else {
                                            MaterialTheme.typography.labelLarge
                                        },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Preview(name = "Preset Unit Selector Light", widthDp = 390, showBackground = true)
@Composable
private fun PresetUnitSelectorLightPreview() {
    KcalioTheme(darkTheme = false, dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                UnitFieldTrigger(
                    selectedUnitLabel = "tsp",
                    expanded = true,
                    onClick = {},
                    modifier = Modifier.fillMaxWidth(),
                )
                PresetUnitSelectorTray(
                    expanded = true,
                    selectedUnitKey = "tsp",
                    commonUnits = listOf("serving", "piece", "slice", "cup", "bowl", "tbsp", "tsp", "pack"),
                    weightVolumeUnits = listOf("g", "oz", "ml"),
                    customUnitKey = "__custom__",
                    onSelectUnit = {},
                )
            }
        }
    }
}

@Preview(name = "Food Portion Tray Dark", widthDp = 390, showBackground = true)
@Composable
private fun FoodPortionTrayDarkPreview() {
    KcalioTheme(darkTheme = true, dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                UnitFieldTrigger(
                    selectedUnitLabel = "slice",
                    supportingDetail = "95g",
                    expanded = true,
                    onClick = {},
                    modifier = Modifier.fillMaxWidth(),
                )
                FoodPortionSelectorTray(
                    expanded = true,
                    availablePortions = PortionUnitNormalizer.buildAvailablePortions(
                        listOf(
                            FoodPortion(unitLabel = "slice", gramsPerUnit = 95.0, defaultQuantity = 1.0, sortOrder = 0),
                            FoodPortion(unitLabel = "whole pizza", gramsPerUnit = 760.0, defaultQuantity = 1.0, sortOrder = 1),
                            FoodPortion(unitLabel = "cup, chopped", gramsPerUnit = 140.0, defaultQuantity = 1.0, sortOrder = 2),
                        ),
                    ),
                    selectedUnitLabel = "slice",
                    onSelectPortion = {},
                )
            }
        }
    }
}
