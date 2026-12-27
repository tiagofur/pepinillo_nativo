using Pepinillo.Core.Services;

namespace Pepinillo.WinUI.Services;

/// <summary>Keeps the last confirmed plan next to the database.</summary>
public sealed class PlanMemory : IPlanMemory
{
    private const string PlanFile = "plan.json";

    public ConfirmedPlan? Load() => AppData.Read<ConfirmedPlan>(PlanFile);

    public void Save(ConfirmedPlan? plan)
    {
        if (plan == null)
            AppData.Delete(PlanFile);
        else
            AppData.Write(PlanFile, plan);
    }
}
