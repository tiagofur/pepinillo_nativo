package dev.creapolis.pepinillo.presentation

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateTo
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.graphicsLayer
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Stop
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.widget.Toast
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.runtime.rememberCoroutineScope
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material3.ListHeader
import kotlinx.coroutines.launch
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.ChildButton
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.CompactButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ProgressIndicatorDefaults
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import dev.creapolis.pepinillo.R
import dev.creapolis.pepinillo.data.WearStatsState
import dev.creapolis.pepinillo.data.WearTimerDisplay
import dev.creapolis.pepinillo.data.WearTimerState
import kotlinx.coroutines.delay

/** P2(a): tick cadence for the timer display — 1s interactive, 60s ambient. */
private const val ACTIVE_TICK_INTERVAL_MS = 1_000L
private const val AMBIENT_TICK_INTERVAL_MS = 60_000L

@Composable
fun TimerScreen(
    state: WearTimerState,
    stats: WearStatsState = WearStatsState(),
    pendingCommandCount: Int = 0,
    syncStatusLabel: String? = null,
    isSyncStale: Boolean = false,
    isPro: Boolean = false,
    isAmbient: Boolean = false,
    isActive: Boolean = true,
    onStartMode: (String) -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onStop: () -> Unit,
    onSkip: () -> Unit = {},
    onCompleteLinkedTask: () -> Unit = {},
) {
    val haptics = LocalHapticFeedback.current
    val modeColor = WearModeColors.forModeAndPhase(state.mode, state.phase)
    // #1200: the tap was saved, but the phone has not received it yet.
    val waitingLabel = if (pendingCommandCount > 0) stringResource(R.string.command_waiting) else null

    when {
        // Ambient: render minimal — dimmed time text on black, no colors/icons/chrome.
        // Minimises lit pixels and burn-in risk during always-on.
        isAmbient && (state.status == "Running" || state.status == "Paused") -> {
            var ambientDisplayTime by remember { mutableStateOf(state.displayTime) }
            LaunchedEffect(
                state.status,
                state.phaseEndEpochMs,
                state.phaseStartEpochMs,
                state.totalDurationMs,
                state.mode,
            ) {
                if (state.status == "Running") {
                    while (true) {
                        ambientDisplayTime = WearTimerDisplay.tick(state).displayTime
                        // P2(a): ambient refresh is minute-granular — per-second updates
                        // would waste power and increase burn-in risk while always-on.
                        delay(AMBIENT_TICK_INTERVAL_MS)
                    }
                } else {
                    ambientDisplayTime = state.displayTime
                }
            }
            ScreenScaffold(modifier = Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = ambientDisplayTime,
                        fontSize = 36.sp,
                        fontWeight = FontWeight.Light,
                        color = Color.White.copy(alpha = 0.4f),
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }

        state.status == "Running" || state.status == "Paused" -> ScreenScaffold(
            modifier = Modifier.fillMaxSize(),
        ) {
            TimerActiveLayout(
                isAmbient = isAmbient,
                state = state,
                waitingLabel = waitingLabel,
                modeColor = modeColor,
                onPause = {
                    WearHaptics.onControlTap(haptics)
                    onPause()
                },
                onResume = {
                    WearHaptics.onControlTap(haptics)
                    onResume()
                },
                onStop = {
                    WearHaptics.onControlTap(haptics)
                    onStop()
                },
                onSkip = {
                    WearHaptics.onControlTap(haptics)
                    onSkip()
                },
            )
        }

        state.status == "WaitingForNext" -> ScreenScaffold(
            modifier = Modifier.fillMaxSize(),
        ) {
            WaitingForNextLayout(
                state = state,
                waitingLabel = waitingLabel,
                modeColor = modeColor,
                onCompleteLinkedTask = {
                    WearHaptics.onControlTap(haptics)
                    onCompleteLinkedTask()
                },
                onResume = {
                    WearHaptics.onControlTap(haptics)
                    onResume()
                },
                onStop = {
                    WearHaptics.onControlTap(haptics)
                    onStop()
                },
            )
        }

        state.status == "Disconnected" -> ScreenScaffold(
            modifier = Modifier.fillMaxSize(),
        ) {
            DisconnectedLayout(
                pendingCommandCount = pendingCommandCount,
            )
        }

        else -> IdleLayout(
            stats = stats,
            linkedTaskName = state.linkedTaskName,
            waitingLabel = waitingLabel,
            isPro = isPro,
            isActive = isActive,
            onStartMode = { mode ->
                WearHaptics.onModeSelect(haptics)
                onStartMode(mode)
            },
        )
    }
}

// ─────────────────────────── Active Session ───────────────────────────────

@Composable
private fun TimerActiveLayout(
    state: WearTimerState,
    waitingLabel: String?,
    modeColor: Color,
    isAmbient: Boolean,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onStop: () -> Unit,
    onSkip: () -> Unit,
) {
    var showStopConfirm by remember { mutableStateOf(false) }
    var stopCountdown by remember { mutableIntStateOf(3) }

    if (showStopConfirm) {
        LaunchedEffect(Unit) {
            stopCountdown = 3
            repeat(3) {
                delay(1_000)
                stopCountdown = 2 - it
            }
            showStopConfirm = false
        }
    }

    var localProgress by remember { mutableFloatStateOf(state.progress) }
    var localDisplayTime by remember { mutableStateOf(state.displayTime) }

    // Keys: only restart the countdown loop when the phase/status fundamentally changes.
    LaunchedEffect(
        state.status,
        state.phaseEndEpochMs,
        state.phaseStartEpochMs,
        state.totalDurationMs,
        state.mode,
    ) {
        val canTick = state.status == "Running" && (
            (state.phaseEndEpochMs > 0 && state.totalDurationMs > 0) ||
                (WearTimerDisplay.isCountUpMode(state.mode) && state.phaseStartEpochMs > 0)
            )
        if (canTick) {
            while (true) {
                val ticked = WearTimerDisplay.tick(state)
                localProgress = ticked.progress
                localDisplayTime = ticked.displayTime
                // P2(a): 1s is enough for a mm:ss display (the previous 10Hz loop kept
                // the CPU awake for invisible sub-second ring updates).
                delay(ACTIVE_TICK_INTERVAL_MS)
            }
        } else {
            localProgress = state.progress
            localDisplayTime = state.displayTime
        }
    }

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        // Sprint 6 (#492): circular→squircle morph during the last 20% of countdown sessions.
        // Count-up modes (Flow, Chrono), inactive sessions, and Reduce Motion stay circular,
        // matching the phone. This layout only renders for Running/Paused (see TimerScreen),
        // so the countdown is always active here; localProgress is the REMAINING fraction
        // (WearTimerDisplay returns REMAINING for countdown modes — #502 unified polarity).
        val hasCountdown = !WearTimerDisplay.isCountUpMode(state.mode)
        val rawMorphTarget = WearTimerMorph.calculateMorphTarget(
            progress = localProgress,
            hasCountdown = hasCountdown,
            sessionActive = state.status == "Running" || state.status == "Paused",
            reduceMotion = isReduceMotionEnabled(),
        )
        val morphProgress by animateFloatAsState(
            targetValue = rawMorphTarget,
            // Deliberately softer than the phone's MotionScheme.standardSpring() (StiffnessMediumLow):
            // the round Wear display reads better with a slower, gentler morph arc. Intentional
            // divergence documented under #517 — wear cannot consume the phone MotionScheme.
            animationSpec = spring(stiffness = Spring.StiffnessLow),
            label = "wearMorphProgress",
        )
        WearTimerRing(
            progress = localProgress,
            color = modeColor,
            trackColor = modeColor.copy(alpha = 0.15f),
            strokeWidth = 6.dp,
            modifier = Modifier.padding(8.dp),
            morphProgress = morphProgress,
        )

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            // Mode + pomodoro number (#508: localize)
            // Mode identity (colored). The cycle POSITION is expressed once, by
            // the pushed phase label below the time ("Focus 2") — the numbered
            // local label above duplicated it (#776 Batch A, same dedupe as iOS #789).
            val modeLabel = stringResource(when(state.mode) {
                "Pomodoro" -> R.string.mode_pomodoro
                "Flow" -> R.string.mode_flow
                "Blocks" -> R.string.mode_blocks
                "Chrono" -> R.string.mode_chrono
                else -> R.string.mode_pomodoro
            })
            Text(
                text = modeLabel,
                style = MaterialTheme.typography.labelSmall,
                color = modeColor,
                textAlign = TextAlign.Center,
            )

            // Timer display — TalkBack reads a rich description.
            val timeAnnouncement = buildString {
                append(state.phaseLabel)
                append(", ")
                append(localDisplayTime)
                state.linkedTaskName?.let { append(", ").append(it) }
            }
            // Number roll (#776 Batch B — Material counterpart of iOS numericText).
            // Static in ambient: dim content must not move.
            if (isAmbient) {
                Text(
                    text = localDisplayTime,
                    fontSize = 32.sp,
                    fontWeight = FontWeight.Light,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.clearAndSetSemantics {
                        contentDescription = timeAnnouncement
                        liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite
                    },
                )
            } else {
                AnimatedContent(
                    targetState = localDisplayTime,
                    transitionSpec = {
                        fadeIn(tween(150)) togetherWith fadeOut(tween(150))
                    },
                    label = "wearTime",
                    modifier = Modifier.clearAndSetSemantics {
                        contentDescription = timeAnnouncement
                        liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite
                    },
                ) { value ->
                    Text(
                        text = value,
                        fontSize = 32.sp,
                        fontWeight = FontWeight.Light,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                    )
                }
            }

            // Phase label (#508: Phase label is already localized from ViewModel/Push)
            Text(
                text = waitingLabel ?: state.phaseLabel,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )

            // Linked task
            state.linkedTaskName?.let { taskName ->
                Text(
                    text = "🔗 $taskName",
                    style = MaterialTheme.typography.labelSmall,
                    color = modeColor.copy(alpha = 0.8f),
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 24.dp),
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            val isBreakPhase = state.phase == "ShortBreak" || state.phase == "LongBreak"

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Stop — 48dp minimum touch target (#776 Batch C)
                Button(
                    onClick = {
                        if (showStopConfirm) {
                            showStopConfirm = false
                            onStop()
                        } else {
                            showStopConfirm = true
                        }
                    },
                    modifier = Modifier.size(48.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (showStopConfirm) Color(0xFFB71C1C) else MaterialTheme.colorScheme.surfaceContainer,
                        contentColor = if (showStopConfirm) Color.White else MaterialTheme.colorScheme.onSurface,
                    ),
                ) {
                    if (showStopConfirm) {
                        Text(
                            text = "$stopCountdown",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Filled.Stop,
                            contentDescription = stringResource(R.string.cd_stop),
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }

                // Pause / Resume (52×52, primary action) (#508: localize CD)
                Button(
                    onClick = if (state.status == "Running") onPause else onResume,
                    modifier = Modifier.size(52.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = modeColor,
                        contentColor = modeColor.readableContentColor(),
                    ),
                ) {
                    Icon(
                        imageVector = if (state.status == "Running") Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (state.status == "Running") stringResource(R.string.cd_pause) else stringResource(R.string.cd_resume),
                        modifier = Modifier.size(24.dp),
                    )
                }

                // Skip — 48dp minimum touch target (#776 Batch C; only during breaks #508)
                if (isBreakPhase) {
                    Button(
                        onClick = onSkip,
                        modifier = Modifier.size(48.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainer,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                        ),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.SkipNext,
                            contentDescription = stringResource(R.string.cd_skip_phase),
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }
    }
}

// ─────────────────────────── WaitingForNext ───────────────────────────────

@Composable
private fun WaitingForNextLayout(
    state: WearTimerState,
    waitingLabel: String?,
    modeColor: Color,
    onCompleteLinkedTask: () -> Unit,
    onResume: () -> Unit,
    onStop: () -> Unit,
) {
    val isBreakNext = state.phase == "ShortBreak" || state.phase == "LongBreak"
    // #1137: work just ended with a task linked — the one moment to say it is done.
    val completableTask = state.linkedTaskName?.takeIf { isBreakNext && state.linkedTaskId != null }
    val completionEmoji = if (isBreakNext) "✅" else "☕"
    // Completion pop (#776 Batch B): one spring settle when the phase lands —
    // the visual half of the chord; vibration already fires from the sync
    // listener. Static if motion is reduced (system animation scale 0).
    val completionPulse = remember { Animatable(0.6f) }
    LaunchedEffect(Unit) {
        completionPulse.animateTo(
            targetValue = 1f,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessMedium,
            ),
        )
    }
    val completionTitle = if (isBreakNext) stringResource(R.string.focus_complete) else stringResource(R.string.break_finished)
    val actionLabel = if (isBreakNext) stringResource(R.string.start_break) else stringResource(R.string.start_focus)

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        // Sprint 6 (#492, #509): Use WearTimerRing for shape consistency (morph=0).
        WearTimerRing(
            progress = 1f,
            color = modeColor.copy(alpha = 0.4f),
            trackColor = modeColor.copy(alpha = 0.1f),
            strokeWidth = 6.dp,
            modifier = Modifier.padding(8.dp),
            morphProgress = 0f,
        )

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier
                .graphicsLayer {
                    val pulse = completionPulse.value
                    scaleX = pulse
                    scaleY = pulse
                    alpha = pulse.coerceIn(0f, 1f)
                },
        ) {
            // Emoji and cycle dots give their room to "Complete" on round screens.
            if (completableTask == null) {
                Text(
                    text = completionEmoji,
                    fontSize = 28.sp,
                    textAlign = TextAlign.Center,
                )

                Spacer(modifier = Modifier.height(4.dp))
            }

            Text(
                text = waitingLabel ?: completionTitle,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )

            if (completableTask == null && state.mode == "Pomodoro" && state.completedSessions > 0) {
                Spacer(modifier = Modifier.height(4.dp))
                PomodoroDots(
                    completed = state.completedSessions,
                    total = state.sessionsBeforeLongBreak,
                    activeColor = modeColor,
                )
            }

            state.linkedTaskName?.let { taskName ->
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "🔗 $taskName",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 24.dp),
                )
            }

            completableTask?.let { taskName ->
                val completeLabel = stringResource(R.string.cd_complete_named_task, taskName)
                CompactButton(
                    onClick = onCompleteLinkedTask,
                    colors = ButtonDefaults.filledTonalButtonColors(),
                    modifier = Modifier.semantics { contentDescription = completeLabel },
                ) {
                    Text(text = stringResource(R.string.complete_linked_task), maxLines = 1)
                }
            } ?: Spacer(modifier = Modifier.height(8.dp))

            // Primary action: Start next phase
            Button(
                onClick = onResume,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
                    .height(48.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = modeColor,
                    contentColor = modeColor.readableContentColor(),
                ),
            ) {
                Text(
                    text = actionLabel,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            if (completableTask == null) Spacer(modifier = Modifier.height(6.dp))

            // Secondary: Stop
            ChildButton(
                onClick = onStop,
                colors = ButtonDefaults.childButtonColors(),
            ) {
                Text(
                    text = stringResource(R.string.stop),
                    maxLines = 1,
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }
    }
}

@Composable
private fun PomodoroDots(
    completed: Int,
    total: Int,
    activeColor: Color,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(total) { index ->
            val isFilled = index < completed
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape),
            ) {
                androidx.compose.foundation.Canvas(modifier = Modifier.fillMaxSize()) {
                    if (isFilled) {
                        drawCircle(color = activeColor)
                    } else {
                        drawCircle(color = activeColor.copy(alpha = 0.25f))
                    }
                }
            }
        }
    }
}

// ─────────────────────────── Disconnected ─────────────────────────────────

private const val CONNECTING_HINT_DELAY_MS = 8_000L

@Composable
private fun DisconnectedLayout(
    pendingCommandCount: Int,
) {
    // An endless spinner tells nobody what to do: after a while, say it.
    var isSlow by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(CONNECTING_HINT_DELAY_MS)
        isSlow = true
    }
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        CircularProgressIndicator(
            modifier = Modifier
                .fillMaxSize()
                .padding(8.dp),
            colors = ProgressIndicatorDefaults.colors(
                indicatorColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f),
                trackColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.08f),
            ),
            strokeWidth = 4.dp,
        )

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 24.dp),
        ) {
            Text(text = "📱", fontSize = 28.sp, textAlign = TextAlign.Center)
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(
                    if (isSlow) R.string.open_phone_app else R.string.connecting_to_phone,
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )
            if (pendingCommandCount > 0) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.queued, pendingCommandCount),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

