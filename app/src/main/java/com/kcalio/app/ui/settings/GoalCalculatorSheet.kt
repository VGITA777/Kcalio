package com.kcalio.app.ui.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldBuffer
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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonColors
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kcalio.app.R
import com.kcalio.app.domain.model.ActiveGoal
import com.kcalio.app.domain.model.ActivityLevel
import com.kcalio.app.domain.model.GoalCalculationInput
import com.kcalio.app.domain.model.GoalCalculationResult
import com.kcalio.app.domain.model.GoalDirection
import com.kcalio.app.domain.model.GoalMode
import com.kcalio.app.domain.model.GoalPlan
import com.kcalio.app.domain.model.GoalSafetyWarning
import com.kcalio.app.domain.model.GoalValidationError
import com.kcalio.app.domain.model.MacroPreset
import com.kcalio.app.domain.model.MacroSplit
import com.kcalio.app.domain.model.Sex
import com.kcalio.app.domain.model.UserProfilePreferences
import com.kcalio.app.domain.usecase.CalculateGoalPlanUseCase
import com.kcalio.app.ui.components.SharedInputTransformations
import com.kcalio.app.ui.components.formatLocalizedInteger
import com.kcalio.app.ui.theme.DataNumeralMediumStyle
import com.kcalio.app.ui.theme.DataNumeralSmallStyle
import com.kcalio.app.ui.theme.DataNumeralTitleStyle
import com.kcalio.app.ui.theme.HeroKcalNumeralStyle
import com.kcalio.app.ui.theme.KcalioTheme
import com.kcalio.app.ui.theme.MacroColorRole
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private val GoalFinishDateFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.getDefault())

internal enum class ManualMacroMode {
    BALANCED,
    HIGH_PROTEIN,
    CUSTOM,
}

@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
)
@Composable
fun GoalCalculatorSheet(
    activeGoal: ActiveGoal?,
    profilePreferences: UserProfilePreferences,
    latestWeightKg: Double?,
    todayDate: LocalDate,
    onDismiss: () -> Unit,
    onSave: (GoalCalculationInput) -> Unit,
) {
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        GoalCalculatorContent(
            activeGoal = activeGoal,
            profilePreferences = profilePreferences,
            latestWeightKg = latestWeightKg,
            todayDate = todayDate,
            onDismiss = onDismiss,
            onSave = onSave,
        )
    }
}

