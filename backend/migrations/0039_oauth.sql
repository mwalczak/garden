-- Chats (ChatGPT, Claude) that a user let work on their gardens over MCP. Deleting one ends its access at once.
CREATE TABLE oauth_grants (
    id            uuid PRIMARY KEY,
    user_id       uuid NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    -- The address of the client's own description, which is its id, and the name from there.
    client_id     text NOT NULL,
    client_name   text NOT NULL,
    created_at    timestamptz NOT NULL DEFAULT now(),
    last_used_at  timestamptz
);
CREATE INDEX oauth_grants_user_id ON oauth_grants (user_id);

-- What a chat holds, as SHA-256 only. A code and a refresh token work once and are kept until they expire, because one that
-- comes back later was probably stolen, and then the whole grant goes.
CREATE TABLE oauth_tokens (
    hash          bytea PRIMARY KEY,
    grant_id      uuid NOT NULL REFERENCES oauth_grants (id) ON DELETE CASCADE,
    kind          text NOT NULL CHECK (kind IN ('code', 'access', 'refresh')),
    -- Of a code: where it was sent, and the PKCE challenge.
    redirect_uri  text,
    challenge     text,
    expires_at    timestamptz NOT NULL,
    used_at       timestamptz,
    CHECK ((kind = 'code') = (redirect_uri IS NOT NULL AND challenge IS NOT NULL))
);
CREATE INDEX oauth_tokens_grant_id ON oauth_tokens (grant_id);
