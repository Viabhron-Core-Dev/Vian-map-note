package com.example.data.habits

import com.example.ui.habits.HabitDayCellState
import com.example.ui.habits.HabitGridItem
import com.example.ui.habits.HabitKind
import com.example.ui.habits.HabitTargetComparison
import com.example.ui.habits.HabitsDateColumn
import com.example.ui.habits.SubHabitGridRow
import com.example.ui.habits.TaskQuotaStatus
import com.example.ui.habits.formatHabitNumber
import java.util.TimeZone

enum class HabitDayOutcome {
    COMPLETED,
    MISSED,
    LOGGED_UNMET,
    COMBINATION_PARTIAL,
    PENDING_TODAY,
    WEEKLY_OPEN,
    NOT_SCHEDULED,
    PAUSED,
    ARCHIVED,
    FUTURE,
    BEFORE_CREATION
}

data class EvaluatedHabitDay(
    val dateIso: String,
    val outcome: HabitDayOutcome,
    val cellState: HabitDayCellState,
    val isMet: Boolean,
    val isEligibleForDailyRate: Boolean,
    val statusOnDate: HabitStatus,
    val scheduleOnDate: HabitScheduleConfig,
    val measurableOnDate: HabitMeasurableConfig?,
    val recordedValue: Double? = null,
    val recordedUnit: String = "",
    val combinationPercent: Int? = null,
    val dailyNote: String = ""
)

enum class HabitStreakUnit(val singular: String, val plural: String) {
    DAYS("day", "days"),
    WEEKS("week", "weeks");

    fun format(count: Int): String = if (count == 1) "$count $singular" else "$count $plural"
}

data class HabitStreakSummary(
    val currentStreak: Int,
    val longestStreak: Int,
    val unit: HabitStreakUnit
)

enum class StatsPeriod(val label: String, val days: Int?) {
    LAST_7_DAYS("7D", 7),
    LAST_30_DAYS("30D", 30),
    LAST_90_DAYS("90D", 90),
    ALL_TIME("All", null)
}

data class CompletionRateSummary(
    val completedCount: Int,
    val eligibleCount: Int,
    val unitLabel: String
) {
    val percentage: Int?
        get() = if (eligibleCount <= 0) null else ((completedCount.toFloat() / eligibleCount.toFloat()) * 100f).toInt().coerceIn(0, 100)
}

data class DailyTrendPoint(
    val dateIso: String,
    val shortLabel: String,
    val fraction: Float,
    val outcome: HabitDayOutcome
)

data class WeeklyTrendPoint(
    val weekStartIso: String,
    val label: String,
    val completedDays: Int,
    val targetDays: Int,
    val isMet: Boolean
)

data class MeasurableChartPoint(
    val dateIso: String,
    val shortLabel: String,
    val value: Double,
    val targetValue: Double?,
    val comparison: HabitTargetComparison,
    val unit: String,
    val meetsTarget: Boolean
)

data class SubHabitAnalyticsSummary(
    val subHabitId: String,
    val name: String,
    val kind: HabitKind,
    val status: HabitStatus,
    val targetLabel: String?,
    val completedCount: Int,
    val eligibleCount: Int,
    val completionPercent: Int?,
    val currentStreak: Int,
    val streakUnit: HabitStreakUnit
)

data class HabitAnalyticsSummary(
    val habitId: String,
    val streak: HabitStreakSummary,
    val completionRate: CompletionRateSummary,
    val totalCompletions: Int,
    val currentWeekCompletedDays: Int,
    val currentWeekTargetDays: Int?,
    val todayOutcome: HabitDayOutcome,
    val dailyTrend: List<DailyTrendPoint>,
    val weeklyTrend: List<WeeklyTrendPoint>,
    val measurableSeries: List<MeasurableChartPoint>,
    val historyEntries: List<EvaluatedHabitDay>,
    val subHabitStats: List<SubHabitAnalyticsSummary>
)

data class TaskProgressChartPoint(
    val dateIso: String,
    val shortLabel: String,
    val cumulativeUnits: Int
)

data class TaskAnalyticsSummary(
    val taskId: String,
    val completedUnits: Int,
    val totalQuota: Int,
    val remainingUnits: Int,
    val progressFraction: Float,
    val status: TaskQuotaStatus,
    val unitLabel: String,
    val deadlineIso: String?,
    val deadlineLabel: String?,
    val isOverdue: Boolean,
    val completedAtEpochMs: Long?,
    val progressSeries: List<TaskProgressChartPoint>,
    val logsNewestFirst: List<TaskProgressLogModel>
)

/**
 * Pure, deterministic analytics, schedule resolution, and grid projection engine.
 *
 * Historical Integrity Guarantees:
 * - Every date D is evaluated using the latest [HabitConfigSnapshot] with `effectiveFromDateIso <= D`.
 * - Weekly target habits count distinct completed days per Monday–Sunday local calendar week and
 *   NEVER mark unselected weekdays as missed.
 * - Paused, archived, unscheduled, before-creation, and future dates are NEVER marked missed and
 *   are excluded from completion rates and streak breaks.
 * - Finite Tasks are strictly excluded from recurring habit streak logic.
 */
object HabitsAnalyticsEngine {

    fun resolveEffectiveConfig(
        revisions: List<HabitConfigSnapshot>,
        subHabitId: String?,
        fallbackStatus: HabitStatus,
        fallbackSchedule: HabitScheduleConfig,
        fallbackMeasurable: HabitMeasurableConfig?,
        dateIso: String,
        createdDateIso: String
    ): HabitConfigSnapshot? {
        if (dateIso < createdDateIso) return null

        val matching = revisions.filter { it.subHabitId == subHabitId }
        val activeAtDate = matching
            .filter { it.effectiveFromDateIso <= dateIso }
            .maxWithOrNull(compareBy<HabitConfigSnapshot> { it.effectiveFromDateIso }.thenBy { it.effectiveFromEpochMs })

        if (activeAtDate != null) return activeAtDate

        val earliest = matching.minWithOrNull(
            compareBy<HabitConfigSnapshot> { it.effectiveFromDateIso }.thenBy { it.effectiveFromEpochMs }
        )
        if (earliest != null) return earliest

        return HabitConfigSnapshot(
            id = "fallback",
            habitId = "",
            subHabitId = subHabitId,
            effectiveFromDateIso = createdDateIso,
            effectiveFromEpochMs = 0L,
            status = fallbackStatus,
            schedule = fallbackSchedule,
            measurable = fallbackMeasurable
        )
    }

