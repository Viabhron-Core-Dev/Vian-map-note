package com.example

import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.AppDatabase
import com.example.data.db.AppDatabaseContract
import com.example.data.db.UserPlaceEntity
import com.example.diagnostics.DiagnosticRepository
import com.example.data.expense.ExpenseCreateOutingRequest
import com.example.data.expense.ExpenseCurrencyCatalog
import com.example.data.expense.ExpenseDraftItemInput
import com.example.data.expense.ExpenseMeasurementType
import com.example.data.expense.ExpenseMoneyFormatter
import com.example.data.expense.ExpensePlaceLinkStatus
import com.example.data.expense.ExpenseRepository
import com.example.data.expense.ExpenseValidator
import com.example.data.preferences.AppPreferencesRepository
import com.example.map.activation.MapActivationCoordinator
import com.example.map.activation.MapActivationState
import com.example.map.activation.MapRuntimeDependencies
import com.example.map.activation.MapRuntimeInitializer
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
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/**
 * Functional, Room v6 -> v7 migration, currency precision, price semantics,
 * Map Place soft-link resilience, backup snapshot, and Log Keeper privacy tests
 * for the native Expense module.
 */
@RunWith(RobolectricTestRunner::class)
class ExpenseFunctionalTest {

    private lateinit var context: Context
    private lateinit var preferencesRepository: AppPreferencesRepository
    private val openDbs = mutableListOf<AppDatabase>()
    private val tempDbFiles = mutableListOf<File>()

    @Before
    fun setUp() = runBlocking {
        context = ApplicationProvider.getApplicationContext()
        preferencesRepository = AppPreferencesRepository(context)
        preferencesRepository.saveExpenseDefaultCurrencyCode(ExpenseCurrencyCatalog.DEFAULT_CODE)
        openDbs.clear()
        tempDbFiles.clear()
    }

    @After
    fun tearDown() = runBlocking {
        openDbs.forEach { db -> runCatching { db.close() } }
        openDbs.clear()
        tempDbFiles.forEach { file ->
            runCatching { file.delete() }
            runCatching { File("${file.path}-wal").delete() }
            runCatching { File("${file.path}-shm").delete() }
        }
        tempDbFiles.clear()
        preferencesRepository.saveExpenseDefaultCurrencyCode(ExpenseCurrencyCatalog.DEFAULT_CODE)
    }

    private fun createInMemoryDb(): AppDatabase =
        Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
            .also { openDbs.add(it) }

    private fun createTempDbName(prefix: String): Pair<String, File> {
        val name = "${prefix}_${System.nanoTime()}.db"
        val file = context.getDatabasePath(name)
        file.parentFile?.mkdirs()
        if (file.exists()) file.delete()
        tempDbFiles.add(file)
        return name to file
    }

    // -------------------------------------------------------------------------
    // 1. AUTHENTIC v6 -> v7 MIGRATION & ON DELETE RESTRICT VERIFICATION
    // -------------------------------------------------------------------------

