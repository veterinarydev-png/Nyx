-- Nyx Supabase foundation: PostgreSQL schema, ownership rules and private media bucket.
-- This is the first migration for a NEW, dedicated Nyx Supabase project.
-- It intentionally does not drop or alter any Cloudflare D1 resources.
-- D1 millisecond timestamps and existing user UUIDs must be transformed during the later data migration.

begin;

-- Opt out of broad default Data API grants for future public-schema objects.
-- Server-side Edge Functions retain explicit service_role access.
alter default privileges for role postgres in schema public
  revoke select, insert, update, delete on tables from public, anon, authenticated;
alter default privileges for role postgres in schema public
  grant all on tables to service_role;
alter default privileges for role postgres in schema public
  revoke execute on functions from public, anon, authenticated, service_role;
alter default privileges for role postgres in schema public
  grant execute on functions to service_role;
alter default privileges for role postgres in schema public
  revoke usage, select on sequences from public, anon, authenticated;
alter default privileges for role postgres in schema public
  grant usage, select on sequences to service_role;

grant usage on schema public to authenticated, service_role;

-- Keep the internal ensure_rls event trigger but block direct API/RPC invocation.
revoke execute on function public.rls_auto_enable() from public, anon, authenticated;

create schema if not exists private;
revoke all on schema private from public, anon, authenticated;
grant usage on schema private to authenticated;

-- ---------------------------------------------------------------------------
-- Identity and profile. Supabase Auth owns credentials, OTPs and sessions.
-- Profiles contains app-specific, non-secret account metadata only.
-- ---------------------------------------------------------------------------
create table if not exists public.profiles (
  id uuid primary key references auth.users(id) on delete cascade,
  username text not null,
  display_name text not null,
  bio text not null default '',
  birth_date date,
  avatar_path text,
  role text not null default 'user' check (role in ('user','admin','super_admin')),
  account_status text not null default 'active' check (account_status in ('active','suspended')),
  email text,
  phone_e164 text,
  email_verified_at timestamptz,
  phone_verified_at timestamptz,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  constraint profiles_username_format check (username ~ '^[A-Za-z0-9_]{3,20}$'),
  constraint profiles_display_name_length check (char_length(display_name) between 1 and 50)
);
create unique index if not exists profiles_username_ci on public.profiles (lower(username));
create index if not exists profiles_status_role on public.profiles (account_status, role);

-- The app-visible session/device list is separate from Auth's private token storage.
create table if not exists public.user_sessions (
  session_id uuid primary key,
  user_id uuid not null references public.profiles(id) on delete cascade,
  device_name text not null default 'Unknown device',
  platform text not null default 'unknown',
  last_seen_at timestamptz not null default now(),
  created_at timestamptz not null default now(),
  revoked_at timestamptz
);
create index if not exists user_sessions_user_active on public.user_sessions(user_id, revoked_at, last_seen_at desc);

-- ---------------------------------------------------------------------------
-- Direct conversations and messages.
-- ---------------------------------------------------------------------------
create table if not exists public.conversations (
  id uuid primary key default gen_random_uuid(),
  user_a uuid not null references public.profiles(id) on delete cascade,
  user_b uuid not null references public.profiles(id) on delete cascade,
  status text not null check (status in ('pending','active','rejected','blocked')),
  requested_by uuid not null references public.profiles(id),
  blocked_by uuid references public.profiles(id),
  created_at timestamptz not null default now(),
  constraint conversations_sorted_pair check (user_a < user_b),
  constraint conversations_unique_pair unique (user_a, user_b),
  constraint conversations_requester_is_member check (requested_by = user_a or requested_by = user_b)
);
create index if not exists conversations_user_b on public.conversations(user_b, status);
create index if not exists conversations_user_a on public.conversations(user_a, status);

create table if not exists public.groups (
  id uuid primary key default gen_random_uuid(),
  name text not null check (char_length(name) between 1 and 80),
  description text not null default '',
  owner_id uuid not null references public.profiles(id),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);

create table if not exists public.group_members (
  group_id uuid not null references public.groups(id) on delete cascade,
  user_id uuid not null references public.profiles(id) on delete cascade,
  role text not null default 'member' check (role in ('owner','admin','member')),
  added_by uuid not null references public.profiles(id),
  joined_at timestamptz not null default now(),
  primary key (group_id, user_id)
);
create index if not exists group_members_user on public.group_members(user_id, group_id);
create unique index if not exists group_one_owner on public.group_members(group_id) where role = 'owner';

