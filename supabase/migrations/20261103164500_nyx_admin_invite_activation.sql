-- Activate invited Nyx administrators only after Auth confirms their email or phone.
begin;

create or replace function private.activate_verified_nyx_admin()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
begin
  if new.email_confirmed_at is not null or new.phone_confirmed_at is not null then
    update public.admin_profiles
       set active = true
     where user_id = new.id
       and active = false;
  end if;
  return new;
end;
$$;

revoke all on function private.activate_verified_nyx_admin() from public, anon, authenticated;
drop trigger if exists nyx_activate_invited_admin on auth.users;
create trigger nyx_activate_invited_admin
after update of email_confirmed_at, phone_confirmed_at on auth.users
for each row execute function private.activate_verified_nyx_admin();

commit;
