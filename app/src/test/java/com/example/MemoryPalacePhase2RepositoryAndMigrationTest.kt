package com.example

import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.AppDatabase
import com.example.data.db.AppDatabaseContract
import com.example.data.db.HabitRecordEntity
import com.example.data.db.MemoryPalaceBlueprintEntity
import com.example.data.db.MemoryPalaceFurnitureCellEntity
import com.example.data.db.MemoryPalaceFurnitureEntity
import com.example.data.db.MemoryPalaceOpeningEntity
import com.example.data.db.MemoryPalaceWallEntity
import com.example.data.memorypalace.BlueprintDoorOpening
import com.example.data.memorypalace.BlueprintFurnitureItem
import com.example.data.memorypalace.BlueprintGridPoint
import com.example.data.memorypalace.BlueprintOpeningType
import com.example.data.memorypalace.BlueprintRoomDimensions
import com.example.data.memorypalace.BlueprintValidationErrorCode
import com.example.data.memorypalace.BlueprintValidationException
import com.example.data.memorypalace.BlueprintWall
import com.example.data.memorypalace.BlueprintWindowOpening
import com.example.data.memorypalace.MemoryPalaceBlueprintRepository
import com.example.data.memorypalace.MemoryPalaceRepository
import com.example.data.memorypalace.MemoryPalaceRoomDraft
import com.example.data.memorypalace.RoomBlueprint
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class MemoryPalacePhase2RepositoryAndMigrationTest {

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
    // 1. AUTHENTIC v8 -> v9 MIGRATION, DATA PRESERVATION & 9.JSON PARITY
    // -------------------------------------------------------------------------

    @Test
    fun repo_01_authenticMigrationV8ToV9PreservesAllExistingRecordsAndMatchesExportedV9Schema() = runBlocking {
        assertEquals(13, AppDatabaseContract.CURRENT_VERSION)
        val (dbName, dbFile) = createTempDbName("test_migration_v8_v9")

        val v8SchemaFile = File("schemas/com.example.data.db.AppDatabase/8.json").takeIf { it.exists() }
            ?: File("app/schemas/com.example.data.db.AppDatabase/8.json")
        assertTrue("Authentic v8 schema must exist at ${v8SchemaFile.path}", v8SchemaFile.exists())

        val v9SchemaFile = File("schemas/com.example.data.db.AppDatabase/9.json").takeIf { it.exists() }
            ?: File("app/schemas/com.example.data.db.AppDatabase/9.json")
        assertTrue("Authentic v9 schema must exist at ${v9SchemaFile.path}", v9SchemaFile.exists())

        // Create authentic v8 SQLite database directly from exported 8.json
        val sqliteV8 = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        sqliteV8.version = 8
        val v8Entities = JSONObject(v8SchemaFile.readText())
            .getJSONObject("database")
            .getJSONArray("entities")
        assertEquals(23, v8Entities.length())

        for (i in 0 until v8Entities.length()) {
            val entity = v8Entities.getJSONObject(i)
            val tableName = entity.getString("tableName")
            val createSql = entity.getString("createSql").replace("\${TABLE_NAME}", tableName)
            sqliteV8.execSQL(createSql)
            val indices = entity.optJSONArray("indices")
            if (indices != null) {
                for (j in 0 until indices.length()) {
                    val idxSql = indices.getJSONObject(j)
                        .getString("createSql")
                        .replace("\${TABLE_NAME}", tableName)
                    sqliteV8.execSQL(idxSql)
                }
            }
        }

        // Seed representative user records across Map, Notes, Habits, Expense, and Phase 1 Memory Palace
        val nowMs = 1_765_500_000_000L
        sqliteV8.execSQL("INSERT INTO `user_places` VALUES ('p_v8', 'North Pier', 39.92, 32.85, 'Quiet dock', 'Pier 2', 'placemark', 'pier', 1, NULL, $nowMs, $nowMs)")
        sqliteV8.execSQL("INSERT INTO `saved_routes` VALUES ('r_v8', 'Harbor Loop', 'Evening walk', '[[39.92,32.85],[39.93,32.86]]', 2, 1200.0, $nowMs, $nowMs)")
        sqliteV8.execSQL("INSERT INTO `route_waypoints` VALUES ('wp_v8', 'r_v8', 'p_v8', 0, 'Dock Start', 39.92, 32.85, 'Bench', $nowMs)")
        sqliteV8.execSQL("INSERT INTO `saved_areas` VALUES ('sa_v8', 'Marina', 39.92, 32.85, 'Bay', 'City', 'Region', 'Country', 'Marina', 'area', 'Coastal', '[]', 0, NULL, NULL, NULL, NULL, 'OSM', 'LOCAL_ONLY', 'Saved', 'bay', $nowMs, $nowMs, $nowMs)")
        sqliteV8.execSQL("INSERT INTO `notes` VALUES ('n_v8', 'Blueprint Ideas', 'Keep walls simple', 'TEXT', 'yellow', 0, 0, NULL, $nowMs, $nowMs)")
        sqliteV8.execSQL("INSERT INTO `habits` VALUES ('h_v8', 'Practice', '🎯', '', 'HABIT', 'YES_NO', 'ACTIVE', 0, NULL, 0, 'DAILY', NULL, 0, '', NULL, NULL, '', NULL, '', NULL, NULL, NULL, NULL, $nowMs, $nowMs)")
        sqliteV8.execSQL("INSERT INTO `habit_config_revisions` VALUES ('rev_v8', 'h_v8', NULL, '2026-12-11', $nowMs, 'ACTIVE', 'DAILY', NULL, 0, '', NULL, NULL, '')")
        val recKey = HabitRecordEntity.buildRecordKey("h_v8", null, "2026-12-11")
        sqliteV8.execSQL("INSERT INTO `habit_records` VALUES ('rec_v8', '$recKey', 'h_v8', NULL, '2026-12-11', 'YES_NO', 1, NULL, NULL, NULL, '', 'Great session', $nowMs, $nowMs)")
        sqliteV8.execSQL("INSERT INTO `expense_outings` VALUES ('out_v8', 'Stationery Run', '2026-12-11', 'Paper Shop', 'p_v8', 'INR', 2, 18000, 0, NULL, 0, NULL, $nowMs, $nowMs)")
        sqliteV8.execSQL("INSERT INTO `expense_items` VALUES ('item_v8', 'out_v8', 'Graph Pad', 18000, 'QUANTITY', 2, NULL, '2 pcs', 'Office', 'Paper', '', 0, 0, NULL, 0, NULL, 0, $nowMs, $nowMs)")
        sqliteV8.execSQL("INSERT INTO `mp_areas` VALUES ('area_v8', 'Campus', 0.0, 0.0, 0, 0, NULL, $nowMs, $nowMs)")
        sqliteV8.execSQL("INSERT INTO `mp_buildings` VALUES ('bldg_v8', 'area_v8', 'Library', 120.0, 0.0, 0.0, 0, 0, NULL, $nowMs, $nowMs)")
        sqliteV8.execSQL("INSERT INTO `mp_floors` VALUES ('floor_v8', 'bldg_v8', 'Ground', 0, 0.0, 0.0, 0.0, 0, 0, NULL, $nowMs, $nowMs)")
        sqliteV8.execSQL("INSERT INTO `mp_rooms` VALUES ('room_v8', 'floor_v8', 'Reading Room', 24.0, 36.0, 0.0, 0.0, 0, 0, NULL, $nowMs, $nowMs)")
        sqliteV8.execSQL("INSERT INTO `mp_rooms` VALUES ('solo_room_v8', NULL, 'Standalone Vault', NULL, NULL, NULL, 0.0, 1, 0, NULL, $nowMs, $nowMs)")
        sqliteV8.close()

        // Migrate v8 -> v9 with explicit non-destructive migration chain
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

        // Verify all 3 new blueprint tables & 5 new indexes exist
        val tables = mutableSetOf<String>()
        migrated.openHelper.writableDatabase.query("SELECT name FROM sqlite_master WHERE type='table'").use { c ->
            while (c.moveToNext()) tables.add(c.getString(0))
        }
        assertTrue(tables.containsAll(listOf("mp_room_blueprints", "mp_room_walls", "mp_wall_openings")))

        val indexes = mutableSetOf<String>()
        migrated.openHelper.writableDatabase.query("SELECT name FROM sqlite_master WHERE type='index'").use { c ->
            while (c.moveToNext()) indexes.add(c.getString(0))
        }
        assertTrue(
            indexes.containsAll(
                listOf(
                    "index_mp_room_blueprints_modifiedAt",
                    "index_mp_room_walls_roomId",
                    "index_mp_room_walls_roomId_sortOrder",
                    "index_mp_wall_openings_wallId",
                    "index_mp_wall_openings_wallId_offsetInches"
                )
            )
        )

        // Verify all existing Map, Notes, Habits, Expense, and Phase 1 Memory Palace records survived intact
        assertEquals("North Pier", migrated.userPlaceDao().getPlaceById("p_v8")?.name)
        assertEquals("Dock Start", migrated.savedRouteDao().getRouteWithWaypoints("r_v8")?.waypoints?.single()?.name)
        assertEquals("Marina", migrated.savedAreaDao().getSavedAreaById("sa_v8")?.name)
        assertEquals("Blueprint Ideas", migrated.notesDao().getNoteWithItemsById("n_v8")?.note?.title)
        assertEquals("Great session", migrated.habitsDao().getRecordsForHabit("h_v8").single().note)
        assertEquals("Graph Pad", migrated.expenseDao().getOutingWithItemsById("out_v8")?.activeSortedItems()?.single()?.itemName)
        val mpRepo = MemoryPalaceRepository(migrated.memoryPalaceDao(), clock = { nowMs })
        assertEquals(
            listOf("Campus", "Library", "Ground", "Reading Room"),
            mpRepo.getActiveRoomAncestry("room_v8")!!.derivedHierarchyLabels()
        )
        assertEquals("Standalone Vault", mpRepo.getActiveRoomById("solo_room_v8")?.name)

        // Verify 9.json metadata: 26 entities and ON DELETE RESTRICT on mp_wall_openings
        val v9Db = JSONObject(v9SchemaFile.readText()).getJSONObject("database")
        assertEquals(9, v9Db.getInt("version"))
        val v9Entities = v9Db.getJSONArray("entities")
        assertEquals(26, v9Entities.length())

        val bpEntitiesByTable = mutableMapOf<String, JSONObject>()
        for (i in 0 until v9Entities.length()) {
            val e = v9Entities.getJSONObject(i)
            val name = e.getString("tableName")
            if (name in setOf("mp_room_blueprints", "mp_room_walls", "mp_wall_openings")) {
                bpEntitiesByTable[name] = e
            }
        }
        assertEquals(3, bpEntitiesByTable.size)
        val openingFk = bpEntitiesByTable["mp_wall_openings"]!!.getJSONArray("foreignKeys").getJSONObject(0)
        assertEquals("mp_room_walls", openingFk.getString("table"))
        assertEquals("RESTRICT", openingFk.getString("onDelete"))

        // Verify Phase 2 repository works seamlessly on pre-existing Phase 1 Room after migration
        val bpRepo = MemoryPalaceBlueprintRepository(
            memoryPalaceDao = migrated.memoryPalaceDao(),
            blueprintDao = migrated.memoryPalaceBlueprintDao(),
            clock = { nowMs }
        )
        val initialized = bpRepo.ensureBlueprintForRoom("room_v8").getOrThrow()
        assertEquals("Reading Room", initialized.roomName)
        assertEquals(BlueprintRoomDimensions(12, 10), initialized.dimensions)
        val wall = bpRepo.addWall("room_v8", BlueprintGridPoint(0, 0), BlueprintGridPoint(8, 0)).getOrThrow()
        val door = bpRepo.addOpening(wall.id, BlueprintOpeningType.DOOR, offsetInches = 24, widthInches = 36).getOrThrow()
        assertEquals(BlueprintOpeningType.DOOR, door.type)
    }

    // -------------------------------------------------------------------------
    // 2. CREATE/LIST/LOAD BLUEPRINT & DIMENSION REDUCTION PROTECTION
    // -------------------------------------------------------------------------

    @Test
    fun repo_02_createListLoadRoomBlueprintsAndUpdateDimensionsWithReductionGuard() = runBlocking {
        val db = openInMemoryDb()
        var now = 10_000L
        val bpRepo = MemoryPalaceBlueprintRepository(
            memoryPalaceDao = db.memoryPalaceDao(),
            blueprintDao = db.memoryPalaceBlueprintDao(),
            clock = { now }
        )

        val study = bpRepo.createRoomWithBlueprint("Study", widthGridUnits = 14, heightGridUnits = 10).getOrThrow()
        now = 11_000L
        val wall = bpRepo.addWall(study.roomId, BlueprintGridPoint(0, 0), BlueprintGridPoint(12, 0)).getOrThrow()
        bpRepo.addOpening(wall.id, BlueprintOpeningType.WINDOW, offsetInches = 36, widthInches = 48).getOrThrow()

        val summaries = bpRepo.observeRoomBlueprintSummaries().first()
        assertEquals(1, summaries.size)
        assertEquals("Study", summaries.single().roomName)
        assertEquals(BlueprintRoomDimensions(14, 10), summaries.single().dimensions)
        assertEquals(1, summaries.single().wallCount)
        assertEquals(1, summaries.single().openingCount)

        // Attempt shrinking width to 10 -> blocked because wall extends to x=12!
        val shrinkResult = bpRepo.updateDimensions(study.roomId, widthGridUnits = 10, heightGridUnits = 10)
        assertTrue(shrinkResult.isFailure)
        val ex = shrinkResult.exceptionOrNull() as BlueprintValidationException
        assertEquals(BlueprintValidationErrorCode.DIMENSION_REDUCTION_BLOCKED, ex.code)

        // Verify original dimensions, wall, and opening are untouched
        val afterBlocked = bpRepo.loadBlueprint(study.roomId).getOrThrow()
        assertEquals(BlueprintRoomDimensions(14, 10), afterBlocked.dimensions)
        assertEquals(1, afterBlocked.walls.size)
        assertEquals(1, afterBlocked.openings.size)

        // Valid resize to 12x8 succeeds
        now = 12_000L
        val resized = bpRepo.updateDimensions(study.roomId, widthGridUnits = 12, heightGridUnits = 8).getOrThrow()
        assertEquals(BlueprintRoomDimensions(12, 8), resized.dimensions)
    }

    // -------------------------------------------------------------------------
    // 3. WALL CRUD, CONNECTED SEGMENTS & REOPEN PERSISTENCE
    // -------------------------------------------------------------------------

    @Test
    fun repo_03_wallCrudConnectedSegmentsDeletionIsolationAndReopenPersistence() = runBlocking {
        val (dbName, _) = createTempDbName("test_bp_reopen")
        var now = 20_000L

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
        val repo1 = MemoryPalaceBlueprintRepository(db1.memoryPalaceDao(), db1.memoryPalaceBlueprintDao(), clock = { now })

        val room = repo1.createRoomWithBlueprint("Gallery", 12, 10).getOrThrow()
        val w1 = repo1.addWall(room.roomId, BlueprintGridPoint(0, 0), BlueprintGridPoint(6, 0)).getOrThrow()
        val w2 = repo1.addWall(room.roomId, BlueprintGridPoint(6, 0), BlueprintGridPoint(6, 5)).getOrThrow()
        val w3 = repo1.addWall(room.roomId, BlueprintGridPoint(6, 5), BlueprintGridPoint(0, 5)).getOrThrow()

        // Update w3 to diagonal
        now = 21_000L
        val w3Updated = repo1.updateWall(w3.id, BlueprintGridPoint(6, 5), BlueprintGridPoint(2, 8)).getOrThrow()
        assertEquals(BlueprintGridPoint(2, 8), w3Updated.end)
        assertEquals(5.0, w3Updated.lengthFeet, 1e-6)

        // Delete w2 (connected to both w1 and w3) -> w1 and w3 MUST survive intact
        val delOutcome = repo1.deleteWall(w2.id, confirmDeleteOpenings = false).getOrThrow()
        assertEquals(w2.id, delOutcome.deletedWallId)
        assertEquals(0, delOutcome.deletedOpeningCount)

        db1.close()

        // Reopen database from disk and confirm persistence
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
        val repo2 = MemoryPalaceBlueprintRepository(db2.memoryPalaceDao(), db2.memoryPalaceBlueprintDao(), clock = { now })

        val reloaded = repo2.loadBlueprint(room.roomId).getOrThrow()
        assertEquals("Gallery", reloaded.roomName)
        assertEquals(listOf(w1.id, w3.id), reloaded.walls.map { it.id })
        assertEquals(BlueprintGridPoint(2, 8), reloaded.wallById(w3.id)?.end)
    }

    // -------------------------------------------------------------------------
    // 4. OPENINGS CRUD, WALL SHORTENING GUARD & ON DELETE RESTRICT CONFIRMATION
    // -------------------------------------------------------------------------

    @Test
    fun repo_04_doorAndWindowCrudWallShorteningRejectionAndOnDeleteRestrictConfirmationGate() = runBlocking {
        val db = openInMemoryDb()
        val repo = MemoryPalaceBlueprintRepository(db.memoryPalaceDao(), db.memoryPalaceBlueprintDao(), clock = { 30_000L })

        val room = repo.createRoomWithBlueprint("Hall", 12, 10).getOrThrow()
        val wMain = repo.addWall(room.roomId, BlueprintGridPoint(0, 0), BlueprintGridPoint(10, 0)).getOrThrow()
        val wSide = repo.addWall(room.roomId, BlueprintGridPoint(10, 0), BlueprintGridPoint(10, 6)).getOrThrow()

        val door = repo.addOpening(wMain.id, BlueprintOpeningType.DOOR, offsetInches = 24, widthInches = 36).getOrThrow()
        val window = repo.addOpening(wMain.id, BlueprintOpeningType.WINDOW, offsetInches = 72, widthInches = 36).getOrThrow()
        assertTrue(door is BlueprintDoorOpening)
        assertTrue(window is BlueprintWindowOpening)

        // Update opening cleanly
        val movedWindow = repo.updateOpening(window.id, BlueprintOpeningType.WINDOW, offsetInches = 66, widthInches = 36).getOrThrow()
        assertEquals(66, movedWindow.offsetInches)

        // Shortening wMain to 6 ft (72 in) invalidates window (66..102) -> rejected without deleting/moving window
        val shortenResult = repo.updateWall(wMain.id, BlueprintGridPoint(0, 0), BlueprintGridPoint(6, 0))
        assertTrue(shortenResult.isFailure)
        assertEquals(
            BlueprintValidationErrorCode.WALL_EDIT_INVALIDATES_OPENINGS,
            (shortenResult.exceptionOrNull() as BlueprintValidationException).code
        )
        assertEquals(2, repo.loadBlueprint(room.roomId).getOrThrow().openingsForWall(wMain.id).size)

        // Direct DAO wall deletion must fail via SQLite ON DELETE RESTRICT (zero silent cascade)
        try {
            db.memoryPalaceBlueprintDao().deleteWallById(wMain.id)
            fail("Expected SQLiteConstraintException due to ON DELETE RESTRICT on mp_wall_openings")
        } catch (_: SQLiteConstraintException) {
            // Expected
        }

        // Unconfirmed repository wall deletion must fail cleanly without modifying openings or wall
        val unconfirmed = repo.deleteWall(wMain.id, confirmDeleteOpenings = false)
        assertTrue(unconfirmed.isFailure)
        assertEquals(
            BlueprintValidationErrorCode.WALL_HAS_OPENINGS_CONFIRM_REQUIRED,
            (unconfirmed.exceptionOrNull() as BlueprintValidationException).code
        )
        assertEquals(2, repo.loadBlueprint(room.roomId).getOrThrow().openings.size)

        // Confirmed repository wall deletion atomically deletes wMain + its 2 openings, preserving connected wSide!
        val confirmed = repo.deleteWall(wMain.id, confirmDeleteOpenings = true).getOrThrow()
        assertEquals(wMain.id, confirmed.deletedWallId)
        assertEquals(2, confirmed.deletedOpeningCount)

        val afterDelete = repo.loadBlueprint(room.roomId).getOrThrow()
        assertEquals(listOf(wSide.id), afterDelete.walls.map { it.id })
        assertTrue(afterDelete.openings.isEmpty())
    }

    // -------------------------------------------------------------------------
    // 5. ROOM ISOLATION & SOFT-DELETED ROOM EXCLUSION
    // -------------------------------------------------------------------------

    @Test
    fun repo_05_roomIsolationAndSoftDeletedRoomExclusion() = runBlocking {
        val db = openInMemoryDb()
        val mpRepo = MemoryPalaceRepository(db.memoryPalaceDao(), clock = { 40_000L })
        val bpRepo = MemoryPalaceBlueprintRepository(db.memoryPalaceDao(), db.memoryPalaceBlueprintDao(), clock = { 40_000L })

        val roomA = bpRepo.createRoomWithBlueprint("Room A", 10, 10).getOrThrow()
        val roomB = bpRepo.createRoomWithBlueprint("Room B", 8, 8).getOrThrow()

        val wallA = bpRepo.addWall(roomA.roomId, BlueprintGridPoint(0, 0), BlueprintGridPoint(6, 0)).getOrThrow()
        val wallB = bpRepo.addWall(roomB.roomId, BlueprintGridPoint(0, 0), BlueprintGridPoint(6, 0)).getOrThrow()
        bpRepo.addOpening(wallA.id, BlueprintOpeningType.DOOR, 12, 36).getOrThrow()

        // Mutating Room A never affects Room B
        bpRepo.deleteWall(wallA.id, confirmDeleteOpenings = true).getOrThrow()
        val loadedB = bpRepo.loadBlueprint(roomB.roomId).getOrThrow()
        assertEquals(listOf(wallB.id), loadedB.walls.map { it.id })
        assertEquals(BlueprintRoomDimensions(8, 8), loadedB.dimensions)

        // Soft-deleting Room A hides it from summaries and active blueprint loading
        mpRepo.softDeleteRoom(roomA.roomId).getOrThrow()
        val summaries = bpRepo.getRoomBlueprintSummariesOnce()
        assertEquals(listOf(roomB.roomId), summaries.map { it.roomId })
        assertTrue(bpRepo.loadBlueprint(roomA.roomId).isFailure)
        assertNull(bpRepo.observeBlueprint(roomA.roomId).first())

        // Restoring Room A re-exposes it cleanly
        mpRepo.restoreRoom(roomA.roomId).getOrThrow()
        assertEquals(setOf(roomA.roomId, roomB.roomId), bpRepo.getRoomBlueprintSummariesOnce().map { it.roomId }.toSet())
        assertNotNull(bpRepo.loadBlueprint(roomA.roomId).getOrNull())
    }

    // -------------------------------------------------------------------------
    // 6. ATOMIC SNAPSHOT RESTORE (UNDO/REDO) & ZERO GPS/3D LEAKAGE
    // -------------------------------------------------------------------------

    @Test
    fun repo_06_snapshotRestoreTransactionAndZeroGpsOr3dFields() = runBlocking {
        val db = openInMemoryDb()
        val repo = MemoryPalaceBlueprintRepository(db.memoryPalaceDao(), db.memoryPalaceBlueprintDao(), clock = { 50_000L })

        val initial = repo.createRoomWithBlueprint("Vault", 12, 10).getOrThrow()
        val w1 = repo.addWall(initial.roomId, BlueprintGridPoint(0, 0), BlueprintGridPoint(8, 0)).getOrThrow()
        val d1 = repo.addOpening(w1.id, BlueprintOpeningType.DOOR, 12, 36).getOrThrow()
        val snapshotWithDoor = repo.loadBlueprint(initial.roomId).getOrThrow()

        // Delete wall + door, then restore snapshot atomically
        repo.deleteWall(w1.id, confirmDeleteOpenings = true).getOrThrow()
        assertTrue(repo.loadBlueprint(initial.roomId).getOrThrow().walls.isEmpty())

        val restored = repo.restoreBlueprintSnapshot(snapshotWithDoor).getOrThrow()
        assertEquals(listOf(w1.id), restored.walls.map { it.id })
        assertEquals(listOf(d1.id), restored.openings.map { it.id })

        // Verify zero GPS latitude/longitude or 3D engine fields on Phase 2 & Stage 3C entities/models
        val classes = listOf(
            MemoryPalaceBlueprintEntity::class.java,
            MemoryPalaceWallEntity::class.java,
            MemoryPalaceOpeningEntity::class.java,
            MemoryPalaceFurnitureEntity::class.java,
            MemoryPalaceFurnitureCellEntity::class.java,
            RoomBlueprint::class.java,
            BlueprintWall::class.java,
            BlueprintDoorOpening::class.java,
            BlueprintWindowOpening::class.java,
            BlueprintFurnitureItem::class.java
        )
        for (clazz in classes) {
            val fields = clazz.declaredFields.map { it.name.lowercase() }
            assertFalse("${clazz.simpleName} must not contain latitude", fields.any { it.contains("lat") })
            assertFalse("${clazz.simpleName} must not contain longitude", fields.any { it.contains("lng") || it.contains("lon") })
            assertFalse("${clazz.simpleName} must not reference 3D renderer", fields.any { it.contains("filament") || it.contains("opengl") })
        }
    }

    // -------------------------------------------------------------------------
    // 7. FULL PROPERTY PERSISTENCE RELOAD, WALL THICKNESS & SOFT-DELETE GUARD
    // -------------------------------------------------------------------------

    @Test
    fun repo_07_fullPropertyPersistenceReloadWallThicknessAndSoftDeletedRoomMutationGuard() = runBlocking {
        val (dbName, _) = createTempDbName("test_bp_full_properties")
        var now = 60_000L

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
        val mpRepo1 = MemoryPalaceRepository(db1.memoryPalaceDao(), clock = { now })
        val repo1 = MemoryPalaceBlueprintRepository(db1.memoryPalaceDao(), db1.memoryPalaceBlueprintDao(), clock = { now })

        val room = repo1.createRoomWithBlueprint("Archive", widthGridUnits = 16, heightGridUnits = 12).getOrThrow()
        now = 61_000L
        val wall = repo1.addWall(
            roomId = room.roomId,
            start = BlueprintGridPoint(1, 2),
            end = BlueprintGridPoint(11, 2),
            thicknessInches = 8.5
        ).getOrThrow()
        assertEquals(8.5, wall.thicknessInches, 1e-6)

        now = 62_000L
        val door = repo1.addOpening(wall.id, BlueprintOpeningType.DOOR, offsetInches = 18, widthInches = 36).getOrThrow()
        val window = repo1.addOpening(wall.id, BlueprintOpeningType.WINDOW, offsetInches = 66, widthInches = 30).getOrThrow()

        // Update wall endpoints + thickness while keeping openings valid (10 ft -> 9 ft = 108 in; window ends at 96 in)
        now = 63_000L
        val updatedWall = repo1.updateWall(
            wallId = wall.id,
            start = BlueprintGridPoint(1, 2),
            end = BlueprintGridPoint(10, 2),
            thicknessInches = 10.0
        ).getOrThrow()
        assertEquals(BlueprintGridPoint(10, 2), updatedWall.end)
        assertEquals(10.0, updatedWall.thicknessInches, 1e-6)

        // Invalid wall thickness fails cleanly without corrupting stored wall
        val invalidThickness = repo1.updateWall(
            wallId = wall.id,
            start = BlueprintGridPoint(1, 2),
            end = BlueprintGridPoint(10, 2),
            thicknessInches = 0.0
        )
        assertTrue(invalidThickness.isFailure)
        assertEquals(
            BlueprintValidationErrorCode.INVALID_WALL_THICKNESS,
            (invalidThickness.exceptionOrNull() as BlueprintValidationException).code
        )

        db1.close()

        // Reopen database from disk and verify every single persisted Room, Wall, and Opening field survived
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
        val mpRepo2 = MemoryPalaceRepository(db2.memoryPalaceDao(), clock = { now })
        val repo2 = MemoryPalaceBlueprintRepository(db2.memoryPalaceDao(), db2.memoryPalaceBlueprintDao(), clock = { now })

        val reloaded = repo2.loadBlueprint(room.roomId).getOrThrow()
        assertEquals("Archive", reloaded.roomName)
        assertEquals(16, reloaded.dimensions.widthGridUnits)
        assertEquals(12, reloaded.dimensions.heightGridUnits)
        assertEquals(1, reloaded.walls.size)
        val reloadedWall = reloaded.walls.single()
        assertEquals(wall.id, reloadedWall.id)
        assertEquals(room.roomId, reloadedWall.roomId)
        assertEquals(BlueprintGridPoint(1, 2), reloadedWall.start)
        assertEquals(BlueprintGridPoint(10, 2), reloadedWall.end)
        assertEquals(10.0, reloadedWall.thicknessInches, 1e-6)
        assertEquals(2, reloaded.openings.size)
        val reloadedDoor = reloaded.openingById(door.id) as BlueprintDoorOpening
        val reloadedWindow = reloaded.openingById(window.id) as BlueprintWindowOpening
        assertEquals(wall.id, reloadedDoor.wallId)
        assertEquals(18, reloadedDoor.offsetInches)
        assertEquals(36, reloadedDoor.widthInches)
        assertEquals(wall.id, reloadedWindow.wallId)
        assertEquals(66, reloadedWindow.offsetInches)
        assertEquals(30, reloadedWindow.widthInches)

        // Soft-deleting the owning Room must block wall/opening mutations via stale IDs
        mpRepo2.softDeleteRoom(room.roomId).getOrThrow()
        assertTrue(repo2.updateWall(wall.id, BlueprintGridPoint(1, 2), BlueprintGridPoint(10, 2), 6.0).isFailure)
        assertTrue(repo2.addOpening(wall.id, BlueprintOpeningType.DOOR, 0, 12).isFailure)
        assertTrue(repo2.updateOpening(door.id, BlueprintOpeningType.DOOR, 12, 36).isFailure)
        assertTrue(repo2.deleteOpening(door.id).isFailure)
        assertTrue(repo2.deleteWall(wall.id, confirmDeleteOpenings = true).isFailure)

        // Restore room and confirm untouched geometry
        mpRepo2.restoreRoom(room.roomId).getOrThrow()
        val afterRestore = repo2.loadBlueprint(room.roomId).getOrThrow()
        assertEquals(10.0, afterRestore.walls.single().thicknessInches, 1e-6)
        assertEquals(2, afterRestore.openings.size)
    }

    @Test
    fun repo_08_resizableDoorsAndWindowsPersistInTwelveInchIncrementsAndRejectInvalidBoundsOrOverlap() = runBlocking {
        val (dbName, _) = createTempDbName("test_bp_resizable_openings")
        var now = 80_000L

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
        val repo1 = MemoryPalaceBlueprintRepository(db1.memoryPalaceDao(), db1.memoryPalaceBlueprintDao(), clock = { now })

        val room = repo1.createRoomWithBlueprint("Gallery", widthGridUnits = 12, heightGridUnits = 10).getOrThrow()
        val wall = repo1.addWall(room.roomId, BlueprintGridPoint(0, 0), BlueprintGridPoint(10, 0)).getOrThrow() // 120 in

        // Defaults: Door = 24 in (2 tiles), Window = 36 in (3 tiles)
        assertEquals(24, BlueprintOpeningType.DOOR.defaultWidthInches)
        assertEquals(36, BlueprintOpeningType.WINDOW.defaultWidthInches)

        val door = repo1.addOpening(wall.id, BlueprintOpeningType.DOOR, offsetInches = 12, widthInches = BlueprintOpeningType.DOOR.defaultWidthInches).getOrThrow()
        val window = repo1.addOpening(wall.id, BlueprintOpeningType.WINDOW, offsetInches = 60, widthInches = BlueprintOpeningType.WINDOW.defaultWidthInches).getOrThrow()
        assertEquals(24, door.widthInches)
        assertEquals(36, window.widthInches)

        // Resize Door in 12-inch increments: 24 -> 36 -> 48 -> 12
        now = 81_000L
        assertEquals(36, repo1.updateOpening(door.id, BlueprintOpeningType.DOOR, 12, 36).getOrThrow().widthInches)
        assertEquals(48, repo1.updateOpening(door.id, BlueprintOpeningType.DOOR, 12, 48).getOrThrow().widthInches)
        assertEquals(12, repo1.updateOpening(door.id, BlueprintOpeningType.DOOR, 12, 12).getOrThrow().widthInches)

        // Door resize overlapping Window (12 + 60 = 72 > 60) rejected without mutating DB
        val doorOverlap = repo1.updateOpening(door.id, BlueprintOpeningType.DOOR, 12, 60)
        assertTrue(doorOverlap.isFailure)
        assertEquals(
            BlueprintValidationErrorCode.OVERLAPPING_OPENING,
            (doorOverlap.exceptionOrNull() as BlueprintValidationException).code
        )
        assertEquals(12, repo1.loadBlueprint(room.roomId).getOrThrow().openingById(door.id)!!.widthInches)

        // Resize Window in 12-inch increments: 36 -> 48 -> 60 (flush to wall end at 120 in)
        now = 82_000L
        assertEquals(48, repo1.updateOpening(window.id, BlueprintOpeningType.WINDOW, 60, 48).getOrThrow().widthInches)
        assertEquals(60, repo1.updateOpening(window.id, BlueprintOpeningType.WINDOW, 60, 60).getOrThrow().widthInches)

        // Window resize exceeding wall end (60 + 72 = 132 > 120) rejected without mutating DB
        val windowExceed = repo1.updateOpening(window.id, BlueprintOpeningType.WINDOW, 60, 72)
        assertTrue(windowExceed.isFailure)
        assertEquals(
            BlueprintValidationErrorCode.INVALID_OPENING_BOUNDS,
            (windowExceed.exceptionOrNull() as BlueprintValidationException).code
        )
        assertEquals(60, repo1.loadBlueprint(room.roomId).getOrThrow().openingById(window.id)!!.widthInches)

        db1.close()

        // Reopen DB from disk and verify resized widths persisted accurately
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
        val repo2 = MemoryPalaceBlueprintRepository(db2.memoryPalaceDao(), db2.memoryPalaceBlueprintDao(), clock = { now })

        val reloaded = repo2.loadBlueprint(room.roomId).getOrThrow()
        assertEquals(12, reloaded.openingById(door.id)!!.widthInches)
        assertEquals(60, reloaded.openingById(window.id)!!.widthInches)
    }
}
