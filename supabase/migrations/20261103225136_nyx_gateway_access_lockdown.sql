-- Gateway-only access boundary for Nyx mobile clients.
-- Android talks exclusively to authenticated Nyx Edge Functions.
DO $$
DECLARE
  r record;
BEGIN
  FOR r IN
    SELECT table_schema, table_name, column_name, grantee, privilege_type
    FROM information_schema.column_privileges
    WHERE table_schema = 'public'
      AND grantee IN ('anon', 'authenticated')
  LOOP
    EXECUTE format(
      'REVOKE %s (%I) ON TABLE %I.%I FROM %I',
      r.privilege_type, r.column_name, r.table_schema, r.table_name, r.grantee
    );
  END LOOP;
END $$;
REVOKE ALL PRIVILEGES ON ALL TABLES IN SCHEMA public FROM anon, authenticated;
REVOKE ALL PRIVILEGES ON ALL SEQUENCES IN SCHEMA public FROM anon, authenticated;
ALTER DEFAULT PRIVILEGES FOR ROLE postgres IN SCHEMA public REVOKE ALL PRIVILEGES ON TABLES FROM anon, authenticated;
ALTER DEFAULT PRIVILEGES FOR ROLE postgres IN SCHEMA public REVOKE ALL PRIVILEGES ON SEQUENCES FROM anon, authenticated;

CREATE TABLE IF NOT EXISTS public.parent_data_access_log (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  parent_link_id uuid NOT NULL,
  guardian_id uuid NOT NULL,
  child_id uuid NOT NULL,
  resource_type text NOT NULL CHECK (resource_type IN ('conversations','groups','conversation_messages','group_messages')),
  resource_id uuid,
  reason text NOT NULL DEFAULT 'Verified guardian access through Nyx family supervision',
  created_at timestamptz NOT NULL DEFAULT now(),
  CHECK (guardian_id <> child_id)
);
CREATE INDEX IF NOT EXISTS parent_data_access_log_guardian_created ON public.parent_data_access_log(guardian_id, created_at DESC);
CREATE INDEX IF NOT EXISTS parent_data_access_log_child_created ON public.parent_data_access_log(child_id, created_at DESC);
ALTER TABLE public.parent_data_access_log ENABLE ROW LEVEL SECURITY;
REVOKE ALL PRIVILEGES ON TABLE public.parent_data_access_log FROM anon, authenticated;
GRANT ALL PRIVILEGES ON TABLE public.parent_data_access_log TO service_role;
CREATE OR REPLACE FUNCTION private.prevent_parent_data_access_mutation()
RETURNS trigger LANGUAGE plpgsql SET search_path TO ''
AS $function$
BEGIN
  RAISE EXCEPTION 'parent data access log is append-only';
END;
$function$;
DROP TRIGGER IF EXISTS parent_data_access_log_append_only ON public.parent_data_access_log;
CREATE TRIGGER parent_data_access_log_append_only
BEFORE UPDATE OR DELETE ON public.parent_data_access_log
FOR EACH ROW EXECUTE FUNCTION private.prevent_parent_data_access_mutation();
