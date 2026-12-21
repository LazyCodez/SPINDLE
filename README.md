# SPINDLE

A private, cross-device music library for your own audio collection.

- `web/`: static web player deployed with GitHub Pages.
- `android/`: native Kotlin/Jetpack Compose Android app.
- `windows/`: native Windows desktop app built with WPF and .NET 8.
- `supabase/migrations/`: versioned database migrations.

## Windows desktop app

The Windows app is a native WPF application. It connects directly to the same SPINDLE Supabase project using the public publishable key and the signed-in user's session.

Current Windows features:
- Email/password sign-in and account creation.
- Shared cloud music library.
- Search by track, artist or album.
- Playlist filtering.
- Album artwork display when a cover URL is available.
- Audio playback using signed URLs from the private music bucket.
- Manual library refresh and sign out.

To build locally on Windows with the .NET 8 SDK:

```powershell
dotnet publish windows/SPINDLE.Windows.csproj -c Release -r win-x64 --self-contained true -o publish
```

GitHub Actions also builds the app automatically when files in `windows/` change. Open the **Build SPINDLE Windows app** workflow and download the `spindle-windows-x64` artifact. Extract the ZIP and run `SPINDLE.exe`.

## Web setup

The web app is configured to use the SPINDLE Supabase project through `web/config.js`. It uses the public publishable key, which is intended for client use. Never put a service-role key or secret key in client code.

1. Enable Email authentication in Supabase.
2. In GitHub, open Settings → Pages and select GitHub Actions as the build source.
3. Visit the Pages URL and create an account.
4. Upload audio files you own or are permitted to store and stream.
5. Create playlists and add tracks from your library.

## Current web features

- Email/password sign-up, login and logout.
- Private cloud audio uploads.
- Personal track library with search.
- Browser playback with previous/next, seek and volume.
- Playlist creation, playlist views, adding tracks and deleting playlists.
- Per-user access enforced by Supabase Row Level Security.

## Notes

- The Windows and Android apps currently play tracks already uploaded to the shared cloud library. Uploading, metadata recognition and artwork discovery remain in the web player.
- Offline downloads are not currently provided.