    fun isDateScheduledForConfig(
        schedule: HabitScheduleConfig,
        dateIso: String,
        timeZone: TimeZone = TimeZone.getDefault()
    ): Boolean = when (schedule.type) {
        HabitScheduleType.DAILY -> true
        HabitScheduleType.WEEKLY_TARGET -> true // Eligible to log on any day of the week, evaluated per calendar week
        HabitScheduleType.CUSTOM_WEEKDAYS -> {
            HabitLocalCalendar.weekdayOf(dateIso, timeZone) in schedule.customWeekdays
        }
        HabitScheduleType.SPECIFIC_DATES -> {
            dateIso in schedule.normalizedSpecificDates()
        }
    }

    fun evaluateSingleLeafDay(
        kind: HabitKind,
        revisions: List<HabitConfigSnapshot>,
        subHabitId: String?,
        fallbackStatus: HabitStatus,
        fallbackSchedule: HabitScheduleConfig,
        fallbackMeasurable: HabitMeasurableConfig?,
        recordsByDate: Map<String, HabitRecordModel>,
        dateIso: String,
        todayIso: String,
        createdDateIso: String,
        timeZone: TimeZone = TimeZone.getDefault()
    ): EvaluatedHabitDay {
        val isFuture = dateIso > todayIso
        val isToday = dateIso == todayIso
        val record = recordsByDate[dateIso]
        val dailyNote = record?.note.orEmpty()
        val hasLogValue = when (kind) {
            HabitKind.YES_NO -> record?.isCompleted != null
            HabitKind.MEASURABLE -> record?.numericValue != null
            HabitKind.COMBINATION -> false
        }

        val config = resolveEffectiveConfig(
            revisions = revisions,
            subHabitId = subHabitId,
            fallbackStatus = fallbackStatus,
            fallbackSchedule = fallbackSchedule,
            fallbackMeasurable = fallbackMeasurable,
            dateIso = dateIso,
            createdDateIso = createdDateIso
        )

        if (isFuture) {
            val schedule = config?.schedule ?: fallbackSchedule
            return EvaluatedHabitDay(
                dateIso = dateIso,
                outcome = HabitDayOutcome.FUTURE,
                cellState = HabitDayCellState.FutureDay,
                isMet = false,
                isEligibleForDailyRate = false,
                statusOnDate = config?.status ?: fallbackStatus,
                scheduleOnDate = schedule,
                measurableOnDate = config?.measurable ?: fallbackMeasurable
            )
        }

        if (config == null) {
            return EvaluatedHabitDay(
                dateIso = dateIso,
                outcome = HabitDayOutcome.BEFORE_CREATION,
                cellState = HabitDayCellState.InactiveScheduled,
                isMet = false,
                isEligibleForDailyRate = false,
                statusOnDate = fallbackStatus,
                scheduleOnDate = fallbackSchedule,
                measurableOnDate = fallbackMeasurable,
                dailyNote = dailyNote
            )
        }

        // Preserve historical record visibility even if paused/archived later or on that day
        val measurableOnDate = resolveEffectiveMeasurable(config.measurable, record)

        if (config.status == HabitStatus.ARCHIVED) {
            return buildStatusLockedEvaluation(
                dateIso = dateIso,
                outcome = HabitDayOutcome.ARCHIVED,
                config = config,
                kind = kind,
                measurableOnDate = measurableOnDate,
                record = record,
                hasLogValue = hasLogValue
            )
        }

        if (config.status == HabitStatus.PAUSED) {
            return buildStatusLockedEvaluation(
                dateIso = dateIso,
                outcome = HabitDayOutcome.PAUSED,
                config = config,
                kind = kind,
                measurableOnDate = measurableOnDate,
                record = record,
                hasLogValue = hasLogValue
            )
        }

        val scheduled = isDateScheduledForConfig(config.schedule, dateIso, timeZone)
        val isWeekly = config.schedule.type == HabitScheduleType.WEEKLY_TARGET

        if (!scheduled) {
            // If a user logged on an unscheduled day, preserve and show it without marking unlogged days missed
            if (record != null && hasLogValue) {
                return evaluateLoggedRecord(
                    kind = kind,
                    dateIso = dateIso,
                    config = config,
                    measurableOnDate = measurableOnDate,
                    record = record,
                    eligibleForDailyRate = false
                )
            }
            return EvaluatedHabitDay(
                dateIso = dateIso,
                outcome = HabitDayOutcome.NOT_SCHEDULED,
                cellState = HabitDayCellState.InactiveScheduled,
                isMet = false,
                isEligibleForDailyRate = false,
                statusOnDate = config.status,
                scheduleOnDate = config.schedule,
                measurableOnDate = measurableOnDate,
                dailyNote = dailyNote
            )
        }

        if (record != null && hasLogValue) {
            return evaluateLoggedRecord(
                kind = kind,
                dateIso = dateIso,
                config = config,
                measurableOnDate = measurableOnDate,
                record = record,
                eligibleForDailyRate = !isWeekly
            )
        }

        // No completion/numeric value exists on an active scheduled day (note-only records stay uncompleted)
        return when {
            isToday -> EvaluatedHabitDay(
                dateIso = dateIso,
                outcome = HabitDayOutcome.PENDING_TODAY,
                cellState = HabitDayCellState.PendingToday,
                isMet = false,
                isEligibleForDailyRate = false, // Today without a record yet is not failed
                statusOnDate = config.status,
                scheduleOnDate = config.schedule,
                measurableOnDate = measurableOnDate,
                dailyNote = dailyNote
            )
            isWeekly -> EvaluatedHabitDay(
                dateIso = dateIso,
                outcome = HabitDayOutcome.WEEKLY_OPEN,
                cellState = HabitDayCellState.InactiveScheduled,
                isMet = false,
                isEligibleForDailyRate = false, // Weekly targets are evaluated by week, never daily miss
                statusOnDate = config.status,
                scheduleOnDate = config.schedule,
                measurableOnDate = measurableOnDate,
                dailyNote = dailyNote
            )
            else -> EvaluatedHabitDay(
                dateIso = dateIso,
                outcome = HabitDayOutcome.MISSED,
                cellState = HabitDayCellState.MissedPast,
                isMet = false,
                isEligibleForDailyRate = true,
                statusOnDate = config.status,
                scheduleOnDate = config.schedule,
                measurableOnDate = measurableOnDate,
                dailyNote = dailyNote
            )
        }
    }

