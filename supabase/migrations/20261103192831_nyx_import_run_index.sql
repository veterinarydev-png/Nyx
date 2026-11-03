begin;
create index if not exists nyx_import_runs_initiated_by_idx
  on public.nyx_import_runs(initiated_by);
commit;
