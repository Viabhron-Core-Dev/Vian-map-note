package com.example.data.db

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Relation
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Entity(
    tableName = "habits",
    indices = [
        Index(value = ["isDeleted", "status", "sortOrder"]),
        Index(value = ["mode", "status"])
    ]
)
data class HabitEntity(
    @PrimaryKey val id: String,
    val name: String,
    val icon: String? = null,
    val notes: String = "",
    val mode: String = MODE_HABIT,
    val kind: String = KIND_YES_NO,
    val status: String = STATUS_ACTIVE,
    val isDeleted: Boolean = false,
    val deletedAt: Long? = null,
    val sortOrder: Int = 0,
    val scheduleType: String = SCHEDULE_DAILY,
    val weeklyTargetCount: Int? = null,
    val customWeekdaysMask: Int = 0,
    val specificDatesCsv: String = "",
    val targetComparison: String? = null,
    val targetValue: Double? = null,
    val targetUnit: String = "",
    val taskTotalQuota: Int? = null,
    val taskUnit: String = "",
    val taskDeadlineIso: String? = null,
    val taskCompletedAt: Long? = null,
    val pausedAt: Long? = null,
    val archivedAt: Long? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val modifiedAt: Long = System.currentTimeMillis()
) {
    companion object {
        const val MODE_HABIT = "HABIT"
        const val MODE_TASK = "TASK"

        const val KIND_YES_NO = "YES_NO"
        const val KIND_MEASURABLE = "MEASURABLE"
        const val KIND_COMBINATION = "COMBINATION"

        const val STATUS_ACTIVE = "ACTIVE"
        const val STATUS_PAUSED = "PAUSED"
        const val STATUS_ARCHIVED = "ARCHIVED"

        const val SCHEDULE_DAILY = "DAILY"
        const val SCHEDULE_WEEKLY_TARGET = "WEEKLY_TARGET"
        const val SCHEDULE_CUSTOM_WEEKDAYS = "CUSTOM_WEEKDAYS"
        const val SCHEDULE_SPECIFIC_DATES = "SPECIFIC_DATES"
    }
}

