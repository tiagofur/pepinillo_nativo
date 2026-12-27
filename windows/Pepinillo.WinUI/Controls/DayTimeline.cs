using System;
using System.Collections.Generic;
using System.Linq;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Input;
using Microsoft.UI.Xaml.Media;
using Microsoft.UI.Xaml.Shapes;
using Pepinillo.Core.Models;
using Pepinillo.Core.Utilities;
using Pepinillo.Core.ViewModels;

namespace Pepinillo.WinUI.Controls;

/// <summary>
/// One day as a 24-hour column: planned blocks on the left, finished sessions
/// on the right, and a line at the current time. Click an empty hour to plan.
/// </summary>
public sealed partial class DayTimeline : Canvas
{
    public const double HourHeight = 60;
    private const double Gutter = 64;
    private const double MinimumHeight = 26;

    private IReadOnlyList<CalendarBlockRow> _blocks = Array.Empty<CalendarBlockRow>();
    private IReadOnlyList<SessionRow> _sessions = Array.Empty<SessionRow>();
    private bool _isToday;

    public DayTimeline()
    {
        Height = HourHeight * 24 + 16;
        Background = Palette.Resource("ClearBrush");
        SizeChanged += (_, _) => Draw();
        ActualThemeChanged += (_, _) => Draw();
        Tapped += OnTapped;
    }

    /// <summary>An empty spot was clicked: minute of the day, on the half hour.</summary>
    public event EventHandler<int>? SlotInvoked;

    public event EventHandler<CalendarBlockRow>? BlockInvoked;

    public void Show(IReadOnlyList<CalendarBlockRow> blocks, IReadOnlyList<SessionRow> sessions, bool isToday)
    {
        _blocks = blocks;
        _sessions = sessions;
        _isToday = isToday;
        Draw();
    }

    /// <summary>Scroll offset that shows the first thing of the day, or the working hours.</summary>
    public double FirstOffset()
    {
        var first = _blocks.Select(b => b.StartMinuteOfDay)
            .Concat(_sessions.Select(s => (int)s.StartLocal.TimeOfDay.TotalMinutes))
            .DefaultIfEmpty(8 * 60)
            .Min();
        return Math.Max(0, (first - 45) / 60.0 * HourHeight);
    }

    private void Draw()
    {
        Children.Clear();
        if (ActualWidth < 200)
            return;

        var culture = UiCulture.For(Loc.Service);
        for (var hour = 0; hour < 24; hour++)
        {
            var y = Y(hour * 60);
            var label = new TextBlock
            {
                Text = DateTime.Today.AddHours(hour).ToString("t", culture),
                FontSize = 12,
                Width = Gutter - 12,
                TextAlignment = TextAlignment.Right,
                Foreground = ThemeHelper.Brush(this, "TextFillColorTertiaryBrush")
            };
            Place(label, 0, y - 8);
            Children.Add(new Line
            {
                X1 = Gutter,
                X2 = ActualWidth,
                Y1 = y,
                Y2 = y,
                StrokeThickness = 1,
                Stroke = ThemeHelper.Brush(this, "DividerStrokeColorDefaultBrush")
            });
        }

        var width = ActualWidth - Gutter;
        var blockWidth = _sessions.Count > 0 ? width * 0.62 : width;
        foreach (var (block, column, columns) in Columns(_blocks, b => (b.StartMinuteOfDay, b.DurationMinutes)))
        {
            var each = blockWidth / columns;
            AddBlock(block, Gutter + 4 + each * column, each - 8);
        }

        var sessionLeft = _blocks.Count > 0 ? Gutter + blockWidth : Gutter;
        foreach (var (session, column, columns) in Columns(_sessions, s => ((int)s.StartLocal.TimeOfDay.TotalMinutes, s.Minutes)))
        {
            var each = (ActualWidth - sessionLeft) / columns;
            AddSession(session, sessionLeft + 4 + each * column, each - 8);
        }

        if (_isToday)
            AddNow();
    }

    /// <summary>Splits overlapping items into side-by-side columns.</summary>
    private static IEnumerable<(T Item, int Column, int Columns)> Columns<T>(IEnumerable<T> items, Func<T, (int Start, int Length)> span)
    {
        // Short items are drawn taller than their time, so they overlap sooner.
        const int visibleMinutes = (int)(MinimumHeight / HourHeight * 60) + 2;
        var group = new List<(T Item, int Column, int End)>();
        var groupEnd = 0;
        foreach (var item in items.OrderBy(i => span(i).Start))
        {
            var (start, length) = span(item);
            var end = start + Math.Max(visibleMinutes, length);
            if (group.Count > 0 && start >= groupEnd)
            {
                foreach (var placed in Flush(group))
                    yield return placed;
                group.Clear();
            }

            var column = 0;
            while (group.Any(g => g.Column == column && g.End > start))
                column++;
            group.Add((item, column, end));
            groupEnd = Math.Max(groupEnd, end);
        }

        foreach (var placed in Flush(group))
            yield return placed;
    }

