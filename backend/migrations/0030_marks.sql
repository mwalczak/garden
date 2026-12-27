-- What people mark things with: a star of their own, and tags shared by all who manage the garden (`routes/marks.rs`).
-- `subject_id` is a row of the table that `kind` stands for. It isn't a foreign key, so that what comes back from the
-- trash has its marks again.
CREATE TABLE favourites (
    user_id     uuid NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    garden_id   uuid NOT NULL REFERENCES gardens (id) ON DELETE CASCADE,
    kind        text NOT NULL,
    subject_id  uuid NOT NULL,
    created_at  timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (user_id, garden_id, kind, subject_id)
);
CREATE INDEX favourites_garden_id ON favourites (garden_id);

CREATE TABLE tags (
    id          uuid PRIMARY KEY,
    garden_id   uuid NOT NULL REFERENCES gardens (id) ON DELETE CASCADE,
    name        text NOT NULL,
    created_at  timestamptz NOT NULL DEFAULT now(),
    updated_at  timestamptz NOT NULL DEFAULT now(),
    UNIQUE (garden_id, id)
);
CREATE UNIQUE INDEX tags_name ON tags (garden_id, lower(name));

CREATE TABLE tagged (
    garden_id   uuid NOT NULL,
    tag_id      uuid NOT NULL,
    kind        text NOT NULL,
    subject_id  uuid NOT NULL,
    PRIMARY KEY (garden_id, kind, subject_id, tag_id),
    FOREIGN KEY (garden_id, tag_id) REFERENCES tags (garden_id, id) ON DELETE CASCADE
);
CREATE INDEX tagged_tag_id ON tagged (garden_id, tag_id);
