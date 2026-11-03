-- Nyx operational audit, security events and private verification evidence.
begin;

-- Keep legacy Cloudflare session identifiers importable while allowing Supabase UUIDs.
alter table public.user_sessions
  alter column session_id type text using session_id::text;
alter table public.user_sessions
  add column if not exists expires_at timestamptz,
  add column if not exists ip_hash text not null default '',
  add column if not exists user_agent_hash text not null default '';
create index if not exists user_sessions_expiry on public.user_sessions(user_id, expires_at, revoked_at);

-- Authentication and account-security events are metadata only; never store passwords,
-- access/refresh tokens, OTP values, recovery codes or secret material here.
create table if not exists public.account_security_events (
  id bigint generated always as identity primary key,
  user_id uuid references public.profiles(id) on delete set null,
  event_type text not null check (event_type in (
    'sign_up','sign_in','sign_out','sign_out_all','password_reset_requested',
    'password_reset_completed','email_change_requested','email_changed',
    'phone_change_requested','phone_changed','session_revoked',
    'account_suspended','account_reactivated','google_sign_in',
    'mfa_enrolled','mfa_challenge','mfa_removed','auth_failure'
  )),
  outcome text not null default 'success' check (outcome in ('success','failure','denied')),
  ip_hash text not null default '',
  user_agent_hash text not null default '',
  provider text not null default '',
  metadata jsonb not null default '{}'::jsonb check (jsonb_typeof(metadata) = 'object'),
  occurred_at timestamptz not null default now()
);
create index if not exists account_security_events_user_time on public.account_security_events(user_id, occurred_at desc);
create index if not exists account_security_events_type_time on public.account_security_events(event_type, occurred_at desc);

-- Separate read-access records from change/audit records. Sensitive reads must carry a reason.
create table if not exists public.admin_access_log (
  id bigint generated always as identity primary key,
  actor_id uuid not null references public.profiles(id),
  actor_role text not null check (actor_role in ('admin','super_admin')),
  action text not null,
  resource_type text not null,
  resource_id text not null default '',
  target_user_id uuid references public.profiles(id) on delete set null,
  reason text not null check (char_length(btrim(reason)) between 8 and 500),
  outcome text not null default 'success' check (outcome in ('success','failure','denied')),
  request_ip_hash text not null default '',
  user_agent_hash text not null default '',
  request_id text not null default '',
  metadata jsonb not null default '{}'::jsonb check (jsonb_typeof(metadata) = 'object'),
  created_at timestamptz not null default now()
);
create index if not exists admin_access_log_actor_time on public.admin_access_log(actor_id, created_at desc);
create index if not exists admin_access_log_target_time on public.admin_access_log(target_user_id, created_at desc);
create index if not exists admin_access_log_resource_time on public.admin_access_log(resource_type, resource_id, created_at desc);

-- Verification evidence is private metadata. Binary files live in a separate private bucket
-- and are only served through short-lived, audited server-side signed URLs.
create table if not exists public.parent_link_evidence (
  id uuid primary key default gen_random_uuid(),
  parent_link_id uuid not null references public.parent_links(id) on delete cascade,
  uploaded_by uuid not null references public.profiles(id),
  object_key text not null unique,
  mime_type text not null check (mime_type in ('image/jpeg','image/png','image/webp','application/pdf')),
  size_bytes bigint not null check (size_bytes > 0 and size_bytes <= 15728640),
  document_kind text not null default 'relationship_proof' check (document_kind in ('relationship_proof','guardian_identity','other')),
  review_status text not null default 'pending' check (review_status in ('pending','accepted','rejected')),
  reviewed_by uuid references public.profiles(id),
  reviewed_at timestamptz,
  review_note text not null default '',
  created_at timestamptz not null default now()
);
create index if not exists parent_link_evidence_link_time on public.parent_link_evidence(parent_link_id, created_at desc);
create index if not exists parent_link_evidence_review on public.parent_link_evidence(review_status, created_at desc);

alter table public.account_security_events enable row level security;
alter table public.admin_access_log enable row level security;
alter table public.parent_link_evidence enable row level security;

-- These records are never directly exposed to mobile clients. Edge Functions use service_role
-- after validating the caller and their exact capability.
revoke all on public.account_security_events from public, anon, authenticated;
revoke all on public.admin_access_log from public, anon, authenticated;
revoke all on public.parent_link_evidence from public, anon, authenticated;
grant all on public.account_security_events to service_role;
grant all on public.admin_access_log to service_role;
grant all on public.parent_link_evidence to service_role;
grant usage, select on sequence public.account_security_events_id_seq to service_role;
grant usage, select on sequence public.admin_access_log_id_seq to service_role;

create or replace function private.prevent_admin_access_log_mutation()
returns trigger
language plpgsql
set search_path = ''
as $$
begin
  raise exception 'admin access log is append-only';
end;
$$;
revoke all on function private.prevent_admin_access_log_mutation() from public, anon, authenticated;
create trigger admin_access_log_append_only
before update or delete on public.admin_access_log
for each row execute function private.prevent_admin_access_log_mutation();

-- Storage remains private; signed URLs are minted only by the audited admin Edge Function.
insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
values (
  'nyx-private-evidence',
  'nyx-private-evidence',
  false,
  15728640,
  array['image/jpeg','image/png','image/webp','application/pdf']
)
on conflict (id) do update
set public = false,
    file_size_limit = excluded.file_size_limit,
    allowed_mime_types = excluded.allowed_mime_types;

commit;
