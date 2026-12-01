package com.example.data.habits

import com.example.data.db.HabitConfigRevisionEntity
import com.example.data.db.HabitEntity
import com.example.data.db.HabitRecordEntity
import com.example.data.db.HabitSubHabitEntity
import com.example.data.db.HabitsDao
import com.example.data.db.TaskProgressLogEntity
import com.example.diagnostics.DiagnosticRepository
import com.example.diagnostics.LogSeverity
import com.example.ui.habits.HabitKind
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.math.BigDecimal
import java.util.TimeZone
import java.util.UUID

class HabitsRepository(
    private val dao: HabitsDao,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val timeZoneProvider: () -> TimeZone = { TimeZone.getDefault() }
) {
    private val writeMutex = Mutex()

    fun observeActiveItems(): Flow<List<HabitItemModel>> =
        dao.observeActiveBundles().map { bundles -> bundles.map { it.toDomainModel() } }

    fun observeArchivedItems(): Flow<List<HabitItemModel>> =
        dao.observeArchivedBundles().map { bundles -> bundles.map { it.toDomainModel() } }

    fun observeItemById(itemId: String): Flow<HabitItemModel?> =
        dao.observeBundleById(itemId).map { it?.toDomainModel() }

    suspend fun getItemById(itemId: String): HabitItemModel? =
        dao.getBundleById(itemId)?.toDomainModel()

    suspend fun createHabit(draft: HabitDraft): Result<HabitItemModel> = writeMutex.withLock {
        val validation = HabitsValidator.validateHabitDraft(draft)
        if (validation is HabitValidationResult.Invalid) {
            return@withLock Result.failure(IllegalArgumentException(validation.message))
        }
        runCatching {
            val now = clock()
            val todayIso = HabitLocalCalendar.epochMillisToLocalIso(now, timeZoneProvider())
            val habitId = draft.id?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
            val nextOrder = dao.getMaxSortOrder() + 1

            val normalizedSchedule = normalizeSchedule(draft.schedule)
            val normalizedMeasurable = if (draft.kind == HabitKind.MEASURABLE) draft.measurable else null

            val entity = HabitEntity(
                id = habitId,
                name = draft.name.trim(),
                icon = draft.icon?.trim()?.takeIf { it.isNotEmpty() },
                notes = draft.notes.trim(),
                mode = HabitEntity.MODE_HABIT,
                kind = draft.kind.name,
                status = HabitEntity.STATUS_ACTIVE,
                isDeleted = false,
                deletedAt = null,
                sortOrder = nextOrder,
                scheduleType = normalizedSchedule.type.name,
                weeklyTargetCount = normalizedSchedule.weeklyTargetCount,
                customWeekdaysMask = HabitWeekday.toBitMask(normalizedSchedule.customWeekdays),
                specificDatesCsv = normalizedSchedule.normalizedSpecificDates().joinToString(","),
                targetComparison = normalizedMeasurable?.comparison?.name,
                targetValue = normalizedMeasurable?.targetValue,
                targetUnit = normalizedMeasurable?.unit?.trim().orEmpty(),
                taskTotalQuota = null,
                taskUnit = "",
                taskDeadlineIso = null,
                taskCompletedAt = null,
                pausedAt = null,
                archivedAt = null,
                createdAt = now,
                modifiedAt = now
            )

            val subEntities = if (draft.kind == HabitKind.COMBINATION) {
                draft.subHabits.mapIndexed { idx, child ->
                    val childSchedule = normalizeSchedule(child.schedule)
                    val childMeasurable = if (child.kind == HabitKind.MEASURABLE) child.measurable else null
                    HabitSubHabitEntity(
                        id = child.id?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString(),
                        parentHabitId = habitId,
                        name = child.name.trim(),
                        kind = child.kind.name,
                        scheduleType = childSchedule.type.name,
                        weeklyTargetCount = childSchedule.weeklyTargetCount,
                        customWeekdaysMask = HabitWeekday.toBitMask(childSchedule.customWeekdays),
                        specificDatesCsv = childSchedule.normalizedSpecificDates().joinToString(","),
                        targetComparison = childMeasurable?.comparison?.name,
                        targetValue = childMeasurable?.targetValue,
                        targetUnit = childMeasurable?.unit?.trim().orEmpty(),
                        status = child.status.name,
                        isDeleted = false,
                        sortOrder = idx,
                        createdAt = now,
                        modifiedAt = now
                    )
                }
            } else {
                emptyList()
            }

            val revisions = buildList {
                add(
                    HabitConfigRevisionEntity(
                        id = UUID.randomUUID().toString(),
                        habitId = habitId,
                        subHabitId = null,
                        effectiveFromDateIso = todayIso,
                        effectiveFromEpochMs = now,
                        status = entity.status,
                        scheduleType = entity.scheduleType,
                        weeklyTargetCount = entity.weeklyTargetCount,
                        customWeekdaysMask = entity.customWeekdaysMask,
                        specificDatesCsv = entity.specificDatesCsv,
                        targetComparison = entity.targetComparison,
                        targetValue = entity.targetValue,
                        targetUnit = entity.targetUnit
                    )
                )
                subEntities.forEach { sub ->
                    add(
                        HabitConfigRevisionEntity(
                            id = UUID.randomUUID().toString(),
                            habitId = habitId,
                            subHabitId = sub.id,
                            effectiveFromDateIso = todayIso,
                            effectiveFromEpochMs = now,
                            status = sub.status,
                            scheduleType = sub.scheduleType,
                            weeklyTargetCount = sub.weeklyTargetCount,
                            customWeekdaysMask = sub.customWeekdaysMask,
                            specificDatesCsv = sub.specificDatesCsv,
                            targetComparison = sub.targetComparison,
                            targetValue = sub.targetValue,
                            targetUnit = sub.targetUnit
                        )
                    )
                }
            }

            dao.saveHabitWithSubHabitsAndRevisions(entity, subEntities, revisions)
            DiagnosticRepository.log(
                severity = LogSeverity.INFO,
                source = "HabitsRepository",
                description = "Created habit record (kind=${draft.kind.name}, schedule=${normalizedSchedule.type.name}, subCount=${subEntities.size})"
            )
            requireNotNull(dao.getBundleById(habitId)).toDomainModel()
        }.onFailure { err ->
            DiagnosticRepository.log(
                severity = LogSeverity.ERROR,
                source = "HabitsRepository",
                description = "Failed to create habit record (${err::class.java.simpleName})"
            )
        }
    }

    suspend fun updateHabit(habitId: String, draft: HabitDraft): Result<HabitItemModel> = writeMutex.withLock {
        val validation = HabitsValidator.validateHabitDraft(draft)
        if (validation is HabitValidationResult.Invalid) {
            return@withLock Result.failure(IllegalArgumentException(validation.message))
        }
        runCatching {
            val existing = dao.getHabitById(habitId)
                ?: throw IllegalStateException("Habit not found.")
            if (HabitMode.fromStorage(existing.mode) != HabitMode.HABIT) {
                throw IllegalStateException("Target item is not a recurring habit.")
            }

            val now = clock()
            val todayIso = HabitLocalCalendar.epochMillisToLocalIso(now, timeZoneProvider())
            val normalizedSchedule = normalizeSchedule(draft.schedule)
            val normalizedMeasurable = if (draft.kind == HabitKind.MEASURABLE) draft.measurable else null

            val updatedEntity = existing.copy(
                name = draft.name.trim(),
                icon = draft.icon?.trim()?.takeIf { it.isNotEmpty() },
                notes = draft.notes.trim(),
                kind = draft.kind.name,
                scheduleType = normalizedSchedule.type.name,
                weeklyTargetCount = normalizedSchedule.weeklyTargetCount,
                customWeekdaysMask = HabitWeekday.toBitMask(normalizedSchedule.customWeekdays),
                specificDatesCsv = normalizedSchedule.normalizedSpecificDates().joinToString(","),
                targetComparison = normalizedMeasurable?.comparison?.name,
                targetValue = normalizedMeasurable?.targetValue,
                targetUnit = normalizedMeasurable?.unit?.trim().orEmpty(),
                modifiedAt = now
            )

            val revisionsToAdd = mutableListOf<HabitConfigRevisionEntity>()
            val parentConfigChanged = existing.scheduleType != updatedEntity.scheduleType ||
                existing.weeklyTargetCount != updatedEntity.weeklyTargetCount ||
                existing.customWeekdaysMask != updatedEntity.customWeekdaysMask ||
                existing.specificDatesCsv != updatedEntity.specificDatesCsv ||
                existing.targetComparison != updatedEntity.targetComparison ||
                existing.targetValue != updatedEntity.targetValue ||
                existing.targetUnit != updatedEntity.targetUnit ||
                existing.kind != updatedEntity.kind

            if (parentConfigChanged) {
                revisionsToAdd.add(
                    HabitConfigRevisionEntity(
                        id = UUID.randomUUID().toString(),
                        habitId = habitId,
                        subHabitId = null,
                        effectiveFromDateIso = todayIso,
                        effectiveFromEpochMs = now,
                        status = updatedEntity.status,
                        scheduleType = updatedEntity.scheduleType,
                        weeklyTargetCount = updatedEntity.weeklyTargetCount,
                        customWeekdaysMask = updatedEntity.customWeekdaysMask,
                        specificDatesCsv = updatedEntity.specificDatesCsv,
                        targetComparison = updatedEntity.targetComparison,
                        targetValue = updatedEntity.targetValue,
                        targetUnit = updatedEntity.targetUnit
                    )
                )
            }

            val existingSubs = dao.getSubHabitsForParent(habitId)
            val existingById = existingSubs.associateBy { it.id }
            val subEntitiesToSave = mutableListOf<HabitSubHabitEntity>()

            if (draft.kind == HabitKind.COMBINATION) {
                val keptIds = HashSet<String>()
                draft.subHabits.forEachIndexed { idx, childDraft ->
                    val childId = childDraft.id?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
                    keptIds.add(childId)
                    val prevSub = existingById[childId]
                    val childSchedule = normalizeSchedule(childDraft.schedule)
                    val childMeasurable = if (childDraft.kind == HabitKind.MEASURABLE) childDraft.measurable else null

                    val subEntity = HabitSubHabitEntity(
                        id = childId,
                        parentHabitId = habitId,
                        name = childDraft.name.trim(),
                        kind = childDraft.kind.name,
                        scheduleType = childSchedule.type.name,
                        weeklyTargetCount = childSchedule.weeklyTargetCount,
                        customWeekdaysMask = HabitWeekday.toBitMask(childSchedule.customWeekdays),
                        specificDatesCsv = childSchedule.normalizedSpecificDates().joinToString(","),
                        targetComparison = childMeasurable?.comparison?.name,
                        targetValue = childMeasurable?.targetValue,
                        targetUnit = childMeasurable?.unit?.trim().orEmpty(),
                        status = childDraft.status.name,
                        isDeleted = false,
                        sortOrder = idx,
                        createdAt = prevSub?.createdAt ?: now,
                        modifiedAt = now
                    )
                    subEntitiesToSave.add(subEntity)

                    val subConfigChanged = prevSub == null ||
                        prevSub.status != subEntity.status ||
                        prevSub.scheduleType != subEntity.scheduleType ||
                        prevSub.weeklyTargetCount != subEntity.weeklyTargetCount ||
                        prevSub.customWeekdaysMask != subEntity.customWeekdaysMask ||
                        prevSub.specificDatesCsv != subEntity.specificDatesCsv ||
                        prevSub.targetComparison != subEntity.targetComparison ||
                        prevSub.targetValue != subEntity.targetValue ||
                        prevSub.targetUnit != subEntity.targetUnit ||
                        prevSub.kind != subEntity.kind

                    if (subConfigChanged) {
                        revisionsToAdd.add(
                            HabitConfigRevisionEntity(
                                id = UUID.randomUUID().toString(),
                                habitId = habitId,
                                subHabitId = childId,
                                effectiveFromDateIso = todayIso,
                                effectiveFromEpochMs = now,
                                status = subEntity.status,
                                scheduleType = subEntity.scheduleType,
                                weeklyTargetCount = subEntity.weeklyTargetCount,
                                customWeekdaysMask = subEntity.customWeekdaysMask,
                                specificDatesCsv = subEntity.specificDatesCsv,
                                targetComparison = subEntity.targetComparison,
                                targetValue = subEntity.targetValue,
                                targetUnit = subEntity.targetUnit
                            )
                        )
                    }
                }

                // Soft-delete removed children instead of hard-deleting to protect historical records
                existingSubs.filter { !it.isDeleted && it.id !in keptIds }.forEach { removed ->
                    subEntitiesToSave.add(
                        removed.copy(
                            isDeleted = true,
                            status = HabitEntity.STATUS_ARCHIVED,
                            modifiedAt = now
                        )
                    )
                }
            }

            dao.saveHabitWithSubHabitsAndRevisions(updatedEntity, subEntitiesToSave, revisionsToAdd)
            DiagnosticRepository.log(
                severity = LogSeverity.INFO,
                source = "HabitsRepository",
                description = "Updated habit record (revisionsAdded=${revisionsToAdd.size})"
            )
            requireNotNull(dao.getBundleById(habitId)).toDomainModel()
        }.onFailure { err ->
            DiagnosticRepository.log(
                severity = LogSeverity.ERROR,
                source = "HabitsRepository",
                description = "Failed to update habit record (${err::class.java.simpleName})"
            )
        }
    }

    suspend fun createTask(draft: TaskDraft): Result<HabitItemModel> = writeMutex.withLock {
        val validation = HabitsValidator.validateTaskDraft(draft)
        if (validation is HabitValidationResult.Invalid) {
            return@withLock Result.failure(IllegalArgumentException(validation.message))
        }
        runCatching {
            val now = clock()
            val taskId = draft.id?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
            val nextOrder = dao.getMaxSortOrder() + 1

            val entity = HabitEntity(
                id = taskId,
                name = draft.name.trim(),
                icon = draft.icon?.trim()?.takeIf { it.isNotEmpty() },
                notes = draft.notes.trim(),
                mode = HabitEntity.MODE_TASK,
                kind = HabitEntity.KIND_MEASURABLE,
                status = HabitEntity.STATUS_ACTIVE,
                isDeleted = false,
                deletedAt = null,
                sortOrder = nextOrder,
                scheduleType = HabitEntity.SCHEDULE_DAILY,
                weeklyTargetCount = null,
                customWeekdaysMask = 0,
                specificDatesCsv = "",
                targetComparison = null,
                targetValue = null,
                targetUnit = "",
                taskTotalQuota = draft.totalQuota,
                taskUnit = draft.unit.trim(),
                taskDeadlineIso = draft.deadlineIso?.trim()?.takeIf { it.isNotEmpty() },
                taskCompletedAt = null,
                pausedAt = null,
                archivedAt = null,
                createdAt = now,
                modifiedAt = now
            )

            dao.upsertHabit(entity)
            DiagnosticRepository.log(
                severity = LogSeverity.INFO,
                source = "HabitsRepository",
                description = "Created finite task record"
            )
            requireNotNull(dao.getBundleById(taskId)).toDomainModel()
        }.onFailure { err ->
            DiagnosticRepository.log(
                severity = LogSeverity.ERROR,
                source = "HabitsRepository",
                description = "Failed to create task record (${err::class.java.simpleName})"
            )
        }
    }

    suspend fun updateTask(taskId: String, draft: TaskDraft): Result<HabitItemModel> = writeMutex.withLock {
        val validation = HabitsValidator.validateTaskDraft(draft)
        if (validation is HabitValidationResult.Invalid) {
            return@withLock Result.failure(IllegalArgumentException(validation.message))
        }
        runCatching {
            val existing = dao.getHabitById(taskId)
                ?: throw IllegalStateException("Task not found.")
            if (HabitMode.fromStorage(existing.mode) != HabitMode.TASK) {
                throw IllegalStateException("Target item is not a finite task.")
            }

            val now = clock()
            val currentTotal = dao.getTaskProgressLogsForHabit(taskId).sumOf { it.deltaUnits }.coerceAtLeast(0)
            val newCompletedAt = when {
                currentTotal >= draft.totalQuota -> existing.taskCompletedAt ?: now
                else -> null
            }

            val updated = existing.copy(
                name = draft.name.trim(),
                icon = draft.icon?.trim()?.takeIf { it.isNotEmpty() },
                notes = draft.notes.trim(),
                taskTotalQuota = draft.totalQuota,
                taskUnit = draft.unit.trim(),
                taskDeadlineIso = draft.deadlineIso?.trim()?.takeIf { it.isNotEmpty() },
                taskCompletedAt = newCompletedAt,
                modifiedAt = now
            )
            dao.upsertHabit(updated)
            DiagnosticRepository.log(
                severity = LogSeverity.INFO,
                source = "HabitsRepository",
                description = "Updated finite task record"
            )
            requireNotNull(dao.getBundleById(taskId)).toDomainModel()
        }.onFailure { err ->
            DiagnosticRepository.log(
                severity = LogSeverity.ERROR,
                source = "HabitsRepository",
                description = "Failed to update task record (${err::class.java.simpleName})"
            )
        }
    }

    suspend fun toggleYesNoCheckIn(
        habitId: String,
        dateIso: String,
        subHabitId: String? = null
    ): Result<Boolean> = writeMutex.withLock {
        runCatching {
            val now = clock()
            val tz = timeZoneProvider()
            val todayIso = HabitLocalCalendar.epochMillisToLocalIso(now, tz)
            if (!HabitLocalCalendar.isValidIsoDate(dateIso)) {
                throw IllegalArgumentException("Invalid date format.")
            }
            if (dateIso > todayIso) {
                throw IllegalArgumentException("Cannot check in on a future date.")
            }
            val habit = dao.getHabitById(habitId)
                ?: throw IllegalStateException("Habit not found.")
            if (HabitStatus.fromStorage(habit.status) != HabitStatus.ACTIVE) {
                throw IllegalStateException("Cannot check in while habit is paused or archived.")
            }
            if (subHabitId != null) {
                val sub = dao.getSubHabitById(subHabitId)
                    ?: throw IllegalStateException("Sub-habit not found.")
                if (sub.parentHabitId != habitId || sub.isDeleted || HabitStatus.fromStorage(sub.status) != HabitStatus.ACTIVE) {
                    throw IllegalStateException("Sub-habit is not active.")
                }
            }

            val key = HabitRecordEntity.buildRecordKey(habitId, subHabitId, dateIso)
            val existing = dao.getRecordByKey(key)
            val preservedNote = existing?.note.orEmpty()
            val nowCompleted: Boolean
            if (existing != null && existing.isCompleted == true) {
                if (preservedNote.isNotBlank()) {
                    dao.upsertRecord(
                        existing.copy(
                            isCompleted = null,
                            updatedAt = now
                        )
                    )
                } else {
                    dao.deleteRecordByKey(key)
                }
                nowCompleted = false
            } else {
                dao.upsertRecord(
                    HabitRecordEntity(
                        id = existing?.id ?: UUID.randomUUID().toString(),
                        recordKey = key,
                        habitId = habitId,
                        subHabitId = subHabitId,
                        dateIso = dateIso,
                        recordKind = HabitEntity.KIND_YES_NO,
                        isCompleted = true,
                        numericValue = null,
                        snapshotTargetComparison = null,
                        snapshotTargetValue = null,
                        snapshotTargetUnit = "",
                        note = preservedNote,
                        recordedAt = existing?.recordedAt ?: now,
                        updatedAt = now
                    )
                )
                nowCompleted = true
            }
            DiagnosticRepository.log(
                severity = LogSeverity.INFO,
                source = "HabitsRepository",
                description = "Toggled Yes/No habit check-in (completed=$nowCompleted, isSub=${subHabitId != null})"
            )
            nowCompleted
        }.onFailure { err ->
            DiagnosticRepository.log(
                severity = LogSeverity.ERROR,
                source = "HabitsRepository",
                description = "Failed Yes/No check-in (${err::class.java.simpleName})"
            )
        }
    }

    suspend fun recordMeasurableValue(
        habitId: String,
        dateIso: String,
        value: Double,
        subHabitId: String? = null
    ): Result<Unit> = writeMutex.withLock {
        val validation = HabitsValidator.validateRecordedMeasurableValue(value)
        if (validation is HabitValidationResult.Invalid) {
            return@withLock Result.failure(IllegalArgumentException(validation.message))
        }
        runCatching {
            val now = clock()
            val tz = timeZoneProvider()
            val todayIso = HabitLocalCalendar.epochMillisToLocalIso(now, tz)
            if (!HabitLocalCalendar.isValidIsoDate(dateIso)) {
                throw IllegalArgumentException("Invalid date format.")
            }
            if (dateIso > todayIso) {
                throw IllegalArgumentException("Cannot log measurable values on a future date.")
            }
            val bundle = dao.getBundleById(habitId)?.toDomainModel()
                ?: throw IllegalStateException("Habit not found.")
            if (bundle.status != HabitStatus.ACTIVE) {
                throw IllegalStateException("Cannot log values while habit is paused or archived.")
            }

            val effectiveMeasurable = if (subHabitId == null) {
                HabitsAnalyticsEngine.resolveEffectiveConfig(
                    revisions = bundle.revisions,
                    subHabitId = null,
                    fallbackStatus = bundle.status,
                    fallbackSchedule = bundle.schedule,
                    fallbackMeasurable = bundle.measurable,
                    dateIso = dateIso,
                    createdDateIso = HabitsAnalyticsEngine.resolveHabitOriginDateIso(bundle, tz)
                )?.measurable ?: bundle.measurable
            } else {
                val sub = bundle.subHabits.firstOrNull { it.id == subHabitId && !it.isDeleted }
                    ?: throw IllegalStateException("Sub-habit not found.")
                if (sub.status != HabitStatus.ACTIVE) {
                    throw IllegalStateException("Sub-habit is not active.")
                }
                HabitsAnalyticsEngine.resolveEffectiveConfig(
                    revisions = bundle.revisions,
                    subHabitId = subHabitId,
                    fallbackStatus = sub.status,
                    fallbackSchedule = sub.schedule,
                    fallbackMeasurable = sub.measurable,
                    dateIso = dateIso,
                    createdDateIso = HabitLocalCalendar.epochMillisToLocalIso(sub.createdAt, tz)
                )?.measurable ?: sub.measurable
            }

            val key = HabitRecordEntity.buildRecordKey(habitId, subHabitId, dateIso)
            val existing = dao.getRecordByKey(key)
            val met = effectiveMeasurable?.isMet(value) ?: (value > 0.0)

            dao.upsertRecord(
                HabitRecordEntity(
                    id = existing?.id ?: UUID.randomUUID().toString(),
                    recordKey = key,
                    habitId = habitId,
                    subHabitId = subHabitId,
                    dateIso = dateIso,
                    recordKind = HabitEntity.KIND_MEASURABLE,
                    isCompleted = met,
                    numericValue = value,
                    snapshotTargetComparison = effectiveMeasurable?.comparison?.name,
                    snapshotTargetValue = effectiveMeasurable?.targetValue,
                    snapshotTargetUnit = effectiveMeasurable?.unit.orEmpty(),
                    note = existing?.note.orEmpty(),
                    recordedAt = existing?.recordedAt ?: now,
                    updatedAt = now
                )
            )
            DiagnosticRepository.log(
                severity = LogSeverity.INFO,
                source = "HabitsRepository",
                description = "Recorded measurable habit entry (isSub=${subHabitId != null})"
            )
        }.onFailure { err ->
            DiagnosticRepository.log(
                severity = LogSeverity.ERROR,
                source = "HabitsRepository",
                description = "Failed to record measurable entry (${err::class.java.simpleName})"
            )
        }
    }

    /**
     * Atomically increments a measurable habit's numeric value for [dateIso] by [delta]
     * inside [writeMutex] so rapid consecutive or concurrent taps never lose increments.
     */
    suspend fun incrementMeasurableValue(
        habitId: String,
        dateIso: String,
        delta: Double = 1.0,
        subHabitId: String? = null
    ): Result<Double> = writeMutex.withLock {
        if (delta.isNaN() || delta.isInfinite() || delta <= 0.0) {
            return@withLock Result.failure(IllegalArgumentException("Increment delta must be greater than zero."))
        }
        runCatching {
            val now = clock()
            val tz = timeZoneProvider()
            val todayIso = HabitLocalCalendar.epochMillisToLocalIso(now, tz)
            if (!HabitLocalCalendar.isValidIsoDate(dateIso)) {
                throw IllegalArgumentException("Invalid date format.")
            }
            if (dateIso > todayIso) {
                throw IllegalArgumentException("Cannot log measurable values on a future date.")
            }
            val bundle = dao.getBundleById(habitId)?.toDomainModel()
                ?: throw IllegalStateException("Habit not found.")
            if (bundle.mode != HabitMode.HABIT) {
                throw IllegalStateException("Target item is not a habit.")
            }
            if (bundle.status != HabitStatus.ACTIVE) {
                throw IllegalStateException("Cannot log values while habit is paused or archived.")
            }

            val effectiveMeasurable = if (subHabitId == null) {
                if (bundle.kind != HabitKind.MEASURABLE) {
                    throw IllegalStateException("Target habit is not measurable.")
                }
                HabitsAnalyticsEngine.resolveEffectiveConfig(
                    revisions = bundle.revisions,
                    subHabitId = null,
                    fallbackStatus = bundle.status,
                    fallbackSchedule = bundle.schedule,
                    fallbackMeasurable = bundle.measurable,
                    dateIso = dateIso,
                    createdDateIso = HabitsAnalyticsEngine.resolveHabitOriginDateIso(bundle, tz)
                )?.measurable ?: bundle.measurable
            } else {
                val sub = bundle.subHabits.firstOrNull { it.id == subHabitId && !it.isDeleted }
                    ?: throw IllegalStateException("Sub-habit not found.")
                if (sub.status != HabitStatus.ACTIVE) {
                    throw IllegalStateException("Sub-habit is not active.")
                }
                if (sub.kind != HabitKind.MEASURABLE) {
                    throw IllegalStateException("Target sub-habit is not measurable.")
                }
                HabitsAnalyticsEngine.resolveEffectiveConfig(
                    revisions = bundle.revisions,
                    subHabitId = subHabitId,
                    fallbackStatus = sub.status,
                    fallbackSchedule = sub.schedule,
                    fallbackMeasurable = sub.measurable,
                    dateIso = dateIso,
                    createdDateIso = HabitLocalCalendar.epochMillisToLocalIso(sub.createdAt, tz)
                )?.measurable ?: sub.measurable
            }

            val key = HabitRecordEntity.buildRecordKey(habitId, subHabitId, dateIso)
            val existing = dao.getRecordByKey(key)
            val baseValue = existing?.numericValue ?: 0.0
            val nextValue = BigDecimal.valueOf(baseValue)
                .add(BigDecimal.valueOf(delta))
                .toDouble()
            val met = effectiveMeasurable?.isMet(nextValue) ?: (nextValue > 0.0)

            dao.upsertRecord(
                HabitRecordEntity(
                    id = existing?.id ?: UUID.randomUUID().toString(),
                    recordKey = key,
                    habitId = habitId,
                    subHabitId = subHabitId,
                    dateIso = dateIso,
                    recordKind = HabitEntity.KIND_MEASURABLE,
                    isCompleted = met,
                    numericValue = nextValue,
                    snapshotTargetComparison = effectiveMeasurable?.comparison?.name,
                    snapshotTargetValue = effectiveMeasurable?.targetValue,
                    snapshotTargetUnit = effectiveMeasurable?.unit.orEmpty(),
                    note = existing?.note.orEmpty(),
                    recordedAt = existing?.recordedAt ?: now,
                    updatedAt = now
                )
            )
            DiagnosticRepository.log(
                severity = LogSeverity.INFO,
                source = "HabitsRepository",
                description = "Incremented measurable habit entry (isSub=${subHabitId != null})"
            )
            nextValue
        }.onFailure { err ->
            DiagnosticRepository.log(
                severity = LogSeverity.ERROR,
                source = "HabitsRepository",
                description = "Failed to increment measurable entry (${err::class.java.simpleName})"
            )
        }
    }

    /**
     * Saves or clears a habit's daily note for [dateIso] without altering completion
     * state or recorded numeric values. Clearing a note deletes the row only when no
     * completion or numeric value remains.
     */
    suspend fun saveHabitDailyNote(
        habitId: String,
        dateIso: String,
        note: String,
        subHabitId: String? = null
    ): Result<String> = writeMutex.withLock {
        val validation = HabitsValidator.validateDailyNote(note)
        if (validation is HabitValidationResult.Invalid) {
            return@withLock Result.failure(IllegalArgumentException(validation.message))
        }
        runCatching {
            val now = clock()
            val tz = timeZoneProvider()
            val todayIso = HabitLocalCalendar.epochMillisToLocalIso(now, tz)
            if (!HabitLocalCalendar.isValidIsoDate(dateIso)) {
                throw IllegalArgumentException("Invalid date format.")
            }
            if (dateIso > todayIso) {
                throw IllegalArgumentException("Cannot save a daily note on a future date.")
            }
            val habit = dao.getHabitById(habitId)
                ?: throw IllegalStateException("Habit not found.")
            if (HabitMode.fromStorage(habit.mode) != HabitMode.HABIT) {
                throw IllegalStateException("Target item is not a habit.")
            }
            if (HabitStatus.fromStorage(habit.status) != HabitStatus.ACTIVE) {
                throw IllegalStateException("Cannot edit daily note while habit is paused or archived.")
            }

            val targetKind = if (subHabitId != null) {
                val sub = dao.getSubHabitById(subHabitId)
                    ?: throw IllegalStateException("Sub-habit not found.")
                if (sub.parentHabitId != habitId || sub.isDeleted || HabitStatus.fromStorage(sub.status) != HabitStatus.ACTIVE) {
                    throw IllegalStateException("Sub-habit is not active.")
                }
                sub.kind
            } else {
                if (habit.kind == HabitEntity.KIND_COMBINATION) {
                    throw IllegalStateException("Daily notes apply to individual habits, not combination containers.")
                }
                habit.kind
            }

            val trimmed = note.trim()
            val key = HabitRecordEntity.buildRecordKey(habitId, subHabitId, dateIso)
            val existing = dao.getRecordByKey(key)

            if (trimmed.isEmpty()) {
                if (existing != null) {
                    if (existing.isCompleted == null && existing.numericValue == null) {
                        dao.deleteRecordByKey(key)
                    } else {
                        dao.upsertRecord(existing.copy(note = "", updatedAt = now))
                    }
                }
            } else {
                if (existing != null) {
                    dao.upsertRecord(existing.copy(note = trimmed, updatedAt = now))
                } else {
                    dao.upsertRecord(
                        HabitRecordEntity(
                            id = UUID.randomUUID().toString(),
                            recordKey = key,
                            habitId = habitId,
                            subHabitId = subHabitId,
                            dateIso = dateIso,
                            recordKind = targetKind,
                            isCompleted = null,
                            numericValue = null,
                            snapshotTargetComparison = null,
                            snapshotTargetValue = null,
                            snapshotTargetUnit = "",
                            note = trimmed,
                            recordedAt = now,
                            updatedAt = now
                        )
                    )
                }
            }
            DiagnosticRepository.log(
                severity = LogSeverity.INFO,
                source = "HabitsRepository",
                description = "Updated habit daily note (cleared=${trimmed.isEmpty()}, isSub=${subHabitId != null})"
            )
            trimmed
        }.onFailure { err ->
            DiagnosticRepository.log(
                severity = LogSeverity.ERROR,
                source = "HabitsRepository",
                description = "Failed to save habit daily note (${err::class.java.simpleName})"
            )
        }
    }

    suspend fun clearHabitRecord(
        habitId: String,
        dateIso: String,
        subHabitId: String? = null
    ): Result<Unit> = writeMutex.withLock {
        runCatching {
            val now = clock()
            val key = HabitRecordEntity.buildRecordKey(habitId, subHabitId, dateIso)
            val existing = dao.getRecordByKey(key) ?: return@runCatching
            if (existing.note.isNotBlank()) {
                dao.upsertRecord(
                    existing.copy(
                        isCompleted = null,
                        numericValue = null,
                        updatedAt = now
                    )
                )
            } else {
                dao.deleteRecordByKey(key)
            }
            Unit
        }
    }

    suspend fun logTaskProgressIncrement(
        taskId: String,
        deltaUnits: Int,
        note: String = "",
        dateIso: String? = null
    ): Result<HabitItemModel> = writeMutex.withLock {
        runCatching {
            if (deltaUnits == 0) {
                throw IllegalArgumentException("Progress change cannot be zero.")
            }
            val now = clock()
            val tz = timeZoneProvider()
            val todayIso = HabitLocalCalendar.epochMillisToLocalIso(now, tz)
            val effectiveDateIso = dateIso?.trim()?.takeIf { it.isNotEmpty() } ?: todayIso
            if (!HabitLocalCalendar.isValidIsoDate(effectiveDateIso)) {
                throw IllegalArgumentException("Invalid date format.")
            }
            if (effectiveDateIso > todayIso) {
                throw IllegalArgumentException("Cannot log task progress on a future date.")
            }

            val existing = dao.getHabitById(taskId)
                ?: throw IllegalStateException("Task not found.")
            if (HabitMode.fromStorage(existing.mode) != HabitMode.TASK) {
                throw IllegalStateException("Target item is not a task.")
            }
            if (HabitStatus.fromStorage(existing.status) != HabitStatus.ACTIVE) {
                throw IllegalStateException("Cannot log progress while task is paused or archived.")
            }

            val currentTotal = dao.getTaskProgressLogsForHabit(taskId).sumOf { it.deltaUnits }.coerceAtLeast(0)
            val newTotal = currentTotal + deltaUnits
            if (newTotal < 0) {
                throw IllegalArgumentException("Progress total cannot go below zero.")
            }

            val quota = existing.taskTotalQuota ?: 1
            val logEntry = TaskProgressLogEntity(
                id = UUID.randomUUID().toString(),
                habitId = taskId,
                dateIso = effectiveDateIso,
                deltaUnits = deltaUnits,
                resultingTotalUnits = newTotal,
                note = note.trim(),
                recordedAt = now
            )
            dao.insertTaskProgressLog(logEntry)

            val updatedCompletedAt = when {
                newTotal >= quota -> existing.taskCompletedAt ?: now
                else -> null
            }
            dao.upsertHabit(
                existing.copy(
                    taskCompletedAt = updatedCompletedAt,
                    modifiedAt = now
                )
            )

            DiagnosticRepository.log(
                severity = LogSeverity.INFO,
                source = "HabitsRepository",
                description = "Logged finite task progress increment"
            )
            requireNotNull(dao.getBundleById(taskId)).toDomainModel()
        }.onFailure { err ->
            DiagnosticRepository.log(
                severity = LogSeverity.ERROR,
                source = "HabitsRepository",
                description = "Failed task progress increment (${err::class.java.simpleName})"
            )
        }
    }

    suspend fun setItemStatus(
        itemId: String,
        newStatus: HabitStatus
    ): Result<HabitItemModel> = writeMutex.withLock {
        runCatching {
            val existing = dao.getHabitById(itemId)
                ?: throw IllegalStateException("Item not found.")
            val now = clock()
            val todayIso = HabitLocalCalendar.epochMillisToLocalIso(now, timeZoneProvider())

            val updated = existing.copy(
                status = newStatus.name,
                pausedAt = if (newStatus == HabitStatus.PAUSED) now else null,
                archivedAt = if (newStatus == HabitStatus.ARCHIVED) now else null,
                modifiedAt = now
            )

            val revisions = if (HabitMode.fromStorage(existing.mode) == HabitMode.HABIT) {
                listOf(
                    HabitConfigRevisionEntity(
                        id = UUID.randomUUID().toString(),
                        habitId = itemId,
                        subHabitId = null,
                        effectiveFromDateIso = todayIso,
                        effectiveFromEpochMs = now,
                        status = updated.status,
                        scheduleType = updated.scheduleType,
                        weeklyTargetCount = updated.weeklyTargetCount,
                        customWeekdaysMask = updated.customWeekdaysMask,
                        specificDatesCsv = updated.specificDatesCsv,
                        targetComparison = updated.targetComparison,
                        targetValue = updated.targetValue,
                        targetUnit = updated.targetUnit
                    )
                )
            } else {
                emptyList()
            }

            dao.saveHabitWithSubHabitsAndRevisions(updated, emptyList(), revisions)
            DiagnosticRepository.log(
                severity = LogSeverity.INFO,
                source = "HabitsRepository",
                description = "Updated item lifecycle status (status=${newStatus.name})"
            )
            requireNotNull(dao.getBundleById(itemId)).toDomainModel()
        }.onFailure { err ->
            DiagnosticRepository.log(
                severity = LogSeverity.ERROR,
                source = "HabitsRepository",
                description = "Failed to change item status (${err::class.java.simpleName})"
            )
        }
    }

    /**
     * Soft-deletes a habit or task while keeping all historical records and foreign-key
     * references safely preserved (zero destructive cascade).
     */
    suspend fun softDeleteItem(itemId: String): Result<Unit> = writeMutex.withLock {
        runCatching {
            val now = clock()
            val affected = dao.softDeleteHabit(itemId, now)
            if (affected <= 0) throw IllegalStateException("Item not found.")
            DiagnosticRepository.log(
                severity = LogSeverity.INFO,
                source = "HabitsRepository",
                description = "Soft-deleted habit/task record preserving history"
            )
        }.onFailure { err ->
            DiagnosticRepository.log(
                severity = LogSeverity.ERROR,
                source = "HabitsRepository",
                description = "Failed to delete habit/task (${err::class.java.simpleName})"
            )
        }
    }

    suspend fun archiveItems(itemIds: List<String>): BulkHabitActionResult {
        val succeeded = mutableListOf<String>()
        val failed = LinkedHashMap<String, String>()
        for (id in itemIds.distinct()) {
            val res = setItemStatus(id, HabitStatus.ARCHIVED)
            res.onSuccess {
                succeeded.add(id)
            }.onFailure { err ->
                failed[id] = err.message ?: "Unable to archive item."
            }
        }
        return BulkHabitActionResult(succeededIds = succeeded, failedItems = failed)
    }

    suspend fun softDeleteItems(itemIds: List<String>): BulkHabitActionResult {
        val succeeded = mutableListOf<String>()
        val failed = LinkedHashMap<String, String>()
        for (id in itemIds.distinct()) {
            val res = softDeleteItem(id)
            res.onSuccess {
                succeeded.add(id)
            }.onFailure { err ->
                failed[id] = err.message ?: "Unable to delete item."
            }
        }
        return BulkHabitActionResult(succeededIds = succeeded, failedItems = failed)
    }

    suspend fun reorderItems(orderedIds: List<String>): Result<Unit> = writeMutex.withLock {
        runCatching {
            dao.reorderHabitsAtomic(orderedIds, clock())
        }.onFailure { err ->
            DiagnosticRepository.log(
                severity = LogSeverity.ERROR,
                source = "HabitsRepository",
                description = "Failed to reorder habits (${err::class.java.simpleName})"
            )
        }
    }

    private fun normalizeSchedule(schedule: HabitScheduleConfig): HabitScheduleConfig = when (schedule.type) {
        HabitScheduleType.DAILY -> HabitScheduleConfig(type = HabitScheduleType.DAILY)
        HabitScheduleType.WEEKLY_TARGET -> HabitScheduleConfig(
            type = HabitScheduleType.WEEKLY_TARGET,
            weeklyTargetCount = (schedule.weeklyTargetCount ?: 3).coerceIn(1, 7)
        )
        HabitScheduleType.CUSTOM_WEEKDAYS -> HabitScheduleConfig(
            type = HabitScheduleType.CUSTOM_WEEKDAYS,
            customWeekdays = schedule.customWeekdays
        )
        HabitScheduleType.SPECIFIC_DATES -> HabitScheduleConfig(
            type = HabitScheduleType.SPECIFIC_DATES,
            specificDates = schedule.normalizedSpecificDates()
        )
    }
}
