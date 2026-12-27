using System;
using System.Runtime.InteropServices;
using Microsoft.Extensions.DependencyInjection;
using Microsoft.UI.Dispatching;
using Microsoft.Windows.AppNotifications;
using Microsoft.Windows.AppNotifications.Builder;
using Pepinillo.Core.Services;
using Pepinillo.Core.ViewModels;

namespace Pepinillo.WinUI.Services;

/// <summary>
/// Windows notifications with timer actions. The app plays its own sound, so
/// they are silent. Services resolve on click: the timer depends on this class.
/// </summary>
public sealed class ToastNotificationService : INotificationService
{
    private const string Action = "action";
    private const string Section = "section";

    private readonly ISettingsService _settings;
    private readonly IServiceProvider _services;
    private readonly DispatcherQueue _dispatcher = DispatcherQueue.GetForCurrentThread();
    private readonly bool _available;

    public ToastNotificationService(ISettingsService settings, IServiceProvider services)
    {
        _settings = settings;
        _services = services;
        try
        {
            AppNotificationManager.Default.NotificationInvoked += OnInvoked;
            AppNotificationManager.Default.Register();
            _available = true;
        }
        catch (Exception ex) when (ex is COMException or InvalidOperationException or UnauthorizedAccessException)
        {
            // Some setups (no shell, blocked by policy) have no notifications.
            AppData.Log(ex);
        }
    }

    public void ShowSessionCompletedToast(string sessionName, int durationMinutes) => Show(
        Loc.T("Toast.SessionTitle"),
        Loc.F("Toast.SessionBody", sessionName, durationMinutes),
        "Focus");

    public void ShowBreakStartedToast(bool isLongBreak) => Show(
        Loc.T(isLongBreak ? "Focus.LongBreak" : "Focus.ShortBreak"),
        Loc.T(isLongBreak ? "Toast.LongBreakBody" : "Toast.ShortBreakBody"),
        "Focus",
        ("Focus.SkipBreak", "skip"));

    public void ShowBreakCompletedToast() => Show(
        Loc.T("Toast.BreakOverTitle"),
        Loc.T("Toast.BreakOverBody"),
        "Focus",
        ("Focus.Start", "start"));

    public void ShowStreakMilestoneToast(int streakDays) => Show(
        Loc.T("Focus.RecordTitle"),
        Loc.F("Focus.RecordBody", streakDays),
        "Dashboard");

    public void ShowDailyReminder() => Show(
        Loc.T("Toast.ReminderTitle"),
        Loc.T("Toast.ReminderBody"),
        "Focus",
        ("Focus.Start", "start"));

    public void ShowWeeklyRecap(string focus) => Show(
        Loc.T("Toast.RecapTitle"),
        Loc.F("Toast.RecapBody", focus),
        "Statistics");

    private async void Show(string title, string body, string section, params (string Key, string Action)[] buttons)
    {
        if (!_available || !(await _settings.GetSettingsAsync()).EnableToastNotifications)
            return;

        var builder = new AppNotificationBuilder()
            .AddArgument(Section, section)
            .AddText(title)
            .AddText(body)
            .MuteAudio();
        foreach (var (key, action) in buttons)
            builder.AddButton(new AppNotificationButton(Loc.T(key)).AddArgument(Action, action));

        try
        {
            AppNotificationManager.Default.Show(builder.BuildNotification());
        }
        catch (COMException ex)
        {
            AppData.Log(ex);
        }
    }

    private void OnInvoked(AppNotificationManager sender, AppNotificationActivatedEventArgs args)
    {
        // Buttons act in the background; the body opens the app.
        args.Arguments.TryGetValue(Action, out var action);
        args.Arguments.TryGetValue(Section, out var section);
        _dispatcher.TryEnqueue(() =>
        {
            var focus = _services.GetRequiredService<FocusViewModel>();
            switch (action)
            {
                case "skip":
                    focus.SkipOrAdvance();
                    break;
                case "start":
                    if (!focus.CanPause)
                        focus.TogglePlayPause();
                    break;
                default:
                    _services.GetRequiredService<DesktopShellCoordinator>().ShowMain(section);
                    break;
            }
        });
    }
}
