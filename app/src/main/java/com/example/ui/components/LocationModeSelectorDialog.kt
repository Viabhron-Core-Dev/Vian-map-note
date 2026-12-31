package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.GpsOff
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.example.R
import com.example.map.location.LocationAcquisitionMode
import com.example.map.location.LocationPermissionState
import com.example.map.location.LocationStatusState
import com.example.map.location.LocationUiState
import com.example.ui.theme.IndicatorAlert
import com.example.ui.theme.SkyBlueBorder
import com.example.ui.theme.SkyBlueLight
import com.example.ui.theme.SkyBluePrimary
import com.example.ui.theme.SurfaceBorderLight
import com.example.ui.theme.SurfaceWhite
import com.example.ui.theme.TextDarkPrimary
import com.example.ui.theme.TextDarkSecondary

/**
 * Deliberate selector dialog for Vian Maps foreground location modes.
 * Styled to match the existing White & Sky Blue popover aesthetic.
 */
@Composable
fun LocationModeSelectorDialog(
    locationState: LocationUiState,
    onSelectMode: (LocationAcquisitionMode) -> Unit,
    onResumeActiveMode: () -> Unit,
    onRecenterOnce: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onOpenLocationSettings: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 460.dp)
                .testTag("location_mode_dialog"),
            shape = RoundedCornerShape(16.dp),
            color = SurfaceWhite,
            tonalElevation = 0.dp,
            border = BorderStroke(1.dp, SurfaceBorderLight)
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.location_dialog_title),
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextDarkPrimary
                        )
                        Text(
                            text = stringResource(R.string.location_dialog_subtitle),
                            fontSize = 12.sp,
                            color = TextDarkSecondary
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("location_dialog_close")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.location_action_close),
                            tint = TextDarkSecondary
                        )
                    }
                }

                // Active Status Banner
                LocationStatusBanner(locationState = locationState)

                // Contextual Recovery / Action Row
                val showResume = locationState.canExplicitlyResume &&
                    locationState.selectedMode != LocationAcquisitionMode.NO_GPS &&
                    !locationState.isSessionActive &&
                    !(locationState.selectedMode.requiresAppInternet && !locationState.appInternetEnabled)
                val showRecenter = locationState.isPuckVisible
                val showAppSettings = locationState.permissionState == LocationPermissionState.PERMANENTLY_DENIED ||
                    (locationState.selectedMode == LocationAcquisitionMode.PRIVATE_OFFLINE_GPS &&
                        locationState.permissionState == LocationPermissionState.APPROXIMATE)
                val showLocationSettings = locationState.statusState == LocationStatusState.LOCATION_SERVICES_DISABLED

                if (showResume || showRecenter || showAppSettings || showLocationSettings) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (showResume) {
                            Button(
                                onClick = onResumeActiveMode,
                                colors = ButtonDefaults.buttonColors(containerColor = SkyBluePrimary),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("location_action_resume")
                            ) {
                                Text(text = stringResource(R.string.location_action_resume))
                            }
                        }
                        if (showRecenter) {
                            OutlinedButton(
                                onClick = onRecenterOnce,
                                border = BorderStroke(1.dp, SkyBlueBorder),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("location_action_recenter")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.MyLocation,
                                    contentDescription = null,
                                    tint = SkyBluePrimary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.location_action_recenter),
                                    color = SkyBluePrimary
                                )
                            }
                        }
                        if (showAppSettings) {
                            OutlinedButton(
                                onClick = onOpenAppSettings,
                                border = BorderStroke(1.dp, SkyBlueBorder),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("location_action_app_settings")
                            ) {
                                Text(
                                    text = stringResource(R.string.location_action_app_settings),
                                    color = SkyBluePrimary
                                )
                            }
                        }
                        if (showLocationSettings) {
                            OutlinedButton(
                                onClick = onOpenLocationSettings,
                                border = BorderStroke(1.dp, SkyBlueBorder),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("location_action_location_settings")
                            ) {
                                Text(
                                    text = stringResource(R.string.location_action_location_settings),
                                    color = SkyBluePrimary
                                )
                            }
                        }
                    }
                }

                HorizontalDivider(color = SurfaceBorderLight)

                // Three deliberate mode options
                LocationAcquisitionMode.entries.forEach { mode ->
                    LocationModeOptionCard(
                        mode = mode,
                        selected = locationState.selectedMode == mode,
                        appInternetEnabled = locationState.appInternetEnabled,
                        isFallbackActive = locationState.selectedMode == mode && locationState.isFallbackProvider,
                        activeProviderLabel = if (locationState.selectedMode == mode) locationState.activeProviderLabel else null,
                        onClick = { onSelectMode(mode) }
                    )
                }

                Text(
                    text = stringResource(R.string.location_privacy_footer),
                    fontSize = 11.sp,
                    color = TextDarkSecondary,
                    lineHeight = 15.sp
                )
            }
        }
    }
}

