using Pepinillo.Core.Models;
using Pepinillo.Core.ViewModels;

namespace Pepinillo.WinUI;

/// <summary>Name of the current phase: "Focus 2/4", "Long break", "Paused".</summary>
public static class PhaseLabel
{
    public static string For(FocusViewModel focus) => focus.CurrentState switch
    {
        SessionState.Paused => Loc.T("Focus.Paused"),
        _ when focus.IsOnBreak => Loc.T(focus.IsLongBreak ? "Focus.LongBreak" : "Focus.ShortBreak"),
        SessionState.Running when focus.SelectedMode == FocusMode.Pomodoro =>
            Loc.F("Focus.WorkNumbered", focus.CyclePosition % focus.CycleLength + 1, focus.CycleLength),
        _ => focus.StatusLabel
    };
}
