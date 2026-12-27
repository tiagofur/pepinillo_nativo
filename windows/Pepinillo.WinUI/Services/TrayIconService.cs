using System;
using System.ComponentModel;
using System.IO;
using CommunityToolkit.Mvvm.Input;
using H.NotifyIcon;
using Microsoft.UI.Xaml.Controls;
using Pepinillo.Core.ViewModels;

namespace Pepinillo.WinUI.Services;

/// <summary>Tray icon: a click opens the panel, a right click the menu.</summary>
public sealed class TrayIconService : ITrayIconService
{
    // Windows cuts longer tooltips.
    private const int TooltipLimit = 120;

    private readonly FocusViewModel _focus;
    private readonly IMiniTimerController _miniTimer;
    private TaskbarIcon? _icon;
    private MenuFlyoutItem? _primary;
    private MenuFlyoutItem? _stop;
    private MenuFlyoutItem? _skip;

    public TrayIconService(FocusViewModel focus, IMiniTimerController miniTimer)
    {
        _focus = focus;
        _miniTimer = miniTimer;
    }

    public event EventHandler? OpenRequested;

    public event EventHandler? PanelRequested;

    public event EventHandler? CaptureRequested;

    public event EventHandler? ExitRequested;

    public void Initialize()
    {
        _icon = new TaskbarIcon
        {
            ContextFlyout = BuildMenu(),
            ContextMenuMode = ContextMenuMode.SecondWindow,
            MenuActivation = H.NotifyIcon.Core.PopupActivationMode.RightClick,
            NoLeftClickDelay = true,
            Icon = new System.Drawing.Icon(Path.Combine(AppContext.BaseDirectory, "Assets", "TrayIcon.ico")),
            LeftClickCommand = new RelayCommand(() => PanelRequested?.Invoke(this, EventArgs.Empty))
        };
        _icon.ForceCreate(enablesEfficiencyMode: false);
        _focus.PropertyChanged += OnFocusChanged;
        Refresh();
    }

    public void RefreshTexts()
    {
        if (_icon != null)
            _icon.ContextFlyout = BuildMenu();
        Refresh();
    }

    public void Dispose()
    {
        _focus.PropertyChanged -= OnFocusChanged;
        _icon?.Dispose();
        _icon = null;
    }

    private MenuFlyout BuildMenu()
    {
        // The menu lives in its own window, where only commands arrive, not clicks.
        _primary = Item(string.Empty, _focus.TogglePlayPause);
        _stop = Item(Loc.T("Focus.Stop"), () => _focus.StopSessionCommand.Execute(null));
        _skip = Item(Loc.T("Focus.SkipBreak"), _focus.SkipOrAdvance);
        return new MenuFlyout
        {
            Items =
            {
                _primary,
                _stop,
                _skip,
                new MenuFlyoutSeparator(),
                Item(Loc.T("Settings.HotkeyQuickCapture"), () => CaptureRequested?.Invoke(this, EventArgs.Empty)),
                Item(Loc.T("Focus.MiniTimer"), _miniTimer.Toggle),
                Item(Loc.T("Tray.Open"), () => OpenRequested?.Invoke(this, EventArgs.Empty)),
                new MenuFlyoutSeparator(),
                Item(Loc.T("Tray.Exit"), () => ExitRequested?.Invoke(this, EventArgs.Empty))
            }
        };
    }

    private static MenuFlyoutItem Item(string text, Action action) => new() { Text = text, Command = new RelayCommand(action) };

    private void OnFocusChanged(object? sender, PropertyChangedEventArgs e)
    {
        if (e.PropertyName is nameof(FocusViewModel.FormattedTime)
            or nameof(FocusViewModel.StatusLabel)
            or nameof(FocusViewModel.ActiveTaskTitle)
            or nameof(FocusViewModel.PrimaryActionLabel)
            or nameof(FocusViewModel.CanStop)
            or nameof(FocusViewModel.CanSkip))
            Refresh();
    }

    private void Refresh()
    {
        if (_icon == null || _primary == null || _stop == null || _skip == null)
            return;

        _primary.Text = _focus.PrimaryActionLabel;
        _stop.IsEnabled = _focus.CanStop;
        _skip.IsEnabled = _focus.CanSkip;

        var text = _focus.IsSessionActive
            ? $"{PhaseLabel.For(_focus)} · {_focus.FormattedTime}"
            : "Pepinillo";
        if (_focus.IsSessionActive && _focus.LinkedTaskId != null)
            text += $" · {_focus.ActiveTaskTitle}";
        _icon.ToolTipText = text.Length <= TooltipLimit ? text : text[..(TooltipLimit - 1)] + "…";
    }
}
