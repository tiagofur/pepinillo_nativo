using System;
using System.Collections.Generic;
using System.Linq;
using System.Threading.Tasks;
using CommunityToolkit.Mvvm.ComponentModel;
using CommunityToolkit.Mvvm.Input;
using Pepinillo.Core.Models;
using Pepinillo.Core.Services;
using Pepinillo.Core.Utilities;

namespace Pepinillo.Core.ViewModels;

/// <summary>A global shortcut the user can change.</summary>
public enum HotkeySlot
{
    PlayPause,
    Skip,
    Stop,
    MiniTimer,
    QuickCapture,
    OpenWindow
}

/// <summary>Preferences. Every change saves at once through <see cref="ApplyAsync"/>.</summary>
public partial class SettingsViewModel : ObservableObject
{
    private readonly ISettingsService _settingsService;
    private readonly ILocalizationService? _localizer;
    private readonly IEntitlementService? _entitlements;
    private readonly IFocusAssistService? _focusAssist;

    /// <summary>
    /// Raised after settings are saved so the shell can apply theme / OS intent flags.
    /// </summary>
    public event EventHandler<UserSettings>? SettingsSaved;

    /// <summary>Raised when a premium theme is selected on free tier (shell navigates to paywall).</summary>
    public event EventHandler<string>? PremiumFeatureRequested;

    /// <summary>Raised after the user asks to replay first-run onboarding (shell navigates).</summary>
    public event EventHandler? OnboardingReplayRequested;

    [ObservableProperty]
    private UserSettings _settings = new();

    [ObservableProperty]
    private string _statusMessage = string.Empty;

    /// <summary>
    /// Non-empty when the last theme pick was blocked by free-tier limits.
    /// </summary>
    [ObservableProperty]
    private string _paywallFeatureHint = string.Empty;

    /// <summary>Honest Focus Assist / DND diagnostic from the platform service.</summary>
    [ObservableProperty]
    private string _focusAssistStatus = string.Empty;

    public static IReadOnlyList<string> LanguageOptions { get; } = new[] { "en", "es", "pt" };

    public SettingsViewModel(
        ISettingsService settingsService,
        ILocalizationService? localizer = null,
        IEntitlementService? entitlements = null,
        IFocusAssistService? focusAssist = null)
    {
        _settingsService = settingsService;
        _localizer = localizer;
        _entitlements = entitlements;
        _focusAssist = focusAssist;
    }

    public async Task LoadAsync()
    {
        Settings = await _settingsService.GetSettingsAsync();
        var theme = AppThemeCatalog.Normalize(Settings.SelectedTheme);
        if (!CanUseTheme(theme))
        {
            // Premium theme stored but the plan lapsed.
            theme = "System";
            Settings.SelectedTheme = theme;
        }

        _localizer?.SetLanguage(Settings.PreferredLanguage);
        StatusMessage = string.Empty;
        PaywallFeatureHint = string.Empty;
        FocusAssistStatus = _focusAssist?.FocusAssistStatus
            ?? T("Settings.FocusAssistUnavailable", "Focus Assist: status unavailable");
    }

    /// <summary>Changes the settings, saves them and tells the shell.</summary>
    public async Task ApplyAsync(Action<UserSettings> change)
    {
        change(Settings);
        await SaveSettingsAsync();
    }

    [RelayCommand]
    private async Task SaveSettingsAsync()
    {
        try
        {
            await _settingsService.SaveSettingsAsync(Settings);
            _localizer?.SetLanguage(Settings.PreferredLanguage);
            StatusMessage = T("Settings.Saved", "Settings saved");
            PaywallFeatureHint = string.Empty;
            FocusAssistStatus = _focusAssist?.FocusAssistStatus ?? FocusAssistStatus;
            SettingsSaved?.Invoke(this, Settings);
        }
        catch (Exception ex)
        {
            StatusMessage = string.Format(
                T("Settings.SaveFailed", "Save failed: {0}"),
                ex.Message);
        }
    }

