package com.example.data.db

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Relation
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Entity(
    tableName = "retained_tiles",
    primaryKeys = ["providerId", "category", "z", "x", "y"]
)
data class RetainedTileEntity(
    val providerId: String,
    val category: String,
    val z: Int,
    val x: Int,
    val y: Int,
    val filePath: String,
    val byteSize: Long,
    val checksum: String,
    val fetchTimestamp: Long = System.currentTimeMillis(),
    val etag: String? = null,
    val sourceUrl: String = "",
    val attribution: String = "",
    val retentionPermission: String = "PERMITTED",
    val integrityStatus: String = "VALID"
)

@Dao
interface RetainedTileDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTile(tile: RetainedTileEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTiles(tiles: List<RetainedTileEntity>)

    @Query("SELECT * FROM retained_tiles WHERE providerId = :providerId AND category = :category AND z = :z AND x = :x AND y = :y LIMIT 1")
    suspend fun getTile(providerId: String, category: String, z: Int, x: Int, y: Int): RetainedTileEntity?

    @Query("SELECT * FROM retained_tiles ORDER BY fetchTimestamp DESC")
    fun getAllTilesFlow(): Flow<List<RetainedTileEntity>>

    @Query("SELECT COUNT(*) FROM retained_tiles")
    suspend fun getTileCount(): Int

    @Query("SELECT SUM(byteSize) FROM retained_tiles")
    suspend fun getTotalBytes(): Long?

    @Query("SELECT COUNT(*) FROM retained_tiles WHERE category = :category")
    suspend fun getTileCountByCategory(category: String): Int

    @Query("DELETE FROM retained_tiles WHERE providerId = :providerId AND category = :category AND z = :z AND x = :x AND y = :y")
    suspend fun deleteTile(providerId: String, category: String, z: Int, x: Int, y: Int)

    @Query("SELECT COUNT(*) FROM retained_tiles WHERE providerId = :providerId")
    suspend fun getTileCountByProvider(providerId: String): Int

    @Query("SELECT SUM(byteSize) FROM retained_tiles WHERE providerId = :providerId")
    suspend fun getBytesByProvider(providerId: String): Long?

    @Query("DELETE FROM retained_tiles WHERE providerId = :providerId")
    suspend fun deleteTilesByProvider(providerId: String): Int

    @Query("SELECT DISTINCT providerId FROM retained_tiles")
    suspend fun getAllProviderIds(): List<String>

    @Query("SELECT * FROM retained_tiles WHERE providerId = :providerId")
    suspend fun getTilesByProvider(providerId: String): List<RetainedTileEntity>
}

@Entity(tableName = "osm_pois")
data class OsmPoiRecord(
    @PrimaryKey val osmId: Long,
    val name: String,
    val category: String,
    val subCategory: String? = null,
    val latitude: Double,
    val longitude: Double,
    val sourceTileZ: Int,
    val sourceTileX: Int,
    val sourceTileY: Int,
    val tagsJson: String = "{}",
    val layerName: String = "poi",
    val fetchTimestamp: Long = System.currentTimeMillis()
)

data class CategoryCountTuple(
    val category: String,
    val count: Int
)

@Dao
interface OsmPoiDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPois(pois: List<OsmPoiRecord>)

    @Query("""
        SELECT * FROM osm_pois
        WHERE name LIKE '%' || :escapedQuery || '%' ESCAPE '\'
           OR category LIKE '%' || :escapedQuery || '%' ESCAPE '\'
           OR COALESCE(subCategory, '') LIKE '%' || :escapedQuery || '%' ESCAPE '\'
        ORDER BY
            CASE
                WHEN LOWER(name) = LOWER(:rawQuery) THEN 0
                WHEN LOWER(name) LIKE LOWER(:escapedQuery) || '%' ESCAPE '\' THEN 1
                ELSE 2
            END,
            name ASC
        LIMIT :limit
    """)
    suspend fun searchPois(escapedQuery: String, rawQuery: String = escapedQuery, limit: Int = 20): List<OsmPoiRecord>

    @Query("""
        SELECT * FROM osm_pois
        WHERE (LOWER(category) = LOWER(:category) OR LOWER(COALESCE(subCategory, '')) = LOWER(:category))
          AND (name LIKE '%' || :escapedQuery || '%' ESCAPE '\'
               OR category LIKE '%' || :escapedQuery || '%' ESCAPE '\'
               OR COALESCE(subCategory, '') LIKE '%' || :escapedQuery || '%' ESCAPE '\')
        ORDER BY
            CASE
                WHEN LOWER(name) = LOWER(:rawQuery) THEN 0
                WHEN LOWER(name) LIKE LOWER(:escapedQuery) || '%' ESCAPE '\' THEN 1
                ELSE 2
            END,
            name ASC
        LIMIT :limit
    """)
    suspend fun searchPoisByCategory(
        escapedQuery: String,
        category: String,
        rawQuery: String = escapedQuery,
        limit: Int = 20
    ): List<OsmPoiRecord>

    @Query("""
        SELECT * FROM osm_pois
        WHERE LOWER(category) = LOWER(:category)
           OR LOWER(COALESCE(subCategory, '')) = LOWER(:category)
        ORDER BY name ASC
        LIMIT :limit
    """)
    suspend fun getPoisByCategoryOnly(category: String, limit: Int = 20): List<OsmPoiRecord>

    @Query("""
        SELECT LOWER(category) AS category, COUNT(*) AS count
        FROM osm_pois
        WHERE TRIM(category) != ''
        GROUP BY LOWER(category)
        ORDER BY count DESC, category ASC
        LIMIT :limit
    """)
    suspend fun getCategoryCounts(limit: Int = 25): List<CategoryCountTuple>

    @Query("SELECT COUNT(*) FROM osm_pois")
    suspend fun getPoiCount(): Int

    @Query("SELECT * FROM osm_pois WHERE osmId = :osmId LIMIT 1")
    suspend fun getPoiById(osmId: Long): OsmPoiRecord?

    @Query("SELECT * FROM osm_pois ORDER BY name ASC LIMIT :limit")
    suspend fun getAllPois(limit: Int = 100): List<OsmPoiRecord>

    @Query(
        """
        SELECT * FROM osm_pois
        WHERE latitude BETWEEN :minLat AND :maxLat
          AND longitude BETWEEN :minLng AND :maxLng
        LIMIT :limit
        """
    )
    suspend fun getPoisInBoundingBox(
        minLat: Double,
        maxLat: Double,
        minLng: Double,
        maxLng: Double,
        limit: Int = 150
    ): List<OsmPoiRecord>

    @Query(
        """
        SELECT * FROM osm_pois
        WHERE latitude BETWEEN :minLat AND :maxLat
          AND longitude BETWEEN :minLng AND :maxLng
          AND (
              LOWER(TRIM(category)) IN (:tokens)
              OR LOWER(TRIM(COALESCE(subCategory, ''))) IN (:tokens)
          )
        ORDER BY osmId ASC
        """
    )
    suspend fun getPoisByCategoryTokensInBounds(
        minLat: Double,
        maxLat: Double,
        minLng: Double,
        maxLng: Double,
        tokens: List<String>
    ): List<OsmPoiRecord>

    @Query(
        """
        SELECT * FROM osm_pois
        WHERE latitude BETWEEN :minLat AND :maxLat
          AND longitude BETWEEN :minLng AND :maxLng
        ORDER BY osmId ASC
        LIMIT :limit
        """
    )
    suspend fun getAllPoisInBounds(
        minLat: Double,
        maxLat: Double,
        minLng: Double,
        maxLng: Double,
        limit: Int
    ): List<OsmPoiRecord>

    @Query(
        """
        SELECT COUNT(*) FROM osm_pois
        WHERE latitude BETWEEN :minLat AND :maxLat
          AND longitude BETWEEN :minLng AND :maxLng
        """
    )
    suspend fun countPoisInBounds(
        minLat: Double,
        maxLat: Double,
        minLng: Double,
        maxLng: Double
    ): Int

    @Query("DELETE FROM osm_pois")
    suspend fun clearAllPois()
}

