using System;
using System.Collections.Generic;
using System.ComponentModel;
using System.Linq;
using Microsoft.Extensions.DependencyInjection;
using Microsoft.UI.Input;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Input;
using Pepinillo.Core.Models;
using Pepinillo.Core.Utilities;
using Pepinillo.Core.ViewModels;
using Windows.System;
using Windows.UI.Core;

namespace Pepinillo.WinUI.Views;

/// <summary>Task table with inspector and composer.</summary>
public sealed partial class PlanPage : Page
{
    private const double SideInspectorWidth = 860;

    private static readonly string[] Energies = { "", "deep", "shallow", "admin" };
    private static readonly string[] Repeats = { "", "FREQ=DAILY", "FREQ=WEEKLY" };

    private readonly FocusViewModel _focus = App.Services.GetRequiredService<FocusViewModel>();
    private readonly DispatcherTimer _undoTimer = new() { Interval = TimeSpan.FromSeconds(8) };
    private bool _syncing;
    private PlanRow? _shown;
    private string _loadedTitle = string.Empty;
    private string _loadedNotes = string.Empty;

    public PlanPage()
    {
        ViewModel = App.Services.GetRequiredService<PlanViewModel>();
        InitializeComponent();
        FillChoices();
        _undoTimer.Tick += (_, _) => ViewModel.DismissUndoCommand.Execute(null);
        Loaded += async (_, _) =>
        {
            ViewModel.PropertyChanged += OnViewModelChanged;
            await ViewModel.LoadAsync();
            Refresh();
        };
        Unloaded += (_, _) =>
        {
            CommitText();
            ViewModel.PropertyChanged -= OnViewModelChanged;
            _undoTimer.Stop();
        };
    }

    public PlanViewModel ViewModel { get; }

    public void FocusComposer() => ComposerBox.Focus(FocusState.Programmatic);

    public void FocusSearch() => SearchBox.Focus(FocusState.Programmatic);

    private IReadOnlyList<PlanRow> SelectedRows => List.SelectedItems.OfType<PlanRow>().ToList();

    private void FillChoices()
    {
        PriorityBox.ItemsSource = new[] { Loc.T("Plan.None"), Loc.T("Plan.PriorityLow"), Loc.T("Plan.PriorityMedium"), Loc.T("Plan.PriorityHigh") };
        EnergyBox.ItemsSource = new[] { Loc.T("Plan.None"), Loc.T("Plan.EnergyDeep"), Loc.T("Plan.EnergyShallow"), Loc.T("Plan.EnergyAdmin") };
        RepeatBox.ItemsSource = new[] { Loc.T("Plan.RepeatNever"), Loc.T("Plan.RepeatDaily"), Loc.T("Plan.RepeatWeekly") };

        var menu = new MenuFlyout();
        foreach (var energy in Energies)
        {
            var item = new RadioMenuFlyoutItem
            {
                Text = energy.Length == 0 ? Loc.T("Plan.EnergyAny") : EnergyName(energy),
                GroupName = "energy",
                IsChecked = ViewModel.EnergyFilter == energy
            };
            item.Click += (_, _) => ViewModel.EnergyFilter = energy;
            menu.Items.Add(item);
        }

        menu.Opening += (_, _) =>
        {
            for (var i = 0; i < Energies.Length; i++)
                ((RadioMenuFlyoutItem)menu.Items[i]).IsChecked = ViewModel.EnergyFilter == Energies[i];
        };
        EnergyColumn.Flyout = menu;
    }

    private void OnViewModelChanged(object? sender, PropertyChangedEventArgs e)
    {
        switch (e.PropertyName)
        {
            case nameof(PlanViewModel.UndoText):
                _undoTimer.Stop();
                if (ViewModel.UndoText.Length > 0)
                    _undoTimer.Start();
                UndoBar.Visibility = Visible(ViewModel.UndoText.Length > 0);
                return;
            case nameof(PlanViewModel.ComposerText):
            case nameof(PlanViewModel.ComposerDateHint):
                return;
        }

        Refresh();
    }