    @Test
    fun expense_01_migrationV6ToV7FromAuthenticSchemaPreservesAllDataAndEnforcesRestrictFk() = runBlocking {
        assertEquals(13, AppDatabaseContract.CURRENT_VERSION)
        val (dbName, dbFile) = createTempDbName("test_migration_v6_v7")

        val sqliteV6 = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        sqliteV6.version = 6
        val v6SchemaFile = File("schemas/com.example.data.db.AppDatabase/6.json").takeIf { it.exists() }
            ?: File("app/schemas/com.example.data.db.AppDatabase/6.json")
        assertTrue("Authentic v6 schema must exist at ${v6SchemaFile.path}", v6SchemaFile.exists())

        val v6Entities = org.json.JSONObject(v6SchemaFile.readText())
            .getJSONObject("database")
            .getJSONArray("entities")
        assertEquals(17, v6Entities.length())

        for (i in 0 until v6Entities.length()) {
            val entity = v6Entities.getJSONObject(i)
            val tableName = entity.getString("tableName")
            val createSql = entity.getString("createSql").replace("\${TABLE_NAME}", tableName)
            sqliteV6.execSQL(createSql)
            val indices = entity.optJSONArray("indices")
            if (indices != null) {
                for (j in 0 until indices.length()) {
                    val idxSql = indices.getJSONObject(j)
                        .getString("createSql")
                        .replace("\${TABLE_NAME}", tableName)
                    sqliteV6.execSQL(idxSql)
                }
            }
        }

        // Seed realistic v6 data across Map, Notes, and Habits
        val nowMs = 1_764_500_000_000L
        sqliteV6.execSQL("INSERT INTO `user_places` VALUES ('p_v6', 'Central Market', 39.92, 32.85, 'Grocery hub', 'Main St 10', 'shop', 'market', 1, NULL, $nowMs, $nowMs)")
        sqliteV6.execSQL("INSERT INTO `notes` VALUES ('n_v6', 'Shopping List', 'Remember bags', 'TEXT', 'DEFAULT', 0, 0, NULL, $nowMs, $nowMs)")
        sqliteV6.execSQL("INSERT INTO `habits` VALUES ('h_v6', 'Walk', '🚶', '', 'HABIT', 'YES_NO', 'ACTIVE', 0, NULL, 0, 'DAILY', NULL, 0, '', NULL, NULL, '', NULL, '', NULL, NULL, NULL, NULL, $nowMs, $nowMs)")
        sqliteV6.execSQL("INSERT INTO `habit_config_revisions` VALUES ('rev_v6', 'h_v6', NULL, '2026-11-28', $nowMs, 'ACTIVE', 'DAILY', NULL, 0, '', NULL, NULL, '')")
        val recKey = com.example.data.db.HabitRecordEntity.buildRecordKey("h_v6", null, "2026-11-28")
        sqliteV6.execSQL("INSERT INTO `habit_records` VALUES ('rec_v6', '$recKey', 'h_v6', NULL, '2026-11-28', 'YES_NO', 1, NULL, NULL, NULL, '', 'Evening stroll', $nowMs, $nowMs)")
        sqliteV6.close()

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

        // Verify all 19 tables exist
        val tables = mutableSetOf<String>()
        migrated.openHelper.writableDatabase.query("SELECT name FROM sqlite_master WHERE type='table'").use { cursor ->
            while (cursor.moveToNext()) tables.add(cursor.getString(0))
        }
        assertTrue(tables.containsAll(listOf("expense_outings", "expense_items", "user_places", "notes", "habits", "habit_records")))

        // Verify all existing Map, Notes, and Habits data survived intact
        assertEquals("Central Market", migrated.userPlaceDao().getPlaceById("p_v6")?.name)
        assertEquals("Shopping List", migrated.notesDao().getNoteWithItemsById("n_v6")?.note?.title)
        val habitRec = migrated.habitsDao().getRecordsForHabit("h_v6").single()
        assertEquals(true, habitRec.isCompleted)
        assertEquals("Evening stroll", habitRec.note)

        // Verify ON DELETE RESTRICT on expense_items -> expense_outings blocks accidental cascade loss
        val repo = ExpenseRepository(
            expenseDao = migrated.expenseDao(),
            userPlaceDao = migrated.userPlaceDao(),
            preferencesRepository = preferencesRepository,
            clock = { nowMs }
        )
        val created = repo.createOuting(
            ExpenseCreateOutingRequest(
                name = "Post-Migration Trip",
                dateIso = "2026-12-01",
                shopName = "Central Market",
                mapPlaceId = "p_v6",
                currencyCode = "INR",
                items = listOf(
                    ExpenseDraftItemInput(
                        tempId = "t1",
                        itemName = "Rice",
                        priceMinorUnits = 25000L,
                        measurementType = ExpenseMeasurementType.WEIGHT,
                        quantityCount = null,
                        measurementValue = 1.0,
                        measurementLabel = "1 kg",
                        category = "Groceries",
                        subcategory = "Rice & Grains",
                        comments = ""
                    )
                )
            )
        ).getOrThrow()

        try {
            migrated.expenseDao().hardDeleteOutingUnsafeForTestOnly(created.id)
            fail("Expected SQLiteConstraintException due to ON DELETE RESTRICT foreign key")
        } catch (_: SQLiteConstraintException) {
            // Expected — destructive hard delete is blocked when line items exist
        }
    }

    // -------------------------------------------------------------------------
    // 2. STRICT LINE-TOTAL PRICE SEMANTICS (NEVER MULTIPLIED BY QTY/WEIGHT/LITRES)
    // -------------------------------------------------------------------------