@Entity(tableName = "osm_buildings")
data class OsmBuildingRecord(
    @PrimaryKey val osmId: Long,
    val name: String? = null,
    val buildingType: String = "yes",
    val heightMeters: Float = 0f,
    val minHeightMeters: Float = 0f,
    val sourceTileZ: Int,
    val sourceTileX: Int,
    val sourceTileY: Int,
    val centroidLat: Double = 0.0,
    val centroidLng: Double = 0.0,
    val geometryJson: String = "[]"
)

@Dao
interface OsmBuildingDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBuildings(buildings: List<OsmBuildingRecord>)

    @Query("SELECT COUNT(*) FROM osm_buildings")
    suspend fun getBuildingCount(): Int

    @Query(
        """
        SELECT * FROM osm_buildings
        WHERE centroidLat BETWEEN :minLat AND :maxLat
          AND centroidLng BETWEEN :minLng AND :maxLng
        LIMIT :limit
        """
    )
    suspend fun getBuildingsInBoundingBox(
        minLat: Double,
        maxLat: Double,
        minLng: Double,
        maxLng: Double,
        limit: Int = 60
    ): List<OsmBuildingRecord>
}

@Entity(tableName = "osm_regions")
data class OsmRegionRecord(
    @PrimaryKey val osmId: Long,
    val name: String,
    val adminLevel: Int = 8,
    val boundaryType: String = "administrative",
    val sourceTileZ: Int,
    val sourceTileX: Int,
    val sourceTileY: Int
)

@Dao
interface OsmRegionDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRegions(regions: List<OsmRegionRecord>)

    @Query("SELECT COUNT(*) FROM osm_regions")
    suspend fun getRegionCount(): Int

    @Query(
        """
        SELECT * FROM osm_regions
        WHERE sourceTileZ = :z AND sourceTileX = :x AND sourceTileY = :y
        ORDER BY adminLevel ASC, name ASC
        LIMIT :limit
        """
    )
    suspend fun getRegionsByTile(z: Int, x: Int, y: Int, limit: Int = 30): List<OsmRegionRecord>

    @Query("SELECT * FROM osm_regions ORDER BY adminLevel ASC, name ASC LIMIT :limit")
    suspend fun getRecentRegions(limit: Int = 30): List<OsmRegionRecord>
}

@Entity(tableName = "osm_roads")
data class OsmRoadRecord(
    @PrimaryKey val osmId: Long,
    val name: String? = null,
    val highwayClass: String,
    val isOneway: Boolean = false,
    val sourceTileZ: Int,
    val sourceTileX: Int,
    val sourceTileY: Int,
    val geometryJson: String = "[]"
)

@Dao
interface OsmRoadDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRoads(roads: List<OsmRoadRecord>)

    @Query("SELECT COUNT(*) FROM osm_roads")
    suspend fun getRoadCount(): Int

    @Query(
        """
        SELECT * FROM osm_roads
        WHERE sourceTileZ = :z AND sourceTileX = :x AND sourceTileY = :y
          AND name IS NOT NULL AND TRIM(name) != ''
        LIMIT :limit
        """
    )
    suspend fun getNamedRoadsByTile(z: Int, x: Int, y: Int, limit: Int = 60): List<OsmRoadRecord>
}

