-- SPINDLE starter schema. Run in the Supabase SQL editor.
create table if not exists public.tracks (
 id uuid primary key default gen_random_uuid(),
 user_id uuid not null references auth.users(id) on delete cascade,
 title text not null, artist text not null default 'Unknown artist',
 album text, storage_path text not null, file_type text,
 duration_seconds integer, created_at timestamptz not null default now()
);
alter table public.tracks enable row level security;
create policy "Users can view own tracks" on public.tracks for select to authenticated using (auth.uid()=user_id);
create policy "Users can add own tracks" on public.tracks for insert to authenticated with check (auth.uid()=user_id);
create policy "Users can update own tracks" on public.tracks for update to authenticated using (auth.uid()=user_id) with check (auth.uid()=user_id);
create policy "Users can delete own tracks" on public.tracks for delete to authenticated using (auth.uid()=user_id);
-- Create a PRIVATE bucket named music. User paths must begin with their auth UUID.
create policy "Users can upload own music" on storage.objects for insert to authenticated with check (bucket_id='music' and (storage.foldername(name))[1]=auth.uid()::text);
create policy "Users can read own music" on storage.objects for select to authenticated using (bucket_id='music' and (storage.foldername(name))[1]=auth.uid()::text);
create policy "Users can update own music" on storage.objects for update to authenticated using (bucket_id='music' and (storage.foldername(name))[1]=auth.uid()::text) with check (bucket_id='music' and (storage.foldername(name))[1]=auth.uid()::text);
create policy "Users can delete own music" on storage.objects for delete to authenticated using (bucket_id='music' and (storage.foldername(name))[1]=auth.uid()::text);
