using System;
using System.Linq;
using System.Threading.Tasks;
using CommunityToolkit.Mvvm.Input;
using Pepinillo.Core.Models;
using Pepinillo.Core.Services;

namespace Pepinillo.Core.ViewModels;

/// <summary>What stays of a session: reflection, streak record, and the phase a restart interrupts.</summary>
public partial class FocusViewModel
{
    [RelayCommand]
    private async Task SaveJournalAsync()
    {
        if (PendingJournalSession is { } session)
            await AnswerJournalAsync(session, JournalNoteDraft, JournalEnergyRating);
    }

    [RelayCommand]
    private void DismissJournal()
    {
        PendingJournalSession = null;
        JournalNoteDraft = string.Empty;
        JournalEnergyRating = 0;
        ShowJournalPanel = false;
    }

    /// <summary>
    /// Saves the reflection of the session it was asked for. Another session may
    /// have ended meanwhile: that one stays pending.
    /// </summary>
    public async Task AnswerJournalAsync(FocusSession session, string? note, int energy)
    {
        var rating = energy is >= 1 and <= 5 ? energy : (int?)null;
        await _sessionService.UpdateJournalAsync(
            session.Id,
            string.IsNullOrWhiteSpace(note) ? null : note.Trim(),
            rating);

        session.JournalNote = note;
        session.EnergyRating = rating;
        SkipJournal(session);
    }

    /// <summary>Leaves a session without reflection.</summary>
    public void SkipJournal(FocusSession session)
    {
        if (ReferenceEquals(PendingJournalSession, session))
            DismissJournal();
    }

    // Two days is the shortest streak worth announcing.
    private async Task CelebrateStreakRecordAsync(int bestBefore)
    {
        var (_, best, _) = await _sessionService.GetStreaksAsync();
        var settings = await _settingsService.GetSettingsAsync();
        if (best < 2 || best <= bestBefore || best <= settings.LastCelebratedStreak)
            return;

        settings.LastCelebratedStreak = best;
        await _settingsService.SaveSettingsAsync(settings);
        if (!settings.CelebrateStreakRecords)
            return;

        _notificationService.ShowStreakMilestoneToast(best);
        StreakRecordReached?.Invoke(this, best);
    }

    /// <summary>Phase in progress, to resume it after a restart.</summary>
    public FocusEngineSnapshot? CaptureSnapshot() => _focusEngine.CaptureSnapshot();

    /// <summary>
    /// Brings back, paused, the phase a restart interrupted, in any plan: it was
    /// started when the mode was available. After <paramref name="keptFor"/> the
    /// phase is over, and its time goes to the history.
    /// </summary>
    public async Task<bool> RestoreAsync(FocusEngineSnapshot snapshot, TimeSpan keptFor, DateTime? utcNow = null)
    {
        // The app may have closed between saving the session and forgetting the phase.
        var saved = await _sessionService.GetSessionsInRangeAsync(snapshot.StartedAt, snapshot.StartedAt.AddSeconds(1));
        if (saved.Any(s => s.Id == snapshot.SessionId))
            return false;

        var task = snapshot.LinkedTaskId is { } id
            ? (await _taskService.GetAllTasksAsync()).FirstOrDefault(t => t.Id == id)
            : null;
        snapshot = snapshot with { LinkedTaskId = task?.Id };

        if ((utcNow ?? DateTime.UtcNow) - snapshot.SavedAtUtc >= keptFor || !_focusEngine.Restore(snapshot))
        {
            await SaveInterruptedAsync(snapshot);
            return false;
        }

        SelectedMode = snapshot.Mode;
        LinkedTaskId = snapshot.LinkedTaskId;
        ActiveTaskTitle = task?.Title ?? FreeFocusLabel();
        _preferredModeApplied = true;
        UpdateTimerDisplay();
        UpdateCommandFlags();
        return true;
    }

    private async Task SaveInterruptedAsync(FocusEngineSnapshot snapshot)
    {
        if (snapshot.IsOnBreak || snapshot.ElapsedSeconds <= 0)
            return;

        await _sessionService.SaveSessionAsync(new FocusSession
        {
            Id = snapshot.SessionId,
            Mode = snapshot.Mode,
            TargetDurationSeconds = snapshot.TargetDurationSeconds,
            ElapsedSeconds = snapshot.ElapsedSeconds,
            TaskItemId = snapshot.LinkedTaskId,
            StartedAt = snapshot.StartedAt,
            CompletedAt = snapshot.SavedAtUtc,
            IsCompleted = true
        });
        if (snapshot.LinkedTaskId is { } id)
            await _taskService.CreditFocusAsync(id, snapshot.ElapsedSeconds / 60, finishedPomodoro: false);
        await RefreshTodayAsync();
        HistoryChanged?.Invoke(this, EventArgs.Empty);
    }
}
