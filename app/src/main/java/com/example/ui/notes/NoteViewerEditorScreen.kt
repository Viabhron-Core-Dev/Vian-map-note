package com.example.ui.notes

import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.RestorePage
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.example.R
import com.example.data.notes.ChecklistInsertPosition
import com.example.data.notes.NoteChecklistItem
import com.example.data.notes.NoteColor
import com.example.data.notes.NoteFormatting
import com.example.data.notes.NoteType

@Composable
fun NoteViewerEditorScreen(
    editorState: NoteEditorUiState,
    onBack: () -> Unit,
    onEnterEditMode: () -> Unit,
    onDoneEditing: () -> Unit,
    onTitleChange: (String) -> Unit,
    onBodyChange: (String) -> Unit,
    onOpenColorPicker: () -> Unit,
    onDismissColorPicker: () -> Unit,
    onSelectColor: (NoteColor) -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onToggleChecklistItem: (String) -> Unit,
    onOpenAddChecklistDialog: (ChecklistInsertPosition) -> Unit,
    onOpenEditChecklistDialog: (NoteChecklistItem) -> Unit,
    onReorderChecklistItems: (List<String>) -> Unit,
    onDeleteChecklistItem: (String) -> Unit,
    onDialogTextChange: (String) -> Unit,
    onDialogNext: () -> Unit,
    onDialogOk: () -> Unit,
    onDialogCancel: () -> Unit,
    onDeleteNote: () -> Unit,
    onDiscard: () -> Unit,
    onBuildShareIntent: () -> Intent?,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val note = editorState.note
    val activeColor = note.color
    var overflowExpanded by remember { mutableStateOf(false) }

    val bodyFocusRequester = remember { FocusRequester() }
    LaunchedEffect(note.id, editorState.isNewNoteSession) {
        if (editorState.isNewNoteSession && editorState.isEditing && note.noteType == NoteType.TEXT) {
            runCatching { bodyFocusRequester.requestFocus() }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(activeColor.editorPaperBackground)
            .testTag("note_editor_screen")
    ) {
        // Saturated contrast-safe header
        Surface(
            color = activeColor.editorHeaderBackground,
            contentColor = activeColor.editorHeaderForeground,
            shadowElevation = 2.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(
                        WindowInsets.statusBars
                            .union(WindowInsets.displayCutout)
                            .only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
                    )
                    .padding(horizontal = 4.dp, vertical = 6.dp)
                    .testTag("note_editor_header"),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("note_editor_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(id = R.string.notes_editor_back_cd),
                        tint = activeColor.editorHeaderForeground
                    )
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 4.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (editorState.isEditing) {
                        BasicTextField(
                            value = note.title,
                            onValueChange = onTitleChange,
                            singleLine = true,
                            textStyle = TextStyle(
                                color = activeColor.editorHeaderForeground,
                                fontSize = 20.sp,
                                lineHeight = 25.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            cursorBrush = SolidColor(activeColor.editorHeaderForeground),
                            decorationBox = { innerTextField ->
                                if (note.title.isEmpty()) {
                                    Text(
                                        text = stringResource(id = R.string.notes_title_placeholder),
                                        color = activeColor.editorHeaderForeground.copy(alpha = 0.65f),
                                        fontSize = 20.sp,
                                        lineHeight = 25.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                innerTextField()
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("note_editor_title_input")
                        )
                    } else {
                        Text(
                            text = note.title.ifBlank { note.displayTitle },
                            color = activeColor.editorHeaderForeground,
                            fontSize = 20.sp,
                            lineHeight = 25.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(onClick = onEnterEditMode)
                                .padding(vertical = 8.dp)
                                .testTag("note_viewer_title")
                        )
                    }
                }

                IconButton(
                    onClick = onOpenColorPicker,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("note_editor_color_button")
                ) {
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(activeColor.listBackground)
                            .border(
                                width = 2.dp,
                                color = activeColor.editorHeaderForeground,
                                shape = CircleShape
                            )
                    )
                }

                if (editorState.isEditing) {
                    IconButton(
                        onClick = onDoneEditing,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("note_editor_done_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = stringResource(id = R.string.notes_editor_done_cd),
                            tint = activeColor.editorHeaderForeground
                        )
                    }
                } else {
                    IconButton(
                        onClick = onEnterEditMode,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("note_editor_edit_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Edit,
                            contentDescription = stringResource(id = R.string.notes_editor_edit_cd),
                            tint = activeColor.editorHeaderForeground
                        )
                    }
                }

                Box {
                    IconButton(
                        onClick = { overflowExpanded = true },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("note_editor_overflow_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = stringResource(id = R.string.notes_more_options_cd),
                            tint = activeColor.editorHeaderForeground
                        )
                    }

                    DropdownMenu(
                        expanded = overflowExpanded,
                        onDismissRequest = { overflowExpanded = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text(text = stringResource(id = R.string.notes_action_share)) },
                            leadingIcon = {
                                Icon(imageVector = Icons.Outlined.Share, contentDescription = null)
                            },
                            onClick = {
                                overflowExpanded = false
                                val sendIntent = onBuildShareIntent()
                                if (sendIntent != null) {
                                    val chooser = Intent.createChooser(
                                        sendIntent,
                                        context.getString(R.string.notes_share_chooser_title)
                                    )
                                    runCatching { context.startActivity(chooser) }
                                }
                            },
                            modifier = Modifier.testTag("note_editor_share_action")
                        )

                        if (editorState.canDiscardSessionChanges) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = if (editorState.isNewNoteSession) {
                                            stringResource(id = R.string.notes_action_discard)
                                        } else {
                                            stringResource(id = R.string.notes_action_discard_changes)
                                        }
                                    )
                                },
                                leadingIcon = {
                                    Icon(imageVector = Icons.Outlined.RestorePage, contentDescription = null)
                                },
                                onClick = {
                                    overflowExpanded = false
                                    onDiscard()
                                },
                                modifier = Modifier.testTag("note_editor_discard_action")
                            )
                        }

                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = stringResource(id = R.string.notes_action_delete),
                                    color = MaterialTheme.colorScheme.error
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Outlined.Delete,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error
                                )
                            },
                            onClick = {
                                overflowExpanded = false
                                onDeleteNote()
                            },
                            modifier = Modifier.testTag("note_editor_delete_action")
                        )
                    }
                }
            }
        }

        // Subtle status and timestamp sub-bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(activeColor.editorPaperBackground)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (editorState.isEditing) {
                    stringResource(id = R.string.notes_mode_editing)
                } else {
                    stringResource(id = R.string.notes_mode_viewing)
                },
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = activeColor.saturatedStrip,
                modifier = Modifier.testTag("note_editor_mode_badge")
            )
            Text(
                text = stringResource(
                    id = R.string.notes_modified_timestamp,
                    NoteFormatting.formatDateTimeMedium(note.modifiedAt)
                ),
                fontSize = 12.sp,
                color = activeColor.editorPaperMutedText
            )
        }
        HorizontalDivider(thickness = 0.75.dp, color = activeColor.editorHeaderDividerColor)

        // Main note content surface
        val viewModeBottomInset = if (!editorState.isEditing) {
            WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        } else {
            0.dp
        }
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            when (note.noteType) {
                NoteType.TEXT -> {
                    TextNotePaperBody(
                        body = note.body,
                        isEditing = editorState.isEditing,
                        activeColor = activeColor,
                        focusRequester = bodyFocusRequester,
                        bottomInsetPadding = viewModeBottomInset,
                        onBodyChange = onBodyChange,
                        onEnterEditMode = onEnterEditMode
                    )
                }
                NoteType.CHECKLIST -> {
                    ChecklistNoteBody(
                        items = note.items,
                        isEditing = editorState.isEditing,
                        activeColor = activeColor,
                        bottomInsetPadding = viewModeBottomInset,
                        onToggleItem = onToggleChecklistItem,
                        onOpenAddDialog = onOpenAddChecklistDialog,
                        onOpenEditDialog = onOpenEditChecklistDialog,
                        onReorderItems = onReorderChecklistItems,
                        onDeleteItem = onDeleteChecklistItem,
                        onEnterEditMode = onEnterEditMode
                    )
                }
            }
        }

        // Edit-mode bottom toolbar (Undo / Redo) — rises above keyboard without double-padding nav bar
        if (editorState.isEditing) {
            Surface(
                color = activeColor.editorPaperBackground,
                tonalElevation = 1.dp,
                shadowElevation = 4.dp,
                modifier = Modifier.testTag("note_editor_bottom_bar")
            ) {
                Column {
                    HorizontalDivider(thickness = 0.75.dp, color = activeColor.editorHeaderDividerColor)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .windowInsetsPadding(
                                WindowInsets.ime
                                    .union(WindowInsets.navigationBars)
                                    .only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
                            )
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = onUndo,
                                enabled = editorState.canUndo,
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("note_editor_undo_button")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.Undo,
                                    contentDescription = stringResource(id = R.string.notes_editor_undo_cd),
                                    tint = if (editorState.canUndo) {
                                        activeColor.editorPaperText
                                    } else {
                                        activeColor.editorPaperMutedText.copy(alpha = 0.35f)
                                    }
                                )
                            }
                            IconButton(
                                onClick = onRedo,
                                enabled = editorState.canRedo,
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("note_editor_redo_button")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.Redo,
                                    contentDescription = stringResource(id = R.string.notes_editor_redo_cd),
                                    tint = if (editorState.canRedo) {
                                        activeColor.editorPaperText
                                    } else {
                                        activeColor.editorPaperMutedText.copy(alpha = 0.35f)
                                    }
                                )
                            }
                        }

                        val summaryText = when (note.noteType) {
                            NoteType.TEXT -> stringResource(
                                id = R.string.notes_char_count,
                                note.body.length
                            )
                            NoteType.CHECKLIST -> stringResource(
                                id = R.string.notes_checklist_count,
                                note.items.size
                            )
                        }
                        Text(
                            text = summaryText,
                            fontSize = 12.sp,
                            color = activeColor.editorPaperMutedText,
                            modifier = Modifier.padding(end = 8.dp)
                        )
                    }
                }
            }
        }
    }

    if (editorState.showColorPicker) {
        NoteColorPickerDialog(
            selectedColor = activeColor,
            onSelectColor = onSelectColor,
            onDismiss = onDismissColorPicker
        )
    }

    val checklistDialog = editorState.checklistDialogState
    if (checklistDialog != null) {
        ChecklistItemDialog(
            state = checklistDialog,
            onTextChange = onDialogTextChange,
            onNext = onDialogNext,
            onOk = onDialogOk,
            onCancel = onDialogCancel
        )
    }
}

