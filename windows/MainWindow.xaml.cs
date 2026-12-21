using System.Collections.ObjectModel;
using System.Net.Http;
using System.Net.Http.Headers;
using System.Net.WebSockets;
using System.IO;
using System.Text;
using System.Text.Json;
using System.Text.Json.Serialization;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;
using System.Windows.Media.Imaging;
using System.Windows.Threading;

namespace SPINDLE.Windows;

public partial class MainWindow : Window
{
    private const string SupabaseUrl = "https://gkklnyhaurttgihyrawd.supabase.co";
    private const string SupabaseKey = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6Imdra2xueWhhdXJ0dGdpaHlyYXdkIiwicm9sZSI6ImFub24iLCJpYXQiOjE3OTc4NTEzNzIsImV4cCI6MjExMzQyNzM3Mn0.iC1UBzE0GDHpXz0HQiRLjG42UecPusZ4gm1OVyTfp2o";
    private static readonly HttpClient Http = new();
    private static readonly JsonSerializerOptions JsonOptions = new() { PropertyNameCaseInsensitive = true };
    private readonly ObservableCollection<TrackItem> _visibleTracks = new();
    private readonly MediaPlayer _player = new();
    private List<TrackItem> _tracks = new();
    private List<PlaylistItem> _playlists = new();
    private string? _accessToken;
    private string? _userId;
    private ClientWebSocket? _realtimeSocket;
    private CancellationTokenSource? _realtimeCts;
    private Task? _realtimeReceiveTask;
    private Task? _realtimeHeartbeatTask;
    private readonly SemaphoreSlim _realtimeSendLock = new(1, 1);
    private TrackItem? _currentTrack;
    private bool _changingPlaylist;

    public MainWindow()
    {
        InitializeComponent();
        TrackList.ItemsSource = _visibleTracks;
        PlaylistBox.Items.Add("All tracks");
        PlaylistBox.SelectedIndex = 0;
        SearchBox.ToolTip = "Search tracks, artists or albums";
        EmailBox.Text = "";
        _player.MediaEnded += (_, _) => Dispatcher.Invoke(() => PlayPauseButton.Content = "Play");
        Closed += async (_, _) => { await StopRealtimePlaybackAsync(); _player.Close(); };
    }

    private void SetAuthStatus(string value) => AuthStatus.Text = value;
    private void SetLibraryStatus(string value) => LibraryStatus.Text = value;

    private async Task<JsonDocument> SendAsync(HttpRequestMessage request, bool useAuth = true)
    {
        request.Headers.TryAddWithoutValidation("apikey", SupabaseKey);
        if (useAuth && !string.IsNullOrWhiteSpace(_accessToken))
            request.Headers.Authorization = new AuthenticationHeaderValue("Bearer", _accessToken);
        using var response = await Http.SendAsync(request);
        var body = await response.Content.ReadAsStringAsync();
        if (!response.IsSuccessStatusCode)
        {
            string message = body;
            try
            {
                using var error = JsonDocument.Parse(body);
                message = error.RootElement.TryGetProperty("msg", out var msg) ? msg.GetString() ?? body :
                    error.RootElement.TryGetProperty("message", out var m) ? m.GetString() ?? body : body;
            }
            catch { }
            throw new InvalidOperationException(message);
        }
        return JsonDocument.Parse(body);
    }

    private async Task AuthenticateAsync(bool signUp)
    {
        var email = EmailBox.Text.Trim();
        var password = PasswordBox.Password;
        if (string.IsNullOrWhiteSpace(email) || string.IsNullOrWhiteSpace(password))
        {
            SetAuthStatus("Enter your email and password first.");
            return;
        }
        SignInButton.IsEnabled = false;
        SetAuthStatus(signUp ? "Creating your account…" : "Signing in…");
        try
        {
            var endpoint = signUp ? "signup" : "token?grant_type=password";
            using var request = new HttpRequestMessage(HttpMethod.Post, $"{SupabaseUrl}/auth/v1/{endpoint}");
            request.Content = new StringContent(JsonSerializer.Serialize(new { email, password }), Encoding.UTF8, "application/json");
            using var doc = await SendAsync(request, false);
            if (!doc.RootElement.TryGetProperty("access_token", out var token))
            {
                SetAuthStatus("Account created. Check your email for a confirmation link, then sign in.");
                return;
            }
            _accessToken = token.GetString();
            _userId = doc.RootElement.TryGetProperty("user", out var user) && user.TryGetProperty("id", out var userId)
                ? userId.GetString() : null;
            AuthPanel.Visibility = Visibility.Collapsed;
            LibraryPanel.Visibility = Visibility.Visible;
            await LoadLibraryAsync();
            await StartRealtimePlaybackAsync();
        }
        catch (Exception ex) { SetAuthStatus(ex.Message); }
        finally { SignInButton.IsEnabled = true; }
    }