    public string Hotkey(HotkeySlot slot) => slot switch
    {
        HotkeySlot.PlayPause => Settings.PlayPauseHotkey,
        HotkeySlot.Skip => Settings.SkipHotkey,
        HotkeySlot.Stop => Settings.StopHotkey,
        HotkeySlot.MiniTimer => Settings.MiniTimerHotkey,
        HotkeySlot.QuickCapture => Settings.QuickCaptureHotkey,
        _ => Settings.OpenWindowHotkey
    };

    /// <summary>Stores a shortcut. False, with a message, when it is invalid or already taken.</summary>
    public async Task<bool> SetHotkeyAsync(HotkeySlot slot, string text)
    {
        if (!HotkeyChordParser.TryParse(text, out var chord))
        {
            StatusMessage = T("Settings.HotkeyInvalid", "Use at least one of Ctrl, Alt, Shift or Win plus a letter or number.");
            return false;
        }

        var value = chord.Format();
        var taken = Enum.GetValues<HotkeySlot>()
            .Any(s => s != slot && string.Equals(Hotkey(s), value, StringComparison.OrdinalIgnoreCase));
        if (taken)
        {
            StatusMessage = string.Format(
                T("Settings.HotkeyTaken", "{0} is already used by another shortcut."),
                value);
            return false;
        }

        Assign(slot, value);
        await SaveSettingsAsync();
        return true;
    }

    [RelayCommand]
    private async Task ResetHotkeysAsync()
    {
        var defaults = new UserSettings();
        Settings.PlayPauseHotkey = defaults.PlayPauseHotkey;
        Settings.SkipHotkey = defaults.SkipHotkey;
        Settings.StopHotkey = defaults.StopHotkey;
        Settings.MiniTimerHotkey = defaults.MiniTimerHotkey;
        Settings.QuickCaptureHotkey = defaults.QuickCaptureHotkey;
        Settings.OpenWindowHotkey = defaults.OpenWindowHotkey;
        await SaveSettingsAsync();
    }

    /// <summary>
    /// Clears the onboarding completion flag and asks the shell to show the welcome guide again.
    /// </summary>
    [RelayCommand]
    private async Task ReplayOnboardingAsync()
    {
        Settings.HasCompletedOnboarding = false;
        await SaveSettingsAsync();
        OnboardingReplayRequested?.Invoke(this, EventArgs.Empty);
    }

    [RelayCommand]
    private async Task SelectThemeAsync(string themeName)
    {
        if (string.IsNullOrWhiteSpace(themeName))
            return;

        var theme = AppThemeCatalog.Normalize(themeName);
        if (!CanUseTheme(theme))
        {
            StatusMessage = T("Settings.PremiumThemesUpgrade",
                "Upgrade to Pepinillo+ for premium themes.");
            PaywallFeatureHint = theme;
            PremiumFeatureRequested?.Invoke(this, theme);
            return;
        }

        // Older rows keep light/dark inside the theme name: hold on to it.
        Settings.AppearanceMode = ThemeAppearance.Resolve(Settings);
        Settings.SelectedTheme = theme;
        await SaveSettingsAsync();
    }

    private void Assign(HotkeySlot slot, string value)
    {
        switch (slot)
        {
            case HotkeySlot.PlayPause: Settings.PlayPauseHotkey = value; break;
            case HotkeySlot.Skip: Settings.SkipHotkey = value; break;
            case HotkeySlot.Stop: Settings.StopHotkey = value; break;
            case HotkeySlot.MiniTimer: Settings.MiniTimerHotkey = value; break;
            case HotkeySlot.QuickCapture: Settings.QuickCaptureHotkey = value; break;
            default: Settings.OpenWindowHotkey = value; break;
        }
    }

    private bool CanUseTheme(string themeName) =>
        _entitlements == null || _entitlements.CanUseTheme(themeName);

    private string T(string key, string fallback) =>
        _localizer?.GetString(key) ?? fallback;
}
