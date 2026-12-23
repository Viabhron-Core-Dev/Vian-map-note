package com.example

import com.example.data.memorypalace.BlueprintDoorOpening
import com.example.data.memorypalace.BlueprintFurnitureCategory
import com.example.data.memorypalace.BlueprintFurnitureItem
import com.example.data.memorypalace.BlueprintGridPoint
import com.example.data.memorypalace.BlueprintOpeningType
import com.example.data.memorypalace.BlueprintRoomDimensions
import com.example.data.memorypalace.BlueprintWall
import com.example.data.memorypalace.BlueprintWindowOpening
import com.example.data.memorypalace.Room3dBounds
import com.example.data.memorypalace.Room3dDisplayDefaults
import com.example.data.memorypalace.Room3dScene
import com.example.data.memorypalace.Room3dSceneBuilder
import com.example.data.memorypalace.Room3dSceneResult
import com.example.data.memorypalace.Room3dWallPieceRole
import com.example.data.memorypalace.RoomBlueprint
import com.example.ui.memorypalace.Room3dCamera
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sqrt

class Room3dSceneBuilderTest {

    private fun baseBlueprint(
        width: Int = 12,
        height: Int = 10,
        walls: List<BlueprintWall> = emptyList(),
        openings: List<com.example.data.memorypalace.BlueprintWallOpening> = emptyList(),
        furniture: List<BlueprintFurnitureItem> = emptyList()
    ) = RoomBlueprint(
        roomId = "room-1",
        roomName = "Living Room",
        dimensions = BlueprintRoomDimensions(widthGridUnits = width, heightGridUnits = height),
        walls = walls,
        openings = openings,
        createdAt = 1_000L,
        modifiedAt = 2_000L,
        furniture = furniture
    )

    private fun wall(
        id: String,
        x0: Int,
        y0: Int,
        x1: Int,
        y1: Int,
        thicknessInches: Double = 6.0
    ) = BlueprintWall(
        id = id,
        roomId = "room-1",
        start = BlueprintGridPoint(x0, y0),
        end = BlueprintGridPoint(x1, y1),
        thicknessInches = thicknessInches,
        createdAt = 1L,
        modifiedAt = 1L
    )

    private fun closedBoxWalls(width: Int, depth: Int): List<BlueprintWall> = listOf(
        wall("w-n", 0, 0, width, 0),
        wall("w-e", width, 0, width, depth),
        wall("w-s", width, depth, 0, depth),
        wall("w-w", 0, depth, 0, 0)
    )

    private fun readyScene(blueprint: RoomBlueprint, cutawayPreview: Boolean = true): Room3dScene {
        val result = Room3dSceneBuilder.buildScene(blueprint, cutawayPreview = cutawayPreview)
        assertTrue("Expected Ready scene, got $result", result is Room3dSceneResult.Ready)
        return (result as Room3dSceneResult.Ready).scene
    }

    private fun isPointInsideAnyInflatedCollider(
        scene: Room3dScene,
        px: Float,
        py: Float,
        pz: Float,
        radius: Float
    ): Boolean {
        val geom = scene.collisionGeometry
        for (w in geom.wallColliders) {
            if (py >= w.bottomY - radius && py <= w.topY + radius) {
                val rx = px - w.centerX
                val rz = pz - w.centerZ
                val localX = rx * w.dirX + rz * w.dirZ
                val localZ = rx * w.normalX + rz * w.normalZ
                if (abs(localX) <= w.halfLengthFeet + radius - 1e-3f &&
                    abs(localZ) <= w.halfThicknessFeet + radius - 1e-3f
                ) {
                    return true
                }
            }
        }
        for (b in geom.openingBarriers) {
            if (py >= b.bottomY - radius && py <= b.topY + radius) {
                val rx = px - b.centerX
                val rz = pz - b.centerZ
                val localX = rx * b.dirX + rz * b.dirZ
                val localZ = rx * b.normalX + rz * b.normalZ
                if (abs(localX) <= b.halfLengthFeet + radius - 1e-3f &&
                    abs(localZ) <= b.halfThicknessFeet + radius - 1e-3f
                ) {
                    return true
                }
            }
        }
        for (f in geom.furnitureColliders) {
            if (px >= f.minX - radius + 1e-3f && px <= f.maxX + radius - 1e-3f &&
                py >= f.minY - radius + 1e-3f && py <= f.maxY + radius - 1e-3f &&
                pz >= f.minZ - radius + 1e-3f && pz <= f.maxZ + radius - 1e-3f
            ) {
                return true
            }
        }
        return false
    }

    @Test
    fun emptyOrInvalidBlueprintReturnsEmptyStateWithoutFictionalRoom() {
        val emptyResult = Room3dSceneBuilder.buildScene(baseBlueprint())
        assertTrue(emptyResult is Room3dSceneResult.EmptyOrInvalid)

        val invalidDims = Room3dSceneBuilder.buildScene(
            baseBlueprint(width = 0, height = 10, walls = listOf(wall("w1", 0, 0, 4, 0)))
        )
        assertTrue(invalidDims is Room3dSceneResult.EmptyOrInvalid)
    }

