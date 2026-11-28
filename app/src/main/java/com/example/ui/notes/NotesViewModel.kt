package com.example.ui.notes

import android.app.Application
import android.content.Intent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.db.AppDatabase
import com.example.data.notes.NoteChecklistItem
import com.example.data.notes.NoteColor
import com.example.data.notes.NoteFormatting
import com.example.data.notes.NoteRecord
import com.example.data.notes.NoteSortOrder
import com.example.data.notes.NoteType
import com.example.data.notes.NotesRepository
import com.example.diagnostics.DiagnosticRepository
import com.example.diagnostics.LogSeverity
import com.example.ui.habits.HabitGridItem
import com.example.ui.habits.HabitsAddDialogStep
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.UUID

enum class NotesBottomTab(val label: String) {
    NOTES("Notes"),
    HABITS("Habits"),
    EXPENSE("Expense"),
    CALENDAR("Calendar")
}

data class NoteEditorSnapshot(
    val title: String,
    val body: String,
    val color: NoteColor,
    val items: List<NoteChecklistItem>
) {
    companion object {
        fun fromNote(note: NoteRecord): NoteEditorSnapshot = NoteEditorSnapshot(
            title = note.title,
            body = note.body,
            color = note.color,
            items = note.items.map { it.copy() }
        )
    }
}

data class NoteEditorUiState(
    val note: NoteRecord,
    val isEditing: Boolean,
    val isNewNoteSession: Boolean,
    val isPersistedInDb: Boolean,
    val baselineForExistingEdit: NoteEditorSnapshot? = null,
    val undoStack: List<NoteEditorSnapshot> = emptyList(),
    val redoStack: List<NoteEditorSnapshot> = emptyList(),
    val editRevision: Long = 0L,
    val showColorPicker: Boolean = false,
    val checklistDialogState: ChecklistItemDialogState? = null,
    val sessionId: Long = 0L
) {
    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()
    val canDiscardSessionChanges: Boolean
        get() = isNewNoteSession || (isEditing && baselineForExistingEdit != null &&
            NoteEditorSnapshot.fromNote(note) != baselineForExistingEdit)
}

data class ChecklistItemDialogState(
    val editingItemId: String? = null,
    val text: String = ""
) {
    val isEditExisting: Boolean get() = editingItemId != null
}

data class NotesWorkspaceUiState(
    val activeTab: NotesBottomTab = NotesBottomTab.NOTES,
    val allActiveNotes: List<NoteRecord> = emptyList(),
    val visibleNotes: List<NoteRecord> = emptyList(),
    val sortOrder: NoteSortOrder = NoteSortOrder.MODIFIED,
    val isSearchActive: Boolean = false,
    val searchQuery: String = "",
    val isSelectionMode: Boolean = false,
    val selectedNoteIds: Set<String> = emptySet(),
    val showAddChooser: Boolean = false,
    val showBulkColorPicker: Boolean = false,
    val editor: NoteEditorUiState? = null,
    val isLoading: Boolean = true,
    val habitGridItems: List<HabitGridItem> = emptyList(),
    val expandedCombinationHabitIds: Set<String> = emptySet(),
    val habitsAddDialogStep: HabitsAddDialogStep? = null
)

sealed class NotesUiEvent {
    data class ShowUndoDeleteSnackbar(
        val deletedIds: List<String>,
        val message: String
    ) : NotesUiEvent()

    data class ShowMessage(val message: String) : NotesUiEvent()
}

object NotesShareHelper {
    fun buildShareIntent(note: NoteRecord): Intent {
        return Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, NoteFormatting.formatShareSubject(note))
            putExtra(Intent.EXTRA_TEXT, NoteFormatting.formatShareBody(note))
        }
    }
}

private data class PendingNoteSave(
    val sessionId: Long,
    val note: NoteRecord,
    val revision: Long,
    val requiresPersist: Boolean
)

