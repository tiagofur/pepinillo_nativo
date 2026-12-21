package dev.creapolis.pepinillo.service

/**
 * What the daily reminder says, decided when it fires (#1119). Pure so the rules are
 * unit-testable without WorkManager; the iOS planner (`DailyReminderPlanner`) applies
 * the same rules at schedule time.
 *
 * - Any activity today — a focus session or a completed task — means no reminder.
 * - Tasks in «Hoy» → name how many are planned.
 * - Otherwise a live streak → protect it.
 * - Otherwise → invite the user to plan the day.
 */
object DailyReminderContent {

    sealed interface Decision {
        /** The user already did something today: stay quiet. */
        data object Skip : Decision

        /** «Tienes N tareas para hoy» — opens Plan. */
        data class TodayTasks(val count: Int) : Decision

        /** «Racha de N días» — opens Focus. */
        data class Streak(val days: Int) : Decision

        /** Nothing planned and no streak: invite to plan — opens Plan. */
        data object PlanInvite : Decision
    }

    fun decide(
        sessionsToday: Int,
        tasksCompletedToday: Int,
        todayTaskCount: Int,
        streakDays: Int,
    ): Decision = when {
        sessionsToday > 0 || tasksCompletedToday > 0 -> Decision.Skip
        todayTaskCount > 0 -> Decision.TodayTasks(todayTaskCount)
        streakDays > 0 -> Decision.Streak(streakDays)
        else -> Decision.PlanInvite
    }
}
