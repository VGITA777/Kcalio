package com.kcalio.app.ui.statistics.charts

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import com.kcalio.app.R
import com.kcalio.app.domain.model.MealSlot
import com.kcalio.app.domain.model.MealSlotBreakdownItem
import com.kcalio.app.ui.components.formatLocalizedInteger
import com.kcalio.app.ui.theme.DataNumeralMediumStyle
import com.kcalio.app.ui.theme.DataNumeralSmallStyle
import kotlin.math.roundToInt

private val MealCardShape = RoundedCornerShape(24.dp)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MealDistributionChart(
    mealBreakdown: List<MealSlotBreakdownItem>,
    palette: ChartPalette,
    modifier: Modifier = Modifier,
    breakfastShape: Shape = MaterialShapes.Sunny.toShape(),
    lunchShape: Shape = MaterialShapes.Clover4Leaf.toShape(),
    dinnerShape: Shape = MaterialShapes.Arch.toShape(),
    snacksShape: Shape = MaterialShapes.Cookie7Sided.toShape(),
    breakfastPainter: Painter = painterResource(R.drawable.ic_bakery_dining),
    lunchPainter: Painter = painterResource(R.drawable.ic_lunch_dining),
    dinnerPainter: Painter = painterResource(R.drawable.ic_dinner_dining),
    snacksPainter: Painter = painterResource(R.drawable.ic_nutrition),
    titleStyle: TextStyle = MaterialTheme.typography.titleMediumEmphasized.copy(color = palette.onSurface),
    subtitleStyle: TextStyle = MaterialTheme.typography.bodySmall.copy(color = palette.onSurfaceVariant),
    bodyTextStyle: TextStyle = MaterialTheme.typography.bodyMedium.copy(color = palette.onSurface),
    mediumNumeralStyle: TextStyle = DataNumeralMediumStyle.copy(color = palette.onSurface),
    smallVariantStyle: TextStyle = DataNumeralSmallStyle.copy(color = palette.onSurfaceVariant),
) {
    val revealController = rememberChartRevealController()
    val revealProvider = remember(revealController) { { revealController.value } }

    val itemsBySlot = remember(mealBreakdown) {
        val map = HashMap<MealSlot, MealSlotBreakdownItem>(MealSlot.entries.size)
        for (i in mealBreakdown.indices) {
            val item = mealBreakdown[i]
            map[item.mealSlot] = item
        }
        map
    }

    val breakfastShare = itemsBySlot[MealSlot.BREAKFAST]?.shareFraction?.coerceAtLeast(0f) ?: 0f
    val lunchShare = itemsBySlot[MealSlot.LUNCH]?.shareFraction?.coerceAtLeast(0f) ?: 0f
    val dinnerShare = itemsBySlot[MealSlot.DINNER]?.shareFraction?.coerceAtLeast(0f) ?: 0f
    val snacksShare = itemsBySlot[MealSlot.SNACKS]?.shareFraction?.coerceAtLeast(0f) ?: 0f
    val totalShare = breakfastShare + lunchShare + dinnerShare + snacksShare

    Column(
        modifier = modifier
            .fillMaxWidth()
            .onChartVisibilityReveal(revealController)
            .clip(MealCardShape)
            .background(palette.surfaceContainerLow)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = stringResource(R.string.stats_meal_dist_title),
                style = titleStyle,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                text = stringResource(R.string.stats_meal_dist_subtitle),
                style = subtitleStyle,
            )
        }

        // 4-segment proportional bar
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(14.dp)
                .graphicsLayer()
                .drawWithCache {
                    val gapPx = 3.dp.toPx()
                    val corner = CornerRadius(size.height * 0.5f, size.height * 0.5f)
                    val trackColor = palette.surfaceContainerHighest
                    val bColor = palette.tertiary
                    val lColor = palette.primary
                    val dColor = palette.secondary
                    val sColor = palette.onSurfaceVariant

                    onDrawBehind {
                        drawRoundRect(
                            color = trackColor,
                            topLeft = Offset.Zero,
                            size = size,
                            cornerRadius = corner,
                        )
                        if (totalShare <= 0f) return@onDrawBehind

                        val reveal = revealProvider().coerceIn(0f, 1f)
                        var activeCount = 0
                        if (breakfastShare > 0f) activeCount++
                        if (lunchShare > 0f) activeCount++
                        if (dinnerShare > 0f) activeCount++
                        if (snacksShare > 0f) activeCount++

                        val totalGap = gapPx * (activeCount - 1).coerceAtLeast(0)
                        val usableWidth = ((size.width - totalGap) * reveal).coerceAtLeast(0f)
                        var currentX = 0f

                        if (breakfastShare > 0f) {
                            val w = usableWidth * (breakfastShare / totalShare)
                            if (w > 0.5f) {
                                drawRoundRect(
                                    color = bColor,
                                    topLeft = Offset(currentX, 0f),
                                    size = Size(w, size.height),
                                    cornerRadius = corner,
                                )
                            }
                            currentX += w + gapPx
                        }
                        if (lunchShare > 0f) {
                            val w = usableWidth * (lunchShare / totalShare)
                            if (w > 0.5f) {
                                drawRoundRect(
                                    color = lColor,
                                    topLeft = Offset(currentX, 0f),
                                    size = Size(w, size.height),
                                    cornerRadius = corner,
                                )
                            }
                            currentX += w + gapPx
                        }
                        if (dinnerShare > 0f) {
                            val w = usableWidth * (dinnerShare / totalShare)
                            if (w > 0.5f) {
                                drawRoundRect(
                                    color = dColor,
                                    topLeft = Offset(currentX, 0f),
                                    size = Size(w, size.height),
                                    cornerRadius = corner,
                                )
                            }
                            currentX += w + gapPx
                        }
                        if (snacksShare > 0f) {
                            val w = usableWidth * (snacksShare / totalShare)
                            if (w > 0.5f) {
                                drawRoundRect(
                                    color = sColor,
                                    topLeft = Offset(currentX, 0f),
                                    size = Size(w, size.height),
                                    cornerRadius = corner,
                                )
                            }
                        }
                    }
                }
                .semantics { hideFromAccessibility() },
        )

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val slots = MealSlot.entries
            for (i in slots.indices) {
                val slot = slots[i]
                val item = itemsBySlot[slot] ?: MealSlotBreakdownItem(
                    mealSlot = slot,
                    totalKcal = 0.0,
                    avgKcalPerLoggedDay = 0.0,
                    shareFraction = 0f,
                    entryCount = 0,
                )
                val iconPainter: Painter
                val badgeShape: Shape
                val containerColor: Color
                val contentColor: Color
                when (slot) {
                    MealSlot.BREAKFAST -> {
                        iconPainter = breakfastPainter
                        badgeShape = breakfastShape
                        containerColor = palette.tertiaryContainer
                        contentColor = palette.onTertiaryContainer
                    }
                    MealSlot.LUNCH -> {
                        iconPainter = lunchPainter
                        badgeShape = lunchShape
                        containerColor = palette.primaryContainer
                        contentColor = palette.onPrimaryContainer
                    }
                    MealSlot.DINNER -> {
                        iconPainter = dinnerPainter
                        badgeShape = dinnerShape
                        containerColor = palette.secondaryContainer
                        contentColor = palette.onSecondaryContainer
                    }
                    MealSlot.SNACKS -> {
                        iconPainter = snacksPainter
                        badgeShape = snacksShape
                        containerColor = palette.surfaceContainerHighest
                        contentColor = palette.onSurface
                    }
                }

                MealBreakdownRow(
                    item = item,
                    iconPainter = iconPainter,
                    badgeShape = badgeShape,
                    badgeContainerColor = containerColor,
                    badgeContentColor = contentColor,
                    bodyTextStyle = bodyTextStyle,
                    mediumNumeralStyle = mediumNumeralStyle,
                    smallVariantStyle = smallVariantStyle,
                )
            }
        }
    }
}

