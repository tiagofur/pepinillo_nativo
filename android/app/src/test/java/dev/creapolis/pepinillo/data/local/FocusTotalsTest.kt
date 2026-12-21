package dev.creapolis.pepinillo.data.local

import dev.creapolis.pepinillo.data.local.entity.DailyStatsEntity
import dev.creapolis.pepinillo.data.local.entity.FocusSessionEntity
import org.junit.Assert.assertEquals
import org.junit.Test

/** The counting rule shared by the Panel, calendar and daily_stats (#1169). */
class FocusTotalsTest {

    private val day = dbStartOfDay(System.currentTimeMillis())

    private fun session(seconds: Long, completed: Boolean, mode: String = "Pomodoro", phase: String? = "Work") =
        FocusSessionEntity(
            mode = mode,
            startTime = day + 1_000L,
            endTime = day + 1_000L + seconds * 1_000L,
            durationMillis = seconds * 1_000L,
            phase = phase,
            wasCompleted = completed,
        )

    @Test
    fun `an abandoned session adds time but no session`() {
        val totals = focusTotals(listOf(session(1_500, completed = true), session(300, completed = false)))
        assertEquals(30, totals.minutes)
        assertEquals(1, totals.sessionsCompleted)
    }

    @Test
    fun `seconds add up before truncating to minutes`() {
        assertEquals(0, focusTotals(listOf(session(40, completed = false))).minutes)
        assertEquals(2, focusTotals(List(4) { session(40, completed = false) }).minutes)
    }

    @Test
    fun `breaks never count`() {
        val totals = focusTotals(listOf(session(300, completed = true, phase = "ShortBreak")))
        assertEquals(0L, totals.millis)
        assertEquals(0, totals.sessionsCompleted)
    }

    @Test
    fun `adding a session keeps what the row already had from other devices`() {
        val before = listOf(session(40, completed = false))
        val row = DailyStatsEntity(date = day, totalMinutes = 50, sessionsCompleted = 2, pomodoroMinutes = 50)
            .plus(focusTotals(before), focusTotals(before + session(40, completed = true)))
        assertEquals(51, row.totalMinutes)
        assertEquals(51, row.pomodoroMinutes)
        assertEquals(3, row.sessionsCompleted)
    }
}
