#if PEPINILLO_TOUR
using System;
using System.Collections.Generic;
using System.Drawing;
using System.Drawing.Imaging;
using System.IO;
using System.Linq;
using System.Runtime.InteropServices;
using System.Threading.Tasks;
using Microsoft.Extensions.DependencyInjection;
using Microsoft.UI.Xaml;
using Pepinillo.Core.Data;
using Pepinillo.Core.Models;
using Pepinillo.Core.Services;
using Pepinillo.Core.ViewModels;
using Pepinillo.WinUI.Services;
using Pepinillo.WinUI.Views;
using WinRT.Interop;

namespace Pepinillo.WinUI.Tour;

/// <summary>
/// Smoke test for CI: opens every section of the real app with sample data and
/// saves a picture of each. Compiled only with <c>-p:UiTour=true</c>, and uses
/// its own data folder (see <see cref="AppData"/>).
/// </summary>
internal static class UiTour
{
    private static readonly string Output =
        Environment.GetEnvironmentVariable("PEPINILLO_TOUR_OUTPUT") ?? AppData.PathOf("tour");

    private static int _count;

    public static async Task SeedAsync(PepinilloDbContext db)
    {
        if (db.TaskItems.Any())
            return;

        var settings = await App.Services.GetRequiredService<ISettingsService>().GetSettingsAsync();
        settings.PreferredLanguage = Environment.GetEnvironmentVariable("PEPINILLO_TOUR_LANGUAGE") ?? "es";
        settings.HasCompletedOnboarding = true;
        settings.AppearanceMode = "Light";
        settings.EnableSoundscapes = false;
        settings.MinimizeToSystemTrayOnClose = false;

        var today = DateTime.Today;
        var tasks = new List<TaskItem>
        {
            Task("Preparar la propuesta para el cliente", today, 3, "deep", 75, 2, 3),
            Task("Revisar el diseño de la pantalla de inicio", today, 2, "deep", 50, 1, 2),
            Task("Contestar correos pendientes", today, 1, "admin", 25, 0, 1),
            Task("Pagar la luz", today.AddDays(-1), 2, "admin", 10, 0, 1),
            Task("Escribir el guion del video", today.AddDays(1), 2, "deep", 90, 0, 4),
            Task("Leer dos capítulos del libro de estadística", today.AddDays(3), 0, "shallow", 50, 0, 2),
            Task("Ordenar las fotos del viaje", null, 0, "shallow", 25, 0, 1),
        };
        for (var i = 0; i < tasks.Count; i++)
            tasks[i].SortOrder = i;
        tasks[0].RecurrenceRule = null;
        tasks[2].RecurrenceRule = "FREQ=DAILY";

        string[] steps = { "Reunir los datos del proyecto", "Escribir el resumen", "Pedir una segunda lectura" };
        var children = steps.Select((title, i) => new TaskItem
        {
            Title = title, ParentTaskId = tasks[0].Id, IsCompleted = i == 0, SortOrder = i
        }).ToList();
        string[] finished = { "Enviar la factura de noviembre", "Llamar al contador", "Actualizar el portafolio" };
        for (var i = 0; i < finished.Length; i++)
        {
            var task = Task(finished[i], today.AddDays(-i), 1, "admin", 25, 1, 1);
            task.IsCompleted = true;
            task.CompletedAt = DateTime.UtcNow.AddDays(-i);
            tasks.Add(task);
        }

        db.TaskItems.AddRange(tasks);
        db.TaskItems.AddRange(children);
        db.FocusSessions.AddRange(Sessions(tasks, today));
        db.PlannedTimeBlocks.AddRange(
            Block("Propuesta para el cliente", today.AddHours(9), 90, tasks[0].Id),
            Block("Correos", today.AddHours(11), 30, tasks[2].Id),
            Block("Diseño de inicio", today.AddHours(15), 60, tasks[1].Id));
        await db.SaveChangesAsync();
        await App.Services.GetRequiredService<ISettingsService>().SaveSettingsAsync(settings);
    }

    /// <summary>Walks the app and exits with 1 if anything was logged as an error.</summary>
    public static async Task RunAsync(MainWindow main)
    {
        try
        {
            Directory.CreateDirectory(Output);
            await Pause(2500);
            await WalkAsync(main);
        }
        catch (Exception ex)
        {
            AppData.Log(ex);
        }

        var log = AppData.PathOf("errors.log");
        var failed = File.Exists(log);
        if (failed)
            File.Copy(log, Path.Combine(Output, "errors.log"), overwrite: true);
        File.WriteAllText(Path.Combine(Output, "result.txt"), failed ? "failed" : "ok");
        Environment.Exit(failed ? 1 : 0);
    }

