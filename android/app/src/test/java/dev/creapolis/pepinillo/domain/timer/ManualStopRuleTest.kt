package dev.creapolis.pepinillo.domain.timer

import dev.creapolis.pepinillo.feature.focus.FocusMode
import org.junit.Assert.assertEquals
import org.junit.Test

/** #1112: which manual stops count as a completed session. */
class ManualStopRuleTest {

    @Test
    fun `only count-up work phases of a minute or more count`() {
        val minute = ManualStopRule.MIN_COMPLETED_MILLIS
        for (mode in FocusMode.entries) for (phase in FocusPhase.entries) for (elapsed in listOf(0L, minute - 1, minute, 3_600_000L)) {
            val expected = (mode == FocusMode.Chrono || mode == FocusMode.Flow) && phase == FocusPhase.Work && elapsed >= minute
            assertEquals("$mode $phase $elapsed", expected, ManualStopRule.countsAsCompleted(mode, phase, elapsed))
        }
    }
}
