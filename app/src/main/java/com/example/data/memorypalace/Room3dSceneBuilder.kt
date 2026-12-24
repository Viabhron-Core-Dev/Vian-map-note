package com.example.data.memorypalace

import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Pure, renderer-independent converter from persisted [RoomBlueprint] (2D grid + v11 vertical
 * properties in canonical inches) into an immutable [Room3dScene].
 *
 * Guarantees:
 * - Zero writes back to the Room Blueprint database.
 * - Never auto-closes missing walls or invents fictional geometry.
 * - **Default normal presentation = full authoritative wall height** (`cutawayPreview = false`).
 * - Pre-builds lightweight optional 50% cutaway wall geometry in `cutawayWallMesh` so temporary
 *   preview toggling in the viewer is instantaneous and never mutates persisted dimensions.
 * - Exact same resolved vertical heights drive 3D geometry, collision volumes, and inspection UI.
 * - Doorways remain visually open; passable doorways are marked `isPassableInFirstPerson = true`
 *   only when real opening width/sill/head permit human passage.
 * - Lightweight ceiling/roof mesh built strictly from persisted [CeilingRoofType].
 */
object Room3dSceneBuilder {

    private const val EPS = 1e-4f
    private const val FLOATS_PER_VERTEX = 6 // x, y, z, nx, ny, nz
    private const val MAX_SHORT_INDICES_VERTICES = 65_500
    private const val INCHES_PER_FOOT = BlueprintCoordinateConvention.INCHES_PER_GRID_UNIT.toFloat()

