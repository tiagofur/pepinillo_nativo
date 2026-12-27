using System;
using Microsoft.UI.Composition.SystemBackdrops;
using Microsoft.UI.Input;
using Microsoft.UI.Windowing;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Media;
using Pepinillo.WinUI.Services;
using Windows.Foundation;
using Windows.Graphics;
using WinRT.Interop;

namespace Pepinillo.WinUI;

/// <summary>Setup shared by the small windows: no title bar, rounded, over the rest.</summary>
internal static class FloatingWindow
{
    private const int CornerPreference = 33; // DWMWA_WINDOW_CORNER_PREFERENCE
    private const int Rounded = 2;

    public static void Setup(Window window, bool alwaysOnTop)
    {
        var presenter = OverlappedPresenter.Create();
        presenter.SetBorderAndTitleBar(true, false);
        presenter.IsResizable = presenter.IsMaximizable = presenter.IsMinimizable = false;
        presenter.IsAlwaysOnTop = alwaysOnTop;
        window.AppWindow.SetPresenter(presenter);
        window.AppWindow.IsShownInSwitchers = false;
        window.AppWindow.SetIcon("Assets/TrayIcon.ico");

        var rounded = Rounded;
        _ = NativeMethods.DwmSetWindowAttribute(Handle(window), CornerPreference, ref rounded, sizeof(int));

        if (DesktopAcrylicController.IsSupported())
            window.SystemBackdrop = new DesktopAcrylicBackdrop();
        else if (window.Content is Microsoft.UI.Xaml.Controls.Panel root)
            root.Background = ThemeHelper.Brush(root, "SolidBackgroundFillColorBaseBrush");

        ThemeHelper.Apply(window);
        void Follow(object? sender, EventArgs e) => ThemeHelper.Apply(window);
        ThemeHelper.ThemeChanged += Follow;
        window.Closed += (_, _) => ThemeHelper.ThemeChanged -= Follow;
    }

    /// <summary>Lets the user move the window from an area of its content.</summary>
    public static void SetDragArea(Window window, Rect area)
    {
        var scale = Scale(window);
        InputNonClientPointerSource.GetForWindowId(window.AppWindow.Id).SetRegionRects(
            NonClientRegionKind.Caption,
            new[]
            {
                new RectInt32(
                    (int)(area.X * scale),
                    (int)(area.Y * scale),
                    (int)(area.Width * scale),
                    (int)(area.Height * scale))
            });
    }

    public static double Scale(Window window) => NativeMethods.GetDpiForWindow(Handle(window)) / 96.0;

    public static SizeInt32 Pixels(Window window, double width, double height)
    {
        var scale = Scale(window);
        // The size asked for is the content; Windows adds an invisible border around it.
        var border = window.AppWindow.Size.Width - window.AppWindow.ClientSize.Width;
        var bottom = window.AppWindow.Size.Height - window.AppWindow.ClientSize.Height;
        return new SizeInt32((int)Math.Round(width * scale) + border, (int)Math.Round(height * scale) + bottom);
    }

    public static RectInt32 WorkArea(Window window) =>
        DisplayArea.GetFromWindowId(window.AppWindow.Id, DisplayAreaFallback.Primary).WorkArea;

    public static void BringToFront(Window window)
    {
        window.Activate();
        NativeMethods.SetForegroundWindow(Handle(window));
    }

    private static IntPtr Handle(Window window) => WindowNative.GetWindowHandle(window);
}