@Entity(
    tableName = "routing_graph_tiles",
    primaryKeys = ["level", "tileIndex"]
)
data class RoutingGraphTileRecord(
    val level: Int,
    val tileIndex: Long,
    val status: String = "NOT_CONFIGURED",
    val filePath: String? = null,
    val byteSize: Long = 0L,
    val lastChecked: Long = System.currentTimeMillis()
)

@Dao
interface RoutingGraphTileDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertGraphTiles(tiles: List<RoutingGraphTileRecord>)

    @Query("SELECT * FROM routing_graph_tiles WHERE level = :level AND tileIndex = :tileIndex LIMIT 1")
    suspend fun getGraphTile(level: Int, tileIndex: Long): RoutingGraphTileRecord?

    @Query("SELECT COUNT(*) FROM routing_graph_tiles WHERE status = 'DOWNLOADED'")
    suspend fun getDownloadedTileCount(): Int
}

@Entity(
    tableName = "user_places",
    indices = [
        Index(value = ["isPlacemark"]),
        Index(value = ["updatedAt"])
    ]
)
data class UserPlaceEntity(
    @PrimaryKey val id: String,
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val description: String = "",
    val addressLabel: String? = null,
    val category: String = "placemark",
    val tagsCsv: String = "",
    val isPlacemark: Boolean = true,
    val linkedModuleRef: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Dao
interface UserPlaceDao {
    @Query("SELECT * FROM user_places WHERE isPlacemark = 1 ORDER BY updatedAt DESC")
    fun observePlacemarks(): Flow<List<UserPlaceEntity>>

    @Query("SELECT * FROM user_places ORDER BY updatedAt DESC")
    fun observeAllPlaces(): Flow<List<UserPlaceEntity>>

    @Query("SELECT * FROM user_places WHERE id = :id LIMIT 1")
    suspend fun getPlaceById(id: String): UserPlaceEntity?

    @Query("SELECT * FROM user_places WHERE isPlacemark = 1 ORDER BY updatedAt DESC")
    suspend fun getAllPlacemarksOnce(): List<UserPlaceEntity>

    @Query(
        """
        SELECT * FROM user_places
        WHERE latitude BETWEEN :minLat AND :maxLat
          AND longitude BETWEEN :minLng AND :maxLng
        ORDER BY updatedAt DESC
        """
    )
    suspend fun getNearbyPlaces(
        minLat: Double,
        maxLat: Double,
        minLng: Double,
        maxLng: Double
    ): List<UserPlaceEntity>

    @Query("SELECT COUNT(*) FROM user_places WHERE isPlacemark = 1")
    suspend fun getPlacemarkCount(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPlace(place: UserPlaceEntity)

    @Query("DELETE FROM user_places WHERE id = :id")
    suspend fun deletePlaceById(id: String): Int

    @Query("DELETE FROM user_places")
    suspend fun clearAllPlaces()
}

@Entity(
    tableName = "saved_routes",
    indices = [Index(value = ["updatedAt"])]
)
data class SavedRouteEntity(
    @PrimaryKey val id: String,
    val name: String,
    val description: String = "",
    val geometryJson: String,
    val pointCount: Int,
    val totalDistanceMeters: Double,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "route_waypoints",
    foreignKeys = [
        ForeignKey(
            entity = SavedRouteEntity::class,
            parentColumns = ["id"],
            childColumns = ["routeId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = UserPlaceEntity::class,
            parentColumns = ["id"],
            childColumns = ["placeId"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [
        Index(value = ["routeId"]),
        Index(value = ["placeId"])
    ]
)
data class RouteWaypointEntity(
    @PrimaryKey val id: String,
    val routeId: String,
    val placeId: String? = null,
    val orderIndex: Int,
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val notes: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

data class SavedRouteWithWaypoints(
    @Embedded val route: SavedRouteEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "routeId"
    )
    val waypoints: List<RouteWaypointEntity>
)

@Dao
interface SavedRouteDao {
    @Transaction
    @Query("SELECT * FROM saved_routes ORDER BY updatedAt DESC")
    fun observeRoutesWithWaypoints(): Flow<List<SavedRouteWithWaypoints>>

    @Transaction
    @Query("SELECT * FROM saved_routes WHERE id = :routeId LIMIT 1")
    suspend fun getRouteWithWaypoints(routeId: String): SavedRouteWithWaypoints?

    @Query("SELECT COUNT(*) FROM saved_routes")
    suspend fun getRouteCount(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRoute(route: SavedRouteEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertWaypoints(waypoints: List<RouteWaypointEntity>)

    @Query("DELETE FROM route_waypoints WHERE routeId = :routeId")
    suspend fun deleteWaypointsForRoute(routeId: String)

    @Query("DELETE FROM saved_routes WHERE id = :routeId")
    suspend fun deleteRouteById(routeId: String): Int

    @Query("DELETE FROM saved_routes")
    suspend fun clearAllRoutes()

    @Transaction
    suspend fun saveRouteWithWaypoints(
        route: SavedRouteEntity,
        waypoints: List<RouteWaypointEntity>
    ) {
        upsertRoute(route)
        deleteWaypointsForRoute(route.id)
        if (waypoints.isNotEmpty()) {
            insertWaypoints(waypoints)
        }
    }
}

@Entity(
    tableName = "saved_areas",
    indices = [
        Index(value = ["updatedAt"]),
        Index(value = ["latitude", "longitude"])
    ]
)
data class SavedAreaEntity(
    @PrimaryKey val id: String,
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val addressLabel: String = "",
    val locality: String = "",
    val region: String = "",
    val country: String = "",
    val featureName: String = "",
    val category: String = "area",
    val geographicDetails: String = "",
    val nearbySummaryJson: String = "[]",
    val retainedNearbyCount: Int = 0,
    val wikiTitle: String? = null,
    val wikiSummary: String? = null,
    val wikiUrl: String? = null,
    val wikidataId: String? = null,
    val sourceAttribution: String = "",
    val dataProvenance: String = "LOCAL_ONLY",
    val userNotes: String = "",
    val tagsCsv: String = "",
    val retrievedAt: Long = System.currentTimeMillis(),
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Dao
interface SavedAreaDao {
    @Query("SELECT * FROM saved_areas ORDER BY updatedAt DESC")
    fun observeSavedAreas(): Flow<List<SavedAreaEntity>>

    @Query("SELECT * FROM saved_areas WHERE id = :id LIMIT 1")
    suspend fun getSavedAreaById(id: String): SavedAreaEntity?

    @Query(
        """
        SELECT * FROM saved_areas
        WHERE latitude BETWEEN :minLat AND :maxLat
          AND longitude BETWEEN :minLng AND :maxLng
        ORDER BY updatedAt DESC
        """
    )
    suspend fun getNearbySavedAreas(
        minLat: Double,
        maxLat: Double,
        minLng: Double,
        maxLng: Double
    ): List<SavedAreaEntity>

    @Query("SELECT COUNT(*) FROM saved_areas")
    suspend fun getSavedAreaCount(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSavedArea(area: SavedAreaEntity)

    @Query("DELETE FROM saved_areas WHERE id = :id")
    suspend fun deleteSavedAreaById(id: String): Int

    @Query("DELETE FROM saved_areas")
    suspend fun clearAllSavedAreas()
}

@Database(
    entities = [
        RetainedTileEntity::class,
        OsmPoiRecord::class,
        OsmBuildingRecord::class,
        OsmRegionRecord::class,
        OsmRoadRecord::class,
        RoutingGraphTileRecord::class,
        UserPlaceEntity::class,
        SavedRouteEntity::class,
        RouteWaypointEntity::class,
        SavedAreaEntity::class,
        NoteEntity::class,
        NoteChecklistItemEntity::class,
        HabitEntity::class,
        HabitSubHabitEntity::class,
        HabitConfigRevisionEntity::class,
        HabitRecordEntity::class,
        TaskProgressLogEntity::class,
        ExpenseOutingEntity::class,
        ExpenseItemEntity::class,
        MemoryPalaceAreaEntity::class,
        MemoryPalaceBuildingEntity::class,
        MemoryPalaceFloorEntity::class,
        MemoryPalaceRoomEntity::class,
        MemoryPalaceBlueprintEntity::class,
        MemoryPalaceWallEntity::class,
        MemoryPalaceOpeningEntity::class,
        MemoryPalaceFurnitureEntity::class,
        MemoryPalaceFurnitureCellEntity::class,
        MemoryPalaceSpatialLinkEntity::class,
        MemoryPalaceInformationRecordEntity::class,
        MemoryPalaceDoorConnectionEntity::class,
        MemoryPalaceAreaPointEntity::class,
        MemoryPalaceAreaPathEntity::class,
        MemoryPalaceAreaPathVertexEntity::class
    ],
    version = AppDatabaseContract.CURRENT_VERSION,
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun retainedTileDao(): RetainedTileDao
    abstract fun osmPoiDao(): OsmPoiDao
    abstract fun osmBuildingDao(): OsmBuildingDao
    abstract fun osmRegionDao(): OsmRegionDao
    abstract fun osmRoadDao(): OsmRoadDao
    abstract fun routingGraphTileDao(): RoutingGraphTileDao
    abstract fun userPlaceDao(): UserPlaceDao
    abstract fun savedRouteDao(): SavedRouteDao
    abstract fun savedAreaDao(): SavedAreaDao
    abstract fun notesDao(): NotesDao
    abstract fun habitsDao(): HabitsDao
    abstract fun expenseDao(): ExpenseDao
    abstract fun memoryPalaceDao(): MemoryPalaceDao
    abstract fun memoryPalaceBlueprintDao(): MemoryPalaceBlueprintDao
    abstract fun memoryPalaceInformationDao(): MemoryPalaceInformationDao
    abstract fun memoryPalaceDoorConnectionDao(): MemoryPalaceDoorConnectionDao
    abstract fun memoryPalaceAreaOverlayDao(): MemoryPalaceAreaOverlayDao

    companion object {
        @Volatile
        private var instance: AppDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `user_places` (
                        `id` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `latitude` REAL NOT NULL,
                        `longitude` REAL NOT NULL,
                        `description` TEXT NOT NULL,
                        `addressLabel` TEXT,
                        `category` TEXT NOT NULL,
                        `tagsCsv` TEXT NOT NULL,
                        `isPlacemark` INTEGER NOT NULL,
                        `linkedModuleRef` TEXT,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_user_places_isPlacemark` ON `user_places` (`isPlacemark`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_user_places_updatedAt` ON `user_places` (`updatedAt`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `saved_routes` (
                        `id` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `description` TEXT NOT NULL,
                        `geometryJson` TEXT NOT NULL,
                        `pointCount` INTEGER NOT NULL,
                        `totalDistanceMeters` REAL NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_saved_routes_updatedAt` ON `saved_routes` (`updatedAt`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `route_waypoints` (
                        `id` TEXT NOT NULL,
                        `routeId` TEXT NOT NULL,
                        `placeId` TEXT,
                        `orderIndex` INTEGER NOT NULL,
                        `name` TEXT NOT NULL,
                        `latitude` REAL NOT NULL,
                        `longitude` REAL NOT NULL,
                        `notes` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`routeId`) REFERENCES `saved_routes`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
                        FOREIGN KEY(`placeId`) REFERENCES `user_places`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_route_waypoints_routeId` ON `route_waypoints` (`routeId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_route_waypoints_placeId` ON `route_waypoints` (`placeId`)")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `saved_areas` (
                        `id` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `latitude` REAL NOT NULL,
                        `longitude` REAL NOT NULL,
                        `addressLabel` TEXT NOT NULL,
                        `locality` TEXT NOT NULL,
                        `region` TEXT NOT NULL,
                        `country` TEXT NOT NULL,
                        `featureName` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `geographicDetails` TEXT NOT NULL,
                        `nearbySummaryJson` TEXT NOT NULL,
                        `retainedNearbyCount` INTEGER NOT NULL,
                        `wikiTitle` TEXT,
                        `wikiSummary` TEXT,
                        `wikiUrl` TEXT,
                        `wikidataId` TEXT,
                        `sourceAttribution` TEXT NOT NULL,
                        `dataProvenance` TEXT NOT NULL,
                        `userNotes` TEXT NOT NULL,
                        `tagsCsv` TEXT NOT NULL,
                        `retrievedAt` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_saved_areas_updatedAt` ON `saved_areas` (`updatedAt`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_saved_areas_latitude_longitude` ON `saved_areas` (`latitude`, `longitude`)")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `notes` (
                        `id` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `body` TEXT NOT NULL,
                        `noteType` TEXT NOT NULL,
                        `colorKey` TEXT NOT NULL,
                        `isArchived` INTEGER NOT NULL,
                        `isDeleted` INTEGER NOT NULL,
                        `deletedAt` INTEGER,
                        `createdAt` INTEGER NOT NULL,
                        `modifiedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_notes_isDeleted_isArchived_modifiedAt` ON `notes` (`isDeleted`, `isArchived`, `modifiedAt`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_notes_createdAt` ON `notes` (`createdAt`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_notes_colorKey` ON `notes` (`colorKey`)"
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `note_checklist_items` (
                        `id` TEXT NOT NULL,
                        `noteId` TEXT NOT NULL,
                        `text` TEXT NOT NULL,
                        `isChecked` INTEGER NOT NULL,
                        `sortOrder` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`noteId`) REFERENCES `notes`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_note_checklist_items_noteId` ON `note_checklist_items` (`noteId`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_note_checklist_items_noteId_sortOrder` ON `note_checklist_items` (`noteId`, `sortOrder`)"
                )
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `habits` (
                        `id` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `icon` TEXT,
                        `notes` TEXT NOT NULL,
                        `mode` TEXT NOT NULL,
                        `kind` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `isDeleted` INTEGER NOT NULL,
                        `deletedAt` INTEGER,
                        `sortOrder` INTEGER NOT NULL,
                        `scheduleType` TEXT NOT NULL,
                        `weeklyTargetCount` INTEGER,
                        `customWeekdaysMask` INTEGER NOT NULL,
                        `specificDatesCsv` TEXT NOT NULL,
                        `targetComparison` TEXT,
                        `targetValue` REAL,
                        `targetUnit` TEXT NOT NULL,
                        `taskTotalQuota` INTEGER,
                        `taskUnit` TEXT NOT NULL,
                        `taskDeadlineIso` TEXT,
                        `taskCompletedAt` INTEGER,
                        `pausedAt` INTEGER,
                        `archivedAt` INTEGER,
                        `createdAt` INTEGER NOT NULL,
                        `modifiedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_habits_isDeleted_status_sortOrder` ON `habits` (`isDeleted`, `status`, `sortOrder`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_habits_mode_status` ON `habits` (`mode`, `status`)"
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `habit_sub_habits` (
                        `id` TEXT NOT NULL,
                        `parentHabitId` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `kind` TEXT NOT NULL,
                        `scheduleType` TEXT NOT NULL,
                        `weeklyTargetCount` INTEGER,
                        `customWeekdaysMask` INTEGER NOT NULL,
                        `specificDatesCsv` TEXT NOT NULL,
                        `targetComparison` TEXT,
                        `targetValue` REAL,
                        `targetUnit` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `isDeleted` INTEGER NOT NULL,
                        `sortOrder` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `modifiedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`parentHabitId`) REFERENCES `habits`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_habit_sub_habits_parentHabitId` ON `habit_sub_habits` (`parentHabitId`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_habit_sub_habits_parentHabitId_sortOrder` ON `habit_sub_habits` (`parentHabitId`, `sortOrder`)"
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `habit_config_revisions` (
                        `id` TEXT NOT NULL,
                        `habitId` TEXT NOT NULL,
                        `subHabitId` TEXT,
                        `effectiveFromDateIso` TEXT NOT NULL,
                        `effectiveFromEpochMs` INTEGER NOT NULL,
                        `status` TEXT NOT NULL,
                        `scheduleType` TEXT NOT NULL,
                        `weeklyTargetCount` INTEGER,
                        `customWeekdaysMask` INTEGER NOT NULL,
                        `specificDatesCsv` TEXT NOT NULL,
                        `targetComparison` TEXT,
                        `targetValue` REAL,
                        `targetUnit` TEXT NOT NULL,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`habitId`) REFERENCES `habits`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT,
                        FOREIGN KEY(`subHabitId`) REFERENCES `habit_sub_habits`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_habit_config_revisions_habitId` ON `habit_config_revisions` (`habitId`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_habit_config_revisions_subHabitId` ON `habit_config_revisions` (`subHabitId`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_habit_config_revisions_habitId_subHabitId_effectiveFromDateIso_effectiveFromEpochMs` ON `habit_config_revisions` (`habitId`, `subHabitId`, `effectiveFromDateIso`, `effectiveFromEpochMs`)"
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `habit_records` (
                        `id` TEXT NOT NULL,
                        `recordKey` TEXT NOT NULL,
                        `habitId` TEXT NOT NULL,
                        `subHabitId` TEXT,
                        `dateIso` TEXT NOT NULL,
                        `recordKind` TEXT NOT NULL,
                        `isCompleted` INTEGER,
                        `numericValue` REAL,
                        `snapshotTargetComparison` TEXT,
                        `snapshotTargetValue` REAL,
                        `snapshotTargetUnit` TEXT NOT NULL,
                        `recordedAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`habitId`) REFERENCES `habits`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT,
                        FOREIGN KEY(`subHabitId`) REFERENCES `habit_sub_habits`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_habit_records_recordKey` ON `habit_records` (`recordKey`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_habit_records_habitId` ON `habit_records` (`habitId`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_habit_records_subHabitId` ON `habit_records` (`subHabitId`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_habit_records_habitId_dateIso` ON `habit_records` (`habitId`, `dateIso`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_habit_records_dateIso` ON `habit_records` (`dateIso`)"
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `task_progress_logs` (
                        `id` TEXT NOT NULL,
                        `habitId` TEXT NOT NULL,
                        `dateIso` TEXT NOT NULL,
                        `deltaUnits` INTEGER NOT NULL,
                        `resultingTotalUnits` INTEGER NOT NULL,
                        `note` TEXT NOT NULL,
                        `recordedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`habitId`) REFERENCES `habits`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_task_progress_logs_habitId` ON `task_progress_logs` (`habitId`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_task_progress_logs_habitId_recordedAt` ON `task_progress_logs` (`habitId`, `recordedAt`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_task_progress_logs_habitId_dateIso` ON `task_progress_logs` (`habitId`, `dateIso`)"
                )
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `habit_records` ADD COLUMN `note` TEXT NOT NULL DEFAULT ''")
            }
        }

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `expense_outings` (
                        `id` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `dateIso` TEXT NOT NULL,
                        `shopName` TEXT NOT NULL,
                        `mapPlaceId` TEXT,
                        `currencyCode` TEXT NOT NULL,
                        `currencyMinorDigits` INTEGER NOT NULL,
                        `totalMinorUnits` INTEGER NOT NULL,
                        `isArchived` INTEGER NOT NULL,
                        `archivedAt` INTEGER,
                        `isDeleted` INTEGER NOT NULL,
                        `deletedAt` INTEGER,
                        `createdAt` INTEGER NOT NULL,
                        `modifiedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_expense_outings_isDeleted_isArchived_dateIso` ON `expense_outings` (`isDeleted`, `isArchived`, `dateIso`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_expense_outings_dateIso` ON `expense_outings` (`dateIso`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_expense_outings_mapPlaceId` ON `expense_outings` (`mapPlaceId`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_expense_outings_shopName` ON `expense_outings` (`shopName`)"
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `expense_items` (
                        `id` TEXT NOT NULL,
                        `outingId` TEXT NOT NULL,
                        `itemName` TEXT NOT NULL,
                        `priceMinorUnits` INTEGER NOT NULL,
                        `measurementType` TEXT NOT NULL,
                        `quantityCount` INTEGER,
                        `measurementValue` REAL,
                        `measurementLabel` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `subcategory` TEXT NOT NULL,
                        `comments` TEXT NOT NULL,
                        `sortOrder` INTEGER NOT NULL,
                        `isArchived` INTEGER NOT NULL,
                        `archivedAt` INTEGER,
                        `isDeleted` INTEGER NOT NULL,
                        `deletedAt` INTEGER,
                        `deletedWithOuting` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `modifiedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`outingId`) REFERENCES `expense_outings`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_expense_items_outingId` ON `expense_items` (`outingId`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_expense_items_outingId_isDeleted_sortOrder` ON `expense_items` (`outingId`, `isDeleted`, `sortOrder`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_expense_items_itemName` ON `expense_items` (`itemName`)"
                )
            }
        }

        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `mp_areas` (
                        `id` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `localX` REAL,
                        `localY` REAL,
                        `sortOrder` INTEGER NOT NULL,
                        `isDeleted` INTEGER NOT NULL,
                        `deletedAt` INTEGER,
                        `createdAt` INTEGER NOT NULL,
                        `modifiedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_mp_areas_isDeleted_sortOrder_modifiedAt` ON `mp_areas` (`isDeleted`, `sortOrder`, `modifiedAt`)"
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `mp_buildings` (
                        `id` TEXT NOT NULL,
                        `areaId` TEXT,
                        `name` TEXT NOT NULL,
                        `localX` REAL,
                        `localY` REAL,
                        `rotationDegrees` REAL NOT NULL,
                        `sortOrder` INTEGER NOT NULL,
                        `isDeleted` INTEGER NOT NULL,
                        `deletedAt` INTEGER,
                        `createdAt` INTEGER NOT NULL,
                        `modifiedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`areaId`) REFERENCES `mp_areas`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_mp_buildings_areaId` ON `mp_buildings` (`areaId`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_mp_buildings_isDeleted_areaId_sortOrder` ON `mp_buildings` (`isDeleted`, `areaId`, `sortOrder`)"
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `mp_floors` (
                        `id` TEXT NOT NULL,
                        `buildingId` TEXT,
                        `name` TEXT NOT NULL,
                        `levelIndex` INTEGER NOT NULL,
                        `elevationLocal` REAL,
                        `localX` REAL,
                        `localY` REAL,
                        `sortOrder` INTEGER NOT NULL,
                        `isDeleted` INTEGER NOT NULL,
                        `deletedAt` INTEGER,
                        `createdAt` INTEGER NOT NULL,
                        `modifiedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`buildingId`) REFERENCES `mp_buildings`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_mp_floors_buildingId` ON `mp_floors` (`buildingId`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_mp_floors_isDeleted_buildingId_levelIndex` ON `mp_floors` (`isDeleted`, `buildingId`, `levelIndex`)"
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `mp_rooms` (
                        `id` TEXT NOT NULL,
                        `floorId` TEXT,
                        `name` TEXT NOT NULL,
                        `localX` REAL,
                        `localY` REAL,
                        `localZ` REAL,
                        `rotationDegrees` REAL NOT NULL,
                        `sortOrder` INTEGER NOT NULL,
                        `isDeleted` INTEGER NOT NULL,
                        `deletedAt` INTEGER,
                        `createdAt` INTEGER NOT NULL,
                        `modifiedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`floorId`) REFERENCES `mp_floors`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_mp_rooms_floorId` ON `mp_rooms` (`floorId`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_mp_rooms_isDeleted_floorId_sortOrder` ON `mp_rooms` (`isDeleted`, `floorId`, `sortOrder`)"
                )
            }
        }

        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `mp_room_blueprints` (
                        `roomId` TEXT NOT NULL,
                        `widthGridUnits` INTEGER NOT NULL,
                        `heightGridUnits` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `modifiedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`roomId`),
                        FOREIGN KEY(`roomId`) REFERENCES `mp_rooms`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_mp_room_blueprints_modifiedAt` ON `mp_room_blueprints` (`modifiedAt`)"
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `mp_room_walls` (
                        `id` TEXT NOT NULL,
                        `roomId` TEXT NOT NULL,
                        `startGridX` INTEGER NOT NULL,
                        `startGridY` INTEGER NOT NULL,
                        `endGridX` INTEGER NOT NULL,
                        `endGridY` INTEGER NOT NULL,
                        `thicknessInches` REAL NOT NULL,
                        `sortOrder` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `modifiedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`roomId`) REFERENCES `mp_room_blueprints`(`roomId`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_mp_room_walls_roomId` ON `mp_room_walls` (`roomId`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_mp_room_walls_roomId_sortOrder` ON `mp_room_walls` (`roomId`, `sortOrder`)"
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `mp_wall_openings` (
                        `id` TEXT NOT NULL,
                        `wallId` TEXT NOT NULL,
                        `openingType` TEXT NOT NULL,
                        `offsetInches` INTEGER NOT NULL,
                        `widthInches` INTEGER NOT NULL,
                        `sortOrder` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `modifiedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`wallId`) REFERENCES `mp_room_walls`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_mp_wall_openings_wallId` ON `mp_wall_openings` (`wallId`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_mp_wall_openings_wallId_offsetInches` ON `mp_wall_openings` (`wallId`, `offsetInches`)"
                )
            }
        }

        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `mp_room_furniture` (
                        `id` TEXT NOT NULL,
                        `roomId` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `sortOrder` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `modifiedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`roomId`) REFERENCES `mp_room_blueprints`(`roomId`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_mp_room_furniture_roomId` ON `mp_room_furniture` (`roomId`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_mp_room_furniture_roomId_sortOrder` ON `mp_room_furniture` (`roomId`, `sortOrder`)"
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_mp_room_furniture_id_roomId` ON `mp_room_furniture` (`id`, `roomId`)"
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `mp_furniture_cells` (
                        `furnitureId` TEXT NOT NULL,
                        `roomId` TEXT NOT NULL,
                        `cellX` INTEGER NOT NULL,
                        `cellY` INTEGER NOT NULL,
                        PRIMARY KEY(`furnitureId`, `cellX`, `cellY`),
                        FOREIGN KEY(`furnitureId`, `roomId`) REFERENCES `mp_room_furniture`(`id`, `roomId`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_mp_furniture_cells_furnitureId_roomId` ON `mp_furniture_cells` (`furnitureId`, `roomId`)"
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_mp_furniture_cells_roomId_cellX_cellY` ON `mp_furniture_cells` (`roomId`, `cellX`, `cellY`)"
                )
            }
        }

        val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // mp_room_blueprints: vertical defaults & ceiling/roof configuration
                db.execSQL("ALTER TABLE `mp_room_blueprints` ADD COLUMN `wallHeightInches` REAL DEFAULT NULL")
                db.execSQL("ALTER TABLE `mp_room_blueprints` ADD COLUMN `wallHeightIsEstimated` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `mp_room_blueprints` ADD COLUMN `ceilingRoofType` TEXT NOT NULL DEFAULT 'NONE'")
                db.execSQL("ALTER TABLE `mp_room_blueprints` ADD COLUMN `ceilingHeightInches` REAL DEFAULT NULL")
                db.execSQL("ALTER TABLE `mp_room_blueprints` ADD COLUMN `ceilingHeightIsEstimated` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `mp_room_blueprints` ADD COLUMN `roofPeakHeightInches` REAL DEFAULT NULL")
                db.execSQL("ALTER TABLE `mp_room_blueprints` ADD COLUMN `roofPeakHeightIsEstimated` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `mp_room_blueprints` ADD COLUMN `description` TEXT NOT NULL DEFAULT ''")

                // mp_room_walls: authoritative height & descriptive info
                db.execSQL("ALTER TABLE `mp_room_walls` ADD COLUMN `heightInches` REAL DEFAULT NULL")
                db.execSQL("ALTER TABLE `mp_room_walls` ADD COLUMN `heightIsEstimated` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `mp_room_walls` ADD COLUMN `material` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `mp_room_walls` ADD COLUMN `description` TEXT NOT NULL DEFAULT ''")

                // mp_wall_openings: authoritative vertical aperture dimensions & properties
                db.execSQL("ALTER TABLE `mp_wall_openings` ADD COLUMN `heightInches` REAL DEFAULT NULL")
                db.execSQL("ALTER TABLE `mp_wall_openings` ADD COLUMN `sillHeightInches` REAL DEFAULT NULL")
                db.execSQL("ALTER TABLE `mp_wall_openings` ADD COLUMN `headHeightInches` REAL DEFAULT NULL")
                db.execSQL("ALTER TABLE `mp_wall_openings` ADD COLUMN `heightIsEstimated` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `mp_wall_openings` ADD COLUMN `propertiesText` TEXT NOT NULL DEFAULT ''")

                // mp_room_furniture: authoritative height, label & properties
                db.execSQL("ALTER TABLE `mp_room_furniture` ADD COLUMN `heightInches` REAL DEFAULT NULL")
                db.execSQL("ALTER TABLE `mp_room_furniture` ADD COLUMN `heightIsEstimated` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `mp_room_furniture` ADD COLUMN `label` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `mp_room_furniture` ADD COLUMN `propertiesText` TEXT NOT NULL DEFAULT ''")

                // mp_spatial_links: stable element ID -> existing Note (notes.id) or Task (habits.id) references
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `mp_spatial_links` (
                        `id` TEXT NOT NULL,
                        `roomId` TEXT NOT NULL,
                        `elementType` TEXT NOT NULL,
                        `elementId` TEXT NOT NULL,
                        `linkType` TEXT NOT NULL,
                        `targetId` TEXT NOT NULL,
                        `sortOrder` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `modifiedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`roomId`) REFERENCES `mp_room_blueprints`(`roomId`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_mp_spatial_links_roomId` ON `mp_spatial_links` (`roomId`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_mp_spatial_links_roomId_elementType_elementId` ON `mp_spatial_links` (`roomId`, `elementType`, `elementId`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_mp_spatial_links_linkType_targetId` ON `mp_spatial_links` (`linkType`, `targetId`)"
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_mp_spatial_links_roomId_elementType_elementId_linkType_targetId` ON `mp_spatial_links` (`roomId`, `elementType`, `elementId`, `linkType`, `targetId`)"
                )
            }
        }

        val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `mp_information_records` (
                        `id` TEXT NOT NULL,
                        `roomId` TEXT NOT NULL,
                        `ownerType` TEXT NOT NULL,
                        `elementId` TEXT,
                        `title` TEXT NOT NULL,
                        `body` TEXT NOT NULL,
                        `sortOrder` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `modifiedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`roomId`) REFERENCES `mp_rooms`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_mp_information_records_roomId` ON `mp_information_records` (`roomId`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_mp_information_records_roomId_sortOrder` ON `mp_information_records` (`roomId`, `sortOrder`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_mp_information_records_roomId_ownerType_elementId_sortOrder` ON `mp_information_records` (`roomId`, `ownerType`, `elementId`, `sortOrder`)"
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `mp_door_connections` (
                        `id` TEXT NOT NULL,
                        `openingAId` TEXT NOT NULL,
                        `openingBId` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `modifiedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`openingAId`) REFERENCES `mp_wall_openings`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
                        FOREIGN KEY(`openingBId`) REFERENCES `mp_wall_openings`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_mp_door_connections_openingAId` ON `mp_door_connections` (`openingAId`)"
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_mp_door_connections_openingBId` ON `mp_door_connections` (`openingBId`)"
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_mp_door_connections_openingAId_openingBId` ON `mp_door_connections` (`openingAId`, `openingBId`)"
                )
            }
        }

        val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `mp_area_points` (
                        `id` TEXT NOT NULL,
                        `areaId` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `localX` REAL NOT NULL,
                        `localY` REAL NOT NULL,
                        `sortOrder` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `modifiedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`areaId`) REFERENCES `mp_areas`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_mp_area_points_areaId` ON `mp_area_points` (`areaId`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_mp_area_points_areaId_sortOrder` ON `mp_area_points` (`areaId`, `sortOrder`)"
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `mp_area_paths` (
                        `id` TEXT NOT NULL,
                        `areaId` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `pathType` TEXT NOT NULL,
                        `widthInches` REAL,
                        `sortOrder` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `modifiedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`areaId`) REFERENCES `mp_areas`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_mp_area_paths_areaId` ON `mp_area_paths` (`areaId`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_mp_area_paths_areaId_sortOrder` ON `mp_area_paths` (`areaId`, `sortOrder`)"
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `mp_area_path_vertices` (
                        `id` TEXT NOT NULL,
                        `pathId` TEXT NOT NULL,
                        `orderIndex` INTEGER NOT NULL,
                        `localX` REAL NOT NULL,
                        `localY` REAL NOT NULL,
                        `pointId` TEXT,
                        `createdAt` INTEGER NOT NULL,
                        `modifiedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`pathId`) REFERENCES `mp_area_paths`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
                        FOREIGN KEY(`pointId`) REFERENCES `mp_area_points`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_mp_area_path_vertices_pathId` ON `mp_area_path_vertices` (`pathId`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_mp_area_path_vertices_pathId_orderIndex` ON `mp_area_path_vertices` (`pathId`, `orderIndex`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_mp_area_path_vertices_pointId` ON `mp_area_path_vertices` (`pointId`)"
                )
            }
        }

        fun getInstance(context: Context): AppDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    AppDatabaseContract.DATABASE_NAME
                )
                    .addMigrations(
                        MIGRATION_1_2,
                        MIGRATION_2_3,
                        MIGRATION_3_4,
                        MIGRATION_4_5,
                        MIGRATION_5_6,
                        MIGRATION_6_7,
                        MIGRATION_7_8,
                        MIGRATION_8_9,
                        MIGRATION_9_10,
                        MIGRATION_10_11,
                        MIGRATION_11_12,
                        MIGRATION_12_13
                    )
                    .fallbackToDestructiveMigration(false)
                    .build().also { instance = it }
            }
        }
    }
}
