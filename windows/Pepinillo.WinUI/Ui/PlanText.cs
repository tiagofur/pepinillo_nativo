using Microsoft.UI.Xaml;
using Windows.UI.Text;

namespace Pepinillo.WinUI;

/// <summary>Small conversions for the rows of the Plan table.</summary>
public static class PlanText
{
    public static string CheckName(string title, bool done) => Loc.F(done ? "Plan.ReopenName" : "Plan.CompleteName", title);

    public static string DeleteName(string title) => $"{Loc.T("Common.Delete")}: {title}";

    public static TextDecorations Strike(bool done) => done ? TextDecorations.Strikethrough : TextDecorations.None;

    public static double Dim(bool done) => done ? 0.6 : 1;

    public static Visibility HasDetails(bool note, bool subtasks, bool repeats) =>
        note || subtasks || repeats ? Visibility.Visible : Visibility.Collapsed;
}