// ─────────────────────────── Idle ─────────────────────────────────────────

@Composable
private fun IdleLayout(
    stats: WearStatsState = WearStatsState(),
    linkedTaskName: String? = null,
    waitingLabel: String? = null,
    isPro: Boolean = false,
    isActive: Boolean = true,
    onStartMode: (String) -> Unit,
) {
    val listState = rememberScalingLazyListState()
    val focusRequester = remember { FocusRequester() }
    val coroutineScope = rememberCoroutineScope()

    LaunchedEffect(isActive) {
        if (isActive) focusRequester.requestFocus()
    }

    ScreenScaffold(
        scrollState = listState,
        modifier = Modifier.fillMaxSize(),
    ) { contentPadding ->
        ScalingLazyColumn(
            state = listState,
            contentPadding = contentPadding,
            modifier = Modifier
                .fillMaxSize()
                .onRotaryScrollEvent { event ->
                    coroutineScope.launch {
                        listState.scrollBy(event.verticalScrollPixels)
                    }
                    true
                }
                .focusRequester(focusRequester)
                .focusable(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
        // Today's stats (compact row)
        if (stats.totalMinutes > 0 || stats.sessions > 0 || stats.streak > 0) {
            item {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (stats.totalMinutes > 0) {
                        Text(
                            text = "⏱ ${formatMinutes(stats.totalMinutes)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (stats.sessions > 0) {
                        Text(
                            text = "✅ ${stats.sessions}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (stats.streak > 0) {
                        Text(
                            text = "🔥 ${stats.streak}d",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFFFF9800),
                        )
                    }
                }
            }
        }

        // Linked task
        linkedTaskName?.let { name ->
            item {
                Text(
                    text = "🔗 $name",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 8.dp),
                )
            }
        }

        item {
            ListHeader {
                Text(
                    text = waitingLabel ?: stringResource(R.string.start),
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                )
            }
        }

        item {
            VoiceStartChip(isPro = isPro, onStartMode = onStartMode)
        }

        item {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp),
            ) {
                ModeButton(
                    label = stringResource(R.string.mode_pomodoro),
                    color = WearModeColors.Pomodoro,
                    onClick = { onStartMode("Pomodoro") },
                    modifier = Modifier.weight(1f),
                )
                ModeButton(
                    label = stringResource(R.string.mode_flow),
                    color = WearModeColors.Flow,
                    onClick = { onStartMode("Flow") },
                    isLocked = !isPro,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        item {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp),
            ) {
                ModeButton(
                    label = stringResource(R.string.mode_blocks),
                    color = WearModeColors.Blocks,
                    onClick = { onStartMode("Blocks") },
                    isLocked = !isPro,
                    modifier = Modifier.weight(1f),
                )
                ModeButton(
                    label = stringResource(R.string.mode_chrono),
                    color = WearModeColors.Chrono,
                    onClick = { onStartMode("Chrono") },
                    isLocked = false,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        }
    }
}

// Unified compact notation lives in TimeFormat.kt (#776 Batch C).
private fun formatMinutes(totalMinutes: Int): String = formatCompactMinutes(totalMinutes)

// ─────────────────────────── Shared ───────────────────────────────────────

@Composable
private fun VoiceStartChip(isPro: Boolean, onStartMode: (String) -> Unit) {
    val context = LocalContext.current
    // E4: never launch RecognizerIntent blindly — watches without a speech recognizer
    // crash with ActivityNotFoundException. Both checks are needed because some
    // recognizer implementations only expose the RecognitionService, and package
    // visibility can hide one signal while the other resolves.
    val voiceAvailable = remember(context) {
        runCatching {
            val recognizeIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            val resolvesActivity = context.packageManager
                .resolveActivity(recognizeIntent, PackageManager.MATCH_DEFAULT_ONLY) != null
            resolvesActivity || SpeechRecognizer.isRecognitionAvailable(context)
        }.getOrDefault(false)
    }
    if (!voiceAvailable) return

    val voiceLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
            val mode = WearVoiceMode.parse(spoken, isPro)
            if (mode != null) onStartMode(mode)
        }
    }

    val voicePrompt = stringResource(R.string.voice_prompt_mode)
    Button(
        onClick = {
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_WEB_SEARCH)
                putExtra(RecognizerIntent.EXTRA_PROMPT, voicePrompt)
            }
            // E4: resolveActivity can still miss (package visibility filtering), so the
            // launch itself is guarded as well — degrade to a toast instead of crashing.
            runCatching { voiceLauncher.launch(intent) }
                .onFailure {
                    Toast.makeText(context, R.string.msg_voice_unavailable, Toast.LENGTH_SHORT).show()
                }
        },
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp),
        shape = WearShapeTokens.card,
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            contentColor = MaterialTheme.colorScheme.primary,
        ),
    ) {
        Icon(
            imageVector = Icons.Default.Mic,
            contentDescription = stringResource(R.string.cd_voice_start),
            modifier = Modifier.size(16.dp),
        )
        Spacer(modifier = Modifier.size(4.dp))
        Text(
            text = stringResource(R.string.btn_voice_start),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

@Composable
private fun ModeButton(
    label: String,
    color: Color,
    onClick: () -> Unit,
    isLocked: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    Button(
        onClick = {
            if (isLocked) {
                Toast.makeText(context, R.string.msg_pro_required, Toast.LENGTH_SHORT).show()
            } else {
                onClick()
            }
        },
        // P2(d): 48dp minimum touch-target height (was 40dp).
        modifier = modifier.height(48.dp),
        shape = WearShapeTokens.card,
        colors = ButtonDefaults.buttonColors(
            containerColor = if (isLocked) MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.5f) else color.copy(alpha = 0.15f),
            contentColor = if (isLocked) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f) else color,
        ),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            if (isLocked) {
                Icon(
                    imageVector = Icons.Default.Lock,
                    contentDescription = stringResource(R.string.state_locked),
                    modifier = Modifier.size(12.dp),
                )
                Spacer(modifier = Modifier.width(4.dp))
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
