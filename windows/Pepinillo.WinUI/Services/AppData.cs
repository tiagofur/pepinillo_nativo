using System;
using System.IO;
using System.Text.Json;
using Windows.Storage;

namespace Pepinillo.WinUI.Services;

/// <summary>The app's private folder, packaged or not.</summary>
internal static class AppData
{
    private static readonly Lazy<string> LazyFolder = new(() =>
    {
        string folder;
#if PEPINILLO_TOUR
        // Sample data never mixes with a real installation.
        folder = Path.Combine(Path.GetTempPath(), "PepinilloTour");
        Directory.CreateDirectory(folder);
        return folder;
#else
        try
        {
            folder = ApplicationData.Current.LocalFolder.Path;
        }
        catch (InvalidOperationException)
        {
            // Unpackaged run: there is no package folder.
            folder = Path.Combine(
                Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "Pepinillo");
        }

        Directory.CreateDirectory(folder);
        return folder;
#endif
    });

    public static string PathOf(string file) => Path.Combine(LazyFolder.Value, file);

    /// <summary>Reads a JSON file. Null when it is missing or damaged.</summary>
    public static T? Read<T>(string file) where T : class
    {
        try
        {
            var path = PathOf(file);
            return File.Exists(path) ? JsonSerializer.Deserialize<T>(File.ReadAllText(path)) : null;
        }
        catch (Exception ex) when (ex is IOException or JsonException or UnauthorizedAccessException)
        {
            Log(ex);
            return null;
        }
    }

    public static void Write<T>(string file, T value)
    {
        try
        {
            // Replace in one step, so a crash never leaves half a file.
            var path = PathOf(file);
            File.WriteAllText(path + ".tmp", JsonSerializer.Serialize(value));
            File.Move(path + ".tmp", path, overwrite: true);
        }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException)
        {
            Log(ex);
        }
    }

    public static void Delete(string file)
    {
        try
        {
            File.Delete(PathOf(file));
        }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException)
        {
            Log(ex);
        }
    }

    /// <summary>Keeps the last errors for a support request. Stays on this computer.</summary>
    public static void Log(Exception exception)
    {
        System.Diagnostics.Debug.WriteLine(exception);
        try
        {
            var path = PathOf("errors.log");
            if (File.Exists(path) && new FileInfo(path).Length > 200_000)
                File.Delete(path);
            File.AppendAllText(path, $"{DateTime.Now:s} {exception}\n\n");
        }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException)
        {
            System.Diagnostics.Debug.WriteLine(ex);
        }
    }
}
