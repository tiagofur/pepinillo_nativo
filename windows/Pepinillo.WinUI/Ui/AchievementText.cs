namespace Pepinillo.WinUI;

public static class AchievementText
{
    public static string Glyph(bool unlocked) => unlocked ? "\uE735" : "\uE734";

    public static double Opacity(bool unlocked) => unlocked ? 1 : 0.7;
}
