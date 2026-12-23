package com.example.ui.memorypalace

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.habits.HabitItemModel
import com.example.data.memorypalace.BlueprintOpeningType
import com.example.data.memorypalace.CeilingRoofType
import com.example.data.memorypalace.DimensionSource
import com.example.data.memorypalace.MemoryPalaceBlueprintGeometry
import com.example.data.memorypalace.Room3dPickTarget
import com.example.data.memorypalace.Room3dScene
import com.example.data.memorypalace.SpatialElementLink
import com.example.data.memorypalace.SpatialElementType
import com.example.data.memorypalace.SpatialLinkType
import com.example.data.notes.NoteRecord
import com.example.data.notes.NoteType
import com.example.ui.theme.SurfaceBorderLight
import com.example.ui.theme.TextDarkPrimary
import com.example.ui.theme.TextDarkSecondary

enum class LinkedTargetStatus(val label: String) {
    ACTIVE("Active"),
    ARCHIVED("Archived"),
    DELETED("Deleted"),
    MISSING("Missing")
}

data class ResolvedSpatialLink(
    val link: SpatialElementLink,
    val title: String,
    val subtitle: String,
    val status: LinkedTargetStatus
)

fun formatElementTitle(scene: Room3dScene, elementType: SpatialElementType, elementId: String): String =
    when (elementType) {
        SpatialElementType.ROOM -> scene.roomName.ifBlank { "Room" }
        SpatialElementType.WALL -> {
            val info = scene.wallInfoById[elementId]
            if (info != null) {
                "Wall (${MemoryPalaceBlueprintGeometry.formatHeightInchesReadable(info.lengthFeet * 12.0)})"
            } else {
                "Wall"
            }
        }
        SpatialElementType.OPENING -> {
            val info = scene.openingInfoById[elementId]
            when (info?.type) {
                BlueprintOpeningType.DOOR -> "Door (${info.widthInches}\" wide)"
                BlueprintOpeningType.WINDOW -> "Window (${info.widthInches}\" wide)"
                null -> "Opening"
            }
        }
        SpatialElementType.FURNITURE -> {
            val info = scene.furnitureInfoById[elementId]
            when {
                info == null -> "Furniture"
                info.label.isNotBlank() -> info.label
                else -> info.category.displayLabel
            }
        }
    }

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Room3dElementInfoCard(
    scene: Room3dScene,
    target: Room3dPickTarget,
    links: List<ResolvedSpatialLink>,
    onEdit: () -> Unit,
    onAddNote: () -> Unit,
    onAddTask: () -> Unit,
    onOpenNote: (String) -> Unit,
    onUnlink: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val title = remember(scene, target) {
        formatElementTitle(scene, target.elementType, target.elementId)
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag("mp_3d_info_card"),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 4.dp,
        shadowElevation = 6.dp,
        border = androidx.compose.foundation.BorderStroke(0.75.dp, SurfaceBorderLight)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 320.dp)
                .verticalScroll(rememberScrollState())
                .padding(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = target.elementType.displayLabel,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = title,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextDarkPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = onEdit,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("mp_3d_info_edit_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Edit,
                        contentDescription = stringResource(id = R.string.mp_3d_edit_cd),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("mp_3d_info_close_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = stringResource(id = R.string.mp_3d_close_cd),
                        tint = TextDarkSecondary
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
            ElementSpecsContent(scene = scene, target = target)

            if (links.isNotEmpty()) {
                Spacer(modifier = Modifier.height(10.dp))
                HorizontalDivider(color = SurfaceBorderLight)
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringResource(id = R.string.mp_3d_linked_items_label),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextDarkSecondary
                )
                Spacer(modifier = Modifier.height(4.dp))
                for (item in links) {
                    val isNote = item.link.linkType == SpatialLinkType.NOTE
                    val canOpenNote = isNote && item.status != LinkedTargetStatus.MISSING &&
                        item.status != LinkedTargetStatus.DELETED
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .then(
                                if (canOpenNote) {
                                    Modifier.clickable { onOpenNote(item.link.targetId) }
                                } else {
                                    Modifier
                                }
                            )
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (isNote) Icons.Outlined.Description else Icons.Outlined.CheckCircle,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = if (item.status == LinkedTargetStatus.ACTIVE) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                TextDarkSecondary
                            }
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.title,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                color = if (item.status == LinkedTargetStatus.ACTIVE) TextDarkPrimary else TextDarkSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (item.status == LinkedTargetStatus.ACTIVE) item.subtitle else "${item.status.label} · ${item.subtitle}",
                                fontSize = 11.sp,
                                color = TextDarkSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(
                            onClick = { onUnlink(item.link.id) },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.DeleteOutline,
                                contentDescription = stringResource(id = R.string.mp_3d_unlink_cd),
                                tint = TextDarkSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                OutlinedButton(
                    onClick = onAddNote,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("mp_3d_info_add_note_button")
                ) {
                    Icon(Icons.Outlined.Description, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(id = R.string.mp_3d_action_note))
                }
                OutlinedButton(
                    onClick = onAddTask,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("mp_3d_info_add_task_button")
                ) {
                    Icon(Icons.Outlined.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(id = R.string.mp_3d_action_task))
                }
            }
        }
    }
}

@Composable
private fun ElementSpecsContent(scene: Room3dScene, target: Room3dPickTarget) {
    when (target.elementType) {
        SpatialElementType.ROOM -> {
            val v = scene.verticalConfig
            SpecRow("Footprint", "${scene.dimensions.widthGridUnits} ft × ${scene.dimensions.heightGridUnits} ft")
            SpecRow(
                "Wall height",
                formatHeightWithSource(v.wallHeightInches, v.wallHeightIsEstimated, scene.fullWallHeightFeet, scene.roomWallHeightSource)
            )
            SpecRow("Ceiling / roof", v.ceilingRoofType.displayLabel)
            if (v.ceilingRoofType != CeilingRoofType.NONE) {
                SpecRow(
                    "Ceiling height",
                    formatHeightWithSource(
                        v.ceilingHeightInches,
                        v.ceilingHeightIsEstimated,
                        scene.ceilingInfo.resolvedCeilingFeet,
                        scene.ceilingInfo.ceilingSource
                    )
                )
            }
            if (v.ceilingRoofType == CeilingRoofType.ROOF_SLOPED) {
                SpecRow(
                    "Roof peak",
                    formatHeightWithSource(
                        v.roofPeakHeightInches,
                        v.roofPeakHeightIsEstimated,
                        scene.ceilingInfo.resolvedRoofPeakFeet ?: scene.ceilingInfo.resolvedCeilingFeet,
                        scene.ceilingInfo.roofPeakSource
                    )
                )
            }
            if (scene.roomDescription.isNotBlank()) {
                SpecRow("Notes", scene.roomDescription)
            }
        }
        SpatialElementType.WALL -> {
            val w = scene.wallInfoById[target.elementId] ?: return
            SpecRow("Length", MemoryPalaceBlueprintGeometry.formatHeightInchesReadable(w.lengthFeet * 12.0))
            SpecRow("Thickness", MemoryPalaceBlueprintGeometry.formatHeightInchesReadable(w.thicknessFeet * 12.0))
            SpecRow("Height", formatHeightWithSource(w.heightInches, w.heightIsEstimated, w.resolvedHeightFeet, w.heightSource))
            if (w.material.isNotBlank()) SpecRow("Material", w.material)
            if (w.description.isNotBlank()) SpecRow("Description", w.description)
        }
        SpatialElementType.OPENING -> {
            val o = scene.openingInfoById[target.elementId] ?: return
            SpecRow("Type", o.type.displayLabel)
            SpecRow("Width", MemoryPalaceBlueprintGeometry.formatHeightInchesReadable(o.widthInches.toDouble()))
            SpecRow(
                "Sill to head",
                "${MemoryPalaceBlueprintGeometry.formatHeightInchesReadable(o.resolvedSillFeet * 12.0)} – " +
                    MemoryPalaceBlueprintGeometry.formatHeightInchesReadable(o.resolvedHeadFeet * 12.0) +
                    sourceSuffix(o.heightSource)
            )
            if (o.type == BlueprintOpeningType.DOOR) {
                SpecRow("Walkable", if (o.isPassableInFirstPerson) "Yes (first-person)" else "Blocked (too narrow/low)")
            }
            if (o.propertiesText.isNotBlank()) SpecRow("Details", o.propertiesText)
        }
        SpatialElementType.FURNITURE -> {
            val f = scene.furnitureInfoById[target.elementId] ?: return
            SpecRow("Category", f.category.displayLabel)
            SpecRow("Footprint", "${f.tileCount} sq ft")
            SpecRow("Height", formatHeightWithSource(f.heightInches, f.heightIsEstimated, f.resolvedHeightFeet, f.heightSource))
            if (f.propertiesText.isNotBlank()) SpecRow("Details", f.propertiesText)
        }
    }
}

private fun formatHeightWithSource(
    persistedInches: Double?,
    isEstimated: Boolean,
    resolvedFeet: Float,
    source: DimensionSource
): String = if (persistedInches != null) {
    MemoryPalaceBlueprintGeometry.formatHeightInchesReadable(persistedInches, isEstimated)
} else {
    "Unknown (default ${MemoryPalaceBlueprintGeometry.formatHeightInchesReadable(resolvedFeet * 12.0)})" +
        if (source == DimensionSource.ESTIMATED) " (Est.)" else ""
}

private fun sourceSuffix(source: DimensionSource): String = when (source) {
    DimensionSource.EXACT -> ""
    DimensionSource.ESTIMATED -> " (Est.)"
    DimensionSource.UNKNOWN_FALLBACK -> " (Default)"
}

@Composable
private fun SpecRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            color = TextDarkSecondary,
            modifier = Modifier.padding(end = 12.dp)
        )
        Text(
            text = value,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = TextDarkPrimary
        )
    }
}

