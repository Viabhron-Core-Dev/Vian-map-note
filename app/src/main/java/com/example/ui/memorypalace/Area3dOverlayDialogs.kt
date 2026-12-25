package com.example.ui.memorypalace

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddLocationAlt
import androidx.compose.material.icons.filled.Apartment
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.OpenWith
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.memorypalace.Area3dPickTarget
import com.example.data.memorypalace.Area3dScene
import com.example.data.memorypalace.AreaPath
import com.example.data.memorypalace.AreaPathType
import com.example.data.memorypalace.AreaPoint
import com.example.data.memorypalace.AreaPointCategory
import com.example.data.memorypalace.Hierarchy3dDisplayDefaults
import com.example.data.memorypalace.MemoryPalaceBuilding
import com.example.ui.theme.SurfaceBorderLight
import com.example.ui.theme.TextDarkPrimary
import com.example.ui.theme.TextDarkSecondary
import java.util.Locale

internal fun formatInchesAsFeetLabel(inches: Double): String {
    val ft = inches / Hierarchy3dDisplayDefaults.INCHES_PER_FOOT
    return String.format(Locale.US, "%.1f ft (%.0f in)", ft, inches)
}

@Composable
internal fun Area3dSelectionCard(
    target: Area3dPickTarget,
    pointsById: Map<String, AreaPoint>,
    onDismiss: () -> Unit,
    onOpenBuilding3d: (MemoryPalaceBuilding) -> Unit,
    onEditBuildingPlacement: (MemoryPalaceBuilding) -> Unit,
    onEditPoint: (AreaPoint) -> Unit,
    onStartMovePoint: (AreaPoint) -> Unit,
    onRequestDeletePoint: (AreaPoint) -> Unit,
    onEditPath: (AreaPath) -> Unit,
    onStartAppendPathVertex: (AreaPath) -> Unit,
    onRequestDeletePath: (AreaPath) -> Unit,
    onStartMoveVertex: (AreaPath, Int) -> Unit,
    onStartInsertAfterVertex: (AreaPath, Int) -> Unit,
    onDeleteVertex: (AreaPath, String) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
        border = BorderStroke(1.dp, SurfaceBorderLight),
        shadowElevation = 6.dp,
        modifier = modifier
            .fillMaxWidth()
            .widthIn(max = 560.dp)
            .testTag("mp_area_3d_selection_card")
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            when (target) {
                is Area3dPickTarget.Building -> {
                    val fp = target.footprint
                    val b = fp.building
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Filled.Apartment, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text(
                                    text = b.name,
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = TextDarkPrimary
                                )
                                Text(
                                    text = "Building · ${fp.floorCount} floors · ${fp.roomCount} rooms",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextDarkSecondary
                                )
                            }
                        }
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Outlined.Close, contentDescription = "Close selection")
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    HorizontalDivider(color = SurfaceBorderLight)
                    Spacer(modifier = Modifier.height(8.dp))
                    if (fp.isTemporaryPreview) {
                        Text(
                            text = "Unplaced Building — temporary non-persisted preview only.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                    } else {
                        Text(
                            text = "Origin: (${formatInchesAsFeetLabel(b.localXInches ?: 0.0)}, ${formatInchesAsFeetLabel(b.localYInches ?: 0.0)}) · Rot ${String.format(Locale.US, "%.0f°", b.rotationDegrees)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextDarkPrimary
                        )
                    }
                    if (fp.isSchematicGeometry) {
                        Text(
                            text = "Footprint/height uses schematic fallback where rooms lack placed 2D geometry.",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextDarkSecondary
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
                    ) {
                        OutlinedButton(
                            onClick = { onEditBuildingPlacement(b) },
                            modifier = Modifier.testTag("mp_area_3d_place_building_button")
                        ) {
                            Icon(Icons.Filled.OpenWith, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (b.isPlaced) "Move" else "Set Placement")
                        }
                        Button(
                            onClick = { onOpenBuilding3d(b) },
                            modifier = Modifier.testTag("mp_area_3d_open_building_button")
                        ) {
                            Icon(Icons.Filled.ViewInAr, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Open Building 3D")
                        }
                    }
                }

                is Area3dPickTarget.Point -> {
                    val pt = target.point
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Filled.Place, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text(
                                    text = pt.name,
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = TextDarkPrimary
                                )
                                Text(
                                    text = "Area Point · ${pt.category.displayLabel}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextDarkSecondary
                                )
                            }
                        }
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Outlined.Close, contentDescription = "Close selection")
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    HorizontalDivider(color = SurfaceBorderLight)
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Position: X ${formatInchesAsFeetLabel(pt.localXInches)}, Y ${formatInchesAsFeetLabel(pt.localYInches)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextDarkPrimary
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
                    ) {
                        OutlinedButton(
                            onClick = { onRequestDeletePoint(pt) },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                            modifier = Modifier.testTag("mp_area_3d_delete_point_button")
                        ) {
                            Icon(Icons.Filled.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Delete")
                        }
                        OutlinedButton(
                            onClick = { onStartMovePoint(pt) },
                            modifier = Modifier.testTag("mp_area_3d_move_point_button")
                        ) {
                            Icon(Icons.Filled.OpenWith, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Move on Ground")
                        }
                        Button(
                            onClick = { onEditPoint(pt) },
                            modifier = Modifier.testTag("mp_area_3d_edit_point_button")
                        ) {
                            Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Edit")
                        }
                    }
                }

                is Area3dPickTarget.Path -> {
                    val path = target.path
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Filled.Timeline, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text(
                                    text = path.name,
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = TextDarkPrimary
                                )
                                Text(
                                    text = "${path.pathType.displayLabel} · ${path.vertices.size} vertices",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextDarkSecondary
                                )
                            }
                        }
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Outlined.Close, contentDescription = "Close selection")
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    HorizontalDivider(color = SurfaceBorderLight)
                    Spacer(modifier = Modifier.height(8.dp))
                    val widthNote = path.widthInches?.let { "Custom ${formatInchesAsFeetLabel(it)}" }
                        ?: "Default (${formatInchesAsFeetLabel(path.pathType.defaultVisualWidthInches)})"
                    Text(text = "Width: $widthNote", style = MaterialTheme.typography.bodySmall, color = TextDarkPrimary)
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
                    ) {
                        OutlinedButton(
                            onClick = { onRequestDeletePath(path) },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                            modifier = Modifier.testTag("mp_area_3d_delete_path_button")
                        ) {
                            Icon(Icons.Filled.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Delete")
                        }
                        OutlinedButton(
                            onClick = { onStartAppendPathVertex(path) },
                            modifier = Modifier.testTag("mp_area_3d_append_vertex_button")
                        ) {
                            Text("Append Vertex")
                        }
                        Button(
                            onClick = { onEditPath(path) },
                            modifier = Modifier.testTag("mp_area_3d_edit_path_button")
                        ) {
                            Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Edit")
                        }
                    }
                }

                is Area3dPickTarget.PathVertex -> {
                    val path = target.path
                    val vertex = target.vertex
                    val linkedPoint = vertex.pointId?.let { pointsById[it] }
                    val canRemove = path.vertices.size > 2
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${path.name} · Vertex #${vertex.orderIndex + 1}",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = TextDarkPrimary
                            )
                            Text(
                                text = "X ${formatInchesAsFeetLabel(vertex.localXInches)}, Y ${formatInchesAsFeetLabel(vertex.localYInches)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextDarkSecondary
                            )
                            if (linkedPoint != null) {
                                Text(
                                    text = "Snapped to Point: ${linkedPoint.name}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Outlined.Close, contentDescription = "Close selection")
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    if (!canRemove) {
                        Text(
                            text = "Minimum 2 vertices required (delete the Path to remove it completely).",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextDarkSecondary
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
                    ) {
                        OutlinedButton(
                            onClick = { onDeleteVertex(path, vertex.id) },
                            enabled = canRemove,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                            modifier = Modifier.testTag("mp_area_3d_remove_vertex_button")
                        ) {
                            Text("Remove")
                        }
                        OutlinedButton(
                            onClick = { onStartInsertAfterVertex(path, vertex.orderIndex) },
                            modifier = Modifier.testTag("mp_area_3d_insert_after_vertex_button")
                        ) {
                            Text("Insert After")
                        }
                        Button(
                            onClick = { onStartMoveVertex(path, vertex.orderIndex) },
                            modifier = Modifier.testTag("mp_area_3d_move_vertex_button")
                        ) {
                            Text("Move")
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun AreaPointEditorDialog(
    title: String,
    initialName: String,
    initialCategory: AreaPointCategory,
    initialXInches: Double,
    initialYInches: Double,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (name: String, category: AreaPointCategory, xInches: Double, yInches: Double) -> Unit
) {
    var name by remember(initialName) { mutableStateOf(initialName) }
    var category by remember(initialCategory) { mutableStateOf(initialCategory) }
    var xText by remember(initialXInches) { mutableStateOf(String.format(Locale.US, "%.1f", initialXInches)) }
    var yText by remember(initialYInches) { mutableStateOf(String.format(Locale.US, "%.1f", initialYInches)) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("mp_area_3d_point_dialog"),
        title = { Text(title) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; errorMsg = null },
                    label = { Text("Point Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("mp_area_point_name_input")
                )
                Text("Category", style = MaterialTheme.typography.labelMedium, color = TextDarkSecondary)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AreaPointCategory.entries.forEach { cat ->
                        FilterChip(
                            selected = category == cat,
                            onClick = { category = cat },
                            label = { Text(cat.displayLabel) }
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = xText,
                        onValueChange = { xText = it; errorMsg = null },
                        label = { Text("Local X (in)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f).testTag("mp_area_point_x_input")
                    )
                    OutlinedTextField(
                        value = yText,
                        onValueChange = { yText = it; errorMsg = null },
                        label = { Text("Local Y (in)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f).testTag("mp_area_point_y_input")
                    )
                }
                if (errorMsg != null) {
                    Text(errorMsg!!, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val trimmed = name.trim()
                    val xVal = xText.trim().toDoubleOrNull()
                    val yVal = yText.trim().toDoubleOrNull()
                    when {
                        trimmed.isEmpty() -> errorMsg = "Enter a point name."
                        xVal == null || !xVal.isFinite() || yVal == null || !yVal.isFinite() -> {
                            errorMsg = "Enter valid finite local coordinates in inches."
                        }
                        else -> onConfirm(trimmed, category, xVal, yVal)
                    }
                },
                modifier = Modifier.testTag("mp_area_point_confirm_button")
            ) { Text(confirmLabel) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
internal fun AreaPathEditorDialog(
    title: String,
    initialName: String,
    initialType: AreaPathType,
    initialWidthInches: Double?,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (name: String, type: AreaPathType, widthInches: Double?) -> Unit
) {
    var name by remember(initialName) { mutableStateOf(initialName) }
    var pathType by remember(initialType) { mutableStateOf(initialType) }
    var widthText by remember(initialWidthInches) {
        mutableStateOf(initialWidthInches?.let { String.format(Locale.US, "%.1f", it) }.orEmpty())
    }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("mp_area_3d_path_dialog"),
        title = { Text(title) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; errorMsg = null },
                    label = { Text("Path / Road Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("mp_area_path_name_input")
                )
                Text("Path Type", style = MaterialTheme.typography.labelMedium, color = TextDarkSecondary)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AreaPathType.entries.forEach { t ->
                        FilterChip(
                            selected = pathType == t,
                            onClick = { pathType = t },
                            label = { Text(t.displayLabel) }
                        )
                    }
                }
                OutlinedTextField(
                    value = widthText,
                    onValueChange = { widthText = it; errorMsg = null },
                    label = { Text("Width in inches (blank = default ${pathType.defaultVisualWidthInches.toInt()} in)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth().testTag("mp_area_path_width_input")
                )
                if (errorMsg != null) {
                    Text(errorMsg!!, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val trimmed = name.trim()
                    val parsedWidth = if (widthText.isBlank()) null else widthText.trim().toDoubleOrNull()
                    when {
                        trimmed.isEmpty() -> errorMsg = "Enter a path name."
                        widthText.isNotBlank() && (parsedWidth == null || !parsedWidth.isFinite() || parsedWidth <= 0.0) -> {
                            errorMsg = "Width must be a positive number of inches or left blank."
                        }
                        else -> onConfirm(trimmed, pathType, parsedWidth)
                    }
                },
                modifier = Modifier.testTag("mp_area_path_confirm_button")
            ) { Text(confirmLabel) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
internal fun BuildingPlacementDialog(
    building: MemoryPalaceBuilding,
    onDismiss: () -> Unit,
    onConfirmPlacement: (xInches: Double?, yInches: Double?, rotationDeg: Double) -> Unit
) {
    var xText by remember(building.id) {
        mutableStateOf(building.localXInches?.let { String.format(Locale.US, "%.1f", it) } ?: "0.0")
    }
    var yText by remember(building.id) {
        mutableStateOf(building.localYInches?.let { String.format(Locale.US, "%.1f", it) } ?: "0.0")
    }
    var rotText by remember(building.id) {
        mutableStateOf(String.format(Locale.US, "%.0f", building.rotationDegrees))
    }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("mp_area_3d_building_placement_dialog"),
        title = { Text("Place Building: ${building.name}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Set explicit Area-local origin coordinates in inches (12 in = 1 ft).",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextDarkSecondary
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = xText,
                        onValueChange = { xText = it; errorMsg = null },
                        label = { Text("Local X (in)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = yText,
                        onValueChange = { yText = it; errorMsg = null },
                        label = { Text("Local Y (in)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                }
                OutlinedTextField(
                    value = rotText,
                    onValueChange = { rotText = it; errorMsg = null },
                    label = { Text("Rotation (degrees)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )
                if (errorMsg != null) {
                    Text(errorMsg!!, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val xVal = xText.trim().toDoubleOrNull()
                    val yVal = yText.trim().toDoubleOrNull()
                    val rotVal = rotText.trim().toDoubleOrNull() ?: 0.0
                    if (xVal == null || !xVal.isFinite() || yVal == null || !yVal.isFinite() || !rotVal.isFinite()) {
                        errorMsg = "Enter valid finite coordinates and rotation."
                    } else {
                        onConfirmPlacement(xVal, yVal, rotVal)
                    }
                }
            ) { Text("Save Placement") }
        },
        dismissButton = {
            Row {
                if (building.isPlaced) {
                    TextButton(onClick = { onConfirmPlacement(null, null, building.rotationDegrees) }) {
                        Text("Clear")
                    }
                }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        }
    )
}

@Composable
internal fun AreaOverlaysManagerDialog(
    scene: Area3dScene,
    onDismiss: () -> Unit,
    onAddPointManual: () -> Unit,
    onSelectBuilding: (MemoryPalaceBuilding) -> Unit,
    onPlaceBuilding: (MemoryPalaceBuilding) -> Unit,
    onSelectPoint: (AreaPoint) -> Unit,
    onSelectPath: (AreaPath) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("mp_area_3d_manage_dialog"),
        title = { Text("Area Contents & Overlays") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 390.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Area Points (${scene.points.size})",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = TextDarkPrimary
                    )
                    TextButton(onClick = onAddPointManual) {
                        Icon(Icons.Filled.AddLocationAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Add Point")
                    }
                }
                if (scene.points.isEmpty()) {
                    Text("No Area Points yet.", style = MaterialTheme.typography.bodySmall, color = TextDarkSecondary)
                } else {
                    scene.points.forEach { pt ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, SurfaceBorderLight),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(pt.name, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium), color = TextDarkPrimary)
                                    Text("${pt.category.displayLabel} · ${formatInchesAsFeetLabel(pt.localXInches)}", style = MaterialTheme.typography.labelSmall, color = TextDarkSecondary)
                                }
                                TextButton(onClick = { onSelectPoint(pt) }) { Text("Inspect") }
                            }
                        }
                    }
                }

                HorizontalDivider(color = SurfaceBorderLight)
                Text(
                    text = "Area Paths & Roads (${scene.paths.size})",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = TextDarkPrimary
                )
                if (scene.paths.isEmpty()) {
                    Text("Use Draw Path mode to create a connected path.", style = MaterialTheme.typography.bodySmall, color = TextDarkSecondary)
                } else {
                    scene.paths.forEach { path ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, SurfaceBorderLight),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(path.name, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium), color = TextDarkPrimary)
                                    Text("${path.pathType.displayLabel} · ${path.vertices.size} vertices", style = MaterialTheme.typography.labelSmall, color = TextDarkSecondary)
                                }
                                TextButton(onClick = { onSelectPath(path) }) { Text("Inspect") }
                            }
                        }
                    }
                }

                HorizontalDivider(color = SurfaceBorderLight)
                val placedCount = scene.renderedBuildings.count { it.isPlacedInArea }
                Text(
                    text = "Buildings ($placedCount placed, ${scene.unplacedBuildings.size} unplaced)",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = TextDarkPrimary
                )
                scene.renderedBuildings.filter { it.isPlacedInArea }.forEach { fp ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(fp.building.name, style = MaterialTheme.typography.bodyMedium, color = TextDarkPrimary, modifier = Modifier.weight(1f))
                        TextButton(onClick = { onSelectBuilding(fp.building) }) { Text("Inspect") }
                    }
                }
                scene.unplacedBuildings.forEach { ub ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(ub.building.name, style = MaterialTheme.typography.bodyMedium, color = TextDarkPrimary)
                            Text("Unplaced (no Area coordinates saved)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
                        }
                        TextButton(onClick = { onPlaceBuilding(ub.building) }) { Text("Place") }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}
