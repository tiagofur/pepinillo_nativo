package dev.creapolis.pepinillo.feature.tasks

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import dev.creapolis.pepinillo.feature.tasks.model.Task
import dev.creapolis.pepinillo.ui.theme.MotionScheme
import kotlinx.coroutines.delay

/** Layout geometry for a single visible row, decoupled from Compose for JVM testing. */
internal data class DragItemMetrics(
    val id: String,
    val index: Int,
    val offset: Int,
    val size: Int,
)

internal fun List<LazyListItemInfo>.toDragMetrics(): List<DragItemMetrics> =
    mapNotNull { info ->
        val id = info.key as? String ?: return@mapNotNull null
        DragItemMetrics(id = id, index = info.index, offset = info.offset, size = info.size)
    }

/**
 * State holder for drag-to-reorder in the Plan task list (#1071).
 *
 * Keyed strictly by stable task ID (never by mutable list index) so swapping rows never
 * cancels an active pointer gesture, verifies layout-pass index parity before evaluating
 * swaps so stale pre-layout metrics cannot cause reverse-swap oscillation, gates edge
 * auto-scroll on explicit user drag direction, excludes completed rows (including rows
 * held mid-celebration), and reconciles cleanly with upstream [filteredTasks] emissions.
 */
@Stable
internal class TaskDragReorderState(initialTasks: List<Task> = emptyList()) {

    var displayTasks: List<Task> by mutableStateOf(initialTasks)
        private set

    var draggedTaskId: String? by mutableStateOf(null)
        private set

    var draggedOffsetY: Float by mutableFloatStateOf(0f)
        private set

    /** Active ID order waiting for Room to emit after a committed drop (prevents 1-frame flicker). */
    var pendingOrderIds: List<String>? by mutableStateOf(null)
        private set

    val isDragging: Boolean
        get() = draggedTaskId != null

    private var initialActiveIds: List<String> = emptyList()

    /** Last non-zero user pointer delta Y; never updated by synthetic auto-scroll compensation. */
    private var userDragDirection: Float = 0f

    fun syncFromSource(sourceTasks: List<Task>) {
        if (isDragging) return
        val pending = pendingOrderIds
        if (pending != null) {
            val sourceActiveIds = sourceTasks.filter { !it.isCompleted }.map { it.id }
            val caughtUp = sourceActiveIds == pending
            val membershipChanged = sourceActiveIds.toSet() != pending.toSet()
            if (!caughtUp && !membershipChanged) return
            pendingOrderIds = null
        }
        displayTasks = sourceTasks
    }

    fun clearPendingAndSync(sourceTasks: List<Task>) {
        if (isDragging) return
        pendingOrderIds = null
        displayTasks = sourceTasks
    }

    fun startDrag(taskId: String): Boolean {
        val task = displayTasks.firstOrNull { it.id == taskId } ?: return false
        if (task.isCompleted) return false
        draggedTaskId = taskId
        draggedOffsetY = 0f
        userDragDirection = 0f
        pendingOrderIds = null
        initialActiveIds = displayTasks.filter { !it.isCompleted }.map { it.id }
        return true
    }

    /** Processes a user pointer drag delta; updates [userDragDirection] and evaluates swaps. */
    fun dragBy(
        deltaY: Float,
        visibleItems: List<DragItemMetrics>,
        onSwap: ((fromIndex: Int, toIndex: Int) -> Unit)? = null,
    ): Boolean {
        if (!isDragging) return false
        if (deltaY != 0f) userDragDirection = deltaY
        return applyOffsetAndCheckSwap(deltaY, visibleItems, onSwap)
    }

    /**
     * Applies synthetic viewport scroll compensation without altering [userDragDirection],
     * keeping the dragged row pinned under the finger while auto-scrolling.
     */
    fun applyScrollCompensation(
        scrollDeltaY: Float,
        visibleItems: List<DragItemMetrics>,
        onSwap: ((fromIndex: Int, toIndex: Int) -> Unit)? = null,
    ): Boolean {
        if (!isDragging || scrollDeltaY == 0f) return false
        return applyOffsetAndCheckSwap(scrollDeltaY, visibleItems, onSwap)
    }

