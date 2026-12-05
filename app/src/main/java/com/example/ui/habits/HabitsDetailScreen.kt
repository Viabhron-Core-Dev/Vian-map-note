package com.example.ui.habits

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.habits.DailyTrendPoint
import com.example.data.habits.EvaluatedHabitDay
import com.example.data.habits.HabitAnalyticsSummary
import com.example.data.habits.HabitDayOutcome
import com.example.data.habits.HabitItemModel
import com.example.data.habits.HabitLocalCalendar
import com.example.data.habits.HabitMode
import com.example.data.habits.HabitStatus
import com.example.data.habits.MeasurableChartPoint
import com.example.data.habits.StatsPeriod
import com.example.data.habits.SubHabitAnalyticsSummary
import com.example.data.habits.TaskAnalyticsSummary
import com.example.data.habits.TaskProgressChartPoint
import com.example.data.habits.TaskProgressLogModel
import com.example.data.habits.WeeklyTrendPoint
import com.example.ui.notes.NotesTealAccent
import com.example.ui.theme.SkyBluePrimary
import com.example.ui.theme.SurfaceBorderLight
import com.example.ui.theme.SurfaceOffWhite
import com.example.ui.theme.SurfaceWhite
import com.example.ui.theme.TextDarkMuted
import com.example.ui.theme.TextDarkPrimary
import com.example.ui.theme.TextDarkSecondary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val DetailCompletedGreen = Color(0xFF16A34A)
private val DetailMissedRed = Color(0xFFDC2626)
private val DetailAmber = Color(0xFFD97706)
private val DetailAmberTrack = Color(0xFFFEF3C7)
private val DetailTrackGray = Color(0xFFE2E8F0)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HabitsDetailScreen(
    item: HabitItemModel,
    todayIso: String,
    selectedPeriod: StatsPeriod,
    habitAnalytics: HabitAnalyticsSummary?,
    taskAnalytics: TaskAnalyticsSummary?,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onArchive: () -> Unit,
    onRestore: () -> Unit,
    onDeleteRequest: () -> Unit,
    onSelectPeriod: (StatsPeriod) -> Unit,
    onHabitDateAction: (dateIso: String) -> Unit,
    onSubHabitDateAction: (subHabitId: String, dateIso: String) -> Unit,
    onOpenHabitDailyNote: ((dateIso: String) -> Unit)? = null,
    onLogTaskProgress: () -> Unit,
    modifier: Modifier = Modifier
) {
    var overflowExpanded by remember { mutableStateOf(false) }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag("habits_detail_screen"),
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = SurfaceWhite,
                    titleContentColor = TextDarkPrimary
                ),
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("habits_detail_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(id = R.string.habits_detail_back_cd)
                        )
                    }
                },
                title = {
                    val titleText = if (!item.icon.isNullOrBlank()) "${item.icon} ${item.name}" else item.name
                    Text(
                        text = titleText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("habits_detail_title")
                    )
                },
                actions = {
                    IconButton(
                        onClick = onEdit,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("habits_detail_edit_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Edit,
                            contentDescription = stringResource(id = R.string.habits_action_edit)
                        )
                    }
                    if (item.status == HabitStatus.ACTIVE) {
                        IconButton(
                            onClick = onPause,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("habits_detail_pause_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Pause,
                                contentDescription = stringResource(id = R.string.habits_action_pause)
                            )
                        }
                    } else if (item.status == HabitStatus.PAUSED) {
                        IconButton(
                            onClick = onResume,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("habits_detail_resume_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = stringResource(id = R.string.habits_action_resume)
                            )
                        }
                    }
                    Box {
                        IconButton(
                            onClick = { overflowExpanded = true },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("habits_detail_overflow_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.MoreVert,
                                contentDescription = stringResource(id = R.string.notes_more_options_cd)
                            )
                        }
                        DropdownMenu(
                            expanded = overflowExpanded,
                            onDismissRequest = { overflowExpanded = false }
                        ) {
                            if (item.status == HabitStatus.ARCHIVED) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(id = R.string.habits_action_restore)) },
                                    leadingIcon = { Icon(Icons.Outlined.Restore, contentDescription = null) },
                                    onClick = {
                                        overflowExpanded = false
                                        onRestore()
                                    },
                                    modifier = Modifier.testTag("habits_detail_menu_restore")
                                )
                            } else {
                                DropdownMenuItem(
                                    text = { Text(stringResource(id = R.string.habits_action_archive)) },
                                    leadingIcon = { Icon(Icons.Outlined.Archive, contentDescription = null) },
                                    onClick = {
                                        overflowExpanded = false
                                        onArchive()
                                    },
                                    modifier = Modifier.testTag("habits_detail_menu_archive")
                                )
                            }
                            DropdownMenuItem(
                                text = { Text(stringResource(id = R.string.notes_action_delete)) },
                                leadingIcon = { Icon(Icons.Default.DeleteOutline, contentDescription = null) },
                                onClick = {
                                    overflowExpanded = false
                                    onDeleteRequest()
                                },
                                modifier = Modifier.testTag("habits_detail_menu_delete")
                            )
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        if (item.mode == HabitMode.TASK && taskAnalytics != null) {
            TaskDetailContent(
                item = item,
                analytics = taskAnalytics,
                onLogProgress = onLogTaskProgress,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .consumeWindowInsets(innerPadding)
            )
        } else if (habitAnalytics != null) {
            HabitDetailContent(
                item = item,
                todayIso = todayIso,
                selectedPeriod = selectedPeriod,
                analytics = habitAnalytics,
                onSelectPeriod = onSelectPeriod,
                onHabitDateAction = onHabitDateAction,
                onSubHabitDateAction = onSubHabitDateAction,
                onOpenHabitDailyNote = onOpenHabitDailyNote,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .consumeWindowInsets(innerPadding)
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HabitDetailContent(
    item: HabitItemModel,
    todayIso: String,
    selectedPeriod: StatsPeriod,
    analytics: HabitAnalyticsSummary,
    onSelectPeriod: (StatsPeriod) -> Unit,
    onHabitDateAction: (String) -> Unit,
    onSubHabitDateAction: (String, String) -> Unit,
    onOpenHabitDailyNote: ((dateIso: String) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier
            .background(SurfaceWhite)
            .testTag("habit_detail_list"),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "header_summary") {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = SurfaceOffWhite,
                border = BorderStroke(1.dp, SurfaceBorderLight),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val kindLabel = when (item.kind) {
                            HabitKind.YES_NO -> stringResource(id = R.string.habits_kind_yes_no)
                            HabitKind.MEASURABLE -> stringResource(id = R.string.habits_kind_measurable)
                            HabitKind.COMBINATION -> stringResource(id = R.string.habits_kind_combination)
                        }
                        DetailMetaTag(text = kindLabel, bg = SkyBluePrimary.copy(alpha = 0.12f), fg = SkyBluePrimary)
                        DetailMetaTag(
                            text = item.status.label,
                            bg = when (item.status) {
                                HabitStatus.ACTIVE -> DetailCompletedGreen.copy(alpha = 0.12f)
                                HabitStatus.PAUSED -> DetailAmberTrack
                                HabitStatus.ARCHIVED -> DetailTrackGray
                            },
                            fg = when (item.status) {
                                HabitStatus.ACTIVE -> DetailCompletedGreen
                                HabitStatus.PAUSED -> DetailAmber
                                HabitStatus.ARCHIVED -> TextDarkSecondary
                            }
                        )
                        DetailMetaTag(text = item.schedule.formatCompactSummary(), bg = DetailTrackGray, fg = TextDarkPrimary)
                        item.measurable?.let { m ->
                            DetailMetaTag(text = m.formatCompactRule(), bg = SkyBluePrimary.copy(alpha = 0.10f), fg = SkyBluePrimary)
                        }
                    }

                    if (analytics.currentWeekTargetDays != null) {
                        Text(
                            text = stringResource(
                                id = R.string.habits_detail_weekly_progress_line,
                                analytics.currentWeekCompletedDays,
                                analytics.currentWeekTargetDays
                            ),
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = NotesTealAccent,
                            modifier = Modifier.testTag("habit_detail_weekly_progress")
                        )
                    }

                    if (item.notes.isNotBlank()) {
                        Text(
                            text = item.notes,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextDarkSecondary
                        )
                    }

                    if (item.status == HabitStatus.ACTIVE && item.kind != HabitKind.COMBINATION) {
                        FilledTonalButton(
                            onClick = { onHabitDateAction(todayIso) },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("habit_detail_log_today_button")
                        ) {
                            Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (item.kind == HabitKind.MEASURABLE) {
                                    stringResource(id = R.string.habits_detail_log_today_value)
                                } else {
                                    stringResource(id = R.string.habits_detail_toggle_today)
                                }
                            )
                        }
                    }
                }
            }
        }

        item(key = "stats_kpis") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = stringResource(id = R.string.habits_detail_stats_heading),
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = TextDarkPrimary
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        StatsPeriod.entries.forEach { period ->
                            FilterChip(
                                selected = selectedPeriod == period,
                                onClick = { onSelectPeriod(period) },
                                label = { Text(period.label, fontSize = 11.sp) },
                                modifier = Modifier.testTag("stats_period_${period.label.lowercase()}")
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    StatKpiCard(
                        label = stringResource(id = R.string.habits_stat_current_streak),
                        value = analytics.streak.unit.format(analytics.streak.currentStreak),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("habit_stat_current_streak")
                    )
                    StatKpiCard(
                        label = stringResource(id = R.string.habits_stat_longest_streak),
                        value = analytics.streak.unit.format(analytics.streak.longestStreak),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("habit_stat_longest_streak")
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val ratePct = analytics.completionRate.percentage
                    StatKpiCard(
                        label = stringResource(id = R.string.habits_stat_completion_rate),
                        value = if (ratePct != null) {
                            "$ratePct%"
                        } else {
                            stringResource(id = R.string.habits_stat_insufficient_history)
                        },
                        subtitle = if (ratePct != null) {
                            "${analytics.completionRate.completedCount}/${analytics.completionRate.eligibleCount} ${analytics.completionRate.unitLabel}"
                        } else {
                            null
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("habit_stat_completion_rate")
                    )
                    StatKpiCard(
                        label = stringResource(id = R.string.habits_stat_total_completions),
                        value = analytics.totalCompletions.toString(),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("habit_stat_total_completions")
                    )
                }
            }
        }

        item(key = "daily_trend_chart") {
            DailyTrendChartCard(points = analytics.dailyTrend)
        }

        item(key = "weekly_trend_chart") {
            WeeklyTrendChartCard(points = analytics.weeklyTrend)
        }

        if (item.kind == HabitKind.MEASURABLE && analytics.measurableSeries.isNotEmpty()) {
            item(key = "measurable_chart") {
                MeasurableChartCard(points = analytics.measurableSeries)
            }
        }

        if (item.kind == HabitKind.COMBINATION && analytics.subHabitStats.isNotEmpty()) {
            item(key = "combo_breakdown_heading") {
                Text(
                    text = stringResource(id = R.string.habits_detail_subhabits_heading),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = TextDarkPrimary
                )
            }
            items(analytics.subHabitStats, key = { "substat_${it.subHabitId}" }) { sub ->
                SubHabitStatRowCard(
                    sub = sub,
                    canLogToday = item.status == HabitStatus.ACTIVE && sub.status == HabitStatus.ACTIVE,
                    onLogToday = { onSubHabitDateAction(sub.subHabitId, todayIso) }
                )
            }
        }

        item(key = "history_heading") {
            Text(
                text = stringResource(id = R.string.habits_detail_history_heading),
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = TextDarkPrimary
            )
        }

        if (analytics.historyEntries.isEmpty()) {
            item(key = "history_empty") {
                Text(
                    text = stringResource(id = R.string.habits_detail_history_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextDarkSecondary
                )
            }
        } else {
            items(analytics.historyEntries, key = { "hist_${it.dateIso}" }) { entry ->
                val canInteract = item.status == HabitStatus.ACTIVE &&
                    item.kind != HabitKind.COMBINATION &&
                    entry.outcome != HabitDayOutcome.FUTURE &&
                    entry.statusOnDate == HabitStatus.ACTIVE
                val canEditNote = canInteract &&
                    onOpenHabitDailyNote != null &&
                    (item.kind == HabitKind.YES_NO || entry.dailyNote.isNotBlank())
                HabitHistoryRow(
                    entry = entry,
                    canInteract = canInteract,
                    onClick = { onHabitDateAction(entry.dateIso) },
                    onEditNote = if (canEditNote) {
                        { onOpenHabitDailyNote?.invoke(entry.dateIso) }
                    } else {
                        null
                    }
                )
                HorizontalDivider(thickness = 0.5.dp, color = DetailTrackGray)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TaskDetailContent(
    item: HabitItemModel,
    analytics: TaskAnalyticsSummary,
    onLogProgress: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accent = if (analytics.status == TaskQuotaStatus.COMPLETED) NotesTealAccent else DetailAmber
    val unitSuffix = if (analytics.unitLabel.isBlank()) "" else " ${analytics.unitLabel}"

    LazyColumn(
        modifier = modifier
            .background(SurfaceWhite)
            .testTag("task_detail_list"),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "task_summary") {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = SurfaceOffWhite,
                border = BorderStroke(1.dp, SurfaceBorderLight),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        DetailMetaTag(
                            text = stringResource(id = R.string.habits_mode_task_badge),
                            bg = DetailAmberTrack,
                            fg = DetailAmber
                        )
                        DetailMetaTag(
                            text = analytics.status.label,
                            bg = accent.copy(alpha = 0.14f),
                            fg = accent
                        )
                        if (item.status != HabitStatus.ACTIVE) {
                            DetailMetaTag(text = item.status.label, bg = DetailTrackGray, fg = TextDarkSecondary)
                        }
                        analytics.deadlineLabel?.let { dl ->
                            DetailMetaTag(
                                text = dl,
                                bg = if (analytics.isOverdue) DetailMissedRed.copy(alpha = 0.12f) else DetailTrackGray,
                                fg = if (analytics.isOverdue) DetailMissedRed else TextDarkPrimary
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Bottom
                    ) {
                        Text(
                            text = "${analytics.completedUnits} / ${analytics.totalQuota}$unitSuffix",
                            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                            color = TextDarkPrimary,
                            modifier = Modifier.testTag("task_detail_quota_text")
                        )
                        Text(
                            text = "${(analytics.progressFraction * 100f).toInt()}%",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = accent
                        )
                    }

                    LinearProgressIndicator(
                        progress = { analytics.progressFraction },
                        color = accent,
                        trackColor = DetailAmberTrack,
                        strokeCap = StrokeCap.Round,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(RoundedCornerShape(4.dp))
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        StatKpiCard(
                            label = stringResource(id = R.string.habits_task_stat_remaining),
                            value = "${analytics.remainingUnits}$unitSuffix",
                            modifier = Modifier
                                .weight(1f)
                                .testTag("task_stat_remaining")
                        )
                        val completedDateText = analytics.completedAtEpochMs?.let { ts ->
                            SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(Date(ts))
                        } ?: "—"
                        StatKpiCard(
                            label = stringResource(id = R.string.habits_task_stat_completed_on),
                            value = completedDateText,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("task_stat_completed_date")
                        )
                    }

                    if (item.notes.isNotBlank()) {
                        Text(
                            text = item.notes,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextDarkSecondary
                        )
                    }

                    if (item.status == HabitStatus.ACTIVE) {
                        FilledTonalButton(
                            onClick = onLogProgress,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("task_detail_log_progress_button")
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(id = R.string.habits_task_log_progress_action))
                        }
                    }
                }
            }
        }

        if (analytics.progressSeries.isNotEmpty()) {
            item(key = "task_chart") {
                TaskProgressChartCard(
                    points = analytics.progressSeries,
                    totalQuota = analytics.totalQuota,
                    unitLabel = analytics.unitLabel
                )
            }
        }

        item(key = "task_logs_heading") {
            Text(
                text = stringResource(id = R.string.habits_task_logs_heading),
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = TextDarkPrimary
            )
        }

        if (analytics.logsNewestFirst.isEmpty()) {
            item(key = "task_logs_empty") {
                Text(
                    text = stringResource(id = R.string.habits_task_logs_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextDarkSecondary
                )
            }
        } else {
            items(analytics.logsNewestFirst, key = { "tlog_${it.id}" }) { log ->
                TaskLogHistoryRow(log = log, totalQuota = analytics.totalQuota, unitLabel = analytics.unitLabel)
                HorizontalDivider(thickness = 0.5.dp, color = DetailTrackGray)
            }
        }
    }
}

@Composable
private fun DailyTrendChartCard(points: List<DailyTrendPoint>) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = SurfaceOffWhite,
        border = BorderStroke(1.dp, SurfaceBorderLight),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("habit_daily_trend_chart")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = stringResource(id = R.string.habits_chart_daily_trend_title),
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = TextDarkPrimary
            )
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(84.dp)
            ) {
                if (points.isEmpty()) return@Canvas
                val slotWidth = size.width / points.size.toFloat()
                val barWidth = (slotWidth * 0.58f).coerceAtLeast(4f)
                val maxHeight = size.height - 6f

                points.forEachIndexed { index, pt ->
                    val left = index * slotWidth + (slotWidth - barWidth) / 2f
                    val color = when (pt.outcome) {
                        HabitDayOutcome.COMPLETED -> DetailCompletedGreen
                        HabitDayOutcome.COMBINATION_PARTIAL -> NotesTealAccent
                        HabitDayOutcome.LOGGED_UNMET -> DetailAmber
                        HabitDayOutcome.MISSED -> DetailMissedRed.copy(alpha = 0.45f)
                        else -> DetailTrackGray
                    }
                    val barHeight = when (pt.outcome) {
                        HabitDayOutcome.COMPLETED -> maxHeight
                        HabitDayOutcome.COMBINATION_PARTIAL -> (maxHeight * pt.fraction).coerceAtLeast(10f)
                        HabitDayOutcome.LOGGED_UNMET -> maxHeight * 0.45f
                        HabitDayOutcome.MISSED -> 10f
                        else -> 5f
                    }
                    drawRoundRect(
                        color = color,
                        topLeft = Offset(left, size.height - barHeight),
                        size = Size(barWidth, barHeight),
                        cornerRadius = CornerRadius(4f, 4f)
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = points.firstOrNull()?.let { HabitLocalCalendar.formatShortDisplayDate(it.dateIso) }.orEmpty(),
                    fontSize = 10.sp,
                    color = TextDarkMuted
                )
                Text(
                    text = points.lastOrNull()?.let { HabitLocalCalendar.formatShortDisplayDate(it.dateIso) }.orEmpty(),
                    fontSize = 10.sp,
                    color = TextDarkMuted
                )
            }
        }
    }
}

