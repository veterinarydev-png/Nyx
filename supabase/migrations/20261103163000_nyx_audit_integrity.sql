-- Complete indexes for newly added evidence rows and make administrative action audit immutable.
begin;
create index if not exists parent_link_evidence_reviewed_by_idx on public.parent_link_evidence(reviewed_by);
create index if not exists parent_link_evidence_uploaded_by_idx on public.parent_link_evidence(uploaded_by);

create or replace function private.prevent_admin_audit_mutation()
returns trigger
language plpgsql
set search_path = ''
as $$
begin
  raise exception 'admin audit is append-only';
end;
$$;
revoke all on function private.prevent_admin_audit_mutation() from public, anon, authenticated;
drop trigger if exists admin_audit_append_only on public.admin_audit;
create trigger admin_audit_append_only
before update or delete on public.admin_audit
for each row execute function private.prevent_admin_audit_mutation();

commit;