    private fun resolveEffectiveMeasurable(
        revisionMeasurable: HabitMeasurableConfig?,
        record: HabitRecordModel?
    ): HabitMeasurableConfig? {
        if (record?.snapshotTargetValue != null && record.snapshotComparison != null) {
            return HabitMeasurableConfig(
                comparison = record.snapshotComparison,
                targetValue = record.snapshotTargetValue,
                unit = record.snapshotTargetUnit
            )
        }
        return revisionMeasurable
    }

    private fun buildStatusLockedEvaluation(
        dateIso: String,
        outcome: HabitDayOutcome,
        config: HabitConfigSnapshot,
        kind: HabitKind,
        measurableOnDate: HabitMeasurableConfig?,
        record: HabitRecordModel?,
        hasLogValue: Boolean
    ): EvaluatedHabitDay {
        if (record != null && hasLogValue) {
            val logged = evaluateLoggedRecord(
                kind = kind,
                dateIso = dateIso,
                config = config,
                measurableOnDate = measurableOnDate,
                record = record,
                eligibleForDailyRate = false
            )
            return logged.copy(outcome = outcome, isEligibleForDailyRate = false)
        }
        return EvaluatedHabitDay(
            dateIso = dateIso,
            outcome = outcome,
            cellState = HabitDayCellState.InactiveScheduled,
            isMet = false,
            isEligibleForDailyRate = false,
            statusOnDate = config.status,
            scheduleOnDate = config.schedule,
            measurableOnDate = measurableOnDate,
            dailyNote = record?.note.orEmpty()
        )
    }

    private fun evaluateLoggedRecord(
        kind: HabitKind,
        dateIso: String,
        config: HabitConfigSnapshot,
        measurableOnDate: HabitMeasurableConfig?,
        record: HabitRecordModel,
        eligibleForDailyRate: Boolean
    ): EvaluatedHabitDay {
        return when (kind) {
            HabitKind.YES_NO -> {
                val done = record.isCompleted == true
                if (done) {
                    EvaluatedHabitDay(
                        dateIso = dateIso,
                        outcome = HabitDayOutcome.COMPLETED,
                        cellState = HabitDayCellState.CompletedCheck,
                        isMet = true,
                        isEligibleForDailyRate = eligibleForDailyRate,
                        statusOnDate = config.status,
                        scheduleOnDate = config.schedule,
                        measurableOnDate = null,
                        dailyNote = record.note
                    )
                } else {
                    EvaluatedHabitDay(
                        dateIso = dateIso,
                        outcome = if (config.schedule.type == HabitScheduleType.WEEKLY_TARGET) {
                            HabitDayOutcome.WEEKLY_OPEN
                        } else {
                            HabitDayOutcome.MISSED
                        },
                        cellState = if (config.schedule.type == HabitScheduleType.WEEKLY_TARGET) {
                            HabitDayCellState.InactiveScheduled
                        } else {
                            HabitDayCellState.MissedPast
                        },
                        isMet = false,
                        isEligibleForDailyRate = eligibleForDailyRate,
                        statusOnDate = config.status,
                        scheduleOnDate = config.schedule,
                        measurableOnDate = null,
                        dailyNote = record.note
                    )
                }
            }

            HabitKind.MEASURABLE -> {
                val value = record.numericValue
                if (value != null) {
                    val comparison = measurableOnDate?.comparison ?: HabitTargetComparison.AT_LEAST
                    val met = if (measurableOnDate != null) {
                        measurableOnDate.isMet(value)
                    } else {
                        value > 0.0
                    }
                    EvaluatedHabitDay(
                        dateIso = dateIso,
                        outcome = if (met) HabitDayOutcome.COMPLETED else HabitDayOutcome.LOGGED_UNMET,
                        cellState = HabitDayCellState.MeasurableValue(
                            value = value,
                            displayValue = formatHabitNumber(value),
                            meetsTarget = met,
                            comparison = comparison
                        ),
                        isMet = met,
                        isEligibleForDailyRate = eligibleForDailyRate,
                        statusOnDate = config.status,
                        scheduleOnDate = config.schedule,
                        measurableOnDate = measurableOnDate,
                        recordedValue = value,
                        recordedUnit = measurableOnDate?.unit ?: record.snapshotTargetUnit,
                        dailyNote = record.note
                    )
                } else {
                    EvaluatedHabitDay(
                        dateIso = dateIso,
                        outcome = HabitDayOutcome.MISSED,
                        cellState = HabitDayCellState.MissedPast,
                        isMet = false,
                        isEligibleForDailyRate = eligibleForDailyRate,
                        statusOnDate = config.status,
                        scheduleOnDate = config.schedule,
                        measurableOnDate = measurableOnDate,
                        dailyNote = record.note
                    )
                }
            }

            HabitKind.COMBINATION -> EvaluatedHabitDay(
                dateIso = dateIso,
                outcome = HabitDayOutcome.NOT_SCHEDULED,
                cellState = HabitDayCellState.InactiveScheduled,
                isMet = false,
                isEligibleForDailyRate = false,
                statusOnDate = config.status,
                scheduleOnDate = config.schedule,
                measurableOnDate = null,
                dailyNote = record.note
            )
        }
    }

