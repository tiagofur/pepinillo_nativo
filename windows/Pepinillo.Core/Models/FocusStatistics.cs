using System;
using System.Collections.Generic;

namespace Pepinillo.Core.Models;

public enum StatisticsRange
{
    Week,
    Month,
    Year
}

/// <summary>One bar of the focus chart: a day, or a week in the year view.</summary>
public sealed record FocusBucket(DateTime StartLocal, DateTime EndLocalExclusive, int Seconds, int Sessions, bool IsCurrent);

/// <summary>Focus totals for a range that ends today, plus the same span before it.</summary>
public sealed record FocusStatistics(
    StatisticsRange Range,
    IReadOnlyList<FocusBucket> Buckets,
    IReadOnlyList<ModeBreakdownItem> Modes,
    int TotalSeconds,
    int PreviousTotalSeconds,
    int SessionCount,
    int ActiveDays,
    int TasksCompleted,
    DateTime? BestDay,
    int BestDaySeconds)
{
    /// <summary>Average over the days that had focus, so a free weekend does not drag it down.</summary>
    public int AverageSecondsPerActiveDay => ActiveDays == 0 ? 0 : TotalSeconds / ActiveDays;

    /// <summary>Change against the previous span in percent. Null without a previous span to compare.</summary>
    public int? ChangePercent => PreviousTotalSeconds == 0
        ? null
        : (int)Math.Round((TotalSeconds - PreviousTotalSeconds) * 100.0 / PreviousTotalSeconds);
}
