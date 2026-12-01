package com.example.data.habits

import com.example.data.db.HabitBundleRelation
import com.example.data.db.HabitConfigRevisionEntity
import com.example.data.db.HabitEntity
import com.example.data.db.HabitRecordEntity
import com.example.data.db.HabitSubHabitEntity
import com.example.data.db.TaskProgressLogEntity
import com.example.ui.habits.HabitKind
import com.example.ui.habits.HabitTargetComparison
import com.example.ui.habits.TaskQuotaStatus
import com.example.ui.habits.formatHabitNumber
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

enum class HabitMode {
    HABIT,
    TASK;

    companion object {
        fun fromStorage(raw: String?): HabitMode =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: HABIT
    }
}

enum class HabitStatus(val label: String) {
    ACTIVE("Active"),
    PAUSED("Paused"),
    ARCHIVED("Archived");

    companion object {
        fun fromStorage(raw: String?): HabitStatus =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: ACTIVE
    }
}

enum class HabitScheduleType(val label: String) {
    DAILY("Daily"),
    WEEKLY_TARGET("Weekly target"),
    CUSTOM_WEEKDAYS("Custom days"),
    SPECIFIC_DATES("Specific dates");

    companion object {
        fun fromStorage(raw: String?): HabitScheduleType =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: DAILY
    }
}

/**
 * ISO-8601 Monday..Sunday weekday mapping with stable bit positions (0..6).
 */
enum class HabitWeekday(
    val bitIndex: Int,
    val shortLabel: String,
    val calendarDayOfWeek: Int
) {
    MONDAY(0, "Mon", Calendar.MONDAY),
    TUESDAY(1, "Tue", Calendar.TUESDAY),
    WEDNESDAY(2, "Wed", Calendar.WEDNESDAY),
    THURSDAY(3, "Thu", Calendar.THURSDAY),
    FRIDAY(4, "Fri", Calendar.FRIDAY),
    SATURDAY(5, "Sat", Calendar.SATURDAY),
    SUNDAY(6, "Sun", Calendar.SUNDAY);

    val bitMask: Int get() = 1 shl bitIndex

    companion object {
        fun fromCalendarDayOfWeek(dayOfWeek: Int): HabitWeekday =
            entries.firstOrNull { it.calendarDayOfWeek == dayOfWeek } ?: MONDAY

        fun fromBitMask(mask: Int): Set<HabitWeekday> =
            entries.filterTo(LinkedHashSet()) { (mask and it.bitMask) != 0 }

        fun toBitMask(days: Set<HabitWeekday>): Int =
            days.fold(0) { acc, day -> acc or day.bitMask }
    }
}

