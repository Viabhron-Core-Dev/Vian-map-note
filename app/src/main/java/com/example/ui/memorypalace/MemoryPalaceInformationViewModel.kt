package com.example.ui.memorypalace

import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.memorypalace.InformationRecordErrorCode
import com.example.data.memorypalace.InformationValidationException
import com.example.data.memorypalace.MemoryPalaceInformationRecord
import com.example.data.memorypalace.MemoryPalaceInformationRepository
import com.example.data.memorypalace.SpatialElementType
import com.example.diagnostics.DiagnosticRepository
import com.example.diagnostics.LogSeverity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Exact ownership target for the Phase 2 Information experience.
 *
 * Strictly enforces [elementId] == `null` for [SpatialElementType.ROOM], matching
 * [MemoryPalaceInformationRepository] validation rules.
 */
data class InformationOwnerTarget(
    val roomId: String,
    val roomName: String,
    val ownerType: SpatialElementType,
    val elementId: String?,
    val elementTitle: String
) {
    val normalizedElementId: String?
        get() = if (ownerType == SpatialElementType.ROOM) null else elementId

    val ownerKey: String
        get() = "$roomId|${ownerType.storageKey}|${normalizedElementId.orEmpty()}"

    companion object {
        val NullableSaver: Saver<InformationOwnerTarget?, Any> = listSaver(
            save = { target ->
                if (target == null) {
                    emptyList()
                } else {
                    listOf(
                        target.roomId,
                        target.roomName,
                        target.ownerType.storageKey,
                        target.normalizedElementId.orEmpty(),
                        target.elementTitle
                    )
                }
            },
            restore = { saved ->
                if (saved.size < 5) {
                    null
                } else {
                    val ownerType = SpatialElementType.fromStorageKey(saved[2] as String)
                    val rawElementId = saved[3] as String
                    InformationOwnerTarget(
                        roomId = saved[0] as String,
                        roomName = saved[1] as String,
                        ownerType = ownerType,
                        elementId = if (ownerType == SpatialElementType.ROOM) null else rawElementId.ifBlank { null },
                        elementTitle = saved[4] as String
                    )
                }
            }
        )
    }
}

sealed interface InformationScreenMode {
    data object List : InformationScreenMode

    data class Viewer(val recordId: String) : InformationScreenMode

    data class Editor(
        val recordId: String?,
        val initialTitle: String,
        val initialBody: String,
        val title: String,
        val body: String,
        val errorText: String? = null,
        val isSaving: Boolean = false
    ) : InformationScreenMode {
        val isNew: Boolean get() = recordId == null
        val isDirty: Boolean get() = title != initialTitle || body != initialBody
    }
}

data class MemoryPalaceInformationUiState(
    val target: InformationOwnerTarget? = null,
    val records: List<MemoryPalaceInformationRecord> = emptyList(),
    val isLoading: Boolean = false,
    val loadError: String? = null,
    val mode: InformationScreenMode = InformationScreenMode.List,
    val pendingDeleteRecord: MemoryPalaceInformationRecord? = null,
    val showDiscardDialog: Boolean = false,
    val isDeleting: Boolean = false,
    val snackbarMessage: String? = null
) {
    fun recordById(id: String): MemoryPalaceInformationRecord? =
        records.firstOrNull { it.id == id }
}

/**
 * ViewModel for Memory Palace Phase 2 Information records.
 *
 * Uses [MemoryPalaceInformationRepository] exclusively (zero duplicate tables or storage) and
 * immediately cancels/clears state on owner switches so stale records never leak across elements.
 * Never logs Information titles or bodies to [DiagnosticRepository].
 */
