package com.example

import android.app.Application
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.AppDatabase
import com.example.data.expense.ExpenseCurrencyCatalog
import com.example.data.expense.ExpenseRepository
import com.example.data.habits.HabitsRepository
import com.example.data.memorypalace.BlueprintGridPoint
import com.example.data.memorypalace.BlueprintOpeningType
import com.example.data.memorypalace.MemoryPalaceBlueprintRepository
import com.example.data.notes.NoteType
import com.example.data.notes.NotesRepository
import com.example.data.preferences.AppPreferencesRepository
import com.example.ui.expense.ExpenseViewModel
import com.example.ui.habits.HabitsViewModel
import com.example.ui.memorypalace.RoomBlueprintEditorScreen
import com.example.ui.memorypalace.RoomBlueprintViewModel
import com.example.ui.notes.NotesBottomTab
import com.example.ui.notes.NotesHostScreen
import com.example.ui.notes.NotesViewModel
import com.example.ui.theme.MyApplicationTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import java.util.TimeZone
import java.util.concurrent.TimeUnit

/**
 * Focused Robolectric/Compose WindowInsets tests verifying that Android status bars,
 * bottom navigation bars, and IME/keyboard insets are respected across primary screens
 * without top/bottom overlap or double-padding.
 */
@RunWith(RobolectricTestRunner::class)
class SystemInsetsUiTest {

    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var app: Application
    private lateinit var db: AppDatabase
    private lateinit var notesRepository: NotesRepository
    private lateinit var habitsRepository: HabitsRepository
    private lateinit var preferencesRepository: AppPreferencesRepository
    private lateinit var expenseRepository: ExpenseRepository
    private val trackedNotesViewModels = mutableListOf<NotesViewModel>()
    private val trackedViewModelStores = mutableListOf<ViewModelStore>()

    @Volatile
    private var simulatedInsets: WindowInsetsCompat? = null

    private val dbCleanupRule = object : ExternalResource() {
        override fun after() {
            simulatedInsets = null
            trackedViewModelStores.forEach { it.clear() }
            trackedViewModelStores.clear()
            trackedNotesViewModels.clear()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            if (::db.isInitialized) {
                runCatching { if (db.isOpen) db.close() }
            }
        }
    }

    @get:Rule
    val ruleChain: RuleChain = RuleChain.outerRule(dbCleanupRule).around(composeTestRule)

    @Before
    fun setUp() = runBlocking {
        app = ApplicationProvider.getApplicationContext()
        simulatedInsets = null
        composeTestRule.runOnUiThread {
            val window = composeTestRule.activity.window
            WindowCompat.setDecorFitsSystemWindows(window, false)
            ViewCompat.setOnApplyWindowInsetsListener(window.decorView) { view, incomingInsets ->
                simulatedInsets ?: ViewCompat.onApplyWindowInsets(view, incomingInsets)
            }
        }
        db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        notesRepository = NotesRepository(db.notesDao())
        habitsRepository = HabitsRepository(
            dao = db.habitsDao(),
            timeZoneProvider = { TimeZone.getTimeZone("UTC") }
        )
        preferencesRepository = AppPreferencesRepository(app)
        preferencesRepository.saveExpenseDefaultCurrencyCode(ExpenseCurrencyCatalog.DEFAULT_CODE)
        expenseRepository = ExpenseRepository(
            expenseDao = db.expenseDao(),
            userPlaceDao = db.userPlaceDao(),
            preferencesRepository = preferencesRepository
        )
        trackedNotesViewModels.clear()
        trackedViewModelStores.clear()
    }

    @After
    fun tearDown() = runBlocking {
        trackedViewModelStores.forEach { it.clear() }
        trackedViewModelStores.clear()
        trackedNotesViewModels.forEach { vm ->
            vm.flushPendingSaveAsync()
            vm.awaitPendingPersistenceForTesting()
        }
        trackedNotesViewModels.clear()
        preferencesRepository.saveExpenseDefaultCurrencyCode(ExpenseCurrencyCatalog.DEFAULT_CODE)
        // Close db in dbCleanupRule.after() after Compose disposes active Flow collectors.
    }

