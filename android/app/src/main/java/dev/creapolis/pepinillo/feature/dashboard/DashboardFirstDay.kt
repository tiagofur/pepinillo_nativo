package dev.creapolis.pepinillo.feature.dashboard

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.creapolis.pepinillo.R
import dev.creapolis.pepinillo.feature.dashboard.components.FocusChart
import dev.creapolis.pepinillo.feature.dashboard.model.DashboardStats
import dev.creapolis.pepinillo.feature.dashboard.model.MonthlyReportData
import dev.creapolis.pepinillo.feature.dashboard.model.WeeklyReportData
import dev.creapolis.pepinillo.ui.theme.PepinilloShapeTokens

/**
 * The Panel before the first session (#1134): the same pieces a returning user
 * sees, at zero, in the order iOS shows them. Patterns, modes and achievements
 * wait for data, since they would only list dashes.
 */
@Composable
internal fun FirstDayPanel(
    stats: DashboardStats,
    isSessionActive: Boolean,
    reviewsLocked: Boolean,
    onStartFocusClick: () -> Unit,
    onWeeklyReviewClick: () -> Unit,
    onMonthlyReviewClick: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        StreakHeroCard(
            currentStreak = stats.currentStreak,
            bestStreak = stats.bestStreak,
            streakProtectionApplied = stats.streakProtectionApplied,
            todayMinutes = stats.todayMinutes,
            todaySessions = stats.todaySessions,
            todayHasFocus = stats.todayHasFocus,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(modifier = Modifier.height(12.dp))
        FirstSessionCard(onClick = onStartFocusClick, isSessionActive = isSessionActive)
        Spacer(modifier = Modifier.height(24.dp))

        SectionTitle(title = stringResource(R.string.dashboard_focus_minutes))
        Spacer(modifier = Modifier.height(12.dp))
        DashboardCard {
            FocusChart(data = stats.chartData, accentColor = MaterialTheme.colorScheme.primary)
        }
        Spacer(modifier = Modifier.height(12.dp))
        SummaryCards(stats)
        Spacer(modifier = Modifier.height(16.dp))

        ReviewCards(
            stats = stats,
            weeklyReport = WeeklyReportData(),
            monthlyReport = MonthlyReportData(),
            locked = reviewsLocked,
            onWeeklyClick = onWeeklyReviewClick,
            onMonthlyClick = onMonthlyReviewClick,
        )
        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
private fun FirstSessionCard(onClick: () -> Unit, isSessionActive: Boolean) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(PepinilloShapeTokens.card)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = stringResource(R.string.dashboard_no_sessions),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = stringResource(R.string.dashboard_empty_desc),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(16.dp))
        Button(onClick = onClick) {
            Icon(
                imageVector = Icons.Rounded.PlayArrow,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            // Mid-session, "start my first focus" sent users to a timer that was
            // already running — the same button says so.
            Text(
                stringResource(
                    if (isSessionActive) R.string.dashboard_btn_view_session else R.string.dashboard_btn_start,
                ),
            )
        }
    }
}
