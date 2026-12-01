package com.example.ui.habits

import java.text.DecimalFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

/**
 * Represents one of the four date columns in the unified Habits & Tasks grid:
 * Today, Yesterday, 2 days ago, and 3 days ago.
 */
data class HabitsDateColumn(
    val dateIso: String,
    val dayOfWeekShort: String,
    val dayNumber: String,
    val isToday: Boolean,
    val isFuture: Boolean = false
)

/**
 * Generates the four recent date columns ordered [Today, Yesterday, Day-2, Day-3],
 * matching the PWA Loop-Habit grid layout without UTC midnight day-shift bugs.
 */
fun buildRecentHabitDateColumns(
    referenceMillis: Long = System.currentTimeMillis(),
    locale: Locale = Locale.getDefault(),
    timeZone: TimeZone = TimeZone.getDefault()
): List<HabitsDateColumn> {
    val isoFormatter = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
        this.timeZone = timeZone
    }
    val weekdayFormatter = SimpleDateFormat("EEE", locale).apply {
        this.timeZone = timeZone
    }
    val dayNumFormatter = SimpleDateFormat("d", locale).apply {
        this.timeZone = timeZone
    }

    val baseCal = Calendar.getInstance(timeZone, locale).apply {
        timeInMillis = referenceMillis
        set(Calendar.HOUR_OF_DAY, 12)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }

    return (0 until 4).map { offsetDays ->
        val dayCal = (baseCal.clone() as Calendar).apply {
            add(Calendar.DAY_OF_YEAR, -offsetDays)
        }
        val date: Date = dayCal.time
        HabitsDateColumn(
            dateIso = isoFormatter.format(date),
            dayOfWeekShort = weekdayFormatter.format(date).uppercase(locale),
            dayNumber = dayNumFormatter.format(date),
            isToday = offsetDays == 0,
            isFuture = false
        )
    }
}

/**
 * Recurring habit structural types supported by the unified grid UI model.
 */
enum class HabitKind {
    YES_NO,
    MEASURABLE,
    COMBINATION
}

/**
 * Target comparison modes for measurable habits.
 * Explicitly separates At Least, At Most, and Exactly instead of treating all targets as >=.
 */
enum class HabitTargetComparison(
    val label: String,
    val symbol: String
) {
    AT_LEAST("At least", "≥"),
    AT_MOST("At most", "≤"),
    EXACTLY("Exactly", "=");

    fun isTargetMet(recordedValue: Double, targetValue: Double): Boolean = when (this) {
        AT_LEAST -> recordedValue >= targetValue - 1e-6
        AT_MOST -> recordedValue <= targetValue + 1e-6
        EXACTLY -> abs(recordedValue - targetValue) <= 1e-6
    }

    fun formatCompactRule(targetValue: Double, unit: String): String {
        val formattedTarget = formatHabitNumber(targetValue)
        val suffix = if (unit.isBlank()) "" else " $unit"
        return "$label $formattedTarget$suffix"
    }
}

/**
 * Formats whole numbers cleanly without trailing ".0" while keeping decimals readable.
 */
fun formatHabitNumber(value: Double): String {
    val formatter = DecimalFormat("#.##")
    return formatter.format(value)
}

/**
 * Explicit visual and semantic states for a recurring habit's date cell.
 * Paused, inactive, and future states are strictly separated from MissedPast.
 */
sealed class HabitDayCellState {
    data object CompletedCheck : HabitDayCellState()

    data class MeasurableValue(
        val value: Double,
        val displayValue: String,
        val meetsTarget: Boolean,
        val comparison: HabitTargetComparison
    ) : HabitDayCellState()

    data class CombinationPartial(
        val percent: Int
    ) : HabitDayCellState()

    data object MissedPast : HabitDayCellState()
    data object PendingToday : HabitDayCellState()
    data object InactiveScheduled : HabitDayCellState()
    data object FutureDay : HabitDayCellState()
}

/**
 * Pure UI helper resolving a date cell's visual state while enforcing that
 * paused, unscheduled/inactive, and future days are never marked as missed.
 */
