package com.example.map.engine

import android.content.Context
import android.graphics.PointF
import android.graphics.RectF
import com.example.data.db.OsmPoiRecord
import com.example.data.db.UserPlaceEntity
import com.example.data.osm.CategoryHighlightedPoi
import com.example.data.osm.PoiCategoryHighlightDefaults
import com.example.data.osm.PoiLatLngCorner
import com.example.data.osm.PoiViewportBounds
import com.example.data.places.RoutePoint
import com.example.data.places.SavedRouteModel
import com.example.diagnostics.DiagnosticRepository
import com.example.diagnostics.LogSeverity
import com.example.map.acquisition.VisibleTileCoordinator
import com.example.map.composition.MapComposition
import com.example.map.location.LocationFix
import com.example.map.source.MapStyleDefinition
import org.maplibre.android.location.LocationComponentActivationOptions
import org.maplibre.android.location.LocationComponentOptions
import org.maplibre.android.location.modes.CameraMode
import org.maplibre.android.location.modes.RenderMode
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.RasterLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.android.style.sources.RasterSource
import org.maplibre.android.style.sources.TileSet
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point

/**
 * Controller and lifecycle manager for the native MapLibre MapView.
 * Provides clean encapsulation away from Compose business logic.
 * Manages hybrid style composition and triggers visible-tile acquisition.
 */
