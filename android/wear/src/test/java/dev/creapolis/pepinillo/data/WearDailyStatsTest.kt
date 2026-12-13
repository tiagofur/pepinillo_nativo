package dev.creapolis.pepinillo.data

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Calendar

/** Offline past midnight the tiles kept showing yesterday's minutes and tasks as today's. */
class WearDailyStatsTest {

    private val stats = WearStatsState(totalMinutes = 45, sessions = 3, streak = 6, completedTasks = 3, pendingTasks = 2)

    private fun at(day: Int, hour: Int): Long = Calendar.getInstance().apply {
        clear(); set(2026, Calendar.DECEMBER, day, hour, 0, 0)
    }.timeInMillis

    @Test
    fun `stats from today are shown as they are`() {
        val result = WearDayReset.statsForToday(stats, WearDayReset.startOfDay(at(12, 9)), now = at(12, 23))
        assertEquals(stats, result)
    }

    @Test
    fun `stats from yesterday reset the daily counters and keep the streak`() {
        val result = WearDayReset.statsForToday(stats, WearDayReset.startOfDay(at(12, 22)), now = at(13, 0))
        assertEquals(WearStatsState(totalMinutes = 0, sessions = 0, streak = 6, completedTasks = 0, pendingTasks = -1), result)
    }

    @Test
    fun `a snapshot without a day marker is left alone`() {
        assertEquals(stats, WearDayReset.statsForToday(stats, statsDayStart = 0L, now = at(13, 8)))
    }
}
