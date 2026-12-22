package dev.creapolis.pepinillo.feature.tasks

import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.withTimeoutOrNull

private const val APPEAR_TIMEOUT_MILLIS = 1_000L
private const val VIEWPORT_SETTLE_MILLIS = 150L

/** Scrolls to a task that was just added, and again while the keyboard closes:
 *  the list grows, then shrinks when the bottom bar returns, which hid the last row. */
@OptIn(FlowPreview::class)
internal suspend fun LazyListState.revealAddedTask(dragState: TaskDragReorderState, taskId: String) {
    // Until the list has laid the row out, a scroll stops one row short.
    fun index() = dragState.displayTasks.indexOfFirst { it.id == taskId }
        .takeIf { it < layoutInfo.totalItemsCount } ?: -1

    val added = withTimeoutOrNull(APPEAR_TIMEOUT_MILLIS) { snapshotFlow { index() }.first { it >= 0 } } ?: return
    animateScrollToItem(added)

    val viewportChanged = snapshotFlow { layoutInfo.viewportSize.height }
        .drop(1)
        .debounce(VIEWPORT_SETTLE_MILLIS)
        .map { true }
    // Someone who scrolls away by hand keeps their place.
    val userScrolled = interactionSource.interactions.filterIsInstance<DragInteraction.Start>().map { false }
    merge(viewportChanged, userScrolled).takeWhile { it }.collect {
        index().takeIf { it >= 0 }?.let { animateScrollToItem(it) }
    }
}
