-- Notes on visits, and visits added by hand: end_at keeps the end the user gave
-- (the engine would otherwise stretch a stay across the silence that follows it).
ALTER TABLE visit_edits ADD COLUMN note TEXT NOT NULL DEFAULT '';
ALTER TABLE visit_edits ADD COLUMN end_at INTEGER NOT NULL DEFAULT 0;

-- Two-factor sign-in with an authenticator app. '' = off; totp_step is the last time step
-- used, so a code works only once.
ALTER TABLE users ADD COLUMN totp_secret TEXT NOT NULL DEFAULT '';
ALTER TABLE users ADD COLUMN totp_step INTEGER NOT NULL DEFAULT 0;
CREATE TABLE recovery_codes (
  user_id   INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  code_hash BLOB NOT NULL,
  PRIMARY KEY (user_id, code_hash)
);
