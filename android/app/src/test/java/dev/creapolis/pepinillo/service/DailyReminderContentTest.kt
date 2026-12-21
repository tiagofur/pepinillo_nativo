package dev.creapolis.pepinillo.service

import dev.creapolis.pepinillo.service.DailyReminderContent.Decision
import org.junit.Assert.assertEquals
import org.junit.Test

/** Daily reminder copy and skip rules (#1119). */
class DailyReminderContentTest {

    @Test
    fun `a focus session today skips the reminder`() {
        assertEquals(
            Decision.Skip,
            DailyReminderContent.decide(sessionsToday = 1, tasksCompletedToday = 0, todayTaskCount = 3, streakDays = 4),
        )
    }

    @Test
    fun `a completed task today skips the reminder even without focus`() {
        assertEquals(
            Decision.Skip,
            DailyReminderContent.decide(sessionsToday = 0, tasksCompletedToday = 1, todayTaskCount = 3, streakDays = 0),
        )
    }

    @Test
    fun `tasks planned for today are named before the streak`() {
        assertEquals(
            Decision.TodayTasks(3),
            DailyReminderContent.decide(sessionsToday = 0, tasksCompletedToday = 0, todayTaskCount = 3, streakDays = 5),
        )
    }

    @Test
    fun `no tasks today falls back to the streak`() {
        assertEquals(
            Decision.Streak(5),
            DailyReminderContent.decide(sessionsToday = 0, tasksCompletedToday = 0, todayTaskCount = 0, streakDays = 5),
        )
    }

    @Test
    fun `no tasks and no streak invites to plan the day`() {
        assertEquals(
            Decision.PlanInvite,
            DailyReminderContent.decide(sessionsToday = 0, tasksCompletedToday = 0, todayTaskCount = 0, streakDays = 0),
        )
    }
}
