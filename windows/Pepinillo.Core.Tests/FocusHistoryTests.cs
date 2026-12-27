using Microsoft.EntityFrameworkCore;
using Pepinillo.Core.Data;
using Pepinillo.Core.Models;
using Pepinillo.Core.Services;
using Pepinillo.Core.Utilities;
using Pepinillo.Core.ViewModels;

namespace Pepinillo.Core.Tests;

/// <summary>What a session leaves behind, with the real services and an isolated database.</summary>
public sealed class FocusHistoryTests : IDisposable
{
    private static readonly TimeSpan Kept = TimeSpan.FromHours(12);

    private readonly PepinilloDbContext _db = new(new DbContextOptionsBuilder<PepinilloDbContext>()
        .UseInMemoryDatabase(Guid.NewGuid().ToString()).Options);
    private readonly ManualClock _clock = new();
    private readonly FocusEngineService _engine;
    private readonly EntitlementService _plan = new(new StoreCommerceService(null!));
    private readonly SettingsService _settings;
    private readonly FocusSessionService _sessions;
    private readonly TaskService _tasks;
    private readonly FocusViewModel _vm;

    public FocusHistoryTests()
    {
        // Streaks compare against today.
        _clock.Advance(DateTimeOffset.UtcNow - _clock.GetUtcNow());
        _engine = new FocusEngineService(_clock);
        _settings = new SettingsService(_db);
        _sessions = new FocusSessionService(_db);
        _tasks = new TaskService(_db, _plan);
        _vm = new FocusViewModel(
            _engine, _settings, _sessions, _tasks, new NotificationService(), new FocusAssistService(), entitlements: _plan);
    }

    public void Dispose()
    {
        _engine.Dispose();
        _db.Dispose();
    }

    private static FocusEngineSnapshot Interrupted(FocusMode mode, int elapsed, DateTime savedAt, Guid? task = null) => new(
        mode, false, false, 1500, 1500, elapsed, 0, task, Guid.NewGuid(), savedAt.AddSeconds(-elapsed), savedAt);

    private void Work(int seconds)
    {
        _vm.StartSessionCommand.Execute(null);
        _clock.Advance(TimeSpan.FromSeconds(seconds));
        _engine.Poll();
    }

    [Fact]
    public async Task StreakRecord_BeforeTheFocusPageOpens_KeepsEverySetting()
    {
        var settings = await _settings.GetSettingsAsync();
        settings.PreferredLanguage = "pt";
        settings.PomodoroFocusMinutes = 50;
        await _settings.SaveSettingsAsync(settings);
        var yesterday = LocalDay.StartUtc(LocalDay.Today.AddDays(-1)).AddHours(12);
        await _sessions.SaveSessionAsync(new FocusSession { ElapsedSeconds = 1500, IsCompleted = true, StartedAt = yesterday, CompletedAt = yesterday });
        var record = 0;
        _vm.StreakRecordReached += (_, days) => record = days;

        // InitializeAsync never runs: the app opened in another section.
        Work(120);
        _vm.StopSessionCommand.Execute(null);

        var stored = await _db.UserSettings.AsNoTracking().SingleAsync();
        Assert.Equal(2, record);
        Assert.Equal(2, stored.LastCelebratedStreak);
        Assert.Equal("pt", stored.PreferredLanguage);
        Assert.Equal(50, stored.PomodoroFocusMinutes);
    }

    [Fact]
    public async Task AdjustDuration_BeforeTheFocusPageOpens_KeepsEverySetting()
    {
        var settings = await _settings.GetSettingsAsync();
        settings.PreferredLanguage = "es";
        settings.PomodoroFocusMinutes = 50;
        await _settings.SaveSettingsAsync(settings);

        await _vm.AdjustDurationCommand.ExecuteAsync(5);

        var stored = await _db.UserSettings.AsNoTracking().SingleAsync();
        Assert.Equal(55, stored.PomodoroFocusMinutes);
        Assert.Equal("es", stored.PreferredLanguage);
    }

    [Fact]
    public async Task Record_IsAnnouncedAfterTheReflection()
    {
        await _settings.GetSettingsAsync();
        var yesterday = LocalDay.StartUtc(LocalDay.Today.AddDays(-1)).AddHours(12);
        await _sessions.SaveSessionAsync(new FocusSession { ElapsedSeconds = 1500, IsCompleted = true, StartedAt = yesterday, CompletedAt = yesterday });
        var reflectionWasReady = false;
        _vm.StreakRecordReached += (_, _) => reflectionWasReady = _vm.ShowJournalPanel;

        Work(120);
        _vm.StopSessionCommand.Execute(null);

        Assert.True(reflectionWasReady);
    }

