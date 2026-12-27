using System;
using System.Collections.Generic;
using System.Linq;
using System.Threading.Tasks;
using Microsoft.EntityFrameworkCore;
using Pepinillo.Core.Data;
using Pepinillo.Core.Models;
using Pepinillo.Core.Utilities;

namespace Pepinillo.Core.Services;

public class TaskService : ITaskService
{
    private readonly PepinilloDbContext _dbContext;
    private readonly IEntitlementService _entitlements;

    public TaskService(PepinilloDbContext dbContext, IEntitlementService entitlements)
    {
        _dbContext = dbContext;
        _entitlements = entitlements;
    }

    public async Task<List<TaskItem>> GetAllTasksAsync()
    {
        return await _dbContext.TaskItems
            .Include(t => t.SubTasks)
            .Where(t => t.ParentTaskId == null)
            .OrderBy(t => t.SortOrder)
            .ThenByDescending(t => t.Priority)
            .ThenByDescending(t => t.CreatedAt)
            .ToListAsync();
    }

    public async Task<List<TaskItem>> GetTodayTasksAsync()
    {
        var today = LocalDay.Today;
        return await _dbContext.TaskItems
            .Include(t => t.SubTasks)
            .Where(t => t.ParentTaskId == null
                        && t.DueDate.HasValue
                        && t.DueDate.Value.Date <= today
                        && !t.IsCompleted)
            .OrderBy(t => t.SortOrder)
            .ThenByDescending(t => t.Priority)
            .ThenBy(t => t.DueDate)
            .ToListAsync();
    }

    public async Task<List<TaskItem>> GetUpcomingTasksAsync()
    {
        var tomorrow = LocalDay.Today.AddDays(1);
        return await _dbContext.TaskItems
            .Include(t => t.SubTasks)
            .Where(t => t.ParentTaskId == null
                        && t.DueDate.HasValue
                        && t.DueDate.Value.Date >= tomorrow
                        && !t.IsCompleted)
            .OrderBy(t => t.SortOrder)
            .ThenByDescending(t => t.Priority)
            .ThenBy(t => t.DueDate)
            .ToListAsync();
    }

    public async Task<List<TaskItem>> GetInboxTasksAsync()
    {
        return await _dbContext.TaskItems
            .Include(t => t.SubTasks)
            .Where(t => !t.DueDate.HasValue && !t.IsCompleted && !t.ParentTaskId.HasValue)
            .OrderBy(t => t.SortOrder)
            .ThenByDescending(t => t.Priority)
            .ThenByDescending(t => t.CreatedAt)
            .ToListAsync();
    }

    public async Task<TaskItem> CreateTaskAsync(
        string title,
        string? description = null,
        int estimatedMinutes = 25,
        DateTime? dueDate = null,
        Guid? parentTaskId = null,
        int priority = 0,
        string energyLevel = "",
        string? recurrenceRule = null,
        int estimatedPomodoros = 0)
    {
        if (string.IsNullOrWhiteSpace(title))
            throw new ArgumentException("Title cannot be empty", nameof(title));

        var normalizedEnergy = NormalizeEnergy(energyLevel);
        var normalizedRecurrence = NormalizeRecurrence(recurrenceRule);
        var clampedPriority = Math.Clamp(priority, 0, 3);

        EnforceCreateEntitlements(parentTaskId, normalizedRecurrence);

        var pomodoros = estimatedPomodoros > 0
            ? estimatedPomodoros
            : Math.Max(1, (int)Math.Ceiling(estimatedMinutes / 25.0));

        var task = new TaskItem
        {
            Id = Guid.NewGuid(),
            Title = title.Trim(),
            Description = description,
            EstimatedMinutes = estimatedMinutes,
            EstimatedPomodoros = pomodoros,
            Priority = clampedPriority,
            EnergyLevel = normalizedEnergy,
            RecurrenceRule = normalizedRecurrence,
            DueDate = dueDate,
            ParentTaskId = parentTaskId,
            CreatedAt = DateTime.UtcNow,
            IsCompleted = false
        };

        _dbContext.TaskItems.Add(task);
        await _dbContext.SaveChangesAsync();
        return task;
    }

    private void EnforceCreateEntitlements(Guid? parentTaskId, string? normalizedRecurrence)
    {
        if (parentTaskId.HasValue && !_entitlements.CanCreateSubtask)
            throw new InvalidOperationException("Subtasks require Pepinillo+ or Everywhere.");

        if (!string.IsNullOrEmpty(normalizedRecurrence) && !_entitlements.CanUseRecurrence)
            throw new InvalidOperationException("Recurring tasks require Pepinillo+ or Everywhere.");

        if (parentTaskId.HasValue)
            return; // subtask quota is independent of root limit

        if (_entitlements.IsPremium)
            return;

        var incompleteRoots = _dbContext.TaskItems.Count(t =>
            t.ParentTaskId == null && !t.IsCompleted);

        if (!_entitlements.CanCreateIncompleteRootTask(incompleteRoots))
            throw new InvalidOperationException(
                $"Free plan allows at most {EntitlementService.FreeMaxIncompleteRootTasks} incomplete tasks. Upgrade to Pepinillo+ for unlimited tasks.");
    }

