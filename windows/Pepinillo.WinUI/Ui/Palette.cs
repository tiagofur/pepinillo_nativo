using System;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Media;
using Pepinillo.Core.Models;
using Windows.UI;

namespace Pepinillo.WinUI;

/// <summary>
/// The only place that decides mode and phase colors. The brushes live in
/// DesignTokens.xaml; changing their color repaints every surface at once.
/// </summary>
public static class Palette
{
    private static AppPalette s_current = AppPalette.Classic;
    private static (FocusMode Mode, bool OnBreak, bool LongBreak) s_phase;

    /// <summary>Raised after a theme or phase change, for what draws by hand (ring, ambient, charts).</summary>
    public static event EventHandler? Changed;

    public static Color Phase { get; private set; } = ToColor(AppPalette.Classic.Pomodoro);

    public static void Use(AppPalette palette)
    {
        s_current = palette;
        Resource("PomodoroBrush").Color = ToColor(palette.Pomodoro);
        Resource("FlowtimeBrush").Color = ToColor(palette.Flowtime);
        Resource("TimeBlockBrush").Color = ToColor(palette.TimeBlock);
        Resource("StopwatchBrush").Color = ToColor(palette.Stopwatch);
        Resource("StreakBrush").Color = ToColor(palette.Streak);
        ApplyPhase();
    }

    public static void SetPhase(FocusMode mode, bool onBreak, bool longBreak)
    {
        if (s_phase == (mode, onBreak, longBreak))
            return;

        s_phase = (mode, onBreak, longBreak);
        ApplyPhase();
    }

    public static Color ColorFor(FocusMode mode) => ToColor(s_current.ColorFor(mode));

    public static SolidColorBrush Brush(FocusMode mode) => Resource(mode switch
    {
        FocusMode.Flowtime => "FlowtimeBrush",
        FocusMode.TimeBlocking => "TimeBlockBrush",
        FocusMode.Stopwatch => "StopwatchBrush",
        _ => "PomodoroBrush"
    });

    public static SolidColorBrush Energy(string energy) => Resource(energy switch
    {
        "deep" => "DeepEnergyBrush",
        "shallow" => "ShallowEnergyBrush",
        "admin" => "AdminEnergyBrush",
        _ => "ClearBrush"
    });

    public static SolidColorBrush Priority(int priority) => Resource(priority switch
    {
        3 => "DangerBrush",
        2 => "AdminEnergyBrush",
        1 => "ShallowEnergyBrush",
        _ => "ClearBrush"
    });

    public static SolidColorBrush Resource(string key) =>
        (SolidColorBrush)Application.Current.Resources[key];

    /// <summary>Same color with another opacity.</summary>
    public static Color Fade(Color color, double opacity) =>
        Color.FromArgb((byte)Math.Round(opacity * 255), color.R, color.G, color.B);

    public static Color ToColor(string hex)
    {
        var (r, g, b) = AppPalette.Parse(hex);
        return Color.FromArgb(255, r, g, b);
    }

    private static void ApplyPhase()
    {
        var color = ColorFor(s_phase.Mode);
        if (s_phase.OnBreak)
        {
            var (r, g, b) = AppPalette.BreakVariant((color.R, color.G, color.B), s_phase.LongBreak);
            color = Color.FromArgb(255, r, g, b);
        }

        Phase = color;
        Resource("PhaseBrush").Color = color;
        Resource("PhaseSoftBrush").Color = Fade(color, 0.14);
        Resource("OnPhaseBrush").Color = ReadableOn(color);
        Changed?.Invoke(null, EventArgs.Empty);
    }

    // White as on the Mac, unless the color is too light to read it.
    private static Color ReadableOn(Color color)
    {
        static double Linear(byte channel)
        {
            var c = channel / 255.0;
            return c <= 0.03928 ? c / 12.92 : Math.Pow((c + 0.055) / 1.055, 2.4);
        }

        var luminance = 0.2126 * Linear(color.R) + 0.7152 * Linear(color.G) + 0.0722 * Linear(color.B);
        return 1.05 / (luminance + 0.05) >= 3
            ? Color.FromArgb(255, 255, 255, 255)
            : Color.FromArgb(255, 24, 24, 27);
    }
}
