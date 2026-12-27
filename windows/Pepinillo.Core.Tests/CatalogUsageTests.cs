using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Runtime.CompilerServices;
using System.Text.RegularExpressions;
using Pepinillo.Core.Models;
using Pepinillo.Core.Services;
using Xunit;

namespace Pepinillo.Core.Tests;

/// <summary>A key without a text would show up as "Plan.Search" on screen.</summary>
public class CatalogUsageTests
{
    private static readonly Regex InXaml = new(@"Loc\.T\('(?<key>[^']+)'\)");
    private static readonly Regex InCode = new(@"\b(?:Loc\.[TF]|T|Header|Command|GetString)\(\s*""(?<key>[A-Z]\w+\.\w+)""");

    [Fact]
    public void EveryKeyUsedInTheAppHasAText()
    {
        var known = new LocalizationService().GetKeys("en").ToHashSet(StringComparer.OrdinalIgnoreCase);
        var used = Keys("*.xaml", InXaml).Concat(Keys("*.cs", InCode)).ToList();

        Assert.True(used.Count > 200, $"Only {used.Count} keys found: the scan is broken.");
        Assert.Empty(used.Where(k => !known.Contains(k.Key)).Select(k => $"{k.Key} ({k.File})").Distinct());
    }

    [Fact]
    public void EveryTextHasTheSamePlaceholdersInEachLanguage()
    {
        var service = new LocalizationService();
        foreach (var key in service.GetKeys("en"))
        {
            var forms = new[] { "en", "es", "pt" }.Select(language =>
            {
                service.SetLanguage(language);
                return string.Concat(Regex.Matches(service.GetString(key), @"\{\d\}").Select(m => m.Value).Order());
            });
            Assert.True(forms.Distinct().Count() == 1, key);
        }
    }

    [Fact]
    public void EveryNameBuiltFromAValueHasAText()
    {
        var known = new LocalizationService().GetKeys("en").ToHashSet(StringComparer.OrdinalIgnoreCase);

        Assert.All(AudioPlayerService.BuildCatalog(), t => Assert.Contains($"Sound.{t.Id}", known));
        Assert.All(new[] { "Classic", "Forest", "Ocean", "Sunset" }, p => Assert.Contains($"Settings.Palette{p}", known));
        Assert.All(
            new[] { "first_session", "weekly_streak", "pomodoro_master", "deep_diver", "century_club", "early_bird" },
            id => Assert.Contains($"Achievement.{id}.Hint", known));
        Assert.All(Enum.GetNames<ModeSuggestionSource>(), s => Assert.Contains($"Focus.Suggestion{s}", known));
    }

    private static IEnumerable<(string Key, string File)> Keys(string pattern, Regex regex)
    {
        var root = Path.GetFullPath(Path.Combine(Path.GetDirectoryName(ThisFile())!, ".."));
        return new[] { "Pepinillo.Core", "Pepinillo.WinUI" }
            .SelectMany(p => Directory.EnumerateFiles(Path.Combine(root, p), pattern, SearchOption.AllDirectories))
            .Where(f => !f.Split(Path.DirectorySeparatorChar).Any(part => part is "obj" or "bin"))
            .SelectMany(f => regex.Matches(File.ReadAllText(f)).Select(m => (m.Groups["key"].Value, Path.GetFileName(f))));
    }

    private static string ThisFile([CallerFilePath] string path = "") => path;
}
