using System.Collections.ObjectModel;
using System.Net.Http;
using System.Net.Http.Headers;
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
        Closed += (_, _) => _player.Close();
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
            AuthPanel.Visibility = Visibility.Collapsed;
            LibraryPanel.Visibility = Visibility.Visible;
            await LoadLibraryAsync();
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
        _accessToken = null;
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
