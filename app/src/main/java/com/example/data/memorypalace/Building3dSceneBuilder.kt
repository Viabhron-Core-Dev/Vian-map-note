package com.example.data.memorypalace

import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

data class DerivedBuildingEnvelope(
    val building: MemoryPalaceBuilding,
    val floors: List<Building3dFloorSummary>,
    val minXFeet: Float,
    val maxXFeet: Float,
    val minZFeet: Float,
    val maxZFeet: Float,
    val minYFeet: Float,
    val maxYFeet: Float,
    val totalRoomCount: Int,
    val hasSchematicGeometry: Boolean,
    val hasEstimatedElevation: Boolean
)

/**
 * Pure, renderer-independent composer for **Building 3D** overview scenes.
 *
 * Strictly adheres to Memory Palace architectural boundaries:
 * - Zero DB mutations, zero invented placements saved to Room.
 * - Derives each floor's horizontal footprint from active placed child rooms/blueprints when present;
 *   otherwise renders a restrained schematic slab flagged [Building3dFloorSummary.isSchematicFootprint] = `true`.
 * - Uses persisted [MemoryPalaceFloor.elevationInches] when stored, otherwise stacks cleanly by
 *   `levelIndex * WALL_HEIGHT_FEET` and marks [Building3dFloorSummary.isEstimatedElevation] = `true`.
 * - Overview-only representation: no furniture clutter inside exterior Building 3D view.
 */
object Building3dSceneBuilder {

