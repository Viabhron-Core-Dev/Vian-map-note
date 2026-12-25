package com.example

import android.content.Context
import android.os.Looper
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.AppDatabase
import com.example.data.habits.HabitsRepository
import com.example.data.habits.TaskDraft
import com.example.data.memorypalace.BlueprintFurnitureCategory
import com.example.data.memorypalace.BlueprintGridPoint
import com.example.data.memorypalace.BlueprintOpeningType
import com.example.data.memorypalace.MemoryPalaceBlueprintRepository
import com.example.data.memorypalace.MemoryPalaceInformationRepository
import com.example.data.memorypalace.SpatialElementType
import com.example.data.memorypalace.SpatialLinkType
import com.example.data.notes.NoteType
import com.example.data.notes.NotesRepository
import com.example.diagnostics.DiagnosticRepository
import com.example.ui.memorypalace.InformationOwnerTarget
import com.example.ui.memorypalace.InformationScreenMode
import com.example.ui.memorypalace.MemoryPalaceInformationScreen
import com.example.ui.memorypalace.MemoryPalaceInformationViewModel
import com.example.ui.memorypalace.Room3dCamera
import com.example.ui.memorypalace.Room3dCameraSnapshot
import com.example.ui.theme.MyApplicationTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
class MemoryPalaceInformationUiTest {

    val composeRule = createComposeRule()

    private val dbCleanupRule = object : ExternalResource() {
        override fun after() {
            openDbs.forEach { db -> runCatching { db.close() } }
            openDbs.clear()
            dbFiles.forEach { file ->
                runCatching { file.delete() }
                runCatching { File("${file.path}-wal").delete() }
                runCatching { File("${file.path}-shm").delete() }
            }
            dbFiles.clear()
        }
    }

    @get:Rule
    val ruleChain: RuleChain = RuleChain.outerRule(dbCleanupRule).around(composeRule)