-- Media metadata is kept in Postgres; bytes live in a private Supabase Storage bucket.
create table if not exists public.media_assets (
  id uuid primary key default gen_random_uuid(),
  owner_id uuid not null references public.profiles(id),
  scope_type text not null check (scope_type in ('direct','group')),
  scope_id uuid not null,
  object_key text not null unique,
  mime_type text not null,
  size_bytes bigint not null check (size_bytes > 0 and size_bytes <= 26214400),
  original_name text not null default '',
  created_at timestamptz not null default now()
);
create index if not exists media_assets_owner_created on public.media_assets(owner_id, created_at desc);
create index if not exists media_assets_scope on public.media_assets(scope_type, scope_id, created_at desc);

create table if not exists public.messages (
  id uuid primary key default gen_random_uuid(),
  conv_id uuid not null references public.conversations(id) on delete cascade,
  sender_id uuid not null references public.profiles(id),
  client_id text not null,
  body text not null default '',
  reply_preview text,
  media_id uuid references public.media_assets(id) on delete set null,
  created_at timestamptz not null default now(),
  edited_at timestamptz,
  deleted boolean not null default false,
  unique (sender_id, client_id),
  check (char_length(body) <= 20000)
);
create index if not exists messages_conversation_created on public.messages(conv_id, created_at desc);
create index if not exists messages_sender_created on public.messages(sender_id, created_at desc);

create table if not exists public.group_messages (
  id uuid primary key default gen_random_uuid(),
  group_id uuid not null references public.groups(id) on delete cascade,
  sender_id uuid not null references public.profiles(id),
  client_id text not null,
  body text not null default '',
  media_id uuid references public.media_assets(id) on delete set null,
  created_at timestamptz not null default now(),
  deleted boolean not null default false,
  unique (sender_id, client_id),
  check (char_length(body) <= 20000)
);
create index if not exists group_messages_group_created on public.group_messages(group_id, created_at desc);

-- Per-user event feed for reliable device synchronization.
create table if not exists public.events (
  id bigint generated always as identity primary key,
  user_id uuid not null references public.profiles(id) on delete cascade,
  type text not null,
  payload jsonb not null default '{}'::jsonb,
  created_at timestamptz not null default now()
);
create index if not exists events_user_cursor on public.events(user_id, id);

-- ---------------------------------------------------------------------------
-- Moderation, delegated administration and audit.
-- ---------------------------------------------------------------------------
create table if not exists public.reports (
  id uuid primary key default gen_random_uuid(),
  reporter_id uuid not null references public.profiles(id),
  target_user_id uuid references public.profiles(id),
  conversation_id uuid references public.conversations(id) on delete set null,
  message_id uuid references public.messages(id) on delete set null,
  group_id uuid references public.groups(id) on delete set null,
  group_message_id uuid references public.group_messages(id) on delete set null,
  reason text not null,
  details text not null default '',
  status text not null default 'open' check (status in ('open','reviewing','resolved','dismissed')),
  created_at timestamptz not null default now(),
  reviewed_by uuid references public.profiles(id),
  reviewed_at timestamptz,
  resolution text not null default '',
  evidence_kind text not null default '',
  evidence_body text not null default '',
  evidence_sender_username text not null default '',
  evidence_media_id uuid references public.media_assets(id) on delete set null,
  evidence_captured_at timestamptz
);
create index if not exists reports_status_created on public.reports(status, created_at desc);
create index if not exists reports_group_message on public.reports(group_id, group_message_id);

create table if not exists public.admin_profiles (
  user_id uuid primary key references public.profiles(id) on delete cascade,
  created_by uuid not null references public.profiles(id),
  capabilities jsonb not null default '[]'::jsonb check (jsonb_typeof(capabilities) = 'array'),
  active boolean not null default true,
  created_at timestamptz not null default now()
);

create table if not exists public.admin_audit (
  id bigint generated always as identity primary key,
  actor_id uuid not null references public.profiles(id),
  action text not null,
  entity_type text not null,
  entity_id text not null,
  details jsonb not null default '{}'::jsonb,
  ip_hash text not null default '',
  created_at timestamptz not null default now()
);
create index if not exists admin_audit_actor_created on public.admin_audit(actor_id, created_at desc);
create index if not exists admin_audit_entity_created on public.admin_audit(entity_type, entity_id, created_at desc);

