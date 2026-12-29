package com.kcalio.app.ui.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kcalio.app.R
import com.kcalio.app.domain.model.ActiveGoal
import com.kcalio.app.domain.model.ActivityLevel
import com.kcalio.app.domain.model.AppColorPalette
import com.kcalio.app.domain.model.GoalCalculationInput
import com.kcalio.app.domain.model.GoalCalculationResult
import com.kcalio.app.domain.model.GoalDirection
import com.kcalio.app.domain.model.GoalMode
import com.kcalio.app.domain.model.GoalPlan
import com.kcalio.app.domain.model.MacroPreset
import com.kcalio.app.domain.model.Sex
import com.kcalio.app.domain.model.UserProfilePreferences
import com.kcalio.app.domain.usecase.CalculateGoalPlanUseCase
import com.kcalio.app.ui.components.formatLocalizedInteger
import com.kcalio.app.ui.components.horizontalFadingEdge
import com.kcalio.app.ui.theme.DataNumeralSmallStyle
import com.kcalio.app.ui.theme.KcalioTheme
import java.time.LocalDate
import java.util.Locale
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private const val FORMULA_KCAL_PER_KG = 7700.0
private const val FORMULA_DAYS_PER_WEEK = 7.0
private const val FORMULA_PROTEIN_G_PER_KG = 1.8
private const val FORMULA_PROTEIN_MAX_SHARE = 0.40
private const val FORMULA_FAT_SHARE = 0.27
private const val FORMULA_KCAL_PER_G_PROTEIN = 4
private const val FORMULA_KCAL_PER_G_CARBS = 4
private const val FORMULA_KCAL_PER_G_FAT = 9

private val EquationPlateShape = RoundedCornerShape(14.dp)

@OptIn(ExperimentalTextApi::class)
private fun mathFlexFont(
    weight: Int,
    slant: Float = 0f,
    opticalSizeSp: Float = 15f,
): FontFamily = FontFamily(
    Font(
        resId = R.font.google_sans_flex,
        weight = FontWeight(weight),
        variationSettings = FontVariation.Settings(
            FontVariation.weight(weight),
            FontVariation.opticalSizing(opticalSizeSp.sp),
            FontVariation.slant(slant),
        ),
    ),
)

@OptIn(ExperimentalTextApi::class)
private fun mathCodeFont(weight: Int): FontFamily = FontFamily(
    Font(
        resId = R.font.google_sans_code,
        weight = FontWeight(weight),
        variationSettings = FontVariation.Settings(
            FontVariation.weight(weight),
        ),
    ),
)

private val MathVarFontFamily = mathFlexFont(weight = 600, slant = -10f, opticalSizeSp = 15f)
private val MathFuncFontFamily = mathFlexFont(weight = 500, slant = 0f, opticalSizeSp = 15f)
private val MathOpFontFamily = mathFlexFont(weight = 400, slant = 0f, opticalSizeSp = 15f)
private val MathNumFontFamily = mathCodeFont(weight = 500)
private val MathNumBoldFontFamily = mathCodeFont(weight = 700)

private val MathVarStyle = TextStyle(
    fontFamily = MathVarFontFamily,
    fontWeight = FontWeight(600),
    fontSize = 15.sp,
    lineHeight = 20.sp,
)

private val MathFuncStyle = TextStyle(
    fontFamily = MathFuncFontFamily,
    fontWeight = FontWeight(500),
    fontSize = 14.sp,
    lineHeight = 20.sp,
)

private val MathOpStyle = TextStyle(
    fontFamily = MathOpFontFamily,
    fontWeight = FontWeight(400),
    fontSize = 15.sp,
    lineHeight = 20.sp,
)

private val MathNumStyle = TextStyle(
    fontFamily = MathNumFontFamily,
    fontWeight = FontWeight(500),
    fontSize = 14.sp,
    lineHeight = 20.sp,
    fontFeatureSettings = "tnum",
)

private val MathSmallVarStyle = MathVarStyle.copy(fontSize = 13.5.sp, lineHeight = 17.sp)
private val MathSmallFuncStyle = MathFuncStyle.copy(fontSize = 13.sp, lineHeight = 17.sp)
private val MathSmallOpStyle = MathOpStyle.copy(fontSize = 13.5.sp, lineHeight = 17.sp)
private val MathSmallNumStyle = MathNumStyle.copy(fontSize = 13.sp, lineHeight = 17.sp)
private val MathSmallNumBoldStyle = MathSmallNumStyle.copy(
    fontFamily = MathNumBoldFontFamily,
    fontWeight = FontWeight(700),
)

private class FormulaSymbolEntry(
    val symbol: String,
    val meaning: String,
    val isNumeric: Boolean = false,
)

private val TimeframeStaticLegendPrefix = arrayOf(
    FormulaSymbolEntry("W", "weight (kg)"),
    FormulaSymbolEntry("H", "height (cm)"),
    FormulaSymbolEntry("A", "age (yrs)"),
)

private val TimeframeStaticLegendSuffix = arrayOf(
    FormulaSymbolEntry("ΔW", "target change (kg)"),
    FormulaSymbolEntry("t", "timeframe (weeks)"),
    FormulaSymbolEntry("7,700", "kcal/kg body mass", isNumeric = true),
)

private val ManualStaticLegendEntries = arrayOf(
    FormulaSymbolEntry("P", "protein (4 kcal/g)"),
    FormulaSymbolEntry("C", "carbs (4 kcal/g)"),
    FormulaSymbolEntry("F", "fat (9 kcal/g)"),
)

private enum class MathDelimiterKind {
    PARENTHESES,
    FLOOR,
}

/**
 * Pure domain snapshot describing the exact mathematical steps evaluated for the active goal draft
 * or saved goal. Mirrors [CalculateGoalPlanUseCase] 1-for-1 so rendered formulas and live
 * substitutions never drift from production computation.
 */
internal data class GoalFormulaSnapshot(
    val mode: GoalMode,
    val direction: GoalDirection,
    val sex: Sex,
    val activityLevel: ActivityLevel,
    val manualMacroMode: ManualMacroMode,
    val usesCustomMacros: Boolean,
    val liveTimeframe: LiveTimeframeBreakdown? = null,
    val liveManual: LiveManualBreakdown? = null,
)

internal data class LiveTimeframeBreakdown(
    val weightKg: Double,
    val heightCm: Double,
    val ageYears: Int,
    val sexOffset: Int,
    val activityMultiplier: Double,
    val bmr: Double,
    val tdee: Double,
    val targetWeightChangeKg: Double?,
    val timeframeWeeks: Int?,
    val dailyDelta: Double,
    val weeklyRateKg: Double?,
    val kcalTarget: Int,
    val proteinWeightBasedG: Int,
    val proteinCapG: Int,
    val proteinTargetG: Int,
    val fatTargetG: Int,
    val carbsTargetG: Int,
    val customMacrosKcal: Int?,
)

internal data class LiveManualBreakdown(
    val kcalTarget: Int,
    val preset: MacroPreset?,
    val proteinTargetG: Int,
    val carbsTargetG: Int,
    val fatTargetG: Int,
    val customMacrosKcal: Int?,
)

