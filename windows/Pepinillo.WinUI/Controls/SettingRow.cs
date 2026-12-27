using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Controls;

namespace Pepinillo.WinUI.Controls;

/// <summary>One preference: icon, title, explanation and its control on the right.</summary>
public sealed partial class SettingRow : ContentControl
{
    public SettingRow(string glyph, string title, string? description, FrameworkElement control)
    {
        HorizontalAlignment = HorizontalAlignment.Stretch;
        HorizontalContentAlignment = HorizontalAlignment.Stretch;
        IsTabStop = false;

        var grid = new Grid { ColumnSpacing = 16, MinHeight = 40 };
        grid.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
        grid.ColumnDefinitions.Add(new ColumnDefinition());
        grid.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
        grid.Children.Add(new FontIcon { Glyph = glyph, FontSize = 18, Width = 24 });

        var text = new StackPanel { VerticalAlignment = VerticalAlignment.Center };
        text.Children.Add(new TextBlock { Text = title, TextWrapping = TextWrapping.Wrap });
        if (description != null)
        {
            text.Children.Add(new TextBlock
            {
                Text = description,
                Style = (Style)Application.Current.Resources["SmallSecondary"],
                TextWrapping = TextWrapping.Wrap
            });
        }

        Grid.SetColumn(text, 1);
        grid.Children.Add(text);

        control.VerticalAlignment = VerticalAlignment.Center;
        var labelled = control is Grid { Children: [FrameworkElement first, ..] } ? first : control;
        if (labelled is not (Button or Panel))
            AutomationProperties.SetName(labelled, title);
        Grid.SetColumn(control, 2);
        grid.Children.Add(control);

        Content = new Border
        {
            Style = (Style)Application.Current.Resources["Card"],
            CornerRadius = new CornerRadius(8),
            Padding = new Thickness(16, 12, 16, 12),
            Child = grid
        };
    }
}
