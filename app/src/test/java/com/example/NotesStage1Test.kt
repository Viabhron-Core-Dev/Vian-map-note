package com.example

import android.app.Application
import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.os.Looper
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.AppDatabase
import com.example.data.db.AppDatabaseContract
import com.example.data.db.NoteChecklistItemEntity
import com.example.data.db.NoteEntity
import com.example.data.notes.ChecklistInsertPosition
import com.example.data.notes.NoteColor
import com.example.data.notes.NoteFormatting
import com.example.data.notes.NoteSortOrder
import com.example.data.notes.NoteType
import com.example.data.notes.NotesRepository
import com.example.host.AppHostDestination
import com.example.host.AppHostShell
import com.example.map.activation.MapActivationCoordinator
import com.example.map.activation.MapActivationState
import com.example.map.activation.MapRuntimeDependencies
import com.example.map.activation.MapRuntimeInitializer
import com.example.ui.notes.NotesBottomTab
import com.example.ui.notes.NotesFiveSlotBottomBar
import com.example.ui.notes.NotesHostScreen
import com.example.ui.notes.NotesShareHelper
import com.example.ui.notes.NotesViewModel
import com.example.ui.notes.RuledPaperMetrics
import com.example.ui.notes.computeConcaveCradleOffsetY
import com.example.ui.notes.computeRuledBackgroundLineYs
import com.example.ui.notes.computeRuledPaperMetrics
import com.example.ui.notes.createPaperTextStyle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import com.example.ui.theme.MyApplicationTheme
import kotlin.math.abs
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import java.util.Calendar
import java.util.GregorianCalendar
import java.util.TimeZone
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
class NotesStage1Test {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var app: Application
    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var repository: NotesRepository
    private var fakeNowMs: Long = 1_700_000_000_000L
    private val trackedViewModels = mutableListOf<NotesViewModel>()
    private val trackedStores = mutableListOf<ViewModelStore>()

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        context = app
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        fakeNowMs = 1_700_000_000_000L
        trackedViewModels.clear()
        trackedStores.clear()
        repository = NotesRepository(db.notesDao()) {
            fakeNowMs += 100L
            fakeNowMs
        }
    }

    @After
    fun tearDown() {
        trackedStores.forEach { it.clear() }
        runBlocking {
            trackedViewModels.forEach { vm ->
                vm.flushPendingSaveAsync()
                vm.awaitPendingPersistenceForTesting()
            }
        }
        trackedStores.clear()
        trackedViewModels.clear()
        db.close()
    }

    private fun createViewModel(
        debounceMs: Long = 50L,
        persistenceDispatcher: CoroutineDispatcher = Dispatchers.IO
    ): NotesViewModel = NotesViewModel(
        application = app,
        repository = repository,
        clock = {
            fakeNowMs += 100L
            fakeNowMs
        },
        autosaveDebounceMs = debounceMs,
        persistenceDispatcher = persistenceDispatcher
    ).also { trackedViewModels.add(it) }

    private fun awaitCondition(timeoutMs: Long = 3_000L, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        val mainLooperShadow = Shadows.shadowOf(Looper.getMainLooper())
        while (System.currentTimeMillis() < deadline) {
            mainLooperShadow.idle()
            if (condition()) return
            mainLooperShadow.idleFor(25L, TimeUnit.MILLISECONDS)
            Thread.sleep(15L)
        }
        mainLooperShadow.idle()
        assertTrue("Condition was not satisfied within ${timeoutMs}ms", condition())
    }

    @Test
    fun notes_01_migrationV3ToV4PreservesAllTenV3TablesAndValidatesNotesSchema() : Unit = runBlocking {
        assertEquals(13, AppDatabaseContract.CURRENT_VERSION)
        val dbName = "test_migration_v3_v4_${System.nanoTime()}.db"
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()
        if (dbFile.exists()) dbFile.delete()

        val sqliteV3 = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        sqliteV3.version = 3
        sqliteV3.execSQL("CREATE TABLE IF NOT EXISTS `retained_tiles` (`providerId` TEXT NOT NULL, `category` TEXT NOT NULL, `z` INTEGER NOT NULL, `x` INTEGER NOT NULL, `y` INTEGER NOT NULL, `filePath` TEXT NOT NULL, `byteSize` INTEGER NOT NULL, `checksum` TEXT NOT NULL, `fetchTimestamp` INTEGER NOT NULL, `etag` TEXT, `sourceUrl` TEXT NOT NULL, `attribution` TEXT NOT NULL, `retentionPermission` TEXT NOT NULL, `integrityStatus` TEXT NOT NULL, PRIMARY KEY(`providerId`, `category`, `z`, `x`, `y`))")
        sqliteV3.execSQL("CREATE TABLE IF NOT EXISTS `osm_pois` (`osmId` INTEGER NOT NULL, `name` TEXT NOT NULL, `category` TEXT NOT NULL, `subCategory` TEXT, `latitude` REAL NOT NULL, `longitude` REAL NOT NULL, `sourceTileZ` INTEGER NOT NULL, `sourceTileX` INTEGER NOT NULL, `sourceTileY` INTEGER NOT NULL, `tagsJson` TEXT NOT NULL, `layerName` TEXT NOT NULL, `fetchTimestamp` INTEGER NOT NULL, PRIMARY KEY(`osmId`))")
        sqliteV3.execSQL("CREATE TABLE IF NOT EXISTS `osm_buildings` (`osmId` INTEGER NOT NULL, `name` TEXT, `buildingType` TEXT NOT NULL, `heightMeters` REAL NOT NULL, `minHeightMeters` REAL NOT NULL, `sourceTileZ` INTEGER NOT NULL, `sourceTileX` INTEGER NOT NULL, `sourceTileY` INTEGER NOT NULL, `centroidLat` REAL NOT NULL, `centroidLng` REAL NOT NULL, `geometryJson` TEXT NOT NULL, PRIMARY KEY(`osmId`))")
        sqliteV3.execSQL("CREATE TABLE IF NOT EXISTS `osm_regions` (`osmId` INTEGER NOT NULL, `name` TEXT NOT NULL, `adminLevel` INTEGER NOT NULL, `boundaryType` TEXT NOT NULL, `sourceTileZ` INTEGER NOT NULL, `sourceTileX` INTEGER NOT NULL, `sourceTileY` INTEGER NOT NULL, PRIMARY KEY(`osmId`))")
        sqliteV3.execSQL("CREATE TABLE IF NOT EXISTS `osm_roads` (`osmId` INTEGER NOT NULL, `name` TEXT, `highwayClass` TEXT NOT NULL, `isOneway` INTEGER NOT NULL, `sourceTileZ` INTEGER NOT NULL, `sourceTileX` INTEGER NOT NULL, `sourceTileY` INTEGER NOT NULL, `geometryJson` TEXT NOT NULL, PRIMARY KEY(`osmId`))")
        sqliteV3.execSQL("CREATE TABLE IF NOT EXISTS `routing_graph_tiles` (`level` INTEGER NOT NULL, `tileIndex` INTEGER NOT NULL, `status` TEXT NOT NULL, `filePath` TEXT, `byteSize` INTEGER NOT NULL, `lastChecked` INTEGER NOT NULL, PRIMARY KEY(`level`, `tileIndex`))")
        sqliteV3.execSQL("CREATE TABLE IF NOT EXISTS `user_places` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `latitude` REAL NOT NULL, `longitude` REAL NOT NULL, `description` TEXT NOT NULL, `addressLabel` TEXT, `category` TEXT NOT NULL, `tagsCsv` TEXT NOT NULL, `isPlacemark` INTEGER NOT NULL, `linkedModuleRef` TEXT, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`id`))")
        sqliteV3.execSQL("CREATE INDEX IF NOT EXISTS `index_user_places_isPlacemark` ON `user_places` (`isPlacemark`)")
        sqliteV3.execSQL("CREATE INDEX IF NOT EXISTS `index_user_places_updatedAt` ON `user_places` (`updatedAt`)")
        sqliteV3.execSQL("CREATE TABLE IF NOT EXISTS `saved_routes` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `description` TEXT NOT NULL, `geometryJson` TEXT NOT NULL, `pointCount` INTEGER NOT NULL, `totalDistanceMeters` REAL NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`id`))")
        sqliteV3.execSQL("CREATE INDEX IF NOT EXISTS `index_saved_routes_updatedAt` ON `saved_routes` (`updatedAt`)")
        sqliteV3.execSQL("CREATE TABLE IF NOT EXISTS `route_waypoints` (`id` TEXT NOT NULL, `routeId` TEXT NOT NULL, `placeId` TEXT, `orderIndex` INTEGER NOT NULL, `name` TEXT NOT NULL, `latitude` REAL NOT NULL, `longitude` REAL NOT NULL, `notes` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`routeId`) REFERENCES `saved_routes`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE, FOREIGN KEY(`placeId`) REFERENCES `user_places`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL)")
        sqliteV3.execSQL("CREATE INDEX IF NOT EXISTS `index_route_waypoints_routeId` ON `route_waypoints` (`routeId`)")
        sqliteV3.execSQL("CREATE INDEX IF NOT EXISTS `index_route_waypoints_placeId` ON `route_waypoints` (`placeId`)")
        sqliteV3.execSQL("CREATE TABLE IF NOT EXISTS `saved_areas` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `latitude` REAL NOT NULL, `longitude` REAL NOT NULL, `addressLabel` TEXT NOT NULL, `locality` TEXT NOT NULL, `region` TEXT NOT NULL, `country` TEXT NOT NULL, `featureName` TEXT NOT NULL, `category` TEXT NOT NULL, `geographicDetails` TEXT NOT NULL, `nearbySummaryJson` TEXT NOT NULL, `retainedNearbyCount` INTEGER NOT NULL, `wikiTitle` TEXT, `wikiSummary` TEXT, `wikiUrl` TEXT, `wikidataId` TEXT, `sourceAttribution` TEXT NOT NULL, `dataProvenance` TEXT NOT NULL, `userNotes` TEXT NOT NULL, `tagsCsv` TEXT NOT NULL, `retrievedAt` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`id`))")
        sqliteV3.execSQL("CREATE INDEX IF NOT EXISTS `index_saved_areas_updatedAt` ON `saved_areas` (`updatedAt`)")
        sqliteV3.execSQL("CREATE INDEX IF NOT EXISTS `index_saved_areas_latitude_longitude` ON `saved_areas` (`latitude`, `longitude`)")

        // Insert representative data into ALL 10 v3 tables
        sqliteV3.execSQL("INSERT INTO `retained_tiles` VALUES ('openfreemap', 'OSM_VECTOR', 14, 1, 2, '/tmp/tile.pbf', 256, 'abc', 100, NULL, 'https://example.org', 'OSM', 'PERMITTED', 'VALID')")
        sqliteV3.execSQL("INSERT INTO `osm_pois` VALUES (101, 'Town Bakery', 'shop', 'bakery', 39.9, 32.8, 14, 1, 2, '{}', 'poi', 100)")
        sqliteV3.execSQL("INSERT INTO `osm_buildings` VALUES (201, 'Clock Tower', 'civic', 18.0, 0.0, 14, 1, 2, 39.9, 32.8, '[]')")
        sqliteV3.execSQL("INSERT INTO `osm_regions` VALUES (301, 'Central District', 8, 'administrative', 14, 1, 2)")
        sqliteV3.execSQL("INSERT INTO `osm_roads` VALUES (401, 'Market Street', 'residential', 0, 14, 1, 2, '[]')")
        sqliteV3.execSQL("INSERT INTO `routing_graph_tiles` VALUES (2, 888, 'NOT_CONFIGURED', NULL, 0, 100)")
        sqliteV3.execSQL("INSERT INTO `user_places` VALUES ('p1', 'Camp', 39.9, 32.8, 'Base camp', 'Hill', 'placemark', 'v3', 1, NULL, 100, 100)")
        sqliteV3.execSQL("INSERT INTO `saved_routes` VALUES ('r1', 'Ridge Walk', 'Loop', '[[39.9,32.8],[39.91,32.81]]', 2, 1200.0, 100, 100)")
        sqliteV3.execSQL("INSERT INTO `route_waypoints` VALUES ('wp1', 'r1', 'p1', 0, 'Start', 39.9, 32.8, 'Gate', 100)")
        sqliteV3.execSQL("INSERT INTO `saved_areas` VALUES ('a1', 'Harbor', 39.9, 32.8, 'Pier 1', 'Town', 'Region', 'Country', 'Harbor', 'bay', 'Coast', '[]', 0, NULL, NULL, NULL, NULL, 'Local OSM', 'LOCAL_ONLY', 'Saved area note', 'coast', 100, 100, 100)")
        sqliteV3.close()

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
            .allowMainThreadQueries()
            .build()

        // Verify Room schema validation passed and ALL 10 v3 tables preserved data
        assertEquals(1, migrated.retainedTileDao().getTileCount())
        assertEquals("Town Bakery", migrated.osmPoiDao().getPoiById(101)?.name)
        assertEquals(1, migrated.osmBuildingDao().getBuildingCount())
        assertEquals(1, migrated.osmRegionDao().getRegionCount())
        assertEquals(1, migrated.osmRoadDao().getRoadCount())
        assertNotNull(migrated.routingGraphTileDao().getGraphTile(2, 888))
        assertEquals("Camp", migrated.userPlaceDao().getPlaceById("p1")?.name)
        assertEquals(1, migrated.savedRouteDao().getRouteCount())
        assertEquals("Start", migrated.savedRouteDao().getRouteWithWaypoints("r1")?.waypoints?.firstOrNull()?.name)
        assertEquals("Harbor", migrated.savedAreaDao().getSavedAreaById("a1")?.name)

        // Verify indices and FK cascade on migrated v4 tables
        val writable = migrated.openHelper.writableDatabase
        val noteIndices = mutableSetOf<String>()
        writable.query("PRAGMA index_list(`notes`)").use { cursor ->
            val nameIdx = cursor.getColumnIndex("name")
            while (cursor.moveToNext()) {
                noteIndices.add(cursor.getString(nameIdx))
            }
        }
        assertTrue(noteIndices.contains("index_notes_isDeleted_isArchived_modifiedAt"))
        assertTrue(noteIndices.contains("index_notes_createdAt"))
        assertTrue(noteIndices.contains("index_notes_colorKey"))

        val itemIndices = mutableSetOf<String>()
        writable.query("PRAGMA index_list(`note_checklist_items`)").use { cursor ->
            val nameIdx = cursor.getColumnIndex("name")
            while (cursor.moveToNext()) {
                itemIndices.add(cursor.getString(nameIdx))
            }
        }
        assertTrue(itemIndices.contains("index_note_checklist_items_noteId"))
        assertTrue(itemIndices.contains("index_note_checklist_items_noteId_sortOrder"))

        // Verify FK cascade deletes checklist items when parent note is hard deleted
        migrated.notesDao().upsertNote(NoteEntity(id = "n_fk", title = "FK Test", noteType = NoteEntity.TYPE_CHECKLIST))
        migrated.notesDao().upsertChecklistItem(
            NoteChecklistItemEntity(id = "i_fk_1", noteId = "n_fk", text = "Item 1", sortOrder = 0)
        )
        assertEquals(1, migrated.notesDao().getChecklistItemsForNote("n_fk").size)
        migrated.notesDao().hardDeleteNoteById("n_fk")
        assertEquals(0, migrated.notesDao().getChecklistItemsForNote("n_fk").size)

        migrated.close()
        dbFile.delete()
    }

    @Test
    fun notes_02_repositoryNotesAndChecklistCrudOrderingCheckedPersistence() : Unit = runBlocking {
        val created = repository.createNote(type = NoteType.CHECKLIST, color = NoteColor.BLUE, title = "Groceries")
        val initialMod = created.modifiedAt

        val item1 = repository.addChecklistItem(created.id, "Apples")!!
        val item2 = repository.addChecklistItem(created.id, "Bananas")!!
        val item3 = repository.addChecklistItem(created.id, "Carrots")!!
        assertEquals(0, item1.sortOrder)
        assertEquals(1, item2.sortOrder)
        assertEquals(2, item3.sortOrder)

        val toggled = repository.toggleChecklistItem(created.id, item2.id, true)!!
        assertTrue(toggled.modifiedAt > initialMod)
        assertTrue(toggled.items.first { it.id == item2.id }.isChecked)

        val edited = repository.updateChecklistItemText(created.id, item1.id, "Green Apples")!!
        assertEquals("Green Apples", edited.items.first { it.id == item1.id }.text)

        val reordered = repository.reorderChecklistItems(created.id, listOf(item3.id, item1.id, item2.id))!!
        assertEquals(listOf("Carrots", "Green Apples", "Bananas"), reordered.items.map { it.text })

        val afterDelete = repository.deleteChecklistItem(created.id, item1.id)!!
        assertEquals(listOf("Carrots", "Bananas"), afterDelete.items.map { it.text })
        assertEquals(listOf(0, 1), afterDelete.items.map { it.sortOrder })
    }

    @Test
    fun notes_03_softDeleteUndoRestoreAndArchivedDeletedExclusion() : Unit = runBlocking {
        val active = repository.createNote(type = NoteType.TEXT, title = "Active", body = "Visible")
        val toDelete = repository.createNote(type = NoteType.TEXT, title = "To Delete", body = "Temporary")
        db.notesDao().upsertNote(
            NoteEntity(
                id = "archived_1",
                title = "Archived Note",
                body = "Hidden",
                isArchived = true,
                isDeleted = false
            )
        )

        repository.softDeleteNotes(listOf(toDelete.id))
        val rawDeleted = db.notesDao().getNoteById(toDelete.id)!!
        assertTrue(rawDeleted.isDeleted)
        assertNotNull(rawDeleted.deletedAt)

        val activeList = repository.observeActiveNotes().first()
        assertEquals(listOf(active.id), activeList.map { it.id })

        // Undo restore brings deleted note cleanly back into active list
        repository.restoreNotes(listOf(toDelete.id))
        val restoredRaw = db.notesDao().getNoteById(toDelete.id)!!
        assertFalse(restoredRaw.isDeleted)
        assertNull(restoredRaw.deletedAt)
        val afterRestore = repository.observeActiveNotes().first().map { it.id }.toSet()
        assertTrue(afterRestore.contains(active.id))
        assertTrue(afterRestore.contains(toDelete.id))
        assertFalse(afterRestore.contains("archived_1"))
    }

    @Test
    fun notes_04_emptyStateAndNewTextAndChecklistOpenInEditMode() {
        val vm = createViewModel()
        composeTestRule.setContent {
            MyApplicationTheme {
                NotesHostScreen(onReturnToMap = {}, notesViewModel = vm)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("notes_empty_state").assertIsDisplayed()

        // Tap + -> Text Note opens directly in Edit mode
        composeTestRule.onNodeWithTag("notes_bottom_nav_add").performClick()
        composeTestRule.onNodeWithTag("notes_add_chooser_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("notes_add_text_note").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("note_editor_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("note_editor_mode_badge").assertTextContains("Editing")
        composeTestRule.onNodeWithTag("note_editor_title_input").assertIsDisplayed()
        composeTestRule.onNodeWithTag("note_editor_body_input").assertIsDisplayed()

        // Back out of untouched new note -> leaves zero blank rows
        composeTestRule.onNodeWithTag("note_editor_back_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("notes_empty_state").assertIsDisplayed()

        // Tap + -> Checklist opens directly in Edit mode
        composeTestRule.onNodeWithTag("notes_bottom_nav_add").performClick()
        composeTestRule.onNodeWithTag("notes_add_checklist").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("note_editor_mode_badge").assertTextContains("Editing")
        composeTestRule.onNodeWithTag("checklist_add_item_button").assertIsDisplayed()
    }

    @Test
    fun notes_05_existingNoteOpensInViewModeAndTogglesChecklistWithoutSwitchingToEdit() {
        val (textNote, checklistNote, tentItem) = runBlocking {
            val t = repository.createNote(type = NoteType.TEXT, title = "Field Log", body = "Observed ridge trail.")
            val c = repository.createNote(type = NoteType.CHECKLIST, title = "Packing List")
            val item = repository.addChecklistItem(c.id, "Tent")!!
            Triple(t, c, item)
        }

        val vm = createViewModel()
        composeTestRule.setContent {
            MyApplicationTheme {
                NotesHostScreen(onReturnToMap = {}, notesViewModel = vm)
            }
        }
        composeTestRule.waitUntil(3_000L) {
            composeTestRule.onAllNodesWithTag("note_row_${textNote.id}").fetchSemanticsNodes().isNotEmpty()
        }

        // Existing text note opens in View mode; Edit -> Back returns to View mode first, second Back returns to list
        composeTestRule.onNodeWithTag("note_row_${textNote.id}").performClick()
        composeTestRule.waitUntil(3_000L) {
            composeTestRule.onAllNodesWithTag("note_viewer_body").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithTag("note_editor_mode_badge").assertTextContains("Viewing")
        composeTestRule.onNodeWithTag("note_viewer_body").assertTextContains("Observed ridge trail.")
        composeTestRule.onNodeWithTag("note_editor_edit_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("note_editor_mode_badge").assertTextContains("Editing")
        composeTestRule.onNodeWithTag("note_editor_back_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("note_editor_mode_badge").assertTextContains("Viewing")
        composeTestRule.onNodeWithTag("note_editor_back_button").performClick()
        composeTestRule.waitUntil(3_000L) {
            composeTestRule.onAllNodesWithTag("note_row_${checklistNote.id}").fetchSemanticsNodes().isNotEmpty()
        }

        // Existing checklist opens in View mode; toggling checkbox persists and stays in Viewing mode
        composeTestRule.onNodeWithTag("note_row_${checklistNote.id}").performClick()
        composeTestRule.waitUntil(3_000L) {
            composeTestRule.onAllNodesWithTag("checklist_checkbox_${tentItem.id}").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithTag("note_editor_mode_badge").assertTextContains("Viewing")
        composeTestRule.onNodeWithTag("checklist_checkbox_${tentItem.id}").performClick()
        composeTestRule.waitUntil(3_000L) {
            runBlocking { repository.getNoteById(checklistNote.id)?.items?.firstOrNull { it.id == tentItem.id }?.isChecked == true }
        }

        composeTestRule.onNodeWithTag("note_editor_mode_badge").assertTextContains("Viewing")
        val updated = runBlocking { repository.getNoteById(checklistNote.id)!! }
        assertTrue(updated.items.first { it.id == tentItem.id }.isChecked)
    }

    @Test
    fun notes_06_untitledFallbackTitlesDisplayOnlyAndNeverOverwriteEditableTitle() : Unit = runBlocking {
        val bodyFallback = repository.createNote(type = NoteType.TEXT, title = "", body = "  \n   First non-empty line   \nSecond")
        val emptyTextFallback = repository.createNote(type = NoteType.TEXT, title = "", body = "   ")
        val checklistFallback = repository.createNote(type = NoteType.CHECKLIST, title = "")
        repository.addChecklistItem(checklistFallback.id, "Buy Coffee")

        val titledChecklist = repository.createNote(type = NoteType.CHECKLIST, title = "Hardware Run")

        val expectedDate = NoteFormatting.formatDateYyyyMmDd(emptyTextFallback.createdAt)
        val expectedChecklistDate = "[${NoteFormatting.formatDateDdMmYyyy(checklistFallback.createdAt)}]"
        val reloadedBody = repository.getNoteById(bodyFallback.id)!!
        val reloadedEmpty = repository.getNoteById(emptyTextFallback.id)!!
        val reloadedChecklist = repository.getNoteById(checklistFallback.id)!!
        val reloadedTitledChecklist = repository.getNoteById(titledChecklist.id)!!

        assertEquals("", reloadedBody.title)
        assertEquals("First non-empty line", reloadedBody.displayTitle)
        assertEquals("", reloadedEmpty.title)
        assertEquals(expectedDate, reloadedEmpty.displayTitle)
        assertEquals("", reloadedChecklist.title)
        assertEquals(expectedChecklistDate, reloadedChecklist.displayTitle)
        assertEquals("Hardware Run", reloadedTitledChecklist.displayTitle)

        // Checklists remain searchable by item text even when untitled
        val matchesByItem = NoteFormatting.filterActiveNotes(listOf(reloadedChecklist), "Coffee")
        assertEquals(listOf(checklistFallback.id), matchesByItem.map { it.id })

        // DD/MM/YYYY fallback respects device local timezone across UTC midnight
        val cal = GregorianCalendar(TimeZone.getTimeZone("UTC")).apply {
            clear()
            set(2026, Calendar.DECEMBER, 5, 23, 30, 0)
        }
        assertEquals("05/12/2026", NoteFormatting.formatDateDdMmYyyy(cal.timeInMillis, timeZone = TimeZone.getTimeZone("UTC")))
        assertEquals("06/12/2026", NoteFormatting.formatDateDdMmYyyy(cal.timeInMillis, timeZone = TimeZone.getTimeZone("Asia/Kolkata")))
    }

    @Test
    fun notes_07_allNineColorsRenderAndPersistWithoutBlackOrGrayFallingBackToWhite() : Unit = runBlocking {
        // Default new note color is Yellow
        val defaultNote = repository.createNote(type = NoteType.TEXT, title = "Default")
        assertEquals(NoteColor.YELLOW, defaultNote.color)

        // Verify all 9 keys round-trip cleanly and Black/Gray never fall back to White
        assertEquals(9, NoteColor.orderedColors.size)
        NoteColor.orderedColors.forEach { color ->
            assertEquals(color, NoteColor.fromKey(color.key))
            val saved = repository.createNote(type = NoteType.TEXT, color = color, title = "Color ${color.displayName}")
            val loaded = repository.getNoteById(saved.id)!!
            assertEquals(color, loaded.color)
        }
        assertFalse(NoteColor.BLACK == NoteColor.WHITE)
        assertFalse(NoteColor.GRAY == NoteColor.WHITE)
        assertFalse(NoteColor.BLACK.saturatedStrip == NoteColor.WHITE.saturatedStrip)
        assertFalse(NoteColor.GRAY.saturatedStrip == NoteColor.WHITE.saturatedStrip)
        assertFalse(NoteColor.BLACK.editorHeaderBackground == NoteColor.WHITE.editorHeaderBackground)
        assertFalse(NoteColor.GRAY.editorHeaderBackground == NoteColor.WHITE.editorHeaderBackground)

        // Contrast sanity on Black, Gray, White, Yellow, Orange headers
        listOf(NoteColor.BLACK, NoteColor.GRAY, NoteColor.WHITE, NoteColor.YELLOW, NoteColor.ORANGE).forEach { c ->
            assertTrue(c.editorHeaderForeground != c.editorHeaderBackground)
            assertTrue(c.editorPaperText != c.editorPaperBackground)
        }
    }

    @Test
    fun notes_08_fourSortingModesDeterministicAndCaseInsensitive() : Unit = runBlocking {
        fakeNowMs = 1_700_000_000_000L
        // Create notes in specific order
        val nGrayAlpha = repository.createNote(type = NoteType.TEXT, color = NoteColor.GRAY, title = "beta")
        val nBlackAlpha = repository.createNote(type = NoteType.TEXT, color = NoteColor.BLACK, title = "Alpha")
        val nWhiteFallback = repository.createNote(type = NoteType.TEXT, color = NoteColor.WHITE, title = "", body = "charlie line")

        // Modify nWhiteFallback last? No, let's set explicit modified order:
        repository.updateNoteColor(nGrayAlpha.id, NoteColor.GRAY) // updates modifiedAt latest among these 3

        val notes = repository.getActiveNotesOnce()

        val byModified = NoteFormatting.sortNotes(notes, NoteSortOrder.MODIFIED).map { it.id }
        assertEquals(listOf(nGrayAlpha.id, nWhiteFallback.id, nBlackAlpha.id), byModified)

        val byCreated = NoteFormatting.sortNotes(notes, NoteSortOrder.CREATED).map { it.id }
        assertEquals(listOf(nWhiteFallback.id, nBlackAlpha.id, nGrayAlpha.id), byCreated)

        val byAlpha = NoteFormatting.sortNotes(notes, NoteSortOrder.ALPHABETICAL).map { it.displayTitle }
        assertEquals(listOf("Alpha", "beta", "charlie line"), byAlpha)

        val byColor = NoteFormatting.sortNotes(notes, NoteSortOrder.COLOR).map { it.color }
        assertEquals(listOf(NoteColor.WHITE, NoteColor.BLACK, NoteColor.GRAY), byColor)
    }

    @Test
    fun notes_09_searchAcrossTitleBodyAndChecklistExcludesDeletedAndArchived() : Unit = runBlocking {
        val titleMatch = repository.createNote(type = NoteType.TEXT, title = "Passport Renewal", body = "Embassy")
        val bodyMatch = repository.createNote(type = NoteType.TEXT, title = "Trip Prep", body = "Pack passport adapter")
        val checklistMatch = repository.createNote(type = NoteType.CHECKLIST, title = "Bag")
        repository.addChecklistItem(checklistMatch.id, "Verify passport validity")
        val deletedMatch = repository.createNote(type = NoteType.TEXT, title = "Old Passport")
        repository.softDeleteNotes(listOf(deletedMatch.id))
        db.notesDao().upsertNote(
            NoteEntity(id = "arch_p", title = "Archived Passport", body = "passport", isArchived = true)
        )

        val vm = createViewModel()
        composeTestRule.setContent {
            MyApplicationTheme {
                NotesHostScreen(onReturnToMap = {}, notesViewModel = vm)
            }
        }
        composeTestRule.waitForIdle()

        vm.toggleSearch(true)
        vm.updateSearchQuery("passport")
        composeTestRule.waitForIdle()

        val matchedIds = vm.uiState.value.visibleNotes.map { it.id }.toSet()
        assertEquals(setOf(titleMatch.id, bodyMatch.id, checklistMatch.id), matchedIds)

        vm.updateSearchQuery("   ")
        composeTestRule.waitForIdle()
        assertEquals(3, vm.uiState.value.visibleNotes.size)
    }

    @Test
    fun notes_10_checklistAddItemDialogNextCancelOkBehavior() {
        val vm = createViewModel()
        composeTestRule.setContent {
            MyApplicationTheme {
                NotesHostScreen(onReturnToMap = {}, notesViewModel = vm)
            }
        }
        composeTestRule.waitForIdle()

        // Create new checklist (opens directly in Edit mode)
        composeTestRule.onNodeWithTag("notes_bottom_nav_add").performClick()
        composeTestRule.onNodeWithTag("notes_add_checklist").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("checklist_add_item_button").performClick()
        composeTestRule.onNodeWithTag("checklist_item_dialog").assertIsDisplayed()

        // NEXT saves Milk, clears dialog, keeps dialog open
        composeTestRule.onNodeWithTag("checklist_item_dialog_input").performTextInput("Milk")
        composeTestRule.onNodeWithTag("checklist_item_dialog_next").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("checklist_item_dialog").assertIsDisplayed()

        // NEXT saves Eggs, keeps dialog open
        composeTestRule.onNodeWithTag("checklist_item_dialog_input").performTextInput("Eggs")
        composeTestRule.onNodeWithTag("checklist_item_dialog_next").performClick()
        composeTestRule.waitForIdle()

        // Typing Temp and pressing CANCEL discards Temp but preserves Milk and Eggs
        composeTestRule.onNodeWithTag("checklist_item_dialog_input").performTextInput("Temp Unsaved")
        composeTestRule.onNodeWithTag("checklist_item_dialog_cancel").performClick()
        composeTestRule.waitForIdle()
        assertEquals(0, composeTestRule.onAllNodesWithTag("checklist_item_dialog").fetchSemanticsNodes().size)

        // Reopen, add Bread, tap OK -> saves Bread and closes
        composeTestRule.onNodeWithTag("checklist_add_item_button").performClick()
        composeTestRule.onNodeWithTag("checklist_item_dialog_input").performTextInput("Bread")
        composeTestRule.onNodeWithTag("checklist_item_dialog_ok").performClick()
        composeTestRule.waitForIdle()
        assertEquals(0, composeTestRule.onAllNodesWithTag("checklist_item_dialog").fetchSemanticsNodes().size)

        val openedNoteId = vm.uiState.value.editor!!.note.id
        awaitCondition {
            runBlocking { repository.getNoteById(openedNoteId)?.items?.size == 3 }
        }
        val saved = runBlocking { repository.getNoteById(openedNoteId)!! }
        // Each Top Add invocation inserts at the beginning while preserving NEXT position
        assertEquals(listOf("Bread", "Eggs", "Milk"), saved.items.map { it.text })
    }

    @Test
    fun notes_11_undoRedoCoversTitleBodyColorAndChecklistChanges() {
        val (note, item) = runBlocking {
            val n = repository.createNote(type = NoteType.CHECKLIST, color = NoteColor.YELLOW, title = "Start Title")
            val i = repository.addChecklistItem(n.id, "First Step")!!
            n to i
        }

        val vm = createViewModel()
        vm.openExistingNote(note.id)
        awaitCondition {
            vm.uiState.value.editor != null
        }
        vm.enterEditMode()

        assertFalse(vm.uiState.value.editor!!.canUndo)
        assertFalse(vm.uiState.value.editor!!.canRedo)

        // No-op title update must NOT create undo history
        vm.updateEditorTitle("Start Title")
        assertFalse(vm.uiState.value.editor!!.canUndo)

        vm.updateEditorTitle("Edited Title")
        vm.updateEditorColor(NoteColor.PURPLE)
        vm.toggleChecklistItemInViewOrEdit(item.id)
        vm.openAddChecklistItemDialog()
        vm.updateChecklistDialogText("Second Step")
        vm.confirmChecklistDialogOk()

        assertEquals("Edited Title", vm.uiState.value.editor!!.note.title)
        assertEquals(NoteColor.PURPLE, vm.uiState.value.editor!!.note.color)
        assertEquals(2, vm.uiState.value.editor!!.note.items.size)
        assertTrue(vm.uiState.value.editor!!.canUndo)

        // Undo step by step
        vm.undoEditorChange() // undo Second Step add
        assertEquals(1, vm.uiState.value.editor!!.note.items.size)
        vm.undoEditorChange() // undo check toggle
        assertFalse(vm.uiState.value.editor!!.note.items.first().isChecked)
        vm.undoEditorChange() // undo color Purple -> Yellow
        assertEquals(NoteColor.YELLOW, vm.uiState.value.editor!!.note.color)
        vm.undoEditorChange() // undo title -> Start Title
        assertEquals("Start Title", vm.uiState.value.editor!!.note.title)
        assertFalse(vm.uiState.value.editor!!.canUndo)
        assertTrue(vm.uiState.value.editor!!.canRedo)

        // Redo restores step cleanly
        vm.redoEditorChange()
        assertEquals("Edited Title", vm.uiState.value.editor!!.note.title)
        awaitCondition {
            runBlocking { repository.getNoteById(note.id)?.title } == "Edited Title"
        }
        runBlocking { vm.awaitPendingPersistenceForTesting() }
        val persisted = runBlocking { repository.getNoteById(note.id)!! }
        assertEquals("Edited Title", persisted.title)
    }

    @Test
    fun notes_12_multiSelectEntrySelectionBulkColorAndSoftDeleteWithUndo() {
        val (n1, n2) = runBlocking {
            repository.createNote(type = NoteType.TEXT, title = "Note One", body = "One") to
                repository.createNote(type = NoteType.TEXT, title = "Note Two", body = "Two")
        }

        val vm = createViewModel()
        composeTestRule.setContent {
            MyApplicationTheme {
                NotesHostScreen(onReturnToMap = {}, notesViewModel = vm)
            }
        }
        composeTestRule.waitUntil(3_000L) {
            composeTestRule.onAllNodesWithTag("note_row_${n1.id}").fetchSemanticsNodes().isNotEmpty()
        }

        // Long-press enters multi-select
        composeTestRule.onNodeWithTag("note_row_${n1.id}").performTouchInput { longClick() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("notes_bulk_action_bar").assertIsDisplayed()

        // Select second row and change color to Black
        composeTestRule.onNodeWithTag("note_row_${n2.id}").performClick()
        composeTestRule.onNodeWithTag("notes_bulk_color_button").performClick()
        composeTestRule.onNodeWithTag("notes_bulk_color_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("note_color_swatch_black").performClick()
        awaitCondition { !vm.uiState.value.isSelectionMode }
        composeTestRule.waitForIdle()

        assertEquals(NoteColor.BLACK, runBlocking { repository.getNoteById(n1.id)!!.color })
        assertEquals(NoteColor.BLACK, runBlocking { repository.getNoteById(n2.id)!!.color })
        assertFalse(vm.uiState.value.isSelectionMode)

        // Re-select and delete -> Undo snackbar restores both notes
        composeTestRule.onNodeWithTag("note_row_${n1.id}").performTouchInput { longClick() }
        composeTestRule.onNodeWithTag("note_row_${n2.id}").performClick()
        composeTestRule.onNodeWithTag("notes_bulk_delete_button").performClick()
        composeTestRule.waitUntil(3_000L) {
            composeTestRule.onAllNodesWithTag("notes_empty_state").fetchSemanticsNodes().isNotEmpty()
        }

        composeTestRule.onNodeWithTag("notes_empty_state").assertIsDisplayed()
        composeTestRule.onNodeWithText("Undo").performClick()
        awaitCondition {
            runBlocking {
                repository.getNoteById(n1.id)?.isDeleted == false &&
                    repository.getNoteById(n2.id)?.isDeleted == false
            }
        }

        assertFalse(runBlocking { repository.getNoteById(n1.id)!!.isDeleted })
        assertFalse(runBlocking { repository.getNoteById(n2.id)!!.isDeleted })
    }

    @Test
    fun notes_13_shareIntentFormatsTitleBodyAndChecklistContent() : Unit = runBlocking {
        val textNote = repository.createNote(
            type = NoteType.TEXT,
            title = "Packing",
            body = "Passport\nCharger"
        )
        val textIntent = NotesShareHelper.buildShareIntent(textNote)
        assertEquals(Intent.ACTION_SEND, textIntent.action)
        assertEquals("text/plain", textIntent.type)
        assertEquals("Packing", textIntent.getStringExtra(Intent.EXTRA_SUBJECT))
        assertEquals("Packing\n\nPassport\nCharger", textIntent.getStringExtra(Intent.EXTRA_TEXT))

        val checklist = repository.createNote(type = NoteType.CHECKLIST, title = "Errands")
        val item1 = repository.addChecklistItem(checklist.id, "Post Office")!!
        repository.addChecklistItem(checklist.id, "Pharmacy")
        val updatedChecklist = repository.toggleChecklistItem(checklist.id, item1.id, true)!!

        val checklistIntent = NotesShareHelper.buildShareIntent(updatedChecklist)
        assertEquals("Errands", checklistIntent.getStringExtra(Intent.EXTRA_SUBJECT))
        assertEquals(
            "Errands\n\n[x] Post Office\n[ ] Pharmacy",
            checklistIntent.getStringExtra(Intent.EXTRA_TEXT)
        )
    }

    @Test
    fun notes_14_autosaveNavigationWriteOrderingAndUnsavedDiscard() {
        val vm = createViewModel(debounceMs = 150L)
        vm.createNewNote(NoteType.TEXT)
        vm.updateEditorTitle("First")
        vm.updateEditorBody("Body v1")
        vm.updateEditorTitle("Final Title")
        vm.updateEditorBody("Final Body")
        val draftId = vm.uiState.value.editor!!.note.id

        // Immediate close flushes the latest state without stale earlier values overwriting it
        runBlocking { vm.closeEditorSafely() }
        val persisted = runBlocking { repository.getNoteById(draftId)!! }
        assertEquals("Final Title", persisted.title)
        assertEquals("Final Body", persisted.body)

        // Discarding an autosaved new draft removes it completely
        vm.createNewNote(NoteType.TEXT)
        vm.updateEditorBody("Temporary draft")
        val tempId = vm.uiState.value.editor!!.note.id
        awaitCondition {
            runBlocking { repository.getNoteById(tempId) != null }
        }
        assertNotNull(runBlocking { repository.getNoteById(tempId) })
        vm.discardEditorChangesOrNewNote()
        awaitCondition {
            runBlocking { repository.getNoteById(tempId) == null }
        }
        assertNull(runBlocking { repository.getNoteById(tempId) })
    }

    @Test
    fun notes_15_ab1IndependenceAndStage2TabsRemainClean() {
        val sdkInitCalls = AtomicInteger(0)
        val coordinator = MapActivationCoordinator(
            runtimeInitializer = MapRuntimeInitializer { sdkInitCalls.incrementAndGet() },
            dependenciesFactory = { ctx -> MapRuntimeDependencies(ctx) },
            activeSessionContent = { _, _, _, _, _ ->
                androidx.compose.material3.Text("Map Active UI")
            }
        )

        composeTestRule.setContent {
            MyApplicationTheme {
                AppHostShell(
                    initialDestination = AppHostDestination.NOTES,
                    mapFeature = coordinator
                )
            }
        }
        composeTestRule.waitForIdle()

        assertEquals(MapActivationState.Inactive, coordinator.state.value)
        assertEquals(0, sdkInitCalls.get())
        composeTestRule.onNodeWithTag("notes_workspace_screen").assertIsDisplayed()

        // Switch through Habits foundation and remaining Stage-2 placeholder tabs
        composeTestRule.onNodeWithTag("notes_bottom_nav_habits").performClick()
        composeTestRule.onNodeWithTag("habits_tab_root").assertIsDisplayed()
        composeTestRule.onNodeWithTag("notes_bottom_nav_expense").performClick()
        composeTestRule.onNodeWithTag("expense_tab_root").assertIsDisplayed()
        composeTestRule.onNodeWithTag("notes_bottom_nav_calendar").performClick()
        composeTestRule.onNodeWithTag("calendar_tab_root").assertIsDisplayed()
        composeTestRule.onNodeWithTag("notes_bottom_nav_notes").performClick()
        composeTestRule.onNodeWithTag("notes_workspace_screen").assertIsDisplayed()

        // Still never touched Map runtime
        assertEquals(0, sdkInitCalls.get())

        // Return to Map activates Map cleanly
        composeTestRule.onNodeWithTag("notes_return_to_map_button").performClick()
        composeTestRule.waitForIdle()
        assertEquals(MapActivationState.Active, coordinator.state.value)
        assertEquals(1, sdkInitCalls.get())
        composeTestRule.onNodeWithText("Map Active UI").assertIsDisplayed()
    }

    @Test
    fun notes_16_checklistDualAddItemControlsEmptyScrollableAndHiddenInViewMode() {
        val vm = createViewModel()
        composeTestRule.setContent {
            MyApplicationTheme {
                NotesHostScreen(onReturnToMap = {}, notesViewModel = vm)
            }
        }
        composeTestRule.waitForIdle()

        // Create empty checklist -> opens directly in Edit mode with BOTH Add Item rows and zero empty-state message
        composeTestRule.onNodeWithTag("notes_bottom_nav_add").performClick()
        composeTestRule.onNodeWithTag("notes_add_checklist").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("checklist_add_item_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("checklist_add_item_bottom_button").assertIsDisplayed()
        assertEquals(0, composeTestRule.onAllNodesWithText("No items yet").fetchSemanticsNodes().size)

        // Verify modest ColorNote-style vertical gap (~56dp) instead of pinning bottom Add Item to screen bottom
        val topAddBounds = composeTestRule.onNodeWithTag("checklist_add_item_button").getUnclippedBoundsInRoot()
        val bottomAddBounds = composeTestRule.onNodeWithTag("checklist_add_item_bottom_button").getUnclippedBoundsInRoot()
        val verticalGap = bottomAddBounds.top - topAddBounds.bottom
        assertTrue("Expected modest gap (~56dp), got $verticalGap", verticalGap >= 40.dp && verticalGap <= 96.dp)

        // Top Add Item opens dialog with NEXT + CANCEL + OK
        composeTestRule.onNodeWithTag("checklist_add_item_button").performClick()
        composeTestRule.onNodeWithTag("checklist_item_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("checklist_item_dialog_input").performTextInput("Top Item")
        composeTestRule.onNodeWithTag("checklist_item_dialog_next").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("checklist_item_dialog_input").performTextInput("Discarded Text")
        composeTestRule.onNodeWithTag("checklist_item_dialog_cancel").performClick()
        composeTestRule.waitForIdle()

        // Bottom Add Item opens the exact same dialog and saves via OK
        composeTestRule.onNodeWithTag("checklist_add_item_bottom_button").performClick()
        composeTestRule.onNodeWithTag("checklist_item_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("checklist_item_dialog_input").performTextInput("Bottom Item")
        composeTestRule.onNodeWithTag("checklist_item_dialog_ok").performClick()
        composeTestRule.waitForIdle()

        val checklistId = vm.uiState.value.editor!!.note.id
        awaitCondition {
            runBlocking { repository.getNoteById(checklistId)?.items?.size == 2 }
        }
        assertEquals(
            listOf("Top Item", "Bottom Item"),
            runBlocking { repository.getNoteById(checklistId)!!.items.map { it.text } }
        )

        // Switching to View mode hides both Add Item controls
        composeTestRule.onNodeWithTag("note_editor_done_button").performClick()
        composeTestRule.waitUntil(3_000L) {
            vm.uiState.value.editor?.isEditing == false
        }
        assertEquals(0, composeTestRule.onAllNodesWithTag("checklist_add_item_button").fetchSemanticsNodes().size)
        assertEquals(0, composeTestRule.onAllNodesWithTag("checklist_add_item_bottom_button").fetchSemanticsNodes().size)

        // Add many items so bottom Add Item sits at the end of the scrollable list (not a fixed overlay)
        runBlocking {
            for (i in 3..25) {
                repository.addChecklistItem(checklistId, "Scrollable Item $i")
            }
        }
        awaitCondition {
            vm.uiState.value.allActiveNotes.firstOrNull { it.id == checklistId }?.items?.size == 25
        }
        vm.openExistingNote(checklistId)
        awaitCondition { vm.uiState.value.editor?.note?.items?.size == 25 }
        vm.enterEditMode()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("checklist_add_item_button").assertIsDisplayed()
        // Bottom Add Item is below the 25 items in the scrollable list (not pinned as an overlay)
        assertTrue(
            composeTestRule.onAllNodesWithTag("checklist_add_item_bottom_button").fetchSemanticsNodes().isEmpty()
        )
        composeTestRule.onNodeWithTag("checklist_edit_list").performScrollToIndex(26)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("checklist_add_item_bottom_button").assertIsDisplayed()
    }

    @Test
    fun notes_17_ruledPaperPositioningWrappedParagraphsViewEditAndLongScroll() {
        val longBody = buildString {
            append("Wrapped paragraph line that should wrap naturally across multiple visual lines on mobile widths without drifting away from its horizontal rules.\n\n\n")
            for (i in 1..45) {
                append("Notebook entry line $i\n")
            }
        }
        val note = runBlocking {
            repository.createNote(type = NoteType.TEXT, title = "Ruled Test", body = longBody)
        }

        val vm = createViewModel()
        lateinit var capturedMetrics: RuledPaperMetrics
        composeTestRule.setContent {
            val density = LocalDensity.current
            val topPadPx = with(density) { 8.dp.roundToPx().toFloat() }
            val style = createPaperTextStyle(NoteColor.DEFAULT.editorPaperText)
            capturedMetrics = computeRuledPaperMetrics(
                textMeasurer = rememberTextMeasurer(),
                style = style,
                topOffsetPx = topPadPx
            )
            MyApplicationTheme {
                NotesHostScreen(onReturnToMap = {}, notesViewModel = vm)
            }
        }
        composeTestRule.waitUntil(3_000L) {
            composeTestRule.onAllNodesWithTag("note_row_${note.id}").fetchSemanticsNodes().isNotEmpty()
        }

        composeTestRule.onNodeWithTag("note_row_${note.id}").performClick()
        composeTestRule.waitUntil(3_000L) {
            composeTestRule.onAllNodesWithTag("note_viewer_body").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithTag("note_paper_surface").assertIsDisplayed()
        composeTestRule.onNodeWithTag("note_paper_background").assertIsDisplayed()

        // Measure actual live View-mode TextLayoutResult and verify every line baseline aligns with RuledPaperBackground
        val viewLayouts = mutableListOf<TextLayoutResult>()
        val viewNode = composeTestRule.onNodeWithTag("note_viewer_body").fetchSemanticsNode()
        assertTrue(viewNode.config[SemanticsActions.GetTextLayoutResult].action?.invoke(viewLayouts) == true)
        val viewLayout = viewLayouts.first()
        assertTrue("Long wrapped note should span >= 48 visual lines", viewLayout.lineCount >= 48)

        val surfaceBounds = composeTestRule.onNodeWithTag("note_paper_surface").getUnclippedBoundsInRoot()
        val surfaceHeightPx = with(composeTestRule.density) { (surfaceBounds.bottom - surfaceBounds.top).toPx() }
        val backgroundBounds = composeTestRule.onNodeWithTag("note_paper_background").getUnclippedBoundsInRoot()
        assertEquals(surfaceBounds.top.value, backgroundBounds.top.value, 0.5f)
        assertEquals(surfaceBounds.bottom.value, backgroundBounds.bottom.value, 0.5f)

        val ruleYs = computeRuledBackgroundLineYs(
            firstRuleYFromTopPx = capturedMetrics.firstRuleYFromTopPx,
            pitchPx = capturedMetrics.pitchPx,
            totalHeightPx = surfaceHeightPx
        )
        assertTrue(ruleYs.size >= viewLayout.lineCount)
        for (lineIdx in 0 until viewLayout.lineCount) {
            val actualBaselineFromSurfaceTop = capturedMetrics.topOffsetPx + viewLayout.getLineBaseline(lineIdx)
            val delta = ruleYs[lineIdx] - actualBaselineFromSurfaceTop
            assertEquals(
                "Drift at line $lineIdx: expected rule offset ${capturedMetrics.ruleOffsetFromBaselinePx}, got $delta",
                capturedMetrics.ruleOffsetFromBaselinePx,
                delta,
                1.0f
            )
            assertTrue("Rule at line $lineIdx must stay snug below baseline", delta in 0f..(capturedMetrics.pitchPx * 0.18f))
        }

        composeTestRule.onNodeWithTag("note_paper_scroll_container").performTouchInput { swipeUp() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("note_paper_surface").assertIsDisplayed()
        composeTestRule.onNodeWithTag("note_paper_background").assertIsDisplayed()

        composeTestRule.onNodeWithTag("note_editor_edit_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("note_paper_surface").assertIsDisplayed()
        composeTestRule.onNodeWithTag("note_paper_background").assertIsDisplayed()
        composeTestRule.onNodeWithTag("note_editor_body_input").assertIsDisplayed()

        val editLayouts = mutableListOf<TextLayoutResult>()
        val editNode = composeTestRule.onNodeWithTag("note_editor_body_input").fetchSemanticsNode()
        assertTrue(editNode.config[SemanticsActions.GetTextLayoutResult].action?.invoke(editLayouts) == true)
        val editLayout = editLayouts.first()
        assertTrue("Edit-mode wrapped note should span >= 48 visual lines", editLayout.lineCount >= 48)
        for (lineIdx in 0 until editLayout.lineCount) {
            val actualBaselineFromSurfaceTop = capturedMetrics.topOffsetPx + editLayout.getLineBaseline(lineIdx)
            val delta = ruleYs[lineIdx] - actualBaselineFromSurfaceTop
            assertEquals(
                "Edit-mode drift at line $lineIdx: expected ${capturedMetrics.ruleOffsetFromBaselinePx}, got $delta",
                capturedMetrics.ruleOffsetFromBaselinePx,
                delta,
                1.0f
            )
        }

        composeTestRule.onNodeWithTag("note_paper_scroll_container").performTouchInput { swipeUp() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("note_paper_surface").assertIsDisplayed()
        composeTestRule.onNodeWithTag("note_paper_background").assertIsDisplayed()
    }

    @Test
    fun notes_18_allNineNoteColorsHaveDistinctNonHardcodedRuleColors() {
        val colors = NoteColor.orderedColors
        assertEquals(9, colors.size)

        // Each color has its own distinct rule line color (not one hardcoded yellow for all)
        val distinctRuleColors = colors.map { it.editorRuleLineColor }.toSet()
        assertEquals(9, distinctRuleColors.size)

        colors.forEach { color ->
            assertTrue(
                "${color.displayName} rule line must have visible opacity",
                color.editorRuleLineColor.alpha >= 0.20f
            )
            assertTrue(
                "${color.displayName} rule line must remain distinct from paper background",
                color.editorRuleLineColor != color.editorPaperBackground
            )
            assertTrue(
                "${color.displayName} rule line must remain softer than primary text",
                color.editorRuleLineColor.alpha < 0.60f && color.editorRuleLineColor != color.editorPaperText
            )
        }
    }

    @Test
    fun notes_19_concaveBottomBarGeometryNavigationSmallScreenAndMultiSelect() {
        // 1. Verify concave cradle curve math: flat shoulders, symmetric smooth valley, deep center nadir
        val centerX = 500f
        val halfSpan = 120f
        val depth = 96f
        assertEquals(0f, computeConcaveCradleOffsetY(0f, centerX, halfSpan, depth), 0.01f)
        assertEquals(0f, computeConcaveCradleOffsetY(centerX - halfSpan, centerX, halfSpan, depth), 0.01f)
        assertEquals(0f, computeConcaveCradleOffsetY(centerX + halfSpan, centerX, halfSpan, depth), 0.01f)
        assertEquals(depth, computeConcaveCradleOffsetY(centerX, centerX, halfSpan, depth), 0.01f)
        val leftQuarter = computeConcaveCradleOffsetY(centerX - 60f, centerX, halfSpan, depth)
        val rightQuarter = computeConcaveCradleOffsetY(centerX + 60f, centerX, halfSpan, depth)
        assertTrue(leftQuarter > 0f && leftQuarter < depth)
        assertEquals(leftQuarter, rightQuarter, 0.05f)

        // 2. Verify host screen navigation, raised +, selection semantics, and multi-select switch
        runBlocking { repository.createNote(type = NoteType.TEXT, title = "Concave Test Note", body = "Body") }
        val vm = createViewModel()
        composeTestRule.setContent {
            MyApplicationTheme {
                NotesHostScreen(onReturnToMap = {}, notesViewModel = vm)
            }
        }
        composeTestRule.waitUntil(3_000L) {
            composeTestRule.onAllNodesWithTag("notes_bottom_bar_surface").fetchSemanticsNodes().isNotEmpty()
        }

        val barBounds = composeTestRule.onNodeWithTag("notes_bottom_bar_surface").getUnclippedBoundsInRoot()
        val addBounds = composeTestRule.onNodeWithTag("notes_bottom_nav_add").getUnclippedBoundsInRoot()
        assertTrue("Center + button must rise above bottom bar shoulder", addBounds.top < barBounds.top)
        assertTrue("Center + touch target must be >= 48dp", (addBounds.right - addBounds.left) >= 48.dp)
        assertTrue("Center + touch target height must be >= 48dp", (addBounds.bottom - addBounds.top) >= 48.dp)
        val barCenterX = (barBounds.left + barBounds.right) / 2f
        val addCenterX = (addBounds.left + addBounds.right) / 2f
        assertTrue("Center + must sit centered in cradle", abs((addCenterX - barCenterX).value) <= 2f)

        composeTestRule.onNodeWithTag("notes_bottom_nav_notes").assertIsSelected()
        composeTestRule.onNodeWithTag("notes_bottom_nav_habits").assertIsNotSelected()
        composeTestRule.onNodeWithTag("notes_bottom_nav_expense").assertIsNotSelected()
        composeTestRule.onNodeWithTag("notes_bottom_nav_calendar").assertIsNotSelected()

        composeTestRule.onNodeWithTag("notes_bottom_nav_habits").performClick()
        composeTestRule.onNodeWithTag("notes_bottom_nav_habits").assertIsSelected()
        composeTestRule.onNodeWithTag("notes_bottom_nav_notes").assertIsNotSelected()
        composeTestRule.onNodeWithTag("habits_tab_root").assertIsDisplayed()

        composeTestRule.onNodeWithTag("notes_bottom_nav_expense").performClick()
        composeTestRule.onNodeWithTag("notes_bottom_nav_expense").assertIsSelected()
        composeTestRule.onNodeWithTag("expense_tab_root").assertIsDisplayed()

        composeTestRule.onNodeWithTag("notes_bottom_nav_calendar").performClick()
        composeTestRule.onNodeWithTag("notes_bottom_nav_calendar").assertIsSelected()
        composeTestRule.onNodeWithTag("calendar_tab_root").assertIsDisplayed()

        composeTestRule.onNodeWithTag("notes_bottom_nav_notes").performClick()
        composeTestRule.onNodeWithTag("notes_bottom_nav_notes").assertIsSelected()
        composeTestRule.onNodeWithTag("notes_list").assertIsDisplayed()

        composeTestRule.onNodeWithTag("notes_bottom_nav_add").performClick()
        composeTestRule.onNodeWithTag("notes_add_chooser_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithText("Cancel").performClick()
        composeTestRule.waitForIdle()

        // Multi-select switches cleanly to bulk action bar
        val firstId = vm.uiState.value.visibleNotes.first().id
        composeTestRule.onNodeWithTag("note_row_$firstId").performTouchInput { longClick() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("notes_bulk_action_bar").assertIsDisplayed()
        assertEquals(0, composeTestRule.onAllNodesWithTag("notes_bottom_bar_surface").fetchSemanticsNodes().size)
    }

    @Test
    fun notes_20_concaveBottomBarNarrowWidthAndLargeFontNoOverlap() {
        composeTestRule.setContent {
            MyApplicationTheme {
                val baseDensity = LocalDensity.current
                CompositionLocalProvider(
                    LocalDensity provides Density(density = baseDensity.density, fontScale = 1.4f)
                ) {
                    Box(
                        modifier = Modifier
                            .width(320.dp)
                            .height(140.dp)
                    ) {
                        NotesFiveSlotBottomBar(
                            activeTab = NotesBottomTab.NOTES,
                            onSelectTab = {},
                            onAddClick = {}
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        val notesBounds = composeTestRule.onNodeWithTag("notes_bottom_nav_notes").getUnclippedBoundsInRoot()
        val habitsBounds = composeTestRule.onNodeWithTag("notes_bottom_nav_habits").getUnclippedBoundsInRoot()
        val addBounds = composeTestRule.onNodeWithTag("notes_bottom_nav_add").getUnclippedBoundsInRoot()
        val expenseBounds = composeTestRule.onNodeWithTag("notes_bottom_nav_expense").getUnclippedBoundsInRoot()
        val calendarBounds = composeTestRule.onNodeWithTag("notes_bottom_nav_calendar").getUnclippedBoundsInRoot()
        val surfaceBounds = composeTestRule.onNodeWithTag("notes_bottom_bar_surface").getUnclippedBoundsInRoot()

        assertTrue(notesBounds.right <= habitsBounds.left)
        assertTrue(habitsBounds.right <= addBounds.left)
        assertTrue(addBounds.right <= expenseBounds.left)
        assertTrue(expenseBounds.right <= calendarBounds.left)

        listOf(notesBounds, habitsBounds, expenseBounds, calendarBounds).forEach { tab ->
            assertTrue("Tab height must remain >= 48dp", (tab.bottom - tab.top) >= 48.dp)
            assertTrue("Tab must remain vertically inside white bar", tab.top >= surfaceBounds.top && tab.bottom <= surfaceBounds.bottom)
        }
    }

    private fun createStoreManagedViewModel(
        debounceMs: Long,
        persistenceDispatcher: CoroutineDispatcher = Dispatchers.IO
    ): Pair<ViewModelStore, NotesViewModel> {
        val store = ViewModelStore()
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return createViewModel(
                    debounceMs = debounceMs,
                    persistenceDispatcher = persistenceDispatcher
                ) as T
            }
        }
        val vm = ViewModelProvider(store, factory)[NotesViewModel::class.java]
        trackedStores.add(store)
        return store to vm
    }

    @Test
    fun notes_21_editFollowedImmediatelyByViewModelClearPersistsLatestEdit() = runBlocking {
        val (store, vm) = createStoreManagedViewModel(debounceMs = 10_000L)
        vm.createNewNote(NoteType.TEXT)
        val noteId = vm.uiState.value.editor!!.note.id
        vm.updateEditorTitle("Urgent Draft")
        vm.updateEditorBody("Saved even when cleared immediately")

        // Clear ViewModel long before the 10s debounce would fire
        store.clear()
        vm.awaitPendingPersistenceForTesting()

        val saved = repository.getNoteById(noteId)
        assertNotNull("Pending edit must survive immediate ViewModel clearing", saved)
        assertEquals("Urgent Draft", saved!!.title)
        assertEquals("Saved even when cleared immediately", saved.body)
    }

    @Test
    fun notes_22_multipleRapidEditsFollowedByClearPersistsFinalRevision() = runBlocking {
        val existing = repository.createNote(type = NoteType.TEXT, color = NoteColor.YELLOW, title = "Initial", body = "v0")
        val (store, vm) = createStoreManagedViewModel(debounceMs = 10_000L)

        vm.openExistingNote(existing.id)
        awaitCondition { vm.uiState.value.editor?.note?.id == existing.id }
        vm.enterEditMode()

        for (i in 1..20) {
            vm.updateEditorTitle("Rapid Title $i")
            vm.updateEditorBody("Rapid Body $i")
        }
        vm.updateEditorColor(NoteColor.GREEN)
        vm.updateEditorBody("Final Rapid Body 21")
        val expectedModifiedAt = vm.uiState.value.editor!!.note.modifiedAt

        store.clear()
        vm.awaitPendingPersistenceForTesting()

        val saved = repository.getNoteById(existing.id)!!
        assertEquals("Rapid Title 20", saved.title)
        assertEquals("Final Rapid Body 21", saved.body)
        assertEquals(NoteColor.GREEN, saved.color)
        assertTrue(saved.modifiedAt >= expectedModifiedAt)
    }

    @Test
    fun notes_23_switchingNotesWithPendingSaveFlushesPreviousAndNeverCrossContaminates() = runBlocking {
        val noteA = repository.createNote(type = NoteType.TEXT, title = "Note A", body = "Body A0")
        val noteB = repository.createNote(type = NoteType.TEXT, title = "Note B", body = "Body B0")
        val (store, vm) = createStoreManagedViewModel(debounceMs = 10_000L)

        // Make multiple edits on Note A (revision = 3) so its revision > 1
        vm.openExistingNote(noteA.id)
        awaitCondition { vm.uiState.value.editor?.note?.id == noteA.id }
        vm.enterEditMode()
        vm.updateEditorBody("Body A1")
        vm.updateEditorBody("Body A2")
        vm.updateEditorBody("Body A3")

        // Switch directly to Note B while Note A's debounced save is still pending
        vm.openExistingNote(noteB.id)
        awaitCondition { vm.uiState.value.editor?.note?.id == noteB.id }

        // Verify Note A was flushed without contaminating Note B
        val savedA = repository.getNoteById(noteA.id)!!
        assertEquals("Note A", savedA.title)
        assertEquals("Body A3", savedA.body)
        assertEquals("Body B0", vm.uiState.value.editor!!.note.body)

        // Make a single edit (revision = 1 < Note A's revision 3) on Note B, then switch to a brand-new note
        vm.enterEditMode()
        vm.updateEditorBody("Body B1")
        vm.createNewNote(NoteType.TEXT)
        val newNoteId = vm.uiState.value.editor!!.note.id
        vm.updateEditorTitle("Note C")
        vm.updateEditorBody("Body C1")

        store.clear()
        vm.awaitPendingPersistenceForTesting()

        val savedB = repository.getNoteById(noteB.id)!!
        assertEquals("Note B", savedB.title)
        assertEquals("Body B1", savedB.body)

        val savedC = repository.getNoteById(newNoteId)!!
        assertEquals("Note C", savedC.title)
        assertEquals("Body C1", savedC.body)
    }

    @Test
    fun notes_24_deletingOrDiscardingNoteWithPendingSaveNeverRecreatesOrOverwrites() = runBlocking {
        val existing = repository.createNote(type = NoteType.TEXT, title = "To Delete", body = "Original")
        val (store1, vm1) = createStoreManagedViewModel(debounceMs = 10_000L)

        vm1.openExistingNote(existing.id)
        awaitCondition { vm1.uiState.value.editor?.note?.id == existing.id }
        vm1.enterEditMode()
        vm1.updateEditorBody("Pending edit before delete")
        vm1.deleteOpenedNote()
        store1.clear()
        vm1.awaitPendingPersistenceForTesting()

        val deletedRow = db.notesDao().getNoteById(existing.id)
        assertNotNull(deletedRow)
        assertTrue("Deleted note must stay soft-deleted and not be recreated by pending autosave", deletedRow!!.isDeleted)
        assertTrue(repository.getActiveNotesOnce().none { it.id == existing.id })

        // Brand-new draft edited then explicitly discarded before debounce
        val (store2, vm2) = createStoreManagedViewModel(debounceMs = 10_000L)
        vm2.createNewNote(NoteType.TEXT)
        val draftId = vm2.uiState.value.editor!!.note.id
        vm2.updateEditorTitle("Discarded Draft")
        vm2.updateEditorBody("Should never persist")
        vm2.discardEditorChangesOrNewNote()
        store2.clear()
        vm2.awaitPendingPersistenceForTesting()

        assertNull("Discarded new draft must not exist in database", db.notesDao().getNoteById(draftId))
    }

    @Test
    fun notes_25_checklistEditsFollowedImmediatelyByClearPersistAtomically() = runBlocking {
        val (store, vm) = createStoreManagedViewModel(debounceMs = 10_000L)
        vm.createNewNote(NoteType.CHECKLIST)
        val checklistId = vm.uiState.value.editor!!.note.id
        vm.updateEditorTitle("Packing List")

        vm.openAddChecklistItemDialog()
        vm.updateChecklistDialogText("Compass")
        vm.confirmChecklistDialogNext()
        vm.updateChecklistDialogText("Map")
        vm.confirmChecklistDialogNext()
        vm.updateChecklistDialogText("Flashlight")
        vm.confirmChecklistDialogOk()

        val secondItemId = vm.uiState.value.editor!!.note.items[1].id
        val thirdItemId = vm.uiState.value.editor!!.note.items[2].id
        vm.toggleChecklistItemInViewOrEdit(secondItemId)
        vm.deleteChecklistItem(thirdItemId)

        // Immediately clear ViewModel right after checklist mutations
        store.clear()
        vm.awaitPendingPersistenceForTesting()

        val saved = repository.getNoteById(checklistId)
        assertNotNull(saved)
        assertEquals("Packing List", saved!!.title)
        assertEquals(listOf("Compass", "Map"), saved.items.map { it.text })
        assertEquals(listOf(false, true), saved.items.map { it.isChecked })
        assertEquals(listOf(0, 1), saved.items.map { it.sortOrder })
    }

    @Test
    fun notes_26_normalDebounceBehaviorDelaysWriteUntilIntervalElapses() = runBlocking {
        val existing = repository.createNote(type = NoteType.TEXT, title = "Debounce Test", body = "Initial")
        val (store, vm) = createStoreManagedViewModel(debounceMs = 200L)

        vm.openExistingNote(existing.id)
        awaitCondition { vm.uiState.value.editor?.note?.id == existing.id }
        vm.enterEditMode()
        vm.updateEditorBody("Debounced Body")

        // Immediately after edit (well before 200ms debounce), DB should still hold initial body
        assertEquals("Initial", repository.getNoteById(existing.id)!!.body)

        // After debounce elapses naturally, DB persists the updated body without closing or clearing
        awaitCondition(timeoutMs = 2_000L) {
            runBlocking { repository.getNoteById(existing.id)?.body == "Debounced Body" }
        }
        assertEquals("Debounced Body", repository.getNoteById(existing.id)!!.body)

        store.clear()
        vm.awaitPendingPersistenceForTesting()
    }

    @Test
    fun notes_27_staleRevisionCannotOverwriteNewerPersistedOrQueuedRevision() = runBlocking {
        val existing = repository.createNote(
            type = NoteType.TEXT,
            color = NoteColor.YELLOW,
            title = "Rev 0",
            body = "Initial"
        )
        val vm = createViewModel(debounceMs = 10_000L)
        vm.openExistingNote(existing.id)
        awaitCondition { vm.uiState.value.editor?.note?.id == existing.id }
        vm.enterEditMode()
        val sessionId = vm.uiState.value.editor!!.sessionId

        val firstWriteStarted = CompletableDeferred<Unit>()
        val allowFirstWrite = CompletableDeferred<Unit>()
        val attemptedRevisions = CopyOnWriteArrayList<Long>()

        vm.onBeforeRepositorySaveForTesting = { _, revision, _ ->
            attemptedRevisions.add(revision)
            if (attemptedRevisions.size == 1) {
                firstWriteStarted.complete(Unit)
                allowFirstWrite.await()
            }
        }

        // Rev 1 (debounced) + Rev 2 (immediate) starts first worker execution and pauses on gate
        vm.updateEditorTitle("Rev 1 Title")
        vm.updateEditorColor(NoteColor.BLUE)
        withTimeout(5_000L) { firstWriteStarted.await() }

        // While rev 2 is in-flight, enqueue newer immediate revisions (rev 3..5)
        vm.updateEditorTitle("Rev 3 Stale")
        vm.updateEditorColor(NoteColor.GREEN)   // rev 4 (queued)
        vm.updateEditorTitle("Rev 5 Final")
        vm.updateEditorColor(NoteColor.PURPLE)  // rev 6 (coalesces over rev 4 in queue)

        // Release paused rev 2; its post-hook check must skip writing stale rev 2 because rev 6 is queued
        allowFirstWrite.complete(Unit)
        vm.awaitPendingPersistenceForTesting()

        val persisted = repository.getNoteById(existing.id)!!
        assertEquals("Rev 5 Final", persisted.title)
        assertEquals(NoteColor.PURPLE, persisted.color)
        assertTrue(
            "Coalescing must skip intermediate rev 4 so DB never sees stale queued revisions",
            !attemptedRevisions.contains(4L)
        )
        assertEquals(6L, attemptedRevisions.last())

        // Explicitly attempt to persist a stale older revision after rev 6 is already persisted
        vm.onBeforeRepositorySaveForTesting = null
        val staleAttempt = vm.tryPersistStaleSnapshotForTesting(
            sessionId = sessionId,
            note = persisted.copy(title = "Stale Rev 2 Overwrite", color = NoteColor.RED),
            revision = 2L
        )
        assertNull("Stale revision must be rejected after newer revision is persisted", staleAttempt)

        val afterStaleAttempt = repository.getNoteById(existing.id)!!
        assertEquals("Rev 5 Final", afterStaleAttempt.title)
        assertEquals(NoteColor.PURPLE, afterStaleAttempt.color)
    }

    @Test
    fun notes_28_undoFollowedByRedoUnderControlledSchedulingPreservesNewestState() = runBlocking {
        val note = repository.createNote(
            type = NoteType.CHECKLIST,
            color = NoteColor.YELLOW,
            title = "Start Title"
        )
        val item = repository.addChecklistItem(note.id, "First Step")!!

        val vm = createViewModel(debounceMs = 10_000L)
        vm.openExistingNote(note.id)
        awaitCondition { vm.uiState.value.editor?.note?.id == note.id }
        vm.enterEditMode()

        val gateReached = CompletableDeferred<Unit>()
        val releaseGate = CompletableDeferred<Unit>()
        val persistedSequence = CopyOnWriteArrayList<Pair<Long, String>>()

        vm.onBeforeRepositorySaveForTesting = { _, revision, snapshotNote ->
            if (!gateReached.isCompleted) {
                gateReached.complete(Unit)
                releaseGate.await()
            }
            persistedSequence.add(revision to snapshotNote.title)
        }

        // Exact mutation sequence from notes_11: title -> color (triggers gated write) -> toggle -> add item
        vm.updateEditorTitle("Edited Title")
        vm.updateEditorColor(NoteColor.PURPLE)
        withTimeout(5_000L) { gateReached.await() }

        vm.toggleChecklistItemInViewOrEdit(item.id)
        vm.openAddChecklistItemDialog()
        vm.updateChecklistDialogText("Second Step")
        vm.confirmChecklistDialogOk()

        // 4 undos back to "Start Title", then 1 redo back to "Edited Title"
        vm.undoEditorChange()
        vm.undoEditorChange()
        vm.undoEditorChange()
        vm.undoEditorChange()
        assertEquals("Start Title", vm.uiState.value.editor!!.note.title)

        vm.redoEditorChange()
        assertEquals("Edited Title", vm.uiState.value.editor!!.note.title)
        val expectedFinalRevision = vm.uiState.value.editor!!.editRevision

        // Release the blocked initial save and drain queue deterministically
        releaseGate.complete(Unit)
        vm.awaitPendingPersistenceForTesting()

        val finalDb = repository.getNoteById(note.id)!!
        assertEquals("Edited Title", finalDb.title)
        assertEquals(NoteColor.YELLOW, finalDb.color)
        assertEquals(1, finalDb.items.size)
        assertFalse(finalDb.items.first().isChecked)

        // Verify strictly monotonic revisions and that final write matches newest editor revision
        val revs = persistedSequence.map { it.first }
        assertEquals(revs.sorted(), revs)
        assertEquals(expectedFinalRevision, revs.last())
        assertEquals("Edited Title", persistedSequence.last().second)
    }

    @Test
    fun notes_29_rapidAlternatingUndoRedoSequenceCoalescesAndPreservesFinalRevision() = runBlocking {
        val note = repository.createNote(
            type = NoteType.TEXT,
            color = NoteColor.DEFAULT,
            title = "V0",
            body = "B0"
        )
        val vm = createViewModel(debounceMs = 10_000L)
        vm.openExistingNote(note.id)
        awaitCondition { vm.uiState.value.editor?.note?.id == note.id }
        vm.enterEditMode()

        val firstGate = CompletableDeferred<Unit>()
        val releaseFirst = CompletableDeferred<Unit>()
        val savedRevisions = CopyOnWriteArrayList<Long>()

        vm.onBeforeRepositorySaveForTesting = { _, revision, _ ->
            if (!firstGate.isCompleted) {
                firstGate.complete(Unit)
                releaseFirst.await()
            }
            savedRevisions.add(revision)
        }

        // Trigger initial immediate save (DEFAULT is YELLOW, so transition to PURPLE) and hold it on the gate
        vm.updateEditorTitle("V1")
        vm.updateEditorColor(NoteColor.PURPLE)
        withTimeout(5_000L) { firstGate.await() }

        // Execute rapid burst of edits, undos, and redos while worker is blocked
        vm.updateEditorTitle("V2")
        vm.updateEditorColor(NoteColor.GREEN)
        vm.updateEditorTitle("V3")
        vm.updateEditorColor(NoteColor.BLUE)
        vm.undoEditorChange() // undo BLUE
        vm.undoEditorChange() // undo V3
        vm.redoEditorChange() // redo V3
        vm.undoEditorChange() // undo V3
        vm.undoEditorChange() // undo GREEN
        vm.redoEditorChange() // redo GREEN
        vm.redoEditorChange() // redo V3
        vm.redoEditorChange() // redo BLUE

        val expectedEditorNote = vm.uiState.value.editor!!.note
        val expectedRevision = vm.uiState.value.editor!!.editRevision

        releaseFirst.complete(Unit)
        vm.awaitPendingPersistenceForTesting()

        val finalDb = repository.getNoteById(note.id)!!
        assertEquals(expectedEditorNote.title, finalDb.title)
        assertEquals(expectedEditorNote.body, finalDb.body)
        assertEquals(expectedEditorNote.color, finalDb.color)

        // All recorded revisions must be strictly non-decreasing and coalesced to the final revision
        assertEquals(savedRevisions.sorted(), savedRevisions)
        assertEquals(expectedRevision, savedRevisions.last())
        assertTrue(
            "Rapid queued bursts must coalesce instead of running every intermediate revision",
            savedRevisions.size <= 2
        )
    }

    @Test
    fun notes_30_switchingNotesWhileSaveInFlightNeverCrossContaminates() = runBlocking {
        val noteA = repository.createNote(type = NoteType.TEXT, color = NoteColor.YELLOW, title = "Alpha", body = "A0")
        val noteB = repository.createNote(type = NoteType.TEXT, color = NoteColor.BLUE, title = "Beta", body = "B0")
        val vm = createViewModel(debounceMs = 10_000L)

        vm.openExistingNote(noteA.id)
        awaitCondition { vm.uiState.value.editor?.note?.id == noteA.id }
        vm.enterEditMode()

        val noteASaveStarted = CompletableDeferred<Unit>()
        val releaseNoteASave = CompletableDeferred<Unit>()

        vm.onBeforeRepositorySaveForTesting = { _, _, snapshotNote ->
            if (snapshotNote.id == noteA.id && !noteASaveStarted.isCompleted) {
                noteASaveStarted.complete(Unit)
                releaseNoteASave.await()
            }
        }

        // Start immediate save on Note A and hold it in-flight
        vm.updateEditorBody("A1")
        vm.updateEditorColor(NoteColor.GREEN)
        withTimeout(5_000L) { noteASaveStarted.await() }

        // Record another pending edit on Note A, then switch to Note B while Note A save is blocked
        vm.updateEditorBody("A2")
        vm.openExistingNote(noteB.id)

        // Release Note A's blocked save so barrier completes and Note B opens cleanly
        releaseNoteASave.complete(Unit)
        awaitCondition { vm.uiState.value.editor?.note?.id == noteB.id }

        // Note B must open untouched with its own content
        assertEquals("Beta", vm.uiState.value.editor!!.note.title)
        assertEquals("B0", vm.uiState.value.editor!!.note.body)
        assertEquals(NoteColor.BLUE, vm.uiState.value.editor!!.note.color)

        // Edit Note B and switch back to Note A
        vm.enterEditMode()
        vm.updateEditorBody("B1")
        vm.updateEditorColor(NoteColor.RED)
        vm.openExistingNote(noteA.id)
        awaitCondition { vm.uiState.value.editor?.note?.id == noteA.id }
        vm.awaitPendingPersistenceForTesting()

        val savedA = repository.getNoteById(noteA.id)!!
        val savedB = repository.getNoteById(noteB.id)!!
        assertEquals("Alpha", savedA.title)
        assertEquals("A2", savedA.body)
        assertEquals(NoteColor.GREEN, savedA.color)
        assertEquals("Beta", savedB.title)
        assertEquals("B1", savedB.body)
        assertEquals(NoteColor.RED, savedB.color)
    }

    @Test
    fun notes_31_deletingOrTombstoningDuringInFlightSaveNeverResurrectsNote() = runBlocking {
        val noteA = repository.createNote(type = NoteType.TEXT, color = NoteColor.YELLOW, title = "Delete Me", body = "Original")
        val noteB = repository.createNote(type = NoteType.TEXT, color = NoteColor.BLUE, title = "Delete Then Restore", body = "Keep")
        val vm = createViewModel(debounceMs = 10_000L)

        // Part 1: Delete opened note while an earlier save is in-flight and another save is queued
        vm.openExistingNote(noteA.id)
        awaitCondition { vm.uiState.value.editor?.note?.id == noteA.id }
        vm.enterEditMode()

        val saveStarted = CompletableDeferred<Unit>()
        val releaseSave = CompletableDeferred<Unit>()
        vm.onBeforeRepositorySaveForTesting = { _, _, snapshotNote ->
            if (snapshotNote.id == noteA.id && !saveStarted.isCompleted) {
                saveStarted.complete(Unit)
                releaseSave.await()
            }
        }

        vm.updateEditorBody("In-flight edit")
        vm.updateEditorColor(NoteColor.RED)
        withTimeout(5_000L) { saveStarted.await() }

        // Queue another immediate edit and immediately delete the opened note
        vm.updateEditorBody("Queued edit that must be purged")
        vm.updateEditorColor(NoteColor.GREEN)
        vm.deleteOpenedNote()

        releaseSave.complete(Unit)
        vm.awaitPendingPersistenceForTesting()

        val deletedRow = db.notesDao().getNoteById(noteA.id)
        assertNotNull(deletedRow)
        assertTrue("Tombstoned note must stay soft-deleted and never be resurrected", deletedRow!!.isDeleted)
        assertTrue(repository.getActiveNotesOnce().none { it.id == noteA.id })

        // Part 2: Rapid deleteSelectedNotes followed immediately by restoreDeletedNotes executes strictly FIFO
        awaitCondition { vm.uiState.value.allActiveNotes.any { it.id == noteB.id } }
        vm.enterSelectionMode(noteB.id)
        vm.deleteSelectedNotes()
        vm.restoreDeletedNotes(listOf(noteB.id))
        vm.awaitPendingPersistenceForTesting()

        val restoredRow = db.notesDao().getNoteById(noteB.id)
        assertNotNull(restoredRow)
        assertFalse("FIFO restore after delete must leave note active", restoredRow!!.isDeleted)
    }

    @Test
    fun notes_32_viewModelClearWithInFlightAndPendingSavesFlushesFinalRevision() = runBlocking {
        val existing = repository.createNote(
            type = NoteType.TEXT,
            color = NoteColor.YELLOW,
            title = "Before Clear",
            body = "Initial"
        )
        val (store, vm) = createStoreManagedViewModel(debounceMs = 10_000L)
        vm.openExistingNote(existing.id)
        awaitCondition { vm.uiState.value.editor?.note?.id == existing.id }
        vm.enterEditMode()

        val firstSaveStarted = CompletableDeferred<Unit>()
        val releaseFirstSave = CompletableDeferred<Unit>()
        vm.onBeforeRepositorySaveForTesting = { _, _, _ ->
            if (!firstSaveStarted.isCompleted) {
                firstSaveStarted.complete(Unit)
                releaseFirstSave.await()
            }
        }

        // Start an immediate save and pause it on the gate
        vm.updateEditorTitle("Intermediate Title")
        vm.updateEditorColor(NoteColor.BLUE)
        withTimeout(5_000L) { firstSaveStarted.await() }

        // Record a newer debounced edit (not yet dispatched because debounce is 10s), then clear ViewModel immediately
        vm.updateEditorTitle("Final Title Before Clear")
        vm.updateEditorBody("Final Body Before Clear")
        store.clear()

        // Release the blocked save; clearDrainJob must drain the queued final revision before cancelling scope
        releaseFirstSave.complete(Unit)
        vm.awaitPendingPersistenceForTesting()

        val saved = repository.getNoteById(existing.id)!!
        assertEquals("Final Title Before Clear", saved.title)
        assertEquals("Final Body Before Clear", saved.body)
        assertEquals(NoteColor.BLUE, saved.color)
    }

    @Test
    fun notes_33_fiveSlotBottomNavRendersIconsOnlyWithoutTextLabels() {
        var selected = NotesBottomTab.NOTES
        composeTestRule.setContent {
            MyApplicationTheme {
                NotesFiveSlotBottomBar(
                    activeTab = selected,
                    onSelectTab = { selected = it },
                    onAddClick = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        // No visible text labels under bottom navigation tabs
        listOf("Notes", "Habits", "Expense", "Calendar").forEach { label ->
            assertEquals(
                "Bottom navigation must not render text label '$label'",
                0,
                composeTestRule.onAllNodesWithText(label).fetchSemanticsNodes().size
            )
        }

        listOf(
            "notes_bottom_nav_notes",
            "notes_bottom_nav_habits",
            "notes_bottom_nav_expense",
            "notes_bottom_nav_calendar",
            "notes_bottom_nav_add"
        ).forEach { tag ->
            val bounds = composeTestRule.onNodeWithTag(tag).getUnclippedBoundsInRoot()
            assertTrue("$tag width must be >= 48dp", (bounds.right - bounds.left) >= 48.dp)
            assertTrue("$tag height must be >= 48dp", (bounds.bottom - bounds.top) >= 48.dp)
        }

        composeTestRule.onNodeWithTag("notes_bottom_nav_calendar").performClick()
        assertEquals(NotesBottomTab.CALENDAR, selected)
        composeTestRule.onNodeWithTag("notes_bottom_nav_expense").performClick()
        assertEquals(NotesBottomTab.EXPENSE, selected)
    }

    @Test
    fun notes_34_checklistListRowsHaveNoChecklistIconAndShowDdMmYyyyFallback() {
        val (untitledChecklist, titledChecklist, untitledText) = runBlocking {
            val c1 = repository.createNote(type = NoteType.CHECKLIST, title = "")
            repository.addChecklistItem(c1.id, "Oat Milk")
            val c2 = repository.createNote(type = NoteType.CHECKLIST, title = "Hardware Run")
            repository.addChecklistItem(c2.id, "Bolts")
            val t1 = repository.createNote(type = NoteType.TEXT, title = "", body = "Field memo first line")
            Triple(c1, c2, t1)
        }
        val expectedChecklistDate = "[${NoteFormatting.formatDateDdMmYyyy(untitledChecklist.createdAt)}]"

        val vm = createViewModel()
        composeTestRule.setContent {
            MyApplicationTheme {
                NotesHostScreen(onReturnToMap = {}, notesViewModel = vm)
            }
        }
        composeTestRule.waitUntil(3_000L) {
            composeTestRule.onAllNodesWithTag("note_row_${untitledChecklist.id}").fetchSemanticsNodes().isNotEmpty()
        }

        // Checklist icons are completely removed from list rows
        assertEquals(0, composeTestRule.onAllNodesWithTag("note_row_checklist_icon_${untitledChecklist.id}").fetchSemanticsNodes().size)
        assertEquals(0, composeTestRule.onAllNodesWithTag("note_row_checklist_icon_${titledChecklist.id}").fetchSemanticsNodes().size)

        // Color strip remains present; blank checklist displays bracketed [DD/MM/YYYY] fallback; titled & text notes preserved
        composeTestRule.onNodeWithTag("note_row_strip_${untitledChecklist.id}", useUnmergedTree = true)
            .assertIsDisplayed()
        composeTestRule.onNodeWithText(expectedChecklistDate).assertIsDisplayed()
        composeTestRule.onNodeWithText("Hardware Run").assertIsDisplayed()
        composeTestRule.onNodeWithText("Field memo first line").assertIsDisplayed()

        // Open untitled checklist: viewer shows bracketed date without mutating saved blank title
        composeTestRule.onNodeWithTag("note_row_${untitledChecklist.id}").performClick()
        composeTestRule.waitUntil(3_000L) {
            composeTestRule.onAllNodesWithTag("note_viewer_title").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithTag("note_viewer_title").assertTextContains(expectedChecklistDate)
        assertEquals("", runBlocking { repository.getNoteById(untitledChecklist.id)!!.title })
        composeTestRule.onNodeWithTag("note_editor_back_button").performClick()
        composeTestRule.waitUntil(3_000L) { vm.uiState.value.editor == null }

        // Search still finds blank-titled checklist via item text
        composeTestRule.onNodeWithTag("notes_search_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("notes_search_input").performTextInput("Oat Milk")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("note_row_${untitledChecklist.id}").assertIsDisplayed()
        assertEquals(0, composeTestRule.onAllNodesWithTag("note_row_${titledChecklist.id}").fetchSemanticsNodes().size)
    }

    @Test
    fun notes_35_checklistDragHandleEditModeOnlyPersistsReorderAndIntegratesUndoRedo() {
        val checklist = runBlocking {
            val c = repository.createNote(type = NoteType.CHECKLIST, title = "Errands")
            val a = repository.addChecklistItem(c.id, "Alpha")!!
            val b = repository.addChecklistItem(c.id, "Beta")!!
            val g = repository.addChecklistItem(c.id, "Gamma")!!
            repository.toggleChecklistItem(c.id, b.id, isChecked = true)
            object {
                val note = c
                val a = a
                val b = b
                val g = g
            }
        }

        val vm = createViewModel()
        composeTestRule.setContent {
            MyApplicationTheme {
                NotesHostScreen(onReturnToMap = {}, notesViewModel = vm)
            }
        }
        composeTestRule.waitUntil(3_000L) {
            composeTestRule.onAllNodesWithTag("note_row_${checklist.note.id}").fetchSemanticsNodes().isNotEmpty()
        }

        composeTestRule.onNodeWithTag("note_row_${checklist.note.id}").performClick()
        composeTestRule.waitUntil(3_000L) {
            composeTestRule.onAllNodesWithTag("checklist_view_list").fetchSemanticsNodes().isNotEmpty()
        }

        // View mode MUST NOT show drag handles
        assertEquals(0, composeTestRule.onAllNodesWithTag("checklist_drag_handle_${checklist.a.id}").fetchSemanticsNodes().size)
        assertEquals(0, composeTestRule.onAllNodesWithTag("checklist_drag_handle_${checklist.b.id}").fetchSemanticsNodes().size)

        // Enter Edit mode -> drag handles appear for all items
        composeTestRule.onNodeWithTag("note_editor_edit_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("checklist_drag_handle_${checklist.a.id}").assertIsDisplayed()
        composeTestRule.onNodeWithTag("checklist_drag_handle_${checklist.b.id}").assertIsDisplayed()
        composeTestRule.onNodeWithTag("checklist_drag_handle_${checklist.g.id}").assertIsDisplayed()

        // Drag Alpha down past Beta and Gamma via its drag handle
        val alphaHandleBounds = composeTestRule.onNodeWithTag("checklist_drag_handle_${checklist.a.id}").getUnclippedBoundsInRoot()
        val gammaRowBounds = composeTestRule.onNodeWithTag("checklist_edit_item_${checklist.g.id}").getUnclippedBoundsInRoot()
        val deltaYPx = with(composeTestRule.density) { (gammaRowBounds.bottom - alphaHandleBounds.top).toPx() }
        composeTestRule.onNodeWithTag("checklist_drag_handle_${checklist.a.id}").performTouchInput {
            swipe(
                start = center,
                end = center.copy(y = center.y + deltaYPx),
                durationMillis = 400L
            )
        }
        composeTestRule.waitForIdle()
        runBlocking { vm.awaitPendingPersistenceForTesting() }

        // Must NOT have opened edit dialog or deleted any item
        assertEquals(0, composeTestRule.onAllNodesWithTag("checklist_item_dialog").fetchSemanticsNodes().size)
        val reorderedDb = runBlocking { repository.getNoteById(checklist.note.id)!! }
        assertEquals(listOf("Beta", "Gamma", "Alpha"), reorderedDb.items.map { it.text })
        assertEquals(listOf(0, 1, 2), reorderedDb.items.map { it.sortOrder })
        assertTrue(reorderedDb.items.first { it.id == checklist.b.id }.isChecked)

        // Undo restores original order in DB; Redo restores new order in DB
        composeTestRule.onNodeWithTag("note_editor_undo_button").assertIsEnabled().performClick()
        composeTestRule.waitForIdle()
        runBlocking { vm.awaitPendingPersistenceForTesting() }
        assertEquals(
            listOf("Alpha", "Beta", "Gamma"),
            runBlocking { repository.getNoteById(checklist.note.id)!!.items.map { it.text } }
        )

        composeTestRule.onNodeWithTag("note_editor_redo_button").assertIsEnabled().performClick()
        composeTestRule.waitForIdle()
        runBlocking { vm.awaitPendingPersistenceForTesting() }
        assertEquals(
            listOf("Beta", "Gamma", "Alpha"),
            runBlocking { repository.getNoteById(checklist.note.id)!!.items.map { it.text } }
        )
    }

    @Test
    fun notes_36_checklistItemLimitEnforces200CharsAndPreservesLegacyLongItems() {
        val legacy240 = "L".repeat(240)
        val noteWithLegacy = runBlocking {
            val c = repository.createNote(type = NoteType.CHECKLIST, title = "Limit Test")
            repository.addChecklistItem(c.id, "Short")
            // Insert legacy >200 char row directly in Room to simulate pre-existing user data
            db.notesDao().addChecklistItemAtomic(
                noteId = c.id,
                item = NoteChecklistItemEntity(
                    id = "legacy_240",
                    noteId = c.id,
                    text = legacy240,
                    isChecked = false,
                    sortOrder = 1,
                    createdAt = 1_700_000_000_000L,
                    updatedAt = 1_700_000_000_000L
                ),
                modifiedAt = 1_700_000_000_000L
            )
            repository.getNoteById(c.id)!!
        }

        val vm = createViewModel()
        composeTestRule.setContent {
            MyApplicationTheme {
                NotesHostScreen(onReturnToMap = {}, notesViewModel = vm)
            }
        }
        composeTestRule.waitUntil(3_000L) {
            composeTestRule.onAllNodesWithTag("note_row_${noteWithLegacy.id}").fetchSemanticsNodes().isNotEmpty()
        }

        composeTestRule.onNodeWithTag("note_row_${noteWithLegacy.id}").performClick()
        composeTestRule.waitUntil(3_000L) {
            composeTestRule.onAllNodesWithTag("checklist_view_item_legacy_240").fetchSemanticsNodes().isNotEmpty()
        }

        // Legacy >200 item remains intact & readable without truncation
        assertEquals(240, vm.uiState.value.editor!!.note.items.first { it.id == "legacy_240" }.text.length)

        composeTestRule.onNodeWithTag("note_editor_edit_button").performClick()
        composeTestRule.waitForIdle()

        // New item clamps pasted/typed text > 200 to 200 and rejects blank via NEXT
        composeTestRule.onNodeWithTag("checklist_add_item_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("checklist_item_dialog_input").performTextReplacement("   ")
        composeTestRule.onNodeWithTag("checklist_item_dialog_next").assertIsNotEnabled()

        val overLimitInput = "A".repeat(250)
        composeTestRule.onNodeWithTag("checklist_item_dialog_input").performTextReplacement(overLimitInput)
        composeTestRule.waitForIdle()
        assertEquals(200, vm.uiState.value.editor?.checklistDialogState?.text?.length)
        composeTestRule.onNodeWithTag("checklist_item_dialog_counter", useUnmergedTree = true).assertTextContains("200/200")
        composeTestRule.onNodeWithTag("checklist_item_dialog_ok").performClick()
        composeTestRule.waitForIdle()

        runBlocking { vm.awaitPendingPersistenceForTesting() }
        val afterAdd = runBlocking { repository.getNoteById(noteWithLegacy.id)!! }
        assertEquals(200, afterAdd.items.first().text.length)
        assertEquals("legacy_240", afterAdd.items.last().id)

        // Legacy 240-char item opens in edit dialog without truncation, allows shortening & saving
        composeTestRule.onNodeWithTag("checklist_edit_item_legacy_240").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("checklist_item_dialog_counter", useUnmergedTree = true).assertTextContains("240/240")
        val shortened = "L".repeat(215)
        composeTestRule.onNodeWithTag("checklist_item_dialog_input").performTextReplacement(shortened)
        composeTestRule.waitForIdle()
        assertEquals(215, vm.uiState.value.editor?.checklistDialogState?.text?.length)
        composeTestRule.onNodeWithTag("checklist_item_dialog_ok").performClick()
        composeTestRule.waitForIdle()

        runBlocking { vm.awaitPendingPersistenceForTesting() }
        val afterShorten = runBlocking { repository.getNoteById(noteWithLegacy.id)!! }
        assertEquals(215, afterShorten.items.first { it.id == "legacy_240" }.text.length)
    }

    @Test
    fun notes_37_editorBackPriorityHandlesDialogColorPickerEditToViewAndViewToList() {
        val checklist = runBlocking {
            val c = repository.createNote(type = NoteType.CHECKLIST, title = "Back Flow Checklist")
            repository.addChecklistItem(c.id, "First Item")
            c
        }
        val vm = createViewModel()
        composeTestRule.setContent {
            MyApplicationTheme {
                NotesHostScreen(onReturnToMap = {}, notesViewModel = vm)
            }
        }
        composeTestRule.waitUntil(3_000L) {
            composeTestRule.onAllNodesWithTag("note_row_${checklist.id}").fetchSemanticsNodes().isNotEmpty()
        }

        // Open checklist -> View mode -> Edit mode -> open checklist dialog & color picker
        composeTestRule.onNodeWithTag("note_row_${checklist.id}").performClick()
        composeTestRule.waitUntil(3_000L) {
            composeTestRule.onAllNodesWithTag("note_editor_edit_button").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithTag("note_editor_edit_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("note_editor_title_input").performTextReplacement("Updated Title")

        composeTestRule.onNodeWithTag("checklist_add_item_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("checklist_item_dialog").assertIsDisplayed()

        // Priority 1: Back dismisses checklist item dialog only (remains in Edit mode)
        vm.onEditorBackPressed()
        composeTestRule.waitForIdle()
        assertEquals(0, composeTestRule.onAllNodesWithTag("checklist_item_dialog").fetchSemanticsNodes().size)
        composeTestRule.onNodeWithTag("note_editor_mode_badge").assertTextContains("Editing")

        // Priority 2: Back dismisses color picker only (remains in Edit mode)
        composeTestRule.onNodeWithTag("note_editor_color_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("note_color_picker_dialog").assertIsDisplayed()
        vm.onEditorBackPressed()
        composeTestRule.waitForIdle()
        assertEquals(0, composeTestRule.onAllNodesWithTag("note_color_picker_dialog").fetchSemanticsNodes().size)
        composeTestRule.onNodeWithTag("note_editor_mode_badge").assertTextContains("Editing")

        // Priority 3: Back in Edit mode flushes edits & transitions to Viewing mode of SAME note
        vm.onEditorBackPressed()
        composeTestRule.waitUntil(3_000L) {
            vm.uiState.value.editor?.isEditing == false
        }
        composeTestRule.onNodeWithTag("note_editor_mode_badge").assertTextContains("Viewing")
        composeTestRule.onNodeWithTag("note_viewer_title").assertTextContains("Updated Title")
        assertEquals("Updated Title", runBlocking { repository.getNoteById(checklist.id)!!.title })

        // Priority 4: Back in Viewing mode returns to Notes list
        vm.onEditorBackPressed()
        composeTestRule.waitUntil(3_000L) {
            vm.uiState.value.editor == null
        }
        composeTestRule.onNodeWithTag("notes_list").assertIsDisplayed()

        // Erased brand-new draft discards cleanly on Back instead of leaving empty DB row
        composeTestRule.onNodeWithTag("notes_bottom_nav_add").performClick()
        composeTestRule.onNodeWithTag("notes_add_text_note").performClick()
        composeTestRule.waitForIdle()
        val draftId = vm.uiState.value.editor!!.note.id
        composeTestRule.onNodeWithTag("note_editor_body_input").performTextInput("Temp")
        composeTestRule.onNodeWithTag("note_editor_body_input").performTextReplacement("")
        vm.onEditorBackPressed()
        composeTestRule.waitUntil(3_000L) { vm.uiState.value.editor == null }
        runBlocking { vm.awaitPendingPersistenceForTesting() }
        assertNull(runBlocking { db.notesDao().getNoteById(draftId) })
    }

    @Test
    fun notes_38_ruledPaperFillsEmptyShortAndLongNotesWithoutDriftAcrossViewAndEdit() {
        val vm = createViewModel()
        lateinit var standardMetrics: RuledPaperMetrics
        lateinit var scaledMetrics: RuledPaperMetrics
        lateinit var shortTwoLineLayout: TextLayoutResult
        lateinit var scaledLongLayout: TextLayoutResult

        val shortText = "First line\nSecond line"
        val longWrappedText = buildString {
            append("A long wrapped paragraph designed to test multi-line wrapping alignment at non-standard density and large font scale without accumulating drift across 60 lines.\n\n")
            for (i in 1..58) {
                append("Entry row $i\n")
            }
        }

        composeTestRule.setContent {
            // Measure standard density (2.625f, 1.0f) and large fontScale (2.75f, 1.3f) with actual TextMeasurer
            val standardDensity = Density(density = 2.625f, fontScale = 1.0f)
            CompositionLocalProvider(LocalDensity provides standardDensity) {
                val tm = rememberTextMeasurer()
                val style = createPaperTextStyle(NoteColor.DEFAULT.editorPaperText)
                val topPx = with(standardDensity) { 8.dp.roundToPx().toFloat() }
                standardMetrics = computeRuledPaperMetrics(tm, style, topPx)
                shortTwoLineLayout = tm.measure(
                    text = shortText,
                    style = style,
                    constraints = androidx.compose.ui.unit.Constraints(maxWidth = 900)
                )
            }
            val scaledDensity = Density(density = 2.75f, fontScale = 1.3f)
            CompositionLocalProvider(LocalDensity provides scaledDensity) {
                val tm = rememberTextMeasurer()
                val style = createPaperTextStyle(NoteColor.DEFAULT.editorPaperText)
                val topPx = with(scaledDensity) { 8.dp.roundToPx().toFloat() }
                scaledMetrics = computeRuledPaperMetrics(tm, style, topPx)
                scaledLongLayout = tm.measure(
                    text = longWrappedText,
                    style = style,
                    constraints = androidx.compose.ui.unit.Constraints(maxWidth = 820)
                )
            }
            MyApplicationTheme {
                NotesHostScreen(onReturnToMap = {}, notesViewModel = vm)
            }
        }
        composeTestRule.waitForIdle()

        // 1. Empty paper fills full viewport height with uniform pitchPx and valid first rule baseline
        val emptyRuleYs = computeRuledBackgroundLineYs(
            firstRuleYFromTopPx = standardMetrics.firstRuleYFromTopPx,
            pitchPx = standardMetrics.pitchPx,
            totalHeightPx = 1200f
        )
        assertTrue("Empty paper must fill viewport with ruled lines", emptyRuleYs.size >= 14)
        for (i in 1 until emptyRuleYs.size) {
            assertEquals(standardMetrics.pitchPx, emptyRuleYs[i] - emptyRuleYs[i - 1], 0.01f)
        }
        assertTrue(emptyRuleYs.last() <= 1200f && emptyRuleYs.last() > 1100f)

        // 2. Short 2-line note aligns identically against independent background metrics
        for (lineIdx in 0 until shortTwoLineLayout.lineCount) {
            val expectedRuleY = standardMetrics.topOffsetPx +
                shortTwoLineLayout.getLineBaseline(lineIdx) +
                standardMetrics.ruleOffsetFromBaselinePx
            assertEquals(expectedRuleY, emptyRuleYs[lineIdx], 0.5f)
        }

        // 3. Long wrapped note at density=2.75 & fontScale=1.3x has ZERO cumulative drift even at line 60
        assertTrue(scaledLongLayout.lineCount >= 60)
        val scaledRuleYs = computeRuledBackgroundLineYs(
            firstRuleYFromTopPx = scaledMetrics.firstRuleYFromTopPx,
            pitchPx = scaledMetrics.pitchPx,
            totalHeightPx = scaledLongLayout.size.height + scaledMetrics.topOffsetPx + 200f
        )
        assertTrue(scaledRuleYs.size >= scaledLongLayout.lineCount)
        for (lineIdx in 0 until scaledLongLayout.lineCount) {
            val actualBaselineFromTop = scaledMetrics.topOffsetPx + scaledLongLayout.getLineBaseline(lineIdx)
            val delta = scaledRuleYs[lineIdx] - actualBaselineFromTop
            assertEquals(
                "Font-scaled drift at line $lineIdx",
                scaledMetrics.ruleOffsetFromBaselinePx,
                delta,
                1.0f
            )
        }

        // 4. UI empty -> Edit -> View renders independent RuledPaperBackground identically
        composeTestRule.onNodeWithTag("notes_bottom_nav_add").performClick()
        composeTestRule.onNodeWithTag("notes_add_text_note").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("note_paper_surface").assertIsDisplayed()
        composeTestRule.onNodeWithTag("note_paper_background").assertIsDisplayed()

        composeTestRule.onNodeWithTag("note_editor_body_input").performTextInput("Single line test")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("note_editor_done_button").performClick()
        awaitCondition { vm.uiState.value.editor?.isEditing == false }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("note_paper_surface").assertIsDisplayed()
        composeTestRule.onNodeWithTag("note_paper_background").assertIsDisplayed()
        composeTestRule.onNodeWithTag("note_viewer_body").assertTextContains("Single line test")
    }

    @Test
    fun notes_39_checklistTopAndBottomAddPositionsNextOrderUndoRedoAndDragReorder() {
        val (checklist, existing1, existing2) = runBlocking {
            val c = repository.createNote(type = NoteType.CHECKLIST, title = "Position Test")
            val i1 = repository.addChecklistItem(c.id, "Existing 1")!!
            val i2 = repository.addChecklistItem(c.id, "Existing 2")!!
            Triple(c, i1, i2)
        }

        val vm = createViewModel()
        composeTestRule.setContent {
            MyApplicationTheme {
                NotesHostScreen(onReturnToMap = {}, notesViewModel = vm)
            }
        }
        composeTestRule.waitUntil(3_000L) {
            composeTestRule.onAllNodesWithTag("note_row_${checklist.id}").fetchSemanticsNodes().isNotEmpty()
        }

        composeTestRule.onNodeWithTag("note_row_${checklist.id}").performClick()
        composeTestRule.waitUntil(3_000L) {
            composeTestRule.onAllNodesWithTag("note_editor_edit_button").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithTag("note_editor_edit_button").performClick()
        composeTestRule.waitForIdle()

        // 1. Bottom Add with repeated NEXT -> OK appends at end in sequence
        composeTestRule.onNodeWithTag("checklist_add_item_bottom_button").performClick()
        composeTestRule.waitForIdle()
        assertEquals(
            ChecklistInsertPosition.BOTTOM,
            vm.uiState.value.editor?.checklistDialogState?.insertPosition
        )
        composeTestRule.onNodeWithTag("checklist_item_dialog_input").performTextInput("Bottom A")
        composeTestRule.onNodeWithTag("checklist_item_dialog_next").performClick()
        composeTestRule.waitForIdle()
        assertEquals(
            ChecklistInsertPosition.BOTTOM,
            vm.uiState.value.editor?.checklistDialogState?.insertPosition
        )
        composeTestRule.onNodeWithTag("checklist_item_dialog_input").performTextInput("Bottom B")
        composeTestRule.onNodeWithTag("checklist_item_dialog_ok").performClick()
        composeTestRule.waitForIdle()

        runBlocking { vm.awaitPendingPersistenceForTesting() }
        val afterBottom = runBlocking { repository.getNoteById(checklist.id)!! }
        assertEquals(listOf("Existing 1", "Existing 2", "Bottom A", "Bottom B"), afterBottom.items.map { it.text })
        assertEquals(listOf(0, 1, 2, 3), afterBottom.items.map { it.sortOrder })
        assertEquals(existing1.id, afterBottom.items[0].id)
        assertEquals(existing2.id, afterBottom.items[1].id)

        // 2. Top Add with repeated NEXT -> OK inserts at beginning while preserving insertPosition = TOP
        composeTestRule.onNodeWithTag("checklist_add_item_button").performClick()
        composeTestRule.waitForIdle()
        assertEquals(
            ChecklistInsertPosition.TOP,
            vm.uiState.value.editor?.checklistDialogState?.insertPosition
        )
        composeTestRule.onNodeWithTag("checklist_item_dialog_input").performTextInput("Top A")
        composeTestRule.onNodeWithTag("checklist_item_dialog_next").performClick()
        composeTestRule.waitForIdle()
        assertEquals(
            ChecklistInsertPosition.TOP,
            vm.uiState.value.editor?.checklistDialogState?.insertPosition
        )
        composeTestRule.onNodeWithTag("checklist_item_dialog_input").performTextInput("Top B")
        composeTestRule.onNodeWithTag("checklist_item_dialog_ok").performClick()
        composeTestRule.waitForIdle()

        runBlocking { vm.awaitPendingPersistenceForTesting() }
        val afterTop = runBlocking { repository.getNoteById(checklist.id)!! }
        assertEquals(
            listOf("Top B", "Top A", "Existing 1", "Existing 2", "Bottom A", "Bottom B"),
            afterTop.items.map { it.text }
        )
        assertEquals(listOf(0, 1, 2, 3, 4, 5), afterTop.items.map { it.sortOrder })
        assertEquals(6, afterTop.items.map { it.id }.toSet().size)
        assertEquals(existing1.id, afterTop.items[2].id)
        assertEquals(existing2.id, afterTop.items[3].id)

        // 3. Undo & Redo preserve exact insertion order
        composeTestRule.onNodeWithTag("note_editor_undo_button").performClick()
        composeTestRule.waitForIdle()
        runBlocking { vm.awaitPendingPersistenceForTesting() }
        assertEquals(
            listOf("Top A", "Existing 1", "Existing 2", "Bottom A", "Bottom B"),
            runBlocking { repository.getNoteById(checklist.id)!!.items.map { it.text } }
        )

        composeTestRule.onNodeWithTag("note_editor_undo_button").performClick()
        composeTestRule.waitForIdle()
        runBlocking { vm.awaitPendingPersistenceForTesting() }
        assertEquals(
            listOf("Existing 1", "Existing 2", "Bottom A", "Bottom B"),
            runBlocking { repository.getNoteById(checklist.id)!!.items.map { it.text } }
        )

        composeTestRule.onNodeWithTag("note_editor_redo_button").performClick()
        composeTestRule.waitForIdle()
        runBlocking { vm.awaitPendingPersistenceForTesting() }
        val afterRedo = runBlocking { repository.getNoteById(checklist.id)!! }
        assertEquals(
            listOf("Top A", "Existing 1", "Existing 2", "Bottom A", "Bottom B"),
            afterRedo.items.map { it.text }
        )

        // 4. Drag reorder still works cleanly after Top/Bottom insertions
        val topAItem = afterRedo.items.first { it.text == "Top A" }
        val topAHandleBounds = composeTestRule.onNodeWithTag("checklist_drag_handle_${topAItem.id}").getUnclippedBoundsInRoot()
        val existing1RowBounds = composeTestRule.onNodeWithTag("checklist_edit_item_${existing1.id}").getUnclippedBoundsInRoot()
        val deltaYPx = with(composeTestRule.density) { (existing1RowBounds.bottom - topAHandleBounds.top).toPx() }
        composeTestRule.onNodeWithTag("checklist_drag_handle_${topAItem.id}").performTouchInput {
            swipe(
                start = center,
                end = center.copy(y = center.y + deltaYPx),
                durationMillis = 400L
            )
        }
        composeTestRule.waitForIdle()
        runBlocking { vm.awaitPendingPersistenceForTesting() }
        val afterDrag = runBlocking { repository.getNoteById(checklist.id)!! }
        assertEquals(
            listOf("Existing 1", "Top A", "Existing 2", "Bottom A", "Bottom B"),
            afterDrag.items.map { it.text }
        )
        assertEquals(listOf(0, 1, 2, 3, 4), afterDrag.items.map { it.sortOrder })
    }
}
