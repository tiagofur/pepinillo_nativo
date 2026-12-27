using System;
using System.Collections.Generic;
using System.ComponentModel;
using System.IO;
using Microsoft.Extensions.DependencyInjection;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Pepinillo.Core.Models;
using Pepinillo.Core.ViewModels;
using Pepinillo.WinUI.Controls;
using Pepinillo.WinUI.Services;
using Windows.Storage.Pickers;

namespace Pepinillo.WinUI.Views;

/// <summary>Totals by week, month or year, reviews, achievements, history and export.</summary>
public sealed partial class StatisticsPage : Page
{
    public StatisticsPage()
    {
        ViewModel = App.Services.GetRequiredService<StatisticsViewModel>();
        Reflect = App.Services.GetRequiredService<AnalyticsViewModel>();
        InitializeComponent();
        Loaded += OnLoaded;
        Unloaded += OnUnloaded;
    }

    public StatisticsViewModel ViewModel { get; }

    public AnalyticsViewModel Reflect { get; }

    private async void OnLoaded(object sender, RoutedEventArgs e)
    {
        ViewModel.PremiumFeatureRequested += OnPremium;
        Reflect.PremiumFeatureRequested += OnPremium;
        Reflect.ExportFileReady += OnExportReady;
        Reflect.PropertyChanged += OnReflectChanged;
        await Reflect.LoadAsync();
        await ViewModel.LoadAsync();
        Refresh();
    }

    private void OnUnloaded(object sender, RoutedEventArgs e)
    {
        ViewModel.PremiumFeatureRequested -= OnPremium;
        Reflect.PremiumFeatureRequested -= OnPremium;
        Reflect.ExportFileReady -= OnExportReady;
        Reflect.PropertyChanged -= OnReflectChanged;
    }

    private void Refresh()
    {
        WeekSegment.IsChecked = ViewModel.Range == StatisticsRange.Week;
        MonthSegment.IsChecked = ViewModel.Range == StatisticsRange.Month;
        YearSegment.IsChecked = ViewModel.Range == StatisticsRange.Year;
        Chart.Show(ViewModel.Data);
        ModesEmpty.Visibility = HistoryEmpty.Visibility = Visible(ViewModel.IsEmpty);
        WeeklyText.Text = Review(Reflect.WeeklyReview, "Statistics.WeeklyLocked");
        MonthlyText.Text = Review(Reflect.MonthlyReview, "Statistics.MonthlyLocked");
        ReviewUpgrade.Visibility = Visible(Reflect.ShowReviewPaywallTeaser);

        var apps = App.Services.GetRequiredService<AppUsageService>().Top(8);
        AppsCard.Visibility = Visible(apps.Count > 0);
        Apps.Children.Clear();
        foreach (var (name, minutes) in apps)
            Apps.Children.Add(AppLine(name, minutes));
    }

    private static string Review(PeriodReviewSummary? review, string lockedKey)
    {
        if (review == null)
            return string.Empty;
        if (review.IsLocked)
            return Loc.T(lockedKey);

        return Loc.F("Statistics.Review",
            review.FocusHours.ToString("0.#"),
            review.SessionCount,
            review.PreviousFocusHours.ToString("0.#"));
    }

    private static Grid AppLine(string name, int minutes)
    {
        var line = new Grid { Padding = new Thickness(0, 6, 0, 6) };
        line.Children.Add(new TextBlock { Text = name });
        line.Children.Add(new TextBlock
        {
            Text = Core.Utilities.DurationText.FromMinutes(minutes),
            HorizontalAlignment = HorizontalAlignment.Right
        });
        return line;
    }

    private async void Range_Click(object sender, RoutedEventArgs e)
    {
        await ViewModel.SelectRangeAsync(Enum.Parse<StatisticsRange>((string)((FrameworkElement)sender).Tag));
        Refresh();
    }

    private void OnPremium(object? sender, string feature) =>
        (App.MainWindowInstance as MainWindow)?.NavigateToTag("Paywall");

    private void OnReflectChanged(object? sender, PropertyChangedEventArgs e)
    {
        if (e.PropertyName != nameof(AnalyticsViewModel.ExportStatusMessage))
            return;

        ExportBar.Message = Reflect.ExportStatusMessage;
        ExportBar.IsOpen = Reflect.ExportStatusMessage.Length > 0;
    }

    private async void OnExportReady(object? sender, (string Extension, string SuggestedName, byte[] Bytes) file)
    {
        var picker = new FileSavePicker
        {
            SuggestedStartLocation = PickerLocationId.DocumentsLibrary,
            SuggestedFileName = Path.GetFileNameWithoutExtension(file.SuggestedName)
        };
        picker.FileTypeChoices.Add(file.Extension.ToUpperInvariant(), new List<string> { "." + file.Extension });
        WinRT.Interop.InitializeWithWindow.Initialize(
            picker, WinRT.Interop.WindowNative.GetWindowHandle(App.MainWindowInstance));
        try
        {
            if (await picker.PickSaveFileAsync() is not { } target)
            {
                ExportBar.IsOpen = false;
                return;
            }

            await File.WriteAllBytesAsync(target.Path, file.Bytes);
            ExportBar.Severity = InfoBarSeverity.Success;
            ExportBar.Message = Loc.F("Statistics.Saved", target.Path);
        }
        catch (Exception ex)
        {
            ExportBar.Severity = InfoBarSeverity.Error;
            ExportBar.Message = Loc.F("Settings.SaveFailed", ex.Message);
        }

        ExportBar.IsOpen = true;
    }

    private void Page_SizeChanged(object sender, SizeChangedEventArgs e)
    {
        GridFlow.Arrange(Kpis, ActualWidth >= 900 ? 4 : 2);
        GridFlow.Arrange(Split, ActualWidth >= 760 ? 2 : 1);
    }

    private static Visibility Visible(bool value) => value ? Visibility.Visible : Visibility.Collapsed;
}
