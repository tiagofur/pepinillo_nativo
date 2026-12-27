using Microsoft.EntityFrameworkCore;
using Pepinillo.Core.Data;
using Pepinillo.Core.Models;
using Pepinillo.Core.Models.Sync;
using Pepinillo.Core.Services;
using Pepinillo.Core.ViewModels;

namespace Pepinillo.Core.Tests;

/// <summary>The paid plan through sign in, sign out and days without network.</summary>
public sealed class PlanMemoryTests
{
    private static readonly SubscriptionStatus Everywhere = new() { Tier = EntitlementTier.EverywherePlus, SourceStore = "Stripe" };

    private readonly Memory _memory = new();
    private readonly Account _account = new();
    private readonly ManualClock _clock = new();

    private EntitlementService Start() => new(new StoreCommerceService(_account, _memory, _clock));

    [Fact]
    public async Task SignIn_AfterVisitingThePaywall_UnlocksThePlan()
    {
        var commerce = new StoreCommerceService(_account, _memory, _clock);
        var plan = new EntitlementService(commerce);
        var changes = 0;
        plan.Changed += (_, _) => changes++;
        await new PaywallViewModel(commerce, plan).LoadAsync();
        Assert.False(plan.IsPremium);
        await using var db = new PepinilloDbContext(new DbContextOptionsBuilder<PepinilloDbContext>()
            .UseInMemoryDatabase(Guid.NewGuid().ToString()).Options);
        var settings = new SettingsService(db);
        _account.Plan = Everywhere;
        var auth = new AuthViewModel(
            _account,
            new SyncService(_account, new FocusSessionService(db), commerce, settings),
            settings,
            new LocalizationService(),
            plan)
        {
            Email = "ana@example.com",
            Password = "secret"
        };

        await auth.LoginCommand.ExecuteAsync(null);
        Assert.Equal(EntitlementTier.EverywherePlus, plan.CurrentTier);

        await auth.LogoutCommand.ExecuteAsync(null);
        Assert.False(plan.IsPremium);
        Assert.Null(_memory.Plan);
        Assert.Equal(2, changes);
    }

    [Fact]
    public async Task WithoutNetwork_TheConfirmedPlanStands_ForTwoWeeks()
    {
        _account.IsAuthenticated = true;
        _account.Plan = Everywhere;
        await Start().RefreshAsync();
        _account.Plan = new SubscriptionStatus { IsConfirmed = false };

        _clock.Advance(TimeSpan.FromDays(13));
        var plan = Start();
        Assert.True(plan.IsPremium); // Before the first answer.
        await plan.RefreshAsync();
        Assert.True(plan.IsPremium);

        _clock.Advance(TimeSpan.FromDays(2));
        await plan.RefreshAsync();
        Assert.False(plan.IsPremium);
    }

    [Fact]
    public async Task APlanTheServerEnded_IsNotKept()
    {
        _account.IsAuthenticated = true;
        _account.Plan = Everywhere;
        var plan = Start();
        await plan.RefreshAsync();

        _account.Plan = new SubscriptionStatus();
        await plan.RefreshAsync();

        Assert.False(plan.IsPremium);
        Assert.Null(_memory.Plan);
    }

    [Fact]
    public async Task AnExpiredPlan_IsNotKeptOffline()
    {
        _account.IsAuthenticated = true;
        _account.Plan = new SubscriptionStatus
        {
            Tier = EntitlementTier.EverywherePlus,
            ExpirationDate = _clock.GetUtcNow().UtcDateTime.AddDays(1)
        };
        await Start().RefreshAsync();
        _account.Plan = new SubscriptionStatus { IsConfirmed = false };

        _clock.Advance(TimeSpan.FromDays(2));

        Assert.False(Start().IsPremium);
    }

    private sealed class Memory : IPlanMemory
    {
        public ConfirmedPlan? Plan { get; private set; }

        public ConfirmedPlan? Load() => Plan;

        public void Save(ConfirmedPlan? plan) => Plan = plan;
    }

    private sealed class Account : IBackendApiClient
    {
        public SubscriptionStatus Plan { get; set; } = new();
        public bool IsAuthenticated { get; set; }
        public string? AuthToken => null;
        public int? LastStatusCode => null;
        public string? LastError => null;

        public Task InitializeAsync() => Task.CompletedTask;
        public Task<bool> LoginAsync(string email, string password) => Task.FromResult(IsAuthenticated = true);
        public Task<bool> RegisterAsync(string email, string password, string name) => LoginAsync(email, password);
        public Task<bool> RefreshAsync() => Task.FromResult(false);

        public Task LogoutAsync()
        {
            IsAuthenticated = false;
            return Task.CompletedTask;
        }

        public Task<SessionSyncClientResult> SyncSessionsAsync(IEnumerable<FocusSession> sessions, DateTime? lastSyncAt = null) =>
            Task.FromResult(new SessionSyncClientResult { Success = false });

        // Sync fails: the plan must not depend on it.
        public Task<FullSyncClientResult> PullSessionsAsync(int limit = 100, string? sessionCursor = null) =>
            Task.FromResult(new FullSyncClientResult { Success = false });

        public Task<SubscriptionStatus> GetSubscriptionStatusAsync() => Task.FromResult(Plan);
    }
}