    fun buildScene(
        blueprint: RoomBlueprint,
        cutawayPreview: Boolean = false
    ): Room3dSceneResult {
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

        val vCfg = blueprint.verticalConfig
        val roomWallHeightResolved: Pair<Float, DimensionSource> = resolveHeight(
            specificInches = vCfg.wallHeightInches,
            specificEstimated = vCfg.wallHeightIsEstimated,
            fallbackFeet = Room3dDisplayDefaults.WALL_HEIGHT_FEET
        )
        val roomDefaultWallHeightFeet = roomWallHeightResolved.first
        val roomWallHeightSource = roomWallHeightResolved.second

        val wallsById = validWalls.associateBy { it.id }
        val openingsByWall = blueprint.openings
            .filter { it.wallId in wallsById && it.widthInches > 0 && it.offsetInches >= 0 }
            .groupBy { it.wallId }

        val fullWallPieces = mutableListOf<Room3dWallPiece>()
        val cutawayWallPieces = mutableListOf<Room3dWallPiece>()
        val openingGaps = mutableListOf<Room3dOpeningGap>()
        val windowFramePieces = mutableListOf<Room3dWallPiece>()
        val wallColliders = mutableListOf<Room3dWallCollider>()
        val openingBarriers = mutableListOf<Room3dOpeningBarrier>()
        val wallInfoById = mutableMapOf<String, Room3dWallInfo>()
        val openingInfoById = mutableMapOf<String, Room3dOpeningInfo>()
        val elementAnchors = mutableMapOf<String, Room3dVec3>()

        var maxLogicalWallHeight = roomDefaultWallHeightFeet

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

            val (wallFullHeight, wallHeightSource) = when {
                wall.heightInches != null && wall.heightInches.isFinite() && wall.heightInches > 0.0 -> {
                    (wall.heightInches.toFloat() / INCHES_PER_FOOT) to
                        if (wall.heightIsEstimated) DimensionSource.ESTIMATED else DimensionSource.EXACT
                }
                else -> roomDefaultWallHeightFeet to roomWallHeightSource
            }
            val wallCutawayHeight = wallFullHeight * Room3dDisplayDefaults.WALL_CUTAWAY_HEIGHT_RATIO
            maxLogicalWallHeight = max(maxLogicalWallHeight, wallFullHeight)

            wallInfoById[wall.id] = Room3dWallInfo(
                id = wall.id,
                lengthFeet = lengthFeet,
                thicknessFeet = thicknessFeet,
                heightInches = wall.heightInches,
                resolvedHeightFeet = wallFullHeight,
                heightSource = wallHeightSource,
                heightIsEstimated = wall.heightIsEstimated,
                material = wall.material,
                description = wall.description,
                centerX = (sx + ex) * 0.5f,
                centerZ = (sz + ez) * 0.5f,
                roomId = blueprint.roomId,
                roomName = blueprint.roomName
            )
            elementAnchors[Room3dSpatialMath.elementAnchorKey(SpatialElementType.WALL, wall.id)] =
                Room3dVec3((sx + ex) * 0.5f, wallFullHeight + 0.35f, (sz + ez) * 0.5f)

            // Authoritative full-height logical wall collider.
            wallColliders.add(
                Room3dWallCollider(
                    wallId = wall.id,
                    startX = sx,
                    startZ = sz,
                    endX = ex,
                    endZ = ez,
                    halfThicknessFeet = halfThicknessFeet,
                    bottomY = 0f,
                    topY = wallFullHeight
                )
            )

            val wallOpenings = openingsByWall[wall.id]
                .orEmpty()
                .sortedWith(compareBy({ it.offsetInches }, { it.sortOrder }, { it.id }))

            var cursorFeet = 0f
            for (opening in wallOpenings) {
                val startFeet = opening.offsetInches.toFloat() / INCHES_PER_FOOT
                val widthFeet = opening.widthInches.toFloat() / INCHES_PER_FOOT
                val endFeet = startFeet + widthFeet

                if (startFeet >= lengthFeet - EPS || endFeet <= cursorFeet + EPS) {
                    continue
                }

                val clampedStart = max(startFeet, cursorFeet).coerceIn(0f, lengthFeet)
                val clampedEnd = min(endFeet, lengthFeet).coerceIn(clampedStart, lengthFeet)
                if (clampedEnd - clampedStart <= EPS) continue

                if (clampedStart > cursorFeet + EPS) {
                    fullWallPieces.add(
                        createWallPiece(
                            wallId = wall.id, sx = sx, sz = sz, dirX = dirX, dirZ = dirZ,
                            fromDist = cursorFeet, toDist = clampedStart,
                            thicknessFeet = thicknessFeet, bottomY = 0f, topY = wallFullHeight,
                            role = Room3dWallPieceRole.FULL_HEIGHT_SEGMENT
                        )
                    )
                    cutawayWallPieces.add(
                        createWallPiece(
                            wallId = wall.id, sx = sx, sz = sz, dirX = dirX, dirZ = dirZ,
                            fromDist = cursorFeet, toDist = clampedStart,
                            thicknessFeet = thicknessFeet, bottomY = 0f, topY = wallCutawayHeight,
                            role = Room3dWallPieceRole.FULL_HEIGHT_SEGMENT
                        )
                    )
                }

                val gapStartX = sx + dirX * clampedStart
                val gapStartZ = sz + dirZ * clampedStart
                val gapEndX = sx + dirX * clampedEnd
                val gapEndZ = sz + dirZ * clampedEnd

                val (resolvedSill, resolvedHead, openingHeightSource) = resolveOpeningVerticalBounds(
                    opening = opening,
                    wallFullHeightFeet = wallFullHeight
                )
                val isPassable = opening.type == BlueprintOpeningType.DOOR &&
                    opening.widthInches >= BlueprintCoordinateConvention.MIN_DOOR_PASSAGE_WIDTH_INCHES &&
                    (resolvedSill * INCHES_PER_FOOT) <= BlueprintCoordinateConvention.MAX_DOOR_PASSAGE_SILL_INCHES + 0.01f &&
                    resolvedHead >= Room3dDisplayDefaults.FIRST_PERSON_DOOR_MIN_HEAD_FEET - 0.01f

                openingInfoById[opening.id] = Room3dOpeningInfo(
                    id = opening.id,
                    wallId = wall.id,
                    type = opening.type,
                    offsetInches = opening.offsetInches,
                    widthInches = opening.widthInches,
                    heightInches = opening.heightInches,
                    sillHeightInches = opening.sillHeightInches,
                    headHeightInches = opening.headHeightInches,
                    resolvedSillFeet = resolvedSill,
                    resolvedHeadFeet = resolvedHead,
                    heightSource = openingHeightSource,
                    heightIsEstimated = opening.heightIsEstimated,
                    isPassableInFirstPerson = isPassable,
                    propertiesText = opening.propertiesText,
                    roomId = blueprint.roomId,
                    roomName = blueprint.roomName
                )
                elementAnchors[Room3dSpatialMath.elementAnchorKey(SpatialElementType.OPENING, opening.id)] =
                    Room3dVec3(
                        x = (gapStartX + gapEndX) * 0.5f,
                        y = min(resolvedHead + 0.3f, wallFullHeight + 0.25f),
                        z = (gapStartZ + gapEndZ) * 0.5f
                    )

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
                        topY = wallFullHeight,
                        isPassableInFirstPerson = isPassable,
                        sillHeightFeet = resolvedSill,
                        headHeightFeet = resolvedHead,
                        widthFeet = clampedEnd - clampedStart
                    )
                )

