package com.example.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ClearAll
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.diagnostics.DiagnosticEvent
import com.example.diagnostics.DiagnosticRepository
import com.example.diagnostics.DiagnosticTimeRange
import com.example.diagnostics.LogSeverity
import com.example.ui.screens.MapUiState
import com.example.ui.theme.IndicatorAlert
import com.example.ui.theme.SkyBlueDim
import com.example.ui.theme.SkyBlueLight
import com.example.ui.theme.SkyBluePrimary
import com.example.ui.theme.SurfaceBorderLight
import com.example.ui.theme.SurfaceOffWhite
import com.example.ui.theme.TextDarkMuted
import com.example.ui.theme.TextDarkPrimary
import com.example.ui.theme.TextDarkSecondary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Dedicated Full-Screen Log Keeper Workspace.
 * Conforms strictly to the project's Sky Blue & White theme and Log Keeper Standard:
 * - Real-time map loading stage, last error, and network status
 * - Bounded in-memory structured diagnostic events (max 250)
 * - Independent Severity filters (All, Debug, Info, Warning, Error)
 * - Independent Time-Range filters (15 min, 1 hour, 6 hours, 24 hours, 7 days, All)
 * - Safe copy to clipboard & system document export strictly matching active filters
 * - Clear log action
 */
@Composable
fun LogKeeperScreenContent(
    uiState: MapUiState,
    isDeviceOnline: Boolean,
    connectionType: String,
    nowProvider: () -> Long = { System.currentTimeMillis() }
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val events by DiagnosticRepository.eventsFlow.collectAsStateWithLifecycle()
    var selectedSeverity by remember { mutableStateOf<LogSeverity?>(null) }
    var selectedTimeRange by remember { mutableStateOf(DiagnosticTimeRange.ALL) }

    val filterNowMs = remember(events, selectedSeverity, selectedTimeRange) {
        nowProvider()
    }
    val filteredEvents = remember(events, selectedSeverity, selectedTimeRange, filterNowMs) {
        DiagnosticRepository.filterEvents(
            events = events,
            severity = selectedSeverity,
            timeRange = selectedTimeRange,
            nowMs = filterNowMs
        ).reversed()
    }
    val hasActiveFilter = selectedSeverity != null || selectedTimeRange != DiagnosticTimeRange.ALL

    // System document picker for exporting diagnostic report matching active filters
    val exportDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri != null) {
            coroutineScope.launch {
                withContext(Dispatchers.IO) {
                    try {
                        val report = DiagnosticRepository.getExportReport(
                            currentFilter = selectedSeverity,
                            timeRange = selectedTimeRange,
                            nowMs = nowProvider()
                        )
                        context.contentResolver.openOutputStream(uri)?.use { os ->
                            os.write(report.toByteArray())
                        }
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "Log Keeper report exported successfully", Toast.LENGTH_SHORT).show()
                        }
                    } catch (e: Exception) {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "Failed to export report: ${e.message}", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .testTag("log_keeper_screen")
    ) {
        // Telemetry & Status Summary Card
        StatusSummaryCard(
            uiState = uiState,
            isDeviceOnline = isDeviceOnline,
            connectionType = connectionType,
            eventCount = events.size
        )

        Spacer(modifier = Modifier.height(10.dp))

        // Row 1: Severity Filter Pills + Copy/Export/Clear Actions
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(
                    label = "All",
                    isSelected = selectedSeverity == null,
                    onClick = { selectedSeverity = null },
                    modifier = Modifier.testTag("log_keeper_severity_all")
                )
                FilterChip(
                    label = "Debug",
                    isSelected = selectedSeverity == LogSeverity.DEBUG,
                    onClick = { selectedSeverity = LogSeverity.DEBUG },
                    activeColor = TextDarkSecondary,
                    modifier = Modifier.testTag("log_keeper_severity_debug")
                )
                FilterChip(
                    label = "Info",
                    isSelected = selectedSeverity == LogSeverity.INFO,
                    onClick = { selectedSeverity = LogSeverity.INFO },
                    modifier = Modifier.testTag("log_keeper_severity_info")
                )
                FilterChip(
                    label = "Warning",
                    isSelected = selectedSeverity == LogSeverity.WARNING,
                    onClick = { selectedSeverity = LogSeverity.WARNING },
                    activeColor = SkyBlueDim,
                    modifier = Modifier.testTag("log_keeper_severity_warning")
                )
                FilterChip(
                    label = "Error",
                    isSelected = selectedSeverity == LogSeverity.ERROR,
                    onClick = { selectedSeverity = LogSeverity.ERROR },
                    activeColor = IndicatorAlert,
                    modifier = Modifier.testTag("log_keeper_severity_error")
                )
            }

            Spacer(modifier = Modifier.width(6.dp))

            // Copy, Export & Clear Actions
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                IconButton(
                    onClick = {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        val report = DiagnosticRepository.getExportReport(
                            currentFilter = selectedSeverity,
                            timeRange = selectedTimeRange,
                            nowMs = nowProvider()
                        )
                        val clip = ClipData.newPlainText("VianMaps_Logs", report)
                        clipboard.setPrimaryClip(clip)
                        Toast.makeText(context, "Filtered logs copied to clipboard", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier
                        .size(34.dp)
                        .testTag("log_keeper_copy_button")
                ) {
                    Icon(Icons.Default.ContentCopy, contentDescription = "Copy Logs", tint = SkyBluePrimary, modifier = Modifier.size(18.dp))
                }

                IconButton(
                    onClick = {
                        val fileName = "vian_maps_log_${System.currentTimeMillis()}.txt"
                        exportDocumentLauncher.launch(fileName)
                    },
                    modifier = Modifier
                        .size(34.dp)
                        .testTag("log_keeper_export_button")
                ) {
                    Icon(Icons.Default.Download, contentDescription = "Export Report", tint = SkyBluePrimary, modifier = Modifier.size(18.dp))
                }

                IconButton(
                    onClick = {
                        DiagnosticRepository.clear()
                        Toast.makeText(context, "Log history cleared", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier
                        .size(34.dp)
                        .testTag("log_keeper_clear_button")
                ) {
                    Icon(Icons.Default.ClearAll, contentDescription = "Clear Logs", tint = TextDarkSecondary, modifier = Modifier.size(18.dp))
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        // Row 2: Dedicated Time-Range Filter Pills (independent of severity)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .testTag("log_keeper_time_filter_row"),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            DiagnosticTimeRange.entries.forEach { range ->
                FilterChip(
                    label = range.label,
                    isSelected = selectedTimeRange == range,
                    onClick = { selectedTimeRange = range },
                    modifier = Modifier.testTag("log_keeper_time_${range.testTagSuffix}")
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        // Matching Count, Reset Action & Honest In-Memory Retention Disclosure
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Showing ${filteredEvents.size} of ${events.size} events",
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = TextDarkSecondary,
                modifier = Modifier.testTag("log_keeper_matching_count")
            )
            if (hasActiveFilter) {
                TextButton(
                    onClick = {
                        selectedSeverity = null
                        selectedTimeRange = DiagnosticTimeRange.ALL
                    },
                    modifier = Modifier.testTag("log_keeper_reset_filters")
                ) {
                    Text(
                        text = "Reset",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = SkyBluePrimary
                    )
                }
            }
        }

        Text(
            text = "In-memory buffer (max ${DiagnosticRepository.MAX_CAPACITY} events). Ranges such as 7 days only cover events retained in memory.",
            fontSize = 10.sp,
            color = TextDarkMuted,
            modifier = Modifier.testTag("log_keeper_retention_note")
        )

        Spacer(modifier = Modifier.height(8.dp))
        HorizontalDivider(color = SurfaceBorderLight)
        Spacer(modifier = Modifier.height(8.dp))

        // Diagnostic Event History
        if (filteredEvents.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp)
                    .testTag("log_keeper_empty_state"),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "No diagnostic events match the active filters.",
                        fontSize = 12.sp,
                        color = TextDarkMuted
                    )
                    if (hasActiveFilter) {
                        Spacer(modifier = Modifier.height(8.dp))
                        TextButton(
                            onClick = {
                                selectedSeverity = null
                                selectedTimeRange = DiagnosticTimeRange.ALL
                            },
                            modifier = Modifier.testTag("log_keeper_empty_reset_filters")
                        ) {
                            Text("Show All Events", fontSize = 12.sp, color = SkyBluePrimary)
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("log_keeper_event_list"),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(filteredEvents, key = { it.id }) { event ->
                    DiagnosticEventRow(event = event)
                }
            }
        }
    }
}

@Composable
private fun StatusSummaryCard(
    uiState: MapUiState,
    isDeviceOnline: Boolean,
    connectionType: String,
    eventCount: Int
) {
    val cardShape = RoundedCornerShape(12.dp)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(SurfaceOffWhite)
            .border(1.dp, SurfaceBorderLight, cardShape)
            .padding(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "MAP ENGINE & TELEMETRY",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = SkyBluePrimary
            )
            Text(
                text = "$eventCount / ${DiagnosticRepository.MAX_CAPACITY} events",
                fontSize = 10.sp,
                fontWeight = FontWeight.Medium,
                color = TextDarkMuted
            )
        }

        Spacer(modifier = Modifier.height(6.dp))

        // Stage & Map Ready
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Stage: ${uiState.mapLoadingStage}",
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = TextDarkPrimary
            )
            Text(
                text = if (uiState.isMapReady) "Map: READY" else "Map: LOADING/IDLE",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = if (uiState.isMapReady) SkyBluePrimary else TextDarkMuted
            )
        }

        // Style
        Text(
            text = "Active Style: ${uiState.currentStyle.displayName} (${uiState.currentStyle.providerName})",
            fontSize = 11.sp,
            color = TextDarkSecondary
        )

        // Network Status
        Text(
            text = "Device Network: ${if (isDeviceOnline) "ONLINE ($connectionType)" else "OFFLINE"} • In-App: ${if (uiState.isInternetEnabled) "ON" else "OFF (Blocked)"}",
            fontSize = 11.sp,
            color = TextDarkSecondary
        )

        // Last error if any
        if (!uiState.lastMapError.isNullOrEmpty()) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Last Error: ${uiState.lastMapError}",
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = IndicatorAlert
            )
        }
    }
}

