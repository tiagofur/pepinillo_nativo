using System;
using System.Collections.Generic;
using System.Linq;
using System.Threading.Tasks;
using Microsoft.Extensions.DependencyInjection;
using Microsoft.UI.Input;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;
using Microsoft.UI.Xaml.Shapes;
using Pepinillo.Core.Models;
using Pepinillo.Core.Services;
using Pepinillo.Core.Utilities;
using Pepinillo.Core.ViewModels;
using Pepinillo.WinUI.Controls;
using Pepinillo.WinUI.Services;
using Windows.System;
using Windows.UI.Core;

namespace Pepinillo.WinUI.Views;

/// <summary>Preferences in five tabs. Each change saves at once.</summary>
public sealed partial class SettingsPage : Page
{
    private static readonly (string Key, HotkeySlot Slot, string Glyph)[] Hotkeys =
    {
        ("Settings.HotkeyPlayPause", HotkeySlot.PlayPause, "\uE768"),
        ("Settings.HotkeySkip", HotkeySlot.Skip, "\uE893"),
        ("Settings.HotkeyStop", HotkeySlot.Stop, "\uE71A"),
        ("Settings.HotkeyMiniTimer", HotkeySlot.MiniTimer, "\uE8A7"),
        ("Settings.HotkeyQuickCapture", HotkeySlot.QuickCapture, "\uE710"),
        ("Settings.HotkeyOpenWindow", HotkeySlot.OpenWindow, "\uE737")
    };

    private static int s_tab;

    private readonly DesktopShellCoordinator _shell = App.Services.GetRequiredService<DesktopShellCoordinator>();

    public SettingsPage()
    {
        ViewModel = App.Services.GetRequiredService<SettingsViewModel>();
        InitializeComponent();
        foreach (var key in new[] { "Settings.General", "Nav.Focus", "Settings.Notifications", "Settings.Appearance", "Settings.Shortcuts" })
            Tabs.Items.Add(new SelectorBarItem { Text = Loc.T(key) });

        Loaded += async (_, _) =>
        {
            ViewModel.SettingsSaved += OnSaved;
            ViewModel.PremiumFeatureRequested += OnPremium;
            ViewModel.OnboardingReplayRequested += OnReplay;
            await ViewModel.LoadAsync();
            Tabs.SelectedItem = Tabs.Items[s_tab];
            Build();
        };
        Unloaded += (_, _) =>
        {
            ViewModel.SettingsSaved -= OnSaved;
            ViewModel.PremiumFeatureRequested -= OnPremium;
            ViewModel.OnboardingReplayRequested -= OnReplay;
        };
    }

    public SettingsViewModel ViewModel { get; }

    private UserSettings Settings => ViewModel.Settings;

    /// <summary>Opens a tab by its position, General first.</summary>
    public void ShowTab(int index)
    {
        s_tab = index;
        if (IsLoaded)
            Tabs.SelectedItem = Tabs.Items[index];
    }

    private void Tabs_SelectionChanged(SelectorBar sender, SelectorBarSelectionChangedEventArgs args)
    {
        s_tab = Math.Max(0, Tabs.Items.IndexOf(Tabs.SelectedItem));
        Build();
        Scroller.ChangeView(null, 0, null, true);
    }

    private void Build()
    {
        Rows.Children.Clear();
        switch (s_tab)
        {
            case 0: BuildGeneral(); break;
            case 1: BuildFocus(); break;
            case 2: BuildNotifications(); break;
            case 3: BuildAppearance(); break;
            default: BuildShortcuts(); break;
        }
    }

    private void BuildGeneral()
    {
        Add("\uF2B7", "Settings.Language", null, Choice(
            new[] { ("en", "English"), ("es", "Español"), ("pt", "Português") },
            Settings.PreferredLanguage,
            async v =>
            {
                await ViewModel.ApplyAsync(x => x.PreferredLanguage = v);
                (App.MainWindowInstance as MainWindow)?.ReloadPage();
            }));
        Add("\uE80F", "Settings.StartSection", null, Choice(
            new[] { ("Focus", Loc.T("Nav.Focus")), ("Plan", Loc.T("Nav.Plan")), ("Dashboard", Loc.T("Nav.Dashboard")) },
            Settings.DefaultSection,
            v => ViewModel.ApplyAsync(x => x.DefaultSection = v)));

        Header("Settings.GroupWindows");
        Add("\uE7E8", "Settings.LaunchAtStartup", "Settings.LaunchAtStartupHint", Toggle(Settings.LaunchAtWindowsStartup, (s, v) => s.LaunchAtWindowsStartup = v));
        Add("\uE8BB", "Settings.CloseToTray", "Settings.CloseToTrayHint", Toggle(Settings.MinimizeToSystemTrayOnClose, (s, v) => s.MinimizeToSystemTrayOnClose = v));
        Add("\uE7F4", "Settings.KeepScreenOn", "Settings.KeepScreenOnHint", Toggle(Settings.KeepScreenOn, (s, v) => s.KeepScreenOn = v));

        Header("Settings.GroupPrivacy");
        Add("\uE9D9", "Settings.UsageStatistics", "Settings.UsageStatisticsHint", Toggle(Settings.UsageStatisticsEnabled, (s, v) => s.UsageStatisticsEnabled = v));

        Header("Settings.GroupHelp");
        Add("\uE897", "Settings.ReplayOnboarding", null, Command("Settings.ReplayAction", () => ViewModel.ReplayOnboardingCommand.ExecuteAsync(null)));
    }

