using System;
using System.Collections.Generic;
using System.Threading.Tasks;
using Pepinillo.Core.Models;

namespace Pepinillo.Core.Services;

public interface ITaskService
{
    Task<List<TaskItem>> GetAllTasksAsync();
    Task<List<TaskItem>> GetTodayTasksAsync();
    Task<List<TaskItem>> GetUpcomingTasksAsync();
    Task<List<TaskItem>> GetInboxTasksAsync();
    Task<TaskItem> CreateTaskAsync(
        string title,
        string? description = null,
        int estimatedMinutes = 25,
        DateTime? dueDate = null,
        Guid? parentTaskId = null,
        int priority = 0,
        string energyLevel = "",
        string? recurrenceRule = null,
        int estimatedPomodoros = 0);
    Task<TaskItem?> UpdateTaskAsync(TaskItem task);
    Task ToggleTaskCompletionAsync(Guid taskId);
    Task DeleteTaskAsync(Guid taskId);

    /// <summary>
    /// Completes or reopens a task. Completing a recurring task schedules its next
    /// occurrence; reopening it removes that occurrence if nobody worked on it.
    /// </summary>
    Task SetCompletedAsync(Guid taskId, bool completed);

    /// <summary>Adds focused time to a task, and one pomodoro when a full one was finished.</summary>
    Task CreditFocusAsync(Guid taskId, int minutes, bool finishedPomodoro);

    /// <summary>Stores a manual order for the given tasks.</summary>
    Task ReorderAsync(IReadOnlyList<Guid> orderedIds);

    /// <summary>Puts back a task (with its subtasks) that was just deleted. Skips the free-plan limit.</summary>
    Task RestoreTaskAsync(TaskItem task);
}
