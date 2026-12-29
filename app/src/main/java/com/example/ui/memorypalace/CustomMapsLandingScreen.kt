package com.example.ui.memorypalace

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CropFree
import androidx.compose.material.icons.outlined.GridOn
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.SurfaceBorderLight
import com.example.ui.theme.SurfaceOffWhite
import com.example.ui.theme.SurfaceWhite
import com.example.ui.theme.TextDarkPrimary
import com.example.ui.theme.TextDarkSecondary

// Functional status colours reserved strictly for honest "Planned / not yet available" notices.
private val CmAmberSoft = Color(0xFFFEF3C7)
private val CmAmberAccent = Color(0xFF92400E)

/**
 * Planned creation modes for Custom Maps (launched from the unified central `+` menu).
 */
enum class CustomMapCreationType(val tagSuffix: String) {
    BLANK_GRID("blank_grid"),
    IMAGE_MAP("image_map"),
    MAIN_MAP_CUTOUT("cutout")
}

/**
 * Contract for real saved Custom Map projects once persistence is implemented in a future stage.
 * No fake/sample instances are created or displayed here.
 */
data class CustomMapProjectSummary(
    val id: String,
    val name: String,
    val type: CustomMapCreationType,
    val lastEditedLabel: String
)

/**
 * 2D Custom Maps workspace shown directly inside the Memory Palace **Terrain** bottom tab.
 *
 * Shows **My Custom Maps** directly without an introductory creation landing page:
 * - Real saved project cards (preview, title, type, last-edited, Open/Edit) when projects exist.
 * - A compact, honest empty state pointing users to the unified `+` menu under **Terrain maps**
 *   when no saved projects exist.
 */
@Composable
fun CustomMapsLandingContent(
    modifier: Modifier = Modifier,
    savedProjects: List<CustomMapProjectSummary> = emptyList(),
    onOpenProject: (CustomMapProjectSummary) -> Unit = {},
    onEditProject: (CustomMapProjectSummary) -> Unit = {}
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(SurfaceOffWhite)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .testTag("mp_terrain_tab_content"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "${stringResource(id = R.string.mp_custom_maps_my_section)} (${savedProjects.size})",
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = TextDarkPrimary
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("mp_custom_maps_my_section"),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (savedProjects.isEmpty()) {
                Surface(
                    color = SurfaceWhite,
                    border = BorderStroke(0.75.dp, MemoryPalacePalette.Border),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("mp_custom_maps_empty_state")
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(52.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(MemoryPalacePalette.SoftSurface),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Layers,
                                contentDescription = null,
                                tint = MemoryPalacePalette.Accent,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = stringResource(id = R.string.mp_custom_maps_empty_title),
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextDarkPrimary,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = stringResource(id = R.string.mp_custom_maps_empty_subtitle),
                            fontSize = 13.sp,
                            lineHeight = 18.sp,
                            color = TextDarkSecondary,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            } else {
                savedProjects.forEach { project ->
                    CustomMapProjectCard(
                        project = project,
                        onOpen = { onOpenProject(project) },
                        onEdit = { onEditProject(project) }
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
    }
}

@Composable
private fun CustomMapProjectCard(
    project: CustomMapProjectSummary,
    onOpen: () -> Unit,
    onEdit: () -> Unit
) {
    val typeLabel = when (project.type) {
        CustomMapCreationType.BLANK_GRID -> stringResource(id = R.string.mp_custom_maps_blank_type)
        CustomMapCreationType.IMAGE_MAP -> stringResource(id = R.string.mp_custom_maps_image_type)
        CustomMapCreationType.MAIN_MAP_CUTOUT -> stringResource(id = R.string.mp_custom_maps_cutout_type)
    }
    Surface(
        color = SurfaceWhite,
        border = BorderStroke(0.75.dp, SurfaceBorderLight),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("mp_custom_map_project_${project.id}")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MemoryPalacePalette.SoftSurface),
                    contentAlignment = Alignment.Center
                ) {
                    val icon = when (project.type) {
                        CustomMapCreationType.BLANK_GRID -> Icons.Outlined.GridOn
                        CustomMapCreationType.IMAGE_MAP -> Icons.Outlined.Image
                        CustomMapCreationType.MAIN_MAP_CUTOUT -> Icons.Outlined.CropFree
                    }
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = MemoryPalacePalette.Accent,
                        modifier = Modifier.size(24.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = project.name,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextDarkPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "$typeLabel · ${project.lastEditedLabel}",
                        fontSize = 12.sp,
                        color = TextDarkSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
            ) {
                OutlinedButton(
                    onClick = onEdit,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = TextDarkPrimary),
                    border = BorderStroke(1.dp, SurfaceBorderLight),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(stringResource(id = R.string.mp_custom_maps_edit_action), fontSize = 12.sp)
                }
                OutlinedButton(
                    onClick = onOpen,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MemoryPalacePalette.Accent),
                    border = BorderStroke(1.dp, MemoryPalacePalette.Accent),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(stringResource(id = R.string.mp_custom_maps_open_action), fontSize = 12.sp)
                }
            }
        }
    }
}

/**
 * Honest planned-workflow dialog opened from the **Terrain maps** group in the unified `+` menu.
 * Explicitly informs the user that creation, import, calibration, cutout, and persistence are not
 * implemented yet.
 */
@Composable
internal fun CustomMapPlannedIntroDialog(
    type: CustomMapCreationType,
    onDismiss: () -> Unit
) {
    val (titleRes, typeRes, descRes) = when (type) {
        CustomMapCreationType.BLANK_GRID -> Triple(
            R.string.mp_custom_maps_blank_title,
            R.string.mp_custom_maps_blank_type,
            R.string.mp_custom_maps_blank_desc
        )
        CustomMapCreationType.IMAGE_MAP -> Triple(
            R.string.mp_custom_maps_image_title,
            R.string.mp_custom_maps_image_type,
            R.string.mp_custom_maps_image_desc
        )
        CustomMapCreationType.MAIN_MAP_CUTOUT -> Triple(
            R.string.mp_custom_maps_cutout_title,
            R.string.mp_custom_maps_cutout_type,
            R.string.mp_custom_maps_cutout_desc
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("mp_custom_map_intro_dialog"),
        icon = {
            Icon(
                imageVector = Icons.Outlined.Info,
                contentDescription = null,
                tint = MemoryPalacePalette.Accent
            )
        },
        title = {
            Text(
                text = "${stringResource(id = titleRes)} (${stringResource(id = typeRes)})",
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                color = TextDarkPrimary
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = stringResource(id = descRes),
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                    color = TextDarkPrimary
                )
                Surface(
                    color = CmAmberSoft.copy(alpha = 0.8f),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = stringResource(id = R.string.mp_custom_maps_intro_not_available),
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        color = CmAmberAccent,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("mp_custom_map_intro_dismiss")
            ) {
                Text(
                    text = stringResource(id = R.string.mp_custom_maps_intro_close),
                    color = MemoryPalacePalette.Accent,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    )
}