    @Test
    fun halfHeightCutawayPreservesEndpointsThicknessAndLogicalBlueprintData() {
        val walls = listOf(
            wall("w-top", 0, 0, 10, 0, thicknessInches = 6.0),
            wall("w-diag", 10, 0, 12, 6, thicknessInches = 12.0)
        )
        val blueprint = baseBlueprint(width = 12, height = 8, walls = walls)
        val scene = readyScene(blueprint)

        assertEquals(0f, scene.bounds.minX, 1e-4f)
        assertEquals(0f, scene.bounds.minZ, 1e-4f)
        assertEquals(12f, scene.bounds.maxX, 1e-4f)
        assertEquals(8f, scene.bounds.maxZ, 1e-4f)

        // Visual height is strictly 50% (4.0 ft) while logical full height remains 8.0 ft.
        assertEquals(Room3dDisplayDefaults.WALL_HEIGHT_FEET, scene.fullWallHeightFeet, 1e-4f)
        assertEquals(
            Room3dDisplayDefaults.WALL_HEIGHT_FEET * 0.5f,
            scene.wallHeightFeet,
            1e-4f
        )
        assertEquals(Room3dDisplayDefaults.WALL_CUTAWAY_HEIGHT_FEET, scene.wallHeightFeet, 1e-4f)
        assertEquals(8.0f, scene.collisionGeometry.logicalWallHeightFeet, 1e-4f)

        assertEquals(2, scene.wallPieces.size)
        val top = scene.wallPieces.first { it.wallId == "w-top" }
        assertEquals(0f, top.startX, 1e-4f)
        assertEquals(0f, top.startZ, 1e-4f)
        assertEquals(10f, top.endX, 1e-4f)
        assertEquals(0f, top.endZ, 1e-4f)
        assertEquals(0.5f, top.thicknessFeet, 1e-4f)
        assertEquals(Room3dDisplayDefaults.WALL_CUTAWAY_HEIGHT_FEET, top.topY, 1e-4f)

        val diag = scene.wallPieces.first { it.wallId == "w-diag" }
        assertEquals(10f, diag.startX, 1e-4f)
        assertEquals(0f, diag.startZ, 1e-4f)
        assertEquals(12f, diag.endX, 1e-4f)
        assertEquals(6f, diag.endZ, 1e-4f)
        assertEquals(1.0f, diag.thicknessFeet, 1e-4f)
        assertEquals(Room3dDisplayDefaults.WALL_CUTAWAY_HEIGHT_FEET, diag.topY, 1e-4f)

        // Full-height colliders preserve 0..8.0 ft even though visuals are cut to 4.0 ft.
        assertEquals(2, scene.collisionGeometry.wallColliders.size)
        for (collider in scene.collisionGeometry.wallColliders) {
            assertEquals(0f, collider.bottomY, 1e-4f)
            assertEquals(Room3dDisplayDefaults.WALL_HEIGHT_FEET, collider.topY, 1e-4f)
        }

        // Source blueprint remains unmodified.
        assertEquals(12, blueprint.dimensions.widthGridUnits)
        assertEquals(8, blueprint.dimensions.heightGridUnits)
        assertEquals(6.0, blueprint.walls[0].thicknessInches, 1e-6)
        assertTrue(scene.openingGaps.isEmpty())
        assertTrue(scene.wallMesh.indexCount > 0)
        assertTrue(scene.wallEdgeLines.vertexCount > 0)
    }

