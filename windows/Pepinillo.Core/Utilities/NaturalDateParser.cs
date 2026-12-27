using System;
using System.Linq;
using System.Text.RegularExpressions;

namespace Pepinillo.Core.Utilities;

/// <summary>Task title without its date phrase, plus the date it named.</summary>
public readonly record struct ParsedTask(string Title, DateTime? Date);

/// <summary>
/// Reads a planned date typed at the END of a task in EN / ES / PT: "Llamar a
/// Ana mañana", "Send invoice on friday", "Pagar luz 5/12". Same grammar as
/// iOS, Android and web, fixed by <c>contracts/fixtures/natural-date-cases-994.json</c>:
/// numbers are always day/month, the preposition and the final mark travel with
/// the date, and text without a date comes back untouched.
/// </summary>
public static class NaturalDateParser
{
    // Days ahead. Longer phrases come before their endings.
    private static readonly (string Phrase, int Days)[] RelativeDays =
    {
        ("pasado mañana", 2), ("pasado manana", 2), ("day after tomorrow", 2),
        ("depois de amanhã", 2), ("depois de amanha", 2),
        ("amanhã", 1), ("amanha", 1), ("mañana", 1), ("manana", 1), ("tomorrow", 1),
        ("today", 0), ("hoy", 0), ("hoje", 0)
    };

    private static readonly (string Phrase, DayOfWeek Day)[] Weekdays =
    {
        ("segunda-feira", DayOfWeek.Monday), ("segunda feira", DayOfWeek.Monday),
        ("terça-feira", DayOfWeek.Tuesday), ("terca-feira", DayOfWeek.Tuesday),
        ("terça feira", DayOfWeek.Tuesday), ("terca feira", DayOfWeek.Tuesday),
        ("quarta-feira", DayOfWeek.Wednesday), ("quarta feira", DayOfWeek.Wednesday),
        ("quinta-feira", DayOfWeek.Thursday), ("quinta feira", DayOfWeek.Thursday),
        ("sexta-feira", DayOfWeek.Friday), ("sexta feira", DayOfWeek.Friday),
        ("lunes", DayOfWeek.Monday), ("monday", DayOfWeek.Monday), ("segunda", DayOfWeek.Monday),
        ("martes", DayOfWeek.Tuesday), ("tuesday", DayOfWeek.Tuesday),
        ("terça", DayOfWeek.Tuesday), ("terca", DayOfWeek.Tuesday),
        ("miércoles", DayOfWeek.Wednesday), ("miercoles", DayOfWeek.Wednesday),
        ("wednesday", DayOfWeek.Wednesday), ("quarta", DayOfWeek.Wednesday),
        ("jueves", DayOfWeek.Thursday), ("thursday", DayOfWeek.Thursday), ("quinta", DayOfWeek.Thursday),
        ("viernes", DayOfWeek.Friday), ("friday", DayOfWeek.Friday), ("sexta", DayOfWeek.Friday),
        ("sábado", DayOfWeek.Saturday), ("sabado", DayOfWeek.Saturday), ("saturday", DayOfWeek.Saturday),
        ("domingo", DayOfWeek.Sunday), ("sunday", DayOfWeek.Sunday)
    };

    /// <summary>Words that leave with the date, longest first.</summary>
    private static readonly string[] Prepositions =
    {
        "el próximo", "el proximo", "para el", "la próxima", "la proxima", "na próxima", "na proxima",
        "próxima", "proxima", "próximo", "proximo", "next", "del", "el", "on", "for", "by", "em", "na", "no", "para"
    };

    /// <summary>A time of the day, not a day.</summary>
    private static readonly string[] Mornings =
    {
        "de la mañana", "por la mañana", "esta mañana", "de manhã", "da manhã", "pela manhã", "esta manhã"
    };

    private static readonly Regex IsoDate = new(@"(?:^|[\s\uFEFF])([0-9]{4})-([0-9]{2})-([0-9]{2})\z");
    private static readonly Regex DayMonth = new(@"(?:^|[\s\uFEFF])([0-9]{1,2})/([0-9]{1,2})(?:/([0-9]{4}))?\z");

    public static ParsedTask Parse(string? text, DateTime now)
    {
        var title = Trim(text ?? string.Empty);
        var noDate = new ParsedTask(title, null);
        var probe = title.Length > 0 && title[^1] is '.' or ',' or '!' or '?' ? TrimEnd(title[..^1]) : title;
        var lower = probe.ToLowerInvariant();
        if (probe.Length == 0 || Mornings.Any(m => EndsWithWords(lower, m)))
            return noDate;

        return Find(probe, lower, now.Date) is ({ } date, var start) && TitleBefore(probe[..start]) is { Length: > 0 } rest
            ? new ParsedTask(rest, date)
            : noDate;
    }

    private static (DateTime? Date, int Start) Find(string probe, string lower, DateTime today)
    {
        if (IsoDate.Match(probe) is { Success: true } iso)
            return (Day(Number(iso, 1), Number(iso, 2), Number(iso, 3)), iso.Index);

        if (DayMonth.Match(probe) is { Success: true } numeric)
        {
            var (day, month) = (Number(numeric, 1), Number(numeric, 2));
            var date = numeric.Groups[3].Success
                ? Day(Number(numeric, 3), month, day)
                // Without a year: the next one that has that day, so 29/2 waits for a leap year.
                : Enumerable.Range(today.Year, 9).Select(year => Day(year, month, day)).FirstOrDefault(d => d >= today);
            return (date, numeric.Index);
        }

        foreach (var (phrase, days) in RelativeDays)
        {
            if (EndsWithWords(lower, phrase))
                return (today.AddDays(days), probe.Length - phrase.Length);
        }

        foreach (var (phrase, day) in Weekdays)
        {
            if (!EndsWithWords(lower, phrase))
                continue;

            var ahead = ((int)day - (int)today.DayOfWeek + 7) % 7;
            return (today.AddDays(ahead == 0 ? 7 : ahead), probe.Length - phrase.Length);
        }

        return (null, 0);
    }

    private static string TitleBefore(string text)
    {
        var title = TrimEnd(text);
        var lower = title.ToLowerInvariant();
        var preposition = Prepositions.FirstOrDefault(p => EndsWithWords(lower, p));
        return preposition == null ? title : TrimEnd(title[..^preposition.Length]);
    }

    private static bool EndsWithWords(string text, string phrase) =>
        text.EndsWith(phrase, StringComparison.Ordinal)
        && (text.Length == phrase.Length || IsSpace(text[text.Length - phrase.Length - 1]));

    private static DateTime? Day(int year, int month, int day) =>
        year >= 1 && month is >= 1 and <= 12 && day >= 1 && day <= DateTime.DaysInMonth(year, month)
            ? new DateTime(year, month, day)
            : null;

    private static int Number(Match match, int group) => int.Parse(match.Groups[group].Value);

    // Pasted text can start with a byte order mark, which .NET does not count as space.
    private static bool IsSpace(char c) => char.IsWhiteSpace(c) || c == '\uFEFF';

    private static string TrimEnd(string text)
    {
        var end = text.Length;
        while (end > 0 && IsSpace(text[end - 1]))
            end--;
        return text[..end];
    }

    private static string Trim(string text)
    {
        var start = 0;
        while (start < text.Length && IsSpace(text[start]))
            start++;
        return TrimEnd(text[start..]);
    }
}
