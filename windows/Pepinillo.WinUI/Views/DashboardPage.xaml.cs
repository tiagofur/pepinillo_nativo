using System;
using System.Linq;
using Microsoft.Extensions.DependencyInjection;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Pepinillo.Core.ViewModels;
using Pepinillo.WinUI.Controls;

namespace Pepinillo.WinUI.Views;

/// <summary>The day at a glance.</summary>
public sealed partial class DashboardPage : Page
{
    private readonly FocusViewModel _focus = App.Services.GetRequiredService<FocusViewModel>();

    public DashboardPage()
    {
        ViewModel = App.Services.GetRequiredService<DashboardViewModel>();
        InitializeComponent();
        Loaded += async (_, _) =>
        {
            _focus.HistoryChanged += OnHistoryChanged;
            await LoadAsync();
        };
        Unloaded += (_, _) => _focus.HistoryChanged -= OnHistoryChanged;
    }

    public DashboardViewModel ViewModel { get; }

    private async void OnHistoryChanged(object? sender, EventArgs e) => await LoadAsync();

    private async System.Threading.Tasks.Task LoadAsync()
    {
        await ViewModel.LoadAsync();
        Chart.Show(ViewModel.Week);
        RecentEmpty.Visibility = ViewModel.HasRecent ? Visibility.Collapsed : Visibility.Visible;

        var next = ViewModel.NextTask;
        NextTitle.Text = next?.Title ?? Loc.T("Dashboard.NoNextTitle");
        NextDetail.Text = next == null
            ? Loc.T("Dashboard.NoNextBody")
            : string.Join(" · ", new[] { next.DueText, next.PriorityText, next.EnergyText }.Where(t => t.Length > 0));
        NextButton.Content = Loc.T(next == null ? "Dashboard.AddTask" : "Plan.FocusOnTask");
        NextButton.IsEnabled = next == null || !_focus.IsSessionActive;
    }

    private void Next_Click(object sender, RoutedEventArgs e)
    {
        var main = App.MainWindowInstance as MainWindow;
        if (ViewModel.NextTask is { } next)
        {
            _focus.LinkTaskCommand.Execute(next.Task);
            main?.NavigateToTag("Focus");
        }
        else
        {
            main?.NavigateToTag("PlanToday");
        }
    }

    private void Page_SizeChanged(object sender, SizeChangedEventArgs e)
    {
        GridFlow.Arrange(Kpis, ActualWidth >= 900 ? 4 : 2);
        GridFlow.Arrange(Bottom, ActualWidth >= 760 ? 2 : 1);
    }
}
