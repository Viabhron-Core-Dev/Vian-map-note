package com.example

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.example.diagnostics.DiagnosticRepository
import com.example.diagnostics.DiagnosticTimeRange
import com.example.diagnostics.LogSeverity
import com.example.ui.components.LogKeeperScreenContent
import com.example.ui.screens.MapUiState
import com.example.ui.theme.MyApplicationTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class LogKeeperDiagnosticsTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        DiagnosticRepository.clear(logNotice = false)
    }

    @Test
    fun diag_01_capacityRemains250AndEvictsOldestEventsInOrder() {
        assertEquals(250, DiagnosticRepository.MAX_CAPACITY)
        val baseTime = 1_700_000_000_000L
        for (i in 1..275) {
            DiagnosticRepository.logAtTimestamp(
                timestampMs = baseTime + i * 1_000L,
                severity = LogSeverity.INFO,
                source = "RingBufferTest",
                description = "Event #$i",
                stage = "STAGE_$i"
            )
        }
        val snapshot = DiagnosticRepository.getSnapshot()
        assertEquals(250, snapshot.size)
        assertEquals("Event #26", snapshot.first().description)
        assertEquals("Event #275", snapshot.last().description)
    }

    @Test
    fun diag_02_timeRangeFiltersRespectExactInclusiveLowerBoundaries() {
        val now = 1_750_000_000_000L
        val rangesWithDuration = DiagnosticTimeRange.entries.filter { it.durationMillis != null }
        assertEquals(5, rangesWithDuration.size)

        for (range in rangesWithDuration) {
            DiagnosticRepository.clear(logNotice = false)
            val duration = range.durationMillis!!
            DiagnosticRepository.logAtTimestamp(
                timestampMs = now - duration - 1L,
                severity = LogSeverity.INFO,
                source = "BoundaryTest",
                description = "Outside ${range.label}"
            )
            DiagnosticRepository.logAtTimestamp(
                timestampMs = now - duration,
                severity = LogSeverity.INFO,
                source = "BoundaryTest",
                description = "ExactBoundary ${range.label}"
            )
            DiagnosticRepository.logAtTimestamp(
                timestampMs = now,
                severity = LogSeverity.INFO,
                source = "BoundaryTest",
                description = "Current ${range.label}"
            )

            val filtered = DiagnosticRepository.getFiltered(
                severity = null,
                timeRange = range,
                nowMs = now
            )
            assertEquals(
                "Expected 2 events inside inclusive ${range.label} window",
                listOf("ExactBoundary ${range.label}", "Current ${range.label}"),
                filtered.map { it.description }
            )

            // DiagnosticTimeRange.ALL includes every retained event regardless of age
            val allEvents = DiagnosticRepository.getFiltered(
                severity = null,
                timeRange = DiagnosticTimeRange.ALL,
                nowMs = now
            )
            assertEquals(3, allEvents.size)
        }
    }

    @Test
    fun diag_03_severityAndTimeRangeCombineIndependentlyAndExportMatchesActiveFiltersOnly() {
        val now = 1_760_000_000_000L
        DiagnosticRepository.logAtTimestamp(
            timestampMs = now - 5L * 60_000L,
            severity = LogSeverity.INFO,
            source = "BlueprintEditor",
            description = "Door resized to 36 in",
            stage = "OPENING_RESIZED"
        )
        DiagnosticRepository.logAtTimestamp(
            timestampMs = now - 10L * 60_000L,
            severity = LogSeverity.ERROR,
            source = "BlueprintEditor",
            description = "Room load failed (5m error)",
            stage = "ROOM_LOAD_FAILED"
        )
        DiagnosticRepository.logAtTimestamp(
            timestampMs = now - 2L * 3_600_000L,
            severity = LogSeverity.ERROR,
            source = "MapActivation",
            description = "Old error 2h ago",
            stage = "MAP_ACTIVATION_FAILED"
        )
        DiagnosticRepository.logAtTimestamp(
            timestampMs = now - 3L * 86_400_000L,
            severity = LogSeverity.WARNING,
            source = "MapViewLifecycle",
            description = "Old warning 3d ago",
            stage = "LIFECYCLE_WARN"
        )

        // Combine Error + 1 hour -> only the 10-min ERROR event matches
        val combined = DiagnosticRepository.getFiltered(
            severity = LogSeverity.ERROR,
            timeRange = DiagnosticTimeRange.LAST_1_HOUR,
            nowMs = now
        )
        assertEquals(1, combined.size)
        assertEquals("Room load failed (5m error)", combined.single().description)

        // Export report strictly matches active filters and discloses in-memory buffer limit
        val report = DiagnosticRepository.getExportReport(
            currentFilter = LogSeverity.ERROR,
            timeRange = DiagnosticTimeRange.LAST_1_HOUR,
            nowMs = now
        )
        assertTrue(report.contains("Severity Filter: ERROR"))
        assertTrue(report.contains("Time Range Filter: 1 hour"))
        assertTrue(report.contains("Matching Events: 1"))
        assertTrue(report.contains("Retained In Memory: 4 / 250"))
        assertTrue(report.contains("In-memory ring buffer only (max 250 events)"))
        assertTrue(report.contains("Room load failed (5m error)"))
        assertFalse(report.contains("Door resized to 36 in"))
        assertFalse(report.contains("Old error 2h ago"))
        assertFalse(report.contains("Old warning 3d ago"))
    }

    @Test
    fun ui_01_logKeeperIndependentSeverityAndTimeFiltersCountEmptyStateResetAndFilteredCopy() {
        val now = 1_770_000_000_000L
        DiagnosticRepository.logAtTimestamp(
            timestampMs = now - 2L * 86_400_000L,
            severity = LogSeverity.WARNING,
            source = "MemoryPalace",
            description = "Memory Palace warning 2d ago",
            stage = "MEMORY_PALACE_WARN"
        )
        DiagnosticRepository.logAtTimestamp(
            timestampMs = now - 4L * 3_600_000L,
            severity = LogSeverity.DEBUG,
            source = "MapActivation",
            description = "Map debug event 4h ago",
            stage = "MAP_DEBUG"
        )
        DiagnosticRepository.logAtTimestamp(
            timestampMs = now - 25L * 60_000L,
            severity = LogSeverity.ERROR,
            source = "BlueprintEditor",
            description = "Blueprint save rejected 25m ago",
            stage = "BLUEPRINT_SAVE_FAILED"
        )
        DiagnosticRepository.logAtTimestamp(
            timestampMs = now - 4L * 60_000L,
            severity = LogSeverity.INFO,
            source = "BlueprintEditor",
            description = "Memory Palace door resized to 36 in",
            stage = "OPENING_RESIZED"
        )

        composeRule.setContent {
            MyApplicationTheme {
                LogKeeperScreenContent(
                    uiState = MapUiState(),
                    isDeviceOnline = true,
                    connectionType = "WIFI",
                    nowProvider = { now }
                )
            }
        }
        composeRule.waitForIdle()

        // Default state: All severities + All time -> 4 of 4 events shown + retention note visible
        composeRule.onNodeWithTag("log_keeper_severity_all").assertIsSelected()
        composeRule.onNodeWithTag("log_keeper_time_all").assertIsSelected()
        composeRule.onNodeWithTag("log_keeper_matching_count").assertTextContains("Showing 4 of 4 events")
        composeRule.onNodeWithTag("log_keeper_retention_note").assertIsDisplayed()
            .assertTextContains("max 250 events", substring = true)

        // All required time pills exist and are reachable
        listOf("15m", "1h", "6h", "24h", "7d", "all").forEach { suffix ->
            composeRule.onNodeWithTag("log_keeper_time_$suffix").performScrollTo().assertIsDisplayed()
        }

        // Combine Severity = Error + Time = 1 hour -> 1 of 4 events
        composeRule.onNodeWithTag("log_keeper_severity_error").performScrollTo().performClick()
        composeRule.onNodeWithTag("log_keeper_time_1h").performScrollTo().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("log_keeper_matching_count").assertTextContains("Showing 1 of 4 events")
        composeRule.onNodeWithText("Blueprint save rejected 25m ago", substring = true).assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithText("Memory Palace door resized to 36 in", substring = true).fetchSemanticsNodes().isEmpty())

        // Copy button exports ONLY the actively filtered events with filter metadata
        composeRule.onNodeWithTag("log_keeper_copy_button").performClick()
        composeRule.waitForIdle()
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val copied = clipboard.primaryClip?.getItemAt(0)?.text?.toString()
        assertNotNull(copied)
        assertTrue(copied!!.contains("Severity Filter: ERROR"))
        assertTrue(copied.contains("Time Range Filter: 1 hour"))
        assertTrue(copied.contains("Blueprint save rejected 25m ago"))
        assertFalse(copied.contains("Memory Palace door resized to 36 in"))
        assertFalse(copied.contains("Map debug event 4h ago"))

        // Switch to 15 min + Error -> 0 matching events -> clean empty state with reset action
        composeRule.onNodeWithTag("log_keeper_time_15m").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("log_keeper_matching_count").assertTextContains("Showing 0 of 4 events")
        composeRule.onNodeWithTag("log_keeper_empty_state").assertIsDisplayed()

        // Tap Reset -> returns both Severity and Time Range to All and shows Memory Palace event
        composeRule.onNodeWithTag("log_keeper_reset_filters").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("log_keeper_severity_all").assertIsSelected()
        composeRule.onNodeWithTag("log_keeper_time_all").assertIsSelected()
        composeRule.onNodeWithTag("log_keeper_matching_count").assertTextContains("Showing 4 of 4 events")
        composeRule.onNodeWithText("Memory Palace door resized to 36 in", substring = true).assertIsDisplayed()
    }
}
