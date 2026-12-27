using System;
using System.ComponentModel;
using System.Threading.Tasks;
using H.NotifyIcon;
using Microsoft.UI.Windowing;
using Microsoft.UI.Xaml;
using Pepinillo.Core.Models;
using Pepinillo.Core.Services;
using Pepinillo.Core.ViewModels;
using Pepinillo.WinUI.Views;
using WinRT.Interop;

namespace Pepinillo.WinUI.Services;

/// <summary>
/// Joins the timer to Windows: tray, global shortcuts, taskbar progress, sleep,
/// reminders and the session saved for the next start.
/// </summary>
public sealed class DesktopShellCoordinator : IDisposable
{
    private const string SessionFile = "session.json";
    private static readonly TimeSpan SessionKept = TimeSpan.FromHours(12);

    private readonly ITrayIconService _tray;
    private readonly IGlobalHotkeyService _hotkeys;
    private readonly ISettingsService _settingsService;
    private readonly IMiniTimerController _miniTimer;
    private readonly IWindowsStartupService _startup;
    private readonly IAudioPlayerService _audio;
    private readonly AppUsageService _usage;
    private readonly ReminderService _reminders;
    private readonly FocusViewModel _focus;
    private readonly IEntitlementService _entitlements;
    private readonly DispatcherTimer _saver = new() { Interval = TimeSpan.FromSeconds(15) };

    private MainWindow? _main;
    private TaskbarProgress? _taskbar;
    private TrayPanelWindow? _panel;
    private QuickCaptureWindow? _capture;
    private UserSettings _settings = new();
    private DateTime _panelClosedAt;
    private bool _exiting;

    public DesktopShellCoordinator(
        ITrayIconService tray,
        IGlobalHotkeyService hotkeys,
        ISettingsService settingsService,
        IMiniTimerController miniTimer,
        IWindowsStartupService startup,
        IAudioPlayerService audio,
        AppUsageService usage,
        ReminderService reminders,
        FocusViewModel focus,
        IEntitlementService entitlements)
    {
        _tray = tray;
        _hotkeys = hotkeys;
        _settingsService = settingsService;
        _miniTimer = miniTimer;
        _startup = startup;
        _audio = audio;
        _usage = usage;
        _reminders = reminders;
        _focus = focus;
        _entitlements = entitlements;
    }

    public async Task AttachAsync(MainWindow main)
    {
        _main = main;
        _settings = await _settingsService.GetSettingsAsync();
        _taskbar = new TaskbarProgress(WindowNative.GetWindowHandle(main));
        main.AppWindow.Closing += OnClosing;

        // Shortcuts, the tray and a restored session work before the Focus page opens.
        await _focus.InitializeAsync();

        _tray.OpenRequested += (_, _) => ShowMain();
        _tray.PanelRequested += (_, _) => TogglePanel();
        _tray.CaptureRequested += (_, _) => ShowCapture();
        _tray.ExitRequested += (_, _) => Exit();
        _tray.Initialize();

        _hotkeys.Pressed += OnHotkey;
        _hotkeys.Suspending += (_, _) => PauseCountUp();
        _hotkeys.Initialize(main);

        _focus.PropertyChanged += OnFocusChanged;
        _focus.PhaseFinished += OnPhaseFinished;
        _saver.Tick += (_, _) => SaveSession();
        _entitlements.Changed += (_, _) => main.DispatcherQueue.TryEnqueue(OnPlanChanged);
        await RestoreSessionAsync();
        Refresh();
        _reminders.Start();
    }

    /// <summary>Applies what the user just changed in Settings.</summary>
    public async Task ApplySettingsAsync(UserSettings settings)
    {
        _settings = settings;
        ThemeHelper.Apply(settings, _main);
        await _focus.RefreshSettingsAsync();
        _main?.ApplyNavigationLabels();
        _tray.RefreshTexts();
        _hotkeys.RefreshFromSettings();
        await _startup.ApplyAsync(settings.LaunchAtWindowsStartup);
        Refresh();
    }

    public bool IsHotkeyActive(HotkeySlot slot) => _hotkeys.IsActive(slot);

    public void SuspendHotkeys() => _hotkeys.Suspend();

    public void ResumeHotkeys() => _hotkeys.RefreshFromSettings();

    public void ShowMain(string? section = null)
    {
        if (_main == null)
            return;

        WindowExtensions.Show(_main, disableEfficiencyMode: true);
        if (_main.AppWindow.Presenter is OverlappedPresenter { State: OverlappedPresenterState.Minimized } presenter)
            presenter.Restore();
        FloatingWindow.BringToFront(_main);
        if (section != null)
            _main.NavigateToTag(section);
    }

    public void Dispose()
    {
        _hotkeys.Dispose();
        _tray.Dispose();
        _miniTimer.Dispose();
    }

