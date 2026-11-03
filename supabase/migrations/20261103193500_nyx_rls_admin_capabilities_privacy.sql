-- Enforce Admin capabilities at the database policy layer and hide private profile fields
-- from direct Data API reads. Privileged Edge Functions use service_role and their own RBAC.
begin;

create or replace function private.is_nyx_super_admin()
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
      and p.role = 'super_admin'
  );
$$;

create or replace function private.has_nyx_admin_capability(p_capability text)
returns boolean
language sql
stable
security definer
set search_path = ''
as $$
  select
    private.is_nyx_super_admin()
    or exists (
      select 1
      from public.profiles p
      join public.admin_profiles ap on ap.user_id = p.id
      where p.id = (select auth.uid())
        and p.account_status = 'active'
        and p.role = 'admin'
        and ap.active = true
        and ap.capabilities @> jsonb_build_array(p_capability)
    );
$$;

revoke all on function private.is_nyx_super_admin() from public, anon;
revoke all on function private.has_nyx_admin_capability(text) from public, anon;
grant execute on function private.is_nyx_super_admin() to authenticated;
grant execute on function private.has_nyx_admin_capability(text) to authenticated;

-- Admin records are not a directory. Admins see only their own capability row;
-- Super Admin reads the full roster through the audited nyx-admin function.
drop policy if exists admin_profiles_owner_or_admin_read on public.admin_profiles;
create policy admin_profiles_owner_or_super_read on public.admin_profiles
for select to authenticated
using (user_id = (select auth.uid()) or private.is_nyx_super_admin());

-- Only a Super Admin or an Admin explicitly granted review_reports may read reports
-- via the direct Data API. Reports continue to be available to their reporter.
drop policy if exists reports_reporter_read on public.reports;
create policy reports_reporter_or_authorized_moderator_read on public.reports
for select to authenticated
using (
  reporter_id = (select auth.uid())
  or private.has_nyx_admin_capability('review_reports')
);

-- Public profile discovery must not expose private contact or identity data.
-- Auth/edge functions use service_role for owner-only private profile workflows.
revoke select on public.profiles from anon, authenticated;
grant select (
  id, username, display_name, bio, avatar_path, role, account_status, created_at, updated_at
) on public.profiles to authenticated;

-- Permit only non-sensitive self-service presentation edits over Data API.
revoke update on public.profiles from anon, authenticated;
grant update (display_name, bio, avatar_path) on public.profiles to authenticated;
revoke insert, delete on public.profiles from anon, authenticated;

commit;
