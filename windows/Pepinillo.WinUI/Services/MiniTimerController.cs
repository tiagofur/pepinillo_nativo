using Microsoft.UI.Windowing;
using Microsoft.UI.Xaml;
using Pepinillo.Core.Services;
using Pepinillo.Core.Utilities;
using Pepinillo.Core.ViewModels;
using Pepinillo.WinUI.Views;
using Windows.Graphics;

namespace Pepinillo.WinUI.Services;

/// <summary>Opens the mini timer where the user left it, on any monitor.</summary>
public sealed class MiniTimerController : IMiniTimerController
{
    private const int Margin = 16;

    private readonly FocusViewModel _focus;
    private readonly ISettingsService _settingsService;
    private MiniTimerWindow? _window;

    public MiniTimerController(FocusViewModel focus, ISettingsService settingsService)
    {
        _focus = focus;
        _settingsService = settingsService;
    }

    public bool IsOpen => _window != null;

    public async void Show()
    {
        if (_window != null)
        {
            _window.Activate();
            return;
        }

        var settings = await _settingsService.GetSettingsAsync();
        var window = new MiniTimerWindow(_focus, settings.CompactMiniTimerAlwaysOnTop);
        _window = window;
        window.Closed += OnClosed;

        var size = FloatingWindow.Pixels(window, MiniTimerWindow.Width, MiniTimerWindow.Height);
        var home = FloatingWindow.WorkArea(window);
        var place = new MiniTimerPlacement.Rect(
            settings.MiniTimerX ?? home.X + home.Width - size.Width - Margin,
            settings.MiniTimerY ?? home.Y + Margin,
            size.Width,
            size.Height);
        // The monitor it was on may be gone.
        var area = DisplayArea.GetFromPoint(new PointInt32(place.X, place.Y), DisplayAreaFallback.Nearest).WorkArea;
        place = MiniTimerPlacement.ClampToWorkArea(
            place, new MiniTimerPlacement.WorkArea(area.X, area.Y, area.Width, area.Height));
        window.AppWindow.MoveAndResize(new RectInt32(place.X, place.Y, place.Width, place.Height));
        window.Activate();
    }

    public void Hide() => _window?.Close();

    public void Toggle()
    {
        if (IsOpen)
            Hide();
        else
            Show();
    }

    public void Dispose() => Hide();

    private async void OnClosed(object sender, WindowEventArgs args)
    {
        var position = ((MiniTimerWindow)sender).AppWindow.Position;
        _window = null;
        var settings = await _settingsService.GetSettingsAsync();
        settings.MiniTimerX = position.X;
        settings.MiniTimerY = position.Y;
        await _settingsService.SaveSettingsAsync(settings);
    }
}
