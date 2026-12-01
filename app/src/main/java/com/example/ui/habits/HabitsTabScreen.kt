package com.example.ui.habits

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.PauseCircle
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.notes.NotesTealAccent
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.theme.SkyBlueLight
import com.example.ui.theme.SkyBluePrimary
import com.example.ui.theme.SurfaceBorderLight
import com.example.ui.theme.SurfaceOffWhite
import com.example.ui.theme.SurfaceWhite
import com.example.ui.theme.TextDarkMuted
import com.example.ui.theme.TextDarkPrimary
import com.example.ui.theme.TextDarkSecondary

private val DAY_COLUMN_WIDTH = 48.dp
private val RIGHT_GRID_WIDTH = DAY_COLUMN_WIDTH * 4
private val CARD_HORIZONTAL_INSET = 8.dp
private val CARD_CORNER_RADIUS = 12.dp
private val MIN_INFO_COLUMN_WIDTH = 152.dp
private val MIN_GRID_WIDTH = MIN_INFO_COLUMN_WIDTH + RIGHT_GRID_WIDTH + (CARD_HORIZONTAL_INSET * 2)

private val GridCanvasBg = Color(0xFFF3F5F8)
private val GridHeaderBg = Color(0xFFF5F7FA)
private val GridDividerColor = Color(0xFFE2E8F0)
private val GridSubRowBg = Color(0xFFF8FAFC)
private val SelectedCardBg = Color(0xFFEBF7F5)
private val TodayColumnTint = Color(0x1400897B)
private val CompletedCellTint = Color(0x1416A34A)
private val TaskCellLoggedTint = Color(0x18D97706)
private val CompletedCheckGreen = Color(0xFF16A34A)
private val MissedCrossRed = Color(0x99DC2626)
private val MeasurableOffTargetAmber = Color(0xFFB45309)
private val TaskAmberAccent = Color(0xFFD97706)
private val TaskAmberTrack = Color(0xFFFEF3C7)
private val RingTrackColor = Color(0xFFE2E8F0)

/**
 * Unified native Jetpack Compose Habits & Tasks grid inspired by Loop Habit Tracker /
 * the supplied Vian Helper PWA reference.
 *
 * - Displays recurring Habits and finite Tasks together in one vertically scrolling grid.
 * - Pinned 4-day date header (Today, Yesterday, 2 days ago, 3 days ago) aligned with all cells.
 * - Supports inline expansion for Combination habits with exact parent-child column alignment.
 * - Horizontally scrollable on narrow viewports (< 360dp) so columns and names never clip.
 * - Renders an honest compact empty state when no saved records exist (never injects fixtures).
 */
