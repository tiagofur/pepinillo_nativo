package dev.creapolis.pepinillo.domain.timer

import dev.creapolis.pepinillo.feature.focus.FocusMode

/**
 * Whether a session the user stops by hand counts as completed (#1112).
 *
 * Chrono and Flow have no target: stopping them is how they end, so a work phase of at
 * least [MIN_COMPLETED_MILLIS] counts toward today's sessions, the streak and milestones.
 * Before, every manual stop was an abandon and a Chrono-only user never built a streak.
 * Pomodoro and Blocks stopped early are still abandoned; breaks never count. Mirrors
 * `ManualStopRule` on iOS.
 */
object ManualStopRule {
    /** Shorter stops are treated as an accidental start. */
    const val MIN_COMPLETED_MILLIS = 60_000L

    fun countsAsCompleted(mode: FocusMode, phase: FocusPhase, elapsedMillis: Long): Boolean =
        (mode == FocusMode.Chrono || mode == FocusMode.Flow) &&
            phase == FocusPhase.Work &&
            elapsedMillis >= MIN_COMPLETED_MILLIS
}
