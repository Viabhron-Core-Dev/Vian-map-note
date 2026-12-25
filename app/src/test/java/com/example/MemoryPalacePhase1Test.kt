package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.AppDatabase
import com.example.data.db.AppDatabaseContract
import com.example.data.db.HabitRecordEntity
import com.example.data.db.MemoryPalaceAreaEntity
import com.example.data.db.MemoryPalaceBuildingEntity
import com.example.data.db.MemoryPalaceFloorEntity
import com.example.data.db.MemoryPalaceRoomEntity
import com.example.data.memorypalace.MemoryPalaceArea
import com.example.data.memorypalace.MemoryPalaceAreaDraft
import com.example.data.memorypalace.MemoryPalaceBuilding
import com.example.data.memorypalace.MemoryPalaceBuildingDraft
import com.example.data.memorypalace.MemoryPalaceFloor
import com.example.data.memorypalace.MemoryPalaceFloorDraft
import com.example.data.memorypalace.MemoryPalaceRepository
import com.example.data.memorypalace.MemoryPalaceRoom
import com.example.data.memorypalace.MemoryPalaceRoomDraft
import com.example.data.memorypalace.MemoryPalaceUnits
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class MemoryPalacePhase1Test {

    private lateinit var context: Context
    private val openDbs = mutableListOf<AppDatabase>()
    private val tempDbFiles = mutableListOf<File>()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @After
    fun tearDown() {
        openDbs.forEach { runCatching { it.close() } }
        openDbs.clear()
        tempDbFiles.forEach { file ->
            runCatching { file.delete() }
            runCatching { File("${file.path}-wal").delete() }
            runCatching { File("${file.path}-shm").delete() }
            runCatching { File("${file.path}-journal").delete() }
        }
        tempDbFiles.clear()
    }

    private fun createTempDbName(prefix: String): Pair<String, File> {
        val dbName = "${prefix}_${System.nanoTime()}.db"
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()
        if (dbFile.exists()) dbFile.delete()
        tempDbFiles.add(dbFile)
        return dbName to dbFile
    }

    private fun openInMemoryDb(): AppDatabase =
        Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
            .also { openDbs.add(it) }

    // -------------------------------------------------------------------------
    // 1. AUTHENTIC v7 -> v8 MIGRATION, DATA PRESERVATION & 8.JSON PARITY
    // -------------------------------------------------------------------------

    @Test
    fun mp_01_authenticMigrationV7ToV8PreservesAllExistingRecordsAndMatchesExportedV8Schema() = runBlocking {
        assertEquals(13, AppDatabaseContract.CURRENT_VERSION)
        val (dbName, dbFile) = createTempDbName("test_migration_v7_v8")

        val v7SchemaFile = File("schemas/com.example.data.db.AppDatabase/7.json").takeIf { it.exists() }
            ?: File("app/schemas/com.example.data.db.AppDatabase/7.json")
        assertTrue("Authentic v7 schema must exist at ${v7SchemaFile.path}", v7SchemaFile.exists())

        val v8SchemaFile = File("schemas/com.example.data.db.AppDatabase/8.json").takeIf { it.exists() }
            ?: File("app/schemas/com.example.data.db.AppDatabase/8.json")
        assertTrue("Authentic v8 schema must exist at ${v8SchemaFile.path}", v8SchemaFile.exists())

        val sqliteV7 = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        sqliteV7.version = 7
        val v7Entities = JSONObject(v7SchemaFile.readText())
            .getJSONObject("database")
            .getJSONArray("entities")
        assertEquals(19, v7Entities.length())

        for (i in 0 until v7Entities.length()) {
            val entity = v7Entities.getJSONObject(i)
            val tableName = entity.getString("tableName")
            val createSql = entity.getString("createSql").replace("\${TABLE_NAME}", tableName)
            sqliteV7.execSQL(createSql)
            val indices = entity.optJSONArray("indices")
            if (indices != null) {
                for (j in 0 until indices.length()) {
                    val idxSql = indices.getJSONObject(j)
                        .getString("createSql")
                        .replace("\${TABLE_NAME}", tableName)
                    sqliteV7.execSQL(idxSql)
                }
            }
        }

        // Seed representative user records across Map, Notes, Habits, and Expense
        val nowMs = 1_765_000_000_000L
        sqliteV7.execSQL("INSERT INTO `user_places` VALUES ('p_v7', 'Harbor Overlook', 39.92, 32.85, 'Scenic bench', 'Bay Rd 4', 'placemark', 'harbor', 1, NULL, $nowMs, $nowMs)")
        sqliteV7.execSQL("INSERT INTO `saved_routes` VALUES ('r_v7', 'Coast Path', 'Morning loop', '[[39.92,32.85],[39.93,32.86]]', 2, 1450.0, $nowMs, $nowMs)")
        sqliteV7.execSQL("INSERT INTO `route_waypoints` VALUES ('wp_v7', 'r_v7', 'p_v7', 0, 'Start Gate', 39.92, 32.85, 'Meet here', $nowMs)")
        sqliteV7.execSQL("INSERT INTO `saved_areas` VALUES ('sa_v7', 'Old Quarter', 39.92, 32.85, 'Center', 'Town', 'Region', 'Country', 'Old Quarter', 'area', 'Historic', '[]', 0, NULL, NULL, NULL, NULL, 'OSM', 'LOCAL_ONLY', 'Saved area', 'history', $nowMs, $nowMs, $nowMs)")
        sqliteV7.execSQL("INSERT INTO `notes` VALUES ('n_v7', 'Study Notes', 'Chapter 1', 'CHECKLIST', 'yellow', 0, 0, NULL, $nowMs, $nowMs)")
        sqliteV7.execSQL("INSERT INTO `note_checklist_items` VALUES ('nci_v7', 'n_v7', 'Review diagrams', 1, 0, $nowMs, $nowMs)")
        sqliteV7.execSQL("INSERT INTO `habits` VALUES ('h_v7', 'Read', '📖', '', 'HABIT', 'YES_NO', 'ACTIVE', 0, NULL, 0, 'DAILY', NULL, 0, '', NULL, NULL, '', NULL, '', NULL, NULL, NULL, NULL, $nowMs, $nowMs)")
        sqliteV7.execSQL("INSERT INTO `habit_config_revisions` VALUES ('rev_v7', 'h_v7', NULL, '2026-12-10', $nowMs, 'ACTIVE', 'DAILY', NULL, 0, '', NULL, NULL, '')")
        val recKey = HabitRecordEntity.buildRecordKey("h_v7", null, "2026-12-10")
        sqliteV7.execSQL("INSERT INTO `habit_records` VALUES ('rec_v7', '$recKey', 'h_v7', NULL, '2026-12-10', 'YES_NO', 1, NULL, NULL, NULL, '', 'Finished chapter', $nowMs, $nowMs)")
        sqliteV7.execSQL("INSERT INTO `expense_outings` VALUES ('out_v7', 'Weekly Market', '2026-12-10', 'Fresh Mart', 'p_v7', 'INR', 2, 45000, 0, NULL, 0, NULL, $nowMs, $nowMs)")
        sqliteV7.execSQL("INSERT INTO `expense_items` VALUES ('item_v7', 'out_v7', 'Apples', 45000, 'QUANTITY', 6, NULL, '6 pcs', 'Groceries', 'Fruits', '', 0, 0, NULL, 0, NULL, 0, $nowMs, $nowMs)")
        sqliteV7.close()

        // Open with Room + full explicit migration chain (destructive fallback disabled)
        val migrated = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .addMigrations(
                AppDatabase.MIGRATION_1_2,
                AppDatabase.MIGRATION_2_3,
                AppDatabase.MIGRATION_3_4,
                AppDatabase.MIGRATION_4_5,
                AppDatabase.MIGRATION_5_6,
                AppDatabase.MIGRATION_6_7,
                AppDatabase.MIGRATION_7_8,
                AppDatabase.MIGRATION_8_9,
                AppDatabase.MIGRATION_9_10,
                AppDatabase.MIGRATION_10_11,
                AppDatabase.MIGRATION_11_12,
                AppDatabase.MIGRATION_12_13
            )
            .fallbackToDestructiveMigration(false)
            .allowMainThreadQueries()
            .build()
            .also { openDbs.add(it) }

        // 1. All 19 existing tables + 4 new Memory Palace tables exist
        val tables = mutableSetOf<String>()
        migrated.openHelper.writableDatabase.query("SELECT name FROM sqlite_master WHERE type='table'").use { cursor ->
            while (cursor.moveToNext()) tables.add(cursor.getString(0))
        }
        assertTrue(tables.containsAll(listOf("mp_areas", "mp_buildings", "mp_floors", "mp_rooms")))

        // 2. All pre-existing Map, Notes, Habits, and Expense records survived migration intact
        assertEquals("Harbor Overlook", migrated.userPlaceDao().getPlaceById("p_v7")?.name)
        assertEquals("Start Gate", migrated.savedRouteDao().getRouteWithWaypoints("r_v7")?.waypoints?.single()?.name)
        assertEquals("Old Quarter", migrated.savedAreaDao().getSavedAreaById("sa_v7")?.name)
        val preservedNote = migrated.notesDao().getNoteWithItemsById("n_v7")
        assertEquals("Study Notes", preservedNote?.note?.title)
        assertEquals("Review diagrams", preservedNote?.sortedItems()?.single()?.text)
        val preservedHabitRec = migrated.habitsDao().getRecordsForHabit("h_v7").single()
        assertEquals(true, preservedHabitRec.isCompleted)
        assertEquals("Finished chapter", preservedHabitRec.note)
        val preservedOuting = migrated.expenseDao().getOutingWithItemsById("out_v7")
        assertEquals("Weekly Market", preservedOuting?.outing?.name)
        assertEquals("Apples", preservedOuting?.activeSortedItems()?.single()?.itemName)

        // 3. Exported 8.json matches expected 23 entities and Memory Palace FK/index metadata
        val v8Db = JSONObject(v8SchemaFile.readText()).getJSONObject("database")
        assertEquals(8, v8Db.getInt("version"))
        val v8Entities = v8Db.getJSONArray("entities")
        assertEquals(23, v8Entities.length())

        val mpEntitiesByTable = mutableMapOf<String, JSONObject>()
        for (i in 0 until v8Entities.length()) {
            val entity = v8Entities.getJSONObject(i)
            val table = entity.getString("tableName")
            if (table.startsWith("mp_")) {
                mpEntitiesByTable[table] = entity
            }
        }
        assertEquals(setOf("mp_areas", "mp_buildings", "mp_floors", "mp_rooms"), mpEntitiesByTable.keys)

        // Verify adjacent FK ON DELETE SET NULL definitions in 8.json
        assertEquals(0, mpEntitiesByTable["mp_areas"]!!.optJSONArray("foreignKeys")?.length() ?: 0)
        val buildingFk = mpEntitiesByTable["mp_buildings"]!!.getJSONArray("foreignKeys").getJSONObject(0)
        assertEquals("mp_areas", buildingFk.getString("table"))
        assertEquals("SET NULL", buildingFk.getString("onDelete"))
        val floorFk = mpEntitiesByTable["mp_floors"]!!.getJSONArray("foreignKeys").getJSONObject(0)
        assertEquals("mp_buildings", floorFk.getString("table"))
        assertEquals("SET NULL", floorFk.getString("onDelete"))
        val roomFk = mpEntitiesByTable["mp_rooms"]!!.getJSONArray("foreignKeys").getJSONObject(0)
        assertEquals("mp_floors", roomFk.getString("table"))
        assertEquals("SET NULL", roomFk.getString("onDelete"))

        // Verify all 7 Memory Palace indexes exist in the migrated database
        val migratedIndexes = mutableSetOf<String>()
        migrated.openHelper.writableDatabase.query("SELECT name FROM sqlite_master WHERE type='index'").use { cursor ->
            while (cursor.moveToNext()) migratedIndexes.add(cursor.getString(0))
        }
        assertTrue(
            migratedIndexes.containsAll(
                listOf(
                    "index_mp_areas_isDeleted_sortOrder_modifiedAt",
                    "index_mp_buildings_areaId",
                    "index_mp_buildings_isDeleted_areaId_sortOrder",
                    "index_mp_floors_buildingId",
                    "index_mp_floors_isDeleted_buildingId_levelIndex",
                    "index_mp_rooms_floorId",
                    "index_mp_rooms_isDeleted_floorId_sortOrder"
                )
            )
        )

        // 4. Verify new Memory Palace DAO operates cleanly on migrated database
        val repo = MemoryPalaceRepository(migrated.memoryPalaceDao(), clock = { nowMs })
        val room = repo.createRoom(MemoryPalaceRoomDraft(name = "Post-Migration Study")).getOrThrow()
        assertEquals("Post-Migration Study", repo.getActiveRoomById(room.id)?.name)
    }

    // -------------------------------------------------------------------------
    // 2. CRUD, STABLE IDS, FULL & PARTIAL HIERARCHIES, STANDALONE DISCOVERY
    // -------------------------------------------------------------------------

    @Test
    fun mp_02_crudPreservesStableIdsAcrossRenamesMovesAndReopen() = runBlocking {
        val (dbName, _) = createTempDbName("test_mp_crud_reopen")
        var nowMs = 1_000L
        var idSeq = 0

        val db1 = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .addMigrations(
                AppDatabase.MIGRATION_1_2,
                AppDatabase.MIGRATION_2_3,
                AppDatabase.MIGRATION_3_4,
                AppDatabase.MIGRATION_4_5,
                AppDatabase.MIGRATION_5_6,
                AppDatabase.MIGRATION_6_7,
                AppDatabase.MIGRATION_7_8,
                AppDatabase.MIGRATION_8_9,
                AppDatabase.MIGRATION_9_10,
                AppDatabase.MIGRATION_10_11,
                AppDatabase.MIGRATION_11_12,
                AppDatabase.MIGRATION_12_13
            )
            .allowMainThreadQueries()
            .build()
        val repo1 = MemoryPalaceRepository(
            dao = db1.memoryPalaceDao(),
            clock = { nowMs },
            idGenerator = { "mp_id_${++idSeq}" }
        )

        val area = repo1.createArea(MemoryPalaceAreaDraft(name = "Campus", localXInches = 0.0, localYInches = 0.0)).getOrThrow()
        val building = repo1.createBuilding(
            MemoryPalaceBuildingDraft(name = "North Wing", areaId = area.id, localXInches = 120.0, localYInches = 48.0, rotationDegrees = 90.0)
        ).getOrThrow()
        val floor = repo1.createFloor(
            MemoryPalaceFloorDraft(name = "Ground Floor", buildingId = building.id, levelIndex = 0, elevationInches = 0.0)
        ).getOrThrow()
        val room = repo1.createRoom(
            MemoryPalaceRoomDraft(name = "Reading Room", floorId = floor.id, localXInches = 24.0, localYInches = 36.0, localZInches = 0.0, rotationDegrees = 180.0)
        ).getOrThrow()

        // Rename and move each entity — IDs and child relationships must stay 100% intact
        nowMs = 2_000L
        val renamedArea = repo1.updateArea(area.id, name = "Main Campus", localXInches = 12.0, localYInches = 24.0, updatePlacement = true).getOrThrow()
        val renamedBuilding = repo1.updateBuilding(building.id, name = "Library Hall", rotationDegrees = 45.0).getOrThrow()
        val renamedFloor = repo1.updateFloor(floor.id, name = "Level 1", levelIndex = 1, elevationInches = 120.0, updateElevation = true).getOrThrow()
        val renamedRoom = repo1.updateRoom(room.id, name = "Archive Vault", localXInches = 60.0, localYInches = 72.0, localZInches = 12.0, updatePlacement = true).getOrThrow()

        assertEquals(area.id, renamedArea.id)
        assertEquals(building.id, renamedBuilding.id)
        assertEquals(floor.id, renamedFloor.id)
        assertEquals(room.id, renamedRoom.id)
        assertEquals(area.id, renamedBuilding.areaId)
        assertEquals(building.id, renamedFloor.buildingId)
        assertEquals(floor.id, renamedRoom.floorId)

        // Verify @Upsert on parent does not break child FKs
        db1.memoryPalaceDao().upsertArea(
            db1.memoryPalaceDao().getAreaByIdRaw(area.id)!!.copy(name = "Main Campus Updated", modifiedAt = 3_000L)
        )
        assertEquals(area.id, db1.memoryPalaceDao().getBuildingByIdRaw(building.id)?.areaId)

        db1.close()

        // Reopen from disk and confirm full persistence
        val db2 = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .addMigrations(
                AppDatabase.MIGRATION_1_2,
                AppDatabase.MIGRATION_2_3,
                AppDatabase.MIGRATION_3_4,
                AppDatabase.MIGRATION_4_5,
                AppDatabase.MIGRATION_5_6,
                AppDatabase.MIGRATION_6_7,
                AppDatabase.MIGRATION_7_8,
                AppDatabase.MIGRATION_8_9,
                AppDatabase.MIGRATION_9_10,
                AppDatabase.MIGRATION_10_11,
                AppDatabase.MIGRATION_11_12,
                AppDatabase.MIGRATION_12_13
            )
            .allowMainThreadQueries()
            .build()
            .also { openDbs.add(it) }
        val repo2 = MemoryPalaceRepository(db2.memoryPalaceDao(), clock = { nowMs })

        val ancestry = repo2.getActiveRoomAncestry(room.id)
        assertNotNull(ancestry)
        assertEquals(
            listOf("Main Campus Updated", "Library Hall", "Level 1", "Archive Vault"),
            ancestry!!.derivedHierarchyLabels()
        )
        assertEquals(60.0, ancestry.room.localXInches!!, 0.0001)
        assertEquals(72.0, ancestry.room.localYInches!!, 0.0001)
        assertEquals(12.0, ancestry.room.localZInches!!, 0.0001)
    }

    @Test
    fun mp_03_supportsFullPartialHierarchiesAndStandaloneRoomDiscovery() = runBlocking {
        val db = openInMemoryDb()
        val repo = MemoryPalaceRepository(db.memoryPalaceDao(), clock = { 5_000L })

        // 1. Full hierarchy: Area -> Building -> Floor -> Room
        val area = repo.createArea(MemoryPalaceAreaDraft(name = "Estate")).getOrThrow()
        val fullBuilding = repo.createBuilding(MemoryPalaceBuildingDraft(name = "Main House", areaId = area.id)).getOrThrow()
        val fullFloor = repo.createFloor(MemoryPalaceFloorDraft(name = "Second Floor", buildingId = fullBuilding.id, levelIndex = 1)).getOrThrow()
        val fullRoom = repo.createRoom(MemoryPalaceRoomDraft(name = "Study", floorId = fullFloor.id)).getOrThrow()

        // 2. Partial hierarchy: Building -> Floor -> Room (no Area)
        val noAreaBuilding = repo.createBuilding(MemoryPalaceBuildingDraft(name = "Workshop", areaId = null)).getOrThrow()
        val noAreaFloor = repo.createFloor(MemoryPalaceFloorDraft(name = "Shop Floor", buildingId = noAreaBuilding.id)).getOrThrow()
        val noAreaRoom = repo.createRoom(MemoryPalaceRoomDraft(name = "Bench Room", floorId = noAreaFloor.id)).getOrThrow()

        // 3. Partial hierarchy: Floor -> Room (no Building, no Area)
        val soloFloor = repo.createFloor(MemoryPalaceFloorDraft(name = "Attic Loft", buildingId = null, levelIndex = 2)).getOrThrow()
        val soloFloorRoom = repo.createRoom(MemoryPalaceRoomDraft(name = "Storage Bay", floorId = soloFloor.id)).getOrThrow()

        // 4. Standalone Room (no Floor, Building, or Area)
        val standaloneRoom = repo.createRoom(MemoryPalaceRoomDraft(name = "Memory Vault", floorId = null)).getOrThrow()

        val snapshot = repo.observeActiveHierarchy().first()
        assertEquals(1, snapshot.areas.size)
        assertEquals(listOf(fullRoom.id), snapshot.areas.single().buildings.single().floors.single().rooms.map { it.id })

        assertEquals(1, snapshot.standaloneBuildings.size)
        assertEquals(noAreaBuilding.id, snapshot.standaloneBuildings.single().building.id)
        assertEquals(listOf(noAreaRoom.id), snapshot.standaloneBuildings.single().floors.single().rooms.map { it.id })

        assertEquals(1, snapshot.standaloneFloors.size)
        assertEquals(soloFloor.id, snapshot.standaloneFloors.single().floor.id)
        assertEquals(listOf(soloFloorRoom.id), snapshot.standaloneFloors.single().rooms.map { it.id })

        assertEquals(1, snapshot.standaloneRooms.size)
        assertEquals(standaloneRoom.id, snapshot.standaloneRooms.single().id)
        assertTrue(standaloneRoom.isStandalone)

        // Direct standalone Room discovery query
        assertEquals(listOf(standaloneRoom.id), repo.observeStandaloneRooms().first().map { it.id })

        // Dynamic ancestry resolution across all 4 hierarchy shapes
        assertEquals(listOf("Estate", "Main House", "Second Floor", "Study"), repo.getActiveRoomAncestry(fullRoom.id)!!.derivedHierarchyLabels())
        assertEquals(listOf("Workshop", "Shop Floor", "Bench Room"), repo.getActiveRoomAncestry(noAreaRoom.id)!!.derivedHierarchyLabels())
        assertEquals(listOf("Attic Loft", "Storage Bay"), repo.getActiveRoomAncestry(soloFloorRoom.id)!!.derivedHierarchyLabels())
        assertEquals(listOf("Memory Vault"), repo.getActiveRoomAncestry(standaloneRoom.id)!!.derivedHierarchyLabels())
    }

    // -------------------------------------------------------------------------
    // 3. REPARENTING, DETACHING & VALIDATION GUARDS
    // -------------------------------------------------------------------------

    @Test
    fun mp_04_reparentingAndDetachingPreserveStableIdsAndRejectInvalidParents() = runBlocking {
        val db = openInMemoryDb()
        val repo = MemoryPalaceRepository(db.memoryPalaceDao(), clock = { 10_000L })

        val areaA = repo.createArea(MemoryPalaceAreaDraft(name = "Area A")).getOrThrow()
        val areaB = repo.createArea(MemoryPalaceAreaDraft(name = "Area B")).getOrThrow()
        val building = repo.createBuilding(MemoryPalaceBuildingDraft(name = "Tower", areaId = areaA.id)).getOrThrow()
        val floor1 = repo.createFloor(MemoryPalaceFloorDraft(name = "Floor 1", buildingId = building.id, levelIndex = 0)).getOrThrow()
        val floor2 = repo.createFloor(MemoryPalaceFloorDraft(name = "Floor 2", buildingId = building.id, levelIndex = 1)).getOrThrow()
        val room = repo.createRoom(MemoryPalaceRoomDraft(name = "Observatory", floorId = null)).getOrThrow()

        // Attach standalone Room -> Floor 1 -> move to Floor 2 -> detach back to standalone
        val attached = repo.assignRoomToFloor(room.id, floor1.id).getOrThrow()
        assertEquals(room.id, attached.id)
        assertEquals(floor1.id, attached.floorId)
        assertTrue(repo.getStandaloneRoomsOnce().isEmpty())

        val moved = repo.assignRoomToFloor(room.id, floor2.id).getOrThrow()
        assertEquals(room.id, moved.id)
        assertEquals(floor2.id, moved.floorId)
        assertEquals(listOf("Area A", "Tower", "Floor 2", "Observatory"), repo.getActiveRoomAncestry(room.id)!!.derivedHierarchyLabels())

        // Reparent Building from Area A to Area B -> Room ancestry reflects Area B automatically
        val movedBuilding = repo.assignBuildingToArea(building.id, areaB.id).getOrThrow()
        assertEquals(building.id, movedBuilding.id)
        assertEquals(listOf("Area B", "Tower", "Floor 2", "Observatory"), repo.getActiveRoomAncestry(room.id)!!.derivedHierarchyLabels())

        // Detach Room back to standalone
        val detached = repo.assignRoomToFloor(room.id, null).getOrThrow()
        assertEquals(room.id, detached.id)
        assertNull(detached.floorId)
        assertEquals(listOf(room.id), repo.getStandaloneRoomsOnce().map { it.id })

        // Reject missing or soft-deleted parent references
        assertTrue(repo.createRoom(MemoryPalaceRoomDraft(name = "Bad", floorId = "missing_floor")).isFailure)
        assertTrue(repo.assignRoomToFloor(room.id, "missing_floor").isFailure)

        repo.softDeleteFloor(floor2.id).getOrThrow()
        assertTrue(repo.createRoom(MemoryPalaceRoomDraft(name = "Under Deleted Floor", floorId = floor2.id)).isFailure)
        assertTrue(repo.assignRoomToFloor(room.id, floor2.id).isFailure)
    }

    // -------------------------------------------------------------------------
    // 4. SOFT-DELETE (PRESERVING FKS), ANCESTOR EXCLUSION & RESTORE
    // -------------------------------------------------------------------------

    @Test
    fun mp_05_softDeletePreservesFksExcludesDescendantsAndRestoreReexposesHierarchy() = runBlocking {
        val db = openInMemoryDb()
        var nowMs = 20_000L
        val repo = MemoryPalaceRepository(db.memoryPalaceDao(), clock = { nowMs })

        val area = repo.createArea(MemoryPalaceAreaDraft(name = "Citadel")).getOrThrow()
        val building = repo.createBuilding(MemoryPalaceBuildingDraft(name = "Keep", areaId = area.id)).getOrThrow()
        val floor = repo.createFloor(MemoryPalaceFloorDraft(name = "Upper Hall", buildingId = building.id, levelIndex = 1)).getOrThrow()
        val activeRoom = repo.createRoom(MemoryPalaceRoomDraft(name = "Gallery", floorId = floor.id)).getOrThrow()
        val alreadyDeletedRoom = repo.createRoom(MemoryPalaceRoomDraft(name = "Old Closet", floorId = floor.id)).getOrThrow()
        val standaloneRoom = repo.createRoom(MemoryPalaceRoomDraft(name = "Garden Shed", floorId = null)).getOrThrow()

        // Individually soft-delete one child Room before soft-deleting the Area
        nowMs = 21_000L
        assertTrue(repo.softDeleteRoom(alreadyDeletedRoom.id).getOrThrow())

        // Soft-delete the root Area
        nowMs = 22_000L
        assertTrue(repo.softDeleteArea(area.id).getOrThrow())

        // 1. Raw child foreign keys MUST be preserved intact
        assertEquals(area.id, repo.getBuildingByIdRaw(building.id)?.areaId)
        assertEquals(building.id, repo.getFloorByIdRaw(floor.id)?.buildingId)
        assertEquals(floor.id, repo.getRoomByIdRaw(activeRoom.id)?.floorId)
        assertEquals(floor.id, repo.getRoomByIdRaw(alreadyDeletedRoom.id)?.floorId)
        assertFalse(repo.getBuildingByIdRaw(building.id)!!.isDeleted)
        assertFalse(repo.getFloorByIdRaw(floor.id)!!.isDeleted)
        assertFalse(repo.getRoomByIdRaw(activeRoom.id)!!.isDeleted)

        // 2. ALL active hierarchy queries MUST exclude soft-deleted Area AND all its descendants
        assertTrue(repo.observeActiveAreas().first().isEmpty())
        assertTrue(repo.observeActiveBuildings().first().isEmpty())
        assertTrue(repo.observeActiveBuildingsInArea(area.id).first().isEmpty())
        assertTrue(repo.observeActiveFloors().first().isEmpty())
        assertTrue(repo.observeActiveFloorsInBuilding(building.id).first().isEmpty())
        assertTrue(repo.observeActiveRoomsInFloor(floor.id).first().isEmpty())
        assertNull(repo.getActiveAreaById(area.id))
        assertNull(repo.getActiveBuildingById(building.id))
        assertNull(repo.getActiveFloorById(floor.id))
        assertNull(repo.getActiveRoomById(activeRoom.id))
        assertNull(repo.getActiveRoomAncestry(activeRoom.id))

        // Descendant room must NOT leak into standalone rooms; unrelated standalone room stays visible
        assertEquals(listOf(standaloneRoom.id), repo.observeActiveRooms().first().map { it.id })
        assertEquals(listOf(standaloneRoom.id), repo.observeStandaloneRooms().first().map { it.id })

        // 3. Restoring the Area immediately restores visibility of Building, Floor, and activeRoom
        //    without reconstructing any relationships, while alreadyDeletedRoom stays deleted
        nowMs = 23_000L
        assertTrue(repo.restoreArea(area.id).getOrThrow())

        assertEquals(listOf(area.id), repo.observeActiveAreas().first().map { it.id })
        assertEquals(listOf(building.id), repo.observeActiveBuildingsInArea(area.id).first().map { it.id })
        assertEquals(listOf(floor.id), repo.observeActiveFloorsInBuilding(building.id).first().map { it.id })
        assertEquals(listOf(activeRoom.id), repo.observeActiveRoomsInFloor(floor.id).first().map { it.id })
        assertEquals(setOf(activeRoom.id, standaloneRoom.id), repo.observeActiveRooms().first().map { it.id }.toSet())
        assertNull(repo.getActiveRoomById(alreadyDeletedRoom.id))

        val restoredAncestry = repo.getActiveRoomAncestry(activeRoom.id)
        assertNotNull(restoredAncestry)
        assertEquals(listOf("Citadel", "Keep", "Upper Hall", "Gallery"), restoredAncestry!!.derivedHierarchyLabels())

        // 4. Also verify Building-level and Floor-level soft-delete & restore
        assertTrue(repo.softDeleteBuilding(building.id).getOrThrow())
        assertNull(repo.getActiveFloorById(floor.id))
        assertNull(repo.getActiveRoomById(activeRoom.id))
        assertEquals(building.id, repo.getFloorByIdRaw(floor.id)?.buildingId)
        assertTrue(repo.restoreBuilding(building.id).getOrThrow())
        assertNotNull(repo.getActiveRoomById(activeRoom.id))

        assertTrue(repo.softDeleteFloor(floor.id).getOrThrow())
        assertNull(repo.getActiveRoomById(activeRoom.id))
        assertEquals(floor.id, repo.getRoomByIdRaw(activeRoom.id)?.floorId)
        assertTrue(repo.restoreFloor(floor.id).getOrThrow())
        assertNotNull(repo.getActiveRoomById(activeRoom.id))
    }

    // -------------------------------------------------------------------------
    // 5. PERMANENT DELETION (ON DELETE SET NULL) & STANDALONE DISCOVERY
    // -------------------------------------------------------------------------

    @Test
    fun mp_06_permanentDeletionTriggersSetNullAndPromotesSurvivingChildrenToStandalone() = runBlocking {
        val db = openInMemoryDb()
        val repo = MemoryPalaceRepository(db.memoryPalaceDao(), clock = { 30_000L })

        val area = repo.createArea(MemoryPalaceAreaDraft(name = "Compound")).getOrThrow()
        val building = repo.createBuilding(MemoryPalaceBuildingDraft(name = "Annex", areaId = area.id)).getOrThrow()
        val floor = repo.createFloor(MemoryPalaceFloorDraft(name = "First Floor", buildingId = building.id)).getOrThrow()
        val room = repo.createRoom(MemoryPalaceRoomDraft(name = "Studio", floorId = floor.id, localXInches = 36.0, localYInches = 48.0)).getOrThrow()

        // 1. Permanently delete Area -> Building becomes standalone; Floor & Room stay intact beneath Building
        assertTrue(repo.permanentlyDeleteArea(area.id).getOrThrow())
        assertNull(repo.getAreaByIdRaw(area.id))
        val detachedBuilding = repo.getActiveBuildingById(building.id)
        assertNotNull(detachedBuilding)
        assertNull(detachedBuilding!!.areaId)
        assertEquals(listOf(building.id), repo.observeStandaloneBuildings().first().map { it.id })
        assertEquals(listOf("Annex", "First Floor", "Studio"), repo.getActiveRoomAncestry(room.id)!!.derivedHierarchyLabels())

        // 2. Permanently delete Building -> Floor becomes standalone; Room stays intact beneath Floor
        assertTrue(repo.permanentlyDeleteBuilding(building.id).getOrThrow())
        assertNull(repo.getBuildingByIdRaw(building.id))
        val detachedFloor = repo.getActiveFloorById(floor.id)
        assertNotNull(detachedFloor)
        assertNull(detachedFloor!!.buildingId)
        assertEquals(listOf(floor.id), repo.observeStandaloneFloors().first().map { it.id })
        assertEquals(listOf("First Floor", "Studio"), repo.getActiveRoomAncestry(room.id)!!.derivedHierarchyLabels())

        // 3. Soft-delete Floor first (Room hidden, FK kept), then permanently delete Floor
        //    -> ON DELETE SET NULL promotes surviving Room into an active standalone Room!
        assertTrue(repo.softDeleteFloor(floor.id).getOrThrow())
        assertNull(repo.getActiveRoomById(room.id))
        assertTrue(repo.observeStandaloneRooms().first().isEmpty())

        assertTrue(repo.permanentlyDeleteFloor(floor.id).getOrThrow())
        assertNull(repo.getFloorByIdRaw(floor.id))
        val promotedRoom = repo.getActiveRoomById(room.id)
        assertNotNull(promotedRoom)
        assertEquals(room.id, promotedRoom!!.id)
        assertNull(promotedRoom.floorId)
        assertTrue(promotedRoom.isStandalone)
        assertEquals(36.0, promotedRoom.localXInches!!, 0.0001)
        assertEquals(48.0, promotedRoom.localYInches!!, 0.0001)
        assertEquals(listOf(room.id), repo.observeStandaloneRooms().first().map { it.id })

        // 4. Permanently delete Room -> removed completely
        assertTrue(repo.permanentlyDeleteRoom(room.id).getOrThrow())
        assertNull(repo.getRoomByIdRaw(room.id))
        assertTrue(repo.observeStandaloneRooms().first().isEmpty())
    }

    // -------------------------------------------------------------------------
    // 6. LOCAL INCH COORDINATES, GPS ISOLATION, FINITE VALIDATION & NO 3D INIT
    // -------------------------------------------------------------------------

    @Test
    fun mp_07_localInchCoordinatesSeparateFromGpsFiniteValidationAndZero3dDependencies() = runBlocking {
        val db = openInMemoryDb()
        val repo = MemoryPalaceRepository(db.memoryPalaceDao(), clock = { 40_000L })

        // Canonical unit check
        assertEquals("INCHES", MemoryPalaceUnits.CANONICAL_UNIT)
        assertEquals(12.0, MemoryPalaceUnits.BLUEPRINT_GRID_CELL_INCHES, 0.0001)

        // Nullable placement distinguishes unplaced vs placed at origin (0.0, 0.0)
        val unplacedRoom = repo.createRoom(MemoryPalaceRoomDraft(name = "Unplaced")).getOrThrow()
        assertFalse(unplacedRoom.isPlaced)
        assertNull(unplacedRoom.localXInches)
        assertNull(unplacedRoom.localYInches)
        assertNull(unplacedRoom.localZInches)

        val originRoom = repo.createRoom(
            MemoryPalaceRoomDraft(name = "Origin", localXInches = 0.0, localYInches = 0.0, localZInches = 0.0)
        ).getOrThrow()
        assertTrue(originRoom.isPlaced)
        assertEquals(0.0, originRoom.localXInches!!, 0.0001)
        assertEquals(0.0, originRoom.localYInches!!, 0.0001)

        // Approximate negative/gapped local coordinates in inches are valid
        val gappedRoom = repo.createRoom(
            MemoryPalaceRoomDraft(name = "Far Wing", localXInches = -144.0, localYInches = 300.5, localZInches = 108.0, rotationDegrees = -45.0)
        ).getOrThrow()
        assertEquals(-144.0, gappedRoom.localXInches!!, 0.0001)
        assertEquals(300.5, gappedRoom.localYInches!!, 0.0001)
        assertEquals(108.0, gappedRoom.localZInches!!, 0.0001)

        // Reject NaN, Infinite, and half-specified 2D placement
        assertTrue(repo.createArea(MemoryPalaceAreaDraft(name = "NaN", localXInches = Double.NaN, localYInches = 0.0)).isFailure)
        assertTrue(repo.createArea(MemoryPalaceAreaDraft(name = "Inf", localXInches = 0.0, localYInches = Double.POSITIVE_INFINITY)).isFailure)
        assertTrue(repo.createArea(MemoryPalaceAreaDraft(name = "Half", localXInches = 12.0, localYInches = null)).isFailure)
        assertTrue(repo.createBuilding(MemoryPalaceBuildingDraft(name = "BadRot", rotationDegrees = Double.NEGATIVE_INFINITY)).isFailure)
        assertTrue(repo.createFloor(MemoryPalaceFloorDraft(name = "BadElev", elevationInches = Double.NaN)).isFailure)
        assertTrue(repo.createRoom(MemoryPalaceRoomDraft(name = "BadZ", localZInches = Double.POSITIVE_INFINITY)).isFailure)
        assertTrue(repo.createRoom(MemoryPalaceRoomDraft(name = "BadRot", rotationDegrees = Double.NaN)).isFailure)

        // Verify zero GPS latitude/longitude fields and zero direct Room->Building/Area FK columns
        val entityClasses = listOf(
            MemoryPalaceAreaEntity::class.java,
            MemoryPalaceBuildingEntity::class.java,
            MemoryPalaceFloorEntity::class.java,
            MemoryPalaceRoomEntity::class.java
        )
        val domainClasses = listOf(
            MemoryPalaceArea::class.java,
            MemoryPalaceBuilding::class.java,
            MemoryPalaceFloor::class.java,
            MemoryPalaceRoom::class.java
        )
        for (clazz in entityClasses + domainClasses) {
            val fieldNames = clazz.declaredFields.map { it.name.lowercase() }
            assertFalse("${clazz.simpleName} must not contain latitude", fieldNames.any { it.contains("lat") })
            assertFalse("${clazz.simpleName} must not contain longitude", fieldNames.any { it.contains("lng") || it.contains("lon") })
            assertFalse("${clazz.simpleName} must not reference 3D renderer", fieldNames.any { it.contains("filament") || it.contains("renderer") || it.contains("opengl") })
        }

        val roomFields = MemoryPalaceRoomEntity::class.java.declaredFields.map { it.name }.toSet()
        assertTrue(roomFields.contains("floorId"))
        assertFalse("Room must not have direct buildingId FK", roomFields.contains("buildingId"))
        assertFalse("Room must not have direct areaId FK", roomFields.contains("areaId"))

        val floorFields = MemoryPalaceFloorEntity::class.java.declaredFields.map { it.name }.toSet()
        assertTrue(floorFields.contains("buildingId"))
        assertFalse("Floor must not have direct areaId FK", floorFields.contains("areaId"))
    }
}
