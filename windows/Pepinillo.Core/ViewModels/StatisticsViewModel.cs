using System;
using System.Collections.ObjectModel;
using System.Linq;
using System.Threading.Tasks;
using CommunityToolkit.Mvvm.ComponentModel;
using Pepinillo.Core.Models;
using Pepinillo.Core.Services;
using Pepinillo.Core.Utilities;

namespace Pepinillo.Core.ViewModels;

/// <summary>Focus time spent in one mode, as shown under the chart.</summary>
public sealed record ModeShareRow(FocusMode Mode, string Name, string Time, string Sessions, double Fraction, string Percent);

/// <summary>Statistics by range: chart, totals, mode split and history.</summary>
public partial class StatisticsViewModel : ObservableObject
{
    private const int HistoryShown = 60;

    private readonly IFocusStatisticsService _statistics;
    private readonly IFocusSessionService _sessions;
    private readonly ITaskService _tasks;
    private readonly IEntitlementService? _entitlements;
    private readonly ILocalizationService? _localizer;

    [ObservableProperty]
    private StatisticsRange _range = StatisticsRange.Week;

    [ObservableProperty]
    private FocusStatistics? _data;

    [ObservableProperty]
    private string _total = string.Empty;

    [ObservableProperty]
    private string _change = string.Empty;

    [ObservableProperty]
    private string _sessionCount = string.Empty;

    [ObservableProperty]
    private string _average = string.Empty;

    [ObservableProperty]
    private string _bestDay = string.Empty;

    [ObservableProperty]
    private string _bestDayTime = string.Empty;

    [ObservableProperty]
    private string _tasksCompleted = string.Empty;

    [ObservableProperty]
    private ObservableCollection<ModeShareRow> _modes = new();

    [ObservableProperty]
    private ObservableCollection<SessionRow> _history = new();

    [ObservableProperty]
    private bool _isEmpty;

    public event EventHandler<string>? PremiumFeatureRequested;

    public StatisticsViewModel(
        IFocusStatisticsService statistics,
        IFocusSessionService sessions,
        ITaskService tasks,
        IEntitlementService? entitlements = null,
        ILocalizationService? localizer = null)
    {
        _statistics = statistics;
        _sessions = sessions;
        _tasks = tasks;
        _entitlements = entitlements;
        _localizer = localizer;
    }

    /// <summary>The free plan sees the last seven days.</summary>
    public bool CanUse(StatisticsRange range) =>
        range == StatisticsRange.Week || _entitlements?.IsPremium != false;

    /// <summary>False when the range needs an upgrade; the current one stays.</summary>
    public async Task<bool> SelectRangeAsync(StatisticsRange range)
    {
        if (!CanUse(range))
        {
            PremiumFeatureRequested?.Invoke(this, "statistics_history");
            return false;
        }

        Range = range;
        await LoadAsync();
        return true;
    }

    public async Task LoadAsync()
    {
        var data = await _statistics.GetAsync(Range);
        Data = data;
        IsEmpty = data.SessionCount == 0;
        Total = DurationText.FromSeconds(data.TotalSeconds);
        Change = StatisticsText.Change(data.ChangePercent, _localizer);
        SessionCount = data.SessionCount.ToString();
        Average = DurationText.FromSeconds(data.AverageSecondsPerActiveDay);
        TasksCompleted = data.TasksCompleted.ToString();
        BestDay = data.BestDay is { } best ? RelativeDay.Label(best, _localizer) : "–";
        BestDayTime = data.BestDay == null ? string.Empty : DurationText.FromSeconds(data.BestDaySeconds);

        Modes = new ObservableCollection<ModeShareRow>(data.Modes.Select(m => new ModeShareRow(
            m.Mode,
            ModeNames.For(m.Mode, _localizer),
            DurationText.FromSeconds(m.TotalSeconds),
            string.Format(_localizer?.GetString("Dashboard.SessionMany") ?? "{0} sessions", m.SessionCount),
            data.TotalSeconds == 0 ? 0 : (double)m.TotalSeconds / data.TotalSeconds,
            data.TotalSeconds == 0 ? "0%" : $"{Math.Round(m.TotalSeconds * 100.0 / data.TotalSeconds)}%")));

        var titles = SessionRow.Titles(await _tasks.GetAllTasksAsync());
        var sessions = await _sessions.GetSessionsInRangeAsync(
            LocalDay.StartUtc(data.Buckets[0].StartLocal),
            LocalDay.StartUtc(data.Buckets[^1].EndLocalExclusive));
        History = new ObservableCollection<SessionRow>(
            sessions.Take(HistoryShown).Select(s => SessionRow.From(s, titles, _localizer)));
    }
}
