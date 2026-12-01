package dev.creapolis.pepinillo.feature.tasks

import dev.creapolis.pepinillo.feature.tasks.model.Task
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
            DragItemMetrics(id = "a", offset = 0, size = 120),
            DragItemMetrics(id = "b", offset = 150, size = 60),
            DragItemMetrics(id = "done", offset = 240, size = 80),
        )
        assertTrue(state.dragBy(65f, metricsBefore))
        assertEquals(listOf("b", "a", "done"), state.displayTasks.map { it.id })
        // Layout delta = 150 + 60 - (0 + 120) = 90 → offset absorbs -90 so visual top stays 65.
        assertEquals(-25f, state.draggedOffsetY, 0.01f)

        // Completed row must never be swapped across even with large downward drag.
        val metricsAfter = listOf(
            DragItemMetrics(id = "b", offset = 0, size = 60),
            DragItemMetrics(id = "a", offset = 90, size = 120),
            DragItemMetrics(id = "done", offset = 240, size = 80),
        )
        assertFalse(state.dragBy(200f, metricsAfter))
        assertEquals(listOf("b", "a", "done"), state.displayTasks.map { it.id })

        val committed = state.endDrag()
        assertEquals(listOf("b", "a"), committed)
        assertFalse(state.isDragging)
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
