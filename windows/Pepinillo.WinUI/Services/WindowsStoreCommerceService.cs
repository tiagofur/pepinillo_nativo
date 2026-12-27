using System;
using System.Threading.Tasks;
using Pepinillo.Core.Models;
using Pepinillo.Core.Services;
using Windows.Services.Store;
using WinRT.Interop;

namespace Pepinillo.WinUI.Services;

/// <summary>
/// StoreContext IAP path. Falls back to backend/free when package identity is missing (dev unpackaged / non-Store).
/// </summary>
public class WindowsStoreCommerceService : StoreCommerceService
{
    public WindowsStoreCommerceService(IBackendApiClient backendClient, IPlanMemory memory)
        : base(backendClient, memory)
    {
    }

    public override async Task<SubscriptionStatus> CheckStoreEntitlementsAsync()
    {
        LastError = null;
        var backend = await TryGetBackendStatusAsync();
        var store = await ScanStoreLicensesAsync();
        return Settle(backend, store);
    }

    public override Task<CommerceResult> PurchasePepinilloPlusAsync() =>
        RequestPurchaseAsync(ProductCatalog.PepinilloPlusStoreId);

    public override Task<CommerceResult> SubscribeEverywherePlusAsync(bool annual = false) =>
        RequestPurchaseAsync(annual
            ? ProductCatalog.EverywhereAnnualStoreId
            : ProductCatalog.EverywhereMonthlyStoreId);

    private async Task<CommerceResult> RequestPurchaseAsync(string storeId)
    {
        LastError = null;
        try
        {
            var context = CreateStoreContext();
            var result = await context.RequestPurchaseAsync(storeId);
            return await MapPurchaseStatusAsync(result);
        }
        catch (Exception ex)
        {
            // Missing package identity / unpackaged often surfaces as exceptions.
            AppData.Log(ex);
            return Fail(LooksLikeIdentityFailure(ex) ? "Paywall.StoreIdentity" : "Paywall.PurchaseFailed");
        }
    }

    private CommerceResult Fail(string key)
    {
        LastError = Loc.T(key);
        return CommerceResult.Fail(LastError);
    }

    private async Task<CommerceResult> MapPurchaseStatusAsync(StorePurchaseResult result)
    {
        switch (result.Status)
        {
            case StorePurchaseStatus.Succeeded:
            case StorePurchaseStatus.AlreadyPurchased:
            {
                var status = await CheckStoreEntitlementsAsync();
                return CommerceResult.Ok(Loc.T("Paywall.Purchased"), status);
            }
            case StorePurchaseStatus.NotPurchased:
                return Fail("Paywall.Cancelled");
            case StorePurchaseStatus.NetworkError:
            case StorePurchaseStatus.ServerError:
                return Fail("Paywall.StoreNetwork");
            default:
                if (result.ExtendedError is { } error)
                    AppData.Log(error);
                return Fail("Paywall.PurchaseFailed");
        }
    }

    /// <summary>
    /// Scans active add-on licenses. Prefers Everywhere when both Plus and Everywhere are present.
    /// </summary>
    private async Task<SubscriptionStatus?> ScanStoreLicensesAsync()
    {
        try
        {
            var context = CreateStoreContext();
            var license = await context.GetAppLicenseAsync();
            if (license?.AddOnLicenses == null)
                return null;

            SubscriptionStatus? plus = null;
            SubscriptionStatus? everywhere = null;

            foreach (var pair in license.AddOnLicenses)
            {
                var addOn = pair.Value;
                if (addOn == null || !addOn.IsActive)
                    continue;

                var key = (pair.Key ?? string.Empty) + " " + (addOn.InAppOfferToken ?? string.Empty);

                if (key.Contains("everywhere", StringComparison.OrdinalIgnoreCase)
                    || key.Contains(ProductCatalog.EverywhereMonthlyStoreId, StringComparison.OrdinalIgnoreCase)
                    || key.Contains(ProductCatalog.EverywhereAnnualStoreId, StringComparison.OrdinalIgnoreCase))
                {
                    everywhere = new SubscriptionStatus
                    {
                        Tier = EntitlementTier.EverywherePlus,
                        SourceStore = "MicrosoftStore",
                        ExpirationDate = addOn.ExpirationDate.UtcDateTime
                    };
                    continue;
                }

                if (key.Contains("pepinillo_plus", StringComparison.OrdinalIgnoreCase)
                    || key.Contains(ProductCatalog.PepinilloPlusStoreId, StringComparison.OrdinalIgnoreCase))
                {
                    plus = new SubscriptionStatus
                    {
                        Tier = EntitlementTier.PepinilloPlus,
                        SourceStore = "MicrosoftStore",
                        ExpirationDate = addOn.ExpirationDate.UtcDateTime
                    };
                }
            }

            return MergeStatuses(everywhere, plus);
        }
        catch (Exception ex)
        {
            System.Diagnostics.Debug.WriteLine($"StoreContext entitlement check failed: {ex.Message}");
            if (LooksLikeIdentityFailure(ex))
                LastError ??= Loc.T("Paywall.StoreIdentity");
            return null;
        }
    }

    /// <summary>
    /// WinUI often requires InitializeWithWindow so purchase dialogs can parent correctly.
    /// </summary>
    private static StoreContext CreateStoreContext()
    {
        var context = StoreContext.GetDefault();
        try
        {
            var window = App.MainWindowInstance;
            if (window != null)
            {
                var hwnd = WindowNative.GetWindowHandle(window);
                InitializeWithWindow.Initialize(context, hwnd);
            }
        }
        catch (Exception ex)
        {
            System.Diagnostics.Debug.WriteLine($"StoreContext InitializeWithWindow skipped: {ex.Message}");
        }

        return context;
    }

    private static bool LooksLikeIdentityFailure(Exception ex)
    {
        var text = ex.ToString();
        return text.Contains("0x803F6107", StringComparison.OrdinalIgnoreCase)
               || text.Contains("package identity", StringComparison.OrdinalIgnoreCase)
               || text.Contains("no store", StringComparison.OrdinalIgnoreCase)
               || text.Contains("StoreContext", StringComparison.OrdinalIgnoreCase)
                  && text.Contains("not available", StringComparison.OrdinalIgnoreCase);
    }
}