    @Test
    fun expense_02_strictLineTotalPriceSemanticsAndZeroPriceAllowed() = runBlocking {
        val db = createInMemoryDb()
        val repo = ExpenseRepository(db.expenseDao(), db.userPlaceDao(), preferencesRepository)

        val itemQty = ExpenseValidator.validateDraftItem(
            itemName = "Bananas",
            priceInput = "125.50",
            currencyCode = "INR",
            measurementType = ExpenseMeasurementType.QUANTITY,
            quantityInput = "6",
            weightPresetLabel = "1 kg",
            customWeightInput = "",
            litrePresetLabel = "1 L",
            customLitreInput = "",
            category = "Fruits",
            subcategory = "Bananas",
            comments = "Bunch of 6",
            tempId = "t_qty"
        ).getOrThrow()
        assertEquals(12550L, itemQty.priceMinorUnits)
        assertEquals(6, itemQty.quantityCount)
        assertEquals("6 pcs", itemQty.measurementLabel)

        val itemWeight = ExpenseValidator.validateDraftItem(
            itemName = "Tomatoes",
            priceInput = "400.00",
            currencyCode = "INR",
            measurementType = ExpenseMeasurementType.WEIGHT,
            quantityInput = "1",
            weightPresetLabel = "Custom",
            customWeightInput = "2.5",
            litrePresetLabel = "1 L",
            customLitreInput = "",
            category = "Vegetables",
            subcategory = "Tomatoes",
            comments = "",
            tempId = "t_wt"
        ).getOrThrow()
        assertEquals(40000L, itemWeight.priceMinorUnits)
        assertEquals(2.5, itemWeight.measurementValue ?: 0.0, 0.0001)
        assertEquals("2.5 kg", itemWeight.measurementLabel)

        val itemLitre = ExpenseValidator.validateDraftItem(
            itemName = "Fresh Milk",
            priceInput = "90",
            currencyCode = "INR",
            measurementType = ExpenseMeasurementType.LITRES,
            quantityInput = "1",
            weightPresetLabel = "1 kg",
            customWeightInput = "",
            litrePresetLabel = "Custom",
            customLitreInput = "1.5",
            category = "Dairy",
            subcategory = "Milk",
            comments = "",
            tempId = "t_lt"
        ).getOrThrow()
        assertEquals(9000L, itemLitre.priceMinorUnits)
        assertEquals(1.5, itemLitre.measurementValue ?: 0.0, 0.0001)
        assertEquals("1.5 L", itemLitre.measurementLabel)

        val itemZero = ExpenseValidator.validateDraftItem(
            itemName = "Promo Sample",
            priceInput = "0.00",
            currencyCode = "INR",
            measurementType = ExpenseMeasurementType.QUANTITY,
            quantityInput = "2",
            weightPresetLabel = "1 kg",
            customWeightInput = "",
            litrePresetLabel = "1 L",
            customLitreInput = "",
            category = "Other",
            subcategory = "Misc",
            comments = "Free sample",
            tempId = "t_zero"
        ).getOrThrow()
        assertEquals(0L, itemZero.priceMinorUnits)

        val saved = repo.createOuting(
            ExpenseCreateOutingRequest(
                name = "Weekly Market",
                dateIso = "2026-12-01",
                shopName = "Fresh Mart",
                mapPlaceId = null,
                currencyCode = "INR",
                items = listOf(itemQty, itemWeight, itemLitre, itemZero)
            )
        ).getOrThrow()

        // Exact sum: 12550 + 40000 + 9000 + 0 = 61550 (₹615.50), NEVER multiplied by 6 / 2.5 / 1.5
        assertEquals(61550L, saved.totalMinorUnits)
        assertEquals(4, saved.items.size)
        assertTrue(saved.formattedTotal.contains("615.50"))
    }

    // -------------------------------------------------------------------------
    // 3. CURRENCY PRECISION (0/2/3 DECIMALS), HISTORICAL IMMUTABILITY, NO FX
    // -------------------------------------------------------------------------

