using System;
using System.Collections.ObjectModel;
using System.Linq;
using System.Threading.Tasks;
using CommunityToolkit.Mvvm.ComponentModel;
using Pepinillo.Core.Models;
using Pepinillo.Core.Services;
using Pepinillo.Core.Utilities;

namespace Pepinillo.Core.ViewModels;

/// <summary>The day at a glance: totals, the week chart, what to do next and what was done.</summary>
public partial class DashboardViewModel : ObservableObject
{
    private const int RecentShown = 5;

    private readonly IFocusSessionService _sessions;
    private readonly IFocusStatisticsService _statistics;
    private readonly ITaskService _tasks;
    private readonly ILocalizationService? _localizer;

    [ObservableProperty]
    private string _greeting = string.Empty;

    [ObservableProperty]
    private string _dateText = string.Empty;

    [ObservableProperty]
    private string _todayFocus = DurationText.FromMinutes(0);

    [ObservableProperty]
    private string _todaySessions = string.Empty;

    [ObservableProperty]
    private string _weekFocus = DurationText.FromMinutes(0);

    [ObservableProperty]
    private string _weekChange = string.Empty;

    [ObservableProperty]
    private string _streak = "0";

    [ObservableProperty]
    private string _bestStreak = string.Empty;

    [ObservableProperty]
    private string _tasksDone = "0";

    [ObservableProperty]
    private string _tasksLeft = string.Empty;

    [ObservableProperty]
    private FocusStatistics? _week;

    [ObservableProperty]
    private ObservableCollection<SessionRow> _recent = new();

    [ObservableProperty]
    private bool _hasRecent;

    [ObservableProperty]
    [NotifyPropertyChangedFor(nameof(HasNextTask))]
    private PlanRow? _nextTask;

    public bool HasNextTask => NextTask != null;

    public DashboardViewModel(
        IFocusSessionService sessions,
        IFocusStatisticsService statistics,
        ITaskService tasks,
        ILocalizationService? localizer = null)
    {
        _sessions = sessions;
        _statistics = statistics;
        _tasks = tasks;
        _localizer = localizer;
    }

    public async Task LoadAsync()
    {
        var now = DateTime.Now;
        var today = now.Date;
        var culture = UiCulture.For(_localizer);
        DateText = UiCulture.LongDay(now, culture);
        Greeting = now.Hour switch
        {
            >= 5 and < 12 => T("Dashboard.Morning", "Good morning"),
            >= 12 and < 19 => T("Dashboard.Afternoon", "Good afternoon"),
            _ => T("Dashboard.Evening", "Good evening")
        };

        var week = await _statistics.GetAsync(StatisticsRange.Week);
        Week = week;
        var todayBucket = week.Buckets[^1];
        TodayFocus = DurationText.FromSeconds(todayBucket.Seconds);
        TodaySessions = todayBucket.Sessions == 1
            ? T("Dashboard.SessionOne", "1 session")
            : string.Format(T("Dashboard.SessionMany", "{0} sessions"), todayBucket.Sessions);
        WeekFocus = DurationText.FromSeconds(week.TotalSeconds);
        WeekChange = StatisticsText.Change(week.ChangePercent, _localizer);

        var (current, best, _) = await _sessions.GetStreaksAsync();
        Streak = current == 1
            ? T("Dashboard.DayOne", "1 day")
            : string.Format(T("Dashboard.DayMany", "{0} days"), current);
        BestStreak = string.Format(T("Dashboard.BestStreak", "Best: {0}"), best);

        var tasks = await _tasks.GetAllTasksAsync();
        var dueToday = tasks.Where(t => !t.IsCompleted && t.DueDate?.Date <= today).ToList();
        TasksDone = tasks.Count(t => t.CompletedAt is { } at && LocalDay.Of(at) == today).ToString(culture);
        TasksLeft = dueToday.Count == 0
            ? T("Dashboard.NoTasksLeft", "Nothing left for today")
            : string.Format(T("Dashboard.TasksLeft", "{0} left for today"), dueToday.Count);

        var next = dueToday.FirstOrDefault()
            ?? tasks.Where(t => !t.IsCompleted).OrderBy(t => t.DueDate ?? DateTime.MaxValue).FirstOrDefault();
        NextTask = next == null ? null : new PlanRow(next, _localizer, today);

        var titles = SessionRow.Titles(tasks);
        var recent = await _sessions.GetRecentSessionsAsync(RecentShown);
        Recent = new ObservableCollection<SessionRow>(recent.Select(s => SessionRow.From(s, titles, _localizer)));
        HasRecent = Recent.Count > 0;
    }

    private string T(string key, string fallback) => _localizer?.GetString(key) ?? fallback;
}

/// <summary>Shared wording for comparisons.</summary>
internal static class StatisticsText
{
    public static string Change(int? percent, ILocalizationService? localizer) => percent switch
    {
        null => localizer?.GetString("Statistics.NoPrevious") ?? "No earlier data to compare",
        0 => localizer?.GetString("Statistics.SamePrevious") ?? "Same as the previous period",
        > 0 => string.Format(localizer?.GetString("Statistics.MorePrevious") ?? "{0}% more than before", percent),
        _ => string.Format(localizer?.GetString("Statistics.LessPrevious") ?? "{0}% less than before", -percent)
    };
}
