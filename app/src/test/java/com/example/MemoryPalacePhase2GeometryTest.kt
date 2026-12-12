package com.example

import com.example.data.memorypalace.BlueprintCoordinateConvention
import com.example.data.memorypalace.BlueprintDoorOpening
import com.example.data.memorypalace.BlueprintGridPoint
import com.example.data.memorypalace.BlueprintOpeningType
import com.example.data.memorypalace.BlueprintRoomDimensions
import com.example.data.memorypalace.BlueprintSegmentRelation
import com.example.data.memorypalace.BlueprintValidationErrorCode
import com.example.data.memorypalace.BlueprintValidationResult
import com.example.data.memorypalace.BlueprintViewportTransform
import com.example.data.memorypalace.BlueprintWall
import com.example.data.memorypalace.BlueprintWindowOpening
import com.example.data.memorypalace.MemoryPalaceBlueprintGeometry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

class MemoryPalacePhase2GeometryTest {

    private fun wall(
        id: String,
        x1: Int,
        y1: Int,
        x2: Int,
        y2: Int,
        thicknessInches: Double = BlueprintCoordinateConvention.DEFAULT_WALL_THICKNESS_INCHES
    ): BlueprintWall = BlueprintWall(
        id = id,
        roomId = "room_1",
        start = BlueprintGridPoint(x1, y1),
        end = BlueprintGridPoint(x2, y2),
        thicknessInches = thicknessInches,
        sortOrder = 0,
        createdAt = 1_000L,
        modifiedAt = 1_000L
    )

    @Test
    fun geo_01_horizontalVerticalAndDiagonalLengthsAndFormatting() {
        assertEquals(12, MemoryPalaceBlueprintGeometry.gridUnitsToInches(1))
        assertEquals(120, MemoryPalaceBlueprintGeometry.gridUnitsToInches(10))

        // Horizontal: 6 grid units = 6 ft = 72 in
        assertEquals(6.0, MemoryPalaceBlueprintGeometry.wallLengthFeet(BlueprintGridPoint(0, 0), BlueprintGridPoint(6, 0)), 1e-6)
        assertEquals(72.0, MemoryPalaceBlueprintGeometry.wallLengthInches(BlueprintGridPoint(0, 0), BlueprintGridPoint(6, 0)), 1e-6)
        assertEquals("6 ft", MemoryPalaceBlueprintGeometry.formatLengthFeet(6.0))

        // Vertical: 8 grid units = 8 ft = 96 in
        assertEquals(8.0, MemoryPalaceBlueprintGeometry.wallLengthFeet(BlueprintGridPoint(2, 1), BlueprintGridPoint(2, 9)), 1e-6)
        assertEquals("8 ft", MemoryPalaceBlueprintGeometry.formatLengthFeet(8.0))

        // Exact 3-4-5 diagonal: 5 ft = 60 in
        assertEquals(5.0, MemoryPalaceBlueprintGeometry.wallLengthFeet(BlueprintGridPoint(0, 0), BlueprintGridPoint(3, 4)), 1e-6)
        assertEquals(60, MemoryPalaceBlueprintGeometry.maxUsableWallLengthInches(BlueprintGridPoint(0, 0), BlueprintGridPoint(3, 4)))
        assertEquals("5 ft", MemoryPalaceBlueprintGeometry.formatLengthFeet(5.0))

        // Non-integer diagonal: (0,0) -> (2,2) = sqrt(8) ft, formatted without rounding stored coords
        val diagLen = MemoryPalaceBlueprintGeometry.wallLengthFeet(BlueprintGridPoint(0, 0), BlueprintGridPoint(2, 2))
        assertEquals(sqrt(8.0), diagLen, 1e-9)
        assertEquals("2.83 ft", MemoryPalaceBlueprintGeometry.formatLengthFeet(diagLen))
        assertEquals(33, MemoryPalaceBlueprintGeometry.maxUsableWallLengthInches(BlueprintGridPoint(0, 0), BlueprintGridPoint(2, 2)))
        assertEquals("3 ft (36 in)", MemoryPalaceBlueprintGeometry.formatInchesReadable(36))
        assertEquals("2 ft 6 in (30 in)", MemoryPalaceBlueprintGeometry.formatInchesReadable(30))
    }

