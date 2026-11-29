package com.example.ui.habits

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.db.AppDatabase
import com.example.data.habits.HabitAnalyticsSummary
import com.example.data.habits.HabitDraft
import com.example.data.habits.HabitItemModel
import com.example.data.habits.HabitLocalCalendar
import com.example.data.habits.HabitMeasurableConfig
import com.example.data.habits.HabitMode
import com.example.data.habits.HabitScheduleConfig
import com.example.data.habits.HabitScheduleType
import com.example.data.habits.HabitStatus
import com.example.data.habits.HabitWeekday
import com.example.data.habits.HabitsAnalyticsEngine
import com.example.data.habits.HabitsRepository
import com.example.data.habits.StatsPeriod
import com.example.data.habits.SubHabitDraft
import com.example.data.habits.TaskAnalyticsSummary
import com.example.data.habits.TaskDraft
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.util.TimeZone
import java.util.UUID

data class SubHabitFormRowState(
    val localKey: String = UUID.randomUUID().toString(),
    val existingId: String? = null,
    val name: String = "",
    val kind: HabitKind = HabitKind.YES_NO,
    val scheduleType: HabitScheduleType = HabitScheduleType.DAILY,
    val weeklyTargetText: String = "3",
    val customWeekdays: Set<HabitWeekday> = setOf(
        HabitWeekday.MONDAY,
        HabitWeekday.WEDNESDAY,
        HabitWeekday.FRIDAY
    ),
    val specificDatesText: String = "",
    val targetComparison: HabitTargetComparison = HabitTargetComparison.AT_LEAST,
    val targetValueText: String = "10",
    val targetUnit: String = "",
    val status: HabitStatus = HabitStatus.ACTIVE
)

data class HabitEditorDialogState(
    val editingHabitId: String? = null,
    val name: String = "",
    val icon: String = "",
    val notes: String = "",
    val kind: HabitKind = HabitKind.YES_NO,
    val scheduleType: HabitScheduleType = HabitScheduleType.DAILY,
    val weeklyTargetText: String = "3",
    val customWeekdays: Set<HabitWeekday> = setOf(
        HabitWeekday.MONDAY,
        HabitWeekday.WEDNESDAY,
        HabitWeekday.FRIDAY
    ),
    val specificDatesText: String = "",
    val targetComparison: HabitTargetComparison = HabitTargetComparison.AT_LEAST,
    val targetValueText: String = "8",
    val targetUnit: String = "",
    val subHabits: List<SubHabitFormRowState> = emptyList(),
    val validationError: String? = null,
    val isSaving: Boolean = false
) {
    val isEditMode: Boolean get() = editingHabitId != null
}

data class TaskEditorDialogState(
    val editingTaskId: String? = null,
    val name: String = "",
    val icon: String = "",
    val notes: String = "",
    val totalQuotaText: String = "10",
    val unit: String = "",
    val deadlineIso: String = "",
    val validationError: String? = null,
    val isSaving: Boolean = false
) {
    val isEditMode: Boolean get() = editingTaskId != null
}

data class MeasurableInputPromptState(
    val habitId: String,
    val subHabitId: String? = null,
    val title: String,
    val dateIso: String,
    val unit: String,
    val targetRuleText: String?,
    val valueText: String,
    val hasExistingRecord: Boolean,
    val error: String? = null,
    val isSaving: Boolean = false
)

data class TaskProgressPromptState(
    val taskId: String,
    val taskName: String,
    val currentUnits: Int,
    val totalQuota: Int,
    val unitLabel: String,
    val deltaText: String = "1",
    val note: String = "",
    val error: String? = null,
    val isSaving: Boolean = false
)

