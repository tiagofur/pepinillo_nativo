using System;
using System.Linq;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Pepinillo.Core.Models;
using Pepinillo.Core.ViewModels;

namespace Pepinillo.WinUI;

/// <summary>Searchable flyout that links a task to the next session.</summary>
public static class TaskPicker
{
    public static void Show(FrameworkElement anchor, FocusViewModel focus)
    {
        var flyout = new Flyout { Placement = Microsoft.UI.Xaml.Controls.Primitives.FlyoutPlacementMode.Top };
        var search = new TextBox { PlaceholderText = Loc.T("Plan.Search") };
        var list = new ListView
        {
            SelectionMode = ListViewSelectionMode.None,
            IsItemClickEnabled = true,
            MaxHeight = 280,
            DisplayMemberPath = nameof(TaskItem.Title)
        };
        var empty = new TextBlock
        {
            Text = Loc.T("Focus.NoTasks"),
            TextWrapping = TextWrapping.Wrap,
            Opacity = 0.7,
            Margin = new Thickness(4, 8, 4, 8)
        };

        void Filter()
        {
            var query = search.Text.Trim();
            var tasks = focus.AvailableTasks
                .Where(t => query.Length == 0 || t.Title.Contains(query, StringComparison.CurrentCultureIgnoreCase))
                .ToList();
            list.ItemsSource = tasks;
            empty.Visibility = tasks.Count == 0 ? Visibility.Visible : Visibility.Collapsed;
        }

        search.TextChanged += (_, _) => Filter();
        list.ItemClick += (_, e) =>
        {
            focus.LinkTaskCommand.Execute((TaskItem)e.ClickedItem);
            flyout.Hide();
        };

        var panel = new StackPanel { Spacing = 8, Width = 320, Children = { search, list, empty } };
        if (focus.LinkedTaskId != null)
        {
            var clear = new HyperlinkButton { Content = Loc.T("Focus.Unlink") };
            clear.Click += (_, _) =>
            {
                focus.ClearLinkedTaskCommand.Execute(null);
                flyout.Hide();
            };
            panel.Children.Add(clear);
        }

        Filter();
        flyout.Content = panel;
        flyout.Opened += (_, _) => search.Focus(FocusState.Programmatic);
        flyout.ShowAt(anchor);
    }
}
