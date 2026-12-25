package com.example.data.memorypalace

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Pure, renderer-independent composer for **Area 3D** overview scenes.
 *
 * Strictly adheres to Memory Palace architectural boundaries:
 * - Zero writes to Room DB; unplaced buildings (`localXInches == null || localYInches == null`) are
 *   never silently positioned or saved. When [includeUnplacedPreview] is `true`, temporary
 *   preview prisms are rendered clearly badged `isTemporaryPreview = true` and never persisted.
 * - Renders Building footprints/volumes + Area Points + Area Paths + optional live Draw-Path preview.
 * - No furniture interior detail, no decorative trees/landscaping/fake roads, no GPS dependency.
 */
object Area3dSceneBuilder {

    fun buildAreaScene(
        areaNode: MemoryPalaceAreaNode,
        blueprintsByRoomId: Map<String, RoomBlueprint>,
        points: List<AreaPoint> = emptyList(),
        paths: List<AreaPath> = emptyList(),
        includeUnplacedPreview: Boolean = false,
        draftPathVerticesInches: List<MemoryPalaceLocalPlacement2D> = emptyList()
    ): Area3dScene {
        val opaque = Hierarchy3dGeometryBuilder()
        val translucent = Hierarchy3dGeometryBuilder()
        val lines = Hierarchy3dGeometryBuilder()
        val anchors = mutableListOf<Hierarchy3dLabelAnchor>()

        val renderedBuildings = mutableListOf<Area3dBuildingFootprint>()
        val unplacedBuildings = mutableListOf<Area3dUnplacedBuildingInfo>()
        val previewQueue = mutableListOf<MemoryPalaceBuildingNode>()

        var contentMinX = Float.POSITIVE_INFINITY
        var contentMaxX = Float.NEGATIVE_INFINITY
        var contentMinZ = Float.POSITIVE_INFINITY
        var contentMaxZ = Float.NEGATIVE_INFINITY
        var contentMaxY = 6.0f

        fun expandContent(x: Float, z: Float, y: Float = 0f) {
            if (!x.isFinite() || !z.isFinite() || !y.isFinite()) return
            contentMinX = min(contentMinX, x)
            contentMaxX = max(contentMaxX, x)
            contentMinZ = min(contentMinZ, z)
            contentMaxZ = max(contentMaxZ, z)
            contentMaxY = max(contentMaxY, y)
        }

        val orderedBuildings = areaNode.buildings.sortedWith(
            compareBy({ it.building.sortOrder }, { it.building.name.lowercase() }, { it.building.id })
        )

        for (bNode in orderedBuildings) {
            val b = bNode.building
            val bxIn = b.localXInches
            val byIn = b.localYInches
            val rotDeg = b.rotationDegrees
            val envelope = Building3dSceneBuilder.deriveBuildingEnvelope(bNode, blueprintsByRoomId)

            val floorCount = bNode.floors.size
            val roomCount = bNode.floors.sumOf { it.rooms.size }

            if (bxIn != null && byIn != null && bxIn.isFinite() && byIn.isFinite() && rotDeg.isFinite()) {
                val ox = (bxIn / Hierarchy3dDisplayDefaults.INCHES_PER_FOOT).toFloat()
                val oz = (byIn / Hierarchy3dDisplayDefaults.INCHES_PER_FOOT).toFloat()
                val lMinX = envelope?.minXFeet ?: 0f
                val lMaxX = envelope?.maxXFeet ?: Hierarchy3dDisplayDefaults.DEFAULT_SCHEMATIC_WIDTH_FEET
                val lMinZ = envelope?.minZFeet ?: 0f
                val lMaxZ = envelope?.maxZFeet ?: Hierarchy3dDisplayDefaults.DEFAULT_SCHEMATIC_DEPTH_FEET
                val maxH = envelope?.let { (it.maxYFeet - it.minYFeet).coerceAtLeast(Room3dDisplayDefaults.WALL_HEIGHT_FEET) }
                    ?: Room3dDisplayDefaults.WALL_HEIGHT_FEET

                val fp = Area3dBuildingFootprint(
                    building = b,
                    floorCount = floorCount,
                    roomCount = roomCount,
                    isPlacedInArea = true,
                    isTemporaryPreview = false,
                    isSchematicGeometry = envelope == null || envelope.hasSchematicGeometry,
                    hasEstimatedElevation = envelope == null || envelope.hasEstimatedElevation,
                    originXFeet = ox,
                    originZFeet = oz,
                    localMinXFeet = lMinX,
                    localMaxXFeet = lMaxX,
                    localMinZFeet = lMinZ,
                    localMaxZFeet = lMaxZ,
                    minYFeet = 0f,
                    maxYFeet = maxH,
                    rotationDegrees = rotDeg.toFloat()
                )
                renderedBuildings.add(fp)
                addBuildingFootprintGeometry(
                    fp = fp,
                    opaque = opaque,
                    translucent = translucent,
                    lines = lines,
                    anchors = anchors,
                    expand = { x, z, y -> expandContent(x, z, y) }
                )
            } else {
                unplacedBuildings.add(
                    Area3dUnplacedBuildingInfo(
                        building = b,
                        floorCount = floorCount,
                        roomCount = roomCount
                    )
                )
                if (includeUnplacedPreview) {
                    previewQueue.add(bNode)
                }
            }
        }

        // Include points & paths in content bounds before placing any optional non-persisted preview buildings
        for (pt in points) {
            val wx = (pt.localXInches / Hierarchy3dDisplayDefaults.INCHES_PER_FOOT).toFloat()
            val wz = (pt.localYInches / Hierarchy3dDisplayDefaults.INCHES_PER_FOOT).toFloat()
            expandContent(wx - 2f, wz - 2f, Hierarchy3dDisplayDefaults.AREA_POINT_BEACON_HEIGHT_FEET)
            expandContent(wx + 2f, wz + 2f, Hierarchy3dDisplayDefaults.AREA_POINT_BEACON_HEIGHT_FEET)
        }
        for (path in paths) {
            for (v in path.vertices) {
                val wx = (v.localXInches / Hierarchy3dDisplayDefaults.INCHES_PER_FOOT).toFloat()
                val wz = (v.localYInches / Hierarchy3dDisplayDefaults.INCHES_PER_FOOT).toFloat()
                expandContent(wx - 2f, wz - 2f, 1.5f)
                expandContent(wx + 2f, wz + 2f, 1.5f)
            }
        }
        for (dv in draftPathVerticesInches) {
            val wx = (dv.xInches / Hierarchy3dDisplayDefaults.INCHES_PER_FOOT).toFloat()
            val wz = (dv.yInches / Hierarchy3dDisplayDefaults.INCHES_PER_FOOT).toFloat()
            expandContent(wx, wz, 1.5f)
        }

        // Optional non-persisted preview layout for unplaced buildings (placed neatly alongside placed bounds)
        if (previewQueue.isNotEmpty()) {
            var cursorX = if (contentMaxX.isFinite()) contentMaxX + 8.0f else -((previewQueue.size * 18.0f) * 0.5f)
            val previewZ = if (contentMinZ.isFinite()) contentMinZ else 0f
            for (bNode in previewQueue) {
                val b = bNode.building
                val envelope = Building3dSceneBuilder.deriveBuildingEnvelope(bNode, blueprintsByRoomId)
                val lMinX = envelope?.minXFeet ?: 0f
                val lMaxX = envelope?.maxXFeet ?: Hierarchy3dDisplayDefaults.DEFAULT_SCHEMATIC_WIDTH_FEET
                val lMinZ = envelope?.minZFeet ?: 0f
                val lMaxZ = envelope?.maxZFeet ?: Hierarchy3dDisplayDefaults.DEFAULT_SCHEMATIC_DEPTH_FEET
                val maxH = envelope?.let { (it.maxYFeet - it.minYFeet).coerceAtLeast(Room3dDisplayDefaults.WALL_HEIGHT_FEET) }
                    ?: Room3dDisplayDefaults.WALL_HEIGHT_FEET
                val width = (lMaxX - lMinX).coerceAtLeast(8f)

                val fp = Area3dBuildingFootprint(
                    building = b,
                    floorCount = bNode.floors.size,
                    roomCount = bNode.floors.sumOf { it.rooms.size },
                    isPlacedInArea = false,
                    isTemporaryPreview = true,
                    isSchematicGeometry = envelope == null || envelope.hasSchematicGeometry,
                    hasEstimatedElevation = envelope == null || envelope.hasEstimatedElevation,
                    originXFeet = cursorX - lMinX,
                    originZFeet = previewZ - lMinZ,
                    localMinXFeet = lMinX,
                    localMaxXFeet = lMaxX,
                    localMinZFeet = lMinZ,
                    localMaxZFeet = lMaxZ,
                    minYFeet = 0f,
                    maxYFeet = maxH,
                    rotationDegrees = 0f
                )
                renderedBuildings.add(fp)
                addBuildingFootprintGeometry(
                    fp = fp,
                    opaque = opaque,
                    translucent = translucent,
                    lines = lines,
                    anchors = anchors,
                    expand = { x, z, y -> expandContent(x, z, y) }
                )
                cursorX += width + 6.0f
            }
        }

        // Compute flat Area ground surface & grid covering all content + origin fallback
        val halfSpan = Hierarchy3dDisplayDefaults.AREA_MIN_GROUND_HALF_SPAN_FEET
        val pad = Hierarchy3dDisplayDefaults.AREA_GROUND_PADDING_FEET
        val gMinX = min(-halfSpan, if (contentMinX.isFinite()) floor((contentMinX - pad) / 5f) * 5f else -halfSpan)
        val gMaxX = max(halfSpan, if (contentMaxX.isFinite()) ceil((contentMaxX + pad) / 5f) * 5f else halfSpan)
        val gMinZ = min(-halfSpan, if (contentMinZ.isFinite()) floor((contentMinZ - pad) / 5f) * 5f else -halfSpan)
        val gMaxZ = max(halfSpan, if (contentMaxZ.isFinite()) ceil((contentMaxZ + pad) / 5f) * 5f else halfSpan)

        opaque.addGroundQuad(
            minX = gMinX,
            maxX = gMaxX,
            minZ = gMinZ,
            maxZ = gMaxZ,
            y = -0.02f,
            color = Hierarchy3dDisplayDefaults.GROUND_FILL_COLOR
        )
        addAreaGridLines(lines, gMinX, gMaxX, gMinZ, gMaxZ)

        // Render Area Paths (distinct extruded ribbon + centerline + vertex handles)
        for (path in paths.sortedWith(compareBy({ it.sortOrder }, { it.name.lowercase() }, { it.id }))) {
            addAreaPathGeometry(path, opaque, lines, anchors)
        }

        // Render live Draw-Path preview polyline + vertices
        if (draftPathVerticesInches.isNotEmpty()) {
            val draftColor = Hierarchy3dDisplayDefaults.DRAFT_PATH_COLOR
            for (i in 0 until draftPathVerticesInches.size) {
                val p = draftPathVerticesInches[i]
                val wx = (p.xInches / Hierarchy3dDisplayDefaults.INCHES_PER_FOOT).toFloat()
                val wz = (p.yInches / Hierarchy3dDisplayDefaults.INCHES_PER_FOOT).toFloat()
                val r = Hierarchy3dDisplayDefaults.AREA_VERTEX_HANDLE_HALF_FEET * 1.15f
                opaque.addBoxFill(wx - r, wx + r, 0.02f, 0.42f, wz - r, wz + r, draftColor)
                lines.addOctagonRingLines(wx, wz, 0.08f, r * 1.7f, draftColor)
                if (i + 1 < draftPathVerticesInches.size) {
                    val q = draftPathVerticesInches[i + 1]
                    val qx = (q.xInches / Hierarchy3dDisplayDefaults.INCHES_PER_FOOT).toFloat()
                    val qz = (q.yInches / Hierarchy3dDisplayDefaults.INCHES_PER_FOOT).toFloat()
                    opaque.addOrientedSegmentPrism(
                        startX = wx, startZ = wz,
                        endX = qx, endZ = qz,
                        halfWidth = 0.55f,
                        minY = 0.03f,
                        maxY = 0.14f,
                        color = draftColor.copy(a = 0.65f)
                    )
                    lines.addLine(wx, 0.18f, wz, qx, 0.18f, qz, draftColor)
                }
            }
        }

        // Render Area Points (distinct vertical beacons + ground ring)
        for (pt in points.sortedWith(compareBy({ it.sortOrder }, { it.name.lowercase() }, { it.id }))) {
            addAreaPointGeometry(pt, opaque, lines, anchors)
        }

        val bounds = Room3dBounds(
            minX = if (contentMinX.isFinite()) min(contentMinX, -12f) else -18f,
            minY = 0f,
            minZ = if (contentMinZ.isFinite()) min(contentMinZ, -12f) else -18f,
            maxX = if (contentMaxX.isFinite()) max(contentMaxX, 12f) else 18f,
            maxY = contentMaxY,
            maxZ = if (contentMaxZ.isFinite()) max(contentMaxZ, 12f) else 18f
        )

        return Area3dScene(
            area = areaNode.area,
            bounds = bounds,
            groundMinXFeet = gMinX,
            groundMaxXFeet = gMaxX,
            groundMinZFeet = gMinZ,
            groundMaxZFeet = gMaxZ,
            opaqueMesh = opaque.buildMeshOnly(),
            translucentMesh = translucent.buildMeshOnly(),
            lineBuffer = lines.buildLinesOnly(),
            renderedBuildings = renderedBuildings,
            unplacedBuildings = unplacedBuildings,
            points = points,
            paths = paths,
            draftVerticesInches = draftPathVerticesInches,
            labelAnchors = anchors
        )
    }

