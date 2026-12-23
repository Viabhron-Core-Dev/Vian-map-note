package com.example.data.memorypalace

import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Pure, renderer-independent converter from persisted [RoomBlueprint] (2D grid in feet/inches)
 * into an immutable [Room3dScene].
 *
 * Guarantees:
 * - Zero writes back to the Room Blueprint database.
 * - Never auto-closes missing walls or invents fictional geometry.
 * - Stage 1 visual cutaway renders walls at exactly 50% of normal height (`4.0 ft` of `8.0 ft`).
 * - Doorways remain visually open; windows remain at their original vertical bounds (`3.0..6.5 ft`)
 *   with separate lightweight frame geometry rising above the shortened cutaway wall.
 * - Camera collision geometry uses full `8.0 ft` logical walls, solid door/window opening barriers,
 *   and furniture bounding boxes — completely independent of the half-height cutaway visuals.
 * - Extended visual floor is a single quad; exact actual room footprint is drawn as a distinct outline.
 */
object Room3dSceneBuilder {

    private const val EPS = 1e-4f
    private const val FLOATS_PER_VERTEX = 6 // x, y, z, nx, ny, nz
    private const val MAX_SHORT_INDICES_VERTICES = 65_500

    fun buildScene(blueprint: RoomBlueprint): Room3dSceneResult {
        val dims = blueprint.dimensions
        val dimValid = dims.widthGridUnits in
            BlueprintCoordinateConvention.MIN_ROOM_DIMENSION_GRID_UNITS..
            BlueprintCoordinateConvention.MAX_ROOM_DIMENSION_GRID_UNITS &&
            dims.heightGridUnits in
            BlueprintCoordinateConvention.MIN_ROOM_DIMENSION_GRID_UNITS..
            BlueprintCoordinateConvention.MAX_ROOM_DIMENSION_GRID_UNITS

        if (!dimValid) {
            return Room3dSceneResult.EmptyOrInvalid(
                "Room dimensions (${dims.widthGridUnits} × ${dims.heightGridUnits} ft) are invalid for 3D display."
            )
        }

        val validWalls = blueprint.walls.filter { wall ->
            val len = hypot((wall.end.x - wall.start.x).toDouble(), (wall.end.y - wall.start.y).toDouble())
            wall.thicknessInches.isFinite() && wall.thicknessInches > 0.0 && len > EPS
        }

        val validFurnitureItems = blueprint.furniture.filter { item ->
            item.cells.isNotEmpty()
        }

        if (validWalls.isEmpty() && validFurnitureItems.isEmpty()) {
            return Room3dSceneResult.EmptyOrInvalid(
                "This room blueprint has no walls or furniture yet. Add layout elements in the 2D Blueprint Editor first."
            )
        }

        val fullWallHeight = Room3dDisplayDefaults.WALL_HEIGHT_FEET
        val displayWallHeight = fullWallHeight * Room3dDisplayDefaults.WALL_CUTAWAY_HEIGHT_RATIO
        val doorHeight = min(Room3dDisplayDefaults.DOOR_HEIGHT_FEET, fullWallHeight)
        val windowSillHeight = Room3dDisplayDefaults.WINDOW_SILL_HEIGHT_FEET.coerceIn(0f, fullWallHeight)
        val windowHeadHeight = Room3dDisplayDefaults.WINDOW_HEAD_HEIGHT_FEET.coerceIn(windowSillHeight, fullWallHeight)

        val wallsById = validWalls.associateBy { it.id }
        val openingsByWall = blueprint.openings
            .filter { it.wallId in wallsById && it.widthInches > 0 && it.offsetInches >= 0 }
            .groupBy { it.wallId }

        val wallPieces = mutableListOf<Room3dWallPiece>()
        val openingGaps = mutableListOf<Room3dOpeningGap>()
        val windowFramePieces = mutableListOf<Room3dWallPiece>()
        val wallColliders = mutableListOf<Room3dWallCollider>()
        val openingBarriers = mutableListOf<Room3dOpeningBarrier>()

        for (wall in validWalls) {
            val sx = wall.start.x.toFloat()
            val sz = wall.start.y.toFloat()
            val ex = wall.end.x.toFloat()
            val ez = wall.end.y.toFloat()
            val dx = ex - sx
            val dz = ez - sz
            val lengthFeet = hypot(dx.toDouble(), dz.toDouble()).toFloat()
            if (lengthFeet <= EPS) continue

            val dirX = dx / lengthFeet
            val dirZ = dz / lengthFeet
            val thicknessFeet = (wall.thicknessInches / BlueprintCoordinateConvention.INCHES_PER_GRID_UNIT.toDouble())
                .toFloat()
                .coerceAtLeast(0.05f)
            val halfThicknessFeet = thicknessFeet * 0.5f

            // Full-height logical wall collider (independent of 50% visual cutaway height).
            wallColliders.add(
                Room3dWallCollider(
                    wallId = wall.id,
                    startX = sx,
                    startZ = sz,
                    endX = ex,
                    endZ = ez,
                    halfThicknessFeet = halfThicknessFeet,
                    bottomY = 0f,
                    topY = fullWallHeight
                )
            )

            val wallOpenings = openingsByWall[wall.id]
                .orEmpty()
                .sortedWith(compareBy({ it.offsetInches }, { it.sortOrder }, { it.id }))

            var cursorFeet = 0f
            for (opening in wallOpenings) {
                val startFeet = opening.offsetInches.toFloat() / BlueprintCoordinateConvention.INCHES_PER_GRID_UNIT
                val widthFeet = opening.widthInches.toFloat() / BlueprintCoordinateConvention.INCHES_PER_GRID_UNIT
                val endFeet = startFeet + widthFeet

                // Skip openings outside wall span or fully behind cursor (defensive against malformed legacy rows).
                if (startFeet >= lengthFeet - EPS || endFeet <= cursorFeet + EPS) {
                    continue
                }

                val clampedStart = max(startFeet, cursorFeet).coerceIn(0f, lengthFeet)
                val clampedEnd = min(endFeet, lengthFeet).coerceIn(clampedStart, lengthFeet)
                if (clampedEnd - clampedStart <= EPS) continue

                if (clampedStart > cursorFeet + EPS) {
                    wallPieces.add(
                        createWallPiece(
                            wallId = wall.id,
                            sx = sx, sz = sz, dirX = dirX, dirZ = dirZ,
                            fromDist = cursorFeet,
                            toDist = clampedStart,
                            thicknessFeet = thicknessFeet,
                            bottomY = 0f,
                            topY = displayWallHeight,
                            role = Room3dWallPieceRole.FULL_HEIGHT_SEGMENT
                        )
                    )
                }

                val gapStartX = sx + dirX * clampedStart
                val gapStartZ = sz + dirZ * clampedStart
                val gapEndX = sx + dirX * clampedEnd
                val gapEndZ = sz + dirZ * clampedEnd

                // Camera-only solid barrier spanning the entire opening height up to logical wall top.
                openingBarriers.add(
                    Room3dOpeningBarrier(
                        openingId = opening.id,
                        wallId = wall.id,
                        type = opening.type,
                        startX = gapStartX,
                        startZ = gapStartZ,
                        endX = gapEndX,
                        endZ = gapEndZ,
                        halfThicknessFeet = halfThicknessFeet,
                        bottomY = 0f,
                        topY = fullWallHeight
                    )
                )

                when (opening.type) {
                    BlueprintOpeningType.DOOR -> {
                        // Doorway stays completely open visually from 0 up to min(doorHeight, displayWallHeight).
                        // Only emit a header if the logical door top actually sits below the cutaway top.
                        if (displayWallHeight - doorHeight > EPS) {
                            wallPieces.add(
                                createWallPiece(
                                    wallId = wall.id,
                                    sx = sx, sz = sz, dirX = dirX, dirZ = dirZ,
                                    fromDist = clampedStart,
                                    toDist = clampedEnd,
                                    thicknessFeet = thicknessFeet,
                                    bottomY = doorHeight,
                                    topY = displayWallHeight,
                                    role = Room3dWallPieceRole.DOOR_HEADER
                                )
                            )
                        }
                        openingGaps.add(
                            Room3dOpeningGap(
                                openingId = opening.id,
                                wallId = wall.id,
                                type = BlueprintOpeningType.DOOR,
                                startOffsetFeet = clampedStart,
                                endOffsetFeet = clampedEnd,
                                widthFeet = clampedEnd - clampedStart,
                                sillHeightFeet = 0f,
                                headHeightFeet = doorHeight,
                                startX = gapStartX,
                                startZ = gapStartZ,
                                endX = gapEndX,
                                endZ = gapEndZ
                            )
                        )
                    }
                    BlueprintOpeningType.WINDOW -> {
                        // Sill stays in the shortened cutaway wall up to min(sillHeight, displayWallHeight).
                        val visualSillTop = min(windowSillHeight, displayWallHeight)
                        if (visualSillTop > EPS) {
                            wallPieces.add(
                                createWallPiece(
                                    wallId = wall.id,
                                    sx = sx, sz = sz, dirX = dirX, dirZ = dirZ,
                                    fromDist = clampedStart,
                                    toDist = clampedEnd,
                                    thicknessFeet = thicknessFeet,
                                    bottomY = 0f,
                                    topY = visualSillTop,
                                    role = Room3dWallPieceRole.WINDOW_SILL
                                )
                            )
                        }
                        // Only emit header wall block if logical window head sits below cutaway wall top.
                        if (displayWallHeight - windowHeadHeight > EPS) {
                            wallPieces.add(
                                createWallPiece(
                                    wallId = wall.id,
                                    sx = sx, sz = sz, dirX = dirX, dirZ = dirZ,
                                    fromDist = clampedStart,
                                    toDist = clampedEnd,
                                    thicknessFeet = thicknessFeet,
                                    bottomY = windowHeadHeight,
                                    topY = displayWallHeight,
                                    role = Room3dWallPieceRole.WINDOW_HEADER
                                )
                            )
                        }
                        // Separate lightweight 4-rail window frame at exact ORIGINAL vertical position (never lowered).
                        addWindowFramePieces(
                            out = windowFramePieces,
                            wallId = wall.id,
                            sx = sx, sz = sz, dirX = dirX, dirZ = dirZ,
                            fromDist = clampedStart,
                            toDist = clampedEnd,
                            frameThicknessFeet = thicknessFeet + Room3dDisplayDefaults.WINDOW_FRAME_OUTSET_FEET * 2f,
                            sillY = windowSillHeight,
                            headY = windowHeadHeight
                        )
                        openingGaps.add(
                            Room3dOpeningGap(
                                openingId = opening.id,
                                wallId = wall.id,
                                type = BlueprintOpeningType.WINDOW,
                                startOffsetFeet = clampedStart,
                                endOffsetFeet = clampedEnd,
                                widthFeet = clampedEnd - clampedStart,
                                sillHeightFeet = windowSillHeight,
                                headHeightFeet = windowHeadHeight,
                                startX = gapStartX,
                                startZ = gapStartZ,
                                endX = gapEndX,
                                endZ = gapEndZ
                            )
                        )
                    }
                }

                cursorFeet = max(cursorFeet, clampedEnd)
            }

            if (lengthFeet - cursorFeet > EPS) {
                wallPieces.add(
                    createWallPiece(
                        wallId = wall.id,
                        sx = sx, sz = sz, dirX = dirX, dirZ = dirZ,
                        fromDist = cursorFeet,
                        toDist = lengthFeet,
                        thicknessFeet = thicknessFeet,
                        bottomY = 0f,
                        topY = displayWallHeight,
                        role = Room3dWallPieceRole.FULL_HEIGHT_SEGMENT
                    )
                )
            }
        }

        val furnitureGroups = mutableListOf<Room3dFurnitureGroup>()
        val allFurnitureBoxes = mutableListOf<Room3dFurnitureBox>()
        val furnitureColliders = mutableListOf<Room3dBoxCollider>()
        var maxContentHeight = if (wallPieces.isNotEmpty() || openingGaps.isNotEmpty()) fullWallHeight else 0f
        if (windowFramePieces.isNotEmpty()) {
            maxContentHeight = max(maxContentHeight, windowHeadHeight)
        }

        for (item in validFurnitureItems) {
            val heightFeet = Room3dDisplayDefaults.furnitureHeightFeet(item.category)
            if (heightFeet > maxContentHeight) maxContentHeight = heightFeet
            val fillColor = Room3dDisplayDefaults.furnitureFillColor(item.category)
            val edgeColor = Room3dDisplayDefaults.furnitureEdgeColor(item.category)
            val sortedCells = item.cells.distinct().sortedWith(compareBy({ it.y }, { it.x }))
            val boxes = sortedCells.map { cell ->
                val minX = cell.x.toFloat()
                val minZ = cell.y.toFloat()
                val maxX = (cell.x + 1).toFloat()
                val maxZ = (cell.y + 1).toFloat()
                furnitureColliders.add(
                    Room3dBoxCollider(
                        furnitureId = item.id,
                        minX = minX,
                        minY = 0f,
                        minZ = minZ,
                        maxX = maxX,
                        maxY = heightFeet,
                        maxZ = maxZ
                    )
                )
                Room3dFurnitureBox(
                    furnitureId = item.id,
                    category = item.category,
                    cellX = cell.x,
                    cellY = cell.y,
                    minX = minX,
                    minY = 0f,
                    minZ = minZ,
                    maxX = maxX,
                    maxY = heightFeet,
                    maxZ = maxZ,
                    fillColor = fillColor,
                    edgeColor = edgeColor
                )
            }
            furnitureGroups.add(
                Room3dFurnitureGroup(
                    furnitureId = item.id,
                    category = item.category,
                    cells = sortedCells,
                    heightFeet = heightFeet,
                    boxes = boxes
                )
            )
            allFurnitureBoxes.addAll(boxes)
        }

        val roomWidth = dims.widthGridUnits.toFloat()
        val roomDepth = dims.heightGridUnits.toFloat()
        val bounds = Room3dBounds(
            minX = 0f,
            minY = 0f,
            minZ = 0f,
            maxX = roomWidth,
            maxY = max(maxContentHeight, 2.0f),
            maxZ = roomDepth
        )

        val floorMesh = buildExtendedFloorQuad(roomWidth, roomDepth)
        val floorGridLines = buildFloorGridLines(dims.widthGridUnits, dims.heightGridUnits)
        val roomBoundaryLines = buildRoomBoundaryLines(roomWidth, roomDepth)
        val (wallMesh, wallEdgeLines) = buildPrismGeometry(wallPieces)
        val (windowFrameMesh, windowFrameEdgeLines) = buildPrismGeometry(windowFramePieces)

        val collisionGeometry = Room3dCollisionGeometry(
            roomBounds = bounds,
            logicalWallHeightFeet = fullWallHeight,
            wallColliders = wallColliders,
            openingBarriers = openingBarriers,
            furnitureColliders = furnitureColliders
        )

        return Room3dSceneResult.Ready(
            Room3dScene(
                roomId = blueprint.roomId,
                roomName = blueprint.roomName,
                dimensions = dims,
                bounds = bounds,
                fullWallHeightFeet = fullWallHeight,
                wallHeightFeet = displayWallHeight,
                floorMesh = floorMesh,
                floorGridLines = floorGridLines,
                roomBoundaryLines = roomBoundaryLines,
                wallMesh = wallMesh,
                wallEdgeLines = wallEdgeLines,
                windowFrameMesh = windowFrameMesh,
                windowFrameEdgeLines = windowFrameEdgeLines,
                wallPieces = wallPieces,
                openingGaps = openingGaps,
                furnitureGroups = furnitureGroups,
                furnitureBoxes = allFurnitureBoxes,
                sharedUnitCubeFill = buildSharedUnitCubeFill(),
                sharedUnitCubeEdges = buildSharedUnitCubeEdges(),
                collisionGeometry = collisionGeometry
            )
        )
    }