    private async void SignIn_Click(object sender, RoutedEventArgs e) => await AuthenticateAsync(false);
    private async void SignUp_Click(object sender, RoutedEventArgs e) => await AuthenticateAsync(true);

    private async Task<List<T>> GetListAsync<T>(string table)
    {
        using var request = new HttpRequestMessage(HttpMethod.Get, $"{SupabaseUrl}/rest/v1/{table}?select=*");
        using var doc = await SendAsync(request);
        return JsonSerializer.Deserialize<List<T>>(doc.RootElement.GetRawText(), JsonOptions) ?? new();
    }

    private async Task LoadLibraryAsync()
    {
        SetLibraryStatus("Loading your music…");
        try
        {
            _tracks = await GetListAsync<TrackItem>("tracks");
            _playlists = await GetListAsync<PlaylistItem>("playlists");
            _changingPlaylist = true;
            PlaylistBox.Items.Clear();
            PlaylistBox.Items.Add("All tracks");
            foreach (var playlist in _playlists) PlaylistBox.Items.Add(playlist);
            PlaylistBox.SelectedIndex = 0;
            _changingPlaylist = false;
            await ApplyFiltersAsync();
            SetLibraryStatus($"{_tracks.Count} tracks in your library");
        }
        catch (Exception ex) { SetLibraryStatus($"Couldn't load library: {ex.Message}"); }
    }

    private async Task ApplyFiltersAsync()
    {
        IEnumerable<TrackItem> result = _tracks;
        if (PlaylistBox.SelectedItem is PlaylistItem selected)
        {
            try
            {
                using var request = new HttpRequestMessage(HttpMethod.Get,
                    $"{SupabaseUrl}/rest/v1/playlist_tracks?select=track_id&playlist_id=eq.{Uri.EscapeDataString(selected.Id)}");
                using var doc = await SendAsync(request);
                var ids = JsonSerializer.Deserialize<List<PlaylistTrack>>(doc.RootElement.GetRawText(), JsonOptions)?
                    .Select(x => x.TrackId).ToHashSet() ?? new HashSet<string>();
                result = result.Where(x => ids.Contains(x.Id));
                SetLibraryStatus($"{selected.Name} · {ids.Count} tracks");
            }
            catch (Exception ex) { SetLibraryStatus($"Couldn't load playlist: {ex.Message}"); }
        }
        var query = SearchBox.Text.Trim();
        if (!string.IsNullOrEmpty(query))
            result = result.Where(t => $"{t.Title} {t.Artist} {t.Album}".Contains(query, StringComparison.OrdinalIgnoreCase));
        _visibleTracks.Clear();
        foreach (var track in result)
        {
            track.LoadCover();
            _visibleTracks.Add(track);
        }
    }

    private async void Refresh_Click(object sender, RoutedEventArgs e) => await LoadLibraryAsync();
    private async void SearchBox_TextChanged(object sender, TextChangedEventArgs e)
    {
        if (IsLoaded && LibraryPanel.Visibility == Visibility.Visible) await ApplyFiltersAsync();
    }
    private async void PlaylistBox_SelectionChanged(object sender, SelectionChangedEventArgs e)
    {
        if (!_changingPlaylist && IsLoaded && LibraryPanel.Visibility == Visibility.Visible) await ApplyFiltersAsync();
    }

    private async void TrackList_SelectionChanged(object sender, SelectionChangedEventArgs e)
    {
        if (TrackList.SelectedItem is not TrackItem track) return;
        await PlayTrackAsync(track);
        TrackList.SelectedItem = null;
    }

    private async Task PlayTrackAsync(TrackItem track)
    {
        try
        {
            SetLibraryStatus($"Preparing {track.Title}…");
            var escapedPath = string.Join("/", track.StoragePath.Split('/').Select(Uri.EscapeDataString));
            using var request = new HttpRequestMessage(HttpMethod.Post, $"{SupabaseUrl}/storage/v1/object/sign/music/{escapedPath}");
            request.Content = new StringContent(JsonSerializer.Serialize(new { expiresIn = 3600 }), Encoding.UTF8, "application/json");
            using var doc = await SendAsync(request);
            var signedPath = doc.RootElement.GetProperty("signedURL").GetString() ?? throw new InvalidOperationException("No playback URL returned.");
            var playbackUrl = signedPath.StartsWith("http", StringComparison.OrdinalIgnoreCase) ? signedPath : SupabaseUrl + signedPath;
            _player.Open(new Uri(playbackUrl));
            _player.Play();
            _currentTrack = track;
            NowPlayingTitle.Text = track.Title;
            NowPlayingArtist.Text = track.Artist ?? track.Album ?? "Unknown artist";
            PlayPauseButton.IsEnabled = true;
            PlayPauseButton.Content = "Pause";
            SetLibraryStatus($"{_tracks.Count} tracks in your library");
        }
        catch (Exception ex) { SetLibraryStatus($"Couldn't play track: {ex.Message}"); }
    }