create table if not exists public.system_flags (
  key text primary key,
  value jsonb not null,
  updated_at timestamptz not null default now()
);

create table if not exists public.report_rate_limits (
  user_id uuid primary key references public.profiles(id) on delete cascade,
  window_started_at timestamptz not null,
  attempt_count integer not null check (attempt_count >= 0),
  updated_at timestamptz not null default now()
);

-- ---------------------------------------------------------------------------
-- Family links and consent-based parental live supervision.
-- ---------------------------------------------------------------------------
create table if not exists public.parent_links (
  id uuid primary key default gen_random_uuid(),
  guardian_id uuid not null references public.profiles(id) on delete cascade,
  child_id uuid not null references public.profiles(id) on delete cascade,
  status text not null default 'pending' check (status in ('pending','active','rejected','revoked')),
  created_at timestamptz not null default now(),
  accepted_at timestamptz,
  guardian_verified_at timestamptz,
  unique (guardian_id, child_id),
  check (guardian_id <> child_id)
);
create index if not exists parent_links_child_status on public.parent_links(child_id, status);
create index if not exists parent_links_guardian_status on public.parent_links(guardian_id, status);

create table if not exists public.parental_live_sessions (
  id uuid primary key default gen_random_uuid(),
  parent_link_id uuid not null references public.parent_links(id) on delete cascade,
  guardian_id uuid not null references public.profiles(id) on delete cascade,
  child_id uuid not null references public.profiles(id) on delete cascade,
  media_mode text not null check (media_mode in ('audio','audio_video')),
  status text not null check (status in ('requested','accepted','live','rejected','ended','expired','cancelled')),
  requested_at timestamptz not null default now(),
  expires_at timestamptz not null,
  accepted_at timestamptz,
  child_started_at timestamptz,
  ended_at timestamptz,
  ended_by uuid references public.profiles(id),
  end_reason text not null default '',
  guardian_last_seen_at timestamptz,
  child_last_seen_at timestamptz,
  check (guardian_id <> child_id)
);
create index if not exists parent_live_child_status on public.parental_live_sessions(child_id, status, requested_at desc);
create index if not exists parent_live_guardian_status on public.parental_live_sessions(guardian_id, status, requested_at desc);
create unique index if not exists parent_live_one_open_per_child on public.parental_live_sessions(child_id)
  where status in ('requested','accepted','live');

create table if not exists public.parental_live_signals (
  id bigint generated always as identity primary key,
  session_id uuid not null references public.parental_live_sessions(id) on delete cascade,
  from_user_id uuid not null references public.profiles(id) on delete cascade,
  to_user_id uuid not null references public.profiles(id) on delete cascade,
  signal_type text not null check (signal_type in ('offer','answer','candidate')),
  payload jsonb not null,
  created_at timestamptz not null default now()
);
create index if not exists parent_live_signals_recipient on public.parental_live_signals(session_id, to_user_id, id);

-- ---------------------------------------------------------------------------
-- Stories, Nearby presence and explicitly shared live locations.
-- ---------------------------------------------------------------------------
create table if not exists public.stories (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references public.profiles(id) on delete cascade,
  body text not null check (char_length(body) between 1 and 1000),
  created_at timestamptz not null default now(),
  expires_at timestamptz not null,
  check (expires_at > created_at and expires_at <= created_at + interval '24 hours')
);
create index if not exists stories_expiry on public.stories(expires_at);
create index if not exists stories_user_expiry on public.stories(user_id, expires_at);

create table if not exists public.nearby_presence (
  presence_id uuid primary key default gen_random_uuid(),
  radio_id text not null unique,
  user_id uuid not null references public.profiles(id) on delete cascade,
  created_at timestamptz not null default now(),
  expires_at timestamptz not null
);
create index if not exists nearby_presence_expiry on public.nearby_presence(expires_at);
create index if not exists nearby_presence_user_expiry on public.nearby_presence(user_id, expires_at);

