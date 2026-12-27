using Microsoft.Extensions.DependencyInjection;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Pepinillo.Core.Services;
using Pepinillo.WinUI.Controls;

namespace Pepinillo.WinUI.Views;

/// <summary>Shortcuts, common questions and legal links.</summary>
public sealed partial class HelpPage : Page
{
    private static readonly (string Key, string Chord)[] InAppShortcuts =
    {
        ("Help.StartPause", "Ctrl+Enter"),
        ("Focus.Stop", "Ctrl+."),
        ("Focus.LinkTaskShort", "Ctrl+K"),
        ("Focus.Zen", "F11"),
        ("Help.NewTask", "Ctrl+N"),
        ("Plan.Search", "Ctrl+F"),
        ("Plan.Complete", "Space"),
        ("Common.Delete", "Del"),
        ("Help.Sections", "Ctrl+1…5"),
        ("Nav.Settings", "Ctrl+,")
    };

    private static readonly string[] Faq = { "Modes", "Data", "Dates", "Break", "Tray" };

    public HelpPage()
    {
        InitializeComponent();
        foreach (var (key, chord) in InAppShortcuts)
            InApp.Children.Add(Line(Loc.T(key), chord));
        foreach (var topic in Faq)
        {
            Questions.Children.Add(new Expander
            {
                Header = Loc.T($"Help.{topic}Q"),
                HorizontalAlignment = HorizontalAlignment.Stretch,
                HorizontalContentAlignment = HorizontalAlignment.Left,
                Content = new TextBlock { Text = Loc.T($"Help.{topic}A"), TextWrapping = TextWrapping.Wrap }
            });
        }

        Version.Text = $"Pepinillo {typeof(App).Assembly.GetName().Version?.ToString(3)}";
        Loaded += async (_, _) =>
        {
            var s = await App.Services.GetRequiredService<ISettingsService>().GetSettingsAsync();
            while (Global.Children.Count > 1)
                Global.Children.RemoveAt(1);
            Global.Children.Add(Line(Loc.T("Settings.HotkeyPlayPause"), s.PlayPauseHotkey));
            Global.Children.Add(Line(Loc.T("Settings.HotkeySkip"), s.SkipHotkey));
            Global.Children.Add(Line(Loc.T("Settings.HotkeyStop"), s.StopHotkey));
            Global.Children.Add(Line(Loc.T("Settings.HotkeyMiniTimer"), s.MiniTimerHotkey));
            Global.Children.Add(Line(Loc.T("Settings.HotkeyQuickCapture"), s.QuickCaptureHotkey));
            Global.Children.Add(Line(Loc.T("Settings.HotkeyOpenWindow"), s.OpenWindowHotkey));
        };
    }

    private static Grid Line(string text, string chord)
    {
        var line = new Grid { ColumnSpacing = 12 };
        line.ColumnDefinitions.Add(new ColumnDefinition());
        line.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
        line.Children.Add(new TextBlock { Text = text, TextWrapping = TextWrapping.Wrap, VerticalAlignment = VerticalAlignment.Center });
        var keys = new KeyCaps(chord);
        Grid.SetColumn(keys, 1);
        line.Children.Add(keys);
        return line;
    }

    private void Page_SizeChanged(object sender, SizeChangedEventArgs e) =>
        GridFlow.Arrange(ShortcutCards, ActualWidth >= 760 ? 2 : 1);
}
