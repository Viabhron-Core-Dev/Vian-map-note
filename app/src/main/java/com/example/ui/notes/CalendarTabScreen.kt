package com.example.ui.notes

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.ui.theme.MyApplicationTheme
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.GregorianCalendar
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

/**
 * Fixed Sunday-through-Saturday weekday order for the Calendar tab shell.
 * Deliberately independent of the device locale's firstDayOfWeek setting.
 */
internal val CALENDAR_WEEKDAY_LABELS: List<String> = listOf(
    "Sun",
    "Mon",
    "Tue",
    "Wed",
    "Thu",
    "Fri",
    "Sat"
)

data class CalendarLocalDate(
    val year: Int,
    val month: Int, // 1..12
    val dayOfMonth: Int // 1..31
) {
    val yearMonth: CalendarYearMonth
        get() = CalendarYearMonth(year, month)
}

data class CalendarYearMonth(
    val year: Int,
    val month: Int // 1..12
) {
    init {
        require(month in 1..12) { "Month must be 1..12, got $month" }
    }

    fun plusMonths(delta: Int): CalendarYearMonth {
        val totalMonths = year * 12 + (month - 1) + delta
        val nextYear = Math.floorDiv(totalMonths, 12)
        val nextMonth = Math.floorMod(totalMonths, 12) + 1
        return CalendarYearMonth(nextYear, nextMonth)
    }

    fun minusMonths(delta: Int): CalendarYearMonth = plusMonths(-delta)

    companion object {
        val Saver: Saver<CalendarYearMonth, Int> = Saver(
            save = { it.year * 12 + (it.month - 1) },
            restore = { encoded ->
                val year = Math.floorDiv(encoded, 12)
                val month = Math.floorMod(encoded, 12) + 1
                CalendarYearMonth(year, month)
            }
        )
    }
}

sealed interface CalendarGridCell {
    val columnIndex: Int

    data class Blank(override val columnIndex: Int) : CalendarGridCell

    data class Day(
        val dayOfMonth: Int,
        override val columnIndex: Int,
        val isToday: Boolean
    ) : CalendarGridCell
}

data class CalendarMonthGrid(
    val yearMonth: CalendarYearMonth,
    val leadingBlankCount: Int,
    val daysInMonth: Int,
    val weeks: List<List<CalendarGridCell>>
)

internal fun isGregorianLeapYear(year: Int): Boolean =
    (year % 4 == 0 && year % 100 != 0) || (year % 400 == 0)

internal fun daysInGregorianMonth(year: Int, month: Int): Int {
    require(month in 1..12) { "Month must be 1..12, got $month" }
    return when (month) {
        1, 3, 5, 7, 8, 10, 12 -> 31
        4, 6, 9, 11 -> 30
        2 -> if (isGregorianLeapYear(year)) 29 else 28
        else -> error("Invalid month: $month")
    }
}

/**
 * Returns the column index (0 = Sunday .. 6 = Saturday) for the 1st of [month]/[year].
 * Uses Gregorian calendar day-of-week directly and ignores locale firstDayOfWeek.
 */
internal fun firstDayColumnSundayZero(year: Int, month: Int): Int {
    require(month in 1..12) { "Month must be 1..12, got $month" }
    val cal = GregorianCalendar(TimeZone.getTimeZone("UTC")).apply {
        clear()
        set(Calendar.YEAR, year)
        set(Calendar.MONTH, month - 1)
        set(Calendar.DAY_OF_MONTH, 1)
    }
    return when (cal.get(Calendar.DAY_OF_WEEK)) {
        Calendar.SUNDAY -> 0
        Calendar.MONDAY -> 1
        Calendar.TUESDAY -> 2
        Calendar.WEDNESDAY -> 3
        Calendar.THURSDAY -> 4
        Calendar.FRIDAY -> 5
        Calendar.SATURDAY -> 6
        else -> 0
    }
}

internal fun currentLocalCalendarDate(
    nowMillis: Long = System.currentTimeMillis(),
    timeZone: TimeZone = TimeZone.getDefault()
): CalendarLocalDate {
    val cal = Calendar.getInstance(timeZone).apply {
        timeInMillis = nowMillis
    }
    return CalendarLocalDate(
        year = cal.get(Calendar.YEAR),
        month = cal.get(Calendar.MONTH) + 1,
        dayOfMonth = cal.get(Calendar.DAY_OF_MONTH)
    )
}

