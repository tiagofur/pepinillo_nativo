package dev.creapolis.pepinillo.data.local

import dev.creapolis.pepinillo.data.local.entity.DailyStatsEntity
import dev.creapolis.pepinillo.data.local.entity.FocusSessionEntity

/** Work phases count as focus; breaks never do. */
internal val FocusSessionEntity.isWork: Boolean
    get() = phase == null || phase == "Work"

/**
 * The one rule for counting focus (#1169), shared by the Panel, its reviews, the
 * calendar and `daily_stats` (widget, Wear, streak):
 *
 * - **Sessions** are completed work phases (`wasCompleted`, see `ManualStopRule`).
 * - **Time** is all work time, abandoned sessions included, added up in
 *   milliseconds and truncated to minutes once. Rounding each session turned
 *   four 40-second stops into 4 minutes.
 */
internal data class FocusTotals(
    val sessionsCompleted: Int,
    val millis: Long,
    val longestMillis: Long,
    private val millisByMode: Map<String, Long>,
) {
    val minutes: Int get() = (millis / 60_000L).toInt()
    val longestMinutes: Int get() = (longestMillis / 60_000L).toInt()
    fun minutes(mode: String): Int = ((millisByMode[mode] ?: 0L) / 60_000L).toInt()
}

/** Totals for [sessions]; breaks and empty rows are skipped. */
internal fun focusTotals(sessions: List<FocusSessionEntity>): FocusTotals {
    val work = sessions.filter { it.isWork && it.durationMillis > 0L }
    return FocusTotals(
        sessionsCompleted = work.count { it.wasCompleted },
        millis = work.sumOf { it.durationMillis },
        longestMillis = work.maxOfOrNull { it.durationMillis } ?: 0L,
        millisByMode = work.groupBy { it.mode }.mapValues { (_, rows) -> rows.sumOf { it.durationMillis } },
    )
}

/** One row per local day with work sessions, oldest first. */
internal fun dailyFocusStats(sessions: List<FocusSessionEntity>): List<DailyStatsEntity> =
    sessions
        .filter { it.isWork && it.durationMillis > 0L && it.startTime > 0L }
        .sortedBy { it.startTime }
        .groupBy { dbStartOfDay(it.startTime) }
        .map { (day, rows) ->
            DailyStatsEntity(date = day).plus(before = focusTotals(emptyList()), after = focusTotals(rows))
        }

/**
 * Moves this row from [before] to [after]. Applying the difference, instead of
 * replacing the row, keeps focus that only the server knows about (other devices).
 */
internal fun DailyStatsEntity.plus(before: FocusTotals, after: FocusTotals): DailyStatsEntity {
    fun added(mode: String) = after.minutes(mode) - before.minutes(mode)
    return copy(
        totalMinutes = totalMinutes + after.minutes - before.minutes,
        sessionsCompleted = sessionsCompleted + after.sessionsCompleted - before.sessionsCompleted,
        longestSessionMinutes = maxOf(longestSessionMinutes, after.longestMinutes),
        pomodoroMinutes = pomodoroMinutes + added("Pomodoro"),
        flowMinutes = flowMinutes + added("Flow"),
        blocksMinutes = blocksMinutes + added("Blocks"),
        stopwatchMinutes = stopwatchMinutes + added("Chrono"),
    )
}
