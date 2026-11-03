-- Atomic server-only rate-limit accounting for Nyx authentication endpoints.
begin;

create or replace function public.nyx_register_auth_failure(
  p_key_hash text,
  p_now timestamptz,
  p_window_seconds integer default 900,
  p_max_attempts integer default 5,
  p_block_seconds integer default 900
)
returns boolean
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_count integer;
  v_blocked timestamptz;
begin
  if p_key_hash is null or length(p_key_hash) <> 64
     or p_window_seconds < 1 or p_window_seconds > 86400
     or p_max_attempts < 1 or p_max_attempts > 100
     or p_block_seconds < 1 or p_block_seconds > 86400 then
    raise exception 'invalid rate limit input';
  end if;

  insert into public.auth_rate_limits(key_hash, attempt_count, window_started_at, blocked_until, updated_at)
  values (
    p_key_hash, 1, p_now,
    case when p_max_attempts <= 1 then p_now + make_interval(secs => p_block_seconds) else null end,
    p_now
  )
  on conflict (key_hash) do update
    set attempt_count = case
          when public.auth_rate_limits.window_started_at <= p_now - make_interval(secs => p_window_seconds)
            then 1
          else public.auth_rate_limits.attempt_count + 1
        end,
        window_started_at = case
          when public.auth_rate_limits.window_started_at <= p_now - make_interval(secs => p_window_seconds)
            then p_now
          else public.auth_rate_limits.window_started_at
        end,
        blocked_until = case
          when (case
            when public.auth_rate_limits.window_started_at <= p_now - make_interval(secs => p_window_seconds)
              then 1
            else public.auth_rate_limits.attempt_count + 1
          end) >= p_max_attempts
            then p_now + make_interval(secs => p_block_seconds)
          else public.auth_rate_limits.blocked_until
        end,
        updated_at = p_now
  returning attempt_count, blocked_until into v_count, v_blocked;

  return coalesce(v_blocked > p_now, false);
end;
$$;
revoke all on function public.nyx_register_auth_failure(text,timestamptz,integer,integer,integer) from public, anon, authenticated;
grant execute on function public.nyx_register_auth_failure(text,timestamptz,integer,integer,integer) to service_role;

commit;
