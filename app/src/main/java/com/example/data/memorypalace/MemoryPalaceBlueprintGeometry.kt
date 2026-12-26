package com.example.data.memorypalace

import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Viewport transform between Blueprint world coordinates (grid units, 1 unit = 1 ft = 12 in)
 * and screen pixel coordinates. Uses a single scalar [pixelsPerGridUnit] to guarantee strict
 * 1:1 square grid aspect ratio.
 */
data class BlueprintViewportTransform(
    val originScreenX: Float,
    val originScreenY: Float,
    val pixelsPerGridUnit: Float
) {
    init {
        require(originScreenX.isFinite() && originScreenY.isFinite()) {
            "Viewport origin must be finite."
        }
        require(pixelsPerGridUnit.isFinite() && pixelsPerGridUnit > 0f) {
            "pixelsPerGridUnit must be finite and positive."
        }
    }
}

enum class BlueprintSegmentRelation {
    DISJOINT,
    SHARED_ENDPOINT_ONLY,
    DUPLICATE,
    COLLINEAR_OVERLAPPING,
    CROSSING_OR_INTERIOR_TOUCH
}

data class BlueprintViewportPanBounds(
    val minPanX: Float,
    val maxPanX: Float,
    val minPanY: Float,
    val maxPanY: Float
) {
    init {
        require(minPanX.isFinite() && maxPanX.isFinite() && minPanX <= maxPanX) {
            "Horizontal pan bounds must be finite and ordered."
        }
        require(minPanY.isFinite() && maxPanY.isFinite() && minPanY <= maxPanY) {
            "Vertical pan bounds must be finite and ordered."
        }
    }

    fun clamp(panX: Float, panY: Float): Pair<Float, Float> {
        val safeX = if (panX.isFinite()) panX.coerceIn(minPanX, maxPanX) else 0f
        val safeY = if (panY.isFinite()) panY.coerceIn(minPanY, maxPanY) else 0f
        return safeX to safeY
    }
}

private data class ViewportRoomMetrics(
    val safeWidth: Float,
    val safeHeight: Float,
    val availableWidth: Float,
    val availableHeight: Float,
    val pixelsPerGridUnit: Float,
    val roomPixelWidth: Float,
    val roomPixelHeight: Float
)

/**
 * Pure, UI-independent 2D geometry calculations and validation rules for Room Blueprints.
 */
object MemoryPalaceBlueprintGeometry {

    private const val LENGTH_EPSILON = 1e-6

    const val MIN_OPENING_DRAG_SUPPORTED_PPU = 4.0f
    const val OPENING_DRAG_FALLBACK_BASE_TOUCH_SLOP_PX = 8.0f
    const val OPENING_DRAG_MIN_SLOP_PX = 2.0f
    const val OPENING_DRAG_GRID_SLOP_FRACTION = 0.6f

    // -------------------------------------------------------------------------
    // UNITS, LENGTHS & READABLE MEASUREMENTS
    // -------------------------------------------------------------------------

    fun gridUnitsToInches(gridUnits: Int): Int =
        gridUnits * BlueprintCoordinateConvention.INCHES_PER_GRID_UNIT

    fun wallLengthGridUnits(start: BlueprintGridPoint, end: BlueprintGridPoint): Double =
        hypot((end.x - start.x).toDouble(), (end.y - start.y).toDouble())

    fun wallLengthFeet(start: BlueprintGridPoint, end: BlueprintGridPoint): Double =
        wallLengthGridUnits(start, end) * BlueprintCoordinateConvention.FEET_PER_GRID_UNIT

    fun wallLengthInches(start: BlueprintGridPoint, end: BlueprintGridPoint): Double =
        wallLengthGridUnits(start, end) * BlueprintCoordinateConvention.INCHES_PER_GRID_UNIT

    /**
     * Exact integer floor of a wall's length in inches so integer-inch openings never extend
     * beyond diagonal wall endpoints.
     */
    fun maxUsableWallLengthInches(start: BlueprintGridPoint, end: BlueprintGridPoint): Int =
        floor(wallLengthInches(start, end) + LENGTH_EPSILON).toInt().coerceAtLeast(0)

    /**
     * Formats a length in feet for human-readable display without modifying stored geometry.
     */
    fun formatLengthFeet(lengthFeet: Double): String {
        if (!lengthFeet.isFinite() || lengthFeet < 0.0) return "0 ft"
        val rounded = kotlin.math.round(lengthFeet)
        return if (abs(lengthFeet - rounded) < 1e-4) {
            "${rounded.toInt()} ft"
        } else {
            String.format(Locale.US, "%.2f ft", lengthFeet)
        }
    }

    fun formatInchesReadable(inches: Int): String {
        val safe = inches.coerceAtLeast(0)
        val feet = safe / BlueprintCoordinateConvention.INCHES_PER_GRID_UNIT
        val remainder = safe % BlueprintCoordinateConvention.INCHES_PER_GRID_UNIT
        return when {
            feet == 0 -> "$remainder in"
            remainder == 0 -> "$feet ft ($safe in)"
            else -> "$feet ft $remainder in ($safe in)"
        }
    }

    fun isGridSnappedOpeningWidth(widthInches: Int): Boolean {
        val minWidth = BlueprintCoordinateConvention.MIN_OPENING_WIDTH_INCHES
        val step = BlueprintCoordinateConvention.OPENING_WIDTH_INCREMENT_INCHES
        return widthInches >= minWidth && widthInches % step == 0
    }

    fun formatOpeningWidthSummary(widthInches: Int): String {
        val safe = widthInches.coerceAtLeast(0)
        val step = BlueprintCoordinateConvention.OPENING_WIDTH_INCREMENT_INCHES
        return if (safe > 0 && safe % step == 0) {
            val tiles = safe / step
            val tileUnit = if (tiles == 1) "tile" else "tiles"
            "$safe in ($tiles $tileUnit)"
        } else {
            "$safe in"
        }
    }

    fun formatThicknessInches(thicknessInches: Double): String {
        if (!thicknessInches.isFinite() || thicknessInches <= 0.0) return "0 in"
        val rounded = kotlin.math.round(thicknessInches)
        return if (abs(thicknessInches - rounded) < 1e-4) {
            "${rounded.toInt()} in"
        } else {
            String.format(Locale.US, "%.1f in", thicknessInches)
        }
    }

