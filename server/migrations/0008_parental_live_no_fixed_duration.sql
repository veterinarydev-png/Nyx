-- Live parental sessions have no fixed maximum duration. Active sessions are kept
-- alive only while both participants continue heartbeating the signaling endpoint.
-- Pending/accepted requests retain their short expiry windows.
ALTER TABLE parental_live_sessions ADD COLUMN guardian_last_seen_at INTEGER;
ALTER TABLE parental_live_sessions ADD COLUMN child_last_seen_at INTEGER;

UPDATE parental_live_sessions
SET expires_at = 0,
    guardian_last_seen_at = CAST(strftime('%s','now') AS INTEGER) * 1000,
    child_last_seen_at = CAST(strftime('%s','now') AS INTEGER) * 1000
WHERE status = 'live';