    private void Refresh()
    {
        TitleSort.Content = SortLabel("Plan.ColumnTitle", PlanSort.Title);
        PrioritySort.Content = SortLabel("Plan.ColumnPriority", PlanSort.Priority);
        EffortSort.Content = new FontIcon { Glyph = "\uE823", FontSize = 13 };
        DueSort.Content = SortLabel("Plan.ColumnDue", PlanSort.DueDate);
        EnergyColumn.Content = ViewModel.EnergyFilter.Length == 0
            ? Loc.T("Plan.ColumnEnergy")
            : EnergyName(ViewModel.EnergyFilter);

        List.CanReorderItems = List.CanDragItems =
            ViewModel is { Sort: PlanSort.Manual, Section: PlanSection.All or PlanSection.Today };
        UndoBar.Visibility = Visible(ViewModel.UndoText.Length > 0);
        Composer.Visibility = Visible(ViewModel.Section != PlanSection.Completed);

        var suggested = ViewModel.SuggestedEnergy;
        SuggestionChip.Visibility = Visible(suggested.Length > 0);
        if (suggested.Length > 0)
        {
            var applied = ViewModel.EnergyFilter == suggested;
            SuggestionIcon.Glyph = applied ? "\uE711" : Glyphs.Energy(suggested);
            SuggestionIcon.Foreground = Palette.Energy(suggested);
            SuggestionText.Text = Loc.F(applied ? "Plan.SuggestionApplied" : "Plan.Suggestion", EnergyName(suggested).ToLower(UiCulture.For(Loc.Service)));
        }

        if (ViewModel.Selected is { } selected && !List.SelectedItems.Contains(selected))
        {
            _syncing = true;
            List.SelectedItem = selected;
            _syncing = false;
        }

        ShowInspector();
    }

    private string SortLabel(string key, PlanSort sort) => ViewModel.Sort == sort ? $"{Loc.T(key)}  \u2193" : Loc.T(key);

    private static string EnergyName(string energy) => Loc.T(energy switch
    {
        "deep" => "Plan.EnergyDeep",
        "shallow" => "Plan.EnergyShallow",
        _ => "Plan.EnergyAdmin"
    });

    private void ShowInspector()
    {
        ArrangeInspector();
        FillInspector();
    }

    private void ArrangeInspector()
    {
        var row = ViewModel.Selected;
        var wide = ActualWidth >= SideInspectorWidth;
        Inspector.Visibility = Visible(row != null);
        ListPane.Visibility = Visible(row == null || wide);
        InspectorColumn.Width = row == null
            ? new GridLength(0)
            : wide ? new GridLength(328) : new GridLength(1, GridUnitType.Star);
        ListColumn.Width = row != null && !wide ? new GridLength(0) : new GridLength(1, GridUnitType.Star);
        Inspector.Margin = new Thickness(wide ? 0 : 20, 16, 20, 20);
    }

    private void FillInspector()
    {
        var row = ViewModel.Selected;
        var sameTask = row != null && row.Id == _shown?.Id;
        if (!sameTask)
            CommitText();
        _shown = row;
        if (row == null)
            return;

        _syncing = true;
        // Text the user is still typing wins over a refresh of the same task.
        if (!sameTask || TitleBox.Text == _loadedTitle)
            _loadedTitle = Load(TitleBox, row.Title);
        if (!sameTask || NotesBox.Text == _loadedNotes)
            _loadedNotes = Load(NotesBox, row.Task.Description ?? string.Empty);
        DuePicker.Date = row.Task.DueDate is { } due
            ? new DateTimeOffset(DateTime.SpecifyKind(due.Date, DateTimeKind.Local))
            : null;
        PriorityBox.SelectedIndex = Math.Clamp(row.Priority, 0, 3);
        EnergyBox.SelectedIndex = Math.Max(0, Array.IndexOf(Energies, row.Energy));
        RepeatBox.SelectedIndex = Math.Max(0, Array.IndexOf(Repeats, row.Task.RecurrenceRule ?? string.Empty));
        EffortBox.Value = Math.Max(1, row.Task.EstimatedPomodoros);
        Subtasks.ItemsSource = row.Task.SubTasks.OrderBy(t => t.IsCompleted).ThenBy(t => t.CreatedAt).ToList();
        FocusButton.IsEnabled = !row.IsCompleted && !_focus.IsSessionActive;
        _syncing = false;
    }