    private fun addWindowFramePieces(
        out: MutableList<Room3dWallPiece>,
        wallId: String,
        sx: Float,
        sz: Float,
        dirX: Float,
        dirZ: Float,
        fromDist: Float,
        toDist: Float,
        frameThicknessFeet: Float,
        sillY: Float,
        headY: Float
    ) {
        val width = toDist - fromDist
        val height = headY - sillY
        if (width <= EPS || height <= EPS) return
        val barW = min(Room3dDisplayDefaults.WINDOW_FRAME_BAR_THICKNESS_FEET, width * 0.28f)
        val barH = min(Room3dDisplayDefaults.WINDOW_FRAME_BAR_THICKNESS_FEET, height * 0.28f)

        // Bottom sill rail
        out.add(
            createWallPiece(
                wallId = wallId, sx = sx, sz = sz, dirX = dirX, dirZ = dirZ,
                fromDist = fromDist, toDist = toDist,
                thicknessFeet = frameThicknessFeet,
                bottomY = sillY, topY = sillY + barH,
                role = Room3dWallPieceRole.WINDOW_SILL
            )
        )
        // Top head rail
        out.add(
            createWallPiece(
                wallId = wallId, sx = sx, sz = sz, dirX = dirX, dirZ = dirZ,
                fromDist = fromDist, toDist = toDist,
                thicknessFeet = frameThicknessFeet,
                bottomY = headY - barH, topY = headY,
                role = Room3dWallPieceRole.WINDOW_HEADER
            )
        )
        val innerBottom = sillY + barH
        val innerTop = headY - barH
        if (innerTop - innerBottom > EPS) {
            // Left jamb
            out.add(
                createWallPiece(
                    wallId = wallId, sx = sx, sz = sz, dirX = dirX, dirZ = dirZ,
                    fromDist = fromDist, toDist = fromDist + barW,
                    thicknessFeet = frameThicknessFeet,
                    bottomY = innerBottom, topY = innerTop,
                    role = Room3dWallPieceRole.FULL_HEIGHT_SEGMENT
                )
            )
            // Right jamb
            out.add(
                createWallPiece(
                    wallId = wallId, sx = sx, sz = sz, dirX = dirX, dirZ = dirZ,
                    fromDist = toDist - barW, toDist = toDist,
                    thicknessFeet = frameThicknessFeet,
                    bottomY = innerBottom, topY = innerTop,
                    role = Room3dWallPieceRole.FULL_HEIGHT_SEGMENT
                )
            )
        }
    }

