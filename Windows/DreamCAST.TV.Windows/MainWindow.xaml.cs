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
    private static readonly HttpClient Http = new() { Timeout = TimeSpan.FromSeconds(25) };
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
    }

    private static Uri ApiUri(ProviderSession provider, string action)
    {
        var baseUrl = provider.BaseUri.ToString().TrimEnd('/');
        return new Uri($"{baseUrl}/player_api.php?username={Uri.EscapeDataString(provider.Username)}&password={Uri.EscapeDataString(provider.Password)}&action={Uri.EscapeDataString(action)}");
    }

    private static async Task<T> FetchAsync<T>(Uri uri)
    {
        using var response = await Http.GetAsync(uri);
        response.EnsureSuccessStatusCode();
        await using var stream = await response.Content.ReadAsStreamAsync();
        return await JsonSerializer.DeserializeAsync<T>(stream)
            ?? throw new InvalidOperationException("The provider returned no data.");
    }

    private async void ConnectClicked(object sender, RoutedEventArgs e)
    {
        if (!Uri.TryCreate(ServerInput.Text.Trim().TrimEnd('/'), UriKind.Absolute, out var url)
            || (url.Scheme != Uri.UriSchemeHttp && url.Scheme != Uri.UriSchemeHttps)
            || string.IsNullOrWhiteSpace(UsernameInput.Text)
            || string.IsNullOrWhiteSpace(PasswordInput.Password))
        {
            StatusText.Text = "Enter a valid server URL, username, and password.";
            return;
        }

        var candidate = new ProviderSession(url, UsernameInput.Text.Trim(), PasswordInput.Password);
        StatusText.Text = "Connecting...";
        try
        {
            // Auth must succeed before any private streams are loaded.
            var authUri = ApiUri(candidate, "");
            using var authDoc = await FetchAsync<JsonDocument>(authUri);
            if (!authDoc.RootElement.TryGetProperty("user_info", out var userInfo)
                || !userInfo.TryGetProperty("auth", out var authorized)
                || (authorized.ValueKind != JsonValueKind.Number && authorized.ValueKind != JsonValueKind.String)
                || authorized.ToString() != "1")
                throw new InvalidOperationException("The provider rejected these credentials.");

            _session = candidate;
            PasswordInput.Clear(); // Credentials remain in memory only for the active session.
            await RefreshChannelsAsync();
        }
        catch (Exception ex)
        {
            _session = null;
            StatusText.Text = "Connection failed.";
            MessageBox.Show(this, ex.Message, "DreamCAST TV", MessageBoxButton.OK, MessageBoxImage.Warning);
        }
    }

    private async Task RefreshChannelsAsync()
    {
        if (_session is null) return;
        StatusText.Text = "Loading channels...";
        try
        {
            var categoriesTask = FetchAsync<List<XtreamCategory>>(ApiUri(_session, "get_live_categories"));
            var channelsTask = FetchAsync<List<XtreamChannel>>(ApiUri(_session, "get_live_streams"));
            await Task.WhenAll(categoriesTask, channelsTask);

            _categories.Clear();
            _categories.Add(new XtreamCategory { Id = "*", Name = "All Channels" });
            foreach (var category in await categoriesTask)
                _categories.Add(category);
            _allChannels.Clear();
            _allChannels.AddRange(await channelsTask);
            GroupsList.SelectedIndex = 0;
            ApplyFilter();
            StatusText.Text = $"{_allChannels.Count:N0} channels loaded";
        }
        catch (Exception ex)
        {
            StatusText.Text = "Could not load channels.";
            MessageBox.Show(this, ex.Message, "DreamCAST TV", MessageBoxButton.OK, MessageBoxImage.Warning);
        }
    }

    private void GroupChanged(object sender, SelectionChangedEventArgs e) => ApplyFilter();
    private void SearchChanged(object sender, TextChangedEventArgs e) => ApplyFilter();

    private void ApplyFilter()
    {
        if (_visibleChannels is null || _allChannels is null) return;
        var group = (GroupsList.SelectedItem as XtreamCategory)?.Id ?? "*";
        var term = SearchInput.Text.Trim();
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
        StatusText.Text = "Playing live TV";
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

    private void RefreshClicked(object sender, RoutedEventArgs e) => _ = RefreshChannelsAsync();

    protected override void OnClosed(EventArgs e)
    {
        PlayerView.MediaPlayer = null;
        _player.Stop();
        _player.Dispose();
        _libVlc.Dispose();
        base.OnClosed(e);
    }
}
