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

/// <summary>
/// Month grid plus the timeline of one day: planned blocks, finished sessions
/// and due tasks. Starting a block opens Focus in Time Blocking.
/// </summary>
public partial class CalendarViewModel : ObservableObject
{
    private const int MonthCells = 42;

    private readonly ITimeBlockPlanService _planService;
    private readonly ISettingsService _settingsService;
    private readonly ITaskService _taskService;
    private readonly IEntitlementService _entitlements;
    private readonly FocusViewModel _focusViewModel;
    private readonly ILocalizationService? _localizer;
    private readonly IFocusSessionService? _sessions;

    [ObservableProperty]
    private DateTime _selectedDay = DateTime.Today;

    /// <summary>First day of the month on screen.</summary>
    [ObservableProperty]
    private DateTime _month = new(DateTime.Today.Year, DateTime.Today.Month, 1);

    [ObservableProperty]
    private string _dayLabel = string.Empty;

    [ObservableProperty]
    private string _monthLabel = string.Empty;

    [ObservableProperty]
    private string _daySummary = string.Empty;

    [ObservableProperty]
    private ObservableCollection<CalendarMonthDay> _monthDays = new();

    [ObservableProperty]
    private ObservableCollection<CalendarBlockRow> _plannedBlocks = new();

    [ObservableProperty]
    private ObservableCollection<SessionRow> _daySessions = new();

    [ObservableProperty]
    private ObservableCollection<PlanRow> _dayTasks = new();

    [ObservableProperty]
    private ObservableCollection<TaskItem> _availableTasks = new();

    [ObservableProperty]
    private bool _isEmpty = true;

    [ObservableProperty]
    private string _statusMessage = string.Empty;

    /// <summary>Raised when free tier hits Time Blocking (create or start).</summary>
    public event EventHandler<string>? PremiumFeatureRequested;

    /// <summary>Raised after Focus is configured for a block, so the shell can show it.</summary>
    public event EventHandler? NavigateToFocusRequested;

    public CalendarViewModel(
        ITimeBlockPlanService planService,
        ISettingsService settingsService,
        ITaskService taskService,
        IEntitlementService entitlements,
        FocusViewModel focusViewModel,
        ILocalizationService? localizer = null,
        IFocusSessionService? sessions = null)
    {
        _planService = planService;
        _settingsService = settingsService;
        _taskService = taskService;
        _entitlements = entitlements;
        _focusViewModel = focusViewModel;
        _localizer = localizer;
        _sessions = sessions;
    }

    public bool CanPlan => _entitlements.CanUseFocusMode(FocusMode.TimeBlocking);

    [RelayCommand]
    public async Task LoadDayAsync()
    {
        var day = SelectedDay.Date;
        var culture = UiCulture.For(_localizer);
        DayLabel = UiCulture.LongDay(day, culture);
        Month = new DateTime(day.Year, day.Month, 1);

        var tasks = await _taskService.GetAllTasksAsync();
        AvailableTasks = new ObservableCollection<TaskItem>(tasks.Where(t => !t.IsCompleted));
        DayTasks = new ObservableCollection<PlanRow>(tasks
            .Where(t => !t.IsCompleted && t.DueDate?.Date == day)
            .Select(t => new PlanRow(t, _localizer, LocalDay.Today)));

        var (start, end) = LocalDayUtcRange(day);
        var titles = SessionRow.Titles(tasks);
        var blocks = await _planService.GetBetweenAsync(start, end);
        PlannedBlocks = new ObservableCollection<CalendarBlockRow>(blocks.Select(b => ToRow(b, titles)));

        var sessions = await SessionsAsync(start, end);
        DaySessions = new ObservableCollection<SessionRow>(sessions
            .OrderBy(s => s.StartedAt)
            .Select(s => SessionRow.From(s, titles, _localizer)));

        IsEmpty = PlannedBlocks.Count == 0 && DaySessions.Count == 0 && DayTasks.Count == 0;
        var focus = sessions.Sum(s => s.ElapsedSeconds);
        DaySummary = focus == 0
            ? T("Calendar.NoFocus", "No focus time")
            : string.Format(T("Calendar.FocusTotal", "{0} of focus"), DurationText.FromSeconds(focus));

        await LoadMonthAsync(tasks);
    }

    public async Task SelectDayAsync(DateTime day)
    {
        SelectedDay = day.Date;
        StatusMessage = string.Empty;
        await LoadDayAsync();
    }

    [RelayCommand]
    public Task PrevDayAsync() => SelectDayAsync(SelectedDay.AddDays(-1));

    [RelayCommand]
    public Task NextDayAsync() => SelectDayAsync(SelectedDay.AddDays(1));

    [RelayCommand]
    public Task PrevMonthAsync() => ShowMonthAsync(Month.AddMonths(-1));

    [RelayCommand]
    public Task NextMonthAsync() => ShowMonthAsync(Month.AddMonths(1));

    [RelayCommand]
    public Task GoTodayAsync() => SelectDayAsync(DateTime.Today);

    /// <summary>Plans a block at a local hour of the selected day, with the usual block length.</summary>
    [RelayCommand]
    public async Task CreateAtHourAsync(int hourLocal)
    {
        if (hourLocal is < 0 or > 23)
            return;

        var settings = await _settingsService.GetSettingsAsync();
        await CreateBlockAsync(hourLocal * 60, Math.Max(5, settings.TimeBlockingMinutes), title: null, taskId: null);
    }