    private fun addBuildingFootprintGeometry(
        fp: Area3dBuildingFootprint,
        opaque: Hierarchy3dGeometryBuilder,
        translucent: Hierarchy3dGeometryBuilder,
        lines: Hierarchy3dGeometryBuilder,
        anchors: MutableList<Hierarchy3dLabelAnchor>,
        expand: (Float, Float, Float) -> Unit
    ) {
        val fillColor = when {
            fp.isTemporaryPreview -> Hierarchy3dDisplayDefaults.BUILDING_PREVIEW_COLOR
            fp.isSchematicGeometry -> Hierarchy3dDisplayDefaults.BUILDING_SCHEMATIC_COLOR
            else -> Hierarchy3dDisplayDefaults.BUILDING_SOLID_COLOR
        }
        val targetMesh = if (fp.isTemporaryPreview || fillColor.a < 0.99f) translucent else opaque
        targetMesh.addRotatedBoxFill(
            originX = fp.originXFeet,
            originZ = fp.originZFeet,
            localMinX = fp.localMinXFeet,
            localMaxX = fp.localMaxXFeet,
            localMinZ = fp.localMinZFeet,
            localMaxZ = fp.localMaxZFeet,
            minY = fp.minYFeet,
            maxY = fp.maxYFeet,
            rotationDegrees = fp.rotationDegrees,
            color = fillColor
        )
        lines.addRotatedBoxWireframe(
            originX = fp.originXFeet,
            originZ = fp.originZFeet,
            localMinX = fp.localMinXFeet,
            localMaxX = fp.localMaxXFeet,
            localMinZ = fp.localMinZFeet,
            localMaxZ = fp.localMaxZFeet,
            minY = fp.minYFeet,
            maxY = fp.maxYFeet,
            rotationDegrees = fp.rotationDegrees,
            color = if (fp.isTemporaryPreview) Hierarchy3dDisplayDefaults.BUILDING_PREVIEW_COLOR.copy(a = 1f)
            else Hierarchy3dDisplayDefaults.BUILDING_EDGE_COLOR
        )

        val halfDiag = max(fp.widthFeet, fp.depthFeet) * 0.6f + 1.0f
        expand(fp.centerWorldXFeet - halfDiag, fp.centerWorldZFeet - halfDiag, fp.maxYFeet)
        expand(fp.centerWorldXFeet + halfDiag, fp.centerWorldZFeet + halfDiag, fp.maxYFeet)

        val subtitle = buildList {
            add("${fp.floorCount} ${if (fp.floorCount == 1) "floor" else "floors"}")
            if (fp.isTemporaryPreview) add("Preview (unplaced)")
            else if (fp.isSchematicGeometry) add("Schematic")
        }.joinToString(" · ")

        anchors.add(
            Hierarchy3dLabelAnchor(
                id = "building_label_${fp.building.id}",
                targetKey = "BUILDING:${fp.building.id}",
                title = fp.building.name,
                subtitle = subtitle,
                worldX = fp.centerWorldXFeet,
                worldY = fp.maxYFeet + 0.9f,
                worldZ = fp.centerWorldZFeet,
                kind = Hierarchy3dLabelKind.BUILDING,
                isEstimated = fp.isSchematicGeometry || fp.hasEstimatedElevation,
                isTemporaryPreview = fp.isTemporaryPreview
            )
        )
    }

