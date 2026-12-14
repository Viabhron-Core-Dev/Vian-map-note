package com.example.ui.memorypalace

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.R
import com.example.data.db.AppDatabase
import com.example.data.memorypalace.BlueprintCoordinateConvention
import com.example.data.memorypalace.MemoryPalaceBlueprintRepository
import com.example.data.memorypalace.RoomBlueprintSummary
import com.example.diagnostics.DiagnosticRepository
import com.example.diagnostics.LogSeverity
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Isolated temporary Phase 2 Room Blueprint Picker & full-screen editor host (Option A).
 *
 * Designed to live behind a single minimal hook inside the existing Memory Palace placeholder
 * so it can be replaced cleanly when the full Memory Palace navigation/workspace is built
 * in later phases.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MemoryPalaceBlueprintPickerHost(
    onClose: () -> Unit,
    repositoryOverride: MemoryPalaceBlueprintRepository? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val repository = remember(repositoryOverride, context) {
        repositoryOverride ?: run {
            val db = AppDatabase.getInstance(context)
            MemoryPalaceBlueprintRepository(
                memoryPalaceDao = db.memoryPalaceDao(),
                blueprintDao = db.memoryPalaceBlueprintDao()
            )
        }
    }

    var activeRoomId by remember { mutableStateOf<String?>(null) }

    val selectedRoom = activeRoomId
    if (selectedRoom != null) {
        DisposableEffect(selectedRoom) {
            DiagnosticRepository.log(
                severity = LogSeverity.INFO,
                source = "BlueprintEditor",
                description = "Entered 2D Room Blueprint Editor (roomId=$selectedRoom)",
                stage = "BLUEPRINT_EDITOR_ENTERED"
            )
            onDispose {
                DiagnosticRepository.log(
                    severity = LogSeverity.INFO,
                    source = "BlueprintEditor",
                    description = "Exited 2D Room Blueprint Editor (roomId=$selectedRoom)",
                    stage = "BLUEPRINT_EDITOR_EXITED"
                )
            }
        }
        val editorViewModel: RoomBlueprintViewModel = viewModel(
            key = "mp_blueprint_editor_$selectedRoom",
            factory = RoomBlueprintViewModel.provideFactory(repository)
        )
        LaunchedEffect(selectedRoom) {
            editorViewModel.loadRoom(selectedRoom)
        }
        RoomBlueprintEditorScreen(
            viewModel = editorViewModel,
            onNavigateBack = { activeRoomId = null },
            modifier = modifier
        )
        return
    }

    val summaries by remember(repository) {
        repository.observeRoomBlueprintSummaries()
    }.collectAsState(initial = emptyList())

    var showCreateDialog by remember { mutableStateOf(false) }
    var createError by remember { mutableStateOf<String?>(null) }
    val coroutineScope = rememberCoroutineScope()

    BackHandler(onBack = onClose)

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag("blueprint_picker_root"),
        containerColor = SurfaceOffWhite,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = SurfaceWhite,
                    titleContentColor = TextDarkPrimary,
                    navigationIconContentColor = TextDarkPrimary
                ),
                navigationIcon = {
                    IconButton(
                        onClick = onClose,
                        modifier = Modifier.testTag("blueprint_picker_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.blueprint_picker_back_cd)
                        )
                    }
                },
                title = {
                    Column {
                        Text(
                            text = stringResource(R.string.blueprint_picker_title),
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextDarkPrimary
                        )
                        Text(
                            text = stringResource(R.string.blueprint_picker_subtitle),
                            fontSize = 11.sp,
                            color = TextDarkSecondary
                        )
                    }
                },
                actions = {
                    Button(
                        onClick = {
                            createError = null
                            showCreateDialog = true
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = SkyBluePrimary),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier
                            .padding(end = 8.dp)
                            .testTag("blueprint_picker_create_button")
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("New Room", fontSize = 12.sp)
                    }
                }
            )
        }
    ) { innerPadding ->
        if (summaries.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .consumeWindowInsets(innerPadding)
                    .padding(24.dp)
                    .testTag("blueprint_picker_empty"),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    color = SurfaceWhite,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, SurfaceBorderLight)
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = Icons.Filled.GridOn,
                            contentDescription = null,
                            tint = SkyBluePrimary,
                            modifier = Modifier.size(36.dp)
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = stringResource(R.string.blueprint_picker_empty_title),
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextDarkPrimary
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = stringResource(R.string.blueprint_picker_empty_subtitle),
                            fontSize = 13.sp,
                            color = TextDarkSecondary
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Button(
                            onClick = {
                                createError = null
                                showCreateDialog = true
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = SkyBluePrimary),
                            modifier = Modifier.testTag("blueprint_picker_empty_create_button")
                        ) {
                            Text(stringResource(R.string.blueprint_picker_create_action))
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .consumeWindowInsets(innerPadding)
                    .testTag("blueprint_picker_list"),
                contentPadding = PaddingValues(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(summaries, key = { it.roomId }) { summary ->
                    RoomBlueprintSummaryCard(
                        summary = summary,
                        onClick = { activeRoomId = summary.roomId }
                    )
                }
            }
        }
    }

    if (showCreateDialog) {
        CreateRoomBlueprintDialog(
            errorMessage = createError,
            onDismiss = { showCreateDialog = false },
            onCreate = { name, width, height ->
                coroutineScope.launch {
                    val result = withContext(Dispatchers.IO) {
                        repository.createRoomWithBlueprint(
                            name = name,
                            widthGridUnits = width,
                            heightGridUnits = height
                        )
                    }
                    result.fold(
                        onSuccess = { created ->
                            showCreateDialog = false
                            createError = null
                            activeRoomId = created.roomId
                        },
                        onFailure = { error ->
                            createError = error.message ?: "Unable to create room blueprint."
                        }
                    )
                }
            }
        )
    }
}

