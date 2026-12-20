-- Short-lived, per-session step-up authentication for administrative access.
ALTER TABLE tokens ADD COLUMN admin_reauth_at INTEGER;

CREATE TABLE admin_reauth_attempts (
  user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  ip_hash TEXT NOT NULL,
  attempt_count INTEGER NOT NULL DEFAULT 0,
  window_started_at INTEGER NOT NULL,
  blocked_until INTEGER NOT NULL DEFAULT 0,
  updated_at INTEGER NOT NULL,
  PRIMARY KEY (user_id, ip_hash)
);

CREATE INDEX idx_admin_reauth_attempts_updated
  ON admin_reauth_attempts(updated_at);
