package dev.creapolis.pepinillo.feature.focus

import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import dev.creapolis.pepinillo.ui.components.AnimatedCounter
import dev.creapolis.pepinillo.ui.theme.isAppInDarkTheme
import dev.creapolis.pepinillo.ui.theme.isReduceMotionEnabled
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.VolumeDown
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import kotlinx.coroutines.delay
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import dev.creapolis.pepinillo.R
import dev.creapolis.pepinillo.domain.timer.FocusPhase
import dev.creapolis.pepinillo.feature.focus.components.CircularTimerRing
import dev.creapolis.pepinillo.feature.focus.components.FocusTimerStage
import dev.creapolis.pepinillo.feature.focus.components.ModeChip
import dev.creapolis.pepinillo.feature.focus.components.TimerMorph
import dev.creapolis.pepinillo.feature.focus.components.LinkedTaskPromptCard
import dev.creapolis.pepinillo.feature.focus.components.SessionJournalSheet
import dev.creapolis.pepinillo.feature.focus.components.MilestoneCelebrationOverlay
import dev.creapolis.pepinillo.feature.focus.components.StreakRecordBanner
import dev.creapolis.pepinillo.feature.focus.components.TaskPickerDialog
import dev.creapolis.pepinillo.feature.soundscape.SoundscapePickerSheet
import dev.creapolis.pepinillo.navigation.NavigationTransitions
import dev.creapolis.pepinillo.ui.components.LocalSnackbarController
import dev.creapolis.pepinillo.ui.haptics.PepinilloHaptics
import dev.creapolis.pepinillo.ui.theme.MotionScheme
import dev.creapolis.pepinillo.ui.theme.HeroTimerTextStyle
import dev.creapolis.pepinillo.ui.theme.HeroTimerTextStyleActive
import dev.creapolis.pepinillo.ui.theme.PepinilloTheme
import dev.creapolis.pepinillo.ui.theme.colorScheme
import dev.creapolis.pepinillo.util.findActivity