    public async Task<TaskItem?> UpdateTaskAsync(TaskItem task)
    {
        var existing = await _dbContext.TaskItems.FindAsync(task.Id);
        if (existing == null) return null;

        existing.Title = task.Title;
        existing.Description = task.Description;
        existing.EstimatedMinutes = task.EstimatedMinutes;
        existing.EstimatedPomodoros = task.EstimatedPomodoros;
        existing.CompletedPomodoros = task.CompletedPomodoros;
        existing.Priority = Math.Clamp(task.Priority, 0, 3);
        existing.EnergyLevel = NormalizeEnergy(task.EnergyLevel);
        var recurrence = NormalizeRecurrence(task.RecurrenceRule);
        // The caller may edit this same tracked object, so the stored rule is the original value.
        var stored = _dbContext.Entry(existing).Property(t => t.RecurrenceRule).OriginalValue;
        if (recurrence != null && recurrence != stored && !_entitlements.CanUseRecurrence)
            recurrence = stored; // A plan that ended keeps the rules it had; only new ones need a plan.
        existing.RecurrenceRule = recurrence;
        existing.DueDate = task.DueDate;
        existing.CompletedMinutes = task.CompletedMinutes;
        existing.SortOrder = task.SortOrder;
        if (!task.IsCompleted)
            existing.CompletedAt = null;
        else if (!existing.IsCompleted || existing.CompletedAt == null)
            existing.CompletedAt = task.CompletedAt ?? DateTime.UtcNow;
        existing.IsCompleted = task.IsCompleted;

        await _dbContext.SaveChangesAsync();
        return existing;
    }

    public async Task ToggleTaskCompletionAsync(Guid taskId)
    {
        var task = await _dbContext.TaskItems.FindAsync(taskId);
        if (task != null)
            await SetCompletedAsync(taskId, !task.IsCompleted);
    }

    public async Task SetCompletedAsync(Guid taskId, bool completed)
    {
        var task = await _dbContext.TaskItems.FindAsync(taskId);
        if (task == null || task.IsCompleted == completed)
            return;

        if (completed)
        {
            task.IsCompleted = true;
            task.CompletedAt = DateTime.UtcNow;
            if (NextDueDate(task, LocalDay.Today) is { } next)
                _dbContext.TaskItems.Add(NextOccurrence(task, next));
        }
        else
        {
            if (!string.IsNullOrEmpty(task.RecurrenceRule) && task.CompletedAt is { } completedAt)
            {
                var spawned = await _dbContext.TaskItems.FirstOrDefaultAsync(t =>
                    t.CreatedAt == completedAt
                    && t.Title == task.Title
                    && !t.IsCompleted
                    && t.CompletedMinutes == 0);
                if (spawned != null)
                    _dbContext.TaskItems.Remove(spawned);
            }

            task.IsCompleted = false;
            task.CompletedAt = null;
        }

        await _dbContext.SaveChangesAsync();
    }

    public async Task CreditFocusAsync(Guid taskId, int minutes, bool finishedPomodoro)
    {
        var task = await _dbContext.TaskItems.FindAsync(taskId);
        if (task == null)
            return;

        task.CompletedMinutes += Math.Max(0, minutes);
        if (finishedPomodoro)
            task.CompletedPomodoros++;
        await _dbContext.SaveChangesAsync();
    }

    public async Task ReorderAsync(IReadOnlyList<Guid> orderedIds)
    {
        var tasks = await _dbContext.TaskItems.Where(t => orderedIds.Contains(t.Id)).ToListAsync();
        var byId = tasks.ToDictionary(t => t.Id);
        for (var i = 0; i < orderedIds.Count; i++)
        {
            if (byId.TryGetValue(orderedIds[i], out var task))
                task.SortOrder = i + 1;
        }

        await _dbContext.SaveChangesAsync();
    }

    public async Task RestoreTaskAsync(TaskItem task)
    {
        if (await _dbContext.TaskItems.AnyAsync(t => t.Id == task.Id))
            return;

        _dbContext.TaskItems.Add(task);
        await _dbContext.SaveChangesAsync();
    }

    /// <summary>Next date of a daily or weekly rule, never in the past. Null when the task does not repeat.</summary>
    internal static DateTime? NextDueDate(TaskItem task, DateTime today)
    {
        var step = task.RecurrenceRule switch
        {
            "FREQ=DAILY" => 1,
            "FREQ=WEEKLY" => 7,
            _ => 0
        };
        if (step == 0)
            return null;

        var next = (task.DueDate ?? today).Date.AddDays(step);
        while (next <= today)
            next = next.AddDays(step);
        return next;
    }

    // Shares CreatedAt with the completion instant so a reopen can find it.
    private static TaskItem NextOccurrence(TaskItem task, DateTime due) => new()
    {
        Title = task.Title,
        Description = task.Description,
        EstimatedMinutes = task.EstimatedMinutes,
        EstimatedPomodoros = task.EstimatedPomodoros,
        Priority = task.Priority,
        EnergyLevel = task.EnergyLevel,
        RecurrenceRule = task.RecurrenceRule,
        DueDate = due,
        ParentTaskId = task.ParentTaskId,
        CreatedAt = task.CompletedAt!.Value
    };

    public async Task DeleteTaskAsync(Guid taskId)
    {
        var task = await _dbContext.TaskItems
            .Include(t => t.SubTasks)
            .FirstOrDefaultAsync(t => t.Id == taskId);
        if (task != null)
        {
            _dbContext.TaskItems.Remove(task);
            await _dbContext.SaveChangesAsync();
        }
    }

    private static string NormalizeEnergy(string? energy)
    {
        if (string.IsNullOrWhiteSpace(energy))
            return string.Empty;

        var e = energy.Trim().ToLowerInvariant();
        return e is "deep" or "shallow" or "admin" ? e : string.Empty;
    }

    private static string? NormalizeRecurrence(string? rule)
    {
        if (string.IsNullOrWhiteSpace(rule) || rule.Equals("None", StringComparison.OrdinalIgnoreCase))
            return null;

        var r = rule.Trim().ToUpperInvariant();
        return r switch
        {
            "DAILY" or "FREQ=DAILY" => "FREQ=DAILY",
            "WEEKLY" or "FREQ=WEEKLY" => "FREQ=WEEKLY",
            _ => rule.Trim()
        };
    }
}