    fun deriveBuildingEnvelope(
        buildingNode: MemoryPalaceBuildingNode,
        blueprintsByRoomId: Map<String, RoomBlueprint>
    ): DerivedBuildingEnvelope? {
        val floorNodes = buildingNode.floors
        if (floorNodes.isEmpty()) return null

        val sortedFloors = floorNodes.sortedWith(
            compareBy<MemoryPalaceFloorNode>(
                { it.floor.levelIndex },
                { it.floor.elevationInches ?: (it.floor.levelIndex * Hierarchy3dDisplayDefaults.DEFAULT_STORY_HEIGHT_INCHES) },
                { it.floor.sortOrder },
                { it.floor.name.lowercase() },
                { it.floor.id }
            )
        )

        // Pass 1: derive each floor's true placed-room footprint (if any) + height.
        data class RawFloorFootprint(
            val node: MemoryPalaceFloorNode,
            val elevationFeet: Float,
            val isEstimatedElevation: Boolean,
            val heightFeet: Float,
            val placedRoomCount: Int,
            val minX: Float?,
            val maxX: Float?,
            val minZ: Float?,
            val maxZ: Float?
        )

        val rawList = sortedFloors.map { fNode ->
            val floor = fNode.floor
            val elevInches = floor.elevationInches
            val isEstimatedElev = elevInches == null || !elevInches.isFinite()
            val elevFeet = if (!isEstimatedElev && elevInches != null) {
                (elevInches / Hierarchy3dDisplayDefaults.INCHES_PER_FOOT).toFloat()
            } else {
                floor.levelIndex * Room3dDisplayDefaults.WALL_HEIGHT_FEET
            }

            val floorShiftX = ((floor.localXInches ?: 0.0).takeIf { it.isFinite() } ?: 0.0) / Hierarchy3dDisplayDefaults.INCHES_PER_FOOT
            val floorShiftZ = ((floor.localYInches ?: 0.0).takeIf { it.isFinite() } ?: 0.0) / Hierarchy3dDisplayDefaults.INCHES_PER_FOOT

            var fMinX = Float.POSITIVE_INFINITY
            var fMaxX = Float.NEGATIVE_INFINITY
            var fMinZ = Float.POSITIVE_INFINITY
            var fMaxZ = Float.NEGATIVE_INFINITY
            var placedCount = 0
            var maxRoomHeight = 0f

            for (room in fNode.rooms) {
                val bp = blueprintsByRoomId[room.id]
                val rxIn = room.localXInches
                val ryIn = room.localYInches
                val rotDeg = room.rotationDegrees
                if (bp != null && rxIn != null && ryIn != null && rxIn.isFinite() && ryIn.isFinite() && rotDeg.isFinite()) {
                    val hasWalls = bp.walls.isNotEmpty()
                    val rw = bp.dimensions.widthGridUnits.toFloat()
                    val rd = bp.dimensions.heightGridUnits.toFloat()
                    if (rw > 0f && rd > 0f && (hasWalls || rw >= 1f)) {
                        placedCount += 1
                        val ox = (rxIn / Hierarchy3dDisplayDefaults.INCHES_PER_FOOT + floorShiftX).toFloat()
                        val oz = (ryIn / Hierarchy3dDisplayDefaults.INCHES_PER_FOOT + floorShiftZ).toFloat()
                        val rad = Math.toRadians(rotDeg)
                        val cosR = cos(rad).toFloat()
                        val sinR = sin(rad).toFloat()

                        val cornersX = floatArrayOf(0f, rw, rw, 0f)
                        val cornersZ = floatArrayOf(0f, 0f, rd, rd)
                        for (c in 0..3) {
                            val wx = ox + cornersX[c] * cosR - cornersZ[c] * sinR
                            val wz = oz + cornersX[c] * sinR + cornersZ[c] * cosR
                            fMinX = min(fMinX, wx)
                            fMaxX = max(fMaxX, wx)
                            fMinZ = min(fMinZ, wz)
                            fMaxZ = max(fMaxZ, wz)
                        }

                        val bpHeightIn = bp.verticalConfig.ceilingHeightInches
                            ?: bp.verticalConfig.wallHeightInches
                            ?: bp.walls.mapNotNull { it.heightInches }.maxOrNull()
                        val bpHeightFt = if (bpHeightIn != null && bpHeightIn.isFinite() && bpHeightIn > 0.0) {
                            (bpHeightIn / Hierarchy3dDisplayDefaults.INCHES_PER_FOOT).toFloat()
                        } else {
                            Room3dDisplayDefaults.WALL_HEIGHT_FEET
                        }
                        maxRoomHeight = max(maxRoomHeight, bpHeightFt)
                    }
                }
            }

            RawFloorFootprint(
                node = fNode,
                elevationFeet = elevFeet,
                isEstimatedElevation = isEstimatedElev,
                heightFeet = if (maxRoomHeight > 0f) maxRoomHeight else Room3dDisplayDefaults.WALL_HEIGHT_FEET,
                placedRoomCount = placedCount,
                minX = if (fMinX.isFinite()) fMinX else null,
                maxX = if (fMaxX.isFinite()) fMaxX else null,
                minZ = if (fMinZ.isFinite()) fMinZ else null,
                maxZ = if (fMaxZ.isFinite()) fMaxZ else null
            )
        }

        // Compute aggregate real envelope (if at least one floor has placed rooms) for aligning schematic floors
        val realFloors = rawList.filter { it.minX != null && it.maxX != null && it.minZ != null && it.maxZ != null }
        val fallbackMinX = realFloors.minOfOrNull { it.minX!! } ?: 0f
        val fallbackMaxX = realFloors.maxOfOrNull { it.maxX!! } ?: Hierarchy3dDisplayDefaults.DEFAULT_SCHEMATIC_WIDTH_FEET
        val fallbackMinZ = realFloors.minOfOrNull { it.minZ!! } ?: 0f
        val fallbackMaxZ = realFloors.maxOfOrNull { it.maxZ!! } ?: Hierarchy3dDisplayDefaults.DEFAULT_SCHEMATIC_DEPTH_FEET

        val pad = Hierarchy3dDisplayDefaults.BUILDING_WALL_PAD_FEET
        val summaries = rawList.map { raw ->
            val derivedFromRooms = raw.minX != null
            val floorMinX = (raw.minX ?: fallbackMinX) - pad
            val floorMaxX = (raw.maxX ?: fallbackMaxX) + pad
            val floorMinZ = (raw.minZ ?: fallbackMinZ) - pad
            val floorMaxZ = (raw.maxZ ?: fallbackMaxZ) + pad

            Building3dFloorSummary(
                floor = raw.node.floor,
                levelIndex = raw.node.floor.levelIndex,
                roomCount = raw.node.rooms.size,
                placedRoomCount = raw.placedRoomCount,
                derivedFromPlacedRooms = derivedFromRooms,
                isEstimatedElevation = raw.isEstimatedElevation,
                isSchematicFootprint = !derivedFromRooms,
                elevationFeet = raw.elevationFeet,
                heightFeet = raw.heightFeet,
                footprintMinXFeet = floorMinX,
                footprintMinZFeet = floorMinZ,
                footprintMaxXFeet = floorMaxX,
                footprintMaxZFeet = floorMaxZ
            )
        }

        val envMinX = summaries.minOf { it.footprintMinXFeet }
        val envMaxX = summaries.maxOf { it.footprintMaxXFeet }
        val envMinZ = summaries.minOf { it.footprintMinZFeet }
        val envMaxZ = summaries.maxOf { it.footprintMaxZFeet }
        val envMinY = summaries.minOf { it.minYFeet }
        val envMaxY = summaries.maxOf { it.maxYFeet }

        return DerivedBuildingEnvelope(
            building = buildingNode.building,
            floors = summaries,
            minXFeet = envMinX,
            maxXFeet = envMaxX,
            minZFeet = envMinZ,
            maxZFeet = envMaxZ,
            minYFeet = envMinY,
            maxYFeet = envMaxY,
            totalRoomCount = buildingNode.floors.sumOf { it.rooms.size },
            hasSchematicGeometry = summaries.any { it.isSchematicFootprint },
            hasEstimatedElevation = summaries.any { it.isEstimatedElevation }
        )
    }

