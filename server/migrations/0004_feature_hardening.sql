-- Feature hardening: report abuse limits, one-time Super Admin bootstrap lock,
-- and group-message report references.
CREATE TABLE system_flags (
  key TEXT PRIMARY KEY,
  value TEXT NOT NULL,
  updated_at INTEGER NOT NULL
);

CREATE TABLE report_rate_limits (
  user_id TEXT PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
  window_started_at INTEGER NOT NULL,
  attempt_count INTEGER NOT NULL,
  updated_at INTEGER NOT NULL
);
CREATE INDEX idx_report_rate_updated ON report_rate_limits(updated_at);

ALTER TABLE reports ADD COLUMN group_id TEXT REFERENCES groups(id);
ALTER TABLE reports ADD COLUMN group_message_id TEXT;
CREATE INDEX idx_reports_group ON reports(group_id, group_message_id);