internal fun buildCalendarMonthGrid(
    yearMonth: CalendarYearMonth,
    today: CalendarLocalDate
): CalendarMonthGrid {
    val leadingBlanks = firstDayColumnSundayZero(yearMonth.year, yearMonth.month)
    val totalDays = daysInGregorianMonth(yearMonth.year, yearMonth.month)
    val rowCount = (leadingBlanks + totalDays + 6) / 7
    val totalCells = rowCount * 7
    val isCurrentMonth = yearMonth.year == today.year && yearMonth.month == today.month

    val cells = ArrayList<CalendarGridCell>(totalCells)
    for (cellIndex in 0 until totalCells) {
        val columnIndex = cellIndex % 7
        val dayNumber = cellIndex - leadingBlanks + 1
        if (dayNumber in 1..totalDays) {
            cells.add(
                CalendarGridCell.Day(
                    dayOfMonth = dayNumber,
                    columnIndex = columnIndex,
                    isToday = isCurrentMonth && dayNumber == today.dayOfMonth
                )
            )
        } else {
            cells.add(CalendarGridCell.Blank(columnIndex = columnIndex))
        }
    }

    return CalendarMonthGrid(
        yearMonth = yearMonth,
        leadingBlankCount = leadingBlanks,
        daysInMonth = totalDays,
        weeks = cells.chunked(7)
    )
}

internal fun formatCalendarMonthYear(yearMonth: CalendarYearMonth): String {
    val utcZone = TimeZone.getTimeZone("UTC")
    val cal = GregorianCalendar(utcZone).apply {
        clear()
        set(Calendar.YEAR, yearMonth.year)
        set(Calendar.MONTH, yearMonth.month - 1)
        set(Calendar.DAY_OF_MONTH, 1)
    }
    return SimpleDateFormat("MMMM yyyy", Locale.US).apply {
        timeZone = utcZone
    }.format(cal.time)
}

/**
 * Resolves a completed vertical swipe displacement into a month delta:
 * - Swipe up (`totalDyPx < 0`) -> `+1` (next month)
 * - Swipe down (`totalDyPx > 0`) -> `-1` (previous month)
 * Rejects short movements (< [minDistancePx]) and horizontal/diagonal gestures where
 * vertical movement does not strongly dominate horizontal movement.
 */
internal fun resolveVerticalMonthSwipeDelta(
    totalDxPx: Float,
    totalDyPx: Float,
    minDistancePx: Float,
    verticalDominanceRatio: Float = 2.0f
): Int {
    if (!totalDxPx.isFinite() || !totalDyPx.isFinite() || minDistancePx <= 0f) return 0
    val absDx = abs(totalDxPx)
    val absDy = abs(totalDyPx)
    if (absDy < minDistancePx) return 0
    if (absDy < absDx * verticalDominanceRatio) return 0
    return if (totalDyPx < 0f) 1 else -1
}

private val CALENDAR_SWIPE_THRESHOLD = 56.dp

/**
 * Pure display shell for the Calendar tab inside the Notes workspace.
 * Supports Sunday-first 4/5/6-row month grids, live current-date highlighting refreshed on resume,
 * and single-step vertical swipe month navigation (swipe up = next month, swipe down = previous).
 */
