package com.example.map.location

import android.location.Location
import com.example.network.AppNetworkPolicy

/**
 * Distinct, user-controlled foreground location acquisition modes.
 * Kept strictly separate from camera follow behavior and persisted without coordinates.
 */
enum class LocationAcquisitionMode(
    val id: String,
    val title: String,
    val shortLabel: String,
    val privacySummary: String,
    val requiresFineLocation: Boolean,
    val requiresAppInternet: Boolean
) {
    NO_GPS(
        id = "NO_GPS",
        title = "No GPS",
        shortLabel = "Off",
        privacySummary = "No location requests, no live puck, and no coordinates retained.",
        requiresFineLocation = false,
        requiresAppInternet = false
    ),
    PRIVATE_OFFLINE_GPS(
        id = "PRIVATE_OFFLINE_GPS",
        title = "Private Offline GPS",
        shortLabel = "Offline GNSS",
        privacySummary = "Requests the device GNSS provider only (no network positioning). Works with app Internet OFF. Android OS-level A-GPS cannot be disabled by this app. Requires precise location.",
        requiresFineLocation = true,
        requiresAppInternet = false
    ),
    ONLINE_ASSISTED(
        id = "ONLINE_ASSISTED",
        title = "Online Assisted Location",
        shortLabel = "Assisted",
        privacySummary = "Uses Google Play Services fused location (or a labelled Android system fallback if unavailable). Requires app Internet ON. Coordinates are never uploaded to Vian servers.",
        requiresFineLocation = false,
        requiresAppInternet = true
    );

    companion object {
        fun fromId(raw: String?): LocationAcquisitionMode {
            return when (raw?.trim()?.uppercase()) {
                PRIVATE_OFFLINE_GPS.id -> PRIVATE_OFFLINE_GPS
                ONLINE_ASSISTED.id -> ONLINE_ASSISTED
                else -> NO_GPS
            }
        }
    }
}

enum class LocationPermissionState {
    NONE,
    APPROXIMATE,
    PRECISE,
    DENIED,
    PERMANENTLY_DENIED
}

/**
 * Truthful foreground location session states.
 */
enum class LocationStatusState(val label: String) {
    OFF("Off"),
    PERMISSION_REQUIRED("Permission required"),
    PERMISSION_DENIED("Permission denied"),
    ACQUIRING("Acquiring"),
    LOCATED("Located"),
    APPROXIMATE("Approximate"),
    STALE_OR_UNAVAILABLE("Stale or unavailable"),
    LOCATION_SERVICES_DISABLED("Location services disabled"),
    PAUSED_APP_INTERNET_OFF("Paused because app Internet is OFF"),
    PROVIDER_UNAVAILABLE("Provider unavailable")
}

/**
 * In-memory-only location fix. NEVER persisted to disk or logged.
 */
data class LocationFix(
    val latitude: Double,
    val longitude: Double,
    val horizontalAccuracyMeters: Float?,
    val bearing: Float?,
    val timestampMs: Long,
    val elapsedRealtimeNanos: Long,
    val providerLabel: String,
    val isApproximate: Boolean,
    val isFallbackProvider: Boolean
) {
    override fun toString(): String {
        val acc = horizontalAccuracyMeters?.let { "±${it.toInt()}m" } ?: "unknown"
        return "LocationFix(provider=$providerLabel, accuracy=$acc, approx=$isApproximate, fallback=$isFallbackProvider, coords=<redacted>)"
    }

    fun toAndroidLocation(): Location {
        return Location(providerLabel).apply {
            latitude = this@LocationFix.latitude
            longitude = this@LocationFix.longitude
            horizontalAccuracyMeters?.let { accuracy = it }
            bearing?.let { this.bearing = it }
            time = timestampMs
            elapsedRealtimeNanos = this@LocationFix.elapsedRealtimeNanos
        }
    }
}

/**
 * Immutable UI snapshot for the deliberate location selector and status display.
 * Does NOT expose coordinates in [summaryLine] or [toString].
 */
data class LocationUiState(
    val selectedMode: LocationAcquisitionMode = LocationAcquisitionMode.NO_GPS,
    val isSessionActive: Boolean = false,
    val statusState: LocationStatusState = LocationStatusState.OFF,
    val statusMessage: String = "Location is off. Select a mode to begin.",
    val currentFix: LocationFix? = null,
    val accuracyMeters: Float? = null,
    val fixAgeSeconds: Long? = null,
    val activeProviderLabel: String? = null,
    val isFallbackProvider: Boolean = false,
    val permissionState: LocationPermissionState = LocationPermissionState.NONE,
    val isPausedByInternetOff: Boolean = false,
    val canExplicitlyResume: Boolean = false,
    val recenterRequestId: Long = 0L,
    val appInternetEnabled: Boolean = AppNetworkPolicy.isNetworkAllowed()
) {
    val isPuckVisible: Boolean
        get() = isSessionActive &&
            selectedMode != LocationAcquisitionMode.NO_GPS &&
            currentFix != null &&
            statusState != LocationStatusState.OFF &&
            statusState != LocationStatusState.PAUSED_APP_INTERNET_OFF &&
            statusState != LocationStatusState.PERMISSION_DENIED &&
            statusState != LocationStatusState.LOCATION_SERVICES_DISABLED &&
            statusState != LocationStatusState.PROVIDER_UNAVAILABLE

    val statusChipText: String
        get() = when {
            selectedMode == LocationAcquisitionMode.NO_GPS -> "No GPS"
            statusState == LocationStatusState.PAUSED_APP_INTERNET_OFF -> "Paused (Internet OFF)"
            statusState == LocationStatusState.LOCATED && accuracyMeters != null ->
                "Located · ±${accuracyMeters.toInt()} m"
            statusState == LocationStatusState.APPROXIMATE && accuracyMeters != null ->
                "Approximate · ±${accuracyMeters.toInt()} m"
            else -> statusState.label
        }

    override fun toString(): String {
        return "LocationUiState(mode=${selectedMode.name}, active=$isSessionActive, status=${statusState.name}, provider=$activeProviderLabel, fallback=$isFallbackProvider, hasFix=${currentFix != null})"
    }
}

interface LocationFixListener {
    fun onLocationFix(fix: LocationFix)
    fun onProviderUnavailable(reason: String)
    fun onLocationServicesDisabled()
    fun onPermissionRevoked()
    fun onProviderError(errorType: String, message: String)
}

interface VianLocationProvider {
    val providerLabel: String
    val isFallbackProvider: Boolean
    fun start(
        permissionState: LocationPermissionState,
        listener: LocationFixListener
    )
    fun stop()
}

interface LocationEnvironmentChecker {
    fun getPermissionState(): LocationPermissionState
    fun isDeviceLocationServicesEnabled(): Boolean
    fun isGnssProviderAvailable(): Boolean
    fun isPlayServicesAvailable(): Boolean
    fun isSystemAssistedProviderAvailable(): Boolean
    fun isAppInternetEnabled(): Boolean
}

interface LocationProviderFactory {
    fun createProvider(mode: LocationAcquisitionMode): VianLocationProvider
}
