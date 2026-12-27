using System;
using System.Collections.Generic;
using System.Collections.ObjectModel;
using System.Linq;
using System.Threading.Tasks;
using CommunityToolkit.Mvvm.ComponentModel;
using CommunityToolkit.Mvvm.Input;
using Pepinillo.Core.Models;
using Pepinillo.Core.Services;
using Pepinillo.Core.Utilities;

namespace Pepinillo.Core.ViewModels;

public enum PlanSection
{
    All,
    Today,
    Upcoming,
    Completed
}

public enum PlanSort
{
    Manual,
    Priority,
    DueDate,
    Effort,
    Title
}

/// <summary>
/// The Plan table: four sections, search, energy filter, sorting, bulk actions
/// with undo, and the selected task that the inspector edits.
/// </summary>
public partial class PlanViewModel : ObservableObject
{
    private const int CompletedShown = 200;

    private readonly ITaskService _tasks;
    private readonly ILocalizationService? _localizer;
    private readonly IEntitlementService? _entitlements;
    private readonly Func<DateTime> _now;
    private List<TaskItem> _all = new();
    private Func<Task>? _undo;

    [ObservableProperty]
    private ObservableCollection<PlanRow> _rows = new();

    [ObservableProperty]
    private PlanSection _section = PlanSection.All;

    [ObservableProperty]
    private PlanSort _sort = PlanSort.Manual;

    [ObservableProperty]
    private string _searchText = string.Empty;

    /// <summary>deep, shallow, admin, or empty for no filter.</summary>
    [ObservableProperty]
    private string _energyFilter = string.Empty;

    [ObservableProperty]
    private string _composerText = string.Empty;

    /// <summary>Date read from the composer text, shown before adding: "Tomorrow".</summary>
    [ObservableProperty]
    private string _composerDateHint = string.Empty;

    [ObservableProperty]
    private string _title = string.Empty;

    [ObservableProperty]
    private string _subtitle = string.Empty;

    [ObservableProperty]
    private int _allCount;

    [ObservableProperty]
    private int _todayCount;

    [ObservableProperty]
    private int _upcomingCount;

    [ObservableProperty]
    private int _completedCount;

    [ObservableProperty]
    private bool _isEmpty;

    [ObservableProperty]
    private string _emptyTitle = string.Empty;

    [ObservableProperty]
    private string _emptyBody = string.Empty;

    /// <summary>"8 of 10 free tasks", close to the limit only.</summary>
    [ObservableProperty]
    private string _limitText = string.Empty;

    /// <summary>Energy that fits this hour (deep, shallow, admin), or empty when there is nothing to suggest.</summary>
    [ObservableProperty]
    private string _suggestedEnergy = string.Empty;

    [ObservableProperty]
    private string _undoText = string.Empty;

    [ObservableProperty]
    [NotifyPropertyChangedFor(nameof(HasSelection))]
    private PlanRow? _selected;

    public bool HasSelection => Selected != null;
    public bool CanUseSubtasks => _entitlements?.CanCreateSubtask != false;
    public bool CanUseRecurrence => _entitlements?.CanUseRecurrence != false;

    public event EventHandler<string>? PremiumFeatureRequested;

    /// <summary>Counts changed: the sidebar badges need a refresh.</summary>
    public event EventHandler? TasksChanged;

    public PlanViewModel(
        ITaskService tasks,
        ILocalizationService? localizer = null,
        IEntitlementService? entitlements = null,
        Func<DateTime>? now = null)
    {
        _tasks = tasks;
        _localizer = localizer;
        _entitlements = entitlements;
        _now = now ?? (() => DateTime.Now);
    }

    [RelayCommand]
    public async Task LoadAsync()
    {
        _all = await _tasks.GetAllTasksAsync();
        Refresh();
    }

