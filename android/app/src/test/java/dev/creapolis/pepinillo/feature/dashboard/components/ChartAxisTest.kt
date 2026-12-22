package dev.creapolis.pepinillo.feature.dashboard.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A 1-minute week labelled the minutes axis «1 min, 0 min, 0 min, 0 min, 0 min». */
class ChartAxisTest {

    @Test
    fun `axis top rounds up to whole-minute steps`() {
        assertEquals("an empty chart shows an hour", 60, chartAxisMaxMinutes(0))
        assertEquals(4, chartAxisMaxMinutes(1))
        assertEquals(4, chartAxisMaxMinutes(4))
        assertEquals(28, chartAxisMaxMinutes(25))
        assertEquals(120, chartAxisMaxMinutes(120))
    }

    @Test
    fun `every label is a distinct whole minute and the busiest day fits`() {
        for (max in 0..600) {
            val top = chartAxisMaxMinutes(max)
            assertTrue("$max does not fit under $top", max <= top)
            assertEquals("labels for $max are not whole minutes", 0, top % CHART_Y_STEPS)
            val labels = (0..CHART_Y_STEPS).map { top * it / CHART_Y_STEPS }
            assertEquals("labels repeat for $max: $labels", labels.size, labels.toSet().size)
        }
    }

    // #1177: the 30-day points were still on screen when the 7-day labels arrived.
    @Test
    fun `a day without its label never returns an empty text`() {
        val week = listOf("lun", "mar", "mié", "jue", "vie", "sáb", "dom")
        assertEquals("mar", chartDayLabel(week, 1))
        for (index in listOf(-1, 7, 29, 364)) {
            assertTrue("empty label at $index", chartDayLabel(week, index).isNotEmpty())
        }
        assertTrue(chartDayLabel(null, 0).isNotEmpty())
        assertTrue(chartDayLabel(listOf(""), 0).isNotEmpty())
    }
}