    @Test
    fun geo_02_gridSnappingPositiveZeroAndNegativeCoordinatesAndScreenWorldRoundTrip() {
        // Positive, zero, and negative half-up snapping
        assertEquals(BlueprintGridPoint(0, 0), MemoryPalaceBlueprintGeometry.snapToNearestGridIntersection(0.0, 0.0))
        assertEquals(BlueprintGridPoint(3, 2), MemoryPalaceBlueprintGeometry.snapToNearestGridIntersection(2.6, 2.4))
        assertEquals(BlueprintGridPoint(3, 3), MemoryPalaceBlueprintGeometry.snapToNearestGridIntersection(2.5, 2.5))
        assertEquals(BlueprintGridPoint(0, -1), MemoryPalaceBlueprintGeometry.snapToNearestGridIntersection(-0.4, -0.6))
        assertEquals(BlueprintGridPoint(-2, -3), MemoryPalaceBlueprintGeometry.snapToNearestGridIntersection(-1.6, -2.7))

        // Screen <-> World round-trip with strict 1:1 square transform
        val transform = BlueprintViewportTransform(originScreenX = 120f, originScreenY = 80f, pixelsPerGridUnit = 40f)
        val (sx, sy) = MemoryPalaceBlueprintGeometry.worldToScreen(4.0, 7.0, transform)
        assertEquals(280f, sx, 1e-3f)
        assertEquals(360f, sy, 1e-3f)
        val (wx, wy) = MemoryPalaceBlueprintGeometry.screenToWorld(sx, sy, transform)
        assertEquals(4.0, wx, 1e-6)
        assertEquals(7.0, wy, 1e-6)

        // Clamped snapping stays inside room bounds
        val dims = BlueprintRoomDimensions(10, 8)
        assertEquals(
            BlueprintGridPoint(0, 0),
            MemoryPalaceBlueprintGeometry.snapScreenToClampedGridIntersection(0f, 0f, transform, dims)
        )
        assertEquals(
            BlueprintGridPoint(10, 8),
            MemoryPalaceBlueprintGeometry.snapScreenToClampedGridIntersection(2000f, 2000f, transform, dims)
        )
    }

    @Test
    fun geo_03_wallBoundaryAndZeroLengthAndThicknessValidation() {
        val dims = BlueprintRoomDimensions(12, 10)

        // Valid wall
        assertTrue(
            MemoryPalaceBlueprintGeometry.validateWall(
                start = BlueprintGridPoint(0, 0),
                end = BlueprintGridPoint(12, 0),
                thicknessInches = 6.0,
                dimensions = dims,
                existingWalls = emptyList()
            ).isValid
        )

        // Zero-length wall rejected
        val zero = MemoryPalaceBlueprintGeometry.validateWall(
            start = BlueprintGridPoint(4, 4),
            end = BlueprintGridPoint(4, 4),
            thicknessInches = 6.0,
            dimensions = dims,
            existingWalls = emptyList()
        ) as BlueprintValidationResult.Invalid
        assertEquals(BlueprintValidationErrorCode.ZERO_LENGTH_WALL, zero.code)

        // Negative coordinate out-of-bounds rejected
        val negative = MemoryPalaceBlueprintGeometry.validateWall(
            start = BlueprintGridPoint(-1, 0),
            end = BlueprintGridPoint(4, 0),
            thicknessInches = 6.0,
            dimensions = dims,
            existingWalls = emptyList()
        ) as BlueprintValidationResult.Invalid
        assertEquals(BlueprintValidationErrorCode.OUT_OF_BOUNDS, negative.code)

        // Exceeding room width/height rejected
        val outside = MemoryPalaceBlueprintGeometry.validateWall(
            start = BlueprintGridPoint(0, 0),
            end = BlueprintGridPoint(13, 0),
            thicknessInches = 6.0,
            dimensions = dims,
            existingWalls = emptyList()
        ) as BlueprintValidationResult.Invalid
        assertEquals(BlueprintValidationErrorCode.OUT_OF_BOUNDS, outside.code)

        // Non-finite or out-of-range thickness rejected
        val badThickness = MemoryPalaceBlueprintGeometry.validateWall(
            start = BlueprintGridPoint(0, 0),
            end = BlueprintGridPoint(4, 0),
            thicknessInches = Double.NaN,
            dimensions = dims,
            existingWalls = emptyList()
        ) as BlueprintValidationResult.Invalid
        assertEquals(BlueprintValidationErrorCode.INVALID_WALL_THICKNESS, badThickness.code)
    }