    /**
     * Formats an optional vertical measurement stored in canonical inches into readable
     * feet/inches text, preserving unknown values as `"Unknown"` and marking estimates clearly.
     */
    fun formatHeightInchesReadable(
        heightInches: Double?,
        isEstimated: Boolean = false,
        fallbackLabel: String = "Unknown"
    ): String {
        if (heightInches == null || !heightInches.isFinite() || heightInches <= 0.0) {
            return fallbackLabel
        }
        val roundedTotal = kotlin.math.round(heightInches * 10.0) / 10.0
        val wholeInches = floor(roundedTotal + 1e-6).toInt()
        val frac = roundedTotal - wholeInches
        val feet = wholeInches / BlueprintCoordinateConvention.INCHES_PER_GRID_UNIT
        val remIn = wholeInches % BlueprintCoordinateConvention.INCHES_PER_GRID_UNIT
        val inchPart = if (abs(frac) < 1e-2) {
            "$remIn in"
        } else {
            String.format(Locale.US, "%.1f in", remIn + frac)
        }
        val totalStr = if (abs(roundedTotal - wholeInches) < 1e-2) {
            "$wholeInches in"
        } else {
            String.format(Locale.US, "%.1f in", roundedTotal)
        }
        val base = when {
            feet == 0 -> inchPart
            remIn == 0 && abs(frac) < 1e-2 -> "$feet ft ($totalStr)"
            else -> "$feet ft $inchPart ($totalStr)"
        }
        return if (isEstimated) "$base · Estimated" else base
    }

    fun isValidOptionalHeightInches(heightInches: Double?): Boolean {
        if (heightInches == null) return true
        return heightInches.isFinite() &&
            heightInches >= BlueprintCoordinateConvention.MIN_VERTICAL_HEIGHT_INCHES &&
            heightInches <= BlueprintCoordinateConvention.MAX_VERTICAL_HEIGHT_INCHES
    }

    // -------------------------------------------------------------------------
    // SCREEN <-> WORLD COORDINATE TRANSFORMS & SNAPPING
    // -------------------------------------------------------------------------

    fun worldToScreen(
        worldX: Double,
        worldY: Double,
        transform: BlueprintViewportTransform
    ): Pair<Float, Float> {
        val sx = transform.originScreenX + (worldX * transform.pixelsPerGridUnit).toFloat()
        val sy = transform.originScreenY + (worldY * transform.pixelsPerGridUnit).toFloat()
        return sx to sy
    }

    fun screenToWorld(
        screenX: Float,
        screenY: Float,
        transform: BlueprintViewportTransform
    ): Pair<Double, Double> {
        val wx = ((screenX - transform.originScreenX) / transform.pixelsPerGridUnit).toDouble()
        val wy = ((screenY - transform.originScreenY) / transform.pixelsPerGridUnit).toDouble()
        return wx to wy
    }

    /**
     * Snaps a world coordinate in grid units to the nearest integer grid intersection.
     * Uses deterministic half-up rounding via floor(value + 0.5) for both positive and negative values.
     */
    fun snapToNearestGridIntersection(worldX: Double, worldY: Double): BlueprintGridPoint {
        require(worldX.isFinite() && worldY.isFinite()) { "World coordinates must be finite." }
        val snappedX = floor(worldX + 0.5).toInt()
        val snappedY = floor(worldY + 0.5).toInt()
        return BlueprintGridPoint(snappedX, snappedY)
    }

    /**
     * Converts a continuous world coordinate into its 1×1 ft grid tile cell `(cx, cy)` covering
     * `[cx, cx + 1) × [cy, cy + 1)` using exact `floor` semantics, returning `null` if the
     * point lies outside `[0, widthGridUnits) × [0, heightGridUnits)` without clamping.
     */
    fun worldToRoomTileCell(
        worldX: Double,
        worldY: Double,
        dimensions: BlueprintRoomDimensions
    ): BlueprintGridPoint? {
        if (!worldX.isFinite() || !worldY.isFinite()) return null
        val cellX = floor(worldX).toInt()
        val cellY = floor(worldY).toInt()
        if (cellX !in 0 until dimensions.widthGridUnits || cellY !in 0 until dimensions.heightGridUnits) {
            return null
        }
        return BlueprintGridPoint(cellX, cellY)
    }

    private fun computeViewportRoomMetrics(
        canvasWidthPx: Float,
        canvasHeightPx: Float,
        canvasPaddingPx: Float,
        dimensions: BlueprintRoomDimensions,
        viewportZoom: Float
    ): ViewportRoomMetrics {
        val safeWidth = if (canvasWidthPx.isFinite()) canvasWidthPx.coerceAtLeast(1f) else 1f
        val safeHeight = if (canvasHeightPx.isFinite()) canvasHeightPx.coerceAtLeast(1f) else 1f
        val safePadding = if (canvasPaddingPx.isFinite()) canvasPaddingPx.coerceAtLeast(0f) else 0f
        val safeZoom = if (viewportZoom.isFinite() && viewportZoom > 0f) viewportZoom else 1f
        val availableWidth = (safeWidth - safePadding * 2f).coerceAtLeast(48f)
        val availableHeight = (safeHeight - safePadding * 2f).coerceAtLeast(48f)
        val basePixelsPerGridUnit = min(
            availableWidth / dimensions.widthGridUnits.toFloat(),
            availableHeight / dimensions.heightGridUnits.toFloat()
        ).coerceAtLeast(4f)
        val pixelsPerGridUnit = basePixelsPerGridUnit * safeZoom
        return ViewportRoomMetrics(
            safeWidth = safeWidth,
            safeHeight = safeHeight,
            availableWidth = availableWidth,
            availableHeight = availableHeight,
            pixelsPerGridUnit = pixelsPerGridUnit,
            roomPixelWidth = dimensions.widthGridUnits * pixelsPerGridUnit,
            roomPixelHeight = dimensions.heightGridUnits * pixelsPerGridUnit
        )
    }

    /**
     * Derives symmetric horizontal and vertical pan bounds from the actual canvas size,
     * room dimensions, padding margin, and zoom level:
     * - When the scaled room overflows the padded viewport on an axis, the user can pan
     *   just far enough to bring either outer room edge inside the padding margin.
     * - When the scaled room fits inside the padded viewport on an axis, pan is gently
     *   bounded to the derived padding margin (capped at 25% of the viewport dimension)
     *   so small rooms remain sensibly near center while allowing slight natural panning.
     */
    fun computeViewportPanBounds(
        canvasWidthPx: Float,
        canvasHeightPx: Float,
        canvasPaddingPx: Float,
        dimensions: BlueprintRoomDimensions,
        viewportZoom: Float
    ): BlueprintViewportPanBounds {
        val m = computeViewportRoomMetrics(
            canvasWidthPx = canvasWidthPx,
            canvasHeightPx = canvasHeightPx,
            canvasPaddingPx = canvasPaddingPx,
            dimensions = dimensions,
            viewportZoom = viewportZoom
        )
        val maxPanX = computeAxisMaxPan(
            viewportSize = m.safeWidth,
            availableSize = m.availableWidth,
            roomSize = m.roomPixelWidth
        )
        val maxPanY = computeAxisMaxPan(
            viewportSize = m.safeHeight,
            availableSize = m.availableHeight,
            roomSize = m.roomPixelHeight
        )
        return BlueprintViewportPanBounds(
            minPanX = -maxPanX,
            maxPanX = maxPanX,
            minPanY = -maxPanY,
            maxPanY = maxPanY
        )
    }

