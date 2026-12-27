using System;
using System.Collections.Generic;
using System.Linq;
using System.Threading.Tasks;
using Microsoft.EntityFrameworkCore;
using Pepinillo.Core.Data;
using Pepinillo.Core.Models;
using Pepinillo.Core.Utilities;

namespace Pepinillo.Core.Services;

public class FocusSessionService : IFocusSessionService
{
    private readonly PepinilloDbContext _dbContext;
    private readonly IStreakProtectionService? _streakProtection;

    public FocusSessionService(
        PepinilloDbContext dbContext,
        IStreakProtectionService? streakProtection = null)
    {
        _dbContext = dbContext;
        _streakProtection = streakProtection;
    }

    public async Task SaveSessionAsync(FocusSession session)
    {
        if (session.Id == Guid.Empty)
            session.Id = Guid.NewGuid();

        var existing = await _dbContext.FocusSessions.FindAsync(session.Id);
        if (existing == null)
        {
            _dbContext.FocusSessions.Add(session);
        }
        else
        {
            existing.Mode = session.Mode;
            existing.TargetDurationSeconds = session.TargetDurationSeconds;
            existing.ElapsedSeconds = session.ElapsedSeconds;
            existing.TaskItemId = session.TaskItemId;
            existing.StartedAt = session.StartedAt;
            existing.CompletedAt = session.CompletedAt;
            existing.IsCompleted = session.IsCompleted;
            existing.IsSynced = session.IsSynced;
            existing.JournalNote = session.JournalNote;
            existing.EnergyRating = session.EnergyRating;
        }

        await _dbContext.SaveChangesAsync();
    }

    public async Task UpdateJournalAsync(Guid sessionId, string? journalNote, int? energyRating)
    {
        var existing = await _dbContext.FocusSessions.FindAsync(sessionId);
        if (existing == null)
            return;

        existing.JournalNote = journalNote;
        if (energyRating is >= 1 and <= 5)
            existing.EnergyRating = energyRating;
        else if (energyRating is null)
            existing.EnergyRating = null;

        // Journal update may re-open sync delta.
        existing.IsSynced = false;
        await _dbContext.SaveChangesAsync();
    }

    public async Task<List<FocusSession>> GetRecentSessionsAsync(int count = 20)
    {
        return await _dbContext.FocusSessions
            .OrderByDescending(s => s.StartedAt)
            .Take(count)
            .ToListAsync();
    }

    public async Task<List<FocusSession>> GetSessionsInRangeAsync(DateTime utcStartInclusive, DateTime utcEndExclusive)
    {
        return await _dbContext.FocusSessions
            .Where(s => s.IsCompleted
                        && s.StartedAt >= utcStartInclusive
                        && s.StartedAt < utcEndExclusive)
            .OrderByDescending(s => s.StartedAt)
            .ToListAsync();
    }

    public async Task<int> GetTodayFocusMinutesAsync(DateTime? utcNow = null)
    {
        var today = LocalDay.Of(utcNow ?? DateTime.UtcNow);
        var totalSeconds = await GetTotalFocusSecondsAsync(
            LocalDay.StartUtc(today),
            LocalDay.StartUtc(today.AddDays(1)));
        return totalSeconds / 60;
    }

    public async Task<int> GetTotalFocusSecondsAsync(DateTime utcStartInclusive, DateTime utcEndExclusive)
    {
        return await _dbContext.FocusSessions
            .Where(s => s.IsCompleted
                        && s.StartedAt >= utcStartInclusive
                        && s.StartedAt < utcEndExclusive)
            .SumAsync(s => (int?)s.ElapsedSeconds) ?? 0;
    }

