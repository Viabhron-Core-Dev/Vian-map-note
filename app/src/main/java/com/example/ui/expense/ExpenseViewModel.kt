package com.example.ui.expense

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.db.AppDatabase
import com.example.data.expense.ExpenseCategories
import com.example.data.expense.ExpenseCreateOutingRequest
import com.example.data.expense.ExpenseCurrencyCatalog
import com.example.data.expense.ExpenseDateUtils
import com.example.data.expense.ExpenseDraftItemInput
import com.example.data.expense.ExpenseItemSuggestion
import com.example.data.expense.ExpenseLineItem
import com.example.data.expense.ExpenseMeasurementType
import com.example.data.expense.ExpenseMoneyFormatter
import com.example.data.expense.ExpenseOuting
import com.example.data.expense.ExpensePlaceSummary
import com.example.data.expense.ExpenseRepository
import com.example.data.expense.ExpenseValidator
import com.example.data.expense.ExpenseYearMonth
import com.example.data.expense.MonthlyCurrencyTotal
import com.example.data.preferences.AppPreferencesRepository
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.util.UUID

data class ExpenseAddProductDialogState(
    val itemName: String = "",
    val priceInput: String = "",
    val measurementType: ExpenseMeasurementType = ExpenseMeasurementType.QUANTITY,
    val quantityInput: String = "1",
    val weightPresetLabel: String = "1 kg",
    val customWeightInput: String = "",
    val litrePresetLabel: String = "1 L",
    val customLitreInput: String = "",
    val category: String = ExpenseCategories.DEFAULT_CATEGORY,
    val subcategory: String = ExpenseCategories.DEFAULT_SUBCATEGORY,
    val comments: String = "",
    val errorMessage: String? = null
)

data class ExpenseComposerState(
    val name: String = "",
    val dateIso: String,
    val shopName: String = "",
    val linkedPlaceId: String? = null,
    val linkedPlaceName: String? = null,
    val currencyCode: String,
    val currencyMinorDigits: Int,
    val items: List<ExpenseDraftItemInput> = emptyList(),
    val addProductDialog: ExpenseAddProductDialogState? = null,
    val showSavedPlacePicker: Boolean = false,
    val showDatePicker: Boolean = false,
    val showDiscardConfirm: Boolean = false,
    val isSaving: Boolean = false,
    val errorMessage: String? = null
) {
    val totalMinorUnits: Long
        get() = items.sumOf { it.priceMinorUnits }

    val formattedRunningTotal: String
        get() = ExpenseMoneyFormatter.formatMinorUnits(
            minorUnits = totalMinorUnits,
            currencyCode = currencyCode,
            minorDigits = currencyMinorDigits
        )

    val hasUnsavedInput: Boolean
        get() = name.isNotBlank() || shopName.isNotBlank() || linkedPlaceId != null || items.isNotEmpty()
}

data class ExpenseDeleteItemConfirmState(
    val outingId: String,
    val itemId: String,
    val itemName: String
)

data class ExpenseWorkspaceUiState(
    val selectedMonth: ExpenseYearMonth = ExpenseDateUtils.currentYearMonth(),
    val defaultCurrencyCode: String = ExpenseCurrencyCatalog.DEFAULT_CODE,
    val allActiveOutings: List<ExpenseOuting> = emptyList(),
    val monthlyOutings: List<ExpenseOuting> = emptyList(),
    val monthlyTotals: List<MonthlyCurrencyTotal> = emptyList(),
    val archivedOutings: List<ExpenseOuting> = emptyList(),
    val pastShopNames: List<String> = emptyList(),
    val pastItemSuggestions: List<ExpenseItemSuggestion> = emptyList(),
    val savedPlaces: List<ExpensePlaceSummary> = emptyList(),
    val expandedOutingId: String? = null,
    val isSelectionMode: Boolean = false,
    val selectedOutingIds: Set<String> = emptySet(),
    val isBulkActionInFlight: Boolean = false,
    val composer: ExpenseComposerState? = null,
    val showCurrencyPicker: Boolean = false,
    val showArchivedDialog: Boolean = false,
    val deleteConfirmOuting: ExpenseOuting? = null,
    val deleteConfirmItem: ExpenseDeleteItemConfirmState? = null,
    val bulkDeleteConfirmIds: List<String> = emptyList(),
    val isLoading: Boolean = true
) {
    val selectedCount: Int get() = selectedOutingIds.size
    val tripCountThisMonth: Int get() = monthlyOutings.size
}

