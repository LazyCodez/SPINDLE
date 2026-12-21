# SPINDLE

A private, cross-device music library for your own audio collection.

- `web/`: static web player deployed with GitHub Pages.
- `android/`: native Kotlin/Jetpack Compose starter.
- `supabase/migrations/`: versioned database migrations.

## Web setup

The web app is configured to use the SPINDLE Supabase project through `web/config.js`. It uses the public publishable key, which is intended for browser use. Never put a Supabase service-role or secret key in client code.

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

## Still to build

The Android project is currently a UI starter, not a finished app. Android authentication, cloud sync, background playback and offline downloads still need implementation. Offline downloads are not currently provided by the web app.
