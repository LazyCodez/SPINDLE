# SPINDLE

A private, cross-device music library for your own audio collection.

- `web/`: static web player deployed with GitHub Pages.
- `android/`: native Kotlin/Jetpack Compose starter.
- `supabase/schema.sql`: database and private-storage policies.

## Setup
1. Create a Supabase project and run `supabase/schema.sql` in its SQL Editor.
2. Create a **private** Storage bucket named `music`.
3. Add the project URL and public anon/publishable key to `web/config.js`.
4. Enable Email authentication in Supabase.
5. In GitHub, open Settings → Pages and select GitHub Actions as the build source.
6. Visit the Pages URL and create an account.

The web starter supports email authentication, audio uploads, track listing and browser playback. Android is currently a UI starter, not a finished APK. Android authentication, cloud sync, background playback and offline downloads still need implementation.

Only upload audio you own or are permitted to store and stream. Never expose a Supabase service-role key in client code.
