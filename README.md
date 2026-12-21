# SPINDLE

**Your music. Your library. Every device.**

SPINDLE is a private, cross-device music library for organising and listening to your own audio collection. It brings a browser-based player together with native Android and Windows apps, using one shared cloud library.

[**Open the repository**](https://github.com/LazyCodez/SPINDLE) · [**View build workflows**](https://github.com/LazyCodez/SPINDLE/actions)

---

## Overview

SPINDLE is built around a simple idea: keep your personal music collection in one place and make it accessible across your devices.

- **Web** — upload and manage your collection, organise playlists, identify missing metadata and listen in your browser.
- **Android** — browse the shared library, play music and save tracks for offline listening.
- **Windows** — use a native desktop player connected to the same cloud library.

All three clients use the same Supabase backend and signed-in account.

## Features

### Shared music library
- Email and password account creation and sign-in.
- Personal cloud music library shared between supported clients.
- Track search and library browsing.
- Private audio storage with authenticated access.
- Per-user access controls enforced by Supabase Row Level Security.

### Web player
- Upload audio to your private library.
- Play music in the browser with playback, seeking and volume controls.
- Create playlists, browse playlist contents and manage playlists.
- Search your library.
- Metadata recognition and artwork discovery for supported tracks.
- Sync track metadata and artwork to the shared library.

### Android app
- Native Kotlin and Jetpack Compose interface.
- Sign in to the same SPINDLE account and access the shared library.
- Browse and search tracks, artists and albums.
- View synced track metadata and album artwork.
- Stream tracks from the private cloud library.
- Save tracks to private on-device storage for offline playback.
- Browse and filter playlists.

### Windows desktop app
- Native Windows desktop app built with WPF and .NET 8.
- Email and password sign-in and account creation.
- Access the shared cloud music library.
- Search by track, artist or album.
- Filter the library by playlist.
- Display available album artwork.
- Stream tracks using signed URLs from private storage.
- Refresh the library and sign out.

> **Feature note:** Uploading, metadata recognition and artwork discovery currently take place in the web player. Android and Windows use the resulting shared library data. Offline downloads are currently an Android feature.

## Project structure

```text
SPINDLE/
├── .github/
│   └── workflows/
│       ├── android-apk.yml       # Android APK build
│       ├── pages.yml             # Web deployment
│       └── windows-desktop.yml   # Windows app build
├── android/                      # Kotlin / Jetpack Compose app
├── supabase/
│   └── migrations/               # Database migrations
├── web/                          # Browser-based music player
└── windows/                      # WPF / .NET Windows app
```

## Getting started

### 1. Backend

SPINDLE uses Supabase for authentication, database access, private audio storage and cross-device library data.

To run your own instance:

1. Create a Supabase project.
2. Configure the database schema and policies using the migrations in `supabase/migrations/`.
3. Enable email authentication in Supabase.
4. Configure the project URL and **public publishable/anon key** in each client using its relevant configuration.
5. Confirm that the storage buckets and Row Level Security policies required by the migrations are active.

Only use a public client key in browser and mobile/desktop client configuration. **Never put a Supabase service-role key or secret key in the repository or a client app.**

### 2. Web player

The web client is in `web/` and is deployed using GitHub Pages.

1. Configure `web/config.js` with your Supabase project URL and public client key.
2. In the repository, open **Settings → Pages** and select **GitHub Actions** as the build and deployment source.
3. Push your changes to `main`, or run the Pages workflow manually.
4. Open the GitHub Pages URL and sign in.

### 3. Android

Requirements:
- Android Studio.
- JDK 17.
- Android SDK supported by the project.

Open the `android/` directory in Android Studio and allow Gradle to sync. Configure the Supabase project settings using the supplied example configuration where applicable, then run the app on an Android device or emulator.

To build from the command line:

```bash
cd android
gradle assembleDebug
```

The debug APK is generated at:

```text
android/app/build/outputs/apk/debug/app-debug.apk
```

GitHub Actions also builds the APK and uploads an artifact named `spindle-debug-apk`.

### 4. Windows

Requirements:
- Windows 10 or Windows 11, 64-bit.
- .NET 8 SDK (for building from source).

Build a self-contained Windows release from the repository root:

```powershell
dotnet publish windows/SPINDLE.Windows.csproj -c Release -r win-x64 --self-contained true -p:PublishSingleFile=true -p:IncludeNativeLibrariesForSelfExtract=true -o publish
```

The published application is placed in the `publish/` directory. Run `SPINDLE.exe`.

#### Download a Windows build from GitHub

1. Open the [GitHub Actions page](https://github.com/LazyCodez/SPINDLE/actions).
2. Select the latest successful **Build SPINDLE Windows app** run.
3. Scroll to **Artifacts** and download `spindle-windows-x64`.
4. Extract the downloaded ZIP.
5. Run `SPINDLE.exe`.

The Windows workflow builds a self-contained x64 release, so the .NET runtime does not need to be installed separately on the target PC.

## Automated builds and deployment

GitHub Actions handles the project's routine builds:

| Workflow | Trigger | Output |
|---|---|---|
| Build SPINDLE Android APK | Changes under `android/` or manual run | `spindle-debug-apk` |
| Build SPINDLE Windows app | Changes under `windows/` or manual run | `spindle-windows-x64` |
| Deploy SPINDLE web player | Web changes / configured Pages workflow | GitHub Pages site |

Open [Actions](https://github.com/LazyCodez/SPINDLE/actions) to view build logs, check whether a run passed, or download its artifacts.

## Privacy and security

SPINDLE is designed for a personal, account-based music library.

- Authentication is handled by Supabase.
- Private audio is accessed through authenticated requests and signed URLs.
- Database access is protected by Row Level Security policies.
- Client applications should contain only public Supabase client credentials.
- Do not commit passwords, access tokens, service-role keys or other secrets.

Use SPINDLE only for audio that you own or have permission to store and play.

## Technology

| Component | Technology |
|---|---|
| Web | HTML, CSS and JavaScript |
| Android | Kotlin, Jetpack Compose and Gradle |
| Windows | C#, WPF and .NET 8 |
| Backend | Supabase |
| Hosting and automation | GitHub Pages and GitHub Actions |

## Project status

SPINDLE is actively being developed. Features and platform support may change as the web, Android and Windows clients continue to evolve.

For bugs or feature requests, open an [issue on GitHub](https://github.com/LazyCodez/SPINDLE/issues).

---

<p align="center">
  <strong>SPINDLE</strong><br>
  Your collection, connected.
</p>
