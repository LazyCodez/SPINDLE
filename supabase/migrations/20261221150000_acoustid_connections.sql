-- Store AcoustID user keys server-side only.
-- No anon/authenticated grants or policies: only the Edge Function service role can access this table.
create table if not exists public.acoustid_connections (
  user_id uuid primary key references auth.users(id) on delete cascade,
  user_key text not null,
  state text not null default 'pending'
    check (state in ('pending', 'approved')),
  expires_at timestamptz,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);

alter table public.acoustid_connections enable row level security;

revoke all on table public.acoustid_connections from anon, authenticated;
grant all on table public.acoustid_connections to service_role;
