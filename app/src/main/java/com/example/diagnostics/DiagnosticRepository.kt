package com.example.diagnostics

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentLinkedDeque

enum class LogSeverity {
    DEBUG, INFO, WARNING, ERROR
}

enum class DiagnosticTimeRange(
    val label: String,
    val durationMillis: Long?,
    val testTagSuffix: String
) {
    LAST_15_MIN("15 min", 15L * 60_000L, "15m"),
    LAST_1_HOUR("1 hour", 60L * 60_000L, "1h"),
    LAST_6_HOURS("6 hours", 6L * 60L * 60_000L, "6h"),
    LAST_24_HOURS("24 hours", 24L * 60L * 60_000L, "24h"),
    LAST_7_DAYS("7 days", 7L * 24L * 60L * 60_000L, "7d"),
    ALL("All", null, "all")
}

data class DiagnosticEvent(
    val id: Long,
    val timestamp: Long,
    val formattedTime: String,
    val severity: LogSeverity,
    val source: String,
    val description: String,
    val stage: String? = null,
    val errorDetails: String? = null
)

/**
 * Centralized, bounded, thread-safe in-memory diagnostic repository.
 * Bounded to [MAX_CAPACITY] entries with automated ring rotation.
 * All sensitive information (passwords, tokens, GPS coordinates) is strictly sanitized.
 */
object DiagnosticRepository {
    const val MAX_CAPACITY = 250
    private var eventSequence = 0L

    private val timeFormat = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
    private val buffer = ConcurrentLinkedDeque<DiagnosticEvent>()

    private val _eventsFlow = MutableStateFlow<List<DiagnosticEvent>>(emptyList())
    val eventsFlow: StateFlow<List<DiagnosticEvent>> = _eventsFlow.asStateFlow()

    // Bounded record of the last fatal or critical error
    private val _lastFatalError = MutableStateFlow<String?>(null)
    val lastFatalError: StateFlow<String?> = _lastFatalError.asStateFlow()

    init {
        log(
            severity = LogSeverity.INFO,
            source = "DiagnosticRepository",
            description = "Centralized Diagnostic Logging initialized (Capacity: $MAX_CAPACITY)"
        )
    }

    @Synchronized
    fun log(
        severity: LogSeverity,
        source: String,
        description: String,
        stage: String? = null,
        throwable: Throwable? = null
    ) {
        logAtTimestamp(
            severity = severity,
            source = source,
            description = description,
            timestampMs = System.currentTimeMillis(),
            stage = stage,
            throwable = throwable
        )
    }

    @Synchronized
    internal fun logAtTimestamp(
        severity: LogSeverity,
        source: String,
        description: String,
        timestampMs: Long,
        stage: String? = null,
        throwable: Throwable? = null
    ) {
        val sanitizedDesc = sanitize(description)
        val errorText = throwable?.let {
            "${it.javaClass.simpleName}: ${sanitize(it.message ?: "No error message")}"
        }

        val event = DiagnosticEvent(
            id = ++eventSequence,
            timestamp = timestampMs,
            formattedTime = timeFormat.format(Date(timestampMs)),
            severity = severity,
            source = source,
            description = sanitizedDesc,
            stage = stage,
            errorDetails = errorText
        )

        buffer.addLast(event)
        while (buffer.size > MAX_CAPACITY) {
            buffer.pollFirst()
        }

        if (severity == LogSeverity.ERROR && errorText != null) {
            _lastFatalError.value = "[${event.formattedTime}] $source: $errorText"
        }

        _eventsFlow.value = buffer.toList()
    }

    fun clear(logNotice: Boolean = false) {
        buffer.clear()
        _eventsFlow.value = emptyList()
        if (logNotice) {
            log(LogSeverity.INFO, "DiagnosticRepository", "Diagnostic event history cleared")
        }
    }

    /**
     * Filters [events] by optional [severity] and [timeRange] using numeric [DiagnosticEvent.timestamp].
     * Time range matching uses an inclusive lower bound: `event.timestamp >= nowMs - durationMillis`.
     */
    fun filterEvents(
        events: List<DiagnosticEvent>,
        severity: LogSeverity? = null,
        timeRange: DiagnosticTimeRange = DiagnosticTimeRange.ALL,
        nowMs: Long = System.currentTimeMillis()
    ): List<DiagnosticEvent> {
        val cutoffMs = timeRange.durationMillis?.let { duration -> nowMs - duration }
        return events.filter { event ->
            val severityMatches = severity == null || event.severity == severity
            val timeMatches = cutoffMs == null || event.timestamp >= cutoffMs
            severityMatches && timeMatches
        }
    }

