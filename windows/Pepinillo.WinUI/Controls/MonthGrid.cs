using System;
using System.Collections.Generic;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;
using Microsoft.UI.Xaml.Shapes;
using Pepinillo.Core.Models;
using Pepinillo.Core.Utilities;

namespace Pepinillo.WinUI.Controls;

/// <summary>Six weeks of days, tinted by focus time, with dots for blocks and due tasks.</summary>
public sealed partial class MonthGrid : Grid
{
    private const int DaysPerWeek = 7;

    private IReadOnlyList<CalendarMonthDay> _days = Array.Empty<CalendarMonthDay>();

    public MonthGrid()
    {
        for (var i = 0; i < DaysPerWeek; i++)
            ColumnDefinitions.Add(new ColumnDefinition());
        for (var i = 0; i < 7; i++)
            RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        ColumnSpacing = RowSpacing = 2;
        ActualThemeChanged += (_, _) => Draw();
    }

    public event EventHandler<DateTime>? DayInvoked;

    public void Show(IReadOnlyList<CalendarMonthDay> days)
    {
        _days = days;
        Draw();
    }

    private void Draw()
    {
        Children.Clear();
        if (_days.Count == 0)
            return;

        var culture = UiCulture.For(Loc.Service);
        for (var i = 0; i < DaysPerWeek; i++)
        {
            var name = new TextBlock
            {
                Text = culture.DateTimeFormat.GetShortestDayName(_days[i].Date.DayOfWeek),
                FontSize = 12,
                HorizontalAlignment = HorizontalAlignment.Center,
                Margin = new Thickness(0, 0, 0, 4),
                Foreground = ThemeHelper.Brush(this, "TextFillColorTertiaryBrush")
            };
            SetColumn(name, i);
            Children.Add(name);
        }

        for (var i = 0; i < _days.Count; i++)
        {
            var cell = Cell(_days[i]);
            SetColumn(cell, i % DaysPerWeek);
            SetRow(cell, i / DaysPerWeek + 1);
            Children.Add(cell);
        }
    }

    private Button Cell(CalendarMonthDay day)
    {
        var number = new TextBlock
        {
            Text = day.Date.Day.ToString(),
            FontSize = 13,
            HorizontalAlignment = HorizontalAlignment.Center,
            Opacity = day.IsInMonth ? 1 : 0.4,
            FontWeight = day.IsToday ? Microsoft.UI.Text.FontWeights.Bold : Microsoft.UI.Text.FontWeights.Normal
        };
        if (day.IsToday)
            number.Foreground = ThemeHelper.Brush(this, "AccentTextFillColorPrimaryBrush");

        var dots = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 3, HorizontalAlignment = HorizontalAlignment.Center, Height = 4 };
        if (day.HasBlocks)
            dots.Children.Add(Dot("TimeBlockBrush"));
        if (day.HasTasks)
            dots.Children.Add(Dot("StreakBrush"));

        var tint = Palette.ColorFor(FocusMode.Stopwatch);
        var button = new Button
        {
            Height = 40,
            Padding = new Thickness(0),
            HorizontalAlignment = HorizontalAlignment.Stretch,
            CornerRadius = new CornerRadius(6),
            BorderThickness = new Thickness(day.IsSelected ? 2 : 0),
            BorderBrush = ThemeHelper.Brush(this, "AccentFillColorDefaultBrush"),
            Background = day.FocusMinutes > 0
                ? new SolidColorBrush(Palette.Fade(tint, 0.10 + 0.32 * day.FocusLevel))
                : Palette.Resource("ClearBrush"),
            Content = new StackPanel { Spacing = 3, Children = { number, dots } }
        };
        var label = day.Date.ToString("D", UiCulture.For(Loc.Service));
        if (day.FocusMinutes > 0)
            label += $", {Loc.F("Calendar.FocusTotal", DurationText.FromMinutes(day.FocusMinutes))}";
        AutomationProperties.SetName(button, label);
        ToolTipService.SetToolTip(button, label);
        button.Click += (_, _) => DayInvoked?.Invoke(this, day.Date);
        return button;
    }

    private static Ellipse Dot(string brush) => new() { Width = 4, Height = 4, Fill = Palette.Resource(brush) };
}
