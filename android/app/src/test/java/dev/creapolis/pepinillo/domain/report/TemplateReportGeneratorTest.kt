package dev.creapolis.pepinillo.domain.report

import android.content.Context
import dev.creapolis.pepinillo.R
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TemplateReportGeneratorTest {
    private val context = mockk<Context>(relaxed = true) {
        every { getString(R.string.report_highlight_best_day, any()) } answers { "best:" + secondArg<Array<Any>>()[0] }
        every { getString(R.string.report_insight_pattern, any(), any()) } returns "pattern text"
    }
    private val generator = TemplateReportGenerator(context)

    @Test
    fun `a period without focus names no best day or peak hours`() {
        val report = generator.generate(payload(bestDay = "", peakHours = ""))
        assertEquals(2, report.highlights.size)
        assertTrue(report.insights.none { it.category == "pattern" })
    }

    @Test
    fun `a period with focus names both`() {
        val report = generator.generate(payload(bestDay = "martes", peakHours = "9 AM–11 AM"))
        assertEquals("best:Martes", report.highlights.last())
        assertEquals(listOf("pattern text"), report.insights.filter { it.category == "pattern" }.map { it.text })
    }

    private fun payload(bestDay: String, peakHours: String) = ReportPayload(
        period = "week",
        periodStart = "2026-12-16",
        periodEnd = "2026-12-23",
        summary = ReportSummary(0, 0, 0, 0, 0, 0),
        trends = ReportTrends(0, 0, 0, 0),
        patterns = ReportPatterns(null, peakHours, bestDay, emptyMap()),
        taskBreakdown = emptyList(),
        dailyDistribution = emptyList(),
    )
}
