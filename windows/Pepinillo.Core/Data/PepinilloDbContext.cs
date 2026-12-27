using Microsoft.EntityFrameworkCore;
using Pepinillo.Core.Models;

namespace Pepinillo.Core.Data;

/// <summary>
/// Local SQLite store. Startup applies EF Core migrations via <c>Database.MigrateAsync()</c>.
/// Add new migrations with: <c>dotnet ef migrations add Name -p Pepinillo.Core -s Pepinillo.Core</c>
/// </summary>
public class PepinilloDbContext : DbContext
{
    public DbSet<FocusSession> FocusSessions => Set<FocusSession>();
    public DbSet<TaskItem> TaskItems => Set<TaskItem>();
    public DbSet<UserSettings> UserSettings => Set<UserSettings>();
    public DbSet<PlannedTimeBlock> PlannedTimeBlocks => Set<PlannedTimeBlock>();

    public PepinilloDbContext(DbContextOptions<PepinilloDbContext> options) : base(options)
    {
    }

    protected override void OnModelCreating(ModelBuilder modelBuilder)
    {
        base.OnModelCreating(modelBuilder);

        modelBuilder.Entity<FocusSession>(entity =>
        {
            entity.HasKey(e => e.Id);
            entity.Property(e => e.Mode).HasConversion<string>();
            entity.Property(e => e.JournalNote).HasMaxLength(4000);
        });

        modelBuilder.Entity<TaskItem>(entity =>
        {
            entity.HasKey(e => e.Id);
            entity.Property(e => e.Title).IsRequired();
            entity.Property(e => e.EnergyLevel).HasMaxLength(32);
            entity.Property(e => e.RecurrenceRule).HasMaxLength(128);
            entity.HasIndex(e => e.DueDate);
            entity.HasMany(e => e.SubTasks)
                  .WithOne()
                  .HasForeignKey(e => e.ParentTaskId)
                  .OnDelete(DeleteBehavior.Cascade);
        });

        modelBuilder.Entity<UserSettings>(entity =>
        {
            entity.HasKey(e => e.Id);
            entity.Property(e => e.SelectedTheme).HasMaxLength(64);
            entity.Property(e => e.PreferredLanguage).HasMaxLength(16);
            entity.Property(e => e.PreferredSoundscapeId).HasMaxLength(64);
            entity.Property(e => e.DeviceId).HasMaxLength(64);
            entity.Property(e => e.PreferredFocusMode).HasMaxLength(32);
            entity.Property(e => e.AppearanceMode).HasMaxLength(16);
            entity.Property(e => e.DefaultSection).HasMaxLength(16);
            // Column defaults for rows created before these settings existed.
            entity.Property(e => e.KeepScreenOn).HasDefaultValue(true).HasSentinel(true);
            entity.Property(e => e.PlayCompletionSound).HasDefaultValue(true).HasSentinel(true);
            entity.Property(e => e.ShowJournalAfterSession).HasDefaultValue(true).HasSentinel(true);
            entity.Property(e => e.CelebrateStreakRecords).HasDefaultValue(true).HasSentinel(true);
            entity.Property(e => e.DailyReminderMinutes).HasDefaultValue(9 * 60).HasSentinel(9 * 60);
            entity.Property(e => e.DefaultSection).HasDefaultValue("Focus");
            entity.Property(e => e.AppearanceMode).HasDefaultValue(string.Empty);
            entity.Property(e => e.QuickCaptureHotkey).HasMaxLength(64).HasDefaultValue("Ctrl+Alt+T");
            entity.Property(e => e.StopHotkey).HasMaxLength(64).HasDefaultValue("Ctrl+Alt+X");
            entity.Property(e => e.OpenWindowHotkey).HasMaxLength(64).HasDefaultValue("Ctrl+Alt+P");
        });

        modelBuilder.Entity<PlannedTimeBlock>(entity =>
        {
            entity.HasKey(e => e.Id);
            entity.Property(e => e.Title).IsRequired().HasMaxLength(256);
            entity.HasIndex(e => e.StartAtUtc);
            entity.HasIndex(e => e.TaskItemId);
        });
    }
}