    fun evaluateHabitDay(
        habit: HabitItemModel,
        dateIso: String,
        todayIso: String,
        timeZone: TimeZone = TimeZone.getDefault()
    ): EvaluatedHabitDay {
        val createdDateIso = resolveHabitOriginDateIso(habit, timeZone)
        if (habit.kind != HabitKind.COMBINATION) {
            val topRecords = habit.records.filter { it.subHabitId == null }.associateBy { it.dateIso }
            return evaluateSingleLeafDay(
                kind = habit.kind,
                revisions = habit.revisions,
                subHabitId = null,
                fallbackStatus = habit.status,
                fallbackSchedule = habit.schedule,
                fallbackMeasurable = habit.measurable,
                recordsByDate = topRecords,
                dateIso = dateIso,
                todayIso = todayIso,
                createdDateIso = createdDateIso,
                timeZone = timeZone
            )
        }

        // Combination habit evaluation: derived strictly from active/scheduled children on dateIso
        val isFuture = dateIso > todayIso
        val isToday = dateIso == todayIso
        val parentConfig = resolveEffectiveConfig(
            revisions = habit.revisions,
            subHabitId = null,
            fallbackStatus = habit.status,
            fallbackSchedule = habit.schedule,
            fallbackMeasurable = null,
            dateIso = dateIso,
            createdDateIso = createdDateIso
        )

        if (isFuture) {
            return EvaluatedHabitDay(
                dateIso = dateIso,
                outcome = HabitDayOutcome.FUTURE,
                cellState = HabitDayCellState.FutureDay,
                isMet = false,
                isEligibleForDailyRate = false,
                statusOnDate = parentConfig?.status ?: habit.status,
                scheduleOnDate = parentConfig?.schedule ?: habit.schedule,
                measurableOnDate = null
            )
        }

        if (parentConfig == null) {
            return EvaluatedHabitDay(
                dateIso = dateIso,
                outcome = HabitDayOutcome.BEFORE_CREATION,
                cellState = HabitDayCellState.InactiveScheduled,
                isMet = false,
                isEligibleForDailyRate = false,
                statusOnDate = habit.status,
                scheduleOnDate = habit.schedule,
                measurableOnDate = null
            )
        }

        if (parentConfig.status == HabitStatus.PAUSED || parentConfig.status == HabitStatus.ARCHIVED) {
            val lockedOutcome = if (parentConfig.status == HabitStatus.ARCHIVED) {
                HabitDayOutcome.ARCHIVED
            } else {
                HabitDayOutcome.PAUSED
            }
            return EvaluatedHabitDay(
                dateIso = dateIso,
                outcome = lockedOutcome,
                cellState = HabitDayCellState.InactiveScheduled,
                isMet = false,
                isEligibleForDailyRate = false,
                statusOnDate = parentConfig.status,
                scheduleOnDate = parentConfig.schedule,
                measurableOnDate = null
            )
        }

        if (!isDateScheduledForConfig(parentConfig.schedule, dateIso, timeZone)) {
            return EvaluatedHabitDay(
                dateIso = dateIso,
                outcome = HabitDayOutcome.NOT_SCHEDULED,
                cellState = HabitDayCellState.InactiveScheduled,
                isMet = false,
                isEligibleForDailyRate = false,
                statusOnDate = parentConfig.status,
                scheduleOnDate = parentConfig.schedule,
                measurableOnDate = null
            )
        }

        val activeChildren = habit.activeSubHabits
        if (activeChildren.isEmpty()) {
            return EvaluatedHabitDay(
                dateIso = dateIso,
                outcome = HabitDayOutcome.NOT_SCHEDULED,
                cellState = HabitDayCellState.InactiveScheduled,
                isMet = false,
                isEligibleForDailyRate = false,
                statusOnDate = parentConfig.status,
                scheduleOnDate = parentConfig.schedule,
                measurableOnDate = null
            )
        }

        val recordsBySub = habit.records
            .filter { it.subHabitId != null }
            .groupBy { it.subHabitId!! }
            .mapValues { (_, list) -> list.associateBy { it.dateIso } }

        val childEvals = activeChildren.map { child ->
            val childOrigin = resolveSubHabitOriginDateIso(child, habit, timeZone)
            evaluateSingleLeafDay(
                kind = child.kind,
                revisions = habit.revisions,
                subHabitId = child.id,
                fallbackStatus = child.status,
                fallbackSchedule = child.schedule,
                fallbackMeasurable = child.measurable,
                recordsByDate = recordsBySub[child.id].orEmpty(),
                dateIso = dateIso,
                todayIso = todayIso,
                createdDateIso = childOrigin,
                timeZone = timeZone
            )
        }.filter {
            it.outcome != HabitDayOutcome.PAUSED &&
                it.outcome != HabitDayOutcome.ARCHIVED &&
                it.outcome != HabitDayOutcome.NOT_SCHEDULED &&
                it.outcome != HabitDayOutcome.BEFORE_CREATION
        }

        if (childEvals.isEmpty()) {
            return EvaluatedHabitDay(
                dateIso = dateIso,
                outcome = HabitDayOutcome.NOT_SCHEDULED,
                cellState = HabitDayCellState.InactiveScheduled,
                isMet = false,
                isEligibleForDailyRate = false,
                statusOnDate = parentConfig.status,
                scheduleOnDate = parentConfig.schedule,
                measurableOnDate = null
            )
        }

        val metCount = childEvals.count { it.isMet }
        val pct = ((metCount.toFloat() / childEvals.size.toFloat()) * 100f).toInt().coerceIn(0, 100)
        val isWeekly = parentConfig.schedule.type == HabitScheduleType.WEEKLY_TARGET

        return when {
            metCount == childEvals.size -> EvaluatedHabitDay(
                dateIso = dateIso,
                outcome = HabitDayOutcome.COMPLETED,
                cellState = HabitDayCellState.CompletedCheck,
                isMet = true,
                isEligibleForDailyRate = !isWeekly,
                statusOnDate = parentConfig.status,
                scheduleOnDate = parentConfig.schedule,
                measurableOnDate = null,
                combinationPercent = 100
            )
            metCount > 0 -> EvaluatedHabitDay(
                dateIso = dateIso,
                outcome = HabitDayOutcome.COMBINATION_PARTIAL,
                cellState = HabitDayCellState.CombinationPartial(pct),
                isMet = false,
                isEligibleForDailyRate = !isWeekly && !isToday,
                statusOnDate = parentConfig.status,
                scheduleOnDate = parentConfig.schedule,
                measurableOnDate = null,
                combinationPercent = pct
            )
            isToday -> EvaluatedHabitDay(
                dateIso = dateIso,
                outcome = HabitDayOutcome.PENDING_TODAY,
                cellState = HabitDayCellState.PendingToday,
                isMet = false,
                isEligibleForDailyRate = false,
                statusOnDate = parentConfig.status,
                scheduleOnDate = parentConfig.schedule,
                measurableOnDate = null,
                combinationPercent = 0
            )
            isWeekly -> EvaluatedHabitDay(
                dateIso = dateIso,
                outcome = HabitDayOutcome.WEEKLY_OPEN,
                cellState = HabitDayCellState.InactiveScheduled,
                isMet = false,
                isEligibleForDailyRate = false,
                statusOnDate = parentConfig.status,
                scheduleOnDate = parentConfig.schedule,
                measurableOnDate = null,
                combinationPercent = 0
            )
            else -> EvaluatedHabitDay(
                dateIso = dateIso,
                outcome = HabitDayOutcome.MISSED,
                cellState = HabitDayCellState.MissedPast,
                isMet = false,
                isEligibleForDailyRate = true,
                statusOnDate = parentConfig.status,
                scheduleOnDate = parentConfig.schedule,
                measurableOnDate = null,
                combinationPercent = 0
            )
        }
    }

