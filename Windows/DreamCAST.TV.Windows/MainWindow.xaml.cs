using System.Collections.ObjectModel;
using System.Net.Http;
using System.Text.Json;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Threading;
using System.Windows.Media;
using System.Xml;
using System.Globalization;
using System.IO;
using System.IO.Compression;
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

    private readonly List<XtreamChannel> _allChannels = new();
    private readonly LibVLC _libVlc;
    private readonly LibVLCSharp.Shared.MediaPlayer _player;
    private ProviderSession? _session;
    private XtreamChannel? _playingChannel;
    private Dictionary<string, List<Programme>> _guide = new(StringComparer.OrdinalIgnoreCase);
    private CancellationTokenSource? _guideCancel;
    private readonly DispatcherTimer _clock = new() { Interval = TimeSpan.FromMinutes(1) };
    private string _tab = "Live TV";
    private sealed record Programme(string Title, DateTimeOffset Start, DateTimeOffset End);
    private sealed record GuideRowData(XtreamChannel Channel, string CurrentTitle, string CurrentTime, string NextTitle, string NextTime)
    {
        public string Name => Channel.Name;
    }

    private bool _fullscreen;
    private WindowState _previousState;
    private WindowStyle _previousStyle;
    private ResizeMode _previousResizeMode;

    public MainWindow()
    {
        InitializeComponent();
        Core.Initialize();
        _libVlc = new LibVLC("--network-caching=1000");
        _player = new LibVLCSharp.Shared.MediaPlayer(_libVlc);
        PlayerView.MediaPlayer = _player;
        GroupsList.ItemsSource = _categories;

        Loaded += async (_, _) => await LoadProvidersAsync();
        _clock.Tick += (_, _) => { ClockText.Text = DateTime.Now.ToString("t"); if (_session != null) ApplyFilter(); };
        ClockText.Text = DateTime.Now.ToString("t");
        _clock.Start();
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
        _playingChannel = null;
        _guideCancel?.Cancel();
        _guide.Clear();
        _session = null;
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

            var priorGroup = (GroupsList.SelectedItem as XtreamCategory)?.Id;
            _categories.Clear();
            _categories.Add(new XtreamCategory { Id = "*", Name = "All Channels" });
            foreach (var category in categories)
                _categories.Add(category);
            _allChannels.Clear();
            _allChannels.AddRange(channels);
            GroupsList.SelectedItem = _categories.FirstOrDefault(g => g.Id == priorGroup) ?? _categories[0];
            ApplyFilter();
            StatusText.Text = $"{_allChannels.Count:N0} channels loaded";
            LibraryStatus.Text = $"{(string.IsNullOrWhiteSpace(PlaylistNameInput.Text) ? (ProviderInput.SelectedItem as ProviderChoice)?.Name ?? "Live TV" : PlaylistNameInput.Text.Trim())} • {StatusText.Text}";
            SetupView.Visibility = Visibility.Collapsed;
            LibraryView.Visibility = Visibility.Visible;
            _ = LoadGuideAsync(_session);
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

    private static string TimeRange(Programme? p) => p is null ? "" : $"{p.Start.LocalDateTime:t} – {p.End.LocalDateTime:t}";

    private (Programme? Current, Programme? Next) GetProgrammes(XtreamChannel channel)
    {
        if (!_guide.TryGetValue(channel.EpgChannelId ?? "", out var entries)) return (null, null);
        var now = DateTimeOffset.UtcNow;
        var current = entries.FirstOrDefault(p => p.Start <= now && p.End > now);
        var next = entries.FirstOrDefault(p => p.Start >= (current?.End ?? now));
        return (current, next);
    }

    private void ApplyFilter()
    {
        if (GroupsList is null || ChannelsList is null || SearchInput is null) return;
        var group = (GroupsList.SelectedItem as XtreamCategory)?.Id ?? "*";
        var term = SearchInput.Text.Trim();
        var selected = (ChannelsList.SelectedItem as GuideRowData)?.Channel.StreamId;
        var rows = _allChannels.Where(ch => (_tab == "Search" || group == "*" || ch.CategoryId == group)
            && ch.Name.Contains(term, StringComparison.OrdinalIgnoreCase))
            .Select(ch => { var (current, next) = GetProgrammes(ch); return new GuideRowData(ch, current?.Title ?? "No programme information", TimeRange(current), next?.Title ?? "—", TimeRange(next)); }).ToList();
        ChannelsList.ItemsSource = rows;
        if (selected.HasValue) ChannelsList.SelectedItem = rows.FirstOrDefault(r => r.Channel.StreamId == selected.Value);
        UpdateHero();
    }

    private void ChannelSelected(object sender, SelectionChangedEventArgs e) => UpdateHero();
    private void UpdateHero()
    {
        if (ProgrammeTitle is null) return;
        var channel = _playingChannel ?? (ChannelsList.SelectedItem as GuideRowData)?.Channel;
        if (channel is null)
        {
            NowPlaying.Text = "Choose a channel"; ProgrammeTitle.Text = "No programme information";
            ProgrammeTime.Text = ""; NextProgramme.Text = ""; return;
        }
        var (current, next) = GetProgrammes(channel);
        NowPlaying.Text = channel.Name;
        ProgrammeTitle.Text = current?.Title ?? "No programme information";
        ProgrammeTime.Text = TimeRange(current);
        NextProgramme.Text = next is null ? "" : $"Up next: {next.Start.LocalDateTime:t} • {next.Title}";
    }

    private async Task LoadGuideAsync(ProviderSession session)
    {
        _guideCancel?.Cancel();
        var cancel = new CancellationTokenSource();
        _guideCancel = cancel;
        try
        {
            var url = new Uri(session.BaseUri.ToString().TrimEnd('/') + "/xmltv.php?username=" + Uri.EscapeDataString(session.Username) + "&password=" + Uri.EscapeDataString(session.Password));
            var ids = _allChannels.Select(ch => ch.EpgChannelId).Where(id => !string.IsNullOrWhiteSpace(id)).ToHashSet(StringComparer.OrdinalIgnoreCase);
            if (ids.Count == 0) return;
            using var response = await Http.GetAsync(url, HttpCompletionOption.ResponseHeadersRead, cancel.Token);
            response.EnsureSuccessStatusCode();
            await using var stream = await response.Content.ReadAsStreamAsync(cancel.Token);
            var parsed = await Task.Run(() => ParseGuide(stream, ids, cancel.Token), cancel.Token);
            if (cancel.IsCancellationRequested || _session != session) return;
            _guide = parsed;
            ApplyFilter();
        }
        catch (OperationCanceledException) { }
        catch { if (_session == session) LibraryStatus.Text = "Channels ready • guide unavailable"; }
        finally { if (_guideCancel == cancel) _guideCancel = null; cancel.Dispose(); }
    }

    private static DateTimeOffset? ParseGuideTime(string? value)
    {
        if (string.IsNullOrWhiteSpace(value)) return null;
        value = value.Trim();
        if (value.Length == 14 && DateTimeOffset.TryParseExact(value, "yyyyMMddHHmmss", CultureInfo.InvariantCulture, DateTimeStyles.AssumeUniversal, out var utc)) return utc;
        if (value.Length == 20 && (value[15] == '+' || value[15] == '-')) value = value.Insert(18, ":");
        return DateTimeOffset.TryParseExact(value, "yyyyMMddHHmmss zzz", CultureInfo.InvariantCulture, DateTimeStyles.None, out var offset) ? offset : null;
    }

    private static Dictionary<string, List<Programme>> ParseGuide(Stream stream, HashSet<string> ids, CancellationToken token)
    {
        var result = new Dictionary<string, List<Programme>>(StringComparer.OrdinalIgnoreCase);
        using var reader = XmlReader.Create(stream, new XmlReaderSettings { DtdProcessing = DtdProcessing.Ignore, XmlResolver = null });
        var now = DateTimeOffset.UtcNow;
        while (reader.Read())
        {
            token.ThrowIfCancellationRequested();
            if (reader.NodeType != XmlNodeType.Element || reader.LocalName != "programme") continue;
            var id = reader.GetAttribute("channel");
            if (id is null || !ids.Contains(id)) continue;
            var start = ParseGuideTime(reader.GetAttribute("start"));
            var end = ParseGuideTime(reader.GetAttribute("stop"));
            if (start is null || end is null || end <= start || end < now.AddHours(-2) || start > now.AddDays(2)) continue;
            using var sub = reader.ReadSubtree();
            string? title = null;
            while (sub.Read()) if (sub.NodeType == XmlNodeType.Element && sub.LocalName == "title") { title = sub.ReadElementContentAsString(); break; }
            if (string.IsNullOrWhiteSpace(title)) continue;
            if (!result.TryGetValue(id, out var list)) result[id] = list = new();
            list.Add(new Programme(title, start.Value, end.Value));
        }
        foreach (var list in result.Values) list.Sort((a,b) => a.Start.CompareTo(b.Start));
        return result;
    }

    private void NavigateClicked(object sender, RoutedEventArgs e)
    {
        if (sender is not Button button || button.Tag is not string tab) return;
        _tab = tab;
        foreach (var item in ((Panel)button.Parent).Children.OfType<Button>())
            item.Background = new SolidColorBrush((Color)ColorConverter.ConvertFromString(item == button ? "#0879BA" : "#273B4E"));
        var live = tab == "Live TV" || tab == "Search";
        GroupRail.Visibility = tab == "Live TV" ? Visibility.Visible : Visibility.Collapsed;
        RailColumn.Width = new GridLength(tab == "Live TV" ? 210 : 0);
        GuidePanel.Visibility = live ? Visibility.Visible : Visibility.Collapsed;
        OtherPanel.Visibility = live ? Visibility.Collapsed : Visibility.Visible;
        GuideTitle.Text = tab == "Search" ? "Search live channels" : "Live TV guide";
        OtherTitle.Text = tab;
        OtherMessage.Text = tab == "Settings" ? "Manage your playlist." : "This section is not implemented in this Windows build.";
        ChangePlaylistButton.Visibility = tab == "Settings" ? Visibility.Visible : Visibility.Collapsed;
        ApplyFilter();
        if (tab == "Search") SearchInput.Focus();
    }

    private void ChannelDoubleClicked(object sender, MouseButtonEventArgs e) => PlaySelected();
    private void PlayClicked(object sender, RoutedEventArgs e) => PlaySelected();
    private void RestartClicked(object sender, RoutedEventArgs e) { if (_playingChannel is not null) PlayChannel(_playingChannel); }

    private void PlaySelected()
    {
        if (ChannelsList.SelectedItem is GuideRowData row) PlayChannel(row.Channel);
    }

    private void PlayChannel(XtreamChannel channel)
    {
        if (_session is null) return;
        var baseUrl = _session.BaseUri.ToString().TrimEnd('/');
        var url = $"{baseUrl}/live/{Uri.EscapeDataString(_session.Username)}/{Uri.EscapeDataString(_session.Password)}/{channel.StreamId}.ts";
        using var media = new LibVLCSharp.Shared.Media(_libVlc, new Uri(url));
        _player.Play(media);
        _playingChannel = channel;
        UpdateHero();
        LibraryStatus.Text = "Playing live TV";
    }

    private void StopClicked(object sender, RoutedEventArgs e)
    {
        _player.Stop();
        _playingChannel = null;
        UpdateHero();
        LibraryStatus.Text = "Playback stopped.";
    }

    private void WindowKeyDown(object sender, KeyEventArgs e)
    {
        if (e.Key == Key.Escape && _fullscreen) { ToggleFullscreen(); e.Handled = true; }
        else if (e.Key == Key.F11 && LibraryView.Visibility == Visibility.Visible) { ToggleFullscreen(); e.Handled = true; }
        else if (e.Key == Key.Enter && ChannelsList.IsKeyboardFocusWithin) { PlaySelected(); e.Handled = true; }
    }

    private void FullscreenClicked(object sender, RoutedEventArgs e) => ToggleFullscreen();
    private void ToggleFullscreen()
    {
        if (!_fullscreen)
        {
            _previousState = WindowState; _previousStyle = WindowStyle; _previousResizeMode = ResizeMode;
            WindowState = WindowState.Normal; WindowStyle = WindowStyle.None; ResizeMode = ResizeMode.NoResize; WindowState = WindowState.Maximized;
            TopNavigation.Visibility = FooterText.Visibility = GroupRail.Visibility = GuidePanel.Visibility = OtherPanel.Visibility = ProgrammeDetails.Visibility = Visibility.Collapsed;
            RailColumn.Width = new GridLength(0); DetailsColumn.Width = new GridLength(0);
            HeroRow.Height = new GridLength(1, GridUnitType.Star); GuideRow.Height = new GridLength(0);
            FullButton.Content = "Exit full screen";
        }
        else
        {
            WindowState = WindowState.Normal; WindowStyle = _previousStyle; ResizeMode = _previousResizeMode; WindowState = _previousState;
            TopNavigation.Visibility = FooterText.Visibility = ProgrammeDetails.Visibility = Visibility.Visible;
            GroupRail.Visibility = _tab == "Live TV" ? Visibility.Visible : Visibility.Collapsed;
            RailColumn.Width = new GridLength(_tab == "Live TV" ? 210 : 0); DetailsColumn.Width = new GridLength(1, GridUnitType.Star);
            GuidePanel.Visibility = _tab == "Live TV" || _tab == "Search" ? Visibility.Visible : Visibility.Collapsed;
            OtherPanel.Visibility = GuidePanel.Visibility == Visibility.Visible ? Visibility.Collapsed : Visibility.Visible;
            HeroRow.Height = new GridLength(240); GuideRow.Height = new GridLength(1, GridUnitType.Star);
            FullButton.Content = "Full screen";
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
        _clock.Stop();
        _guideCancel?.Cancel();
        PlayerView.MediaPlayer = null;
        _player.Stop();
        _player.Dispose();
        _libVlc.Dispose();
        base.OnClosed(e);
    }
}