    @Test
    fun geo_04_segmentTopologyDistinguishesSharedEndpointsDuplicatesOverlapsCrossingsAndTJunctions() {
        val dims = BlueprintRoomDimensions(12, 10)
        val wTop = wall("w1", 0, 0, 6, 0)
        val wRight = wall("w2", 6, 0, 6, 4)

        // Connected via exact shared endpoint (6,0)
        assertTrue(MemoryPalaceBlueprintGeometry.areWallsConnected(wTop, wRight))
        assertEquals(
            BlueprintSegmentRelation.SHARED_ENDPOINT_ONLY,
            MemoryPalaceBlueprintGeometry.classifySegmentRelation(wTop.start, wTop.end, wRight.start, wRight.end)
        )
        assertEquals(listOf(wRight), MemoryPalaceBlueprintGeometry.findConnectedWalls(wTop, listOf(wTop, wRight)))

        // Collinear end-to-end continuation sharing (6,0) is allowed
        assertEquals(
            BlueprintSegmentRelation.SHARED_ENDPOINT_ONLY,
            MemoryPalaceBlueprintGeometry.classifySegmentRelation(
                BlueprintGridPoint(0, 0), BlueprintGridPoint(6, 0),
                BlueprintGridPoint(6, 0), BlueprintGridPoint(10, 0)
            )
        )
        assertTrue(
            MemoryPalaceBlueprintGeometry.validateWall(
                BlueprintGridPoint(6, 0), BlueprintGridPoint(10, 0), 6.0, dims, listOf(wTop)
            ).isValid
        )

        // Exact duplicate (same direction or reversed) rejected
        val dupForward = MemoryPalaceBlueprintGeometry.validateWall(
            BlueprintGridPoint(0, 0), BlueprintGridPoint(6, 0), 6.0, dims, listOf(wTop)
        ) as BlueprintValidationResult.Invalid
        assertEquals(BlueprintValidationErrorCode.DUPLICATE_WALL, dupForward.code)

        val dupReverse = MemoryPalaceBlueprintGeometry.validateWall(
            BlueprintGridPoint(6, 0), BlueprintGridPoint(0, 0), 6.0, dims, listOf(wTop)
        ) as BlueprintValidationResult.Invalid
        assertEquals(BlueprintValidationErrorCode.DUPLICATE_WALL, dupReverse.code)

        // Collinear overlapping wall rejected
        val overlap = MemoryPalaceBlueprintGeometry.validateWall(
            BlueprintGridPoint(2, 0), BlueprintGridPoint(8, 0), 6.0, dims, listOf(wTop)
        ) as BlueprintValidationResult.Invalid
        assertEquals(BlueprintValidationErrorCode.OVERLAPPING_WALL, overlap.code)

        // Proper X-crossing diagonal walls rejected
        val diag1 = wall("d1", 0, 0, 4, 4)
        val crossing = MemoryPalaceBlueprintGeometry.validateWall(
            BlueprintGridPoint(0, 4), BlueprintGridPoint(4, 0), 6.0, dims, listOf(diag1)
        ) as BlueprintValidationResult.Invalid
        assertEquals(BlueprintValidationErrorCode.CROSSING_WALL, crossing.code)

        // Mid-wall T-intersection rejected with clear message
        val tJunction = MemoryPalaceBlueprintGeometry.validateWall(
            BlueprintGridPoint(3, 0), BlueprintGridPoint(3, 5), 6.0, dims, listOf(wTop)
        ) as BlueprintValidationResult.Invalid
        assertEquals(BlueprintValidationErrorCode.CROSSING_WALL, tJunction.code)
        assertTrue(tJunction.message.contains("shared grid endpoints"))
    }

