using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Automation.Peers;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;

namespace Pepinillo.WinUI.Controls;

/// <summary>A shortcut drawn as keys: Ctrl + Alt + S.</summary>
public sealed partial class KeyCaps : StackPanel
{
    public KeyCaps(string chord)
    {
        Orientation = Orientation.Horizontal;
        Spacing = 4;
        AutomationProperties.SetName(this, chord);
        foreach (var key in chord.Split('+'))
        {
            var text = new TextBlock { Text = key, FontSize = 12, HorizontalAlignment = HorizontalAlignment.Center, VerticalAlignment = VerticalAlignment.Center };
            AutomationProperties.SetAccessibilityView(text, AccessibilityView.Raw);
            var cap = new Border
            {
                MinWidth = 28,
                Height = 26,
                Padding = new Thickness(7, 0, 7, 0),
                CornerRadius = new CornerRadius(4),
                BorderThickness = new Thickness(1, 1, 1, 2),
                Child = text
            };
            cap.Loaded += (_, _) => Paint(cap);
            cap.ActualThemeChanged += (_, _) => Paint(cap);
            Children.Add(cap);
        }
    }

    private static void Paint(Border cap)
    {
        cap.Background = ThemeHelper.Brush(cap, "ControlFillColorDefaultBrush");
        cap.BorderBrush = ThemeHelper.Brush(cap, "ControlStrongStrokeColorDefaultBrush") is SolidColorBrush stroke
            ? new SolidColorBrush(Palette.Fade(stroke.Color, 0.3))
            : null;
    }
}
