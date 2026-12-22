package dev.creapolis.pepinillo.feature.dashboard.model

enum class AnalyticsPeriod(val label: String) {
    Week("7D"),
    Month("30D"),
    Year("365D"),
}

enum class Trend {
    Up, Down, Neutral
}

data class DailyFocus(
    val dayLabel: String,
    val minutes: Int,
)

data class ModeUsage(
    val modeLabel: String,
    val sessions: Int,
    val totalMinutes: Int,
    val fraction: Float,
)

data class WeeklyReportData(
    val currentWeekMinutes: Int = 0,
    val currentWeekSessions: Int = 0,
    /** Any work time at all, even under a minute or abandoned. */
    val hasFocus: Boolean = false,
    val previousWeekMinutes: Int = 0,
    val previousWeekSessions: Int = 0,
    val dominantMode: String? = null,
    val bestDayName: String? = null,
    val bestDayMinutes: Int = 0,
    val currentStreak: Int = 0,
    val modeDistribution: List<ModeUsage> = emptyList(),
    val weeklyChartData: List<DailyFocus> = emptyList(),
) {
    val minutesDelta: Int get() = currentWeekMinutes - previousWeekMinutes
    val sessionsDelta: Int get() = currentWeekSessions - previousWeekSessions
    val minutesTrend: Trend get() = when {
        minutesDelta > 0 -> Trend.Up
        minutesDelta < 0 -> Trend.Down
        else -> Trend.Neutral
    }
    val sessionsTrend: Trend get() = when {
        sessionsDelta > 0 -> Trend.Up
        sessionsDelta < 0 -> Trend.Down
        else -> Trend.Neutral
    }
}

data class TopTaskUsage(
    val taskId: String,
    val taskTitle: String,
    val totalMinutes: Int,
)

data class MonthlyReportData(
    val currentMonthMinutes: Int = 0,
    val currentMonthSessions: Int = 0,
    /** Any work time at all, even under a minute or abandoned. */
    val hasFocus: Boolean = false,
    val previousMonthMinutes: Int = 0,
    val previousMonthSessions: Int = 0,
    val dominantMode: String? = null,
    val bestWeekLabel: String? = null,
    val bestWeekMinutes: Int = 0,
    val completionRate: Double = 0.0,
    val topTasks: List<TopTaskUsage> = emptyList(),
    val modeDistribution: List<ModeUsage> = emptyList(),
    val monthlyChartData: List<DailyFocus> = emptyList(),
) {
    val minutesDelta: Int get() = currentMonthMinutes - previousMonthMinutes
    val sessionsDelta: Int get() = currentMonthSessions - previousMonthSessions
    val minutesTrend: Trend get() = when {
        minutesDelta > 0 -> Trend.Up
        minutesDelta < 0 -> Trend.Down
        else -> Trend.Neutral
    }
    val sessionsTrend: Trend get() = when {
        sessionsDelta > 0 -> Trend.Up
        sessionsDelta < 0 -> Trend.Down
        else -> Trend.Neutral
    }
}

data class Achievement(
    val id: String,
    @androidx.annotation.StringRes val titleRes: Int,
    val icon: String,
    val isUnlocked: Boolean,
    val progress: Float, // 0.0-1.0
    val progressText: String, // e.g. "3/10"
)

data class DashboardStats(
    val todayMinutes: Int = 0,
    val todaySessions: Int = 0,
    /** Any work time today, even under a minute or abandoned. */
    val todayHasFocus: Boolean = false,
    val weekMinutes: Int = 0,
    val weekSessions: Int = 0,
    val currentStreak: Int = 0,
    val bestStreak: Int = 0,
    val streakProtectionApplied: Boolean = false,
    val longestSessionMinutes: Int = 0,
    val weeklyData: List<DailyFocus> = emptyList(),
    val modeBreakdown: List<ModeUsage> = emptyList(),
    val isLoading: Boolean = true,
    // True when older history rows exist even if the current stats are empty:
    // lets the UI show an error + retry instead of the new-user empty state (P2a).
    val hasHistory: Boolean = false,
    val selectedPeriod: AnalyticsPeriod = AnalyticsPeriod.Week,
    val periodMinutes: Int = 0,
    val periodSessions: Int = 0,
    /** Any work time in the period, even under a minute or abandoned. */
    val periodHasFocus: Boolean = false,
    val chartData: List<DailyFocus> = emptyList(),
    val peakHourRange: String = "",
    val bestDayOfWeek: String = "",
    val focusScore: Int = 0,
    /** False until there are [FOCUS_SCORE_MIN_DAYS] days of focus in all the history. */
    val focusScoreReady: Boolean = true,
    val achievements: List<Achievement> = emptyList(),
    val completionRate: Double = 0.0,
)

data class ReflectionPreviews(
    val weeklyMinutes: Int = 0,
    val weeklySessions: Int = 0,
    val monthlyMinutes: Int = 0,
    val monthlySessions: Int = 0,
)

/** Days of focus before the score says anything useful. */
const val FOCUS_SCORE_MIN_DAYS = 3

val DashboardStats.isEmpty: Boolean
    get() = !todayHasFocus && !periodHasFocus && currentStreak == 0 && bestStreak == 0
