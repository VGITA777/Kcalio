package com.kcalio.app.ui.components

import android.content.res.Configuration
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.computedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Devices
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kcalio.app.R
import com.kcalio.app.domain.model.FoodPortion
import com.kcalio.app.domain.model.PortionFormatter
import com.kcalio.app.domain.model.PortionUnitNormalizer
import com.kcalio.app.ui.theme.DataNumeralMediumStyle
import com.kcalio.app.ui.theme.DataNumeralSmallStyle
import com.kcalio.app.ui.theme.DataNumeralTitleStyle
import com.kcalio.app.ui.theme.HeroKcalNumeralStyle
import com.kcalio.app.ui.theme.KcalioTheme
import com.kcalio.app.ui.theme.MacroColorRole
import kotlinx.coroutines.flow.drop
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

@Preview(
    name = "Phone Light",
    device = Devices.PHONE,
    showBackground = true,
    uiMode = Configuration.UI_MODE_NIGHT_NO,
)
@Preview(
    name = "Phone Dark",
    device = Devices.PHONE,
    showBackground = true,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Preview(
    name = "Foldable Light",
    device = Devices.FOLDABLE,
    showBackground = true,
    uiMode = Configuration.UI_MODE_NIGHT_NO,
)
@Preview(
    name = "Foldable Dark",
    device = Devices.FOLDABLE,
    showBackground = true,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Preview(
    name = "Tablet Light",
    device = Devices.TABLET,
    showBackground = true,
    uiMode = Configuration.UI_MODE_NIGHT_NO,
)
@Preview(
    name = "Tablet Dark",
    device = Devices.TABLET,
    showBackground = true,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Preview(
    name = "Desktop Light",
    device = Devices.DESKTOP,
    showBackground = true,
    uiMode = Configuration.UI_MODE_NIGHT_NO,
)
@Preview(
    name = "Desktop Dark",
    device = Devices.DESKTOP,
    showBackground = true,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
annotation class FormFactorPreviews

class DecimalInputTransformation(
    private val maxLength: Int = 10,
) : InputTransformation {
    override fun TextFieldBuffer.transformInput() {
        val current = asCharSequence()
        var separators = 0
        val valid = current.length <= maxLength && current.all { ch ->
            when {
                ch.isDigit() -> true
                ch == '.' || ch == ',' -> {
                    separators += 1
                    separators <= 1
                }
                else -> false
            }
        }
        if (!valid) {
            revertAllChanges()
        }
    }
}

private sealed interface UnitPresetAction {
    data class SetQuantity(val quantity: Double) : UnitPresetAction
    data class AddQuantity(val delta: Double) : UnitPresetAction
}

private data class UnitPortionPreset(
    val id: String,
    val label: String,
    val action: UnitPresetAction,
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PortionInputSection(
    foodName: String,
    kcalPer100g: Double,
    proteinPer100g: Double,
    carbsPer100g: Double,
    fatPer100g: Double,
    portions: List<FoodPortion>,
    quantityState: TextFieldState,
    selectedUnit: String,
    onSelectUnit: (newUnit: String, convertedQuantityText: String) -> Unit,
    validationError: String?,
    onClearError: () -> Unit,
    imeAction: ImeAction = ImeAction.Done,
    modifier: Modifier = Modifier,
    initialUnitTrayExpanded: Boolean = false,
    fadeSurfaceColor: Color = Color.Unspecified,
) {
    val availablePortions = remember(portions) {
        PortionUnitNormalizer.buildAvailablePortions(portions)
    }
    val defaultFoodPortion = remember(availablePortions) {
        availablePortions.firstOrNull {
            !it.isUniversal && !it.unitLabel.equals("oz", ignoreCase = true)
        } ?: availablePortions.firstOrNull { !it.isUniversal }
    }
    val normalizedSelectedUnit = PortionUnitNormalizer.normalizeUnitLabel(selectedUnit)
    val activePortion = remember(availablePortions, normalizedSelectedUnit) {
        availablePortions.firstOrNull {
            it.unitLabel.equals(normalizedSelectedUnit, ignoreCase = true)
        } ?: availablePortions.firstOrNull {
            PortionUnitNormalizer.isGramUnit(it.unitLabel)
        } ?: availablePortions.first()
    }

    val currentOnClearError by rememberUpdatedState(onClearError)
    LaunchedEffect(quantityState) {
        snapshotFlow { quantityState.text.toString() }
            .drop(1)
            .collect {
                currentOnClearError()
            }
    }

    // Keep derived states as State holders so typing quantity only invalidates the hero card
    // and preset buttons, not the TextField, UnitFieldTrigger, or unit tray.
    val parsedQuantityState = remember(quantityState) {
        computedStateOf {
            parsePositivePortionDecimal(quantityState.text.toString())
        }
    }
    val totalGramsState = remember(quantityState, activePortion) {
        computedStateOf {
            val qty = parsedQuantityState.value ?: return@computedStateOf null
            val grams = qty * activePortion.gramsPerUnit
            grams.takeIf { it.isFinite() && it > 0.0 && it <= 1_000_000_000.0 }
        }
    }

    val fieldColors = TextFieldDefaults.tonalColors().copy(
        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
    )

    val useInlineToggleBar = remember(availablePortions) {
        availablePortions.size <= 3 && availablePortions.all { it.unitLabel.length <= 12 }
    }
    var unitTrayExpanded by rememberSaveable(foodName) { mutableStateOf(initialUnitTrayExpanded) }

    val handleSelectPortion: (FoodPortion) -> Unit = { newPortion ->
        unitTrayExpanded = false
        if (!newPortion.unitLabel.equals(activePortion.unitLabel, ignoreCase = true)) {
            val convertedText = convertQuantityForPortionSwitch(
                currentQuantityText = quantityState.text.toString(),
                fromPortion = activePortion,
                toPortion = newPortion,
            )
            onSelectUnit(newPortion.unitLabel, convertedText)
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        PortionHeroNutritionCard(
            foodName = foodName,
            kcalPer100g = kcalPer100g,
            proteinPer100g = proteinPer100g,
            carbsPer100g = carbsPer100g,
            fatPer100g = fatPer100g,
            quantityProvider = { parsedQuantityState.value },
            activePortion = activePortion,
            totalGramsProvider = { totalGramsState.value },
            defaultFoodPortion = defaultFoodPortion,
        )

        if (useInlineToggleBar) {
            TextField(
                state = quantityState,
                label = { Text(stringResource(R.string.portion_amount_label)) },
                textStyle = DataNumeralTitleStyle,
                inputTransformation = SharedInputTransformations.Decimal10,
                trailingIcon = {
                    Surface(
                        shape = CircleShape,
                        color = if (validationError != null) {
                            MaterialTheme.colorScheme.errorContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                        modifier = Modifier.padding(end = 8.dp),
                    ) {
                        Text(
                            text = activePortion.unitLabel,
                            style = DataNumeralSmallStyle,
                            color = if (validationError != null) {
                                MaterialTheme.colorScheme.onErrorContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                },
                isError = validationError != null,
                lineLimits = TextFieldLineLimits.SingleLine,
                shape = TextFieldDefaults.roundedShape,
                colors = fieldColors,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Decimal,
                    imeAction = imeAction,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            val unitSupportingDetail = if (activePortion.isUniversal) {
                null
            } else {
                "${PortionFormatter.formatQuantity(activePortion.gramsPerUnit)}g"
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextField(
                    state = quantityState,
                    label = { Text(stringResource(R.string.portion_amount_label)) },
                    textStyle = DataNumeralTitleStyle,
                    inputTransformation = SharedInputTransformations.Decimal10,
                    isError = validationError != null,
                    lineLimits = TextFieldLineLimits.SingleLine,
                    shape = TextFieldDefaults.roundedShape,
                    colors = fieldColors,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Decimal,
                        imeAction = imeAction,
                    ),
                    modifier = Modifier.weight(1f),
                )
                UnitFieldTrigger(
                    selectedUnitLabel = activePortion.unitLabel,
                    supportingDetail = unitSupportingDetail,
                    expanded = unitTrayExpanded,
                    onClick = { unitTrayExpanded = !unitTrayExpanded },
                    modifier = Modifier.weight(1f),
                )
            }
        }

        AnimatedVisibility(
            visible = validationError != null,
            enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) +
                expandVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
            exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
                shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
        ) {
            Text(
                text = validationError.orEmpty(),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }

        if (useInlineToggleBar) {
            InlinePortionToggleBar(
                availablePortions = availablePortions,
                activePortion = activePortion,
                onSelectUnit = handleSelectPortion,
            )
        } else {
            FoodPortionSelectorTray(
                expanded = unitTrayExpanded,
                availablePortions = availablePortions,
                selectedUnitLabel = activePortion.unitLabel,
                onSelectPortion = handleSelectPortion,
            )
        }

        val presets = remember(activePortion, defaultFoodPortion) {
            buildUnitAwarePortionPresets(
                activePortion = activePortion,
                defaultFoodPortion = defaultFoodPortion,
            )
        }
        PortionPresetsRow(
            presets = presets,
            quantityState = quantityState,
            parsedQuantityProvider = { parsedQuantityState.value },
            fadeSurfaceColor = fadeSurfaceColor,
            onClearError = onClearError,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PortionPresetsRow(
    presets: List<UnitPortionPreset>,
    quantityState: TextFieldState,
    parsedQuantityProvider: () -> Double?,
    fadeSurfaceColor: Color,
    onClearError: () -> Unit,
) {
    val presetScrollState = rememberScrollState()
    val presetHeight = ButtonDefaults.ExtraSmallContainerHeight
    val parsedQuantity = parsedQuantityProvider()

    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .horizontalFadingEdge(
                scrollState = presetScrollState,
                surfaceColor = fadeSurfaceColor,
            )
            .horizontalScroll(presetScrollState),
    ) {
        presets.forEach { preset ->
            val isActiveExact = when (val action = preset.action) {
                is UnitPresetAction.SetQuantity ->
                    parsedQuantity != null && abs(parsedQuantity - action.quantity) < 0.01
                is UnitPresetAction.AddQuantity -> false
            }
            val onPresetClick = {
                val nextQty = when (val action = preset.action) {
                    is UnitPresetAction.SetQuantity -> action.quantity
                    is UnitPresetAction.AddQuantity ->
                        (parseNonNegativePortionDecimal(quantityState.text.toString()) ?: 0.0) + action.delta
                }
                quantityState.setTextAndPlaceCursorAtEnd(PortionFormatter.formatQuantity(nextQty))
                onClearError()
            }
            if (isActiveExact) {
                FilledTonalButton(
                    onClick = onPresetClick,
                    shape = ButtonDefaults.squareShape,
                    contentPadding = ButtonDefaults.contentPaddingFor(presetHeight),
                    modifier = Modifier.defaultMinSize(minHeight = presetHeight),
                ) {
                    Text(
                        text = preset.label,
                        style = DataNumeralSmallStyle,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            } else {
                OutlinedButton(
                    onClick = onPresetClick,
                    shape = ButtonDefaults.squareShape,
                    contentPadding = ButtonDefaults.contentPaddingFor(presetHeight),
                    modifier = Modifier.defaultMinSize(minHeight = presetHeight),
                ) {
                    Text(
                        text = preset.label,
                        style = DataNumeralSmallStyle,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PortionHeroNutritionCard(
    foodName: String,
    kcalPer100g: Double,
    proteinPer100g: Double,
    carbsPer100g: Double,
    fatPer100g: Double,
    quantityProvider: () -> Double?,
    activePortion: FoodPortion,
    totalGramsProvider: () -> Double?,
    defaultFoodPortion: FoodPortion?,
    modifier: Modifier = Modifier,
) {
    val quantity = quantityProvider()
    val totalGrams = totalGramsProvider()
    val macroColors = KcalioTheme.macroColors
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier
            .fillMaxWidth()
            .semantics {
                if (foodName.isNotBlank()) {
                    stateDescription = foodName
                }
            },
    ) {
        if (quantity == null || totalGrams == null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_nutrition),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .size(20.dp)
                        .semantics { hideFromAccessibility() },
                )
                Text(
                    text = stringResource(R.string.portion_enter_positive_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            val scale = totalGrams / 100.0
            val targetKcal = (kcalPer100g * scale).roundToInt().coerceAtLeast(0)
            val scaledProtein = proteinPer100g * scale
            val scaledCarbs = carbsPer100g * scale
            val scaledFat = fatPer100g * scale
            val equivalenceBadge = PortionFormatter.formatHeroEquivalenceBadge(
                quantity = quantity,
                unitLabel = activePortion.unitLabel,
                totalGrams = totalGrams,
                defaultPortion = defaultFoodPortion,
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top,
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        AnimatedPortionKcalText(
                            targetKcal = targetKcal,
                            modifier = Modifier.alignByBaseline(),
                        )
                        Text(
                            text = stringResource(R.string.portion_kcal_unit),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.alignByBaseline(),
                        )
                    }

                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                    ) {
                        Text(
                            text = equivalenceBadge,
                            style = DataNumeralSmallStyle,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PortionMacroCapsule(
                        label = stringResource(R.string.portion_macro_protein),
                        grams = scaledProtein,
                        role = macroColors.protein,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    )
                    PortionMacroCapsule(
                        label = stringResource(R.string.portion_macro_carbs),
                        grams = scaledCarbs,
                        role = macroColors.carbs,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    )
                    PortionMacroCapsule(
                        label = stringResource(R.string.portion_macro_fat),
                        grams = scaledFat,
                        role = macroColors.fat,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AnimatedPortionKcalText(
    targetKcal: Int,
    modifier: Modifier = Modifier,
) {
    val animatedKcal by animateIntAsState(
        targetValue = targetKcal,
        animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "portion_scaled_kcal",
    )
    Text(
        text = formatPortionKcal(animatedKcal.coerceAtLeast(0)),
        style = PortionHeroNumeralStyle,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = modifier,
    )
}

private val PortionHeroNumeralStyle = HeroKcalNumeralStyle.copy(
    fontSize = 36.sp,
    lineHeight = 42.sp,
)

@Composable
private fun PortionMacroCapsule(
    label: String,
    grams: Double,
    role: MacroColorRole,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        modifier = modifier.semantics(mergeDescendants = true) {},
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .background(role.color, CircleShape)
                        .semantics { hideFromAccessibility() },
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            Text(
                text = "${formatMacroGrams(grams)}g",
                style = DataNumeralMediumStyle,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun InlinePortionToggleBar(
    availablePortions: List<FoodPortion>,
    activePortion: FoodPortion,
    onSelectUnit: (FoodPortion) -> Unit,
    modifier: Modifier = Modifier,
) {
    val toggleColors = ToggleButtonDefaults.colors(
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        checkedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
        checkedContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    )
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
    ) {
        availablePortions.forEachIndexed { index, portion ->
            val isSelected = portion.unitLabel.equals(activePortion.unitLabel, ignoreCase = true)
            val shapes = when (index) {
                0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                availablePortions.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
            }
            ToggleButton(
                checked = isSelected,
                onCheckedChange = { onSelectUnit(portion) },
                shapes = shapes,
                colors = toggleColors,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .semantics { role = Role.RadioButton },
            ) {
                Text(
                    text = portion.unitLabel,
                    style = if (isSelected) {
                        MaterialTheme.typography.labelLargeEmphasized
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

fun snapConvertedQuantity(raw: Double): Double {
    if (!raw.isFinite() || raw <= 0.0) return 1.0
    val nearestHalf = (raw * 2.0).roundToInt() / 2.0
    return if (nearestHalf >= 0.5 && abs(raw - nearestHalf) <= 0.03) {
        nearestHalf
    } else {
        raw
    }
}

fun convertQuantityForPortionSwitch(
    currentQuantityText: String,
    fromPortion: FoodPortion,
    toPortion: FoodPortion,
): String {
    val currentQty = parsePositivePortionDecimal(currentQuantityText)
    val rawConverted = if (currentQty != null && fromPortion.gramsPerUnit > 0.0 && toPortion.gramsPerUnit > 0.0) {
        val currentGrams = currentQty * fromPortion.gramsPerUnit
        val rawNext = currentGrams / toPortion.gramsPerUnit
        snapConvertedQuantity(rawNext)
    } else {
        toPortion.defaultQuantity.takeIf { it > 0.0 } ?: 1.0
    }
    val maxQty = if (toPortion.gramsPerUnit > 0.0) {
        (1_000_000_000.0 / toPortion.gramsPerUnit).coerceAtMost(1_000_000_000.0)
    } else {
        1_000_000_000.0
    }
    var clamped = rawConverted.coerceAtMost(maxQty)
    var formatted = formatPortionInputNumber(clamped)
    if (formatted.length > 10) {
        clamped = floor(clamped).coerceIn(1.0, maxQty)
        formatted = formatPortionInputNumber(clamped)
    }
    val reParsed = parsePositivePortionDecimal(formatted)
    if (reParsed == null || reParsed * toPortion.gramsPerUnit > 1_000_000_000.0) {
        val safeFloor = if (maxQty >= 1.0) {
            floor(maxQty)
        } else {
            (floor(maxQty * 10_000.0) / 10_000.0).coerceAtLeast(0.0001)
        }
        formatted = formatPortionInputNumber(safeFloor)
    }
    return formatted
}

fun computeTotalGramsForPortion(
    quantityText: String,
    selectedUnit: String,
    portions: List<FoodPortion>,
): Double? {
    val qty = parsePositivePortionDecimal(quantityText) ?: return null
    val available = PortionUnitNormalizer.buildAvailablePortions(portions)
    val normalizedUnit = PortionUnitNormalizer.normalizeUnitLabel(selectedUnit)
    val portion = available.firstOrNull { it.unitLabel.equals(normalizedUnit, ignoreCase = true) }
        ?: available.firstOrNull { PortionUnitNormalizer.isGramUnit(it.unitLabel) }
        ?: return null
    val grams = qty * portion.gramsPerUnit
    return grams.takeIf { it.isFinite() && it > 0.0 && it <= 1_000_000_000.0 }
}

fun parsePositivePortionDecimal(raw: String): Double? {
    val parsed = raw.trim().replace(',', '.').toDoubleOrNull() ?: return null
    return parsed.takeIf { it.isFinite() && it > 0.0 && it <= 1_000_000_000.0 }
}

fun parseNonNegativePortionDecimal(raw: String): Double? {
    val parsed = raw.trim().replace(',', '.').toDoubleOrNull() ?: return null
    return parsed.takeIf { it.isFinite() && it >= 0.0 && it <= 1_000_000_000.0 }
}

fun formatPortionInputNumber(value: Double): String {
    if (!value.isFinite()) return "0"
    if (value > 0.0 && value < 0.01) {
        val decimal = BigDecimal.valueOf(value)
            .setScale(4, RoundingMode.HALF_UP)
        if (decimal.compareTo(BigDecimal.ZERO) == 0) {
            return "0.0001"
        }
        return decimal.stripTrailingZeros().toPlainString()
    }
    return PortionFormatter.formatQuantity(value)
}

private fun buildUnitAwarePortionPresets(
    activePortion: FoodPortion,
    defaultFoodPortion: FoodPortion?,
): List<UnitPortionPreset> {
    val presets = mutableListOf<UnitPortionPreset>()
    val seen = mutableListOf<Double>()

    fun addExactIfNew(id: String, label: String, quantity: Double) {
        if (!quantity.isFinite() || quantity <= 0.0) return
        if (seen.any { abs(it - quantity) < 0.01 }) return
        seen.add(quantity)
        presets.add(
            UnitPortionPreset(
                id = id,
                label = label,
                action = UnitPresetAction.SetQuantity(quantity),
            )
        )
    }

    when {
        PortionUnitNormalizer.isGramUnit(activePortion.unitLabel) -> {
            if (defaultFoodPortion != null) {
                addExactIfNew(
                    id = "default_food_grams",
                    label = PortionFormatter.formatServingChipLabel(defaultFoodPortion),
                    quantity = defaultFoodPortion.defaultTotalGrams,
                )
            }
            listOf(50.0, 100.0, 150.0, 200.0).forEach { g ->
                addExactIfNew(
                    id = "grams_${g.toInt()}",
                    label = "${g.toInt()}g",
                    quantity = g,
                )
            }
            presets.add(UnitPortionPreset(id = "add_50g", label = "+50g", action = UnitPresetAction.AddQuantity(50.0)))
            presets.add(UnitPortionPreset(id = "add_100g", label = "+100g", action = UnitPresetAction.AddQuantity(100.0)))
        }

        activePortion.unitLabel.equals("oz", ignoreCase = true) -> {
            listOf(1.0, 2.0, 4.0, 6.0).forEach { oz ->
                addExactIfNew(
                    id = "oz_${oz.toInt()}",
                    label = PortionFormatter.formatQuantityWithUnit(oz, "oz"),
                    quantity = oz,
                )
            }
            presets.add(UnitPortionPreset(id = "add_1oz", label = "+1 oz", action = UnitPresetAction.AddQuantity(1.0)))
            presets.add(UnitPortionPreset(id = "add_2oz", label = "+2 oz", action = UnitPresetAction.AddQuantity(2.0)))
        }

        else -> {
            val defaultQty = activePortion.defaultQuantity.takeIf { it > 0.0 } ?: 1.0
            addExactIfNew(
                id = "unit_default",
                label = PortionFormatter.formatQuantityWithUnit(defaultQty, activePortion.unitLabel),
                quantity = defaultQty,
            )
            listOf(0.5, 1.0, 1.5, 2.0, 3.0).forEach { qty ->
                addExactIfNew(
                    id = "unit_${PortionFormatter.formatQuantity(qty)}",
                    label = PortionFormatter.formatQuantityWithUnit(qty, activePortion.unitLabel),
                    quantity = qty,
                )
            }
            presets.add(UnitPortionPreset(id = "add_half", label = "+0.5", action = UnitPresetAction.AddQuantity(0.5)))
            presets.add(UnitPortionPreset(id = "add_one", label = "+1", action = UnitPresetAction.AddQuantity(1.0)))
        }
    }
    return presets
}

private fun formatMacroGrams(value: Double): String {
    if (!value.isFinite() || value < 0.0) return "0.0"
    return String.format(Locale.US, "%.1f", value)
}

private fun formatPortionKcal(value: Int): String {
    return formatLocalizedInteger(value)
}

@FormFactorPreviews
@Composable
private fun PortionInputSectionMultiUnitPreview() {
    KcalioTheme(dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
            val qtyState = rememberTextFieldState(initialText = "2")
            var unit by remember { mutableStateOf("piece") }
            PortionInputSection(
                foodName = "Jollibee Chickenjoy Original",
                kcalPer100g = 268.0,
                proteinPer100g = 20.5,
                carbsPer100g = 10.2,
                fatPer100g = 16.2,
                portions = listOf(
                    FoodPortion(id = 1L, unitLabel = "piece", gramsPerUnit = 120.0, defaultQuantity = 1.0, sortOrder = 0),
                    FoodPortion(id = 2L, unitLabel = "bucket", gramsPerUnit = 960.0, defaultQuantity = 1.0, sortOrder = 1),
                ),
                quantityState = qtyState,
                selectedUnit = unit,
                onSelectUnit = { newUnit, convertedText ->
                    unit = newUnit
                    qtyState.setTextAndPlaceCursorAtEnd(convertedText)
                },
                validationError = null,
                onClearError = {},
                modifier = Modifier.padding(16.dp),
            )
        }
    }
}

@Preview(name = "Multi-Unit Tray Expanded Light", widthDp = 390, showBackground = true)
@Composable
private fun PortionInputSectionExpandedTrayLightPreview() {
    KcalioTheme(darkTheme = false, dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
            val qtyState = rememberTextFieldState(initialText = "2")
            var unit by remember { mutableStateOf("slice") }
            PortionInputSection(
                foodName = "Greenwich Hawaiian Overload Pizza",
                kcalPer100g = 242.0,
                proteinPer100g = 10.2,
                carbsPer100g = 31.0,
                fatPer100g = 8.6,
                portions = listOf(
                    FoodPortion(id = 1L, unitLabel = "slice", gramsPerUnit = 95.0, defaultQuantity = 1.0, sortOrder = 0),
                    FoodPortion(id = 2L, unitLabel = "whole pizza", gramsPerUnit = 760.0, defaultQuantity = 1.0, sortOrder = 1),
                    FoodPortion(id = 3L, unitLabel = "double box", gramsPerUnit = 1520.0, defaultQuantity = 1.0, sortOrder = 2),
                ),
                quantityState = qtyState,
                selectedUnit = unit,
                onSelectUnit = { newUnit, convertedText ->
                    unit = newUnit
                    qtyState.setTextAndPlaceCursorAtEnd(convertedText)
                },
                validationError = null,
                onClearError = {},
                initialUnitTrayExpanded = true,
                modifier = Modifier.padding(16.dp),
            )
        }
    }
}

@Preview(name = "Inline Toggle 3-Unit Light", widthDp = 360, showBackground = true)
@Composable
private fun PortionInputSectionInlineTogglePreview() {
    KcalioTheme(darkTheme = false, dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
            val qtyState = rememberTextFieldState(initialText = "1")
            var unit by remember { mutableStateOf("slice") }
            PortionInputSection(
                foodName = "Sourdough Bread",
                kcalPer100g = 265.0,
                proteinPer100g = 9.0,
                carbsPer100g = 52.0,
                fatPer100g = 1.2,
                portions = listOf(
                    FoodPortion(id = 1L, unitLabel = "slice", gramsPerUnit = 45.0, defaultQuantity = 1.0, sortOrder = 0),
                ),
                quantityState = qtyState,
                selectedUnit = unit,
                onSelectUnit = { newUnit, convertedText ->
                    unit = newUnit
                    qtyState.setTextAndPlaceCursorAtEnd(convertedText)
                },
                validationError = null,
                onClearError = {},
                modifier = Modifier.padding(16.dp),
            )
        }
    }
}
