package com.example

import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.AppDatabase
import com.example.data.db.AppDatabaseContract
import com.example.data.db.HabitRecordEntity
import com.example.data.db.MemoryPalaceDoorConnectionEntity
import com.example.data.memorypalace.BlueprintFurnitureCategory
import com.example.data.memorypalace.BlueprintGridPoint
import com.example.data.memorypalace.BlueprintOpeningType
import com.example.data.memorypalace.BlueprintValidationErrorCode
import com.example.data.memorypalace.BlueprintValidationException
import com.example.data.memorypalace.DoorConnectionErrorCode
import com.example.data.memorypalace.DoorConnectionValidationException
import com.example.data.memorypalace.InformationRecordErrorCode
import com.example.data.memorypalace.InformationValidationException
import com.example.data.memorypalace.MemoryPalaceBlueprintRepository
import com.example.data.memorypalace.MemoryPalaceDoorConnectionRepository
import com.example.data.memorypalace.MemoryPalaceFloorDraft
import com.example.data.memorypalace.MemoryPalaceInformationRepository
import com.example.data.memorypalace.MemoryPalaceRepository
import com.example.data.memorypalace.MemoryPalaceRoomDraft
import com.example.data.memorypalace.SpatialElementType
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
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MemoryPalaceV12FoundationTest {

    private lateinit var context: Context
    private val openDbs = mutableListOf<AppDatabase>()
    private val dbFiles = mutableListOf<File>()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @After
    fun tearDown() {
        openDbs.forEach { db ->
            runCatching { db.close() }
        }
        openDbs.clear()
        dbFiles.forEach { file ->
            runCatching { file.delete() }
            runCatching { File("${file.path}-wal").delete() }
            runCatching { File("${file.path}-shm").delete() }
        }
        dbFiles.clear()
    }

    private fun createTempDbName(prefix: String): Pair<String, File> {
        val name = "${prefix}_${System.nanoTime()}.db"
        val file = context.getDatabasePath(name)
        file.parentFile?.mkdirs()
        if (file.exists()) file.delete()
        dbFiles.add(file)
        return name to file
    }

    private fun openMigratedDb(dbName: String): AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, dbName)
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

    // -------------------------------------------------------------------------
    // 1. AUTHENTIC v11 -> v12 MIGRATION & 12.JSON SCHEMA PARITY
    // -------------------------------------------------------------------------

    @Test
    fun v12_01_authenticV11ToV12MigrationPreservesAllDataAndMatches12Json() = runBlocking {
        assertEquals(13, AppDatabaseContract.CURRENT_VERSION)
        val (dbName, dbFile) = createTempDbName("test_migration_v11_v12")

        val v11SchemaFile = File("schemas/com.example.data.db.AppDatabase/11.json").takeIf { it.exists() }
            ?: File("app/schemas/com.example.data.db.AppDatabase/11.json")
        val v12SchemaFile = File("schemas/com.example.data.db.AppDatabase/12.json").takeIf { it.exists() }
            ?: File("app/schemas/com.example.data.db.AppDatabase/12.json")
        assertTrue("Authentic v11 schema must exist at ${v11SchemaFile.path}", v11SchemaFile.exists())
        assertTrue("Exported v12 schema must exist at ${v12SchemaFile.path}", v12SchemaFile.exists())

        val sqliteV11 = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        sqliteV11.version = 11
        val v11Entities = JSONObject(v11SchemaFile.readText())
            .getJSONObject("database")
            .getJSONArray("entities")
        assertEquals(29, v11Entities.length())

        for (i in 0 until v11Entities.length()) {
            val entity = v11Entities.getJSONObject(i)
            val tableName = entity.getString("tableName")
            sqliteV11.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", tableName))
            val indices = entity.optJSONArray("indices")
            if (indices != null) {
                for (j in 0 until indices.length()) {
                    val idxSql = indices.getJSONObject(j)
                        .getString("createSql")
                        .replace("\${TABLE_NAME}", tableName)
                    sqliteV11.execSQL(idxSql)
                }
            }
        }

        // Seed realistic v11 rows across Map, Notes, Habits, Expense, and Memory Palace
        val nowMs = 1_780_000_000_000L
        sqliteV11.execSQL("INSERT INTO `user_places` VALUES ('p_v11', 'Town Archive', 39.92, 32.85, 'Historic hall', 'Plaza 1', 'placemark', 'history', 1, NULL, $nowMs, $nowMs)")
        sqliteV11.execSQL("INSERT INTO `notes` VALUES ('n_v11', 'Study Note', 'Remember dates', 'TEXT', 'yellow', 0, 0, NULL, $nowMs, $nowMs)")
        sqliteV11.execSQL("INSERT INTO `habits` VALUES ('h_v11', 'Review', '🧠', '', 'HABIT', 'YES_NO', 'ACTIVE', 0, NULL, 0, 'DAILY', NULL, 0, '', NULL, NULL, '', NULL, '', NULL, NULL, NULL, NULL, $nowMs, $nowMs)")
        val recKey = HabitRecordEntity.buildRecordKey("h_v11", null, "2026-12-23")
        sqliteV11.execSQL("INSERT INTO `habit_records` VALUES ('rec_v11', '$recKey', 'h_v11', NULL, '2026-12-23', 'YES_NO', 1, NULL, NULL, NULL, '', 'Done', $nowMs, $nowMs)")
        sqliteV11.execSQL("INSERT INTO `expense_outings` VALUES ('out_v11', 'Books', '2026-12-23', 'Corner Shop', 'p_v11', 'USD', 2, 3200, 0, NULL, 0, NULL, $nowMs, $nowMs)")
        sqliteV11.execSQL("INSERT INTO `mp_areas` VALUES ('area_v11', 'Campus', 0.0, 0.0, 0, 0, NULL, $nowMs, $nowMs)")
        sqliteV11.execSQL("INSERT INTO `mp_buildings` VALUES ('bldg_v11', 'area_v11', 'Main Hall', 0.0, 0.0, 0.0, 0, 0, NULL, $nowMs, $nowMs)")
        sqliteV11.execSQL("INSERT INTO `mp_floors` VALUES ('floor_v11', 'bldg_v11', 'First', 0, 0.0, 0.0, 0.0, 0, 0, NULL, $nowMs, $nowMs)")
        sqliteV11.execSQL("INSERT INTO `mp_rooms` VALUES ('room_a_v11', 'floor_v11', 'Atrium', 0.0, 0.0, 0.0, 0.0, 0, 0, NULL, $nowMs, $nowMs)")
        sqliteV11.execSQL("INSERT INTO `mp_rooms` VALUES ('room_b_v11', 'floor_v11', 'Study', 120.0, 0.0, 0.0, 0.0, 1, 0, NULL, $nowMs, $nowMs)")
        sqliteV11.execSQL("INSERT INTO `mp_room_blueprints` VALUES ('room_a_v11', 12, 10, $nowMs, $nowMs, 96.0, 0, 'FLAT_CEILING', 96.0, 0, NULL, 0, 'Bright hall')")
        sqliteV11.execSQL("INSERT INTO `mp_room_blueprints` VALUES ('room_b_v11', 10, 8, $nowMs, $nowMs, 96.0, 0, 'NONE', NULL, 0, NULL, 0, 'Quiet study')")
        sqliteV11.execSQL("INSERT INTO `mp_room_walls` VALUES ('wall_a_v11', 'room_a_v11', 0, 0, 10, 0, 6.0, 0, $nowMs, $nowMs, 96.0, 0, 'Plaster', 'North wall')")
        sqliteV11.execSQL("INSERT INTO `mp_room_walls` VALUES ('wall_b_v11', 'room_b_v11', 0, 0, 8, 0, 6.0, 0, $nowMs, $nowMs, 96.0, 0, 'Wood', 'Entry wall')")
        sqliteV11.execSQL("INSERT INTO `mp_wall_openings` VALUES ('door_a_v11', 'wall_a_v11', 'DOOR', 24, 36, 0, $nowMs, $nowMs, 80.0, 0.0, 80.0, 0, 'Oak door')")
        sqliteV11.execSQL("INSERT INTO `mp_wall_openings` VALUES ('door_b_v11', 'wall_b_v11', 'DOOR', 12, 36, 0, $nowMs, $nowMs, 80.0, 0.0, 80.0, 0, 'Panel door')")
        sqliteV11.execSQL("INSERT INTO `mp_room_furniture` VALUES ('furn_a_v11', 'room_a_v11', 'CHAIR_STOOL', 0, $nowMs, $nowMs, 30.0, 0, 'Bench', 'Near door')")
        sqliteV11.execSQL("INSERT INTO `mp_furniture_cells` VALUES ('furn_a_v11', 'room_a_v11', 2, 2)")
        sqliteV11.execSQL("INSERT INTO `mp_spatial_links` VALUES ('link_v11', 'room_a_v11', 'WALL', 'wall_a_v11', 'NOTE', 'n_v11', 0, $nowMs, $nowMs)")
        sqliteV11.close()

        val migrated = openMigratedDb(dbName)

        // Verify exported 12.json contains 31 entities and version 12
        val v12Root = JSONObject(v12SchemaFile.readText()).getJSONObject("database")
        assertEquals(12, v12Root.getInt("version"))
        assertEquals(31, v12Root.getJSONArray("entities").length())

        // Verify new tables and indexes exist in migrated SQLite DB
        val writable = migrated.openHelper.writableDatabase
        val tables = mutableSetOf<String>()
        writable.query("SELECT name FROM sqlite_master WHERE type='table'").use { c ->
            while (c.moveToNext()) tables.add(c.getString(0))
        }
        assertTrue(tables.containsAll(listOf("mp_information_records", "mp_door_connections")))

        val indexes = mutableSetOf<String>()
        writable.query("SELECT name FROM sqlite_master WHERE type='index'").use { c ->
            while (c.moveToNext()) indexes.add(c.getString(0))
        }
        assertTrue(
            indexes.containsAll(
                listOf(
                    "index_mp_information_records_roomId",
                    "index_mp_information_records_roomId_sortOrder",
                    "index_mp_information_records_roomId_ownerType_elementId_sortOrder",
                    "index_mp_door_connections_openingAId",
                    "index_mp_door_connections_openingBId",
                    "index_mp_door_connections_openingAId_openingBId"
                )
            )
        )

        // Verify all existing v11 rows survived intact
        assertEquals("Town Archive", migrated.userPlaceDao().getPlaceById("p_v11")?.name)
        assertEquals("Study Note", migrated.notesDao().getNoteWithItemsById("n_v11")?.note?.title)
        assertEquals("Done", migrated.habitsDao().getRecordsForHabit("h_v11").single().note)
        assertEquals(3200L, migrated.expenseDao().getOutingWithItemsById("out_v11")?.outing?.totalMinorUnits)
        assertEquals("Atrium", migrated.memoryPalaceDao().getRoomByIdRaw("room_a_v11")?.name)
        assertEquals("Bright hall", migrated.memoryPalaceBlueprintDao().getBlueprintByRoomId("room_a_v11")?.description)
        assertEquals("Oak door", migrated.memoryPalaceBlueprintDao().getOpeningById("door_a_v11")?.propertiesText)
        assertEquals("Bench", migrated.memoryPalaceBlueprintDao().getFurnitureById("furn_a_v11")?.label)
        assertEquals(1, migrated.memoryPalaceBlueprintDao().getSpatialLinksForRoomOnce("room_a_v11").size)

        // Verify direct SQLite unique constraint on openingAId blocks raw duplicate door link
        val doorDao = migrated.memoryPalaceDoorConnectionDao()
        doorDao.insertConnection(
            MemoryPalaceDoorConnectionEntity(
                id = "raw_c1",
                openingAId = "door_a_v11",
                openingBId = "door_b_v11",
                createdAt = nowMs,
                modifiedAt = nowMs
            )
        )
        try {
            doorDao.insertConnection(
                MemoryPalaceDoorConnectionEntity(
                    id = "raw_c2",
                    openingAId = "door_a_v11",
                    openingBId = "door_b_v11",
                    createdAt = nowMs,
                    modifiedAt = nowMs
                )
            )
            fail("Expected SQLiteConstraintException for duplicate openingAId")
        } catch (_: SQLiteConstraintException) {
            // Expected
        }
    }

    // -------------------------------------------------------------------------
    // 2. INFORMATION RECORDS: CRUD, OWNERSHIP, ORDERING & SOFT/PERM DELETE
    // -------------------------------------------------------------------------

    @Test
    fun v12_02_informationRecordsSupportMultiRecordCrudOrderingAndRoomWithoutBlueprint() = runBlocking {
        val (dbName, _) = createTempDbName("test_v12_info_crud")
        var now = 1_000L
        var seq = 0
        val db1 = openMigratedDb(dbName)
        val mpRepo1 = MemoryPalaceRepository(db1.memoryPalaceDao(), clock = { now }, idGenerator = { "mp_${++seq}" })
        val bpRepo1 = MemoryPalaceBlueprintRepository(
            db1.memoryPalaceDao(),
            db1.memoryPalaceBlueprintDao(),
            clock = { now },
            idGenerator = { "bp_${++seq}" }
        )
        val infoRepo1 = MemoryPalaceInformationRepository(
            db1.memoryPalaceDao(),
            db1.memoryPalaceBlueprintDao(),
            db1.memoryPalaceInformationDao(),
            clock = { now },
            idGenerator = { "info_${++seq}" }
        )

        // Room without blueprint yet can still own ROOM-level Information records
        val plainRoom = mpRepo1.createRoom(MemoryPalaceRoomDraft(name = "Hallway")).getOrThrow()
        val plainInfo = infoRepo1.createRecord(
            roomId = plainRoom.id,
            ownerType = SpatialElementType.ROOM,
            elementId = null,
            title = " Entry Clue ",
            body = " Remember the blue coat "
        ).getOrThrow()
        assertEquals("Entry Clue", plainInfo.title)
        assertEquals("Remember the blue coat", plainInfo.body)
        assertNull(plainInfo.elementId)

        // Room with blueprint + wall + door + furniture
        val room = bpRepo1.createRoomWithBlueprint("Library", 12, 10).getOrThrow()
        val wall = bpRepo1.addWall(room.roomId, BlueprintGridPoint(0, 0), BlueprintGridPoint(10, 0)).getOrThrow()
        val door = bpRepo1.addOpening(wall.id, BlueprintOpeningType.DOOR, 24, 36).getOrThrow()
        val chair = bpRepo1.addFurniture(
            room.roomId,
            BlueprintFurnitureCategory.CHAIR_STOOL,
            listOf(BlueprintGridPoint(2, 2))
        ).getOrThrow()

        // Multiple records per room and per element
        now = 2_000L
        val rInfo1 = infoRepo1.createRecord(room.roomId, SpatialElementType.ROOM, null, "First Fact", "Body 1").getOrThrow()
        now = 2_100L
        val rInfo2 = infoRepo1.createRecord(room.roomId, SpatialElementType.ROOM, null, "Second Fact", "Body 2").getOrThrow()
        val wInfo1 = infoRepo1.createRecord(room.roomId, SpatialElementType.WALL, wall.id, "Wall Plaque", "1924").getOrThrow()
        val wInfo2 = infoRepo1.createRecord(room.roomId, SpatialElementType.WALL, wall.id, "Wall Motto", "Lux").getOrThrow()
        val dInfo = infoRepo1.createRecord(room.roomId, SpatialElementType.OPENING, door.id, "Door Key", "Brass").getOrThrow()
        val fInfo = infoRepo1.createRecord(room.roomId, SpatialElementType.FURNITURE, chair.id, "Seat Note", "Corner").getOrThrow()

        assertEquals(0, rInfo1.sortOrder)
        assertEquals(1, rInfo2.sortOrder)
        assertEquals(0, wInfo1.sortOrder)
        assertEquals(1, wInfo2.sortOrder)

        // Update record preserves identity, ownership, createdAt; updates title/body/modifiedAt
        now = 3_000L
        val updated = infoRepo1.updateRecord(wInfo1.id, "Wall Plaque Updated", "1925", sortOrder = 5).getOrThrow()
        assertEquals(wInfo1.id, updated.id)
        assertEquals(wInfo1.createdAt, updated.createdAt)
        assertEquals(3_000L, updated.modifiedAt)
        assertEquals("Wall Plaque Updated", updated.title)
        assertEquals("1925", updated.body)
        assertEquals(5, updated.sortOrder)

        // Verify distinct from Notes/Tasks tables (zero rows created there)
        assertTrue(db1.notesDao().observeActiveNotes().first().isEmpty())
        assertTrue(db1.habitsDao().observeActiveBundles().first().isEmpty())

        // Delete single record leaves siblings intact
        assertTrue(infoRepo1.deleteRecord(dInfo.id).getOrThrow())
        assertNull(infoRepo1.getRecordById(dInfo.id))
        assertEquals(2, infoRepo1.getRoomLevelRecordsOnce(room.roomId).size)
        assertEquals(listOf(wInfo2.id, wInfo1.id), infoRepo1.getRecordsForElementOnce(room.roomId, SpatialElementType.WALL, wall.id).map { it.id })
        assertEquals(1, infoRepo1.getRecordsForElementOnce(room.roomId, SpatialElementType.FURNITURE, chair.id).size)

        // Close and reopen DB to verify full disk persistence
        db1.close()
        openDbs.remove(db1)
        val db2 = openMigratedDb(dbName)
        val infoRepo2 = MemoryPalaceInformationRepository(
            db2.memoryPalaceDao(),
            db2.memoryPalaceBlueprintDao(),
            db2.memoryPalaceInformationDao(),
            clock = { now }
        )
        assertEquals(5, infoRepo2.getRecordsForRoomOnce(room.roomId).size)
        assertEquals("Wall Plaque Updated", infoRepo2.getRecordById(wInfo1.id)?.title)
        assertEquals("Corner", infoRepo2.getRecordById(fInfo.id)?.body)
        assertEquals("Entry Clue", infoRepo2.getRoomLevelRecordsOnce(plainRoom.id).single().title)
    }

    @Test
    fun v12_03_informationRecordsRejectInvalidOwnershipAndCleanUpOnPermanentDelete() = runBlocking {
        val (dbName, _) = createTempDbName("test_v12_info_integrity")
        val db = openMigratedDb(dbName)
        val mpRepo = MemoryPalaceRepository(db.memoryPalaceDao())
        val bpRepo = MemoryPalaceBlueprintRepository(db.memoryPalaceDao(), db.memoryPalaceBlueprintDao())
        val infoRepo = MemoryPalaceInformationRepository(
            db.memoryPalaceDao(),
            db.memoryPalaceBlueprintDao(),
            db.memoryPalaceInformationDao()
        )

        val roomA = bpRepo.createRoomWithBlueprint("Room A", 12, 10).getOrThrow()
        val roomB = bpRepo.createRoomWithBlueprint("Room B", 12, 10).getOrThrow()
        val wallA = bpRepo.addWall(roomA.roomId, BlueprintGridPoint(0, 0), BlueprintGridPoint(10, 0)).getOrThrow()
        val doorA = bpRepo.addOpening(wallA.id, BlueprintOpeningType.DOOR, 12, 36).getOrThrow()
        val furnA = bpRepo.addFurniture(
            roomA.roomId,
            BlueprintFurnitureCategory.VASE,
            listOf(BlueprintGridPoint(3, 3))
        ).getOrThrow()
        val wallB = bpRepo.addWall(roomB.roomId, BlueprintGridPoint(0, 0), BlueprintGridPoint(10, 0)).getOrThrow()

        // Blank title AND body rejected
        val emptyErr = infoRepo.createRecord(roomA.roomId, SpatialElementType.ROOM, null, "   ", "\n")
        assertEquals(InformationRecordErrorCode.EMPTY_CONTENT, (emptyErr.exceptionOrNull() as InformationValidationException).code)

        // ROOM with non-null elementId rejected
        val roomWithElemErr = infoRepo.createRecord(roomA.roomId, SpatialElementType.ROOM, wallA.id, "Bad", "Owner")
        assertEquals(InformationRecordErrorCode.INVALID_OWNERSHIP, (roomWithElemErr.exceptionOrNull() as InformationValidationException).code)

        // Element owner without elementId rejected
        val wallNoElemErr = infoRepo.createRecord(roomA.roomId, SpatialElementType.WALL, null, "Bad", "Owner")
        assertEquals(InformationRecordErrorCode.INVALID_OWNERSHIP, (wallNoElemErr.exceptionOrNull() as InformationValidationException).code)

        // Missing element rejected
        val missingElemErr = infoRepo.createRecord(roomA.roomId, SpatialElementType.FURNITURE, "no_such_id", "Bad", "Owner")
        assertEquals(InformationRecordErrorCode.ELEMENT_NOT_FOUND, (missingElemErr.exceptionOrNull() as InformationValidationException).code)

        // Cross-room element ownership rejected (wallB belongs to roomB, not roomA)
        val wrongRoomWallErr = infoRepo.createRecord(roomA.roomId, SpatialElementType.WALL, wallB.id, "Bad", "Owner")
        assertEquals(InformationRecordErrorCode.ELEMENT_WRONG_ROOM, (wrongRoomWallErr.exceptionOrNull() as InformationValidationException).code)

        // Valid records across roomA & roomB
        val roomAInfo = infoRepo.createRecord(roomA.roomId, SpatialElementType.ROOM, null, "Room A Info", "A").getOrThrow()
        val wallAInfo = infoRepo.createRecord(roomA.roomId, SpatialElementType.WALL, wallA.id, "Wall A Info", "W").getOrThrow()
        val doorAInfo = infoRepo.createRecord(roomA.roomId, SpatialElementType.OPENING, doorA.id, "Door A Info", "D").getOrThrow()
        val furnAInfo = infoRepo.createRecord(roomA.roomId, SpatialElementType.FURNITURE, furnA.id, "Vase Info", "V").getOrThrow()
        val roomBInfo = infoRepo.createRecord(roomB.roomId, SpatialElementType.ROOM, null, "Room B Info", "B").getOrThrow()

        // Soft-delete preserves all records and blocks mutation until restored
        mpRepo.softDeleteRoom(roomA.roomId).getOrThrow()
        assertEquals(4, infoRepo.getRecordsForRoomOnce(roomA.roomId).size)
        val mutateDeleted = infoRepo.updateRecord(roomAInfo.id, "New", "Body")
        assertEquals(InformationRecordErrorCode.ROOM_NOT_FOUND, (mutateDeleted.exceptionOrNull() as InformationValidationException).code)
        mpRepo.restoreRoom(roomA.roomId).getOrThrow()
        assertEquals(4, infoRepo.getRecordsForRoomOnce(roomA.roomId).size)

        // Deleting furniture cleans up its info record only
        assertTrue(bpRepo.deleteFurniture(furnA.id).getOrThrow())
        assertNull(infoRepo.getRecordById(furnAInfo.id))
        assertNotNull(infoRepo.getRecordById(roomAInfo.id))

        // Wall-deletion confirmation safety MUST remain intact!
        val unconfirmedWallDelete = bpRepo.deleteWall(wallA.id, confirmDeleteOpenings = false)
        assertTrue(unconfirmedWallDelete.isFailure)
        assertEquals(
            BlueprintValidationErrorCode.WALL_HAS_OPENINGS_CONFIRM_REQUIRED,
            (unconfirmedWallDelete.exceptionOrNull() as BlueprintValidationException).code
        )
        assertNotNull(infoRepo.getRecordById(wallAInfo.id))
        assertNotNull(infoRepo.getRecordById(doorAInfo.id))

        // Confirmed wall deletion removes wall + opening info records atomically, keeps room-level record
        bpRepo.deleteWall(wallA.id, confirmDeleteOpenings = true).getOrThrow()
        assertNull(infoRepo.getRecordById(wallAInfo.id))
        assertNull(infoRepo.getRecordById(doorAInfo.id))
        assertNotNull(infoRepo.getRecordById(roomAInfo.id))

        // Permanent room deletion cascades remaining roomA info records without touching roomB
        assertTrue(mpRepo.permanentlyDeleteRoom(roomA.roomId).getOrThrow())
        assertNull(infoRepo.getRecordById(roomAInfo.id))
        assertNotNull(infoRepo.getRecordById(roomBInfo.id))
    }

    // -------------------------------------------------------------------------
    // 3. EXPLICIT DOOR CONNECTIONS: VALIDATION, BIDIRECTIONAL QUERIES & CLEANUP
    // -------------------------------------------------------------------------

    @Test
    fun v12_04_doorConnectionsEnforceExplicitDoorOnlyCrossRoomRulesAndCanonicalUniqueness() = runBlocking {
        val (dbName, _) = createTempDbName("test_v12_door_connections")
        val db = openMigratedDb(dbName)
        val mpRepo = MemoryPalaceRepository(db.memoryPalaceDao())
        val bpRepo = MemoryPalaceBlueprintRepository(db.memoryPalaceDao(), db.memoryPalaceBlueprintDao())
        val connRepo = MemoryPalaceDoorConnectionRepository(
            db.memoryPalaceDao(),
            db.memoryPalaceBlueprintDao(),
            db.memoryPalaceDoorConnectionDao()
        )

        val floor = mpRepo.createFloor(MemoryPalaceFloorDraft(name = "Main Floor")).getOrThrow()
        val roomA = bpRepo.createRoomWithBlueprint("Atrium", 12, 10, floorId = floor.id).getOrThrow()
        val roomB = bpRepo.createRoomWithBlueprint("Kitchen", 12, 10, floorId = floor.id).getOrThrow()
        val roomC = bpRepo.createRoomWithBlueprint("Garden", 12, 10).getOrThrow()

        val wallA = bpRepo.addWall(roomA.roomId, BlueprintGridPoint(0, 0), BlueprintGridPoint(12, 0)).getOrThrow()
        val wallB = bpRepo.addWall(roomB.roomId, BlueprintGridPoint(0, 0), BlueprintGridPoint(12, 0)).getOrThrow()
        val wallC = bpRepo.addWall(roomC.roomId, BlueprintGridPoint(0, 0), BlueprintGridPoint(12, 0)).getOrThrow()

        val doorA1 = bpRepo.addOpening(wallA.id, BlueprintOpeningType.DOOR, 12, 36).getOrThrow()
        val doorA2 = bpRepo.addOpening(wallA.id, BlueprintOpeningType.DOOR, 60, 36).getOrThrow()
        val winA = bpRepo.addOpening(wallA.id, BlueprintOpeningType.WINDOW, 108, 36).getOrThrow()
        val doorB = bpRepo.addOpening(wallB.id, BlueprintOpeningType.DOOR, 12, 36).getOrThrow()
        val winB = bpRepo.addOpening(wallB.id, BlueprintOpeningType.WINDOW, 60, 36).getOrThrow()
        val doorC = bpRepo.addOpening(wallC.id, BlueprintOpeningType.DOOR, 12, 36).getOrThrow()

        // Self-connection rejected
        val selfErr = connRepo.connectDoors(doorA1.id, doorA1.id)
        assertEquals(DoorConnectionErrorCode.SELF_CONNECTION, (selfErr.exceptionOrNull() as DoorConnectionValidationException).code)

        // Window rejected on either or both sides
        val winErr1 = connRepo.connectDoors(winA.id, doorB.id)
        assertEquals(DoorConnectionErrorCode.OPENING_NOT_DOOR, (winErr1.exceptionOrNull() as DoorConnectionValidationException).code)
        val winErr2 = connRepo.connectDoors(doorA1.id, winB.id)
        assertEquals(DoorConnectionErrorCode.OPENING_NOT_DOOR, (winErr2.exceptionOrNull() as DoorConnectionValidationException).code)
        val winErr3 = connRepo.connectDoors(winA.id, winB.id)
        assertEquals(DoorConnectionErrorCode.OPENING_NOT_DOOR, (winErr3.exceptionOrNull() as DoorConnectionValidationException).code)

        // Same-room doors rejected
        val sameRoomErr = connRepo.connectDoors(doorA1.id, doorA2.id)
        assertEquals(DoorConnectionErrorCode.SAME_ROOM, (sameRoomErr.exceptionOrNull() as DoorConnectionValidationException).code)

        // Missing opening rejected
        val missingErr = connRepo.connectDoors(doorA1.id, "missing_door")
        assertEquals(DoorConnectionErrorCode.OPENING_NOT_FOUND, (missingErr.exceptionOrNull() as DoorConnectionValidationException).code)

        // Valid connection canonicalizes ordering (openingAId < openingBId)
        val connAB = connRepo.connectDoors(doorB.id, doorA1.id).getOrThrow()
        assertTrue(connAB.openingAId < connAB.openingBId)
        assertEquals(setOf(doorA1.id, doorB.id), setOf(connAB.openingAId, connAB.openingBId))

        // Duplicate (same order or reversed) rejected
        val dupErr1 = connRepo.connectDoors(doorA1.id, doorB.id)
        assertEquals(DoorConnectionErrorCode.DUPLICATE_CONNECTION, (dupErr1.exceptionOrNull() as DoorConnectionValidationException).code)
        val dupErr2 = connRepo.connectDoors(doorB.id, doorA1.id)
        assertEquals(DoorConnectionErrorCode.DUPLICATE_CONNECTION, (dupErr2.exceptionOrNull() as DoorConnectionValidationException).code)

        // Conflicting 3rd door rejected
        val conflictErr = connRepo.connectDoors(doorA1.id, doorC.id)
        assertEquals(DoorConnectionErrorCode.DOOR_ALREADY_CONNECTED, (conflictErr.exceptionOrNull() as DoorConnectionValidationException).code)

        // Changing a connected door into a window is blocked until disconnected
        val convertToWindow = bpRepo.updateOpening(doorA1.id, BlueprintOpeningType.WINDOW, 12, 36)
        assertTrue(convertToWindow.isFailure)

        // Bidirectional neighbor queries work from both room perspectives
        val fromA = connRepo.getConnectionsForRoomOnce(roomA.roomId).single()
        assertEquals(doorA1.id, fromA.localOpeningId)
        assertEquals(doorB.id, fromA.neighborOpeningId)
        assertEquals(roomB.roomId, fromA.neighborRoomId)
        assertEquals("Kitchen", fromA.neighborRoomName)
        assertTrue(fromA.isNeighborActive)

        val fromB = connRepo.getConnectionsForRoomOnce(roomB.roomId).single()
        assertEquals(doorB.id, fromB.localOpeningId)
        assertEquals(doorA1.id, fromB.neighborOpeningId)
        assertEquals(roomA.roomId, fromB.neighborRoomId)
        assertEquals("Atrium", fromB.neighborRoomName)

        // Soft-deleting neighboring room hides it from active neighbor queries while keeping DB link
        mpRepo.softDeleteRoom(roomB.roomId).getOrThrow()
        assertTrue(connRepo.getConnectionsForRoomOnce(roomA.roomId).isEmpty())
        val rawIncludeInactive = connRepo.getConnectionsForRoomOnce(roomA.roomId, includeInactiveNeighbors = true).single()
        assertFalse(rawIncludeInactive.isNeighborActive)
        mpRepo.restoreRoom(roomB.roomId).getOrThrow()
        assertEquals(1, connRepo.getConnectionsForRoomOnce(roomA.roomId).size)

        // Unrelated snapshot restore on roomA that keeps doorA1 MUST preserve connAB!
        val snapshotA = bpRepo.loadBlueprint(roomA.roomId).getOrThrow()
        bpRepo.restoreBlueprintSnapshot(snapshotA).getOrThrow()
        assertNotNull(connRepo.getConnectionById(connAB.id))

        // Connecting doorA2 -> doorC creates a second independent connection
        val connAC = connRepo.connectDoors(doorA2.id, doorC.id).getOrThrow()
        assertEquals(2, connRepo.getConnectionsForRoomOnce(roomA.roomId).size)

        // Permanently deleting roomB (which has a wall with doorB) succeeds cleanly,
        // removes connAB, and leaves connAC completely intact!
        assertTrue(mpRepo.permanentlyDeleteRoom(roomB.roomId).getOrThrow())
        assertNull(connRepo.getConnectionById(connAB.id))
        assertNotNull(connRepo.getConnectionById(connAC.id))
        assertEquals(listOf(connAC.id), connRepo.getConnectionsForRoomOnce(roomA.roomId).map { it.connectionId })

        // Deleting doorC directly removes connAC without deleting doorA2
        assertTrue(bpRepo.deleteOpening(doorC.id).getOrThrow())
        assertNull(connRepo.getConnectionById(connAC.id))
        assertNotNull(bpRepo.loadBlueprint(roomA.roomId).getOrThrow().openingById(doorA2.id))
    }

    @Test
    fun v12_05_confirmedWallDeletionCleansUpDoorConnectionsWithoutAffectingSiblings() = runBlocking {
        val (dbName, _) = createTempDbName("test_v12_wall_delete_door_conn")
        val db = openMigratedDb(dbName)
        val bpRepo = MemoryPalaceBlueprintRepository(db.memoryPalaceDao(), db.memoryPalaceBlueprintDao())
        val connRepo = MemoryPalaceDoorConnectionRepository(
            db.memoryPalaceDao(),
            db.memoryPalaceBlueprintDao(),
            db.memoryPalaceDoorConnectionDao()
        )

        val room1 = bpRepo.createRoomWithBlueprint("R1", 12, 10).getOrThrow()
        val room2 = bpRepo.createRoomWithBlueprint("R2", 12, 10).getOrThrow()
        val wall1a = bpRepo.addWall(room1.roomId, BlueprintGridPoint(0, 0), BlueprintGridPoint(10, 0)).getOrThrow()
        val wall1b = bpRepo.addWall(room1.roomId, BlueprintGridPoint(0, 10), BlueprintGridPoint(10, 10)).getOrThrow()
        val wall2 = bpRepo.addWall(room2.roomId, BlueprintGridPoint(0, 0), BlueprintGridPoint(10, 0)).getOrThrow()

        val door1a = bpRepo.addOpening(wall1a.id, BlueprintOpeningType.DOOR, 12, 36).getOrThrow()
        val door1b = bpRepo.addOpening(wall1b.id, BlueprintOpeningType.DOOR, 12, 36).getOrThrow()
        val door2a = bpRepo.addOpening(wall2.id, BlueprintOpeningType.DOOR, 12, 36).getOrThrow()
        val door2b = bpRepo.addOpening(wall2.id, BlueprintOpeningType.DOOR, 60, 36).getOrThrow()

        val conn1 = connRepo.connectDoors(door1a.id, door2a.id).getOrThrow()
        val conn2 = connRepo.connectDoors(door1b.id, door2b.id).getOrThrow()

        // Unconfirmed wall delete is blocked and preserves both connections
        val blocked = bpRepo.deleteWall(wall1a.id, confirmDeleteOpenings = false)
        assertEquals(
            BlueprintValidationErrorCode.WALL_HAS_OPENINGS_CONFIRM_REQUIRED,
            (blocked.exceptionOrNull() as BlueprintValidationException).code
        )
        assertEquals(2, connRepo.getAllConnectionsOnce().size)

        // Confirmed delete of wall1a removes conn1 only; conn2 and door2a remain intact
        bpRepo.deleteWall(wall1a.id, confirmDeleteOpenings = true).getOrThrow()
        assertNull(connRepo.getConnectionById(conn1.id))
        assertNotNull(connRepo.getConnectionById(conn2.id))
        assertNotNull(bpRepo.loadBlueprint(room2.roomId).getOrThrow().openingById(door2a.id))
    }
}
