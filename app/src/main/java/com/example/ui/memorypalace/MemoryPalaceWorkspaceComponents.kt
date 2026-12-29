package com.example.ui.memorypalace

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ListAlt
import androidx.compose.material.icons.automirrored.outlined.ListAlt
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Apartment
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.MeetingRoom
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Terrain
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material.icons.outlined.Apartment
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CropFree
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.GridOn
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Terrain
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.memorypalace.MemoryPalaceAreaNode
import com.example.data.memorypalace.MemoryPalaceBuildingNode
import com.example.data.memorypalace.MemoryPalaceFloorNode
import com.example.data.memorypalace.MemoryPalaceRoom
import com.example.data.memorypalace.RoomBlueprintSummary
import com.example.ui.notes.buildConcaveCradleOutlinePath
import com.example.ui.notes.buildConcaveCradleTopPath
import com.example.ui.theme.IndicatorAlert
import com.example.ui.theme.SurfaceBorderLight
import com.example.ui.theme.SurfaceOffWhite
import com.example.ui.theme.SurfaceWhite
import com.example.ui.theme.TextDarkMuted
import com.example.ui.theme.TextDarkPrimary
import com.example.ui.theme.TextDarkSecondary

// Functional status colours reserved strictly for pending/planned badges.
private val MpPendingAmberBg = Color(0xFFFEF3C7)
private val MpPendingAmberFg = Color(0xFF92400E)

private val MP_FAB_SIZE = 56.dp
private val MP_FAB_RAISED_OFFSET = 22.dp
private val MP_CRADLE_HALF_SPAN = 46.dp
private val MP_CRADLE_DEPTH = 38.dp
private val MP_BAR_CONTENT_HEIGHT = 62.dp
private val MP_CENTER_CRADLE_SPACER_WIDTH = 72.dp

/**
 * Five-slot Notes-style sculpted Memory Palace bottom navigation bar:
 * Left: List | Buildings   Center: Raised dark sky-blue + inside concave cradle   Right: Terrain | More
 */
