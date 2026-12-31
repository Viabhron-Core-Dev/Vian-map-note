package com.example.map.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.example.network.AppNetworkPolicy
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority

/**
 * Default Android environment inspector for permissions, location services,
 * GNSS provider presence, Google Play Services availability, and app Internet state.
 */
class AndroidLocationEnvironmentChecker(
    context: Context
) : LocationEnvironmentChecker {
    private val appContext = context.applicationContext ?: context
    private val locationManager: LocationManager?
        get() = appContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager

    override fun getPermissionState(): LocationPermissionState {
        val fine = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (fine) return LocationPermissionState.PRECISE

        val coarse = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (coarse) return LocationPermissionState.APPROXIMATE

        return LocationPermissionState.NONE
    }

    override fun isDeviceLocationServicesEnabled(): Boolean {
        val lm = locationManager ?: return false
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                lm.isLocationEnabled
            } else {
                lm.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
                    lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
            }
        } catch (_: Throwable) {
            false
        }
    }

    override fun isGnssProviderAvailable(): Boolean {
        val lm = locationManager ?: return false
        return try {
            lm.allProviders.contains(LocationManager.GPS_PROVIDER)
        } catch (_: Throwable) {
            false
        }
    }

    override fun isPlayServicesAvailable(): Boolean {
        return try {
            GoogleApiAvailability.getInstance()
                .isGooglePlayServicesAvailable(appContext) == ConnectionResult.SUCCESS
        } catch (_: Throwable) {
            false
        }
    }

    override fun isSystemAssistedProviderAvailable(): Boolean {
        val lm = locationManager ?: return false
        return try {
            val providers = lm.allProviders
            providers.contains(LocationManager.NETWORK_PROVIDER) ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && providers.contains(LocationManager.FUSED_PROVIDER))
        } catch (_: Throwable) {
            false
        }
    }

    override fun isAppInternetEnabled(): Boolean = AppNetworkPolicy.isNetworkAllowed()
}

/**
 * Mode 1: Strict no-op provider when location is set to No GPS.
 */
class NoGpsLocationProvider : VianLocationProvider {
    override val providerLabel: String = "Off"
    override val isFallbackProvider: Boolean = false
    override fun start(permissionState: LocationPermissionState, listener: LocationFixListener) = Unit
    override fun stop() = Unit
}

/**
 * Mode 2: Private Offline GPS provider.
 * Uses Android [LocationManager.GPS_PROVIDER] ONLY — never requests
 * NETWORK_PROVIDER, PASSIVE_PROVIDER, FUSED_PROVIDER, or Play Services.
 * Note: Cannot disable Android OS-level A-GPS assistance managed by firmware.
 */
class AndroidGnssLocationProvider(
    context: Context
) : VianLocationProvider {
    private val appContext = context.applicationContext ?: context
    private val locationManager: LocationManager? =
        appContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager

    override val providerLabel: String = "Device GNSS (GPS only)"
    override val isFallbackProvider: Boolean = false

    private var activeListener: LocationListener? = null
    private var activeCallback: LocationFixListener? = null

    @SuppressLint("MissingPermission")
    override fun start(
        permissionState: LocationPermissionState,
        listener: LocationFixListener
    ) {
        stop()
        if (permissionState != LocationPermissionState.PRECISE) {
            listener.onPermissionRevoked()
            return
        }
        val lm = locationManager
        if (lm == null) {
            listener.onProviderUnavailable("LocationManager is unavailable on this device.")
            return
        }
        val hasGps = try {
            lm.allProviders.contains(LocationManager.GPS_PROVIDER)
        } catch (_: Throwable) {
            false
        }
        if (!hasGps) {
            listener.onProviderUnavailable("Device GNSS provider is unavailable.")
            return
        }
        val gpsEnabled = try {
            lm.isProviderEnabled(LocationManager.GPS_PROVIDER)
        } catch (_: Throwable) {
            false
        }
        if (!gpsEnabled) {
            listener.onLocationServicesDisabled()
            return
        }

        val androidListener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                if (location.provider != null && location.provider != LocationManager.GPS_PROVIDER) {
                    return
                }
                listener.onLocationFix(location.toLocationFix(providerLabel, isApproximate = false, isFallback = false))
            }

            override fun onProviderDisabled(provider: String) {
                if (provider == LocationManager.GPS_PROVIDER) {
                    listener.onLocationServicesDisabled()
                }
            }

            override fun onProviderEnabled(provider: String) = Unit

            @Deprecated("Deprecated in Android API")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
        }

        activeListener = androidListener
        activeCallback = listener

        try {
            lm.requestLocationUpdates(
                LocationManager.GPS_PROVIDER,
                MIN_INTERVAL_MS,
                MIN_DISTANCE_METERS,
                androidListener,
                Looper.getMainLooper()
            )
        } catch (_: SecurityException) {
            stop()
            listener.onPermissionRevoked()
        } catch (e: IllegalArgumentException) {
            stop()
            listener.onProviderUnavailable("GNSS provider unavailable: ${e::class.simpleName}")
        } catch (e: Throwable) {
            stop()
            listener.onProviderError(e::class.simpleName ?: "GnssError", "Failed to start GNSS provider.")
        }
    }

    override fun stop() {
        val listener = activeListener
        activeListener = null
        activeCallback = null
        if (listener != null) {
            try {
                locationManager?.removeUpdates(listener)
            } catch (_: Throwable) {
            }
        }
    }

    private companion object {
        const val MIN_INTERVAL_MS = 2_000L
        const val MIN_DISTANCE_METERS = 1f
    }
}

