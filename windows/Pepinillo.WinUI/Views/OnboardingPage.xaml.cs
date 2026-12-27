using System;
using System.ComponentModel;
using Microsoft.Extensions.DependencyInjection;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;
using Pepinillo.Core.Models;
using Pepinillo.Core.Services;
using Pepinillo.Core.ViewModels;
using Pepinillo.WinUI.Controls;

namespace Pepinillo.WinUI.Views;

/// <summary>Five steps shown on the first run.</summary>
public sealed partial class OnboardingPage : Page
{
    private static readonly (FocusMode Mode, string Hint)[] Modes =
    {
        (FocusMode.Pomodoro, "Onboarding.PomodoroHint"),
        (FocusMode.Flowtime, "Onboarding.FlowtimeHint"),
        (FocusMode.TimeBlocking, "Onboarding.TimeBlockHint"),
        (FocusMode.Stopwatch, "Onboarding.StopwatchHint")
    };

    public OnboardingPage()
    {
        ViewModel = App.Services.GetRequiredService<OnboardingViewModel>();
        InitializeComponent();
        Pips.NumberOfPages = OnboardingViewModel.StepCount;
        Loaded += async (_, _) =>
        {
            ViewModel.Completed += OnCompleted;
            ViewModel.PropertyChanged += OnChanged;
            ViewModel.ResetWizard();
            await ViewModel.ApplySettingsAsync();
            Refresh();
        };
        Unloaded += (_, _) =>
        {
            ViewModel.Completed -= OnCompleted;
            ViewModel.PropertyChanged -= OnChanged;
        };
    }

    public OnboardingViewModel ViewModel { get; }

    private void OnCompleted(object? sender, EventArgs e)
    {
        App.Services.GetRequiredService<FocusViewModel>().UsePreferredMode();
        (App.MainWindowInstance as MainWindow)?.ExitOnboardingMode();
    }

    private void OnChanged(object? sender, PropertyChangedEventArgs e)
    {
        if (e.PropertyName is nameof(OnboardingViewModel.CurrentStep) or nameof(OnboardingViewModel.SelectedDefaultMode))
            Refresh();
    }

    private void Refresh()
    {
        Pips.SelectedPageIndex = ViewModel.CurrentStep;
        ModeCards.Children.Clear();
        ModeCards.ColumnDefinitions.Clear();
        Lines.Children.Clear();
        if (ViewModel.IsModesStep)
        {
            foreach (var (mode, hint) in Modes)
                ModeCards.Children.Add(ModeCard(mode, Loc.T(hint)));
            GridFlow.Arrange(ModeCards, 2);
        }
        else if (ViewModel.IsDesktopStep)
        {
            AddLine("\uE8BB", ViewModel.DesktopTrayLine);
            AddLine("\uE765", ViewModel.DesktopHotkeysLine);
            AddLine("\uE8A7", ViewModel.DesktopMiniLine);
        }
        else if (ViewModel.IsAccountStep)
        {
            AddLine("\uE77B", ViewModel.AccountTeaserLine);
        }
    }

    private Button ModeCard(FocusMode mode, string hint)
    {
        var selected = ViewModel.SelectedDefaultMode == mode;
        var name = ModeNames.For(mode, Loc.Service);
        var locked = !App.Services.GetRequiredService<IEntitlementService>().CanUseFocusMode(mode);
        var title = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 8 };
        title.Children.Add(new FontIcon { Glyph = Glyphs.Mode(mode), FontSize = 18, Foreground = Palette.Brush(mode) });
        title.Children.Add(new TextBlock { Text = name, FontWeight = Microsoft.UI.Text.FontWeights.SemiBold });
        if (locked)
            title.Children.Add(new TextBlock { Text = "Pepinillo+", FontSize = 12, Opacity = 0.7, VerticalAlignment = VerticalAlignment.Center });

        var card = new Button
        {
            HorizontalAlignment = HorizontalAlignment.Stretch,
            VerticalAlignment = VerticalAlignment.Stretch,
            HorizontalContentAlignment = HorizontalAlignment.Left,
            VerticalContentAlignment = VerticalAlignment.Top,
            CornerRadius = new CornerRadius(8),
            Padding = new Thickness(16),
            Content = new StackPanel
            {
                Spacing = 6,
                Children = { title, new TextBlock { Text = hint, FontSize = 13, Opacity = 0.75, TextWrapping = TextWrapping.Wrap } }
            }
        };
        if (selected)
        {
            card.BorderThickness = new Thickness(2);
            card.BorderBrush = (Brush)Palette.Brush(mode);
        }

        AutomationProperties.SetName(card, $"{name}. {hint}");
        AutomationProperties.SetItemStatus(card, selected ? Loc.T("Common.Selected") : string.Empty);
        card.Click += (_, _) => ViewModel.SelectModeCommand.Execute(mode.ToString());
        return card;
    }

    private void AddLine(string glyph, string text)
    {
        var row = new Grid { ColumnSpacing = 16 };
        row.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
        row.ColumnDefinitions.Add(new ColumnDefinition());
        row.Children.Add(new FontIcon { Glyph = glyph, FontSize = 20 });
        var label = new TextBlock { Text = text, TextWrapping = TextWrapping.Wrap, VerticalAlignment = VerticalAlignment.Center };
        Grid.SetColumn(label, 1);
        row.Children.Add(label);
        Lines.Children.Add(new Border { Style = (Style)Application.Current.Resources["Card"], Padding = new Thickness(16), Child = row });
    }
}