@OptIn(
    ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalLayoutApi::class,
)
@Composable
internal fun GoalCalculatorContent(
    activeGoal: ActiveGoal?,
    profilePreferences: UserProfilePreferences,
    latestWeightKg: Double?,
    todayDate: LocalDate,
    onDismiss: () -> Unit,
    onSave: (GoalCalculationInput) -> Unit,
    modifier: Modifier = Modifier,
) {
    val calculator = remember { CalculateGoalPlanUseCase() }

    var selectedMode by rememberSaveable {
        mutableStateOf(activeGoal?.goalMode ?: GoalMode.TIMEFRAME_PLAN)
    }
    var timeframeDirection by rememberSaveable {
        mutableStateOf(
            if (activeGoal?.goalMode == GoalMode.TIMEFRAME_PLAN) {
                activeGoal.goalDirection
            } else {
                GoalDirection.LOSE
            },
        )
    }
    var manualDirection by rememberSaveable {
        mutableStateOf(
            if (activeGoal?.goalMode == GoalMode.MANUAL) {
                activeGoal.goalDirection
            } else {
                GoalDirection.MAINTAIN
            },
        )
    }
    var selectedSex by rememberSaveable {
        mutableStateOf(profilePreferences.sex ?: Sex.MALE)
    }
    var selectedActivity by rememberSaveable {
        mutableStateOf(profilePreferences.activityLevel ?: ActivityLevel.MODERATE)
    }
    var timeframeCustomMacros by rememberSaveable { mutableStateOf(false) }
    var manualMacroMode by rememberSaveable { mutableStateOf(ManualMacroMode.BALANCED) }

    val ageField = rememberTextFieldState(
        initialText = profilePreferences.ageYears?.toString().orEmpty(),
    )
    val weightField = rememberTextFieldState(
        initialText = latestWeightKg?.let(::formatCleanDecimal).orEmpty(),
    )
    val heightField = rememberTextFieldState(
        initialText = profilePreferences.heightCm?.let(::formatCleanDecimal).orEmpty(),
    )
    val weightChangeField = rememberTextFieldState(
        initialText = activeGoal?.targetWeightChangeKg?.let(::formatCleanDecimal) ?: "5",
    )
    val weeksField = rememberTextFieldState(
        initialText = activeGoal?.timeframeWeeks?.toString() ?: "10",
    )
    val manualKcalField = rememberTextFieldState(
        initialText = activeGoal?.kcalTarget?.toString().orEmpty(),
    )

    val proteinField = rememberTextFieldState(
        initialText = activeGoal?.proteinTargetG?.toString().orEmpty(),
    )
    val carbsField = rememberTextFieldState(
        initialText = activeGoal?.carbsTargetG?.toString().orEmpty(),
    )
    val fatField = rememberTextFieldState(
        initialText = activeGoal?.fatTargetG?.toString().orEmpty(),
    )

    val liveEvaluation by remember(
        calculator,
        selectedMode,
        timeframeDirection,
        manualDirection,
        selectedSex,
        selectedActivity,
        timeframeCustomMacros,
        manualMacroMode,
        todayDate,
        ageField,
        weightField,
        heightField,
        weightChangeField,
        weeksField,
        manualKcalField,
        proteinField,
        carbsField,
        fatField,
    ) {
        derivedStateOf {
            evaluateGoalDraft(
                calculator = calculator,
                mode = selectedMode,
                timeframeDirection = timeframeDirection,
                manualDirection = manualDirection,
                sex = selectedSex,
                activityLevel = selectedActivity,
                ageRaw = ageField.text.toString(),
                weightRaw = weightField.text.toString(),
                heightRaw = heightField.text.toString(),
                weightChangeRaw = weightChangeField.text.toString(),
                weeksRaw = weeksField.text.toString(),
                manualKcalRaw = manualKcalField.text.toString(),
                timeframeCustomMacros = timeframeCustomMacros,
                manualMacroMode = manualMacroMode,
                proteinRaw = proteinField.text.toString(),
                carbsRaw = carbsField.text.toString(),
                fatRaw = fatField.text.toString(),
                effectiveDate = todayDate,
            )
        }
    }

    val activePlan = (liveEvaluation as? GoalDraftEvaluation.Calculated)?.plan
    val activeInput = (liveEvaluation as? GoalDraftEvaluation.Calculated)?.input

    Column(
        modifier = modifier
            .fillMaxWidth()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 420.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = stringResource(R.string.goal_sheet_title),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    text = stringResource(R.string.goal_sheet_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // Mode switcher: Timeframe calculator vs Manual target
            val toggleColors = tonalConnectedToggleColors()
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
            ) {
                ToggleButton(
                    checked = selectedMode == GoalMode.TIMEFRAME_PLAN,
                    onCheckedChange = { if (it) selectedMode = GoalMode.TIMEFRAME_PLAN },
                    shapes = ButtonGroupDefaults.connectedLeadingButtonShapes(),
                    colors = toggleColors,
                    modifier = Modifier
                        .weight(1f)
                        .semantics { role = Role.RadioButton },
                ) {
                    Text(
                        text = stringResource(R.string.goal_mode_timeframe),
                        maxLines = 1,
                        softWrap = false,
                    )
                }
                ToggleButton(
                    checked = selectedMode == GoalMode.MANUAL,
                    onCheckedChange = { if (it) selectedMode = GoalMode.MANUAL },
                    shapes = ButtonGroupDefaults.connectedTrailingButtonShapes(),
                    colors = toggleColors,
                    modifier = Modifier
                        .weight(1f)
                        .semantics { role = Role.RadioButton },
                ) {
                    Text(
                        text = stringResource(R.string.goal_mode_manual),
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }

            // Live calculated target card
            LiveGoalPreviewCard(
                evaluation = liveEvaluation,
                mode = selectedMode,
            )

            // Non-blocking safety warnings with one-tap safer timeframe adjustment
            val warnings = activePlan?.safetyWarnings.orEmpty()
            AnimatedVisibility(
                visible = warnings.isNotEmpty(),
                enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) +
                    expandVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
                    shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
            ) {
                SafetyWarningsBanner(
                    warnings = warnings,
                    onApplySuggestedWeeks = { suggestedWeeks ->
                        weeksField.setTextAndPlaceCursorAtEnd(suggestedWeeks.toString())
                    },
                )
            }

            if (selectedMode == GoalMode.TIMEFRAME_PLAN) {
                TimeframeInputsSection(
                    direction = timeframeDirection,
                    onDirectionChange = { timeframeDirection = it },
                    weightChangeField = weightChangeField,
                    weeksField = weeksField,
                    sex = selectedSex,
                    onSexChange = { selectedSex = it },
                    ageField = ageField,
                    weightField = weightField,
                    heightField = heightField,
                    activityLevel = selectedActivity,
                    onActivityChange = { selectedActivity = it },
                    customizeMacros = timeframeCustomMacros,
                    onToggleCustomizeMacros = { enabled ->
                        if (enabled && activePlan != null) {
                            if (proteinField.text.isBlank()) {
                                proteinField.setTextAndPlaceCursorAtEnd(activePlan.proteinTargetG.toString())
                            }
                            if (carbsField.text.isBlank()) {
                                carbsField.setTextAndPlaceCursorAtEnd(activePlan.carbsTargetG.toString())
                            }
                            if (fatField.text.isBlank()) {
                                fatField.setTextAndPlaceCursorAtEnd(activePlan.fatTargetG.toString())
                            }
                        }
                        timeframeCustomMacros = enabled
                    },
                    proteinField = proteinField,
                    carbsField = carbsField,
                    fatField = fatField,
                )
            } else {
                ManualInputsSection(
                    manualKcalField = manualKcalField,
                    direction = manualDirection,
                    onDirectionChange = { manualDirection = it },
                    macroMode = manualMacroMode,
                    onMacroModeChange = { nextMode ->
                        if (nextMode == ManualMacroMode.CUSTOM && activePlan != null) {
                            proteinField.setTextAndPlaceCursorAtEnd(activePlan.proteinTargetG.toString())
                            carbsField.setTextAndPlaceCursorAtEnd(activePlan.carbsTargetG.toString())
                            fatField.setTextAndPlaceCursorAtEnd(activePlan.fatTargetG.toString())
                        }
                        manualMacroMode = nextMode
                    },
                    proteinField = proteinField,
                    carbsField = carbsField,
                    fatField = fatField,
                )
            }

            val buttonHeight = ButtonDefaults.MediumContainerHeight
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    shapes = ButtonDefaults.shapesFor(buttonHeight),
                    contentPadding = ButtonDefaults.contentPaddingFor(buttonHeight),
                    modifier = Modifier
                        .weight(1f)
                        .height(buttonHeight),
                ) {
                    Text(
                        text = stringResource(R.string.goal_cancel_cta),
                        style = ButtonDefaults.textStyleFor(buttonHeight),
                    )
                }
                Button(
                    onClick = {
                        if (activeInput != null) {
                            onSave(activeInput)
                        }
                    },
                    enabled = activeInput != null,
                    shapes = ButtonDefaults.shapesFor(buttonHeight),
                    contentPadding = ButtonDefaults.contentPaddingFor(buttonHeight),
                    modifier = Modifier
                        .weight(1f)
                        .height(buttonHeight),
                ) {
                    Text(
                        text = stringResource(R.string.goal_save_cta),
                        style = ButtonDefaults.textStyleFor(buttonHeight),
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun LiveGoalPreviewCard(
    evaluation: GoalDraftEvaluation,
    mode: GoalMode,
    modifier: Modifier = Modifier,
) {
    val macroColors = KcalioTheme.macroColors
    when (evaluation) {
        is GoalDraftEvaluation.Calculated -> {
            val plan = evaluation.plan
            Surface(
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = modifier.fillMaxWidth(),
            ) {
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
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "Daily target",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                AnimatedGoalKcalText(
                                    targetKcal = plan.kcalTarget.coerceAtLeast(0),
                                    modifier = Modifier.alignByBaseline(),
                                )
                                Text(
                                    text = "kcal/day",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.alignByBaseline(),
                                )
                            }
                        }

                        GoalDeltaBadge(plan = plan)
                    }

                    val detailsLines = buildList {
                        val rate = plan.weeklyRateKg
                        val finishIso = plan.projectedFinishDateIso
                        if (rate != null && finishIso != null) {
                            val verb = if (plan.goalDirection == GoalDirection.LOSE) "Lose" else "Gain"
                            val formattedDate = formatFinishDate(finishIso)
                            add("$verb ${formatRate(rate)} kg/wk · Target finish $formattedDate")
                        }
                        val bmr = plan.bmr
                        val tdee = plan.tdee
                        if (bmr != null && tdee != null) {
                            add(
                                "BMR ${formatWholeKcal(bmr.roundToInt())} · " +
                                    "Maintenance ${formatWholeKcal(tdee.roundToInt())} kcal",
                            )
                        }
                    }

                    if (detailsLines.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            detailsLines.forEach { line ->
                                Text(
                                    text = line,
                                    style = DataNumeralSmallStyle,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        MacroTargetChip(
                            label = "Protein",
                            grams = plan.proteinTargetG,
                            role = macroColors.protein,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                        )
                        MacroTargetChip(
                            label = "Carbs",
                            grams = plan.carbsTargetG,
                            role = macroColors.carbs,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                        )
                        MacroTargetChip(
                            label = "Fat",
                            grams = plan.fatTargetG,
                            role = macroColors.fat,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                        )
                    }
                }
            }
        }

        is GoalDraftEvaluation.ValidationFailed -> {
            val isBlockingNonPositive = evaluation.error is GoalValidationError.NonPositiveCalorieTarget
            val containerColor = if (isBlockingNonPositive) {
                MaterialTheme.colorScheme.errorContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainerHigh
            }
            val contentColor = if (isBlockingNonPositive) {
                MaterialTheme.colorScheme.onErrorContainer
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            }
            val message = when (val err = evaluation.error) {
                is GoalValidationError.NonPositiveCalorieTarget ->
                    stringResource(R.string.goal_preview_non_positive, err.computedKcal)
                GoalValidationError.InvalidBodyMetrics ->
                    stringResource(R.string.goal_preview_invalid_metrics)
                GoalValidationError.InvalidTimeframeParameters ->
                    stringResource(R.string.goal_preview_invalid_timeframe)
                GoalValidationError.InvalidMacros ->
                    stringResource(R.string.goal_preview_invalid_macros)
            }

            Surface(
                shape = MaterialTheme.shapes.extraLarge,
                color = containerColor,
                modifier = modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_warning),
                        contentDescription = null,
                        tint = contentColor,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = contentColor,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        GoalDraftEvaluation.Incomplete -> {
            Surface(
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_flag),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp),
                    )
                    Text(
                        text = if (mode == GoalMode.TIMEFRAME_PLAN) {
                            stringResource(R.string.goal_preview_incomplete_timeframe)
                        } else {
                            stringResource(R.string.goal_preview_incomplete_manual)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AnimatedGoalKcalText(
    targetKcal: Int,
    modifier: Modifier = Modifier,
) {
    val animatedKcal by animateIntAsState(
        targetValue = targetKcal,
        animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "goal_preview_kcal",
    )
    Text(
        text = formatWholeKcal(animatedKcal.coerceAtLeast(0)),
        style = GoalHeroNumeralStyle,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = modifier,
    )
}

private val GoalHeroNumeralStyle = HeroKcalNumeralStyle.copy(
    fontSize = 40.sp,
    lineHeight = 46.sp,
)

@Composable
private fun GoalDeltaBadge(
    plan: GoalPlan,
    modifier: Modifier = Modifier,
) {
    val label = when {
        plan.goalMode == GoalMode.TIMEFRAME_PLAN && plan.tdee != null -> {
            val delta = plan.kcalTarget - plan.tdee.roundToInt()
            when {
                delta < 0 -> "−${formatWholeKcal(abs(delta))} kcal"
                delta > 0 -> "+${formatWholeKcal(delta)} kcal"
                else -> "Maintain"
            }
        }

        else -> when (plan.goalDirection) {
            GoalDirection.LOSE -> stringResource(R.string.goal_direction_lose)
            GoalDirection.MAINTAIN -> stringResource(R.string.goal_direction_maintain)
            GoalDirection.GAIN -> stringResource(R.string.goal_direction_gain)
        }
    }

    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = modifier,
    ) {
        Text(
            text = label,
            style = DataNumeralSmallStyle,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SafetyWarningsBanner(
    warnings: List<GoalSafetyWarning>,
    onApplySuggestedWeeks: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val suggestedWeeks = warnings
        .mapNotNull { warning ->
            when (warning) {
                is GoalSafetyWarning.LowCalorieTarget -> warning.suggestedTimeframeWeeks
                is GoalSafetyWarning.RapidWeightLossRate -> warning.suggestedTimeframeWeeks
            }
        }
        .maxOrNull()

    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.tertiaryContainer,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            warnings.forEach { warning ->
                val text = when (warning) {
                    is GoalSafetyWarning.LowCalorieTarget -> stringResource(
                        R.string.goal_warning_low_kcal,
                        warning.kcalTarget,
                        warning.recommendedMinKcal,
                    )

                    is GoalSafetyWarning.RapidWeightLossRate -> stringResource(
                        R.string.goal_warning_rapid_loss,
                        warning.weeklyRateKg,
                    )
                }
                Row(
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_warning),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = text,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            if (suggestedWeeks != null && suggestedWeeks >= 1) {
                val chipHeight = ButtonDefaults.ExtraSmallContainerHeight
                OutlinedButton(
                    onClick = { onApplySuggestedWeeks(suggestedWeeks) },
                    shape = ButtonDefaults.squareShape,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.onTertiaryContainer),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    ),
                    contentPadding = ButtonDefaults.contentPaddingFor(chipHeight),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(
                        text = stringResource(R.string.goal_warning_use_weeks_cta, suggestedWeeks),
                        style = ButtonDefaults.textStyleFor(chipHeight),
                    )
                }
            }
        }
    }
}

@OptIn(
    ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalLayoutApi::class,
)
@Composable
private fun TimeframeInputsSection(
    direction: GoalDirection,
    onDirectionChange: (GoalDirection) -> Unit,
    weightChangeField: TextFieldState,
    weeksField: TextFieldState,
    sex: Sex,
    onSexChange: (Sex) -> Unit,
    ageField: TextFieldState,
    weightField: TextFieldState,
    heightField: TextFieldState,
    activityLevel: ActivityLevel,
    onActivityChange: (ActivityLevel) -> Unit,
    customizeMacros: Boolean,
    onToggleCustomizeMacros: (Boolean) -> Unit,
    proteinField: TextFieldState,
    carbsField: TextFieldState,
    fatField: TextFieldState,
) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        // Direction connected group
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = stringResource(R.string.goal_direction_heading),
                style = MaterialTheme.typography.titleSmallEmphasized,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.semantics { heading() },
            )
            DirectionToggleGroup(
                selected = direction,
                onSelect = onDirectionChange,
            )
        }

        // Target weight change + timeframe weeks (connected 2-field row)
        AnimatedVisibility(
            visible = direction != GoalDirection.MAINTAIN,
            enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) +
                expandVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
            exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
                shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
        ) {
            val weightChangeText = weightChangeField.text.toString()
            val weightChangeError = weightChangeText.isNotBlank() &&
                !isValidWeightChangeInput(weightChangeText)
            val weeksText = weeksField.text.toString()
            val weeksError = weeksText.isNotBlank() &&
                !isValidTimeframeWeeksInput(weeksText)
            val fieldColors = connectedMetricFieldColors()

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                    TextField(
                        state = weightChangeField,
                        label = { Text(stringResource(R.string.goal_target_change_label)) },
                        placeholder = { Text(stringResource(R.string.goal_target_change_placeholder)) },
                        trailingIcon = {
                            FieldUnitBadge(
                                unit = stringResource(R.string.goal_unit_kg),
                                isError = weightChangeError,
                            )
                        },
                        textStyle = DataNumeralTitleStyle,
                        isError = weightChangeError,
                        inputTransformation = SharedInputTransformations.Decimal5,
                        lineLimits = TextFieldLineLimits.SingleLine,
                        shape = ConnectedTopFieldShape,
                        colors = fieldColors,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Decimal,
                            imeAction = ImeAction.Next,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    AnimatedVisibility(
                        visible = weightChangeError,
                        enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) +
                            expandVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                        exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
                            shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                    ) {
                        Text(
                            text = stringResource(R.string.goal_error_change_range),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                        )
                    }

                    TextField(
                        state = weeksField,
                        label = { Text(stringResource(R.string.goal_timeframe_weeks_label)) },
                        placeholder = { Text(stringResource(R.string.goal_timeframe_weeks_placeholder)) },
                        trailingIcon = {
                            FieldUnitBadge(
                                unit = stringResource(R.string.goal_unit_weeks),
                                isError = weeksError,
                            )
                        },
                        textStyle = DataNumeralTitleStyle,
                        isError = weeksError,
                        inputTransformation = SharedInputTransformations.Digits3,
                        lineLimits = TextFieldLineLimits.SingleLine,
                        shape = ConnectedBottomFieldShape,
                        colors = fieldColors,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Number,
                            imeAction = ImeAction.Next,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    AnimatedVisibility(
                        visible = weeksError,
                        enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) +
                            expandVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                        exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
                            shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                    ) {
                        Text(
                            text = stringResource(R.string.goal_error_weeks_range),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                        )
                    }
                }

                val chipHeight = ButtonDefaults.ExtraSmallContainerHeight
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(4, 8, 12, 16, 24).forEach { presetWeeks ->
                        OutlinedButton(
                            onClick = { weeksField.setTextAndPlaceCursorAtEnd(presetWeeks.toString()) },
                            shape = ButtonDefaults.squareShape,
                            contentPadding = ButtonDefaults.contentPaddingFor(chipHeight),
                        ) {
                            Text(
                                text = "$presetWeeks wk",
                                style = DataNumeralSmallStyle,
                            )
                        }
                    }
                }
            }
        }

        // Body metrics (connected 3-field vertical stack for full-width legibility & crisp units)
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = stringResource(R.string.goal_body_metrics_heading),
                style = MaterialTheme.typography.titleSmallEmphasized,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.semantics { heading() },
            )

            val sexToggleColors = tonalConnectedToggleColors()
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
            ) {
                ToggleButton(
                    checked = sex == Sex.MALE,
                    onCheckedChange = { if (it) onSexChange(Sex.MALE) },
                    shapes = ButtonGroupDefaults.connectedLeadingButtonShapes(),
                    colors = sexToggleColors,
                    modifier = Modifier
                        .weight(1f)
                        .semantics { role = Role.RadioButton },
                ) {
                    Text(stringResource(R.string.goal_sex_male))
                }
                ToggleButton(
                    checked = sex == Sex.FEMALE,
                    onCheckedChange = { if (it) onSexChange(Sex.FEMALE) },
                    shapes = ButtonGroupDefaults.connectedTrailingButtonShapes(),
                    colors = sexToggleColors,
                    modifier = Modifier
                        .weight(1f)
                        .semantics { role = Role.RadioButton },
                ) {
                    Text(stringResource(R.string.goal_sex_female))
                }
            }

            val ageText = ageField.text.toString()
            val ageError = ageText.isNotBlank() && !isValidAgeInput(ageText)
            val weightText = weightField.text.toString()
            val weightError = weightText.isNotBlank() && !isValidWeightInput(weightText)
            val heightText = heightField.text.toString()
            val heightError = heightText.isNotBlank() && !isValidHeightInput(heightText)
            val fieldColors = connectedMetricFieldColors()

            Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                TextField(
                    state = ageField,
                    label = { Text(stringResource(R.string.goal_age_label)) },
                    placeholder = { Text("30") },
                    trailingIcon = {
                        FieldUnitBadge(
                            unit = stringResource(R.string.goal_unit_years),
                            isError = ageError,
                        )
                    },
                    textStyle = DataNumeralTitleStyle,
                    isError = ageError,
                    inputTransformation = DigitsOnlyInputTransformation(maxLength = 3),
                    lineLimits = TextFieldLineLimits.SingleLine,
                    shape = ConnectedTopFieldShape,
                    colors = fieldColors,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Next,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                AnimatedVisibility(
                    visible = ageError,
                    enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) +
                        expandVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                    exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
                        shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                ) {
                    Text(
                        text = stringResource(R.string.goal_error_age_range),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                    )
                }

                TextField(
                    state = weightField,
                    label = { Text(stringResource(R.string.goal_weight_label)) },
                    placeholder = { Text("75.0") },
                    trailingIcon = {
                        FieldUnitBadge(
                            unit = stringResource(R.string.goal_unit_kg),
                            isError = weightError,
                        )
                    },
                    textStyle = DataNumeralTitleStyle,
                    isError = weightError,
                    inputTransformation = SharedInputTransformations.Decimal6,
                    lineLimits = TextFieldLineLimits.SingleLine,
                    shape = ConnectedMiddleFieldShape,
                    colors = fieldColors,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Decimal,
                        imeAction = ImeAction.Next,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                AnimatedVisibility(
                    visible = weightError,
                    enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) +
                        expandVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                    exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
                        shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                ) {
                    Text(
                        text = stringResource(R.string.goal_error_weight_range),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                    )
                }

                TextField(
                    state = heightField,
                    label = { Text(stringResource(R.string.goal_height_label)) },
                    placeholder = { Text("175") },
                    trailingIcon = {
                        FieldUnitBadge(
                            unit = stringResource(R.string.goal_unit_cm),
                            isError = heightError,
                        )
                    },
                    textStyle = DataNumeralTitleStyle,
                    isError = heightError,
                    inputTransformation = SharedInputTransformations.Decimal6,
                    lineLimits = TextFieldLineLimits.SingleLine,
                    shape = ConnectedBottomFieldShape,
                    colors = fieldColors,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Decimal,
                        imeAction = ImeAction.Done,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                AnimatedVisibility(
                    visible = heightError,
                    enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) +
                        expandVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                    exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
                        shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                ) {
                    Text(
                        text = stringResource(R.string.goal_error_height_range),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                    )
                }
            }
        }

        // Activity level segmented list
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = stringResource(R.string.goal_activity_heading),
                style = MaterialTheme.typography.titleSmallEmphasized,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.semantics { heading() },
            )
            val activities = listOf(
                Triple(
                    ActivityLevel.SEDENTARY,
                    stringResource(R.string.goal_activity_sedentary_title),
                    stringResource(R.string.goal_activity_sedentary_summary),
                ),
                Triple(
                    ActivityLevel.LIGHT,
                    stringResource(R.string.goal_activity_light_title),
                    stringResource(R.string.goal_activity_light_summary),
                ),
                Triple(
                    ActivityLevel.MODERATE,
                    stringResource(R.string.goal_activity_moderate_title),
                    stringResource(R.string.goal_activity_moderate_summary),
                ),
                Triple(
                    ActivityLevel.ACTIVE,
                    stringResource(R.string.goal_activity_active_title),
                    stringResource(R.string.goal_activity_active_summary),
                ),
            )
            val activitySegmentedColors = ListItemDefaults.segmentedColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                selectedContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                selectedLeadingContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                selectedSupportingContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                activities.forEachIndexed { index, (level, title, summary) ->
                    val isSelected = activityLevel == level
                    SegmentedListItem(
                        selected = isSelected,
                        onClick = { onActivityChange(level) },
                        shapes = ListItemDefaults.segmentedShapes(index = index, count = activities.size),
                        colors = activitySegmentedColors,
                        leadingContent = {
                            RadioButton(selected = isSelected, onClick = null)
                        },
                        supportingContent = {
                            Text(text = summary, style = MaterialTheme.typography.bodySmall)
                        },
                        modifier = Modifier.semantics { role = Role.RadioButton },
                    ) {
                        Text(
                            text = title,
                            style = if (isSelected) {
                                MaterialTheme.typography.bodyLargeEmphasized
                            } else {
                                MaterialTheme.typography.bodyLarge
                            },
                        )
                    }
                }
            }
        }

        // Optional custom macros override
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SegmentedListItem(
                onClick = { onToggleCustomizeMacros(!customizeMacros) },
                shapes = ListItemDefaults.segmentedShapes(index = 0, count = 1),
                colors = ListItemDefaults.segmentedColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                ),
                supportingContent = {
                    Text(
                        text = stringResource(R.string.goal_customize_macros_summary),
                        style = MaterialTheme.typography.bodySmall,
                    )
                },
                trailingContent = {
                    Switch(checked = customizeMacros, onCheckedChange = null)
                },
                modifier = Modifier.semantics {
                    role = Role.Switch
                    toggleableState = ToggleableState(customizeMacros)
                },
            ) {
                Text(stringResource(R.string.goal_customize_macros_title))
            }

            AnimatedVisibility(
                visible = customizeMacros,
                enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) +
                    expandVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
                    shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
            ) {
                CustomMacrosInputRow(
                    proteinField = proteinField,
                    carbsField = carbsField,
                    fatField = fatField,
                )
            }
        }
    }
}

