package com.kcalio.app.ui.diary

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.computedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.kcalio.app.R
import com.kcalio.app.domain.model.CustomFoodItem
import com.kcalio.app.domain.model.FoodPortion
import com.kcalio.app.domain.model.NutritionLabelBasis
import com.kcalio.app.domain.model.NutritionLabelDraftResult
import com.kcalio.app.domain.model.PortionFormatter
import com.kcalio.app.domain.model.PortionUnitNormalizer
import com.kcalio.app.domain.model.StandardPortionUnit
import com.kcalio.app.ui.components.FormFactorPreviews
import com.kcalio.app.ui.components.PresetUnitSelectorTray
import com.kcalio.app.ui.components.SharedInputTransformations
import com.kcalio.app.ui.components.UnitFieldTrigger
import com.kcalio.app.ui.theme.DataNumeralMediumStyle
import com.kcalio.app.ui.theme.DataNumeralSmallStyle
import com.kcalio.app.ui.theme.KcalioTheme
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

internal enum class CustomFoodEntryMode {
    PER_SERVING,
    PER_100G,
}

internal data class AdditionalPortionDraft(
    val unitLabel: String,
    val defaultQuantity: Double,
    val gramsPerUnit: Double,
) {
    val defaultTotalGrams: Double
        get() = defaultQuantity * gramsPerUnit
}

private const val CUSTOM_UNIT_SENTINEL = "__custom__"
private const val MAX_DOMAIN_NUTRITION = 1_000_000_000.0

private val PRIMARY_COMMON_UNIT_PRESETS = listOf(
    "serving",
    "piece",
    "slice",
    "cup",
    "bowl",
    "tbsp",
    "tsp",
    "scoop",
    "pack",
)
private val PRIMARY_WEIGHT_VOLUME_PRESETS = listOf("g", "oz", "ml")
private val PRIMARY_UNIT_PRESETS = PRIMARY_COMMON_UNIT_PRESETS + PRIMARY_WEIGHT_VOLUME_PRESETS

private val ADDITIONAL_WEIGHT_VOLUME_PRESETS = listOf("oz", "ml")

private val AdditionalPortionListSaver = Saver<List<AdditionalPortionDraft>, ArrayList<String>>(
    save = { list ->
        ArrayList(list.map { "${it.unitLabel}\t${it.defaultQuantity}\t${it.gramsPerUnit}" })
    },
    restore = { encoded ->
        encoded.mapNotNull { row ->
            val parts = row.split('\t')
            if (parts.size != 3) return@mapNotNull null
            val qty = parts[1].toDoubleOrNull() ?: return@mapNotNull null
            val grams = parts[2].toDoubleOrNull() ?: return@mapNotNull null
            AdditionalPortionDraft(
                unitLabel = parts[0],
                defaultQuantity = qty,
                gramsPerUnit = grams,
            )
        }
    },
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CustomFoodSheet(
    editingFood: CustomFoodItem? = null,
    onDismiss: () -> Unit,
    onSave: (
        editingId: Long?,
        name: String,
        brand: String,
        kcalPer100g: Double,
        proteinPer100g: Double,
        carbsPer100g: Double,
        fatPer100g: Double,
        portions: List<FoodPortion>,
    ) -> Unit,
    onScanNutritionLabel: (() -> Unit)? = null,
    ocrPrefillDraft: NutritionLabelDraftResult? = null,
    onConsumeOcrPrefillDraft: () -> Unit = {},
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
        CustomFoodSheetContent(
            editingFood = editingFood,
            onDismiss = onDismiss,
            onSave = onSave,
            onScanNutritionLabel = onScanNutritionLabel,
            ocrPrefillDraft = ocrPrefillDraft,
            onConsumeOcrPrefillDraft = onConsumeOcrPrefillDraft,
        )
    }
}

