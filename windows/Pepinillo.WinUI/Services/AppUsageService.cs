using System;
using System.Collections.Generic;
using System.ComponentModel;
using System.Diagnostics;
using System.Linq;
using Microsoft.UI.Xaml;
using Pepinillo.Core.Utilities;

namespace Pepinillo.WinUI.Services;

/// <summary>
/// Opt-in: time in front of each program during focus. Kept for a week on this
/// computer, program names only, never window titles.
/// </summary>
public sealed class AppUsageService
{
    private const string FileName = "app-usage.json";
    private const int DaysKept = 7;

    private readonly DispatcherTimer _timer = new() { Interval = TimeSpan.FromSeconds(5) };
    private readonly Dictionary<uint, string?> _names = new();
    private Dictionary<string, Dictionary<string, int>> _days;
    private int _unsaved;

    public AppUsageService()
    {
        _days = AppData.Read<Dictionary<string, Dictionary<string, int>>>(FileName) ?? new();
        _timer.Tick += (_, _) => Sample();
    }

    /// <summary>Samples while a focus phase runs. Turning the preference off erases what was kept.</summary>
    public void Update(bool enabled, bool focusing)
    {
        if (!enabled && _days.Count > 0)
        {
            _days = new();
            AppData.Delete(FileName);
        }

        if (enabled && focusing)
        {
            _timer.Start();
        }
        else if (_timer.IsEnabled)
        {
            _timer.Stop();
            _names.Clear();
            Save();
        }
    }

    /// <summary>Programs with the most time this week, in minutes.</summary>
    public IReadOnlyList<(string Name, int Minutes)> Top(int count) => _days.Values
        .SelectMany(d => d)
        .GroupBy(p => p.Key)
        .Select(g => (Name: g.Key, Minutes: g.Sum(p => p.Value) / 60))
        .Where(p => p.Minutes > 0)
        .OrderByDescending(p => p.Minutes)
        .Take(count)
        .ToList();

    private void Sample()
    {
        NativeMethods.GetWindowThreadProcessId(NativeMethods.GetForegroundWindow(), out var id);
        if (id == 0 || id == Environment.ProcessId)
            return;

        if (!_names.TryGetValue(id, out var name))
            _names[id] = name = NameOf(id);
        if (name == null)
            return;

        var today = LocalDay.Today.ToString("yyyy-MM-dd");
        if (!_days.TryGetValue(today, out var apps))
            _days[today] = apps = new();
        apps[name] = apps.GetValueOrDefault(name) + (int)_timer.Interval.TotalSeconds;
        if (++_unsaved >= 12)
            Save();
    }

    private void Save()
    {
        _unsaved = 0;
        var oldest = LocalDay.Today.AddDays(1 - DaysKept).ToString("yyyy-MM-dd");
        foreach (var day in _days.Keys.Where(d => string.CompareOrdinal(d, oldest) < 0).ToList())
            _days.Remove(day);
        AppData.Write(FileName, _days);
    }

    private static string? NameOf(uint id)
    {
        try
        {
            using var process = Process.GetProcessById((int)id);
            try
            {
                var description = process.MainModule?.FileVersionInfo.FileDescription;
                return string.IsNullOrWhiteSpace(description) ? process.ProcessName : description.Trim();
            }
            catch (Win32Exception)
            {
                // Elevated programs do not let others read their file.
                return process.ProcessName;
            }
        }
        catch (Exception ex) when (ex is ArgumentException or InvalidOperationException)
        {
            // The program closed in between.
            return null;
        }
    }
}