    fun resolveHabitOriginDateIso(
        habit: HabitItemModel,
        timeZone: TimeZone = TimeZone.getDefault()
    ): String {
        val createdIso = HabitLocalCalendar.epochMillisToLocalIso(habit.createdAt, timeZone)
        val earliestRevision = habit.revisions
            .filter { it.subHabitId == null }
            .minOfOrNull { it.effectiveFromDateIso }
        val earliestRecord = habit.records.minOfOrNull { it.dateIso }
        return listOfNotNull(createdIso, earliestRevision, earliestRecord).minOrNull() ?: createdIso
    }

    private fun resolveSubHabitOriginDateIso(
        subHabit: HabitSubHabitModel,
        parent: HabitItemModel,
        timeZone: TimeZone
    ): String {
        val createdIso = HabitLocalCalendar.epochMillisToLocalIso(subHabit.createdAt, timeZone)
        val earliestRev = parent.revisions
            .filter { it.subHabitId == subHabit.id }
            .minOfOrNull { it.effectiveFromDateIso }
        val earliestRec = parent.records
            .filter { it.subHabitId == subHabit.id }
            .minOfOrNull { it.dateIso }
        return listOfNotNull(createdIso, earliestRev, earliestRec).minOrNull() ?: createdIso
    }

    fun toGridItem(
        item: HabitItemModel,
        dateColumns: List<HabitsDateColumn>,
        todayIso: String,
        timeZone: TimeZone = TimeZone.getDefault()
    ): HabitGridItem {
        if (item.mode == HabitMode.TASK) {
            val quota = (item.taskTotalQuota ?: 1).coerceAtLeast(1)
            val completed = item.currentTaskCompletedUnits
            val status = item.taskQuotaStatus
            val deadlineLabel = HabitLocalCalendar.formatDeadlineLabel(
                deadlineIso = item.taskDeadlineIso,
                todayIso = todayIso,
                isCompleted = status == TaskQuotaStatus.COMPLETED,
                timeZone = timeZone
            )
            val unitsByDate = item.taskLogs
                .groupBy { it.dateIso }
                .mapValues { (_, logs) -> logs.sumOf { it.deltaUnits } }
            val dailyUnits = dateColumns.map { col -> unitsByDate[col.dateIso] ?: 0 }
            return HabitGridItem.TaskRow(
                id = item.id,
                name = item.name,
                icon = item.icon,
                completedUnits = completed,
                totalQuota = quota,
                unitLabel = item.taskUnit,
                deadlineLabel = deadlineLabel,
                status = status,
                isPaused = item.status == HabitStatus.PAUSED,
                isArchived = item.status == HabitStatus.ARCHIVED,
                dailyUnits = dailyUnits
            )
        }

        val evaluatedColumns = dateColumns.map { col ->
            evaluateHabitDay(
                habit = item,
                dateIso = col.dateIso,
                todayIso = todayIso,
                timeZone = timeZone
            )
        }

        val weeklyProgressLabel: String?
        val ringProgress: Float
        if (item.schedule.type == HabitScheduleType.WEEKLY_TARGET) {
            val target = (item.schedule.weeklyTargetCount ?: 1).coerceIn(1, 7)
            val weekStart = HabitLocalCalendar.weekStartMondayIso(todayIso, timeZone)
            val weekDates = HabitLocalCalendar.datesInRangeInclusive(weekStart, todayIso, timeZone)
            val weekCompleted = weekDates.count { date ->
                evaluateHabitDay(item, date, todayIso, timeZone).isMet
            }
            weeklyProgressLabel = "$weekCompleted/$target this wk"
            ringProgress = (weekCompleted.toFloat() / target.toFloat()).coerceIn(0f, 1f)
        } else {
            weeklyProgressLabel = null
            val todayEval = evaluatedColumns.firstOrNull { it.dateIso == todayIso }
                ?: evaluateHabitDay(item, todayIso, todayIso, timeZone)
            ringProgress = computeSingleDayProgressFraction(item, todayEval)
        }

        val subRows = if (item.kind == HabitKind.COMBINATION) {
            val recordsBySub = item.records
                .filter { it.subHabitId != null }
                .groupBy { it.subHabitId!! }
                .mapValues { (_, list) -> list.associateBy { it.dateIso } }

            item.activeSubHabits.map { sub ->
                val childOrigin = resolveSubHabitOriginDateIso(sub, item, timeZone)
                val subEvals = dateColumns.map { col ->
                    if (item.status == HabitStatus.PAUSED || item.status == HabitStatus.ARCHIVED) {
                        EvaluatedHabitDay(
                            dateIso = col.dateIso,
                            outcome = if (item.status == HabitStatus.ARCHIVED) HabitDayOutcome.ARCHIVED else HabitDayOutcome.PAUSED,
                            cellState = if (col.isFuture) HabitDayCellState.FutureDay else HabitDayCellState.InactiveScheduled,
                            isMet = false,
                            isEligibleForDailyRate = false,
                            statusOnDate = item.status,
                            scheduleOnDate = sub.schedule,
                            measurableOnDate = sub.measurable,
                            dailyNote = recordsBySub[sub.id]?.get(col.dateIso)?.note.orEmpty()
                        )
                    } else {
                        evaluateSingleLeafDay(
                            kind = sub.kind,
                            revisions = item.revisions,
                            subHabitId = sub.id,
                            fallbackStatus = sub.status,
                            fallbackSchedule = sub.schedule,
                            fallbackMeasurable = sub.measurable,
                            recordsByDate = recordsBySub[sub.id].orEmpty(),
                            dateIso = col.dateIso,
                            todayIso = todayIso,
                            createdDateIso = childOrigin,
                            timeZone = timeZone
                        )
                    }
                }
                val subToday = subEvals.firstOrNull { it.dateIso == todayIso }
                val subProgress = when {
                    subToday == null -> 0f
                    subToday.isMet -> 1f
                    sub.kind == HabitKind.MEASURABLE && subToday.recordedValue != null && sub.measurable != null -> {
                        val tv = sub.measurable.targetValue
                        if (tv > 0.0 && sub.measurable.comparison == HabitTargetComparison.AT_LEAST) {
                            (subToday.recordedValue / tv).toFloat().coerceIn(0f, 1f)
                        } else {
                            0f
                        }
                    }
                    else -> 0f
                }
                SubHabitGridRow(
                    id = sub.id,
                    name = sub.name,
                    kind = sub.kind,
                    targetLabel = sub.measurable?.formatShortBadge() ?: sub.schedule.takeIf {
                        it.type != HabitScheduleType.DAILY
                    }?.formatCompactSummary(),
                    isPaused = sub.status == HabitStatus.PAUSED,
                    progressFraction = subProgress,
                    dayCells = subEvals.map { it.cellState },
                    dayHasNotes = subEvals.map { it.dailyNote.isNotBlank() }
                )
            }
        } else {
            emptyList()
        }

        val scheduleSummary = buildString {
            append(item.schedule.formatCompactSummary())
            if (weeklyProgressLabel != null) {
                append(" (")
                append(weeklyProgressLabel)
                append(")")
            }
        }

        return HabitGridItem.HabitRow(
            id = item.id,
            name = item.name,
            icon = item.icon,
            kind = item.kind,
            scheduleSummary = scheduleSummary,
            targetSummary = item.measurable?.formatCompactRule(),
            targetComparison = item.measurable?.comparison,
            tags = emptyList(),
            isPaused = item.status == HabitStatus.PAUSED,
            isArchived = item.status == HabitStatus.ARCHIVED,
            progressFraction = ringProgress,
            dayCells = evaluatedColumns.map { it.cellState },
            dayHasNotes = evaluatedColumns.map { it.dailyNote.isNotBlank() },
            subHabits = subRows
        )
    }

