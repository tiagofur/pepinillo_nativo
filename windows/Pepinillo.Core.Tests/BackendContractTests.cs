using System.Net;
using System.Net.Http;
using System.Runtime.CompilerServices;
using System.Text;
using Microsoft.EntityFrameworkCore;
using Pepinillo.Core.Data;
using Pepinillo.Core.Models;
using Pepinillo.Core.Models.Sync;
using Pepinillo.Core.Services;
using Pepinillo.Core.Utilities;

namespace Pepinillo.Core.Tests;

/// <summary>The app calls the server that <c>contracts/openapi.yaml</c> describes.</summary>
public sealed class BackendContractTests
{
    private static readonly DateTimeOffset Now = new(2026, 8, 4, 15, 0, 0, TimeSpan.Zero);

    [Fact]
    public async Task EveryCall_GoesToARouteOfTheContract()
    {
        var contract = File.ReadAllText(ContractFile()).ReplaceLineEndings("\n");
        var server = new Server();
        var client = await server.ClientAsync();

        await client.LoginAsync("ana@example.com", "secret");
        await client.RegisterAsync("ana@example.com", "secret", "Ana");
        await client.RefreshAsync();
        await client.SyncSessionsAsync(new[] { new FocusSession { ElapsedSeconds = 60 } });
        await client.PullSessionsAsync();
        await client.GetSubscriptionStatusAsync();

        Assert.Contains($"- url: {BackendApiClient.BaseUrl.TrimEnd('/')}\n", contract);
        Assert.Equal(6, server.Calls.Distinct().Count());
        Assert.All(server.Calls, url =>
        {
            Assert.StartsWith(BackendApiClient.BaseUrl, url);
            var route = url[(BackendApiClient.BaseUrl.Length - 1)..].Split('?')[0];
            Assert.Contains($"\n  {route}:\n", contract);
        });
    }

    [Fact]
    public async Task Plan_ComesFromTheProfile()
    {
        var server = new Server { Body = """{"id":"u1","subscriptionTier":"everywhere_annual","subscriptionExpiresAt":"2099-01-02T03:04:05Z"}""" };

        var plan = await (await server.ClientAsync()).GetSubscriptionStatusAsync();

        Assert.True(plan.IsConfirmed);
        Assert.Equal(EntitlementTier.EverywherePlus, plan.Tier);
        Assert.Equal(new DateTime(2099, 1, 2, 3, 4, 5, DateTimeKind.Utc), plan.ExpirationDate);
    }

    [Fact]
    public async Task Plan_IsNotConfirmed_WhenTheServerFails()
    {
        var server = new Server { Status = HttpStatusCode.InternalServerError };

        Assert.False((await (await server.ClientAsync()).GetSubscriptionStatusAsync()).IsConfirmed);
    }

    [Theory]
    [InlineData("free", null, false, null, null, EntitlementTier.Free)]
    [InlineData("pepinillo_plus", null, false, null, null, EntitlementTier.PepinilloPlus)]
    [InlineData("everywhere_monthly", 1, false, null, null, EntitlementTier.EverywherePlus)]
    [InlineData("everywhere_monthly", null, false, null, null, EntitlementTier.EverywherePlus)]
    [InlineData("everywhere_monthly", -1, false, null, null, EntitlementTier.Free)]
    [InlineData("everywhere_monthly", -1, true, null, null, EntitlementTier.PepinilloPlus)]
    [InlineData("free", null, false, "everywhere_annual", 1, EntitlementTier.EverywherePlus)]
    [InlineData("free", null, false, "everywhere_annual", -1, EntitlementTier.Free)]
    [InlineData("free", null, false, "everywhere_annual", null, EntitlementTier.Free)]
    [InlineData("free", null, false, "pepinillo_plus", null, EntitlementTier.PepinilloPlus)]
    public void Plan_FollowsTheRuleOfTheServer(
        string tier, int? days, bool boughtPlus, string? stripe, int? stripeDays, EntitlementTier expected)
    {
        var account = new AccountPlanDto
        {
            SubscriptionTier = tier,
            SubscriptionExpiresAt = days is { } d ? Now.AddDays(d) : null,
            PepinilloPlusEntitlementAt = boughtPlus ? Now.AddYears(-1) : null,
            StripeTier = stripe,
            StripeExpiresAt = stripeDays is { } s ? Now.AddDays(s) : null
        };

        Assert.Equal(expected, account.ToStatus(Now).Tier);
    }

