package dev.creapolis.pepinillo.feature.dashboard

import dev.creapolis.pepinillo.feature.dashboard.model.FOCUS_SCORE_MIN_DAYS
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import dev.creapolis.pepinillo.domain.timer.TimerStatus
import dev.creapolis.pepinillo.domain.timer.FocusEngine
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.creapolis.pepinillo.core.billing.FeatureGate
import dev.creapolis.pepinillo.data.local.dailyFocusStats
import dev.creapolis.pepinillo.data.local.entity.DailyStatsEntity
import dev.creapolis.pepinillo.domain.streak.StreakProtectionService
import dev.creapolis.pepinillo.data.local.entity.FocusSessionEntity
import dev.creapolis.pepinillo.data.local.focusTotals
import dev.creapolis.pepinillo.data.local.isWork
import dev.creapolis.pepinillo.data.repository.SessionRepository
import dev.creapolis.pepinillo.data.repository.TaskRepository
import dev.creapolis.pepinillo.feature.dashboard.model.Achievement
import dev.creapolis.pepinillo.feature.dashboard.model.AnalyticsPeriod
import dev.creapolis.pepinillo.feature.dashboard.model.DailyFocus
import dev.creapolis.pepinillo.feature.dashboard.model.DashboardStats
import dev.creapolis.pepinillo.feature.dashboard.model.ModeUsage
import dev.creapolis.pepinillo.feature.dashboard.model.MonthlyReportData
import dev.creapolis.pepinillo.feature.dashboard.model.ReflectionPreviews
import dev.creapolis.pepinillo.feature.dashboard.model.TopTaskUsage
import dev.creapolis.pepinillo.feature.dashboard.model.WeeklyReportData
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import javax.inject.Inject

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class DashboardViewModel @Inject constructor(
    private val sessionRepository: SessionRepository,
    private val taskRepository: TaskRepository,
    private val featureGate: FeatureGate,
    focusEngine: FocusEngine,
) : ViewModel() {

    /** A focus session is running or paused (#1134): the empty Panel points to it. */
    val isSessionActive: StateFlow<Boolean> = focusEngine.state
        .map { it.status == TimerStatus.Running || it.status == TimerStatus.Paused }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    val hasLocalPremium: StateFlow<Boolean> = featureGate.subscriptionState.let { flow ->
        kotlinx.coroutines.flow.MutableStateFlow(flow.value.hasLocalPremium).also { mutable ->
            viewModelScope.launch {
                flow.collect { mutable.value = it.hasLocalPremium }
            }
        }
    }

    val canUseAI: StateFlow<Boolean> = featureGate.subscriptionState.let { flow ->
        kotlinx.coroutines.flow.MutableStateFlow(flow.value.canSync).also { mutable ->
            viewModelScope.launch {
                flow.collect { mutable.value = it.canSync }
            }
        }
    }

    private val _selectedPeriod = MutableStateFlow(AnalyticsPeriod.Week)

    private val _showWeeklyReview = MutableStateFlow(false)
    val showWeeklyReview: StateFlow<Boolean> = _showWeeklyReview.asStateFlow()

    private val _showMonthlyReview = MutableStateFlow(false)
    val showMonthlyReview: StateFlow<Boolean> = _showMonthlyReview.asStateFlow()

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    val stats: StateFlow<DashboardStats> = _selectedPeriod.flatMapLatest { period ->
        combine(
            sessionRepository.getAllDaysWithSessions(),
            getSessionsForPeriod(period),
            featureGate.subscriptionState,
        ) { allDays, periodSessions, _ ->
            buildStats(allDays, periodSessions, period)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), DashboardStats())

    val weeklyReport: StateFlow<WeeklyReportData> = combine(
        sessionRepository.getWeekSessions(),
        sessionRepository.getPreviousWeekSessions(),
        sessionRepository.getAllDaysWithSessions(),
        featureGate.subscriptionState,
    ) { currentWeekSessions, previousWeekSessions, allDays, _ ->
        buildWeeklyReport(currentWeekSessions, previousWeekSessions, allDays)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), WeeklyReportData())

    val monthlyReport: StateFlow<MonthlyReportData> = combine(
        sessionRepository.getMonthSessions(),
        sessionRepository.getPreviousMonthSessions(),
    ) { currentMonthSessions, previousMonthSessions ->
        buildMonthlyReport(currentMonthSessions, previousMonthSessions)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), MonthlyReportData())

    val reflectionPreviews: StateFlow<ReflectionPreviews> = combine(
        weeklyReport,
        monthlyReport,
    ) { weekly, monthly ->
        ReflectionPreviews(
            weeklyMinutes = weekly.currentWeekMinutes,
            weeklySessions = weekly.currentWeekSessions,
            monthlyMinutes = monthly.currentMonthMinutes,
            monthlySessions = monthly.currentMonthSessions,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ReflectionPreviews())

    fun setPeriod(period: AnalyticsPeriod) {
        // Free users can only see Week
        // Only users with local premium can access Month/Year analytics
        if (!featureGate.isPro && period != AnalyticsPeriod.Week) {
            return
        }
        _selectedPeriod.value = period
    }

    fun showWeeklyReview() {
        _showWeeklyReview.value = true
    }

    fun dismissWeeklyReview() {
        _showWeeklyReview.value = false
    }

    fun showMonthlyReview() {
        _showMonthlyReview.value = true
    }

    fun dismissMonthlyReview() {
        _showMonthlyReview.value = false
    }

    fun refresh() {
        viewModelScope.launch {
            _isRefreshing.value = true
            // Data is already reactive via Room Flows — brief delay for visual feedback
            kotlinx.coroutines.delay(500)
            _isRefreshing.value = false
        }
    }

    private fun getSessionsForPeriod(period: AnalyticsPeriod): Flow<List<FocusSessionEntity>> = when (period) {
        AnalyticsPeriod.Week -> sessionRepository.getWeekSessions()
        AnalyticsPeriod.Month -> sessionRepository.getMonthSessions()
        AnalyticsPeriod.Year -> sessionRepository.getYearSessions()
    }

    private fun buildStats(
        allDays: List<DailyStatsEntity>,
        periodSessions: List<FocusSessionEntity>,
        period: AnalyticsPeriod,
    ): DashboardStats {
        // Every figure below comes from the same work sessions and the same rule (#1169).
        val workSessions = periodSessions.filter { it.isWork }
        val totals = focusTotals(workSessions)
        val periodStats = dailyFocusStats(workSessions)
        val todayStart = SessionRepository.startOfDay(System.currentTimeMillis())
        val today = periodStats.find { it.date == todayStart }

        val streakResult = StreakProtectionService.computeProtectedStreak(
            history = allDays,
            isPro = featureGate.isPro,
        )
        val streak = streakResult.days
        val bestStreak = sessionRepository.calculateBestStreak(allDays)

        val chartData = buildChartData(periodStats, period)

        // Mode breakdown from raw sessions (accurate, breaks excluded)
        val modeBreakdown = buildModeBreakdownFromSessions(workSessions)

        // Productivity patterns from raw sessions (breaks excluded)
        val peakHours = sessionRepository.computePeakHours(workSessions)
        val bestDay = sessionRepository.computeBestDayOfWeek(periodStats)
        val focusScore = computeFocusScore(periodStats, period)

        // Completion rate from work sessions (rounded to 2 decimal places per spec)
        val rawRate = if (workSessions.isEmpty()) 0.0 else totals.sessionsCompleted.toDouble() / workSessions.size
        val completionRate = kotlin.math.round(rawRate * 100.0) / 100.0

        // Achievements
        val achievements = dashboardAchievements(allDays, streak)

        return DashboardStats(
            todayMinutes = today?.totalMinutes ?: 0,
            todaySessions = today?.sessionsCompleted ?: 0,
            todayHasFocus = today != null,
            weekMinutes = if (period == AnalyticsPeriod.Week) totals.minutes else 0,
            weekSessions = if (period == AnalyticsPeriod.Week) totals.sessionsCompleted else 0,
            currentStreak = streak,
            bestStreak = bestStreak,
            streakProtectionApplied = streakResult.protectionApplied,
            longestSessionMinutes = totals.longestMinutes,
            weeklyData = if (period == AnalyticsPeriod.Week) chartData else emptyList(),
            modeBreakdown = modeBreakdown,
            isLoading = false,
            hasHistory = allDays.isNotEmpty(),
            selectedPeriod = period,
            periodMinutes = totals.minutes,
            periodSessions = totals.sessionsCompleted,
            periodHasFocus = totals.millis > 0,
            chartData = chartData,
            peakHourRange = peakHours,
            bestDayOfWeek = bestDay,
            focusScore = focusScore,
            focusScoreReady = allDays.count { it.sessionsCompleted > 0 } >= FOCUS_SCORE_MIN_DAYS,
            achievements = achievements,
            completionRate = completionRate,
        )
    }

    private fun buildChartData(stats: List<DailyStatsEntity>, period: AnalyticsPeriod): List<DailyFocus> {
        val cal = Calendar.getInstance()
        return when (period) {
            AnalyticsPeriod.Week -> {
                val dayFormat = SimpleDateFormat("EEE", Locale.getDefault())
                (6 downTo 0).map { daysAgo ->
                    cal.time = Date()
                    cal.add(Calendar.DAY_OF_YEAR, -daysAgo)
                    cal.set(Calendar.HOUR_OF_DAY, 0); cal.set(Calendar.MINUTE, 0)
                    cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
                    val dayStart = cal.timeInMillis
                    val dayLabel = dayFormat.format(cal.time)
                    DailyFocus(dayLabel, stats.find { it.date == dayStart }?.totalMinutes ?: 0)
                }
            }
            AnalyticsPeriod.Month -> {
                (29 downTo 0).map { daysAgo ->
                    cal.time = Date()
                    cal.add(Calendar.DAY_OF_YEAR, -daysAgo)
                    cal.set(Calendar.HOUR_OF_DAY, 0); cal.set(Calendar.MINUTE, 0)
                    cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
                    val dayStart = cal.timeInMillis
                    val dayLabel = "${cal.get(Calendar.DAY_OF_MONTH)}"
                    DailyFocus(dayLabel, stats.find { it.date == dayStart }?.totalMinutes ?: 0)
                }
            }
            AnalyticsPeriod.Year -> {
                val monthFormat = SimpleDateFormat("MMM", Locale.getDefault())
                (11 downTo 0).map { monthsAgo ->
                    cal.time = Date()
                    cal.add(Calendar.MONTH, -monthsAgo)
                    cal.set(Calendar.DAY_OF_MONTH, 1)
                    cal.set(Calendar.HOUR_OF_DAY, 0); cal.set(Calendar.MINUTE, 0)
                    cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
                    val monthStart = cal.timeInMillis
                    val monthLabel = monthFormat.format(cal.time)
                    val nextMonth = cal.clone() as Calendar
                    nextMonth.add(Calendar.MONTH, 1)
                    val monthMinutes = stats
                        .filter { it.date >= monthStart && it.date < nextMonth.timeInMillis }
                        .sumOf { it.totalMinutes }
                    DailyFocus(monthLabel, monthMinutes)
                }
            }
        }
    }

    /** Compute mode breakdown from raw sessions for full precision. */
    private fun buildModeBreakdownFromSessions(sessions: List<FocusSessionEntity>): List<ModeUsage> {
        if (sessions.isEmpty()) return emptyList()
        val byMode = sessions.groupBy { it.mode }
        val totalMillis = sessions.sumOf { it.durationMillis }.coerceAtLeast(1)

        return listOf("Pomodoro", "Flow", "Blocks", "Chrono").mapNotNull { mode ->
            val modeSessions = byMode[mode] ?: return@mapNotNull null
            val modeMillis = modeSessions.sumOf { it.durationMillis }
            if (modeMillis == 0L) return@mapNotNull null
            ModeUsage(
                modeLabel = mode,
                sessions = modeSessions.count { it.wasCompleted },
                totalMinutes = (modeMillis / 60_000).toInt(),
                fraction = modeMillis.toFloat() / totalMillis,
            )
        }
    }

    private fun computeFocusScore(stats: List<DailyStatsEntity>, period: AnalyticsPeriod): Int {
        if (stats.isEmpty()) return 0
        // Denominator is the calendar length of the selected window, NOT the number of
        // stats rows — days without a row are rest days, not free consistency points
        // (super-review C3).
        val totalDays = when (period) {
            AnalyticsPeriod.Week -> 7
            AnalyticsPeriod.Month -> 30
            AnalyticsPeriod.Year -> 365
        }
        val daysWithActivity = stats.count { it.sessionsCompleted > 0 }
        val consistencyRate = daysWithActivity.toFloat() / totalDays
        val avgMinutes = stats.sumOf { it.totalMinutes }.toFloat() / totalDays
        val minuteScore = (avgMinutes / 60f).coerceAtMost(1f)
        return ((consistencyRate * 60 + minuteScore * 40)).toInt().coerceIn(0, 100)
    }

    /** Weekly report computed from raw sessions for full accuracy. */
    private fun buildWeeklyReport(
        currentWeekSessions: List<FocusSessionEntity>,
        previousWeekSessions: List<FocusSessionEntity>,
        allDays: List<DailyStatsEntity>,
    ): WeeklyReportData {
        // Filter out break sessions
        val currentWork = currentWeekSessions.filter { it.isWork }
        val previousWork = previousWeekSessions.filter { it.isWork }

        val currentWeekStats = dailyFocusStats(currentWork)
        val currentTotals = focusTotals(currentWork)
        val previousTotals = focusTotals(previousWork)
        val streak = StreakProtectionService.computeProtectedStreak(
            history = allDays,
            isPro = featureGate.isPro,
        ).days

        // Dominant mode from raw sessions (breaks excluded)
        val byMode = currentWork.groupBy { it.mode }
        val modeMillis = byMode.mapValues { (_, sessions) -> sessions.sumOf { it.durationMillis } }
        val dominant = modeMillis.maxByOrNull { it.value }?.takeIf { it.value > 0 }?.key

        // Best day from DailyStats (day-level granularity)
        val dayFormat = SimpleDateFormat("EEEE", Locale.getDefault())
        val cal = Calendar.getInstance()
        val bestDay = currentWeekStats.maxByOrNull { it.totalMinutes }
        val bestDayName = bestDay?.let {
            cal.timeInMillis = it.date
            dayFormat.format(cal.time)
        }

        // Mode distribution from raw sessions (breaks excluded)
        val totalMillis = currentWork.sumOf { it.durationMillis }.coerceAtLeast(1)
        val distribution = listOf("Pomodoro", "Flow", "Blocks", "Chrono").mapNotNull { mode ->
            val modeSessions = byMode[mode] ?: return@mapNotNull null
            val millis = modeSessions.sumOf { it.durationMillis }
            if (millis == 0L) return@mapNotNull null
            ModeUsage(mode, modeSessions.count { it.wasCompleted }, (millis / 60_000).toInt(), millis.toFloat() / totalMillis)
        }

        // Weekly chart (DailyStats for per-day bars)
        val chartDayFormat = SimpleDateFormat("EEE", Locale.getDefault())
        val weeklyChart = (6 downTo 0).map { daysAgo ->
            cal.time = Date()
            cal.add(Calendar.DAY_OF_YEAR, -daysAgo)
            cal.set(Calendar.HOUR_OF_DAY, 0); cal.set(Calendar.MINUTE, 0)
            cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
            val dayStart = cal.timeInMillis
            DailyFocus(chartDayFormat.format(cal.time), currentWeekStats.find { it.date == dayStart }?.totalMinutes ?: 0)
        }

        return WeeklyReportData(
            currentWeekMinutes = currentTotals.minutes,
            currentWeekSessions = currentTotals.sessionsCompleted,
            hasFocus = currentTotals.millis > 0,
            previousWeekMinutes = previousTotals.minutes,
            previousWeekSessions = previousTotals.sessionsCompleted,
            dominantMode = dominant,
            bestDayName = bestDayName,
            bestDayMinutes = bestDay?.totalMinutes ?: 0,
            currentStreak = streak,
            modeDistribution = distribution,
            weeklyChartData = weeklyChart,
        )
    }

    /** Monthly report computed from raw sessions for full accuracy. */
    private suspend fun buildMonthlyReport(
        currentMonthSessions: List<FocusSessionEntity>,
        previousMonthSessions: List<FocusSessionEntity>,
    ): MonthlyReportData {
        // Filter out break sessions
        val currentWork = currentMonthSessions.filter { it.isWork }
        val previousWork = previousMonthSessions.filter { it.isWork }

        val currentMonthStats = dailyFocusStats(currentWork)
        val currentTotals = focusTotals(currentWork)
        val previousTotals = focusTotals(previousWork)

        // Completion rate
        val completionRate =
            if (currentWork.isEmpty()) 0.0 else currentTotals.sessionsCompleted.toDouble() / currentWork.size

        // Dominant mode from raw sessions
        val byMode = currentWork.groupBy { it.mode }
        val modeMillis = byMode.mapValues { (_, sessions) -> sessions.sumOf { it.durationMillis } }
        val dominant = modeMillis.maxByOrNull { it.value }?.takeIf { it.value > 0 }?.key

        // Best week within month
        val cal = Calendar.getInstance()
        val weekTotals = mutableMapOf<Int, Long>()
        for (session in currentWork) {
            cal.timeInMillis = session.startTime
            val weekOfMonth = cal.get(Calendar.WEEK_OF_MONTH)
            weekTotals[weekOfMonth] = (weekTotals[weekOfMonth] ?: 0L) + session.durationMillis
        }
        val bestWeekEntry = weekTotals.maxByOrNull { it.value }
        val bestWeekLabel = bestWeekEntry?.let { "WEEK_LABEL:${it.key}" }
        val bestWeekMinutes = ((bestWeekEntry?.value ?: 0L) / 60_000).toInt()

        // Top 3 tasks by focus time
        val taskMillis = mutableMapOf<String, Long>()
        for (session in currentWork) {
            val taskId = session.linkedTaskId ?: continue
            taskMillis[taskId] = (taskMillis[taskId] ?: 0L) + session.durationMillis
        }
        val topTaskEntries = taskMillis.entries.sortedByDescending { it.value }.take(3)
        val topTasks = topTaskEntries.map { (taskId, millis) ->
            val title = taskRepository.getTaskTitle(taskId)
            TopTaskUsage(
                taskId = taskId,
                taskTitle = title,
                totalMinutes = (millis / 60_000).toInt(),
            )
        }

        // Mode distribution from raw sessions
        val totalMillis = currentWork.sumOf { it.durationMillis }.coerceAtLeast(1)
        val distribution = listOf("Pomodoro", "Flow", "Blocks", "Chrono").mapNotNull { mode ->
            val modeSessions = byMode[mode] ?: return@mapNotNull null
            val millis = modeSessions.sumOf { it.durationMillis }
            if (millis == 0L) return@mapNotNull null
            ModeUsage(mode, modeSessions.count { it.wasCompleted }, (millis / 60_000).toInt(), millis.toFloat() / totalMillis)
        }

        // Monthly chart (DailyStats for per-day bars)
        val chartDayFormat = SimpleDateFormat("d", Locale.getDefault())
        val monthlyChart = (29 downTo 0).map { daysAgo ->
            cal.time = Date()
            cal.add(Calendar.DAY_OF_YEAR, -daysAgo)
            cal.set(Calendar.HOUR_OF_DAY, 0); cal.set(Calendar.MINUTE, 0)
            cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
            val dayStart = cal.timeInMillis
            DailyFocus(chartDayFormat.format(cal.time), currentMonthStats.find { it.date == dayStart }?.totalMinutes ?: 0)
        }

        return MonthlyReportData(
            currentMonthMinutes = currentTotals.minutes,
            currentMonthSessions = currentTotals.sessionsCompleted,
            hasFocus = currentTotals.millis > 0,
            previousMonthMinutes = previousTotals.minutes,
            previousMonthSessions = previousTotals.sessionsCompleted,
            dominantMode = dominant,
            bestWeekLabel = bestWeekLabel,
            bestWeekMinutes = bestWeekMinutes,
            completionRate = completionRate,
            topTasks = topTasks,
            modeDistribution = distribution,
            monthlyChartData = monthlyChart,
        )
    }
}