    private fun createWallPiece(
        wallId: String,
        sx: Float,
        sz: Float,
        dirX: Float,
        dirZ: Float,
        fromDist: Float,
        toDist: Float,
        thicknessFeet: Float,
        bottomY: Float,
        topY: Float,
        role: Room3dWallPieceRole
    ): Room3dWallPiece = Room3dWallPiece(
        wallId = wallId,
        startX = sx + dirX * fromDist,
        startZ = sz + dirZ * fromDist,
        endX = sx + dirX * toDist,
        endZ = sz + dirZ * toDist,
        thicknessFeet = thicknessFeet,
        bottomY = bottomY,
        topY = topY,
        role = role
    )

    /**
     * Single flat quad (4 vertices, 2 triangles = 6 indices) extending visually beyond the finite
     * room footprint so the floor does not terminate abruptly at the walls.
     */
    internal fun buildExtendedFloorQuad(width: Float, depth: Float): Room3dMeshBuffer {
        val margin = (max(width, depth) * 2.5f)
            .coerceIn(
                Room3dDisplayDefaults.EXTENDED_FLOOR_MIN_MARGIN_FEET,
                Room3dDisplayDefaults.EXTENDED_FLOOR_MAX_MARGIN_FEET
            )
        val x0 = -margin
        val z0 = -margin
        val x1 = width + margin
        val z1 = depth + margin
        val y = Room3dDisplayDefaults.EXTENDED_FLOOR_Y_FEET
        val vertices = floatArrayOf(
            x0, y, z0, 0f, 1f, 0f,
            x0, y, z1, 0f, 1f, 0f,
            x1, y, z1, 0f, 1f, 0f,
            x1, y, z0, 0f, 1f, 0f
        )
        // CCW when viewed from +Y.
        val indices = shortArrayOf(0, 1, 2, 0, 2, 3)
        return Room3dMeshBuffer(
            vertices = vertices,
            indices = indices,
            vertexCount = 4,
            indexCount = 6
        )
    }

