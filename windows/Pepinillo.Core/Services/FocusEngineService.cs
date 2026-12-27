using System;
using System.Threading;
using System.Timers;
using Pepinillo.Core.Models;

namespace Pepinillo.Core.Services;

/// <summary>
/// Local focus timer engine.
/// <list type="bullet">
/// <item>Pomodoro: work → break; Stop mid-work saves partial session.</item>
/// <item>Stopwatch: count-up; Stop completes session.</item>
/// <item>Flowtime: soft target, keeps running past it; Stop or TakeBreak completes.</item>
/// <item>Time Blocking: hard target, completes at duration (no auto-break).</item>
/// </list>
/// Elapsed time comes from a monotonic clock, not from counting ticks, so late
/// ticks and a sleeping PC do not lose time. Session persistence is the
/// caller's responsibility via <see cref="SessionCompleted"/>.
/// </summary>
public class FocusEngineService : IFocusEngineService, IDisposable
{
    private const double PollMilliseconds = 250;

    private readonly TimeProvider _clock;
    private readonly System.Timers.Timer _timer;
    private readonly object _gate = new();
    private SynchronizationContext? _context;
    private SessionState _currentState = SessionState.Idle;
    private bool _inBreak;
    private bool _ticking;
    private long _anchor;
    private TimeSpan _accumulated;
    private int _shortBreakSeconds = 300;
    private int _longBreakSeconds = 900;
    private int _longBreakInterval = 4;
    private bool _autoStartBreaks;
    private bool _autoStartFocus;
    private int _workDurationSeconds = 1500;

    public event EventHandler<SessionState>? StateChanged;
    public event EventHandler<int>? Tick;
    public event EventHandler<FocusSession>? SessionCompleted;

    public SessionState CurrentState
    {
        get => _currentState;
        private set
        {
            if (_currentState != value)
            {
                _currentState = value;
                StateChanged?.Invoke(this, _currentState);
            }
        }
    }

    public FocusMode CurrentMode { get; private set; } = FocusMode.Pomodoro;
    public int TargetDurationSeconds { get; private set; } = 1500;
    public int ElapsedSeconds { get; private set; }
    public int RemainingSeconds => Math.Max(0, TargetDurationSeconds - ElapsedSeconds);
    public FocusSession? CurrentSession { get; private set; }
    public bool IsOnBreak => _inBreak;
    public bool IsLongBreak { get; private set; }
    public bool IsTicking => _ticking;
    public int CompletedFocusCount { get; private set; }
    public Guid? LinkedTaskId { get; private set; }

    public FocusEngineService()
        : this(TimeProvider.System)
    {
    }

    public FocusEngineService(TimeProvider clock)
    {
        _clock = clock;
        _timer = new System.Timers.Timer(PollMilliseconds) { AutoReset = true };
        _timer.Elapsed += OnTimerElapsed;
    }

    public void AttachSynchronizationContext(SynchronizationContext context) => _context = context;

    public void ApplyBreakSettings(
        int shortBreakSeconds,
        int longBreakSeconds,
        int longBreakInterval,
        bool autoStartBreaks,
        bool autoStartFocus)
    {
        _shortBreakSeconds = Math.Max(1, shortBreakSeconds);
        _longBreakSeconds = Math.Max(1, longBreakSeconds);
        _longBreakInterval = Math.Max(1, longBreakInterval);
        _autoStartBreaks = autoStartBreaks;
        _autoStartFocus = autoStartFocus;
    }

    public void ConfigureSession(FocusMode mode, int durationSeconds = 1500, Guid? taskId = null)
    {
        lock (_gate)
        {
            if (CurrentState is SessionState.Running or SessionState.Break)
                StopInternal(cancel: true);

            CurrentMode = mode;
            _workDurationSeconds = mode == FocusMode.Stopwatch ? 0 : Math.Max(0, durationSeconds);
            TargetDurationSeconds = _workDurationSeconds;
            ResetClock();
            LinkedTaskId = taskId;
            _inBreak = false;
            IsLongBreak = false;
            CurrentSession = NewSession();
            CurrentState = SessionState.Idle;
        }
    }

    public void UnlinkTask()
    {
        lock (_gate)
            LinkedTaskId = null;
    }

