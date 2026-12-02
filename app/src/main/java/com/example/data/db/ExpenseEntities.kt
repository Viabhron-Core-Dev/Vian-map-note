package com.example.data.db

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Relation
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Entity(
    tableName = "expense_outings",
    indices = [
        Index(value = ["isDeleted", "isArchived", "dateIso"]),
        Index(value = ["dateIso"]),
        Index(value = ["mapPlaceId"]),
        Index(value = ["shopName"])
    ]
)
data class ExpenseOutingEntity(
    @PrimaryKey val id: String,
    val name: String,
    val dateIso: String,
    val shopName: String = "",
    val mapPlaceId: String? = null,
    val currencyCode: String = DEFAULT_CURRENCY_CODE,
    val currencyMinorDigits: Int = DEFAULT_CURRENCY_MINOR_DIGITS,
    val totalMinorUnits: Long = 0L,
    val isArchived: Boolean = false,
    val archivedAt: Long? = null,
    val isDeleted: Boolean = false,
    val deletedAt: Long? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val modifiedAt: Long = System.currentTimeMillis()
) {
    companion object {
        const val DEFAULT_CURRENCY_CODE = "INR"
        const val DEFAULT_CURRENCY_MINOR_DIGITS = 2
    }
}

@Entity(
    tableName = "expense_items",
    foreignKeys = [
        ForeignKey(
            entity = ExpenseOutingEntity::class,
            parentColumns = ["id"],
            childColumns = ["outingId"],
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [
        Index(value = ["outingId"]),
        Index(value = ["outingId", "isDeleted", "sortOrder"]),
        Index(value = ["itemName"])
    ]
)
data class ExpenseItemEntity(
    @PrimaryKey val id: String,
    val outingId: String,
    val itemName: String,
    val priceMinorUnits: Long,
    val measurementType: String = MEASUREMENT_QUANTITY,
    val quantityCount: Int? = null,
    val measurementValue: Double? = null,
    val measurementLabel: String = "",
    val category: String,
    val subcategory: String,
    val comments: String = "",
    val sortOrder: Int = 0,
    val isArchived: Boolean = false,
    val archivedAt: Long? = null,
    val isDeleted: Boolean = false,
    val deletedAt: Long? = null,
    val deletedWithOuting: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val modifiedAt: Long = System.currentTimeMillis()
) {
    companion object {
        const val MEASUREMENT_QUANTITY = "QUANTITY"
        const val MEASUREMENT_WEIGHT = "WEIGHT"
        const val MEASUREMENT_LITRES = "LITRES"
    }
}

data class ExpenseOutingWithItems(
    @Embedded val outing: ExpenseOutingEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "outingId"
    )
    val items: List<ExpenseItemEntity>
) {
    fun activeSortedItems(): List<ExpenseItemEntity> =
        items.filter { !it.isDeleted }
            .sortedWith(
                compareBy<ExpenseItemEntity> { it.sortOrder }
                    .thenBy { it.createdAt }
                    .thenBy { it.id }
            )

    fun allSortedItems(): List<ExpenseItemEntity> =
        items.sortedWith(
            compareBy<ExpenseItemEntity> { it.sortOrder }
                .thenBy { it.createdAt }
                .thenBy { it.id }
        )
}

data class ExpenseItemSuggestionRow(
    val itemName: String,
    val category: String,
    val subcategory: String,
    val modifiedAt: Long
)

@Dao
interface ExpenseDao {
    @Transaction
    @Query(
        """
        SELECT * FROM expense_outings
        WHERE isDeleted = 0 AND isArchived = 0
        ORDER BY dateIso DESC, createdAt DESC, id ASC
        """
    )
    fun observeActiveOutingsWithItems(): Flow<List<ExpenseOutingWithItems>>

    @Transaction
    @Query(
        """
        SELECT * FROM expense_outings
        WHERE isDeleted = 0 AND isArchived = 1
        ORDER BY archivedAt DESC, dateIso DESC, id ASC
        """
    )
    fun observeArchivedOutingsWithItems(): Flow<List<ExpenseOutingWithItems>>

    @Transaction
    @Query("SELECT * FROM expense_outings WHERE id = :outingId LIMIT 1")
    suspend fun getOutingWithItemsById(outingId: String): ExpenseOutingWithItems?

    @Query("SELECT * FROM expense_outings WHERE id = :outingId LIMIT 1")
    suspend fun getOutingById(outingId: String): ExpenseOutingEntity?

    @Transaction
    @Query("SELECT * FROM expense_outings ORDER BY dateIso DESC, createdAt DESC, id ASC")
    suspend fun getAllOutingsWithItemsForBackup(): List<ExpenseOutingWithItems>

    @Query(
        """
        SELECT * FROM expense_items
        WHERE outingId = :outingId AND isDeleted = 0
        ORDER BY sortOrder ASC, createdAt ASC, id ASC
        """
    )
    suspend fun getActiveItemsForOuting(outingId: String): List<ExpenseItemEntity>

    @Query(
        """
        SELECT * FROM expense_items
        WHERE outingId = :outingId
        ORDER BY sortOrder ASC, createdAt ASC, id ASC
        """
    )
    suspend fun getAllItemsForOuting(outingId: String): List<ExpenseItemEntity>

    @Query("SELECT * FROM expense_items WHERE id = :itemId LIMIT 1")
    suspend fun getItemById(itemId: String): ExpenseItemEntity?

    @Query(
        """
        SELECT TRIM(shopName) FROM expense_outings
        WHERE isDeleted = 0 AND TRIM(shopName) != ''
        GROUP BY LOWER(TRIM(shopName))
        ORDER BY MAX(modifiedAt) DESC
        LIMIT 100
        """
    )
    fun observeDistinctShopNames(): Flow<List<String>>

    @Query(
        """
        SELECT itemName, category, subcategory, modifiedAt
        FROM expense_items
        WHERE isDeleted = 0 AND TRIM(itemName) != ''
        ORDER BY modifiedAt DESC, createdAt DESC, id ASC
        LIMIT 500
        """
    )
    fun observeItemSuggestionRows(): Flow<List<ExpenseItemSuggestionRow>>

    @Query("SELECT COALESCE(SUM(priceMinorUnits), 0) FROM expense_items WHERE outingId = :outingId AND isDeleted = 0")
    suspend fun sumActiveItemPricesForOuting(outingId: String): Long

    @Query("SELECT COUNT(*) FROM expense_outings WHERE isDeleted = 0 AND isArchived = 0")
    suspend fun getActiveOutingCount(): Int

    @Query("SELECT COUNT(*) FROM expense_outings WHERE isDeleted = 0 AND isArchived = 1")
    suspend fun getArchivedOutingCount(): Int

    @Upsert
    suspend fun upsertOuting(outing: ExpenseOutingEntity)

    @Upsert
    suspend fun upsertOutings(outings: List<ExpenseOutingEntity>)

    @Upsert
    suspend fun upsertItem(item: ExpenseItemEntity)

    @Upsert
    suspend fun upsertItems(items: List<ExpenseItemEntity>)

    @Query(
        """
        UPDATE expense_outings
        SET totalMinorUnits = :totalMinorUnits, modifiedAt = :modifiedAt
        WHERE id = :outingId
        """
    )
    suspend fun updateOutingTotal(outingId: String, totalMinorUnits: Long, modifiedAt: Long): Int

    @Query(
        """
        UPDATE expense_items
        SET isDeleted = 1, deletedAt = :deletedAt, deletedWithOuting = 0, modifiedAt = :deletedAt
        WHERE id = :itemId AND isDeleted = 0
        """
    )
    suspend fun softDeleteSingleItemRow(itemId: String, deletedAt: Long): Int

    @Query(
        """
        UPDATE expense_outings
        SET isArchived = 1, archivedAt = :archivedAt, modifiedAt = :archivedAt
        WHERE id = :outingId AND isDeleted = 0 AND isArchived = 0
        """
    )
    suspend fun archiveOutingRow(outingId: String, archivedAt: Long): Int

    @Query(
        """
        UPDATE expense_items
        SET isArchived = 1, archivedAt = :archivedAt, modifiedAt = :archivedAt
        WHERE outingId = :outingId AND isDeleted = 0
        """
    )
    suspend fun archiveActiveItemsForOuting(outingId: String, archivedAt: Long): Int

    @Query(
        """
        UPDATE expense_outings
        SET isArchived = 0, archivedAt = NULL, modifiedAt = :restoredAt
        WHERE id = :outingId AND isDeleted = 0 AND isArchived = 1
        """
    )
    suspend fun restoreArchivedOutingRow(outingId: String, restoredAt: Long): Int

    @Query(
        """
        UPDATE expense_items
        SET isArchived = 0, archivedAt = NULL, modifiedAt = :restoredAt
        WHERE outingId = :outingId AND isDeleted = 0
        """
    )
    suspend fun restoreArchivedItemsForOuting(outingId: String, restoredAt: Long): Int

    @Query(
        """
        UPDATE expense_outings
        SET isDeleted = 1, deletedAt = :deletedAt, modifiedAt = :deletedAt
        WHERE id = :outingId AND isDeleted = 0
        """
    )
    suspend fun softDeleteOutingRow(outingId: String, deletedAt: Long): Int

    @Query(
        """
        UPDATE expense_items
        SET isDeleted = 1, deletedAt = :deletedAt, deletedWithOuting = 1, modifiedAt = :deletedAt
        WHERE outingId = :outingId AND isDeleted = 0
        """
    )
    suspend fun softDeleteActiveItemsWithOuting(outingId: String, deletedAt: Long): Int

    @Query(
        """
        UPDATE expense_outings
        SET isDeleted = 0, deletedAt = NULL, modifiedAt = :restoredAt
        WHERE id = :outingId AND isDeleted = 1
        """
    )
    suspend fun restoreSoftDeletedOutingRow(outingId: String, restoredAt: Long): Int

    @Query(
        """
        UPDATE expense_items
        SET isDeleted = 0, deletedAt = NULL, deletedWithOuting = 0, modifiedAt = :restoredAt
        WHERE outingId = :outingId AND isDeleted = 1 AND deletedWithOuting = 1
        """
    )
    suspend fun restoreItemsDeletedWithOuting(outingId: String, restoredAt: Long): Int

    @Query("DELETE FROM expense_outings WHERE id = :outingId")
    suspend fun hardDeleteOutingUnsafeForTestOnly(outingId: String): Int

    @Transaction
    suspend fun saveOutingWithItemsAtomic(
        outing: ExpenseOutingEntity,
        items: List<ExpenseItemEntity>
    ) {
        val exactTotal = items.filter { !it.isDeleted }.sumOf { it.priceMinorUnits }
        upsertOuting(outing.copy(totalMinorUnits = exactTotal))
        if (items.isNotEmpty()) {
            val normalized = items.mapIndexed { index, item ->
                item.copy(
                    outingId = outing.id,
                    sortOrder = index,
                    isArchived = outing.isArchived,
                    archivedAt = if (outing.isArchived) outing.archivedAt else null
                )
            }
            upsertItems(normalized)
        }
    }

    @Transaction
    suspend fun softDeleteItemAndRecalculate(itemId: String, deletedAt: Long): String? {
        val existing = getItemById(itemId) ?: return null
        if (existing.isDeleted) return null
        val updated = softDeleteSingleItemRow(itemId, deletedAt)
        if (updated <= 0) return null
        val recomputed = sumActiveItemPricesForOuting(existing.outingId)
        updateOutingTotal(existing.outingId, recomputed, deletedAt)
        return existing.outingId
    }

    @Transaction
    suspend fun archiveOutingAtomic(outingId: String, archivedAt: Long): Boolean {
        val updated = archiveOutingRow(outingId, archivedAt)
        if (updated <= 0) return false
        archiveActiveItemsForOuting(outingId, archivedAt)
        return true
    }

    @Transaction
    suspend fun restoreArchivedOutingAtomic(outingId: String, restoredAt: Long): Boolean {
        val updated = restoreArchivedOutingRow(outingId, restoredAt)
        if (updated <= 0) return false
        restoreArchivedItemsForOuting(outingId, restoredAt)
        return true
    }

    @Transaction
    suspend fun softDeleteOutingAtomic(outingId: String, deletedAt: Long): Boolean {
        val updated = softDeleteOutingRow(outingId, deletedAt)
        if (updated <= 0) return false
        softDeleteActiveItemsWithOuting(outingId, deletedAt)
        return true
    }

    @Transaction
    suspend fun restoreSoftDeletedOutingAtomic(outingId: String, restoredAt: Long): Boolean {
        val updated = restoreSoftDeletedOutingRow(outingId, restoredAt)
        if (updated <= 0) return false
        restoreItemsDeletedWithOuting(outingId, restoredAt)
        val recomputed = sumActiveItemPricesForOuting(outingId)
        updateOutingTotal(outingId, recomputed, restoredAt)
        return true
    }

    @Transaction
    suspend fun restoreBackupSnapshotAtomic(
        outings: List<ExpenseOutingEntity>,
        items: List<ExpenseItemEntity>,
        restoredAt: Long
    ) {
        if (outings.isNotEmpty()) {
            upsertOutings(outings)
        }
        if (items.isNotEmpty()) {
            upsertItems(items)
        }
        for (outing in outings) {
            val recomputed = sumActiveItemPricesForOuting(outing.id)
            if (recomputed != outing.totalMinorUnits) {
                updateOutingTotal(outing.id, recomputed, restoredAt)
            }
        }
    }
}
