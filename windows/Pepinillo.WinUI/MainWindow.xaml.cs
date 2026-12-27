using System;
using System.Collections.Generic;
using System.ComponentModel;
using System.Linq;
using Microsoft.Extensions.DependencyInjection;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Input;
using Microsoft.UI.Xaml.Media.Animation;
using Pepinillo.Core.Models;
using Pepinillo.Core.Services;
using Pepinillo.Core.ViewModels;
using Pepinillo.WinUI.Services;
using Pepinillo.WinUI.Views;
using Windows.Graphics;
using Windows.System;

namespace Pepinillo.WinUI;

public sealed partial class MainWindow : Window
{
    private static readonly Dictionary<string, Type> Pages = new()
    {
        ["Focus"] = typeof(FocusPage),
        ["PlanAll"] = typeof(PlanPage),
        ["PlanToday"] = typeof(PlanPage),
        ["PlanUpcoming"] = typeof(PlanPage),
        ["PlanCompleted"] = typeof(PlanPage),
        ["Dashboard"] = typeof(DashboardPage),
        ["Statistics"] = typeof(StatisticsPage),
        ["Calendar"] = typeof(CalendarPage),
        ["Paywall"] = typeof(PaywallPage),
        ["Account"] = typeof(AccountPage),
        ["Help"] = typeof(HelpPage),
        ["Settings"] = typeof(SettingsPage),
        ["Onboarding"] = typeof(OnboardingPage)
    };

    private readonly FocusViewModel _focus = App.Services.GetRequiredService<FocusViewModel>();
    private readonly PlanViewModel _plan = App.Services.GetRequiredService<PlanViewModel>();
    private bool _navigating;

    public MainWindow()
    {
        InitializeComponent();
        ExtendsContentIntoTitleBar = true;
        SetTitleBar(AppTitleBar);
        AppWindow.SetIcon("Assets/TrayIcon.ico");
        ResizeToFit();
        Root.ActualThemeChanged += (_, _) => ThemeHelper.Apply(this);
        AddShortcuts();

        _focus.PropertyChanged += OnFocusChanged;
        _focus.PremiumFeatureRequested += (_, _) => NavigateToTag("Paywall");
        _plan.PremiumFeatureRequested += (_, _) => NavigateToTag("Paywall");
        _plan.TasksChanged += (_, _) => UpdateBadges();
        Closed += (_, _) => _focus.PropertyChanged -= OnFocusChanged;
    }

    /// <summary>Section on screen, as a navigation tag.</summary>
    public string CurrentTag { get; private set; } = string.Empty;

    public object? CurrentPage => ContentFrame.Content;

    private async void NavView_Loaded(object sender, RoutedEventArgs e)
    {
        ApplyNavigationLabels();
        await _plan.LoadAsync();
        UpdateBadges();

        var settings = await App.Services.GetRequiredService<ISettingsService>().GetSettingsAsync();
        if (settings.HasCompletedOnboarding)
        {
            NavigateToTag(settings.DefaultSection switch
            {
                "Plan" => "PlanToday",
                "Dashboard" => "Dashboard",
                _ => "Focus"
            });
        }
        else
        {
            EnterOnboardingMode();
        }

        // Cold-start Jump List arguments wait for the first page (W14).
        App.Services.GetRequiredService<JumpListService>().NotifyShellReady();
    }

    private void NavView_SelectionChanged(NavigationView sender, NavigationViewSelectionChangedEventArgs args)
    {
        if (!_navigating && args.SelectedItem is NavigationViewItem { Tag: string tag })
            NavigateToTag(tag);
    }

    /// <summary>Opens a section and marks it in the pane.</summary>
    public void NavigateToTag(string tag)
    {
        if (!Pages.TryGetValue(tag, out var page))
            (tag, page) = ("Focus", typeof(FocusPage));

        CurrentTag = tag;
        _navigating = true;
        NavView.SelectedItem = NavView.MenuItems.Concat(NavView.FooterMenuItems)
            .OfType<NavigationViewItem>()
            .FirstOrDefault(i => (string)i.Tag == tag);
        _navigating = false;

        if (page == typeof(PlanPage))
        {
            _plan.Section = tag switch
            {
                "PlanToday" => PlanSection.Today,
                "PlanUpcoming" => PlanSection.Upcoming,
                "PlanCompleted" => PlanSection.Completed,
                _ => PlanSection.All
            };
        }

        if (ContentFrame.CurrentSourcePageType != page)
        {
            Dialogs.Close();
            ContentFrame.Navigate(page, null, new EntranceNavigationTransitionInfo());
        }
    }

    /// <summary>Rebuilds the page after a language change, so its texts are read again.</summary>
    public void ReloadPage()
    {
        ApplyNavigationLabels();
        var page = ContentFrame.CurrentSourcePageType;
        if (page != null)
            ContentFrame.Navigate(page, null, new SuppressNavigationTransitionInfo());
        ContentFrame.BackStack.Clear();
    }

    private void PaneButton_Click(object sender, RoutedEventArgs e) => NavView.IsPaneOpen = !NavView.IsPaneOpen;

