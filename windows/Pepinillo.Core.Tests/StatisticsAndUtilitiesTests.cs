using Microsoft.EntityFrameworkCore;
using Pepinillo.Core.Data;
using Pepinillo.Core.Models;
using Pepinillo.Core.Services;
using Pepinillo.Core.Utilities;
using Pepinillo.Core.ViewModels;

namespace Pepinillo.Core.Tests;

public class StatisticsAndUtilitiesTests
{
    private static PepinilloDbContext CreateDb() => new(new DbContextOptionsBuilder<PepinilloDbContext>()
        .UseInMemoryDatabase(Guid.NewGuid().ToString()).Options);

    private static void Seed(PepinilloDbContext db, DateTime local, int minutes, FocusMode mode = FocusMode.Pomodoro) =>
        db.FocusSessions.Add(new FocusSession
        {
            Mode = mode,
            StartedAt = DateTime.SpecifyKind(local, DateTimeKind.Local).ToUniversalTime(),
            ElapsedSeconds = minutes * 60,
            IsCompleted = true
        });

    [Fact]
    public async Task Week_BucketsByLocalDay_AndComparesWithTheWeekBefore()
    {
        using var db = CreateDb();
        var today = new DateTime(2026, 8, 5);
        Seed(db, today.AddHours(23.5), 30);                      // late night still counts for that day
        Seed(db, today.AddDays(-1).AddHours(9), 60, FocusMode.Flowtime);
        Seed(db, today.AddDays(-6), 10);                          // first bucket
        Seed(db, today.AddDays(-7).AddHours(10), 50);             // previous span
        db.TaskItems.Add(new TaskItem { IsCompleted = true, CompletedAt = LocalDay.StartUtc(today).AddHours(1) });
        db.TaskItems.Add(new TaskItem { IsCompleted = true, CompletedAt = LocalDay.StartUtc(today.AddDays(-9)) });
        await db.SaveChangesAsync();

        var stats = await new FocusStatisticsService(db)
            .GetAsync(StatisticsRange.Week, LocalDay.StartUtc(today).AddHours(12));

        Assert.Equal(7, stats.Buckets.Count);
        Assert.Equal(new[] { 600, 0, 0, 0, 0, 3600, 1800 }, stats.Buckets.Select(b => b.Seconds));
        Assert.True(stats.Buckets[^1].IsCurrent);
        Assert.Equal(100, stats.TotalSeconds / 60);
        Assert.Equal(100, stats.ChangePercent);
        Assert.Equal(3, stats.ActiveDays);
        Assert.Equal(today.AddDays(-1), stats.BestDay);
        Assert.Equal(1, stats.TasksCompleted);
        Assert.Equal(FocusMode.Flowtime, stats.Modes[0].Mode);
    }

    [Fact]
    public async Task Year_UsesWeeks_AndEndsWithTheCurrentOne()
    {
        using var db = CreateDb();
        var today = new DateTime(2026, 8, 5);
        Seed(db, today.AddHours(8), 25);
        Seed(db, today.AddDays(-2).AddHours(8), 25);
        await db.SaveChangesAsync();

        var stats = await new FocusStatisticsService(db)
            .GetAsync(StatisticsRange.Year, LocalDay.StartUtc(today).AddHours(12));

        Assert.Equal(52, stats.Buckets.Count);
        Assert.Equal(50 * 60, stats.Buckets[^1].Seconds);
        Assert.Null(stats.ChangePercent);
    }

    [Fact]
    public async Task Streak_FollowsTheLocalDay()
    {
        using var db = CreateDb();
        var today = new DateTime(2026, 8, 5);
        for (var i = 0; i < 3; i++)
            Seed(db, today.AddDays(-i).AddHours(23.9), 25);
        await db.SaveChangesAsync();

        var (current, best, _) = await new FocusSessionService(db)
            .GetStreaksAsync(LocalDay.StartUtc(today).AddHours(23.95));

        Assert.Equal((3, 3), (current, best));
    }

    [Fact]
    public async Task FreePlan_KeepsStatisticsToOneWeek()
    {
        using var db = CreateDb();
        var free = new EntitlementService(new StoreCommerceService(null!));
        var vm = new StatisticsViewModel(new FocusStatisticsService(db), new FocusSessionService(db), new TaskService(db, free), free);
        string? feature = null;
        vm.PremiumFeatureRequested += (_, f) => feature = f;

        Assert.False(await vm.SelectRangeAsync(StatisticsRange.Year));

        Assert.Equal(StatisticsRange.Week, vm.Range);
        Assert.Equal("statistics_history", feature);
    }

    [Theory]
    [InlineData("Pagar la luz hoy", "Pagar la luz", 0)]
    [InlineData("Send invoice tomorrow", "Send invoice", 1)]
    [InlineData("Revisar contrato pasado mañana", "Revisar contrato", 2)]
    [InlineData("Dentista el viernes", "Dentista", 3)]
    [InlineData("Ligar para Bia na sexta-feira", "Ligar para Bia", 3)]
    [InlineData("Reporte martes", "Reporte", 7)]
    [InlineData("Entregar 6/8", "Entregar", 2)]
    [InlineData("Review next week", "Review next week", null)]
    [InlineData("Today show notes", "Today show notes", null)]
    [InlineData("mañana", "mañana", null)]
    [InlineData("Comprar 3 limones", "Comprar 3 limones", null)]
    public void NaturalDates(string text, string title, int? days)
    {
        var tuesday = new DateTime(2026, 8, 4);
        var parsed = NaturalDateParser.Parse(text, tuesday);
        Assert.Equal(title, parsed.Title);
        Assert.Equal(days is { } d ? tuesday.AddDays(d) : null, parsed.Date);
    }

    [Fact]
    public void BreakColor_IsLighterAndStaysAColor()
    {
        var red = AppPalette.Parse(AppPalette.Classic.Pomodoro);
        var rest = AppPalette.BreakVariant(red, isLong: false);
        Assert.True(rest.R + rest.G + rest.B > red.R + red.G + red.B);
        Assert.NotEqual(rest, AppPalette.BreakVariant(red, isLong: true));
        Assert.Equal(AppPalette.Ocean, AppPalette.For("ocean"));
        Assert.Equal(AppPalette.Classic, AppPalette.For("Dark"));
    }

    [Fact]
    public async Task Hotkeys_RejectInvalidAndRepeated()
    {
        using var db = CreateDb();
        var vm = new SettingsViewModel(new SettingsService(db));
        await vm.LoadAsync();

        Assert.False(await vm.SetHotkeyAsync(HotkeySlot.Stop, "P"));
        Assert.False(await vm.SetHotkeyAsync(HotkeySlot.Stop, vm.Settings.PlayPauseHotkey));
        Assert.True(await vm.SetHotkeyAsync(HotkeySlot.Stop, "alt+ctrl+9"));
        Assert.Equal("Ctrl+Alt+9", vm.Settings.StopHotkey);
    }

    [Fact]
    public void DurationText_Formats()
    {
        Assert.Equal("45 min", DurationText.FromMinutes(45));
        Assert.Equal("2 h", DurationText.FromMinutes(120));
        Assert.Equal("1 h 50 min", DurationText.FromMinutes(110));
        Assert.Equal("1:05:09", DurationText.Clock(3909));
        Assert.Equal("00:59", DurationText.Clock(59));
    }
}
