package dev.creapolis.pepinillo.ui.components

import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The app's single content-width cap (issue #1068 S1/S2, UX Brief of this
 * issue): 600 dp, the Material 3 reading measure. Compact phones are narrower
 * than the cap, so there the modifier is a transparent no-op; on tablets,
 * foldables and desktop windows the content reads as one centered column.
 */
val PepinilloContentMaxWidth: Dp = 600.dp

/**
 * Caps the measured content width to [max] and centers it horizontally,
 * top-anchored, within whatever width the parent offers.
 *
 * Shared vocabulary for every column screen and modal sheet (#1068 S1/S2):
 * prepend it right after the incoming `modifier` —
 * `modifier.pepinilloContentWidth().fillMaxSize()...` — so the screen keeps
 * its own chain untouched.
 *
 * A plain `layout` modifier on purpose: no semantics, no animation, no
 * window-size plumbing — TalkBack traversal and touch targets are unchanged,
 * and the cap needs no recomputation under future foldable postures.
 */
fun Modifier.pepinilloContentWidth(max: Dp = PepinilloContentMaxWidth): Modifier = layout { measurable, constraints ->
    val capped = if (constraints.hasBoundedWidth) {
        constraints.copy(maxWidth = constraints.maxWidth.coerceAtMost(max.roundToPx()))
    } else {
        constraints
    }
    val placeable = measurable.measure(capped)
    layout(constraints.maxWidth, placeable.height) {
        val x = if (constraints.hasBoundedWidth) {
            ((constraints.maxWidth - placeable.width) / 2).coerceAtLeast(0)
        } else {
            0
        }
        placeable.placeRelative(x, 0)
    }
}
