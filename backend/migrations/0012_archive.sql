-- A plant that is no longer in the garden, and a species no longer grown, can be put away with all their history, and
-- brought back. Null: it is in the garden.
ALTER TABLE plants ADD COLUMN archived_at timestamptz;
ALTER TABLE species ADD COLUMN archived_at timestamptz;
