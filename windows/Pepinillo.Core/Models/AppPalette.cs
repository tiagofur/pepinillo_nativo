using System;

namespace Pepinillo.Core.Models;

/// <summary>
/// Mode colors per theme, as "#RRGGBB". Mirrors <c>AppTheme.swift</c> so the
/// Windows app paints the same palette as PepinilloMac.
/// </summary>
public sealed record AppPalette(
    string Name,
    string Pomodoro,
    string Flowtime,
    string TimeBlock,
    string Stopwatch,
    string Streak)
{
    public static readonly AppPalette Classic = new("Classic", "#E84D3D", "#3387EB", "#8F45DE", "#2EB870", "#FF991A");
    public static readonly AppPalette Forest = new("Forest", "#2E8C3B", "#21694A", "#578F33", "#85B54D", "#99C726");
    public static readonly AppPalette Ocean = new("Ocean", "#0082C9", "#0DABCC", "#1F5CB5", "#00BDD4", "#00CCF2");
    public static readonly AppPalette Sunset = new("Sunset", "#ED5C26", "#F5A11A", "#CC407A", "#F5C238", "#FFB31F");

    /// <summary>System / Light / Dark are the Classic palette with an appearance.</summary>
    public static AppPalette For(string? themeName) => AppThemeCatalog.Normalize(themeName) switch
    {
        "Forest" => Forest,
        "Ocean" => Ocean,
        "Sunset" => Sunset,
        _ => Classic
    };

    public string ColorFor(FocusMode mode) => mode switch
    {
        FocusMode.Flowtime => Flowtime,
        FocusMode.TimeBlocking => TimeBlock,
        FocusMode.Stopwatch => Stopwatch,
        _ => Pomodoro
    };

    /// <summary>
    /// Calmer break color: hue shifted, less saturated and lighter
    /// (<c>PhaseColors.swift</c>).
    /// </summary>
    public static (byte R, byte G, byte B) BreakVariant((byte R, byte G, byte B) color, bool isLong)
    {
        double r = color.R / 255.0, g = color.G / 255.0, b = color.B / 255.0;
        var max = Math.Max(r, Math.Max(g, b));
        var min = Math.Min(r, Math.Min(g, b));
        var delta = max - min;
        var l = (max + min) / 2;
        var s = delta == 0 ? 0 : delta / (1 - Math.Abs(2 * l - 1));
        double h = 0;
        if (delta > 0)
        {
            if (max == r) h = 60 * (((g - b) / delta + 6) % 6);
            else if (max == g) h = 60 * ((b - r) / delta + 2);
            else h = 60 * ((r - g) / delta + 4);
        }

        h = (h + (isLong ? 50 : 30)) % 360;
        s *= isLong ? 0.60 : 0.75;
        l = Math.Min(l + (isLong ? 0.20 : 0.15), 0.85);

        var c = (1 - Math.Abs(2 * l - 1)) * s;
        var x = c * (1 - Math.Abs(h / 60 % 2 - 1));
        var m = l - c / 2;
        var (r1, g1, b1) = (int)(h / 60) switch
        {
            0 => (c, x, 0.0),
            1 => (x, c, 0.0),
            2 => (0.0, c, x),
            3 => (0.0, x, c),
            4 => (x, 0.0, c),
            _ => (c, 0.0, x)
        };
        return (Channel(r1 + m), Channel(g1 + m), Channel(b1 + m));
    }

    public static (byte R, byte G, byte B) Parse(string hex)
    {
        var value = Convert.ToInt32(hex.TrimStart('#'), 16);
        return ((byte)(value >> 16), (byte)(value >> 8), (byte)value);
    }

    private static byte Channel(double value) => (byte)Math.Round(Math.Clamp(value, 0, 1) * 255);
}
