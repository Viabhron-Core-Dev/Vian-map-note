package com.example.ui.habits

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.PauseCircle
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material.icons.outlined.TrackChanges
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.notes.NotesTealAccent
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.theme.SkyBlueBorder
import com.example.ui.theme.SkyBlueDim
import com.example.ui.theme.SkyBlueLight
import com.example.ui.theme.SkyBluePrimary
import com.example.ui.theme.SurfaceBorderLight
import com.example.ui.theme.SurfaceOffWhite
import com.example.ui.theme.SurfaceWhite
import com.example.ui.theme.TextDarkMuted
import com.example.ui.theme.TextDarkPrimary
import com.example.ui.theme.TextDarkSecondary

// Distinct warm amber accent tokens separating finite quota Tasks from recurring Sky Blue/Teal Habits.
private val TaskAmberAccent = Color(0xFFB45309)
private val TaskAmberTrack = Color(0xFFFEF3C7)
private val TaskAmberBorder = Color(0xFFFCD34D)
private val HabitCompletedBg = Color(0xFFF0FDFA)
private val HabitCompletedBorder = Color(0xFF99F6E4)
private val HabitPausedBg = Color(0xFFF1F5F9)
private val PreviewBannerBg = Color(0xFFF8FAFC)

/**
 * Native Jetpack Compose UI foundation for the Habits workspace tab (Habits & Tasks).
 *
 * Strictly UI-only in this stage:
 * - Zero database entities, zero persistence, zero scheduling engine, zero fake save flows.
 * - Real user records remain empty (0 saved items) with honest empty states and planned Add entry points.
 * - Representative Habit and Task rows are isolated in an explicitly badged, toggleable Design Preview
 *   section so layout hierarchy and visual states can be evaluated without polluting real user data.
 */
@Composable
fun HabitsTabScreen(
    selectedSection: HabitsSection,
    showLayoutPreview: Boolean,
    onSelectSection: (HabitsSection) -> Unit,
    onToggleLayoutPreview: () -> Unit,
    onRequestAddHabit: () -> Unit,
    onRequestAddTask: () -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(SurfaceOffWhite)
            .testTag("habits_tab_root"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Section Heading + Recurring vs Finite Switcher
        item(key = "habits_header_and_switcher") {
            HabitsHeaderAndSwitcher(
                selectedSection = selectedSection,
                onSelectSection = onSelectSection
            )
        }

        // 2. Context-specific Overview Card (Daily Recurring Overview vs Finite Quota Overview)
        item(key = "habits_overview_${selectedSection.name}") {
            when (selectedSection) {
                HabitsSection.HABITS -> HabitsDailyOverviewCard()
                HabitsSection.TASKS -> TasksQuotaOverviewCard()
            }
        }

        // 3. Real User List Section (Honest Empty State + Clear Planned Add Entry Point)
        item(key = "habits_user_list_section_${selectedSection.name}") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionLabelRow(
                    title = if (selectedSection == HabitsSection.HABITS) {
                        stringResource(id = R.string.habits_list_section_title)
                    } else {
                        stringResource(id = R.string.tasks_list_section_title)
                    },
                    badgeText = stringResource(id = R.string.habits_saved_count_zero)
                )

                when (selectedSection) {
                    HabitsSection.HABITS -> HabitsEmptyStateCard(onAddHabitClick = onRequestAddHabit)
                    HabitsSection.TASKS -> TasksEmptyStateCard(onAddTaskClick = onRequestAddTask)
                }
            }
        }

        // 4. Isolated Design-Only Layout Preview Header & Toggle
        item(key = "habits_preview_header_${selectedSection.name}") {
            LayoutPreviewHeaderCard(
                selectedSection = selectedSection,
                isExpanded = showLayoutPreview,
                onToggle = onToggleLayoutPreview
            )
        }

        // 5. Representative Design-Only Habit or Task Rows (only when preview is expanded)
        if (showLayoutPreview) {
            when (selectedSection) {
                HabitsSection.HABITS -> {
                    items(
                        items = HabitsDesignPreviewFixtures.sampleHabits,
                        key = { it.id }
                    ) { sampleHabit ->
                        PreviewHabitRowCard(item = sampleHabit)
                    }
                }
                HabitsSection.TASKS -> {
                    items(
                        items = HabitsDesignPreviewFixtures.sampleTasks,
                        key = { it.id }
                    ) { sampleTask ->
                        PreviewTaskRowCard(item = sampleTask)
                    }
                }
            }
        }

        // 6. Honest Product Direction Note (Leaves room for future stages without fake controls)
        item(key = "habits_planned_roadmap_${selectedSection.name}") {
            PlannedCapabilitiesSummaryCard(selectedSection = selectedSection)
        }
    }
}