private val PAPER_FONT_SIZE = 18.sp
private val PAPER_LINE_HEIGHT = 30.sp
private val PAPER_TOP_PADDING = 8.dp
private val PAPER_HORIZONTAL_PADDING = 18.dp
private val PAPER_RULE_STROKE = 1.dp

internal fun createPaperTextStyle(textColor: Color): TextStyle = TextStyle(
    color = textColor,
    fontSize = PAPER_FONT_SIZE,
    lineHeight = PAPER_LINE_HEIGHT,
    platformStyle = PlatformTextStyle(includeFontPadding = false),
    lineHeightStyle = LineHeightStyle(
        alignment = LineHeightStyle.Alignment.Bottom,
        trim = LineHeightStyle.Trim.None
    )
)

internal data class RuledPaperMetrics(
    val topOffsetPx: Float,
    val firstBaselinePx: Float,
    val descentPx: Float,
    val ruleOffsetFromBaselinePx: Float,
    val pitchPx: Float
) {
    val firstRuleYFromTopPx: Float
        get() = topOffsetPx + firstBaselinePx + ruleOffsetFromBaselinePx
}

internal fun computeRuledPaperMetrics(
    textMeasurer: TextMeasurer,
    style: TextStyle,
    topOffsetPx: Float
): RuledPaperMetrics {
    val sample = textMeasurer.measure(
        text = "Agjpqy\nAgjpqy",
        style = style,
        softWrap = false,
        maxLines = 2
    )
    val firstBaseline = sample.getLineBaseline(0)
    val secondBaseline = if (sample.lineCount >= 2) sample.getLineBaseline(1) else 0f
    val lineHeightFromBounds = (sample.getLineBottom(0) - sample.getLineTop(0)).coerceAtLeast(1f)
    val pitch = (secondBaseline - firstBaseline).takeIf { it > 1f } ?: lineHeightFromBounds
    val descent = (sample.getLineBottom(0) - firstBaseline).coerceAtLeast(0f)
    val ruleOffset = (descent * 0.30f).coerceAtMost(pitch * 0.18f)
    return RuledPaperMetrics(
        topOffsetPx = topOffsetPx,
        firstBaselinePx = firstBaseline,
        descentPx = descent,
        ruleOffsetFromBaselinePx = ruleOffset,
        pitchPx = pitch
    )
}