@Composable
private fun MealBreakdownRow(
    item: MealSlotBreakdownItem,
    iconPainter: Painter,
    badgeShape: Shape,
    badgeContainerColor: Color,
    badgeContentColor: Color,
    bodyTextStyle: TextStyle,
    mediumNumeralStyle: TextStyle,
    smallVariantStyle: TextStyle,
) {
    val pct = (item.shareFraction.coerceIn(0f, 1f) * 100f).roundToInt()
    val avgKcal = item.avgKcalPerLoggedDay.roundToInt().coerceAtLeast(0)
    val entryLabel = if (item.entryCount == 1) {
        stringResource(R.string.stats_meal_entries_singular)
    } else {
        stringResource(R.string.stats_meal_entries_plural, item.entryCount)
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .background(badgeContainerColor, badgeShape)
                .semantics { hideFromAccessibility() },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = iconPainter,
                contentDescription = null,
                tint = badgeContentColor,
                modifier = Modifier.size(18.dp),
            )
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            BasicText(
                text = item.mealSlot.displayName,
                style = bodyTextStyle,
                maxLines = 1,
            )
            BasicText(
                text = entryLabel,
                style = smallVariantStyle,
                maxLines = 1,
            )
        }

        Column(horizontalAlignment = Alignment.End) {
            BasicText(
                text = stringResource(R.string.stats_macro_share_pct, pct),
                style = mediumNumeralStyle,
                maxLines = 1,
            )
            BasicText(
                text = stringResource(
                    R.string.stats_meal_avg_kcal,
                    formatLocalizedInteger(avgKcal),
                ),
                style = smallVariantStyle,
                maxLines = 1,
            )
        }
    }
}