internal fun buildGoalFormulaSnapshot(
    mode: GoalMode,
    timeframeDirection: GoalDirection,
    manualDirection: GoalDirection,
    sex: Sex,
    activityLevel: ActivityLevel,
    timeframeCustomMacros: Boolean,
    manualMacroMode: ManualMacroMode,
    activeInput: GoalCalculationInput?,
    activePlan: GoalPlan?,
): GoalFormulaSnapshot {
    return when (mode) {
        GoalMode.TIMEFRAME_PLAN -> {
            val tfInput = activeInput as? GoalCalculationInput.TimeframePlanInput
            val live = if (tfInput != null &&
                activePlan != null &&
                activePlan.goalMode == GoalMode.TIMEFRAME_PLAN &&
                activePlan.bmr != null &&
                activePlan.tdee != null
            ) {
                val sexOffset = if (tfInput.sex == Sex.MALE) 5 else -161
                val dailyDelta = if (tfInput.goalDirection == GoalDirection.MAINTAIN) {
                    0.0
                } else {
                    (tfInput.targetWeightChangeKg!! * FORMULA_KCAL_PER_KG) /
                        (tfInput.timeframeWeeks!! * FORMULA_DAYS_PER_WEEK)
                }
                val proteinWeightG = (FORMULA_PROTEIN_G_PER_KG * tfInput.weightKg).roundToInt()
                val proteinCapG = floor(
                    (activePlan.kcalTarget * FORMULA_PROTEIN_MAX_SHARE) / FORMULA_KCAL_PER_G_PROTEIN,
                ).toInt()
                val customKcal = if (timeframeCustomMacros || tfInput.macroOverrides != null) {
                    macroEnergyKcal(
                        proteinG = activePlan.proteinTargetG,
                        carbsG = activePlan.carbsTargetG,
                        fatG = activePlan.fatTargetG,
                    )
                } else {
                    null
                }
                LiveTimeframeBreakdown(
                    weightKg = tfInput.weightKg,
                    heightCm = tfInput.heightCm,
                    ageYears = tfInput.ageYears,
                    sexOffset = sexOffset,
                    activityMultiplier = tfInput.activityLevel.multiplier,
                    bmr = activePlan.bmr,
                    tdee = activePlan.tdee,
                    targetWeightChangeKg = tfInput.targetWeightChangeKg,
                    timeframeWeeks = tfInput.timeframeWeeks,
                    dailyDelta = dailyDelta,
                    weeklyRateKg = activePlan.weeklyRateKg,
                    kcalTarget = activePlan.kcalTarget,
                    proteinWeightBasedG = proteinWeightG,
                    proteinCapG = proteinCapG,
                    proteinTargetG = activePlan.proteinTargetG,
                    fatTargetG = activePlan.fatTargetG,
                    carbsTargetG = activePlan.carbsTargetG,
                    customMacrosKcal = customKcal,
                )
            } else {
                null
            }
            GoalFormulaSnapshot(
                mode = GoalMode.TIMEFRAME_PLAN,
                direction = timeframeDirection,
                sex = sex,
                activityLevel = activityLevel,
                manualMacroMode = manualMacroMode,
                usesCustomMacros = timeframeCustomMacros,
                liveTimeframe = live,
            )
        }

        GoalMode.MANUAL -> {
            val manualInput = activeInput as? GoalCalculationInput.ManualGoalInput
            val isCustom = manualMacroMode == ManualMacroMode.CUSTOM
            val preset = when (manualMacroMode) {
                ManualMacroMode.BALANCED -> MacroPreset.BALANCED_30_40_30
                ManualMacroMode.HIGH_PROTEIN -> MacroPreset.HIGH_PROTEIN_35_35_30
                ManualMacroMode.CUSTOM -> null
            }
            val live = if (manualInput != null &&
                activePlan != null &&
                activePlan.goalMode == GoalMode.MANUAL
            ) {
                LiveManualBreakdown(
                    kcalTarget = activePlan.kcalTarget,
                    preset = if (isCustom) null else manualInput.macroPreset,
                    proteinTargetG = activePlan.proteinTargetG,
                    carbsTargetG = activePlan.carbsTargetG,
                    fatTargetG = activePlan.fatTargetG,
                    customMacrosKcal = if (isCustom) {
                        macroEnergyKcal(
                            proteinG = activePlan.proteinTargetG,
                            carbsG = activePlan.carbsTargetG,
                            fatG = activePlan.fatTargetG,
                        )
                    } else {
                        null
                    },
                )
            } else {
                null
            }
            GoalFormulaSnapshot(
                mode = GoalMode.MANUAL,
                direction = manualDirection,
                sex = sex,
                activityLevel = activityLevel,
                manualMacroMode = manualMacroMode,
                usesCustomMacros = isCustom,
                liveManual = live,
            )
        }
    }
}

internal val SharedGoalCalculator: CalculateGoalPlanUseCase = CalculateGoalPlanUseCase()

/**
 * Builds a [GoalFormulaSnapshot] from persisted [ActiveGoal] + profile/weight state for display
 * inside Settings without needing the calculator sheet open.
 */