    @Test
    fun doorAndWindowPreserveVisualOpeningsOriginalWindowBoundsAndSolidBarriers() {
        val w = wall("w1", 0, 0, 12, 0, thicknessInches = 6.0)
        val door = BlueprintDoorOpening(
            id = "d1", wallId = "w1",
            offsetInches = 24, widthInches = 24,
            sortOrder = 0, createdAt = 1L, modifiedAt = 1L
        )
        val window = BlueprintWindowOpening(
            id = "win1", wallId = "w1",
            offsetInches = 84, widthInches = 36,
            sortOrder = 1, createdAt = 1L, modifiedAt = 1L
        )

        val scene = readyScene(baseBlueprint(walls = listOf(w), openings = listOf(door, window)))

        // At 4.0 ft cutaway, headers above door (6.75 ft) and window (6.5 ft) are omitted visually.
        val fullSegments = scene.wallPieces.filter { it.role == Room3dWallPieceRole.FULL_HEIGHT_SEGMENT }
        assertEquals(3, fullSegments.size)
        assertEquals(0f, fullSegments[0].startX, 1e-4f)
        assertEquals(2f, fullSegments[0].endX, 1e-4f)
        assertEquals(4f, fullSegments[1].startX, 1e-4f)
        assertEquals(7f, fullSegments[1].endX, 1e-4f)
        assertEquals(10f, fullSegments[2].startX, 1e-4f)
        assertEquals(12f, fullSegments[2].endX, 1e-4f)
        assertTrue(fullSegments.all { abs(it.topY - Room3dDisplayDefaults.WALL_CUTAWAY_HEIGHT_FEET) < 1e-4f })

        assertTrue(scene.wallPieces.none { it.role == Room3dWallPieceRole.DOOR_HEADER })
        assertTrue(scene.wallPieces.none { it.role == Room3dWallPieceRole.WINDOW_HEADER })

        // Doorway remains visually open from floor to cutaway top.
        assertFalse(
            scene.wallPieces.any { p ->
                p.startX < 3.5f && p.endX > 2.5f && p.bottomY < 3.5f && p.topY > 0.5f
            }
        )

        // Window sill remains in cutaway wall [0..3.0], aperture stays open above 3.0.
        val sill = scene.wallPieces.single { it.role == Room3dWallPieceRole.WINDOW_SILL }
        assertEquals(0f, sill.bottomY, 1e-4f)
        assertEquals(Room3dDisplayDefaults.WINDOW_SILL_HEIGHT_FEET, sill.topY, 1e-4f)
        val midWindowY = (Room3dDisplayDefaults.WINDOW_SILL_HEIGHT_FEET +
            Room3dDisplayDefaults.WINDOW_HEAD_HEIGHT_FEET) * 0.5f
        assertFalse(
            scene.wallPieces.any { p ->
                p.startX < 9.5f && p.endX > 7.5f && p.bottomY < midWindowY && p.topY > midWindowY
            }
        )

        // Separate 4-rail window frame mesh rises to original 3.0..6.5 ft bounds.
        assertEquals(4 * 24, scene.windowFrameMesh.vertexCount)
        assertEquals(4 * 36, scene.windowFrameMesh.indexCount)
        assertTrue(scene.windowFrameEdgeLines.vertexCount > 0)
        var minFrameY = Float.POSITIVE_INFINITY
        var maxFrameY = Float.NEGATIVE_INFINITY
        val verts = scene.windowFrameMesh.vertices
        for (i in 0 until scene.windowFrameMesh.vertexCount) {
            val y = verts[i * 6 + 1]
            if (y < minFrameY) minFrameY = y
            if (y > maxFrameY) maxFrameY = y
        }
        assertEquals(Room3dDisplayDefaults.WINDOW_SILL_HEIGHT_FEET, minFrameY, 1e-4f)
        assertEquals(Room3dDisplayDefaults.WINDOW_HEAD_HEIGHT_FEET, maxFrameY, 1e-4f)

        // Logical opening gaps retain original saved/display vertical metadata.
        assertEquals(2, scene.openingGaps.size)
        assertEquals(BlueprintOpeningType.DOOR, scene.openingGaps[0].type)
        assertEquals(0f, scene.openingGaps[0].sillHeightFeet, 1e-4f)
        assertEquals(Room3dDisplayDefaults.DOOR_HEIGHT_FEET, scene.openingGaps[0].headHeightFeet, 1e-4f)
        assertEquals(BlueprintOpeningType.WINDOW, scene.openingGaps[1].type)
        assertEquals(Room3dDisplayDefaults.WINDOW_SILL_HEIGHT_FEET, scene.openingGaps[1].sillHeightFeet, 1e-4f)
        assertEquals(Room3dDisplayDefaults.WINDOW_HEAD_HEIGHT_FEET, scene.openingGaps[1].headHeightFeet, 1e-4f)

        // Solid camera-only opening barriers span 0..8.0 ft across BOTH door and window.
        val barriers = scene.collisionGeometry.openingBarriers
        assertEquals(2, barriers.size)
        val doorBarrier = barriers.single { it.openingId == "d1" }
        val winBarrier = barriers.single { it.openingId == "win1" }
        assertEquals(0f, doorBarrier.bottomY, 1e-4f)
        assertEquals(Room3dDisplayDefaults.WALL_HEIGHT_FEET, doorBarrier.topY, 1e-4f)
        assertEquals(2f, doorBarrier.startX, 1e-4f)
        assertEquals(4f, doorBarrier.endX, 1e-4f)
        assertEquals(0f, winBarrier.bottomY, 1e-4f)
        assertEquals(Room3dDisplayDefaults.WALL_HEIGHT_FEET, winBarrier.topY, 1e-4f)
        assertEquals(7f, winBarrier.startX, 1e-4f)
        assertEquals(10f, winBarrier.endX, 1e-4f)
    }

