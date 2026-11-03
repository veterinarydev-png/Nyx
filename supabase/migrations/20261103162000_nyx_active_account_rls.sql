-- Ensure suspended/deactivated accounts cannot continue using previously issued JWTs.
-- Sensitive administrative access remains server-side through the audited nyx-admin function.
begin;

create or replace function private.is_nyx_active_account()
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
  );
$$;
revoke all on function private.is_nyx_active_account() from public, anon;
grant execute on function private.is_nyx_active_account() to authenticated;

-- A restrictive policy is AND-ed with every permissive row policy. This prevents
-- a suspended account from using any still-valid access JWT against app tables.
do $$
declare
  t text;
begin
  foreach t in array array[
    'profiles','user_sessions','conversations','groups','group_members','media_assets',
    'messages','group_messages','events','reports','admin_profiles','admin_audit',
    'system_flags','report_rate_limits','parent_links','parental_live_sessions',
    'parental_live_signals','stories','nearby_presence','location_shares','device_tokens',
    'account_security_events','admin_access_log','parent_link_evidence'
  ] loop
    execute format('drop policy if exists nyx_active_account_only on public.%I', t);
    execute format(
      'create policy nyx_active_account_only on public.%I as restrictive for all to authenticated using (private.is_nyx_active_account()) with check (private.is_nyx_active_account())',
      t
    );
  end loop;
end;
$$;

-- Audit/security/configuration tables are read and written only through the audited server layer.
drop policy if exists admin_audit_admin_read on public.admin_audit;
drop policy if exists system_flags_admin_read on public.system_flags;
revoke all on public.admin_audit from anon, authenticated;
revoke all on public.system_flags from anon, authenticated;
grant all on public.admin_audit to service_role;
grant all on public.system_flags to service_role;

commit;