@OptIn(
    ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalLayoutApi::class,
)
@Composable
private fun ManualInputsSection(
    manualKcalField: TextFieldState,
    direction: GoalDirection,
    onDirectionChange: (GoalDirection) -> Unit,
    macroMode: ManualMacroMode,
    onMacroModeChange: (ManualMacroMode) -> Unit,
    proteinField: TextFieldState,
    carbsField: TextFieldState,
    fatField: TextFieldState,
) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            TextField(
                state = manualKcalField,
                label = { Text(stringResource(R.string.goal_manual_kcal_label)) },
                placeholder = { Text(stringResource(R.string.goal_manual_kcal_placeholder)) },
                trailingIcon = { FieldUnitBadge(unit = "kcal/day", isError = false) },
                textStyle = DataNumeralTitleStyle,
                inputTransformation = SharedInputTransformations.Digits5,
                lineLimits = TextFieldLineLimits.SingleLine,
                shape = TextFieldDefaults.roundedShape,
                colors = connectedMetricFieldColors(),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Done,
                ),
                modifier = Modifier.fillMaxWidth(),
            )

            val chipHeight = ButtonDefaults.ExtraSmallContainerHeight
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(1500, 1800, 2000, 2200, 2500).forEach { presetKcal ->
                    OutlinedButton(
                        onClick = { manualKcalField.setTextAndPlaceCursorAtEnd(presetKcal.toString()) },
                        shape = ButtonDefaults.squareShape,
                        contentPadding = ButtonDefaults.contentPaddingFor(chipHeight),
                    ) {
                        Text(
                            text = formatWholeKcal(presetKcal),
                            style = DataNumeralSmallStyle,
                        )
                    }
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = stringResource(R.string.goal_direction_heading),
                style = MaterialTheme.typography.titleSmallEmphasized,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.semantics { heading() },
            )
            DirectionToggleGroup(
                selected = direction,
                onSelect = onDirectionChange,
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = stringResource(R.string.goal_macro_split_heading),
                style = MaterialTheme.typography.titleSmallEmphasized,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.semantics { heading() },
            )

            val macroToggleColors = tonalConnectedToggleColors()
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
            ) {
                ToggleButton(
                    checked = macroMode == ManualMacroMode.BALANCED,
                    onCheckedChange = { if (it) onMacroModeChange(ManualMacroMode.BALANCED) },
                    shapes = ButtonGroupDefaults.connectedLeadingButtonShapes(),
                    colors = macroToggleColors,
                    modifier = Modifier
                        .weight(1f)
                        .semantics { role = Role.RadioButton },
                ) {
                    Text(
                        text = stringResource(R.string.goal_macro_preset_balanced),
                        maxLines = 1,
                        softWrap = false,
                    )
                }
                ToggleButton(
                    checked = macroMode == ManualMacroMode.HIGH_PROTEIN,
                    onCheckedChange = { if (it) onMacroModeChange(ManualMacroMode.HIGH_PROTEIN) },
                    shapes = ButtonGroupDefaults.connectedMiddleButtonShapes(),
                    colors = macroToggleColors,
                    modifier = Modifier
                        .weight(1f)
                        .semantics { role = Role.RadioButton },
                ) {
                    Text(
                        text = stringResource(R.string.goal_macro_preset_high_protein),
                        maxLines = 1,
                        softWrap = false,
                    )
                }
                ToggleButton(
                    checked = macroMode == ManualMacroMode.CUSTOM,
                    onCheckedChange = { if (it) onMacroModeChange(ManualMacroMode.CUSTOM) },
                    shapes = ButtonGroupDefaults.connectedTrailingButtonShapes(),
                    colors = macroToggleColors,
                    modifier = Modifier
                        .weight(1f)
                        .semantics { role = Role.RadioButton },
                ) {
                    Text(
                        text = stringResource(R.string.goal_macro_preset_custom),
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }

            AnimatedVisibility(
                visible = macroMode == ManualMacroMode.CUSTOM,
                enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) +
                    expandVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
                    shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
            ) {
                CustomMacrosInputRow(
                    proteinField = proteinField,
                    carbsField = carbsField,
                    fatField = fatField,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun tonalConnectedToggleColors(): ToggleButtonColors =
    ToggleButtonDefaults.colors(
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        checkedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
        checkedContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    )

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DirectionToggleGroup(
    selected: GoalDirection,
    onSelect: (GoalDirection) -> Unit,
    modifier: Modifier = Modifier,
) {
    val toggleColors = tonalConnectedToggleColors()
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
    ) {
        ToggleButton(
            checked = selected == GoalDirection.LOSE,
            onCheckedChange = { if (it) onSelect(GoalDirection.LOSE) },
            shapes = ButtonGroupDefaults.connectedLeadingButtonShapes(),
            colors = toggleColors,
            modifier = Modifier
                .weight(1f)
                .semantics { role = Role.RadioButton },
        ) {
            Text(stringResource(R.string.goal_direction_lose), maxLines = 1, softWrap = false)
        }
        ToggleButton(
            checked = selected == GoalDirection.MAINTAIN,
            onCheckedChange = { if (it) onSelect(GoalDirection.MAINTAIN) },
            shapes = ButtonGroupDefaults.connectedMiddleButtonShapes(),
            colors = toggleColors,
            modifier = Modifier
                .weight(1f)
                .semantics { role = Role.RadioButton },
        ) {
            Text(stringResource(R.string.goal_direction_maintain), maxLines = 1, softWrap = false)
        }
        ToggleButton(
            checked = selected == GoalDirection.GAIN,
            onCheckedChange = { if (it) onSelect(GoalDirection.GAIN) },
            shapes = ButtonGroupDefaults.connectedTrailingButtonShapes(),
            colors = toggleColors,
            modifier = Modifier
                .weight(1f)
                .semantics { role = Role.RadioButton },
        ) {
            Text(stringResource(R.string.goal_direction_gain), maxLines = 1, softWrap = false)
        }
    }
}

private val ConnectedTopFieldShape = RoundedCornerShape(
    topStart = 20.dp,
    topEnd = 20.dp,
    bottomStart = 6.dp,
    bottomEnd = 6.dp,
)

private val ConnectedMiddleFieldShape = RoundedCornerShape(6.dp)

private val ConnectedBottomFieldShape = RoundedCornerShape(
    topStart = 6.dp,
    topEnd = 6.dp,
    bottomStart = 20.dp,
    bottomEnd = 20.dp,
)

@Composable
private fun connectedMetricFieldColors() = TextFieldDefaults.tonalColors().copy(
    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
)

@Composable
private fun FieldUnitBadge(
    unit: String,
    isError: Boolean,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = CircleShape,
        color = if (isError) {
            MaterialTheme.colorScheme.errorContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        modifier = modifier.padding(end = 12.dp),
    ) {
        Text(
            text = unit,
            style = DataNumeralSmallStyle,
            color = if (isError) {
                MaterialTheme.colorScheme.onErrorContainer
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

internal class DigitsOnlyInputTransformation(
    private val maxLength: Int,
) : InputTransformation {
    override fun TextFieldBuffer.transformInput() {
        val current = asCharSequence()
        if (current.length > maxLength || current.any { !it.isDigit() }) {
            revertAllChanges()
        }
    }
}

internal class DecimalInputTransformation(
    private val maxLength: Int,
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

internal fun isValidAgeInput(raw: String): Boolean {
    val value = raw.trim().toIntOrNull() ?: return false
    return value in 1..120
}

internal fun isValidWeightInput(raw: String): Boolean {
    val value = parseDecimalInput(raw) ?: return false
    return value in 1.0..700.0
}

internal fun isValidHeightInput(raw: String): Boolean {
    val value = parseDecimalInput(raw) ?: return false
    return value in 50.0..300.0
}

internal fun isValidWeightChangeInput(raw: String): Boolean {
    val value = parseDecimalInput(raw) ?: return false
    return value > 0.0 && value <= 1_000_000_000.0
}

internal fun isValidTimeframeWeeksInput(raw: String): Boolean {
    val value = raw.trim().toIntOrNull() ?: return false
    return value >= 1
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CustomMacrosInputRow(
    proteinField: TextFieldState,
    carbsField: TextFieldState,
    fatField: TextFieldState,
    modifier: Modifier = Modifier,
) {
    val macroColors = KcalioTheme.macroColors
    val fieldColors = connectedMetricFieldColors()
    val gramsUnit = stringResource(R.string.goal_unit_grams)

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
    ) {
        TextField(
            state = proteinField,
            label = { Text(stringResource(R.string.goal_protein_label)) },
            leadingIcon = {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .background(macroColors.protein.color, CircleShape)
                        .semantics { hideFromAccessibility() },
                )
            },
            trailingIcon = { FieldUnitBadge(unit = gramsUnit, isError = false) },
            textStyle = DataNumeralTitleStyle,
            inputTransformation = SharedInputTransformations.Digits4,
            lineLimits = TextFieldLineLimits.SingleLine,
            shape = ConnectedTopFieldShape,
            colors = fieldColors,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Number,
                imeAction = ImeAction.Next,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
        TextField(
            state = carbsField,
            label = { Text(stringResource(R.string.goal_carbs_label)) },
            leadingIcon = {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .background(macroColors.carbs.color, CircleShape)
                        .semantics { hideFromAccessibility() },
                )
            },
            trailingIcon = { FieldUnitBadge(unit = gramsUnit, isError = false) },
            textStyle = DataNumeralTitleStyle,
            inputTransformation = SharedInputTransformations.Digits4,
            lineLimits = TextFieldLineLimits.SingleLine,
            shape = ConnectedMiddleFieldShape,
            colors = fieldColors,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Number,
                imeAction = ImeAction.Next,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
        TextField(
            state = fatField,
            label = { Text(stringResource(R.string.goal_fat_label)) },
            leadingIcon = {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .background(macroColors.fat.color, CircleShape)
                        .semantics { hideFromAccessibility() },
                )
            },
            trailingIcon = { FieldUnitBadge(unit = gramsUnit, isError = false) },
            textStyle = DataNumeralTitleStyle,
            inputTransformation = SharedInputTransformations.Digits4,
            lineLimits = TextFieldLineLimits.SingleLine,
            shape = ConnectedBottomFieldShape,
            colors = fieldColors,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Number,
                imeAction = ImeAction.Done,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
internal fun MacroTargetChip(
    label: String,
    grams: Int,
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
                text = "${grams}g",
                style = DataNumeralMediumStyle,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
            )
        }
    }
}

@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
)
@Composable
fun DailyGoalSection(
    activeGoal: ActiveGoal?,
    goalFeedbackMessage: String?,
    goalFeedbackIsError: Boolean,
    emphasizePrimaryCta: Boolean,
    onOpenGoalCalculator: () -> Unit,
    onDismissFeedback: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val macroColors = KcalioTheme.macroColors
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = stringResource(R.string.goal_section_heading),
                style = MaterialTheme.typography.titleMediumEmphasized,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp)
                    .semantics { heading() },
            )
            if (activeGoal != null) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                ) {
                    Text(
                        text = if (activeGoal.goalMode == GoalMode.TIMEFRAME_PLAN) {
                            stringResource(R.string.goal_mode_badge_timeframe)
                        } else {
                            stringResource(R.string.goal_mode_badge_manual)
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = goalFeedbackMessage != null,
            enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) +
                expandVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
            exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
                shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
        ) {
            val containerColor = if (goalFeedbackIsError) {
                MaterialTheme.colorScheme.errorContainer
            } else {
                MaterialTheme.colorScheme.secondaryContainer
            }
            val contentColor = if (goalFeedbackIsError) {
                MaterialTheme.colorScheme.onErrorContainer
            } else {
                MaterialTheme.colorScheme.onSecondaryContainer
            }
            Surface(
                shape = MaterialTheme.shapes.extraLarge,
                color = containerColor,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, top = 8.dp, end = 4.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        painter = painterResource(
                            if (goalFeedbackIsError) R.drawable.ic_warning else R.drawable.ic_check,
                        ),
                        contentDescription = null,
                        tint = contentColor,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = goalFeedbackMessage.orEmpty(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = contentColor,
                        modifier = Modifier.weight(1f),
                    )
                    TooltipBox(
                        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
                            TooltipAnchorPosition.Below,
                        ),
                        tooltip = {
                            PlainTooltip(caretShape = TooltipDefaults.caretShape()) {
                                Text(stringResource(R.string.settings_vault_dismiss))
                            }
                        },
                        state = rememberTooltipState(),
                    ) {
                        IconButton(
                            onClick = onDismissFeedback,
                            shapes = IconButtonDefaults.shapes(),
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_close),
                                contentDescription = stringResource(R.string.settings_vault_dismiss),
                                tint = contentColor,
                            )
                        }
                    }
                }
            }
        }

        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (activeGoal != null) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = formatWholeKcal(activeGoal.kcalTarget),
                                style = GoalHeroNumeralStyle,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.alignByBaseline(),
                            )
                            Text(
                                text = "kcal/day",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.alignByBaseline(),
                            )
                        }

                        val planSubtitle = buildActiveGoalSubtitle(activeGoal)
                        Text(
                            text = planSubtitle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )

                        val finishIso = activeGoal.projectedFinishDateIso
                        if (finishIso != null) {
                            Text(
                                text = "Target finish: ${formatFinishDate(finishIso)}",
                                style = DataNumeralSmallStyle,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        MacroTargetChip(
                            label = "Protein",
                            grams = activeGoal.proteinTargetG,
                            role = macroColors.protein,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                        )
                        MacroTargetChip(
                            label = "Carbs",
                            grams = activeGoal.carbsTargetG,
                            role = macroColors.carbs,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                        )
                        MacroTargetChip(
                            label = "Fat",
                            grams = activeGoal.fatTargetG,
                            role = macroColors.fat,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                        )
                    }

                    val buttonHeight = ButtonDefaults.MinHeight
                    FilledTonalButton(
                        onClick = onOpenGoalCalculator,
                        shapes = ButtonDefaults.shapesFor(buttonHeight),
                        contentPadding = ButtonDefaults.contentPaddingFor(buttonHeight),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_edit),
                            contentDescription = null,
                            modifier = Modifier.size(ButtonDefaults.iconSizeFor(buttonHeight)),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.goal_edit_cta),
                            style = ButtonDefaults.textStyleFor(buttonHeight),
                        )
                    }
                } else {
                    Row(
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_flag),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp),
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.no_goal_set),
                                style = MaterialTheme.typography.titleSmallEmphasized,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = stringResource(R.string.goal_empty_summary),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    val buttonHeight = ButtonDefaults.MinHeight
                    if (emphasizePrimaryCta) {
                        Button(
                            onClick = onOpenGoalCalculator,
                            shapes = ButtonDefaults.shapesFor(buttonHeight),
                            contentPadding = ButtonDefaults.contentPaddingFor(buttonHeight),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp),
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_flag),
                                contentDescription = null,
                                modifier = Modifier.size(ButtonDefaults.iconSizeFor(buttonHeight)),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.goal_set_cta),
                                style = ButtonDefaults.textStyleFor(buttonHeight),
                            )
                        }
                    } else {
                        FilledTonalButton(
                            onClick = onOpenGoalCalculator,
                            shapes = ButtonDefaults.shapesFor(buttonHeight),
                            contentPadding = ButtonDefaults.contentPaddingFor(buttonHeight),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp),
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_flag),
                                contentDescription = null,
                                modifier = Modifier.size(ButtonDefaults.iconSizeFor(buttonHeight)),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.goal_set_cta),
                                style = ButtonDefaults.textStyleFor(buttonHeight),
                            )
                        }
                    }
                }
            }
        }
    }
}

