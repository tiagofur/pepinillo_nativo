namespace Pepinillo.Core.Models;

/// <summary>Light or dark, apart from the color palette.</summary>
public static class ThemeAppearance
{
    /// <summary>System, Light or Dark. Rows from before the split carry it in the theme name.</summary>
    public static string Resolve(UserSettings settings)
    {
        if (settings.AppearanceMode is "System" or "Light" or "Dark")
            return settings.AppearanceMode;

        return AppThemeCatalog.Normalize(settings.SelectedTheme) is "Light" or "Dark"
            ? AppThemeCatalog.Normalize(settings.SelectedTheme)
            : "System";
    }
}
