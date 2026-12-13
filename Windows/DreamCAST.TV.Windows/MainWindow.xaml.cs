using System.Collections.ObjectModel;
using System.Net.Http;
using System.Text.Json;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using LibVLCSharp.Shared;

namespace DreamCAST.TV.Windows;

public partial class MainWindow : Window
{
    private static readonly HttpClient Http = CreateHttpClient();
    private static HttpClient CreateHttpClient()
    {
        var client = new HttpClient(new HttpClientHandler { MaxConnectionsPerServer = 1,
            AutomaticDecompression = System.Net.DecompressionMethods.All }) { Timeout = TimeSpan.FromMinutes(2) };
        client.DefaultRequestHeaders.UserAgent.ParseAdd("VLC/3.0.21 LibVLC/3.0.21");
        client.DefaultRequestHeaders.Accept.ParseAdd("application/json");
        return client;
    }
    private bool _busy;
    private readonly ObservableCollection<XtreamCategory> _categories = new();
    private readonly ObservableCollection<XtreamChannel> _visibleChannels = new();
    private readonly List<XtreamChannel> _allChannels = new();
    private readonly LibVLC _libVlc;
    private readonly MediaPlayer _player;
    private ProviderSession? _session;
    private bool _fullscreen;
    private WindowState _previousState;
    private WindowStyle _previousStyle;
    private ResizeMode _previousResizeMode;

    public MainWindow()
    {
        InitializeComponent();
        Core.Initialize();
        _libVlc = new LibVLC("--network-caching=1000");
        _player = new MediaPlayer(_libVlc);
        PlayerView.MediaPlayer = _player;
        GroupsList.ItemsSource = _categories;
        ChannelsList.ItemsSource = _visibleChannels;
        Loaded += async (_, _) => await LoadProvidersAsync();
    }

    private sealed record ProviderChoice(string Name, string? Server);
    private bool _loadingProviders;
    private async Task LoadProvidersAsync()
    {
        if (_loadingProviders || _busy) return;
        _loadingProviders = true;
        ProviderNotice.Text = "Loading providers...";
        var choices = new List<ProviderChoice> { new("Custom server", null) };
        try
        {
            using var timeout = new CancellationTokenSource(TimeSpan.FromSeconds(15));
            using var response = await Http.GetAsync("https://dreamcast-server-manager.inquisitivemagpie.chatgpt.site/api/providers?version=2", timeout.Token);
            response.EnsureSuccessStatusCode();
            using var doc = JsonDocument.Parse(await response.Content.ReadAsStringAsync(timeout.Token));
            foreach (var item in doc.RootElement.GetProperty("providers").EnumerateArray())
            {
                if (!item.GetProperty("enabled").GetBoolean()) continue;
                var name = item.GetProperty("name").GetString();
                var address = item.GetProperty("serverURL").GetString();
                if (!string.IsNullOrWhiteSpace(name) && Uri.TryCreate(address, UriKind.Absolute, out var uri)
                    && (uri.Scheme == "https" || uri.Scheme == "http") && string.IsNullOrEmpty(uri.UserInfo)
                    && string.IsNullOrEmpty(uri.Query) && string.IsNullOrEmpty(uri.Fragment))
                    choices.Insert(choices.Count - 1, new(name, address));
            }
            ProviderNotice.Text = choices.Count > 1 ? "Choose your provider or use a custom server." : "No providers available. Use a custom server.";
        }
        catch { ProviderNotice.Text = "Provider list unavailable. Use Custom server or refresh."; }
        finally
        {
            ProviderInput.ItemsSource = choices;
            ProviderInput.SelectedIndex = choices.Count - 1;
            _loadingProviders = false;
        }
    }

    private async void ReloadProvidersClicked(object sender, RoutedEventArgs e) => await LoadProvidersAsync();
    private void ProviderChanged(object sender, SelectionChangedEventArgs e)
    {
        if (CustomServerPanel is null) return;
        CustomServerPanel.Visibility = (ProviderInput.SelectedItem as ProviderChoice)?.Server is null ? Visibility.Visible : Visibility.Collapsed;
    }