/**
 * Exact 3-action long-press menu: (1) Information, (2) Note, (3) Task.
 */
@Composable
fun Room3dLongPressMenuDialog(
    title: String,
    subtitle: String,
    onInformation: () -> Unit,
    onNote: () -> Unit,
    onTask: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("mp_3d_long_press_menu"),
        title = {
            Column {
                Text(text = title, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Text(text = subtitle, fontSize = 12.sp, color = TextDarkSecondary)
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                MenuOptionRow(
                    icon = Icons.Outlined.Info,
                    label = stringResource(id = R.string.mp_3d_action_information),
                    tag = "mp_3d_menu_information",
                    onClick = onInformation
                )
                MenuOptionRow(
                    icon = Icons.Outlined.Description,
                    label = stringResource(id = R.string.mp_3d_action_note),
                    tag = "mp_3d_menu_note",
                    onClick = onNote
                )
                MenuOptionRow(
                    icon = Icons.Outlined.CheckCircle,
                    label = stringResource(id = R.string.mp_3d_action_task),
                    tag = "mp_3d_menu_task",
                    onClick = onTask
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(id = R.string.mp_3d_close_cd))
            }
        }
    )
}

@Composable
private fun MenuOptionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tag: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 10.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Spacer(modifier = Modifier.width(12.dp))
        Text(text = label, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = TextDarkPrimary)
    }
}

