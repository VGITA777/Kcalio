package com.kcalio.app.ui.diary

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle as ComposeTextStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.kcalio.app.R
import com.kcalio.app.domain.model.LoggedDaySummary
import com.kcalio.app.ui.components.formatLocalizedInteger
import com.kcalio.app.ui.theme.DataNumeralMediumStyle
import com.kcalio.app.ui.theme.DataNumeralSmallStyle
import com.kcalio.app.ui.theme.DataNumeralTitleStyle
import com.kcalio.app.ui.theme.KcalioTheme
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.WeekFields
import java.util.Locale
import kotlin.math.roundToInt

private val ShortMonthDayFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MMM d", Locale.getDefault())

private val HistoryRowDateFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("EEE, MMM d", Locale.getDefault())

private val HistoryRowDateWithYearFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("EEE, MMM d, yyyy", Locale.getDefault())

private val MonthYearFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MMMM yyyy", Locale.getDefault())

private val ShortMonthFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MMM", Locale.getDefault())

private val ShortMonthYearFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MMM yyyy", Locale.getDefault())

private val AccessibleDateFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy", Locale.getDefault())

private val HistoryRowSingleShape = RoundedCornerShape(16.dp)
private val HistoryRowFirstShape = RoundedCornerShape(
    topStart = 16.dp,
    topEnd = 16.dp,
    bottomStart = 4.dp,
    bottomEnd = 4.dp,
)
private val HistoryRowMiddleShape = RoundedCornerShape(4.dp)
private val HistoryRowLastShape = RoundedCornerShape(
    topStart = 4.dp,
    topEnd = 4.dp,
    bottomStart = 16.dp,
    bottomEnd = 16.dp,
)

