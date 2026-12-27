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
        var contract = File.ReadAllText(ContractFile());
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

    private static string ContractFile([CallerFilePath] string path = "") =>
        Path.GetFullPath(Path.Combine(Path.GetDirectoryName(path)!, "../../contracts/openapi.yaml"));

    private sealed class Server : HttpMessageHandler
    {
        public List<string> Calls { get; } = new();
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

        protected override Task<HttpResponseMessage> SendAsync(HttpRequestMessage request, CancellationToken cancellationToken)
        {
            Calls.Add(request.RequestUri!.ToString());
            return Task.FromResult(new HttpResponseMessage(Status) { Content = new StringContent(Body, Encoding.UTF8, "application/json") });
        }
    }
}
