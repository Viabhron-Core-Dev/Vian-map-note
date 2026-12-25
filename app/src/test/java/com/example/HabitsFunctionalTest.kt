package com.example

import android.app.Application
import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import android.database.sqlite.SQLiteDatabase
import android.os.Looper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.AppDatabase
import com.example.data.db.AppDatabaseContract
import com.example.data.habits.HabitDayOutcome
import com.example.data.habits.HabitDraft
import com.example.data.habits.HabitLocalCalendar
import com.example.data.habits.HabitMeasurableConfig
import com.example.data.habits.HabitScheduleConfig
import com.example.data.habits.HabitScheduleType
import com.example.data.habits.HabitStatus
import com.example.data.habits.HabitStreakUnit
import com.example.data.habits.HabitWeekday
import com.example.data.habits.HabitsAnalyticsEngine
import com.example.data.habits.HabitsRepository
import com.example.data.habits.StatsPeriod
import com.example.data.habits.SubHabitDraft
import com.example.data.habits.TaskDraft
import com.example.diagnostics.DiagnosticRepository
import com.example.ui.habits.HabitDayCellState
import com.example.ui.habits.HabitGridItem
import com.example.ui.habits.HabitKind
import com.example.ui.habits.HabitTargetComparison
import com.example.ui.habits.HabitsViewModel
import com.example.ui.habits.TaskQuotaStatus
import com.example.ui.habits.buildRecentHabitDateColumns
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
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
import org.robolectric.Shadows
import java.io.File
import java.util.TimeZone

/**
 * Comprehensive functional, persistence, Room v4 -> v5 migration, scheduling,
 * timezone, revision-integrity, analytics/streak, concurrency, and diagnostic privacy tests
 * for Habits & Tasks.
 */
@RunWith(RobolectricTestRunner::class)
class HabitsFunctionalTest {

    private lateinit var app: Application
    private lateinit var context: Context
    private val tempDbFiles = mutableListOf<File>()
    private val openDbs = mutableListOf<AppDatabase>()

