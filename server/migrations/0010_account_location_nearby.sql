-- Nyx authentication, session, Nearby presence, and live-location schema.
ALTER TABLE tokens ADD COLUMN session_id TEXT;
ALTER TABLE tokens ADD COLUMN device_name TEXT NOT NULL DEFAULT 'Unknown device';
ALTER TABLE tokens ADD COLUMN platform TEXT NOT NULL DEFAULT 'unknown';
ALTER TABLE tokens ADD COLUMN last_seen_at INTEGER NOT NULL DEFAULT 0;
UPDATE tokens SET session_id=lower(hex(randomblob(16))) WHERE session_id IS NULL;
UPDATE tokens SET last_seen_at=created_at WHERE last_seen_at=0;
CREATE UNIQUE INDEX idx_tokens_session_id ON tokens(session_id);
CREATE INDEX idx_tokens_last_seen ON tokens(user_id,last_seen_at);

ALTER TABLE users ADD COLUMN email TEXT;
ALTER TABLE users ADD COLUMN phone_e164 TEXT;
ALTER TABLE users ADD COLUMN birth_date TEXT;
ALTER TABLE users ADD COLUMN email_verified_at INTEGER;
ALTER TABLE users ADD COLUMN phone_verified_at INTEGER;
ALTER TABLE users ADD COLUMN google_sub TEXT;
CREATE UNIQUE INDEX idx_users_email_unique ON users(email) WHERE email IS NOT NULL AND email<>'';
CREATE UNIQUE INDEX idx_users_phone_unique ON users(phone_e164) WHERE phone_e164 IS NOT NULL AND phone_e164<>'';
CREATE UNIQUE INDEX idx_users_google_sub_unique ON users(google_sub) WHERE google_sub IS NOT NULL AND google_sub<>'';

CREATE TABLE recovery_credentials (
  user_id TEXT PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
  code_hash TEXT NOT NULL UNIQUE,
  created_at INTEGER NOT NULL,
  used_at INTEGER
);
CREATE TABLE email_verification_codes (
  id TEXT PRIMARY KEY,
  user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  code_hash TEXT NOT NULL,
  expires_at INTEGER NOT NULL,
  attempts INTEGER NOT NULL DEFAULT 0,
  created_at INTEGER NOT NULL,
  used_at INTEGER
);
CREATE INDEX idx_email_verification_user ON email_verification_codes(user_id,created_at);
CREATE TABLE password_reset_codes (
  id TEXT PRIMARY KEY,
  user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  code_hash TEXT NOT NULL,
  expires_at INTEGER NOT NULL,
  attempts INTEGER NOT NULL DEFAULT 0,
  created_at INTEGER NOT NULL,
  used_at INTEGER
);
CREATE INDEX idx_password_reset_user ON password_reset_codes(user_id,created_at);

CREATE TABLE nearby_presence (
  presence_id TEXT PRIMARY KEY,
  radio_id TEXT NOT NULL UNIQUE,
  user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  created_at INTEGER NOT NULL,
  expires_at INTEGER NOT NULL
);
CREATE INDEX idx_nearby_presence_expiry ON nearby_presence(expires_at);
CREATE INDEX idx_nearby_presence_user ON nearby_presence(user_id,expires_at);

CREATE TABLE location_shares (
  id TEXT PRIMARY KEY,
  owner_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  scope_type TEXT NOT NULL CHECK(scope_type IN ('direct','group')),
  scope_id TEXT NOT NULL,
  latitude REAL NOT NULL,
  longitude REAL NOT NULL,
  accuracy_m REAL NOT NULL DEFAULT 0,
  created_at INTEGER NOT NULL,
  updated_at INTEGER NOT NULL,
  expires_at INTEGER NOT NULL,
  stopped_at INTEGER
);
CREATE INDEX idx_location_shares_scope ON location_shares(scope_type,scope_id,expires_at,stopped_at);
CREATE INDEX idx_location_shares_owner ON location_shares(owner_id,expires_at,stopped_at);
