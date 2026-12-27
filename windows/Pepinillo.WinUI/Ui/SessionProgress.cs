using Pepinillo.Core.Models;
using Pepinillo.Core.ViewModels;

namespace Pepinillo.WinUI;

/// <summary>How much of the ring to paint.</summary>
public static class SessionProgress
{
    private const double CountUpCycleSeconds = 3600;

    /// <summary>Countdowns start full and empty out; count-up modes fill an hour.</summary>
    public static double Remaining(FocusViewModel focus)
    {
        if (!focus.IsSessionActive)
            return 1;

        return CountsUp(focus)
            ? focus.ElapsedSeconds % CountUpCycleSeconds / CountUpCycleSeconds
            : 1 - focus.ProgressRatio;
    }

    public static bool CountsUp(FocusViewModel focus) =>
        !focus.IsOnBreak && focus.SelectedMode is (FocusMode.Stopwatch or FocusMode.Flowtime);
}