fun resolveHabitDayCellState(
    kind: HabitKind,
    isScheduledOnDate: Boolean,
    isPaused: Boolean,
    isToday: Boolean,
    isFuture: Boolean,
    isCompleted: Boolean = false,
    recordedValue: Double? = null,
    targetValue: Double? = null,
    targetComparison: HabitTargetComparison = HabitTargetComparison.AT_LEAST,
    combinationPercent: Int? = null
): HabitDayCellState {
    if (isFuture) return HabitDayCellState.FutureDay
    if (isPaused || !isScheduledOnDate) return HabitDayCellState.InactiveScheduled

    return when (kind) {
        HabitKind.YES_NO -> when {
            isCompleted -> HabitDayCellState.CompletedCheck
            isToday -> HabitDayCellState.PendingToday
            else -> HabitDayCellState.MissedPast
        }

        HabitKind.MEASURABLE -> {
            if (recordedValue != null) {
                val met = if (targetValue != null) {
                    targetComparison.isTargetMet(recordedValue, targetValue)
                } else {
                    recordedValue > 0.0
                }
                HabitDayCellState.MeasurableValue(
                    value = recordedValue,
                    displayValue = formatHabitNumber(recordedValue),
                    meetsTarget = met,
                    comparison = targetComparison
                )
            } else if (isToday) {
                HabitDayCellState.PendingToday
            } else {
                HabitDayCellState.MissedPast
            }
        }

        HabitKind.COMBINATION -> {
            val pct = combinationPercent?.coerceIn(0, 100) ?: 0
            when {
                pct >= 100 -> HabitDayCellState.CompletedCheck
                pct > 0 -> HabitDayCellState.CombinationPartial(pct)
                isToday -> HabitDayCellState.PendingToday
                else -> HabitDayCellState.MissedPast
            }
        }
    }
}

/**
 * Finite Task lifecycle states (separate from recurring habit daily streaks).
 */
enum class TaskQuotaStatus(val label: String) {
    NOT_STARTED("Not started"),
    IN_PROGRESS("In progress"),
    COMPLETED("Completed")
}

/**
 * Indented sub-habit row displayed inline beneath an expanded Combination habit.
 * Its [dayCells] align 1:1 with the parent grid's four date columns.
 */
data class SubHabitGridRow(
    val id: String,
    val name: String,
    val kind: HabitKind = HabitKind.YES_NO,
    val targetLabel: String? = null,
    val isPaused: Boolean = false,
    val progressFraction: Float = 0f,
    val dayCells: List<HabitDayCellState> = emptyList(),
    val dayHasNotes: List<Boolean> = emptyList()
)

/**
 * Unified row model allowing both recurring Habits and finite Tasks to render
 * in a single vertically scrolling grid without conflating their semantics.
 */
sealed interface HabitGridItem {
    val id: String
    val name: String
    val icon: String?

    data class HabitRow(
        override val id: String,
        override val name: String,
        override val icon: String? = null,
        val kind: HabitKind,
        val scheduleSummary: String,
        val targetSummary: String? = null,
        val targetComparison: HabitTargetComparison? = null,
        val tags: List<String> = emptyList(),
        val isPaused: Boolean = false,
        val isArchived: Boolean = false,
        val progressFraction: Float = 0f,
        val dayCells: List<HabitDayCellState> = emptyList(),
        val dayHasNotes: List<Boolean> = emptyList(),
        val subHabits: List<SubHabitGridRow> = emptyList()
    ) : HabitGridItem

    data class TaskRow(
        override val id: String,
        override val name: String,
        override val icon: String? = null,
        val completedUnits: Int,
        val totalQuota: Int,
        val unitLabel: String,
        val deadlineLabel: String? = null,
        val status: TaskQuotaStatus,
        val isPaused: Boolean = false,
        val isArchived: Boolean = false,
        val dailyUnits: List<Int> = List(4) { 0 }
    ) : HabitGridItem {
        val progressFraction: Float
            get() = if (totalQuota <= 0) 0f else (completedUnits.toFloat() / totalQuota.toFloat()).coerceIn(0f, 1f)

        val progressPercent: Int
            get() = (progressFraction * 100f).toInt()

        fun formatCompactSummary(): String {
            val quotaText = if (unitLabel.isBlank()) {
                "$completedUnits / $totalQuota"
            } else {
                "$completedUnits / $totalQuota $unitLabel"
            }
            return if (!deadlineLabel.isNullOrBlank()) {
                "$quotaText · $deadlineLabel"
            } else {
                quotaText
            }
        }
    }
}

/**
 * Chooser steps for initiating New Habit vs New Task creation.
 */
enum class HabitsAddDialogStep {
    CHOOSE_TYPE,
    HABIT_UNAVAILABLE,
    TASK_UNAVAILABLE
}
