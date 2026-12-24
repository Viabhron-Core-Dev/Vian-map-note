package com.example.data.memorypalace

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

data class Floor3dRoomInput(
    val room: MemoryPalaceRoom,
    val blueprint: RoomBlueprint?
)

enum class Floor3dRoomSkipReason {
    UNPLACED,
    NO_BLUEPRINT,
    EMPTY_BLUEPRINT
}

data class Floor3dSkippedRoom(
    val roomId: String,
    val roomName: String,
    val reason: Floor3dRoomSkipReason,
    val detail: String
)

data class Floor3dRenderedRoomSummary(
    val roomId: String,
    val roomName: String,
    val widthFeet: Int,
    val depthFeet: Int,
    val originXFeet: Float,
    val originYFeet: Float,
    val originZFeet: Float,
    val rotationDegrees: Double,
    val wallCount: Int,
    val openingCount: Int,
    val furnitureCount: Int
)

sealed interface Floor3dSceneResult {
    data class Ready(
        val floor: MemoryPalaceFloor,
        val scene: Room3dScene,
        val renderedRooms: List<Floor3dRenderedRoomSummary>,
        val skippedRooms: List<Floor3dSkippedRoom>,
        val doorConnectionsCount: Int
    ) : Floor3dSceneResult

    data class EmptyOrInvalid(
        val floor: MemoryPalaceFloor,
        val reason: String,
        val skippedRooms: List<Floor3dSkippedRoom>
    ) : Floor3dSceneResult
}

/**
 * Pure, renderer-independent composer that assembles a single [MemoryPalaceFloor] and its placed
 * child [MemoryPalaceRoom] blueprints into a composite [Room3dScene] using the exact stored
 * local coordinates (`localXInches`, `localYInches`, `localZInches`, `rotationDegrees`).
 *
 * Guarantees:
 * - Zero writes to Room DB; never invents or auto-saves room placements.
 * - Unplaced rooms or rooms without valid 2D blueprint geometry are reported honestly as skipped.
 * - Reuses `Room3dSceneBuilder`, `Room3dMeshBuffer`, and `Room3dCollisionGeometry` so static VBOs,
 *   cutaway walls, ceilings/roofs, and camera safety work identically across single-room and floor views.
 */
object Floor3dSceneBuilder {

    private const val FLOATS_PER_VERTEX = 6
    private const val MAX_SHORT_INDICES_VERTICES = 65_500
    private const val INCHES_PER_FOOT = BlueprintCoordinateConvention.INCHES_PER_GRID_UNIT.toDouble()

