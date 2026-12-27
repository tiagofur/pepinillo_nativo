using System;
using System.Threading.Tasks;
using CommunityToolkit.Mvvm.ComponentModel;
using CommunityToolkit.Mvvm.Input;
using Pepinillo.Core.Models;
using Pepinillo.Core.Services;

namespace Pepinillo.Core.ViewModels;

public partial class PaywallViewModel : ObservableObject
{
    private readonly IStoreCommerceService _commerce;
    private readonly IEntitlementService? _entitlements;
    private readonly ILocalizationService? _localizer;
    private readonly ISettingsService? _settings;

    [ObservableProperty]
    private string _currentTierLabel = "Your plan: Free";

    [ObservableProperty]
    private string _statusMessage = string.Empty;

    [ObservableProperty]
    private bool _isBusy;

    [ObservableProperty]
    private string _pepinilloPlusPrice = ProductCatalog.PepinilloPlusPriceDisplay;

    [ObservableProperty]
    private string _everywhereMonthlyPrice = ProductCatalog.EverywhereMonthlyPriceDisplay;

    [ObservableProperty]
    private string _everywhereAnnualPrice = ProductCatalog.EverywhereAnnualPriceDisplay;

    [ObservableProperty]
    private string _pepinilloPlusPurchaseType = ProductCatalog.PepinilloPlusPurchaseType;

    [ObservableProperty]
    private bool _isFreeTier = true;

    [ObservableProperty]
    private string _titleLabel = "Upgrade Pepinillo";

    [ObservableProperty]
    private string _freeBlurbLabel =
        "The free plan includes Pomodoro, Stopwatch, 10 open tasks and 7 days of statistics.";

    [ObservableProperty]
    private string _subscriptionLabel = "Subscription";

    [ObservableProperty]
    private string _buyPlusLabel = "Buy Pepinillo+";

    [ObservableProperty]
    private string _subscribeMonthlyLabel = "Subscribe monthly";

    [ObservableProperty]
    private string _subscribeAnnualLabel = "Subscribe annual";

    [ObservableProperty]
    private string _restoreLabel = "Restore purchases";

    [ObservableProperty]
    private string _manageStoreLabel = "Manage purchases in Microsoft Store";

    [ObservableProperty]
    private string _notASubscriptionLabel = "One-time purchase, for this Windows account";

    /// <summary>Inverse of <see cref="IsBusy"/> for XAML IsEnabled bindings.</summary>
    public bool CanInteract => !IsBusy;

    public PaywallViewModel(
        IStoreCommerceService commerce,
        IEntitlementService? entitlements = null,
        ILocalizationService? localizer = null,
        ISettingsService? settings = null)
    {
        _commerce = commerce;
        _entitlements = entitlements;
        _localizer = localizer;
        _settings = settings;
    }

    partial void OnIsBusyChanged(bool value)
    {
        OnPropertyChanged(nameof(CanInteract));
        NotifyCommerceCommandsCanExecuteChanged();
    }

    private bool CanRunCommerce() => !IsBusy;

    public async Task LoadAsync()
    {
        await ApplyLanguageAsync();
        try
        {
            var status = await _commerce.CheckStoreEntitlementsAsync();
            ApplyTierToUi(status);
            NotifyEntitlements(status);
        }
        catch
        {
            CurrentTierLabel = T("Paywall.CurrentTierFree", "Your plan: Free");
            IsFreeTier = true;
        }
    }

    [RelayCommand(CanExecute = nameof(CanRunCommerce))]
    private async Task PurchasePepinilloPlusAsync()
    {
        await RunCommerceAsync(() => _commerce.PurchasePepinilloPlusAsync());
    }

    [RelayCommand(CanExecute = nameof(CanRunCommerce))]
    private async Task SubscribeMonthlyAsync()
    {
        await RunCommerceAsync(() => _commerce.SubscribeEverywherePlusAsync(annual: false));
    }

    [RelayCommand(CanExecute = nameof(CanRunCommerce))]
    private async Task SubscribeAnnualAsync()
    {
        await RunCommerceAsync(() => _commerce.SubscribeEverywherePlusAsync(annual: true));
    }