internal sealed interface GoalDraftEvaluation {
    data object Incomplete : GoalDraftEvaluation
    data class ValidationFailed(val error: GoalValidationError) : GoalDraftEvaluation
    data class Calculated(
        val input: GoalCalculationInput,
        val plan: GoalPlan,
    ) : GoalDraftEvaluation
}

internal fun evaluateGoalDraft(
    calculator: CalculateGoalPlanUseCase,
    mode: GoalMode,
    timeframeDirection: GoalDirection,
    manualDirection: GoalDirection,
    sex: Sex,
    activityLevel: ActivityLevel,
    ageRaw: String,
    weightRaw: String,
    heightRaw: String,
    weightChangeRaw: String,
    weeksRaw: String,
    manualKcalRaw: String,
    timeframeCustomMacros: Boolean,
    manualMacroMode: ManualMacroMode,
    proteinRaw: String,
    carbsRaw: String,
    fatRaw: String,
    effectiveDate: LocalDate,
): GoalDraftEvaluation {
    return when (mode) {
        GoalMode.TIMEFRAME_PLAN -> {
            if (ageRaw.isBlank() || weightRaw.isBlank() || heightRaw.isBlank()) {
                return GoalDraftEvaluation.Incomplete
            }
            val age = ageRaw.trim().toIntOrNull()
            val weight = parseDecimalInput(weightRaw)
            val height = parseDecimalInput(heightRaw)
            if (age == null || weight == null || height == null) {
                return GoalDraftEvaluation.ValidationFailed(GoalValidationError.InvalidBodyMetrics)
            }

            val targetChange: Double?
            val weeks: Int?
            if (timeframeDirection == GoalDirection.MAINTAIN) {
                targetChange = null
                weeks = null
            } else {
                if (weightChangeRaw.isBlank() || weeksRaw.isBlank()) {
                    return GoalDraftEvaluation.Incomplete
                }
                targetChange = parseDecimalInput(weightChangeRaw)
                weeks = weeksRaw.trim().toIntOrNull()
                if (targetChange == null || weeks == null) {
                    return GoalDraftEvaluation.ValidationFailed(
                        GoalValidationError.InvalidTimeframeParameters,
                    )
                }
            }

            val macroOverrides = if (timeframeCustomMacros) {
                parseMacroSplit(proteinRaw, carbsRaw, fatRaw)
                    ?: return GoalDraftEvaluation.ValidationFailed(GoalValidationError.InvalidMacros)
            } else {
                null
            }

            val input = GoalCalculationInput.TimeframePlanInput(
                sex = sex,
                ageYears = age,
                weightKg = weight,
                heightCm = height,
                activityLevel = activityLevel,
                goalDirection = timeframeDirection,
                targetWeightChangeKg = targetChange,
                timeframeWeeks = weeks,
                macroOverrides = macroOverrides,
                effectiveDate = effectiveDate,
            )
            when (val res = calculator(input)) {
                is GoalCalculationResult.Success -> GoalDraftEvaluation.Calculated(input, res.plan)
                is GoalCalculationResult.Invalid -> GoalDraftEvaluation.ValidationFailed(res.error)
            }
        }

        GoalMode.MANUAL -> {
            if (manualKcalRaw.isBlank()) {
                return GoalDraftEvaluation.Incomplete
            }
            val kcal = manualKcalRaw.trim().toIntOrNull()
                ?: return GoalDraftEvaluation.ValidationFailed(
                    GoalValidationError.NonPositiveCalorieTarget(0),
                )
            val preset = when (manualMacroMode) {
                ManualMacroMode.BALANCED -> MacroPreset.BALANCED_30_40_30
                ManualMacroMode.HIGH_PROTEIN -> MacroPreset.HIGH_PROTEIN_35_35_30
                ManualMacroMode.CUSTOM -> MacroPreset.BALANCED_30_40_30
            }
            val customSplit = if (manualMacroMode == ManualMacroMode.CUSTOM) {
                parseMacroSplit(proteinRaw, carbsRaw, fatRaw)
                    ?: return GoalDraftEvaluation.ValidationFailed(GoalValidationError.InvalidMacros)
            } else {
                null
            }
            val input = GoalCalculationInput.ManualGoalInput(
                kcalTarget = kcal,
                goalDirection = manualDirection,
                macroSplit = customSplit,
                macroPreset = preset,
                effectiveDate = effectiveDate,
            )
            when (val res = calculator(input)) {
                is GoalCalculationResult.Success -> GoalDraftEvaluation.Calculated(input, res.plan)
                is GoalCalculationResult.Invalid -> GoalDraftEvaluation.ValidationFailed(res.error)
            }
        }
    }
}