    [RelayCommand]
    private async Task AddAsync()
    {
        var parsed = NaturalDateParser.Parse(ComposerText, _now());
        if (parsed.Title.Length == 0)
            return;

        var today = _now().Date;
        var due = parsed.Date ?? Section switch
        {
            PlanSection.Today => today,
            PlanSection.Upcoming => today.AddDays(1),
            _ => null
        };

        var created = await CreateAsync(parsed.Title, due, EnergyFilter);
        if (created == null)
        {
            PremiumFeatureRequested?.Invoke(this, "unlimited_tasks");
            return;
        }

        ComposerText = string.Empty;
        await ReloadAsync(created.Id);
    }

    /// <summary>Quick capture: same parsing as the composer, without the section or the filters of a page the user may not be looking at. False when the free limit blocks it.</summary>
    public async Task<bool> CaptureAsync(string text)
    {
        var parsed = NaturalDateParser.Parse(text, _now());
        if (parsed.Title.Length == 0 || await CreateAsync(parsed.Title, parsed.Date, energy: string.Empty) == null)
            return false;

        await ReloadAsync(Selected?.Id);
        return true;
    }

    [RelayCommand]
    private async Task ToggleCompletedAsync(PlanRow? row)
    {
        if (row != null)
            await SetCompletedAsync(new[] { row }, !row.IsCompleted);
    }

    public async Task SetCompletedAsync(IReadOnlyList<PlanRow> rows, bool completed)
    {
        var ids = rows.Where(r => r.IsCompleted != completed).Select(r => r.Id).ToList();
        if (ids.Count == 0)
            return;

        foreach (var id in ids)
            await _tasks.SetCompletedAsync(id, completed);

        OfferUndo(
            completed ? "Plan.UndoCompleted" : "Plan.UndoReopened",
            completed ? "{0} completed" : "{0} reopened",
            rows,
            async () =>
            {
                foreach (var id in ids)
                    await _tasks.SetCompletedAsync(id, !completed);
            });
        await ReloadAsync(Selected?.Id);
    }

    public async Task DeleteAsync(IReadOnlyList<PlanRow> rows)
    {
        if (rows.Count == 0)
            return;

        var removed = rows.Select(r => Copy(r.Task)).ToList();
        foreach (var row in rows)
            await _tasks.DeleteTaskAsync(row.Id);

        OfferUndo("Plan.UndoDeleted", "{0} deleted", rows, async () =>
        {
            foreach (var task in removed)
                await _tasks.RestoreTaskAsync(task);
        });
        await ReloadAsync(rows.Any(r => r.Id == Selected?.Id) ? null : Selected?.Id);
    }

    public Task SetPriorityAsync(IReadOnlyList<PlanRow> rows, int priority) =>
        EditAsync(rows, t => t.Priority = priority);

    public Task SetDueDateAsync(IReadOnlyList<PlanRow> rows, DateTime? due) =>
        EditAsync(rows, t => t.DueDate = due?.Date);

    public Task SetEnergyAsync(IReadOnlyList<PlanRow> rows, string energy) =>
        EditAsync(rows, t => t.EnergyLevel = energy);

    /// <summary>Applies a change to the given rows and saves it.</summary>
    public async Task EditAsync(IReadOnlyList<PlanRow> rows, Action<TaskItem> change)
    {
        foreach (var row in rows)
        {
            change(row.Task);
            await _tasks.UpdateTaskAsync(row.Task);
        }

        await ReloadAsync(Selected?.Id);
    }

    public async Task SetRecurrenceAsync(PlanRow row, string? rule)
    {
        if (!string.IsNullOrEmpty(rule) && !CanUseRecurrence)
        {
            PremiumFeatureRequested?.Invoke(this, "recurrence");
            return;
        }

        await EditAsync(new[] { row }, t => t.RecurrenceRule = rule);
    }

    public async Task AddSubtaskAsync(PlanRow parent, string title)
    {
        if (string.IsNullOrWhiteSpace(title))
            return;

        if (!CanUseSubtasks)
        {
            PremiumFeatureRequested?.Invoke(this, "subtasks");
            return;
        }

        await _tasks.CreateTaskAsync(title.Trim(), parentTaskId: parent.Id);
        await ReloadAsync(parent.Id);
    }

    public async Task ToggleSubtaskAsync(TaskItem subtask)
    {
        await _tasks.SetCompletedAsync(subtask.Id, !subtask.IsCompleted);
        await ReloadAsync(Selected?.Id);
    }

