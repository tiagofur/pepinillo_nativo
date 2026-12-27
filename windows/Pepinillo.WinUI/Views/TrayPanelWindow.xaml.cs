using System.ComponentModel;
using System.Linq;
using System.Threading.Tasks;
using Microsoft.Extensions.DependencyInjection;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Input;
using Pepinillo.Core.Services;
using Pepinillo.Core.Utilities;
using Pepinillo.Core.ViewModels;
using Pepinillo.WinUI.Services;
using Windows.Graphics;
using Windows.System;

namespace Pepinillo.WinUI.Views;

/// <summary>Panel over the tray icon: the timer, today's tasks and a capture box.</summary>
public sealed partial class TrayPanelWindow : Window
{
    private const int TasksShown = 5;
    private const int Gap = 12;

    private readonly FocusViewModel _focus = App.Services.GetRequiredService<FocusViewModel>();
    private readonly PlanViewModel _plan = App.Services.GetRequiredService<PlanViewModel>();
    private bool _closing;

    public TrayPanelWindow()
    {
        InitializeComponent();
        FloatingWindow.Setup(this, alwaysOnTop: true);
        var size = FloatingWindow.Pixels(this, 340, 472);
        var area = FloatingWindow.WorkArea(this);
        AppWindow.MoveAndResize(new RectInt32(
            area.X + area.Width - size.Width - Gap, area.Y + area.Height - size.Height - Gap, size.Width, size.Height));

        Root.Loaded += async (_, _) =>
        {
            Refresh();
            await LoadTasksAsync();
        };
        _focus.PropertyChanged += OnChanged;
        Closed += (_, _) =>
        {
            _closing = true;
            _focus.PropertyChanged -= OnChanged;
        };
        Activated += (_, e) =>
        {
            if (e.WindowActivationState == WindowActivationState.Deactivated)
                Dismiss();
        };
    }

    private void OnChanged(object? sender, PropertyChangedEventArgs e) => Refresh();

    private void Refresh()
    {
        TimeText.Text = _focus.FormattedTime;
        PhaseText.Text = PhaseLabel.For(_focus);
        TaskText.Text = _focus.ActiveTaskTitle;
        Ring.Progress = SessionProgress.Remaining(_focus);
        ModeIcon.Glyph = _focus.IsOnBreak ? "\uEC32" : Glyphs.Mode(_focus.SelectedMode);
        PlayButton.Content = _focus.PrimaryActionLabel;
        StopButton.Visibility = _focus.CanStop ? Visibility.Visible : Visibility.Collapsed;
        SkipButton.Visibility = _focus.CanSkip ? Visibility.Visible : Visibility.Collapsed;
    }

    private async Task LoadTasksAsync()
    {
        var today = LocalDay.Today;
        var tasks = (await App.Services.GetRequiredService<ITaskService>().GetAllTasksAsync())
            .Where(t => !t.IsCompleted && t.DueDate?.Date <= today)
            .Take(TasksShown)
            .ToList();
        Tasks.Children.Clear();
        foreach (var task in tasks)
        {
            var check = new CheckBox { Content = new TextBlock { Text = task.Title, TextTrimming = TextTrimming.CharacterEllipsis } };
            check.Checked += async (_, _) =>
            {
                await _plan.SetCompletedAsync(new[] { new PlanRow(task, Loc.Service, today) }, true);
                await LoadTasksAsync();
            };
            Tasks.Children.Add(check);
        }

        if (tasks.Count == 0)
        {
            Tasks.Children.Add(new TextBlock
            {
                Text = Loc.T("Dashboard.NoTasksLeft"),
                Style = (Style)Application.Current.Resources["Secondary"],
                Margin = new Thickness(0, 6, 0, 0)
            });
        }
    }

    private async void Capture_KeyDown(object sender, KeyRoutedEventArgs e)
    {
        if (e.Key == VirtualKey.Escape)
        {
            Dismiss();
            return;
        }

        if (e.Key != VirtualKey.Enter || Capture.Text.Trim().Length == 0)
            return;

        e.Handled = true;
        if (await _plan.CaptureAsync(Capture.Text))
        {
            Capture.Text = string.Empty;
            await LoadTasksAsync();
        }
        else
        {
            ShowMain();
        }
    }

    private void Play_Click(object sender, RoutedEventArgs e) => _focus.TogglePlayPause();

    private void Stop_Click(object sender, RoutedEventArgs e) => _focus.StopSessionCommand.Execute(null);

    private void Skip_Click(object sender, RoutedEventArgs e) => _focus.SkipOrAdvance();

    private void Open_Click(object sender, RoutedEventArgs e) => ShowMain();

    private void Mini_Click(object sender, RoutedEventArgs e)
    {
        App.Services.GetRequiredService<IMiniTimerController>().Toggle();
        Dismiss();
    }

    private void ShowMain()
    {
        App.Services.GetRequiredService<DesktopShellCoordinator>().ShowMain();
        Dismiss();
    }

    private void Dismiss()
    {
        if (!_closing)
            Close();
    }
}
