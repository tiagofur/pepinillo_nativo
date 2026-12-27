using Pepinillo.Core.Models;
using Pepinillo.Core.Services;

namespace Pepinillo.Core.Tests;

/// <summary>Time rules checked with a clock the test moves, without waiting.</summary>
public class FocusEngineClockTests
{
    private readonly ManualClock _clock = new();

    private FocusEngineService Engine(bool autoBreak = false, bool autoFocus = false)
    {
        var engine = new FocusEngineService(_clock);
        engine.ApplyBreakSettings(300, 900, 4, autoBreak, autoFocus);
        return engine;
    }

    private void Advance(FocusEngineService engine, int seconds)
    {
        _clock.Advance(TimeSpan.FromSeconds(seconds));
        engine.Poll();
    }

    [Fact]
    public void LateTick_CountsRealTime()
    {
        using var engine = Engine();
        engine.ConfigureSession(FocusMode.Pomodoro, 1500);
        engine.Start();

        Advance(engine, 600);

        Assert.Equal(600, engine.ElapsedSeconds);
        Assert.Equal(900, engine.RemainingSeconds);
    }

    [Fact]
    public void PausedTime_DoesNotCount()
    {
        using var engine = Engine();
        engine.ConfigureSession(FocusMode.Stopwatch);
        engine.Start();
        Advance(engine, 60);
        engine.Pause();
        Advance(engine, 3600);
        Assert.Equal(60, engine.ElapsedSeconds);

        engine.Resume();
        Advance(engine, 30);
        Assert.Equal(90, engine.ElapsedSeconds);
    }

    [Fact]
    public void SleepingPastTheEnd_SavesOnlyTheTarget_AndTheRealEndTime()
    {
        using var engine = Engine();
        FocusSession? saved = null;
        engine.SessionCompleted += (_, s) => saved = s;
        engine.ConfigureSession(FocusMode.Pomodoro, 1500);
        engine.Start();
        var start = _clock.GetUtcNow().UtcDateTime;

        Advance(engine, 8 * 3600);

        Assert.Equal(1500, saved!.ElapsedSeconds);
        Assert.Equal(start.AddSeconds(1500), saved.CompletedAt);
        Assert.Equal(SessionState.Break, engine.CurrentState);
    }

    [Fact]
    public void BreakWithoutAutoStart_WaitsForTheUser()
    {
        using var engine = Engine();
        engine.ConfigureSession(FocusMode.Pomodoro, 60);
        engine.Start();
        Advance(engine, 60);

        Advance(engine, 120);
        Assert.False(engine.IsTicking);
        Assert.Equal(300, engine.RemainingSeconds);

        engine.Pause();
        Assert.Equal(SessionState.Break, engine.CurrentState);

        engine.Start();
        Advance(engine, 100);
        Assert.Equal(200, engine.RemainingSeconds);
    }

    [Fact]
    public void FourthPomodoro_GetsTheLongBreak()
    {
        using var engine = Engine(autoBreak: true, autoFocus: true);
        engine.ConfigureSession(FocusMode.Pomodoro, 60);
        engine.Start();
        for (var i = 0; i < 3; i++)
        {
            Advance(engine, 60);
            Assert.False(engine.IsLongBreak);
            Advance(engine, 300);
            Assert.Equal(SessionState.Running, engine.CurrentState);
        }

        Advance(engine, 60);
        Assert.True(engine.IsLongBreak);
        Assert.Equal(900, engine.TargetDurationSeconds);
    }

    [Theory]
    [InlineData(10, 5)]
    [InlineData(25, 8)]
    [InlineData(50, 10)]
    [InlineData(90, 15)]
    public void FlowtimeBreak_GrowsWithTheStretch(int minutes, int breakMinutes)
    {
        using var engine = Engine();
        FocusSession? saved = null;
        engine.SessionCompleted += (_, s) => saved = s;
        engine.ConfigureSession(FocusMode.Flowtime, 1800);
        engine.Start();
        Advance(engine, minutes * 60);

        engine.TakeBreak();

        Assert.Equal(minutes * 60, saved!.ElapsedSeconds);
        Assert.True(engine.IsOnBreak);
        Assert.True(engine.IsTicking);
        Assert.Equal(breakMinutes * 60, engine.TargetDurationSeconds);

        Advance(engine, breakMinutes * 60);
        Assert.Equal(SessionState.Idle, engine.CurrentState);
        Assert.Equal(1800, engine.TargetDurationSeconds);
    }

    [Fact]
    public void Snapshot_RestoresAsPaused_WithTheSameSession()
    {
        var task = Guid.NewGuid();
        using var engine = Engine();
        engine.ConfigureSession(FocusMode.Pomodoro, 1500, task);
        engine.Start();
        Advance(engine, 400);
        var snapshot = engine.CaptureSnapshot()!;

        using var next = Engine();
        Assert.True(next.Restore(snapshot));
        Assert.Equal(SessionState.Paused, next.CurrentState);
        Assert.Equal(1100, next.RemainingSeconds);
        FocusSession? saved = null;
        next.SessionCompleted += (_, s) => saved = s;
        next.Resume();
        Advance(next, 1100);

        Assert.Equal(snapshot.SessionId, saved!.Id);
        Assert.Equal(task, saved.TaskItemId);
        Assert.Equal(1500, saved.ElapsedSeconds);
        Assert.Null(Engine().CaptureSnapshot());
    }

    [Fact]
    public void TickQueuedBeforeStop_IsIgnored()
    {
        using var engine = Engine();
        engine.ConfigureSession(FocusMode.Pomodoro, 1500);
        engine.Start();
        Advance(engine, 5);
        engine.Stop();

        Advance(engine, 5);

        Assert.Equal(0, engine.ElapsedSeconds);
        Assert.Equal(SessionState.Idle, engine.CurrentState);
    }

    private sealed class ManualClock : TimeProvider
    {
        private DateTimeOffset _now = new(2026, 8, 4, 15, 0, 0, TimeSpan.Zero);

        public override long TimestampFrequency => TimeSpan.TicksPerSecond;
        public override long GetTimestamp() => _now.UtcTicks;
        public override DateTimeOffset GetUtcNow() => _now;
        public void Advance(TimeSpan by) => _now += by;
    }
}