    private fun applyOffsetAndCheckSwap(
        deltaY: Float,
        visibleItems: List<DragItemMetrics>,
        onSwap: ((fromIndex: Int, toIndex: Int) -> Unit)?,
    ): Boolean {
        val activeId = draggedTaskId ?: return false
        // Always accumulate touch/scroll offset so pointer movement is never dropped.
        draggedOffsetY += deltaY
        val currentIndex = displayTasks.indexOfFirst { it.id == activeId }
        if (currentIndex == -1) return false
        val currentInfo = visibleItems.firstOrNull { it.id == activeId } ?: return false
        // Wait for Compose measure/layout to reflect any previous swap before checking again.
        if (currentInfo.index != currentIndex) return false

        val draggedTop = currentInfo.offset + draggedOffsetY
        val draggedBottom = draggedTop + currentInfo.size

        // Downward swap: compensate by exact layout delta (handles unequal row heights).
        val nextIndex = currentIndex + 1
        if (nextIndex in displayTasks.indices && !displayTasks[nextIndex].isCompleted) {
            val nextInfo = visibleItems.firstOrNull { it.id == displayTasks[nextIndex].id }
            if (
                nextInfo != null &&
                nextInfo.index == nextIndex &&
                nextInfo.offset > currentInfo.offset &&
                draggedBottom > nextInfo.offset + nextInfo.size / 2f
            ) {
                val layoutDelta = (nextInfo.offset + nextInfo.size) - (currentInfo.offset + currentInfo.size)
                swapItems(currentIndex, nextIndex)
                draggedOffsetY -= layoutDelta
                onSwap?.invoke(currentIndex, nextIndex)
                return true
            }
        }

        // Upward swap: symmetric layout delta so adjacent tall/short rows cannot oscillate.
        val prevIndex = currentIndex - 1
        if (prevIndex in displayTasks.indices && !displayTasks[prevIndex].isCompleted) {
            val prevInfo = visibleItems.firstOrNull { it.id == displayTasks[prevIndex].id }
            if (
                prevInfo != null &&
                prevInfo.index == prevIndex &&
                prevInfo.offset < currentInfo.offset &&
                draggedTop < prevInfo.offset + prevInfo.size / 2f
            ) {
                val layoutDelta = prevInfo.offset - currentInfo.offset
                swapItems(currentIndex, prevIndex)
                draggedOffsetY -= layoutDelta
                onSwap?.invoke(currentIndex, prevIndex)
                return true
            }
        }

        return false
    }

    /** Returns the new ordered active task IDs when order changed, or null on no-op drop. */
    fun endDrag(): List<String>? {
        if (!isDragging) return null
        val finalActiveIds = displayTasks.filter { !it.isCompleted }.map { it.id }
        val changed = finalActiveIds != initialActiveIds
        draggedTaskId = null
        draggedOffsetY = 0f
        userDragDirection = 0f
        initialActiveIds = emptyList()
        pendingOrderIds = if (changed) finalActiveIds else null
        return if (changed) finalActiveIds else null
    }

    fun cancelDrag() {
        draggedTaskId = null
        draggedOffsetY = 0f
        userDragDirection = 0f
        initialActiveIds = emptyList()
        pendingOrderIds = null
    }

    /**
     * Computes a proportional viewport scroll step when dragging into the top/bottom edge.
     * Gated on explicit [userDragDirection] and layout index parity so stationary long-presses
     * or pre-layout post-swap frames never trigger runaway auto-scroll.
     */
    fun computeEdgeScrollDelta(
        viewportStart: Int,
        viewportEnd: Int,
        visibleItems: List<DragItemMetrics>,
        edgeThresholdPx: Float,
        maxStepPx: Float,
    ): Float {
        val activeId = draggedTaskId ?: return 0f
        if (edgeThresholdPx <= 0f || userDragDirection == 0f) return 0f
        val currentIndex = displayTasks.indexOfFirst { it.id == activeId }
        if (currentIndex == -1) return 0f
        val currentInfo = visibleItems.firstOrNull { it.id == activeId } ?: return 0f
        if (currentInfo.index != currentIndex) return 0f

        val draggedTop = currentInfo.offset + draggedOffsetY
        val draggedBottom = draggedTop + currentInfo.size
        if (userDragDirection < 0f) {
            val topOvershoot = (viewportStart + edgeThresholdPx) - draggedTop
            if (topOvershoot > 0f) return -((topOvershoot / edgeThresholdPx).coerceIn(0f, 1f) * maxStepPx)
        } else if (userDragDirection > 0f) {
            val bottomOvershoot = draggedBottom - (viewportEnd - edgeThresholdPx)
            if (bottomOvershoot > 0f) return (bottomOvershoot / edgeThresholdPx).coerceIn(0f, 1f) * maxStepPx
        }
        return 0f
    }

    private fun swapItems(fromIndex: Int, toIndex: Int) {
        val mutable = displayTasks.toMutableList()
        val moved = mutable.removeAt(fromIndex)
        mutable.add(toIndex, moved)
        displayTasks = mutable
    }
}