    @Test
    fun windowFramesStayAtOriginalVerticalBoundsOnHorizontalVerticalAndDiagonalWalls() {
        val walls = listOf(
            wall("w-h", 0, 0, 10, 0),
            wall("w-v", 10, 0, 10, 10),
            wall("w-d", 0, 2, 6, 10) // length = 10 ft
        )
        val openings = listOf(
            BlueprintWindowOpening("win-h", "w-h", offsetInches = 24, widthInches = 36, sortOrder = 0, createdAt = 1L, modifiedAt = 1L),
            BlueprintWindowOpening("win-v", "w-v", offsetInches = 24, widthInches = 36, sortOrder = 0, createdAt = 1L, modifiedAt = 1L),
            BlueprintWindowOpening("win-d", "w-d", offsetInches = 24, widthInches = 36, sortOrder = 0, createdAt = 1L, modifiedAt = 1L)
        )
        val scene = readyScene(baseBlueprint(width = 12, height = 12, walls = walls, openings = openings))

        assertEquals(3, scene.openingGaps.size)
        assertEquals(3, scene.collisionGeometry.openingBarriers.size)
        assertEquals(3 * 4 * 24, scene.windowFrameMesh.vertexCount)

        var minY = Float.POSITIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        val verts = scene.windowFrameMesh.vertices
        for (i in 0 until scene.windowFrameMesh.vertexCount) {
            val y = verts[i * 6 + 1]
            if (y < minY) minY = y
            if (y > maxY) maxY = y
        }
        assertEquals(Room3dDisplayDefaults.WINDOW_SILL_HEIGHT_FEET, minY, 1e-4f)
        assertEquals(Room3dDisplayDefaults.WINDOW_HEAD_HEIGHT_FEET, maxY, 1e-4f)

        // Diagonal barrier midpoint matches (0 + 0.6 * 3.5, 2 + 0.8 * 3.5) = (2.1, 4.8).
        val diagBarrier = scene.collisionGeometry.openingBarriers.single { it.openingId == "win-d" }
        assertEquals(2.1f, diagBarrier.centerX, 1e-3f)
        assertEquals(4.8f, diagBarrier.centerZ, 1e-3f)
        assertEquals(3.0f, diagBarrier.lengthFeet, 1e-3f)
    }

    @Test
    fun extendedFloorIsSingleQuadAndRoomBoundaryMatchesExactFootprint() {
        val scene = readyScene(baseBlueprint(width = 12, height = 10, walls = closedBoxWalls(12, 10)))

        // Extended floor: exactly 1 quad (4 vertices, 2 triangles = 6 indices).
        assertEquals(4, scene.floorMesh.vertexCount)
        assertEquals(6, scene.floorMesh.indexCount)

        var minX = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var minZ = Float.POSITIVE_INFINITY
        var maxZ = Float.NEGATIVE_INFINITY
        val fVerts = scene.floorMesh.vertices
        for (i in 0 until scene.floorMesh.vertexCount) {
            val x = fVerts[i * 6]
            val y = fVerts[i * 6 + 1]
            val z = fVerts[i * 6 + 2]
            assertEquals(Room3dDisplayDefaults.EXTENDED_FLOOR_Y_FEET, y, 1e-5f)
            if (x < minX) minX = x
            if (x > maxX) maxX = x
            if (z < minZ) minZ = z
            if (z > maxZ) maxZ = z
        }
        assertTrue(minX <= -Room3dDisplayDefaults.EXTENDED_FLOOR_MIN_MARGIN_FEET + 1e-3f)
        assertTrue(maxX >= 12f + Room3dDisplayDefaults.EXTENDED_FLOOR_MIN_MARGIN_FEET - 1e-3f)
        assertTrue(minZ <= -Room3dDisplayDefaults.EXTENDED_FLOOR_MIN_MARGIN_FEET + 1e-3f)
        assertTrue(maxZ >= 10f + Room3dDisplayDefaults.EXTENDED_FLOOR_MIN_MARGIN_FEET - 1e-3f)

        // Exact room footprint outline: 4 line segments = 8 vertices at ROOM_BOUNDARY_LINE_Y_FEET.
        assertEquals(8, scene.roomBoundaryLines.vertexCount)
        var bMinX = Float.POSITIVE_INFINITY
        var bMaxX = Float.NEGATIVE_INFINITY
        var bMinZ = Float.POSITIVE_INFINITY
        var bMaxZ = Float.NEGATIVE_INFINITY
        val bPos = scene.roomBoundaryLines.positions
        for (i in 0 until scene.roomBoundaryLines.vertexCount) {
            val x = bPos[i * 3]
            val y = bPos[i * 3 + 1]
            val z = bPos[i * 3 + 2]
            assertEquals(Room3dDisplayDefaults.ROOM_BOUNDARY_LINE_Y_FEET, y, 1e-5f)
            if (x < bMinX) bMinX = x
            if (x > bMaxX) bMaxX = x
            if (z < bMinZ) bMinZ = z
            if (z > bMaxZ) bMaxZ = z
        }
        assertEquals(0f, bMinX, 1e-4f)
        assertEquals(12f, bMaxX, 1e-4f)
        assertEquals(0f, bMinZ, 1e-4f)
        assertEquals(10f, bMaxZ, 1e-4f)
        assertTrue(Room3dDisplayDefaults.EXTENDED_FLOOR_Y_FEET < Room3dDisplayDefaults.FLOOR_GRID_LINE_Y_FEET)
        assertTrue(Room3dDisplayDefaults.FLOOR_GRID_LINE_Y_FEET < Room3dDisplayDefaults.ROOM_BOUNDARY_LINE_Y_FEET)
    }

