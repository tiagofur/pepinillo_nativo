using System;
using System.ComponentModel;
using System.Linq;
using System.Threading.Tasks;
using Microsoft.Extensions.DependencyInjection;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Pepinillo.Core.Models;
using Pepinillo.Core.Services;
using Pepinillo.Core.ViewModels;

namespace Pepinillo.WinUI.Views;

/// <summary>Month grid, the timeline of a day and its due tasks.</summary>
public sealed partial class CalendarPage : Page
{
    private DateTime? _scrolledDay;

    public CalendarPage()
    {
        ViewModel = App.Services.GetRequiredService<CalendarViewModel>();
        InitializeComponent();
        Month.DayInvoked += async (_, day) => await ViewModel.SelectDayAsync(day);
        Timeline.SlotInvoked += async (_, minute) => await EditBlockAsync(null, minute);
        Timeline.BlockInvoked += async (_, block) => await EditBlockAsync(block, block.StartMinuteOfDay);
        Loaded += async (_, _) =>
        {
            ViewModel.PropertyChanged += OnChanged;
            ViewModel.PremiumFeatureRequested += OnPremium;
            ViewModel.NavigateToFocusRequested += OnNavigateToFocus;
            await ViewModel.LoadDayAsync();
        };
        Unloaded += (_, _) =>
        {
            ViewModel.PropertyChanged -= OnChanged;
            ViewModel.PremiumFeatureRequested -= OnPremium;
            ViewModel.NavigateToFocusRequested -= OnNavigateToFocus;
        };
    }

    public CalendarViewModel ViewModel { get; }

    private void OnChanged(object? sender, PropertyChangedEventArgs e)
    {
        // MonthDays is the last thing a load replaces.
        if (e.PropertyName == nameof(CalendarViewModel.MonthDays))
        {
            Month.Show(ViewModel.MonthDays);
            Timeline.Show(ViewModel.PlannedBlocks, ViewModel.DaySessions, ViewModel.SelectedDay == DateTime.Today);
            NoTasks.Visibility = ViewModel.DayTasks.Count == 0 ? Visibility.Visible : Visibility.Collapsed;
            if (_scrolledDay != ViewModel.SelectedDay)
            {
                _scrolledDay = ViewModel.SelectedDay;
                DispatcherQueue.TryEnqueue(() => Scroller.ChangeView(null, Timeline.FirstOffset(), null, true));
            }
        }
        else if (e.PropertyName == nameof(CalendarViewModel.StatusMessage))
        {
            Status.IsOpen = ViewModel.StatusMessage.Length > 0;
        }
    }

    private void OnPremium(object? sender, string feature) =>
        (App.MainWindowInstance as MainWindow)?.NavigateToTag("Paywall");

    private void OnNavigateToFocus(object? sender, EventArgs e) =>
        (App.MainWindowInstance as MainWindow)?.NavigateToTag("Focus");

    private async void NewBlock_Click(object sender, RoutedEventArgs e)
    {
        var next = ViewModel.SelectedDay == DateTime.Today
            ? Math.Min(23 * 60, ((int)DateTime.Now.TimeOfDay.TotalMinutes / 30 + 1) * 30)
            : 9 * 60;
        await EditBlockAsync(null, next);
    }

    private async void Task_Click(object sender, RoutedEventArgs e)
    {
        if ((sender as FrameworkElement)?.DataContext is not PlanRow row)
            return;

        await App.Services.GetRequiredService<ITaskService>().SetCompletedAsync(row.Id, true);
        await ViewModel.LoadDayAsync();
    }

    private async Task EditBlockAsync(CalendarBlockRow? block, int minute)
    {
        // A plan that ended still shows its blocks, and they can be deleted.
        if (!ViewModel.CanPlan && block == null)
        {
            OnPremium(this, "time_blocking");
            return;
        }

        var tasks = ViewModel.AvailableTasks.ToList();
        var title = new TextBox { Header = Loc.T("Calendar.BlockTitle"), Text = block?.Title ?? string.Empty, PlaceholderText = Loc.T("Calendar.DefaultTitle") };
        var start = new TimePicker { Header = Loc.T("Calendar.Start"), MinuteIncrement = 5, Time = TimeSpan.FromMinutes(minute) };
        var length = new NumberBox
        {
            Header = Loc.T("Calendar.Minutes"),
            Minimum = 5,
            Maximum = 480,
            SmallChange = 15,
            SpinButtonPlacementMode = NumberBoxSpinButtonPlacementMode.Inline,
            Value = block?.DurationMinutes ?? await UsualLengthAsync()
        };
        var task = new ComboBox
        {
            Header = Loc.T("Calendar.Task"),
            HorizontalAlignment = HorizontalAlignment.Stretch,
            ItemsSource = new[] { Loc.T("Calendar.NoTask") }.Concat(tasks.Select(t => t.Title)).ToList(),
            SelectedIndex = tasks.FindIndex(t => t.Id == block?.TaskItemId) + 1
        };
        var form = new StackPanel { Spacing = 16, MinWidth = 360, Children = { title, start, length, task } };

        var dialog = new ContentDialog
        {
            XamlRoot = XamlRoot,
            RequestedTheme = ActualTheme,
            Title = Loc.T(block == null ? "Calendar.NewBlock" : "Calendar.EditBlock"),
            Content = form,
            PrimaryButtonText = Loc.T("Common.Save"),
            CloseButtonText = Loc.T("Common.Cancel"),
            DefaultButton = ContentDialogButton.Primary,
            IsPrimaryButtonEnabled = ViewModel.CanPlan
        };
        if (block != null)
        {
            var actions = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 8 };
            var play = new Button { Content = Loc.T("Calendar.StartNow") };
            play.Click += (_, _) =>
            {
                dialog.Hide();
                ViewModel.StartBlockCommand.Execute(block);
            };
            var delete = new Button { Content = Loc.T("Common.Delete") };
            delete.Click += async (_, _) =>
            {
                dialog.Hide();
                await ViewModel.DeleteBlockCommand.ExecuteAsync(block);
            };
            actions.Children.Add(play);
            actions.Children.Add(delete);
            form.Children.Add(actions);
        }

        if (await Dialogs.ShowAsync(dialog) != ContentDialogResult.Primary)
            return;

        var minuteOfDay = (int)start.Time.TotalMinutes;
        var minutes = double.IsNaN(length.Value) ? 60 : (int)length.Value;
        var taskId = task.SelectedIndex > 0 ? tasks[task.SelectedIndex - 1].Id : (Guid?)null;
        if (block == null)
            await ViewModel.CreateBlockAsync(minuteOfDay, minutes, title.Text, taskId);
        else
            await ViewModel.UpdateBlockAsync(block, minuteOfDay, minutes, title.Text, taskId);
    }

    private static async Task<int> UsualLengthAsync() =>
        (await App.Services.GetRequiredService<ISettingsService>().GetSettingsAsync()).TimeBlockingMinutes;

    private void Page_SizeChanged(object sender, SizeChangedEventArgs e)
    {
        var wide = ActualWidth >= 780;
        SideColumn.Width = new GridLength(wide ? 332 : 0);
        Layout.ColumnSpacing = wide ? 24 : 0;
        Side.Visibility = wide ? Visibility.Visible : Visibility.Collapsed;
    }
}