    fun getExportReport(
        currentFilter: LogSeverity? = null,
        timeRange: DiagnosticTimeRange = DiagnosticTimeRange.ALL,
        nowMs: Long = System.currentTimeMillis()
    ): String {
        val allRetained = buffer.toList()
        val filtered = filterEvents(
            events = allRetained,
            severity = currentFilter,
            timeRange = timeRange,
            nowMs = nowMs
        )

        val sb = StringBuilder()
        sb.append("=== VIAN MAPS DIAGNOSTIC REPORT ===\n")
        sb.append("Export Time: ").append(SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(nowMs))).append("\n")
        sb.append("Severity Filter: ").append(currentFilter?.name ?: "All").append("\n")
        sb.append("Time Range Filter: ").append(timeRange.label).append("\n")
        sb.append("Matching Events: ").append(filtered.size).append("\n")
        sb.append("Retained In Memory: ").append(allRetained.size).append(" / ").append(MAX_CAPACITY).append("\n")
        sb.append("Retention Note: In-memory ring buffer only (max ").append(MAX_CAPACITY)
            .append(" events); longer ranges such as 7 days only cover retained events.\n")
        sb.append("Total Events: ").append(filtered.size).append("\n")
        sb.append("Last Error: ").append(_lastFatalError.value ?: "None").append("\n")
        sb.append("===================================\n\n")

        if (filtered.isEmpty()) {
            sb.append("(No events match the active filters.)\n")
        } else {
            for (event in filtered) {
                sb.append("[${event.formattedTime}] [${event.severity.name}] [${event.source}] ")
                event.stage?.let { sb.append("($it) ") }
                sb.append(event.description)
                event.errorDetails?.let { sb.append("\n  Exception: ").append(it) }
                sb.append("\n")
            }
        }
        return sb.toString()
    }

    enum class Severity {
        DEBUG, INFO, WARNING, ERROR;

        fun toLogSeverity(): LogSeverity = when (this) {
            DEBUG -> LogSeverity.DEBUG
            INFO -> LogSeverity.INFO
            WARNING -> LogSeverity.WARNING
            ERROR -> LogSeverity.ERROR
        }
    }

    @Synchronized
    fun record(
        severity: Severity,
        source: String,
        description: String,
        stage: String? = null,
        throwable: Throwable? = null
    ) {
        log(severity.toLogSeverity(), source, description, stage, throwable)
    }

    @Synchronized
    fun record(
        severity: LogSeverity,
        source: String,
        description: String,
        stage: String? = null,
        throwable: Throwable? = null
    ) {
        log(severity, source, description, stage, throwable)
    }

    fun getSnapshot(): List<DiagnosticEvent> {
        return buffer.toList()
    }

    fun getFiltered(severity: Severity?): List<DiagnosticEvent> {
        return getFiltered(severity = severity?.toLogSeverity(), timeRange = DiagnosticTimeRange.ALL)
    }

    fun getFiltered(severity: LogSeverity?): List<DiagnosticEvent> {
        return getFiltered(severity = severity, timeRange = DiagnosticTimeRange.ALL)
    }

    fun getFiltered(
        severity: LogSeverity?,
        timeRange: DiagnosticTimeRange,
        nowMs: Long = System.currentTimeMillis()
    ): List<DiagnosticEvent> {
        return filterEvents(
            events = buffer.toList(),
            severity = severity,
            timeRange = timeRange,
            nowMs = nowMs
        )
    }

    fun exportDiagnosticReport(
        currentStage: String? = null,
        lastError: String? = null,
        isDeviceOnline: Boolean? = null,
        connectionType: String? = null
    ): String {
        val sb = StringBuilder()
        sb.append("=== VIAN MAPS — SYSTEM DIAGNOSTIC REPORT ===\n")
        sb.append("Export Time: ").append(SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())).append("\n")
        currentStage?.let { sb.append("Engine Stage: ").append(it).append("\n") }
        if (isDeviceOnline != null) {
            sb.append("Device Online: ").append(isDeviceOnline)
            connectionType?.let { sb.append(" ($it)") }
            sb.append("\n")
        }
        sb.append("Buffer Capacity: ").append(MAX_CAPACITY).append("\n")
        sb.append("Total Events: ").append(buffer.size).append("\n")
        sb.append("Last Error: ").append(lastError?.let { sanitize(it) } ?: _lastFatalError.value ?: "None").append("\n")
        sb.append("===========================================\n\n")

        for (event in buffer) {
            sb.append("[${event.formattedTime}] [${event.severity.name}] [${event.source}] ")
            event.stage?.let { sb.append("($it) ") }
            sb.append(event.description)
            event.errorDetails?.let { sb.append("\n  Exception: ").append(it) }
            sb.append("\n")
        }
        return sb.toString()
    }

    /**
     * Sanitizes strings to prevent sensitive credentials, tokens, or coordinates
     * from being stored in logs or exported.
     */
    fun sanitize(raw: String): String {
        var s = raw
        // Mask API keys / tokens (e.g. key=..., token=..., secret=...)
        s = s.replace(Regex("(?i)(api[_-]?key|token|password|secret|auth|key)=([^&\\s]+)"), "$1=[REDACTED]")
        // Mask Bearer authorization tokens
        s = s.replace(Regex("(?i)Bearer\\s+[A-Za-z0-9._~+/-]+=*"), "Bearer [REDACTED]")
        // Mask URL query-parameter coordinates (e.g. lat=..., lon=..., lng=..., gscoord=...)
        s = s.replace(Regex("(?i)\\b(lat|lng|lon|gscoord)=([^&\\s]+)"), "$1=[REDACTED]")
        // Mask decimal latitude/longitude coordinate pairs (2+ decimal places)
        s = s.replace(Regex("-?\\d{1,3}\\.\\d{2,},\\s*-?\\d{1,3}\\.\\d{2,}"), "[LAT/LNG_REDACTED]")
        return s
    }
}