    internal fun buildFloorGridLines(widthGridUnits: Int, heightGridUnits: Int): Room3dLineBuffer {
        val y = Room3dDisplayDefaults.FLOOR_GRID_LINE_Y_FEET
        val w = widthGridUnits.toFloat()
        val d = heightGridUnits.toFloat()
        val includeInterior = (widthGridUnits + heightGridUnits) <= Room3dDisplayDefaults.MAX_GRID_LINE_SPAN
        if (!includeInterior) {
            return Room3dLineBuffer(positions = FloatArray(0), vertexCount = 0)
        }
        val segmentCount = (widthGridUnits + 1) + (heightGridUnits + 1)
        val out = FloatArray(segmentCount * 2 * 3)
        var i = 0
        fun addSeg(x0: Float, z0: Float, x1: Float, z1: Float) {
            out[i++] = x0; out[i++] = y; out[i++] = z0
            out[i++] = x1; out[i++] = y; out[i++] = z1
        }
        for (x in 0..widthGridUnits) {
            addSeg(x.toFloat(), 0f, x.toFloat(), d)
        }
        for (z in 0..heightGridUnits) {
            addSeg(0f, z.toFloat(), w, z.toFloat())
        }
        return Room3dLineBuffer(positions = out, vertexCount = segmentCount * 2)
    }

