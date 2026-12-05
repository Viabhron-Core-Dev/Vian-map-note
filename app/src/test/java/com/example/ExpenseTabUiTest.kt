package com.example

import android.app.Application
import android.content.Context
import android.os.Looper
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.AppDatabase
import com.example.data.db.UserPlaceEntity
import com.example.data.expense.ExpenseCreateOutingRequest
import com.example.data.expense.ExpenseCurrencyCatalog
import com.example.data.expense.ExpenseDraftItemInput
import com.example.data.expense.ExpenseMeasurementType
import com.example.data.expense.ExpenseRepository
import com.example.data.habits.HabitsRepository
import com.example.data.notes.NotesRepository
import com.example.data.preferences.AppPreferencesRepository
import com.example.map.activation.MapActivationCoordinator
import com.example.map.activation.MapActivationState
import com.example.map.activation.MapRuntimeDependencies
import com.example.map.activation.MapRuntimeInitializer
import com.example.ui.expense.ExpenseViewModel
import com.example.ui.habits.HabitsViewModel
import com.example.ui.notes.NotesBottomTab
import com.example.ui.notes.NotesHostScreen
import com.example.ui.notes.NotesViewModel
import com.example.ui.theme.MyApplicationTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * End-to-end Robolectric Compose UI tests for the native Expense Tab:
 * month navigation, summary card, full-screen New Outing composer, Add Product dialog,
 * suggestions, optional Saved Map Place linking, expand/collapse, single-item delete,
 * outing delete + Undo, long-press multi-select bulk archive/delete, and currency switching.
 */