internal fun computeRuledBackgroundLineYs(
    firstRuleYFromTopPx: Float,
    pitchPx: Float,
    totalHeightPx: Float
): List<Float> {
    if (totalHeightPx <= 0f || pitchPx <= 1f) return emptyList()
    val result = ArrayList<Float>()
    var index = 0
    while (true) {
        val y = firstRuleYFromTopPx + (index * pitchPx)
        if (y > totalHeightPx) break
        if (y >= 0f) {
            result.add(y)
        }
        index++
    }
    return result
}

@Composable
internal fun RuledPaperBackground(
    metrics: RuledPaperMetrics,
    ruleColor: Color,
    modifier: Modifier = Modifier
) {
    val strokePx = with(LocalDensity.current) { PAPER_RULE_STROKE.toPx() }
    Canvas(modifier = modifier) {
        if (size.height <= 0f || metrics.pitchPx <= 1f) return@Canvas
        val firstY = metrics.firstRuleYFromTopPx
        val pitch = metrics.pitchPx
        var index = 0
        while (true) {
            val y = firstY + (index * pitch)
            if (y > size.height) break
            if (y >= 0f) {
                drawLine(
                    color = ruleColor,
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = strokePx
                )
            }
            index++
        }
    }
}

@Composable
private fun TextNotePaperBody(
    body: String,
    isEditing: Boolean,
    activeColor: NoteColor,
    focusRequester: FocusRequester,
    bottomInsetPadding: Dp,
    onBodyChange: (String) -> Unit,
    onEnterEditMode: () -> Unit
) {
    val density = LocalDensity.current
    val topPadPx = with(density) { PAPER_TOP_PADDING.roundToPx().toFloat() }
    val scrollState = rememberScrollState()
    val textMeasurer = rememberTextMeasurer()

    val paperTextStyle = remember(activeColor) {
        createPaperTextStyle(activeColor.editorPaperText)
    }
    val paperMetrics = remember(textMeasurer, paperTextStyle, topPadPx, density.density, density.fontScale) {
        computeRuledPaperMetrics(
            textMeasurer = textMeasurer,
            style = paperTextStyle,
            topOffsetPx = topPadPx
        )
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .testTag("note_paper_scroll_container")
    ) {
        val minHeightDp = maxHeight
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = minHeightDp)
                .testTag("note_paper_surface")
        ) {
            RuledPaperBackground(
                metrics = paperMetrics,
                ruleColor = activeColor.editorRuleLineColor,
                modifier = Modifier
                    .matchParentSize()
                    .testTag("note_paper_background")
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = PAPER_HORIZONTAL_PADDING,
                        end = PAPER_HORIZONTAL_PADDING,
                        top = PAPER_TOP_PADDING,
                        bottom = PAPER_TOP_PADDING + bottomInsetPadding
                    )
            ) {
                val contentMinHeight = (minHeightDp - (PAPER_TOP_PADDING * 2) - bottomInsetPadding)
                    .coerceAtLeast(120.dp)
                if (isEditing) {
                    BasicTextField(
                        value = body,
                        onValueChange = onBodyChange,
                        textStyle = paperTextStyle,
                        cursorBrush = SolidColor(activeColor.saturatedStrip),
                        decorationBox = { innerTextField ->
                            Box(modifier = Modifier.fillMaxWidth()) {
                                if (body.isEmpty()) {
                                    Text(
                                        text = stringResource(id = R.string.notes_body_placeholder),
                                        style = paperTextStyle.copy(
                                            color = activeColor.editorPaperMutedText.copy(alpha = 0.65f)
                                        )
                                    )
                                }
                                innerTextField()
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = contentMinHeight)
                            .focusRequester(focusRequester)
                            .testTag("note_editor_body_input")
                    )
                } else {
                    val viewModifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = contentMinHeight)
                        .pointerInput(onEnterEditMode) {
                            detectTapGestures(onDoubleTap = { onEnterEditMode() })
                        }
                        .testTag("note_viewer_body")
                    if (body.isEmpty()) {
                        Text(
                            text = stringResource(id = R.string.notes_viewer_empty_body),
                            style = paperTextStyle.copy(
                                color = activeColor.editorPaperMutedText.copy(alpha = 0.7f)
                            ),
                            modifier = viewModifier
                        )
                    } else {
                        Text(
                            text = body,
                            style = paperTextStyle,
                            modifier = viewModifier
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ChecklistAddItemRow(
    activeColor: NoteColor,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        color = activeColor.editorPaperBackground,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.Add,
                contentDescription = null,
                tint = activeColor.saturatedStrip,
                modifier = Modifier.size(22.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = stringResource(id = R.string.notes_checklist_add_item),
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                color = activeColor.saturatedStrip
            )
        }
    }
}

@Composable
private fun ChecklistNoteBody(
    items: List<NoteChecklistItem>,
    isEditing: Boolean,
    activeColor: NoteColor,
    bottomInsetPadding: Dp,
    onToggleItem: (String) -> Unit,
    onOpenAddDialog: (ChecklistInsertPosition) -> Unit,
    onOpenEditDialog: (NoteChecklistItem) -> Unit,
    onReorderItems: (List<String>) -> Unit,
    onDeleteItem: (String) -> Unit,
    onEnterEditMode: () -> Unit
) {
    val listState = rememberLazyListState()
    val sortedItems = remember(items) { items.sortedBy { it.sortOrder } }
    var workingItems by remember { mutableStateOf(sortedItems) }
    var draggedItemId by remember { mutableStateOf<String?>(null) }
    var dragDeltaY by remember { mutableFloatStateOf(0f) }

    val latestSortedItems by rememberUpdatedState(sortedItems)
    val latestOnReorderItems by rememberUpdatedState(onReorderItems)

    LaunchedEffect(sortedItems, draggedItemId) {
        if (draggedItemId == null) {
            workingItems = sortedItems
        }
    }

    LaunchedEffect(isEditing) {
        if (!isEditing) {
            draggedItemId = null
            dragDeltaY = 0f
            workingItems = sortedItems
        } else if (listState.firstVisibleItemIndex <= 1 && listState.firstVisibleItemScrollOffset == 0) {
            listState.scrollToItem(0)
        }
    }

    val dragHandleCd = stringResource(id = R.string.notes_checklist_reorder_item_cd)

    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(bottom = bottomInsetPadding + 16.dp),
        modifier = Modifier
            .fillMaxSize()
            .testTag(if (isEditing) "checklist_edit_list" else "checklist_view_list")
    ) {
        if (isEditing) {
            item(key = "add_item_header") {
                ChecklistAddItemRow(
                    activeColor = activeColor,
                    onClick = { onOpenAddDialog(ChecklistInsertPosition.TOP) },
                    modifier = Modifier.testTag("checklist_add_item_button")
                )
                HorizontalDivider(thickness = 0.75.dp, color = activeColor.editorRuleLineColor)
            }
        }

        if (workingItems.isEmpty()) {
            if (isEditing) {
                item(key = "edit_empty_space") {
                    Spacer(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp)
                            .testTag("checklist_empty_gap")
                    )
                }
            } else {
                item(key = "empty_checklist") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = stringResource(id = R.string.notes_checklist_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = activeColor.editorPaperMutedText
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        TextButton(
                            onClick = onEnterEditMode,
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text(text = stringResource(id = R.string.notes_checklist_tap_to_edit))
                        }
                    }
                }
            }
        } else {
            items(
                items = workingItems,
                key = { it.id }
            ) { item ->
                if (isEditing) {
                    val isDragging = draggedItemId == item.id
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .zIndex(if (isDragging) 1f else 0f)
                            .graphicsLayer {
                                translationY = if (isDragging) dragDeltaY else 0f
                            }
                    ) {
                        Surface(
                            color = if (isDragging) activeColor.listBackground else activeColor.editorPaperBackground,
                            shadowElevation = if (isDragging) 4.dp else 0.dp
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 56.dp)
                                    .padding(start = 4.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                var handleCoords by remember(item.id) {
                                    mutableStateOf<LayoutCoordinates?>(null)
                                }
                                Box(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .onGloballyPositioned { handleCoords = it }
                                        .semantics(mergeDescendants = true) {
                                            contentDescription = dragHandleCd
                                        }
                                        .pointerInput(item.id, isEditing) {
                                            awaitEachGesture {
                                                val down = awaitFirstDown(requireUnconsumed = false)
                                                val dragStart = awaitTouchSlopOrCancellation(down.id) { change, _ ->
                                                    change.consume()
                                                } ?: return@awaitEachGesture
                                                val anchorCoords = handleCoords ?: return@awaitEachGesture
                                                val startInfo = listState.layoutInfo.visibleItemsInfo
                                                    .firstOrNull { it.key == item.id }
                                                    ?: return@awaitEachGesture
                                                val startWindowY = anchorCoords.localToWindow(dragStart.position).y
                                                val startItemSize = startInfo.size.toFloat()
                                                val startCenterY = startInfo.offset.toFloat() + (startItemSize / 2f)
                                                var currentSlotOffset = startInfo.offset.toFloat()
                                                draggedItemId = item.id
                                                dragDeltaY = 0f

                                                val completed = drag(dragStart.id) { change ->
                                                    change.consume()
                                                    val currentCoords = handleCoords ?: return@drag
                                                    val currentWindowY = currentCoords.localToWindow(change.position).y
                                                    val draggedCenterY = startCenterY + (currentWindowY - startWindowY)
                                                    var localDelta = draggedCenterY - (currentSlotOffset + (startItemSize / 2f))

                                                    while (true) {
                                                        val currentIndex = workingItems.indexOfFirst { it.id == item.id }
                                                        if (currentIndex == -1) break
                                                        val visibleInfos = listState.layoutInfo.visibleItemsInfo
                                                        if (localDelta > 0f && currentIndex < workingItems.lastIndex) {
                                                            val nextItem = workingItems[currentIndex + 1]
                                                            val nextSize = visibleInfos
                                                                .firstOrNull { it.key == nextItem.id }
                                                                ?.size
                                                                ?.toFloat()
                                                                ?: break
                                                            val nextMidY = currentSlotOffset + startItemSize + (nextSize / 2f)
                                                            if (draggedCenterY > nextMidY) {
                                                                val updated = workingItems.toMutableList()
                                                                updated[currentIndex] = nextItem
                                                                updated[currentIndex + 1] = workingItems[currentIndex]
                                                                workingItems = updated
                                                                currentSlotOffset += nextSize
                                                                localDelta = draggedCenterY - (currentSlotOffset + (startItemSize / 2f))
                                                                continue
                                                            }
                                                        } else if (localDelta < 0f && currentIndex > 0) {
                                                            val prevItem = workingItems[currentIndex - 1]
                                                            val prevSize = visibleInfos
                                                                .firstOrNull { it.key == prevItem.id }
                                                                ?.size
                                                                ?.toFloat()
                                                                ?: break
                                                            val prevMidY = currentSlotOffset - (prevSize / 2f)
                                                            if (draggedCenterY < prevMidY) {
                                                                val updated = workingItems.toMutableList()
                                                                updated[currentIndex] = prevItem
                                                                updated[currentIndex - 1] = workingItems[currentIndex]
                                                                workingItems = updated
                                                                currentSlotOffset -= prevSize
                                                                localDelta = draggedCenterY - (currentSlotOffset + (startItemSize / 2f))
                                                                continue
                                                            }
                                                        }
                                                        break
                                                    }
                                                    dragDeltaY = localDelta
                                                }

                                                if (completed) {
                                                    val finalIds = workingItems.map { it.id }
                                                    draggedItemId = null
                                                    dragDeltaY = 0f
                                                    if (finalIds != latestSortedItems.map { it.id }) {
                                                        latestOnReorderItems(finalIds)
                                                    }
                                                } else {
                                                    draggedItemId = null
                                                    dragDeltaY = 0f
                                                    workingItems = latestSortedItems
                                                }
                                            }
                                        }
                                        .testTag("checklist_drag_handle_${item.id}"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.DragHandle,
                                        contentDescription = null,
                                        tint = activeColor.editorPaperMutedText
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 44.dp)
                                        .clickable(enabled = draggedItemId == null) { onOpenEditDialog(item) }
                                        .padding(horizontal = 4.dp, vertical = 8.dp)
                                        .testTag("checklist_edit_item_${item.id}"),
                                    contentAlignment = Alignment.CenterStart
                                ) {
                                    Text(
                                        text = item.text,
                                        fontSize = 18.sp,
                                        lineHeight = 24.sp,
                                        color = if (item.isChecked) {
                                            activeColor.editorPaperMutedText
                                        } else {
                                            activeColor.editorPaperText
                                        },
                                        textDecoration = if (item.isChecked) TextDecoration.LineThrough else TextDecoration.None
                                    )
                                }
                                IconButton(
                                    onClick = { onDeleteItem(item.id) },
                                    enabled = draggedItemId == null,
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("checklist_delete_item_${item.id}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = stringResource(id = R.string.notes_checklist_delete_item_cd),
                                        tint = activeColor.editorPaperMutedText
                                    )
                                }
                            }
                        }
                        HorizontalDivider(thickness = 0.75.dp, color = activeColor.editorRuleLineColor)
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 54.dp)
                            .clickable { onToggleItem(item.id) }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                            .testTag("checklist_view_item_${item.id}"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = item.isChecked,
                            onCheckedChange = { onToggleItem(item.id) },
                            colors = CheckboxDefaults.colors(
                                checkedColor = activeColor.saturatedStrip,
                                uncheckedColor = activeColor.editorPaperMutedText
                            ),
                            modifier = Modifier.testTag("checklist_checkbox_${item.id}")
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = item.text,
                            fontSize = 18.sp,
                            lineHeight = 24.sp,
                            color = if (item.isChecked) {
                                activeColor.editorPaperMutedText
                            } else {
                                activeColor.editorPaperText
                            },
                            textDecoration = if (item.isChecked) TextDecoration.LineThrough else TextDecoration.None,
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 12.dp, top = 8.dp, bottom = 8.dp)
                        )
                    }
                    HorizontalDivider(thickness = 0.75.dp, color = activeColor.editorRuleLineColor)
                }
            }
        }

        if (isEditing) {
            item(key = "add_item_footer") {
                if (workingItems.isEmpty()) {
                    HorizontalDivider(thickness = 0.75.dp, color = activeColor.editorRuleLineColor)
                }
                ChecklistAddItemRow(
                    activeColor = activeColor,
                    onClick = { onOpenAddDialog(ChecklistInsertPosition.BOTTOM) },
                    modifier = Modifier.testTag("checklist_add_item_bottom_button")
                )
                HorizontalDivider(thickness = 0.75.dp, color = activeColor.editorRuleLineColor)
            }
        }
    }
}

