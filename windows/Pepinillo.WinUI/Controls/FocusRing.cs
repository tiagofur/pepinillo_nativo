using System;
using System.Runtime.InteropServices.WindowsRuntime;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Automation.Peers;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media.Imaging;
using Windows.UI;

namespace Pepinillo.WinUI.Controls;

/// <summary>
/// Progress ring with the angular gradient of the macOS timer: faint at 12
/// o'clock, full color opposite. XAML has no conic brush, so the ring is drawn
/// into a bitmap at the screen's own resolution.
/// </summary>
public sealed partial class FocusRing : Grid
{
    private const double FaintAlpha = 0.4;
    private const double TrackAlpha = 0.18;

    private readonly Image _image = new() { Stretch = Microsoft.UI.Xaml.Media.Stretch.Fill };
    private WriteableBitmap? _bitmap;
    private double _progress = 1;
    private double _thickness = 13;
    private Color _color = Palette.Phase;

    public FocusRing()
    {
        Children.Add(_image);
        AutomationProperties.SetAccessibilityView(this, AccessibilityView.Raw);
        SizeChanged += (_, _) => Draw();
        Loaded += (_, _) =>
        {
            Palette.Changed += OnPaletteChanged;
            OnPaletteChanged(this, EventArgs.Empty);
        };
        Unloaded += (_, _) => Palette.Changed -= OnPaletteChanged;
    }

    /// <summary>Drawn part of the circle, 0 to 1, clockwise from the top.</summary>
    public double Progress
    {
        get => _progress;
        set
        {
            value = Math.Clamp(value, 0, 1);
            if (Math.Abs(value - _progress) < 0.0001)
                return;
            _progress = value;
            Draw();
        }
    }

    public double Thickness
    {
        get => _thickness;
        set
        {
            _thickness = value;
            Draw();
        }
    }

    private void OnPaletteChanged(object? sender, EventArgs e)
    {
        _color = Palette.Phase;
        Draw();
    }

    private void Draw()
    {
        var scale = XamlRoot?.RasterizationScale ?? 1;
        var size = (int)Math.Round(Math.Min(ActualWidth, ActualHeight) * scale);
        if (size < 8)
            return;

        if (_bitmap?.PixelWidth != size)
        {
            _bitmap = new WriteableBitmap(size, size);
            _image.Source = _bitmap;
        }

        var pixels = Render(size, _thickness * scale, _progress, _color);
        using (var stream = _bitmap.PixelBuffer.AsStream())
            stream.Write(pixels, 0, pixels.Length);
        _bitmap.Invalidate();
    }

    /// <summary>Premultiplied BGRA pixels of the ring.</summary>
    internal static byte[] Render(int size, double thickness, double progress, Color color)
    {
        var pixels = new byte[size * size * 4];
        var center = size / 2.0;
        var half = thickness / 2;
        var radius = center - half - 0.5;
        var sweep = progress * 2 * Math.PI;
        var full = progress >= 0.9999;
        var endX = center + radius * Math.Sin(sweep);
        var endY = center - radius * Math.Cos(sweep);
        var outer = radius + half + 1;
        var inner = Math.Max(0, radius - half - 1);

        for (var y = 0; y < size; y++)
        {
            var dy = y + 0.5 - center;
            for (var x = 0; x < size; x++)
            {
                var dx = x + 0.5 - center;
                var squared = dx * dx + dy * dy;
                if (squared > outer * outer || squared < inner * inner)
                    continue;

                var band = Coverage(half - Math.Abs(Math.Sqrt(squared) - radius));
                if (band <= 0)
                    continue;

                var angle = Math.Atan2(dx, -dy);
                if (angle < 0)
                    angle += 2 * Math.PI;

                double arc;
                if (progress <= 0.0001)
                    arc = 0;
                else if (full || angle <= sweep)
                    arc = band;
                else
                    arc = Math.Max(
                        Coverage(half - Distance(dx, dy, 0, -radius)),
                        Coverage(half - Distance(x + 0.5, y + 0.5, endX, endY)));

                // Past the end, the round caps take the tint of the tip they close.
                var tint = angle <= sweep || full ? angle : NearestTip(angle, sweep);
                var gradient = FaintAlpha + (1 - FaintAlpha) * (1 - Math.Abs(tint / Math.PI - 1));
                var alpha = arc * gradient + (1 - arc * gradient) * band * TrackAlpha;

                var i = (y * size + x) * 4;
                pixels[i] = (byte)(color.B * alpha);
                pixels[i + 1] = (byte)(color.G * alpha);
                pixels[i + 2] = (byte)(color.R * alpha);
                pixels[i + 3] = (byte)(255 * alpha);
            }
        }

        return pixels;
    }

    private static double Coverage(double inside) => Math.Clamp(inside + 0.5, 0, 1);

    private static double Distance(double x1, double y1, double x2, double y2) =>
        Math.Sqrt((x1 - x2) * (x1 - x2) + (y1 - y2) * (y1 - y2));

    private static double NearestTip(double angle, double sweep) =>
        angle - sweep < 2 * Math.PI - angle ? sweep : 0;
}