    private fun addAreaPointGeometry(
        point: AreaPoint,
        opaque: Hierarchy3dGeometryBuilder,
        lines: Hierarchy3dGeometryBuilder,
        anchors: MutableList<Hierarchy3dLabelAnchor>
    ) {
        val wx = (point.localXInches / Hierarchy3dDisplayDefaults.INCHES_PER_FOOT).toFloat()
        val wz = (point.localYInches / Hierarchy3dDisplayDefaults.INCHES_PER_FOOT).toFloat()
        val color = Hierarchy3dDisplayDefaults.pointColor(point.category)
        val r = Hierarchy3dDisplayDefaults.AREA_POINT_BASE_RADIUS_FEET
        val topH = Hierarchy3dDisplayDefaults.AREA_POINT_BEACON_HEIGHT_FEET

        // Pedestal + vertical pin + crown marker
        opaque.addBoxFill(wx - r * 0.65f, wx + r * 0.65f, 0.0f, 0.32f, wz - r * 0.65f, wz + r * 0.65f, color)
        opaque.addBoxFill(wx - 0.14f, wx + 0.14f, 0.32f, topH - 0.55f, wz - 0.14f, wz + 0.14f, color)
        opaque.addBoxFill(wx - 0.38f, wx + 0.38f, topH - 0.55f, topH, wz - 0.38f, wz + 0.38f, color)
        lines.addOctagonRingLines(wx, wz, 0.04f, r * 1.45f, color)

        anchors.add(
            Hierarchy3dLabelAnchor(
                id = "point_label_${point.id}",
                targetKey = "POINT:${point.id}",
                title = point.name,
                subtitle = point.category.displayLabel,
                worldX = wx,
                worldY = topH + 0.55f,
                worldZ = wz,
                kind = Hierarchy3dLabelKind.AREA_POINT
            )
        )
    }