    public async Task DeleteSubtaskAsync(TaskItem subtask)
    {
        await _tasks.DeleteTaskAsync(subtask.Id);
        await ReloadAsync(Selected?.Id);
    }

    /// <summary>Keeps the order the user dragged. Rows hidden by a filter stay behind the visible ones.</summary>
    public async Task SaveOrderAsync(IReadOnlyList<PlanRow> visible)
    {
        var ids = visible.Select(r => r.Id).ToList();
        var shown = ids.ToHashSet();
        ids.AddRange(_all.Where(t => !t.IsCompleted && !shown.Contains(t.Id)).Select(t => t.Id));
        await _tasks.ReorderAsync(ids);
        await ReloadAsync(Selected?.Id);
    }

    [RelayCommand]
    private async Task UndoAsync()
    {
        if (_undo is not { } undo)
            return;

        DismissUndo();
        await undo();
        await ReloadAsync(Selected?.Id);
    }

    [RelayCommand]
    private void DismissUndo()
    {
        _undo = null;
        UndoText = string.Empty;
    }

    /// <summary>Applies the suggested energy as a filter, or clears it when it is already applied.</summary>
    [RelayCommand]
    private void ToggleSuggestedEnergy() =>
        EnergyFilter = EnergyFilter == SuggestedEnergy ? string.Empty : SuggestedEnergy;

    partial void OnSectionChanged(PlanSection value)
    {
        Selected = null;
        Refresh();
    }

    partial void OnSortChanged(PlanSort value) => Refresh();
    partial void OnSearchTextChanged(string value) => Refresh();
    partial void OnEnergyFilterChanged(string value) => Refresh();

    partial void OnComposerTextChanged(string value) =>
        ComposerDateHint = NaturalDateParser.Parse(value, _now()).Date is { } date
            ? RelativeDay.Label(date, _localizer, _now().Date)
            : string.Empty;

    private async Task<TaskItem?> CreateAsync(string title, DateTime? due, string energy)
    {
        try
        {
            return await _tasks.CreateTaskAsync(title, dueDate: due, energyLevel: energy);
        }
        catch (InvalidOperationException)
        {
            // The service refuses only for plan limits here.
            return null;
        }
    }

    private async Task ReloadAsync(Guid? select)
    {
        await LoadAsync();
        Selected = select is { } id ? Rows.FirstOrDefault(r => r.Id == id) : null;
        TasksChanged?.Invoke(this, EventArgs.Empty);
    }

    private void Refresh()
    {
        var today = _now().Date;
        var open = _all.Where(t => !t.IsCompleted).ToList();
        var dueToday = open.Where(t => t.DueDate?.Date <= today).ToList();
        AllCount = open.Count;
        TodayCount = dueToday.Count;
        UpcomingCount = open.Count(t => t.DueDate?.Date > today);
        CompletedCount = _all.Count(t => t.IsCompleted);

        IEnumerable<TaskItem> items = Section switch
        {
            PlanSection.Today => dueToday,
            PlanSection.Upcoming => open.Where(t => t.DueDate?.Date > today).OrderBy(t => t.DueDate),
            PlanSection.Completed => _all.Where(t => t.IsCompleted)
                .OrderByDescending(t => t.CompletedAt ?? t.CreatedAt)
                .Take(CompletedShown),
            _ => open
        };

        if (EnergyFilter.Length > 0)
            items = items.Where(t => t.EnergyLevel == EnergyFilter);
        var query = SearchText.Trim();
        if (query.Length > 0)
            items = items.Where(t => Matches(t, query));

        items = Sort switch
        {
            PlanSort.Priority => items.OrderByDescending(t => t.Priority),
            PlanSort.DueDate => items.OrderBy(t => t.DueDate ?? DateTime.MaxValue),
            PlanSort.Effort => items.OrderByDescending(t => t.EstimatedPomodoros),
            PlanSort.Title => items.OrderBy(t => t.Title, StringComparer.CurrentCultureIgnoreCase),
            _ => items
        };

        Rows = new ObservableCollection<PlanRow>(items.Select(t => new PlanRow(t, _localizer, today)));

        var suggestion = EnergySuggestion.ForHour(_now().Hour);
        SuggestedEnergy = Section is PlanSection.All or PlanSection.Today
                          && EnergySuggestion.HasCandidates(suggestion, dueToday)
            ? suggestion
            : string.Empty;

        ApplyTexts(query.Length > 0 || EnergyFilter.Length > 0);
    }