    private void ChangePlaylistClicked(object sender, RoutedEventArgs e)
    {
        if (_busy) return;
        _player.Stop();
        LibraryView.Visibility = Visibility.Collapsed;
        SetupView.Visibility = Visibility.Visible;
        StatusText.Text = "";
    }

    private static Uri ApiUri(ProviderSession provider, string action)
    {
        var baseUrl = provider.BaseUri.ToString().TrimEnd('/');
        return new Uri($"{baseUrl}/player_api.php?username={Uri.EscapeDataString(provider.Username)}&password={Uri.EscapeDataString(provider.Password)}{(string.IsNullOrEmpty(action) ? "" : "&action=" + Uri.EscapeDataString(action))}");
    }

    private static async Task<T> FetchAsync<T>(Uri uri)
    {
        using var response = await Http.GetAsync(uri);
        response.EnsureSuccessStatusCode();
        await using var stream = await response.Content.ReadAsStreamAsync();
        return await JsonSerializer.DeserializeAsync<T>(stream, XtreamJson.Options)
            ?? throw new InvalidOperationException("The provider returned no data.");
    }

    private async void ConnectClicked(object sender, RoutedEventArgs e)
    {
        if (_busy) return;
        var server = ((ProviderInput.SelectedItem as ProviderChoice)?.Server ?? ServerInput.Text).Trim().TrimEnd('/');
        if (!server.Contains("://")) server = "http://" + server;
        if (!Uri.TryCreate(server, UriKind.Absolute, out var url)
            || (url.Scheme != Uri.UriSchemeHttp && url.Scheme != Uri.UriSchemeHttps)
            || string.IsNullOrWhiteSpace(UsernameInput.Text)
            || string.IsNullOrWhiteSpace(PasswordInput.Password))
        {
            StatusText.Text = "Enter a valid server URL, username, and password.";
            return;
        }

        if (!string.IsNullOrEmpty(url.Query) || !string.IsNullOrEmpty(url.Fragment) || !string.IsNullOrEmpty(url.UserInfo))
        {
            StatusText.Text = "Enter the server base URL only, without a playlist query.";
            return;
        }
        if (url.AbsolutePath.EndsWith("/player_api.php", StringComparison.OrdinalIgnoreCase))
            url = new Uri(url.GetLeftPart(UriPartial.Path)[..^"player_api.php".Length]);
        var candidate = new ProviderSession(url, UsernameInput.Text.Trim(), PasswordInput.Password);
        _busy = true;
        ConnectButton.IsEnabled = false;
        StatusText.Text = "Connecting...";
        try
        {
            // Auth must succeed before any private streams are loaded.
            var authUri = ApiUri(candidate, "");
            using var authDoc = await FetchAsync<JsonDocument>(authUri);
            if (!authDoc.RootElement.TryGetProperty("user_info", out var userInfo)
                || !userInfo.TryGetProperty("auth", out var authorized)
                || !(authorized.ValueKind == JsonValueKind.True || authorized.ToString() == "1" || string.Equals(authorized.ToString(), "true", StringComparison.OrdinalIgnoreCase)))
                throw new InvalidOperationException("The provider rejected these credentials.");

            _session = candidate;
            // Keep entered password available for retry; never persist it.
            await RefreshChannelsAsync();
        }
        catch (Exception ex)
        {
            _session = null;
            StatusText.Text = "Connection failed.";
            MessageBox.Show(this, SafeError(ex), "DreamCAST TV login", MessageBoxButton.OK, MessageBoxImage.Warning);
        }
        finally { _busy = false; ConnectButton.IsEnabled = true; }
    }

    private static string SafeError(Exception ex) => ex switch
    {
        HttpRequestException h when h.StatusCode.HasValue => $"Provider returned HTTP {(int)h.StatusCode.Value}. Check the server and account access.",
        HttpRequestException => "Could not reach the server. Check its address, port and network connection.",
        TaskCanceledException => "The provider timed out. Try again.",
        JsonException => "The provider returned unexpected data instead of the expected Xtream JSON.",
        InvalidOperationException => "The provider did not confirm login or returned no data. Check your account.",
        _ => "The request failed. Check the server and try again."
    };