    [Theory]
    [InlineData(FocusMode.Pomodoro, "work")]
    [InlineData(FocusMode.TimeBlocking, "work")]
    [InlineData(FocusMode.Flowtime, "flow")]
    [InlineData(FocusMode.Stopwatch, "freeform")]
    public void Phase_IsOneTheServerKnows(FocusMode mode, string phase) =>
        Assert.Equal(phase, FocusSessionSyncMapper.ToServer(new FocusSession { Mode = mode }).Phase);

    [Fact]
    public async Task Sync_LeavesOutTheRestsOfOtherDevices()
    {
        await using var db = new PepinilloDbContext(new DbContextOptionsBuilder<PepinilloDbContext>()
            .UseInMemoryDatabase(Guid.NewGuid().ToString()).Options);
        var server = new Server
        {
            Body = """
                {"sessions":{"hasMore":false,"items":[
                  {"id":"22222222-2222-2222-2222-222222222222","mode":"pomodoro","phase":"work","startedAt":"2026-08-04T10:00:00Z","elapsedSeconds":1500,"wasCompleted":true},
                  {"id":"33333333-3333-3333-3333-333333333333","mode":"pomodoro","phase":"short_break","startedAt":"2026-08-04T10:25:00Z","elapsedSeconds":300,"wasCompleted":true}
                ]}}
                """
        };
        var client = await server.ClientAsync();

        var result = await new SyncService(
            client, new FocusSessionService(db), new StoreCommerceService(client), new SettingsService(db)).SyncNowAsync();

        Assert.True(result.Success);
        Assert.Equal(1500, Assert.Single(await db.FocusSessions.ToListAsync()).ElapsedSeconds);
    }

    [Fact]
    public async Task Sync_KnowsItsOwnSession_WhenTheServerGivesItAnotherId()
    {
        await using var db = new PepinilloDbContext(new DbContextOptionsBuilder<PepinilloDbContext>()
            .UseInMemoryDatabase(Guid.NewGuid().ToString()).Options);
        var session = new FocusSession
        {
            StartedAt = new DateTime(2026, 8, 4, 10, 0, 0, DateTimeKind.Utc).AddTicks(1234567),
            ElapsedSeconds = 1500,
            IsCompleted = true
        };
        db.FocusSessions.Add(session);
        await db.SaveChangesAsync();
        const string serverId = "44444444-4444-4444-4444-444444444444";
        const string copy = """{"id":"ID","mode":"pomodoro","phase":"work","startedAt":"2026-08-04T10:00:00.123457Z","elapsedSeconds":1500,"wasCompleted":true}""";
        var mine = copy.Replace("ID", serverId);
        var second = copy.Replace("ID", "55555555-5555-5555-5555-555555555555");
        var server = new Server
        {
            Answer = url => url.Contains("sync/sessions") ? $$$"""{"sessions":[{{{mine}}}]}"""
                : url.Contains("sync/full") ? $$$"""{"sessions":{"hasMore":false,"items":[{{{mine}}},{{{second}}}]}}"""
                : "{}"
        };
        var client = await server.ClientAsync();
        var sessions = new FocusSessionService(db);
        var sync = new SyncService(client, sessions, new StoreCommerceService(client), new SettingsService(db));

        var first = await sync.SyncNowAsync();
        await sessions.UpdateJournalAsync(session.Id, "Good", 4);
        await sync.SyncNowAsync();

        Assert.Equal((1, 0), (first.SessionsPushed, first.SessionsPulled));
        var kept = Assert.Single(await db.FocusSessions.ToListAsync());
        Assert.Equal(session.Id, kept.Id);
        Assert.Equal("Good", kept.JournalNote);
        Assert.Contains(serverId, server.Sent.Last(body => body.Contains("elapsedSeconds")));
    }

