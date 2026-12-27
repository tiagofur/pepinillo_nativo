using Microsoft.Extensions.DependencyInjection;
using Pepinillo.Core.Services;

namespace Pepinillo.WinUI;

/// <summary>Localized text for XAML (<c>{x:Bind ui:Loc.T('Nav.Focus')}</c>) and code.</summary>
public static class Loc
{
    private static ILocalizationService? s_service;

    public static ILocalizationService Service =>
        s_service ??= App.Services.GetRequiredService<ILocalizationService>();

    public static string T(string key) => Service.GetString(key);

    public static string F(string key, params object[] args) => string.Format(T(key), args);
}