    private val utc: TimeZone = TimeZone.getTimeZone("UTC")

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        context = app
        tempDbFiles.clear()
        openDbs.clear()
    }

    @After
    fun tearDown() {
        openDbs.forEach { db ->
            runCatching { db.close() }
        }
        openDbs.clear()
        tempDbFiles.forEach { file ->
            runCatching { file.delete() }
            runCatching { File("${file.path}-wal").delete() }
            runCatching { File("${file.path}-shm").delete() }
        }
        tempDbFiles.clear()
    }

    private fun openInMemoryDb(): AppDatabase = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
        .allowMainThreadQueries()
        .build()
        .also { openDbs.add(it) }

    private fun createTempDbName(prefix: String): Pair<String, File> {
        val dbName = "${prefix}_${System.nanoTime()}.db"
        val file = context.getDatabasePath(dbName)
        file.parentFile?.mkdirs()
        if (file.exists()) file.delete()
        tempDbFiles.add(file)
        return dbName to file
    }

    private fun isoToNoonEpochMillis(dateIso: String, timeZone: TimeZone = utc): Long =
        requireNotNull(HabitLocalCalendar.parseIsoToLocalNoonCalendar(dateIso, timeZone)).timeInMillis

    // -------------------------------------------------------------------------
    // 1. ROOM v4 -> v5 MIGRATION & NON-DESTRUCTIVE DATA PRESERVATION
    // -------------------------------------------------------------------------

    @Test
    fun functional_01_migrationV4ToV5PreservesMapAndNotesDataAndEnforcesRestrictForeignKeys() = runBlocking {
        assertEquals(13, AppDatabaseContract.CURRENT_VERSION)
        val (dbName, dbFile) = createTempDbName("test_migration_v4_v5")

        val sqliteV4 = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        sqliteV4.version = 4
        // All 12 v4 tables matching AppDatabase v4 schema
        sqliteV4.execSQL("CREATE TABLE IF NOT EXISTS `retained_tiles` (`providerId` TEXT NOT NULL, `category` TEXT NOT NULL, `z` INTEGER NOT NULL, `x` INTEGER NOT NULL, `y` INTEGER NOT NULL, `filePath` TEXT NOT NULL, `byteSize` INTEGER NOT NULL, `checksum` TEXT NOT NULL, `fetchTimestamp` INTEGER NOT NULL, `etag` TEXT, `sourceUrl` TEXT NOT NULL, `attribution` TEXT NOT NULL, `retentionPermission` TEXT NOT NULL, `integrityStatus` TEXT NOT NULL, PRIMARY KEY(`providerId`, `category`, `z`, `x`, `y`))")
        sqliteV4.execSQL("CREATE TABLE IF NOT EXISTS `osm_pois` (`osmId` INTEGER NOT NULL, `name` TEXT NOT NULL, `category` TEXT NOT NULL, `subCategory` TEXT, `latitude` REAL NOT NULL, `longitude` REAL NOT NULL, `sourceTileZ` INTEGER NOT NULL, `sourceTileX` INTEGER NOT NULL, `sourceTileY` INTEGER NOT NULL, `tagsJson` TEXT NOT NULL, `layerName` TEXT NOT NULL, `fetchTimestamp` INTEGER NOT NULL, PRIMARY KEY(`osmId`))")
        sqliteV4.execSQL("CREATE TABLE IF NOT EXISTS `osm_buildings` (`osmId` INTEGER NOT NULL, `name` TEXT, `buildingType` TEXT NOT NULL, `heightMeters` REAL NOT NULL, `minHeightMeters` REAL NOT NULL, `sourceTileZ` INTEGER NOT NULL, `sourceTileX` INTEGER NOT NULL, `sourceTileY` INTEGER NOT NULL, `centroidLat` REAL NOT NULL, `centroidLng` REAL NOT NULL, `geometryJson` TEXT NOT NULL, PRIMARY KEY(`osmId`))")
        sqliteV4.execSQL("CREATE TABLE IF NOT EXISTS `osm_regions` (`osmId` INTEGER NOT NULL, `name` TEXT NOT NULL, `adminLevel` INTEGER NOT NULL, `boundaryType` TEXT NOT NULL, `sourceTileZ` INTEGER NOT NULL, `sourceTileX` INTEGER NOT NULL, `sourceTileY` INTEGER NOT NULL, PRIMARY KEY(`osmId`))")
        sqliteV4.execSQL("CREATE TABLE IF NOT EXISTS `osm_roads` (`osmId` INTEGER NOT NULL, `name` TEXT, `highwayClass` TEXT NOT NULL, `isOneway` INTEGER NOT NULL, `sourceTileZ` INTEGER NOT NULL, `sourceTileX` INTEGER NOT NULL, `sourceTileY` INTEGER NOT NULL, `geometryJson` TEXT NOT NULL, PRIMARY KEY(`osmId`))")
        sqliteV4.execSQL("CREATE TABLE IF NOT EXISTS `routing_graph_tiles` (`level` INTEGER NOT NULL, `tileIndex` INTEGER NOT NULL, `status` TEXT NOT NULL, `filePath` TEXT, `byteSize` INTEGER NOT NULL, `lastChecked` INTEGER NOT NULL, PRIMARY KEY(`level`, `tileIndex`))")
        sqliteV4.execSQL("CREATE TABLE IF NOT EXISTS `user_places` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `latitude` REAL NOT NULL, `longitude` REAL NOT NULL, `description` TEXT NOT NULL, `addressLabel` TEXT, `category` TEXT NOT NULL, `tagsCsv` TEXT NOT NULL, `isPlacemark` INTEGER NOT NULL, `linkedModuleRef` TEXT, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`id`))")
        sqliteV4.execSQL("CREATE INDEX IF NOT EXISTS `index_user_places_isPlacemark` ON `user_places` (`isPlacemark`)")
        sqliteV4.execSQL("CREATE INDEX IF NOT EXISTS `index_user_places_updatedAt` ON `user_places` (`updatedAt`)")
        sqliteV4.execSQL("CREATE TABLE IF NOT EXISTS `saved_routes` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `description` TEXT NOT NULL, `geometryJson` TEXT NOT NULL, `pointCount` INTEGER NOT NULL, `totalDistanceMeters` REAL NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`id`))")
        sqliteV4.execSQL("CREATE INDEX IF NOT EXISTS `index_saved_routes_updatedAt` ON `saved_routes` (`updatedAt`)")
        sqliteV4.execSQL("CREATE TABLE IF NOT EXISTS `route_waypoints` (`id` TEXT NOT NULL, `routeId` TEXT NOT NULL, `placeId` TEXT, `orderIndex` INTEGER NOT NULL, `name` TEXT NOT NULL, `latitude` REAL NOT NULL, `longitude` REAL NOT NULL, `notes` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`routeId`) REFERENCES `saved_routes`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE, FOREIGN KEY(`placeId`) REFERENCES `user_places`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL)")
        sqliteV4.execSQL("CREATE INDEX IF NOT EXISTS `index_route_waypoints_routeId` ON `route_waypoints` (`routeId`)")
        sqliteV4.execSQL("CREATE INDEX IF NOT EXISTS `index_route_waypoints_placeId` ON `route_waypoints` (`placeId`)")
        sqliteV4.execSQL("CREATE TABLE IF NOT EXISTS `saved_areas` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `latitude` REAL NOT NULL, `longitude` REAL NOT NULL, `addressLabel` TEXT NOT NULL, `locality` TEXT NOT NULL, `region` TEXT NOT NULL, `country` TEXT NOT NULL, `featureName` TEXT NOT NULL, `category` TEXT NOT NULL, `geographicDetails` TEXT NOT NULL, `nearbySummaryJson` TEXT NOT NULL, `retainedNearbyCount` INTEGER NOT NULL, `wikiTitle` TEXT, `wikiSummary` TEXT, `wikiUrl` TEXT, `wikidataId` TEXT, `sourceAttribution` TEXT NOT NULL, `dataProvenance` TEXT NOT NULL, `userNotes` TEXT NOT NULL, `tagsCsv` TEXT NOT NULL, `retrievedAt` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`id`))")
        sqliteV4.execSQL("CREATE INDEX IF NOT EXISTS `index_saved_areas_updatedAt` ON `saved_areas` (`updatedAt`)")
        sqliteV4.execSQL("CREATE INDEX IF NOT EXISTS `index_saved_areas_latitude_longitude` ON `saved_areas` (`latitude`, `longitude`)")
        sqliteV4.execSQL("CREATE TABLE IF NOT EXISTS `notes` (`id` TEXT NOT NULL, `title` TEXT NOT NULL, `body` TEXT NOT NULL, `noteType` TEXT NOT NULL, `colorKey` TEXT NOT NULL, `isArchived` INTEGER NOT NULL, `isDeleted` INTEGER NOT NULL, `deletedAt` INTEGER, `createdAt` INTEGER NOT NULL, `modifiedAt` INTEGER NOT NULL, PRIMARY KEY(`id`))")
        sqliteV4.execSQL("CREATE INDEX IF NOT EXISTS `index_notes_isDeleted_isArchived_modifiedAt` ON `notes` (`isDeleted`, `isArchived`, `modifiedAt`)")
        sqliteV4.execSQL("CREATE INDEX IF NOT EXISTS `index_notes_createdAt` ON `notes` (`createdAt`)")
        sqliteV4.execSQL("CREATE INDEX IF NOT EXISTS `index_notes_colorKey` ON `notes` (`colorKey`)")
        sqliteV4.execSQL("CREATE TABLE IF NOT EXISTS `note_checklist_items` (`id` TEXT NOT NULL, `noteId` TEXT NOT NULL, `text` TEXT NOT NULL, `isChecked` INTEGER NOT NULL, `sortOrder` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`noteId`) REFERENCES `notes`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
        sqliteV4.execSQL("CREATE INDEX IF NOT EXISTS `index_note_checklist_items_noteId` ON `note_checklist_items` (`noteId`)")
        sqliteV4.execSQL("CREATE INDEX IF NOT EXISTS `index_note_checklist_items_noteId_sortOrder` ON `note_checklist_items` (`noteId`, `sortOrder`)")

        // Seed v4 Map and Notes user records
        sqliteV4.execSQL("INSERT INTO `retained_tiles` VALUES ('openfreemap', 'OSM_VECTOR', 14, 11, 22, '/tmp/v4.pbf', 400, 'sha', 1000, NULL, 'https://tiles.example', 'OSM', 'PERMITTED', 'VALID')")
        sqliteV4.execSQL("INSERT INTO `osm_pois` VALUES (4001, 'Old Library', 'amenity', 'library', 39.9, 32.8, 14, 11, 22, '{}', 'poi', 1000)")
        sqliteV4.execSQL("INSERT INTO `user_places` VALUES ('p_v4', 'Summit', 39.91, 32.81, 'Overlook', 'Trail 1', 'placemark', 'hike', 1, NULL, 1000, 1000)")
        sqliteV4.execSQL("INSERT INTO `saved_routes` VALUES ('r_v4', 'Valley Loop', 'Scenic', '[[39.9,32.8],[39.91,32.81]]', 2, 1500.0, 1000, 1000)")
        sqliteV4.execSQL("INSERT INTO `route_waypoints` VALUES ('wp_v4', 'r_v4', 'p_v4', 0, 'Trailhead', 39.9, 32.8, 'Parking', 1000)")
        sqliteV4.execSQL("INSERT INTO `saved_areas` VALUES ('a_v4', 'Bay', 39.9, 32.8, 'Pier', 'City', 'Region', 'Country', 'Bay', 'bay', 'Water', '[]', 0, NULL, NULL, NULL, NULL, 'Local OSM', 'LOCAL_ONLY', 'Notes', 'water', 1000, 1000, 1000)")
        sqliteV4.execSQL("INSERT INTO `notes` VALUES ('n_v4', 'Packing List', 'Keep warm', 'CHECKLIST', 'DEFAULT', 0, 0, NULL, 1000, 1000)")
        sqliteV4.execSQL("INSERT INTO `note_checklist_items` VALUES ('ci_v4', 'n_v4', 'Headlamp', 1, 0, 1000, 1000)")
        sqliteV4.close()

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

        // All v4 Map and Notes data survived intact
        assertEquals(1, migrated.retainedTileDao().getTileCount())
        assertEquals("Old Library", migrated.osmPoiDao().getPoiById(4001)?.name)
        assertEquals("Summit", migrated.userPlaceDao().getPlaceById("p_v4")?.name)
        assertEquals(1, migrated.savedRouteDao().getRouteCount())
        assertEquals("Trailhead", migrated.savedRouteDao().getRouteWithWaypoints("r_v4")?.waypoints?.firstOrNull()?.name)
        assertEquals("Bay", migrated.savedAreaDao().getSavedAreaById("a_v4")?.name)
        val preservedNote = migrated.notesDao().getNoteWithItemsById("n_v4")
        assertNotNull(preservedNote)
        assertEquals("Packing List", preservedNote!!.note.title)
        assertEquals(1, preservedNote.sortedItems().size)
        assertEquals("Headlamp", preservedNote.sortedItems().first().text)

        // All 5 new v5 tables exist and unique recordKey index is active
        val writable = migrated.openHelper.writableDatabase
        val tables = mutableSetOf<String>()
        writable.query("SELECT name FROM sqlite_master WHERE type='table'").use { cursor ->
            while (cursor.moveToNext()) tables.add(cursor.getString(0))
        }
        assertTrue(tables.containsAll(listOf("habits", "habit_sub_habits", "habit_config_revisions", "habit_records", "task_progress_logs")))

        // Verify ON DELETE RESTRICT prevents accidental cascade loss of historical records
        val repo = HabitsRepository(
            dao = migrated.habitsDao(),
            clock = { isoToNoonEpochMillis("2026-11-28", utc) },
            timeZoneProvider = { utc }
        )
        val created = repo.createHabit(
            HabitDraft(name = "Protected Habit", kind = HabitKind.YES_NO, schedule = HabitScheduleConfig(HabitScheduleType.DAILY))
        ).getOrThrow()
        repo.toggleYesNoCheckIn(created.id, "2026-11-28").getOrThrow()

        try {
            migrated.habitsDao().hardDeleteHabitRowUnsafeForTestOnly(created.id)
            fail("Expected SQLiteConstraintException due to ON DELETE RESTRICT foreign keys")
        } catch (_: SQLiteConstraintException) {
            // Expected — destructive hard delete is blocked when revisions/records exist
        }
    }

    // -------------------------------------------------------------------------
    // 2. PERSISTENCE, RELOAD, EDIT, ARCHIVE/RESTORE, COMBINATION & CONCURRENCY
    // -------------------------------------------------------------------------

    @Test
    fun functional_02_persistenceSurvivesReopenAndPreservesHistoryAcrossEditsArchiveAndSoftDelete() = runBlocking {
        val (dbName, _) = createTempDbName("test_habits_reload")
        var nowMs = isoToNoonEpochMillis("2026-11-20", utc)

        val db1 = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .addMigrations(AppDatabase.MIGRATION_1_2, AppDatabase.MIGRATION_2_3, AppDatabase.MIGRATION_3_4, AppDatabase.MIGRATION_4_5, AppDatabase.MIGRATION_5_6, AppDatabase.MIGRATION_6_7, AppDatabase.MIGRATION_7_8, AppDatabase.MIGRATION_8_9, AppDatabase.MIGRATION_9_10, AppDatabase.MIGRATION_10_11, AppDatabase.MIGRATION_11_12, AppDatabase.MIGRATION_12_13)
            .allowMainThreadQueries()
            .build()
        val repo1 = HabitsRepository(db1.habitsDao(), clock = { nowMs }, timeZoneProvider = { utc })

        val habit = repo1.createHabit(
            HabitDraft(
                name = "Hydrate",
                icon = "💧",
                notes = "Drink water",
                kind = HabitKind.MEASURABLE,
                schedule = HabitScheduleConfig(HabitScheduleType.DAILY),
                measurable = HabitMeasurableConfig(HabitTargetComparison.AT_LEAST, 6.0, "cups")
            )
        ).getOrThrow()
        repo1.recordMeasurableValue(habit.id, "2026-11-20", 7.0).getOrThrow()

        // Edit habit on a later date (rename + raise target to 10 cups)
        nowMs = isoToNoonEpochMillis("2026-11-25", utc)
        repo1.updateHabit(
            habit.id,
            HabitDraft(
                name = "Hydrate More",
                icon = "💧",
                notes = "Higher goal",
                kind = HabitKind.MEASURABLE,
                schedule = HabitScheduleConfig(HabitScheduleType.DAILY),
                measurable = HabitMeasurableConfig(HabitTargetComparison.AT_LEAST, 10.0, "cups")
            )
        ).getOrThrow()
        repo1.recordMeasurableValue(habit.id, "2026-11-25", 8.0).getOrThrow()

        // Archive then restore -> history remains intact
        repo1.setItemStatus(habit.id, HabitStatus.ARCHIVED).getOrThrow()
        assertEquals(0, repo1.observeActiveItems().first().size)
        assertEquals(1, repo1.observeArchivedItems().first().size)

        repo1.setItemStatus(habit.id, HabitStatus.ACTIVE).getOrThrow()
        db1.close()

        // Reopen database from disk (simulated app restart)
        val db2 = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .addMigrations(AppDatabase.MIGRATION_1_2, AppDatabase.MIGRATION_2_3, AppDatabase.MIGRATION_3_4, AppDatabase.MIGRATION_4_5, AppDatabase.MIGRATION_5_6, AppDatabase.MIGRATION_6_7, AppDatabase.MIGRATION_7_8, AppDatabase.MIGRATION_8_9, AppDatabase.MIGRATION_9_10, AppDatabase.MIGRATION_10_11, AppDatabase.MIGRATION_11_12, AppDatabase.MIGRATION_12_13)
            .allowMainThreadQueries()
            .build()
            .also { openDbs.add(it) }
        val repo2 = HabitsRepository(db2.habitsDao(), clock = { nowMs }, timeZoneProvider = { utc })

        val reloaded = repo2.getItemById(habit.id)
        assertNotNull(reloaded)
        assertEquals("Hydrate More", reloaded!!.name)
        assertEquals(2, reloaded.records.size)

        // Day 2026-11-20 (7 cups) is STILL met under the historical 6-cup revision!
        val day20 = HabitsAnalyticsEngine.evaluateHabitDay(reloaded, "2026-11-20", "2026-11-25", utc)
        assertEquals(HabitDayOutcome.COMPLETED, day20.outcome)
        assertTrue(day20.isMet)

        // Day 2026-11-25 (8 cups) is evaluated under the new 10-cup revision -> LOGGED_UNMET!
        val day25 = HabitsAnalyticsEngine.evaluateHabitDay(reloaded, "2026-11-25", "2026-11-25", utc)
        assertEquals(HabitDayOutcome.LOGGED_UNMET, day25.outcome)
        assertFalse(day25.isMet)

        // Soft delete hides from active & archived while preserving historical rows in DB
        repo2.softDeleteItem(habit.id).getOrThrow()
        assertEquals(0, repo2.observeActiveItems().first().size)
        assertEquals(0, repo2.observeArchivedItems().first().size)
        assertEquals(2, db2.habitsDao().getRecordsForHabit(habit.id).size)
    }

    @Test
    fun functional_03_combinationHabitOrdersChildrenDerivesProgressAndPreservesRemovedChildHistory() = runBlocking {
        val db = openInMemoryDb()
        var nowMs = isoToNoonEpochMillis("2026-11-26", utc)
        val repo = HabitsRepository(db.habitsDao(), clock = { nowMs }, timeZoneProvider = { utc })

        val combo = repo.createHabit(
            HabitDraft(
                name = "Morning Stack",
                kind = HabitKind.COMBINATION,
                schedule = HabitScheduleConfig(HabitScheduleType.DAILY),
                subHabits = listOf(
                    SubHabitDraft(
                        name = "Read",
                        kind = HabitKind.MEASURABLE,
                        schedule = HabitScheduleConfig(HabitScheduleType.DAILY),
                        measurable = HabitMeasurableConfig(HabitTargetComparison.AT_LEAST, 20.0, "min")
                    ),
                    SubHabitDraft(
                        name = "Stretch",
                        kind = HabitKind.YES_NO,
                        schedule = HabitScheduleConfig(HabitScheduleType.DAILY)
                    )
                )
            )
        ).getOrThrow()

        assertEquals(2, combo.activeSubHabits.size)
        val readId = combo.activeSubHabits[0].id
        val stretchId = combo.activeSubHabits[1].id

        // Log 1 of 2 children on 2026-11-26 -> parent is 50% CombinationPartial
        repo.recordMeasurableValue(combo.id, "2026-11-26", 25.0, subHabitId = readId).getOrThrow()
        var current = repo.getItemById(combo.id)!!
        val partialEval = HabitsAnalyticsEngine.evaluateHabitDay(current, "2026-11-26", "2026-11-26", utc)
        assertEquals(HabitDayOutcome.COMBINATION_PARTIAL, partialEval.outcome)
        assertEquals(50, partialEval.combinationPercent)

        // Log second child -> parent becomes 100% COMPLETED
        repo.toggleYesNoCheckIn(combo.id, "2026-11-26", subHabitId = stretchId).getOrThrow()
        current = repo.getItemById(combo.id)!!
        val fullEval = HabitsAnalyticsEngine.evaluateHabitDay(current, "2026-11-26", "2026-11-26", utc)
        assertEquals(HabitDayOutcome.COMPLETED, fullEval.outcome)
        assertEquals(100, fullEval.combinationPercent)

        // Edit Combination: reorder & remove Stretch; ensure Stretch's record stays in DB
        nowMs = isoToNoonEpochMillis("2026-11-27", utc)
        val updated = repo.updateHabit(
            combo.id,
            HabitDraft(
                name = "Morning Stack",
                kind = HabitKind.COMBINATION,
                schedule = HabitScheduleConfig(HabitScheduleType.DAILY),
                subHabits = listOf(
                    SubHabitDraft(
                        name = "Hydrate",
                        kind = HabitKind.YES_NO,
                        schedule = HabitScheduleConfig(HabitScheduleType.DAILY)
                    ),
                    SubHabitDraft(
                        id = readId,
                        name = "Read",
                        kind = HabitKind.MEASURABLE,
                        schedule = HabitScheduleConfig(HabitScheduleType.DAILY),
                        measurable = HabitMeasurableConfig(HabitTargetComparison.AT_LEAST, 20.0, "min")
                    )
                )
            )
        ).getOrThrow()

        assertEquals(listOf("Hydrate", "Read"), updated.activeSubHabits.map { it.name })
        // Removed Stretch row is soft-deleted, and its 2026-11-26 check-in record is still preserved!
        val allSubs = db.habitsDao().getSubHabitsForParent(combo.id)
        val removedStretch = allSubs.firstOrNull { it.id == stretchId }
        assertNotNull(removedStretch)
        assertTrue(removedStretch!!.isDeleted)
        assertTrue(db.habitsDao().getRecordsForHabit(combo.id).any { it.subHabitId == stretchId && it.dateIso == "2026-11-26" })
    }

    @Test
    fun functional_04_concurrentCheckInsAndReorderStayRaceFreeWithZeroDuplicates() = runBlocking {
        val db = openInMemoryDb()
        val nowMs = isoToNoonEpochMillis("2026-11-28", utc)
        val repo = HabitsRepository(db.habitsDao(), clock = { nowMs }, timeZoneProvider = { utc })

        val h1 = repo.createHabit(HabitDraft(name = "First", kind = HabitKind.YES_NO, schedule = HabitScheduleConfig(HabitScheduleType.DAILY))).getOrThrow()
        val h2 = repo.createHabit(HabitDraft(name = "Second", kind = HabitKind.MEASURABLE, schedule = HabitScheduleConfig(HabitScheduleType.DAILY), measurable = HabitMeasurableConfig(HabitTargetComparison.EXACTLY, 10.0, "reps"))).getOrThrow()

        // 11 concurrent toggles on the same Yes/No cell -> odd count ends completed, max 1 row in DB
        coroutineScope {
            (1..11).map {
                async { repo.toggleYesNoCheckIn(h1.id, "2026-11-28") }
            }.awaitAll()
        }
        val h1Records = db.habitsDao().getRecordsForHabit(h1.id)
        assertEquals(1, h1Records.size)
        assertEquals(true, h1Records.first().isCompleted)

        // 10 concurrent measurable writes on the same cell -> exactly 1 row in DB (no duplicates)
        coroutineScope {
            (1..10).map { i ->
                async { repo.recordMeasurableValue(h2.id, "2026-11-28", i.toDouble()) }
            }.awaitAll()
        }
        assertEquals(1, db.habitsDao().getRecordsForHabit(h2.id).size)

        // Reorder items and confirm sort order persisted
        repo.reorderItems(listOf(h2.id, h1.id)).getOrThrow()
        val ordered = repo.observeActiveItems().first()
        assertEquals(listOf(h2.id, h1.id), ordered.map { it.id })
    }

    // -------------------------------------------------------------------------
    // 3. SCHEDULING, WEEKLY TARGETS, TIMEZONES, PAUSED WINDOWS & FUTURE GUARD
    // -------------------------------------------------------------------------

    @Test
    fun functional_05_weeklyTargetSemanticsNeverMarkUnselectedDaysMissedAndComputesWeekStreaks() = runBlocking {
        val db = openInMemoryDb()
        // Week 1: Mon 2026-11-09..Sun 2026-11-15
        // Week 2: Mon 2026-11-16..Sun 2026-11-22
        // Week 3 (current): Mon 2026-11-23..Sun 2026-11-29 (today = Thu 2026-11-26)
        var nowMs = isoToNoonEpochMillis("2026-11-09", utc)
        val repo = HabitsRepository(db.habitsDao(), clock = { nowMs }, timeZoneProvider = { utc })

        val weekly = repo.createHabit(
            HabitDraft(
                name = "Gym 3x/week",
                kind = HabitKind.YES_NO,
                schedule = HabitScheduleConfig(
                    type = HabitScheduleType.WEEKLY_TARGET,
                    weeklyTargetCount = 3
                )
            )
        ).getOrThrow()

        nowMs = isoToNoonEpochMillis("2026-11-26", utc)
        // Week 1: 3 completions (Mon, Wed, Fri) -> MET
        listOf("2026-11-09", "2026-11-11", "2026-11-13").forEach {
            repo.toggleYesNoCheckIn(weekly.id, it).getOrThrow()
        }
        // Week 2: 3 completions (Tue, Thu, Sun) -> MET
        listOf("2026-11-17", "2026-11-19", "2026-11-22").forEach {
            repo.toggleYesNoCheckIn(weekly.id, it).getOrThrow()
        }
        // Week 3 (current week): 2 completions so far (Mon 23, Wed 25); Tue 24 unselected!
        listOf("2026-11-23", "2026-11-25").forEach {
            repo.toggleYesNoCheckIn(weekly.id, it).getOrThrow()
        }

        val reloaded = repo.getItemById(weekly.id)!!
        // CRITICAL: Unselected past day (Tue 2026-11-24) MUST NOT be marked MISSED!
        val tueEval = HabitsAnalyticsEngine.evaluateHabitDay(reloaded, "2026-11-24", "2026-11-26", utc)
        assertEquals(HabitDayOutcome.WEEKLY_OPEN, tueEval.outcome)
        assertEquals(HabitDayCellState.InactiveScheduled, tueEval.cellState)

        // Analytics: week-based streak = 2 completed weeks (current week in progress doesn't break streak)
        val summary = HabitsAnalyticsEngine.computeHabitAnalytics(reloaded, "2026-11-26", StatsPeriod.ALL_TIME, utc)
        assertEquals(HabitStreakUnit.WEEKS, summary.streak.unit)
        assertEquals(2, summary.streak.currentStreak)
        assertEquals(2, summary.streak.longestStreak)
        assertEquals(2, summary.currentWeekCompletedDays)
        assertEquals(3, summary.currentWeekTargetDays)

        // Complete 3rd day in current week -> current & longest streak becomes 3 weeks!
        repo.toggleYesNoCheckIn(weekly.id, "2026-11-26").getOrThrow()
        val updatedSummary = HabitsAnalyticsEngine.computeHabitAnalytics(
            repo.getItemById(weekly.id)!!,
            "2026-11-26",
            StatsPeriod.ALL_TIME,
            utc
        )
        assertEquals(3, updatedSummary.streak.currentStreak)
        assertEquals(3, updatedSummary.streak.longestStreak)

        // Grid row displays weekly progress summary ("3/3 this wk")
        val cols = buildRecentHabitDateColumns(nowMs, timeZone = utc)
        val gridRow = HabitsAnalyticsEngine.toGridItem(repo.getItemById(weekly.id)!!, cols, "2026-11-26", utc) as HabitGridItem.HabitRow
        assertTrue(gridRow.scheduleSummary.contains("3/3 this wk"))
    }

    @Test
    fun functional_06_customWeekdaysSpecificDatesTimezoneBoundariesAndFutureGuards() = runBlocking {
        val db = openInMemoryDb()
        var nowMs = isoToNoonEpochMillis("2026-11-23", utc) // Monday
        val repo = HabitsRepository(db.habitsDao(), clock = { nowMs }, timeZoneProvider = { utc })

        val custom = repo.createHabit(
            HabitDraft(
                name = "Mon/Wed/Fri Run",
                kind = HabitKind.YES_NO,
                schedule = HabitScheduleConfig(
                    type = HabitScheduleType.CUSTOM_WEEKDAYS,
                    customWeekdays = setOf(HabitWeekday.MONDAY, HabitWeekday.WEDNESDAY, HabitWeekday.FRIDAY)
                )
            )
        ).getOrThrow()

        val specific = repo.createHabit(
            HabitDraft(
                name = "Monthly Review",
                kind = HabitKind.YES_NO,
                schedule = HabitScheduleConfig(
                    type = HabitScheduleType.SPECIFIC_DATES,
                    specificDates = listOf("2026-11-24", "2026-11-28")
                )
            )
        ).getOrThrow()

        // Advance to Saturday 2026-11-28
        nowMs = isoToNoonEpochMillis("2026-11-28", utc)
        repo.toggleYesNoCheckIn(custom.id, "2026-11-23").getOrThrow() // Mon
        repo.toggleYesNoCheckIn(custom.id, "2026-11-25").getOrThrow() // Wed
        repo.toggleYesNoCheckIn(custom.id, "2026-11-27").getOrThrow() // Fri

        val customItem = repo.getItemById(custom.id)!!
        // Tue 2026-11-24 is NOT_SCHEDULED (never MISSED)
        assertEquals(
            HabitDayOutcome.NOT_SCHEDULED,
            HabitsAnalyticsEngine.evaluateHabitDay(customItem, "2026-11-24", "2026-11-28", utc).outcome
        )
        // Mon/Wed/Fri all completed -> 3-day scheduled streak & 100% completion rate (3/3)
        val customStats = HabitsAnalyticsEngine.computeHabitAnalytics(customItem, "2026-11-28", StatsPeriod.LAST_7_DAYS, utc)
        assertEquals(3, customStats.streak.currentStreak)
        assertEquals(100, customStats.completionRate.percentage)
        assertEquals(3, customStats.completionRate.eligibleCount)

        // Specific dates: 2026-11-24 missed, 2026-11-25 NOT_SCHEDULED, 2026-11-28 PENDING_TODAY
        val specificItem = repo.getItemById(specific.id)!!
        assertEquals(HabitDayOutcome.MISSED, HabitsAnalyticsEngine.evaluateHabitDay(specificItem, "2026-11-24", "2026-11-28", utc).outcome)
        assertEquals(HabitDayOutcome.NOT_SCHEDULED, HabitsAnalyticsEngine.evaluateHabitDay(specificItem, "2026-11-25", "2026-11-28", utc).outcome)
        assertEquals(HabitDayOutcome.PENDING_TODAY, HabitsAnalyticsEngine.evaluateHabitDay(specificItem, "2026-11-28", "2026-11-28", utc).outcome)

        // Future date check-in is strictly rejected
        val futureToggle = repo.toggleYesNoCheckIn(custom.id, "2026-11-29")
        assertTrue(futureToggle.isFailure)

        // Timezone boundary test: 2026-11-28T20:00:00Z is 2026-11-28 in America/Los_Angeles (UTC-8)
        // and 2026-11-29 in Asia/Tokyo (UTC+9)
        val instantUtc = isoToNoonEpochMillis("2026-11-28", utc) + 8 * 3_600_000L
        val laTz = TimeZone.getTimeZone("America/Los_Angeles")
        val tokyoTz = TimeZone.getTimeZone("Asia/Tokyo")
        assertEquals("2026-11-28", HabitLocalCalendar.epochMillisToLocalIso(instantUtc, laTz))
        assertEquals("2026-11-29", HabitLocalCalendar.epochMillisToLocalIso(instantUtc, tokyoTz))
        assertEquals("2026-11-28", buildRecentHabitDateColumns(instantUtc, timeZone = laTz).first().dateIso)
        assertEquals("2026-11-29", buildRecentHabitDateColumns(instantUtc, timeZone = tokyoTz).first().dateIso)

        // ISO Monday–Sunday week boundaries verified across Sunday -> Monday rollover
        assertEquals("2026-11-23", HabitLocalCalendar.weekStartMondayIso("2026-11-29", utc)) // Sunday belongs to Mon Nov 23 week
        assertEquals("2026-11-30", HabitLocalCalendar.weekStartMondayIso("2026-11-30", utc)) // Monday starts new week
    }

    @Test
    fun functional_07_pausedWindowsNeverMarkMissedOrBreakStreaksAndInsufficientHistoryIsHonest() = runBlocking {
        val db = openInMemoryDb()
        var nowMs = isoToNoonEpochMillis("2026-11-20", utc)
        val repo = HabitsRepository(db.habitsDao(), clock = { nowMs }, timeZoneProvider = { utc })

        val habit = repo.createHabit(
            HabitDraft(name = "Journal", kind = HabitKind.YES_NO, schedule = HabitScheduleConfig(HabitScheduleType.DAILY))
        ).getOrThrow()

        // Complete Nov 20 & Nov 21
        repo.toggleYesNoCheckIn(habit.id, "2026-11-20").getOrThrow()
        nowMs = isoToNoonEpochMillis("2026-11-21", utc)
        repo.toggleYesNoCheckIn(habit.id, "2026-11-21").getOrThrow()

        // Pause on Nov 22..24
        nowMs = isoToNoonEpochMillis("2026-11-22", utc)
        repo.setItemStatus(habit.id, HabitStatus.PAUSED).getOrThrow()

        // Resume on Nov 25 and complete Nov 25
        nowMs = isoToNoonEpochMillis("2026-11-25", utc)
        repo.setItemStatus(habit.id, HabitStatus.ACTIVE).getOrThrow()
        repo.toggleYesNoCheckIn(habit.id, "2026-11-25").getOrThrow()

        val reloaded = repo.getItemById(habit.id)!!
        // Paused days (Nov 22, 23, 24) are PAUSED — NEVER MISSED!
        assertEquals(HabitDayOutcome.PAUSED, HabitsAnalyticsEngine.evaluateHabitDay(reloaded, "2026-11-23", "2026-11-25", utc).outcome)
        // Before creation (Nov 19) is BEFORE_CREATION — NEVER MISSED!
        assertEquals(HabitDayOutcome.BEFORE_CREATION, HabitsAnalyticsEngine.evaluateHabitDay(reloaded, "2026-11-19", "2026-11-25", utc).outcome)

        // Streak survives paused window: Nov 20, Nov 21, [paused Nov 22-24], Nov 25 = 3-day streak, 100% rate (3/3)
        val stats = HabitsAnalyticsEngine.computeHabitAnalytics(reloaded, "2026-11-25", StatsPeriod.LAST_7_DAYS, utc)
        assertEquals(3, stats.streak.currentStreak)
        assertEquals(100, stats.completionRate.percentage)
        assertEquals(3, stats.completionRate.eligibleCount)

        // Brand-new habit immediately paused has 0 eligible days -> percentage is null (Insufficient history)
        val pausedOnly = repo.createHabit(
            HabitDraft(name = "Future Paused", kind = HabitKind.YES_NO, schedule = HabitScheduleConfig(HabitScheduleType.DAILY))
        ).getOrThrow()
        repo.setItemStatus(pausedOnly.id, HabitStatus.PAUSED).getOrThrow()
        val pausedStats = HabitsAnalyticsEngine.computeHabitAnalytics(
            repo.getItemById(pausedOnly.id)!!,
            "2026-11-25",
            StatsPeriod.LAST_7_DAYS,
            utc
        )
        assertEquals(0, pausedStats.completionRate.eligibleCount)
        assertNull(pausedStats.completionRate.percentage)
    }

    // -------------------------------------------------------------------------
    // 4. MEASURABLE TARGETS & FINITE TASKS (ZERO STREAKS)
    // -------------------------------------------------------------------------

    @Test
    fun functional_08_measurableAllThreeComparisonModesAndFiniteTaskQuotaLifecycle() = runBlocking {
        val db = openInMemoryDb()
        var nowMs = isoToNoonEpochMillis("2026-11-26", utc)
        val repo = HabitsRepository(db.habitsDao(), clock = { nowMs }, timeZoneProvider = { utc })

        val atLeast = repo.createHabit(
            HabitDraft(
                name = "Steps",
                kind = HabitKind.MEASURABLE,
                schedule = HabitScheduleConfig(HabitScheduleType.DAILY),
                measurable = HabitMeasurableConfig(HabitTargetComparison.AT_LEAST, 8000.0, "steps")
            )
        ).getOrThrow()
        val atMost = repo.createHabit(
            HabitDraft(
                name = "Sugar",
                kind = HabitKind.MEASURABLE,
                schedule = HabitScheduleConfig(HabitScheduleType.DAILY),
                measurable = HabitMeasurableConfig(HabitTargetComparison.AT_MOST, 25.0, "g")
            )
        ).getOrThrow()
        val exact = repo.createHabit(
            HabitDraft(
                name = "Pomodoros",
                kind = HabitKind.MEASURABLE,
                schedule = HabitScheduleConfig(HabitScheduleType.DAILY),
                measurable = HabitMeasurableConfig(HabitTargetComparison.EXACTLY, 4.0, "blocks")
            )
        ).getOrThrow()

        repo.recordMeasurableValue(atLeast.id, "2026-11-26", 8500.0).getOrThrow()
        repo.recordMeasurableValue(atMost.id, "2026-11-26", 30.0).getOrThrow() // Exceeds AT_MOST -> unmet!
        repo.recordMeasurableValue(exact.id, "2026-11-26", 4.0).getOrThrow()

        assertTrue(HabitsAnalyticsEngine.evaluateHabitDay(repo.getItemById(atLeast.id)!!, "2026-11-26", "2026-11-26", utc).isMet)
        assertFalse(HabitsAnalyticsEngine.evaluateHabitDay(repo.getItemById(atMost.id)!!, "2026-11-26", "2026-11-26", utc).isMet)
        assertTrue(HabitsAnalyticsEngine.evaluateHabitDay(repo.getItemById(exact.id)!!, "2026-11-26", "2026-11-26", utc).isMet)

        // Clearing measurable entry removes record cleanly
        repo.clearHabitRecord(exact.id, "2026-11-26").getOrThrow()
        assertEquals(HabitDayOutcome.PENDING_TODAY, HabitsAnalyticsEngine.evaluateHabitDay(repo.getItemById(exact.id)!!, "2026-11-26", "2026-11-26", utc).outcome)

        // Finite task lifecycle: NOT_STARTED -> IN_PROGRESS -> COMPLETED, overdue detection, no negative total
        val task = repo.createTask(
            TaskDraft(
                name = "Complete Algorithms Course",
                totalQuota = 10,
                unit = "modules",
                deadlineIso = "2026-11-27"
            )
        ).getOrThrow()
        assertEquals(TaskQuotaStatus.NOT_STARTED, HabitsAnalyticsEngine.computeTaskAnalytics(task, "2026-11-26", utc).status)

        // Rejects decrement below zero
        assertTrue(repo.logTaskProgressIncrement(task.id, -1).isFailure)

        // Log +4 on Nov 26, then +6 on Nov 28 (after deadline -> reaches completion)
        repo.logTaskProgressIncrement(task.id, 4, note = "Intro modules").getOrThrow()
        nowMs = isoToNoonEpochMillis("2026-11-28", utc)
        val inProgressAnalytics = HabitsAnalyticsEngine.computeTaskAnalytics(repo.getItemById(task.id)!!, "2026-11-28", utc)
        assertEquals(TaskQuotaStatus.IN_PROGRESS, inProgressAnalytics.status)
        assertEquals(6, inProgressAnalytics.remainingUnits)
        assertTrue(inProgressAnalytics.isOverdue)
        assertNull(inProgressAnalytics.completedAtEpochMs)

        repo.logTaskProgressIncrement(task.id, 6, note = "Final modules").getOrThrow()
        val doneAnalytics = HabitsAnalyticsEngine.computeTaskAnalytics(repo.getItemById(task.id)!!, "2026-11-28", utc)
        assertEquals(TaskQuotaStatus.COMPLETED, doneAnalytics.status)
        assertEquals(0, doneAnalytics.remainingUnits)
        assertFalse(doneAnalytics.isOverdue)
        assertNotNull(doneAnalytics.completedAtEpochMs)
        assertEquals(2, doneAnalytics.progressSeries.size)
        assertEquals(10, doneAnalytics.progressSeries.last().cumulativeUnits)

        // Raising task quota above current clears completion timestamp
        repo.updateTask(
            task.id,
            TaskDraft(name = "Complete Algorithms Course", totalQuota = 15, unit = "modules", deadlineIso = "2026-12-05")
        ).getOrThrow()
        val reopenedAnalytics = HabitsAnalyticsEngine.computeTaskAnalytics(repo.getItemById(task.id)!!, "2026-11-28", utc)
        assertEquals(TaskQuotaStatus.IN_PROGRESS, reopenedAnalytics.status)
        assertEquals(5, reopenedAnalytics.remainingUnits)
        assertNull(reopenedAnalytics.completedAtEpochMs)
    }

    // -------------------------------------------------------------------------
    // 5. DIAGNOSTIC PRIVACY / LOG KEEPER GUARANTEE & VIEWMODEL RELOAD
    // -------------------------------------------------------------------------

    @Test
    fun functional_09_diagnosticLogsNeverContainPersonalHabitOrTaskContent() = runBlocking {
        val db = openInMemoryDb()
        val nowMs = isoToNoonEpochMillis("2026-11-28", utc)
        val repo = HabitsRepository(db.habitsDao(), clock = { nowMs }, timeZoneProvider = { utc })

        DiagnosticRepository.clear(logNotice = false)

        val secretHabitName = "CANARY_HABIT_PRIVATE_9182"
        val secretHabitNote = "CANARY_NOTE_CONFIDENTIAL_7741"
        val secretUnit = "CANARY_UNIT_XYZ"
        val secretTaskName = "CANARY_TASK_SENSITIVE_6632"
        val secretTaskLogNote = "CANARY_LOG_MEMO_5501"

        val habit = repo.createHabit(
            HabitDraft(
                name = secretHabitName,
                notes = secretHabitNote,
                kind = HabitKind.MEASURABLE,
                schedule = HabitScheduleConfig(HabitScheduleType.DAILY),
                measurable = HabitMeasurableConfig(HabitTargetComparison.AT_LEAST, 42.0, secretUnit)
            )
        ).getOrThrow()
        repo.recordMeasurableValue(habit.id, "2026-11-28", 55.0).getOrThrow()
        repo.setItemStatus(habit.id, HabitStatus.PAUSED).getOrThrow()
        repo.setItemStatus(habit.id, HabitStatus.ARCHIVED).getOrThrow()
        repo.softDeleteItem(habit.id).getOrThrow()

        val task = repo.createTask(
            TaskDraft(name = secretTaskName, notes = secretHabitNote, totalQuota = 5, unit = secretUnit)
        ).getOrThrow()
        repo.logTaskProgressIncrement(task.id, 2, note = secretTaskLogNote).getOrThrow()

        val exportReport = DiagnosticRepository.getExportReport()
        assertFalse("Diagnostic logs leaked habit name!", exportReport.contains(secretHabitName))
        assertFalse("Diagnostic logs leaked habit notes!", exportReport.contains(secretHabitNote))
        assertFalse("Diagnostic logs leaked measurable unit!", exportReport.contains(secretUnit))
        assertFalse("Diagnostic logs leaked task name!", exportReport.contains(secretTaskName))
        assertFalse("Diagnostic logs leaked task progress note!", exportReport.contains(secretTaskLogNote))
        assertFalse("Diagnostic logs leaked personal numeric value!", exportReport.contains("55.0"))

        // Also verify HabitsViewModel reloads persisted active items cleanly
        val vm = HabitsViewModel(
            application = app,
            repository = repo,
            clock = { nowMs },
            timeZoneProvider = { utc }
        )
        // Allow ViewModel coroutine to collect from in-memory Room Flow on Robolectric MainLooper
        val mainLooper = Shadows.shadowOf(Looper.getMainLooper())
        var attempts = 0
        while (vm.uiState.value.isLoading && attempts < 80) {
            mainLooper.idle()
            if (!vm.uiState.value.isLoading) break
            Thread.sleep(25L)
            attempts++
        }
        mainLooper.idle()
        assertFalse(vm.uiState.value.isLoading)
        assertEquals(1, vm.uiState.value.gridItems.size)
        assertEquals(secretTaskName, vm.uiState.value.gridItems.first().name)
    }

    // -------------------------------------------------------------------------
    // 6. ROOM v5 -> v6 MIGRATION, ATOMIC MEASURABLE +1, DAILY NOTES & BULK OPS
    // -------------------------------------------------------------------------

    @Test
    fun functional_10_migrationV5ToV6PreservesAllDataAndAddsDefaultEmptyNoteColumn() = runBlocking {
        assertEquals(13, AppDatabaseContract.CURRENT_VERSION)
        val (dbName, dbFile) = createTempDbName("test_migration_v5_v6")

        val sqliteV5 = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        sqliteV5.version = 5
        // Authentic v5 schema created directly from the committed Room v5 schema export (5.json)
        val v5SchemaFile = File("schemas/com.example.data.db.AppDatabase/5.json").takeIf { it.exists() }
            ?: File("app/schemas/com.example.data.db.AppDatabase/5.json")
        assertTrue("Authentic v5 schema must exist at ${v5SchemaFile.path}", v5SchemaFile.exists())
        val v5Entities = org.json.JSONObject(v5SchemaFile.readText())
            .getJSONObject("database")
            .getJSONArray("entities")
        for (i in 0 until v5Entities.length()) {
            val entity = v5Entities.getJSONObject(i)
            val tableName = entity.getString("tableName")
            val createSql = entity.getString("createSql").replace("\${TABLE_NAME}", tableName)
            sqliteV5.execSQL(createSql)
            val indices = entity.optJSONArray("indices")
            if (indices != null) {
                for (j in 0 until indices.length()) {
                    val idxSql = indices.getJSONObject(j)
                        .getString("createSql")
                        .replace("\${TABLE_NAME}", tableName)
                    sqliteV5.execSQL(idxSql)
                }
            }
        }

        // Seed v5 data across Map, Notes, Habits, Records, and Task Logs
        val nowMs = isoToNoonEpochMillis("2026-11-28", utc)
        sqliteV5.execSQL("INSERT INTO `user_places` VALUES ('p_v5', 'Overlook', 39.9, 32.8, 'View', 'Road 5', 'placemark', 'v5', 1, NULL, $nowMs, $nowMs)")
        sqliteV5.execSQL("INSERT INTO `notes` VALUES ('n_v5', 'Field Note', 'Keep safe', 'TEXT', 'DEFAULT', 0, 0, NULL, $nowMs, $nowMs)")
        sqliteV5.execSQL("INSERT INTO `habits` VALUES ('h_v5_yn', 'Stretch', '🧘', '', 'HABIT', 'YES_NO', 'ACTIVE', 0, NULL, 0, 'DAILY', NULL, 0, '', NULL, NULL, '', NULL, '', NULL, NULL, NULL, NULL, $nowMs, $nowMs)")
        sqliteV5.execSQL("INSERT INTO `habits` VALUES ('h_v5_m', 'Water', '💧', '', 'HABIT', 'MEASURABLE', 'ACTIVE', 0, NULL, 1, 'DAILY', NULL, 0, '', 'AT_LEAST', 8.0, 'cups', NULL, '', NULL, NULL, NULL, NULL, $nowMs, $nowMs)")
        sqliteV5.execSQL("INSERT INTO `habits` VALUES ('t_v5', 'Read Book', '📘', '', 'TASK', 'YES_NO', 'ACTIVE', 0, NULL, 2, 'DAILY', NULL, 0, '', NULL, NULL, '', 10, 'chapters', '2026-12-10', NULL, NULL, NULL, $nowMs, $nowMs)")
        sqliteV5.execSQL("INSERT INTO `habit_config_revisions` VALUES ('rev_v5_1', 'h_v5_yn', NULL, '2026-11-28', $nowMs, 'ACTIVE', 'DAILY', NULL, 0, '', NULL, NULL, '')")
        sqliteV5.execSQL("INSERT INTO `habit_config_revisions` VALUES ('rev_v5_2', 'h_v5_m', NULL, '2026-11-28', $nowMs, 'ACTIVE', 'DAILY', NULL, 0, '', 'AT_LEAST', 8.0, 'cups')")
        val ynKey = com.example.data.db.HabitRecordEntity.buildRecordKey("h_v5_yn", null, "2026-11-28")
        val mKey = com.example.data.db.HabitRecordEntity.buildRecordKey("h_v5_m", null, "2026-11-28")
        sqliteV5.execSQL("INSERT INTO `habit_records` VALUES ('rec_v5_yn', '$ynKey', 'h_v5_yn', NULL, '2026-11-28', 'YES_NO', 1, NULL, NULL, NULL, '', $nowMs, $nowMs)")
        sqliteV5.execSQL("INSERT INTO `habit_records` VALUES ('rec_v5_m', '$mKey', 'h_v5_m', NULL, '2026-11-28', 'MEASURABLE', NULL, 4.5, 'AT_LEAST', 8.0, 'cups', $nowMs, $nowMs)")
        sqliteV5.execSQL("INSERT INTO `task_progress_logs` VALUES ('tlog_v5_1', 't_v5', '2026-11-27', 3, 3, 'Ch 1-3', $nowMs)")
        sqliteV5.close()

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

        // Map & Notes data survived
        assertEquals("Overlook", migrated.userPlaceDao().getPlaceById("p_v5")?.name)
        assertEquals("Field Note", migrated.notesDao().getNoteWithItemsById("n_v5")?.note?.title)

        // Existing v5 habit records survived with default empty note
        val ynRecord = migrated.habitsDao().getRecordsForHabit("h_v5_yn").single()
        assertEquals(true, ynRecord.isCompleted)
        assertEquals("", ynRecord.note)

        val mRecord = migrated.habitsDao().getRecordsForHabit("h_v5_m").single()
        assertEquals(4.5, mRecord.numericValue!!, 0.0001)
        assertEquals("", mRecord.note)

        val taskLogs = migrated.habitsDao().getTaskProgressLogsForHabit("t_v5")
        assertEquals(1, taskLogs.size)
        assertEquals(3, taskLogs.first().deltaUnits)

        // Post-migration daily note write works and preserves existing completion state
        val repo = HabitsRepository(migrated.habitsDao(), clock = { nowMs }, timeZoneProvider = { utc })
        repo.saveHabitDailyNote("h_v5_yn", "2026-11-28", "Felt great after running").getOrThrow()
        val updatedYn = migrated.habitsDao().getRecordsForHabit("h_v5_yn").single()
        assertEquals(true, updatedYn.isCompleted)
        assertEquals("Felt great after running", updatedYn.note)
    }

    @Test
    fun functional_11_measurableAtomicIncrementHandlesNullDecimalsConcurrencyAndGuards() = runBlocking {
        val db = openInMemoryDb()
        val nowMs = isoToNoonEpochMillis("2026-11-28", utc)
        val repo = HabitsRepository(db.habitsDao(), clock = { nowMs }, timeZoneProvider = { utc })

        val habit = repo.createHabit(
            HabitDraft(
                name = "Hydrate",
                kind = HabitKind.MEASURABLE,
                schedule = HabitScheduleConfig(HabitScheduleType.DAILY),
                measurable = HabitMeasurableConfig(HabitTargetComparison.AT_LEAST, 8.0, "cups")
            )
        ).getOrThrow()

        // 1. Null -> 1.0
        val firstValue = repo.incrementMeasurableValue(habit.id, "2026-11-28").getOrThrow()
        assertEquals(1.0, firstValue, 0.0001)
        val firstRecord = db.habitsDao().getRecordsForHabit(habit.id).single { it.dateIso == "2026-11-28" }
        assertEquals(1.0, firstRecord.numericValue!!, 0.0001)
        assertEquals(8.0, firstRecord.snapshotTargetValue!!, 0.0001)
        assertEquals("cups", firstRecord.snapshotTargetUnit)

        // 2. Decimal 4.5 -> 5.5 (never overwrites with 1)
        repo.recordMeasurableValue(habit.id, "2026-11-27", 4.5).getOrThrow()
        val decimalInc = repo.incrementMeasurableValue(habit.id, "2026-11-27").getOrThrow()
        assertEquals(5.5, decimalInc, 0.0001)

        // 3. 10 concurrent +1 increments on 2026-11-27 -> exact 15.5, zero lost taps, 1 row in DB
        coroutineScope {
            (1..10).map {
                async { repo.incrementMeasurableValue(habit.id, "2026-11-27") }
            }.awaitAll()
        }
        val records = db.habitsDao().getRecordsForHabit(habit.id).filter { it.dateIso == "2026-11-27" }
        assertEquals(1, records.size)
        assertEquals(15.5, records.single().numericValue!!, 0.0001)

        // 4. Reject future date and paused/archived items
        assertTrue(repo.incrementMeasurableValue(habit.id, "2026-11-29").isFailure)
        repo.setItemStatus(habit.id, HabitStatus.PAUSED).getOrThrow()
        assertTrue(repo.incrementMeasurableValue(habit.id, "2026-11-28").isFailure)
        repo.setItemStatus(habit.id, HabitStatus.ARCHIVED).getOrThrow()
        assertTrue(repo.incrementMeasurableValue(habit.id, "2026-11-28").isFailure)
    }

    @Test
    fun functional_12_dailyNotesNeverAffectCompletionStreaksOrAnalyticsAndRespectPrivacy() = runBlocking {
        val db = openInMemoryDb()
        var nowMs = isoToNoonEpochMillis("2026-11-25", utc)
        val repo = HabitsRepository(db.habitsDao(), clock = { nowMs }, timeZoneProvider = { utc })

        val daily = repo.createHabit(
            HabitDraft(name = "Meditate", kind = HabitKind.YES_NO, schedule = HabitScheduleConfig(HabitScheduleType.DAILY))
        ).getOrThrow()
        val weekly = repo.createHabit(
            HabitDraft(
                name = "Run 3x",
                kind = HabitKind.YES_NO,
                schedule = HabitScheduleConfig(HabitScheduleType.WEEKLY_TARGET, weeklyTargetCount = 3)
            )
        ).getOrThrow()

        nowMs = isoToNoonEpochMillis("2026-11-28", utc)
        DiagnosticRepository.clear(logNotice = false)
        val canaryDailyNote = "CANARY_DAILY_NOTE_SECRET_4491"

        // Save daily note on incomplete today & past days -> MUST NOT mark completed or affect streaks/rates
        repo.saveHabitDailyNote(daily.id, "2026-11-28", canaryDailyNote).getOrThrow()
        repo.saveHabitDailyNote(daily.id, "2026-11-27", "Rest day note").getOrThrow()
        repo.saveHabitDailyNote(weekly.id, "2026-11-27", "Weekly note only").getOrThrow()

        val dailyLoaded = repo.getItemById(daily.id)!!
        val todayEval = HabitsAnalyticsEngine.evaluateHabitDay(dailyLoaded, "2026-11-28", "2026-11-28", utc)
        assertEquals(HabitDayOutcome.PENDING_TODAY, todayEval.outcome)
        assertFalse(todayEval.isMet)
        assertEquals(canaryDailyNote, todayEval.dailyNote)

        val pastEval = HabitsAnalyticsEngine.evaluateHabitDay(dailyLoaded, "2026-11-27", "2026-11-28", utc)
        assertEquals(HabitDayOutcome.MISSED, pastEval.outcome)
        assertFalse(pastEval.isMet)
        assertEquals("Rest day note", pastEval.dailyNote)

        val dailyStats = HabitsAnalyticsEngine.computeHabitAnalytics(dailyLoaded, "2026-11-28", StatsPeriod.ALL_TIME, utc)
        assertEquals(0, dailyStats.streak.currentStreak)
        assertEquals(0, dailyStats.completionRate.completedCount)

        // Weekly habit with note-only past day remains WEEKLY_OPEN with 0 weekly completions
        val weeklyLoaded = repo.getItemById(weekly.id)!!
        val weeklyEval = HabitsAnalyticsEngine.evaluateHabitDay(weeklyLoaded, "2026-11-27", "2026-11-28", utc)
        assertEquals(HabitDayOutcome.WEEKLY_OPEN, weeklyEval.outcome)
        val weeklyStats = HabitsAnalyticsEngine.computeHabitAnalytics(weeklyLoaded, "2026-11-28", StatsPeriod.ALL_TIME, utc)
        assertEquals(0, weeklyStats.currentWeekCompletedDays)

        // Toggling completion preserves existing note; clearing completion preserves existing note
        repo.toggleYesNoCheckIn(daily.id, "2026-11-28").getOrThrow()
        var todayRec = db.habitsDao().getRecordsForHabit(daily.id).first { it.dateIso == "2026-11-28" }
        assertEquals(true, todayRec.isCompleted)
        assertEquals(canaryDailyNote, todayRec.note)

        // Editing note while completed preserves completion; clearing note preserves completion
        repo.saveHabitDailyNote(daily.id, "2026-11-28", "Updated reflection").getOrThrow()
        todayRec = db.habitsDao().getRecordsForHabit(daily.id).first { it.dateIso == "2026-11-28" }
        assertEquals(true, todayRec.isCompleted)
        assertEquals("Updated reflection", todayRec.note)

        repo.saveHabitDailyNote(daily.id, "2026-11-28", "").getOrThrow()
        todayRec = db.habitsDao().getRecordsForHabit(daily.id).first { it.dateIso == "2026-11-28" }
        assertEquals(true, todayRec.isCompleted)
        assertEquals("", todayRec.note)

        // Clearing note on note-only past day removes orphan row cleanly
        repo.saveHabitDailyNote(daily.id, "2026-11-27", "").getOrThrow()
        assertFalse(db.habitsDao().getRecordsForHabit(daily.id).any { it.dateIso == "2026-11-27" })

        // Daily note content never leaks to DiagnosticRepository
        val exportReport = DiagnosticRepository.getExportReport()
        assertFalse("Diagnostic logs leaked daily note!", exportReport.contains(canaryDailyNote))
        assertFalse("Diagnostic logs leaked updated reflection!", exportReport.contains("Updated reflection"))
    }

    @Test
    fun functional_13_taskDateScopedIncrementsAndBulkArchiveDeleteWithPartialFailureReporting() = runBlocking {
        val db = openInMemoryDb()
        val nowMs = isoToNoonEpochMillis("2026-11-28", utc)
        val repo = HabitsRepository(db.habitsDao(), clock = { nowMs }, timeZoneProvider = { utc })

        val h1 = repo.createHabit(HabitDraft(name = "Walk", kind = HabitKind.YES_NO, schedule = HabitScheduleConfig(HabitScheduleType.DAILY))).getOrThrow()
        val task = repo.createTask(TaskDraft(name = "Read Chapters", totalQuota = 10, unit = "chapters")).getOrThrow()
        repo.toggleYesNoCheckIn(h1.id, "2026-11-28").getOrThrow()

        // Task date-scoped progress logs project accurately into the 4 date columns
        repo.logTaskProgressIncrement(task.id, 1, dateIso = "2026-11-28").getOrThrow()
        repo.logTaskProgressIncrement(task.id, 2, dateIso = "2026-11-26").getOrThrow()
        repo.logTaskProgressIncrement(task.id, 1, dateIso = "2026-11-26").getOrThrow()
        // Future date rejected
        assertTrue(repo.logTaskProgressIncrement(task.id, 1, dateIso = "2026-11-29").isFailure)

        val cols = buildRecentHabitDateColumns(nowMs, timeZone = utc)
        val taskGridRow = HabitsAnalyticsEngine.toGridItem(repo.getItemById(task.id)!!, cols, "2026-11-28", utc) as HabitGridItem.TaskRow
        assertEquals(4, taskGridRow.completedUnits)
        assertEquals(listOf(1, 0, 3, 0), taskGridRow.dailyUnits)

        // Bulk Archive with partial failure (1 valid + 1 nonexistent) reports exact counts and preserves history
        val archiveResult = repo.archiveItems(listOf(h1.id, "nonexistent_id"))
        assertEquals(listOf(h1.id), archiveResult.succeededIds)
        assertEquals(1, archiveResult.failedItems.size)
        assertTrue(archiveResult.failedItems.containsKey("nonexistent_id"))
        assertEquals(1, repo.observeArchivedItems().first().size)
        assertEquals(1, db.habitsDao().getRecordsForHabit(h1.id).size)

        // Bulk Soft-Delete with partial failure (1 valid task + 1 nonexistent) hides task while preserving logs
        val deleteResult = repo.softDeleteItems(listOf(task.id, "missing_task_id"))
        assertEquals(listOf(task.id), deleteResult.succeededIds)
        assertEquals(1, deleteResult.failedItems.size)
        assertEquals(0, repo.observeActiveItems().first().size)
        assertEquals(3, db.habitsDao().getTaskProgressLogsForHabit(task.id).size)
    }
}
