-- WO-010 (M-03): durable entitlement, quota and RTDN-dedupe store.
-- PostgreSQL migration for the Cloud Run proxy. Run once per database:
--   psql "$DATABASE_URL" -f proxy/migrations/001_entitlements.sql
-- Records are keyed by sha256(uid)[:16] - raw uids are never stored.

CREATE TABLE IF NOT EXISTS user_entitlements (
    uid_hash TEXT PRIMARY KEY,
    stored_tier TEXT NOT NULL,
    trial_started_at DOUBLE PRECISION NOT NULL,
    grace_until DOUBLE PRECISION NOT NULL
);

CREATE TABLE IF NOT EXISTS daily_usage (
    uid_hash TEXT NOT NULL REFERENCES user_entitlements(uid_hash) ON DELETE CASCADE,
    day TEXT NOT NULL,
    narration_seconds DOUBLE PRECISION NOT NULL DEFAULT 0,
    qa_turns INTEGER NOT NULL DEFAULT 0,
    PRIMARY KEY (uid_hash, day)
);

CREATE TABLE IF NOT EXISTS rtdn_seen_messages (
    uid_hash TEXT NOT NULL REFERENCES user_entitlements(uid_hash) ON DELETE CASCADE,
    message_id TEXT NOT NULL,
    seen_at_epoch_ms BIGINT NOT NULL,
    PRIMARY KEY (uid_hash, message_id)
);

-- RTDN retries and daily usage lookups both hit the composite PKs above;
-- the extra index serves the per-day scan used by dashboards/cleanup.
CREATE INDEX IF NOT EXISTS idx_daily_usage_day ON daily_usage(day);