@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
)
@Composable
fun DiaryWeekStrip(
    selectedDate: LocalDate,
    todayDate: LocalDate,
    loggedDaySummaries: Map<String, LoggedDaySummary>,
    onSelectDate: (LocalDate) -> Unit,
    onOpenHistory: () -> Unit = {},
    prevWeekPainter: Painter? = null,
    nextWeekPainter: Painter? = null,
    modifier: Modifier = Modifier,
) {
    val locale = Locale.getDefault()
    val firstDayOfWeek = remember(locale) { WeekFields.of(locale).firstDayOfWeek }
    val weekDates = remember(selectedDate, firstDayOfWeek) {
        weekDatesFor(selectedDate, firstDayOfWeek)
    }
    val weekStart = weekDates.first()
    val prevWeekLabel = stringResource(R.string.previous_week)
    val nextWeekLabel = stringResource(R.string.next_week)
    val resolvedPrevWeekPainter = prevWeekPainter ?: painterResource(R.drawable.ic_chevron_left)
    val resolvedNextWeekPainter = nextWeekPainter ?: painterResource(R.drawable.ic_chevron_right)
    val currentSelectedDate by rememberUpdatedState(selectedDate)
    val currentOnSelectDate by rememberUpdatedState(onSelectDate)

    // Avoid allocating AnimatedContent/Transition on initial mount (every Back return to Diary).
    // Once the user steps or swipes to another week, upgrade to AnimatedContent for smooth slide transitions.
    // Plain latch avoids MutableState snapshot overhead and Read->Write in Composition.
    val initialWeekStart = remember { weekStart }
    val weekTransitionLatch = remember { WeekTransitionLatch() }
    if (weekStart != initialWeekStart) {
        weekTransitionLatch.hasChanged = true
    }

    val colorScheme = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val weekCellResources = remember(
        colorScheme.primary,
        colorScheme.onPrimary,
        colorScheme.surfaceContainerLow,
        colorScheme.onSurface,
        colorScheme.onSurfaceVariant,
        colorScheme.tertiary,
        typography.labelSmall,
    ) {
        WeekDayCellResources(
            primaryColor = colorScheme.primary,
            todayContainerColor = colorScheme.surfaceContainerLow,
            selectedIndicatorColor = colorScheme.onPrimary,
            unselectedIndicatorColor = colorScheme.tertiary,
            weekdaySelectedStyle = typography.labelSmall.copy(color = colorScheme.onPrimary),
            weekdayDefaultStyle = typography.labelSmall.copy(color = colorScheme.onSurfaceVariant),
            daySelectedStyle = DataNumeralTitleStyle.copy(color = colorScheme.onPrimary),
            dayTodayStyle = DataNumeralTitleStyle.copy(color = colorScheme.primary),
            dayLoggedStyle = DataNumeralMediumStyle.copy(color = colorScheme.onSurface),
            dayDefaultStyle = DataNumeralMediumStyle.copy(color = colorScheme.onSurfaceVariant),
        )
    }

    val spatialSpec = MaterialTheme.motionScheme.fastSpatialSpec<IntOffset>()
    val effectsSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()

    // Streamlined single-row 7-day rhythm with edge week steppers + horizontal swipe.
    // pointerInput(Unit) + rememberUpdatedState avoids tearing down & relaunching coroutines on day taps.
    Row(
        modifier = modifier
            .fillMaxWidth()
            .pointerInput(Unit) {
                var dragTotal = 0f
                detectHorizontalDragGestures(
                    onDragStart = { dragTotal = 0f },
                    onHorizontalDrag = { _, dragAmount -> dragTotal += dragAmount },
                    onDragEnd = {
                        if (dragTotal > 64f) {
                            currentOnSelectDate(currentSelectedDate.minusWeeks(1))
                        } else if (dragTotal < -64f) {
                            currentOnSelectDate(currentSelectedDate.plusWeeks(1))
                        }
                    },
                )
            }
            .semantics {
                customActions = listOf(
                    CustomAccessibilityAction(prevWeekLabel) {
                        currentOnSelectDate(currentSelectedDate.minusWeeks(1))
                        true
                    },
                    CustomAccessibilityAction(nextWeekLabel) {
                        currentOnSelectDate(currentSelectedDate.plusWeeks(1))
                        true
                    },
                )
            },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Box(
            modifier = Modifier
                .size(width = 28.dp, height = 48.dp)
                .clip(CircleShape)
                .clickable(
                    role = Role.Button,
                    onClickLabel = prevWeekLabel,
                    onClick = { onSelectDate(selectedDate.minusWeeks(1)) },
                )
                .semantics { contentDescription = prevWeekLabel },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = resolvedPrevWeekPainter,
                contentDescription = null,
                tint = colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }

        if (!weekTransitionLatch.hasChanged) {
            WeekDayStripRow(
                days = weekDates,
                selectedDate = selectedDate,
                todayDate = todayDate,
                loggedDaySummaries = loggedDaySummaries,
                locale = locale,
                resources = weekCellResources,
                onSelectDate = onSelectDate,
                modifier = Modifier.weight(1f),
            )
        } else {
            AnimatedContent(
                targetState = weekStart,
                transitionSpec = {
                    val direction = if (targetState.isAfter(initialState)) 1 else -1
                    (fadeIn(effectsSpec) + slideInHorizontally(spatialSpec) { it / 4 * direction })
                        .togetherWith(
                            fadeOut(effectsSpec) + slideOutHorizontally(spatialSpec) { -it / 4 * direction },
                        )
                },
                label = "diary_week_strip",
                modifier = Modifier.weight(1f),
            ) { currentWeekStart ->
                val days = remember(currentWeekStart) {
                    (0L..6L).map { currentWeekStart.plusDays(it) }
                }
                WeekDayStripRow(
                    days = days,
                    selectedDate = selectedDate,
                    todayDate = todayDate,
                    loggedDaySummaries = loggedDaySummaries,
                    locale = locale,
                    resources = weekCellResources,
                    onSelectDate = onSelectDate,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        Box(
            modifier = Modifier
                .size(width = 28.dp, height = 48.dp)
                .clip(CircleShape)
                .clickable(
                    role = Role.Button,
                    onClickLabel = nextWeekLabel,
                    onClick = { onSelectDate(selectedDate.plusWeeks(1)) },
                )
                .semantics { contentDescription = nextWeekLabel },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = resolvedNextWeekPainter,
                contentDescription = null,
                tint = colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun WeekDayStripRow(
    days: List<LocalDate>,
    selectedDate: LocalDate,
    todayDate: LocalDate,
    loggedDaySummaries: Map<String, LoggedDaySummary>,
    locale: Locale,
    resources: WeekDayCellResources,
    onSelectDate: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        days.forEach { day ->
            val dayIso = day.toString()
            val logSummary = loggedDaySummaries[dayIso]
            val isSelected = day == selectedDate
            val isToday = day == todayDate
            WeekDayCell(
                date = day,
                isSelected = isSelected,
                isToday = isToday,
                logSummary = logSummary,
                locale = locale,
                resources = resources,
                onClick = { onSelectDate(day) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

private class WeekTransitionLatch(var hasChanged: Boolean = false)

private class RecentHistoryDayItem(
    val date: LocalDate,
    val formattedDate: String,
    val itemCountText: String,
    val kcalLabel: String,
)

private val WeekDayCellShape = RoundedCornerShape(20.dp)
private val CalendarMonthCellShape = RoundedCornerShape(14.dp)
private const val INITIAL_RECENT_DAYS_COUNT = 5

private class WeekDayCellResources(
    val primaryColor: Color,
    val todayContainerColor: Color,
    val selectedIndicatorColor: Color,
    val unselectedIndicatorColor: Color,
    val weekdaySelectedStyle: ComposeTextStyle,
    val weekdayDefaultStyle: ComposeTextStyle,
    val daySelectedStyle: ComposeTextStyle,
    val dayTodayStyle: ComposeTextStyle,
    val dayLoggedStyle: ComposeTextStyle,
    val dayDefaultStyle: ComposeTextStyle,
)

@Composable
private fun WeekDayCell(
    date: LocalDate,
    isSelected: Boolean,
    isToday: Boolean,
    logSummary: LoggedDaySummary?,
    locale: Locale,
    resources: WeekDayCellResources,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val hasLogs = logSummary != null && logSummary.entryCount > 0
    val containerColor = when {
        isSelected -> resources.primaryColor
        isToday -> resources.todayContainerColor
        else -> Color.Transparent
    }
    val dayNumberStyle = when {
        isSelected -> resources.daySelectedStyle
        isToday -> resources.dayTodayStyle
        hasLogs -> resources.dayLoggedStyle
        else -> resources.dayDefaultStyle
    }
    val weekdayStyle = if (isSelected) {
        resources.weekdaySelectedStyle
    } else {
        resources.weekdayDefaultStyle
    }
    val indicatorColor = if (isSelected) {
        resources.selectedIndicatorColor
    } else {
        resources.unselectedIndicatorColor
    }

    val weekdayInitial = date.dayOfWeek.getDisplayName(TextStyle.NARROW, locale)

    // Lightweight Column + BasicText + hoisted styles avoids 14 Material3 Text CompositionLocal
    // reads and 7 eager DateTimeFormatter.format() calls on every Back return to Diary.
    Column(
        modifier = modifier
            .heightIn(min = 58.dp)
            .clip(WeekDayCellShape)
            .then(
                if (containerColor != Color.Transparent) {
                    Modifier.background(containerColor)
                } else {
                    Modifier
                },
            )
            .then(
                if (isToday && !isSelected) {
                    Modifier.border(1.5.dp, resources.primaryColor, WeekDayCellShape)
                } else {
                    Modifier
                },
            )
            .clickable(role = Role.Tab, onClick = onClick)
            .semantics {
                selected = isSelected
                contentDescription = buildString {
                    append(date.format(AccessibleDateFormatter))
                    if (isToday) append(", Today")
                    if (logSummary != null && logSummary.entryCount > 0) {
                        append(", ${logSummary.totalKcal.roundToInt()} kcal logged")
                    }
                }
            }
            .padding(vertical = 7.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
    ) {
        BasicText(
            text = weekdayInitial,
            style = weekdayStyle,
            maxLines = 1,
        )
        BasicText(
            text = date.dayOfMonth.toString(),
            style = dayNumberStyle,
            maxLines = 1,
        )
        if (hasLogs) {
            Box(
                modifier = Modifier
                    .size(width = 14.dp, height = 4.dp)
                    .background(indicatorColor, CircleShape)
                    .semantics { hideFromAccessibility() },
            )
        } else {
            Spacer(modifier = Modifier.size(width = 14.dp, height = 4.dp))
        }
    }
}

@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
)
@Composable
fun DiaryDateHistorySheet(
    selectedDate: LocalDate,
    todayDate: LocalDate,
    loggedDaySummaries: Map<String, LoggedDaySummary>,
    onSelectDate: (LocalDate) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        DiaryDateHistoryContent(
            selectedDate = selectedDate,
            todayDate = todayDate,
            loggedDaySummaries = loggedDaySummaries,
            onSelectDate = { date ->
                onSelectDate(date)
                onDismiss()
            },
        )
    }
}

@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
)
@Composable
internal fun DiaryDateHistoryContent(
    selectedDate: LocalDate,
    todayDate: LocalDate,
    loggedDaySummaries: Map<String, LoggedDaySummary>,
    onSelectDate: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
) {
    val locale = Locale.getDefault()
    val firstDayOfWeek = remember(locale) { WeekFields.of(locale).firstDayOfWeek }
    var displayedMonthIso by rememberSaveable(selectedDate.toString()) {
        mutableStateOf(YearMonth.from(selectedDate).toString())
    }
    val displayedMonth = remember(displayedMonthIso) { YearMonth.parse(displayedMonthIso) }
    val weekdayHeaders = remember(firstDayOfWeek, locale) {
        (0..6).map { offset ->
            firstDayOfWeek.plus(offset.toLong()).getDisplayName(TextStyle.NARROW, locale)
        }
    }
    val loggedCountInMonth = remember(displayedMonth, loggedDaySummaries) {
        val monthPrefix = "$displayedMonth-"
        loggedDaySummaries.entries.count { (iso, summary) ->
            iso.startsWith(monthPrefix) && summary.entryCount > 0
        }
    }
    var showAllRecentDays by rememberSaveable { mutableStateOf(false) }
    val recentLoggedDays = remember(loggedDaySummaries) {
        loggedDaySummaries.values
            .filter { it.entryCount > 0 }
            .sortedByDescending { it.dateIso }
            .take(14)
    }
    val visibleRecentDays = remember(recentLoggedDays, showAllRecentDays, todayDate) {
        val slice = if (showAllRecentDays || recentLoggedDays.size <= INITIAL_RECENT_DAYS_COUNT) {
            recentLoggedDays
        } else {
            recentLoggedDays.take(INITIAL_RECENT_DAYS_COUNT)
        }
        slice.map { summary ->
            val day = LocalDate.parse(summary.dateIso)
            RecentHistoryDayItem(
                date = day,
                formattedDate = formatRelativeHistoryDate(day, todayDate),
                itemCountText = if (summary.entryCount == 1) {
                    "1 item logged"
                } else {
                    "${summary.entryCount} items logged"
                },
                kcalLabel = "${formatInteger(summary.totalKcal.roundToInt())} kcal",
            )
        }
    }

    val prevMonthPainter = painterResource(R.drawable.ic_chevron_left)
    val nextMonthPainter = painterResource(R.drawable.ic_chevron_right)
    val monthWeeks = remember(displayedMonth, firstDayOfWeek) {
        buildMonthCalendarCells(displayedMonth, firstDayOfWeek).chunked(7)
    }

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
            // Sheet Header with quick Today jump
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.date_history_title),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.semantics { heading() },
                )

                val chipHeight = ButtonDefaults.ExtraSmallContainerHeight
                FilledTonalButton(
                    onClick = { onSelectDate(todayDate) },
                    shapes = ButtonDefaults.shapesFor(chipHeight),
                    contentPadding = ButtonDefaults.contentPaddingFor(chipHeight),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_today),
                        contentDescription = null,
                        modifier = Modifier.size(ButtonDefaults.iconSizeFor(chipHeight)),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.today),
                        style = ButtonDefaults.textStyleFor(chipHeight),
                    )
                }
            }

            // Month calendar card with logged-day indicator dots
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.extraLarge)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // Month navigation header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    IconButton(
                        onClick = { displayedMonthIso = displayedMonth.minusMonths(1).toString() },
                        shapes = IconButtonDefaults.shapes(),
                    ) {
                        Icon(
                            painter = prevMonthPainter,
                            contentDescription = stringResource(R.string.previous_month),
                        )
                    }

                    Text(
                        text = displayedMonth.format(MonthYearFormatter),
                        style = MaterialTheme.typography.titleMediumEmphasized,
                        color = MaterialTheme.colorScheme.onSurface,
                    )

                    IconButton(
                        onClick = { displayedMonthIso = displayedMonth.plusMonths(1).toString() },
                        shapes = IconButtonDefaults.shapes(),
                    ) {
                        Icon(
                            painter = nextMonthPainter,
                            contentDescription = stringResource(R.string.next_month),
                        )
                    }
                }

                // Weekday headers
                Row(modifier = Modifier.fillMaxWidth()) {
                    weekdayHeaders.forEach { label ->
                        Box(
                            modifier = Modifier.weight(1f),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                // Month days grid (rendered directly without AnimatedContent transition scaffolding on sheet open)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    monthWeeks.forEach { week ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            week.forEach { day ->
                                if (day == null) {
                                    Spacer(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(44.dp),
                                    )
                                } else {
                                    val summary = loggedDaySummaries[day.toString()]
                                    CalendarMonthDayCell(
                                        date = day,
                                        isSelected = day == selectedDate,
                                        isToday = day == todayDate,
                                        logSummary = summary,
                                        onClick = { onSelectDate(day) },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }
                }

                // Subtle legend & logged count for month
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .background(MaterialTheme.colorScheme.primary, CircleShape)
                                .semantics { hideFromAccessibility() },
                        )
                        Text(
                            text = stringResource(R.string.date_history_logged_indicator),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    val monthName = displayedMonth.month.getDisplayName(TextStyle.SHORT, locale)
                    val daysUnit = if (loggedCountInMonth == 1) "day" else "days"
                    Text(
                        text = "$loggedCountInMonth $daysUnit in $monthName",
                        style = DataNumeralSmallStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Recent logged days list for instant jumping to historical records
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = stringResource(R.string.date_history_recent_heading),
                    style = MaterialTheme.typography.titleSmallEmphasized,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.semantics { heading() },
                )

                if (recentLoggedDays.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(MaterialTheme.shapes.large)
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                    ) {
                        Text(
                            text = stringResource(R.string.date_history_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                } else {
                    val lastVisibleIndex = visibleRecentDays.lastIndex
                    Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                        visibleRecentDays.forEachIndexed { index, item ->
                            val day = item.date
                            val isSelected = day == selectedDate
                            val itemShape = when {
                                lastVisibleIndex == 0 -> HistoryRowSingleShape
                                index == 0 -> HistoryRowFirstShape
                                index == lastVisibleIndex -> HistoryRowLastShape
                                else -> HistoryRowMiddleShape
                            }
                            val containerColor = if (isSelected) {
                                MaterialTheme.colorScheme.secondaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            }
                            val titleColor = if (isSelected) {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            }
                            val supportingColor = if (isSelected) {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                            val trailingColor = if (isSelected) {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            } else {
                                MaterialTheme.colorScheme.primary
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 56.dp)
                                    .clip(itemShape)
                                    .background(containerColor)
                                    .clickable(onClick = { onSelectDate(day) })
                                    .semantics { selected = isSelected }
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = item.formattedDate,
                                        style = if (isSelected) {
                                            MaterialTheme.typography.bodyLargeEmphasized
                                        } else {
                                            MaterialTheme.typography.bodyLarge
                                        },
                                        color = titleColor,
                                    )
                                    Text(
                                        text = item.itemCountText,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = supportingColor,
                                    )
                                }
                                Text(
                                    text = item.kcalLabel,
                                    style = DataNumeralTitleStyle,
                                    color = trailingColor,
                                )
                            }
                        }
                    }
                    if (recentLoggedDays.size > INITIAL_RECENT_DAYS_COUNT) {
                        TextButton(
                            onClick = { showAllRecentDays = !showAllRecentDays },
                            shapes = ButtonDefaults.shapes(),
                            modifier = Modifier.align(Alignment.CenterHorizontally),
                        ) {
                            Text(
                                text = if (showAllRecentDays) {
                                    "Show fewer"
                                } else {
                                    "Show all ${recentLoggedDays.size} recent days"
                                },
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun CalendarMonthDayCell(
    date: LocalDate,
    isSelected: Boolean,
    isToday: Boolean,
    logSummary: LoggedDaySummary?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val hasLogs = logSummary != null && logSummary.entryCount > 0
    val primaryColor = MaterialTheme.colorScheme.primary
    val containerColor = if (isSelected) {
        MaterialTheme.colorScheme.secondaryContainer
    } else {
        Color.Transparent
    }
    val textColor = when {
        isSelected -> MaterialTheme.colorScheme.onSecondaryContainer
        isToday -> primaryColor
        hasLogs -> MaterialTheme.colorScheme.onSurface
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val dotColor = if (isSelected) {
        MaterialTheme.colorScheme.onSecondaryContainer
    } else {
        primaryColor
    }
    val accessibleLabel = remember(date, isToday, logSummary?.totalKcal, logSummary?.entryCount) {
        buildString {
            append(date.format(AccessibleDateFormatter))
            if (isToday) append(", Today")
            if (logSummary != null && logSummary.entryCount > 0) {
                append(", ${logSummary.totalKcal.roundToInt()} kcal logged")
            }
        }
    }

    // Lightweight Column + clip/background/border/clickable avoids 31 Surface + CompositionLocalProvider
    // instantiations on initial sheet open (eliminates ~40ms of frame-1 composition overhead).
    Column(
        modifier = modifier
            .heightIn(min = 44.dp)
            .clip(CalendarMonthCellShape)
            .then(
                if (containerColor != Color.Transparent) {
                    Modifier.background(containerColor)
                } else {
                    Modifier
                },
            )
            .then(
                if (isToday && !isSelected) {
                    Modifier.border(1.25.dp, primaryColor, CalendarMonthCellShape)
                } else {
                    Modifier
                },
            )
            .clickable(role = Role.Button, onClick = onClick)
            .semantics {
                selected = isSelected
                contentDescription = accessibleLabel
            }
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
    ) {
        Text(
            text = date.dayOfMonth.toString(),
            style = if (isSelected || isToday) {
                DataNumeralMediumStyle
            } else {
                DataNumeralSmallStyle
            },
            color = textColor,
            maxLines = 1,
        )
        if (hasLogs) {
            Box(
                modifier = Modifier
                    .size(5.dp)
                    .background(dotColor, CircleShape)
                    .semantics { hideFromAccessibility() },
            )
        } else {
            Spacer(modifier = Modifier.size(5.dp))
        }
    }
}

internal fun weekStartFor(
    date: LocalDate,
    firstDayOfWeek: DayOfWeek = DayOfWeek.MONDAY,
): LocalDate {
    val diff = (date.dayOfWeek.value - firstDayOfWeek.value + 7) % 7
    return date.minusDays(diff.toLong())
}

internal fun weekDatesFor(
    date: LocalDate,
    firstDayOfWeek: DayOfWeek = DayOfWeek.MONDAY,
): List<LocalDate> {
    val start = weekStartFor(date, firstDayOfWeek)
    return (0L..6L).map { start.plusDays(it) }
}

internal fun buildMonthCalendarCells(
    month: YearMonth,
    firstDayOfWeek: DayOfWeek = DayOfWeek.MONDAY,
): List<LocalDate?> {
    val firstOfMonth = month.atDay(1)
    val leadingBlanks = (firstOfMonth.dayOfWeek.value - firstDayOfWeek.value + 7) % 7
    val daysInMonth = month.lengthOfMonth()
    val totalSlots = leadingBlanks + daysInMonth
    val trailingBlanks = (7 - (totalSlots % 7)) % 7

    return buildList(totalSlots + trailingBlanks) {
        repeat(leadingBlanks) { add(null) }
        for (day in 1..daysInMonth) {
            add(month.atDay(day))
        }
        repeat(trailingBlanks) { add(null) }
    }
}

internal fun formatWeekHeaderLabel(
    weekDates: List<LocalDate>,
    locale: Locale = Locale.getDefault(),
): String {
    if (weekDates.isEmpty()) return ""
    val first = weekDates.first()
    val last = weekDates.last()
    return when {
        first.year == last.year && first.month == last.month ->
            first.format(MonthYearFormatter.withLocale(locale))
        first.year == last.year ->
            "${first.format(ShortMonthFormatter.withLocale(locale))} – ${
                last.format(ShortMonthYearFormatter.withLocale(locale))
            }"
        else ->
            "${first.format(ShortMonthYearFormatter.withLocale(locale))} – ${
                last.format(ShortMonthYearFormatter.withLocale(locale))
            }"
    }
}

internal fun formatRelativeHistoryDate(
    date: LocalDate,
    todayDate: LocalDate,
): String {
    return when (date) {
        todayDate -> "Today, ${date.format(ShortMonthDayFormatter)}"
        todayDate.minusDays(1) -> "Yesterday, ${date.format(ShortMonthDayFormatter)}"
        else -> if (date.year == todayDate.year) {
            date.format(HistoryRowDateFormatter)
        } else {
            date.format(HistoryRowDateWithYearFormatter)
        }
    }
}

private fun formatInteger(value: Int): String {
    return formatLocalizedInteger(value)
}

@Preview(name = "Diary History Sheet Light", widthDp = 412, heightDp = 960, showBackground = true)
@Composable
private fun DiaryDateHistoryLightPreview() {
    val today = LocalDate.of(2026, 12, 28)
    val logs = linkedMapOf(
        "2026-12-28" to LoggedDaySummary("2026-12-28", 2126.0, 14),
        "2026-12-27" to LoggedDaySummary("2026-12-27", 1940.0, 6),
        "2026-12-25" to LoggedDaySummary("2026-12-25", 2420.0, 9),
        "2026-12-23" to LoggedDaySummary("2026-12-23", 1810.0, 5),
        "2026-12-20" to LoggedDaySummary("2026-12-20", 2050.0, 7),
        "2026-12-14" to LoggedDaySummary("2026-12-14", 1890.0, 4),
    )
    KcalioTheme(darkTheme = false, dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
            DiaryDateHistoryContent(
                selectedDate = LocalDate.of(2026, 12, 25),
                todayDate = today,
                loggedDaySummaries = logs,
                onSelectDate = {},
            )
        }
    }
}

@Preview(name = "Diary History Sheet Dark", widthDp = 360, heightDp = 920, showBackground = true)
@Composable
private fun DiaryDateHistoryDarkPreview() {
    val today = LocalDate.of(2026, 12, 28)
    val logs = linkedMapOf(
        "2026-12-28" to LoggedDaySummary("2026-12-28", 2126.0, 14),
        "2026-12-27" to LoggedDaySummary("2026-12-27", 1940.0, 6),
        "2026-12-25" to LoggedDaySummary("2026-12-25", 2420.0, 9),
        "2026-12-22" to LoggedDaySummary("2026-12-22", 1835.0, 5),
    )
    KcalioTheme(darkTheme = true, dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
            DiaryDateHistoryContent(
                selectedDate = today,
                todayDate = today,
                loggedDaySummaries = logs,
                onSelectDate = {},
            )
        }
    }
}