@Composable
fun FocusScreen(
    modifier: Modifier = Modifier,
    viewModel: FocusViewModel = hiltViewModel(),
    isPipMode: Boolean = false,
    onMoreClick: () -> Unit = {},
    onNavigateToPaywall: () -> Unit = {},
) {
    // PiP has its own compact layout; the full screen never renders in the floating window.
    if (isPipMode) {
        dev.creapolis.pepinillo.feature.focus.components.FocusPipContent(modifier = modifier, viewModel = viewModel)
        return
    }
    val uiState by viewModel.uiState.collectAsState()
    // #505: hero ring + live time read the high-rate (4Hz) flow; everything else stays on uiState.
    val ringState by viewModel.ringState.collectAsState()
    // Super-review F1: screen-reader text for the timer, updated at minute/phase cadence only.
    val a11yState by viewModel.a11yState.collectAsState()
    val durationSteps by viewModel.durationSteps.collectAsState()
    val activeTasks by viewModel.activeTasks.collectAsState()
    // New streak-record celebration value, or null when there is nothing to celebrate (#729).
    val streakRecordCelebration by viewModel.streakRecordCelebration.collectAsState()
    val taskPrompt by viewModel.taskPrompt.collectAsState()
    val milestoneCelebration by viewModel.milestoneCelebration.collectAsState()
    // Issue #1066 (S3/S4): midpoint banner + phase-completion bloom, detected on
    // the 4Hz engine projection.
    val bloomTick by viewModel.bloomTick.collectAsState()
    val showMidpoint by viewModel.showMidpointMessage.collectAsState()
    val modeColors = uiState.selectedMode.colorScheme(uiState.currentPhase)
    val haptic = LocalHapticFeedback.current

    // Reduce motion flag (S7 of #1066): gates the punch/bloom effects below.
    val reduceMotion = isReduceMotionEnabled()

    // Spring scale on mode change
    var ringScaleTarget by remember { androidx.compose.runtime.mutableFloatStateOf(1f) }
    val ringScale by animateFloatAsState(
        targetValue = ringScaleTarget,
        animationSpec = NavigationTransitions.expressiveSpring(),
        label = "ringScale",
    )
    LaunchedEffect(uiState.selectedMode) {
        // #1066 S7: under "Remove animations" the punch is skipped entirely.
        if (!reduceMotion) {
            ringScaleTarget = 0.92f
            delay(80)
            ringScaleTarget = 1.0f
        }
        // Soft confirmation pulse on focus-mode change. The phase-completion vibration is
        // handled centrally by FeedbackManager via FocusEngine, so it is NOT fired here.
        PepinilloHaptics.onModeChange(haptic, uiState.vibrationEnabled)
    }

    // #1066 S4: the ring blooms on EVERY phase completion (work → break, break →
    // work, any mode) via the engine-detected event tick — not just Pomodoro
    // completions counted in completedSessions — and never re-fires on re-entry
    // (the tick only changes on a new completion). Reduce motion skips it.
    // Review r1: only a NEW completion punches — on re-entry (rotation, tab
    // return) the current tick is adopted silently, so the bloom never replays.
    val consumedBloomTick by rememberUpdatedState(bloomTick)
    var lastBloomPunch by remember { androidx.compose.runtime.mutableIntStateOf(Int.MAX_VALUE) }
    LaunchedEffect(Unit) { lastBloomPunch = bloomTick }
    LaunchedEffect(consumedBloomTick) {
        if (consumedBloomTick > lastBloomPunch && !reduceMotion) {
            ringScaleTarget = 1.08f
            delay(120)
            ringScaleTarget = 1.0f
        }
        lastBloomPunch = consumedBloomTick
    }

    // Breathing scale for emoji when running — disabled when reduce-motion is on (#401).
    val breatheScale by if (uiState.isRunning && !reduceMotion) {
        val infiniteTransition = rememberInfiniteTransition(label = "breathe")
        infiniteTransition.animateFloat(
            initialValue = 1f,
            targetValue = 1.06f,
            animationSpec = infiniteRepeatable(
                animation = tween(MotionScheme.DURATION_BREATHE, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "breatheScale"
        )
    } else {
        remember { mutableStateOf(1f) }
    }

    val context = LocalContext.current
    // Request POST_NOTIFICATIONS on the first session start (Android 13+).
    // The session always starts regardless of the user's choice.
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { /* granted or denied — session already started, nothing to do */ }
    val reminderPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted -> if (granted) viewModel.enableDailyReminder() }

    val keepScreenActive = uiState.keepScreenOn && (uiState.isRunning || uiState.isPaused)
    val activity = context as? Activity ?: context.findActivity()

    val requestReview by viewModel.requestInAppReview.collectAsState()
    LaunchedEffect(requestReview) {
        if (requestReview) {
            activity?.let { viewModel.launchReviewIfEligible(it) }
            viewModel.consumeReviewRequest()
        }
    }
    DisposableEffect(keepScreenActive) {
        if (keepScreenActive) {
            activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    val animatedAccentColor by animateColorAsState(
        targetValue = modeColors.accentColor,
        animationSpec = tween(MotionScheme.DURATION_COLOR),
        label = "accentColor",
    )
    val animatedContentColor by animateColorAsState(
        targetValue = modeColors.contentColor,
        animationSpec = tween(MotionScheme.DURATION_COLOR),
        label = "contentColor",
    )
    val animatedOnAccentColor by animateColorAsState(
        targetValue = modeColors.onAccentColor,
        animationSpec = tween(MotionScheme.DURATION_COLOR),
        label = "onAccentColor",
    )
    val animatedProgress by animateFloatAsState(
        targetValue = ringState.progress,
        // #505: with the 4Hz ringState source the ring already updates ~4x/sec; a short tween
        // smooths the discrete ticks without reintroducing the ~1s lag the old 500ms spec had.
        animationSpec = tween(MotionScheme.DURATION_FADE_FAST),
        label = "progress",
    )
    // Sprint 6 (#492): circular→squircle morph during the last 20% of countdown sessions to
    // communicate urgency peripherally. Count-up modes (Flow, Chrono), inactive sessions, and
    // Reduce Motion stay circular. The spring naturally bounces back to circle when a new phase
    // resets elapsed to 0.
    //
    // Polarity (#501): ringState.progress is the *remaining* fraction (1f = full, 0f = done), but
    // TimerMorph reasons over the *elapsed* fraction — so invert it. Gate on Running/Paused only:
    // Idle and WaitingForNext pin progress at 1f and would otherwise read as "session complete".
    val hasCountdown = uiState.selectedMode.defaultTotalSeconds != null
    val morphSessionActive = ringState.isRunning || ringState.isPaused
    val elapsedFraction = if (morphSessionActive) 1f - ringState.progress else 0f
    val rawMorphTarget = TimerMorph.calculateMorphTarget(
        progress = elapsedFraction,
        hasCountdown = hasCountdown,
        sessionActive = morphSessionActive,
        reduceMotion = reduceMotion,
    )
    // Ring parity with iOS: the squircle urgency morph is retired — the ring is
    // always a circle on every platform (#794-followup). rawMorphTarget keeps
    // computing for the seam, but the animated value is pinned to 0.
    val morphProgress by animateFloatAsState(
        targetValue = 0f,
        animationSpec = NavigationTransitions.expressiveSpring(),
        label = "morphProgress",
    )
    val sessionActive = uiState.isRunning || uiState.isPaused || uiState.isWaitingForNext
    val primaryTimerActionVisual = when {
        uiState.isRunning -> PrimaryTimerActionVisual.Pause
        uiState.isPaused || uiState.isWaitingForNext -> PrimaryTimerActionVisual.PlayCompact
        else -> PrimaryTimerActionVisual.StartExpanded
    }
    val timerSize by animateFloatAsState(
        targetValue = if (sessionActive) 292f else 268f,
        animationSpec = tween(MotionScheme.DURATION_COLOR_SLOW),
        label = "timerSize",
    )
    val buttonWidth by animateDpAsState(
        targetValue = if (primaryTimerActionVisual == PrimaryTimerActionVisual.StartExpanded) 280.dp else 72.dp,
        animationSpec = NavigationTransitions.expressiveSpring(),
        label = "buttonWidth",
    )
    val buttonHeight by animateDpAsState(
        targetValue = if (primaryTimerActionVisual == PrimaryTimerActionVisual.StartExpanded) 60.dp else 72.dp,
        animationSpec = NavigationTransitions.expressiveSpring(),
        label = "buttonHeight",
    )
    val buttonCornerRadius by animateDpAsState(
        targetValue = if (primaryTimerActionVisual == PrimaryTimerActionVisual.StartExpanded) 30.dp else 36.dp,
        animationSpec = NavigationTransitions.expressiveSpring(),
        label = "buttonCornerRadius",
    )
    val snackbarController = LocalSnackbarController.current
    LaunchedEffect(viewModel.successMessage) {
        viewModel.successMessage.collect { resId ->
            if (resId != null) {
                snackbarController?.show(message = resId)
                viewModel.dismissSuccessMessage()
            }
        }
    }
    // Surface session-save failures with a Retry action instead of silent data loss.
    val failedSession by viewModel.lastFailedSession.collectAsState()
    LaunchedEffect(failedSession) {
        if (failedSession == null) return@LaunchedEffect
        snackbarController?.show(
            message = R.string.msg_session_save_failed,
            actionLabel = R.string.btn_retry,
            duration = androidx.compose.material3.SnackbarDuration.Long,
            onAction = { viewModel.retrySessionSave() },
        )
    }

    // #503: navigation must run as a one-shot side effect, not during composition.
    // Dismissing the flag inside the composition body risked double navigation and
    // recomposition races; LaunchedEffect keys on the flag so it fires once per transition.
    LaunchedEffect(uiState.showPaywall) {
        if (!uiState.showPaywall) return@LaunchedEffect
        viewModel.dismissPaywall()
        onNavigateToPaywall()
    }

    // The same pieces are stacked in portrait and split in two panes on a short
    // screen (phone in landscape), where a single column hid the controls.
    val modeRow: @Composable () -> Unit = {
        AnimatedVisibility(
            visible = !sessionActive,
            enter = fadeIn(tween(MotionScheme.DURATION_FADE)) + slideInVertically { -it / 3 },
            exit = fadeOut(tween(MotionScheme.DURATION_FADE_FAST)) + slideOutVertically { -it / 3 },
        ) {
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                // All modes fit at once: Chrono, the other free one, used to sit
                // off-screen on a 360 dp phone with nothing hinting at it.
                val chipWidth = ((maxWidth - 24.dp) / 4).coerceIn(70.dp, 88.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
                ) {
                    FocusMode.entries.forEach { mode ->
                        ModeChip(
                            mode = mode,
                            isSelected = mode == uiState.selectedMode,
                            onClick = { viewModel.selectMode(mode) },
                            isLocked = !mode.isFreeTier && !uiState.isPro,
                            modifier = Modifier.width(chipWidth)
                        )
                    }
                }
            }
        }

    }

    val timerStage: @Composable (Dp, Boolean) -> Unit = { stageSize, compact ->
        // Cycle position is expressed ONCE by the pips below (#776 Batch A —
        // the numbered label next to them duplicated it, same dedupe as iOS #789).
        // TalkBack still reads "Session N of M" from the pips' contentDescription.
        val phaseLabel = stringResource(uiState.phaseLabelRes)

        // Single merged, live-region description for the whole timer node (super-review F1):
        // minute-granular time + phase + mode from the low-frequency a11yState, so TalkBack
        // announces once per minute and on phase changes instead of every 250ms tick, and the
        // inner digits/pips are no longer separately focusable (no double announcement).
        val timerContentDescription = stringResource(
            R.string.cd_focus_timer,
            stringResource(a11yState.phaseLabelRes),
            stringResource(R.string.minutes_format, a11yState.minutes),
            stringResource(a11yState.mode.labelRes),
        )

        FocusTimerStage(
            timerSize = stageSize,
            compact = compact,
            ringScale = ringScale,
            timerContentDescription = timerContentDescription,
            animatedAccentColor = animatedAccentColor,
            animatedProgress = animatedProgress,
            isRunning = uiState.isRunning,
            showDashedOverlay = !uiState.isRunning && uiState.selectedMode.defaultTotalSeconds == null,
            morphProgress = morphProgress,
            breatheScale = breatheScale,
            modeIcon = uiState.selectedMode.icon,
            displayTime = ringState.displayTime,
            sessionActive = sessionActive,
            // #1066 S1: only a minute/phase change rolls the digits — seconds swap dry.
            counterContentKey = { text -> "$phaseLabel|${text.substringBefore(':')}" },
            showMidpoint = showMidpoint,
            reduceMotion = reduceMotion,
            showPips = uiState.selectedMode == FocusMode.Pomodoro && sessionActive,
            completedSessions = uiState.completedSessions,
            sessionsBeforeLongBreak = uiState.sessionsBeforeLongBreak,
            phaseLabel = phaseLabel,
            breakSuggested = uiState.breakSuggested,
            isWaitingForNext = uiState.isWaitingForNext,
            nextPhaseIsBreak = uiState.currentPhase == FocusPhase.ShortBreak ||
                uiState.currentPhase == FocusPhase.LongBreak,
        )
    }

    val taskLink: @Composable () -> Unit = {
        Row(
            modifier = Modifier.padding(top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CompactFocusChip(
                text = uiState.linkedTaskName ?: stringResource(R.string.tap_to_link_task),
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Link,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                },
                onClick = { viewModel.onTaskLinkClick() },
                modifier = Modifier.weight(1f, fill = false),
            )
            // #1137: finish the task without leaving Focus or stopping the timer.
            uiState.linkedTaskName?.takeIf { sessionActive }?.let { taskName ->
                IconButton(onClick = { viewModel.completeLinkedTask() }) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = stringResource(R.string.cd_complete_named_task, taskName),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }

    }

    val controls: @Composable () -> Unit = {
        // #1066 S5: idle → live controls enter as one coordinated group (fade + rise),
        // instead of the stop button popping in beside a static start pill.
        val controlsFade = if (reduceMotion) 0 else MotionScheme.DURATION_FADE
        AnimatedContent(
            targetState = sessionActive,
            transitionSpec = {
                fadeIn(tween(controlsFade)) togetherWith fadeOut(tween(controlsFade))
            },
            label = "controls",
        ) { active ->
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = if (active) {
                Arrangement.spacedBy(20.dp, Alignment.CenterHorizontally)
            } else {
                Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally)
            },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val sessionActive = active
            // #1158: −/+ 5 min flank Start, as on iPhone and Mac.
            if (!sessionActive) {
                durationSteps?.let { steps ->
                    DurationStepButton(
                        icon = Icons.Rounded.Remove,
                        contentDescription = stringResource(R.string.cd_decrease_duration),
                        enabled = steps.canDecrease,
                        onClick = {
                            PepinilloHaptics.onControlTap(haptic, uiState.vibrationEnabled, light = true)
                            viewModel.decreaseDuration()
                        },
                    )
                }
            }
            if (sessionActive) {
                CircleControlButton(
                    onClick = {
                        PepinilloHaptics.onControlTap(haptic, uiState.vibrationEnabled)
                        viewModel.onStopClick()
                    },
                    containerColor = MaterialTheme.colorScheme.error.copy(alpha = 0.16f),
                    contentColor = MaterialTheme.colorScheme.error,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Stop,
                        contentDescription = stringResource(R.string.btn_stop),
                        modifier = Modifier.size(28.dp),
                    )
                }
            }

            Button(
                onClick = {
                    // Pause uses a lighter tap than start/resume for tactile contrast.
                    PepinilloHaptics.onControlTap(
                        haptic = haptic,
                        enabled = uiState.vibrationEnabled,
                        light = uiState.isRunning,
                    )
                    // On the first session start (idle state), request POST_NOTIFICATIONS
                    // on Android 13+. The session starts regardless of the user's choice.
                    if (!uiState.isRunning && !uiState.isPaused && !uiState.isWaitingForNext &&
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        ContextCompat.checkSelfPermission(
                            context, Manifest.permission.POST_NOTIFICATIONS,
                        ) != PackageManager.PERMISSION_GRANTED
                    ) {
                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                    viewModel.onStartStopClick()
                },
                modifier = Modifier
                    .weight(1f, fill = false)
                    .size(width = buttonWidth, height = buttonHeight),
                shape = RoundedCornerShape(buttonCornerRadius),
                colors = ButtonDefaults.buttonColors(
                    containerColor = animatedAccentColor,
                    contentColor = animatedOnAccentColor,
                ),
                contentPadding = if (primaryTimerActionVisual == PrimaryTimerActionVisual.StartExpanded) {
                    // Slim, so the label fits between −/+ on a 360 dp phone.
                    PaddingValues(horizontal = 8.dp)
                } else {
                    PaddingValues(0.dp)
                },
            ) {
                AnimatedContent(
                    targetState = primaryTimerActionVisual,
                    transitionSpec = {
                        // Reduce motion: swap instantly instead of cross-fading (P2m).
                        if (reduceMotion) {
                            fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                        } else {
                            fadeIn(tween(NavigationTransitions.DURATION_DETAIL)) togetherWith
                                fadeOut(tween(NavigationTransitions.DURATION_DETAIL))
                        }
                    },
                    label = "startStop",
                ) { visual ->
                    when (visual) {
                        PrimaryTimerActionVisual.Pause -> {
                            Icon(
                                imageVector = Icons.Rounded.Pause,
                                contentDescription = stringResource(R.string.btn_pause),
                                modifier = Modifier.size(32.dp),
                            )
                        }

                        PrimaryTimerActionVisual.PlayCompact -> {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = if (uiState.isPaused) {
                                    stringResource(R.string.btn_resume)
                                } else {
                                    stringResource(R.string.cd_start_timer)
                                },
                                modifier = Modifier.size(32.dp),
                            )
                        }

                        PrimaryTimerActionVisual.StartExpanded -> {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Rounded.PlayArrow,
                                    contentDescription = null,
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                // The tab above shows the mode; TalkBack still names it.
                                val startLabel = stringResource(
                                    R.string.cd_start_mode,
                                    stringResource(uiState.selectedMode.labelRes),
                                )
                                Text(
                                    text = stringResource(R.string.btn_start),
                                    modifier = Modifier.semantics { contentDescription = startLabel },
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }

            if (!sessionActive) {
                durationSteps?.let { steps ->
                    DurationStepButton(
                        icon = Icons.Rounded.Add,
                        contentDescription = stringResource(R.string.cd_increase_duration),
                        enabled = steps.canIncrease,
                        onClick = {
                            PepinilloHaptics.onControlTap(haptic, uiState.vibrationEnabled, light = true)
                            viewModel.increaseDuration()
                        },
                    )
                }
            }

            if (uiState.canSkip) {
                CircleControlButton(
                    onClick = {
                        PepinilloHaptics.onControlTap(haptic, uiState.vibrationEnabled, light = true)
                        viewModel.onSkipClick()
                    },
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipNext,
                        contentDescription = stringResource(R.string.cd_skip_phase),
                        modifier = Modifier.size(28.dp),
                    )
                }
            }
        }
        } // AnimatedContent (S5 coordinated controls)
    }

    val soundAndPrompts: @Composable () -> Unit = {

        CompactFocusChip(
            text = if (uiState.selectedSoundscape != null) {
                stringResource(uiState.selectedSoundscape!!.displayNameRes)
            } else {
                stringResource(R.string.soundscape_choose)
            },
            leadingIcon = {
                val soundscape = uiState.selectedSoundscape
                if (soundscape != null) {
                    Text(
                        text = soundscape.emoji,
                        style = MaterialTheme.typography.titleMedium,
                        // The chip text already names the soundscape.
                        modifier = Modifier.clearAndSetSemantics {},
                    )
                } else {
                    // #1139: a Material icon, not the 🔇 emoji TalkBack read aloud.
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.VolumeOff,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                }
            },
            trailingIcon = {
                Icon(
                    imageVector = Icons.Rounded.MusicNote,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
            },
            onClick = { viewModel.onSoundscapePickerClick() },
        )

        // Milestone celebration overlay (#776 Batch D) — full-screen, one
        // celebration at a time; consumes the record banner's slot.
        milestoneCelebration?.let { milestone ->
            val reminderOffer by viewModel.reminderOffer.collectAsState()
            val needsPermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            // Once blocked for good the system shows no prompt, so there is no offer.
            val canOffer = !needsPermission || activity?.let {
                ActivityCompat.shouldShowRequestPermissionRationale(it, Manifest.permission.POST_NOTIFICATIONS)
            } == true
            MilestoneCelebrationOverlay(
                milestone = milestone,
                onDismiss = { viewModel.consumeMilestoneCelebration() },
                reminderTimeText = reminderOffer?.takeIf { canOffer }?.timeText(context),
                onRemindMe = {
                    viewModel.consumeMilestoneCelebration()
                    if (needsPermission) {
                        reminderPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        viewModel.enableDailyReminder()
                    }
                },
            )
        }

        // No journal to carry the question: a card on the screen (#1137).
        taskPrompt?.takeUnless { uiState.showJournalSheet }?.let { prompt ->
            Spacer(modifier = Modifier.height(12.dp))
            LinkedTaskPromptCard(
                prompt = prompt,
                onComplete = { viewModel.completePromptedTask() },
                onKeepGoing = { viewModel.dismissTaskPrompt() },
                onUndo = { viewModel.undoTaskCompletion() },
            )
        }

        // Journal-disabled path: quiet record banner below the controls (#729).
        streakRecordCelebration?.let { record ->
            Spacer(modifier = Modifier.height(12.dp))
            StreakRecordBanner(
                streakDays = record,
                onCelebrationShown = { viewModel.onStreakRecordShown() },
            )
        }

        AnimatedVisibility(
            visible = uiState.selectedSoundscape != null && !sessionActive,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val volControlCd = stringResource(R.string.cd_volume_control)
                // Material icons instead of emoji Texts (super-review P2f): decorative
                // (null contentDescription) so they fold into the row semantics and only the
                // slider below is focusable/adjustable.
                Icon(
                    imageVector = Icons.Rounded.VolumeDown,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
                Slider(
                    value = uiState.soundscapeVolume,
                    onValueChange = { viewModel.setSoundscapeVolume(it) },
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 8.dp)
                        .semantics {
                            contentDescription = volControlCd
                        },
                    colors = SliderDefaults.colors(
                        thumbColor = animatedAccentColor,
                        activeTrackColor = animatedAccentColor,
                    ),
                )
                Icon(
                    imageVector = Icons.Rounded.VolumeUp,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val availableHeight = maxHeight
        if (maxWidth > maxHeight && maxHeight < 480.dp) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 24.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(24.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    // 56 dp: vertical padding plus the phase label under the ring.
                    timerStage((availableHeight - 56.dp).coerceIn(140.dp, timerSize.dp), true)
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    modeRow()
                    taskLink()
                    Spacer(modifier = Modifier.height(16.dp))
                    controls()
                    Spacer(modifier = Modifier.height(16.dp))
                    soundAndPrompts()
                }
            }
        } else {
            // On a short phone the ring gives up height first and the rest scrolls;
            // Start used to be squeezed out of the screen.
            val isShort = maxHeight < 720.dp
            val reservedHeight = when {
                sessionActive -> 252.dp
                uiState.selectedSoundscape != null -> 382.dp
                else -> 322.dp
            }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .then(
                        if (isShort) {
                            Modifier
                                .verticalScroll(rememberScrollState())
                                .heightIn(min = availableHeight)
                        } else {
                            Modifier
                        },
                    )
                    .padding(horizontal = 24.dp, vertical = if (isShort) 8.dp else 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                modeRow()
                if (!sessionActive) {
                    Spacer(modifier = Modifier.height(if (isShort) 8.dp else 22.dp))
                }
                Spacer(modifier = Modifier.weight(if (sessionActive) 0.55f else 0.28f))
                if (isShort) {
                    timerStage((availableHeight - reservedHeight).coerceIn(160.dp, timerSize.dp), true)
                } else {
                    timerStage(timerSize.dp, false)
                }
                taskLink()
                if (isShort) {
                    Spacer(modifier = Modifier.height(12.dp))
                }
                Spacer(modifier = Modifier.weight(if (sessionActive) 0.8f else 1f))
                controls()
                Spacer(modifier = Modifier.height(16.dp))
                soundAndPrompts()
            }
        }
    }

    if (uiState.showTaskPicker) {
        TaskPickerDialog(
            tasks = activeTasks,
            currentLinkedTaskName = uiState.linkedTaskName,
            onTaskSelected = { taskId -> viewModel.linkTask(taskId) },
            onDismiss = { viewModel.dismissTaskPicker() },
        )
    }

    if (uiState.showSoundscapePicker) {
        SoundscapePickerSheet(
            currentSoundscape = uiState.selectedSoundscape,
            onSoundscapeSelected = { viewModel.selectSoundscape(it) },
            onDismiss = { viewModel.dismissSoundscapePicker() },
            onNavigateToPaywall = onNavigateToPaywall,
        )
    }

    // Journal-disabled path: compact non-blocking banner under the timer, auto-dismissed
    // after 8 s (#729). The journal-enabled path dismisses via save/skip.
    LaunchedEffect(streakRecordCelebration, uiState.showJournalSheet) {
        if (streakRecordCelebration != null && !uiState.showJournalSheet) {
            delay(8000)
            viewModel.consumeStreakRecordCelebration()
        }
    }

    // The confirmation leaves on its own; an unanswered question stays.
    LaunchedEffect(taskPrompt, uiState.showJournalSheet) {
        if (taskPrompt?.isCompleted == true && !uiState.showJournalSheet) {
            delay(8000)
            viewModel.dismissTaskPrompt()
        }
    }

    if (uiState.showJournalSheet) {
        val journalSessionCompleted by viewModel.journalSessionCompleted.collectAsState()
        SessionJournalSheet(
            sessionCompleted = journalSessionCompleted,
            onSave = { note, rating -> viewModel.saveJournalEntry(note, rating) },
            onSkip = { viewModel.skipJournal() },
            onDismiss = { viewModel.skipJournal() },
            streakRecord = streakRecordCelebration,
            onRecordShown = { viewModel.onStreakRecordShown() },
            taskQuestion = taskPrompt?.let { prompt ->
                {
                    LinkedTaskPromptCard(
                        prompt = prompt,
                        onComplete = { viewModel.completePromptedTask() },
                        onKeepGoing = { viewModel.dismissTaskPrompt() },
                        onUndo = { viewModel.undoTaskCompletion() },
                    )
                }
            },
        )
    }

    if (uiState.showStopConfirmation) {
        AlertDialog(
            onDismissRequest = { viewModel.dismissStopConfirmation() },
            title = { Text(stringResource(R.string.stop_confirm_title)) },
            text = { Text(stringResource(R.string.stop_confirm_body)) },
            confirmButton = {
                TextButton(
                    onClick = { viewModel.confirmStop() },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                ) {
                    Text(stringResource(R.string.btn_stop))
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.dismissStopConfirmation() }) {
                    Text(stringResource(R.string.btn_cancel))
                }
            },
        )
    }

}

private enum class PrimaryTimerActionVisual {
    StartExpanded,
    Pause,
    PlayCompact,
}

@Composable
private fun CircleControlButton(
    onClick: () -> Unit,
    containerColor: Color,
    contentColor: Color,
    content: @Composable () -> Unit,
) {
    Button(
        onClick = onClick,
        modifier = Modifier.size(56.dp),
        shape = CircleShape,
        colors = ButtonDefaults.buttonColors(
            containerColor = containerColor,
            contentColor = contentColor,
        ),
        contentPadding = PaddingValues(0.dp),
    ) {
        content()
    }
}

@Composable
private fun DurationStepButton(
    icon: ImageVector,
    contentDescription: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    FilledTonalIconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.size(56.dp),
        colors = IconButtonDefaults.filledTonalIconButtonColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
    ) {
        Icon(imageVector = icon, contentDescription = contentDescription)
    }
}

@Composable
private fun CompactFocusChip(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    minHeight: Dp = 48.dp,
) {
    Row(
        modifier = modifier
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.62f))
            .clickable(onClick = onClick)
            .height(minHeight)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (leadingIcon != null) {
            leadingIcon()
            Spacer(modifier = Modifier.width(8.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (trailingIcon != null) {
            Spacer(modifier = Modifier.width(8.dp))
            trailingIcon()
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun FocusScreenPreview() {
    PepinilloTheme {
        FocusScreen()
    }
}
