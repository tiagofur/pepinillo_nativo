using System;

namespace Pepinillo.Core.Utilities;

/// <summary>Compact duration copy shared by every surface: "45 min", "1 h 50 min".</summary>
public static class DurationText
{
    public static string FromSeconds(int seconds) => FromMinutes(Math.Max(0, seconds) / 60);

    public static string FromMinutes(int minutes)
    {
        minutes = Math.Max(0, minutes);
        if (minutes < 60)
            return $"{minutes} min";
        var hours = minutes / 60;
        var rest = minutes % 60;
        return rest == 0 ? $"{hours} h" : $"{hours} h {rest} min";
    }

    /// <summary>Clock text for the timer: 25:00 or 1:05:09.</summary>
    public static string Clock(int totalSeconds)
    {
        var time = TimeSpan.FromSeconds(Math.Max(0, totalSeconds));
        return time.TotalHours >= 1
            ? $"{(int)time.TotalHours}:{time.Minutes:D2}:{time.Seconds:D2}"
            : $"{time.Minutes:D2}:{time.Seconds:D2}";
    }
}