/**
 * Mode 3 (Primary): Google Play Services FusedLocationProviderClient.
 * Foreground-only; stopped immediately when paused, switched, or when app Internet turns OFF.
 */
class PlayServicesFusedLocationProvider(
    context: Context
) : VianLocationProvider {
    private val appContext = context.applicationContext ?: context
    private val fusedClient: FusedLocationProviderClient by lazy {
        LocationServices.getFusedLocationProviderClient(appContext)
    }

    override val providerLabel: String = "Google Play Services Fused"
    override val isFallbackProvider: Boolean = false

    private var activeCallback: LocationCallback? = null

    @SuppressLint("MissingPermission")
    override fun start(
        permissionState: LocationPermissionState,
        listener: LocationFixListener
    ) {
        stop()
        if (permissionState != LocationPermissionState.PRECISE &&
            permissionState != LocationPermissionState.APPROXIMATE
        ) {
            listener.onPermissionRevoked()
            return
        }

        val isApproxOnly = permissionState == LocationPermissionState.APPROXIMATE
        val priority = if (isApproxOnly) {
            Priority.PRIORITY_BALANCED_POWER_ACCURACY
        } else {
            Priority.PRIORITY_HIGH_ACCURACY
        }

        val request = LocationRequest.Builder(priority, INTERVAL_MS)
            .setMinUpdateIntervalMillis(MIN_INTERVAL_MS)
            .setMinUpdateDistanceMeters(MIN_DISTANCE_METERS)
            .setWaitForAccurateLocation(false)
            .build()

        val callback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                val loc = result.lastLocation ?: return
                listener.onLocationFix(
                    loc.toLocationFix(
                        providerLabel = providerLabel,
                        isApproximate = isApproxOnly,
                        isFallback = false
                    )
                )
            }
        }
        activeCallback = callback

        try {
            fusedClient.requestLocationUpdates(request, callback, Looper.getMainLooper())
                .addOnFailureListener { error ->
                    if (error is SecurityException) {
                        stop()
                        listener.onPermissionRevoked()
                    } else {
                        listener.onProviderError(
                            error::class.simpleName ?: "FusedLocationError",
                            "Online assisted location request failed."
                        )
                    }
                }
        } catch (_: SecurityException) {
            stop()
            listener.onPermissionRevoked()
        } catch (e: Throwable) {
            stop()
            listener.onProviderError(e::class.simpleName ?: "FusedStartError", "Unable to start fused location.")
        }
    }

    override fun stop() {
        val cb = activeCallback
        activeCallback = null
        if (cb != null) {
            try {
                fusedClient.removeLocationUpdates(cb)
            } catch (_: Throwable) {
            }
        }
    }

    private companion object {
        const val INTERVAL_MS = 3_000L
        const val MIN_INTERVAL_MS = 1_500L
        const val MIN_DISTANCE_METERS = 2f
    }
}

/**
 * Mode 3 (Explicitly Labelled Fallback): Used ONLY when Google Play Services is unavailable.
 * Uses Android system-assisted providers (NETWORK_PROVIDER or API 31+ FUSED_PROVIDER),
 * and NEVER silently impersonates Private Offline GPS.
 */