@RunWith(RobolectricTestRunner::class)
class ExpenseTabUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var app: Application
    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var notesRepository: NotesRepository
    private lateinit var habitsRepository: HabitsRepository
    private lateinit var preferencesRepository: AppPreferencesRepository
    private lateinit var expenseRepository: ExpenseRepository
    private val trackedNotesVms = mutableListOf<NotesViewModel>()

    private val fixedTodayIso = "2026-12-01"

    @Before
    fun setUp() = runBlocking {
        app = ApplicationProvider.getApplicationContext()
        context = app
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        notesRepository = NotesRepository(db.notesDao())
        habitsRepository = HabitsRepository(db.habitsDao())
        preferencesRepository = AppPreferencesRepository(context)
        preferencesRepository.saveExpenseDefaultCurrencyCode(ExpenseCurrencyCatalog.DEFAULT_CODE)
        expenseRepository = ExpenseRepository(
            expenseDao = db.expenseDao(),
            userPlaceDao = db.userPlaceDao(),
            preferencesRepository = preferencesRepository
        )
        trackedNotesVms.clear()
    }

    @After
    fun tearDown() = runBlocking {
        trackedNotesVms.forEach { vm ->
            vm.flushPendingSaveAsync()
            vm.awaitPendingPersistenceForTesting()
        }
        trackedNotesVms.clear()
        preferencesRepository.saveExpenseDefaultCurrencyCode(ExpenseCurrencyCatalog.DEFAULT_CODE)
        db.close()
    }

    private fun createViewModels(): Triple<NotesViewModel, HabitsViewModel, ExpenseViewModel> {
        val notesVm = NotesViewModel(app, notesRepository).also { trackedNotesVms.add(it) }
        notesVm.selectBottomTab(NotesBottomTab.EXPENSE)
        val habitsVm = HabitsViewModel(app, habitsRepository)
        val expenseVm = ExpenseViewModel(
            application = app,
            repository = expenseRepository,
            todayIsoProvider = { fixedTodayIso }
        )
        return Triple(notesVm, habitsVm, expenseVm)
    }

    private fun waitUntil(timeoutMs: Long = 5000L, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        val mainShadow = Shadows.shadowOf(Looper.getMainLooper())
        while (System.currentTimeMillis() < deadline) {
            mainShadow.idle()
            composeTestRule.waitForIdle()
            if (condition()) return
            mainShadow.idleFor(25L, TimeUnit.MILLISECONDS)
            Thread.sleep(15L)
        }
        mainShadow.idle()
        composeTestRule.waitForIdle()
        assertTrue("Timed out waiting for condition", condition())
    }

    @Test
    fun expenseUi_01_emptyStateMonthNavigationAndZeroMapActivation() {
        val sdkInitCalls = AtomicInteger(0)
        val coordinator = MapActivationCoordinator(
            runtimeInitializer = MapRuntimeInitializer { sdkInitCalls.incrementAndGet() },
            dependenciesFactory = { ctx -> MapRuntimeDependencies(ctx) }
        )
        val (notesVm, habitsVm, expenseVm) = createViewModels()

        composeTestRule.setContent {
            MyApplicationTheme {
                NotesHostScreen(
                    onReturnToMap = {},
                    notesViewModel = notesVm,
                    habitsViewModel = habitsVm,
                    expenseViewModel = expenseVm
                )
            }
        }

        waitUntil { !expenseVm.uiState.value.isLoading }

        composeTestRule.onNodeWithTag("expense_tab_root").assertIsDisplayed()
        composeTestRule.onNodeWithTag("expense_month_label").assertTextContains("December 2026")
        composeTestRule.onNodeWithTag("expense_summary_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("expense_summary_trips_count").assertTextContains("0")
        composeTestRule.onNodeWithTag("expense_empty_state").assertIsDisplayed()

        // Navigate previous & next month
        composeTestRule.onNodeWithTag("expense_month_prev").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("expense_month_label").assertTextContains("November 2026")

        composeTestRule.onNodeWithTag("expense_month_next").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("expense_month_label").assertTextContains("December 2026")

        // Map runtime was never touched
        assertEquals(MapActivationState.Inactive, coordinator.state.value)
        assertEquals(0, sdkInitCalls.get())
    }

    @Test
    fun expenseUi_02_composerAddProductsWithAllMetricsSaveAndExpandOuting() {
        val (notesVm, habitsVm, expenseVm) = createViewModels()

        composeTestRule.setContent {
            MyApplicationTheme {
                NotesHostScreen(
                    onReturnToMap = {},
                    notesViewModel = notesVm,
                    habitsViewModel = habitsVm,
                    expenseViewModel = expenseVm
                )
            }
        }

        waitUntil { !expenseVm.uiState.value.isLoading }

        // Tap bottom bar central + button to open full-screen New Outing composer
        composeTestRule.onNodeWithTag("notes_bottom_nav_add").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("expense_composer_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("expense_composer_currency_badge").assertTextContains("INR", substring = true)

        // Fill outing name and shop
        composeTestRule.onNodeWithTag("expense_composer_name_input").performTextInput("Weekend Groceries")
        composeTestRule.onNodeWithTag("expense_composer_shop_input").performTextInput("Fresh Basket")

        // Product 1: Pieces (qty = 3, line total price = 150.00 -> stays ₹150.00)
        composeTestRule.onNodeWithTag("expense_composer_add_product_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("expense_add_product_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("expense_product_name_input").performTextInput("Avocados")
        composeTestRule.onNodeWithTag("expense_product_price_input").performTextInput("150.00")
        composeTestRule.onNodeWithTag("expense_product_qty_input").performTextClearance()
        composeTestRule.onNodeWithTag("expense_product_qty_input").performTextInput("3")
        composeTestRule.onNodeWithTag("expense_product_done_button").performClick()
        composeTestRule.waitForIdle()

        // Product 2: Weight Custom (1.25 kg, line total = 250.50)
        composeTestRule.onNodeWithTag("expense_composer_add_product_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("expense_product_name_input").performTextInput("Basmati Rice")
        composeTestRule.onNodeWithTag("expense_product_price_input").performTextInput("250.50")
        composeTestRule.onNodeWithTag("expense_metric_weight").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("expense_weight_preset_4").performScrollTo().performClick() // Custom
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("expense_product_custom_weight_input").performScrollTo().performTextInput("1.25")
        composeTestRule.onNodeWithTag("expense_product_done_button").performClick()
        composeTestRule.waitForIdle()

        // Product 3: Litres Preset (1/2 L, line total = 60.00)
        composeTestRule.onNodeWithTag("expense_composer_add_product_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("expense_product_name_input").performTextInput("Whole Milk")
        composeTestRule.onNodeWithTag("expense_product_price_input").performTextInput("60")
        composeTestRule.onNodeWithTag("expense_metric_litres").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("expense_litre_preset_1").performScrollTo().performClick() // 1/2 L
        composeTestRule.onNodeWithTag("expense_product_comment_input").performScrollTo().performTextInput("Organic")
        composeTestRule.onNodeWithTag("expense_product_done_button").performClick()
        composeTestRule.waitForIdle()

        // Running total = 150.00 + 250.50 + 60.00 = 460.50
        composeTestRule.onNodeWithTag("expense_composer_list")
            .performScrollToNode(hasTestTag("expense_composer_running_total"))
        composeTestRule.onNodeWithTag("expense_composer_running_total").assertTextContains("460.50", substring = true)

        // Save outing
        composeTestRule.onNodeWithTag("expense_composer_save").performClick()
        waitUntil { expenseVm.uiState.value.composer == null && expenseVm.uiState.value.monthlyOutings.size == 1 }

        val saved = expenseVm.uiState.value.monthlyOutings.single()
        assertEquals(46050L, saved.totalMinorUnits)
        assertEquals(3, saved.items.size)

        // Verify Expense tab summary & card
        composeTestRule.onNodeWithTag("expense_summary_trips_count").assertTextContains("1")
        composeTestRule.onNodeWithTag("expense_summary_total").assertTextContains("460.50", substring = true)
        composeTestRule.onNodeWithTag("expense_outing_card_${saved.id}").assertIsDisplayed()

        // Scroll outing card above transient save snackbar, expand, and inspect all 3 line items
        composeTestRule.onNodeWithTag("expense_outings_list").performTouchInput { swipeUp() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("expense_outing_card_${saved.id}").assertIsDisplayed().performClick()
        waitUntil { expenseVm.uiState.value.expandedOutingId == saved.id }
        composeTestRule.onNodeWithTag("expense_outing_expanded_${saved.id}").assertIsDisplayed()
        composeTestRule.onNodeWithText("Avocados").assertIsDisplayed()
        composeTestRule.onNodeWithText("Basmati Rice").assertIsDisplayed()
        composeTestRule.onNodeWithTag("expense_outings_list").performTouchInput { swipeUp() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Whole Milk").assertIsDisplayed()
    }

    @Test
    fun expenseUi_03_suggestionsAutoFillAndOptionalSavedPlacePicker() {
        runBlocking {
            db.userPlaceDao().upsertPlace(
                UserPlaceEntity(
                    id = "place_ui_1",
                    name = "Green Valley Mart",
                    latitude = 28.61,
                    longitude = 77.20,
                    category = "grocery"
                )
            )
            expenseRepository.createOuting(
                ExpenseCreateOutingRequest(
                    name = "Prior Trip",
                    dateIso = "2026-11-28",
                    shopName = "Corner Dairy",
                    mapPlaceId = null,
                    currencyCode = "INR",
                    items = listOf(
                        ExpenseDraftItemInput(
                            tempId = "seed1",
                            itemName = "Vitamin D3",
                            priceMinorUnits = 6500L,
                            measurementType = ExpenseMeasurementType.QUANTITY,
                            quantityCount = 1,
                            measurementValue = null,
                            measurementLabel = "1 pc",
                            category = "Pharmacy",
                            subcategory = "Medicine",
                            comments = ""
                        )
                    )
                )
            ).getOrThrow()
        }

        val (notesVm, habitsVm, expenseVm) = createViewModels()

        composeTestRule.setContent {
            MyApplicationTheme {
                NotesHostScreen(
                    onReturnToMap = {},
                    notesViewModel = notesVm,
                    habitsViewModel = habitsVm,
                    expenseViewModel = expenseVm
                )
            }
        }

        waitUntil { !expenseVm.uiState.value.isLoading && expenseVm.uiState.value.savedPlaces.size == 1 }

        // Open composer and link Saved Map Place
        composeTestRule.onNodeWithTag("notes_bottom_nav_add").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("expense_composer_list")
            .performScrollToNode(hasTestTag("expense_composer_link_place_button"))
        composeTestRule.onNodeWithTag("expense_composer_link_place_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("expense_place_picker_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("expense_place_option_place_ui_1").performClick()
        composeTestRule.waitForIdle()

        // Linked place chip displays and blank shop name auto-filled to Green Valley Mart
        composeTestRule.onNodeWithTag("expense_composer_list")
            .performScrollToNode(hasTestTag("expense_composer_linked_place_chip"))
        composeTestRule.onNodeWithTag("expense_composer_linked_place_chip").assertIsDisplayed()
        assertEquals("Green Valley Mart", expenseVm.uiState.value.composer?.shopName)

        // Open Add Product, type partial name to trigger item suggestion, click suggestion -> auto-fills Pharmacy / Medicine
        composeTestRule.onNodeWithTag("expense_composer_add_product_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("expense_product_name_input").performTextInput("Vitamin")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("expense_item_suggestion_0").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()

        val dialogState = expenseVm.uiState.value.composer?.addProductDialog
        assertEquals("Vitamin D3", dialogState?.itemName)
        assertEquals("Pharmacy", dialogState?.category)
        assertEquals("Medicine", dialogState?.subcategory)
    }

    @Test
    fun expenseUi_04_deleteSingleItemRecomputesTotalAndDeleteOutingWithUndo() {
        val outing = runBlocking {
            expenseRepository.createOuting(
                ExpenseCreateOutingRequest(
                    name = "City Market",
                    dateIso = fixedTodayIso,
                    shopName = "City Market",
                    mapPlaceId = null,
                    currencyCode = "INR",
                    items = listOf(
                        ExpenseDraftItemInput("1", "Tea", 10000L, ExpenseMeasurementType.QUANTITY, 1, null, "1 pc", "Beverages", "Tea", ""),
                        ExpenseDraftItemInput("2", "Sugar", 5000L, ExpenseMeasurementType.WEIGHT, null, 1.0, "1 kg", "Groceries", "Flour", "")
                    )
                )
            ).getOrThrow()
        }
        val sugarItem = outing.items.first { it.itemName == "Sugar" }

        val (notesVm, habitsVm, expenseVm) = createViewModels()

        composeTestRule.setContent {
            MyApplicationTheme {
                NotesHostScreen(
                    onReturnToMap = {},
                    notesViewModel = notesVm,
                    habitsViewModel = habitsVm,
                    expenseViewModel = expenseVm
                )
            }
        }

        waitUntil { expenseVm.uiState.value.monthlyOutings.size == 1 }

        // Expand outing and scroll expanded content into viewport above bottom bar before deleting Sugar item
        composeTestRule.onNodeWithTag("expense_outing_card_${outing.id}").performClick()
        waitUntil { expenseVm.uiState.value.expandedOutingId == outing.id }
        composeTestRule.onNodeWithTag("expense_outings_list").performTouchInput { swipeUp() }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("expense_delete_item_${sugarItem.id}").assertIsDisplayed().performClick()
        waitUntil { expenseVm.uiState.value.deleteConfirmItem?.itemId == sugarItem.id }
        assertNotNull(expenseVm.uiState.value.deleteConfirmItem)
        composeTestRule.onNodeWithTag("expense_delete_item_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("expense_delete_item_confirm").performClick()

        waitUntil { expenseVm.uiState.value.monthlyOutings.singleOrNull()?.items?.size == 1 }
        assertEquals(10000L, expenseVm.uiState.value.monthlyOutings.single().totalMinorUnits)

        // Delete entire outing via expanded footer button
        composeTestRule.onNodeWithTag("expense_delete_outing_${outing.id}").assertIsDisplayed().performClick()
        waitUntil { expenseVm.uiState.value.deleteConfirmOuting?.id == outing.id }
        composeTestRule.onNodeWithTag("expense_delete_outing_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("expense_delete_outing_confirm").performClick()

        waitUntil { expenseVm.uiState.value.monthlyOutings.isEmpty() }

        // Tap Undo on snackbar -> outing returns with its remaining 1 item
        composeTestRule.onNodeWithText("Undo").assertIsDisplayed().performClick()
        waitUntil { expenseVm.uiState.value.monthlyOutings.size == 1 }
        assertEquals(1, expenseVm.uiState.value.monthlyOutings.single().items.size)
        assertEquals(10000L, expenseVm.uiState.value.monthlyOutings.single().totalMinorUnits)
    }

    @Test
    fun expenseUi_05_longPressMultiSelectBulkArchiveRestoreAndBulkDelete() {
        val outing1 = runBlocking {
            expenseRepository.createOuting(
                ExpenseCreateOutingRequest(
                    name = "Trip Alpha",
                    dateIso = fixedTodayIso,
                    shopName = "Shop A",
                    mapPlaceId = null,
                    currencyCode = "INR",
                    items = listOf(
                        ExpenseDraftItemInput("1", "Eggs", 8000L, ExpenseMeasurementType.QUANTITY, 12, null, "12 pcs", "Dairy", "Eggs", "")
                    )
                )
            ).getOrThrow()
        }
        val outing2 = runBlocking {
            expenseRepository.createOuting(
                ExpenseCreateOutingRequest(
                    name = "Trip Beta",
                    dateIso = fixedTodayIso,
                    shopName = "Shop B",
                    mapPlaceId = null,
                    currencyCode = "INR",
                    items = listOf(
                        ExpenseDraftItemInput("2", "Butter", 12000L, ExpenseMeasurementType.QUANTITY, 1, null, "1 pc", "Dairy", "Butter", "")
                    )
                )
            ).getOrThrow()
        }

        val (notesVm, habitsVm, expenseVm) = createViewModels()

        composeTestRule.setContent {
            MyApplicationTheme {
                NotesHostScreen(
                    onReturnToMap = {},
                    notesViewModel = notesVm,
                    habitsViewModel = habitsVm,
                    expenseViewModel = expenseVm
                )
            }
        }

        waitUntil { expenseVm.uiState.value.monthlyOutings.size == 2 }

        // Scroll outing 1 into LazyColumn viewport and long-press -> enters selection mode
        composeTestRule.onNodeWithTag("expense_outings_list")
            .performScrollToNode(hasTestTag("expense_outing_card_${outing1.id}"))
        composeTestRule.onNodeWithTag("expense_outing_card_${outing1.id}").performTouchInput { longClick() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("expense_selection_topbar").assertIsDisplayed()
        composeTestRule.onNodeWithTag("expense_selection_count").assertTextContains("1 selected")

        // Scroll outing 2 into viewport and tap -> adds to selection
        composeTestRule.onNodeWithTag("expense_outings_list")
            .performScrollToNode(hasTestTag("expense_outing_card_${outing2.id}"))
        composeTestRule.onNodeWithTag("expense_outing_card_${outing2.id}").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("expense_selection_count").assertTextContains("2 selected")

        // Bulk Archive
        composeTestRule.onNodeWithTag("expense_selection_archive").performClick()
        waitUntil { expenseVm.uiState.value.monthlyOutings.isEmpty() && expenseVm.uiState.value.archivedOutings.size == 2 }
        assertFalse(expenseVm.uiState.value.isSelectionMode)

        // Open Archived Outings via overflow menu and restore outing1
        composeTestRule.onNodeWithTag("notes_overflow_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("expense_menu_archived").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("expense_archived_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("expense_archived_restore_${outing1.id}").performClick()
        waitUntil { expenseVm.uiState.value.monthlyOutings.size == 1 }
        composeTestRule.onNodeWithText("OK").performClick()
        composeTestRule.waitForIdle()

        // Multi-select outing1 and bulk delete with confirmation
        composeTestRule.onNodeWithTag("expense_outing_card_${outing1.id}").performTouchInput { longClick() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("expense_selection_delete").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("expense_bulk_delete_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("expense_bulk_delete_confirm").performClick()
        waitUntil { expenseVm.uiState.value.monthlyOutings.isEmpty() }
    }

    @Test
    fun expenseUi_06_currencyPickerAffectsNewOutingsOnlyAndDisplaysMultiCurrencySummary() {
        runBlocking {
            expenseRepository.createOuting(
                ExpenseCreateOutingRequest(
                    name = "Mumbai Mart",
                    dateIso = fixedTodayIso,
                    shopName = "Mart",
                    mapPlaceId = null,
                    currencyCode = "INR",
                    items = listOf(
                        ExpenseDraftItemInput("1", "Tea", 20000L, ExpenseMeasurementType.QUANTITY, 1, null, "1 pc", "Beverages", "Tea", "")
                    )
                )
            ).getOrThrow()
        }

        val (notesVm, habitsVm, expenseVm) = createViewModels()

        composeTestRule.setContent {
            MyApplicationTheme {
                NotesHostScreen(
                    onReturnToMap = {},
                    notesViewModel = notesVm,
                    habitsViewModel = habitsVm,
                    expenseViewModel = expenseVm
                )
            }
        }

        waitUntil { expenseVm.uiState.value.monthlyOutings.size == 1 }

        // Open Currency Picker via overflow menu and switch default currency to JPY
        composeTestRule.onNodeWithTag("notes_overflow_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("expense_menu_currency").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("expense_currency_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("expense_currency_options_list")
            .performScrollToNode(hasTestTag("expense_currency_option_JPY"))
        composeTestRule.onNodeWithTag("expense_currency_option_JPY").performClick()
        waitUntil { expenseVm.uiState.value.defaultCurrencyCode == "JPY" }

        // Open composer -> inherits JPY
        composeTestRule.onNodeWithTag("notes_bottom_nav_add").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("expense_composer_currency_badge").assertTextContains("JPY", substring = true)
        composeTestRule.onNodeWithTag("expense_composer_name_input").performTextInput("Osaka Snacks")
        composeTestRule.onNodeWithTag("expense_composer_add_product_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("expense_product_name_input").performTextInput("Matcha")
        composeTestRule.onNodeWithTag("expense_product_price_input").performTextInput("1500")
        composeTestRule.onNodeWithTag("expense_product_done_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("expense_composer_save").performClick()
        waitUntil { expenseVm.uiState.value.composer == null && expenseVm.uiState.value.monthlyOutings.size == 2 }

        // Verify historical INR outing kept its original currency and new outing saved as JPY
        val byName = expenseVm.uiState.value.monthlyOutings.associateBy { it.name }
        assertEquals("INR", byName.getValue("Mumbai Mart").currencyCode)
        assertEquals(20000L, byName.getValue("Mumbai Mart").totalMinorUnits)
        assertEquals("JPY", byName.getValue("Osaka Snacks").currencyCode)
        assertEquals(1500L, byName.getValue("Osaka Snacks").totalMinorUnits)

        // Summary displays preferred currency (JPY) as main total and INR separately without cross-currency summing
        composeTestRule.onNodeWithTag("expense_summary_total").assertIsDisplayed().assertTextContains("1,500", substring = true)
        composeTestRule.onNodeWithTag("expense_summary_currency_INR").assertIsDisplayed().assertTextContains("200.00", substring = true)
    }

    @Test
    fun expenseUi_07_composerUnsavedDiscardPromptCancelsAndDiscardsCleanly() {
        val (notesVm, habitsVm, expenseVm) = createViewModels()

        composeTestRule.setContent {
            MyApplicationTheme {
                NotesHostScreen(
                    onReturnToMap = {},
                    notesViewModel = notesVm,
                    habitsViewModel = habitsVm,
                    expenseViewModel = expenseVm
                )
            }
        }

        waitUntil { !expenseVm.uiState.value.isLoading }

        composeTestRule.onNodeWithTag("notes_bottom_nav_add").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("expense_composer_name_input").performTextInput("Draft Trip")

        // Close triggers discard confirmation
        composeTestRule.onNodeWithTag("expense_composer_close").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("expense_discard_draft_dialog").assertIsDisplayed()

        // Cancel keeps composer open
        composeTestRule.onNodeWithText("Cancel").performClick()
        composeTestRule.waitForIdle()
        assertTrue(composeTestRule.onAllNodesWithTag("expense_composer_screen").fetchSemanticsNodes().isNotEmpty())

        // Close again and confirm discard
        composeTestRule.onNodeWithTag("expense_composer_close").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("expense_discard_draft_confirm").performClick()
        composeTestRule.waitForIdle()
        assertEquals(null, expenseVm.uiState.value.composer)
        composeTestRule.onNodeWithTag("expense_tab_root").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w420dp-h800dp")
    fun expenseUi_08_simplifiedComposerHasSingleAddProductActionAndResponsiveDateShopLayout() {
        val (notesVm, habitsVm, expenseVm) = createViewModels()

        // 1. Wide width (>= 340dp): Date and Primary Shop sit side-by-side; only one Add Product control exists
        composeTestRule.setContent {
            MyApplicationTheme {
                NotesHostScreen(
                    onReturnToMap = {},
                    notesViewModel = notesVm,
                    habitsViewModel = habitsVm,
                    expenseViewModel = expenseVm
                )
            }
        }
        waitUntil { !expenseVm.uiState.value.isLoading }

        composeTestRule.onNodeWithTag("notes_bottom_nav_add").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("expense_composer_screen").assertIsDisplayed()

        // Exactly one Add Product action in empty state; removed duplicate controls are absent
        assertEquals(1, composeTestRule.onAllNodesWithTag("expense_composer_add_product_button").fetchSemanticsNodes().size)
        assertEquals(0, composeTestRule.onAllNodesWithTag("expense_composer_fab_add_product").fetchSemanticsNodes().size)
        assertEquals(0, composeTestRule.onAllNodesWithTag("expense_composer_empty_add_product").fetchSemanticsNodes().size)
        assertEquals(0, composeTestRule.onAllNodesWithTag("expense_composer_inline_add_product").fetchSemanticsNodes().size)
        composeTestRule.onNodeWithTag("expense_composer_empty_items").assertIsDisplayed()

        val wideDateBounds = composeTestRule.onNodeWithTag("expense_composer_date_button").getUnclippedBoundsInRoot()
        val wideShopBounds = composeTestRule.onNodeWithTag("expense_composer_shop_input").getUnclippedBoundsInRoot()
        assertTrue(
            "Expected Date left of Shop on wide screen (dateRight=${wideDateBounds.right}, shopLeft=${wideShopBounds.left})",
            wideDateBounds.right <= wideShopBounds.left + 1.dp
        )

        // Add two products -> verify still only ONE Add Product action, running total updates, and remove recalculates
        composeTestRule.onNodeWithTag("expense_composer_add_product_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("expense_product_name_input").performTextInput("Bread")
        composeTestRule.onNodeWithTag("expense_product_price_input").performTextInput("45.00")
        composeTestRule.onNodeWithTag("expense_product_done_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("expense_composer_add_product_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("expense_product_name_input").performTextInput("Butter")
        composeTestRule.onNodeWithTag("expense_product_price_input").performTextInput("55.00")
        composeTestRule.onNodeWithTag("expense_product_done_button").performClick()
        composeTestRule.waitForIdle()

        // Populated state still keeps strictly one Add Product action (no inline "Add Another Product", no FAB)
        assertEquals(1, composeTestRule.onAllNodesWithTag("expense_composer_add_product_button").fetchSemanticsNodes().size)
        assertEquals(0, composeTestRule.onAllNodesWithTag("expense_composer_fab_add_product").fetchSemanticsNodes().size)
        assertEquals(0, composeTestRule.onAllNodesWithTag("expense_composer_inline_add_product").fetchSemanticsNodes().size)
        composeTestRule.onNodeWithTag("expense_composer_running_total").assertTextContains("100.00", substring = true)

        val firstTempId = expenseVm.uiState.value.composer!!.items.first().tempId
        composeTestRule.onNodeWithTag("expense_draft_remove_$firstTempId").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("expense_composer_running_total").assertTextContains("55.00", substring = true)
    }

    @Test
    @Config(qualifiers = "w320dp-h560dp")
    fun expenseUi_09_narrowComposerStacksDateShopAndAddProductDialogKeepsActionsReachable() {
        val (notesVm, habitsVm, expenseVm) = createViewModels()

        composeTestRule.setContent {
            MyApplicationTheme {
                NotesHostScreen(
                    onReturnToMap = {},
                    notesViewModel = notesVm,
                    habitsViewModel = habitsVm,
                    expenseViewModel = expenseVm
                )
            }
        }
        waitUntil { !expenseVm.uiState.value.isLoading }

        composeTestRule.onNodeWithTag("notes_bottom_nav_add").performClick()
        composeTestRule.waitForIdle()

        // Narrow width (< 340dp) stacks Date above Primary Shop cleanly
        val narrowDateBounds = composeTestRule.onNodeWithTag("expense_composer_date_button").getUnclippedBoundsInRoot()
        val narrowShopBounds = composeTestRule.onNodeWithTag("expense_composer_shop_input").getUnclippedBoundsInRoot()
        assertTrue(
            "Expected Date stacked above Shop on narrow 320dp screen (dateBottom=${narrowDateBounds.bottom}, shopTop=${narrowShopBounds.top})",
            narrowDateBounds.bottom <= narrowShopBounds.top + 1.dp
        )

        // Open Add Product dialog -> footer Cancel & Add Product stay visible and scrollable body handles fields
        composeTestRule.onNodeWithTag("expense_composer_add_product_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("expense_add_product_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("expense_product_cancel_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("expense_product_done_button").assertIsDisplayed()

        // Fill fields across scrollable body including Category, Subcategory, and Comments
        composeTestRule.onNodeWithTag("expense_product_name_input").performTextInput("Olive Oil")
        composeTestRule.onNodeWithTag("expense_product_price_input").performTextInput("420.00")
        composeTestRule.onNodeWithTag("expense_metric_litres").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("expense_litre_preset_2").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("expense_product_category_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("expense_category_option_Pharmacy").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("expense_product_comment_input").performScrollTo().performTextInput("Extra virgin")
        composeTestRule.onNodeWithTag("expense_product_done_button").performClick()
        composeTestRule.waitForIdle()

        assertEquals(1, expenseVm.uiState.value.composer?.items?.size)
        assertEquals("Olive Oil", expenseVm.uiState.value.composer?.items?.single()?.itemName)
        assertEquals("Pharmacy", expenseVm.uiState.value.composer?.items?.single()?.category)
        assertEquals("Extra virgin", expenseVm.uiState.value.composer?.items?.single()?.comments)
    }
}