data class HabitScheduleConfig(
    val type: HabitScheduleType = HabitScheduleType.DAILY,
    val weeklyTargetCount: Int? = null,
    val customWeekdays: Set<HabitWeekday> = emptySet(),
    val specificDates: List<String> = emptyList()
) {
    fun normalizedSpecificDates(): List<String> =
        specificDates
            .map { it.trim() }
            .filter { HabitLocalCalendar.isValidIsoDate(it) }
            .distinct()
            .sorted()

    fun formatCompactSummary(): String = when (type) {
        HabitScheduleType.DAILY -> "Daily"
        HabitScheduleType.WEEKLY_TARGET -> {
            val count = (weeklyTargetCount ?: 1).coerceIn(1, 7)
            "$count× / week"
        }
        HabitScheduleType.CUSTOM_WEEKDAYS -> {
            val ordered = HabitWeekday.entries.filter { it in customWeekdays }
            when {
                ordered.isEmpty() -> "Custom days"
                ordered.size == 7 -> "Every day"
                ordered == listOf(
                    HabitWeekday.MONDAY,
                    HabitWeekday.TUESDAY,
                    HabitWeekday.WEDNESDAY,
                    HabitWeekday.THURSDAY,
                    HabitWeekday.FRIDAY
                ) -> "Weekdays"
                ordered == listOf(HabitWeekday.SATURDAY, HabitWeekday.SUNDAY) -> "Weekends"
                else -> ordered.joinToString(", ") { it.shortLabel }
            }
        }
        HabitScheduleType.SPECIFIC_DATES -> {
            val dates = normalizedSpecificDates()
            when (dates.size) {
                0 -> "Specific dates"
                1 -> dates.first()
                else -> "${dates.size} specific dates"
            }
        }
    }

    companion object {
        fun fromStorage(
            scheduleTypeRaw: String?,
            weeklyTargetCount: Int?,
            customWeekdaysMask: Int,
            specificDatesCsv: String
        ): HabitScheduleConfig {
            val type = HabitScheduleType.fromStorage(scheduleTypeRaw)
            val parsedDates = specificDatesCsv
                .split(',')
                .map { it.trim() }
                .filter { HabitLocalCalendar.isValidIsoDate(it) }
                .distinct()
                .sorted()
            return HabitScheduleConfig(
                type = type,
                weeklyTargetCount = if (type == HabitScheduleType.WEEKLY_TARGET) {
                    (weeklyTargetCount ?: 3).coerceIn(1, 7)
                } else {
                    null
                },
                customWeekdays = if (type == HabitScheduleType.CUSTOM_WEEKDAYS) {
                    HabitWeekday.fromBitMask(customWeekdaysMask)
                } else {
                    emptySet()
                },
                specificDates = if (type == HabitScheduleType.SPECIFIC_DATES) {
                    parsedDates
                } else {
                    emptyList()
                }
            )
        }
    }
}

data class HabitMeasurableConfig(
    val comparison: HabitTargetComparison = HabitTargetComparison.AT_LEAST,
    val targetValue: Double,
    val unit: String = ""
) {
    fun formatCompactRule(): String = comparison.formatCompactRule(targetValue, unit.trim())

    fun formatShortBadge(): String {
        val num = formatHabitNumber(targetValue)
        val suffix = if (unit.isBlank()) "" else " ${unit.trim()}"
        return "${comparison.symbol} $num$suffix"
    }

    fun isMet(recordedValue: Double): Boolean = comparison.isTargetMet(recordedValue, targetValue)
}

data class HabitConfigSnapshot(
    val id: String,
    val habitId: String,
    val subHabitId: String?,
    val effectiveFromDateIso: String,
    val effectiveFromEpochMs: Long,
    val status: HabitStatus,
    val schedule: HabitScheduleConfig,
    val measurable: HabitMeasurableConfig?
)

data class HabitSubHabitModel(
    val id: String,
    val parentHabitId: String,
    val name: String,
    val kind: HabitKind,
    val schedule: HabitScheduleConfig,
    val measurable: HabitMeasurableConfig?,
    val status: HabitStatus,
    val isDeleted: Boolean,
    val sortOrder: Int,
    val createdAt: Long,
    val modifiedAt: Long
)

data class HabitRecordModel(
    val id: String,
    val habitId: String,
    val subHabitId: String?,
    val dateIso: String,
    val recordKind: HabitKind,
    val isCompleted: Boolean?,
    val numericValue: Double?,
    val snapshotComparison: HabitTargetComparison?,
    val snapshotTargetValue: Double?,
    val snapshotTargetUnit: String,
    val note: String = "",
    val recordedAt: Long,
    val updatedAt: Long
)

data class TaskProgressLogModel(
    val id: String,
    val habitId: String,
    val dateIso: String,
    val deltaUnits: Int,
    val resultingTotalUnits: Int,
    val note: String,
    val recordedAt: Long
)