    @Test
    fun furnitureUsesConnectedCellsTranslucentAlphaSharedUnitCubeAndColliders() {
        val lSofa = BlueprintFurnitureItem(
            id = "f-sofa",
            roomId = "room-1",
            category = BlueprintFurnitureCategory.SOFA,
            cells = listOf(
                BlueprintGridPoint(2, 3),
                BlueprintGridPoint(3, 3),
                BlueprintGridPoint(3, 4)
            ),
            createdAt = 1L,
            modifiedAt = 1L
        )
        val chair = BlueprintFurnitureItem(
            id = "f-chair",
            roomId = "room-1",
            category = BlueprintFurnitureCategory.CHAIR_STOOL,
            cells = listOf(BlueprintGridPoint(6, 2)),
            createdAt = 1L,
            modifiedAt = 1L
        )
        val scene = readyScene(baseBlueprint(furniture = listOf(lSofa, chair)))

        assertEquals(2, scene.furnitureGroups.size)
        assertEquals(4, scene.furnitureBoxes.size)
        assertEquals(4, scene.collisionGeometry.furnitureColliders.size)

        val cornerBox = scene.furnitureBoxes.first { it.furnitureId == "f-sofa" && it.cellX == 2 && it.cellY == 3 }
        assertEquals(2f, cornerBox.minX, 1e-4f)
        assertEquals(3f, cornerBox.maxX, 1e-4f)
        assertEquals(3f, cornerBox.minZ, 1e-4f)
        assertEquals(4f, cornerBox.maxZ, 1e-4f)
        assertEquals(0f, cornerBox.minY, 1e-4f)
        assertEquals(Room3dDisplayDefaults.SOFA_HEIGHT_FEET, cornerBox.maxY, 1e-4f)
        assertTrue(cornerBox.fillColor.a in 0.30f..0.45f)
        assertTrue(cornerBox.edgeColor.a > cornerBox.fillColor.a)

        assertEquals(24, scene.sharedUnitCubeFill.vertexCount)
        assertEquals(36, scene.sharedUnitCubeFill.indexCount)
        assertEquals(24, scene.sharedUnitCubeEdges.vertexCount)
    }

    @Test
    fun cameraGroundProtectionAndStrictRoomFootprintPanClamping() {
        val scene = readyScene(baseBlueprint(width = 12, height = 10, walls = closedBoxWalls(12, 10)))
        val camera = Room3dCamera(scene.bounds, scene.collisionGeometry)
        camera.fitToViewport(viewportWidthPx = 720, viewportHeightPx = 1280)

        assertTrue(camera.pitchDegrees in Room3dCamera.MIN_PITCH_DEGREES..Room3dCamera.MAX_PITCH_DEGREES)
        assertTrue(camera.distanceFeet in camera.minDistanceFeet..camera.maxDistanceFeet)
        assertTrue(camera.computeEyePosition().y >= Room3dCamera.MIN_EYE_HEIGHT_FEET)

        // Extreme downward drag must clamp pitch and never place camera under floor clearance.
        camera.orbit(deltaXPx = 500f, deltaYPx = -5_000f)
        assertEquals(Room3dCamera.MIN_PITCH_DEGREES, camera.pitchDegrees, 1e-3f)
        assertTrue(camera.resolvedEyeY >= Room3dCamera.MIN_EYE_HEIGHT_FEET)

        // Extreme zoom-in + lowest pitch still keeps eye >= MIN_EYE_HEIGHT_FEET.
        camera.zoom(scaleFactor = 100f)
        assertEquals(camera.minDistanceFeet, camera.distanceFeet, 1e-3f)
        assertTrue(camera.resolvedEyeY >= Room3dCamera.MIN_EYE_HEIGHT_FEET)

        // Extreme upward drag clamps to MAX_PITCH_DEGREES.
        camera.orbit(deltaXPx = 0f, deltaYPx = 10_000f)
        assertEquals(Room3dCamera.MAX_PITCH_DEGREES, camera.pitchDegrees, 1e-3f)

        // Extreme zoom-out clamps to maxDistanceFeet and rejects spike scale factors.
        assertFalse(camera.zoom(scaleFactor = 0.001f))
        camera.zoom(scaleFactor = 0.08f)
        camera.zoom(scaleFactor = 0.08f)
        assertEquals(camera.maxDistanceFeet, camera.distanceFeet, 1e-3f)

        // Pan target is strictly clamped inside the actual room footprint (zero exterior pan margin).
        camera.pan(deltaXPx = 100_000f, deltaYPx = -100_000f, viewportHeightPx = 1280)
        assertTrue(camera.targetX >= scene.bounds.minX + 0.24f)
        assertTrue(camera.targetX <= scene.bounds.maxX - 0.24f)
        assertTrue(camera.targetZ >= scene.bounds.minZ + 0.24f)
        assertTrue(camera.targetZ <= scene.bounds.maxZ - 0.24f)

        camera.pan(deltaXPx = -100_000f, deltaYPx = 100_000f, viewportHeightPx = 1280)
        assertTrue(camera.targetX >= scene.bounds.minX + 0.24f)
        assertTrue(camera.targetX <= scene.bounds.maxX - 0.24f)
        assertTrue(camera.targetZ >= scene.bounds.minZ + 0.24f)
        assertTrue(camera.targetZ <= scene.bounds.maxZ - 0.24f)

        // NaN/invalid inputs are ignored safely.
        val beforeYaw = camera.yawDegrees
        val beforeDist = camera.distanceFeet
        assertFalse(camera.orbit(Float.NaN, 10f))
        assertFalse(camera.pan(Float.POSITIVE_INFINITY, 0f, 1280))
        assertFalse(camera.zoom(0f))
        assertTrue(abs(camera.yawDegrees - beforeYaw) < 1e-4f)
        assertTrue(abs(camera.distanceFeet - beforeDist) < 1e-4f)
    }

