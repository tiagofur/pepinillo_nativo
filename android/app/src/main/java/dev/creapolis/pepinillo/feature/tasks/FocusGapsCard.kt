package dev.creapolis.pepinillo.feature.tasks

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.creapolis.pepinillo.R
import dev.creapolis.pepinillo.domain.tasks.FocusGap
import dev.creapolis.pepinillo.feature.tasks.model.EnergyLevel
import dev.creapolis.pepinillo.feature.tasks.model.Task
import dev.creapolis.pepinillo.ui.localization.durationText
import dev.creapolis.pepinillo.ui.theme.isReduceMotionEnabled
import java.util.Date
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * «Dónde cabe foco hoy» (issue #1031, UX Brief): renders NOTHING unless the
 * user is Pepinillo+ with granted calendar access and at least one usable gap
 * — an honest inventory of the day, never a teaser (Apple parity #992).
 * Permission-denied renders the compact connect-calendar line (permanent
 * denial routes the CTA to app settings); provider failures render a retry
 * line (the reader signals failures with a null read — distinct from an
 * honest empty day). A chip opens the task picker sheet; choosing a task
 * launches a Time Block CLAMPED to min(user timeBlockMinutes, gap, 480) via
 * the engine's per-launch override — the sheet names the clamped duration,
 * which is exactly what starts.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FocusGapsCard(
    tasks: List<Task>,
    onLaunchTimeBlock: (String, Int) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: FocusGapsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refreshOnReturn() }
    val timeBlockMinutes by viewModel.timeBlockMinutes.collectAsStateWithLifecycle()
    // Local copy: delegated properties cannot smart-cast in `when` branches.
    val current = state
    val reduceMotion = isReduceMotionEnabled()
    val motionDuration = if (reduceMotion) 0 else 150
    val context = LocalContext.current

    var settingsFallback by rememberSaveable { mutableStateOf(false) }
    // Play data policy: a prominent in-app disclosure must precede the system
    // permission dialog — the CTA opens this disclosure first (#1031 follow-up).
    var showDisclosure by rememberSaveable { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        viewModel.onPermissionResult(granted)
        // Brief interaction 1: after Android 11+ "don't ask again" the system
        // returns denied with no dialog — route the CTA to app settings.
        settingsFallback = !granted &&
            !(context as? Activity)
                ?.shouldShowRequestPermissionRationale(Manifest.permission.READ_CALENDAR)
                .let { it == true }
    }

    val openAppSettings: () -> Unit = {
        context.startActivity(
            Intent(
                android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", context.packageName, null),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    val connectCalendar: () -> Unit = {
        if (settingsFallback) openAppSettings() else showDisclosure = true
    }

    AnimatedVisibility(
        visible = current is FocusGapsViewModel.State.NeedsPermission,
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically(),
    ) {
        Card(
            modifier = modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.28f),
            ),
            shape = MaterialTheme.shapes.medium,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Event,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = stringResource(R.string.focus_gaps_line),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = connectCalendar) {
                    Text(
                        text = stringResource(R.string.focus_gaps_connect),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
        }
    }

    AnimatedVisibility(
        visible = current is FocusGapsViewModel.State.ConnectedNoGaps,
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically(),
    ) {
        Row(
            modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Event,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = stringResource(R.string.focus_gaps_connected_none),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    AnimatedVisibility(
        visible = current is FocusGapsViewModel.State.Error,
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically(),
    ) {
        Card(
            modifier = modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.28f),
            ),
            shape = MaterialTheme.shapes.medium,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.ErrorOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = stringResource(R.string.focus_gaps_error),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = viewModel::refresh) {
                    Text(
                        text = stringResource(R.string.focus_gaps_retry),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
        }
    }

    AnimatedVisibility(
        visible = current is FocusGapsViewModel.State.Ready,
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically(),
    ) {
        val ready = current as? FocusGapsViewModel.State.Ready ?: return@AnimatedVisibility
        var sheetGap by remember { mutableStateOf<FocusGap?>(null) }
        val haptic = LocalHapticFeedback.current
        val scope = androidx.compose.runtime.rememberCoroutineScope()

        Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = stringResource(R.string.focus_gaps_header),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(ready.gaps, key = { _, gap -> gap.start }) { index, gap ->
                    // Brief: 30 ms staggered chip cascade (0 ms under Reduce Motion).
                    var revealed by remember(gap.start) { mutableStateOf(reduceMotion) }
                    LaunchedEffect(gap.start) {
                        if (!reduceMotion) {
                            delay(index * 30L)
                            revealed = true
                        }
                    }
                    val alpha by animateFloatAsState(
                        targetValue = if (revealed) 1f else 0f,
                        animationSpec = tween(motionDuration),
                        label = "gap-chip-cascade",
                    )
                    GapChip(
                        gap = gap,
                        onClick = { sheetGap = gap },
                        modifier = Modifier
                            .heightIn(min = 44.dp)
                            .alpha(alpha),
                    )
                }
            }
        }

        sheetGap?.let { gap ->
            // UX Brief A3: the advertised duration is min(configured, gap) —
            // exactly what the engine override will start.
            val advertised = minOf(timeBlockMinutes, gap.durationMinutes)
            ModalBottomSheet(onDismissRequest = { sheetGap = null }) {
                Column(
                    modifier = Modifier
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = stringResource(
                            R.string.focus_gaps_sheet_title,
                            formatGapRange(context, gap),
                            durationText(advertised),
                        ),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    tasks.take(8).forEach { task ->
                        TextButton(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                sheetGap = null
                                onLaunchTimeBlock(task.id, advertised)
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 44.dp),
                        ) {
                            Text(
                                text = energyEmoji(task.energyLevel) + task.title,
                                style = MaterialTheme.typography.bodyLarge,
                                maxLines = 1,
                            )
                        }
                    }
                    if (tasks.size > 8) {
                        TextButton(
                            onClick = {
                                scope.launch { sheetGap = null }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 44.dp),
                        ) {
                            Text(stringResource(R.string.focus_gaps_see_more))
                        }
                    }
                }
            }
        }
    }


    // Prominent disclosure — hoisted to the card's top level so it composes in
    // ANY state (the CTA lives in NeedsPermission; a dialog inside the Ready
    // AnimatedVisibility would never enter composition — round-1 review P1).
    if (showDisclosure) {
        AlertDialog(
            onDismissRequest = { showDisclosure = false },
            title = { Text(stringResource(R.string.focus_gaps_disclosure_title)) },
            text = { Text(stringResource(R.string.focus_gaps_disclosure_body)) },
            confirmButton = {
                TextButton(onClick = {
                    showDisclosure = false
                    permissionLauncher.launch(Manifest.permission.READ_CALENDAR)
                }) {
                    Text(stringResource(R.string.focus_gaps_disclosure_continue))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDisclosure = false }) {
                    Text(stringResource(R.string.focus_gaps_disclosure_decline))
                }
            },
        )
    }
}

