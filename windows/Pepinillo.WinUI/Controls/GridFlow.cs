using System;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;

namespace Pepinillo.WinUI.Controls;

/// <summary>Lays the children of a grid out in equal columns, wrapping into rows.</summary>
public static class GridFlow
{
    public static void Arrange(Grid grid, int columns)
    {
        if (grid.ColumnDefinitions.Count == columns)
            return;

        grid.ColumnDefinitions.Clear();
        grid.RowDefinitions.Clear();
        for (var i = 0; i < columns; i++)
            grid.ColumnDefinitions.Add(new ColumnDefinition());
        for (var i = 0; i < Math.Ceiling(grid.Children.Count / (double)columns); i++)
            grid.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });

        for (var i = 0; i < grid.Children.Count; i++)
        {
            Grid.SetColumn((FrameworkElement)grid.Children[i], i % columns);
            Grid.SetRow((FrameworkElement)grid.Children[i], i / columns);
        }
    }
}
