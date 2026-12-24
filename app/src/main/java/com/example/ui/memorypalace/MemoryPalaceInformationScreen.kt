package com.example.ui.memorypalace

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.memorypalace.MemoryPalaceInformationRecord
import com.example.ui.theme.IndicatorAlert
import com.example.ui.theme.SkyBlueBorder
import com.example.ui.theme.SkyBlueDim
import com.example.ui.theme.SkyBlueLight
import com.example.ui.theme.SkyBluePrimary
import com.example.ui.theme.SurfaceBorderLight
import com.example.ui.theme.SurfaceOffWhite
import com.example.ui.theme.SurfaceWhite
import com.example.ui.theme.TextDarkMuted
import com.example.ui.theme.TextDarkPrimary
import com.example.ui.theme.TextDarkSecondary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Full-screen Phase 2 Information experience scoped to a single Room, Wall, Opening, or Furniture.
 *
 * Provides:
 * - Compact list with previews, owner badge, empty/error states, and add/delete controls.
 * - Full-screen reader view with selectable text, metadata, Edit, and Delete actions.
 * - Full-screen editor view with inline validation, saving indicator, and unsaved-change guard.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MemoryPalaceInformationScreen(
    target: InformationOwnerTarget,
    viewModel: MemoryPalaceInformationViewModel,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(target.ownerKey) {
        viewModel.openOwner(target)
    }

    LaunchedEffect(uiState.snackbarMessage) {
        val msg = uiState.snackbarMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.dismissSnackbar()
    }

    BackHandler {
        viewModel.requestBack(onNavigateBack)
    }

    val activeTarget = uiState.target ?: target
    val mode = uiState.mode
    val showFab = mode is InformationScreenMode.List &&
        !uiState.isLoading &&
        uiState.loadError == null &&
        uiState.records.isNotEmpty()

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag("mp_info_screen"),
        containerColor = SurfaceOffWhite,
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            when (mode) {
                InformationScreenMode.List -> {
                    val countLabel = pluralStringResource(
                        id = R.plurals.mp_info_record_count,
                        count = uiState.records.size,
                        uiState.records.size
                    )
                    val subtitle = if (activeTarget.roomName.isNotBlank() &&
                        activeTarget.roomName != activeTarget.elementTitle
                    ) {
                        "${activeTarget.roomName} · ${activeTarget.ownerType.displayLabel} · $countLabel"
                    } else {
                        "${activeTarget.ownerType.displayLabel} · $countLabel"
                    }
                    TopAppBar(
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = SurfaceWhite,
                            titleContentColor = TextDarkPrimary,
                            navigationIconContentColor = TextDarkPrimary
                        ),
                        navigationIcon = {
                            IconButton(
                                onClick = { viewModel.requestBack(onNavigateBack) },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("mp_info_back_button")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = stringResource(R.string.mp_info_back_to_3d_cd)
                                )
                            }
                        },
                        title = {
                            Column {
                                Text(
                                    text = activeTarget.elementTitle.ifBlank { activeTarget.ownerType.displayLabel },
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    color = TextDarkPrimary
                                )
                                Text(
                                    text = subtitle,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    color = TextDarkSecondary
                                )
                            }
                        }
                    )
                }

                is InformationScreenMode.Viewer -> {
                    val record = uiState.recordById(mode.recordId)
                    TopAppBar(
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = SurfaceWhite,
                            titleContentColor = TextDarkPrimary,
                            navigationIconContentColor = TextDarkPrimary,
                            actionIconContentColor = TextDarkPrimary
                        ),
                        navigationIcon = {
                            IconButton(
                                onClick = { viewModel.requestBack(onNavigateBack) },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("mp_info_viewer_back_button")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = stringResource(R.string.mp_info_back_to_list_cd)
                                )
                            }
                        },
                        title = {
                            Text(
                                text = stringResource(R.string.mp_info_reader_title),
                                fontSize = 18.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        actions = {
                            if (record != null) {
                                IconButton(
                                    onClick = { viewModel.enterEditMode(record.id) },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("mp_info_viewer_edit_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Edit,
                                        contentDescription = stringResource(R.string.mp_info_edit_cd)
                                    )
                                }
                                IconButton(
                                    onClick = { viewModel.requestDelete(record) },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("mp_info_viewer_delete_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Delete,
                                        contentDescription = stringResource(R.string.mp_info_delete_cd),
                                        tint = IndicatorAlert
                                    )
                                }
                            }
                        }
                    )
                }

                is InformationScreenMode.Editor -> {
                    TopAppBar(
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = SurfaceWhite,
                            titleContentColor = TextDarkPrimary,
                            navigationIconContentColor = TextDarkPrimary
                        ),
                        navigationIcon = {
                            IconButton(
                                onClick = { viewModel.requestBack(onNavigateBack) },
                                enabled = !mode.isSaving,
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("mp_info_editor_cancel_button")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = stringResource(R.string.mp_info_cancel_cd)
                                )
                            }
                        },
                        title = {
                            Text(
                                text = stringResource(
                                    if (mode.isNew) R.string.mp_info_new_title
                                    else R.string.mp_info_edit_title
                                ),
                                fontSize = 18.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        actions = {
                            TextButton(
                                onClick = { viewModel.saveEditor() },
                                enabled = !mode.isSaving,
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .padding(end = 4.dp)
                                    .testTag("mp_info_editor_save_button")
                            ) {
                                if (mode.isSaving) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = SkyBluePrimary
                                    )
                                } else {
                                    Text(
                                        text = stringResource(R.string.mp_info_save_action),
                                        fontWeight = FontWeight.SemiBold,
                                        color = SkyBluePrimary,
                                        fontSize = 15.sp
                                    )
                                }
                            }
                        }
                    )
                }
            }
        },
        floatingActionButton = {
            if (showFab) {
                FloatingActionButton(
                    onClick = { viewModel.openNewEditor() },
                    containerColor = SkyBluePrimary,
                    contentColor = SurfaceWhite,
                    modifier = Modifier.testTag("mp_info_add_fab")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Add,
                        contentDescription = stringResource(R.string.mp_info_add_action)
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .imePadding()
        ) {
            when (mode) {
                InformationScreenMode.List -> {
                    when {
                        uiState.isLoading -> InformationLoadingState()
                        uiState.loadError != null -> InformationLoadErrorState(
                            message = uiState.loadError.orEmpty(),
                            onRetry = { viewModel.retryLoad() }
                        )
                        uiState.records.isEmpty() -> InformationEmptyState(
                            ownerLabel = activeTarget.elementTitle.ifBlank { activeTarget.ownerType.displayLabel },
                            onAddClick = { viewModel.openNewEditor() }
                        )
                        else -> InformationRecordList(
                            records = uiState.records,
                            onOpenRecord = { viewModel.openRecord(it.id) },
                            onDeleteRecord = { viewModel.requestDelete(it) }
                        )
                    }
                }

                is InformationScreenMode.Viewer -> {
                    val record = uiState.recordById(mode.recordId)
                    if (record != null) {
                        InformationReaderContent(
                            target = activeTarget,
                            record = record
                        )
                    } else {
                        InformationEmptyState(
                            ownerLabel = activeTarget.elementTitle.ifBlank { activeTarget.ownerType.displayLabel },
                            onAddClick = { viewModel.openNewEditor() }
                        )
                    }
                }

                is InformationScreenMode.Editor -> {
                    InformationEditorContent(
                        target = activeTarget,
                        editor = mode,
                        onTitleChange = { viewModel.updateEditorTitle(it) },
                        onBodyChange = { viewModel.updateEditorBody(it) }
                    )
                }
            }
        }
    }

    val pendingDelete = uiState.pendingDeleteRecord
    if (pendingDelete != null) {
        AlertDialog(
            onDismissRequest = { viewModel.dismissDeleteDialog() },
            modifier = Modifier.testTag("mp_info_delete_dialog"),
            title = {
                Text(
                    text = stringResource(R.string.mp_info_delete_dialog_title),
                    fontWeight = FontWeight.SemiBold
                )
            },
            text = {
                val preview = pendingDelete.title.ifBlank {
                    pendingDelete.body.lineSequence().firstOrNull().orEmpty().take(60)
                }
                Text(
                    text = stringResource(R.string.mp_info_delete_dialog_body, preview),
                    color = TextDarkSecondary
                )
            },
            confirmButton = {
                TextButton(
                    onClick = { viewModel.confirmDelete() },
                    enabled = !uiState.isDeleting,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("mp_info_delete_confirm_button")
                ) {
                    Text(
                        text = stringResource(R.string.mp_info_delete_confirm),
                        color = IndicatorAlert,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { viewModel.dismissDeleteDialog() },
                    enabled = !uiState.isDeleting,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("mp_info_delete_cancel_button")
                ) {
                    Text(text = stringResource(R.string.mp_info_keep_action))
                }
            }
        )
    }

    if (uiState.showDiscardDialog) {
        AlertDialog(
            onDismissRequest = { viewModel.dismissDiscardDialog() },
            modifier = Modifier.testTag("mp_info_discard_dialog"),
            title = {
                Text(
                    text = stringResource(R.string.mp_info_discard_dialog_title),
                    fontWeight = FontWeight.SemiBold
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.mp_info_discard_dialog_body),
                    color = TextDarkSecondary
                )
            },
            confirmButton = {
                TextButton(
                    onClick = { viewModel.confirmDiscardChanges() },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("mp_info_discard_confirm_button")
                ) {
                    Text(
                        text = stringResource(R.string.mp_info_discard_confirm),
                        color = IndicatorAlert,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { viewModel.dismissDiscardDialog() },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("mp_info_discard_cancel_button")
                ) {
                    Text(text = stringResource(R.string.mp_info_keep_editing_action))
                }
            }
        )
    }
}

@Composable
private fun InformationRecordList(
    records: List<MemoryPalaceInformationRecord>,
    onOpenRecord: (MemoryPalaceInformationRecord) -> Unit,
    onDeleteRecord: (MemoryPalaceInformationRecord) -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("mp_info_list"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        itemsIndexed(
            items = records,
            key = { _, item -> item.id }
        ) { index, record ->
            InformationRecordCard(
                orderNumber = index + 1,
                record = record,
                onClick = { onOpenRecord(record) },
                onDeleteClick = { onDeleteRecord(record) }
            )
        }
    }
}

@Composable
private fun InformationRecordCard(
    orderNumber: Int,
    record: MemoryPalaceInformationRecord,
    onClick: () -> Unit,
    onDeleteClick: () -> Unit
) {
    val modifiedLabel = remember(record.modifiedAt) { formatInfoTimestamp(record.modifiedAt) }
    val hasTitle = record.title.isNotBlank()
    val hasBody = record.body.isNotBlank()

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = SurfaceWhite,
        border = BorderStroke(1.dp, SurfaceBorderLight),
        tonalElevation = 1.dp,
        shadowElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("mp_info_item_${record.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
            verticalAlignment = Alignment.Top
        ) {
            Box(
                modifier = Modifier
                    .padding(top = 2.dp)
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(SkyBlueLight),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = orderNumber.toString(),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = SkyBlueDim
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                if (hasTitle) {
                    Text(
                        text = record.title,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextDarkPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (hasBody) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = record.body,
                            fontSize = 13.sp,
                            lineHeight = 18.sp,
                            color = TextDarkSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                } else {
                    Text(
                        text = record.body,
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        fontWeight = FontWeight.Medium,
                        color = TextDarkPrimary,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.mp_info_updated_prefix, modifiedLabel),
                    fontSize = 11.sp,
                    color = TextDarkMuted
                )
            }
            IconButton(
                onClick = onDeleteClick,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("mp_info_item_delete_${record.id}")
            ) {
                Icon(
                    imageVector = Icons.Outlined.Delete,
                    contentDescription = stringResource(R.string.mp_info_delete_cd),
                    tint = TextDarkMuted,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
private fun InformationReaderContent(
    target: InformationOwnerTarget,
    record: MemoryPalaceInformationRecord
) {
    val createdLabel = remember(record.createdAt) { formatInfoTimestamp(record.createdAt, includeYear = true) }
    val modifiedLabel = remember(record.modifiedAt) { formatInfoTimestamp(record.modifiedAt, includeYear = true) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp)
            .widthIn(max = 680.dp)
            .testTag("mp_info_viewer")
    ) {
        InformationOwnerBadge(target = target)
        Spacer(modifier = Modifier.height(16.dp))

        SelectionContainer {
            Column(modifier = Modifier.fillMaxWidth()) {
                if (record.title.isNotBlank()) {
                    Text(
                        text = record.title,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = TextDarkPrimary,
                        modifier = Modifier.testTag("mp_info_viewer_title")
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                }
                if (record.body.isNotBlank()) {
                    Text(
                        text = record.body,
                        style = MaterialTheme.typography.bodyLarge,
                        lineHeight = 26.sp,
                        color = TextDarkPrimary,
                        modifier = Modifier.testTag("mp_info_viewer_body")
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(24.dp))
        HorizontalDivider(color = SurfaceBorderLight)
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.mp_info_metadata_footer, createdLabel, modifiedLabel),
            fontSize = 12.sp,
            color = TextDarkMuted
        )
    }
}

@Composable
private fun InformationEditorContent(
    target: InformationOwnerTarget,
    editor: InformationScreenMode.Editor,
    onTitleChange: (String) -> Unit,
    onBodyChange: (String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 16.dp)
            .widthIn(max = 680.dp)
            .testTag("mp_info_editor"),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        InformationOwnerBadge(target = target)

        if (!editor.errorText.isNullOrBlank()) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("mp_info_editor_error")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Filled.ErrorOutline,
                        contentDescription = null,
                        tint = IndicatorAlert,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = editor.errorText,
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                }
            }
        }

        OutlinedTextField(
            value = editor.title,
            onValueChange = onTitleChange,
            label = { Text(stringResource(R.string.mp_info_title_label)) },
            placeholder = { Text(stringResource(R.string.mp_info_title_placeholder)) },
            enabled = !editor.isSaving,
            maxLines = 2,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("mp_info_editor_title_input")
        )

        OutlinedTextField(
            value = editor.body,
            onValueChange = onBodyChange,
            label = { Text(stringResource(R.string.mp_info_body_label)) },
            placeholder = { Text(stringResource(R.string.mp_info_body_placeholder)) },
            enabled = !editor.isSaving,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 220.dp)
                .testTag("mp_info_editor_body_input")
        )

        Text(
            text = stringResource(R.string.mp_info_editor_helper),
            fontSize = 12.sp,
            lineHeight = 17.sp,
            color = TextDarkMuted
        )
    }
}

@Composable
private fun InformationOwnerBadge(target: InformationOwnerTarget) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = SkyBlueLight,
        border = BorderStroke(1.dp, SkyBlueBorder)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Outlined.Info,
                contentDescription = null,
                tint = SkyBlueDim,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = "${target.elementTitle.ifBlank { target.ownerType.displayLabel }} · ${target.ownerType.displayLabel}",
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = SkyBlueDim,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun InformationEmptyState(
    ownerLabel: String,
    onAddClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp, vertical = 24.dp)
            .testTag("mp_info_empty_state"),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(CircleShape)
                .background(SkyBlueLight),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Outlined.Info,
                contentDescription = null,
                tint = SkyBluePrimary,
                modifier = Modifier.size(30.dp)
            )
        }
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = stringResource(R.string.mp_info_empty_title),
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
            color = TextDarkPrimary,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.mp_info_empty_body, ownerLabel),
            fontSize = 14.sp,
            lineHeight = 20.sp,
            color = TextDarkSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 360.dp)
        )
        Spacer(modifier = Modifier.height(20.dp))
        Button(
            onClick = onAddClick,
            colors = ButtonDefaults.buttonColors(
                containerColor = SkyBluePrimary,
                contentColor = SurfaceWhite
            ),
            modifier = Modifier
                .heightIn(min = 48.dp)
                .testTag("mp_info_empty_add_button")
        ) {
            Icon(
                imageVector = Icons.Filled.Add,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(text = stringResource(R.string.mp_info_add_action))
        }
    }
}

