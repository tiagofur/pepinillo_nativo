using System;
using System.Text.Json.Serialization;

namespace Pepinillo.Core.Models.Sync;

/// <summary>
/// Plan fields of <c>GET /users/me</c>. The server sends what each store
/// granted, not the result, so the client combines them with the same rule
/// (<c>User.EffectiveTierAt</c> in the backend).
/// </summary>
public sealed class AccountPlanDto
{
    [JsonPropertyName("subscriptionTier")]
    public string? SubscriptionTier { get; set; }

    [JsonPropertyName("subscriptionExpiresAt")]
    public DateTimeOffset? SubscriptionExpiresAt { get; set; }

    [JsonPropertyName("pepinilloPlusEntitlementAt")]
    public DateTimeOffset? PepinilloPlusEntitlementAt { get; set; }

    [JsonPropertyName("stripeTier")]
    public string? StripeTier { get; set; }

    [JsonPropertyName("stripeExpiresAt")]
    public DateTimeOffset? StripeExpiresAt { get; set; }

    /// <summary>The strongest plan in force. A one-time Pepinillo+ outlives a subscription that ended.</summary>
    public SubscriptionStatus ToStatus(DateTimeOffset now)
    {
        if (IsEverywhere(SubscriptionTier) && (SubscriptionExpiresAt == null || SubscriptionExpiresAt > now))
            return Status(EntitlementTier.EverywherePlus, SubscriptionExpiresAt);
        if (IsEverywhere(StripeTier) && StripeExpiresAt > now)
            return Status(EntitlementTier.EverywherePlus, StripeExpiresAt);

        var plus = PepinilloPlusEntitlementAt != null || SubscriptionTier == Plus || StripeTier == Plus;
        return Status(plus ? EntitlementTier.PepinilloPlus : EntitlementTier.Free, null);
    }

    private const string Plus = "pepinillo_plus";

    private static bool IsEverywhere(string? tier) => tier is "everywhere_monthly" or "everywhere_annual";

    private static SubscriptionStatus Status(EntitlementTier tier, DateTimeOffset? expires) => new()
    {
        Tier = tier,
        SourceStore = "Backend",
        ExpirationDate = expires?.UtcDateTime
    };
}
