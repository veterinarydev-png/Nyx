-- Enforce the Nyx per-device session registry at the RLS boundary.
-- Revoking one device in public.user_sessions invalidates its access to all Nyx rows immediately.
begin;

create or replace function private.is_nyx_current_session()
returns boolean
language sql
stable
security definer
set search_path = ''
as $$
  select exists (
    select 1
    from public.user_sessions s
    where s.user_id = (select auth.uid())
      and s.session_id = (select auth.jwt() ->> 'session_id')
      and s.revoked_at is null
      and (s.expires_at is null or s.expires_at > now())
  );
$$;
revoke all on function private.is_nyx_current_session() from public, anon;
grant execute on function private.is_nyx_current_session() to authenticated;

do $$
declare
  t text;
begin
  foreach t in array array[
    'profiles','user_sessions','conversations','groups','group_members','media_assets',
    'messages','group_messages','events','reports','admin_profiles','admin_audit',
    'system_flags','report_rate_limits','parent_links','parental_live_sessions',
    'parental_live_signals','stories','nearby_presence','location_shares','device_tokens',
    'account_security_events','admin_access_log','parent_link_evidence',
    'account_recovery_credentials','auth_rate_limits'
  ] loop
    if to_regclass('public.' || t) is not null then
      execute format('drop policy if exists nyx_valid_auth_session on public.%I', t);
      execute format(
        'create policy nyx_valid_auth_session on public.%I as restrictive for all to authenticated using (private.is_nyx_active_account() and private.is_nyx_current_session()) with check (private.is_nyx_active_account() and private.is_nyx_current_session())',
        t
      );
    end if;
  end loop;
end;
$$;

commit;
