using Microsoft.Extensions.DependencyInjection;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Input;
using Pepinillo.Core.ViewModels;
using Windows.System;

namespace Pepinillo.WinUI.Views;

/// <summary>Optional account and session sync.</summary>
public sealed partial class AccountPage : Page
{
    public AccountPage()
    {
        ViewModel = App.Services.GetRequiredService<AuthViewModel>();
        InitializeComponent();
        Loaded += async (_, _) => await ViewModel.InitializeAsync();
    }

    public AuthViewModel ViewModel { get; }

    public Visibility ShowWhen(bool value, bool expected) =>
        value == expected ? Visibility.Visible : Visibility.Collapsed;

    private void PasswordBox_PasswordChanged(object sender, RoutedEventArgs e) =>
        ViewModel.Password = ((PasswordBox)sender).Password;

    private async void Password_KeyDown(object sender, KeyRoutedEventArgs e)
    {
        if (e.Key != VirtualKey.Enter || !ViewModel.CanInteract)
            return;

        e.Handled = true;
        await ViewModel.LoginCommand.ExecuteAsync(null);
    }
}
