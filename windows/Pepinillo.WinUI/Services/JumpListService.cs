using System;
using System.Runtime.InteropServices;
using System.Threading.Tasks;
using Microsoft.Extensions.DependencyInjection;
using Pepinillo.Core.Models;
using Pepinillo.Core.Utilities;
using Pepinillo.Core.ViewModels;
using Windows.UI.StartScreen;

namespace Pepinillo.WinUI.Services;

/// <summary>
/// Tasks in the taskbar menu. Arguments that start the app wait until its first
/// page is ready.
/// </summary>
public sealed class JumpListService
{
    private readonly FocusViewModel _focus;
    private readonly IMiniTimerController _miniTimer;
    private readonly IServiceProvider _services;
    private JumpListAction _pending;
    private bool _ready;

    public JumpListService(FocusViewModel focus, IMiniTimerController miniTimer, IServiceProvider services)
    {
        _focus = focus;
        _miniTimer = miniTimer;
        _services = services;
    }

    /// <summary>Only packaged apps have a jump list.</summary>
    public static async Task RegisterAsync()
    {
        try
        {
            if (!JumpList.IsSupported())
                return;

            var list = await JumpList.LoadCurrentAsync();
            list.SystemGroupKind = JumpListSystemGroupKind.None;
            list.Items.Clear();
            list.Items.Add(Item("Jump.StartPomodoro", JumpListArgumentParser.ActionPomodoro));
            list.Items.Add(Item("Jump.OpenPlan", JumpListArgumentParser.ActionTasks));
            list.Items.Add(Item("Help.StartPause", JumpListArgumentParser.ActionPause));
            list.Items.Add(Item("Focus.MiniTimer", JumpListArgumentParser.ActionMini));
            await list.SaveAsync();
        }
        catch (Exception ex) when (ex is COMException or InvalidOperationException)
        {
            AppData.Log(ex);
        }
    }

    public void HandleArguments(string? arguments)
    {
        var action = JumpListArgumentParser.Parse(arguments);
        if (_ready)
            Run(action);
        else
            _pending = action;
    }

    /// <summary>The main window shows its first page.</summary>
    public void NotifyShellReady()
    {
        _ready = true;
        Run(_pending);
        _pending = JumpListAction.None;
    }

    private void Run(JumpListAction action)
    {
        var shell = _services.GetRequiredService<DesktopShellCoordinator>();
        switch (action)
        {
            case JumpListAction.Pomodoro:
                shell.ShowMain("Focus");
                if (_focus.IsSessionActive)
                    return;
                _focus.SelectModeCommand.Execute(FocusMode.Pomodoro);
                _focus.TogglePlayPause();
                break;
            case JumpListAction.Tasks:
                shell.ShowMain("PlanToday");
                break;
            case JumpListAction.Pause:
                _focus.TogglePlayPause();
                break;
            case JumpListAction.Mini:
                _miniTimer.Toggle();
                break;
        }
    }

    private static JumpListItem Item(string key, string arguments)
    {
        var item = JumpListItem.CreateWithArguments(arguments, Loc.T(key));
        item.Logo = new Uri("ms-appx:///Assets/Square44x44Logo.png");
        return item;
    }
}