    [RelayCommand(CanExecute = nameof(CanRunCommerce))]
    private async Task RestorePurchasesAsync()
    {
        IsBusy = true;
        try
        {
            var status = await _commerce.RestorePurchasesAsync();
            ApplyTierToUi(status);
            NotifyEntitlements(status);

            if (status.IsActive)
            {
                StatusMessage = T("Paywall.RestoreSuccess", "Purchases restored. Your plan is active.");
            }
            else if (!string.IsNullOrWhiteSpace(_commerce.LastError))
            {
                StatusMessage = T("Paywall.RestoreUnavailable",
                    "Could not check your purchases. Check your connection and that you are signed in to Microsoft Store.");
            }
            else
            {
                StatusMessage = T("Paywall.RestoreNone", "No active purchases found. You are on the free plan.");
            }
        }
        catch (Exception ex)
        {
            StatusMessage = string.Format(
                T("Paywall.RestoreError", "Restore error: {0}"),
                ex.Message);
        }
        finally
        {
            IsBusy = false;
        }
    }

    private async Task RunCommerceAsync(Func<Task<CommerceResult>> action)
    {
        IsBusy = true;
        try
        {
            var result = await action();
            StatusMessage = result.Message;

            if (result.Status != null)
            {
                ApplyTierToUi(result.Status);
                NotifyEntitlements(result.Status);
            }
            else
            {
                var status = await _commerce.CheckStoreEntitlementsAsync();
                ApplyTierToUi(status);
                if (result.Success)
                    NotifyEntitlements(status);
            }
        }
        catch (Exception ex)
        {
            StatusMessage = string.Format(
                T("Paywall.PurchaseError", "Purchase error: {0}"),
                ex.Message);
        }
        finally
        {
            IsBusy = false;
        }
    }

    private void ApplyTierToUi(SubscriptionStatus status)
    {
        CurrentTierLabel = string.Format(
            T("Paywall.CurrentTier", "Your plan: {0}"),
            FormatTier(status.Tier));
        IsFreeTier = status.Tier == EntitlementTier.Free;
    }

    private void NotifyEntitlements(SubscriptionStatus status)
    {
        _entitlements?.ApplyStatus(status);
    }

    private void NotifyCommerceCommandsCanExecuteChanged()
    {
        PurchasePepinilloPlusCommand.NotifyCanExecuteChanged();
        SubscribeMonthlyCommand.NotifyCanExecuteChanged();
        SubscribeAnnualCommand.NotifyCanExecuteChanged();
        RestorePurchasesCommand.NotifyCanExecuteChanged();
    }

    private string FormatTier(EntitlementTier tier) =>
        tier switch
        {
            EntitlementTier.PepinilloPlus => T("Paywall.TierPlus", "Pepinillo+"),
            EntitlementTier.EverywherePlus => T("Paywall.TierEverywhere", "Everywhere / AI+"),
            _ => T("Paywall.TierFree", "Free")
        };

    private async Task ApplyLanguageAsync()
    {
        if (_localizer == null) return;

        if (_settings != null)
        {
            try
            {
                var settings = await _settings.GetSettingsAsync();
                _localizer.SetLanguage(settings.PreferredLanguage);
            }
            catch
            {
                // keep current
            }
        }

        TitleLabel = T("Paywall.Title", "More room to focus");
        FreeBlurbLabel = T("Paywall.FreeBlurb", FreeBlurbLabel);
        SubscriptionLabel = T("Paywall.Subscription", "Subscription");
        EverywhereMonthlyPrice = string.Format(T("Paywall.PerMonth", "{0}/month"), ProductCatalog.EverywhereMonthlyPriceDisplay);
        EverywhereAnnualPrice = string.Format(T("Paywall.PerYear", "{0}/year"), ProductCatalog.EverywhereAnnualPriceDisplay);
        BuyPlusLabel = T("Paywall.BuyPlus", "Buy Pepinillo+");
        SubscribeMonthlyLabel = T("Paywall.SubscribeMonthly", "Monthly");
        SubscribeAnnualLabel = T("Paywall.SubscribeAnnual", "Yearly");
        RestoreLabel = T("Paywall.Restore", "Restore purchases");
        ManageStoreLabel = T("Paywall.ManageStore", "Manage purchases in Microsoft Store");
        NotASubscriptionLabel = T("Paywall.NotASubscription", "One-time purchase, for this Windows account");

        // Prefer localized one-time badge over catalog English when available.
        PepinilloPlusPurchaseType = NotASubscriptionLabel;
    }

    private string T(string key, string fallback) =>
        _localizer?.GetString(key) ?? fallback;
}