class MemoryPalaceInformationViewModel(
    private val repository: MemoryPalaceInformationRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(MemoryPalaceInformationUiState())
    val uiState: StateFlow<MemoryPalaceInformationUiState> = _uiState.asStateFlow()

    private var observeJob: Job? = null
    private var activeOwnerKey: String? = null

    fun openOwner(target: InformationOwnerTarget, forceReload: Boolean = false) {
        val normalized = target.copy(elementId = target.normalizedElementId)
        val ownerKey = normalized.ownerKey

        if (!forceReload && activeOwnerKey == ownerKey && observeJob?.isActive == true) {
            return
        }

        // Cancel prior observation and wipe records immediately to prevent stale cross-element flashes.
        observeJob?.cancel()
        activeOwnerKey = ownerKey
        _uiState.value = MemoryPalaceInformationUiState(
            target = normalized,
            records = emptyList(),
            isLoading = true,
            loadError = null,
            mode = InformationScreenMode.List,
            pendingDeleteRecord = null,
            showDiscardDialog = false,
            isDeleting = false,
            snackbarMessage = null
        )

        val elementId = normalized.normalizedElementId
        if (normalized.ownerType != SpatialElementType.ROOM && elementId.isNullOrBlank()) {
            _uiState.update {
                it.copy(
                    isLoading = false,
                    loadError = "Invalid element ownership for Information records."
                )
            }
            return
        }

        DiagnosticRepository.log(
            severity = LogSeverity.INFO,
            source = "MemoryPalaceInfo",
            description = "Opened Information (roomId=${normalized.roomId}, ownerType=${normalized.ownerType.storageKey})",
            stage = "MP_INFO_OPENED"
        )

        val sourceFlow = if (normalized.ownerType == SpatialElementType.ROOM) {
            repository.observeRoomLevelRecords(normalized.roomId)
        } else {
            repository.observeRecordsForElement(
                roomId = normalized.roomId,
                ownerType = normalized.ownerType,
                elementId = elementId!!
            )
        }

        observeJob = viewModelScope.launch {
            sourceFlow
                .catch { throwable ->
                    if (throwable is CancellationException) throw throwable
                    if (activeOwnerKey != ownerKey) return@catch
                    DiagnosticRepository.log(
                        severity = LogSeverity.ERROR,
                        source = "MemoryPalaceInfo",
                        description = "Failed loading Information records (ownerType=${normalized.ownerType.storageKey})",
                        stage = "MP_INFO_LOAD_FAILED",
                        throwable = throwable
                    )
                    _uiState.update { state ->
                        if (state.target?.ownerKey != ownerKey) state
                        else state.copy(
                            isLoading = false,
                            loadError = throwable.message ?: "Unable to load Information records."
                        )
                    }
                }
                .collect { loaded ->
                    if (activeOwnerKey != ownerKey) return@collect
                    _uiState.update { state ->
                        if (state.target?.ownerKey != ownerKey) {
                            state
                        } else {
                            val nextMode = when (val current = state.mode) {
                                is InformationScreenMode.Viewer -> {
                                    if (loaded.any { it.id == current.recordId }) current
                                    else InformationScreenMode.List
                                }
                                else -> current
                            }
                            state.copy(
                                records = loaded,
                                isLoading = false,
                                loadError = null,
                                mode = nextMode
                            )
                        }
                    }
                }
        }
    }

    fun retryLoad() {
        val currentTarget = _uiState.value.target ?: return
        openOwner(currentTarget, forceReload = true)
    }

    fun clearSession() {
        observeJob?.cancel()
        observeJob = null
        activeOwnerKey = null
        _uiState.value = MemoryPalaceInformationUiState()
    }

    fun openNewEditor() {
        _uiState.update {
            it.copy(
                mode = InformationScreenMode.Editor(
                    recordId = null,
                    initialTitle = "",
                    initialBody = "",
                    title = "",
                    body = "",
                    errorText = null,
                    isSaving = false
                ),
                showDiscardDialog = false,
                pendingDeleteRecord = null
            )
        }
    }

    fun openRecord(recordId: String) {
        _uiState.update { state ->
            if (state.recordById(recordId) == null) state
            else state.copy(
                mode = InformationScreenMode.Viewer(recordId),
                showDiscardDialog = false
            )
        }
    }

    fun enterEditMode(recordId: String) {
        _uiState.update { state ->
            val existing = state.recordById(recordId) ?: return@update state
            state.copy(
                mode = InformationScreenMode.Editor(
                    recordId = existing.id,
                    initialTitle = existing.title,
                    initialBody = existing.body,
                    title = existing.title,
                    body = existing.body,
                    errorText = null,
                    isSaving = false
                ),
                showDiscardDialog = false
            )
        }
    }

    fun updateEditorTitle(title: String) {
        _uiState.update { state ->
            val editor = state.mode as? InformationScreenMode.Editor ?: return@update state
            state.copy(
                mode = editor.copy(title = title, errorText = null)
            )
        }
    }

    fun updateEditorBody(body: String) {
        _uiState.update { state ->
            val editor = state.mode as? InformationScreenMode.Editor ?: return@update state
            state.copy(
                mode = editor.copy(body = body, errorText = null)
            )
        }
    }

    fun saveEditor() {
        val snapshot = _uiState.value
        val target = snapshot.target ?: return
        val editor = snapshot.mode as? InformationScreenMode.Editor ?: return
        if (editor.isSaving) return

        val cleanTitle = editor.title.trim()
        val cleanBody = editor.body.trim()
        if (cleanTitle.isEmpty() && cleanBody.isEmpty()) {
            _uiState.update { state ->
                val cur = state.mode as? InformationScreenMode.Editor ?: return@update state
                state.copy(
                    mode = cur.copy(
                        errorText = "Enter a title or body before saving.",
                        isSaving = false
                    )
                )
            }
            return
        }

        val ownerKeyAtStart = target.ownerKey
        _uiState.update { state ->
            val cur = state.mode as? InformationScreenMode.Editor ?: return@update state
            state.copy(mode = cur.copy(isSaving = true, errorText = null))
        }

        viewModelScope.launch {
            val result = if (editor.recordId == null) {
                repository.createRecord(
                    roomId = target.roomId,
                    ownerType = target.ownerType,
                    elementId = target.normalizedElementId,
                    title = cleanTitle,
                    body = cleanBody
                )
            } else {
                repository.updateRecord(
                    recordId = editor.recordId,
                    title = cleanTitle,
                    body = cleanBody
                )
            }

            if (activeOwnerKey != ownerKeyAtStart) return@launch

            result.fold(
                onSuccess = { saved ->
                    DiagnosticRepository.log(
                        severity = LogSeverity.INFO,
                        source = "MemoryPalaceInfo",
                        description = "Saved Information (roomId=${saved.roomId}, ownerType=${saved.ownerType.storageKey}, isNew=${editor.isNew})",
                        stage = "MP_INFO_SAVED"
                    )
                    _uiState.update { state ->
                        if (state.target?.ownerKey != ownerKeyAtStart) {
                            state
                        } else {
                            val updatedList = mergeSortedRecord(state.records, saved)
                            state.copy(
                                records = updatedList,
                                isLoading = false,
                                mode = InformationScreenMode.Viewer(saved.id),
                                showDiscardDialog = false,
                                snackbarMessage = if (editor.isNew) "Information saved." else "Changes saved."
                            )
                        }
                    }
                },
                onFailure = { error ->
                    val code = (error as? InformationValidationException)?.code
                    DiagnosticRepository.log(
                        severity = LogSeverity.WARNING,
                        source = "MemoryPalaceInfo",
                        description = "Save rejected (ownerType=${target.ownerType.storageKey}, code=${code?.name ?: "UNKNOWN"})",
                        stage = "MP_INFO_SAVE_FAILED"
                    )
                    _uiState.update { state ->
                        val cur = state.mode as? InformationScreenMode.Editor ?: return@update state
                        state.copy(
                            mode = cur.copy(
                                isSaving = false,
                                errorText = formatValidationError(error)
                            )
                        )
                    }
                }
            )
        }
    }

    fun requestBack(onExitScreen: () -> Unit) {
        val state = _uiState.value
        when {
            state.pendingDeleteRecord != null -> {
                _uiState.update { it.copy(pendingDeleteRecord = null) }
            }
            state.showDiscardDialog -> {
                _uiState.update { it.copy(showDiscardDialog = false) }
            }
            state.mode is InformationScreenMode.Editor -> {
                val editor = state.mode
                if (editor.isSaving) return
                if (editor.isDirty) {
                    _uiState.update { it.copy(showDiscardDialog = true) }
                } else {
                    exitEditorWithoutSaving(editor)
                }
            }
            state.mode is InformationScreenMode.Viewer -> {
                _uiState.update { it.copy(mode = InformationScreenMode.List) }
            }
            else -> onExitScreen()
        }
    }

    fun dismissDiscardDialog() {
        _uiState.update { it.copy(showDiscardDialog = false) }
    }

    fun confirmDiscardChanges() {
        val editor = _uiState.value.mode as? InformationScreenMode.Editor ?: run {
            _uiState.update { it.copy(showDiscardDialog = false) }
            return
        }
        exitEditorWithoutSaving(editor)
    }

    private fun exitEditorWithoutSaving(editor: InformationScreenMode.Editor) {
        _uiState.update { state ->
            val fallbackMode = if (editor.recordId != null && state.recordById(editor.recordId) != null) {
                InformationScreenMode.Viewer(editor.recordId)
            } else {
                InformationScreenMode.List
            }
            state.copy(
                mode = fallbackMode,
                showDiscardDialog = false
            )
        }
    }

    fun requestDelete(record: MemoryPalaceInformationRecord) {
        _uiState.update { it.copy(pendingDeleteRecord = record) }
    }

    fun dismissDeleteDialog() {
        if (_uiState.value.isDeleting) return
        _uiState.update { it.copy(pendingDeleteRecord = null) }
    }

    fun confirmDelete() {
        val state = _uiState.value
        val record = state.pendingDeleteRecord ?: return
        val ownerKeyAtStart = state.target?.ownerKey ?: return
        if (state.isDeleting) return

        _uiState.update { it.copy(isDeleting = true) }
        viewModelScope.launch {
            val result = repository.deleteRecord(record.id)
            if (activeOwnerKey != ownerKeyAtStart) return@launch

            result.fold(
                onSuccess = { deleted ->
                    DiagnosticRepository.log(
                        severity = LogSeverity.INFO,
                        source = "MemoryPalaceInfo",
                        description = "Deleted Information (roomId=${record.roomId}, ownerType=${record.ownerType.storageKey}, deleted=$deleted)",
                        stage = "MP_INFO_DELETED"
                    )
                    _uiState.update { cur ->
                        val remaining = cur.records.filterNot { it.id == record.id }
                        val nextMode = when (val m = cur.mode) {
                            is InformationScreenMode.Viewer -> if (m.recordId == record.id) InformationScreenMode.List else m
                            is InformationScreenMode.Editor -> if (m.recordId == record.id) InformationScreenMode.List else m
                            InformationScreenMode.List -> InformationScreenMode.List
                        }
                        cur.copy(
                            records = remaining,
                            mode = nextMode,
                            pendingDeleteRecord = null,
                            isDeleting = false,
                            snackbarMessage = if (deleted) "Information deleted." else "Information record was already removed."
                        )
                    }
                },
                onFailure = { error ->
                    _uiState.update { cur ->
                        cur.copy(
                            pendingDeleteRecord = null,
                            isDeleting = false,
                            snackbarMessage = formatValidationError(error)
                        )
                    }
                }
            )
        }
    }

    fun dismissSnackbar() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }

    private fun mergeSortedRecord(
        current: List<MemoryPalaceInformationRecord>,
        saved: MemoryPalaceInformationRecord
    ): List<MemoryPalaceInformationRecord> =
        (current.filterNot { it.id == saved.id } + saved)
            .sortedWith(compareBy({ it.sortOrder }, { it.createdAt }, { it.id }))

    private fun formatValidationError(error: Throwable): String =
        when ((error as? InformationValidationException)?.code) {
            InformationRecordErrorCode.EMPTY_CONTENT -> "Enter a title or body before saving."
            InformationRecordErrorCode.ROOM_NOT_FOUND -> "This room is no longer available."
            InformationRecordErrorCode.ELEMENT_NOT_FOUND -> "This element is no longer available."
            InformationRecordErrorCode.ELEMENT_WRONG_ROOM -> "This element belongs to another room."
            InformationRecordErrorCode.INVALID_OWNERSHIP -> "Invalid ownership for this Information record."
            InformationRecordErrorCode.RECORD_NOT_FOUND -> "This Information record was already removed."
            InformationRecordErrorCode.INVALID_ID -> "Invalid identifier for this Information record."
            null -> error.message ?: "Unable to save Information record."
        }

    override fun onCleared() {
        observeJob?.cancel()
        super.onCleared()
    }

    companion object {
        fun provideFactory(
            repository: MemoryPalaceInformationRepository
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                MemoryPalaceInformationViewModel(repository) as T
        }
    }
}