@Composable
private fun FilterChip(
    label: String,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    activeColor: Color = SkyBluePrimary
) {
    val shape = RoundedCornerShape(8.dp)

    Box(
        modifier = modifier
            .semantics { selected = isSelected }
            .clip(shape)
            .background(if (isSelected) SkyBlueLight else SurfaceOffWhite)
            .border(
                width = 1.dp,
                color = if (isSelected) activeColor else SurfaceBorderLight,
                shape = shape
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontSize = 10.sp,
            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
            color = if (isSelected) activeColor else TextDarkSecondary
        )
    }
}

@Composable
private fun DiagnosticEventRow(event: DiagnosticEvent) {
    val rowShape = RoundedCornerShape(8.dp)
    val severityColor = when (event.severity) {
        LogSeverity.ERROR -> IndicatorAlert
        LogSeverity.WARNING -> SkyBlueDim
        LogSeverity.INFO -> SkyBluePrimary
        LogSeverity.DEBUG -> TextDarkMuted
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(rowShape)
            .background(SurfaceOffWhite)
            .border(1.dp, SurfaceBorderLight, rowShape)
            .padding(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(severityColor)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "[${event.formattedTime}] ${event.source}",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextDarkPrimary
                )
            }
            Text(
                text = event.severity.name,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                color = severityColor
            )
        }

        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = event.description,
            fontSize = 11.sp,
            color = TextDarkPrimary
        )

        event.stage?.let {
            Text(
                text = "Stage: $it",
                fontSize = 10.sp,
                fontWeight = FontWeight.Medium,
                color = SkyBlueDim
            )
        }

        event.errorDetails?.let {
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = it,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                color = IndicatorAlert
            )
        }
    }
}