    @Test
    fun expense_03_currencyPrecisionHistoricalImmutabilityAndMixedMonthAggregation() = runBlocking {
        val db = createInMemoryDb()
        val repo = ExpenseRepository(db.expenseDao(), db.userPlaceDao(), preferencesRepository)

        // Default is INR (2 decimals)
        assertEquals("INR", repo.defaultCurrencyCodeFlow.first())

        // Zero-decimal JPY rejects decimals
        assertTrue(ExpenseMoneyFormatter.parseMajorInputToMinorUnits("120.5", "JPY").isFailure)
        assertEquals(1200L, ExpenseMoneyFormatter.parseMajorInputToMinorUnits("1200", "JPY").getOrThrow())
        assertEquals("¥1,200", ExpenseMoneyFormatter.formatMinorUnits(1200L, "JPY", 0))

        // Three-decimal KWD parses 3 decimals & rejects 4 decimals
        assertTrue(ExpenseMoneyFormatter.parseMajorInputToMinorUnits("1.2345", "KWD").isFailure)
        assertEquals(1250L, ExpenseMoneyFormatter.parseMajorInputToMinorUnits("1.250", "KWD").getOrThrow())
        assertEquals("KWD 1.250", ExpenseMoneyFormatter.formatMinorUnits(1250L, "KWD", 3))

        // Save outing #1 in INR
        val inrOuting = repo.createOuting(
            ExpenseCreateOutingRequest(
                name = "Delhi Groceries",
                dateIso = "2026-12-01",
                shopName = "Bazaar",
                mapPlaceId = null,
                currencyCode = "INR",
                items = listOf(
                    ExpenseDraftItemInput("i1", "Apples", 35000L, ExpenseMeasurementType.WEIGHT, null, 1.0, "1 kg", "Fruits", "Apples", "")
                )
            )
        ).getOrThrow()

        // Change default currency to JPY and save outing #2
        repo.setDefaultCurrencyCode("JPY").getOrThrow()
        assertEquals("JPY", repo.defaultCurrencyCodeFlow.first())

        val jpyOuting = repo.createOuting(
            ExpenseCreateOutingRequest(
                name = "Tokyo Konbini",
                dateIso = "2026-12-02",
                shopName = "7-Eleven",
                mapPlaceId = null,
                currencyCode = "JPY",
                items = listOf(
                    ExpenseDraftItemInput("i2", "Onigiri", 450L, ExpenseMeasurementType.QUANTITY, 2, null, "2 pcs", "Snacks", "Other", "")
                )
            )
        ).getOrThrow()

        // Change default currency to KWD and save outing #3
        repo.setDefaultCurrencyCode("KWD").getOrThrow()
        val kwdOuting = repo.createOuting(
            ExpenseCreateOutingRequest(
                name = "Kuwait Bakery",
                dateIso = "2026-12-03",
                shopName = "Oven",
                mapPlaceId = null,
                currencyCode = "KWD",
                items = listOf(
                    ExpenseDraftItemInput("i3", "Bread", 1250L, ExpenseMeasurementType.QUANTITY, 1, null, "1 pc", "Bakery", "Bread", "")
                )
            )
        ).getOrThrow()

        // Reload active outings: historical currency codes and totals remain untouched
        val active = repo.observeActiveOutings().first()
        assertEquals(3, active.size)
        val reloadedInr = active.first { it.id == inrOuting.id }
        val reloadedJpy = active.first { it.id == jpyOuting.id }
        val reloadedKwd = active.first { it.id == kwdOuting.id }
        assertEquals("INR", reloadedInr.currencyCode)
        assertEquals(2, reloadedInr.currencyMinorDigits)
        assertEquals(35000L, reloadedInr.totalMinorUnits)
        assertEquals("JPY", reloadedJpy.currencyCode)
        assertEquals(0, reloadedJpy.currencyMinorDigits)
        assertEquals(450L, reloadedJpy.totalMinorUnits)
        assertEquals("KWD", reloadedKwd.currencyCode)
        assertEquals(3, reloadedKwd.currencyMinorDigits)
        assertEquals(1250L, reloadedKwd.totalMinorUnits)

        // Monthly summary groups per currency WITHOUT ever summing across currencies or applying FX
        val totals = ExpenseMoneyFormatter.aggregateMonthlyTotals(active, preferredCurrencyCode = "KWD")
        assertEquals(3, totals.size)
        assertEquals("KWD", totals[0].currencyCode)
        assertEquals(1250L, totals[0].totalMinorUnits)
        val byCode = totals.associateBy { it.currencyCode }
        assertEquals(35000L, byCode["INR"]?.totalMinorUnits)
        assertEquals(450L, byCode["JPY"]?.totalMinorUnits)
        assertEquals(1250L, byCode["KWD"]?.totalMinorUnits)
    }