data class HabitItemModel(
    val id: String,
    val name: String,
    val icon: String?,
    val notes: String,
    val mode: HabitMode,
    val kind: HabitKind,
    val status: HabitStatus,
    val isDeleted: Boolean,
    val deletedAt: Long?,
    val sortOrder: Int,
    val schedule: HabitScheduleConfig,
    val measurable: HabitMeasurableConfig?,
    val taskTotalQuota: Int?,
    val taskUnit: String,
    val taskDeadlineIso: String?,
    val taskCompletedAt: Long?,
    val pausedAt: Long?,
    val archivedAt: Long?,
    val createdAt: Long,
    val modifiedAt: Long,
    val subHabits: List<HabitSubHabitModel> = emptyList(),
    val revisions: List<HabitConfigSnapshot> = emptyList(),
    val records: List<HabitRecordModel> = emptyList(),
    val taskLogs: List<TaskProgressLogModel> = emptyList()
) {
    val activeSubHabits: List<HabitSubHabitModel>
        get() = subHabits
            .filterNot { it.isDeleted }
            .sortedWith(compareBy<HabitSubHabitModel> { it.sortOrder }.thenBy { it.createdAt }.thenBy { it.id })

    val currentTaskCompletedUnits: Int
        get() = taskLogs.sumOf { it.deltaUnits }.coerceAtLeast(0)

    val taskQuotaStatus: TaskQuotaStatus
        get() {
            val quota = taskTotalQuota ?: 0
            val done = currentTaskCompletedUnits
            return when {
                quota > 0 && done >= quota -> TaskQuotaStatus.COMPLETED
                done > 0 -> TaskQuotaStatus.IN_PROGRESS
                else -> TaskQuotaStatus.NOT_STARTED
            }
        }
}

data class SubHabitDraft(
    val id: String? = null,
    val name: String,
    val kind: HabitKind = HabitKind.YES_NO,
    val schedule: HabitScheduleConfig = HabitScheduleConfig(),
    val measurable: HabitMeasurableConfig? = null,
    val status: HabitStatus = HabitStatus.ACTIVE
)

data class HabitDraft(
    val id: String? = null,
    val name: String,
    val icon: String? = null,
    val notes: String = "",
    val kind: HabitKind = HabitKind.YES_NO,
    val schedule: HabitScheduleConfig = HabitScheduleConfig(),
    val measurable: HabitMeasurableConfig? = null,
    val subHabits: List<SubHabitDraft> = emptyList()
)

data class TaskDraft(
    val id: String? = null,
    val name: String,
    val icon: String? = null,
    val notes: String = "",
    val totalQuota: Int,
    val unit: String = "",
    val deadlineIso: String? = null
)

sealed class HabitValidationResult {
    data object Valid : HabitValidationResult()
    data class Invalid(val message: String) : HabitValidationResult()
}

data class BulkHabitActionResult(
    val succeededIds: List<String>,
    val failedItems: Map<String, String>
) {
    val allSucceeded: Boolean get() = failedItems.isEmpty() && succeededIds.isNotEmpty()
    val hasFailures: Boolean get() = failedItems.isNotEmpty()
}

object HabitsValidator {
    const val MAX_DAILY_NOTE_LENGTH = 500

    fun validateHabitDraft(draft: HabitDraft): HabitValidationResult {
        val trimmedName = draft.name.trim()
        if (trimmedName.isEmpty()) {
            return HabitValidationResult.Invalid("Habit name cannot be empty.")
        }
        val scheduleCheck = validateSchedule(draft.schedule)
        if (scheduleCheck is HabitValidationResult.Invalid) return scheduleCheck

        if (draft.kind == HabitKind.MEASURABLE) {
            val m = draft.measurable
                ?: return HabitValidationResult.Invalid("Measurable habits require a numeric target.")
            val targetCheck = validateMeasurableConfig(m)
            if (targetCheck is HabitValidationResult.Invalid) return targetCheck
        }

        if (draft.kind == HabitKind.COMBINATION) {
            if (draft.subHabits.isEmpty()) {
                return HabitValidationResult.Invalid("Combination habits require at least one sub-habit.")
            }
            for ((index, child) in draft.subHabits.withIndex()) {
                if (child.name.trim().isEmpty()) {
                    return HabitValidationResult.Invalid("Sub-habit #${index + 1} name cannot be empty.")
                }
                if (child.kind == HabitKind.COMBINATION) {
                    return HabitValidationResult.Invalid("Sub-habits cannot be nested combinations.")
                }
                val childScheduleCheck = validateSchedule(child.schedule)
                if (childScheduleCheck is HabitValidationResult.Invalid) return childScheduleCheck
                if (child.kind == HabitKind.MEASURABLE) {
                    val cm = child.measurable
                        ?: return HabitValidationResult.Invalid("Sub-habit '${child.name.trim()}' requires a numeric target.")
                    val childTargetCheck = validateMeasurableConfig(cm)
                    if (childTargetCheck is HabitValidationResult.Invalid) return childTargetCheck
                }
            }
        }

        return HabitValidationResult.Valid
    }

