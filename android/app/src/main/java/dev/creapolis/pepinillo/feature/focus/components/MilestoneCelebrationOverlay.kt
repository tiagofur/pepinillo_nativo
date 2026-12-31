package dev.creapolis.pepinillo.feature.focus.components

import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.material3.Surface
import androidx.compose.ui.window.Dialog
import androidx.compose.animation.core.Animatable
import dev.creapolis.pepinillo.ui.theme.MotionScheme
import dev.creapolis.pepinillo.ui.theme.isReduceMotionEnabled
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.creapolis.pepinillo.R
import dev.creapolis.pepinillo.domain.celebration.Milestone

/**
 * Full-screen milestone celebration (#776 Batch D — Material 3 expression of
 * the iOS #774 overlay): dim scrim, a single spring pop for the emoji, title
 * and subtitle, and a "keep going" button. Tap anywhere dismisses. Material
 * restraint over confetti: the haptic waveform fires from the ViewModel.
 */
@Composable
fun MilestoneCelebrationOverlay(
    milestone: Milestone,
    onDismiss: () -> Unit,
    /** Formatted reminder time; when set, the card also offers the daily reminder. */
    reminderTimeText: String? = null,
    onRemindMe: () -> Unit = {},
) {
    val pop = remember { Animatable(0.6f) }
    // Issue #1065 (S4): the inline spring duplicated effectsSpring and ignored
    // "Remove animations" — the tokenized spec snaps under the accessibility flag.
    val reduceMotion = isReduceMotionEnabled()
    LaunchedEffect(milestone) {
        pop.animateTo(
            targetValue = 1f,
            animationSpec = MotionScheme.effectsSpring(reduceMotion = reduceMotion),
        )
    }

    val emoji = milestoneEmoji(milestone)
    val title = milestoneTitle(milestone)
    val subtitle = milestoneSubtitle(milestone)

    // #1136: drawn inside FocusScreen's Column, the full-size scrim became a
    // flat gray block that pushed the ring off screen. A dialog floats above
    // the layout and gives the celebration a real Material 3 surface.
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 6.dp,
            modifier = Modifier.graphicsLayer {
                scaleX = pop.value
                scaleY = pop.value
                alpha = pop.value.coerceIn(0f, 1f)
            },
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier.padding(horizontal = 28.dp, vertical = 32.dp),
            ) {
                Text(
                    text = emoji,
                    fontSize = 56.sp,
                    modifier = Modifier.clearAndSetSemantics {},
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(20.dp))
                if (reminderTimeText == null) {
                    Button(onClick = onDismiss) {
                        Text(text = stringResource(R.string.celebration_keep_going))
                    }
                } else {
                    Button(onClick = onRemindMe) {
                        Text(
                            text = stringResource(R.string.onboarding_reminder_enable, reminderTimeText),
                            textAlign = TextAlign.Center,
                        )
                    }
                    TextButton(onClick = onDismiss) {
                        Text(text = stringResource(R.string.celebration_keep_going))
                    }
                }
            }
        }
    }
}

private fun milestoneEmoji(milestone: Milestone): String = when (milestone) {
    is Milestone.FirstSession -> "🎯"
    is Milestone.StreakDay -> when {
        milestone.days >= 30 -> "🏆"
        milestone.days >= 14 -> "🔥"
        else -> "⚡"
    }
    is Milestone.SessionCount -> when {
        milestone.count >= 100 -> "💎"
        milestone.count >= 50 -> "🌟"
        else -> "✨"
    }
    is Milestone.PersonalBest -> "🚀"
}

@Composable
private fun milestoneTitle(milestone: Milestone): String = when (milestone) {
    is Milestone.FirstSession -> stringResource(R.string.celebration_first_title)
    is Milestone.StreakDay ->
        stringResource(R.string.celebration_streak_title, milestone.days)
    is Milestone.SessionCount ->
        stringResource(R.string.celebration_sessions_title, milestone.count)
    is Milestone.PersonalBest ->
        stringResource(R.string.celebration_best_title, dev.creapolis.pepinillo.ui.localization.durationText(milestone.minutes))
}

@Composable
private fun milestoneSubtitle(milestone: Milestone): String = when (milestone) {
    is Milestone.FirstSession -> stringResource(R.string.celebration_first_subtitle)
    is Milestone.StreakDay -> when (milestone.days) {
        in 1..13 -> stringResource(R.string.celebration_streak_7_subtitle)
        in 14..29 -> stringResource(R.string.celebration_streak_14_subtitle)
        else -> stringResource(R.string.celebration_streak_30_subtitle)
    }
    is Milestone.SessionCount -> when {
        milestone.count >= 100 -> stringResource(R.string.celebration_sessions_100_subtitle)
        milestone.count >= 50 -> stringResource(R.string.celebration_sessions_50_subtitle)
        else -> stringResource(R.string.celebration_sessions_10_subtitle)
    }
    is Milestone.PersonalBest ->
        stringResource(R.string.celebration_best_subtitle, milestone.minutes)
}