@Composable
fun MemoryPalaceFiveSlotBottomBar(
    activeTab: MemoryPalaceBottomTab,
    onSelectTab: (MemoryPalaceBottomTab) -> Unit,
    onAddClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val halfSpanPx = with(density) { MP_CRADLE_HALF_SPAN.toPx() }
    val depthPx = with(density) { MP_CRADLE_DEPTH.toPx() }

    val sculptedBarShape = remember(halfSpanPx, depthPx) {
        GenericShape { size, _ ->
            buildConcaveCradleOutlinePath(
                width = size.width,
                height = size.height,
                halfSpanPx = halfSpanPx,
                depthPx = depthPx,
                path = this
            )
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .testTag("mp_bottom_bar_container")
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = MP_FAB_RAISED_OFFSET)
                .align(Alignment.BottomCenter)
                .testTag("mp_bottom_bar_surface"),
            shape = sculptedBarShape,
            color = Color.White,
            tonalElevation = 0.dp,
            shadowElevation = 8.dp
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .drawWithCache {
                        val topContourPath = buildConcaveCradleTopPath(
                            width = size.width,
                            halfSpanPx = halfSpanPx,
                            depthPx = depthPx.coerceIn(0f, (size.height - 1f).coerceAtLeast(0f))
                        )
                        val strokeStyle = Stroke(
                            width = 1.5.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                        onDrawWithContent {
                            drawContent()
                            drawPath(
                                path = topContourPath,
                                color = MemoryPalacePalette.NavContourBorder,
                                style = strokeStyle
                            )
                        }
                    }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .height(MP_BAR_CONTENT_HEIGHT)
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    MpBottomNavTabItem(
                        label = stringResource(id = R.string.mp_tab_list),
                        icon = if (activeTab == MemoryPalaceBottomTab.LIST) {
                            Icons.AutoMirrored.Filled.ListAlt
                        } else {
                            Icons.AutoMirrored.Outlined.ListAlt
                        },
                        selected = activeTab == MemoryPalaceBottomTab.LIST,
                        testTag = "mp_bottom_nav_list",
                        onClick = { onSelectTab(MemoryPalaceBottomTab.LIST) },
                        modifier = Modifier.weight(1f)
                    )

                    MpBottomNavTabItem(
                        label = stringResource(id = R.string.mp_tab_buildings),
                        icon = if (activeTab == MemoryPalaceBottomTab.BUILDINGS) {
                            Icons.Filled.Apartment
                        } else {
                            Icons.Outlined.Apartment
                        },
                        selected = activeTab == MemoryPalaceBottomTab.BUILDINGS,
                        testTag = "mp_bottom_nav_buildings",
                        onClick = { onSelectTab(MemoryPalaceBottomTab.BUILDINGS) },
                        modifier = Modifier.weight(1f)
                    )

                    Spacer(modifier = Modifier.width(MP_CENTER_CRADLE_SPACER_WIDTH))

                    MpBottomNavTabItem(
                        label = stringResource(id = R.string.mp_tab_terrain),
                        icon = if (activeTab == MemoryPalaceBottomTab.TERRAIN) {
                            Icons.Filled.Terrain
                        } else {
                            Icons.Outlined.Terrain
                        },
                        selected = activeTab == MemoryPalaceBottomTab.TERRAIN,
                        testTag = "mp_bottom_nav_terrain",
                        onClick = { onSelectTab(MemoryPalaceBottomTab.TERRAIN) },
                        modifier = Modifier.weight(1f)
                    )

                    MpBottomNavTabItem(
                        label = stringResource(id = R.string.mp_tab_more),
                        icon = if (activeTab == MemoryPalaceBottomTab.MORE) {
                            Icons.Filled.MoreHoriz
                        } else {
                            Icons.Outlined.MoreHoriz
                        },
                        selected = activeTab == MemoryPalaceBottomTab.MORE,
                        testTag = "mp_bottom_nav_more",
                        onClick = { onSelectTab(MemoryPalaceBottomTab.MORE) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        Surface(
            onClick = onAddClick,
            shape = CircleShape,
            color = MemoryPalacePalette.Accent,
            contentColor = MemoryPalacePalette.OnAccent,
            shadowElevation = 6.dp,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .size(MP_FAB_SIZE)
                .testTag("mp_bottom_nav_add")
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = stringResource(id = R.string.mp_add_button_cd),
                    modifier = Modifier.size(28.dp)
                )
            }
        }
    }
}

@Composable
private fun MpBottomNavTabItem(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val contentColor = if (selected) MemoryPalacePalette.Accent else MemoryPalacePalette.InactiveNavContent

    Column(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .semantics { this.selected = selected }
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp, horizontal = 2.dp)
            .testTag(testTag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = contentColor,
            modifier = Modifier.size(22.dp)
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = label,
            color = contentColor,
            fontSize = 10.sp,
            lineHeight = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Unified central Plus creation menu preserving Memory Palace styling and scrollability:
 * Group 1 — Building structure (exact original 4 options in order)
 * Group 2 — Terrain maps (3 planned Custom Map workflows)
 */
@Composable
fun MemoryPalacePlusMenuDialog(
    onSelectTarget: (MemoryPalaceCreateTarget) -> Unit,
    onDismiss: () -> Unit,
    onSelectTerrainType: (CustomMapCreationType) -> Unit = {}
) {
    val orderedTargets = listOf(
        MemoryPalaceCreateTarget.AREA,
        MemoryPalaceCreateTarget.BUILDING,
        MemoryPalaceCreateTarget.FLOOR,
        MemoryPalaceCreateTarget.ROOM
    )
    val orderedTerrainTypes = listOf(
        CustomMapCreationType.BLANK_GRID,
        CustomMapCreationType.IMAGE_MAP,
        CustomMapCreationType.MAIN_MAP_CUTOUT
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("mp_plus_menu_dialog"),
        title = {
            Text(
                text = stringResource(id = R.string.mp_plus_menu_title),
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = stringResource(id = R.string.mp_plus_group_building_structure),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextDarkSecondary,
                    modifier = Modifier
                        .padding(start = 2.dp)
                        .testTag("mp_plus_group_building_structure")
                )
                orderedTargets.forEach { target ->
                    val icon = when (target) {
                        MemoryPalaceCreateTarget.AREA -> Icons.Filled.Place
                        MemoryPalaceCreateTarget.BUILDING -> Icons.Filled.Apartment
                        MemoryPalaceCreateTarget.FLOOR -> Icons.Filled.Layers
                        MemoryPalaceCreateTarget.ROOM -> Icons.Filled.MeetingRoom
                    }
                    val tag = when (target) {
                        MemoryPalaceCreateTarget.AREA -> "mp_plus_add_area"
                        MemoryPalaceCreateTarget.BUILDING -> "mp_plus_add_building"
                        MemoryPalaceCreateTarget.FLOOR -> "mp_plus_add_floor"
                        MemoryPalaceCreateTarget.ROOM -> "mp_plus_add_room"
                    }
                    PlusMenuOptionRow(
                        icon = icon,
                        title = target.menuLabel,
                        subtitle = target.subtitle,
                        showPlannedBadge = false,
                        tag = tag,
                        onClick = { onSelectTarget(target) }
                    )
                }

                Spacer(modifier = Modifier.height(2.dp))
                HorizontalDivider(thickness = 0.75.dp, color = SurfaceBorderLight)
                Spacer(modifier = Modifier.height(2.dp))

                Text(
                    text = stringResource(id = R.string.mp_plus_group_terrain_maps),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextDarkSecondary,
                    modifier = Modifier
                        .padding(start = 2.dp)
                        .testTag("mp_plus_group_terrain_maps")
                )
                orderedTerrainTypes.forEach { terrainType ->
                    val icon = when (terrainType) {
                        CustomMapCreationType.BLANK_GRID -> Icons.Outlined.GridOn
                        CustomMapCreationType.IMAGE_MAP -> Icons.Outlined.Image
                        CustomMapCreationType.MAIN_MAP_CUTOUT -> Icons.Outlined.CropFree
                    }
                    val titleRes = when (terrainType) {
                        CustomMapCreationType.BLANK_GRID -> R.string.mp_plus_terrain_blank_title
                        CustomMapCreationType.IMAGE_MAP -> R.string.mp_plus_terrain_image_title
                        CustomMapCreationType.MAIN_MAP_CUTOUT -> R.string.mp_plus_terrain_cutout_title
                    }
                    val subtitleRes = when (terrainType) {
                        CustomMapCreationType.BLANK_GRID -> R.string.mp_plus_terrain_blank_subtitle
                        CustomMapCreationType.IMAGE_MAP -> R.string.mp_plus_terrain_image_subtitle
                        CustomMapCreationType.MAIN_MAP_CUTOUT -> R.string.mp_plus_terrain_cutout_subtitle
                    }
                    val tag = "mp_plus_terrain_${terrainType.tagSuffix}"
                    PlusMenuOptionRow(
                        icon = icon,
                        title = stringResource(id = titleRes),
                        subtitle = stringResource(id = subtitleRes),
                        showPlannedBadge = true,
                        tag = tag,
                        onClick = { onSelectTerrainType(terrainType) }
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(
                    text = stringResource(id = R.string.notes_action_cancel),
                    color = MemoryPalacePalette.Accent
                )
            }
        }
    )
}

@Composable
private fun PlusMenuOptionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    showPlannedBadge: Boolean,
    tag: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .testTag(tag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MemoryPalacePalette.Accent,
                modifier = Modifier.size(22.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (showPlannedBadge) {
                        Surface(
                            color = MpPendingAmberBg,
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = stringResource(id = R.string.mp_custom_maps_planned_badge),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MpPendingAmberFg,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    fontSize = 11.sp,
                    lineHeight = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
fun MemoryPalaceCreateEntityDialog(
    state: MemoryPalaceCreateDialogState,
    parentOptions: List<MemoryPalaceParentOption>,
    onNameChange: (String) -> Unit,
    onSelectParent: (parentId: String?, requireExplicitParent: Boolean) -> Unit,
    onWidthChange: (String) -> Unit,
    onHeightChange: (String) -> Unit,
    onLevelIndexChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onDismiss: () -> Unit
) {
    val parentKindLabel = when (state.target) {
        MemoryPalaceCreateTarget.AREA -> null
        MemoryPalaceCreateTarget.BUILDING -> "Parent Area"
        MemoryPalaceCreateTarget.FLOOR -> "Parent Building"
        MemoryPalaceCreateTarget.ROOM -> "Parent Floor"
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("mp_create_entity_dialog"),
        title = { Text(text = state.target.dialogTitle) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = state.name,
                    onValueChange = onNameChange,
                    singleLine = true,
                    label = { Text("${state.target.entityLabel} Name") },
                    placeholder = { Text("e.g. Reading Room, Wing A") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("mp_create_name_input")
                )

                if (parentKindLabel != null) {
                    Text(
                        text = "$parentKindLabel (optional)",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextDarkSecondary
                    )
                    if (parentOptions.isEmpty()) {
                        val missingParentMessage = when (state.target) {
                            MemoryPalaceCreateTarget.BUILDING ->
                                "No Areas exist yet. Saving as a Standalone Building, or create an Area first to nest it."
                            MemoryPalaceCreateTarget.FLOOR ->
                                "No Buildings exist yet. Saving as a Standalone Floor, or create a Building first to nest it."
                            MemoryPalaceCreateTarget.ROOM ->
                                "No Floors exist yet. Saving as a Standalone Room, or create a Floor first to nest it."
                            MemoryPalaceCreateTarget.AREA -> ""
                        }
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = SurfaceOffWhite,
                            border = BorderStroke(1.dp, SurfaceBorderLight),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("mp_create_missing_parent_notice")
                        ) {
                            Text(
                                text = missingParentMessage,
                                fontSize = 12.sp,
                                color = TextDarkSecondary,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                val isStandaloneSelected =
                                    state.selectedParentId == null && !state.requireExplicitParent
                                FilterChip(
                                    selected = isStandaloneSelected,
                                    onClick = { onSelectParent(null, false) },
                                    label = { Text("Standalone") },
                                    modifier = Modifier.testTag("mp_create_parent_standalone"),
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = MemoryPalacePalette.SoftSurface,
                                        selectedLabelColor = MemoryPalacePalette.OnSoftSurface
                                    )
                                )
                                parentOptions.forEach { option ->
                                    FilterChip(
                                        selected = state.selectedParentId == option.id,
                                        onClick = { onSelectParent(option.id, true) },
                                        label = {
                                            Text(
                                                text = option.label,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        },
                                        modifier = Modifier.testTag("mp_create_parent_${option.id}"),
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = MemoryPalacePalette.SoftSurface,
                                            selectedLabelColor = MemoryPalacePalette.OnSoftSurface
                                        )
                                    )
                                }
                            }
                        }
                    }
                }

                if (state.target == MemoryPalaceCreateTarget.FLOOR) {
                    OutlinedTextField(
                        value = state.levelIndexText,
                        onValueChange = onLevelIndexChange,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        label = { Text("Level Index (0 = Ground)") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("mp_create_level_input")
                    )
                }

                if (state.target == MemoryPalaceCreateTarget.ROOM) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = state.widthText,
                            onValueChange = onWidthChange,
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            label = { Text("Width (ft)") },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("mp_create_width_input")
                        )
                        OutlinedTextField(
                            value = state.heightText,
                            onValueChange = onHeightChange,
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            label = { Text("Length (ft)") },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("mp_create_height_input")
                        )
                    }
                }

                state.errorMessage?.let { err ->
                    Text(
                        text = err,
                        fontSize = 12.sp,
                        color = IndicatorAlert,
                        modifier = Modifier.testTag("mp_create_error_text")
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onSubmit,
                enabled = !state.isSubmitting,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MemoryPalacePalette.Accent,
                    contentColor = MemoryPalacePalette.OnAccent
                ),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("mp_create_submit_button")
            ) {
                Text(text = if (state.isSubmitting) "Saving…" else "Create")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !state.isSubmitting,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(
                    text = stringResource(id = R.string.notes_action_cancel),
                    color = MemoryPalacePalette.Accent
                )
            }
        }
    )
}

@Composable
fun MemoryPalaceExploreContent(
    uiState: MemoryPalaceWorkspaceUiState,
    onToggleArea: (String) -> Unit,
    onToggleBuilding: (String) -> Unit,
    onToggleFloor: (String) -> Unit,
    onFocusScope: (MemoryPalaceHierarchyScope) -> Unit,
    onOpenRoomBlueprint: (String) -> Unit,
    onOpen3dView: (roomId: String, roomName: String) -> Unit,
    modifier: Modifier = Modifier,
    onOpenFloor3dView: (floorId: String, floorName: String) -> Unit = { _, _ -> },
    onOpenBuilding3dView: (buildingId: String, buildingName: String) -> Unit = { _, _ -> },
    onOpenArea3dView: (areaId: String, areaName: String) -> Unit = { _, _ -> }
) {
    if (uiState.isLoading) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .testTag("mp_explore_loading"),
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator(color = MemoryPalacePalette.Accent)
        }
        return
    }

    if (!uiState.hasAnyHierarchyItems) {
        Column(
            modifier = modifier
                .fillMaxSize()
                .padding(horizontal = 32.dp)
                .testTag("mp_explore_empty_state"),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = Icons.Outlined.Explore,
                contentDescription = null,
                tint = MemoryPalacePalette.Accent,
                modifier = Modifier.size(48.dp)
            )
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = stringResource(id = R.string.mp_explore_empty_title),
                style = MaterialTheme.typography.titleMedium,
                color = TextDarkPrimary,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(id = R.string.mp_explore_empty_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = TextDarkSecondary,
                textAlign = TextAlign.Center
            )
        }
        return
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("mp_explore_tree"),
        contentPadding = PaddingValues(bottom = 24.dp)
    ) {
        if (uiState.showExploreSummaryStrip) {
            item(key = "explore_summary_strip") {
                Surface(
                    color = SurfaceWhite,
                    border = BorderStroke(0.75.dp, SurfaceBorderLight),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("mp_explore_summary_strip")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SummaryStatItem("Areas", uiState.totalAreaCount)
                        SummaryStatItem("Buildings", uiState.totalBuildingCount)
                        SummaryStatItem("Floors", uiState.totalFloorCount)
                        SummaryStatItem("Rooms", uiState.totalRoomCount)
                    }
                }
            }
        }

        if (uiState.focusedScope != MemoryPalaceHierarchyScope.All) {
            item(key = "focused_scope_banner") {
                Surface(
                    color = MemoryPalacePalette.SoftSurface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("mp_explore_focused_banner")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Context: ${uiState.focusedScope.displayLabel}",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MemoryPalacePalette.OnSoftSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = { onFocusScope(MemoryPalaceHierarchyScope.All) },
                            modifier = Modifier.heightIn(min = 36.dp)
                        ) {
                            Text("Clear", fontSize = 12.sp, color = MemoryPalacePalette.OnSoftSurface)
                        }
                    }
                }
                HorizontalDivider(thickness = 0.75.dp, color = SurfaceBorderLight)
            }
        }

        uiState.hierarchy.areas.forEach { areaNode ->
            exploreAreaItems(
                areaNode = areaNode,
                expandedAreaIds = uiState.expandedAreaIds,
                expandedBuildingIds = uiState.expandedBuildingIds,
                expandedFloorIds = uiState.expandedFloorIds,
                focusedScope = uiState.focusedScope,
                blueprintSummariesByRoomId = uiState.blueprintSummariesByRoomId,
                onToggleArea = onToggleArea,
                onToggleBuilding = onToggleBuilding,
                onToggleFloor = onToggleFloor,
                onFocusScope = onFocusScope,
                onOpenRoomBlueprint = onOpenRoomBlueprint,
                onOpen3dView = onOpen3dView,
                onOpenFloor3dView = onOpenFloor3dView,
                onOpenBuilding3dView = onOpenBuilding3dView,
                onOpenArea3dView = onOpenArea3dView
            )
        }

        if (uiState.hierarchy.standaloneBuildings.isNotEmpty()) {
            item(key = "header_standalone_buildings") {
                SectionDividerHeader(label = "Standalone Buildings")
            }
            uiState.hierarchy.standaloneBuildings.forEach { buildingNode ->
                exploreBuildingItems(
                    buildingNode = buildingNode,
                    indentLevel = 0,
                    keyPrefix = "standalone_",
                    expandedBuildingIds = uiState.expandedBuildingIds,
                    expandedFloorIds = uiState.expandedFloorIds,
                    focusedScope = uiState.focusedScope,
                    blueprintSummariesByRoomId = uiState.blueprintSummariesByRoomId,
                    onToggleBuilding = onToggleBuilding,
                    onToggleFloor = onToggleFloor,
                    onFocusScope = onFocusScope,
                    onOpenRoomBlueprint = onOpenRoomBlueprint,
                    onOpen3dView = onOpen3dView,
                    onOpenFloor3dView = onOpenFloor3dView,
                    onOpenBuilding3dView = onOpenBuilding3dView
                )
            }
        }

        if (uiState.hierarchy.standaloneFloors.isNotEmpty()) {
            item(key = "header_standalone_floors") {
                SectionDividerHeader(label = "Standalone Floors")
            }
            uiState.hierarchy.standaloneFloors.forEach { floorNode ->
                exploreFloorItems(
                    floorNode = floorNode,
                    indentLevel = 0,
                    keyPrefix = "standalone_",
                    expandedFloorIds = uiState.expandedFloorIds,
                    focusedScope = uiState.focusedScope,
                    blueprintSummariesByRoomId = uiState.blueprintSummariesByRoomId,
                    onToggleFloor = onToggleFloor,
                    onFocusScope = onFocusScope,
                    onOpenRoomBlueprint = onOpenRoomBlueprint,
                    onOpen3dView = onOpen3dView,
                    onOpenFloor3dView = onOpenFloor3dView
                )
            }
        }

        if (uiState.hierarchy.standaloneRooms.isNotEmpty()) {
            item(key = "header_standalone_rooms") {
                SectionDividerHeader(label = "Standalone Rooms")
            }
            items(
                items = uiState.hierarchy.standaloneRooms,
                key = { "standalone_room_${it.id}" }
            ) { room ->
                ExploreRoomRow(
                    room = room,
                    indentLevel = 0,
                    summary = uiState.blueprintSummariesByRoomId[room.id],
                    isFocused = uiState.focusedScope == MemoryPalaceHierarchyScope.Room(room.id, room.name),
                    onFocus = {
                        onFocusScope(MemoryPalaceHierarchyScope.Room(room.id, room.name))
                    },
                    onOpenBlueprint = { onOpenRoomBlueprint(room.id) },
                    onOpen3dView = { onOpen3dView(room.id, room.name) }
                )
                HorizontalDivider(thickness = 0.75.dp, color = SurfaceBorderLight)
            }
        }
    }
}

