-- What the plan looked like on a day (`routes/plan_versions.rs`).
CREATE TABLE plan_versions (
    id          uuid PRIMARY KEY,
    garden_id   uuid NOT NULL REFERENCES gardens (id) ON DELETE CASCADE,
    saved_on    date NOT NULL,
    name        text,
    -- Saved by itself, not by a person.
    automatic   boolean NOT NULL,
    plan        jsonb NOT NULL,
    created_at  timestamptz NOT NULL DEFAULT now(),
    updated_at  timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX plan_versions_saved_on ON plan_versions (garden_id, saved_on);