create table if not exists public.location_shares (
  id uuid primary key default gen_random_uuid(),
  owner_id uuid not null references public.profiles(id) on delete cascade,
  scope_type text not null check (scope_type in ('direct','group')),
  scope_id uuid not null,
  latitude double precision not null check (latitude between -90 and 90),
  longitude double precision not null check (longitude between -180 and 180),
  accuracy_m double precision not null default 0 check (accuracy_m >= 0),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  expires_at timestamptz not null,
  stopped_at timestamptz
);
create index if not exists location_shares_scope on public.location_shares(scope_type, scope_id, expires_at, stopped_at);
create index if not exists location_shares_owner on public.location_shares(owner_id, expires_at, stopped_at);

-- Android push tokens. The token is private and can only be managed for its owner.
create table if not exists public.device_tokens (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references public.profiles(id) on delete cascade,
  platform text not null default 'android',
  token text not null unique,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);
create index if not exists device_tokens_user on public.device_tokens(user_id);

-- ---------------------------------------------------------------------------
-- Private policy helpers. These functions derive the subject from auth.uid();
-- callers cannot ask about arbitrary user IDs.
-- ---------------------------------------------------------------------------
create or replace function private.is_nyx_admin()
returns boolean
language sql
stable
security definer
set search_path = ''
as $$
  select exists (
    select 1 from public.profiles p
    where p.id = (select auth.uid())
      and p.account_status = 'active'
      and p.role in ('admin','super_admin')
  );
$$;

create or replace function private.is_group_member(p_group_id uuid)
returns boolean
language sql
stable
security definer
set search_path = ''
as $$
  select exists (
    select 1 from public.group_members gm
    where gm.group_id = p_group_id and gm.user_id = (select auth.uid())
  );
$$;

create or replace function private.is_group_admin(p_group_id uuid)
returns boolean
language sql
stable
security definer
set search_path = ''
as $$
  select exists (
    select 1 from public.group_members gm
    where gm.group_id = p_group_id
      and gm.user_id = (select auth.uid())
      and gm.role in ('owner','admin')
  );
$$;

create or replace function private.is_active_conversation(p_conversation_id uuid)
returns boolean
language sql
stable
security definer
set search_path = ''
as $$
  select exists (
    select 1 from public.conversations c
    where c.id = p_conversation_id and c.status = 'active'
      and (c.user_a = (select auth.uid()) or c.user_b = (select auth.uid()))
  );
$$;

create or replace function private.can_access_location_scope(p_scope_type text, p_scope_id uuid)
returns boolean
language sql
stable
security definer
set search_path = ''
as $$
  select case p_scope_type
    when 'direct' then exists (
      select 1 from public.conversations c
      where c.id = p_scope_id and c.status = 'active'
        and (c.user_a = (select auth.uid()) or c.user_b = (select auth.uid()))
    )
    when 'group' then exists (
      select 1 from public.group_members gm
      where gm.group_id = p_scope_id and gm.user_id = (select auth.uid())
    )
    else false
  end;
$$;

revoke all on function private.is_nyx_admin() from public, anon;
revoke all on function private.is_group_member(uuid) from public, anon;
revoke all on function private.is_group_admin(uuid) from public, anon;
revoke all on function private.is_active_conversation(uuid) from public, anon;
revoke all on function private.can_access_location_scope(text, uuid) from public, anon;
grant execute on function private.is_nyx_admin() to authenticated;
grant execute on function private.is_group_member(uuid) to authenticated;
grant execute on function private.is_group_admin(uuid) to authenticated;
grant execute on function private.is_active_conversation(uuid) to authenticated;
grant execute on function private.can_access_location_scope(text, uuid) to authenticated;

-- Keep the profile mirror in sync with Supabase Auth. User-editable metadata is
-- used only for display fields; role and account_status always retain DB defaults.
create or replace function private.sync_auth_profile()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_username text;
  v_display_name text;
  v_birth_date date;
