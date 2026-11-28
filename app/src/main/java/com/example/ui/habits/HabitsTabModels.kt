package com.example.ui.habits

/**
 * Top-level section switcher inside the Habits tab.
 * Keeps recurring Habits clearly distinct from finite quota-based Tasks.
 */
enum class HabitsSection(val label: String) {
    HABITS("Habits"),
    TASKS("Tasks")
}

/**
 * Planned habit types reflected in the UI foundation hierarchy.
 * Mirrors the product direction (Yes/No, Measurable, Combination) without implementing
 * a persistence or scheduling engine in this stage.
 */
enum class HabitKindLabel(val label: String) {
    YES_NO("Yes / No"),
    MEASURABLE("Measurable"),
    COMBINATION("Combination")
}

/**
 * Visual states demonstrated in isolated design-only Habit preview rows.
 */
enum class HabitPreviewStatus(val label: String) {
    COMPLETED("Completed"),
    INCOMPLETE("Pending"),
    PAUSED("Paused")
}

/**
 * Visual states demonstrated in isolated design-only Task preview rows.
 */
enum class TaskPreviewStatus(val label: String) {
    IN_PROGRESS("In progress"),
    NOT_STARTED("Not started"),
    COMPLETED("Completed")
}

/**
 * UI-only dialog descriptor for honest planned Add Habit / Add Task entry points.
 */
enum class HabitsPlannedAddTarget {
    CHOOSE_MODE,
    HABIT,
    TASK
}

/**
 * Strictly isolated preview-only model demonstrating the intended Habit card hierarchy.
 * Never persisted to Room or mixed with real user data.
 */
data class PreviewHabitItem(
    val id: String,
    val title: String,
    val kind: HabitKindLabel,
    val scheduleLabel: String,
    val targetSummary: String,
    val progressFraction: Float?,
    val status: HabitPreviewStatus,
    val subHabitSummaries: List<String> = emptyList(),
    val noteHint: String? = null
)

/**
 * Strictly isolated preview-only model demonstrating the intended finite Task card hierarchy.
 * Never persisted to Room or mixed with real user data.
 */
data class PreviewTaskItem(
    val id: String,
    val title: String,
    val completedUnits: Int,
    val totalQuota: Int,
    val unitLabel: String,
    val deadlineLabel: String,
    val status: TaskPreviewStatus,
    val noteHint: String? = null
) {
    val progressFraction: Float
        get() = if (totalQuota <= 0) 0f else (completedUnits.toFloat() / totalQuota.toFloat()).coerceIn(0f, 1f)

    val progressPercent: Int
        get() = (progressFraction * 100f).toInt()
}

/**
 * Read-only, design-only fixtures used solely inside the explicitly badged Layout Preview
 * section and Compose @Preview functions. Never treated as real user records.
 */
internal object HabitsDesignPreviewFixtures {
    val sampleHabits: List<PreviewHabitItem> = listOf(
        PreviewHabitItem(
            id = "preview_habit_completed",
            title = "Morning Walk",
            kind = HabitKindLabel.YES_NO,
            scheduleLabel = "Daily",
            targetSummary = "Done for today",
            progressFraction = 1f,
            status = HabitPreviewStatus.COMPLETED
        ),
        PreviewHabitItem(
            id = "preview_habit_measurable",
            title = "Drink Water",
            kind = HabitKindLabel.MEASURABLE,
            scheduleLabel = "Daily",
            targetSummary = "At least 8 glasses • 5 / 8 today",
            progressFraction = 5f / 8f,
            status = HabitPreviewStatus.INCOMPLETE
        ),
        PreviewHabitItem(
            id = "preview_habit_combination",
            title = "Evening Wind-Down",
            kind = HabitKindLabel.COMBINATION,
            scheduleLabel = "Mon, Wed, Fri",
            targetSummary = "1 / 3 routine steps done",
            progressFraction = 1f / 3f,
            status = HabitPreviewStatus.INCOMPLETE,
            subHabitSummaries = listOf("Read 20 min", "Stretch", "Journal")
        ),
        PreviewHabitItem(
            id = "preview_habit_paused",
            title = "Long Run",
            kind = HabitKindLabel.MEASURABLE,
            scheduleLabel = "Weekly (schedule paused)",
            targetSummary = "At least 10 km • Paused",
            progressFraction = 0f,
            status = HabitPreviewStatus.PAUSED,
            noteHint = "Paused habits stay visible without counting against active progress."
        )
    )

    val sampleTasks: List<PreviewTaskItem> = listOf(
        PreviewTaskItem(
            id = "preview_task_reading",
            title = "Read 12 Chapters",
            completedUnits = 7,
            totalQuota = 12,
            unitLabel = "chapters",
            deadlineLabel = "Due in 9 days",
            status = TaskPreviewStatus.IN_PROGRESS
        ),
        PreviewTaskItem(
            id = "preview_task_lessons",
            title = "Complete 5 Lessons",
            completedUnits = 1,
            totalQuota = 5,
            unitLabel = "lessons",
            deadlineLabel = "Deadline: Dec 15",
            status = TaskPreviewStatus.IN_PROGRESS
        ),
        PreviewTaskItem(
            id = "preview_task_exercises",
            title = "Finish 20 Exercises",
            completedUnits = 20,
            totalQuota = 20,
            unitLabel = "exercises",
            deadlineLabel = "Quota reached",
            status = TaskPreviewStatus.COMPLETED
        )
    )
}
