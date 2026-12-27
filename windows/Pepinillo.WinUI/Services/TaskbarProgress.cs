using System;
using System.Runtime.InteropServices;

namespace Pepinillo.WinUI.Services;

/// <summary>Session progress on the taskbar button.</summary>
internal sealed class TaskbarProgress
{
    private const int NoProgress = 0;
    private const int Normal = 2;
    private const int Paused = 8;

    private readonly IntPtr _window;
    private readonly ITaskbarList3? _taskbar;

    public TaskbarProgress(IntPtr window)
    {
        _window = window;
        try
        {
            _taskbar = (ITaskbarList3)new TaskbarList();
            _taskbar.HrInit();
        }
        catch (COMException)
        {
            // No taskbar in this shell (kiosk, server core).
        }
    }

    public void Show(double ratio, bool paused)
    {
        _taskbar?.SetProgressState(_window, paused ? Paused : Normal);
        _taskbar?.SetProgressValue(_window, (ulong)Math.Round(Math.Clamp(ratio, 0, 1) * 1000), 1000);
    }

    public void Clear() => _taskbar?.SetProgressState(_window, NoProgress);

    [ComImport]
    [Guid("ea1afb91-9e28-4b86-90e9-9e9f8a5eefaf")]
    [InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    private interface ITaskbarList3
    {
        void HrInit();
        void AddTab(IntPtr hwnd);
        void DeleteTab(IntPtr hwnd);
        void ActivateTab(IntPtr hwnd);
        void SetActiveAlt(IntPtr hwnd);
        void MarkFullscreenWindow(IntPtr hwnd, [MarshalAs(UnmanagedType.Bool)] bool fullscreen);

        [PreserveSig]
        int SetProgressValue(IntPtr hwnd, ulong completed, ulong total);

        [PreserveSig]
        int SetProgressState(IntPtr hwnd, int state);
    }

    [ComImport]
    [Guid("56fdf344-fd6d-11d0-958a-006097c9a090")]
    private class TaskbarList
    {
    }
}
