package com.example.ui.notes

import android.app.Application
import android.content.Intent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.db.AppDatabase
import com.example.data.notes.ChecklistInsertPosition
import com.example.data.notes.NoteChecklistItem
import com.example.data.notes.NoteColor
import com.example.data.notes.NoteFormatting
import com.example.data.notes.NoteRecord
import com.example.data.notes.NoteSortOrder
import com.example.data.notes.NoteType
import com.example.data.notes.NotesRepository
import com.example.diagnostics.DiagnosticRepository
import com.example.diagnostics.LogSeverity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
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
    val text: String = "",
    val maxLength: Int = NoteFormatting.MAX_CHECKLIST_ITEM_LENGTH,
    val insertPosition: ChecklistInsertPosition = ChecklistInsertPosition.BOTTOM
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
    val isLoading: Boolean = true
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

private sealed interface PersistenceOp {
    val completion: CompletableDeferred<Unit>

    class SaveSnapshot(
        var snapshot: PendingNoteSave,
        var propagateFailure: Boolean = false,
        override val completion: CompletableDeferred<Unit> = CompletableDeferred()
    ) : PersistenceOp

    class CustomWork(
        val block: suspend () -> Unit,
        override val completion: CompletableDeferred<Unit> = CompletableDeferred()
    ) : PersistenceOp
}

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
    private val persistenceQueue = ArrayDeque<PersistenceOp>()
    private var workerJob: Job? = null
    private val latestRecordedRevisionBySession = mutableMapOf<Long, Long>()
    private val persistedRevisionBySession = mutableMapOf<Long, Long>()
    private val lastPersistedNoteBySession = mutableMapOf<Long, NoteRecord>()
    private val tombstonedNoteIds = mutableSetOf<String>()
    private var nextEditorSessionId: Long = 0L
    private var pendingDirtySave: PendingNoteSave? = null
    private var isViewModelCleared: Boolean = false
    private var clearDrainJob: Job? = null
    private var autosaveJob: Job? = null
    private var openNoteJob: Job? = null
    private var editorTransitionJob: Job? = null

    @Volatile
    internal var onBeforeRepositorySaveForTesting: (suspend (sessionId: Long, revision: Long, note: NoteRecord) -> Unit)? = null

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
            showAddChooser = false
        )
    }

    fun openAddChooser() {
        _uiState.value = _uiState.value.copy(
            showAddChooser = true,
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
            removeQueuedSavesForNotesLocked(targetSet)
        }
        enqueuePersistenceWork {
            val deletedCount = saveMutex.withLock {
                withContext(NonCancellable) {
                    repository.softDeleteNotes(targetIds)
                }
            }
            _uiState.update { current ->
                current.copy(
                    isSelectionMode = false,
                    selectedNoteIds = emptySet(),
                    showBulkColorPicker = false
                )
            }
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
        editorTransitionJob?.cancel()
        openNoteJob?.cancel()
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
        editorTransitionJob?.cancel()
        openNoteJob?.cancel()
        autosaveJob?.cancel()
        val previousNoteId = _uiState.value.editor?.note?.id
        val flushDeferred = dispatchPendingSaveOrBarrier()
        openNoteJob = viewModelScope.launch {
            flushDeferred?.await()
            val loaded = if (previousNoteId == noteId) {
                repository.getNoteById(noteId)
            } else {
                _uiState.value.allActiveNotes.firstOrNull { it.id == noteId }
                    ?: repository.getNoteById(noteId)
            } ?: return@launch

            val newSessionId = synchronized(persistenceLock) {
                tombstonedNoteIds.remove(loaded.id)
                val sid = ++nextEditorSessionId
                lastPersistedNoteBySession[sid] = loaded
                sid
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
        if (editorTransitionJob?.isActive == true) return
        val expectedSessionId = editor.sessionId
        editorTransitionJob = viewModelScope.launch {
            val flushed = flushPendingEditorSave()
            val latest = _uiState.value.editor ?: return@launch
            if (latest.sessionId != expectedSessionId) return@launch
            if (latest.isNewNoteSession && !latest.note.hasAnyUserContent) {
                // Blank or erased brand-new draft: discard cleanly without leaving a blank note row
                closeEditorSafely()
                return@launch
            }
            if (flushed != null) {
                _uiState.value = _uiState.value.copy(
                    editor = latest.copy(
                        note = flushed,
                        isEditing = false,
                        isNewNoteSession = false,
                        isPersistedInDb = true,
                        baselineForExistingEdit = null,
                        showColorPicker = false,
                        checklistDialogState = null
                    )
                )
            } else {
                _uiState.value = _uiState.value.copy(
                    editor = latest.copy(
                        isEditing = false,
                        baselineForExistingEdit = null,
                        showColorPicker = false,
                        checklistDialogState = null
                    )
                )
            }
        }
    }

    suspend fun closeEditorSafely() {
        openNoteJob?.cancel()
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
                removeQueuedSavesForNotesLocked(setOf(latest.note.id))
            }
            if (latest.isPersistedInDb || persisted != null) {
                val discardCompletion = enqueuePersistenceWork {
                    saveMutex.withLock {
                        withContext(NonCancellable) {
                            repository.discardNewUnsavedNote(latest.note.id)
                        }
                    }
                }
                discardCompletion?.await()
            }
        }
        _uiState.value = _uiState.value.copy(editor = null)
    }

    fun onEditorBackPressed() {
        val editor = _uiState.value.editor ?: return
        when {
            editor.checklistDialogState != null -> cancelChecklistDialog()
            editor.showColorPicker -> dismissEditorColorPicker()
            editor.isEditing -> finishEditingToViewMode()
            else -> {
                if (editorTransitionJob?.isActive == true) return
                editorTransitionJob = viewModelScope.launch {
                    closeEditorSafely()
                }
            }
        }
    }

    fun discardEditorChangesOrNewNote() {
        editorTransitionJob?.cancel()
        openNoteJob?.cancel()
        val editor = _uiState.value.editor ?: return
        autosaveJob?.cancel()
        if (editor.isNewNoteSession) {
            val noteId = editor.note.id
            synchronized(persistenceLock) {
                tombstonedNoteIds.add(noteId)
                if (pendingDirtySave?.note?.id == noteId) {
                    pendingDirtySave = null
                }
                removeQueuedSavesForNotesLocked(setOf(noteId))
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
        editorTransitionJob?.cancel()
        openNoteJob?.cancel()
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
            removeQueuedSavesForNotesLocked(setOf(id))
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

    fun openAddChecklistItemDialog(
        insertPosition: ChecklistInsertPosition = ChecklistInsertPosition.BOTTOM
    ) {
        val editor = _uiState.value.editor ?: return
        _uiState.value = _uiState.value.copy(
            editor = editor.copy(
                checklistDialogState = ChecklistItemDialogState(
                    editingItemId = null,
                    text = "",
                    maxLength = NoteFormatting.MAX_CHECKLIST_ITEM_LENGTH,
                    insertPosition = insertPosition
                )
            )
        )
    }

    fun openEditChecklistItemDialog(item: NoteChecklistItem) {
        val editor = _uiState.value.editor ?: return
        val maxLen = maxOf(NoteFormatting.MAX_CHECKLIST_ITEM_LENGTH, item.text.length)
        _uiState.value = _uiState.value.copy(
            editor = editor.copy(
                checklistDialogState = ChecklistItemDialogState(
                    editingItemId = item.id,
                    text = item.text,
                    maxLength = maxLen
                )
            )
        )
    }

    fun updateChecklistDialogText(text: String) {
        val editor = _uiState.value.editor ?: return
        val dialog = editor.checklistDialogState ?: return
        val clamped = NoteFormatting.clampChecklistItemInput(text, dialog.text)
        _uiState.value = _uiState.value.copy(
            editor = editor.copy(
                checklistDialogState = dialog.copy(
                    text = clamped,
                    maxLength = maxOf(NoteFormatting.MAX_CHECKLIST_ITEM_LENGTH, clamped.length)
                )
            )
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
        val trimmed = NoteFormatting.clampChecklistItemInput(dialog.text.trim(), "").trim()
        if (trimmed.isEmpty()) return

        commitChecklistItemFromDialog(
            editingItemId = null,
            itemText = trimmed,
            insertPosition = dialog.insertPosition
        )
        val latestEditor = _uiState.value.editor ?: return
        _uiState.value = _uiState.value.copy(
            editor = latestEditor.copy(
                checklistDialogState = ChecklistItemDialogState(
                    editingItemId = null,
                    text = "",
                    maxLength = NoteFormatting.MAX_CHECKLIST_ITEM_LENGTH,
                    insertPosition = dialog.insertPosition
                )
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
        val previousItemText = if (dialog.editingItemId != null) {
            editor.note.items.firstOrNull { it.id == dialog.editingItemId }?.text ?: ""
        } else {
            ""
        }
        val trimmed = NoteFormatting.clampChecklistItemInput(dialog.text.trim(), previousItemText).trim()
        if (trimmed.isNotEmpty()) {
            commitChecklistItemFromDialog(
                editingItemId = dialog.editingItemId,
                itemText = trimmed,
                insertPosition = dialog.insertPosition
            )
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

    private fun commitChecklistItemFromDialog(
        editingItemId: String?,
        itemText: String,
        insertPosition: ChecklistInsertPosition = ChecklistInsertPosition.BOTTOM
    ) {
        val editor = _uiState.value.editor ?: return
        val previousText = if (editingItemId != null) {
            editor.note.items.firstOrNull { it.id == editingItemId }?.text ?: ""
        } else {
            ""
        }
        val boundedText = NoteFormatting.clampChecklistItemInput(itemText.trim(), previousText).trim()
        if (boundedText.isEmpty()) return
        val now = clock()
        applyNoteMutation(
            recordUndo = true,
            persistImmediately = true
        ) { note ->
            val nextItems = if (editingItemId == null) {
                val sortedExisting = note.items.sortedBy { it.sortOrder }
                val newItem = NoteChecklistItem(
                    id = UUID.randomUUID().toString(),
                    noteId = note.id,
                    text = boundedText,
                    isChecked = false,
                    sortOrder = 0,
                    createdAt = now,
                    updatedAt = now
                )
                val combined = when (insertPosition) {
                    ChecklistInsertPosition.TOP -> listOf(newItem) + sortedExisting
                    ChecklistInsertPosition.BOTTOM -> sortedExisting + newItem
                }
                combined.mapIndexed { index, item ->
                    if (item.sortOrder != index) {
                        item.copy(sortOrder = index)
                    } else {
                        item
                    }
                }
            } else {
                note.items.map { item ->
                    if (item.id == editingItemId) {
                        item.copy(text = boundedText, updatedAt = now)
                    } else {
                        item
                    }
                }
            }
            note.copy(items = nextItems)
        }
    }

    fun reorderChecklistItems(orderedItemIds: List<String>) {
        val editor = _uiState.value.editor ?: return
        if (!editor.isEditing || editor.note.noteType != NoteType.CHECKLIST || editor.note.items.size < 2) {
            return
        }
        val currentSorted = editor.note.items.sortedBy { it.sortOrder }
        val itemsById = currentSorted.associateBy { it.id }
        val seen = HashSet<String>(currentSorted.size)
        val reordered = ArrayList<NoteChecklistItem>(currentSorted.size)
        for (id in orderedItemIds) {
            val match = itemsById[id]
            if (match != null && seen.add(id)) {
                reordered.add(match)
            }
        }
        for (item in currentSorted) {
            if (seen.add(item.id)) {
                reordered.add(item)
            }
        }
        if (reordered.map { it.id } == currentSorted.map { it.id }) {
            return
        }
        val now = clock()
        applyNoteMutation(
            recordUndo = true,
            persistImmediately = true
        ) { note ->
            val updatedItems = reordered.mapIndexed { index, item ->
                if (item.sortOrder != index) {
                    item.copy(sortOrder = index, updatedAt = now)
                } else {
                    item
                }
            }
            note.copy(items = updatedItems)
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

    // ---- Serialized, revision-ordered autosave & flush ----

    private fun recordPendingDirtySave(editor: NoteEditorUiState) {
        synchronized(persistenceLock) {
            if (isViewModelCleared || tombstonedNoteIds.contains(editor.note.id)) return
            val prevRecorded = latestRecordedRevisionBySession[editor.sessionId] ?: 0L
            if (editor.editRevision < prevRecorded) return
            latestRecordedRevisionBySession[editor.sessionId] = editor.editRevision
            val alreadyPersisted = editor.isPersistedInDb ||
                (persistedRevisionBySession[editor.sessionId] ?: 0L) > 0L
            pendingDirtySave = PendingNoteSave(
                sessionId = editor.sessionId,
                note = editor.note,
                revision = editor.editRevision,
                requiresPersist = alreadyPersisted || editor.note.hasAnyUserContent
            )
        }
    }

    private fun takePendingDirtySaveLocked(targetSessionId: Long? = null): PendingNoteSave? {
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
        return current
    }

    private fun removeQueuedSavesForNotesLocked(noteIds: Set<String>) {
        if (noteIds.isEmpty()) return
        val iterator = persistenceQueue.iterator()
        while (iterator.hasNext()) {
            val op = iterator.next()
            if (op is PersistenceOp.SaveSnapshot && op.snapshot.note.id in noteIds) {
                iterator.remove()
                if (!op.completion.isCompleted) {
                    op.completion.complete(Unit)
                }
            }
        }
    }

    private fun hasQueuedSaveNewerThanLocked(sessionId: Long, revision: Long): Boolean {
        for (op in persistenceQueue) {
            if (op is PersistenceOp.SaveSnapshot &&
                op.snapshot.sessionId == sessionId &&
                op.snapshot.revision > revision
            ) {
                return true
            }
        }
        return false
    }

    private fun shouldSkipSnapshotLocked(snapshot: PendingNoteSave): Boolean {
        if (!snapshot.requiresPersist || tombstonedNoteIds.contains(snapshot.note.id)) {
            return true
        }
        val persistedRev = persistedRevisionBySession[snapshot.sessionId] ?: 0L
        if (snapshot.revision <= persistedRev) {
            return true
        }
        if (hasQueuedSaveNewerThanLocked(snapshot.sessionId, snapshot.revision)) {
            return true
        }
        return false
    }

    private fun ensureWorkerRunningLocked() {
        if (workerJob?.isActive == true) return
        workerJob = persistenceScope.launch {
            drainPersistenceQueue()
        }
    }

    private suspend fun drainPersistenceQueue() {
        try {
            while (true) {
                val nextOp = synchronized(persistenceLock) {
                    val op = persistenceQueue.removeFirstOrNull()
                    if (op == null) {
                        workerJob = null
                        return
                    }
                    op
                }
                try {
                    when (nextOp) {
                        is PersistenceOp.SaveSnapshot -> {
                            val snapshotToRun = synchronized(persistenceLock) { nextOp.snapshot }
                            persistSnapshotLocked(snapshotToRun)
                        }
                        is PersistenceOp.CustomWork -> {
                            nextOp.block()
                        }
                    }
                    if (!nextOp.completion.isCompleted) {
                        nextOp.completion.complete(Unit)
                    }
                } catch (ce: CancellationException) {
                    if (!nextOp.completion.isCompleted) {
                        nextOp.completion.completeExceptionally(ce)
                    }
                    throw ce
                } catch (t: Throwable) {
                    val description = if (nextOp is PersistenceOp.SaveSnapshot) {
                        "Background note autosave failed (${t::class.java.simpleName})"
                    } else {
                        "Background note persistence task failed (${t::class.java.simpleName})"
                    }
                    DiagnosticRepository.log(
                        severity = LogSeverity.ERROR,
                        source = "NotesViewModel",
                        description = description
                    )
                    if (!nextOp.completion.isCompleted) {
                        if (nextOp is PersistenceOp.SaveSnapshot && nextOp.propagateFailure) {
                            nextOp.completion.completeExceptionally(t)
                        } else {
                            nextOp.completion.complete(Unit)
                        }
                    }
                }
            }
        } catch (ce: CancellationException) {
            val currentJob = currentCoroutineContext()[Job]
            synchronized(persistenceLock) {
                if (workerJob === currentJob) {
                    workerJob = null
                }
            }
            throw ce
        }
    }

    /**
     * Enqueues a snapshot on the single serialized persistence worker, coalescing any
     * superseded queued snapshot for the same session after the latest non-save barrier.
     * Must be called while holding [persistenceLock].
     */
    private fun enqueueSaveSnapshotLocked(
        snapshot: PendingNoteSave,
        propagateFailure: Boolean = false
    ): CompletableDeferred<Unit> {
        // Walk backwards until a CustomWork barrier; coalesce any earlier queued save for this session.
        for (idx in persistenceQueue.lastIndex downTo 0) {
            val existing = persistenceQueue[idx]
            if (existing is PersistenceOp.CustomWork) break
            if (existing is PersistenceOp.SaveSnapshot && existing.snapshot.sessionId == snapshot.sessionId) {
                if (snapshot.revision > existing.snapshot.revision) {
                    existing.snapshot = snapshot
                }
                if (propagateFailure) {
                    existing.propagateFailure = true
                }
                ensureWorkerRunningLocked()
                return existing.completion
            }
        }

        val op = PersistenceOp.SaveSnapshot(
            snapshot = snapshot,
            propagateFailure = propagateFailure
        )
        persistenceQueue.addLast(op)
        ensureWorkerRunningLocked()
        return op.completion
    }

    private fun enqueueFlushBarrierIfActiveLocked(): CompletableDeferred<Unit>? {
        if (workerJob?.isActive != true && persistenceQueue.isEmpty()) return null
        val barrier = PersistenceOp.CustomWork(block = {})
        persistenceQueue.addLast(barrier)
        ensureWorkerRunningLocked()
        return barrier.completion
    }

    private fun enqueuePersistenceWork(block: suspend () -> Unit): CompletableDeferred<Unit>? {
        synchronized(persistenceLock) {
            if (isViewModelCleared) return null
            val op = PersistenceOp.CustomWork(block = block)
            persistenceQueue.addLast(op)
            ensureWorkerRunningLocked()
            return op.completion
        }
    }

    private fun dispatchPendingSaveToPersistenceScope(targetSessionId: Long? = null): CompletableDeferred<Unit>? {
        synchronized(persistenceLock) {
            if (isViewModelCleared) return null
            val current = takePendingDirtySaveLocked(targetSessionId = targetSessionId) ?: return null
            return enqueueSaveSnapshotLocked(current)
        }
    }

    private fun dispatchPendingSaveOrBarrier(targetSessionId: Long? = null): CompletableDeferred<Unit>? {
        synchronized(persistenceLock) {
            if (isViewModelCleared) return null
            val current = takePendingDirtySaveLocked(targetSessionId = targetSessionId)
            return if (current != null) {
                enqueueSaveSnapshotLocked(current)
            } else {
                enqueueFlushBarrierIfActiveLocked()
            }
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
     * ViewModel's dedicated serialized persistence queue (safe to call from lifecycle ON_STOP hooks).
     */
    fun flushPendingSaveAsync() {
        autosaveJob?.cancel()
        dispatchPendingSaveToPersistenceScope()
    }

    private fun isPureChecklistOrderChange(previous: NoteRecord, next: NoteRecord): Boolean {
        if (previous.id != next.id) return false
        if (previous.noteType != NoteType.CHECKLIST || next.noteType != NoteType.CHECKLIST) return false
        if (previous.title != next.title ||
            previous.body != next.body ||
            previous.color != next.color ||
            previous.isArchived != next.isArchived ||
            previous.isDeleted != next.isDeleted
        ) {
            return false
        }
        val prevSorted = previous.items.sortedBy { it.sortOrder }
        val nextSorted = next.items.sortedBy { it.sortOrder }
        if (prevSorted.size != nextSorted.size || prevSorted.size < 2) return false
        val prevById = prevSorted.associateBy { it.id }
        if (prevById.size != prevSorted.size) return false
        var orderChanged = false
        for (idx in nextSorted.indices) {
            val prevAtIdx = prevSorted[idx]
            val nextItem = nextSorted[idx]
            val matchingPrev = prevById[nextItem.id] ?: return false
            if (matchingPrev.text != nextItem.text || matchingPrev.isChecked != nextItem.isChecked) {
                return false
            }
            if (prevAtIdx.id != nextItem.id) {
                orderChanged = true
            }
        }
        return orderChanged
    }

    /**
     * Serializes database writes through [saveMutex] using an immutable [PendingNoteSave] snapshot
     * keyed by editor session ID and monotonic [PendingNoteSave.revision] so stale snapshots,
     * note switches, deletions, or ViewModel destruction can never overwrite newer revisions,
     * cross-contaminate notes, or resurrect deleted/discarded entries.
     */
    private suspend fun persistSnapshotLocked(snapshot: PendingNoteSave): NoteRecord? {
        return saveMutex.withLock {
            val shouldSkip = synchronized(persistenceLock) {
                shouldSkipSnapshotLocked(snapshot)
            }
            if (shouldSkip) return@withLock null

            onBeforeRepositorySaveForTesting?.invoke(snapshot.sessionId, snapshot.revision, snapshot.note)

            val (shouldSkipAfterHook, previousPersisted) = synchronized(persistenceLock) {
                shouldSkipSnapshotLocked(snapshot) to lastPersistedNoteBySession[snapshot.sessionId]
            }
            if (shouldSkipAfterHook) return@withLock null

            val saved = withContext(NonCancellable) {
                if (previousPersisted != null && isPureChecklistOrderChange(previousPersisted, snapshot.note)) {
                    repository.reorderChecklistItems(
                        noteId = snapshot.note.id,
                        orderedItemIds = snapshot.note.items.sortedBy { it.sortOrder }.map { it.id }
                    ) ?: repository.saveNote(snapshot.note)
                } else {
                    repository.saveNote(snapshot.note)
                }
            }
            synchronized(persistenceLock) {
                val prev = persistedRevisionBySession[snapshot.sessionId] ?: 0L
                persistedRevisionBySession[snapshot.sessionId] = maxOf(prev, snapshot.revision)
                lastPersistedNoteBySession[snapshot.sessionId] = saved
            }

            _uiState.update { currentState ->
                val afterSaveEditor = currentState.editor
                if (afterSaveEditor != null &&
                    afterSaveEditor.sessionId == snapshot.sessionId &&
                    afterSaveEditor.note.id == saved.id
                ) {
                    val updatedNote = if (afterSaveEditor.editRevision == snapshot.revision) {
                        saved
                    } else {
                        afterSaveEditor.note
                    }
                    currentState.copy(
                        editor = afterSaveEditor.copy(
                            note = updatedNote,
                            isPersistedInDb = true
                        )
                    )
                } else {
                    currentState
                }
            }
            saved
        }
    }

    /**
     * Flushes any pending edit for the currently opened note synchronously (suspending) through
     * the serialized persistence queue so earlier revisions always complete or coalesce first.
     */
    suspend fun flushPendingEditorSave(): NoteRecord? {
        autosaveJob?.cancel()
        val currentEditor = _uiState.value.editor
        val (waitTarget, drainTarget) = synchronized(persistenceLock) {
            if (isViewModelCleared) {
                return@synchronized null to clearDrainJob
            }
            val pending = takePendingDirtySaveLocked(targetSessionId = currentEditor?.sessionId)
                ?: currentEditor?.let { editor ->
                    val persistedRev = persistedRevisionBySession[editor.sessionId] ?: 0L
                    val isTombstoned = tombstonedNoteIds.contains(editor.note.id)
                    val shouldPersist = editor.isPersistedInDb || editor.note.hasAnyUserContent
                    if (!shouldPersist || isTombstoned) {
                        null
                    } else if (editor.isPersistedInDb && editor.editRevision <= persistedRev) {
                        null
                    } else {
                        PendingNoteSave(
                            sessionId = editor.sessionId,
                            note = editor.note,
                            revision = editor.editRevision,
                            requiresPersist = shouldPersist
                        )
                    }
                }
            val target = if (pending != null) {
                enqueueSaveSnapshotLocked(pending, propagateFailure = true)
            } else {
                enqueueFlushBarrierIfActiveLocked()
            }
            target to null
        }
        waitTarget?.await()
        drainTarget?.join()
        val latest = _uiState.value.editor ?: return null
        return if (latest.isPersistedInDb) latest.note else null
    }

    internal suspend fun tryPersistStaleSnapshotForTesting(
        sessionId: Long,
        note: NoteRecord,
        revision: Long
    ): NoteRecord? {
        return persistSnapshotLocked(
            PendingNoteSave(
                sessionId = sessionId,
                note = note,
                revision = revision,
                requiresPersist = true
            )
        )
    }

    internal suspend fun awaitPendingPersistenceForTesting() {
        while (true) {
            val (barrier, drain) = synchronized(persistenceLock) {
                val d = clearDrainJob
                val b = if (!isViewModelCleared) enqueueFlushBarrierIfActiveLocked() else null
                b to d
            }
            if (drain != null) {
                drain.join()
                return
            }
            if (barrier != null) {
                barrier.await()
            } else {
                return
            }
        }
    }

    override fun onCleared() {
        autosaveJob?.cancel()
        synchronized(persistenceLock) {
            if (isViewModelCleared) {
                super.onCleared()
                return
            }
            isViewModelCleared = true
            val current = pendingDirtySave
            pendingDirtySave = null
            if (current != null &&
                current.requiresPersist &&
                !tombstonedNoteIds.contains(current.note.id) &&
                current.revision > (persistedRevisionBySession[current.sessionId] ?: 0L)
            ) {
                enqueueSaveSnapshotLocked(current)
            }
            val activeWorker = workerJob
            if (activeWorker == null && persistenceQueue.isEmpty()) {
                persistenceScope.cancel()
            } else {
                ensureWorkerRunningLocked()
                val workerToWait = workerJob
                clearDrainJob = persistenceScope.launch {
                    try {
                        workerToWait?.join()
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
            }
        }
        super.onCleared()
    }

    companion object {
        private const val MAX_UNDO_HISTORY = 100
    }
}