    private async Task StartRealtimePlaybackAsync()
    {
        if (string.IsNullOrWhiteSpace(_accessToken) || string.IsNullOrWhiteSpace(_userId)) return;
        try
        {
            await StopRealtimePlaybackAsync();
            var socket = new ClientWebSocket();
            _realtimeSocket = socket;
            _realtimeCts = new CancellationTokenSource();
            var token = _realtimeCts.Token;
            var wsUrl = "wss://gkklnyhaurttgihyrawd.supabase.co/realtime/v1/websocket?apikey=" +
                Uri.EscapeDataString(SupabaseKey) + "&vsn=1.0.0";
            await socket.ConnectAsync(new Uri(wsUrl), token);
            var topic = "realtime:spindle:user:" + _userId;
            await SendRealtimeAsync(new
            {
                topic,
                @event = "phx_join",
                payload = new
                {
                    access_token = _accessToken,
                    config = new
                    {
                        broadcast = new { ack = false, self = false },
                        presence = new { key = "windows-" + Guid.NewGuid().ToString("N") },
                        postgres_changes = Array.Empty<object>(),
                        @private = true
                    }
                },
                @ref = "1",
                join_ref = "1"
            }, token);
            _realtimeReceiveTask = Task.Run(() => ReceiveRealtimeAsync(topic, token), token);
            _realtimeHeartbeatTask = Task.Run(() => HeartbeatRealtimeAsync(token), token);
        }
        catch (Exception ex)
        {
            RemotePlaybackStatus.Text = "Live phone status unavailable";
            System.Diagnostics.Debug.WriteLine("SPINDLE Realtime connection: " + ex.Message);
            await StopRealtimePlaybackAsync();
        }
    }

    private async Task SendRealtimeAsync(object message, CancellationToken token)
    {
        var socket = _realtimeSocket;
        if (socket?.State != WebSocketState.Open) return;
        var bytes = Encoding.UTF8.GetBytes(JsonSerializer.Serialize(message));
        await _realtimeSendLock.WaitAsync(token);
        try
        {
            if (socket.State == WebSocketState.Open)
                await socket.SendAsync(new ArraySegment<byte>(bytes), WebSocketMessageType.Text, true, token);
        }
        finally { _realtimeSendLock.Release(); }
    }

    private async Task HeartbeatRealtimeAsync(CancellationToken token)
    {
        var counter = 2;
        try
        {
            while (!token.IsCancellationRequested)
            {
                await Task.Delay(TimeSpan.FromSeconds(25), token);
                await SendRealtimeAsync(new { topic = "phoenix", @event = "heartbeat", payload = new { }, @ref = (counter++).ToString() }, token);
            }
        }
        catch (OperationCanceledException) { }
        catch (Exception ex) { System.Diagnostics.Debug.WriteLine("SPINDLE heartbeat: " + ex.Message); }
    }

    private async Task ReceiveRealtimeAsync(string topic, CancellationToken token)
    {
        var socket = _realtimeSocket;
        if (socket is null) return;
        var buffer = new byte[8192];
        try
        {
            while (!token.IsCancellationRequested && socket.State == WebSocketState.Open)
            {
                using var stream = new MemoryStream();
                WebSocketReceiveResult result;
                do
                {
                    result = await socket.ReceiveAsync(new ArraySegment<byte>(buffer), token);
                    if (result.MessageType == WebSocketMessageType.Close) return;
                    stream.Write(buffer, 0, result.Count);
                } while (!result.EndOfMessage);
                using var doc = JsonDocument.Parse(stream.ToArray());
                var root = doc.RootElement;
                if (!root.TryGetProperty("event", out var eventNode) || !root.TryGetProperty("payload", out var payload)) continue;
                var eventName = eventNode.GetString();
                if (eventName == "presence_state")
                {
                    SetRemotePlayback(FindAndroidPresence(payload));
                }
                else if (eventName == "presence_diff")
                {
                    var joined = payload.TryGetProperty("joins", out var joins) ? FindAndroidPresence(joins) : null;
                    var left = payload.TryGetProperty("leaves", out var leaves) ? FindAndroidPresence(leaves) : null;
                    if (joined.HasValue) SetRemotePlayback(joined);
                    else if (left.HasValue) SetRemotePlayback(null);
                }
                else if (eventName == "phx_error" || eventName == "phx_close")
                {
                    SetRemotePlayback(null);
                }
            }
        }
        catch (OperationCanceledException) { }
        catch (Exception ex)
        {
            System.Diagnostics.Debug.WriteLine("SPINDLE Realtime receive: " + ex.Message);
            SetRemotePlayback(null);
        }
    }