data class HabitsWorkspaceUiState(
    val isLoading: Boolean = true,
    val errorMessage: String? = null,
    val todayIso: String = HabitLocalCalendar.epochMillisToLocalIso(System.currentTimeMillis()),
    val dateColumns: List<HabitsDateColumn> = buildRecentHabitDateColumns(),
    val activeItems: List<HabitItemModel> = emptyList(),
    val gridItems: List<HabitGridItem> = emptyList(),
    val archivedItems: List<HabitItemModel> = emptyList(),
    val expandedCombinationIds: Set<String> = emptySet(),
    val showAddChooser: Boolean = false,
    val habitEditor: HabitEditorDialogState? = null,
    val taskEditor: TaskEditorDialogState? = null,
    val measurablePrompt: MeasurableInputPromptState? = null,
    val taskProgressPrompt: TaskProgressPromptState? = null,
    val showArchivedDialog: Boolean = false,
    val showReorderDialog: Boolean = false,
    val deleteConfirmItemId: String? = null,
    val openedDetailItemId: String? = null,
    val selectedStatsPeriod: StatsPeriod = StatsPeriod.LAST_30_DAYS,
    val openedHabitAnalytics: HabitAnalyticsSummary? = null,
    val openedTaskAnalytics: TaskAnalyticsSummary? = null
) {
    val openedDetailItem: HabitItemModel?
        get() {
            val id = openedDetailItemId ?: return null
            return activeItems.firstOrNull { it.id == id }
                ?: archivedItems.firstOrNull { it.id == id }
        }

    val deleteConfirmItem: HabitItemModel?
        get() {
            val id = deleteConfirmItemId ?: return null
            return activeItems.firstOrNull { it.id == id }
                ?: archivedItems.firstOrNull { it.id == id }
        }

    val hasBlockingOverlay: Boolean
        get() = deleteConfirmItemId != null ||
            measurablePrompt != null ||
            taskProgressPrompt != null ||
            habitEditor != null ||
            taskEditor != null ||
            showArchivedDialog ||
            showReorderDialog ||
            showAddChooser ||
            openedDetailItemId != null
}

sealed class HabitsUiEvent {
    data class ShowMessage(val message: String) : HabitsUiEvent()
}

