using Microsoft.Extensions.DependencyInjection;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Input;
using Pepinillo.Core.Utilities;
using Pepinillo.Core.ViewModels;
using Pepinillo.WinUI.Services;
using Windows.Graphics;
using Windows.System;

namespace Pepinillo.WinUI.Views;

/// <summary>One line over any program: type a task, press Enter.</summary>
public sealed partial class QuickCaptureWindow : Window
{
    private readonly PlanViewModel _plan = App.Services.GetRequiredService<PlanViewModel>();
    private bool _closing;

    public QuickCaptureWindow()
    {
        InitializeComponent();
        FloatingWindow.Setup(this, alwaysOnTop: true);
        var size = FloatingWindow.Pixels(this, 600, 104);
        var area = FloatingWindow.WorkArea(this);
        AppWindow.MoveAndResize(new RectInt32(
            area.X + (area.Width - size.Width) / 2, area.Y + area.Height / 5, size.Width, size.Height));
        Hint.Text = Loc.T("Capture.Hint");
        Root.Loaded += (_, _) => Input.Focus(FocusState.Programmatic);
        Closed += (_, _) => _closing = true;
        Activated += (_, e) =>
        {
            if (e.WindowActivationState == WindowActivationState.Deactivated && Input.Text.Length == 0)
                Dismiss();
        };
    }

    private void Input_TextChanged(object sender, TextChangedEventArgs e)
    {
        var parsed = NaturalDateParser.Parse(Input.Text, LocalDay.Today);
        Hint.Text = parsed.Date is { } date
            ? $"{parsed.Title} · {RelativeDay.Label(date, Loc.Service)}"
            : Loc.T("Capture.Hint");
    }

    private async void Input_KeyDown(object sender, KeyRoutedEventArgs e)
    {
        if (e.Key == VirtualKey.Escape)
        {
            Dismiss();
            return;
        }

        if (e.Key != VirtualKey.Enter || Input.Text.Trim().Length == 0)
            return;

        e.Handled = true;
        Input.IsEnabled = false;
        if (await _plan.CaptureAsync(Input.Text))
        {
            Dismiss();
            return;
        }

        // The plan limit blocks it: the text stays, to copy it or try again.
        Input.IsEnabled = true;
        Input.Focus(FocusState.Programmatic);
        Hint.Text = Loc.T("Capture.Limit");
    }

    private void Dismiss()
    {
        if (!_closing)
            Close();
    }
}