    private fun computeAxisMaxPan(
        viewportSize: Float,
        availableSize: Float,
        roomSize: Float
    ): Float {
        val visibleMargin = ((viewportSize - availableSize) / 2f).coerceAtLeast(0f)
        val effectiveMargin = visibleMargin.coerceAtMost(viewportSize * 0.25f)
        val overflowHalf = (roomSize - availableSize) / 2f
        return max(effectiveMargin, overflowHalf).coerceAtLeast(0f)
    }

    fun clampViewportPan(
        panX: Float,
        panY: Float,
        canvasWidthPx: Float,
        canvasHeightPx: Float,
        canvasPaddingPx: Float,
        dimensions: BlueprintRoomDimensions,
        viewportZoom: Float
    ): Pair<Float, Float> = computeViewportPanBounds(
        canvasWidthPx = canvasWidthPx,
        canvasHeightPx = canvasHeightPx,
        canvasPaddingPx = canvasPaddingPx,
        dimensions = dimensions,
        viewportZoom = viewportZoom
    ).clamp(panX, panY)

    fun computeViewportTransform(
        canvasWidthPx: Float,
        canvasHeightPx: Float,
        canvasPaddingPx: Float,
        dimensions: BlueprintRoomDimensions,
        viewportZoom: Float,
        viewportPanX: Float,
        viewportPanY: Float
    ): BlueprintViewportTransform {
        val m = computeViewportRoomMetrics(
            canvasWidthPx = canvasWidthPx,
            canvasHeightPx = canvasHeightPx,
            canvasPaddingPx = canvasPaddingPx,
            dimensions = dimensions,
            viewportZoom = viewportZoom
        )
        val originX = (m.safeWidth - m.roomPixelWidth) / 2f + viewportPanX
        val originY = (m.safeHeight - m.roomPixelHeight) / 2f + viewportPanY
        return BlueprintViewportTransform(
            originScreenX = originX,
            originScreenY = originY,
            pixelsPerGridUnit = m.pixelsPerGridUnit
        )
    }

    /**
     * Converts a pixel hit-test target radius into world grid units bounded safely so
     * zoomed-in precision stays tappable (>= [minGridUnits]) while compact or zoomed-out
     * viewports never inflate hit radii across distant grid squares and hijack canvas pans/taps.
     */
    fun computeCanvasHitThresholdGridUnits(
        hitTargetPx: Float,
        pixelsPerGridUnit: Float,
        minGridUnits: Double = 0.45,
        maxGridUnits: Double = 0.95
    ): Double {
        if (!hitTargetPx.isFinite() || !pixelsPerGridUnit.isFinite() || pixelsPerGridUnit <= 0f) {
            return minGridUnits
        }
        return (hitTargetPx / pixelsPerGridUnit).toDouble().coerceIn(minGridUnits, maxGridUnits)
    }

    /**
     * Computes a scale-aware touch slop (in screen pixels) for dragging an already-selected opening.
     *
     * Guarantees a minimum 1-ft (1 grid unit) move exceeds the threshold across supported scales down
     * to [MIN_OPENING_DRAG_SUPPORTED_PPU] (`4.0 px/gridUnit`) while preserving tap-jitter protection.
     *
     * Fallback contract:
     * - Invalid [baseTouchSlopPx] (NaN, infinity, <= 0) independently defaults to
     *   [OPENING_DRAG_FALLBACK_BASE_TOUCH_SLOP_PX] (`8.0f px`), never `0f`.
     * - Invalid [pixelsPerGridUnit] (NaN, infinity, <= 0) independently falls back to the
     *   sanitized base touch slop.
     * - Return value is guaranteed finite and strictly `> 0f`.
     */
    fun computeOpeningDragTouchSlopPx(
        baseTouchSlopPx: Float,
        pixelsPerGridUnit: Float
    ): Float {
        val safeBase = if (baseTouchSlopPx.isFinite() && baseTouchSlopPx > 0f) {
            baseTouchSlopPx
        } else {
            OPENING_DRAG_FALLBACK_BASE_TOUCH_SLOP_PX
        }
        if (!pixelsPerGridUnit.isFinite() || pixelsPerGridUnit <= 0f) {
            return safeBase
        }
        val minSlopPx = min(safeBase, OPENING_DRAG_MIN_SLOP_PX)
        val scaledSlopPx = pixelsPerGridUnit * OPENING_DRAG_GRID_SLOP_FRACTION
        val result = if (scaledSlopPx.isFinite()) {
            scaledSlopPx.coerceIn(minSlopPx, safeBase)
        } else {
            safeBase
        }
        return if (result.isFinite() && result > 0f) result else OPENING_DRAG_FALLBACK_BASE_TOUCH_SLOP_PX
    }

    /**
     * Snaps a screen tap coordinate to the nearest integer grid intersection clamped to the room boundary.
     */
    fun snapScreenToClampedGridIntersection(
        screenX: Float,
        screenY: Float,
        transform: BlueprintViewportTransform,
        dimensions: BlueprintRoomDimensions
    ): BlueprintGridPoint {
        val (wx, wy) = screenToWorld(screenX, screenY, transform)
        val raw = snapToNearestGridIntersection(wx, wy)
        return BlueprintGridPoint(
            x = raw.x.coerceIn(0, dimensions.widthGridUnits),
            y = raw.y.coerceIn(0, dimensions.heightGridUnits)
        )
    }

    /**
     * Shortest Euclidean distance (in grid units) from a world point to a wall segment.
     */
    fun distancePointToSegmentGridUnits(
        px: Double,
        py: Double,
        start: BlueprintGridPoint,
        end: BlueprintGridPoint
    ): Double {
        val dx = (end.x - start.x).toDouble()
        val dy = (end.y - start.y).toDouble()
        val lenSq = dx * dx + dy * dy
        if (lenSq <= LENGTH_EPSILON) {
            return hypot(px - start.x.toDouble(), py - start.y.toDouble())
        }
        val t = (((px - start.x) * dx + (py - start.y) * dy) / lenSq).coerceIn(0.0, 1.0)
        val projX = start.x + t * dx
        val projY = start.y + t * dy
        return hypot(px - projX, py - projY)
    }

    /**
     * Projects a world point onto a wall segment and returns the distance along the wall
     * from wall.start in inches, clamped to [0.0, wall.lengthInches].
     */
    fun projectPointOntoWallInches(
        worldX: Double,
        worldY: Double,
        wall: BlueprintWall
    ): Double = projectPointOntoWallInchesUnclamped(worldX, worldY, wall)
        .coerceIn(0.0, wall.lengthInches)