@Composable
private fun WeeklyTrendChartCard(points: List<WeeklyTrendPoint>) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = SurfaceOffWhite,
        border = BorderStroke(1.dp, SurfaceBorderLight),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("habit_weekly_trend_chart")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = stringResource(id = R.string.habits_chart_weekly_trend_title),
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = TextDarkPrimary
            )
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(84.dp)
            ) {
                if (points.isEmpty()) return@Canvas
                val maxVal = points.maxOf { maxOf(it.completedDays, it.targetDays, 1) }.toFloat()
                val slotWidth = size.width / points.size.toFloat()
                val barWidth = (slotWidth * 0.52f).coerceAtLeast(8f)
                val maxHeight = size.height - 6f

                points.forEachIndexed { index, pt ->
                    val left = index * slotWidth + (slotWidth - barWidth) / 2f
                    val trackHeight = (pt.targetDays.toFloat() / maxVal) * maxHeight
                    drawRoundRect(
                        color = DetailTrackGray,
                        topLeft = Offset(left, size.height - trackHeight),
                        size = Size(barWidth, trackHeight.coerceAtLeast(4f)),
                        cornerRadius = CornerRadius(4f, 4f)
                    )
                    val filledHeight = (pt.completedDays.toFloat() / maxVal) * maxHeight
                    if (filledHeight > 0f) {
                        drawRoundRect(
                            color = if (pt.isMet) DetailCompletedGreen else SkyBluePrimary,
                            topLeft = Offset(left, size.height - filledHeight),
                            size = Size(barWidth, filledHeight.coerceAtLeast(4f)),
                            cornerRadius = CornerRadius(4f, 4f)
                        )
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                points.forEach { pt ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = "${pt.completedDays}/${pt.targetDays}",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (pt.isMet) DetailCompletedGreen else TextDarkSecondary
                        )
                        Text(
                            text = pt.label,
                            fontSize = 9.sp,
                            color = TextDarkMuted
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MeasurableChartCard(points: List<MeasurableChartPoint>) {
    val latestTarget = points.lastOrNull()?.targetValue
    val latestUnit = points.lastOrNull()?.unit.orEmpty()
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = SurfaceOffWhite,
        border = BorderStroke(1.dp, SurfaceBorderLight),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("habit_measurable_chart")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = stringResource(id = R.string.habits_chart_measurable_title),
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = TextDarkPrimary
            )
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(92.dp)
            ) {
                if (points.isEmpty()) return@Canvas
                val maxVal = maxOf(
                    points.maxOf { it.value },
                    latestTarget ?: 0.0,
                    1.0
                ).toFloat()
                val slotWidth = size.width / points.size.toFloat()
                val barWidth = (slotWidth * 0.55f).coerceAtLeast(6f)
                val maxHeight = size.height - 8f

                points.forEachIndexed { index, pt ->
                    val left = index * slotWidth + (slotWidth - barWidth) / 2f
                    val h = ((pt.value.toFloat() / maxVal) * maxHeight).coerceAtLeast(4f)
                    drawRoundRect(
                        color = if (pt.meetsTarget) DetailCompletedGreen else DetailAmber,
                        topLeft = Offset(left, size.height - h),
                        size = Size(barWidth, h),
                        cornerRadius = CornerRadius(4f, 4f)
                    )
                }

                if (latestTarget != null && latestTarget > 0.0) {
                    val y = size.height - ((latestTarget.toFloat() / maxVal) * maxHeight)
                    drawLine(
                        color = SkyBluePrimary,
                        start = Offset(0f, y),
                        end = Offset(size.width, y),
                        strokeWidth = 2.5f,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 6f))
                    )
                }
            }
            if (latestTarget != null) {
                val suffix = if (latestUnit.isBlank()) "" else " $latestUnit"
                Text(
                    text = stringResource(
                        id = R.string.habits_chart_target_line_caption,
                        formatHabitNumber(latestTarget) + suffix
                    ),
                    fontSize = 11.sp,
                    color = SkyBluePrimary
                )
            }
        }
    }
}