    /**
     * Exact finite room footprint outline (`[0..width] × [0..depth]`), visually distinct from
     * the extended floor quad and interior grid.
     */
    internal fun buildRoomBoundaryLines(width: Float, depth: Float): Room3dLineBuffer {
        val y = Room3dDisplayDefaults.ROOM_BOUNDARY_LINE_Y_FEET
        val out = floatArrayOf(
            0f, y, 0f, width, y, 0f,
            width, y, 0f, width, y, depth,
            width, y, depth, 0f, y, depth,
            0f, y, depth, 0f, y, 0f
        )
        return Room3dLineBuffer(positions = out, vertexCount = 8)
    }

    private fun buildPrismGeometry(pieces: List<Room3dWallPiece>): Pair<Room3dMeshBuffer, Room3dLineBuffer> {
        if (pieces.isEmpty()) {
            return Room3dMeshBuffer(FloatArray(0), ShortArray(0), 0, 0) to
                Room3dLineBuffer(FloatArray(0), 0)
        }
        val cappedPieces = if (pieces.size * 24 > MAX_SHORT_INDICES_VERTICES) {
            pieces.take(MAX_SHORT_INDICES_VERTICES / 24)
        } else {
            pieces
        }
        val meshBuilder = MeshBuilder(initialBoxes = max(cappedPieces.size, 1))
        val edgeFloats = FloatArray(cappedPieces.size * 12 * 2 * 3)
        var eIdx = 0

        fun addEdge(ax: Float, ay: Float, az: Float, bx: Float, by: Float, bz: Float) {
            edgeFloats[eIdx++] = ax; edgeFloats[eIdx++] = ay; edgeFloats[eIdx++] = az
            edgeFloats[eIdx++] = bx; edgeFloats[eIdx++] = by; edgeFloats[eIdx++] = bz
        }

        for (piece in cappedPieces) {
            val dx = piece.endX - piece.startX
            val dz = piece.endZ - piece.startZ
            val len = hypot(dx.toDouble(), dz.toDouble()).toFloat()
            if (len <= EPS) continue
            val halfT = piece.thicknessFeet * 0.5f
            val nx = (-dz / len) * halfT
            val nz = (dx / len) * halfT

            val c0 = (piece.startX - nx) to (piece.startZ - nz)
            val c1 = (piece.endX - nx) to (piece.endZ - nz)
            val c2 = (piece.endX + nx) to (piece.endZ + nz)
            val c3 = (piece.startX + nx) to (piece.startZ + nz)
            meshBuilder.addPrism(c0, c1, c2, c3, piece.bottomY, piece.topY)

            val y0 = piece.bottomY
            val y1 = piece.topY
            addEdge(c0.first, y0, c0.second, c1.first, y0, c1.second)
            addEdge(c1.first, y0, c1.second, c2.first, y0, c2.second)
            addEdge(c2.first, y0, c2.second, c3.first, y0, c3.second)
            addEdge(c3.first, y0, c3.second, c0.first, y0, c0.second)

            addEdge(c0.first, y1, c0.second, c1.first, y1, c1.second)
            addEdge(c1.first, y1, c1.second, c2.first, y1, c2.second)
            addEdge(c2.first, y1, c2.second, c3.first, y1, c3.second)
            addEdge(c3.first, y1, c3.second, c0.first, y1, c0.second)

            addEdge(c0.first, y0, c0.second, c0.first, y1, c0.second)
            addEdge(c1.first, y0, c1.second, c1.first, y1, c1.second)
            addEdge(c2.first, y0, c2.second, c2.first, y1, c2.second)
            addEdge(c3.first, y0, c3.second, c3.first, y1, c3.second)
        }

        val edgeLines = Room3dLineBuffer(
            positions = if (eIdx == edgeFloats.size) edgeFloats else edgeFloats.copyOf(eIdx),
            vertexCount = eIdx / 3
        )
        return meshBuilder.build() to edgeLines
    }

