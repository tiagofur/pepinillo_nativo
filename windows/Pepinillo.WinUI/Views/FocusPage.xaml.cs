using System;
using System.ComponentModel;
using System.Threading.Tasks;
using Microsoft.Extensions.DependencyInjection;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Input;
using Microsoft.UI.Xaml.Shapes;
using Pepinillo.Core.Models;
using Pepinillo.Core.Services;
using Pepinillo.Core.ViewModels;
using Pepinillo.WinUI.Services;
using Windows.System;

namespace Pepinillo.WinUI.Views;

/// <summary>The timer stage.</summary>
public sealed partial class FocusPage : Page, INotifyPropertyChanged
{
    private bool _zen;
    private bool _askingJournal;

    public FocusPage()
    {
        ViewModel = App.Services.GetRequiredService<FocusViewModel>();
        InitializeComponent();
        Loaded += OnLoaded;
        Unloaded += OnUnloaded;

        var escape = new KeyboardAccelerator { Key = VirtualKey.Escape };
        escape.Invoked += async (_, e) =>
        {
            if (!_zen)
                return;
            e.Handled = true;
            await SetZenAsync(false);
        };
        KeyboardAccelerators.Add(escape);
        var fullScreen = new KeyboardAccelerator { Key = VirtualKey.F11 };
        fullScreen.Invoked += async (_, e) =>
        {
            e.Handled = true;
            await SetZenAsync(!_zen);
        };
        KeyboardAccelerators.Add(fullScreen);
        KeyboardAcceleratorPlacementMode = KeyboardAcceleratorPlacementMode.Hidden;
    }

    public event PropertyChangedEventHandler? PropertyChanged;

    public FocusViewModel ViewModel { get; }

    /// <summary>Keeps the stage centered while there is room, and scrollable when there is not.</summary>
    public double StageHeight { get; private set; }

    public void OpenTaskPicker()
    {
        if (!ViewModel.IsSessionActive)
            TaskPicker.Show(TaskChip, ViewModel);
    }

    private async void OnLoaded(object sender, RoutedEventArgs e)
    {
        ViewModel.PropertyChanged += OnViewModelChanged;
        ViewModel.StreakRecordReached += OnStreakRecord;
        Refresh();
        await ViewModel.InitializeAsync();
        Refresh();
        await AskJournalAsync();
    }

    private void OnUnloaded(object sender, RoutedEventArgs e)
    {
        ViewModel.PropertyChanged -= OnViewModelChanged;
        ViewModel.StreakRecordReached -= OnStreakRecord;
        if (_zen)
            (App.MainWindowInstance as MainWindow)?.SetZen(false);
    }

    private async void OnViewModelChanged(object? sender, PropertyChangedEventArgs e)
    {
        switch (e.PropertyName)
        {
            case nameof(FocusViewModel.FormattedTime):
            case nameof(FocusViewModel.ProgressRatio):
                RefreshRing();
                break;
            case nameof(FocusViewModel.ShowJournalPanel) when ViewModel.ShowJournalPanel:
                await AskJournalAsync();
                break;
            default:
                Refresh();
                break;
        }
    }

    private void Refresh()
    {
        var mode = ViewModel.SelectedMode;
        var active = ViewModel.IsSessionActive;
        PomodoroSegment.IsChecked = mode == FocusMode.Pomodoro;
        FlowtimeSegment.IsChecked = mode == FocusMode.Flowtime;
        TimeBlockSegment.IsChecked = mode == FocusMode.TimeBlocking;
        StopwatchSegment.IsChecked = mode == FocusMode.Stopwatch;
        foreach (var segment in new[] { PomodoroSegment, FlowtimeSegment, TimeBlockSegment, StopwatchSegment })
            segment.IsEnabled = !active || segment.IsChecked == true;

        ModeIcon.Glyph = ViewModel.IsOnBreak ? "\uEC32" : Glyphs.Mode(mode);
        PhaseText.Text = PhaseLabel.For(ViewModel);
        PrimaryIcon.Glyph = ViewModel.CanPause ? Glyphs.Pause : Glyphs.Play;

        LessButton.Visibility = MoreButton.Visibility = Visible(ViewModel.CanAdjustDuration);
        StopButton.Visibility = Visible(ViewModel.CanStop);
        SkipButton.Visibility = Visible(ViewModel.CanSkip || ViewModel.CanTakeBreak);
        SkipIcon.Glyph = ViewModel.CanTakeBreak ? "\uEC32" : "\uE893";
        var skipName = Loc.T(ViewModel.CanTakeBreak ? "Focus.TakeBreak" : "Focus.SkipBreak");
        AutomationProperties.SetName(SkipButton, skipName);
        ToolTipService.SetToolTip(SkipButton, skipName);

        var linked = ViewModel.LinkedTaskId != null;
        TaskChipText.Text = linked ? ViewModel.ActiveTaskTitle : Loc.T("Focus.LinkTaskShort");
        TaskChipIcon.Glyph = linked ? "\uE71B" : "\uE710";
        // Stays readable during a session: it says what the session is for.
        TaskChip.IsHitTestVisible = TaskChip.IsTabStop = !active;
        CompleteTaskButton.Visibility = Visible(linked);
        SoundChipText.Text = SoundPicker.CurrentName() ?? Loc.T("Nav.Soundscapes");

        Suggestion.Visibility = Visible((ViewModel.ShowModeSuggestion || ViewModel.ShowModeSuggestionLocked) && !_zen);
        Stats.Visibility = Visible(!_zen);
        Chips.Visibility = Visible(!_zen || linked);
        RefreshDots();
        RefreshRing();
    }