private fun energyEmoji(level: EnergyLevel): String = when (level) {
    EnergyLevel.Deep -> "🔥 "
    EnergyLevel.Light -> "💧 "
    else -> "⚡ "
}

@Composable
private fun GapChip(gap: FocusGap, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val start = formatTime(context, gap.start)
    val end = formatTime(context, gap.end)
    val minutes = gap.durationMinutes.toString()
    val description = stringResource(R.string.focus_gaps_chip_cd, start, end, minutes)
    AssistChip(
        onClick = onClick,
        leadingIcon = {
            Icon(
                imageVector = Icons.Rounded.Event,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
        },
        label = {
            Text(stringResource(R.string.focus_gaps_chip_label, "$start–$end", durationText(gap.durationMinutes)))
        },
        modifier = modifier.semantics { contentDescription = description },
        colors = AssistChipDefaults.assistChipColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            labelColor = MaterialTheme.colorScheme.onSecondaryContainer,
        ),
    )
}

/** 12 or 24 hours, as the phone is set. */
private fun formatTime(context: Context, millis: Long): String =
    DateFormat.getTimeFormat(context).format(Date(millis))

private fun formatGapRange(context: Context, gap: FocusGap): String =
    "${formatTime(context, gap.start)}–${formatTime(context, gap.end)}"
