alter table public.tracks
  add column if not exists cover_url text,
  add column if not exists musicbrainz_recording_id text,
  add column if not exists musicbrainz_release_id text,
  add column if not exists identified_at timestamptz;

