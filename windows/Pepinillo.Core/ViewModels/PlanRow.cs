using System;
using System.Linq;
using Pepinillo.Core.Models;
using Pepinillo.Core.Services;
using Pepinillo.Core.Utilities;

namespace Pepinillo.Core.ViewModels;

/// <summary>One line of the Plan table. Rebuilt after every change, so it holds no state.</summary>
public sealed class PlanRow
{
    public PlanRow(TaskItem task, ILocalizationService? localizer, DateTime today)
    {
        Task = task;
        var due = task.DueDate?.Date;
        DueText = due is { } date ? RelativeDay.Label(date, localizer, today) : string.Empty;
        IsOverdue = due < today && !task.IsCompleted;
        IsDueToday = due == today;
        PriorityText = Text(localizer, task.Priority switch
        {
            3 => ("Plan.PriorityHigh", "High"),
            2 => ("Plan.PriorityMedium", "Medium"),
            1 => ("Plan.PriorityLow", "Low"),
            _ => (string.Empty, string.Empty)
        });
        EnergyText = Text(localizer, task.EnergyLevel switch
        {
            "deep" => ("Plan.EnergyDeep", "Deep"),
            "shallow" => ("Plan.EnergyShallow", "Light"),
            "admin" => ("Plan.EnergyAdmin", "Admin"),
            _ => (string.Empty, string.Empty)
        });
        EffortText = $"{task.CompletedPomodoros}/{Math.Max(1, task.EstimatedPomodoros)}";
        SubtaskText = task.SubTasks.Count == 0
            ? string.Empty
            : $"{task.SubTasks.Count(t => t.IsCompleted)}/{task.SubTasks.Count}";
        RecurrenceText = Text(localizer, task.RecurrenceRule switch
        {
            "FREQ=DAILY" => ("Plan.RepeatDaily", "Every day"),
            "FREQ=WEEKLY" => ("Plan.RepeatWeekly", "Every week"),
            _ => (string.Empty, string.Empty)
        });
    }

    public TaskItem Task { get; }
    public Guid Id => Task.Id;
    public string Title => Task.Title;
    public bool IsCompleted => Task.IsCompleted;
    public int Priority => Task.Priority;
    public string Energy => Task.EnergyLevel;
    public string DueText { get; }
    public bool IsOverdue { get; }
    public bool IsDueToday { get; }
    public string PriorityText { get; }
    public string EnergyText { get; }
    public string EffortText { get; }
    public string SubtaskText { get; }
    public string RecurrenceText { get; }
    public string NotePreview => (Task.Description ?? string.Empty).Trim().Split('\n')[0];
    public bool HasEnergy => EnergyText.Length > 0;
    public bool HasPriority => PriorityText.Length > 0;
    public bool HasSubtasks => SubtaskText.Length > 0;
    public bool Repeats => RecurrenceText.Length > 0;
    public bool HasNote => NotePreview.Length > 0;

    private static string Text(ILocalizationService? localizer, (string Key, string Fallback) entry) =>
        entry.Key.Length == 0 ? string.Empty : localizer?.GetString(entry.Key) ?? entry.Fallback;
}