begin
  if tg_op = 'INSERT' then
    v_username := coalesce(new.raw_user_meta_data ->> 'username', '');
    if v_username = '' then
      v_username := 'nyx_' || replace(left(new.id::text, 12), '-', '');
    end if;
    if v_username !~ '^[A-Za-z0-9_]{3,20}$' then
      raise exception 'A valid Nyx username is required';
    end if;
    v_display_name := coalesce(nullif(btrim(new.raw_user_meta_data ->> 'display_name'), ''), v_username);
    begin
      v_birth_date := nullif(new.raw_user_meta_data ->> 'birth_date', '')::date;
    exception when others then
      v_birth_date := null;
    end;
    insert into public.profiles (
      id, username, display_name, birth_date, email, phone_e164,
      email_verified_at, phone_verified_at
    ) values (
      new.id, v_username, left(v_display_name, 50), v_birth_date, new.email, new.phone,
      new.email_confirmed_at, new.phone_confirmed_at
    );
  else
    update public.profiles
       set email = new.email,
           phone_e164 = new.phone,
           email_verified_at = new.email_confirmed_at,
           phone_verified_at = new.phone_confirmed_at,
           updated_at = now()
     where id = new.id;
  end if;
  return new;
end;
$$;
revoke all on function private.sync_auth_profile() from public, anon, authenticated;
drop trigger if exists nyx_auth_user_profile_insert on auth.users;
create trigger nyx_auth_user_profile_insert
after insert on auth.users
for each row execute function private.sync_auth_profile();
drop trigger if exists nyx_auth_user_profile_update on auth.users;
create trigger nyx_auth_user_profile_update
after update of email, phone, email_confirmed_at, phone_confirmed_at on auth.users
for each row execute function private.sync_auth_profile();

-- ---------------------------------------------------------------------------
-- RLS: every public table is protected. Direct role mutation is never granted
-- to app clients; privileged workflows will be exposed through Edge Functions.
-- ---------------------------------------------------------------------------
alter table public.profiles enable row level security;
alter table public.user_sessions enable row level security;
alter table public.conversations enable row level security;
alter table public.groups enable row level security;
alter table public.group_members enable row level security;
alter table public.media_assets enable row level security;
alter table public.messages enable row level security;
alter table public.group_messages enable row level security;
alter table public.events enable row level security;
alter table public.reports enable row level security;
alter table public.admin_profiles enable row level security;
alter table public.admin_audit enable row level security;
alter table public.system_flags enable row level security;
alter table public.report_rate_limits enable row level security;
alter table public.parent_links enable row level security;
alter table public.parental_live_sessions enable row level security;
alter table public.parental_live_signals enable row level security;
alter table public.stories enable row level security;
alter table public.nearby_presence enable row level security;
alter table public.location_shares enable row level security;
alter table public.device_tokens enable row level security;

-- Profiles: authenticated users may discover public profile fields, and only
-- the owner may update a limited set of editable columns.
create policy profiles_authenticated_read on public.profiles
for select to authenticated using (account_status = 'active' or id = (select auth.uid()));
create policy profiles_owner_update on public.profiles
for update to authenticated
using (id = (select auth.uid()))
with check (id = (select auth.uid()) and account_status = 'active');

create policy user_sessions_owner_read on public.user_sessions
for select to authenticated using (user_id = (select auth.uid()));

create policy conversations_member_read on public.conversations
for select to authenticated
using (user_a = (select auth.uid()) or user_b = (select auth.uid()));

create policy groups_member_read on public.groups
for select to authenticated using (private.is_group_member(id) or owner_id = (select auth.uid()));
create policy groups_owner_create on public.groups
for insert to authenticated with check (owner_id = (select auth.uid()));
create policy groups_admin_update on public.groups
for update to authenticated
using (private.is_group_admin(id))
with check (private.is_group_admin(id));

create policy group_members_member_read on public.group_members
for select to authenticated using (private.is_group_member(group_id));
create policy group_owner_add_self on public.group_members
for insert to authenticated
with check (
  user_id = (select auth.uid())
  and added_by = (select auth.uid())
  and role = 'owner'
  and exists (select 1 from public.groups g where g.id = group_id and g.owner_id = (select auth.uid()))
);

create policy messages_conversation_read on public.messages
for select to authenticated using (private.is_active_conversation(conv_id));
create policy messages_sender_insert on public.messages
for insert to authenticated
with check (sender_id = (select auth.uid()) and private.is_active_conversation(conv_id));
create policy messages_sender_edit on public.messages
for update to authenticated
using (sender_id = (select auth.uid()) and created_at > now() - interval '15 minutes')
with check (sender_id = (select auth.uid()) and created_at > now() - interval '15 minutes');