@Composable
private fun TaskProgressChartCard(
    points: List<TaskProgressChartPoint>,
    totalQuota: Int,
    unitLabel: String
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = SurfaceOffWhite,
        border = BorderStroke(1.dp, SurfaceBorderLight),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("task_progress_chart")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = stringResource(id = R.string.habits_chart_task_progress_title),
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = TextDarkPrimary
            )
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(92.dp)
            ) {
                if (points.isEmpty()) return@Canvas
                val maxY = maxOf(totalQuota, points.maxOf { it.cumulativeUnits }, 1).toFloat()
                val usableHeight = size.height - 12f
                val stepX = if (points.size <= 1) 0f else size.width / (points.size - 1).toFloat()

                // Quota ceiling dashed line
                val quotaY = size.height - ((totalQuota.toFloat() / maxY) * usableHeight)
                drawLine(
                    color = NotesTealAccent.copy(alpha = 0.7f),
                    start = Offset(0f, quotaY),
                    end = Offset(size.width, quotaY),
                    strokeWidth = 2f,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f))
                )

                val path = Path()
                points.forEachIndexed { index, pt ->
                    val x = if (points.size == 1) size.width / 2f else index * stepX
                    val y = size.height - ((pt.cumulativeUnits.toFloat() / maxY) * usableHeight)
                    if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                if (points.size > 1) {
                    drawPath(
                        path = path,
                        color = DetailAmber,
                        style = Stroke(width = 4f, cap = StrokeCap.Round)
                    )
                }
                points.forEachIndexed { index, pt ->
                    val x = if (points.size == 1) size.width / 2f else index * stepX
                    val y = size.height - ((pt.cumulativeUnits.toFloat() / maxY) * usableHeight)
                    drawCircle(color = DetailAmber, radius = 6f, center = Offset(x, y))
                }
            }
            val suffix = if (unitLabel.isBlank()) "" else " $unitLabel"
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(text = points.firstOrNull()?.shortLabel.orEmpty(), fontSize = 10.sp, color = TextDarkMuted)
                Text(text = "Goal: $totalQuota$suffix", fontSize = 10.sp, color = NotesTealAccent)
                Text(text = points.lastOrNull()?.shortLabel.orEmpty(), fontSize = 10.sp, color = TextDarkMuted)
            }
        }
    }
}

