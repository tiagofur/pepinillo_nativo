using System;
using System.Linq;
using Microsoft.Extensions.DependencyInjection;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Controls;
using Pepinillo.Core.Models;
using Pepinillo.Core.Services;
using Pepinillo.Core.ViewModels;

namespace Pepinillo.WinUI;

/// <summary>Soundscape flyout: tracks, volume and auto-play.</summary>
public static class SoundPicker
{
    /// <summary>Localized name of the track that is playing, or null.</summary>
    public static string? CurrentName()
    {
        var audio = App.Services.GetRequiredService<IAudioPlayerService>();
        return audio.IsPlaying && audio.CurrentTrackId is { } id ? TrackName(id) : null;
    }

    public static string TrackName(string id) => Loc.T($"Sound.{id}");

    public static async void Show(FrameworkElement anchor, Action changed)
    {
        var sounds = App.Services.GetRequiredService<SoundscapesViewModel>();
        await sounds.LoadAsync();
        var settingsService = App.Services.GetRequiredService<ISettingsService>();
        var settings = await settingsService.GetSettingsAsync();
        var flyout = new Flyout { Placement = Microsoft.UI.Xaml.Controls.Primitives.FlyoutPlacementMode.Top };

        var grid = new Grid { ColumnSpacing = 8, RowSpacing = 8 };
        for (var i = 0; i < 2; i++)
            grid.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(156) });

        void Build()
        {
            grid.Children.Clear();
            grid.RowDefinitions.Clear();
            var audio = App.Services.GetRequiredService<IAudioPlayerService>();
            var tracks = sounds.Tracks.ToList();
            for (var i = 0; i < tracks.Count; i++)
            {
                if (i % 2 == 0)
                    grid.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
                var button = TrackButton(tracks[i], audio, sounds.HasPremium);
                button.Click += async (_, _) =>
                {
                    var track = (SoundscapeTrack)button.Tag;
                    if (track.IsPremium && !sounds.HasPremium)
                    {
                        flyout.Hide();
                        (App.MainWindowInstance as MainWindow)?.NavigateToTag("Paywall");
                        return;
                    }

                    if (audio.IsPlaying && audio.CurrentTrackId == track.Id)
                        await sounds.StopTrackCommand.ExecuteAsync(track);
                    else
                        await sounds.PlayTrackCommand.ExecuteAsync(track);
                    Build();
                    changed();
                };
                Grid.SetRow(button, i / 2);
                Grid.SetColumn(button, i % 2);
                grid.Children.Add(button);
            }
        }

        Build();

        var volume = new Slider { Header = Loc.T("Soundscapes.MasterVolume"), Maximum = 100, Value = sounds.MasterVolume * 100 };
        volume.ValueChanged += (_, e) => sounds.MasterVolume = e.NewValue / 100;
        var auto = new ToggleSwitch
        {
            Header = Loc.T("Settings.AutoPlaySoundscape"),
            IsOn = settings.AutoPlaySoundscapeOnFocus,
            OnContent = Loc.T("Common.On"),
            OffContent = Loc.T("Common.Off")
        };
        auto.Toggled += async (_, _) =>
        {
            settings.AutoPlaySoundscapeOnFocus = auto.IsOn;
            await settingsService.SaveSettingsAsync(settings);
        };

        flyout.Content = new StackPanel { Spacing = 16, Children = { grid, volume, auto } };
        flyout.Closed += async (_, _) =>
        {
            await sounds.PersistVolumeAsync();
            changed();
        };
        flyout.ShowAt(anchor);
    }

    private static Button TrackButton(SoundscapeTrack track, IAudioPlayerService audio, bool hasPremium)
    {
        var playing = audio.IsPlaying && audio.CurrentTrackId == track.Id;
        var locked = track.IsPremium && !hasPremium;
        var name = TrackName(track.Id);
        var row = new Grid { ColumnSpacing = 10 };
        row.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
        row.ColumnDefinitions.Add(new ColumnDefinition());
        row.Children.Add(new FontIcon { Glyph = locked ? "\uE72E" : playing ? "\uE71A" : "\uE768", FontSize = 14 });
        var label = new TextBlock { Text = name, TextTrimming = TextTrimming.CharacterEllipsis };
        Grid.SetColumn(label, 1);
        row.Children.Add(label);
        var button = new Button
        {
            Tag = track,
            Content = row,
            Height = 44,
            HorizontalAlignment = HorizontalAlignment.Stretch,
            HorizontalContentAlignment = HorizontalAlignment.Stretch,
            Style = (Style)Application.Current.Resources[playing ? "AccentButtonStyle" : "DefaultButtonStyle"]
        };
        AutomationProperties.SetName(button, locked ? $"{name}, Pepinillo+" : name);
        return button;
    }
}