create policy group_messages_member_read on public.group_messages
for select to authenticated using (private.is_group_member(group_id));
create policy group_messages_member_insert on public.group_messages
for insert to authenticated
with check (sender_id = (select auth.uid()) and private.is_group_member(group_id));
create policy group_messages_sender_edit on public.group_messages
for update to authenticated
using (sender_id = (select auth.uid()) and private.is_group_member(group_id) and created_at > now() - interval '15 minutes')
with check (sender_id = (select auth.uid()) and private.is_group_member(group_id) and created_at > now() - interval '15 minutes');

create policy events_owner_read on public.events
for select to authenticated using (user_id = (select auth.uid()));

create policy media_scope_read on public.media_assets
for select to authenticated
using (
  owner_id = (select auth.uid())
  or (scope_type = 'direct' and private.is_active_conversation(scope_id))
  or (scope_type = 'group' and private.is_group_member(scope_id))
);
create policy media_owner_insert on public.media_assets
for insert to authenticated with check (owner_id = (select auth.uid()) and private.can_access_location_scope(scope_type, scope_id));
create policy media_owner_delete on public.media_assets
for delete to authenticated using (owner_id = (select auth.uid()));

create policy reports_reporter_read on public.reports
for select to authenticated using (reporter_id = (select auth.uid()) or private.is_nyx_admin());
create policy reports_reporter_insert on public.reports
for insert to authenticated with check (reporter_id = (select auth.uid()) and status = 'open' and reviewed_by is null and reviewed_at is null);

create policy admin_profiles_owner_or_admin_read on public.admin_profiles
for select to authenticated using (user_id = (select auth.uid()) or private.is_nyx_admin());
create policy admin_audit_admin_read on public.admin_audit
for select to authenticated using (private.is_nyx_admin());
create policy system_flags_admin_read on public.system_flags
for select to authenticated using (private.is_nyx_admin());

create policy parent_links_participant_read on public.parent_links
for select to authenticated
using (guardian_id = (select auth.uid()) or child_id = (select auth.uid()));
create policy parent_links_guardian_create on public.parent_links
for insert to authenticated
with check (guardian_id = (select auth.uid()) and guardian_id <> child_id and status = 'pending');

create policy parent_live_participant_read on public.parental_live_sessions
for select to authenticated
using (guardian_id = (select auth.uid()) or child_id = (select auth.uid()));
create policy parent_live_signal_participant_read on public.parental_live_signals
for select to authenticated
using (
  from_user_id = (select auth.uid()) or to_user_id = (select auth.uid())
);
create policy parent_live_signal_sender_insert on public.parental_live_signals
for insert to authenticated
with check (
  from_user_id = (select auth.uid())
  and exists (
    select 1 from public.parental_live_sessions s
    where s.id = session_id
      and s.status = 'live'
      and ((s.guardian_id = from_user_id and s.child_id = to_user_id)
        or (s.child_id = from_user_id and s.guardian_id = to_user_id))
  )
);

create policy stories_contact_read on public.stories
for select to authenticated
using (
  user_id = (select auth.uid())
  or exists (
    select 1 from public.conversations c
    where c.status = 'active'
      and ((c.user_a = user_id and c.user_b = (select auth.uid()))
        or (c.user_b = user_id and c.user_a = (select auth.uid())))
  )
);
create policy stories_owner_insert on public.stories
for insert to authenticated
with check (user_id = (select auth.uid()) and expires_at <= created_at + interval '24 hours');
create policy stories_owner_delete on public.stories
for delete to authenticated using (user_id = (select auth.uid()));

create policy nearby_presence_authenticated_read on public.nearby_presence
for select to authenticated using (expires_at > now());
create policy nearby_presence_owner_insert on public.nearby_presence
for insert to authenticated with check (user_id = (select auth.uid()));
create policy nearby_presence_owner_update on public.nearby_presence
for update to authenticated
using (user_id = (select auth.uid()))
with check (user_id = (select auth.uid()));
create policy nearby_presence_owner_delete on public.nearby_presence
for delete to authenticated using (user_id = (select auth.uid()));

create policy location_shares_scope_read on public.location_shares
for select to authenticated
using (
  owner_id = (select auth.uid())
  or (expires_at > now() and stopped_at is null and private.can_access_location_scope(scope_type, scope_id))
);
create policy location_shares_owner_insert on public.location_shares
for insert to authenticated
with check (
  owner_id = (select auth.uid())
  and private.can_access_location_scope(scope_type, scope_id)
);
create policy location_shares_owner_update on public.location_shares
for update to authenticated
using (owner_id = (select auth.uid()))
with check (owner_id = (select auth.uid()));

