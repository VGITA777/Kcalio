package com.kcalio.app.ui.barcode

import android.content.res.Configuration
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.computedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.kcalio.app.R
import com.kcalio.app.domain.model.BarcodeNormalizer
import com.kcalio.app.domain.model.BarcodeProduct
import com.kcalio.app.domain.model.BarcodeProductSource
import com.kcalio.app.domain.model.FoodPortion
import com.kcalio.app.domain.model.MealSlot
import com.kcalio.app.domain.model.PortionFormatter
import com.kcalio.app.domain.model.PortionUnitNormalizer
import com.kcalio.app.domain.model.StandardPortionUnit
import com.kcalio.app.ui.components.PortionInputSection
import com.kcalio.app.ui.components.computeTotalGramsForPortion
import com.kcalio.app.ui.diary.MealSlotSelector
import com.kcalio.app.ui.diary.formatInputNumber
import com.kcalio.app.ui.theme.DataNumeralSmallStyle
import com.kcalio.app.ui.theme.KcalioTheme
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ScannedProductLogSheet(
    product: BarcodeProduct,
    isLinkedCustomFood: Boolean,
    fromOpenFoodFacts: Boolean,
    selectedMealSlot: MealSlot,
    isConfirming: Boolean,
    confirmError: String?,
    onSelectMealSlot: (MealSlot) -> Unit,
    onConfirmLog: (
        mealSlot: MealSlot,
        grams: Double,
        saveToMyFoods: Boolean,
        portionQuantity: Double?,
        portionUnit: String?,
        notes: String,
    ) -> Unit,
    onEditNutrition: () -> Unit,
    onScanLabelInstead: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        contentWindowInsets = { WindowInsets(0) },
    ) {
        ScannedProductLogContent(
            product = product,
            isLinkedCustomFood = isLinkedCustomFood,
            fromOpenFoodFacts = fromOpenFoodFacts,
            selectedMealSlot = selectedMealSlot,
            isConfirming = isConfirming,
            confirmError = confirmError,
            onSelectMealSlot = onSelectMealSlot,
            onConfirmLog = onConfirmLog,
            onEditNutrition = onEditNutrition,
            onScanLabelInstead = onScanLabelInstead,
            onDismiss = onDismiss,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
internal fun ScannedProductLogContent(
    product: BarcodeProduct,
    isLinkedCustomFood: Boolean,
    fromOpenFoodFacts: Boolean,
    selectedMealSlot: MealSlot,
    isConfirming: Boolean,
    confirmError: String?,
    onSelectMealSlot: (MealSlot) -> Unit,
    onConfirmLog: (
        mealSlot: MealSlot,
        grams: Double,
        saveToMyFoods: Boolean,
        portionQuantity: Double?,
        portionUnit: String?,
        notes: String,
    ) -> Unit,
    onEditNutrition: () -> Unit,
    onScanLabelInstead: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    cancelButtonLabel: String? = null,
) {
    key(product.barcode, product.lastScannedAt) {
        val defaultPortion = remember(product.portions) {
            product.portions.minByOrNull { it.sortOrder }
        }
        val initialUnit = remember(defaultPortion) {
            defaultPortion?.unitLabel ?: StandardPortionUnit.GRAM.singular
        }
        val initialQuantityText = remember(defaultPortion) {
            if (defaultPortion != null) {
                PortionFormatter.formatQuantity(defaultPortion.defaultQuantity)
            } else {
                "100"
            }
        }

        val quantityState = rememberTextFieldState(initialText = initialQuantityText)
        var selectedUnit by rememberSaveable(product.barcode) { mutableStateOf(initialUnit) }
        val notesState = rememberTextFieldState()
        var saveToMyFoods by rememberSaveable(product.barcode) {
            mutableStateOf(isLinkedCustomFood)
        }
        var validationError by rememberSaveable(product.barcode) { mutableStateOf<String?>(null) }

        val totalGramsState = remember(quantityState, product.portions) {
            computedStateOf {
                computeTotalGramsForPortion(
                    quantityText = quantityState.text.toString(),
                    selectedUnit = selectedUnit,
                    portions = product.portions,
                )
            }
        }
        val liveKcalState = remember(product.kcalPer100g, totalGramsState) {
            computedStateOf {
                val grams = totalGramsState.value ?: return@computedStateOf null
                ((product.kcalPer100g * grams) / 100.0).roundToInt().coerceAtLeast(0)
            }
        }

        val baseFieldColors = TextFieldDefaults.tonalColors()
        val lowestContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest
        val fieldColors = remember(baseFieldColors, lowestContainerColor) {
            baseFieldColors.copy(
                focusedContainerColor = lowestContainerColor,
                unfocusedContainerColor = lowestContainerColor,
            )
        }

        val formattedBarcode = remember(product.barcode) {
            BarcodeNormalizer.formatForDisplay(product.barcode)
        }
        val per100gSummary = stringResource(
            R.string.scanned_product_per_100g,
            formatInputNumber(product.kcalPer100g),
            formatInputNumber(product.proteinPer100g),
            formatInputNumber(product.carbsPer100g),
            formatInputNumber(product.fatPer100g),
        )

        Column(
            modifier = modifier
                .fillMaxWidth()
                .imePadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 420.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    // Header: Title, Brand, Barcode & Provenance pill
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            ScannedProductProvenancePill(
                                isLinkedCustomFood = isLinkedCustomFood,
                                fromOpenFoodFacts = fromOpenFoodFacts,
                            )
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            ) {
                                Text(
                                    text = formattedBarcode,
                                    style = DataNumeralSmallStyle,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                            }
                        }

                        Text(
                            text = product.name,
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.semantics { heading() },
                        )

                        if (product.brand.isNotBlank()) {
                            Text(
                                text = product.brand,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        Text(
                            text = per100gSummary,
                            style = DataNumeralSmallStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    MealSlotSelector(
                        selectedSlot = selectedMealSlot,
                        onSelectSlot = onSelectMealSlot,
                    )

                    PortionInputSection(
                        foodName = product.name,
                        kcalPer100g = product.kcalPer100g,
                        proteinPer100g = product.proteinPer100g,
                        carbsPer100g = product.carbsPer100g,
                        fatPer100g = product.fatPer100g,
                        portions = product.portions,
                        quantityState = quantityState,
                        selectedUnit = selectedUnit,
                        onSelectUnit = { newUnit, convertedText ->
                            selectedUnit = newUnit
                            quantityState.setTextAndPlaceCursorAtEnd(convertedText)
                            validationError = null
                        },
                        validationError = validationError,
                        onClearError = { validationError = null },
                        fadeSurfaceColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    )

                    TextField(
                        state = notesState,
                        label = { Text(stringResource(R.string.portion_note_label)) },
                        placeholder = { Text(stringResource(R.string.portion_note_placeholder)) },
                        lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 2),
                        shape = TextFieldDefaults.roundedShape,
                        colors = fieldColors,
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.Sentences,
                            imeAction = ImeAction.Done,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    if (isLinkedCustomFood) {
                        Surface(
                            shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_check),
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier
                                        .size(18.dp)
                                        .semantics { hideFromAccessibility() },
                                )
                                Text(
                                    text = stringResource(R.string.scanned_product_saved_in_my_foods),
                                    style = MaterialTheme.typography.titleSmallEmphasized,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                            }
                        }
                    } else {
                        Surface(
                            shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier
                                .fillMaxWidth()
                                .toggleable(
                                    value = saveToMyFoods,
                                    role = Role.Switch,
                                    onValueChange = { saveToMyFoods = it },
                                ),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = stringResource(R.string.scanned_product_save_to_my_foods),
                                        style = MaterialTheme.typography.titleSmallEmphasized,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Text(
                                        text = stringResource(R.string.scanned_product_save_to_my_foods_summary),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Switch(
                                    checked = saveToMyFoods,
                                    onCheckedChange = null,
                                )
                            }
                        }
                    }

                    // Secondary actions: Edit nutrition + Scan label instead
                    val secondaryHeight = ButtonDefaults.MinHeight
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilledTonalButton(
                            onClick = onEditNutrition,
                            enabled = !isConfirming,
                            shapes = ButtonDefaults.shapesFor(secondaryHeight),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp),
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_edit),
                                contentDescription = null,
                                modifier = Modifier.size(ButtonDefaults.iconSizeFor(secondaryHeight)),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.scanned_product_edit_nutrition),
                                style = ButtonDefaults.textStyleFor(secondaryHeight),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        OutlinedButton(
                            onClick = onScanLabelInstead,
                            enabled = !isConfirming,
                            shapes = ButtonDefaults.shapesFor(secondaryHeight),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp),
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_document_scanner),
                                contentDescription = null,
                                modifier = Modifier.size(ButtonDefaults.iconSizeFor(secondaryHeight)),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.scanned_product_scan_label_instead),
                                style = ButtonDefaults.textStyleFor(secondaryHeight),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    AnimatedVisibility(
                        visible = confirmError != null,
                        enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) +
                            expandVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                        exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
                            shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                    ) {
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.errorContainer,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = confirmError.orEmpty(),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(12.dp),
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                }
            }

            // Pinned bottom action bar
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    val buttonHeight = ButtonDefaults.MediumContainerHeight
                    val positiveErrorText = stringResource(R.string.portion_error_positive)
                    val liveKcal = liveKcalState.value
                    val logButtonLabel = if (liveKcal != null) {
                        stringResource(R.string.portion_log_with_kcal, liveKcal.toString())
                    } else {
                        stringResource(R.string.portion_log_action)
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 460.dp)
                            .padding(horizontal = 24.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        OutlinedButton(
                            onClick = onDismiss,
                            enabled = !isConfirming,
                            shapes = ButtonDefaults.shapesFor(buttonHeight),
                            contentPadding = ButtonDefaults.contentPaddingFor(buttonHeight),
                            modifier = Modifier
                                .weight(0.9f)
                                .height(buttonHeight),
                        ) {
                            Text(
                                text = cancelButtonLabel ?: stringResource(R.string.portion_cancel),
                                style = ButtonDefaults.textStyleFor(buttonHeight),
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                        Button(
                            onClick = {
                                val qtyText = quantityState.text.toString().trim().replace(',', '.')
                                val parsedQty = qtyText.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 }
                                val grams = totalGramsState.value
                                if (parsedQty == null || grams == null) {
                                    validationError = positiveErrorText
                                } else {
                                    validationError = null
                                    val normalizedUnit = PortionUnitNormalizer.normalizeUnitLabel(selectedUnit)
                                    val portionQty = if (PortionUnitNormalizer.isGramUnit(normalizedUnit)) {
                                        null
                                    } else {
                                        parsedQty
                                    }
                                    val portionUnit = if (portionQty == null) null else normalizedUnit
                                    onConfirmLog(
                                        selectedMealSlot,
                                        grams,
                                        isLinkedCustomFood || saveToMyFoods,
                                        portionQty,
                                        portionUnit,
                                        notesState.text.toString().trim(),
                                    )
                                }
                            },
                            enabled = !isConfirming,
                            shapes = ButtonDefaults.shapesFor(buttonHeight),
                            contentPadding = ButtonDefaults.contentPaddingFor(buttonHeight),
                            modifier = Modifier
                                .weight(1.3f)
                                .height(buttonHeight),
                        ) {
                            if (isConfirming) {
                                LoadingIndicator(
                                    modifier = Modifier.size(20.dp),
                                    color = MaterialTheme.colorScheme.onPrimary,
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                            }
                            Text(
                                text = logButtonLabel,
                                style = ButtonDefaults.textStyleFor(buttonHeight),
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ScannedProductProvenancePill(
    isLinkedCustomFood: Boolean,
    fromOpenFoodFacts: Boolean,
    modifier: Modifier = Modifier,
) {
    val (containerColor, contentColor, label) = when {
        isLinkedCustomFood -> Triple(
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer,
            stringResource(R.string.scanned_product_badge_my_foods),
        )
        fromOpenFoodFacts -> Triple(
            MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.onSecondaryContainer,
            stringResource(R.string.scanned_product_badge_off),
        )
        else -> Triple(
            MaterialTheme.colorScheme.tertiaryContainer,
            MaterialTheme.colorScheme.onTertiaryContainer,
            stringResource(R.string.scanned_product_badge_cached),
        )
    }

    Surface(
        shape = CircleShape,
        color = containerColor,
        modifier = modifier,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = contentColor,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

@Preview(name = "Scanned Product Light", widthDp = 412, heightDp = 960, showBackground = true)
@Preview(name = "Scanned Product Dark", widthDp = 412, heightDp = 960, uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true)
@Composable
private fun ScannedProductLogContentPreview() {
    KcalioTheme(dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
            ScannedProductLogContent(
                product = BarcodeProduct(
                    barcode = "0049000042566",
                    name = "Greek Strained Yogurt, Plain 2%",
                    brand = "Fage",
                    kcalPer100g = 73.0,
                    proteinPer100g = 9.0,
                    carbsPer100g = 3.6,
                    fatPer100g = 2.0,
                    portions = listOf(
                        FoodPortion(unitLabel = "cup", gramsPerUnit = 170.0, defaultQuantity = 1.0, sortOrder = 0),
                    ),
                    source = BarcodeProductSource.OPEN_FOOD_FACTS,
                ),
                isLinkedCustomFood = false,
                fromOpenFoodFacts = true,
                selectedMealSlot = MealSlot.BREAKFAST,
                isConfirming = false,
                confirmError = null,
                onSelectMealSlot = {},
                onConfirmLog = { _, _, _, _, _, _ -> },
                onEditNutrition = {},
                onScanLabelInstead = {},
                onDismiss = {},
            )
        }
    }
}
