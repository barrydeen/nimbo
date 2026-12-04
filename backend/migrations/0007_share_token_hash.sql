-- Share tokens are bearer credentials. They were previously stored verbatim as
-- the row primary key (and echoed into audit logs). This migration adds a
-- `token_hash` column; the Rust-side startup backfill (db.rs) moves each
-- legacy plaintext token into `token_hash = sha256(token)` and replaces the
-- primary key with a fresh random id. Existing public links keep working
-- because lookups hash the presented token before comparison.
ALTER TABLE shares ADD COLUMN token_hash TEXT;

CREATE INDEX IF NOT EXISTS idx_shares_token_hash ON shares(token_hash);