@Composable
fun Room3dRoomEditDialog(
    scene: Room3dScene,
    onSave: (
        wallHeightInches: Double?,
        wallHeightEst: Boolean,
        ceilingRoofType: CeilingRoofType,
        ceilingHeightInches: Double?,
        ceilingHeightEst: Boolean,
        roofPeakHeightInches: Double?,
        roofPeakEst: Boolean,
        description: String
    ) -> Unit,
    onDismiss: () -> Unit
) {
    val v = scene.verticalConfig
    var wallHeight by remember { mutableStateOf(v.wallHeightInches?.let(::formatRawNumber).orEmpty()) }
    var wallEst by remember { mutableStateOf(v.wallHeightIsEstimated) }
    var roofType by remember { mutableStateOf(v.ceilingRoofType) }
    var ceilingHeight by remember { mutableStateOf(v.ceilingHeightInches?.let(::formatRawNumber).orEmpty()) }
    var ceilingEst by remember { mutableStateOf(v.ceilingHeightIsEstimated) }
    var peakHeight by remember { mutableStateOf(v.roofPeakHeightInches?.let(::formatRawNumber).orEmpty()) }
    var peakEst by remember { mutableStateOf(v.roofPeakHeightIsEstimated) }
    var description by remember { mutableStateOf(v.description) }
    var errorText by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit Room Details") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "Leave height blank to keep Unknown. Canonical unit: inches.",
                    fontSize = 12.sp,
                    color = TextDarkSecondary
                )
                OutlinedTextField(
                    value = wallHeight,
                    onValueChange = { wallHeight = it; errorText = null },
                    label = { Text("Wall height (inches)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                EstimatedToggleRow("Wall height is estimated", wallEst) { wallEst = it }

                Text("Ceiling / Roof", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TextDarkSecondary)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (option in CeilingRoofType.entries) {
                        FilterChip(
                            selected = roofType == option,
                            onClick = { roofType = option },
                            label = {
                                Text(
                                    when (option) {
                                        CeilingRoofType.NONE -> "None"
                                        CeilingRoofType.FLAT_CEILING -> "Flat"
                                        CeilingRoofType.ROOF_SLOPED -> "Pitched"
                                    },
                                    maxLines = 1
                                )
                            },
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                    }
                }

                if (roofType != CeilingRoofType.NONE) {
                    OutlinedTextField(
                        value = ceilingHeight,
                        onValueChange = { ceilingHeight = it; errorText = null },
                        label = { Text("Ceiling / eave height (in)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    EstimatedToggleRow("Ceiling height is estimated", ceilingEst) { ceilingEst = it }
                }

                if (roofType == CeilingRoofType.ROOF_SLOPED) {
                    OutlinedTextField(
                        value = peakHeight,
                        onValueChange = { peakHeight = it; errorText = null },
                        label = { Text("Roof peak height (in)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    EstimatedToggleRow("Roof peak is estimated", peakEst) { peakEst = it }
                }

                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Description / notes") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
                if (errorText != null) {
                    Text(errorText.orEmpty(), fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val w = parseOptionalDouble(wallHeight)
                    val c = parseOptionalDouble(ceilingHeight)
                    val p = parseOptionalDouble(peakHeight)
                    if (wallHeight.isNotBlank() && w == null ||
                        ceilingHeight.isNotBlank() && c == null ||
                        peakHeight.isNotBlank() && p == null
                    ) {
                        errorText = "Enter valid numbers in inches or leave blank."
                        return@Button
                    }
                    onSave(w, wallEst, roofType, c, ceilingEst, p, peakEst, description)
                },
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Cancel")
            }
        }
    )
}

@Composable
fun Room3dWallEditDialog(
    scene: Room3dScene,
    wallId: String,
    onSave: (heightInches: Double?, isEstimated: Boolean, material: String, description: String) -> Unit,
    onDismiss: () -> Unit
) {
    val info = scene.wallInfoById[wallId] ?: return
    var height by remember { mutableStateOf(info.heightInches?.let(::formatRawNumber).orEmpty()) }
    var isEst by remember { mutableStateOf(info.heightIsEstimated) }
    var material by remember { mutableStateOf(info.material) }
    var description by remember { mutableStateOf(info.description) }
    var errorText by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit Wall Details") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = height,
                    onValueChange = { height = it; errorText = null },
                    label = { Text("Height (in, blank = Room default)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                EstimatedToggleRow("Height is estimated", isEst) { isEst = it }
                OutlinedTextField(
                    value = material,
                    onValueChange = { material = it },
                    label = { Text("Material") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Description") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
                if (errorText != null) {
                    Text(errorText.orEmpty(), fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val h = parseOptionalDouble(height)
                    if (height.isNotBlank() && h == null) {
                        errorText = "Enter a valid number in inches or leave blank."
                        return@Button
                    }
                    onSave(h, isEst, material, description)
                },
                modifier = Modifier.heightIn(min = 48.dp)
            ) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Cancel") }
        }
    )
}

@Composable
fun Room3dOpeningEditDialog(
    scene: Room3dScene,
    openingId: String,
    onSave: (
        heightInches: Double?,
        sillHeightInches: Double?,
        headHeightInches: Double?,
        isEstimated: Boolean,
        propertiesText: String
    ) -> Unit,
    onDismiss: () -> Unit
) {
    val info = scene.openingInfoById[openingId] ?: return
    var height by remember { mutableStateOf(info.heightInches?.let(::formatRawNumber).orEmpty()) }
    var sill by remember { mutableStateOf(info.sillHeightInches?.let(::formatRawNumber).orEmpty()) }
    var head by remember { mutableStateOf(info.headHeightInches?.let(::formatRawNumber).orEmpty()) }
    var isEst by remember { mutableStateOf(info.heightIsEstimated) }
    var props by remember { mutableStateOf(info.propertiesText) }
    var errorText by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit ${info.type.displayLabel} Details") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Leave blank for Unknown. Values in inches.", fontSize = 12.sp, color = TextDarkSecondary)
                OutlinedTextField(
                    value = height,
                    onValueChange = { height = it; errorText = null },
                    label = { Text("Opening height (in)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = sill,
                    onValueChange = { sill = it; errorText = null },
                    label = { Text("Sill height from floor (in)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = head,
                    onValueChange = { head = it; errorText = null },
                    label = { Text("Head height from floor (in)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                EstimatedToggleRow("Dimensions are estimated", isEst) { isEst = it }
                OutlinedTextField(
                    value = props,
                    onValueChange = { props = it },
                    label = { Text("Details / notes") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
                if (errorText != null) {
                    Text(errorText.orEmpty(), fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val h = parseOptionalDouble(height)
                    val s = parseOptionalDouble(sill)
                    val hd = parseOptionalDouble(head)
                    if ((height.isNotBlank() && h == null) ||
                        (sill.isNotBlank() && s == null) ||
                        (head.isNotBlank() && hd == null)
                    ) {
                        errorText = "Enter valid numbers in inches or leave blank."
                        return@Button
                    }
                    onSave(h, s, hd, isEst, props)
                },
                modifier = Modifier.heightIn(min = 48.dp)
            ) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Cancel") }
        }
    )
}

@Composable
fun Room3dFurnitureEditDialog(
    scene: Room3dScene,
    furnitureId: String,
    onSave: (heightInches: Double?, isEstimated: Boolean, label: String, propertiesText: String) -> Unit,
    onDismiss: () -> Unit
) {
    val info = scene.furnitureInfoById[furnitureId] ?: return
    var label by remember { mutableStateOf(info.label) }
    var height by remember { mutableStateOf(info.heightInches?.let(::formatRawNumber).orEmpty()) }
    var isEst by remember { mutableStateOf(info.heightIsEstimated) }
    var props by remember { mutableStateOf(info.propertiesText) }
    var errorText by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit ${info.category.displayLabel}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("Custom label") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = height,
                    onValueChange = { height = it; errorText = null },
                    label = { Text("Height (in, blank = Unknown)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                EstimatedToggleRow("Height is estimated", isEst) { isEst = it }
                OutlinedTextField(
                    value = props,
                    onValueChange = { props = it },
                    label = { Text("Details / notes") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
                if (errorText != null) {
                    Text(errorText.orEmpty(), fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val h = parseOptionalDouble(height)
                    if (height.isNotBlank() && h == null) {
                        errorText = "Enter a valid number in inches or leave blank."
                        return@Button
                    }
                    onSave(h, isEst, label, props)
                },
                modifier = Modifier.heightIn(min = 48.dp)
            ) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Cancel") }
        }
    )
}

@Composable
fun Room3dNoteLinkDialog(
    elementTitle: String,
    activeNotes: List<NoteRecord>,
    onCreateNote: (NoteType) -> Unit,
    onLinkExistingNote: (String) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Link Note to $elementTitle") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Create new Note (saved in Notes):", fontSize = 12.sp, color = TextDarkSecondary)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { onCreateNote(NoteType.TEXT) },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    ) { Text("Text Note") }
                    OutlinedButton(
                        onClick = { onCreateNote(NoteType.CHECKLIST) },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    ) { Text("Checklist") }
                }
                HorizontalDivider(color = SurfaceBorderLight)
                Text("Or link an existing Note:", fontSize = 12.sp, color = TextDarkSecondary)
                if (activeNotes.isEmpty()) {
                    Text("No active notes yet.", fontSize = 13.sp, color = TextDarkSecondary)
                } else {
                    for (note in activeNotes.take(25)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clickable { onLinkExistingNote(note.id) }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Outlined.Description, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = note.title.ifBlank { note.body.lineSequence().firstOrNull().orEmpty().ifBlank { "Untitled Note" } },
                                fontSize = 14.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = TextDarkPrimary
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Cancel") }
        }
    )
}

@Composable
fun Room3dTaskLinkDialog(
    elementTitle: String,
    activeTasks: List<HabitItemModel>,
    onCreateTask: (name: String, quota: Int, unit: String) -> Unit,
    onLinkExistingTask: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf("") }
    var quota by remember { mutableStateOf("1") }
    var unit by remember { mutableStateOf("done") }
    var errorText by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Link Task to $elementTitle") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 380.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Create new Task (saved in Tasks):", fontSize = 12.sp, color = TextDarkSecondary)
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; errorText = null },
                    label = { Text("Task title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = quota,
                        onValueChange = { quota = it.filter(Char::isDigit); errorText = null },
                        label = { Text("Target") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = unit,
                        onValueChange = { unit = it },
                        label = { Text("Unit") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                if (errorText != null) {
                    Text(errorText.orEmpty(), fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                }
                Button(
                    onClick = {
                        val trimmed = name.trim()
                        val q = quota.toIntOrNull() ?: 0
                        if (trimmed.isEmpty() || q <= 0) {
                            errorText = "Enter a title and target count >= 1."
                            return@Button
                        }
                        onCreateTask(trimmed, q, unit.trim().ifBlank { "step" })
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                ) {
                    Text("Create & Link Task")
                }

                HorizontalDivider(color = SurfaceBorderLight)
                Text("Or link an existing Task:", fontSize = 12.sp, color = TextDarkSecondary)
                if (activeTasks.isEmpty()) {
                    Text("No active tasks yet.", fontSize = 13.sp, color = TextDarkSecondary)
                } else {
                    for (task in activeTasks.take(25)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clickable { onLinkExistingTask(task.id) }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Outlined.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = task.name,
                                fontSize = 14.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = TextDarkPrimary
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Cancel") }
        }
    )
}

@Composable
private fun EstimatedToggleRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable { onCheckedChange(!checked) },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
        Spacer(Modifier.width(4.dp))
        Text(text = label, fontSize = 13.sp, color = TextDarkPrimary)
    }
}

private fun parseOptionalDouble(raw: String): Double? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return null
    return trimmed.toDoubleOrNull()?.takeIf { it.isFinite() }
}

private fun formatRawNumber(value: Double): String {
    val rounded = value.toLong()
    return if (kotlin.math.abs(value - rounded.toDouble()) < 1e-4) {
        rounded.toString()
    } else {
        "%.2f".format(value).trimEnd('0').trimEnd('.')
    }
}
