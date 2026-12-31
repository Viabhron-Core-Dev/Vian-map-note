package com.example.map.location

import android.os.SystemClock
import com.example.diagnostics.DiagnosticRepository
import com.example.diagnostics.LogSeverity
import com.example.network.AppNetworkPolicy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Coordinates foreground-only location acquisition across the three modes:
 * [LocationAcquisitionMode.NO_GPS], [LocationAcquisitionMode.PRIVATE_OFFLINE_GPS],
 * and [LocationAcquisitionMode.ONLINE_ASSISTED].
 *
 * Guarantees:
 * - Restoring a persisted mode NEVER auto-starts location updates.
 * - Switching modes stops and removes the old provider BEFORE starting the new one.
 * - Private Offline GPS requires PRECISE permission and keeps running with app Internet OFF.
 * - Online Assisted Location pauses cleanly when app Internet turns OFF and requires explicit resume.
 * - Never persists coordinates or logs lat/lng/addresses/raw Location objects.
 * - Recenter is requested strictly once per explicit activation (never continuous camera follow).
 */
class MapLocationController(
    private val envChecker: LocationEnvironmentChecker,
    private val providerFactory: LocationProviderFactory,
    private val scope: CoroutineScope,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val elapsedMs: () -> Long = { SystemClock.elapsedRealtime() },
    private val staleAfterMs: Long = DEFAULT_STALE_AFTER_MS,
    private val autoRegisterNetworkPolicyListener: Boolean = true
) {
    private val _state = MutableStateFlow(
        LocationUiState(
            appInternetEnabled = envChecker.isAppInternetEnabled()
        )
    )
    val state: StateFlow<LocationUiState> = _state.asStateFlow()

    private var activeProvider: VianLocationProvider? = null
    private var stalenessJob: Job? = null
    private var pendingOneTimeRecenter: Boolean = false
    private var lastRecenterSequence: Long = 0L
    private var sessionToken: Long = 0L

    private val policyListener: (Boolean) -> Unit = { enabled ->
        onAppInternetChanged(enabled)
    }

    init {
        if (autoRegisterNetworkPolicyListener) {
            AppNetworkPolicy.addPolicyChangeListener(policyListener)
        }
    }

    /**
     * Restores the persisted mode preference on launch WITHOUT auto-starting tracking.
     */
    fun restoreSavedMode(mode: LocationAcquisitionMode) {
        if (_state.value.isSessionActive) return
        val perm = envChecker.getPermissionState()
        val message = when (mode) {
            LocationAcquisitionMode.NO_GPS -> "Location is off. Select a mode to begin."
            LocationAcquisitionMode.PRIVATE_OFFLINE_GPS ->
                "Private Offline GPS selected. Tap Resume to start (does not auto-start on launch)."
            LocationAcquisitionMode.ONLINE_ASSISTED ->
                "Online Assisted Location selected. Tap Resume to start (does not auto-start on launch)."
        }
        _state.value = _state.value.copy(
            selectedMode = mode,
            isSessionActive = false,
            statusState = LocationStatusState.OFF,
            statusMessage = message,
            currentFix = null,
            accuracyMeters = null,
            fixAgeSeconds = null,
            activeProviderLabel = null,
            isFallbackProvider = false,
            permissionState = perm,
            isPausedByInternetOff = false,
            canExplicitlyResume = mode != LocationAcquisitionMode.NO_GPS,
            appInternetEnabled = envChecker.isAppInternetEnabled()
        )
        logPrivacySafe(LogSeverity.INFO, "Restored saved mode=${mode.name} without auto-starting")
    }

    /**
     * Deliberate mode selection initiated by the user.
     * Always stops any prior provider BEFORE checking or starting the new one.
     */
    fun selectAndActivateMode(
        mode: LocationAcquisitionMode,
        explicitPermissionOverride: LocationPermissionState? = null
    ) {
        stopActiveProviderInternal(clearFix = true)
        pendingOneTimeRecenter = mode != LocationAcquisitionMode.NO_GPS

        if (mode == LocationAcquisitionMode.NO_GPS) {
            pendingOneTimeRecenter = false
            _state.value = LocationUiState(
                selectedMode = LocationAcquisitionMode.NO_GPS,
                isSessionActive = false,
                statusState = LocationStatusState.OFF,
                statusMessage = "Location is off. No location requests are active.",
                permissionState = explicitPermissionOverride ?: envChecker.getPermissionState(),
                appInternetEnabled = envChecker.isAppInternetEnabled()
            )
            logPrivacySafe(LogSeverity.INFO, "Location mode set to NO_GPS; provider stopped and fix cleared")
            return
        }

        val permission = explicitPermissionOverride ?: envChecker.getPermissionState()
        val internetEnabled = envChecker.isAppInternetEnabled()

        // Gate 1: App Internet policy (applies ONLY to ONLINE_ASSISTED)
        if (mode.requiresAppInternet && !internetEnabled) {
            _state.value = _state.value.copy(
                selectedMode = mode,
                isSessionActive = false,
                statusState = LocationStatusState.PAUSED_APP_INTERNET_OFF,
                statusMessage = "Paused because app Internet is OFF. Turn app Internet ON and tap Resume.",
                currentFix = null,
                accuracyMeters = null,
                fixAgeSeconds = null,
                activeProviderLabel = null,
                isFallbackProvider = false,
                permissionState = permission,
                isPausedByInternetOff = true,
                canExplicitlyResume = true,
                appInternetEnabled = false
            )
            logPrivacySafe(LogSeverity.INFO, "mode=${mode.name} paused because app Internet is OFF")
            return
        }

        // Gate 2: Permissions
        when {
            permission == LocationPermissionState.DENIED ||
                permission == LocationPermissionState.PERMANENTLY_DENIED -> {
                _state.value = _state.value.copy(
                    selectedMode = mode,
                    isSessionActive = false,
                    statusState = LocationStatusState.PERMISSION_DENIED,
                    statusMessage = if (permission == LocationPermissionState.PERMANENTLY_DENIED) {
                        "Location permission denied permanently. Enable it in App Settings."
                    } else {
                        "Location permission denied. Grant permission to use ${mode.title}."
                    },
                    currentFix = null,
                    accuracyMeters = null,
                    fixAgeSeconds = null,
                    permissionState = permission,
                    isPausedByInternetOff = false,
                    canExplicitlyResume = true,
                    appInternetEnabled = internetEnabled
                )
                logPrivacySafe(LogSeverity.WARNING, "mode=${mode.name} blocked: status=PERMISSION_DENIED")
                return
            }

            permission == LocationPermissionState.NONE -> {
                _state.value = _state.value.copy(
                    selectedMode = mode,
                    isSessionActive = false,
                    statusState = LocationStatusState.PERMISSION_REQUIRED,
                    statusMessage = if (mode.requiresFineLocation) {
                        "Precise location permission is required for Private Offline GPS."
                    } else {
                        "Location permission is required for Online Assisted Location."
                    },
                    currentFix = null,
                    accuracyMeters = null,
                    fixAgeSeconds = null,
                    permissionState = permission,
                    isPausedByInternetOff = false,
                    canExplicitlyResume = true,
                    appInternetEnabled = internetEnabled
                )
                logPrivacySafe(LogSeverity.INFO, "mode=${mode.name} awaiting permission")
                return
            }

            mode.requiresFineLocation && permission == LocationPermissionState.APPROXIMATE -> {
                _state.value = _state.value.copy(
                    selectedMode = mode,
                    isSessionActive = false,
                    statusState = LocationStatusState.PERMISSION_REQUIRED,
                    statusMessage = "Precise location permission is required for Private Offline GPS. Approximate access alone cannot use GNSS-only positioning.",
                    currentFix = null,
                    accuracyMeters = null,
                    fixAgeSeconds = null,
                    permissionState = permission,
                    isPausedByInternetOff = false,
                    canExplicitlyResume = true,
                    appInternetEnabled = internetEnabled
                )
                logPrivacySafe(LogSeverity.WARNING, "mode=PRIVATE_OFFLINE_GPS blocked: only approximate permission granted")
                return
            }
        }

        // Gate 3: Device location services
        if (!envChecker.isDeviceLocationServicesEnabled()) {
            _state.value = _state.value.copy(
                selectedMode = mode,
                isSessionActive = false,
                statusState = LocationStatusState.LOCATION_SERVICES_DISABLED,
                statusMessage = "Device location services are turned off. Enable Location in system settings.",
                currentFix = null,
                accuracyMeters = null,
                fixAgeSeconds = null,
                permissionState = permission,
                isPausedByInternetOff = false,
                canExplicitlyResume = true,
                appInternetEnabled = internetEnabled
            )
            logPrivacySafe(LogSeverity.WARNING, "mode=${mode.name} blocked: LOCATION_SERVICES_DISABLED")
            return
        }

        // Gate 4: Provider availability
        if (mode == LocationAcquisitionMode.PRIVATE_OFFLINE_GPS && !envChecker.isGnssProviderAvailable()) {
            _state.value = _state.value.copy(
                selectedMode = mode,
                isSessionActive = false,
                statusState = LocationStatusState.PROVIDER_UNAVAILABLE,
                statusMessage = "Device GNSS provider is unavailable. Private Offline GPS will not fall back to network location.",
                currentFix = null,
                accuracyMeters = null,
                fixAgeSeconds = null,
                activeProviderLabel = null,
                isFallbackProvider = false,
                permissionState = permission,
                isPausedByInternetOff = false,
                canExplicitlyResume = true,
                appInternetEnabled = internetEnabled
            )
            logPrivacySafe(LogSeverity.WARNING, "mode=PRIVATE_OFFLINE_GPS provider unavailable")
            return
        }

        if (mode == LocationAcquisitionMode.ONLINE_ASSISTED &&
            !envChecker.isPlayServicesAvailable() &&
            !envChecker.isSystemAssistedProviderAvailable()
        ) {
            _state.value = _state.value.copy(
                selectedMode = mode,
                isSessionActive = false,
                statusState = LocationStatusState.PROVIDER_UNAVAILABLE,
                statusMessage = "Google Play Services and system-assisted location providers are unavailable. Will not silently switch to Private Offline GPS.",
                currentFix = null,
                accuracyMeters = null,
                fixAgeSeconds = null,
                activeProviderLabel = null,
                isFallbackProvider = false,
                permissionState = permission,
                isPausedByInternetOff = false,
                canExplicitlyResume = true,
                appInternetEnabled = internetEnabled
            )
            logPrivacySafe(LogSeverity.WARNING, "mode=ONLINE_ASSISTED no assisted provider available")
            return
        }

        val provider = providerFactory.createProvider(mode)
        activeProvider = provider
        val myToken = ++sessionToken

        val initialStatus = if (mode == LocationAcquisitionMode.ONLINE_ASSISTED && permission == LocationPermissionState.APPROXIMATE) {
            LocationStatusState.ACQUIRING
        } else {
            LocationStatusState.ACQUIRING
        }
        val initialMessage = buildString {
            append("Acquiring fix via ${provider.providerLabel}")
            if (provider.isFallbackProvider) {
                append(" (Play Services unavailable)")
            }
            if (permission == LocationPermissionState.APPROXIMATE) {
                append(" · Approximate accuracy only")
            }
            append("…")
        }

        _state.value = _state.value.copy(
            selectedMode = mode,
            isSessionActive = true,
            statusState = initialStatus,
            statusMessage = initialMessage,
            currentFix = null,
            accuracyMeters = null,
            fixAgeSeconds = null,
            activeProviderLabel = provider.providerLabel,
            isFallbackProvider = provider.isFallbackProvider,
            permissionState = permission,
            isPausedByInternetOff = false,
            canExplicitlyResume = false,
            appInternetEnabled = internetEnabled
        )

        startStalenessTicker(myToken)
        logPrivacySafe(
            LogSeverity.INFO,
            "Started mode=${mode.name} provider=${provider.providerLabel} fallback=${provider.isFallbackProvider}"
        )

        provider.start(
            permissionState = permission,
            listener = object : LocationFixListener {
                override fun onLocationFix(fix: LocationFix) {
                    if (myToken != sessionToken) return
                    handleIncomingFix(fix, permission)
                }

                override fun onProviderUnavailable(reason: String) {
                    if (myToken != sessionToken) return
                    stopActiveProviderInternal(clearFix = true)
                    _state.value = _state.value.copy(
                        isSessionActive = false,
                        statusState = LocationStatusState.PROVIDER_UNAVAILABLE,
                        statusMessage = reason,
                        activeProviderLabel = null,
                        isFallbackProvider = false,
                        canExplicitlyResume = true
                    )
                    logPrivacySafe(LogSeverity.WARNING, "Provider unavailable for mode=${mode.name}")
                }

                override fun onLocationServicesDisabled() {
                    if (myToken != sessionToken) return
                    stopActiveProviderInternal(clearFix = true)
                    _state.value = _state.value.copy(
                        isSessionActive = false,
                        statusState = LocationStatusState.LOCATION_SERVICES_DISABLED,
                        statusMessage = "Device location services were turned off.",
                        canExplicitlyResume = true
                    )
                    logPrivacySafe(LogSeverity.WARNING, "Location services disabled during mode=${mode.name}")
                }

                override fun onPermissionRevoked() {
                    if (myToken != sessionToken) return
                    stopActiveProviderInternal(clearFix = true)
                    _state.value = _state.value.copy(
                        isSessionActive = false,
                        statusState = LocationStatusState.PERMISSION_DENIED,
                        statusMessage = "Location permission is missing or was revoked.",
                        permissionState = LocationPermissionState.DENIED,
                        canExplicitlyResume = true
                    )
                    logPrivacySafe(LogSeverity.WARNING, "Permission revoked/SecurityException for mode=${mode.name}")
                }

                override fun onProviderError(errorType: String, message: String) {
                    if (myToken != sessionToken) return
                    _state.value = _state.value.copy(
                        statusState = LocationStatusState.STALE_OR_UNAVAILABLE,
                        statusMessage = message
                    )
                    logPrivacySafe(LogSeverity.WARNING, "Provider error mode=${mode.name} type=$errorType")
                }
            }
        )
    }

    /**
     * Explicitly resumes the currently selected mode after a pause (e.g., Internet OFF or screen stop).
     */
    fun resumeSelectedMode() {
        val mode = _state.value.selectedMode
        if (mode == LocationAcquisitionMode.NO_GPS) return
        selectAndActivateMode(mode)
    }

    /**
     * Called when app Internet toggle changes.
     * - If ONLINE_ASSISTED is active and Internet turns OFF: stop immediately, keep mode selected,
     *   show paused state, require explicit Resume even after Internet turns back ON.
     * - If PRIVATE_OFFLINE_GPS is active: continue uninterrupted.
     */
    fun onAppInternetChanged(enabled: Boolean) {
        val current = _state.value
        if (!enabled && current.selectedMode == LocationAcquisitionMode.ONLINE_ASSISTED && current.isSessionActive) {
            stopActiveProviderInternal(clearFix = false)
            _state.value = current.copy(
                isSessionActive = false,
                statusState = LocationStatusState.PAUSED_APP_INTERNET_OFF,
                statusMessage = "Paused because app Internet is OFF. Turn app Internet ON and tap Resume.",
                isPausedByInternetOff = true,
                canExplicitlyResume = true,
                appInternetEnabled = false
            )
            logPrivacySafe(LogSeverity.INFO, "ONLINE_ASSISTED paused because app Internet turned OFF")
            return
        }

        val updatedMessage = if (enabled && current.isPausedByInternetOff && current.selectedMode == LocationAcquisitionMode.ONLINE_ASSISTED) {
            "App Internet is back ON. Tap Resume to restart Online Assisted Location."
        } else {
            current.statusMessage
        }
        _state.value = current.copy(
            appInternetEnabled = enabled,
            statusMessage = updatedMessage,
            canExplicitlyResume = current.canExplicitlyResume ||
                (enabled && current.isPausedByInternetOff && current.selectedMode == LocationAcquisitionMode.ONLINE_ASSISTED)
        )
    }

    fun onPermissionResult(permissionState: LocationPermissionState) {
        val current = _state.value
        _state.value = current.copy(permissionState = permissionState)
        if (current.selectedMode == LocationAcquisitionMode.NO_GPS) return

        when (permissionState) {
            LocationPermissionState.DENIED,
            LocationPermissionState.PERMANENTLY_DENIED -> {
                stopActiveProviderInternal(clearFix = true)
                _state.value = _state.value.copy(
                    isSessionActive = false,
                    statusState = LocationStatusState.PERMISSION_DENIED,
                    statusMessage = if (permissionState == LocationPermissionState.PERMANENTLY_DENIED) {
                        "Location permission permanently denied. Open App Settings to enable."
                    } else {
                        "Location permission denied. Map continues to work without location."
                    },
                    permissionState = permissionState,
                    canExplicitlyResume = true
                )
            }
            LocationPermissionState.APPROXIMATE -> {
                if (current.selectedMode == LocationAcquisitionMode.PRIVATE_OFFLINE_GPS) {
                    stopActiveProviderInternal(clearFix = true)
                    _state.value = _state.value.copy(
                        isSessionActive = false,
                        statusState = LocationStatusState.PERMISSION_REQUIRED,
                        statusMessage = "Precise location permission is required for Private Offline GPS. Approximate access alone is insufficient.",
                        permissionState = permissionState,
                        canExplicitlyResume = true
                    )
                } else {
                    selectAndActivateMode(current.selectedMode, explicitPermissionOverride = permissionState)
                }
            }
            LocationPermissionState.PRECISE -> {
                selectAndActivateMode(current.selectedMode, explicitPermissionOverride = permissionState)
            }
            LocationPermissionState.NONE -> Unit
        }
    }

    /**
     * Re-checks current fix age against [staleAfterMs] and transitions to [LocationStatusState.STALE_OR_UNAVAILABLE]
     * if the fix is too old or no fix has arrived within the acquisition window.
     */
    fun evaluateStaleness() {
        val current = _state.value
        if (!current.isSessionActive) return
        val fix = current.currentFix ?: return
        val ageMs = computeFixAgeMs(fix)
        val ageSec = (ageMs / 1000L).coerceAtLeast(0L)
        if (ageMs >= staleAfterMs) {
            _state.value = current.copy(
                statusState = LocationStatusState.STALE_OR_UNAVAILABLE,
                statusMessage = "Last fix is stale (${ageSec}s ago) via ${fix.providerLabel}.",
                fixAgeSeconds = ageSec
            )
        } else if (ageSec != current.fixAgeSeconds) {
            _state.value = current.copy(fixAgeSeconds = ageSec)
        }
    }

    /**
     * Stops active location updates when the Map screen is stopped/inactive/disposed.
     * Preserves [LocationUiState.selectedMode] so the user can resume deliberately.
     */
    fun stopForInactiveScreen() {
        val current = _state.value
        val wasActive = current.isSessionActive
        stopActiveProviderInternal(clearFix = false)
        pendingOneTimeRecenter = false
        if (wasActive && current.selectedMode != LocationAcquisitionMode.NO_GPS) {
            _state.value = current.copy(
                isSessionActive = false,
                statusState = LocationStatusState.OFF,
                statusMessage = "Paused while map is inactive. Tap Resume to continue.",
                canExplicitlyResume = true
            )
            logPrivacySafe(LogSeverity.INFO, "Stopped location updates on inactive screen (mode=${current.selectedMode.name})")
        }
    }

    fun release() {
        if (autoRegisterNetworkPolicyListener) {
            AppNetworkPolicy.removePolicyChangeListener(policyListener)
        }
        stopActiveProviderInternal(clearFix = true)
        pendingOneTimeRecenter = false
    }

    private fun handleIncomingFix(fix: LocationFix, permissionState: LocationPermissionState) {
        val isApprox = fix.isApproximate || permissionState == LocationPermissionState.APPROXIMATE
        val status = if (isApprox) LocationStatusState.APPROXIMATE else LocationStatusState.LOCATED
        val ageSec = (computeFixAgeMs(fix) / 1000L).coerceAtLeast(0L)
        val nextRecenterId = if (pendingOneTimeRecenter) {
            pendingOneTimeRecenter = false
            ++lastRecenterSequence
        } else {
            _state.value.recenterRequestId
        }
        val msg = buildString {
            append(if (isApprox) "Approximate location" else "Located")
            fix.horizontalAccuracyMeters?.let { append(" · ±${it.toInt()} m") }
            append(" · ${fix.providerLabel}")
            if (fix.isFallbackProvider) append(" (Fallback)")
        }
        _state.value = _state.value.copy(
            statusState = status,
            statusMessage = msg,
            currentFix = fix,
            accuracyMeters = fix.horizontalAccuracyMeters,
            fixAgeSeconds = ageSec,
            activeProviderLabel = fix.providerLabel,
            isFallbackProvider = fix.isFallbackProvider,
            recenterRequestId = nextRecenterId
        )
    }

    private fun computeFixAgeMs(fix: LocationFix): Long {
        val nowWall = clockMs()
        return (nowWall - fix.timestampMs).coerceAtLeast(0L)
    }

    private fun startStalenessTicker(token: Long) {
        stalenessJob?.cancel()
        stalenessJob = scope.launch {
            while (isActive && token == sessionToken) {
                delay(5_000L)
                if (token == sessionToken) {
                    evaluateStaleness()
                }
            }
        }
    }

    private fun stopActiveProviderInternal(clearFix: Boolean) {
        sessionToken++
        stalenessJob?.cancel()
        stalenessJob = null
        val old = activeProvider
        activeProvider = null
        if (old != null) {
            try {
                old.stop()
            } catch (_: Throwable) {
            }
        }
        if (clearFix) {
            _state.value = _state.value.copy(
                currentFix = null,
                accuracyMeters = null,
                fixAgeSeconds = null
            )
        }
    }

    private fun logPrivacySafe(severity: LogSeverity, message: String) {
        DiagnosticRepository.log(
            severity = severity,
            source = "MapLocationController",
            description = message
        )
    }

    companion object {
        const val DEFAULT_STALE_AFTER_MS = 30_000L
    }
}
