package com.example.ui.memorypalace

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.notes.NotesTealAccent
import com.example.ui.theme.SkyBluePrimary
import com.example.ui.theme.SurfaceBorderLight
import com.example.ui.theme.SurfaceOffWhite
import com.example.ui.theme.SurfaceWhite
import com.example.ui.theme.TextDarkMuted
import com.example.ui.theme.TextDarkPrimary
import com.example.ui.theme.TextDarkSecondary

private val CmTealAccent = NotesTealAccent
private val CmTealSoft = Color(0xFFE0F2F1)
private val CmSkySoft = Color(0xFFE0F2FE)
private val CmSkyAccent = Color(0xFF0284C7)
private val CmAmberSoft = Color(0xFFFEF3C7)
private val CmAmberAccent = Color(0xFFB45309)

/**
 * Planned creation modes for the Custom Maps (Terrain tab) landing UI (CM-UI-1).
 */
enum class CustomMapCreationType(val tagSuffix: String) {
    BLANK_GRID("blank_grid"),
    IMAGE_MAP("image_map"),
    MAIN_MAP_CUTOUT("cutout")
}

/**
 * Contract for real saved Custom Map projects once persistence is implemented in a future stage.
 * No fake/sample instances are created or displayed in CM-UI-1.
 */
data class CustomMapProjectSummary(
    val id: String,
    val name: String,
    val type: CustomMapCreationType,
    val lastEditedLabel: String
)

/**
 * 2D Custom Maps landing screen shown inside the Memory Palace **Terrain** bottom tab (CM-UI-1).
 *
 * Strictly UI/landing scope:
 * - Presents three honest creation options (Blank Grid, Image Map, Main Map Cutout).
 * - Tapping an option displays an honest introductory dialog explaining planned behavior without
 *   faking project creation, file import, calibration, cutout selection, or database persistence.
 * - Shows a dedicated **My Custom Maps** section with an honest empty state when no real saved
 *   projects exist.
 */