    private void ApplyTexts(bool filtered)
    {
        Title = Section switch
        {
            PlanSection.Today => T("Nav.PlanToday", "Today"),
            PlanSection.Upcoming => T("Nav.PlanUpcoming", "Upcoming"),
            PlanSection.Completed => T("Nav.PlanCompleted", "Completed"),
            _ => T("Nav.PlanAll", "All tasks")
        };
        Subtitle = Rows.Count == 1
            ? T("Plan.CountOne", "1 task")
            : string.Format(T("Plan.CountMany", "{0} tasks"), Rows.Count);

        IsEmpty = Rows.Count == 0;
        (EmptyTitle, EmptyBody) = (filtered, Section) switch
        {
            (true, _) => (T("Plan.EmptySearchTitle", "Nothing matches"), T("Plan.EmptySearchBody", "Try another word or clear the filter.")),
            (_, PlanSection.Today) => (T("Plan.EmptyTodayTitle", "Your day is clear"), T("Plan.EmptyTodayBody", "Add what you want to finish today.")),
            (_, PlanSection.Upcoming) => (T("Plan.EmptyUpcomingTitle", "Nothing on the horizon"), T("Plan.EmptyUpcomingBody", "Tasks with a later date show up here.")),
            (_, PlanSection.Completed) => (T("Plan.EmptyCompletedTitle", "No finished tasks yet"), T("Plan.EmptyCompletedBody", "Check off a task and it lands here.")),
            _ => (T("Plan.EmptyAllTitle", "Start with one task"), T("Plan.EmptyAllBody", "Write it above. Add “tomorrow” or a weekday and it gets a date."))
        };

        var limit = EntitlementService.FreeMaxIncompleteRootTasks;
        LimitText = _entitlements is { IsPremium: false } && AllCount >= limit - 2
            ? string.Format(T("Plan.Limit", "{0} of {1} free tasks"), AllCount, limit)
            : string.Empty;
    }

    private void OfferUndo(string key, string fallback, IReadOnlyList<PlanRow> rows, Func<Task> undo)
    {
        _undo = undo;
        var what = rows.Count == 1
            ? $"“{rows[0].Title}”"
            : string.Format(T("Plan.CountMany", "{0} tasks"), rows.Count);
        UndoText = string.Format(T(key, fallback), what);
    }

    private static bool Matches(TaskItem task, string query) =>
        task.Title.Contains(query, StringComparison.CurrentCultureIgnoreCase)
        || task.Description?.Contains(query, StringComparison.CurrentCultureIgnoreCase) == true
        || task.SubTasks.Any(s => s.Title.Contains(query, StringComparison.CurrentCultureIgnoreCase));

    // Detached copy: EF clears the navigation of a deleted entity.
    private static TaskItem Copy(TaskItem t) => new()
    {
        Id = t.Id,
        Title = t.Title,
        Description = t.Description,
        EstimatedMinutes = t.EstimatedMinutes,
        CompletedMinutes = t.CompletedMinutes,
        Priority = t.Priority,
        EnergyLevel = t.EnergyLevel,
        EstimatedPomodoros = t.EstimatedPomodoros,
        CompletedPomodoros = t.CompletedPomodoros,
        IsCompleted = t.IsCompleted,
        CompletedAt = t.CompletedAt,
        DueDate = t.DueDate,
        SortOrder = t.SortOrder,
        ParentTaskId = t.ParentTaskId,
        RecurrenceRule = t.RecurrenceRule,
        CreatedAt = t.CreatedAt,
        SubTasks = t.SubTasks.Select(Copy).ToList()
    };

    private string T(string key, string fallback) => _localizer?.GetString(key) ?? fallback;
}
