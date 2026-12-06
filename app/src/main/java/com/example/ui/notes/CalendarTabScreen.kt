package com.example.ui.notes

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.EventNote
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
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

internal enum class CalendarDisplayMode {
    CALENDAR,
    LIST
}

/**
 * Display shell for the Calendar tab inside the Notes workspace.
 * Supports two display modes (Calendar month grid & List empty state) while preserving [displayedMonth]:
 * - Calendar mode fills the available content area proportionally across 4/5/6 week rows,
 *   uses Sunday-first columns, refreshes Today highlight on resume, and supports vertical month swipe.
 * - List mode presents an honest empty state with no fake events or creation controls.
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
    var displayMode by rememberSaveable { mutableStateOf(CalendarDisplayMode.CALENDAR) }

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

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .pointerInput(swipeThresholdPx, displayMode) {
                if (displayMode != CalendarDisplayMode.CALENDAR) return@pointerInput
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
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .testTag("calendar_tab_root"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        CalendarModeSwitchRow(
            displayMode = displayMode,
            onSelectMode = { displayMode = it }
        )

        when (displayMode) {
            CalendarDisplayMode.CALENDAR -> {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    tonalElevation = 0.dp,
                    shadowElevation = 0.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .testTag("calendar_month_card")
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 12.dp, vertical = 12.dp)
                    ) {
                        Text(
                            text = monthYearLabel,
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .padding(horizontal = 6.dp)
                                .testTag("calendar_month_year_heading")
                        )

                        Spacer(modifier = Modifier.height(10.dp))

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

                        Spacer(modifier = Modifier.height(8.dp))
                        HorizontalDivider(
                            thickness = 0.75.dp,
                            color = MaterialTheme.colorScheme.outlineVariant
                        )
                        Spacer(modifier = Modifier.height(6.dp))

                        BoxWithConstraints(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                        ) {
                            val weekCount = monthGrid.weeks.size.coerceAtLeast(1)
                            val rowSpacing = if (maxHeight < 220.dp && weekCount >= 6) 2.dp else 4.dp
                            val perRowHeight = ((maxHeight - rowSpacing * (weekCount - 1)) / weekCount)
                                .coerceAtLeast(28.dp)
                            val circleSize = (perRowHeight - 6.dp).coerceIn(26.dp, 40.dp)
                            val dayFontSize = if (perRowHeight < 38.dp) 13.sp else 15.sp

                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .testTag("calendar_month_grid"),
                                verticalArrangement = Arrangement.spacedBy(rowSpacing)
                            ) {
                                monthGrid.weeks.forEachIndexed { rowIndex, weekCells ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .weight(1f)
                                            .testTag("calendar_week_row_$rowIndex"),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        weekCells.forEach { cell ->
                                            when (cell) {
                                                is CalendarGridCell.Blank -> {
                                                    Box(
                                                        modifier = Modifier
                                                            .weight(1f)
                                                            .fillMaxHeight()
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
                                                            .fillMaxHeight()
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
                                                                    fontSize = dayFontSize,
                                                                    fontWeight = FontWeight.Bold,
                                                                    color = MaterialTheme.colorScheme.onPrimary,
                                                                    textAlign = TextAlign.Center,
                                                                    maxLines = 1
                                                                )
                                                            }
                                                        } else {
                                                            Text(
                                                                text = cell.dayOfMonth.toString(),
                                                                fontSize = dayFontSize,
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
            CalendarDisplayMode.LIST -> {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    tonalElevation = 0.dp,
                    shadowElevation = 0.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .testTag("calendar_list_empty_state")
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 24.dp, vertical = 28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.EventNote,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(40.dp)
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = stringResource(id = R.string.calendar_list_empty_title),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = stringResource(id = R.string.calendar_list_empty_subtitle),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CalendarModeSwitchRow(
    displayMode: CalendarDisplayMode,
    onSelectMode: (CalendarDisplayMode) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("calendar_mode_switch")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            CalendarModeSwitchOption(
                label = stringResource(id = R.string.calendar_mode_calendar),
                icon = Icons.Outlined.CalendarMonth,
                isSelected = displayMode == CalendarDisplayMode.CALENDAR,
                onClick = { onSelectMode(CalendarDisplayMode.CALENDAR) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("calendar_mode_calendar")
            )
            CalendarModeSwitchOption(
                label = stringResource(id = R.string.calendar_mode_list),
                icon = Icons.AutoMirrored.Outlined.ViewList,
                isSelected = displayMode == CalendarDisplayMode.LIST,
                onClick = { onSelectMode(CalendarDisplayMode.LIST) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("calendar_mode_list")
            )
        }
    }
}

@Composable
private fun CalendarModeSwitchOption(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(9.dp),
        color = if (isSelected) MaterialTheme.colorScheme.surface else androidx.compose.ui.graphics.Color.Transparent,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(9.dp))
            .semantics { selected = isSelected }
            .clickable(role = Role.Tab, onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (isSelected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                ),
                color = if (isSelected) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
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
