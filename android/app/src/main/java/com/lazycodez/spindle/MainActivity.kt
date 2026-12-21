package com.lazycodez.spindle

import android.graphics.BitmapFactory
import android.util.Base64
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Bundle
import android.content.Context
import java.io.File
import java.net.URL
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.withContext
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.border
import androidx.compose.ui.layout.ContentScale
import coil.compose.AsyncImage
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.realtime.Realtime
import io.github.jan.supabase.realtime.RealtimeChannel
import io.github.jan.supabase.realtime.realtime
import io.github.jan.supabase.realtime.channel
import kotlinx.serialization.json.JsonPrimitive
import io.github.jan.supabase.storage.Storage
import io.github.jan.supabase.storage.storage
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.Serializable
import kotlin.time.Duration.Companion.minutes

private val Background = Color(0xFF090B10)
private val Panel = Color(0xFF141A23)
private val Accent = Color(0xFFB8F36B)
private val Muted = Color(0xFF9AA5B4)

private val supabase = createSupabaseClient(
    supabaseUrl = BuildConfig.SUPABASE_URL,
    supabaseKey = BuildConfig.SUPABASE_PUBLISHABLE_KEY
) {
    install(Auth)
    install(Postgrest)
    install(Storage)
    install(Realtime)
}

@Serializable
private data class Track(
    val id: String,
    val title: String,
    val artist: String? = null,
    val album: String? = null,
    val storage_path: String,
    val file_type: String? = null,
    val cover_url: String? = null,
    val musicbrainz_recording_id: String? = null,
    val musicbrainz_release_id: String? = null
)

@Serializable
private data class Playlist(
    val id: String,
    val name: String
)

@Serializable
private data class PlaylistTrack(
    val track_id: String
)

@Serializable
private data class PhonePlaybackPresence(
    val device: String = "android",
    val track_id: String,
    val title: String,
    val artist: String? = null,
    val album: String? = null,
    val is_playing: Boolean,
    val updated_at: String
)

private var phonePlaybackChannel: RealtimeChannel? = null
private var phonePlaybackUserId: String? = null
private var phonePlaybackStatus by mutableStateOf("Playback sync: waiting")

private suspend fun publishPhonePlayback(track: Track?, playing: Boolean, scope: CoroutineScope) {
    val userId = supabase.auth.currentSessionOrNull()?.user?.id
    if (userId == null) {
        phonePlaybackStatus = "Playback sync: no signed-in session"
        android.util.Log.e("SPINDLE", "Playback presence skipped: no authenticated session")
        return
    }
    try {
        phonePlaybackStatus = "Playback sync: connecting to Supabase…"
        if (phonePlaybackChannel == null || phonePlaybackUserId != userId) {
            phonePlaybackChannel?.let { old ->
                try { supabase.realtime.removeChannel(old) } catch (_: Exception) { }
            }
            supabase.realtime.connect()
            val channel = supabase.channel("spindle:user:$userId") {
                isPrivate = true
                presence {
                    key = "android-$userId"
                }
            }
            phonePlaybackChannel = channel
            phonePlaybackUserId = userId

            channel.presenceChangeFlow().launchIn(scope)
            phonePlaybackStatus = "Playback sync: joining private channel…"
            // Never leave the UI stuck forever if Realtime does not acknowledge the join.
            withTimeout(20_000L) {
                channel.subscribe(blockUntilSubscribed = true)
            }
            phonePlaybackStatus = "Playback sync: connected"
            android.util.Log.i("SPINDLE", "Playback presence channel subscribed for authenticated user")
        }
        val channel = phonePlaybackChannel ?: run {
            phonePlaybackStatus = "Playback sync: channel unavailable"
            return
        }
        if (track == null) {
            channel.untrack()
            phonePlaybackStatus = "Playback sync: stopped sharing playback"
            android.util.Log.i("SPINDLE", "Playback presence untracked")
        } else {
            channel.track(
                kotlinx.serialization.json.buildJsonObject {
                    put("device", JsonPrimitive("android"))
                    put("track_id", JsonPrimitive(track.id))
                    put("title", JsonPrimitive(track.title))
                    track.artist?.let { put("artist", JsonPrimitive(it)) }
                    track.album?.let { put("album", JsonPrimitive(it)) }
                    put("is_playing", JsonPrimitive(playing))
                    put("updated_at", JsonPrimitive(java.time.Instant.now().toString()))
                }
            )
            phonePlaybackStatus = "Playback sync: shared “${track.title}”"
            android.util.Log.i("SPINDLE", "Playback presence tracked; playing=$playing")
        }
    } catch (e: Exception) {
        phonePlaybackChannel = null
        phonePlaybackUserId = null
        phonePlaybackStatus = if (e is kotlinx.coroutines.TimeoutCancellationException) {
            "Playback sync error: Supabase did not confirm the private-channel join within 20 seconds"
        } else {
            "Playback sync error: ${e.message ?: e::class.simpleName}"
        }
        android.util.Log.e("SPINDLE", "Cross-device playback presence failed", e)
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { SpindleApp() }
    }
}

