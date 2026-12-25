package com.example

import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import android.database.sqlite.SQLiteDatabase
import android.os.Looper
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.AppDatabase
import com.example.data.db.AppDatabaseContract
import com.example.data.db.HabitRecordEntity
import com.example.data.db.MemoryPalaceFurnitureCellEntity
import com.example.data.db.MemoryPalaceFurnitureEntity
import com.example.data.memorypalace.BlueprintFurnitureCategory
import com.example.data.memorypalace.BlueprintFurnitureItem
import com.example.data.memorypalace.BlueprintGridPoint
import com.example.data.memorypalace.BlueprintOpeningType
import com.example.data.memorypalace.BlueprintRoomDimensions
import com.example.data.memorypalace.BlueprintValidationErrorCode
import com.example.data.memorypalace.BlueprintValidationException
import com.example.data.memorypalace.BlueprintValidationResult
import com.example.data.memorypalace.BlueprintWall
import com.example.data.memorypalace.MemoryPalaceBlueprintGeometry
import com.example.data.memorypalace.MemoryPalaceBlueprintRepository
import com.example.data.memorypalace.MemoryPalaceRepository
import com.example.diagnostics.DiagnosticRepository
import com.example.ui.memorypalace.BlueprintEditorTool
import com.example.ui.memorypalace.RoomBlueprintEditorScreen
import com.example.ui.memorypalace.RoomBlueprintUiState
import com.example.ui.memorypalace.RoomBlueprintViewModel
import com.example.ui.theme.MyApplicationTheme
import kotlinx.coroutines.Dispatchers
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
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MemoryPalacePhase3CFurnitureTest {

    val composeRule = createComposeRule()

    private val dbCleanupRule = object : ExternalResource() {
        override fun after() {
            if (::db.isInitialized) {
                runCatching { db.close() }
            }
            extraDbs.forEach { runCatching { it.close() } }
            extraDbs.clear()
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
    private lateinit var repository: MemoryPalaceBlueprintRepository
    private val extraDbs = mutableListOf<AppDatabase>()
    private val tempDbFiles = mutableListOf<File>()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        DiagnosticRepository.clear(logNotice = false)
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = MemoryPalaceBlueprintRepository(
            memoryPalaceDao = db.memoryPalaceDao(),
            blueprintDao = db.memoryPalaceBlueprintDao(),
            clock = { 500_000L }
        )
    }

    @After
    fun tearDown() {
        // Handled by dbCleanupRule outside composeRule so Compose disposes before Room closes.
    }

    private fun createTempDbName(prefix: String): Pair<String, File> {
        val dbName = "${prefix}_${System.nanoTime()}.db"
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()
        if (dbFile.exists()) dbFile.delete()
        tempDbFiles.add(dbFile)
        return dbName to dbFile
    }

    private fun awaitCondition(
        timeoutMs: Long = 5_000L,
        label: String = "condition",
        details: (() -> String)? = null,
        condition: () -> Boolean
    ) {
        val deadline = System.currentTimeMillis() + timeoutMs
        val mainLooperShadow = Shadows.shadowOf(Looper.getMainLooper())
        while (System.currentTimeMillis() < deadline) {
            mainLooperShadow.idle()
            if (condition()) return
            Thread.sleep(15)
        }
        mainLooperShadow.idle()
        val extra = details?.let { " | state=${it()}" } ?: ""
        assertTrue("Condition [$label] was not satisfied within ${timeoutMs}ms$extra", condition())
    }

    private fun canvasOffsetForWorld(
        worldX: Double,
        worldY: Double,
        uiState: RoomBlueprintUiState,
        density: Density
    ): Offset {
        val canvasNode = composeRule.onNodeWithTag("blueprint_canvas").fetchSemanticsNode()
        val canvasWidthPx = canvasNode.size.width.toFloat().coerceAtLeast(1f)
        val canvasHeightPx = canvasNode.size.height.toFloat().coerceAtLeast(1f)
        val canvasPaddingPx = with(density) { 36.dp.toPx() }
        val dims = uiState.blueprint!!.dimensions
        val transform = MemoryPalaceBlueprintGeometry.computeViewportTransform(
            canvasWidthPx = canvasWidthPx,
            canvasHeightPx = canvasHeightPx,
            canvasPaddingPx = canvasPaddingPx,
            dimensions = dims,
            viewportZoom = uiState.viewportZoom,
            viewportPanX = uiState.viewportPanX,
            viewportPanY = uiState.viewportPanY
        )
        val (sx, sy) = MemoryPalaceBlueprintGeometry.worldToScreen(worldX, worldY, transform)
        return Offset(sx, sy)
    }

    private fun formatFurnitureDiagnostics(vm: RoomBlueprintViewModel, density: Density): String {
        val s = vm.uiState.value
        val dims = s.blueprint?.dimensions
        val canvasNode = runCatching { composeRule.onNodeWithTag("blueprint_canvas").fetchSemanticsNode() }.getOrNull()
        val sizeStr = canvasNode?.let { "${it.size.width}x${it.size.height}" } ?: "n/a"
        val ppu = if (canvasNode != null && dims != null) {
            MemoryPalaceBlueprintGeometry.computeViewportTransform(
                canvasWidthPx = canvasNode.size.width.toFloat().coerceAtLeast(1f),
                canvasHeightPx = canvasNode.size.height.toFloat().coerceAtLeast(1f),
                canvasPaddingPx = with(density) { 36.dp.toPx() },
                dimensions = dims,
                viewportZoom = s.viewportZoom,
                viewportPanX = s.viewportPanX,
                viewportPanY = s.viewportPanY
            ).pixelsPerGridUnit
        } else {
            -1f
        }
        return "canvas=$sizeStr,ppu=$ppu,tool=${s.activeTool},cat=${s.selectedFurnitureCategory}," +
            "selFurn=${s.selectedFurnitureId},selWall=${s.selectedWallId},draft=${s.furnitureDraft?.cells}," +
            "furnCount=${s.blueprint?.furniture?.size},zoom=${s.viewportZoom},pan=(${s.viewportPanX},${s.viewportPanY})," +
            "saving=${s.isSaving},err=${s.errorMessage}"
    }

    private fun wall(id: String, x1: Int, y1: Int, x2: Int, y2: Int): BlueprintWall = BlueprintWall(
        id = id,
        roomId = "r1",
        start = BlueprintGridPoint(x1, y1),
        end = BlueprintGridPoint(x2, y2),
        createdAt = 1L,
        modifiedAt = 1L
    )

    // -------------------------------------------------------------------------
    // 1. GEOMETRY: CATEGORIES, ARBITRARY CONNECTED SHAPES, BOUNDS & OVERLAPS
    // -------------------------------------------------------------------------

    @Test
    fun furn01_geometryCategoriesConnectivityBoundsOverlapsAndNoClamping() {
        val dims = BlueprintRoomDimensions(12, 10)

        // Exact tile indexing without out-of-bounds clamping
        assertEquals(BlueprintGridPoint(0, 0), MemoryPalaceBlueprintGeometry.worldToRoomTileCell(0.0, 0.0, dims))
        assertEquals(BlueprintGridPoint(11, 9), MemoryPalaceBlueprintGeometry.worldToRoomTileCell(11.99, 9.99, dims))
        assertNull(MemoryPalaceBlueprintGeometry.worldToRoomTileCell(-0.01, 0.0, dims))
        assertNull(MemoryPalaceBlueprintGeometry.worldToRoomTileCell(-0.1, 3.0, dims))
        assertNull(MemoryPalaceBlueprintGeometry.worldToRoomTileCell(12.0, 3.0, dims))
        assertNull(MemoryPalaceBlueprintGeometry.worldToRoomTileCell(3.0, 10.0, dims))
        assertNull(MemoryPalaceBlueprintGeometry.worldToRoomTileCell(Double.NaN, 2.0, dims))
        assertNull(MemoryPalaceBlueprintGeometry.worldToRoomTileCell(2.0, Double.POSITIVE_INFINITY, dims))

        // 1x1 categories: CHAIR_STOOL and VASE allow 1 tile and reject 0 or >= 2 tiles
        assertTrue(
            MemoryPalaceBlueprintGeometry.validateFurniture(
                category = BlueprintFurnitureCategory.CHAIR_STOOL,
                cells = listOf(BlueprintGridPoint(0, 0)),
                dimensions = dims,
                existingWalls = emptyList(),
                existingFurniture = emptyList()
            ).isValid
        )
        assertTrue(
            MemoryPalaceBlueprintGeometry.validateFurniture(
                category = BlueprintFurnitureCategory.VASE,
                cells = listOf(BlueprintGridPoint(11, 9)),
                dimensions = dims,
                existingWalls = emptyList(),
                existingFurniture = emptyList()
            ).isValid
        )
        val multiCellChair = MemoryPalaceBlueprintGeometry.validateFurniture(
            category = BlueprintFurnitureCategory.CHAIR_STOOL,
            cells = listOf(BlueprintGridPoint(1, 1), BlueprintGridPoint(2, 1)),
            dimensions = dims,
            existingWalls = emptyList(),
            existingFurniture = emptyList()
        ) as BlueprintValidationResult.Invalid
        assertEquals(BlueprintValidationErrorCode.INVALID_FURNITURE_FOOTPRINT, multiCellChair.code)

        // Multi-tile categories: L, T, U, and zig-zag edge-connected shapes are all valid
        val lSofa = listOf(BlueprintGridPoint(1, 1), BlueprintGridPoint(1, 2), BlueprintGridPoint(2, 2))
        val tTable = listOf(
            BlueprintGridPoint(4, 1),
            BlueprintGridPoint(5, 1),
            BlueprintGridPoint(6, 1),
            BlueprintGridPoint(5, 2)
        )
        val uBed = listOf(
            BlueprintGridPoint(8, 1),
            BlueprintGridPoint(8, 2),
            BlueprintGridPoint(9, 2),
            BlueprintGridPoint(10, 2),
            BlueprintGridPoint(10, 1)
        )
        val zigZagSofa = listOf(
            BlueprintGridPoint(2, 5),
            BlueprintGridPoint(3, 5),
            BlueprintGridPoint(3, 6),
            BlueprintGridPoint(4, 6),
            BlueprintGridPoint(4, 7)
        )
        assertTrue(MemoryPalaceBlueprintGeometry.validateFurniture(BlueprintFurnitureCategory.SOFA, lSofa, dims, emptyList(), emptyList()).isValid)
        assertTrue(MemoryPalaceBlueprintGeometry.validateFurniture(BlueprintFurnitureCategory.TABLE, tTable, dims, emptyList(), emptyList()).isValid)
        assertTrue(MemoryPalaceBlueprintGeometry.validateFurniture(BlueprintFurnitureCategory.BED, uBed, dims, emptyList(), emptyList()).isValid)
        assertTrue(MemoryPalaceBlueprintGeometry.validateFurniture(BlueprintFurnitureCategory.SOFA, zigZagSofa, dims, emptyList(), emptyList()).isValid)

        // Multi-tile < 2 cells rejected
        val oneTileSofa = MemoryPalaceBlueprintGeometry.validateFurniture(
            category = BlueprintFurnitureCategory.SOFA,
            cells = listOf(BlueprintGridPoint(2, 2)),
            dimensions = dims,
            existingWalls = emptyList(),
            existingFurniture = emptyList()
        ) as BlueprintValidationResult.Invalid
        assertEquals(BlueprintValidationErrorCode.INVALID_FURNITURE_FOOTPRINT, oneTileSofa.code)

        // Diagonal corner-only contact rejected (NOT edge-connected)
        val diagonalOnly = MemoryPalaceBlueprintGeometry.validateFurniture(
            category = BlueprintFurnitureCategory.BED,
            cells = listOf(BlueprintGridPoint(2, 2), BlueprintGridPoint(3, 3)),
            dimensions = dims,
            existingWalls = emptyList(),
            existingFurniture = emptyList()
        ) as BlueprintValidationResult.Invalid
        assertEquals(BlueprintValidationErrorCode.DISCONNECTED_FURNITURE, diagonalOnly.code)

        // Two separate islands rejected
        val islands = MemoryPalaceBlueprintGeometry.validateFurniture(
            category = BlueprintFurnitureCategory.TABLE,
            cells = listOf(BlueprintGridPoint(1, 1), BlueprintGridPoint(2, 1), BlueprintGridPoint(4, 1)),
            dimensions = dims,
            existingWalls = emptyList(),
            existingFurniture = emptyList()
        ) as BlueprintValidationResult.Invalid
        assertEquals(BlueprintValidationErrorCode.DISCONNECTED_FURNITURE, islands.code)

        // Out-of-bounds cell rejected
        val outOfBounds = MemoryPalaceBlueprintGeometry.validateFurniture(
            category = BlueprintFurnitureCategory.VASE,
            cells = listOf(BlueprintGridPoint(12, 0)),
            dimensions = dims,
            existingWalls = emptyList(),
            existingFurniture = emptyList()
        ) as BlueprintValidationResult.Invalid
        assertEquals(BlueprintValidationErrorCode.OUT_OF_BOUNDS, outOfBounds.code)

        // Duplicate cell rejected
        val dupCell = MemoryPalaceBlueprintGeometry.validateFurniture(
            category = BlueprintFurnitureCategory.SOFA,
            cells = listOf(BlueprintGridPoint(2, 2), BlueprintGridPoint(2, 2), BlueprintGridPoint(3, 2)),
            dimensions = dims,
            existingWalls = emptyList(),
            existingFurniture = emptyList()
        ) as BlueprintValidationResult.Invalid
        assertEquals(BlueprintValidationErrorCode.INVALID_FURNITURE_FOOTPRINT, dupCell.code)

        // Overlap rejection vs ignoreFurnitureId on edit
        val existingChair = BlueprintFurnitureItem(
            id = "f_chair",
            roomId = "r1",
            category = BlueprintFurnitureCategory.CHAIR_STOOL,
            cells = listOf(BlueprintGridPoint(4, 4)),
            createdAt = 1L,
            modifiedAt = 1L
        )
        val overlap = MemoryPalaceBlueprintGeometry.validateFurniture(
            category = BlueprintFurnitureCategory.SOFA,
            cells = listOf(BlueprintGridPoint(4, 4), BlueprintGridPoint(5, 4)),
            dimensions = dims,
            existingWalls = emptyList(),
            existingFurniture = listOf(existingChair)
        ) as BlueprintValidationResult.Invalid
        assertEquals(BlueprintValidationErrorCode.OVERLAPPING_FURNITURE, overlap.code)

        assertTrue(
            MemoryPalaceBlueprintGeometry.validateFurniture(
                category = BlueprintFurnitureCategory.CHAIR_STOOL,
                cells = listOf(BlueprintGridPoint(4, 4)),
                dimensions = dims,
                existingWalls = emptyList(),
                existingFurniture = listOf(existingChair),
                ignoreFurnitureId = "f_chair"
            ).isValid
        )
    }

    // -------------------------------------------------------------------------
    // 2. OPTION A: SYMMETRIC WALL/FURNITURE & DIMENSION SHRINK GUARDS
    // -------------------------------------------------------------------------

    @Test
    fun furn02_optionASymmetricWallFurnitureAndDimensionBoundsRules() {
        val dims = BlueprintRoomDimensions(12, 10)
        val topFlushWall = wall("w_top", 2, 2, 6, 2)
        val leftFlushWall = wall("w_left", 2, 2, 2, 5)
        val diagWall = wall("w_diag", 0, 0, 2, 2)

        // Flush horizontal/vertical walls touching furniture tile edges/corners are ALLOWED
        val flushSofaCells = listOf(BlueprintGridPoint(2, 2), BlueprintGridPoint(3, 2))
        assertTrue(
            MemoryPalaceBlueprintGeometry.validateFurniture(
                category = BlueprintFurnitureCategory.SOFA,
                cells = flushSofaCells,
                dimensions = dims,
                existingWalls = listOf(topFlushWall, leftFlushWall),
                existingFurniture = emptyList()
            ).isValid
        )

        // Exact Liang-Barsky open-interior check for diagonal wall (0,0)->(2,2):
        // Enters open interior of (0,0) and (1,1), grazes ONLY corners of (1,0) and (0,1).
        assertTrue(MemoryPalaceBlueprintGeometry.wallSegmentCrossesCellInterior(BlueprintGridPoint(0, 0), BlueprintGridPoint(2, 2), 0, 0))
        assertTrue(MemoryPalaceBlueprintGeometry.wallSegmentCrossesCellInterior(BlueprintGridPoint(0, 0), BlueprintGridPoint(2, 2), 1, 1))
        assertFalse(MemoryPalaceBlueprintGeometry.wallSegmentCrossesCellInterior(BlueprintGridPoint(0, 0), BlueprintGridPoint(2, 2), 1, 0))
        assertFalse(MemoryPalaceBlueprintGeometry.wallSegmentCrossesCellInterior(BlueprintGridPoint(0, 0), BlueprintGridPoint(2, 2), 0, 1))

        // Corner-touching diagonal wall allows furniture in (1,0) and (0,1)
        assertTrue(
            MemoryPalaceBlueprintGeometry.validateFurniture(
                category = BlueprintFurnitureCategory.CHAIR_STOOL,
                cells = listOf(BlueprintGridPoint(1, 0)),
                dimensions = dims,
                existingWalls = listOf(diagWall),
                existingFurniture = emptyList()
            ).isValid
        )

        // Furniture crossing diagonal wall interior is REJECTED symmetrically
        val furnCross = MemoryPalaceBlueprintGeometry.validateFurniture(
            category = BlueprintFurnitureCategory.TABLE,
            cells = listOf(BlueprintGridPoint(1, 0), BlueprintGridPoint(1, 1)),
            dimensions = dims,
            existingWalls = listOf(diagWall),
            existingFurniture = emptyList()
        ) as BlueprintValidationResult.Invalid
        assertEquals(BlueprintValidationErrorCode.FURNITURE_CROSSES_WALL, furnCross.code)

        // Symmetric check: adding/updating diagonal wall crossing existing furniture is REJECTED
        val placedTable = BlueprintFurnitureItem(
            id = "f_table",
            roomId = "r1",
            category = BlueprintFurnitureCategory.TABLE,
            cells = listOf(BlueprintGridPoint(3, 3), BlueprintGridPoint(4, 3)),
            createdAt = 1L,
            modifiedAt = 1L
        )
        val wallCross = MemoryPalaceBlueprintGeometry.validateWall(
            start = BlueprintGridPoint(3, 3),
            end = BlueprintGridPoint(5, 5),
            thicknessInches = 6.0,
            dimensions = dims,
            existingWalls = emptyList(),
            existingFurniture = listOf(placedTable)
        ) as BlueprintValidationResult.Invalid
        assertEquals(BlueprintValidationErrorCode.WALL_CROSSES_FURNITURE, wallCross.code)

        // Symmetric check: axis-aligned wall flush along existing furniture edge is ALLOWED
        assertTrue(
            MemoryPalaceBlueprintGeometry.validateWall(
                start = BlueprintGridPoint(3, 3),
                end = BlueprintGridPoint(6, 3),
                thicknessInches = 6.0,
                dimensions = dims,
                existingWalls = emptyList(),
                existingFurniture = listOf(placedTable)
            ).isValid
        )

        // Dimension shrink below placed furniture cell (x=4 => requires min width 5, y=3 => requires min height 4) blocked
        val shrinkBlocked = MemoryPalaceBlueprintGeometry.validateDimensionChange(
            newWidthGridUnits = 4,
            newHeightGridUnits = 6,
            existingWalls = emptyList(),
            existingOpenings = emptyList(),
            existingFurniture = listOf(placedTable)
        ) as BlueprintValidationResult.Invalid
        assertEquals(BlueprintValidationErrorCode.DIMENSION_REDUCTION_BLOCKED, shrinkBlocked.code)
        assertTrue(shrinkBlocked.message.contains("furniture"))

        assertTrue(
            MemoryPalaceBlueprintGeometry.validateDimensionChange(
                newWidthGridUnits = 5,
                newHeightGridUnits = 4,
                existingWalls = emptyList(),
                existingOpenings = emptyList(),
                existingFurniture = listOf(placedTable)
            ).isValid
        )
    }

    // -------------------------------------------------------------------------
    // 3. AUTHENTIC v9 -> v10 MIGRATION, SQLITE CONSTRAINTS & REOPEN PERSISTENCE
    // -------------------------------------------------------------------------

    @Test
    fun furn03_authenticV9ToV10MigrationConstraintsAndReopenPersistence() = runBlocking {
        assertEquals(13, AppDatabaseContract.CURRENT_VERSION)
        val (dbName, dbFile) = createTempDbName("test_migration_v9_v10")

        val v9SchemaFile = File("schemas/com.example.data.db.AppDatabase/9.json").takeIf { it.exists() }
            ?: File("app/schemas/com.example.data.db.AppDatabase/9.json")
        assertTrue("Authentic v9 schema must exist at ${v9SchemaFile.path}", v9SchemaFile.exists())

        // Create authentic v9 SQLite database from exported 9.json
        val sqliteV9 = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        sqliteV9.version = 9
        val v9Entities = JSONObject(v9SchemaFile.readText())
            .getJSONObject("database")
            .getJSONArray("entities")
        assertEquals(26, v9Entities.length())

        for (i in 0 until v9Entities.length()) {
            val entity = v9Entities.getJSONObject(i)
            val tableName = entity.getString("tableName")
            val createSql = entity.getString("createSql").replace("\${TABLE_NAME}", tableName)
            sqliteV9.execSQL(createSql)
            val indices = entity.optJSONArray("indices")
            if (indices != null) {
                for (j in 0 until indices.length()) {
                    val idxSql = indices.getJSONObject(j)
                        .getString("createSql")
                        .replace("\${TABLE_NAME}", tableName)
                    sqliteV9.execSQL(idxSql)
                }
            }
        }

        val nowMs = 1_770_000_000_000L
        sqliteV9.execSQL("INSERT INTO `user_places` VALUES ('p_v9', 'Observatory Hill', 39.92, 32.85, 'Quiet', 'Hill', 'placemark', 'park', 1, NULL, $nowMs, $nowMs)")
        sqliteV9.execSQL("INSERT INTO `notes` VALUES ('n_v9', 'Furniture Notes', 'L-sofa near north wall', 'TEXT', 'blue', 0, 0, NULL, $nowMs, $nowMs)")
        sqliteV9.execSQL("INSERT INTO `habits` VALUES ('h_v9', 'Review Palace', '🏛️', '', 'HABIT', 'YES_NO', 'ACTIVE', 0, NULL, 0, 'DAILY', NULL, 0, '', NULL, NULL, '', NULL, '', NULL, NULL, NULL, NULL, $nowMs, $nowMs)")
        val recKey = HabitRecordEntity.buildRecordKey("h_v9", null, "2026-12-20")
        sqliteV9.execSQL("INSERT INTO `habit_records` VALUES ('rec_v9', '$recKey', 'h_v9', NULL, '2026-12-20', 'YES_NO', 1, NULL, NULL, NULL, '', 'Done', $nowMs, $nowMs)")
        sqliteV9.execSQL("INSERT INTO `expense_outings` VALUES ('out_v9', 'Lamp Purchase', '2026-12-20', 'Home Goods', 'p_v9', 'USD', 2, 4500, 0, NULL, 0, NULL, $nowMs, $nowMs)")
        sqliteV9.execSQL("INSERT INTO `mp_rooms` VALUES ('room_v9', NULL, 'Living Room', NULL, NULL, NULL, 0.0, 0, 0, NULL, $nowMs, $nowMs)")
        sqliteV9.execSQL("INSERT INTO `mp_rooms` VALUES ('room_other_v9', NULL, 'Guest Study', NULL, NULL, NULL, 0.0, 1, 0, NULL, $nowMs, $nowMs)")
        sqliteV9.execSQL("INSERT INTO `mp_room_blueprints` VALUES ('room_v9', 12, 10, $nowMs, $nowMs)")
        sqliteV9.execSQL("INSERT INTO `mp_room_blueprints` VALUES ('room_other_v9', 10, 8, $nowMs, $nowMs)")
        sqliteV9.execSQL("INSERT INTO `mp_room_walls` VALUES ('wall_v9', 'room_v9', 0, 0, 10, 0, 6.0, 0, $nowMs, $nowMs)")
        sqliteV9.execSQL("INSERT INTO `mp_wall_openings` VALUES ('open_v9', 'wall_v9', 'DOOR', 24, 24, 0, $nowMs, $nowMs)")
        sqliteV9.close()

        // Migrate v9 -> v10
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
            .fallbackToDestructiveMigration(false)
            .allowMainThreadQueries()
            .build()
            .also { extraDbs.add(it) }

        // Verify new tables and unique/FK indexes exist
        val tables = mutableSetOf<String>()
        db1.openHelper.writableDatabase.query("SELECT name FROM sqlite_master WHERE type='table'").use { c ->
            while (c.moveToNext()) tables.add(c.getString(0))
        }
        assertTrue(tables.containsAll(listOf("mp_room_furniture", "mp_furniture_cells")))

        val indexes = mutableSetOf<String>()
        db1.openHelper.writableDatabase.query("SELECT name FROM sqlite_master WHERE type='index'").use { c ->
            while (c.moveToNext()) indexes.add(c.getString(0))
        }
        assertTrue(
            indexes.containsAll(
                listOf(
                    "index_mp_room_furniture_roomId",
                    "index_mp_room_furniture_roomId_sortOrder",
                    "index_mp_room_furniture_id_roomId",
                    "index_mp_furniture_cells_furnitureId_roomId",
                    "index_mp_furniture_cells_roomId_cellX_cellY"
                )
            )
        )

        // Verify all existing v9 records & blueprint geometry survived intact
        assertEquals("Observatory Hill", db1.userPlaceDao().getPlaceById("p_v9")?.name)
        assertEquals("Furniture Notes", db1.notesDao().getNoteWithItemsById("n_v9")?.note?.title)
        assertEquals("Done", db1.habitsDao().getRecordsForHabit("h_v9").single().note)
        assertEquals(4500L, db1.expenseDao().getOutingWithItemsById("out_v9")?.outing?.totalMinorUnits)

        val mpRepo1 = MemoryPalaceRepository(db1.memoryPalaceDao(), clock = { nowMs + 1000L })
        val repo1 = MemoryPalaceBlueprintRepository(db1.memoryPalaceDao(), db1.memoryPalaceBlueprintDao(), clock = { nowMs + 1000L })
        val loadedV9 = repo1.loadBlueprint("room_v9").getOrThrow()
        assertEquals(BlueprintRoomDimensions(12, 10), loadedV9.dimensions)
        assertEquals(1, loadedV9.walls.size)
        assertEquals(1, loadedV9.openings.size)
        assertTrue(loadedV9.furniture.isEmpty())

        // Verify SQLite composite FK (furnitureId, roomId) rejects cross-room cell corruption
        val dao = db1.memoryPalaceBlueprintDao()
        val fRoomA = repo1.addFurniture("room_v9", BlueprintFurnitureCategory.CHAIR_STOOL, listOf(BlueprintGridPoint(0, 1))).getOrThrow()
        try {
            dao.upsertFurnitureCells(
                listOf(MemoryPalaceFurnitureCellEntity(furnitureId = fRoomA.id, roomId = "room_other_v9", cellX = 2, cellY = 2))
            )
            fail("Expected SQLiteConstraintException for mismatched (furnitureId, roomId) composite FK")
        } catch (_: SQLiteConstraintException) {
            // Expected
        }

        // Verify SQLite UNIQUE(roomId, cellX, cellY) rejects cell overlap across distinct furniture items
        try {
            dao.upsertFurniture(
                MemoryPalaceFurnitureEntity(id = "raw_f2", roomId = "room_v9", category = "VASE", sortOrder = 99)
            )
            dao.upsertFurnitureCells(
                listOf(MemoryPalaceFurnitureCellEntity(furnitureId = "raw_f2", roomId = "room_v9", cellX = 0, cellY = 1))
            )
            fail("Expected SQLiteConstraintException for duplicate (roomId, cellX, cellY)")
        } catch (_: SQLiteConstraintException) {
            // Expected
        } finally {
            dao.deleteFurnitureById("raw_f2")
        }

        // Persist all 5 categories, reshape Sofa keeping id, reject diagonal wall crossing furniture, verify room isolation
        val vase = repo1.addFurniture("room_v9", BlueprintFurnitureCategory.VASE, listOf(BlueprintGridPoint(11, 0))).getOrThrow()
        val sofa = repo1.addFurniture(
            "room_v9",
            BlueprintFurnitureCategory.SOFA,
            listOf(BlueprintGridPoint(2, 2), BlueprintGridPoint(2, 3), BlueprintGridPoint(3, 3))
        ).getOrThrow()
        val bed = repo1.addFurniture(
            "room_v9",
            BlueprintFurnitureCategory.BED,
            listOf(BlueprintGridPoint(7, 5), BlueprintGridPoint(8, 5), BlueprintGridPoint(8, 6), BlueprintGridPoint(9, 6), BlueprintGridPoint(9, 5))
        ).getOrThrow()
        val table = repo1.addFurniture(
            "room_v9",
            BlueprintFurnitureCategory.TABLE,
            listOf(BlueprintGridPoint(4, 7), BlueprintGridPoint(5, 7), BlueprintGridPoint(6, 7), BlueprintGridPoint(5, 8))
        ).getOrThrow()

        // Reshape sofa keeping id and overlapping part of its old cells (must delete old cells before insert in tx!)
        val reshapedSofa = repo1.updateFurnitureFootprint(
            furnitureId = sofa.id,
            cells = listOf(BlueprintGridPoint(2, 2), BlueprintGridPoint(3, 2), BlueprintGridPoint(3, 3), BlueprintGridPoint(4, 3))
        ).getOrThrow()
        assertEquals(sofa.id, reshapedSofa.id)

        // Adding a diagonal wall through the sofa interior fails WALL_CROSSES_FURNITURE
        val badWall = repo1.addWall("room_v9", BlueprintGridPoint(2, 2), BlueprintGridPoint(4, 4))
        assertTrue(badWall.isFailure)
        assertEquals(BlueprintValidationErrorCode.WALL_CROSSES_FURNITURE, (badWall.exceptionOrNull() as BlueprintValidationException).code)

        // Close & reopen DB from disk and verify every item, category, cells, and summary furnitureCount persisted
        db1.close()
        extraDbs.remove(db1)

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
            .also { extraDbs.add(it) }

        val repo2 = MemoryPalaceBlueprintRepository(db2.memoryPalaceDao(), db2.memoryPalaceBlueprintDao(), clock = { nowMs + 2000L })
        val mpRepo2 = MemoryPalaceRepository(db2.memoryPalaceDao(), clock = { nowMs + 2000L })
        val reloaded = repo2.loadBlueprint("room_v9").getOrThrow()
        assertEquals(5, reloaded.furniture.size)
        assertEquals(BlueprintFurnitureCategory.CHAIR_STOOL, reloaded.furnitureById(fRoomA.id)?.category)
        assertEquals(BlueprintFurnitureCategory.VASE, reloaded.furnitureById(vase.id)?.category)
        assertEquals(
            listOf(BlueprintGridPoint(2, 2), BlueprintGridPoint(3, 2), BlueprintGridPoint(3, 3), BlueprintGridPoint(4, 3)),
            reloaded.furnitureById(sofa.id)?.cells
        )
        assertEquals(5, reloaded.furnitureById(bed.id)?.cells?.size)
        assertEquals(4, reloaded.furnitureById(table.id)?.cells?.size)
        assertEquals(0, repo2.loadBlueprint("room_other_v9").getOrThrow().furniture.size)

        // Soft-deleting room blocks furniture mutations cleanly
        mpRepo2.softDeleteRoom("room_v9").getOrThrow()
        assertTrue(repo2.addFurniture("room_v9", BlueprintFurnitureCategory.VASE, listOf(BlueprintGridPoint(0, 0))).isFailure)
        assertTrue(repo2.updateFurnitureFootprint(sofa.id, listOf(BlueprintGridPoint(2, 2), BlueprintGridPoint(3, 2))).isFailure)
        assertTrue(repo2.deleteFurniture(sofa.id).isFailure)
    }

    // -------------------------------------------------------------------------
    // 4. COMPOSE UI (320x470 COMPACT): ALL 5 CATEGORIES, TAP/DRAG, EDIT, UNDO/REDO
    // -------------------------------------------------------------------------

    @Test
    fun furn04_composeCompact320dpFurnitureWorkflowTapDragEditSaveCancelAndUndo() = runBlocking {
        val room = repository.createRoomWithBlueprint("Atrium", 12, 10).getOrThrow()
        val topWall = repository.addWall(room.roomId, BlueprintGridPoint(1, 2), BlueprintGridPoint(8, 2)).getOrThrow()

        val vm = RoomBlueprintViewModel(repository, ioDispatcher = Dispatchers.Unconfined)
        vm.loadRoom(room.roomId)
        awaitCondition(label = "load_atrium") { vm.uiState.value.blueprint?.walls?.size == 1 }

        lateinit var canvasDensity: Density
        composeRule.setContent {
            canvasDensity = LocalDensity.current
            MyApplicationTheme {
                Box(modifier = Modifier.size(width = 320.dp, height = 470.dp)) {
                    RoomBlueprintEditorScreen(
                        viewModel = vm,
                        onNavigateBack = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()

        // Switch to FURNITURE mode on compact 320x470 screen and confirm canvas keeps comfortable height (>= 150px)
        composeRule.onNodeWithTag("blueprint_tool_furniture").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("blueprint_tool_furniture").assertIsSelected()
        composeRule.onNodeWithTag("blueprint_furniture_bar").assertIsDisplayed()
        val canvasBounds = composeRule.onNodeWithTag("blueprint_canvas").fetchSemanticsNode().size
        assertTrue("Canvas height on 320x470 must stay usable (>=140px), was ${canvasBounds.height}", canvasBounds.height >= 140)

        // All 5 furniture categories exist in the selector strip
        BlueprintFurnitureCategory.entries.forEach { cat ->
            composeRule.onNodeWithTag("blueprint_furniture_cat_${cat.storageKey.lowercase()}")
                .performScrollTo()
                .assertIsDisplayed()
        }

        // 1. Place Chair / Stool (1x1) by tapping tile (2, 2) flush against topWall
        composeRule.onNodeWithTag("blueprint_furniture_cat_chair_stool").performScrollTo().performClick()
        composeRule.waitForIdle()
        val chairTapOffset = canvasOffsetForWorld(2.5, 2.5, vm.uiState.value, canvasDensity)
        composeRule.onNodeWithTag("blueprint_canvas").performTouchInput {
            down(0, chairTapOffset)
            advanceEventTime(16L)
            up(0)
        }
        awaitCondition(label = "place_chair_tap", details = { formatFurnitureDiagnostics(vm, canvasDensity) }) {
            !vm.uiState.value.isSaving && vm.uiState.value.blueprint?.furniture?.size == 1
        }
        val chair = vm.uiState.value.blueprint!!.furniture.single()
        assertEquals(BlueprintFurnitureCategory.CHAIR_STOOL, chair.category)
        assertEquals(listOf(BlueprintGridPoint(2, 2)), chair.cells)

        // 2. Place Vase (1x1) with 1-finger drag live preview -> valid release at (5, 2) commits cleanly
        composeRule.onNodeWithTag("blueprint_furniture_cat_vase").performScrollTo().performClick()
        composeRule.waitForIdle()
        val vaseStart = canvasOffsetForWorld(4.5, 2.5, vm.uiState.value, canvasDensity)
        val vaseEnd = canvasOffsetForWorld(5.5, 2.5, vm.uiState.value, canvasDensity)
        composeRule.onNodeWithTag("blueprint_canvas").performTouchInput {
            down(0, vaseStart)
            advanceEventTime(16L)
            moveTo(0, vaseEnd)
            advanceEventTime(16L)
        }
        awaitCondition(label = "vase_live_preview", details = { formatFurnitureDiagnostics(vm, canvasDensity) }) {
            vm.uiState.value.furnitureDraft?.category == BlueprintFurnitureCategory.VASE &&
                vm.uiState.value.furnitureDraft?.cells == listOf(BlueprintGridPoint(5, 2))
        }
        composeRule.onNodeWithTag("blueprint_canvas").performTouchInput { up(0) }
        awaitCondition(label = "vase_drag_commit", details = { formatFurnitureDiagnostics(vm, canvasDensity) }) {
            !vm.uiState.value.isSaving && vm.uiState.value.blueprint?.furniture?.size == 2
        }
        val vase = vm.uiState.value.blueprint!!.furniture.first { it.category == BlueprintFurnitureCategory.VASE }
        assertEquals(listOf(BlueprintGridPoint(5, 2)), vase.cells)

        // Invalid drag onto occupied Chair cell shows error cleanly and writes nothing
        composeRule.onNodeWithTag("blueprint_canvas").performTouchInput {
            down(0, canvasOffsetForWorld(3.5, 2.5, vm.uiState.value, canvasDensity))
            advanceEventTime(16L)
            moveTo(0, canvasOffsetForWorld(2.5, 2.5, vm.uiState.value, canvasDensity))
            advanceEventTime(16L)
            up(0)
        }
        awaitCondition(label = "vase_overlap_rejected", details = { formatFurnitureDiagnostics(vm, canvasDensity) }) {
            vm.uiState.value.errorMessage != null && !vm.uiState.value.isSaving
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("blueprint_error_banner").assertIsDisplayed()
        assertEquals(2, vm.uiState.value.blueprint!!.furniture.size)

        // 3. Switch to SELECT: tapping Chair interior (2.5, 2.5) selects Chair (not flush topWall!),
        // while tapping right on topWall (2.5, 2.02) still selects topWall!
        composeRule.onNodeWithTag("blueprint_tool_select").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("blueprint_canvas").performTouchInput {
            down(0, canvasOffsetForWorld(2.5, 2.02, vm.uiState.value, canvasDensity))
            advanceEventTime(16L)
            up(0)
        }
        awaitCondition(label = "select_flush_wall", details = { formatFurnitureDiagnostics(vm, canvasDensity) }) {
            vm.uiState.value.selectedWallId == topWall.id
        }
        composeRule.onNodeWithTag("blueprint_canvas").performTouchInput {
            down(0, canvasOffsetForWorld(2.5, 2.5, vm.uiState.value, canvasDensity))
            advanceEventTime(16L)
            up(0)
        }
        awaitCondition(label = "select_flush_chair", details = { formatFurnitureDiagnostics(vm, canvasDensity) }) {
            vm.uiState.value.selectedFurnitureId == chair.id
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("blueprint_selected_furniture_summary")
            .assertTextContains("Chair / Stool · 1 tile", substring = true)

        // Move Chair keeping same id -> (2, 4)
        composeRule.onNodeWithTag("blueprint_selected_furniture_edit").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("blueprint_canvas").performTouchInput {
            down(0, canvasOffsetForWorld(2.5, 4.5, vm.uiState.value, canvasDensity))
            advanceEventTime(16L)
            up(0)
        }
        awaitCondition(label = "move_chair_keeps_id", details = { formatFurnitureDiagnostics(vm, canvasDensity) }) {
            !vm.uiState.value.isSaving &&
                vm.uiState.value.blueprint?.furnitureById(chair.id)?.cells == listOf(BlueprintGridPoint(2, 4))
        }

        // 4. Multi-tile SOFA: staged L-shape via tap + drag-paint, Save gated until valid >= 2 connected tiles
        composeRule.onNodeWithTag("blueprint_furniture_cat_sofa").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("blueprint_canvas").performTouchInput {
            down(0, canvasOffsetForWorld(2.5, 6.5, vm.uiState.value, canvasDensity))
            advanceEventTime(16L)
            up(0)
        }
        awaitCondition(label = "sofa_1_tile_invalid_save") {
            vm.uiState.value.furnitureDraft?.cells?.size == 1 &&
                vm.uiState.value.furnitureDraft?.validation?.isValid == false
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("blueprint_furniture_save").assertIsNotEnabled()

        // Drag paint across (3, 6) -> (3, 7) to form 3-tile L-shape: Save becomes enabled
        composeRule.onNodeWithTag("blueprint_canvas").performTouchInput {
            down(0, canvasOffsetForWorld(3.5, 6.5, vm.uiState.value, canvasDensity))
            advanceEventTime(16L)
            moveTo(0, canvasOffsetForWorld(3.5, 7.5, vm.uiState.value, canvasDensity))
            advanceEventTime(16L)
            up(0)
        }
        awaitCondition(label = "sofa_l_shape_valid", details = { formatFurnitureDiagnostics(vm, canvasDensity) }) {
            vm.uiState.value.furnitureDraft?.cells == listOf(
                BlueprintGridPoint(2, 6),
                BlueprintGridPoint(3, 6),
                BlueprintGridPoint(3, 7)
            ) && vm.uiState.value.furnitureDraft?.validation?.isValid == true
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("blueprint_furniture_save").assertIsEnabled().performClick()
        awaitCondition(label = "sofa_saved", details = { formatFurnitureDiagnostics(vm, canvasDensity) }) {
            !vm.uiState.value.isSaving && vm.uiState.value.blueprint?.furniture?.size == 3
        }
        val sofa = vm.uiState.value.blueprint!!.furniture.first { it.category == BlueprintFurnitureCategory.SOFA }
        assertEquals(3, sofa.tileCount)

        // 5. Edit Shape on Sofa -> add tile -> Cancel discards draft without DB/Undo change -> Re-edit & Save preserves id
        composeRule.runOnIdle { vm.selectFurniture(sofa.id) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("blueprint_selected_furniture_edit").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("blueprint_canvas").performTouchInput {
            down(0, canvasOffsetForWorld(4.5, 7.5, vm.uiState.value, canvasDensity))
            advanceEventTime(16L)
            up(0)
        }
        awaitCondition { vm.uiState.value.furnitureDraft?.cells?.size == 4 }
        composeRule.onNodeWithTag("blueprint_furniture_cancel").performClick()
        composeRule.waitForIdle()
        assertNull(vm.uiState.value.furnitureDraft)
        assertEquals(3, repository.loadBlueprint(room.roomId).getOrThrow().furnitureById(sofa.id)!!.tileCount)

        composeRule.runOnIdle { vm.selectFurniture(sofa.id) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("blueprint_selected_furniture_edit").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("blueprint_canvas").performTouchInput {
            down(0, canvasOffsetForWorld(4.5, 7.5, vm.uiState.value, canvasDensity))
            advanceEventTime(16L)
            up(0)
        }
        awaitCondition { vm.uiState.value.furnitureDraft?.cells?.size == 4 }
        composeRule.onNodeWithTag("blueprint_furniture_save").performClick()
        awaitCondition(label = "sofa_reshaped_4_tiles") {
            !vm.uiState.value.isSaving &&
                vm.uiState.value.blueprint?.furnitureById(sofa.id)?.tileCount == 4
        }

        // Single Undo restores 3-tile sofa; Redo restores 4-tile zig-zag sofa; Delete removes it
        composeRule.onNodeWithTag("blueprint_action_undo").performClick()
        awaitCondition {
            !vm.uiState.value.isSaving &&
                vm.uiState.value.blueprint?.furnitureById(sofa.id)?.tileCount == 3
        }
        assertEquals(3, repository.loadBlueprint(room.roomId).getOrThrow().furnitureById(sofa.id)!!.tileCount)

        composeRule.onNodeWithTag("blueprint_action_redo").performClick()
        awaitCondition {
            !vm.uiState.value.isSaving &&
                vm.uiState.value.blueprint?.furnitureById(sofa.id)?.tileCount == 4
        }

        composeRule.runOnIdle { vm.selectFurniture(sofa.id) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("blueprint_selected_furniture_delete").performClick()
        awaitCondition {
            !vm.uiState.value.isSaving &&
                vm.uiState.value.blueprint?.furniture?.size == 2
        }

        // Footer displays Furniture count accurately when unselected
        composeRule.runOnIdle { vm.clearSelection() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("blueprint_summary_footer")
            .assertTextContains("Furniture: 2", substring = true)

        val stages = DiagnosticRepository.getSnapshot().mapNotNull { it.stage }.toSet()
        assertTrue(stages.contains("FURNITURE_PLACED"))
        assertTrue(stages.contains("FURNITURE_EDITED"))
        assertTrue(stages.contains("FURNITURE_DELETED"))
        assertTrue(stages.contains("BLUEPRINT_SAVE_FAILED"))
    }

    // -------------------------------------------------------------------------
    // 5. TWO-FINGER PINCH / PAN ARBITRATION DURING FURNITURE PAINTING
    // -------------------------------------------------------------------------

    @Test
    fun furn05_composeTwoFingerPinchPanCancelsFurniturePaintStrokeWithoutMutatingDraftOrDb() = runBlocking {
        val room = repository.createRoomWithBlueprint("PinchFurnitureLab", 12, 10).getOrThrow()
        val vm = RoomBlueprintViewModel(repository, ioDispatcher = Dispatchers.Unconfined)
        vm.loadRoom(room.roomId)
        awaitCondition { vm.uiState.value.blueprint != null }

        lateinit var canvasDensity: Density
        composeRule.setContent {
            canvasDensity = LocalDensity.current
            MyApplicationTheme {
                RoomBlueprintEditorScreen(
                    viewModel = vm,
                    onNavigateBack = {}
                )
            }
        }
        composeRule.waitForIdle()

        // Switch to FURNITURE -> BED, stage 2 initial tiles via taps
        composeRule.onNodeWithTag("blueprint_tool_furniture").performScrollTo().performClick()
        composeRule.onNodeWithTag("blueprint_furniture_cat_bed").performScrollTo().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("blueprint_canvas").performTouchInput {
            down(0, canvasOffsetForWorld(1.5, 1.5, vm.uiState.value, canvasDensity))
            advanceEventTime(16L)
            up(0)
        }
        composeRule.onNodeWithTag("blueprint_canvas").performTouchInput {
            down(0, canvasOffsetForWorld(2.5, 1.5, vm.uiState.value, canvasDensity))
            advanceEventTime(16L)
            up(0)
        }
        awaitCondition(label = "bed_two_tiles_staged") {
            vm.uiState.value.furnitureDraft?.cells == listOf(BlueprintGridPoint(1, 1), BlueprintGridPoint(2, 1))
        }

        // Start a 1-finger drag stroke adding (3,1) -> (4,1), then drop second finger and pinch-zoom + pan!
        val f0Start = canvasOffsetForWorld(3.5, 1.5, vm.uiState.value, canvasDensity)
        val f0Step = canvasOffsetForWorld(4.5, 1.5, vm.uiState.value, canvasDensity)
        val f1Start = canvasOffsetForWorld(7.0, 4.0, vm.uiState.value, canvasDensity)
        val f0End = canvasOffsetForWorld(1.5, 1.5, vm.uiState.value, canvasDensity)
        val f1End = canvasOffsetForWorld(9.5, 5.5, vm.uiState.value, canvasDensity)

        composeRule.onNodeWithTag("blueprint_canvas").performTouchInput {
            down(0, f0Start)
            advanceEventTime(16L)
            moveTo(0, f0Step)
            advanceEventTime(16L)
        }
        awaitCondition(label = "bed_paint_stroke_active", details = { formatFurnitureDiagnostics(vm, canvasDensity) }) {
            vm.uiState.value.furnitureDraft?.cells?.size == 4
        }

        composeRule.onNodeWithTag("blueprint_canvas").performTouchInput {
            down(1, f1Start)
            advanceEventTime(16L)
        }
        awaitCondition(label = "second_finger_reverts_paint_stroke", details = { formatFurnitureDiagnostics(vm, canvasDensity) }) {
            vm.uiState.value.furnitureDraft?.cells == listOf(BlueprintGridPoint(1, 1), BlueprintGridPoint(2, 1))
        }

        composeRule.onNodeWithTag("blueprint_canvas").performTouchInput {
            updatePointerTo(0, f0End)
            updatePointerTo(1, f1End)
            move()
            advanceEventTime(16L)
            up(0)
            up(1)
        }
        awaitCondition(label = "pinch_zoom_after_furniture_stroke", details = { formatFurnitureDiagnostics(vm, canvasDensity) }) {
            vm.uiState.value.viewportZoom > 1.2f
        }
        assertEquals(listOf(BlueprintGridPoint(1, 1), BlueprintGridPoint(2, 1)), vm.uiState.value.furnitureDraft?.cells)
        assertTrue(repository.loadBlueprint(room.roomId).getOrThrow().furniture.isEmpty())
        assertFalse(vm.uiState.value.canUndo)

        // Cancel draft, switch to 1x1 CHAIR_STOOL, drag then interrupt with 2nd finger -> draft clears cleanly with zero DB write
        composeRule.onNodeWithTag("blueprint_furniture_cancel").performClick()
        composeRule.runOnIdle { vm.resetViewport() }
        composeRule.onNodeWithTag("blueprint_furniture_cat_chair_stool").performScrollTo().performClick()
        composeRule.waitForIdle()

        val c0Start = canvasOffsetForWorld(4.5, 5.5, vm.uiState.value, canvasDensity)
        val c0Step = canvasOffsetForWorld(5.5, 5.5, vm.uiState.value, canvasDensity)
        val c1Start = canvasOffsetForWorld(8.0, 2.0, vm.uiState.value, canvasDensity)
        val c0End = canvasOffsetForWorld(3.0, 5.5, vm.uiState.value, canvasDensity)
        val c1End = canvasOffsetForWorld(10.0, 2.0, vm.uiState.value, canvasDensity)

        composeRule.onNodeWithTag("blueprint_canvas").performTouchInput {
            down(0, c0Start)
            advanceEventTime(16L)
            moveTo(0, c0Step)
            advanceEventTime(16L)
        }
        awaitCondition(label = "chair_live_preview_active") {
            vm.uiState.value.furnitureDraft?.isLiveDragPreview == true
        }
        composeRule.onNodeWithTag("blueprint_canvas").performTouchInput {
            down(1, c1Start)
            advanceEventTime(16L)
            updatePointerTo(0, c0End)
            updatePointerTo(1, c1End)
            move()
            advanceEventTime(16L)
            up(0)
            up(1)
        }
        awaitCondition(label = "chair_pinch_cancels_preview") {
            vm.uiState.value.viewportZoom > 1.2f && vm.uiState.value.furnitureDraft == null
        }
        assertTrue(repository.loadBlueprint(room.roomId).getOrThrow().furniture.isEmpty())
        assertFalse(vm.uiState.value.canUndo)
    }
}
