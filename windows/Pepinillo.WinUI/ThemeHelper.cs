using System;
using Microsoft.UI.Composition.SystemBackdrops;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;
using Pepinillo.Core.Models;

namespace Pepinillo.WinUI;

/// <summary>Applies light/dark, palette and backdrop to the app windows.</summary>
public static class ThemeHelper
{
    public static ElementTheme CurrentTheme { get; private set; } = ElementTheme.Default;

    /// <summary>Raised after light/dark changes, so secondary windows follow.</summary>
    public static event EventHandler? ThemeChanged;

    public static void Apply(UserSettings settings, Window? main)
    {
        CurrentTheme = ThemeAppearance.Resolve(settings) switch
        {
            "Light" => ElementTheme.Light,
            "Dark" => ElementTheme.Dark,
            _ => ElementTheme.Default
        };
        Palette.Use(AppPalette.For(settings.SelectedTheme));
        if (main != null)
        {
            Apply(main);
            ApplyMica(main, settings.UseMicaBackdrop);
        }

        ThemeChanged?.Invoke(null, EventArgs.Empty);
    }

    /// <summary>Gives a window the current light/dark theme.</summary>
    public static void Apply(Window window)
    {
        if (window.Content is not FrameworkElement root)
            return;

        root.RequestedTheme = CurrentTheme;
        if (window.AppWindow?.TitleBar is { } bar && window.ExtendsContentIntoTitleBar)
        {
            var dark = root.ActualTheme == ElementTheme.Dark;
            bar.ButtonForegroundColor = dark ? Microsoft.UI.Colors.White : Microsoft.UI.Colors.Black;
            bar.ButtonHoverForegroundColor = bar.ButtonForegroundColor;
            bar.ButtonBackgroundColor = Microsoft.UI.Colors.Transparent;
            bar.ButtonInactiveBackgroundColor = Microsoft.UI.Colors.Transparent;
        }
    }

    /// <summary>
    /// A theme brush for elements built in code. Application.Resources resolves
    /// for the app theme, so the element's own theme picks the dictionary.
    /// </summary>
    public static Brush Brush(FrameworkElement element, string key)
    {
        var theme = element.ActualTheme == ElementTheme.Dark ? "Default" : "Light";
        return Find(Application.Current.Resources, theme, key)
            ?? (Brush)Application.Current.Resources[key];
    }

    private static Brush? Find(ResourceDictionary dictionary, string theme, string key)
    {
        if (dictionary.ThemeDictionaries.TryGetValue(theme, out var themed)
            && themed is ResourceDictionary values
            && values.TryGetValue(key, out var value)
            && value is Brush brush)
            return brush;

        for (var i = dictionary.MergedDictionaries.Count - 1; i >= 0; i--)
        {
            if (Find(dictionary.MergedDictionaries[i], theme, key) is { } found)
                return found;
        }

        return null;
    }

    private static void ApplyMica(Window window, bool enabled)
    {
        var useMica = enabled && MicaController.IsSupported();
        window.SystemBackdrop = useMica ? new MicaBackdrop() : null;
        if (window.Content is Panel root)
        {
            // Without a backdrop the window needs its own solid surface.
            if (useMica)
                root.Background = null;
            else
                root.Background = Brush(root, "SolidBackgroundFillColorBaseBrush");
        }
    }
}