    @Test
    fun elevatedExteriorModeFramesPortraitRoomsWithoutForcingTopDown() {
        val roomSizes = listOf(12 to 10, 20 to 8, 8 to 20)
        for ((w, d) in roomSizes) {
            val scene = readyScene(baseBlueprint(width = w, height = d, walls = closedBoxWalls(w, d)))
            val camera = Room3dCamera(scene.bounds, scene.collisionGeometry)
            camera.fitToViewport(viewportWidthPx = 720, viewportHeightPx = 1280)

            assertEquals(Room3dCamera.CameraMode.ELEVATED_EXTERIOR, camera.currentMode)
            assertEquals(Room3dCamera.INITIAL_PITCH_DEGREES, camera.pitchDegrees, 1e-3f)
            assertTrue("Pitch should not be forced top-down for ${w}x${d}", camera.pitchDegrees < 55f)
            assertTrue("Eye should be above logical wall top for ${w}x${d}", camera.resolvedEyeY > scene.fullWallHeightFeet)

            // Confirm orbit outside room footprint works at all cardinal angles without clipping walls.
            repeat(12) {
                camera.orbit(deltaXPx = 110f, deltaYPx = 0f)
                assertTrue(camera.resolvedEyeY >= Room3dCamera.MIN_EYE_HEIGHT_FEET)
                assertFalse(
                    "Elevated eye entered collider for ${w}x${d}",
                    isPointInsideAnyInflatedCollider(
                        scene, camera.resolvedEyeX, camera.resolvedEyeY, camera.resolvedEyeZ,
                        Room3dCamera.CAMERA_CLEARANCE_RADIUS_FEET
                    )
                )
            }
        }
    }