    private fun computeSingleDayProgressFraction(
        item: HabitItemModel,
        todayEval: EvaluatedHabitDay
    ): Float {
        if (item.status != HabitStatus.ACTIVE) return 0f
        if (todayEval.isMet) return 1f
        return when (item.kind) {
            HabitKind.YES_NO -> 0f
            HabitKind.COMBINATION -> ((todayEval.combinationPercent ?: 0) / 100f).coerceIn(0f, 1f)
            HabitKind.MEASURABLE -> {
                val value = todayEval.recordedValue ?: return 0f
                val target = item.measurable ?: return 0f
                if (target.comparison == HabitTargetComparison.AT_LEAST && target.targetValue > 0.0) {
                    (value / target.targetValue).toFloat().coerceIn(0f, 1f)
                } else {
                    0f
                }
            }
        }
    }

    fun computeHabitAnalytics(
        habit: HabitItemModel,
        todayIso: String,
        period: StatsPeriod = StatsPeriod.LAST_30_DAYS,
        timeZone: TimeZone = TimeZone.getDefault()
    ): HabitAnalyticsSummary {
        val originIso = resolveHabitOriginDateIso(habit, timeZone)
        val clampedOrigin = if (originIso > todayIso) todayIso else originIso
        val allDatesAsc = HabitLocalCalendar.datesInRangeInclusive(clampedOrigin, todayIso, timeZone)
        val allEvaluated = allDatesAsc.map { dateIso ->
            evaluateHabitDay(habit, dateIso, todayIso, timeZone)
        }

        val todayEval = allEvaluated.lastOrNull() ?: evaluateHabitDay(habit, todayIso, todayIso, timeZone)
        val totalCompletions = allEvaluated.count { it.isMet }

        val isCurrentWeekly = habit.schedule.type == HabitScheduleType.WEEKLY_TARGET
        val currentWeekStart = HabitLocalCalendar.weekStartMondayIso(todayIso, timeZone)
        val currentWeekCompleted = allEvaluated
            .filter { it.dateIso >= currentWeekStart && it.dateIso <= todayIso }
            .count { it.isMet }
        val currentWeekTarget = if (isCurrentWeekly) {
            (habit.schedule.weeklyTargetCount ?: 1).coerceIn(1, 7)
        } else {
            null
        }

        val streak = computeStreak(
            evaluatedAsc = allEvaluated,
            isWeeklySchedule = isCurrentWeekly,
            todayIso = todayIso,
            timeZone = timeZone
        )

        val periodStartIso = period.days?.let { days ->
            val candidate = HabitLocalCalendar.addDays(todayIso, -(days - 1), timeZone)
            if (candidate < clampedOrigin) clampedOrigin else candidate
        } ?: clampedOrigin
        val periodEvaluated = allEvaluated.filter { it.dateIso >= periodStartIso }

        val completionRate = computeCompletionRate(
            evaluatedAsc = periodEvaluated,
            isWeeklySchedule = isCurrentWeekly,
            todayIso = todayIso,
            timeZone = timeZone
        )

        // Daily trend (up to last 14 days ending today, chronological)
        val trendStartIso = HabitLocalCalendar.addDays(todayIso, -13, timeZone)
        val dailyTrendDates = HabitLocalCalendar.datesInRangeInclusive(trendStartIso, todayIso, timeZone)
        val evalByDate = allEvaluated.associateBy { it.dateIso }
        val dailyTrend = dailyTrendDates.map { dateIso ->
            val eval = evalByDate[dateIso] ?: evaluateHabitDay(habit, dateIso, todayIso, timeZone)
            val frac = when {
                eval.isMet -> 1f
                eval.outcome == HabitDayOutcome.COMBINATION_PARTIAL -> ((eval.combinationPercent ?: 0) / 100f).coerceIn(0f, 1f)
                eval.outcome == HabitDayOutcome.LOGGED_UNMET -> 0.45f
                else -> 0f
            }
            DailyTrendPoint(
                dateIso = dateIso,
                shortLabel = dateIso.substring(8, 10),
                fraction = frac,
                outcome = eval.outcome
            )
        }

        // Weekly trend (last 6 Monday–Sunday weeks ending on current week)
        val weeklyTrend = (5 downTo 0).map { weeksAgo ->
            val wStart = HabitLocalCalendar.addDays(currentWeekStart, -weeksAgo * 7, timeZone)
            val wEnd = HabitLocalCalendar.addDays(wStart, 6, timeZone)
            val cappedEnd = if (wEnd > todayIso) todayIso else wEnd
            val weekEvals = if (wStart <= cappedEnd) {
                HabitLocalCalendar.datesInRangeInclusive(wStart, cappedEnd, timeZone).map { d ->
                    evalByDate[d] ?: evaluateHabitDay(habit, d, todayIso, timeZone)
                }
            } else {
                emptyList()
            }
            val completedInWeek = weekEvals.count { it.isMet }
            val activeWeekConfigs = weekEvals.filter {
                it.outcome != HabitDayOutcome.BEFORE_CREATION &&
                    it.outcome != HabitDayOutcome.PAUSED &&
                    it.outcome != HabitDayOutcome.ARCHIVED
            }
            val targetForWeek = activeWeekConfigs.lastOrNull()?.let { sample ->
                when (sample.scheduleOnDate.type) {
                    HabitScheduleType.WEEKLY_TARGET -> (sample.scheduleOnDate.weeklyTargetCount ?: 1).coerceIn(1, 7)
                    HabitScheduleType.DAILY -> activeWeekConfigs.size.coerceAtLeast(1)
                    HabitScheduleType.CUSTOM_WEEKDAYS,
                    HabitScheduleType.SPECIFIC_DATES -> weekEvals.count {
                        it.isEligibleForDailyRate || it.outcome == HabitDayOutcome.PENDING_TODAY
                    }.coerceAtLeast(1)
                }
            } ?: (currentWeekTarget ?: 7)

            WeeklyTrendPoint(
                weekStartIso = wStart,
                label = HabitLocalCalendar.formatShortDisplayDate(wStart, timeZone = timeZone),
                completedDays = completedInWeek,
                targetDays = targetForWeek,
                isMet = completedInWeek >= targetForWeek && targetForWeek > 0
            )
        }

        // Measurable chart series (last 14 logged measurable records, chronological)
        val measurableSeries = if (habit.kind == HabitKind.MEASURABLE) {
            allEvaluated
                .filter { it.recordedValue != null }
                .takeLast(14)
                .map { eval ->
                    MeasurableChartPoint(
                        dateIso = eval.dateIso,
                        shortLabel = HabitLocalCalendar.formatShortDisplayDate(eval.dateIso, timeZone = timeZone),
                        value = eval.recordedValue!!,
                        targetValue = eval.measurableOnDate?.targetValue,
                        comparison = eval.measurableOnDate?.comparison ?: HabitTargetComparison.AT_LEAST,
                        unit = eval.recordedUnit,
                        meetsTarget = eval.isMet
                    )
                }
        } else {
            emptyList()
        }

        // Sub-habit breakdown for Combination habits
        val subHabitStats = if (habit.kind == HabitKind.COMBINATION) {
            val recordsBySub = habit.records
                .filter { it.subHabitId != null }
                .groupBy { it.subHabitId!! }
                .mapValues { (_, list) -> list.associateBy { it.dateIso } }

            habit.activeSubHabits.map { sub ->
                val subOrigin = resolveSubHabitOriginDateIso(sub, habit, timeZone)
                val subStart = if (subOrigin > todayIso) todayIso else subOrigin
                val subAllDates = HabitLocalCalendar.datesInRangeInclusive(subStart, todayIso, timeZone)
                val subAllEvals = subAllDates.map { d ->
                    evaluateSingleLeafDay(
                        kind = sub.kind,
                        revisions = habit.revisions,
                        subHabitId = sub.id,
                        fallbackStatus = sub.status,
                        fallbackSchedule = sub.schedule,
                        fallbackMeasurable = sub.measurable,
                        recordsByDate = recordsBySub[sub.id].orEmpty(),
                        dateIso = d,
                        todayIso = todayIso,
                        createdDateIso = subOrigin,
                        timeZone = timeZone
                    )
                }
                val subWeekly = sub.schedule.type == HabitScheduleType.WEEKLY_TARGET
                val subStreak = computeStreak(subAllEvals, subWeekly, todayIso, timeZone)
                val subPeriodEvals = subAllEvals.filter { it.dateIso >= periodStartIso }
                val subRate = computeCompletionRate(subPeriodEvals, subWeekly, todayIso, timeZone)
                SubHabitAnalyticsSummary(
                    subHabitId = sub.id,
                    name = sub.name,
                    kind = sub.kind,
                    status = sub.status,
                    targetLabel = sub.measurable?.formatCompactRule() ?: sub.schedule.formatCompactSummary(),
                    completedCount = subRate.completedCount,
                    eligibleCount = subRate.eligibleCount,
                    completionPercent = subRate.percentage,
                    currentStreak = subStreak.currentStreak,
                    streakUnit = subStreak.unit
                )
            }
        } else {
            emptyList()
        }

        // History list newest-first (capped at 90 days for smooth scrolling while keeping full record coverage)
        val historyEntries = allEvaluated
            .filter { it.outcome != HabitDayOutcome.BEFORE_CREATION }
            .asReversed()
            .take(90)

        return HabitAnalyticsSummary(
            habitId = habit.id,
            streak = streak,
            completionRate = completionRate,
            totalCompletions = totalCompletions,
            currentWeekCompletedDays = currentWeekCompleted,
            currentWeekTargetDays = currentWeekTarget,
            todayOutcome = todayEval.outcome,
            dailyTrend = dailyTrend,
            weeklyTrend = weeklyTrend,
            measurableSeries = measurableSeries,
            historyEntries = historyEntries,
            subHabitStats = subHabitStats
        )
    }