    /**
     * Projects a world point onto a wall's infinite line in inches measured from wall.start
     * toward wall.end without clamping to [0.0, wall.lengthInches], allowing drags outside
     * wall boundaries to be explicitly detected and rejected rather than silently clamped.
     */
    fun projectPointOntoWallInchesUnclamped(
        worldX: Double,
        worldY: Double,
        wall: BlueprintWall
    ): Double {
        val dx = (wall.end.x - wall.start.x).toDouble()
        val dy = (wall.end.y - wall.start.y).toDouble()
        val lenSq = dx * dx + dy * dy
        if (lenSq <= LENGTH_EPSILON) return 0.0
        val t = ((worldX - wall.start.x) * dx + (worldY - wall.start.y) * dy) / lenSq
        return t * wall.lengthInches
    }

    /**
     * Snaps an inch offset or delta deterministically to whole inches via floor(value + 0.5).
     */
    fun snapOffsetToWholeInches(rawInches: Double): Int {
        require(rawInches.isFinite()) { "Opening offset in inches must be finite." }
        return floor(rawInches + 0.5).toInt()
    }

    /**
     * Computes a whole-inch candidate offset along the owning wall preserving the user's
     * initial grab offset within the opening.
     */
    fun computeMovedOpeningOffsetInches(
        initialOffsetInches: Int,
        dragStartProjectionInches: Double,
        currentProjectionInches: Double
    ): Int = initialOffsetInches + snapOffsetToWholeInches(currentProjectionInches - dragStartProjectionInches)

    /**
     * Computes exact world-coordinate start and end points of an opening along its owning wall.
     */
    fun openingWorldEndpoints(
        wall: BlueprintWall,
        opening: BlueprintWallOpening
    ): Pair<Pair<Double, Double>, Pair<Double, Double>> {
        val totalInches = wall.lengthInches
        if (totalInches <= LENGTH_EPSILON) {
            val origin = wall.start.x.toDouble() to wall.start.y.toDouble()
            return origin to origin
        }
        val tStart = (opening.offsetInches / totalInches).coerceIn(0.0, 1.0)
        val tEnd = (opening.endOffsetInches / totalInches).coerceIn(0.0, 1.0)
        val dx = (wall.end.x - wall.start.x).toDouble()
        val dy = (wall.end.y - wall.start.y).toDouble()
        val p1 = (wall.start.x + dx * tStart) to (wall.start.y + dy * tStart)
        val p2 = (wall.start.x + dx * tEnd) to (wall.start.y + dy * tEnd)
        return p1 to p2
    }

    /**
     * Hit-tests openings first (smallest target) then walls within [maxDistanceGridUnits].
     */
    fun findNearestOpeningAtWorldPoint(
        worldX: Double,
        worldY: Double,
        blueprint: RoomBlueprint,
        maxDistanceGridUnits: Double
    ): BlueprintWallOpening? {
        var best: BlueprintWallOpening? = null
        var bestDist = maxDistanceGridUnits
        val wallsById = blueprint.walls.associateBy { it.id }
        for (opening in blueprint.openings) {
            val wall = wallsById[opening.wallId] ?: continue
            val (p1, p2) = openingWorldEndpoints(wall, opening)
            val dist = distancePointToDoubleSegment(worldX, worldY, p1.first, p1.second, p2.first, p2.second)
            if (dist <= bestDist) {
                bestDist = dist
                best = opening
            }
        }
        return best
    }

    /**
     * Returns true iff a pointer at (worldX, worldY) in Select mode should initiate dragging
     * the currently selected opening rather than panning the canvas.
     */
    fun canStartDraggingSelectedOpening(
        worldX: Double,
        worldY: Double,
        blueprint: RoomBlueprint,
        selectedOpeningId: String?,
        maxDistanceGridUnits: Double
    ): Boolean {
        if (selectedOpeningId == null) return false
        return findNearestOpeningAtWorldPoint(
            worldX = worldX,
            worldY = worldY,
            blueprint = blueprint,
            maxDistanceGridUnits = maxDistanceGridUnits
        )?.id == selectedOpeningId
    }

    fun findNearestWallAtWorldPoint(
        worldX: Double,
        worldY: Double,
        walls: List<BlueprintWall>,
        maxDistanceGridUnits: Double
    ): BlueprintWall? {
        var best: BlueprintWall? = null
        var bestDist = maxDistanceGridUnits
        for (wall in walls) {
            val dist = distancePointToSegmentGridUnits(worldX, worldY, wall.start, wall.end)
            if (dist <= bestDist) {
                bestDist = dist
                best = wall
            }
        }
        return best
    }

    fun findFurnitureAtWorldPoint(
        worldX: Double,
        worldY: Double,
        dimensions: BlueprintRoomDimensions,
        furniture: List<BlueprintFurnitureItem>
    ): BlueprintFurnitureItem? {
        val cell = worldToRoomTileCell(worldX, worldY, dimensions) ?: return null
        return furniture.firstOrNull { it.occupiesCell(cell.x, cell.y) }
    }

    private fun distancePointToDoubleSegment(
        px: Double,
        py: Double,
        x1: Double,
        y1: Double,
        x2: Double,
        y2: Double
    ): Double {
        val dx = x2 - x1
        val dy = y2 - y1
        val lenSq = dx * dx + dy * dy
        if (lenSq <= LENGTH_EPSILON) return hypot(px - x1, py - y1)
        val t = (((px - x1) * dx + (py - y1) * dy) / lenSq).coerceIn(0.0, 1.0)
        return hypot(px - (x1 + t * dx), py - (y1 + t * dy))
    }

    // -------------------------------------------------------------------------
    // EXACT INTEGER SEGMENT TOPOLOGY & CONNECTIVITY
    // -------------------------------------------------------------------------

    fun isPointWithinBounds(point: BlueprintGridPoint, dimensions: BlueprintRoomDimensions): Boolean =
        point.x in 0..dimensions.widthGridUnits && point.y in 0..dimensions.heightGridUnits

    fun isCellWithinBounds(cell: BlueprintGridPoint, dimensions: BlueprintRoomDimensions): Boolean =
        cell.x in 0 until dimensions.widthGridUnits && cell.y in 0 until dimensions.heightGridUnits

    fun normalizeFurnitureCells(cells: Collection<BlueprintGridPoint>): List<BlueprintGridPoint> =
        cells.distinct().sortedWith(compareBy({ it.y }, { it.x }))

