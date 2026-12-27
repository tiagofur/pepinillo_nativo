using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Pepinillo.Core.ViewModels;

namespace Pepinillo.WinUI.Controls;

/// <summary>A finished session in a list.</summary>
public sealed partial class SessionLine : UserControl
{
    public static readonly DependencyProperty RowProperty = DependencyProperty.Register(
        nameof(Row), typeof(object), typeof(SessionLine),
        new PropertyMetadata(null, (d, _) => ((SessionLine)d).Refresh()));

    public SessionLine() => InitializeComponent();

    public object? Row
    {
        get => GetValue(RowProperty);
        set => SetValue(RowProperty, value);
    }

    private void Refresh()
    {
        if (Row is not SessionRow row)
            return;

        Mark.Fill = Palette.Brush(row.Mode);
        TitleText.Text = row.Title;
        TimeText.Text = row.Duration;
        var detail = row.Title == row.ModeName ? row.When : $"{row.ModeName} · {row.When}";
        DetailText.Text = row.HasNote ? $"{detail} · {row.Note}" : detail;
    }
}