    public async Task<(int CurrentStreak, int BestStreak, bool ProtectionApplied)> GetStreaksAsync(DateTime? utcToday = null)
    {
        // Local calendar days, carried as Kind=Utc so HashSet lookups are Kind-safe.
        var today = DateTime.SpecifyKind(LocalDay.Of(utcToday ?? DateTime.UtcNow), DateTimeKind.Utc);

        // Grouping happens here and not in SQL because the day depends on the local offset.
        var starts = await _dbContext.FocusSessions
            .Where(s => s.IsCompleted && s.ElapsedSeconds > 0)
            .Select(s => s.StartedAt)
            .ToListAsync();

        var activeDays = starts
            .Select(s => DateTime.SpecifyKind(LocalDay.Of(s), DateTimeKind.Utc))
            .ToHashSet();

        if (activeDays.Count == 0)
            return (0, 0, false);

        // Best streak: consecutive active days. A protected current streak can raise it below.
        var best = 0;
        var run = 0;
        DateTime? prev = null;
        foreach (var day in activeDays.OrderBy(d => d))
        {
            if (prev.HasValue && day == prev.Value.AddDays(1))
                run++;
            else
                run = 1;
            best = Math.Max(best, run);
            prev = day;
        }

        // Current streak: consecutive days ending today or yesterday (local).
        // Premium: at most one single-day gap per ISO week may be auto-bridged (streak protection).
        // Documented product rule: auto-consume on first gap of the week for premium users.
        var earliestFocus = activeDays.Min();
        var current = 0;
        var protectionApplied = false;
        var bridgesByWeek = new Dictionary<DateTime, int>();
        var cursor = today;

        if (!activeDays.Contains(today))
        {
            // Today is neutral if empty — anchor at yesterday (do not consume protection for today).
            cursor = today.AddDays(-1);
        }

        // Walk backward up to ~2 years.
        for (var step = 0; step < 730; step++)
        {
            if (cursor < earliestFocus)
                break;

            if (activeDays.Contains(cursor))
            {
                current++;
                cursor = cursor.AddDays(-1);
                continue;
            }

            // Missing day: optional premium bridge (one gap per ISO week).
            if (_streakProtection != null && cursor < today)
            {
                var weekStart = _streakProtection.GetIsoWeekStartUtc(cursor);
                var usedInWeek = bridgesByWeek.GetValueOrDefault(weekStart);
                if (usedInWeek < StreakProtectionService.MaxSkipsPerWeek
                    && HasAnyActiveBefore(activeDays, cursor)
                    && await _streakProtection.CanBridgeGapThisWeekAsync(cursor, today).ConfigureAwait(false))
                {
                    var bridged = await _streakProtection
                        .EnsureBridgedAndConsumeAsync(cursor, today)
                        .ConfigureAwait(false);
                    if (bridged)
                    {
                        // Protected miss preserves streak continuity (counts as a streak day).
                        current++;
                        protectionApplied = true;
                        bridgesByWeek[weekStart] = usedInWeek + 1;
                        cursor = cursor.AddDays(-1);
                        continue;
                    }
                }
            }

            break;
        }

        return (current, Math.Max(best, current), protectionApplied);
    }

    private static bool HasAnyActiveBefore(HashSet<DateTime> activeDays, DateTime day) =>
        activeDays.Any(d => d < day);

    public async Task<List<ModeBreakdownItem>> GetModeBreakdownAsync(DateTime utcStartInclusive, DateTime utcEndExclusive)
    {
        var rows = await _dbContext.FocusSessions
            .Where(s => s.IsCompleted
                        && s.StartedAt >= utcStartInclusive
                        && s.StartedAt < utcEndExclusive)
            .GroupBy(s => s.Mode)
            .Select(g => new ModeBreakdownItem
            {
                Mode = g.Key,
                TotalSeconds = g.Sum(x => x.ElapsedSeconds),
                SessionCount = g.Count()
            })
            .ToListAsync();

        var max = rows.Count == 0 ? 0 : rows.Max(r => r.TotalSeconds);
        foreach (var row in rows)
            row.FractionOfMax = max <= 0 ? 0 : (double)row.TotalSeconds / max;

        return rows.OrderByDescending(r => r.TotalSeconds).ToList();
    }

    public async Task<List<FocusSession>> GetUnsyncedCompletedSessionsAsync()
    {
        return await _dbContext.FocusSessions
            .Where(s => s.IsCompleted && !s.IsSynced)
            .OrderBy(s => s.StartedAt)
            .ToListAsync();
    }

