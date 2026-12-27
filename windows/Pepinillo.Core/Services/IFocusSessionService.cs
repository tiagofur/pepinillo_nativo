using System;
using System.Collections.Generic;
using System.Threading.Tasks;
using Pepinillo.Core.Models;

namespace Pepinillo.Core.Services;

public interface IFocusSessionService
{
    Task SaveSessionAsync(FocusSession session);
    Task UpdateJournalAsync(Guid sessionId, string? journalNote, int? energyRating);
    Task<List<FocusSession>> GetRecentSessionsAsync(int count = 20);
    Task<List<FocusSession>> GetSessionsInRangeAsync(DateTime utcStartInclusive, DateTime utcEndExclusive);
    Task<int> GetTodayFocusMinutesAsync(DateTime? utcNow = null);
    Task<int> GetTotalFocusSecondsAsync(DateTime utcStartInclusive, DateTime utcEndExclusive);
    /// <summary>
    /// Current streak (with optional premium one-day bridge per ISO week) and best raw consecutive streak.
    /// ProtectionApplied is true when a gap was auto-bridged this call.
    /// </summary>
    Task<(int CurrentStreak, int BestStreak, bool ProtectionApplied)> GetStreaksAsync(DateTime? utcToday = null);
    Task<List<ModeBreakdownItem>> GetModeBreakdownAsync(DateTime utcStartInclusive, DateTime utcEndExclusive);
    Task<List<FocusSession>> GetUnsyncedCompletedSessionsAsync();
    Task MarkSessionsSyncedAsync(IEnumerable<Guid> sessionIds);

    /// <summary>
    /// Merges a page of remote sessions. A local session wins while it waits to be sent or has more
    /// elapsed time; otherwise the remote one does.
    /// </summary>
    /// <returns>How many sessions were added, or changed in time, note or energy.</returns>
    Task<int> MergeRemoteAsync(IReadOnlyCollection<FocusSession> page);
}
