package com.kcalio.app.ui.diary

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.kcalio.app.R
import com.kcalio.app.domain.model.WeightLogEntry
import com.kcalio.app.domain.model.WeightRollingAverage
import com.kcalio.app.ui.components.formatLocalizedDate
import com.kcalio.app.ui.theme.DataNumeralMediumStyle
import com.kcalio.app.ui.theme.DataNumeralSmallStyle
import com.kcalio.app.ui.theme.DataNumeralTitleStyle
import com.kcalio.app.ui.theme.KcalioTheme
import java.time.LocalDate
import java.util.Locale

private val WEIGHT_NUDGE_DELTAS = doubleArrayOf(-0.5, -0.1, 0.1, 0.5)

@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
)
@Composable
fun WeightLogSheet(
    selectedDate: LocalDate,
    selectedDateWeight: WeightLogEntry?,
    latestWeightAsOfDate: WeightLogEntry?,
    sevenDayWeightAverage: WeightRollingAverage?,
    onDismiss: () -> Unit,
    onSave: (weightKg: Double) -> Unit,
    onDelete: () -> Unit,
    onOpenWeightTrends: (() -> Unit)? = null,
) {
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        WeightLogContent(
            selectedDate = selectedDate,
            selectedDateWeight = selectedDateWeight,
            latestWeightAsOfDate = latestWeightAsOfDate,
            sevenDayWeightAverage = sevenDayWeightAverage,
            onDismiss = onDismiss,
            onSave = onSave,
            onDelete = onDelete,
            onOpenWeightTrends = onOpenWeightTrends,
        )
    }
}

