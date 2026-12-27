using System;
using System.Collections.Generic;
using Microsoft.UI.Xaml;
using Pepinillo.Core.Models;
using Pepinillo.Core.Services;
using Pepinillo.Core.Utilities;
using Pepinillo.Core.ViewModels;
using WinRT.Interop;

namespace Pepinillo.WinUI.Services;

/// <summary>
/// <c>RegisterHotKey</c> plus a window subclass that receives <c>WM_HOTKEY</c>.
/// A combination that another program owns is skipped; the rest still work.
/// </summary>
public sealed class GlobalHotkeyService : IGlobalHotkeyService
{
    private const int FirstId = 0x1001;

    private readonly ISettingsService _settingsService;
    private readonly NativeMethods.SubclassProc _subclassProc;
    private readonly HashSet<HotkeySlot> _active = new();
    private IntPtr _hwnd;
    private bool _subclassed;

    public GlobalHotkeyService(ISettingsService settingsService)
    {
        _settingsService = settingsService;
        // The native side keeps a raw pointer: the delegate must stay alive.
        _subclassProc = OnMessage;
    }

    public event EventHandler<HotkeySlot>? Pressed;

    public event EventHandler? Suspending;

    public void Initialize(Window mainWindow)
    {
        _hwnd = WindowNative.GetWindowHandle(mainWindow);
        _subclassed = NativeMethods.SetWindowSubclass(_hwnd, _subclassProc, NativeMethods.SubclassId, 0);
        RefreshFromSettings();
    }

    public async void RefreshFromSettings()
    {
        if (_hwnd == IntPtr.Zero)
            return;

        var settings = await _settingsService.GetSettingsAsync();
        Suspend();
        foreach (var slot in Enum.GetValues<HotkeySlot>())
        {
            if (HotkeyChordParser.TryParse(Chord(settings, slot), out var chord)
                && NativeMethods.RegisterHotKey(_hwnd, FirstId + (int)slot, Modifiers(chord), chord.Key))
                _active.Add(slot);
        }
    }

    public void Suspend()
    {
        foreach (var slot in _active)
            NativeMethods.UnregisterHotKey(_hwnd, FirstId + (int)slot);
        _active.Clear();
    }

    public bool IsActive(HotkeySlot slot) => _active.Contains(slot);

    public void Dispose()
    {
        if (_hwnd == IntPtr.Zero)
            return;

        Suspend();
        if (_subclassed)
            NativeMethods.RemoveWindowSubclass(_hwnd, _subclassProc, NativeMethods.SubclassId);
        _hwnd = IntPtr.Zero;
    }

    private nint OnMessage(IntPtr hWnd, uint message, nint wParam, nint lParam, nuint id, nuint data)
    {
        if (message == NativeMethods.WM_HOTKEY)
        {
            Pressed?.Invoke(this, (HotkeySlot)((int)wParam - FirstId));
            return 0;
        }

        if (message == NativeMethods.WM_POWERBROADCAST && wParam == NativeMethods.PBT_APMSUSPEND)
            Suspending?.Invoke(this, EventArgs.Empty);

        return NativeMethods.DefSubclassProc(hWnd, message, wParam, lParam);
    }

    private static string Chord(UserSettings settings, HotkeySlot slot) => slot switch
    {
        HotkeySlot.PlayPause => settings.PlayPauseHotkey,
        HotkeySlot.Skip => settings.SkipHotkey,
        HotkeySlot.Stop => settings.StopHotkey,
        HotkeySlot.MiniTimer => settings.MiniTimerHotkey,
        HotkeySlot.QuickCapture => settings.QuickCaptureHotkey,
        _ => settings.OpenWindowHotkey
    };

    private static uint Modifiers(HotkeyChord chord)
    {
        var modifiers = NativeMethods.MOD_NOREPEAT;
        if (chord.Win) modifiers |= NativeMethods.MOD_WIN;
        if (chord.Shift) modifiers |= NativeMethods.MOD_SHIFT;
        if (chord.Ctrl) modifiers |= NativeMethods.MOD_CONTROL;
        if (chord.Alt) modifiers |= NativeMethods.MOD_ALT;
        return modifiers;
    }
}
