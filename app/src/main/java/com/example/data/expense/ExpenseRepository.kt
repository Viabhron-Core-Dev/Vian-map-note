package com.example.data.expense

import com.example.data.db.AppDatabaseContract
import com.example.data.db.ExpenseDao
import com.example.data.db.ExpenseItemEntity
import com.example.data.db.ExpenseOutingEntity
import com.example.data.db.ExpenseOutingWithItems
import com.example.data.db.UserPlaceDao
import com.example.data.db.UserPlaceEntity
import com.example.data.preferences.AppPreferencesRepository
import com.example.diagnostics.DiagnosticRepository
import com.example.diagnostics.LogSeverity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.Locale
import java.util.UUID

/**
 * Local-first Expense repository backed by shared Room [ExpenseDao], read-only [UserPlaceDao]
 * (zero MapLibre/GL/GPS dependencies), and [AppPreferencesRepository] for default currency.
 */
class ExpenseRepository(
    private val expenseDao: ExpenseDao,
    private val userPlaceDao: UserPlaceDao,
    private val preferencesRepository: AppPreferencesRepository,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    private val writeMutex = Mutex()

    val defaultCurrencyCodeFlow: Flow<String> = preferencesRepository.expenseDefaultCurrencyCodeFlow

    fun observeSavedPlaces(): Flow<List<ExpensePlaceSummary>> =
        userPlaceDao.observeAllPlaces().map { places ->
            places.map { place ->
                ExpensePlaceSummary(
                    id = place.id,
                    name = place.name,
                    category = place.category
                )
            }
        }

    fun observeActiveOutings(): Flow<List<ExpenseOuting>> =
        combine(
            expenseDao.observeActiveOutingsWithItems(),
            userPlaceDao.observeAllPlaces()
        ) { outings, places ->
            val placesById = places.associateBy { it.id }
            outings.map { relation -> mapRelationToDomain(relation, placesById) }
        }

    fun observeArchivedOutings(): Flow<List<ExpenseOuting>> =
        combine(
            expenseDao.observeArchivedOutingsWithItems(),
            userPlaceDao.observeAllPlaces()
        ) { outings, places ->
            val placesById = places.associateBy { it.id }
            outings.map { relation -> mapRelationToDomain(relation, placesById) }
        }

    fun observePastShopNames(): Flow<List<String>> = expenseDao.observeDistinctShopNames()

    fun observePastItemSuggestions(): Flow<List<ExpenseItemSuggestion>> =
        expenseDao.observeItemSuggestionRows().map { rows ->
            val seenLower = HashSet<String>()
            val result = mutableListOf<ExpenseItemSuggestion>()
            for (row in rows) {
                val trimmed = row.itemName.trim()
                if (trimmed.isEmpty()) continue
                val key = trimmed.lowercase(Locale.US)
                if (seenLower.add(key)) {
                    result.add(
                        ExpenseItemSuggestion(
                            itemName = trimmed,
                            lastCategory = row.category,
                            lastSubcategory = row.subcategory
                        )
                    )
                }
            }
            result
        }

    suspend fun setDefaultCurrencyCode(code: String): Result<String> = writeMutex.withLock {
        val normalized = ExpenseCurrencyCatalog.normalizeCode(code)
        if (!ExpenseCurrencyCatalog.isSupportedCode(normalized)) {
            return Result.failure(IllegalArgumentException("Unsupported currency selection"))
        }
        return try {
            preferencesRepository.saveExpenseDefaultCurrencyCode(normalized)
            Result.success(normalized)
        } catch (t: Throwable) {
            DiagnosticRepository.log(
                severity = LogSeverity.ERROR,
                source = "ExpenseRepository",
                description = "Failed to save default currency preference (${t::class.java.simpleName})"
            )
            Result.failure(t)
        }
    }

    suspend fun getOutingById(outingId: String): ExpenseOuting? {
        val relation = expenseDao.getOutingWithItemsById(outingId) ?: return null
        val placeMap = relation.outing.mapPlaceId?.let { placeId ->
            userPlaceDao.getPlaceById(placeId)?.let { mapOf(placeId to it) }
        }.orEmpty()
        return mapRelationToDomain(relation, placeMap)
    }

    suspend fun createOuting(request: ExpenseCreateOutingRequest): Result<ExpenseOuting> =
        writeMutex.withLock {
            val validated = ExpenseValidator.validateOutingRequest(request)
                .getOrElse { return Result.failure(it) }
            val currency = ExpenseCurrencyCatalog.resolve(validated.currencyCode)
            val now = clock()
            val outingId = "exp_out_${UUID.randomUUID()}"

            // Price semantics: each item's priceMinorUnits is the line's total cost.
            // Outing total is the exact sum of line prices (never multiplied by qty/weight/litres).
            val exactTotalMinorUnits = validated.items.sumOf { it.priceMinorUnits }

            val outingEntity = ExpenseOutingEntity(
                id = outingId,
                name = validated.name,
                dateIso = validated.dateIso,
                shopName = validated.shopName,
                mapPlaceId = validated.mapPlaceId,
                currencyCode = currency.code,
                currencyMinorDigits = currency.minorDigits,
                totalMinorUnits = exactTotalMinorUnits,
                isArchived = false,
                archivedAt = null,
                isDeleted = false,
                deletedAt = null,
                createdAt = now,
                modifiedAt = now
            )

            val itemEntities = validated.items.mapIndexed { index, item ->
                ExpenseItemEntity(
                    id = "exp_item_${UUID.randomUUID()}",
                    outingId = outingId,
                    itemName = item.itemName,
                    priceMinorUnits = item.priceMinorUnits,
                    measurementType = item.measurementType.storageValue,
                    quantityCount = item.quantityCount,
                    measurementValue = item.measurementValue,
                    measurementLabel = item.measurementLabel,
                    category = item.category,
                    subcategory = item.subcategory,
                    comments = item.comments,
                    sortOrder = index,
                    isArchived = false,
                    archivedAt = null,
                    isDeleted = false,
                    deletedAt = null,
                    deletedWithOuting = false,
                    createdAt = now,
                    modifiedAt = now
                )
            }

            return try {
                expenseDao.saveOutingWithItemsAtomic(outingEntity, itemEntities)
                val saved = getOutingById(outingId)
                    ?: return Result.failure(IllegalStateException("Saved outing could not be loaded"))
                Result.success(saved)
            } catch (t: Throwable) {
                DiagnosticRepository.log(
                    severity = LogSeverity.ERROR,
                    source = "ExpenseRepository",
                    description = "Failed to save expense outing (${t::class.java.simpleName})"
                )
                Result.failure(t)
            }
        }

    suspend fun deleteLineItem(itemId: String): Result<Boolean> = writeMutex.withLock {
        return try {
            val now = clock()
            val affectedOutingId = expenseDao.softDeleteItemAndRecalculate(itemId, now)
            Result.success(affectedOutingId != null)
        } catch (t: Throwable) {
            DiagnosticRepository.log(
                severity = LogSeverity.ERROR,
                source = "ExpenseRepository",
                description = "Failed to delete expense line item (${t::class.java.simpleName})"
            )
            Result.failure(t)
        }
    }

    suspend fun archiveOuting(outingId: String): Result<Boolean> = writeMutex.withLock {
        return try {
            val archived = expenseDao.archiveOutingAtomic(outingId, clock())
            Result.success(archived)
        } catch (t: Throwable) {
            DiagnosticRepository.log(
                severity = LogSeverity.ERROR,
                source = "ExpenseRepository",
                description = "Failed to archive expense outing (${t::class.java.simpleName})"
            )
            Result.failure(t)
        }
    }

    suspend fun archiveOutings(outingIds: Collection<String>): ExpenseBulkActionResult =
        writeMutex.withLock {
            val distinctIds = outingIds.distinct()
            var succeeded = 0
            var failed = 0
            val now = clock()
            for (id in distinctIds) {
                val ok = try {
                    expenseDao.archiveOutingAtomic(id, now)
                } catch (t: Throwable) {
                    DiagnosticRepository.log(
                        severity = LogSeverity.ERROR,
                        source = "ExpenseRepository",
                        description = "Bulk archive failed for one expense outing (${t::class.java.simpleName})"
                    )
                    false
                }
                if (ok) succeeded++ else failed++
            }
            ExpenseBulkActionResult(
                requestedCount = distinctIds.size,
                succeededCount = succeeded,
                failedCount = failed
            )
        }

    suspend fun restoreArchivedOuting(outingId: String): Result<Boolean> = writeMutex.withLock {
        return try {
            val restored = expenseDao.restoreArchivedOutingAtomic(outingId, clock())
            Result.success(restored)
        } catch (t: Throwable) {
            DiagnosticRepository.log(
                severity = LogSeverity.ERROR,
                source = "ExpenseRepository",
                description = "Failed to restore archived expense outing (${t::class.java.simpleName})"
            )
            Result.failure(t)
        }
    }

    suspend fun softDeleteOuting(outingId: String): Result<Boolean> = writeMutex.withLock {
        return try {
            val deleted = expenseDao.softDeleteOutingAtomic(outingId, clock())
            Result.success(deleted)
        } catch (t: Throwable) {
            DiagnosticRepository.log(
                severity = LogSeverity.ERROR,
                source = "ExpenseRepository",
                description = "Failed to soft-delete expense outing (${t::class.java.simpleName})"
            )
            Result.failure(t)
        }
    }

    suspend fun softDeleteOutings(outingIds: Collection<String>): ExpenseBulkActionResult =
        writeMutex.withLock {
            val distinctIds = outingIds.distinct()
            var succeeded = 0
            var failed = 0
            val now = clock()
            for (id in distinctIds) {
                val ok = try {
                    expenseDao.softDeleteOutingAtomic(id, now)
                } catch (t: Throwable) {
                    DiagnosticRepository.log(
                        severity = LogSeverity.ERROR,
                        source = "ExpenseRepository",
                        description = "Bulk soft-delete failed for one expense outing (${t::class.java.simpleName})"
                    )
                    false
                }
                if (ok) succeeded++ else failed++
            }
            ExpenseBulkActionResult(
                requestedCount = distinctIds.size,
                succeededCount = succeeded,
                failedCount = failed
            )
        }

    suspend fun restoreSoftDeletedOuting(outingId: String): Result<Boolean> = writeMutex.withLock {
        return try {
            val restored = expenseDao.restoreSoftDeletedOutingAtomic(outingId, clock())
            Result.success(restored)
        } catch (t: Throwable) {
            DiagnosticRepository.log(
                severity = LogSeverity.ERROR,
                source = "ExpenseRepository",
                description = "Failed to restore soft-deleted expense outing (${t::class.java.simpleName})"
            )
            Result.failure(t)
        }
    }

    /**
     * Exports all Expense outings and child items (including archived and soft-deleted rows)
     * for the shared App Backup & Restore contract.
     */
    suspend fun exportBackupSnapshot(): ExpenseBackupSnapshot {
        val relations = expenseDao.getAllOutingsWithItemsForBackup()
        return ExpenseBackupSnapshot(
            schemaVersion = AppDatabaseContract.CURRENT_VERSION,
            exportedAtEpochMs = clock(),
            outings = relations.map { it.outing },
            items = relations.flatMap { it.allSortedItems() }
        )
    }

    /**
     * Restores an Expense backup snapshot preserving IDs, parent relationships, ISO currency
     * snapshots, and optional Map Place IDs. Missing Map Places never block restoration.
     */
    suspend fun restoreBackupSnapshot(snapshot: ExpenseBackupSnapshot): Result<Int> =
        writeMutex.withLock {
            return try {
                val outingIds = snapshot.outings.map { it.id }.toSet()
                val validItems = snapshot.items.filter { it.outingId in outingIds }
                expenseDao.restoreBackupSnapshotAtomic(
                    outings = snapshot.outings,
                    items = validItems,
                    restoredAt = clock()
                )
                Result.success(snapshot.outings.size)
            } catch (t: Throwable) {
                DiagnosticRepository.log(
                    severity = LogSeverity.ERROR,
                    source = "ExpenseRepository",
                    description = "Failed to restore expense backup snapshot (${t::class.java.simpleName})"
                )
                Result.failure(t)
            }
        }

    private fun mapRelationToDomain(
        relation: ExpenseOutingWithItems,
        placesById: Map<String, UserPlaceEntity>
    ): ExpenseOuting {
        val outing = relation.outing
        val activeItems = relation.activeSortedItems().map { entity ->
            ExpenseLineItem(
                id = entity.id,
                outingId = entity.outingId,
                itemName = entity.itemName,
                priceMinorUnits = entity.priceMinorUnits,
                measurementType = ExpenseMeasurementType.fromStorage(entity.measurementType),
                quantityCount = entity.quantityCount,
                measurementValue = entity.measurementValue,
                measurementLabel = entity.measurementLabel,
                category = entity.category,
                subcategory = entity.subcategory,
                comments = entity.comments,
                sortOrder = entity.sortOrder,
                isArchived = entity.isArchived,
                archivedAt = entity.archivedAt,
                isDeleted = entity.isDeleted,
                deletedAt = entity.deletedAt,
                createdAt = entity.createdAt,
                modifiedAt = entity.modifiedAt
            )
        }

        val placeId = outing.mapPlaceId?.trim()?.takeIf { it.isNotEmpty() }
        val placeStatus = if (placeId == null) {
            ExpensePlaceLinkStatus.None
        } else {
            val matched = placesById[placeId]
            if (matched != null) {
                ExpensePlaceLinkStatus.Linked(
                    placeId = matched.id,
                    placeName = matched.name,
                    placeCategory = matched.category
                )
            } else {
                ExpensePlaceLinkStatus.Unavailable(placeId = placeId)
            }
        }

        return ExpenseOuting(
            id = outing.id,
            name = outing.name,
            dateIso = outing.dateIso,
            shopName = outing.shopName,
            mapPlaceId = placeId,
            placeLinkStatus = placeStatus,
            currencyCode = ExpenseCurrencyCatalog.normalizeCode(outing.currencyCode),
            currencyMinorDigits = outing.currencyMinorDigits.coerceIn(0, 3),
            totalMinorUnits = outing.totalMinorUnits,
            isArchived = outing.isArchived,
            archivedAt = outing.archivedAt,
            isDeleted = outing.isDeleted,
            deletedAt = outing.deletedAt,
            createdAt = outing.createdAt,
            modifiedAt = outing.modifiedAt,
            items = activeItems
        )
    }
}
