using System;
using System.Collections.Generic;
using System.Linq;
using System.Threading.Tasks;
using CommunityToolkit.Mvvm.Input;
using Pepinillo.Core.Models;
using Pepinillo.Core.Services;

namespace Pepinillo.Core.ViewModels;

/// <summary>Mode Intelligence: suggests a mode from the user's own history.</summary>
public partial class FocusViewModel
{
    /// <summary>
    /// Applies the suggested mode when idle (premium), or opens paywall when locked/free.
    /// </summary>
    [RelayCommand]
    private void ApplySuggestion()
    {
        if (ShowModeSuggestionLocked || _pendingModeSuggestion?.IsLocked == true)
        {
            var mi = T("Focus.ModeIntelligence", "Mode Intelligence");
            PaywallFeatureHint = mi;
            PremiumFeatureRequested?.Invoke(this, mi);
            return;
        }

        if (_pendingModeSuggestion == null)
            return;

        if (CurrentState is not (SessionState.Idle or SessionState.Completed))
            return;

        var mode = _pendingModeSuggestion.SuggestedMode;
        if (!EnsureModeAllowed(mode))
            return;

        PaywallFeatureHint = string.Empty;
        SelectedMode = mode;
        ApplySettingsToEngine(_cachedSettings);
        var duration = ResolveDurationSeconds(mode, _cachedSettings);
        _focusEngine.ConfigureSession(mode, duration, LinkedTaskId);
        UpdateTimerDisplay();
        UpdateCommandFlags();

        // Hide after apply; user already switched.
        _modeSuggestionDismissed = true;
        ClearModeSuggestionUi();
    }

    [RelayCommand]
    private void DismissSuggestion()
    {
        _modeSuggestionDismissed = true;
        ClearModeSuggestionUi();
    }

    /// <summary>
    /// Free-tier locked banner CTA — always routes to paywall for Mode Intelligence.
    /// </summary>
    [RelayCommand]
    private void UpgradeModeIntelligence()
    {
        var mi = T("Focus.ModeIntelligence", "Mode Intelligence");
        PaywallFeatureHint = mi;
        PremiumFeatureRequested?.Invoke(this, mi);
    }

    /// <summary>
    /// Recomputes Mode Intelligence from the last 30 days of local sessions.
    /// </summary>
    public async Task RefreshModeSuggestionAsync()
    {
        if (_modeIntelligence == null)
        {
            ClearModeSuggestionUi();
            return;
        }

        if (_modeSuggestionDismissed)
        {
            ClearModeSuggestionUi();
            return;
        }

        if (CurrentState is not (SessionState.Idle or SessionState.Completed))
        {
            ClearModeSuggestionUi();
            return;
        }

        try
        {
            var utcNow = DateTime.UtcNow;
            var rangeStart = utcNow.AddDays(-ModeIntelligenceService.GlobalLookbackDays);
            var sessions = await _sessionService.GetSessionsInRangeAsync(rangeStart, utcNow.AddDays(1));

            string? taskEnergy = null;
            if (LinkedTaskId is Guid linkedId)
            {
                var linked = AvailableTasks.FirstOrDefault(t => t.Id == linkedId);
                if (linked != null && !string.IsNullOrWhiteSpace(linked.EnergyLevel))
                    taskEnergy = linked.EnergyLevel;
            }

            // Energy map across all tasks (open + completed) for energy-level aggregation.
            IReadOnlyDictionary<Guid, string>? energyMap = null;
            try
            {
                var allTasks = await _taskService.GetAllTasksAsync();
                energyMap = allTasks
                    .Where(t => !string.IsNullOrWhiteSpace(t.EnergyLevel))
                    .GroupBy(t => t.Id)
                    .ToDictionary(g => g.Key, g => g.First().EnergyLevel.Trim());

                if (taskEnergy == null && LinkedTaskId is Guid id)
                {
                    var t = allTasks.FirstOrDefault(x => x.Id == id);
                    if (t != null && !string.IsNullOrWhiteSpace(t.EnergyLevel))
                        taskEnergy = t.EnergyLevel;
                }
            }
            catch
            {
                energyMap = null;
            }

            var isPremium = _entitlements?.IsPremium == true;
            var suggestion = _modeIntelligence.Suggest(
                sessions,
                LinkedTaskId,
                taskEnergy,
                utcNow,
                isPremium,
                energyMap);

            if (suggestion == null)
            {
                ClearModeSuggestionUi();
                return;
            }

            _pendingModeSuggestion = suggestion;
            SuggestedModeLabel = ModeDisplayName(suggestion.SuggestedMode);

            if (suggestion.IsLocked || !isPremium)
            {
                ShowModeSuggestion = false;
                ShowModeSuggestionLocked = true;
                SuggestionReason = T("Focus.ModeIntelligenceUpgrade", "Upgrade for Mode Intelligence");
            }
            else
            {
                ShowModeSuggestion = true;
                ShowModeSuggestionLocked = false;
                SuggestionReason = _localizer == null
                    ? suggestion.Reason
                    : string.Format(
                        _localizer.GetString($"Focus.Suggestion{suggestion.Source}"),
                        SuggestedModeLabel);
            }
        }
        catch
        {
            ClearModeSuggestionUi();
        }
    }

    private void ClearModeSuggestionUi()
    {
        ShowModeSuggestion = false;
        ShowModeSuggestionLocked = false;
        SuggestionReason = string.Empty;
        SuggestedModeLabel = string.Empty;
        _pendingModeSuggestion = null;
    }
}
