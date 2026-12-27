using System;
using Microsoft.UI.Xaml;
using Pepinillo.Core.ViewModels;

namespace Pepinillo.WinUI.Services;

/// <summary>System-wide shortcuts, active while the app runs in the background.</summary>
public interface IGlobalHotkeyService : IDisposable
{
    event EventHandler<HotkeySlot>? Pressed;

    /// <summary>The computer is about to sleep.</summary>
    event EventHandler? Suspending;

    void Initialize(Window mainWindow);

    /// <summary>Registers the shortcuts saved in Settings again.</summary>
    void RefreshFromSettings();

    /// <summary>Releases every shortcut, so Settings can record a new one.</summary>
    void Suspend();

    /// <summary>False when another program owns the combination.</summary>
    bool IsActive(HotkeySlot slot);
}
