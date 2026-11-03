-- Nyx Auth bridge support: one-time recovery codes and bounded rate-limit metadata.
begin;

create table if not exists public.account_recovery_credentials (
  user_id uuid primary key references public.profiles(id) on delete cascade,
  code_hash text not null unique,
  created_at timestamptz not null default now(),
  used_at timestamptz,
  attempt_count integer not null default 0 check (attempt_count >= 0)
);
alter table public.account_recovery_credentials enable row level security;
revoke all on public.account_recovery_credentials from public, anon, authenticated;
grant all on public.account_recovery_credentials to service_role;

create table if not exists public.auth_rate_limits (
  key_hash text primary key,
  attempt_count integer not null default 0 check (attempt_count >= 0),
  window_started_at timestamptz not null,
  blocked_until timestamptz,
  updated_at timestamptz not null default now()
);
alter table public.auth_rate_limits enable row level security;
revoke all on public.auth_rate_limits from public, anon, authenticated;
grant all on public.auth_rate_limits to service_role;
create index if not exists auth_rate_limits_updated on public.auth_rate_limits(updated_at);

grant usage on schema private to service_role;

commit;
