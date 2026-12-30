package com.example.map.engine

import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap

/**
 * Configuration defaults for Stage 1 geographic 3D perspective mode using the retained MapLibre renderer.
 */
object Map3dCameraDefaults {
    /** Initial oblique camera pitch when entering 3D mode (subject to physical-device tuning). */
    const val INITIAL_3D_PITCH_DEGREES: Double = 45.0

    /** Minimum pitch permitted inside 3D mode via two-finger tilt gestures. */
    const val MIN_3D_PITCH_DEGREES: Double = 0.0

    /**
     * Maximum pitch permitted inside 3D mode.
     * Capped at 60° (MapLibre's standard geographic limit) to avoid extreme low-angle horizons
     * that multiply distant tile count and GPU fill-rate on 3 GB RAM devices (Xiaomi Redmi A5).
     */
    const val MAX_3D_PITCH_DEGREES: Double = 60.0

    /**
     * Minimum zoom-out limit while 3D mode is active.
     *
     * Rationale:
     * - [com.example.map.acquisition.VisibleTileCoordinator] fetches OpenFreeMap/OpenMapTiles vector
     *   tiles up to integer zoom 14 with a 24-tile per-viewport safety cap.
     * - [com.example.data.osm.PoiCategoryHighlightDefaults.MIN_POI_HIGHLIGHT_ZOOM] is also 13.0.
     * - At 45°–60° tilt, the visible trapezoid stretches farther than a flat 2D viewport. Keeping
     *   3D mode at city/neighborhood scale (>= 13.0) prevents excessive horizon tile churn and keeps
     *   memory/GPU load bounded on the Redmi A5 (3 GB RAM).
     */
    const val MIN_3D_ZOOM: Double = 13.0

    /** Standard duration for smooth camera transitions inside 3D mode (north reset / camera reset). */
    const val CAMERA_ANIMATION_MS: Int = 350
}

/**
 * Immutable primitive camera snapshot decoupled from MapLibre/GL/View instances.
 * Safe to hold in memory across recompositions and pause/resume cycles without leaking MapView.
 */
data class GeographicCameraSnapshot(
    val latitude: Double,
    val longitude: Double,
    val zoom: Double,
    val bearing: Double,
    val tilt: Double
) {
    fun normalized(): GeographicCameraSnapshot = copy(
        latitude = if (latitude.isFinite()) latitude.coerceIn(-85.05112878, 85.05112878) else 0.0,
        longitude = if (longitude.isFinite()) normalizeLng(longitude) else 0.0,
        zoom = if (zoom.isFinite()) zoom.coerceIn(0.0, 22.0) else Map3dCameraDefaults.MIN_3D_ZOOM,
        bearing = if (bearing.isFinite()) normalizeBearing(bearing) else 0.0,
        tilt = if (tilt.isFinite()) tilt.coerceIn(0.0, Map3dCameraDefaults.MAX_3D_PITCH_DEGREES) else 0.0
    )

    companion object {
        internal fun normalizeLng(lng: Double): Double {
            var value = lng % 360.0
            if (value > 180.0) value -= 360.0
            if (value < -180.0) value += 360.0
            return value
        }

        internal fun normalizeBearing(bearing: Double): Double {
            var value = bearing % 360.0
            if (value < 0.0) value += 360.0
            return if (value >= 360.0) 0.0 else value
        }
    }
}

/**
 * Transient in-memory state for an active geographic 3D map session.
 * Never persisted to DataStore or Room; exiting 3D clears all snapshots cleanly.
 */
data class Map3dSessionState(
    val isActive: Boolean = false,
    val saved2dCamera: GeographicCameraSnapshot? = null,
    val initial3dCamera: GeographicCameraSnapshot? = null,
    val saved2dMinZoom: Double = 0.0,
    val saved2dMaxPitch: Double = Map3dCameraDefaults.MAX_3D_PITCH_DEGREES,
    val saved2dIsNorthLocked: Boolean = false,
    val current3dBearing: Double = 0.0,
    val current3dPitch: Double = 0.0
)

/**
 * Pure camera math helpers for Stage 1 geographic 3D mode.
 */
object Map3dCameraMath {

