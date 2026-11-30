package dev.creapolis.pepinillo.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.creapolis.pepinillo.ui.theme.MotionScheme
import dev.creapolis.pepinillo.ui.theme.isReduceMotionEnabled
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle

/**
 * Number roll for live counters (#776 Batch B): new values slide up under the
 * old ones and crossfade — the Material 3 counterpart of iOS numericText.
 * Snappy, no bounce: counters are information, not celebration.
 *
 * Issue #1065 (S4): the 150 ms fade is the [MotionScheme.DURATION_COUNTER_FADE]
 * token (was inline) and snaps to an instant swap under "Remove animations".
 *
 * Issue #1066 (S1): [contentKey] scopes the roll — when the keys of the old and
 * new text match (e.g. only the seconds of a timer changed) the swap is
 * instant; a key change (minute, phase) rolls. Defaults to rolling on every
 * change, preserving the dashboard behaviour.
 */
@Composable
fun AnimatedCounter(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.titleLarge,
    color: Color = MaterialTheme.colorScheme.onSurface,
    fontWeight: FontWeight? = null,
    contentKey: ((String) -> Any)? = null,
) {
    // Fade-only, deliberately subtle (#776 Batch B feedback): a timer must
    // never demand attention — the user is focusing. No slide, ~150 ms.
    val fadeDuration = if (isReduceMotionEnabled()) 0 else MotionScheme.DURATION_COUNTER_FADE
    AnimatedContent(
        targetState = text,
        transitionSpec = {
            // null contentKey = roll on every change (dashboard contract); a key
            // only snaps the seconds-dry swaps of its own caller.
            val instant = contentKey?.let { it(initialState) == it(targetState) } ?: false
            if (instant) {
                fadeIn(tween(0)) togetherWith fadeOut(tween(0))
            } else {
                fadeIn(tween(fadeDuration)) togetherWith fadeOut(tween(fadeDuration))
            }
        },
        label = "counter",
        modifier = modifier,
    ) { value ->
        Text(
            text = value,
            style = style,
            color = color,
            fontWeight = fontWeight,
        )
    }
}