    [Fact]
    public async Task Sync_ReadsEveryPage_AndOnlyThenRemembersTheDate()
    {
        await using var db = new PepinilloDbContext(new DbContextOptionsBuilder<PepinilloDbContext>()
            .UseInMemoryDatabase(Guid.NewGuid().ToString()).Options);
        const string item = """{"id":"ID","mode":"pomodoro","phase":"work","startedAt":"2026-08-0DT10:00:00Z","elapsedSeconds":60,"wasCompleted":true}""";
        var older = item.Replace("ID", "22222222-2222-2222-2222-222222222222").Replace("0DT", "01T");
        var newer = item.Replace("ID", "33333333-3333-3333-3333-333333333333").Replace("0DT", "04T");
        var broken = true;
        var server = new Server
        {
            Answer = url => !url.Contains("sync/full") ? "{}"
                : !url.Contains("sessionCursor=next%3D") ? $$$"""{"sessions":{"hasMore":true,"nextCursor":"next=","items":[{{{older}}}]}}"""
                : broken ? "not json" : $$$"""{"sessions":{"hasMore":false,"items":[{{{newer}}}]}}"""
        };
        var client = await server.ClientAsync();
        var settings = new SettingsService(db);
        var sync = new SyncService(client, new FocusSessionService(db), new StoreCommerceService(client), settings);

        Assert.False((await sync.SyncNowAsync()).Success);
        Assert.Null((await settings.GetSettingsAsync()).LastSyncAtUtc);

        broken = false;
        Assert.True((await sync.SyncNowAsync()).Success);
        Assert.Equal(2, await db.FocusSessions.CountAsync());
        Assert.NotNull((await settings.GetSettingsAsync()).LastSyncAtUtc);
    }

    [Fact]
    public async Task Sync_AsksToConfirmTheEmail_InsteadOfAPlan()
    {
        await using var db = new PepinilloDbContext(new DbContextOptionsBuilder<PepinilloDbContext>()
            .UseInMemoryDatabase(Guid.NewGuid().ToString()).Options);
        var server = new Server { Status = HttpStatusCode.Forbidden, Body = """{"error":"email_not_verified"}""" };
        var client = await server.ClientAsync();

        var result = await new SyncService(
            client, new FocusSessionService(db), new StoreCommerceService(client), new SettingsService(db)).SyncNowAsync();

        Assert.True(result.RequiresVerifiedEmail);
        Assert.False(result.RequiresEverywhere);
    }

    [Fact]
    public async Task Sync_KeepsWorking_AfterTheAppRestarts()
    {
        var path = Path.Combine(Path.GetTempPath(), $"pepinillo-sync-{Guid.NewGuid():N}.db");
        try
        {
            var options = new DbContextOptionsBuilder<PepinilloDbContext>().UseSqlite($"Data Source={path}").Options;
            await using (var db = new PepinilloDbContext(options))
                await db.Database.MigrateAsync();

            var server = new Server { Answer = _ => "{}" };
            for (var run = 0; run < 2; run++)
            {
                await using var db = new PepinilloDbContext(options);
                var sessions = new FocusSessionService(db);
                await sessions.SaveSessionAsync(new FocusSession { ElapsedSeconds = 60, IsCompleted = true });
                var client = await server.ClientAsync();
                Assert.True((await new SyncService(
                    client, sessions, new StoreCommerceService(client), new SettingsService(db)).SyncNowAsync()).Success);
            }

            // The server only reads dates that carry their zone.
            using var body = System.Text.Json.JsonDocument.Parse(server.Sent.Last());
            Assert.EndsWith("Z", body.RootElement.GetProperty("lastSyncAt").GetString());
        }
        finally
        {
            Microsoft.Data.Sqlite.SqliteConnection.ClearAllPools();
            File.Delete(path);
        }
    }