    // Writing the same text again would move the cursor. The box keeps its own line endings.
    private static string Load(TextBox box, string text)
    {
        if (Lines(box.Text) != Lines(text))
            box.Text = text;
        return box.Text;
    }

    // TextBox uses CR alone for new lines.
    private static string Lines(string text) => text.Replace("\r\n", "\n").Replace('\r', '\n');

    /// <summary>
    /// Saves the title and notes being typed, in the task they belong to: the
    /// focus event can arrive when another task is already selected.
    /// </summary>
    public async void CommitText()
    {
        if (_shown is not { } row)
            return;

        var title = TitleBox.Text.Trim();
        var notes = Lines(NotesBox.Text);
        var newTitle = title.Length > 0 && TitleBox.Text != _loadedTitle && title != row.Title;
        var newNotes = NotesBox.Text != _loadedNotes;
        if (title.Length == 0)
            TitleBox.Text = row.Title;
        _loadedTitle = TitleBox.Text;
        _loadedNotes = NotesBox.Text;
        if (!newTitle && !newNotes)
            return;

        await ViewModel.EditAsync(new[] { row }, t =>
        {
            if (newTitle)
                t.Title = title;
            if (newNotes)
                t.Description = notes;
        });
    }

    private void Page_SizeChanged(object sender, SizeChangedEventArgs e) => ArrangeInspector();

    private void Sort_Click(object sender, RoutedEventArgs e)
    {
        var sort = Enum.Parse<PlanSort>((string)((FrameworkElement)sender).Tag);
        ViewModel.Sort = ViewModel.Sort == sort ? PlanSort.Manual : sort;
    }

    private void List_SelectionChanged(object sender, SelectionChangedEventArgs e)
    {
        // Replacing the rows clears the selection; only a click changes the open task.
        if (!_syncing && e.AddedItems.Count > 0)
            ViewModel.Selected = List.SelectedItems.Count == 1 ? (PlanRow)List.SelectedItems[0] : null;
    }

    private async void List_DragItemsCompleted(ListViewBase sender, DragItemsCompletedEventArgs args)
    {
        if (args.DropResult == Windows.ApplicationModel.DataTransfer.DataPackageOperation.Move)
            await ViewModel.SaveOrderAsync(ViewModel.Rows.ToList());
    }

    private async void List_PreviewKeyDown(object sender, KeyRoutedEventArgs e)
    {
        var rows = SelectedRows;
        if (rows.Count == 0)
            return;

        switch (e.Key)
        {
            case VirtualKey.Delete:
                e.Handled = true;
                await ViewModel.DeleteAsync(rows);
                break;
            case VirtualKey.Space:
                e.Handled = true;
                await ViewModel.SetCompletedAsync(rows, rows.Any(r => !r.IsCompleted));
                break;
            case VirtualKey.Escape:
                e.Handled = true;
                CloseInspector();
                break;
        }
    }

    private void List_ContextRequested(UIElement sender, ContextRequestedEventArgs e)
    {
        var row = (e.OriginalSource as FrameworkElement)?.DataContext as PlanRow
                  ?? (e.OriginalSource as ListViewItem)?.Content as PlanRow;
        if (row == null)
            return;

        if (!List.SelectedItems.Contains(row))
            List.SelectedItem = row;
        e.Handled = true;

        var menu = BuildMenu(SelectedRows);
        if (e.TryGetPosition(List, out var point))
            menu.ShowAt(List, point);
        else
            menu.ShowAt((FrameworkElement)e.OriginalSource);
    }