    private static async Task WalkAsync(MainWindow main)
    {
        var focus = App.Services.GetRequiredService<FocusViewModel>();
        var plan = App.Services.GetRequiredService<PlanViewModel>();
        var entitlements = App.Services.GetRequiredService<IEntitlementService>();

        await Shot(main, "focus-idle", "Focus");
        main.NavigateToTag("Paywall");
        await Shot(main, "plus", "Paywall");
        await Shot(main, "statistics-free", "Statistics");

        entitlements.ApplyStatus(new SubscriptionStatus { Tier = EntitlementTier.PepinilloPlus });
        main.ApplyNavigationLabels();
        foreach (var dark in new[] { false, true })
        {
            await UseThemeAsync(dark, "System");
            var suffix = dark ? "-dark" : string.Empty;
            if (dark)
                await Shot(main, "focus-idle" + suffix, "Focus");

            await RunSessionAsync(focus, plan);
            await Shot(main, "focus-running" + suffix, "Focus");
            if (main.CurrentPage is FocusPage page)
            {
                await page.SetZenAsync(true);
                await Shot(main, "focus-zen" + suffix, "Focus");
                await page.SetZenAsync(false);
            }

            await Shot(main, "plan-all" + suffix, "PlanAll");
            plan.Selected = plan.Rows.FirstOrDefault();
            await Shot(main, "plan-detail" + suffix, "PlanAll");
            await Shot(main, "plan-today" + suffix, "PlanToday");
            plan.Selected = null;
            await Shot(main, "dashboard" + suffix, "Dashboard");
            await Shot(main, "statistics" + suffix, "Statistics");
            await Shot(main, "calendar" + suffix, "Calendar");
            await Shot(main, "settings" + suffix, "Settings");
            for (var tab = 1; tab < 5; tab++)
            {
                (main.CurrentPage as SettingsPage)?.ShowTab(tab);
                await Shot(main, $"settings-{tab + 1}{suffix}", "Settings");
            }

            await Shot(main, "help" + suffix, "Help");
            await Shot(main, "account" + suffix, "Account");
            await FloatingAsync(suffix);
            main.NavigateToTag("Focus");
            focus.StopSessionCommand.Execute(null);
            await Pause(1000);
            Save(main, "reflection" + suffix);
            Dialogs.Close();
            focus.DismissJournalCommand.Execute(null);
            await Pause(400);
        }

        main.NavigateToTag("Focus");
        foreach (var palette in new[] { "Forest", "Ocean", "Sunset" })
        {
            await UseThemeAsync(true, palette);
            await RunSessionAsync(focus, plan);
            await Shot(main, "focus-" + palette.ToLowerInvariant(), "Focus");
            focus.StopSessionCommand.Execute(null);
            await Pause(500);
            Dialogs.Close();
            focus.DismissJournalCommand.Execute(null);
            await Pause(300);
        }

        await UseThemeAsync(false, "System");
        await NarrowAsync(main);
        main.EnterOnboardingMode();
        for (var step = 0; step < OnboardingViewModel.StepCount; step++)
        {
            await Pause(900);
            Save(main, $"welcome-{step + 1}");
            if (step < OnboardingViewModel.StepCount - 1)
                ((OnboardingPage)main.CurrentPage!).ViewModel.NextCommand.Execute(null);
        }
    }

    private static async Task RunSessionAsync(FocusViewModel focus, PlanViewModel plan)
    {
        var task = plan.Rows.FirstOrDefault()?.Task.Id;
        await focus.RestoreAsync(new FocusEngineSnapshot(
            FocusMode.Pomodoro, false, false, 1500, 1500, 560, 1, task, Guid.NewGuid(),
            DateTime.UtcNow.AddSeconds(-560), DateTime.UtcNow), TimeSpan.FromHours(12));
        if (focus.CanStart)
            focus.TogglePlayPause();
    }

    private static async Task FloatingAsync(string suffix)
    {
        var mini = new MiniTimerWindow(App.Services.GetRequiredService<FocusViewModel>(), true);
        mini.AppWindow.Resize(FloatingWindow.Pixels(mini, MiniTimerWindow.Width, MiniTimerWindow.Height));
        foreach (var (window, name) in new (Window, string)[]
        {
            (mini, "mini-timer"), (new QuickCaptureWindow(), "quick-capture"), (new TrayPanelWindow(), "tray-panel")
        })
        {
            window.Activate();
            await Pause(1100);
            Save(window, name + suffix);
            window.Close();
        }
    }

    private static async Task NarrowAsync(MainWindow main)
    {
        var size = main.AppWindow.Size;
        main.AppWindow.Resize(new Windows.Graphics.SizeInt32(620, 760));
        foreach (var tag in new[] { "Focus", "PlanAll", "Dashboard", "Statistics", "Calendar", "Settings" })
            await Shot(main, "narrow-" + tag.ToLowerInvariant(), tag);
        main.AppWindow.Resize(size);
    }