@Composable
fun CalendarTabScreen(
    modifier: Modifier = Modifier,
    todayProvider: () -> CalendarLocalDate = { currentLocalCalendarDate() }
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    var today by remember(todayProvider) { mutableStateOf(todayProvider()) }
    var displayedMonth by rememberSaveable(stateSaver = CalendarYearMonth.Saver) {
        mutableStateOf(today.yearMonth)
    }

    DisposableEffect(lifecycleOwner, todayProvider) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                today = todayProvider()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val monthGrid = remember(displayedMonth, today) {
        buildCalendarMonthGrid(
            yearMonth = displayedMonth,
            today = today
        )
    }
    val monthYearLabel = remember(displayedMonth) {
        formatCalendarMonthYear(displayedMonth)
    }
    val swipeThresholdPx = with(LocalDensity.current) { CALENDAR_SWIPE_THRESHOLD.toPx() }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .pointerInput(swipeThresholdPx) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val pointerId = down.id
                    val startPosition = down.position
                    var lastPosition = startPosition
                    var cancelled = false

                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Main)
                        val tracked = event.changes.firstOrNull { it.id == pointerId }
                        if (tracked == null) {
                            if (event.changes.none { it.pressed }) {
                                break
                            }
                            continue
                        }
                        if (tracked.isConsumed && !tracked.pressed) {
                            cancelled = true
                            break
                        }
                        lastPosition = tracked.position
                        if (!tracked.pressed) {
                            break
                        }
                    }

                    if (!cancelled) {
                        val delta = resolveVerticalMonthSwipeDelta(
                            totalDxPx = lastPosition.x - startPosition.x,
                            totalDyPx = lastPosition.y - startPosition.y,
                            minDistancePx = swipeThresholdPx
                        )
                        if (delta != 0) {
                            displayedMonth = displayedMonth.plusMonths(delta)
                        }
                    }
                }
            }
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .testTag("calendar_tab_root")
    ) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .testTag("calendar_month_card")
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 14.dp)
            ) {
                val maxAvailableHeight = maxHeight
                val weekCount = monthGrid.weeks.size
                val compactMode = maxAvailableHeight.value.isFinite() && maxAvailableHeight < 340.dp
                val cellHeight = if (compactMode) {
                    if (weekCount >= 6) 36.dp else 40.dp
                } else {
                    44.dp
                }
                val rowSpacing = if (compactMode && weekCount >= 6) 2.dp else 4.dp
                val circleSize = if (compactMode) 32.dp else 36.dp

                Column(
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = monthYearLabel,
                        style = if (compactMode) {
                            MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                        } else {
                            MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                        },
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .padding(horizontal = 6.dp)
                            .testTag("calendar_month_year_heading")
                    )

                    Spacer(modifier = Modifier.height(if (compactMode) 8.dp else 12.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("calendar_weekday_header_row"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CALENDAR_WEEKDAY_LABELS.forEachIndexed { index, weekday ->
                            Text(
                                text = weekday,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    letterSpacing = 0.2.sp
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("calendar_weekday_$index")
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(if (compactMode) 6.dp else 8.dp))
                    HorizontalDivider(
                        thickness = 0.75.dp,
                        color = MaterialTheme.colorScheme.outlineVariant
                    )
                    Spacer(modifier = Modifier.height(if (compactMode) 6.dp else 8.dp))

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("calendar_month_grid"),
                        verticalArrangement = Arrangement.spacedBy(rowSpacing)
                    ) {
                        monthGrid.weeks.forEachIndexed { rowIndex, weekCells ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("calendar_week_row_$rowIndex"),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                weekCells.forEach { cell ->
                                    when (cell) {
                                        is CalendarGridCell.Blank -> {
                                            Box(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .heightIn(min = cellHeight)
                                                    .testTag("calendar_blank_cell_${rowIndex}_${cell.columnIndex}")
                                            )
                                        }
                                        is CalendarGridCell.Day -> {
                                            val todayCd = if (cell.isToday) {
                                                stringResource(
                                                    id = R.string.calendar_today_cd,
                                                    monthYearLabel,
                                                    cell.dayOfMonth
                                                )
                                            } else {
                                                null
                                            }
                                            Box(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .heightIn(min = cellHeight)
                                                    .let { base ->
                                                        if (todayCd != null) {
                                                            base.semantics {
                                                                contentDescription = todayCd
                                                            }
                                                        } else {
                                                            base
                                                        }
                                                    }
                                                    .testTag(
                                                        "calendar_day_cell_${displayedMonth.year}_${displayedMonth.month}_${cell.dayOfMonth}"
                                                    ),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                if (cell.isToday) {
                                                    Box(
                                                        modifier = Modifier
                                                            .size(circleSize)
                                                            .clip(CircleShape)
                                                            .background(MaterialTheme.colorScheme.primary)
                                                            .testTag("calendar_today_indicator"),
                                                        contentAlignment = Alignment.Center
                                                    ) {
                                                        Text(
                                                            text = cell.dayOfMonth.toString(),
                                                            fontSize = 14.sp,
                                                            fontWeight = FontWeight.Bold,
                                                            color = MaterialTheme.colorScheme.onPrimary,
                                                            textAlign = TextAlign.Center,
                                                            maxLines = 1
                                                        )
                                                    }
                                                } else {
                                                    Text(
                                                        text = cell.dayOfMonth.toString(),
                                                        fontSize = 14.sp,
                                                        fontWeight = FontWeight.Medium,
                                                        color = MaterialTheme.colorScheme.onSurface,
                                                        textAlign = TextAlign.Center,
                                                        maxLines = 1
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
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun CalendarTabScreenPreview() {
    MyApplicationTheme {
        CalendarTabScreen(
            todayProvider = { CalendarLocalDate(2026, 12, 5) }
        )
    }
}
