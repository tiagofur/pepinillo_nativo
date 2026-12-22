package dev.creapolis.pepinillo.feature.dashboard.components

import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import dev.creapolis.pepinillo.feature.dashboard.model.DailyFocus
import org.junit.Rule
import org.junit.Test

/** #1190: the 30-day chart opened on its oldest days and hid today. */
class FocusChartScrollTest {

    @get:Rule
    val composeRule = createComposeRule()

    private var data by mutableStateOf(emptyList<DailyFocus>())

    @Test
    fun aLongPeriodOpensOnToday() {
        data = daysEndingToday(30)
        showChart()
        waitForTodaysColumn()
    }

    @Test
    fun aLongPeriodThatReplacesAShortOneShowsToday() {
        data = daysEndingToday(7)
        showChart()
        waitForTodaysColumn()

        composeRule.runOnIdle { data = daysEndingToday(30) }
        composeRule.mainClock.advanceTimeBy(2_000)
        composeRule.waitForIdle()
        waitForTodaysColumn()
    }

    private fun showChart() = composeRule.setContent {
        FocusChart(data = data, accentColor = Color.Red, modifier = Modifier.width(360.dp).testTag("chart"))
    }

    /** Only today has focus, so a solid accent area can only be its column. */
    private fun waitForTodaysColumn() = composeRule.waitUntil(5_000) {
        val pixels = composeRule.onNodeWithTag("chart").captureToImage().toPixelMap()
        var red = 0
        for (x in 0 until pixels.width step 2) for (y in 0 until pixels.height step 2) {
            if (pixels[x, y] == Color.Red) red++
        }
        red > 500
    }

    private fun daysEndingToday(count: Int) = List(count) { index ->
        DailyFocus(dayLabel = "d$index", minutes = if (index == count - 1) 60 else 0)
    }
}