@OptIn(FlowPreview::class)
class NotesViewModel @JvmOverloads constructor(
    application: Application,
    private val repository: NotesRepository = NotesRepository(AppDatabase.getInstance(application).notesDao()),
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val autosaveDebounceMs: Long = 350L,
    persistenceDispatcher: CoroutineDispatcher = Dispatchers.IO
) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(NotesWorkspaceUiState())
    val uiState: StateFlow<NotesWorkspaceUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<NotesUiEvent>(extraBufferCapacity = 16)
    val events: SharedFlow<NotesUiEvent> = _events.asSharedFlow()

    private val saveMutex = Mutex()
    private val persistenceLock = Any()
    private val persistenceScope = CoroutineScope(SupervisorJob() + persistenceDispatcher)
    private val activePersistenceJobs = mutableSetOf<Job>()
    private val persistedRevisionBySession = mutableMapOf<Long, Long>()
    private val tombstonedNoteIds = mutableSetOf<String>()
    private var nextEditorSessionId: Long = 0L
    private var pendingDirtySave: PendingNoteSave? = null
    private var isViewModelCleared: Boolean = false
    private var clearDrainJob: Job? = null
    private var autosaveJob: Job? = null

    init {
        viewModelScope.launch {
            repository.observeActiveNotes().collectLatest { activeNotes ->
                val current = _uiState.value
                val activeIdSet = activeNotes.map { it.id }.toSet()
                val cleanedSelection = current.selectedNoteIds.intersect(activeIdSet)
                val keepSelectionMode = current.isSelectionMode && cleanedSelection.isNotEmpty()
                val nextVisible = computeVisibleNotes(
                    notes = activeNotes,
                    sortOrder = current.sortOrder,
                    searchQuery = current.searchQuery
                )
                _uiState.value = current.copy(
                    allActiveNotes = activeNotes,
                    visibleNotes = nextVisible,
                    selectedNoteIds = cleanedSelection,
                    isSelectionMode = keepSelectionMode,
                    showBulkColorPicker = if (keepSelectionMode) current.showBulkColorPicker else false,
                    isLoading = false
                )
            }
        }
    }

    private fun computeVisibleNotes(
        notes: List<NoteRecord>,
        sortOrder: NoteSortOrder,
        searchQuery: String
    ): List<NoteRecord> {
        val filtered = NoteFormatting.filterActiveNotes(notes, searchQuery)
        return NoteFormatting.sortNotes(filtered, sortOrder)
    }

    fun selectBottomTab(tab: NotesBottomTab) {
        _uiState.value = _uiState.value.copy(
            activeTab = tab,
            showAddChooser = false,
            habitsAddDialogStep = null
        )
    }

    fun toggleCombinationHabitExpanded(habitId: String) {
        val current = _uiState.value
        val updated = if (habitId in current.expandedCombinationHabitIds) {
            current.expandedCombinationHabitIds - habitId
        } else {
            current.expandedCombinationHabitIds + habitId
        }
        _uiState.value = current.copy(expandedCombinationHabitIds = updated)
    }

    fun openHabitsAddChooser() {
        _uiState.value = _uiState.value.copy(
            habitsAddDialogStep = HabitsAddDialogStep.CHOOSE_TYPE,
            showAddChooser = false
        )
    }

    fun selectHabitsAddChoice(step: HabitsAddDialogStep) {
        _uiState.value = _uiState.value.copy(
            habitsAddDialogStep = step,
            showAddChooser = false
        )
    }

    fun dismissHabitsAddDialog() {
        _uiState.value = _uiState.value.copy(habitsAddDialogStep = null)
    }

    fun openAddChooser() {
        _uiState.value = _uiState.value.copy(
            showAddChooser = true,
            habitsAddDialogStep = null,
            isSelectionMode = false,
            selectedNoteIds = emptySet(),
            showBulkColorPicker = false
        )
    }

    fun dismissAddChooser() {
        _uiState.value = _uiState.value.copy(showAddChooser = false)
    }

    fun toggleSearch(active: Boolean) {
        val current = _uiState.value
        val nextQuery = if (active) current.searchQuery else ""
        _uiState.value = current.copy(
            isSearchActive = active,
            searchQuery = nextQuery,
            visibleNotes = computeVisibleNotes(
                notes = current.allActiveNotes,
                sortOrder = current.sortOrder,
                searchQuery = nextQuery
            )
        )
    }

    fun updateSearchQuery(query: String) {
        val current = _uiState.value
        _uiState.value = current.copy(
            searchQuery = query,
            visibleNotes = computeVisibleNotes(
                notes = current.allActiveNotes,
                sortOrder = current.sortOrder,
                searchQuery = query
            )
        )
    }

    fun setSortOrder(sortOrder: NoteSortOrder) {
        val current = _uiState.value
        _uiState.value = current.copy(
            sortOrder = sortOrder,
            visibleNotes = computeVisibleNotes(
                notes = current.allActiveNotes,
                sortOrder = sortOrder,
                searchQuery = current.searchQuery
            )
        )
    }

    // ---- Multi-select actions ----

    fun enterSelectionMode(initialNoteId: String? = null) {
        val current = _uiState.value
        if (current.editor != null) return
        val activeIds = current.allActiveNotes.map { it.id }.toSet()
        val initialSelection = if (initialNoteId != null && activeIds.contains(initialNoteId)) {
            setOf(initialNoteId)
        } else {
            emptySet()
        }
        _uiState.value = current.copy(
            isSelectionMode = true,
            selectedNoteIds = initialSelection,
            showBulkColorPicker = false
        )
    }

    fun toggleNoteSelection(noteId: String) {
        val current = _uiState.value
        val updated = if (current.selectedNoteIds.contains(noteId)) {
            current.selectedNoteIds - noteId
        } else {
            current.selectedNoteIds + noteId
        }
        _uiState.value = current.copy(
            isSelectionMode = updated.isNotEmpty() || current.isSelectionMode,
            selectedNoteIds = updated
        )
    }

    fun selectAllVisibleNotes() {
        val current = _uiState.value
        val ids = current.visibleNotes.map { it.id }.toSet()
        _uiState.value = current.copy(
            isSelectionMode = true,
            selectedNoteIds = ids
        )
    }

    fun exitSelectionMode() {
        _uiState.value = _uiState.value.copy(
            isSelectionMode = false,
            selectedNoteIds = emptySet(),
            showBulkColorPicker = false
        )
    }

    fun openBulkColorPicker() {
        val current = _uiState.value
        if (current.selectedNoteIds.isEmpty()) return
        _uiState.value = current.copy(showBulkColorPicker = true)
    }

    fun dismissBulkColorPicker() {
        _uiState.value = _uiState.value.copy(showBulkColorPicker = false)
    }

    fun applyBulkColor(color: NoteColor) {
        val targetIds = _uiState.value.selectedNoteIds.toList()
        if (targetIds.isEmpty()) {
            dismissBulkColorPicker()
            return
        }
        viewModelScope.launch {
            repository.updateNotesColor(targetIds, color)
            _uiState.value = _uiState.value.copy(
                isSelectionMode = false,
                selectedNoteIds = emptySet(),
                showBulkColorPicker = false
            )
        }
    }

    fun deleteSelectedNotes() {
        val targetIds = _uiState.value.selectedNoteIds.toList()
        if (targetIds.isEmpty()) {
            exitSelectionMode()
            return
        }
        val targetSet = targetIds.toSet()
        synchronized(persistenceLock) {
            tombstonedNoteIds.addAll(targetSet)
            if (pendingDirtySave?.note?.id in targetSet) {
                pendingDirtySave = null
            }
        }
        enqueuePersistenceWork {
            val deletedCount = saveMutex.withLock {
                withContext(NonCancellable) {
                    repository.softDeleteNotes(targetIds)
                }
            }
            _uiState.value = _uiState.value.copy(
                isSelectionMode = false,
                selectedNoteIds = emptySet(),
                showBulkColorPicker = false
            )
            if (deletedCount > 0) {
                val msg = if (deletedCount == 1) "Note deleted" else "$deletedCount notes deleted"
                _events.tryEmit(NotesUiEvent.ShowUndoDeleteSnackbar(targetIds, msg))
            }
        }
    }

    fun restoreDeletedNotes(noteIds: List<String>) {
        if (noteIds.isEmpty()) return
        synchronized(persistenceLock) {
            tombstonedNoteIds.removeAll(noteIds.toSet())
        }
        enqueuePersistenceWork {
            saveMutex.withLock {
                withContext(NonCancellable) {
                    repository.restoreNotes(noteIds)
                }
            }
        }
    }

    // ---- Note opening & creation ----

    fun createNewNote(type: NoteType) {
        autosaveJob?.cancel()
        dispatchPendingSaveToPersistenceScope()

        val now = clock()
        val draft = NoteRecord(
            id = UUID.randomUUID().toString(),
            title = "",
            body = "",
            noteType = type,
            color = NoteColor.DEFAULT,
            isArchived = false,
            isDeleted = false,
            deletedAt = null,
            createdAt = now,
            modifiedAt = now,
            items = emptyList()
        )
        val newSessionId = synchronized(persistenceLock) {
            tombstonedNoteIds.remove(draft.id)
            ++nextEditorSessionId
        }
        _uiState.value = _uiState.value.copy(
            activeTab = NotesBottomTab.NOTES,
            showAddChooser = false,
            isSelectionMode = false,
            selectedNoteIds = emptySet(),
            showBulkColorPicker = false,
            editor = NoteEditorUiState(
                note = draft,
                isEditing = true,
                isNewNoteSession = true,
                isPersistedInDb = false,
                baselineForExistingEdit = null,
                undoStack = emptyList(),
                redoStack = emptyList(),
                editRevision = 0L,
                sessionId = newSessionId
            )
        )
    }

    fun openExistingNote(noteId: String) {
        autosaveJob?.cancel()
        val previousNoteId = _uiState.value.editor?.note?.id
        val flushJob = dispatchPendingSaveToPersistenceScope()
        viewModelScope.launch {
            flushJob?.join()
            val loaded = if (previousNoteId == noteId) {
                repository.getNoteById(noteId)
            } else {
                _uiState.value.allActiveNotes.firstOrNull { it.id == noteId }
                    ?: repository.getNoteById(noteId)
            } ?: return@launch

            val newSessionId = synchronized(persistenceLock) {
                tombstonedNoteIds.remove(loaded.id)
                ++nextEditorSessionId
            }
            _uiState.value = _uiState.value.copy(
                showAddChooser = false,
                isSelectionMode = false,
                selectedNoteIds = emptySet(),
                showBulkColorPicker = false,
                editor = NoteEditorUiState(
                    note = loaded,
                    isEditing = false,
                    isNewNoteSession = false,
                    isPersistedInDb = true,
                    baselineForExistingEdit = null,
                    undoStack = emptyList(),
                    redoStack = emptyList(),
                    editRevision = 0L,
                    sessionId = newSessionId
                )
            )
        }
    }

    fun enterEditMode() {
        val editor = _uiState.value.editor ?: return
        if (editor.isEditing) return
        _uiState.value = _uiState.value.copy(
            editor = editor.copy(
                isEditing = true,
                baselineForExistingEdit = NoteEditorSnapshot.fromNote(editor.note)
            )
        )
    }

    fun finishEditingToViewMode() {
        val editor = _uiState.value.editor ?: return
        if (!editor.isEditing) return
        viewModelScope.launch {
            val flushed = flushPendingEditorSave()
            val latest = _uiState.value.editor ?: return@launch
            if (latest.isNewNoteSession && !latest.note.hasAnyUserContent && !latest.isPersistedInDb) {
                // Nothing entered on a brand-new note: close cleanly without saving a blank note
                _uiState.value = _uiState.value.copy(editor = null)
                return@launch
            }
            if (flushed != null) {
                _uiState.value = _uiState.value.copy(
                    editor = latest.copy(
                        note = flushed,
                        isEditing = false,
                        isNewNoteSession = false,
                        isPersistedInDb = true,
                        baselineForExistingEdit = null
                    )
                )
            } else {
                _uiState.value = _uiState.value.copy(
                    editor = latest.copy(
                        isEditing = false,
                        baselineForExistingEdit = null
                    )
                )
            }
        }
    }

    suspend fun closeEditorSafely() {
        val editor = _uiState.value.editor ?: return
        autosaveJob?.cancel()
        val persisted = flushPendingEditorSave()
        val latest = _uiState.value.editor ?: editor
        if (latest.isNewNoteSession && !latest.note.hasAnyUserContent) {
            synchronized(persistenceLock) {
                tombstonedNoteIds.add(latest.note.id)
                if (pendingDirtySave?.note?.id == latest.note.id) {
                    pendingDirtySave = null
                }
            }
            if (latest.isPersistedInDb || persisted != null) {
                saveMutex.withLock {
                    withContext(NonCancellable) {
                        repository.discardNewUnsavedNote(latest.note.id)
                    }
                }
            }
        }
        _uiState.value = _uiState.value.copy(editor = null)
    }

    fun onEditorBackPressed() {
        viewModelScope.launch {
            closeEditorSafely()
        }
    }

    fun discardEditorChangesOrNewNote() {
        val editor = _uiState.value.editor ?: return
        autosaveJob?.cancel()
        if (editor.isNewNoteSession) {
            val noteId = editor.note.id
            synchronized(persistenceLock) {
                tombstonedNoteIds.add(noteId)
                if (pendingDirtySave?.note?.id == noteId) {
                    pendingDirtySave = null
                }
            }
            _uiState.value = _uiState.value.copy(editor = null)
            enqueuePersistenceWork {
                saveMutex.withLock {
                    withContext(NonCancellable) {
                        repository.discardNewUnsavedNote(noteId)
                    }
                }
            }
        } else {
            val baseline = editor.baselineForExistingEdit
            if (baseline != null) {
                val reverted = editor.note.copy(
                    title = baseline.title,
                    body = baseline.body,
                    color = baseline.color,
                    items = baseline.items
                )
                applySnapshotDirect(
                    note = reverted,
                    isEditing = false,
                    baseline = null,
                    clearHistory = true,
                    persistImmediately = true
                )
            } else {
                _uiState.value = _uiState.value.copy(
                    editor = editor.copy(isEditing = false)
                )
            }
        }
    }

    fun deleteOpenedNote() {
        val editor = _uiState.value.editor ?: return
        autosaveJob?.cancel()
        val id = editor.note.id
        val wasPersisted = !editor.isNewNoteSession || editor.isPersistedInDb || synchronized(persistenceLock) {
            (persistedRevisionBySession[editor.sessionId] ?: 0L) > 0L
        }
        synchronized(persistenceLock) {
            tombstonedNoteIds.add(id)
            if (pendingDirtySave?.note?.id == id) {
                pendingDirtySave = null
            }
        }
        _uiState.value = _uiState.value.copy(editor = null)
        enqueuePersistenceWork {
            if (!wasPersisted) {
                saveMutex.withLock {
                    withContext(NonCancellable) {
                        repository.discardNewUnsavedNote(id)
                    }
                }
                return@enqueuePersistenceWork
            }
            val deleted = saveMutex.withLock {
                withContext(NonCancellable) {
                    repository.softDeleteNotes(listOf(id))
                }
            }
            if (deleted > 0) {
                _events.tryEmit(NotesUiEvent.ShowUndoDeleteSnackbar(listOf(id), "Note deleted"))
            }
        }
    }

    // ---- Editor mutations & Undo/Redo ----

    private fun applyNoteMutation(
        recordUndo: Boolean = true,
        persistImmediately: Boolean = false,
        transform: (NoteRecord) -> NoteRecord
    ) {
        val editor = _uiState.value.editor ?: return
        val beforeSnapshot = NoteEditorSnapshot.fromNote(editor.note)
        val now = clock()
        val mutatedRaw = transform(editor.note)
        val normalized = mutatedRaw.copy(
            modifiedAt = now.coerceAtLeast(editor.note.modifiedAt)
        )
        val afterSnapshot = NoteEditorSnapshot.fromNote(normalized)
        if (beforeSnapshot == afterSnapshot) return

        val nextUndo = if (recordUndo) {
            (editor.undoStack + beforeSnapshot).takeLast(MAX_UNDO_HISTORY)
        } else {
            editor.undoStack
        }
        val nextRedo = if (recordUndo) emptyList() else editor.redoStack
        val nextRevision = editor.editRevision + 1L

        val updatedEditor = editor.copy(
            note = normalized,
            undoStack = nextUndo,
            redoStack = nextRedo,
            editRevision = nextRevision
        )
        _uiState.value = _uiState.value.copy(editor = updatedEditor)
        recordPendingDirtySave(updatedEditor)

        if (persistImmediately) {
            autosaveJob?.cancel()
            dispatchPendingSaveToPersistenceScope(targetSessionId = updatedEditor.sessionId)
        } else {
            scheduleDebouncedAutosave(updatedEditor.sessionId)
        }
    }

    private fun applySnapshotDirect(
        note: NoteRecord,
        isEditing: Boolean,
        baseline: NoteEditorSnapshot?,
        clearHistory: Boolean,
        persistImmediately: Boolean,
        undoStack: List<NoteEditorSnapshot> = emptyList(),
        redoStack: List<NoteEditorSnapshot> = emptyList()
    ) {
        val editor = _uiState.value.editor ?: return
        val nextRevision = editor.editRevision + 1L
        val updatedEditor = editor.copy(
            note = note.copy(modifiedAt = clock().coerceAtLeast(note.modifiedAt)),
            isEditing = isEditing,
            baselineForExistingEdit = baseline,
            undoStack = if (clearHistory) emptyList() else undoStack,
            redoStack = if (clearHistory) emptyList() else redoStack,
            editRevision = nextRevision
        )
        _uiState.value = _uiState.value.copy(editor = updatedEditor)
        recordPendingDirtySave(updatedEditor)

        if (persistImmediately) {
            autosaveJob?.cancel()
            dispatchPendingSaveToPersistenceScope(targetSessionId = updatedEditor.sessionId)
        } else {
            scheduleDebouncedAutosave(updatedEditor.sessionId)
        }
    }

    fun updateEditorTitle(newTitle: String) {
        applyNoteMutation { note ->
            note.copy(title = newTitle)
        }
    }

    fun updateEditorBody(newBody: String) {
        applyNoteMutation { note ->
            note.copy(body = newBody)
        }
    }

    fun openEditorColorPicker() {
        val editor = _uiState.value.editor ?: return
        _uiState.value = _uiState.value.copy(
            editor = editor.copy(showColorPicker = true)
        )
    }

    fun dismissEditorColorPicker() {
        val editor = _uiState.value.editor ?: return
        _uiState.value = _uiState.value.copy(
            editor = editor.copy(showColorPicker = false)
        )
    }

    fun updateEditorColor(color: NoteColor) {
        val editor = _uiState.value.editor ?: return
        _uiState.value = _uiState.value.copy(
            editor = editor.copy(showColorPicker = false)
        )
        applyNoteMutation(
            recordUndo = true,
            persistImmediately = editor.isPersistedInDb || editor.note.hasAnyUserContent
        ) { note ->
            note.copy(color = color)
        }
    }

    fun undoEditorChange() {
        val editor = _uiState.value.editor ?: return
        if (editor.undoStack.isEmpty()) return
        val target = editor.undoStack.last()
        val currentSnapshot = NoteEditorSnapshot.fromNote(editor.note)
        val restoredNote = editor.note.copy(
            title = target.title,
            body = target.body,
            color = target.color,
            items = target.items.mapIndexed { idx, item -> item.copy(sortOrder = idx) }
        )
        applySnapshotDirect(
            note = restoredNote,
            isEditing = editor.isEditing,
            baseline = editor.baselineForExistingEdit,
            clearHistory = false,
            persistImmediately = true,
            undoStack = editor.undoStack.dropLast(1),
            redoStack = (editor.redoStack + currentSnapshot).takeLast(MAX_UNDO_HISTORY)
        )
    }

    fun redoEditorChange() {
        val editor = _uiState.value.editor ?: return
        if (editor.redoStack.isEmpty()) return
        val target = editor.redoStack.last()
        val currentSnapshot = NoteEditorSnapshot.fromNote(editor.note)
        val restoredNote = editor.note.copy(
            title = target.title,
            body = target.body,
            color = target.color,
            items = target.items.mapIndexed { idx, item -> item.copy(sortOrder = idx) }
        )
        applySnapshotDirect(
            note = restoredNote,
            isEditing = editor.isEditing,
            baseline = editor.baselineForExistingEdit,
            clearHistory = false,
            persistImmediately = true,
            undoStack = (editor.undoStack + currentSnapshot).takeLast(MAX_UNDO_HISTORY),
            redoStack = editor.redoStack.dropLast(1)
        )
    }

    // ---- Checklist interactions ----

    fun toggleChecklistItemInViewOrEdit(itemId: String) {
        val editor = _uiState.value.editor ?: return
        if (editor.note.noteType != NoteType.CHECKLIST) return
        applyNoteMutation(
            recordUndo = true,
            persistImmediately = true
        ) { note ->
            val updatedItems = note.items.map { item ->
                if (item.id == itemId) {
                    item.copy(isChecked = !item.isChecked, updatedAt = clock())
                } else {
                    item
                }
            }
            note.copy(items = updatedItems)
        }
    }

    fun openAddChecklistItemDialog() {
        val editor = _uiState.value.editor ?: return
        _uiState.value = _uiState.value.copy(
            editor = editor.copy(
                checklistDialogState = ChecklistItemDialogState(editingItemId = null, text = "")
            )
        )
    }

    fun openEditChecklistItemDialog(item: NoteChecklistItem) {
        val editor = _uiState.value.editor ?: return
        _uiState.value = _uiState.value.copy(
            editor = editor.copy(
                checklistDialogState = ChecklistItemDialogState(
                    editingItemId = item.id,
                    text = item.text
                )
            )
        )
    }

    fun updateChecklistDialogText(text: String) {
        val editor = _uiState.value.editor ?: return
        val dialog = editor.checklistDialogState ?: return
        _uiState.value = _uiState.value.copy(
            editor = editor.copy(checklistDialogState = dialog.copy(text = text))
        )
    }

    /**
     * ColorNote-style NEXT action:
     * Saves the current non-empty item, clears the dialog text, and keeps the dialog open.
     * Prevents blank duplicate items.
     */
    fun confirmChecklistDialogNext() {
        val editor = _uiState.value.editor ?: return
        val dialog = editor.checklistDialogState ?: return
        val trimmed = dialog.text.trim()
        if (trimmed.isEmpty()) return

        commitChecklistItemFromDialog(editingItemId = null, itemText = trimmed)
        val latestEditor = _uiState.value.editor ?: return
        _uiState.value = _uiState.value.copy(
            editor = latestEditor.copy(
                checklistDialogState = ChecklistItemDialogState(editingItemId = null, text = "")
            )
        )
    }

    /**
     * ColorNote-style OK action:
     * Saves the current non-empty item (or edits existing item) and closes the dialog.
     * If adding and text is blank (e.g., closing after NEXT entries), closes safely without adding blank item.
     */
    fun confirmChecklistDialogOk() {
        val editor = _uiState.value.editor ?: return
        val dialog = editor.checklistDialogState ?: return
        val trimmed = dialog.text.trim()
        if (trimmed.isNotEmpty()) {
            commitChecklistItemFromDialog(editingItemId = dialog.editingItemId, itemText = trimmed)
        }
        val latestEditor = _uiState.value.editor ?: return
        _uiState.value = _uiState.value.copy(
            editor = latestEditor.copy(checklistDialogState = null)
        )
    }

    /**
     * ColorNote-style CANCEL action:
     * Discards ONLY the unsaved text currently in the dialog and closes it.
     * Never undoes items previously saved via NEXT.
     */
    fun cancelChecklistDialog() {
        val editor = _uiState.value.editor ?: return
        _uiState.value = _uiState.value.copy(
            editor = editor.copy(checklistDialogState = null)
        )
    }

    private fun commitChecklistItemFromDialog(editingItemId: String?, itemText: String) {
        val now = clock()
        applyNoteMutation(
            recordUndo = true,
            persistImmediately = true
        ) { note ->
            val nextItems = if (editingItemId == null) {
                val nextOrder = (note.items.maxOfOrNull { it.sortOrder } ?: -1) + 1
                note.items + NoteChecklistItem(
                    id = UUID.randomUUID().toString(),
                    noteId = note.id,
                    text = itemText,
                    isChecked = false,
                    sortOrder = nextOrder,
                    createdAt = now,
                    updatedAt = now
                )
            } else {
                note.items.map { item ->
                    if (item.id == editingItemId) {
                        item.copy(text = itemText, updatedAt = now)
                    } else {
                        item
                    }
                }
            }
            note.copy(items = nextItems)
        }
    }

    fun deleteChecklistItem(itemId: String) {
        applyNoteMutation(
            recordUndo = true,
            persistImmediately = true
        ) { note ->
            val remaining = note.items
                .filterNot { it.id == itemId }
                .mapIndexed { index, item -> item.copy(sortOrder = index) }
            note.copy(items = remaining)
        }
    }

    fun buildShareIntentForOpenedNote(): Intent? {
        val editor = _uiState.value.editor ?: return null
        return NotesShareHelper.buildShareIntent(editor.note)
    }

    // ---- Serialized autosave & flush ----

    private fun recordPendingDirtySave(editor: NoteEditorUiState) {
        synchronized(persistenceLock) {
            if (isViewModelCleared || tombstonedNoteIds.contains(editor.note.id)) return
            pendingDirtySave = PendingNoteSave(
                sessionId = editor.sessionId,
                note = editor.note,
                revision = editor.editRevision,
                requiresPersist = editor.isPersistedInDb || editor.note.hasAnyUserContent
            )
        }
    }

    private fun takePendingDirtySave(targetSessionId: Long? = null): PendingNoteSave? {
        return synchronized(persistenceLock) {
            val current = pendingDirtySave ?: return@synchronized null
            if (targetSessionId != null && current.sessionId != targetSessionId) {
                return@synchronized null
            }
            pendingDirtySave = null
            if (!current.requiresPersist || tombstonedNoteIds.contains(current.note.id)) {
                return@synchronized null
            }
            val persistedRev = persistedRevisionBySession[current.sessionId] ?: 0L
            if (current.revision <= persistedRev) {
                return@synchronized null
            }
            current
        }
    }

    private fun enqueuePersistenceWork(block: suspend () -> Unit): Job? {
        synchronized(persistenceLock) {
            if (isViewModelCleared) return null
            val job = persistenceScope.launch {
                try {
                    block()
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    DiagnosticRepository.log(
                        severity = LogSeverity.ERROR,
                        source = "NotesViewModel",
                        description = "Background note persistence task failed (${t::class.java.simpleName})"
                    )
                }
            }
            activePersistenceJobs.add(job)
            job.invokeOnCompletion {
                synchronized(persistenceLock) {
                    activePersistenceJobs.remove(job)
                }
            }
            return job
        }
    }

    private fun dispatchPendingSaveToPersistenceScope(targetSessionId: Long? = null): Job? {
        synchronized(persistenceLock) {
            if (isViewModelCleared) return null
            val current = pendingDirtySave ?: return null
            if (targetSessionId != null && current.sessionId != targetSessionId) {
                return null
            }
            pendingDirtySave = null
            if (!current.requiresPersist || tombstonedNoteIds.contains(current.note.id)) {
                return null
            }
            val persistedRev = persistedRevisionBySession[current.sessionId] ?: 0L
            if (current.revision <= persistedRev) {
                return null
            }
            val job = persistenceScope.launch {
                try {
                    persistSnapshotLocked(current)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    DiagnosticRepository.log(
                        severity = LogSeverity.ERROR,
                        source = "NotesViewModel",
                        description = "Background note autosave failed (${t::class.java.simpleName})"
                    )
                }
            }
            activePersistenceJobs.add(job)
            job.invokeOnCompletion {
                synchronized(persistenceLock) {
                    activePersistenceJobs.remove(job)
                }
            }
            return job
        }
    }

    private fun scheduleDebouncedAutosave(sessionId: Long) {
        autosaveJob?.cancel()
        autosaveJob = viewModelScope.launch {
            delay(autosaveDebounceMs)
            dispatchPendingSaveToPersistenceScope(targetSessionId = sessionId)
        }
    }

    /**
     * Triggers an immediate non-blocking flush of any pending debounced note edit onto the
     * ViewModel's dedicated persistence scope (safe to call from lifecycle ON_STOP hooks).
     */
    fun flushPendingSaveAsync() {
        autosaveJob?.cancel()
        dispatchPendingSaveToPersistenceScope()
    }

    /**
     * Serializes database writes through [saveMutex] using an immutable [PendingNoteSave] snapshot
     * keyed by editor session ID so note switches, deletions, or ViewModel destruction can never
     * cross-contaminate notes or resurrect deleted/discarded entries.
     */
    private suspend fun persistSnapshotLocked(snapshot: PendingNoteSave): NoteRecord? {
        return saveMutex.withLock {
            val shouldSkip = synchronized(persistenceLock) {
                if (!snapshot.requiresPersist || tombstonedNoteIds.contains(snapshot.note.id)) {
                    true
                } else {
                    val persistedRev = persistedRevisionBySession[snapshot.sessionId] ?: 0L
                    snapshot.revision <= persistedRev
                }
            }
            if (shouldSkip) return@withLock null

            val saved = withContext(NonCancellable) {
                repository.saveNote(snapshot.note)
            }
            synchronized(persistenceLock) {
                val prev = persistedRevisionBySession[snapshot.sessionId] ?: 0L
                persistedRevisionBySession[snapshot.sessionId] = maxOf(prev, snapshot.revision)
            }

            val afterSaveEditor = _uiState.value.editor
            if (afterSaveEditor != null &&
                afterSaveEditor.sessionId == snapshot.sessionId &&
                afterSaveEditor.note.id == saved.id
            ) {
                val updatedNote = if (afterSaveEditor.editRevision == snapshot.revision) {
                    saved
                } else {
                    afterSaveEditor.note
                }
                _uiState.value = _uiState.value.copy(
                    editor = afterSaveEditor.copy(
                        note = updatedNote,
                        isPersistedInDb = true
                    )
                )
            }
            saved
        }
    }

    /**
     * Flushes any pending edit for the currently opened note synchronously (suspending) under [saveMutex].
     */
    suspend fun flushPendingEditorSave(): NoteRecord? {
        autosaveJob?.cancel()
        val currentEditor = _uiState.value.editor
        val pending = takePendingDirtySave(targetSessionId = currentEditor?.sessionId)
            ?: currentEditor?.let { editor ->
                val persistedRev = synchronized(persistenceLock) {
                    persistedRevisionBySession[editor.sessionId] ?: 0L
                }
                val isTombstoned = synchronized(persistenceLock) {
                    tombstonedNoteIds.contains(editor.note.id)
                }
                val shouldPersist = editor.isPersistedInDb || editor.note.hasAnyUserContent
                if (!shouldPersist || isTombstoned) {
                    null
                } else if (editor.isPersistedInDb && editor.editRevision <= persistedRev) {
                    return saveMutex.withLock { editor.note }
                } else {
                    PendingNoteSave(
                        sessionId = editor.sessionId,
                        note = editor.note,
                        revision = editor.editRevision,
                        requiresPersist = shouldPersist
                    )
                }
            }
        if (pending != null) {
            return persistSnapshotLocked(pending)
        }
        return saveMutex.withLock {
            val latest = _uiState.value.editor ?: return@withLock null
            if (latest.isPersistedInDb) latest.note else null
        }
    }

    internal suspend fun awaitPendingPersistenceForTesting() {
        val jobsToJoin = synchronized(persistenceLock) {
            buildList {
                addAll(activePersistenceJobs)
                clearDrainJob?.let { add(it) }
            }
        }
        jobsToJoin.forEach { it.join() }
    }

    override fun onCleared() {
        autosaveJob?.cancel()
        val snapshotToFlush: PendingNoteSave?
        val priorJobs: List<Job>
        synchronized(persistenceLock) {
            if (isViewModelCleared) {
                super.onCleared()
                return
            }
            isViewModelCleared = true
            val current = pendingDirtySave
            pendingDirtySave = null
            snapshotToFlush = if (current != null &&
                current.requiresPersist &&
                !tombstonedNoteIds.contains(current.note.id) &&
                current.revision > (persistedRevisionBySession[current.sessionId] ?: 0L)
            ) {
                current
            } else {
                null
            }
            priorJobs = activePersistenceJobs.toList()
        }

        if (snapshotToFlush == null && priorJobs.isEmpty()) {
            persistenceScope.cancel()
        } else {
            val drainJob = persistenceScope.launch {
                try {
                    priorJobs.forEach { it.join() }
                    if (snapshotToFlush != null) {
                        persistSnapshotLocked(snapshotToFlush)
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    DiagnosticRepository.log(
                        severity = LogSeverity.ERROR,
                        source = "NotesViewModel",
                        description = "Lifecycle clear note flush failed (${t::class.java.simpleName})"
                    )
                } finally {
                    persistenceScope.cancel()
                }
            }
            synchronized(persistenceLock) {
                clearDrainJob = drainJob
            }
        }
        super.onCleared()
    }

    companion object {
        private const val MAX_UNDO_HISTORY = 100
    }
}
