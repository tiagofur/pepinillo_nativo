using Microsoft.EntityFrameworkCore;
using Pepinillo.Core.Data;
using Pepinillo.Core.Models;
using Pepinillo.Core.Services;
using Pepinillo.Core.ViewModels;

namespace Pepinillo.Core.Tests;

public sealed class PlanViewModelTests : IDisposable
{
    // Tuesday, 9:00.
    private static readonly DateTime Now = new(2026, 8, 4, 9, 0, 0);

    private readonly PepinilloDbContext _db = new(new DbContextOptionsBuilder<PepinilloDbContext>()
        .UseInMemoryDatabase(Guid.NewGuid().ToString()).Options);
    private readonly TaskService _tasks;
    private readonly EntitlementService _entitlements = new(new StoreCommerceService(null!));
    private readonly PlanViewModel _vm;

    public PlanViewModelTests()
    {
        _entitlements.ApplyStatus(new SubscriptionStatus { Tier = EntitlementTier.PepinilloPlus });
        _tasks = new TaskService(_db, _entitlements);
        _vm = new PlanViewModel(_tasks, new LocalizationService(), _entitlements, () => Now);
    }

    public void Dispose() => _db.Dispose();

    private async Task AddAsync(string text)
    {
        _vm.ComposerText = text;
        await _vm.AddCommand.ExecuteAsync(null);
    }

    [Fact]
    public async Task QuickCapture_IgnoresTheFilterOfTheOpenPage()
    {
        _vm.EnergyFilter = "deep";

        Assert.True(await _vm.CaptureAsync("Comprar pan"));

        Assert.Equal(string.Empty, Assert.Single(await _tasks.GetAllTasksAsync()).EnergyLevel);
    }

    [Fact]
    public async Task Editing_AfterThePlanEnded_KeepsTheRepetition()
    {
        await AddAsync("Contestar correos");
        await _vm.SetRecurrenceAsync(_vm.Selected!, "FREQ=DAILY");
        _entitlements.ApplyStatus(new SubscriptionStatus());

        await _vm.EditAsync(new[] { _vm.Selected! }, t => t.Title = "Contestar mensajes");
        Assert.Equal("FREQ=DAILY", _vm.Selected!.Task.RecurrenceRule);

        await _vm.EditAsync(new[] { _vm.Selected! }, t => t.RecurrenceRule = "FREQ=WEEKLY");
        Assert.Equal("FREQ=DAILY", _vm.Selected!.Task.RecurrenceRule);

        await _vm.EditAsync(new[] { _vm.Selected! }, t => t.RecurrenceRule = null);
        Assert.Null(_vm.Selected!.Task.RecurrenceRule);
    }

    [Fact]
    public async Task Composer_ReadsTheDate_AndSelectsTheNewTask()
    {
        _vm.ComposerText = "Llamar a Ana mañana";
        Assert.Equal("Tomorrow", _vm.ComposerDateHint);

        await _vm.AddCommand.ExecuteAsync(null);

        Assert.Equal("Llamar a Ana", _vm.Selected!.Title);
        Assert.Equal(Now.Date.AddDays(1), _vm.Selected.Task.DueDate);
        Assert.Equal(string.Empty, _vm.ComposerText);
        Assert.Equal((1, 0, 1), (_vm.AllCount, _vm.TodayCount, _vm.UpcomingCount));
    }

    [Fact]
    public async Task Sections_SplitByDate_AndTodayKeepsOverdue()
    {
        await _tasks.CreateTaskAsync("vencida", dueDate: Now.Date.AddDays(-2));
        await _tasks.CreateTaskAsync("hoy", dueDate: Now.Date);
        await _tasks.CreateTaskAsync("luego", dueDate: Now.Date.AddDays(3));
        await _tasks.CreateTaskAsync("sin fecha");
        await _vm.LoadAsync();

        _vm.Section = PlanSection.Today;
        Assert.Equal(new[] { "hoy", "vencida" }, _vm.Rows.Select(r => r.Title).Order());
        Assert.True(_vm.Rows.Single(r => r.Title == "vencida").IsOverdue);

        _vm.Section = PlanSection.Upcoming;
        Assert.Equal("luego", Assert.Single(_vm.Rows).Title);

        _vm.Section = PlanSection.All;
        _vm.SearchText = "FECHA";
        Assert.Equal("sin fecha", Assert.Single(_vm.Rows).Title);
        _vm.SearchText = "nada";
        Assert.True(_vm.IsEmpty);
    }

    [Fact]
    public async Task Delete_CanBeUndone_WithSubtasks()
    {
        await AddAsync("Informe");
        await _vm.AddSubtaskAsync(_vm.Selected!, "Portada");

        await _vm.DeleteAsync(new[] { _vm.Selected! });
        Assert.Empty(_vm.Rows);
        Assert.Contains("Informe", _vm.UndoText);

        await _vm.UndoCommand.ExecuteAsync(null);
        var row = Assert.Single(_vm.Rows);
        Assert.Equal("Portada", Assert.Single(row.Task.SubTasks).Title);
        Assert.Equal(string.Empty, _vm.UndoText);
    }

    [Fact]
    public async Task Complete_MovesTheTask_AndUndoBringsItBack()
    {
        await AddAsync("Informe");
        await _vm.ToggleCompletedCommand.ExecuteAsync(_vm.Rows[0]);
        Assert.Equal((0, 1), (_vm.AllCount, _vm.CompletedCount));

        await _vm.UndoCommand.ExecuteAsync(null);
        Assert.Equal((1, 0), (_vm.AllCount, _vm.CompletedCount));
    }

    [Fact]
    public async Task SaveOrder_KeepsTheDraggedOrder()
    {
        foreach (var title in new[] { "a", "b", "c" })
            await AddAsync(title);
        var order = new[] { "b", "c", "a" };

        await _vm.SaveOrderAsync(order.Select(t => _vm.Rows.Single(r => r.Title == t)).ToList());

        Assert.Equal(order, _vm.Rows.Select(r => r.Title));
    }

    [Fact]
    public async Task EnergySuggestion_NeedsThreeTasksToday()
    {
        for (var i = 0; i < 2; i++)
            await _tasks.CreateTaskAsync($"t{i}", dueDate: Now.Date, energyLevel: "deep");
        await _vm.LoadAsync();
        Assert.Equal(string.Empty, _vm.SuggestedEnergy);

        await _tasks.CreateTaskAsync("t3", dueDate: Now.Date);
        await _vm.LoadAsync();
        Assert.Equal("deep", _vm.SuggestedEnergy);

        _vm.ToggleSuggestedEnergyCommand.Execute(null);
        Assert.Equal(2, _vm.Rows.Count);
    }

    [Fact]
    public async Task FreePlan_StopsAtTen_AndKeepsTheText()
    {
        _entitlements.ApplyStatus(new SubscriptionStatus { Tier = EntitlementTier.Free });
        string? feature = null;
        _vm.PremiumFeatureRequested += (_, f) => feature = f;
        for (var i = 0; i < 10; i++)
            await AddAsync($"t{i}");
        Assert.Null(feature);
        Assert.Contains("10", _vm.LimitText);

        await AddAsync("una más");

        Assert.Equal("unlimited_tasks", feature);
        Assert.Equal("una más", _vm.ComposerText);
        Assert.Equal(10, _vm.AllCount);
    }
}