@Composable
private fun SummaryStatItem(label: String, count: Int) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = count.toString(),
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            color = TextDarkPrimary
        )
        Text(
            text = label,
            fontSize = 11.sp,
            color = TextDarkMuted
        )
    }
}

@Composable
private fun SectionDividerHeader(label: String) {
    Surface(
        color = SurfaceOffWhite,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = TextDarkSecondary,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
        )
    }
    HorizontalDivider(thickness = 0.75.dp, color = SurfaceBorderLight)
}

private fun LazyListScope.exploreAreaItems(
    areaNode: MemoryPalaceAreaNode,
    expandedAreaIds: Set<String>,
    expandedBuildingIds: Set<String>,
    expandedFloorIds: Set<String>,
    focusedScope: MemoryPalaceHierarchyScope,
    blueprintSummariesByRoomId: Map<String, RoomBlueprintSummary>,
    onToggleArea: (String) -> Unit,
    onToggleBuilding: (String) -> Unit,
    onToggleFloor: (String) -> Unit,
    onFocusScope: (MemoryPalaceHierarchyScope) -> Unit,
    onOpenRoomBlueprint: (String) -> Unit,
    onOpen3dView: (roomId: String, roomName: String) -> Unit,
    onOpenFloor3dView: (floorId: String, floorName: String) -> Unit,
    onOpenBuilding3dView: (buildingId: String, buildingName: String) -> Unit,
    onOpenArea3dView: (areaId: String, areaName: String) -> Unit
) {
    val area = areaNode.area
    val isExpanded = area.id in expandedAreaIds
    item(key = "area_${area.id}") {
        val isFocused = focusedScope == MemoryPalaceHierarchyScope.Area(area.id, area.name)
        HierarchyContainerRow(
            title = area.name,
            subtitle = "${areaNode.buildings.size} building(s)",
            icon = Icons.Filled.Place,
            indentLevel = 0,
            isExpanded = isExpanded,
            isFocused = isFocused,
            rowTag = "mp_area_node_${area.id}",
            toggleTag = "mp_area_toggle_${area.id}",
            onToggleExpand = { onToggleArea(area.id) },
            onSelectFocus = { onFocusScope(MemoryPalaceHierarchyScope.Area(area.id, area.name)) },
            trailingAction = {
                OutlinedButton(
                    onClick = { onOpenArea3dView(area.id, area.name) },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("mp_open_area_3d_${area.id}")
                ) {
                    Icon(
                        imageVector = Icons.Filled.ViewInAr,
                        contentDescription = stringResource(id = R.string.mp_area_3d_open_cd),
                        modifier = Modifier.size(16.dp),
                        tint = TextDarkSecondary
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("3D", fontSize = 12.sp, color = TextDarkSecondary)
                }
            }
        )
        HorizontalDivider(thickness = 0.75.dp, color = SurfaceBorderLight)
    }

    if (isExpanded) {
        if (areaNode.buildings.isEmpty()) {
            item(key = "area_empty_${area.id}") {
                EmptyChildNoticeRow(text = "No Buildings in this Area yet.", indentLevel = 1)
            }
        } else {
            areaNode.buildings.forEach { buildingNode ->
                exploreBuildingItems(
                    buildingNode = buildingNode,
                    indentLevel = 1,
                    keyPrefix = "",
                    expandedBuildingIds = expandedBuildingIds,
                    expandedFloorIds = expandedFloorIds,
                    focusedScope = focusedScope,
                    blueprintSummariesByRoomId = blueprintSummariesByRoomId,
                    onToggleBuilding = onToggleBuilding,
                    onToggleFloor = onToggleFloor,
                    onFocusScope = onFocusScope,
                    onOpenRoomBlueprint = onOpenRoomBlueprint,
                    onOpen3dView = onOpen3dView,
                    onOpenFloor3dView = onOpenFloor3dView,
                    onOpenBuilding3dView = onOpenBuilding3dView
                )
            }
        }
    }
}

private fun LazyListScope.exploreBuildingItems(
    buildingNode: MemoryPalaceBuildingNode,
    indentLevel: Int,
    keyPrefix: String,
    expandedBuildingIds: Set<String>,
    expandedFloorIds: Set<String>,
    focusedScope: MemoryPalaceHierarchyScope,
    blueprintSummariesByRoomId: Map<String, RoomBlueprintSummary>,
    onToggleBuilding: (String) -> Unit,
    onToggleFloor: (String) -> Unit,
    onFocusScope: (MemoryPalaceHierarchyScope) -> Unit,
    onOpenRoomBlueprint: (String) -> Unit,
    onOpen3dView: (roomId: String, roomName: String) -> Unit,
    onOpenFloor3dView: (floorId: String, floorName: String) -> Unit,
    onOpenBuilding3dView: (buildingId: String, buildingName: String) -> Unit
) {
    val building = buildingNode.building
    val isExpanded = building.id in expandedBuildingIds
    item(key = "${keyPrefix}building_${building.id}") {
        val isFocused = focusedScope == MemoryPalaceHierarchyScope.Building(building.id, building.name)
        HierarchyContainerRow(
            title = building.name,
            subtitle = "${buildingNode.floors.size} floor(s)",
            icon = Icons.Filled.Apartment,
            indentLevel = indentLevel,
            isExpanded = isExpanded,
            isFocused = isFocused,
            rowTag = "mp_building_node_${building.id}",
            toggleTag = "mp_building_toggle_${building.id}",
            onToggleExpand = { onToggleBuilding(building.id) },
            onSelectFocus = {
                onFocusScope(MemoryPalaceHierarchyScope.Building(building.id, building.name))
            },
            trailingAction = {
                OutlinedButton(
                    onClick = { onOpenBuilding3dView(building.id, building.name) },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("mp_open_building_3d_${building.id}")
                ) {
                    Icon(
                        imageVector = Icons.Filled.ViewInAr,
                        contentDescription = stringResource(id = R.string.mp_building_3d_open_cd),
                        modifier = Modifier.size(16.dp),
                        tint = TextDarkSecondary
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("3D", fontSize = 12.sp, color = TextDarkSecondary)
                }
            }
        )
        HorizontalDivider(thickness = 0.75.dp, color = SurfaceBorderLight)
    }

    if (isExpanded) {
        if (buildingNode.floors.isEmpty()) {
            item(key = "${keyPrefix}building_empty_${building.id}") {
                EmptyChildNoticeRow(text = "No Floors in this Building yet.", indentLevel = indentLevel + 1)
            }
        } else {
            buildingNode.floors.forEach { floorNode ->
                exploreFloorItems(
                    floorNode = floorNode,
                    indentLevel = indentLevel + 1,
                    keyPrefix = "",
                    expandedFloorIds = expandedFloorIds,
                    focusedScope = focusedScope,
                    blueprintSummariesByRoomId = blueprintSummariesByRoomId,
                    onToggleFloor = onToggleFloor,
                    onFocusScope = onFocusScope,
                    onOpenRoomBlueprint = onOpenRoomBlueprint,
                    onOpen3dView = onOpen3dView,
                    onOpenFloor3dView = onOpenFloor3dView
                )
            }
        }
    }
}

private fun LazyListScope.exploreFloorItems(
    floorNode: MemoryPalaceFloorNode,
    indentLevel: Int,
    keyPrefix: String,
    expandedFloorIds: Set<String>,
    focusedScope: MemoryPalaceHierarchyScope,
    blueprintSummariesByRoomId: Map<String, RoomBlueprintSummary>,
    onToggleFloor: (String) -> Unit,
    onFocusScope: (MemoryPalaceHierarchyScope) -> Unit,
    onOpenRoomBlueprint: (String) -> Unit,
    onOpen3dView: (roomId: String, roomName: String) -> Unit,
    onOpenFloor3dView: (floorId: String, floorName: String) -> Unit
) {
    val floor = floorNode.floor
    val isExpanded = floor.id in expandedFloorIds
    item(key = "${keyPrefix}floor_${floor.id}") {
        val isFocused = focusedScope == MemoryPalaceHierarchyScope.Floor(floor.id, floor.name)
        HierarchyContainerRow(
            title = floor.name,
            subtitle = "Level ${floor.levelIndex} · ${floorNode.rooms.size} room(s)",
            icon = Icons.Filled.Layers,
            indentLevel = indentLevel,
            isExpanded = isExpanded,
            isFocused = isFocused,
            rowTag = "mp_floor_node_${floor.id}",
            toggleTag = "mp_floor_toggle_${floor.id}",
            onToggleExpand = { onToggleFloor(floor.id) },
            onSelectFocus = { onFocusScope(MemoryPalaceHierarchyScope.Floor(floor.id, floor.name)) },
            trailingAction = {
                OutlinedButton(
                    onClick = { onOpenFloor3dView(floor.id, floor.name) },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("mp_open_floor_3d_${floor.id}")
                ) {
                    Icon(
                        imageVector = Icons.Filled.ViewInAr,
                        contentDescription = stringResource(id = R.string.mp_floor_3d_open_cd),
                        modifier = Modifier.size(16.dp),
                        tint = TextDarkSecondary
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("3D", fontSize = 12.sp, color = TextDarkSecondary)
                }
            }
        )
        HorizontalDivider(thickness = 0.75.dp, color = SurfaceBorderLight)
    }

    if (isExpanded) {
        if (floorNode.rooms.isEmpty()) {
            item(key = "${keyPrefix}floor_empty_${floor.id}") {
                EmptyChildNoticeRow(text = "No Rooms on this Floor yet.", indentLevel = indentLevel + 1)
            }
        } else {
            items(
                items = floorNode.rooms,
                key = { "room_${it.id}" }
            ) { room ->
                ExploreRoomRow(
                    room = room,
                    indentLevel = indentLevel + 1,
                    summary = blueprintSummariesByRoomId[room.id],
                    isFocused = focusedScope == MemoryPalaceHierarchyScope.Room(room.id, room.name),
                    onFocus = {
                        onFocusScope(MemoryPalaceHierarchyScope.Room(room.id, room.name))
                    },
                    onOpenBlueprint = { onOpenRoomBlueprint(room.id) },
                    onOpen3dView = { onOpen3dView(room.id, room.name) }
                )
                HorizontalDivider(thickness = 0.75.dp, color = SurfaceBorderLight)
            }
        }
    }
}

@Composable
private fun HierarchyContainerRow(
    title: String,
    subtitle: String,
    icon: ImageVector,
    indentLevel: Int,
    isExpanded: Boolean,
    isFocused: Boolean,
    rowTag: String,
    toggleTag: String,
    onToggleExpand: () -> Unit,
    onSelectFocus: () -> Unit,
    trailingAction: (@Composable () -> Unit)? = null
) {
    val startPad = (14 + indentLevel * 12).dp
    val bgColor = if (isFocused) MemoryPalacePalette.RowFocusedBg else SurfaceWhite

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(bgColor)
            .clickable(onClick = onToggleExpand)
            .heightIn(min = 52.dp)
            .padding(start = startPad, end = 12.dp, top = 8.dp, bottom = 8.dp)
            .testTag(rowTag),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(
            onClick = onToggleExpand,
            modifier = Modifier
                .size(36.dp)
                .testTag(toggleTag)
        ) {
            Icon(
                imageVector = if (isExpanded) Icons.Filled.ExpandMore else Icons.Filled.ChevronRight,
                contentDescription = if (isExpanded) "Collapse $title" else "Expand $title",
                tint = TextDarkSecondary
            )
        }
        Spacer(modifier = Modifier.width(6.dp))
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MemoryPalacePalette.Accent,
            modifier = Modifier.size(20.dp)
        )
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = TextDarkPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                fontSize = 12.sp,
                color = TextDarkSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (trailingAction != null) {
            Spacer(modifier = Modifier.width(4.dp))
            trailingAction()
        }
        TextButton(
            onClick = onSelectFocus,
            modifier = Modifier.heightIn(min = 48.dp)
        ) {
            Text(
                text = if (isFocused) "Focused" else "Focus",
                fontSize = 12.sp,
                color = if (isFocused) MemoryPalacePalette.Accent else TextDarkMuted
            )
        }
    }
}

@Composable
private fun EmptyChildNoticeRow(text: String, indentLevel: Int) {
    val startPad = (20 + indentLevel * 12).dp
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(SurfaceWhite)
            .padding(start = startPad, end = 16.dp, top = 10.dp, bottom = 10.dp)
    ) {
        Text(text = text, fontSize = 12.sp, color = TextDarkMuted)
    }
    HorizontalDivider(thickness = 0.75.dp, color = SurfaceBorderLight)
}

