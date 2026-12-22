package dev.creapolis.pepinillo.ui.localization

import android.text.format.DateFormat
import java.text.SimpleDateFormat
import java.util.Locale

/** Day and month in the order the language uses: «Dec 23» in English, «23 dic» in Spanish. */
fun localizedDateFormat(skeleton: String, locale: Locale = Locale.getDefault()): SimpleDateFormat =
    SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, skeleton), locale)