@OptIn(
    ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalLayoutApi::class,
)
@Composable
internal fun WeightLogContent(
    selectedDate: LocalDate,
    selectedDateWeight: WeightLogEntry?,
    latestWeightAsOfDate: WeightLogEntry?,
    sevenDayWeightAverage: WeightRollingAverage?,
    onDismiss: () -> Unit,
    onSave: (weightKg: Double) -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenWeightTrends: (() -> Unit)? = null,
) {
    key(selectedDate.toString(), selectedDateWeight?.weightKg) {
        val weightState = rememberTextFieldState(
            initialText = selectedDateWeight?.weightKg?.let(::formatWeightNumber).orEmpty(),
        )
        var validationError by rememberSaveable { mutableStateOf<String?>(null) }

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
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = if (selectedDateWeight == null) {
                                stringResource(R.string.weight_log_action)
                            } else {
                                stringResource(R.string.weight_edit_action)
                            },
                            style = MaterialTheme.typography.headlineSmall,
                            modifier = Modifier.semantics { heading() },
                        )
                        val locale = LocalLocale.current.platformLocale
                        val formattedDate = remember(selectedDate, locale) {
                            formatLocalizedDate(selectedDate, "EEE, MMM d", locale)
                        }
                        Text(
                            text = formattedDate,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    if (selectedDateWeight != null) {
                        TextButton(
                            onClick = onDelete,
                            shapes = ButtonDefaults.shapes(),
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_delete),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = stringResource(R.string.weight_remove_entry),
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }

                // 7-day rolling average summary
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = "7-day rolling average",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            val count = sevenDayWeightAverage?.sampleCount ?: 0
                            Text(
                                text = "$count/7 days logged",
                                style = DataNumeralSmallStyle,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        val avgKg = sevenDayWeightAverage?.averageKg
                        Text(
                            text = if (avgKg != null) {
                                "${formatWeightNumber(avgKg)} kg"
                            } else {
                                "—"
                            },
                            style = DataNumeralTitleStyle,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }

                if (onOpenWeightTrends != null) {
                    val trendsButtonHeight = ButtonDefaults.ExtraSmallContainerHeight
                    FilledTonalButton(
                        onClick = onOpenWeightTrends,
                        shapes = ButtonDefaults.shapesFor(trendsButtonHeight),
                        contentPadding = ButtonDefaults.contentPaddingFor(trendsButtonHeight),
                        modifier = Modifier.defaultMinSize(minHeight = trendsButtonHeight),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_nav_stats),
                            contentDescription = null,
                            modifier = Modifier.size(ButtonDefaults.iconSizeFor(trendsButtonHeight)),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.weight_trends_action),
                            style = ButtonDefaults.textStyleFor(trendsButtonHeight),
                        )
                    }
                }

                val placeholderWeight = latestWeightAsOfDate?.weightKg
                TextField(
                    state = weightState,
                    label = { Text("Weight (kg)") },
                    placeholder = {
                        Text(
                            text = if (placeholderWeight != null) {
                                "Latest: ${formatWeightNumber(placeholderWeight)} kg"
                            } else {
                                "e.g., 72.4"
                            },
                        )
                    },
                    lineLimits = TextFieldLineLimits.SingleLine,
                    shape = TextFieldDefaults.roundedShape,
                    colors = TextFieldDefaults.tonalColors(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Decimal,
                        imeAction = ImeAction.Done,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )

                val nudgeHeight = ButtonDefaults.ExtraSmallContainerHeight
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    for (i in WEIGHT_NUDGE_DELTAS.indices) {
                        val delta = WEIGHT_NUDGE_DELTAS[i]
                        val signPrefix = if (delta > 0) "+" else ""
                        OutlinedButton(
                            onClick = {
                                val seed = parsePositiveDecimal(weightState.text.toString())
                                    ?: latestWeightAsOfDate?.weightKg
                                    ?: 70.0
                                val updated = (seed + delta).coerceIn(1.0, 700.0)
                                weightState.setTextAndPlaceCursorAtEnd(formatWeightNumber(updated))
                                validationError = null
                            },
                            shape = ButtonDefaults.squareShape,
                            contentPadding = ButtonDefaults.contentPaddingFor(nudgeHeight),
                        ) {
                            Text(
                                text = "$signPrefix${formatWeightNumber(delta)} kg",
                                style = DataNumeralMediumStyle,
                            )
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
                            text = "Cancel",
                            style = ButtonDefaults.textStyleFor(buttonHeight),
                        )
                    }
                    Button(
                        onClick = {
                            val parsed = parseWeightKg(weightState.text.toString())
                            if (parsed == null) {
                                validationError = "Enter a valid weight between 1.0 and 700.0 kg."
                            } else {
                                validationError = null
                                onSave(parsed)
                            }
                        },
                        shapes = ButtonDefaults.shapesFor(buttonHeight),
                        contentPadding = ButtonDefaults.contentPaddingFor(buttonHeight),
                        modifier = Modifier
                            .weight(1f)
                            .height(buttonHeight),
                    ) {
                        Text(
                            text = stringResource(R.string.weight_save_button),
                            style = ButtonDefaults.textStyleFor(buttonHeight),
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}

internal fun parseWeightKg(raw: String): Double? {
    val parsed = raw.trim().replace(',', '.').toDoubleOrNull() ?: return null
    return parsed.takeIf { it.isFinite() && it in 1.0..700.0 }
}

internal fun formatWeightNumber(value: Double): String {
    return String.format(Locale.US, "%.1f", value)
}

@Preview(name = "Weight Log Light", widthDp = 412, showBackground = true)
@Composable
private fun WeightLogContentLightPreview() {
    KcalioTheme(darkTheme = false, dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
            WeightLogContent(
                selectedDate = LocalDate.of(2026, 12, 28),
                selectedDateWeight = WeightLogEntry(
                    dateIso = "2026-12-28",
                    weightKg = 74.2,
                ),
                latestWeightAsOfDate = WeightLogEntry(
                    dateIso = "2026-12-28",
                    weightKg = 74.2,
                ),
                sevenDayWeightAverage = WeightRollingAverage(
                    windowStartIso = "2026-12-22",
                    windowEndIso = "2026-12-28",
                    averageKg = 74.5,
                    sampleCount = 5,
                    entries = emptyList(),
                ),
                onDismiss = {},
                onSave = {},
                onDelete = {},
                onOpenWeightTrends = {},
            )
        }
    }
}

@Preview(name = "Weight Log Empty Dark", widthDp = 412, showBackground = true)
@Composable
private fun WeightLogContentDarkPreview() {
    KcalioTheme(darkTheme = true, dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
            WeightLogContent(
                selectedDate = LocalDate.of(2026, 12, 28),
                selectedDateWeight = null,
                latestWeightAsOfDate = WeightLogEntry(
                    dateIso = "2026-12-26",
                    weightKg = 74.6,
                ),
                sevenDayWeightAverage = WeightRollingAverage(
                    windowStartIso = "2026-12-22",
                    windowEndIso = "2026-12-28",
                    averageKg = 74.8,
                    sampleCount = 3,
                    entries = emptyList(),
                ),
                onDismiss = {},
                onSave = {},
                onDelete = {},
                onOpenWeightTrends = {},
            )
        }
    }
}