    private fun addAreaPathGeometry(
        path: AreaPath,
        opaque: Hierarchy3dGeometryBuilder,
        lines: Hierarchy3dGeometryBuilder,
        anchors: MutableList<Hierarchy3dLabelAnchor>
    ) {
        val verts = path.vertices
        if (verts.size < 2) return
        val color = Hierarchy3dDisplayDefaults.pathColor(path.pathType)
        val halfWidthFeet = ((path.effectiveVisualWidthInches / Hierarchy3dDisplayDefaults.INCHES_PER_FOOT).toFloat() * 0.5f)
            .coerceIn(0.28f, 12.0f)
        val minY = Hierarchy3dDisplayDefaults.AREA_PATH_RIBBON_Y_FEET
        val maxY = minY + Hierarchy3dDisplayDefaults.AREA_PATH_THICKNESS_FEET

        val handleHalf = Hierarchy3dDisplayDefaults.AREA_VERTEX_HANDLE_HALF_FEET
        for (i in 0 until verts.size) {
            val v = verts[i]
            val vx = (v.localXInches / Hierarchy3dDisplayDefaults.INCHES_PER_FOOT).toFloat()
            val vz = (v.localYInches / Hierarchy3dDisplayDefaults.INCHES_PER_FOOT).toFloat()
            opaque.addBoxFill(
                minX = vx - handleHalf,
                maxX = vx + handleHalf,
                minY = maxY,
                maxY = maxY + 0.22f,
                minZ = vz - handleHalf,
                maxZ = vz + handleHalf,
                color = color
            )
            if (i + 1 < verts.size) {
                val n = verts[i + 1]
                val nx = (n.localXInches / Hierarchy3dDisplayDefaults.INCHES_PER_FOOT).toFloat()
                val nz = (n.localYInches / Hierarchy3dDisplayDefaults.INCHES_PER_FOOT).toFloat()
                opaque.addOrientedSegmentPrism(
                    startX = vx,
                    startZ = vz,
                    endX = nx,
                    endZ = nz,
                    halfWidth = halfWidthFeet,
                    minY = minY,
                    maxY = maxY,
                    color = color
                )
                lines.addLine(vx, maxY + 0.04f, vz, nx, maxY + 0.04f, nz, color.copy(a = 1f))
            }
        }

        // Midpoint label anchor along path
        val midIdx = verts.size / 2
        val a = verts[max(0, midIdx - 1)]
        val b = verts[min(verts.lastIndex, midIdx)]
        val anchorX = ((a.localXInches + b.localXInches) * 0.5 / Hierarchy3dDisplayDefaults.INCHES_PER_FOOT).toFloat()
        val anchorZ = ((a.localYInches + b.localYInches) * 0.5 / Hierarchy3dDisplayDefaults.INCHES_PER_FOOT).toFloat()

        anchors.add(
            Hierarchy3dLabelAnchor(
                id = "path_label_${path.id}",
                targetKey = "PATH:${path.id}",
                title = path.name,
                subtitle = "${path.pathType.displayLabel} · ${verts.size} pts",
                worldX = anchorX,
                worldY = 0.75f,
                worldZ = anchorZ,
                kind = Hierarchy3dLabelKind.AREA_PATH
            )
        )
    }

