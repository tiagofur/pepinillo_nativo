package dev.creapolis.pepinillo.feature.calendar

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Nightlight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import dev.creapolis.pepinillo.R
import dev.creapolis.pepinillo.data.repository.SessionRepository
import dev.creapolis.pepinillo.ui.components.rememberSharedBoundsModifier
import dev.creapolis.pepinillo.ui.localization.localizedModeName
import dev.creapolis.pepinillo.ui.theme.MotionScheme
import dev.creapolis.pepinillo.ui.theme.PepinilloShapeTokens
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.draw.scale
import dev.creapolis.pepinillo.ui.haptics.PepinilloHaptics
import dev.creapolis.pepinillo.ui.theme.isReduceMotionEnabled

/**
 * Calendar.DAY_OF_WEEK value (1 = Sunday … 7 = Saturday) for column [index] (0–6) of the
 * header row, given the locale's [firstDayOfWeek]. The naive `firstDay + index` breaks for
 * Monday-first locales (values 8–13 are not valid day constants), so the sum wraps modulo 7
 * (super-review P2h).
 */
internal fun weekdayForColumn(firstDayOfWeek: Int, index: Int): Int =
    ((firstDayOfWeek + index - 1) % 7) + 1

@Composable
fun CalendarScreen(
    onBack: () -> Unit = {},
    modifier: Modifier = Modifier,
    viewModel: CalendarViewModel = hiltViewModel(),
) {
    val displayedMonth by viewModel.displayedMonth.collectAsState()
    val vibrationEnabled by viewModel.vibrationEnabled.collectAsState()
    val haptic = LocalHapticFeedback.current
    val calendarReduceMotion = isReduceMotionEnabled()
    val selectedDate by viewModel.selectedDate.collectAsState()
    val activityDays by viewModel.activityDays.collectAsState()
    val plannedDays by viewModel.plannedDays.collectAsState()
    val dayDetail by viewModel.dayDetail.collectAsState()

    val calendar = remember { Calendar.getInstance() }
    val monthFormat = remember { SimpleDateFormat("MMMM yyyy", Locale.getDefault()) }
    val weekdaySymbols = remember {
        val cal = Calendar.getInstance()
        val fmt = SimpleDateFormat("EEE", Locale.getDefault())
        val firstDay = cal.firstDayOfWeek
        (0 until 7).map { i ->
            cal.set(Calendar.DAY_OF_WEEK, weekdayForColumn(firstDay, i))
            fmt.format(cal.time)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp),
    ) {
        Spacer(modifier = Modifier.height(16.dp))

        // ── BACK + TITLE ──
        // Title is the shared-bounds target for the Dashboard calendar icon ("calendar-entry")
        // so the icon morphs into it on enter and back on pop (#489).
        val titleSharedModifier = rememberSharedBoundsModifier("calendar-entry")
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.cd_go_back), modifier = Modifier.size(20.dp))
            }
            Text(
                text = stringResource(R.string.calendar_title),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                modifier = titleSharedModifier,
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        // ── MONTH HEADER ──
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = {
                PepinilloHaptics.onControlTap(haptic, vibrationEnabled, light = true)
                viewModel.previousMonth()
            }) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.calendar_prev_month), modifier = Modifier.size(18.dp))
            }
            Text(
                text = monthFormat.format(displayedMonth.time),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            IconButton(onClick = {
                PepinilloHaptics.onControlTap(haptic, vibrationEnabled, light = true)
                viewModel.nextMonth()
            }) {
                Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = stringResource(R.string.calendar_next_month), modifier = Modifier.size(18.dp))
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // ── CALENDAR GRID ──
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(PepinilloShapeTokens.card)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, PepinilloShapeTokens.card)
                .padding(16.dp),
        ) {
            Column {
                // Weekday headers
                Row(modifier = Modifier.fillMaxWidth()) {
                    weekdaySymbols.forEach { symbol ->
                        Text(
                            text = symbol,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                // S5 (#1069): the month grid slides directionally on month change
                // and fades, snapping under Reduce Motion.
                AnimatedContent(
                    targetState = displayedMonth,
                    transitionSpec = {
                        val direction = if (targetState.timeInMillis >= initialState.timeInMillis) 1 else -1
                        if (calendarReduceMotion) {
                            fadeIn(snap()) togetherWith fadeOut(snap())
                        } else {
                            (slideInHorizontally(tween(MotionScheme.DURATION_ONBOARDING)) { full -> direction * full / 3 } +
                                fadeIn(tween(MotionScheme.DURATION_FADE))) togetherWith
                                (slideOutHorizontally(tween(MotionScheme.DURATION_ONBOARDING)) { full -> -direction * full / 3 } +
                                fadeOut(tween(MotionScheme.DURATION_FADE)))
                        }
                    },
                    label = "calendarMonth",
                ) { month ->
                    val daysData = remember(month) {
                        buildCalendarDays(month)
                    }

                    Column {
                    daysData.chunked(7).forEach { week ->
                    Row(modifier = Modifier.fillMaxWidth()) {
                        week.forEach { dayData ->
                            if (dayData == null) {
                                Box(modifier = Modifier.weight(1f).height(48.dp))
                            } else {
                                val dayMillis = dayData.dateMillis
                                val isToday = dayData.isToday
                                val isSelected = selectedDate == dayMillis
                                val hasActivity = activityDays.contains(dayMillis)
                                val isFuture = dayData.isFuture
                                val hasPlans = plannedDays.contains(dayMillis)
                                val plansState = stringResource(R.string.cd_calendar_day_has_plans)
                                val todayState = stringResource(R.string.cd_calendar_today)
                                val activityState = stringResource(R.string.cd_calendar_day_has_activity)

                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .clickable {
                                            PepinilloHaptics.onControlTap(haptic, vibrationEnabled, light = true)
                                            viewModel.selectDay(dayMillis)
                                        }
                                        // Expose selection + day state for TalkBack
                                        // (super-review P2i): today / has-activity are
                                        // conveyed by stateDescription, selection by `selected`.
                                        .semantics {
                                            selected = isSelected
                                            val parts = buildList {
                                                if (isToday) add(todayState)
                                                if (hasActivity) add(activityState)
                                                if (hasPlans) add(plansState)
                                            }
                                            if (parts.isNotEmpty()) {
                                                stateDescription = parts.joinToString(", ")
                                            }
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        // S5 (#1069): the selection fills with an animated
                                        // color and a small pop, travelling between days.
                                        val cellFill by animateColorAsState(
                                            targetValue = if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent,
                                            animationSpec = MotionScheme.standardSpringAware(),
                                            label = "calendarDayFill",
                                        )
                                        val cellPop by animateFloatAsState(
                                            targetValue = if (isSelected) 1.08f else 1f,
                                            animationSpec = MotionScheme.effectsSpringAware(),
                                            label = "calendarDayPop",
                                        )
                                        Box(
                                            modifier = Modifier
                                                .size(34.dp)
                                                .scale(cellPop)
                                                .clip(CircleShape)
                                                .background(cellFill)
                                                .then(
                                                    if (isToday && !isSelected) Modifier
                                                        .border(1.5.dp, MaterialTheme.colorScheme.primary, CircleShape)
                                                    else Modifier
                                                ),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                text = "${dayData.dayNumber}",
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
                                                color = when {
                                                    isSelected -> MaterialTheme.colorScheme.onPrimary
                                                    isFuture -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                                                    isToday -> MaterialTheme.colorScheme.primary
                                                    else -> MaterialTheme.colorScheme.onSurface
                                                },
                                            )
                                        }
                                        // Activity dot
                                        Box(
                                            modifier = Modifier
                                                .size(5.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    when {
                                                        isSelected -> Color.Transparent
                                                        hasActivity -> MaterialTheme.colorScheme.primary
                                                        hasPlans -> MaterialTheme.colorScheme.outline
                                                        else -> Color.Transparent
                                                    },
                                                ),
                                        )
                                    }
                                }
                            }
                        }
                        // Pad incomplete week
                        repeat(7 - week.size) {
                            Box(modifier = Modifier.weight(1f).height(48.dp))
                        }
                    }
                }
                    }
                }
            }
        }

        // ── DAY DETAIL ──
        AnimatedVisibility(
            visible = dayDetail != null,
            enter = MotionScheme.fadeEnter(),
            exit = MotionScheme.fadeExit(),
        ) {
            dayDetail?.let { detail ->
                DayDetailCard(detail, modifier = Modifier.padding(top = 16.dp))
            }
        }

        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
private fun DayDetailCard(detail: DayDetail, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(PepinilloShapeTokens.card)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, PepinilloShapeTokens.card)
            .padding(20.dp),
    ) {
        Text(
            text = detail.dateLabel,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
        )

        if (detail.sessions.isNotEmpty() || detail.taskCount > 0) {
            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                // Time was logged, but less than a minute of it.
                val underMinute = detail.totalMinutes == 0 && detail.sessions.isNotEmpty()
                SummaryItem(value = if (underMinute) "< 1" else "${detail.totalMinutes}", label = stringResource(R.string.calendar_stat_min))
                SummaryItem(value = "${detail.sessionsCompleted}", label = pluralStringResource(R.plurals.calendar_sessions_label, detail.sessionsCompleted))
                SummaryItem(value = "${detail.taskCount}", label = pluralStringResource(R.plurals.calendar_tasks_label, detail.taskCount))
            }
        }

        if (detail.sessions.isNotEmpty()) {
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = stringResource(R.string.calendar_sec_focus_sessions),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(8.dp))
            detail.sessions.forEach { session ->
                SessionRow(session)
            }
        }

        if (detail.tasks.isNotEmpty()) {
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = stringResource(R.string.calendar_sec_tasks),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(8.dp))
            detail.tasks.forEach { task ->
                TaskRow(task)
            }
        }

        if (detail.sessions.isEmpty() && detail.tasks.isEmpty()) {
            Spacer(modifier = Modifier.height(16.dp))
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    Icons.Rounded.Nightlight,
                    contentDescription = null,
                    modifier = Modifier.size(28.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(if (detail.isFuture) R.string.calendar_no_plans else R.string.calendar_no_activity),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun SummaryItem(value: String, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SessionRow(session: SessionSummary) {
    val context = LocalContext.current
    // Respect the system 12/24-hour setting instead of forcing "h:mm a"
    // (super-review P2j — the Calendar half; the Settings picker belongs to another worker).
    val timeFormat = remember { android.text.format.DateFormat.getTimeFormat(context) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = modeIcon(session.mode),
            style = MaterialTheme.typography.bodyLarge,
        )
        Spacer(modifier = Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            // Localized mode name (super-review F3): session.mode is the raw persisted
            // enum name, which must not reach es/pt users untranslated.
            Text(text = localizedModeName(session.mode), style = MaterialTheme.typography.bodyMedium)
            Text(
                text = timeFormat.format(session.startTime),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            text = stringResource(R.string.minutes_format, session.durationMinutes),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun TaskRow(task: TaskSummary) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = if (task.isCompleted) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
            contentDescription = null,
            modifier = Modifier.size(20.dp),
            tint = if (task.isCompleted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = task.title,
            style = MaterialTheme.typography.bodyMedium,
            color = if (task.isCompleted) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            textDecoration = if (task.isCompleted) TextDecoration.LineThrough else TextDecoration.None,
            modifier = Modifier.weight(1f),
        )
        if (task.isDue) {
            Text(
                text = stringResource(R.string.calendar_task_due),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier
                    .clip(PepinilloShapeTokens.badge)
                    .background(MaterialTheme.colorScheme.error.copy(alpha = 0.1f))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
    }
}

private fun modeIcon(mode: String): String = when (mode) {
    "Pomodoro" -> "\uD83C\uDF45"
    "Flow" -> "\uD83C\uDF0A"
    "Blocks" -> "\uD83D\uDCE6"
    "Chrono" -> "\u23F1\uFE0F"
    else -> "\uD83C\uDFAF"
}

private data class CalendarDay(
    val dayNumber: Int,
    val dateMillis: Long,
    val isToday: Boolean,
    val isFuture: Boolean,
)

private fun buildCalendarDays(displayedMonth: Calendar): List<CalendarDay?> {
    val cal = displayedMonth.clone() as Calendar
    cal.set(Calendar.DAY_OF_MONTH, 1)
    cal.set(Calendar.HOUR_OF_DAY, 0)
    cal.set(Calendar.MINUTE, 0)
    cal.set(Calendar.SECOND, 0)
    cal.set(Calendar.MILLISECOND, 0)

    val firstDayOfWeek = cal.firstDayOfWeek
    val dayOfWeek = cal.get(Calendar.DAY_OF_WEEK)
    val leadingEmpty = (dayOfWeek - firstDayOfWeek + 7) % 7
    val daysInMonth = cal.getActualMaximum(Calendar.DAY_OF_MONTH)

    val today = Calendar.getInstance()
    today.set(Calendar.HOUR_OF_DAY, 0); today.set(Calendar.MINUTE, 0)
    today.set(Calendar.SECOND, 0); today.set(Calendar.MILLISECOND, 0)
    val todayMillis = today.timeInMillis

    val days = mutableListOf<CalendarDay?>()
    repeat(leadingEmpty) { days.add(null) }

    for (day in 1..daysInMonth) {
        cal.set(Calendar.DAY_OF_MONTH, day)
        val millis = cal.timeInMillis
        days.add(
            CalendarDay(
                dayNumber = day,
                dateMillis = millis,
                isToday = millis == todayMillis,
                isFuture = millis > todayMillis,
            )
        )
    }

    return days
}
