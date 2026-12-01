package dev.creapolis.pepinillo.domain.tasks

/**
 * Retention window for the completion celebration (issue #1067 S1, iOS #1039
 * parity): a just-completed row stays mounted in its Plan list for a beat so
 * the check pop and the animated strikethrough are actually visible before the
 * row exits, with the undo action still available (S2).
 */
object CompletionCelebration {

    /** How long a completed row is held before the list drops it (~0.55 s, mirroring iOS). */
    const val WINDOW_MS = 550L

    /**
     * True when a completed task must stay visible in a non-Completed filter:
     * bucketing already excludes completed tasks, so the celebration set is
     * what holds the row until its window ends.
     */
    fun holds(isCompleted: Boolean, taskId: String, celebratingIds: Set<String>): Boolean =
        isCompleted && taskId in celebratingIds

    /**
     * Sort rank for a completed row: a celebrating row still ranks among the
     * active rows so it never jumps to the bottom mid-celebration (in-place
     * celebration, same as iOS). Once the window ends this reads `true` and the
     * row leaves the list with the normal placement animation.
     */
    fun settled(isCompleted: Boolean, taskId: String, celebratingIds: Set<String>): Boolean =
        isCompleted && taskId !in celebratingIds
}