@Composable
fun CustomMapsLandingContent(
    modifier: Modifier = Modifier,
    savedProjects: List<CustomMapProjectSummary> = emptyList(),
    onOpenProject: (CustomMapProjectSummary) -> Unit = {},
    onEditProject: (CustomMapProjectSummary) -> Unit = {}
) {
    var selectedIntroType by remember { mutableStateOf<CustomMapCreationType?>(null) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(SurfaceOffWhite)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .testTag("mp_terrain_tab_content"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Honest overview header strip matching Memory Palace styling
        Surface(
            color = SurfaceWhite,
            border = BorderStroke(0.75.dp, SurfaceBorderLight),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("mp_custom_maps_header")
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = stringResource(id = R.string.mp_custom_maps_title),
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextDarkPrimary
                    )
                    Surface(
                        color = CmAmberSoft,
                        shape = RoundedCornerShape(999.dp)
                    ) {
                        Text(
                            text = stringResource(id = R.string.mp_custom_maps_stage_badge),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = CmAmberAccent,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
                Text(
                    text = stringResource(id = R.string.mp_custom_maps_subtitle),
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    color = TextDarkSecondary
                )
            }
        }

        Text(
            text = stringResource(id = R.string.mp_custom_maps_create_section),
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = TextDarkSecondary,
            modifier = Modifier.padding(start = 4.dp, top = 2.dp)
        )

        // A. Create from scratch — Blank Grid
        CustomMapCreationCard(
            title = stringResource(id = R.string.mp_custom_maps_blank_title),
            typeBadge = stringResource(id = R.string.mp_custom_maps_blank_type),
            description = stringResource(id = R.string.mp_custom_maps_blank_desc),
            accentColor = CmTealAccent,
            accentBg = CmTealSoft,
            testTag = "mp_custom_map_create_blank_grid",
            onClick = { selectedIntroType = CustomMapCreationType.BLANK_GRID },
            preview = { BlankGridThumbnail(modifier = Modifier.fillMaxSize()) }
        )

        // B. Upload map — Image Map
        CustomMapCreationCard(
            title = stringResource(id = R.string.mp_custom_maps_image_title),
            typeBadge = stringResource(id = R.string.mp_custom_maps_image_type),
            description = stringResource(id = R.string.mp_custom_maps_image_desc),
            accentColor = CmAmberAccent,
            accentBg = CmAmberSoft,
            testTag = "mp_custom_map_create_image_map",
            onClick = { selectedIntroType = CustomMapCreationType.IMAGE_MAP },
            preview = { ImageMapThumbnail(modifier = Modifier.fillMaxSize()) }
        )

        // C. Select area — Main Map Cutout
        CustomMapCreationCard(
            title = stringResource(id = R.string.mp_custom_maps_cutout_title),
            typeBadge = stringResource(id = R.string.mp_custom_maps_cutout_type),
            description = stringResource(id = R.string.mp_custom_maps_cutout_desc),
            accentColor = CmSkyAccent,
            accentBg = CmSkySoft,
            testTag = "mp_custom_map_create_cutout",
            onClick = { selectedIntroType = CustomMapCreationType.MAIN_MAP_CUTOUT },
            preview = { MapCutoutThumbnail(modifier = Modifier.fillMaxSize()) }
        )

        Spacer(modifier = Modifier.height(4.dp))

        // My Custom Maps section
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "${stringResource(id = R.string.mp_custom_maps_my_section)} (${savedProjects.size})",
                fontSize = 14.sp,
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
                    border = BorderStroke(0.75.dp, SurfaceBorderLight),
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
                                .size(56.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(CmTealSoft),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Layers,
                                contentDescription = null,
                                tint = CmTealAccent,
                                modifier = Modifier.size(28.dp)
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

    val activeIntro = selectedIntroType
    if (activeIntro != null) {
        CustomMapPlannedIntroDialog(
            type = activeIntro,
            onDismiss = { selectedIntroType = null }
        )
    }
}

@Composable
private fun CustomMapCreationCard(
    title: String,
    typeBadge: String,
    description: String,
    accentColor: Color,
    accentBg: Color,
    testTag: String,
    onClick: () -> Unit,
    preview: @Composable () -> Unit
) {
    Surface(
        color = SurfaceWhite,
        border = BorderStroke(1.dp, SurfaceBorderLight),
        shape = RoundedCornerShape(14.dp),
        shadowElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 92.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(accentBg),
                contentAlignment = Alignment.Center
            ) {
                preview()
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = title,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextDarkPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Surface(
                        color = Color(0xFFF1F5F9),
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = stringResource(id = R.string.mp_custom_maps_planned_badge),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextDarkSecondary,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
                Text(
                    text = typeBadge,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = accentColor
                )
                Text(
                    text = description,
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
                        .background(SurfaceOffWhite),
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
                        tint = CmTealAccent,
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
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(stringResource(id = R.string.mp_custom_maps_edit_action), fontSize = 12.sp)
                }
                OutlinedButton(
                    onClick = onOpen,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = CmTealAccent),
                    border = BorderStroke(1.dp, CmTealAccent),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(stringResource(id = R.string.mp_custom_maps_open_action), fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
private fun CustomMapPlannedIntroDialog(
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
                tint = CmTealAccent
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
                    color = CmAmberSoft.copy(alpha = 0.7f),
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
                    color = CmTealAccent,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    )
}

@Composable
private fun BlankGridThumbnail(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.padding(10.dp)) {
        val stepX = size.width / 4f
        val stepY = size.height / 4f
        for (i in 0..4) {
            val x = i * stepX
            drawLine(
                color = CmTealAccent.copy(alpha = if (i % 2 == 0) 0.55f else 0.25f),
                start = Offset(x, 0f),
                end = Offset(x, size.height),
                strokeWidth = if (i % 2 == 0) 2.2f else 1.2f
            )
            val y = i * stepY
            drawLine(
                color = CmTealAccent.copy(alpha = if (i % 2 == 0) 0.55f else 0.25f),
                start = Offset(0f, y),
                end = Offset(size.width, y),
                strokeWidth = if (i % 2 == 0) 2.2f else 1.2f
            )
        }
        drawCircle(
            color = CmTealAccent,
            radius = 4f,
            center = Offset(stepX * 1f, stepY * 3f)
        )
        drawCircle(
            color = CmTealAccent,
            radius = 4f,
            center = Offset(stepX * 3f, stepY * 1f)
        )
        drawLine(
            color = CmTealAccent,
            start = Offset(stepX * 1f, stepY * 3f),
            end = Offset(stepX * 3f, stepY * 1f),
            strokeWidth = 3f,
            cap = StrokeCap.Round
        )
    }
}

@Composable
private fun ImageMapThumbnail(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.padding(10.dp)) {
        drawRoundRect(
            color = CmAmberAccent.copy(alpha = 0.65f),
            topLeft = Offset(2f, 4f),
            size = Size(size.width - 4f, size.height - 8f),
            cornerRadius = CornerRadius(6f, 6f),
            style = Stroke(width = 2.4f)
        )
        val foldPath = Path().apply {
            moveTo(size.width * 0.16f, size.height * 0.72f)
            lineTo(size.width * 0.42f, size.height * 0.42f)
            lineTo(size.width * 0.60f, size.height * 0.62f)
            lineTo(size.width * 0.84f, size.height * 0.30f)
        }
        drawPath(
            path = foldPath,
            color = CmAmberAccent.copy(alpha = 0.7f),
            style = Stroke(width = 2.5f, cap = StrokeCap.Round)
        )
        // Small uncalibrated pin marks hinting at future control points
        drawCircle(
            color = CmAmberAccent,
            radius = 3.8f,
            center = Offset(size.width * 0.25f, size.height * 0.28f),
            style = Stroke(width = 2f)
        )
        drawCircle(
            color = CmAmberAccent,
            radius = 3.8f,
            center = Offset(size.width * 0.76f, size.height * 0.72f),
            style = Stroke(width = 2f)
        )
    }
}

@Composable
private fun MapCutoutThumbnail(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.padding(10.dp)) {
        val contour = Path().apply {
            moveTo(0f, size.height * 0.62f)
            cubicTo(
                size.width * 0.25f, size.height * 0.35f,
                size.width * 0.55f, size.height * 0.82f,
                size.width, size.height * 0.42f
            )
        }
        drawPath(
            path = contour,
            color = CmSkyAccent.copy(alpha = 0.35f),
            style = Stroke(width = 2.2f, cap = StrokeCap.Round)
        )
        val contour2 = Path().apply {
            moveTo(0f, size.height * 0.30f)
            cubicTo(
                size.width * 0.35f, size.height * 0.52f,
                size.width * 0.70f, size.height * 0.14f,
                size.width, size.height * 0.26f
            )
        }
        drawPath(
            path = contour2,
            color = SkyBluePrimary.copy(alpha = 0.3f),
            style = Stroke(width = 1.8f, cap = StrokeCap.Round)
        )
        drawRect(
            color = CmSkyAccent,
            topLeft = Offset(size.width * 0.18f, size.height * 0.18f),
            size = Size(size.width * 0.64f, size.height * 0.64f),
            style = Stroke(
                width = 2.6f,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(7f, 5f), 0f)
            )
        )
    }
}
