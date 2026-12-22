package dev.creapolis.pepinillo.feature.tasks.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import dev.creapolis.pepinillo.ui.theme.MotionScheme
import dev.creapolis.pepinillo.ui.theme.PepinilloShapeTokens
import dev.creapolis.pepinillo.ui.theme.isReduceMotionEnabled
import dev.creapolis.pepinillo.domain.tasks.TaskPlanning
import dev.creapolis.pepinillo.domain.tasks.DueDateEncoding
import java.util.Calendar
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.AccessTime
import androidx.compose.material.icons.filled.BatteryFull
import androidx.compose.material.icons.filled.Battery3Bar
import androidx.compose.material.icons.filled.Battery1Bar
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Today
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.creapolis.pepinillo.R
import dev.creapolis.pepinillo.ui.localization.localizedDateFormat
import dev.creapolis.pepinillo.feature.tasks.model.EnergyLevel
import dev.creapolis.pepinillo.feature.tasks.model.RecurrenceOption
import dev.creapolis.pepinillo.feature.tasks.model.Task
import dev.creapolis.pepinillo.feature.tasks.model.TaskPriority
import dev.creapolis.pepinillo.feature.tasks.model.labelRes
import dev.creapolis.pepinillo.ui.theme.DomainColors
import dev.creapolis.pepinillo.ui.theme.EnergyColors
import dev.creapolis.pepinillo.ui.theme.priorityColor
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun TaskItem(
    task: Task,
    onToggleCompletion: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtaskProgress: Pair<Int, Int>? = null,
    onStartFocus: () -> Unit = {},
    /**
     * Modifier applied to the task title [Text], so callers can attach a shared-bounds anchor
     * (key `task-analytics-${task.id}`) that morphs into the TaskAnalyticsScreen title (#489).
     */
    titleModifier: Modifier = Modifier,
    isDragging: Boolean = false,
    /** Non-null when Custom sort is active on an active row (#1071). Attached to the inner handle. */
    dragHandleModifier: Modifier? = null,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.8f else 1f,
        animationSpec = MotionScheme.effectsSpring(),
        label = "checkboxScale"
    )

    val checkmarkScale by animateFloatAsState(
        targetValue = if (task.isCompleted) 1f else 0f,
        animationSpec = MotionScheme.effectsSpring(),
        label = "checkmarkScale"
    )

    val checkboxColor by animateColorAsState(
        targetValue = if (task.isCompleted) {
            MaterialTheme.colorScheme.primary
        } else {
            Color.Transparent
        },
        animationSpec = MotionScheme.standardSpring(),
        label = "checkboxBg",
    )

    // Use null to mean "no priority set" — Color.Transparent would render invisible
    val priorityColor = task.priority.priorityColor().takeIf { it != Color.Transparent }

    // "Today" recomputed per row when day-of-year changes (e.g. across midnight).
    // Shared local-zone normalization (C1) — due dates are stored as local midnight.
    val todayNorm = remember(Calendar.getInstance().get(Calendar.DAY_OF_YEAR)) {
        DueDateEncoding.normalizedLocalDate(System.currentTimeMillis())
    }

    val cdMarkIncomplete = stringResource(R.string.cd_mark_incomplete, task.title)
    val cdMarkComplete = stringResource(R.string.cd_mark_complete, task.title)
    val cdDragReorder = stringResource(R.string.cd_drag_reorder_task, task.title)
    val reduceMotion = isReduceMotionEnabled()
    val showDragHandle = dragHandleModifier != null && !task.isCompleted
    val isDueToday = task.dueDate != null && isDueTodayMs(task.dueDate, todayNorm)

    val isOverdue = task.dueDate != null && isBeforeTodayMs(task.dueDate, todayNorm)

    val isScheduledToday = task.scheduledForToday

    val checkboxBorderColor = when {
        task.isCompleted -> MaterialTheme.colorScheme.primary
        priorityColor != null -> priorityColor
        else -> MaterialTheme.colorScheme.outline
    }

    val rowBackground by animateColorAsState(
        targetValue = when {
            task.isCompleted -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.28f)
            isOverdue -> MaterialTheme.colorScheme.error.copy(alpha = 0.06f)
            isDueToday -> DomainColors.DueToday.copy(alpha = 0.06f)
            isScheduledToday -> MaterialTheme.colorScheme.primary.copy(alpha = 0.06f)
            else -> Color.Transparent
        },
        animationSpec = tween(MotionScheme.DURATION_COLOR_SLOW),
        label = "taskRowBg",
    )

    val rowBorderColor by animateColorAsState(
        targetValue = when {
            isDragging -> MaterialTheme.colorScheme.primary
            task.isCompleted -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.2f)
            isOverdue -> MaterialTheme.colorScheme.error.copy(alpha = 0.35f)
            isDueToday -> DomainColors.DueToday.copy(alpha = 0.35f)
            isScheduledToday -> MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
            else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
        },
        animationSpec = if (reduceMotion) snap() else tween(MotionScheme.DURATION_COLOR_SLOW),
        label = "taskRowBorder",
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Max)
            .border(
                width = 1.dp,
                color = rowBorderColor,
                shape = MaterialTheme.shapes.medium
            )
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.surface)
            .background(rowBackground)
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Priority bar (left side indicator, glued to the left edge)
        if (priorityColor != null && !task.isCompleted) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .width(5.dp)
                    .background(priorityColor)
            )
        }

        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .padding(
                    start = if (priorityColor != null && !task.isCompleted) 12.dp else 16.dp,
                    end = if (showDragHandle) 4.dp else 16.dp,
                    top = 12.dp,
                    bottom = 12.dp
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Circular checkbox — visual 24dp, touch target 48dp
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clickable(
                        interactionSource = interactionSource,
                        indication = null,
                        onClick = {
                            onToggleCompletion()
                        }
                    )
                    .semantics {
                        role = Role.Checkbox
                        contentDescription = if (task.isCompleted) cdMarkIncomplete else cdMarkComplete
                    },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .scale(scale)
                        .clip(CircleShape)
                        .background(checkboxColor)
                        .then(
                            if (!task.isCompleted) {
                                Modifier.border(
                                    width = 2.dp,
                                    color = checkboxBorderColor,
                                    shape = CircleShape,
                                )
                            } else {
                                Modifier
                            },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (checkmarkScale > 0.01f) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = stringResource(R.string.cd_completed),
                            modifier = Modifier
                                .size(16.dp)
                                .scale(checkmarkScale),
                            tint = MaterialTheme.colorScheme.onPrimary,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.width(4.dp))

            // Task content
            Column(modifier = Modifier.weight(1f)) {
                val textColor by animateColorAsState(
                    targetValue = if (task.isCompleted) {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    animationSpec = tween(MotionScheme.DURATION_COLOR_SLOW),
                    label = "textColor"
                )

                // #1067 S1: the strikethrough draws left→right as an animation —
                // Compose has no animatable textDecoration, and the held row
                // (~0.55 s) is exactly where this motion is visible. Reads the
                // system Reduce-motion flag itself (snap under RM).
                val strikeProgress by animateFloatAsState(
                    targetValue = if (task.isCompleted) 1f else 0f,
                    animationSpec = MotionScheme.standardSpringAware(),
                    label = "strikeProgress",
                )
                var strikeLayout by remember { mutableStateOf<TextLayoutResult?>(null) }
                Text(
                    text = task.title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = textColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    onTextLayout = { strikeLayout = it },
                    modifier = titleModifier.drawBehind {
                        val layout = strikeLayout ?: return@drawBehind
                        if (strikeProgress <= 0f) return@drawBehind
                        for (line in 0 until layout.lineCount) {
                            val midY = (layout.getLineTop(line) + layout.getLineBottom(line)) / 2f
                            val lineStart = layout.getLineLeft(line)
                            val lineEnd = layout.getLineRight(line)
                            drawLine(
                                color = textColor,
                                start = Offset(lineStart, midY),
                                end = Offset(lineStart + (lineEnd - lineStart) * strikeProgress, midY),
                                strokeWidth = 1.5.dp.toPx(),
                                cap = StrokeCap.Round,
                            )
                        }
                    },
                )

                // Notes snippet (first line)
                if (!task.isCompleted && !task.notes.isNullOrBlank()) {
                    Text(
                        text = task.notes.lineSequence().first(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (!task.isCompleted) {
                    Spacer(modifier = Modifier.size(4.dp))
                    MetadataRow(task = task, subtaskProgress = subtaskProgress)
                }
            }

            if (!task.isCompleted) {
                Spacer(modifier = Modifier.width(4.dp))
                IconButton(
                    onClick = onStartFocus,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = stringResource(R.string.btn_start_focus),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            if (showDragHandle) {
                Box(
                    modifier = dragHandleModifier
                        .size(48.dp)
                        .semantics(mergeDescendants = true) { contentDescription = cdDragReorder },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DragHandle,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                        tint = if (isDragging) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun MetadataRow(
    task: Task,
    subtaskProgress: Pair<Int, Int>?,
) {
    val dateFormatter = remember {
        // due_date is stored as local midnight — format in the local zone so the badge
        // shows the picked calendar day, not the day shifted by the UTC offset (C1).
        localizedDateFormat("MMMd")
    }
    val todayNorm = remember { DueDateEncoding.normalizedLocalDate(System.currentTimeMillis()) }
    val metadataItems = mutableListOf<@Composable () -> Unit>()

    // Future plan (#1024): the chosen day comes first because «Próximas» goes by
    // it. A deadline on another day follows with its own words, so two dates
    // side by side cannot be mixed up. On the same day the due badge is enough.
    val upcoming = TaskPlanning.upcomingDates(task.plannedDate, task.dueDate, task.scheduledForToday, task.isCompleted)
    if (upcoming != null && (task.dueDate == null || upcoming.due != null)) {
        metadataItems.add {
            val color = MaterialTheme.colorScheme.primary
            MetadataBadge(color = color) {
                Icon(Icons.Rounded.Event, contentDescription = stringResource(R.string.task_plan_for), modifier = Modifier.size(14.dp), tint = color)
                Text(
                    SimpleDateFormat("EEE d", androidx.compose.ui.platform.LocalConfiguration.current.locales[0]).format(Date(upcoming.planned)),
                    style = MaterialTheme.typography.bodySmall,
                    color = color
                )
            }
        }
    }

    // Due date — always shown when present (overdue / today / future date).
    task.dueDate?.let { dueDate ->
        val isToday = isDueTodayMs(dueDate, todayNorm)
        val isOverdue = isBeforeTodayMs(dueDate, todayNorm)
        val color = when {
            isOverdue -> MaterialTheme.colorScheme.error
            isToday -> DomainColors.DueToday
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        }
        metadataItems.add {
            MetadataBadge(color = color) {
                Icon(Icons.Rounded.CalendarMonth, contentDescription = stringResource(R.string.cd_due_date), modifier = Modifier.size(14.dp), tint = color)
                val day = dateFormatter.format(Date(dueDate))
                Text(if (upcoming?.due != null) stringResource(R.string.task_due_on, day) else day, style = MaterialTheme.typography.bodySmall, color = color)
            }
        }
    }

    // Planned-day badge (issue #991): «Hoy» for today's plan, «Pospuesta · día»
    // keeps a past plan visible (S6, brief) even when a due chip exists.
    if (TaskPlanning.isPlannedTodayOrPast(task)) {
        metadataItems.add {
            val postponed = task.plannedDate != null &&
                !TaskPlanning.isFutureDay(task.plannedDate) &&
                !TaskPlanning.isPlannedToday(task)
            val color = if (postponed) DomainColors.DueToday else MaterialTheme.colorScheme.primary
            MetadataBadge(color = color) {
                if (postponed) {
                    val dayLabel = task.plannedDate?.let {
                        java.text.SimpleDateFormat("EEE d", java.util.Locale.getDefault()).format(java.util.Date(it))
                    } ?: ""
                    Icon(Icons.Rounded.AccessTime, contentDescription = stringResource(R.string.task_plan_postponed), modifier = Modifier.size(14.dp), tint = color)
                    Text(stringResource(R.string.task_plan_postponed) + " · " + dayLabel, style = MaterialTheme.typography.bodySmall, color = color)
                } else {
                    Icon(Icons.Rounded.Today, contentDescription = stringResource(R.string.cd_scheduled_today), modifier = Modifier.size(14.dp), tint = color)
                    Text(stringResource(R.string.filter_today), style = MaterialTheme.typography.bodySmall, color = color)
                }
            }
        }
    }

    // Energy level — only when there is no date context competing for the slot.
    if (task.dueDate == null && !task.scheduledForToday) {
        metadataItems.add {
            val color = energyColor(task.energyLevel)
            MetadataBadge(color = color) {
                EnergyIcon(energyLevel = task.energyLevel)
                Text(stringResource(task.energyLevel.labelRes()), style = MaterialTheme.typography.bodySmall, color = color)
            }
        }
    }

    // Pomodoro progress — always shown when estimated or completed > 0.
    if (task.completedPomodoros > 0 || task.estimatedPomodoros > 0) {
        metadataItems.add {
            val color = MaterialTheme.colorScheme.secondary
            MetadataBadge(color = color) {
                Icon(Icons.Rounded.AccessTime, contentDescription = stringResource(R.string.cd_pomodoros), modifier = Modifier.size(14.dp), tint = color)
                Text(
                    "${task.completedPomodoros}/${task.estimatedPomodoros}",
                    style = MaterialTheme.typography.bodySmall,
                    color = color,
                )
            }
        }
    }

    // Subtask progress — always shown when there are subtasks.
    subtaskProgress?.let { (completed, total) ->
        if (total > 0) {
            metadataItems.add {
                val color = MaterialTheme.colorScheme.tertiary
                MetadataBadge(color = color) {
                    Icon(Icons.Rounded.Checklist, contentDescription = stringResource(R.string.cd_subtasks), modifier = Modifier.size(14.dp), tint = color)
                    Text("$completed/$total", style = MaterialTheme.typography.bodySmall, color = color)
                }
            }
        }
    }

    // Recurrence
    task.recurrenceRule?.let {
        val option = RecurrenceOption.fromRrule(it)
        if (option != RecurrenceOption.None) {
            metadataItems.add {
                val color = MaterialTheme.colorScheme.primary
                MetadataBadge(color = color) {
                    Icon(Icons.Rounded.Repeat, contentDescription = stringResource(R.string.cd_recurring), modifier = Modifier.size(14.dp), tint = color)
                    Text(stringResource(option.labelRes()), style = MaterialTheme.typography.bodySmall, color = color)
                }
            }
        }
    }

    if (metadataItems.isNotEmpty()) {
        // Wraps: two dates plus pomodoros and subtasks do not fit one phone line.
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            metadataItems.forEach { item -> item() }
        }
    }
}

@Composable
private fun MetadataBadge(
    color: Color,
    content: @Composable () -> Unit,
) {
    Row(
        modifier = Modifier
            .clip(PepinilloShapeTokens.pill)
            .background(color.copy(alpha = 0.10f))
            .padding(horizontal = 6.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        content()
    }
}

@Composable
private fun EnergyIcon(
    energyLevel: EnergyLevel,
    modifier: Modifier = Modifier,
) {
    val color = energyColor(energyLevel)
    val icon = when (energyLevel) {
        EnergyLevel.Deep -> Icons.Filled.BatteryFull
        EnergyLevel.Regular -> Icons.Filled.Battery3Bar
        EnergyLevel.Light -> Icons.Filled.Battery1Bar
    }
    Icon(
        imageVector = icon,
        contentDescription = stringResource(energyLevel.labelRes()),
        modifier = modifier.size(14.dp),
        tint = color,
    )
}


@Composable
private fun energyColor(energyLevel: EnergyLevel): Color = when (energyLevel) {
    EnergyLevel.Deep -> EnergyColors.deep
    EnergyLevel.Regular -> EnergyColors.regular
    EnergyLevel.Light -> EnergyColors.light
}

private fun isDueTodayMs(millis: Long, todayNorm: java.util.Calendar): Boolean =
    DueDateEncoding.isSameLocalDay(millis, todayNorm)

private fun isBeforeTodayMs(millis: Long, todayNorm: java.util.Calendar): Boolean =
    DueDateEncoding.isBeforeLocalDay(millis, todayNorm)
