package dev.creapolis.pepinillo.presentation

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertTrue
import org.junit.Test

class PhaseColorsTest {
    @Test
    fun `button text stays readable on every phase color`() {
        val modes = listOf(Color(0xFFE84C3D), Color(0xFF2E86DE), Color(0xFF8E44AD), Color(0xFF2EB872))
        val fills = modes + modes.map { it.shortBreakVariant() } + modes.map { it.longBreakVariant() }
        fills.forEach { fill ->
            val lums = listOf(fill.luminance(), fill.readableContentColor().luminance()).sorted()
            val contrast = (lums[1] + 0.05f) / (lums[0] + 0.05f)
            assertTrue("$fill has contrast $contrast", contrast >= 3f)
        }
    }
}
