package dev.creapolis.pepinillo.ui.localization

import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import dev.creapolis.pepinillo.R

/** The one way the app writes a duration: «45 min», «2 h», «1 h 11 min». */
fun Resources.durationText(totalMinutes: Int): String {
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    val hoursText = getQuantityString(R.plurals.duration_hours, hours, hours)
    val minutesText = getQuantityString(R.plurals.duration_minutes, minutes, minutes)
    return when {
        hours == 0 -> minutesText
        minutes == 0 -> hoursText
        else -> "$hoursText $minutesText"
    }
}

@Composable
fun durationText(totalMinutes: Int): String {
    LocalConfiguration.current // recompose on a language change
    return LocalContext.current.resources.durationText(totalMinutes)
}
