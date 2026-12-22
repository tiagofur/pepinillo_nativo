package dev.creapolis.pepinillo.feature.tasks

import dev.creapolis.pepinillo.feature.tasks.model.Task
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class TaskPlanFilterTest {

    @Test
    fun isUpcomingMs_includesDueBeyondSevenDays() {
        val todayNorm = normalizedToday()
        val dueInTenDays = (todayNorm.clone() as Calendar).apply {
            add(Calendar.DAY_OF_YEAR, 10)
        }.timeInMillis

        assertTrue(isUpcomingMs(dueInTenDays, todayNorm))
    }

    @Test
    fun isUpcomingMs_includesDueWithinSevenDays() {
        val todayNorm = normalizedToday()
        val dueInThreeDays = (todayNorm.clone() as Calendar).apply {
            add(Calendar.DAY_OF_YEAR, 3)
        }.timeInMillis

        assertTrue(isUpcomingMs(dueInThreeDays, todayNorm))
    }

    @Test
    fun isUpcomingMs_excludesDueTodayAndOverdue() {
        val todayNorm = normalizedToday()
        val yesterday = (todayNorm.clone() as Calendar).apply {
            add(Calendar.DAY_OF_YEAR, -1)
        }.timeInMillis

        assertFalse(isUpcomingMs(todayNorm.timeInMillis, todayNorm))
        assertFalse(isUpcomingMs(yesterday, todayNorm))
    }

    @Test
    fun upcomingFilter_includesTaskDueBeyondSevenDays() {
        val todayNorm = normalizedToday()
        val dueInTenDays = (todayNorm.clone() as Calendar).apply {
            add(Calendar.DAY_OF_YEAR, 10)
        }.timeInMillis
        val task = Task(title = "Far future", dueDate = dueInTenDays)

        val filtered = TasksUiState(
            tasks = listOf(task),
            selectedFilter = TaskFilter.Upcoming,
        ).computeFilteredTasks()

        assertEquals(listOf(task.id), filtered.map { it.id })
    }

    @Test
    fun upcomingFilter_includesTaskDue365DaysAhead() {
        val todayNorm = normalizedToday()
        val dueIn365Days = (todayNorm.clone() as Calendar).apply {
            add(Calendar.DAY_OF_YEAR, 365)
        }.timeInMillis
        val task = Task(title = "Year ahead", dueDate = dueIn365Days)

        val filtered = TasksUiState(
            tasks = listOf(task),
            selectedFilter = TaskFilter.Upcoming,
        ).computeFilteredTasks()

        assertEquals(
            "Task due 365 days ahead must appear in Upcoming",
            listOf(task.id),
            filtered.map { it.id },
        )
    }

    @Test
    fun upcomingFilter_goesByDateWhateverTheSort() {
        fun day(offset: Int) = (normalizedToday().clone() as Calendar)
            .apply { add(Calendar.DAY_OF_YEAR, offset) }.timeInMillis
        val tasks = listOf(
            Task(title = "due in 5", dueDate = day(5), sortOrder = 0),
            Task(title = "planned in 14", plannedDate = day(14), sortOrder = 1),
            Task(title = "planned in 2, due in 20", plannedDate = day(2), dueDate = day(20), sortOrder = 2),
            Task(title = "planned in 5, first by hand", plannedDate = day(5), sortOrder = -1),
        )

        for (sort in TaskSortOption.entries) {
            val titles = TasksUiState(tasks = tasks, selectedFilter = TaskFilter.Upcoming, selectedSort = sort)
                .computeFilteredTasks().map { it.title }
            assertEquals(
                "$sort",
                listOf("planned in 2, due in 20", "planned in 5, first by hand", "due in 5", "planned in 14"),
                titles,
            )
        }
    }

    @Test
    fun todayFilter_includesOverdueTaskDue30DaysAgo() {
        val todayNorm = normalizedToday()
        val overdue30Days = (todayNorm.clone() as Calendar).apply {
            add(Calendar.DAY_OF_YEAR, -30)
        }.timeInMillis
        val task = Task(title = "Very overdue", dueDate = overdue30Days)

        val filtered = TasksUiState(
            tasks = listOf(task),
            selectedFilter = TaskFilter.Today,
        ).computeFilteredTasks()

        assertEquals(
            "Task overdue 30 days must appear in Today (overdue)",
            listOf(task.id),
            filtered.map { it.id },
        )
    }

    @Test
    fun everyIncompleteTaskAppearsInExactlyOneActivePlanList() {
        val todayNorm = normalizedToday()
        val tomorrow = (todayNorm.clone() as Calendar).apply {
            add(Calendar.DAY_OF_YEAR, 1)
        }.timeInMillis
        val dueInTenDays = (todayNorm.clone() as Calendar).apply {
            add(Calendar.DAY_OF_YEAR, 10)
        }.timeInMillis
        val yesterday = (todayNorm.clone() as Calendar).apply {
            add(Calendar.DAY_OF_YEAR, -1)
        }.timeInMillis

        val scenarios = listOf(
            Task(id = "inbox", title = "Inbox"),
            Task(id = "scheduled", title = "Scheduled today", scheduledForToday = true),
            Task(id = "due-today", title = "Due today", dueDate = todayNorm.timeInMillis),
            Task(id = "overdue", title = "Overdue", dueDate = yesterday),
            Task(id = "tomorrow", title = "Due tomorrow", dueDate = tomorrow),
            Task(id = "far", title = "Due in 10 days", dueDate = dueInTenDays),
            Task(
                id = "scheduled-far",
                title = "Scheduled today with far due",
                scheduledForToday = true,
                dueDate = dueInTenDays,
            ),
        )

        for (task in scenarios) {
            val activeFilters = TaskFilter.entries.filter { filter ->
                filter != TaskFilter.Completed &&
                    TasksUiState(tasks = listOf(task), selectedFilter = filter).computeFilteredTasks().isNotEmpty()
            }
            assertEquals(
                "Task '${task.title}' should appear in exactly one active list",
                1,
                activeFilters.size,
            )
        }
    }

    private fun normalizedToday(): Calendar {
        // Must match the production getNormalizedLocalDate(): local timezone, not UTC.
        // The old UTC-mix caused tasks to vanish from Plan filters behind-UTC timezones.
        val local = Calendar.getInstance()
        return Calendar.getInstance().apply {
            clear()
            set(Calendar.YEAR, local.get(Calendar.YEAR))
            set(Calendar.MONTH, local.get(Calendar.MONTH))
            set(Calendar.DAY_OF_MONTH, local.get(Calendar.DAY_OF_MONTH))
        }
    }
}