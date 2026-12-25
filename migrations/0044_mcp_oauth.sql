-- OAuth sign-in for the MCP endpoint. A connected assistant is an ordinary
-- `api_tokens` row whose own secret nobody knows: listing, revoking and expiry
-- work as for any other app. The credentials the assistant holds live here and
-- are only accepted by `/mcp`.
CREATE TABLE mcp_oauth_codes (
    code_hash TEXT PRIMARY KEY,
    user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    client_id TEXT NOT NULL,
    client_name TEXT NOT NULL,
    redirect_uri TEXT NOT NULL,
    code_challenge TEXT NOT NULL,
    expires_at INTEGER NOT NULL,
    used_at INTEGER,
    -- What the code was exchanged for, so that a replay can revoke it.
    api_token_id INTEGER REFERENCES api_tokens(id) ON DELETE SET NULL
);
CREATE INDEX mcp_oauth_codes_user ON mcp_oauth_codes(user_id);
CREATE TABLE mcp_oauth_tokens (
    token_hash TEXT PRIMARY KEY,
    api_token_id INTEGER NOT NULL REFERENCES api_tokens(id) ON DELETE CASCADE,
    kind TEXT NOT NULL CHECK (kind IN ('access', 'refresh')),
    client_id TEXT NOT NULL,
    expires_at INTEGER NOT NULL,
    -- Refresh tokens are single use; a late second use revokes the connection.
    used_at INTEGER
);
CREATE INDEX mcp_oauth_tokens_api_token ON mcp_oauth_tokens(api_token_id);
