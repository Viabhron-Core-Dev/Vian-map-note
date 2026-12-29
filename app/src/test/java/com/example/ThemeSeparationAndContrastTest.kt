package com.example

import androidx.compose.ui.graphics.Color
import com.example.data.notes.NoteColor
import com.example.ui.memorypalace.MemoryPalacePalette
import com.example.ui.notes.NotesSkyPalette
import com.example.ui.notes.NotesTealAccent
import com.example.ui.theme.SurfaceOffWhite
import com.example.ui.theme.SurfaceWhite
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies independent Notes (light sky-blue) and Memory Palace (dark sky-blue) theme identities,
 * WCAG 2.1 AA contrast compliance (>= 4.5:1), zero teal coupling inside Memory Palace, and
 * preservation of all 9 stored per-note colors.
 */
class ThemeSeparationAndContrastTest {

    private fun relativeLuminance(color: Color): Double {
        fun channel(c: Float): Double {
            val v = c.toDouble()
            return if (v <= 0.03928) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel(color.red) + 0.7152 * channel(color.green) + 0.0722 * channel(color.blue)
    }

    private fun contrastRatio(a: Color, b: Color): Double {
        val la = relativeLuminance(a)
        val lb = relativeLuminance(b)
        val lighter = max(la, lb)
        val darker = min(la, lb)
        return (lighter + 0.05) / (darker + 0.05)
    }

    @Test
    fun notesAndMemoryPalacePalettesAreDistinctAndDecoupledFromTeal() {
        assertEquals(Color(0xFF38BDF8), NotesSkyPalette.Accent)
        assertEquals(Color(0xFF082F49), NotesSkyPalette.OnAccent)
        assertEquals(Color(0xFFE0F2FE), NotesSkyPalette.SoftSurface)
        assertEquals(Color(0xFF0C4A6E), NotesSkyPalette.OnSoftSurface)
        assertEquals(Color(0xFFBAE6FD), NotesSkyPalette.Border)
        assertEquals(Color(0xFF0C4A6E), NotesSkyPalette.SelectedContent)

        assertEquals(Color(0xFF0369A1), MemoryPalacePalette.Accent)
        assertEquals(Color.White, MemoryPalacePalette.OnAccent)
        assertEquals(Color(0xFFE0F2FE), MemoryPalacePalette.SoftSurface)
        assertEquals(Color(0xFF0369A1), MemoryPalacePalette.OnSoftSurface)
        assertEquals(Color(0xFFBAE6FD), MemoryPalacePalette.Border)
        assertEquals(Color(0xFFF0F9FF), MemoryPalacePalette.RowFocusedBg)

        // Independent visual identities
        assertNotEquals(MemoryPalacePalette.Accent, NotesSkyPalette.Accent)
        assertNotEquals(MemoryPalacePalette.Accent, NotesTealAccent)
        assertNotEquals(NotesSkyPalette.Accent, NotesTealAccent)
        // Habits accent remains intact
        assertEquals(Color(0xFF00897B), NotesTealAccent)
    }

    @Test
    fun notesAndMemoryPalacePairingsMeetWcagAaContrast() {
        // Notes light sky-blue must use dark foregrounds (never white on light sky-blue)
        val whiteOnNotesAccent = contrastRatio(Color.White, NotesSkyPalette.Accent)
        assertTrue("Expected white on light sky-blue to fail AA (< 3:1), got $whiteOnNotesAccent", whiteOnNotesAccent < 3.0)

        assertTrue(
            "Notes OnAccent on Accent must be >= 4.5:1",
            contrastRatio(NotesSkyPalette.OnAccent, NotesSkyPalette.Accent) >= 4.5
        )
        assertTrue(
            "Notes OnSoftSurface on SoftSurface must be >= 4.5:1",
            contrastRatio(NotesSkyPalette.OnSoftSurface, NotesSkyPalette.SoftSurface) >= 4.5
        )
        assertTrue(
            "Notes SelectedContent on White must be >= 4.5:1",
            contrastRatio(NotesSkyPalette.SelectedContent, SurfaceWhite) >= 4.5
        )
        assertTrue(
            "Notes OnSoftSurface on Border must be >= 4.5:1",
            contrastRatio(NotesSkyPalette.OnSoftSurface, NotesSkyPalette.Border) >= 4.5
        )

        // Memory Palace dark sky-blue
        assertTrue(
            "Memory Palace OnAccent on Accent must be >= 4.5:1",
            contrastRatio(MemoryPalacePalette.OnAccent, MemoryPalacePalette.Accent) >= 4.5
        )
        assertTrue(
            "Memory Palace Accent on White must be >= 4.5:1",
            contrastRatio(MemoryPalacePalette.Accent, SurfaceWhite) >= 4.5
        )
        assertTrue(
            "Memory Palace OnSoftSurface on SoftSurface must be >= 4.5:1",
            contrastRatio(MemoryPalacePalette.OnSoftSurface, MemoryPalacePalette.SoftSurface) >= 4.5
        )
        assertTrue(
            "Memory Palace Accent on OffWhite must be >= 4.5:1",
            contrastRatio(MemoryPalacePalette.Accent, SurfaceOffWhite) >= 4.5
        )
    }

    @Test
    fun allNineStoredNoteColorsRemainUnchanged() {
        val expected = listOf(
            "white", "red", "orange", "yellow", "green", "blue", "purple", "black", "gray"
        )
        assertEquals(9, NoteColor.orderedColors.size)
        assertEquals(expected, NoteColor.orderedColors.map { it.key })
        assertEquals(NoteColor.YELLOW, NoteColor.DEFAULT)
    }

    @Test
    fun memoryPalaceUiSourcesContainZeroNotesTealOrSkyCoupling() {
        val candidates = listOf(
            File("src/main/java/com/example/ui/memorypalace"),
            File("app/src/main/java/com/example/ui/memorypalace")
        )
        val mpDir = candidates.firstOrNull { it.isDirectory }
            ?: error("Could not locate ui/memorypalace directory from ${File(".").absolutePath}")

        val ktFiles = mpDir.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        assertTrue("Expected Kotlin source files in ${mpDir.path}", ktFiles.isNotEmpty())
        val blockCommentRegex = Regex("""/\*[\s\S]*?\*/""")
        val lineCommentRegex = Regex("""//.*""")
        ktFiles.forEach { file ->
            val codeOnly = file.readText()
                .replace(blockCommentRegex, "")
                .replace(lineCommentRegex, "")
            assertTrue(
                "${file.name} must not import or reference NotesTealAccent",
                !codeOnly.contains("NotesTealAccent")
            )
            assertTrue(
                "${file.name} must not import or reference NotesSkyPalette",
                !codeOnly.contains("NotesSkyPalette")
            )
            assertTrue(
                "${file.name} must not contain legacy teal hex 0xFF00897B",
                !codeOnly.contains("0xFF00897B", ignoreCase = true)
            )
        }
    }
}
