package io.github.mohitgoel188.sessioncompass.ui

import com.intellij.ui.JBColor
import java.awt.Color

/** Theme-aware colors for Claude Code's `/color` names (light, dark variants). */
object SessionColors {
    private val COLORS = linkedMapOf(
        "red" to JBColor(Color(0xC62828), Color(0xEF5350)),
        "orange" to JBColor(Color(0xD84315), Color(0xFF8A50)),
        "yellow" to JBColor(Color(0xA67C00), Color(0xFFD54F)),
        "green" to JBColor(Color(0x2E7D32), Color(0x66BB6A)),
        "cyan" to JBColor(Color(0x00838F), Color(0x4DD0E1)),
        "blue" to JBColor(Color(0x1565C0), Color(0x64B5F6)),
        "purple" to JBColor(Color(0x6A1B9A), Color(0xBA68C8)),
        "pink" to JBColor(Color(0xAD1457), Color(0xF06292)),
    )

    /** Legend and menu order. */
    val NAMES: List<String> = COLORS.keys.toList()

    fun of(name: String?): Color? = name?.lowercase()?.let(COLORS::get)
}
