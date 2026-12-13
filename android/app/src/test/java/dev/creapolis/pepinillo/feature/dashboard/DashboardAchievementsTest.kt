package dev.creapolis.pepinillo.feature.dashboard

import dev.creapolis.pepinillo.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** The dashboard badges used to carry hard-coded English titles; they must be string resources. */
class DashboardAchievementsTest {

    @Test
    fun `every dashboard badge title is a localized string resource`() {
        val badges = dashboardAchievements(allDays = emptyList(), currentStreak = 0)

        assertEquals(
            listOf(
                R.string.achievement_first_focus_title,
                R.string.achievement_week_warrior_title,
                R.string.achievement_pomodoro_master_title,
                R.string.achievement_deep_diver_title,
                R.string.achievement_century_club_title,
            ),
            badges.map { it.titleRes },
        )
    }

    @Test
    fun `progress text caps at the goal`() {
        val badges = dashboardAchievements(allDays = emptyList(), currentStreak = 9)
        val week = badges.single { it.id == "week_warrior" }
        assertEquals("7/7", week.progressText)
        assertFalse(badges.single { it.id == "first_focus" }.isUnlocked)
    }
}
