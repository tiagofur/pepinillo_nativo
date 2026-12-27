namespace Pepinillo.Core.Models;

/// <summary>
/// Application and user preferences. Stored as a single SQLite row (Id = 1).
/// Schema note: column changes require a new EF migration under Pepinillo.Core/Migrations.
/// </summary>
public class UserSettings
{
    public int Id { get; set; } = 1;

    // Timer durations (minutes)
    public int PomodoroFocusMinutes { get; set; } = 25;
    public int ShortBreakMinutes { get; set; } = 5;
    public int LongBreakMinutes { get; set; } = 15;
    public int LongBreakInterval { get; set; } = 4;
    public int FlowtimeTargetMinutes { get; set; } = 30;
    public int TimeBlockingMinutes { get; set; } = 60;

    // Automation & behavior
    public bool AutoStartBreaks { get; set; }
    public bool AutoStartFocusSessions { get; set; }
    public bool EnableWindowsDoNotDisturbSync { get; set; } = true;
    public bool MinimizeToSystemTrayOnClose { get; set; } = true;
    /// <summary>When true, register to launch Pepinillo at Windows sign-in (StartupTask or Run key).</summary>
    public bool LaunchAtWindowsStartup { get; set; }

    // Notifications & audio
    public bool EnableToastNotifications { get; set; } = true;
    public bool EnableTickingSound { get; set; }
    public double TickingVolume { get; set; } = 0.5;
    public bool EnableSoundscapes { get; set; } = true;
    public double SoundscapesMasterVolume { get; set; } = 0.7;
    /// <summary>When true, preferred soundscape auto-plays when a focus work phase starts.</summary>
    public bool AutoPlaySoundscapeOnFocus { get; set; } = true;
    /// <summary>Catalog track id used for auto-play and last manual selection (default rain).</summary>
    public string? PreferredSoundscapeId { get; set; } = "rain";

    // Visual
    /// <summary>System, Dark, Light, Forest, Ocean, Sunset, OLEDBlack</summary>
    public string SelectedTheme { get; set; } = "System";
    public bool UseMicaBackdrop { get; set; } = true;
    public bool CompactMiniTimerAlwaysOnTop { get; set; } = true;

    /// <summary>Last mini-timer window X (device-independent pixels). Null = use system default.</summary>
    public int? MiniTimerX { get; set; }

    /// <summary>Last mini-timer window Y (device-independent pixels). Null = use system default.</summary>
    public int? MiniTimerY { get; set; }

    /// <summary>Last mini-timer width. Null = default 320.</summary>
    public int? MiniTimerWidth { get; set; }

    /// <summary>Last mini-timer height. Null = default 120.</summary>
    public int? MiniTimerHeight { get; set; }

    // Global hotkeys (rebindable in Settings; see HotkeyChordParser).
    // Win+Shift+S, M and P belong to Windows itself.
    public string PlayPauseHotkey { get; set; } = "Ctrl+Alt+F";
    public string SkipHotkey { get; set; } = "Ctrl+Alt+S";
    public string MiniTimerHotkey { get; set; } = "Ctrl+Alt+M";

    /// <summary>UI language preference: en, es, pt (BCP-47 short tags).</summary>
    public string PreferredLanguage { get; set; } = "en";

    /// <summary>
    /// Stable per-install device id sent as <c>X-Device-ID</c> on authenticated API calls.
    /// </summary>
    public string? DeviceId { get; set; }

    /// <summary>UTC timestamp of last successful cloud session sync (for lastSyncAt).</summary>
    public DateTime? LastSyncAtUtc { get; set; }

    /// <summary>
    /// ISO week Monday (UTC) for which <see cref="StreakProtectionUsesThisWeek"/> applies.
    /// Pepinillo+ / Everywhere: 1 streak skip per week.
    /// </summary>
    public DateTime? StreakProtectionWeekStartUtc { get; set; }

    /// <summary>Number of streak-protection skips consumed in the current ISO week (max 1).</summary>
    public int StreakProtectionUsesThisWeek { get; set; }

    /// <summary>
    /// When false, first-run onboarding is shown once at launch. Skip/Finish set this true.
    /// </summary>
    public bool HasCompletedOnboarding { get; set; }

    /// <summary>
    /// Preferred focus mode name (FocusMode enum: Pomodoro, Stopwatch, Flowtime, TimeBlocking).
    /// Chosen during onboarding; applied on Focus when idle and entitled.
    /// </summary>
    public string PreferredFocusMode { get; set; } = "Pomodoro";

    /// <summary>System, Light or Dark. Empty = derive it from <see cref="SelectedTheme"/> (rows from before the split).</summary>
    public string AppearanceMode { get; set; } = string.Empty;

    /// <summary>Section opened at launch: Focus, Plan or Dashboard.</summary>
    public string DefaultSection { get; set; } = "Focus";

    /// <summary>Focus stage without chips or stats.</summary>
    public bool ZenMode { get; set; }

    public bool KeepScreenOn { get; set; } = true;
    public bool PlayCompletionSound { get; set; } = true;
    public bool ShowJournalAfterSession { get; set; } = true;

    public bool DailyReminderEnabled { get; set; }
    /// <summary>Local time of the daily reminder, in minutes after midnight.</summary>
    public int DailyReminderMinutes { get; set; } = 9 * 60;
    /// <summary>Sundays at 18:00 local time.</summary>
    public bool WeeklyRecapEnabled { get; set; }

    public bool CelebrateStreakRecords { get; set; } = true;
    /// <summary>Last streak length celebrated, so a record is announced once.</summary>
    public int LastCelebratedStreak { get; set; }

    /// <summary>Opt-in: records which app is in front while a session runs. Local only.</summary>
    public bool UsageStatisticsEnabled { get; set; }

    public string QuickCaptureHotkey { get; set; } = "Ctrl+Alt+T";
    public string StopHotkey { get; set; } = "Ctrl+Alt+X";
    public string OpenWindowHotkey { get; set; } = "Ctrl+Alt+P";
}