internal fun buildGoalFormulaSnapshotFromActiveGoal(
    activeGoal: ActiveGoal?,
    profilePreferences: UserProfilePreferences,
    latestWeightKg: Double?,
    calculator: CalculateGoalPlanUseCase = SharedGoalCalculator,
): GoalFormulaSnapshot {
    val sex = profilePreferences.sex ?: Sex.MALE
    val activity = profilePreferences.activityLevel ?: ActivityLevel.MODERATE
    if (activeGoal == null) {
        return GoalFormulaSnapshot(
            mode = GoalMode.TIMEFRAME_PLAN,
            direction = GoalDirection.LOSE,
            sex = sex,
            activityLevel = activity,
            manualMacroMode = ManualMacroMode.BALANCED,
            usesCustomMacros = false,
        )
    }

    return when (activeGoal.goalMode) {
        GoalMode.TIMEFRAME_PLAN -> {
            val age = profilePreferences.ageYears
            val height = profilePreferences.heightCm
            val weight = latestWeightKg
            val effectiveDate = runCatching { LocalDate.parse(activeGoal.effectiveDateIso) }
                .getOrElse { LocalDate.now() }
            if (age != null && height != null && weight != null) {
                val input = GoalCalculationInput.TimeframePlanInput(
                    sex = sex,
                    ageYears = age,
                    weightKg = weight,
                    heightCm = height,
                    activityLevel = activity,
                    goalDirection = activeGoal.goalDirection,
                    targetWeightChangeKg = activeGoal.targetWeightChangeKg,
                    timeframeWeeks = activeGoal.timeframeWeeks,
                    effectiveDate = effectiveDate,
                )
                val calculated = (calculator(input) as? GoalCalculationResult.Success)?.plan
                if (calculated != null) {
                    val usesCustom = calculated.proteinTargetG != activeGoal.proteinTargetG ||
                        calculated.carbsTargetG != activeGoal.carbsTargetG ||
                        calculated.fatTargetG != activeGoal.fatTargetG
                    val alignedPlan = if (usesCustom) {
                        calculated.copy(
                            kcalTarget = activeGoal.kcalTarget,
                            proteinTargetG = activeGoal.proteinTargetG,
                            carbsTargetG = activeGoal.carbsTargetG,
                            fatTargetG = activeGoal.fatTargetG,
                        )
                    } else {
                        calculated
                    }
                    return buildGoalFormulaSnapshot(
                        mode = GoalMode.TIMEFRAME_PLAN,
                        timeframeDirection = activeGoal.goalDirection,
                        manualDirection = activeGoal.goalDirection,
                        sex = sex,
                        activityLevel = activity,
                        timeframeCustomMacros = usesCustom,
                        manualMacroMode = ManualMacroMode.BALANCED,
                        activeInput = input,
                        activePlan = alignedPlan,
                    )
                }
            }
            GoalFormulaSnapshot(
                mode = GoalMode.TIMEFRAME_PLAN,
                direction = activeGoal.goalDirection,
                sex = sex,
                activityLevel = activity,
                manualMacroMode = ManualMacroMode.BALANCED,
                usesCustomMacros = false,
            )
        }

        GoalMode.MANUAL -> {
            val effectiveDate = runCatching { LocalDate.parse(activeGoal.effectiveDateIso) }
                .getOrElse { LocalDate.now() }
            val balancedPlan = (
                calculator(
                    GoalCalculationInput.ManualGoalInput(
                        kcalTarget = activeGoal.kcalTarget,
                        goalDirection = activeGoal.goalDirection,
                        macroPreset = MacroPreset.BALANCED_30_40_30,
                        effectiveDate = effectiveDate,
                    ),
                ) as? GoalCalculationResult.Success
                )?.plan
            val highProteinPlan = (
                calculator(
                    GoalCalculationInput.ManualGoalInput(
                        kcalTarget = activeGoal.kcalTarget,
                        goalDirection = activeGoal.goalDirection,
                        macroPreset = MacroPreset.HIGH_PROTEIN_35_35_30,
                        effectiveDate = effectiveDate,
                    ),
                ) as? GoalCalculationResult.Success
                )?.plan

            val detectedMode = when {
                balancedPlan != null && matchesMacros(balancedPlan, activeGoal) -> ManualMacroMode.BALANCED
                highProteinPlan != null && matchesMacros(highProteinPlan, activeGoal) -> ManualMacroMode.HIGH_PROTEIN
                else -> ManualMacroMode.CUSTOM
            }
            val preset = when (detectedMode) {
                ManualMacroMode.BALANCED -> MacroPreset.BALANCED_30_40_30
                ManualMacroMode.HIGH_PROTEIN -> MacroPreset.HIGH_PROTEIN_35_35_30
                ManualMacroMode.CUSTOM -> null
            }
            GoalFormulaSnapshot(
                mode = GoalMode.MANUAL,
                direction = activeGoal.goalDirection,
                sex = sex,
                activityLevel = activity,
                manualMacroMode = detectedMode,
                usesCustomMacros = detectedMode == ManualMacroMode.CUSTOM,
                liveManual = LiveManualBreakdown(
                    kcalTarget = activeGoal.kcalTarget,
                    preset = preset,
                    proteinTargetG = activeGoal.proteinTargetG,
                    carbsTargetG = activeGoal.carbsTargetG,
                    fatTargetG = activeGoal.fatTargetG,
                    customMacrosKcal = if (detectedMode == ManualMacroMode.CUSTOM) {
                        macroEnergyKcal(
                            proteinG = activeGoal.proteinTargetG,
                            carbsG = activeGoal.carbsTargetG,
                            fatG = activeGoal.fatTargetG,
                        )
                    } else {
                        null
                    },
                ),
            )
        }
    }
}

private fun matchesMacros(plan: GoalPlan, goal: ActiveGoal): Boolean =
    plan.proteinTargetG == goal.proteinTargetG &&
        plan.carbsTargetG == goal.carbsTargetG &&
        plan.fatTargetG == goal.fatTargetG

internal fun macroEnergyKcal(proteinG: Int, carbsG: Int, fatG: Int): Int =
    (proteinG * FORMULA_KCAL_PER_G_PROTEIN) +
        (carbsG * FORMULA_KCAL_PER_G_CARBS) +
        (fatG * FORMULA_KCAL_PER_G_FAT)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun GoalFormulaSection(
    snapshot: GoalFormulaSnapshot,
    modifier: Modifier = Modifier,
    showHeader: Boolean = true,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (showHeader) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.goal_formula_section_heading),
                    style = MaterialTheme.typography.titleSmallEmphasized,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp)
                        .semantics { heading() },
                )
                FormulaBadgePill(
                    text = when {
                        snapshot.mode == GoalMode.TIMEFRAME_PLAN ->
                            stringResource(R.string.goal_formula_badge_mifflin)
                        snapshot.usesCustomMacros ->
                            stringResource(R.string.goal_formula_badge_manual_custom)
                        else ->
                            stringResource(R.string.goal_formula_badge_manual_preset)
                    },
                )
            }
        }

        if (snapshot.mode == GoalMode.TIMEFRAME_PLAN) {
            TimeframeFormulaSteps(snapshot = snapshot)
        } else {
            ManualFormulaSteps(snapshot = snapshot)
        }
    }
}

