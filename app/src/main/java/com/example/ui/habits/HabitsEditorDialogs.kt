package com.example.ui.habits

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.habits.HabitItemModel
import com.example.data.habits.HabitMode
import com.example.data.habits.HabitScheduleType
import com.example.data.habits.HabitWeekday
import com.example.ui.theme.SkyBluePrimary
import com.example.ui.theme.SurfaceBorderLight
import com.example.ui.theme.SurfaceOffWhite
import com.example.ui.theme.TextDarkMuted
import com.example.ui.theme.TextDarkPrimary
import com.example.ui.theme.TextDarkSecondary

private val QUICK_HABIT_ICONS = listOf("💧", "🚶", "📖", "🧘", "🏋️", "🌙", "✍️", "🎯")
private val QUICK_TASK_ICONS = listOf("📘", "✅", "🗂️", "🎓", "🛠️", "🏁")

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HabitEditorDialog(
    state: HabitEditorDialogState,
    todayIso: String,
    onUpdate: ((HabitEditorDialogState) -> HabitEditorDialogState) -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("habit_editor_dialog"),
        title = {
            Text(
                text = stringResource(
                    id = if (state.isEditMode) R.string.habits_form_edit_habit_title else R.string.habits_form_new_habit_title
                )
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = state.name,
                    onValueChange = { v -> onUpdate { it.copy(name = v) } },
                    label = { Text(stringResource(id = R.string.habits_form_name_label)) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("habit_form_name_input")
                )

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(id = R.string.habits_form_icon_label),
                        style = MaterialTheme.typography.labelMedium,
                        color = TextDarkSecondary
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        FilterChip(
                            selected = state.icon.isBlank(),
                            onClick = { onUpdate { it.copy(icon = "") } },
                            label = { Text(stringResource(id = R.string.habits_form_icon_none)) }
                        )
                        QUICK_HABIT_ICONS.forEach { emoji ->
                            FilterChip(
                                selected = state.icon == emoji,
                                onClick = { onUpdate { it.copy(icon = emoji) } },
                                label = { Text(emoji) }
                            )
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(id = R.string.habits_form_type_label),
                        style = MaterialTheme.typography.labelMedium,
                        color = TextDarkSecondary
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        HabitKind.entries.forEach { kind ->
                            val labelRes = when (kind) {
                                HabitKind.YES_NO -> R.string.habits_kind_yes_no
                                HabitKind.MEASURABLE -> R.string.habits_kind_measurable
                                HabitKind.COMBINATION -> R.string.habits_kind_combination
                            }
                            FilterChip(
                                selected = state.kind == kind,
                                onClick = {
                                    onUpdate { cur ->
                                        val nextSubs = if (kind == HabitKind.COMBINATION && cur.subHabits.isEmpty()) {
                                            listOf(SubHabitFormRowState())
                                        } else {
                                            cur.subHabits
                                        }
                                        cur.copy(kind = kind, subHabits = nextSubs)
                                    }
                                },
                                label = { Text(stringResource(id = labelRes)) },
                                modifier = Modifier.testTag("habit_form_kind_${kind.name.lowercase()}")
                            )
                        }
                    }
                }

                ScheduleEditorSection(
                    scheduleType = state.scheduleType,
                    weeklyTargetText = state.weeklyTargetText,
                    customWeekdays = state.customWeekdays,
                    specificDatesText = state.specificDatesText,
                    todayIso = todayIso,
                    tagPrefix = "habit_form",
                    onTypeChange = { type -> onUpdate { it.copy(scheduleType = type) } },
                    onWeeklyTargetChange = { v -> onUpdate { it.copy(weeklyTargetText = v) } },
                    onToggleWeekday = { day ->
                        onUpdate { cur ->
                            val next = if (day in cur.customWeekdays) {
                                cur.customWeekdays - day
                            } else {
                                cur.customWeekdays + day
                            }
                            cur.copy(customWeekdays = next)
                        }
                    },
                    onSpecificDatesChange = { v -> onUpdate { it.copy(specificDatesText = v) } }
                )

                if (state.kind == HabitKind.MEASURABLE) {
                    MeasurableTargetEditorSection(
                        comparison = state.targetComparison,
                        targetValueText = state.targetValueText,
                        unit = state.targetUnit,
                        tagPrefix = "habit_form",
                        onComparisonChange = { cmp -> onUpdate { it.copy(targetComparison = cmp) } },
                        onTargetValueChange = { v -> onUpdate { it.copy(targetValueText = v) } },
                        onUnitChange = { u -> onUpdate { it.copy(targetUnit = u) } }
                    )
                }

                if (state.kind == HabitKind.COMBINATION) {
                    CombinationSubHabitsEditorSection(
                        subHabits = state.subHabits,
                        todayIso = todayIso,
                        onUpdateList = { list -> onUpdate { it.copy(subHabits = list) } }
                    )
                }

                OutlinedTextField(
                    value = state.notes,
                    onValueChange = { v -> onUpdate { it.copy(notes = v) } },
                    label = { Text(stringResource(id = R.string.habits_form_notes_label)) },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("habit_form_notes_input")
                )

                if (!state.validationError.isNullOrBlank()) {
                    Text(
                        text = state.validationError,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.testTag("habit_form_error")
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onSave,
                enabled = !state.isSaving,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("habit_form_save_button")
            ) {
                Text(stringResource(id = R.string.habits_action_save))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !state.isSaving,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("habit_form_cancel_button")
            ) {
                Text(stringResource(id = R.string.notes_action_cancel))
            }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ScheduleEditorSection(
    scheduleType: HabitScheduleType,
    weeklyTargetText: String,
    customWeekdays: Set<HabitWeekday>,
    specificDatesText: String,
    todayIso: String,
    tagPrefix: String,
    onTypeChange: (HabitScheduleType) -> Unit,
    onWeeklyTargetChange: (String) -> Unit,
    onToggleWeekday: (HabitWeekday) -> Unit,
    onSpecificDatesChange: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = stringResource(id = R.string.habits_form_schedule_label),
            style = MaterialTheme.typography.labelMedium,
            color = TextDarkSecondary
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            HabitScheduleType.entries.forEach { st ->
                FilterChip(
                    selected = scheduleType == st,
                    onClick = { onTypeChange(st) },
                    label = { Text(st.label) },
                    modifier = Modifier.testTag("${tagPrefix}_schedule_${st.name.lowercase()}")
                )
            }
        }

        when (scheduleType) {
            HabitScheduleType.DAILY -> Unit
            HabitScheduleType.WEEKLY_TARGET -> {
                OutlinedTextField(
                    value = weeklyTargetText,
                    onValueChange = onWeeklyTargetChange,
                    label = { Text(stringResource(id = R.string.habits_form_weekly_target_label)) },
                    supportingText = { Text(stringResource(id = R.string.habits_form_weekly_target_hint)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("${tagPrefix}_weekly_target_input")
                )
            }
            HabitScheduleType.CUSTOM_WEEKDAYS -> {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    HabitWeekday.entries.forEach { day ->
                        FilterChip(
                            selected = day in customWeekdays,
                            onClick = { onToggleWeekday(day) },
                            label = { Text(day.shortLabel) },
                            modifier = Modifier.testTag("${tagPrefix}_weekday_${day.shortLabel.lowercase()}")
                        )
                    }
                }
            }
            HabitScheduleType.SPECIFIC_DATES -> {
                OutlinedTextField(
                    value = specificDatesText,
                    onValueChange = onSpecificDatesChange,
                    label = { Text(stringResource(id = R.string.habits_form_specific_dates_label)) },
                    placeholder = { Text(todayIso) },
                    supportingText = { Text(stringResource(id = R.string.habits_form_specific_dates_hint)) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("${tagPrefix}_specific_dates_input")
                )
                TextButton(
                    onClick = {
                        val existing = specificDatesText
                            .split(',')
                            .map { it.trim() }
                            .filter { it.isNotEmpty() }
                        val next = (existing + todayIso).distinct().joinToString(", ")
                        onSpecificDatesChange(next)
                    },
                    modifier = Modifier.testTag("${tagPrefix}_add_today_date_button")
                ) {
                    Text(stringResource(id = R.string.habits_form_add_today_date, todayIso))
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MeasurableTargetEditorSection(
    comparison: HabitTargetComparison,
    targetValueText: String,
    unit: String,
    tagPrefix: String,
    onComparisonChange: (HabitTargetComparison) -> Unit,
    onTargetValueChange: (String) -> Unit,
    onUnitChange: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = stringResource(id = R.string.habits_form_target_rule_label),
            style = MaterialTheme.typography.labelMedium,
            color = TextDarkSecondary
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            HabitTargetComparison.entries.forEach { cmp ->
                FilterChip(
                    selected = comparison == cmp,
                    onClick = { onComparisonChange(cmp) },
                    label = { Text("${cmp.label} (${cmp.symbol})") },
                    modifier = Modifier.testTag("${tagPrefix}_comparison_${cmp.name.lowercase()}")
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = targetValueText,
                onValueChange = onTargetValueChange,
                label = { Text(stringResource(id = R.string.habits_form_target_value_label)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier
                    .weight(1f)
                    .testTag("${tagPrefix}_target_value_input")
            )
            OutlinedTextField(
                value = unit,
                onValueChange = onUnitChange,
                label = { Text(stringResource(id = R.string.habits_form_unit_label)) },
                singleLine = true,
                modifier = Modifier
                    .weight(1f)
                    .testTag("${tagPrefix}_target_unit_input")
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CombinationSubHabitsEditorSection(
    subHabits: List<SubHabitFormRowState>,
    todayIso: String,
    onUpdateList: (List<SubHabitFormRowState>) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = stringResource(id = R.string.habits_form_subhabits_label, subHabits.size),
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = TextDarkPrimary
            )
            TextButton(
                onClick = { onUpdateList(subHabits + SubHabitFormRowState()) },
                modifier = Modifier.testTag("habit_form_add_subhabit_button")
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(stringResource(id = R.string.habits_form_add_subhabit))
            }
        }

        subHabits.forEachIndexed { idx, sub ->
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = SurfaceOffWhite,
                border = BorderStroke(1.dp, SurfaceBorderLight),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("habit_form_subhabit_card_$idx")
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = stringResource(id = R.string.habits_form_subhabit_header, idx + 1),
                            style = MaterialTheme.typography.labelMedium,
                            color = SkyBluePrimary
                        )
                        Row {
                            IconButton(
                                onClick = {
                                    if (idx > 0) {
                                        val copy = subHabits.toMutableList()
                                        val moved = copy.removeAt(idx)
                                        copy.add(idx - 1, moved)
                                        onUpdateList(copy)
                                    }
                                },
                                enabled = idx > 0,
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(Icons.Default.ArrowUpward, contentDescription = "Move up", modifier = Modifier.size(16.dp))
                            }
                            IconButton(
                                onClick = {
                                    if (idx < subHabits.lastIndex) {
                                        val copy = subHabits.toMutableList()
                                        val moved = copy.removeAt(idx)
                                        copy.add(idx + 1, moved)
                                        onUpdateList(copy)
                                    }
                                },
                                enabled = idx < subHabits.lastIndex,
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(Icons.Default.ArrowDownward, contentDescription = "Move down", modifier = Modifier.size(16.dp))
                            }
                            IconButton(
                                onClick = {
                                    onUpdateList(subHabits.filterIndexed { i, _ -> i != idx })
                                },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(Icons.Default.DeleteOutline, contentDescription = "Remove sub-habit", modifier = Modifier.size(16.dp))
                            }
                        }
                    }

                    OutlinedTextField(
                        value = sub.name,
                        onValueChange = { v ->
                            onUpdateList(subHabits.mapIndexed { i, row -> if (i == idx) row.copy(name = v) else row })
                        },
                        label = { Text(stringResource(id = R.string.habits_form_subhabit_name_label)) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("habit_form_subhabit_name_$idx")
                    )

                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(HabitKind.YES_NO, HabitKind.MEASURABLE).forEach { childKind ->
                            FilterChip(
                                selected = sub.kind == childKind,
                                onClick = {
                                    onUpdateList(subHabits.mapIndexed { i, row -> if (i == idx) row.copy(kind = childKind) else row })
                                },
                                label = {
                                    Text(
                                        stringResource(
                                            id = if (childKind == HabitKind.YES_NO) R.string.habits_kind_yes_no else R.string.habits_kind_measurable
                                        )
                                    )
                                }
                            )
                        }
                    }

                    if (sub.kind == HabitKind.MEASURABLE) {
                        MeasurableTargetEditorSection(
                            comparison = sub.targetComparison,
                            targetValueText = sub.targetValueText,
                            unit = sub.targetUnit,
                            tagPrefix = "habit_form_sub_$idx",
                            onComparisonChange = { cmp ->
                                onUpdateList(subHabits.mapIndexed { i, row -> if (i == idx) row.copy(targetComparison = cmp) else row })
                            },
                            onTargetValueChange = { v ->
                                onUpdateList(subHabits.mapIndexed { i, row -> if (i == idx) row.copy(targetValueText = v) else row })
                            },
                            onUnitChange = { u ->
                                onUpdateList(subHabits.mapIndexed { i, row -> if (i == idx) row.copy(targetUnit = u) else row })
                            }
                        )
                    }

                    ScheduleEditorSection(
                        scheduleType = sub.scheduleType,
                        weeklyTargetText = sub.weeklyTargetText,
                        customWeekdays = sub.customWeekdays,
                        specificDatesText = sub.specificDatesText,
                        todayIso = todayIso,
                        tagPrefix = "habit_form_sub_$idx",
                        onTypeChange = { st ->
                            onUpdateList(subHabits.mapIndexed { i, row -> if (i == idx) row.copy(scheduleType = st) else row })
                        },
                        onWeeklyTargetChange = { v ->
                            onUpdateList(subHabits.mapIndexed { i, row -> if (i == idx) row.copy(weeklyTargetText = v) else row })
                        },
                        onToggleWeekday = { day ->
                            onUpdateList(
                                subHabits.mapIndexed { i, row ->
                                    if (i == idx) {
                                        val next = if (day in row.customWeekdays) row.customWeekdays - day else row.customWeekdays + day
                                        row.copy(customWeekdays = next)
                                    } else {
                                        row
                                    }
                                }
                            )
                        },
                        onSpecificDatesChange = { v ->
                            onUpdateList(subHabits.mapIndexed { i, row -> if (i == idx) row.copy(specificDatesText = v) else row })
                        }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TaskEditorDialog(
    state: TaskEditorDialogState,
    todayIso: String,
    onUpdate: ((TaskEditorDialogState) -> TaskEditorDialogState) -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("task_editor_dialog"),
        title = {
            Text(
                text = stringResource(
                    id = if (state.isEditMode) R.string.habits_form_edit_task_title else R.string.habits_form_new_task_title
                )
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = state.name,
                    onValueChange = { v -> onUpdate { it.copy(name = v) } },
                    label = { Text(stringResource(id = R.string.habits_form_task_name_label)) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("task_form_name_input")
                )

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(id = R.string.habits_form_icon_label),
                        style = MaterialTheme.typography.labelMedium,
                        color = TextDarkSecondary
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        FilterChip(
                            selected = state.icon.isBlank(),
                            onClick = { onUpdate { it.copy(icon = "") } },
                            label = { Text(stringResource(id = R.string.habits_form_icon_none)) }
                        )
                        QUICK_TASK_ICONS.forEach { emoji ->
                            FilterChip(
                                selected = state.icon == emoji,
                                onClick = { onUpdate { it.copy(icon = emoji) } },
                                label = { Text(emoji) }
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = state.totalQuotaText,
                        onValueChange = { v -> onUpdate { it.copy(totalQuotaText = v) } },
                        label = { Text(stringResource(id = R.string.habits_form_task_quota_label)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("task_form_quota_input")
                    )
                    OutlinedTextField(
                        value = state.unit,
                        onValueChange = { v -> onUpdate { it.copy(unit = v) } },
                        label = { Text(stringResource(id = R.string.habits_form_unit_label)) },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("task_form_unit_input")
                    )
                }

                OutlinedTextField(
                    value = state.deadlineIso,
                    onValueChange = { v -> onUpdate { it.copy(deadlineIso = v) } },
                    label = { Text(stringResource(id = R.string.habits_form_task_deadline_label)) },
                    placeholder = { Text(todayIso) },
                    supportingText = { Text(stringResource(id = R.string.habits_form_task_deadline_hint)) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("task_form_deadline_input")
                )

                OutlinedTextField(
                    value = state.notes,
                    onValueChange = { v -> onUpdate { it.copy(notes = v) } },
                    label = { Text(stringResource(id = R.string.habits_form_notes_label)) },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("task_form_notes_input")
                )

                if (!state.validationError.isNullOrBlank()) {
                    Text(
                        text = state.validationError,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.testTag("task_form_error")
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onSave,
                enabled = !state.isSaving,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("task_form_save_button")
            ) {
                Text(stringResource(id = R.string.habits_action_save))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !state.isSaving,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("task_form_cancel_button")
            ) {
                Text(stringResource(id = R.string.notes_action_cancel))
            }
        }
    )
}

@Composable
fun MeasurableInputDialog(
    state: MeasurableInputPromptState,
    onValueChange: (String) -> Unit,
    onSave: () -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("measurable_input_dialog"),
        title = { Text(text = state.title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = listOfNotNull(state.dateIso, state.targetRuleText).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextDarkSecondary
                )
                OutlinedTextField(
                    value = state.valueText,
                    onValueChange = onValueChange,
                    label = {
                        Text(
                            text = if (state.unit.isBlank()) {
                                stringResource(id = R.string.habits_measurable_value_label)
                            } else {
                                stringResource(id = R.string.habits_measurable_value_with_unit_label, state.unit)
                            }
                        )
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("measurable_value_input")
                )
                if (!state.error.isNullOrBlank()) {
                    Text(
                        text = state.error,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.testTag("measurable_input_error")
                    )
                }
                if (state.hasExistingRecord) {
                    OutlinedButton(
                        onClick = onClear,
                        enabled = !state.isSaving,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("measurable_clear_button")
                    ) {
                        Text(stringResource(id = R.string.habits_measurable_clear_entry))
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onSave,
                enabled = !state.isSaving,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("measurable_save_button")
            ) {
                Text(stringResource(id = R.string.habits_action_save))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !state.isSaving,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("measurable_cancel_button")
            ) {
                Text(stringResource(id = R.string.notes_action_cancel))
            }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TaskProgressDialog(
    state: TaskProgressPromptState,
    onUpdate: ((TaskProgressPromptState) -> TaskProgressPromptState) -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("task_progress_dialog"),
        title = { Text(text = state.taskName) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(id = R.string.habits_task_progress_date_label, state.dateIso),
                    style = MaterialTheme.typography.labelMedium,
                    color = TextDarkPrimary,
                    modifier = Modifier.testTag("task_progress_date_label")
                )
                val unitSuffix = if (state.unitLabel.isBlank()) "" else " ${state.unitLabel}"
                Text(
                    text = stringResource(
                        id = R.string.habits_task_current_progress_summary,
                        state.currentUnits,
                        state.totalQuota,
                        unitSuffix
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextDarkSecondary
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(1, 2, 5, -1).forEach { quickDelta ->
                        val label = if (quickDelta > 0) "+$quickDelta" else "$quickDelta"
                        FilterChip(
                            selected = state.deltaText == quickDelta.toString(),
                            onClick = { onUpdate { it.copy(deltaText = quickDelta.toString()) } },
                            label = { Text(label) },
                            modifier = Modifier.testTag("task_progress_quick_$quickDelta")
                        )
                    }
                }
                OutlinedTextField(
                    value = state.deltaText,
                    onValueChange = { v -> onUpdate { it.copy(deltaText = v) } },
                    label = { Text(stringResource(id = R.string.habits_task_delta_label)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("task_progress_delta_input")
                )
                OutlinedTextField(
                    value = state.note,
                    onValueChange = { v -> onUpdate { it.copy(note = v) } },
                    label = { Text(stringResource(id = R.string.habits_task_progress_note_label)) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("task_progress_note_input")
                )
                if (!state.error.isNullOrBlank()) {
                    Text(
                        text = state.error,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.testTag("task_progress_error")
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onSave,
                enabled = !state.isSaving,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("task_progress_save_button")
            ) {
                Text(stringResource(id = R.string.habits_action_log))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !state.isSaving,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("task_progress_cancel_button")
            ) {
                Text(stringResource(id = R.string.notes_action_cancel))
            }
        }
    )
}

@Composable
fun HabitsArchivedDialog(
    archivedItems: List<HabitItemModel>,
    onRestore: (String) -> Unit,
    onOpenDetail: (String) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("habits_archived_dialog"),
        title = { Text(stringResource(id = R.string.habits_archived_dialog_title)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 380.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (archivedItems.isEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Archive,
                            contentDescription = null,
                            tint = TextDarkMuted,
                            modifier = Modifier.size(28.dp)
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = stringResource(id = R.string.habits_archived_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextDarkSecondary
                        )
                    }
                } else {
                    archivedItems.forEach { item ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = SurfaceOffWhite,
                            border = BorderStroke(1.dp, SurfaceBorderLight),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("archived_item_${item.id}")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.name,
                                        fontWeight = FontWeight.SemiBold,
                                        color = TextDarkPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = if (item.mode == HabitMode.TASK) {
                                            stringResource(id = R.string.habits_mode_task_badge)
                                        } else {
                                            stringResource(id = R.string.habits_mode_habit_badge)
                                        },
                                        fontSize = 11.sp,
                                        color = TextDarkMuted
                                    )
                                }
                                TextButton(
                                    onClick = { onOpenDetail(item.id) },
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("archived_open_${item.id}")
                                ) {
                                    Text(stringResource(id = R.string.habits_action_history))
                                }
                                IconButton(
                                    onClick = { onRestore(item.id) },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("archived_restore_${item.id}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Restore,
                                        contentDescription = stringResource(id = R.string.habits_action_restore),
                                        tint = SkyBluePrimary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("habits_archived_close_button")
            ) {
                Text(stringResource(id = R.string.notes_action_ok))
            }
        }
    )
}

@Composable
fun HabitsReorderDialog(
    items: List<HabitItemModel>,
    onMoveUp: (String) -> Unit,
    onMoveDown: (String) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("habits_reorder_dialog"),
        title = { Text(stringResource(id = R.string.habits_reorder_dialog_title)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 380.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                items.forEachIndexed { index, item ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(SurfaceOffWhite, RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                            .testTag("reorder_row_${item.id}"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = item.name,
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextDarkPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = { onMoveUp(item.id) },
                            enabled = index > 0,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("reorder_up_${item.id}")
                        ) {
                            Icon(Icons.Default.ArrowUpward, contentDescription = stringResource(id = R.string.habits_reorder_up_cd))
                        }
                        IconButton(
                            onClick = { onMoveDown(item.id) },
                            enabled = index < items.lastIndex,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("reorder_down_${item.id}")
                        ) {
                            Icon(Icons.Default.ArrowDownward, contentDescription = stringResource(id = R.string.habits_reorder_down_cd))
                        }
                    }
                    if (index < items.lastIndex) {
                        HorizontalDivider(thickness = 0.5.dp, color = SurfaceBorderLight)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("habits_reorder_done_button")
            ) {
                Text(stringResource(id = R.string.notes_action_ok))
            }
        }
    )
}

@Composable
fun HabitDeleteConfirmDialog(
    itemName: String,
    onConfirmDelete: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("habit_delete_confirm_dialog"),
        title = { Text(stringResource(id = R.string.habits_delete_confirm_title)) },
        text = {
            Text(
                text = stringResource(id = R.string.habits_delete_confirm_body, itemName),
                style = MaterialTheme.typography.bodyMedium,
                color = TextDarkSecondary
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirmDelete,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("habit_delete_confirm_button")
            ) {
                Text(stringResource(id = R.string.notes_action_delete))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("habit_delete_cancel_button")
            ) {
                Text(stringResource(id = R.string.notes_action_cancel))
            }
        }
    )
}

@Composable
fun HabitDailyNoteDialog(
    state: DailyNotePromptState,
    onNoteChange: (String) -> Unit,
    onSave: () -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit
) {
    val formattedShortDate = remember(state.dateIso) {
        com.example.data.habits.HabitLocalCalendar.formatShortDisplayDate(state.dateIso)
    }
    val maxLen = com.example.data.habits.HabitsValidator.MAX_DAILY_NOTE_LENGTH

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("habit_daily_note_dialog"),
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = state.habitName,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = stringResource(
                        id = R.string.habits_daily_note_date_subtitle,
                        formattedShortDate,
                        state.dateIso
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = TextDarkSecondary,
                    modifier = Modifier.testTag("daily_note_date_label")
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = state.noteText,
                    onValueChange = onNoteChange,
                    label = { Text(stringResource(id = R.string.habits_daily_note_input_label)) },
                    placeholder = { Text(stringResource(id = R.string.habits_daily_note_placeholder)) },
                    minLines = 3,
                    maxLines = 6,
                    supportingText = {
                        Text(
                            text = stringResource(
                                id = R.string.habits_daily_note_counter,
                                state.noteText.trim().length,
                                maxLen
                            )
                        )
                    },
                    isError = !state.error.isNullOrBlank(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("daily_note_input")
                )
                if (state.hasExistingNote) {
                    TextButton(
                        onClick = onClear,
                        enabled = !state.isSaving,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("daily_note_clear_button")
                    ) {
                        Text(stringResource(id = R.string.habits_daily_note_clear))
                    }
                }
                if (!state.error.isNullOrBlank()) {
                    Text(
                        text = state.error,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.testTag("daily_note_error")
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onSave,
                enabled = !state.isSaving,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("daily_note_save_button")
            ) {
                Text(stringResource(id = R.string.habits_action_save))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !state.isSaving,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("daily_note_cancel_button")
            ) {
                Text(stringResource(id = R.string.notes_action_cancel))
            }
        }
    )
}

@Composable
fun HabitsBulkDeleteConfirmDialog(
    selectedCount: Int,
    isProcessing: Boolean,
    onConfirmDelete: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("habits_bulk_delete_confirm_dialog"),
        title = {
            Text(
                text = if (selectedCount == 1) {
                    stringResource(id = R.string.habits_bulk_delete_title_single)
                } else {
                    stringResource(id = R.string.habits_bulk_delete_title_multiple, selectedCount)
                }
            )
        },
        text = {
            Text(
                text = if (selectedCount == 1) {
                    stringResource(id = R.string.habits_bulk_delete_body_single)
                } else {
                    stringResource(id = R.string.habits_bulk_delete_body_multiple, selectedCount)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = TextDarkSecondary
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirmDelete,
                enabled = !isProcessing,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("habits_bulk_delete_confirm_button")
            ) {
                Text(stringResource(id = R.string.notes_action_delete))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !isProcessing,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("habits_bulk_delete_cancel_button")
            ) {
                Text(stringResource(id = R.string.notes_action_cancel))
            }
        }
    )
}
