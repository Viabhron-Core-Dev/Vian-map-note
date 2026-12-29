package com.example.ui.memorypalace

import androidx.compose.ui.graphics.Color

/**
 * Independent semantic colour tokens for the Memory Palace workspace.
 *
 * Intentionally decoupled from Notes' light sky-blue palette (`NotesSkyPalette`)
 * and from unrelated Habits, Expense, or Calendar accents.
 *
 * Contrast ratios (WCAG 2.1):
 * - OnAccent (#FFFFFF) on Accent (#0369A1): 5.93:1
 * - Accent (#0369A1) on White (#FFFFFF): 5.93:1
 * - OnSoftSurface (#0369A1) on SoftSurface (#E0F2FE): 5.17:1
 * - Accent (#0369A1) on OffWhite (#F8FAFC): 5.67:1
 */
internal object MemoryPalacePalette {
    val Accent = Color(0xFF0369A1)
    val OnAccent = Color.White
    val SoftSurface = Color(0xFFE0F2FE)
    val OnSoftSurface = Color(0xFF0369A1)
    val Border = Color(0xFFBAE6FD)
    val RowFocusedBg = Color(0xFFF0F9FF)
    val InactiveNavContent = Color(0xFF64748B)
    val NavContourBorder = Color(0xFFE2E8F0)
}