    @Test
    fun interiorModeConstrainsEyeInsideFootprintAndWallHeightTransitionIsContinuousWithoutOscillation() {
        val scene = readyScene(baseBlueprint(width = 12, height = 10, walls = closedBoxWalls(12, 10)))
        val camera = Room3dCamera(scene.bounds, scene.collisionGeometry)
        camera.fitToViewport(viewportWidthPx = 720, viewportHeightPx = 1280)

        // Drive smoothly downward in pitch and zoom so we enter interior mode cleanly.
        val clearance = Room3dCamera.CAMERA_CLEARANCE_RADIUS_FEET
        var prevX = camera.resolvedEyeX
        var prevY = camera.resolvedEyeY
        var prevZ = camera.resolvedEyeZ
        var maxStepJump = 0f

        for (step in 0 until 80) {
            camera.zoom(1.03f)
            camera.orbit(deltaXPx = 0f, deltaYPx = -2.0f)
            val dx = camera.resolvedEyeX - prevX
            val dy = camera.resolvedEyeY - prevY
            val dz = camera.resolvedEyeZ - prevZ
            val jump = sqrt(dx * dx + dy * dy + dz * dz)
            if (jump > maxStepJump) maxStepJump = jump
            prevX = camera.resolvedEyeX
            prevY = camera.resolvedEyeY
            prevZ = camera.resolvedEyeZ

            assertTrue(camera.resolvedEyeY >= Room3dCamera.MIN_EYE_HEIGHT_FEET)
            assertFalse(
                "Eye clipped wall at step $step (${camera.resolvedEyeX}, ${camera.resolvedEyeY}, ${camera.resolvedEyeZ})",
                isPointInsideAnyInflatedCollider(scene, camera.resolvedEyeX, camera.resolvedEyeY, camera.resolvedEyeZ, clearance)
            )
        }

        // Now confirm camera is inside the room footprint in INTERIOR mode.
        assertEquals(Room3dCamera.CameraMode.INTERIOR, camera.currentMode)
        assertTrue(camera.resolvedEyeX > scene.bounds.minX + clearance - 1e-2f)
        assertTrue(camera.resolvedEyeX < scene.bounds.maxX - clearance + 1e-2f)
        assertTrue(camera.resolvedEyeZ > scene.bounds.minZ + clearance - 1e-2f)
        assertTrue(camera.resolvedEyeZ < scene.bounds.maxZ - clearance + 1e-2f)

        // Sweep back UP through the transition band (8.45..11.0 ft) in small steps and verify continuity.
        var prevMode = camera.currentMode
        var modeSwitches = 0
        for (step in 0 until 100) {
            camera.orbit(deltaXPx = 0f, deltaYPx = 1.5f)
            camera.zoom(0.975f)
            val dx = camera.resolvedEyeX - prevX
            val dy = camera.resolvedEyeY - prevY
            val dz = camera.resolvedEyeZ - prevZ
            val jump = sqrt(dx * dx + dy * dy + dz * dz)
            if (jump > maxStepJump) maxStepJump = jump
            prevX = camera.resolvedEyeX
            prevY = camera.resolvedEyeY
            prevZ = camera.resolvedEyeZ
            if (camera.currentMode != prevMode) {
                modeSwitches++
                prevMode = camera.currentMode
            }
            assertFalse(
                "Eye clipped wall during upward transition at step $step",
                isPointInsideAnyInflatedCollider(scene, camera.resolvedEyeX, camera.resolvedEyeY, camera.resolvedEyeZ, clearance)
            )
        }
        assertEquals(Room3dCamera.CameraMode.ELEVATED_EXTERIOR, camera.currentMode)
        assertTrue("Expected a single clean mode transition, got $modeSwitches", modeSwitches == 1)
        assertTrue("Unexpected camera jump during transition: $maxStepJump ft", maxStepJump < 2.2f)

        // Test hysteresis: tiny back-and-forth jitter around transitionLowY must not oscillate mode.
        val jitterCam = Room3dCamera(scene.bounds, scene.collisionGeometry)
        jitterCam.fitToViewport(720, 1280)
        // Lower until just above transitionLowY - 0.1 (still inside hysteresis deadband).
        while (jitterCam.resolvedEyeY > scene.fullWallHeightFeet + 0.55f) {
            jitterCam.zoom(1.04f)
            jitterCam.orbit(0f, -1.0f)
        }
        val modeAtBand = jitterCam.currentMode
        var jitterSwitches = 0
        repeat(10) {
            jitterCam.orbit(0f, -0.6f)
            if (jitterCam.currentMode != modeAtBand) jitterSwitches++
            jitterCam.orbit(0f, 0.6f)
            if (jitterCam.currentMode != modeAtBand) jitterSwitches++
        }
        assertEquals("Mode should not oscillate under tiny jitter inside hysteresis band", 0, jitterSwitches)
    }

    @Test
    fun solidOpeningBarriersBlockCameraAcrossDoorwaysAndWindows() {
        val walls = closedBoxWalls(12, 10)
        val openings = listOf(
            BlueprintDoorOpening("door-n", "w-n", offsetInches = 48, widthInches = 48, sortOrder = 0, createdAt = 1L, modifiedAt = 1L),
            BlueprintWindowOpening("win-s", "w-s", offsetInches = 48, widthInches = 48, sortOrder = 1, createdAt = 1L, modifiedAt = 1L)
        )
        val scene = readyScene(baseBlueprint(width = 12, height = 10, walls = walls, openings = openings))
        val camera = Room3dCamera(scene.bounds, scene.collisionGeometry)
        camera.fitToViewport(720, 1280)

        // Enter interior mode at low pitch.
        repeat(40) {
            camera.zoom(1.08f)
            camera.orbit(0f, -3.0f)
        }
        assertEquals(Room3dCamera.CameraMode.INTERIOR, camera.currentMode)

        // Sweep full 360 degrees at low eye height directly toward BOTH doorway (north) and window (south).
        val clearance = Room3dCamera.CAMERA_CLEARANCE_RADIUS_FEET
        for (i in 0 until 72) {
            camera.orbit(deltaXPx = 20f, deltaYPx = 0f)
            camera.updateResolvedEyePosition() // must never bypass sweep clamping
            assertTrue("Eye exited north opening barrier at step $i", camera.resolvedEyeZ > 0.25f + clearance - 0.05f)
            assertTrue("Eye exited south opening barrier at step $i", camera.resolvedEyeZ < 10f - 0.25f - clearance + 0.05f)
            assertFalse(
                "Eye penetrated solid door/window barrier at step $i",
                isPointInsideAnyInflatedCollider(scene, camera.resolvedEyeX, camera.resolvedEyeY, camera.resolvedEyeZ, clearance)
            )
        }

        // Also confirm the doorway and window remain visually open (no solid wall fill across opening).
        val doorMidZ = 0f
        assertFalse(scene.wallPieces.any { it.wallId == "w-n" && it.startX < 6.5f && it.endX > 5.5f && it.topY > 0.5f && abs(it.startZ - doorMidZ) < 0.1f })
        assertFalse(scene.wallPieces.any { it.wallId == "w-s" && it.startX < 6.5f && it.endX > 5.5f && it.topY > 3.5f })
    }