    private async Task RefreshChannelsAsync()
    {
        if (_session is null) return;
        StatusText.Text = "Loading channels...";
        LibraryStatus.Text = StatusText.Text;
        try
        {
            var categories = await FetchAsync<List<XtreamCategory>>(ApiUri(_session, "get_live_categories"));
            var channels = await FetchAsync<List<XtreamChannel>>(ApiUri(_session, "get_live_streams"));

            _categories.Clear();
            _categories.Add(new XtreamCategory { Id = "*", Name = "All Channels" });
            foreach (var category in categories)
                _categories.Add(category);
            _allChannels.Clear();
            _allChannels.AddRange(channels);
            GroupsList.SelectedIndex = 0;
            ApplyFilter();
            StatusText.Text = $"{_allChannels.Count:N0} channels loaded";
            LibraryStatus.Text = $"{(string.IsNullOrWhiteSpace(PlaylistNameInput.Text) ? (ProviderInput.SelectedItem as ProviderChoice)?.Name ?? "Live TV" : PlaylistNameInput.Text.Trim())} • {StatusText.Text}";
            SetupView.Visibility = Visibility.Collapsed;
            LibraryView.Visibility = Visibility.Visible;
        }
        catch (Exception ex)
        {
            StatusText.Text = "Signed in, but could not load channels.";
            LibraryStatus.Text = StatusText.Text;
            MessageBox.Show(this, SafeError(ex), "DreamCAST TV channel import", MessageBoxButton.OK, MessageBoxImage.Warning);
        }
    }

    private void GroupChanged(object sender, SelectionChangedEventArgs e) => ApplyFilter();
    private void SearchChanged(object sender, TextChangedEventArgs e) => ApplyFilter();

    private void ApplyFilter()
    {
        if (_visibleChannels is null || _allChannels is null || GroupsList is null) return;
        var group = (GroupsList.SelectedItem as XtreamCategory)?.Id ?? "*";
        var term = SearchInput?.Text.Trim() ?? "";
        _visibleChannels.Clear();
        foreach (var channel in _allChannels.Where(c =>
            (group == "*" || c.CategoryId == group)
            && c.Name.Contains(term, StringComparison.OrdinalIgnoreCase)))
            _visibleChannels.Add(channel);
    }

    private void ChannelDoubleClicked(object sender, MouseButtonEventArgs e) => PlaySelected();
    private void PlayClicked(object sender, RoutedEventArgs e) => PlaySelected();

    private void PlaySelected()
    {
        if (_session is null || ChannelsList.SelectedItem is not XtreamChannel channel) return;
        var baseUrl = _session.BaseUri.ToString().TrimEnd('/');
        // Xtream's TS endpoint supports playback without relying on the stream's extension field.
        var url = $"{baseUrl}/live/{Uri.EscapeDataString(_session.Username)}/{Uri.EscapeDataString(_session.Password)}/{channel.StreamId}.ts";
        using var media = new Media(_libVlc, new Uri(url));
        _player.Play(media);
        NowPlaying.Text = channel.Name;
        LibraryStatus.Text = "Playing live TV";
    }

    private void StopClicked(object sender, RoutedEventArgs e)
    {
        _player.Stop();
        NowPlaying.Text = "Playback stopped.";
    }

    private void FullscreenClicked(object sender, RoutedEventArgs e)
    {
        if (!_fullscreen)
        {
            _previousState = WindowState;
            _previousStyle = WindowStyle;
            _previousResizeMode = ResizeMode;
            WindowState = WindowState.Normal;
            WindowStyle = WindowStyle.None;
            ResizeMode = ResizeMode.NoResize;
            WindowState = WindowState.Maximized;
        }
        else
        {
            WindowState = WindowState.Normal;
            WindowStyle = _previousStyle;
            ResizeMode = _previousResizeMode;
            WindowState = _previousState;
        }
        _fullscreen = !_fullscreen;
    }

    private async void RefreshClicked(object sender, RoutedEventArgs e)
    {
        if (_busy) return;
        _busy = true;
        try { await RefreshChannelsAsync(); }
        finally { _busy = false; }
    }

    protected override void OnClosed(EventArgs e)
    {
        PlayerView.MediaPlayer = null;
        _player.Stop();
        _player.Dispose();
        _libVlc.Dispose();
        base.OnClosed(e);
    }
}
