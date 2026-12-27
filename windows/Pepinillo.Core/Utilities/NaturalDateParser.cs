using System;
using System.Collections.Generic;
using System.Globalization;
using System.Linq;
using System.Text;

namespace Pepinillo.Core.Utilities;

/// <summary>Task title without its date phrase, plus the date it named.</summary>
public readonly record struct ParsedTask(string Title, DateTime? Date);

/// <summary>
/// Reads a trailing date phrase in EN / ES / PT: "Llamar a Ana mañana",
/// "Send invoice friday", "Pagar luz en 3 días". Only the end of the text
/// counts, so a title such as "Today show notes" stays as written.
/// </summary>
public static class NaturalDateParser
{
    private static readonly Dictionary<string, int> RelativeDays = new()
    {
        ["today"] = 0, ["hoy"] = 0, ["hoje"] = 0,
        ["tomorrow"] = 1, ["manana"] = 1, ["amanha"] = 1,
        ["day after tomorrow"] = 2, ["pasado manana"] = 2, ["depois de amanha"] = 2,
        ["next week"] = 7, ["la proxima semana"] = 7, ["proxima semana"] = 7,
        ["na proxima semana"] = 7
    };

    private static readonly Dictionary<string, DayOfWeek> Weekdays = new()
    {
        ["monday"] = DayOfWeek.Monday, ["lunes"] = DayOfWeek.Monday, ["segunda-feira"] = DayOfWeek.Monday,
        ["tuesday"] = DayOfWeek.Tuesday, ["martes"] = DayOfWeek.Tuesday, ["terca-feira"] = DayOfWeek.Tuesday,
        ["wednesday"] = DayOfWeek.Wednesday, ["miercoles"] = DayOfWeek.Wednesday, ["quarta-feira"] = DayOfWeek.Wednesday,
        ["thursday"] = DayOfWeek.Thursday, ["jueves"] = DayOfWeek.Thursday, ["quinta-feira"] = DayOfWeek.Thursday,
        ["friday"] = DayOfWeek.Friday, ["viernes"] = DayOfWeek.Friday, ["sexta-feira"] = DayOfWeek.Friday,
        ["saturday"] = DayOfWeek.Saturday, ["sabado"] = DayOfWeek.Saturday,
        ["sunday"] = DayOfWeek.Sunday, ["domingo"] = DayOfWeek.Sunday
    };

    private static readonly string[] WeekdayPrefixes = { "on", "next", "el", "este", "proximo", "el proximo", "na", "no" };

    public static ParsedTask Parse(string? text, DateTime today)
    {
        var title = (text ?? string.Empty).Trim();
        var words = title.Split(' ', StringSplitOptions.RemoveEmptyEntries);

        // Longest phrase first, always leaving at least one word of title.
        for (var take = Math.Min(4, words.Length - 1); take >= 1; take--)
        {
            var phrase = Fold(string.Join(' ', words.Skip(words.Length - take)));
            if (Resolve(phrase, today.Date) is not { } date)
                continue;

            var rest = string.Join(' ', words.Take(words.Length - take)).TrimEnd(',', '-', ':');
            if (rest.Length > 0)
                return new ParsedTask(rest, date);
        }

        return new ParsedTask(title, null);
    }

    private static DateTime? Resolve(string phrase, DateTime today)
    {
        if (RelativeDays.TryGetValue(phrase, out var days))
            return today.AddDays(days);

        var weekday = phrase;
        foreach (var prefix in WeekdayPrefixes.OrderByDescending(p => p.Length))
        {
            if (phrase.StartsWith(prefix + " ", StringComparison.Ordinal))
            {
                weekday = phrase[(prefix.Length + 1)..];
                break;
            }
        }

        if (Weekdays.TryGetValue(weekday, out var day))
        {
            var ahead = ((int)day - (int)today.DayOfWeek + 7) % 7;
            return today.AddDays(ahead == 0 ? 7 : ahead);
        }

        var parts = phrase.Split(' ');
        if (parts.Length == 3
            && parts[0] is "in" or "en" or "em"
            && int.TryParse(parts[1], NumberStyles.None, CultureInfo.InvariantCulture, out var amount)
            && amount is > 0 and <= 365)
        {
            return parts[2] switch
            {
                "day" or "days" or "dia" or "dias" => today.AddDays(amount),
                "week" or "weeks" or "semana" or "semanas" => today.AddDays(amount * 7),
                _ => null
            };
        }

        return null;
    }

    private static string Fold(string value)
    {
        var builder = new StringBuilder(value.Length);
        foreach (var c in value.ToLowerInvariant().Normalize(NormalizationForm.FormD))
        {
            if (CharUnicodeInfo.GetUnicodeCategory(c) != UnicodeCategory.NonSpacingMark)
                builder.Append(c);
        }

        return builder.ToString();
    }
}