class HabitsViewModel @JvmOverloads constructor(
    application: Application,
    private val repository: HabitsRepository = HabitsRepository(AppDatabase.getInstance(application).habitsDao()),
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val timeZoneProvider: () -> TimeZone = { TimeZone.getDefault() }
) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(
        HabitsWorkspaceUiState(
            todayIso = HabitLocalCalendar.epochMillisToLocalIso(clock(), timeZoneProvider()),
            dateColumns = buildRecentHabitDateColumns(referenceMillis = clock(), timeZone = timeZoneProvider())
        )
    )
    val uiState: StateFlow<HabitsWorkspaceUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<HabitsUiEvent>(extraBufferCapacity = 16)
    val events: SharedFlow<HabitsUiEvent> = _events.asSharedFlow()

    private val inFlightCellKeys = mutableSetOf<String>()

    init {
        viewModelScope.launch {
            repository.observeActiveItems()
                .catch { err ->
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        errorMessage = err.message ?: "Unable to load habits."
                    )
                }
                .collectLatest { items ->
                    val current = _uiState.value
                    val now = clock()
                    val tz = timeZoneProvider()
                    val todayIso = HabitLocalCalendar.epochMillisToLocalIso(now, tz)
                    val dateColumns = buildRecentHabitDateColumns(referenceMillis = now, timeZone = tz)
                    val gridItems = items.map { item ->
                        HabitsAnalyticsEngine.toGridItem(item, dateColumns, todayIso, tz)
                    }
                    val validComboIds = items
                        .filter { it.mode == HabitMode.HABIT && it.kind == HabitKind.COMBINATION }
                        .map { it.id }
                        .toSet()

                    val updated = current.copy(
                        isLoading = false,
                        errorMessage = null,
                        todayIso = todayIso,
                        dateColumns = dateColumns,
                        activeItems = items,
                        gridItems = gridItems,
                        expandedCombinationIds = current.expandedCombinationIds.intersect(validComboIds)
                    )
                    _uiState.value = recomputeDetailAnalytics(updated, tz)
                }
        }

        viewModelScope.launch {
            repository.observeArchivedItems()
                .catch { /* keep existing archived state on transient error */ }
                .collectLatest { archived ->
                    val updated = _uiState.value.copy(archivedItems = archived)
                    _uiState.value = recomputeDetailAnalytics(updated, timeZoneProvider())
                }
        }
    }

    private fun recomputeDetailAnalytics(
        state: HabitsWorkspaceUiState,
        tz: TimeZone
    ): HabitsWorkspaceUiState {
        val detail = state.openedDetailItem
            ?: return state.copy(
                openedHabitAnalytics = null,
                openedTaskAnalytics = null
            )
        return if (detail.mode == HabitMode.TASK) {
            state.copy(
                openedHabitAnalytics = null,
                openedTaskAnalytics = HabitsAnalyticsEngine.computeTaskAnalytics(
                    task = detail,
                    todayIso = state.todayIso,
                    timeZone = tz
                )
            )
        } else {
            state.copy(
                openedHabitAnalytics = HabitsAnalyticsEngine.computeHabitAnalytics(
                    habit = detail,
                    todayIso = state.todayIso,
                    period = state.selectedStatsPeriod,
                    timeZone = tz
                ),
                openedTaskAnalytics = null
            )
        }
    }

    fun refreshDateWindow() {
        val now = clock()
        val tz = timeZoneProvider()
        val todayIso = HabitLocalCalendar.epochMillisToLocalIso(now, tz)
        val dateColumns = buildRecentHabitDateColumns(referenceMillis = now, timeZone = tz)
        val current = _uiState.value
        val gridItems = current.activeItems.map { item ->
            HabitsAnalyticsEngine.toGridItem(item, dateColumns, todayIso, tz)
        }
        _uiState.value = recomputeDetailAnalytics(
            current.copy(
                todayIso = todayIso,
                dateColumns = dateColumns,
                gridItems = gridItems
            ),
            tz
        )
    }

    // ---- Navigation & Grid Expansion ----

    fun toggleCombinationExpanded(habitId: String) {
        val current = _uiState.value
        val updated = if (habitId in current.expandedCombinationIds) {
            current.expandedCombinationIds - habitId
        } else {
            current.expandedCombinationIds + habitId
        }
        _uiState.value = current.copy(expandedCombinationIds = updated)
    }

    fun openDetail(itemId: String) {
        val current = _uiState.value
        val updated = current.copy(
            openedDetailItemId = itemId,
            showAddChooser = false
        )
        _uiState.value = recomputeDetailAnalytics(updated, timeZoneProvider())
    }

    fun closeDetail() {
        _uiState.value = _uiState.value.copy(
            openedDetailItemId = null,
            openedHabitAnalytics = null,
            openedTaskAnalytics = null
        )
    }

    fun setStatsPeriod(period: StatsPeriod) {
        val updated = _uiState.value.copy(selectedStatsPeriod = period)
        _uiState.value = recomputeDetailAnalytics(updated, timeZoneProvider())
    }

    fun handleBackPress(): Boolean {
        val s = _uiState.value
        return when {
            s.deleteConfirmItemId != null -> {
                dismissDeleteConfirmation()
                true
            }
            s.measurablePrompt != null -> {
                dismissMeasurablePrompt()
                true
            }
            s.taskProgressPrompt != null -> {
                dismissTaskProgressPrompt()
                true
            }
            s.habitEditor != null -> {
                dismissHabitEditor()
                true
            }
            s.taskEditor != null -> {
                dismissTaskEditor()
                true
            }
            s.showArchivedDialog -> {
                dismissArchivedDialog()
                true
            }
            s.showReorderDialog -> {
                dismissReorderDialog()
                true
            }
            s.showAddChooser -> {
                dismissAddChooser()
                true
            }
            s.openedDetailItemId != null -> {
                closeDetail()
                true
            }
            else -> false
        }
    }

    // ---- Add Chooser & Form Editors ----

    fun openAddChooser() {
        _uiState.value = _uiState.value.copy(showAddChooser = true)
    }

    fun dismissAddChooser() {
        _uiState.value = _uiState.value.copy(showAddChooser = false)
    }

    fun openCreateHabitForm() {
        _uiState.value = _uiState.value.copy(
            showAddChooser = false,
            habitEditor = HabitEditorDialogState()
        )
    }

    fun openEditHabitForm(habitId: String) {
        val item = _uiState.value.activeItems.firstOrNull { it.id == habitId }
            ?: _uiState.value.archivedItems.firstOrNull { it.id == habitId }
            ?: return
        if (item.mode != HabitMode.HABIT) return

        _uiState.value = _uiState.value.copy(
            showAddChooser = false,
            habitEditor = HabitEditorDialogState(
                editingHabitId = item.id,
                name = item.name,
                icon = item.icon.orEmpty(),
                notes = item.notes,
                kind = item.kind,
                scheduleType = item.schedule.type,
                weeklyTargetText = (item.schedule.weeklyTargetCount ?: 3).toString(),
                customWeekdays = if (item.schedule.customWeekdays.isNotEmpty()) {
                    item.schedule.customWeekdays
                } else {
                    setOf(HabitWeekday.MONDAY, HabitWeekday.WEDNESDAY, HabitWeekday.FRIDAY)
                },
                specificDatesText = item.schedule.normalizedSpecificDates().joinToString(", "),
                targetComparison = item.measurable?.comparison ?: HabitTargetComparison.AT_LEAST,
                targetValueText = item.measurable?.targetValue?.let { formatHabitNumber(it) } ?: "8",
                targetUnit = item.measurable?.unit.orEmpty(),
                subHabits = item.activeSubHabits.map { sub ->
                    SubHabitFormRowState(
                        localKey = sub.id,
                        existingId = sub.id,
                        name = sub.name,
                        kind = sub.kind,
                        scheduleType = sub.schedule.type,
                        weeklyTargetText = (sub.schedule.weeklyTargetCount ?: 3).toString(),
                        customWeekdays = if (sub.schedule.customWeekdays.isNotEmpty()) {
                            sub.schedule.customWeekdays
                        } else {
                            setOf(HabitWeekday.MONDAY, HabitWeekday.WEDNESDAY, HabitWeekday.FRIDAY)
                        },
                        specificDatesText = sub.schedule.normalizedSpecificDates().joinToString(", "),
                        targetComparison = sub.measurable?.comparison ?: HabitTargetComparison.AT_LEAST,
                        targetValueText = sub.measurable?.targetValue?.let { formatHabitNumber(it) } ?: "10",
                        targetUnit = sub.measurable?.unit.orEmpty(),
                        status = sub.status
                    )
                }
            )
        )
    }

    fun updateHabitEditor(transform: (HabitEditorDialogState) -> HabitEditorDialogState) {
        val current = _uiState.value.habitEditor ?: return
        _uiState.value = _uiState.value.copy(
            habitEditor = transform(current).copy(validationError = null)
        )
    }

    fun dismissHabitEditor() {
        _uiState.value = _uiState.value.copy(habitEditor = null)
    }

    fun saveHabitEditor() {
        val form = _uiState.value.habitEditor ?: return
        if (form.isSaving) return

        val schedule = parseScheduleFromForm(
            type = form.scheduleType,
            weeklyText = form.weeklyTargetText,
            weekdays = form.customWeekdays,
            specificDatesText = form.specificDatesText
        )

        val measurable = if (form.kind == HabitKind.MEASURABLE) {
            val parsedTarget = form.targetValueText.trim().toDoubleOrNull()
            if (parsedTarget == null) {
                _uiState.value = _uiState.value.copy(
                    habitEditor = form.copy(validationError = "Enter a valid numeric target.")
                )
                return
            }
            HabitMeasurableConfig(
                comparison = form.targetComparison,
                targetValue = parsedTarget,
                unit = form.targetUnit.trim()
            )
        } else {
            null
        }

        val subDrafts = if (form.kind == HabitKind.COMBINATION) {
            val list = mutableListOf<SubHabitDraft>()
            for ((idx, sub) in form.subHabits.withIndex()) {
                val subMeasurable = if (sub.kind == HabitKind.MEASURABLE) {
                    val v = sub.targetValueText.trim().toDoubleOrNull()
                    if (v == null) {
                        _uiState.value = _uiState.value.copy(
                            habitEditor = form.copy(validationError = "Sub-habit #${idx + 1} needs a valid numeric target.")
                        )
                        return
                    }
                    HabitMeasurableConfig(
                        comparison = sub.targetComparison,
                        targetValue = v,
                        unit = sub.targetUnit.trim()
                    )
                } else {
                    null
                }
                list.add(
                    SubHabitDraft(
                        id = sub.existingId,
                        name = sub.name,
                        kind = sub.kind,
                        schedule = parseScheduleFromForm(
                            type = sub.scheduleType,
                            weeklyText = sub.weeklyTargetText,
                            weekdays = sub.customWeekdays,
                            specificDatesText = sub.specificDatesText
                        ),
                        measurable = subMeasurable,
                        status = sub.status
                    )
                )
            }
            list
        } else {
            emptyList()
        }

        val draft = HabitDraft(
            id = form.editingHabitId,
            name = form.name,
            icon = form.icon.trim().takeIf { it.isNotEmpty() },
            notes = form.notes,
            kind = form.kind,
            schedule = schedule,
            measurable = measurable,
            subHabits = subDrafts
        )

        _uiState.value = _uiState.value.copy(habitEditor = form.copy(isSaving = true, validationError = null))
        viewModelScope.launch {
            val result = if (form.editingHabitId == null) {
                repository.createHabit(draft)
            } else {
                repository.updateHabit(form.editingHabitId, draft)
            }
            result.onSuccess {
                _uiState.value = _uiState.value.copy(habitEditor = null)
                _events.tryEmit(
                    HabitsUiEvent.ShowMessage(
                        if (form.editingHabitId == null) "Habit saved" else "Habit updated"
                    )
                )
            }.onFailure { err ->
                val latest = _uiState.value.habitEditor ?: return@onFailure
                _uiState.value = _uiState.value.copy(
                    habitEditor = latest.copy(
                        isSaving = false,
                        validationError = err.message ?: "Unable to save habit."
                    )
                )
            }
        }
    }

    fun openCreateTaskForm() {
        _uiState.value = _uiState.value.copy(
            showAddChooser = false,
            taskEditor = TaskEditorDialogState()
        )
    }

    fun openEditTaskForm(taskId: String) {
        val item = _uiState.value.activeItems.firstOrNull { it.id == taskId }
            ?: _uiState.value.archivedItems.firstOrNull { it.id == taskId }
            ?: return
        if (item.mode != HabitMode.TASK) return

        _uiState.value = _uiState.value.copy(
            showAddChooser = false,
            taskEditor = TaskEditorDialogState(
                editingTaskId = item.id,
                name = item.name,
                icon = item.icon.orEmpty(),
                notes = item.notes,
                totalQuotaText = (item.taskTotalQuota ?: 1).toString(),
                unit = item.taskUnit,
                deadlineIso = item.taskDeadlineIso.orEmpty()
            )
        )
    }

    fun updateTaskEditor(transform: (TaskEditorDialogState) -> TaskEditorDialogState) {
        val current = _uiState.value.taskEditor ?: return
        _uiState.value = _uiState.value.copy(
            taskEditor = transform(current).copy(validationError = null)
        )
    }

    fun dismissTaskEditor() {
        _uiState.value = _uiState.value.copy(taskEditor = null)
    }

    fun saveTaskEditor() {
        val form = _uiState.value.taskEditor ?: return
        if (form.isSaving) return

        val quota = form.totalQuotaText.trim().toIntOrNull()
        if (quota == null || quota <= 0) {
            _uiState.value = _uiState.value.copy(
                taskEditor = form.copy(validationError = "Enter a whole-number quota greater than zero.")
            )
            return
        }

        val draft = TaskDraft(
            id = form.editingTaskId,
            name = form.name,
            icon = form.icon.trim().takeIf { it.isNotEmpty() },
            notes = form.notes,
            totalQuota = quota,
            unit = form.unit,
            deadlineIso = form.deadlineIso.trim().takeIf { it.isNotEmpty() }
        )

        _uiState.value = _uiState.value.copy(taskEditor = form.copy(isSaving = true, validationError = null))
        viewModelScope.launch {
            val result = if (form.editingTaskId == null) {
                repository.createTask(draft)
            } else {
                repository.updateTask(form.editingTaskId, draft)
            }
            result.onSuccess {
                _uiState.value = _uiState.value.copy(taskEditor = null)
                _events.tryEmit(
                    HabitsUiEvent.ShowMessage(
                        if (form.editingTaskId == null) "Task saved" else "Task updated"
                    )
                )
            }.onFailure { err ->
                val latest = _uiState.value.taskEditor ?: return@onFailure
                _uiState.value = _uiState.value.copy(
                    taskEditor = latest.copy(
                        isSaving = false,
                        validationError = err.message ?: "Unable to save task."
                    )
                )
            }
        }
    }

    // ---- Grid & Detail Check-Ins ----

    fun onHabitCellClick(habitId: String, dateIso: String) {
        val item = _uiState.value.activeItems.firstOrNull { it.id == habitId } ?: return
        if (item.mode != HabitMode.HABIT || item.status != HabitStatus.ACTIVE) return
        if (dateIso > _uiState.value.todayIso) return

        when (item.kind) {
            HabitKind.YES_NO -> toggleYesNoCell(habitId = habitId, subHabitId = null, dateIso = dateIso)
            HabitKind.MEASURABLE -> openMeasurablePrompt(item, subHabitId = null, dateIso = dateIso)
            HabitKind.COMBINATION -> toggleCombinationExpanded(habitId)
        }
    }

    fun onSubHabitCellClick(habitId: String, subHabitId: String, dateIso: String) {
        val item = _uiState.value.activeItems.firstOrNull { it.id == habitId } ?: return
        if (item.status != HabitStatus.ACTIVE) return
        if (dateIso > _uiState.value.todayIso) return
        val sub = item.activeSubHabits.firstOrNull { it.id == subHabitId } ?: return
        if (sub.status != HabitStatus.ACTIVE) return

        when (sub.kind) {
            HabitKind.YES_NO -> toggleYesNoCell(habitId = habitId, subHabitId = subHabitId, dateIso = dateIso)
            HabitKind.MEASURABLE -> openMeasurablePrompt(item, subHabitId = subHabitId, dateIso = dateIso)
            HabitKind.COMBINATION -> Unit
        }
    }

    private fun toggleYesNoCell(habitId: String, subHabitId: String?, dateIso: String) {
        val key = "$habitId|${subHabitId ?: ""}|$dateIso"
        if (!inFlightCellKeys.add(key)) return
        viewModelScope.launch {
            try {
                repository.toggleYesNoCheckIn(habitId, dateIso, subHabitId)
                    .onFailure { err ->
                        _events.tryEmit(HabitsUiEvent.ShowMessage(err.message ?: "Check-in failed"))
                    }
            } finally {
                inFlightCellKeys.remove(key)
            }
        }
    }

    private fun openMeasurablePrompt(item: HabitItemModel, subHabitId: String?, dateIso: String) {
        val existingRecord = item.records.firstOrNull { it.subHabitId == subHabitId && it.dateIso == dateIso }
        val (title, measurable) = if (subHabitId == null) {
            item.name to item.measurable
        } else {
            val sub = item.activeSubHabits.firstOrNull { it.id == subHabitId } ?: return
            sub.name to sub.measurable
        }
        _uiState.value = _uiState.value.copy(
            measurablePrompt = MeasurableInputPromptState(
                habitId = item.id,
                subHabitId = subHabitId,
                title = title,
                dateIso = dateIso,
                unit = measurable?.unit.orEmpty(),
                targetRuleText = measurable?.formatCompactRule(),
                valueText = existingRecord?.numericValue?.let { formatHabitNumber(it) } ?: "",
                hasExistingRecord = existingRecord != null
            )
        )
    }

    fun updateMeasurablePromptValue(text: String) {
        val prompt = _uiState.value.measurablePrompt ?: return
        _uiState.value = _uiState.value.copy(
            measurablePrompt = prompt.copy(valueText = text, error = null)
        )
    }

    fun dismissMeasurablePrompt() {
        _uiState.value = _uiState.value.copy(measurablePrompt = null)
    }

    fun submitMeasurablePrompt() {
        val prompt = _uiState.value.measurablePrompt ?: return
        if (prompt.isSaving) return
        val parsed = prompt.valueText.trim().toDoubleOrNull()
        if (parsed == null || parsed < 0.0) {
            _uiState.value = _uiState.value.copy(
                measurablePrompt = prompt.copy(error = "Enter a valid non-negative number.")
            )
            return
        }
        _uiState.value = _uiState.value.copy(measurablePrompt = prompt.copy(isSaving = true, error = null))
        viewModelScope.launch {
            repository.recordMeasurableValue(
                habitId = prompt.habitId,
                dateIso = prompt.dateIso,
                value = parsed,
                subHabitId = prompt.subHabitId
            ).onSuccess {
                _uiState.value = _uiState.value.copy(measurablePrompt = null)
            }.onFailure { err ->
                val latest = _uiState.value.measurablePrompt ?: return@onFailure
                _uiState.value = _uiState.value.copy(
                    measurablePrompt = latest.copy(
                        isSaving = false,
                        error = err.message ?: "Unable to save value."
                    )
                )
            }
        }
    }

    fun clearMeasurablePromptRecord() {
        val prompt = _uiState.value.measurablePrompt ?: return
        if (prompt.isSaving) return
        _uiState.value = _uiState.value.copy(measurablePrompt = prompt.copy(isSaving = true))
        viewModelScope.launch {
            repository.clearHabitRecord(prompt.habitId, prompt.dateIso, prompt.subHabitId)
                .onSuccess {
                    _uiState.value = _uiState.value.copy(measurablePrompt = null)
                }
                .onFailure { err ->
                    val latest = _uiState.value.measurablePrompt ?: return@onFailure
                    _uiState.value = _uiState.value.copy(
                        measurablePrompt = latest.copy(
                            isSaving = false,
                            error = err.message ?: "Unable to clear entry."
                        )
                    )
                }
        }
    }

    // ---- Finite Task Progress ----

    fun openTaskProgressPrompt(taskId: String) {
        val item = _uiState.value.activeItems.firstOrNull { it.id == taskId } ?: return
        if (item.mode != HabitMode.TASK || item.status != HabitStatus.ACTIVE) return
        _uiState.value = _uiState.value.copy(
            taskProgressPrompt = TaskProgressPromptState(
                taskId = item.id,
                taskName = item.name,
                currentUnits = item.currentTaskCompletedUnits,
                totalQuota = item.taskTotalQuota ?: 1,
                unitLabel = item.taskUnit,
                deltaText = "1",
                note = ""
            )
        )
    }

    fun updateTaskProgressPrompt(transform: (TaskProgressPromptState) -> TaskProgressPromptState) {
        val prompt = _uiState.value.taskProgressPrompt ?: return
        _uiState.value = _uiState.value.copy(
            taskProgressPrompt = transform(prompt).copy(error = null)
        )
    }

    fun dismissTaskProgressPrompt() {
        _uiState.value = _uiState.value.copy(taskProgressPrompt = null)
    }

    fun submitTaskProgressPrompt() {
        val prompt = _uiState.value.taskProgressPrompt ?: return
        if (prompt.isSaving) return
        val delta = prompt.deltaText.trim().toIntOrNull()
        if (delta == null || delta == 0) {
            _uiState.value = _uiState.value.copy(
                taskProgressPrompt = prompt.copy(error = "Enter a non-zero whole number.")
            )
            return
        }
        _uiState.value = _uiState.value.copy(taskProgressPrompt = prompt.copy(isSaving = true, error = null))
        viewModelScope.launch {
            repository.logTaskProgressIncrement(
                taskId = prompt.taskId,
                deltaUnits = delta,
                note = prompt.note
            ).onSuccess {
                _uiState.value = _uiState.value.copy(taskProgressPrompt = null)
                _events.tryEmit(HabitsUiEvent.ShowMessage("Progress logged"))
            }.onFailure { err ->
                val latest = _uiState.value.taskProgressPrompt ?: return@onFailure
                _uiState.value = _uiState.value.copy(
                    taskProgressPrompt = latest.copy(
                        isSaving = false,
                        error = err.message ?: "Unable to log progress."
                    )
                )
            }
        }
    }

    // ---- Lifecycle Management (Pause / Resume / Archive / Restore / Delete / Reorder) ----

    fun pauseItem(itemId: String) = changeItemStatus(itemId, HabitStatus.PAUSED, "Paused")
    fun resumeItem(itemId: String) = changeItemStatus(itemId, HabitStatus.ACTIVE, "Resumed")
    fun archiveItem(itemId: String) = changeItemStatus(itemId, HabitStatus.ARCHIVED, "Archived")
    fun restoreArchivedItem(itemId: String) = changeItemStatus(itemId, HabitStatus.ACTIVE, "Restored")

    private fun changeItemStatus(itemId: String, status: HabitStatus, successMessage: String) {
        viewModelScope.launch {
            repository.setItemStatus(itemId, status)
                .onSuccess {
                    if (status == HabitStatus.ARCHIVED && _uiState.value.openedDetailItemId == itemId) {
                        closeDetail()
                    }
                    _events.tryEmit(HabitsUiEvent.ShowMessage(successMessage))
                }
                .onFailure { err ->
                    _events.tryEmit(HabitsUiEvent.ShowMessage(err.message ?: "Action failed"))
                }
        }
    }

    fun requestDeleteConfirmation(itemId: String) {
        _uiState.value = _uiState.value.copy(deleteConfirmItemId = itemId)
    }

    fun dismissDeleteConfirmation() {
        _uiState.value = _uiState.value.copy(deleteConfirmItemId = null)
    }

    fun confirmDeleteItem() {
        val targetId = _uiState.value.deleteConfirmItemId ?: return
        viewModelScope.launch {
            repository.softDeleteItem(targetId)
                .onSuccess {
                    val closingDetail = _uiState.value.openedDetailItemId == targetId
                    _uiState.value = _uiState.value.copy(
                        deleteConfirmItemId = null,
                        openedDetailItemId = if (closingDetail) null else _uiState.value.openedDetailItemId,
                        openedHabitAnalytics = if (closingDetail) null else _uiState.value.openedHabitAnalytics,
                        openedTaskAnalytics = if (closingDetail) null else _uiState.value.openedTaskAnalytics
                    )
                    _events.tryEmit(HabitsUiEvent.ShowMessage("Deleted (history preserved safely)"))
                }
                .onFailure { err ->
                    _uiState.value = _uiState.value.copy(deleteConfirmItemId = null)
                    _events.tryEmit(HabitsUiEvent.ShowMessage(err.message ?: "Unable to delete"))
                }
        }
    }

    fun openArchivedDialog() {
        _uiState.value = _uiState.value.copy(showArchivedDialog = true)
    }

    fun dismissArchivedDialog() {
        _uiState.value = _uiState.value.copy(showArchivedDialog = false)
    }

    fun openReorderDialog() {
        _uiState.value = _uiState.value.copy(showReorderDialog = true)
    }

    fun dismissReorderDialog() {
        _uiState.value = _uiState.value.copy(showReorderDialog = false)
    }

    fun moveItemByOffset(itemId: String, delta: Int) {
        val ids = _uiState.value.activeItems.map { it.id }.toMutableList()
        val index = ids.indexOf(itemId)
        if (index < 0) return
        val targetIndex = (index + delta).coerceIn(0, ids.lastIndex)
        if (targetIndex == index) return
        val moved = ids.removeAt(index)
        ids.add(targetIndex, moved)
        viewModelScope.launch {
            repository.reorderItems(ids)
                .onFailure { err ->
                    _events.tryEmit(HabitsUiEvent.ShowMessage(err.message ?: "Unable to reorder"))
                }
        }
    }

    private fun parseScheduleFromForm(
        type: HabitScheduleType,
        weeklyText: String,
        weekdays: Set<HabitWeekday>,
        specificDatesText: String
    ): HabitScheduleConfig = when (type) {
        HabitScheduleType.DAILY -> HabitScheduleConfig(type = HabitScheduleType.DAILY)
        HabitScheduleType.WEEKLY_TARGET -> HabitScheduleConfig(
            type = HabitScheduleType.WEEKLY_TARGET,
            weeklyTargetCount = weeklyText.trim().toIntOrNull()
        )
        HabitScheduleType.CUSTOM_WEEKDAYS -> HabitScheduleConfig(
            type = HabitScheduleType.CUSTOM_WEEKDAYS,
            customWeekdays = weekdays
        )
        HabitScheduleType.SPECIFIC_DATES -> HabitScheduleConfig(
            type = HabitScheduleType.SPECIFIC_DATES,
            specificDates = specificDatesText
                .split(',', '\n')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
        )
    }
}
