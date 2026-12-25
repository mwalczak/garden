-- People who manage a garden together with its owner. They are invited by the e-mail address of their Google account,
-- before or after they first sign in.
CREATE TABLE garden_members (
    id          uuid PRIMARY KEY,
    garden_id   uuid NOT NULL REFERENCES gardens (id) ON DELETE CASCADE,
    -- As the owner typed it, and in the form addresses are compared in (`auth::email_key`).
    email       text NOT NULL,
    email_key   text NOT NULL,
    created_at  timestamptz NOT NULL DEFAULT now(),
    UNIQUE (garden_id, email_key)
);
CREATE INDEX garden_members_email_key ON garden_members (email_key);

-- The secret in the garden's public link; null when the link is off. Kept readable, so the owner can copy the link
-- again: it only gives a view of this garden.
ALTER TABLE gardens ADD COLUMN public_token text UNIQUE;