    /// <summary>Plans a block. False when the plan does not include Time Blocking.</summary>
    public async Task<bool> CreateBlockAsync(int minuteOfDay, int durationMinutes, string? title, Guid? taskId)
    {
        if (!CanPlan)
        {
            RaisePremiumGate();
            return false;
        }

        var name = string.IsNullOrWhiteSpace(title)
            ? AvailableTasks.FirstOrDefault(t => t.Id == taskId)?.Title ?? T("Calendar.DefaultTitle", "Time Block")
            : title;
        await _planService.CreateAsync(StartUtc(minuteOfDay), durationMinutes, name, taskId);
        StatusMessage = string.Empty;
        await LoadDayAsync();
        return true;
    }

    public async Task UpdateBlockAsync(CalendarBlockRow row, int minuteOfDay, int durationMinutes, string? title, Guid? taskId)
    {
        await _planService.UpdateAsync(row.Id, StartUtc(minuteOfDay), durationMinutes, title, taskId);
        await LoadDayAsync();
    }

    [RelayCommand]
    public async Task DeleteBlockAsync(CalendarBlockRow? row)
    {
        if (row == null)
            return;

        await _planService.DeleteAsync(row.Id);
        await LoadDayAsync();
    }

    /// <summary>Loads the block into Focus and asks the shell to show it.</summary>
    [RelayCommand]
    public void StartBlock(CalendarBlockRow? row)
    {
        if (row == null)
            return;

        if (!CanPlan)
        {
            RaisePremiumGate();
            return;
        }

        var configured = _focusViewModel.TryConfigureTimeBlock(
            row.DurationMinutes,
            row.TaskItemId,
            string.IsNullOrWhiteSpace(row.TaskTitle) ? null : row.TaskTitle);
        if (!configured)
        {
            StatusMessage = T("Calendar.SessionBusy",
                "Finish or stop the current focus session before starting a block.");
            return;
        }

        StatusMessage = string.Empty;
        NavigateToFocusRequested?.Invoke(this, EventArgs.Empty);
    }

    private async Task ShowMonthAsync(DateTime month)
    {
        Month = month;
        await LoadMonthAsync(await _taskService.GetAllTasksAsync());
    }

    private async Task LoadMonthAsync(IReadOnlyList<TaskItem> tasks)
    {
        var culture = UiCulture.For(_localizer);
        MonthLabel = UiCulture.Capitalize(Month.ToString("MMMM yyyy", culture), culture);

        var first = LocalDay.WeekStart(Month);
        var startUtc = LocalDay.StartUtc(first);
        var endUtc = LocalDay.StartUtc(first.AddDays(MonthCells));
        var focus = (await SessionsAsync(startUtc, endUtc))
            .GroupBy(s => LocalDay.Of(s.StartedAt))
            .ToDictionary(g => g.Key, g => g.Sum(s => s.ElapsedSeconds) / 60);
        var planned = (await _planService.GetBetweenAsync(startUtc, endUtc))
            .Select(b => LocalDay.Of(b.StartAtUtc))
            .ToHashSet();
        var due = tasks
            .Where(t => !t.IsCompleted && t.DueDate != null)
            .Select(t => t.DueDate!.Value.Date)
            .ToHashSet();
        var peak = focus.Count == 0 ? 0 : focus.Values.Max();

        MonthDays = new ObservableCollection<CalendarMonthDay>(Enumerable.Range(0, MonthCells).Select(i =>
        {
            var date = first.AddDays(i);
            var minutes = focus.GetValueOrDefault(date);
            return new CalendarMonthDay(
                date,
                date.Month == Month.Month,
                date == LocalDay.Today,
                date == SelectedDay.Date,
                minutes,
                peak == 0 ? 0 : (double)minutes / peak,
                planned.Contains(date),
                due.Contains(date));
        }));
    }

    private async Task<List<FocusSession>> SessionsAsync(DateTime startUtc, DateTime endUtc) =>
        _sessions == null
            ? new List<FocusSession>()
            : await _sessions.GetSessionsInRangeAsync(startUtc, endUtc);

    private void RaisePremiumGate()
    {
        StatusMessage = T("Calendar.PremiumRequired", "Time Blocking requires Pepinillo+ or Everywhere.");
        PremiumFeatureRequested?.Invoke(this, "time_blocking");
    }

    private DateTime StartUtc(int minuteOfDay) =>
        DateTime.SpecifyKind(SelectedDay.Date.AddMinutes(minuteOfDay), DateTimeKind.Local).ToUniversalTime();

    private CalendarBlockRow ToRow(PlannedTimeBlock block, IReadOnlyDictionary<Guid, string> titles)
    {
        var start = DateTime.SpecifyKind(block.StartAtUtc, DateTimeKind.Utc).ToLocalTime();
        var end = start.AddMinutes(block.DurationMinutes);
        var culture = UiCulture.For(_localizer);
        return new CalendarBlockRow
        {
            Id = block.Id,
            StartAtUtc = block.StartAtUtc,
            DurationMinutes = block.DurationMinutes,
            Title = block.Title,
            TaskItemId = block.TaskItemId,
            IsCompleted = block.IsCompleted,
            TimeRangeLabel = $"{start.ToString("t", culture)} – {end.ToString("t", culture)}",
            TaskTitle = block.TaskItemId is { } id ? titles.GetValueOrDefault(id, string.Empty) : string.Empty,
            DurationLabel = DurationText.FromMinutes(block.DurationMinutes),
            StartMinuteOfDay = (int)start.TimeOfDay.TotalMinutes
        };
    }

    private string T(string key, string fallback) =>
        _localizer?.GetString(key) ?? fallback;

    /// <summary>Local calendar day as [utcStart, utcEnd).</summary>
    internal static (DateTime StartUtc, DateTime EndUtc) LocalDayUtcRange(DateTime localDay) =>
        (LocalDay.StartUtc(localDay), LocalDay.StartUtc(localDay.Date.AddDays(1)));
}
