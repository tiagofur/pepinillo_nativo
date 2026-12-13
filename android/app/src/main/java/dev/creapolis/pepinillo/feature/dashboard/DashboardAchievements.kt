package dev.creapolis.pepinillo.feature.dashboard

import dev.creapolis.pepinillo.R
import dev.creapolis.pepinillo.data.local.entity.DailyStatsEntity
import dev.creapolis.pepinillo.feature.dashboard.model.Achievement

/**
 * Dashboard badges (parity with iOS `Achievement`). Titles are string resources so they
 * follow the device language — they were hard-coded English before.
 */
internal fun dashboardAchievements(
    allDays: List<DailyStatsEntity>,
    currentStreak: Int,
): List<Achievement> {
    val totalSessions = allDays.sumOf { it.sessionsCompleted }
    val pomodoroSessions = allDays.count { it.pomodoroMinutes > 0 }
    val flowSessions = allDays.count { it.flowMinutes > 0 }

    fun badge(id: String, titleRes: Int, icon: String, value: Int, goal: Int) = Achievement(
        id = id,
        titleRes = titleRes,
        icon = icon,
        isUnlocked = value >= goal,
        progress = value.coerceAtMost(goal) / goal.toFloat(),
        progressText = "${value.coerceAtMost(goal)}/$goal",
    )

    return listOf(
        badge("first_focus", R.string.achievement_first_focus_title, "🎯", totalSessions, 1),
        badge("week_warrior", R.string.achievement_week_warrior_title, "🔥", currentStreak, 7),
        badge("pomodoro_master", R.string.achievement_pomodoro_master_title, "🌶️", pomodoroSessions, 100),
        badge("deep_diver", R.string.achievement_deep_diver_title, "🤿", flowSessions, 10),
        badge("century_club", R.string.achievement_century_club_title, "💯", totalSessions, 100),
    )
}