    /**
     * Shared `[0, 1]^3` cube mesh reused across all translucent furniture instances.
     */
    fun buildSharedUnitCubeFill(): Room3dMeshBuffer {
        val builder = MeshBuilder(initialBoxes = 1)
        builder.addPrism(
            c0 = 0f to 0f,
            c1 = 1f to 0f,
            c2 = 1f to 1f,
            c3 = 0f to 1f,
            bottomY = 0f,
            topY = 1f
        )
        return builder.build()
    }

    /**
     * Shared `[0, 1]^3` wireframe edge buffer (12 edges = 24 vertices) reused for all furniture outlines.
     */
    fun buildSharedUnitCubeEdges(): Room3dLineBuffer {
        val edges = floatArrayOf(
            // Bottom ring
            0f, 0f, 0f, 1f, 0f, 0f,
            1f, 0f, 0f, 1f, 0f, 1f,
            1f, 0f, 1f, 0f, 0f, 1f,
            0f, 0f, 1f, 0f, 0f, 0f,
            // Top ring
            0f, 1f, 0f, 1f, 1f, 0f,
            1f, 1f, 0f, 1f, 1f, 1f,
            1f, 1f, 1f, 0f, 1f, 1f,
            0f, 1f, 1f, 0f, 1f, 0f,
            // Vertical edges
            0f, 0f, 0f, 0f, 1f, 0f,
            1f, 0f, 0f, 1f, 1f, 0f,
            1f, 0f, 1f, 1f, 1f, 1f,
            0f, 0f, 1f, 0f, 1f, 1f
        )
        return Room3dLineBuffer(positions = edges, vertexCount = edges.size / 3)
    }