@Composable
private fun SpindleApp() {
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var isSignUp by remember { mutableStateOf(false) }
    var isSignedIn by remember { mutableStateOf(false) }
    var isLoading by remember { mutableStateOf(false) }
    var isRefreshing by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("Sign in to access your SPINDLE account.") }
    var tracks by remember { mutableStateOf<List<Track>>(emptyList()) }
    var playlists by remember { mutableStateOf<List<Playlist>>(emptyList()) }
    var selectedPlaylist by remember { mutableStateOf<Playlist?>(null) }
    var visibleTrackIds by remember { mutableStateOf<Set<String>?>(null) }
    var currentTrack by remember { mutableStateOf<Track?>(null) }
    var isPlaying by remember { mutableStateOf(false) }
    var search by remember { mutableStateOf("") }
    var savedTrackIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var downloadingTrackIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var playbackQueue by remember { mutableStateOf<List<Track>>(emptyList()) }
    var sortMode by remember { mutableStateOf("Recently added") }
    var isFullPlayer by remember { mutableStateOf(false) }
    var playbackPosition by remember { mutableIntStateOf(0) }
    var playbackDuration by remember { mutableIntStateOf(0) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val mediaPlayer = remember { MediaPlayer() }

    DisposableEffect(Unit) {
        onDispose {
            try { mediaPlayer.stop() } catch (_: Exception) { }
            mediaPlayer.release()
        }
    }

    suspend fun loadLibrary() {
        isRefreshing = true
        message = "Loading your music…"
        try {
            tracks = supabase.from("tracks").select().decodeList<Track>()
            playlists = supabase.from("playlists").select().decodeList<Playlist>()
            selectedPlaylist = null
            visibleTrackIds = null
            message = if (tracks.isEmpty()) {
                "Your library is empty. Upload music on the SPINDLE website first."
            } else {
                "${tracks.size} tracks in your library"
            }
        } catch (e: Exception) {
            message = e.message ?: "Couldn't load your library. Pull to refresh or try again."
        } finally {
            isRefreshing = false
        }
    }

    suspend fun playTrack(track: Track, queue: List<Track>) {
        try {
            message = "Preparing ${track.title}…"
            val localFile = offlineTrackFile(context, track)
            val source = if (localFile.exists() && localFile.length() > 0) localFile.absolutePath
                else supabase.storage.from("music").createSignedUrl(track.storage_path, 60.minutes)
            playbackQueue = queue
            mediaPlayer.reset()
            mediaPlayer.setAudioAttributes(AudioAttributes.Builder()
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .setUsage(AudioAttributes.USAGE_MEDIA).build())
            mediaPlayer.setDataSource(source)
            mediaPlayer.setOnPreparedListener { player ->
                player.start()
                currentTrack = track
                isPlaying = true
                playbackPosition = 0
                playbackDuration = player.duration.coerceAtLeast(0)
                message = "Now playing"
                scope.launch { publishPhonePlayback(track, true, scope) }
            }
            mediaPlayer.setOnCompletionListener {
                val next = queue.getOrNull(queue.indexOfFirst { it.id == track.id } + 1)
                if (next != null) scope.launch { playTrack(next, queue) }
                else { isPlaying = false; playbackPosition = playbackDuration; scope.launch { publishPhonePlayback(track, false, scope) } }
            }
            mediaPlayer.setOnErrorListener { _, _, _ ->
                isPlaying = false
                message = "Couldn't play this track. Try refreshing your library."
                true
            }
            mediaPlayer.prepareAsync()
        } catch (e: Exception) {
            isPlaying = false
            message = e.message ?: "Couldn't play this track."
        }
    }

    fun playAdjacent(offset: Int) {
        val index = playbackQueue.indexOfFirst { it.id == currentTrack?.id }
        playbackQueue.getOrNull(index + offset)?.let { next ->
            scope.launch { playTrack(next, playbackQueue) }
        }
    }

    LaunchedEffect(isPlaying, currentTrack) {
        while (isPlaying && currentTrack != null) {
            try {
                if (mediaPlayer.isPlaying) {
                    playbackPosition = mediaPlayer.currentPosition.coerceAtLeast(0)
                    playbackDuration = mediaPlayer.duration.coerceAtLeast(0)
                }
            } catch (_: Exception) { }
            kotlinx.coroutines.delay(500)
        }
    }

    LaunchedEffect(Unit) {
        savedTrackIds = withContext(Dispatchers.IO) {
            offlineDirectory(context).listFiles()?.mapNotNull { it.nameWithoutExtension }?.toSet() ?: emptySet()
        }
        try {
            isSignedIn = supabase.auth.currentSessionOrNull() != null
            if (isSignedIn) loadLibrary()
        } catch (_: Exception) {
            isSignedIn = false
        }
    }

    MaterialTheme(
        colorScheme = darkColorScheme(
            background = Background,
            surface = Panel,
            primary = Accent,
            onPrimary = Color(0xFF10150B)
        )
    ) {
        Surface(Modifier.fillMaxSize(), color = Background) {
            if (!isSignedIn) {
                Column(
                    Modifier.fillMaxSize().padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp)
                ) {
                    BrandHeader()
                    Spacer(Modifier.height(22.dp))
                    Text(
                        if (isSignUp) "Create your\nSPINDLE account." else "Your sound,\nyour rules.",
                        fontSize = 36.sp,
                        lineHeight = 41.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        if (isSignUp) "Create an account to use the same library across your devices."
                        else "Sign in with the same account you use on the SPINDLE website.",
                        color = Muted
                    )
                    OutlinedTextField(
                        value = email,
                        onValueChange = { email = it },
                        label = { Text("Email") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email)
                    )
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("Password") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
                    )
                    Button(
                        onClick = {
                            if (email.isBlank() || password.isBlank()) {
                                message = "Enter your email and password first."
                            } else {
                                scope.launch {
                                    isLoading = true
                                    message = if (isSignUp) "Creating your account…" else "Signing in…"
                                    try {
                                        if (isSignUp) {
                                            supabase.auth.signUpWith(Email) {
                                                this.email = email.trim()
                                                this.password = password
                                            }
                                        } else {
                                            supabase.auth.signInWith(Email) {
                                                this.email = email.trim()
                                                this.password = password
                                            }
                                        }
                                        isSignedIn = supabase.auth.currentSessionOrNull() != null
                                        if (isSignedIn) {
                                            loadLibrary()
                                        } else {
                                            message = "Check your email for a confirmation link, then sign in."
                                        }
                                    } catch (e: Exception) {
                                        message = e.message ?: "Something went wrong. Please try again."
                                    } finally {
                                        isLoading = false
                                    }
                                }
                            }
                        },
                        enabled = !isLoading,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (isLoading) "Please wait…" else if (isSignUp) "Create account" else "Sign in")
                    }
                    TextButton(
                        onClick = { isSignUp = !isSignUp },
                        modifier = Modifier.align(Alignment.CenterHorizontally)
                    ) {
                        Text(if (isSignUp) "Already have an account? Sign in" else "New to SPINDLE? Create an account")
                    }
                    Text(message, color = Muted, fontSize = 12.sp)
                }
            } else {
                Column(
                    Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 16.dp)
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        BrandHeader()
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = { scope.launch { loadLibrary() } },
                                enabled = !isRefreshing
                            ) {
                                Icon(Icons.Default.Refresh, "Refresh library", tint = Accent)
                            }
                            TextButton(onClick = {
                                scope.launch {
                                    try {
                                        mediaPlayer.reset()
                                        supabase.auth.signOut()
                                        tracks = emptyList()
                                        playlists = emptyList()
                                        isSignedIn = false
                                        currentTrack = null
                                        isPlaying = false
                                    } catch (e: Exception) {
                                        message = e.message ?: "Couldn't sign out."
                                    }
                                }
                            }) { Text("Sign out") }
                        }
                    }
                    Spacer(Modifier.height(20.dp))
                    Text("Your library", fontSize = 32.sp, fontWeight = FontWeight.Bold)
                    Text(message, color = Muted, fontSize = 12.sp)
                    Text(phonePlaybackStatus, color = Accent, fontSize = 11.sp)
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = search,
                        onValueChange = { search = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        placeholder = { Text("Search tracks or artists") }
                    )
                    if (playlists.isNotEmpty()) {
                        Spacer(Modifier.height(12.dp))
                        Text("PLAYLISTS", color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilterChip(
                                selected = selectedPlaylist == null,
                                onClick = { selectedPlaylist = null; visibleTrackIds = null },
                                label = { Text("All tracks") }
                            )
                            playlists.take(3).forEach { playlist ->
                                FilterChip(
                                    selected = selectedPlaylist?.id == playlist.id,
                                    onClick = {
                                        scope.launch {
                                            selectedPlaylist = playlist
                                            isRefreshing = true
                                            try {
                                                val links = supabase.from("playlist_tracks").select {
                                                    filter { eq("playlist_id", playlist.id) }
                                                }.decodeList<PlaylistTrack>()
                                                visibleTrackIds = links.map { it.track_id }.toSet()
                                                message = "${playlist.name} · ${links.size} tracks"
                                            } catch (e: Exception) {
                                                message = e.message ?: "Couldn't load this playlist."
                                            } finally {
                                                isRefreshing = false
                                            }
                                        }
                                    },
                                    label = { Text(playlist.name, maxLines = 1) }
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    val filteredTracks = tracks.filter { track ->
                        (visibleTrackIds == null || track.id in visibleTrackIds!!) &&
                            "${track.title} ${track.artist.orEmpty()} ${track.album.orEmpty()}"
                                .contains(search, ignoreCase = true)
                    }
                    val visibleTracks = when (sortMode) {
                        "Artist" -> filteredTracks.sortedWith(
                            compareBy<Track> { it.artist.orEmpty().lowercase() }
                                .thenBy { it.album.orEmpty().lowercase() }
                                .thenBy { it.title.lowercase() }
                        )
                        "Album" -> filteredTracks.sortedWith(
                            compareBy<Track> { it.album.orEmpty().lowercase() }
                                .thenBy { it.artist.orEmpty().lowercase() }
                                .thenBy { it.title.lowercase() }
                        )
                        else -> filteredTracks
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("SORT", color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        listOf("Recently added", "Artist", "Album").forEach { mode ->
                            FilterChip(selected = sortMode == mode, onClick = { sortMode = mode }, label = { Text(mode, fontSize = 10.sp) })
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    if (isRefreshing && tracks.isEmpty()) {
                        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = Accent)
                        }
                    } else if (visibleTracks.isEmpty()) {
                        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(Icons.Default.MusicNote, null, tint = Accent, modifier = Modifier.size(48.dp))
                                Spacer(Modifier.height(12.dp))
                                Text(if (tracks.isEmpty()) "No music uploaded yet" else "No tracks found")
                                Text(
                                    if (tracks.isEmpty()) "Upload audio on the SPINDLE website and refresh here."
                                    else "Try a different search or playlist.",
                                    color = Muted,
                                    fontSize = 12.sp
                                )
                            }
                        }
                    } else {
                        LazyColumn(
                            Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(bottom = 12.dp)
                        ) {
                            items(visibleTracks, key = { it.id }) { track ->
                                TrackRow(
                                    track = track,
                                    isDownloaded = track.id in savedTrackIds,
                                    isDownloading = track.id in downloadingTrackIds,
                                    onDownload = {
                                        if (track.id !in savedTrackIds && track.id !in downloadingTrackIds) {
                                            downloadingTrackIds = downloadingTrackIds + track.id
                                            scope.launch {
                                                try {
                                                    message = "Saving ${track.title} for offline playback…"
                                                    val signedUrl = supabase.storage.from("music")
                                                        .createSignedUrl(track.storage_path, 60.minutes)
                                                    withContext(Dispatchers.IO) {
                                                        val target = offlineTrackFile(context, track)
                                                        target.parentFile?.mkdirs()
                                                        URL(signedUrl).openStream().use { input ->
                                                            target.outputStream().use { output -> input.copyTo(output) }
                                                        }
                                                    }
                                                    savedTrackIds = savedTrackIds + track.id
                                                    message = "Saved ${track.title} for offline playback"
                                                } catch (e: Exception) {
                                                    message = e.message ?: "Couldn't save this track. Check your connection and try again."
                                                } finally {
                                                    downloadingTrackIds = downloadingTrackIds - track.id
                                                }
                                            }
                                        }
                                    },
                                    isCurrent = currentTrack?.id == track.id,
                                    isPlaying = isPlaying && currentTrack?.id == track.id,
                                    onClick = { scope.launch { playTrack(track, visibleTracks) } }
                                )
                            }
                        }
                    }
                    currentTrack?.let { track ->
                        val queueIndex = playbackQueue.indexOfFirst { it.id == track.id }
                        val nextTrack = playbackQueue.getOrNull(queueIndex + 1)
                        Surface(color = Panel, shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth().clickable { isFullPlayer = true }) {
                            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    AlbumArtwork(track.cover_url, Modifier.size(44.dp))
                                    Spacer(Modifier.width(10.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(track.title, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                        Text("Next: ${nextTrack?.title ?: "End of queue"}", color = Muted, fontSize = 10.sp, maxLines = 1)
                                    }
                                    IconButton(onClick = { playAdjacent(-1) }, enabled = queueIndex > 0) {
                                        Icon(Icons.Default.SkipPrevious, "Previous", tint = Muted)
                                    }
                                    IconButton(onClick = {
                                        if (mediaPlayer.isPlaying) { mediaPlayer.pause(); isPlaying = false; currentTrack?.let { t -> scope.launch { publishPhonePlayback(t, false, scope) } } }
                                        else { try { mediaPlayer.start(); isPlaying = true; currentTrack?.let { t -> scope.launch { publishPhonePlayback(t, true, scope) } } } catch (_: Exception) { } }
                                    }) {
                                        Icon(if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, "Play or pause", tint = Accent)
                                    }
                                    IconButton(onClick = { playAdjacent(1) }, enabled = nextTrack != null) {
                                        Icon(Icons.Default.SkipNext, "Next", tint = Accent)
                                    }
                                }
                                LinearProgressIndicator(
                                    progress = { if (playbackDuration > 0) (playbackPosition.toFloat() / playbackDuration).coerceIn(0f, 1f) else 0f },
                                    modifier = Modifier.fillMaxWidth().height(3.dp),
                                    color = Accent, trackColor = Color(0xFF39424E)
                                )
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(formatTime(playbackPosition), color = Muted, fontSize = 9.sp)
                                    Text(formatTime(playbackDuration), color = Muted, fontSize = 9.sp)
                                }
                            }
                        }
                    }
                    if (isFullPlayer && currentTrack != null) {
                        Dialog(onDismissRequest = { isFullPlayer = false },
                            properties = DialogProperties(usePlatformDefaultWidth = false)) {
                            val track = currentTrack!!
                            val queueIndex = playbackQueue.indexOfFirst { it.id == track.id }
                            val nextTrack = playbackQueue.getOrNull(queueIndex + 1)
                            Surface(Modifier.fillMaxSize(), color = Background) {
                                Column(Modifier.fillMaxSize()
                                    .background(Brush.verticalGradient(listOf(Color(0xFF26383B), Background)))
                                    .padding(horizontal = 24.dp, vertical = 24.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        TextButton(onClick = { isFullPlayer = false }) { Text("DONE", color = Accent) }
                                        Text("NOW PLAYING", color = Muted, fontSize = 11.sp)
                                        Text("SPINDLE", color = Accent, fontWeight = FontWeight.Bold)
                                    }
                                    Spacer(Modifier.weight(0.5f))
                                    AlbumArtwork(track.cover_url, Modifier.fillMaxWidth().aspectRatio(1f))
                                    Spacer(Modifier.height(26.dp))
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Text(track.album ?: "SPINDLE LIBRARY", color = Muted, fontSize = 11.sp)
                                            Text(track.title, fontSize = 24.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                            Text(track.artist ?: "Unknown artist", color = Muted)
                                        }
                                        Icon(Icons.Default.MusicNote, "Track", tint = Accent)
                                    }
                                    Spacer(Modifier.height(18.dp))
                                    Slider(value = if (playbackDuration > 0) playbackPosition.toFloat().coerceIn(0f, playbackDuration.toFloat()) else 0f,
                                        onValueChange = { playbackPosition = it.toInt() },
                                        onValueChangeFinished = { try { mediaPlayer.seekTo(playbackPosition) } catch (_: Exception) { } },
                                        valueRange = 0f..playbackDuration.coerceAtLeast(1).toFloat(),
                                        colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent))
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text(formatTime(playbackPosition), color = Muted, fontSize = 11.sp)
                                        Text(formatTime(playbackDuration), color = Muted, fontSize = 11.sp)
                                    }
                                    Spacer(Modifier.height(12.dp))
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly,
                                        verticalAlignment = Alignment.CenterVertically) {
                                        IconButton(onClick = { playAdjacent(-1) }, enabled = queueIndex > 0) {
                                            Icon(Icons.Default.SkipPrevious, "Previous track", tint = Color.White, modifier = Modifier.size(38.dp))
                                        }
                                        IconButton(onClick = {
                                            if (mediaPlayer.isPlaying) { mediaPlayer.pause(); isPlaying = false; currentTrack?.let { t -> scope.launch { publishPhonePlayback(t, false, scope) } } }
                                            else { try { mediaPlayer.start(); isPlaying = true; currentTrack?.let { t -> scope.launch { publishPhonePlayback(t, true, scope) } } } catch (_: Exception) { } }
                                        }, modifier = Modifier.size(68.dp)) {
                                            Icon(if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                                "Play or pause", tint = Color.White, modifier = Modifier.size(48.dp))
                                        }
                                        IconButton(onClick = { playAdjacent(1) }, enabled = nextTrack != null) {
                                            Icon(Icons.Default.SkipNext, "Next track", tint = Color.White, modifier = Modifier.size(38.dp))
                                        }
                                    }
                                    Spacer(Modifier.height(18.dp))
                                    Surface(color = Color.White.copy(alpha = 0.08f), shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier.fillMaxWidth()) {
                                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                            AlbumArtwork(nextTrack?.cover_url, Modifier.size(42.dp))
                                            Spacer(Modifier.width(10.dp))
                                            Column(Modifier.weight(1f)) {
                                                Text("UP NEXT", color = Muted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                                Text(nextTrack?.title ?: "End of queue", fontWeight = FontWeight.SemiBold, maxLines = 1)
                                                Text(nextTrack?.artist ?: "No more tracks", color = Muted, fontSize = 11.sp, maxLines = 1)
                                            }
                                        }
                                    }
                                    Spacer(Modifier.weight(0.5f))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun formatTime(milliseconds: Int): String {
    val seconds = milliseconds.coerceAtLeast(0) / 1000
    return "%d:%02d".format(seconds / 60, seconds % 60)
}

private fun offlineDirectory(context: Context): File = File(context.filesDir, "offline_music")

private fun offlineTrackFile(context: Context, track: Track): File {
    val rawExtension = track.storage_path.substringAfterLast('.', "audio").substringBefore('?')
    val extension = rawExtension.filter { it.isLetterOrDigit() }.take(8).ifBlank { "audio" }
    return File(offlineDirectory(context), "${track.id}.$extension")
}

@Composable
private fun BrandHeader() {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Surface(color = Accent, shape = RoundedCornerShape(11.dp)) {
            Icon(
                Icons.Default.MusicNote,
                contentDescription = null,
                tint = Color(0xFF10150B),
                modifier = Modifier.padding(9.dp).size(22.dp)
            )
        }
        Spacer(Modifier.width(10.dp))
        Text("SPINDLE", fontSize = 22.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun TrackRow(
    track: Track,
    isDownloaded: Boolean,
    isDownloading: Boolean,
    onDownload: () -> Unit,
    isCurrent: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit
) {
    Surface(
        color = if (isCurrent) Color(0xFF202B1B) else Panel,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)
    ) {
        Row(
            Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier.size(52.dp).background(Color(0xFF242D39), RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center
            ) {
                AlbumArtwork(track.cover_url, Modifier.fillMaxSize())
                if (isPlaying) {
                    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)), contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.Pause, contentDescription = "Playing", tint = Color.White)
                    }
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(track.title, fontWeight = FontWeight.SemiBold, maxLines = 1)
                Text(
                    listOfNotNull(track.artist, track.album).joinToString(" · ").ifBlank { "Unknown artist" },
                    color = Muted,
                    fontSize = 12.sp,
                    maxLines = 1
                )
            }
            IconButton(onClick = onDownload, enabled = !isDownloading && !isDownloaded) {
                when {
                    isDownloading -> CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Accent)
                    isDownloaded -> Icon(Icons.Default.CheckCircle, contentDescription = "Saved offline", tint = Accent)
                    else -> Icon(Icons.Default.Download, contentDescription = "Save for offline", tint = Muted)
                }
            }
            Icon(Icons.Default.PlayArrow, contentDescription = "Play", tint = Accent)
        }
    }
}