@Composable
private fun RoomBlueprintSummaryCard(
    summary: RoomBlueprintSummary,
    onClick: () -> Unit
) {
    Surface(
        color = SurfaceWhite,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, if (summary.hasBlueprint) SkyBlueBorder else SurfaceBorderLight),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("blueprint_picker_item_${summary.roomId}")
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                color = SkyBlueLight,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.size(42.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Filled.GridOn,
                        contentDescription = null,
                        tint = SkyBluePrimary,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = summary.roomName.ifBlank { "Untitled Room" },
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextDarkPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                val subtitle = if (summary.dimensions != null) {
                    "${summary.dimensions.widthGridUnits} × ${summary.dimensions.heightGridUnits} ft · " +
                        "${summary.wallCount} wall(s) · ${summary.openingCount} opening(s)"
                } else {
                    "No blueprint yet — tap to start 2D layout"
                }
                Text(
                    text = subtitle,
                    fontSize = 12.sp,
                    color = TextDarkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = "Open",
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = SkyBlueDim
            )
        }
    }
}

@Composable
private fun CreateRoomBlueprintDialog(
    errorMessage: String?,
    onDismiss: () -> Unit,
    onCreate: (name: String, widthGridUnits: Int, heightGridUnits: Int) -> Unit
) {
    var nameInput by remember { mutableStateOf("") }
    var widthInput by remember { mutableStateOf(BlueprintCoordinateConvention.DEFAULT_ROOM_WIDTH_GRID_UNITS.toString()) }
    var heightInput by remember { mutableStateOf(BlueprintCoordinateConvention.DEFAULT_ROOM_HEIGHT_GRID_UNITS.toString()) }
    var localError by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        modifier = Modifier.testTag("blueprint_create_room_dialog"),
        onDismissRequest = onDismiss,
        containerColor = SurfaceWhite,
        title = {
            Text(stringResource(R.string.blueprint_create_dialog_title), fontWeight = FontWeight.Bold, color = TextDarkPrimary)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it; localError = null },
                    label = { Text("Room Name") },
                    placeholder = { Text("e.g. Study, Kitchen, Reading Hall") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("blueprint_create_room_name_input")
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = widthInput,
                        onValueChange = { widthInput = it.filter { c -> c.isDigit() }; localError = null },
                        label = { Text("Width (ft)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f).testTag("blueprint_create_room_width_input")
                    )
                    OutlinedTextField(
                        value = heightInput,
                        onValueChange = { heightInput = it.filter { c -> c.isDigit() }; localError = null },
                        label = { Text("Height (ft)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f).testTag("blueprint_create_room_height_input")
                    )
                }
                Text(
                    text = "Grid scale: 1 square = 1 ft (12 in).",
                    fontSize = 11.sp,
                    color = TextDarkMuted
                )
                val displayError = localError ?: errorMessage
                if (displayError != null) {
                    Text(
                        text = displayError,
                        fontSize = 12.sp,
                        color = IndicatorAlert,
                        modifier = Modifier.testTag("blueprint_create_room_error")
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val trimmed = nameInput.trim()
                    val w = widthInput.toIntOrNull()
                    val h = heightInput.toIntOrNull()
                    when {
                        trimmed.isEmpty() -> localError = "Enter a room name."
                        w == null || h == null || w <= 0 || h <= 0 -> {
                            localError = "Enter positive whole numbers for width and height."
                        }
                        else -> onCreate(trimmed, w, h)
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = SkyBluePrimary),
                modifier = Modifier.testTag("blueprint_create_room_confirm")
            ) {
                Text("Create")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