create policy device_tokens_owner_read on public.device_tokens
for select to authenticated using (user_id = (select auth.uid()));
create policy device_tokens_owner_insert on public.device_tokens
for insert to authenticated with check (user_id = (select auth.uid()));
create policy device_tokens_owner_delete on public.device_tokens
for delete to authenticated using (user_id = (select auth.uid()));

-- Explicit table/column grants keep privileged columns out of client reach.
revoke all on all tables in schema public from anon, authenticated;
grant select (id, username, display_name, bio, avatar_path, created_at) on public.profiles to authenticated;
grant update(display_name, bio, birth_date, avatar_path) on public.profiles to authenticated;
grant select on public.user_sessions to authenticated;
grant select on public.conversations to authenticated;
grant select on public.groups to authenticated;
grant insert(owner_id, name, description) on public.groups to authenticated;
grant update(name, description, updated_at) on public.groups to authenticated;
grant select on public.group_members to authenticated;
grant select, insert on public.messages to authenticated;
grant update(body, edited_at, deleted) on public.messages to authenticated;
grant select, insert on public.group_messages to authenticated;
grant update(body, deleted) on public.group_messages to authenticated;
grant select on public.events to authenticated;
grant select, insert, delete on public.media_assets to authenticated;
grant select on public.reports to authenticated;
grant insert(reporter_id, target_user_id, conversation_id, message_id, group_id, group_message_id, reason, details) on public.reports to authenticated;
grant select on public.admin_profiles to authenticated;
grant select on public.admin_audit to authenticated;
grant select on public.system_flags to authenticated;
grant select on public.parent_links to authenticated;
grant insert(guardian_id, child_id) on public.parent_links to authenticated;
grant select on public.parental_live_sessions to authenticated;
grant select, insert on public.parental_live_signals to authenticated;
grant select, insert, delete on public.stories to authenticated;
grant select(presence_id, user_id, created_at, expires_at) on public.nearby_presence to authenticated;
grant insert, update, delete on public.nearby_presence to authenticated;
grant select, insert, update on public.location_shares to authenticated;
grant insert, delete on public.device_tokens to authenticated;
grant all on all tables in schema public to service_role;
grant usage, select on all sequences in schema public to service_role;

-- Create the private bucket. File access is granted only when there is a matching
-- media_assets row and the caller owns the asset or belongs to its conversation/group.
insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
values (
  'nyx-media',
  'nyx-media',
  false,
  26214400,
  array['image/jpeg','image/png','image/webp','image/gif','video/mp4','video/webm',
        'audio/mpeg','audio/mp4','audio/ogg','audio/webm','application/pdf','text/plain']
)
on conflict (id) do update
set public = false, file_size_limit = excluded.file_size_limit,
    allowed_mime_types = excluded.allowed_mime_types;

create policy nyx_media_read_authorized on storage.objects
for select to authenticated
using (
  bucket_id = 'nyx-media'
  and exists (
    select 1 from public.media_assets m
    where m.object_key = name
      and (
        m.owner_id = (select auth.uid())
        or (m.scope_type = 'direct' and private.is_active_conversation(m.scope_id))
        or (m.scope_type = 'group' and private.is_group_member(m.scope_id))
      )
  )
);

create policy nyx_media_owner_upload on storage.objects
for insert to authenticated
with check (
  bucket_id = 'nyx-media'
  and (storage.foldername(name))[1] = (select auth.uid())::text
);

create policy nyx_media_owner_delete on storage.objects
for delete to authenticated
using (
  bucket_id = 'nyx-media'
  and (storage.foldername(name))[1] = (select auth.uid())::text
);

-- Realtime is enabled for the core chat/event tables when the hosted publication exists.
do $$
declare
  t text;
begin
  if exists (select 1 from pg_publication where pubname = 'supabase_realtime') then
    foreach t in array array['conversations','messages','groups','group_messages','events','stories','location_shares','parental_live_sessions','parental_live_signals'] loop
      begin
        execute format('alter publication supabase_realtime add table public.%I', t);
      exception when duplicate_object then
        null;
      end;
    end loop;
  end if;
end;
$$;

commit;
