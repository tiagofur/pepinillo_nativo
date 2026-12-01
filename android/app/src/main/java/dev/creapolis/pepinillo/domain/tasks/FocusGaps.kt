package dev.creapolis.pepinillo.domain.tasks

import java.util.Calendar

/**
 * Issue #1031 (S1): the pure «Huecos de hoy» engine — where does a focus
 * block fit between today's calendar events? No CalendarContract here: the
 * caller maps system-provider instances into the lightweight [DayEvent], so
 * the whole rule is testable against
 * contracts/fixtures/focus-gaps-cases-992.json (FocusGapsFixtureTest) without
 * a database or a provider — the same file the iOS suite decodes (the web
 * suite follows, sister issue), closing the #992 Apple-round parity in Android.
 */
data class DayEvent(
    val start: Long,
    val end: Long,
    val isAllDay: Boolean = false,
)

/** One free interval between two merged busy blocks of today. */
data class FocusGap(
    /** The gap start, already truncated to the decision window. */
    val start: Long,
    /** The gap end (= start of the next busy block). */
    val end: Long,
) {
    /** Whole minutes the gap lasts (floored — 24:59 never sells as 25). */
    val durationMinutes: Int
        get() = ((end - start) / 60_000L).toInt()
}

object FocusGaps {

    /** Minimum useful block (shared fixture default): shorter slots are noise. */
    const val MINIMUM_GAP_MINUTES = 25

    /** The card shows at most this many chips (the longest ones). */
    const val MAX_SHOWN = 3

    /** TimeBlock's own ceiling — the launch path clamps to it; the engine only reports real gaps. */
    const val MAX_BLOCK_MINUTES = 480

    /**
     * Compute today's focus gaps.
     *
     * Semantics (contracted by the shared case table, mirrored verbatim from
     * ios/Domain/Models/FocusGaps.swift #992):
     * - gaps run strictly BETWEEN merged busy blocks — nothing before the
     *   first block or after the last one counts, so an empty or single-block
     *   day has no gaps (issue S1's empty-calendar rule);
     * - the decision window starts at max(now, startOfDay(now)): gaps are
     *   truncated to it and dropped when the remainder falls under
     *   [minimumGapMinutes];
     * - overlapping and touching events merge into one busy block; a
     *   zero-duration event is no block at all;
     * - any all-day event makes the whole day busy;
     * - at most [maxShown] gaps survive: the longest ones, then ordered by
     *   start for display.
     */
    fun computeGaps(
        events: List<DayEvent>,
        now: Long,
        minimumGapMinutes: Int = MINIMUM_GAP_MINUTES,
        maxShown: Int = MAX_SHOWN,
    ): List<FocusGap> {
        val dayStart = Calendar.getInstance().apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val windowStart = maxOf(now, dayStart)

        if (events.any { it.isAllDay }) {
            return emptyList() // the whole day is spoken for (S2)
        }

        // Merge overlapping/touching non-empty busy blocks.
        val busy = events
            .filter { it.end > it.start }
            .map { it.start to it.end }
            .sortedBy { it.first }
        val merged = mutableListOf<Pair<Long, Long>>()
        for ((start, end) in busy) {
            val last = merged.lastOrNull()
            if (last != null && start <= last.second) {
                if (end > last.second) {
                    merged[merged.size - 1] = last.first to end
                }
            } else {
                merged.add(start to end)
            }
        }
        if (merged.size < 2) return emptyList()

        // Free intervals strictly between consecutive busy blocks.
        val gaps = mutableListOf<FocusGap>()
        for (i in 0 until merged.size - 1) {
            val gap = FocusGap(
                start = maxOf(merged[i].second, windowStart),
                end = merged[i + 1].first,
            )
            if (gap.durationMinutes >= minimumGapMinutes) {
                gaps.add(gap)
            }
        }

        // The longest maxShown survive, displayed by start.
        return gaps
            .sortedByDescending { it.durationMinutes }
            .take(maxShown)
            .sortedBy { it.start }
    }
}