class MapEngineController(
    context: Context,
    val initialLat: Double,
    val initialLng: Double,
    val initialZoom: Double,
    val initialBearing: Double,
    private val onCameraMoved: (lat: Double, lng: Double, zoom: Double, bearing: Double) -> Unit,
    visibleTileCoordinatorFactory: (() -> VisibleTileCoordinator)? = null
) {
    private val appContext: Context = context.applicationContext ?: context

    private var targetInitialLat: Double = initialLat
    private var targetInitialLng: Double = initialLng
    private var targetInitialZoom: Double = initialZoom
    private var targetInitialBearing: Double = initialBearing

    @Volatile
    var isReleased: Boolean = false
        private set

    @Volatile
    private var suppressCameraCallbacks: Boolean = false

    var maplibreMap: MapLibreMap? = null
        private set

    var currentStyleDefinition: MapStyleDefinition? = null
        private set

    var currentComposition: MapComposition? = null
        private set

    var isNorthLocked: Boolean = false

    var currentHighlightedPoi: OsmPoiRecord? = null
        private set

    var isHighlightVisible: Boolean = true
        private set

    var currentCategoryHighlightedPois: List<CategoryHighlightedPoi> = emptyList()
        private set

    var isCategoryHighlightVisible: Boolean = false
        private set

    var lastCameraFocusTarget: Pair<Double, Double>? = null
        private set

    var currentPlacemarks: List<UserPlaceEntity> = emptyList()
        private set

    var selectedPlacemarkId: String? = null
        private set

    var currentSavedRoutes: List<SavedRouteModel> = emptyList()
        private set

    var selectedRouteId: String? = null
        private set

    var currentDraftRoutePoints: List<RoutePoint> = emptyList()
        private set

    var currentDraftWaypointPoints: List<RoutePoint> = emptyList()
        private set

    var currentAreaPin: RoutePoint? = null
        private set

    private var lastLongPressElapsedMs: Long = 0L

    @Volatile
    var map3dSession: Map3dSessionState = Map3dSessionState()
        private set

    val is3dModeActive: Boolean
        get() = map3dSession.isActive

    private var cameraAdapterOverrideForTesting: Map3dCameraAdapter? = null
    private var styleAdapterOverrideForTesting: Map3dStyleAdapter? = null
    private var selectionQueryAdapterOverrideForTesting: Map3dSelectionQueryAdapter? = null
    private var projectionOverrideForTesting: ((lat: Double, lng: Double) -> PointF?)? = null
    private var locationPuckSinkOverrideForTesting: LocationPuckSink? = null
    private var activeLocationPuckFix: LocationFix? = null
    private var locationComponentActivatedStyleGen: Long = -1L
    private val sceneStyler = Map3dSceneStyler()
    private var styleGeneration: Long = 0L
    private var cachedEligibleRoadLayerStyleGen: Long = -1L
    private var cachedEligibleRoadLayerIds: List<String> = emptyList()
    var currentSelected3dRoadGeoJson: String? = null
        private set
    private var currentSelected3dRoadStyleGen: Long = -1L
    private var attachedCameraMoveListener: MapLibreMap.OnCameraMoveListener? = null
    private var attachedCameraIdleListener: MapLibreMap.OnCameraIdleListener? = null
    private var attachedMapClickListener: MapLibreMap.OnMapClickListener? = null
    private var attachedMapLongClickListener: MapLibreMap.OnMapLongClickListener? = null

    var onMapTap: ((lat: Double, lng: Double) -> Boolean)? = null
    var onEmptyMapSingleTap: ((lat: Double, lng: Double) -> Unit)? = null
    var onMapLongPress: ((lat: Double, lng: Double) -> Unit)? = null
    var onPlacemarkTapped: ((placeId: String) -> Unit)? = null
    var onRouteTapped: ((routeId: String) -> Unit)? = null
    var onHighlightedPoiTapped: (() -> Unit)? = null
    var onCameraSettledWithViewport: ((bounds: PoiViewportBounds, zoom: Double) -> Unit)? = null
    var on3dCameraChanged: ((bearing: Double, tilt: Double) -> Unit)? = null
    var on3dCameraMoved: (() -> Unit)? = null
    var on3dTapResolved: ((resolution: Map3dTapResolution, tapLat: Double, tapLng: Double) -> Unit)? = null
    var on3dStyleReloaded: (() -> Unit)? = null

    internal fun set3dCameraAdapterForTesting(adapter: Map3dCameraAdapter?) {
        cameraAdapterOverrideForTesting = adapter
    }

    internal fun set3dStyleAdapterForTesting(adapter: Map3dStyleAdapter?) {
        styleAdapterOverrideForTesting = adapter
    }

    internal fun set3dSelectionQueryAdapterForTesting(adapter: Map3dSelectionQueryAdapter?) {
        selectionQueryAdapterOverrideForTesting = adapter
    }

    internal fun setProjectionOverrideForTesting(projector: ((lat: Double, lng: Double) -> PointF?)?) {
        projectionOverrideForTesting = projector
    }

    internal fun get3dStyleApplyResultForTesting(): Map3dStyleApplyResult? = sceneStyler.lastApplyResult

    internal fun get3dStyleSnapshotForTesting(): Map3dStyleSnapshot? = sceneStyler.activeSnapshot

    internal fun getStyleGenerationForTesting(): Long = styleGeneration

    internal fun getEligible3dRoadLayerIdsForTesting(): List<String> = resolveEligible3dRoadLayerIds(maplibreMap?.style)

    internal fun notifyStyleReloadedForTesting(
        newStyleDef: MapStyleDefinition? = null,
        adapter: Map3dStyleAdapter? = null
    ) {
        if (newStyleDef != null) {
            currentStyleDefinition = newStyleDef
        }
        if (adapter != null) {
            styleAdapterOverrideForTesting = adapter
        }
        onStyleGenerationIncremented()
        if (is3dModeActive) {
            apply3dStylingIfActive(style = maplibreMap?.style, styleDef = currentStyleDefinition)
        }
    }

    private fun onStyleGenerationIncremented() {
        styleGeneration++
        cachedEligibleRoadLayerStyleGen = -1L
        cachedEligibleRoadLayerIds = emptyList()
        clearSelected3dRoadHighlight()
        sceneStyler.onStyleReloaded()
        on3dStyleReloaded?.invoke()
    }

    private fun activeCameraAdapter(): Map3dCameraAdapter? {
        cameraAdapterOverrideForTesting?.let { return it }
        return maplibreMap?.let { MapLibre3dCameraAdapter(it) }
    }

    private fun activeStyleAdapter(style: Style? = null): Map3dStyleAdapter? {
        styleAdapterOverrideForTesting?.let { return it }
        val resolvedStyle = style ?: maplibreMap?.style?.takeIf { it.isFullyLoaded } ?: return null
        return MapLibre3dStyleAdapter(resolvedStyle)
    }

    val visibleTileCoordinator: VisibleTileCoordinator by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        visibleTileCoordinatorFactory?.invoke() ?: VisibleTileCoordinator(appContext)
    }

    companion object {
        const val CATEGORY_HIGHLIGHT_SOURCE_ID = "vian-category-highlight-source"
        const val CATEGORY_HIGHLIGHT_HALO_LAYER_ID = "vian-category-highlight-halo"
        const val CATEGORY_HIGHLIGHT_CORE_LAYER_ID = "vian-category-highlight-core"

        const val HIGHLIGHT_SOURCE_ID = "vian-selected-highlight-source"
        const val HIGHLIGHT_HALO_LAYER_ID = "vian-selected-highlight-halo"
        const val HIGHLIGHT_CORE_LAYER_ID = "vian-selected-highlight-core"

        const val USER_PLACEMARKS_SOURCE_ID = "vian-user-placemarks-source"
        const val USER_PLACEMARKS_LAYER_ID = "vian-user-placemarks-layer"
        const val USER_SELECTED_PLACEMARK_SOURCE_ID = "vian-user-selected-placemark-source"
        const val USER_SELECTED_PLACEMARK_HALO_ID = "vian-user-selected-placemark-halo"

        const val USER_ROUTES_SOURCE_ID = "vian-user-routes-source"
        const val USER_ROUTES_CASING_LAYER_ID = "vian-user-routes-casing"
        const val USER_ROUTES_LINE_LAYER_ID = "vian-user-routes-line"
        const val USER_WAYPOINTS_SOURCE_ID = "vian-user-waypoints-source"
        const val USER_WAYPOINTS_LAYER_ID = "vian-user-waypoints-layer"

        const val DRAFT_ROUTE_SOURCE_ID = "vian-user-route-draft-source"
        const val DRAFT_ROUTE_LINE_LAYER_ID = "vian-user-route-draft-line"
        const val DRAFT_ROUTE_POINTS_SOURCE_ID = "vian-user-route-draft-points-source"
        const val DRAFT_ROUTE_POINTS_LAYER_ID = "vian-user-route-draft-points"

        const val AREA_PIN_SOURCE_ID = "vian-area-pin-source"
        const val AREA_PIN_HALO_LAYER_ID = "vian-area-pin-halo"
        const val AREA_PIN_CORE_LAYER_ID = "vian-area-pin-core"
    }

    fun applyRestoredCamera(lat: Double, lng: Double, zoom: Double, bearing: Double) {
        if (isReleased) return
        targetInitialLat = lat
        targetInitialLng = lng
        targetInitialZoom = zoom
        targetInitialBearing = bearing

        if (is3dModeActive) {
            return
        }

        val map = maplibreMap ?: return
        suppressCameraCallbacks = true
        try {
            map.cameraPosition = CameraPosition.Builder()
                .target(LatLng(lat, lng))
                .zoom(zoom)
                .bearing(if (isNorthLocked) 0.0 else bearing)
                .tilt(0.0)
                .build()
        } catch (_: Throwable) {
        } finally {
            suppressCameraCallbacks = false
        }
    }

    fun release() {
        if (isReleased) return
        isReleased = true
        val map = maplibreMap
        if (map != null) {
            try {
                attachedCameraMoveListener?.let { map.removeOnCameraMoveListener(it) }
                attachedCameraIdleListener?.let { map.removeOnCameraIdleListener(it) }
                attachedMapClickListener?.let { map.removeOnMapClickListener(it) }
                attachedMapLongClickListener?.let { map.removeOnMapLongClickListener(it) }
            } catch (_: Throwable) {
            }
        }
        attachedCameraMoveListener = null
        attachedCameraIdleListener = null
        attachedMapClickListener = null
        attachedMapLongClickListener = null
        map3dSession = Map3dSessionState()
        clearSelected3dRoadHighlight()
        cachedEligibleRoadLayerStyleGen = -1L
        cachedEligibleRoadLayerIds = emptyList()
        sceneStyler.clear()
        clearLocationPuckInternal(releaseComponent = true)
        locationPuckSinkOverrideForTesting = null
        cameraAdapterOverrideForTesting = null
        styleAdapterOverrideForTesting = null
        selectionQueryAdapterOverrideForTesting = null
        projectionOverrideForTesting = null
        visibleTileCoordinator.stop()
        onMapTap = null
        onEmptyMapSingleTap = null
        onMapLongPress = null
        onPlacemarkTapped = null
        onRouteTapped = null
        onHighlightedPoiTapped = null
        onCameraSettledWithViewport = null
        on3dCameraChanged = null
        on3dCameraMoved = null
        on3dTapResolved = null
        on3dStyleReloaded = null
        maplibreMap = null
    }

    fun attachMap(
        map: MapLibreMap,
        styleDef: MapStyleDefinition,
        onStatusChanged: (status: MapEngineStatus, stageDescription: String?, error: String?) -> Unit
    ) {
        if (isReleased) return
        this.maplibreMap = map
        this.currentStyleDefinition = styleDef

        map.uiSettings.isLogoEnabled = true
        map.uiSettings.isAttributionEnabled = true
        map.uiSettings.isCompassEnabled = false // Custom compass bottom navigation control is used
        map.uiSettings.isRotateGesturesEnabled = !isNorthLocked
        map.uiSettings.isTiltGesturesEnabled = false // 2D flat mode

        suppressCameraCallbacks = true
        try {
            map.cameraPosition = CameraPosition.Builder()
                .target(LatLng(targetInitialLat, targetInitialLng))
                .zoom(targetInitialZoom)
                .bearing(if (isNorthLocked) 0.0 else targetInitialBearing)
                .tilt(0.0)
                .build()
        } finally {
            suppressCameraCallbacks = false
        }

        loadStyle(styleDef, onStatusChanged)

        val moveListener = MapLibreMap.OnCameraMoveListener {
            if (isReleased || suppressCameraCallbacks) return@OnCameraMoveListener
            val position = map.cameraPosition
            if (is3dModeActive) {
                val bearing = position.bearing
                val tilt = position.tilt
                map3dSession = map3dSession.copy(
                    current3dBearing = bearing,
                    current3dPitch = tilt
                )
                on3dCameraChanged?.invoke(bearing, tilt)
                on3dCameraMoved?.invoke()
                return@OnCameraMoveListener
            }
            val target = position.target
            if (target != null) {
                onCameraMoved(
                    target.latitude,
                    target.longitude,
                    position.zoom,
                    position.bearing
                )
            }
        }
        attachedCameraMoveListener = moveListener
        map.addOnCameraMoveListener(moveListener)

        val idleListener = MapLibreMap.OnCameraIdleListener {
            if (isReleased) return@OnCameraIdleListener
            currentStyleDefinition?.let { curStyle ->
                visibleTileCoordinator.onCameraSettled(map, curStyle)
            }
            dispatchCurrentViewportIfReady()
            if (is3dModeActive) {
                on3dCameraMoved?.invoke()
            }
        }
        attachedCameraIdleListener = idleListener
        map.addOnCameraIdleListener(idleListener)

        val clickListener = MapLibreMap.OnMapClickListener { latLng ->
            if (isReleased) return@OnMapClickListener false
            if (is3dModeActive) {
                return@OnMapClickListener handleNative3dMapClick(map, latLng)
            }
            var hitPlaceId: String? = null
            var hitRouteId: String? = null
            var hitPoi = false
            try {
                val screenPoint = map.projection.toScreenLocation(latLng)
                val hitBox = RectF(
                    screenPoint.x - 24f,
                    screenPoint.y - 24f,
                    screenPoint.x + 24f,
                    screenPoint.y + 24f
                )
                hitPlaceId = map.queryRenderedFeatures(hitBox, USER_PLACEMARKS_LAYER_ID)
                    .firstOrNull { it.hasProperty("placeId") }
                    ?.getStringProperty("placeId")
                    ?.takeIf { it.isNotBlank() }

                if (hitPlaceId == null) {
                    hitRouteId = map.queryRenderedFeatures(hitBox, USER_ROUTES_LINE_LAYER_ID)
                        .firstOrNull { it.hasProperty("routeId") }
                        ?.getStringProperty("routeId")
                        ?.takeIf { it.isNotBlank() }
                }

                if (hitPlaceId == null && hitRouteId == null && currentHighlightedPoi != null && isHighlightVisible) {
                    hitPoi = map.queryRenderedFeatures(hitBox, HIGHLIGHT_CORE_LAYER_ID).isNotEmpty()
                }
            } catch (_: Throwable) {
            }
            dispatchMapTap(
                lat = latLng.latitude,
                lng = latLng.longitude,
                hitPlacemarkId = hitPlaceId,
                hitRouteId = hitRouteId,
                hitHighlightedPoi = hitPoi
            )
        }
        attachedMapClickListener = clickListener
        map.addOnMapClickListener(clickListener)

        val longClickListener = MapLibreMap.OnMapLongClickListener { latLng ->
            if (isReleased || is3dModeActive) return@OnMapLongClickListener false
            dispatchMapLongPress(latLng.latitude, latLng.longitude)
            true
        }
        attachedMapLongClickListener = longClickListener
        map.addOnMapLongClickListener(longClickListener)
    }

    fun dispatchMapTap(
        lat: Double,
        lng: Double,
        hitPlacemarkId: String? = null,
        hitRouteId: String? = null,
        hitHighlightedPoi: Boolean = false,
        nowMs: Long = android.os.SystemClock.elapsedRealtime()
    ): Boolean {
        if (is3dModeActive) {
            return false
        }
        if ((nowMs - lastLongPressElapsedMs) in 0L..350L) {
            return true
        }
        if (onMapTap?.invoke(lat, lng) == true) {
            return true
        }
        if (!hitPlacemarkId.isNullOrBlank()) {
            onPlacemarkTapped?.invoke(hitPlacemarkId)
            return true
        }
        if (!hitRouteId.isNullOrBlank()) {
            onRouteTapped?.invoke(hitRouteId)
            return true
        }
        if (hitHighlightedPoi) {
            onHighlightedPoiTapped?.invoke()
            return true
        }
        onEmptyMapSingleTap?.invoke(lat, lng)
        return true
    }

    fun dispatchMapLongPress(
        lat: Double,
        lng: Double,
        nowMs: Long = android.os.SystemClock.elapsedRealtime()
    ) {
        if (is3dModeActive) return
        lastLongPressElapsedMs = nowMs
        onMapLongPress?.invoke(lat, lng)
    }

    /**
     * Dynamically resolves eligible road LineLayer IDs from the active style descriptors
     * via Stage 2's [Map3dLayerClassifier.isTransportationLineLayer]. Cached per style generation.
     */
    private fun resolveEligible3dRoadLayerIds(style: Style?): List<String> {
        if (cachedEligibleRoadLayerStyleGen == styleGeneration && cachedEligibleRoadLayerIds.isNotEmpty()) {
            return cachedEligibleRoadLayerIds
        }
        val descriptors = selectionQueryAdapterOverrideForTesting?.getLayerDescriptors()
            ?: activeStyleAdapter(style)?.getLayers()
            ?: return emptyList()
        val eligible = Map3dRoadEligibility.eligibleRoadLayerIds(descriptors)
        cachedEligibleRoadLayerStyleGen = styleGeneration
        cachedEligibleRoadLayerIds = eligible
        return eligible
    }

    private fun handleNative3dMapClick(map: MapLibreMap, latLng: LatLng): Boolean {
        val screenPoint = try {
            map.projection.toScreenLocation(latLng)
        } catch (_: Throwable) {
            return false
        }
        val testAdapter = selectionQueryAdapterOverrideForTesting
        if (testAdapter != null) {
            val eligible = resolveEligible3dRoadLayerIds(map.style)
            val hits = testAdapter.queryAtTap(
                screenX = screenPoint.x,
                screenY = screenPoint.y,
                tapLat = latLng.latitude,
                tapLng = latLng.longitude,
                eligibleRoadLayerIds = eligible,
                styleGeneration = styleGeneration
            )
            return dispatch3dMapTap(
                lat = latLng.latitude,
                lng = latLng.longitude,
                hitPlaceId = hits.hitPlaceId,
                hitRouteId = hits.hitRouteId,
                hitWaypointId = hits.hitWaypointId,
                hitCategoryPoiOsmId = hits.hitCategoryPoiOsmId,
                hitSelectedPoiOsmId = hits.hitSelectedPoiOsmId,
                hitRoad = hits.hitRoad
            )
        }

        val hitBox = RectF(
            screenPoint.x - 24f,
            screenPoint.y - 24f,
            screenPoint.x + 24f,
            screenPoint.y + 24f
        )
        var hitPlaceId: String? = null
        var hitRouteId: String? = null
        var hitWaypointId: String? = null
        var hitSelectedPoiOsmId: Long? = null
        var hitCategoryPoiOsmId: Long? = null
        var hitRoad: Map3dSelectedRoad? = null

        try {
            // 1. Saved placemark
            hitPlaceId = map.queryRenderedFeatures(hitBox, USER_PLACEMARKS_LAYER_ID)
                .firstOrNull { it.hasProperty("placeId") }
                ?.getStringProperty("placeId")
                ?.takeIf { it.isNotBlank() }

            // 2. Saved route / waypoint
            if (hitPlaceId == null) {
                val wpFeature = map.queryRenderedFeatures(hitBox, USER_WAYPOINTS_LAYER_ID)
                    .firstOrNull { it.hasProperty("routeId") }
                if (wpFeature != null) {
                    hitRouteId = wpFeature.getStringProperty("routeId")?.takeIf { it.isNotBlank() }
                    hitWaypointId = if (wpFeature.hasProperty("waypointId")) {
                        wpFeature.getStringProperty("waypointId")?.takeIf { it.isNotBlank() }
                    } else null
                } else {
                    hitRouteId = map.queryRenderedFeatures(hitBox, USER_ROUTES_LINE_LAYER_ID)
                        .firstOrNull { it.hasProperty("routeId") }
                        ?.getStringProperty("routeId")
                        ?.takeIf { it.isNotBlank() }
                }
            }

            // 3. POI (selected highlight or category highlight marker)
            if (hitPlaceId == null && hitRouteId == null) {
                val activeSelPoi = currentHighlightedPoi
                if (activeSelPoi != null && isHighlightVisible) {
                    val selFeature = map.queryRenderedFeatures(hitBox, HIGHLIGHT_CORE_LAYER_ID).firstOrNull()
                    if (selFeature != null) {
                        hitSelectedPoiOsmId = readFeatureOsmId(selFeature) ?: activeSelPoi.osmId
                    }
                }
                if (hitSelectedPoiOsmId == null && isCategoryHighlightVisible && currentCategoryHighlightedPois.isNotEmpty()) {
                    val catFeature = map.queryRenderedFeatures(hitBox, CATEGORY_HIGHLIGHT_CORE_LAYER_ID).firstOrNull()
                    if (catFeature != null) {
                        hitCategoryPoiOsmId = readFeatureOsmId(catFeature)
                    }
                }
            }

            // 4. Selectable grey road (small tap hit box only; never viewport scan)
            if (hitPlaceId == null && hitRouteId == null && hitSelectedPoiOsmId == null && hitCategoryPoiOsmId == null) {
                val style = map.style
                val eligibleRoadLayers = resolveEligible3dRoadLayerIds(style)
                if (style != null && eligibleRoadLayers.isNotEmpty()) {
                    for (layerId in eligibleRoadLayers) {
                        val feature = map.queryRenderedFeatures(hitBox, layerId).firstOrNull() ?: continue
                        val propsMap = extractFeatureProperties(feature)
                        val sourceLayer = activeStyleAdapter(style)
                            ?.getLayers()
                            ?.firstOrNull { it.id == layerId }
                            ?.sourceLayer
                        val geomJson = try {
                            feature.geometry()?.toJson()
                        } catch (_: Throwable) {
                            null
                        }
                        hitRoad = Map3dSelectedRoad.extractFromProperties(
                            layerId = layerId,
                            sourceLayer = sourceLayer,
                            properties = propsMap,
                            anchorLat = latLng.latitude,
                            anchorLng = latLng.longitude,
                            geometryGeoJson = geomJson,
                            styleGeneration = styleGeneration
                        )
                        break
                    }
                }
            }
        } catch (_: Throwable) {
        }

        return dispatch3dMapTap(
            lat = latLng.latitude,
            lng = latLng.longitude,
            hitPlaceId = hitPlaceId,
            hitRouteId = hitRouteId,
            hitWaypointId = hitWaypointId,
            hitCategoryPoiOsmId = hitCategoryPoiOsmId,
            hitSelectedPoiOsmId = hitSelectedPoiOsmId,
            hitRoad = hitRoad
        )
    }

    /**
     * Dedicated Stage 3 3D tap dispatcher enforcing exact selection priority:
     * 1. Saved placemark -> 2. Saved route/waypoint -> 3. POI -> 4. Road -> 5. Empty.
     * Leaves 2D [dispatchMapTap] and [dispatchMapLongPress] untouched.
     */
    fun dispatch3dMapTap(
        lat: Double,
        lng: Double,
        hitPlaceId: String? = null,
        hitRouteId: String? = null,
        hitWaypointId: String? = null,
        hitCategoryPoiOsmId: Long? = null,
        hitSelectedPoiOsmId: Long? = null,
        hitRoad: Map3dSelectedRoad? = null
    ): Boolean {
        if (isReleased || !is3dModeActive) return false
        val resolution = Map3dTapPriority.resolve3dTap(
            hitPlaceId = hitPlaceId,
            hitRouteId = hitRouteId,
            hitWaypointId = hitWaypointId,
            hitCategoryPoiOsmId = hitCategoryPoiOsmId,
            hitSelectedPoiOsmId = hitSelectedPoiOsmId,
            hitRoad = hitRoad
        )
        when (resolution) {
            is Map3dTapResolution.Road -> setSelected3dRoadHighlight(resolution.road)
            else -> clearSelected3dRoadHighlight()
        }
        on3dTapResolved?.invoke(resolution, lat, lng)
        return true
    }

    fun dispatch3dTapFromQueryAdapter(
        screenX: Float,
        screenY: Float,
        lat: Double,
        lng: Double
    ): Boolean {
        if (isReleased || !is3dModeActive) return false
        val adapter = selectionQueryAdapterOverrideForTesting ?: return false
        val eligible = resolveEligible3dRoadLayerIds(maplibreMap?.style)
        val hits = adapter.queryAtTap(
            screenX = screenX,
            screenY = screenY,
            tapLat = lat,
            tapLng = lng,
            eligibleRoadLayerIds = eligible,
            styleGeneration = styleGeneration
        )
        return dispatch3dMapTap(
            lat = lat,
            lng = lng,
            hitPlaceId = hits.hitPlaceId,
            hitRouteId = hits.hitRouteId,
            hitWaypointId = hits.hitWaypointId,
            hitCategoryPoiOsmId = hits.hitCategoryPoiOsmId,
            hitSelectedPoiOsmId = hits.hitSelectedPoiOsmId,
            hitRoad = hits.hitRoad
        )
    }

    fun setSelected3dRoadHighlight(road: Map3dSelectedRoad?) {
        if (road == null || !is3dModeActive || road.styleGeneration != styleGeneration) {
            clearSelected3dRoadHighlight()
            return
        }
        val geomJson = road.geometryGeoJson?.takeIf { it.isNotBlank() }
        currentSelected3dRoadGeoJson = geomJson
        currentSelected3dRoadStyleGen = if (geomJson != null) styleGeneration else -1L
        val testAdapter = selectionQueryAdapterOverrideForTesting
        if (testAdapter != null) {
            testAdapter.setSelectedRoadHighlight(geomJson)
        }
        maplibreMap?.style?.let { style ->
            if (style.isFullyLoaded) {
                applySelected3dRoadToStyle(style)
            }
        }
    }

    fun clearSelected3dRoadHighlight() {
        currentSelected3dRoadGeoJson = null
        currentSelected3dRoadStyleGen = -1L
        selectionQueryAdapterOverrideForTesting?.clearSelectedRoadHighlight()
        maplibreMap?.style?.let { style ->
            if (style.isFullyLoaded) {
                removeSelected3dRoadFromStyle(style)
            }
        }
    }

    private fun readFeatureOsmId(feature: Feature): Long? {
        return try {
            if (feature.hasProperty("osmId")) {
                feature.getNumberProperty("osmId")?.toLong()
            } else null
        } catch (_: Throwable) {
            null
        }
    }

    private fun extractFeatureProperties(feature: Feature): Map<String, Any?> {
        val obj = try {
            feature.properties()
        } catch (_: Throwable) {
            null
        } ?: return emptyMap()
        val result = LinkedHashMap<String, Any?>()
        for ((key, element) in obj.entrySet()) {
            if (element == null || element.isJsonNull) continue
            if (element.isJsonPrimitive) {
                val prim = element.asJsonPrimitive
                result[key] = when {
                    prim.isBoolean -> prim.asBoolean
                    prim.isNumber -> prim.asNumber
                    prim.isString -> prim.asString
                    else -> null
                }
            }
        }
        return result
    }

    fun projectToScreen(lat: Double, lng: Double): android.graphics.PointF? {
        projectionOverrideForTesting?.let { return it(lat, lng) }
        val map = maplibreMap ?: return null
        return try {
            map.projection.toScreenLocation(LatLng(lat, lng))
        } catch (_: Throwable) {
            null
        }
    }

    fun loadStyle(
        styleDef: MapStyleDefinition,
        onStatusChanged: ((status: MapEngineStatus, stageDescription: String?, error: String?) -> Unit)? = null
    ) {
        val map = maplibreMap ?: run {
            onStatusChanged?.invoke(
                MapEngineStatus.WAITING_FOR_MAP_VIEW,
                "Map instance not attached yet",
                null
            )
            return
        }

        val activeStyle = map.style
        if (activeStyle != null && activeStyle.isFullyLoaded && currentStyleDefinition?.id == styleDef.id) {
            // Style is already fully loaded and active. Avoid redundant reloads and shader recompilation.
            currentComposition?.let { comp ->
                applyCompositionOverlays(activeStyle, comp)
            }
            applyAllVianOverlaysToStyle(activeStyle)
            apply3dStylingIfActive(activeStyle, styleDef)
            syncLocationPuckAfterStyleLoaded(activeStyle)
            onStatusChanged?.invoke(
                MapEngineStatus.STYLE_READY,
                "Style loaded: ${styleDef.displayName} (${activeStyle.layers.size} layers)",
                null
            )
            visibleTileCoordinator.onCameraSettled(map, styleDef)
            dispatchCurrentViewportIfReady()
            return
        }

        performStyleLoad(map, styleDef, onStatusChanged)
    }

    private fun performStyleLoad(
        map: MapLibreMap,
        styleDef: MapStyleDefinition,
        onStatusChanged: ((status: MapEngineStatus, stageDescription: String?, error: String?) -> Unit)?
    ) {
        this.currentStyleDefinition = styleDef

        DiagnosticRepository.log(
            severity = LogSeverity.INFO,
            source = "MapEngineController",
            description = "Selected map style ID: ${styleDef.id}, URL: ${styleDef.styleUri} (Provider: ${styleDef.providerName})",
            stage = "STYLE_SELECTION"
        )

        onStatusChanged?.invoke(
            MapEngineStatus.LOADING_STYLE,
            "Loading style: ${styleDef.displayName}",
            null
        )
        DiagnosticRepository.log(
            severity = LogSeverity.INFO,
            source = "MapEngineController",
            description = "Style loading started: ${styleDef.styleUri}",
            stage = "STYLE_LOADING_STARTED"
        )

        map.setStyle(Style.Builder().fromUri(styleDef.styleUri)) { style ->
            if (isReleased) return@setStyle
            // 1. New style instance loaded — discard any stale 3D snapshot & road selection from previous style.
            onStyleGenerationIncremented()

            // 2. If composite hybrid style, inject satellite raster layer beneath vector overlays
            if (styleDef.isCompositeHybrid && !styleDef.rasterSourceUri.isNullOrEmpty()) {
                applyHybridRasterComposition(style, styleDef)
            }

            val layerCount = style.layers.size
            val sourceCount = style.sources.size
            DiagnosticRepository.log(
                severity = LogSeverity.INFO,
                source = "MapEngineController",
                description = "Style loaded successfully (${styleDef.displayName}): $layerCount layers, $sourceCount sources",
                stage = "STYLE_LOADED"
            )
            // 3. Apply overlay visibility if an active composition is set
            currentComposition?.let { comp ->
                applyCompositionOverlays(style, comp)
            }
            // 4. Restore all user-owned overlays (routes, placemarks, draft, selected POI) cleanly
            applyAllVianOverlaysToStyle(style)

            // 5. Reapply 3D building extrusion & grey road styling if 3D mode is active
            apply3dStylingIfActive(style, styleDef)

            // 6. Restore live location puck safely on the newly loaded style (CameraMode.NONE)
            syncLocationPuckAfterStyleLoaded(style)

            // 7. Notify readiness and continue existing visible tile acquisition normally
            onStatusChanged?.invoke(
                MapEngineStatus.STYLE_READY,
                "Style loaded: ${styleDef.displayName} ($layerCount layers)",
                null
            )

            // Trigger initial visible tile acquisition
            visibleTileCoordinator.onCameraSettled(map, styleDef)
            dispatchCurrentViewportIfReady()
        }
    }

    /**
     * Applies a saved map composition. If the base style matches the currently loaded style,
     * overlay layer visibilities and opacity are toggled instantly on the active style
     * without triggering an expensive style reload.
     */
    fun applyComposition(
        composition: MapComposition,
        onStatusChanged: ((status: MapEngineStatus, stageDescription: String?, error: String?) -> Unit)? = null
    ) {
        this.currentComposition = composition
        val map = maplibreMap ?: run {
            onStatusChanged?.invoke(
                MapEngineStatus.WAITING_FOR_MAP_VIEW,
                "Map instance not attached yet",
                null
            )
            return
        }

        val activeStyle = map.style
        if (activeStyle != null && currentStyleDefinition?.id == composition.baseStyleId) {
            applyCompositionOverlays(activeStyle, composition)
            applyAllVianOverlaysToStyle(activeStyle)
            apply3dStylingIfActive(activeStyle, currentStyleDefinition)
            DiagnosticRepository.log(
                severity = LogSeverity.INFO,
                source = "MapEngineController",
                description = "Applied map composition overlay parameters (starter=${composition.isStarter}, base=${composition.baseStyle.id})",
                stage = "COMPOSITION_APPLIED"
            )
            onStatusChanged?.invoke(
                MapEngineStatus.STYLE_READY,
                "Applied composition: ${composition.name}",
                null
            )
        } else {
            loadStyle(composition.baseStyle, onStatusChanged)
        }
    }

    private fun applyCompositionOverlays(style: Style, composition: MapComposition) {
        try {
            // Satellite raster opacity
            style.getLayer("satellite-raster-layer")?.setProperties(
                PropertyFactory.rasterOpacity(composition.satelliteOpacity)
            )

            for (layer in style.layers) {
                val id = layer.id.lowercase()
                if (id.startsWith("vian-")) continue
                when {
                    id.contains("poi") -> {
                        layer.setProperties(
                            PropertyFactory.visibility(if (composition.showPois) Property.VISIBLE else Property.NONE)
                        )
                    }
                    id.contains("label") || id.contains("place_") || id.contains("shield") -> {
                        layer.setProperties(
                            PropertyFactory.visibility(if (composition.showLabels) Property.VISIBLE else Property.NONE)
                        )
                    }
                    id.contains("boundary") || id.contains("admin") -> {
                        layer.setProperties(
                            PropertyFactory.visibility(if (composition.showBoundaries) Property.VISIBLE else Property.NONE)
                        )
                    }
                    id.contains("building") -> {
                        val vis = if (composition.showBuildings) Property.VISIBLE else Property.NONE
                        layer.setProperties(PropertyFactory.visibility(vis))
                        if (is3dModeActive) {
                            sceneStyler.updateBaseVisibilityForComposition(layer.id, vis)
                        }
                    }
                    id.contains("road") || id.contains("tunnel") || id.contains("bridge") ||
                    id.contains("transportation") || id.contains("highway") || id.contains("motorway") ||
                    id.contains("path") || id.contains("ferry") || id.contains("railway") -> {
                        val vis = if (composition.showRoads) Property.VISIBLE else Property.NONE
                        layer.setProperties(PropertyFactory.visibility(vis))
                        if (is3dModeActive) {
                            sceneStyler.updateBaseVisibilityForComposition(layer.id, vis)
                        }
                    }
                }
            }
        } catch (e: Throwable) {
            DiagnosticRepository.log(
                severity = LogSeverity.WARNING,
                source = "MapEngineController",
                description = "Failed to apply layer overlay visibility: ${e.message}"
            )
        }
    }

    private fun applyHybridRasterComposition(style: Style, styleDef: MapStyleDefinition) {
        try {
            val sourceId = "satellite-raster-source"
            val layerId = "satellite-raster-layer"

            if (style.getSource(sourceId) == null && styleDef.rasterSourceUri != null) {
                val tileSet = TileSet("2.2.0", styleDef.rasterSourceUri).apply {
                    minZoom = styleDef.rasterMinZoom
                    maxZoom = styleDef.rasterMaxZoom
                    attribution = styleDef.attribution
                }
                val rasterSource = RasterSource(sourceId, tileSet, 256)
                style.addSource(rasterSource)
            }

            if (style.getLayer(layerId) == null && style.getSource(sourceId) != null) {
                val rasterLayer = RasterLayer(layerId, sourceId).apply {
                    minZoom = styleDef.rasterMinZoom
                    maxZoom = styleDef.rasterMaxZoom
                }

                // Place above background / natural_earth, beneath roads and labels
                val naturalEarth = style.getLayer("natural_earth")
                val background = style.getLayer("background")
                if (naturalEarth != null) {
                    style.addLayerAbove(rasterLayer, "natural_earth")
                } else if (background != null) {
                    style.addLayerAbove(rasterLayer, "background")
                } else {
                    style.addLayerAt(rasterLayer, 0)
                }
            }

            // Hide opaque landcover/landuse solid polygon fill layers so real terrain shows through
            val fillLayersToHide = listOf(
                "park",
                "landuse_residential",
                "landcover_wood",
                "landcover_grass",
                "landcover_ice",
                "landcover_wetland",
                "landuse_pitch",
                "landuse_track",
                "landuse_cemetery",
                "landuse_hospital",
                "landuse_school",
                "landcover_sand",
                "aeroway_fill"
            )
            for (lId in fillLayersToHide) {
                style.getLayer(lId)?.setProperties(
                    PropertyFactory.visibility(Property.NONE)
                )
            }

            // Adjust water fill opacity to 0.35 so ocean/lake tint is preserved over satellite texture
            style.getLayer("water")?.setProperties(
                PropertyFactory.fillOpacity(0.35f)
            )

            // Adjust building fill opacity to 0.25 so satellite building roofs remain visible
            style.getLayer("building")?.setProperties(
                PropertyFactory.fillOpacity(0.25f)
            )

            DiagnosticRepository.log(
                severity = LogSeverity.INFO,
                source = "MapEngineController",
                description = "Hybrid composition successfully applied: Satellite imagery rendered beneath OSM vector roads and labels",
                stage = "HYBRID_COMPOSED"
            )
        } catch (e: Throwable) {
            DiagnosticRepository.log(
                severity = LogSeverity.WARNING,
                source = "MapEngineController",
                description = "Non-fatal hybrid composition note: ${e.message}. Preserving clean vector layers."
            )
        }
    }

    fun retryOrRefresh(
        styleDef: MapStyleDefinition,
        onStatusChanged: (status: MapEngineStatus, stageDescription: String?, error: String?) -> Unit
    ) {
        val map = maplibreMap
        if (map == null) {
            onStatusChanged(
                MapEngineStatus.WAITING_FOR_MAP_VIEW,
                "Cannot refresh: MapView is not ready",
                "MapView null reference"
            )
            return
        }

        DiagnosticRepository.log(
            severity = LogSeverity.INFO,
            source = "MapEngineController",
            description = "Initiating map retry/refresh for style ${styleDef.displayName}",
            stage = "RETRY"
        )
        loadStyle(styleDef, onStatusChanged)
    }

    fun zoomIn() {
        maplibreMap?.let { map ->
            map.animateCamera(CameraUpdateFactory.zoomIn())
        }
    }

    fun zoomOut() {
        maplibreMap?.let { map ->
            map.animateCamera(CameraUpdateFactory.zoomOut())
        }
    }

    fun setNorthLock(locked: Boolean) {
        this.isNorthLocked = locked
        if (is3dModeActive) {
            map3dSession = map3dSession.copy(saved2dIsNorthLocked = locked)
            return
        }
        maplibreMap?.let { map ->
            map.uiSettings.isRotateGesturesEnabled = !locked
            if (locked) {
                resetNorth()
            }
        }
    }

    fun resetNorth() {
        if (is3dModeActive) {
            reset3dNorth()
            return
        }
        maplibreMap?.let { map ->
            val current = map.cameraPosition
            val update = CameraPosition.Builder(current)
                .bearing(0.0)
                .tilt(0.0)
                .build()
            map.animateCamera(CameraUpdateFactory.newCameraPosition(update))
        }
    }

    /**
     * Enters geographic 3D perspective mode using the retained MapView / MapLibreMap instance.
     * Does NOT release, destroy, recreate, or reload the map style.
     * Captures the exact 2D camera state and constraints before applying 3D gestures & min zoom.
     */
    fun enter3dMode(fallback2dCamera: GeographicCameraSnapshot? = null): Map3dSessionState {
        if (isReleased || is3dModeActive) {
            return map3dSession
        }
        val adapter = activeCameraAdapter()
        val captured2d = (
            adapter?.getCameraSnapshot()
                ?: fallback2dCamera
                ?: GeographicCameraSnapshot(
                    latitude = targetInitialLat,
                    longitude = targetInitialLng,
                    zoom = targetInitialZoom,
                    bearing = targetInitialBearing,
                    tilt = 0.0
                )
            ).normalized()
        val savedMinZoom = try {
            adapter?.getMinZoomLevel() ?: 0.0
        } catch (_: Throwable) {
            0.0
        }
        val savedMaxPitch = try {
            adapter?.getMaxPitch() ?: Map3dCameraDefaults.MAX_3D_PITCH_DEGREES
        } catch (_: Throwable) {
            Map3dCameraDefaults.MAX_3D_PITCH_DEGREES
        }
        val savedNorthLocked = this.isNorthLocked
        val initial3d = Map3dCameraMath.computeInitial3dCamera(
            from2d = captured2d,
            minZoom = Map3dCameraDefaults.MIN_3D_ZOOM,
            initialPitch = Map3dCameraDefaults.INITIAL_3D_PITCH_DEGREES,
            maxPitch = Map3dCameraDefaults.MAX_3D_PITCH_DEGREES
        )

        map3dSession = Map3dSessionState(
            isActive = true,
            saved2dCamera = captured2d,
            initial3dCamera = initial3d,
            saved2dMinZoom = savedMinZoom,
            saved2dMaxPitch = savedMaxPitch,
            saved2dIsNorthLocked = savedNorthLocked,
            current3dBearing = initial3d.bearing,
            current3dPitch = initial3d.tilt
        )

        suppressCameraCallbacks = true
        try {
            adapter?.setMinZoomPreference(Map3dCameraDefaults.MIN_3D_ZOOM)
            adapter?.setMaxPitchPreference(Map3dCameraDefaults.MAX_3D_PITCH_DEGREES)
            adapter?.setTiltGesturesEnabled(true)
            adapter?.setRotateGesturesEnabled(true)
            adapter?.moveCamera(initial3d)
        } catch (t: Throwable) {
            DiagnosticRepository.log(
                severity = LogSeverity.WARNING,
                source = "MapEngineController",
                description = "Non-fatal 3D camera setup warning: ${t.message}",
                stage = "MAP_3D_ENTER_WARN",
                throwable = t
            )
        } finally {
            suppressCameraCallbacks = false
        }

        apply3dStylingIfActive(style = maplibreMap?.style, styleDef = currentStyleDefinition)

        on3dCameraChanged?.invoke(initial3d.bearing, initial3d.tilt)
        DiagnosticRepository.log(
            severity = LogSeverity.INFO,
            source = "MapEngineController",
            description = "Entered 3D map mode (pitch=${initial3d.tilt.toInt()}deg, minZoom=${Map3dCameraDefaults.MIN_3D_ZOOM})",
            stage = "MAP_3D_ENTER"
        )
        return map3dSession
    }

    private fun apply3dStylingIfActive(style: Style?, styleDef: MapStyleDefinition?) {
        if (isReleased || !is3dModeActive) return
        val adapter = activeStyleAdapter(style) ?: return
        val comp = currentComposition
        val result = sceneStyler.apply(
            adapter = adapter,
            styleGeneration = styleGeneration,
            isHybrid = styleDef?.isCompositeHybrid == true,
            showBuildings = comp?.showBuildings ?: true,
            showRoads = comp?.showRoads ?: true
        )
        DiagnosticRepository.log(
            severity = LogSeverity.INFO,
            source = "MapEngineController",
            description = "Applied 3D scene styling (buildings=${result.buildingsMode.name}, extrusions=${result.buildingExtrusionLayerIds.size}, flatBuildings=${result.flatBuildingLayerIds.size}, roads=${result.styledRoadLayerCount})",
            stage = "MAP_3D_STYLE_APPLIED"
        )
    }

    /**
     * Resets camera bearing to north (0°) inside 3D mode while preserving current tilt/pitch, zoom, and target.
     */
    fun reset3dNorth(): GeographicCameraSnapshot? {
        if (isReleased || !is3dModeActive) return null
        val adapter = activeCameraAdapter()
        val current = adapter?.getCameraSnapshot()
            ?: map3dSession.initial3dCamera?.copy(
                bearing = map3dSession.current3dBearing,
                tilt = map3dSession.current3dPitch
            )
            ?: return null
        val target = Map3dCameraMath.compute3dNorthReset(
            current = current,
            minZoom = Map3dCameraDefaults.MIN_3D_ZOOM,
            maxPitch = Map3dCameraDefaults.MAX_3D_PITCH_DEGREES
        )
        try {
            adapter?.animateCamera(target)
        } catch (_: Throwable) {
        }
        map3dSession = map3dSession.copy(
            current3dBearing = target.bearing,
            current3dPitch = target.tilt
        )
        on3dCameraChanged?.invoke(target.bearing, target.tilt)
        DiagnosticRepository.log(
            severity = LogSeverity.INFO,
            source = "MapEngineController",
            description = "Reset 3D map bearing to north (tilt preserved at ${target.tilt.toInt()}deg)",
            stage = "MAP_3D_RESET_NORTH"
        )
        return target
    }

    /**
     * Restores the camera state captured at the moment 3D mode was entered.
     */
    fun reset3dCamera(): GeographicCameraSnapshot? {
        if (isReleased || !is3dModeActive) return null
        val initial = map3dSession.initial3dCamera ?: return null
        try {
            activeCameraAdapter()?.animateCamera(initial)
        } catch (_: Throwable) {
        }
        map3dSession = map3dSession.copy(
            current3dBearing = initial.bearing,
            current3dPitch = initial.tilt
        )
        on3dCameraChanged?.invoke(initial.bearing, initial.tilt)
        DiagnosticRepository.log(
            severity = LogSeverity.INFO,
            source = "MapEngineController",
            description = "Reset 3D map camera to entry snapshot",
            stage = "MAP_3D_RESET_CAMERA"
        )
        return initial
    }

    /**
     * Exits geographic 3D mode and restores exact 2D camera state, gestures, and zoom/pitch constraints
     * on the retained MapView instance without reloading the style or releasing the controller.
     */
    fun exit3dMode(): GeographicCameraSnapshot? {
        if (!is3dModeActive) return null
        val session = map3dSession
        val restore = session.saved2dCamera
        val adapter = activeCameraAdapter()

        suppressCameraCallbacks = true
        try {
            adapter?.setTiltGesturesEnabled(false)
            adapter?.setRotateGesturesEnabled(!session.saved2dIsNorthLocked)
            adapter?.setMinZoomPreference(session.saved2dMinZoom)
            adapter?.setMaxPitchPreference(session.saved2dMaxPitch)
            if (restore != null) {
                adapter?.moveCamera(restore)
                targetInitialLat = restore.latitude
                targetInitialLng = restore.longitude
                targetInitialZoom = restore.zoom
                targetInitialBearing = restore.bearing
            }
            map3dSession = Map3dSessionState()
        } catch (t: Throwable) {
            map3dSession = Map3dSessionState()
            DiagnosticRepository.log(
                severity = LogSeverity.WARNING,
                source = "MapEngineController",
                description = "Non-fatal 3D camera restore warning: ${t.message}",
                stage = "MAP_3D_EXIT_WARN",
                throwable = t
            )
        } finally {
            suppressCameraCallbacks = false
        }

        clearSelected3dRoadHighlight()

        val restoredStyle = sceneStyler.restore(
            adapter = activeStyleAdapter(maplibreMap?.style),
            styleGeneration = styleGeneration
        )
        if (restoredStyle) {
            DiagnosticRepository.log(
                severity = LogSeverity.INFO,
                source = "MapEngineController",
                description = "Restored original 2D building and road style properties",
                stage = "MAP_3D_STYLE_RESTORED"
            )
        }

        DiagnosticRepository.log(
            severity = LogSeverity.INFO,
            source = "MapEngineController",
            description = "Exited 3D map mode and restored 2D state",
            stage = "MAP_3D_EXIT"
        )
        return restore
    }

    fun setStyle(styleUri: String, onLoaded: () -> Unit = {}) {
        val map = maplibreMap ?: return
        map.setStyle(Style.Builder().fromUri(styleUri)) { style ->
            if (isReleased) return@setStyle
            onStyleGenerationIncremented()
            currentComposition?.let { comp ->
                applyCompositionOverlays(style, comp)
            }
            applyAllVianOverlaysToStyle(style)
            apply3dStylingIfActive(style, currentStyleDefinition)
            onLoaded()
        }
    }

    fun refreshVisibleMap() {
        val map = maplibreMap ?: return
        val styleDef = currentStyleDefinition
        if (styleDef != null) {
            performStyleLoad(map, styleDef, null)
            return
        }
        val currentStyleUri = map.style?.uri
        if (!currentStyleUri.isNullOrEmpty()) {
            map.setStyle(Style.Builder().fromUri(currentStyleUri)) { style ->
                if (isReleased) return@setStyle
                onStyleGenerationIncremented()
                currentComposition?.let { comp ->
                    applyCompositionOverlays(style, comp)
                }
                applyAllVianOverlaysToStyle(style)
                apply3dStylingIfActive(style, null)
                syncLocationPuckAfterStyleLoaded(style)
            }
        }
    }

    fun centerOnLocation(lat: Double, lng: Double, zoom: Double? = null) {
        lastCameraFocusTarget = Pair(lat, lng)
        maplibreMap?.let { map ->
            val current = map.cameraPosition
            val builder = if (is3dModeActive) {
                CameraPosition.Builder(current)
                    .target(LatLng(lat, lng))
                    .zoom(zoom ?: current.zoom)
            } else {
                CameraPosition.Builder()
                    .target(LatLng(lat, lng))
                    .zoom(zoom ?: current.zoom)
            }
            map.animateCamera(CameraUpdateFactory.newCameraPosition(builder.build()))
        }
    }

    fun highlightPoi(poi: OsmPoiRecord, moveCamera: Boolean = true, targetZoom: Double = 16.0) {
        currentHighlightedPoi = poi
        isHighlightVisible = true
        if (moveCamera) {
            lastCameraFocusTarget = Pair(poi.latitude, poi.longitude)
            maplibreMap?.let { map ->
                val current = map.cameraPosition
                val zoomToUse = maxOf(current.zoom, targetZoom)
                val builder = if (is3dModeActive) {
                    CameraPosition.Builder(current)
                        .target(LatLng(poi.latitude, poi.longitude))
                        .zoom(zoomToUse)
                } else {
                    CameraPosition.Builder()
                        .target(LatLng(poi.latitude, poi.longitude))
                        .zoom(zoomToUse)
                }
                map.animateCamera(CameraUpdateFactory.newCameraPosition(builder.build()))
            }
        }
        maplibreMap?.style?.let { style ->
            if (style.isFullyLoaded) {
                applyPoiHighlightToStyle(style)
            }
        }
        DiagnosticRepository.log(
            severity = LogSeverity.INFO,
            source = "MapEngineController",
            description = "Highlighted selected POI (category=${poi.category})",
            stage = "POI_HIGHLIGHTED"
        )
    }

    fun setHighlightVisible(visible: Boolean) {
        isHighlightVisible = visible
        maplibreMap?.style?.let { style ->
            if (style.isFullyLoaded) {
                applyPoiHighlightToStyle(style)
            }
        }
    }

    fun syncHighlightedPoiState(poi: OsmPoiRecord?, visible: Boolean) {
        currentHighlightedPoi = poi
        isHighlightVisible = visible
        if (poi != null) {
            maplibreMap?.style?.let { style ->
                if (style.isFullyLoaded) {
                    applyPoiHighlightToStyle(style)
                }
            }
        } else {
            clearPoiHighlight()
        }
    }

    fun clearPoiHighlight() {
        currentHighlightedPoi = null
        lastCameraFocusTarget = null
        maplibreMap?.style?.let { style ->
            if (style.isFullyLoaded) {
                removeHighlightFromStyle(style)
            }
        }
        DiagnosticRepository.log(
            severity = LogSeverity.INFO,
            source = "MapEngineController",
            description = "Cleared selected POI highlight from map",
            stage = "POI_HIGHLIGHT_CLEARED"
        )
    }

    fun updateCategoryHighlightedPois(
        pois: List<CategoryHighlightedPoi>,
        isVisible: Boolean
    ) {
        currentCategoryHighlightedPois = pois.distinctBy { it.poi.osmId }
        isCategoryHighlightVisible = isVisible
        maplibreMap?.style?.let { style ->
            if (style.isFullyLoaded) {
                applyCategoryPoiHighlightsToStyle(style)
            }
        }
    }

    fun clearCategoryHighlights() {
        currentCategoryHighlightedPois = emptyList()
        isCategoryHighlightVisible = false
        maplibreMap?.style?.let { style ->
            if (style.isFullyLoaded) {
                applyCategoryPoiHighlightsToStyle(style)
            }
        }
    }

    fun dispatchCurrentViewportIfReady() {
        val map = maplibreMap ?: return
        try {
            val region = map.projection.visibleRegion
            val corners = listOfNotNull(
                region.nearLeft,
                region.nearRight,
                region.farRight,
                region.farLeft
            ).map { PoiLatLngCorner(it.latitude, it.longitude) }
            val bounds = PoiViewportBounds.fromCorners(corners) ?: return
            val zoom = map.cameraPosition.zoom
            onCameraSettledWithViewport?.invoke(bounds, zoom)
        } catch (_: Throwable) {
        }
    }

    private fun applyAllVianOverlaysToStyle(style: Style) {
        applyCategoryPoiHighlightsToStyle(style)
        applySelected3dRoadToStyle(style)
        applySavedRoutesToStyle(style)
        applyUserPlacemarksToStyle(style)
        applyRouteDraftToStyle(style)
        applyAreaPinToStyle(style)
        applyPoiHighlightToStyle(style)
    }

    fun setAreaSelectionPin(lat: Double, lng: Double) {
        val pt = RoutePoint(lat, lng)
        currentAreaPin = if (pt.isValid()) pt else null
        maplibreMap?.style?.let { style ->
            if (style.isFullyLoaded) {
                applyAreaPinToStyle(style)
            }
        }
    }

    fun clearAreaSelectionPin() {
        currentAreaPin = null
        maplibreMap?.style?.let { style ->
            if (style.isFullyLoaded) {
                applyAreaPinToStyle(style)
            }
        }
    }

    fun updateUserPlacemarks(placemarks: List<UserPlaceEntity>, selectedId: String?) {
        currentPlacemarks = placemarks
        selectedPlacemarkId = selectedId
        maplibreMap?.style?.let { style ->
            if (style.isFullyLoaded) {
                applyUserPlacemarksToStyle(style)
            }
        }
    }

    fun updateSavedRoutes(routes: List<SavedRouteModel>, selectedId: String?) {
        currentSavedRoutes = routes
        selectedRouteId = selectedId
        maplibreMap?.style?.let { style ->
            if (style.isFullyLoaded) {
                applySavedRoutesToStyle(style)
            }
        }
    }

    fun updateRouteDraftOverlay(points: List<RoutePoint>, waypointPoints: List<RoutePoint> = emptyList()) {
        currentDraftRoutePoints = points
        currentDraftWaypointPoints = waypointPoints
        maplibreMap?.style?.let { style ->
            if (style.isFullyLoaded) {
                applyRouteDraftToStyle(style)
            }
        }
    }

    fun focusOnPlacemark(place: UserPlaceEntity, targetZoom: Double = 16.0) {
        lastCameraFocusTarget = Pair(place.latitude, place.longitude)
        maplibreMap?.let { map ->
            val current = map.cameraPosition
            val zoomToUse = maxOf(current.zoom, targetZoom)
            val builder = if (is3dModeActive) {
                CameraPosition.Builder(current)
                    .target(LatLng(place.latitude, place.longitude))
                    .zoom(zoomToUse)
            } else {
                CameraPosition.Builder()
                    .target(LatLng(place.latitude, place.longitude))
                    .zoom(zoomToUse)
            }
            map.animateCamera(CameraUpdateFactory.newCameraPosition(builder.build()))
        }
    }

    fun focusOnRoute(route: SavedRouteModel) {
        val validPoints = route.points.filter { it.isValid() }
        if (validPoints.isEmpty()) return
        if (validPoints.size == 1) {
            val pt = validPoints.first()
            centerOnLocation(pt.latitude, pt.longitude, 15.0)
            return
        }

        val minLat = validPoints.minOf { it.latitude }
        val maxLat = validPoints.maxOf { it.latitude }
        val minLng = validPoints.minOf { it.longitude }
        val maxLng = validPoints.maxOf { it.longitude }
        val centerLat = (minLat + maxLat) / 2.0
        val centerLng = (minLng + maxLng) / 2.0
        lastCameraFocusTarget = Pair(centerLat, centerLng)

        maplibreMap?.let { map ->
            if ((maxLat - minLat) < 1e-5 && (maxLng - minLng) < 1e-5) {
                val current = map.cameraPosition
                val builder = if (is3dModeActive) {
                    CameraPosition.Builder(current)
                        .target(LatLng(centerLat, centerLng))
                        .zoom(maxOf(current.zoom, 15.5))
                } else {
                    CameraPosition.Builder()
                        .target(LatLng(centerLat, centerLng))
                        .zoom(maxOf(current.zoom, 15.5))
                }
                map.animateCamera(CameraUpdateFactory.newCameraPosition(builder.build()))
            } else if (is3dModeActive) {
                val current = map.cameraPosition
                val update = CameraPosition.Builder(current)
                    .target(LatLng(centerLat, centerLng))
                    .zoom(maxOf(current.zoom, Map3dCameraDefaults.MIN_3D_ZOOM))
                    .build()
                map.animateCamera(CameraUpdateFactory.newCameraPosition(update))
            } else {
                try {
                    val builder = LatLngBounds.Builder()
                    validPoints.forEach { builder.include(LatLng(it.latitude, it.longitude)) }
                    val bounds = builder.build()
                    map.animateCamera(CameraUpdateFactory.newLatLngBounds(bounds, 120))
                } catch (_: Throwable) {
                    val update = CameraPosition.Builder()
                        .target(LatLng(centerLat, centerLng))
                        .zoom(14.0)
                        .build()
                    map.animateCamera(CameraUpdateFactory.newCameraPosition(update))
                }
            }
        }
    }

    private fun applyUserPlacemarksToStyle(style: Style) {
        try {
            val allFeatures = currentPlacemarks
                .filter { RoutePoint(it.latitude, it.longitude).isValid() }
                .map { place ->
                    Feature.fromGeometry(Point.fromLngLat(place.longitude, place.latitude)).apply {
                        addStringProperty("placeId", place.id)
                        addStringProperty("name", place.name)
                    }
                }
            val collection = FeatureCollection.fromFeatures(allFeatures)
            val existingSource = style.getSourceAs<GeoJsonSource>(USER_PLACEMARKS_SOURCE_ID)
            if (existingSource != null) {
                existingSource.setGeoJson(collection)
            } else {
                style.addSource(GeoJsonSource(USER_PLACEMARKS_SOURCE_ID, collection))
            }

            if (style.getLayer(USER_PLACEMARKS_LAYER_ID) == null) {
                val layer = CircleLayer(USER_PLACEMARKS_LAYER_ID, USER_PLACEMARKS_SOURCE_ID).withProperties(
                    PropertyFactory.circleRadius(8f),
                    PropertyFactory.circleColor(Map3dSavedFeatureColors.PLACEMARK_COLOR),
                    PropertyFactory.circleStrokeWidth(2.5f),
                    PropertyFactory.circleStrokeColor("#FFFFFF")
                )
                style.addLayer(layer)
            }

            val selectedPlace = currentPlacemarks.firstOrNull { it.id == selectedPlacemarkId }
            val selectedFeatures = if (selectedPlace != null && RoutePoint(selectedPlace.latitude, selectedPlace.longitude).isValid()) {
                listOf(Feature.fromGeometry(Point.fromLngLat(selectedPlace.longitude, selectedPlace.latitude)))
            } else {
                emptyList()
            }
            val selectedCollection = FeatureCollection.fromFeatures(selectedFeatures)
            val selSource = style.getSourceAs<GeoJsonSource>(USER_SELECTED_PLACEMARK_SOURCE_ID)
            if (selSource != null) {
                selSource.setGeoJson(selectedCollection)
            } else {
                style.addSource(GeoJsonSource(USER_SELECTED_PLACEMARK_SOURCE_ID, selectedCollection))
            }

            if (style.getLayer(USER_SELECTED_PLACEMARK_HALO_ID) == null) {
                val haloLayer = CircleLayer(USER_SELECTED_PLACEMARK_HALO_ID, USER_SELECTED_PLACEMARK_SOURCE_ID).withProperties(
                    PropertyFactory.circleRadius(18f),
                    PropertyFactory.circleColor(Map3dSavedFeatureColors.PLACEMARK_HALO_FILL_COLOR),
                    PropertyFactory.circleStrokeWidth(2.5f),
                    PropertyFactory.circleStrokeColor(Map3dSavedFeatureColors.PLACEMARK_HALO_STROKE_COLOR)
                )
                style.addLayerBelow(haloLayer, USER_PLACEMARKS_LAYER_ID)
            }
        } catch (e: Throwable) {
            DiagnosticRepository.log(
                severity = LogSeverity.WARNING,
                source = "MapEngineController",
                description = "Failed applying user placemark overlay: ${e.message}"
            )
        }
    }

    private fun applySavedRoutesToStyle(style: Style) {
        try {
            val routeFeatures = currentSavedRoutes.mapNotNull { model ->
                val validPts = model.points.filter { it.isValid() }
                if (validPts.size < 2) return@mapNotNull null
                val lngLats = validPts.map { Point.fromLngLat(it.longitude, it.latitude) }
                Feature.fromGeometry(LineString.fromLngLats(lngLats)).apply {
                    addStringProperty("routeId", model.route.id)
                    addBooleanProperty("selected", model.route.id == selectedRouteId)
                }
            }
            val routeCollection = FeatureCollection.fromFeatures(routeFeatures)
            val routeSource = style.getSourceAs<GeoJsonSource>(USER_ROUTES_SOURCE_ID)
            if (routeSource != null) {
                routeSource.setGeoJson(routeCollection)
            } else {
                style.addSource(GeoJsonSource(USER_ROUTES_SOURCE_ID, routeCollection))
            }

            if (style.getLayer(USER_ROUTES_CASING_LAYER_ID) == null) {
                val casing = LineLayer(USER_ROUTES_CASING_LAYER_ID, USER_ROUTES_SOURCE_ID).withProperties(
                    PropertyFactory.lineColor(Map3dSavedFeatureColors.ROUTE_CASING_COLOR),
                    PropertyFactory.lineWidth(6.5f),
                    PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                    PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
                    PropertyFactory.lineOpacity(0.9f)
                )
                style.addLayer(casing)
            }
            if (style.getLayer(USER_ROUTES_LINE_LAYER_ID) == null) {
                val line = LineLayer(USER_ROUTES_LINE_LAYER_ID, USER_ROUTES_SOURCE_ID).withProperties(
                    PropertyFactory.lineColor(Map3dSavedFeatureColors.ROUTE_LINE_COLOR),
                    PropertyFactory.lineWidth(4.0f),
                    PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                    PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
                )
                style.addLayerAbove(line, USER_ROUTES_CASING_LAYER_ID)
            }

            val waypointFeatures = currentSavedRoutes.flatMap { model ->
                model.waypoints
                    .filter { RoutePoint(it.latitude, it.longitude).isValid() }
                    .map { wp ->
                        Feature.fromGeometry(Point.fromLngLat(wp.longitude, wp.latitude)).apply {
                            addStringProperty("routeId", model.route.id)
                            addStringProperty("waypointId", wp.id)
                        }
                    }
            }
            val wpCollection = FeatureCollection.fromFeatures(waypointFeatures)
            val wpSource = style.getSourceAs<GeoJsonSource>(USER_WAYPOINTS_SOURCE_ID)
            if (wpSource != null) {
                wpSource.setGeoJson(wpCollection)
            } else {
                style.addSource(GeoJsonSource(USER_WAYPOINTS_SOURCE_ID, wpCollection))
            }

            if (style.getLayer(USER_WAYPOINTS_LAYER_ID) == null) {
                val wpLayer = CircleLayer(USER_WAYPOINTS_LAYER_ID, USER_WAYPOINTS_SOURCE_ID).withProperties(
                    PropertyFactory.circleRadius(6.0f),
                    PropertyFactory.circleColor(Map3dSavedFeatureColors.WAYPOINT_COLOR),
                    PropertyFactory.circleStrokeWidth(2.0f),
                    PropertyFactory.circleStrokeColor("#FFFFFF")
                )
                style.addLayerAbove(wpLayer, USER_ROUTES_LINE_LAYER_ID)
            }
        } catch (e: Throwable) {
            DiagnosticRepository.log(
                severity = LogSeverity.WARNING,
                source = "MapEngineController",
                description = "Failed applying saved routes overlay: ${e.message}"
            )
        }
    }

    private fun applyRouteDraftToStyle(style: Style) {
        try {
            val validPts = currentDraftRoutePoints.filter { it.isValid() }
            val lineFeatures = if (validPts.size >= 2) {
                listOf(Feature.fromGeometry(LineString.fromLngLats(validPts.map { Point.fromLngLat(it.longitude, it.latitude) })))
            } else {
                emptyList()
            }
            val lineCollection = FeatureCollection.fromFeatures(lineFeatures)
            val lineSource = style.getSourceAs<GeoJsonSource>(DRAFT_ROUTE_SOURCE_ID)
            if (lineSource != null) {
                lineSource.setGeoJson(lineCollection)
            } else {
                style.addSource(GeoJsonSource(DRAFT_ROUTE_SOURCE_ID, lineCollection))
            }
            if (style.getLayer(DRAFT_ROUTE_LINE_LAYER_ID) == null) {
                val draftLine = LineLayer(DRAFT_ROUTE_LINE_LAYER_ID, DRAFT_ROUTE_SOURCE_ID).withProperties(
                    PropertyFactory.lineColor("#E11D48"),
                    PropertyFactory.lineWidth(4.5f),
                    PropertyFactory.lineDasharray(arrayOf(2.0f, 1.5f)),
                    PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                    PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
                )
                style.addLayer(draftLine)
            }

            val pointFeatures = validPts.map { pt ->
                Feature.fromGeometry(Point.fromLngLat(pt.longitude, pt.latitude))
            }
            val ptCollection = FeatureCollection.fromFeatures(pointFeatures)
            val ptSource = style.getSourceAs<GeoJsonSource>(DRAFT_ROUTE_POINTS_SOURCE_ID)
            if (ptSource != null) {
                ptSource.setGeoJson(ptCollection)
            } else {
                style.addSource(GeoJsonSource(DRAFT_ROUTE_POINTS_SOURCE_ID, ptCollection))
            }
            if (style.getLayer(DRAFT_ROUTE_POINTS_LAYER_ID) == null) {
                val draftPoints = CircleLayer(DRAFT_ROUTE_POINTS_LAYER_ID, DRAFT_ROUTE_POINTS_SOURCE_ID).withProperties(
                    PropertyFactory.circleRadius(6.5f),
                    PropertyFactory.circleColor("#E11D48"),
                    PropertyFactory.circleStrokeWidth(2.5f),
                    PropertyFactory.circleStrokeColor("#FFFFFF")
                )
                style.addLayerAbove(draftPoints, DRAFT_ROUTE_LINE_LAYER_ID)
            }
        } catch (e: Throwable) {
            DiagnosticRepository.log(
                severity = LogSeverity.WARNING,
                source = "MapEngineController",
                description = "Failed applying draft route overlay: ${e.message}"
            )
        }
    }

    private fun applySelected3dRoadToStyle(style: Style) {
        val geomJson = currentSelected3dRoadGeoJson
        if (!is3dModeActive || geomJson.isNullOrBlank() || currentSelected3dRoadStyleGen != styleGeneration) {
            removeSelected3dRoadFromStyle(style)
            return
        }
        try {
            val featureJson = """{"type":"Feature","geometry":$geomJson,"properties":{}}"""
            val feature = Feature.fromJson(featureJson)
            val collection = FeatureCollection.fromFeature(feature)

            val existingSource = style.getSourceAs<GeoJsonSource>(Map3dSavedFeatureColors.SELECTED_ROAD_SOURCE_ID)
            if (existingSource != null) {
                existingSource.setGeoJson(collection)
            } else {
                style.addSource(GeoJsonSource(Map3dSavedFeatureColors.SELECTED_ROAD_SOURCE_ID, collection))
            }

            if (style.getLayer(Map3dSavedFeatureColors.SELECTED_ROAD_CASING_LAYER_ID) == null) {
                val casing = LineLayer(
                    Map3dSavedFeatureColors.SELECTED_ROAD_CASING_LAYER_ID,
                    Map3dSavedFeatureColors.SELECTED_ROAD_SOURCE_ID
                ).withProperties(
                    PropertyFactory.lineColor(Map3dSavedFeatureColors.SELECTED_ROAD_CASING_COLOR),
                    PropertyFactory.lineWidth(8.5f),
                    PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                    PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
                    PropertyFactory.lineOpacity(0.95f)
                )
                style.addLayer(casing)
            }

            if (style.getLayer(Map3dSavedFeatureColors.SELECTED_ROAD_LINE_LAYER_ID) == null) {
                val line = LineLayer(
                    Map3dSavedFeatureColors.SELECTED_ROAD_LINE_LAYER_ID,
                    Map3dSavedFeatureColors.SELECTED_ROAD_SOURCE_ID
                ).withProperties(
                    PropertyFactory.lineColor(Map3dSavedFeatureColors.SELECTED_ROAD_LINE_COLOR),
                    PropertyFactory.lineWidth(5.0f),
                    PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                    PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
                )
                style.addLayerAbove(line, Map3dSavedFeatureColors.SELECTED_ROAD_CASING_LAYER_ID)
            }
        } catch (e: Throwable) {
            removeSelected3dRoadFromStyle(style)
            DiagnosticRepository.log(
                severity = LogSeverity.WARNING,
                source = "MapEngineController",
                description = "Skipped 3D selected-road highlight overlay: ${e.message}"
            )
        }
    }

    private fun removeSelected3dRoadFromStyle(style: Style) {
        try {
            if (style.getLayer(Map3dSavedFeatureColors.SELECTED_ROAD_LINE_LAYER_ID) != null) {
                style.removeLayer(Map3dSavedFeatureColors.SELECTED_ROAD_LINE_LAYER_ID)
            }
            if (style.getLayer(Map3dSavedFeatureColors.SELECTED_ROAD_CASING_LAYER_ID) != null) {
                style.removeLayer(Map3dSavedFeatureColors.SELECTED_ROAD_CASING_LAYER_ID)
            }
            if (style.getSource(Map3dSavedFeatureColors.SELECTED_ROAD_SOURCE_ID) != null) {
                style.removeSource(Map3dSavedFeatureColors.SELECTED_ROAD_SOURCE_ID)
            }
        } catch (_: Throwable) {
        }
    }

    private fun applyPoiHighlightToStyle(style: Style) {
        val poi = currentHighlightedPoi
        if (poi == null) {
            removeHighlightFromStyle(style)
            return
        }
        try {
            val feature = Feature.fromGeometry(Point.fromLngLat(poi.longitude, poi.latitude)).apply {
                addNumberProperty("osmId", poi.osmId)
            }
            val collection = FeatureCollection.fromFeature(feature)

            val existingSource = style.getSourceAs<GeoJsonSource>(HIGHLIGHT_SOURCE_ID)
            if (existingSource != null) {
                existingSource.setGeoJson(collection)
            } else {
                style.addSource(GeoJsonSource(HIGHLIGHT_SOURCE_ID, collection))
            }

            val visibilityValue = if (isHighlightVisible) Property.VISIBLE else Property.NONE

            val existingHalo = style.getLayer(HIGHLIGHT_HALO_LAYER_ID)
            if (existingHalo != null) {
                existingHalo.setProperties(PropertyFactory.visibility(visibilityValue))
            } else {
                val haloLayer = CircleLayer(HIGHLIGHT_HALO_LAYER_ID, HIGHLIGHT_SOURCE_ID).withProperties(
                    PropertyFactory.circleRadius(20f),
                    PropertyFactory.circleColor("#380284C7"),
                    PropertyFactory.circleStrokeWidth(2.5f),
                    PropertyFactory.circleStrokeColor("#0284C7"),
                    PropertyFactory.visibility(visibilityValue)
                )
                style.addLayer(haloLayer)
            }

            val existingCore = style.getLayer(HIGHLIGHT_CORE_LAYER_ID)
            if (existingCore != null) {
                existingCore.setProperties(PropertyFactory.visibility(visibilityValue))
            } else {
                val coreLayer = CircleLayer(HIGHLIGHT_CORE_LAYER_ID, HIGHLIGHT_SOURCE_ID).withProperties(
                    PropertyFactory.circleRadius(8f),
                    PropertyFactory.circleColor("#0284C7"),
                    PropertyFactory.circleStrokeWidth(3f),
                    PropertyFactory.circleStrokeColor("#FFFFFF"),
                    PropertyFactory.visibility(visibilityValue)
                )
                style.addLayerAbove(coreLayer, HIGHLIGHT_HALO_LAYER_ID)
            }
        } catch (e: Throwable) {
            DiagnosticRepository.log(
                severity = LogSeverity.WARNING,
                source = "MapEngineController",
                description = "Failed applying POI highlight layer: ${e.message}"
            )
        }
    }

    private fun applyAreaPinToStyle(style: Style) {
        try {
            val pin = currentAreaPin
            val features = if (pin != null && pin.isValid()) {
                listOf(Feature.fromGeometry(Point.fromLngLat(pin.longitude, pin.latitude)))
            } else {
                emptyList()
            }
            val collection = FeatureCollection.fromFeatures(features)
            val source = style.getSourceAs<GeoJsonSource>(AREA_PIN_SOURCE_ID)
            if (source != null) {
                source.setGeoJson(collection)
            } else {
                style.addSource(GeoJsonSource(AREA_PIN_SOURCE_ID, collection))
            }
            if (style.getLayer(AREA_PIN_HALO_LAYER_ID) == null) {
                val halo = CircleLayer(AREA_PIN_HALO_LAYER_ID, AREA_PIN_SOURCE_ID).withProperties(
                    PropertyFactory.circleRadius(18f),
                    PropertyFactory.circleColor("#336366F1"),
                    PropertyFactory.circleStrokeWidth(2f),
                    PropertyFactory.circleStrokeColor("#4F46E5")
                )
                style.addLayer(halo)
            }
            if (style.getLayer(AREA_PIN_CORE_LAYER_ID) == null) {
                val core = CircleLayer(AREA_PIN_CORE_LAYER_ID, AREA_PIN_SOURCE_ID).withProperties(
                    PropertyFactory.circleRadius(7.5f),
                    PropertyFactory.circleColor("#4F46E5"),
                    PropertyFactory.circleStrokeWidth(2.5f),
                    PropertyFactory.circleStrokeColor("#FFFFFF")
                )
                style.addLayerAbove(core, AREA_PIN_HALO_LAYER_ID)
            }
        } catch (_: Throwable) {
        }
    }

    private fun applyCategoryPoiHighlightsToStyle(style: Style) {
        try {
            val shouldShow = isCategoryHighlightVisible && currentCategoryHighlightedPois.isNotEmpty()
            val dedupedPois = if (shouldShow) {
                currentCategoryHighlightedPois
                    .distinctBy { it.poi.osmId }
                    .filter { RoutePoint(it.poi.latitude, it.poi.longitude).isValid() }
            } else {
                emptyList()
            }
            val isAllPoisNeutral = dedupedPois.isNotEmpty() &&
                dedupedPois.all { it.categoryId == PoiCategoryHighlightDefaults.ALL_POIS_PILL_ID }
            val isDenseAllPois = isAllPoisNeutral &&
                dedupedPois.size > PoiCategoryHighlightDefaults.ALL_POIS_DENSE_THRESHOLD

            val features = dedupedPois.map { item ->
                Feature.fromGeometry(
                    Point.fromLngLat(item.poi.longitude, item.poi.latitude)
                ).apply {
                    addNumberProperty("osmId", item.poi.osmId)
                    addStringProperty("name", item.poi.name)
                    addStringProperty("categoryId", item.categoryId)
                    addStringProperty("categoryLabel", item.categoryLabel)
                    addStringProperty("markerColor", item.markerColorHex)
                }
            }
            val collection = FeatureCollection.fromFeatures(features)
            val existingSource = style.getSourceAs<GeoJsonSource>(CATEGORY_HIGHLIGHT_SOURCE_ID)
            if (existingSource != null) {
                existingSource.setGeoJson(collection)
            } else {
                style.addSource(GeoJsonSource(CATEGORY_HIGHLIGHT_SOURCE_ID, collection))
            }

            val visibilityValue = if (shouldShow) Property.VISIBLE else Property.NONE
            val haloRadius = if (isDenseAllPois) 7.5f else 10.5f
            val haloColor = if (isAllPoisNeutral) "#B3F1F5F9" else "#CCFFFFFF"
            val coreRadius = if (isDenseAllPois) 4.8f else 6.5f
            val coreStrokeWidth = if (isDenseAllPois) 1.5f else 2.0f

            val existingHalo = style.getLayer(CATEGORY_HIGHLIGHT_HALO_LAYER_ID)
            if (existingHalo != null) {
                existingHalo.setProperties(
                    PropertyFactory.circleRadius(haloRadius),
                    PropertyFactory.circleColor(haloColor),
                    PropertyFactory.visibility(visibilityValue)
                )
            } else {
                val haloLayer = CircleLayer(CATEGORY_HIGHLIGHT_HALO_LAYER_ID, CATEGORY_HIGHLIGHT_SOURCE_ID).withProperties(
                    PropertyFactory.circleRadius(haloRadius),
                    PropertyFactory.circleColor(haloColor),
                    PropertyFactory.circleStrokeWidth(1.5f),
                    PropertyFactory.circleStrokeColor(Expression.get("markerColor")),
                    PropertyFactory.visibility(visibilityValue)
                )
                style.addLayer(haloLayer)
            }

            val existingCore = style.getLayer(CATEGORY_HIGHLIGHT_CORE_LAYER_ID)
            if (existingCore != null) {
                existingCore.setProperties(
                    PropertyFactory.circleRadius(coreRadius),
                    PropertyFactory.circleStrokeWidth(coreStrokeWidth),
                    PropertyFactory.visibility(visibilityValue)
                )
            } else {
                val coreLayer = CircleLayer(CATEGORY_HIGHLIGHT_CORE_LAYER_ID, CATEGORY_HIGHLIGHT_SOURCE_ID).withProperties(
                    PropertyFactory.circleRadius(coreRadius),
                    PropertyFactory.circleColor(Expression.get("markerColor")),
                    PropertyFactory.circleStrokeWidth(coreStrokeWidth),
                    PropertyFactory.circleStrokeColor("#FFFFFF"),
                    PropertyFactory.visibility(visibilityValue)
                )
                style.addLayerAbove(coreLayer, CATEGORY_HIGHLIGHT_HALO_LAYER_ID)
            }
        } catch (e: Throwable) {
            DiagnosticRepository.log(
                severity = LogSeverity.WARNING,
                source = "MapEngineController",
                description = "Failed applying category POI highlight layer: ${e.message}"
            )
        }
    }

    /**
     * Test seam for verifying location puck updates, clearing, and style-reload
     * re-synchronization without requiring a native MapLibre GL surface.
     */
    interface LocationPuckSink {
        fun showOrUpdate(style: Style?, fix: LocationFix)
        fun hide()
        fun onStyleReloaded(style: Style?, activeFix: LocationFix?)
        fun release()
    }

    internal fun setLocationPuckSinkForTesting(sink: LocationPuckSink?) {
        locationPuckSinkOverrideForTesting = sink
    }

    internal fun simulateStyleReloadedForTesting(style: Style? = null) {
        styleGeneration++
        locationComponentActivatedStyleGen = -1L
        syncLocationPuckAfterStyleLoaded(style)
    }

    fun updateLocationPuck(fix: LocationFix) {
        if (isReleased) return
        activeLocationPuckFix = fix
        val sink = locationPuckSinkOverrideForTesting
        if (sink != null) {
            sink.showOrUpdate(maplibreMap?.style, fix)
            return
        }
        val map = maplibreMap ?: return
        val style = map.style ?: return
        if (!style.isFullyLoaded) return
        applyNativeLocationPuck(map, style, fix)
    }

    fun clearLocationPuck() {
        clearLocationPuckInternal(releaseComponent = false)
    }

    private fun clearLocationPuckInternal(releaseComponent: Boolean) {
        activeLocationPuckFix = null
        val sink = locationPuckSinkOverrideForTesting
        if (sink != null) {
            if (releaseComponent) sink.release() else sink.hide()
            return
        }
        val map = maplibreMap ?: return
        try {
            val component = map.locationComponent
            if (component.isLocationComponentActivated) {
                component.isLocationComponentEnabled = false
                if (releaseComponent) {
                    component.onDestroy()
                }
            }
        } catch (_: SecurityException) {
            // Permission may have been revoked before teardown
        } catch (_: Throwable) {
        }
        if (releaseComponent) {
            locationComponentActivatedStyleGen = -1L
        }
    }

    private fun hasAnyLocationPermission(): Boolean {
        val fine = androidx.core.content.ContextCompat.checkSelfPermission(
            appContext,
            android.Manifest.permission.ACCESS_FINE_LOCATION
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        val coarse = androidx.core.content.ContextCompat.checkSelfPermission(
            appContext,
            android.Manifest.permission.ACCESS_COARSE_LOCATION
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    private fun syncLocationPuckAfterStyleLoaded(style: Style?) {
        val fix = activeLocationPuckFix
        val sink = locationPuckSinkOverrideForTesting
        if (sink != null) {
            sink.onStyleReloaded(style, fix)
            return
        }
        if (fix == null || style == null) return
        val map = maplibreMap ?: return
        applyNativeLocationPuck(map, style, fix)
    }

    private fun applyNativeLocationPuck(map: MapLibreMap, style: Style, fix: LocationFix) {
        if (!hasAnyLocationPermission()) {
            return
        }
        try {
            val component = map.locationComponent
            if (!component.isLocationComponentActivated || locationComponentActivatedStyleGen != styleGeneration) {
                val options = LocationComponentOptions.builder(appContext)
                    .accuracyAlpha(0.18f)
                    .accuracyColor(android.graphics.Color.rgb(14, 165, 233))
                    .foregroundTintColor(android.graphics.Color.rgb(2, 132, 199))
                    .backgroundTintColor(android.graphics.Color.WHITE)
                    .enableStaleState(true)
                    .staleStateTimeout(30_000L)
                    .trackingGesturesManagement(false)
                    .pulseEnabled(false)
                    .build()
                val activationOptions = LocationComponentActivationOptions.builder(appContext, style)
                    .useDefaultLocationEngine(false)
                    .locationComponentOptions(options)
                    .build()
                component.activateLocationComponent(activationOptions)
                // Strictly separate puck display from camera follow so manual pan/zoom is never overridden
                component.cameraMode = CameraMode.NONE
                component.renderMode = RenderMode.NORMAL
                locationComponentActivatedStyleGen = styleGeneration
            }
            if (!component.isLocationComponentEnabled) {
                component.isLocationComponentEnabled = true
            }
            component.forceLocationUpdate(fix.toAndroidLocation())
        } catch (_: SecurityException) {
            DiagnosticRepository.log(
                severity = LogSeverity.WARNING,
                source = "MapEngineController",
                description = "LocationComponent puck skipped: location permission missing or revoked"
            )
        } catch (e: Throwable) {
            DiagnosticRepository.log(
                severity = LogSeverity.WARNING,
                source = "MapEngineController",
                description = "Unable to update MapLibre LocationComponent puck: ${e::class.simpleName}"
            )
        }
    }

    private fun removeHighlightFromStyle(style: Style) {
        try {
            if (style.getLayer(HIGHLIGHT_CORE_LAYER_ID) != null) {
                style.removeLayer(HIGHLIGHT_CORE_LAYER_ID)
            }
            if (style.getLayer(HIGHLIGHT_HALO_LAYER_ID) != null) {
                style.removeLayer(HIGHLIGHT_HALO_LAYER_ID)
            }
            if (style.getSource(HIGHLIGHT_SOURCE_ID) != null) {
                style.removeSource(HIGHLIGHT_SOURCE_ID)
            }
        } catch (_: Throwable) {}
    }
}
