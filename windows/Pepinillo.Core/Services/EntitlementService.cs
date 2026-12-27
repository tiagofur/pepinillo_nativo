using System;
using System.Threading.Tasks;
using Pepinillo.Core.Models;

namespace Pepinillo.Core.Services;

/// <summary>
/// Caches last <see cref="SubscriptionStatus"/> from commerce and evaluates FREE vs Plus limits.
/// </summary>
public class EntitlementService : IEntitlementService
{
    public const int FreeMaxIncompleteRootTasks = 10;
    public const int FreeAnalyticsHistoryDays = 7;

    private readonly IStoreCommerceService _commerce;
    private SubscriptionStatus? _overrideStatus;
    private EntitlementTier _announced;

    public EntitlementService(IStoreCommerceService commerce)
    {
        _commerce = commerce;
        _announced = CurrentTier;
    }

    public event EventHandler? Changed;

    public SubscriptionStatus? CachedStatus => _overrideStatus ?? _commerce.CachedStatus;

    public EntitlementTier CurrentTier => CachedStatus?.Tier ?? EntitlementTier.Free;

    public bool IsPremium =>
        CurrentTier is EntitlementTier.PepinilloPlus or EntitlementTier.EverywherePlus;

    public bool CanUseFocusMode(FocusMode mode) =>
        IsPremium || mode is FocusMode.Pomodoro or FocusMode.Stopwatch;

    public bool CanCreateIncompleteRootTask(int currentIncompleteRootCount) =>
        IsPremium || currentIncompleteRootCount < FreeMaxIncompleteRootTasks;

    public bool CanCreateSubtask => IsPremium;

    public bool CanUseRecurrence => IsPremium;

    public int MaxAnalyticsHistoryDays => IsPremium ? int.MaxValue : FreeAnalyticsHistoryDays;

    public bool CanUseTheme(string themeName) =>
        IsPremium || AppThemeCatalog.IsFreeTheme(themeName);

    public bool CanExport => IsPremium;

    public async Task RefreshAsync()
    {
        _overrideStatus = null;
        await _commerce.CheckStoreEntitlementsAsync();
        Announce();
    }

    public void ApplyStatus(SubscriptionStatus status)
    {
        // What commerce just answered needs no override: one would hide the next answer.
        _overrideStatus = ReferenceEquals(status, _commerce.CachedStatus) ? null : status;
        Announce();
    }

    private void Announce()
    {
        if (_announced == CurrentTier)
            return;

        _announced = CurrentTier;
        Changed?.Invoke(this, EventArgs.Empty);
    }
}