    private void BuildFocus()
    {
        Header("Focus.ModePomodoro");
        Add("\uE916", "Settings.PomodoroFocus", null, Minutes(Settings.PomodoroFocusMinutes, 120, (s, v) => s.PomodoroFocusMinutes = v));
        Add("\uEC32", "Settings.ShortBreak", null, Minutes(Settings.ShortBreakMinutes, 60, (s, v) => s.ShortBreakMinutes = v));
        Add("\uE708", "Settings.LongBreak", null, Minutes(Settings.LongBreakMinutes, 90, (s, v) => s.LongBreakMinutes = v));
        Add("\uE8EE", "Settings.LongBreakInterval", null, Number(Settings.LongBreakInterval, 1, 12, (s, v) => s.LongBreakInterval = v));

        Header("Settings.GroupOtherModes");
        Add("\uE9D9", "Settings.FlowtimeTarget", "Settings.FlowtimeTargetHint", Minutes(Settings.FlowtimeTargetMinutes, 240, (s, v) => s.FlowtimeTargetMinutes = v));
        Add("\uE787", "Settings.TimeBlockLength", null, Minutes(Settings.TimeBlockingMinutes, 480, (s, v) => s.TimeBlockingMinutes = v));

        Header("Settings.GroupFlow");
        Add("\uE768", "Settings.AutoStartBreaks", null, Toggle(Settings.AutoStartBreaks, (s, v) => s.AutoStartBreaks = v));
        Add("\uE893", "Settings.AutoStartFocus", null, Toggle(Settings.AutoStartFocusSessions, (s, v) => s.AutoStartFocusSessions = v));
        Add("\uE70B", "Settings.ShowJournal", "Settings.ShowJournalHint", Toggle(Settings.ShowJournalAfterSession, (s, v) => s.ShowJournalAfterSession = v));
        Add("\uE945", "Settings.CelebrateRecords", null, Toggle(Settings.CelebrateStreakRecords, (s, v) => s.CelebrateStreakRecords = v));
        Add("\uE767", "Settings.AutoPlaySoundscape", null, Toggle(Settings.AutoPlaySoundscapeOnFocus, (s, v) => s.AutoPlaySoundscapeOnFocus = v));
    }

    private void BuildNotifications()
    {
        Add("\uEA8F", "Settings.Toasts", "Settings.ToastsHint", Toggle(Settings.EnableToastNotifications, (s, v) => s.EnableToastNotifications = v));
        Add("\uE995", "Settings.CompletionSound", null, Toggle(Settings.PlayCompletionSound, (s, v) => s.PlayCompletionSound = v));

        Header("Settings.GroupReminders");
        var time = new TimePicker { MinuteIncrement = 5, Time = TimeSpan.FromMinutes(Settings.DailyReminderMinutes), IsEnabled = Settings.DailyReminderEnabled };
        AutomationProperties.SetName(time, Loc.T("Settings.DailyReminderTime"));
        time.TimeChanged += async (_, e) => await ViewModel.ApplyAsync(s => s.DailyReminderMinutes = (int)e.NewTime.TotalMinutes);
        var daily = Toggle(Settings.DailyReminderEnabled, (s, v) =>
        {
            s.DailyReminderEnabled = v;
            time.IsEnabled = v;
        });
        AutomationProperties.SetName(daily, Loc.T("Settings.DailyReminder"));
        Add("\uE823", "Settings.DailyReminder", "Settings.DailyReminderHint", new StackPanel { Orientation = Orientation.Horizontal, Spacing = 16, Children = { time, daily } });
        Add("\uE9D2", "Settings.WeeklyRecap", "Settings.WeeklyRecapHint", Toggle(Settings.WeeklyRecapEnabled, (s, v) => s.WeeklyRecapEnabled = v));

        Header("Settings.GroupWindows");
        Add("\uE708", "Settings.DoNotDisturb", "Settings.DoNotDisturbHint", Command("Settings.OpenWindowsSettings", async () =>
            await Launcher.LaunchUriAsync(new Uri("ms-settings:quiethours"))));
    }