sealed class ExpenseUiEvent {
    data class ShowMessage(val message: String) : ExpenseUiEvent()
    data class ShowUndoDeleteOutingSnackbar(
        val outingId: String,
        val message: String
    ) : ExpenseUiEvent()
}

private data class ExpenseDataBundle(
    val activeOutings: List<ExpenseOuting>,
    val archivedOutings: List<ExpenseOuting>,
    val defaultCurrencyCode: String,
    val pastShops: List<String>,
    val pastItems: List<ExpenseItemSuggestion>,
    val savedPlaces: List<ExpensePlaceSummary>
)

class ExpenseViewModel @JvmOverloads constructor(
    application: Application,
    private val repository: ExpenseRepository = ExpenseRepository(
        expenseDao = AppDatabase.getInstance(application).expenseDao(),
        userPlaceDao = AppDatabase.getInstance(application).userPlaceDao(),
        preferencesRepository = AppPreferencesRepository(application)
    ),
    private val todayIsoProvider: () -> String = { ExpenseDateUtils.todayIso() }
) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(
        ExpenseWorkspaceUiState(
            selectedMonth = ExpenseDateUtils.yearMonthOf(todayIsoProvider())
                ?: ExpenseDateUtils.currentYearMonth()
        )
    )
    val uiState: StateFlow<ExpenseWorkspaceUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<ExpenseUiEvent>(extraBufferCapacity = 16)
    val events: SharedFlow<ExpenseUiEvent> = _events.asSharedFlow()

    init {
        viewModelScope.launch {
            val primaryFlow = combine(
                repository.observeActiveOutings(),
                repository.observeArchivedOutings(),
                repository.defaultCurrencyCodeFlow
            ) { active, archived, defaultCurrency ->
                Triple(active, archived, defaultCurrency)
            }
            val suggestionsFlow = combine(
                repository.observePastShopNames(),
                repository.observePastItemSuggestions(),
                repository.observeSavedPlaces()
            ) { shops, items, places ->
                Triple(shops, items, places)
            }

            combine(primaryFlow, suggestionsFlow) { primary, suggestions ->
                ExpenseDataBundle(
                    activeOutings = primary.first,
                    archivedOutings = primary.second,
                    defaultCurrencyCode = primary.third,
                    pastShops = suggestions.first,
                    pastItems = suggestions.second,
                    savedPlaces = suggestions.third
                )
            }.collectLatest { bundle ->
                val current = _uiState.value
                val monthly = filterOutingsForMonth(bundle.activeOutings, current.selectedMonth)
                val monthlyTotals = ExpenseMoneyFormatter.aggregateMonthlyTotals(
                    outings = monthly,
                    preferredCurrencyCode = bundle.defaultCurrencyCode
                )
                val activeIds = bundle.activeOutings.map { it.id }.toSet()
                val cleanedSelection = current.selectedOutingIds.intersect(activeIds)
                val keepSelection = current.isSelectionMode && cleanedSelection.isNotEmpty()
                val keepExpanded = current.expandedOutingId?.takeIf { it in activeIds }

                _uiState.value = current.copy(
                    defaultCurrencyCode = bundle.defaultCurrencyCode,
                    allActiveOutings = bundle.activeOutings,
                    monthlyOutings = monthly,
                    monthlyTotals = monthlyTotals,
                    archivedOutings = bundle.archivedOutings,
                    pastShopNames = bundle.pastShops,
                    pastItemSuggestions = bundle.pastItems,
                    savedPlaces = bundle.savedPlaces,
                    expandedOutingId = if (keepSelection) null else keepExpanded,
                    selectedOutingIds = cleanedSelection,
                    isSelectionMode = keepSelection,
                    isLoading = false
                )
            }
        }
    }

    private fun filterOutingsForMonth(
        outings: List<ExpenseOuting>,
        month: ExpenseYearMonth
    ): List<ExpenseOuting> = outings.filter { ExpenseDateUtils.yearMonthOf(it.dateIso) == month }

    // ---- Month Navigation ----

    fun previousMonth() {
        setSelectedMonth(_uiState.value.selectedMonth.minusMonths(1))
    }

    fun nextMonth() {
        setSelectedMonth(_uiState.value.selectedMonth.plusMonths(1))
    }

    fun setSelectedMonth(month: ExpenseYearMonth) {
        val current = _uiState.value
        val monthly = filterOutingsForMonth(current.allActiveOutings, month)
        val totals = ExpenseMoneyFormatter.aggregateMonthlyTotals(
            outings = monthly,
            preferredCurrencyCode = current.defaultCurrencyCode
        )
        _uiState.value = current.copy(
            selectedMonth = month,
            monthlyOutings = monthly,
            monthlyTotals = totals,
            expandedOutingId = null,
            isSelectionMode = false,
            selectedOutingIds = emptySet()
        )
    }

    // ---- Outing Expand & Multi-Select ----

    fun onOutingCardClick(outingId: String) {
        val current = _uiState.value
        if (current.isSelectionMode) {
            toggleOutingSelection(outingId)
            return
        }
        val nextExpanded = if (current.expandedOutingId == outingId) null else outingId
        _uiState.value = current.copy(expandedOutingId = nextExpanded)
    }

    fun onOutingCardLongClick(outingId: String) {
        val current = _uiState.value
        if (current.isBulkActionInFlight) return
        if (current.isSelectionMode) {
            toggleOutingSelection(outingId)
            return
        }
        if (current.allActiveOutings.none { it.id == outingId }) return
        _uiState.value = current.copy(
            isSelectionMode = true,
            selectedOutingIds = setOf(outingId),
            expandedOutingId = null
        )
    }

    fun toggleOutingSelection(outingId: String) {
        val current = _uiState.value
        if (current.isBulkActionInFlight) return
        val updated = if (outingId in current.selectedOutingIds) {
            current.selectedOutingIds - outingId
        } else {
            current.selectedOutingIds + outingId
        }
        _uiState.value = current.copy(
            isSelectionMode = updated.isNotEmpty(),
            selectedOutingIds = updated
        )
    }

    fun exitSelectionMode() {
        val current = _uiState.value
        if (!current.isSelectionMode && current.selectedOutingIds.isEmpty()) return
        _uiState.value = current.copy(
            isSelectionMode = false,
            selectedOutingIds = emptySet(),
            bulkDeleteConfirmIds = emptyList()
        )
    }

    fun collapseExpandedOuting() {
        if (_uiState.value.expandedOutingId != null) {
            _uiState.value = _uiState.value.copy(expandedOutingId = null)
        }
    }

    // ---- Currency Settings ----

    fun openCurrencyPicker() {
        _uiState.value = _uiState.value.copy(showCurrencyPicker = true)
    }

    fun dismissCurrencyPicker() {
        _uiState.value = _uiState.value.copy(showCurrencyPicker = false)
    }

    fun selectDefaultCurrency(code: String) {
        viewModelScope.launch {
            val result = repository.setDefaultCurrencyCode(code)
            _uiState.value = _uiState.value.copy(showCurrencyPicker = false)
            result.onSuccess { savedCode ->
                val info = ExpenseCurrencyCatalog.resolve(savedCode)
                _events.tryEmit(
                    ExpenseUiEvent.ShowMessage("Default currency set to ${info.code} (${info.symbol})")
                )
            }.onFailure { err ->
                _events.tryEmit(
                    ExpenseUiEvent.ShowMessage(err.message ?: "Could not update currency")
                )
            }
        }
    }

    // ---- Archive & Delete Outings / Items ----

    fun openArchivedDialog() {
        _uiState.value = _uiState.value.copy(showArchivedDialog = true)
    }

    fun dismissArchivedDialog() {
        _uiState.value = _uiState.value.copy(showArchivedDialog = false)
    }

    fun archiveOuting(outingId: String) {
        viewModelScope.launch {
            val result = repository.archiveOuting(outingId)
            result.onSuccess { archived ->
                if (archived) {
                    _events.tryEmit(ExpenseUiEvent.ShowMessage("Outing archived"))
                }
            }.onFailure {
                _events.tryEmit(ExpenseUiEvent.ShowMessage("Failed to archive outing"))
            }
        }
    }

    fun restoreArchivedOuting(outingId: String) {
        viewModelScope.launch {
            val result = repository.restoreArchivedOuting(outingId)
            result.onSuccess { restored ->
                if (restored) {
                    _events.tryEmit(ExpenseUiEvent.ShowMessage("Outing restored"))
                }
            }.onFailure {
                _events.tryEmit(ExpenseUiEvent.ShowMessage("Failed to restore outing"))
            }
        }
    }

    fun archiveSelectedOutings() {
        val current = _uiState.value
        val targets = current.selectedOutingIds.toList()
        if (targets.isEmpty() || current.isBulkActionInFlight) return
        _uiState.value = current.copy(isBulkActionInFlight = true)
        viewModelScope.launch {
            val result = repository.archiveOutings(targets)
            _uiState.value = _uiState.value.copy(
                isBulkActionInFlight = false,
                isSelectionMode = false,
                selectedOutingIds = emptySet()
            )
            val msg = when {
                result.hasPartialFailure ->
                    "Archived ${result.succeededCount} of ${result.requestedCount} outings"
                result.succeededCount == 1 -> "1 outing archived"
                result.succeededCount > 1 -> "${result.succeededCount} outings archived"
                else -> "No outings were archived"
            }
            _events.tryEmit(ExpenseUiEvent.ShowMessage(msg))
        }
    }

    fun requestDeleteOutingConfirmation(outing: ExpenseOuting) {
        _uiState.value = _uiState.value.copy(deleteConfirmOuting = outing)
    }

    fun dismissDeleteOutingConfirmation() {
        _uiState.value = _uiState.value.copy(deleteConfirmOuting = null)
    }

    fun confirmDeleteOuting() {
        val target = _uiState.value.deleteConfirmOuting ?: return
        _uiState.value = _uiState.value.copy(deleteConfirmOuting = null)
        viewModelScope.launch {
            val result = repository.softDeleteOuting(target.id)
            result.onSuccess { deleted ->
                if (deleted) {
                    _events.tryEmit(
                        ExpenseUiEvent.ShowUndoDeleteOutingSnackbar(
                            outingId = target.id,
                            message = "Outing deleted"
                        )
                    )
                }
            }.onFailure {
                _events.tryEmit(ExpenseUiEvent.ShowMessage("Failed to delete outing"))
            }
        }
    }

    fun undoDeleteOuting(outingId: String) {
        viewModelScope.launch {
            repository.restoreSoftDeletedOuting(outingId)
        }
    }

    fun requestBulkDeleteConfirmation() {
        val current = _uiState.value
        if (current.selectedOutingIds.isEmpty() || current.isBulkActionInFlight) return
        _uiState.value = current.copy(bulkDeleteConfirmIds = current.selectedOutingIds.toList())
    }

    fun dismissBulkDeleteConfirmation() {
        _uiState.value = _uiState.value.copy(bulkDeleteConfirmIds = emptyList())
    }

    fun confirmBulkDeleteOutings() {
        val current = _uiState.value
        val targets = current.bulkDeleteConfirmIds
        if (targets.isEmpty() || current.isBulkActionInFlight) return
        _uiState.value = current.copy(
            isBulkActionInFlight = true,
            bulkDeleteConfirmIds = emptyList()
        )
        viewModelScope.launch {
            val result = repository.softDeleteOutings(targets)
            _uiState.value = _uiState.value.copy(
                isBulkActionInFlight = false,
                isSelectionMode = false,
                selectedOutingIds = emptySet()
            )
            val msg = when {
                result.hasPartialFailure ->
                    "Deleted ${result.succeededCount} of ${result.requestedCount} outings"
                result.succeededCount == 1 -> "1 outing deleted"
                result.succeededCount > 1 -> "${result.succeededCount} outings deleted"
                else -> "No outings were deleted"
            }
            _events.tryEmit(ExpenseUiEvent.ShowMessage(msg))
        }
    }

    fun requestDeleteItemConfirmation(outingId: String, item: ExpenseLineItem) {
        _uiState.value = _uiState.value.copy(
            deleteConfirmItem = ExpenseDeleteItemConfirmState(
                outingId = outingId,
                itemId = item.id,
                itemName = item.itemName
            )
        )
    }

    fun dismissDeleteItemConfirmation() {
        _uiState.value = _uiState.value.copy(deleteConfirmItem = null)
    }

    fun confirmDeleteItem() {
        val target = _uiState.value.deleteConfirmItem ?: return
        _uiState.value = _uiState.value.copy(deleteConfirmItem = null)
        viewModelScope.launch {
            val result = repository.deleteLineItem(target.itemId)
            result.onSuccess { deleted ->
                if (deleted) {
                    _events.tryEmit(ExpenseUiEvent.ShowMessage("Item removed"))
                }
            }.onFailure {
                _events.tryEmit(ExpenseUiEvent.ShowMessage("Failed to remove item"))
            }
        }
    }

    // ---- New Outing Full-Screen Composer ----

    fun openNewOutingComposer() {
        val current = _uiState.value
        val currency = ExpenseCurrencyCatalog.resolve(current.defaultCurrencyCode)
        _uiState.value = current.copy(
            isSelectionMode = false,
            selectedOutingIds = emptySet(),
            composer = ExpenseComposerState(
                dateIso = todayIsoProvider(),
                currencyCode = currency.code,
                currencyMinorDigits = currency.minorDigits
            )
        )
    }

    fun requestCloseComposer() {
        val composer = _uiState.value.composer ?: return
        if (composer.isSaving) return
        if (composer.hasUnsavedInput) {
            _uiState.value = _uiState.value.copy(
                composer = composer.copy(showDiscardConfirm = true)
            )
        } else {
            _uiState.value = _uiState.value.copy(composer = null)
        }
    }

    fun dismissDiscardComposerDialog() {
        val composer = _uiState.value.composer ?: return
        _uiState.value = _uiState.value.copy(
            composer = composer.copy(showDiscardConfirm = false)
        )
    }

    fun confirmDiscardComposer() {
        _uiState.value = _uiState.value.copy(composer = null)
    }

    fun updateComposerName(name: String) {
        val composer = _uiState.value.composer ?: return
        _uiState.value = _uiState.value.copy(
            composer = composer.copy(
                name = name.take(ExpenseValidator.MAX_OUTING_NAME_LENGTH),
                errorMessage = null
            )
        )
    }

    fun updateComposerShop(shop: String) {
        val composer = _uiState.value.composer ?: return
        _uiState.value = _uiState.value.copy(
            composer = composer.copy(
                shopName = shop.take(ExpenseValidator.MAX_SHOP_NAME_LENGTH),
                errorMessage = null
            )
        )
    }

    fun openComposerDatePicker() {
        val composer = _uiState.value.composer ?: return
        _uiState.value = _uiState.value.copy(composer = composer.copy(showDatePicker = true))
    }

    fun dismissComposerDatePicker() {
        val composer = _uiState.value.composer ?: return
        _uiState.value = _uiState.value.copy(composer = composer.copy(showDatePicker = false))
    }

    fun selectComposerDateMillis(utcMillis: Long) {
        val dateIso = ExpenseDateUtils.utcMillisToIsoDate(utcMillis)
        updateComposerDateIso(dateIso)
    }

    fun updateComposerDateIso(dateIso: String) {
        val composer = _uiState.value.composer ?: return
        _uiState.value = _uiState.value.copy(
            composer = composer.copy(
                dateIso = dateIso,
                showDatePicker = false,
                errorMessage = null
            )
        )
    }

    fun openSavedPlacePicker() {
        val composer = _uiState.value.composer ?: return
        _uiState.value = _uiState.value.copy(composer = composer.copy(showSavedPlacePicker = true))
    }

    fun dismissSavedPlacePicker() {
        val composer = _uiState.value.composer ?: return
        _uiState.value = _uiState.value.copy(composer = composer.copy(showSavedPlacePicker = false))
    }

    fun selectSavedPlaceForOuting(place: ExpensePlaceSummary) {
        val composer = _uiState.value.composer ?: return
        val nextShop = composer.shopName.ifBlank { place.name }
        _uiState.value = _uiState.value.copy(
            composer = composer.copy(
                linkedPlaceId = place.id,
                linkedPlaceName = place.name,
                shopName = nextShop,
                showSavedPlacePicker = false,
                errorMessage = null
            )
        )
    }

    fun unlinkSavedPlaceForOuting() {
        val composer = _uiState.value.composer ?: return
        _uiState.value = _uiState.value.copy(
            composer = composer.copy(
                linkedPlaceId = null,
                linkedPlaceName = null
            )
        )
    }

    // ---- Add Product Dialog inside Composer ----

    fun openAddProductDialog() {
        val composer = _uiState.value.composer ?: return
        _uiState.value = _uiState.value.copy(
            composer = composer.copy(addProductDialog = ExpenseAddProductDialogState())
        )
    }

    fun dismissAddProductDialog() {
        val composer = _uiState.value.composer ?: return
        _uiState.value = _uiState.value.copy(
            composer = composer.copy(addProductDialog = null)
        )
    }

    fun updateAddProductDialog(transform: (ExpenseAddProductDialogState) -> ExpenseAddProductDialogState) {
        val composer = _uiState.value.composer ?: return
        val dialog = composer.addProductDialog ?: return
        _uiState.value = _uiState.value.copy(
            composer = composer.copy(
                addProductDialog = transform(dialog).copy(errorMessage = null)
            )
        )
    }

    fun applyItemSuggestion(suggestion: ExpenseItemSuggestion) {
        updateAddProductDialog { dialog ->
            val validCat = if (ExpenseCategories.categoriesMap.containsKey(suggestion.lastCategory)) {
                suggestion.lastCategory
            } else {
                dialog.category
            }
            val subcats = ExpenseCategories.subcategoriesFor(validCat)
            val validSub = if (suggestion.lastSubcategory in subcats) {
                suggestion.lastSubcategory
            } else {
                subcats.first()
            }
            dialog.copy(
                itemName = suggestion.itemName,
                category = validCat,
                subcategory = validSub
            )
        }
    }

    fun submitAddProductDialog() {
        val composer = _uiState.value.composer ?: return
        val dialog = composer.addProductDialog ?: return
        val validated = ExpenseValidator.validateDraftItem(
            itemName = dialog.itemName,
            priceInput = dialog.priceInput,
            currencyCode = composer.currencyCode,
            measurementType = dialog.measurementType,
            quantityInput = dialog.quantityInput,
            weightPresetLabel = dialog.weightPresetLabel,
            customWeightInput = dialog.customWeightInput,
            litrePresetLabel = dialog.litrePresetLabel,
            customLitreInput = dialog.customLitreInput,
            category = dialog.category,
            subcategory = dialog.subcategory,
            comments = dialog.comments,
            tempId = "draft_${UUID.randomUUID()}"
        )
        validated.onSuccess { draftItem ->
            _uiState.value = _uiState.value.copy(
                composer = composer.copy(
                    items = composer.items + draftItem,
                    addProductDialog = null,
                    errorMessage = null
                )
            )
        }.onFailure { err ->
            _uiState.value = _uiState.value.copy(
                composer = composer.copy(
                    addProductDialog = dialog.copy(
                        errorMessage = err.message ?: "Check item details"
                    )
                )
            )
        }
    }

    fun removeDraftItem(tempId: String) {
        val composer = _uiState.value.composer ?: return
        _uiState.value = _uiState.value.copy(
            composer = composer.copy(
                items = composer.items.filterNot { it.tempId == tempId }
            )
        )
    }

    fun saveComposerOuting() {
        val composer = _uiState.value.composer ?: return
        if (composer.isSaving) return
        _uiState.value = _uiState.value.copy(
            composer = composer.copy(isSaving = true, errorMessage = null)
        )
        viewModelScope.launch {
            val result = repository.createOuting(
                ExpenseCreateOutingRequest(
                    name = composer.name,
                    dateIso = composer.dateIso,
                    shopName = composer.shopName,
                    mapPlaceId = composer.linkedPlaceId,
                    currencyCode = composer.currencyCode,
                    items = composer.items
                )
            )
            result.onSuccess { saved ->
                val savedMonth = ExpenseDateUtils.yearMonthOf(saved.dateIso)
                val current = _uiState.value
                val nextMonth = savedMonth ?: current.selectedMonth
                val nextMonthly = filterOutingsForMonth(current.allActiveOutings, nextMonth)
                val nextTotals = ExpenseMoneyFormatter.aggregateMonthlyTotals(
                    outings = nextMonthly,
                    preferredCurrencyCode = current.defaultCurrencyCode
                )
                _uiState.value = current.copy(
                    selectedMonth = nextMonth,
                    monthlyOutings = nextMonthly,
                    monthlyTotals = nextTotals,
                    composer = null
                )
                _events.tryEmit(ExpenseUiEvent.ShowMessage("Outing saved"))
            }.onFailure { err ->
                val latestComposer = _uiState.value.composer ?: return@onFailure
                _uiState.value = _uiState.value.copy(
                    composer = latestComposer.copy(
                        isSaving = false,
                        errorMessage = err.message ?: "Could not save outing"
                    )
                )
            }
        }
    }

    // ---- Deterministic Back Stack ----

    fun handleBackPress(): Boolean {
        val state = _uiState.value
        val composer = state.composer
        if (composer != null) {
            when {
                composer.showDiscardConfirm -> dismissDiscardComposerDialog()
                composer.addProductDialog != null -> dismissAddProductDialog()
                composer.showSavedPlacePicker -> dismissSavedPlacePicker()
                composer.showDatePicker -> dismissComposerDatePicker()
                else -> requestCloseComposer()
            }
            return true
        }
        if (state.deleteConfirmItem != null) {
            dismissDeleteItemConfirmation()
            return true
        }
        if (state.deleteConfirmOuting != null) {
            dismissDeleteOutingConfirmation()
            return true
        }
        if (state.bulkDeleteConfirmIds.isNotEmpty()) {
            dismissBulkDeleteConfirmation()
            return true
        }
        if (state.showCurrencyPicker) {
            dismissCurrencyPicker()
            return true
        }
        if (state.showArchivedDialog) {
            dismissArchivedDialog()
            return true
        }
        if (state.isSelectionMode) {
            exitSelectionMode()
            return true
        }
        if (state.expandedOutingId != null) {
            collapseExpandedOuting()
            return true
        }
        return false
    }
}
