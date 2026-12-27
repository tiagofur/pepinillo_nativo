using System;
using Pepinillo.Core.Models;

namespace Pepinillo.Core.Services;

public interface IFocusEngineService
{
    event EventHandler<SessionState>? StateChanged;
    event EventHandler<int>? Tick;
    event EventHandler<FocusSession>? SessionCompleted;

    SessionState CurrentState { get; }
    FocusMode CurrentMode { get; }
    int TargetDurationSeconds { get; }
    int ElapsedSeconds { get; }
    int RemainingSeconds { get; }
    FocusSession? CurrentSession { get; }
    bool IsOnBreak { get; }
    int CompletedFocusCount { get; }
    Guid? LinkedTaskId { get; }

    /// <summary>True while time advances. A phase that waits for the user (paused, or a break without auto-start) is not ticking.</summary>
    bool IsTicking { get; }

    /// <summary>True when the current break is the long one of the cycle.</summary>
    bool IsLongBreak { get; }

    /// <summary>
    /// Delivers every event on the given context (the UI thread). Without one,
    /// events arrive on the timer thread.
    /// </summary>
    void AttachSynchronizationContext(System.Threading.SynchronizationContext context);

    void ApplyBreakSettings(int shortBreakSeconds, int longBreakSeconds, int longBreakInterval, bool autoStartBreaks, bool autoStartFocus);
    void ConfigureSession(FocusMode mode, int durationSeconds = 1500, Guid? taskId = null);

    /// <summary>The phase in progress keeps its task; the next one starts without it.</summary>
    void UnlinkTask();
    void Start();
    void Pause();
    void Resume();
    void Stop();
    void SkipBreak();

    /// <summary>Flowtime only: saves the session and starts a break sized to the time worked.</summary>
    void TakeBreak();

    /// <summary>State to resume after a restart, or null when there is nothing in progress.</summary>
    FocusEngineSnapshot? CaptureSnapshot();

    /// <summary>Restores an unfinished phase as paused. Ignored unless the engine is idle.</summary>
    bool Restore(FocusEngineSnapshot snapshot);
}
