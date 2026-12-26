-- An event that is the first of its kind in a season, such as the first crocus. Those of the same name are compared
-- between years.
ALTER TABLE events ADD COLUMN first_sign boolean NOT NULL DEFAULT false;

-- What to do otherwise next season, noted down in `year` about a plant, a species or an event. It is never something to do
-- by a day, and it outlives what it is about.
CREATE TABLE season_notes (
    id           uuid PRIMARY KEY,
    garden_id    uuid NOT NULL REFERENCES gardens (id) ON DELETE CASCADE,
    year         integer NOT NULL CHECK (year BETWEEN 1900 AND 2200),
    text         text NOT NULL,
    species_id   uuid,
    plant_id     uuid,
    event_id     uuid,
    created_at   timestamptz NOT NULL DEFAULT now(),
    updated_at   timestamptz NOT NULL DEFAULT now(),
    UNIQUE (garden_id, id),
    FOREIGN KEY (garden_id, species_id) REFERENCES species (garden_id, id) ON DELETE SET NULL (species_id),
    FOREIGN KEY (garden_id, plant_id) REFERENCES plants (garden_id, id) ON DELETE SET NULL (plant_id),
    FOREIGN KEY (garden_id, event_id) REFERENCES events (garden_id, id) ON DELETE SET NULL (event_id)
);
CREATE INDEX season_notes_year ON season_notes (garden_id, year);
CREATE INDEX season_notes_plant_id ON season_notes (garden_id, plant_id);
CREATE INDEX season_notes_event_id ON season_notes (garden_id, event_id);