@Composable
private fun InformationLoadingState() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .testTag("mp_info_loading"),
        contentAlignment = Alignment.Center
    ) {
        CircularProgressIndicator(color = SkyBluePrimary)
    }
}

@Composable
private fun InformationLoadErrorState(
    message: String,
    onRetry: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp, vertical = 24.dp)
            .testTag("mp_info_load_error"),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = Icons.Filled.ErrorOutline,
            contentDescription = null,
            tint = IndicatorAlert,
            modifier = Modifier.size(40.dp)
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.mp_info_load_error_title),
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
            color = TextDarkPrimary
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = message,
            fontSize = 14.sp,
            color = TextDarkSecondary,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(16.dp))
        Button(
            onClick = onRetry,
            colors = ButtonDefaults.buttonColors(containerColor = SkyBluePrimary),
            modifier = Modifier
                .heightIn(min = 48.dp)
                .testTag("mp_info_retry_button")
        ) {
            Text(text = stringResource(R.string.mp_info_retry_action))
        }
    }
}

private fun formatInfoTimestamp(epochMs: Long, includeYear: Boolean = false): String {
    val pattern = if (includeYear) "MMM d, yyyy" else "MMM d"
    return SimpleDateFormat(pattern, Locale.getDefault()).format(Date(epochMs))
}