    [Fact]
    public async Task Reflection_GoesToTheSessionItWasAskedFor()
    {
        await _settings.GetSettingsAsync();
        Work(120);
        _vm.StopSessionCommand.Execute(null);
        var first = _vm.PendingJournalSession!;
        Work(180);
        _vm.StopSessionCommand.Execute(null);
        var second = _vm.PendingJournalSession!;

        await _vm.AnswerJournalAsync(first, "About the first", 4);

        Assert.NotEqual(first.Id, second.Id);
        Assert.Equal("About the first", (await _db.FocusSessions.FindAsync(first.Id))!.JournalNote);
        Assert.Null((await _db.FocusSessions.FindAsync(second.Id))!.JournalNote);
        Assert.Same(second, _vm.PendingJournalSession);
        Assert.True(_vm.ShowJournalPanel);
    }

    [Fact]
    public async Task Restart_BringsBackAPaidMode_AfterThePlanEnded()
    {
        var now = DateTime.UtcNow;

        Assert.True(await _vm.RestoreAsync(Interrupted(FocusMode.Flowtime, 900, now), Kept, now));
        Assert.Equal(FocusMode.Flowtime, _vm.SelectedMode);
        Assert.Equal(SessionState.Paused, _vm.CurrentState);

        _vm.TogglePlayPause();
        Assert.Equal(SessionState.Running, _vm.CurrentState);
    }

    [Fact]
    public async Task Restart_TooLate_SavesTheTimeOnce()
    {
        var task = await _tasks.CreateTaskAsync("Informe");
        var savedAt = DateTime.UtcNow.AddHours(-20);
        var snapshot = Interrupted(FocusMode.Pomodoro, 900, savedAt, task.Id);

        Assert.False(await _vm.RestoreAsync(snapshot, Kept));
        Assert.False(await _vm.RestoreAsync(snapshot, Kept));

        var session = Assert.Single(await _db.FocusSessions.ToListAsync());
        Assert.Equal((snapshot.SessionId, 900, savedAt), (session.Id, session.ElapsedSeconds, session.CompletedAt));
        Assert.True(session.IsCompleted);
        Assert.Equal(15, task.CompletedMinutes);
        Assert.Equal(SessionState.Idle, _vm.CurrentState);
    }

    [Fact]
    public async Task Restart_WithADeletedTask_GoesOnWithoutIt()
    {
        var now = DateTime.UtcNow;

        Assert.True(await _vm.RestoreAsync(Interrupted(FocusMode.Pomodoro, 60, now, Guid.NewGuid()), Kept, now));

        Assert.Null(_vm.LinkedTaskId);
        Assert.Null(_engine.LinkedTaskId);
    }

    [Fact]
    public async Task CompletingTheTask_CreditsThisSession_ButNotTheNext()
    {
        var task = await _tasks.CreateTaskAsync("Informe");
        await _vm.LinkTaskCommand.ExecuteAsync(task);
        Work(600);

        await _vm.CompleteLinkedTaskCommand.ExecuteAsync(null);
        _vm.StopSessionCommand.Execute(null);
        Work(600);
        _vm.StopSessionCommand.Execute(null);

        var sessions = await _db.FocusSessions.OrderBy(s => s.StartedAt).ToListAsync();
        Assert.Equal(new Guid?[] { task.Id, null }, sessions.Select(s => s.TaskItemId));
        Assert.Equal(10, task.CompletedMinutes);
    }

    [Fact]
    public async Task WelcomeGuide_ModeIsUsedAfterTheFirstLoad()
    {
        await _vm.InitializeAsync();
        var guide = new OnboardingViewModel(_settings);
        guide.SelectModeCommand.Execute("Stopwatch");
        await guide.SkipCommand.ExecuteAsync(null);

        _vm.UsePreferredMode();
        await _vm.InitializeAsync();
        Assert.Equal(FocusMode.Stopwatch, _vm.SelectedMode);

        var replay = new OnboardingViewModel(_settings);
        replay.ResetWizard();
        await replay.ApplySettingsAsync();
        Assert.Equal(FocusMode.Stopwatch, replay.SelectedDefaultMode);
    }
}