    private MenuFlyout BuildMenu(IReadOnlyList<PlanRow> rows)
    {
        var menu = new MenuFlyout();
        var open = rows.Any(r => !r.IsCompleted);
        menu.Items.Add(Item(Loc.T(open ? "Plan.Complete" : "Plan.Reopen"), "\uE73E", () => ViewModel.SetCompletedAsync(rows, open)));
        if (rows.Count == 1 && open)
        {
            var focus = Item(Loc.T("Plan.FocusOnTask"), "\uE768", () => FocusOnAsync(rows[0]));
            focus.IsEnabled = !_focus.IsSessionActive;
            menu.Items.Add(focus);
        }

        menu.Items.Add(new MenuFlyoutSeparator());
        var today = LocalDay.Today;
        menu.Items.Add(Submenu("Plan.ColumnDue", "\uE787",
            (Loc.T("Day.Today"), () => ViewModel.SetDueDateAsync(rows, today)),
            (Loc.T("Day.Tomorrow"), () => ViewModel.SetDueDateAsync(rows, today.AddDays(1))),
            (Loc.T("Plan.NextWeek"), () => ViewModel.SetDueDateAsync(rows, LocalDay.WeekStart(today).AddDays(7))),
            (Loc.T("Plan.NoDate"), () => ViewModel.SetDueDateAsync(rows, null))));
        menu.Items.Add(Submenu("Plan.ColumnPriority", "\uE7C1",
            (Loc.T("Plan.PriorityHigh"), () => ViewModel.SetPriorityAsync(rows, 3)),
            (Loc.T("Plan.PriorityMedium"), () => ViewModel.SetPriorityAsync(rows, 2)),
            (Loc.T("Plan.PriorityLow"), () => ViewModel.SetPriorityAsync(rows, 1)),
            (Loc.T("Plan.None"), () => ViewModel.SetPriorityAsync(rows, 0))));
        menu.Items.Add(Submenu("Plan.ColumnEnergy", "\uE945",
            (Loc.T("Plan.EnergyDeep"), () => ViewModel.SetEnergyAsync(rows, "deep")),
            (Loc.T("Plan.EnergyShallow"), () => ViewModel.SetEnergyAsync(rows, "shallow")),
            (Loc.T("Plan.EnergyAdmin"), () => ViewModel.SetEnergyAsync(rows, "admin")),
            (Loc.T("Plan.None"), () => ViewModel.SetEnergyAsync(rows, string.Empty))));
        menu.Items.Add(new MenuFlyoutSeparator());
        menu.Items.Add(Item(Loc.T("Common.Delete"), "\uE74D", () => ViewModel.DeleteAsync(rows)));
        return menu;
    }

    private static MenuFlyoutItem Item(string text, string? glyph, Func<System.Threading.Tasks.Task> action)
    {
        var item = new MenuFlyoutItem { Text = text };
        if (glyph != null)
            item.Icon = new FontIcon { Glyph = glyph };
        item.Click += async (_, _) => await action();
        return item;
    }

    private static MenuFlyoutSubItem Submenu(string key, string glyph, params (string Text, Func<System.Threading.Tasks.Task> Action)[] items)
    {
        var menu = new MenuFlyoutSubItem { Text = Loc.T(key), Icon = new FontIcon { Glyph = glyph } };
        foreach (var (text, action) in items)
            menu.Items.Add(Item(text, null, action));
        return menu;
    }

    private async void Check_Click(object sender, RoutedEventArgs e)
    {
        if ((sender as FrameworkElement)?.DataContext is PlanRow row)
            await ViewModel.ToggleCompletedCommand.ExecuteAsync(row);
    }

    private void Due_Loaded(object sender, RoutedEventArgs e)
    {
        if (sender is not TextBlock { DataContext: PlanRow row } text)
            return;

        if (row.IsOverdue)
            text.Foreground = Palette.Resource("DangerBrush");
        else if (row.IsDueToday)
            text.Foreground = ThemeHelper.Brush(text, "AccentTextFillColorPrimaryBrush");
        else
            text.ClearValue(TextBlock.ForegroundProperty);
    }

    private async void Composer_KeyDown(object sender, KeyRoutedEventArgs e)
    {
        if (e.Key != VirtualKey.Enter || IsControlDown())
            return;

        e.Handled = true;
        await ViewModel.AddCommand.ExecuteAsync(null);
        // The new task opens the inspector, but the next thing typed is another task.
        ComposerBox.Focus(FocusState.Programmatic);
    }

