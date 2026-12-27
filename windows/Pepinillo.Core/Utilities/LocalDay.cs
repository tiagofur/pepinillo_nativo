using System;

namespace Pepinillo.Core.Utilities;

/// <summary>
/// Calendar-day helpers. Instants are stored in UTC, but "today", streaks and
/// charts follow the user's local calendar (same rule as the Apple clients).
/// </summary>
public static class LocalDay
{
    public static DateTime Today => DateTime.Now.Date;

    /// <summary>
    /// Local calendar date of a stored instant. SQLite returns
    /// <see cref="DateTimeKind.Unspecified"/>, which is always UTC here.
    /// </summary>
    public static DateTime Of(DateTime instant)
    {
        var utc = instant.Kind == DateTimeKind.Local
            ? instant.ToUniversalTime()
            : DateTime.SpecifyKind(instant, DateTimeKind.Utc);
        return DateTime.SpecifyKind(utc.ToLocalTime().Date, DateTimeKind.Unspecified);
    }

    /// <summary>UTC instant at which a local calendar date starts.</summary>
    public static DateTime StartUtc(DateTime localDate) =>
        DateTime.SpecifyKind(localDate.Date, DateTimeKind.Local).ToUniversalTime();

    /// <summary>Monday that opens the week of a local date.</summary>
    public static DateTime WeekStart(DateTime localDate) =>
        localDate.Date.AddDays(-(((int)localDate.DayOfWeek + 6) % 7));
}
