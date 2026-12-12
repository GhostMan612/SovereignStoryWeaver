-- Play Billing purchase-token binding (proxy verifies, client never grants).
-- One purchase token belongs to exactly one account: a replayed token can
-- never transfer entitlement. token_hash is sha256(purchase token).
CREATE TABLE IF NOT EXISTS purchase_tokens (
    token_hash TEXT PRIMARY KEY,
    uid_hash TEXT NOT NULL,
    product_id TEXT NOT NULL,
    verified_at_epoch_ms BIGINT NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_purchase_tokens_uid ON purchase_tokens(uid_hash);
