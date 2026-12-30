package dev.creapolis.pepinillo.feature.focus

import android.content.Context
import android.text.format.DateFormat
import dev.creapolis.pepinillo.data.local.preferences.UserPreferences
import dev.creapolis.pepinillo.domain.celebration.Milestone
import java.util.Calendar

/** Daily reminder time offered with the first-session celebration (same as iOS). */
data class ReminderOffer(val hour: Int, val minute: Int) {
    /** In the device's 12/24-hour format. */
    fun timeText(context: Context): String {
        val calendar = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
        }
        return DateFormat.getTimeFormat(context).format(calendar.time)
    }
}

/** Only the first session offers it, and only while the reminder is off. */
internal fun reminderOfferFor(milestone: Milestone, prefs: UserPreferences): ReminderOffer? =
    if (milestone is Milestone.FirstSession && !prefs.dailyReminderEnabled) {
        ReminderOffer(prefs.dailyReminderHour, prefs.dailyReminderMinute)
    } else {
        null
    }