    private fun computeStreak(
        evaluatedAsc: List<EvaluatedHabitDay>,
        isWeeklySchedule: Boolean,
        todayIso: String,
        timeZone: TimeZone
    ): HabitStreakSummary {
        if (isWeeklySchedule) {
            val currentWeekStart = HabitLocalCalendar.weekStartMondayIso(todayIso, timeZone)
            val grouped = evaluatedAsc.groupBy { HabitLocalCalendar.weekStartMondayIso(it.dateIso, timeZone) }
            val sortedWeeks = grouped.keys.sorted()

            var longest = 0
            var running = 0
            var current = 0

            for (weekStart in sortedWeeks) {
                val weekEvals = grouped[weekStart].orEmpty()
                val activeEvals = weekEvals.filter {
                    it.outcome != HabitDayOutcome.BEFORE_CREATION &&
                        it.outcome != HabitDayOutcome.PAUSED &&
                        it.outcome != HabitDayOutcome.ARCHIVED
                }
                if (activeEvals.isEmpty()) continue

                val target = activeEvals.last().scheduleOnDate.weeklyTargetCount?.coerceIn(1, 7) ?: 1
                val metDays = activeEvals.count { it.isMet }
                val isCurrentWeek = weekStart == currentWeekStart

                if (metDays >= target) {
                    running += 1
                    if (running > longest) longest = running
                    current = running
                } else if (isCurrentWeek) {
                    // Current week still in progress: preserve streak from completed prior weeks
                    current = running
                } else {
                    running = 0
                    current = 0
                }
            }

            return HabitStreakSummary(
                currentStreak = current,
                longestStreak = longest,
                unit = HabitStreakUnit.WEEKS
            )
        }

        // Daily, Custom Weekdays, or Specific Dates: evaluate across eligible scheduled days only
        var longest = 0
        var running = 0

        for (eval in evaluatedAsc) {
            when (eval.outcome) {
                HabitDayOutcome.COMPLETED -> {
                    running += 1
                    if (running > longest) longest = running
                }
                HabitDayOutcome.MISSED,
                HabitDayOutcome.LOGGED_UNMET,
                HabitDayOutcome.COMBINATION_PARTIAL -> {
                    if (eval.dateIso != todayIso) {
                        running = 0
                    }
                }
                HabitDayOutcome.PENDING_TODAY,
                HabitDayOutcome.WEEKLY_OPEN,
                HabitDayOutcome.NOT_SCHEDULED,
                HabitDayOutcome.PAUSED,
                HabitDayOutcome.ARCHIVED,
                HabitDayOutcome.FUTURE,
                HabitDayOutcome.BEFORE_CREATION -> {
                    // Never breaks a streak
                }
            }
        }

        return HabitStreakSummary(
            currentStreak = running,
            longestStreak = longest,
            unit = HabitStreakUnit.DAYS
        )
    }

