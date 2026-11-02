-- Consent-based parental live sessions. Pending requests are short-lived; active sessions use heartbeats. Camera/microphone capture is
-- never remotely activated: the child must accept, grant Android permissions, and tap Start.
CREATE TABLE parental_live_sessions (
  id TEXT PRIMARY KEY,
  parent_link_id TEXT NOT NULL REFERENCES parent_links(id) ON DELETE CASCADE,
  guardian_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  child_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  media_mode TEXT NOT NULL CHECK (media_mode IN ('audio','audio_video')),
  status TEXT NOT NULL CHECK (status IN ('requested','accepted','live','rejected','ended','expired','cancelled')),
  requested_at INTEGER NOT NULL,
  expires_at INTEGER NOT NULL,
  accepted_at INTEGER,
  child_started_at INTEGER,
  ended_at INTEGER,
  ended_by TEXT REFERENCES users(id),
  end_reason TEXT NOT NULL DEFAULT '',
  CHECK (guardian_id <> child_id)
);
CREATE INDEX idx_parent_live_child ON parental_live_sessions(child_id,status,requested_at DESC);
CREATE INDEX idx_parent_live_guardian ON parental_live_sessions(guardian_id,status,requested_at DESC);
CREATE UNIQUE INDEX idx_parent_live_one_open_per_child
  ON parental_live_sessions(child_id)
  WHERE status IN ('requested','accepted','live');

CREATE TABLE parental_live_signals (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  session_id TEXT NOT NULL REFERENCES parental_live_sessions(id) ON DELETE CASCADE,
  from_user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  to_user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  signal_type TEXT NOT NULL CHECK (signal_type IN ('offer','answer','candidate')),
  payload TEXT NOT NULL,
  created_at INTEGER NOT NULL
);
CREATE INDEX idx_parent_live_signals_recipient
  ON parental_live_signals(session_id,to_user_id,id);
