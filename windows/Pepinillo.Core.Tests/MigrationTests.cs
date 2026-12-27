using System;
using System.IO;
using System.Threading.Tasks;
using Microsoft.EntityFrameworkCore;
using Microsoft.EntityFrameworkCore.Infrastructure;
using Microsoft.EntityFrameworkCore.Migrations;
using Pepinillo.Core.Data;
using Pepinillo.Core.Models;
using Xunit;

namespace Pepinillo.Core.Tests;

public class MigrationTests
{
    // A settings row as the last public schema stored it, with a few choices of its own.
    private const string OldRow = """
        INSERT INTO UserSettings (Id, PomodoroFocusMinutes, ShortBreakMinutes, LongBreakMinutes, LongBreakInterval,
            FlowtimeTargetMinutes, TimeBlockingMinutes, AutoStartBreaks, AutoStartFocusSessions,
            EnableWindowsDoNotDisturbSync, MinimizeToSystemTrayOnClose, EnableToastNotifications, EnableTickingSound,
            TickingVolume, EnableSoundscapes, SoundscapesMasterVolume, SelectedTheme, UseMicaBackdrop,
            CompactMiniTimerAlwaysOnTop, PlayPauseHotkey, SkipHotkey, MiniTimerHotkey, PreferredLanguage)
        VALUES (1, 40, 5, 15, 4, 30, 60, 0, 0, 1, 1, 1, 0, 0.5, 1, 0.7, 'Dark', 1, 1,
            'Win+Shift+P', 'Win+Shift+S', 'Win+Shift+9', 'es');
        """;

    [Fact]
    public async Task MigrateAsync_CreatesSchema_AndAllowsCrud()
    {
        var path = Path.Combine(Path.GetTempPath(), $"pepinillo-mig-{Guid.NewGuid():N}.db");
        try
        {
            var options = new DbContextOptionsBuilder<PepinilloDbContext>()
                .UseSqlite($"Data Source={path}")
                .Options;

            await using (var db = new PepinilloDbContext(options))
            {
                await db.Database.MigrateAsync();

                db.TaskItems.Add(new TaskItem { Title = "Migrated task" });
                await db.SaveChangesAsync();
            }

            await using (var db = new PepinilloDbContext(options))
            {
                Assert.Equal(1, await db.TaskItems.CountAsync());
                Assert.True(await db.Database.CanConnectAsync());
            }
        }
        finally
        {
            try
            {
                if (File.Exists(path))
                    File.Delete(path);
            }
            catch
            {
                // temp cleanup best-effort
            }
        }
    }

    [Fact]
    public async Task DesktopParityMigration_KeepsExistingRows_WithSensibleDefaults()
    {
        var path = Path.Combine(Path.GetTempPath(), $"pepinillo-mig-{Guid.NewGuid():N}.db");
        try
        {
            var options = new DbContextOptionsBuilder<PepinilloDbContext>()
                .UseSqlite($"Data Source={path}")
                .Options;

            await using (var db = new PepinilloDbContext(options))
            {
                await db.GetService<IMigrator>().MigrateAsync("20260804220000_AddMiniTimerBounds");
                await db.Database.ExecuteSqlRawAsync(OldRow);
                await db.Database.MigrateAsync();
            }

            await using (var db = new PepinilloDbContext(options))
            {
                var settings = await db.UserSettings.SingleAsync();
                Assert.Equal(40, settings.PomodoroFocusMinutes);
                Assert.Equal("Dark", ThemeAppearance.Resolve(settings));
                Assert.Equal("Ctrl+Alt+S", settings.SkipHotkey);
                Assert.Equal("Win+Shift+9", settings.MiniTimerHotkey);
                Assert.Equal("Ctrl+Alt+T", settings.QuickCaptureHotkey);
                Assert.True(settings.KeepScreenOn);
                Assert.True(settings.PlayCompletionSound);
                Assert.Equal(540, settings.DailyReminderMinutes);
                Assert.Equal("Focus", settings.DefaultSection);

                // Turning a default-on switch off must survive a restart.
                settings.KeepScreenOn = false;
                await db.SaveChangesAsync();
            }

            await using (var db = new PepinilloDbContext(options))
                Assert.False((await db.UserSettings.SingleAsync()).KeepScreenOn);
        }
        finally
        {
            Microsoft.Data.Sqlite.SqliteConnection.ClearAllPools();
            File.Delete(path);
        }
    }

    [Fact]
    public void Model_HasNoPendingChanges()
    {
        var options = new DbContextOptionsBuilder<PepinilloDbContext>().UseSqlite("Data Source=:memory:").Options;
        using var db = new PepinilloDbContext(options);
        Assert.False(db.Database.HasPendingModelChanges());
    }
}