    fun validateTaskDraft(draft: TaskDraft): HabitValidationResult {
        if (draft.name.trim().isEmpty()) {
            return HabitValidationResult.Invalid("Task name cannot be empty.")
        }
        if (draft.totalQuota <= 0) {
            return HabitValidationResult.Invalid("Task quota must be greater than zero.")
        }
        val deadline = draft.deadlineIso?.trim().orEmpty()
        if (deadline.isNotEmpty() && !HabitLocalCalendar.isValidIsoDate(deadline)) {
            return HabitValidationResult.Invalid("Deadline must be a valid YYYY-MM-DD date.")
        }
        return HabitValidationResult.Valid
    }

    fun validateSchedule(schedule: HabitScheduleConfig): HabitValidationResult {
        return when (schedule.type) {
            HabitScheduleType.DAILY -> HabitValidationResult.Valid
            HabitScheduleType.WEEKLY_TARGET -> {
                val target = schedule.weeklyTargetCount
                if (target == null || target !in 1..7) {
                    HabitValidationResult.Invalid("Weekly target must be between 1 and 7 days per week.")
                } else {
                    HabitValidationResult.Valid
                }
            }
            HabitScheduleType.CUSTOM_WEEKDAYS -> {
                if (schedule.customWeekdays.isEmpty()) {
                    HabitValidationResult.Invalid("Select at least one weekday for custom schedules.")
                } else {
                    HabitValidationResult.Valid
                }
            }
            HabitScheduleType.SPECIFIC_DATES -> {
                if (schedule.specificDates.isEmpty()) {
                    HabitValidationResult.Invalid("Add at least one valid YYYY-MM-DD date.")
                } else if (schedule.specificDates.any { !HabitLocalCalendar.isValidIsoDate(it.trim()) }) {
                    HabitValidationResult.Invalid("All specific dates must use valid YYYY-MM-DD format.")
                } else {
                    HabitValidationResult.Valid
                }
            }
        }
    }

    fun validateMeasurableConfig(config: HabitMeasurableConfig): HabitValidationResult {
        if (config.targetValue.isNaN() || config.targetValue.isInfinite()) {
            return HabitValidationResult.Invalid("Target value must be a valid number.")
        }
        if (config.targetValue < 0.0) {
            return HabitValidationResult.Invalid("Target value cannot be negative.")
        }
        if (config.comparison == HabitTargetComparison.AT_LEAST && config.targetValue <= 0.0) {
            return HabitValidationResult.Invalid("'At least' target must be greater than zero.")
        }
        return HabitValidationResult.Valid
    }

    fun validateRecordedMeasurableValue(value: Double): HabitValidationResult {
        if (value.isNaN() || value.isInfinite()) {
            return HabitValidationResult.Invalid("Recorded value must be a finite number.")
        }
        if (value < 0.0) {
            return HabitValidationResult.Invalid("Recorded value cannot be negative.")
        }
        return HabitValidationResult.Valid
    }

    fun validateDailyNote(note: String): HabitValidationResult {
        if (note.trim().length > MAX_DAILY_NOTE_LENGTH) {
            return HabitValidationResult.Invalid("Daily note cannot exceed $MAX_DAILY_NOTE_LENGTH characters.")
        }
        return HabitValidationResult.Valid
    }
}

/**
 * API 24-safe local calendar & ISO-8601 week (Monday..Sunday) date utility.
 * Always operates at local noon (12:00:00) to stay immune to DST 23h/25h transitions
 * and avoids UTC midnight day-shift bugs.
 */
object HabitLocalCalendar {
    private val ISO_REGEX = Regex("^\\d{4}-\\d{2}-\\d{2}$")

