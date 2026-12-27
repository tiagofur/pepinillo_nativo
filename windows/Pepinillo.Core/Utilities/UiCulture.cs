using System;
using System.Globalization;
using Pepinillo.Core.Services;

namespace Pepinillo.Core.Utilities;

/// <summary>Dates in the app language, with the regional format of the system when both agree.</summary>
public static class UiCulture
{
    public static CultureInfo For(ILocalizationService? localizer)
    {
        var language = localizer?.CurrentLanguage ?? "en";
        var system = CultureInfo.CurrentCulture;
        if (string.Equals(system.TwoLetterISOLanguageName, language, StringComparison.OrdinalIgnoreCase))
            return system;

        return CultureInfo.GetCultureInfo(language switch
        {
            "es" => "es-MX",
            "pt" => "pt-BR",
            _ => "en-US"
        });
    }

    /// <summary>"Domingo, 27 de diciembre", "Sunday, December 27".</summary>
    public static string LongDay(DateTime day, CultureInfo culture) => Capitalize(
        day.ToString(culture.TwoLetterISOLanguageName is "es" or "pt" ? "dddd, d 'de' MMMM" : "dddd, MMMM d", culture),
        culture);

    /// <summary>First letter in upper case: "sábado, 27 de diciembre" as a heading.</summary>
    public static string Capitalize(string text, CultureInfo culture) =>
        text.Length == 0 ? text : char.ToUpper(text[0], culture) + text[1..];
}
