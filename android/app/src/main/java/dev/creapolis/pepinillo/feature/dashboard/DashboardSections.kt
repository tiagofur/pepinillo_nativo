package dev.creapolis.pepinillo.feature.dashboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessTime
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Summarize
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.creapolis.pepinillo.R
import dev.creapolis.pepinillo.feature.dashboard.model.AnalyticsPeriod
import dev.creapolis.pepinillo.feature.dashboard.model.DashboardStats
import dev.creapolis.pepinillo.feature.dashboard.model.MonthlyReportData
import dev.creapolis.pepinillo.feature.dashboard.model.WeeklyReportData
import dev.creapolis.pepinillo.ui.theme.DomainColors

/** Focus time and session totals for the selected period. */
@Composable
internal fun SummaryCards(stats: DashboardStats) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SummaryCard(
            title = stringResource(R.string.dashboard_focus_time),
            value = formatMinutes(stats.periodMinutes, stats.periodHasFocus),
            icon = Icons.Rounded.AccessTime,
            modifier = Modifier.weight(1f).fillMaxHeight(),
        )
        SummaryCard(
            title = stringResource(R.string.dashboard_sessions),
            value = "${stats.periodSessions}",
            icon = Icons.Rounded.TaskAlt,
            modifier = Modifier.weight(1f).fillMaxHeight(),
        )
    }
}

/** Weekly and monthly review rows; [locked] shows they need Pro before the tap (#1134). */
@Composable
internal fun ReviewCards(
    stats: DashboardStats,
    weeklyReport: WeeklyReportData,
    monthlyReport: MonthlyReportData,
    locked: Boolean,
    onWeeklyClick: () -> Unit,
    onMonthlyClick: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val hasWeek = weeklyReport.hasFocus
        ReflectionCard(
            title = stringResource(R.string.cd_weekly_review),
            subtitle = if (hasWeek) {
                pluralStringResource(
                    R.plurals.dashboard_weekly_review_preview,
                    weeklyReport.currentWeekSessions,
                    formatMinutes(weeklyReport.currentWeekMinutes, weeklyReport.hasFocus),
                    weeklyReport.currentWeekSessions,
                )
            } else {
                stringResource(R.string.dashboard_weekly_review_subtitle)
            },
            icon = Icons.Rounded.Summarize,
            tintColor = DomainColors.ReviewWeekly,
            onClick = onWeeklyClick,
            locked = locked,
        )

        val hasMonth = stats.selectedPeriod == AnalyticsPeriod.Month &&
            monthlyReport.hasFocus
        ReflectionCard(
            title = stringResource(R.string.cd_monthly_review),
            subtitle = if (hasMonth) {
                pluralStringResource(
                    R.plurals.dashboard_monthly_review_preview,
                    monthlyReport.currentMonthSessions,
                    formatMinutes(monthlyReport.currentMonthMinutes, monthlyReport.hasFocus),
                    monthlyReport.currentMonthSessions,
                )
            } else {
                stringResource(R.string.dashboard_monthly_review_subtitle)
            },
            icon = Icons.Rounded.Insights,
            tintColor = DomainColors.ReviewMonthly,
            onClick = onMonthlyClick,
            locked = locked,
        )
    }
}
