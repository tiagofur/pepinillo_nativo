using System;
using System.Globalization;
using System.Threading.Tasks;
using Microsoft.EntityFrameworkCore;
using Microsoft.Extensions.DependencyInjection;
using Microsoft.UI.Dispatching;
using Microsoft.UI.Xaml;
using Microsoft.Windows.AppLifecycle;
using Pepinillo.Core.Data;
using Pepinillo.Core.DependencyInjection;
using Pepinillo.Core.Models;
using Pepinillo.Core.Services;
using Pepinillo.WinUI.Services;
using Windows.ApplicationModel.Activation;

namespace Pepinillo.WinUI;

public partial class App : Application
{
    public App()
    {
        InitializeComponent();
        UnhandledException += (_, e) =>
        {
            // The timer matters more than the action that failed.
            AppData.Log(e.Exception);
            e.Handled = true;
        };
    }

    /// <summary>Application-wide composition root.</summary>
    public static IServiceProvider Services { get; private set; } = null!;

    public static Window? MainWindowInstance { get; private set; }

    protected override async void OnLaunched(Microsoft.UI.Xaml.LaunchActivatedEventArgs args)
    {
        // One process owns the database and the shortcuts: a second start shows the first one.
        var instance = AppInstance.FindOrRegisterForKey("main");
        var activation = AppInstance.GetCurrent().GetActivatedEventArgs();
        if (!instance.IsCurrent)
        {
            await instance.RedirectActivationToAsync(activation);
            Exit();
            return;
        }

        MainWindow main;
        UserSettings settings;
        try
        {
            Services = ConfigureServices();
            ListenToOtherStarts(instance);
            settings = await PrepareAsync();
            main = new MainWindow();
            MainWindowInstance = main;
            ThemeHelper.Apply(settings, main);
            await Services.GetRequiredService<DesktopShellCoordinator>().AttachAsync(main);
            main.Activate();
        }
        catch (Exception ex)
        {
            // Without this the process would stay alive, invisible, and block the next start.
            FailStart(instance, ex);
            return;
        }

        Services.GetRequiredService<JumpListService>().HandleArguments(LaunchArguments(activation) ?? args.Arguments);
        RefreshPlan();
        await Services.GetRequiredService<IWindowsStartupService>().ApplyAsync(settings.LaunchAtWindowsStartup);
        await JumpListService.RegisterAsync();
#if PEPINILLO_TOUR
        await Tour.UiTour.RunAsync(main);
#endif
    }

    /// <summary>Everything the window needs. Local only: the network never delays the start.</summary>
    private static async Task<UserSettings> PrepareAsync()
    {
        await Services.GetRequiredService<PepinilloDbContext>().Database.MigrateAsync();
#if PEPINILLO_TOUR
        await Tour.UiTour.SeedAsync(Services.GetRequiredService<PepinilloDbContext>());
#endif
        Services.GetRequiredService<IFocusEngineService>().AttachSynchronizationContext(
            new DispatcherQueueSynchronizationContext(DispatcherQueue.GetForCurrentThread()));

        var settings = await Services.GetRequiredService<ISettingsService>().GetSettingsAsync();
        Loc.Service.SetLanguage(settings.PreferredLanguage);
        await Services.GetRequiredService<IBackendApiClient>().InitializeAsync();
        return settings;
    }

    private static void ListenToOtherStarts(AppInstance instance)
    {
        var dispatcher = DispatcherQueue.GetForCurrentThread();
        instance.Activated += (_, e) => dispatcher.TryEnqueue(() =>
        {
            var arguments = LaunchArguments(e);
            if (string.IsNullOrEmpty(arguments))
                Services.GetRequiredService<DesktopShellCoordinator>().ShowMain();
            else
                Services.GetRequiredService<JumpListService>().HandleArguments(arguments);
        });
    }

    private static void FailStart(AppInstance instance, Exception exception)
    {
        AppData.Log(exception);
        instance.UnregisterKey();
#if !PEPINILLO_TOUR
        // The settings may be what failed: speak the language of Windows.
        var texts = new LocalizationService();
        texts.SetLanguage(CultureInfo.CurrentUICulture.TwoLetterISOLanguageName);
        NativeMethods.MessageBox(
            IntPtr.Zero,
            string.Format(texts.GetString("App.StartFailed"), AppData.PathOf("errors.log")),
            "Pepinillo",
            NativeMethods.MB_ICONERROR);
#endif
        Environment.Exit(1);
    }

    /// <summary>Asks for the current plan while the window is already open, with the plan of the last run.</summary>
    private static async void RefreshPlan()
    {
        try
        {
            await Services.GetRequiredService<IEntitlementService>().RefreshAsync();
        }
        catch (Exception ex)
        {
            AppData.Log(ex);
        }
    }

    private static string? LaunchArguments(AppActivationArguments? activation) =>
        activation?.Data is ILaunchActivatedEventArgs launch ? launch.Arguments : null;

    private static ServiceProvider ConfigureServices()
    {
        var services = new ServiceCollection();
        services.AddPepinilloCore(AppData.PathOf("pepinillo.db"));

        // The last registration of an interface wins over the Core default.
        services.AddSingleton<INotificationService, ToastNotificationService>();
        services.AddSingleton<IFocusAssistService, WindowsFocusAssistService>();
        services.AddSingleton<IWindowsStartupService, WindowsStartupService>();
        services.AddSingleton<IAuthTokenStore, PasswordVaultTokenStore>();
        services.AddSingleton<IAudioPlayerService, WindowsMediaPlayerService>();
        services.AddSingleton<IPlanMemory, PlanMemory>();
        services.AddSingleton<IStoreCommerceService, WindowsStoreCommerceService>();
        services.AddSingleton<IMiniTimerController, MiniTimerController>();
        services.AddSingleton<ITrayIconService, TrayIconService>();
        services.AddSingleton<IGlobalHotkeyService, GlobalHotkeyService>();
        services.AddSingleton<AppUsageService>();
        services.AddSingleton<ReminderService>();
        services.AddSingleton<JumpListService>();
        services.AddSingleton<DesktopShellCoordinator>();
        return services.BuildServiceProvider();
    }
}