                when (opening.type) {
                    BlueprintOpeningType.DOOR -> {
                        if (resolvedSill > EPS) {
                            fullWallPieces.add(
                                createWallPiece(
                                    wallId = wall.id, sx = sx, sz = sz, dirX = dirX, dirZ = dirZ,
                                    fromDist = clampedStart, toDist = clampedEnd,
                                    thicknessFeet = thicknessFeet, bottomY = 0f, topY = resolvedSill,
                                    role = Room3dWallPieceRole.WINDOW_SILL
                                )
                            )
                            val cutSillTop = min(resolvedSill, wallCutawayHeight)
                            if (cutSillTop > EPS) {
                                cutawayWallPieces.add(
                                    createWallPiece(
                                        wallId = wall.id, sx = sx, sz = sz, dirX = dirX, dirZ = dirZ,
                                        fromDist = clampedStart, toDist = clampedEnd,
                                        thicknessFeet = thicknessFeet, bottomY = 0f, topY = cutSillTop,
                                        role = Room3dWallPieceRole.WINDOW_SILL
                                    )
                                )
                            }
                        }
                        if (wallFullHeight - resolvedHead > EPS) {
                            fullWallPieces.add(
                                createWallPiece(
                                    wallId = wall.id, sx = sx, sz = sz, dirX = dirX, dirZ = dirZ,
                                    fromDist = clampedStart, toDist = clampedEnd,
                                    thicknessFeet = thicknessFeet, bottomY = resolvedHead, topY = wallFullHeight,
                                    role = Room3dWallPieceRole.DOOR_HEADER
                                )
                            )
                        }
                        if (wallCutawayHeight - resolvedHead > EPS) {
                            cutawayWallPieces.add(
                                createWallPiece(
                                    wallId = wall.id, sx = sx, sz = sz, dirX = dirX, dirZ = dirZ,
                                    fromDist = clampedStart, toDist = clampedEnd,
                                    thicknessFeet = thicknessFeet, bottomY = resolvedHead, topY = wallCutawayHeight,
                                    role = Room3dWallPieceRole.DOOR_HEADER
                                )
                            )
                        }
                    }
                    BlueprintOpeningType.WINDOW -> {
                        if (resolvedSill > EPS) {
                            fullWallPieces.add(
                                createWallPiece(
                                    wallId = wall.id, sx = sx, sz = sz, dirX = dirX, dirZ = dirZ,
                                    fromDist = clampedStart, toDist = clampedEnd,
                                    thicknessFeet = thicknessFeet, bottomY = 0f, topY = resolvedSill,
                                    role = Room3dWallPieceRole.WINDOW_SILL
                                )
                            )
                        }
                        val visualCutSillTop = min(resolvedSill, wallCutawayHeight)
                        if (visualCutSillTop > EPS) {
                            cutawayWallPieces.add(
                                createWallPiece(
                                    wallId = wall.id, sx = sx, sz = sz, dirX = dirX, dirZ = dirZ,
                                    fromDist = clampedStart, toDist = clampedEnd,
                                    thicknessFeet = thicknessFeet, bottomY = 0f, topY = visualCutSillTop,
                                    role = Room3dWallPieceRole.WINDOW_SILL
                                )
                            )
                        }
                        if (wallFullHeight - resolvedHead > EPS) {
                            fullWallPieces.add(
                                createWallPiece(
                                    wallId = wall.id, sx = sx, sz = sz, dirX = dirX, dirZ = dirZ,
                                    fromDist = clampedStart, toDist = clampedEnd,
                                    thicknessFeet = thicknessFeet, bottomY = resolvedHead, topY = wallFullHeight,
                                    role = Room3dWallPieceRole.WINDOW_HEADER
                                )
                            )
                        }
                        if (wallCutawayHeight - resolvedHead > EPS) {
                            cutawayWallPieces.add(
                                createWallPiece(
                                    wallId = wall.id, sx = sx, sz = sz, dirX = dirX, dirZ = dirZ,
                                    fromDist = clampedStart, toDist = clampedEnd,
                                    thicknessFeet = thicknessFeet, bottomY = resolvedHead, topY = wallCutawayHeight,
                                    role = Room3dWallPieceRole.WINDOW_HEADER
                                )
                            )
                        }
                        // Separate lightweight 4-rail window frame at exact authoritative vertical bounds.
                        addWindowFramePieces(
                            out = windowFramePieces,
                            wallId = wall.id,
                            sx = sx, sz = sz, dirX = dirX, dirZ = dirZ,
                            fromDist = clampedStart,
                            toDist = clampedEnd,
                            frameThicknessFeet = thicknessFeet + Room3dDisplayDefaults.WINDOW_FRAME_OUTSET_FEET * 2f,
                            sillY = resolvedSill,
                            headY = resolvedHead
                        )
                    }
                }

