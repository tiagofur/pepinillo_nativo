using System;
using System.ComponentModel;
using Microsoft.Extensions.DependencyInjection;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Controls;
using Pepinillo.Core.ViewModels;
using Pepinillo.WinUI.Services;
using Windows.Foundation;

namespace Pepinillo.WinUI.Views;

/// <summary>The timer in a small window that stays over the other programs.</summary>
public sealed partial class MiniTimerWindow : Window
{
    public const double Width = 348;
    public const double Height = 84;

    private readonly FocusViewModel _focus;

    public MiniTimerWindow(FocusViewModel focus, bool alwaysOnTop)
    {
        _focus = focus;
        InitializeComponent();
        FloatingWindow.Setup(this, alwaysOnTop);
        Root.Loaded += (_, _) =>
        {
            Refresh();
            SetDragArea();
        };
        Root.SizeChanged += (_, _) => SetDragArea();
        _focus.PropertyChanged += OnChanged;
        Closed += (_, _) => _focus.PropertyChanged -= OnChanged;
    }

    private void OnChanged(object? sender, PropertyChangedEventArgs e) => Refresh();

    private void Refresh()
    {
        TimeText.Text = _focus.FormattedTime;
        TimeText.FontSize = _focus.FormattedTime.Length > 5 ? 23 : 28;
        var phase = PhaseLabel.For(_focus);
        DetailText.Text = _focus.LinkedTaskId == null ? phase : _focus.ActiveTaskTitle;
        Ring.Progress = SessionProgress.Remaining(_focus);
        ModeIcon.Glyph = _focus.IsOnBreak ? "\uEC32" : Glyphs.Mode(_focus.SelectedMode);
        PlayIcon.Glyph = _focus.CanPause ? Glyphs.Pause : Glyphs.Play;
        AutomationProperties.SetName(PlayButton, _focus.PrimaryActionLabel);
        ToolTipService.SetToolTip(PlayButton, _focus.PrimaryActionLabel);
        StopButton.IsEnabled = _focus.CanStop;
    }

    // Everything left of the buttons moves the window.
    private void SetDragArea()
    {
        if (PlayButton.ActualWidth == 0)
            return;

        var left = PlayButton.TransformToVisual(Root).TransformPoint(new Point(0, 0)).X;
        FloatingWindow.SetDragArea(this, new Rect(0, 0, Math.Max(0, left - 4), Root.ActualHeight));
    }

    private void Play_Click(object sender, RoutedEventArgs e) => _focus.TogglePlayPause();

    private void Stop_Click(object sender, RoutedEventArgs e) => _focus.StopSessionCommand.Execute(null);

    private void Open_Click(object sender, RoutedEventArgs e) =>
        App.Services.GetRequiredService<DesktopShellCoordinator>().ShowMain();

    private void Close_Click(object sender, RoutedEventArgs e) =>
        App.Services.GetRequiredService<IMiniTimerController>().Hide();
}
