package com.example.ui.memorypalace

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.memorypalace.Room3dScene
import com.example.data.memorypalace.Room3dSpatialMath
import com.example.data.memorypalace.SpatialLinkType
import com.example.ui.theme.SurfaceBorderLight
import com.example.ui.theme.TextDarkPrimary
import com.example.ui.theme.TextDarkSecondary
import kotlin.math.roundToInt

/**
 * Lightweight 2D Compose overlay rendering Note placards anchored to 3D spatial elements with
 * crisp pointer/leader lines. Updated strictly when [vpMatrix] / viewport changes (zero polling).
 */
@Composable
fun Room3dPlacardOverlay(
    scene: Room3dScene,
    noteLinks: List<ResolvedSpatialLink>,
    vpMatrix: FloatArray?,
    viewportWidthPx: Int,
    viewportHeightPx: Int,
    cutawayPreview: Boolean,
    onOpenNote: (ResolvedSpatialLink) -> Unit,
    modifier: Modifier = Modifier
) {
    if (vpMatrix == null || viewportWidthPx <= 0 || viewportHeightPx <= 0) return

    val onlyNotes = remember(noteLinks) {
        noteLinks.filter { it.link.linkType == SpatialLinkType.NOTE }.take(12)
    }
    if (onlyNotes.isEmpty()) return

    val density = LocalDensity.current
    val cardWidthPx = with(density) { 148.dp.toPx() }
    val cardHeightPx = with(density) { 40.dp.toPx() }
    val safeTopPx = with(density) { 56.dp.toPx() }
    val safeBottomPx = with(density) { 96.dp.toPx() }
    val edgeMarginPx = with(density) { 8.dp.toPx() }
    val liftPx = with(density) { 30.dp.toPx() }

    val projected = remember(scene, onlyNotes, vpMatrix, viewportWidthPx, viewportHeightPx, cutawayPreview) {
        val screenScratch = FloatArray(3)
        val clipScratch = FloatArray(4)
        onlyNotes.mapNotNull { item ->
            val anchor = Room3dSpatialMath.computeElementAnchor(
                scene = scene,
                elementType = item.link.elementType,
                elementId = item.link.elementId,
                cutawayPreview = cutawayPreview
            ) ?: return@mapNotNull null

            val visible = Room3dSpatialMath.projectWorldToScreen(
                worldX = anchor.x,
                worldY = anchor.y,
                worldZ = anchor.z,
                vpMatrix = vpMatrix,
                viewportWidthPx = viewportWidthPx,
                viewportHeightPx = viewportHeightPx,
                outScreen = screenScratch,
                scratchClip = clipScratch
            )
            if (!visible) return@mapNotNull null

            val (cardX, cardY) = Room3dSpatialMath.clampPlacardCardTopLeft(
                anchorScreenX = screenScratch[0],
                anchorScreenY = screenScratch[1],
                viewportWidthPx = viewportWidthPx.toFloat(),
                viewportHeightPx = viewportHeightPx.toFloat(),
                cardWidthPx = cardWidthPx,
                cardHeightPx = cardHeightPx,
                safeTopPx = safeTopPx,
                safeBottomPx = safeBottomPx,
                edgeMarginPx = edgeMarginPx,
                liftPx = liftPx
            )
            ProjectedPlacardRenderItem(
                item = item,
                anchorX = screenScratch[0],
                anchorY = screenScratch[1],
                cardX = cardX,
                cardY = cardY
            )
        }
    }

    if (projected.isEmpty()) return

    val lineColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.78f)
    val missingLineColor = Color(0xFF9E9E9E)

    Box(modifier = modifier.fillMaxSize()) {
        // Single Canvas draws all leader lines and anchor dots in one lightweight pass.
        Canvas(modifier = Modifier.fillMaxSize()) {
            for (p in projected) {
                val color = if (p.item.status == LinkedTargetStatus.ACTIVE) lineColor else missingLineColor
                val start = Offset(
                    x = p.anchorX.coerceIn(0f, size.width),
                    y = p.anchorY.coerceIn(0f, size.height)
                )
                val end = Offset(
                    x = p.cardX + cardWidthPx * 0.5f,
                    y = p.cardY + cardHeightPx * 0.5f
                )
                drawLine(color = color, start = start, end = end, strokeWidth = 2.5f)
                drawCircle(color = color, radius = 5f, center = start)
            }
        }

        for (p in projected) {
            val isMissingOrDeleted = p.item.status == LinkedTargetStatus.DELETED ||
                p.item.status == LinkedTargetStatus.MISSING
            Surface(
                modifier = Modifier
                    .offset { IntOffset(p.cardX.roundToInt(), p.cardY.roundToInt()) }
                    .widthIn(min = 80.dp, max = 160.dp)
                    .heightIn(min = 48.dp)
                    .clickable { onOpenNote(p.item) }
                    .testTag("mp_3d_placard_${p.item.link.id}"),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                tonalElevation = 2.dp,
                shadowElevation = 3.dp,
                border = BorderStroke(
                    width = 1.dp,
                    color = if (isMissingOrDeleted) SurfaceBorderLight else MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
                )
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (isMissingOrDeleted) Icons.Outlined.WarningAmber else Icons.Outlined.Description,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = if (p.item.status == LinkedTargetStatus.ACTIVE) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            TextDarkSecondary
                        }
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = when (p.item.status) {
                            LinkedTargetStatus.DELETED -> "Deleted Note"
                            LinkedTargetStatus.MISSING -> "Missing Note"
                            LinkedTargetStatus.ARCHIVED -> "${p.item.title} (Archived)"
                            LinkedTargetStatus.ACTIVE -> p.item.title
                        },
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (p.item.status == LinkedTargetStatus.ACTIVE) TextDarkPrimary else TextDarkSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

private data class ProjectedPlacardRenderItem(
    val item: ResolvedSpatialLink,
    val anchorX: Float,
    val anchorY: Float,
    val cardX: Float,
    val cardY: Float
)
