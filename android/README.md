# SPINDLE for Android

Native Android app built with Kotlin and Jetpack Compose.

## Current status

- Dark SPINDLE sign-in screen.
- Supabase email/password sign-in.
- Supabase account creation.
- Sign out.
- Restores an existing Supabase login session when the app opens.

The app uses the same Supabase project as the web player. It uses only the public publishable key; never add a service-role or secret key to this Android project.

## Build

Open this `android/` folder in Android Studio and allow Gradle to sync.

The GitHub Actions workflow also builds a debug APK when Android project files change. The APK is uploaded as an artifact named `spindle-debug-apk`.

## Still to build

- Cloud track library and search.
- Music playback and background playback.
- Playlists and realtime updates.
- Offline downloads.