private fun parseDecimalInput(raw: String): Double? {
    val parsed = raw.trim().replace(',', '.').toDoubleOrNull() ?: return null
    return parsed.takeIf { it.isFinite() }
}

private fun parseMacroSplit(
    proteinRaw: String,
    carbsRaw: String,
    fatRaw: String,
): MacroSplit? {
    val p = proteinRaw.trim().toIntOrNull() ?: return null
    val c = carbsRaw.trim().toIntOrNull() ?: return null
    val f = fatRaw.trim().toIntOrNull() ?: return null
    if (p < 0 || c < 0 || f < 0) return null
    return MacroSplit(proteinG = p, carbsG = c, fatG = f)
}

private fun formatCleanDecimal(value: Double): String {
    return if (value % 1.0 == 0.0) {
        value.roundToInt().toString()
    } else {
        String.format(Locale.US, "%.1f", value)
    }
}

private fun formatRate(rate: Double): String {
    return String.format(Locale.US, "%.2f", rate).trimEnd('0').trimEnd('.')
}

private fun formatWholeKcal(value: Int): String {
    return formatLocalizedInteger(value)
}

private fun formatFinishDate(isoDate: String): String {
    return runCatching {
        LocalDate.parse(isoDate).format(GoalFinishDateFormatter)
    }.getOrDefault(isoDate)
}