@Composable
private fun AlbumArtwork(url: String?, modifier: Modifier = Modifier) {
    val artworkModifier = modifier
        .background(Color(0xFF242D39), RoundedCornerShape(10.dp))
        .border(1.dp, Color.White.copy(alpha = 0.06f), RoundedCornerShape(10.dp))

    // SPINDLE's web uploader can store embedded album art as a data:image/...;base64 URL.
    // Coil's network loader is intended for remote URLs, so decode data URLs natively.
    val embeddedBitmap = remember(url) {
        if (url.isNullOrBlank() || !url.startsWith("data:", ignoreCase = true)) {
            null
        } else {
            try {
                val comma = url.indexOf(',')
                if (comma < 0) null else {
                    val metadata = url.substring(0, comma)
                    val payload = url.substring(comma + 1)
                    val bytes = if (metadata.contains(";base64", ignoreCase = true)) {
                        Base64.decode(payload, Base64.DEFAULT)
                    } else {
                        android.net.Uri.decode(payload).toByteArray(Charsets.ISO_8859_1)
                    }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                }
            } catch (_: Exception) {
                null
            }
        }
    }

    when {
        embeddedBitmap != null -> Image(
            bitmap = embeddedBitmap,
            contentDescription = "Album artwork",
            modifier = artworkModifier,
            contentScale = ContentScale.Crop
        )
        !url.isNullOrBlank() && url.startsWith("http", ignoreCase = true) -> AsyncImage(
            model = url,
            contentDescription = "Album artwork",
            modifier = artworkModifier,
            contentScale = ContentScale.Crop
        )
        else -> Box(
            artworkModifier,
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Default.MusicNote, contentDescription = "No album artwork", tint = Accent)
        }
    }
}