@Composable
internal fun rememberTaskDragReorderState(
    filteredTasks: List<Task>,
    lazyListState: LazyListState,
    vibrationEnabled: Boolean,
    resetKey: Any?,
): Pair<TaskDragReorderState, (Int, Int) -> Unit> {
    val dragState = remember { TaskDragReorderState(filteredTasks) }
    val currentFilteredTasks by rememberUpdatedState(filteredTasks)
    val currentVibration by rememberUpdatedState(vibrationEnabled)
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val edgeThresholdPx = with(density) { 56.dp.toPx() }
    val maxScrollStepPx = with(density) { 12.dp.toPx() }

    val handleSwap: (Int, Int) -> Unit = remember(lazyListState, haptic) {
        { fromIndex, toIndex ->
            val firstVisible = lazyListState.firstVisibleItemIndex
            if (fromIndex == firstVisible || toIndex == firstVisible) {
                lazyListState.requestScrollToItem(firstVisible, lazyListState.firstVisibleItemScrollOffset)
            }
            if (currentVibration) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }

    // Re-sync whenever filteredTasks emits OR dragging ends (#1071).
    LaunchedEffect(filteredTasks, dragState.isDragging) { dragState.syncFromSource(filteredTasks) }
    LaunchedEffect(resetKey) {
        if (dragState.isDragging) dragState.cancelDrag()
        dragState.clearPendingAndSync(currentFilteredTasks)
    }
    LaunchedEffect(dragState.pendingOrderIds) {
        if (dragState.pendingOrderIds != null) {
            delay(400L)
            dragState.clearPendingAndSync(currentFilteredTasks)
        }
    }
    LaunchedEffect(dragState.isDragging) {
        if (!dragState.isDragging) return@LaunchedEffect
        while (dragState.isDragging) {
            withFrameNanos { }
            val layoutInfo = lazyListState.layoutInfo
            val step = dragState.computeEdgeScrollDelta(
                viewportStart = layoutInfo.viewportStartOffset,
                viewportEnd = layoutInfo.viewportEndOffset,
                visibleItems = layoutInfo.visibleItemsInfo.toDragMetrics(),
                edgeThresholdPx = edgeThresholdPx,
                maxStepPx = maxScrollStepPx,
            )
            if (step != 0f) {
                val consumed = lazyListState.scrollBy(step)
                if (consumed != 0f) {
                    dragState.applyScrollCompensation(
                        scrollDeltaY = consumed,
                        visibleItems = lazyListState.layoutInfo.visibleItemsInfo.toDragMetrics(),
                        onSwap = handleSwap,
                    )
                }
            }
        }
    }
    return dragState to handleSwap
}

internal fun LazyItemScope.taskReorderContainerModifier(
    isDragged: Boolean,
    reduceMotion: Boolean,
    dragOffsetY: () -> Float,
    dragElevationPx: Float,
    shape: Shape,
): Modifier = Modifier
    .zIndex(if (isDragged) 1f else 0f)
    .then(
        if (isDragged || reduceMotion) Modifier
        else Modifier.animateItem(placementSpec = MotionScheme.standardSpring(reduceMotion = false)),
    )
    .graphicsLayer {
        translationY = if (isDragged) dragOffsetY() else 0f
        shadowElevation = if (isDragged) dragElevationPx else 0f
        this.shape = shape
    }

/** Pointer input keyed strictly on stable [taskId] + [dragEnabled], never on list index. */
internal fun Modifier.taskDragHandleGesture(
    taskId: String,
    dragEnabled: Boolean,
    dragState: TaskDragReorderState,
    lazyListState: LazyListState,
    onSwap: (Int, Int) -> Unit,
    isVibrationEnabled: () -> Boolean,
    haptic: HapticFeedback,
    onCommitOrder: (List<String>) -> Unit,
): Modifier = pointerInput(taskId, dragEnabled) {
    if (!dragEnabled) return@pointerInput
    detectDragGesturesAfterLongPress(
        onDragStart = {
            if (dragState.startDrag(taskId) && isVibrationEnabled()) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
        },
        onDrag = { change, dragAmount ->
            change.consume()
            dragState.dragBy(dragAmount.y, lazyListState.layoutInfo.visibleItemsInfo.toDragMetrics(), onSwap)
        },
        onDragEnd = {
            val reorderedIds = dragState.endDrag()
            if (reorderedIds != null) {
                if (isVibrationEnabled()) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                onCommitOrder(reorderedIds)
            }
        },
        onDragCancel = { dragState.cancelDrag() },
    )
}
