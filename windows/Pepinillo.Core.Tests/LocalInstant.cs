using Pepinillo.Core.Utilities;

namespace Pepinillo.Core.Tests;

/// <summary>UTC instants written as local wall time, so day rules pass in any time zone.</summary>
internal static class LocalInstant
{
    public static DateTime Utc(int year, int month, int day, int hour = 0, int minute = 0, int second = 0) =>
        DateTime.SpecifyKind(new DateTime(year, month, day, hour, minute, second), DateTimeKind.Local).ToUniversalTime();

    public static DateTime TodayUtc => LocalDay.StartUtc(DateTime.Today);
}