    public void Start()
    {
        lock (_gate)
        {
            if (CurrentState == SessionState.Paused)
            {
                Resume();
                return;
            }

            if (CurrentState == SessionState.Break && _inBreak)
            {
                // A break that waited for the user keeps its state, so listeners
                // need a tick to learn that time runs again.
                if (_ticking)
                    return;
                StartClock();
                Tick?.Invoke(this, ElapsedSeconds);
                return;
            }

            if (CurrentState is SessionState.Idle or SessionState.Completed)
                BeginWork();
        }
    }

    public void Pause()
    {
        lock (_gate)
        {
            if (CurrentState is not (SessionState.Running or SessionState.Break) || !_ticking)
                return;

            StopClock();
            CurrentState = SessionState.Paused;
        }
    }

    public void Resume()
    {
        lock (_gate)
        {
            if (CurrentState != SessionState.Paused)
                return;

            StartClock();
            CurrentState = _inBreak ? SessionState.Break : SessionState.Running;
        }
    }

    public void Stop()
    {
        lock (_gate)
            StopInternal(cancel: false);
    }

    public void SkipBreak()
    {
        lock (_gate)
        {
            if (_inBreak)
                FinishBreak();
        }
    }

    public void TakeBreak()
    {
        lock (_gate)
        {
            if (CurrentMode != FocusMode.Flowtime || _inBreak
                || CurrentState is not (SessionState.Running or SessionState.Paused))
                return;

            StopClock();
            var worked = ElapsedSeconds;
            if (worked > 0)
            {
                CompleteCurrentWorkSession();
                CompletedFocusCount++;
            }

            EnterBreakPhase(FlowtimeBreakSeconds(worked), isLong: false, autoStart: true);
        }
    }

    /// <summary>Flowtime rule: the longer the stretch, the longer the rest.</summary>
    public static int FlowtimeBreakSeconds(int workedSeconds) => (workedSeconds / 60) switch
    {
        < 25 => 5 * 60,
        < 50 => 8 * 60,
        < 90 => 10 * 60,
        _ => 15 * 60
    };

    public FocusEngineSnapshot? CaptureSnapshot()
    {
        lock (_gate)
        {
            if (CurrentState is SessionState.Idle or SessionState.Completed)
                return null;

            return new FocusEngineSnapshot(
                CurrentMode,
                _inBreak,
                IsLongBreak,
                TargetDurationSeconds,
                _workDurationSeconds,
                ElapsedSeconds,
                CompletedFocusCount,
                LinkedTaskId,
                CurrentSession?.Id ?? Guid.NewGuid(),
                CurrentSession?.StartedAt ?? UtcNow,
                UtcNow);
        }
    }

    public bool Restore(FocusEngineSnapshot snapshot)
    {
        lock (_gate)
        {
            if (CurrentState != SessionState.Idle || snapshot.ElapsedSeconds < 0)
                return false;

            CurrentMode = snapshot.Mode;
            LinkedTaskId = snapshot.LinkedTaskId;
            CompletedFocusCount = snapshot.CompletedFocusCount;
            _workDurationSeconds = snapshot.WorkDurationSeconds;
            TargetDurationSeconds = snapshot.TargetDurationSeconds;
            _inBreak = snapshot.IsOnBreak;
            IsLongBreak = snapshot.IsLongBreak;
            _accumulated = TimeSpan.FromSeconds(snapshot.ElapsedSeconds);
            ElapsedSeconds = snapshot.ElapsedSeconds;
            CurrentSession = null;
            if (!_inBreak)
            {
                CurrentSession = NewSession();
                CurrentSession.Id = snapshot.SessionId;
                CurrentSession.StartedAt = snapshot.StartedAt;
            }

            CurrentState = SessionState.Paused;
            return true;
        }
    }

    private DateTime UtcNow => _clock.GetUtcNow().UtcDateTime;

    private void BeginWork()
    {
        _inBreak = false;
        IsLongBreak = false;
        TargetDurationSeconds = _workDurationSeconds;
        ResetClock();
        CurrentSession ??= NewSession();
        CurrentSession.StartedAt = UtcNow;
        CurrentSession.Mode = CurrentMode;
        CurrentSession.TargetDurationSeconds = TargetDurationSeconds;
        CurrentSession.TaskItemId = LinkedTaskId;
        StartClock();
        CurrentState = SessionState.Running;
    }

