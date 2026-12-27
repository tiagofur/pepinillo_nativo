using Pepinillo.Core.Models;

namespace Pepinillo.WinUI;

/// <summary>Segoe Fluent Icons code points that depend on data.</summary>
public static class Glyphs
{
    public const string Play = "\uE768";
    public const string Pause = "\uE769";

    public static string Mode(FocusMode mode) => mode switch
    {
        FocusMode.Flowtime => "\uE9D9",
        FocusMode.TimeBlocking => "\uE787",
        FocusMode.Stopwatch => "\uE916",
        _ => "\uE823"
    };

    public static string Energy(string energy) => energy switch
    {
        "deep" => "\uEA80",
        "shallow" => "\uE8BD",
        "admin" => "\uE8B7",
        _ => string.Empty
    };

    public static string Priority(int priority) => priority switch
    {
        3 => "\uE74A",
        2 => "\uE738",
        1 => "\uE74B",
        _ => string.Empty
    };

    public static string Check(bool done) => done ? "\uE930" : "\uEA3A";
}