    public void ApplyNavigationLabels()
    {
        AutomationProperties.SetName(PaneButton, Loc.T("Nav.Main"));
        ToolTipService.SetToolTip(PaneButton, Loc.T("Nav.Main"));
        FocusItem.Content = Loc.T("Nav.Focus");
        PlanHeader.Content = Loc.T("Nav.Plan");
        AllItem.Content = Loc.T("Nav.PlanAll");
        TodayItem.Content = Loc.T("Nav.PlanToday");
        UpcomingItem.Content = Loc.T("Nav.PlanUpcoming");
        CompletedItem.Content = Loc.T("Nav.PlanCompleted");
        ReviewHeader.Content = Loc.T("Nav.Review");
        DashboardItem.Content = Loc.T("Nav.Dashboard");
        StatisticsItem.Content = Loc.T("Nav.Statistics");
        CalendarItem.Content = Loc.T("Nav.Calendar");
        PaywallItem.Content = Loc.T("Nav.Upgrade");
        AccountItem.Content = Loc.T("Nav.Account");
        HelpItem.Content = Loc.T("Nav.Help");
        SettingsItem.Content = Loc.T("Nav.Settings");
        AutomationProperties.SetName(NavView, Loc.T("Nav.Main"));
        PaywallItem.Visibility = App.Services.GetRequiredService<IEntitlementService>().IsPremium
            ? Visibility.Collapsed
            : Visibility.Visible;
    }

    /// <summary>Shows the welcome guide without the pane.</summary>
    public void EnterOnboardingMode()
    {
        ShowPane(false);
        NavigateToTag("Onboarding");
    }

    public void ExitOnboardingMode()
    {
        ShowPane(true);
        ApplyNavigationLabels();
        NavigateToTag("Focus");
    }

    /// <summary>Hides or shows everything around the Focus stage.</summary>
    public void SetZen(bool zen)
    {
        ShowPane(!zen);
        AppWindow.SetPresenter(zen
            ? Microsoft.UI.Windowing.AppWindowPresenterKind.FullScreen
            : Microsoft.UI.Windowing.AppWindowPresenterKind.Default);
        AppTitleBar.Visibility = zen ? Visibility.Collapsed : Visibility.Visible;
        Root.RowDefinitions[0].Height = new GridLength(zen ? 0 : 48);
    }

    private void ShowPane(bool visible)
    {
        NavView.IsPaneVisible = visible;
        PaneButton.Visibility = visible ? Visibility.Visible : Visibility.Collapsed;
        AppTitleBar.Margin = new Thickness(visible ? 52 : 18, 0, 0, 0);
    }

    private void UpdateBadges()
    {
        TodayBadge.Value = _plan.TodayCount;
        TodayBadge.Visibility = _plan.TodayCount > 0 ? Visibility.Visible : Visibility.Collapsed;
    }

    private void OnFocusChanged(object? sender, PropertyChangedEventArgs e)
    {
        if (e.PropertyName is nameof(FocusViewModel.CurrentState) or nameof(FocusViewModel.IsSessionActive))
            RunningBadge.Visibility = _focus.IsSessionActive ? Visibility.Visible : Visibility.Collapsed;

        // The timer in the title shows in Alt+Tab and in the taskbar preview.
        if (e.PropertyName is nameof(FocusViewModel.FormattedTime) or nameof(FocusViewModel.IsSessionActive))
            Title = _focus.IsSessionActive ? $"{_focus.FormattedTime} · Pepinillo" : "Pepinillo";
    }

    private void ResizeToFit()
    {
        var area = Microsoft.UI.Windowing.DisplayArea.GetFromWindowId(
            AppWindow.Id, Microsoft.UI.Windowing.DisplayAreaFallback.Primary).WorkArea;
        var scale = NativeMethods.GetDpiForWindow(WinRT.Interop.WindowNative.GetWindowHandle(this)) / 96.0;
        var width = Math.Min((int)(1240 * scale), area.Width * 95 / 100);
        var height = Math.Min((int)(820 * scale), area.Height * 95 / 100);
        AppWindow.MoveAndResize(new RectInt32(
            area.X + (area.Width - width) / 2,
            area.Y + (area.Height - height) / 2,
            width,
            height));
    }

    private void AddShortcuts()
    {
        Shortcut(VirtualKey.Number1, () => NavigateToTag("Focus"));
        Shortcut(VirtualKey.Number2, () => NavigateToTag("PlanToday"));
        Shortcut(VirtualKey.Number3, () => NavigateToTag("Dashboard"));
        Shortcut(VirtualKey.Number4, () => NavigateToTag("Statistics"));
        Shortcut(VirtualKey.Number5, () => NavigateToTag("Calendar"));
        Shortcut((VirtualKey)188, () => NavigateToTag("Settings")); // comma
        Shortcut(VirtualKey.Enter, () => _focus.TogglePlayPause());
        Shortcut((VirtualKey)190, () => _focus.StopSessionCommand.Execute(null)); // period
        Shortcut(VirtualKey.N, () => OnPlan(p => p.FocusComposer()));
        Shortcut(VirtualKey.F, () => OnPlan(p => p.FocusSearch()));
        Shortcut(VirtualKey.K, () =>
        {
            NavigateToTag("Focus");
            (ContentFrame.Content as FocusPage)?.OpenTaskPicker();
        });
    }

    private void OnPlan(Action<PlanPage> action)
    {
        if (ContentFrame.Content is not PlanPage)
            NavigateToTag("PlanAll");
        if (ContentFrame.Content is PlanPage page)
            action(page);
    }

    private void Shortcut(VirtualKey key, Action action)
    {
        var accelerator = new KeyboardAccelerator { Key = key, Modifiers = VirtualKeyModifiers.Control };
        accelerator.Invoked += (_, e) =>
        {
            // The welcome guide runs without shortcuts.
            if (CurrentTag != "Onboarding")
                action();
            e.Handled = true;
        };
        Root.KeyboardAccelerators.Add(accelerator);
        Root.KeyboardAcceleratorPlacementMode = KeyboardAcceleratorPlacementMode.Hidden;
    }
}
