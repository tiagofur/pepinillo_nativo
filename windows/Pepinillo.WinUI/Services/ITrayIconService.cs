using System;

namespace Pepinillo.WinUI.Services;

/// <summary>Notification-area icon with its menu.</summary>
public interface ITrayIconService : IDisposable
{
    event EventHandler? OpenRequested;

    event EventHandler? PanelRequested;

    event EventHandler? CaptureRequested;

    event EventHandler? ExitRequested;

    void Initialize();

    /// <summary>Rewrites the menu after a language change.</summary>
    void RefreshTexts();
}