    private void ShowCapture()
    {
        if (_capture == null)
        {
            _capture = new QuickCaptureWindow();
            _capture.Closed += (_, _) => _capture = null;
        }

        FloatingWindow.BringToFront(_capture);
    }

    private void TogglePanel()
    {
        // The click that hides the panel also reaches the icon: do not open it again.
        if (_panel != null || DateTime.UtcNow - _panelClosedAt < TimeSpan.FromMilliseconds(400))
            return;

        _panel = new TrayPanelWindow();
        _panel.Closed += (_, _) =>
        {
            _panel = null;
            _panelClosedAt = DateTime.UtcNow;
        };
        FloatingWindow.BringToFront(_panel);
    }

    private void OnHotkey(object? sender, HotkeySlot slot)
    {
        switch (slot)
        {
            case HotkeySlot.PlayPause: _focus.TogglePlayPause(); break;
            case HotkeySlot.Skip: _focus.SkipOrAdvance(); break;
            case HotkeySlot.Stop: _focus.StopSessionCommand.Execute(null); break;
            case HotkeySlot.MiniTimer: _miniTimer.Toggle(); break;
            case HotkeySlot.QuickCapture: ShowCapture(); break;
            default: ShowMain(); break;
        }
    }

    private void OnClosing(AppWindow sender, AppWindowClosingEventArgs args)
    {
        if (_exiting)
            return;

        args.Cancel = true;
        if (_settings.MinimizeToSystemTrayOnClose)
            WindowExtensions.Hide(_main!, enableEfficiencyMode: !_focus.IsSessionActive);
        else
            Exit();
    }

    // Closing the window alone would leave the mini timer and the tray icon running.
    private void Exit()
    {
        _exiting = true;
        (_main?.CurrentPage as PlanPage)?.CommitText();
        SaveSession();
        _taskbar?.Clear();
        Dispose();
        Application.Current.Exit();
    }

    private void OnFocusChanged(object? sender, PropertyChangedEventArgs e)
    {
        switch (e.PropertyName)
        {
            case nameof(FocusViewModel.ProgressRatio):
                RefreshTaskbar();
                break;
            case nameof(FocusViewModel.CurrentState):
            case nameof(FocusViewModel.CanPause):
            case nameof(FocusViewModel.IsSessionActive):
            case nameof(FocusViewModel.IsOnBreak):
            case nameof(FocusViewModel.IsLongBreak):
            case nameof(FocusViewModel.SelectedMode):
                Refresh();
                break;
        }
    }

    private void Refresh()
    {
        Palette.SetPhase(_focus.SelectedMode, _focus.IsOnBreak, _focus.IsLongBreak);
        RefreshTaskbar();

        var focusing = _focus.CanPause && !_focus.IsOnBreak;
        _usage.Update(_settings.UsageStatisticsEnabled, focusing);
        NativeMethods.SetThreadExecutionState(focusing && _settings.KeepScreenOn
            ? NativeMethods.ES_CONTINUOUS | NativeMethods.ES_SYSTEM_REQUIRED | NativeMethods.ES_DISPLAY_REQUIRED
            : NativeMethods.ES_CONTINUOUS);

        if (_focus.IsSessionActive)
        {
            _saver.Start();
        }
        else if (_saver.IsEnabled)
        {
            _saver.Stop();
            AppData.Delete(SessionFile);
        }
    }

    private void RefreshTaskbar()
    {
        if (_focus.IsSessionActive)
            _taskbar?.Show(SessionProgress.CountsUp(_focus) ? 1 : _focus.ProgressRatio, paused: !_focus.CanPause);
        else
            _taskbar?.Clear();
    }

    private void OnPlanChanged()
    {
        ThemeHelper.Apply(_settings, _main);
        _main?.ApplyNavigationLabels();
        // These two read what is locked when they open.
        if (_main?.CurrentTag is "Statistics" or "Calendar" && !Dialogs.IsOpen)
            _main.ReloadPage();
    }

    private void OnPhaseFinished(object? sender, bool focusPhase)
    {
        if (_settings.PlayCompletionSound)
            _audio.PlaySessionCompletionSound();
    }

    // A stopwatch that counts the night is wrong; a countdown keeps its end time.
    private void PauseCountUp()
    {
        if (SessionProgress.CountsUp(_focus) && _focus.CanPause)
            _focus.TogglePlayPause();
        SaveSession();
    }

    private void SaveSession()
    {
        if (_focus.CaptureSnapshot() is { } snapshot)
            AppData.Write(SessionFile, snapshot);
    }

    private async Task RestoreSessionAsync()
    {
        if (AppData.Read<FocusEngineSnapshot>(SessionFile) is not { } saved)
            return;

        try
        {
            // The file goes only once its time is safe somewhere else.
            if (!await _focus.RestoreAsync(saved, SessionKept))
                AppData.Delete(SessionFile);
        }
        catch (Exception ex)
        {
            AppData.Log(ex);
        }
    }
}
