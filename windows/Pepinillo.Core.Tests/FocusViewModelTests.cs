using System;
using System.Collections.Generic;
using System.Threading.Tasks;
using Pepinillo.Core.Models;
using Pepinillo.Core.Services;
using Pepinillo.Core.ViewModels;
using Xunit;

namespace Pepinillo.Core.Tests;

public class FocusViewModelTests
{
    private static FocusViewModel CreateVm(
        IFocusEngineService? engine = null,
        FakeSessionService? sessions = null,
        IEntitlementService? entitlements = null)
    {
        engine ??= new FocusEngineService();
        sessions ??= new FakeSessionService();
        return new FocusViewModel(
            engine,
            new FakeSettingsService(),
            sessions,
            new FakeTaskService(),
            new FakeNotificationService(),
            new FakeFocusAssistService(),
            entitlements: entitlements);
    }

    private static IEntitlementService FreeEntitlements()
    {
        var e = new EntitlementService(new StoreCommerceService(new NoAuthBackend()));
        e.ApplyStatus(new SubscriptionStatus { Tier = EntitlementTier.Free });
        return e;
    }

    private static IEntitlementService PlusEntitlements()
    {
        var e = new EntitlementService(new StoreCommerceService(new NoAuthBackend()));
        e.ApplyStatus(new SubscriptionStatus { Tier = EntitlementTier.PepinilloPlus });
        return e;
    }

    [Fact]
    public void InitialViewModel_ShouldHaveDefaultPomodoroTime()
    {
        using var engine = new FocusEngineService();
        var vm = CreateVm(engine);

        Assert.Equal("25:00", vm.FormattedTime);
        Assert.Equal(SessionState.Idle, vm.CurrentState);
        Assert.Equal(FocusMode.Pomodoro, vm.SelectedMode);
    }

    [Fact]
    public void SelectMode_Flowtime_OnPlus_ShouldUpdateFormattedTime()
    {
        using var engine = new FocusEngineService();
        var vm = CreateVm(engine, entitlements: PlusEntitlements());

        vm.SelectModeCommand.Execute(FocusMode.Flowtime);

        Assert.Equal(FocusMode.Flowtime, vm.SelectedMode);
        // Idle Flowtime shows remaining soft target (count-up only while running).
        Assert.Equal("30:00", vm.FormattedTime);
        Assert.Equal(1800, engine.TargetDurationSeconds);
        Assert.Equal(string.Empty, vm.PaywallFeatureHint);
    }

    [Fact]
    public void Free_BlocksFlowtimeSelection()
    {
        using var engine = new FocusEngineService();
        var vm = CreateVm(engine, entitlements: FreeEntitlements());
        string? requested = null;
        vm.PremiumFeatureRequested += (_, feature) => requested = feature;

        vm.SelectModeCommand.Execute(FocusMode.Flowtime);

        Assert.Equal(FocusMode.Pomodoro, vm.SelectedMode);
        Assert.Equal("Flowtime", vm.PaywallFeatureHint);
        Assert.Equal("Flowtime", requested);
        Assert.Contains("Pepinillo+", vm.StatusLabel);
    }

    [Fact]
    public void Free_BlocksTimeBlockingStart()
    {
        using var engine = new FocusEngineService();
        var vm = CreateVm(engine, entitlements: FreeEntitlements());

        // Force selected mode without SelectMode (edge case).
        vm.GetType().GetProperty(nameof(FocusViewModel.SelectedMode))!
            .SetValue(vm, FocusMode.TimeBlocking);

        vm.StartSessionCommand.Execute(null);

        Assert.Equal(SessionState.Idle, engine.CurrentState);
        Assert.Equal("Time Blocking", vm.PaywallFeatureHint);
    }