    fun isValidIsoDate(dateIso: String): Boolean {
        if (!ISO_REGEX.matches(dateIso)) return false
        return parseIsoToLocalNoonCalendar(dateIso, TimeZone.getDefault()) != null
    }

    fun epochMillisToLocalIso(
        epochMs: Long,
        timeZone: TimeZone = TimeZone.getDefault()
    ): String {
        val cal = Calendar.getInstance(timeZone, Locale.US).apply {
            timeInMillis = epochMs
        }
        return formatCalendarIso(cal)
    }

    fun formatCalendarIso(cal: Calendar): String {
        val y = cal.get(Calendar.YEAR)
        val m = cal.get(Calendar.MONTH) + 1
        val d = cal.get(Calendar.DAY_OF_MONTH)
        return String.format(Locale.US, "%04d-%02d-%02d", y, m, d)
    }

    fun parseIsoToLocalNoonCalendar(
        dateIso: String,
        timeZone: TimeZone = TimeZone.getDefault()
    ): Calendar? {
        if (!ISO_REGEX.matches(dateIso)) return null
        val parts = dateIso.split('-')
        val year = parts[0].toIntOrNull() ?: return null
        val month = parts[1].toIntOrNull() ?: return null
        val day = parts[2].toIntOrNull() ?: return null
        if (month !in 1..12 || day !in 1..31) return null
        val cal = Calendar.getInstance(timeZone, Locale.US).apply {
            isLenient = false
            clear()
            set(year, month - 1, day, 12, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return try {
            val resolvedYear = cal.get(Calendar.YEAR)
            val resolvedMonth = cal.get(Calendar.MONTH) + 1
            val resolvedDay = cal.get(Calendar.DAY_OF_MONTH)
            if (resolvedYear == year && resolvedMonth == month && resolvedDay == day) {
                cal
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    fun addDays(
        dateIso: String,
        deltaDays: Int,
        timeZone: TimeZone = TimeZone.getDefault()
    ): String {
        val cal = parseIsoToLocalNoonCalendar(dateIso, timeZone) ?: return dateIso
        cal.add(Calendar.DAY_OF_YEAR, deltaDays)
        return formatCalendarIso(cal)
    }

    fun daysBetween(
        startIso: String,
        endIso: String,
        timeZone: TimeZone = TimeZone.getDefault()
    ): Int {
        val startCal = parseIsoToLocalNoonCalendar(startIso, timeZone) ?: return 0
        val endCal = parseIsoToLocalNoonCalendar(endIso, timeZone) ?: return 0
        // Using UTC-normalized Y/M/D noon epoch avoids DST hour drift across months/years
        val utcStart = Calendar.getInstance(TimeZone.getTimeZone("UTC"), Locale.US).apply {
            clear()
            set(startCal.get(Calendar.YEAR), startCal.get(Calendar.MONTH), startCal.get(Calendar.DAY_OF_MONTH), 12, 0, 0)
        }
        val utcEnd = Calendar.getInstance(TimeZone.getTimeZone("UTC"), Locale.US).apply {
            clear()
            set(endCal.get(Calendar.YEAR), endCal.get(Calendar.MONTH), endCal.get(Calendar.DAY_OF_MONTH), 12, 0, 0)
        }
        return ((utcEnd.timeInMillis - utcStart.timeInMillis) / 86_400_000L).toInt()
    }

    fun weekdayOf(
        dateIso: String,
        timeZone: TimeZone = TimeZone.getDefault()
    ): HabitWeekday {
        val cal = parseIsoToLocalNoonCalendar(dateIso, timeZone) ?: return HabitWeekday.MONDAY
        return HabitWeekday.fromCalendarDayOfWeek(cal.get(Calendar.DAY_OF_WEEK))
    }

    /**
     * Returns the Monday (`yyyy-MM-dd`) starting the ISO Monday-Sunday calendar week
     * containing [dateIso] in [timeZone].
     */
    fun weekStartMondayIso(
        dateIso: String,
        timeZone: TimeZone = TimeZone.getDefault()
    ): String {
        val weekday = weekdayOf(dateIso, timeZone)
        return addDays(dateIso, -weekday.bitIndex, timeZone)
    }

    fun weekEndSundayIso(
        dateIso: String,
        timeZone: TimeZone = TimeZone.getDefault()
    ): String {
        val monday = weekStartMondayIso(dateIso, timeZone)
        return addDays(monday, 6, timeZone)
    }

    fun datesInRangeInclusive(
        startIso: String,
        endIso: String,
        timeZone: TimeZone = TimeZone.getDefault()
    ): List<String> {
        if (startIso > endIso) return emptyList()
        val span = daysBetween(startIso, endIso, timeZone)
        if (span < 0) return emptyList()
        return (0..span).map { offset -> addDays(startIso, offset, timeZone) }
    }

    fun formatShortDisplayDate(
        dateIso: String,
        locale: Locale = Locale.getDefault(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): String {
        val cal = parseIsoToLocalNoonCalendar(dateIso, timeZone) ?: return dateIso
        val fmt = SimpleDateFormat("MMM d", locale).apply {
            this.timeZone = timeZone
        }
        return fmt.format(cal.time)
    }

    fun formatDeadlineLabel(
        deadlineIso: String?,
        todayIso: String,
        isCompleted: Boolean,
        timeZone: TimeZone = TimeZone.getDefault()
    ): String? {
        if (deadlineIso.isNullOrBlank() || !isValidIsoDate(deadlineIso)) return null
        if (isCompleted) return "Due ${formatShortDisplayDate(deadlineIso, timeZone = timeZone)}"
        val diff = daysBetween(todayIso, deadlineIso, timeZone)
        return when {
            diff == 0 -> "Due today"
            diff == 1 -> "Due tomorrow"
            diff > 1 -> "Due in $diff days"
            diff == -1 -> "Overdue by 1 day"
            else -> "Overdue by ${abs(diff)} days"
        }
    }
}

fun HabitBundleRelation.toDomainModel(): HabitItemModel {
    val mode = HabitMode.fromStorage(habit.mode)
    val kind = HabitKind.entries.firstOrNull { it.name.equals(habit.kind, ignoreCase = true) }
        ?: HabitKind.YES_NO
    val status = HabitStatus.fromStorage(habit.status)
    val schedule = HabitScheduleConfig.fromStorage(
        scheduleTypeRaw = habit.scheduleType,
        weeklyTargetCount = habit.weeklyTargetCount,
        customWeekdaysMask = habit.customWeekdaysMask,
        specificDatesCsv = habit.specificDatesCsv
    )
    val measurable = if (kind == HabitKind.MEASURABLE && habit.targetValue != null) {
        HabitMeasurableConfig(
            comparison = HabitTargetComparison.entries.firstOrNull {
                it.name.equals(habit.targetComparison, ignoreCase = true)
            } ?: HabitTargetComparison.AT_LEAST,
            targetValue = habit.targetValue,
            unit = habit.targetUnit
        )
    } else {
        null
    }

    val mappedSubHabits = subHabits.map { sub ->
        val subKind = HabitKind.entries.firstOrNull { it.name.equals(sub.kind, ignoreCase = true) }
            ?.takeIf { it != HabitKind.COMBINATION }
            ?: HabitKind.YES_NO
        HabitSubHabitModel(
            id = sub.id,
            parentHabitId = sub.parentHabitId,
            name = sub.name,
            kind = subKind,
            schedule = HabitScheduleConfig.fromStorage(
                scheduleTypeRaw = sub.scheduleType,
                weeklyTargetCount = sub.weeklyTargetCount,
                customWeekdaysMask = sub.customWeekdaysMask,
                specificDatesCsv = sub.specificDatesCsv
            ),
            measurable = if (subKind == HabitKind.MEASURABLE && sub.targetValue != null) {
                HabitMeasurableConfig(
                    comparison = HabitTargetComparison.entries.firstOrNull {
                        it.name.equals(sub.targetComparison, ignoreCase = true)
                    } ?: HabitTargetComparison.AT_LEAST,
                    targetValue = sub.targetValue,
                    unit = sub.targetUnit
                )
            } else {
                null
            },
            status = HabitStatus.fromStorage(sub.status),
            isDeleted = sub.isDeleted,
            sortOrder = sub.sortOrder,
            createdAt = sub.createdAt,
            modifiedAt = sub.modifiedAt
        )
    }.sortedWith(compareBy<HabitSubHabitModel> { it.sortOrder }.thenBy { it.createdAt }.thenBy { it.id })

    val mappedRevisions = revisions.map { rev ->
        HabitConfigSnapshot(
            id = rev.id,
            habitId = rev.habitId,
            subHabitId = rev.subHabitId,
            effectiveFromDateIso = rev.effectiveFromDateIso,
            effectiveFromEpochMs = rev.effectiveFromEpochMs,
            status = HabitStatus.fromStorage(rev.status),
            schedule = HabitScheduleConfig.fromStorage(
                scheduleTypeRaw = rev.scheduleType,
                weeklyTargetCount = rev.weeklyTargetCount,
                customWeekdaysMask = rev.customWeekdaysMask,
                specificDatesCsv = rev.specificDatesCsv
            ),
            measurable = if (rev.targetValue != null) {
                HabitMeasurableConfig(
                    comparison = HabitTargetComparison.entries.firstOrNull {
                        it.name.equals(rev.targetComparison, ignoreCase = true)
                    } ?: HabitTargetComparison.AT_LEAST,
                    targetValue = rev.targetValue,
                    unit = rev.targetUnit
                )
            } else {
                null
            }
        )
    }.sortedWith(compareBy<HabitConfigSnapshot> { it.effectiveFromDateIso }.thenBy { it.effectiveFromEpochMs })

    val mappedRecords = records.map { rec ->
        HabitRecordModel(
            id = rec.id,
            habitId = rec.habitId,
            subHabitId = rec.subHabitId,
            dateIso = rec.dateIso,
            recordKind = HabitKind.entries.firstOrNull { it.name.equals(rec.recordKind, ignoreCase = true) }
                ?: HabitKind.YES_NO,
            isCompleted = rec.isCompleted,
            numericValue = rec.numericValue,
            snapshotComparison = HabitTargetComparison.entries.firstOrNull {
                it.name.equals(rec.snapshotTargetComparison, ignoreCase = true)
            },
            snapshotTargetValue = rec.snapshotTargetValue,
            snapshotTargetUnit = rec.snapshotTargetUnit,
            note = rec.note,
            recordedAt = rec.recordedAt,
            updatedAt = rec.updatedAt
        )
    }.sortedWith(compareByDescending<HabitRecordModel> { it.dateIso }.thenByDescending { it.updatedAt })

    val mappedTaskLogs = taskLogs.map { log ->
        TaskProgressLogModel(
            id = log.id,
            habitId = log.habitId,
            dateIso = log.dateIso,
            deltaUnits = log.deltaUnits,
            resultingTotalUnits = log.resultingTotalUnits,
            note = log.note,
            recordedAt = log.recordedAt
        )
    }.sortedWith(compareBy<TaskProgressLogModel> { it.recordedAt }.thenBy { it.id })

    return HabitItemModel(
        id = habit.id,
        name = habit.name,
        icon = habit.icon,
        notes = habit.notes,
        mode = mode,
        kind = kind,
        status = status,
        isDeleted = habit.isDeleted,
        deletedAt = habit.deletedAt,
        sortOrder = habit.sortOrder,
        schedule = schedule,
        measurable = measurable,
        taskTotalQuota = habit.taskTotalQuota,
        taskUnit = habit.taskUnit,
        taskDeadlineIso = habit.taskDeadlineIso,
        taskCompletedAt = habit.taskCompletedAt,
        pausedAt = habit.pausedAt,
        archivedAt = habit.archivedAt,
        createdAt = habit.createdAt,
        modifiedAt = habit.modifiedAt,
        subHabits = mappedSubHabits,
        revisions = mappedRevisions,
        records = mappedRecords,
        taskLogs = mappedTaskLogs
    )
}
