package dev.creapolis.pepinillo.platform

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.CalendarContract
import android.util.Log
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.creapolis.pepinillo.domain.tasks.DayEvent
import java.util.Calendar
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Reads today's visible system-calendar instances as lightweight
 * [DayEvent]s for the «Huecos de hoy» engine (issue #1031 S1/S2).
 *
 * Thin by design: all gap math lives in `domain/tasks/FocusGaps` (fixture-
 * tested); this class is only the CalendarContract mapping. Every visible
 * calendar's instances count as busy time in v1 (assumption A2 of the UX
 * Brief) — visibility is managed by the user in their calendar app. A missing
 * or denied `READ_CALENDAR` yields an empty list and never throws (S2: without
 * the permission nothing fails; the card derives its own permission state).
 */
@Singleton
class SystemCalendarReader @Inject constructor(
    @ApplicationContext private val context: Context,
) {

    fun hasReadPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) ==
            PackageManager.PERMISSION_GRANTED

    /**
     * Today's visible instances, or NULL when the provider failed (round-1
     * review + card dual review: a swallowed failure was indistinguishable
     * from an honest empty day, leaving the brief's error state unreachable).
     * An empty list is a real, granted, empty day.
     */
    fun readDayEvents(nowMillis: Long): List<DayEvent>? {
        if (!hasReadPermission()) return emptyList()

        val dayStart = startOfLocalDay(nowMillis)
        val dayEnd = dayStart + 24 * 60 * 60_000L

        val projection = arrayOf(
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END,
            CalendarContract.Instances.ALL_DAY,
        )
        val events = mutableListOf<DayEvent>()
        try {
            // The Instances provider only registers instances/when/{begin}/{end} —
            // the range MUST travel as path segments (AOSP queryInternal reads
            // them unconditionally; a bare CONTENT_URI throws on device, which a
            // catch-all would mask as "no events" — round-1 review P1).
            context.contentResolver.query(
                Uri.parse(dayInstancesUriString(dayStart, dayEnd)),
                projection,
                "${CalendarContract.Instances.BEGIN} <= ? AND ${CalendarContract.Instances.END} >= ?",
                arrayOf(dayEnd.toString(), dayStart.toString()),
                "${CalendarContract.Instances.BEGIN} ASC",
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    events.add(
                        DayEvent(
                            start = cursor.getLong(0),
                            end = cursor.getLong(1),
                            isAllDay = cursor.getInt(2) != 0,
                        ),
                    )
                }
            }
        } catch (e: Exception) {
            // S2: a provider failure must never break the Plan — but the
            // caller must be able to tell it apart from an empty day (card
            // dual review): log and signal with null.
            Log.w(TAG, "Calendar instances query failed; signalling error", e)
            return null
        }
        return events
    }

    internal fun startOfLocalDay(nowMillis: Long): Long = Calendar.getInstance().apply {
        timeInMillis = nowMillis
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    companion object {
        private const val TAG = "SystemCalendarReader"

        // Canonical CalendarProvider authority — a compile-time constant, so the
        // prefix (and this whole function) stays JVM-testable without Robolectric.
        private const val INSTANCES_WHEN_PREFIX =
            "content://${CalendarContract.AUTHORITY}/instances/when"

        /**
         * `content://com.android.calendar/instances/when/{begin}/{end}` — the
         * 4-segment form the AOSP provider actually serves (round-1 review P1).
         * Pure/JVM-visible so the URI contract has a regression test.
         */
        fun dayInstancesUriString(dayStart: Long, dayEnd: Long): String =
            "$INSTANCES_WHEN_PREFIX/$dayStart/$dayEnd"
    }
}