    fun buildFloorScene(
        floor: MemoryPalaceFloor,
        roomInputs: List<Floor3dRoomInput>,
        doorConnections: List<DoorConnection> = emptyList(),
        cutawayPreview: Boolean = false
    ): Floor3dSceneResult {
        if (roomInputs.isEmpty()) {
            return Floor3dSceneResult.EmptyOrInvalid(
                floor = floor,
                reason = "This floor has no rooms yet. Add rooms and draw their 2D blueprints first.",
                skippedRooms = emptyList()
            )
        }

        val orderedInputs = roomInputs.sortedWith(
            compareBy({ it.room.sortOrder }, { it.room.name.lowercase() }, { it.room.id })
        )

        val skippedRooms = mutableListOf<Floor3dSkippedRoom>()
        val renderedRooms = mutableListOf<Floor3dRenderedRoomSummary>()
        val placedRegions = mutableListOf<Room3dPlacedRoomRegion>()

        val floorQuads = mutableListOf<Room3dMeshBuffer>()
        val floorGridParts = mutableListOf<Room3dLineBuffer>()
        val boundaryParts = mutableListOf<Room3dLineBuffer>()
        val fullWallMeshParts = mutableListOf<Room3dMeshBuffer>()
        val fullWallEdgeParts = mutableListOf<Room3dLineBuffer>()
        val cutawayWallMeshParts = mutableListOf<Room3dMeshBuffer>()
        val cutawayWallEdgeParts = mutableListOf<Room3dLineBuffer>()
        val windowFrameMeshParts = mutableListOf<Room3dMeshBuffer>()
        val windowFrameEdgeParts = mutableListOf<Room3dLineBuffer>()
        val ceilingMeshParts = mutableListOf<Room3dMeshBuffer>()
        val ceilingEdgeParts = mutableListOf<Room3dLineBuffer>()

        val fullWallPieces = mutableListOf<Room3dWallPiece>()
        val cutawayWallPieces = mutableListOf<Room3dWallPiece>()
        val openingGaps = mutableListOf<Room3dOpeningGap>()
        val wallColliders = mutableListOf<Room3dWallCollider>()
        val openingBarriers = mutableListOf<Room3dOpeningBarrier>()
        val furnitureColliders = mutableListOf<Room3dBoxCollider>()
        val furnitureGroups = mutableListOf<Room3dFurnitureGroup>()
        val furnitureBoxes = mutableListOf<Room3dFurnitureBox>()

        val wallInfoById = linkedMapOf<String, Room3dWallInfo>()
        val openingInfoById = linkedMapOf<String, Room3dOpeningInfo>()
        val furnitureInfoById = linkedMapOf<String, Room3dFurnitureInfo>()
        val elementAnchors = linkedMapOf<String, Room3dVec3>()

        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var minZ = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        var maxZ = Float.NEGATIVE_INFINITY
        var minRoomGroundY = Float.POSITIVE_INFINITY
        var maxLogicalWallHeight = 0f
        var minCeilingHeight: Float? = null
        var anyCeilingRoofType = CeilingRoofType.NONE
        val renderedOpeningIds = HashSet<String>()

        fun expandBoundsPoint(x: Float, y: Float, z: Float) {
            if (!x.isFinite() || !y.isFinite() || !z.isFinite()) return
            if (x < minX) minX = x
            if (y < minY) minY = y
            if (z < minZ) minZ = z
            if (x > maxX) maxX = x
            if (y > maxY) maxY = y
            if (z > maxZ) maxZ = z
        }

        for (input in orderedInputs) {
            val room = input.room
            val xIn = room.localXInches
            val yIn = room.localYInches
            val zIn = room.localZInches
            val rotDeg = room.rotationDegrees
            if (xIn == null || yIn == null || !xIn.isFinite() || !yIn.isFinite() ||
                (zIn != null && !zIn.isFinite()) || !rotDeg.isFinite()
            ) {
                skippedRooms.add(
                    Floor3dSkippedRoom(
                        roomId = room.id,
                        roomName = room.name,
                        reason = Floor3dRoomSkipReason.UNPLACED,
                        detail = "No placement coordinates stored yet"
                    )
                )
                continue
            }

            val blueprint = input.blueprint
            if (blueprint == null) {
                skippedRooms.add(
                    Floor3dSkippedRoom(
                        roomId = room.id,
                        roomName = room.name,
                        reason = Floor3dRoomSkipReason.NO_BLUEPRINT,
                        detail = "No saved 2D blueprint yet"
                    )
                )
                continue
            }

            val singleResult = Room3dSceneBuilder.buildScene(blueprint, cutawayPreview = false)
            if (singleResult !is Room3dSceneResult.Ready) {
                val reasonMsg = (singleResult as? Room3dSceneResult.EmptyOrInvalid)?.reason
                    ?: "No valid 2D blueprint geometry"
                skippedRooms.add(
                    Floor3dSkippedRoom(
                        roomId = room.id,
                        roomName = room.name,
                        reason = Floor3dRoomSkipReason.EMPTY_BLUEPRINT,
                        detail = reasonMsg
                    )
                )
                continue
            }

            val rs = singleResult.scene
            val tx = (xIn / INCHES_PER_FOOT).toFloat()
            val tz = (yIn / INCHES_PER_FOOT).toFloat()
            val ty = ((zIn ?: 0.0) / INCHES_PER_FOOT).toFloat()
            val rotF = rotDeg.toFloat()
            val rad = Math.toRadians(rotDeg)
            val cosR = cos(rad).toFloat()
            val sinR = sin(rad).toFloat()

            fun worldX(lx: Float, lz: Float): Float = tx + lx * cosR - lz * sinR
            fun worldZ(lx: Float, lz: Float): Float = tz + lx * sinR + lz * cosR
            fun worldY(ly: Float): Float = ty + ly

            val roomW = rs.dimensions.widthGridUnits.toFloat()
            val roomD = rs.dimensions.heightGridUnits.toFloat()

            expandBoundsPoint(worldX(0f, 0f), ty, worldZ(0f, 0f))
            expandBoundsPoint(worldX(roomW, 0f), ty, worldZ(roomW, 0f))
            expandBoundsPoint(worldX(roomW, roomD), ty, worldZ(roomW, roomD))
            expandBoundsPoint(worldX(0f, roomD), ty, worldZ(0f, roomD))
            expandBoundsPoint(worldX(roomW * 0.5f, roomD * 0.5f), worldY(rs.bounds.maxY), worldZ(roomW * 0.5f, roomD * 0.5f))

            if (ty < minRoomGroundY) minRoomGroundY = ty
            maxLogicalWallHeight = max(maxLogicalWallHeight, ty + rs.fullWallHeightFeet)

            if (rs.ceilingInfo.type != CeilingRoofType.NONE) {
                anyCeilingRoofType = rs.ceilingInfo.type
                val roomCeilAbs = ty + rs.ceilingInfo.resolvedCeilingFeet
                minCeilingHeight = minCeilingHeight?.let { min(it, roomCeilAbs) } ?: roomCeilAbs
                val roomPeakAbs = ty + (rs.ceilingInfo.resolvedRoofPeakFeet
                    ?: (rs.ceilingInfo.resolvedCeilingFeet + Room3dDisplayDefaults.CEILING_SLAB_THICKNESS_FEET))
                if (roomPeakAbs > maxY) maxY = roomPeakAbs
            }

            // If room sits above the base floor plane, add its local floor surface quad so it doesn't float visually.
            if (abs(ty) > 0.02f) {
                floorQuads.add(buildRaisedRoomFloorQuad(roomW, roomD, ty, tx, tz, cosR, sinR))
            }

            floorGridParts.add(transformLineBuffer(rs.floorGridLines, tx, ty, tz, cosR, sinR))
            boundaryParts.add(transformLineBuffer(rs.roomBoundaryLines, tx, ty, tz, cosR, sinR))

            fullWallMeshParts.add(transformMeshBuffer(rs.wallMesh, tx, ty, tz, cosR, sinR))
            fullWallEdgeParts.add(transformLineBuffer(rs.wallEdgeLines, tx, ty, tz, cosR, sinR))
            cutawayWallMeshParts.add(transformMeshBuffer(rs.cutawayWallMesh, tx, ty, tz, cosR, sinR))
            cutawayWallEdgeParts.add(transformLineBuffer(rs.cutawayWallEdgeLines, tx, ty, tz, cosR, sinR))
            windowFrameMeshParts.add(transformMeshBuffer(rs.windowFrameMesh, tx, ty, tz, cosR, sinR))
            windowFrameEdgeParts.add(transformLineBuffer(rs.windowFrameEdgeLines, tx, ty, tz, cosR, sinR))
            ceilingMeshParts.add(transformMeshBuffer(rs.ceilingRoofMesh, tx, ty, tz, cosR, sinR))
            ceilingEdgeParts.add(transformLineBuffer(rs.ceilingRoofEdgeLines, tx, ty, tz, cosR, sinR))

            rs.wallPieces.forEach { piece ->
                val wx0 = worldX(piece.startX, piece.startZ)
                val wz0 = worldZ(piece.startX, piece.startZ)
                val wx1 = worldX(piece.endX, piece.endZ)
                val wz1 = worldZ(piece.endX, piece.endZ)
                expandBoundsPoint(wx0, worldY(piece.bottomY), wz0)
                expandBoundsPoint(wx1, worldY(piece.topY), wz1)
                fullWallPieces.add(
                    piece.copy(
                        startX = wx0,
                        startZ = wz0,
                        endX = wx1,
                        endZ = wz1,
                        bottomY = worldY(piece.bottomY),
                        topY = worldY(piece.topY)
                    )
                )
            }
            rs.cutawayWallPieces.forEach { piece ->
                cutawayWallPieces.add(
                    piece.copy(
                        startX = worldX(piece.startX, piece.startZ),
                        startZ = worldZ(piece.startX, piece.startZ),
                        endX = worldX(piece.endX, piece.endZ),
                        endZ = worldZ(piece.endX, piece.endZ),
                        bottomY = worldY(piece.bottomY),
                        topY = worldY(piece.topY)
                    )
                )
            }

            rs.openingGaps.forEach { gap ->
                renderedOpeningIds.add(gap.openingId)
                openingGaps.add(
                    gap.copy(
                        startX = worldX(gap.startX, gap.startZ),
                        startZ = worldZ(gap.startX, gap.startZ),
                        endX = worldX(gap.endX, gap.endZ),
                        endZ = worldZ(gap.endX, gap.endZ),
                        sillHeightFeet = worldY(gap.sillHeightFeet),
                        headHeightFeet = worldY(gap.headHeightFeet)
                    )
                )
            }

            rs.collisionGeometry.wallColliders.forEach { wc ->
                wallColliders.add(
                    Room3dWallCollider(
                        wallId = wc.wallId,
                        startX = worldX(wc.startX, wc.startZ),
                        startZ = worldZ(wc.startX, wc.startZ),
                        endX = worldX(wc.endX, wc.endZ),
                        endZ = worldZ(wc.endX, wc.endZ),
                        halfThicknessFeet = wc.halfThicknessFeet,
                        bottomY = worldY(wc.bottomY),
                        topY = worldY(wc.topY)
                    )
                )
            }

            rs.collisionGeometry.openingBarriers.forEach { ob ->
                openingBarriers.add(
                    Room3dOpeningBarrier(
                        openingId = ob.openingId,
                        wallId = ob.wallId,
                        type = ob.type,
                        startX = worldX(ob.startX, ob.startZ),
                        startZ = worldZ(ob.startX, ob.startZ),
                        endX = worldX(ob.endX, ob.endZ),
                        endZ = worldZ(ob.endX, ob.endZ),
                        halfThicknessFeet = ob.halfThicknessFeet,
                        bottomY = worldY(ob.bottomY),
                        topY = worldY(ob.topY),
                        isPassableInFirstPerson = ob.isPassableInFirstPerson,
                        sillHeightFeet = worldY(ob.sillHeightFeet),
                        headHeightFeet = worldY(ob.headHeightFeet),
                        widthFeet = ob.widthFeet
                    )
                )
            }

            rs.furnitureGroups.forEach { group ->
                val transformedBoxes = group.boxes.map { box ->
                    val wcx = worldX(box.centerX, box.centerZ)
                    val wcz = worldZ(box.centerX, box.centerZ)
                    val hw = box.widthX * 0.5f
                    val hd = box.depthZ * 0.5f
                    val rx = abs(hw * cosR) + abs(hd * sinR)
                    val rz = abs(hw * sinR) + abs(hd * cosR)
                    expandBoundsPoint(wcx - rx, worldY(box.minY), wcz - rz)
                    expandBoundsPoint(wcx + rx, worldY(box.maxY), wcz + rz)
                    box.copy(
                        minX = wcx - hw,
                        minY = worldY(box.minY),
                        minZ = wcz - hd,
                        maxX = wcx + hw,
                        maxY = worldY(box.maxY),
                        maxZ = wcz + hd,
                        rotationYDegrees = rotF
                    )
                }
                furnitureGroups.add(group.copy(boxes = transformedBoxes))
                furnitureBoxes.addAll(transformedBoxes)
                transformedBoxes.forEach { tb ->
                    furnitureColliders.add(
                        Room3dBoxCollider(
                            furnitureId = tb.furnitureId,
                            minX = tb.minX,
                            minY = tb.minY,
                            minZ = tb.minZ,
                            maxX = tb.maxX,
                            maxY = tb.maxY,
                            maxZ = tb.maxZ,
                            rotationYDegrees = rotF
                        )
                    )
                }
            }

            rs.wallInfoById.forEach { (id, info) ->
                wallInfoById[id] = info.copy(
                    centerX = worldX(info.centerX, info.centerZ),
                    centerZ = worldZ(info.centerX, info.centerZ)
                )
            }
            openingInfoById.putAll(rs.openingInfoById)
            furnitureInfoById.putAll(rs.furnitureInfoById)

            rs.elementAnchors.forEach { (key, vec) ->
                elementAnchors[key] = Room3dVec3(
                    x = worldX(vec.x, vec.z),
                    y = worldY(vec.y),
                    z = worldZ(vec.x, vec.z)
                )
            }

            placedRegions.add(
                Room3dPlacedRoomRegion(
                    roomId = room.id,
                    roomName = room.name,
                    originXFeet = tx,
                    originYFeet = ty,
                    originZFeet = tz,
                    widthFeet = roomW,
                    depthFeet = roomD,
                    rotationDegrees = rotF,
                    ceilingInfo = rs.ceilingInfo
                )
            )

            renderedRooms.add(
                Floor3dRenderedRoomSummary(
                    roomId = room.id,
                    roomName = room.name,
                    widthFeet = rs.dimensions.widthGridUnits,
                    depthFeet = rs.dimensions.heightGridUnits,
                    originXFeet = tx,
                    originYFeet = ty,
                    originZFeet = tz,
                    rotationDegrees = rotDeg,
                    wallCount = rs.wallInfoById.size,
                    openingCount = rs.openingInfoById.size,
                    furnitureCount = rs.furnitureInfoById.size
                )
            )
        }

        if (renderedRooms.isEmpty()) {
            val allUnplaced = skippedRooms.all { it.reason == Floor3dRoomSkipReason.UNPLACED }
            val reason = if (allUnplaced) {
                "Rooms on \"${floor.name}\" do not have saved placement coordinates yet. Place rooms in Floor space before viewing the floor in 3D."
            } else {
                "Placed rooms on \"${floor.name}\" do not have walls or furniture in their 2D blueprints yet. Edit a room's 2D blueprint first."
            }
            return Floor3dSceneResult.EmptyOrInvalid(
                floor = floor,
                reason = reason,
                skippedRooms = skippedRooms
            )
        }

        val groundY = if (minRoomGroundY.isFinite()) {
            min(0f, minRoomGroundY) + Room3dDisplayDefaults.EXTENDED_FLOOR_Y_FEET
        } else {
            Room3dDisplayDefaults.EXTENDED_FLOOR_Y_FEET
        }
        val compositeBounds = Room3dBounds(
            minX = minX,
            minY = minY,
            minZ = minZ,
            maxX = maxX,
            maxY = max(maxY, minY + 2.0f),
            maxZ = maxZ
        )

        val baseFloorQuad = Room3dSceneBuilder.buildExtendedFloorQuadForBounds(
            minX = compositeBounds.minX,
            minZ = compositeBounds.minZ,
            maxX = compositeBounds.maxX,
            maxZ = compositeBounds.maxZ,
            y = groundY
        )
        val mergedFloorMesh = mergeMeshBuffers(listOf(baseFloorQuad) + floorQuads)
        val mergedFloorGrid = mergeLineBuffers(floorGridParts)
        val mergedBoundaries = mergeLineBuffers(boundaryParts)
        val mergedFullWallMesh = mergeMeshBuffers(fullWallMeshParts)
        val mergedFullWallEdges = mergeLineBuffers(fullWallEdgeParts)
        val mergedCutawayWallMesh = mergeMeshBuffers(cutawayWallMeshParts)
        val mergedCutawayWallEdges = mergeLineBuffers(cutawayWallEdgeParts)
        val mergedWindowFrameMesh = mergeMeshBuffers(windowFrameMeshParts)
        val mergedWindowFrameEdges = mergeLineBuffers(windowFrameEdgeParts)
        val mergedCeilingMesh = mergeMeshBuffers(ceilingMeshParts)
        val mergedCeilingEdges = mergeLineBuffers(ceilingEdgeParts)

        val resolvedLogicalWallHeight = max(maxLogicalWallHeight, Room3dDisplayDefaults.WALL_HEIGHT_FEET)
        val collisionGeometry = Room3dCollisionGeometry(
            roomBounds = compositeBounds,
            logicalWallHeightFeet = resolvedLogicalWallHeight,
            wallColliders = wallColliders,
            openingBarriers = openingBarriers,
            furnitureColliders = furnitureColliders,
            ceilingHeightFeet = minCeilingHeight
        )

        val activeWallMesh = if (cutawayPreview) mergedCutawayWallMesh else mergedFullWallMesh
        val activeWallEdges = if (cutawayPreview) mergedCutawayWallEdges else mergedFullWallEdges
        val activeWallPieces = if (cutawayPreview) cutawayWallPieces else fullWallPieces
        val activeWallHeight = if (cutawayPreview) {
            resolvedLogicalWallHeight * Room3dDisplayDefaults.WALL_CUTAWAY_HEIGHT_RATIO
        } else {
            resolvedLogicalWallHeight
        }

        val activeDoorConnectionsCount = doorConnections.count { conn ->
            conn.openingAId in renderedOpeningIds || conn.openingBId in renderedOpeningIds
        }

        val scene = Room3dScene(
            roomId = floor.id,
            roomName = floor.name,
            dimensions = BlueprintRoomDimensions(
                widthGridUnits = ceil(compositeBounds.width.toDouble()).roundToInt().coerceAtLeast(1),
                heightGridUnits = ceil(compositeBounds.depth.toDouble()).roundToInt().coerceAtLeast(1)
            ),
            bounds = compositeBounds,
            fullWallHeightFeet = resolvedLogicalWallHeight,
            wallHeightFeet = activeWallHeight,
            floorMesh = mergedFloorMesh,
            floorGridLines = mergedFloorGrid,
            roomBoundaryLines = mergedBoundaries,
            wallMesh = activeWallMesh,
            wallEdgeLines = activeWallEdges,
            windowFrameMesh = mergedWindowFrameMesh,
            windowFrameEdgeLines = mergedWindowFrameEdges,
            wallPieces = activeWallPieces,
            openingGaps = openingGaps,
            furnitureGroups = furnitureGroups,
            furnitureBoxes = furnitureBoxes,
            sharedUnitCubeFill = Room3dSceneBuilder.buildSharedUnitCubeFill(),
            sharedUnitCubeEdges = Room3dSceneBuilder.buildSharedUnitCubeEdges(),
            collisionGeometry = collisionGeometry,
            ceilingInfo = Room3dCeilingInfo(type = anyCeilingRoofType),
            cutawayWallMesh = mergedCutawayWallMesh,
            cutawayWallEdgeLines = mergedCutawayWallEdges,
            cutawayWallPieces = cutawayWallPieces,
            ceilingRoofMesh = mergedCeilingMesh,
            ceilingRoofEdgeLines = mergedCeilingEdges,
            wallInfoById = wallInfoById,
            openingInfoById = openingInfoById,
            furnitureInfoById = furnitureInfoById,
            elementAnchors = elementAnchors,
            placedRoomRegions = placedRegions
        )

        return Floor3dSceneResult.Ready(
            floor = floor,
            scene = scene,
            renderedRooms = renderedRooms,
            skippedRooms = skippedRooms,
            doorConnectionsCount = activeDoorConnectionsCount
        )
    }

