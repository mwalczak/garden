-- Animals seen in the garden. Only the name, a photo and when: a day, or roughly a period.
CREATE TABLE sightings (
    id           uuid PRIMARY KEY,
    garden_id    uuid NOT NULL REFERENCES gardens (id) ON DELETE CASCADE,
    name         text,
    -- The same day twice for one day; null when nobody remembers.
    seen_from    date,
    seen_to      date,
    -- The picture's files are in PHOTOS_DIR, as those of plants.
    photo_id     uuid UNIQUE,
    created_at   timestamptz NOT NULL DEFAULT now(),
    updated_at   timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT sightings_name_or_photo CHECK (name IS NOT NULL OR photo_id IS NOT NULL),
    CONSTRAINT sightings_period CHECK ((seen_from IS NULL) = (seen_to IS NULL) AND seen_from <= seen_to)
);
CREATE INDEX sightings_garden_id ON sightings (garden_id, seen_to);