    @Test
    fun geo_05_dimensionReductionDetectsBlockingWallsAndOpeningsWithoutMutation() {
        val w1 = wall("w1", 0, 0, 10, 0)
        val w2 = wall("w2", 10, 0, 10, 8)
        val door = BlueprintDoorOpening("o1", "w2", offsetInches = 12, widthInches = 36, createdAt = 1L, modifiedAt = 1L)

        // Non-positive dimensions rejected
        val invalidDims = MemoryPalaceBlueprintGeometry.validateDimensionChange(0, 10, listOf(w1, w2), listOf(door))
        assertTrue(invalidDims is BlueprintValidationResult.Invalid)
        assertEquals(BlueprintValidationErrorCode.INVALID_DIMENSIONS, (invalidDims as BlueprintValidationResult.Invalid).code)

        // Shrinking to 9x8 leaves x=10 walls + attached door out of bounds -> blocked!
        val blocked = MemoryPalaceBlueprintGeometry.validateDimensionChange(9, 8, listOf(w1, w2), listOf(door))
            as BlueprintValidationResult.Invalid
        assertEquals(BlueprintValidationErrorCode.DIMENSION_REDUCTION_BLOCKED, blocked.code)
        assertTrue(blocked.message.contains("2 wall(s)"))
        assertTrue(blocked.message.contains("1 attached opening(s)"))
        assertTrue(blocked.message.contains("10×8 ft"))

        // Exact fit 10x8 succeeds
        assertTrue(MemoryPalaceBlueprintGeometry.validateDimensionChange(10, 8, listOf(w1, w2), listOf(door)).isValid)
    }

