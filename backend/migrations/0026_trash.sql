-- Deleted plants and photos, for 30 days (`routes/trash.rs`).
CREATE TABLE trash (
    -- The deleted record's.
    id          uuid PRIMARY KEY,
    garden_id   uuid NOT NULL REFERENCES gardens (id) ON DELETE CASCADE,
    kind        text NOT NULL CHECK (kind IN ('plant', 'photo')),
    -- The deleted row. A later migration that adds a NOT NULL column to its table has to add it here too.
    content     jsonb NOT NULL,
    -- The row of the plant's species, which may be deleted meanwhile.
    species     jsonb,
    -- What pointed at the plant, to point at it again: ids by table.
    links       jsonb NOT NULL DEFAULT '{}',
    deleted_at  timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX trash_garden_id ON trash (garden_id, deleted_at);
