package dev.creapolis.pepinillo.feature.tasks

import dev.creapolis.pepinillo.feature.tasks.model.Task
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskDragReorderStateTest {

    private fun task(id: String, order: Int, completed: Boolean = false) =
        Task(id = id, title = id, scheduledForToday = true, sortOrder = order, isCompleted = completed)

    @Test
    fun `drag down swaps unequal-height items without oscillation and excludes completed rows`() {
        val a = task("a", 0)
        val b = task("b", 1)
        val done = task("done", 2, completed = true)
        val state = TaskDragReorderState(listOf(a, b, done))

        assertTrue(state.startDrag("a"))
        val metricsBefore = listOf(
            DragItemMetrics(id = "a", index = 0, offset = 0, size = 120),
            DragItemMetrics(id = "b", index = 1, offset = 150, size = 60),
            DragItemMetrics(id = "done", index = 2, offset = 240, size = 80),
        )
        assertTrue(state.dragBy(65f, metricsBefore))
        assertEquals(listOf("b", "a", "done"), state.displayTasks.map { it.id })
        // Layout delta = 150 + 60 - (0 + 120) = 90 → offset absorbs -90 so visual top stays 65.
        assertEquals(-25f, state.draggedOffsetY, 0.01f)

        // Completed row must never be swapped across even with large downward drag.
        val metricsAfter = listOf(
            DragItemMetrics(id = "b", index = 0, offset = 0, size = 60),
            DragItemMetrics(id = "a", index = 1, offset = 90, size = 120),
            DragItemMetrics(id = "done", index = 2, offset = 240, size = 80),
        )
        assertFalse(state.dragBy(200f, metricsAfter))
        assertEquals(listOf("b", "a", "done"), state.displayTasks.map { it.id })

        val committed = state.endDrag()
        assertEquals(listOf("b", "a"), committed)
        assertFalse(state.isDragging)
    }

    @Test
    fun `drag up swaps unequal-height items symmetrically without oscillation`() {
        val shortTop = task("short", 0)
        val tallBottom = task("tall", 1)
        val state = TaskDragReorderState(listOf(shortTop, tallBottom))

        assertTrue(state.startDrag("tall"))
        val metricsBefore = listOf(
            DragItemMetrics(id = "short", index = 0, offset = 0, size = 60),
            DragItemMetrics(id = "tall", index = 1, offset = 90, size = 120),
        )
        assertTrue(state.dragBy(-65f, metricsBefore))
        assertEquals(listOf("tall", "short"), state.displayTasks.map { it.id })
        // Layout delta = 0 - 90 = -90 → offset absorbs +90 so visual top stays 25.
        assertEquals(25f, state.draggedOffsetY, 0.01f)

        // Post-layout frame must not immediately oscillate back down.
        val metricsAfter = listOf(
            DragItemMetrics(id = "tall", index = 0, offset = 0, size = 120),
            DragItemMetrics(id = "short", index = 1, offset = 150, size = 60),
        )
        assertFalse(state.dragBy(0f, metricsAfter))
        assertEquals(listOf("tall", "short"), state.displayTasks.map { it.id })
    }

    @Test
    fun `stale pre-layout metrics after swap never trigger reverse-swap or corrupt offset`() {
        val state = TaskDragReorderState(listOf(task("a", 0), task("b", 1)))
        val metricsDownBefore = listOf(
            DragItemMetrics(id = "a", index = 0, offset = 0, size = 120),
            DragItemMetrics(id = "b", index = 1, offset = 150, size = 60),
        )
        var swaps = 0
        assertTrue(state.startDrag("a"))
        assertTrue(state.dragBy(65f, metricsDownBefore) { _, _ -> swaps++ })
        assertEquals(-25f, state.draggedOffsetY, 0.01f)

        // Second drag event arrives before LazyColumn re-layouts: index is stale (0 != 1).
        assertFalse(state.dragBy(5f, metricsDownBefore) { _, _ -> swaps++ })
        assertEquals(listOf("b", "a"), state.displayTasks.map { it.id })
        assertEquals(-20f, state.draggedOffsetY, 0.01f)
        assertEquals(1, swaps)

        // Edge scroll must also bail out while layout index is stale.
        assertEquals(0f, state.computeEdgeScrollDelta(0, 300, metricsDownBefore, 56f, 12f), 0.001f)

        // Symmetric check for upward swap with stale pre-layout metrics.
        val metricsUpBefore = listOf(
            DragItemMetrics(id = "b", index = 0, offset = 0, size = 60),
            DragItemMetrics(id = "a", index = 1, offset = 90, size = 120),
        )
        assertTrue(state.dragBy(-45f, metricsUpBefore) { _, _ -> swaps++ })
        assertEquals(listOf("a", "b"), state.displayTasks.map { it.id })
        val offsetAfterUpSwap = state.draggedOffsetY
        assertFalse(state.dragBy(-5f, metricsUpBefore) { _, _ -> swaps++ })
        assertEquals(listOf("a", "b"), state.displayTasks.map { it.id })
        assertEquals(offsetAfterUpSwap - 5f, state.draggedOffsetY, 0.01f)
        assertEquals(2, swaps)
    }

    @Test
    fun `edge auto-scroll requires user drag intent into the edge and ignores stationary long-press`() {
        val state = TaskDragReorderState(listOf(task("top", 0), task("bottom", 1)))
        val metrics = listOf(
            DragItemMetrics(id = "top", index = 0, offset = 0, size = 80),
            DragItemMetrics(id = "bottom", index = 1, offset = 430, size = 80),
        )

        // Stationary long-press on bottom row inside the 56px bottom edge zone must NOT scroll.
        assertTrue(state.startDrag("bottom"))
        assertEquals(0f, state.computeEdgeScrollDelta(0, 500, metrics, 56f, 12f), 0.001f)

        // Dragging UP away from the bottom edge must NOT trigger downward scroll.
        state.dragBy(-4f, metrics)
        assertEquals(0f, state.computeEdgeScrollDelta(0, 500, metrics, 56f, 12f), 0.001f)

        // Dragging DOWN into the bottom edge triggers positive clamped scroll.
        state.dragBy(10f, metrics)
        assertEquals(12f, state.computeEdgeScrollDelta(0, 500, metrics, 56f, 12f), 0.001f)

        // Synthetic scroll compensation must not flip user direction when user is dragging up.
        state.dragBy(-2f, metrics)
        state.applyScrollCompensation(8f, metrics)
        assertEquals(0f, state.computeEdgeScrollDelta(0, 500, metrics, 56f, 12f), 0.001f)

        // Top edge: stationary long-press does not scroll; upward drag scrolls negatively.
        state.cancelDrag()
        assertTrue(state.startDrag("top"))
        assertEquals(0f, state.computeEdgeScrollDelta(0, 500, metrics, 56f, 12f), 0.001f)
        state.dragBy(-5f, metrics)
        assertEquals(-12f, state.computeEdgeScrollDelta(0, 500, metrics, 56f, 12f), 0.001f)
    }

    @Test
    fun `pendingOrderIds holds dropped order until Room catches up, changes membership, or rolls back`() {
        val a = task("a", 0)
        val b = task("b", 1)
        val state = TaskDragReorderState(listOf(a, b))
        val metrics = listOf(
            DragItemMetrics(id = "a", index = 0, offset = 0, size = 80),
            DragItemMetrics(id = "b", index = 1, offset = 90, size = 80),
        )

        // No-op drop returns null and does not arm pendingOrderIds.
        assertTrue(state.startDrag("a"))
        assertNull(state.endDrag())
        assertNull(state.pendingOrderIds)

        // Real reorder arms pendingOrderIds and ignores stale [a, b] emission until Room catches up.
        assertTrue(state.startDrag("a"))
        assertTrue(state.dragBy(60f, metrics))
        assertEquals(listOf("b", "a"), state.endDrag())
        state.syncFromSource(listOf(a, b))
        assertEquals(listOf("b", "a"), state.displayTasks.map { it.id })

        // Room emits updated order → catches up and clears pendingOrderIds.
        state.syncFromSource(listOf(b, a))
        assertNull(state.pendingOrderIds)
        assertEquals(listOf("b", "a"), state.displayTasks.map { it.id })

        // Rollback via clearPendingAndSync restores authoritative source if DB write fails.
        assertTrue(state.startDrag("b"))
        assertTrue(state.dragBy(60f, listOf(
            DragItemMetrics(id = "b", index = 0, offset = 0, size = 80),
            DragItemMetrics(id = "a", index = 1, offset = 90, size = 80),
        )))
        assertEquals(listOf("a", "b"), state.endDrag())
        state.clearPendingAndSync(listOf(b, a))
        assertNull(state.pendingOrderIds)
        assertEquals(listOf("b", "a"), state.displayTasks.map { it.id })
    }

    @Test
    fun `external list updates defer during drag and resync immediately on cancel`() {
        val initial = listOf(task("a", 0), task("b", 1))
        val updated = listOf(task("a", 0), task("b", 1), task("c", 2))
        val state = TaskDragReorderState(initial)

        assertTrue(state.startDrag("a"))
        state.syncFromSource(updated)
        assertEquals(listOf("a", "b"), state.displayTasks.map { it.id })

        state.cancelDrag()
        state.syncFromSource(updated)
        assertEquals(listOf("a", "b", "c"), state.displayTasks.map { it.id })
    }

    @Test
    fun `completed task cannot start drag`() {
        val state = TaskDragReorderState(listOf(task("a", 0), task("done", 1, completed = true)))
        assertFalse(state.startDrag("done"))
        assertFalse(state.isDragging)
    }
}
