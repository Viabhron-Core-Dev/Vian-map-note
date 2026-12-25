package com.example.data.db

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/**
 * Area-owned local-coordinate Point marker (v13).
 * Uses canonical Memory Palace local inches (12 in = 1 ft), completely independent of GPS.
 */
@Entity(
    tableName = "mp_area_points",
    foreignKeys = [
        ForeignKey(
            entity = MemoryPalaceAreaEntity::class,
            parentColumns = ["id"],
            childColumns = ["areaId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["areaId"]),
        Index(value = ["areaId", "sortOrder"])
    ]
)
data class MemoryPalaceAreaPointEntity(
    @PrimaryKey val id: String,
    val areaId: String,
    val name: String,
    val category: String = "LANDMARK",
    val localX: Double,
    val localY: Double,
    val sortOrder: Int = 0,
    val createdAt: Long,
    val modifiedAt: Long
)

/**
 * Area-owned connected polyline Path / Road (v13).
 * Vertices live in [MemoryPalaceAreaPathVertexEntity] ordered by [orderIndex].
 */
@Entity(
    tableName = "mp_area_paths",
    foreignKeys = [
        ForeignKey(
            entity = MemoryPalaceAreaEntity::class,
            parentColumns = ["id"],
            childColumns = ["areaId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["areaId"]),
        Index(value = ["areaId", "sortOrder"])
    ]
)
data class MemoryPalaceAreaPathEntity(
    @PrimaryKey val id: String,
    val areaId: String,
    val name: String,
    val pathType: String = "FOOTPATH",
    val widthInches: Double? = null,
    val sortOrder: Int = 0,
    val createdAt: Long,
    val modifiedAt: Long
)

/**
 * Ordered vertex along a [MemoryPalaceAreaPathEntity] in canonical local inches (v13).
 * Deleting a referenced [MemoryPalaceAreaPointEntity] sets [pointId] to `NULL` while preserving
 * the path geometry cleanly.
 */
@Entity(
    tableName = "mp_area_path_vertices",
    foreignKeys = [
        ForeignKey(
            entity = MemoryPalaceAreaPathEntity::class,
            parentColumns = ["id"],
            childColumns = ["pathId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = MemoryPalaceAreaPointEntity::class,
            parentColumns = ["id"],
            childColumns = ["pointId"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [
        Index(value = ["pathId"]),
        Index(value = ["pathId", "orderIndex"]),
        Index(value = ["pointId"])
    ]
)
data class MemoryPalaceAreaPathVertexEntity(
    @PrimaryKey val id: String,
    val pathId: String,
    val orderIndex: Int,
    val localX: Double,
    val localY: Double,
    val pointId: String? = null,
    val createdAt: Long,
    val modifiedAt: Long
)

@Dao
interface MemoryPalaceAreaOverlayDao {

    // -------------------------------------------------------------------------
    // AREA POINTS
    // -------------------------------------------------------------------------

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertPoint(point: MemoryPalaceAreaPointEntity)

    @Upsert
    suspend fun upsertPoint(point: MemoryPalaceAreaPointEntity)

    @Query(
        """
        SELECT * FROM mp_area_points
        WHERE areaId = :areaId
        ORDER BY sortOrder ASC, createdAt ASC, id ASC
        """
    )
    fun observePointsForArea(areaId: String): Flow<List<MemoryPalaceAreaPointEntity>>

    @Query(
        """
        SELECT * FROM mp_area_points
        WHERE areaId = :areaId
        ORDER BY sortOrder ASC, createdAt ASC, id ASC
        """
    )
    suspend fun getPointsForAreaOnce(areaId: String): List<MemoryPalaceAreaPointEntity>

    @Query("SELECT * FROM mp_area_points WHERE id = :pointId LIMIT 1")
    suspend fun getPointById(pointId: String): MemoryPalaceAreaPointEntity?

    @Query("SELECT COALESCE(MAX(sortOrder), -1) FROM mp_area_points WHERE areaId = :areaId")
    suspend fun getMaxPointSortOrder(areaId: String): Int

    @Query(
        """
        UPDATE mp_area_points
        SET name = :name,
            category = :category,
            localX = :localX,
            localY = :localY,
            sortOrder = :sortOrder,
            modifiedAt = :modifiedAt
        WHERE id = :pointId
        """
    )
    suspend fun updatePoint(
        pointId: String,
        name: String,
        category: String,
        localX: Double,
        localY: Double,
        sortOrder: Int,
        modifiedAt: Long
    ): Int

    @Query("DELETE FROM mp_area_points WHERE id = :pointId")
    suspend fun deletePointById(pointId: String): Int

    @Query(
        """
        SELECT COUNT(DISTINCT pathId) FROM mp_area_path_vertices
        WHERE pointId = :pointId
        """
    )
    suspend fun countPathsReferencingPoint(pointId: String): Int

    // -------------------------------------------------------------------------
    // AREA PATHS & VERTICES
    // -------------------------------------------------------------------------

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertPath(path: MemoryPalaceAreaPathEntity)

    @Upsert
    suspend fun upsertPath(path: MemoryPalaceAreaPathEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertVertices(vertices: List<MemoryPalaceAreaPathVertexEntity>)

    @Query(
        """
        SELECT * FROM mp_area_paths
        WHERE areaId = :areaId
        ORDER BY sortOrder ASC, createdAt ASC, id ASC
        """
    )
    fun observePathsForArea(areaId: String): Flow<List<MemoryPalaceAreaPathEntity>>

    @Query(
        """
        SELECT * FROM mp_area_paths
        WHERE areaId = :areaId
        ORDER BY sortOrder ASC, createdAt ASC, id ASC
        """
    )
    suspend fun getPathsForAreaOnce(areaId: String): List<MemoryPalaceAreaPathEntity>

    @Query("SELECT * FROM mp_area_paths WHERE id = :pathId LIMIT 1")
    suspend fun getPathById(pathId: String): MemoryPalaceAreaPathEntity?

    @Query("SELECT COALESCE(MAX(sortOrder), -1) FROM mp_area_paths WHERE areaId = :areaId")
    suspend fun getMaxPathSortOrder(areaId: String): Int

    @Query(
        """
        UPDATE mp_area_paths
        SET name = :name,
            pathType = :pathType,
            widthInches = :widthInches,
            sortOrder = :sortOrder,
            modifiedAt = :modifiedAt
        WHERE id = :pathId
        """
    )
    suspend fun updatePath(
        pathId: String,
        name: String,
        pathType: String,
        widthInches: Double?,
        sortOrder: Int,
        modifiedAt: Long
    ): Int

    @Query("UPDATE mp_area_paths SET modifiedAt = :modifiedAt WHERE id = :pathId")
    suspend fun touchPathModifiedAt(pathId: String, modifiedAt: Long): Int

    @Query("DELETE FROM mp_area_paths WHERE id = :pathId")
    suspend fun deletePathById(pathId: String): Int

    @Query(
        """
        SELECT v.* FROM mp_area_path_vertices v
        INNER JOIN mp_area_paths p ON v.pathId = p.id
        WHERE p.areaId = :areaId
        ORDER BY p.sortOrder ASC, v.pathId ASC, v.orderIndex ASC, v.id ASC
        """
    )
    fun observeVerticesForArea(areaId: String): Flow<List<MemoryPalaceAreaPathVertexEntity>>

    @Query(
        """
        SELECT v.* FROM mp_area_path_vertices v
        INNER JOIN mp_area_paths p ON v.pathId = p.id
        WHERE p.areaId = :areaId
        ORDER BY p.sortOrder ASC, v.pathId ASC, v.orderIndex ASC, v.id ASC
        """
    )
    suspend fun getVerticesForAreaOnce(areaId: String): List<MemoryPalaceAreaPathVertexEntity>

    @Query(
        """
        SELECT * FROM mp_area_path_vertices
        WHERE pathId = :pathId
        ORDER BY orderIndex ASC, createdAt ASC, id ASC
        """
    )
    suspend fun getVerticesForPathOnce(pathId: String): List<MemoryPalaceAreaPathVertexEntity>

    @Query("DELETE FROM mp_area_path_vertices WHERE pathId = :pathId")
    suspend fun deleteVerticesForPath(pathId: String): Int

    @Transaction
    suspend fun createPathWithVerticesTransaction(
        path: MemoryPalaceAreaPathEntity,
        vertices: List<MemoryPalaceAreaPathVertexEntity>
    ) {
        insertPath(path)
        if (vertices.isNotEmpty()) {
            insertVertices(vertices)
        }
    }

    @Transaction
    suspend fun replacePathVerticesTransaction(
        pathId: String,
        vertices: List<MemoryPalaceAreaPathVertexEntity>,
        modifiedAt: Long
    ) {
        deleteVerticesForPath(pathId)
        if (vertices.isNotEmpty()) {
            insertVertices(vertices)
        }
        touchPathModifiedAt(pathId, modifiedAt)
    }
}