    private fun createViewModels(initialTab: NotesBottomTab = NotesBottomTab.NOTES): Triple<NotesViewModel, HabitsViewModel, ExpenseViewModel> {
        val store = ViewModelStore().also { trackedViewModelStores.add(it) }
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return when (modelClass) {
                    NotesViewModel::class.java -> NotesViewModel(
                        application = app,
                        repository = notesRepository,
                        autosaveDebounceMs = 40L
                    ).also { trackedNotesViewModels.add(it) } as T
                    HabitsViewModel::class.java -> HabitsViewModel(
                        application = app,
                        repository = habitsRepository,
                        timeZoneProvider = { TimeZone.getTimeZone("UTC") }
                    ) as T
                    ExpenseViewModel::class.java -> ExpenseViewModel(
                        application = app,
                        repository = expenseRepository,
                        todayIsoProvider = { "2026-12-01" }
                    ) as T
                    else -> throw IllegalArgumentException("Unexpected ViewModel class: ${modelClass.name}")
                }
            }
        }
        val provider = ViewModelProvider(store, factory)
        val notesVm = provider[NotesViewModel::class.java]
        if (initialTab != NotesBottomTab.NOTES) {
            notesVm.selectBottomTab(initialTab)
        }
        val habitsVm = provider[HabitsViewModel::class.java]
        val expenseVm = provider[ExpenseViewModel::class.java]
        return Triple(notesVm, habitsVm, expenseVm)
    }

    private fun awaitCondition(timeoutMs: Long = 5_000L, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        val looper = Shadows.shadowOf(Looper.getMainLooper())
        while (System.currentTimeMillis() < deadline) {
            looper.idle()
            composeTestRule.waitForIdle()
            if (condition()) return
            looper.idleFor(25L, TimeUnit.MILLISECONDS)
            Thread.sleep(15L)
        }
        looper.idle()
        composeTestRule.waitForIdle()
        assertTrue("Condition was not satisfied within ${timeoutMs}ms", condition())
    }

    private fun dispatchSimulatedInsets(
        statusBarDp: Int,
        navBarDp: Int,
        imeDp: Int = 0
    ) {
        // Ensure initial composition and WindowInsetsHolder listeners are attached before dispatching.
        composeTestRule.waitForIdle()
        composeTestRule.runOnUiThread {
            val density = composeTestRule.activity.resources.displayMetrics.density
            val statusPx = (statusBarDp * density).toInt()
            val navPx = (navBarDp * density).toInt()
            val imePx = (imeDp * density).toInt()
            val insets = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, statusPx, 0, 0))
                .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, navPx))
                .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, imePx))
                .build()
            simulatedInsets = insets
            val decor = composeTestRule.activity.window.decorView
            ViewCompat.dispatchApplyWindowInsets(decor, insets)
        }
        composeTestRule.waitForIdle()
    }

    @Test
    fun insets_01_notesHabitsAndExpenseTabsClearStatusBarAndNavigationBar() {
        val (notesVm, habitsVm, expenseVm) = createViewModels(NotesBottomTab.NOTES)

        composeTestRule.setContent {
            val rootView = LocalView.current
            LaunchedEffect(rootView) {
                val density = rootView.resources.displayMetrics.density
                val insets = WindowInsetsCompat.Builder()
                    .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, (32 * density).toInt(), 0, 0))
                    .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, (48 * density).toInt()))
                    .build()
                ViewCompat.dispatchApplyWindowInsets(rootView, insets)
            }
            MyApplicationTheme {
                NotesHostScreen(
                    onReturnToMap = {},
                    notesViewModel = notesVm,
                    habitsViewModel = habitsVm,
                    expenseViewModel = expenseVm
                )
            }
        }
        dispatchSimulatedInsets(statusBarDp = 32, navBarDp = 48)

        val rootBounds = composeTestRule.onNodeWithTag("notes_workspace_screen").getUnclippedBoundsInRoot()
        val backButtonBounds = composeTestRule.onNodeWithTag("notes_return_to_map_button").getUnclippedBoundsInRoot()
        val bottomNavItemBounds = composeTestRule.onNodeWithTag("notes_bottom_nav_notes").getUnclippedBoundsInRoot()

        assertTrue(
            "Top app bar navigation button must sit below 32dp status bar (top=${backButtonBounds.top})",
            backButtonBounds.top >= 32.dp - 1.dp
        )
        assertTrue(
            "Bottom navigation item must clear 48dp system navigation bar (itemBottom=${bottomNavItemBounds.bottom}, rootBottom=${rootBounds.bottom})",
            bottomNavItemBounds.bottom <= rootBounds.bottom - 48.dp + 1.dp
        )

        // Switch to Habits and Expense tabs and verify root chrome remains clear of system bars
        composeTestRule.onNodeWithTag("notes_bottom_nav_habits").performClick()
        awaitCondition { !habitsVm.uiState.value.isLoading }
        val habitsDateHeader = composeTestRule.onNodeWithTag("habits_date_header_row").getUnclippedBoundsInRoot()
        assertTrue(
            "Habits date header must sit cleanly below top app bar and status bar (top=${habitsDateHeader.top})",
            habitsDateHeader.top >= backButtonBounds.bottom - 2.dp
        )

        composeTestRule.onNodeWithTag("notes_bottom_nav_expense").performClick()
        awaitCondition { !expenseVm.uiState.value.isLoading }
        val expenseNavBounds = composeTestRule.onNodeWithTag("notes_bottom_nav_expense").getUnclippedBoundsInRoot()
        assertTrue(
            "Expense bottom nav item must clear 48dp system navigation bar",
            expenseNavBounds.bottom <= rootBounds.bottom - 48.dp + 1.dp
        )
    }

    @Test
    fun insets_02_noteViewerAndEditorClearStatusBarNavBarAndImeWithoutDoublePadding() {
        val (notesVm, habitsVm, expenseVm) = createViewModels(NotesBottomTab.NOTES)
        notesVm.createNewNote(NoteType.TEXT)
        notesVm.updateEditorTitle("Inset Note")
        notesVm.updateEditorBody("Body line")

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
        dispatchSimulatedInsets(statusBarDp = 32, navBarDp = 48, imeDp = 0)

        val rootBounds = composeTestRule.onNodeWithTag("note_editor_screen").getUnclippedBoundsInRoot()
        val headerBackBounds = composeTestRule.onNodeWithTag("note_editor_back_button").getUnclippedBoundsInRoot()
        val undoBoundsNoIme = composeTestRule.onNodeWithTag("note_editor_undo_button").getUnclippedBoundsInRoot()

        assertTrue(
            "Editor back button must sit below 32dp status bar (top=${headerBackBounds.top})",
            headerBackBounds.top >= 32.dp - 1.dp
        )
        assertTrue(
            "Editor undo button must clear 48dp navigation bar (bottom=${undoBoundsNoIme.bottom}, rootBottom=${rootBounds.bottom})",
            undoBoundsNoIme.bottom <= rootBounds.bottom - 48.dp + 1.dp
        )

        // Simulate IME (220dp) opening while nav bar (48dp) is active -> edit bar rises above 220dp, NOT 268dp
        dispatchSimulatedInsets(statusBarDp = 32, navBarDp = 48, imeDp = 220)
        val undoBoundsWithIme = composeTestRule.onNodeWithTag("note_editor_undo_button").getUnclippedBoundsInRoot()
        assertTrue(
            "Editor undo button must sit above 220dp IME (bottom=${undoBoundsWithIme.bottom}, rootBottom=${rootBounds.bottom})",
            undoBoundsWithIme.bottom <= rootBounds.bottom - 220.dp + 2.dp
        )
        assertTrue(
            "Editor undo button must NOT double-pad IME + navBar (bottom=${undoBoundsWithIme.bottom}, rootBottom=${rootBounds.bottom})",
            undoBoundsWithIme.bottom >= rootBounds.bottom - 220.dp - 24.dp
        )

        // Switch to View mode -> edit bar hides and paper surface remains displayed safely below header
        notesVm.finishEditingToViewMode()
        dispatchSimulatedInsets(statusBarDp = 32, navBarDp = 48, imeDp = 0)
        composeTestRule.onNodeWithTag("note_paper_surface").assertIsDisplayed()
    }

    @Test
    fun insets_03_expenseComposerAndAddProductDialogClearStatusBarNavBarAndIme() {
        val (notesVm, habitsVm, expenseVm) = createViewModels(NotesBottomTab.EXPENSE)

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
        awaitCondition { !expenseVm.uiState.value.isLoading }

        composeTestRule.onNodeWithTag("notes_bottom_nav_add").performClick()
        composeTestRule.waitForIdle()
        dispatchSimulatedInsets(statusBarDp = 32, navBarDp = 48, imeDp = 0)

        val rootBounds = composeTestRule.onNodeWithTag("expense_composer_screen").getUnclippedBoundsInRoot()
        val closeBounds = composeTestRule.onNodeWithTag("expense_composer_close").getUnclippedBoundsInRoot()
        val addProductNoIme = composeTestRule.onNodeWithTag("expense_composer_add_product_button").getUnclippedBoundsInRoot()

        assertTrue(
            "Composer close button must sit below 32dp status bar (top=${closeBounds.top})",
            closeBounds.top >= 32.dp - 1.dp
        )
        assertTrue(
            "Composer Add Product button must sit above 48dp navigation bar (bottom=${addProductNoIme.bottom}, rootBottom=${rootBounds.bottom})",
            addProductNoIme.bottom <= rootBounds.bottom - 48.dp + 1.dp
        )

        // Simulate IME opening (220dp) -> Add Product bar lifts above IME without double-padding navBar
        dispatchSimulatedInsets(statusBarDp = 32, navBarDp = 48, imeDp = 220)
        val addProductWithIme = composeTestRule.onNodeWithTag("expense_composer_add_product_button").getUnclippedBoundsInRoot()
        assertTrue(
            "Composer Add Product button must clear 220dp IME (bottom=${addProductWithIme.bottom}, rootBottom=${rootBounds.bottom})",
            addProductWithIme.bottom <= rootBounds.bottom - 220.dp + 2.dp
        )
        assertTrue(
            "Composer Add Product button must NOT double-pad IME + navBar (bottom=${addProductWithIme.bottom}, rootBottom=${rootBounds.bottom})",
            addProductWithIme.bottom >= rootBounds.bottom - 220.dp - 24.dp
        )

        // Open Add Product dialog -> verify dialog renders cleanly with reachable primary actions
        dispatchSimulatedInsets(statusBarDp = 32, navBarDp = 48, imeDp = 0)
        composeTestRule.onNodeWithTag("expense_composer_add_product_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("expense_add_product_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("expense_product_done_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("expense_product_cancel_button").assertIsDisplayed()
    }

    @Test
    @org.robolectric.annotation.Config(qualifiers = "w320dp-h560dp")
    fun insets_04_expenseAddProductDialogStaysWithinSafeBoundsWithNavBarAndImeOnCompactScreen() {
        val (notesVm, habitsVm, expenseVm) = createViewModels(NotesBottomTab.EXPENSE)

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
        awaitCondition { !expenseVm.uiState.value.isLoading }

        composeTestRule.onNodeWithTag("notes_bottom_nav_add").performClick()
        composeTestRule.waitForIdle()
        dispatchSimulatedInsets(statusBarDp = 24, navBarDp = 48, imeDp = 0)

        composeTestRule.onNodeWithTag("expense_composer_add_product_button").performClick()
        composeTestRule.waitForIdle()

        // Verify dialog header, body, and Cancel/Add Product footer stay above 48dp nav bar via host safeDrawing propagation
        val composerRootBounds = composeTestRule.onNodeWithTag("expense_composer_screen").getUnclippedBoundsInRoot()
        val dialogBounds = composeTestRule.onNodeWithTag("expense_add_product_dialog").getUnclippedBoundsInRoot()
        val doneBounds = composeTestRule.onNodeWithTag("expense_product_done_button").getUnclippedBoundsInRoot()
        val cancelBounds = composeTestRule.onNodeWithTag("expense_product_cancel_button").getUnclippedBoundsInRoot()

        assertTrue("Dialog top (${dialogBounds.top}) must clear status bar", dialogBounds.top >= 24.dp - 1.dp)
        assertTrue(
            "Done button bottom (${doneBounds.bottom}) must stay above nav bar",
            doneBounds.bottom <= composerRootBounds.bottom - 48.dp + 2.dp
        )
        assertTrue(
            "Cancel button bottom (${cancelBounds.bottom}) must stay above nav bar",
            cancelBounds.bottom <= composerRootBounds.bottom - 48.dp + 2.dp
        )

        // Dispatch IME 220dp -> dialog resizes and keeps Cancel/Add Product above IME
        dispatchSimulatedInsets(statusBarDp = 24, navBarDp = 48, imeDp = 220)
        val doneWithIme = composeTestRule.onNodeWithTag("expense_product_done_button").getUnclippedBoundsInRoot()
        val dialogWithIme = composeTestRule.onNodeWithTag("expense_add_product_dialog").getUnclippedBoundsInRoot()
        assertTrue(
            "Dialog bottom (${dialogWithIme.bottom}) must stay above 220dp IME",
            dialogWithIme.bottom <= composerRootBounds.bottom - 220.dp + 2.dp
        )
        assertTrue(
            "Add Product button (${doneWithIme.bottom}) must stay above 220dp IME",
            doneWithIme.bottom <= composerRootBounds.bottom - 220.dp + 2.dp
        )
        composeTestRule.onNodeWithTag("expense_product_cancel_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("expense_product_done_button").assertIsDisplayed()
    }

    @Test
    fun insets_05_roomBlueprintEditorBottomBarClears3ButtonGestureNavAndImeWithoutDoublePadding() {
        val blueprintRepo = MemoryPalaceBlueprintRepository(
            memoryPalaceDao = db.memoryPalaceDao(),
            blueprintDao = db.memoryPalaceBlueprintDao(),
            clock = { 200_000L }
        )
        val (roomId, wallId, doorId) = runBlocking {
            val room = blueprintRepo.createRoomWithBlueprint("Inset Room", 12, 10).getOrThrow()
            val wall = blueprintRepo.addWall(room.roomId, BlueprintGridPoint(0, 0), BlueprintGridPoint(8, 0)).getOrThrow()
            val door = blueprintRepo.addOpening(wall.id, BlueprintOpeningType.DOOR, offsetInches = 24, widthInches = 24).getOrThrow()
            Triple(room.roomId, wall.id, door.id)
        }
        val blueprintVm = RoomBlueprintViewModel(blueprintRepo, ioDispatcher = Dispatchers.Unconfined)
        blueprintVm.loadRoom(roomId)
        awaitCondition { blueprintVm.uiState.value.blueprint?.openings?.size == 1 }

        composeTestRule.setContent {
            MyApplicationTheme {
                RoomBlueprintEditorScreen(
                    viewModel = blueprintVm,
                    onNavigateBack = {}
                )
            }
        }

        // 1. 3-button Android navigation bar (48dp bottom) + status bar (32dp top)
        dispatchSimulatedInsets(statusBarDp = 32, navBarDp = 48, imeDp = 0)
        val rootBounds = composeTestRule.onNodeWithTag("blueprint_editor_root").getUnclippedBoundsInRoot()
        val backBounds = composeTestRule.onNodeWithTag("blueprint_editor_back_button").getUnclippedBoundsInRoot()
        val footer3Button = composeTestRule.onNodeWithTag("blueprint_summary_footer").getUnclippedBoundsInRoot()

        assertTrue(
            "Blueprint top bar back button must clear 32dp status bar (top=${backBounds.top})",
            backBounds.top >= 32.dp - 1.dp
        )
        assertTrue(
            "Blueprint footer must clear 48dp 3-button navigation bar (bottom=${footer3Button.bottom}, rootBottom=${rootBounds.bottom})",
            footer3Button.bottom <= rootBounds.bottom - 48.dp + 1.dp
        )
        assertTrue(
            "Blueprint footer must NOT double-pad 48dp 3-button navigation bar (bottom=${footer3Button.bottom}, rootBottom=${rootBounds.bottom})",
            footer3Button.bottom >= rootBounds.bottom - 48.dp - 24.dp
        )

        // Verify selected wall bottom action controls clear 48dp 3-button nav bar
        composeTestRule.runOnIdle { blueprintVm.selectWall(wallId) }
        composeTestRule.waitForIdle()
        val wallEditBounds = composeTestRule.onNodeWithTag("blueprint_selected_wall_edit").getUnclippedBoundsInRoot()
        assertTrue(
            "Selected wall Edit button must clear 48dp nav bar (bottom=${wallEditBounds.bottom}, rootBottom=${rootBounds.bottom})",
            wallEditBounds.bottom <= rootBounds.bottom - 48.dp + 1.dp
        )

        // Verify selected opening resize controls clear 48dp 3-button nav bar
        composeTestRule.runOnIdle { blueprintVm.selectOpening(doorId) }
        composeTestRule.waitForIdle()
        val openingGrow3Button = composeTestRule.onNodeWithTag("blueprint_selected_opening_grow").getUnclippedBoundsInRoot()
        assertTrue(
            "Selected opening +12 in button must clear 48dp nav bar (bottom=${openingGrow3Button.bottom}, rootBottom=${rootBounds.bottom})",
            openingGrow3Button.bottom <= rootBounds.bottom - 48.dp + 1.dp
        )

        // 2. Gesture navigation bar (24dp bottom) -> bar clears 24dp and recovers space cleanly
        dispatchSimulatedInsets(statusBarDp = 32, navBarDp = 24, imeDp = 0)
        val openingGrowGesture = composeTestRule.onNodeWithTag("blueprint_selected_opening_grow").getUnclippedBoundsInRoot()
        assertTrue(
            "Selected opening +12 in button must clear 24dp gesture bar (bottom=${openingGrowGesture.bottom}, rootBottom=${rootBounds.bottom})",
            openingGrowGesture.bottom <= rootBounds.bottom - 24.dp + 1.dp
        )
        composeTestRule.runOnIdle { blueprintVm.clearSelection() }
        composeTestRule.waitForIdle()
        val footerGesture = composeTestRule.onNodeWithTag("blueprint_summary_footer").getUnclippedBoundsInRoot()
        assertTrue(
            "Blueprint footer must clear 24dp gesture bar (bottom=${footerGesture.bottom}, rootBottom=${rootBounds.bottom})",
            footerGesture.bottom <= rootBounds.bottom - 24.dp + 1.dp
        )
        assertTrue(
            "Gesture bar (24dp) should yield lower footer position than 3-button bar (48dp) (gesture=${footerGesture.bottom}, 3button=${footer3Button.bottom})",
            footerGesture.bottom > footer3Button.bottom + 12.dp
        )

        // 3. IME keyboard (220dp) while 48dp nav bar is active -> clears 220dp WITHOUT double-padding 268dp
        dispatchSimulatedInsets(statusBarDp = 32, navBarDp = 48, imeDp = 220)
        val footerIme = composeTestRule.onNodeWithTag("blueprint_summary_footer").getUnclippedBoundsInRoot()
        assertTrue(
            "Blueprint footer must sit above 220dp IME (bottom=${footerIme.bottom}, rootBottom=${rootBounds.bottom})",
            footerIme.bottom <= rootBounds.bottom - 220.dp + 2.dp
        )
        assertTrue(
            "Blueprint footer must NOT double-pad IME + navBar (bottom=${footerIme.bottom}, rootBottom=${rootBounds.bottom})",
            footerIme.bottom >= rootBounds.bottom - 220.dp - 24.dp
        )
        composeTestRule.runOnIdle { blueprintVm.selectOpening(doorId) }
        composeTestRule.waitForIdle()
        val openingGrowIme = composeTestRule.onNodeWithTag("blueprint_selected_opening_grow").getUnclippedBoundsInRoot()
        assertTrue(
            "Selected opening +12 in button must sit above 220dp IME (bottom=${openingGrowIme.bottom}, rootBottom=${rootBounds.bottom})",
            openingGrowIme.bottom <= rootBounds.bottom - 220.dp + 2.dp
        )
    }
}