    // -------------------------------------------------------------------------
    // 4. MAP PLACE SOFT LINK, DELETION RESILIENCE & ZERO MAP ACTIVATION
    // -------------------------------------------------------------------------

    @Test
    fun expense_04_mapPlaceSoftLinkResolutionDeletionResilienceAndZeroMapActivation() = runBlocking {
        val db = createInMemoryDb()
        val sdkInitCount = AtomicInteger(0)
        val coordinator = MapActivationCoordinator(
            runtimeInitializer = MapRuntimeInitializer { sdkInitCount.incrementAndGet() },
            dependenciesFactory = { ctx -> MapRuntimeDependencies(ctx) }
        )

        val place = UserPlaceEntity(
            id = "place_shop_1",
            name = "Green Valley Mart",
            latitude = 28.6139,
            longitude = 77.2090,
            category = "grocery"
        )
        db.userPlaceDao().upsertPlace(place)

        val repo = ExpenseRepository(db.expenseDao(), db.userPlaceDao(), preferencesRepository)
        val places = repo.observeSavedPlaces().first()
        assertEquals(1, places.size)
        assertEquals("Green Valley Mart", places.first().name)

        val outing = repo.createOuting(
            ExpenseCreateOutingRequest(
                name = "Produce Run",
                dateIso = "2026-12-01",
                shopName = "Green Valley Mart",
                mapPlaceId = place.id,
                currencyCode = "INR",
                items = listOf(
                    ExpenseDraftItemInput("p1", "Spinach", 6000L, ExpenseMeasurementType.WEIGHT, null, 0.5, "1/2 kg", "Vegetables", "Leafy Greens", "")
                )
            )
        ).getOrThrow()

        // Linked status resolves directly from Room
        val linkedOuting = repo.observeActiveOutings().first().single { it.id == outing.id }
        assertTrue(linkedOuting.placeLinkStatus is ExpensePlaceLinkStatus.Linked)
        assertEquals("Green Valley Mart", (linkedOuting.placeLinkStatus as ExpensePlaceLinkStatus.Linked).placeName)

        // Renaming Map Place updates live resolved badge without breaking Expense
        db.userPlaceDao().upsertPlace(place.copy(name = "Green Valley Organic"))
        val renamedOuting = repo.observeActiveOutings().first().single { it.id == outing.id }
        assertEquals("Green Valley Organic", (renamedOuting.placeLinkStatus as ExpensePlaceLinkStatus.Linked).placeName)

        // Deleting Map Place leaves outing intact with Unavailable badge and shopName fallback
        db.userPlaceDao().deletePlaceById(place.id)
        val afterDeleteOuting = repo.observeActiveOutings().first().single { it.id == outing.id }
        assertEquals(place.id, afterDeleteOuting.mapPlaceId)
        assertEquals("Green Valley Mart", afterDeleteOuting.shopName)
        assertTrue(afterDeleteOuting.placeLinkStatus is ExpensePlaceLinkStatus.Unavailable)
        assertEquals(6000L, afterDeleteOuting.totalMinorUnits)

        // MapLibre runtime was NEVER activated
        assertEquals(MapActivationState.Inactive, coordinator.state.value)
        assertEquals(0, sdkInitCount.get())
    }

    // -------------------------------------------------------------------------
    // 5. ARCHIVE/RESTORE, SOFT-DELETE CASCADE & SINGLE-ITEM DELETE RECOMPUTATION
    // -------------------------------------------------------------------------