    private fun addAreaGridLines(
        lines: Hierarchy3dGeometryBuilder,
        minX: Float,
        maxX: Float,
        minZ: Float,
        maxZ: Float
    ) {
        val gridY = 0.005f
        val step = Hierarchy3dDisplayDefaults.AREA_GRID_STEP_FEET
        val gridColor = Hierarchy3dDisplayDefaults.GROUND_GRID_COLOR
        val borderColor = Hierarchy3dDisplayDefaults.GROUND_BORDER_COLOR

        // Cap total lines cleanly for Redmi A5 perf
        val stepX = max(step, ((maxX - minX) / 48f))
        val stepZ = max(step, ((maxZ - minZ) / 48f))

        var x = ceil((minX / step).toDouble()).toFloat() * step
        while (x <= maxX + 0.01f) {
            lines.addLine(x, gridY, minZ, x, gridY, maxZ, gridColor)
            x += stepX
        }
        var z = ceil((minZ / step).toDouble()).toFloat() * step
        while (z <= maxZ + 0.01f) {
            lines.addLine(minX, gridY, z, maxX, gridY, z, gridColor)
            z += stepZ
        }
        // Perimeter border
        lines.addLine(minX, gridY + 0.01f, minZ, maxX, gridY + 0.01f, minZ, borderColor)
        lines.addLine(maxX, gridY + 0.01f, minZ, maxX, gridY + 0.01f, maxZ, borderColor)
        lines.addLine(maxX, gridY + 0.01f, maxZ, minX, gridY + 0.01f, maxZ, borderColor)
        lines.addLine(minX, gridY + 0.01f, maxZ, minX, gridY + 0.01f, minZ, borderColor)
    }
}