    @Test
    fun geo_06_openingBoundsNonOverlapWallShorteningRejectionAndBestOffsetSearch() {
        val w = wall("w1", 0, 0, 10, 0) // 10 ft = 120 in
        val door = BlueprintDoorOpening("o1", "w1", offsetInches = 24, widthInches = 36, createdAt = 1L, modifiedAt = 1L)

        // Valid adjacent window starting right where door ends (offset 60, width 36 -> 60..96)
        assertTrue(
            MemoryPalaceBlueprintGeometry.validateOpening(
                wall = w,
                openingType = BlueprintOpeningType.WINDOW,
                offsetInches = 60,
                widthInches = 36,
                existingOpeningsOnWall = listOf(door)
            ).isValid
        )

        // Overlapping opening rejected (offset 50, width 24 -> 50..74 overlaps 24..60)
        val overlap = MemoryPalaceBlueprintGeometry.validateOpening(
            wall = w,
            openingType = BlueprintOpeningType.WINDOW,
            offsetInches = 50,
            widthInches = 24,
            existingOpeningsOnWall = listOf(door)
        ) as BlueprintValidationResult.Invalid
        assertEquals(BlueprintValidationErrorCode.OVERLAPPING_OPENING, overlap.code)

        // Opening exceeding wall length rejected
        val outOfWall = MemoryPalaceBlueprintGeometry.validateOpening(
            wall = w,
            openingType = BlueprintOpeningType.DOOR,
            offsetInches = 96,
            widthInches = 36,
            existingOpeningsOnWall = emptyList()
        ) as BlueprintValidationResult.Invalid
        assertEquals(BlueprintValidationErrorCode.INVALID_OPENING_BOUNDS, outOfWall.code)

        // Negative offset or width below minimum rejected
        val negOffset = MemoryPalaceBlueprintGeometry.validateOpening(
            wall = w,
            openingType = BlueprintOpeningType.DOOR,
            offsetInches = -1,
            widthInches = 36,
            existingOpeningsOnWall = emptyList()
        ) as BlueprintValidationResult.Invalid
        assertEquals(BlueprintValidationErrorCode.INVALID_OPENING_BOUNDS, negOffset.code)

        val tooNarrow = MemoryPalaceBlueprintGeometry.validateOpening(
            wall = w,
            openingType = BlueprintOpeningType.WINDOW,
            offsetInches = 0,
            widthInches = 6,
            existingOpeningsOnWall = emptyList()
        ) as BlueprintValidationResult.Invalid
        assertEquals(BlueprintValidationErrorCode.INVALID_OPENING_BOUNDS, tooNarrow.code)

        // Shortening wall from 10 ft (120 in) to 4 ft (48 in) invalidates door (24..60) -> rejected!
        val wallShorten = MemoryPalaceBlueprintGeometry.validateWall(
            start = BlueprintGridPoint(0, 0),
            end = BlueprintGridPoint(4, 0),
            thicknessInches = 6.0,
            dimensions = BlueprintRoomDimensions(12, 10),
            existingWalls = listOf(w),
            ignoreWallId = "w1",
            existingOpeningsOnWall = listOf(door)
        ) as BlueprintValidationResult.Invalid
        assertEquals(BlueprintValidationErrorCode.WALL_EDIT_INVALIDATES_OPENINGS, wallShorten.code)

        // Shortening wall to 5 ft (60 in) still fits door (24..60) -> allowed!
        assertTrue(
            MemoryPalaceBlueprintGeometry.validateWall(
                start = BlueprintGridPoint(0, 0),
                end = BlueprintGridPoint(5, 0),
                thicknessInches = 6.0,
                dimensions = BlueprintRoomDimensions(12, 10),
                existingWalls = listOf(w),
                ignoreWallId = "w1",
                existingOpeningsOnWall = listOf(door)
            ).isValid
        )

        // Best offset finder avoids existing opening and returns null if wall is full
        val bestOffset = MemoryPalaceBlueprintGeometry.findBestOpeningOffsetInches(
            wall = w,
            openingType = BlueprintOpeningType.WINDOW,
            widthInches = 36,
            existingOpeningsOnWall = listOf(door),
            preferredCenterInches = 42.0 // centered directly on existing door
        )
        assertNotNull(bestOffset)
        assertTrue(bestOffset!! >= 60)

        val tinyWall = wall("w_small", 0, 0, 2, 0) // 24 in
        assertNull(
            MemoryPalaceBlueprintGeometry.findBestOpeningOffsetInches(
                wall = tinyWall,
                openingType = BlueprintOpeningType.DOOR,
                widthInches = 36,
                existingOpeningsOnWall = emptyList(),
                preferredCenterInches = 12.0
            )
        )

        // Int.MAX_VALUE offset must not overflow signed Int addition to bypass bounds check
        val overflowOffset = MemoryPalaceBlueprintGeometry.validateOpening(
            wall = w,
            openingType = BlueprintOpeningType.DOOR,
            offsetInches = Int.MAX_VALUE,
            widthInches = 36,
            existingOpeningsOnWall = emptyList()
        ) as BlueprintValidationResult.Invalid
        assertEquals(BlueprintValidationErrorCode.INVALID_OPENING_BOUNDS, overflowOffset.code)

        assertEquals("6 in", MemoryPalaceBlueprintGeometry.formatThicknessInches(6.0))
        assertEquals("8.5 in", MemoryPalaceBlueprintGeometry.formatThicknessInches(8.5))

        // Opening world endpoints match wall fraction accurately
        val window = BlueprintWindowOpening("o2", "w1", offsetInches = 60, widthInches = 36, createdAt = 1L, modifiedAt = 1L)
        val (p1, p2) = MemoryPalaceBlueprintGeometry.openingWorldEndpoints(w, window)
        assertEquals(5.0, p1.first, 1e-6)
        assertEquals(0.0, p1.second, 1e-6)
        assertEquals(8.0, p2.first, 1e-6)
        assertEquals(0.0, p2.second, 1e-6)
        assertFalse(MemoryPalaceBlueprintGeometry.areWallsConnected(w, w))
    }
}