    private static JsonElement? FindAndroidPresence(JsonElement node)
    {
        if (node.ValueKind == JsonValueKind.Object)
        {
            if (node.TryGetProperty("device", out var device) &&
                string.Equals(device.GetString(), "android", StringComparison.OrdinalIgnoreCase) &&
                node.TryGetProperty("title", out _))
                return node;
            foreach (var property in node.EnumerateObject())
            {
                var found = FindAndroidPresence(property.Value);
                if (found.HasValue) return found;
            }
        }
        else if (node.ValueKind == JsonValueKind.Array)
        {
            foreach (var item in node.EnumerateArray())
            {
                var found = FindAndroidPresence(item);
                if (found.HasValue) return found;
            }
        }
        return null;
    }

    private void SetRemotePlayback(JsonElement? presence)
    {
        Dispatcher.Invoke(() =>
        {
            if (!presence.HasValue)
            {
                RemotePlaybackStatus.Text = "";
                return;
            }
            var item = presence.Value;
            var title = item.TryGetProperty("title", out var titleNode) ? titleNode.GetString() : "Unknown track";
            var artist = item.TryGetProperty("artist", out var artistNode) ? artistNode.GetString() : null;
            var playing = item.TryGetProperty("is_playing", out var playingNode) && playingNode.ValueKind == JsonValueKind.True;
            RemotePlaybackStatus.Text = (playing ? "Playing on Android: " : "Paused on Android: ") +
                title + (string.IsNullOrWhiteSpace(artist) ? "" : " · " + artist);
        });
    }

    private async Task StopRealtimePlaybackAsync()
    {
        try
        {
            _realtimeCts?.Cancel();
            if (_realtimeSocket?.State == WebSocketState.Open)
                await _realtimeSocket.CloseAsync(WebSocketCloseStatus.NormalClosure, "SPINDLE closed", CancellationToken.None);
        }
        catch { }
        finally
        {
            _realtimeSocket?.Dispose();
            _realtimeSocket = null;
            _realtimeCts?.Dispose();
            _realtimeCts = null;
            RemotePlaybackStatus.Text = "";
        }
    }

    private void PlayPause_Click(object sender, RoutedEventArgs e)
    {
        if (_currentTrack is null) return;
        if (PlayPauseButton.Content?.ToString() == "Pause")
        {
            _player.Pause();
            PlayPauseButton.Content = "Play";
        }
        else
        {
            _player.Play();
            PlayPauseButton.Content = "Pause";
        }
    }

    private void SignOut_Click(object sender, RoutedEventArgs e)
    {
        _player.Stop();
        _ = StopRealtimePlaybackAsync();
        _accessToken = null;
        _userId = null;
        _currentTrack = null;
        _tracks.Clear();
        _visibleTracks.Clear();
        PasswordBox.Clear();
        LibraryPanel.Visibility = Visibility.Collapsed;
        AuthPanel.Visibility = Visibility.Visible;
        SetAuthStatus("Signed out.");
    }
}

public sealed class TrackItem
{
    [JsonPropertyName("id")] public string Id { get; set; } = "";
    [JsonPropertyName("title")] public string Title { get; set; } = "";
    [JsonPropertyName("artist")] public string? Artist { get; set; }
    [JsonPropertyName("album")] public string? Album { get; set; }
    [JsonPropertyName("storage_path")] public string StoragePath { get; set; } = "";
    [JsonPropertyName("cover_url")] public string? CoverUrl { get; set; }
    public string ArtistLine => string.Join(" · ", new[] { Artist, Album }.Where(x => !string.IsNullOrWhiteSpace(x)));
    public BitmapImage? CoverImage { get; private set; }
    public void LoadCover()
    {
        if (string.IsNullOrWhiteSpace(CoverUrl)) return;
        try
        {
            var image = new BitmapImage();
            image.BeginInit();
            image.UriSource = new Uri(CoverUrl);
            image.CacheOption = BitmapCacheOption.OnLoad;
            image.EndInit();
            CoverImage = image;
        }
        catch { CoverImage = null; }
    }
}
public sealed class PlaylistItem
{
    [JsonPropertyName("id")] public string Id { get; set; } = "";
    [JsonPropertyName("name")] public string Name { get; set; } = "";
    public override string ToString() => Name;
}
public sealed class PlaylistTrack
{
    [JsonPropertyName("track_id")] public string TrackId { get; set; } = "";
}