    /**
     * Returns true iff [cells] is non-empty and every distinct tile cell forms a single
     * 4-neighbor (shared-edge) connected component. Corner-only diagonal adjacency is NOT connected.
     */
    fun areFurnitureCellsEdgeConnected(cells: Collection<BlueprintGridPoint>): Boolean {
        val cellSet = cells.toSet()
        if (cellSet.isEmpty()) return false
        if (cellSet.size == 1) return true

        val visited = HashSet<BlueprintGridPoint>(cellSet.size)
        val queue = ArrayDeque<BlueprintGridPoint>()
        val start = cellSet.first()
        visited.add(start)
        queue.add(start)

        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            val neighbors = arrayOf(
                BlueprintGridPoint(current.x + 1, current.y),
                BlueprintGridPoint(current.x - 1, current.y),
                BlueprintGridPoint(current.x, current.y + 1),
                BlueprintGridPoint(current.x, current.y - 1)
            )
            for (next in neighbors) {
                if (next in cellSet && visited.add(next)) {
                    queue.add(next)
                }
            }
        }
        return visited.size == cellSet.size
    }

    /**
     * Exact 64-bit integer rational Liang-Barsky check returning true iff the wall segment
     * intersects the OPEN interior `(cellX, cellX + 1) × (cellY, cellY + 1)` of tile `(cellX, cellY)`.
     *
     * Flush contact along tile edges or corners (including all axis-aligned horizontal/vertical walls)
     * returns false.
     */
    fun wallSegmentCrossesCellInterior(
        start: BlueprintGridPoint,
        end: BlueprintGridPoint,
        cellX: Int,
        cellY: Int
    ): Boolean {
        val dx = (end.x - start.x).toLong()
        val dy = (end.y - start.y).toLong()
        // Integer horizontal or vertical walls lie strictly on integer grid lines x = k or y = m
        // and therefore can never intersect the open tile interior (cellX, cellX + 1) x (cellY, cellY + 1).
        if (dx == 0L || dy == 0L) return false

        val (txMinNum, txMinDen, txMaxNum, txMaxDen) = orderedOpenSlabInterval(
            startCoord = start.x.toLong(),
            delta = dx,
            boxMin = cellX.toLong(),
            boxMax = cellX.toLong() + 1L
        )
        val (tyMinNum, tyMinDen, tyMaxNum, tyMaxDen) = orderedOpenSlabInterval(
            startCoord = start.y.toLong(),
            delta = dy,
            boxMin = cellY.toLong(),
            boxMax = cellY.toLong() + 1L
        )

        var lowerNum = 0L
        var lowerDen = 1L
        if (compareRationals(txMinNum, txMinDen, lowerNum, lowerDen) > 0) {
            lowerNum = txMinNum
            lowerDen = txMinDen
        }
        if (compareRationals(tyMinNum, tyMinDen, lowerNum, lowerDen) > 0) {
            lowerNum = tyMinNum
            lowerDen = tyMinDen
        }

        var upperNum = 1L
        var upperDen = 1L
        if (compareRationals(txMaxNum, txMaxDen, upperNum, upperDen) < 0) {
            upperNum = txMaxNum
            upperDen = txMaxDen
        }
        if (compareRationals(tyMaxNum, tyMaxDen, upperNum, upperDen) < 0) {
            upperNum = tyMaxNum
            upperDen = tyMaxDen
        }

        // Strict inequality guarantees edge/corner grazing (lower == upper) returns false
        return compareRationals(lowerNum, lowerDen, upperNum, upperDen) < 0
    }

    fun wallCrossesCellInterior(wall: BlueprintWall, cellX: Int, cellY: Int): Boolean =
        wallSegmentCrossesCellInterior(wall.start, wall.end, cellX, cellY)

    private data class RationalInterval(
        val minNum: Long,
        val minDen: Long,
        val maxNum: Long,
        val maxDen: Long
    )

    private fun orderedOpenSlabInterval(
        startCoord: Long,
        delta: Long,
        boxMin: Long,
        boxMax: Long
    ): RationalInterval {
        val lo = boxMin - startCoord
        val hi = boxMax - startCoord
        return if (delta > 0L) {
            RationalInterval(minNum = lo, minDen = delta, maxNum = hi, maxDen = delta)
        } else {
            val posDen = -delta
            RationalInterval(minNum = -hi, minDen = posDen, maxNum = -lo, maxDen = posDen)
        }
    }

    private fun compareRationals(n1: Long, d1: Long, n2: Long, d2: Long): Int {
        // Denominators d1, d2 are strictly positive and bounded by room dimensions (<= 200),
        // so cross-products fit cleanly inside signed 64-bit Long without overflow.
        return (n1 * d2).compareTo(n2 * d1)
    }

    fun isSameUndirectedSegment(
        a1: BlueprintGridPoint,
        a2: BlueprintGridPoint,
        b1: BlueprintGridPoint,
        b2: BlueprintGridPoint
    ): Boolean = (a1 == b1 && a2 == b2) || (a1 == b2 && a2 == b1)

    /**
     * Exact endpoint connectivity: two walls are connected iff they share an exact integer endpoint.
     */
    fun areWallsConnected(a: BlueprintWall, b: BlueprintWall): Boolean {
        if (a.id == b.id) return false
        return a.start == b.start || a.start == b.end || a.end == b.start || a.end == b.end
    }

    fun findConnectedWalls(wall: BlueprintWall, allWalls: List<BlueprintWall>): List<BlueprintWall> =
        allWalls.filter { areWallsConnected(wall, it) }

    /**
     * Exact 64-bit integer classification of two non-zero segments:
     * distinguishes duplicates, collinear overlaps, valid shared endpoints,
     * crossings / mid-wall T-touches, and disjoint segments without float error.
     */
    fun classifySegmentRelation(
        a1: BlueprintGridPoint,
        a2: BlueprintGridPoint,
        b1: BlueprintGridPoint,
        b2: BlueprintGridPoint
    ): BlueprintSegmentRelation {
        if (isSameUndirectedSegment(a1, a2, b1, b2)) {
            return BlueprintSegmentRelation.DUPLICATE
        }

        val d1 = cross(a1, a2, b1)
        val d2 = cross(a1, a2, b2)
        val d3 = cross(b1, b2, a1)
        val d4 = cross(b1, b2, a2)

        // Collinear case
        if (d1 == 0L && d2 == 0L) {
            val useX = a1.x != a2.x
            val aMin = if (useX) min(a1.x, a2.x) else min(a1.y, a2.y)
            val aMax = if (useX) max(a1.x, a2.x) else max(a1.y, a2.y)
            val bMin = if (useX) min(b1.x, b2.x) else min(b1.y, b2.y)
            val bMax = if (useX) max(b1.x, b2.x) else max(b1.y, b2.y)
            val overlap = min(aMax, bMax) - max(aMin, bMin)
            return when {
                overlap > 0 -> BlueprintSegmentRelation.COLLINEAR_OVERLAPPING
                overlap == 0 -> BlueprintSegmentRelation.SHARED_ENDPOINT_ONLY
                else -> BlueprintSegmentRelation.DISJOINT
            }
        }

        // Non-collinear shared endpoint: segments meet cleanly at a corner/junction
        if (a1 == b1 || a1 == b2 || a2 == b1 || a2 == b2) {
            return BlueprintSegmentRelation.SHARED_ENDPOINT_ONLY
        }

        // Proper X-crossing
        val abStraddles = (d1 > 0L && d2 < 0L) || (d1 < 0L && d2 > 0L)
        val cdStraddles = (d3 > 0L && d4 < 0L) || (d3 < 0L && d4 > 0L)
        if (abStraddles && cdStraddles) {
            return BlueprintSegmentRelation.CROSSING_OR_INTERIOR_TOUCH
        }

        // Mid-wall T-intersection (one endpoint lies strictly inside the other segment)
        if ((d1 == 0L && isPointInBoundingBox(b1, a1, a2)) ||
            (d2 == 0L && isPointInBoundingBox(b2, a1, a2)) ||
            (d3 == 0L && isPointInBoundingBox(a1, b1, b2)) ||
            (d4 == 0L && isPointInBoundingBox(a2, b1, b2))
        ) {
            return BlueprintSegmentRelation.CROSSING_OR_INTERIOR_TOUCH
        }

        return BlueprintSegmentRelation.DISJOINT
    }

    private fun cross(o: BlueprintGridPoint, a: BlueprintGridPoint, b: BlueprintGridPoint): Long {
        val ax = (a.x - o.x).toLong()
        val ay = (a.y - o.y).toLong()
        val bx = (b.x - o.x).toLong()
        val by = (b.y - o.y).toLong()
        return ax * by - ay * bx
    }

    private fun isPointInBoundingBox(
        p: BlueprintGridPoint,
        s1: BlueprintGridPoint,
        s2: BlueprintGridPoint
    ): Boolean = p.x in min(s1.x, s2.x)..max(s1.x, s2.x) &&
        p.y in min(s1.y, s2.y)..max(s1.y, s2.y)

    // -------------------------------------------------------------------------
    // DOMAIN VALIDATION RULES
    // -------------------------------------------------------------------------

    fun validateDimensions(widthGridUnits: Int, heightGridUnits: Int): BlueprintValidationResult {
        val minDim = BlueprintCoordinateConvention.MIN_ROOM_DIMENSION_GRID_UNITS
        val maxDim = BlueprintCoordinateConvention.MAX_ROOM_DIMENSION_GRID_UNITS
        if (widthGridUnits !in minDim..maxDim || heightGridUnits !in minDim..maxDim) {
            return BlueprintValidationResult.Invalid(
                code = BlueprintValidationErrorCode.INVALID_DIMENSIONS,
                message = "Room dimensions must be whole grid units between $minDim and $maxDim ft."
            )
        }
        return BlueprintValidationResult.Valid
    }

    fun validateDimensionChange(
        newWidthGridUnits: Int,
        newHeightGridUnits: Int,
        existingWalls: List<BlueprintWall>,
        existingOpenings: List<BlueprintWallOpening>,
        existingFurniture: List<BlueprintFurnitureItem> = emptyList()
    ): BlueprintValidationResult {
        val basic = validateDimensions(newWidthGridUnits, newHeightGridUnits)
        if (!basic.isValid) return basic

        val candidateDims = BlueprintRoomDimensions(newWidthGridUnits, newHeightGridUnits)
        val blockedWalls = existingWalls.filter { wall ->
            !isPointWithinBounds(wall.start, candidateDims) || !isPointWithinBounds(wall.end, candidateDims)
        }
        if (blockedWalls.isNotEmpty()) {
            val blockedWallIds = blockedWalls.map { it.id }.toSet()
            val blockedOpeningCount = existingOpenings.count { it.wallId in blockedWallIds }
            val minRequiredWidth = existingWalls.maxOf { max(it.start.x, it.end.x) }
            val minRequiredHeight = existingWalls.maxOf { max(it.start.y, it.end.y) }
            val openingSuffix = if (blockedOpeningCount > 0) {
                " and $blockedOpeningCount attached opening(s)"
            } else {
                ""
            }
            return BlueprintValidationResult.Invalid(
                code = BlueprintValidationErrorCode.DIMENSION_REDUCTION_BLOCKED,
                message = "Cannot resize room to ${newWidthGridUnits}×${newHeightGridUnits} ft: " +
                    "${blockedWalls.size} wall(s)$openingSuffix would fall outside the boundary " +
                    "(minimum required: ${minRequiredWidth}×${minRequiredHeight} ft). Edit or remove them first."
            )
        }

        val blockedFurniture = existingFurniture.filter { item ->
            item.cells.any { !isCellWithinBounds(it, candidateDims) }
        }
        if (blockedFurniture.isNotEmpty()) {
            val minRequiredWidth = existingFurniture.flatMap { it.cells }.maxOf { it.x + 1 }
            val minRequiredHeight = existingFurniture.flatMap { it.cells }.maxOf { it.y + 1 }
            return BlueprintValidationResult.Invalid(
                code = BlueprintValidationErrorCode.DIMENSION_REDUCTION_BLOCKED,
                message = "Cannot resize room to ${newWidthGridUnits}×${newHeightGridUnits} ft: " +
                    "${blockedFurniture.size} placed furniture item(s) would fall outside the boundary " +
                    "(minimum required: ${minRequiredWidth}×${minRequiredHeight} ft). Move or remove them first."
            )
        }
        return BlueprintValidationResult.Valid
    }

    fun validateWall(
        start: BlueprintGridPoint,
        end: BlueprintGridPoint,
        thicknessInches: Double,
        dimensions: BlueprintRoomDimensions,
        existingWalls: List<BlueprintWall>,
        ignoreWallId: String? = null,
        existingOpeningsOnWall: List<BlueprintWallOpening> = emptyList(),
        existingFurniture: List<BlueprintFurnitureItem> = emptyList()
    ): BlueprintValidationResult {
        if (!thicknessInches.isFinite() ||
            thicknessInches < BlueprintCoordinateConvention.MIN_WALL_THICKNESS_INCHES ||
            thicknessInches > BlueprintCoordinateConvention.MAX_WALL_THICKNESS_INCHES
        ) {
            return BlueprintValidationResult.Invalid(
                code = BlueprintValidationErrorCode.INVALID_WALL_THICKNESS,
                message = "Wall thickness must be between ${BlueprintCoordinateConvention.MIN_WALL_THICKNESS_INCHES.toInt()} and " +
                    "${BlueprintCoordinateConvention.MAX_WALL_THICKNESS_INCHES.toInt()} inches."
            )
        }

        if (start == end) {
            return BlueprintValidationResult.Invalid(
                code = BlueprintValidationErrorCode.ZERO_LENGTH_WALL,
                message = "Wall endpoints cannot be identical; draw a wall of at least 1 grid unit."
            )
        }

        if (!isPointWithinBounds(start, dimensions) || !isPointWithinBounds(end, dimensions)) {
            return BlueprintValidationResult.Invalid(
                code = BlueprintValidationErrorCode.OUT_OF_BOUNDS,
                message = "Wall endpoints must stay within room bounds (0..${dimensions.widthGridUnits} ft × 0..${dimensions.heightGridUnits} ft)."
            )
        }

        for (other in existingWalls) {
            if (other.id == ignoreWallId) continue
            when (classifySegmentRelation(start, end, other.start, other.end)) {
                BlueprintSegmentRelation.DUPLICATE -> {
                    return BlueprintValidationResult.Invalid(
                        code = BlueprintValidationErrorCode.DUPLICATE_WALL,
                        message = "A wall already exists between (${start.x}, ${start.y}) and (${end.x}, ${end.y})."
                    )
                }
                BlueprintSegmentRelation.COLLINEAR_OVERLAPPING -> {
                    return BlueprintValidationResult.Invalid(
                        code = BlueprintValidationErrorCode.OVERLAPPING_WALL,
                        message = "Wall overlaps an existing wall from (${other.start.x}, ${other.start.y}) to (${other.end.x}, ${other.end.y})."
                    )
                }
                BlueprintSegmentRelation.CROSSING_OR_INTERIOR_TOUCH -> {
                    return BlueprintValidationResult.Invalid(
                        code = BlueprintValidationErrorCode.CROSSING_WALL,
                        message = "Walls may only meet at shared grid endpoints; crossing or mid-wall intersections are not supported."
                    )
                }
                BlueprintSegmentRelation.SHARED_ENDPOINT_ONLY,
                BlueprintSegmentRelation.DISJOINT -> Unit
            }
        }

        if (existingOpeningsOnWall.isNotEmpty()) {
            val newMaxLengthInches = maxUsableWallLengthInches(start, end)
            val invalidOpenings = existingOpeningsOnWall.filter { opening ->
                opening.offsetInches < 0 || opening.endOffsetInches > newMaxLengthInches
            }
            if (invalidOpenings.isNotEmpty()) {
                val first = invalidOpenings.first()
                return BlueprintValidationResult.Invalid(
                    code = BlueprintValidationErrorCode.WALL_EDIT_INVALIDATES_OPENINGS,
                    message = "Cannot resize wall to ${formatInchesReadable(newMaxLengthInches)}: " +
                        "${first.type.displayLabel} (offset ${first.offsetInches} in, width ${first.widthInches} in) " +
                        "no longer fits. Move, resize, or delete the opening first."
                )
            }
        }

        for (item in existingFurniture) {
            for (cell in item.cells) {
                if (wallSegmentCrossesCellInterior(start, end, cell.x, cell.y)) {
                    return BlueprintValidationResult.Invalid(
                        code = BlueprintValidationErrorCode.WALL_CROSSES_FURNITURE,
                        message = "Wall cannot cross through existing ${item.category.displayLabel.lowercase()} at tile (${cell.x}, ${cell.y}). Move or edit the furniture first."
                    )
                }
            }
        }

        return BlueprintValidationResult.Valid
    }

    fun validateFurniture(
        category: BlueprintFurnitureCategory,
        cells: List<BlueprintGridPoint>,
        dimensions: BlueprintRoomDimensions,
        existingWalls: List<BlueprintWall>,
        existingFurniture: List<BlueprintFurnitureItem>,
        ignoreFurnitureId: String? = null
    ): BlueprintValidationResult {
        if (cells.isEmpty()) {
            return BlueprintValidationResult.Invalid(
                code = BlueprintValidationErrorCode.INVALID_FURNITURE_FOOTPRINT,
                message = "Select at least ${category.minTileCount} tile(s) for ${category.displayLabel}."
            )
        }

        val uniqueCells = cells.distinct()
        if (uniqueCells.size != cells.size) {
            return BlueprintValidationResult.Invalid(
                code = BlueprintValidationErrorCode.INVALID_FURNITURE_FOOTPRINT,
                message = "${category.displayLabel} footprint contains duplicate tiles."
            )
        }

        val outOfBoundsCell = uniqueCells.firstOrNull { !isCellWithinBounds(it, dimensions) }
        if (outOfBoundsCell != null) {
            return BlueprintValidationResult.Invalid(
                code = BlueprintValidationErrorCode.OUT_OF_BOUNDS,
                message = "${category.displayLabel} tile (${outOfBoundsCell.x}, ${outOfBoundsCell.y}) is outside room bounds (0..${dimensions.widthGridUnits - 1} × 0..${dimensions.heightGridUnits - 1})."
            )
        }

        if (category.isSingleTileFixed && uniqueCells.size != 1) {
            return BlueprintValidationResult.Invalid(
                code = BlueprintValidationErrorCode.INVALID_FURNITURE_FOOTPRINT,
                message = "${category.displayLabel} has a fixed 1×1 tile footprint."
            )
        }

        if (uniqueCells.size < category.minTileCount) {
            return BlueprintValidationResult.Invalid(
                code = BlueprintValidationErrorCode.INVALID_FURNITURE_FOOTPRINT,
                message = "${category.displayLabel} requires at least ${category.minTileCount} connected tiles."
            )
        }

        val maxTiles = category.maxTileCount
        if (maxTiles != null && uniqueCells.size > maxTiles) {
            return BlueprintValidationResult.Invalid(
                code = BlueprintValidationErrorCode.INVALID_FURNITURE_FOOTPRINT,
                message = "${category.displayLabel} cannot exceed $maxTiles tile(s)."
            )
        }

        if (!areFurnitureCellsEdgeConnected(uniqueCells)) {
            return BlueprintValidationResult.Invalid(
                code = BlueprintValidationErrorCode.DISCONNECTED_FURNITURE,
                message = "${category.displayLabel} tiles must be connected edge-to-edge (diagonal corner contact is not connected)."
            )
        }

        val cellSet = uniqueCells.toSet()
        for (other in existingFurniture) {
            if (other.id == ignoreFurnitureId) continue
            val conflictCell = other.cells.firstOrNull { it in cellSet }
            if (conflictCell != null) {
                return BlueprintValidationResult.Invalid(
                    code = BlueprintValidationErrorCode.OVERLAPPING_FURNITURE,
                    message = "${category.displayLabel} overlaps existing ${other.category.displayLabel.lowercase()} at tile (${conflictCell.x}, ${conflictCell.y})."
                )
            }
        }

        for (wall in existingWalls) {
            val crossingCell = uniqueCells.firstOrNull { wallCrossesCellInterior(wall, it.x, it.y) }
            if (crossingCell != null) {
                return BlueprintValidationResult.Invalid(
                    code = BlueprintValidationErrorCode.FURNITURE_CROSSES_WALL,
                    message = "${category.displayLabel} cannot cross wall interior at tile (${crossingCell.x}, ${crossingCell.y})."
                )
            }
        }

        return BlueprintValidationResult.Valid
    }

    fun validateOpening(
        wall: BlueprintWall,
        openingType: BlueprintOpeningType,
        offsetInches: Int,
        widthInches: Int,
        existingOpeningsOnWall: List<BlueprintWallOpening>,
        ignoreOpeningId: String? = null
    ): BlueprintValidationResult {
        val minWidth = BlueprintCoordinateConvention.MIN_OPENING_WIDTH_INCHES
        val maxLen = maxUsableWallLengthInches(wall.start, wall.end)

        if (widthInches < minWidth) {
            return BlueprintValidationResult.Invalid(
                code = BlueprintValidationErrorCode.INVALID_OPENING_BOUNDS,
                message = "${openingType.displayLabel} width must be at least $minWidth inches."
            )
        }
        if (offsetInches < 0) {
            return BlueprintValidationResult.Invalid(
                code = BlueprintValidationErrorCode.INVALID_OPENING_BOUNDS,
                message = "${openingType.displayLabel} offset must be 0 inches or greater."
            )
        }
        if (widthInches > maxLen) {
            return BlueprintValidationResult.Invalid(
                code = BlueprintValidationErrorCode.INVALID_OPENING_BOUNDS,
                message = "${openingType.displayLabel} width ($widthInches in) exceeds wall length ($maxLen in)."
            )
        }
        val candidateStart = offsetInches.toLong()
        val candidateEnd = offsetInches.toLong() + widthInches.toLong()
        if (candidateEnd > maxLen.toLong()) {
            return BlueprintValidationResult.Invalid(
                code = BlueprintValidationErrorCode.INVALID_OPENING_BOUNDS,
                message = "${openingType.displayLabel} extends past the end of the wall " +
                    "(offset $offsetInches in + width $widthInches in > wall length $maxLen in)."
            )
        }

        for (other in existingOpeningsOnWall) {
            if (other.id == ignoreOpeningId) continue
            val otherStart = other.offsetInches.toLong()
            val otherEnd = other.offsetInches.toLong() + other.widthInches.toLong()
            if (candidateStart < otherEnd && otherStart < candidateEnd) {
                return BlueprintValidationResult.Invalid(
                    code = BlueprintValidationErrorCode.OVERLAPPING_OPENING,
                    message = "${openingType.displayLabel} overlaps an existing ${other.type.displayLabel.lowercase()} " +
                        "($otherStart..$otherEnd in) on this wall."
                )
            }
        }

        return BlueprintValidationResult.Valid
    }

    /**
     * Validates resizing or placing an opening using 12-inch (1-tile) width increments while
     * preserving all minimum width, wall boundary, and sibling non-overlap checks.
     */
    fun validateOpeningResize(
        wall: BlueprintWall,
        openingType: BlueprintOpeningType,
        offsetInches: Int,
        newWidthInches: Int,
        existingOpeningsOnWall: List<BlueprintWallOpening>,
        ignoreOpeningId: String? = null
    ): BlueprintValidationResult {
        val minWidth = BlueprintCoordinateConvention.MIN_OPENING_WIDTH_INCHES
        val increment = BlueprintCoordinateConvention.OPENING_WIDTH_INCREMENT_INCHES
        if (newWidthInches < minWidth) {
            return BlueprintValidationResult.Invalid(
                code = BlueprintValidationErrorCode.INVALID_OPENING_BOUNDS,
                message = "${openingType.displayLabel} width must be at least $minWidth inches (1 tile)."
            )
        }
        if (newWidthInches % increment != 0) {
            return BlueprintValidationResult.Invalid(
                code = BlueprintValidationErrorCode.INVALID_OPENING_BOUNDS,
                message = "${openingType.displayLabel} width must be in $increment-inch (1-tile) increments."
            )
        }
        return validateOpening(
            wall = wall,
            openingType = openingType,
            offsetInches = offsetInches,
            widthInches = newWidthInches,
            existingOpeningsOnWall = existingOpeningsOnWall,
            ignoreOpeningId = ignoreOpeningId
        )
    }

    /**
     * Validates moving an existing Door or Window to [newOffsetInches] along its owning [wall]
     * while preserving its width, type, and attachment to [wall].
     */
    fun validateOpeningMove(
        wall: BlueprintWall,
        opening: BlueprintWallOpening,
        newOffsetInches: Int,
        existingOpeningsOnWall: List<BlueprintWallOpening>
    ): BlueprintValidationResult {
        if (opening.wallId != wall.id) {
            return BlueprintValidationResult.Invalid(
                code = BlueprintValidationErrorCode.WALL_NOT_FOUND,
                message = "${opening.type.displayLabel} can only be moved along its owning wall."
            )
        }
        return validateOpening(
            wall = wall,
            openingType = opening.type,
            offsetInches = newOffsetInches,
            widthInches = opening.widthInches,
            existingOpeningsOnWall = existingOpeningsOnWall,
            ignoreOpeningId = opening.id
        )
    }

    /**
     * Finds the closest valid integer-inch offset along [wall] near [preferredCenterInches]
     * where an opening of [widthInches] fits without exceeding wall bounds or overlapping siblings.
     * Returns null if no valid placement exists on this wall.
     */
    fun findBestOpeningOffsetInches(
        wall: BlueprintWall,
        openingType: BlueprintOpeningType,
        widthInches: Int,
        existingOpeningsOnWall: List<BlueprintWallOpening>,
        preferredCenterInches: Double
    ): Int? {
        val maxLen = maxUsableWallLengthInches(wall.start, wall.end)
        if (widthInches < BlueprintCoordinateConvention.MIN_OPENING_WIDTH_INCHES || widthInches > maxLen) {
            return null
        }
        val maxOffset = maxLen - widthInches
        val desiredOffset = floor(preferredCenterInches - (widthInches / 2.0) + 0.5)
            .toInt()
            .coerceIn(0, maxOffset)

        if (validateOpening(wall, openingType, desiredOffset, widthInches, existingOpeningsOnWall).isValid) {
            return desiredOffset
        }

        // Search outward from desiredOffset in 1-inch steps for nearest valid non-overlapping slot
        for (delta in 1..maxOffset) {
            val left = desiredOffset - delta
            if (left >= 0 && validateOpening(wall, openingType, left, widthInches, existingOpeningsOnWall).isValid) {
                return left
            }
            val right = desiredOffset + delta
            if (right <= maxOffset && validateOpening(wall, openingType, right, widthInches, existingOpeningsOnWall).isValid) {
                return right
            }
        }
        return null
    }
}