    private static async Task UseThemeAsync(bool dark, string palette)
    {
        var service = App.Services.GetRequiredService<ISettingsService>();
        var settings = await service.GetSettingsAsync();
        settings.AppearanceMode = dark ? "Dark" : "Light";
        settings.SelectedTheme = palette;
        await service.SaveSettingsAsync(settings);
        await App.Services.GetRequiredService<DesktopShellCoordinator>().ApplySettingsAsync(settings);
    }

    private static async Task Shot(MainWindow main, string name, string tag)
    {
        main.NavigateToTag(tag);
        await Pause(1000);
        Save(main, name);
    }

    private static Task Pause(int milliseconds) => System.Threading.Tasks.Task.Delay(milliseconds);

    private static void Save(Window window, string name)
    {
        var handle = WindowNative.GetWindowHandle(window);
        var size = window.AppWindow.Size;
        using var bitmap = new Bitmap(size.Width, size.Height, PixelFormat.Format32bppRgb);
        using (var graphics = Graphics.FromImage(bitmap))
        {
            var dc = graphics.GetHdc();
            PrintWindow(handle, dc, RenderFullContent);
            graphics.ReleaseHdc(dc);
        }

        // Leaves out the invisible border.
        _ = DwmGetWindowAttribute(handle, ExtendedFrameBounds, out var frame, Marshal.SizeOf<Frame>());
        var position = window.AppWindow.Position;
        var visible = Rectangle.Intersect(
            new Rectangle(Point.Empty, bitmap.Size),
            Rectangle.FromLTRB(frame.Left - position.X, frame.Top - position.Y, frame.Right - position.X, frame.Bottom - position.Y));
        using var picture = visible.IsEmpty ? (Bitmap)bitmap.Clone() : bitmap.Clone(visible, bitmap.PixelFormat);
        picture.Save(Path.Combine(Output, $"{++_count:00}-{name}.png"), ImageFormat.Png);
    }

    private static TaskItem Task(
        string title, DateTime? due, int priority, string energy, int minutes, int done, int estimated) => new()
    {
        Title = title,
        DueDate = due,
        Priority = priority,
        EnergyLevel = energy,
        EstimatedMinutes = minutes,
        CompletedPomodoros = done,
        CompletedMinutes = done * 25,
        EstimatedPomodoros = estimated
    };

    private static PlannedTimeBlock Block(string title, DateTime local, int minutes, Guid task) => new()
    {
        Title = title, StartAtUtc = local.ToUniversalTime(), DurationMinutes = minutes, TaskItemId = task
    };

    private static IEnumerable<FocusSession> Sessions(IReadOnlyList<TaskItem> tasks, DateTime today)
    {
        var random = new Random(7);
        FocusMode[] modes = { FocusMode.Pomodoro, FocusMode.Pomodoro, FocusMode.Flowtime, FocusMode.TimeBlocking, FocusMode.Stopwatch };
        for (var day = 0; day < 120; day++)
        {
            // A gap after two weeks gives the streak a start.
            if (day == 14 || (day > 14 && random.Next(4) == 0))
                continue;
            var count = 2 + random.Next(4);
            for (var i = 0; i < count; i++)
            {
                var mode = modes[random.Next(modes.Length)];
                var minutes = mode == FocusMode.Pomodoro ? 25 : 20 + random.Next(50);
                var start = day == 0
                    ? DateTime.UtcNow.AddMinutes(-60 * (i + 1) - 20)
                    : today.AddDays(-day).AddHours(8 + i * 2).ToUniversalTime();
                yield return new FocusSession
                {
                    Mode = mode,
                    TargetDurationSeconds = minutes * 60,
                    ElapsedSeconds = minutes * 60,
                    StartedAt = start,
                    CompletedAt = start.AddMinutes(minutes),
                    IsCompleted = true,
                    TaskItemId = tasks[random.Next(tasks.Count)].Id,
                    EnergyRating = 3 + random.Next(3)
                };
            }
        }
    }

    private const uint RenderFullContent = 2;
    private const int ExtendedFrameBounds = 9;

    [StructLayout(LayoutKind.Sequential)]
    private struct Frame
    {
        public int Left;
        public int Top;
        public int Right;
        public int Bottom;
    }

    [DllImport("dwmapi.dll")]
    private static extern int DwmGetWindowAttribute(IntPtr window, int attribute, out Frame value, int size);

    [DllImport("user32.dll")]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static extern bool PrintWindow(IntPtr window, IntPtr dc, uint flags);
}
#endif