    private void BuildAppearance()
    {
        Add("\uE706", "Settings.ColorMode", null, Choice(
            new[] { ("System", Loc.T("Settings.ColorSystem")), ("Light", Loc.T("Settings.ColorLight")), ("Dark", Loc.T("Settings.ColorDark")) },
            ThemeAppearance.Resolve(Settings),
            v => ViewModel.ApplyAsync(x =>
            {
                x.AppearanceMode = v;
                if (!AppThemeCatalog.IsPremiumTheme(x.SelectedTheme))
                    x.SelectedTheme = "System";
            })));

        Header("Settings.Palette");
        var cards = new Grid { ColumnSpacing = 12, RowSpacing = 12 };
        foreach (var palette in new[] { AppPalette.Classic, AppPalette.Forest, AppPalette.Ocean, AppPalette.Sunset })
            cards.Children.Add(PaletteCard(palette));
        cards.SizeChanged += (_, e) => GridFlow.Arrange(cards, e.NewSize.Width >= 720 ? 4 : 2);
        GridFlow.Arrange(cards, 4);
        Rows.Children.Add(cards);

        Header("Settings.GroupWindow");
        Add("\uE7F8", "Settings.Mica", "Settings.MicaHint", Toggle(Settings.UseMicaBackdrop, (s, v) => s.UseMicaBackdrop = v));
        Add("\uE8A7", "Settings.MiniOnTop", null, Toggle(Settings.CompactMiniTimerAlwaysOnTop, (s, v) => s.CompactMiniTimerAlwaysOnTop = v));
    }

    private void BuildShortcuts()
    {
        Rows.Children.Add(new TextBlock
        {
            Text = Loc.T("Settings.ShortcutsIntro"),
            Style = (Style)Application.Current.Resources["Secondary"],
            TextWrapping = TextWrapping.Wrap,
            Margin = new Thickness(0, 0, 0, 12)
        });
        foreach (var (key, slot, glyph) in Hotkeys)
        {
            var chord = ViewModel.Hotkey(slot);
            var button = new Button { Content = new KeyCaps(chord) };
            AutomationProperties.SetName(button, $"{Loc.T(key)}: {chord}");
            button.Click += async (_, _) => await CaptureAsync(Loc.T(key), slot);
            Add(glyph, key, _shell.IsHotkeyActive(slot) ? null : "Settings.HotkeyBusy", button);
        }

        var reset = Command("Settings.HotkeyReset", async () =>
        {
            await ViewModel.ResetHotkeysCommand.ExecuteAsync(null);
            Build();
        });
        reset.Margin = new Thickness(0, 12, 0, 0);
        Rows.Children.Add(reset);
    }

    private Button PaletteCard(AppPalette palette)
    {
        var current = AppPalette.For(Settings.SelectedTheme) == palette;
        var locked = palette != AppPalette.Classic
            && !App.Services.GetRequiredService<IEntitlementService>().CanUseTheme(palette.Name);
        var swatches = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 6 };
        foreach (var hex in new[] { palette.Pomodoro, palette.Flowtime, palette.TimeBlock, palette.Stopwatch })
            swatches.Children.Add(new Ellipse { Width = 24, Height = 24, Fill = new SolidColorBrush(Palette.ToColor(hex)) });

