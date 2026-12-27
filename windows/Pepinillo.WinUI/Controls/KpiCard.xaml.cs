using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;

namespace Pepinillo.WinUI.Controls;

/// <summary>One total with its label and a line of context.</summary>
public sealed partial class KpiCard : UserControl
{
    public static readonly DependencyProperty GlyphProperty = Register(nameof(Glyph), typeof(string), string.Empty);
    public static readonly DependencyProperty TintProperty = Register(nameof(Tint), typeof(Brush), null);
    public static readonly DependencyProperty LabelProperty = Register(nameof(Label), typeof(string), string.Empty);
    public static readonly DependencyProperty ValueProperty = Register(nameof(Value), typeof(string), string.Empty);
    public static readonly DependencyProperty DetailProperty = Register(nameof(Detail), typeof(string), string.Empty);

    public KpiCard() => InitializeComponent();

    public string Glyph
    {
        get => (string)GetValue(GlyphProperty);
        set => SetValue(GlyphProperty, value);
    }

    public Brush? Tint
    {
        get => (Brush?)GetValue(TintProperty);
        set => SetValue(TintProperty, value);
    }

    public string Label
    {
        get => (string)GetValue(LabelProperty);
        set => SetValue(LabelProperty, value);
    }

    public string Value
    {
        get => (string)GetValue(ValueProperty);
        set => SetValue(ValueProperty, value);
    }

    public string Detail
    {
        get => (string)GetValue(DetailProperty);
        set => SetValue(DetailProperty, value);
    }

    private static DependencyProperty Register(string name, System.Type type, object? value) =>
        DependencyProperty.Register(name, type, typeof(KpiCard), new PropertyMetadata(value));
}
