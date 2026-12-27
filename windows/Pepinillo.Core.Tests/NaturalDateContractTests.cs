using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Runtime.CompilerServices;
using System.Text.Json;
using Pepinillo.Core.Utilities;
using Xunit;

namespace Pepinillo.Core.Tests;

/// <summary>Runs the date grammar that iOS, Android and web share (#994).</summary>
public class NaturalDateContractTests
{
    [Fact]
    public void EveryCaseOfTheContractMatches()
    {
        using var contract = JsonDocument.Parse(File.ReadAllText(ContractFile()));
        var now = Instant(contract.RootElement.GetProperty("fixedNow"));
        var failures = new List<string>();
        var cases = contract.RootElement.GetProperty("cases").EnumerateArray().ToList();

        foreach (var item in cases)
        {
            var expected = new ParsedTask(
                item.GetProperty("expectedTitle").GetString()!,
                Expected(item.GetProperty("expectedDate"), now.Date));
            var actual = NaturalDateParser.Parse(item.GetProperty("input").GetString(), now);
            if (actual != expected)
                failures.Add($"{item.GetProperty("name").GetString()}: expected {expected}, got {actual}");
        }

        Assert.True(cases.Count >= 53, $"Only {cases.Count} cases were read.");
        Assert.Empty(failures);
    }

    private static DateTime? Expected(JsonElement date, DateTime today)
    {
        if (date.ValueKind == JsonValueKind.Null)
            return null;
        if (date.ValueKind == JsonValueKind.String)
        {
            return date.GetString() switch
            {
                "today" => today,
                "tomorrow" => today.AddDays(1),
                "dayAfterTomorrow" => today.AddDays(2),
                var other => throw new InvalidDataException(other)
            };
        }

        if (date.GetProperty("kind").GetString() == "explicit")
            return Instant(date);

        var isoToday = today.DayOfWeek == DayOfWeek.Sunday ? 7 : (int)today.DayOfWeek;
        var ahead = (date.GetProperty("weekday").GetInt32() - isoToday + 7) % 7;
        return today.AddDays(ahead == 0 ? 7 : ahead);
    }

    private static DateTime Instant(JsonElement parts) => new(
        parts.GetProperty("year").GetInt32(),
        parts.GetProperty("month").GetInt32(),
        parts.GetProperty("day").GetInt32(),
        parts.TryGetProperty("hour", out var hour) ? hour.GetInt32() : 0,
        0,
        0);

    private static string ContractFile([CallerFilePath] string path = "") => Path.GetFullPath(Path.Combine(
        Path.GetDirectoryName(path)!, "../../contracts/fixtures/natural-date-cases-994.json"));
}
