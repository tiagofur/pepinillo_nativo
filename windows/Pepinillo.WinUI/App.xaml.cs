using System;
using System.Threading.Tasks;
using Microsoft.EntityFrameworkCore;
using Microsoft.Extensions.DependencyInjection;
using Microsoft.UI.Dispatching;
using Microsoft.UI.Xaml;
using Microsoft.Windows.AppLifecycle;
using Pepinillo.Core.Data;
using Pepinillo.Core.DependencyInjection;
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

        Services = ConfigureServices();
        await Services.GetRequiredService<PepinilloDbContext>().Database.MigrateAsync();
#if PEPINILLO_TOUR
        await Tour.UiTour.SeedAsync(Services.GetRequiredService<PepinilloDbContext>());
#endif
        Services.GetRequiredService<IFocusEngineService>().AttachSynchronizationContext(
            new DispatcherQueueSynchronizationContext(DispatcherQueue.GetForCurrentThread()));

        var settings = await Services.GetRequiredService<ISettingsService>().GetSettingsAsync();
        Loc.Service.SetLanguage(settings.PreferredLanguage);
        await RestoreAccountAsync();

        var main = new MainWindow();
        MainWindowInstance = main;
        ThemeHelper.Apply(settings, main);
        await Services.GetRequiredService<DesktopShellCoordinator>().AttachAsync(main);
        main.Activate();

        var jumpList = Services.GetRequiredService<JumpListService>();
        jumpList.HandleArguments(LaunchArguments(activation) ?? args.Arguments);
        instance.Activated += (_, e) => main.DispatcherQueue.TryEnqueue(() =>
        {
            var arguments = LaunchArguments(e);
            if (string.IsNullOrEmpty(arguments))
                Services.GetRequiredService<DesktopShellCoordinator>().ShowMain();
            else
                jumpList.HandleArguments(arguments);
        });

        await Services.GetRequiredService<IWindowsStartupService>().ApplyAsync(settings.LaunchAtWindowsStartup);
        await JumpListService.RegisterAsync();
#if PEPINILLO_TOUR
        await Tour.UiTour.RunAsync(main);
#endif
    }

    /// <summary>Session token and plan. Without network the app starts as it was.</summary>
    private static async Task RestoreAccountAsync()
    {
        try
        {
            await Services.GetRequiredService<IBackendApiClient>().InitializeAsync();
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
