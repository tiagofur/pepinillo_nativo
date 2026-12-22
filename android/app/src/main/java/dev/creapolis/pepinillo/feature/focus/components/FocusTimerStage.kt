package dev.creapolis.pepinillo.feature.focus.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.creapolis.pepinillo.ui.theme.MotionScheme
import dev.creapolis.pepinillo.ui.theme.isReduceMotionEnabled
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import dev.creapolis.pepinillo.R
import dev.creapolis.pepinillo.ui.components.AnimatedCounter
import dev.creapolis.pepinillo.ui.theme.HeroTimerTextStyle
import dev.creapolis.pepinillo.ui.theme.HeroTimerTextStyleActive
import dev.creapolis.pepinillo.ui.theme.isAppInDarkTheme

/**
 * The hero timer stage (issue #1066 S0): ring, ambient glow, mode icon, digits,
 * cycle pips, phase label and the transient banners — extracted VERBATIM from
 * FocusScreen.kt with zero behaviour change, so the motion work of #1066 S1–S7
 * edits one focused file instead of a 900-line screen.
 *
 * Every parameter mirrors the state the screen already computed (the extraction
 * is a cut/paste; naming maps 1:1 to the previous locals).
 */
@Composable
fun FocusTimerStage(
    timerSize: Dp,
    compact: Boolean,
    ringScale: Float,
    timerContentDescription: String,
    animatedAccentColor: Color,
    animatedProgress: Float,
    isRunning: Boolean,
    showDashedOverlay: Boolean,
    morphProgress: Float,
    breatheScale: Float,
    modeIcon: ImageVector,
    displayTime: String,
    sessionActive: Boolean,
    counterContentKey: (String) -> Any,
    showMidpoint: Boolean,
    reduceMotion: Boolean,
    showPips: Boolean,
    completedSessions: Int,
    sessionsBeforeLongBreak: Int,
    phaseLabel: String,
    breakSuggested: Boolean,
    isWaitingForNext: Boolean,
    nextPhaseIsBreak: Boolean,
    modifier: Modifier = Modifier,
) {
    // #1139: the label sat at the column's start edge, left of the ring —
    // center every child like the controls below (iOS parity).
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        // Issue #1066 (S6): on tablet-class min-dimension the ring scales with
        // the available size (capped at 480dp, iPad parity) and the digits follow
        // at ~22% of the diameter; compact widths (incl. phone landscape, whose
        // min dimension stays small) keep the fixed phone sizing + tokens.
        // Review r1: the digit/font override applies ONLY to the proportional
        // branch — the phone keeps the 56sp/62sp Hero tokens untouched.
        BoxWithConstraints {
            val basis = minOf(maxWidth, maxHeight)
            val useProportional = !compact && basis >= 480.dp
            val stageSize: Dp = if (useProportional) {
                minOf(basis * 0.62f, 480.dp)
            } else {
                timerSize
            }
            val digitSp = (stageSize.value * 0.22f).coerceIn(56f, 128f)
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(stageSize)
                .scale(ringScale)
                .clearAndSetSemantics {
                    contentDescription = timerContentDescription
                    liveRegion = LiveRegionMode.Polite
                },
        ) {
            // Ambient Radial Glow
            Box(
                modifier = Modifier
                    .size(stageSize)
                    .background(
                        Brush.radialGradient(
                            colors = listOf(
                                animatedAccentColor.copy(alpha = if (isAppInDarkTheme()) 0.04f else 0.07f),
                                Color.Transparent
                            )
                        )
                    )
            )

            CircularTimerRing(
                progress = animatedProgress,
                ringColor = animatedAccentColor,
                // Track tinted with the mode color at 0.18 — identical to the iOS track
                // (Tiago's call: softer, lower-contrast; cross-platform parity).
                trackColor = animatedAccentColor.copy(alpha = 0.18f),
                // Stroke scales with the proportional ring (floor 13dp) so the
                // big ring doesn't read thin next to the scaled digits (r1).
                strokeWidth = if (useProportional) {
                    (13.dp * (stageSize.value / 292f)).coerceAtLeast(13.dp)
                } else {
                    if (sessionActive) 13.dp else 11.dp
                },
                modifier = Modifier.size(stageSize),
                isRunning = isRunning,
                showDashedOverlay = showDashedOverlay,
                morphProgress = morphProgress,
            )
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    imageVector = modeIcon,
                    contentDescription = null,
                    tint = animatedAccentColor,
                    modifier = Modifier
                        .size(24.dp)
                        .scale(breatheScale),
                )
                Spacer(modifier = Modifier.height(10.dp))
                AnimatedCounter(
                    // #505: read the 4Hz displayTime so the digits stay in lockstep with the ring.
                    text = displayTime,
                    // Hero digits scale with the ring ONLY in the proportional
                    // (tablet) branch — compact keeps the 56sp/62sp tokens (#1066 r1).
                    style = if (useProportional) {
                        (if (sessionActive) HeroTimerTextStyleActive else HeroTimerTextStyle)
                            .copy(fontSize = digitSp.sp)
                    } else {
                        val hero = if (sessionActive) HeroTimerTextStyleActive else HeroTimerTextStyle
                        // Short screens: the digits shrink with the ring.
                        val fullSize = if (sessionActive) 292.dp else 268.dp
                        if (compact) hero.copy(fontSize = hero.fontSize * (stageSize / fullSize)) else hero
                    },
                    color = MaterialTheme.colorScheme.onSurface,
                    contentKey = counterContentKey,
                )
                AnimatedVisibility(visible = showPips) {
                    CycleProgressPips(
                        completed = completedSessions,
                        total = sessionsBeforeLongBreak.coerceAtLeast(1),
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }
        }
        } // BoxWithConstraints (S6 proportional sizing)

        // Issue #1066 (S2): the phase label crossfades instead of swapping dry;
        // "Remove animations" collapses it to an instant swap.
        val labelFade = if (reduceMotion) 0 else MotionScheme.DURATION_FADE
        AnimatedContent(
            targetState = phaseLabel,
            transitionSpec = { fadeIn(tween(labelFade)) togetherWith fadeOut(tween(labelFade)) },
            contentAlignment = Alignment.Center,
            label = "phaseLabel",
        ) { label ->
            Text(
                text = label.uppercase(),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                letterSpacing = 2.sp,
                // Secondary parity with iOS (#789-followup): the phase label is a
                // quiet caption — the ring is the only element in mode color.
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 14.dp),
            )
        }

        AnimatedVisibility(
            visible = breakSuggested,
            enter = fadeIn(tween(if (reduceMotion) 0 else MotionScheme.DURATION_FADE)),
            exit = fadeOut(tween(if (reduceMotion) 0 else MotionScheme.DURATION_FADE_FAST)),
        ) {
            Text(
                text = stringResource(R.string.break_suggestion_text),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .padding(top = 10.dp)
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.medium)
                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f))
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            )
        }

        // Issue #1066 (S3): the midpoint banner — raised by the ViewModel on the
        // 4Hz crossing and retracted after >= 3s, immune to the 1Hz sampling.
        AnimatedVisibility(
            visible = showMidpoint,
            enter = fadeIn(tween(if (reduceMotion) 0 else MotionScheme.DURATION_FADE)),
            exit = fadeOut(tween(if (reduceMotion) 0 else MotionScheme.DURATION_FADE_FAST)),
        ) {
            Text(
                text = stringResource(R.string.halfway_text),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.primary,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .padding(top = 10.dp)
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.medium)
                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f))
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            )
        }

        // Distinguish "Waiting for next phase" from "Paused": surface a confirmation
        // banner so the user knows the previous phase finished and a tap starts the next one.
        AnimatedVisibility(
            visible = isWaitingForNext && !breakSuggested,
            enter = fadeIn(tween(if (reduceMotion) 0 else MotionScheme.DURATION_FADE)),
            exit = fadeOut(tween(if (reduceMotion) 0 else MotionScheme.DURATION_FADE_FAST)),
        ) {
            Text(
                text = stringResource(
                    if (nextPhaseIsBreak) R.string.msg_focus_complete_text
                    else R.string.msg_short_break_over_text,
                ),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.tertiary,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .padding(top = 10.dp)
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.medium)
                    .background(MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.4f))
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            )
        }
    }
}

/**
 * Row of pips showing progress through the Pomodoro cycle toward the long break.
 * Filled pips = completed work sessions; the current/active pip is emphasized;
 * remaining pips are dimmed. Replaces the bare "completedSessions + 1" number.
 */
@Composable
fun CycleProgressPips(
    completed: Int,
    total: Int,
    modifier: Modifier = Modifier,
) {
    val activeColor = MaterialTheme.colorScheme.primary
    val dimColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f)
    val activeIndex = completed.coerceIn(0, total - 1)
    val cycleDescription = stringResource(R.string.cd_cycle_progress, completed, total)
    Row(
        modifier = modifier.semantics {
            contentDescription = cycleDescription
        },
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (i in 0 until total) {
            val isDone = i < completed
            val isActive = i == activeIndex && completed < total
            val color = when {
                isDone -> activeColor
                isActive -> activeColor.copy(alpha = 0.6f)
                else -> dimColor
            }
            Box(
                modifier = Modifier
                    .size(width = 14.dp, height = 5.dp)
                    .clip(androidx.compose.foundation.shape.RoundedCornerShape(3.dp))
                    .background(color),
            )
        }
    }
}
