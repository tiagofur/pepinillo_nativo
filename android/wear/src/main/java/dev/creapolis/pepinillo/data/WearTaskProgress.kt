package dev.creapolis.pepinillo.data

/**
 * «done/total» for today's tasks on the watch (parity with iOS #1028).
 *
 * The total used to be the number of task rows pushed to the watch — only the open
 * ones, capped at 5 — so finishing every task read «3/0» and a busy day never
 * showed more than «x/5». The total is today's completed tasks plus the open ones.
 */
object WearTaskProgress {
    fun totalToday(stats: WearStatsState, visibleOpenTasks: Int): Int {
        val open = if (stats.pendingTasks >= 0) stats.pendingTasks else visibleOpenTasks
        return stats.completedTasks + open
    }
}
