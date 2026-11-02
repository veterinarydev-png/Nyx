-- Preserve the exact reported message as moderation evidence even if the user edits/deletes it
-- or the group is later deleted. This snapshot is visible only through authorized report review.
ALTER TABLE reports ADD COLUMN evidence_kind TEXT NOT NULL DEFAULT '';
ALTER TABLE reports ADD COLUMN evidence_body TEXT NOT NULL DEFAULT '';
ALTER TABLE reports ADD COLUMN evidence_sender_username TEXT NOT NULL DEFAULT '';
ALTER TABLE reports ADD COLUMN evidence_media_id TEXT;
ALTER TABLE reports ADD COLUMN evidence_captured_at INTEGER;
