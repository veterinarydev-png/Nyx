-- Authentication hardening: expiring/revocable sessions and login throttling.
ALTER TABLE tokens ADD COLUMN expires_at INTEGER NOT NULL DEFAULT 0;
ALTER TABLE tokens ADD COLUMN revoked_at INTEGER;

-- Existing sessions receive a 30-day lifetime from their original creation date.
UPDATE tokens
SET expires_at = created_at + 2592000000
WHERE expires_at = 0;

CREATE INDEX idx_tokens_expiry ON tokens(expires_at);
CREATE INDEX idx_tokens_user_active ON tokens(user_id, revoked_at, expires_at);

-- Only hashed rate-limit keys are stored (never raw usernames or IP addresses).
CREATE TABLE login_attempts (
  key_hash TEXT PRIMARY KEY,
  attempt_count INTEGER NOT NULL,
  window_started_at INTEGER NOT NULL,
  blocked_until INTEGER NOT NULL DEFAULT 0,
  updated_at INTEGER NOT NULL
);
CREATE INDEX idx_login_attempts_updated ON login_attempts(updated_at);
