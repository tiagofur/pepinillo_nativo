using System;
using System.Collections.Generic;
using System.Linq;
using Pepinillo.Core.Models;
using Pepinillo.Core.Services;
using Pepinillo.Core.Utilities;

namespace Pepinillo.Core.ViewModels;

/// <summary>A finished session as shown in lists and in the calendar.</summary>
public sealed record SessionRow(
    Guid Id,
    FocusMode Mode,
    string ModeName,
    string Title,
    string When,
    string Duration,
    string Note,
    DateTime StartLocal,
    int Minutes)
{
    public bool HasNote => Note.Length > 0;

    public static SessionRow From(
        FocusSession session,
        IReadOnlyDictionary<Guid, string> taskTitles,
        ILocalizationService? localizer)
    {
        var start = DateTime.SpecifyKind(session.StartedAt, DateTimeKind.Utc).ToLocalTime();
        var mode = ModeNames.For(session.Mode, localizer);
        var task = session.TaskItemId is { } id ? taskTitles.GetValueOrDefault(id) : null;
        return new SessionRow(
            session.Id,
            session.Mode,
            mode,
            string.IsNullOrWhiteSpace(task) ? mode : task,
            $"{RelativeDay.Label(start.Date, localizer)}, {start.ToString("t", UiCulture.For(localizer))}",
            DurationText.FromSeconds(session.ElapsedSeconds),
            session.JournalNote?.Trim() ?? string.Empty,
            start,
            Math.Max(1, session.ElapsedSeconds / 60));
    }

    public static Dictionary<Guid, string> Titles(IEnumerable<TaskItem> tasks) =>
        tasks.ToDictionary(t => t.Id, t => t.Title);
}

/// <summary>Localized names of the four modes.</summary>
public static class ModeNames
{
    public static string For(FocusMode mode, ILocalizationService? localizer)
    {
        var (key, fallback) = mode switch
        {
            FocusMode.Stopwatch => ("Focus.ModeStopwatch", "Stopwatch"),
            FocusMode.Flowtime => ("Focus.ModeFlowtime", "Flowtime"),
            FocusMode.TimeBlocking => ("Focus.ModeTimeBlocking", "Time Blocking"),
            _ => ("Focus.ModePomodoro", "Pomodoro")
        };
        return localizer?.GetString(key) ?? fallback;
    }
}

/// <summary>"Today", "Tomorrow", "Yesterday", or a short date.</summary>
public static class RelativeDay
{
    public static string Label(DateTime localDate, ILocalizationService? localizer, DateTime? today = null)
    {
        var reference = (today ?? LocalDay.Today).Date;
        var culture = UiCulture.For(localizer);
        return (localDate.Date - reference).Days switch
        {
            0 => localizer?.GetString("Day.Today") ?? "Today",
            1 => localizer?.GetString("Day.Tomorrow") ?? "Tomorrow",
            -1 => localizer?.GetString("Day.Yesterday") ?? "Yesterday",
            > 1 and < 7 => UiCulture.Capitalize(localDate.ToString("dddd", culture), culture),
            _ => localDate.ToString(localDate.Year == reference.Year ? "d MMM" : "d MMM yyyy", culture)
        };
    }
}
