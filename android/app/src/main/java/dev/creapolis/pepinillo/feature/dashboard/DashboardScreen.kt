package dev.creapolis.pepinillo.feature.dashboard

import dev.creapolis.pepinillo.feature.paywall.PaywallReason
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material3.BadgedBox
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessTime
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.DateRange
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Summarize
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import dev.creapolis.pepinillo.feature.dashboard.components.FocusChart
import dev.creapolis.pepinillo.feature.dashboard.components.ModeBreakdown
import dev.creapolis.pepinillo.feature.dashboard.model.AnalyticsPeriod
import dev.creapolis.pepinillo.feature.dashboard.model.isEmpty
import dev.creapolis.pepinillo.R
import dev.creapolis.pepinillo.ui.components.DashboardSkeleton
import dev.creapolis.pepinillo.ui.components.rememberSharedBoundsModifier
import dev.creapolis.pepinillo.ui.theme.DomainColors
import dev.creapolis.pepinillo.ui.theme.PepinilloTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    modifier: Modifier = Modifier,
    viewModel: DashboardViewModel = hiltViewModel(),
    onCalendarClick: () -> Unit = {},
    onNavigateToPaywall: (PaywallReason) -> Unit = {},
    onStartFocusClick: () -> Unit = {},
    onNavigateToAIReport: () -> Unit = {},
) {
    val stats by viewModel.stats.collectAsState()
    val showWeeklyReview by viewModel.showWeeklyReview.collectAsState()
    val weeklyReport by viewModel.weeklyReport.collectAsState()
    val showMonthlyReview by viewModel.showMonthlyReview.collectAsState()
    val monthlyReport by viewModel.monthlyReport.collectAsState()
    val hasLocalPremium by viewModel.hasLocalPremium.collectAsState()
    val canUseAI by viewModel.canUseAI.collectAsState()

    if (stats.isLoading) {
        Column(
            modifier = modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp, vertical = 16.dp),
        ) {
            Spacer(modifier = Modifier.height(60.dp))
            DashboardSkeleton()
        }
        return
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp),
    ) {
        Spacer(modifier = Modifier.height(16.dp))

        // ── HEADER + TOOLBAR ──
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Text(
                    text = stringResource(R.string.dashboard_title),
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = stringResource(R.string.dashboard_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row {
                TooltipBox(
                    positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
                    tooltip = {
                        PlainTooltip {
                            Text(stringResource(R.string.ai_report_button))
                        }
                    },
                    state = rememberTooltipState()
                ) {
                    IconButton(onClick = {
                        if (canUseAI) onNavigateToAIReport() else onNavigateToPaywall(PaywallReason.AiReport)
                    }) {
                        ProLockedIcon(
                            icon = Icons.Rounded.AutoAwesome,
                            label = stringResource(R.string.ai_report_button),
                            locked = !canUseAI,
                        )
                    }
                }
                TooltipBox(
                    positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
                    tooltip = {
                        PlainTooltip {
                            Text(stringResource(R.string.cd_weekly_review))
                        }
                    },
                    state = rememberTooltipState()
                ) {
                    IconButton(onClick = {
                        if (hasLocalPremium) viewModel.showWeeklyReview() else onNavigateToPaywall(PaywallReason.Reviews)
                    }) {
                        ProLockedIcon(
                            icon = Icons.Rounded.Summarize,
                            label = stringResource(R.string.cd_weekly_review),
                            locked = !hasLocalPremium,
                        )
                    }
                }
                TooltipBox(
                    positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
                    tooltip = {
                        PlainTooltip {
                            Text(stringResource(R.string.cd_monthly_review))
                        }
                    },
                    state = rememberTooltipState()
                ) {
                    IconButton(onClick = {
                        if (hasLocalPremium) viewModel.showMonthlyReview() else onNavigateToPaywall(PaywallReason.Reviews)
                    }) {
                        // #1134: DateRange looked like the Calendar action next to it.
                        ProLockedIcon(
                            icon = Icons.Rounded.Insights,
                            label = stringResource(R.string.cd_monthly_review),
                            locked = !hasLocalPremium,
                        )
                    }
                }
                TooltipBox(
                    positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
                    tooltip = {
                        PlainTooltip {
                            Text(stringResource(R.string.cd_calendar))
                        }
                    },
                    state = rememberTooltipState()
                ) {
                    // Shared-bounds anchor matched by the CalendarScreen title ("calendar-entry")
                    // so the icon morphs into the screen title on navigation (#489).
                    val calendarSharedModifier = rememberSharedBoundsModifier("calendar-entry")
                    IconButton(onClick = onCalendarClick) {
                        Icon(
                            Icons.Rounded.CalendarMonth,
                            contentDescription = stringResource(R.string.cd_calendar),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = calendarSharedModifier,
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(20.dp))

        // ── EMPTY STATE ──
        if (stats.isEmpty) {
            if (stats.hasHistory) {
                // Loaded, but the current stats came back empty while older history
                // exists (stale/missing daily_stats rows): say so and offer a retry
                // instead of telling a returning user to "start focusing".
                StatsUnavailableState(
                    onRetryClick = { viewModel.refresh() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                )
            } else {
                val isSessionActive by viewModel.isSessionActive.collectAsState()
                EmptyDashboardState(
                    onStartFocusClick = onStartFocusClick,
                    isSessionActive = isSessionActive,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                )
            }
            return@Column
        }

        // ── PERIOD PICKER ──
        PeriodPicker(
            selected = stats.selectedPeriod,
            onSelect = { period ->
                if (!hasLocalPremium && period != AnalyticsPeriod.Week) {
                    onNavigateToPaywall(PaywallReason.General)
                } else {
                    viewModel.setPeriod(period)
                }
            },
            isPro = hasLocalPremium,
        )

        Spacer(modifier = Modifier.height(20.dp))

        // ── STREAK HERO ──
        // Streak is the emotional centrepiece of the dashboard — shown prominently
        // above the chart so it anchors the session and motivates continuation.
        StreakHeroCard(
            currentStreak = stats.currentStreak,
            bestStreak = stats.bestStreak,
            streakProtectionApplied = stats.streakProtectionApplied,
            todayMinutes = stats.todayMinutes,
            todaySessions = stats.todaySessions,
            modifier = Modifier.fillMaxWidth(),
        )

        Spacer(modifier = Modifier.height(12.dp))

        // ── SUMMARY CARDS (Focus Time + Sessions) ──
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SummaryCard(
                title = stringResource(R.string.dashboard_focus_time),
                value = formatMinutes(stats.periodMinutes, stats.periodSessions > 0),
                icon = Icons.Rounded.AccessTime,
                modifier = Modifier.weight(1f),
            )
            SummaryCard(
                title = stringResource(R.string.dashboard_sessions),
                value = "${stats.periodSessions}",
                icon = Icons.Rounded.TaskAlt,
                modifier = Modifier.weight(1f),
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        // ── REFLECTION ACTION CARDS ──
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val weeklyPreviewLine = if (!stats.isLoading && (weeklyReport.currentWeekMinutes > 0 || weeklyReport.currentWeekSessions > 0)) {
                pluralStringResource(
                    R.plurals.dashboard_weekly_review_preview,
                    weeklyReport.currentWeekSessions,
                    formatMinutes(weeklyReport.currentWeekMinutes),
                    weeklyReport.currentWeekSessions
                )
            } else {
                stringResource(R.string.dashboard_weekly_review_subtitle)
            }

            ReflectionCard(
                title = stringResource(R.string.cd_weekly_review),
                subtitle = weeklyPreviewLine,
                icon = Icons.Rounded.Summarize,
                tintColor = DomainColors.ReviewWeekly, // Orange
                onClick = {
                    if (hasLocalPremium) viewModel.showWeeklyReview() else onNavigateToPaywall(PaywallReason.Reviews)
                }
            )

            val monthlyPreviewLine = if (!stats.isLoading && stats.selectedPeriod == AnalyticsPeriod.Month && (monthlyReport.currentMonthMinutes > 0 || monthlyReport.currentMonthSessions > 0)) {
                pluralStringResource(
                    R.plurals.dashboard_monthly_review_preview,
                    monthlyReport.currentMonthSessions,
                    formatMinutes(monthlyReport.currentMonthMinutes),
                    monthlyReport.currentMonthSessions
                )
            } else {
                stringResource(R.string.dashboard_monthly_review_subtitle)
            }

            ReflectionCard(
                title = stringResource(R.string.cd_monthly_review),
                subtitle = monthlyPreviewLine,
                icon = Icons.Rounded.DateRange,
                tintColor = DomainColors.ReviewMonthly, // Purple
                onClick = {
                    if (hasLocalPremium) viewModel.showMonthlyReview() else onNavigateToPaywall(PaywallReason.Reviews)
                }
            )
        }

        Spacer(modifier = Modifier.height(28.dp))

        // ── FOCUS CHART ──
        SectionTitle(title = stringResource(R.string.dashboard_focus_minutes))
        Spacer(modifier = Modifier.height(12.dp))

        DashboardCard {
            FocusChart(
                data = stats.chartData,
                accentColor = MaterialTheme.colorScheme.primary,
            )
        }

        Spacer(modifier = Modifier.height(28.dp))

        // ── PRODUCTIVITY PATTERNS ──
        SectionTitle(title = stringResource(R.string.dashboard_patterns))
        Spacer(modifier = Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PatternCard(
                title = stringResource(R.string.dashboard_peak_hours),
                value = stats.peakHourRange.ifEmpty { "\u2013" },
                icon = Icons.Rounded.AccessTime,
                modifier = Modifier.weight(1f),
            )
            PatternCard(
                title = stringResource(R.string.dashboard_best_day),
                value = stats.bestDayOfWeek.ifEmpty { "\u2013" },
                icon = Icons.Rounded.Star,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(modifier = Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PatternCard(
                title = stringResource(R.string.dashboard_focus_score),
                value = stringResource(R.string.dashboard_focus_score_value, stats.focusScore),
                icon = Icons.Rounded.EmojiEvents,
                subtitle = focusScoreQualifier(stats.focusScore)
                    ?.let { stringResource(it) },
                modifier = Modifier.weight(1f),
            )
            // Longest session — was an empty placeholder; now surfaces a computed-but-unshown stat.
            PatternCard(
                title = stringResource(R.string.dashboard_longest_session),
                value = if (stats.longestSessionMinutes > 0) {
                    formatMinutes(stats.longestSessionMinutes)
                } else {
                    "\u2013"
                },
                icon = Icons.Rounded.HourglassTop,
                modifier = Modifier.weight(1f),
            )
        }

        Spacer(modifier = Modifier.height(28.dp))

        // ── MODE BREAKDOWN ──
        if (stats.modeBreakdown.isNotEmpty()) {
            SectionTitle(title = stringResource(R.string.dashboard_focus_modes))
            Spacer(modifier = Modifier.height(12.dp))
            DashboardCard {
                ModeBreakdown(modes = stats.modeBreakdown)
            }
            Spacer(modifier = Modifier.height(28.dp))
        }

        // ── ACHIEVEMENTS ──
        if (stats.achievements.isNotEmpty()) {
            SectionTitle(title = stringResource(R.string.dashboard_achievements))
            Spacer(modifier = Modifier.height(12.dp))
            AchievementsRow(achievements = stats.achievements)
            Spacer(modifier = Modifier.height(28.dp))
        }

        Spacer(modifier = Modifier.height(24.dp))
    }

    // Weekly Review Bottom Sheet
    if (showWeeklyReview) {
        WeeklyReviewSheet(
            report = weeklyReport,
            onDismiss = { viewModel.dismissWeeklyReview() },
        )
    }

    // Monthly Review Bottom Sheet
    if (showMonthlyReview) {
        MonthlyReviewSheet(
            report = monthlyReport,
            onDismiss = { viewModel.dismissMonthlyReview() },
        )
    }
}

// ── Reusable Components ──

internal fun formatCompletionRate(rate: Double): String =
    if (rate == 0.0) "\u2013" else "${(rate * 100).toInt()}%"

@Composable
internal fun formatMinutes(totalMinutes: Int, hasSessions: Boolean = false): String {
    if (totalMinutes == 0 && hasSessions) return stringResource(R.string.duration_under_minute)
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    return if (hours > 0) {
        pluralStringResource(R.plurals.duration_hours, hours, hours) + " " +
            pluralStringResource(R.plurals.duration_minutes, minutes, minutes)
    } else {
        pluralStringResource(R.plurals.duration_minutes, minutes, minutes)
    }
}

/** Maps a 0–100 focus score to a qualitative resource string, or null when not meaningful. */
private fun focusScoreQualifier(score: Int): Int? = when {
    score <= 0 -> null
    score < 40 -> R.string.dashboard_focus_score_qualitative_low
    score < 75 -> R.string.dashboard_focus_score_qualitative_medium
    else -> R.string.dashboard_focus_score_qualitative_high
}

@Preview(showBackground = true)
@Composable
private fun DashboardScreenPreview() {
    PepinilloTheme {
        DashboardScreen()
    }
}

/**
 * Header action icon that shows a small lock while the feature needs Pro
 * (#1134): three of the four day-1 icons opened the paywall with no hint.
 */
@Composable
private fun ProLockedIcon(icon: ImageVector, label: String, locked: Boolean) {
    val description = if (locked) {
        stringResource(R.string.cd_feature_requires_pro, label)
    } else {
        label
    }
    BadgedBox(
        badge = {
            if (locked) {
                Icon(
                    imageVector = Icons.Rounded.Lock,
                    contentDescription = null,
                    modifier = Modifier.size(12.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
    ) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