    private fun buildRaisedRoomFloorQuad(
        width: Float,
        depth: Float,
        yFeet: Float,
        tx: Float,
        tz: Float,
        cosR: Float,
        sinR: Float
    ): Room3dMeshBuffer {
        val qy = yFeet - 0.012f
        val x0 = tx
        val z0 = tz
        val x1 = tx + width * cosR
        val z1 = tz + width * sinR
        val x2 = tx + width * cosR - depth * sinR
        val z2 = tz + width * sinR + depth * cosR
        val x3 = tx - depth * sinR
        val z3 = tz + depth * cosR
        val verts = floatArrayOf(
            x0, qy, z0, 0f, 1f, 0f,
            x3, qy, z3, 0f, 1f, 0f,
            x2, qy, z2, 0f, 1f, 0f,
            x1, qy, z1, 0f, 1f, 0f
        )
        val indices = shortArrayOf(0, 1, 2, 0, 2, 3)
        return Room3dMeshBuffer(verts, indices, vertexCount = 4, indexCount = 6)
    }

    private fun transformMeshBuffer(
        mesh: Room3dMeshBuffer,
        tx: Float,
        ty: Float,
        tz: Float,
        cosR: Float,
        sinR: Float
    ): Room3dMeshBuffer {
        if (mesh.isEmpty) return Room3dMeshBuffer.EMPTY
        val src = mesh.vertices
        val out = FloatArray(src.size)
        var i = 0
        while (i + 5 < src.size) {
            val lx = src[i]
            val ly = src[i + 1]
            val lz = src[i + 2]
            val lnx = src[i + 3]
            val lny = src[i + 4]
            val lnz = src[i + 5]
            out[i] = tx + lx * cosR - lz * sinR
            out[i + 1] = ty + ly
            out[i + 2] = tz + lx * sinR + lz * cosR
            out[i + 3] = lnx * cosR - lnz * sinR
            out[i + 4] = lny
            out[i + 5] = lnx * sinR + lnz * cosR
            i += FLOATS_PER_VERTEX
        }
        return Room3dMeshBuffer(
            vertices = out,
            indices = mesh.indices.copyOf(),
            vertexCount = mesh.vertexCount,
            indexCount = mesh.indexCount
        )
    }

