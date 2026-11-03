-- Retain immutable access-log identity references even if a user or link is deleted.
ALTER TABLE public.parent_data_access_log
  DROP CONSTRAINT IF EXISTS parent_data_access_log_parent_link_id_fkey,
  DROP CONSTRAINT IF EXISTS parent_data_access_log_guardian_id_fkey,
  DROP CONSTRAINT IF EXISTS parent_data_access_log_child_id_fkey;
