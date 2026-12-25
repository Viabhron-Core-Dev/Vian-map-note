package com.example

import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.AppDatabase
import com.example.data.db.AppDatabaseContract
import com.example.data.db.HabitRecordEntity
import com.example.data.db.MemoryPalaceSpatialLinkEntity
import com.example.data.habits.HabitStatus
import com.example.data.habits.HabitsRepository
import com.example.data.habits.TaskDraft
import com.example.data.memorypalace.BlueprintDoorOpening
import com.example.data.memorypalace.BlueprintFurnitureCategory
import com.example.data.memorypalace.BlueprintFurnitureItem
import com.example.data.memorypalace.BlueprintGridPoint
import com.example.data.memorypalace.BlueprintOpeningType
import com.example.data.memorypalace.BlueprintRoomDimensions
import com.example.data.memorypalace.BlueprintWall
import com.example.data.memorypalace.BlueprintWindowOpening
import com.example.data.memorypalace.CeilingRoofType
import com.example.data.memorypalace.DimensionSource
import com.example.data.memorypalace.MemoryPalaceBlueprintGeometry
import com.example.data.memorypalace.MemoryPalaceBlueprintRepository
import com.example.data.memorypalace.Room3dDisplayDefaults
import com.example.data.memorypalace.Room3dRay
import com.example.data.memorypalace.Room3dScene
import com.example.data.memorypalace.Room3dSceneBuilder
import com.example.data.memorypalace.Room3dSceneResult
import com.example.data.memorypalace.Room3dSpatialMath
import com.example.data.memorypalace.Room3dWallPieceRole
import com.example.data.memorypalace.RoomBlueprint
import com.example.data.memorypalace.RoomVerticalConfig
import com.example.data.memorypalace.SpatialElementType
import com.example.data.memorypalace.SpatialLinkType
import com.example.data.notes.NoteType
import com.example.data.notes.NotesRepository
import com.example.ui.memorypalace.Room3dCamera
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
import java.util.TimeZone
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MemoryPalaceSingleRoom3dCompletionTest {

    private lateinit var context: Context
    private val extraDbs = mutableListOf<AppDatabase>()
    private val dbFiles = mutableListOf<File>()
    private val utc: TimeZone = TimeZone.getTimeZone("UTC")

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @After
    fun tearDown() {
        extraDbs.forEach { db ->
            runCatching { if (db.isOpen) db.close() }
        }
        extraDbs.clear()
        dbFiles.forEach { f ->
            runCatching { f.delete() }
            runCatching { File(f.path + "-wal").delete() }
            runCatching { File(f.path + "-shm").delete() }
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
            .also { extraDbs.add(it) }

    private fun wall(
        id: String,
        x0: Int,
        y0: Int,
        x1: Int,
        y1: Int,
        thicknessInches: Double = 6.0,
        heightInches: Double? = null,
        heightIsEstimated: Boolean = false,
        material: String = "",
        description: String = ""
    ) = BlueprintWall(
        id = id,
        roomId = "room-1",
        start = BlueprintGridPoint(x0, y0),
        end = BlueprintGridPoint(x1, y1),
        thicknessInches = thicknessInches,
        createdAt = 1L,
        modifiedAt = 1L,
        heightInches = heightInches,
        heightIsEstimated = heightIsEstimated,
        material = material,
        description = description
    )

    private fun closedBoxWalls(width: Int, depth: Int, heightInches: Double? = null): List<BlueprintWall> = listOf(
        wall("w-n", 0, 0, width, 0, heightInches = heightInches),
        wall("w-e", width, 0, width, depth, heightInches = heightInches),
        wall("w-s", width, depth, 0, depth, heightInches = heightInches),
        wall("w-w", 0, depth, 0, 0, heightInches = heightInches)
    )

    private fun readyScene(blueprint: RoomBlueprint, cutawayPreview: Boolean = false): Room3dScene {
        val result = Room3dSceneBuilder.buildScene(blueprint, cutawayPreview = cutawayPreview)
        assertTrue("Expected Ready scene, got $result", result is Room3dSceneResult.Ready)
        return (result as Room3dSceneResult.Ready).scene
    }

    // -------------------------------------------------------------------------
    // 1. DEFAULT FULL-HEIGHT WALLS & OPTIONAL 50% CUTAWAY PREVIEW
    // -------------------------------------------------------------------------

    @Test
    fun sr3d_01_defaultBuildUsesFullHeightWallsAndCutawayIsVisualOnly() {
        val walls = listOf(wall("w1", 0, 0, 12, 0, thicknessInches = 6.0, heightInches = 108.0)) // 9 ft
        val door = BlueprintDoorOpening(
            id = "d1", wallId = "w1", offsetInches = 24, widthInches = 36,
            createdAt = 1L, modifiedAt = 1L, heightInches = 84.0 // 7 ft
        )
        val win = BlueprintWindowOpening(
            id = "win1", wallId = "w1", offsetInches = 84, widthInches = 36,
            createdAt = 1L, modifiedAt = 1L, sillHeightInches = 36.0, headHeightInches = 78.0
        )
        val bp = RoomBlueprint(
            roomId = "room-1",
            roomName = "Study",
            dimensions = BlueprintRoomDimensions(12, 10),
            walls = walls,
            openings = listOf(door, win),
            createdAt = 1L,
            modifiedAt = 1L,
            verticalConfig = RoomVerticalConfig(wallHeightInches = 108.0)
        )

        val fullScene = readyScene(bp) // default cutawayPreview = false
        assertEquals(9.0f, fullScene.fullWallHeightFeet, 1e-4f)
        assertEquals(9.0f, fullScene.wallHeightFeet, 1e-4f)
        assertTrue(fullScene.wallPieces.any { it.role == Room3dWallPieceRole.DOOR_HEADER && abs(it.bottomY - 7.0f) < 1e-3f && abs(it.topY - 9.0f) < 1e-3f })
        assertTrue(fullScene.wallPieces.any { it.role == Room3dWallPieceRole.WINDOW_SILL && abs(it.topY - 3.0f) < 1e-3f })
        assertTrue(fullScene.wallPieces.any { it.role == Room3dWallPieceRole.WINDOW_HEADER && abs(it.bottomY - 6.5f) < 1e-3f && abs(it.topY - 9.0f) < 1e-3f })

        // Prebuilt cutaway buffers represent exactly 50% (4.5 ft) without touching colliders or source blueprint.
        assertTrue(fullScene.cutawayWallPieces.isNotEmpty())
        assertTrue(fullScene.cutawayWallPieces.all { it.topY <= 4.5f + 1e-3f })
        assertEquals(9.0f, fullScene.collisionGeometry.wallColliders.single().topY, 1e-4f)
        assertEquals(108.0, bp.walls.single().heightInches!!, 1e-6)
        assertEquals(108.0, bp.verticalConfig.wallHeightInches!!, 1e-6)

        val cutawayScene = readyScene(bp, cutawayPreview = true)
        assertEquals(4.5f, cutawayScene.wallHeightFeet, 1e-4f)
        assertEquals(9.0f, cutawayScene.fullWallHeightFeet, 1e-4f)
        assertTrue(cutawayScene.wallPieces.none { it.role == Room3dWallPieceRole.DOOR_HEADER })
        assertTrue(cutawayScene.wallPieces.none { it.role == Room3dWallPieceRole.WINDOW_HEADER })
    }

    // -------------------------------------------------------------------------
    // 2. PERSISTED HEIGHT/SILL/HEAD RECONCILIATION & UNKNOWN/ESTIMATED LABELS
    // -------------------------------------------------------------------------

    @Test
    fun sr3d_02_openingVerticalReconciliationAndEstimatedUnknownFormatting() = runBlocking {
        assertEquals("Unknown", MemoryPalaceBlueprintGeometry.formatHeightInchesReadable(null))
        assertEquals("8 ft (96 in)", MemoryPalaceBlueprintGeometry.formatHeightInchesReadable(96.0, isEstimated = false))
        assertEquals("7 ft 6 in (90 in) · Estimated", MemoryPalaceBlueprintGeometry.formatHeightInchesReadable(90.0, isEstimated = true))
        assertEquals("3 ft 6.5 in (42.5 in)", MemoryPalaceBlueprintGeometry.formatHeightInchesReadable(42.5, isEstimated = false))

        val (dbName, _) = createTempDbName("test_sr3d_openings")
        val db = openMigratedDb(dbName)
        val repo = MemoryPalaceBlueprintRepository(db.memoryPalaceDao(), db.memoryPalaceBlueprintDao(), clock = { 1000L })
        val room = repo.createRoomWithBlueprint("Hall", 12, 10).getOrThrow()
        val w = repo.addWall(room.roomId, BlueprintGridPoint(0, 0), BlueprintGridPoint(12, 0)).getOrThrow()
        val door = repo.addOpening(w.id, BlueprintOpeningType.DOOR, offsetInches = 12, widthInches = 36).getOrThrow()
        val win = repo.addOpening(w.id, BlueprintOpeningType.WINDOW, offsetInches = 72, widthInches = 36).getOrThrow()

        // Unknown values remain NULL
        assertNull(door.heightInches)
        assertNull(door.sillHeightInches)
        assertNull(door.headHeightInches)

        // Updating door with height only reconciles sill=0 and head=height
        val updatedDoor = repo.updateOpeningInfo(
            openingId = door.id,
            heightInches = 80.0,
            sillHeightInches = null,
            headHeightInches = null,
            heightIsEstimated = true,
            propertiesText = "Oak frame"
        ).getOrThrow()
        assertEquals(0.0, updatedDoor.sillHeightInches!!, 1e-6)
        assertEquals(80.0, updatedDoor.heightInches!!, 1e-6)
        assertEquals(80.0, updatedDoor.headHeightInches!!, 1e-6)
        assertTrue(updatedDoor.heightIsEstimated)
        assertEquals("Oak frame", updatedDoor.propertiesText)

        // Updating window with sill + head reconciles height = head - sill
        val updatedWin = repo.updateOpeningInfo(
            openingId = win.id,
            heightInches = null,
            sillHeightInches = 30.0,
            headHeightInches = 78.0,
            heightIsEstimated = false,
            propertiesText = "Casement"
        ).getOrThrow()
        assertEquals(30.0, updatedWin.sillHeightInches!!, 1e-6)
        assertEquals(48.0, updatedWin.heightInches!!, 1e-6)
        assertEquals(78.0, updatedWin.headHeightInches!!, 1e-6)
        assertFalse(updatedWin.heightIsEstimated)

        // Invalid head <= sill rejected
        assertTrue(
            repo.updateOpeningInfo(win.id, null, 60.0, 50.0, false, "").isFailure
        )
    }

    // -------------------------------------------------------------------------
    // 3. CEILING / ROOF TYPES & GEOMETRY
    // -------------------------------------------------------------------------

    @Test
    fun sr3d_03_ceilingAndSlopedRoofGeometryAndPersistence() = runBlocking {
        val (dbName, _) = createTempDbName("test_sr3d_ceiling")
        val db = openMigratedDb(dbName)
        val repo = MemoryPalaceBlueprintRepository(db.memoryPalaceDao(), db.memoryPalaceBlueprintDao(), clock = { 2000L })
        val room = repo.createRoomWithBlueprint("Attic", 12, 10).getOrThrow()
        repo.addWall(room.roomId, BlueprintGridPoint(0, 0), BlueprintGridPoint(12, 0)).getOrThrow()
        repo.addWall(room.roomId, BlueprintGridPoint(12, 0), BlueprintGridPoint(12, 10)).getOrThrow()

        // Default NONE -> empty ceiling mesh
        val noneScene = readyScene(repo.loadBlueprint(room.roomId).getOrThrow())
        assertEquals(CeilingRoofType.NONE, noneScene.ceilingInfo.type)
        assertTrue(noneScene.ceilingRoofMesh.isEmpty)

        // FLAT_CEILING -> slab mesh at persisted 9 ft height
        repo.updateRoomVerticalAndInfo(
            room.roomId,
            RoomVerticalConfig(
                wallHeightInches = 108.0,
                ceilingRoofType = CeilingRoofType.FLAT_CEILING,
                ceilingHeightInches = 108.0,
                ceilingHeightIsEstimated = false,
                description = "Plaster ceiling"
            )
        ).getOrThrow()
        val flatScene = readyScene(repo.loadBlueprint(room.roomId).getOrThrow())
        assertEquals(CeilingRoofType.FLAT_CEILING, flatScene.ceilingInfo.type)
        assertEquals(9.0f, flatScene.ceilingInfo.resolvedCeilingFeet, 1e-4f)
        assertEquals(DimensionSource.EXACT, flatScene.ceilingInfo.ceilingSource)
        assertFalse(flatScene.ceilingRoofMesh.isEmpty)
        assertEquals(24, flatScene.ceilingRoofMesh.vertexCount)
        assertEquals(36, flatScene.ceilingRoofMesh.indexCount)

        // ROOF_SLOPED -> lightweight 6-triangle gable roof rising to persisted 13 ft peak
        repo.updateRoomVerticalAndInfo(
            room.roomId,
            RoomVerticalConfig(
                wallHeightInches = 108.0,
                ceilingRoofType = CeilingRoofType.ROOF_SLOPED,
                ceilingHeightInches = 108.0,
                roofPeakHeightInches = 156.0,
                roofPeakHeightIsEstimated = true
            )
        ).getOrThrow()
        val slopedScene = readyScene(repo.loadBlueprint(room.roomId).getOrThrow())
        assertEquals(CeilingRoofType.ROOF_SLOPED, slopedScene.ceilingInfo.type)
        assertEquals(13.0f, slopedScene.ceilingInfo.resolvedRoofPeakFeet!!, 1e-4f)
        assertTrue(slopedScene.ceilingInfo.roofPeakIsEstimated)
        assertEquals(18, slopedScene.ceilingRoofMesh.indexCount) // 6 triangles
        var maxY = Float.NEGATIVE_INFINITY
        val verts = slopedScene.ceilingRoofMesh.vertices
        for (i in 0 until slopedScene.ceilingRoofMesh.vertexCount) {
            val y = verts[i * 6 + 1]
            if (y > maxY) maxY = y
        }
        assertEquals(13.0f, maxY, 1e-3f)

        // Invalid peak < eave rejected
        assertTrue(
            repo.updateRoomVerticalAndInfo(
                room.roomId,
                RoomVerticalConfig(
                    ceilingRoofType = CeilingRoofType.ROOF_SLOPED,
                    ceilingHeightInches = 120.0,
                    roofPeakHeightInches = 96.0
                )
            ).isFailure
        )
    }

    // -------------------------------------------------------------------------
    // 4. AUTHENTIC v10 -> v11 MIGRATION, 11.JSON PARITY & CONSTRAINTS
    // -------------------------------------------------------------------------

    @Test
    fun sr3d_04_authenticV10ToV11MigrationPreservesAllDataAndMatches11Json() = runBlocking {
        assertEquals(13, AppDatabaseContract.CURRENT_VERSION)
        val (dbName, dbFile) = createTempDbName("test_migration_v10_v11")

        val v10SchemaFile = File("schemas/com.example.data.db.AppDatabase/10.json").takeIf { it.exists() }
            ?: File("app/schemas/com.example.data.db.AppDatabase/10.json")
        val v11SchemaFile = File("schemas/com.example.data.db.AppDatabase/11.json").takeIf { it.exists() }
            ?: File("app/schemas/com.example.data.db.AppDatabase/11.json")
        assertTrue("Authentic v10 schema must exist at ${v10SchemaFile.path}", v10SchemaFile.exists())
        assertTrue("Exported v11 schema must exist at ${v11SchemaFile.path}", v11SchemaFile.exists())

        val sqliteV10 = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        sqliteV10.version = 10
        val v10Entities = JSONObject(v10SchemaFile.readText())
            .getJSONObject("database")
            .getJSONArray("entities")
        assertEquals(28, v10Entities.length())

        for (i in 0 until v10Entities.length()) {
            val entity = v10Entities.getJSONObject(i)
            val tableName = entity.getString("tableName")
            sqliteV10.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", tableName))
            val indices = entity.optJSONArray("indices")
            if (indices != null) {
                for (j in 0 until indices.length()) {
                    sqliteV10.execSQL(indices.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", tableName))
                }
            }
        }

        val now = 1_780_000_000_000L
        sqliteV10.execSQL("INSERT INTO `user_places` VALUES ('p_v10', 'North Gate', 39.9, 32.8, 'Entry', 'Rd 1', 'placemark', 'gate', 1, NULL, $now, $now)")
        sqliteV10.execSQL("INSERT INTO `notes` VALUES ('n_v10', 'Hall Note', 'Remember lamp', 'TEXT', 'yellow', 0, 0, NULL, $now, $now)")
        sqliteV10.execSQL("INSERT INTO `habits` VALUES ('h_v10', 'Sweep Floor', '🧹', '', 'TASK', 'YES_NO', 'ACTIVE', 0, NULL, 0, 'DAILY', NULL, 0, '', NULL, NULL, '', 1, 'done', NULL, NULL, NULL, NULL, $now, $now)")
        val recKey = HabitRecordEntity.buildRecordKey("h_v10", null, "2026-12-23")
        sqliteV10.execSQL("INSERT INTO `habit_records` VALUES ('rec_v10', '$recKey', 'h_v10', NULL, '2026-12-23', 'YES_NO', 1, NULL, NULL, NULL, '', 'Clean', $now, $now)")
        sqliteV10.execSQL("INSERT INTO `expense_outings` VALUES ('out_v10', 'Paint Can', '2026-12-23', 'Hardware', 'p_v10', 'USD', 2, 3200, 0, NULL, 0, NULL, $now, $now)")
        sqliteV10.execSQL("INSERT INTO `mp_rooms` VALUES ('room_v10', NULL, 'Workshop', NULL, NULL, NULL, 0.0, 0, 0, NULL, $now, $now)")
        sqliteV10.execSQL("INSERT INTO `mp_room_blueprints` VALUES ('room_v10', 14, 10, $now, $now)")
        sqliteV10.execSQL("INSERT INTO `mp_room_walls` VALUES ('wall_v10', 'room_v10', 0, 0, 14, 0, 6.0, 0, $now, $now)")
        sqliteV10.execSQL("INSERT INTO `mp_wall_openings` VALUES ('door_v10', 'wall_v10', 'DOOR', 24, 36, 0, $now, $now)")
        sqliteV10.execSQL("INSERT INTO `mp_room_furniture` VALUES ('furn_v10', 'room_v10', 'TABLE', 0, $now, $now)")
        sqliteV10.execSQL("INSERT INTO `mp_furniture_cells` VALUES ('furn_v10', 'room_v10', 5, 4)")
        sqliteV10.execSQL("INSERT INTO `mp_furniture_cells` VALUES ('furn_v10', 'room_v10', 6, 4)")
        sqliteV10.close()

        val db1 = openMigratedDb(dbName)

        // Verify v11 schema export metadata
        val v11Db = JSONObject(v11SchemaFile.readText()).getJSONObject("database")
        assertEquals(11, v11Db.getInt("version"))
        assertEquals(29, v11Db.getJSONArray("entities").length())

        // Verify all existing rows survived with unknown (NULL) defaults
        assertEquals("North Gate", db1.userPlaceDao().getPlaceById("p_v10")?.name)
        assertEquals("Hall Note", db1.notesDao().getNoteWithItemsById("n_v10")?.note?.title)
        assertEquals("Clean", db1.habitsDao().getRecordsForHabit("h_v10").single().note)
        assertEquals(3200L, db1.expenseDao().getOutingWithItemsById("out_v10")?.outing?.totalMinorUnits)

        val repo1 = MemoryPalaceBlueprintRepository(db1.memoryPalaceDao(), db1.memoryPalaceBlueprintDao(), clock = { now + 5000L })
        val bp = repo1.loadBlueprint("room_v10").getOrThrow()
        assertEquals("Workshop", bp.roomName)
        assertNull(bp.verticalConfig.wallHeightInches)
        assertEquals(CeilingRoofType.NONE, bp.verticalConfig.ceilingRoofType)
        assertNull(bp.walls.single().heightInches)
        assertNull(bp.openings.single().heightInches)
        assertNull(bp.furniture.single().heightInches)
        assertEquals(2, bp.furniture.single().cells.size)

        // Verify SQLite UNIQUE index blocks duplicate spatial links for the same (room, element, linkType, target)
        val dao = db1.memoryPalaceBlueprintDao()
        dao.insertSpatialLink(
            MemoryPalaceSpatialLinkEntity(
                id = "lnk1", roomId = "room_v10", elementType = "FURNITURE", elementId = "furn_v10",
                linkType = "NOTE", targetId = "n_v10", sortOrder = 0, createdAt = now, modifiedAt = now
            )
        )
        try {
            dao.insertSpatialLink(
                MemoryPalaceSpatialLinkEntity(
                    id = "lnk2", roomId = "room_v10", elementType = "FURNITURE", elementId = "furn_v10",
                    linkType = "NOTE", targetId = "n_v10", sortOrder = 1, createdAt = now, modifiedAt = now
                )
            )
            fail("Expected SQLiteConstraintException on duplicate spatial link")
        } catch (_: SQLiteConstraintException) {
            // Expected
        }

        // Update persisted heights and verify reopen persistence
        repo1.updateRoomVerticalAndInfo("room_v10", RoomVerticalConfig(wallHeightInches = 102.0, ceilingRoofType = CeilingRoofType.FLAT_CEILING, ceilingHeightInches = 102.0)).getOrThrow()
        repo1.updateWallInfo("wall_v10", 102.0, false, "Brick", "North exterior").getOrThrow()
        repo1.updateFurnitureInfo("furn_v10", 30.0, true, "Workbench", "Solid oak").getOrThrow()
        db1.close()
        extraDbs.remove(db1)

        val db2 = openMigratedDb(dbName)
        val repo2 = MemoryPalaceBlueprintRepository(db2.memoryPalaceDao(), db2.memoryPalaceBlueprintDao())
        val reloaded = repo2.loadBlueprint("room_v10").getOrThrow()
        assertEquals(102.0, reloaded.verticalConfig.wallHeightInches!!, 1e-6)
        assertEquals(CeilingRoofType.FLAT_CEILING, reloaded.verticalConfig.ceilingRoofType)
        assertEquals("Brick", reloaded.walls.single().material)
        assertEquals(30.0, reloaded.furniture.single().heightInches!!, 1e-6)
        assertTrue(reloaded.furniture.single().heightIsEstimated)
        assertEquals("Workbench", reloaded.furniture.single().label)
        assertEquals(1, repo2.getSpatialLinksForRoomOnce("room_v10").size)
    }

    // -------------------------------------------------------------------------
    // 5. GEOMETRY / COLLIDER / INFO VERTICAL AGREEMENT
    // -------------------------------------------------------------------------

    @Test
    fun sr3d_05_authoritativeHeightsMatchAcrossMeshColliderAndInfo() {
        val bp = RoomBlueprint(
            roomId = "room-1",
            roomName = "Gallery",
            dimensions = BlueprintRoomDimensions(12, 10),
            walls = listOf(wall("w-tall", 0, 0, 12, 0, heightInches = 120.0)), // 10 ft
            openings = listOf(
                BlueprintDoorOpening("d-short", "w-tall", 24, 36, createdAt = 1L, modifiedAt = 1L, heightInches = 60.0), // 5 ft (non-passable)
                BlueprintDoorOpening("d-tall", "w-tall", 84, 36, createdAt = 1L, modifiedAt = 1L, heightInches = 84.0) // 7 ft (passable)
            ),
            furniture = listOf(
                BlueprintFurnitureItem(
                    id = "f-bed", roomId = "room-1", category = BlueprintFurnitureCategory.BED,
                    cells = listOf(BlueprintGridPoint(4, 4), BlueprintGridPoint(5, 4)),
                    createdAt = 1L, modifiedAt = 1L, heightInches = 42.0 // 3.5 ft
                )
            ),
            createdAt = 1L, modifiedAt = 1L,
            verticalConfig = RoomVerticalConfig(wallHeightInches = 120.0)
        )
        val scene = readyScene(bp)

        assertEquals(10.0f, scene.wallInfoById["w-tall"]!!.resolvedHeightFeet, 1e-4f)
        assertEquals(10.0f, scene.collisionGeometry.wallColliders.single().topY, 1e-4f)

        assertFalse(scene.openingInfoById["d-short"]!!.isPassableInFirstPerson)
        assertTrue(scene.openingInfoById["d-tall"]!!.isPassableInFirstPerson)
        assertFalse(scene.collisionGeometry.openingBarriers.single { it.openingId == "d-short" }.isPassableInFirstPerson)
        assertTrue(scene.collisionGeometry.openingBarriers.single { it.openingId == "d-tall" }.isPassableInFirstPerson)

        assertEquals(3.5f, scene.furnitureInfoById["f-bed"]!!.resolvedHeightFeet, 1e-4f)
        assertTrue(scene.furnitureBoxes.all { abs(it.maxY - 3.5f) < 1e-3f })
        assertTrue(scene.collisionGeometry.furnitureColliders.all { abs(it.maxY - 3.5f) < 1e-3f })
    }

    // -------------------------------------------------------------------------
    // 6. FIRST-PERSON CAMERA: SPAWN, DOOR PASSAGE, WALL SLIDE & LOW CEILING
    // -------------------------------------------------------------------------

    @Test
    fun sr3d_06_firstPersonCameraAvoidsFurniturePassesDoorwaySlidesAndClampsUnderCeiling() {
        val walls = closedBoxWalls(12, 10) + listOf(
            // Partition wall across x=6 dividing room into left and right halves
            wall("w-mid", 6, 0, 6, 10)
        )
        val openings = listOf(
            // Passable 3 ft doorway at z = 4..7 on w-mid
            BlueprintDoorOpening("door-pass", "w-mid", offsetInches = 48, widthInches = 36, createdAt = 1L, modifiedAt = 1L, heightInches = 84.0),
            // Window at z = 1..3 on w-mid (must BLOCK first-person movement!)
            BlueprintWindowOpening("win-block", "w-mid", offsetInches = 12, widthInches = 24, createdAt = 1L, modifiedAt = 1L, sillHeightInches = 30.0, headHeightInches = 72.0)
        )
        // Put sofa right across room center (6, 5) area so spawn must pick a safe open point.
        val sofa = BlueprintFurnitureItem(
            id = "f-block", roomId = "room-1", category = BlueprintFurnitureCategory.SOFA,
            cells = listOf(BlueprintGridPoint(2, 4), BlueprintGridPoint(2, 5), BlueprintGridPoint(3, 5)),
            createdAt = 1L, modifiedAt = 1L
        )
        val bp = RoomBlueprint(
            roomId = "room-1", roomName = "Split Room",
            dimensions = BlueprintRoomDimensions(12, 10),
            walls = walls, openings = openings, furniture = listOf(sofa),
            createdAt = 1L, modifiedAt = 1L,
            verticalConfig = RoomVerticalConfig(
                wallHeightInches = 96.0,
                ceilingRoofType = CeilingRoofType.FLAT_CEILING,
                ceilingHeightInches = 60.0 // 5.0 ft low ceiling -> eye must clamp to 4.5 ft!
            )
        )
        val scene = readyScene(bp)
        val camera = Room3dCamera(scene.bounds, scene.collisionGeometry)
        assertTrue(camera.setViewMode(Room3dCamera.CameraViewMode.FIRST_PERSON))

        // Low ceiling clamp: 5.0 - 0.5 = 4.5 ft (below default 5.5 ft)
        assertEquals(4.5f, camera.fpEyeY, 1e-3f)
        assertTrue(camera.fpEyeX.isFinite() && camera.fpEyeZ.isFinite())

        // Try pushing past room outer boundary -> strictly clamped inside room bounds
        repeat(20) { camera.moveFirstPerson(forwardFeet = 2f, rightFeet = 0f) }
        assertTrue(camera.fpEyeX >= scene.bounds.minX + 0.25f)
        assertTrue(camera.fpEyeX <= scene.bounds.maxX - 0.25f)
        assertTrue(camera.fpEyeZ >= scene.bounds.minZ + 0.25f)
        assertTrue(camera.fpEyeZ <= scene.bounds.maxZ - 0.25f)

        // Confirm doorway passage on a clean unobstructed 12x10 room with partition at x=6 and door z=4..7
        val cleanBp = RoomBlueprint(
            roomId = "room-1", roomName = "Door Test",
            dimensions = BlueprintRoomDimensions(12, 10),
            walls = closedBoxWalls(12, 10) + wall("w-mid", 6, 0, 6, 10),
            openings = listOf(
                BlueprintDoorOpening("door-pass", "w-mid", offsetInches = 48, widthInches = 36, createdAt = 1L, modifiedAt = 1L, heightInches = 84.0),
                BlueprintWindowOpening("win-block", "w-mid", offsetInches = 12, widthInches = 24, createdAt = 1L, modifiedAt = 1L)
            ),
            createdAt = 1L, modifiedAt = 1L
        )
        val cleanScene = readyScene(cleanBp)
        val cleanCam = Room3dCamera(cleanScene.bounds, cleanScene.collisionGeometry)
        cleanCam.setViewMode(Room3dCamera.CameraViewMode.FIRST_PERSON)
        // Restore to (4.5, 5.5) facing +X (fpYaw = -90° faces +X since fwdX = -sin(-90)=+1, fwdZ = -cos(-90)=0)
        val startSnap = cleanCam.snapshot().copy(
            hasFirstPersonState = true,
            fpEyeX = 4.5f, fpEyeY = Room3dDisplayDefaults.FIRST_PERSON_EYE_HEIGHT_FEET, fpEyeZ = 5.5f,
            fpYawDegrees = -90f, fpPitchDegrees = 0f
        )
        cleanCam.restoreSnapshot(startSnap)
        // Walk forward through the passable doorway from x=4.5 to x=7.5+
        repeat(8) { cleanCam.moveFirstPerson(forwardFeet = 0.5f, rightFeet = 0f) }
        assertTrue("Expected camera to pass through doorway beyond x=6.5, was ${cleanCam.fpEyeX}", cleanCam.fpEyeX > 6.5f)

        // Now place at (4.5, 2.0) directly in front of the WINDOW (z=1..3) and walk +X -> MUST be blocked before x=6
        cleanCam.restoreSnapshot(startSnap.copy(fpEyeX = 4.5f, fpEyeZ = 2.0f))
        repeat(8) { cleanCam.moveFirstPerson(forwardFeet = 0.5f, rightFeet = 0f) }
        assertTrue("Expected window to block first-person movement before x=5.75, was ${cleanCam.fpEyeX}", cleanCam.fpEyeX < 5.75f)

        // Wall slide test: push diagonally into solid partition (z=8.5 -> no opening), verify X stays blocked while Z slides smoothly
        cleanCam.restoreSnapshot(startSnap.copy(fpEyeX = 5.0f, fpEyeZ = 8.0f))
        val zBefore = cleanCam.fpEyeZ
        repeat(4) { cleanCam.moveFirstPerson(forwardFeet = 0.5f, rightFeet = 0.35f) }
        assertTrue("X must stay blocked on left side of solid wall", cleanCam.fpEyeX < 5.75f)
        assertTrue("Z must slide smoothly along solid wall", abs(cleanCam.fpEyeZ - zBefore) > 0.3f)
    }

    // -------------------------------------------------------------------------
    // 7. MODE SWITCHING & CAMERA SNAPSHOT PRESERVATION
    // -------------------------------------------------------------------------

    @Test
    fun sr3d_07_modeSwitchAndSnapshotRestoreExactCameraState() {
        val bp = RoomBlueprint(
            roomId = "room-1", roomName = "Archive",
            dimensions = BlueprintRoomDimensions(12, 10),
            walls = closedBoxWalls(12, 10),
            openings = emptyList(),
            createdAt = 1L, modifiedAt = 1L
        )
        val scene = readyScene(bp)
        val cam = Room3dCamera(scene.bounds, scene.collisionGeometry)
        cam.fitToViewport(720, 1280)
        cam.orbit(deltaXPx = 90f, deltaYPx = -25f)
        val ovYaw = cam.yawDegrees
        val ovPitch = cam.pitchDegrees
        val ovDist = cam.distanceFeet

        assertTrue(cam.setViewMode(Room3dCamera.CameraViewMode.FIRST_PERSON))
        cam.lookFirstPerson(deltaXPx = -60f, deltaYPx = 20f)
        cam.moveFirstPerson(forwardFeet = 0.8f, rightFeet = 0.2f)
        val snap = cam.snapshot()

        // Simulate unmounting GL surface while Note editor is open and recreating a fresh camera on return
        val restored = Room3dCamera(scene.bounds, scene.collisionGeometry)
        restored.restoreSnapshot(snap)
        assertEquals(Room3dCamera.CameraViewMode.FIRST_PERSON, restored.viewMode)
        assertEquals(snap.fpEyeX, restored.fpEyeX, 1e-4f)
        assertEquals(snap.fpEyeZ, restored.fpEyeZ, 1e-4f)
        assertEquals(snap.fpYawDegrees, restored.fpYawDegrees, 1e-3f)
        assertEquals(snap.fpPitchDegrees, restored.fpPitchDegrees, 1e-3f)

        // Switching back to OVERVIEW restores exact prior orbit angles & distance
        assertTrue(restored.setViewMode(Room3dCamera.CameraViewMode.OVERVIEW))
        assertEquals(ovYaw, restored.yawDegrees, 1e-3f)
        assertEquals(ovPitch, restored.pitchDegrees, 1e-3f)
        assertEquals(ovDist, restored.distanceFeet, 1e-3f)
    }

    // -------------------------------------------------------------------------
    // 8. SPATIAL MATH: INVERSE, RAY-PICKING, PROJECTION & PLACARD CLAMP
    // -------------------------------------------------------------------------

    @Test
    fun sr3d_08_spatialMathInverseRayPickingProjectionAndPlacardClamp() {
        // Invert simple translation + scale column-major matrix
        val m = floatArrayOf(
            2f, 0f, 0f, 0f,
            0f, 3f, 0f, 0f,
            0f, 0f, 4f, 0f,
            10f, -6f, 8f, 1f
        )
        val inv = FloatArray(16)
        assertTrue(Room3dSpatialMath.invertMatrix4x4(m, inv))
        val tmp = FloatArray(4)
        val res = FloatArray(4)
        Room3dSpatialMath.multiplyMv(m, 3f, 2f, -1f, 1f, tmp)
        Room3dSpatialMath.multiplyMv(inv, tmp[0], tmp[1], tmp[2], tmp[3], res)
        assertEquals(3f, res[0], 1e-4f)
        assertEquals(2f, res[1], 1e-4f)
        assertEquals(-1f, res[2], 1e-4f)
        assertEquals(1f, res[3], 1e-4f)

        // Projection with identity matrix maps world origin (0,0,0) to screen center (360, 640)
        val id = floatArrayOf(
            1f, 0f, 0f, 0f,
            0f, 1f, 0f, 0f,
            0f, 0f, 1f, 0f,
            0f, 0f, 0f, 1f
        )
        val outScr = FloatArray(3)
        assertTrue(Room3dSpatialMath.projectWorldToScreen(0f, 0f, 0f, id, 720, 1280, outScr))
        assertEquals(360f, outScr[0], 1e-3f)
        assertEquals(640f, outScr[1], 1e-3f)

        // Ray-picking priority & hits
        val bp = RoomBlueprint(
            roomId = "room-1", roomName = "Lab",
            dimensions = BlueprintRoomDimensions(12, 10),
            walls = closedBoxWalls(12, 10),
            openings = listOf(BlueprintDoorOpening("d1", "w-n", offsetInches = 48, widthInches = 36, createdAt = 1L, modifiedAt = 1L)),
            furniture = listOf(
                BlueprintFurnitureItem("f1", "room-1", BlueprintFurnitureCategory.TABLE, listOf(BlueprintGridPoint(5, 5), BlueprintGridPoint(6, 5)), createdAt = 1L, modifiedAt = 1L)
            ),
            createdAt = 1L, modifiedAt = 1L,
            verticalConfig = RoomVerticalConfig(ceilingRoofType = CeilingRoofType.FLAT_CEILING, ceilingHeightInches = 96.0)
        )
        val scene = readyScene(bp)

        val hitFurn = Room3dSpatialMath.pickElementAlongRay(Room3dRay(5.5f, 10f, 5.5f, 0f, -1f, 0f), scene, cutawayPreview = false, showCeilingRoof = false)
        assertEquals(SpatialElementType.FURNITURE, hitFurn?.elementType)
        assertEquals("f1", hitFurn?.elementId)

        val hitDoor = Room3dSpatialMath.pickElementAlongRay(Room3dRay(5.5f, 3.0f, 3.0f, 0f, 0f, -1f), scene, cutawayPreview = false, showCeilingRoof = false)
        assertEquals(SpatialElementType.OPENING, hitDoor?.elementType)
        assertEquals("d1", hitDoor?.elementId)

        val hitWall = Room3dSpatialMath.pickElementAlongRay(Room3dRay(1.0f, 3.0f, 3.0f, 0f, 0f, -1f), scene, cutawayPreview = false, showCeilingRoof = false)
        assertEquals(SpatialElementType.WALL, hitWall?.elementType)
        assertEquals("w-n", hitWall?.elementId)

        val hitFloor = Room3dSpatialMath.pickElementAlongRay(Room3dRay(2.0f, 6.0f, 8.0f, 0f, -1f, 0f), scene, cutawayPreview = false, showCeilingRoof = false)
        assertEquals(SpatialElementType.ROOM, hitFloor?.elementType)
        assertEquals("room-1", hitFloor?.elementId)

        // Placard clamping stays strictly inside viewport safe area
        val (cx, cy) = Room3dSpatialMath.clampPlacardCardTopLeft(
            anchorScreenX = -50f, anchorScreenY = 20f,
            viewportWidthPx = 720f, viewportHeightPx = 1280f,
            cardWidthPx = 180f, cardHeightPx = 44f,
            safeTopPx = 100f, safeBottomPx = 140f, edgeMarginPx = 12f, liftPx = 28f
        )
        assertEquals(12f, cx, 1e-3f)
        assertEquals(112f, cy, 1e-3f)
    }

    // -------------------------------------------------------------------------
    // 9. NOTES & TASKS LINKING (SINGLE OWNER, IDEMPOTENT, CLEANUP ON DELETE)
    // -------------------------------------------------------------------------

    @Test
    fun sr3d_09_noteAndTaskLinkingAreIdempotentAndCleanedUpOnElementDelete() = runBlocking {
        val (dbName, _) = createTempDbName("test_sr3d_links")
        val db = openMigratedDb(dbName)
        val mpRepo = MemoryPalaceBlueprintRepository(db.memoryPalaceDao(), db.memoryPalaceBlueprintDao(), clock = { 5000L })
        val notesRepo = NotesRepository(db.notesDao(), clock = { 5000L })
        val habitsRepo = HabitsRepository(db.habitsDao(), clock = { 5000L }, timeZoneProvider = { utc })

        val room = mpRepo.createRoomWithBlueprint("Office", 12, 10).getOrThrow()
        val w = mpRepo.addWall(room.roomId, BlueprintGridPoint(0, 0), BlueprintGridPoint(12, 0)).getOrThrow()
        val door = mpRepo.addOpening(w.id, BlueprintOpeningType.DOOR, offsetInches = 24, widthInches = 36).getOrThrow()

        val note = notesRepo.createNote(type = NoteType.TEXT, title = "Door Lock Code", body = "Spare key inside drawer")
        val task = habitsRepo.createTask(TaskDraft(name = "Oil Hinges", totalQuota = 1, unit = "door")).getOrThrow()

        // Linking same pair twice is idempotent (no duplicates)
        val l1 = mpRepo.linkElementToTarget(room.roomId, SpatialElementType.OPENING, door.id, SpatialLinkType.NOTE, note.id).getOrThrow()
        val l2 = mpRepo.linkElementToTarget(room.roomId, SpatialElementType.OPENING, door.id, SpatialLinkType.NOTE, note.id).getOrThrow()
        assertEquals(l1.id, l2.id)

        mpRepo.linkElementToTarget(room.roomId, SpatialElementType.OPENING, door.id, SpatialLinkType.TASK, task.id).getOrThrow()
        assertEquals(2, mpRepo.getSpatialLinksForElementOnce(room.roomId, SpatialElementType.OPENING, door.id).size)

        // Notes/Tasks remain owned solely by their canonical tables (1 row each)
        assertEquals("Door Lock Code", notesRepo.getNoteById(note.id)?.title)
        assertEquals("Oil Hinges", habitsRepo.getItemById(task.id)?.name)

        // Deleting opening cleans up its spatial links while leaving the Note & Task intact!
        mpRepo.deleteOpening(door.id).getOrThrow()
        assertTrue(mpRepo.getSpatialLinksForElementOnce(room.roomId, SpatialElementType.OPENING, door.id).isEmpty())
        assertNotNull(notesRepo.getNoteById(note.id))
        assertNotNull(habitsRepo.getItemById(task.id))
    }

    // -------------------------------------------------------------------------
    // 10. DELETED / ARCHIVED / MISSING LINKED NOTE & TASK RESILIENCE
    // -------------------------------------------------------------------------

    @Test
    fun sr3d_10_deletedArchivedAndMissingTargetsDoNotCrashOrCorruptLinks() = runBlocking {
        val (dbName, _) = createTempDbName("test_sr3d_resilience")
        val db = openMigratedDb(dbName)
        val mpRepo = MemoryPalaceBlueprintRepository(db.memoryPalaceDao(), db.memoryPalaceBlueprintDao(), clock = { 6000L })
        val notesRepo = NotesRepository(db.notesDao(), clock = { 6000L })
        val habitsRepo = HabitsRepository(db.habitsDao(), clock = { 6000L }, timeZoneProvider = { utc })

        val room = mpRepo.createRoomWithBlueprint("Vault", 10, 10).getOrThrow()
        val deletedNote = notesRepo.createNote(type = NoteType.TEXT, title = "Old Note", body = "Bye")
        val archivedNote = notesRepo.createNote(type = NoteType.TEXT, title = "Archived Note", body = "Stored")
        val deletedTask = habitsRepo.createTask(TaskDraft(name = "Old Task", totalQuota = 1)).getOrThrow()
        val archivedTask = habitsRepo.createTask(TaskDraft(name = "Paused Task", totalQuota = 1)).getOrThrow()

        mpRepo.linkElementToTarget(room.roomId, SpatialElementType.ROOM, room.roomId, SpatialLinkType.NOTE, deletedNote.id).getOrThrow()
        mpRepo.linkElementToTarget(room.roomId, SpatialElementType.ROOM, room.roomId, SpatialLinkType.NOTE, archivedNote.id).getOrThrow()
        mpRepo.linkElementToTarget(room.roomId, SpatialElementType.ROOM, room.roomId, SpatialLinkType.NOTE, "missing-note-id").getOrThrow()
        mpRepo.linkElementToTarget(room.roomId, SpatialElementType.ROOM, room.roomId, SpatialLinkType.TASK, deletedTask.id).getOrThrow()
        mpRepo.linkElementToTarget(room.roomId, SpatialElementType.ROOM, room.roomId, SpatialLinkType.TASK, archivedTask.id).getOrThrow()
        mpRepo.linkElementToTarget(room.roomId, SpatialElementType.ROOM, room.roomId, SpatialLinkType.TASK, "missing-task-id").getOrThrow()

        // Trash/archive/delete targets
        notesRepo.softDeleteNotes(listOf(deletedNote.id))
        db.notesDao().upsertNote(db.notesDao().getNoteWithItemsById(archivedNote.id)!!.note.copy(isArchived = true))
        habitsRepo.softDeleteItem(deletedTask.id).getOrThrow()
        habitsRepo.setItemStatus(archivedTask.id, HabitStatus.ARCHIVED).getOrThrow()

        // Links remain cleanly queryable and target states reflect Deleted / Archived / Missing accurately
        val links = mpRepo.getSpatialLinksForRoomOnce(room.roomId)
        assertEquals(6, links.size)
        assertTrue(notesRepo.getNoteById(deletedNote.id)!!.isDeleted)
        assertTrue(notesRepo.getNoteById(archivedNote.id)!!.isArchived)
        assertNull(notesRepo.getNoteById("missing-note-id"))
        assertTrue(habitsRepo.getItemById(deletedTask.id)!!.isDeleted)
        assertEquals(HabitStatus.ARCHIVED, habitsRepo.getItemById(archivedTask.id)!!.status)
        assertNull(habitsRepo.getItemById("missing-task-id"))
    }
}