    private fun computeCompletionRate(
        evaluatedAsc: List<EvaluatedHabitDay>,
        isWeeklySchedule: Boolean,
        todayIso: String,
        timeZone: TimeZone
    ): CompletionRateSummary {
        if (isWeeklySchedule) {
            val currentWeekStart = HabitLocalCalendar.weekStartMondayIso(todayIso, timeZone)
            val grouped = evaluatedAsc.groupBy { HabitLocalCalendar.weekStartMondayIso(it.dateIso, timeZone) }
            var completedWeeks = 0
            var eligibleWeeks = 0

            for ((weekStart, weekEvals) in grouped) {
                val activeEvals = weekEvals.filter {
                    it.outcome != HabitDayOutcome.BEFORE_CREATION &&
                        it.outcome != HabitDayOutcome.PAUSED &&
                        it.outcome != HabitDayOutcome.ARCHIVED
                }
                if (activeEvals.isEmpty()) continue
                val target = activeEvals.last().scheduleOnDate.weeklyTargetCount?.coerceIn(1, 7) ?: 1
                val metDays = activeEvals.count { it.isMet }
                val isCurrentWeek = weekStart == currentWeekStart

                if (metDays >= target) {
                    completedWeeks += 1
                    eligibleWeeks += 1
                } else if (!isCurrentWeek) {
                    eligibleWeeks += 1
                }
            }
            return CompletionRateSummary(
                completedCount = completedWeeks,
                eligibleCount = eligibleWeeks,
                unitLabel = "weeks"
            )
        }

        val eligible = evaluatedAsc.filter { it.isEligibleForDailyRate }
        val completed = eligible.count { it.isMet }
        return CompletionRateSummary(
            completedCount = completed,
            eligibleCount = eligible.size,
            unitLabel = "scheduled days"
        )
    }

    fun computeTaskAnalytics(
        task: HabitItemModel,
        todayIso: String,
        timeZone: TimeZone = TimeZone.getDefault()
    ): TaskAnalyticsSummary {
        val quota = (task.taskTotalQuota ?: 1).coerceAtLeast(1)
        val completed = task.currentTaskCompletedUnits
        val remaining = (quota - completed).coerceAtLeast(0)
        val fraction = (completed.toFloat() / quota.toFloat()).coerceIn(0f, 1f)
        val status = task.taskQuotaStatus
        val deadlineIso = task.taskDeadlineIso?.takeIf { HabitLocalCalendar.isValidIsoDate(it) }
        val deadlineLabel = HabitLocalCalendar.formatDeadlineLabel(
            deadlineIso = deadlineIso,
            todayIso = todayIso,
            isCompleted = status == TaskQuotaStatus.COMPLETED,
            timeZone = timeZone
        )
        val isOverdue = deadlineIso != null &&
            status != TaskQuotaStatus.COMPLETED &&
            HabitLocalCalendar.daysBetween(todayIso, deadlineIso, timeZone) < 0

        val sortedAsc = task.taskLogs.sortedWith(compareBy<TaskProgressLogModel> { it.recordedAt }.thenBy { it.id })
        val byDateLastTotal = LinkedHashMap<String, Int>()
        for (log in sortedAsc) {
            byDateLastTotal[log.dateIso] = log.resultingTotalUnits
        }
        val progressSeries = byDateLastTotal.entries.map { (dateIso, total) ->
            TaskProgressChartPoint(
                dateIso = dateIso,
                shortLabel = HabitLocalCalendar.formatShortDisplayDate(dateIso, timeZone = timeZone),
                cumulativeUnits = total
            )
        }

        return TaskAnalyticsSummary(
            taskId = task.id,
            completedUnits = completed,
            totalQuota = quota,
            remainingUnits = remaining,
            progressFraction = fraction,
            status = status,
            unitLabel = task.taskUnit,
            deadlineIso = deadlineIso,
            deadlineLabel = deadlineLabel,
            isOverdue = isOverdue,
            completedAtEpochMs = if (status == TaskQuotaStatus.COMPLETED) {
                task.taskCompletedAt ?: sortedAsc.lastOrNull { it.resultingTotalUnits >= quota }?.recordedAt
            } else {
                null
            },
            progressSeries = progressSeries,
            logsNewestFirst = sortedAsc.asReversed()
        )
    }
}
