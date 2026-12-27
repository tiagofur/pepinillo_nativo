using System;
using System.Threading.Tasks;
using Microsoft.UI.Xaml;
using Pepinillo.Core.Services;
using Pepinillo.Core.Utilities;

namespace Pepinillo.WinUI.Services;

/// <summary>Daily reminder and Sunday recap, while the app runs (also in the tray).</summary>
public sealed class ReminderService
{
    private const int RecapMinutes = 18 * 60;

    private readonly ISettingsService _settings;
    private readonly IFocusSessionService _sessions;
    private readonly INotificationService _notifications;
    private readonly DispatcherTimer _timer = new() { Interval = TimeSpan.FromSeconds(30) };
    private DateTime _lastCheck = DateTime.Now;

    public ReminderService(ISettingsService settings, IFocusSessionService sessions, INotificationService notifications)
    {
        _settings = settings;
        _sessions = sessions;
        _notifications = notifications;
        _timer.Tick += async (_, _) => await CheckAsync();
    }

    public void Start() => _timer.Start();

    private async Task CheckAsync()
    {
        var now = DateTime.Now;
        var since = _lastCheck;
        _lastCheck = now;

        var settings = await _settings.GetSettingsAsync();
        if (settings.DailyReminderEnabled && Passed(settings.DailyReminderMinutes)
            && await _sessions.GetTodayFocusMinutesAsync() == 0)
            (_notifications as ToastNotificationService)?.ShowDailyReminder();

        if (settings.WeeklyRecapEnabled && now.DayOfWeek == DayOfWeek.Sunday && Passed(RecapMinutes))
        {
            var week = LocalDay.WeekStart(now.Date);
            var seconds = await _sessions.GetTotalFocusSecondsAsync(
                LocalDay.StartUtc(week), LocalDay.StartUtc(week.AddDays(7)));
            (_notifications as ToastNotificationService)?.ShowWeeklyRecap(DurationText.FromSeconds(seconds));
        }

        bool Passed(int minuteOfDay)
        {
            var due = now.Date.AddMinutes(minuteOfDay);
            return since < due && due <= now;
        }
    }
}
