package dev.creapolis.pepinillo.feature.focus

import dev.creapolis.pepinillo.data.local.preferences.UserPreferences
import dev.creapolis.pepinillo.domain.celebration.Milestone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReminderOfferTest {
    private val prefs = UserPreferences(dailyReminderHour = 8, dailyReminderMinute = 30)

    @Test
    fun `the first session offers the saved reminder time`() {
        assertEquals(ReminderOffer(8, 30), reminderOfferFor(Milestone.FirstSession(), prefs))
    }

    @Test
    fun `no offer when the reminder is already on or for another milestone`() {
        assertNull(reminderOfferFor(Milestone.FirstSession(), prefs.copy(dailyReminderEnabled = true)))
        assertNull(reminderOfferFor(Milestone.StreakDay(7), prefs))
    }
}