    private class MeshBuilder(initialBoxes: Int) {
        private var verts = FloatArray(max(initialBoxes, 1) * 24 * FLOATS_PER_VERTEX)
        private var idxs = ShortArray(max(initialBoxes, 1) * 36)
        private var vCount = 0
        private var iCount = 0

        fun addPrism(
            c0: Pair<Float, Float>,
            c1: Pair<Float, Float>,
            c2: Pair<Float, Float>,
            c3: Pair<Float, Float>,
            bottomY: Float,
            topY: Float
        ) {
            val cx = (c0.first + c1.first + c2.first + c3.first) * 0.25f
            val cz = (c0.second + c1.second + c2.second + c3.second) * 0.25f
            val cy = (bottomY + topY) * 0.5f

            // Top face (+Y)
            addQuad(
                c0.first, topY, c0.second,
                c1.first, topY, c1.second,
                c2.first, topY, c2.second,
                c3.first, topY, c3.second,
                0f, 1f, 0f,
                cx, cy, cz
            )
            // Bottom face (-Y)
            addQuad(
                c0.first, bottomY, c0.second,
                c3.first, bottomY, c3.second,
                c2.first, bottomY, c2.second,
                c1.first, bottomY, c1.second,
                0f, -1f, 0f,
                cx, cy, cz
            )
            // 4 Side faces
            addSide(c0, c1, bottomY, topY, cx, cy, cz)
            addSide(c1, c2, bottomY, topY, cx, cy, cz)
            addSide(c2, c3, bottomY, topY, cx, cy, cz)
            addSide(c3, c0, bottomY, topY, cx, cy, cz)
        }