    private void RefreshRing()
    {
        Ring.Progress = SessionProgress.Remaining(ViewModel);
        AutomationProperties.SetName(TimeText, $"{Loc.T("Focus.TimerName")}: {ViewModel.FormattedTime}");
        TimeText.FontSize = Stage.Width * (ViewModel.FormattedTime.Length > 5 ? 0.18 : 0.22);
    }

    private void RefreshDots()
    {
        CycleDots.Children.Clear();
        if (ViewModel.SelectedMode != FocusMode.Pomodoro)
            return;

        for (var i = 0; i < ViewModel.CycleLength; i++)
        {
            CycleDots.Children.Add(new Ellipse
            {
                Width = 8,
                Height = 8,
                Fill = Palette.Resource(i < ViewModel.CyclePosition ? "PhaseBrush" : "PhaseSoftBrush")
            });
        }

        AutomationProperties.SetName(CycleDots, Loc.F("Focus.CycleName", ViewModel.CyclePosition, ViewModel.CycleLength));
    }

    private void Page_SizeChanged(object sender, SizeChangedEventArgs e)
    {
        var room = ActualHeight - Header.ActualHeight;
        StageHeight = Math.Max(0, room);
        PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nameof(StageHeight)));
        Stage.Width = Stage.Height = Math.Clamp(room - (_zen ? 200 : 330), 240, 380);
        PageHeading.Visibility = Visible(!_zen && ActualWidth >= 820);
        Header.Padding = new Thickness(ActualWidth >= 660 ? 36 : 12, 16, ActualWidth >= 660 ? 24 : 12, 0);
        Modes.HorizontalAlignment = ActualWidth >= 820 ? HorizontalAlignment.Center : HorizontalAlignment.Left;
        RefreshRing();
    }

    private void Mode_Click(object sender, RoutedEventArgs e)
    {
        if (sender is FrameworkElement { Tag: string tag } && Enum.TryParse<FocusMode>(tag, out var mode))
            ViewModel.SelectModeCommand.Execute(mode);
        Refresh();
    }

    private void Ring_Tapped(object sender, TappedRoutedEventArgs e)
    {
        if (ViewModel.IsSessionActive)
            ViewModel.TogglePlayPause();
    }

    private void Less_Click(object sender, RoutedEventArgs e) => ViewModel.AdjustDurationCommand.Execute(-5);

    private void More_Click(object sender, RoutedEventArgs e) => ViewModel.AdjustDurationCommand.Execute(5);

    private void Skip_Click(object sender, RoutedEventArgs e)
    {
        if (ViewModel.CanTakeBreak)
            ViewModel.TakeBreakCommand.Execute(null);
        else
            ViewModel.SkipBreakCommand.Execute(null);
    }

    private async void Stop_Click(object sender, RoutedEventArgs e)
    {
        // Ending a countdown early is easy to do by mistake; the rest has nothing to lose.
        var countdown = ViewModel.SelectedMode is FocusMode.Pomodoro or FocusMode.TimeBlocking;
        if (countdown && !ViewModel.IsOnBreak && ViewModel.ElapsedSeconds >= 60)
        {
            var dialog = Dialog(Loc.T("Focus.EndTitle"), new TextBlock
            {
                Text = Loc.F("Focus.EndBody", ViewModel.ElapsedSeconds / 60),
                TextWrapping = TextWrapping.Wrap
            });
            dialog.PrimaryButtonText = Loc.T("Focus.EndConfirm");
            dialog.CloseButtonText = Loc.T("Focus.EndCancel");
            if (await Dialogs.ShowAsync(dialog) != ContentDialogResult.Primary)
                return;
        }

        ViewModel.StopSessionCommand.Execute(null);
    }

    private void TaskChip_Click(object sender, RoutedEventArgs e) => OpenTaskPicker();

    private void SoundChip_Click(object sender, RoutedEventArgs e) => SoundPicker.Show(SoundChip, Refresh);

    private void Suggestion_Click(object sender, RoutedEventArgs e) => ViewModel.ApplySuggestionCommand.Execute(null);

    private void MiniTimer_Click(object sender, RoutedEventArgs e) =>
        App.Services.GetRequiredService<IMiniTimerController>().Toggle();

    private async void Zen_Click(object sender, RoutedEventArgs e) => await SetZenAsync(!_zen);

    public Task SetZenAsync(bool zen)
    {
        _zen = zen;
        (App.MainWindowInstance as MainWindow)?.SetZen(zen);
        PageHeading.Visibility = Visible(!zen && ActualWidth >= 820);
        Modes.Visibility = Visible(!zen);
        ZenIcon.Glyph = zen ? "\uE73F" : "\uE740";
        var name = Loc.T(zen ? "Focus.ZenExit" : "Focus.Zen");
        AutomationProperties.SetName(ZenButton, name);
        ToolTipService.SetToolTip(ZenButton, name);
        Refresh();
        return Task.CompletedTask;
    }

    // With automatic starts the next session can end while the dialog is open: ask for that one after.
    private async Task AskJournalAsync()
    {
        if (_askingJournal)
            return;

        _askingJournal = true;
        try
        {
            while (ViewModel.PendingJournalSession is { } session && await ShowJournalAsync(session))
            {
            }
        }
        finally
        {
            _askingJournal = false;
        }
    }

    /// <summary>False when the user did not answer: it asks again on the way back to this section.</summary>
    private async Task<bool> ShowJournalAsync(FocusSession session)
    {
        var rating = new RatingControl { MaxRating = 5, IsClearEnabled = true, HorizontalAlignment = HorizontalAlignment.Left };
        AutomationProperties.SetName(rating, Loc.T("Focus.JournalEnergy"));
        var note = new TextBox
        {
            PlaceholderText = Loc.T("Focus.JournalPlaceholder"),
            AcceptsReturn = true,
            TextWrapping = TextWrapping.Wrap,
            Height = 96
        };
        var panel = new StackPanel { Spacing = 16, MinWidth = 380 };
        panel.Children.Add(new TextBlock { Text = ViewModel.LastCompletedMessage, TextWrapping = TextWrapping.Wrap });
        panel.Children.Add(new StackPanel
        {
            Spacing = 4,
            Children = { new TextBlock { Text = Loc.T("Focus.JournalEnergy") }, rating }
        });
        panel.Children.Add(note);

        var dialog = Dialog(Loc.T("Focus.JournalTitle"), panel);
        dialog.PrimaryButtonText = Loc.T("Common.Save");
        dialog.CloseButtonText = Loc.T("Focus.JournalDismiss");
        var answer = await Dialogs.ShowNextAsync(dialog, () => IsLoaded);
        if (answer == null)
            return false;

        if (answer == ContentDialogResult.Primary)
            await ViewModel.AnswerJournalAsync(session, note.Text, rating.Value > 0 ? (int)rating.Value : 0);
        else
            ViewModel.SkipJournal(session);
        return true;
    }

    private async void OnStreakRecord(object? sender, int days)
    {
        var panel = new StackPanel { Spacing = 12, HorizontalAlignment = HorizontalAlignment.Center, MinWidth = 320 };
        panel.Children.Add(new FontIcon { Glyph = "\uE945", FontSize = 48, Foreground = Palette.Resource("StreakBrush") });
        panel.Children.Add(new TextBlock
        {
            Text = days.ToString(),
            FontSize = 72,
            FontWeight = Microsoft.UI.Text.FontWeights.Bold,
            Foreground = Palette.Resource("StreakBrush"),
            HorizontalAlignment = HorizontalAlignment.Center
        });
        panel.Children.Add(new TextBlock
        {
            Text = Loc.F("Focus.RecordBody", days),
            TextWrapping = TextWrapping.Wrap,
            TextAlignment = TextAlignment.Center
        });
        var dialog = Dialog(Loc.T("Focus.RecordTitle"), panel);
        dialog.CloseButtonText = Loc.T("Focus.RecordClose");
        // The reflection opens first.
        await Dialogs.ShowNextAsync(dialog, () => IsLoaded);
    }

    private ContentDialog Dialog(string title, object content) => new()
    {
        XamlRoot = XamlRoot,
        RequestedTheme = ActualTheme,
        Title = title,
        Content = content,
        DefaultButton = ContentDialogButton.Primary
    };

    private static Visibility Visible(bool value) => value ? Visibility.Visible : Visibility.Collapsed;
}