    [Fact]
    public void Plus_AllowsFlowtime()
    {
        using var engine = new FocusEngineService();
        var vm = CreateVm(engine, entitlements: PlusEntitlements());

        vm.SelectModeCommand.Execute(FocusMode.Flowtime);
        vm.StartSessionCommand.Execute(null);

        Assert.Equal(FocusMode.Flowtime, vm.SelectedMode);
        Assert.Equal(SessionState.Running, engine.CurrentState);
    }

    [Fact]
    public void SelectMode_TimeBlocking_OnPlus_ShouldUseSixtyMinutesDefault()
    {
        using var engine = new FocusEngineService();
        var vm = CreateVm(engine, entitlements: PlusEntitlements());

        vm.SelectModeCommand.Execute(FocusMode.TimeBlocking);

        Assert.Equal(FocusMode.TimeBlocking, vm.SelectedMode);
        Assert.Equal(3600, engine.TargetDurationSeconds);
        Assert.Equal("1:00:00", vm.FormattedTime);
    }

    [Fact]
    public async Task SaveJournal_ShouldPersistViaSessionService()
    {
        using var engine = new FocusEngineService();
        var sessions = new FakeSessionService();
        var vm = CreateVm(engine, sessions);

        var session = new FocusSession
        {
            Id = Guid.NewGuid(),
            Mode = FocusMode.Pomodoro,
            ElapsedSeconds = 1500,
            IsCompleted = true
        };
        await sessions.SaveSessionAsync(session);

        vm.GetType().GetProperty(nameof(FocusViewModel.PendingJournalSession))!
            .SetValue(vm, session);
        vm.JournalNoteDraft = "Deep work done";
        vm.JournalEnergyRating = 4;
        vm.ShowJournalPanel = true;

        await vm.SaveJournalCommand.ExecuteAsync(null);

        Assert.Single(sessions.JournalUpdates);
        Assert.Equal(session.Id, sessions.JournalUpdates[0].Id);
        Assert.Equal("Deep work done", sessions.JournalUpdates[0].Note);
        Assert.Equal(4, sessions.JournalUpdates[0].Rating);
        Assert.False(vm.ShowJournalPanel);
    }

    private sealed class FakeSettingsService : ISettingsService
    {
        private UserSettings _settings = new();

        public Task<UserSettings> GetSettingsAsync() => Task.FromResult(_settings);
        public Task SaveSettingsAsync(UserSettings settings)
        {
            _settings = settings;
            return Task.CompletedTask;
        }
    }

    private sealed class FakeSessionService : IFocusSessionService
    {
        public List<FocusSession> Saved { get; } = new();
        public List<(Guid Id, string? Note, int? Rating)> JournalUpdates { get; } = new();

        public Task SaveSessionAsync(FocusSession session)
        {
            Saved.Add(session);
            return Task.CompletedTask;
        }

        public Task UpdateJournalAsync(Guid sessionId, string? journalNote, int? energyRating)
        {
            JournalUpdates.Add((sessionId, journalNote, energyRating));
            return Task.CompletedTask;
        }

        public Task<List<FocusSession>> GetRecentSessionsAsync(int count = 20) =>
            Task.FromResult(new List<FocusSession>());

        public Task<List<FocusSession>> GetSessionsInRangeAsync(DateTime utcStartInclusive, DateTime utcEndExclusive) =>
            Task.FromResult(new List<FocusSession>());

        public Task<int> GetTodayFocusMinutesAsync(DateTime? utcNow = null) => Task.FromResult(0);

        public Task<int> GetTotalFocusSecondsAsync(DateTime utcStartInclusive, DateTime utcEndExclusive) =>
            Task.FromResult(0);

        public Task<(int CurrentStreak, int BestStreak, bool ProtectionApplied)> GetStreaksAsync(DateTime? utcToday = null) =>
            Task.FromResult((0, 0, false));

        public Task<List<ModeBreakdownItem>> GetModeBreakdownAsync(DateTime utcStartInclusive, DateTime utcEndExclusive) =>
            Task.FromResult(new List<ModeBreakdownItem>());

