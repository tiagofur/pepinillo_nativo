using System;

namespace Pepinillo.Core.Models;

/// <summary>Everything needed to resume a phase after the app was closed or crashed.</summary>
public sealed record FocusEngineSnapshot(
    FocusMode Mode,
    bool IsOnBreak,
    bool IsLongBreak,
    int TargetDurationSeconds,
    int WorkDurationSeconds,
    int ElapsedSeconds,
    int CompletedFocusCount,
    Guid? LinkedTaskId,
    Guid SessionId,
    DateTime StartedAt,
    DateTime SavedAtUtc);