    public async Task MarkSessionsSyncedAsync(IEnumerable<Guid> sessionIds)
    {
        var ids = sessionIds.ToList();
        if (ids.Count == 0)
            return;

        var sessions = await _dbContext.FocusSessions
            .Where(s => ids.Contains(s.Id))
            .ToListAsync();

        foreach (var s in sessions)
            s.IsSynced = true;

        await _dbContext.SaveChangesAsync();
    }

    public async Task<int> MergeRemoteAsync(IReadOnlyCollection<FocusSession> page)
    {
        if (page.Count == 0)
            return 0;

        // One query per page: the whole history goes through here on every sync.
        var ids = page.Select(r => r.Id).ToList();
        var from = page.Min(r => r.StartedAt) - StartPrecision;
        var to = page.Max(r => r.StartedAt) + StartPrecision;
        var local = await _dbContext.FocusSessions
            .Where(s => ids.Contains(s.Id)
                        || (s.RemoteId != null && ids.Contains(s.RemoteId.Value))
                        || (s.StartedAt >= from && s.StartedAt <= to))
            .ToListAsync();
        var byId = local.ToDictionary(s => s.Id);
        var byRemoteId = local.Where(s => s.RemoteId != null)
            .GroupBy(s => s.RemoteId!.Value)
            .ToDictionary(g => g.Key, g => g.First());

        var changed = 0;
        foreach (var remote in page)
        {
            var existing = byRemoteId.GetValueOrDefault(remote.Id)
                ?? byId.GetValueOrDefault(remote.Id)
                ?? local.FirstOrDefault(s => IsSameStart(s, remote));

            if (existing == null)
            {
                remote.RemoteId = remote.Id;
                remote.IsSynced = true;
                _dbContext.FocusSessions.Add(remote);
                local.Add(remote);
                byId[remote.Id] = remote;
                byRemoteId[remote.Id] = remote;
                changed++;
            }
            else if (existing.RemoteId is null || existing.RemoteId == remote.Id)
            {
                existing.RemoteId = remote.Id;
                byRemoteId[remote.Id] = existing;
                if (Merge(existing, remote))
                    changed++;
            }
            // Otherwise it is a second copy on the server of a session already here.
        }

        await _dbContext.SaveChangesAsync();
        return changed;
    }

    /// <summary>The server database keeps microseconds, not ticks.</summary>
    private static readonly TimeSpan StartPrecision = TimeSpan.FromMilliseconds(1);

    /// <summary>
    /// The server stores a new session under an ID of its own, so the copy that comes back
    /// is recognized by its start.
    /// </summary>
    private static bool IsSameStart(FocusSession local, FocusSession remote) =>
        local.Mode == remote.Mode && (local.StartedAt - remote.StartedAt).Duration() <= StartPrecision;

    /// <returns>Whether something the user can see changed.</returns>
    private static bool Merge(FocusSession existing, FocusSession remote)
    {
        // Written here and not sent yet: the next push takes it to the server.
        if (existing is { IsCompleted: true, IsSynced: false })
            return false;

        existing.IsSynced = true;

        // LWW by elapsed: keep richer local session (protects longer local focus / journal-rich local).
        if (existing.ElapsedSeconds > remote.ElapsedSeconds)
            return false;

        var before = (existing.ElapsedSeconds, existing.JournalNote, existing.EnergyRating);

        // Prefer remote when elapsed is greater-or-equal (remote wins ties / updates).
        existing.Mode = remote.Mode;
        existing.TargetDurationSeconds = remote.TargetDurationSeconds;
        existing.ElapsedSeconds = remote.ElapsedSeconds;
        existing.StartedAt = remote.StartedAt;
        existing.CompletedAt = remote.CompletedAt;
        existing.IsCompleted = remote.IsCompleted;

        // Only overwrite journal/energy when remote has content, or local has none.
        if (!string.IsNullOrWhiteSpace(remote.JournalNote)
            || string.IsNullOrWhiteSpace(existing.JournalNote))
        {
            existing.JournalNote = remote.JournalNote;
        }

        if (remote.EnergyRating is >= 1 and <= 5 || existing.EnergyRating is null)
            existing.EnergyRating = remote.EnergyRating;

        return before != (existing.ElapsedSeconds, existing.JournalNote, existing.EnergyRating);
    }
}