private fun buildActiveGoalSubtitle(goal: ActiveGoal): String {
    return when (goal.goalMode) {
        GoalMode.TIMEFRAME_PLAN -> {
            val change = goal.targetWeightChangeKg
            val weeks = goal.timeframeWeeks
            val rate = goal.weeklyRateKg
            if (goal.goalDirection != GoalDirection.MAINTAIN &&
                change != null &&
                weeks != null &&
                rate != null
            ) {
                val verb = if (goal.goalDirection == GoalDirection.LOSE) "Lose" else "Gain"
                val wkUnit = if (weeks == 1) "week" else "weeks"
                "$verb ${formatCleanDecimal(change)} kg in $weeks $wkUnit · ${formatRate(rate)} kg/wk"
            } else {
                "Maintain weight · Calculated from body metrics"
            }
        }

        GoalMode.MANUAL -> {
            val directionText = when (goal.goalDirection) {
                GoalDirection.LOSE -> "Lose"
                GoalDirection.MAINTAIN -> "Maintain"
                GoalDirection.GAIN -> "Gain"
            }
            "Manual daily target · $directionText"
        }
    }
}

@Preview(name = "Goal Calculator Narrow Empty 360dp Light", widthDp = 360, heightDp = 1120, showBackground = true)
@Composable
private fun GoalCalculatorNarrowEmptyLightPreview() {
    KcalioTheme(darkTheme = false, dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
            GoalCalculatorContent(
                activeGoal = null,
                profilePreferences = UserProfilePreferences(sex = Sex.MALE),
                latestWeightKg = 62.0,
                todayDate = LocalDate.of(2026, 12, 28),
                onDismiss = {},
                onSave = {},
            )
        }
    }
}

