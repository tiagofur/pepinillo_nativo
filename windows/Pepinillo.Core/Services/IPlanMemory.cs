using System;
using Pepinillo.Core.Models;

namespace Pepinillo.Core.Services;

/// <summary>Last plan a source confirmed. <paramref name="FromStore"/>: Microsoft Store, otherwise the account.</summary>
public sealed record ConfirmedPlan(SubscriptionStatus Status, DateTime ConfirmedAtUtc, bool FromStore);

/// <summary>Keeps the last confirmed plan between runs, so a trip without network does not lock what was paid.</summary>
public interface IPlanMemory
{
    ConfirmedPlan? Load();

    /// <summary>Null forgets the plan.</summary>
    void Save(ConfirmedPlan? plan);
}