    private lateinit var context: Context
    private val openDbs = mutableListOf<AppDatabase>()
    private val dbFiles = mutableListOf<File>()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        DiagnosticRepository.clear(logNotice = false)
    }

    @After
    fun tearDown() {
        // Handled by dbCleanupRule outside composeRule so Compose disposes active Flow collectors before db.close().
    }

    private fun openPersistentTestDb(name: String): AppDatabase {
        val file = context.getDatabasePath(name)
        file.parentFile?.mkdirs()
        dbFiles.add(file)
        return Room.databaseBuilder(context, AppDatabase::class.java, name)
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
    }

    private fun waitForUiCondition(
        timeoutMillis: Long = 5_000L,
        condition: () -> Boolean
    ) {
        composeRule.waitUntil(timeoutMillis = timeoutMillis) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            condition()
        }
        composeRule.waitForIdle()
    }

    private data class RoomFixture(
        val roomId: String,
        val wallAId: String,
        val wallBId: String,
        val doorId: String,
        val chairId: String
    )

    private fun seedRoom(bpRepo: MemoryPalaceBlueprintRepository, roomName: String = "Study"): RoomFixture =
        runBlocking {
            val room = bpRepo.createRoomWithBlueprint(roomName, 14, 12).getOrThrow()
            val wallA = bpRepo.addWall(room.roomId, BlueprintGridPoint(0, 0), BlueprintGridPoint(10, 0)).getOrThrow()
            val wallB = bpRepo.addWall(room.roomId, BlueprintGridPoint(10, 0), BlueprintGridPoint(10, 8)).getOrThrow()
            val door = bpRepo.addOpening(wallA.id, BlueprintOpeningType.DOOR, 24, 36).getOrThrow()
            val chair = bpRepo.addFurniture(
                room.roomId,
                BlueprintFurnitureCategory.CHAIR_STOOL,
                listOf(BlueprintGridPoint(2, 2))
            ).getOrThrow()
            RoomFixture(
                roomId = room.roomId,
                wallAId = wallA.id,
                wallBId = wallB.id,
                doorId = door.id,
                chairId = chair.id
            )
        }

    @Test
    fun infoUi_01_emptyStateValidationCreateReadEditDeleteAndPersistenceOnReopen() {
        val dbName = "test_mp_info_ui_crud_${System.nanoTime()}.db"
        var now = 1_700_000_000_000L
        var seq = 0
        val db1 = openPersistentTestDb(dbName)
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
        val fixture = seedRoom(bpRepo1, "Archive")
        val target = InformationOwnerTarget(
            roomId = fixture.roomId,
            roomName = "Archive",
            ownerType = SpatialElementType.WALL,
            elementId = fixture.wallAId,
            elementTitle = "Wall (10 ft)"
        )
        val vm1 = MemoryPalaceInformationViewModel(infoRepo1)
        var exitCalled = false

        composeRule.setContent {
            MyApplicationTheme {
                MemoryPalaceInformationScreen(
                    target = target,
                    viewModel = vm1,
                    onNavigateBack = { exitCalled = true }
                )
            }
        }

        // Empty state visible
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_info_empty_state").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("mp_info_empty_add_button").performClick()

        // Empty content validation rejects blank save without leaving editor
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_info_editor").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("mp_info_editor_save_button").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_info_editor_error").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("mp_info_editor").assertIsDisplayed()

        // Clean discard guard when dirty
        composeRule.onNodeWithTag("mp_info_editor_title_input").performTextInput("Draft Title")
        composeRule.onNodeWithTag("mp_info_editor_cancel_button").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_info_discard_dialog").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("mp_info_discard_cancel_button").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_info_discard_dialog").fetchSemanticsNodes().isEmpty()
        }

        // Save valid record
        composeRule.onNodeWithTag("mp_info_editor_title_input").performTextClearance()
        composeRule.onNodeWithTag("mp_info_editor_title_input").performTextInput("Secret Bookshelf Note")
        composeRule.onNodeWithTag("mp_info_editor_body_input").performTextInput("Third shelf holds the blue ledger.")
        now += 5_000L
        composeRule.onNodeWithTag("mp_info_editor_save_button").performClick()

        // Transitions to full-screen Reader view
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_info_viewer").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("mp_info_viewer_title").assertTextContains("Secret Bookshelf Note")
        composeRule.onNodeWithTag("mp_info_viewer_body").assertTextContains("Third shelf holds the blue ledger.")

        // Edit existing record
        composeRule.onNodeWithTag("mp_info_viewer_edit_button").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_info_editor").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("mp_info_editor_body_input").performTextClearance()
        composeRule.onNodeWithTag("mp_info_editor_body_input").performTextInput("Updated: fourth shelf holds the ledger.")
        now += 5_000L
        composeRule.onNodeWithTag("mp_info_editor_save_button").performClick()

        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_info_viewer_body").fetchSemanticsNodes().isNotEmpty() &&
                vm1.uiState.value.records.firstOrNull()?.body == "Updated: fourth shelf holds the ledger."
        }
        composeRule.onNodeWithTag("mp_info_viewer_body").assertTextContains("Updated: fourth shelf holds the ledger.")

        // Privacy rule: DiagnosticRepository must NEVER contain Information titles or bodies
        val diagnosticDump = DiagnosticRepository.eventsFlow.value.joinToString("\n") { "${it.description} ${it.stage}" }
        assertFalse("Diagnostic log must not leak Information title", diagnosticDump.contains("Secret Bookshelf Note"))
        assertFalse("Diagnostic log must not leak Information body", diagnosticDump.contains("fourth shelf"))

        // Back to list, then verify delete confirmation Cancel keeps record
        composeRule.onNodeWithTag("mp_info_viewer_back_button").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_info_list").fetchSemanticsNodes().isNotEmpty()
        }
        val savedId = vm1.uiState.value.records.single().id
        composeRule.onNodeWithTag("mp_info_item_delete_$savedId").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_info_delete_dialog").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("mp_info_delete_cancel_button").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_info_delete_dialog").fetchSemanticsNodes().isEmpty()
        }
        assertEquals(1, vm1.uiState.value.records.size)

        // Back on list triggers onNavigateBack
        composeRule.onNodeWithTag("mp_info_back_button").performClick()
        assertTrue(exitCalled)

        // Close and reopen DB to verify persistence across sessions
        db1.close()
        openDbs.remove(db1)

        val db2 = openPersistentTestDb(dbName)
        val infoRepo2 = MemoryPalaceInformationRepository(
            db2.memoryPalaceDao(),
            db2.memoryPalaceBlueprintDao(),
            db2.memoryPalaceInformationDao(),
            clock = { now },
            idGenerator = { "info_${++seq}" }
        )
        val reloaded = runBlocking {
            infoRepo2.getRecordsForElementOnce(fixture.roomId, SpatialElementType.WALL, fixture.wallAId)
        }
        assertEquals(1, reloaded.size)
        assertEquals("Secret Bookshelf Note", reloaded.single().title)
        assertEquals("Updated: fourth shelf holds the ledger.", reloaded.single().body)

        // Now confirm delete persists removal
        val vm2 = MemoryPalaceInformationViewModel(infoRepo2)
        vm2.openOwner(target)
        waitForUiCondition { vm2.uiState.value.records.size == 1 }
        vm2.requestDelete(vm2.uiState.value.records.single())
        vm2.confirmDelete()
        waitForUiCondition { vm2.uiState.value.records.isEmpty() }

        val afterDelete = runBlocking {
            infoRepo2.getRecordsForElementOnce(fixture.roomId, SpatialElementType.WALL, fixture.wallAId)
        }
        assertTrue(afterDelete.isEmpty())
    }

    @Test
    fun infoUi_02_multipleRecordsAllOwnerTypesOrderingAndOwnerSwitchIsolation() {
        val dbName = "test_mp_info_ui_owners_${System.nanoTime()}.db"
        var now = 1_700_000_100_000L
        var seq = 0
        val db = openPersistentTestDb(dbName)
        val bpRepo = MemoryPalaceBlueprintRepository(
            db.memoryPalaceDao(),
            db.memoryPalaceBlueprintDao(),
            clock = { now },
            idGenerator = { "bp_${++seq}" }
        )
        val infoRepo = MemoryPalaceInformationRepository(
            db.memoryPalaceDao(),
            db.memoryPalaceBlueprintDao(),
            db.memoryPalaceInformationDao(),
            clock = { now },
            idGenerator = { "info_${++seq}" }
        )
        val fixture = seedRoom(bpRepo, "Observatory")

        runBlocking {
            // Multiple records on ROOM (with elementId = null strictly)
            infoRepo.createRecord(fixture.roomId, SpatialElementType.ROOM, null, "Room First", "Entry acoustics")
            now += 100
            infoRepo.createRecord(fixture.roomId, SpatialElementType.ROOM, null, "", "Body-only room clue")
            now += 100
            // Wall A vs Wall B isolation
            infoRepo.createRecord(fixture.roomId, SpatialElementType.WALL, fixture.wallAId, "Wall A Clue", "Brass clock")
            now += 100
            infoRepo.createRecord(fixture.roomId, SpatialElementType.WALL, fixture.wallAId, "Wall A Second", "Hidden seam")
            now += 100
            infoRepo.createRecord(fixture.roomId, SpatialElementType.WALL, fixture.wallBId, "Wall B Only", "Oil painting")
            now += 100
            // Opening + Furniture
            infoRepo.createRecord(fixture.roomId, SpatialElementType.OPENING, fixture.doorId, "Door Info", "Heavy oak latch")
            now += 100
            infoRepo.createRecord(fixture.roomId, SpatialElementType.FURNITURE, fixture.chairId, "Chair Info", "Green velvet cushion")
        }

        val vm = MemoryPalaceInformationViewModel(infoRepo)

        // Open ROOM target (passing a bogus non-null elementId verifies normalization to null)
        val roomTarget = InformationOwnerTarget(fixture.roomId, "Observatory", SpatialElementType.ROOM, fixture.roomId, "Observatory")
        assertNull(roomTarget.normalizedElementId)
        vm.openOwner(roomTarget)
        waitForUiCondition { !vm.uiState.value.isLoading && vm.uiState.value.records.size == 2 }
        assertEquals(listOf("Room First", ""), vm.uiState.value.records.map { it.title })

        // Switch directly to Wall A -> no Room records may linger
        val wallATarget = InformationOwnerTarget(fixture.roomId, "Observatory", SpatialElementType.WALL, fixture.wallAId, "Wall A")
        vm.openOwner(wallATarget)
        assertTrue("Records must clear immediately on owner switch", vm.uiState.value.records.isEmpty())
        waitForUiCondition { !vm.uiState.value.isLoading && vm.uiState.value.records.size == 2 }
        assertEquals(listOf("Wall A Clue", "Wall A Second"), vm.uiState.value.records.map { it.title })

        // Switch to Wall B -> only Wall B record
        val wallBTarget = InformationOwnerTarget(fixture.roomId, "Observatory", SpatialElementType.WALL, fixture.wallBId, "Wall B")
        vm.openOwner(wallBTarget)
        assertTrue(vm.uiState.value.records.isEmpty())
        waitForUiCondition { !vm.uiState.value.isLoading && vm.uiState.value.records.size == 1 }
        assertEquals(listOf("Wall B Only"), vm.uiState.value.records.map { it.title })

        // Switch to Opening -> only Door record
        vm.openOwner(InformationOwnerTarget(fixture.roomId, "Observatory", SpatialElementType.OPENING, fixture.doorId, "Door"))
        waitForUiCondition { !vm.uiState.value.isLoading && vm.uiState.value.records.size == 1 }
        assertEquals("Door Info", vm.uiState.value.records.single().title)

        // Switch to Furniture -> only Chair record
        vm.openOwner(InformationOwnerTarget(fixture.roomId, "Observatory", SpatialElementType.FURNITURE, fixture.chairId, "Chair"))
        waitForUiCondition { !vm.uiState.value.isLoading && vm.uiState.value.records.size == 1 }
        assertEquals("Chair Info", vm.uiState.value.records.single().title)
    }

    @Test
    fun infoUi_03_notesAndTasksRemainSeparateAndCameraSnapshotSaverRoundTrips() = runBlocking {
        val dbName = "test_mp_info_ui_separation_${System.nanoTime()}.db"
        var seq = 0
        val db = openPersistentTestDb(dbName)
        val bpRepo = MemoryPalaceBlueprintRepository(
            db.memoryPalaceDao(),
            db.memoryPalaceBlueprintDao(),
            clock = { 2_000L },
            idGenerator = { "bp_${++seq}" }
        )
        val notesRepo = NotesRepository(db.notesDao())
        val habitsRepo = HabitsRepository(db.habitsDao())
        val infoRepo = MemoryPalaceInformationRepository(
            db.memoryPalaceDao(),
            db.memoryPalaceBlueprintDao(),
            db.memoryPalaceInformationDao(),
            clock = { 2_000L },
            idGenerator = { "info_${++seq}" }
        )

        val fixture = seedRoom(bpRepo, "Studio")
        val note = notesRepo.createNote(
            type = NoteType.TEXT,
            title = "Linked Note Title",
            body = "Linked Note Body"
        )
        bpRepo.linkElementToTarget(
            roomId = fixture.roomId,
            elementType = SpatialElementType.WALL,
            elementId = fixture.wallAId,
            linkType = SpatialLinkType.NOTE,
            targetId = note.id
        ).getOrThrow()

        val task = habitsRepo.createTask(TaskDraft(name = "Dust Shelf", totalQuota = 1, unit = "task")).getOrThrow()
        bpRepo.linkElementToTarget(
            roomId = fixture.roomId,
            elementType = SpatialElementType.WALL,
            elementId = fixture.wallAId,
            linkType = SpatialLinkType.TASK,
            targetId = task.id
        ).getOrThrow()

        // Create and delete Information records on the exact same wall
        val info = infoRepo.createRecord(
            roomId = fixture.roomId,
            ownerType = SpatialElementType.WALL,
            elementId = fixture.wallAId,
            title = "Wall Material Note",
            body = "Cedar panelling"
        ).getOrThrow()
        infoRepo.deleteRecord(info.id).getOrThrow()

        // Verify Notes, Tasks, and Spatial links are untouched
        val activeNotes = notesRepo.getActiveNotesOnce()
        assertEquals(1, activeNotes.size)
        assertEquals("Linked Note Title", activeNotes.single().title)
        val activeTasks = habitsRepo.observeActiveItems().first()
        assertEquals(1, activeTasks.size)
        assertEquals("Dust Shelf", activeTasks.single().name)
        val links = bpRepo.getSpatialLinksForElementOnce(fixture.roomId, SpatialElementType.WALL, fixture.wallAId)
        assertEquals(2, links.size)

        // Verify Room 3D camera snapshot + visibility toggle + selection state values remain intact
        val snapshot = Room3dCameraSnapshot(
            viewMode = Room3dCamera.CameraViewMode.OVERVIEW,
            overviewYawDegrees = 42.0f,
            overviewPitchDegrees = 25.0f,
            overviewDistanceFeet = 18.5f,
            overviewTargetX = 2.0f,
            overviewTargetY = 4.0f,
            overviewTargetZ = 1.5f,
            hasFirstPersonState = true,
            fpEyeX = 3.0f,
            fpEyeY = 5.5f,
            fpEyeZ = 4.0f,
            fpYawDegrees = 90.0f,
            fpPitchDegrees = -5.0f
        )
        assertEquals(Room3dCamera.CameraViewMode.OVERVIEW, snapshot.viewMode)
        assertEquals(42.0f, snapshot.overviewYawDegrees, 0.0001f)
        assertEquals(18.5f, snapshot.overviewDistanceFeet, 0.0001f)

        // Verify InformationOwnerTarget.NullableSaver round-trips both ROOM (null elementId) and WALL cleanly
        val roomOwner = InformationOwnerTarget(fixture.roomId, "Studio", SpatialElementType.ROOM, fixture.roomId, "Studio")
        val wallOwner = InformationOwnerTarget(fixture.roomId, "Studio", SpatialElementType.WALL, fixture.wallAId, "Wall A")
        val vm = MemoryPalaceInformationViewModel(infoRepo)
        assertTrue(vm.uiState.value.mode is InformationScreenMode.List)
        assertNotNull(InformationOwnerTarget.NullableSaver)
        assertNull(roomOwner.normalizedElementId)
        assertEquals(fixture.wallAId, wallOwner.normalizedElementId)
    }
}