                openingGaps.add(
                    Room3dOpeningGap(
                        openingId = opening.id,
                        wallId = wall.id,
                        type = opening.type,
                        startOffsetFeet = clampedStart,
                        endOffsetFeet = clampedEnd,
                        widthFeet = clampedEnd - clampedStart,
                        sillHeightFeet = resolvedSill,
                        headHeightFeet = resolvedHead,
                        startX = gapStartX,
                        startZ = gapStartZ,
                        endX = gapEndX,
                        endZ = gapEndZ
                    )
                )

                cursorFeet = max(cursorFeet, clampedEnd)
            }

            if (lengthFeet - cursorFeet > EPS) {
                fullWallPieces.add(
                    createWallPiece(
                        wallId = wall.id, sx = sx, sz = sz, dirX = dirX, dirZ = dirZ,
                        fromDist = cursorFeet, toDist = lengthFeet,
                        thicknessFeet = thicknessFeet, bottomY = 0f, topY = wallFullHeight,
                        role = Room3dWallPieceRole.FULL_HEIGHT_SEGMENT
                    )
                )
                cutawayWallPieces.add(
                    createWallPiece(
                        wallId = wall.id, sx = sx, sz = sz, dirX = dirX, dirZ = dirZ,
                        fromDist = cursorFeet, toDist = lengthFeet,
                        thicknessFeet = thicknessFeet, bottomY = 0f, topY = wallCutawayHeight,
                        role = Room3dWallPieceRole.FULL_HEIGHT_SEGMENT
                    )
                )
            }
        }

        val furnitureGroups = mutableListOf<Room3dFurnitureGroup>()
        val allFurnitureBoxes = mutableListOf<Room3dFurnitureBox>()
        val furnitureColliders = mutableListOf<Room3dBoxCollider>()
        val furnitureInfoById = mutableMapOf<String, Room3dFurnitureInfo>()
        var maxContentHeight = if (fullWallPieces.isNotEmpty() || openingGaps.isNotEmpty()) maxLogicalWallHeight else 0f

        for (item in validFurnitureItems) {
            val (heightFeet, heightSource) = resolveHeight(
                specificInches = item.heightInches,
                specificEstimated = item.heightIsEstimated,
                fallbackFeet = Room3dDisplayDefaults.furnitureHeightFeet(item.category)
            )
            if (heightFeet > maxContentHeight) maxContentHeight = heightFeet
            val fillColor = Room3dDisplayDefaults.furnitureFillColor(item.category)
            val edgeColor = Room3dDisplayDefaults.furnitureEdgeColor(item.category)
            val sortedCells = item.cells.distinct().sortedWith(compareBy({ it.y }, { it.x }))

            var sumX = 0f
            var sumZ = 0f
            val boxes = sortedCells.map { cell ->
                val minX = cell.x.toFloat()
                val minZ = cell.y.toFloat()
                val maxX = (cell.x + 1).toFloat()
                val maxZ = (cell.y + 1).toFloat()
                sumX += (minX + maxX) * 0.5f
                sumZ += (minZ + maxZ) * 0.5f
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
                    edgeColor = edgeColor,
                    roomId = blueprint.roomId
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
            furnitureInfoById[item.id] = Room3dFurnitureInfo(
                id = item.id,
                category = item.category,
                tileCount = sortedCells.size,
                heightInches = item.heightInches,
                resolvedHeightFeet = heightFeet,
                heightSource = heightSource,
                heightIsEstimated = item.heightIsEstimated,
                label = item.label,
                propertiesText = item.propertiesText,
                roomId = blueprint.roomId,
                roomName = blueprint.roomName
            )
            elementAnchors[Room3dSpatialMath.elementAnchorKey(SpatialElementType.FURNITURE, item.id)] =
                Room3dVec3(sumX / sortedCells.size, heightFeet + 0.4f, sumZ / sortedCells.size)
        }

        val roomWidth = dims.widthGridUnits.toFloat()
        val roomDepth = dims.heightGridUnits.toFloat()

        // Resolve persisted ceiling / roof configuration.
        val (resolvedCeilingFeet, ceilingSource) = resolveHeight(
            specificInches = vCfg.ceilingHeightInches,
            specificEstimated = vCfg.ceilingHeightIsEstimated,
            fallbackFeet = maxLogicalWallHeight
        )
        val (resolvedRoofPeakFeet, roofPeakSource) = if (vCfg.ceilingRoofType == CeilingRoofType.ROOF_SLOPED) {
            val fallbackPeak = resolvedCeilingFeet + Room3dDisplayDefaults.DEFAULT_ROOF_PEAK_EXTRA_FEET
            val (rawPeak, src) = resolveHeight(
                specificInches = vCfg.roofPeakHeightInches,
                specificEstimated = vCfg.roofPeakHeightIsEstimated,
                fallbackFeet = fallbackPeak
            )
            max(rawPeak, resolvedCeilingFeet + 0.5f) to src
        } else {
            null to DimensionSource.UNKNOWN_FALLBACK
        }
        val ceilingInfo = Room3dCeilingInfo(
            type = vCfg.ceilingRoofType,
            ceilingHeightInches = vCfg.ceilingHeightInches,
            resolvedCeilingFeet = resolvedCeilingFeet,
            ceilingSource = ceilingSource,
            ceilingIsEstimated = vCfg.ceilingHeightIsEstimated,
            roofPeakHeightInches = vCfg.roofPeakHeightInches,
            resolvedRoofPeakFeet = resolvedRoofPeakFeet,
            roofPeakSource = roofPeakSource,
            roofPeakIsEstimated = vCfg.roofPeakHeightIsEstimated
        )

        val (ceilingRoofMesh, ceilingRoofEdgeLines) = when (vCfg.ceilingRoofType) {
            CeilingRoofType.NONE -> Room3dMeshBuffer.EMPTY to Room3dLineBuffer.EMPTY
            CeilingRoofType.FLAT_CEILING -> buildFlatCeilingGeometry(roomWidth, roomDepth, resolvedCeilingFeet)
            CeilingRoofType.ROOF_SLOPED -> buildSlopedRoofGeometry(
                width = roomWidth,
                depth = roomDepth,
                eaveY = resolvedCeilingFeet,
                peakY = resolvedRoofPeakFeet ?: (resolvedCeilingFeet + Room3dDisplayDefaults.DEFAULT_ROOF_PEAK_EXTRA_FEET)
            )
        }

        if (vCfg.ceilingRoofType != CeilingRoofType.NONE) {
            maxContentHeight = max(
                maxContentHeight,
                resolvedRoofPeakFeet ?: (resolvedCeilingFeet + Room3dDisplayDefaults.CEILING_SLAB_THICKNESS_FEET)
            )
        }

        elementAnchors[Room3dSpatialMath.elementAnchorKey(SpatialElementType.ROOM, blueprint.roomId)] =
            Room3dVec3(roomWidth * 0.5f, 0.55f, roomDepth * 0.5f)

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
        val (fullWallMesh, fullWallEdgeLines) = buildPrismGeometry(fullWallPieces)
        val (cutawayWallMesh, cutawayWallEdgeLines) = buildPrismGeometry(cutawayWallPieces)
        val (windowFrameMesh, windowFrameEdgeLines) = buildPrismGeometry(windowFramePieces)

        val collisionCeilingFeet = if (vCfg.ceilingRoofType != CeilingRoofType.NONE) resolvedCeilingFeet else null
        val collisionGeometry = Room3dCollisionGeometry(
            roomBounds = bounds,
            logicalWallHeightFeet = maxLogicalWallHeight,
            wallColliders = wallColliders,
            openingBarriers = openingBarriers,
            furnitureColliders = furnitureColliders,
            ceilingHeightFeet = collisionCeilingFeet
        )

        val activeWallPieces = if (cutawayPreview) cutawayWallPieces else fullWallPieces
        val activeWallMesh = if (cutawayPreview) cutawayWallMesh else fullWallMesh
        val activeWallEdges = if (cutawayPreview) cutawayWallEdgeLines else fullWallEdgeLines
        val activeWallHeight = if (cutawayPreview) {
            maxLogicalWallHeight * Room3dDisplayDefaults.WALL_CUTAWAY_HEIGHT_RATIO
        } else {
            maxLogicalWallHeight
        }

        return Room3dSceneResult.Ready(
            Room3dScene(
                roomId = blueprint.roomId,
                roomName = blueprint.roomName,
                dimensions = dims,
                bounds = bounds,
                fullWallHeightFeet = maxLogicalWallHeight,
                wallHeightFeet = activeWallHeight,
                floorMesh = floorMesh,
                floorGridLines = floorGridLines,
                roomBoundaryLines = roomBoundaryLines,
                wallMesh = activeWallMesh,
                wallEdgeLines = activeWallEdges,
                windowFrameMesh = windowFrameMesh,
                windowFrameEdgeLines = windowFrameEdgeLines,
                wallPieces = activeWallPieces,
                openingGaps = openingGaps,
                furnitureGroups = furnitureGroups,
                furnitureBoxes = allFurnitureBoxes,
                sharedUnitCubeFill = buildSharedUnitCubeFill(),
                sharedUnitCubeEdges = buildSharedUnitCubeEdges(),
                collisionGeometry = collisionGeometry,
                verticalConfig = vCfg,
                roomDescription = vCfg.description,
                roomWallHeightSource = roomWallHeightSource,
                wallInfoById = wallInfoById,
                openingInfoById = openingInfoById,
                furnitureInfoById = furnitureInfoById,
                ceilingInfo = ceilingInfo,
                cutawayWallMesh = cutawayWallMesh,
                cutawayWallEdgeLines = cutawayWallEdgeLines,
                cutawayWallPieces = cutawayWallPieces,
                ceilingRoofMesh = ceilingRoofMesh,
                ceilingRoofEdgeLines = ceilingRoofEdgeLines,
                elementAnchors = elementAnchors
            )
        )
    }

    private fun resolveHeight(
        specificInches: Double?,
        specificEstimated: Boolean,
        fallbackFeet: Float
    ): Pair<Float, DimensionSource> {
        return if (specificInches != null && specificInches.isFinite() && specificInches > 0.0) {
            (specificInches.toFloat() / INCHES_PER_FOOT) to
                if (specificEstimated) DimensionSource.ESTIMATED else DimensionSource.EXACT
        } else {
            fallbackFeet to DimensionSource.UNKNOWN_FALLBACK
        }
    }

    private fun resolveOpeningVerticalBounds(
        opening: BlueprintWallOpening,
        wallFullHeightFeet: Float
    ): Triple<Float, Float, DimensionSource> {
        val hasPersisted = opening.heightInches != null ||
            opening.sillHeightInches != null ||
            opening.headHeightInches != null
        val source = when {
            !hasPersisted -> DimensionSource.UNKNOWN_FALLBACK
            opening.heightIsEstimated -> DimensionSource.ESTIMATED
            else -> DimensionSource.EXACT
        }
        val rawSill = opening.sillHeightInches?.toFloat()?.div(INCHES_PER_FOOT)
        val rawHeight = opening.heightInches?.toFloat()?.div(INCHES_PER_FOOT)
        val rawHead = opening.headHeightInches?.toFloat()?.div(INCHES_PER_FOOT)

        val defaultSill = if (opening.type == BlueprintOpeningType.DOOR) 0f else Room3dDisplayDefaults.WINDOW_SILL_HEIGHT_FEET
        val defaultHead = if (opening.type == BlueprintOpeningType.DOOR) {
            Room3dDisplayDefaults.DOOR_HEIGHT_FEET
        } else {
            Room3dDisplayDefaults.WINDOW_HEAD_HEIGHT_FEET
        }

        val sill: Float
        val head: Float
        when {
            rawSill != null && rawHead != null -> {
                sill = rawSill
                head = rawHead
            }
            rawSill != null && rawHeight != null -> {
                sill = rawSill
                head = rawSill + rawHeight
            }
            rawHead != null && rawHeight != null -> {
                head = rawHead
                sill = max(0f, rawHead - rawHeight)
            }
            rawHeight != null -> {
                sill = defaultSill
                head = sill + rawHeight
            }
            rawSill != null -> {
                sill = rawSill
                head = max(defaultHead, rawSill + 1.0f)
            }
            rawHead != null -> {
                head = rawHead
                sill = if (opening.type == BlueprintOpeningType.DOOR) 0f else min(defaultSill, max(0f, rawHead - 1.0f))
            }
            else -> {
                sill = defaultSill
                head = defaultHead
            }
        }

        val clampedSill = sill.coerceIn(0f, wallFullHeightFeet)
        val clampedHead = head.coerceIn(clampedSill, wallFullHeightFeet)
        return Triple(clampedSill, clampedHead, source)
    }

    private fun buildFlatCeilingGeometry(
        width: Float,
        depth: Float,
        ceilingY: Float
    ): Pair<Room3dMeshBuffer, Room3dLineBuffer> {
        val piece = Room3dWallPiece(
            wallId = "ceiling",
            startX = 0f,
            startZ = depth * 0.5f,
            endX = width,
            endZ = depth * 0.5f,
            thicknessFeet = depth,
            bottomY = ceilingY,
            topY = ceilingY + Room3dDisplayDefaults.CEILING_SLAB_THICKNESS_FEET,
            role = Room3dWallPieceRole.FULL_HEIGHT_SEGMENT
        )
        return buildPrismGeometry(listOf(piece))
    }

    /**
     * Lightweight single-mesh gable roof: 2 sloped roof planes + 2 triangular gable ends
     * (6 triangles total) with clean ridge/eave edge lines. Designed to be rendered with
     * `GL_CULL_FACE` disabled so it reads clearly from both inside and outside the room.
     */
    private fun buildSlopedRoofGeometry(
        width: Float,
        depth: Float,
        eaveY: Float,
        peakY: Float
    ): Pair<Room3dMeshBuffer, Room3dLineBuffer> {
        val verts = FloatArray(14 * FLOATS_PER_VERTEX)
        val idxs = ShortArray(18)
        var vCount = 0
        var iCount = 0

        fun putV(x: Float, y: Float, z: Float, nx: Float, ny: Float, nz: Float) {
            var o = vCount * FLOATS_PER_VERTEX
            verts[o++] = x; verts[o++] = y; verts[o++] = z
            verts[o++] = nx; verts[o++] = ny; verts[o] = nz
            vCount++
        }

        fun addTri(
            x0: Float, y0: Float, z0: Float,
            x1: Float, y1: Float, z1: Float,
            x2: Float, y2: Float, z2: Float,
            nx: Float, ny: Float, nz: Float
        ) {
            val base = vCount.toShort()
            putV(x0, y0, z0, nx, ny, nz)
            putV(x1, y1, z1, nx, ny, nz)
            putV(x2, y2, z2, nx, ny, nz)
            idxs[iCount++] = base
            idxs[iCount++] = (base + 1).toShort()
            idxs[iCount++] = (base + 2).toShort()
        }

        fun addQuad(
            x0: Float, y0: Float, z0: Float,
            x1: Float, y1: Float, z1: Float,
            x2: Float, y2: Float, z2: Float,
            x3: Float, y3: Float, z3: Float,
            nx: Float, ny: Float, nz: Float
        ) {
            val base = vCount.toShort()
            putV(x0, y0, z0, nx, ny, nz)
            putV(x1, y1, z1, nx, ny, nz)
            putV(x2, y2, z2, nx, ny, nz)
            putV(x3, y3, z3, nx, ny, nz)
            idxs[iCount++] = base
            idxs[iCount++] = (base + 1).toShort()
            idxs[iCount++] = (base + 2).toShort()
            idxs[iCount++] = base
            idxs[iCount++] = (base + 2).toShort()
            idxs[iCount++] = (base + 3).toShort()
        }

        val rise = max(peakY - eaveY, 0.5f)
        val lines: FloatArray
        if (width >= depth) {
            // Ridge runs along X at z = depth/2
            val midZ = depth * 0.5f
            val slopeLen = hypot(midZ.toDouble(), rise.toDouble()).toFloat().coerceAtLeast(EPS)
            val ny = midZ / slopeLen
            val nz = rise / slopeLen
            // North slope (-Z)
            addQuad(0f, eaveY, 0f, width, eaveY, 0f, width, peakY, midZ, 0f, peakY, midZ, 0f, ny, -nz)
            // South slope (+Z)
            addQuad(0f, peakY, midZ, width, peakY, midZ, width, eaveY, depth, 0f, eaveY, depth, 0f, ny, nz)
            // West gable (-X)
            addTri(0f, eaveY, 0f, 0f, peakY, midZ, 0f, eaveY, depth, -1f, 0f, 0f)
            // East gable (+X)
            addTri(width, eaveY, 0f, width, eaveY, depth, width, peakY, midZ, 1f, 0f, 0f)
            lines = floatArrayOf(
                // Eave ring
                0f, eaveY, 0f, width, eaveY, 0f,
                width, eaveY, 0f, width, eaveY, depth,
                width, eaveY, depth, 0f, eaveY, depth,
                0f, eaveY, depth, 0f, eaveY, 0f,
                // Ridge
                0f, peakY, midZ, width, peakY, midZ,
                // Gables
                0f, eaveY, 0f, 0f, peakY, midZ,
                0f, eaveY, depth, 0f, peakY, midZ,
                width, eaveY, 0f, width, peakY, midZ,
                width, eaveY, depth, width, peakY, midZ
            )
        } else {
            // Ridge runs along Z at x = width/2
            val midX = width * 0.5f
            val slopeLen = hypot(midX.toDouble(), rise.toDouble()).toFloat().coerceAtLeast(EPS)
            val ny = midX / slopeLen
            val nx = rise / slopeLen
            // West slope (-X)
            addQuad(0f, eaveY, 0f, midX, peakY, 0f, midX, peakY, depth, 0f, eaveY, depth, -nx, ny, 0f)
            // East slope (+X)
            addQuad(midX, peakY, 0f, width, eaveY, 0f, width, eaveY, depth, midX, peakY, depth, nx, ny, 0f)
            // North gable (-Z)
            addTri(0f, eaveY, 0f, width, eaveY, 0f, midX, peakY, 0f, 0f, 0f, -1f)
            // South gable (+Z)
            addTri(0f, eaveY, depth, midX, peakY, depth, width, eaveY, depth, 0f, 0f, 1f)
            lines = floatArrayOf(
                // Eave ring
                0f, eaveY, 0f, width, eaveY, 0f,
                width, eaveY, 0f, width, eaveY, depth,
                width, eaveY, depth, 0f, eaveY, depth,
                0f, eaveY, depth, 0f, eaveY, 0f,
                // Ridge
                midX, peakY, 0f, midX, peakY, depth,
                // Gables
                0f, eaveY, 0f, midX, peakY, 0f,
                width, eaveY, 0f, midX, peakY, 0f,
                0f, eaveY, depth, midX, peakY, depth,
                width, eaveY, depth, midX, peakY, depth
            )
        }

        return Room3dMeshBuffer(verts.copyOf(vCount * FLOATS_PER_VERTEX), idxs.copyOf(iCount), vCount, iCount) to
            Room3dLineBuffer(lines, lines.size / 3)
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

        out.add(
            createWallPiece(
                wallId = wallId, sx = sx, sz = sz, dirX = dirX, dirZ = dirZ,
                fromDist = fromDist, toDist = toDist,
                thicknessFeet = frameThicknessFeet,
                bottomY = sillY, topY = sillY + barH,
                role = Room3dWallPieceRole.WINDOW_SILL
            )
        )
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
            out.add(
                createWallPiece(
                    wallId = wallId, sx = sx, sz = sz, dirX = dirX, dirZ = dirZ,
                    fromDist = fromDist, toDist = fromDist + barW,
                    thicknessFeet = frameThicknessFeet,
                    bottomY = innerBottom, topY = innerTop,
                    role = Room3dWallPieceRole.FULL_HEIGHT_SEGMENT
                )
            )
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

    internal fun buildExtendedFloorQuad(width: Float, depth: Float): Room3dMeshBuffer =
        buildExtendedFloorQuadForBounds(0f, 0f, width, depth)

    internal fun buildExtendedFloorQuadForBounds(
        minX: Float,
        minZ: Float,
        maxX: Float,
        maxZ: Float,
        y: Float = Room3dDisplayDefaults.EXTENDED_FLOOR_Y_FEET
    ): Room3dMeshBuffer {
        val spanW = (maxX - minX).coerceAtLeast(1f)
        val spanD = (maxZ - minZ).coerceAtLeast(1f)
        val margin = (max(spanW, spanD) * 2.5f)
            .coerceIn(
                Room3dDisplayDefaults.EXTENDED_FLOOR_MIN_MARGIN_FEET,
                Room3dDisplayDefaults.EXTENDED_FLOOR_MAX_MARGIN_FEET
            )
        val x0 = minX - margin
        val z0 = minZ - margin
        val x1 = maxX + margin
        val z1 = maxZ + margin
        val vertices = floatArrayOf(
            x0, y, z0, 0f, 1f, 0f,
            x0, y, z1, 0f, 1f, 0f,
            x1, y, z1, 0f, 1f, 0f,
            x1, y, z0, 0f, 1f, 0f
        )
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
            return Room3dLineBuffer.EMPTY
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
            return Room3dMeshBuffer.EMPTY to Room3dLineBuffer.EMPTY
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

    fun buildSharedUnitCubeEdges(): Room3dLineBuffer {
        val edges = floatArrayOf(
            0f, 0f, 0f, 1f, 0f, 0f,
            1f, 0f, 0f, 1f, 0f, 1f,
            1f, 0f, 1f, 0f, 0f, 1f,
            0f, 0f, 1f, 0f, 0f, 0f,
            0f, 1f, 0f, 1f, 1f, 0f,
            1f, 1f, 0f, 1f, 1f, 1f,
            1f, 1f, 1f, 0f, 1f, 1f,
            0f, 1f, 1f, 0f, 1f, 0f,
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

            addQuad(
                c0.first, topY, c0.second,
                c1.first, topY, c1.second,
                c2.first, topY, c2.second,
                c3.first, topY, c3.second,
                0f, 1f, 0f, cx, cy, cz
            )
            addQuad(
                c0.first, bottomY, c0.second,
                c3.first, bottomY, c3.second,
                c2.first, bottomY, c2.second,
                c1.first, bottomY, c1.second,
                0f, -1f, 0f, cx, cy, cz
            )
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
                nx, 0f, nz, cx, cy, cz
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