class SystemAssistedFallbackLocationProvider(
    context: Context
) : VianLocationProvider {
    private val appContext = context.applicationContext ?: context
    private val locationManager: LocationManager? =
        appContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager

    override val providerLabel: String = "Android System Assisted (Fallback)"
    override val isFallbackProvider: Boolean = true

    private var activeListener: LocationListener? = null
    private var activeProviderName: String? = null

    @SuppressLint("MissingPermission")
    override fun start(
        permissionState: LocationPermissionState,
        listener: LocationFixListener
    ) {
        stop()
        if (permissionState != LocationPermissionState.PRECISE &&
            permissionState != LocationPermissionState.APPROXIMATE
        ) {
            listener.onPermissionRevoked()
            return
        }
        val lm = locationManager
        if (lm == null) {
            listener.onProviderUnavailable("LocationManager is unavailable on this device.")
            return
        }

        val candidates = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(LocationManager.FUSED_PROVIDER)
            }
            add(LocationManager.NETWORK_PROVIDER)
        }
        val availableProviders = try {
            lm.allProviders.toSet()
        } catch (_: Throwable) {
            emptySet()
        }
        val chosen = candidates.firstOrNull { provider ->
            availableProviders.contains(provider) &&
                runCatching { lm.isProviderEnabled(provider) }.getOrDefault(false)
        }
        if (chosen == null) {
            val anyPresent = candidates.any { availableProviders.contains(it) }
            if (anyPresent) {
                listener.onLocationServicesDisabled()
            } else {
                listener.onProviderUnavailable(
                    "Google Play Services and Android system-assisted location providers are unavailable."
                )
            }
            return
        }

        val isApproxOnly = permissionState == LocationPermissionState.APPROXIMATE
        val displayLabel = "$providerLabel · $chosen"
        val androidListener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                listener.onLocationFix(
                    location.toLocationFix(
                        providerLabel = displayLabel,
                        isApproximate = isApproxOnly || chosen == LocationManager.NETWORK_PROVIDER,
                        isFallback = true
                    )
                )
            }

            override fun onProviderDisabled(provider: String) {
                if (provider == chosen) {
                    listener.onLocationServicesDisabled()
                }
            }

            override fun onProviderEnabled(provider: String) = Unit

            @Deprecated("Deprecated in Android API")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
        }

        activeListener = androidListener
        activeProviderName = chosen

        try {
            lm.requestLocationUpdates(
                chosen,
                INTERVAL_MS,
                MIN_DISTANCE_METERS,
                androidListener,
                Looper.getMainLooper()
            )
        } catch (_: SecurityException) {
            stop()
            listener.onPermissionRevoked()
        } catch (e: Throwable) {
            stop()
            listener.onProviderError(
                e::class.simpleName ?: "SystemAssistedError",
                "Failed to start Android system-assisted fallback provider."
            )
        }
    }

    override fun stop() {
        val listener = activeListener
        activeListener = null
        activeProviderName = null
        if (listener != null) {
            try {
                locationManager?.removeUpdates(listener)
            } catch (_: Throwable) {
            }
        }
    }

    private companion object {
        const val INTERVAL_MS = 3_000L
        const val MIN_DISTANCE_METERS = 5f
    }
}

class DefaultLocationProviderFactory(
    private val context: Context,
    private val envChecker: LocationEnvironmentChecker
) : LocationProviderFactory {
    override fun createProvider(mode: LocationAcquisitionMode): VianLocationProvider {
        return when (mode) {
            LocationAcquisitionMode.NO_GPS -> NoGpsLocationProvider()
            LocationAcquisitionMode.PRIVATE_OFFLINE_GPS -> AndroidGnssLocationProvider(context)
            LocationAcquisitionMode.ONLINE_ASSISTED -> {
                if (envChecker.isPlayServicesAvailable()) {
                    PlayServicesFusedLocationProvider(context)
                } else {
                    SystemAssistedFallbackLocationProvider(context)
                }
            }
        }
    }
}

internal fun Location.toLocationFix(
    providerLabel: String,
    isApproximate: Boolean,
    isFallback: Boolean
): LocationFix {
    val nowMs = System.currentTimeMillis()
    val elapsedNanos = try {
        if (elapsedRealtimeNanos > 0L) elapsedRealtimeNanos else SystemClock.elapsedRealtimeNanos()
    } catch (_: Throwable) {
        SystemClock.elapsedRealtimeNanos()
    }
    return LocationFix(
        latitude = latitude,
        longitude = longitude,
        horizontalAccuracyMeters = if (hasAccuracy()) accuracy else null,
        bearing = if (hasBearing()) bearing else null,
        timestampMs = if (time > 0L) time else nowMs,
        elapsedRealtimeNanos = elapsedNanos,
        providerLabel = providerLabel,
        isApproximate = isApproximate,
        isFallbackProvider = isFallback
    )
}