@Preview(name = "Goal Calculator Timeframe Light", widthDp = 412, heightDp = 1380, showBackground = true)
@Composable
private fun GoalCalculatorTimeframeLightPreview() {
    KcalioTheme(darkTheme = false, dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
            GoalCalculatorContent(
                activeGoal = ActiveGoal(
                    effectiveDateIso = "2026-12-28",
                    goalMode = GoalMode.TIMEFRAME_PLAN,
                    goalDirection = GoalDirection.LOSE,
                    kcalTarget = 2209,
                    proteinTargetG = 144,
                    carbsTargetG = 260,
                    fatTargetG = 66,
                    targetWeightChangeKg = 5.0,
                    timeframeWeeks = 10,
                ),
                profilePreferences = UserProfilePreferences(
                    sex = Sex.MALE,
                    ageYears = 30,
                    heightCm = 180.0,
                    activityLevel = ActivityLevel.MODERATE,
                ),
                latestWeightKg = 80.0,
                todayDate = LocalDate.of(2026, 12, 28),
                onDismiss = {},
                onSave = {},
            )
        }
    }
}

@Preview(name = "Goal Calculator Warning Dark", widthDp = 412, heightDp = 1050, showBackground = true)
@Composable
private fun GoalCalculatorWarningDarkPreview() {
    KcalioTheme(darkTheme = true, dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
            GoalCalculatorContent(
                activeGoal = ActiveGoal(
                    effectiveDateIso = "2026-12-28",
                    goalMode = GoalMode.TIMEFRAME_PLAN,
                    goalDirection = GoalDirection.LOSE,
                    kcalTarget = 980,
                    proteinTargetG = 100,
                    carbsTargetG = 80,
                    fatTargetG = 30,
                    targetWeightChangeKg = 6.0,
                    timeframeWeeks = 4,
                ),
                profilePreferences = UserProfilePreferences(
                    sex = Sex.MALE,
                    ageYears = 30,
                    heightCm = 180.0,
                    activityLevel = ActivityLevel.SEDENTARY,
                ),
                latestWeightKg = 80.0,
                todayDate = LocalDate.of(2026, 12, 28),
                onDismiss = {},
                onSave = {},
            )
        }
    }
}

@Preview(name = "Goal Calculator Manual Dark", widthDp = 412, heightDp = 820, showBackground = true)
@Composable
private fun GoalCalculatorManualDarkPreview() {
    KcalioTheme(darkTheme = true, dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
            GoalCalculatorContent(
                activeGoal = ActiveGoal(
                    effectiveDateIso = "2026-12-28",
                    goalMode = GoalMode.MANUAL,
                    goalDirection = GoalDirection.MAINTAIN,
                    kcalTarget = 2000,
                    proteinTargetG = 150,
                    carbsTargetG = 200,
                    fatTargetG = 67,
                ),
                profilePreferences = UserProfilePreferences(),
                latestWeightKg = null,
                todayDate = LocalDate.of(2026, 12, 28),
                onDismiss = {},
                onSave = {},
            )
        }
    }
}
