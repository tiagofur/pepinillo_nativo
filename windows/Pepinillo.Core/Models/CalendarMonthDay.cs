using System;

namespace Pepinillo.Core.Models;

/// <summary>One cell of the month grid.</summary>
public sealed record CalendarMonthDay(
    DateTime Date,
    bool IsInMonth,
    bool IsToday,
    bool IsSelected,
    int FocusMinutes,
    double FocusLevel,
    bool HasBlocks,
    bool HasTasks);
