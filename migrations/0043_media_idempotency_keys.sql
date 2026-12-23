-- Media uploads take an `Idempotency-Key` too: allow the kind 'media' (its `resource_id` is
-- `media_files.id`). SQLite cannot change a CHECK constraint, so the table is rebuilt.
CREATE TABLE idempotency_keys_new (
    id INTEGER PRIMARY KEY,
    user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    kind TEXT NOT NULL CHECK (kind IN ('project', 'yarn', 'media')),
    key TEXT NOT NULL CHECK (length(key) BETWEEN 1 AND 128),
    resource_id INTEGER NOT NULL,
    created_at TEXT NOT NULL,
    UNIQUE (user_id, kind, key)
);
INSERT INTO idempotency_keys_new (id, user_id, kind, key, resource_id, created_at)
SELECT id, user_id, kind, key, resource_id, created_at FROM idempotency_keys;
DROP TABLE idempotency_keys;
ALTER TABLE idempotency_keys_new RENAME TO idempotency_keys;
CREATE INDEX idempotency_keys_created ON idempotency_keys(created_at);