@Composable
private fun HabitsHeaderAndSwitcher(
    selectedSection: HabitsSection,
    onSelectSection: (HabitsSection) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = if (selectedSection == HabitsSection.HABITS) {
                    stringResource(id = R.string.habits_heading_habits)
                } else {
                    stringResource(id = R.string.habits_heading_tasks)
                },
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = TextDarkPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("habits_section_heading")
            )
            Text(
                text = if (selectedSection == HabitsSection.HABITS) {
                    stringResource(id = R.string.habits_subheading_habits)
                } else {
                    stringResource(id = R.string.habits_subheading_tasks)
                },
                style = MaterialTheme.typography.bodySmall,
                color = TextDarkSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        Surface(
            shape = RoundedCornerShape(14.dp),
            color = SurfaceWhite,
            border = BorderStroke(1.dp, SurfaceBorderLight),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("habits_mode_switcher")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SectionSwitchPill(
                    label = stringResource(id = R.string.habits_switch_habits),
                    subtitle = stringResource(id = R.string.habits_switch_habits_hint),
                    icon = Icons.Outlined.Repeat,
                    selected = selectedSection == HabitsSection.HABITS,
                    accentColor = SkyBluePrimary,
                    selectedContainerColor = SkyBlueLight,
                    selectedContentColor = SkyBlueDim,
                    testTag = "habits_switch_tab_habits",
                    onClick = { onSelectSection(HabitsSection.HABITS) },
                    modifier = Modifier.weight(1f)
                )

                SectionSwitchPill(
                    label = stringResource(id = R.string.habits_switch_tasks),
                    subtitle = stringResource(id = R.string.habits_switch_tasks_hint),
                    icon = Icons.Outlined.Flag,
                    selected = selectedSection == HabitsSection.TASKS,
                    accentColor = TaskAmberAccent,
                    selectedContainerColor = TaskAmberTrack,
                    selectedContentColor = TaskAmberAccent,
                    testTag = "habits_switch_tab_tasks",
                    onClick = { onSelectSection(HabitsSection.TASKS) },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun SectionSwitchPill(
    label: String,
    subtitle: String,
    icon: ImageVector,
    selected: Boolean,
    accentColor: Color,
    selectedContainerColor: Color,
    selectedContentColor: Color,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bgColor = if (selected) selectedContainerColor else Color.Transparent
    val titleColor = if (selected) selectedContentColor else TextDarkSecondary
    val subColor = if (selected) selectedContentColor.copy(alpha = 0.85f) else TextDarkMuted

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = bgColor,
        border = if (selected) BorderStroke(1.dp, accentColor.copy(alpha = 0.35f)) else null,
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(10.dp))
            .semantics { this.selected = selected }
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) accentColor else TextDarkMuted,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Column(horizontalAlignment = Alignment.Start) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                    ),
                    color = titleColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    fontSize = 11.sp,
                    lineHeight = 14.sp,
                    color = subColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HabitsDailyOverviewCard() {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = SurfaceWhite,
        border = BorderStroke(1.dp, SkyBlueBorder),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("habits_daily_overview_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(SkyBlueLight),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Repeat,
                            contentDescription = null,
                            tint = SkyBluePrimary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = stringResource(id = R.string.habits_overview_title),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = TextDarkPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = stringResource(id = R.string.habits_overview_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = TextDarkSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            LinearProgressIndicator(
                progress = { 0f },
                color = NotesTealAccent,
                trackColor = SkyBlueLight,
                strokeCap = StrokeCap.Round,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp))
            )

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OverviewMetricChip(
                    label = stringResource(id = R.string.habits_metric_completed),
                    value = "0",
                    accentColor = NotesTealAccent
                )
                OverviewMetricChip(
                    label = stringResource(id = R.string.habits_metric_pending),
                    value = "0",
                    accentColor = SkyBluePrimary
                )
                OverviewMetricChip(
                    label = stringResource(id = R.string.habits_metric_paused),
                    value = "0",
                    accentColor = TextDarkMuted
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TasksQuotaOverviewCard() {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = SurfaceWhite,
        border = BorderStroke(1.dp, TaskAmberBorder),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("tasks_quota_overview_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(TaskAmberTrack),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Flag,
                        contentDescription = null,
                        tint = TaskAmberAccent,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(id = R.string.tasks_overview_title),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = TextDarkPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = stringResource(id = R.string.tasks_overview_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextDarkSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            LinearProgressIndicator(
                progress = { 0f },
                color = TaskAmberAccent,
                trackColor = TaskAmberTrack,
                strokeCap = StrokeCap.Round,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp))
            )

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OverviewMetricChip(
                    label = stringResource(id = R.string.tasks_metric_active),
                    value = "0",
                    accentColor = TaskAmberAccent
                )
                OverviewMetricChip(
                    label = stringResource(id = R.string.tasks_metric_completed),
                    value = "0",
                    accentColor = NotesTealAccent
                )
                OverviewMetricChip(
                    label = stringResource(id = R.string.tasks_metric_deadlines),
                    value = "0",
                    accentColor = TextDarkSecondary
                )
            }
        }
    }
}

