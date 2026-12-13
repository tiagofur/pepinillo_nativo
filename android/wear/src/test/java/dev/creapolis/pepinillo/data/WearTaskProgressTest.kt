package dev.creapolis.pepinillo.data

import org.junit.Assert.assertEquals
import org.junit.Test

class WearTaskProgressTest {

    @Test
    fun `finishing every task reads 3 of 3, not 3 of 0`() {
        val stats = WearStatsState(completedTasks = 3, pendingTasks = 0)
        assertEquals(3, WearTaskProgress.totalToday(stats, visibleOpenTasks = 0))
    }

    @Test
    fun `open tasks beyond the five rows still count`() {
        val stats = WearStatsState(completedTasks = 2, pendingTasks = 9)
        assertEquals(11, WearTaskProgress.totalToday(stats, visibleOpenTasks = 5))
    }

    @Test
    fun `an older phone without the pending count falls back to the visible rows`() {
        val stats = WearStatsState(completedTasks = 1)
        assertEquals(4, WearTaskProgress.totalToday(stats, visibleOpenTasks = 3))
    }
}
