using System;
using System.Threading.Tasks;
using Microsoft.UI.Xaml.Controls;

namespace Pepinillo.WinUI;

/// <summary>WinUI throws when a second dialog opens, even from another page.</summary>
internal static class Dialogs
{
    private static ContentDialog? _open;
    private static bool _closedByApp;

    public static bool IsOpen => _open != null;

    /// <summary>Null when the user did not answer: another dialog was open, or the section changed.</summary>
    public static async Task<ContentDialogResult?> ShowAsync(ContentDialog dialog)
    {
        if (_open != null || dialog.XamlRoot == null)
            return null;

        _open = dialog;
        _closedByApp = false;
        try
        {
            var result = await dialog.ShowAsync();
            return _closedByApp ? null : result;
        }
        finally
        {
            _open = null;
        }
    }

    /// <summary>Same as <see cref="ShowAsync"/>, after the dialog that is open now closes.</summary>
    public static async Task<ContentDialogResult?> ShowNextAsync(ContentDialog dialog, Func<bool> stillWanted)
    {
        while (_open != null)
            await Task.Delay(200);
        return stillWanted() ? await ShowAsync(dialog) : null;
    }

    /// <summary>A dialog belongs to its page: leaving the page closes it.</summary>
    public static void Close()
    {
        _closedByApp = true;
        _open?.Hide();
    }
}