    private void StopInternal(bool cancel)
    {
        StopClock();

        // User Stop with progress saves the work in every mode (incl. partial Pomodoro).
        // Cancel (mode switch / reconfigure) discards without SessionCompleted.
        if (!cancel && !_inBreak && ElapsedSeconds > 0)
            CompleteCurrentWorkSession();

        ResetClock();
        _inBreak = false;
        IsLongBreak = false;
        CurrentSession = null;
        TargetDurationSeconds = _workDurationSeconds;
        CurrentState = SessionState.Idle;
    }

    private void OnTimerElapsed(object? sender, ElapsedEventArgs e)
    {
        if (_context is { } context)
            context.Post(_ => Poll(), null);
        else
            Poll();
    }

    /// <summary>Reads the clock and advances the phase. Queued polls that arrive after a pause or stop do nothing.</summary>
    internal void Poll()
    {
        lock (_gate)
        {
            if (!_ticking)
                return;

            var elapsed = (int)Measured().TotalSeconds;
            var hasHardTarget = _inBreak || CurrentMode is FocusMode.Pomodoro or FocusMode.TimeBlocking;
            if (hasHardTarget)
                elapsed = Math.Min(elapsed, TargetDurationSeconds);

            if (elapsed == ElapsedSeconds)
                return;

            ElapsedSeconds = elapsed;
            Tick?.Invoke(this, elapsed);

            // A Tick listener may have stopped or paused the engine.
            if (!_ticking || !hasHardTarget || ElapsedSeconds < TargetDurationSeconds)
                return;

            if (_inBreak)
            {
                FinishBreak();
                return;
            }

            StopClock();
            CompleteWorkPhase();
        }
    }

    private void CompleteWorkPhase()
    {
        CompleteCurrentWorkSession();
        CompletedFocusCount++;

        // Only Pomodoro enters an automatic break cycle.
        if (CurrentMode == FocusMode.Pomodoro)
        {
            var isLong = CompletedFocusCount % _longBreakInterval == 0;
            EnterBreakPhase(isLong ? _longBreakSeconds : _shortBreakSeconds, isLong, _autoStartBreaks);
            return;
        }

        CurrentSession = null;
        ResetClock();
        CurrentState = SessionState.Completed;
    }

    private void CompleteCurrentWorkSession()
    {
        if (CurrentSession == null)
            return;

        // The PC may have slept past the end: the session ended when its time ran out.
        var overshoot = _accumulated - TimeSpan.FromSeconds(ElapsedSeconds);
        CurrentSession.ElapsedSeconds = ElapsedSeconds;
        CurrentSession.CompletedAt = UtcNow - (overshoot > TimeSpan.FromSeconds(1) ? overshoot : TimeSpan.Zero);
        CurrentSession.IsCompleted = true;
        SessionCompleted?.Invoke(this, CurrentSession);
    }

    private void EnterBreakPhase(int seconds, bool isLong, bool autoStart)
    {
        _inBreak = true;
        IsLongBreak = isLong;
        CurrentSession = null;
        ResetClock();
        TargetDurationSeconds = seconds;
        if (autoStart)
            StartClock();
        CurrentState = SessionState.Break;
    }

    private void FinishBreak()
    {
        StopClock();
        ResetClock();
        _inBreak = false;
        IsLongBreak = false;
        TargetDurationSeconds = _workDurationSeconds;
        CurrentSession = NewSession();

        // Auto-start next focus only for the Pomodoro cycle.
        if (_autoStartFocus && CurrentMode == FocusMode.Pomodoro)
            BeginWork();
        else
            CurrentState = SessionState.Idle;
    }

    private FocusSession NewSession() => new()
    {
        Mode = CurrentMode,
        TargetDurationSeconds = TargetDurationSeconds,
        TaskItemId = LinkedTaskId,
        StartedAt = UtcNow
    };

    private TimeSpan Measured() =>
        _ticking ? _accumulated + _clock.GetElapsedTime(_anchor) : _accumulated;

    private void StartClock()
    {
        _anchor = _clock.GetTimestamp();
        _ticking = true;
        _timer.Start();
    }

    private void StopClock()
    {
        _accumulated = Measured();
        _ticking = false;
        _timer.Stop();
    }

    private void ResetClock()
    {
        _accumulated = TimeSpan.Zero;
        ElapsedSeconds = 0;
    }

    public void Dispose()
    {
        _timer.Stop();
        _timer.Dispose();
    }
}
