using System;
using System.Linq;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Automation.Peers;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;
using Microsoft.UI.Xaml.Shapes;
using Pepinillo.Core.Models;
using Pepinillo.Core.Utilities;

namespace Pepinillo.WinUI.Controls;

/// <summary>Focus time per day or week. Hover a bar for its date and total.</summary>
public sealed partial class FocusChart : Canvas
{
    private const double AxisWidth = 44;
    private const double LabelHeight = 24;
    private const double MaxBarWidth = 44;

    private FocusStatistics? _data;

    public FocusChart()
    {
        SizeChanged += (_, _) => Draw();
        ActualThemeChanged += (_, _) => Draw();
    }

    public void Show(FocusStatistics? data)
    {
        _data = data;
        AutomationProperties.SetName(this, data == null
            ? string.Empty
            : Loc.F("Chart.Summary", DurationText.FromSeconds(data.TotalSeconds)));
        Draw();
    }

    private void Draw()
    {
        Children.Clear();
        if (_data == null || ActualWidth < 120 || ActualHeight < 80)
            return;

        var culture = UiCulture.For(Loc.Service);
        var plotHeight = ActualHeight - LabelHeight;
        var plotWidth = ActualWidth - AxisWidth;
        var (top, step) = AxisScale(_data.Buckets.Max(b => b.Seconds) / 60);

        for (var minutes = 0; minutes <= top; minutes += step)
        {
            var y = 8 + (plotHeight - 8) * (1 - (double)minutes / top);
            Children.Add(new Line
            {
                X1 = AxisWidth,
                X2 = ActualWidth,
                Y1 = y,
                Y2 = y,
                StrokeThickness = 1,
                Stroke = Themed("DividerStrokeColorDefaultBrush")
            });
            var text = minutes % 60 == 0 ? $"{minutes / 60} h" : $"{minutes} min";
            AddLabel(minutes == 0 ? "0" : text, 0, y - 8, AxisWidth - 8, TextAlignment.Right);
        }

        var count = _data.Buckets.Count;
        var slot = plotWidth / count;
        var width = Math.Min(MaxBarWidth, slot * 0.64);
        var labelEvery = Math.Max(1, (int)Math.Ceiling(count / Math.Max(1, plotWidth / 64)));
        for (var i = 0; i < count; i++)
        {
            var bucket = _data.Buckets[i];
            var left = AxisWidth + slot * i;
            var height = (plotHeight - 8) * (bucket.Seconds / 60.0) / top;
            if (bucket.Seconds > 0)
                AddBar(left + (slot - width) / 2, plotHeight - Math.Max(3, height), width, Math.Max(3, height), bucket.IsCurrent);

            var title = count == 7
                ? UiCulture.Capitalize(bucket.StartLocal.ToString("dddd d", culture), culture)
                : bucket.StartLocal.ToString("d MMM", culture);
            AddHover(left, slot, plotHeight, $"{title}\n{DurationText.FromSeconds(bucket.Seconds)}");

            // Count from the end so the newest bar always has its label.
            if ((count - 1 - i) % labelEvery != 0)
                continue;
            var label = count == 7
                ? UiCulture.Capitalize(bucket.StartLocal.ToString("ddd", culture).TrimEnd('.'), culture)
                : bucket.StartLocal.ToString("d MMM", culture);
            AddLabel(label, left + slot / 2 - 32, plotHeight + 6, 64, TextAlignment.Center);
        }
    }

    /// <summary>Round axis top and gridline step, in minutes.</summary>
    private static (int Top, int Step) AxisScale(int maxMinutes)
    {
        foreach (var step in new[] { 15, 30, 60, 120, 180, 240, 300, 600, 1200, 2400 })
        {
            if (maxMinutes <= step * 4)
                return (Math.Max(2, (int)Math.Ceiling(maxMinutes / (double)step)) * step, step);
        }

        return (maxMinutes, maxMinutes);
    }

    private void AddBar(double x, double y, double width, double height, bool current)
    {
        var bar = new Border
        {
            Width = width,
            Height = height,
            CornerRadius = new CornerRadius(Math.Min(6, width / 3), Math.Min(6, width / 3), 0, 0),
            Background = Themed("AccentFillColorDefaultBrush"),
            Opacity = current ? 1 : 0.5
        };
        SetLeft(bar, x);
        SetTop(bar, y);
        Children.Add(bar);
    }

    private void AddHover(double x, double width, double height, string tip)
    {
        var area = new Rectangle { Width = width, Height = height, Fill = Palette.Resource("ClearBrush") };
        AutomationProperties.SetName(area, tip.Replace('\n', ' '));
        ToolTipService.SetToolTip(area, tip);
        area.PointerEntered += (_, _) => area.Fill = Themed("SubtleFillColorSecondaryBrush");
        area.PointerExited += (_, _) => area.Fill = Palette.Resource("ClearBrush");
        SetLeft(area, x);
        Children.Add(area);
    }

    private void AddLabel(string text, double x, double y, double width, TextAlignment alignment)
    {
        var label = new TextBlock
        {
            Text = text,
            FontSize = 12,
            Width = width,
            TextAlignment = alignment,
            Foreground = Themed("TextFillColorSecondaryBrush")
        };
        AutomationProperties.SetAccessibilityView(label, AccessibilityView.Raw);
        SetLeft(label, x);
        SetTop(label, y);
        Children.Add(label);
    }

    private Brush Themed(string key) => ThemeHelper.Brush(this, key);
}