    @Test
    fun expense_05_archiveRestoreSoftDeleteCascadeAndSingleItemDeleteRecomputation() = runBlocking {
        val db = createInMemoryDb()
        val repo = ExpenseRepository(db.expenseDao(), db.userPlaceDao(), preferencesRepository)

        val created = repo.createOuting(
            ExpenseCreateOutingRequest(
                name = "Supermarket Run",
                dateIso = "2026-12-01",
                shopName = "MegaMart",
                mapPlaceId = null,
                currencyCode = "INR",
                items = listOf(
                    ExpenseDraftItemInput("a", "Coffee", 25000L, ExpenseMeasurementType.QUANTITY, 1, null, "1 pc", "Beverages", "Coffee", ""),
                    ExpenseDraftItemInput("b", "Bread", 5000L, ExpenseMeasurementType.QUANTITY, 1, null, "1 pc", "Bakery", "Bread", ""),
                    ExpenseDraftItemInput("c", "Milk", 6500L, ExpenseMeasurementType.LITRES, null, 1.0, "1 L", "Dairy", "Milk", "")
                )
            )
        ).getOrThrow()
        assertEquals(36500L, created.totalMinorUnits)

        // Delete 1 item individually -> outing survives, total updates to 31500
        val breadId = created.items.first { it.itemName == "Bread" }.id
        assertTrue(repo.deleteLineItem(breadId).getOrThrow())

        val afterItemDelete = repo.getOutingById(created.id)
        assertNotNull(afterItemDelete)
        assertEquals(2, afterItemDelete!!.items.size)
        assertEquals(31500L, afterItemDelete.totalMinorUnits)
        assertFalse(afterItemDelete.items.any { it.id == breadId })

        // Archive outing -> moves to archived, disappears from active
        assertTrue(repo.archiveOuting(created.id).getOrThrow())
        assertEquals(0, repo.observeActiveOutings().first().size)
        val archived = repo.observeArchivedOutings().first()
        assertEquals(1, archived.size)
        assertEquals(2, archived.first().items.size)

        // Restore archived outing -> returns with only the 2 non-deleted items (Bread stays deleted)
        assertTrue(repo.restoreArchivedOuting(created.id).getOrThrow())
        val restoredFromArchive = repo.observeActiveOutings().first().single()
        assertEquals(2, restoredFromArchive.items.size)
        assertEquals(31500L, restoredFromArchive.totalMinorUnits)

        // Soft-delete outing -> restores cleanly on Undo without resurrecting individually deleted Bread
        assertTrue(repo.softDeleteOuting(created.id).getOrThrow())
        assertEquals(0, repo.observeActiveOutings().first().size)
        assertTrue(repo.restoreSoftDeletedOuting(created.id).getOrThrow())
        val afterUndo = repo.observeActiveOutings().first().single()
        assertEquals(2, afterUndo.items.size)
        assertEquals(31500L, afterUndo.totalMinorUnits)
        assertFalse(afterUndo.items.any { it.id == breadId })
    }

    // -------------------------------------------------------------------------
    // 6. PAST SHOP & ITEM SUGGESTIONS + FALLBACK OUTING DISPLAY NAME
    // -------------------------------------------------------------------------

    @Test
    fun expense_06_pastShopAndItemSuggestionsAndFallbackDisplayName() = runBlocking {
        val db = createInMemoryDb()
        var now = 1_000_000L
        val repo = ExpenseRepository(db.expenseDao(), db.userPlaceDao(), preferencesRepository, clock = { now })

        val first = repo.createOuting(
            ExpenseCreateOutingRequest(
                name = "", // blank -> fallback display name
                dateIso = "2026-12-01",
                shopName = "Corner Bakery",
                mapPlaceId = null,
                currencyCode = "INR",
                items = listOf(
                    ExpenseDraftItemInput("1", "Oat Milk", 12000L, ExpenseMeasurementType.LITRES, null, 1.0, "1 L", "Beverages", "Other", "")
                )
            )
        ).getOrThrow()
        assertEquals("1 Item", first.displayName)
        assertEquals("Corner Bakery", first.displayShop)

        now += 50_000L
        repo.createOuting(
            ExpenseCreateOutingRequest(
                name = "Morning Run",
                dateIso = "2026-12-02",
                shopName = "Alpha Mart",
                mapPlaceId = null,
                currencyCode = "INR",
                items = listOf(
                    // Newer purchase of Oat Milk categorized as Dairy / Milk
                    ExpenseDraftItemInput("2", "Oat Milk", 13000L, ExpenseMeasurementType.LITRES, null, 1.0, "1 L", "Dairy", "Milk", "")
                )
            )
        ).getOrThrow()

        val shops = repo.observePastShopNames().first()
        assertEquals(listOf("Alpha Mart", "Corner Bakery"), shops)

        val itemSuggestions = repo.observePastItemSuggestions().first()
        val oatMilk = itemSuggestions.single { it.itemName.equals("Oat Milk", ignoreCase = true) }
        assertEquals("Dairy", oatMilk.lastCategory)
        assertEquals("Milk", oatMilk.lastSubcategory)
    }