@Composable
fun HabitsTabScreen(
    items: List<HabitGridItem>,
    dateColumns: List<HabitsDateColumn> = remember { buildRecentHabitDateColumns() },
    expandedCombinationIds: Set<String> = emptySet(),
    onToggleCombinationExpanded: (String) -> Unit = {},
    onRequestAdd: () -> Unit = {},
    onHabitCellClick: ((habitId: String, dateIso: String) -> Unit)? = null,
    onHabitCellLongClick: ((habitId: String, dateIso: String) -> Unit)? = null,
    onSubHabitCellClick: ((habitId: String, subHabitId: String, dateIso: String) -> Unit)? = null,
    onSubHabitCellLongClick: ((habitId: String, subHabitId: String, dateIso: String) -> Unit)? = null,
    onTaskCellClick: ((taskId: String, dateIso: String) -> Unit)? = null,
    onTaskCellLongClick: ((taskId: String, dateIso: String) -> Unit)? = null,
    onItemClick: ((itemId: String) -> Unit)? = null,
    onItemLongClick: ((itemId: String) -> Unit)? = null,
    isSelectionMode: Boolean = false,
    selectedItemIds: Set<String> = emptySet(),
    onToggleItemSelection: ((itemId: String) -> Unit)? = null,
    onTaskProgressClick: ((taskId: String) -> Unit)? = null,
    isLoading: Boolean = false,
    errorMessage: String? = null,
    modifier: Modifier = Modifier
) {
    val safeDateColumns = remember(dateColumns) {
        if (dateColumns.size == 4) dateColumns else buildRecentHabitDateColumns()
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(GridCanvasBg)
            .testTag("habits_tab_root")
    ) {
        val gridWidth = maxOf(maxWidth, MIN_GRID_WIDTH)
        val horizontalScrollState = rememberScrollState()

        if (isLoading && items.isEmpty()) {
            Column(modifier = Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(horizontalScrollState)
                ) {
                    Box(modifier = Modifier.width(gridWidth)) {
                        HabitsDateHeaderRow(dateColumns = safeDateColumns)
                    }
                }
                HorizontalDivider(thickness = 1.dp, color = GridDividerColor)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .background(SurfaceWhite)
                        .testTag("habits_loading_state"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(id = R.string.habits_loading_label),
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextDarkSecondary
                    )
                }
            }
        } else if (items.isEmpty()) {
            Column(modifier = Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(horizontalScrollState)
                ) {
                    Box(modifier = Modifier.width(gridWidth)) {
                        HabitsDateHeaderRow(dateColumns = safeDateColumns)
                    }
                }
                HorizontalDivider(thickness = 1.dp, color = GridDividerColor)
                if (!errorMessage.isNullOrBlank()) {
                    Text(
                        text = errorMessage,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                            .testTag("habits_error_banner")
                    )
                }
                HabitsCompactEmptyState(
                    onAddClick = onRequestAdd,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .background(SurfaceWhite)
                )
            }
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .horizontalScroll(horizontalScrollState)
                    .testTag("habits_grid_horizontal_scroll")
            ) {
                Column(
                    modifier = Modifier
                        .width(gridWidth)
                        .fillMaxHeight()
                ) {
                    HabitsDateHeaderRow(dateColumns = safeDateColumns)
                    HorizontalDivider(thickness = 1.dp, color = GridDividerColor)
                    if (!errorMessage.isNullOrBlank()) {
                        Text(
                            text = errorMessage,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                                .testTag("habits_error_banner")
                        )
                    }

                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .testTag("habits_grid_list"),
                        contentPadding = PaddingValues(
                            start = CARD_HORIZONTAL_INSET,
                            end = CARD_HORIZONTAL_INSET,
                            top = 8.dp,
                            bottom = 24.dp
                        ),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items.forEach { entry ->
                            when (entry) {
                                is HabitGridItem.HabitRow -> {
                                    val isExpanded = entry.kind == HabitKind.COMBINATION &&
                                        entry.id in expandedCombinationIds
                                    val isSelected = entry.id in selectedItemIds

                                    item(key = "habit_${entry.id}") {
                                        Surface(
                                            shape = RoundedCornerShape(CARD_CORNER_RADIUS),
                                            color = when {
                                                isSelected -> SelectedCardBg
                                                entry.isPaused -> GridSubRowBg
                                                else -> SurfaceWhite
                                            },
                                            border = BorderStroke(
                                                width = if (isSelected) 1.5.dp else 1.dp,
                                                color = if (isSelected) NotesTealAccent else GridDividerColor
                                            ),
                                            tonalElevation = 0.dp,
                                            shadowElevation = 0.dp,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .semantics { selected = isSelected }
                                                .testTag("habit_card_${entry.id}")
                                        ) {
                                            Column(modifier = Modifier.fillMaxWidth()) {
                                                HabitGridRowItem(
                                                    item = entry,
                                                    dateColumns = safeDateColumns,
                                                    isExpanded = isExpanded,
                                                    isSelectionMode = isSelectionMode,
                                                    isSelected = isSelected,
                                                    onToggleExpand = { onToggleCombinationExpanded(entry.id) },
                                                    onItemClick = onItemClick,
                                                    onItemLongClick = onItemLongClick,
                                                    onToggleSelection = onToggleItemSelection,
                                                    onCellClick = onHabitCellClick,
                                                    onCellLongClick = onHabitCellLongClick
                                                )

                                                if (isExpanded && entry.subHabits.isNotEmpty()) {
                                                    entry.subHabits.forEach { sub ->
                                                        HorizontalDivider(
                                                            thickness = 0.5.dp,
                                                            color = GridDividerColor
                                                        )
                                                        SubHabitGridRowItem(
                                                            parentId = entry.id,
                                                            parentPaused = entry.isPaused,
                                                            subHabit = sub,
                                                            dateColumns = safeDateColumns,
                                                            isSelectionMode = isSelectionMode,
                                                            onToggleParentSelection = onToggleItemSelection,
                                                            onSubCellClick = onSubHabitCellClick,
                                                            onSubCellLongClick = onSubHabitCellLongClick
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                is HabitGridItem.TaskRow -> {
                                    val isSelected = entry.id in selectedItemIds

                                    item(key = "task_${entry.id}") {
                                        Surface(
                                            shape = RoundedCornerShape(CARD_CORNER_RADIUS),
                                            color = when {
                                                isSelected -> SelectedCardBg
                                                entry.isPaused -> GridSubRowBg
                                                else -> SurfaceWhite
                                            },
                                            border = BorderStroke(
                                                width = if (isSelected) 1.5.dp else 1.dp,
                                                color = if (isSelected) NotesTealAccent else GridDividerColor
                                            ),
                                            tonalElevation = 0.dp,
                                            shadowElevation = 0.dp,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .semantics { selected = isSelected }
                                                .testTag("task_card_${entry.id}")
                                        ) {
                                            TaskGridRowItem(
                                                item = entry,
                                                dateColumns = safeDateColumns,
                                                isSelectionMode = isSelectionMode,
                                                isSelected = isSelected,
                                                onItemClick = onItemClick,
                                                onItemLongClick = onItemLongClick,
                                                onToggleSelection = onToggleItemSelection,
                                                onTaskCellClick = onTaskCellClick,
                                                onTaskCellLongClick = onTaskCellLongClick,
                                                onTaskProgressClick = onTaskProgressClick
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

@Composable
private fun HabitsDateHeaderRow(
    dateColumns: List<HabitsDateColumn>
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .background(GridHeaderBg)
            .padding(horizontal = CARD_HORIZONTAL_INSET)
            .testTag("habits_date_header_row"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            Text(
                text = stringResource(id = R.string.habits_grid_header_label),
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.4.sp,
                color = TextDarkMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Row(modifier = Modifier.fillMaxHeight()) {
            dateColumns.forEachIndexed { index, column ->
                Box(
                    modifier = Modifier
                        .width(DAY_COLUMN_WIDTH)
                        .fillMaxHeight()
                        .background(if (column.isToday) TodayColumnTint else Color.Transparent)
                        .semantics { this.selected = column.isToday }
                        .testTag("habits_date_header_$index"),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .width(0.5.dp)
                            .fillMaxHeight()
                            .background(GridDividerColor)
                    )
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                        modifier = Modifier.padding(vertical = 6.dp, horizontal = 2.dp)
                    ) {
                        Text(
                            text = column.dayOfWeekShort,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            lineHeight = 12.sp,
                            color = if (column.isToday) NotesTealAccent else TextDarkMuted,
                            maxLines = 1
                        )
                        Text(
                            text = column.dayNumber,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.ExtraBold,
                            lineHeight = 16.sp,
                            color = if (column.isToday) NotesTealAccent else TextDarkPrimary,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HabitGridRowItem(
    item: HabitGridItem.HabitRow,
    dateColumns: List<HabitsDateColumn>,
    isExpanded: Boolean,
    isSelectionMode: Boolean,
    isSelected: Boolean,
    onToggleExpand: () -> Unit,
    onItemClick: ((String) -> Unit)?,
    onItemLongClick: ((String) -> Unit)?,
    onToggleSelection: ((String) -> Unit)?,
    onCellClick: ((habitId: String, dateIso: String) -> Unit)?,
    onCellLongClick: ((habitId: String, dateIso: String) -> Unit)?
) {
    val isCombination = item.kind == HabitKind.COMBINATION
    val pausedLabel = stringResource(id = R.string.habits_paused_label)
    val secondaryText = remember(item, pausedLabel) {
        buildHabitSecondarySummary(item, pausedLabel)
    }

    val ringColor = when {
        item.isPaused -> TextDarkMuted
        item.progressFraction >= 1f -> CompletedCheckGreen
        else -> SkyBluePrimary
    }

    val infoClickModifier = when {
        isSelectionMode -> Modifier.combinedClickable(
            role = Role.Checkbox,
            onClick = { onToggleSelection?.invoke(item.id) },
            onLongClick = { onToggleSelection?.invoke(item.id) }
        )
        onItemClick != null || onItemLongClick != null -> Modifier.combinedClickable(
            role = Role.Button,
            onClick = {
                if (onItemClick != null) {
                    onItemClick(item.id)
                } else if (isCombination) {
                    onToggleExpand()
                }
            },
            onLongClick = onItemLongClick?.let { cb -> { cb(item.id) } }
        )
        isCombination -> Modifier.clickable(
            role = Role.Button,
            onClick = onToggleExpand
        )
        else -> Modifier
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .heightIn(min = 58.dp)
            .alpha(if (item.isPaused && !isSelected) 0.72f else 1f)
            .testTag("habit_row_${item.id}"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .then(infoClickModifier)
                .padding(start = 10.dp, end = 4.dp, top = 8.dp, bottom = 8.dp)
                .testTag("habit_info_${item.id}"),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isSelectionMode) {
                Icon(
                    imageVector = if (isSelected) Icons.Default.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                    contentDescription = null,
                    tint = if (isSelected) NotesTealAccent else TextDarkMuted,
                    modifier = Modifier
                        .size(24.dp)
                        .testTag("habit_select_indicator_${item.id}")
                )
            } else {
                CompactProgressRing(
                    progress = if (item.isPaused) 0f else item.progressFraction,
                    activeColor = ringColor,
                    size = 26.dp,
                    strokeWidth = 2.75.dp,
                    centerIcon = if (item.isPaused) Icons.Outlined.PauseCircle else null
                )
            }

            if (!item.icon.isNullOrBlank()) {
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = item.icon,
                    fontSize = 15.sp,
                    maxLines = 1
                )
            }

            Spacer(modifier = Modifier.width(8.dp))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = item.name,
                        fontSize = 14.sp,
                        lineHeight = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (item.isPaused) TextDarkSecondary else TextDarkPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (item.isPaused) {
                        Text(
                            text = pausedLabel,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextDarkMuted,
                            maxLines = 1,
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(GridDividerColor)
                                .padding(horizontal = 4.dp, vertical = 1.dp)
                                .testTag("habit_paused_badge_${item.id}")
                        )
                    }
                }

                if (secondaryText.isNotEmpty()) {
                    Text(
                        text = secondaryText,
                        fontSize = 11.sp,
                        lineHeight = 14.sp,
                        color = TextDarkMuted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (isCombination) {
                val expandCd = if (isExpanded) {
                    stringResource(id = R.string.habits_combo_collapse_cd, item.name)
                } else {
                    stringResource(id = R.string.habits_combo_expand_cd, item.name)
                }
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable(
                            role = Role.Button,
                            onClick = onToggleExpand
                        )
                        .semantics { contentDescription = expandCd }
                        .testTag("habit_combo_toggle_${item.id}"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = null,
                        tint = TextDarkSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        Row(modifier = Modifier.fillMaxHeight()) {
            dateColumns.forEachIndexed { index, column ->
                val rawState = item.dayCells.getOrNull(index)
                    ?: if (column.isFuture) {
                        HabitDayCellState.FutureDay
                    } else if (item.isPaused) {
                        HabitDayCellState.InactiveScheduled
                    } else if (column.isToday) {
                        HabitDayCellState.PendingToday
                    } else {
                        HabitDayCellState.InactiveScheduled
                    }

                val safeState = when {
                    column.isFuture -> HabitDayCellState.FutureDay
                    item.isPaused && rawState is HabitDayCellState.MissedPast -> HabitDayCellState.InactiveScheduled
                    else -> rawState
                }

                val hasDailyNote = !column.isFuture && (item.dayHasNotes.getOrNull(index) == true)
                val canMutateCell = !isSelectionMode && !isCombination && !item.isPaused && !item.isArchived && !column.isFuture

                HabitDayCell(
                    itemName = item.name,
                    dateColumn = column,
                    cellState = safeState,
                    hasDailyNote = hasDailyNote,
                    testTag = "habit_cell_${item.id}_$index",
                    onClick = when {
                        isSelectionMode -> onToggleSelection?.let { cb -> { cb(item.id) } }
                        isCombination -> onToggleExpand
                        canMutateCell && onCellClick != null -> ({ onCellClick(item.id, column.dateIso) })
                        else -> null
                    },
                    onLongClick = if (canMutateCell && onCellLongClick != null) {
                        { onCellLongClick(item.id, column.dateIso) }
                    } else {
                        null
                    }
                )
            }
        }
    }
}

@Composable
private fun SubHabitGridRowItem(
    parentId: String,
    parentPaused: Boolean,
    subHabit: SubHabitGridRow,
    dateColumns: List<HabitsDateColumn>,
    isSelectionMode: Boolean,
    onToggleParentSelection: ((String) -> Unit)?,
    onSubCellClick: ((habitId: String, subHabitId: String, dateIso: String) -> Unit)?,
    onSubCellLongClick: ((habitId: String, subHabitId: String, dateIso: String) -> Unit)?
) {
    val isPaused = parentPaused || subHabit.isPaused
    val pausedLabel = stringResource(id = R.string.habits_paused_label)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .heightIn(min = 48.dp)
            .background(GridSubRowBg)
            .alpha(if (isPaused) 0.6f else 1f)
            .testTag("subhabit_row_${parentId}_${subHabit.id}"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .then(
                    if (isSelectionMode && onToggleParentSelection != null) {
                        Modifier.clickable(
                            role = Role.Checkbox,
                            onClick = { onToggleParentSelection(parentId) }
                        )
                    } else {
                        Modifier
                    }
                )
                .padding(start = 18.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .width(2.dp)
                    .height(22.dp)
                    .clip(RoundedCornerShape(1.dp))
                    .background(SkyBluePrimary.copy(alpha = 0.45f))
            )
            Spacer(modifier = Modifier.width(8.dp))
            CompactProgressRing(
                progress = if (isPaused) 0f else subHabit.progressFraction,
                activeColor = if (subHabit.progressFraction >= 1f) CompletedCheckGreen else SkyBluePrimary,
                size = 20.dp,
                strokeWidth = 2.25.dp,
                centerIcon = null
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = subHabit.name,
                    fontSize = 13.sp,
                    lineHeight = 16.sp,
                    fontWeight = FontWeight.Medium,
                    color = TextDarkPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                val subMeta = listOfNotNull(
                    subHabit.targetLabel?.takeIf { it.isNotBlank() },
                    if (isPaused) pausedLabel else null
                ).joinToString(" · ")
                if (subMeta.isNotEmpty()) {
                    Text(
                        text = subMeta,
                        fontSize = 10.sp,
                        lineHeight = 13.sp,
                        color = TextDarkMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        Row(modifier = Modifier.fillMaxHeight()) {
            dateColumns.forEachIndexed { index, column ->
                val rawState = subHabit.dayCells.getOrNull(index)
                    ?: if (column.isFuture) {
                        HabitDayCellState.FutureDay
                    } else if (isPaused) {
                        HabitDayCellState.InactiveScheduled
                    } else if (column.isToday) {
                        HabitDayCellState.PendingToday
                    } else {
                        HabitDayCellState.InactiveScheduled
                    }

                val safeState = when {
                    column.isFuture -> HabitDayCellState.FutureDay
                    isPaused && rawState is HabitDayCellState.MissedPast -> HabitDayCellState.InactiveScheduled
                    else -> rawState
                }

                val hasDailyNote = !column.isFuture && (subHabit.dayHasNotes.getOrNull(index) == true)
                val canMutateSubCell = !isSelectionMode && !isPaused && !column.isFuture

                HabitDayCell(
                    itemName = subHabit.name,
                    dateColumn = column,
                    cellState = safeState,
                    hasDailyNote = hasDailyNote,
                    testTag = "subhabit_cell_${parentId}_${subHabit.id}_$index",
                    onClick = when {
                        isSelectionMode -> onToggleParentSelection?.let { cb -> { cb(parentId) } }
                        canMutateSubCell && onSubCellClick != null -> ({ onSubCellClick(parentId, subHabit.id, column.dateIso) })
                        else -> null
                    },
                    onLongClick = if (canMutateSubCell && onSubCellLongClick != null) {
                        { onSubCellLongClick(parentId, subHabit.id, column.dateIso) }
                    } else {
                        null
                    }
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TaskGridRowItem(
    item: HabitGridItem.TaskRow,
    dateColumns: List<HabitsDateColumn>,
    isSelectionMode: Boolean,
    isSelected: Boolean,
    onItemClick: ((String) -> Unit)?,
    onItemLongClick: ((String) -> Unit)?,
    onToggleSelection: ((String) -> Unit)?,
    onTaskCellClick: ((taskId: String, dateIso: String) -> Unit)?,
    onTaskCellLongClick: ((taskId: String, dateIso: String) -> Unit)?,
    onTaskProgressClick: ((String) -> Unit)? = null
) {
    val isCompleted = item.status == TaskQuotaStatus.COMPLETED
    val accentColor = when {
        item.isPaused -> TextDarkMuted
        isCompleted -> NotesTealAccent
        else -> TaskAmberAccent
    }
    val trackColor = if (isCompleted) CompletedCellTint else TaskAmberTrack
    val statusIcon = when (item.status) {
        TaskQuotaStatus.COMPLETED -> Icons.Outlined.CheckCircle
        TaskQuotaStatus.IN_PROGRESS -> Icons.Outlined.Flag
        TaskQuotaStatus.NOT_STARTED -> Icons.Outlined.RadioButtonUnchecked
    }

    val infoClickModifier = when {
        isSelectionMode -> Modifier.combinedClickable(
            role = Role.Checkbox,
            onClick = { onToggleSelection?.invoke(item.id) },
            onLongClick = { onToggleSelection?.invoke(item.id) }
        )
        onItemClick != null || onItemLongClick != null -> Modifier.combinedClickable(
            role = Role.Button,
            onClick = { onItemClick?.invoke(item.id) },
            onLongClick = onItemLongClick?.let { cb -> { cb(item.id) } }
        )
        else -> Modifier
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .heightIn(min = 64.dp)
            .alpha(if (item.isPaused && !isSelected) 0.72f else 1f)
            .testTag("task_row_${item.id}"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .then(infoClickModifier)
                .padding(start = 10.dp, end = 8.dp, top = 8.dp, bottom = 8.dp)
                .testTag("task_info_${item.id}"),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isSelectionMode) {
                Icon(
                    imageVector = if (isSelected) Icons.Default.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                    contentDescription = null,
                    tint = if (isSelected) NotesTealAccent else TextDarkMuted,
                    modifier = Modifier
                        .size(24.dp)
                        .testTag("task_select_indicator_${item.id}")
                )
            } else {
                CompactProgressRing(
                    progress = item.progressFraction,
                    activeColor = accentColor,
                    size = 26.dp,
                    strokeWidth = 2.75.dp,
                    centerIcon = if (item.isPaused) Icons.Outlined.PauseCircle else null
                )
            }

            if (!item.icon.isNullOrBlank()) {
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = item.icon,
                    fontSize = 15.sp,
                    maxLines = 1
                )
            }

            Spacer(modifier = Modifier.width(8.dp))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = item.name,
                    fontSize = 14.sp,
                    lineHeight = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextDarkPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = item.formatCompactSummary(),
                    fontSize = 11.sp,
                    lineHeight = 14.sp,
                    color = TextDarkSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = statusIcon,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(12.dp)
                    )
                    Text(
                        text = item.status.label,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = accentColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("task_status_${item.id}")
                    )
                    Text(
                        text = "· ${item.progressPercent}%",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextDarkMuted,
                        maxLines = 1
                    )
                }
                LinearProgressIndicator(
                    progress = { item.progressFraction },
                    color = accentColor,
                    trackColor = trackColor,
                    strokeCap = StrokeCap.Round,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.5.dp)
                        .clip(RoundedCornerShape(2.dp))
                )
            }
        }

        // Four date cells aligned 1:1 with habit date columns, representing date-scoped task progress
        // without introducing recurring-habit missed-day crosses or streak indicators.
        Row(modifier = Modifier.fillMaxHeight()) {
            dateColumns.forEachIndexed { index, column ->
                val unitsOnDate = item.dailyUnits.getOrElse(index) { 0 }
                val canMutateCell = !isSelectionMode && !item.isPaused && !item.isArchived && !column.isFuture

                TaskDayCell(
                    taskName = item.name,
                    dateColumn = column,
                    unitsOnDate = unitsOnDate,
                    isCompleted = isCompleted,
                    testTag = "task_cell_${item.id}_$index",
                    onClick = when {
                        isSelectionMode -> onToggleSelection?.let { cb -> { cb(item.id) } }
                        canMutateCell && onTaskCellClick != null -> ({ onTaskCellClick(item.id, column.dateIso) })
                        canMutateCell && onTaskProgressClick != null -> ({ onTaskProgressClick(item.id) })
                        else -> null
                    },
                    onLongClick = if (canMutateCell && onTaskCellLongClick != null) {
                        { onTaskCellLongClick(item.id, column.dateIso) }
                    } else if (canMutateCell && onTaskProgressClick != null) {
                        { onTaskProgressClick(item.id) }
                    } else {
                        null
                    }
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TaskDayCell(
    taskName: String,
    dateColumn: HabitsDateColumn,
    unitsOnDate: Int,
    isCompleted: Boolean,
    testTag: String,
    onClick: (() -> Unit)?,
    onLongClick: (() -> Unit)?
) {
    val dateDesc = "${dateColumn.dayOfWeekShort} ${dateColumn.dayNumber}"
    val cellDescription = when {
        dateColumn.isFuture ->
            stringResource(id = R.string.habits_task_cell_future_cd, taskName, dateDesc)
        unitsOnDate != 0 -> {
            val formatted = if (unitsOnDate > 0) "+$unitsOnDate" else "$unitsOnDate"
            stringResource(id = R.string.habits_task_cell_logged_cd, taskName, dateDesc, formatted)
        }
        else ->
            stringResource(id = R.string.habits_task_cell_empty_cd, taskName, dateDesc)
    }

    val cellBg = when {
        dateColumn.isFuture -> Color.Transparent
        unitsOnDate > 0 -> if (isCompleted) CompletedCellTint else TaskCellLoggedTint
        dateColumn.isToday -> TodayColumnTint
        else -> Color.Transparent
    }

    val gestureModifier = if (onClick != null || onLongClick != null) {
        Modifier.combinedClickable(
            role = Role.Button,
            onClick = { onClick?.invoke() },
            onLongClick = onLongClick
        )
    } else {
        Modifier
    }

    Box(
        modifier = Modifier
            .width(DAY_COLUMN_WIDTH)
            .fillMaxHeight()
            .heightIn(min = 48.dp)
            .background(cellBg)
            .then(gestureModifier)
            .semantics(mergeDescendants = true) {
                contentDescription = cellDescription
            }
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .width(0.5.dp)
                .fillMaxHeight()
                .background(GridDividerColor)
        )

        when {
            dateColumn.isFuture -> {
                Text(
                    text = "—",
                    fontSize = 11.sp,
                    color = TextDarkMuted.copy(alpha = 0.35f),
                    maxLines = 1
                )
            }
            unitsOnDate > 0 -> {
                Text(
                    text = "+$unitsOnDate",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (isCompleted) NotesTealAccent else TaskAmberAccent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            unitsOnDate < 0 -> {
                Text(
                    text = "$unitsOnDate",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextDarkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            else -> {
                Box(
                    modifier = Modifier
                        .size(5.dp)
                        .clip(CircleShape)
                        .background(TextDarkMuted.copy(alpha = if (dateColumn.isToday) 0.45f else 0.28f))
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HabitDayCell(
    itemName: String,
    dateColumn: HabitsDateColumn,
    cellState: HabitDayCellState,
    hasDailyNote: Boolean = false,
    testTag: String,
    onClick: (() -> Unit)?,
    onLongClick: (() -> Unit)? = null
) {
    val dateDesc = "${dateColumn.dayOfWeekShort} ${dateColumn.dayNumber}"
    val baseDescription = when (cellState) {
        HabitDayCellState.CompletedCheck ->
            stringResource(id = R.string.habits_cell_completed_cd, itemName, dateDesc)
        HabitDayCellState.MissedPast ->
            stringResource(id = R.string.habits_cell_missed_cd, itemName, dateDesc)
        HabitDayCellState.PendingToday ->
            stringResource(id = R.string.habits_cell_pending_cd, itemName, dateDesc)
        HabitDayCellState.InactiveScheduled ->
            stringResource(id = R.string.habits_cell_inactive_cd, itemName, dateDesc)
        HabitDayCellState.FutureDay ->
            stringResource(id = R.string.habits_cell_future_cd, itemName, dateDesc)
        is HabitDayCellState.MeasurableValue -> if (cellState.meetsTarget) {
            stringResource(
                id = R.string.habits_cell_measurable_met_cd,
                itemName,
                dateDesc,
                cellState.displayValue,
                cellState.comparison.label
            )
        } else {
            stringResource(
                id = R.string.habits_cell_measurable_unmet_cd,
                itemName,
                dateDesc,
                cellState.displayValue,
                cellState.comparison.label
            )
        }
        is HabitDayCellState.CombinationPartial ->
            stringResource(id = R.string.habits_cell_combo_partial_cd, itemName, dateDesc, cellState.percent)
    }
    val hasNoteSuffix = stringResource(id = R.string.habits_cell_has_note_cd)
    val cellDescription = if (hasDailyNote) "$baseDescription, $hasNoteSuffix" else baseDescription

    val cellBg = when {
        cellState is HabitDayCellState.CompletedCheck -> CompletedCellTint
        cellState is HabitDayCellState.MeasurableValue && cellState.meetsTarget -> CompletedCellTint
        dateColumn.isToday -> TodayColumnTint
        else -> Color.Transparent
    }

    val clickModifier = if (onClick != null || onLongClick != null) {
        Modifier.combinedClickable(
            role = Role.Button,
            onClick = { onClick?.invoke() },
            onLongClick = onLongClick
        )
    } else {
        Modifier
    }

    Box(
        modifier = Modifier
            .width(DAY_COLUMN_WIDTH)
            .fillMaxHeight()
            .heightIn(min = 48.dp)
            .background(cellBg)
            .then(clickModifier)
            .semantics(mergeDescendants = true) {
                contentDescription = cellDescription
            }
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .width(0.5.dp)
                .fillMaxHeight()
                .background(GridDividerColor)
        )

        if (hasDailyNote) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 5.dp, end = 5.dp)
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(NotesTealAccent)
                    .testTag("${testTag}_note_dot")
            )
        }

        when (cellState) {
            HabitDayCellState.CompletedCheck -> {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    tint = CompletedCheckGreen,
                    modifier = Modifier.size(20.dp)
                )
            }

            is HabitDayCellState.MeasurableValue -> {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier.padding(horizontal = 2.dp)
                ) {
                    Text(
                        text = cellState.displayValue,
                        fontSize = 12.sp,
                        lineHeight = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (cellState.meetsTarget) CompletedCheckGreen else MeasurableOffTargetAmber,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (cellState.meetsTarget) "✓" else cellState.comparison.symbol,
                        fontSize = 9.sp,
                        lineHeight = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (cellState.meetsTarget) CompletedCheckGreen else MeasurableOffTargetAmber,
                        maxLines = 1
                    )
                }
            }

            is HabitDayCellState.CombinationPartial -> {
                Text(
                    text = "${cellState.percent}%",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = NotesTealAccent,
                    maxLines = 1
                )
            }

            HabitDayCellState.MissedPast -> {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = null,
                    tint = MissedCrossRed,
                    modifier = Modifier.size(16.dp)
                )
            }

            HabitDayCellState.PendingToday -> {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .border(1.5.dp, TextDarkMuted.copy(alpha = 0.5f), CircleShape)
                )
            }

            HabitDayCellState.InactiveScheduled -> {
                Box(
                    modifier = Modifier
                        .size(5.dp)
                        .clip(CircleShape)
                        .background(TextDarkMuted.copy(alpha = 0.35f))
                )
            }

            HabitDayCellState.FutureDay -> {
                Text(
                    text = "—",
                    fontSize = 11.sp,
                    color = TextDarkMuted.copy(alpha = 0.35f),
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun CompactProgressRing(
    progress: Float,
    activeColor: Color,
    size: Dp,
    strokeWidth: Dp,
    centerIcon: ImageVector?
) {
    val clamped = progress.coerceIn(0f, 1f)
    Box(
        modifier = Modifier.size(size),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokePx = strokeWidth.toPx()
            drawArc(
                color = RingTrackColor,
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
            )
            if (clamped > 0f) {
                drawArc(
                    color = activeColor,
                    startAngle = -90f,
                    sweepAngle = 360f * clamped,
                    useCenter = false,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round)
                )
            }
        }
        if (centerIcon != null) {
            Icon(
                imageVector = centerIcon,
                contentDescription = null,
                tint = activeColor,
                modifier = Modifier.size(size * 0.62f)
            )
        }
    }
}

private fun buildHabitSecondarySummary(
    item: HabitGridItem.HabitRow,
    pausedLabel: String
): String {
    val parts = mutableListOf<String>()
    if (item.scheduleSummary.isNotBlank()) {
        parts.add(item.scheduleSummary)
    }
    if (!item.targetSummary.isNullOrBlank()) {
        parts.add(item.targetSummary)
    }
    if (item.tags.isNotEmpty()) {
        parts.add(item.tags.joinToString(" ") { "#$it" })
    }
    if (parts.isEmpty() && item.isPaused) {
        parts.add(pausedLabel)
    }
    return parts.joinToString(" · ")
}

@Composable
private fun HabitsCompactEmptyState(
    onAddClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 28.dp)
            .testTag("habits_empty_state"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = Icons.Outlined.CheckCircle,
            contentDescription = null,
            tint = NotesTealAccent,
            modifier = Modifier.size(36.dp)
        )
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = stringResource(id = R.string.habits_empty_title),
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            color = TextDarkPrimary,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = stringResource(id = R.string.habits_empty_subtitle),
            style = MaterialTheme.typography.bodySmall,
            color = TextDarkSecondary,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(14.dp))
        FilledTonalButton(
            onClick = onAddClick,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier
                .heightIn(min = 48.dp)
                .testTag("habits_empty_add_button")
        ) {
            Icon(
                imageVector = Icons.Default.Add,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = stringResource(id = R.string.habits_empty_add_action),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Clean chooser allowing selection between New Habit and New Task, then honestly
 * disclosing that creation/persistence is planned for the next stage (zero fake saves).
 */
@Composable
fun HabitsAddChooserDialog(
    step: HabitsAddDialogStep,
    onSelectNewHabit: () -> Unit,
    onSelectNewTask: () -> Unit,
    onBackToChooser: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("habits_add_chooser_dialog"),
        title = {
            val titleRes = when (step) {
                HabitsAddDialogStep.CHOOSE_TYPE -> R.string.habits_add_chooser_title
                HabitsAddDialogStep.HABIT_UNAVAILABLE -> R.string.habits_add_habit_unavailable_title
                HabitsAddDialogStep.TASK_UNAVAILABLE -> R.string.habits_add_task_unavailable_title
            }
            Text(text = stringResource(id = titleRes))
        },
        text = {
            when (step) {
                HabitsAddDialogStep.CHOOSE_TYPE -> {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        HabitsAddOptionRow(
                            icon = Icons.Outlined.Repeat,
                            tint = SkyBluePrimary,
                            bg = SkyBlueLight,
                            title = stringResource(id = R.string.habits_add_option_habit_title),
                            subtitle = stringResource(id = R.string.habits_add_option_habit_desc),
                            testTag = "habits_choose_new_habit",
                            onClick = onSelectNewHabit
                        )
                        HabitsAddOptionRow(
                            icon = Icons.Outlined.Flag,
                            tint = TaskAmberAccent,
                            bg = TaskAmberTrack,
                            title = stringResource(id = R.string.habits_add_option_task_title),
                            subtitle = stringResource(id = R.string.habits_add_option_task_desc),
                            testTag = "habits_choose_new_task",
                            onClick = onSelectNewTask
                        )
                    }
                }

                HabitsAddDialogStep.HABIT_UNAVAILABLE -> {
                    Text(
                        text = stringResource(id = R.string.habits_add_habit_unavailable_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextDarkSecondary
                    )
                }

                HabitsAddDialogStep.TASK_UNAVAILABLE -> {
                    Text(
                        text = stringResource(id = R.string.habits_add_task_unavailable_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextDarkSecondary
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("habits_add_dismiss_button")
            ) {
                val labelRes = if (step == HabitsAddDialogStep.CHOOSE_TYPE) {
                    R.string.notes_action_cancel
                } else {
                    R.string.notes_action_ok
                }
                Text(text = stringResource(id = labelRes))
            }
        },
        dismissButton = if (step != HabitsAddDialogStep.CHOOSE_TYPE) {
            {
                TextButton(
                    onClick = onBackToChooser,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("habits_add_back_button")
                ) {
                    Text(text = stringResource(id = R.string.habits_action_back))
                }
            }
        } else {
            null
        }
    )
}

@Composable
private fun HabitsAddOptionRow(
    icon: ImageVector,
    tint: Color,
    bg: Color,
    title: String,
    subtitle: String,
    testTag: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = SurfaceOffWhite,
        border = BorderStroke(1.dp, SurfaceBorderLight),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(bg),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(20.dp)
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = TextDarkPrimary
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextDarkSecondary
                )
            }
        }
    }
}

// Isolated Compose @Preview fixtures ONLY — never referenced by production user state.
private object HabitsGridPreviewOnlySamples {
    val dates = listOf(
        HabitsDateColumn("2026-11-28", "SAT", "28", isToday = true),
        HabitsDateColumn("2026-11-27", "FRI", "27", isToday = false),
        HabitsDateColumn("2026-11-26", "THU", "26", isToday = false),
        HabitsDateColumn("2026-11-25", "WED", "25", isToday = false)
    )

    val items: List<HabitGridItem> = listOf(
        HabitGridItem.HabitRow(
            id = "prev_yesno",
            name = "Morning Walk",
            icon = "🚶",
            kind = HabitKind.YES_NO,
            scheduleSummary = "Daily",
            tags = listOf("health"),
            progressFraction = 0.75f,
            dayCells = listOf(
                HabitDayCellState.CompletedCheck,
                HabitDayCellState.CompletedCheck,
                HabitDayCellState.MissedPast,
                HabitDayCellState.CompletedCheck
            )
        ),
        HabitGridItem.HabitRow(
            id = "prev_measurable",
            name = "Drink Water",
            icon = "💧",
            kind = HabitKind.MEASURABLE,
            scheduleSummary = "Daily",
            targetSummary = HabitTargetComparison.AT_LEAST.formatCompactRule(8.0, "glasses"),
            targetComparison = HabitTargetComparison.AT_LEAST,
            progressFraction = 0.625f,
            dayCells = listOf(
                HabitDayCellState.MeasurableValue(5.0, "5", false, HabitTargetComparison.AT_LEAST),
                HabitDayCellState.MeasurableValue(8.0, "8", true, HabitTargetComparison.AT_LEAST),
                HabitDayCellState.MeasurableValue(9.0, "9", true, HabitTargetComparison.AT_LEAST),
                HabitDayCellState.MissedPast
            )
        ),
        HabitGridItem.HabitRow(
            id = "prev_combo",
            name = "Evening Wind-Down",
            icon = "🌙",
            kind = HabitKind.COMBINATION,
            scheduleSummary = "Mon, Wed, Fri",
            progressFraction = 0.5f,
            dayCells = listOf(
                HabitDayCellState.CombinationPartial(50),
                HabitDayCellState.CompletedCheck,
                HabitDayCellState.InactiveScheduled,
                HabitDayCellState.CompletedCheck
            ),
            subHabits = listOf(
                SubHabitGridRow(
                    id = "sub_read",
                    name = "Read 20 min",
                    kind = HabitKind.MEASURABLE,
                    targetLabel = "≥ 20 min",
                    progressFraction = 1f,
                    dayCells = listOf(
                        HabitDayCellState.MeasurableValue(25.0, "25", true, HabitTargetComparison.AT_LEAST),
                        HabitDayCellState.MeasurableValue(20.0, "20", true, HabitTargetComparison.AT_LEAST),
                        HabitDayCellState.InactiveScheduled,
                        HabitDayCellState.MeasurableValue(30.0, "30", true, HabitTargetComparison.AT_LEAST)
                    )
                ),
                SubHabitGridRow(
                    id = "sub_stretch",
                    name = "Stretch",
                    kind = HabitKind.YES_NO,
                    progressFraction = 0f,
                    dayCells = listOf(
                        HabitDayCellState.PendingToday,
                        HabitDayCellState.CompletedCheck,
                        HabitDayCellState.InactiveScheduled,
                        HabitDayCellState.CompletedCheck
                    )
                )
            )
        ),
        HabitGridItem.TaskRow(
            id = "prev_task_chapters",
            name = "Read 12 Chapters",
            icon = "📘",
            completedUnits = 7,
            totalQuota = 12,
            unitLabel = "chapters",
            deadlineLabel = "Due in 9 days",
            status = TaskQuotaStatus.IN_PROGRESS
        )
    )
}

@Preview(showBackground = true, widthDp = 360, heightDp = 640)
@Composable
private fun HabitsUnifiedGridPopulatedPreview() {
    MyApplicationTheme {
        HabitsTabScreen(
            items = HabitsGridPreviewOnlySamples.items,
            dateColumns = HabitsGridPreviewOnlySamples.dates,
            expandedCombinationIds = setOf("prev_combo")
        )
    }
}

@Preview(showBackground = true, widthDp = 320, heightDp = 600)
@Composable
private fun HabitsUnifiedGridEmptySmallPreview() {
    MyApplicationTheme {
        HabitsTabScreen(
            items = emptyList(),
            dateColumns = HabitsGridPreviewOnlySamples.dates
        )
    }
}