        private fun addSide(
            a: Pair<Float, Float>,
            b: Pair<Float, Float>,
            bottomY: Float,
            topY: Float,
            cx: Float,
            cy: Float,
            cz: Float
        ) {
            val ex = b.first - a.first
            val ez = b.second - a.second
            val len = hypot(ex.toDouble(), ez.toDouble()).toFloat()
            if (len <= EPS) return
            var nx = -ez / len
            var nz = ex / len
            val midX = (a.first + b.first) * 0.5f
            val midZ = (a.second + b.second) * 0.5f
            if (nx * (midX - cx) + nz * (midZ - cz) < 0f) {
                nx = -nx
                nz = -nz
            }
            addQuad(
                a.first, bottomY, a.second,
                b.first, bottomY, b.second,
                b.first, topY, b.second,
                a.first, topY, a.second,
                nx, 0f, nz,
                cx, cy, cz
            )
        }

        private fun addQuad(
            x0: Float, y0: Float, z0: Float,
            x1: Float, y1: Float, z1: Float,
            x2: Float, y2: Float, z2: Float,
            x3: Float, y3: Float, z3: Float,
            nx: Float, ny: Float, nz: Float,
            cx: Float, cy: Float, cz: Float
        ) {
            ensureCapacity(4, 6)
            val base = vCount
            val ux = x1 - x0; val uy = y1 - y0; val uz = z1 - z0
            val vx = x2 - x0; val vy = y2 - y0; val vz = z2 - z0
            val crossX = uy * vz - uz * vy
            val crossY = uz * vx - ux * vz
            val crossZ = ux * vy - uy * vx
            val dot = crossX * nx + crossY * ny + crossZ * nz
            if (dot >= 0f || cx.isNaN() || cy.isNaN() || cz.isNaN()) {
                putVert(x0, y0, z0, nx, ny, nz)
                putVert(x1, y1, z1, nx, ny, nz)
                putVert(x2, y2, z2, nx, ny, nz)
                putVert(x3, y3, z3, nx, ny, nz)
            } else {
                putVert(x0, y0, z0, nx, ny, nz)
                putVert(x3, y3, z3, nx, ny, nz)
                putVert(x2, y2, z2, nx, ny, nz)
                putVert(x1, y1, z1, nx, ny, nz)
            }
            val b = base.toShort()
            idxs[iCount++] = b
            idxs[iCount++] = (base + 1).toShort()
            idxs[iCount++] = (base + 2).toShort()
            idxs[iCount++] = b
            idxs[iCount++] = (base + 2).toShort()
            idxs[iCount++] = (base + 3).toShort()
        }

        private fun putVert(x: Float, y: Float, z: Float, nx: Float, ny: Float, nz: Float) {
            var o = vCount * FLOATS_PER_VERTEX
            verts[o++] = x; verts[o++] = y; verts[o++] = z
            verts[o++] = nx; verts[o++] = ny; verts[o] = nz
            vCount++
        }

        private fun ensureCapacity(extraVerts: Int, extraIndices: Int) {
            val neededVertFloats = (vCount + extraVerts) * FLOATS_PER_VERTEX
            if (neededVertFloats > verts.size) {
                verts = verts.copyOf(max(verts.size * 2, neededVertFloats))
            }
            val neededIndices = iCount + extraIndices
            if (neededIndices > idxs.size) {
                idxs = idxs.copyOf(max(idxs.size * 2, neededIndices))
            }
        }

        fun build(): Room3dMeshBuffer = Room3dMeshBuffer(
            vertices = if (vCount * FLOATS_PER_VERTEX == verts.size) verts else verts.copyOf(vCount * FLOATS_PER_VERTEX),
            indices = if (iCount == idxs.size) idxs else idxs.copyOf(iCount),
            vertexCount = vCount,
            indexCount = iCount
        )
    }
}