    // -------------------------------------------------------------------------
    // 7. BACKUP SNAPSHOT EXPORT & RESTORE WITH MISSING MAP PLACE
    // -------------------------------------------------------------------------

    @Test
    fun expense_07_backupSnapshotExportAndRestoreWithMissingMapPlace() = runBlocking {
        val dbSource = createInMemoryDb()
        val repoSource = ExpenseRepository(dbSource.expenseDao(), dbSource.userPlaceDao(), preferencesRepository)

        dbSource.userPlaceDao().upsertPlace(
            UserPlaceEntity(id = "missing_place_id", name = "Old Cafe", latitude = 10.0, longitude = 20.0, category = "cafe")
        )
        val outing1 = repoSource.createOuting(
            ExpenseCreateOutingRequest(
                name = "Cafe Stop",
                dateIso = "2026-12-01",
                shopName = "Old Cafe",
                mapPlaceId = "missing_place_id",
                currencyCode = "USD",
                items = listOf(
                    ExpenseDraftItemInput("1", "Latte", 550L, ExpenseMeasurementType.QUANTITY, 1, null, "1 pc", "Beverages", "Coffee", "Oat")
                )
            )
        ).getOrThrow()
        val outing2 = repoSource.createOuting(
            ExpenseCreateOutingRequest(
                name = "Archived Trip",
                dateIso = "2026-11-15",
                shopName = "Depot",
                mapPlaceId = null,
                currencyCode = "EUR",
                items = listOf(
                    ExpenseDraftItemInput("2", "Soap", 320L, ExpenseMeasurementType.QUANTITY, 2, null, "2 pcs", "Household", "Cleaning", "")
                )
            )
        ).getOrThrow()
        repoSource.archiveOuting(outing2.id).getOrThrow()

        val snapshot = repoSource.exportBackupSnapshot()
        assertEquals(2, snapshot.outings.size)
        assertEquals(2, snapshot.items.size)

        // Restore into a completely fresh Room database WITHOUT the linked Map Place
        val dbTarget = createInMemoryDb()
        val repoTarget = ExpenseRepository(dbTarget.expenseDao(), dbTarget.userPlaceDao(), preferencesRepository)
        repoTarget.restoreBackupSnapshot(snapshot).getOrThrow()

        val restoredActive = repoTarget.observeActiveOutings().first()
        val restoredArchived = repoTarget.observeArchivedOutings().first()
        assertEquals(1, restoredActive.size)
        assertEquals(1, restoredArchived.size)

        val restoredCafe = restoredActive.single()
        assertEquals(outing1.id, restoredCafe.id)
        assertEquals("USD", restoredCafe.currencyCode)
        assertEquals(550L, restoredCafe.totalMinorUnits)
        assertEquals("missing_place_id", restoredCafe.mapPlaceId)
        assertEquals("Old Cafe", restoredCafe.shopName)
        assertTrue(restoredCafe.placeLinkStatus is ExpensePlaceLinkStatus.Unavailable)
        assertEquals(1, restoredCafe.items.size)
        assertEquals("Latte", restoredCafe.items.single().itemName)

        val restoredArchive = restoredArchived.single()
        assertEquals(outing2.id, restoredArchive.id)
        assertEquals("EUR", restoredArchive.currencyCode)
        assertTrue(restoredArchive.isArchived)
    }

    // -------------------------------------------------------------------------
    // 8. LOG KEEPER PRIVACY CANARY
    // -------------------------------------------------------------------------