@Composable
private fun ExploreRoomRow(
    room: MemoryPalaceRoom,
    indentLevel: Int,
    summary: RoomBlueprintSummary?,
    isFocused: Boolean,
    onFocus: () -> Unit,
    onOpenBlueprint: () -> Unit,
    onOpen3dView: () -> Unit
) {
    val startPad = (16 + indentLevel * 12).dp
    val bgColor = if (isFocused) MemoryPalacePalette.RowFocusedBg else SurfaceWhite
    val dimensions = summary?.dimensions
    val summaryText = if (summary != null && summary.hasBlueprint && dimensions != null) {
        "${dimensions.widthGridUnits} × ${dimensions.heightGridUnits} ft · ${summary.wallCount} walls · ${summary.openingCount} openings"
    } else {
        "Blueprint ready to initialize"
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(bgColor)
            .clickable(onClick = onOpenBlueprint)
            .heightIn(min = 56.dp)
            .padding(start = startPad, end = 12.dp, top = 8.dp, bottom = 8.dp)
            .testTag("mp_room_node_${room.id}"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Filled.MeetingRoom,
            contentDescription = null,
            tint = MemoryPalacePalette.Accent,
            modifier = Modifier
                .size(20.dp)
                .clickable(onClick = onFocus)
        )
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = room.name,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = TextDarkPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = summaryText,
                fontSize = 12.sp,
                color = TextDarkSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.width(6.dp))
        OutlinedButton(
            onClick = onOpen3dView,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
            modifier = Modifier
                .heightIn(min = 38.dp)
                .testTag("mp_open_3d_${room.id}")
        ) {
            Icon(
                imageVector = Icons.Filled.ViewInAr,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = TextDarkSecondary
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text("3D", fontSize = 12.sp, color = TextDarkSecondary)
        }
        Spacer(modifier = Modifier.width(6.dp))
        Button(
            onClick = onOpenBlueprint,
            colors = ButtonDefaults.buttonColors(
                containerColor = MemoryPalacePalette.Accent,
                contentColor = MemoryPalacePalette.OnAccent
            ),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            modifier = Modifier
                .heightIn(min = 38.dp)
                .testTag("mp_open_blueprint_${room.id}")
        ) {
            Icon(
                imageVector = Icons.Filled.GridOn,
                contentDescription = null,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text("Blueprint", fontSize = 12.sp)
        }
    }
}

@Composable
fun MemoryPalaceListContent(
    uiState: MemoryPalaceWorkspaceUiState,
    onSelectScope: (MemoryPalaceHierarchyScope) -> Unit,
    modifier: Modifier = Modifier,
    onOpenLinkedNote: (noteId: String) -> Unit = {},
    onOpenRoom3dView: (roomId: String, roomName: String) -> Unit = { _, _ -> }
) {
    val scopes = remember(uiState.hierarchy) { uiState.allScopeChoices() }
    val linkedTasks = remember(uiState.allLinkedTasks, uiState.listScope) {
        uiState.filteredLinkedTasks()
    }
    val linkedNotes = remember(uiState.allLinkedNotes, uiState.listScope) {
        uiState.filteredLinkedNotes()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .testTag("mp_list_tab_content")
    ) {
        Surface(
            color = SurfaceWhite,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                Text(
                    text = "Spatial Scope Filter",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextDarkSecondary
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .testTag("mp_list_scope_selector"),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    scopes.forEachIndexed { idx, scope ->
                        FilterChip(
                            selected = uiState.listScope == scope,
                            onClick = { onSelectScope(scope) },
                            label = { Text(scope.displayLabel, maxLines = 1) },
                            modifier = Modifier
                                .widthIn(min = 48.dp)
                                .heightIn(min = 48.dp)
                                .testTag("mp_list_scope_chip_$idx"),
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MemoryPalacePalette.SoftSurface,
                                selectedLabelColor = MemoryPalacePalette.OnSoftSurface
                            )
                        )
                    }
                }
            }
        }
        HorizontalDivider(thickness = 0.75.dp, color = SurfaceBorderLight)

        Spacer(modifier = Modifier.height(12.dp))

        // Section 1: Linked Notes (strictly first per MP-NAV-1)
        LinkedListSectionContainer(
            title = "${stringResource(id = R.string.mp_list_linked_notes_title)} (${linkedNotes.size})",
            subtitle = "Scope: ${uiState.listScope.displayLabel}",
            icon = Icons.Outlined.Description,
            cardTag = "mp_list_section_linked_notes"
        ) {
            if (linkedNotes.isEmpty()) {
                Text(
                    text = stringResource(id = R.string.mp_list_linked_notes_empty),
                    fontSize = 13.sp,
                    color = TextDarkSecondary,
                    lineHeight = 18.sp
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    linkedNotes.forEach { note ->
                        Surface(
                            color = SurfaceOffWhite,
                            border = BorderStroke(0.75.dp, SurfaceBorderLight),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("mp_list_note_item_${note.linkId}")
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = note.title,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = TextDarkPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (note.isChecklist) {
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Surface(
                                            color = MemoryPalacePalette.SoftSurface,
                                            shape = RoundedCornerShape(6.dp),
                                            modifier = Modifier.testTag("mp_list_note_checklist_badge_${note.linkId}")
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Outlined.CheckBox,
                                                    contentDescription = stringResource(id = R.string.mp_list_checklist_badge),
                                                    tint = MemoryPalacePalette.OnSoftSurface,
                                                    modifier = Modifier.size(12.dp)
                                                )
                                                Text(
                                                    text = stringResource(id = R.string.mp_list_checklist_badge),
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = MemoryPalacePalette.OnSoftSurface
                                                )
                                            }
                                        }
                                    }
                                }
                                if (note.previewText.isNotBlank()) {
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = note.previewText,
                                        fontSize = 12.sp,
                                        color = TextDarkSecondary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "${note.ancestryPath} · ${note.elementLabel}",
                                    fontSize = 12.sp,
                                    color = MemoryPalacePalette.Accent
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
                                ) {
                                    OutlinedButton(
                                        onClick = { onOpenRoom3dView(note.roomId, note.roomName) },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("mp_list_note_room_3d_${note.linkId}")
                                    ) {
                                        Text("Room 3D", fontSize = 12.sp, color = TextDarkSecondary)
                                    }
                                    Button(
                                        onClick = { onOpenLinkedNote(note.targetId) },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = MemoryPalacePalette.Accent,
                                            contentColor = MemoryPalacePalette.OnAccent
                                        ),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("mp_list_open_note_${note.targetId}")
                                    ) {
                                        Text("Open Note", fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Section 2: Linked Tasks (strictly second per MP-NAV-1)
        LinkedListSectionContainer(
            title = "${stringResource(id = R.string.mp_list_linked_tasks_title)} (${linkedTasks.size})",
            subtitle = "Scope: ${uiState.listScope.displayLabel}",
            icon = Icons.Outlined.CheckCircle,
            cardTag = "mp_list_section_linked_tasks"
        ) {
            if (linkedTasks.isEmpty()) {
                Text(
                    text = stringResource(id = R.string.mp_list_linked_tasks_empty),
                    fontSize = 13.sp,
                    color = TextDarkSecondary,
                    lineHeight = 18.sp
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    linkedTasks.forEach { task ->
                        Surface(
                            color = SurfaceOffWhite,
                            border = BorderStroke(0.75.dp, SurfaceBorderLight),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("mp_list_task_item_${task.linkId}")
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = task.title,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = TextDarkPrimary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Surface(
                                        color = if (task.isCompleted) MemoryPalacePalette.SoftSurface else MpPendingAmberBg,
                                        shape = RoundedCornerShape(6.dp)
                                    ) {
                                        Text(
                                            text = task.statusLabel,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = if (task.isCompleted) MemoryPalacePalette.OnSoftSurface else MpPendingAmberFg,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "${task.ancestryPath} · ${task.elementLabel}",
                                    fontSize = 12.sp,
                                    color = TextDarkSecondary
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                                    OutlinedButton(
                                        onClick = { onOpenRoom3dView(task.roomId, task.roomName) },
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("mp_list_task_room_3d_${task.linkId}")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.ViewInAr,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                            tint = TextDarkSecondary
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Open Room 3D", fontSize = 12.sp, color = TextDarkSecondary)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
private fun LinkedListSectionContainer(
    title: String,
    subtitle: String,
    icon: ImageVector,
    cardTag: String,
    content: @Composable () -> Unit
) {
    Surface(
        color = SurfaceWhite,
        border = BorderStroke(0.75.dp, SurfaceBorderLight),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .testTag(cardTag)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MemoryPalacePalette.Accent,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = title,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextDarkPrimary
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(text = subtitle, fontSize = 12.sp, color = MemoryPalacePalette.Accent)
            Spacer(modifier = Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
fun MemoryPalaceSearchContent(
    uiState: MemoryPalaceWorkspaceUiState,
    onQueryChange: (String) -> Unit,
    onOpenRoomBlueprint: (String) -> Unit,
    onOpen3dView: (roomId: String, roomName: String) -> Unit,
    modifier: Modifier = Modifier,
    onOpenFloor3dView: (floorId: String, floorName: String) -> Unit = { _, _ -> },
    onOpenBuilding3dView: (buildingId: String, buildingName: String) -> Unit = { _, _ -> },
    onOpenArea3dView: (areaId: String, areaName: String) -> Unit = { _, _ -> },
    onOpenInformationTarget: (InformationOwnerTarget) -> Unit = {},
    onOpenLinkedNote: (noteId: String) -> Unit = {}
) {
    val results = remember(
        uiState.hierarchy,
        uiState.searchQuery,
        uiState.blueprintSummariesByRoomId,
        uiState.indexedInformationRecords,
        uiState.allLinkedNotes
    ) {
        uiState.searchResults()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("mp_search_tab_content")
    ) {
        OutlinedTextField(
            value = uiState.searchQuery,
            onValueChange = onQueryChange,
            singleLine = true,
            placeholder = { Text(text = stringResource(id = R.string.mp_search_placeholder)) },
            leadingIcon = { Icon(imageVector = Icons.Default.Search, contentDescription = null) },
            trailingIcon = {
                if (uiState.searchQuery.isNotEmpty()) {
                    IconButton(
                        onClick = { onQueryChange("") },
                        modifier = Modifier.testTag("mp_search_clear_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(id = R.string.notes_search_clear)
                        )
                    }
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp)
                .testTag("mp_search_input")
        )
        HorizontalDivider(thickness = 0.75.dp, color = SurfaceBorderLight)

        if (uiState.searchQuery.isBlank()) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 32.dp)
                    .testTag("mp_search_prompt_state"),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    imageVector = Icons.Outlined.Search,
                    contentDescription = null,
                    tint = MemoryPalacePalette.Accent,
                    modifier = Modifier.size(48.dp)
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = stringResource(id = R.string.mp_search_prompt_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = TextDarkPrimary,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = stringResource(id = R.string.mp_search_prompt_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextDarkSecondary,
                    textAlign = TextAlign.Center
                )
            }
        } else if (results.isEmpty()) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 32.dp)
                    .testTag("mp_search_empty_state"),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    imageVector = Icons.Outlined.SearchOff,
                    contentDescription = null,
                    tint = TextDarkMuted,
                    modifier = Modifier.size(48.dp)
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = stringResource(id = R.string.mp_search_empty_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = TextDarkPrimary,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = stringResource(id = R.string.mp_search_empty_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextDarkSecondary,
                    textAlign = TextAlign.Center
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .testTag("mp_search_results_list"),
                contentPadding = PaddingValues(bottom = 16.dp)
            ) {
                items(items = results, key = { "${it.kind}_${it.id}" }) { result ->
                    val onRowClick: (() -> Unit)? = when (result.kind) {
                        MemoryPalaceSearchItemKind.ROOM -> ({ onOpenRoomBlueprint(result.id) })
                        MemoryPalaceSearchItemKind.FLOOR -> ({ onOpenFloor3dView(result.id, result.name) })
                        MemoryPalaceSearchItemKind.BUILDING -> ({ onOpenBuilding3dView(result.id, result.name) })
                        MemoryPalaceSearchItemKind.AREA -> ({ onOpenArea3dView(result.id, result.name) })
                        MemoryPalaceSearchItemKind.INFORMATION -> result.informationTarget?.let { target ->
                            { onOpenInformationTarget(target) }
                        }
                        MemoryPalaceSearchItemKind.LINKED_NOTE -> result.noteId?.let { noteId ->
                            { onOpenLinkedNote(noteId) }
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(SurfaceWhite)
                            .clickable(enabled = onRowClick != null) { onRowClick?.invoke() }
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                            .heightIn(min = 56.dp)
                            .testTag("mp_search_result_${result.id}"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${result.kind.badgeLabel} · ${result.name}",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = TextDarkPrimary
                            )
                            Text(
                                text = result.ancestryPath,
                                fontSize = 12.sp,
                                color = TextDarkSecondary
                            )
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        when (result.kind) {
                            MemoryPalaceSearchItemKind.ROOM -> {
                                OutlinedButton(
                                    onClick = { onOpen3dView(result.id, result.name) },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("mp_search_open_3d_${result.id}")
                                ) {
                                    Text("3D", fontSize = 12.sp, color = TextDarkSecondary)
                                }
                                Spacer(modifier = Modifier.width(6.dp))
                                Button(
                                    onClick = { onOpenRoomBlueprint(result.id) },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MemoryPalacePalette.Accent,
                                        contentColor = MemoryPalacePalette.OnAccent
                                    ),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                    modifier = Modifier.heightIn(min = 48.dp)
                                ) {
                                    Text("Blueprint", fontSize = 12.sp)
                                }
                            }
                            MemoryPalaceSearchItemKind.FLOOR -> {
                                OutlinedButton(
                                    onClick = { onOpenFloor3dView(result.id, result.name) },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("mp_search_open_floor_3d_${result.id}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.ViewInAr,
                                        contentDescription = stringResource(id = R.string.mp_floor_3d_open_cd),
                                        modifier = Modifier.size(16.dp),
                                        tint = TextDarkSecondary
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("3D", fontSize = 12.sp, color = TextDarkSecondary)
                                }
                            }
                            MemoryPalaceSearchItemKind.BUILDING -> {
                                OutlinedButton(
                                    onClick = { onOpenBuilding3dView(result.id, result.name) },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("mp_search_open_building_3d_${result.id}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.ViewInAr,
                                        contentDescription = stringResource(id = R.string.mp_building_3d_open_cd),
                                        modifier = Modifier.size(16.dp),
                                        tint = TextDarkSecondary
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("3D", fontSize = 12.sp, color = TextDarkSecondary)
                                }
                            }
                            MemoryPalaceSearchItemKind.AREA -> {
                                OutlinedButton(
                                    onClick = { onOpenArea3dView(result.id, result.name) },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("mp_search_open_area_3d_${result.id}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.ViewInAr,
                                        contentDescription = stringResource(id = R.string.mp_area_3d_open_cd),
                                        modifier = Modifier.size(16.dp),
                                        tint = TextDarkSecondary
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("3D", fontSize = 12.sp, color = TextDarkSecondary)
                                }
                            }
                            MemoryPalaceSearchItemKind.INFORMATION -> {
                                val target = result.informationTarget
                                if (target != null) {
                                    Button(
                                        onClick = { onOpenInformationTarget(target) },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = MemoryPalacePalette.Accent,
                                            contentColor = MemoryPalacePalette.OnAccent
                                        ),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("mp_search_open_info_${result.id}")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Info,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Info", fontSize = 12.sp)
                                    }
                                }
                            }
                            MemoryPalaceSearchItemKind.LINKED_NOTE -> {
                                val noteId = result.noteId
                                if (noteId != null) {
                                    Button(
                                        onClick = { onOpenLinkedNote(noteId) },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = MemoryPalacePalette.Accent,
                                            contentColor = MemoryPalacePalette.OnAccent
                                        ),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("mp_search_open_note_${result.id}")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Description,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Note", fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                    }
                    HorizontalDivider(thickness = 0.75.dp, color = SurfaceBorderLight)
                }
            }
        }
    }
}

@Composable
fun MemoryPalaceSettingsContent(
    uiState: MemoryPalaceWorkspaceUiState,
    onToggleAutoExpand: (Boolean) -> Unit,
    onToggleSummaryStrip: (Boolean) -> Unit,
    onExpandAll: () -> Unit,
    onCollapseAll: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
            .testTag("mp_settings_tab_content"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Surface(
            color = SurfaceWhite,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(0.75.dp, SurfaceBorderLight),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "Workspace Hierarchy Preferences",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextDarkPrimary
                )
                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Auto-expand newly created spaces", fontSize = 14.sp, color = TextDarkPrimary)
                        Text(
                            text = "Opens parent and newly added branches in Buildings.",
                            fontSize = 12.sp,
                            color = TextDarkSecondary
                        )
                    }
                    Switch(
                        checked = uiState.autoExpandCreatedNodes,
                        onCheckedChange = onToggleAutoExpand,
                        modifier = Modifier.testTag("mp_settings_auto_expand_switch"),
                        colors = SwitchDefaults.colors(checkedTrackColor = MemoryPalacePalette.Accent)
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))
                HorizontalDivider(thickness = 0.75.dp, color = SurfaceBorderLight)
                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Show hierarchy counts strip", fontSize = 14.sp, color = TextDarkPrimary)
                        Text(
                            text = "Displays live Area/Building/Floor/Room counts at top of Buildings.",
                            fontSize = 12.sp,
                            color = TextDarkSecondary
                        )
                    }
                    Switch(
                        checked = uiState.showExploreSummaryStrip,
                        onCheckedChange = onToggleSummaryStrip,
                        modifier = Modifier.testTag("mp_settings_summary_strip_switch"),
                        colors = SwitchDefaults.colors(checkedTrackColor = MemoryPalacePalette.Accent)
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = onExpandAll,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("mp_settings_expand_all")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MemoryPalacePalette.Accent
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Expand All", fontSize = 12.sp, color = TextDarkPrimary)
                    }
                    OutlinedButton(
                        onClick = onCollapseAll,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("mp_settings_collapse_all")
                    ) {
                        Text("Collapse All", fontSize = 12.sp, color = TextDarkPrimary)
                    }
                }
            }
        }

        Surface(
            color = SurfaceWhite,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(0.75.dp, SurfaceBorderLight),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("mp_settings_standards_card")
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Spatial & Storage Standards",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextDarkPrimary
                )
                SettingsSpecRow("Blueprint Scale", "1 grid unit = 1 ft (12 in)")
                SettingsSpecRow("Coordinate Space", "Room-local (independent of GPS)")
                SettingsSpecRow("Data Storage", "Local Room SQLite database")
                SettingsSpecRow("3D Renderer", "GLES 2.0 (Overview + Room FP)")
            }
        }
    }
}

@Composable
private fun SettingsSpecRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(text = label, fontSize = 13.sp, color = TextDarkSecondary)
        Text(
            text = value,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = TextDarkPrimary
        )
    }
}

/**
 * Compact More hub (MP-NAV-1) routing to the existing Search and Settings screens while keeping
 * More selected in the bottom bar.
 */
@Composable
fun MemoryPalaceMoreHubContent(
    onOpenSearch: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
            .testTag("mp_more_hub_content"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        MoreHubEntryCard(
            title = stringResource(id = R.string.mp_tab_search),
            subtitle = stringResource(id = R.string.mp_more_search_subtitle),
            icon = Icons.Outlined.Search,
            testTag = "mp_more_open_search",
            onClick = onOpenSearch
        )
        MoreHubEntryCard(
            title = stringResource(id = R.string.mp_tab_settings),
            subtitle = stringResource(id = R.string.mp_more_settings_subtitle),
            icon = Icons.Outlined.Settings,
            testTag = "mp_more_open_settings",
            onClick = onOpenSettings
        )
    }
}

@Composable
private fun MoreHubEntryCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    testTag: String,
    onClick: () -> Unit
) {
    Surface(
        color = SurfaceWhite,
        border = BorderStroke(0.75.dp, SurfaceBorderLight),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MemoryPalacePalette.SoftSurface),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MemoryPalacePalette.Accent,
                    modifier = Modifier.size(22.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextDarkPrimary
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    color = TextDarkSecondary
                )
            }
            Icon(
                imageVector = Icons.Default.ChevronRight,
                contentDescription = null,
                tint = TextDarkMuted,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}
