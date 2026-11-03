-- Explicitly deny direct Data API access to the private guardian audit log.
DROP POLICY IF EXISTS parent_data_access_no_client_access ON public.parent_data_access_log;
CREATE POLICY parent_data_access_no_client_access
ON public.parent_data_access_log
FOR ALL TO anon, authenticated
USING (false)
WITH CHECK (false);