@Composable
private fun SubHabitStatRowCard(
    sub: SubHabitAnalyticsSummary,
    canLogToday: Boolean,
    onLogToday: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = SurfaceOffWhite,
        border = BorderStroke(1.dp, SurfaceBorderLight),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("detail_subhabit_stat_${sub.subHabitId}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = sub.name,
                    fontWeight = FontWeight.SemiBold,
                    color = TextDarkPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val rateStr = sub.completionPercent?.let { "$it% (${sub.completedCount}/${sub.eligibleCount})" }
                    ?: stringResource(id = R.string.habits_stat_insufficient_history)
                Text(
                    text = listOfNotNull(
                        sub.targetLabel,
                        "Streak: ${sub.streakUnit.format(sub.currentStreak)}",
                        rateStr
                    ).joinToString(" · "),
                    fontSize = 11.sp,
                    color = TextDarkSecondary
                )
            }
            if (canLogToday) {
                FilledTonalButton(
                    onClick = onLogToday,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("detail_subhabit_log_${sub.subHabitId}")
                ) {
                    Text(stringResource(id = R.string.habits_action_log))
                }
            }
        }
    }
}

@Composable
private fun HabitHistoryRow(
    entry: EvaluatedHabitDay,
    canInteract: Boolean,
    onClick: () -> Unit,
    onEditNote: (() -> Unit)? = null
) {
    val (statusLabel, badgeColor) = when (entry.outcome) {
        HabitDayOutcome.COMPLETED -> stringResource(id = R.string.habits_outcome_completed) to DetailCompletedGreen
        HabitDayOutcome.LOGGED_UNMET -> stringResource(id = R.string.habits_outcome_logged_unmet) to DetailAmber
        HabitDayOutcome.COMBINATION_PARTIAL -> "${entry.combinationPercent ?: 0}%" to NotesTealAccent
        HabitDayOutcome.MISSED -> stringResource(id = R.string.habits_outcome_missed) to DetailMissedRed
        HabitDayOutcome.PENDING_TODAY -> stringResource(id = R.string.habits_outcome_pending_today) to SkyBluePrimary
        HabitDayOutcome.WEEKLY_OPEN -> stringResource(id = R.string.habits_outcome_weekly_open) to TextDarkMuted
        HabitDayOutcome.NOT_SCHEDULED -> stringResource(id = R.string.habits_outcome_not_scheduled) to TextDarkMuted
        HabitDayOutcome.PAUSED -> stringResource(id = R.string.habits_paused_label) to TextDarkMuted
        HabitDayOutcome.ARCHIVED -> stringResource(id = R.string.habits_outcome_archived) to TextDarkMuted
        HabitDayOutcome.FUTURE -> stringResource(id = R.string.habits_outcome_future) to TextDarkMuted
        HabitDayOutcome.BEFORE_CREATION -> "" to TextDarkMuted
    }

    val clickMod = if (canInteract) Modifier.clickable(onClick = onClick) else Modifier

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(clickMod)
            .padding(vertical = 8.dp, horizontal = 4.dp)
            .testTag("habit_history_row_${entry.dateIso}"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(badgeColor)
        )
        Spacer(Modifier.width(10.dp))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = entry.dateIso,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = TextDarkPrimary
            )
            val detailParts = buildList {
                if (entry.recordedValue != null) {
                    val unitSuffix = if (entry.recordedUnit.isBlank()) "" else " ${entry.recordedUnit}"
                    add("Logged ${formatHabitNumber(entry.recordedValue)}$unitSuffix")
                }
                entry.measurableOnDate?.let { m ->
                    add("Target: ${m.formatCompactRule()}")
                }
                add(entry.scheduleOnDate.formatCompactSummary())
            }
            Text(
                text = detailParts.joinToString(" · "),
                fontSize = 11.sp,
                color = TextDarkSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (entry.dailyNote.isNotBlank()) {
                Row(
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(SurfaceOffWhite)
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                        .testTag("habit_history_note_${entry.dateIso}")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.EditNote,
                        contentDescription = null,
                        tint = NotesTealAccent,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = entry.dailyNote,
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        color = TextDarkPrimary
                    )
                }
            }
        }
        Spacer(Modifier.width(8.dp))
        Text(
            text = statusLabel,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = badgeColor
        )
        if (onEditNote != null) {
            IconButton(
                onClick = onEditNote,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("habit_history_note_button_${entry.dateIso}")
            ) {
                Icon(
                    imageVector = Icons.Outlined.EditNote,
                    contentDescription = stringResource(id = R.string.habits_daily_note_edit_cd, entry.dateIso),
                    tint = if (entry.dailyNote.isNotBlank()) NotesTealAccent else TextDarkMuted,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
private fun TaskLogHistoryRow(
    log: TaskProgressLogModel,
    totalQuota: Int,
    unitLabel: String
) {
    val sign = if (log.deltaUnits > 0) "+${log.deltaUnits}" else "${log.deltaUnits}"
    val suffix = if (unitLabel.isBlank()) "" else " $unitLabel"
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp, horizontal = 4.dp)
            .testTag("task_log_row_${log.id}"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = log.dateIso,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = TextDarkPrimary
            )
            if (log.note.isNotBlank()) {
                Text(
                    text = log.note,
                    fontSize = 12.sp,
                    color = TextDarkSecondary
                )
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = "$sign$suffix",
                fontWeight = FontWeight.Bold,
                color = if (log.deltaUnits > 0) DetailCompletedGreen else DetailMissedRed
            )
            Text(
                text = "Total: ${log.resultingTotalUnits} / $totalQuota",
                fontSize = 11.sp,
                color = TextDarkMuted
            )
        }
    }
}

@Composable
private fun StatKpiCard(
    label: String,
    value: String,
    subtitle: String? = null,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = SurfaceOffWhite,
        border = BorderStroke(1.dp, SurfaceBorderLight),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(text = label, fontSize = 11.sp, color = TextDarkMuted)
            Text(
                text = value,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = TextDarkPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Text(text = subtitle, fontSize = 10.sp, color = TextDarkSecondary)
            }
        }
    }
}

@Composable
private fun DetailMetaTag(
    text: String,
    bg: Color,
    fg: Color
) {
    Text(
        text = text,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        color = fg,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .padding(horizontal = 8.dp, vertical = 3.dp)
    )
}