/**
 * ColorNote-style Add / Edit checklist item dialog with NEXT, CANCEL, and OK.
 */
@Composable
fun ChecklistItemDialog(
    state: ChecklistItemDialogState,
    onTextChange: (String) -> Unit,
    onNext: () -> Unit,
    onOk: () -> Unit,
    onCancel: () -> Unit
) {
    val inputFocusRequester = remember { FocusRequester() }
    LaunchedEffect(state.editingItemId) {
        runCatching { inputFocusRequester.requestFocus() }
    }

    AlertDialog(
        onDismissRequest = onCancel,
        modifier = Modifier.testTag("checklist_item_dialog"),
        title = {
            Text(
                text = if (state.isEditExisting) {
                    stringResource(id = R.string.notes_checklist_edit_item_title)
                } else {
                    stringResource(id = R.string.notes_checklist_add_item_title)
                }
            )
        },
        text = {
            OutlinedTextField(
                value = state.text,
                onValueChange = onTextChange,
                singleLine = true,
                placeholder = {
                    Text(text = stringResource(id = R.string.notes_checklist_item_hint))
                },
                supportingText = {
                    Text(
                        text = "${state.text.length}/${state.maxLength}",
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.testTag("checklist_item_dialog_counter")
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(inputFocusRequester)
                    .testTag("checklist_item_dialog_input")
            )
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(
                    onClick = onCancel,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("checklist_item_dialog_cancel")
                ) {
                    Text(text = stringResource(id = R.string.notes_action_cancel))
                }
                if (!state.isEditExisting) {
                    TextButton(
                        onClick = onNext,
                        enabled = state.text.isNotBlank(),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("checklist_item_dialog_next")
                    ) {
                        Text(text = stringResource(id = R.string.notes_action_next))
                    }
                }
                TextButton(
                    onClick = onOk,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("checklist_item_dialog_ok")
                ) {
                    Text(text = stringResource(id = R.string.notes_action_ok))
                }
            }
        }
    )
}
