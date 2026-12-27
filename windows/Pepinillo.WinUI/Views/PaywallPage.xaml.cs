using System;
using Microsoft.Extensions.DependencyInjection;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Pepinillo.Core.ViewModels;
using Pepinillo.WinUI.Controls;

namespace Pepinillo.WinUI.Views;

/// <summary>The two paid plans.</summary>
public sealed partial class PaywallPage : Page
{
    private static readonly string[] PlusFeatures =
    {
        "Paywall.PlusModes", "Paywall.PlusTasks", "Paywall.PlusSubtasks",
        "Paywall.PlusStatistics", "Paywall.PlusThemes", "Paywall.PlusExport"
    };

    private static readonly string[] EverywhereFeatures =
    {
        "Paywall.EverywhereAll", "Paywall.EverywhereSync", "Paywall.EverywhereDevices"
    };

    public PaywallPage()
    {
        ViewModel = App.Services.GetRequiredService<PaywallViewModel>();
        InitializeComponent();
        Fill(PlusList, PlusFeatures);
        Fill(EverywhereList, EverywhereFeatures);
        Loaded += async (_, _) => await ViewModel.LoadAsync();
    }

    public PaywallViewModel ViewModel { get; }

    private static void Fill(StackPanel list, string[] keys)
    {
        foreach (var key in keys)
        {
            var row = new Grid { ColumnSpacing = 10 };
            row.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
            row.ColumnDefinitions.Add(new ColumnDefinition());
            row.Children.Add(new FontIcon { Glyph = "\uE73E", FontSize = 14, Margin = new Thickness(0, 3, 0, 0), VerticalAlignment = VerticalAlignment.Top, Foreground = Palette.Resource("StopwatchBrush") });
            var text = new TextBlock { Text = Loc.T(key), TextWrapping = TextWrapping.Wrap };
            Grid.SetColumn(text, 1);
            row.Children.Add(text);
            list.Children.Add(row);
        }
    }

    private void Page_SizeChanged(object sender, SizeChangedEventArgs e)
    {
        Body.Width = Math.Min(ActualWidth, 900);
        GridFlow.Arrange(Plans, ActualWidth >= 700 ? 2 : 1);
    }
}