        var name = Loc.T($"Settings.Palette{palette.Name}");
        var caption = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 6 };
        caption.Children.Add(new TextBlock { Text = name });
        if (current || locked)
            caption.Children.Add(new FontIcon { Glyph = current ? "\uE73E" : "\uE72E", FontSize = 12 });

        var card = new Button
        {
            HorizontalAlignment = HorizontalAlignment.Stretch,
            HorizontalContentAlignment = HorizontalAlignment.Left,
            Padding = new Thickness(16),
            CornerRadius = new CornerRadius(8),
            Content = new StackPanel { Spacing = 12, Children = { swatches, caption } }
        };
        if (current)
        {
            card.BorderThickness = new Thickness(2);
            card.BorderBrush = (Brush)Application.Current.Resources["AccentFillColorDefaultBrush"];
        }

        AutomationProperties.SetName(card, locked ? $"{name}, Pepinillo+" : name);
        card.Click += async (_, _) =>
        {
            await ViewModel.SelectThemeCommand.ExecuteAsync(palette == AppPalette.Classic ? "System" : palette.Name);
            Build();
        };
        return card;
    }

    /// <summary>Records the next key combination.</summary>
    private async Task CaptureAsync(string title, HotkeySlot slot)
    {
        var hint = new TextBlock { Text = Loc.T("Settings.HotkeyPress"), TextWrapping = TextWrapping.Wrap };
        // Focus has to stay on something that does not use the keys.
        var target = new ContentControl
        {
            IsTabStop = true,
            MinWidth = 340,
            MinHeight = 90,
            HorizontalContentAlignment = HorizontalAlignment.Center,
            VerticalContentAlignment = VerticalAlignment.Center,
            Content = new KeyCaps(ViewModel.Hotkey(slot))
        };
        var dialog = new ContentDialog
        {
            XamlRoot = XamlRoot,
            RequestedTheme = ActualTheme,
            Title = title,
            Content = new StackPanel { Spacing = 8, Children = { hint, target } },
            CloseButtonText = Loc.T("Common.Cancel")
        };
        dialog.Opened += (_, _) => target.Focus(FocusState.Programmatic);
        target.PreviewKeyDown += async (_, e) =>
        {
            if (e.Key is VirtualKey.Escape or VirtualKey.Tab)
                return;

            e.Handled = true;
            var name = e.Key switch
            {
                >= VirtualKey.A and <= VirtualKey.Z => ((char)e.Key).ToString(),
                >= VirtualKey.Number0 and <= VirtualKey.Number9 => ((char)e.Key).ToString(),
                _ => null
            };
            if (name == null)
                return;

            var parts = new List<string>();
            if (IsDown(VirtualKey.LeftWindows) || IsDown(VirtualKey.RightWindows)) parts.Add("Win");
            if (IsDown(VirtualKey.Control)) parts.Add("Ctrl");
            if (IsDown(VirtualKey.Menu)) parts.Add("Alt");
            if (IsDown(VirtualKey.Shift)) parts.Add("Shift");
            parts.Add(name);

            if (await ViewModel.SetHotkeyAsync(slot, string.Join('+', parts)))
                dialog.Hide();
            else
                hint.Text = ViewModel.StatusMessage;
        };

        _shell.SuspendHotkeys();
        await Dialogs.ShowAsync(dialog);
        _shell.ResumeHotkeys();
        Build();
    }

    private static bool IsDown(VirtualKey key) =>
        InputKeyboardSource.GetKeyStateForCurrentThread(key).HasFlag(CoreVirtualKeyStates.Down);

    private async void OnSaved(object? sender, UserSettings settings) => await _shell.ApplySettingsAsync(settings);

    private void OnPremium(object? sender, string feature) => (App.MainWindowInstance as MainWindow)?.NavigateToTag("Paywall");

    private void OnReplay(object? sender, EventArgs e) => (App.MainWindowInstance as MainWindow)?.EnterOnboardingMode();

    private void Header(string key) => Rows.Children.Add(new TextBlock
    {
        Text = Loc.T(key),
        Style = (Style)Application.Current.Resources["SectionTitle"],
        Margin = new Thickness(0, 20, 0, 6)
    });

    private void Add(string glyph, string title, string? hint, FrameworkElement control) =>
        Rows.Children.Add(new SettingRow(glyph, Loc.T(title), hint == null ? null : Loc.T(hint), control));

    private ToggleSwitch Toggle(bool value, Action<UserSettings, bool> set)
    {
        var toggle = new ToggleSwitch { IsOn = value, MinWidth = 0, OnContent = Loc.T("Common.On"), OffContent = Loc.T("Common.Off") };
        toggle.Toggled += async (_, _) => await ViewModel.ApplyAsync(s => set(s, toggle.IsOn));
        return toggle;
    }

    private static ComboBox Choice((string Value, string Text)[] options, string current, Func<string, Task> set)
    {
        var box = new ComboBox { MinWidth = 180, ItemsSource = options.Select(o => o.Text).ToList() };
        box.SelectedIndex = Math.Max(0, Array.FindIndex(options, o => o.Value == current));
        box.SelectionChanged += async (_, _) => await set(options[box.SelectedIndex].Value);
        return box;
    }

    private Grid Minutes(int value, int max, Action<UserSettings, int> set)
    {
        var grid = new Grid { ColumnSpacing = 8 };
        grid.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
        grid.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
        grid.Children.Add(Number(value, 1, max, set));
        var unit = new TextBlock { Text = Loc.T("Settings.MinutesUnit"), VerticalAlignment = VerticalAlignment.Center };
        Grid.SetColumn(unit, 1);
        grid.Children.Add(unit);
        return grid;
    }

    private NumberBox Number(int value, int min, int max, Action<UserSettings, int> set)
    {
        var box = new NumberBox { Width = 128, Minimum = min, Maximum = max, Value = value, SpinButtonPlacementMode = NumberBoxSpinButtonPlacementMode.Inline };
        box.ValueChanged += async (_, e) =>
        {
            if (double.IsNaN(e.NewValue))
                box.Value = e.OldValue;
            else
                await ViewModel.ApplyAsync(s => set(s, (int)e.NewValue));
        };
        return box;
    }

    private static Button Command(string key, Func<Task> action)
    {
        var button = new Button { Content = Loc.T(key) };
        button.Click += async (_, _) => await action();
        return button;
    }
}