    @Test
    fun diagonalWallInternalPartitionAndFurnitureCollisionsPreventCameraEntry() {
        val walls = closedBoxWalls(14, 12) + listOf(
            // Internal vertical partition down the middle with a doorway gap.
            wall("w-part", 7, 1, 7, 10),
            // Diagonal wall inside right half.
            wall("w-diag", 8, 2, 13, 7)
        )
        val sofa = BlueprintFurnitureItem(
            id = "sofa-mid",
            roomId = "room-1",
            category = BlueprintFurnitureCategory.SOFA,
            cells = listOf(
                BlueprintGridPoint(4, 5),
                BlueprintGridPoint(5, 5),
                BlueprintGridPoint(4, 6),
                BlueprintGridPoint(5, 6)
            ),
            createdAt = 1L,
            modifiedAt = 1L
        )
        val scene = readyScene(baseBlueprint(width = 14, height = 12, walls = walls, furniture = listOf(sofa)))
        val camera = Room3dCamera(scene.bounds, scene.collisionGeometry)
        camera.fitToViewport(720, 1280)

        // Move to interior eye level near room center and orbit/pan aggressively around partition, diagonal wall, and sofa.
        repeat(45) {
            camera.zoom(1.06f)
            camera.orbit(0f, -2.5f)
        }
        val clearance = Room3dCamera.CAMERA_CLEARANCE_RADIUS_FEET
        for (i in 0 until 60) {
            camera.orbit(deltaXPx = 24f, deltaYPx = if (i % 2 == 0) -2f else 2f)
            if (i % 5 == 0) {
                camera.pan(deltaXPx = 40f, deltaYPx = -30f, viewportHeightPx = 1280)
            }
            val eye = camera.computeEyePosition()
            assertTrue(eye.y >= Room3dCamera.MIN_EYE_HEIGHT_FEET)
            assertFalse(
                "Camera entered wall, diagonal wall, corner, or furniture at step $i: $eye",
                isPointInsideAnyInflatedCollider(scene, eye.x, eye.y, eye.z, clearance)
            )
        }
    }

    @Test
    fun tinyRoomAndDegenerateBoundsRemainNumericallySafe() {
        val tinyScene = readyScene(baseBlueprint(width = 1, height = 1, walls = listOf(wall("w1", 0, 0, 1, 0))))
        val tinyCam = Room3dCamera(tinyScene.bounds, tinyScene.collisionGeometry)
        tinyCam.fitToViewport(720, 1280)
        repeat(20) {
            tinyCam.zoom(1.2f)
            tinyCam.orbit(35f, -15f)
            tinyCam.pan(500f, -500f, 1280)
            assertTrue(tinyCam.resolvedEyeX.isFinite())
            assertTrue(tinyCam.resolvedEyeY.isFinite())
            assertTrue(tinyCam.resolvedEyeZ.isFinite())
            assertTrue(tinyCam.resolvedEyeY >= Room3dCamera.MIN_EYE_HEIGHT_FEET)
        }

        // Degenerate zero-sized bounds must not invert ranges or produce NaN.
        val zeroBoundsCam = Room3dCamera(Room3dBounds(0f, 0f, 0f, 0f, 0f, 0f), null)
        zeroBoundsCam.fitToViewport(0, 0)
        zeroBoundsCam.orbit(100f, -1000f)
        zeroBoundsCam.pan(100f, 100f, 0)
        zeroBoundsCam.zoom(2.0f)
        assertTrue(zeroBoundsCam.resolvedEyeX.isFinite())
        assertTrue(zeroBoundsCam.resolvedEyeY.isFinite())
        assertTrue(zeroBoundsCam.resolvedEyeZ.isFinite())
        assertTrue(zeroBoundsCam.resolvedEyeY >= Room3dCamera.MIN_EYE_HEIGHT_FEET)
    }

    @Test
    fun extendedFloorMarginRespectsBoundsCapForLargeRooms() {
        val smallScene = readyScene(baseBlueprint(width = 8, height = 8, walls = listOf(wall("w1", 0, 0, 8, 0))))
        val largeScene = readyScene(baseBlueprint(width = 60, height = 60, walls = listOf(wall("w1", 0, 0, 60, 0))))

        val smallSpan = smallScene.floorMesh.vertices[2 * 6] - smallScene.floorMesh.vertices[0]
        val largeSpan = largeScene.floorMesh.vertices[2 * 6] - largeScene.floorMesh.vertices[0]

        assertEquals(8f + Room3dDisplayDefaults.EXTENDED_FLOOR_MIN_MARGIN_FEET * 2f, smallSpan, 1e-3f)
        assertEquals(60f + Room3dDisplayDefaults.EXTENDED_FLOOR_MAX_MARGIN_FEET * 2f, largeSpan, 1e-3f)
        assertTrue(hypot(largeSpan.toDouble(), largeSpan.toDouble()) > 0.0)
    }
}