    [Fact]
    public async Task Sync_SendsLater_TheNoteSavedMeanwhile()
    {
        await using var db = new PepinilloDbContext(new DbContextOptionsBuilder<PepinilloDbContext>()
            .UseInMemoryDatabase(Guid.NewGuid().ToString()).Options);
        var session = new FocusSession
        {
            StartedAt = new DateTime(2026, 8, 4, 10, 0, 0, DateTimeKind.Utc),
            ElapsedSeconds = 1500,
            IsCompleted = true
        };
        db.FocusSessions.Add(session);
        await db.SaveChangesAsync();
        var sessions = new FocusSessionService(db);
        const string stored = """{"sessions":[{"id":"44444444-4444-4444-4444-444444444444","mode":"pomodoro","phase":"work","startedAt":"2026-08-04T10:00:00Z","elapsedSeconds":1500,"wasCompleted":true,"journalNote":"Old"}]}""";
        var server = new Server
        {
            Answer = url =>
            {
                if (!url.Contains("sync/sessions"))
                    return "{}";
                if (session.JournalNote == null)
                    sessions.UpdateJournalAsync(session.Id, "New", 5).GetAwaiter().GetResult();
                return stored;
            }
        };
        var client = await server.ClientAsync();
        var sync = new SyncService(client, sessions, new StoreCommerceService(client), new SettingsService(db));

        await sync.SyncNowAsync();
        Assert.Equal(("New", false), (session.JournalNote, session.IsSynced));

        await sync.SyncNowAsync();
        Assert.Contains("New", server.Sent.Last());
        Assert.Contains("44444444", server.Sent.Last());
    }

    [Fact]
    public async Task Sync_DoesNotSendAgain_ASessionWhoseAnswerWasLost()
    {
        await using var db = new PepinilloDbContext(new DbContextOptionsBuilder<PepinilloDbContext>()
            .UseInMemoryDatabase(Guid.NewGuid().ToString()).Options);
        db.FocusSessions.Add(new FocusSession
        {
            StartedAt = new DateTime(2026, 8, 4, 10, 0, 0, DateTimeKind.Utc),
            ElapsedSeconds = 1500,
            IsCompleted = true
        });
        await db.SaveChangesAsync();
        const string serverId = "44444444-4444-4444-4444-444444444444";
        var server = new Server
        {
            Answer = url => url.Contains("sync/full")
                ? """{"sessions":{"hasMore":false,"items":[{"id":"44444444-4444-4444-4444-444444444444","mode":"pomodoro","phase":"work","startedAt":"2026-08-04T10:00:00Z","elapsedSeconds":1500,"wasCompleted":true}]}}"""
                : "{}"
        };
        var client = await server.ClientAsync();

        await new SyncService(
            client, new FocusSessionService(db), new StoreCommerceService(client), new SettingsService(db)).SyncNowAsync();

        Assert.Contains($"\"id\":\"{serverId}\"", Assert.Single(server.Sent));
    }

    private static string ContractFile([CallerFilePath] string path = "") =>
        Path.GetFullPath(Path.Combine(Path.GetDirectoryName(path)!, "../../contracts/openapi.yaml"));

    private sealed class Server : HttpMessageHandler
    {
        public List<string> Calls { get; } = new();
        public List<string> Sent { get; } = new();
        public Func<string, string>? Answer { get; init; }
        public HttpStatusCode Status { get; init; } = HttpStatusCode.OK;
        public string Body { get; init; } = """{"tokens":{"accessToken":"a","refreshToken":"r","expiresIn":60}}""";

        public async Task<BackendApiClient> ClientAsync()
        {
            var store = new MemoryAuthTokenStore();
            await store.SetTokensAsync("a", "r");
            var client = new BackendApiClient(new HttpClient(this), store);
            await client.InitializeAsync();
            return client;
        }

        protected override async Task<HttpResponseMessage> SendAsync(HttpRequestMessage request, CancellationToken cancellationToken)
        {
            var url = request.RequestUri!.AbsoluteUri;
            Calls.Add(url);
            if (request.Content != null)
                Sent.Add(await request.Content.ReadAsStringAsync(cancellationToken));
            return new HttpResponseMessage(Status)
            {
                Content = new StringContent(Answer?.Invoke(url) ?? Body, Encoding.UTF8, "application/json")
            };
        }
    }
}