    /**
     * Computes the initial 3D perspective camera derived from the exact current 2D camera.
     * - Preserves exact geographic center (latitude, longitude) and bearing.
     * - Zooms in to [minZoom] only when the current 2D zoom is farther out than [minZoom].
     * - Applies oblique [initialPitch] clamped within [0, maxPitch].
     */
    fun computeInitial3dCamera(
        from2d: GeographicCameraSnapshot,
        minZoom: Double = Map3dCameraDefaults.MIN_3D_ZOOM,
        initialPitch: Double = Map3dCameraDefaults.INITIAL_3D_PITCH_DEGREES,
        maxPitch: Double = Map3dCameraDefaults.MAX_3D_PITCH_DEGREES
    ): GeographicCameraSnapshot {
        val clean = from2d.normalized()
        return GeographicCameraSnapshot(
            latitude = clean.latitude,
            longitude = clean.longitude,
            zoom = maxOf(clean.zoom, minZoom),
            bearing = clean.bearing,
            tilt = initialPitch.coerceIn(Map3dCameraDefaults.MIN_3D_PITCH_DEGREES, maxPitch)
        )
    }

    /**
     * Computes a North-reset camera target while preserving the active 3D tilt/pitch, zoom, and center.
     */
    fun compute3dNorthReset(
        current: GeographicCameraSnapshot,
        minZoom: Double = Map3dCameraDefaults.MIN_3D_ZOOM,
        maxPitch: Double = Map3dCameraDefaults.MAX_3D_PITCH_DEGREES
    ): GeographicCameraSnapshot {
        val clean = current.normalized()
        return GeographicCameraSnapshot(
            latitude = clean.latitude,
            longitude = clean.longitude,
            zoom = maxOf(clean.zoom, minZoom),
            bearing = 0.0,
            tilt = clean.tilt.coerceIn(Map3dCameraDefaults.MIN_3D_PITCH_DEGREES, maxPitch)
        )
    }
}

/**
 * Minimal adapter over MapLibreMap camera/gesture/constraint APIs so 3D transition logic
 * can be thoroughly unit-tested on the JVM without native OpenGL or mock libraries.
 */
internal interface Map3dCameraAdapter {
    fun getCameraSnapshot(): GeographicCameraSnapshot?
    fun getMinZoomLevel(): Double
    fun getMaxPitch(): Double
    fun setMinZoomPreference(minZoom: Double)
    fun setMaxPitchPreference(maxPitch: Double)
    fun setTiltGesturesEnabled(enabled: Boolean)
    fun setRotateGesturesEnabled(enabled: Boolean)
    fun moveCamera(snapshot: GeographicCameraSnapshot)
    fun animateCamera(snapshot: GeographicCameraSnapshot, durationMs: Int = Map3dCameraDefaults.CAMERA_ANIMATION_MS)
}

internal class MapLibre3dCameraAdapter(
    private val map: MapLibreMap
) : Map3dCameraAdapter {

    override fun getCameraSnapshot(): GeographicCameraSnapshot? {
        val pos = map.cameraPosition
        val target = pos.target ?: return null
        return GeographicCameraSnapshot(
            latitude = target.latitude,
            longitude = target.longitude,
            zoom = pos.zoom,
            bearing = pos.bearing,
            tilt = pos.tilt
        ).normalized()
    }

    override fun getMinZoomLevel(): Double = map.minZoomLevel

    override fun getMaxPitch(): Double = map.maxPitch

    override fun setMinZoomPreference(minZoom: Double) {
        map.setMinZoomPreference(minZoom)
    }

    override fun setMaxPitchPreference(maxPitch: Double) {
        map.setMaxPitchPreference(maxPitch)
    }

    override fun setTiltGesturesEnabled(enabled: Boolean) {
        map.uiSettings.isTiltGesturesEnabled = enabled
    }

    override fun setRotateGesturesEnabled(enabled: Boolean) {
        map.uiSettings.isRotateGesturesEnabled = enabled
    }

    override fun moveCamera(snapshot: GeographicCameraSnapshot) {
        val cameraPos = CameraPosition.Builder()
            .target(LatLng(snapshot.latitude, snapshot.longitude))
            .zoom(snapshot.zoom)
            .bearing(snapshot.bearing)
            .tilt(snapshot.tilt)
            .build()
        map.moveCamera(CameraUpdateFactory.newCameraPosition(cameraPos))
    }

    override fun animateCamera(snapshot: GeographicCameraSnapshot, durationMs: Int) {
        val cameraPos = CameraPosition.Builder()
            .target(LatLng(snapshot.latitude, snapshot.longitude))
            .zoom(snapshot.zoom)
            .bearing(snapshot.bearing)
            .tilt(snapshot.tilt)
            .build()
        map.animateCamera(CameraUpdateFactory.newCameraPosition(cameraPos), durationMs)
    }
}
