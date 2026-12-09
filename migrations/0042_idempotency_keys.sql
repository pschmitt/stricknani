-- Idempotent creates: a client (the Android offline queue) may resend a create after a lost
-- response. The optional `Idempotency-Key` header is stored with the created resource in the same
-- transaction; a repeat with the same user, kind and key returns that resource instead of a new
-- one. Rows older than seven days are purged.
CREATE TABLE idempotency_keys (
    id INTEGER PRIMARY KEY,
    user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    kind TEXT NOT NULL CHECK (kind IN ('project', 'yarn')),
    key TEXT NOT NULL CHECK (length(key) BETWEEN 1 AND 128),
    resource_id INTEGER NOT NULL,
    created_at TEXT NOT NULL,
    UNIQUE (user_id, kind, key)
);
CREATE INDEX idempotency_keys_created ON idempotency_keys(created_at);
