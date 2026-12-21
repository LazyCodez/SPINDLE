# SPINDLE for Android

Native Android app built with Kotlin and Jetpack Compose.

## Features

- Supabase email/password sign-in and account creation.
- Shared cloud music library and track search.
- Album artwork synced from the SPINDLE web library, including embedded and online artwork saved to each track.
- Artist, album and track metadata synced from the shared database.
- Music playback using signed URLs from the private Supabase music bucket.
- Save tracks to private on-device storage for offline playback; saved tracks play locally when available.
- Playlist browsing and filtering.
- Manual library refresh and sign out.

Metadata recognition and artwork discovery currently run in the SPINDLE web player when tracks are uploaded or when **Identify missing** is used. The Android app displays the resulting synced metadata and artwork.

## Build

Open this `android/` folder in Android Studio and allow Gradle to sync.

GitHub Actions builds a debug APK whenever Android project files change. The APK is uploaded as an artifact named `spindle-debug-apk`.

The app uses the same Supabase project as the web player. It uses only the public publishable key; never add a service-role or secret key to this Android project.
