package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.theme.SkyBluePrimary

private val OverlayBubbleBackground = Color(0x731E293B)
private val OverlayBubbleBorder = Color(0x55FFFFFF)
private val OverlayBubbleDisabledBackground = Color(0x401E293B)
private val OverlayBubbleDisabledBorder = Color(0x2EFFFFFF)
private val OverlayIconDisabledTint = Color(0x80FFFFFF)

/**
 * Minimal Stage 1 full-screen 3D Map Mode overlay matching the translucent dark-slate bubble
 * styling of [RightSideMapControls] and the 4-axis crosshair needle of [MapCompassIndicator].
 *
 * Exposes strictly the 4 approved Stage 1 controls:
 * - Close (top-left): exit 3D and restore exact 2D camera state.
 * - Compass (top-right): reset bearing to north while preserving active 3D pitch.
 * - Reset Camera (bottom-right): restore the initial 3D camera snapshot captured on entry.
 * - Navigation (bottom-right): visible disabled placeholder for a future stage.
 */
@Composable
fun Map3dOverlayControls(
    bearing: Double,
    onClose: () -> Unit,
    onResetNorth: () -> Unit,
    onResetCamera: () -> Unit,
    modifier: Modifier = Modifier
) {
    val safeTopHorizontal = WindowInsets.statusBars
        .union(WindowInsets.displayCutout)
        .only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
    val safeBottomHorizontal = WindowInsets.navigationBars
        .union(WindowInsets.displayCutout)
        .only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)

    Box(
        modifier = modifier
            .fillMaxSize()
            .testTag("map_3d_overlay_container")
    ) {
        // Top-left: Close 3D Mode
        Map3dBubbleIconButton(
            icon = Icons.Default.Close,
            contentDescription = stringResource(R.string.map_3d_close_cd),
            testTag = "map_3d_close_button",
            enabled = true,
            onClick = onClose,
            modifier = Modifier
                .align(Alignment.TopStart)
                .windowInsetsPadding(safeTopHorizontal)
                .padding(start = 12.dp, top = 8.dp)
        )

        // Top-right: 3D Compass (resets bearing to north while keeping pitch)
        Map3dCompassBubbleButton(
            bearing = bearing,
            contentDescription = stringResource(R.string.map_3d_compass_cd),
            onClick = onResetNorth,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .windowInsetsPadding(safeTopHorizontal)
                .padding(end = 12.dp, top = 8.dp)
        )

        // Bottom-right: Reset Camera + visible disabled Navigation placeholder
        Column(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .windowInsetsPadding(safeBottomHorizontal)
                .padding(end = 12.dp, bottom = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Map3dBubbleIconButton(
                icon = Icons.Default.RestartAlt,
                contentDescription = stringResource(R.string.map_3d_reset_camera_cd),
                testTag = "map_3d_reset_camera_button",
                enabled = true,
                onClick = onResetCamera
            )

            Map3dBubbleIconButton(
                icon = Icons.Default.Navigation,
                contentDescription = stringResource(R.string.map_3d_navigation_placeholder_cd),
                testTag = "map_3d_navigation_placeholder_button",
                enabled = false,
                onClick = {}
            )
        }
    }
}

@Composable
private fun Map3dBubbleIconButton(
    icon: ImageVector,
    contentDescription: String,
    testTag: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val bgColor = if (enabled) OverlayBubbleBackground else OverlayBubbleDisabledBackground
    val borderColor = if (enabled) OverlayBubbleBorder else OverlayBubbleDisabledBorder
    val iconTint = if (enabled) Color.White else OverlayIconDisabledTint

    val interactiveModifier = if (enabled) {
        Modifier.clickable(
            interactionSource = interactionSource,
            indication = ripple(bounded = true, radius = 24.dp),
            onClick = onClick
        )
    } else {
        Modifier.semantics {
            this.contentDescription = contentDescription
            disabled()
        }
    }

    Box(
        modifier = modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(bgColor)
            .border(BorderStroke(1.dp, borderColor), CircleShape)
            .then(interactiveModifier)
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = if (enabled) contentDescription else null,
            tint = iconTint,
            modifier = Modifier.size(24.dp)
        )
    }
}

@Composable
private fun Map3dCompassBubbleButton(
    bearing: Double,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val normalized = ((bearing % 360.0) + 360.0) % 360.0
    val isOffNorth = normalized > 1.0 && normalized < 359.0
    val borderColor = if (isOffNorth) SkyBluePrimary else OverlayBubbleBorder
    val interactionSource = remember { MutableInteractionSource() }

    Box(
        modifier = modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(OverlayBubbleBackground)
            .border(BorderStroke(if (isOffNorth) 1.5.dp else 1.dp, borderColor), CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(bounded = true, radius = 24.dp),
                onClick = onClick
            )
            .semantics { this.contentDescription = contentDescription }
            .testTag("map_3d_compass_button"),
        contentAlignment = Alignment.Center
    ) {
        Canvas(
            modifier = Modifier
                .size(26.dp)
                .rotate(-bearing.toFloat())
        ) {
            val centerX = size.width / 2f
            val centerY = size.height / 2f
            val armLength = size.height / 2f - 2.dp.toPx()
            val neutralArmLength = armLength * 0.72f

            drawLine(
                color = SkyBluePrimary,
                start = Offset(centerX, centerY - 2.dp.toPx()),
                end = Offset(centerX, centerY - armLength),
                strokeWidth = 2.4.dp.toPx(),
                cap = StrokeCap.Round
            )
            drawLine(
                color = Color(0xCCFFFFFF),
                start = Offset(centerX, centerY + 2.dp.toPx()),
                end = Offset(centerX, centerY + neutralArmLength),
                strokeWidth = 1.4.dp.toPx(),
                cap = StrokeCap.Round
            )
            drawLine(
                color = Color(0xCCFFFFFF),
                start = Offset(centerX + 2.dp.toPx(), centerY),
                end = Offset(centerX + neutralArmLength, centerY),
                strokeWidth = 1.4.dp.toPx(),
                cap = StrokeCap.Round
            )
            drawLine(
                color = Color(0xCCFFFFFF),
                start = Offset(centerX - 2.dp.toPx(), centerY),
                end = Offset(centerX - neutralArmLength, centerY),
                strokeWidth = 1.4.dp.toPx(),
                cap = StrokeCap.Round
            )
            drawCircle(color = Color.White, radius = 1.8.dp.toPx(), center = Offset(centerX, centerY))
        }
    }
}