@Composable
private fun LocationStatusBanner(locationState: LocationUiState) {
    val isAlert = locationState.statusState == LocationStatusState.PAUSED_APP_INTERNET_OFF ||
        locationState.statusState == LocationStatusState.PERMISSION_DENIED ||
        locationState.statusState == LocationStatusState.LOCATION_SERVICES_DISABLED ||
        locationState.statusState == LocationStatusState.PROVIDER_UNAVAILABLE

    val bg = if (isAlert) Color(0xFFFEF2F2) else SkyBlueLight
    val border = if (isAlert) Color(0xFFFECACA) else SkyBlueBorder
    val accent = if (isAlert) IndicatorAlert else SkyBluePrimary
    val icon = when {
        locationState.statusState == LocationStatusState.PAUSED_APP_INTERNET_OFF -> Icons.Default.WifiOff
        locationState.selectedMode == LocationAcquisitionMode.NO_GPS -> Icons.Default.GpsOff
        else -> Icons.Default.GpsFixed
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(10.dp))
            .padding(12.dp)
            .testTag("location_status_banner"),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = "${locationState.selectedMode.title} · ${locationState.statusState.label}",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = TextDarkPrimary
            )
        }
        Text(
            text = locationState.statusMessage,
            fontSize = 12.sp,
            color = TextDarkSecondary,
            lineHeight = 16.sp
        )
        val telemetryParts = buildList {
            locationState.accuracyMeters?.let { add("Accuracy: ±${it.toInt()} m") }
            locationState.fixAgeSeconds?.let { add("Age: ${it}s") }
            locationState.activeProviderLabel?.let { label ->
                add(if (locationState.isFallbackProvider) "Provider: $label (Fallback)" else "Provider: $label")
            }
        }
        if (telemetryParts.isNotEmpty()) {
            Text(
                text = telemetryParts.joinToString(" · "),
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                color = accent
            )
        }
    }
}

@Composable
private fun LocationModeOptionCard(
    mode: LocationAcquisitionMode,
    selected: Boolean,
    appInternetEnabled: Boolean,
    isFallbackActive: Boolean,
    activeProviderLabel: String?,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(12.dp)
    val bg = if (selected) SkyBlueLight else SurfaceWhite
    val border = if (selected) SkyBluePrimary else SurfaceBorderLight
    val tag = "location_mode_option_${mode.id.lowercase()}"

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(shape)
            .background(bg)
            .border(BorderStroke(if (selected) 1.5.dp else 1.dp, border), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 10.dp)
            .testTag(tag),
        verticalAlignment = Alignment.Top
    ) {
        RadioButton(
            selected = selected,
            onClick = onClick,
            colors = RadioButtonDefaults.colors(
                selectedColor = SkyBluePrimary,
                unselectedColor = TextDarkSecondary
            )
        )
        Spacer(modifier = Modifier.width(6.dp))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = mode.title,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = TextDarkPrimary
            )
            Text(
                text = mode.privacySummary,
                fontSize = 11.5.sp,
                color = TextDarkSecondary,
                lineHeight = 15.sp
            )
            if (mode == LocationAcquisitionMode.ONLINE_ASSISTED && !appInternetEnabled) {
                Text(
                    text = stringResource(R.string.location_online_internet_off_note),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    color = IndicatorAlert
                )
            }
            if (isFallbackActive && activeProviderLabel != null) {
                Text(
                    text = "Active fallback: $activeProviderLabel",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    color = IndicatorAlert
                )
            }
        }
    }
}
