-- Keep a server-only crosswalk between Cloudflare D1 identities and Supabase Auth IDs.
-- This migration creates migration controls only; it does not import or modify user data.
begin;

create table if not exists public.nyx_legacy_id_map (
  entity_type text not null check (entity_type in (
    'user','conversation','message','group','group_message','media_asset',
    'report','story','parent_link','parental_live_session','location_share','nearby_presence'
  )),
  legacy_id text not null,
  supabase_id uuid not null,
  imported_at timestamptz not null default now(),
  import_run_id uuid,
  primary key (entity_type, legacy_id),
  unique (entity_type, supabase_id)
);
create index if not exists nyx_legacy_id_map_target_idx
  on public.nyx_legacy_id_map(entity_type, supabase_id);

create table if not exists public.nyx_import_runs (
  id uuid primary key default gen_random_uuid(),
  source_system text not null default 'cloudflare_d1',
  source_database_id text not null,
  source_snapshot_ref text not null default '',
  status text not null default 'planned' check (status in (
    'planned','snapshot_created','importing','verifying','completed','rolled_back','failed'
  )),
  source_counts jsonb not null default '{}'::jsonb check (jsonb_typeof(source_counts) = 'object'),
  imported_counts jsonb not null default '{}'::jsonb check (jsonb_typeof(imported_counts) = 'object'),
  validation_results jsonb not null default '{}'::jsonb check (jsonb_typeof(validation_results) = 'object'),
  notes text not null default '',
  initiated_by uuid references public.profiles(id) on delete set null,
  started_at timestamptz not null default now(),
  completed_at timestamptz
);
create index if not exists nyx_import_runs_status_time
  on public.nyx_import_runs(status, started_at desc);

alter table public.nyx_legacy_id_map enable row level security;
alter table public.nyx_import_runs enable row level security;
revoke all on public.nyx_legacy_id_map from public, anon, authenticated;
revoke all on public.nyx_import_runs from public, anon, authenticated;
grant all on public.nyx_legacy_id_map to service_role;
grant all on public.nyx_import_runs to service_role;
create policy nyx_legacy_id_map_service_only on public.nyx_legacy_id_map
  for all to service_role using (true) with check (true);
create policy nyx_import_runs_service_only on public.nyx_import_runs
  for all to service_role using (true) with check (true);

commit;
