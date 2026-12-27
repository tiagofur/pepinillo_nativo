using System;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Automation.Peers;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;
using Microsoft.UI.Xaml.Media.Animation;
using Microsoft.UI.Xaml.Shapes;
using Pepinillo.Core.Models;
using Windows.UI;
using Windows.UI.ViewManagement;

namespace Pepinillo.WinUI.Controls;

/// <summary>
/// Soft color blobs behind the Focus stage, one per mode color, drifting over a
/// minute. They stay still when Windows animations are off.
/// </summary>
public sealed partial class AmbientBackground : Canvas
{
    private readonly Ellipse[] _blobs = new Ellipse[4];
    private readonly Storyboard _drift = new();

    public AmbientBackground()
    {
        IsHitTestVisible = false;
        AutomationProperties.SetAccessibilityView(this, AccessibilityView.Raw);
        for (var i = 0; i < _blobs.Length; i++)
        {
            _blobs[i] = new Ellipse { RenderTransform = new TranslateTransform() };
            Children.Add(_blobs[i]);
            AddDrift(_blobs[i], i);
        }

        SizeChanged += (_, _) => Arrange();
        ActualThemeChanged += (_, _) => Paint();
        Loaded += OnLoaded;
        Unloaded += OnUnloaded;
    }

    private void OnLoaded(object sender, RoutedEventArgs e)
    {
        Palette.Changed += OnPaletteChanged;
        Paint();
        if (new UISettings().AnimationsEnabled)
            _drift.Begin();
    }

    private void OnUnloaded(object sender, RoutedEventArgs e)
    {
        Palette.Changed -= OnPaletteChanged;
        _drift.Stop();
    }

    private void OnPaletteChanged(object? sender, EventArgs e) => Paint();

    private void Paint()
    {
        var opacity = ActualTheme == ElementTheme.Dark ? 0.26 : 0.16;
        var colors = new[]
        {
            Palette.Phase,
            Palette.ColorFor(FocusMode.Flowtime),
            Palette.ColorFor(FocusMode.TimeBlocking),
            Palette.Resource("StreakBrush").Color
        };
        for (var i = 0; i < _blobs.Length; i++)
            _blobs[i].Fill = Glow(colors[i], opacity);
    }

    private static RadialGradientBrush Glow(Color color, double opacity)
    {
        // Several stops follow a smooth falloff; two would leave a visible edge.
        var brush = new RadialGradientBrush();
        for (var step = 0; step <= 6; step++)
        {
            var t = step / 6.0;
            var falloff = (1 - t) * (1 - t) * (1 + 2 * t);
            brush.GradientStops.Add(new GradientStop { Offset = t, Color = Palette.Fade(color, opacity * falloff) });
        }

        return brush;
    }

    private void Arrange()
    {
        var size = Math.Max(ActualWidth, ActualHeight) * 0.95;
        var centers = new[] { (0.05, 0.12), (1.0, 0.45), (0.10, 1.0), (0.80, 1.05) };
        for (var i = 0; i < _blobs.Length; i++)
        {
            _blobs[i].Width = _blobs[i].Height = size;
            SetLeft(_blobs[i], ActualWidth * centers[i].Item1 - size / 2);
            SetTop(_blobs[i], ActualHeight * centers[i].Item2 - size / 2);
        }

        Clip = new RectangleGeometry { Rect = new Windows.Foundation.Rect(0, 0, ActualWidth, ActualHeight) };
    }

    private void AddDrift(Ellipse blob, int index)
    {
        foreach (var (property, distance) in new[] { ("X", index % 2 == 0 ? 90.0 : -90.0), ("Y", index < 2 ? 60.0 : -60.0) })
        {
            var animation = new DoubleAnimation
            {
                From = 0,
                To = distance,
                Duration = TimeSpan.FromSeconds(30),
                AutoReverse = true,
                RepeatBehavior = RepeatBehavior.Forever,
                EasingFunction = new SineEase { EasingMode = EasingMode.EaseInOut }
            };
            Storyboard.SetTarget(animation, blob.RenderTransform);
            Storyboard.SetTargetProperty(animation, property);
            _drift.Children.Add(animation);
        }
    }
}
