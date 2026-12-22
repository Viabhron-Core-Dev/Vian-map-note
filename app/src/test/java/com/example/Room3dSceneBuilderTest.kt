package com.example

import com.example.data.memorypalace.BlueprintDoorOpening
import com.example.data.memorypalace.BlueprintFurnitureCategory
import com.example.data.memorypalace.BlueprintFurnitureItem
import com.example.data.memorypalace.BlueprintGridPoint
import com.example.data.memorypalace.BlueprintOpeningType
import com.example.data.memorypalace.BlueprintRoomDimensions
import com.example.data.memorypalace.BlueprintWall
import com.example.data.memorypalace.BlueprintWindowOpening
import com.example.data.memorypalace.Room3dDisplayDefaults
import com.example.data.memorypalace.Room3dSceneBuilder
import com.example.data.memorypalace.Room3dSceneResult
import com.example.data.memorypalace.Room3dWallPieceRole
import com.example.ui.memorypalace.Room3dCamera
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class Room3dSceneBuilderTest {

    private fun baseBlueprint(
        width: Int = 12,
        height: Int = 10,
        walls: List<BlueprintWall> = emptyList(),
        openings: List<com.example.data.memorypalace.BlueprintWallOpening> = emptyList(),
        furniture: List<BlueprintFurnitureItem> = emptyList()
    ) = com.example.data.memorypalace.RoomBlueprint(
        roomId = "room-1",
        roomName = "Living Room",
        dimensions = BlueprintRoomDimensions(widthGridUnits = width, heightGridUnits = height),
        walls = walls,
        openings = openings,
        createdAt = 1_000L,
        modifiedAt = 2_000L,
        furniture = furniture
    )

    @Test
    fun emptyOrInvalidBlueprintReturnsEmptyStateWithoutFictionalRoom() {
        val emptyResult = Room3dSceneBuilder.buildScene(baseBlueprint())
        assertTrue(emptyResult is Room3dSceneResult.EmptyOrInvalid)

        val invalidDims = Room3dSceneBuilder.buildScene(
            baseBlueprint(
                width = 0,
                height = 10,
                walls = listOf(
                    BlueprintWall(
                        id = "w1", roomId = "room-1",
                        start = BlueprintGridPoint(0, 0),
                        end = BlueprintGridPoint(4, 0),
                        thicknessInches = 6.0, createdAt = 1L, modifiedAt = 1L
                    )
                )
            )
        )
        assertTrue(invalidDims is Room3dSceneResult.EmptyOrInvalid)
    }

    @Test
    fun coordinateConversionPreservesEndpointsThicknessAndIncompleteDiagonalWalls() {
        // Two walls only: one horizontal, one diagonal — missing walls must NOT be auto-closed.
        val walls = listOf(
            BlueprintWall(
                id = "w-top", roomId = "room-1",
                start = BlueprintGridPoint(0, 0),
                end = BlueprintGridPoint(10, 0),
                thicknessInches = 6.0, createdAt = 1L, modifiedAt = 1L
            ),
            BlueprintWall(
                id = "w-diag", roomId = "room-1",
                start = BlueprintGridPoint(10, 0),
                end = BlueprintGridPoint(12, 6),
                thicknessInches = 12.0, createdAt = 1L, modifiedAt = 1L
            )
        )
        val result = Room3dSceneBuilder.buildScene(baseBlueprint(width = 12, height = 8, walls = walls))
        assertTrue(result is Room3dSceneResult.Ready)
        val scene = (result as Room3dSceneResult.Ready).scene

        assertEquals(0f, scene.bounds.minX, 1e-4f)
        assertEquals(0f, scene.bounds.minZ, 1e-4f)
        assertEquals(12f, scene.bounds.maxX, 1e-4f)
        assertEquals(8f, scene.bounds.maxZ, 1e-4f)

        assertEquals(2, scene.wallPieces.size)
        val top = scene.wallPieces.first { it.wallId == "w-top" }
        assertEquals(0f, top.startX, 1e-4f)
        assertEquals(0f, top.startZ, 1e-4f)
        assertEquals(10f, top.endX, 1e-4f)
        assertEquals(0f, top.endZ, 1e-4f)
        assertEquals(0.5f, top.thicknessFeet, 1e-4f)
        assertEquals(Room3dDisplayDefaults.WALL_HEIGHT_FEET, top.topY, 1e-4f)

        val diag = scene.wallPieces.first { it.wallId == "w-diag" }
        assertEquals(10f, diag.startX, 1e-4f)
        assertEquals(0f, diag.startZ, 1e-4f)
        assertEquals(12f, diag.endX, 1e-4f)
        assertEquals(6f, diag.endZ, 1e-4f)
        assertEquals(1.0f, diag.thicknessFeet, 1e-4f)
        assertTrue(scene.openingGaps.isEmpty())
        assertTrue(scene.wallMesh.indexCount > 0)
        assertTrue(scene.wallEdgeLines.vertexCount > 0)
    }

    @Test
    fun doorAndWindowCarveActualGeometricGapsWithoutContinuousWallThroughOpening() {
        val wall = BlueprintWall(
            id = "w1", roomId = "room-1",
            start = BlueprintGridPoint(0, 0),
            end = BlueprintGridPoint(12, 0),
            thicknessInches = 6.0, createdAt = 1L, modifiedAt = 1L
        )
        // Door: 2 ft..4 ft (24 in offset, 24 in width). Window: 7 ft..10 ft (84 in offset, 36 in width).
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

        val result = Room3dSceneBuilder.buildScene(
            baseBlueprint(walls = listOf(wall), openings = listOf(door, window))
        )
        assertTrue(result is Room3dSceneResult.Ready)
        val scene = (result as Room3dSceneResult.Ready).scene

        // Expected pieces:
        // 1) Full [0..2]
        // 2) Door header [2..4], y=[doorHeight..wallHeight] (NO piece from 0..doorHeight)
        // 3) Full [4..7]
        // 4) Window sill [7..10], y=[0..sillHeight]
        // 5) Window header [7..10], y=[headHeight..wallHeight] (NO piece from sill..head)
        // 6) Full [10..12]
        val fullSegments = scene.wallPieces.filter { it.role == Room3dWallPieceRole.FULL_HEIGHT_SEGMENT }
        assertEquals(3, fullSegments.size)
        assertEquals(0f, fullSegments[0].startX, 1e-4f)
        assertEquals(2f, fullSegments[0].endX, 1e-4f)
        assertEquals(4f, fullSegments[1].startX, 1e-4f)
        assertEquals(7f, fullSegments[1].endX, 1e-4f)
        assertEquals(10f, fullSegments[2].startX, 1e-4f)
        assertEquals(12f, fullSegments[2].endX, 1e-4f)

        val doorHeader = scene.wallPieces.single { it.role == Room3dWallPieceRole.DOOR_HEADER }
        assertEquals(2f, doorHeader.startX, 1e-4f)
        assertEquals(4f, doorHeader.endX, 1e-4f)
        assertEquals(Room3dDisplayDefaults.DOOR_HEIGHT_FEET, doorHeader.bottomY, 1e-4f)
        assertEquals(Room3dDisplayDefaults.WALL_HEIGHT_FEET, doorHeader.topY, 1e-4f)

        // Confirm no wall piece fills the doorway floor zone [2.5..3.5] at y = 1.0 ft
        assertFalse(
            scene.wallPieces.any { p ->
                p.startX < 3.5f && p.endX > 2.5f && p.bottomY < 1.0f && p.topY > 1.0f
            }
        )

        val sill = scene.wallPieces.single { it.role == Room3dWallPieceRole.WINDOW_SILL }
        val winHeader = scene.wallPieces.single { it.role == Room3dWallPieceRole.WINDOW_HEADER }
        assertEquals(0f, sill.bottomY, 1e-4f)
        assertEquals(Room3dDisplayDefaults.WINDOW_SILL_HEIGHT_FEET, sill.topY, 1e-4f)
        assertEquals(Room3dDisplayDefaults.WINDOW_HEAD_HEIGHT_FEET, winHeader.bottomY, 1e-4f)
        assertEquals(Room3dDisplayDefaults.WALL_HEIGHT_FEET, winHeader.topY, 1e-4f)

        // Confirm no wall piece fills the window aperture at mid-height
        val midWindowY = (Room3dDisplayDefaults.WINDOW_SILL_HEIGHT_FEET +
            Room3dDisplayDefaults.WINDOW_HEAD_HEIGHT_FEET) * 0.5f
        assertFalse(
            scene.wallPieces.any { p ->
                p.startX < 9.5f && p.endX > 7.5f && p.bottomY < midWindowY && p.topY > midWindowY
            }
        )

        assertEquals(2, scene.openingGaps.size)
        assertEquals(BlueprintOpeningType.DOOR, scene.openingGaps[0].type)
        assertEquals(2f, scene.openingGaps[0].widthFeet, 1e-4f)
        assertEquals(BlueprintOpeningType.WINDOW, scene.openingGaps[1].type)
        assertEquals(3f, scene.openingGaps[1].widthFeet, 1e-4f)
    }

    @Test
    fun furnitureUsesConnectedCellsTranslucentAlphaAndSharedUnitCube() {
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
        val result = Room3dSceneBuilder.buildScene(baseBlueprint(furniture = listOf(lSofa, chair)))
        assertTrue(result is Room3dSceneResult.Ready)
        val scene = (result as Room3dSceneResult.Ready).scene

        assertEquals(2, scene.furnitureGroups.size)
        assertEquals(4, scene.furnitureBoxes.size)

        // Exact unit cell mapping: blueprint (cellX=2, cellY=3) -> world X=[2..3], Z=[3..4]
        val cornerBox = scene.furnitureBoxes.first { it.furnitureId == "f-sofa" && it.cellX == 2 && it.cellY == 3 }
        assertEquals(2f, cornerBox.minX, 1e-4f)
        assertEquals(3f, cornerBox.maxX, 1e-4f)
        assertEquals(3f, cornerBox.minZ, 1e-4f)
        assertEquals(4f, cornerBox.maxZ, 1e-4f)
        assertEquals(0f, cornerBox.minY, 1e-4f)
        assertEquals(Room3dDisplayDefaults.SOFA_HEIGHT_FEET, cornerBox.maxY, 1e-4f)
        assertTrue(cornerBox.fillColor.a in 0.30f..0.45f)
        assertTrue(cornerBox.edgeColor.a > cornerBox.fillColor.a)

        // Shared unit cube: 24 vertices / 36 indices for fill, 24 vertices for 12 wireframe edges.
        assertEquals(24, scene.sharedUnitCubeFill.vertexCount)
        assertEquals(36, scene.sharedUnitCubeFill.indexCount)
        assertEquals(24, scene.sharedUnitCubeEdges.vertexCount)
    }

    @Test
    fun cameraClampsPitchDistanceAndPanAndNeverGoesUnderFloor() {
        val bounds = com.example.data.memorypalace.Room3dBounds(0f, 0f, 0f, 12f, 8f, 10f)
        val camera = Room3dCamera(bounds)
        camera.fitToViewport(viewportWidthPx = 720, viewportHeightPx = 1280)

        assertTrue(camera.pitchDegrees in Room3dCamera.MIN_PITCH_DEGREES..Room3dCamera.MAX_PITCH_DEGREES)
        assertTrue(camera.distanceFeet in camera.minDistanceFeet..camera.maxDistanceFeet)

        // Extreme downward drag must clamp above MIN_PITCH_DEGREES and eye above floor.
        camera.orbit(deltaXPx = 500f, deltaYPx = -5_000f)
        assertEquals(Room3dCamera.MIN_PITCH_DEGREES, camera.pitchDegrees, 1e-3f)
        assertTrue(camera.computeEyePosition().y > 0.5f)

        // Extreme upward drag must clamp below MAX_PITCH_DEGREES.
        camera.orbit(deltaXPx = 0f, deltaYPx = 10_000f)
        assertEquals(Room3dCamera.MAX_PITCH_DEGREES, camera.pitchDegrees, 1e-3f)

        // Extreme pinch zoom clamps inside [minDistanceFeet, maxDistanceFeet].
        camera.zoom(scaleFactor = 100f)
        assertEquals(camera.minDistanceFeet, camera.distanceFeet, 1e-3f)
        assertFalse(camera.zoom(scaleFactor = 0.001f)) // guarded tiny spike
        camera.zoom(scaleFactor = 0.08f)
        camera.zoom(scaleFactor = 0.08f)
        assertEquals(camera.maxDistanceFeet, camera.distanceFeet, 1e-3f)

        // Extreme pan clamps to room bounds + margin.
        camera.pan(deltaXPx = 100_000f, deltaYPx = -100_000f, viewportHeightPx = 1280)
        assertTrue(camera.targetX >= bounds.minX - Room3dCamera.PAN_MARGIN_FEET - 1e-3f)
        assertTrue(camera.targetX <= bounds.maxX + Room3dCamera.PAN_MARGIN_FEET + 1e-3f)
        assertTrue(camera.targetZ >= bounds.minZ - Room3dCamera.PAN_MARGIN_FEET - 1e-3f)
        assertTrue(camera.targetZ <= bounds.maxZ + Room3dCamera.PAN_MARGIN_FEET + 1e-3f)

        // Verify NaN/invalid inputs are ignored safely.
        val beforeYaw = camera.yawDegrees
        val beforeDist = camera.distanceFeet
        assertFalse(camera.orbit(Float.NaN, 10f))
        assertFalse(camera.zoom(0f))
        assertTrue(abs(camera.yawDegrees - beforeYaw) < 1e-4f)
        assertTrue(abs(camera.distanceFeet - beforeDist) < 1e-4f)
    }
}
