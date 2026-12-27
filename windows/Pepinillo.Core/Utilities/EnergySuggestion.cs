using System.Collections.Generic;
using System.Linq;
using Pepinillo.Core.Models;

namespace Pepinillo.Core.Utilities;

/// <summary>
/// Maps the local hour to the kind of work that fits it. Same table as
/// <c>EnergySuggestion.swift</c>.
/// </summary>
public static class EnergySuggestion
{
    public const int MinimumTasks = 3;

    public static string ForHour(int hour) => hour switch
    {
        >= 6 and < 11 => "deep",
        >= 11 and < 13 => "shallow",
        >= 13 and < 15 => "admin",
        >= 15 and < 18 => "deep",
        >= 18 and < 21 => "shallow",
        _ => "admin"
    };

    /// <summary>With one or two tasks an energy filter means nothing.</summary>
    public static bool HasCandidates(string energy, IReadOnlyCollection<TaskItem> today) =>
        today.Count >= MinimumTasks && today.Any(t => t.EnergyLevel == energy);
}