    private void CloseInspector_Click(object sender, RoutedEventArgs e) => CloseInspector();

    private void CloseInspector()
    {
        List.SelectedItems.Clear();
        ViewModel.Selected = null;
    }

    private void Title_KeyDown(object sender, KeyRoutedEventArgs e)
    {
        if (e.Key != VirtualKey.Enter)
            return;

        e.Handled = true;
        NotesBox.Focus(FocusState.Programmatic);
    }

    private void Text_LostFocus(object sender, RoutedEventArgs e) => CommitText();

    private void Due_DateChanged(CalendarDatePicker sender, CalendarDatePickerDateChangedEventArgs args) =>
        Edit(t => t.DueDate = args.NewDate?.Date);

    private void QuickDue_Click(object sender, RoutedEventArgs e)
    {
        DateTime? due = ((FrameworkElement)sender).Tag is string days ? LocalDay.Today.AddDays(int.Parse(days)) : null;
        Edit(t => t.DueDate = due);
    }

    private void Priority_Changed(object sender, SelectionChangedEventArgs e) =>
        Edit(t => t.Priority = Math.Max(0, PriorityBox.SelectedIndex));

    private void Energy_Changed(object sender, SelectionChangedEventArgs e) =>
        Edit(t => t.EnergyLevel = Energies[Math.Max(0, EnergyBox.SelectedIndex)]);

    private void Effort_Changed(NumberBox sender, NumberBoxValueChangedEventArgs args)
    {
        if (!double.IsNaN(args.NewValue))
            Edit(t => t.EstimatedPomodoros = (int)args.NewValue);
    }

    private async void Repeat_Changed(object sender, SelectionChangedEventArgs e)
    {
        if (_syncing || ViewModel.Selected is not { } row)
            return;

        await ViewModel.SetRecurrenceAsync(row, Repeats[Math.Max(0, RepeatBox.SelectedIndex)]);
        ShowInspector();
    }

    private async void Edit(Action<TaskItem> change)
    {
        if (!_syncing && ViewModel.Selected is { } row)
            await ViewModel.EditAsync(new[] { row }, change);
    }

    private async void Subtask_Click(object sender, RoutedEventArgs e)
    {
        if ((sender as FrameworkElement)?.DataContext is TaskItem subtask)
            await ViewModel.ToggleSubtaskAsync(subtask);
    }

    private async void DeleteSubtask_Click(object sender, RoutedEventArgs e)
    {
        if ((sender as FrameworkElement)?.DataContext is TaskItem subtask)
            await ViewModel.DeleteSubtaskAsync(subtask);
    }

    private async void Subtask_KeyDown(object sender, KeyRoutedEventArgs e)
    {
        if (e.Key != VirtualKey.Enter || ViewModel.Selected is not { } row)
            return;

        e.Handled = true;
        var title = SubtaskBox.Text;
        SubtaskBox.Text = string.Empty;
        await ViewModel.AddSubtaskAsync(row, title);
    }

    private async void DeleteTask_Click(object sender, RoutedEventArgs e)
    {
        if (ViewModel.Selected is { } row)
            await ViewModel.DeleteAsync(new[] { row });
    }

    private async void FocusTask_Click(object sender, RoutedEventArgs e)
    {
        if (ViewModel.Selected is { } row)
            await FocusOnAsync(row);
    }

    private System.Threading.Tasks.Task FocusOnAsync(PlanRow row)
    {
        _focus.LinkTaskCommand.Execute(row.Task);
        (App.MainWindowInstance as MainWindow)?.NavigateToTag("Focus");
        return System.Threading.Tasks.Task.CompletedTask;
    }

    private static bool IsControlDown() =>
        InputKeyboardSource.GetKeyStateForCurrentThread(VirtualKey.Control).HasFlag(CoreVirtualKeyStates.Down);

    private static Visibility Visible(bool value) => value ? Visibility.Visible : Visibility.Collapsed;
}
