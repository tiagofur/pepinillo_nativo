using System;
using System.Collections.Generic;
using System.Linq;
using System.Threading.Tasks;
using Pepinillo.Core.Models;
using Pepinillo.Core.Models.Sync;
using Pepinillo.Core.Utilities;

namespace Pepinillo.Core.Services;

/// <summary>
/// Local-first sync: pull remote sessions, push unsynced completed ones (wrapped body),
/// refresh subscription. Cloud sync requires Everywhere on the server.
/// </summary>
public class SyncService : ISyncService
{
    private readonly IBackendApiClient _backend;
    private readonly IFocusSessionService _sessions;
    private readonly IStoreCommerceService _commerce;
    private readonly ISettingsService _settings;

    public SyncService(
        IBackendApiClient backend,
        IFocusSessionService sessions,
        IStoreCommerceService commerce,
        ISettingsService settings)
    {
        _backend = backend;
        _sessions = sessions;
        _commerce = commerce;
        _settings = settings;
    }

    public async Task<SyncResult> SyncNowAsync()
    {
        var result = new SyncResult();

        try
        {
            await _backend.InitializeAsync();
        }
        catch
        {
            // ignore
        }

        if (!_backend.IsAuthenticated)
        {
            result.Success = false;
            result.WasAuthenticated = false;
            result.Message =
                "Cloud sync needs Everywhere. Local data always works. Sign in with an Everywhere account to sync.";
            return result;
        }

        result.WasAuthenticated = true;

        try
        {
            var userSettings = await _settings.GetSettingsAsync();
            var lastSyncAt = userSettings.LastSyncAtUtc;

            // Receiving comes first. It tells which ID the server gave to a session whose
            // answer never arrived, so that it is not sent again as a new one.
            // Oldest first and in pages: stopping early would leave out the recent weeks.
            string? cursor = null;
            do
            {
                var pull = await _backend.PullSessionsAsync(limit: 100, cursor);
                if (!pull.Success)
                {
                    return Refuse(result, pull.RequiresEverywhere, pull.RequiresVerifiedEmail,
                        pull.ErrorMessage ?? "Session pull failed (network or server).");
                }

                result.SessionsPulled += await MergeAsync(pull.Sessions);

                var next = pull.HasMoreSessions ? pull.NextSessionCursor : null;
                cursor = next == cursor ? null : next;
            }
            while (!string.IsNullOrEmpty(cursor));

            var unsynced = await _sessions.GetUnsyncedCompletedSessionsAsync();
            if (unsynced.Count > 0)
            {
                // The journal is open while this runs: a note saved meanwhile still has to travel.
                var sent = unsynced.Select(s => (Session: s, s.JournalNote, s.EnergyRating)).ToList();
                var push = await _backend.SyncSessionsAsync(unsynced, lastSyncAt);
                if (!push.Success)
                {
                    return Refuse(result, push.RequiresEverywhere, push.RequiresVerifiedEmail,
                        push.ErrorMessage ?? "Session push failed (network or server).");
                }

                await _sessions.MarkSessionsSyncedAsync(sent
                    .Where(s => s.JournalNote == s.Session.JournalNote && s.EnergyRating == s.Session.EnergyRating)
                    .Select(s => s.Session.Id));
                result.SessionsPushed = unsynced.Count;

                // The answer has the sessions updated since lastSyncAt, these ones among them.
                result.SessionsPulled += await MergeAsync(push.Sessions);
            }

            userSettings.LastSyncAtUtc = DateTime.UtcNow;
            await _settings.SaveSettingsAsync(userSettings);

            var status = await _commerce.CheckStoreEntitlementsAsync();
            result.Subscription = status;
            result.Success = true;
            result.Message = BuildSuccessMessage(result);
        }
        catch (Exception ex)
        {
            result.Success = false;
            result.Message = $"Sync error: {ex.Message}";
        }

        return result;
    }

    private Task<int> MergeAsync(IEnumerable<ServerFocusSessionDto> remote) =>
        _sessions.MergeRemoteAsync(remote.Where(d => !d.IsBreak).Select(FocusSessionSyncMapper.ToLocal).ToList());

    private static SyncResult Refuse(SyncResult result, bool needsEverywhere, bool needsVerifiedEmail, string error)
    {
        result.Success = false;
        result.RequiresEverywhere = needsEverywhere;
        result.RequiresVerifiedEmail = needsVerifiedEmail;
        result.Message = needsEverywhere ? "Everywhere subscription required for cloud sync." : error;
        return result;
    }

    private static string BuildSuccessMessage(SyncResult result)
    {
        if (result.SessionsPushed == 0 && result.SessionsPulled == 0)
            return "Already up to date.";

        return $"Synced: pushed {result.SessionsPushed}, pulled {result.SessionsPulled}.";
    }
}