@Entity(
    tableName = "habit_sub_habits",
    foreignKeys = [
        ForeignKey(
            entity = HabitEntity::class,
            parentColumns = ["id"],
            childColumns = ["parentHabitId"],
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [
        Index(value = ["parentHabitId"]),
        Index(value = ["parentHabitId", "sortOrder"])
    ]
)
data class HabitSubHabitEntity(
    @PrimaryKey val id: String,
    val parentHabitId: String,
    val name: String,
    val kind: String = HabitEntity.KIND_YES_NO,
    val scheduleType: String = HabitEntity.SCHEDULE_DAILY,
    val weeklyTargetCount: Int? = null,
    val customWeekdaysMask: Int = 0,
    val specificDatesCsv: String = "",
    val targetComparison: String? = null,
    val targetValue: Double? = null,
    val targetUnit: String = "",
    val status: String = HabitEntity.STATUS_ACTIVE,
    val isDeleted: Boolean = false,
    val sortOrder: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
    val modifiedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "habit_config_revisions",
    foreignKeys = [
        ForeignKey(
            entity = HabitEntity::class,
            parentColumns = ["id"],
            childColumns = ["habitId"],
            onDelete = ForeignKey.RESTRICT
        ),
        ForeignKey(
            entity = HabitSubHabitEntity::class,
            parentColumns = ["id"],
            childColumns = ["subHabitId"],
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [
        Index(value = ["habitId"]),
        Index(value = ["subHabitId"]),
        Index(value = ["habitId", "subHabitId", "effectiveFromDateIso", "effectiveFromEpochMs"])
    ]
)
data class HabitConfigRevisionEntity(
    @PrimaryKey val id: String,
    val habitId: String,
    val subHabitId: String? = null,
    val effectiveFromDateIso: String,
    val effectiveFromEpochMs: Long,
    val status: String,
    val scheduleType: String,
    val weeklyTargetCount: Int? = null,
    val customWeekdaysMask: Int = 0,
    val specificDatesCsv: String = "",
    val targetComparison: String? = null,
    val targetValue: Double? = null,
    val targetUnit: String = ""
)

@Entity(
    tableName = "habit_records",
    foreignKeys = [
        ForeignKey(
            entity = HabitEntity::class,
            parentColumns = ["id"],
            childColumns = ["habitId"],
            onDelete = ForeignKey.RESTRICT
        ),
        ForeignKey(
            entity = HabitSubHabitEntity::class,
            parentColumns = ["id"],
            childColumns = ["subHabitId"],
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [
        Index(value = ["recordKey"], unique = true),
        Index(value = ["habitId"]),
        Index(value = ["subHabitId"]),
        Index(value = ["habitId", "dateIso"]),
        Index(value = ["dateIso"])
    ]
)
data class HabitRecordEntity(
    @PrimaryKey val id: String,
    val recordKey: String,
    val habitId: String,
    val subHabitId: String? = null,
    val dateIso: String,
    val recordKind: String,
    val isCompleted: Boolean? = null,
    val numericValue: Double? = null,
    val snapshotTargetComparison: String? = null,
    val snapshotTargetValue: Double? = null,
    val snapshotTargetUnit: String = "",
    @ColumnInfo(defaultValue = "") val note: String = "",
    val recordedAt: Long,
    val updatedAt: Long
) {
    companion object {
        fun buildRecordKey(habitId: String, subHabitId: String?, dateIso: String): String {
            return "$habitId|${subHabitId ?: ""}|$dateIso"
        }
    }
}

@Entity(
    tableName = "task_progress_logs",
    foreignKeys = [
        ForeignKey(
            entity = HabitEntity::class,
            parentColumns = ["id"],
            childColumns = ["habitId"],
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [
        Index(value = ["habitId"]),
        Index(value = ["habitId", "recordedAt"]),
        Index(value = ["habitId", "dateIso"])
    ]
)
data class TaskProgressLogEntity(
    @PrimaryKey val id: String,
    val habitId: String,
    val dateIso: String,
    val deltaUnits: Int,
    val resultingTotalUnits: Int,
    val note: String = "",
    val recordedAt: Long
)

data class HabitBundleRelation(
    @Embedded val habit: HabitEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "parentHabitId"
    )
    val subHabits: List<HabitSubHabitEntity>,
    @Relation(
        parentColumn = "id",
        entityColumn = "habitId"
    )
    val revisions: List<HabitConfigRevisionEntity>,
    @Relation(
        parentColumn = "id",
        entityColumn = "habitId"
    )
    val records: List<HabitRecordEntity>,
    @Relation(
        parentColumn = "id",
        entityColumn = "habitId"
    )
    val taskLogs: List<TaskProgressLogEntity>
)

@Dao
interface HabitsDao {
    @Transaction
    @Query(
        """
        SELECT * FROM habits
        WHERE isDeleted = 0 AND status != 'ARCHIVED'
        ORDER BY sortOrder ASC, createdAt ASC, id ASC
        """
    )
    fun observeActiveBundles(): Flow<List<HabitBundleRelation>>

    @Transaction
    @Query(
        """
        SELECT * FROM habits
        WHERE isDeleted = 0 AND status = 'ARCHIVED'
        ORDER BY archivedAt DESC, modifiedAt DESC, id ASC
        """
    )
    fun observeArchivedBundles(): Flow<List<HabitBundleRelation>>

    @Transaction
    @Query("SELECT * FROM habits WHERE id = :habitId LIMIT 1")
    fun observeBundleById(habitId: String): Flow<HabitBundleRelation?>

    @Transaction
    @Query("SELECT * FROM habits WHERE id = :habitId LIMIT 1")
    suspend fun getBundleById(habitId: String): HabitBundleRelation?

    @Query(
        """
        SELECT * FROM habits
        WHERE isDeleted = 0 AND status != 'ARCHIVED'
        ORDER BY sortOrder ASC, createdAt ASC, id ASC
        """
    )
    suspend fun getActiveHabitsOnce(): List<HabitEntity>

    @Query("SELECT * FROM habits WHERE id = :habitId LIMIT 1")
    suspend fun getHabitById(habitId: String): HabitEntity?

    @Query("SELECT * FROM habit_sub_habits WHERE parentHabitId = :parentHabitId ORDER BY sortOrder ASC, createdAt ASC, id ASC")
    suspend fun getSubHabitsForParent(parentHabitId: String): List<HabitSubHabitEntity>

    @Query("SELECT * FROM habit_sub_habits WHERE id = :subHabitId LIMIT 1")
    suspend fun getSubHabitById(subHabitId: String): HabitSubHabitEntity?

    @Query("SELECT COALESCE(MAX(sortOrder), -1) FROM habits WHERE isDeleted = 0")
    suspend fun getMaxSortOrder(): Int

    @Upsert
    suspend fun upsertHabit(habit: HabitEntity)

    @Upsert
    suspend fun upsertSubHabit(subHabit: HabitSubHabitEntity)

    @Upsert
    suspend fun upsertSubHabits(subHabits: List<HabitSubHabitEntity>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertConfigRevision(revision: HabitConfigRevisionEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertConfigRevisions(revisions: List<HabitConfigRevisionEntity>)

    @Query("SELECT * FROM habit_config_revisions WHERE habitId = :habitId ORDER BY effectiveFromDateIso ASC, effectiveFromEpochMs ASC")
    suspend fun getRevisionsForHabit(habitId: String): List<HabitConfigRevisionEntity>

    @Query("SELECT * FROM habit_records WHERE recordKey = :recordKey LIMIT 1")
    suspend fun getRecordByKey(recordKey: String): HabitRecordEntity?

    @Query("SELECT * FROM habit_records WHERE habitId = :habitId ORDER BY dateIso DESC, updatedAt DESC")
    suspend fun getRecordsForHabit(habitId: String): List<HabitRecordEntity>

    @Upsert
    suspend fun upsertRecord(record: HabitRecordEntity)

    @Query("DELETE FROM habit_records WHERE recordKey = :recordKey")
    suspend fun deleteRecordByKey(recordKey: String): Int

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertTaskProgressLog(log: TaskProgressLogEntity)

    @Query("SELECT * FROM task_progress_logs WHERE habitId = :habitId ORDER BY recordedAt ASC, id ASC")
    suspend fun getTaskProgressLogsForHabit(habitId: String): List<TaskProgressLogEntity>

    @Query("UPDATE habits SET sortOrder = :sortOrder, modifiedAt = :modifiedAt WHERE id = :habitId")
    suspend fun updateHabitSortOrder(habitId: String, sortOrder: Int, modifiedAt: Long): Int

    @Query("UPDATE habits SET isDeleted = 1, deletedAt = :deletedAt, modifiedAt = :deletedAt WHERE id = :habitId")
    suspend fun softDeleteHabit(habitId: String, deletedAt: Long): Int

    @Query("UPDATE habits SET isDeleted = 0, deletedAt = NULL, modifiedAt = :modifiedAt WHERE id = :habitId")
    suspend fun restoreSoftDeletedHabit(habitId: String, modifiedAt: Long): Int

    @Query("DELETE FROM habits WHERE id = :habitId")
    suspend fun hardDeleteHabitRowUnsafeForTestOnly(habitId: String): Int

    @Query("SELECT COUNT(*) FROM habits WHERE isDeleted = 0 AND status != 'ARCHIVED'")
    suspend fun getActiveHabitCount(): Int

    @Query("SELECT COUNT(*) FROM habits WHERE isDeleted = 0 AND status = 'ARCHIVED'")
    suspend fun getArchivedHabitCount(): Int

    @Transaction
    suspend fun saveHabitWithSubHabitsAndRevisions(
        habit: HabitEntity,
        subHabits: List<HabitSubHabitEntity>,
        revisions: List<HabitConfigRevisionEntity>
    ) {
        upsertHabit(habit)
        if (subHabits.isNotEmpty()) {
            upsertSubHabits(subHabits)
        }
        if (revisions.isNotEmpty()) {
            insertConfigRevisions(revisions)
        }
    }

    @Transaction
    suspend fun reorderHabitsAtomic(orderedIds: List<String>, modifiedAt: Long) {
        val active = getActiveHabitsOnce()
        val byId = active.associateBy { it.id }
        val seen = HashSet<String>()
        var order = 0
        for (id in orderedIds) {
            if (byId.containsKey(id) && seen.add(id)) {
                updateHabitSortOrder(id, order++, modifiedAt)
            }
        }
        for (habit in active) {
            if (seen.add(habit.id)) {
                updateHabitSortOrder(habit.id, order++, modifiedAt)
            }
        }
    }
}