        public Task<List<FocusSession>> GetUnsyncedCompletedSessionsAsync() =>
            Task.FromResult(new List<FocusSession>());

        public Task MarkSessionsSyncedAsync(IEnumerable<Guid> sessionIds) => Task.CompletedTask;

        public Task<int> MergeRemoteAsync(IReadOnlyCollection<FocusSession> page) => Task.FromResult(0);
    }

    private sealed class FakeTaskService : ITaskService
    {
        public Task<List<TaskItem>> GetAllTasksAsync() => Task.FromResult(new List<TaskItem>());
        public Task<List<TaskItem>> GetTodayTasksAsync() => Task.FromResult(new List<TaskItem>());
        public Task<List<TaskItem>> GetUpcomingTasksAsync() => Task.FromResult(new List<TaskItem>());
        public Task<List<TaskItem>> GetInboxTasksAsync() => Task.FromResult(new List<TaskItem>());
        public Task<TaskItem> CreateTaskAsync(string title, string? description = null, int estimatedMinutes = 25, DateTime? dueDate = null, Guid? parentTaskId = null, int priority = 0, string energyLevel = "", string? recurrenceRule = null, int estimatedPomodoros = 0) =>
            Task.FromResult(new TaskItem { Title = title });
        public Task<TaskItem?> UpdateTaskAsync(TaskItem task) => Task.FromResult<TaskItem?>(task);
        public Task ToggleTaskCompletionAsync(Guid taskId) => Task.CompletedTask;
        public Task DeleteTaskAsync(Guid taskId) => Task.CompletedTask;
        public Task SetCompletedAsync(Guid taskId, bool completed) => Task.CompletedTask;
        public Task CreditFocusAsync(Guid taskId, int minutes, bool finishedPomodoro) => Task.CompletedTask;
        public Task ReorderAsync(IReadOnlyList<Guid> orderedIds) => Task.CompletedTask;
        public Task RestoreTaskAsync(TaskItem task) => Task.CompletedTask;
    }

    private sealed class FakeNotificationService : INotificationService
    {
        public void ShowSessionCompletedToast(string sessionName, int durationMinutes) { }
        public void ShowBreakStartedToast(bool isLongBreak) { }
        public void ShowBreakCompletedToast() { }
        public void ShowStreakMilestoneToast(int streakDays) { }
    }

    private sealed class FakeFocusAssistService : IFocusAssistService
    {
        public string FocusAssistStatus => "Focus Assist: test host";
        public void BeginFocusSession() { }
        public void EndFocusSession() { }
    }

    private sealed class NoAuthBackend : IBackendApiClient
    {
        public bool IsAuthenticated => false;
        public string? AuthToken => null;
        public int? LastStatusCode => null;
        public string? LastError => null;
        public Task InitializeAsync() => Task.CompletedTask;
        public Task<bool> LoginAsync(string email, string password) => Task.FromResult(false);
        public Task<bool> RegisterAsync(string email, string password, string name) => Task.FromResult(false);
        public Task<bool> RefreshAsync() => Task.FromResult(false);
        public Task LogoutAsync() => Task.CompletedTask;
        public Task<Pepinillo.Core.Models.Sync.SessionSyncClientResult> SyncSessionsAsync(
            System.Collections.Generic.IEnumerable<FocusSession> sessions,
            System.DateTime? lastSyncAt = null) =>
            Task.FromResult(new Pepinillo.Core.Models.Sync.SessionSyncClientResult { Success = false });
        public Task<Pepinillo.Core.Models.Sync.FullSyncClientResult> PullSessionsAsync(
            int limit = 100, string? sessionCursor = null) =>
            Task.FromResult(new Pepinillo.Core.Models.Sync.FullSyncClientResult { Success = false });
        public Task<SubscriptionStatus> GetSubscriptionStatusAsync() =>
            Task.FromResult(new SubscriptionStatus { Tier = EntitlementTier.Free });

    }
}
