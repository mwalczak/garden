-- One key per user for their AI agents. The hash finds it; `sealed` is the key encrypted with the server's KEY_SECRET,
-- so the app can show it again. Resetting replaces the row.
CREATE TABLE agent_keys (
    user_id       uuid PRIMARY KEY REFERENCES users (id) ON DELETE CASCADE,
    id            uuid NOT NULL,
    hash          bytea NOT NULL UNIQUE,
    sealed        bytea NOT NULL,
    created_at    timestamptz NOT NULL DEFAULT now(),
    last_used_at  timestamptz
);