@Composable
private fun OverviewMetricChip(
    label: String,
    value: String,
    accentColor: Color
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = SurfaceOffWhite,
        border = BorderStroke(1.dp, SurfaceBorderLight)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(accentColor)
            )
            Text(
                text = value,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = TextDarkPrimary
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = TextDarkSecondary
            )
        }
    }
}

@Composable
private fun SectionLabelRow(
    title: String,
    badgeText: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
            color = TextDarkPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = badgeText,
            style = MaterialTheme.typography.labelSmall,
            color = TextDarkMuted
        )
    }
}

@Composable
private fun HabitsEmptyStateCard(
    onAddHabitClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = SurfaceWhite,
        border = BorderStroke(1.dp, SurfaceBorderLight),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("habits_empty_state")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(SkyBlueLight),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.TaskAlt,
                    contentDescription = null,
                    tint = SkyBluePrimary,
                    modifier = Modifier.size(26.dp)
                )
            }
            Text(
                text = stringResource(id = R.string.habits_empty_title),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = TextDarkPrimary,
                textAlign = TextAlign.Center
            )
            Text(
                text = stringResource(id = R.string.habits_empty_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = TextDarkSecondary,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(4.dp))
            Button(
                onClick = onAddHabitClick,
                colors = ButtonDefaults.buttonColors(
                    containerColor = NotesTealAccent,
                    contentColor = Color.White
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("habits_add_habit_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(id = R.string.habits_action_add_habit),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun TasksEmptyStateCard(
    onAddTaskClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = SurfaceWhite,
        border = BorderStroke(1.dp, SurfaceBorderLight),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("tasks_empty_state")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(TaskAmberTrack),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.TrackChanges,
                    contentDescription = null,
                    tint = TaskAmberAccent,
                    modifier = Modifier.size(26.dp)
                )
            }
            Text(
                text = stringResource(id = R.string.tasks_empty_title),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = TextDarkPrimary,
                textAlign = TextAlign.Center
            )
            Text(
                text = stringResource(id = R.string.tasks_empty_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = TextDarkSecondary,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(4.dp))
            Button(
                onClick = onAddTaskClick,
                colors = ButtonDefaults.buttonColors(
                    containerColor = TaskAmberAccent,
                    contentColor = Color.White
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("tasks_add_task_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(id = R.string.tasks_action_add_task),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun LayoutPreviewHeaderCard(
    selectedSection: HabitsSection,
    isExpanded: Boolean,
    onToggle: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = PreviewBannerBg,
        border = BorderStroke(1.dp, SurfaceBorderLight),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("habits_layout_preview_banner")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = stringResource(id = R.string.habits_preview_banner_title),
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = TextDarkPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (selectedSection == HabitsSection.HABITS) {
                        stringResource(id = R.string.habits_preview_banner_habits_desc)
                    } else {
                        stringResource(id = R.string.habits_preview_banner_tasks_desc)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = TextDarkSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            TextButton(
                onClick = onToggle,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("habits_toggle_preview_button")
            ) {
                Icon(
                    imageVector = if (isExpanded) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = if (isExpanded) {
                        stringResource(id = R.string.habits_preview_hide)
                    } else {
                        stringResource(id = R.string.habits_preview_show)
                    },
                    maxLines = 1
                )
            }
        }
    }
}

/**
 * Design-only representative Habit card showing visual distinction for Completed, Incomplete,
 * and Paused states across Yes/No, Measurable, and Combination habit kinds.
 * Strictly non-interactive preview card (does not pretend to log completions).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PreviewHabitRowCard(item: PreviewHabitItem) {
    val isPaused = item.status == HabitPreviewStatus.PAUSED
    val isCompleted = item.status == HabitPreviewStatus.COMPLETED

    val containerColor = when (item.status) {
        HabitPreviewStatus.COMPLETED -> HabitCompletedBg
        HabitPreviewStatus.INCOMPLETE -> SurfaceWhite
        HabitPreviewStatus.PAUSED -> HabitPausedBg
    }
    val borderColor = when (item.status) {
        HabitPreviewStatus.COMPLETED -> HabitCompletedBorder
        HabitPreviewStatus.INCOMPLETE -> SurfaceBorderLight
        HabitPreviewStatus.PAUSED -> SurfaceBorderLight
    }
    val statusBadgeBg = when (item.status) {
        HabitPreviewStatus.COMPLETED -> NotesTealAccent.copy(alpha = 0.14f)
        HabitPreviewStatus.INCOMPLETE -> SkyBlueLight
        HabitPreviewStatus.PAUSED -> Color(0xFFE2E8F0)
    }
    val statusBadgeText = when (item.status) {
        HabitPreviewStatus.COMPLETED -> NotesTealAccent
        HabitPreviewStatus.INCOMPLETE -> SkyBlueDim
        HabitPreviewStatus.PAUSED -> TextDarkSecondary
    }
    val statusIcon = when (item.status) {
        HabitPreviewStatus.COMPLETED -> Icons.Filled.CheckCircle
        HabitPreviewStatus.INCOMPLETE -> Icons.Outlined.RadioButtonUnchecked
        HabitPreviewStatus.PAUSED -> Icons.Outlined.PauseCircle
    }
    val statusIconTint = when (item.status) {
        HabitPreviewStatus.COMPLETED -> NotesTealAccent
        HabitPreviewStatus.INCOMPLETE -> SkyBluePrimary
        HabitPreviewStatus.PAUSED -> TextDarkMuted
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("habit_preview_card_${item.id}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .alpha(if (isPaused) 0.72f else 1f)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top
            ) {
                Icon(
                    imageVector = statusIcon,
                    contentDescription = item.status.label,
                    tint = statusIconTint,
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .size(24.dp)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.SemiBold,
                                textDecoration = if (isCompleted) TextDecoration.LineThrough else TextDecoration.None
                            ),
                            color = if (isCompleted) TextDarkSecondary else TextDarkPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        StatusPillBadge(
                            text = item.status.label,
                            backgroundColor = statusBadgeBg,
                            textColor = statusBadgeText,
                            testTag = "habit_preview_status_${item.id}"
                        )
                    }

                    Text(
                        text = item.targetSummary,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextDarkSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (item.kind != HabitKindLabel.YES_NO && !isPaused && item.progressFraction != null) {
                LinearProgressIndicator(
                    progress = { item.progressFraction.coerceIn(0f, 1f) },
                    color = if (isCompleted) NotesTealAccent else SkyBluePrimary,
                    trackColor = SkyBlueLight,
                    strokeCap = StrokeCap.Round,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                )
            }

            if (item.subHabitSummaries.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    item.subHabitSummaries.forEachIndexed { idx, subLabel ->
                        val isFirstDone = idx == 0
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (isFirstDone) HabitCompletedBg else SurfaceOffWhite,
                            border = BorderStroke(
                                1.dp,
                                if (isFirstDone) HabitCompletedBorder else SurfaceBorderLight
                            )
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                if (isFirstDone) {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = null,
                                        tint = NotesTealAccent,
                                        modifier = Modifier.size(12.dp)
                                    )
                                }
                                Text(
                                    text = subLabel,
                                    fontSize = 11.sp,
                                    color = if (isFirstDone) NotesTealAccent else TextDarkSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                MetadataChip(
                    icon = Icons.Outlined.Layers,
                    text = item.kind.label
                )
                MetadataChip(
                    icon = Icons.Outlined.Schedule,
                    text = item.scheduleLabel
                )
                MetadataChip(
                    icon = Icons.Outlined.Info,
                    text = stringResource(id = R.string.habits_preview_sample_chip)
                )
            }

            if (item.noteHint != null) {
                Text(
                    text = item.noteHint,
                    style = MaterialTheme.typography.labelSmall,
                    color = TextDarkMuted
                )
            }
        }
    }
}

/**
 * Design-only representative Task card illustrating finite quota progress and deadline presentation,
 * visually distinguished from recurring Habits via warm Amber quota chrome.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PreviewTaskRowCard(item: PreviewTaskItem) {
    val isCompleted = item.status == TaskPreviewStatus.COMPLETED
    val containerColor = if (isCompleted) HabitCompletedBg else SurfaceWhite
    val borderColor = if (isCompleted) HabitCompletedBorder else TaskAmberBorder.copy(alpha = 0.7f)
    val accentColor = if (isCompleted) NotesTealAccent else TaskAmberAccent
    val trackColor = if (isCompleted) HabitCompletedBorder.copy(alpha = 0.45f) else TaskAmberTrack

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("task_preview_card_${item.id}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top
            ) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (isCompleted) NotesTealAccent.copy(alpha = 0.14f) else TaskAmberTrack),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isCompleted) Icons.Filled.CheckCircle else Icons.Outlined.Flag,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = TextDarkPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        StatusPillBadge(
                            text = "${item.progressPercent}%",
                            backgroundColor = if (isCompleted) NotesTealAccent.copy(alpha = 0.14f) else TaskAmberTrack,
                            textColor = accentColor,
                            testTag = "task_preview_percent_${item.id}"
                        )
                    }

                    Text(
                        text = stringResource(
                            id = R.string.tasks_quota_progress_format,
                            item.completedUnits,
                            item.totalQuota,
                            item.unitLabel
                        ),
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                        color = TextDarkSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            LinearProgressIndicator(
                progress = { item.progressFraction },
                color = accentColor,
                trackColor = trackColor,
                strokeCap = StrokeCap.Round,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(7.dp)
                    .clip(RoundedCornerShape(4.dp))
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                MetadataChip(
                    icon = Icons.Outlined.Event,
                    text = item.deadlineLabel
                )
                MetadataChip(
                    icon = Icons.Outlined.TrackChanges,
                    text = stringResource(id = R.string.tasks_finite_quota_chip)
                )
                MetadataChip(
                    icon = Icons.Outlined.Info,
                    text = stringResource(id = R.string.habits_preview_sample_chip)
                )
            }
        }
    }
}

@Composable
private fun StatusPillBadge(
    text: String,
    backgroundColor: Color,
    textColor: Color,
    testTag: String
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = backgroundColor,
        modifier = Modifier.testTag(testTag)
    ) {
        Text(
            text = text,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = textColor,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@Composable
private fun MetadataChip(
    icon: ImageVector,
    text: String
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = SurfaceOffWhite,
        border = BorderStroke(1.dp, SurfaceBorderLight)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = TextDarkMuted,
                modifier = Modifier.size(13.dp)
            )
            Text(
                text = text,
                fontSize = 11.sp,
                color = TextDarkSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun PlannedCapabilitiesSummaryCard(
    selectedSection: HabitsSection
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = SurfaceWhite,
        border = BorderStroke(1.dp, SurfaceBorderLight),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("habits_planned_capabilities_card")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = stringResource(id = R.string.habits_planned_roadmap_title),
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = TextDarkPrimary
            )
            HorizontalDivider(thickness = 0.75.dp, color = SurfaceBorderLight)
            Text(
                text = if (selectedSection == HabitsSection.HABITS) {
                    stringResource(id = R.string.habits_planned_roadmap_habits_body)
                } else {
                    stringResource(id = R.string.habits_planned_roadmap_tasks_body)
                },
                style = MaterialTheme.typography.bodySmall,
                color = TextDarkSecondary
            )
        }
    }
}

/**
 * Honest Material 3 dialog explaining that Habit and Task creation, local persistence,
 * and scheduling are planned for the next stage (no fake forms or fake saves).
 */
@Composable
fun HabitsPlannedCreationDialog(
    target: HabitsPlannedAddTarget,
    onDismiss: () -> Unit
) {
    val titleRes = when (target) {
        HabitsPlannedAddTarget.HABIT -> R.string.habits_planned_add_habit_title
        HabitsPlannedAddTarget.TASK -> R.string.habits_planned_add_task_title
        HabitsPlannedAddTarget.CHOOSE_MODE -> R.string.habits_planned_add_choose_title
    }
    val bodyRes = when (target) {
        HabitsPlannedAddTarget.HABIT -> R.string.habits_planned_add_habit_body
        HabitsPlannedAddTarget.TASK -> R.string.habits_planned_add_task_body
        HabitsPlannedAddTarget.CHOOSE_MODE -> R.string.habits_planned_add_choose_body
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("habits_planned_add_dialog"),
        title = {
            Text(text = stringResource(id = titleRes))
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = stringResource(id = bodyRes),
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextDarkSecondary
                )
                if (target == HabitsPlannedAddTarget.CHOOSE_MODE) {
                    PlannedPurposeRow(
                        icon = Icons.Outlined.Repeat,
                        tint = SkyBluePrimary,
                        bg = SkyBlueLight,
                        title = stringResource(id = R.string.habits_planned_option_habit_title),
                        subtitle = stringResource(id = R.string.habits_planned_option_habit_desc)
                    )
                    PlannedPurposeRow(
                        icon = Icons.Outlined.Flag,
                        tint = TaskAmberAccent,
                        bg = TaskAmberTrack,
                        title = stringResource(id = R.string.habits_planned_option_task_title),
                        subtitle = stringResource(id = R.string.habits_planned_option_task_desc)
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("habits_planned_add_dismiss")
            ) {
                Text(text = stringResource(id = R.string.notes_action_ok))
            }
        }
    )
}

@Composable
private fun PlannedPurposeRow(
    icon: ImageVector,
    tint: Color,
    bg: Color,
    title: String,
    subtitle: String
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = SurfaceOffWhite,
        border = BorderStroke(1.dp, SurfaceBorderLight),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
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

@Preview(showBackground = true, widthDp = 360, heightDp = 760)
@Composable
private fun HabitsTabPreviewHabits() {
    MyApplicationTheme {
        HabitsTabScreen(
            selectedSection = HabitsSection.HABITS,
            showLayoutPreview = true,
            onSelectSection = {},
            onToggleLayoutPreview = {},
            onRequestAddHabit = {},
            onRequestAddTask = {}
        )
    }
}

@Preview(showBackground = true, widthDp = 360, heightDp = 760)
@Composable
private fun HabitsTabPreviewTasks() {
    MyApplicationTheme {
        HabitsTabScreen(
            selectedSection = HabitsSection.TASKS,
            showLayoutPreview = true,
            onSelectSection = {},
            onToggleLayoutPreview = {},
            onRequestAddHabit = {},
            onRequestAddTask = {}
        )
    }
}

@Preview(showBackground = true, widthDp = 320, heightDp = 640)
@Composable
private fun HabitsTabPreviewSmallScreenEmpty() {
    MyApplicationTheme {
        HabitsTabScreen(
            selectedSection = HabitsSection.HABITS,
            showLayoutPreview = false,
            onSelectSection = {},
            onToggleLayoutPreview = {},
            onRequestAddHabit = {},
            onRequestAddTask = {}
        )
    }
}