    fun buildBuildingScene(
        buildingNode: MemoryPalaceBuildingNode,
        blueprintsByRoomId: Map<String, RoomBlueprint>
    ): Building3dSceneResult {
        val envelope = deriveBuildingEnvelope(buildingNode, blueprintsByRoomId)
            ?: return Building3dSceneResult.EmptyOrInvalid(
                building = buildingNode.building,
                reason = "This building has no floors yet. Add a floor in Explore to preview the stacked structure."
            )

        val opaque = Hierarchy3dGeometryBuilder()
        val translucent = Hierarchy3dGeometryBuilder()
        val lines = Hierarchy3dGeometryBuilder()
        val anchors = mutableListOf<Hierarchy3dLabelAnchor>()

        // Ground plinth under building footprint
        val plinthPad = 4.0f
        opaque.addGroundQuad(
            minX = envelope.minXFeet - plinthPad,
            maxX = envelope.maxXFeet + plinthPad,
            minZ = envelope.minZFeet - plinthPad,
            maxZ = envelope.maxZFeet + plinthPad,
            y = envelope.minYFeet - 0.05f,
            color = Hierarchy3dDisplayDefaults.GROUND_FILL_COLOR
        )
        lines.addBoxWireframe(
            minX = envelope.minXFeet - plinthPad,
            maxX = envelope.maxXFeet + plinthPad,
            minY = envelope.minYFeet - 0.05f,
            maxY = envelope.minYFeet - 0.05f,
            minZ = envelope.minZFeet - plinthPad,
            maxZ = envelope.maxZFeet + plinthPad,
            color = Hierarchy3dDisplayDefaults.GROUND_BORDER_COLOR
        )

        envelope.floors.forEachIndexed { idx, summary ->
            val slabColor = when {
                summary.isSchematicFootprint -> Hierarchy3dDisplayDefaults.FLOOR_SCHEMATIC_COLOR
                idx % 2 == 0 -> Hierarchy3dDisplayDefaults.FLOOR_SLAB_COLOR
                else -> Hierarchy3dDisplayDefaults.FLOOR_SLAB_ALT_COLOR
            }
            val slabTop = summary.minYFeet + Hierarchy3dDisplayDefaults.FLOOR_SLAB_THICKNESS_FEET

            // Floor slab
            opaque.addBoxFill(
                minX = summary.footprintMinXFeet,
                maxX = summary.footprintMaxXFeet,
                minY = summary.minYFeet,
                maxY = slabTop,
                minZ = summary.footprintMinZFeet,
                maxZ = summary.footprintMaxZFeet,
                color = slabColor
            )
            // Floor slab crisp perimeter
            lines.addBoxWireframe(
                minX = summary.footprintMinXFeet,
                maxX = summary.footprintMaxXFeet,
                minY = summary.minYFeet,
                maxY = summary.maxYFeet,
                minZ = summary.footprintMinZFeet,
                maxZ = summary.footprintMaxZFeet,
                color = Hierarchy3dDisplayDefaults.BUILDING_EDGE_COLOR
            )
            // Restrained exterior volume (translucent story shell)
            translucent.addBoxFill(
                minX = summary.footprintMinXFeet + 0.04f,
                maxX = summary.footprintMaxXFeet - 0.04f,
                minY = slabTop,
                maxY = summary.maxYFeet,
                minZ = summary.footprintMinZFeet + 0.04f,
                maxZ = summary.footprintMaxZFeet - 0.04f,
                color = if (summary.isSchematicFootprint) {
                    Hierarchy3dDisplayDefaults.BUILDING_SCHEMATIC_COLOR.copy(a = 0.22f)
                } else {
                    Hierarchy3dDisplayDefaults.BUILDING_ENVELOPE_COLOR
                }
            )

            val subtitleParts = buildList {
                add("Lvl ${summary.levelIndex}")
                add("${summary.roomCount} ${if (summary.roomCount == 1) "room" else "rooms"}")
                if (summary.isSchematicFootprint) add("Schematic")
                else if (summary.isEstimatedElevation) add("Est. elevation")
            }
            anchors.add(
                Hierarchy3dLabelAnchor(
                    id = "floor_label_${summary.floor.id}",
                    targetKey = "FLOOR:${summary.floor.id}",
                    title = summary.floor.name,
                    subtitle = subtitleParts.joinToString(" · "),
                    worldX = summary.centerXFeet,
                    worldY = summary.minYFeet + summary.heightFeet * 0.52f,
                    worldZ = summary.footprintMaxZFeet + 0.35f,
                    kind = Hierarchy3dLabelKind.FLOOR,
                    isEstimated = summary.isSchematicFootprint || summary.isEstimatedElevation
                )
            )
        }

        val bounds = Room3dBounds(
            minX = envelope.minXFeet,
            minY = envelope.minYFeet,
            minZ = envelope.minZFeet,
            maxX = envelope.maxXFeet,
            maxY = envelope.maxYFeet,
            maxZ = envelope.maxZFeet
        )

        return Building3dSceneResult.Ready(
            scene = Building3dScene(
                building = buildingNode.building,
                bounds = bounds,
                opaqueMesh = opaque.buildMeshOnly(),
                translucentMesh = translucent.buildMeshOnly(),
                lineBuffer = lines.buildLinesOnly(),
                floors = envelope.floors,
                labelAnchors = anchors,
                estimatedElevationCount = envelope.floors.count { it.isEstimatedElevation },
                schematicFloorCount = envelope.floors.count { it.isSchematicFootprint }
            )
        )
    }
}