    private fun transformLineBuffer(
        lines: Room3dLineBuffer,
        tx: Float,
        ty: Float,
        tz: Float,
        cosR: Float,
        sinR: Float
    ): Room3dLineBuffer {
        if (lines.isEmpty) return Room3dLineBuffer.EMPTY
        val src = lines.positions
        val out = FloatArray(src.size)
        var i = 0
        while (i + 2 < src.size) {
            val lx = src[i]
            val ly = src[i + 1]
            val lz = src[i + 2]
            out[i] = tx + lx * cosR - lz * sinR
            out[i + 1] = ty + ly
            out[i + 2] = tz + lx * sinR + lz * cosR
            i += 3
        }
        return Room3dLineBuffer(positions = out, vertexCount = lines.vertexCount)
    }

    private fun mergeMeshBuffers(parts: List<Room3dMeshBuffer>): Room3dMeshBuffer {
        val nonEmpty = parts.filter { !it.isEmpty }
        if (nonEmpty.isEmpty()) return Room3dMeshBuffer.EMPTY
        if (nonEmpty.size == 1) return nonEmpty[0]

        var totalVerts = 0
        var totalIndices = 0
        val accepted = mutableListOf<Room3dMeshBuffer>()
        for (part in nonEmpty) {
            if (totalVerts + part.vertexCount > MAX_SHORT_INDICES_VERTICES) break
            accepted.add(part)
            totalVerts += part.vertexCount
            totalIndices += part.indexCount
        }
        if (accepted.isEmpty()) return Room3dMeshBuffer.EMPTY

        val outVerts = FloatArray(totalVerts * FLOATS_PER_VERTEX)
        val outIndices = ShortArray(totalIndices)
        var vFloatOffset = 0
        var iOffset = 0
        var baseVert = 0
        for (part in accepted) {
            System.arraycopy(part.vertices, 0, outVerts, vFloatOffset, part.vertexCount * FLOATS_PER_VERTEX)
            for (k in 0 until part.indexCount) {
                outIndices[iOffset + k] = (part.indices[k].toInt() + baseVert).toShort()
            }
            vFloatOffset += part.vertexCount * FLOATS_PER_VERTEX
            iOffset += part.indexCount
            baseVert += part.vertexCount
        }
        return Room3dMeshBuffer(
            vertices = outVerts,
            indices = outIndices,
            vertexCount = totalVerts,
            indexCount = totalIndices
        )
    }

    private fun mergeLineBuffers(parts: List<Room3dLineBuffer>): Room3dLineBuffer {
        val nonEmpty = parts.filter { !it.isEmpty }
        if (nonEmpty.isEmpty()) return Room3dLineBuffer.EMPTY
        if (nonEmpty.size == 1) return nonEmpty[0]

        var totalVerts = 0
        for (part in nonEmpty) {
            totalVerts += part.vertexCount
        }
        val outPositions = FloatArray(totalVerts * 3)
        var offset = 0
        for (part in nonEmpty) {
            val len = part.vertexCount * 3
            System.arraycopy(part.positions, 0, outPositions, offset, len)
            offset += len
        }
        return Room3dLineBuffer(positions = outPositions, vertexCount = totalVerts)
    }
}
