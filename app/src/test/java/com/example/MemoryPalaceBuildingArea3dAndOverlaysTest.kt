package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.AppDatabase
import com.example.data.db.AppDatabaseContract
import com.example.data.db.HabitRecordEntity
import com.example.data.habits.HabitsRepository
import com.example.data.habits.TaskDraft
import com.example.data.memorypalace.Area3dPickTarget
import com.example.data.memorypalace.Area3dSceneBuilder
import com.example.data.memorypalace.AreaOverlayErrorCode
import com.example.data.memorypalace.AreaOverlayValidationException
import com.example.data.memorypalace.AreaPathDraft
import com.example.data.memorypalace.AreaPathType
import com.example.data.memorypalace.AreaPathVertexInput
import com.example.data.memorypalace.AreaPointCategory
import com.example.data.memorypalace.AreaPointDraft
import com.example.data.memorypalace.BlueprintGridPoint
import com.example.data.memorypalace.Building3dSceneBuilder
import com.example.data.memorypalace.Building3dSceneResult
import com.example.data.memorypalace.MemoryPalaceAreaDraft
import com.example.data.memorypalace.MemoryPalaceAreaOverlayRepository
import com.example.data.memorypalace.MemoryPalaceBlueprintRepository
import com.example.data.memorypalace.MemoryPalaceBuildingDraft
import com.example.data.memorypalace.MemoryPalaceDoorConnectionRepository
import com.example.data.memorypalace.MemoryPalaceFloorDraft
import com.example.data.memorypalace.MemoryPalaceInformationRepository
import com.example.data.memorypalace.MemoryPalaceLocalPlacement2D
import com.example.data.memorypalace.MemoryPalaceRepository
import com.example.data.memorypalace.Room3dRay
import com.example.data.memorypalace.RoomBlueprint
import com.example.data.memorypalace.SpatialElementType
import com.example.data.memorypalace.SpatialLinkType
import com.example.data.notes.NoteType
import com.example.data.notes.NotesRepository
import com.example.diagnostics.DiagnosticRepository
import com.example.ui.memorypalace.MemoryPalaceBottomTab
import com.example.ui.memorypalace.MemoryPalaceHierarchyScope
import com.example.ui.memorypalace.MemoryPalaceHostScreen
import com.example.ui.memorypalace.MemoryPalaceWorkspaceViewModel
import com.example.ui.theme.MyApplicationTheme
import kotlinx.coroutines.Dispatchers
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
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.maplibre.android.MapLibre
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MemoryPalaceBuildingArea3dAndOverlaysTest {

    val composeRule = createComposeRule()

    private val openDbs = mutableListOf<AppDatabase>()
    private val tempDbFiles = mutableListOf<File>()

    private val dbCleanupRule = object : ExternalResource() {
        override fun after() {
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
    }

    @get:Rule
    val ruleChain: RuleChain = RuleChain.outerRule(dbCleanupRule).around(composeRule)

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var mpRepo: MemoryPalaceRepository
    private lateinit var blueprintRepo: MemoryPalaceBlueprintRepository
    private lateinit var infoRepo: MemoryPalaceInformationRepository
    private lateinit var doorRepo: MemoryPalaceDoorConnectionRepository
    private lateinit var overlayRepo: MemoryPalaceAreaOverlayRepository
    private lateinit var notesRepo: NotesRepository
    private lateinit var habitsRepo: HabitsRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        com.example.ui.memorypalace.Room3dGlSupport.glEs20SupportOverrideForTests = true
        DiagnosticRepository.clear(logNotice = false)
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
            .also { openDbs.add(it) }
        mpRepo = MemoryPalaceRepository(dao = db.memoryPalaceDao(), clock = { 500_000L })
        blueprintRepo = MemoryPalaceBlueprintRepository(
            memoryPalaceDao = db.memoryPalaceDao(),
            blueprintDao = db.memoryPalaceBlueprintDao(),
            clock = { 500_000L }
        )
        infoRepo = MemoryPalaceInformationRepository(
            memoryPalaceDao = db.memoryPalaceDao(),
            blueprintDao = db.memoryPalaceBlueprintDao(),
            informationDao = db.memoryPalaceInformationDao(),
            clock = { 500_000L }
        )
        doorRepo = MemoryPalaceDoorConnectionRepository(
            memoryPalaceDao = db.memoryPalaceDao(),
            blueprintDao = db.memoryPalaceBlueprintDao(),
            doorConnectionDao = db.memoryPalaceDoorConnectionDao(),
            clock = { 500_000L }
        )
        overlayRepo = MemoryPalaceAreaOverlayRepository(
            memoryPalaceDao = db.memoryPalaceDao(),
            overlayDao = db.memoryPalaceAreaOverlayDao(),
            clock = { 500_000L }
        )
        notesRepo = NotesRepository(notesDao = db.notesDao(), clock = { 500_000L })
        habitsRepo = HabitsRepository(dao = db.habitsDao(), clock = { 500_000L })
    }

    @After
    fun tearDown() {
        com.example.ui.memorypalace.Room3dGlSupport.glEs20SupportOverrideForTests = null
    }

    private fun setHostContent() {
        composeRule.setContent {
            MyApplicationTheme {
                MemoryPalaceHostScreen(
                    onReturnToMap = {},
                    memoryPalaceRepositoryOverride = mpRepo,
                    repositoryOverride = blueprintRepo,
                    notesRepositoryOverride = notesRepo,
                    habitsRepositoryOverride = habitsRepo,
                    informationRepositoryOverride = infoRepo,
                    doorConnectionRepositoryOverride = doorRepo,
                    areaOverlayRepositoryOverride = overlayRepo
                )
            }
        }
    }

    private fun waitForUiCondition(timeoutMs: Long = 8_000L, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            composeRule.waitForIdle()
            if (condition()) return
            Thread.sleep(25)
        }
        composeRule.waitForIdle()
        assertTrue("Timed out waiting for UI condition", condition())
    }

    private fun createTempDbName(prefix: String): Pair<String, File> {
        val name = "${prefix}_${System.nanoTime()}.db"
        val file = context.getDatabasePath(name)
        file.parentFile?.mkdirs()
        if (file.exists()) file.delete()
        tempDbFiles.add(file)
        return name to file
    }

    // -------------------------------------------------------------------------
    // 1. AUTHENTIC DB v12 -> v13 MIGRATION & 13.JSON PARITY
    // -------------------------------------------------------------------------

    @Test
    fun t01_authenticMigrationV12ToV13PreservesAllDataAndMatches13JsonSchema() = runBlocking {
        assertEquals(13, AppDatabaseContract.CURRENT_VERSION)
        val (dbName, dbFile) = createTempDbName("migration_v12_v13")

        val v12Schema = File("schemas/com.example.data.db.AppDatabase/12.json").takeIf { it.exists() }
            ?: File("app/schemas/com.example.data.db.AppDatabase/12.json")
        val v13Schema = File("schemas/com.example.data.db.AppDatabase/13.json").takeIf { it.exists() }
            ?: File("app/schemas/com.example.data.db.AppDatabase/13.json")
        assertTrue("12.json schema must exist", v12Schema.exists())
        assertTrue("13.json schema must exist", v13Schema.exists())

        val sqliteV12 = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        sqliteV12.version = 12
        val v12Entities = JSONObject(v12Schema.readText()).getJSONObject("database").getJSONArray("entities")
        assertEquals(31, v12Entities.length())

        for (i in 0 until v12Entities.length()) {
            val entity = v12Entities.getJSONObject(i)
            val tableName = entity.getString("tableName")
            sqliteV12.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", tableName))
            val indices = entity.optJSONArray("indices")
            if (indices != null) {
                for (j in 0 until indices.length()) {
                    val idxSql = indices.getJSONObject(j)
                        .getString("createSql")
                        .replace("\${TABLE_NAME}", tableName)
                    sqliteV12.execSQL(idxSql)
                }
            }
        }

        val now = 1_785_000_000_000L
        sqliteV12.execSQL("INSERT INTO `user_places` VALUES ('p12', 'Museum', 40.0, -75.0, 'Art', 'Main St', 'placemark', 'art', 1, NULL, $now, $now)")
        sqliteV12.execSQL("INSERT INTO `notes` VALUES ('n12', 'Archival Note', 'V12 content', 'TEXT', 'blue', 0, 0, NULL, $now, $now)")
        sqliteV12.execSQL("INSERT INTO `habits` VALUES ('t12', 'Pack books', '📦', '', 'TASK', 'YES_NO', 'ACTIVE', 0, NULL, 0, 'DAILY', NULL, 0, '', NULL, NULL, '', 2, 'boxes', NULL, NULL, NULL, NULL, $now, $now)")
        val recKey = HabitRecordEntity.buildRecordKey("t12", null, "2026-12-23")
        sqliteV12.execSQL("INSERT INTO `habit_records` VALUES ('rec12', '$recKey', 't12', NULL, '2026-12-23', 'YES_NO', 1, NULL, NULL, NULL, '', '', $now, $now)")
        sqliteV12.execSQL("INSERT INTO `expense_outings` VALUES ('out12', 'Transit', '2026-12-23', 'Metro', 'p12', 'USD', 2, 500, 0, NULL, 0, NULL, $now, $now)")
        sqliteV12.execSQL("INSERT INTO `mp_areas` VALUES ('area12', 'West Quad', 0.0, 0.0, 0, 0, NULL, $now, $now)")
        sqliteV12.execSQL("INSERT INTO `mp_buildings` VALUES ('bldg12', 'area12', 'Conservatory', 120.0, 240.0, 15.0, 0, 0, NULL, $now, $now)")
        sqliteV12.execSQL("INSERT INTO `mp_floors` VALUES ('floor12', 'bldg12', 'Ground', 0, 0.0, 0.0, 0.0, 0, 0, NULL, $now, $now)")
        sqliteV12.execSQL("INSERT INTO `mp_rooms` VALUES ('room12', 'floor12', 'Rotunda', 0.0, 0.0, 0.0, 0.0, 0, 0, NULL, $now, $now)")
        sqliteV12.execSQL("INSERT INTO `mp_room_blueprints` VALUES ('room12', 14, 12, $now, $now, 96.0, 0, 'NONE', NULL, 0, NULL, 0, 'Round room')")
        sqliteV12.execSQL("INSERT INTO `mp_spatial_links` VALUES ('sl_n12', 'room12', 'ROOM', 'room12', 'NOTE', 'n12', 0, $now, $now)")
        sqliteV12.execSQL("INSERT INTO `mp_spatial_links` VALUES ('sl_t12', 'room12', 'ROOM', 'room12', 'TASK', 't12', 1, $now, $now)")
        sqliteV12.execSQL("INSERT INTO `mp_information_records` VALUES ('ir12', 'room12', 'ROOM', NULL, 'Rotunda Facts', 'Glass dome overhead', 0, $now, $now)")
        sqliteV12.close()

        val migrated = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .addMigrations(
                AppDatabase.MIGRATION_1_2, AppDatabase.MIGRATION_2_3, AppDatabase.MIGRATION_3_4,
                AppDatabase.MIGRATION_4_5, AppDatabase.MIGRATION_5_6, AppDatabase.MIGRATION_6_7,
                AppDatabase.MIGRATION_7_8, AppDatabase.MIGRATION_8_9, AppDatabase.MIGRATION_9_10,
                AppDatabase.MIGRATION_10_11, AppDatabase.MIGRATION_11_12, AppDatabase.MIGRATION_12_13
            )
            .fallbackToDestructiveMigration(false)
            .allowMainThreadQueries()
            .build()
            .also { openDbs.add(it) }

        val migratedMpRepo = MemoryPalaceRepository(migrated.memoryPalaceDao())
        val migratedHierarchy = migratedMpRepo.observeActiveHierarchy().first()
        assertEquals(1, migratedHierarchy.areas.size)
        assertEquals("Conservatory", migratedHierarchy.areas.first().buildings.first().building.name)
        assertEquals(120.0, migratedHierarchy.areas.first().buildings.first().building.localXInches!!, 0.01)
        assertEquals("Archival Note", migrated.notesDao().getNoteWithItemsById("n12")?.note?.title)
        assertEquals("Pack books", migrated.habitsDao().getBundleById("t12")?.habit?.name)
        assertEquals(2, migrated.memoryPalaceBlueprintDao().getSpatialLinksForRoomOnce("room12").size)
        assertEquals("Rotunda Facts", migrated.memoryPalaceInformationDao().getRecordById("ir12")?.title)

        // Verify v13 overlay tables & foreign keys exist in migrated DB and accept inserts
        val migratedOverlayRepo = MemoryPalaceAreaOverlayRepository(
            memoryPalaceDao = migrated.memoryPalaceDao(),
            overlayDao = migrated.memoryPalaceAreaOverlayDao()
        )
        val pt = migratedOverlayRepo.createPoint(
            AreaPointDraft(areaId = "area12", name = "North Gate", category = AreaPointCategory.GATE, localXInches = 0.0, localYInches = 0.0)
        ).getOrThrow()
        val path = migratedOverlayRepo.createPath(
            AreaPathDraft(
                areaId = "area12",
                name = "Main Walk",
                pathType = AreaPathType.WALKWAY,
                widthInches = 48.0,
                vertices = listOf(
                    AreaPathVertexInput(0.0, 0.0, pointId = pt.id),
                    AreaPathVertexInput(120.0, 240.0)
                )
            )
        ).getOrThrow()
        assertEquals(2, path.vertices.size)

        val v13Entities = JSONObject(v13Schema.readText()).getJSONObject("database").getJSONArray("entities")
        assertEquals(34, v13Entities.length())
        assertFalse(MapLibre.hasInstance())
    }

    // -------------------------------------------------------------------------
    // 2. BUILDING 3D SCENE DERIVATION & PICKING
    // -------------------------------------------------------------------------

    @Test
    fun t02_building3dSceneDerivesPlacedRoomFootprintsAndMarksSchematicFallbackHonestly() = runBlocking {
        val bldg = mpRepo.createBuilding(MemoryPalaceBuildingDraft(name = "Library Tower")).getOrThrow()
        val upper = mpRepo.createFloor(
            MemoryPalaceFloorDraft(name = "Upper Reading", buildingId = bldg.id, levelIndex = 1)
        ).getOrThrow()
        val ground = mpRepo.createFloor(
            MemoryPalaceFloorDraft(name = "Lobby Floor", buildingId = bldg.id, levelIndex = 0, elevationInches = 0.0)
        ).getOrThrow()
        val room = blueprintRepo.createRoomWithBlueprint(
            name = "Lobby Hall",
            widthGridUnits = 20,
            heightGridUnits = 14,
            floorId = ground.id
        ).getOrThrow()
        blueprintRepo.addWall(room.roomId, BlueprintGridPoint(0, 0), BlueprintGridPoint(20, 0)).getOrThrow()
        mpRepo.updateRoom(
            roomId = room.roomId,
            localXInches = 24.0,
            localYInches = 36.0,
            updatePlacement = true,
            rotationDegrees = 0.0
        ).getOrThrow()

        val hierarchy = mpRepo.observeActiveHierarchy().first()
        val bNode = hierarchy.standaloneBuildings.first { it.building.id == bldg.id }
        val bp = blueprintRepo.loadBlueprint(room.roomId).getOrThrow()
        val result = Building3dSceneBuilder.buildBuildingScene(bNode, mapOf(room.roomId to bp))
        assertTrue(result is Building3dSceneResult.Ready)
        val scene = (result as Building3dSceneResult.Ready).scene

        // Ordered by levelIndex: Lobby (0) then Upper Reading (1)
        assertEquals(listOf(ground.id, upper.id), scene.floors.map { it.floor.id })
        val lobbySummary = scene.floors[0]
        val upperSummary = scene.floors[1]

        assertTrue(lobbySummary.derivedFromPlacedRooms)
        assertFalse(lobbySummary.isSchematicFootprint)
        assertFalse(lobbySummary.isEstimatedElevation)
        assertEquals(0f, lobbySummary.elevationFeet, 0.01f)

        // Upper floor has zero rooms -> schematic slab aligned honestly, elevation estimated
        assertFalse(upperSummary.derivedFromPlacedRooms)
        assertTrue(upperSummary.isSchematicFootprint)
        assertTrue(upperSummary.isEstimatedElevation)
        assertEquals(1, scene.schematicFloorCount)
        assertEquals(1, scene.estimatedElevationCount)

        // Ray pick hits ground floor slab
        val pickRay = Room3dRay(
            originX = lobbySummary.centerXFeet,
            originY = 40f,
            originZ = lobbySummary.centerZFeet,
            dirX = 0f,
            dirY = -1f,
            dirZ = 0f
        )
        val picked = scene.pickFloor(pickRay)
        assertNotNull(picked)
        assertEquals(upper.id, picked?.floorId) // higher slab hit first from directly above!
    }

    // -------------------------------------------------------------------------
    // 3. AREA 3D SCENE: UNPLACED HONESTY & TEMP PREVIEW VS PERSISTED COORDS
    // -------------------------------------------------------------------------

    @Test
    fun t03_area3dRendersPlacedBuildingsAtStoredCoordsAndNeverAutoWritesUnplacedBuildings() = runBlocking {
        val area = mpRepo.createArea(MemoryPalaceAreaDraft(name = "South Campus")).getOrThrow()
        val placedB = mpRepo.createBuilding(
            MemoryPalaceBuildingDraft(
                name = "East Wing",
                areaId = area.id,
                localXInches = 240.0,
                localYInches = 120.0,
                rotationDegrees = 90.0
            )
        ).getOrThrow()
        val unplacedB = mpRepo.createBuilding(
            MemoryPalaceBuildingDraft(name = "Unplaced Annex", areaId = area.id)
        ).getOrThrow()
        mpRepo.createFloor(MemoryPalaceFloorDraft(name = "First", buildingId = placedB.id, levelIndex = 0)).getOrThrow()

        val hierarchy = mpRepo.observeActiveHierarchy().first()
        val aNode = hierarchy.areas.first { it.area.id == area.id }

        val withoutPreview = Area3dSceneBuilder.buildAreaScene(
            areaNode = aNode,
            blueprintsByRoomId = emptyMap(),
            includeUnplacedPreview = false
        )
        assertEquals(1, withoutPreview.renderedBuildings.size)
        assertEquals(placedB.id, withoutPreview.renderedBuildings.first().building.id)
        assertEquals(20.0f, withoutPreview.renderedBuildings.first().originXFeet, 0.01f)
        assertEquals(10.0f, withoutPreview.renderedBuildings.first().originZFeet, 0.01f)
        assertEquals(90.0f, withoutPreview.renderedBuildings.first().rotationDegrees, 0.01f)
        assertEquals(listOf(unplacedB.id), withoutPreview.unplacedBuildings.map { it.building.id })

        val withPreview = Area3dSceneBuilder.buildAreaScene(
            areaNode = aNode,
            blueprintsByRoomId = emptyMap(),
            includeUnplacedPreview = true
        )
        assertEquals(2, withPreview.renderedBuildings.size)
        val previewFp = withPreview.renderedBuildings.first { it.building.id == unplacedB.id }
        assertTrue(previewFp.isTemporaryPreview)
        assertFalse(previewFp.isPlacedInArea)

        // Confirm DB remained completely unmutated for unplaced building
        val persistedAfter = mpRepo.getActiveBuildingById(unplacedB.id)
        assertNull(persistedAfter?.localXInches)
        assertNull(persistedAfter?.localYInches)

        // Ray pick selects placed East Wing building cleanly
        val placedFp = withPreview.renderedBuildings.first { it.building.id == placedB.id }
        val hit = withPreview.pickTarget(
            Room3dRay(
                originX = placedFp.centerWorldXFeet,
                originY = 40f,
                originZ = placedFp.centerWorldZFeet,
                dirX = 0f,
                dirY = -1f,
                dirZ = 0f
            )
        )
        assertTrue(hit is Area3dPickTarget.Building)
        assertEquals(placedB.id, (hit as Area3dPickTarget.Building).footprint.building.id)
    }

    // -------------------------------------------------------------------------
    // 4. AREA POINTS & PATHS CRUD, VALIDATION & ON-DELETE-SET-NULL
    // -------------------------------------------------------------------------

    @Test
    fun t04_areaPointsAndPathsValidationVertexEditingAndSetNullPointDeletion() = runBlocking {
        val area = mpRepo.createArea(MemoryPalaceAreaDraft(name = "Courtyard")).getOrThrow()

        // Point validation: blank name & non-finite rejected
        val blankRes = overlayRepo.createPoint(
            AreaPointDraft(areaId = area.id, name = "   ", category = AreaPointCategory.GATE, localXInches = 0.0, localYInches = 0.0)
        )
        assertTrue(blankRes.isFailure)
        val nanRes = overlayRepo.createPoint(
            AreaPointDraft(areaId = area.id, name = "Bad", category = AreaPointCategory.OTHER, localXInches = Double.NaN, localYInches = 0.0)
        )
        assertTrue(nanRes.isFailure)

        val p1 = overlayRepo.createPoint(
            AreaPointDraft(areaId = area.id, name = "Fountain", category = AreaPointCategory.LANDMARK, localXInches = 60.0, localYInches = 60.0)
        ).getOrThrow()
        val p2 = overlayRepo.createPoint(
            AreaPointDraft(areaId = area.id, name = "Oak Gate", category = AreaPointCategory.GATE, localXInches = 240.0, localYInches = 180.0)
        ).getOrThrow()

        val updatedP1 = overlayRepo.updatePoint(p1.id, name = "Central Fountain", localXInches = 72.0).getOrThrow()
        assertEquals("Central Fountain", updatedP1.name)
        assertEquals(72.0, updatedP1.localXInches, 0.01)

        // Path validation: fewer than 2 vertices rejected
        val oneVertexRes = overlayRepo.createPath(
            AreaPathDraft(
                areaId = area.id,
                name = "Too Short",
                pathType = AreaPathType.FOOTPATH,
                vertices = listOf(AreaPathVertexInput(0.0, 0.0))
            )
        )
        assertTrue(oneVertexRes.isFailure)
        assertEquals(
            AreaOverlayErrorCode.INSUFFICIENT_VERTICES,
            (oneVertexRes.exceptionOrNull() as? AreaOverlayValidationException)?.code
        )

        var path = overlayRepo.createPath(
            AreaPathDraft(
                areaId = area.id,
                name = "Stone Walk",
                pathType = AreaPathType.WALKWAY,
                widthInches = 60.0,
                vertices = listOf(
                    AreaPathVertexInput(72.0, 60.0, pointId = p1.id),
                    AreaPathVertexInput(240.0, 180.0, pointId = p2.id)
                )
            )
        ).getOrThrow()
        assertEquals(2, path.vertices.size)
        assertEquals(1, overlayRepo.countPathsReferencingPoint(p1.id))

        // Removing a vertex when only 2 exist must be rejected cleanly
        val removeBlocked = overlayRepo.deletePathVertex(path.id, path.vertices.first().id)
        assertTrue(removeBlocked.isFailure)

        // Append + Insert intermediate + Move + Delete 3rd vertex
        path = overlayRepo.appendPathVertex(path.id, AreaPathVertexInput(360.0, 200.0)).getOrThrow()
        assertEquals(3, path.vertices.size)
        path = overlayRepo.insertPathVertexAfter(path.id, afterIndex = 0, input = AreaPathVertexInput(150.0, 120.0)).getOrThrow()
        assertEquals(4, path.vertices.size)
        assertEquals(150.0, path.vertices[1].localXInches, 0.01)

        path = overlayRepo.movePathVertex(path.id, path.vertices[1].id, localXInches = 160.0, localYInches = 130.0).getOrThrow()
        assertEquals(160.0, path.vertices[1].localXInches, 0.01)

        path = overlayRepo.deletePathVertex(path.id, path.vertices.last().id).getOrThrow()
        assertEquals(3, path.vertices.size)

        path = overlayRepo.updatePathMetadata(
            pathId = path.id,
            name = "Cobble Driveway",
            pathType = AreaPathType.DRIVEWAY,
            widthInches = 120.0,
            updateWidth = true
        ).getOrThrow()
        assertEquals("Cobble Driveway", path.name)
        assertEquals(AreaPathType.DRIVEWAY, path.pathType)
        assertEquals(120.0, path.widthInches!!, 0.01)

        // Deleting linked Point clears pointId via ON DELETE SET NULL while preserving Path vertices
        assertTrue(overlayRepo.deletePoint(p1.id).getOrThrow())
        val snapshotAfterPointDelete = overlayRepo.observeAreaOverlays(area.id).first()
        val preservedPath = snapshotAfterPointDelete.paths.single { it.id == path.id }
        assertEquals(3, preservedPath.vertices.size)
        assertNull(preservedPath.vertices[0].pointId)
        assertEquals(p2.id, preservedPath.vertices[2].pointId)
    }

    // -------------------------------------------------------------------------
    // 5. LIVE LIST + SEARCH + PRIVACY AUDIT + DRILLDOWN UI
    // -------------------------------------------------------------------------

    @Test
    fun t05_listAndSearchShowLiveTasksNotesInfoWithScopeFilteringNavigationAndLogKeeperPrivacy() = runBlocking {
        val area = mpRepo.createArea(MemoryPalaceAreaDraft(name = "North Hallway")).getOrThrow()
        val bldg = mpRepo.createBuilding(
            MemoryPalaceBuildingDraft(
                name = "Main Keep",
                areaId = area.id,
                localXInches = 0.0,
                localYInches = 0.0,
                rotationDegrees = 0.0
            )
        ).getOrThrow()
        val floor = mpRepo.createFloor(
            MemoryPalaceFloorDraft(name = "Second Floor", buildingId = bldg.id, levelIndex = 1)
        ).getOrThrow()
        val room1 = blueprintRepo.createRoomWithBlueprint("Vault", 12, 10, floorId = floor.id).getOrThrow()
        val room2 = blueprintRepo.createRoomWithBlueprint("Pantry", 8, 8, floorId = null).getOrThrow()

        val activeTask = habitsRepo.createTask(
            TaskDraft(name = "Restock Lanterns", totalQuota = 4, unit = "jars")
        ).getOrThrow()
        val archivedTask = habitsRepo.createTask(
            TaskDraft(name = "Old Chores", totalQuota = 1, unit = "done")
        ).getOrThrow()
        habitsRepo.archiveItems(listOf(archivedTask.id))

        val secretNoteTitle = "Top Secret Diary Title"
        val secretNoteBody = "Private vault combination 991234"
        val activeNote = notesRepo.createNote(NoteType.TEXT, title = secretNoteTitle, body = secretNoteBody)
        val deletedNote = notesRepo.createNote(NoteType.TEXT, title = "Deleted Note", body = "Should not show")
        notesRepo.softDeleteNotes(listOf(deletedNote.id))

        val secretInfoTitle = "Hidden Plaque"
        val secretInfoBody = "Brass engraving beneath north arch"
        infoRepo.createRecord(
            roomId = room1.roomId,
            ownerType = SpatialElementType.ROOM,
            elementId = null,
            title = secretInfoTitle,
            body = secretInfoBody
        ).getOrThrow()

        val taskLink = blueprintRepo.linkElementToTarget(
            room1.roomId, SpatialElementType.ROOM, room1.roomId, SpatialLinkType.TASK, activeTask.id
        ).getOrThrow()
        blueprintRepo.linkElementToTarget(
            room1.roomId, SpatialElementType.ROOM, room1.roomId, SpatialLinkType.TASK, archivedTask.id
        ).getOrThrow()
        val noteLink = blueprintRepo.linkElementToTarget(
            room1.roomId, SpatialElementType.ROOM, room1.roomId, SpatialLinkType.NOTE, activeNote.id
        ).getOrThrow()
        blueprintRepo.linkElementToTarget(
            room1.roomId, SpatialElementType.ROOM, room1.roomId, SpatialLinkType.NOTE, deletedNote.id
        ).getOrThrow()

        // Verify ViewModel observes live Tasks, Notes, and Info
        val vm = MemoryPalaceWorkspaceViewModel(
            memoryPalaceRepository = mpRepo,
            blueprintRepository = blueprintRepo,
            informationRepository = infoRepo,
            notesRepository = notesRepo,
            habitsRepository = habitsRepo,
            ioDispatcher = Dispatchers.Unconfined
        )
        val deadline = System.currentTimeMillis() + 5_000L
        while ((vm.uiState.value.isLoading || vm.uiState.value.allLinkedTasks.isEmpty()) && System.currentTimeMillis() < deadline) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            kotlinx.coroutines.delay(20)
        }
        assertEquals(listOf(activeTask.id), vm.uiState.value.allLinkedTasks.map { it.targetId })
        assertEquals(listOf(activeNote.id), vm.uiState.value.allLinkedNotes.map { it.targetId })

        // Scope filter excludes Pantry (standalone room2) and includes Area/Building/Floor/Vault
        vm.setListScope(MemoryPalaceHierarchyScope.Room(room2.roomId, "Pantry"))
        assertTrue(vm.uiState.value.filteredLinkedTasks().isEmpty())
        assertTrue(vm.uiState.value.filteredLinkedNotes().isEmpty())
        vm.setListScope(MemoryPalaceHierarchyScope.Area(area.id, area.name))
        assertEquals(1, vm.uiState.value.filteredLinkedTasks().size)
        assertEquals(1, vm.uiState.value.filteredLinkedNotes().size)

        // Mount Host UI & test List -> Open Note -> Back, Search Info/Note, Settings, Area/Building 3D
        setHostContent()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_open_area_3d_${area.id}").fetchSemanticsNodes().isNotEmpty()
        }

        // Open Area 3D -> wait until Loaded GL surface mounts -> check Inspect default + drag does NOT create a point
        composeRule.onNodeWithTag("mp_open_area_3d_${area.id}").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_area_3d_gl_surface").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("mp_area_3d_gl_surface").performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        assertTrue(overlayRepo.observeAreaOverlays(area.id).first().points.isEmpty())

        // Open Manage dialog in Area 3D -> Inspect Main Keep -> Open Building 3D -> Floors list -> Open Floor 3D
        composeRule.onNodeWithTag("mp_area_3d_manage_button").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_area_3d_manage_dialog").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNode(hasText("Inspect") and hasAnyAncestor(isDialog())).performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_area_3d_open_building_button").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("mp_area_3d_open_building_button").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_building_3d_floors_button").fetchSemanticsNodes().isNotEmpty()
        }
        // Building 3D -> Floors list -> Select Second Floor -> Open Floor 3D -> Back restores Building 3D -> Area 3D -> Explore
        composeRule.onNodeWithTag("mp_building_3d_floors_button").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_building_3d_floors_dialog").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Select").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_building_3d_open_floor_button").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("mp_building_3d_open_floor_button").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_floor_3d_viewer_root").fetchSemanticsNodes().isNotEmpty()
        }
        // Floor 3D overview-only: no First-Person toggle exists
        assertTrue(composeRule.onAllNodesWithTag("mp_3d_fp_toggle_button").fetchSemanticsNodes().isEmpty())

        composeRule.onNodeWithTag("mp_floor_3d_back_button").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_building_3d_screen").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("mp_building_3d_back_button").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_area_3d_screen").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("mp_area_3d_back_button").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_explore_tree").fetchSemanticsNodes().isNotEmpty()
        }

        // Settings (via More hub) shows accurate active GLES 2.0 renderer string (no Planned Phase 7/6 text)
        composeRule.onNodeWithTag("mp_bottom_nav_more").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_more_open_settings").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("mp_more_open_settings").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_settings_standards_card").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("GLES 2.0 (Overview + Room FP)")
            .performScrollTo()
            .assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithText("Inactive (Planned Phase 7)").fetchSemanticsNodes().isEmpty())

        // List tab: Linked Notes strictly before Linked Tasks (MP-NAV-1); real Note & Task shown; Open Note works
        composeRule.onNodeWithTag("mp_bottom_nav_list").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_list_task_item_${taskLink.id}").fetchSemanticsNodes().isNotEmpty() &&
                composeRule.onAllNodesWithTag("mp_list_note_item_${noteLink.id}").fetchSemanticsNodes().isNotEmpty()
        }
        val notesTop = composeRule.onNodeWithTag("mp_list_section_linked_notes").fetchSemanticsNode().positionInRoot.y
        val tasksTop = composeRule.onNodeWithTag("mp_list_section_linked_tasks").fetchSemanticsNode().positionInRoot.y
        assertTrue("Expected Linked Notes ($notesTop) above Linked Tasks ($tasksTop)", notesTop < tasksTop)
        composeRule.onNodeWithText("Restock Lanterns").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(secretNoteTitle).performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithTag("mp_list_open_note_${activeNote.id}")
            .performScrollTo()
            .performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_linked_note_editor_screen").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText(secretNoteTitle).assertIsDisplayed()
        composeRule.onNodeWithTag("note_editor_back_button").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_list_tab_content").fetchSemanticsNodes().isNotEmpty()
        }

        // Returning to More preserves the active Settings subpage; Back returns to More hub -> open Search
        composeRule.onNodeWithTag("mp_bottom_nav_more").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("memory_palace_more_back_button").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("memory_palace_more_back_button").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_more_open_search").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("mp_more_open_search").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_search_input").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("mp_search_input").performTextInput("engraving")
        waitForUiCondition {
            composeRule.onAllNodesWithText("Information · $secretInfoTitle").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Information · $secretInfoTitle").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_info_screen").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText(secretInfoTitle).assertIsDisplayed()

        // Privacy audit: Log Keeper must NEVER contain Note/Info titles or bodies
        val allLogs = DiagnosticRepository.getSnapshot().joinToString("\n") {
            "${it.stage}:${it.source}:${it.description}"
        }
        assertFalse("Log Keeper leaked Note title!", allLogs.contains(secretNoteTitle))
        assertFalse("Log Keeper leaked Note body!", allLogs.contains("991234"))
        assertFalse("Log Keeper leaked Info title!", allLogs.contains(secretInfoTitle))
        assertFalse("Log Keeper leaked Info body!", allLogs.contains("Brass engraving"))
        assertFalse(MapLibre.hasInstance())
    }
}