@Deprecated("Use CustomFoodSheet with onSave accepting portions: List<FoodPortion>")
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CustomFoodSheet(
    editingFood: CustomFoodItem? = null,
    onDismiss: () -> Unit,
    onSave: (
        editingId: Long?,
        name: String,
        brand: String,
        kcalPer100g: Double,
        proteinPer100g: Double,
        carbsPer100g: Double,
        fatPer100g: Double,
        defaultServingLabel: String,
        defaultServingGrams: Double,
    ) -> Unit,
) {
    CustomFoodSheet(
        editingFood = editingFood,
        onDismiss = onDismiss,
        onSave = { editingId, name, brand, kcal, protein, carbs, fat, portions ->
            val defaultPortion = portions.minByOrNull { it.sortOrder }
            val defaultLabel = defaultPortion?.let {
                PortionFormatter.formatQuantityWithUnit(it.defaultQuantity, it.unitLabel)
            } ?: "100g"
            val defaultGrams = defaultPortion?.defaultTotalGrams ?: 100.0
            onSave(
                editingId,
                name,
                brand,
                kcal,
                protein,
                carbs,
                fat,
                defaultLabel,
                defaultGrams,
            )
        },
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun CustomFoodSheetContent(
    editingFood: CustomFoodItem?,
    onDismiss: () -> Unit,
    onSave: (
        editingId: Long?,
        name: String,
        brand: String,
        kcalPer100g: Double,
        proteinPer100g: Double,
        carbsPer100g: Double,
        fatPer100g: Double,
        portions: List<FoodPortion>,
    ) -> Unit,
    modifier: Modifier = Modifier,
    initialPrimaryUnitMenuExpanded: Boolean = false,
    onScanNutritionLabel: (() -> Unit)? = null,
    ocrPrefillDraft: NutritionLabelDraftResult? = null,
    onConsumeOcrPrefillDraft: () -> Unit = {},
) {
    key(editingFood?.id ?: -1L) {
        val sortedExistingPortions = remember(editingFood?.portions) {
            editingFood?.portions?.sortedBy { it.sortOrder }.orEmpty()
        }
        val existingPrimary = sortedExistingPortions.firstOrNull()
        val isCreatingNew = editingFood == null
        val initialPrimaryUnitNormalized = remember(existingPrimary?.unitLabel, isCreatingNew) {
            existingPrimary?.unitLabel
                ?.let { PortionUnitNormalizer.normalizeUnitLabel(it) }
                ?: if (isCreatingNew) StandardPortionUnit.SERVING.singular else StandardPortionUnit.GRAM.singular
        }
        val initialPrimaryIsPreset = initialPrimaryUnitNormalized in PRIMARY_UNIT_PRESETS

        var entryMode by rememberSaveable {
            mutableStateOf(
                if (editingFood == null) {
                    CustomFoodEntryMode.PER_SERVING
                } else {
                    CustomFoodEntryMode.PER_100G
                },
            )
        }
        var primaryUnitPreset by rememberSaveable {
            mutableStateOf(
                if (initialPrimaryIsPreset) initialPrimaryUnitNormalized else CUSTOM_UNIT_SENTINEL,
            )
        }

        val nameState = rememberTextFieldState(initialText = editingFood?.name.orEmpty())
        val brandState = rememberTextFieldState(initialText = editingFood?.brand.orEmpty())
        val kcalState = rememberTextFieldState(
            initialText = editingFood?.kcalPer100g?.let(::formatInputNumber).orEmpty(),
        )
        val proteinState = rememberTextFieldState(
            initialText = editingFood?.proteinPer100g?.let(::formatInputNumber) ?: "0",
        )
        val carbsState = rememberTextFieldState(
            initialText = editingFood?.carbsPer100g?.let(::formatInputNumber) ?: "0",
        )
        val fatState = rememberTextFieldState(
            initialText = editingFood?.fatPer100g?.let(::formatInputNumber) ?: "0",
        )
        val primaryCustomUnitState = rememberTextFieldState(
            initialText = if (initialPrimaryIsPreset) "" else initialPrimaryUnitNormalized,
        )
        val defaultQtyState = rememberTextFieldState(
            initialText = when {
                existingPrimary != null -> formatInputNumber(existingPrimary.defaultQuantity)
                editingFood != null -> "100"
                else -> "1"
            },
        )
        val gramsPerUnitState = rememberTextFieldState(
            initialText = when {
                existingPrimary != null -> formatInputNumber(existingPrimary.gramsPerUnit)
                editingFood != null -> "1"
                else -> "100"
            },
        )

        var additionalPortions by rememberSaveable(stateSaver = AdditionalPortionListSaver) {
            mutableStateOf(
                sortedExistingPortions.drop(1).map {
                    AdditionalPortionDraft(
                        unitLabel = it.unitLabel,
                        defaultQuantity = it.defaultQuantity,
                        gramsPerUnit = it.gramsPerUnit,
                    )
                },
            )
        }

        var showAddUnitForm by rememberSaveable { mutableStateOf(false) }
        var primaryUnitMenuExpanded by rememberSaveable { mutableStateOf(initialPrimaryUnitMenuExpanded) }
        var extraUnitPreset by rememberSaveable { mutableStateOf("cup") }
        var extraUnitMenuExpanded by rememberSaveable { mutableStateOf(false) }
        val extraCustomUnitState = rememberTextFieldState()
        val extraQtyState = rememberTextFieldState(initialText = "1")
        val extraGramsPerUnitState = rememberTextFieldState()
        var extraUnitError by rememberSaveable { mutableStateOf<String?>(null) }
        var validationError by rememberSaveable { mutableStateOf<String?>(null) }

        // Keep derived states as State holders so typing nutrition or serving values only
        // invalidates the small preview/summary leaves instead of the entire 1400-line sheet.
        val resolvedPrimaryUnitState = remember(primaryUnitPreset, primaryCustomUnitState) {
            computedStateOf {
                if (primaryUnitPreset == CUSTOM_UNIT_SENTINEL) {
                    PortionUnitNormalizer.normalizeUnitLabel(primaryCustomUnitState.text.toString())
                } else {
                    primaryUnitPreset
                }
            }
        }
        val primaryIsGram by remember(primaryUnitPreset, primaryCustomUnitState) {
            computedStateOf { PortionUnitNormalizer.isGramUnit(resolvedPrimaryUnitState.value) }
        }

        val liveServingGramsState = remember(primaryIsGram, defaultQtyState, gramsPerUnitState) {
            computedStateOf {
                val qty = parsePositiveDecimal(defaultQtyState.text.toString()) ?: return@computedStateOf null
                val gpu = if (primaryIsGram) 1.0 else parsePositiveDecimal(gramsPerUnitState.text.toString())
                if (gpu == null || gpu < 0.1) return@computedStateOf null
                qty * gpu
            }
        }

        val liveNormalizedPer100gState = remember(
            entryMode,
            kcalState,
            proteinState,
            carbsState,
            fatState,
            primaryIsGram,
            defaultQtyState,
            gramsPerUnitState,
        ) {
            computedStateOf {
                if (entryMode != CustomFoodEntryMode.PER_SERVING) return@computedStateOf null
                val servingGrams = liveServingGramsState.value ?: return@computedStateOf null
                if (servingGrams < 0.1) return@computedStateOf null
                val kcal = parseNonNegativeDecimal(kcalState.text.toString()) ?: return@computedStateOf null
                val protein = parseNonNegativeDecimal(proteinState.text.toString().ifBlank { "0" }) ?: 0.0
                val carbs = parseNonNegativeDecimal(carbsState.text.toString().ifBlank { "0" }) ?: 0.0
                val fat = parseNonNegativeDecimal(fatState.text.toString().ifBlank { "0" }) ?: 0.0
                NormalizedPer100gPreview(
                    servingGrams = servingGrams,
                    kcalPer100g = normalizePerServingToPer100g(kcal, servingGrams),
                    proteinPer100g = normalizePerServingToPer100g(protein, servingGrams),
                    carbsPer100g = normalizePerServingToPer100g(carbs, servingGrams),
                    fatPer100g = normalizePerServingToPer100g(fat, servingGrams),
                )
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

        LaunchedEffect(ocrPrefillDraft) {
            val draft = ocrPrefillDraft ?: return@LaunchedEffect
            if (draft.name.isNotBlank()) {
                nameState.setTextAndPlaceCursorAtEnd(draft.name)
            }
            if (draft.brand.isNotBlank()) {
                brandState.setTextAndPlaceCursorAtEnd(draft.brand)
            }
            entryMode = when (draft.basis) {
                NutritionLabelBasis.PER_SERVING -> CustomFoodEntryMode.PER_SERVING
                NutritionLabelBasis.PER_100G -> CustomFoodEntryMode.PER_100G
            }
            draft.kcal?.let { kcalState.setTextAndPlaceCursorAtEnd(formatInputNumber(it)) }
            draft.proteinG?.let { proteinState.setTextAndPlaceCursorAtEnd(formatInputNumber(it)) }
            draft.carbsG?.let { carbsState.setTextAndPlaceCursorAtEnd(formatInputNumber(it)) }
            draft.fatG?.let { fatState.setTextAndPlaceCursorAtEnd(formatInputNumber(it)) }

            val rawUnit = draft.servingUnit?.trim()?.takeIf { it.isNotEmpty() }
                ?.let { PortionUnitNormalizer.normalizeUnitLabel(it) }
                ?.takeIf { it.isNotBlank() }
            if (rawUnit != null) {
                if (rawUnit in PRIMARY_UNIT_PRESETS) {
                    primaryUnitPreset = rawUnit
                    primaryCustomUnitState.setTextAndPlaceCursorAtEnd("")
                } else {
                    primaryUnitPreset = CUSTOM_UNIT_SENTINEL
                    primaryCustomUnitState.setTextAndPlaceCursorAtEnd(rawUnit)
                }
            } else if (draft.basis == NutritionLabelBasis.PER_100G && draft.servingGrams == null) {
                primaryUnitPreset = StandardPortionUnit.GRAM.singular
                primaryCustomUnitState.setTextAndPlaceCursorAtEnd("")
            }

            val qty = draft.servingQuantity?.takeIf { it.isFinite() && it > 0.0 }
            if (qty != null) {
                defaultQtyState.setTextAndPlaceCursorAtEnd(formatInputNumber(qty))
            }

            val effectiveUnit = rawUnit ?: if (primaryUnitPreset == CUSTOM_UNIT_SENTINEL) {
                PortionUnitNormalizer.normalizeUnitLabel(primaryCustomUnitState.text.toString())
            } else {
                primaryUnitPreset
            }
            val isGram = PortionUnitNormalizer.isGramUnit(effectiveUnit)
            if (isGram) {
                gramsPerUnitState.setTextAndPlaceCursorAtEnd("1")
                if (qty == null && draft.servingGrams != null && draft.servingGrams >= 0.1) {
                    defaultQtyState.setTextAndPlaceCursorAtEnd(formatInputNumber(draft.servingGrams))
                }
            } else if (draft.servingGrams != null && draft.servingGrams.isFinite() && draft.servingGrams >= 0.1) {
                val effectiveQty = qty ?: parsePositiveDecimal(defaultQtyState.text.toString()) ?: 1.0
                val gramsPerUnit = draft.servingGrams / effectiveQty
                if (gramsPerUnit.isFinite() && gramsPerUnit >= 0.1) {
                    gramsPerUnitState.setTextAndPlaceCursorAtEnd(formatInputNumber(gramsPerUnit))
                } else {
                    gramsPerUnitState.setTextAndPlaceCursorAtEnd("")
                }
            } else {
                gramsPerUnitState.setTextAndPlaceCursorAtEnd("")
            }

            validationError = null
            onConsumeOcrPrefillDraft()
        }

        val switchEntryMode: (CustomFoodEntryMode) -> Unit = { targetMode ->
            if (entryMode != targetMode) {
                val servingGrams = liveServingGramsState.value
                if (servingGrams != null && servingGrams >= 0.1) {
                    val factor = if (targetMode == CustomFoodEntryMode.PER_100G) {
                        100.0 / servingGrams
                    } else {
                        servingGrams / 100.0
                    }
                    convertFieldDecimal(kcalState, factor)
                    convertFieldDecimal(proteinState, factor)
                    convertFieldDecimal(carbsState, factor)
                    convertFieldDecimal(fatState, factor)
                }
                entryMode = targetMode
                validationError = null
            }
        }

        Column(
            modifier = modifier
                .fillMaxWidth()
                .imePadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Scrollable sheet body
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
                    Text(
                        text = if (editingFood == null) "Create custom food" else "Edit custom food",
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.semantics { heading() },
                    )

                    Text(
                        text = "Enter nutrition per serving or per 100g, and define any serving units you use.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    if (onScanNutritionLabel != null) {
                        val scanButtonHeight = ButtonDefaults.MinHeight
                        FilledTonalButton(
                            onClick = onScanNutritionLabel,
                            shapes = ButtonDefaults.shapesFor(scanButtonHeight),
                            contentPadding = ButtonDefaults.contentPaddingFor(scanButtonHeight),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp),
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_document_scanner),
                                contentDescription = null,
                                modifier = Modifier.size(ButtonDefaults.iconSizeFor(scanButtonHeight)),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.custom_food_scan_label),
                                style = ButtonDefaults.textStyleFor(scanButtonHeight),
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }

                    // Connected entry-mode ToggleButton group
                    val toggleColors = ToggleButtonDefaults.colors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        checkedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                        checkedContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
                    ) {
                        ToggleButton(
                            checked = entryMode == CustomFoodEntryMode.PER_SERVING,
                            onCheckedChange = { if (it) switchEntryMode(CustomFoodEntryMode.PER_SERVING) },
                            shapes = ButtonGroupDefaults.connectedLeadingButtonShapes(),
                            colors = toggleColors,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .semantics { role = Role.RadioButton },
                        ) {
                            Text(
                                text = "Per serving",
                                style = if (entryMode == CustomFoodEntryMode.PER_SERVING) {
                                    MaterialTheme.typography.labelLargeEmphasized
                                } else {
                                    MaterialTheme.typography.labelLarge
                                },
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                        ToggleButton(
                            checked = entryMode == CustomFoodEntryMode.PER_100G,
                            onCheckedChange = { if (it) switchEntryMode(CustomFoodEntryMode.PER_100G) },
                            shapes = ButtonGroupDefaults.connectedTrailingButtonShapes(),
                            colors = toggleColors,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .semantics { role = Role.RadioButton },
                        ) {
                            Text(
                                text = "Per 100g",
                                style = if (entryMode == CustomFoodEntryMode.PER_100G) {
                                    MaterialTheme.typography.labelLargeEmphasized
                                } else {
                                    MaterialTheme.typography.labelLarge
                                },
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }

                    TextField(
                        state = nameState,
                        label = { Text("Food name") },
                        placeholder = { Text("e.g., Rolled oats") },
                        lineLimits = TextFieldLineLimits.SingleLine,
                        shape = TextFieldDefaults.roundedShape,
                        colors = fieldColors,
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.Sentences,
                            imeAction = ImeAction.Next,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    TextField(
                        state = brandState,
                        label = { Text("Brand (optional)") },
                        lineLimits = TextFieldLineLimits.SingleLine,
                        shape = TextFieldDefaults.roundedShape,
                        colors = fieldColors,
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.Words,
                            imeAction = ImeAction.Next,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    val macroSuffix = if (entryMode == CustomFoodEntryMode.PER_SERVING) {
                        "per serving"
                    } else {
                        "per 100g"
                    }

                    TextField(
                        state = kcalState,
                        label = { Text("Calories $macroSuffix (kcal)") },
                        inputTransformation = SharedInputTransformations.Decimal9,
                        lineLimits = TextFieldLineLimits.SingleLine,
                        shape = TextFieldDefaults.roundedShape,
                        colors = fieldColors,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Decimal,
                            imeAction = ImeAction.Next,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        TextField(
                            state = proteinState,
                            label = {
                                Text(
                                    if (entryMode == CustomFoodEntryMode.PER_SERVING) "Protein (g)" else "Protein/100g",
                                    maxLines = 1,
                                )
                            },
                            inputTransformation = SharedInputTransformations.Decimal9,
                            lineLimits = TextFieldLineLimits.SingleLine,
                            shape = TextFieldDefaults.roundedShape,
                            colors = fieldColors,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Decimal,
                                imeAction = ImeAction.Next,
                            ),
                            modifier = Modifier.weight(1f),
                        )
                        TextField(
                            state = carbsState,
                            label = {
                                Text(
                                    if (entryMode == CustomFoodEntryMode.PER_SERVING) "Carbs (g)" else "Carbs/100g",
                                    maxLines = 1,
                                )
                            },
                            inputTransformation = SharedInputTransformations.Decimal9,
                            lineLimits = TextFieldLineLimits.SingleLine,
                            shape = TextFieldDefaults.roundedShape,
                            colors = fieldColors,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Decimal,
                                imeAction = ImeAction.Next,
                            ),
                            modifier = Modifier.weight(1f),
                        )
                        TextField(
                            state = fatState,
                            label = {
                                Text(
                                    if (entryMode == CustomFoodEntryMode.PER_SERVING) "Fat (g)" else "Fat/100g",
                                    maxLines = 1,
                                )
                            },
                            inputTransformation = SharedInputTransformations.Decimal9,
                            lineLimits = TextFieldLineLimits.SingleLine,
                            shape = TextFieldDefaults.roundedShape,
                            colors = fieldColors,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Decimal,
                                imeAction = ImeAction.Next,
                            ),
                            modifier = Modifier.weight(1f),
                        )
                    }

                    // Live per-100g normalization preview in Per serving mode (isolated leaf scope)
                    AnimatedVisibility(
                        visible = entryMode == CustomFoodEntryMode.PER_SERVING,
                        enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) +
                            expandVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                        exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
                            shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                    ) {
                        NormalizedPer100gPreviewCard(
                            previewProvider = { liveNormalizedPer100gState.value },
                        )
                    }

                    // Primary serving unit section
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Primary serving unit",
                            style = MaterialTheme.typography.titleSmallEmphasized,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.semantics { heading() },
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            TextField(
                                state = defaultQtyState,
                                label = { Text("Default qty") },
                                inputTransformation = SharedInputTransformations.Decimal9,
                                lineLimits = TextFieldLineLimits.SingleLine,
                                shape = TextFieldDefaults.roundedShape,
                                colors = fieldColors,
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Decimal,
                                    imeAction = if (primaryIsGram) ImeAction.Done else ImeAction.Next,
                                ),
                                modifier = Modifier.weight(0.85f),
                            )
                            CustomFoodUnitTriggerSlot(
                                labelProvider = {
                                    if (primaryUnitPreset == CUSTOM_UNIT_SENTINEL) {
                                        resolvedPrimaryUnitState.value.ifBlank { "Custom" }
                                    } else {
                                        primaryUnitPreset
                                    }
                                },
                                expanded = primaryUnitMenuExpanded,
                                onClick = { primaryUnitMenuExpanded = !primaryUnitMenuExpanded },
                                modifier = Modifier.weight(1.15f),
                            )
                        }

                        PresetUnitSelectorTray(
                            expanded = primaryUnitMenuExpanded,
                            selectedUnitKey = primaryUnitPreset,
                            commonUnits = PRIMARY_COMMON_UNIT_PRESETS,
                            weightVolumeUnits = PRIMARY_WEIGHT_VOLUME_PRESETS,
                            customUnitKey = CUSTOM_UNIT_SENTINEL,
                            onSelectUnit = { preset ->
                                primaryUnitPreset = preset
                                primaryUnitMenuExpanded = false
                                when (preset) {
                                    "g" -> {
                                        gramsPerUnitState.setTextAndPlaceCursorAtEnd("1")
                                        if (defaultQtyState.text.toString().trim() == "1") {
                                            defaultQtyState.setTextAndPlaceCursorAtEnd("100")
                                        }
                                    }
                                    "oz" -> {
                                        gramsPerUnitState.setTextAndPlaceCursorAtEnd("28.35")
                                        if (defaultQtyState.text.toString().trim() == "100") {
                                            defaultQtyState.setTextAndPlaceCursorAtEnd("1")
                                        }
                                    }
                                    else -> {
                                        if (defaultQtyState.text.toString().trim() == "100" &&
                                            gramsPerUnitState.text.toString().trim() == "1"
                                        ) {
                                            defaultQtyState.setTextAndPlaceCursorAtEnd("1")
                                            gramsPerUnitState.setTextAndPlaceCursorAtEnd("100")
                                        }
                                    }
                                }
                                validationError = null
                            },
                        )

                        AnimatedVisibility(
                            visible = primaryUnitPreset == CUSTOM_UNIT_SENTINEL,
                            enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) +
                                expandVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                            exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
                                shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                        ) {
                            TextField(
                                state = primaryCustomUnitState,
                                label = { Text("Custom unit name (singular)") },
                                placeholder = { Text("e.g., bar, stick, bottle") },
                                lineLimits = TextFieldLineLimits.SingleLine,
                                shape = TextFieldDefaults.roundedShape,
                                colors = fieldColors,
                                keyboardOptions = KeyboardOptions(
                                    capitalization = KeyboardCapitalization.None,
                                    imeAction = ImeAction.Next,
                                ),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }

                        AnimatedVisibility(
                            visible = !primaryIsGram,
                            enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) +
                                expandVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                            exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
                                shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                        ) {
                            TextField(
                                state = gramsPerUnitState,
                                label = {
                                    val displayUnit = resolvedPrimaryUnitState.value.ifBlank { "unit" }
                                    Text("Grams per $displayUnit", maxLines = 1)
                                },
                                inputTransformation = SharedInputTransformations.Decimal9,
                                lineLimits = TextFieldLineLimits.SingleLine,
                                shape = TextFieldDefaults.roundedShape,
                                colors = fieldColors,
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Decimal,
                                    imeAction = ImeAction.Done,
                                ),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }

                        LiveServingSummaryLine(
                            servingGramsProvider = { liveServingGramsState.value },
                            primaryIsGram = primaryIsGram,
                            defaultQtyProvider = { parsePositiveDecimal(defaultQtyState.text.toString()) ?: 1.0 },
                            resolvedUnitProvider = { resolvedPrimaryUnitState.value },
                        )
                    }

                    // Additional units section
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Additional units",
                            style = MaterialTheme.typography.titleSmallEmphasized,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.semantics { heading() },
                        )
                        Text(
                            text = "Optional extra units for logging (e.g., whole, cup, tbsp).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )

                        if (additionalPortions.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                                additionalPortions.forEachIndexed { index, draft ->
                                    Surface(
                                        shape = ListItemDefaults.segmentedShapes(
                                            index = index,
                                            count = additionalPortions.size,
                                        ).shape,
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(start = 16.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Column(
                                                modifier = Modifier.weight(1f),
                                                verticalArrangement = Arrangement.spacedBy(2.dp),
                                            ) {
                                                Text(
                                                    text = "${PortionFormatter.formatQuantityWithUnit(draft.defaultQuantity, draft.unitLabel)} · ${formatInputNumber(draft.defaultTotalGrams)}g",
                                                    style = MaterialTheme.typography.titleSmallEmphasized,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                )
                                                Text(
                                                    text = "1 ${draft.unitLabel} = ${formatInputNumber(draft.gramsPerUnit)}g",
                                                    style = DataNumeralSmallStyle,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                            IconButton(
                                                onClick = {
                                                    additionalPortions = additionalPortions.toMutableList().apply {
                                                        removeAt(index)
                                                    }
                                                },
                                                shapes = IconButtonDefaults.shapes(),
                                            ) {
                                                Icon(
                                                    painter = painterResource(R.drawable.ic_delete),
                                                    contentDescription = "Remove ${draft.unitLabel}",
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        if (!showAddUnitForm) {
                            OutlinedButton(
                                onClick = {
                                    extraUnitError = null
                                    showAddUnitForm = true
                                },
                                shapes = ButtonDefaults.shapesFor(ButtonDefaults.MinHeight),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_add),
                                    contentDescription = null,
                                    modifier = Modifier.size(ButtonDefaults.iconSizeFor(ButtonDefaults.MinHeight)),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Add unit",
                                    style = ButtonDefaults.textStyleFor(ButtonDefaults.MinHeight),
                                )
                            }
                        }

                        AnimatedVisibility(
                            visible = showAddUnitForm,
                            enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) +
                                expandVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                            exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
                                shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                        ) {
                            Surface(
                                shape = MaterialTheme.shapes.large,
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Text(
                                        text = "New unit",
                                        style = MaterialTheme.typography.titleSmallEmphasized,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        TextField(
                                            state = extraQtyState,
                                            label = { Text("Default qty") },
                                            inputTransformation = SharedInputTransformations.Decimal9,
                                            lineLimits = TextFieldLineLimits.SingleLine,
                                            shape = TextFieldDefaults.roundedShape,
                                            colors = fieldColors,
                                            keyboardOptions = KeyboardOptions(
                                                keyboardType = KeyboardType.Decimal,
                                                imeAction = ImeAction.Next,
                                            ),
                                            modifier = Modifier.weight(0.85f),
                                        )
                                        val extraTriggerLabelState = remember(extraUnitPreset, extraCustomUnitState) {
                                            computedStateOf {
                                                if (extraUnitPreset == CUSTOM_UNIT_SENTINEL) {
                                                    extraCustomUnitState.text.toString().trim().ifBlank { "Custom" }
                                                } else {
                                                    extraUnitPreset
                                                }
                                            }
                                        }
                                        CustomFoodUnitTriggerSlot(
                                            labelProvider = { extraTriggerLabelState.value },
                                            expanded = extraUnitMenuExpanded,
                                            onClick = { extraUnitMenuExpanded = !extraUnitMenuExpanded },
                                            unexpandedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                                            modifier = Modifier.weight(1.15f),
                                        )
                                    }

                                    PresetUnitSelectorTray(
                                        expanded = extraUnitMenuExpanded,
                                        selectedUnitKey = extraUnitPreset,
                                        commonUnits = PRIMARY_COMMON_UNIT_PRESETS,
                                        weightVolumeUnits = ADDITIONAL_WEIGHT_VOLUME_PRESETS,
                                        customUnitKey = CUSTOM_UNIT_SENTINEL,
                                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                                        chipUnselectedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                                        onSelectUnit = { preset ->
                                            extraUnitPreset = preset
                                            extraUnitMenuExpanded = false
                                            if (preset == "oz" && extraGramsPerUnitState.text.isBlank()) {
                                                extraGramsPerUnitState.setTextAndPlaceCursorAtEnd("28.35")
                                            }
                                            extraUnitError = null
                                        },
                                    )

                                    AnimatedVisibility(
                                        visible = extraUnitPreset == CUSTOM_UNIT_SENTINEL,
                                        enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) +
                                            expandVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                                        exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
                                            shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                                    ) {
                                        TextField(
                                            state = extraCustomUnitState,
                                            label = { Text("Custom unit name") },
                                            placeholder = { Text("e.g., whole, plate, bottle") },
                                            lineLimits = TextFieldLineLimits.SingleLine,
                                            shape = TextFieldDefaults.roundedShape,
                                            colors = fieldColors,
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                    }

                                    TextField(
                                        state = extraGramsPerUnitState,
                                        label = { Text("Grams per unit") },
                                        inputTransformation = SharedInputTransformations.Decimal9,
                                        lineLimits = TextFieldLineLimits.SingleLine,
                                        shape = TextFieldDefaults.roundedShape,
                                        colors = fieldColors,
                                        keyboardOptions = KeyboardOptions(
                                            keyboardType = KeyboardType.Decimal,
                                            imeAction = ImeAction.Done,
                                        ),
                                        modifier = Modifier.fillMaxWidth(),
                                    )

                                    if (extraUnitError != null) {
                                        Text(
                                            text = extraUnitError.orEmpty(),
                                            color = MaterialTheme.colorScheme.error,
                                            style = MaterialTheme.typography.bodySmall,
                                        )
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        OutlinedButton(
                                            onClick = {
                                                showAddUnitForm = false
                                                extraUnitError = null
                                            },
                                            shapes = ButtonDefaults.shapesFor(ButtonDefaults.MinHeight),
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 48.dp),
                                        ) {
                                            Text("Cancel")
                                        }
                                        Button(
                                            onClick = {
                                                val rawUnit = if (extraUnitPreset == CUSTOM_UNIT_SENTINEL) {
                                                    extraCustomUnitState.text.toString()
                                                } else {
                                                    extraUnitPreset
                                                }
                                                val result = validateAdditionalPortionDraft(
                                                    rawUnitLabel = rawUnit,
                                                    rawDefaultQty = extraQtyState.text.toString(),
                                                    rawGramsPerUnit = extraGramsPerUnitState.text.toString(),
                                                    primaryUnitLabel = resolvedPrimaryUnitState.value,
                                                    existingAdditional = additionalPortions,
                                                )
                                                when (result) {
                                                    is AdditionalPortionValidationResult.Error -> {
                                                        extraUnitError = result.message
                                                    }
                                                    is AdditionalPortionValidationResult.Success -> {
                                                        additionalPortions = additionalPortions + result.draft
                                                        extraCustomUnitState.setTextAndPlaceCursorAtEnd("")
                                                        extraQtyState.setTextAndPlaceCursorAtEnd("1")
                                                        extraGramsPerUnitState.setTextAndPlaceCursorAtEnd("")
                                                        extraUnitError = null
                                                        showAddUnitForm = false
                                                    }
                                                }
                                            },
                                            shapes = ButtonDefaults.shapesFor(ButtonDefaults.MinHeight),
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 48.dp),
                                        ) {
                                            Text("Add")
                                        }
                                    }
                                }
                            }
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
                            style = MaterialTheme.typography.bodyMedium,
                        )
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
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 460.dp)
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        OutlinedButton(
                            onClick = onDismiss,
                            shapes = ButtonDefaults.shapesFor(buttonHeight),
                            contentPadding = ButtonDefaults.contentPaddingFor(buttonHeight),
                            modifier = Modifier
                                .weight(0.9f)
                                .height(buttonHeight),
                        ) {
                            Text(
                                text = "Cancel",
                                style = ButtonDefaults.textStyleFor(buttonHeight),
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                        Button(
                            onClick = {
                                val rawPrimaryUnit = if (primaryUnitPreset == CUSTOM_UNIT_SENTINEL) {
                                    primaryCustomUnitState.text.toString()
                                } else {
                                    primaryUnitPreset
                                }
                                val payload = buildValidatedCustomFoodSavePayload(
                                    name = nameState.text.toString(),
                                    brand = brandState.text.toString(),
                                    entryMode = entryMode,
                                    kcalRaw = kcalState.text.toString(),
                                    proteinRaw = proteinState.text.toString(),
                                    carbsRaw = carbsState.text.toString(),
                                    fatRaw = fatState.text.toString(),
                                    rawPrimaryUnit = rawPrimaryUnit,
                                    defaultQtyRaw = defaultQtyState.text.toString(),
                                    gramsPerUnitRaw = gramsPerUnitState.text.toString(),
                                    additionalPortions = additionalPortions,
                                )
                                when (payload) {
                                    is CustomFoodSaveValidationResult.Error -> {
                                        validationError = payload.message
                                    }
                                    is CustomFoodSaveValidationResult.Success -> {
                                        validationError = null
                                        onSave(
                                            editingFood?.id,
                                            payload.name,
                                            payload.brand,
                                            payload.kcalPer100g,
                                            payload.proteinPer100g,
                                            payload.carbsPer100g,
                                            payload.fatPer100g,
                                            payload.portions,
                                        )
                                    }
                                }
                            },
                            shapes = ButtonDefaults.shapesFor(buttonHeight),
                            contentPadding = ButtonDefaults.contentPaddingFor(buttonHeight),
                            modifier = Modifier
                                .weight(1.3f)
                                .height(buttonHeight),
                        ) {
                            Text(
                                text = if (editingFood == null) "Save food" else "Update food",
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

internal data class NormalizedPer100gPreview(
    val servingGrams: Double,
    val kcalPer100g: Double,
    val proteinPer100g: Double,
    val carbsPer100g: Double,
    val fatPer100g: Double,
)

internal sealed interface AdditionalPortionValidationResult {
    data class Success(val draft: AdditionalPortionDraft) : AdditionalPortionValidationResult
    data class Error(val message: String) : AdditionalPortionValidationResult
}

internal sealed interface CustomFoodSaveValidationResult {
    data class Success(
        val name: String,
        val brand: String,
        val kcalPer100g: Double,
        val proteinPer100g: Double,
        val carbsPer100g: Double,
        val fatPer100g: Double,
        val portions: List<FoodPortion>,
    ) : CustomFoodSaveValidationResult

    data class Error(val message: String) : CustomFoodSaveValidationResult
}

internal fun normalizePerServingToPer100g(valuePerServing: Double, servingGrams: Double): Double {
    return (valuePerServing / servingGrams) * 100.0
}

internal fun validateAdditionalPortionDraft(
    rawUnitLabel: String,
    rawDefaultQty: String,
    rawGramsPerUnit: String,
    primaryUnitLabel: String,
    existingAdditional: List<AdditionalPortionDraft>,
): AdditionalPortionValidationResult {
    val normalized = PortionUnitNormalizer.normalizeUnitLabel(rawUnitLabel)
    if (normalized.isBlank()) {
        return AdditionalPortionValidationResult.Error("Enter a unit name.")
    }
    if (PortionUnitNormalizer.isGramUnit(normalized)) {
        return AdditionalPortionValidationResult.Error("Grams (g) are always available automatically.")
    }
    if (normalized.equals(primaryUnitLabel, ignoreCase = true) && !PortionUnitNormalizer.isGramUnit(primaryUnitLabel)) {
        return AdditionalPortionValidationResult.Error("'$normalized' is already the primary unit.")
    }
    if (existingAdditional.any { it.unitLabel.equals(normalized, ignoreCase = true) }) {
        return AdditionalPortionValidationResult.Error("'$normalized' has already been added.")
    }
    val qty = parsePositiveDecimal(rawDefaultQty)
        ?: return AdditionalPortionValidationResult.Error("Default qty must be greater than 0.")
    val gramsPerUnit = parsePositiveDecimal(rawGramsPerUnit)
    if (gramsPerUnit == null || gramsPerUnit < 0.1) {
        return AdditionalPortionValidationResult.Error("Grams per unit must be at least 0.1 g.")
    }
    return AdditionalPortionValidationResult.Success(
        AdditionalPortionDraft(
            unitLabel = normalized,
            defaultQuantity = qty,
            gramsPerUnit = gramsPerUnit,
        ),
    )
}

internal fun buildValidatedCustomFoodSavePayload(
    name: String,
    brand: String,
    entryMode: CustomFoodEntryMode,
    kcalRaw: String,
    proteinRaw: String,
    carbsRaw: String,
    fatRaw: String,
    rawPrimaryUnit: String,
    defaultQtyRaw: String,
    gramsPerUnitRaw: String,
    additionalPortions: List<AdditionalPortionDraft>,
): CustomFoodSaveValidationResult {
    val trimmedName = name.trim()
    val trimmedBrand = brand.trim()
    if (trimmedName.isBlank()) {
        return CustomFoodSaveValidationResult.Error("Enter a food name.")
    }
    val kcalInput = parseNonNegativeDecimal(kcalRaw)
        ?: return CustomFoodSaveValidationResult.Error(
            if (entryMode == CustomFoodEntryMode.PER_SERVING) {
                "Enter valid non-negative calories per serving."
            } else {
                "Enter valid non-negative calories per 100g."
            },
        )
    val proteinInput = parseNonNegativeDecimal(proteinRaw.ifBlank { "0" })
    val carbsInput = parseNonNegativeDecimal(carbsRaw.ifBlank { "0" })
    val fatInput = parseNonNegativeDecimal(fatRaw.ifBlank { "0" })
    if (proteinInput == null || carbsInput == null || fatInput == null) {
        return CustomFoodSaveValidationResult.Error("Macros must be valid non-negative numbers.")
    }

    val normalizedPrimaryUnit = PortionUnitNormalizer.normalizeUnitLabel(rawPrimaryUnit)
    if (normalizedPrimaryUnit.isBlank()) {
        return CustomFoodSaveValidationResult.Error("Enter a primary serving unit.")
    }
    val primaryIsGram = PortionUnitNormalizer.isGramUnit(normalizedPrimaryUnit)
    val defaultQty = parsePositiveDecimal(defaultQtyRaw)
        ?: return CustomFoodSaveValidationResult.Error("Default quantity must be greater than 0.")
    val gramsPerUnit = if (primaryIsGram) {
        1.0
    } else {
        val parsed = parsePositiveDecimal(gramsPerUnitRaw)
        if (parsed == null || parsed < 0.1) {
            return CustomFoodSaveValidationResult.Error("Grams per unit must be at least 0.1 g.")
        }
        parsed
    }

    val totalServingGrams = defaultQty * gramsPerUnit
    if (entryMode == CustomFoodEntryMode.PER_SERVING && totalServingGrams < 0.1) {
        return CustomFoodSaveValidationResult.Error("Serving weight must be at least 0.1 g to normalize per 100g.")
    }

    val finalKcal100: Double
    val finalProtein100: Double
    val finalCarbs100: Double
    val finalFat100: Double
    if (entryMode == CustomFoodEntryMode.PER_SERVING) {
        finalKcal100 = normalizePerServingToPer100g(kcalInput, totalServingGrams)
        finalProtein100 = normalizePerServingToPer100g(proteinInput, totalServingGrams)
        finalCarbs100 = normalizePerServingToPer100g(carbsInput, totalServingGrams)
        finalFat100 = normalizePerServingToPer100g(fatInput, totalServingGrams)
    } else {
        finalKcal100 = kcalInput
        finalProtein100 = proteinInput
        finalCarbs100 = carbsInput
        finalFat100 = fatInput
    }

    if (listOf(finalKcal100, finalProtein100, finalCarbs100, finalFat100).any {
            !it.isFinite() || it < 0.0 || it > MAX_DOMAIN_NUTRITION
        }
    ) {
        return CustomFoodSaveValidationResult.Error("Normalized per-100g values exceed supported nutrition range.")
    }

    val builtPortions = buildList {
        var nextSortOrder = 0
        if (!primaryIsGram) {
            add(
                FoodPortion(
                    unitLabel = normalizedPrimaryUnit,
                    gramsPerUnit = gramsPerUnit,
                    defaultQuantity = defaultQty,
                    sortOrder = nextSortOrder++,
                ),
            )
        }
        additionalPortions.forEach { draft ->
            val unitNorm = PortionUnitNormalizer.normalizeUnitLabel(draft.unitLabel)
            if (unitNorm.isNotBlank() &&
                !PortionUnitNormalizer.isGramUnit(unitNorm) &&
                none { it.unitLabel.equals(unitNorm, ignoreCase = true) }
            ) {
                add(
                    FoodPortion(
                        unitLabel = unitNorm,
                        gramsPerUnit = draft.gramsPerUnit,
                        defaultQuantity = draft.defaultQuantity,
                        sortOrder = nextSortOrder++,
                    ),
                )
            }
        }
    }

    return CustomFoodSaveValidationResult.Success(
        name = trimmedName,
        brand = trimmedBrand,
        kcalPer100g = finalKcal100,
        proteinPer100g = finalProtein100,
        carbsPer100g = finalCarbs100,
        fatPer100g = finalFat100,
        portions = builtPortions,
    )
}

private fun convertFieldDecimal(field: TextFieldState, factor: Double) {
    val parsed = parseNonNegativeDecimal(field.text.toString()) ?: return
    val converted = parsed * factor
    if (converted.isFinite() && converted >= 0.0 && converted <= MAX_DOMAIN_NUTRITION) {
        field.setTextAndPlaceCursorAtEnd(formatInputNumber(converted))
    }
}

@Composable
private fun NormalizedPer100gPreviewCard(
    previewProvider: () -> NormalizedPer100gPreview?,
) {
    val preview = previewProvider()
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = "Normalized per 100g",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (preview != null) {
                Text(
                    text = "${preview.kcalPer100g.roundToInt()} kcal · " +
                        "P ${formatMacro(preview.proteinPer100g)}g · " +
                        "C ${formatMacro(preview.carbsPer100g)}g · " +
                        "F ${formatMacro(preview.fatPer100g)}g",
                    style = DataNumeralMediumStyle,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "Calculated from ${formatInputNumber(preview.servingGrams)}g serving weight",
                    style = DataNumeralSmallStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Text(
                    text = "Enter calories and serving weight below to preview per-100g values.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun LiveServingSummaryLine(
    servingGramsProvider: () -> Double?,
    primaryIsGram: Boolean,
    defaultQtyProvider: () -> Double,
    resolvedUnitProvider: () -> String,
) {
    val servingGrams = servingGramsProvider() ?: return
    val gramsText = "${formatInputNumber(servingGrams)}g"
    val summaryText = if (primaryIsGram) {
        "Universal gram reference ($gramsText)"
    } else {
        val qty = defaultQtyProvider()
        "Default serving: ${PortionFormatter.formatQuantityWithUnit(qty, resolvedUnitProvider())} · $gramsText"
    }
    Text(
        text = summaryText,
        style = DataNumeralSmallStyle,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun CustomFoodUnitTriggerSlot(
    labelProvider: () -> String,
    expanded: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    unexpandedContainerColor: androidx.compose.ui.graphics.Color? = null,
) {
    if (unexpandedContainerColor != null) {
        UnitFieldTrigger(
            selectedUnitLabel = labelProvider(),
            expanded = expanded,
            onClick = onClick,
            unexpandedContainerColor = unexpandedContainerColor,
            modifier = modifier,
        )
    } else {
        UnitFieldTrigger(
            selectedUnitLabel = labelProvider(),
            expanded = expanded,
            onClick = onClick,
            modifier = modifier,
        )
    }
}

internal fun formatInputNumber(value: Double): String {
    val rounded = value.toLong()
    return if (abs(value - rounded.toDouble()) < 1e-6) {
        rounded.toString()
    } else {
        String.format(Locale.US, "%.1f", value)
    }
}

@Preview(name = "Custom Food Create Light", widthDp = 412, heightDp = 1040, showBackground = true)
@Composable
private fun CustomFoodCreateLightPreview() {
    KcalioTheme(darkTheme = false, dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
            CustomFoodSheetContent(
                editingFood = null,
                onDismiss = {},
                onSave = { _, _, _, _, _, _, _, _ -> },
            )
        }
    }
}

@Preview(name = "Custom Food Unit Picker Open Light", widthDp = 412, heightDp = 1120, showBackground = true)
@Composable
private fun CustomFoodUnitPickerOpenLightPreview() {
    KcalioTheme(darkTheme = false, dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
            CustomFoodSheetContent(
                editingFood = null,
                initialPrimaryUnitMenuExpanded = true,
                onDismiss = {},
                onSave = { _, _, _, _, _, _, _, _ -> },
            )
        }
    }
}

@Preview(name = "Custom Food Edit Dark", widthDp = 412, heightDp = 1040, showBackground = true)
@Composable
private fun CustomFoodEditDarkPreview() {
    KcalioTheme(darkTheme = true, dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
            CustomFoodSheetContent(
                editingFood = CustomFoodItem(
                    id = 1L,
                    name = "Pork Siomai",
                    brand = "Master Siomai",
                    kcalPer100g = 225.0,
                    proteinPer100g = 12.5,
                    carbsPer100g = 15.0,
                    fatPer100g = 12.5,
                    portions = listOf(
                        FoodPortion(unitLabel = "piece", gramsPerUnit = 25.0, defaultQuantity = 4.0, sortOrder = 0),
                        FoodPortion(unitLabel = "pack", gramsPerUnit = 100.0, defaultQuantity = 1.0, sortOrder = 1),
                    ),
                ),
                onDismiss = {},
                onSave = { _, _, _, _, _, _, _, _ -> },
            )
        }
    }
}

@FormFactorPreviews
@Composable
private fun CustomFoodFormFactorsPreview() {
    KcalioTheme(darkTheme = false, dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
            CustomFoodSheetContent(
                editingFood = null,
                onDismiss = {},
                onSave = { _, _, _, _, _, _, _, _ -> },
            )
        }
    }
}