    private static IEnumerable<(T, int, int)> Flush<T>(List<(T Item, int Column, int End)> group)
    {
        var columns = group.Count == 0 ? 1 : group.Max(g => g.Column) + 1;
        return group.Select(g => (g.Item, g.Column, columns)).ToList();
    }

    private void AddBlock(CalendarBlockRow block, double x, double width)
    {
        var height = Math.Max(MinimumHeight, block.DurationMinutes / 60.0 * HourHeight - 3);
        var button = new Button
        {
            Width = Math.Max(40, width),
            Height = height,
            Padding = new Thickness(0),
            CornerRadius = new CornerRadius(6),
            BorderThickness = new Thickness(0),
            HorizontalContentAlignment = HorizontalAlignment.Stretch,
            VerticalContentAlignment = VerticalAlignment.Stretch,
            Background = new SolidColorBrush(Palette.Fade(Palette.ColorFor(FocusMode.TimeBlocking), 0.18)),
            Content = Card(Palette.Brush(FocusMode.TimeBlocking), block.Title, block.TimeRangeLabel, height)
        };
        AutomationProperties.SetName(button, $"{block.Title}, {block.TimeRangeLabel}");
        ToolTipService.SetToolTip(button, $"{block.Title}\n{block.TimeRangeLabel}");
        button.Click += (_, _) => BlockInvoked?.Invoke(this, block);
        Place(button, x, Y(block.StartMinuteOfDay) + 1);
    }

    private void AddSession(SessionRow session, double x, double width)
    {
        var height = Math.Max(MinimumHeight, session.Minutes / 60.0 * HourHeight - 3);
        var card = new Border
        {
            Width = Math.Max(40, width),
            Height = height,
            CornerRadius = new CornerRadius(6),
            BorderThickness = new Thickness(1),
            BorderBrush = new SolidColorBrush(Palette.Fade(Palette.ColorFor(session.Mode), 0.45)),
            Child = Card(Palette.Brush(session.Mode), session.Title, session.Duration, height)
        };
        AutomationProperties.SetName(card, $"{session.ModeName}, {session.Title}, {session.Duration}");
        ToolTipService.SetToolTip(card, $"{session.Title}\n{session.When} · {session.Duration}");
        Place(card, x, Y((int)session.StartLocal.TimeOfDay.TotalMinutes) + 1);
    }

    private static Grid Card(Brush tint, string title, string detail, double height)
    {
        var grid = new Grid { ColumnSpacing = 8 };
        grid.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(4) });
        grid.ColumnDefinitions.Add(new ColumnDefinition());
        grid.Children.Add(new Rectangle { Fill = tint });

        var text = new StackPanel { VerticalAlignment = height < 44 ? VerticalAlignment.Center : VerticalAlignment.Top };
        if (height >= 44)
            text.Margin = new Thickness(0, 6, 6, 0);
        text.Children.Add(new TextBlock
        {
            Text = height < 44 ? $"{title} · {detail}" : title,
            FontSize = 12,
            FontWeight = Microsoft.UI.Text.FontWeights.SemiBold,
            TextTrimming = TextTrimming.CharacterEllipsis
        });
        if (height >= 44)
            text.Children.Add(new TextBlock { Text = detail, FontSize = 12, Opacity = 0.75, TextTrimming = TextTrimming.CharacterEllipsis });
        Grid.SetColumn(text, 1);
        grid.Children.Add(text);
        return grid;
    }

    private void AddNow()
    {
        var y = Y((int)DateTime.Now.TimeOfDay.TotalMinutes);
        var danger = Palette.Resource("DangerBrush");
        Children.Add(new Line { X1 = Gutter, X2 = ActualWidth, Y1 = y, Y2 = y, StrokeThickness = 2, Stroke = danger, IsHitTestVisible = false });
        Place(new Ellipse { Width = 10, Height = 10, Fill = danger, IsHitTestVisible = false }, Gutter - 5, y - 5);
    }

    private void OnTapped(object sender, TappedRoutedEventArgs e)
    {
        if (!ReferenceEquals(e.OriginalSource, this))
            return;

        var minute = (int)((e.GetPosition(this).Y - 8) / HourHeight * 60);
        SlotInvoked?.Invoke(this, Math.Clamp(minute / 30 * 30, 0, 23 * 60 + 30));
    }

    private static double Y(int minute) => 8 + minute / 60.0 * HourHeight;

    private void Place(UIElement element, double x, double y)
    {
        SetLeft(element, x);
        SetTop(element, y);
        Children.Add(element);
    }
}