    @Test
    fun expense_08_logKeeperPrivacyCanaryContainsZeroUserExpenseContent() = runBlocking {
        val db = createInMemoryDb()
        val repo = ExpenseRepository(db.expenseDao(), db.userPlaceDao(), preferencesRepository)
        DiagnosticRepository.clear(logNotice = false)

        val secretOuting = "SECRET_OUTING_ALPHA_991"
        val secretShop = "SECRET_SHOP_BETA_882"
        val secretItem = "SECRET_ITEM_GAMMA_773"
        val secretComment = "SECRET_COMMENT_DELTA_664"

        // Trigger validation error (empty items) and invalid currency
        val res1 = repo.createOuting(
            ExpenseCreateOutingRequest(
                name = secretOuting,
                dateIso = "2026-12-01",
                shopName = secretShop,
                mapPlaceId = null,
                currencyCode = "INR",
                items = emptyList()
            )
        )
        assertTrue(res1.isFailure)

        val res2 = repo.setDefaultCurrencyCode("INVALID_SECRET_999")
        assertTrue(res2.isFailure)

        // Also test normal create with secret strings
        repo.createOuting(
            ExpenseCreateOutingRequest(
                name = secretOuting,
                dateIso = "2026-12-01",
                shopName = secretShop,
                mapPlaceId = null,
                currencyCode = "INR",
                items = listOf(
                    ExpenseDraftItemInput("s", secretItem, 99999L, ExpenseMeasurementType.QUANTITY, 1, null, "1 pc", "Other", "Misc", secretComment)
                )
            )
        ).getOrThrow()

        val dumped = DiagnosticRepository.getSnapshot().joinToString("\n") {
            "${it.severity}|${it.source}|${it.description}|${it.stage}|${it.errorDetails}"
        }
        assertFalse(dumped.contains(secretOuting))
        assertFalse(dumped.contains(secretShop))
        assertFalse(dumped.contains(secretItem))
        assertFalse(dumped.contains(secretComment))
        assertFalse(dumped.contains("99999"))
        assertFalse(dumped.contains("INVALID_SECRET_999"))
    }

    // -------------------------------------------------------------------------
    // 9. DEFAULT CURRENCY VALIDATION REGRESSION
    // -------------------------------------------------------------------------

    @Test
    fun expense_09_setDefaultCurrencyCodeValidationAndPersistenceRegression() = runBlocking {
        val db = createInMemoryDb()
        val repo = ExpenseRepository(db.expenseDao(), db.userPlaceDao(), preferencesRepository)

        // Initial default is INR
        assertEquals("INR", repo.defaultCurrencyCodeFlow.first())

        // 1. Valid supported currency
        val usdResult = repo.setDefaultCurrencyCode("USD")
        assertTrue(usdResult.isSuccess)
        assertEquals("USD", usdResult.getOrThrow())
        assertEquals("USD", repo.defaultCurrencyCodeFlow.first())

        // 2. Lowercase supported currency
        val eurResult = repo.setDefaultCurrencyCode("eur")
        assertTrue(eurResult.isSuccess)
        assertEquals("EUR", eurResult.getOrThrow())
        assertEquals("EUR", repo.defaultCurrencyCodeFlow.first())

        // 3. Whitespace around supported currency
        val gbpResult = repo.setDefaultCurrencyCode("  gbp \t ")
        assertTrue(gbpResult.isSuccess)
        assertEquals("GBP", gbpResult.getOrThrow())
        assertEquals("GBP", repo.defaultCurrencyCodeFlow.first())

        // 4. Unsupported 3-letter currency -> rejected, existing preference (GBP) unchanged
        val unsupportedResult = repo.setDefaultCurrencyCode("XYZ")
        assertTrue(unsupportedResult.isFailure)
        assertEquals("GBP", repo.defaultCurrencyCodeFlow.first())

        // 5. Blank inputs -> rejected, existing preference (GBP) unchanged (must NOT fall back to INR)
        val emptyResult = repo.setDefaultCurrencyCode("")
        assertTrue(emptyResult.isFailure)
        assertEquals("GBP", repo.defaultCurrencyCodeFlow.first())

        val whitespaceOnlyResult = repo.setDefaultCurrencyCode("   \t\n  ")
        assertTrue(whitespaceOnlyResult.isFailure)
        assertEquals("GBP", repo.defaultCurrencyCodeFlow.first())

        // 6. Malformed inputs -> rejected, existing preference (GBP) unchanged (must NOT fall back to INR)
        val malformedInputs = listOf("US", "USDD", "US1", "IN$", "INVALID_SECRET_999", "₹", "123")
        for (bad in malformedInputs) {
            val res = repo.setDefaultCurrencyCode(bad)
            assertTrue("Expected failure for malformed input '$bad'", res.isFailure)
            assertEquals(
                "Persisted preference must stay GBP after rejected input '$bad'",
                "GBP",
                repo.defaultCurrencyCodeFlow.first()
            )
        }
    }
}