@Composable
private fun FormulaBadgePill(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = modifier
            .background(MaterialTheme.colorScheme.secondaryContainer, CircleShape)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TimeframeFormulaSteps(
    snapshot: GoalFormulaSnapshot,
) {
    val live = snapshot.liveTimeframe
    val totalSegments = 5
    val macroColors = KcalioTheme.macroColors
    val maleCaseLabel = stringResource(R.string.goal_formula_case_male)
    val femaleCaseLabel = stringResource(R.string.goal_formula_case_female)

    Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
        // Step 1: BMR (Mifflin-St Jeor)
        FormulaStepCard(
            stepNumber = 1,
            title = stringResource(R.string.goal_formula_step_bmr_title),
            resultLabel = live?.let { "${formatLocalizedInteger(it.bmr.roundToInt())} kcal" },
            index = 0,
            count = totalSegments,
        ) {
            EquationPlate(
                spokenDescription = "BMR equals 10 times weight in kilograms plus 6.25 times height in centimeters minus 5 times age in years plus s, where s is plus 5 for male and minus 161 for female.",
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalAlignment = Alignment.Start,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        MathFunc("BMR")
                        MathOp(" = ")
                        MathNum("10")
                        MathVar("W")
                        MathOp(" + ")
                        MathNum("6.25")
                        MathVar("H")
                        MathOp(" − ")
                        MathNum("5")
                        MathVar("A")
                        MathOp(" + ")
                        MathVar("s")
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        MathVar("s")
                        MathOp(" = ")
                        MathPiecewiseBrace {
                            PiecewiseTwoCaseColumns(
                                firstValue = "+5",
                                firstCondition = maleCaseLabel,
                                firstHighlighted = snapshot.sex == Sex.MALE,
                                secondValue = "−161",
                                secondCondition = femaleCaseLabel,
                                secondHighlighted = snapshot.sex == Sex.FEMALE,
                            )
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = live != null,
                enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) +
                    expandVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
                    shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
            ) {
                if (live != null) {
                    val signText = if (live.sexOffset >= 0) "+ ${live.sexOffset}" else "− ${-live.sexOffset}"
                    LiveSubstitutionLine(
                        expression = "10(${formatFormulaDecimal(live.weightKg)}) + " +
                            "6.25(${formatFormulaDecimal(live.heightCm)}) − " +
                            "5(${live.ageYears}) $signText",
                        result = "${formatLocalizedInteger(live.bmr.roundToInt())} kcal",
                    )
                }
            }
        }

        // Step 2: TDEE
        FormulaStepCard(
            stepNumber = 2,
            title = stringResource(R.string.goal_formula_step_tdee_title),
            resultLabel = live?.let { "${formatLocalizedInteger(it.tdee.roundToInt())} kcal" },
            index = 1,
            count = totalSegments,
        ) {
            EquationPlate(
                spokenDescription = "TDEE equals BMR multiplied by activity factor m.",
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    MathFunc("TDEE")
                    MathOp(" = ")
                    MathFunc("BMR")
                    MathOp(" × ")
                    MathVar("m")
                }
            }

            AnimatedVisibility(
                visible = live != null,
                enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) +
                    expandVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
                    shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
            ) {
                if (live != null) {
                    LiveSubstitutionLine(
                        expression = "${formatLocalizedInteger(live.bmr.roundToInt())} × ${formatMultiplier(live.activityMultiplier)}",
                        result = "${formatLocalizedInteger(live.tdee.roundToInt())} kcal",
                    )
                }
            }
        }

        // Step 3: Daily calorie target (with stacked fraction for daily deficit/surplus)
        FormulaStepCard(
            stepNumber = 3,
            title = stringResource(R.string.goal_formula_step_target_title),
            resultLabel = live?.let { "${formatLocalizedInteger(it.kcalTarget)} kcal" },
            index = 2,
            count = totalSegments,
        ) {
            val isMaintain = snapshot.direction == GoalDirection.MAINTAIN
            val directionOperator = when (snapshot.direction) {
                GoalDirection.LOSE -> " − "
                GoalDirection.GAIN -> " + "
                GoalDirection.MAINTAIN -> ""
            }
            val spokenTarget = when (snapshot.direction) {
                GoalDirection.LOSE ->
                    "Daily adjustment delta day equals weight change times 7700 divided by timeframe weeks times 7. Daily calorie target E target equals round of TDEE minus delta day."
                GoalDirection.GAIN ->
                    "Daily adjustment delta day equals weight change times 7700 divided by timeframe weeks times 7. Daily calorie target E target equals round of TDEE plus delta day."
                GoalDirection.MAINTAIN ->
                    "Daily calorie target E target equals round of TDEE."
            }

            EquationPlate(spokenDescription = spokenTarget) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalAlignment = Alignment.Start,
                ) {
                    if (!isMaintain) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            MathSymbolSub(symbol = "Δ", subscript = "day", italicSymbol = false)
                            MathOp(" = ")
                            MathFraction(
                                numerator = {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        MathFunc("Δ", compact = true)
                                        MathVar("W", compact = true)
                                        MathOp(" × ", compact = true)
                                        MathNum("7,700", compact = true)
                                    }
                                },
                                denominator = {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        MathVar("t", compact = true)
                                        MathOp(" × ", compact = true)
                                        MathNum("7", compact = true)
                                    }
                                },
                            )
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        MathSymbolSub(symbol = "E", subscript = "target", italicSymbol = true)
                        MathOp(" = ")
                        MathFunc("round")
                        MathOp("(")
                        MathFunc("TDEE")
                        if (!isMaintain) {
                            MathOp(directionOperator)
                            MathSymbolSub(symbol = "Δ", subscript = "day", italicSymbol = false)
                        }
                        MathOp(")")
                    }
                }
            }

            AnimatedVisibility(
                visible = live != null,
                enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) +
                    expandVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
                    shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
            ) {
                if (live != null) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (!isMaintain && live.targetWeightChangeKg != null && live.timeframeWeeks != null) {
                            LiveSubstitutionLine(
                                prefix = "Δ",
                                expression = "(${formatFormulaDecimal(live.targetWeightChangeKg)} × 7,700) ÷ (${live.timeframeWeeks} × 7)",
                                result = "${formatLocalizedInteger(live.dailyDelta.roundToInt())} kcal/day",
                            )
                            val op = if (snapshot.direction == GoalDirection.LOSE) "−" else "+"
                            LiveSubstitutionLine(
                                prefix = "E",
                                expression = "round(${formatLocalizedInteger(live.tdee.roundToInt())} $op ${formatLocalizedInteger(live.dailyDelta.roundToInt())})",
                                result = "${formatLocalizedInteger(live.kcalTarget)} kcal/day",
                            )
                        } else {
                            LiveSubstitutionLine(
                                prefix = "E",
                                expression = "round(${formatLocalizedInteger(live.tdee.roundToInt())})",
                                result = "${formatLocalizedInteger(live.kcalTarget)} kcal/day",
                            )
                        }
                    }
                }
            }
        }

        // Step 4: Macro targets
        FormulaStepCard(
            stepNumber = 4,
            title = stringResource(R.string.goal_formula_step_macros_title),
            resultLabel = live?.let { "${it.proteinTargetG}·${it.carbsTargetG}·${it.fatTargetG} g" },
            index = 3,
            count = totalSegments,
        ) {
            if (snapshot.usesCustomMacros) {
                CustomMacrosFormulaContent(
                    proteinG = live?.proteinTargetG,
                    carbsG = live?.carbsTargetG,
                    fatG = live?.fatTargetG,
                    totalKcal = live?.customMacrosKcal,
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    // Protein equation
                    MacroEquationBlock(
                        dotColor = macroColors.protein.color,
                        macroName = stringResource(R.string.goal_protein_label),
                        spokenDescription = "Protein grams P equals the minimum of round of 1.8 times weight and the floor of 0.40 times target calories divided by 4.",
                        substitutionExpression = live?.let {
                            "min(${it.proteinWeightBasedG}, ${it.proteinCapG})"
                        },
                        substitutionResult = live?.let { "${it.proteinTargetG} g" },
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            MathVar("P")
                            MathOp(" = ")
                            MathFunc("min")
                            MathDelimited(kind = MathDelimiterKind.PARENTHESES) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    MathFunc("round", compact = true)
                                    MathOp("(", compact = true)
                                    MathNum("1.8", compact = true)
                                    MathVar("W", compact = true)
                                    MathOp("), ", compact = true)
                                    MathDelimited(kind = MathDelimiterKind.FLOOR) {
                                        MathFraction(
                                            numerator = {
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    MathNum("0.40", compact = true)
                                                    MathOp("·", compact = true)
                                                    MathSymbolSub(
                                                        symbol = "E",
                                                        subscript = "target",
                                                        italicSymbol = true,
                                                        compact = true,
                                                    )
                                                }
                                            },
                                            denominator = { MathNum("4", compact = true) },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Fat equation
                    MacroEquationBlock(
                        dotColor = macroColors.fat.color,
                        macroName = stringResource(R.string.goal_fat_label),
                        spokenDescription = "Fat grams F equals round of 0.27 times target calories divided by 9.",
                        substitutionExpression = live?.let {
                            "round((0.27 × ${formatLocalizedInteger(it.kcalTarget)}) ÷ 9)"
                        },
                        substitutionResult = live?.let { "${it.fatTargetG} g" },
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            MathVar("F")
                            MathOp(" = ")
                            MathFunc("round")
                            MathDelimited(kind = MathDelimiterKind.PARENTHESES) {
                                MathFraction(
                                    numerator = {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            MathNum("0.27", compact = true)
                                            MathOp("·", compact = true)
                                            MathSymbolSub(
                                                symbol = "E",
                                                subscript = "target",
                                                italicSymbol = true,
                                                compact = true,
                                            )
                                        }
                                    },
                                    denominator = { MathNum("9", compact = true) },
                                )
                            }
                        }
                    }

                    // Carbs equation
                    MacroEquationBlock(
                        dotColor = macroColors.carbs.color,
                        macroName = stringResource(R.string.goal_carbs_label),
                        spokenDescription = "Carbohydrate grams C equals the maximum of 0 and round of target calories minus 4 times protein minus 9 times fat, all divided by 4.",
                        substitutionExpression = live?.let {
                            val pKcal = it.proteinTargetG * FORMULA_KCAL_PER_G_PROTEIN
                            val fKcal = it.fatTargetG * FORMULA_KCAL_PER_G_FAT
                            "max(0, round((${formatLocalizedInteger(it.kcalTarget)} − $pKcal − $fKcal) ÷ 4))"
                        },
                        substitutionResult = live?.let { "${it.carbsTargetG} g" },
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            MathVar("C")
                            MathOp(" = ")
                            MathFunc("max")
                            MathDelimited(kind = MathDelimiterKind.PARENTHESES) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    MathNum("0", compact = true)
                                    MathOp(", ", compact = true)
                                    MathFunc("round", compact = true)
                                    MathDelimited(kind = MathDelimiterKind.PARENTHESES) {
                                        MathFraction(
                                            numerator = {
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    MathSymbolSub(
                                                        symbol = "E",
                                                        subscript = "target",
                                                        italicSymbol = true,
                                                        compact = true,
                                                    )
                                                    MathOp(" − ", compact = true)
                                                    MathNum("4", compact = true)
                                                    MathVar("P", compact = true)
                                                    MathOp(" − ", compact = true)
                                                    MathNum("9", compact = true)
                                                    MathVar("F", compact = true)
                                                }
                                            },
                                            denominator = { MathNum("4", compact = true) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Segment 5: Compact variable legend & safety guardrails
        FormulaLegendSegment(
            index = 4,
            count = totalSegments,
            prefixEntries = TimeframeStaticLegendPrefix,
            activityMultiplier = snapshot.activityLevel.multiplier,
            suffixEntries = TimeframeStaticLegendSuffix,
            footnote = stringResource(R.string.goal_formula_guardrails_note),
        )
    }
}

@Composable
private fun ManualFormulaSteps(
    snapshot: GoalFormulaSnapshot,
) {
    val live = snapshot.liveManual
    val totalSegments = 3
    val macroColors = KcalioTheme.macroColors
    val activePreset = when (snapshot.manualMacroMode) {
        ManualMacroMode.BALANCED -> MacroPreset.BALANCED_30_40_30
        ManualMacroMode.HIGH_PROTEIN -> MacroPreset.HIGH_PROTEIN_35_35_30
        ManualMacroMode.CUSTOM -> null
    }

    Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
        // Step 1: Manual calorie budget
        FormulaStepCard(
            stepNumber = 1,
            title = stringResource(R.string.goal_formula_step_manual_target_title),
            resultLabel = live?.let { "${formatLocalizedInteger(it.kcalTarget)} kcal" },
            index = 0,
            count = totalSegments,
        ) {
            EquationPlate(
                spokenDescription = "Daily calorie target E target equals your manual calorie input in kilocalories per day.",
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    MathSymbolSub(symbol = "E", subscript = "target", italicSymbol = true)
                    MathOp(" = ")
                    if (live != null) {
                        MathNum(formatLocalizedInteger(live.kcalTarget))
                        MathOp(" ")
                        MathFunc("kcal/day")
                    } else {
                        MathVar("E")
                        MathOp("  ")
                        MathFunc("(kcal/day)", compact = true)
                    }
                }
            }

            Text(
                text = stringResource(R.string.goal_formula_manual_budget_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // Step 2: Macro targets (preset fractions or custom energy identity)
        FormulaStepCard(
            stepNumber = 2,
            title = stringResource(R.string.goal_formula_step_manual_macros_title),
            resultLabel = live?.let { "${it.proteinTargetG}·${it.carbsTargetG}·${it.fatTargetG} g" },
            index = 1,
            count = totalSegments,
        ) {
            if (activePreset == null) {
                CustomMacrosFormulaContent(
                    proteinG = live?.proteinTargetG,
                    carbsG = live?.carbsTargetG,
                    fatG = live?.fatTargetG,
                    totalKcal = live?.customMacrosKcal,
                )
            } else {
                val pCoeff = formatRatioTwoDecimals(activePreset.proteinPct)
                val cCoeff = formatRatioTwoDecimals(activePreset.carbsPct)
                val fCoeff = formatRatioTwoDecimals(activePreset.fatPct)

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    MacroEquationBlock(
                        dotColor = macroColors.protein.color,
                        macroName = "${stringResource(R.string.goal_protein_label)} (${(activePreset.proteinPct * 100).roundToInt()}%)",
                        spokenDescription = "Protein grams P equals round of target calories times $pCoeff divided by 4.",
                        substitutionExpression = live?.let {
                            "round((${formatLocalizedInteger(it.kcalTarget)} × $pCoeff) ÷ 4)"
                        },
                        substitutionResult = live?.let { "${it.proteinTargetG} g" },
                    ) {
                        ManualMacroFractionRow(
                            variable = "P",
                            coefficient = pCoeff,
                            divisor = "4",
                        )
                    }

                    MacroEquationBlock(
                        dotColor = macroColors.carbs.color,
                        macroName = "${stringResource(R.string.goal_carbs_label)} (${(activePreset.carbsPct * 100).roundToInt()}%)",
                        spokenDescription = "Carbohydrate grams C equals round of target calories times $cCoeff divided by 4.",
                        substitutionExpression = live?.let {
                            "round((${formatLocalizedInteger(it.kcalTarget)} × $cCoeff) ÷ 4)"
                        },
                        substitutionResult = live?.let { "${it.carbsTargetG} g" },
                    ) {
                        ManualMacroFractionRow(
                            variable = "C",
                            coefficient = cCoeff,
                            divisor = "4",
                        )
                    }

                    MacroEquationBlock(
                        dotColor = macroColors.fat.color,
                        macroName = "${stringResource(R.string.goal_fat_label)} (${(activePreset.fatPct * 100).roundToInt()}%)",
                        spokenDescription = "Fat grams F equals round of target calories times $fCoeff divided by 9.",
                        substitutionExpression = live?.let {
                            "round((${formatLocalizedInteger(it.kcalTarget)} × $fCoeff) ÷ 9)"
                        },
                        substitutionResult = live?.let { "${it.fatTargetG} g" },
                    ) {
                        ManualMacroFractionRow(
                            variable = "F",
                            coefficient = fCoeff,
                            divisor = "9",
                        )
                    }
                }
            }
        }

        // Segment 3: Energy densities legend
        FormulaLegendSegment(
            index = 2,
            count = totalSegments,
            prefixEntries = ManualStaticLegendEntries,
            activityMultiplier = null,
            suffixEntries = null,
            footnote = stringResource(R.string.goal_formula_energy_densities_note),
        )
    }
}

@Composable
private fun ManualMacroFractionRow(
    variable: String,
    coefficient: String,
    divisor: String,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        MathVar(variable)
        MathOp(" = ")
        MathFunc("round")
        MathDelimited(kind = MathDelimiterKind.PARENTHESES) {
            MathFraction(
                numerator = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        MathSymbolSub(
                            symbol = "E",
                            subscript = "target",
                            italicSymbol = true,
                            compact = true,
                        )
                        MathOp(" × ", compact = true)
                        MathNum(coefficient, compact = true)
                    }
                },
                denominator = { MathNum(divisor, compact = true) },
            )
        }
    }
}

@Composable
private fun CustomMacrosFormulaContent(
    proteinG: Int?,
    carbsG: Int?,
    fatG: Int?,
    totalKcal: Int?,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        EquationPlate(
            spokenDescription = "Macro energy E macros equals 4 times protein grams plus 4 times carbohydrate grams plus 9 times fat grams.",
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                MathSymbolSub(symbol = "E", subscript = "macros", italicSymbol = true)
                MathOp(" = ")
                MathNum("4")
                MathVar("P")
                MathOp(" + ")
                MathNum("4")
                MathVar("C")
                MathOp(" + ")
                MathNum("9")
                MathVar("F")
            }
        }

        if (proteinG != null && carbsG != null && fatG != null && totalKcal != null) {
            LiveSubstitutionLine(
                expression = "4($proteinG) + 4($carbsG) + 9($fatG)",
                result = "${formatLocalizedInteger(totalKcal)} kcal",
            )
        } else {
            Text(
                text = stringResource(R.string.goal_formula_custom_macros_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun FormulaStepCard(
    stepNumber: Int,
    title: String,
    resultLabel: String?,
    index: Int,
    count: Int,
    content: @Composable () -> Unit,
) {
    val shape = settingsSegmentedShape(index = index, count = count)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .background(MaterialTheme.colorScheme.secondaryContainer, CircleShape)
                    .semantics { hideFromAccessibility() },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stepNumber.toString(),
                    style = DataNumeralSmallStyle,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmallEmphasized,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            if (resultLabel != null) {
                Text(
                    text = resultLabel,
                    style = DataNumeralSmallStyle,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .background(MaterialTheme.colorScheme.surfaceContainerLowest, CircleShape)
                        .padding(horizontal = 9.dp, vertical = 3.dp),
                )
            }
        }

        content()
    }
}

@Composable
private fun MacroEquationBlock(
    dotColor: Color,
    macroName: String,
    spokenDescription: String,
    substitutionExpression: String?,
    substitutionResult: String?,
    equation: @Composable () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .background(dotColor, CircleShape)
                    .semantics { hideFromAccessibility() },
            )
            Text(
                text = macroName,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        EquationPlate(
            spokenDescription = spokenDescription,
            content = equation,
        )

        if (substitutionExpression != null && substitutionResult != null) {
            LiveSubstitutionLine(
                expression = substitutionExpression,
                result = substitutionResult,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun FormulaLegendSegment(
    index: Int,
    count: Int,
    prefixEntries: Array<FormulaSymbolEntry>,
    activityMultiplier: Double?,
    suffixEntries: Array<FormulaSymbolEntry>?,
    footnote: String,
) {
    val shape = settingsSegmentedShape(index = index, count = count)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = stringResource(R.string.goal_formula_step_legend_title),
            style = MaterialTheme.typography.labelLargeEmphasized,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            for (i in prefixEntries.indices) {
                val entry = prefixEntries[i]
                FormulaLegendChip(
                    symbol = entry.symbol,
                    meaning = entry.meaning,
                    isNumeric = entry.isNumeric,
                )
            }
            if (activityMultiplier != null) {
                FormulaLegendChip(
                    symbol = "m",
                    meaning = "activity (${formatMultiplier(activityMultiplier)}×)",
                    isNumeric = false,
                )
            }
            if (suffixEntries != null) {
                for (i in suffixEntries.indices) {
                    val entry = suffixEntries[i]
                    FormulaLegendChip(
                        symbol = entry.symbol,
                        meaning = entry.meaning,
                        isNumeric = entry.isNumeric,
                    )
                }
            }
        }

        Text(
            text = footnote,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun FormulaLegendChip(
    symbol: String,
    meaning: String,
    isNumeric: Boolean,
) {
    Row(
        modifier = Modifier
            .clip(MaterialTheme.shapes.small)
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .semantics(mergeDescendants = true) {}
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Text(
            text = symbol,
            style = if (isNumeric) MathSmallNumStyle else MathSmallVarStyle,
            color = MaterialTheme.colorScheme.primary,
        )
        Text(
            text = meaning,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun EquationPlate(
    spokenDescription: String,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val scrollState = rememberScrollState()
    val plateColor = MaterialTheme.colorScheme.surfaceContainerLowest
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(EquationPlateShape)
            .background(plateColor)
            .semantics(mergeDescendants = true) {
                contentDescription = spokenDescription
            }
            .horizontalFadingEdge(
                scrollState = scrollState,
                edgeWidth = 24.dp,
                surfaceColor = plateColor,
            )
            .horizontalScroll(scrollState)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        content()
    }
}

@Composable
private fun LiveSubstitutionLine(
    expression: String,
    result: String,
    prefix: String? = null,
) {
    val lineText = buildAnnotatedString {
        if (prefix != null) {
            withStyle(
                SpanStyle(
                    fontFamily = MathVarFontFamily,
                    fontWeight = FontWeight(600),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
            ) {
                append(prefix)
            }
            append(" = ")
        } else {
            append("= ")
        }
        append(expression)
        append(" = ")
        withStyle(
            SpanStyle(
                fontWeight = FontWeight(700),
                color = MaterialTheme.colorScheme.primary,
            ),
        ) {
            append(result)
        }
    }
    Text(
        text = lineText,
        style = DataNumeralSmallStyle,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 4.dp),
    )
}

@Composable
private fun PiecewiseTwoCaseColumns(
    firstValue: String,
    firstCondition: String,
    firstHighlighted: Boolean,
    secondValue: String,
    secondCondition: String,
    secondHighlighted: Boolean,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            PiecewiseCaseValueText(value = firstValue, highlighted = firstHighlighted)
            PiecewiseCaseValueText(value = secondValue, highlighted = secondHighlighted)
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            PiecewiseCaseConditionText(condition = firstCondition, highlighted = firstHighlighted)
            PiecewiseCaseConditionText(condition = secondCondition, highlighted = secondHighlighted)
        }
    }
}

@Composable
private fun PiecewiseCaseValueText(
    value: String,
    highlighted: Boolean,
) {
    Text(
        text = "$value,",
        style = if (highlighted) MathSmallNumBoldStyle else MathSmallNumStyle,
        color = if (highlighted) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        maxLines = 1,
        softWrap = false,
    )
}

@Composable
private fun PiecewiseCaseConditionText(
    condition: String,
    highlighted: Boolean,
) {
    Text(
        text = condition,
        style = if (highlighted) {
            MaterialTheme.typography.labelMedium
        } else {
            MaterialTheme.typography.bodySmall
        },
        color = if (highlighted) {
            MaterialTheme.colorScheme.onSurface
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        maxLines = 1,
        softWrap = false,
    )
}

@Composable
private fun MathVar(
    text: String,
    compact: Boolean = false,
) {
    Text(
        text = text,
        style = if (compact) MathSmallVarStyle else MathVarStyle,
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 1,
        softWrap = false,
    )
}

@Composable
private fun MathFunc(
    text: String,
    compact: Boolean = false,
) {
    Text(
        text = text,
        style = if (compact) MathSmallFuncStyle else MathFuncStyle,
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 1,
        softWrap = false,
    )
}

@Composable
private fun MathOp(
    text: String,
    compact: Boolean = false,
) {
    Text(
        text = text,
        style = if (compact) MathSmallOpStyle else MathOpStyle,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        softWrap = false,
    )
}

@Composable
private fun MathNum(
    text: String,
    compact: Boolean = false,
) {
    Text(
        text = text,
        style = if (compact) MathSmallNumStyle else MathNumStyle,
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 1,
        softWrap = false,
    )
}

@Composable
private fun MathSymbolSub(
    symbol: String,
    subscript: String,
    italicSymbol: Boolean,
    compact: Boolean = false,
) {
    val baseStyle = when {
        italicSymbol && compact -> MathSmallVarStyle
        italicSymbol -> MathVarStyle
        compact -> MathSmallFuncStyle
        else -> MathFuncStyle
    }
    val subSize = if (compact) 9.sp else 10.sp
    val annotated: AnnotatedString = buildAnnotatedString {
        append(symbol)
        withStyle(
            SpanStyle(
                fontFamily = MathFuncFontFamily,
                fontWeight = FontWeight(500),
                fontSize = subSize,
                baselineShift = BaselineShift(-0.22f),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            ),
        ) {
            append(subscript)
        }
    }
    Text(
        text = annotated,
        style = baseStyle,
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 1,
        softWrap = false,
    )
}

/**
 * Renders a true stacked mathematical fraction using a single-pass custom [Layout] (zero
 * `IntrinsicSize` double-measure and zero wrapper `Box` nodes) with a horizontal vinculum bar
 * sized automatically to the wider of [numerator] and [denominator].
 */
@Composable
private fun MathFraction(
    numerator: @Composable () -> Unit,
    denominator: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    val barColor = MaterialTheme.colorScheme.onSurface
    Layout(
        modifier = modifier,
        content = {
            numerator()
            denominator()
            Spacer(
                modifier = Modifier
                    .background(barColor)
                    .semantics { hideFromAccessibility() },
            )
        },
    ) { measurables, constraints ->
        val padXPx = 4.dp.roundToPx()
        val padYPx = 2.dp.roundToPx()
        val barHeightPx = 1.25.dp.roundToPx().coerceAtLeast(1)
        val loose = constraints.copy(minWidth = 0, minHeight = 0)

        val numPlaceable = measurables[0].measure(loose)
        val denPlaceable = measurables[1].measure(loose)
        val totalWidth = (max(numPlaceable.width, denPlaceable.width) + padXPx * 2)
            .coerceIn(constraints.minWidth, constraints.maxWidth)
        val barPlaceable = measurables[2].measure(
            Constraints.fixed(width = totalWidth, height = barHeightPx),
        )
        val totalHeight = (padYPx * 4 + numPlaceable.height + barHeightPx + denPlaceable.height)
            .coerceIn(constraints.minHeight, constraints.maxHeight)

        layout(totalWidth, totalHeight) {
            val numX = (totalWidth - numPlaceable.width) / 2
            val denX = (totalWidth - denPlaceable.width) / 2
            val barY = padYPx * 2 + numPlaceable.height
            val denY = barY + barHeightPx + padYPx
            numPlaceable.placeRelative(numX, padYPx)
            barPlaceable.placeRelative(0, barY)
            denPlaceable.placeRelative(denX, denY)
        }
    }
}

/**
 * Wraps a tall mathematical expression (such as a stacked fraction) in height-matched vector
 * delimiters (`(...)` or `⌊...⌋`) drawn directly via `Modifier.drawWithCache` — eliminating
 * nested `IntrinsicSize` chains, decorative `Canvas` nodes, and per-frame `Path`/`Stroke`
 * allocations.
 */
@Composable
private fun MathDelimited(
    kind: MathDelimiterKind,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val delimiterColor = MaterialTheme.colorScheme.onSurfaceVariant
    val delimiterWidth = when (kind) {
        MathDelimiterKind.PARENTHESES -> 7.dp
        MathDelimiterKind.FLOOR -> 6.dp
    }

    Box(
        modifier = modifier
            .padding(horizontal = 1.dp)
            .drawWithCache {
                val strokePx = 1.35.dp.toPx()
                val padY = 2.dp.toPx()
                val dWidthPx = delimiterWidth.toPx()
                val topY = padY
                val bottomY = (size.height - padY).coerceAtLeast(topY + 4f)
                val rightStart = (size.width - dWidthPx).coerceAtLeast(0f)
                val stroke = Stroke(
                    width = strokePx,
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round,
                )

                val leftPath = Path()
                val rightPath = Path()
                when (kind) {
                    MathDelimiterKind.PARENTHESES -> {
                        val midY = (topY + bottomY) / 2f
                        leftPath.moveTo(dWidthPx * 0.85f, topY)
                        leftPath.quadraticTo(dWidthPx * 0.08f, midY, dWidthPx * 0.85f, bottomY)

                        rightPath.moveTo(rightStart + dWidthPx * 0.15f, topY)
                        rightPath.quadraticTo(
                            rightStart + dWidthPx * 0.92f,
                            midY,
                            rightStart + dWidthPx * 0.15f,
                            bottomY,
                        )
                    }

                    MathDelimiterKind.FLOOR -> {
                        val leftX = dWidthPx * 0.35f
                        leftPath.moveTo(leftX, topY)
                        leftPath.lineTo(leftX, bottomY)
                        leftPath.lineTo(dWidthPx * 0.95f, bottomY)

                        val rightX = rightStart + dWidthPx * 0.65f
                        rightPath.moveTo(rightX, topY)
                        rightPath.lineTo(rightX, bottomY)
                        rightPath.lineTo(rightStart + dWidthPx * 0.05f, bottomY)
                    }
                }

                onDrawBehind {
                    drawPath(path = leftPath, color = delimiterColor, style = stroke)
                    drawPath(path = rightPath, color = delimiterColor, style = stroke)
                }
            }
            .padding(horizontal = delimiterWidth + 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

/**
 * Draws a tall typographic left curly brace `{` spanning stacked piecewise cases directly via
 * `Modifier.drawWithCache` (zero `IntrinsicSize.Min`, zero `Canvas` node, cached `Path`).
 */
@Composable
private fun MathPiecewiseBrace(
    modifier: Modifier = Modifier,
    casesContent: @Composable () -> Unit,
) {
    val braceColor = MaterialTheme.colorScheme.onSurfaceVariant
    Box(
        modifier = modifier
            .drawWithCache {
                val strokePx = 1.35.dp.toPx()
                val w = 12.dp.toPx()
                val h = size.height
                val padY = 2.dp.toPx()
                val midY = h / 2f
                val stemX = w * 0.56f
                val tipX = w * 0.14f
                val endX = w * 0.92f
                val stroke = Stroke(
                    width = strokePx,
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round,
                )
                val path = Path().apply {
                    moveTo(endX, padY)
                    cubicTo(
                        stemX, padY,
                        stemX, padY + (midY - padY) * 0.35f,
                        stemX, midY - (midY - padY) * 0.28f,
                    )
                    cubicTo(
                        stemX, midY - (midY - padY) * 0.05f,
                        tipX + (stemX - tipX) * 0.5f, midY,
                        tipX, midY,
                    )
                    cubicTo(
                        tipX + (stemX - tipX) * 0.5f, midY,
                        stemX, midY + (h - padY - midY) * 0.05f,
                        stemX, midY + (h - padY - midY) * 0.28f,
                    )
                    cubicTo(
                        stemX, h - padY - (h - padY - midY) * 0.35f,
                        stemX, h - padY,
                        endX, h - padY,
                    )
                }
                onDrawBehind {
                    drawPath(path = path, color = braceColor, style = stroke)
                }
            }
            .padding(start = 18.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        casesContent()
    }
}

private fun formatFormulaDecimal(value: Double): String {
    return if (value % 1.0 == 0.0) {
        value.roundToInt().toString()
    } else {
        String.format(Locale.US, "%.1f", value)
    }
}

private fun formatMultiplier(multiplier: Double): String {
    return String.format(Locale.US, "%.3f", multiplier).trimEnd('0').trimEnd('.')
}

private fun formatRatioTwoDecimals(ratio: Double): String {
    return String.format(Locale.US, "%.2f", ratio)
}

@Preview(name = "Formula Timeframe Lose Light", widthDp = 412, heightDp = 1280, showBackground = true)
@Composable
private fun GoalFormulaTimeframeLightPreview() {
    val calc = CalculateGoalPlanUseCase()
    val input = GoalCalculationInput.TimeframePlanInput(
        sex = Sex.MALE,
        ageYears = 30,
        weightKg = 80.0,
        heightCm = 180.0,
        activityLevel = ActivityLevel.MODERATE,
        goalDirection = GoalDirection.LOSE,
        targetWeightChangeKg = 5.0,
        timeframeWeeks = 10,
        effectiveDate = LocalDate.of(2026, 12, 28),
    )
    val plan = (calc(input) as GoalCalculationResult.Success).plan
    val snapshot = buildGoalFormulaSnapshot(
        mode = GoalMode.TIMEFRAME_PLAN,
        timeframeDirection = GoalDirection.LOSE,
        manualDirection = GoalDirection.MAINTAIN,
        sex = Sex.MALE,
        activityLevel = ActivityLevel.MODERATE,
        timeframeCustomMacros = false,
        manualMacroMode = ManualMacroMode.BALANCED,
        activeInput = input,
        activePlan = plan,
    )
    KcalioTheme(darkTheme = false, palette = AppColorPalette.BOTANICAL_SAGE) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
            GoalFormulaSection(
                snapshot = snapshot,
                modifier = Modifier.padding(20.dp),
            )
        }
    }
}

@Preview(name = "Formula Timeframe Female Dark", widthDp = 412, heightDp = 1280, showBackground = true)
@Composable
private fun GoalFormulaTimeframeDarkPreview() {
    val calc = CalculateGoalPlanUseCase()
    val input = GoalCalculationInput.TimeframePlanInput(
        sex = Sex.FEMALE,
        ageYears = 27,
        weightKg = 62.5,
        heightCm = 165.0,
        activityLevel = ActivityLevel.LIGHT,
        goalDirection = GoalDirection.GAIN,
        targetWeightChangeKg = 3.0,
        timeframeWeeks = 12,
        effectiveDate = LocalDate.of(2026, 12, 28),
    )
    val plan = (calc(input) as GoalCalculationResult.Success).plan
    val snapshot = buildGoalFormulaSnapshot(
        mode = GoalMode.TIMEFRAME_PLAN,
        timeframeDirection = GoalDirection.GAIN,
        manualDirection = GoalDirection.MAINTAIN,
        sex = Sex.FEMALE,
        activityLevel = ActivityLevel.LIGHT,
        timeframeCustomMacros = false,
        manualMacroMode = ManualMacroMode.BALANCED,
        activeInput = input,
        activePlan = plan,
    )
    KcalioTheme(darkTheme = true, palette = AppColorPalette.BOTANICAL_SAGE) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
            GoalFormulaSection(
                snapshot = snapshot,
                modifier = Modifier.padding(20.dp),
            )
        }
    }
}

@Preview(name = "Formula Manual Preset Light", widthDp = 412, heightDp = 820, showBackground = true)
@Composable
private fun GoalFormulaManualLightPreview() {
    val calc = CalculateGoalPlanUseCase()
    val input = GoalCalculationInput.ManualGoalInput(
        kcalTarget = 2000,
        goalDirection = GoalDirection.MAINTAIN,
        macroPreset = MacroPreset.HIGH_PROTEIN_35_35_30,
        effectiveDate = LocalDate.of(2026, 12, 28),
    )
    val plan = (calc(input) as GoalCalculationResult.Success).plan
    val snapshot = buildGoalFormulaSnapshot(
        mode = GoalMode.MANUAL,
        timeframeDirection = GoalDirection.LOSE,
        manualDirection = GoalDirection.MAINTAIN,
        sex = Sex.MALE,
        activityLevel = ActivityLevel.MODERATE,
        timeframeCustomMacros = false,
        manualMacroMode = ManualMacroMode.HIGH_PROTEIN,
        activeInput = input,
        activePlan = plan,
    )
    KcalioTheme(darkTheme = false, palette = AppColorPalette.TERRACOTTA_HARVEST) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
            GoalFormulaSection(
                snapshot = snapshot,
                modifier = Modifier.padding(20.dp),
            )
        }
    }
}

@Preview(name = "Formula Narrow 360dp Large Font", widthDp = 360, heightDp = 1600, fontScale = 1.3f, showBackground = true)
@Composable
private fun GoalFormulaNarrowLargeFontPreview() {
    val calc = CalculateGoalPlanUseCase()
    val input = GoalCalculationInput.TimeframePlanInput(
        sex = Sex.MALE,
        ageYears = 30,
        weightKg = 80.0,
        heightCm = 180.0,
        activityLevel = ActivityLevel.MODERATE,
        goalDirection = GoalDirection.LOSE,
        targetWeightChangeKg = 5.0,
        timeframeWeeks = 10,
        effectiveDate = LocalDate.of(2026, 12, 28),
    )
    val plan = (calc(input) as GoalCalculationResult.Success).plan
    val snapshot = buildGoalFormulaSnapshot(
        mode = GoalMode.TIMEFRAME_PLAN,
        timeframeDirection = GoalDirection.LOSE,
        manualDirection = GoalDirection.MAINTAIN,
        sex = Sex.MALE,
        activityLevel = ActivityLevel.MODERATE,
        timeframeCustomMacros = false,
        manualMacroMode = ManualMacroMode.BALANCED,
        activeInput = input,
        activePlan = plan,
    )
    KcalioTheme(darkTheme = false, palette = AppColorPalette.BOTANICAL_SAGE) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
            GoalFormulaSection(
                snapshot = snapshot,
                modifier = Modifier.padding(16.dp),
            )
        }
    }
}
